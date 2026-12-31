package zes.grh.core.theme

import android.content.SharedPreferences
import android.graphics.Color
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Pure-JVM policy and atomic contrast token resolver for the Unified Internal UI Backdrop
 * (Settings, Sub-pages, Full-Screen Pickers/Dialogs, Control Center, Weather, Music Control).
 *
 * Home and App Drawer are intentionally untouched by these preferences.
 *
 * Preferences (registered in `BackupCatalog` for full `.vhlbackup` round-trip):
 *  - `ui.backdropMode`: `0` = [MODE_SOLID] (factory default), `1` = [MODE_FOLLOW_HOME]
 *  - `ui.backdropBlur`: `0..100` blur strength percent (default `50`)
 *  - `ui.backdropTextColor`: `0` = [TEXT_BLACK] (default), `1` = [TEXT_WHITE]
 */
object InternalBackdropPolicy {
    const val KEY_MODE = "ui.backdropMode"
    const val KEY_BLUR = "ui.backdropBlur"
    const val KEY_TEXT_COLOR = "ui.backdropTextColor"

    const val MODE_SOLID = 0
    const val MODE_FOLLOW_HOME = 1
    const val DEFAULT_MODE = MODE_SOLID

    const val BLUR_MIN = 0
    const val BLUR_MAX = 100
    const val BLUR_STEP = 5
    const val DEFAULT_BLUR = 50

    const val TEXT_BLACK = 0
    const val TEXT_WHITE = 1
    const val DEFAULT_TEXT_COLOR = TEXT_BLACK

    /** High-contrast neutral inks matching `UI_DESIGN_SPEC.md` (no pure harsh black/muddy grey). */
    const val INK_BLACK: Int = 0xFF141619.toInt()
    const val INK_WHITE: Int = 0xFFF5F7FA.toInt()

