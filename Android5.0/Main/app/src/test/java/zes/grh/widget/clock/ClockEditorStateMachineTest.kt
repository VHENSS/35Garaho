package zes.grh.widget.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full-path coverage of the three-state keypad state machine:
 * LIST -> CANVAS_SELECT -> CANVAS_MOVE -> commit / cancel, shared softkeys, double/long OK,
 * * / # block switching, 5 centring, list editing and dialog effects.
 */
class ClockEditorStateMachineTest {
    private class Harness(blocks: List<ClockBlockState>? = null) {
        val model = ClockEditorModel(2, 2)
        val state = ClockEditorStateMachine(model)
        val effects = ArrayList<ClockEditorEffect>()
        val toasts = ArrayList<ClockEditorToast>()

        init {
            model.initialize(
                blocks ?: listOf(ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8)),
                IntArray(4),
                true
            )
            state.onEffect = { effects.add(it) }
            state.onToast = { toasts.add(it) }
        }

        fun clear() {
            effects.clear()
            toasts.clear()
        }

        fun selectRow(row: ClockEditorRow) {
            model.enterList(0)
            val idx = model.rows().indexOf(row)
            assertTrue("row $row must exist", idx >= 0)
            repeat(idx) { state.dispatch(ClockEditorKey.DOWN) }
            assertEquals(idx, model.listRow)
        }

        fun enterCanvasSelect() {
            model.enterList(0)
            assertTrue(state.dispatch(ClockEditorKey.UP))
            assertEquals(ClockEditorMode.CANVAS_SELECT, model.mode)
        }

