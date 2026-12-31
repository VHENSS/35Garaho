package zes.grh.widget.clock

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM coverage for the Clock Editor model: 8x8 stepping via fineX/fineY, clamping,
 * geometry, snapshots, commit/rollback, undo/redo, 64-block limit, duplicate/delete/reorder,
 * presets and per-size storage keys.
 */
class ClockEditorModelTest {
    private fun textModel(cols: Int = 2, rows: Int = 2): ClockEditorModel {
        val model = ClockEditorModel(cols, rows)
        model.initialize(
            listOf(ClockBlockState("HH:mm", cols * 2, rows * 2, 14, widthLimit = cols * 4)),
            IntArray(4),
            true
        )
        return model
    }

    private fun fullState() = ClockBlockState(
        pattern = "MM.dd", x = 3, y = 5, size = 33, weight = 4, align = 2,
        spacing = 7, opacity = 64, accent = true, split = true, widthLimit = 6,
        yearSide = 4, literal = true, visible = false, direction = 3, language = 2,
        family = 5, leading = 140, fineX = -35, fineY = 77, metric = 2,
        metricDisplay = 2, ringWidth = 9, color = 0xFF112233.toInt()
    )

    // ---------------------------------------------------------------- compatibility

    @Test
    fun legacyBlockJsonWithoutColorLoadsAsFollowTheme() {
        val legacy = JSONObject(
            """{"pattern":"HH:mm","x":4,"y":4,"size":14,"width":7,"weight":2,"align":1,"opacity":100}"""
        )
        val state = ClockBlockState.fromJson(legacy, 8, 8, 3)
        assertEquals("HH:mm", state.pattern)
        assertEquals(4, state.x)
        assertEquals(4, state.y)
        assertEquals(14, state.size)
        assertEquals(7, state.widthLimit)
        assertEquals(0, state.color)
        assertFalse(state.accent)
        assertTrue(state.visible)
    }

    @Test
    fun legacyBlockJsonIsClampedLikeClockLoad() {
        val raw = JSONObject(
            """{"pattern":"HH:mm","x":99,"y":-4,"size":500,"weight":9,"align":9,"spacing":-99,
               "opacity":900,"width":999,"yearSide":99,"direction":99,"language":99,"family":99,
               "leading":1,"fineX":999,"fineY":-999,"metric":9,"metricDisplay":9,"ringWidth":99}"""
        )
        val state = ClockBlockState.fromJson(raw, 8, 8, 3)
        assertEquals(8, state.x)
        assertEquals(0, state.y)
        assertEquals(80, state.size)
        assertEquals(4, state.weight)
        assertEquals(2, state.align)
        assertEquals(-10, state.spacing)
        assertEquals(100, state.opacity)
        assertEquals(8, state.widthLimit)
        assertEquals(8, state.yearSide)
        assertEquals(4, state.direction)
        assertEquals(4, state.language)
        assertEquals(5, state.family)
        assertEquals(40, state.leading)
        assertEquals(100, state.fineX)
        assertEquals(-100, state.fineY)
        assertEquals(3, state.metric)
        assertEquals(2, state.metricDisplay)
        assertEquals(35, state.ringWidth)
    }

    @Test
    fun stateJsonRoundTripPreservesAllTwentyFourFields() {
        val state = fullState()
        val copy = ClockBlockState.fromJson(state.toJson(), 16, 16, 6)
        assertEquals(state, copy)
        assertEquals(0xFF112233.toInt(), copy.color)
        assertTrue(copy.square)
    }

    @Test
    fun perSizeStorageKeysAreDistinct() {
        assertEquals("widgets.clock.2x2", ClockEditorStorage.clockKey(2, 2))
        assertEquals("widgets.clock.padding.2x2", ClockEditorStorage.paddingKey(2, 2))
        assertEquals("widgets.clock.4x2", ClockEditorStorage.clockKey(4, 2))
        assertEquals("widgets.clock.padding.4x2", ClockEditorStorage.paddingKey(4, 2))
        assertEquals("widgets.clock.4x4", ClockEditorStorage.clockKey(4, 4))
        assertNotEquals(ClockEditorStorage.clockKey(2, 2), ClockEditorStorage.clockKey(4, 4))
        assertEquals("widgets.magnetic", ClockEditorStorage.MAGNETIC_KEY)
        val small = ClockEditorModel(2, 2)
        val large = ClockEditorModel(4, 4)
        assertEquals(8, small.gx)
        assertEquals(16, small.subCols)
        assertEquals(3, small.defaultSide)
        assertEquals(16, large.gx)
        assertEquals(32, large.subCols)
        assertEquals(6, large.defaultSide)
    }

