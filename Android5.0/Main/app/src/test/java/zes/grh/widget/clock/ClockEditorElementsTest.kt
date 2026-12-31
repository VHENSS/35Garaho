package zes.grh.widget.clock

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hide / Add element contract for the Clock Editor: hiding keeps the saved block intact, the Add
 * element list restores hidden blocks and offers missing standard elements, the last visible
 * element can never be hidden, defaults can be restored without losing custom blocks, and the
 * hidden flag survives the JSON/snapshot persistence used by clock preferences and backups.
 */
class ClockEditorElementsTest {
    private val metricLabels = listOf("Brightness", "Volume", "Battery")

    private fun modelOf(
        vararg blocks: ClockBlockState,
        cols: Int = 2,
        rows: Int = 2
    ): ClockEditorModel {
        val model = ClockEditorModel(cols, rows)
        model.initialize(blocks.toList(), IntArray(4), true)
        return model
    }

    private fun textModel(vararg blocks: ClockBlockState): ClockEditorModel =
        modelOf(*blocks.ifEmpty { arrayOf(ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8)) })

    private fun anchorSubX(block: ClockBlockState): Int = block.x * 2 + block.fineX / 50
    private fun anchorSubY(block: ClockBlockState): Int = block.y * 2 + block.fineY / 50

    private fun overlap(a: FloatArray, b: FloatArray): Float {
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0])
        val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        return if (w > 0f && h > 0f) w * h else 0f
    }

    // ---------------------------------------------------------------- hide -> re-add roundtrip

    @Test
    fun hideThenReAddRoundTripKeepsSavedPositionStyleAndHistory() {
        val saved = ClockBlockState(
            pattern = "MM.dd", x = 2, y = 5, size = 22, weight = 3, align = 2,
            spacing = 4, opacity = 70, accent = true, widthLimit = 7, visible = true,
            direction = 4, language = 1, family = 3, leading = 130, fineX = -25, fineY = 40,
            color = 0xFF334455.toInt()
        )
        val model = textModel(ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8), saved)
        model.selectBlock(1)

        assertTrue(model.hideSelectedElement())
        assertEquals(2, model.blocks.size)
        assertFalse(model.blocks[1].visible)
        assertEquals(saved.copy(visible = false), model.blocks[1])
        assertEquals(1, model.visibleElementCount())
        assertEquals(1, model.hiddenElementCount())

        val hidden = model.elementOptions().first()
        assertTrue(hidden.isHidden)
        assertEquals(1, hidden.hiddenBlock)
        assertEquals(ClockElementKind.DATE, hidden.kind)

        assertTrue(model.restoreElement(1))
        assertTrue(model.blocks[1].visible)
        assertEquals(saved, model.blocks[1])
        assertEquals(1, model.selected)
        assertEquals(0, model.hiddenElementCount())

        // Hiding and restoring are each one undoable step and the long history still works.
        assertTrue(model.undo())
        assertFalse(model.blocks[1].visible)
        assertEquals(saved.x, model.blocks[1].x)
        assertEquals(saved.color, model.blocks[1].color)
        assertTrue(model.undo())
        assertTrue(model.blocks[1].visible)
    }

    @Test
    fun hidingTheLastVisibleElementIsRefusedWithoutHistory() {
        val model = textModel()
        assertFalse(model.setElementVisible(0, false))
        assertFalse(model.toggleRow(ClockEditorRow.VISIBLE))
        assertFalse(model.hideSelectedElement())
        assertTrue(model.blocks[0].visible)
        assertEquals(1, model.visibleElementCount())
        assertEquals(0, model.undoCount)

        // Once another element is visible the hide succeeds, and the guard kicks in again at 1.
        assertTrue(model.addElement(ClockElementKind.SECONDS, "text", metricLabels))
        model.selectBlock(0)
        assertTrue(model.hideSelectedElement())
        assertFalse(model.blocks[0].visible)
        assertFalse(model.setElementVisible(1, false))
        assertTrue(model.blocks[1].visible)
        assertEquals(1, model.visibleElementCount())
    }

    @Test
    fun deletingTheLastVisibleBlockPromotesHiddenBlocksInsteadOfBlankingTheCanvas() {
        val model = textModel(
            ClockBlockState("ss", 4, 6, 14, widthLimit = 8, visible = false),
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8)
        )
        model.selectBlock(1)
        assertTrue(model.deleteSelected())
        assertEquals(1, model.blocks.size)
        assertTrue(model.blocks[0].visible)
        assertEquals(0, model.selected)
        assertTrue(model.undo())
        assertEquals(2, model.blocks.size)
        assertFalse(model.blocks[0].visible)
        assertTrue(model.blocks[1].visible)
    }

    @Test
    fun stateMachineHidesShowsAndRefusesTheLastElementWithPrompt() {
        val model = textModel(
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8),
            ClockBlockState("ss", 4, 6, 14, widthLimit = 8)
        )
        val state = ClockEditorStateMachine(model)
        val toasts = ArrayList<ClockEditorToast>()
        val effects = ArrayList<ClockEditorEffect>()
        state.onToast = { toasts.add(it) }
        state.onEffect = { effects.add(it) }

        model.selectBlock(1)
        assertTrue(state.toggleVisibility())
        assertTrue(toasts.contains(ClockEditorToast.ELEMENT_HIDDEN))
        assertFalse(model.blocks[1].visible)
        assertTrue(state.toggleVisibility())
        assertTrue(toasts.contains(ClockEditorToast.ELEMENT_RESTORED))
        assertTrue(model.blocks[1].visible)

        // The VISIBLE row offers closing via right softkey / block menu actions.
        model.selectBlock(1)
        model.enterList(0)
        while (model.currentRow() != ClockEditorRow.VISIBLE) state.dispatch(ClockEditorKey.DOWN)
        toasts.clear()
        state.dispatch(ClockEditorKey.RIGHT)
        assertFalse(model.blocks[1].visible)
        assertTrue(toasts.contains(ClockEditorToast.ELEMENT_HIDDEN))

        // Add element / restore default rows open their dedicated keypad lists.
        val addRow = model.rows().indexOf(ClockEditorRow.ADD_ELEMENT)
        model.enterList(addRow)
        assertTrue(state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_ELEMENT_PICKER, effects.last())
        val restoreRow = model.rows().indexOf(ClockEditorRow.RESTORE_DEFAULT_ELEMENTS)
        model.enterList(restoreRow)
        assertTrue(state.dispatch(ClockEditorKey.OK))
        assertEquals(ClockEditorEffect.OPEN_CONFIRM_RESTORE_ELEMENTS, effects.last())

        // Hiding the only remaining visible element reports LAST_VISIBLE and changes nothing.
        model.selectBlock(0)
        model.enterList(0)
        while (model.currentRow() != ClockEditorRow.VISIBLE) state.dispatch(ClockEditorKey.DOWN)
        toasts.clear()
        assertTrue(state.dispatch(ClockEditorKey.RIGHT))
        assertTrue(toasts.contains(ClockEditorToast.LAST_VISIBLE))
        assertTrue(model.blocks[0].visible)
        assertEquals(1, model.visibleElementCount())
    }

    @Test
    fun stateMachineRestoresAddsAndRestoresDefaultsWithToasts() {
        val model = textModel(
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8),
            ClockBlockState("ss", 4, 6, 14, widthLimit = 8)
        )
        val state = ClockEditorStateMachine(model)
        val toasts = ArrayList<ClockEditorToast>()
        state.onToast = { toasts.add(it) }

        model.selectBlock(1)
        assertTrue(state.toggleVisibility())
        toasts.clear()
        assertTrue(state.restoreElement(1))
        assertEquals(1, model.selected)
        assertTrue(toasts.contains(ClockEditorToast.ELEMENT_RESTORED))
        assertFalse(state.restoreElement(1))

        toasts.clear()
        assertTrue(state.addElement(ClockElementKind.AMPM, "text", metricLabels))
        assertTrue(toasts.contains(ClockEditorToast.ELEMENT_ADDED))
        assertEquals("a", model.blocks.last().pattern)

        toasts.clear()
        assertTrue(state.confirmRestoreDefaultElements())
        assertTrue(toasts.contains(ClockEditorToast.DEFAULTS_RESTORED))
        assertEquals(1, model.visibleElementCount())
        assertEquals("HH:mm", model.blocks.first { it.visible }.pattern)
        toasts.clear()
        assertFalse(state.confirmRestoreDefaultElements())
        assertTrue(toasts.contains(ClockEditorToast.DEFAULTS_UNCHANGED))
    }

    // ---------------------------------------------------------------- Add element list

    @Test
    fun elementOptionsListHiddenBlocksFirstThenMissingStandardKinds() {
        val model = modelOf(
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8),
            ClockBlockState("EEEE", 4, 5, 14, widthLimit = 8, visible = false),
            ClockBlockState("HH:mm:ss", 4, 6, 14, widthLimit = 8)
        )
        val options = model.elementOptions()
        val hidden = options.takeWhile { it.isHidden }
        assertEquals(1, hidden.size)
        assertEquals(1, hidden[0].hiddenBlock)
        assertEquals(ClockElementKind.WEEKDAY, hidden[0].kind)

        val available = options.filter { !it.isHidden }.mapNotNull { it.kind }
        assertFalse(available.contains(ClockElementKind.TIME))
        assertFalse(available.contains(ClockElementKind.WEEKDAY))
        assertTrue(available.contains(ClockElementKind.SECONDS))
        assertTrue(available.contains(ClockElementKind.AMPM))
        assertTrue(available.contains(ClockElementKind.CUSTOM))
        assertTrue(available.containsAll(listOf(
            ClockElementKind.BRIGHTNESS, ClockElementKind.VOLUME, ClockElementKind.BATTERY
        )))
        assertEquals(available.sortedBy { it.ordinal }, available)

        // A custom pattern block is not a standard kind, so it is still restorable by pattern.
        model.blocks[2].visible = false
        val customHidden = model.elementOptions().first { it.hiddenBlock == 2 }
        assertEquals(null, customHidden.kind)
    }

    @Test
    fun addingEveryElementKindCreatesItsPresetAndAmpmSupportsTheMarker() {
        val model = ClockEditorModel(4, 4)
        model.initialize(emptyList(), IntArray(4), true)
        for (kind in ClockElementKind.entries) {
            assertTrue(kind.toString(), model.addElement(kind, "Hi", metricLabels))
        }
        assertEquals(ClockElementKind.entries.size, model.blocks.size)
        assertEquals("HH:mm", model.blocks[ClockElementKind.TIME.ordinal].pattern)
        assertEquals("ss", model.blocks[ClockElementKind.SECONDS.ordinal].pattern)
        assertEquals("a", model.blocks[ClockElementKind.AMPM.ordinal].pattern)
        assertEquals("MM.dd", model.blocks[ClockElementKind.DATE.ordinal].pattern)
        assertEquals("EEEE", model.blocks[ClockElementKind.WEEKDAY.ordinal].pattern)
        assertEquals("yyyy", model.blocks[ClockElementKind.YEAR.ordinal].pattern)
        assertEquals("yyyy.MM.dd", model.blocks[ClockElementKind.FULL_DATE.ordinal].pattern)
        assertEquals("Hi", model.blocks[ClockElementKind.CUSTOM.ordinal].pattern)
        assertTrue(model.blocks[ClockElementKind.CUSTOM.ordinal].literal)
        assertEquals(1, model.blocks[ClockElementKind.BRIGHTNESS.ordinal].metric)
        assertEquals(2, model.blocks[ClockElementKind.VOLUME.ordinal].metric)
        assertEquals(3, model.blocks[ClockElementKind.BATTERY.ordinal].metric)
        for (block in model.blocks) {
            assertTrue(block.visible)
            assertTrue(block.x in 0..model.gx)
            assertTrue(block.y in 0..model.gy)
        }
        assertTrue(model.elementOptions().isEmpty())
    }

    // ---------------------------------------------------------------- placement / reflow

    @Test
    fun addElementPlacesIntoFreeCanvasAreaAndClampsInsideTheSpan() {
        val model = ClockEditorModel(4, 2)
        model.initialize(
            listOf(ClockBlockState("HH:mm", 8, 4, 14, widthLimit = 16)), IntArray(4), true
        )
        // Pretend the existing time block occupies the complete top half of the 32x16 sub-grid.
        model.boundsProvider = { index -> if (index == 0) floatArrayOf(0f, 0f, 32f, 8f) else null }
        assertTrue(model.addElement(ClockElementKind.SECONDS, "Hi", metricLabels))
        val added = model.blocks.last()
        val box = ClockElementLayout.boxOf(added, model.subCols, model.subRows)
        assertEquals(0f, overlap(box, floatArrayOf(0f, 0f, 32f, 8f)), 0.0001f)
        assertTrue("placed below the occupied half", box[1] >= 8f)
        assertTrue(box[0] >= -0.001f && box[2] <= model.subCols + 0.001f)
        assertTrue(box[1] >= -0.001f && box[3] <= model.subRows + 0.001f)
    }

    @Test
    fun freshElementDefaultsToTheCanvasCentreWhenNothingIsOccupied() {
        val model = ClockEditorModel(4, 4)
        model.initialize(emptyList(), IntArray(4), true)
        assertTrue(model.addElement(ClockElementKind.AMPM, "Hi", metricLabels))
        val block = model.blocks[0]
        assertEquals(16, anchorSubX(block))
        assertEquals(16, anchorSubY(block))
        assertEquals(16, model.gx)
        assertEquals(16, model.gy)
    }

    @Test
    fun placementStaysInsideEveryGridSpanIncludingNarrowOneByOne() {
        val spans = listOf(1 to 1, 2 to 2, 4 to 2, 2 to 4, 4 to 4)
        for ((cols, rows) in spans) {
            val model = ClockEditorModel(cols, rows)
            model.initialize(
                listOf(ClockBlockState("HH:mm", cols * 2, rows * 2, 14, widthLimit = cols * 4)),
                IntArray(4), true
            )
            assertTrue("add on $cols x $rows", model.addElement(ClockElementKind.AMPM, "Hi", metricLabels))
            val block = model.blocks.last()
            assertTrue("x in $cols x $rows", block.x in 0..model.gx && block.fineX in 0..99)
            assertTrue("y in $cols x $rows", block.y in 0..model.gy && block.fineY in 0..99)
            val box = ClockElementLayout.boxOf(block, model.subCols, model.subRows)
            assertTrue("left in $cols x $rows", box[0] >= -0.001f)
            assertTrue("right in $cols x $rows", box[2] <= model.subCols + 0.001f)
            assertTrue("top in $cols x $rows", box[1] >= -0.001f)
            assertTrue("bottom in $cols x $rows", box[3] <= model.subRows + 0.001f)
        }
    }

    @Test
    fun estimatedBoxesAndPlacementClampAtTinyAndTallSpans() {
        val one = ClockElementLayout.estimatedSize(ClockBlockState("HH:mm", 2, 2, 24, widthLimit = 4), 8, 8)
        assertTrue(one[0] <= 8f)
        assertTrue(one[1] <= 8f)
        val (x, y) = ClockElementLayout.place(8, 8, 20f, 20f, emptyList())
        assertEquals(4, x)
        assertEquals(4, y)
        val tall = ClockElementLayout.estimatedSize(
            ClockBlockState("HH:mm", 4, 4, 80, widthLimit = 8), 8, 8
        )
        assertTrue(tall[0] <= 8f && tall[1] <= 8f)
    }

    // ---------------------------------------------------------------- default restore

    @Test
    fun restoreDefaultElementsShowsOnlyTheDefaultAndKeepsHiddenBlocksAndStyles() {
        val custom = ClockBlockState("ss", 2, 2, 20, weight = 4, opacity = 55, accent = true)
        val model = modelOf(
            ClockBlockState("HH:mm", 4, 4, 20, weight = 0, widthLimit = 7, visible = false),
            custom,
            ClockBlockState("MM.dd", 6, 2, 16, widthLimit = 8)
        )
        model.selectBlock(2)

        assertTrue(model.restoreDefaultElements())
        assertTrue(model.blocks[0].visible)
        assertFalse(model.blocks[1].visible)
        assertFalse(model.blocks[2].visible)
        assertEquals(3, model.blocks.size)
        assertEquals(custom.copy(visible = false), model.blocks[1])
        assertEquals(4, model.blocks[0].x)
        assertEquals(0, model.selected)

        assertTrue(model.undo())
        assertFalse(model.blocks[0].visible)
        assertTrue(model.blocks[1].visible)
        assertTrue(model.blocks[2].visible)
    }

    @Test
    fun restoreDefaultElementsAddsTheDefaultBlockWhenItWasDeleted() {
        val model = modelOf(
            ClockBlockState("ss", 4, 4, 14, widthLimit = 8),
            ClockBlockState("EEEE", 2, 2, 14, widthLimit = 8)
        )
        assertTrue(model.restoreDefaultElements())
        assertEquals(3, model.blocks.size)
        val time = model.blocks.last()
        assertEquals("HH:mm", time.pattern)
        assertTrue(time.visible)
        assertEquals(24, time.size)
        assertFalse(model.blocks[0].visible)
        assertFalse(model.blocks[1].visible)
        assertTrue(time.x in 0..model.gx)
        assertTrue(time.y in 0..model.gy)
    }

    @Test
    fun restoreDefaultElementsIsANoOpWhenAlreadyDefault() {
        val model = textModel()
        assertFalse(model.restoreDefaultElements())
        assertEquals(0, model.undoCount)
        assertTrue(model.blocks[0].visible)
    }

    @Test
    fun defaultAndHorizontalPresetsGiveVisibleSizesOnNarrowSpans() {
        for ((cols, rows) in listOf(1 to 1, 2 to 2, 4 to 2)) {
            val model = ClockEditorModel(cols, rows)
            model.initialize(emptyList(), IntArray(4), true)
            assertTrue(model.resetToDefault())
            assertTrue("size on $cols x $rows", model.blocks[0].size >= 3)
            assertTrue(model.blocks[0].widthLimit >= 1)
            assertTrue(model.applyHorizontalPreset())
            assertEquals(3, model.blocks.size)
            assertTrue(model.blocks.all { it.size >= 3 && it.widthLimit >= 1 })
            assertTrue(model.blocks.all { it.x in 0..model.gx && it.y in 0..model.gy })
        }
    }

    // ---------------------------------------------------------------- persistence / compatibility

    @Test
    fun snapshotJsonRoundTripPreservesHiddenBlocksAndTheirRestoreEntry() {
        val model = textModel(
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8),
            ClockBlockState("ss", 4, 5, 14, widthLimit = 8, fineX = 25)
        )
        model.selectBlock(1)
        assertTrue(model.hideSelectedElement())
        val snapshot = model.snapshotJson()

        val restored = ClockEditorModel(2, 2)
        restored.initialize(emptyList(), IntArray(4), true)
        assertTrue(restored.restore(snapshot))
        assertEquals(2, restored.blocks.size)
        assertFalse(restored.blocks[1].visible)
        assertEquals(25, restored.blocks[1].fineX)
        val hidden = restored.elementOptions().first()
        assertEquals(1, hidden.hiddenBlock)
        assertEquals(ClockElementKind.SECONDS, hidden.kind)
        assertTrue(restored.restoreElement(1))
        assertTrue(restored.blocks[1].visible)
        assertEquals(25, restored.blocks[1].fineX)
    }

    @Test
    fun legacyOrBackupStateWithEveryBlockHiddenNeverLeavesTheCanvasBlank() {
        val allHidden = listOf(
            ClockBlockState("HH:mm", 4, 4, 14, widthLimit = 8, visible = false),
            ClockBlockState("ss", 4, 5, 14, widthLimit = 8, visible = false)
        )
        val model = ClockEditorModel(2, 2)
        model.initialize(allHidden, IntArray(4), true)
        assertTrue(model.blocks[0].visible)
        assertEquals(1, model.visibleElementCount())
        assertEquals(0, model.selected)

        val snapshot = JSONObject()
            .put("blocks", org.json.JSONArray()
                .put(JSONObject().put("pattern", "HH:mm").put("visible", false))
                .put(JSONObject().put("pattern", "ss").put("visible", false)))
            .put("padding", org.json.JSONArray().put(0).put(0).put(0).put(0))
            .put("selected", 1)
            .put("magnetic", true)
            .toString()
        assertTrue(model.restore(snapshot))
        assertEquals(1, model.visibleElementCount())
        assertTrue(model.blocks[0].visible)
        assertEquals(0, model.selected)
    }

    @Test
    fun legacyClockJsonWithoutVisibleStaysVisibleAndHiddenFlagRoundTrips() {
        val legacy = JSONObject("""{"pattern":"HH:mm","x":4,"y":4,"size":14,"width":7}""")
        assertTrue(ClockBlockState.fromJson(legacy, 8, 8, 3).visible)

        val hidden = JSONObject(
            """{"pattern":"ss","x":4,"y":6,"size":14,"visible":false,"fineX":25,"color":-15654349}"""
        )
        val state = ClockBlockState.fromJson(hidden, 8, 8, 3)
        assertFalse(state.visible)
        assertEquals(25, state.fineX)
        assertEquals(0xFF112233.toInt(), state.color)
        assertEquals(state, ClockBlockState.fromJson(state.toJson(), 8, 8, 3))
    }

    @Test
    fun persistedClockJsonArrayRoundTripKeepsHiddenElementsAndTheirState() {
        val model = textModel(
            ClockBlockState("HH:mm", 4, 4, 20, weight = 0, widthLimit = 7, fineX = 25),
            ClockBlockState(
                "MM.dd", 2, 6, 18, weight = 3, align = 2, opacity = 60,
                accent = true, widthLimit = 5, fineY = -30, color = 0xFF445566.toInt(),
                visible = false
            )
        )
        // This is the exact JSONArray the clock writes to widgets.clock.<cols>x<rows>.
        val persisted = org.json.JSONArray()
        for (block in model.blocks) persisted.put(block.toJson())
        val loaded = ArrayList<ClockBlockState>()
        for (i in 0 until persisted.length()) {
            loaded.add(
                ClockBlockState.fromJson(persisted.getJSONObject(i), model.gx, model.gy, model.defaultSide)
            )
        }
        assertEquals(model.blocks, loaded)
        assertTrue(loaded[0].visible)
        assertFalse(loaded[1].visible)
        assertEquals(0xFF445566.toInt(), loaded[1].color)
        assertEquals(-30, loaded[1].fineY)
        assertEquals(ClockElementKind.DATE, loaded[1].let { ClockElementKind.forBlock(it) })
    }

    @Test
    fun elementKindsClassifyExistingBlocksForAvailability() {
        assertEquals(ClockElementKind.TIME, ClockElementKind.forBlock(ClockBlockState("HH:mm", 0, 0, 14)))
        assertEquals(ClockElementKind.SECONDS, ClockElementKind.forBlock(ClockBlockState("ss", 0, 0, 14)))
        assertEquals(ClockElementKind.AMPM, ClockElementKind.forBlock(ClockBlockState("a", 0, 0, 14)))
        assertEquals(ClockElementKind.DATE, ClockElementKind.forBlock(ClockBlockState("MM.dd", 0, 0, 14)))
        assertEquals(ClockElementKind.WEEKDAY, ClockElementKind.forBlock(ClockBlockState("EEEE", 0, 0, 14)))
        assertEquals(ClockElementKind.YEAR, ClockElementKind.forBlock(ClockBlockState("yyyy", 0, 0, 14)))
        assertEquals(
            ClockElementKind.FULL_DATE,
            ClockElementKind.forBlock(ClockBlockState("yyyy.MM.dd", 0, 0, 14))
        )
        assertEquals(
            ClockElementKind.CUSTOM,
            ClockElementKind.forBlock(ClockBlockState("Hello", 0, 0, 14, literal = true))
        )
        assertEquals(
            ClockElementKind.BATTERY,
            ClockElementKind.forBlock(ClockBlockState("Battery", 0, 0, 14, metric = 3))
        )
        assertEquals(null, ClockElementKind.forBlock(ClockBlockState("HH:mm:ss", 0, 0, 14)))
        assertNotNull(ClockElementKind.entries.firstOrNull { it.addKind == 10 })
    }
}