        fun grabViaKeys() {
            enterCanvasSelect()
            assertTrue(state.dispatch(ClockEditorKey.OK))
            assertEquals(ClockEditorMode.CANVAS_MOVE, model.mode)
        }
    }

    private val metricLabels = listOf("Brightness", "Volume", "Battery")

    // ---------------------------------------------------------------- LIST <-> canvas transitions

    @Test
    fun upFromTopRowEntersCanvasAndBackReturnsToMoveRow() {
        val h = Harness()
        assertEquals(ClockEditorMode.LIST, h.model.mode)
        assertTrue(h.state.dispatch(ClockEditorKey.UP))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)

        assertTrue(h.state.dispatch(ClockEditorKey.BACK))
        assertEquals(ClockEditorMode.LIST, h.model.mode)
        assertEquals(1, h.model.listRow)

        assertTrue(h.state.dispatch(ClockEditorKey.UP))
        assertEquals(0, h.model.listRow)
        assertEquals(ClockEditorMode.LIST, h.model.mode)
        assertTrue(h.state.dispatch(ClockEditorKey.UP))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
    }

    @Test
    fun listDownClampsAtBottomAndUpStopsAtTopBeforeCanvas() {
        val h = Harness()
        repeat(120) { h.state.dispatch(ClockEditorKey.DOWN) }
        assertEquals(h.model.rows().lastIndex, h.model.listRow)
        h.state.dispatch(ClockEditorKey.DOWN)
        assertEquals(h.model.rows().lastIndex, h.model.listRow)
        assertEquals(ClockEditorMode.LIST, h.model.mode)

        h.model.enterList(0)
        h.state.dispatch(ClockEditorKey.UP)
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
    }

    @Test
    fun emptyEditorStillEntersCanvasButGrabReportsNoBlock() {
        val h = Harness(blocks = emptyList())
        assertTrue(h.state.dispatch(ClockEditorKey.UP))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertTrue(h.toasts.contains(ClockEditorToast.NO_BLOCK))
        assertTrue(h.state.dispatch(ClockEditorKey.BACK))
        assertEquals(ClockEditorMode.LIST, h.model.mode)
    }

    // ---------------------------------------------------------------- grab / commit / cancel

    @Test
    fun shortOkGrabsThenShortOkCommitsMoveWithOneUndoEntry() {
        val h = Harness()
        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(5, h.model.selectedBlock()!!.x)
        assertEquals(0, h.model.selectedBlock()!!.fineX)

        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(1, h.model.undoCount)
        assertTrue(h.toasts.contains(ClockEditorToast.MOVE_COMMITTED))
        assertTrue(h.state.performUndo())
        assertEquals(4, h.model.selectedBlock()!!.x)
    }

    @Test
    fun backCancelsMoveRestoresAllFourCoordinatesAndPushesRecoverableUndo() {
        val h = Harness()
        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.state.dispatch(ClockEditorKey.UP)
        val moved = h.model.selectedBlock()!!.copyState()
        assertEquals(4, moved.x)
        assertEquals(50, moved.fineX)
        assertEquals(3, moved.y)
        assertEquals(50, moved.fineY)

        assertTrue(h.state.dispatch(ClockEditorKey.BACK))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        val restored = h.model.selectedBlock()!!
        assertEquals(4, restored.x)
        assertEquals(0, restored.fineX)
        assertEquals(4, restored.y)
        assertEquals(0, restored.fineY)
        assertEquals(1, h.model.undoCount)
        assertTrue(h.toasts.contains(ClockEditorToast.MOVE_CANCELED))

        // The cancelled move was pushed to undo, so it can be recovered.
        assertTrue(h.state.performUndo())
        assertEquals(50, h.model.selectedBlock()!!.fineX)
        assertEquals(50, h.model.selectedBlock()!!.fineY)
        assertTrue(h.state.performRedo())
        assertEquals(0, h.model.selectedBlock()!!.fineX)
        assertEquals(0, h.model.selectedBlock()!!.fineY)
    }

    @Test
    fun cancelMoveWithoutMovementAddsNoUndoOrToast() {
        val h = Harness()
        h.grabViaKeys()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.BACK))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(0, h.model.undoCount)
        assertFalse(h.toasts.contains(ClockEditorToast.MOVE_CANCELED))
    }

    @Test
    fun moveModeClampsAtCanvasEdges() {
        val h = Harness()
        h.grabViaKeys()
        repeat(40) { h.state.dispatch(ClockEditorKey.RIGHT) }
        assertEquals(8, h.model.selectedBlock()!!.x)
        assertEquals(0, h.model.selectedBlock()!!.fineX)
        repeat(40) { h.state.dispatch(ClockEditorKey.LEFT) }
        assertEquals(0, h.model.selectedBlock()!!.x)
        assertEquals(0, h.model.selectedBlock()!!.fineX)
        repeat(40) { h.state.dispatch(ClockEditorKey.DOWN) }
        assertEquals(8, h.model.selectedBlock()!!.y)
        repeat(40) { h.state.dispatch(ClockEditorKey.UP) }
        assertEquals(0, h.model.selectedBlock()!!.y)
    }

    // ---------------------------------------------------------------- shared keys

    @Test
    fun doubleOkRequestsGeometryFromEveryMode() {
        val h = Harness()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.DOUBLE_OK))
        assertEquals(ClockEditorEffect.OPEN_GEOMETRY, h.effects.last())

        h.enterCanvasSelect()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.DOUBLE_OK))
        assertEquals(ClockEditorEffect.OPEN_GEOMETRY, h.effects.last())

        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.DOUBLE_OK))
        assertEquals(ClockEditorEffect.OPEN_GEOMETRY, h.effects.last())
        assertEquals(ClockEditorMode.CANVAS_MOVE, h.model.mode)
    }

    @Test
    fun longOkAndRightTopOpenBlockMenuAndCommitMoveFirst() {
        val h = Harness()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.LONG_OK))
        assertEquals(ClockEditorEffect.OPEN_BLOCK_MENU, h.effects.last())

        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_RIGHT_TOP))
        assertEquals(ClockEditorEffect.OPEN_BLOCK_MENU, h.effects.last())

        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.LONG_OK))
        assertEquals(ClockEditorEffect.OPEN_BLOCK_MENU, h.effects.last())
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(1, h.model.undoCount)
        assertEquals(50, h.model.selectedBlock()!!.fineX)

        h.state.dispatch(ClockEditorKey.OK)
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_RIGHT_TOP))
        assertEquals(ClockEditorEffect.OPEN_BLOCK_MENU, h.effects.last())
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(2, h.model.undoCount)
    }

    @Test
    fun rightBottomSaveCommitsMoveAndRequestsSave() {
        val h = Harness()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_RIGHT_BOTTOM))
        assertEquals(ClockEditorEffect.SAVE, h.effects.last())

        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_RIGHT_BOTTOM))
        assertEquals(ClockEditorEffect.SAVE, h.effects.last())
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(1, h.model.undoCount)
        assertEquals(50, h.model.selectedBlock()!!.fineX)
    }

    @Test
    fun leftTopTogglesBetweenEighthCellAndFineStep() {
        val h = Harness()
        assertFalse(h.model.stepFine)
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_LEFT_TOP))
        assertTrue(h.model.stepFine)
        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(1, h.model.selectedBlock()!!.fineX)
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_LEFT_TOP))
        assertFalse(h.model.stepFine)
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(51, h.model.selectedBlock()!!.fineX)
        h.state.dispatch(ClockEditorKey.LEFT)
        assertEquals(1, h.model.selectedBlock()!!.fineX)
    }

    @Test
    fun leftBottomTogglesExpandedCanvas() {
        val h = Harness()
        assertFalse(h.model.expanded)
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_LEFT_BOTTOM))
        assertTrue(h.model.expanded)
        assertTrue(h.state.dispatch(ClockEditorKey.SOFT_LEFT_BOTTOM))
        assertFalse(h.model.expanded)
        assertTrue(h.toasts.isEmpty())
    }

    @Test
    fun digitFiveCentresInMoveModeAsPartOfTheMoveTransaction() {
        val h = Harness()
        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.state.dispatch(ClockEditorKey.UP)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.CENTER))
        assertTrue(h.toasts.contains(ClockEditorToast.CENTERED))
        assertEquals(4, h.model.selectedBlock()!!.x)
        assertEquals(4, h.model.selectedBlock()!!.y)
        assertEquals(0, h.model.selectedBlock()!!.fineX)
        assertEquals(0, h.model.selectedBlock()!!.fineY)
        assertEquals(ClockEditorMode.CANVAS_MOVE, h.model.mode)
        assertEquals(0, h.model.undoCount) // still inside the grab transaction
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        // Centring brought the block back to its pre-grab position, so committing adds no entry.
        assertEquals(0, h.model.undoCount)
    }

    @Test
    fun digitFiveCentresFromListAndSelectWithUndo() {
        val h = Harness()
        h.model.setSubPosition(0, 2)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.CENTER))
        assertEquals(8, h.model.blockSubX())
        assertTrue(h.toasts.contains(ClockEditorToast.CENTERED))
        assertEquals(1, h.model.undoCount)

        h.model.setSubPosition(1, 3)
        h.enterCanvasSelect()
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.CENTER))
        assertEquals(8, h.model.blockSubY())
        assertTrue(h.toasts.contains(ClockEditorToast.CENTERED))
    }

    @Test
    fun digitFiveOnHiddenBlockReportsHidden() {
        val h = Harness()
        h.state.applyAddBlock(0, "Plain text", metricLabels)
        h.state.selectBlock(0)
        h.model.toggleRow(ClockEditorRow.VISIBLE)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.CENTER))
        assertTrue(h.toasts.contains(ClockEditorToast.HIDDEN_BLOCK))
        assertEquals(4, h.model.selectedBlock()!!.x)
    }

    @Test
    fun starAndPoundSwitchBlocksInListAndSelect() {
        val h = Harness()
        assertTrue(h.state.applyAddBlock(0, "Plain text", metricLabels))
        assertEquals(2, h.model.blocks.size)
        assertEquals(1, h.model.selected)
        h.model.enterList(0)
        assertTrue(h.state.dispatch(ClockEditorKey.PREV_BLOCK))
        assertEquals(0, h.model.selected)
        assertTrue(h.state.dispatch(ClockEditorKey.NEXT_BLOCK))
        assertEquals(1, h.model.selected)
        h.enterCanvasSelect()
        assertTrue(h.state.dispatch(ClockEditorKey.PREV_BLOCK))
        assertEquals(0, h.model.selected)
        assertTrue(h.state.dispatch(ClockEditorKey.NEXT_BLOCK))
        assertEquals(1, h.model.selected)
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
    }

    @Test
    fun starWhileMovingCommitsCurrentMoveThenSwitchesBlock() {
        val h = Harness()
        assertTrue(h.state.applyAddBlock(0, "Plain text", metricLabels))
        h.model.enterList(0)
        h.state.dispatch(ClockEditorKey.UP)
        h.state.dispatch(ClockEditorKey.OK)
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(1, h.model.selected)
        assertTrue(h.state.dispatch(ClockEditorKey.PREV_BLOCK))
        assertEquals(0, h.model.selected)
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
        assertEquals(2, h.model.undoCount)
        assertEquals(50, h.model.blocks[1].fineX)
    }

    // ---------------------------------------------------------------- LIST editing

    @Test
    fun listNumericRowAdjustsWithLeftRightAndOpensNumberDialog() {
        val h = Harness()
        h.selectRow(ClockEditorRow.SIZE)
        h.clear()

        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertEquals(15, h.model.numericValue(ClockEditorRow.SIZE))
        assertEquals(1, h.model.undoCount)
        assertTrue(h.state.dispatch(ClockEditorKey.LEFT))
        assertEquals(14, h.model.numericValue(ClockEditorRow.SIZE))

        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_NUMBER, h.effects.last())
        assertEquals(ClockEditorRow.SIZE, h.state.pendingRow)
        assertTrue(h.state.applyNumber(ClockEditorRow.SIZE, 60))
        assertEquals(60, h.model.numericValue(ClockEditorRow.SIZE))
        assertEquals(2, h.model.undoCount)
    }

    @Test
    fun listNumericRepeatAccelerates() {
        val h = Harness()
        h.selectRow(ClockEditorRow.SIZE)
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(15, h.model.numericValue(ClockEditorRow.SIZE))
        h.state.dispatch(ClockEditorKey.RIGHT, 5)
        assertEquals(17, h.model.numericValue(ClockEditorRow.SIZE))
        h.state.dispatch(ClockEditorKey.RIGHT, 16)
        assertEquals(27, h.model.numericValue(ClockEditorRow.SIZE))
        assertEquals(1, h.model.undoCount)
    }

    @Test
    fun listToggleRowsFlipOnOkAndIgnoreRepeat() {
        val h = Harness()
        h.state.applyAddBlock(0, "Plain text", metricLabels)
        h.state.selectBlock(0)
        h.selectRow(ClockEditorRow.VISIBLE)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertFalse(h.model.selectedBlock()!!.visible)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT, 3))
        assertFalse(h.model.selectedBlock()!!.visible)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.model.selectedBlock()!!.visible)

        h.selectRow(ClockEditorRow.MAGNETIC)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertFalse(h.model.magnetic)
        h.selectRow(ClockEditorRow.ACCENT)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.model.selectedBlock()!!.accent)
        h.selectRow(ClockEditorRow.SPLIT)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.model.selectedBlock()!!.split)
    }

    @Test
    fun listChoiceRowCyclesAndOpensChoiceDialog() {
        val h = Harness()
        h.selectRow(ClockEditorRow.WEIGHT)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertEquals(3, h.model.selectedBlock()!!.weight)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CHOICE, h.effects.last())
        assertEquals(ClockEditorRow.WEIGHT, h.state.pendingRow)
        assertTrue(h.state.applyChoice(ClockEditorRow.WEIGHT, 4))
        assertEquals(4, h.model.selectedBlock()!!.weight)

        h.selectRow(ClockEditorRow.DIRECTION)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorRow.DIRECTION, h.state.pendingRow)
        assertTrue(h.state.applyChoice(ClockEditorRow.DIRECTION, 3))
        assertEquals(3, h.model.selectedBlock()!!.direction)
    }

    @Test
    fun listAlignRowsApplyQuickAlignmentAndRespectRenderedSize() {
        val h = Harness()
        h.model.sizeProvider = { 8f to 4f }
        h.model.setSubPosition(0, 0)
        h.selectRow(ClockEditorRow.ALIGN_QUICK_H)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT)) // 1 -> 2 (right edge)
        assertEquals(2, h.model.alignH)
        assertEquals(12, h.model.blockSubX())
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CHOICE, h.effects.last())
        assertEquals(ClockEditorRow.ALIGN_QUICK_H, h.state.pendingRow)
        assertTrue(h.state.applyChoice(ClockEditorRow.ALIGN_QUICK_H, 0))
        assertEquals(0, h.model.alignH)
        assertEquals(4, h.model.blockSubX())

        h.selectRow(ClockEditorRow.ALIGN_QUICK_V)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT)) // 1 -> 0 -> 1? no: 1->2 then 2->0
        assertEquals(0, h.model.alignV)
        assertTrue(h.state.applyChoice(ClockEditorRow.ALIGN_QUICK_V, 2))
        assertEquals(14, h.model.blockSubY())
    }

    @Test
    fun hiddenBlockRejectsAlignmentAndToasts() {
        val h = Harness()
        h.state.applyAddBlock(0, "Plain text", metricLabels)
        h.state.selectBlock(0)
        h.model.toggleRow(ClockEditorRow.VISIBLE)
        h.selectRow(ClockEditorRow.ALIGN_QUICK_H)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertTrue(h.toasts.contains(ClockEditorToast.HIDDEN_BLOCK))
        assertEquals(1, h.model.alignH)

        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CHOICE, h.effects.last())
        h.clear()
        assertFalse(h.state.applyChoice(ClockEditorRow.ALIGN_QUICK_H, 0))
        assertTrue(h.toasts.contains(ClockEditorToast.HIDDEN_BLOCK))
    }

    @Test
    fun listColorAndPatternRowsOpenDialogsAndApply() {
        val h = Harness()
        h.selectRow(ClockEditorRow.COLOR)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_COLOR, h.effects.last())

        assertTrue(h.state.toggleRow(ClockEditorRow.ACCENT))
        assertTrue(h.model.selectedBlock()!!.accent)
        assertTrue(h.state.applyColor(0xFF112233.toInt()))
        assertEquals(0xFF112233.toInt(), h.model.selectedBlock()!!.color)
        assertFalse(h.model.selectedBlock()!!.accent)

        h.selectRow(ClockEditorRow.PATTERN)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_PATTERN, h.effects.last())
        h.clear()
        assertFalse(h.state.applyPattern("HH:qq"))
        assertTrue(h.toasts.contains(ClockEditorToast.PATTERN_INVALID))
        assertEquals("HH:mm", h.model.selectedBlock()!!.pattern)
        assertTrue(h.state.applyPattern("MM.dd"))
        assertEquals("MM.dd", h.model.selectedBlock()!!.pattern)
    }

    @Test
    fun listActionRowsAddDuplicateDeleteReorderAndPresets() {
        val h = Harness()
        h.selectRow(ClockEditorRow.ADD)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_ADD_MENU, h.effects.last())
        assertTrue(h.state.applyAddBlock(4, "Plain text", metricLabels))
        assertEquals(2, h.model.blocks.size)
        assertEquals(1, h.model.selected)
        assertTrue(h.model.selectedBlock()!!.split)
        assertTrue(h.model.selectedBlock()!!.yearSide > 0)

        h.selectRow(ClockEditorRow.DUPLICATE)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(3, h.model.blocks.size)
        assertEquals(2, h.model.selected)
        assertTrue(h.toasts.contains(ClockEditorToast.DUPLICATED))

        h.selectRow(ClockEditorRow.DELETE)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(2, h.model.blocks.size)
        assertEquals(1, h.model.selected)
        assertTrue(h.toasts.contains(ClockEditorToast.DELETED))

        h.selectRow(ClockEditorRow.MOVE_UP)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(0, h.model.selected)
        h.selectRow(ClockEditorRow.MOVE_DOWN)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(1, h.model.selected)
    }

    @Test
    fun reorderAtBoundaryToastsWithoutMutating() {
        val h = Harness()
        h.selectRow(ClockEditorRow.MOVE_UP)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.toasts.contains(ClockEditorToast.FIRST_BLOCK))
        assertEquals(0, h.model.undoCount)

        h.selectRow(ClockEditorRow.MOVE_DOWN)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.toasts.contains(ClockEditorToast.LAST_BLOCK))
    }

    @Test
    fun listUndoRedoRowsAndToasts() {
        val h = Harness()
        h.selectRow(ClockEditorRow.SIZE)
        h.state.dispatch(ClockEditorKey.RIGHT)
        assertEquals(15, h.model.numericValue(ClockEditorRow.SIZE))

        h.selectRow(ClockEditorRow.UNDO)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(14, h.model.numericValue(ClockEditorRow.SIZE))
        assertTrue(h.toasts.contains(ClockEditorToast.UNDONE))

        h.selectRow(ClockEditorRow.REDO)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(15, h.model.numericValue(ClockEditorRow.SIZE))
        assertTrue(h.toasts.contains(ClockEditorToast.REDONE))

        h.selectRow(ClockEditorRow.UNDO)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        h.selectRow(ClockEditorRow.UNDO)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertTrue(h.toasts.contains(ClockEditorToast.UNDO_EMPTY))

        h.selectRow(ClockEditorRow.REDO)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(15, h.model.numericValue(ClockEditorRow.SIZE))
    }

    @Test
    fun confirmResetAndHorizontalRowsDriveUiPromptThenApply() {
        val h = Harness()
        h.selectRow(ClockEditorRow.RESET)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CONFIRM_RESET, h.effects.last())
        assertTrue(h.state.confirmReset())
        assertEquals(1, h.model.blocks.size)
        assertEquals("HH:mm", h.model.blocks[0].pattern)
        assertEquals(24, h.model.blocks[0].size)
        assertEquals(0, h.model.blocks[0].weight)
        assertTrue(h.toasts.contains(ClockEditorToast.RESET_DONE))

        h.selectRow(ClockEditorRow.HORIZONTAL)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CONFIRM_HORIZONTAL, h.effects.last())
        assertTrue(h.state.confirmHorizontal())
        assertEquals(3, h.model.blocks.size)
        assertEquals("yyyy", h.model.blocks[1].pattern)
        assertTrue(h.toasts.contains(ClockEditorToast.HORIZONTAL_DONE))
    }

    @Test
    fun saveAndCancelRowsEmitCorrespondingEffects() {
        val h = Harness()
        h.selectRow(ClockEditorRow.SAVE)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.SAVE, h.effects.last())

        h.selectRow(ClockEditorRow.CANCEL)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.CANCEL, h.effects.last())

        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.BACK))
        assertEquals(ClockEditorEffect.CANCEL, h.effects.last())
    }

    @Test
    fun blockPickerAndMoveRowActivate() {
        val h = Harness()
        h.selectRow(ClockEditorRow.BLOCK_PICKER)
        h.clear()
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_BLOCK_PICKER, h.effects.last())
        assertTrue(h.state.selectBlock(0))

        h.selectRow(ClockEditorRow.MOVE_ELEMENT)
        assertTrue(h.state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)

        val empty = Harness(blocks = emptyList())
        empty.selectRow(ClockEditorRow.BLOCK_PICKER)
        empty.clear()
        assertTrue(empty.state.dispatch(ClockEditorKey.OK))
        assertTrue(empty.toasts.contains(ClockEditorToast.NO_BLOCK))
        assertTrue(empty.effects.isEmpty())
    }

    @Test
    fun listBlockPickerCyclesWithLeftRight() {
        val h = Harness()
        h.state.applyAddBlock(0, "Plain text", metricLabels)
        h.model.selectBlock(1)
        h.model.enterList(0)
        assertTrue(h.state.dispatch(ClockEditorKey.RIGHT))
        assertEquals(0, h.model.selected)
        assertTrue(h.state.dispatch(ClockEditorKey.LEFT))
        assertEquals(1, h.model.selected)
    }

    @Test
    fun applyAddBlockHandlesAllKindsAndEnforcesSixtyFour() {
        val h = Harness(blocks = emptyList())
        for (kind in 0..9) assertTrue(h.state.applyAddBlock(kind, "Plain text", metricLabels))
        assertEquals(10, h.model.blocks.size)
        var guard = 0
        while (h.state.applyAddBlock(0, "Plain text", metricLabels)) {
            guard++
            if (guard > 100) break
        }
        assertEquals(64, h.model.blocks.size)
        h.clear()
        assertFalse(h.state.applyAddBlock(0, "Plain text", metricLabels))
        assertTrue(h.toasts.contains(ClockEditorToast.LIMIT_REACHED))
        h.clear()
        assertFalse(h.state.duplicateSelected())
        assertTrue(h.toasts.contains(ClockEditorToast.LIMIT_REACHED))
    }

    @Test
    fun returnToListAlwaysLandsOnMoveRow() {
        val h = Harness()
        h.grabViaKeys()
        h.state.dispatch(ClockEditorKey.RIGHT)
        h.state.returnToList()
        assertEquals(ClockEditorMode.LIST, h.model.mode)
        assertEquals(1, h.model.listRow)
        h.state.dispatch(ClockEditorKey.UP)
        assertEquals(0, h.model.listRow)
        assertEquals(ClockEditorMode.LIST, h.model.mode)
        h.state.dispatch(ClockEditorKey.UP)
        assertEquals(ClockEditorMode.CANVAS_SELECT, h.model.mode)
    }
}
