package zes.grh.core.input

import android.content.SharedPreferences
import android.view.KeyEvent

/**
 * Classification of one raw hardware key for App Drawer direct type-to-search ("即打即搜").
 *
 *  - [Type] — a printable A–Z / 0–9 key that opens (or appends to) the search query;
 *  - [Backspace] — delete the last query character; an empty query closes the search;
 *  - [Exit] — Escape closes the search (the query is left as-is for the caller);
 *  - [Ignore] — every other key (modifiers, IME/symbol keys, Alt/Sym+IJKL, D-pad, OK, ...).
 */
sealed class DrawerTypeSearchKey {
    data class Type(val char: Char) : DrawerTypeSearchKey()
    object Backspace : DrawerTypeSearchKey()
    object Exit : DrawerTypeSearchKey()
    object Ignore : DrawerTypeSearchKey()
}

/** Result of applying one classified key to an already-open query. */
data class DrawerTypeSearchEdit(
    val query: String,
    /** True when the search page should close (Esc, or Backspace on an empty query). */
    val close: Boolean,
    /** True when the key belonged to the type-to-search flow (caller should consume it). */
    val handled: Boolean
)

/**
 * Pure policy for Drawer direct type-to-search.
 *
 * Behavior:
 *  - While the App Drawer is open (Grid or List) and no text field is focused, a printable
 *    A–Z / 0–9 key with no Ctrl/Alt/Meta/Sym modifier opens the search already populated with
 *    that character. Editing keys while search is open are classified by [classify].
 *  - Alt/Sym/…/Ctrl/Meta combinations never text-search: `Alt+IJKL` / `Sym+IJKL` stay with the
 *    D-pad layer, and IME composition keys keep their platform meaning ([Ignore]).
 *  - When the optional single-key D-pad navigation (`device.singleKeyNav`) is enabled, its
 *    layout letters (IJKL or WASD) are excluded from type-to-search so one press never both
 *    navigates and types.
 *  - Backspace removes a character while the query is non-empty and closes the search when it
 *    is empty; Escape always closes the search. Both are [DrawerTypeSearchKey.Backspace] /
 *    [Exit] so the caller can consume them before the regular Back/drawer-close handler.
 *
 * Toggle: [KEY_ENABLED] = `device.drawerTypeSearch`. Absent means "follow the device preset":
 * ON for the three QWERTY presets, OFF for GARAHO_FLIP and the 9-key presets (zero regression
 * for KYF42). Writing a boolean makes an explicit override; [resetToPresetDefault] removes the
 * override. The future Settings row should call [isEnabled] / [setEnabled].
 */
object DrawerTypeSearchPolicy {
    const val KEY_ENABLED = "device.drawerTypeSearch"
    const val MAX_QUERY_LENGTH = 96

    /** Presets for which direct type-to-search defaults to ON. */
    val QWERTY_PRESETS: Set<DevicePreset> = setOf(
        DevicePreset.QWERTY_DPAD,
        DevicePreset.QWERTY_TOUCHPAD,
        DevicePreset.QWERTY_PLAIN
    )

    /** Preference keys owned by this feature (for backup whitelists/tests). */
    val ALL_KEYS: List<String> = listOf(KEY_ENABLED)

    fun defaultEnabledFor(preset: DevicePreset): Boolean = preset in QWERTY_PRESETS

    /** Explicit override when the user has toggled the setting, null when following the preset. */
    fun explicitEnabled(prefs: SharedPreferences): Boolean? =
        if (prefs.contains(KEY_ENABLED)) prefs.getBoolean(KEY_ENABLED, false) else null

    /** Effective switch: explicit override, else ON only for the QWERTY presets. */
    fun isEnabled(prefs: SharedPreferences): Boolean =
        explicitEnabled(prefs) ?: defaultEnabledFor(DeviceInputConfig(prefs).preset)

    fun setEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Removes the explicit override so the value follows the current device preset again. */
    fun resetToPresetDefault(prefs: SharedPreferences) {
        prefs.edit().remove(KEY_ENABLED).apply()
    }

    /**
     * Pure classifier. Only modifier-free keys (Shift is tolerated) are eligible:
     * Ctrl/Alt/Meta/Sym combinations are [Ignore] so Alt/Sym+IJKL stays a D-pad gesture.
     */
    fun classify(
        keyCode: Int,
        metaState: Int,
        singleKeyNav: Boolean = false,
        navLayout: String = DeviceInputConfig.LAYOUT_IJKL
    ): DrawerTypeSearchKey {
        if (!QwertyShortcutModel.isModifierFree(metaState)) return DrawerTypeSearchKey.Ignore
        if (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
            return DrawerTypeSearchKey.Backspace
        }
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) return DrawerTypeSearchKey.Exit
        val qwerty = QwertyKey.fromKeyCode(keyCode) ?: return DrawerTypeSearchKey.Ignore
        // Single-key navigation owns its layout letters; never swallow them as search text.
        if (QwertyShortcutModel.reservedForSingleKeyNav(qwerty, singleKeyNav, navLayout)) {
            return DrawerTypeSearchKey.Ignore
        }
        return DrawerTypeSearchKey.Type(qwerty.label[0])
    }

    /**
     * Classifies using the live preferences: returns a [DrawerTypeSearchKey.Type] only when the
     * feature is enabled, otherwise null. Alt/Sym+IJKL and single-key-nav letters return null.
     */
    fun openingChar(prefs: SharedPreferences, keyCode: Int, metaState: Int): Char? {
        if (!isEnabled(prefs)) return null
        val device = DeviceInputConfig(prefs)
        val navActive = device.singleKeyNav && !device.isGarahoPreset
        return when (val classified = classify(keyCode, metaState, navActive, device.navLayout)) {
            is DrawerTypeSearchKey.Type -> classified.char
            else -> null
        }
    }

    /** Appends one printable character, capped at [MAX_QUERY_LENGTH]. */
    fun appendChar(query: String, char: Char): String {
        if (query.length >= MAX_QUERY_LENGTH) return query
        return query + char
    }

    /**
     * Applies a classified key to the current query. Backspace deletes while text remains and
     * closes on an empty query; Escape always closes. [DrawerTypeSearchKey.Ignore] leaves the
     * query untouched and reports handled=false so the caller can pass the event on.
     */
    fun applyEdit(query: String, key: DrawerTypeSearchKey): DrawerTypeSearchEdit = when (key) {
        is DrawerTypeSearchKey.Type -> DrawerTypeSearchEdit(appendChar(query, key.char), false, true)
        DrawerTypeSearchKey.Backspace ->
            if (query.isNotEmpty()) DrawerTypeSearchEdit(query.dropLast(1), false, true)
            else DrawerTypeSearchEdit("", true, true)
        DrawerTypeSearchKey.Exit -> DrawerTypeSearchEdit(query, true, true)
        DrawerTypeSearchKey.Ignore -> DrawerTypeSearchEdit(query, false, false)
    }

    /** True when [keyCode] is an exit key for type-to-search (Backspace or Escape, unmodified). */
    fun isExitKey(keyCode: Int, metaState: Int): Boolean = when (classify(keyCode, metaState)) {
        is DrawerTypeSearchKey.Backspace, DrawerTypeSearchKey.Exit -> true
        else -> false
    }
}
