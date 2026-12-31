package zes.grh.garaho

import android.content.SharedPreferences
import zes.grh.ui.launcher.LockScreen
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure-JVM state, edit rules, preference snapshots and navigation model for the keypad-first
 * lock-screen appearance editor ([KeypadLockScreenEditor]).
 *
 * The model owns **no new preference keys**: every constant below is the exact key already read
 * by [LockScreen] / [zes.grh.core.LockMask] and already covered by `.vhlbackup` and the global
 * `Reset.Group.LOCKSCREEN` reset. The editor therefore stays drop-in compatible with old backups
 * and with the settings screen that also writes `garaho.lock.mode` / `garaho.lock.flipGuard`.
 *
 * Editing is a draft: every change is written to the live preferences so the pinned
 * [LockScreen] preview (and the real lock page if it is visible) redraws immediately. [capture]
 * keeps the exact set of values that existed before the editor opened and [restore] is the
 * Cancel / Back / hang-up rollback. Saving simply records the previous snapshot in
 * `SettingsHistory` and keeps the already-written draft. Nothing here touches Android views,
 * so every rule below is covered by plain JUnit tests (MemoryPrefs, no Robolectric).
 */
internal object LockScreenEditorModel {
    // ---------------------------------------------------------------- row model

    enum class RowKind { TOGGLE, CHOICE, NUMBER, COLOR, FORMAT, QUICK_ALIGN, RESET_PART, RESET_ALL, SAVE, CANCEL, ACTION }

    /** One focusable row of the single-column editor, in visual order. */
    data class Row(
        val id: String,
        val kind: RowKind,
        val section: String,
        val key: String? = null,
        val part: String? = null
    )

    /** Range, default, step and display suffix of an adjustable numeric row. */
    data class NumericSpec(val range: IntRange, val defaultValue: Int, val step: Int, val unit: String)

    const val SEC_LOCK = "lock"
    const val SEC_WALL = "wall"
    const val SEC_MASK = "mask"
    const val SEC_TEXT = "text"
    const val SEC_CLOCK = "clock"
    const val SEC_FORMATS = "formats"
    const val SEC_ELEMENTS = "elements"
    const val SEC_BARS = "bars"

    val SECTION_ORDER: List<String> = listOf(
        SEC_LOCK, SEC_WALL, SEC_MASK, SEC_TEXT, SEC_CLOCK,
        SEC_FORMATS, SEC_ELEMENTS, SEC_BARS
    )

    // ---------------------------------------------------------------- keys (pre-existing only)

    const val KEY_ENABLED = "lockscreen.enabled"
    const val KEY_UNLOCK_METHOD = "garaho.lock.mode"
    const val KEY_FLIP_GUARD = "garaho.lock.flipGuard"
    const val KEY_CUSTOM_WALL = "lockscreen.customWall"
    const val KEY_CLOCK_STYLE = "lockscreen.clockStyle"
    const val KEY_DATE_VISIBLE = "lockscreen.dateVisible"
    const val KEY_DATE_FOLLOW = "lockscreen.dateFollow"
    const val KEY_DATE_ABOVE = "lockscreen.dateAbove"
    const val KEY_DATE_ALIGN = "lockscreen.dateAlign"
    const val KEY_HEIGHT = "lockscreen.height"
    const val KEY_SHOW_STATUS = "lockscreen.showStatus"
    const val KEY_SHOW_NAV = "lockscreen.showNav"

    /** Dead legacy key that only the original reset removed; restored on Cancel, cleared on Reset. */
    const val KEY_LEGACY_UNLOCK_MODE = "lockscreen.unlockMode"

    // Keys owned by LockScreen's companion so the editor can never drift from the renderer.
    val KEY_SNAP: String = LockScreen.SNAP_KEY
    val KEY_TIME_FORMAT: String = LockScreen.TIME_FORMAT_KEY
    val KEY_DATE_FORMAT: String = LockScreen.DATE_FORMAT_KEY
    val KEY_HINT_FORMAT: String = LockScreen.HINT_FORMAT_KEY
    val KEY_HINT_VISIBLE: String = LockScreen.HINT_VISIBLE_KEY
    val KEY_MASK_ENABLED: String = LockScreen.MASK_ENABLED_KEY
    val KEY_MASK_OPACITY: String = LockScreen.MASK_OPACITY_KEY
    val KEY_MASK_COLOR: String = LockScreen.MASK_COLOR_KEY
    val KEY_FONT_FAMILY: String = LockScreen.FONT_FAMILY_KEY
    val KEY_FONT_WEIGHT: String = LockScreen.FONT_WEIGHT_KEY
    val KEY_TEXT_COLOR: String = LockScreen.TEXT_COLOR_KEY

