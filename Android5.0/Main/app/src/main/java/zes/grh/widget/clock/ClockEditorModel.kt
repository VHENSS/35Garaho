package zes.grh.widget.clock

import org.json.JSONArray
import org.json.JSONObject
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-JVM state and edit-history model behind the keypad-driven Clock Editor.
 *
 * The Android UI keeps [Clock] for measurement / drawing, but every editable block value lives
 * here so that stepping, clamping, commit/rollback and undo/redo can be verified without the
 * Android framework (see ClockEditorModelTest / ClockEditorStateMachineTest).
 *
 * Coordinate model (kept compatible with the existing widget format):
 *  - `x` / `y` are quarter-desktop-cell units (0..gx, 0..gy where gx = cols*4, gy = rows*4).
 *  - `fineX` / `fineY` are hundredths of one such unit (-100..100).
 *  - One 8x8 sub-grid step per desktop cell = half an x-unit = 50 fine units.
 *    Combined position (in 1/100 x-units) is `x*100 + fineX`, so 8 steps = 1 desktop cell.
 *  - Existing layouts (including odd fine offsets) stay untouched until the user moves them.
 */

internal const val CLOCK_EDITOR_MAX_BLOCKS = 64
internal const val CLOCK_EDITOR_HISTORY_LIMIT = 60

/** Shared preference keys. Kept in one pure-JVM place so per-size storage is testable. */
internal object ClockEditorStorage {
    const val MAGNETIC_KEY = "widgets.magnetic"
    fun clockKey(cols: Int, rows: Int): String = "widgets.clock.${cols}x$rows"
    fun paddingKey(cols: Int, rows: Int): String = "widgets.clock.padding.${cols}x$rows"
}

internal enum class ClockEditorMode { LIST, CANVAS_SELECT, CANVAS_MOVE }

internal enum class ClockEditorRow {
    BLOCK_PICKER, MOVE_ELEMENT, UNDO, REDO,
    ADD_ELEMENT, RESTORE_DEFAULT_ELEMENTS,
    VISIBLE, ACCENT, COLOR, MAGNETIC,
    ALIGN_QUICK_H, ALIGN_QUICK_V,
    METRIC_KIND, METRIC_DISPLAY, RING_WIDTH,
    YEAR_LAYOUT, YEAR_SIDE,
    PATTERN,
    DIRECTION, LANGUAGE, FAMILY, WEIGHT, ALIGN, SIZE, WIDTH, SPACING, OPACITY, LEADING, FINE_X, FINE_Y, SPLIT,
    ADD, DUPLICATE, DELETE, MOVE_UP, MOVE_DOWN,
    HORIZONTAL, RESET,
    PAD_LEFT, PAD_TOP, PAD_RIGHT, PAD_BOTTOM,
    SAVE, CANCEL
}

internal enum class ClockEditorKey {
    UP, DOWN, LEFT, RIGHT, OK, LONG_OK, DOUBLE_OK, BACK,
    SOFT_LEFT_TOP, SOFT_LEFT_BOTTOM, SOFT_RIGHT_TOP, SOFT_RIGHT_BOTTOM,
    PREV_BLOCK, NEXT_BLOCK, CENTER
}

internal enum class ClockEditorEffect {
    NONE,
    OPEN_BLOCK_PICKER, OPEN_ADD_MENU, OPEN_CHOICE, OPEN_NUMBER, OPEN_PATTERN, OPEN_COLOR,
    OPEN_GEOMETRY, OPEN_BLOCK_MENU, OPEN_CONFIRM_RESET, OPEN_CONFIRM_HORIZONTAL,
    OPEN_ELEMENT_PICKER, OPEN_CONFIRM_RESTORE_ELEMENTS,
    SAVE, CANCEL
}

internal enum class ClockEditorToast {
    SAVED, CANCELED, LIMIT_REACHED, DUPLICATED, DELETED, UNDONE, REDONE,
    UNDO_EMPTY, REDO_EMPTY, CENTERED, HIDDEN_BLOCK, RESET_DONE, HORIZONTAL_DONE,
    FIRST_BLOCK, LAST_BLOCK, MOVE_CANCELED, MOVE_COMMITTED, PATTERN_INVALID, NO_BLOCK,
    ELEMENT_HIDDEN, ELEMENT_RESTORED, ELEMENT_ADDED, DEFAULTS_RESTORED, DEFAULTS_UNCHANGED,
    LAST_VISIBLE
}

internal enum class ClockEditorGeometry {
    SUB_X, SUB_Y, FINE_X, FINE_Y, SIZE, WIDTH, YEAR_SIDE, OPACITY, LEADING
}

/** All 23 legacy Block fields plus the new optional `color` (0 = follow theme ink). */
internal data class ClockBlockState(
    var pattern: String,
    var x: Int,
    var y: Int,
    var size: Int,
    var weight: Int = 2,
    var align: Int = 1,
    var spacing: Int = 0,
    var opacity: Int = 100,
    var accent: Boolean = false,
    var split: Boolean = false,
    var widthLimit: Int = 16,
    var yearSide: Int = 0,
    var literal: Boolean = false,
    var visible: Boolean = true,
    var direction: Int = 0,
    var language: Int = 0,
    var family: Int = 0,
    var leading: Int = 100,
    var fineX: Int = 0,
    var fineY: Int = 0,
    var metric: Int = 0,
    var metricDisplay: Int = 0,
    var ringWidth: Int = 12,
    var color: Int = 0
) {
    val square: Boolean get() = yearSide > 0 && split

    fun copyState(): ClockBlockState = copy()

    fun toJson(): JSONObject = JSONObject()
        .put("pattern", pattern).put("x", x).put("y", y)
        .put("size", size).put("weight", weight).put("align", align)
        .put("spacing", spacing).put("opacity", opacity).put("accent", accent)
        .put("split", split).put("width", widthLimit).put("yearSide", yearSide)
        .put("literal", literal).put("visible", visible).put("direction", direction)
        .put("language", language).put("family", family).put("leading", leading)
        .put("fineX", fineX).put("fineY", fineY)
        .put("metric", metric).put("metricDisplay", metricDisplay).put("ringWidth", ringWidth)
        .put("color", color)

    companion object {
        /** Mirrors Clock.load() clamping so old JSON without `color` stays fully compatible. */
        fun fromJson(obj: JSONObject, gx: Int, gy: Int, defaultSide: Int): ClockBlockState {
            val pattern = obj.optString("pattern", "").take(128)
            val side = obj.optInt("yearSide", if (pattern == "yyyy") defaultSide else 0)
            return ClockBlockState(
                pattern,
                obj.optInt("x").coerceIn(0, gx),
                obj.optInt("y").coerceIn(0, gy),
                obj.optInt("size", 15).coerceIn(3, 80),
                obj.optInt("weight", 2).coerceIn(0, 4),
                obj.optInt("align", 1).coerceIn(0, 2),
                obj.optInt("spacing").coerceIn(-10, 40),
                obj.optInt("opacity", 100).coerceIn(0, 100),
                obj.optBoolean("accent"),
                obj.optBoolean("split"),
                obj.optInt("width", gx).coerceIn(1, gx),
                if (side <= 0) 0 else side.coerceIn(2, min(gx, gy)),
                obj.optBoolean("literal"),
                obj.optBoolean("visible", true),
                obj.optInt("direction").coerceIn(0, 4),
                obj.optInt("language").coerceIn(0, 4),
                obj.optInt("family").coerceIn(0, 5),
                obj.optInt("leading", 100).coerceIn(40, 250),
                obj.optInt("fineX").coerceIn(-100, 100),
                obj.optInt("fineY").coerceIn(-100, 100),
                obj.optInt("metric").coerceIn(0, 3),
                obj.optInt("metricDisplay").coerceIn(0, 2),
                obj.optInt("ringWidth", 12).coerceIn(3, 35),
                obj.optInt("color", 0)
            )
        }
    }
}

