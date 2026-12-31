package zes.grh.garaho

import android.content.SharedPreferences

/** User-selectable Home-top Hangup (KEYCODE_ENDCALL / KYF42 scan 116) action. Default OFF. */
enum class HangupTopMode(val id: Int) {
    OFF(0),
    SYSTEM_LOCK(1),
    BLACK_SCREEN(2),
    BUILTIN_LOCK(3);

    companion object {
        fun fromId(id: Int): HangupTopMode = values().firstOrNull { it.id == id } ?: OFF
        val options: List<HangupTopMode> = values().toList()
    }
}

/**
 * Snapshot of Home at the moment of a fresh Hangup ACTION_DOWN. The snapshot is taken BEFORE
 * any reset runs, so the same press can never both close something and lock the screen.
 */
data class HomeTopSnapshot(
    val drawerOpen: Boolean = false,
    val dialogOpen: Boolean = false,
    val selectionMode: Boolean = false,
    val twoLayerMode: Boolean = false,
    val scrolledDown: Boolean = false,
    val scrolling: Boolean = false,
    val livePreview: Boolean = false,
    val windowFocused: Boolean = true,
    val freshGuardActive: Boolean = false
) {
    /** True only when Home is already Default State, at the very top, idle and uncovered. */
    val ready: Boolean
        get() = !drawerOpen && !dialogOpen && !selectionMode && !twoLayerMode &&
            !scrolledDown && !scrolling && !livePreview && windowFocused && !freshGuardActive
}

internal object HangupTopActionPolicy {
    const val KEY = "garaho.hangup.topMode"
    const val DEFAULT = 0

    enum class Result { NORMAL_RETURN, TOP_ACTION, IGNORE }

    fun mode(prefs: SharedPreferences): HangupTopMode =
        HangupTopMode.fromId(prefs.getInt(KEY, DEFAULT).let { if (it in 0..3) it else DEFAULT })

    fun setMode(prefs: SharedPreferences, mode: HangupTopMode) {
        prefs.edit().putInt(KEY, mode.id).apply()
    }

    /**
     * Pure two-branch state machine used by Home after [HomeTopSnapshot] was captured at DOWN.
     * - long-press and non-short presses are always ignored (OS power menu stays intact);
     * - not-ready snapshot (dialog/drawer/music/detail/selection/two-layer/scrolled/scrolling/
     *   live-preview) → NORMAL_RETURN only, never a top action;
     * - ready snapshot → configured TOP_ACTION, or normal return when mode is OFF.
     */
    fun decide(mode: HangupTopMode, snapshot: HomeTopSnapshot, shortPress: Boolean, longPress: Boolean): Result {
        if (longPress || !shortPress) return Result.IGNORE
        if (!snapshot.ready) return Result.NORMAL_RETURN
        return if (mode == HangupTopMode.OFF) Result.NORMAL_RETURN else Result.TOP_ACTION
    }

    /** Convenience for runtime: whether a short release should execute the top action. */
    fun shouldRunTopAction(mode: HangupTopMode, snapshot: HomeTopSnapshot, shortPress: Boolean, longPress: Boolean = false): Boolean =
        decide(mode, snapshot, shortPress, longPress) == Result.TOP_ACTION
}
