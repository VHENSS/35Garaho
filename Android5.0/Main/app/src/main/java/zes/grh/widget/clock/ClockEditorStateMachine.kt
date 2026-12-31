package zes.grh.widget.clock

/**
 * Three-state keypad state machine for the Clock Editor:
 *
 *  LIST          – single-column parameter list. Up on the first row enters the canvas.
 *  CANVAS_SELECT – D-pad / * / # pick a block, OK grabs it, double-OK opens precision geometry,
 *                  long-OK or right softkey opens the block menu, Back returns to the list.
 *  CANVAS_MOVE   – D-pad nudges by 8x8 sub-cell (or fine) steps, OK commits, Back cancels and
 *                  restores the pre-move position while pushing the cancelled move onto undo.
 *
 * Shared keys in every state: left-top switches step granularity, left-bottom expands/collapses
 * the canvas, right-top opens the block menu, right-bottom saves, 5 centres the current block.
 * All dialogs are requested through [onEffect]; the Android layer only renders and collects input.
 */
internal class ClockEditorStateMachine(val model: ClockEditorModel) {
    var onEffect: ((ClockEditorEffect) -> Unit)? = null
    var onToast: ((ClockEditorToast) -> Unit)? = null

    /** Row for the last OPEN_CHOICE / OPEN_NUMBER request (consumed by the UI dialog). */
    var pendingRow: ClockEditorRow? = null

    private fun toast(value: ClockEditorToast) {
        onToast?.invoke(value)
    }

    private fun emit(effect: ClockEditorEffect, row: ClockEditorRow? = null) {
        pendingRow = row
        onEffect?.invoke(effect)
    }

    fun dispatch(key: ClockEditorKey, repeatCount: Int = 0): Boolean {
        val handled = handle(key, repeatCount)
        if (handled) model.ensureListRow()
        return handled
    }

    private fun handle(key: ClockEditorKey, repeat: Int): Boolean {
        when (key) {
            ClockEditorKey.SOFT_LEFT_TOP -> {
                model.toggleStep()
                return true
            }
            ClockEditorKey.SOFT_LEFT_BOTTOM -> {
                model.toggleExpanded()
                return true
            }
            ClockEditorKey.SOFT_RIGHT_TOP, ClockEditorKey.LONG_OK -> {
                openMenu()
                return true
            }
            ClockEditorKey.SOFT_RIGHT_BOTTOM -> {
                save()
                return true
            }
            ClockEditorKey.DOUBLE_OK -> {
                emit(ClockEditorEffect.OPEN_GEOMETRY)
                return true
            }
            else -> Unit
        }
        return when (model.mode) {
            ClockEditorMode.LIST -> handleList(key, repeat)
            ClockEditorMode.CANVAS_SELECT -> handleSelect(key)
            ClockEditorMode.CANVAS_MOVE -> handleMove(key)
        }
    }

    // ---------------------------------------------------------------- LIST mode

    private fun handleList(key: ClockEditorKey, repeat: Int): Boolean {
        when (key) {
            ClockEditorKey.UP -> {
                if (model.listRow <= 0) model.enterCanvasSelect()
                else {
                    model.listRow -= 1
                    model.endAdjust()
                }
                return true
            }
            ClockEditorKey.DOWN -> {
                model.listRow = (model.listRow + 1).coerceAtMost(model.rows().lastIndex)
                model.endAdjust()
                return true
            }
            ClockEditorKey.LEFT -> {
                adjustCurrentRow(-1, repeat)
                return true
            }
            ClockEditorKey.RIGHT -> {
                adjustCurrentRow(1, repeat)
                return true
            }
            ClockEditorKey.OK -> {
                activateListRow()
                return true
            }
            ClockEditorKey.BACK -> {
                emit(ClockEditorEffect.CANCEL)
                return true
            }
            ClockEditorKey.PREV_BLOCK -> {
                model.selectRelative(-1)
                return true
            }
            ClockEditorKey.NEXT_BLOCK -> {
                model.selectRelative(1)
                return true
            }
            ClockEditorKey.CENTER -> {
                centerCurrent()
                return true
            }
            else -> return false
        }
    }