/** Date/time pattern validation kept identical to the previous ClockEditor EditText rules. */
internal object ClockEditorPatterns {
    fun isValid(pattern: String, literal: Boolean): Boolean {
        if (pattern.isBlank() || pattern.length > 128) return false
        if (literal) return true
        return runCatching {
            val formatter = SimpleDateFormat(pattern, Locale.US)
            formatter.format(Date(0L))
            true
        }.getOrDefault(false)
    }
}

/** Accelerating D-pad repeat shared by list stepping and numeric dialogs. */
internal fun clockEditorRepeatMultiplier(repeatCount: Int): Int = when {
    repeatCount >= 16 -> 10
    repeatCount >= 8 -> 5
    repeatCount >= 3 -> 2
    else -> 1
}

internal class ClockEditorModel(val cols: Int, val rows: Int) {
    val gx: Int = cols * 4
    val gy: Int = rows * 4
    val subCols: Int = cols * 8
    val subRows: Int = rows * 8
    val defaultSide: Int = min(gx, gy) * 3 / 8

    val blocks: MutableList<ClockBlockState> = ArrayList()
    val padding: IntArray = IntArray(4)
    var magnetic: Boolean = true

    var selected: Int = 0
    var listRow: Int = 0
    var mode: ClockEditorMode = ClockEditorMode.LIST
    var stepFine: Boolean = false
    var expanded: Boolean = false

    /** Last-used quick-alignment edges (0 left/top, 1 centre, 2 right/bottom). Not persisted. */
    var alignH: Int = 1
    var alignV: Int = 1

    /** UI supplies the rendered block size (in sub-grid units) for bounds-accurate alignment. */
    var sizeProvider: (() -> Pair<Float, Float>)? = null

    /**
     * UI supplies the rendered bounds (left, top, right, bottom) of block [index] in 8x8
     * sub-grid units so a newly added element can avoid overlapping the visible blocks.
     * null (pure JVM tests / before the first draw) falls back to the estimated text box.
     */
    var boundsProvider: ((Int) -> FloatArray?)? = null

    private val undoStack: ArrayDeque<String> = ArrayDeque()
    private val redoStack: ArrayDeque<String> = ArrayDeque()
    private var adjustScope: String? = null
    private var interactionSnapshot: String? = null

    // ---------------------------------------------------------------- lifecycle

    fun initialize(states: List<ClockBlockState>, pads: IntArray, magneticOn: Boolean) {
        blocks.clear()
        for (state in states.take(CLOCK_EDITOR_MAX_BLOCKS)) blocks.add(state.copyState())
        for (i in 0 until 4) padding[i] = (pads.getOrNull(i) ?: 0).coerceIn(0, 450)
        magnetic = magneticOn
        selected = 0
        listRow = 0
        mode = ClockEditorMode.LIST
        stepFine = false
        expanded = false
        alignH = 1
        alignV = 1
        undoStack.clear()
        redoStack.clear()
        adjustScope = null
        interactionSnapshot = null
        ensureSomeVisible()
        ensureSelection()
    }

    fun selectedBlock(): ClockBlockState? = blocks.getOrNull(selected)

    /**
     * Legacy / backup JSON may contain blocks that are all hidden (older editors allowed it).
     * Keep the editor and the tile from going blank by returning the first block to view.
     */
    private fun ensureSomeVisible() {
        if (blocks.isNotEmpty() && blocks.none { it.visible }) {
            blocks[0].visible = true
            selected = 0
        }
    }

    fun ensureSelection() {
        selected = if (blocks.isEmpty()) 0 else selected.coerceIn(0, blocks.lastIndex)
        ensureListRow()
    }

    fun ensureListRow() {
        val last = (rows().size - 1).coerceAtLeast(0)
        listRow = listRow.coerceIn(0, last)
    }

    fun currentRow(): ClockEditorRow? = rows().getOrNull(listRow)

    // ---------------------------------------------------------------- row catalogue