    @Test
    fun initializeClampsPaddingAndTruncatesAtSixtyFourBlocks() {
        val model = ClockEditorModel(2, 2)
        val many = List(70) { ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8) }
        model.initialize(many, intArrayOf(999, -5, 450, 7), false)
        assertEquals(64, model.blocks.size)
        assertEquals(450, model.padding[0])
        assertEquals(0, model.padding[1])
        assertEquals(450, model.padding[2])
        assertEquals(7, model.padding[3])
        assertFalse(model.magnetic)
        assertEquals(0, model.selected)
    }

    // ---------------------------------------------------------------- 8x8 stepping / fineX / fineY

    @Test
    fun eighthStepIsHalfAnXUnitAndEightStepsEqualOneCell() {
        val model = textModel()
        val gx = model.gx
        assertEquals(8, gx)
        assertEquals(8, model.blockSubX())
        assertEquals(50, model.stepHundredths())

        assertTrue(model.moveCurrentByHundredths(50, 0))
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(50, model.selectedBlock()!!.fineX)
        assertEquals(9, model.blockSubX())

        assertTrue(model.moveCurrentByHundredths(50, 0))
        assertEquals(5, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertEquals(10, model.blockSubX())

        repeat(6) { model.moveCurrentByHundredths(50, 0) }
        assertEquals(8, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertEquals(16, model.blockSubX())
    }

    @Test
    fun legacyOddFineOffsetsKeepWorkingWhileStepping() {
        val model = ClockEditorModel(2, 2)
        model.initialize(listOf(ClockBlockState("HH:mm", 1, 4, 14, widthLimit = 8, fineX = 33)), IntArray(4), true)
        model.moveCurrentByHundredths(50, 0)
        assertEquals(1, model.selectedBlock()!!.x)
        assertEquals(83, model.selectedBlock()!!.fineX)
        model.moveCurrentByHundredths(50, 0)
        assertEquals(2, model.selectedBlock()!!.x)
        assertEquals(33, model.selectedBlock()!!.fineX)
        repeat(8) { model.moveCurrentByHundredths(50, 0) }
        assertEquals(6, model.selectedBlock()!!.x)
        assertEquals(33, model.selectedBlock()!!.fineX)
    }

    @Test
    fun fineStepMovesOneHundredthAndTogglesBackToCoarse() {
        val model = textModel()
        assertTrue(model.toggleStep())
        assertTrue(model.stepFine)
        assertEquals(1, model.stepHundredths())
        repeat(100) { model.moveCurrentByHundredths(model.stepHundredths(), 0) }
        assertEquals(5, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertFalse(model.toggleStep())
        assertEquals(50, model.stepHundredths())
        model.moveCurrentByHundredths(50, 0)
        assertEquals(5, model.selectedBlock()!!.x)
        assertEquals(50, model.selectedBlock()!!.fineX)
    }

    @Test
    fun verticalFineSteppingRoundTrips() {
        val model = textModel()
        model.toggleStep()
        model.moveCurrentByHundredths(0, -1)
        assertEquals(3, model.selectedBlock()!!.y)
        assertEquals(99, model.selectedBlock()!!.fineY)
        model.moveCurrentByHundredths(0, 1)
        assertEquals(4, model.selectedBlock()!!.y)
        assertEquals(0, model.selectedBlock()!!.fineY)
    }

    @Test
    fun movementClampsAtAllFourEdges() {
        val model = textModel()
        repeat(50) { model.moveCurrentByHundredths(-50, 0) }
        assertEquals(0, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertFalse(model.moveCurrentByHundredths(-50, 0))
        repeat(50) { model.moveCurrentByHundredths(50, 0) }
        assertEquals(model.gx, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        repeat(50) { model.moveCurrentByHundredths(0, -50) }
        assertEquals(0, model.selectedBlock()!!.y)
        repeat(50) { model.moveCurrentByHundredths(0, 50) }
        assertEquals(model.gy, model.selectedBlock()!!.y)
        assertEquals(0, model.selectedBlock()!!.fineY)
    }

    @Test
    fun subGridPositionSettersConvertToXAndFineX() {
        val model = textModel()
        model.setSubPosition(0, 9)
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(50, model.selectedBlock()!!.fineX)
        model.setSubPosition(0, 16)
        assertEquals(8, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        model.setSubPosition(0, -5)
        assertEquals(0, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        model.setSubPosition(1, 1)
        assertEquals(0, model.selectedBlock()!!.y)
        assertEquals(50, model.selectedBlock()!!.fineY)
    }

    // ---------------------------------------------------------------- numeric / choices / toggles

    @Test
    fun numericRangesStepsAndClamps() {
        val model = textModel()
        assertEquals(3..80, model.numericRange(ClockEditorRow.SIZE))
        assertEquals(1..8, model.numericRange(ClockEditorRow.WIDTH))
        assertEquals(-10..40, model.numericRange(ClockEditorRow.SPACING))
        assertEquals(0..100, model.numericRange(ClockEditorRow.OPACITY))
        assertEquals(40..250, model.numericRange(ClockEditorRow.LEADING))
        assertEquals(-100..100, model.numericRange(ClockEditorRow.FINE_X))
        assertEquals(3..35, model.numericRange(ClockEditorRow.RING_WIDTH))
        assertEquals(2..8, model.numericRange(ClockEditorRow.YEAR_SIDE))
        assertEquals(0..450, model.numericRange(ClockEditorRow.PAD_LEFT))
        assertNull(model.numericRange(ClockEditorRow.VISIBLE))

        assertEquals(14, model.numericValue(ClockEditorRow.SIZE))
        assertTrue(model.applyNumeric(ClockEditorRow.SIZE, 999))
        assertEquals(80, model.numericValue(ClockEditorRow.SIZE))
        assertTrue(model.applyNumeric(ClockEditorRow.OPACITY, -5))
        assertEquals(0, model.numericValue(ClockEditorRow.OPACITY))
        assertTrue(model.applyNumeric(ClockEditorRow.PAD_LEFT, 999))
        assertEquals(450, model.numericValue(ClockEditorRow.PAD_LEFT))
        assertFalse(model.applyNumeric(ClockEditorRow.OPACITY, 0))
        assertTrue(model.applyNumeric(ClockEditorRow.LEADING, 250))
        assertFalse(model.adjustNumeric(ClockEditorRow.LEADING, 1, 0))
        assertEquals(10, model.numericStep(ClockEditorRow.PAD_LEFT))
        assertEquals(1, model.numericStep(ClockEditorRow.SIZE))
    }

    @Test
    fun continuousNumericAdjustmentsCoalesceOneUndoAndNewRowStartsAnother() {
        val model = textModel()
        assertTrue(model.adjustNumeric(ClockEditorRow.SIZE, 1))
        assertTrue(model.adjustNumeric(ClockEditorRow.SIZE, 1))
        assertEquals(16, model.numericValue(ClockEditorRow.SIZE))
        assertEquals(1, model.undoCount)
        assertTrue(model.adjustNumeric(ClockEditorRow.OPACITY, -1))
        assertEquals(99, model.numericValue(ClockEditorRow.OPACITY))
        assertEquals(2, model.undoCount)
        assertTrue(model.undo())
        assertEquals(100, model.numericValue(ClockEditorRow.OPACITY))
        assertEquals(16, model.numericValue(ClockEditorRow.SIZE))
        assertTrue(model.undo())
        assertEquals(14, model.numericValue(ClockEditorRow.SIZE))
    }

    @Test
    fun repeatCountAcceleratesNumericAdjustments() {
        val model = textModel()
        model.adjustNumeric(ClockEditorRow.SIZE, 1, 0)
        assertEquals(15, model.numericValue(ClockEditorRow.SIZE))
        model.adjustNumeric(ClockEditorRow.SIZE, 1, 5)
        assertEquals(17, model.numericValue(ClockEditorRow.SIZE))
        model.adjustNumeric(ClockEditorRow.SIZE, 1, 16)
        assertEquals(27, model.numericValue(ClockEditorRow.SIZE))
        assertEquals(1, model.undoCount)
    }

    @Test
    fun choiceRowsCycleWrapAndApply() {
        val model = textModel()
        assertEquals(5, model.choiceCount(ClockEditorRow.WEIGHT))
        assertEquals(2, model.choiceValue(ClockEditorRow.WEIGHT))
        assertTrue(model.adjustChoice(ClockEditorRow.WEIGHT, 1))
        assertEquals(3, model.choiceValue(ClockEditorRow.WEIGHT))
        assertTrue(model.adjustChoice(ClockEditorRow.WEIGHT, 1))
        assertTrue(model.adjustChoice(ClockEditorRow.WEIGHT, 1))
        assertEquals(0, model.choiceValue(ClockEditorRow.WEIGHT))
        assertTrue(model.applyChoice(ClockEditorRow.DIRECTION, 99))
        assertEquals(4, model.choiceValue(ClockEditorRow.DIRECTION))
        assertFalse(model.applyChoice(ClockEditorRow.DIRECTION, 4))
        assertEquals(2, model.undoCount)

        model.applyChoice(ClockEditorRow.DIRECTION, 1)
        assertEquals(1, model.choiceValue(ClockEditorRow.DIRECTION))
        assertTrue(model.applyChoice(ClockEditorRow.YEAR_LAYOUT, 1))
        assertFalse(model.selectedBlock()!!.split)
        assertEquals(0, model.selectedBlock()!!.direction)
        assertTrue(model.applyChoice(ClockEditorRow.YEAR_LAYOUT, 0))
        assertTrue(model.selectedBlock()!!.split)
    }

    @Test
    fun togglesChangeExpectedFieldsAndRecordUndo() {
        val model = textModel()
        // Hiding is only allowed while another element stays visible.
        model.addBlock(0)
        model.selectBlock(0)
        assertTrue(model.toggleRow(ClockEditorRow.VISIBLE))
        assertFalse(model.selectedBlock()!!.visible)
        assertTrue(model.toggleRow(ClockEditorRow.ACCENT))
        assertTrue(model.selectedBlock()!!.accent)
        assertTrue(model.toggleRow(ClockEditorRow.MAGNETIC))
        assertFalse(model.magnetic)
        assertTrue(model.toggleRow(ClockEditorRow.SPLIT))
        assertTrue(model.selectedBlock()!!.split)
        assertEquals(5, model.undoCount)
        assertTrue(model.undo())
        assertFalse(model.magnetic)
        assertFalse(model.selectedBlock()!!.split)
        assertFalse(model.toggleRow(ClockEditorRow.COLOR))
    }

    // ---------------------------------------------------------------- undo / redo / rollback

    @Test
    fun undoRedoRestoresWholeSnapshotAndNewEditClearsRedo() {
        val model = textModel()
        model.applyNumeric(ClockEditorRow.SIZE, 40)
        model.toggleRow(ClockEditorRow.ACCENT)
        assertTrue(model.canUndo)
        assertEquals(2, model.undoCount)
        assertTrue(model.undo())
        assertFalse(model.selectedBlock()!!.accent)
        assertEquals(40, model.selectedBlock()!!.size)
        assertTrue(model.canRedo)
        assertTrue(model.redo())
        assertTrue(model.selectedBlock()!!.accent)
        assertEquals(40, model.selectedBlock()!!.size)
        assertTrue(model.undo())
        assertTrue(model.canRedo)
        model.applyNumeric(ClockEditorRow.SIZE, 50)
        assertFalse(model.canRedo)
        assertFalse(model.redo())
    }

    @Test
    fun undoEmptyRedoEmptyReturnFalse() {
        val model = textModel()
        assertFalse(model.canUndo)
        assertFalse(model.undo())
        assertFalse(model.canRedo)
        assertFalse(model.redo())
    }

    @Test
    fun discreteMutationOnlyRecordsWhenDataActuallyChanged() {
        val model = textModel()
        assertFalse(model.applyNumeric(ClockEditorRow.SIZE, 14))
        assertEquals(0, model.undoCount)
        assertFalse(model.setBlockColor(0))
        assertEquals(0, model.undoCount)
        model.toggleRow(ClockEditorRow.ACCENT)
        assertEquals(1, model.undoCount)
        model.toggleRow(ClockEditorRow.ACCENT)
        assertEquals(2, model.undoCount)
    }

    @Test
    fun snapshotRollbackRestoresBlocksPaddingAndMagnetic() {
        val model = textModel()
        model.applyNumeric(ClockEditorRow.PAD_LEFT, 120)
        model.setBlockColor(0xFF336699.toInt())
        val backup = model.snapshotJson()
        val backupBlocks = model.blocks.map { it.copyState() }
        val backupPad = model.padding.copyOf()

        model.addBlock(4)
        model.applyNumeric(ClockEditorRow.SIZE, 60)
        model.padding[2] = 333
        model.magnetic = false
        assertNotEquals(backupBlocks, model.blocks)

        assertTrue(model.restore(backup))
        assertEquals(backupBlocks, model.blocks)
        assertTrue(backupPad.contentEquals(model.padding))
        assertTrue(model.magnetic)
        assertEquals(1, model.blocks.size)
    }

    @Test
    fun invalidSnapshotIsRejectedWithoutTouchingState() {
        val model = textModel()
        model.applyNumeric(ClockEditorRow.SIZE, 20)
        val before = model.blocks.map { it.copyState() }
        assertFalse(model.restore("not json"))
        assertFalse(model.restore("{}"))
        assertEquals(before, model.blocks)
    }

    @Test
    fun undoHistoryIsBounded() {
        val model = textModel()
        repeat(CLOCK_EDITOR_HISTORY_LIMIT + 12) { model.toggleRow(ClockEditorRow.ACCENT) }
        assertEquals(CLOCK_EDITOR_HISTORY_LIMIT, model.undoCount)
        var count = 0
        while (model.undo()) count++
        assertEquals(CLOCK_EDITOR_HISTORY_LIMIT, count)
    }

    // ---------------------------------------------------------------- grab / commit / cancel

    @Test
    fun commitMovePushesPreMoveSnapshotAndUndoRedoWork() {
        val model = textModel()
        assertTrue(model.grab())
        assertEquals(ClockEditorMode.CANVAS_MOVE, model.mode)
        repeat(3) { model.moveCurrentByHundredths(50, 0) }
        assertEquals(5, model.selectedBlock()!!.x)
        assertEquals(50, model.selectedBlock()!!.fineX)
        assertTrue(model.commitMove())
        assertEquals(ClockEditorMode.CANVAS_SELECT, model.mode)
        assertEquals(1, model.undoCount)
        assertTrue(model.undo())
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertTrue(model.redo())
        assertEquals(5, model.selectedBlock()!!.x)
        assertEquals(50, model.selectedBlock()!!.fineX)
    }

    @Test
    fun cancelMoveRestoresPreMovePositionAndPushesRecoverableUndo() {
        val model = textModel()
        val before = model.selectedBlock()!!.copyState()
        assertTrue(model.grab())
        model.moveCurrentByHundredths(50, 50)
        model.moveCurrentByHundredths(50, 0)
        val moved = model.selectedBlock()!!.copyState()
        assertTrue(model.cancelMove())
        assertEquals(ClockEditorMode.CANVAS_SELECT, model.mode)
        assertEquals(before.x, model.selectedBlock()!!.x)
        assertEquals(before.y, model.selectedBlock()!!.y)
        assertEquals(before.fineX, model.selectedBlock()!!.fineX)
        assertEquals(before.fineY, model.selectedBlock()!!.fineY)
        assertEquals(1, model.undoCount)
        assertEquals(0, model.redoCount)
        assertTrue(model.undo())
        assertEquals(moved.x, model.selectedBlock()!!.x)
        assertEquals(moved.fineX, model.selectedBlock()!!.fineX)
        assertEquals(moved.fineY, model.selectedBlock()!!.fineY)
        assertTrue(model.redo())
        assertEquals(before.x, model.selectedBlock()!!.x)
        assertEquals(before.fineY, model.selectedBlock()!!.fineY)
    }

    @Test
    fun cancelWithoutMovementDoesNotPolluteHistory() {
        val model = textModel()
        assertTrue(model.grab())
        assertFalse(model.cancelMove())
        assertEquals(0, model.undoCount)
        assertEquals(ClockEditorMode.CANVAS_SELECT, model.mode)
    }

    @Test
    fun interactionCommitOnlyRecordsWhenChanged() {
        val model = textModel()
        model.beginInteraction()
        assertFalse(model.endInteraction())
        assertEquals(0, model.undoCount)
        model.beginInteraction()
        model.moveCurrentByHundredths(0, 50)
        assertTrue(model.endInteraction())
        assertEquals(1, model.undoCount)
        assertTrue(model.undo())
        assertEquals(0, model.selectedBlock()!!.fineY)
    }

    @Test
    fun cancelInteractionRestoresTouchDragSnapshot() {
        val model = textModel()
        model.beginInteraction()
        model.setYearSideRaw(6)
        model.moveCurrentByHundredths(100, 100)
        assertTrue(model.cancelInteraction())
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(4, model.selectedBlock()!!.y)
        assertEquals(0, model.selectedBlock()!!.yearSide)
        assertEquals(0, model.undoCount)
    }

    // ---------------------------------------------------------------- blocks: add / duplicate / delete / reorder

    @Test
    fun addBlockKindsMatchLegacyPresets() {
        val model = ClockEditorModel(4, 4)
        model.initialize(emptyList(), IntArray(4), true)
        assertTrue(model.addBlock(0))
        assertEquals("HH:mm", model.selectedBlock()!!.pattern)
        assertEquals(14, model.selectedBlock()!!.size)
        assertEquals(16, model.selectedBlock()!!.widthLimit)
        assertTrue(model.addBlock(4))
        assertEquals("yyyy", model.selectedBlock()!!.pattern)
        assertEquals(model.defaultSide * 5, model.selectedBlock()!!.size)
        assertTrue(model.selectedBlock()!!.split)
        assertEquals(model.defaultSide, model.selectedBlock()!!.yearSide)
        assertTrue(model.addBlock(5))
        assertEquals("yyyy.MM.dd", model.selectedBlock()!!.pattern)
        assertTrue(model.addBlock(6, literalLabel = "Hi there"))
        assertEquals("Hi there", model.selectedBlock()!!.pattern)
        assertTrue(model.selectedBlock()!!.literal)
        assertTrue(model.addBlock(7, metricLabels = listOf("Lux", "Vol", "Bat")))
        assertEquals(1, model.selectedBlock()!!.metric)
        assertEquals("Lux", model.selectedBlock()!!.pattern)
        assertEquals(15, model.selectedBlock()!!.size)
        assertEquals(16, model.selectedBlock()!!.widthLimit)
        assertTrue(model.addBlock(8, metricLabels = listOf("Lux", "Vol", "Bat")))
        assertEquals(2, model.selectedBlock()!!.metric)
        assertTrue(model.addBlock(9, metricLabels = listOf("Lux", "Vol", "Bat")))
        assertEquals(3, model.selectedBlock()!!.metric)
        assertTrue(model.addBlock(10))
        assertEquals("a", model.selectedBlock()!!.pattern)
        assertEquals(14, model.selectedBlock()!!.size)
        assertFalse(model.addBlock(11))
        assertEquals(8, model.blocks.size)
    }

    @Test
    fun duplicateCopiesAllFieldsAndOffsetsByOneSubCell() {
        val model = textModel()
        model.setBlockColor(0xFF112233.toInt())
        model.applyNumeric(ClockEditorRow.SIZE, 30)
        val original = model.selectedBlock()!!.copyState()
        assertTrue(model.duplicateSelected())
        assertEquals(2, model.blocks.size)
        assertEquals(1, model.selected)
        val copy = model.selectedBlock()!!
        assertEquals(original.pattern, copy.pattern)
        assertEquals(original.size, copy.size)
        assertEquals(original.color, copy.color)
        assertEquals(original.weight, copy.weight)
        assertEquals(original.language, copy.language)
        assertEquals(original.x, copy.x)
        assertEquals(50, copy.fineX)
        assertEquals(50, copy.fineY)
        assertEquals(3, model.undoCount) // colour, size and duplicate
        assertTrue(model.undo())
        assertEquals(1, model.blocks.size)
        assertEquals(0, model.selected)
    }

    @Test
    fun duplicateIsRejectedAtSixtyFourBlocks() {
        val model = ClockEditorModel(2, 2)
        val many = List(64) { ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8) }
        model.initialize(many, IntArray(4), true)
        assertFalse(model.duplicateSelected())
        assertEquals(64, model.blocks.size)
        assertEquals(0, model.undoCount)
    }

    @Test
    fun deleteAdjustsSelectionAndAllowsEmptyState() {
        val model = textModel()
        model.addBlock(0)
        model.addBlock(0)
        assertEquals(3, model.blocks.size)
        assertTrue(model.selectBlock(2))
        assertTrue(model.deleteSelected())
        assertEquals(2, model.blocks.size)
        assertEquals(1, model.selected)
        assertTrue(model.selectBlock(0))
        assertTrue(model.deleteSelected())
        assertTrue(model.deleteSelected())
        assertTrue(model.blocks.isEmpty())
        assertEquals(0, model.selected)
        assertFalse(model.deleteSelected())
        assertTrue(model.rows().contains(ClockEditorRow.ADD))
        assertFalse(model.rows().contains(ClockEditorRow.PATTERN))
        assertTrue(model.undo())
        assertEquals(1, model.blocks.size)
    }

    @Test
    fun reorderMovesCurrentBlockAndRespectsBounds() {
        val model = textModel()
        model.addBlock(0)
        model.addBlock(2)
        model.selectBlock(2)
        assertEquals("MM.dd", model.selectedBlock()!!.pattern)
        assertFalse(model.moveSelected(1))
        assertTrue(model.moveSelected(-1))
        assertEquals(1, model.selected)
        assertEquals("MM.dd", model.blocks[1].pattern)
        assertTrue(model.moveSelected(-1))
        assertEquals(0, model.selected)
        assertEquals("MM.dd", model.blocks[0].pattern)
        assertFalse(model.moveSelected(-1))
        assertTrue(model.undo())
        assertEquals(1, model.selected)
        assertTrue(model.undo())
        assertEquals(2, model.selected)
        assertTrue(model.undo())
        assertEquals(2, model.blocks.size)
        assertTrue(model.undo())
        assertEquals(1, model.blocks.size)
        assertFalse(model.undo())
    }

    @Test
    fun blockLimitIsSixtyFourForAddAndDuplicateAndFreedByDelete() {
        val model = ClockEditorModel(2, 2)
        model.initialize(emptyList(), IntArray(4), true)
        repeat(64) { assertTrue(model.addBlock(0)) }
        assertEquals(64, model.blocks.size)
        assertFalse(model.addBlock(0))
        assertFalse(model.duplicateSelected())
        assertEquals(64, model.blocks.size)
        assertTrue(model.deleteSelected())
        assertEquals(63, model.blocks.size)
        assertTrue(model.addBlock(0))
        assertEquals(64, model.blocks.size)
        assertFalse(model.duplicateSelected())
        assertTrue(model.deleteSelected())
        assertEquals(63, model.blocks.size)
        assertTrue(model.selectBlock(0))
        assertTrue(model.duplicateSelected())
        assertEquals(64, model.blocks.size)
    }

    // ---------------------------------------------------------------- presets / alignment / geometry

    @Test
    fun resetAndHorizontalPresetsMatchLegacyClockFormulas() {
        val model = ClockEditorModel(4, 4)
        model.initialize(
            listOf(ClockBlockState("HH:mm", 1, 1, 20, widthLimit = 4)),
            intArrayOf(10, 20, 30, 40), false
        )
        assertTrue(model.resetToDefault())
        assertEquals(1, model.blocks.size)
        val k = 16 / 8
        assertEquals("HH:mm", model.blocks[0].pattern)
        assertEquals(8, model.blocks[0].x)
        assertEquals(8, model.blocks[0].y)
        assertEquals(24 * k, model.blocks[0].size)
        assertEquals(0, model.blocks[0].weight)
        assertEquals(7 * k, model.blocks[0].widthLimit)
        assertTrue(model.padding.all { it == 0 })
        assertFalse(model.magnetic)

        assertTrue(model.applyHorizontalPreset())
        assertEquals(3, model.blocks.size)
        assertEquals("HH:mm", model.blocks[0].pattern)
        assertEquals(2 * k, model.blocks[0].x)
        assertEquals(14 * k, model.blocks[0].size)
        assertEquals(4 * k, model.blocks[0].widthLimit)
        assertEquals("yyyy", model.blocks[1].pattern)
        assertEquals(5 * k, model.blocks[1].x)
        assertEquals(7 * k, model.blocks[1].size)
        assertEquals(1, model.blocks[1].weight)
        assertEquals(2 * k, model.blocks[1].widthLimit)
        assertEquals(model.defaultSide, model.blocks[1].yearSide)
        assertEquals("MM.dd", model.blocks[2].pattern)
        assertEquals(7 * k, model.blocks[2].x)
        assertEquals(6 * k, model.blocks[2].size)
        assertTrue(model.undo())
        assertEquals(1, model.blocks.size)
    }

    @Test
    fun quickAlignUsesProvidedRenderedSizeAndCenterUsesBothAxes() {
        val model = textModel()
        model.sizeProvider = { 8f to 4f }
        assertEquals(1, model.selectedBlock()!!.align)

        model.setSubPosition(0, 0)
        model.setSubPosition(1, 0)
        assertTrue(model.centerCurrent())
        assertEquals(8, model.blockSubX())
        assertEquals(8, model.blockSubY())
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(4, model.selectedBlock()!!.y)

        assertTrue(model.applyChoice(ClockEditorRow.ALIGN_QUICK_H, 0))
        // left anchor centre (4 sub) - half rendered width (4) = flush left
        assertEquals(4, model.blockSubX())
        assertTrue(model.applyChoice(ClockEditorRow.ALIGN_QUICK_H, 2))
        assertEquals(12, model.blockSubX())
        assertTrue(model.applyChoice(ClockEditorRow.ALIGN_QUICK_V, 0))
        assertEquals(2, model.blockSubY())
        assertTrue(model.applyChoice(ClockEditorRow.ALIGN_QUICK_V, 2))
        assertEquals(14, model.blockSubY())
    }

    @Test
    fun centerWithoutSizeProviderUsesAnchorCentre() {
        val model = textModel()
        model.setSubPosition(0, 0)
        model.setSubPosition(1, 0)
        assertTrue(model.centerCurrent())
        assertEquals(8, model.blockSubX())
        assertEquals(8, model.blockSubY())
        assertEquals(4, model.selectedBlock()!!.x)
        assertEquals(4, model.selectedBlock()!!.y)
    }

    @Test
    fun hiddenBlockRefusesAlignAndCentre() {
        val model = textModel()
        model.addBlock(0)
        model.selectBlock(0)
        model.toggleRow(ClockEditorRow.VISIBLE)
        assertFalse(model.selectedBlock()!!.visible)
        val x = model.selectedBlock()!!.x
        assertFalse(model.centerCurrent())
        assertFalse(model.applyChoice(ClockEditorRow.ALIGN_QUICK_H, 0))
        assertEquals(x, model.selectedBlock()!!.x)
    }

    @Test
    fun geometryFieldsValuesRangesAndTransaction() {
        val model = ClockEditorModel(4, 4)
        model.initialize(
            listOf(ClockBlockState("yyyy", 8, 8, 40, split = true, yearSide = 6, widthLimit = 16)),
            IntArray(4), true
        )
        assertEquals(
            listOf(
                ClockEditorGeometry.SUB_X, ClockEditorGeometry.SUB_Y,
                ClockEditorGeometry.FINE_X, ClockEditorGeometry.FINE_Y,
                ClockEditorGeometry.SIZE, ClockEditorGeometry.WIDTH,
                ClockEditorGeometry.YEAR_SIDE, ClockEditorGeometry.OPACITY,
                ClockEditorGeometry.LEADING
            ),
            model.geometryFields()
        )
        assertEquals(16, model.geometryValue(ClockEditorGeometry.SUB_X))
        assertEquals(16, model.geometryValue(ClockEditorGeometry.SUB_Y))
        assertEquals(0..32, model.geometryRange(ClockEditorGeometry.SUB_X))
        assertEquals(3..80, model.geometryRange(ClockEditorGeometry.SIZE))
        assertEquals(2..16, model.geometryRange(ClockEditorGeometry.YEAR_SIDE))

        val before = model.snapshotJson()
        assertTrue(model.setGeometry(ClockEditorGeometry.SUB_X, 20))
        assertEquals(10, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertTrue(model.setGeometry(ClockEditorGeometry.FINE_X, 25))
        assertEquals(25, model.selectedBlock()!!.fineX)
        assertTrue(model.setGeometry(ClockEditorGeometry.SIZE, 999))
        assertEquals(80, model.selectedBlock()!!.size)
        assertTrue(model.setGeometry(ClockEditorGeometry.YEAR_SIDE, 1))
        assertEquals(2, model.selectedBlock()!!.yearSide)
        assertTrue(model.adjustGeometry(ClockEditorGeometry.OPACITY, -5))
        assertEquals(95, model.selectedBlock()!!.opacity)

        assertTrue(model.commitUndoBefore(before))
        assertEquals(1, model.undoCount)
        assertTrue(model.undo())
        assertEquals(8, model.selectedBlock()!!.x)
        assertEquals(0, model.selectedBlock()!!.fineX)
        assertEquals(40, model.selectedBlock()!!.size)
        assertEquals(6, model.selectedBlock()!!.yearSide)
        assertEquals(100, model.selectedBlock()!!.opacity)

        val beforeCancel = model.snapshotJson()
        model.setGeometry(ClockEditorGeometry.SUB_X, 2)
        model.setGeometry(ClockEditorGeometry.FINE_Y, 50)
        assertEquals(2, model.blockSubX())
        assertTrue(model.restore(beforeCancel))
        assertEquals(16, model.blockSubX())
        assertEquals(0, model.selectedBlock()!!.fineY)
    }

    @Test
    fun geometryCommitIsNoOpWhenValueReturnsToOriginal() {
        val model = textModel()
        val before = model.snapshotJson()
        model.setGeometry(ClockEditorGeometry.SUB_X, 12)
        model.setGeometry(ClockEditorGeometry.SUB_X, 8)
        assertFalse(model.commitUndoBefore(before))
        assertEquals(0, model.undoCount)
    }

    @Test
    fun geometryFieldsOmitYearSideForOrdinaryBlocks() {
        val model = textModel()
        val fields = model.geometryFields()
        assertFalse(fields.contains(ClockEditorGeometry.YEAR_SIDE))
        assertTrue(fields.contains(ClockEditorGeometry.SUB_X))
        assertTrue(fields.contains(ClockEditorGeometry.LEADING))
    }

    // ---------------------------------------------------------------- pattern / colour / rows

    @Test
    fun patternValidationMatchesLegacyRules() {
        assertTrue(ClockEditorPatterns.isValid("HH:mm", false))
        assertTrue(ClockEditorPatterns.isValid("yyyy.MM.dd", false))
        assertTrue(ClockEditorPatterns.isValid("EEEE", false))
        assertTrue(ClockEditorPatterns.isValid("'On 'HH:mm", false))
        assertFalse(ClockEditorPatterns.isValid("", false))
        assertFalse(ClockEditorPatterns.isValid("   ", false))
        assertFalse(ClockEditorPatterns.isValid("HH:qq", false))
        assertFalse(ClockEditorPatterns.isValid("a".repeat(129), true))
        assertTrue(ClockEditorPatterns.isValid("a".repeat(128), true))
        assertFalse(ClockEditorPatterns.isValid("", true))
        assertFalse(ClockEditorPatterns.isValid("   ", true))
        assertTrue(ClockEditorPatterns.isValid("H", true))
    }

    @Test
    fun setPatternRejectsInvalidAndKeepsOldValue() {
        val model = textModel()
        assertTrue(model.setPattern("MM.dd HH:mm"))
        assertEquals("MM.dd HH:mm", model.selectedBlock()!!.pattern)
        assertFalse(model.setPattern("HH:qq"))
        assertEquals("MM.dd HH:mm", model.selectedBlock()!!.pattern)
        assertEquals(1, model.undoCount)
        assertTrue(model.setPattern("yyyy"))
        assertEquals(2, model.undoCount)
    }

    @Test
    fun blockColorOverridesAccentSemanticsAndClearsAccent() {
        val model = textModel()
        assertTrue(model.toggleRow(ClockEditorRow.ACCENT))
        assertTrue(model.selectedBlock()!!.accent)
        assertTrue(model.setBlockColor(0xFF336699.toInt()))
        assertEquals(0xFF336699.toInt(), model.selectedBlock()!!.color)
        assertFalse(model.selectedBlock()!!.accent)
        assertTrue(model.toggleRow(ClockEditorRow.ACCENT))
        assertTrue(model.selectedBlock()!!.accent)
        assertTrue(model.setBlockColor(0))
        assertEquals(0, model.selectedBlock()!!.color)
        assertFalse(model.selectedBlock()!!.accent)
    }

    @Test
    fun rowCatalogueCoversEveryLegacyFieldForTextBlocks() {
        val model = textModel()
        val expected = setOf(
            ClockEditorRow.BLOCK_PICKER, ClockEditorRow.MOVE_ELEMENT,
            ClockEditorRow.UNDO, ClockEditorRow.REDO,
            ClockEditorRow.ADD_ELEMENT, ClockEditorRow.RESTORE_DEFAULT_ELEMENTS,
            ClockEditorRow.VISIBLE, ClockEditorRow.ACCENT, ClockEditorRow.COLOR, ClockEditorRow.MAGNETIC,
            ClockEditorRow.ALIGN_QUICK_H, ClockEditorRow.ALIGN_QUICK_V,
            ClockEditorRow.PATTERN,
            ClockEditorRow.DIRECTION, ClockEditorRow.LANGUAGE, ClockEditorRow.FAMILY,
            ClockEditorRow.WEIGHT, ClockEditorRow.ALIGN, ClockEditorRow.SIZE, ClockEditorRow.WIDTH,
            ClockEditorRow.SPACING, ClockEditorRow.OPACITY, ClockEditorRow.LEADING,
            ClockEditorRow.FINE_X, ClockEditorRow.FINE_Y, ClockEditorRow.SPLIT,
            ClockEditorRow.ADD, ClockEditorRow.DUPLICATE, ClockEditorRow.DELETE,
            ClockEditorRow.MOVE_UP, ClockEditorRow.MOVE_DOWN,
            ClockEditorRow.HORIZONTAL, ClockEditorRow.RESET,
            ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
            ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM,
            ClockEditorRow.SAVE, ClockEditorRow.CANCEL
        )
        assertEquals(expected, model.rows().toSet())
        assertEquals(ClockEditorRow.BLOCK_PICKER, model.rows()[0])
        assertEquals(ClockEditorRow.MOVE_ELEMENT, model.rows()[1])
        assertFalse(model.rows().contains(ClockEditorRow.METRIC_KIND))
    }

    @Test
    fun metricRowsKeepMetricControlsAndDropTextOnlyRows() {
        val model = ClockEditorModel(2, 2)
        model.initialize(
            listOf(ClockBlockState("Brightness", 4, 4, 15, widthLimit = 8, metric = 1)),
            IntArray(4), true
        )
        val rows = model.rows()
        assertTrue(rows.contains(ClockEditorRow.METRIC_KIND))
        assertTrue(rows.contains(ClockEditorRow.METRIC_DISPLAY))
        assertTrue(rows.contains(ClockEditorRow.RING_WIDTH))
        assertTrue(rows.contains(ClockEditorRow.FAMILY))
        assertTrue(rows.contains(ClockEditorRow.WEIGHT))
        assertTrue(rows.contains(ClockEditorRow.ALIGN))
        assertTrue(rows.contains(ClockEditorRow.DIRECTION))
        assertTrue(rows.contains(ClockEditorRow.SIZE))
        assertTrue(rows.contains(ClockEditorRow.WIDTH))
        assertTrue(rows.contains(ClockEditorRow.SPACING))
        assertTrue(rows.contains(ClockEditorRow.OPACITY))
        assertTrue(rows.contains(ClockEditorRow.LEADING))
        assertTrue(rows.contains(ClockEditorRow.FINE_X))
        assertTrue(rows.contains(ClockEditorRow.FINE_Y))
        assertFalse(rows.contains(ClockEditorRow.PATTERN))
        assertFalse(rows.contains(ClockEditorRow.LANGUAGE))
        assertFalse(rows.contains(ClockEditorRow.SPLIT))
    }

    @Test
    fun yearBlockRowsExposeLayoutAndSquareSide() {
        val model = ClockEditorModel(4, 4)
        model.initialize(
            listOf(ClockBlockState("yyyy", 8, 8, 40, split = true, yearSide = 6, widthLimit = 16)),
            IntArray(4), true
        )
        val rows = model.rows()
        assertTrue(rows.contains(ClockEditorRow.YEAR_LAYOUT))
        assertTrue(rows.contains(ClockEditorRow.YEAR_SIDE))
        assertFalse(rows.contains(ClockEditorRow.WIDTH))
        assertFalse(rows.contains(ClockEditorRow.SPLIT))

        model.applyChoice(ClockEditorRow.YEAR_LAYOUT, 1)
        val horizontal = model.rows()
        assertTrue(horizontal.contains(ClockEditorRow.YEAR_LAYOUT))
        assertFalse(horizontal.contains(ClockEditorRow.YEAR_SIDE))
        assertTrue(horizontal.contains(ClockEditorRow.WIDTH))
        assertFalse(horizontal.contains(ClockEditorRow.SPLIT))
    }

    @Test
    fun emptyEditorRowsStillOfferAddPresetsPaddingAndSaveCancel() {
        val model = ClockEditorModel(2, 2)
        model.initialize(emptyList(), IntArray(4), true)
        val rows = model.rows()
        assertEquals(ClockEditorRow.BLOCK_PICKER, rows[0])
        assertFalse(rows.contains(ClockEditorRow.MOVE_ELEMENT))
        assertTrue(rows.contains(ClockEditorRow.ADD))
        assertTrue(rows.contains(ClockEditorRow.ADD_ELEMENT))
        assertTrue(rows.contains(ClockEditorRow.RESTORE_DEFAULT_ELEMENTS))
        assertTrue(rows.contains(ClockEditorRow.HORIZONTAL))
        assertTrue(rows.contains(ClockEditorRow.RESET))
        assertTrue(rows.contains(ClockEditorRow.PAD_LEFT))
        assertTrue(rows.contains(ClockEditorRow.SAVE))
        assertTrue(rows.contains(ClockEditorRow.CANCEL))
        assertNull(model.selectedBlock())
        assertFalse(model.duplicateSelected())
        assertFalse(model.deleteSelected())
    }

    @Test
    fun rowClampAfterBlockTypeChangeAndSelectionReset() {
        val model = textModel()
        model.addBlock(7, metricLabels = listOf("L", "V", "B"))
        model.listRow = 30
        model.ensureListRow()
        assertTrue(model.listRow <= model.rows().lastIndex)
        model.addBlock(0)
        model.listRow = 999
        model.ensureListRow()
        assertTrue(model.listRow <= model.rows().lastIndex)
        assertTrue(model.selectRelative(1))
        assertEquals(0, model.listRow)
    }
}
