package zes.grh.core.theme

import android.content.SharedPreferences
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusVisualStyle
import java.io.File

/**
 * Reversible appearance state for the four first-class themes (Flat, Neumorphism, Glass,
 * Modern). Leaving a theme snapshots its full visual appearance — opacity/card fill,
 * wallpaper, polarity, internal backdrop mode/blur/text colour, shadows and focus state — and
 * returning to that theme restores the snapshot (Modern included). Fresh Modern selection
 * installs [applyModernDefaults] only when no snapshot exists yet. "Reset current theme
 * appearance" clears the snapshot and reinstalls that theme's defaults.
 */
internal object ThemeStateGuard {
    const val WALL_SYSTEM = 1
    const val WALL_CUSTOM = 2
    const val WALL_SOLID = 0
    const val DEFAULT_WALL_DIM = 20

    private const val SNAP = "visual.themeSnapshot."
    private val SNAP_KEYS = listOf(
        "tile.bgOpacity", "tile.fgOpacity", "tile.textShadow", "tile.iconShadow",
        "tile.textStroke", "tile.hideIcons",
        "focus.style", "focus.strokeDp", "focus.opacity", "focus.shadow",
        "focus.color", "focus.textColor",
        "visual.wall", "visual.dynamicWall", "visual.wallUri", "visual.dynamicWallUri",
        "visual.wallDim", "visual.base", "visual.face", "visual.alpha", "visual.iconShadow",
        "visual.neo", "visual.neoBase", "visual.frost", "visual.blur", "visual.blurRadius",
        "visual.saturation", "visual.radius", "visual.shadow", "visual.gloss", "visual.press",
        // These were previously global/leaked across themes. They are user-visible parts of a
        // theme's look, so they now travel with its snapshot (and reset with its defaults).
        "visual.darkMode", "visual.appDarkMode",
        "ui.backdropMode", "ui.backdropBlur", "ui.backdropTextColor"
    )
    private val FOCUS_KEYS = listOf(
        "focus.style", "focus.strokeDp", "focus.opacity", "focus.shadow",
        "focus.color", "focus.textColor"
    )

    private fun prefix(theme: Int) = "$SNAP$theme."

    fun hasSnapshot(prefs: SharedPreferences, theme: Int): Boolean =
        prefs.getBoolean(prefix(theme) + "present", false)

    /** Remember the COMPLETE current appearance of [theme] before leaving it. */
    fun snapshotTheme(prefs: SharedPreferences, theme: Int) {
        val p = prefix(theme)
        val e = prefs.edit()
        for (k in SNAP_KEYS) {
            when (val v = prefs.all[k]) {
                is Int -> e.putInt(p + k, v)
                is Boolean -> e.putBoolean(p + k, v)
                is String -> e.putString(p + k, v)
                is Long -> e.putLong(p + k, v)
                is Float -> e.putFloat(p + k, v)
                else -> e.remove(p + k)
            }
        }
        e.putBoolean(p + "present", true).apply()
    }

    private fun copyFloatPref(prefs: SharedPreferences, e: SharedPreferences.Editor, k: String) {
        @Suppress("UNCHECKED_CAST")
        val v = prefs.all[k]
        if (v is Float) e.putFloat(k, v)
    }

    /** Restore a non-Modern theme exactly; when no snapshot exists, install its clean defaults. */
    fun restoreTheme(prefs: SharedPreferences, focus: FocusAndLayerConfig, theme: Int) {
        val p = prefix(theme)
        val e = prefs.edit()
        if (prefs.getBoolean(p + "present", false)) {
            for (k in SNAP_KEYS) {
                when (val v = prefs.all[p + k]) {
                    is Int -> e.putInt(k, v)
                    is Boolean -> e.putBoolean(k, v)
                    is String -> e.putString(k, v)
                    is Long -> e.putLong(k, v)
                    is Float -> e.putFloat(k, v)
                    else -> e.remove(k)
                }
            }
        } else {
            // Original Flat / Neumorphism / Glass defaults (opaque styled cards, solid/theme base).
            e.putInt("tile.bgOpacity", 100).putInt("tile.fgOpacity", 100)
                .putBoolean("tile.textShadow", false).putBoolean("tile.iconShadow", false)
                .putBoolean("tile.textStroke", false).putBoolean("tile.hideIcons", false)
                .putInt("focus.style", FocusVisualStyle.FILL_AND_BORDER.id)
                .putInt("focus.strokeDp", 3).putInt("focus.opacity", 88)
                .putBoolean("focus.shadow", true).putInt("focus.color", 0).putInt("focus.textColor", 0)
                .putInt("visual.wall", 0).putInt("visual.dynamicWall", 0)
                .remove("visual.wallUri").remove("visual.dynamicWallUri")
                .putInt("visual.wallDim", 0)
                .remove("visual.base").remove("visual.face").remove("visual.alpha")
                .putBoolean("visual.iconShadow", false)
        }
        e.apply()
        syncFocus(focus, prefs)
    }