    fun rows(): List<ClockEditorRow> {
        val out = ArrayList<ClockEditorRow>(44)
        val b = selectedBlock()
        out.add(ClockEditorRow.BLOCK_PICKER)
        if (b != null) out.add(ClockEditorRow.MOVE_ELEMENT)
        out.add(ClockEditorRow.UNDO)
        out.add(ClockEditorRow.REDO)
        out.add(ClockEditorRow.ADD_ELEMENT)
        out.add(ClockEditorRow.RESTORE_DEFAULT_ELEMENTS)
        if (b != null) {
            out.add(ClockEditorRow.VISIBLE)
            out.add(ClockEditorRow.ACCENT)
            out.add(ClockEditorRow.COLOR)
            out.add(ClockEditorRow.MAGNETIC)
            out.add(ClockEditorRow.ALIGN_QUICK_H)
            out.add(ClockEditorRow.ALIGN_QUICK_V)
            if (b.metric > 0) {
                out.add(ClockEditorRow.METRIC_KIND)
                out.add(ClockEditorRow.METRIC_DISPLAY)
                out.add(ClockEditorRow.RING_WIDTH)
            }
            if (b.yearSide > 0) {
                out.add(ClockEditorRow.YEAR_LAYOUT)
                if (b.square) out.add(ClockEditorRow.YEAR_SIDE)
            }
            if (b.metric == 0) out.add(ClockEditorRow.PATTERN)
            if (b.metric > 0) {
                out.add(ClockEditorRow.FAMILY)
                out.add(ClockEditorRow.WEIGHT)
                out.add(ClockEditorRow.ALIGN)
                out.add(ClockEditorRow.DIRECTION)
                out.add(ClockEditorRow.SIZE)
                out.add(ClockEditorRow.WIDTH)
                out.add(ClockEditorRow.SPACING)
                out.add(ClockEditorRow.OPACITY)
                out.add(ClockEditorRow.LEADING)
                out.add(ClockEditorRow.FINE_X)
                out.add(ClockEditorRow.FINE_Y)
            } else {
                out.add(ClockEditorRow.DIRECTION)
                out.add(ClockEditorRow.LANGUAGE)
                out.add(ClockEditorRow.FAMILY)
                out.add(ClockEditorRow.WEIGHT)
                out.add(ClockEditorRow.ALIGN)
                out.add(ClockEditorRow.SIZE)
                if (!b.square) out.add(ClockEditorRow.WIDTH)
                out.add(ClockEditorRow.SPACING)
                out.add(ClockEditorRow.OPACITY)
                out.add(ClockEditorRow.LEADING)
                out.add(ClockEditorRow.FINE_X)
                out.add(ClockEditorRow.FINE_Y)
                if (b.yearSide == 0) out.add(ClockEditorRow.SPLIT)
            }
        }
        out.add(ClockEditorRow.ADD)
        if (b != null) {
            out.add(ClockEditorRow.DUPLICATE)
            out.add(ClockEditorRow.DELETE)
            out.add(ClockEditorRow.MOVE_UP)
            out.add(ClockEditorRow.MOVE_DOWN)
        }
        out.add(ClockEditorRow.HORIZONTAL)
        out.add(ClockEditorRow.RESET)
        out.add(ClockEditorRow.PAD_LEFT)
        out.add(ClockEditorRow.PAD_TOP)
        out.add(ClockEditorRow.PAD_RIGHT)
        out.add(ClockEditorRow.PAD_BOTTOM)
        out.add(ClockEditorRow.SAVE)
        out.add(ClockEditorRow.CANCEL)
        return out
    }

    // ---------------------------------------------------------------- snapshots / history

    fun snapshotJson(): String {
        val arr = JSONArray()
        for (b in blocks) arr.put(b.toJson())
        val pads = JSONArray()
        for (p in padding) pads.put(p)
        return JSONObject()
            .put("blocks", arr)
            .put("padding", pads)
            .put("selected", selected)
            .put("magnetic", magnetic)
            .toString()
    }