    val PARTS: List<String> = LockScreen.PARTS
    val PART_FIELDS: List<String> = listOf(
        LockScreen.FIELD_SCALE, LockScreen.FIELD_DX, LockScreen.FIELD_DY,
        LockScreen.FIELD_ALIGN, LockScreen.FIELD_LINE
    )

    fun partKey(part: String, field: String): String = LockScreen.partKey(part, field)

    // ---------------------------------------------------------------- ranges / defaults

    val MASK_OPACITY_RANGE = 0..100
    const val DEFAULT_MASK_OPACITY = 30
    const val DEFAULT_MASK_COLOR = 0xFF000000.toInt()
    val HEIGHT_RANGE = 180..640
    const val DEFAULT_HEIGHT = 320
    val PART_SCALE_RANGE = 50..200
    val PART_LINE_RANGE = 50..200
    val PART_OFFSET_RANGE = -600..600
    const val DEFAULT_PART_SCALE = 100
    const val DEFAULT_PART_LINE = 100

    const val UNLOCK_METHOD_COUNT = 4
    const val FONT_FAMILY_COUNT = 6
    const val FONT_WEIGHT_COUNT = 5
    const val DATE_ALIGN_COUNT = 3
    const val PART_ALIGN_COUNT = 4
    const val QUICK_ALIGN_COUNT = 6

    /** The renderer's own snap grid for free placement (1/32 of the screen). */
    const val SNAP_DIVISIONS = 32

    /**
     * Every editable preference and its runtime default (the same defaults [LockScreen] and
     * [LockMask] use when the key is absent). [EDITABLE_KEYS] is derived from this map.
     */
    val DEFAULTS: Map<String, Any> = buildMap {
        put(KEY_ENABLED, false)
        put(KEY_UNLOCK_METHOD, 0)
        put(KEY_FLIP_GUARD, true)
        put(KEY_CUSTOM_WALL, false)
        put(KEY_MASK_ENABLED, true)
        put(KEY_MASK_OPACITY, DEFAULT_MASK_OPACITY)
        put(KEY_MASK_COLOR, DEFAULT_MASK_COLOR)
        put(KEY_FONT_FAMILY, 0)
        put(KEY_FONT_WEIGHT, 2)
        put(KEY_TEXT_COLOR, LockScreen.FOLLOW_THEME_TEXT)
        put(KEY_CLOCK_STYLE, 0)
        put(KEY_DATE_VISIBLE, true)
        put(KEY_DATE_FOLLOW, true)
        put(KEY_DATE_ABOVE, true)
        put(KEY_DATE_ALIGN, 0)
        put(KEY_HEIGHT, DEFAULT_HEIGHT)
        put(KEY_TIME_FORMAT, "")
        put(KEY_DATE_FORMAT, "")
        put(KEY_HINT_FORMAT, "")
        put(KEY_SNAP, true)
        put(KEY_HINT_VISIBLE, true)
        put(KEY_SHOW_STATUS, false)
        put(KEY_SHOW_NAV, false)
        for (part in PARTS) {
            put(partKey(part, LockScreen.FIELD_SCALE), DEFAULT_PART_SCALE)
            put(partKey(part, LockScreen.FIELD_DX), 0)
            put(partKey(part, LockScreen.FIELD_DY), 0)
            put(partKey(part, LockScreen.FIELD_ALIGN), 0)
            put(partKey(part, LockScreen.FIELD_LINE), DEFAULT_PART_LINE)
        }
    }

    /** All keys the editor can write (38): the whole original LockScreenSettings surface. */
    val EDITABLE_KEYS: List<String> = DEFAULTS.keys.toList()

    /**
     * "Reset lock screen settings" clears every editable key plus the dead legacy
     * `lockscreen.unlockMode` entry — the same surface the global `Reset.Group.LOCKSCREEN`
     * removes — while leaving unrelated data (`garaho.lock.customKeyCode`, fonts, desktop,
     * backup history, ...) completely untouched.
     */
    val RESET_KEYS: List<String> = EDITABLE_KEYS + KEY_LEGACY_UNLOCK_MODE

