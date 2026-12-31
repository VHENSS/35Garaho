package zes.grh.core.anim;

import android.content.SharedPreferences;
import zes.grh.compat.Compat;

/** Preferences and temporary policy shared by the editor, live transitions and import. */
public final class SettingsRepository {
    public static final String OPEN_DURATION = "motion.duration";
    public static final String CLOSE_DURATION = "motion.closeDuration";
    public static final String SHOW_ICON_OPEN = "motion.showIconOnOpenMask";
    public static final String SHOW_ICON_CLOSE = "motion.showIconOnCloseMask";
    public static final String SHOW_ICON_LEGACY = "motion.showIconOnMask";
    private static final boolean FORCE_MASKS = true;

    private SettingsRepository() {}

    public static int closeDuration(SharedPreferences prefs) {
        return closeDuration(prefs, MotionSpec.BASE_DURATION_MS);
    }

    public static int closeDuration(SharedPreferences prefs, int fallbackOpenDuration) {
        int fallback = Compat.clamp(fallbackOpenDuration, 100, 2000);
        if (prefs.contains(CLOSE_DURATION)) {
            return Compat.clamp(prefs.getInt(CLOSE_DURATION, fallback), 100, 2000);
        }
        return fallback;
    }

    public static boolean maskEnabled(SharedPreferences prefs, boolean opening) {
        if (FORCE_MASKS) return true;
        String direction = opening ? "motion.openMaskEnabled" : "motion.closeMaskEnabled";
        String legacy = opening ? "motion.overlay" : "motion.closeOverlay";
        if (prefs.contains(direction)) return prefs.getBoolean(direction, true);
        if (prefs.contains("motion.maskEnabled")) return prefs.getBoolean("motion.maskEnabled", true);
        return prefs.getBoolean(legacy, true);
    }

    public static boolean showIconOnOpenMask(SharedPreferences prefs) {
        if (prefs.contains(SHOW_ICON_OPEN)) return prefs.getBoolean(SHOW_ICON_OPEN, true);
        return prefs.getBoolean(SHOW_ICON_LEGACY, true);
    }

    public static boolean showIconOnCloseMask(SharedPreferences prefs) {
        if (prefs.contains(SHOW_ICON_CLOSE)) return prefs.getBoolean(SHOW_ICON_CLOSE, true);
        return prefs.getBoolean(SHOW_ICON_LEGACY, true);
    }

    public static void writeMaskOptions(SharedPreferences.Editor editor, MotionSpec spec) {
        editor.putBoolean(SHOW_ICON_OPEN, spec.showIconOnOpenMask)
            .putBoolean(SHOW_ICON_CLOSE, spec.showIconOnCloseMask)
            .putBoolean(SHOW_ICON_LEGACY, spec.showIconOnOpenMask)
            .putInt("motion.maskIconSizeDp", Compat.clamp(spec.maskIconSizeDp, 32, 128))
            .putBoolean("motion.openMaskEnabled", spec.openMaskEnabled)
            .putBoolean("motion.closeMaskEnabled", spec.closeMaskEnabled)
            .putBoolean("motion.maskEnabled", spec.isAnyMaskEnabled())
            .putBoolean("motion.overlay", spec.openMaskEnabled)
            .putBoolean("motion.closeOverlay", spec.closeMaskEnabled)
            .putBoolean("motion.overlayIcon", spec.showIconOnOpenMask)
            .putBoolean("motion.closeOverlayIcon", spec.showIconOnCloseMask);
    }
}
