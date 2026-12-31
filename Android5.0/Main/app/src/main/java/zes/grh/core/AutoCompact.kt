package zes.grh.core

import android.content.SharedPreferences

/**
 * "Auto-fill after removal" policy (Feature #5).
 *
 * The setting is hidden from Settings and the runtime is disabled until the packing
 * animation is fixed (it twitched when tiles were removed). Both the stored preference
 * (`board.autoCompact`) and Layout.compact() stay intact so the behaviour can be turned
 * back on after a fix — an imported .vhlbackup that still carries `true` cannot enable it.
 */
object AutoCompact {
    const val KEY = "board.autoCompact"
    /** Shown in Settings UI? Hidden while the animation is being fixed. */
    const val VISIBLE_IN_SETTINGS = false
    /** Master runtime gate. Re-enable together with the Settings row after the fix. */
    const val RUNTIME_ENABLED = false
    const val DEFAULT = false

    fun isEnabled(p: SharedPreferences): Boolean = RUNTIME_ENABLED && p.getBoolean(KEY, DEFAULT)
}