    /** Replaces blocks/padding/selection with a snapshot. Does not touch mode or step preferences. */
    fun restore(snapshot: String): Boolean {
        val obj = runCatching { JSONObject(snapshot) }.getOrNull() ?: return false
        val arr = obj.optJSONArray("blocks") ?: return false
        val restored = ArrayList<ClockBlockState>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            restored.add(ClockBlockState.fromJson(item, gx, gy, defaultSide))
        }
        blocks.clear()
        blocks.addAll(restored.take(CLOCK_EDITOR_MAX_BLOCKS))
        val pads = obj.optJSONArray("padding")
        for (i in 0 until 4) padding[i] = (pads?.optInt(i) ?: 0).coerceIn(0, 450)
        magnetic = obj.optBoolean("magnetic", magnetic)
        selected = obj.optInt("selected", 0)
        adjustScope = null
        ensureSomeVisible()
        ensureSelection()
        return true
    }

    private class ParsedSnapshot(
        val blocks: List<ClockBlockState>,
        val padding: IntArray,
        val magnetic: Boolean
    )

    private fun parseSnapshot(snapshot: String): ParsedSnapshot? {
        val obj = runCatching { JSONObject(snapshot) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("blocks") ?: return null
        val list = ArrayList<ClockBlockState>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            list.add(ClockBlockState.fromJson(item, gx, gy, defaultSide))
        }
        val pads = IntArray(4)
        val raw = obj.optJSONArray("padding")
        for (i in 0 until 4) pads[i] = (raw?.optInt(i) ?: 0).coerceIn(0, 450)
        return ParsedSnapshot(list, pads, obj.optBoolean("magnetic", true))
    }

    private fun dataDiffers(a: String, b: String): Boolean {
        val pa = parseSnapshot(a) ?: return true
        val pb = parseSnapshot(b) ?: return true
        return pa.blocks != pb.blocks || !pa.padding.contentEquals(pb.padding) || pa.magnetic != pb.magnetic
    }

    private fun trimUndo() {
        while (undoStack.size > CLOCK_EDITOR_HISTORY_LIMIT) undoStack.removeFirst()
    }

    private fun trimRedo() {
        while (redoStack.size > CLOCK_EDITOR_HISTORY_LIMIT) redoStack.removeFirst()
    }

    private fun pushUndoRaw(snapshot: String) {
        undoStack.addLast(snapshot)
        trimUndo()
        redoStack.clear()
        adjustScope = null
    }

    private fun beginAdjust(scope: String) {
        if (adjustScope == scope) return
        pushUndoRaw(snapshotJson())
        adjustScope = scope
    }

    fun endAdjust() {
        adjustScope = null
    }

    /** Runs a discrete edit; records one undo entry only when the data really changed. */
    private fun mutate(change: () -> Unit): Boolean {
        val before = snapshotJson()
        val beforeBlocks = blocks.map { it.copyState() }
        val beforePad = padding.copyOf()
        val beforeMagnetic = magnetic
        change()
        if (blocks == beforeBlocks && padding.contentEquals(beforePad) && magnetic == beforeMagnetic) {
            ensureSelection()
            return false
        }
        pushUndoRaw(before)
        ensureSelection()
        return true
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun pushUndoSnapshot(snapshot: String) {
        pushUndoRaw(snapshot)
    }

    /** Commits a transaction snapshot (e.g. geometry panel) if the data changed meanwhile. */
    fun commitUndoBefore(before: String): Boolean {
        if (!dataDiffers(before, snapshotJson())) return false
        pushUndoRaw(before)
        return true
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val current = snapshotJson()
        val previous = undoStack.removeLast()
        redoStack.addLast(current)
        trimRedo()
        restore(previous)
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val current = snapshotJson()
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        trimUndo()
        restore(next)
        return true
    }

    // ---------------------------------------------------------------- interaction (grab / touch)

    fun beginInteraction() {
        interactionSnapshot = snapshotJson()
        adjustScope = null
    }

    fun hasInteraction(): Boolean = interactionSnapshot != null

    /** Finishes a grab/drag; records the pre-interaction snapshot when anything changed. */
    fun endInteraction(): Boolean {
        val before = interactionSnapshot ?: return false
        interactionSnapshot = null
        val changed = dataDiffers(before, snapshotJson())
        if (changed) pushUndoRaw(before)
        return changed
    }

    fun cancelInteraction(): Boolean {
        val before = interactionSnapshot ?: return false
        interactionSnapshot = null
        val restored = restore(before)
        adjustScope = null
        return restored
    }

    /** Short OK while grabbing: commits coordinates to history and leaves MOVE for SELECT. */
    fun commitMove(): Boolean {
        val before = interactionSnapshot ?: return false
        interactionSnapshot = null
        val changed = dataDiffers(before, snapshotJson())
        if (changed) pushUndoRaw(before)
        if (mode == ClockEditorMode.CANVAS_MOVE) mode = ClockEditorMode.CANVAS_SELECT
        return changed
    }

    /**
     * Back while grabbing: restores the pre-move x/y/fineX/fineY and pushes the cancelled move
     * snapshot onto the undo stack, so Undo can bring the move back (and Redo returns to rest).
     */
    fun cancelMove(): Boolean {
        val before = interactionSnapshot ?: return false
        interactionSnapshot = null
        val moved = snapshotJson()
        val changed = dataDiffers(before, moved)
        restore(before)
        if (changed) pushUndoRaw(moved)
        if (mode == ClockEditorMode.CANVAS_MOVE) mode = ClockEditorMode.CANVAS_SELECT
        return changed
    }

    // ---------------------------------------------------------------- selection / mode

    fun selectBlock(index: Int): Boolean {
        if (index !in blocks.indices) return false
        selected = index
        listRow = 0
        endAdjust()
        ensureListRow()
        return true
    }

    fun selectRelative(delta: Int): Boolean {
        if (blocks.isEmpty() || delta == 0) return false
        val n = blocks.size
        selected = ((selected + delta) % n + n) % n
        listRow = 0
        endAdjust()
        ensureListRow()
        return true
    }

    fun enterCanvasSelect() {
        mode = ClockEditorMode.CANVAS_SELECT
        endAdjust()
    }

    fun enterList(row: Int = 1) {
        mode = ClockEditorMode.LIST
        adjustScope = null
        val last = (rows().size - 1).coerceAtLeast(0)
        listRow = row.coerceIn(0, last)
    }

    fun grab(): Boolean {
        if (selectedBlock() == null) return false
        beginInteraction()
        mode = ClockEditorMode.CANVAS_MOVE
        return true
    }

    fun toggleStep(): Boolean {
        stepFine = !stepFine
        return stepFine
    }

    fun toggleExpanded(): Boolean {
        expanded = !expanded
        return expanded
    }

    /** Combined 1/100-unit step for the active coarse/fine step mode. */
    fun stepHundredths(): Int = if (stepFine) 1 else 50

    // ---------------------------------------------------------------- position helpers

    fun blockSubX(): Int {
        val b = selectedBlock() ?: return 0
        return ((b.x * 100 + b.fineX) / 50.0).roundToInt().coerceIn(0, subCols)
    }

    fun blockSubY(): Int {
        val b = selectedBlock() ?: return 0
        return ((b.y * 100 + b.fineY) / 50.0).roundToInt().coerceIn(0, subRows)
    }

    fun positionHundredths(axis: Int): Int {
        val b = selectedBlock() ?: return 0
        return if (axis == 0) b.x * 100 + b.fineX else b.y * 100 + b.fineY
    }

    /** Writes one axis from a 1/100 x-unit combined coordinate (clamped to the widget bounds). */
    private fun setPositionHundredths(axis: Int, hundredths: Int) {
        val b = selectedBlock() ?: return
        val max = (if (axis == 0) gx else gy) * 100
        val v = hundredths.coerceIn(0, max)
        if (axis == 0) {
            b.x = v / 100
            b.fineX = v % 100
        } else {
            b.y = v / 100
            b.fineY = v % 100
        }
    }

    /** Writes one axis from an 8x8 sub-grid position (0..subCols / 0..subRows). */
    fun setSubPosition(axis: Int, sub: Int) {
        val count = if (axis == 0) subCols else subRows
        setPositionHundredths(axis, sub.coerceIn(0, count) * 50)
    }

    fun setPositionHundredthsRaw(axis: Int, hundredths: Int) {
        setPositionHundredths(axis, hundredths)
    }

    /** Raw year-block width edit from the corner handle (history is handled by the gesture). */
    fun setYearSideRaw(value: Int) {
        val b = selectedBlock() ?: return
        b.yearSide = value.coerceIn(2, min(gx, gy))
    }

    /** Moves the selected block by combined hundredths; 50 = one 8x8 sub-cell, 1 = fine step. */
    fun moveCurrentByHundredths(dx: Int, dy: Int): Boolean {
        val b = selectedBlock() ?: return false
        var changed = false
        if (dx != 0) {
            val from = b.x * 100 + b.fineX
            val to = (from + dx).coerceIn(0, gx * 100)
            if (to != from) {
                b.x = to / 100
                b.fineX = to % 100
                changed = true
            }
        }
        if (dy != 0) {
            val from = b.y * 100 + b.fineY
            val to = (from + dy).coerceIn(0, gy * 100)
            if (to != from) {
                b.y = to / 100
                b.fineY = to % 100
                changed = true
            }
        }
        return changed
    }

    /** Copies an 8x8 sub-grid position onto an arbitrary block (used by duplicate). */
    private fun setBlockSubPosition(target: ClockBlockState, axis: Int, sub: Int) {
        val count = if (axis == 0) subCols else subRows
        val total = sub.coerceIn(0, count) * 50
        if (axis == 0) {
            target.x = total / 100
            target.fineX = total % 100
        } else {
            target.y = total / 100
            target.fineY = total % 100
        }
    }

    // ---------------------------------------------------------------- quick alignment / centre

    /**
     * Port of the old Board.quick(): edge 0 = start, 1 = centre, 2 = end. Uses the rendered
     * bounds size when the UI can supply it, otherwise falls back to anchor-centre targets.
     */
    private fun quickAlignRaw(axis: Int, edge: Int) {
        val b = selectedBlock() ?: return
        if (!b.visible) return
        val hint = sizeProvider?.invoke()
        val size = when (axis) {
            0 -> hint?.first ?: 0f
            else -> hint?.second ?: 0f
        }
        val count = (if (axis == 0) subCols else subRows).toFloat()
        val anchor = if (axis == 0 && !b.square) b.align * 0.5f else 0.5f
        val target = (edge * 0.5f * (count - size) + size * anchor).roundToInt()
        setSubPosition(axis, target)
    }

    fun centerCurrent(): Boolean {
        val b = selectedBlock() ?: return false
        if (!b.visible) return false
        if (interactionSnapshot != null) {
            // Part of an active grab: the move transaction owns the undo entry.
            val before = snapshotJson()
            quickAlignRaw(0, 1)
            quickAlignRaw(1, 1)
            return dataDiffers(before, snapshotJson())
        }
        return mutate {
            quickAlignRaw(0, 1)
            quickAlignRaw(1, 1)
        }
    }

    // ---------------------------------------------------------------- numeric rows

    fun numericRange(row: ClockEditorRow): IntRange? = when (row) {
        ClockEditorRow.RING_WIDTH -> 3..35
        ClockEditorRow.YEAR_SIDE -> 2..min(gx, gy)
        ClockEditorRow.SIZE -> 3..80
        ClockEditorRow.WIDTH -> 1..gx
        ClockEditorRow.SPACING -> -10..40
        ClockEditorRow.OPACITY -> 0..100
        ClockEditorRow.LEADING -> 40..250
        ClockEditorRow.FINE_X, ClockEditorRow.FINE_Y -> -100..100
        ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
        ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM -> 0..450
        else -> null
    }

    fun numericStep(row: ClockEditorRow): Int = when (row) {
        ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
        ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM -> 10
        else -> 1
    }

    fun numericValue(row: ClockEditorRow): Int? {
        val b = selectedBlock()
        return when (row) {
            ClockEditorRow.RING_WIDTH -> b?.ringWidth
            ClockEditorRow.YEAR_SIDE -> b?.yearSide
            ClockEditorRow.SIZE -> b?.size
            ClockEditorRow.WIDTH -> b?.widthLimit
            ClockEditorRow.SPACING -> b?.spacing
            ClockEditorRow.OPACITY -> b?.opacity
            ClockEditorRow.LEADING -> b?.leading
            ClockEditorRow.FINE_X -> b?.fineX
            ClockEditorRow.FINE_Y -> b?.fineY
            ClockEditorRow.PAD_LEFT -> padding[0]
            ClockEditorRow.PAD_TOP -> padding[1]
            ClockEditorRow.PAD_RIGHT -> padding[2]
            ClockEditorRow.PAD_BOTTOM -> padding[3]
            else -> null
        }
    }

    private fun setNumericRaw(row: ClockEditorRow, value: Int) {
        val b = selectedBlock()
        when (row) {
            ClockEditorRow.RING_WIDTH -> if (b != null) b.ringWidth = value
            ClockEditorRow.YEAR_SIDE -> if (b != null) b.yearSide = value
            ClockEditorRow.SIZE -> if (b != null) b.size = value
            ClockEditorRow.WIDTH -> if (b != null) b.widthLimit = value
            ClockEditorRow.SPACING -> if (b != null) b.spacing = value
            ClockEditorRow.OPACITY -> if (b != null) b.opacity = value
            ClockEditorRow.LEADING -> if (b != null) b.leading = value
            ClockEditorRow.FINE_X -> if (b != null) b.fineX = value
            ClockEditorRow.FINE_Y -> if (b != null) b.fineY = value
            ClockEditorRow.PAD_LEFT -> padding[0] = value
            ClockEditorRow.PAD_TOP -> padding[1] = value
            ClockEditorRow.PAD_RIGHT -> padding[2] = value
            ClockEditorRow.PAD_BOTTOM -> padding[3] = value
            else -> return
        }
    }

    /** Left/right list adjustment: continuous edits on one row share one undo snapshot. */
    fun adjustNumeric(row: ClockEditorRow, delta: Int, repeatCount: Int = 0): Boolean {
        val range = numericRange(row) ?: return false
        val current = numericValue(row) ?: return false
        val step = numericStep(row) * clockEditorRepeatMultiplier(repeatCount)
        val next = (current + delta * step).coerceIn(range.first, range.last)
        if (next == current) return false
        beginAdjust("num:$row")
        setNumericRaw(row, next)
        return true
    }

    /** Dialog commit for a numeric row; records one undo snapshot. */
    fun applyNumeric(row: ClockEditorRow, value: Int): Boolean {
        val range = numericRange(row) ?: return false
        val current = numericValue(row) ?: return false
        val next = value.coerceIn(range.first, range.last)
        if (next == current) return false
        return mutate { setNumericRaw(row, next) }
    }

    // ---------------------------------------------------------------- choices / toggles

    fun isToggleRow(row: ClockEditorRow): Boolean = when (row) {
        ClockEditorRow.VISIBLE, ClockEditorRow.ACCENT, ClockEditorRow.MAGNETIC, ClockEditorRow.SPLIT -> true
        else -> false
    }

    fun choiceCount(row: ClockEditorRow): Int? = when (row) {
        ClockEditorRow.WEIGHT -> 5
        ClockEditorRow.ALIGN -> 3
        ClockEditorRow.DIRECTION -> 5
        ClockEditorRow.LANGUAGE -> 5
        ClockEditorRow.FAMILY -> 6
        ClockEditorRow.METRIC_KIND -> 3
        ClockEditorRow.METRIC_DISPLAY -> 3
        ClockEditorRow.YEAR_LAYOUT -> 2
        ClockEditorRow.ALIGN_QUICK_H, ClockEditorRow.ALIGN_QUICK_V -> 3
        else -> null
    }

    fun choiceValue(row: ClockEditorRow): Int? {
        val b = selectedBlock()
        return when (row) {
            ClockEditorRow.WEIGHT -> b?.weight
            ClockEditorRow.ALIGN -> b?.align
            ClockEditorRow.DIRECTION -> b?.direction
            ClockEditorRow.LANGUAGE -> b?.language
            ClockEditorRow.FAMILY -> b?.family
            ClockEditorRow.METRIC_KIND -> b?.metric?.minus(1)
            ClockEditorRow.METRIC_DISPLAY -> b?.metricDisplay
            ClockEditorRow.YEAR_LAYOUT -> b?.let { if (it.split) 0 else 1 }
            ClockEditorRow.ALIGN_QUICK_H -> alignH
            ClockEditorRow.ALIGN_QUICK_V -> alignV
            else -> null
        }
    }

    private fun applyChoiceRaw(row: ClockEditorRow, index: Int) {
        val b = selectedBlock() ?: return
        when (row) {
            ClockEditorRow.WEIGHT -> b.weight = index.coerceIn(0, 4)
            ClockEditorRow.ALIGN -> b.align = index.coerceIn(0, 2)
            ClockEditorRow.DIRECTION -> b.direction = index.coerceIn(0, 4)
            ClockEditorRow.LANGUAGE -> b.language = index.coerceIn(0, 4)
            ClockEditorRow.FAMILY -> b.family = index.coerceIn(0, 5)
            ClockEditorRow.METRIC_KIND -> b.metric = index.coerceIn(0, 2) + 1
            ClockEditorRow.METRIC_DISPLAY -> b.metricDisplay = index.coerceIn(0, 2)
            ClockEditorRow.YEAR_LAYOUT -> {
                b.split = index == 0
                if (!b.split && b.direction == 1) b.direction = 0
            }
            else -> Unit
        }
    }

    /** Dialog/OK commit for a choice row. */
    fun applyChoice(row: ClockEditorRow, index: Int): Boolean {
        val count = choiceCount(row) ?: return false
        val idx = index.coerceIn(0, count - 1)
        if (row == ClockEditorRow.ALIGN_QUICK_H || row == ClockEditorRow.ALIGN_QUICK_V) {
            val b = selectedBlock() ?: return false
            if (!b.visible) return false
            val axis = if (row == ClockEditorRow.ALIGN_QUICK_H) 0 else 1
            return mutate {
                if (axis == 0) alignH = idx else alignV = idx
                quickAlignRaw(axis, idx)
            }
        }
        return mutate { applyChoiceRaw(row, idx) }
    }

    /** Left/right cycling for a choice row, coalesced per row like numeric adjustments. */
    fun adjustChoice(row: ClockEditorRow, delta: Int): Boolean {
        val count = choiceCount(row) ?: return false
        val current = choiceValue(row) ?: return false
        val next = ((current + delta) % count + count) % count
        if (next == current) return false
        if (row == ClockEditorRow.ALIGN_QUICK_H || row == ClockEditorRow.ALIGN_QUICK_V) {
            val b = selectedBlock() ?: return false
            if (!b.visible) return false
            beginAdjust("choice:$row")
            if (row == ClockEditorRow.ALIGN_QUICK_H) {
                alignH = next
                quickAlignRaw(0, next)
            } else {
                alignV = next
                quickAlignRaw(1, next)
            }
            return true
        }
        beginAdjust("choice:$row")
        applyChoiceRaw(row, next)
        return true
    }

    fun toggleRow(row: ClockEditorRow): Boolean {
        when (row) {
            ClockEditorRow.VISIBLE -> {
                val b = selectedBlock() ?: return false
                return setElementVisible(selected, !b.visible)
            }
            ClockEditorRow.ACCENT -> {
                val b = selectedBlock() ?: return false
                return mutate { b.accent = !b.accent }
            }
            ClockEditorRow.MAGNETIC -> return mutate { magnetic = !magnetic }
            ClockEditorRow.SPLIT -> {
                val b = selectedBlock() ?: return false
                return mutate { b.split = !b.split }
            }
            else -> return false
        }
    }

    // ---------------------------------------------------------------- pattern / colour

    /** Returns false when the pattern is invalid (old value is kept); true when accepted. */
    fun setPattern(text: String): Boolean {
        val b = selectedBlock() ?: return false
        if (!ClockEditorPatterns.isValid(text, b.literal)) return false
        mutate { b.pattern = text }
        return true
    }

    /** Custom RGB/Hex colour. 0 follows the theme; picking a colour switches accent off. */
    fun setBlockColor(color: Int): Boolean {
        val b = selectedBlock() ?: return false
        return mutate {
            b.color = color
            b.accent = false
        }
    }

    // ---------------------------------------------------------------- block list actions

    fun addBlock(
        kind: Int,
        literalLabel: String = "Plain text",
        metricLabels: List<String> = DEFAULT_METRIC_LABELS
    ): Boolean {
        if (blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) return false
        val cx = gx / 2
        val cy = gy / 2
        val state: ClockBlockState = when (kind) {
            0 -> ClockBlockState("HH:mm", cx, cy, 14, widthLimit = gx)
            1 -> ClockBlockState("ss", cx, cy, 14, widthLimit = gx)
            2 -> ClockBlockState("MM.dd", cx, cy, 14, widthLimit = gx)
            3 -> ClockBlockState("EEEE", cx, cy, 14, widthLimit = gx)
            4 -> ClockBlockState(
                "yyyy", cx, cy, defaultSide * 5, split = true, widthLimit = gx, yearSide = defaultSide
            )
            5 -> ClockBlockState("yyyy.MM.dd", cx, cy, 14, widthLimit = gx)
            6 -> ClockBlockState(literalLabel, cx, cy, 14, widthLimit = gx, literal = true)
            in 7..9 -> {
                val metric = kind - 6
                ClockBlockState(
                    metricLabels.getOrElse(metric - 1) { "" }, cx, cy, 15,
                    widthLimit = gx, metric = metric
                )
            }
            10 -> ClockBlockState("a", cx, cy, 14, widthLimit = gx)
            else -> return false
        }
        placeNewBlock(state)
        val ok = mutate {
            blocks.add(state)
            selected = blocks.lastIndex
        }
        return ok
    }

    fun duplicateSelected(): Boolean {
        val b = selectedBlock() ?: return false
        if (blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) return false
        val copy = b.copyState()
        setBlockSubPosition(copy, 0, blockSubX() + 1)
        setBlockSubPosition(copy, 1, blockSubY() + 1)
        return mutate {
            blocks.add(selected + 1, copy)
            selected += 1
        }
    }

    fun deleteSelected(): Boolean {
        if (selectedBlock() == null) return false
        return mutate {
            blocks.removeAt(selected)
            selected = if (blocks.isEmpty()) 0 else selected.coerceAtMost(blocks.lastIndex)
            // Deleting the last visible block must not leave only hidden blocks on a blank
            // canvas: promote the first remaining hidden block (Undo still restores the delete).
            if (blocks.isNotEmpty() && blocks.none { it.visible }) {
                blocks[0].visible = true
                selected = 0
            }
        }
    }

    fun moveSelected(delta: Int): Boolean {
        if (selected !in blocks.indices) return false
        val target = selected + delta
        if (target !in blocks.indices) return false
        return mutate {
            val moved = blocks.removeAt(selected)
            blocks.add(target, moved)
            selected = target
        }
    }

    // ---------------------------------------------------------------- element visibility / add list

    /** Number of blocks currently drawn (hidden blocks keep their saved position and style). */
    fun visibleElementCount(): Int = blocks.count { it.visible }

    fun hiddenElementCount(): Int = blocks.count { !it.visible }

    /** Shows or hides one existing element. Refuses to hide the last visible element. */
    fun setElementVisible(index: Int, visible: Boolean): Boolean {
        val block = blocks.getOrNull(index) ?: return false
        if (block.visible == visible) return false
        if (!visible && visibleElementCount() <= 1) return false
        return mutate { block.visible = visible }
    }

    /** Hides the selected element (never deletes it); false when it is the last visible one. */
    fun hideSelectedElement(): Boolean {
        if (selected !in blocks.indices) return false
        return setElementVisible(selected, false)
    }

    /**
     * Restores one hidden element with its saved position, style and metrics. Selecting it makes
     * the live preview/list follow the restored block straight away.
     */
    fun restoreElement(index: Int): Boolean {
        if (index !in blocks.indices) return false
        if (blocks[index].visible) {
            selected = index
            ensureListRow()
            return false
        }
        val changed = setElementVisible(index, true)
        selected = index
        ensureListRow()
        return changed
    }

    /** Adds a standard element preset at a canvas-relative, non-overlapping default position. */
    fun addElement(
        kind: ClockElementKind,
        literalLabel: String = "Plain text",
        metricLabels: List<String> = DEFAULT_METRIC_LABELS
    ): Boolean = addBlock(kind.addKind, literalLabel, metricLabels)

    /**
     * The Add element list: hidden existing blocks first (restore with saved state), then every
     * standard element that is not on the canvas yet (add with a sensible default).
     */
    fun elementOptions(): List<ClockElementOption> {
        val out = ArrayList<ClockElementOption>(blocks.size + ClockElementKind.entries.size)
        for (i in blocks.indices) {
            if (!blocks[i].visible) {
                out.add(ClockElementOption(hiddenBlock = i, kind = ClockElementKind.forBlock(blocks[i])))
            }
        }
        val present = HashSet<ClockElementKind>()
        for (block in blocks) ClockElementKind.forBlock(block)?.let { present.add(it) }
        for (kind in ClockElementKind.entries) {
            if (kind !in present) out.add(ClockElementOption(kind = kind))
        }
        return out
    }

    /** Chooses the anchor for a fresh block using rendered bounds when the UI can provide them. */
    private fun placeNewBlock(state: ClockBlockState) {
        val occupied = ArrayList<FloatArray>(blocks.size)
        for (i in blocks.indices) {
            if (!blocks[i].visible) continue
            occupied.add(
                boundsProvider?.invoke(i)
                    ?: ClockElementLayout.boxOf(blocks[i], subCols, subRows)
            )
        }
        val size = ClockElementLayout.estimatedSize(state, subCols, subRows)
        val (subX, subY) = ClockElementLayout.place(subCols, subRows, size[0], size[1], occupied)
        val (x, fineX) = ClockElementLayout.positionFromSub(subX)
        val (y, fineY) = ClockElementLayout.positionFromSub(subY)
        state.x = x.coerceIn(0, gx)
        state.fineX = fineX
        state.y = y.coerceIn(0, gy)
        state.fineY = fineY
    }

    /**
     * Restores the element set that a fresh clock of this size starts with: the default
     * `HH:mm` block becomes the only visible element, hidden elements and their styles stay
     * untouched and can be brought back from Add element. Undo restores the previous set.
     * Unlike [resetToDefault] this never clears custom blocks or padding.
     */
    fun restoreDefaultElements(): Boolean {
        val k = (gx / 8).coerceAtLeast(1)
        val fallback = ClockBlockState(
            "HH:mm", gx / 2, gy / 2, 24 * k, weight = 0, widthLimit = 7 * k
        )
        return mutate {
            var target = blocks.indexOfFirst { ClockElementKind.forBlock(it) == ClockElementKind.TIME }
            if (target < 0) {
                placeNewBlock(fallback)
                blocks.add(fallback)
                target = blocks.lastIndex
            }
            for (i in blocks.indices) blocks[i].visible = i == target
            selected = target
        }
    }

    // ---------------------------------------------------------------- presets

    /** Same first-run default as Clock.reset(). */
    fun resetToDefault(): Boolean = mutate {
        blocks.clear()
        padding.fill(0)
        val k = (gx / 8).coerceAtLeast(1)
        blocks.add(ClockBlockState("HH:mm", gx / 2, gy / 2, 24 * k, weight = 0, widthLimit = 7 * k))
        selected = 0
    }

    /** Same three-block single-row preset as Clock.horizontal(). */
    fun applyHorizontalPreset(): Boolean = mutate {
        blocks.clear()
        padding.fill(0)
        val k = (gx / 8).coerceAtLeast(1)
        // Span-relative x positions: 2/8, 5/8 and 7/8 of the width. For the classic 8/16/32-unit
        // spans these equal the legacy 2k / 5k / 7k; a narrow 1x1 span stays inside the canvas.
        val x2 = (gx * 2 / 8).coerceIn(0, gx)
        val x5 = (gx * 5 / 8).coerceIn(0, gx)
        val x7 = (gx * 7 / 8).coerceIn(0, gx)
        blocks.add(ClockBlockState("HH:mm", x2, gy / 2, 14 * k, weight = 0, widthLimit = 4 * k))
        blocks.add(
            ClockBlockState(
                "yyyy", x5, gy / 2, 7 * k, weight = 1,
                widthLimit = 2 * k, yearSide = defaultSide
            )
        )
        blocks.add(ClockBlockState("MM.dd", x7, gy / 2, 6 * k, widthLimit = 2 * k))
        selected = 0
    }

    // ---------------------------------------------------------------- precision geometry panel

    fun geometryFields(): List<ClockEditorGeometry> {
        val b = selectedBlock() ?: return emptyList()
        val out = ArrayList<ClockEditorGeometry>(9)
        out.add(ClockEditorGeometry.SUB_X)
        out.add(ClockEditorGeometry.SUB_Y)
        out.add(ClockEditorGeometry.FINE_X)
        out.add(ClockEditorGeometry.FINE_Y)
        out.add(ClockEditorGeometry.SIZE)
        out.add(ClockEditorGeometry.WIDTH)
        if (b.yearSide > 0) out.add(ClockEditorGeometry.YEAR_SIDE)
        out.add(ClockEditorGeometry.OPACITY)
        out.add(ClockEditorGeometry.LEADING)
        return out
    }

    fun geometryRange(field: ClockEditorGeometry): IntRange = when (field) {
        ClockEditorGeometry.SUB_X -> 0..subCols
        ClockEditorGeometry.SUB_Y -> 0..subRows
        ClockEditorGeometry.FINE_X, ClockEditorGeometry.FINE_Y -> -100..100
        ClockEditorGeometry.SIZE -> 3..80
        ClockEditorGeometry.WIDTH -> 1..gx
        ClockEditorGeometry.YEAR_SIDE -> 2..min(gx, gy)
        ClockEditorGeometry.OPACITY -> 0..100
        ClockEditorGeometry.LEADING -> 40..250
    }

    fun geometryValue(field: ClockEditorGeometry): Int {
        val b = selectedBlock() ?: return 0
        return when (field) {
            ClockEditorGeometry.SUB_X -> blockSubX()
            ClockEditorGeometry.SUB_Y -> blockSubY()
            ClockEditorGeometry.FINE_X -> b.fineX
            ClockEditorGeometry.FINE_Y -> b.fineY
            ClockEditorGeometry.SIZE -> b.size
            ClockEditorGeometry.WIDTH -> b.widthLimit
            ClockEditorGeometry.YEAR_SIDE -> b.yearSide
            ClockEditorGeometry.OPACITY -> b.opacity
            ClockEditorGeometry.LEADING -> b.leading
        }
    }

    /** Raw live edit for the geometry panel (history is committed once when the panel closes). */
    fun setGeometry(field: ClockEditorGeometry, value: Int): Boolean {
        if (selectedBlock() == null) return false
        val range = geometryRange(field)
        val v = value.coerceIn(range.first, range.last)
        when (field) {
            ClockEditorGeometry.SUB_X -> setSubPosition(0, v)
            ClockEditorGeometry.SUB_Y -> setSubPosition(1, v)
            ClockEditorGeometry.FINE_X -> selectedBlock()?.fineX = v
            ClockEditorGeometry.FINE_Y -> selectedBlock()?.fineY = v
            ClockEditorGeometry.SIZE -> selectedBlock()?.size = v
            ClockEditorGeometry.WIDTH -> selectedBlock()?.widthLimit = v
            ClockEditorGeometry.YEAR_SIDE -> selectedBlock()?.yearSide = v
            ClockEditorGeometry.OPACITY -> selectedBlock()?.opacity = v
            ClockEditorGeometry.LEADING -> selectedBlock()?.leading = v
        }
        return true
    }

    fun adjustGeometry(field: ClockEditorGeometry, delta: Int, repeatCount: Int = 0): Boolean {
        val range = geometryRange(field)
        val current = geometryValue(field)
        val step = clockEditorRepeatMultiplier(repeatCount)
        val next = (current + delta * step).coerceIn(range.first, range.last)
        if (next == current) return false
        return setGeometry(field, next)
    }

    companion object {
        val DEFAULT_METRIC_LABELS: List<String> = listOf("Brightness", "Volume", "Battery")
    }
}

