package zes.grh.core;

import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;

/**
 * Shared screen-orientation policy (API 1 safe, pure logic separated from the Activity call).
 *
 * <p>{@code ui.screenOrientation} stores the user's choice:</p>
 * <ul>
 *   <li>0 &mdash; follow the system / sensor (only when explicitly chosen)</li>
 *   <li>1 &mdash; lock portrait (factory default; also used for absent or invalid values)</li>
 *   <li>2 &mdash; lock landscape</li>
 * </ul>
 *
 * <p>Portrait is the factory default for fresh installs. An explicitly saved
 * value is never rewritten by a read, so an old backup or a user choice of AUTO/LANDSCAPE
 * keeps working.</p>
 */
public final class OrientationPolicy {
    public static final int AUTO = 0;
    public static final int PORTRAIT = 1;
    public static final int LANDSCAPE = 2;
    /** Factory default for fresh installs (absent key). */
    public static final int DEFAULT = PORTRAIT;
    public static final String KEY = "ui.screenOrientation";

    private OrientationPolicy() {}

    /** Read a stored value; absent/invalid values fall back to {@link #DEFAULT}. */
    public static int read(SharedPreferences prefs) {
        return normalize(prefs != null ? prefs.getInt(KEY, DEFAULT) : DEFAULT);
    }

    public static int normalize(int raw) {
        return (raw == AUTO || raw == PORTRAIT || raw == LANDSCAPE) ? raw : DEFAULT;
    }

    /** Map a stored mode to the framework constant accepted by Activity.setRequestedOrientation. */
    public static int requestedOrientation(int mode) {
        switch (normalize(mode)) {
            case AUTO: return ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            case LANDSCAPE: return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
            default: return ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        }
    }

    /** Locale-neutral label used by the keypad settings row (that screen is English-only). */
    public static String label(int mode) {
        switch (normalize(mode)) {
            case AUTO: return "Follow system";
            case LANDSCAPE: return "Landscape";
            default: return "Portrait";
        }
    }

    public static int next(int mode, int direction) {
        return normalize((normalize(mode) + direction + 3) % 3);
    }
}
