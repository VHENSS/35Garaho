package zes.grh.core.theme

import android.content.SharedPreferences
import java.util.Locale

/**
 * Pure-JVM state and resolution for the Home / App Drawer text-colour controls.
 *
 * Home stores one mode (`visual.textColorMode`) + one ARGB value (`visual.textColorValue`).
 * The Drawer adds a leading FOLLOW_HOME mode (`garaho.drawer.textColorMode`); FOLLOW_HOME uses
 * Home's configured mode/value but resolves AUTO against the Drawer's own surface context, so
 * an explicit Home colour is copied verbatim while Home Auto stays contrast-safe on the
 * Drawer's actual backdrop.
 *
 * Modes (Home):  0 Auto, 1 Light (white), 2 Dark (black), 3 Preset, 4 Custom RGB.
 * Modes (Drawer): 0 Follow Home, then Home's 0..4 shifted by one (1..5).
 *
 * `Auto` is intentionally wallpaper-first: any wallpaper that is actively displayed resolves
 * to crisp white ink (including Modern + wallpaper and custom wallpapers). On non-wallpaper
 * surfaces it delegates to the caller's existing contrast-safe ink (`Material.ink` for Home,
 * `DrawerBackdropPolicy.foregroundInk(textBg, ink)` for the Drawer), with pure black lifted to
 * the neutral [AUTO_NEUTRAL_DARK] so Auto never turns flat light surfaces pure black.
 *
 * No Android colour helpers are used here so every rule stays unit-testable on the JVM.
 */
object TextColorPolicy {
    // ---- Home modes ----------------------------------------------------------------
    const val MODE_AUTO = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2
    const val MODE_PRESET = 3
    const val MODE_CUSTOM = 4
    const val HOME_MODE_MIN = MODE_AUTO
    const val HOME_MODE_MAX = MODE_CUSTOM
    const val HOME_DEFAULT_MODE = MODE_AUTO

    // ---- Drawer modes (FOLLOW_HOME + home modes shifted by one) ---------------------
    const val DRAWER_MODE_FOLLOW_HOME = 0
    const val DRAWER_MODE_AUTO = 1
    const val DRAWER_MODE_LIGHT = 2
    const val DRAWER_MODE_DARK = 3
    const val DRAWER_MODE_PRESET = 4
    const val DRAWER_MODE_CUSTOM = 5
    const val DRAWER_MODE_MIN = DRAWER_MODE_FOLLOW_HOME
    const val DRAWER_MODE_MAX = DRAWER_MODE_CUSTOM
    const val DRAWER_DEFAULT_MODE = DRAWER_MODE_FOLLOW_HOME

    // ---- Preference keys ------------------------------------------------------------
    const val KEY_HOME_MODE = "visual.textColorMode"
    const val KEY_HOME_VALUE = "visual.textColorValue"
    const val KEY_DRAWER_MODE = "garaho.drawer.textColorMode"
    const val KEY_DRAWER_VALUE = "garaho.drawer.textColorValue"

    /** Stored value for PRESET/CUSTOM when the user has not picked a colour yet. */
    const val DEFAULT_VALUE: Int = 0xFFFFFFFF.toInt()

    // ---- Resolved colours -----------------------------------------------------------
    const val INK_WHITE: Int = 0xFFFFFFFF.toInt()
    const val INK_BLACK: Int = 0xFF000000.toInt()
    /** Auto over any actively displayed wallpaper: crisp white. */
    const val AUTO_ON_WALLPAPER: Int = 0xFFFFFFFF.toInt()
    /** Neutral dark used when Auto's contrast fallback would otherwise be pure black. */
    const val AUTO_NEUTRAL_DARK: Int = 0xFF15171A.toInt()

    /** Subtle readability shadow for Auto-over-wallpaper labels (paint-only; never changes bounds). */
    const val AUTO_SHADOW_RADIUS_DP = 2.5f
    const val AUTO_SHADOW_DY_DP = 1.2f
    const val AUTO_SHADOW_COLOR: Int = 0x99000000.toInt()

