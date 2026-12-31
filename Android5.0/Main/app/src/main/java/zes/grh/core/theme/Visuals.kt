package zes.grh.core.theme

import android.app.Activity
import android.app.WallpaperManager
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import android.content.*
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.*
import org.json.JSONObject
import zes.grh.core.icon.IconStore
import kotlin.math.min
import kotlin.math.roundToInt

/** Coordinates main-thread drawing with immutable backgrounds and icon assets prepared on IO. */
class Visuals(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val changed: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val density = activity.resources.displayMetrics.density
    private var material = Material(prefs, density, activity)

    /**
     * Process-wide last successfully built wallpaper bitmap. On devices where ENDCALL at Home
     * finishes the task and launches a new Home instance in the same process, reusing the last
     * matching bitmap avoids a brief fallback-frame flash while the async backdrop job finishes.
     */
    private companion object {
        @Volatile private var lastImage: Bitmap? = null
        @Volatile private var lastImageKey: String? = null
    }

    private fun wallpaperCacheKey(m: Material, w: Int, h: Int): String {
        val wallUri = prefs.getString("visual.wallUri", "") ?: ""
        return "${w}x${h}|${m.theme}|${m.source}|${m.dark}|${m.wallDim}|$wallUri|" +
            "${prefs.getInt("visual.base", 0)}|${prefs.getInt("visual.face", 0)}|${prefs.getInt("visual.alpha", 0)}"
    }
    private val icons = IconStore(activity.applicationContext, prefs, scope, ::notifyFrame)
    private val iconShadows = IconShadows(scope, ::notifyFrame)
    private val editor by lazy { VisualEditor(activity, prefs, this, icons, scope) }
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stamp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val display = RectF()
    private val dest = RectF()
    private var image: Bitmap? = null
    /** Neumorphism (theme 1) embossed tile stamps only; Glass never appears here. */
    private var reliefs = emptyArray<Relief>()
    /** Glass (theme 2) shadow rims, kept apart from the neumorphic relief family. */
    private var glassRims = emptyArray<Relief>()
    private var job: Job? = null
    private var prepared: List<Pair<Int, Int>>? = null
    /** Corner radius (px) baked into the current relief / glass-rim stamps; null = material. */
    private var preparedCorner: Float? = null
    private var queued = false
    private var showingWallpaper: Boolean? = null
    /** Last concrete window background installed by [updateWindow] (opaque for solid/custom). */
    private var windowSurfaceBackground: Int? = null
    private val refresh = Runnable {
        queued = false
        if (scope.isActive && !activity.isFinishing) changed()
    }
    private val wallpaperUpdates = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            BackdropBlurCache.invalidate()
            if (material.source == 1 && material.blur) refreshMaterials()
            scheduleColors()
        }
    }

    private val componentChanges = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) = scheduleColors()
        override fun onLowMemory() = trim()
    }
    private var colorsJob: Job? = null
    private var detachColors: (() -> Unit)? = null
    private fun scheduleColors() {
        // System-wallpaper changes keep the same Material (source 1 has no cached bitmap), so
        // invalidate the Auto ink cache explicitly to force re-sampling.
        ModernWallpaperTone.invalidate()
        autoInkCacheValid = false
        val latest = Material(prefs, density, activity)
        if (latest.polarity != material.polarity) {
            colorsJob?.cancel()
            update()
            editor.colorsChanged()
            return
        }
        if (material.palette == null) return
        colorsJob?.cancel()
        colorsJob = scope.launch {
            refreshColors()
            // The wallpaper event may precede the new resource overlay.
            delay(650)
            refreshColors()
        }
    }

    private fun refreshColors() {
        val updated = Material(prefs,density,activity)
        if (updated.polarity != material.polarity) {
            // Follow-system night mode changes while the launcher is paused. Adopt the
            // new material now; the following prepare() rebuilds backdrop and reliefs.
            material=updated
            syncIconShadow()
            observePalette()
            updateWindow()
            prepared=null
            editor.colorsChanged()
            return
        }
        val old = material.palette ?: return
        if (updated.palette == old) return
        material = updated
        syncIconShadow()
        notifyFrame()
        editor.colorsChanged()
    }

    private fun syncIconShadow() {
        val m = material
        iconShadows.configure(m.iconShadow, m.iconShadowIntensity, m.iconShadowOffset, m.iconShadowSoft, m.iconShadowAngle)
    }

    private fun observePalette() {
        if (Build.VERSION.SDK_INT >= 31 && material.palette?.fromSystem == true) {
            if (detachColors == null) detachColors = runCatching {
                observeSystemColors(activity.applicationContext, ::scheduleColors)
            }.getOrNull()
        } else {
            detachColors?.invoke()
            detachColors = null
        }
    }

    init {
        activity.applicationContext.registerComponentCallbacks(componentChanges)
        observePalette()
        zes.grh.core.systembars.ProtectedSystemBroadcastReceiver.register(
            activity, wallpaperUpdates, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED)
        )
        syncIconShadow()
        updateWindow()
    }

    internal val colors: DynamicColors? get() = material.palette
    val ink: Int get() = material.ink
    /** Home text ink (Auto / Light / Dark / Preset / Custom RGB), separate from chrome ink. */
    val textInk: Int get() =
        if (material.homeTextMode == TextColorPolicy.MODE_AUTO) resolveAutoTextInk()
        else material.homeTextInk
    /** Paint-only subtle shadow for Auto-over-wallpaper Home labels. */
    val textAutoShadow: Boolean get() =
        if (material.homeTextMode == TextColorPolicy.MODE_AUTO && material.source != 0) {
            resolveAutoTextInk()
            autoTextShadowCache
        } else material.homeTextAutoShadow
    val accent: Int get() = material.accent
    // Modern over a dark system wallpaper uses light ink; give its softkey bar / dialogs a
    // matching dark surface (the 0%-transparent tile face itself is not a usable bar color).
    val surface: Int get() = if (material.modernDarkWallpaper) rgb(0x1C1F24) else rgb(material.face)
    val labels: Boolean get() = material.labels
    val iconScale: Float get() = material.scale
    val labelSp: Float get() = material.labelSp
    val radius: Float get() = material.radius
    val isGlass: Boolean get() = material.glass
    val dark: Boolean get() = material.dark
    val lightGrey: Boolean get() = material.lightGrey
    /** Non-dark Glass whose Home draws its own light gradient/frost and uses dark auto ink. */
    val glassLightAutoDark: Boolean get() = material.glassLightAutoDark
    /**
     * True when the actual Home surface resolves light, for status-bar AUTO polarity and the
     * OEM white-icon shadow. Non-dark Glass with solid/no wallpaper is a light gradient even
     * though [lightGrey]/[flatBackground] carry the dark-grey fallback values.
     */
    val homeSurfaceIsLight: Boolean get() {
        val m = material
        if (m.source != 0) {
            if (m.glass) {
                return m.glassLightAutoDark || (!m.dark && !m.lightGrey)
            }
            // For Flat, Modern, and any non-Glass wallpaper Home, the status bar sits directly
            // over the wallpaper (plus any scrim), independent of tile label ink mode.
            val bg = sampledBackdropColor()
            if (bg != null) {
                val statusInk = LockScreenInkPolicy.chooseInk(bg, 0) { backgroundScrimForInk(it) }
                return ColorUtils.calculateLuminance(statusInk) < 0.4
            }
            if (m.homeTextMode == TextColorPolicy.MODE_AUTO) {
                return ColorUtils.calculateLuminance(textInk) < .4
            }
        }
        if (!m.glass && (m.flat || m.modern) && !m.dark && !m.lightGrey) {
            return ColorUtils.calculateLuminance(m.flatBackground) > 0.35
        }
        return material.glassLightAutoDark ||
            (!material.dark && !material.lightGrey &&
                ColorUtils.calculateLuminance(material.ink) < .4)
    }
    /** Opaque solid backdrop for this theme; ignores wallpaper images and glass blur. */
    val flatBackground: Int get() = material.flatBackground
    /** True when Home is painted over a system/custom wallpaper image rather than a solid colour. */
    val hasWallpaperBackdrop: Boolean get() = material.source != 0
    /**
     * True for a live system-wallpaper Home (transparent window + FLAG_SHOW_WALLPAPER). Board
     * must clear its full clip before drawing in this mode: with the Modern theme's transparent
     * tiles the mode may paint only a translucent tint, so a previous frame's pixels otherwise
     * remain underneath (ghosting while scrolling / after the App Drawer).
     */
    val clearsSystemWallpaperFrame: Boolean get() =
        material.source == HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER
    /**
     * Opaque base colour under [background]. Full-screen overlays (the app drawer) paint
     * this first so the desktop never leaks through wallpaper-style transparent backdrops.
     */
    val backdropBase: Int get() = rgb(material.base)

    private fun notifyFrame() {
        if (!queued && scope.isActive) {
            queued = true
            activity.window.decorView.postOnAnimation(refresh)
        }
    }

    internal fun updateWindow() {
        // Only a real live system wallpaper may use FLAG_SHOW_WALLPAPER + a transparent
        // window. Solid / LIGHT_GREY / custom-bitmap backdrops are painted by Home itself
        // and must keep an opaque window background: otherwise F-03L's Android 8.1 idle
        // keyguard (which hides the OEM NavigationBar while the keyguard is showing) exposes
        // the ROM's default system wallpaper in the 96 px softkey strip. A solid/custom Home
        // must therefore not carry the flag at all (native motion no longer adds it); it also
        // gets an opaque flat window background. Only live system wallpaper (source 1) pairs
        // transparent + FLAG_SHOW_WALLPAPER. Verified on F-03L both on ADB wake and on the
        // physical-wake keyguard state: Home is hidden (mViewVisibility=GONE), no wallpaper leaks.
        val show = HomeWindowSurfacePolicy.usesSystemWallpaperFlag(material.source)
        val desiredBackground = HomeWindowSurfacePolicy.windowBackgroundColor(material.source, material.flatBackground)
        val flag = WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        val flagsChanged = showingWallpaper != show
        val backgroundChanged = windowSurfaceBackground != desiredBackground
        if (flagsChanged || backgroundChanged) {
            activity.window.setBackgroundDrawable(ColorDrawable(desiredBackground))
            if (show) activity.window.addFlags(flag) else activity.window.clearFlags(flag)
            showingWallpaper = show
            windowSurfaceBackground = desiredBackground
        }
    }

    /**
     * [cornerRadiusPx] optionally bakes a drawer-only tile corner into the relief / glass-rim
     * stamps without touching Home's prefs. null (every existing caller) keeps the exact
     * previous behaviour: the live material radius and a wildcard stamp family.
     */
    fun prepare(w: Int, h: Int, sizes: List<Pair<Int, Int>>, cornerRadiusPx: Float? = null) {
        if (w <= 0 || h <= 0 || !scope.isActive) return
        // Also refresh on resume, including overlays changed while our process was cached.
        refreshColors()
        val m = material
        val corner = cornerRadiusPx?.coerceAtLeast(0f)
        // Retain the actual geometry even while flat. A theme switch can happen without a layout pass.
        val targets = sizes.asSequence().filter { it.first > 0 && it.second > 0 }.distinct().take(8).sortedWith(
                compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second }
            ).toList()
        if (image?.isRecycled == true) {
            image = null
            brush.shader = null
            prepared = null
        }
        if (w == display.width().toInt() && h == display.height().toInt() &&
            targets == prepared && corner == preparedCorner) return
        display.set(0f, 0f, w.toFloat(), h.toFloat())
        prepared = targets
        preparedCorner = corner
        job?.cancel()
        if (m.flat && m.source != 2) return
        val cacheKey = wallpaperCacheKey(m, w, h)
        if (m.source == 2 && image == null) {
            val cached = lastImage
            if (cached != null && !cached.isRecycled && lastImageKey == cacheKey) {
                image = cached
                notifyFrame()
            }
        }
        job = scope.launch {
            val (wall, stamps) = withContext(Dispatchers.IO) {
                val built = runCatching { Backdrop.create(activity.applicationContext, m, w, h) }.getOrNull()
                val stamps = if (m.flat || m.modern) emptyArray<Relief>() else targets.mapNotNull { (cw, ch) ->
                    ensureActive()
                    runCatching { Relief.create(m, cw, ch, corner) }.getOrNull()
                }.toTypedArray()
                built to stamps
            }
            image = wall?.wall
            if (m.source == 2 && wall?.wall != null && !wall.wall.isRecycled) {
                lastImage = wall.wall
                lastImageKey = cacheKey
            }
            brush.shader = wall?.blurred?.let { b ->
                BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(w.toFloat()/b.width, h.toFloat()/b.height) })
                }
            }
            if (m.glass) {
                glassRims = stamps
                reliefs = emptyArray()
            } else {
                reliefs = stamps
                glassRims = emptyArray()
            }
            notifyFrame()
        }
    }

    // Home Auto ink follows the rendered wallpaper/backdrop brightness by sampling the active
    // wallpaper (or system WallpaperColors), evaluating candidate scrims, and choosing the
    // higher-contrast neutral ink. Explicit Light/Dark/Preset/Custom text stays untouched.
    private var autoInkCacheValid = false
    private var autoInkCacheMaterial: Material? = null
    private var autoInkCacheImage: Bitmap? = null
    private var autoInkCacheValue = 0
    private var autoInkCacheFlatOpaque = true
    private var autoTextShadowCache = false

    /** Any value < 100 in a tileId->opacity JSON map. Explicit 100 entries are opaque. */
    private fun anyOpacityBelow100(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw == "{}") return false
        return try {
            val o = JSONObject(raw); val it = o.keys()
            while (it.hasNext()) {
                if (o.optInt(it.next(), 100) in 0..99) return true
            }
            false
        } catch (_: Exception) {
            true // malformed old value: stay conservative and sample the backdrop
        }
    }

    /** Any per-tile layer override with bgOpacity < 100 (bgOpacity=100 stays opaque). */
    private fun anyTileBgOpacityBelow100(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw == "{}") return false
        return try {
            val o = JSONObject(raw); val it = o.keys()
            while (it.hasNext()) {
                val child = o.optJSONObject(it.next()) ?: continue
                if (child.has("bgOpacity") && child.optInt("bgOpacity", 100) in 0..99) return true
            }
            false
        } catch (_: Exception) {
            true
        }
    }

    /** True when no Flat tile/layer JSON override lowers any tile below 100% opacity. */
    private fun flatTilesAreOpaque(): Boolean {
        if (prefs.getInt("tile.bgOpacity", 100) < 100) return false
        if (anyOpacityBelow100(prefs.getString("tile.opacity", "{}"))) return false
        return !anyTileBgOpacityBelow100(prefs.getString("tile.layerOverrides", "{}"))
    }

    private fun resolveAutoTextInk(): Int {
        val m = material
        if (m.source == 0 || m.palette != null) {
            autoTextShadowCache = m.homeTextAutoShadow &&
                ColorUtils.calculateLuminance(m.homeTextInk) >= 0.4
            return m.homeTextInk
        }
        // Glass labels sit on the frosted glass face, not on the raw wallpaper behind it.
        // Sampling an ocean photo made light Glass choose white-on-pale-glass (1.7–2.3:1);
        // and lightGrey Glass is a medium/dark glass face (default polarity) that needs light
        // ink. So: light Glass -> dark ink; lightGrey/dark Glass -> material.ink.
        if (m.glass) {
            val ink = if (!m.dark && !m.lightGrey) 0xFF22282F.toInt() else m.ink
            autoTextShadowCache = m.homeTextAutoShadow &&
                ColorUtils.calculateLuminance(ink) >= 0.4
            return ink
        }
        // Flat keeps opaque tiles by default: labels sit on the tile face, not the wallpaper,
        // so its tile-derived ink (Dark on light Flat, Light on lightgrey/dark Flat) is the
        // correct Auto colour. Sampling the ocean behind white 100% tiles would pick white
        // labels on white tiles. Only translucent Flat tiles (opacity < 100) follow wallpaper.
        // Include the per-tile/layer opacity state in the cache check: changing a tile's
        // opacity through the context menu only calls board.invalidate(), not a Material
        // rebuild, so a cached wash would otherwise keep the old ink until restart.
        val flatOpaque = m.theme == ThemePolicy.FLAT &&
            prefs.getInt("visual.alpha", 100) >= 100 && flatTilesAreOpaque()
        val img = image?.takeUnless { it.isRecycled }
        if (autoInkCacheValid && autoInkCacheMaterial === m && autoInkCacheImage === img &&
            autoInkCacheFlatOpaque == flatOpaque) {
            return autoInkCacheValue
        }
        val ink = if (flatOpaque) {
            m.ink
        } else {
            val bg = sampledBackdropColor()
            if (bg != null) {
                LockScreenInkPolicy.chooseInk(bg, 0) { candidate -> backgroundScrimForInk(candidate) }
            } else m.homeTextInk
        }
        autoInkCacheValue = ink
        autoTextShadowCache = m.homeTextAutoShadow &&
            ColorUtils.calculateLuminance(ink) >= 0.4
        autoInkCacheMaterial = m
        autoInkCacheImage = img
        autoInkCacheFlatOpaque = flatOpaque
        autoInkCacheValid = true
        return ink
    }

    /**
     * Average colour of the backdrop drawn by LockScreen via [background]. Because the lock
     * page is not frosted Glass, its auto text ink follows the rendered backdrop (wallpaper,
     * solid glass, or mask) rather than [Material.ink]. Returns null when the source cannot
     * be sampled yet so callers can fall back cleanly.
     */
    fun sampledBackdropColor(): Int? {
        val bmp = image
        if (bmp != null && !bmp.isRecycled) {
            val px = IntArray(64)
            var i = 0
            for (yy in 0 until 8) for (xx in 0 until 8) {
                val x = ((xx + 0.5f) * bmp.width / 8f).toInt().coerceIn(0, bmp.width - 1)
                val y = ((yy + 0.5f) * bmp.height / 8f).toInt().coerceIn(0, bmp.height - 1)
                px[i++] = bmp.getPixel(x, y)
            }
            return LockScreenInkPolicy.averageColor(px)
        }
        if (material.source == 1) {
            val light = ModernWallpaperTone.light(activity) ?: return null
            return if (light) 0xFFE7EAED.toInt() else 0xFF1E2328.toInt()
        }
        if (material.source == 2) return null
        // Glass solid has no wallpaper bitmap before the async gradient is prepared;
        // non-dark Glass resolves to a light gradient via glassLightAutoDark.
        if (material.glass && material.glassLightAutoDark) return 0xFFC6D2DC.toInt()
        return material.flatBackground
    }

    /** Exact scrim [background] adds for [scrimInk] (tone / depth / Glass blur aware). */
    fun backgroundScrimForInk(scrimInk: Int): Int = BackdropScrimPolicy.scrim(
        tone = material.backdropTone,
        depthPct = material.wallDim,
        textInk = scrimInk,
        hasWallpaper = material.source != 0,
        systemWallpaper = material.source == 1,
        glassBlur = material.glass && material.blur,
        darkTheme = material.dark
    )

    fun background(c: Canvas, scrimInk: Int = material.homeTextInk) {
        val m=material
        val wall = image?.takeUnless { it.isRecycled }
        if (wall != null) c.drawBitmap(wall, null, display, stamp)
        else if (m.source != 1) c.drawColor(m.base)
        if (m.source != 0) m.palette?.let { c.drawColor(it.wallpaperTint) }
        // User-adjustable scrim polarity/depth applies uniformly to the real system wallpaper
        // (shown through FLAG_SHOW_WALLPAPER), custom local images and Glass blur. Defaults
        // (Auto + depth 0) keep the legacy gentle dark fallback for a non-dynamic system
        // wallpaper so labels remain legible; BackdropScrimPolicy owns the exact rules.
        val scrim = BackdropScrimPolicy.scrim(
            tone = material.backdropTone,
            depthPct = material.wallDim,
            textInk = scrimInk,
            hasWallpaper = material.source != 0,
            systemWallpaper = material.source == HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER,
            glassBlur = material.glass && material.blur,
            darkTheme = material.dark
        )
        if (scrim != 0) c.drawColor(scrim)
    }

    /**
     * [cornerRadiusPx] optionally overrides the tile's rounded corner for this draw only
     * (App Drawer tile cards / plates); null keeps the exact previous material-radius path.
     * The override must match the corner baked in [prepare]; relief / glass-rim stamps are
     * selected per corner family so Home's own tiles cannot pick up a drawer radius.
     */
    fun tile(c: Canvas, rect: RectF, pressed: Boolean, alphaOverride: Int? = null, cornerRadiusPx: Float? = null) {
        val m = material
        val w = rect.width()
        val h = rect.height()
        if (w <= 0f || h <= 0f) return
        // Background opacity 0% skips fill, border, shadow, relief, and glass blur completely.
        if (alphaOverride != null && alphaOverride <= 0) return
        val corner = cornerRadiusPx?.coerceAtLeast(0f)
        val r = corner?.coerceIn(0f, min(w, h) * .5f) ?: m.round(w, h)
        val effAlpha = alphaOverride?.coerceIn(0, 100)
        // Neumorphism (theme 1) is the only material drawn with embossed relief stamps.
        // Glass (theme 2) is deliberately excluded here: it uses its own shadow rim and
        // frosted blur below, so a glass tile can never stack the neumorphic relief.
        if (!m.flat && !m.glass && !m.modern) {
            for (asset in reliefs) {
                if (asset.fits(w.roundToInt(), h.roundToInt(), corner)) {
                    if (effAlpha != null) {
                        val old = stamp.alpha
                        stamp.alpha = (effAlpha * 255 / 100)
                        asset.draw(c, rect, pressed, dest, stamp)
                        stamp.alpha = old
                    } else asset.draw(c, rect, pressed, dest, stamp)
                    return
                }
            }
        }
        if (m.glass) {
            for (rim in glassRims) {
                if (rim.fits(w.roundToInt(), h.roundToInt(), corner)) {
                    if (effAlpha != null) {
                        val old = stamp.alpha
                        stamp.alpha = (effAlpha * 255 / 100)
                        rim.draw(c, rect, pressed, dest, stamp)
                        stamp.alpha = old
                    } else rim.draw(c, rect, pressed, dest, stamp)
                    break
                }
            }
        }
        if (m.glass && brush.shader != null) {
            val dim = if (m.source == 2) m.wallDim else 0
            val scaleFactor = (effAlpha ?: 100) / 100f
            if (dim > 0 || effAlpha != null) {
                val old = brush.alpha
                brush.alpha = (old * ((100 - dim) / 100f) * scaleFactor).roundToInt().coerceIn(0, 255)
                c.drawRoundRect(rect, r, r, brush)
                brush.alpha = old
            } else c.drawRoundRect(rect, r, r, brush)
        }
        tint.color = if (effAlpha != null)
            ColorUtils.setAlphaComponent(m.face, effAlpha * 255 / 100) else m.face
        c.drawRoundRect(rect, r, r, tint)
        if (pressed) {
            tint.color = if (m.palette != null) (m.accent and 0x00ffffff) or 0x0c000000
                else if (m.ink == rgb(0xF3F5F8)) 0x20ffffff else 0x11000000
            c.drawRoundRect(rect, r, r, tint)
        }
    }

    fun icon(component: ComponentName): Bitmap? = icons.get(component)
    fun glyphIcon(id: String): Bitmap? = icons.glyph(id)
    /** Low-priority background pre-warm so the first drawer open/paging hits the RAM tier. */
    fun prewarmIcons(components: List<ComponentName>) = icons.prewarm(components)
    /** Targeted package invalidation (install/update/remove); other apps keep their RAM+disk. */
    fun invalidateIcons(packageName: String) = icons.invalidatePackage(packageName)
    /** RUNNING_LOW: retain the hotter half of the icon RAM cache. Disk stays intact. */
    fun trimIconCacheToHalf() = icons.trimToHalf()
    /** RUNNING_CRITICAL / onLowMemory: drop icon RAM only; disk cache remains for instant reload. */
    fun clearIconMemoryCache() = icons.clearMemoryCache()
    fun editGlyph(id: String) = editor.editGlyph(id)
    /** Draws the cached soft silhouette behind an app icon on top of its tile. */
    fun drawIconShadow(c: Canvas, icon: Bitmap, bounds: RectF, forceEnable: Boolean = false) {
        if (!forceEnable && !material.iconShadow) return
        iconShadows.draw(c, icon, bounds)
    }
    suspend fun colorGroup(component:ComponentName) = icons.colorGroup(component)
    fun clearIcons() = icons.invalidateAll()
    fun themeSettings(host: android.widget.LinearLayout? = null) = editor.themeSettings(host)
    fun iconSettings(host: android.widget.LinearLayout? = null) = editor.iconSettings(host)
    fun editIcon(component: ComponentName) = editor.editIcon(component)
    fun result(code: Int, uri: Uri?) = editor.result(code, uri)

    private fun releaseSurfaces() {
        job?.cancel()
        image = null
        brush.shader = null
        prepared = null
        reliefs = emptyArray()
        glassRims = emptyArray()
    }

    private fun refreshMaterials() {
        val sizes = prepared
        val corner = preparedCorner
        releaseSurfaces()
        if (sizes != null) prepare(display.width().toInt(), display.height().toInt(), sizes, corner)
        notifyFrame()
    }

    internal fun update(reloadIcons: Boolean = false, repaint: Boolean = true) {
        BackdropBlurCache.invalidate()
        material = Material(prefs, density, activity)
        syncIconShadow()
        observePalette()
        if (reloadIcons) clearIcons()
        updateWindow()
        if (repaint) refreshMaterials() else notifyFrame()
    }

    fun reload() = update(reloadIcons = true)

    fun trim() {
        iconShadows.clear()
        BackdropBlurCache.invalidate()
        // Releasing the active backdrop while visible leaves an empty scene until resume.
        if (activity.window.decorView.windowVisibility != android.view.View.VISIBLE) releaseSurfaces()
    }

    fun destroy() {
        scope.cancel()
        activity.window.decorView.removeCallbacks(refresh)
        detachColors?.invoke()
        detachColors = null
        runCatching { activity.applicationContext.unregisterComponentCallbacks(componentChanges) }
        runCatching { activity.unregisterReceiver(wallpaperUpdates) }
        icons.clear()
        iconShadows.clear()
        BackdropBlurCache.invalidate()
        releaseSurfaces()
    }
}

@RequiresApi(31)
private fun observeSystemColors(context: Context, notify: () -> Unit): () -> Unit {
    val manager = WallpaperManager.getInstance(context)
    val listener = WallpaperManager.OnColorsChangedListener { _, which ->
        if ((which and WallpaperManager.FLAG_SYSTEM) != 0) notify()
    }
    manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
    return { runCatching { manager.removeOnColorsChangedListener(listener) }; Unit }
}
