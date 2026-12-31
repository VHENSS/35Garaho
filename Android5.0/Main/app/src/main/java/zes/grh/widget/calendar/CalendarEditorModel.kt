package zes.grh.widget.calendar

import zes.grh.core.Languages
import zes.grh.core.Localization
import zes.grh.widget.KeypadWidgetEditorMath
import java.text.SimpleDateFormat
import java.util.Locale

/** Rows of the keypad-first Calendar Settings editor, in top-to-bottom order. */
internal enum class CalendarRow(val key: String) {
    YEAR("year"),
    MONTH("month"),
    EDGE("edge"),
    ALIGN("align"),
    SIZE("size"),
    OFFSET_X("offsetX"),
    OFFSET_Y("offsetY"),
    AGENDA("agenda"),
    LIST("list"),
    WIDE_MODE("wideMode"),
    WEEK_START("weekStart"),
    HOLIDAYS("holidays"),
    PREVIEW_SIZE("previewSize"),
    CAL_LANGUAGE("calendarLanguage"),
    RESET("reset"),
    SAVE("save"),
    CANCEL("cancel")
}

/** What OK does on the currently focused Calendar editor row. */
internal enum class CalendarAction { TOGGLE, CHOICE, NUMBER, HOLIDAYS, RESET, SAVE, CANCEL }

/**
 * Pure-JVM state for the full-screen keypad Calendar Settings editor.
 *
 * It holds the exact same draft fields the old touch dialog held (a mutable [CalendarStyle] plus
 * `widgets.monday`, `widgets.agenda`, `widgets.holidays` and the calendar language tag). Nothing is
 * written to [android.content.SharedPreferences] here: the Android layer only persists this draft
 * from its Save action, so Back / hang-up / Cancel still roll everything back by simply not saving.
 *
 * All original touch rules are kept in the model:
 *  - the event-list row only exists while system events are on;
 *  - turning system events off also clears the list and the 4×2 agenda-only mode;
 *  - turning the list off falls the 4×2 content back to calendar-only;
 *  - choosing 4×2 Agenda-only turns system events + the list on and switches the preview to 4×2;
 *  - the initial state is normalised exactly like the old dialog did before it was shown.
 */