    /** Copy the persisted values back into the live config object after a restore. */
    private fun syncFocus(focus: FocusAndLayerConfig, prefs: SharedPreferences) {
        val r = FocusAndLayerConfig(prefs)
        focus.bgOpacity = r.bgOpacity
        focus.fgOpacity = r.fgOpacity
        focus.textShadow = r.textShadow
        focus.iconShadow = r.iconShadow
        focus.textStroke = r.textStroke
        focus.hideIconsGlobal = r.hideIconsGlobal
        focus.focusStyle = r.focusStyle
        focus.focusStrokeDp = r.focusStrokeDp
        focus.focusOpacity = r.focusOpacity
        focus.focusShadow = r.focusShadow
        focus.focusColor = r.focusColor
        focus.focusTextColor = r.focusTextColor
    }

    /** Modern defaults, applied only while Modern is active; non-destructive via snapshots. */
    fun applyModernDefaults(prefs: SharedPreferences, focus: FocusAndLayerConfig) {
        focus.bgOpacity = 0
        focus.fgOpacity = 100
        // MODERN leaves explicit text/icon shadow toggles untouched (fresh installs stay false);
        // switching back to another theme restores them from the per-theme snapshot.
        focus.textStroke = false
        focus.hideIconsGlobal = false
        focus.focusStyle = FocusVisualStyle.FILL_AND_BORDER
        focus.focusStrokeDp = maxOf(focus.focusStrokeDp, 3)
        focus.focusOpacity = 100
        focus.focusShadow = true
        focus.focusColor = 0
        focus.focusTextColor = 0
        focus.save()
        prefs.edit()
            .putInt("visual.wall", WALL_SYSTEM)
            .putInt("visual.dynamicWall", WALL_SYSTEM)
            .putInt("visual.wallDim", DEFAULT_WALL_DIM)
            .apply()
    }

    /**
     * Switching theme: snapshot the source theme, then either apply Modern defaults or
     * restore the destination theme's exact snapshot/defaults. All transitions are reversible.
     */
    fun switchTheme(prefs: SharedPreferences, focus: FocusAndLayerConfig, from: Int, to: Int) {
        if (from == to) return
        snapshotTheme(prefs, from)
        if (to == ThemePolicy.MODERN && !hasSnapshot(prefs, to)) {
            applyModernDefaults(prefs, focus)
        } else {
            restoreTheme(prefs, focus, to)
        }
    }

    /**
     * "Restore current theme's default appearance". Drops this theme's snapshot, restores the
     * shared base defaults (polarity + internal backdrop), then installs the active theme's
     * clean defaults. Other themes' snapshots are left untouched.
     */
    fun resetThemeToDefaults(prefs: SharedPreferences, focus: FocusAndLayerConfig, theme: Int) {
        val p = prefix(theme)
        val e = prefs.edit()
        for (k in SNAP_KEYS) e.remove(p + k)
        e.remove(p + "present")
            .putInt("visual.darkMode", ThemePolarity.DEFAULT_HOME_POLARITY)
            .putInt("visual.appDarkMode", ThemePolarity.DEFAULT_APP_UI_POLARITY)
            .putInt(InternalBackdropPolicy.KEY_MODE, InternalBackdropPolicy.DEFAULT_MODE)
            .putInt(InternalBackdropPolicy.KEY_BLUR, InternalBackdropPolicy.DEFAULT_BLUR)
            .putInt(InternalBackdropPolicy.KEY_TEXT_COLOR, InternalBackdropPolicy.DEFAULT_TEXT_COLOR)
            .apply()
        if (theme == ThemePolicy.MODERN) {
            applyModernDefaults(prefs, focus)
        } else {
            restoreTheme(prefs, focus, theme)
        }
    }

    /**
     * Pure resolution used by rendering and tests: only a custom image that is actually
     * present in app-private storage is allowed; anything else falls back to the system
     * wallpaper (never a black/solid coverup after restoring on another device).
     */
    fun resolveWallSource(requested: Int, customUri: String?, customFileExists: Boolean): Int {
        val raw = requested.coerceIn(WALL_SOLID, WALL_CUSTOM)
        if (raw != WALL_CUSTOM) return raw
        return if (customFileExists) WALL_CUSTOM else WALL_SYSTEM
    }

    /** Safe fallback for a restored custom URI that no longer has a readable bitmap/file. */
    fun fallbackAfterRestore(
        prefs: SharedPreferences,
        wallFile: File,
        dynamicWallFile: File,
        dynamic: Boolean = false
    ): Boolean {
        val key = if (dynamic) "visual.dynamicWall" else "visual.wall"
        if (prefs.getInt(key, WALL_SYSTEM) != WALL_CUSTOM) return false
        val file = if (dynamic) dynamicWallFile else wallFile
        val uriKey = if (dynamic) "visual.dynamicWallUri" else "visual.wallUri"
        if (file.isFile) return false
        prefs.edit().putInt(key, WALL_SYSTEM).remove(uriKey).apply()
        return true
    }

    fun clampWallDim(value: Int): Int = value.coerceIn(0, 100)
}