    /** Everything Cancel must be able to put back exactly as it was (values and absence). */
    val SNAPSHOT_KEYS: List<String> = RESET_KEYS

    // ---------------------------------------------------------------- rows

    val ROWS: List<Row> = buildList {
        add(Row("enabled", RowKind.TOGGLE, SEC_LOCK, KEY_ENABLED))
        add(Row("lock_now", RowKind.ACTION, SEC_LOCK))
        add(Row("unlock_method", RowKind.CHOICE, SEC_LOCK, KEY_UNLOCK_METHOD))
        add(Row("flip_guard", RowKind.TOGGLE, SEC_LOCK, KEY_FLIP_GUARD))

        add(Row("wall_custom", RowKind.TOGGLE, SEC_WALL, KEY_CUSTOM_WALL))
        add(Row("wall_choose", RowKind.ACTION, SEC_WALL))

        add(Row("mask_enabled", RowKind.TOGGLE, SEC_MASK, KEY_MASK_ENABLED))
        add(Row("mask_opacity", RowKind.NUMBER, SEC_MASK, KEY_MASK_OPACITY))
        add(Row("mask_color", RowKind.COLOR, SEC_MASK, KEY_MASK_COLOR))

        add(Row("font_family", RowKind.CHOICE, SEC_TEXT, KEY_FONT_FAMILY))
        add(Row("font_weight", RowKind.CHOICE, SEC_TEXT, KEY_FONT_WEIGHT))
        add(Row("text_color", RowKind.COLOR, SEC_TEXT, KEY_TEXT_COLOR))
        add(Row("text_color_follow", RowKind.ACTION, SEC_TEXT))

        add(Row("clock_style", RowKind.CHOICE, SEC_CLOCK, KEY_CLOCK_STYLE))
        add(Row("date_visible", RowKind.TOGGLE, SEC_CLOCK, KEY_DATE_VISIBLE))
        add(Row("date_follow", RowKind.TOGGLE, SEC_CLOCK, KEY_DATE_FOLLOW))
        add(Row("date_above", RowKind.CHOICE, SEC_CLOCK, KEY_DATE_ABOVE))
        add(Row("date_align", RowKind.CHOICE, SEC_CLOCK, KEY_DATE_ALIGN))
        add(Row("height", RowKind.NUMBER, SEC_CLOCK, KEY_HEIGHT))

        add(Row("time_format", RowKind.FORMAT, SEC_FORMATS, KEY_TIME_FORMAT))
        add(Row("date_format", RowKind.FORMAT, SEC_FORMATS, KEY_DATE_FORMAT))
        add(Row("hint_format", RowKind.FORMAT, SEC_FORMATS, KEY_HINT_FORMAT))

        add(Row("snap", RowKind.TOGGLE, SEC_ELEMENTS, KEY_SNAP))
        for (part in PARTS) {
            if (part == "hint") {
                add(Row(partRowId(part, "visible"), RowKind.TOGGLE, SEC_ELEMENTS, KEY_HINT_VISIBLE, part))
            }
            add(Row(partRowId(part, "dx"), RowKind.NUMBER, SEC_ELEMENTS, partKey(part, LockScreen.FIELD_DX), part))
            add(Row(partRowId(part, "dy"), RowKind.NUMBER, SEC_ELEMENTS, partKey(part, LockScreen.FIELD_DY), part))
            add(Row(partRowId(part, "scale"), RowKind.NUMBER, SEC_ELEMENTS, partKey(part, LockScreen.FIELD_SCALE), part))
            add(Row(partRowId(part, "line"), RowKind.NUMBER, SEC_ELEMENTS, partKey(part, LockScreen.FIELD_LINE), part))
            add(Row(partRowId(part, "align"), RowKind.CHOICE, SEC_ELEMENTS, partKey(part, LockScreen.FIELD_ALIGN), part))
            add(Row(partRowId(part, "quick"), RowKind.QUICK_ALIGN, SEC_ELEMENTS, null, part))
            add(Row(partRowId(part, "reset"), RowKind.RESET_PART, SEC_ELEMENTS, null, part))
        }

        add(Row("show_status", RowKind.TOGGLE, SEC_BARS, KEY_SHOW_STATUS))
        add(Row("show_nav", RowKind.TOGGLE, SEC_BARS, KEY_SHOW_NAV))

        // Reset, Save, and Cancel live on the editor softkeys, so the list ends on the last setting.
    }

