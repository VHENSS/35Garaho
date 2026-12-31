package zes.grh.garaho

import android.content.SharedPreferences

/**
 * Pure JVM policy for the Control Center Keypad Shortcuts reference block.
 * Keeps the toggle default ON and makes softkey hint labels reflect the actual
 * localized softkey labels / learned key bindings rather than stale hard-coded text.
 */
internal object ControlCenterShortcutPolicy {
    const val KEY_SHOW_HINTS = "controlCenter.showShortcutHints"
    const val DEFAULT_SHOW_HINTS = true

    fun showHints(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_SHOW_HINTS, DEFAULT_SHOW_HINTS)

    fun setShowHints(prefs: SharedPreferences, show: Boolean): Boolean {
        prefs.edit().putBoolean(KEY_SHOW_HINTS, show).apply()
        return show
    }

    /** One softkey action label + optional learned keyCode (0 = unmodified profile binding). */
    data class SoftkeyHint(val action: String, val learnedKeyCode: Int = 0)

    /**
     * Joins non-blank action labels with a middle dot. A learned binding appends a compact
     * "(Key N)" marker so the reference reflects actual configured bindings.
     */
    fun softkeySummary(hints: List<SoftkeyHint>): String =
        hints.filter { it.action.isNotBlank() }
            .joinToString(" · ") { h ->
                if (h.learnedKeyCode > 0) "${h.action} (Key ${h.learnedKeyCode})" else h.action
            }
}
