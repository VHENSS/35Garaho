package zes.grh.core;

import android.content.SharedPreferences;

/**
 * "Auto-fill after removal" policy. The setting is hidden from Settings and the runtime
 * is disabled until the packing animation is fixed (it twitched when tiles were removed).
 * Both the stored preference (board.autoCompact) and Layout.compact() stay intact so the
 * behaviour can be turned back on after a fix — an imported .vhlbackup carrying true
 * cannot enable it.
 */
public final class AutoCompact {
    private AutoCompact() {}
    public static final String KEY = "board.autoCompact";
    /** Shown in Settings UI? Hidden while the animation is being fixed. */
    public static final boolean VISIBLE_IN_SETTINGS = false;
    /** Master runtime gate. Re-enable together with the Settings row after the fix. */
    public static final boolean RUNTIME_ENABLED = false;
    public static final boolean DEFAULT = false;

    public static boolean isEnabled(SharedPreferences p) {
        return RUNTIME_ENABLED && p.getBoolean(KEY, DEFAULT);
    }
}
