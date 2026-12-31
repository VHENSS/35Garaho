package zes.grh.widget.alarm

import zes.grh.widget.KeypadWidgetEditorMath
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize

/** Rows of the keypad-first Alarm Style editor, in top-to-bottom order. */
internal enum class AlarmRow(val key: String) {
    SIZE("size"),
    LAYOUT("layout"),
    WEEKDAY("weekday"),
    COUNTDOWN("countdown"),
    ACCENT("accent"),
    RESET("reset"),
    SAVE("save"),
    CANCEL("cancel")
}

/** What OK does on the currently focused Alarm editor row. */
internal enum class AlarmAction { CHOICE, TOGGLE, RESET, SAVE, CANCEL }

/**
 * Pure-JVM draft state for the full-screen keypad Alarm Style editor.
 *
 * Preserves all three global switches (`widgets.alarm.weekday/countdown/accent`) and the exact
 * per-size layout map the old dialog edited: switching the size row only changes which size's
 * preset is being arranged and previewed. Only the Android layer's Save writes
 * [AlarmLayout.remember] + the switches, so Cancel/Back/hang-up still roll everything back.
 */
internal class AlarmEditorModel(
    activeSize: WidgetSize,
    layouts: Map<WidgetSize, WidgetLayoutMode>,
    weekday: Boolean,
    countdown: Boolean,
    accent: Boolean
) {
    var activeSize: WidgetSize = activeSize
        private set
    val layouts: MutableMap<WidgetSize, WidgetLayoutMode> = LinkedHashMap<WidgetSize, WidgetLayoutMode>().apply {
        WidgetSize.values().forEach { put(it, layouts[it] ?: WidgetLayoutMode.GRID) }
    }
    var weekday: Boolean = weekday
        private set
    var countdown: Boolean = countdown
        private set
    var accent: Boolean = accent
        private set
    var selected: AlarmRow = AlarmRow.SIZE
        private set

    // ---------------------------------------------------------------- row traversal

    fun rows(): List<AlarmRow> = ALL_ROWS

    fun selectedIndex(): Int = rows().indexOf(selected).coerceAtLeast(0)

    fun currentRow(): AlarmRow = selected

    fun select(row: AlarmRow): Boolean {
        if (row !in ALL_ROWS) return false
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

    fun actionFor(row: AlarmRow): AlarmAction = when (row) {
        AlarmRow.SIZE, AlarmRow.LAYOUT -> AlarmAction.CHOICE
        AlarmRow.WEEKDAY, AlarmRow.COUNTDOWN, AlarmRow.ACCENT -> AlarmAction.TOGGLE
        AlarmRow.RESET -> AlarmAction.RESET
        AlarmRow.SAVE -> AlarmAction.SAVE
        AlarmRow.CANCEL -> AlarmAction.CANCEL
    }

    fun actionForCurrent(): AlarmAction = actionFor(selected)

    /** The layout preset remembered for the currently selected size. */
    fun currentLayout(): WidgetLayoutMode = layouts[activeSize] ?: WidgetLayoutMode.GRID

    fun choiceCount(row: AlarmRow): Int = when (row) {
        AlarmRow.SIZE -> WidgetSize.values().size
        AlarmRow.LAYOUT -> WidgetLayoutMode.values().size
        else -> 0
    }

    fun choiceIndex(row: AlarmRow): Int = when (row) {
        AlarmRow.SIZE -> activeSize.ordinal
        AlarmRow.LAYOUT -> currentLayout().ordinal
        else -> 0
    }

    /** Applies an option from the size/layout choice list. */
    fun choose(row: AlarmRow, index: Int): Boolean = when (row) {
        AlarmRow.SIZE -> WidgetSize.values().getOrNull(index)?.let { chooseSize(it) } ?: false
        AlarmRow.LAYOUT -> WidgetLayoutMode.values().getOrNull(index)?.let { chooseLayout(it) } ?: false
        else -> false
    }

    /** Selects the size preset being arranged/previewed; other sizes keep their own layout. */
    fun chooseSize(size: WidgetSize): Boolean {
        if (size == activeSize) return false
        activeSize = size
        return true
    }

    /** Changes only the selected size's layout preset (the old chooseLayout semantics). */
    fun chooseLayout(mode: WidgetLayoutMode): Boolean {
        if (currentLayout() == mode) return false
        layouts[activeSize] = mode
        return true
    }

    /** Flips one global switch. Returns true when the draft changed. */
    fun toggle(row: AlarmRow): Boolean {
        when (row) {
            AlarmRow.WEEKDAY -> weekday = !weekday
            AlarmRow.COUNTDOWN -> countdown = !countdown
            AlarmRow.ACCENT -> accent = !accent
            else -> return false
        }
        return true
    }

    /** Left/Right row adjustment with the shared accelerating repeat multiplier. */
    fun adjust(delta: Int, repeatCount: Int = 0): Boolean = when (actionFor(selected)) {
        AlarmAction.CHOICE -> {
            val count = choiceCount(selected)
            if (count <= 0) false
            else choose(selected, KeypadWidgetEditorMath.wrap(choiceIndex(selected) + delta, count))
        }
        AlarmAction.TOGGLE -> if (repeatCount == 0) toggle(selected) else false
        else -> false
    }

    companion object {
        private val ALL_ROWS: List<AlarmRow> = listOf(
            AlarmRow.SIZE, AlarmRow.LAYOUT, AlarmRow.WEEKDAY, AlarmRow.COUNTDOWN,
            AlarmRow.ACCENT, AlarmRow.RESET, AlarmRow.SAVE, AlarmRow.CANCEL
        )
    }
}