/**
 * Pure-JVM colour rules for the Clock Editor's focus surfaces.
 *
 * Every focus fill/border/text colour is derived from [DialogFocus] so the dark-mode audit
 * (opaque fill contrast >= 2.0, 2 dp accent border, text >= 4.5) is unit-testable without
 * inflating a Dialog or Activity. UI code must use these helpers instead of hard-coded
 * translucent black/grey values.
 */
internal object ClockEditorThemeRules {
    fun palette(surface: Int, accent: Int, ink: Int, dark: Boolean = DialogFocus.isDarkSurface(surface)): DialogFocusPalette =
        DialogFocus.palette(surface, accent, ink, dark)

    fun text(color: Int, background: Int): Int =
        DialogFocus.ensureContrast(color, background, DialogFocus.MIN_TEXT_CONTRAST)

    fun valueText(surface: Int, accent: Int): Int = text(accent, surface)

    fun secondaryText(surface: Int, ink: Int): Int =
        text(DialogFocus.blend(ink, surface, 0.35f), surface)

    fun badgeBackground(surface: Int, accent: Int, fraction: Float): Int =
        DialogFocus.blend(surface, accent, fraction)

    fun secondaryButtonBackground(surface: Int, ink: Int): Int =
        DialogFocus.blend(surface, ink, 0.10f)

    fun hudBackground(surface: Int, ink: Int, dark: Boolean): Int =
        DialogFocus.blend(surface, ink, if (dark) 0.16f else 0.08f)
}