    val ROW_COUNT: Int get() = ROWS.size

    fun partRowId(part: String, what: String): String = "part:$part:$what"

    fun rowById(id: String): Row? = ROWS.firstOrNull { it.id == id }

    fun firstRowOf(section: String): Int = ROWS.indexOfFirst { it.section == section }

    // ---------------------------------------------------------------- navigation

    /** Positive modulo so Up from row 0 wraps to the last row and Down from the last wraps to 0. */
    fun wrap(index: Int, count: Int): Int =
        if (count <= 0) 0 else ((index % count) + count) % count

    fun moveSelection(index: Int, delta: Int, count: Int = ROW_COUNT): Int = wrap(index + delta, count)

    /** 0..5 → (axis, edge) for [LockScreen.alignPart]: 0 horizontal, 1 vertical; edges 0/1/2. */
    fun quickAlignTarget(index: Int): Pair<Int, Int>? = when (index) {
        0 -> 0 to 0
        1 -> 0 to 1
        2 -> 0 to 2
        3 -> 1 to 0
        4 -> 1 to 1
        5 -> 1 to 2
        else -> null
    }

    // ---------------------------------------------------------------- typed reads

    fun boolDefault(key: String): Boolean = DEFAULTS[key] as? Boolean ?: false
    fun intDefault(key: String): Int = DEFAULTS[key] as? Int ?: 0
    fun textDefault(key: String): String = DEFAULTS[key] as? String ?: ""

    fun readBool(prefs: SharedPreferences, key: String): Boolean =
        prefs.getBoolean(key, boolDefault(key))

    fun readInt(prefs: SharedPreferences, key: String): Int =
        prefs.getInt(key, intDefault(key))

    fun readText(prefs: SharedPreferences, key: String): String =
        prefs.getString(key, textDefault(key)) ?: ""