internal class CalendarEditorModel(
    val design: CalendarStyle,
    monday: Boolean,
    sync: Boolean,
    holidays: String,
    languageTag: String = "",
    previewSize: Int = PREVIEW_4X4
) {
    var monday: Boolean = monday
        private set
    var sync: Boolean = sync
        private set
    var holidays: String = holidays
        private set
    var languageTag: String = languageTag
        private set
    var previewSize: Int = previewSize.coerceIn(PREVIEW_4X4, PREVIEW_2X2)
        private set
    var selected: CalendarRow = CalendarRow.YEAR
        private set

    init {
        // The old dialog normalised stale/inconsistent persisted state before building its UI:
        // a list without system events is meaningless and agenda-only needs the list.
        if (!sync) {
            design.list = false
            design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY
        }
        if (design.wideMode == CalendarStyle.WIDE_AGENDA_ONLY && !design.list) {
            design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY
        }
        selected = rows().first()
    }

    // ---------------------------------------------------------------- row traversal

    /** The rows the user can focus, top to bottom. [CalendarRow.LIST] is hidden without events. */
    fun rows(): List<CalendarRow> = if (sync) ALL_ROWS else ALL_ROWS.filter { it != CalendarRow.LIST }

    fun selectedIndex(): Int = rows().indexOf(selected).coerceAtLeast(0)

    fun currentRow(): CalendarRow = selected

    /** Focuses [row] when it is currently reachable (touch row tap). */
    fun select(row: CalendarRow): Boolean {
        if (row !in rows()) return false
        selected = row
        return true
    }

    /** Moves focus by [delta] rows and wraps around both ends (no focus trap). */
    fun move(delta: Int) {
        val list = rows()
        if (list.isEmpty()) return
        val current = list.indexOf(selected).let { if (it < 0) 0 else it }
        selected = list[KeypadWidgetEditorMath.wrap(current + delta, list.size)]
    }

    // ---------------------------------------------------------------- actions

    fun actionFor(row: CalendarRow): CalendarAction = when (row) {
        CalendarRow.YEAR, CalendarRow.MONTH, CalendarRow.AGENDA, CalendarRow.LIST -> CalendarAction.TOGGLE
        CalendarRow.EDGE, CalendarRow.ALIGN, CalendarRow.WIDE_MODE,
        CalendarRow.WEEK_START, CalendarRow.PREVIEW_SIZE, CalendarRow.CAL_LANGUAGE -> CalendarAction.CHOICE
        CalendarRow.SIZE, CalendarRow.OFFSET_X, CalendarRow.OFFSET_Y -> CalendarAction.NUMBER
        CalendarRow.HOLIDAYS -> CalendarAction.HOLIDAYS
        CalendarRow.RESET -> CalendarAction.RESET
        CalendarRow.SAVE -> CalendarAction.SAVE
        CalendarRow.CANCEL -> CalendarAction.CANCEL
    }

    fun actionForCurrent(): CalendarAction = actionFor(selected)

    /** Flips one boolean row. Returns true when the draft changed. */
    fun toggle(row: CalendarRow): Boolean {
        when (row) {
            CalendarRow.YEAR -> design.year = !design.year
            CalendarRow.MONTH -> design.month = !design.month
            CalendarRow.AGENDA -> applyAgenda(!sync)
            CalendarRow.LIST -> applyList(!design.list)
            else -> return false
        }
        return true
    }

    private fun applyAgenda(on: Boolean) {
        sync = on
        // Turning device events on brings the list along; turning them off removes both and
        // leaves the 4×2 content in calendar-only mode (legacy behaviour).
        design.list = on
        if (!on) design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY
    }

    private fun applyList(on: Boolean): Boolean {
        if (!sync) return false
        design.list = on
        // 4×2 agenda-only needs the list; hiding it falls back to the month grid.
        if (!on && design.wideMode == CalendarStyle.WIDE_AGENDA_ONLY) {
            design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY
        }
        return true
    }

    /** Sets the 4×2 content choice (0 = calendar only, 1 = agenda only). */
    private fun applyWideMode(index: Int): Boolean {
        val mode = index.coerceIn(CalendarStyle.WIDE_CALENDAR_ONLY, CalendarStyle.WIDE_AGENDA_ONLY)
        design.wideMode = mode
        if (mode == CalendarStyle.WIDE_AGENDA_ONLY) {
            // Agenda-only is meaningful only with system events and the event list on.
            sync = true
            design.list = true
            // Show the 4×2 tile this choice affects right away (old previewSelect(1)).
            previewSize = PREVIEW_4X2
        }
        return true
    }

    // ---------------------------------------------------------------- choice rows

    /** Number of options of a choice row, or 0 when [row] is not a choice. */
    fun choiceCount(row: CalendarRow): Int = when (row) {
        CalendarRow.EDGE -> EDGE_LABELS_COUNT
        CalendarRow.ALIGN -> ALIGN_LABELS_COUNT
        CalendarRow.WIDE_MODE -> 2
        CalendarRow.WEEK_START -> 2
        CalendarRow.PREVIEW_SIZE -> 3
        CalendarRow.CAL_LANGUAGE -> Languages.tags.size + 1
        else -> 0
    }

    /** Current option index of a choice row, or 0 when [row] is not a choice. */
    fun choiceIndex(row: CalendarRow): Int = when (row) {
        CalendarRow.EDGE -> design.edge
        CalendarRow.ALIGN -> design.align
        CalendarRow.WIDE_MODE -> design.wideMode
        CalendarRow.WEEK_START -> if (monday) 1 else 0
        CalendarRow.PREVIEW_SIZE -> previewSize
        CalendarRow.CAL_LANGUAGE -> languageIndex()
        else -> 0
    }

    /** Applies [index] from a choice list. Returns true when the draft changed. */
    fun choose(row: CalendarRow, index: Int): Boolean = when (row) {
        CalendarRow.EDGE -> setValue(index.coerceIn(0, EDGE_LABELS_COUNT - 1), design.edge) { design.edge = it }
        CalendarRow.ALIGN -> setValue(index.coerceIn(0, ALIGN_LABELS_COUNT - 1), design.align) { design.align = it }
        CalendarRow.WIDE_MODE -> applyWideMode(index)
        CalendarRow.WEEK_START -> setMonday(index == 1)
        CalendarRow.PREVIEW_SIZE -> setPreviewSize(index)
        CalendarRow.CAL_LANGUAGE -> chooseLanguage(index)
        else -> false
    }

    private inline fun setValue(next: Int, current: Int, assign: (Int) -> Unit): Boolean {
        if (next == current) return false
        assign(next)
        return true
    }

    private fun setMonday(value: Boolean): Boolean {
        if (monday == value) return false
        monday = value
        return true
    }

    private fun setPreviewSize(index: Int): Boolean {
        val next = index.coerceIn(PREVIEW_4X4, PREVIEW_2X2)
        if (next == previewSize) return false
        previewSize = next
        return true
    }

    fun previewCols(): Int = previewCols(previewSize)

    fun previewRows(): Int = previewRows(previewSize)

    fun hasTitle(): Boolean = design.year || design.month

    // ---------------------------------------------------------------- language

    /**
     * Option 0 is "follow app language"; options 1.. are the [Languages.appChoices] order.
     * Unknown stored tags are shown as Follow, mirroring the legacy Widget Layout Editor.
     */
    fun languageIndex(): Int {
        // Accept legacy script-free tags (zh-TW/zh-HK/zh-MO) from older prefs/backups.
        val tag = Languages.canonicalTag(languageTag)
        if (tag.isEmpty()) return 0
        val index = Languages.tags.indexOf(tag)
        return if (index < 0) 0 else index + 1
    }

    fun chooseLanguage(index: Int): Boolean {
        val next = if (index <= 0) "" else Languages.tags.getOrNull(index - 1) ?: return false
        if (next == languageTag) return false
        languageTag = next
        return true
    }

    /** Locale used for the live month preview; falls back to the app/calendar locale. */
    fun previewLocale(fallback: Locale): Locale {
        val tag = Languages.canonicalTag(languageTag)
        if (tag.isEmpty()) return fallback
        return Localization.localeFor(tag) ?: fallback
    }

    // ---------------------------------------------------------------- numeric rows

    fun numericRange(row: CalendarRow): IntRange? = when (row) {
        CalendarRow.SIZE -> SIZE_MIN..SIZE_MAX
        CalendarRow.OFFSET_X, CalendarRow.OFFSET_Y -> OFFSET_MIN..OFFSET_MAX
        else -> null
    }

    fun numericValue(row: CalendarRow): Int? = when (row) {
        CalendarRow.SIZE -> design.size
        CalendarRow.OFFSET_X -> design.x
        CalendarRow.OFFSET_Y -> design.y
        else -> null
    }

    /** Exact numeric entry (the keypad number sub-page) with the same clamp as the old slider. */
    fun setNumeric(row: CalendarRow, value: Int): Boolean {
        val range = numericRange(row) ?: return false
        val next = value.coerceIn(range.first, range.last)
        val current = numericValue(row) ?: return false
        if (next == current) return false
        when (row) {
            CalendarRow.SIZE -> design.size = next
            CalendarRow.OFFSET_X -> design.x = next
            CalendarRow.OFFSET_Y -> design.y = next
            else -> return false
        }
        return true
    }

    /** Left/Right row adjustment with the shared accelerating repeat multiplier. */
    fun adjust(delta: Int, repeatCount: Int = 0): Boolean = when (actionFor(selected)) {
        CalendarAction.TOGGLE -> if (repeatCount == 0) toggle(selected) else false
        CalendarAction.CHOICE -> {
            val count = choiceCount(selected)
            if (count <= 0) false
            else choose(selected, KeypadWidgetEditorMath.wrap(choiceIndex(selected) + delta, count))
        }
        CalendarAction.NUMBER -> {
            val range = numericRange(selected) ?: return false
            val value = numericValue(selected) ?: return false
            val step = KeypadWidgetEditorMath.repeatMultiplier(repeatCount)
            setNumeric(selected, (value + delta * step).coerceIn(range.first, range.last))
        }
        else -> false
    }

    // ---------------------------------------------------------------- holidays

    /** Replaces the raw holiday draft text (the text sub-page applies it transactionally). */
    fun setHolidays(text: String): Boolean {
        if (text == holidays) return false
        holidays = text
        return true
    }

    fun holidayTokens(): List<String> = splitHolidays(holidays)

    /** First invalid token in the draft, or null when every token is a valid date. */
    fun holidayError(): String? = holidayError(holidays)

    /** The exact value Save writes into `widgets.holidays` (deduplicated, single-spaced). */
    fun normalizedHolidays(): String = normalizeHolidays(holidays)

    /** Holiday keys for the live month preview (same tokens the renderer would read). */
    fun holidayPreviewSet(): Set<String> = holidayTokens().toSet()

    companion object {
        const val SIZE_MIN = 50
        const val SIZE_MAX = 200
        const val OFFSET_MIN = -100
        const val OFFSET_MAX = 100
        const val PREVIEW_4X4 = 0
        const val PREVIEW_4X2 = 1
        const val PREVIEW_2X2 = 2
        const val EDGE_LABELS_COUNT = 4
        const val ALIGN_LABELS_COUNT = 3

        private val ALL_ROWS: List<CalendarRow> = listOf(
            CalendarRow.YEAR, CalendarRow.MONTH, CalendarRow.EDGE, CalendarRow.ALIGN,
            CalendarRow.SIZE, CalendarRow.OFFSET_X, CalendarRow.OFFSET_Y,
            CalendarRow.AGENDA, CalendarRow.LIST, CalendarRow.WIDE_MODE,
            CalendarRow.WEEK_START, CalendarRow.HOLIDAYS, CalendarRow.PREVIEW_SIZE,
            CalendarRow.CAL_LANGUAGE, CalendarRow.RESET, CalendarRow.SAVE, CalendarRow.CANCEL
        )

        private val SPLIT = Regex("[,，\\s、]+")
        private val DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

        /** Old dialog tokenisation: commas (ASCII/full-width), ideographic comma and whitespace. */
        fun splitHolidays(text: String): List<String> =
            text.trim().split(SPLIT).filter { it.isNotBlank() }

        /** Exact legacy validator: MM-dd (expanded into 2000) or yyyy-MM-dd, strict calendar. */
        fun isValidHoliday(value: String): Boolean {
            val date = if (value.length == 5) "2000-$value" else value
            if (!DATE.matches(date)) return false
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(date)
            }.getOrNull() != null
        }

        fun holidayError(text: String): String? =
            splitHolidays(text).firstOrNull { !isValidHoliday(it) }

        fun normalizeHolidays(text: String): String =
            splitHolidays(text).distinct().joinToString(" ")

        fun previewCols(index: Int): Int = if (index == PREVIEW_2X2) 2 else 4

        fun previewRows(index: Int): Int = if (index == PREVIEW_4X4) 4 else 2
    }
}