    private fun adjustCurrentRow(delta: Int, repeat: Int) {
        val row = model.currentRow() ?: return
        when (row) {
            ClockEditorRow.BLOCK_PICKER -> {
                if (model.blocks.size > 1) model.selectRelative(delta)
            }
            ClockEditorRow.ALIGN_QUICK_H, ClockEditorRow.ALIGN_QUICK_V -> {
                val b = model.selectedBlock() ?: return
                if (!b.visible) {
                    toast(ClockEditorToast.HIDDEN_BLOCK)
                    return
                }
                model.adjustChoice(row, delta)
            }
            ClockEditorRow.METRIC_KIND, ClockEditorRow.METRIC_DISPLAY,
            ClockEditorRow.YEAR_LAYOUT, ClockEditorRow.DIRECTION, ClockEditorRow.LANGUAGE,
            ClockEditorRow.FAMILY, ClockEditorRow.WEIGHT, ClockEditorRow.ALIGN ->
                model.adjustChoice(row, delta)
            ClockEditorRow.VISIBLE, ClockEditorRow.ACCENT,
            ClockEditorRow.MAGNETIC, ClockEditorRow.SPLIT -> {
                if (repeat == 0) {
                    if (row == ClockEditorRow.VISIBLE) toggleVisibility()
                    else model.toggleRow(row)
                }
            }
            ClockEditorRow.RING_WIDTH, ClockEditorRow.YEAR_SIDE, ClockEditorRow.SIZE,
            ClockEditorRow.WIDTH, ClockEditorRow.SPACING, ClockEditorRow.OPACITY,
            ClockEditorRow.LEADING, ClockEditorRow.FINE_X, ClockEditorRow.FINE_Y,
            ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
            ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM ->
                model.adjustNumeric(row, delta, repeat)
            else -> Unit
        }
    }

    private fun activateListRow() {
        val row = model.currentRow() ?: return
        when (row) {
            ClockEditorRow.BLOCK_PICKER -> {
                if (model.blocks.isEmpty()) toast(ClockEditorToast.NO_BLOCK)
                else emit(ClockEditorEffect.OPEN_BLOCK_PICKER)
            }
            ClockEditorRow.MOVE_ELEMENT -> model.enterCanvasSelect()
            ClockEditorRow.UNDO -> performUndo()
            ClockEditorRow.REDO -> performRedo()
            ClockEditorRow.VISIBLE -> toggleVisibility()
            ClockEditorRow.ACCENT, ClockEditorRow.MAGNETIC, ClockEditorRow.SPLIT -> model.toggleRow(row)
            ClockEditorRow.COLOR -> {
                if (model.selectedBlock() != null) emit(ClockEditorEffect.OPEN_COLOR)
            }
            ClockEditorRow.ALIGN_QUICK_H, ClockEditorRow.ALIGN_QUICK_V,
            ClockEditorRow.METRIC_KIND, ClockEditorRow.METRIC_DISPLAY,
            ClockEditorRow.YEAR_LAYOUT, ClockEditorRow.DIRECTION, ClockEditorRow.LANGUAGE,
            ClockEditorRow.FAMILY, ClockEditorRow.WEIGHT, ClockEditorRow.ALIGN ->
                emit(ClockEditorEffect.OPEN_CHOICE, row)
            ClockEditorRow.PATTERN -> {
                if (model.selectedBlock()?.metric == 0) emit(ClockEditorEffect.OPEN_PATTERN)
            }
            ClockEditorRow.ADD -> emit(ClockEditorEffect.OPEN_ADD_MENU)
            ClockEditorRow.ADD_ELEMENT -> emit(ClockEditorEffect.OPEN_ELEMENT_PICKER)
            ClockEditorRow.RESTORE_DEFAULT_ELEMENTS -> emit(ClockEditorEffect.OPEN_CONFIRM_RESTORE_ELEMENTS)
            ClockEditorRow.DUPLICATE -> duplicateSelected()
            ClockEditorRow.DELETE -> deleteSelected()
            ClockEditorRow.MOVE_UP -> moveSelected(-1)
            ClockEditorRow.MOVE_DOWN -> moveSelected(1)
            ClockEditorRow.HORIZONTAL -> emit(ClockEditorEffect.OPEN_CONFIRM_HORIZONTAL)
            ClockEditorRow.RESET -> emit(ClockEditorEffect.OPEN_CONFIRM_RESET)
            ClockEditorRow.RING_WIDTH, ClockEditorRow.YEAR_SIDE, ClockEditorRow.SIZE,
            ClockEditorRow.WIDTH, ClockEditorRow.SPACING, ClockEditorRow.OPACITY,
            ClockEditorRow.LEADING, ClockEditorRow.FINE_X, ClockEditorRow.FINE_Y,
            ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
            ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM ->
                emit(ClockEditorEffect.OPEN_NUMBER, row)
            ClockEditorRow.SAVE -> save()
            ClockEditorRow.CANCEL -> emit(ClockEditorEffect.CANCEL)
        }
    }

