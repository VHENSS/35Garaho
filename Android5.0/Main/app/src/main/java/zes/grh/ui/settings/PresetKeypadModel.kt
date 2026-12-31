package zes.grh.ui.settings

import zes.grh.widget.weather.WeatherKeypadModel
import zes.grh.widget.weather.WeatherKeypadTextModel

/**
 * Pure-JVM rules for the keypad-first preset list and name entry.
 *
 * The persisted `local_presets` JSON format is untouched (see [Presets]); these helpers only
 * cover the navigation arithmetic and the name buffer used by the new physical-keypad UI.
 */
internal enum class PresetNameIssue { EMPTY }

internal object PresetNameRules {
    /** Same 60-character cap the legacy text field length filter applied. */
    const val MAX_LENGTH = 60

    /** Trims and caps exactly like [Presets.save] so the UI validates the stored value. */
    fun clean(raw: String): String = raw.trim().take(MAX_LENGTH)

    fun issue(raw: String): PresetNameIssue? = if (clean(raw).isEmpty()) PresetNameIssue.EMPTY else null
}

/** Focus-row arithmetic for the preset list (row 0 is always "Save current as preset"). */
internal object PresetNavModel {
    const val ROW_SAVE = 0

    fun rowCount(presetCount: Int): Int = presetCount.coerceAtLeast(0) + 1

    fun presetRow(presetIndex: Int): Int = presetIndex + 1

    fun wrap(index: Int, delta: Int, count: Int): Int {
        if (count <= 0) return 0
        val next = (index + delta) % count
        return if (next < 0) next + count else next
    }

    /** Focus the next surviving preset after deleting [deletedIndex], or the save row if empty. */
    fun rowAfterDelete(deletedIndex: Int, remaining: Int): Int {
        if (remaining <= 0) return ROW_SAVE
        return presetRow(deletedIndex.coerceIn(0, remaining - 1))
    }

    /** A fresh preset appends to the end of the persisted list. */
    fun rowAfterSave(newCount: Int): Int = presetRow(newCount - 1)
}

/**
 * Keypad-only name buffer for "Save current as preset".
 *
 * Reuses the tested physical-keypad text-entry state machine from the Weather editor so the
 * behavior matches the rest of 35Garaho: D-pad Left/Right moves the caret, Up/Down cycles the
 * pending character, digit keys use classic phone-keypad groups, `*` clears, `#` deletes,
 * the top-left softkey cycles abc → ABC → 123 → #+=, and OK commits + returns the trimmed
 * 60-character name. No text field / IME is involved.
 */
internal class PresetNameEntry(initial: String, maxLength: Int = PresetNameRules.MAX_LENGTH) {
    private val model = WeatherKeypadTextModel(PresetNameRules.clean(initial), maxLength)

    val modeLabel: String get() = model.mode.label
    val length: Int get() = model.text.length
    val cursor: Int get() = model.cursor
    val pending: Char? get() = model.pending

    fun cursorLeft(): Boolean = model.moveLeft()
    fun cursorRight(): Boolean = model.moveRight()
    fun step(delta: Int): Boolean = model.step(delta)
    fun digit(value: Int): Boolean = model.tapDigit(value)
    fun delete(): Boolean = model.backspace()
    fun clear(): Boolean = model.clear()
    fun cycleMode(): Boolean = model.cycleMode(1)

    /** Caret / pending-candidate preview, identical to the Weather text-entry screen. */
    fun preview(): String = model.preview()

    /** Commits a pending character and returns the validated (trimmed, capped) preset name. */
    fun submit(): String = PresetNameRules.clean(model.apply())

    fun isLowerMode(): Boolean = model.mode == WeatherKeypadModel.TextMode.LOWER
}