    val MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_backdrop_mode_solid",
        "settings_v2_backdrop_mode_follow_home"
    )

    val TEXT_COLOR_LABEL_KEYS: List<String> = listOf(
        "settings_v2_backdrop_text_black",
        "settings_v2_backdrop_text_white"
    )

    fun normalizeMode(raw: Int): Int =
        if (raw == MODE_FOLLOW_HOME) MODE_FOLLOW_HOME else MODE_SOLID

    fun normalizeBlur(raw: Int): Int = raw.coerceIn(BLUR_MIN, BLUR_MAX)

    fun normalizeTextColor(raw: Int): Int =
        if (raw == TEXT_WHITE) TEXT_WHITE else TEXT_BLACK

    fun mode(prefs: SharedPreferences): Int =
        normalizeMode(prefs.getInt(KEY_MODE, DEFAULT_MODE))

    fun isFollowHome(prefs: SharedPreferences): Boolean = mode(prefs) == MODE_FOLLOW_HOME

    fun setMode(prefs: SharedPreferences, value: Int): Int {
        val clean = normalizeMode(value)
        prefs.edit().putInt(KEY_MODE, clean).apply()
        return clean
    }

    fun nextMode(prefs: SharedPreferences, dir: Int): Int =
        setMode(prefs, if (mode(prefs) == MODE_SOLID) MODE_FOLLOW_HOME else MODE_SOLID)

    fun blurPercent(prefs: SharedPreferences): Int =
        normalizeBlur(prefs.getInt(KEY_BLUR, DEFAULT_BLUR))

    fun setBlurPercent(prefs: SharedPreferences, value: Int): Int {
        val clean = normalizeBlur(value)
        prefs.edit().putInt(KEY_BLUR, clean).apply()
        return clean
    }

    fun textColorMode(prefs: SharedPreferences): Int =
        normalizeTextColor(prefs.getInt(KEY_TEXT_COLOR, DEFAULT_TEXT_COLOR))

    fun isTextBlack(prefs: SharedPreferences): Boolean = textColorMode(prefs) == TEXT_BLACK

    fun setTextColorMode(prefs: SharedPreferences, value: Int): Int {
        val clean = normalizeTextColor(value)
        prefs.edit().putInt(KEY_TEXT_COLOR, clean).apply()
        return clean
    }

    fun nextTextColorMode(prefs: SharedPreferences, dir: Int): Int =
        setTextColorMode(prefs, if (textColorMode(prefs) == TEXT_BLACK) TEXT_WHITE else TEXT_BLACK)

    /**
     * Maps `0..100%` blur slider onto a downsampled StackBlur pixel radius (`0..24` on a
     * `<=180px` wide canvas produces glass-like Gaussian diffusion at 100% and crisp clarity at 0%).
     */
    fun stackBlurRadius(blurPercent: Int, downsampledMaxSide: Int = 180): Int {
        val pct = normalizeBlur(blurPercent)
        if (pct <= 0) return 0
        val maxRadius = (downsampledMaxSide / 7.5f).roundToInt().coerceIn(8, 28)
        return ((pct / 100f) * maxRadius).roundToInt().coerceIn(1, maxRadius)
    }

    /**
     * Calibrated translucent frosted scrim layered over the blurred wallpaper (or over the live
     * system wallpaper in Layer C when the OS restricts reading wallpaper pixels without storage
     * permission). Scales smoothly with [blurPercent] so 0% stays clearest while 100% looks
     * deeply frosted, and guarantees readable contrast for Black vs White text.
     *
     * Full-screen panels avoid live-Home bleed in two complementary ways: a real custom/system
     * wallpaper snapshot is blurred on its own (no Home icon layer), and when the OS blocks that
     * pixel read `BackdropBlurCache` switches to an independent solid tonal panel. The strong
     * `isLiveFallback` veil below remains for that solid-panel path. A real blurred
     * [wallpaperOnly] bitmap gets a slightly deeper protective veil (31–52% instead of 20–46%)
     * so white text clears 4.5:1 on the bright ocean crests at 5% blur while the photo still
     * reads clearly; a solid Home surface keeps the lighter historical veil.
     */
    fun frostedScrimColor(
        textIsBlack: Boolean,
        blurPercent: Int,
        isLiveFallback: Boolean,
        wallpaperOnly: Boolean = false
    ): Int {
        val pct = normalizeBlur(blurPercent) / 100f
        val alphaFloat = if (isLiveFallback) {
            // Solid Layer C panel: 0% -> 68–70% veil for contrast safety; 100% -> 86%.
            if (textIsBlack) 0.70f + pct * 0.18f else 0.68f + pct * 0.18f
        } else if (wallpaperOnly) {
            // Real StackBlur wallpaper-only bitmap (Modern ocean / custom image): a 5% blur
            // still leaves bright waves, so use 31–52% (white text) / 33–52% (black text).
            if (textIsBlack) 0.32f + pct * 0.20f else 0.30f + pct * 0.22f
        } else {
            // Home solid surface: 0% -> 20–22%, 100% -> 46–48% alpha for readable overlay text.
            if (textIsBlack) 0.22f + pct * 0.26f else 0.20f + pct * 0.26f
        }
        val alpha = (alphaFloat.coerceIn(0f, 0.90f) * 255f).roundToInt()
        val rgb = if (textIsBlack) 0x00F8FAFC else 0x000E1116
        return (alpha shl 24) or rgb
    }

    /** Minimum contrast required for internal follow-home panel ink. */
    const val MIN_FOLLOW_TEXT_CONTRAST = 4.8

    /**
     * Contrast guard for follow-home panels. Because `ui.backdropTextColor` is an explicit
     * user choice, dark ink on a dark Home or light ink on a light Home can fall below 4.5:1.
     * Keeps the current scrim when already readable, and otherwise raises only the alpha of
     * the same tint until the selected ink reaches the target contrast.
     *
     * Monotonic by design: combinations that already pass keep their baseline scrim unchanged.
     */
    fun contrastSafeScrimForSolid(
        background: Int,
        textIsBlack: Boolean,
        baseScrim: Int,
        minimum: Double = MIN_FOLLOW_TEXT_CONTRAST
    ): Int = contrastSafeScrimForBackgrounds(
        intArrayOf(background),
        textIsBlack,
        baseScrim,
        minimum,
        requiredFraction = 1.0
    )

    /**
     * Sampled-background variant for real blurred wallpaper bitmaps. Requires at least
     * [requiredFraction] of sampled pixels (default 95%) to reach [minimum] contrast with the
     * selected ink; searches only upward from the base scrim alpha so already-approved looks
     * are preserved byte-for-byte where they qualify.
     */
    fun contrastSafeScrimForBackgrounds(
        backgrounds: IntArray,
        textIsBlack: Boolean,
        baseScrim: Int,
        minimum: Double = MIN_FOLLOW_TEXT_CONTRAST,
        requiredFraction: Double = 0.95
    ): Int {
        if (backgrounds.isEmpty()) return baseScrim
        val ink = if (textIsBlack) INK_BLACK else INK_WHITE
        val tint = baseScrim and 0x00FFFFFF
        val opaqueTint = 0xFF000000.toInt() or tint
        val startAlpha = (baseScrim ushr 24).coerceIn(0, 255)
        val needed = ceil(backgrounds.size * requiredFraction.coerceIn(0.0, 1.0))
            .toInt().coerceIn(1, backgrounds.size)

        fun passes(alpha: Int): Boolean {
            var ok = 0
            val fraction = alpha / 255f
            for (bg in backgrounds) {
                val mixed = DialogFocus.blend(0xFF000000.toInt() or bg, opaqueTint, fraction)
                if (DialogFocus.contrastRatio(ink, mixed) >= minimum) {
                    ok++
                    if (ok >= needed) return true
                }
            }
            return false
        }

        if (passes(startAlpha)) return baseScrim
        var lo = startAlpha
        var hi = 255
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (passes(mid)) hi = mid else lo = mid + 1
        }
        return (lo shl 24) or tint
    }

    /**
     * Atomic visual token bundle for an internal functional screen.
     *
     * Every foreground element (titles, row labels, secondary text, icons, checkboxes, radios,
     * sliders, focus bars, `SoftkeyBarView`) AND `SystemBarsHelper` status/navigation bar icon
     * polarity derive from this single snapshot so Black vs White text switches cleanly together.
     */
    data class Tokens(
        val surface: Int,
        val ink: Int,
        val secondaryInk: Int,
        val mutedInk: Int,
        val accent: Int,
        val focusFill: Int,
        val focusBar: Int,
        val divider: Int,
        val dark: Boolean,
        val lightStatusIcons: Boolean,
        val followHome: Boolean,
        val blurPercent: Int,
        val textIsBlack: Boolean
    )

    fun resolveTokens(prefs: SharedPreferences, systemNight: Boolean): Tokens {
        val follow = isFollowHome(prefs)
        val blur = blurPercent(prefs)
        if (!follow) {
            val polarity = ThemePolarity.resolveAppUi(prefs, systemNight)
            val surface = ThemePolarity.appUiSurface(polarity)
            val dark = DialogFocus.isDarkSurface(surface)
            val ink = when (polarity) {
                ThemePolarity.DARK -> INK_WHITE
                ThemePolarity.LIGHT_GREY -> ThemePolarity.LIGHT_GREY_INK
                else -> INK_BLACK
            }
            val rawAccent = UiAccent.forSurface(prefs, surface)
            val accent = runCatching { DialogFocus.ensureContrast(rawAccent, surface, 4.5) }
                .getOrDefault(rawAccent)
            val secondary = withAlpha(ink, if (dark) 186 else 166)
            val muted = withAlpha(ink, if (dark) 142 else 132)
            val focusFill = withAlpha(accent, if (dark) 36 else 24)
            val divider = withAlpha(ink, if (dark) 32 else 22)
            return Tokens(
                surface = surface,
                ink = ink,
                secondaryInk = secondary,
                mutedInk = muted,
                accent = accent,
                focusFill = focusFill,
                focusBar = accent,
                divider = divider,
                dark = dark,
                lightStatusIcons = !dark,
                followHome = false,
                blurPercent = blur,
                textIsBlack = !dark
            )
        }

        val blackText = isTextBlack(prefs)
        // Virtual reference backdrop luminance matching the chosen text polarity so every WCAG
        // contrast calculation aligns atomically with Black vs White foreground ink.
        val refSurface = if (blackText) 0xFFF2F5F8.toInt() else 0xFF14181F.toInt()
        val ink = if (blackText) INK_BLACK else INK_WHITE
        val rawAccent = UiAccent.effective(prefs, dark = !blackText)
        val accent = runCatching { DialogFocus.ensureContrast(rawAccent, refSurface, 4.5) }
            .getOrDefault(rawAccent)
        // High-contrast secondary ink (never muddy grey over blurred wallpapers).
        val secondary = withAlpha(ink, if (blackText) 214 else 218)
        val muted = withAlpha(ink, if (blackText) 172 else 178)
        val focusFill = withAlpha(accent, if (blackText) 36 else 54)
        val divider = withAlpha(ink, if (blackText) 42 else 46)
        return Tokens(
            surface = refSurface,
            ink = ink,
            secondaryInk = secondary,
            mutedInk = muted,
            accent = accent,
            focusFill = focusFill,
            focusBar = accent,
            divider = divider,
            dark = !blackText,
            lightStatusIcons = blackText,
            followHome = true,
            blurPercent = blur,
            textIsBlack = blackText
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        ((alpha.coerceIn(0, 255)) shl 24) or (color and 0x00FFFFFF)
}