    // ---------------------------------------------------------------- CANVAS_SELECT mode

    private fun handleSelect(key: ClockEditorKey): Boolean = when (key) {
        ClockEditorKey.UP, ClockEditorKey.LEFT -> {
            model.selectRelative(-1)
            true
        }
        ClockEditorKey.DOWN, ClockEditorKey.RIGHT -> {
            model.selectRelative(1)
            true
        }
        ClockEditorKey.OK -> {
            val b = model.selectedBlock()
            when {
                b == null -> toast(ClockEditorToast.NO_BLOCK)
                !b.visible -> toast(ClockEditorToast.HIDDEN_BLOCK)
                else -> model.grab()
            }
            true
        }
        ClockEditorKey.BACK -> {
            model.enterList(1)
            true
        }
        ClockEditorKey.PREV_BLOCK -> {
            model.selectRelative(-1)
            true
        }
        ClockEditorKey.NEXT_BLOCK -> {
            model.selectRelative(1)
            true
        }
        ClockEditorKey.CENTER -> {
            centerCurrent()
            true
        }
        else -> false
    }

    // ---------------------------------------------------------------- CANVAS_MOVE mode

    private fun handleMove(key: ClockEditorKey): Boolean {
        val step = model.stepHundredths()
        return when (key) {
            ClockEditorKey.LEFT -> {
                model.moveCurrentByHundredths(-step, 0)
                true
            }
            ClockEditorKey.RIGHT -> {
                model.moveCurrentByHundredths(step, 0)
                true
            }
            ClockEditorKey.UP -> {
                model.moveCurrentByHundredths(0, -step)
                true
            }
            ClockEditorKey.DOWN -> {
                model.moveCurrentByHundredths(0, step)
                true
            }
            ClockEditorKey.OK -> {
                commitMove(true)
                true
            }
            ClockEditorKey.BACK -> {
                cancelMove()
                true
            }
            ClockEditorKey.PREV_BLOCK -> {
                commitMove(false)
                model.selectRelative(-1)
                true
            }
            ClockEditorKey.NEXT_BLOCK -> {
                commitMove(false)
                model.selectRelative(1)
                true
            }
            ClockEditorKey.CENTER -> {
                centerCurrent()
                true
            }
            else -> false
        }
    }

    private fun commitMove(notify: Boolean) {
        val changed = model.commitMove()
        model.enterCanvasSelect()
        if (notify && changed) toast(ClockEditorToast.MOVE_COMMITTED)
    }

    private fun cancelMove() {
        val changed = model.cancelMove()
        model.enterCanvasSelect()
        if (changed) toast(ClockEditorToast.MOVE_CANCELED)
    }

    private fun openMenu() {
        if (model.mode == ClockEditorMode.CANVAS_MOVE) commitMove(false)
        emit(ClockEditorEffect.OPEN_BLOCK_MENU)
    }

    private fun save() {
        if (model.mode == ClockEditorMode.CANVAS_MOVE) commitMove(false)
        emit(ClockEditorEffect.SAVE)
    }

    // ---------------------------------------------------------------- commands shared with dialogs

    fun performUndo(): Boolean {
        val ok = model.undo()
        model.ensureListRow()
        toast(if (ok) ClockEditorToast.UNDONE else ClockEditorToast.UNDO_EMPTY)
        return ok
    }

    fun performRedo(): Boolean {
        val ok = model.redo()
        model.ensureListRow()
        toast(if (ok) ClockEditorToast.REDONE else ClockEditorToast.REDO_EMPTY)
        return ok
    }

    fun centerCurrent(): Boolean {
        val b = model.selectedBlock()
        if (b == null) {
            toast(ClockEditorToast.NO_BLOCK)
            return false
        }
        if (!b.visible) {
            toast(ClockEditorToast.HIDDEN_BLOCK)
            return false
        }
        model.centerCurrent()
        toast(ClockEditorToast.CENTERED)
        return true
    }

    fun duplicateSelected(): Boolean {
        if (model.blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) {
            toast(ClockEditorToast.LIMIT_REACHED)
            return false
        }
        val ok = model.duplicateSelected()
        if (ok) {
            model.ensureListRow()
            toast(ClockEditorToast.DUPLICATED)
        }
        return ok
    }

    fun deleteSelected(): Boolean {
        val ok = model.deleteSelected()
        if (ok) {
            model.listRow = 0
            model.ensureListRow()
            toast(ClockEditorToast.DELETED)
        }
        return ok
    }

