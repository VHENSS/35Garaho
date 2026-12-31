package zes.grh.core.theme

import android.content.Context
import android.content.SharedPreferences
import android.app.WallpaperManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import android.graphics.*
import androidx.core.graphics.ColorUtils
import zes.grh.garaho.FactoryDefaults
import kotlin.math.*

internal fun rgb(value: Int) = value or -0x1000000
/**
 * Home / App Drawer / Focus Frame tile accent presets: the historical 10-colour palette
 * (index 5 is the Steel Blue default `#5482B8`). This is deliberately separate from the
 * MD2 App-UI palette owned by [UiAccent] (`ui.accent`), so UI accent changes never repaint
 * Home tiles or the drawer and the new Cobalt default never becomes the Home default.
 */
internal val accents = intArrayOf(
    rgb(0xC85A5A), rgb(0xD4844A), rgb(0xC9A449), rgb(0x52A373), rgb(0x4E9AA0),
    rgb(0x5482B8), rgb(0x866EB2), rgb(0x2B2D30), rgb(0xF2F3F5), rgb(0x7D848D)
)
internal val neoBases = intArrayOf(0xE4E7EC, 0xC8CDD4, 0x2B2E33, 0xF4F5F7, 0xFFFFFF, 0xFFFFFF,
    0x141518, 0x000000, 0x000000).map(::rgb)
internal val flatBases = listOf(rgb(0xDDDDDD), rgb(0x696969), rgb(0x262626))
/** Solid backdrop colors used when dark mode replaces the light palette. */
internal val darkFlatBase = rgb(0x1C1F24)
internal val darkGlassBase = rgb(0x121820)

/**
 * Modern's 0%-transparent tiles sit directly on the wallpaper: pick light ink for a sampled
 * dark wallpaper and dark ink for a sampled light wallpaper. If the OEM does not expose
 * wallpaper colours (nullable sample), fall back to the composed-surface luminance.
 */
internal fun modernWallpaperInk(sampledLight: Boolean?, fallbackSurfaceLuminance: Double): Int = when {
    sampledLight == false -> rgb(0xF3F5F8)
    sampledLight == true -> rgb(0x15171A)
    fallbackSurfaceLuminance < .22 -> rgb(0xF3F5F8)
    else -> rgb(0x15171A)
}

/** Blend a foreground until it reaches [minimum] contrast against [background]. */
internal fun readableOn(preferred: Int, background: Int, target: Int, minimum: Double = 4.5): Int {
    if (ColorUtils.calculateContrast(preferred, background) >= minimum) return preferred
    for (i in 1..64) {
        val color = ColorUtils.blendARGB(preferred, target, i / 64f)
        if (ColorUtils.calculateContrast(color, background) >= minimum) return color
    }
    return target
}