    /** RGB channel range for the custom editor. */
    const val CHANNEL_MIN = 0
    const val CHANNEL_MAX = 255

    // ---- Label keys (14-language `garaho_settings_v2.xml`) ---------------------------
    val HOME_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_text_color_auto",
        "settings_v2_text_color_light",
        "settings_v2_text_color_dark",
        "settings_v2_text_color_presets",
        "settings_v2_text_color_custom"
    )
    /** Drawer-only leading mode; the remaining labels reuse [HOME_MODE_LABEL_KEYS]. */
    val DRAWER_ONLY_LABEL_KEYS: List<String> = listOf("settings_v2_text_color_follow_home")
    val DRAWER_MODE_LABEL_KEYS: List<String> = DRAWER_ONLY_LABEL_KEYS + HOME_MODE_LABEL_KEYS

    /** Modes reachable from quick Left/Right stepping on the Settings rows. */
    val HOME_QUICK_MODES: List<Int> = listOf(MODE_AUTO, MODE_LIGHT, MODE_DARK)
    val DRAWER_QUICK_MODES: List<Int> =
        listOf(DRAWER_MODE_FOLLOW_HOME, DRAWER_MODE_AUTO, DRAWER_MODE_LIGHT, DRAWER_MODE_DARK)

    /**
     * Drawer text-colour mode. Kept as a local literal so this pure policy file has no
     * dependency on the Android-heavy drawer view file; it mirrors
     * `DrawerBackdropPolicy.MODE_FOLLOW_THEME` (0 = follow theme).
     */
    private const val DRAWER_BACKDROP_FOLLOW_THEME = 0

    data class Resolved(
        val color: Int,
        val autoOverWallpaper: Boolean = false
    )

    // ---- Normalisation ---------------------------------------------------------------

    fun normalizeHomeMode(raw: Int): Int =
        if (raw in HOME_MODE_MIN..HOME_MODE_MAX) raw else HOME_DEFAULT_MODE

    fun normalizeDrawerMode(raw: Int): Int =
        if (raw in DRAWER_MODE_MIN..DRAWER_MODE_MAX) raw else DRAWER_DEFAULT_MODE

    fun homeModeLabelKey(mode: Int): String =
        HOME_MODE_LABEL_KEYS.getOrElse(normalizeHomeMode(mode)) { HOME_MODE_LABEL_KEYS[0] }

    fun drawerModeLabelKey(mode: Int): String =
        DRAWER_MODE_LABEL_KEYS.getOrElse(normalizeDrawerMode(mode)) { DRAWER_ONLY_LABEL_KEYS[0] }

    // ---- Preference readers / writers -------------------------------------------------

    fun homeMode(p: SharedPreferences): Int =
        normalizeHomeMode(runCatching { p.getInt(KEY_HOME_MODE, HOME_DEFAULT_MODE) }
            .getOrDefault(HOME_DEFAULT_MODE))

    fun setHomeMode(p: SharedPreferences, value: Int): Int {
        val clean = normalizeHomeMode(value)
        p.edit().putInt(KEY_HOME_MODE, clean).apply()
        return clean
    }

    fun homeValue(p: SharedPreferences): Int =
        runCatching { p.getInt(KEY_HOME_VALUE, DEFAULT_VALUE) }.getOrDefault(DEFAULT_VALUE)

    fun setHomeValue(p: SharedPreferences, value: Int): Int {
        val clean = opaque(value)
        p.edit().putInt(KEY_HOME_VALUE, clean).apply()
        return clean
    }

    fun drawerMode(p: SharedPreferences): Int =
        normalizeDrawerMode(runCatching { p.getInt(KEY_DRAWER_MODE, DRAWER_DEFAULT_MODE) }
            .getOrDefault(DRAWER_DEFAULT_MODE))

    fun setDrawerMode(p: SharedPreferences, value: Int): Int {
        val clean = normalizeDrawerMode(value)
        p.edit().putInt(KEY_DRAWER_MODE, clean).apply()
        return clean
    }

    fun drawerValue(p: SharedPreferences): Int =
        runCatching { p.getInt(KEY_DRAWER_VALUE, DEFAULT_VALUE) }.getOrDefault(DEFAULT_VALUE)

    fun setDrawerValue(p: SharedPreferences, value: Int): Int {
        val clean = opaque(value)
        p.edit().putInt(KEY_DRAWER_VALUE, clean).apply()
        return clean
    }

    /** Reset Home back to Auto without discarding the last preset/custom value. */
    fun resetHome(p: SharedPreferences): Int = setHomeMode(p, MODE_AUTO)

    /** Reset the Drawer back to its factory Follow Home mode. */
    fun resetDrawer(p: SharedPreferences): Int = setDrawerMode(p, DRAWER_MODE_FOLLOW_HOME)

    /** Quick-mode Left/Right stepping for the Home text-colour Settings row. */
    fun stepHomeQuickMode(p: SharedPreferences, dir: Int): Int {
        val current = homeMode(p)
        val idx = HOME_QUICK_MODES.indexOf(current)
        val next = if (idx < 0) HOME_QUICK_MODES[0]
        else HOME_QUICK_MODES[((idx + dir) % HOME_QUICK_MODES.size + HOME_QUICK_MODES.size) %
            HOME_QUICK_MODES.size]
        return setHomeMode(p, next)
    }

    /** Quick-mode Left/Right stepping for the Drawer text-colour Settings row. */
    fun stepDrawerQuickMode(p: SharedPreferences, dir: Int): Int {
        val current = drawerMode(p)
        val idx = DRAWER_QUICK_MODES.indexOf(current)
        val next = if (idx < 0) DRAWER_QUICK_MODES[0]
        else DRAWER_QUICK_MODES[((idx + dir) % DRAWER_QUICK_MODES.size +
            DRAWER_QUICK_MODES.size) % DRAWER_QUICK_MODES.size]
        return setDrawerMode(p, next)
    }

    // ---- Mapping between Drawer and Home mode spaces ----------------------------------

    /** Drawer's independent mode (1..5) -> equivalent Home mode (0..4). */
    fun drawerModeToHomeMode(mode: Int): Int = when (normalizeDrawerMode(mode)) {
        DRAWER_MODE_FOLLOW_HOME -> MODE_AUTO
        else -> (mode - 1).coerceIn(HOME_MODE_MIN, HOME_MODE_MAX)
    }

    /** Home mode (0..4) -> equivalent independent Drawer mode (1..5). */
    fun homeModeToDrawerMode(mode: Int): Int = normalizeHomeMode(mode) + 1

    // ---- Resolution --------------------------------------------------------------------

    fun opaque(value: Int): Int = value or 0xFF000000.toInt()

    /** Auto's contrast fallback must never render pure black: lift it to neutral dark. */
    fun neutralDark(fallback: Int): Int =
        if ((fallback and 0xFFFFFF) == 0) AUTO_NEUTRAL_DARK else fallback

    /**
     * @param wallpaperActive the wallpaper is configured AND actually displayed on this
     * surface (Home: `Material.source != 0`; Drawer: [drawerWallpaperVisible]).
     * @param autoFallbackInk existing contrast-safe ink for the non-wallpaper Auto branch.
     */
    fun resolve(
        mode: Int,
        value: Int,
        wallpaperActive: Boolean,
        autoFallbackInk: Int
    ): Resolved = when (normalizeHomeMode(mode)) {
        MODE_LIGHT -> Resolved(INK_WHITE)
        MODE_DARK -> Resolved(INK_BLACK)
        MODE_PRESET, MODE_CUSTOM -> Resolved(opaque(value))
        else -> if (wallpaperActive) {
            Resolved(AUTO_ON_WALLPAPER, autoOverWallpaper = true)
        } else {
            Resolved(neutralDark(autoFallbackInk))
        }
    }

    /**
     * Resolve one surface from raw mode/value pairs. FOLLOW_HOME uses Home's configured
     * mode + value but keeps the Drawer's [wallpaperActive] / [autoFallbackInk] context.
     */
    fun resolveDrawer(
        drawerMode: Int,
        drawerValue: Int,
        homeMode: Int,
        homeValue: Int,
        wallpaperActive: Boolean,
        autoFallbackInk: Int
    ): Resolved {
        val dm = normalizeDrawerMode(drawerMode)
        return if (dm == DRAWER_MODE_FOLLOW_HOME) {
            resolve(homeMode, homeValue, wallpaperActive, autoFallbackInk)
        } else {
            resolve(drawerModeToHomeMode(dm), drawerValue, wallpaperActive, autoFallbackInk)
        }
    }

    fun resolveHomeFromPrefs(
        p: SharedPreferences,
        wallpaperActive: Boolean,
        autoFallbackInk: Int
    ): Resolved = resolve(homeMode(p), homeValue(p), wallpaperActive, autoFallbackInk)

    fun resolveDrawerFromPrefs(
        p: SharedPreferences,
        wallpaperActive: Boolean,
        autoFallbackInk: Int
    ): Resolved = resolveDrawer(
        drawerMode(p), drawerValue(p), homeMode(p), homeValue(p),
        wallpaperActive, autoFallbackInk
    )

    /**
     * Is a wallpaper actually visible on the Drawer surface?
     *
     * - no wallpaper configured (or main theme forced solid): never
     * - blur active: the blurred pre-drawer Home snapshot (which includes the wallpaper) is shown
     * - Follow-theme backdrop: draws `Visuals.background()` including the wallpaper
     * - any non-follow colour at opacity < 100: wallpaper shows through (fully or partly)
     * - an opaque Light/Dark/Custom preset: wallpaper not displayed -> false
     */
    fun drawerWallpaperVisible(
        hasWallpaper: Boolean,
        opacity: Int,
        colorMode: Int,
        blurActive: Boolean
    ): Boolean {
        if (!hasWallpaper) return false
        return blurActive ||
            colorMode == DRAWER_BACKDROP_FOLLOW_THEME ||
            opacity.coerceIn(0, 100) < 100
    }

    // ---- RGB / hex helpers -------------------------------------------------------------

    fun red(argb: Int): Int = (argb ushr 16) and 0xFF
    fun green(argb: Int): Int = (argb ushr 8) and 0xFF
    fun blue(argb: Int): Int = argb and 0xFF

    fun combineRgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or
            (r.coerceIn(CHANNEL_MIN, CHANNEL_MAX) shl 16) or
            (g.coerceIn(CHANNEL_MIN, CHANNEL_MAX) shl 8) or
            b.coerceIn(CHANNEL_MIN, CHANNEL_MAX)

    fun channelFraction(value: Int): Float =
        value.coerceIn(CHANNEL_MIN, CHANNEL_MAX) / 255f

    /**
     * One Left/Right press = 1, held repeat 6..12 = 5, >12 = 15 (same acceleration schedule
     * as [zes.grh.garaho.KeypadColorEditor]); clamped to 0..255.
     */
    fun stepChannel(current: Int, direction: Int, repeatCount: Int): Int {
        if (direction == 0) return current.coerceIn(CHANNEL_MIN, CHANNEL_MAX)
        val step = when {
            repeatCount > 12 -> 15
            repeatCount > 5 -> 5
            else -> 1
        }
        val delta = if (direction > 0) step else -step
        return (current + delta).coerceIn(CHANNEL_MIN, CHANNEL_MAX)
    }

    /** Uppercase `#RRGGBB` for tabular (`tnum`) display. */
    fun formatHex(argb: Int): String = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
}