    fun moveSelected(delta: Int): Boolean {
        val ok = model.moveSelected(delta)
        model.ensureListRow()
        if (!ok) toast(if (delta < 0) ClockEditorToast.FIRST_BLOCK else ClockEditorToast.LAST_BLOCK)
        return ok
    }

    fun applyChoice(row: ClockEditorRow, index: Int): Boolean {
        if (row == ClockEditorRow.ALIGN_QUICK_H || row == ClockEditorRow.ALIGN_QUICK_V) {
            val b = model.selectedBlock()
            if (b != null && !b.visible) {
                toast(ClockEditorToast.HIDDEN_BLOCK)
                return false
            }
        }
        val changed = model.applyChoice(row, index)
        model.ensureListRow()
        return changed
    }

    fun applyNumber(row: ClockEditorRow, value: Int): Boolean {
        val changed = model.applyNumeric(row, value)
        model.ensureListRow()
        return changed
    }

    fun toggleRow(row: ClockEditorRow): Boolean {
        if (row == ClockEditorRow.VISIBLE) return toggleVisibility()
        val changed = model.toggleRow(row)
        model.ensureListRow()
        return changed
    }

    /**
     * Hides/shows the selected element while keeping its saved position and style. Hiding the
     * last visible element is refused with a clear prompt so the canvas can never go blank.
     */
    fun toggleVisibility(): Boolean {
        val block = model.selectedBlock()
        if (block == null) {
            toast(ClockEditorToast.NO_BLOCK)
            return false
        }
        val wasVisible = block.visible
        if (wasVisible && model.visibleElementCount() <= 1) {
            toast(ClockEditorToast.LAST_VISIBLE)
            return false
        }
        val changed = model.toggleRow(ClockEditorRow.VISIBLE)
        model.ensureListRow()
        if (changed) {
            toast(if (wasVisible) ClockEditorToast.ELEMENT_HIDDEN else ClockEditorToast.ELEMENT_RESTORED)
        }
        return changed
    }

    /** Restores one hidden element from the Add element list, keeping its saved state. */
    fun restoreElement(index: Int): Boolean {
        val changed = model.restoreElement(index)
        model.ensureListRow()
        if (changed) toast(ClockEditorToast.ELEMENT_RESTORED)
        return changed
    }

    /** Adds a standard element preset from the Add element list, enforcing the 64-block cap. */
    fun addElement(
        kind: ClockElementKind,
        literalLabel: String,
        metricLabels: List<String>
    ): Boolean {
        if (model.blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) {
            toast(ClockEditorToast.LIMIT_REACHED)
            return false
        }
        val ok = model.addElement(kind, literalLabel, metricLabels)
        if (ok) {
            model.listRow = 0
            model.ensureListRow()
            toast(ClockEditorToast.ELEMENT_ADDED)
        }
        return ok
    }

    /** Restores the default visible element set without deleting custom or hidden blocks. */
    fun confirmRestoreDefaultElements(): Boolean {
        val ok = model.restoreDefaultElements()
        if (ok) model.listRow = 0
        model.ensureListRow()
        toast(if (ok) ClockEditorToast.DEFAULTS_RESTORED else ClockEditorToast.DEFAULTS_UNCHANGED)
        return ok
    }

    fun applyColor(color: Int): Boolean {
        val changed = model.setBlockColor(color)
        return changed
    }

    fun applyPattern(text: String): Boolean {
        if (model.setPattern(text)) {
            model.ensureListRow()
            return true
        }
        toast(ClockEditorToast.PATTERN_INVALID)
        return false
    }

    fun applyAddBlock(
        kind: Int,
        literalLabel: String,
        metricLabels: List<String>
    ): Boolean {
        if (model.blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) {
            toast(ClockEditorToast.LIMIT_REACHED)
            return false
        }
        val ok = model.addBlock(kind, literalLabel, metricLabels)
        if (ok) {
            model.listRow = 0
            model.ensureListRow()
        }
        return ok
    }

    fun selectBlock(index: Int): Boolean {
        val ok = model.selectBlock(index)
        if (ok) model.ensureListRow()
        return ok
    }

    fun returnToList() {
        model.enterList(1)
        model.ensureListRow()
    }

    fun confirmReset(): Boolean {
        val ok = model.resetToDefault()
        if (ok) model.listRow = 0
        model.ensureListRow()
        if (ok) toast(ClockEditorToast.RESET_DONE)
        return ok
    }

    fun confirmHorizontal(): Boolean {
        val ok = model.applyHorizontalPreset()
        if (ok) model.listRow = 0
        model.ensureListRow()
        if (ok) toast(ClockEditorToast.HORIZONTAL_DONE)
        return ok
    }
}