    fun writeBool(prefs: SharedPreferences, key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun writeInt(prefs: SharedPreferences, key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun writeText(prefs: SharedPreferences, key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    // ---------------------------------------------------------------- toggle / choice rules

    /** Flips a boolean row. Returns true because a toggle always changes the draft. */
    fun toggle(prefs: SharedPreferences, row: Row): Boolean {
        val key = row.key ?: return false
        if (row.kind != RowKind.TOGGLE) return false
        writeBool(prefs, key, !readBool(prefs, key))
        return true
    }

    fun choiceCount(row: Row): Int = when (row.id) {
        "unlock_method" -> UNLOCK_METHOD_COUNT
        "font_family" -> FONT_FAMILY_COUNT
        "font_weight" -> FONT_WEIGHT_COUNT
        "clock_style" -> 2
        "date_above" -> 2
        "date_align" -> DATE_ALIGN_COUNT
        else -> if (row.id.endsWith(":align")) PART_ALIGN_COUNT else 0
    }

    /** Current option index of a choice row (dateAbove is a boolean pref read as Above=0/Below=1). */
    fun choiceValue(prefs: SharedPreferences, row: Row): Int {
        val count = choiceCount(row)
        if (count <= 0) return 0
        if (row.id == "date_above") return if (readBool(prefs, KEY_DATE_ABOVE)) 0 else 1
        val key = row.key ?: return 0
        return prefs.getInt(key, intDefault(key)).coerceIn(0, count - 1)
    }

    fun writeChoice(prefs: SharedPreferences, row: Row, index: Int) {
        val count = choiceCount(row)
        if (count <= 0) return
        val value = index.coerceIn(0, count - 1)
        if (row.id == "date_above") {
            writeBool(prefs, KEY_DATE_ABOVE, value == 0)
        } else {
            val key = row.key ?: return
            writeInt(prefs, key, value)
        }
    }

    private fun stepChoice(prefs: SharedPreferences, row: Row, direction: Int): Boolean {
        val count = choiceCount(row)
        if (count <= 1) return false
        writeChoice(prefs, row, wrap(choiceValue(prefs, row) + direction, count))
        return true
    }

    // ---------------------------------------------------------------- numeric rules

    fun numericSpec(row: Row): NumericSpec? = when (row.id) {
        "mask_opacity" -> NumericSpec(MASK_OPACITY_RANGE, DEFAULT_MASK_OPACITY, 1, "%")
        "height" -> NumericSpec(HEIGHT_RANGE, DEFAULT_HEIGHT, 10, " dp")
        else -> when {
            row.id.endsWith(":scale") -> NumericSpec(PART_SCALE_RANGE, DEFAULT_PART_SCALE, 5, "%")
            row.id.endsWith(":line") -> NumericSpec(PART_LINE_RANGE, DEFAULT_PART_LINE, 5, "%")
            row.id.endsWith(":dx") || row.id.endsWith(":dy") ->
                NumericSpec(PART_OFFSET_RANGE, 0, 10, "‰")
            else -> null
        }
    }

    /** The LockScreen field ("dx"/"dy") of a part offset row; null for every other row. */
    fun partField(row: Row): String? = when {
        row.part == null -> null
        row.id.endsWith(":dx") -> LockScreen.FIELD_DX
        row.id.endsWith(":dy") -> LockScreen.FIELD_DY
        else -> null
    }

    fun readNumeric(prefs: SharedPreferences, row: Row): Int {
        val spec = numericSpec(row) ?: return 0
        val key = row.key ?: return spec.defaultValue
        return prefs.getInt(key, spec.defaultValue).coerceIn(spec.range)
    }

    /** Rounds a value to the renderer's 1/32-screen snap grid (used by "Magnetic snapping"). */
    fun snapOffset(value: Int): Int {
        val step = 1000f / SNAP_DIVISIONS
        return (Math.round(value / step) * step).roundToInt().coerceIn(PART_OFFSET_RANGE)
    }

    /** Repeated D-pad steps accelerate after a short hold, exactly like the other keypad editors. */
    fun repeatMultiplier(repeatCount: Int): Int = when {
        repeatCount >= 12 -> 10
        repeatCount >= 6 -> 4
        else -> 1
    }

    /**
     * Writes one part offset. When [KEY_DATE_FOLLOW] is on, moving the time by a delta also
     * moves the date by the same delta (and the date's own offset keeps its own value), which
     * is the same follow rule [LockScreen.alignPart] applies to "date follows the clock".
     */
    fun writePartOffset(prefs: SharedPreferences, part: String, field: String, value: Int) {
        if (field != LockScreen.FIELD_DX && field != LockScreen.FIELD_DY) return
        val old = prefs.getInt(partKey(part, field), 0).coerceIn(PART_OFFSET_RANGE)
        val next = value.coerceIn(PART_OFFSET_RANGE)
        val editor = prefs.edit().putInt(partKey(part, field), next)
        if (part == "time" && prefs.getBoolean(KEY_DATE_FOLLOW, true)) {
            val dateKey = partKey("date", field)
            val dateOld = prefs.getInt(dateKey, 0).coerceIn(PART_OFFSET_RANGE)
            val dateNext = (dateOld + (next - old)).coerceIn(PART_OFFSET_RANGE)
            editor.putInt(dateKey, dateNext)
        }
        editor.apply()
    }

    /** Exact numeric entry (from the numeric input page) or numeric row writes. */
    fun writeNumericValue(prefs: SharedPreferences, row: Row, value: Int) {
        val spec = numericSpec(row) ?: return
        val key = row.key ?: return
        val clamped = value.coerceIn(spec.range)
        val field = partField(row)
        if (row.part != null && field != null) {
            writePartOffset(prefs, row.part, field, clamped)
        } else {
            writeInt(prefs, key, clamped)
        }
    }

    /**
     * D-pad Left/Right nudge. Offset rows honour the preserved `lockscreen.snap` switch:
     * ON snaps the nudge to the renderer's own 1/32-screen grid, OFF moves in raw 10‰ steps.
     * Exact numeric entry is always available with OK and is never re-quantised.
     */
    private fun nudge(prefs: SharedPreferences, row: Row, direction: Int, repeatCount: Int): Boolean {
        val spec = numericSpec(row) ?: return false
        val old = readNumeric(prefs, row)
        val multiplier = repeatMultiplier(repeatCount)
        val snap = row.part != null && partField(row) != null && prefs.getBoolean(KEY_SNAP, true)
        val next = if (snap) {
            val step = 1000f / SNAP_DIVISIONS
            val cells = Math.round(old / step) + direction * multiplier
            (cells * step).roundToInt().coerceIn(spec.range)
        } else {
            (old + direction * spec.step * multiplier).coerceIn(spec.range)
        }
        if (next == old) return false
        writeNumericValue(prefs, row, next)
        return true
    }

    /**
     * D-pad Left/Right on the focused row. Toggles and choices change once per press (a held
     * key repeats without flickering); numeric rows step with acceleration. Returns true when
     * the row kind is adjustable at all.
     */
    fun adjust(prefs: SharedPreferences, row: Row, direction: Int, repeatCount: Int = 0): Boolean {
        if (direction == 0) return false
        return when (row.kind) {
            RowKind.TOGGLE -> {
                if (repeatCount == 0) toggle(prefs, row)
                true
            }
            RowKind.CHOICE -> {
                if (repeatCount == 0) stepChoice(prefs, row, direction)
                true
            }
            RowKind.NUMBER -> {
                nudge(prefs, row, direction, repeatCount)
                true
            }
            else -> false
        }
    }

    // ---------------------------------------------------------------- reset / rollback / save

    fun resetPart(prefs: SharedPreferences, part: String) {
        val editor = prefs.edit()
        for (field in PART_FIELDS) editor.remove(partKey(part, field))
        editor.apply()
    }

    fun resetAll(prefs: SharedPreferences) {
        val editor = prefs.edit()
        for (key in RESET_KEYS) editor.remove(key)
        editor.apply()
    }

    /** Exact draft snapshot of every preference the editor may write or remove (values + absence). */
    fun capture(prefs: SharedPreferences): Map<String, Any?> {
        val all = prefs.all
        val snapshot = LinkedHashMap<String, Any?>()
        for (key in SNAPSHOT_KEYS) if (all.containsKey(key)) snapshot[key] = all[key]
        return snapshot
    }

    /** Cancel / Back / hang-up rollback: restores old values and removes keys that did not exist. */
    fun restore(prefs: SharedPreferences, snapshot: Map<String, Any?>) {
        val editor = prefs.edit()
        for (key in SNAPSHOT_KEYS) editor.remove(key)
        for ((key, value) in snapshot) {
            if (key !in SNAPSHOT_KEYS) continue
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.mapNotNull { it as? String }.toSet())
            }
        }
        editor.apply()
    }

    /** True when saving should immediately show the lock page because it was just enabled. */
    fun newlyEnabled(snapshot: Map<String, Any?>, prefs: SharedPreferences): Boolean =
        (snapshot[KEY_ENABLED] as? Boolean ?: false) == false && prefs.getBoolean(KEY_ENABLED, false)

    // ---------------------------------------------------------------- formatting helpers

    val TIME_FORMAT_PRESETS: List<String> = listOf("HH:mm", "HH:mm:ss", "hh:mm a", "h:mm a")
    val DATE_FORMAT_PRESETS: List<String> = listOf(
        "yyyy.MM.dd EEEE", "yyyy/MM/dd", "MM/dd EEEE", "EEEE, MMM d"
    )
    val HINT_FORMAT_PRESETS: List<String> = listOf("%d%", "Charging %d%", "{p}%")

    fun formatPresets(key: String): List<String> = when (key) {
        KEY_TIME_FORMAT -> TIME_FORMAT_PRESETS
        KEY_DATE_FORMAT -> DATE_FORMAT_PRESETS
        KEY_HINT_FORMAT -> HINT_FORMAT_PRESETS
        else -> emptyList()
    }

    /**
     * Initial OptionPicker index for the format menu: 0 = Default (empty), 1..presets = the
     * matching preset, last index = Custom pattern… (also used when the current text is a
     * custom pattern that matches no preset).
     */
    fun formatMenuInitial(value: String, presets: List<String>): Int = when {
        value.isEmpty() -> 0
        presets.indexOf(value) >= 0 -> presets.indexOf(value) + 1
        else -> presets.size + 1
    }

    /** Opaque colours render as #RRGGBB; translucent ones as #AARRGGBB. */
    fun formatHex(color: Int, includeAlpha: Boolean = true): String {
        val alpha = (color ushr 24) and 0xFF
        return if (includeAlpha && alpha != 0xFF) {
            String.format(Locale.US, "#%08X", color)
        } else {
            String.format(Locale.US, "#%06X", color and 0x00FFFFFF)
        }
    }

    /** Signed per-mille text, e.g. +31‰ / -31‰ / 0‰. */
    fun formatOffset(value: Int): String = if (value > 0) "+$value‰" else "$value‰"
}
