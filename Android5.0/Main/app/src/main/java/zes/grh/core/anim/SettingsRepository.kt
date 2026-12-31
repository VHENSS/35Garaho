package zes.grh.core.anim

import android.content.SharedPreferences

/** Preferences and temporary policy shared by the editor, live transitions and import. */
internal object SettingsRepository {
    const val OPEN_DURATION = "motion.duration"
    const val CLOSE_DURATION = "motion.closeDuration"
    const val SHOW_ICON_OPEN = "motion.showIconOnOpenMask"
    const val SHOW_ICON_CLOSE = "motion.showIconOnCloseMask"
    const val SHOW_ICON_LEGACY = "motion.showIconOnMask"
    const val HOME_MASK_ICON = "motion.maskIconSizeDp" // shared by older releases
    const val DRAWER_MASK_ICON = "motion.drawerMaskIconSizeDp"
    const val DEFAULT_MASK_ICON_DP = 64
    private const val FORCE_MASKS = true

    fun maskIconSize(prefs: SharedPreferences, drawer: Boolean): Int {
        val home = prefs.getInt(HOME_MASK_ICON, DEFAULT_MASK_ICON_DP)
        return (if (drawer) prefs.getInt(DRAWER_MASK_ICON, home) else home).coerceIn(MOTION_MASK_ICON_RANGE)
    }

    fun setMaskIconSize(prefs: SharedPreferences, drawer: Boolean, sizeDp: Int) {
        val editor = prefs.edit()
        // Freeze the inherited drawer value before the first edit to the legacy Home key.
        if (!drawer && !prefs.contains(DRAWER_MASK_ICON)) {
            editor.putInt(DRAWER_MASK_ICON, maskIconSize(prefs, true))
        }
        editor.putInt(if (drawer) DRAWER_MASK_ICON else HOME_MASK_ICON, sizeDp.coerceIn(MOTION_MASK_ICON_RANGE)).apply()
    }

    fun closeDuration(prefs: SharedPreferences, fallbackOpenDuration: Int = MotionSpec.BASE_DURATION_MS): Int {
        val fallback = fallbackOpenDuration.coerceIn(100, 2000)
        return if (prefs.contains(CLOSE_DURATION)) {
            prefs.getInt(CLOSE_DURATION, fallback).coerceIn(100, 2000)
        } else {
            fallback
        }
    }

    fun maskEnabled(prefs: SharedPreferences, opening: Boolean): Boolean {
        if (FORCE_MASKS) return true
        val direction = if (opening) "motion.openMaskEnabled" else "motion.closeMaskEnabled"
        val legacy = if (opening) "motion.overlay" else "motion.closeOverlay"
        return when {
            prefs.contains(direction) -> prefs.getBoolean(direction, true)
            prefs.contains("motion.maskEnabled") -> prefs.getBoolean("motion.maskEnabled", true)
            else -> prefs.getBoolean(legacy, true)
        }
    }

    fun showIconOnOpenMask(prefs: SharedPreferences): Boolean = when {
        prefs.contains(SHOW_ICON_OPEN) -> prefs.getBoolean(SHOW_ICON_OPEN, true)
        else -> prefs.getBoolean(SHOW_ICON_LEGACY, true)
    }

    fun showIconOnCloseMask(prefs: SharedPreferences): Boolean = when {
        prefs.contains(SHOW_ICON_CLOSE) -> prefs.getBoolean(SHOW_ICON_CLOSE, true)
        else -> prefs.getBoolean(SHOW_ICON_LEGACY, true)
    }

    fun writeMaskOptions(editor: SharedPreferences.Editor, spec: MotionSpec) {
        editor.putBoolean(SHOW_ICON_OPEN, spec.showIconOnOpenMask)
            .putBoolean(SHOW_ICON_CLOSE, spec.showIconOnCloseMask)
            .putBoolean(SHOW_ICON_LEGACY, spec.showIconOnOpenMask)
            .putInt(HOME_MASK_ICON, spec.maskIconSizeDp.coerceIn(MOTION_MASK_ICON_RANGE))
            .putInt(DRAWER_MASK_ICON, spec.drawerMaskIconSizeDp.coerceIn(MOTION_MASK_ICON_RANGE))
            .putBoolean("motion.openMaskEnabled", spec.openMaskEnabled)
            .putBoolean("motion.closeMaskEnabled", spec.closeMaskEnabled)
            .putBoolean("motion.maskEnabled", spec.anyMaskEnabled)
            .putBoolean("motion.overlay", spec.openMaskEnabled)
            .putBoolean("motion.closeOverlay", spec.closeMaskEnabled)
            .putBoolean("motion.overlayIcon", spec.showIconOnOpenMask)
            .putBoolean("motion.closeOverlayIcon", spec.showIconOnCloseMask)
    }
}