/** Flat surfaces sourced from the current system overlay, a local seed, or separate colors. */
internal data class DynamicColors(
    val base: Int, val face: Int, val ink: Int, val accent: Int,
    val dark: Boolean, val fromSystem: Boolean, val wallpaperTint: Int
) {
    private data class Scheme(val base: Int, val tile: Int, val ink: Int, val accent: Int)

    companion object {
        const val THEME = 3
        const val MAX_SOURCE = 2
        val defaultSeed = rgb(0x5482B8)
        val defaultBase = rgb(0xDFE6F0)
        val defaultFace = rgb(0xF6F9FE)

        @RequiresApi(31)
        private fun system(context: Context, night: Boolean): Scheme {
            // Public overlay resources, without reading the user's wallpaper or media.
            fun pick(day: Int, dark: Int) = rgb(context.getColor(if (night) dark else day))
            return Scheme(
                pick(android.R.color.system_neutral2_100, android.R.color.system_neutral2_900),
                pick(android.R.color.system_neutral1_10, android.R.color.system_neutral1_800),
                pick(android.R.color.system_neutral1_900, android.R.color.system_neutral1_50),
                pick(android.R.color.system_accent1_600, android.R.color.system_accent1_200)
            )
        }

        private fun seeded(seed: Int, night: Boolean): Scheme {
            val lab = DoubleArray(3)
            ColorUtils.colorToLAB(seed, lab)
            val chroma = hypot(lab[1],lab[2])
            fun tone(lightness: Double, maxChroma: Double): Int {
                val scale = if (chroma > 0) min(maxChroma / chroma, 1.0) else 0.0
                return ColorUtils.LABToColor(lightness, lab[1]*scale, lab[2]*scale)
            }
            return Scheme(tone(if (night) 10.0 else 90.0, 9.0),
                tone(if (night) 20.0 else 98.0, 4.5),
                tone(if (night) 96.0 else 10.0, 5.0),
                tone(if (night) 80.0 else 36.0, 48.0))
        }

        private fun surface(value: Int, night: Boolean): Int {
            val target = if (night) Color.BLACK else Color.WHITE
            for (i in 0..40) {
                val color = ColorUtils.blendARGB(value,target,i/40f)
                val luminance = ColorUtils.calculateLuminance(color)
                if (if (night) luminance <= .070 else luminance >= .72) return color
            }
            return target
        }

        fun resolve(p: SharedPreferences, context: Context?, source: Int, forceNight: Boolean? = null): DynamicColors {
            val mode = p.getInt("visual.dynamicMode",0)
            val ui = context?.resources?.configuration?.uiMode ?: 0
            val night = forceNight ?: when (mode) {
                1 -> false
                2 -> true
                else -> (ui and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }
            val choice = p.getInt("visual.dynamicPalette",0).coerceIn(0,MAX_SOURCE)
            val overlay = if (choice == 0 && context != null && Build.VERSION.SDK_INT >= 31)
                runCatching { system(context,night) }.getOrNull() else null
            val colors = overlay ?: if (choice == 2) {
                Scheme(rgb(p.getInt("visual.dynamicBase",defaultBase)),
                    rgb(p.getInt("visual.dynamicFace",defaultFace)),
                    if (night) rgb(0xF3F5F8) else rgb(0x17191F),
                    rgb(p.getInt("visual.dynamicAccent",defaultSeed)))
            } else seeded(rgb(p.getInt("visual.dynamicSeed",defaultSeed)),night)
            val base = surface(colors.base,night)
            val face = surface(colors.tile,night)
            val alpha = p.getInt("visual.dynamicAlpha",100).coerceIn(0,100)
            val tint = if (source == 0) base else ColorUtils.setAlphaComponent(base,204)
            // A translucent tile can reveal any wallpaper. Check contrast at the
            // worst end of the range, including a completely transparent tile.
            val worst = ColorUtils.compositeColors(tint,if (night) Color.WHITE else Color.BLACK)
            val target = if (night) Color.WHITE else Color.BLACK
            fun readable(preferred: Int): Int {
                for (i in 0..64) {
                    val color = ColorUtils.blendARGB(preferred,target,i/64f)
                    if (ColorUtils.calculateContrast(color,worst) >= 4.5 &&
                        ColorUtils.calculateContrast(color,face) >= 4.5) return color
                }
                return target
            }
            return DynamicColors(base,ColorUtils.setAlphaComponent(face,alpha*255/100),
                readable(colors.ink),readable(colors.accent),night,overlay != null,tint)
        }
    }
}

/**
 * Samples the live system wallpaper's dominant tone so Modern's transparent 0% tiles get a
 * readable foreground. KYF42's dark stock wallpaper previously paired with a dark Flat ink
 * (nearly invisible clock/labels). Cached ~1.5s to keep Material construction cheap.
 */
internal object ModernWallpaperTone {
    @Volatile private var sampledAt = 0L
    @Volatile private var light: Boolean? = null
    /** Called from Visuals.scheduleColors() on wallpaper/config changes. */
    fun invalidate() {
        sampledAt = 0L
        light = null
    }
    fun light(context: Context): Boolean? {
        val now = SystemClock.uptimeMillis()
        if (now - sampledAt in 0..1500) return light
        val v = runCatching {
            if (Build.VERSION.SDK_INT < 27) return@runCatching null
            val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
                ?: return@runCatching null
            ColorUtils.calculateLuminance(colors.primaryColor.toArgb()) >= 0.5
        }.getOrNull()
        sampledAt = now
        light = v
        return v
    }
}

internal class Material(p: SharedPreferences, val dp: Float, context: Context? = null) {
    private fun n(p: SharedPreferences, key: String, default: Int, max: Int) =
        p.getInt("visual.$key", default).coerceIn(0, max)
    // Map an intermediate build's Standard Mode flag to the new standalone Modern theme once.
    val theme = run {
        ThemePolicy.migrateLegacyStandardMode(p)
        ThemePolicy.normalizeTheme(p.getInt("visual.theme", 0))
    }
    val flat = ThemePolicy.isFlat(theme)
    /** First-class Modern: transparent tiles + real system wallpaper; never aliases Flat. */
    val modern = theme == ThemePolicy.MODERN
    // Dynamic color is removed: normalizeTheme() maps legacy 3/4 to Flat, so dynamic is
    // unreachable. The dead dynamic branch below is kept for reading legacy prefs safely.
    private val dynamic = false
    private val storedNeo = n(p, "neo", 0, 9)
    private val darkMode = run {
        val raw = if (p.contains("visual.darkMode")) p.getInt("visual.darkMode", ThemePolarity.DEFAULT_HOME_POLARITY)
            else if (dynamic) p.getInt("visual.dynamicMode", 0) else ThemePolarity.DEFAULT_HOME_POLARITY
        ThemePolarity.normalize(raw, ThemePolarity.DEFAULT_HOME_POLARITY)
    }
    private val uiMode = context?.resources?.configuration?.uiMode
        ?: Resources.getSystem().configuration.uiMode
    private val systemNight = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    /** Resolved Home polarity: LIGHT (1), DARK (2), or LIGHT_GREY (3). */
    val polarity: Int = ThemePolarity.resolveConcrete(darkMode, systemNight)
    /** True only when resolved polarity is DARK (2). */
    val dark: Boolean = polarity == ThemePolarity.DARK
    /** True when resolved polarity is LIGHT_GREY (3, KYF42 OEM softkey bar match `#5F686D`). */
    val lightGrey: Boolean = polarity == ThemePolarity.LIGHT_GREY
    /**
     * Scrim depth 0..100 (legacy `visual.wallDim` key). Polarity is owned by
     * [BackdropScrimPolicy] (`visual.backdropTone`); see `Visuals.background()`.
     */
    val wallDim = p.getInt("visual.wallDim", 0).coerceIn(0, 100)
    // All relief bases become the dark family 6..8 while dark mode is on. The stored
    // light-mode choice is preserved and returns unchanged when light mode is selected.
    val neo = when {
        !dark -> storedNeo
        storedNeo in 0..5 -> 6 + storedNeo % 3
        else -> storedNeo
    }
    val shadow = n(p, "shadow", 100, 200) / 100f
    val gloss = n(p, "gloss", 100, 200) / 100f
    val iconShadow = p.getBoolean("visual.iconShadow", false)
    val iconShadowIntensity = n(p, "iconShadowIntensity", 100, 200)
    val iconShadowOffset = dp * n(p, "iconShadowOffset", 3, 24)
    val iconShadowSoft = dp * n(p, "iconShadowSoft", 6, 36)
    val iconShadowAngle = n(p, "iconShadowAngle", 315, 360)
    val radius = n(p, if (dynamic) "dynamicRadius" else "radius", 0, 240) * dp
    val offset = dp * n(p, "offset", 6, 24)
    val soft = dp * n(p, "soft", 10, 36)
    val angle = n(p, "angle", 315, 360)
    val press = n(p, "press", 80, 100) / 100f
    /**
     * Flat/Neumorphism/Glass restore their ORIGINAL baseline default of a solid/theme
     * backdrop (`visual.wall` default 0; Neumorphism always solid). Only the new standalone
     * Modern theme defaults to the active system wallpaper (1). A missing custom image falls
     * back to the theme's natural default (Modern → system wallpaper, others → solid).
     */
    val source: Int = run {
        val raw = when {
            theme == 1 -> 0
            else -> n(p, "wall", if (modern) 1 else 0, 2)
        }
        if (raw == 2 && context != null) {
            val file = java.io.File(context.filesDir, if (dynamic) "dynamic-wall.png" else "wall.png")
            if (!file.isFile) (if (modern) 1 else 0) else 2
        } else raw
    }
    // Only Modern + live system wallpaper needs external luminance; solid/custom cases keep
    // the deterministic theme surface calculation below.
    private val modernSystemWallLight: Boolean? =
        if (modern && source == 1 && context != null) ModernWallpaperTone.light(context) else null
    val modernDarkWallpaper: Boolean = modern && source == 1 && modernSystemWallLight == false
    val palette = if (dynamic) DynamicColors.resolve(p,context,source,dark) else null
    val base = palette?.base ?: when (theme) {
        1 -> if (lightGrey) ThemePolarity.KYF42_SOFTKEY_BAR_BG
        else if (neo == 9) {
            val custom = rgb(p.getInt("visual.neoBase",neoBases[0]))
            if (dark) ColorUtils.blendARGB(custom, darkFlatBase, .88f) else custom
        } else neoBases[neo]
        2 -> when {
            dark -> darkGlassBase
            lightGrey -> ThemePolarity.KYF42_SOFTKEY_BAR_BG
            else -> rgb(0xDCE5EB)
        }
        else -> when {
            dark -> darkFlatBase
            lightGrey -> ThemePolarity.KYF42_SOFTKEY_BAR_BG
            else -> rgb(p.getInt("visual.base", flatBases[0]))
        }
    }
    val glass = theme == ThemePolicy.GLASS
    val blur = p.getBoolean("visual.blur", true) && glass
    val blurRadius = dp * n(p, "blurRadius", 18, 64)
    val saturation = n(p, "saturation", 65, 160)
    val face = palette?.face ?: when (theme) {
        1 -> if (lightGrey) ThemePolarity.LIGHT_GREY_TILE_SURFACE else if (neo == 8) rgb(0x0D0E10) else base
        2 -> {
            val tint = when {
                dark -> rgb(0x1B2430)
                lightGrey -> ThemePolarity.LIGHT_GREY_GLASS_TINT
                else -> rgb(0xF6FAFC)
            }
            ColorUtils.setAlphaComponent(tint, n(p, "frost", 53, 100) * 255 / 100)
        }
        else -> {
            val chosen = rgb(p.getInt("visual.face", rgb(0xFAFAFA)))
            val tint = when {
                dark -> ColorUtils.blendARGB(chosen, darkFlatBase, .90f)
                lightGrey -> ThemePolarity.LIGHT_GREY_TILE_SURFACE
                else -> chosen
            }
            // MODERN defaults to 0% tile background opacity; FLAT keeps original 100%.
            ColorUtils.setAlphaComponent(tint, n(p, "alpha", if (modern) 0 else 100, 100) * 255 / 100)
        }
    }
    private val composed = ColorUtils.compositeColors(face, base)
    val ink = palette?.ink ?: when {
        dark -> readableOn(rgb(0xF2F4F7), composed, Color.WHITE)
        lightGrey -> readableOn(ThemePolarity.LIGHT_GREY_INK, composed, Color.WHITE)
        modern -> modernWallpaperInk(modernSystemWallLight, ColorUtils.calculateLuminance(composed))
        ColorUtils.calculateLuminance(composed) < .22 -> rgb(0xF3F5F8)
        theme == 0 -> rgb(0x15171A)
        else -> rgb(0x22282F)
    }
    /**
     * User-selected Home text ink (Auto / Light / Dark / Preset / Custom RGB), separate from
     * [ink] so softkey bar, status icons, dialogs and the rest of the chrome keep the theme ink.
     * Auto over any displayed wallpaper (`source != 0`, including Modern and custom images)
     * resolves to crisp white; no-wallpaper Auto delegates to [ink] (neutral dark on flat
     * light, never pure black).
     *
     * A non-dark Glass Home draws its own light gradient / frosted image (not the bare
     * wallpaper), so with a solid or custom-image source Auto picks the neutral dark ink
     * instead of white. Dark Glass and system-wallpaper Glass keep the light-ink path.
     */
    val homeTextMode: Int = TextColorPolicy.homeMode(p)
    val glassLightAutoDark = glass && !dark && source != 1
    val homeTextResolved: TextColorPolicy.Resolved = TextColorPolicy.resolve(
        homeTextMode, TextColorPolicy.homeValue(p),
        wallpaperActive = source != 0 && !glassLightAutoDark,
        autoFallbackInk = if (glassLightAutoDark) rgb(0x22282F) else ink
    )
    val homeTextInk: Int = homeTextResolved.color
    /** Paint a subtle readability shadow for Auto-over-wallpaper labels only. */
    val homeTextAutoShadow: Boolean = homeTextResolved.autoOverWallpaper
    /** Scrim polarity mode (0 Auto, 1 Lighten, 2 Darken); depth stays in [wallDim]. */
    val backdropTone: Int = BackdropScrimPolicy.tone(p)
    val accent = palette?.accent ?: run {
        // Home / App Drawer / Focus Frame tile accent: legacy `visual.accent` only (never
        // `ui.accent`) with the historical Steel Blue default. The old readability rule is
        // kept: dark and Light-Grey surfaces lift a low-contrast accent toward the ink; light
        // surfaces keep the user's chosen colour untouched.
        val chosen = rgb(p.getInt("visual.accent", FactoryDefaults.ACCENT_COLOR))
        when {
            dark || lightGrey -> readableOn(chosen, composed, ink)
            modernDarkWallpaper -> readableOn(chosen, rgb(0x1C1F24), rgb(0xF3F5F8))
            modernSystemWallLight == true -> readableOn(chosen, rgb(0xDDDDDD), rgb(0x15171A))
            else -> chosen
        }
    }
    /** Solid flat-theme base for current prefs, ignoring glass blur/images. */
    val flatBackground: Int = when {
        dark -> darkFlatBase
        lightGrey -> ThemePolarity.KYF42_SOFTKEY_BAR_BG
        else -> rgb(p.getInt("visual.base", flatBases[0]))
    }
    val labels = p.getBoolean("visual.labels", true)
    val scale = p.getInt("visual.iconScale", 39).coerceIn(12, 100) / 100f
    val labelSp = p.getInt("visual.labelSp", 15).coerceIn(7, 36).toFloat()

    fun round(w: Float, h: Float): Float = min(radius, min(w,h) * .5f)
}

/** Cache pre-rendered soft masks by physical tile size. Each asset includes its penumbra. */
internal class Relief(
    private val width: Int, private val height: Int,
    private val pad: Float, val up: Bitmap, val down: Bitmap,
    /** Requested corner override (px) baked into this stamp; -1 = material-radius stamp. */
    private val cornerRadiusPx: Float = -1f
) {
    fun fits(w: Int, h: Int) = abs(width - w) <= 1 && abs(height - h) <= 1

    /**
     * Size + corner-family match. A stamp baked with an explicit corner override only serves
     * tile calls that request that exact corner; material-radius stamps only serve plain calls.
     */
    fun fits(w: Int, h: Int, cornerRadiusPx: Float?): Boolean {
        if (!fits(w, h)) return false
        return if (cornerRadiusPx == null) this.cornerRadiusPx < 0f
        else this.cornerRadiusPx >= 0f && abs(this.cornerRadiusPx - cornerRadiusPx) <= 0.01f
    }

    fun draw(c: Canvas, src: RectF, pressed: Boolean, dest: RectF, paint: Paint) {
        dest.set(src)
        dest.inset(-pad, -pad)
        c.drawBitmap(if (pressed) down else up, null, dest, paint)
    }

    companion object {
        fun create(m: Material, w: Int, h: Int): Relief = create(m, w, h, null)

        /**
         * [cornerRadiusPx] overrides the tile corner baked into this stamp (App Drawer tiles).
         * null keeps the exact previous behaviour: the material's own radius, wildcard family.
         */
        fun create(m: Material, w: Int, h: Int, cornerRadiusPx: Float?): Relief {
            val override = cornerRadiusPx?.coerceAtLeast(0f)
            val glass = m.glass
            val soft = if (glass) m.dp * 7f else m.soft
            val distance = if (glass) m.dp * 4.5f else m.offset
            val pad = ceil(distance + 2.4f * soft * (if (glass) 1f else max(1f,m.gloss)) + 1f)
            val scale = min(1f, 448f / (max(w, h) + 2 * pad))
            val angle = Math.toRadians(m.angle.toDouble())
            // Degrees clockwise from up. The light source at 315° casts a southeast shadow.
            val x = if (glass) 0f else (-sin(angle) * distance * scale).toFloat()
            val y = if (glass) distance * scale else (cos(angle) * distance * scale).toFloat()
            val bounds = RectF(pad * scale, pad * scale, (pad+w) * scale, (pad+h) * scale)
            val corner = override?.coerceIn(0f, min(w, h) * .5f) ?: m.round(w.toFloat(), h.toFloat())
            val radius = corner * scale
            fun strength(color:Int, level:Float, target:Int):Int {
                if (level <= 1f) return ColorUtils.setAlphaComponent(color,(Color.alpha(color)*level).roundToInt())
                return ColorUtils.blendARGB(color, target, (level-1f)*.60f)
            }
            val high = if (m.dark && m.neo == 9) ColorUtils.blendARGB(m.face, Color.WHITE, .20f) else when (m.neo) {
                2 -> rgb(0x41454D)
                4, 5 -> Color.TRANSPARENT
                6 -> rgb(0x25282E)
                7, 8 -> 0x16ffffff
                9 -> ColorUtils.blendARGB(m.face, Color.WHITE, .54f)
                else -> Color.WHITE
            }
            val low = if (m.dark && m.neo == 9) ColorUtils.blendARGB(m.face, Color.BLACK, .55f) else when (m.neo) {
                0 -> rgb(0xB5BECF)
                1 -> rgb(0x979FAC)
                2 -> rgb(0x121519)
                3 -> rgb(0xD5D9E0)
                4 -> 0x554D5874
                5 -> 0x38617488
                9 -> ColorUtils.blendARGB(m.face, rgb(0x101520), .24f)
                else -> Color.BLACK
            }
            val bright = strength(high, m.gloss, Color.WHITE)
            val shade = strength(low, m.shadow, Color.BLACK)
            fun render(pressed: Boolean): Bitmap {
                val bmp = Bitmap.createBitmap(
                    ceil((w + 2*pad) * scale).toInt().coerceAtLeast(1),
                    ceil((h + 2*pad) * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
                )
                val c = Canvas(bmp)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                fun edge(col: Int, dx: Float, dy: Float, inner: Boolean, strength: Float = 1f, softness: Float = soft) {
                    if (Color.alpha(col) == 0 || strength == 0f) return
                    val blur = softness * scale
                    p.color = col
                    p.alpha = (p.alpha * strength).roundToInt().coerceIn(0, 255)
                    if (blur >= .01f) p.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                    if (inner) {
                        val inverse = Path().apply {
                            fillType = Path.FillType.EVEN_ODD
                            addRect(-bmp.width.toFloat(), -bmp.height.toFloat(), bmp.width * 2f, bmp.height * 2f, Path.Direction.CW)
                            addRoundRect(bounds, radius, radius, Path.Direction.CW)
                        }
                        c.save()
                        c.clipPath(Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) })
                        c.translate(dx, dy)
                        c.drawPath(inverse, p)
                        c.restore()
                    } else {
                        c.save()
                        c.translate(dx,dy)
                        c.drawRoundRect(bounds, radius, radius, p)
                        c.restore()
                    }
                    p.maskFilter = null
                }
                if (glass) {
                    edge(0x403B5062, x, y, false)
                    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    c.drawRoundRect(bounds, radius, radius, p)
                    return bmp
                }
                if (!pressed) {
                    edge(bright, -x, -y, false, softness = soft * max(1f,m.gloss))
                    edge(shade, x, y, false)
                }
                p.color = m.face
                c.drawRoundRect(bounds, radius, radius, p)
                if (pressed) {
                    edge(if (m.neo in 7..8) strength(0x31FFFFFF,m.gloss,Color.WHITE) else bright, -x, -y, true, m.press)
                    edge(shade, x, y, true, m.press)
                } else when (m.neo) {
                    4 -> {
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = .8f * m.dp * scale
                        p.color = strength(rgb(0xECEEF2),m.gloss,rgb(0xBEC6D6))
                        c.drawRoundRect(bounds, radius, radius, p)
                    }
                    5 -> {
                        edge(strength(0x29A5B2C8,m.shadow,0x66738698), x * .33f, y * .33f, true, softness = m.dp * 3)
                        edge(strength(0x1D94A0B5,m.gloss,0x558996AA), -x * .2f, -y * .2f, true, softness = m.dp * 1.5f)
                    }
                    7, 8 -> {
                        p.style = Paint.Style.STROKE
                        p.strokeWidth = max(.75f, .8f * m.dp * scale)
                        val dx = if (m.neo == 8) 0f else x
                        val dy = if (m.neo == 8 || (x == 0f && y == 0f)) 1f else y
                        val span = .5f * min(w, h) * scale / hypot(dx, dy)
                        p.shader = LinearGradient(bounds.centerX()-dx*span, bounds.centerY()-dy*span,
                            bounds.centerX()+dx*span, bounds.centerY()+dy*span, strength(0x1affffff, m.gloss,0x70ffffff), 0x00ffffff, Shader.TileMode.CLAMP)
                        c.drawRoundRect(bounds, radius, radius, p)
                    }
                }
                return bmp
            }
            val up = render(false)
            return Relief(w, h, pad, up, if (glass) up else render(true), override ?: -1f)
        }
    }
}
