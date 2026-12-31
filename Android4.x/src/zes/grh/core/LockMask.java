package zes.grh.core;

import android.content.SharedPreferences;

/**
 * Lock screen mask/veil policy. The old build always painted a scrim over the lock page
 * — and on a light theme that scrim was a pale white wash (0x4DFFFFFF) that tinted
 * custom wallpapers. The mask is now an explicit user choice: switch (on/off), opacity
 * 0–100 and any ARGB colour. When the switch is off or opacity is 0, alpha returns 0 so
 * LockScreen draws no rectangle at all and the wallpaper stays 100 % untouched.
 */
public final class LockMask {
    private LockMask() {}
    public static final String ENABLED_KEY = "lock.maskEnabled";
    public static final String OPACITY_KEY = "lock.maskOpacity";
    public static final String COLOR_KEY = "lock.maskColor";
    public static final boolean DEFAULT_ENABLED = true;
    public static final int DEFAULT_OPACITY = 30;
    public static final int DEFAULT_COLOR = 0xFF000000;

    public static boolean enabled(SharedPreferences p) { return p.getBoolean(ENABLED_KEY, DEFAULT_ENABLED); }
    public static int opacity(SharedPreferences p) { return clamp(p.getInt(OPACITY_KEY, DEFAULT_OPACITY), 0, 100); }
    public static int color(SharedPreferences p) { return p.getInt(COLOR_KEY, DEFAULT_COLOR); }

    /** Final scrim alpha (0–255). Zero means draw nothing over the wallpaper. */
    public static int alpha(boolean enabled, int opacity) {
        if (!enabled) return 0;
        return clamp(opacity, 0, 100) * 255 / 100;
    }

    /** ARGB paint colour ready for the scrim; alpha 0 means the caller must skip drawing. */
    public static int paintColor(SharedPreferences p) {
        int a = alpha(enabled(p), opacity(p));
        if (a <= 0) return 0;
        return (color(p) & 0x00FFFFFF) | (a << 24);
    }
    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
