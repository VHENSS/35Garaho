package zes.grh.core.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.garaho.DrawerAnimStyle
import zes.grh.garaho.DrawerPrefs

/**
 * Pure-JVM contract of the physical-keypad MotionDialog model:
 * full 0..lastIndex traversal, wrap, left/right edits, exact numeric entry,
 * linkage, save persistence and cancel rollback.
 */
class MotionDialogModelTest {
    private val defaultOrder = listOf(
        MotionRowId.ALL_OFF,
        MotionRowId.OPEN_ENABLED,
        MotionRowId.CLOSE_ENABLED,
        MotionRowId.OPEN_ENGINE_MODE,
        MotionRowId.CLOSE_ENGINE_MODE,
        MotionRowId.UNLOCK_ENABLED,
        MotionRowId.EDIT_ENABLED,
        MotionRowId.CUSTOM_CURVE,
        MotionRowId.CURVE_PRESET,
        MotionRowId.OPEN_DURATION,
        MotionRowId.CLOSE_DURATION,
        MotionRowId.RADIUS,
        MotionRowId.KEEP_CONSTANT_RADIUS,
        MotionRowId.MASK_ICON_SIZE,
        MotionRowId.DRAWER_MASK_ICON_SIZE,
        MotionRowId.SHOW_ICON_OPEN,
        MotionRowId.SHOW_ICON_CLOSE,
        MotionRowId.MASK_DURATION,
        MotionRowId.MASK_COLOR,
        MotionRowId.MASK_EXIT_STYLE,
        MotionRowId.MASK_EXIT_DURATION,
        MotionRowId.MASK_EXIT_STATUS,
        MotionRowId.OPEN_STYLE,
        MotionRowId.OPEN_TILE_FADE,
        MotionRowId.CLOSE_STYLE,
        MotionRowId.FOLLOW_MODE,
        MotionRowId.CLOSE_TILE_FADE,
        MotionRowId.NONHOME_OPEN,
        MotionRowId.NONHOME_CLOSE,
        MotionRowId.DRAWER_DIM,
        MotionRowId.DRAWER_OPEN_STYLE,
        MotionRowId.DRAWER_CLOSE_STYLE,
        MotionRowId.ENTRANCE_STYLE,
        MotionRowId.RESET
    )

    private val masterIds = setOf(
        MotionRowId.ALL_OFF,
        MotionRowId.OPEN_ENABLED,
        MotionRowId.CLOSE_ENABLED,
        MotionRowId.UNLOCK_ENABLED,
        MotionRowId.EDIT_ENABLED
    )

    private val toggleIds = listOf(
        MotionRowId.ALL_OFF,
        MotionRowId.OPEN_ENABLED,
        MotionRowId.CLOSE_ENABLED,
        MotionRowId.UNLOCK_ENABLED,
        MotionRowId.EDIT_ENABLED,
        MotionRowId.CUSTOM_CURVE,
        MotionRowId.KEEP_CONSTANT_RADIUS,
        MotionRowId.SHOW_ICON_OPEN,
        MotionRowId.SHOW_ICON_CLOSE,
        MotionRowId.OPEN_TILE_FADE,
        MotionRowId.CLOSE_TILE_FADE,
        MotionRowId.DRAWER_DIM
    )

    private val numericIds = listOf(
        MotionRowId.OPEN_DURATION,
        MotionRowId.CLOSE_DURATION,
        MotionRowId.RADIUS,
        MotionRowId.MASK_ICON_SIZE,
        MotionRowId.DRAWER_MASK_ICON_SIZE,
        MotionRowId.MASK_DURATION,
        MotionRowId.MASK_EXIT_DURATION
    )

    @Test
    fun allThirtyFourRowsAreVisibleAtDefaultsInStableOrder() {
        val model = MotionListModel(MotionValues())
        assertEquals(34, MotionRowId.values().size)
        assertEquals(34, defaultOrder.size)
        assertEquals(defaultOrder, MotionRowId.values().toList())
        assertEquals(defaultOrder, model.rows.map { it.id })
        assertEquals(34, model.rows.size)
        assertTrue(model.rows.all { it.enabled })
        assertEquals(MotionRowId.ALL_OFF, model.selectedId)
        assertEquals(0, model.selectedIndex)
    }

    @Test
    fun defaultsMatchFreshMotionSpecAndBaselineBounds() {
        val prefs = MotionDialogMemoryPrefs()
        val spec = MotionSpec(prefs)
        // New factory defaults: master switches ON + Native Animation engine; MotionValues() is the
        // baseline MASK snapshot used by the legacy mask-row tests below.
        assertEquals(
            MotionValues(
                openEngineMode = NativeMotionPolicy.MODE_NATIVE,
                closeEngineMode = NativeMotionPolicy.MODE_NATIVE,
                unlocked = false
            ),
            MotionValues.fromSpec(spec, false)
        )

        MotionValues().writeTo(spec)
        spec.save(prefs)
        assertEquals(MotionValues(), currentMotionValues(prefs))

        assertEquals(MOTION_STYLE_COUNT, MotionStyle.ALL.size)
        assertEquals(MOTION_PRESET_COUNT, MotionSpec.presets.size)
        assertEquals(2, MOTION_FOLLOW_MODE_COUNT)
        assertEquals(3, MOTION_ENTRANCE_COUNT)
        assertEquals(5, MOTION_NONHOME_OPTION_COUNT)
        assertEquals(5, NonHomeAppAnim.values().size)
        assertEquals(listOf(0, 1, 2, 3, 4), NonHomeAppAnim.openOptions.map { it.id })
        assertEquals(listOf(1, 0, 2, 3, 4), NonHomeAppAnim.closeOptions.map { it.id })
        assertEquals(listOf(0, 1, 2, 3, 4), motionNonHomeOptions(MotionRowId.NONHOME_OPEN)!!.map { it.id })
        assertEquals(listOf(1, 0, 2, 3, 4), motionNonHomeOptions(MotionRowId.NONHOME_CLOSE)!!.map { it.id })
        assertNull(motionNonHomeOptions(MotionRowId.OPEN_STYLE))
        assertEquals(0, MotionValues().nonHomeOpen)
        assertEquals(1, MotionValues().nonHomeClose)
        assertEquals(4, DrawerAnimStyle.values().size)
        assertEquals(4, MOTION_DRAWER_STYLE_COUNT)
        assertEquals(listOf(0, 1, 2, 3), DrawerAnimStyle.openOptions.map { it.id })
        assertEquals(listOf(1, 0, 2, 3), DrawerAnimStyle.closeOptions.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), motionDrawerOptions(MotionRowId.DRAWER_OPEN_STYLE)!!.map { it.id })
        assertEquals(listOf(1, 0, 2, 3), motionDrawerOptions(MotionRowId.DRAWER_CLOSE_STYLE)!!.map { it.id })
        assertNull(motionDrawerOptions(MotionRowId.DRAWER_DIM))
        assertEquals(6, MOTION_MASK_EXIT_STYLE_COUNT)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), motionMaskExitOptions().map { it.id })
        assertEquals(6, MaskExitStyle.options.size)
        assertEquals(MaskExitPolicy.DEFAULT_STYLE, MotionValues().maskExitStyle)
        assertEquals(MaskExitPolicy.DEFAULT_DURATION, MotionValues().maskExitDurationMs)
        assertEquals(0, MotionValues().drawerOpenStyle)
        assertEquals(1, MotionValues().drawerCloseStyle)
        assertEquals(80..800, MOTION_MASK_EXIT_DURATION_RANGE)
        assertEquals(MOTION_MASK_EXIT_DURATION_RANGE, motionNumberRange(MotionRowId.MASK_EXIT_DURATION))
        assertEquals(20, motionNumberStep(MotionRowId.MASK_EXIT_DURATION, 0))
        assertEquals(20, motionNumberStep(MotionRowId.MASK_EXIT_DURATION, 30))
        assertEquals(100..2000, MOTION_DURATION_RANGE)
        assertEquals(0..48, MOTION_RADIUS_RANGE)
        assertEquals(32..128, MOTION_MASK_ICON_RANGE)
        assertEquals(0..MotionSpec.MAX_MASK_DURATION_MS, MOTION_MASK_DURATION_RANGE)
        assertEquals(MOTION_DURATION_RANGE, motionNumberRange(MotionRowId.OPEN_DURATION))
        assertEquals(MOTION_DURATION_RANGE, motionNumberRange(MotionRowId.CLOSE_DURATION))
        assertEquals(MOTION_RADIUS_RANGE, motionNumberRange(MotionRowId.RADIUS))
        assertEquals(MOTION_MASK_ICON_RANGE, motionNumberRange(MotionRowId.MASK_ICON_SIZE))
        assertEquals(MOTION_MASK_ICON_RANGE, motionNumberRange(MotionRowId.DRAWER_MASK_ICON_SIZE))
        assertEquals(MOTION_MASK_DURATION_RANGE, motionNumberRange(MotionRowId.MASK_DURATION))
        assertNull(motionNumberRange(MotionRowId.OPEN_STYLE))
    }

    @Test
    fun dpadTraversalVisitsZeroToLastIndexAndWrapsInBothDirections() {
        val model = MotionListModel(MotionValues())
        val count = model.rows.size
        assertEquals(34, count)

        val visited = mutableListOf<MotionRowId>()
        repeat(count) {
            visited += model.selectedId
            assertTrue(model.move(1))
        }
        assertEquals(defaultOrder, visited)
        assertEquals(0, model.selectedIndex)
        assertEquals(MotionRowId.ALL_OFF, model.selectedId)

        assertTrue(model.move(-1))
        assertEquals(count - 1, model.selectedIndex)
        assertEquals(MotionRowId.RESET, model.selectedId)
        assertTrue(model.move(1))
        assertEquals(0, model.selectedIndex)
        assertEquals(MotionRowId.ALL_OFF, model.selectedId)
        assertFalse(model.move(0))

        // Every starting offset can reach every row: nothing is skipped or trapped.
        for (start in 0 until count) {
            assertTrue(model.select(model.rows[start].id))
            val seen = mutableListOf<MotionRowId>()
            repeat(count) {
                seen += model.selectedId
                model.move(1)
            }
            assertEquals(defaultOrder.size, seen.size)
            assertEquals(defaultOrder.toSet(), seen.toSet())
            assertEquals(start, model.selectedIndex)
        }
    }

    @Test
    fun everyToggleFlipsWithLeftRightAndOk() {
        for (id in toggleIds) {
            val model = MotionListModel(MotionValues())
            assertTrue("row $id must be selectable", model.select(id))
            val before = model.values
            assertTrue("row $id should flip", model.adjust(1))
            assertNotEquals(before, model.values)
            assertTrue(model.adjust(-1))
            assertEquals(before, model.values)
            assertTrue(model.adjust(-1))
            assertNotEquals(before, model.values)
            assertTrue(model.adjust(1))
            assertEquals(before, model.values)
            assertEquals(MotionActivation.CHANGED, model.activate())
            assertNotEquals(before, model.values)
            assertEquals(MotionActivation.CHANGED, model.activate())
            assertEquals(before, model.values)
        }
    }

    @Test
    fun choiceRowsWrapBothWaysAndPresetActivatesTheCurveOverride() {
        val styles = MotionListModel(MotionValues())
        assertTrue(styles.select(MotionRowId.OPEN_STYLE))
        assertEquals(5, styles.values.openStyle)
        val seen = mutableListOf<Int>()
        repeat(MOTION_STYLE_COUNT) {
            seen += styles.values.openStyle
            assertTrue(styles.adjust(1))
        }
        assertEquals(listOf(5, 0, 1, 2, 3, 4), seen)
        assertEquals(5, styles.values.openStyle)
        assertTrue(styles.adjust(-1))
        assertEquals(4, styles.values.openStyle)
        assertEquals(MotionActivation.CHANGED, styles.activate())
        assertEquals(5, styles.values.openStyle)

        val close = MotionListModel(MotionValues())
        assertTrue(close.select(MotionRowId.CLOSE_STYLE))
        assertTrue(close.adjust(1))
        assertEquals(0, close.values.closeStyle)
        assertTrue(close.adjust(-1))
        assertEquals(5, close.values.closeStyle)

        val follow = MotionListModel(MotionValues())
        assertTrue(follow.select(MotionRowId.FOLLOW_MODE))
        assertEquals(0, follow.values.followMode)
        assertTrue(follow.adjust(-1))
        assertEquals(1, follow.values.followMode)
        assertTrue(follow.adjust(-1))
        assertEquals(0, follow.values.followMode)
        assertTrue(follow.adjust(1))
        assertEquals(1, follow.values.followMode)

        val entrance = MotionListModel(MotionValues())
        assertTrue(entrance.select(MotionRowId.ENTRANCE_STYLE))
        assertEquals(0, entrance.values.entrance)
        assertTrue(entrance.adjust(-1))
        assertEquals(2, entrance.values.entrance)
        assertTrue(entrance.adjust(1))
        assertEquals(0, entrance.values.entrance)
        assertTrue(entrance.adjust(1))
        assertEquals(1, entrance.values.entrance)

        val preset = MotionListModel(MotionValues())
        assertTrue(preset.select(MotionRowId.CURVE_PRESET))
        assertEquals(2, preset.values.preset)
        assertFalse(preset.values.customCurve)
        assertTrue(preset.adjust(-1))
        assertEquals(1, preset.values.preset)
        assertTrue("choosing a preset must enable the custom curve override", preset.values.customCurve)
        assertTrue(preset.adjust(-1))
        assertEquals(0, preset.values.preset)
        assertTrue(preset.adjust(-1))
        assertEquals(8, preset.values.preset)
        assertTrue(preset.adjust(1))
        assertEquals(0, preset.values.preset)
        assertEquals(MotionActivation.CHANGED, preset.activate())
        assertEquals(1, preset.values.preset)

        // Non-Home app styles: 5 options, open order [0,1,2,3,4], close order [1,0,2,3,4].
        val nonHomeOpen = MotionListModel(MotionValues())
        assertTrue(nonHomeOpen.select(MotionRowId.NONHOME_OPEN))
        assertEquals(0, nonHomeOpen.values.nonHomeOpen)
        val openSeen = mutableListOf<Int>()
        repeat(MOTION_NONHOME_OPTION_COUNT) {
            openSeen += nonHomeOpen.values.nonHomeOpen
            assertTrue(nonHomeOpen.adjust(1))
        }
        assertEquals(listOf(0, 1, 2, 3, 4), openSeen)
        assertEquals(0, nonHomeOpen.values.nonHomeOpen)
        assertTrue(nonHomeOpen.adjust(-1))
        assertEquals(4, nonHomeOpen.values.nonHomeOpen)
        assertEquals(MotionActivation.CHANGED, nonHomeOpen.activate())
        assertEquals(0, nonHomeOpen.values.nonHomeOpen)
        assertTrue(nonHomeOpen.adjust(-1))
        assertTrue(nonHomeOpen.adjust(-1))
        assertEquals(3, nonHomeOpen.values.nonHomeOpen)

        val nonHomeClose = MotionListModel(MotionValues())
        assertTrue(nonHomeClose.select(MotionRowId.NONHOME_CLOSE))
        assertEquals(1, nonHomeClose.values.nonHomeClose)
        val closeSeen = mutableListOf<Int>()
        repeat(MOTION_NONHOME_OPTION_COUNT) {
            closeSeen += nonHomeClose.values.nonHomeClose
            assertTrue(nonHomeClose.adjust(1))
        }
        assertEquals(listOf(1, 0, 2, 3, 4), closeSeen)
        assertEquals(1, nonHomeClose.values.nonHomeClose)
        assertTrue(nonHomeClose.adjust(-1))
        assertEquals(4, nonHomeClose.values.nonHomeClose)
        assertEquals(MotionActivation.CHANGED, nonHomeClose.activate())
        assertEquals(1, nonHomeClose.values.nonHomeClose)
        assertTrue(nonHomeClose.adjust(-1))
        assertTrue(nonHomeClose.adjust(-1))
        assertEquals(3, nonHomeClose.values.nonHomeClose)

        // Drawer open order [0,1,2,3], close order [1,0,2,3].
        val drawerOpen = MotionListModel(MotionValues())
        assertTrue(drawerOpen.select(MotionRowId.DRAWER_OPEN_STYLE))
        assertEquals(0, drawerOpen.values.drawerOpenStyle)
        val drawerOpenSeen = mutableListOf<Int>()
        repeat(MOTION_DRAWER_STYLE_COUNT) {
            drawerOpenSeen += drawerOpen.values.drawerOpenStyle
            assertTrue(drawerOpen.adjust(1))
        }
        assertEquals(listOf(0, 1, 2, 3), drawerOpenSeen)
        assertEquals(0, drawerOpen.values.drawerOpenStyle)
        assertTrue(drawerOpen.adjust(-1))
        assertEquals(3, drawerOpen.values.drawerOpenStyle)
        assertEquals(MotionActivation.CHANGED, drawerOpen.activate())
        assertEquals(0, drawerOpen.values.drawerOpenStyle)
        assertTrue(drawerOpen.adjust(-1))
        assertTrue(drawerOpen.adjust(-1))
        assertEquals(2, drawerOpen.values.drawerOpenStyle)

        val drawerClose = MotionListModel(MotionValues())
        assertTrue(drawerClose.select(MotionRowId.DRAWER_CLOSE_STYLE))
        assertEquals(1, drawerClose.values.drawerCloseStyle)
        val drawerCloseSeen = mutableListOf<Int>()
        repeat(MOTION_DRAWER_STYLE_COUNT) {
            drawerCloseSeen += drawerClose.values.drawerCloseStyle
            assertTrue(drawerClose.adjust(1))
        }
        assertEquals(listOf(1, 0, 2, 3), drawerCloseSeen)
        assertEquals(1, drawerClose.values.drawerCloseStyle)
        assertTrue(drawerClose.adjust(-1))
        assertEquals(3, drawerClose.values.drawerCloseStyle)
        assertEquals(MotionActivation.CHANGED, drawerClose.activate())
        assertEquals(1, drawerClose.values.drawerCloseStyle)
        assertTrue(drawerClose.adjust(-1))
        assertTrue(drawerClose.adjust(-1))
        assertEquals(2, drawerClose.values.drawerCloseStyle)

        // Mask exit styles cycle numerically 0..5 from the fresh-install NONE default (0).
        val maskExit = MotionListModel(MotionValues())
        assertTrue(maskExit.select(MotionRowId.MASK_EXIT_STYLE))
        assertEquals(MaskExitPolicy.DEFAULT_STYLE, maskExit.values.maskExitStyle)
        val maskExitSeen = mutableListOf<Int>()
        repeat(MOTION_MASK_EXIT_STYLE_COUNT) {
            maskExitSeen += maskExit.values.maskExitStyle
            assertTrue(maskExit.adjust(1))
        }
        assertEquals(listOf(0, 1, 2, 3, 4, 5), maskExitSeen)
        assertEquals(0, maskExit.values.maskExitStyle)
        assertTrue(maskExit.adjust(-1))
        assertEquals(5, maskExit.values.maskExitStyle)
        assertEquals(MotionActivation.CHANGED, maskExit.activate())
        assertEquals(0, maskExit.values.maskExitStyle)
        assertTrue(maskExit.adjust(-1))
        assertTrue(maskExit.adjust(-1))
        assertEquals(4, maskExit.values.maskExitStyle)
    }

    @Test
    fun numericRowsStepClampAndAccelerateOnLongPress() {
        val model = MotionListModel(MotionValues())
        assertTrue(model.select(MotionRowId.OPEN_DURATION))
        assertEquals(350, model.values.duration)
        assertTrue(model.adjust(1))
        assertEquals(360, model.values.duration)
        assertTrue(model.adjust(-1))
        assertEquals(350, model.values.duration)

        assertTrue(model.setNumber(MotionRowId.OPEN_DURATION, 2000))
        assertFalse(model.adjust(1))
        assertEquals(2000, model.values.duration)
        assertTrue(model.adjust(-1))
        assertEquals(1990, model.values.duration)
        assertTrue(model.setNumber(MotionRowId.OPEN_DURATION, 100))
        assertFalse(model.adjust(-1))
        assertEquals(100, model.values.duration)

        assertEquals(10, motionNumberStep(MotionRowId.OPEN_DURATION, 0))
        assertEquals(50, motionNumberStep(MotionRowId.OPEN_DURATION, 8))
        assertEquals(100, motionNumberStep(MotionRowId.OPEN_DURATION, 18))
        assertTrue(model.adjust(1, repeatCount = 18))
        assertEquals(200, model.values.duration)
        assertTrue(model.adjust(1, repeatCount = 8))
        assertEquals(250, model.values.duration)
        assertTrue(model.adjust(1, repeatCount = 0))
        assertEquals(260, model.values.duration)

        assertTrue(model.select(MotionRowId.CLOSE_DURATION))
        assertTrue(model.adjust(1))
        assertEquals(360, model.values.closeDuration)
        assertTrue(model.setNumber(MotionRowId.CLOSE_DURATION, 2000))
        assertFalse(model.adjust(1))

        assertTrue(model.select(MotionRowId.RADIUS))
        assertEquals(1, motionNumberStep(MotionRowId.RADIUS, 0))
        assertTrue(model.adjust(1))
        assertEquals(23, model.values.radius)
        assertTrue(model.adjust(1, repeatCount = 12))
        assertEquals(27, model.values.radius)
        assertTrue(model.setNumber(MotionRowId.RADIUS, 48))
        assertFalse(model.adjust(1))
        assertTrue(model.setNumber(MotionRowId.RADIUS, 0))
        assertFalse(model.adjust(-1))

        assertTrue(model.select(MotionRowId.MASK_ICON_SIZE))
        assertEquals(2, motionNumberStep(MotionRowId.MASK_ICON_SIZE, 0))
        assertTrue(model.adjust(1))
        assertEquals(66, model.values.maskIconSizeDp)
        assertTrue(model.adjust(1, repeatCount = 5))
        assertEquals(70, model.values.maskIconSizeDp)
        assertTrue(model.adjust(1, repeatCount = 12))
        assertEquals(78, model.values.maskIconSizeDp)
        assertTrue(model.setNumber(MotionRowId.MASK_ICON_SIZE, 128))
        assertFalse(model.adjust(1))
        assertTrue(model.setNumber(MotionRowId.MASK_ICON_SIZE, 32))
        assertFalse(model.adjust(-1))

        assertTrue(model.select(MotionRowId.MASK_DURATION))
        assertTrue(model.adjust(1))
        assertEquals(230, model.values.maskDurationMs)
        assertTrue(model.setNumber(MotionRowId.MASK_DURATION, 1000))
        assertFalse(model.adjust(1))
        assertTrue(model.setNumber(MotionRowId.MASK_DURATION, 0))
        assertFalse(model.adjust(-1))

        assertTrue(model.select(MotionRowId.MASK_EXIT_DURATION))
        assertEquals(220, model.values.maskExitDurationMs)
        assertTrue(model.adjust(1))
        assertEquals(240, model.values.maskExitDurationMs)
        assertTrue(model.adjust(-1))
        assertEquals(220, model.values.maskExitDurationMs)
        // Fixed 20 ms step: long-press repeat keeps the same step (MaskExitPolicy.STEP_DURATION).
        assertTrue(model.adjust(1, repeatCount = 30))
        assertEquals(240, model.values.maskExitDurationMs)
        assertTrue(model.adjust(-1, repeatCount = 30))
        assertEquals(220, model.values.maskExitDurationMs)
        assertTrue(model.setNumber(MotionRowId.MASK_EXIT_DURATION, 800))
        assertFalse(model.adjust(1))
        assertTrue(model.setNumber(MotionRowId.MASK_EXIT_DURATION, 80))
        assertFalse(model.adjust(-1))
    }

    @Test
    fun disabledRowsStayReachableButRejectEdits() {
        val off = MotionListModel(MotionValues(allOff = true))
        assertEquals(18, off.rows.size)
        assertFalse(off.rows.any { it.id !in masterIds && it.enabled })
        assertTrue(off.rows.filter { it.id in masterIds }.all { it.enabled })
        assertTrue(off.select(MotionRowId.CUSTOM_CURVE))
        assertFalse(off.currentRow!!.enabled)
        assertFalse(off.adjust(1))
        assertEquals(MotionActivation.NONE, off.activate())
        assertFalse(off.values.customCurve)
        assertFalse(off.adjust(-1))
        assertTrue(off.select(MotionRowId.DRAWER_DIM))
        assertFalse(off.adjust(1))
        assertFalse(off.values.drawerDimEnabled)
        assertTrue(off.select(MotionRowId.RESET))
        assertEquals(MotionActivation.NONE, off.activate())

        // The master switch stays reachable and can restore the full list.
        assertTrue(off.select(MotionRowId.ALL_OFF))
        assertTrue(off.adjust(1))
        assertFalse(off.values.allOff)
        assertEquals(34, off.rows.size)
        assertEquals(MotionRowId.ALL_OFF, off.selectedId)

        val locked = MotionListModel(MotionValues(unlocked = false))
        assertTrue(locked.select(MotionRowId.ENTRANCE_STYLE))
        assertFalse(locked.currentRow!!.enabled)
        assertFalse(locked.adjust(1))
        assertEquals(0, locked.values.entrance)

        val noIcons = MotionListModel(MotionValues(showIconOnOpenMask = false, showIconOnCloseMask = false))
        assertTrue(noIcons.select(MotionRowId.MASK_ICON_SIZE))
        assertFalse(noIcons.currentRow!!.enabled)
        assertFalse(noIcons.adjust(1))
        assertTrue(noIcons.select(MotionRowId.SHOW_ICON_OPEN))
        assertTrue(noIcons.adjust(1))
        assertTrue(noIcons.values.showIconOnOpenMask)
        assertTrue(noIcons.rows.first { it.id == MotionRowId.MASK_ICON_SIZE }.enabled)

        // The mask-exit route row is visible/selectable but strictly read-only.
        val status = MotionListModel(MotionValues())
        assertTrue(status.select(MotionRowId.MASK_EXIT_STATUS))
        assertEquals(MotionRowKind.STATUS, status.currentRow!!.kind)
        assertFalse(status.adjust(1))
        assertFalse(status.adjust(-1))
        assertFalse(status.adjust(1, repeatCount = 20))
        assertEquals(MotionActivation.NONE, status.activate())
        assertEquals(MaskExitPolicy.DEFAULT_STYLE, status.values.maskExitStyle)
        assertEquals(220, status.values.maskExitDurationMs)
    }

    @Test
    fun linkageMirrorsTheOriginalSyncRules() {
        val defaults = MotionValues()
        assertEquals(34, motionRows(defaults).size)
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.NONHOME_OPEN && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.NONHOME_CLOSE && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.DRAWER_OPEN_STYLE && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.DRAWER_CLOSE_STYLE && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.MASK_EXIT_STYLE && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.MASK_EXIT_DURATION && it.enabled })
        assertTrue(motionRows(defaults).any { it.id == MotionRowId.MASK_EXIT_STATUS && it.enabled })

        val allOff = motionRows(defaults.copy(allOff = true))
        assertEquals(
            listOf(
                MotionRowId.ALL_OFF, MotionRowId.OPEN_ENABLED, MotionRowId.CLOSE_ENABLED,
                MotionRowId.OPEN_ENGINE_MODE, MotionRowId.CLOSE_ENGINE_MODE,
                MotionRowId.UNLOCK_ENABLED, MotionRowId.EDIT_ENABLED, MotionRowId.CUSTOM_CURVE,
                MotionRowId.CURVE_PRESET, MotionRowId.OPEN_DURATION, MotionRowId.CLOSE_DURATION,
                MotionRowId.RADIUS, MotionRowId.KEEP_CONSTANT_RADIUS, MotionRowId.DRAWER_DIM,
                MotionRowId.DRAWER_OPEN_STYLE, MotionRowId.DRAWER_CLOSE_STYLE,
                MotionRowId.ENTRANCE_STYLE, MotionRowId.RESET
            ),
            allOff.map { it.id }
        )
        assertTrue(allOff.filter { it.id in masterIds }.all { it.enabled })
        assertTrue(allOff.filter { it.id !in masterIds }.none { it.enabled })
        assertFalse(allOff.any { it.id == MotionRowId.MASK_COLOR || it.id == MotionRowId.OPEN_STYLE || it.id == MotionRowId.CLOSE_STYLE })

        val openOff = motionRows(defaults.copy(openEnabled = false))
        assertFalse(openOff.any { it.id == MotionRowId.OPEN_STYLE || it.id == MotionRowId.OPEN_TILE_FADE })
        assertFalse(openOff.any { it.id == MotionRowId.NONHOME_OPEN })
        assertTrue(openOff.any { it.id == MotionRowId.CLOSE_STYLE && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.NONHOME_CLOSE && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.MASK_COLOR && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.MASK_ICON_SIZE && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.MASK_EXIT_STYLE && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.MASK_EXIT_DURATION && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.MASK_EXIT_STATUS && it.enabled })
        // Drawer styles do not hide with either transition switch (only global allOff disables).
        assertTrue(openOff.any { it.id == MotionRowId.DRAWER_OPEN_STYLE && it.enabled })
        assertTrue(openOff.any { it.id == MotionRowId.DRAWER_CLOSE_STYLE && it.enabled })

        val bothOff = motionRows(defaults.copy(openEnabled = false, closeEnabled = false))
        assertEquals(18, bothOff.size)
        assertFalse(bothOff.any { it.id == MotionRowId.MASK_COLOR || it.id == MotionRowId.MASK_DURATION || it.id == MotionRowId.MASK_ICON_SIZE })
        assertFalse(bothOff.any { it.id == MotionRowId.MASK_EXIT_STYLE || it.id == MotionRowId.MASK_EXIT_DURATION || it.id == MotionRowId.MASK_EXIT_STATUS })
        assertFalse(bothOff.any { it.id == MotionRowId.OPEN_STYLE || it.id == MotionRowId.CLOSE_STYLE })
        assertFalse(bothOff.any { it.id == MotionRowId.NONHOME_OPEN || it.id == MotionRowId.NONHOME_CLOSE })
        assertTrue(bothOff.any { it.id == MotionRowId.DRAWER_OPEN_STYLE && it.enabled })
        assertTrue(bothOff.any { it.id == MotionRowId.DRAWER_CLOSE_STYLE && it.enabled })
        assertTrue(bothOff.any { it.id == MotionRowId.OPEN_DURATION && it.enabled })
        assertTrue(bothOff.any { it.id == MotionRowId.ENTRANCE_STYLE && it.enabled })

        val nonFollowing = motionRows(defaults.copy(openStyle = 2, closeStyle = 2))
        assertFalse(nonFollowing.any { it.id == MotionRowId.OPEN_TILE_FADE })
        assertFalse(nonFollowing.any { it.id == MotionRowId.FOLLOW_MODE })
        assertFalse(nonFollowing.any { it.id == MotionRowId.CLOSE_TILE_FADE })
        assertTrue(nonFollowing.any { it.id == MotionRowId.NONHOME_OPEN && it.enabled })
        assertTrue(nonFollowing.any { it.id == MotionRowId.NONHOME_CLOSE && it.enabled })
        val following = motionRows(defaults.copy(openStyle = 0, closeStyle = 1))
        assertTrue(following.any { it.id == MotionRowId.OPEN_TILE_FADE && it.enabled })
        assertTrue(following.any { it.id == MotionRowId.FOLLOW_MODE && it.enabled })
        assertTrue(following.any { it.id == MotionRowId.CLOSE_TILE_FADE && it.enabled })

        val locked = motionRows(defaults.copy(unlocked = false))
        assertTrue(locked.any { it.id == MotionRowId.ENTRANCE_STYLE && !it.enabled })

        val masksWithoutIcons = motionRows(defaults.copy(showIconOnOpenMask = false, showIconOnCloseMask = false))
        assertTrue(masksWithoutIcons.any { it.id == MotionRowId.MASK_ICON_SIZE && !it.enabled })
        val maskWithOneIcon = motionRows(defaults.copy(showIconOnOpenMask = false, showIconOnCloseMask = true))
        assertTrue(maskWithOneIcon.any { it.id == MotionRowId.MASK_ICON_SIZE && it.enabled })
    }

    @Test
    fun visibilityChangesKeepSelectionAnchoredAndEverythingStillReachable() {
        val model = MotionListModel(MotionValues())
        assertTrue(model.select(MotionRowId.OPEN_STYLE))
        assertTrue(model.adjust(1)) // FLIPPING_TILE_PRO -> TRADITIONAL
        assertTrue(model.adjust(1)) // -> MODERN
        assertTrue(model.adjust(1)) // -> CENTER_SCALE (no icon following)
        assertEquals(2, model.values.openStyle)
        assertEquals(MotionRowId.OPEN_STYLE, model.selectedId)
        assertFalse(model.rows.any { it.id == MotionRowId.OPEN_TILE_FADE })
        val afterStyle = model.rows.size
        assertEquals(33, afterStyle)
        repeat(afterStyle) { model.move(1) }
        assertEquals(MotionRowId.OPEN_STYLE, model.selectedId)

        assertTrue(model.select(MotionRowId.OPEN_ENABLED))
        assertTrue(model.adjust(1))
        assertFalse(model.values.openEnabled)
        assertEquals(MotionRowId.OPEN_ENABLED, model.selectedId)
        assertEquals(MotionRowId.OPEN_ENABLED, model.rows[model.selectedIndex].id)
        assertEquals(model.rows.size, model.rows.map { it.id }.toSet().size)
        assertEquals(31, model.rows.size)
        val visible = model.rows.size
        val visited = mutableListOf<MotionRowId>()
        repeat(visible) {
            visited += model.selectedId
            model.move(1)
        }
        assertEquals(visible, visited.toSet().size)

        assertTrue(model.select(MotionRowId.ALL_OFF))
        assertTrue(model.adjust(1))
        assertEquals(MotionRowId.ALL_OFF, model.selectedId)
        assertEquals(18, model.rows.size)
        for (i in 0 until model.rows.size) {
            val id = model.rows[i].id
            assertTrue(model.select(id))
            assertEquals(i, model.selectedIndex)
        }
        assertTrue(model.select(MotionRowId.ALL_OFF))
        assertTrue(model.adjust(-1))
        assertFalse(model.values.allOff)
        assertEquals(MotionRowId.ALL_OFF, model.selectedId)
        // openEnabled was switched off above, so the open style/fade/non-Home rows stay hidden.
        assertEquals(31, model.rows.size)

        // Turning the close section back on reveals its rows without changing the anchor.
        assertTrue(model.select(MotionRowId.CLOSE_ENABLED))
        assertTrue(model.adjust(1))
        assertEquals(MotionRowId.CLOSE_ENABLED, model.selectedId)
        assertEquals(18, model.rows.size)
        assertTrue(model.adjust(1))
        assertTrue(model.values.closeEnabled)
        assertEquals(MotionRowId.CLOSE_ENABLED, model.selectedId)
        assertEquals(31, model.rows.size)
    }

    @Test
    fun numericEntrySupportsDigitsDeleteClearBumpAndValidation() {
        val entry = MotionNumberEntry(100..2000, 350, 10)
        assertEquals("350", entry.text)
        assertEquals(350, entry.parsed)

        assertTrue(entry.digit(4))
        assertEquals("4", entry.text)
        assertNull(entry.parsed)
        assertTrue(entry.digit(2))
        assertTrue(entry.digit(0))
        assertEquals("420", entry.text)
        assertEquals(420, entry.parsed)
        assertTrue(entry.delete())
        assertEquals("42", entry.text)
        assertNull(entry.parsed)
        assertTrue(entry.digit(5))
        assertEquals(425, entry.parsed)
        assertTrue(entry.clear())
        assertEquals("", entry.text)
        assertNull(entry.parsed)
        assertFalse(entry.delete())
        assertTrue(entry.bump(1))
        assertEquals("435", entry.text)
        assertEquals(435, entry.parsed)

        val long = MotionNumberEntry(0..2000, 100, 10)
        assertTrue(long.digit(1))
        assertTrue(long.digit(2))
        assertTrue(long.digit(3))
        assertTrue(long.digit(4))
        assertEquals("1234", long.text)
        assertFalse("more than four digits must be ignored", long.digit(5))
        assertEquals("1234", long.text)

        val boundary = MotionNumberEntry(100..2000, 350, 10)
        assertTrue(boundary.bump(-1, 100000))
        assertEquals(100, boundary.parsed)
        assertFalse(boundary.bump(-1))
        assertEquals(100, boundary.parsed)
        assertTrue(boundary.bump(1, 100000))
        assertEquals(2000, boundary.parsed)
        assertFalse(boundary.bump(1))
        assertEquals(2000, boundary.parsed)

        val rangeCheck = MotionNumberEntry(0..48, 22, 1)
        assertTrue(rangeCheck.digit(5))
        assertEquals(5, rangeCheck.parsed)
        assertTrue(rangeCheck.digit(4))
        assertNull(rangeCheck.parsed)
        assertTrue(rangeCheck.delete())
        assertEquals(5, rangeCheck.parsed)
    }

    @Test
    fun exactSettersApplyAndRejectInvalidInput() {
        val model = MotionListModel(MotionValues())
        assertTrue(model.select(MotionRowId.OPEN_DURATION))
        assertFalse(model.setNumber(MotionRowId.OPEN_DURATION, 99))
        assertFalse(model.setNumber(MotionRowId.OPEN_DURATION, 2001))
        assertEquals(350, model.values.duration)
        assertTrue(model.setNumber(MotionRowId.OPEN_DURATION, 400))
        assertEquals(400, model.values.duration)
        assertFalse(model.setNumber(MotionRowId.OPEN_DURATION, 400))
        assertFalse(model.setNumber(MotionRowId.OPEN_STYLE, 1))
        assertFalse(model.setNumber(MotionRowId.MASK_COLOR, 1))

        for (id in numericIds) {
            val range = motionNumberRange(id)!!
            assertTrue(model.setNumber(id, range.first))
            assertEquals(range.first, motionNumberValue(model.values, id))
            assertTrue(model.setNumber(id, range.last))
            assertEquals(range.last, motionNumberValue(model.values, id))
            assertFalse(model.setNumber(id, range.first - 1))
            assertFalse(model.setNumber(id, range.last + 1))
            assertEquals(range.last, motionNumberValue(model.values, id))
        }

        val color = MotionListModel(MotionValues())
        assertFalse(color.setMaskColor(0))
        assertTrue(color.setMaskColor(0xFF123456.toInt()))
        assertEquals(0xFF123456.toInt(), color.values.maskColor)
        assertTrue(color.setMaskColor(0))
        assertEquals(0, color.values.maskColor)
    }

    @Test
    fun everyValueRoundTripsThroughThePersistedSpec() {
        val changed = MotionValues(
            allOff = true,
            openEnabled = false,
            closeEnabled = false,
            unlocked = false,
            editEnabled = false,
            customCurve = true,
            preset = 8,
            duration = 1230,
            closeDuration = 760,
            radius = 31,
            keepConstantCornerRadius = true,
            maskIconSizeDp = 96,
            drawerMaskIconSizeDp = 58,
            showIconOnOpenMask = false,
            showIconOnCloseMask = true,
            maskDurationMs = 640,
            maskColor = 0x80123456.toInt(),
            openStyle = 2,
            openTileFade = false,
            closeStyle = 3,
            followMode = 1,
            closeTileFade = false,
            drawerDimEnabled = true,
            entrance = 2,
            nonHomeOpen = 3,
            nonHomeClose = 4,
            maskExitStyle = 4,
            maskExitDurationMs = 420,
            drawerOpenStyle = 2,
            drawerCloseStyle = 0
        )
        val prefs = MotionDialogMemoryPrefs()
        val spec = MotionSpec(prefs)
        persistMotionValues(spec, prefs, changed)

        assertEquals(changed, currentMotionValues(prefs))
        assertEquals("CENTER_SCALE", prefs.getString("motion.openStyle", null))
        assertEquals("VERTICAL_SLIDE", prefs.getString("motion.closeStyle", null))
        assertEquals(2, prefs.getInt("motion.open", -1))
        assertEquals(3, prefs.getInt("motion.close", -1))
        assertEquals(false, prefs.getBoolean("motion.follow", true))
        assertEquals(9, prefs.getInt("motion.preset", -1))
        assertEquals(true, prefs.getBoolean("motion.allOff", false))
        assertEquals(changed.maskColor, prefs.getInt("motion.maskColor", 0))
        assertEquals(3, prefs.getInt("motion.nonHomeOpen", -1))
        assertEquals(4, prefs.getInt("motion.nonHomeClose", -1))
        assertEquals(4, prefs.getInt("motion.maskExitStyle", -1))
        assertEquals(420, prefs.getInt("motion.maskExitDuration", -1))
        assertEquals(2, prefs.getInt("garaho.drawer.openStyle", -1))
        assertEquals(0, prefs.getInt("garaho.drawer.closeStyle", -1))
    }

    @Test
    fun savePersistsEveryBackupKeyAndCancelRestoresTheOpenedSnapshot() {
        val prefs = MotionDialogMemoryPrefs()
        MotionSpec(prefs).apply {
            duration = 420
            closeDuration = 510
            radius = 17
            openStyle = MotionStyle.TRADITIONAL
            closeStyle = MotionStyle.MODERN
            followMode = MotionSpec.FOLLOW_FORCE
            unlocked = true
            openEnabled = true
            closeEnabled = true
            openEngineMode = AppTransitionMode.MASK
            closeEngineMode = AppTransitionMode.MASK
            editEnabled = true
            maskDurationMs = 300
            maskIconSizeDp = 48
            transitionMaskColor = 0xFF112233.toInt()
            showIconOnOpenMask = false
            showIconOnCloseMask = true
            keepConstantCornerRadius = true
            drawerDimEnabled = true
            openTileFade = false
            closeTileFade = false
            customCurve = true
            entrance = 2
            nonHomeOpen = 4
            nonHomeClose = 2
            usePreset(4)
        }.save(prefs)
        DrawerPrefs.setOpenStyle(prefs, DrawerAnimStyle.CENTER_SCALE)
        DrawerPrefs.setCloseStyle(prefs, DrawerAnimStyle.FADE)
        MaskExitPolicy.setStyle(prefs, MaskExitStyle.SLIDE_FADE_LEFT)
        MaskExitPolicy.setDuration(prefs, 320)

        val openedSpec = MotionSpec(prefs)
        val opened = currentMotionValues(prefs)
        val workingSpec = MotionSpec(prefs)
        val model = MotionListModel(opened)

        assertTrue(model.select(MotionRowId.OPEN_DURATION))
        assertTrue(model.adjust(1)) // 420 -> 430
        assertTrue(model.select(MotionRowId.OPEN_STYLE))
        assertTrue(model.adjust(1)) // TRADITIONAL -> MODERN
        assertTrue(model.select(MotionRowId.FOLLOW_MODE))
        assertTrue(model.adjust(1)) // FORCE -> SMART
        assertTrue(model.select(MotionRowId.CLOSE_STYLE))
        assertTrue(model.adjust(1)) // MODERN -> CENTER_SCALE (stops following)
        assertTrue(model.select(MotionRowId.CURVE_PRESET))
        assertTrue(model.adjust(1)) // preset 4 -> 5
        assertTrue(model.select(MotionRowId.RADIUS))
        assertTrue(model.adjust(1)) // 17 -> 18
        assertTrue(model.select(MotionRowId.MASK_ICON_SIZE))
        assertTrue(model.adjust(1)) // 48 -> 50
        assertTrue(model.setMaskColor(0xFF445566.toInt()))
        assertTrue(model.select(MotionRowId.SHOW_ICON_OPEN))
        assertTrue(model.adjust(1)) // false -> true
        assertTrue(model.select(MotionRowId.ENTRANCE_STYLE))
        assertTrue(model.adjust(1)) // 2 -> 0
        assertTrue(model.select(MotionRowId.NONHOME_OPEN))
        assertTrue(model.adjust(1)) // 4 -> 0 (open order wraps)
        assertTrue(model.select(MotionRowId.NONHOME_CLOSE))
        assertTrue(model.adjust(1)) // 2 -> 3
        assertTrue(model.select(MotionRowId.DRAWER_OPEN_STYLE))
        assertTrue(model.adjust(1)) // CENTER_SCALE -> FADE
        assertTrue(model.select(MotionRowId.DRAWER_CLOSE_STYLE))
        assertTrue(model.adjust(1)) // FADE -> SLIDE_DOWN
        assertTrue(model.select(MotionRowId.MASK_EXIT_STYLE))
        assertTrue(model.adjust(1)) // SLIDE_FADE_LEFT -> SLIDE_FADE_RIGHT
        assertTrue(model.select(MotionRowId.MASK_EXIT_DURATION))
        assertTrue(model.adjust(1)) // 320 -> 340
        assertTrue(model.select(MotionRowId.ALL_OFF))
        assertTrue(model.adjust(1)) // allOff on

        // Live editing persists immediately, exactly like the previous editor.
        persistMotionValues(workingSpec, prefs, model.values)

        val expectedKeys = listOf(
            "motion.duration", "motion.closeDuration", "motion.radius", "motion.openStyle",
            "motion.closeStyle", "motion.open", "motion.close", "motion.follow",
            "motion.followMode", "motion.unlock", "motion.openEnabled", "motion.closeEnabled",
            "motion.maskDurationMs", "motion.maskIconSizeDp", "motion.drawerMaskIconSizeDp", "motion.maskColor",
            "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
            "motion.openTileFade", "motion.closeTileFade", "motion.customCurve",
            "motion.editEnabled", "motion.entrance", "motion.preset",
            "motion.p0", "motion.p1", "motion.p2", "motion.p3",
            "motion.nonHomeOpen", "motion.nonHomeClose",
            "motion.maskExitStyle", "motion.maskExitDuration",
            "garaho.drawer.openStyle", "garaho.drawer.closeStyle",
            "motion.showIconOnOpenMask", "motion.showIconOnCloseMask", "motion.showIconOnMask",
            "motion.openMaskEnabled", "motion.closeMaskEnabled", "motion.maskEnabled",
            "motion.overlay", "motion.closeOverlay", "motion.overlayIcon",
            "motion.closeOverlayIcon", "motion.allOff"
        )
        for (key in expectedKeys) assertTrue("missing persisted key: $key", prefs.contains(key))
        assertEquals(model.values, currentMotionValues(prefs))
        assertEquals(true, prefs.getBoolean("motion.allOff", false))

        val saved = MotionSpec(prefs)
        assertEquals(430, saved.duration)
        assertEquals(MotionStyle.MODERN, saved.openStyle)
        assertEquals(MotionStyle.CENTER_SCALE, saved.closeStyle)
        assertEquals(MotionSpec.FOLLOW_SMART, saved.followMode)
        assertEquals(5, saved.preset)
        assertEquals(18, saved.radius)
        assertEquals(50, saved.maskIconSizeDp)
        assertEquals(0xFF445566.toInt(), saved.transitionMaskColor)
        assertEquals(0, saved.entrance)
        assertEquals(0, saved.nonHomeOpen)
        assertEquals(3, saved.nonHomeClose)
        assertEquals(0, prefs.getInt("motion.nonHomeOpen", -1))
        assertEquals(3, prefs.getInt("motion.nonHomeClose", -1))
        assertEquals(3, prefs.getInt("garaho.drawer.openStyle", -1))
        assertEquals(1, prefs.getInt("garaho.drawer.closeStyle", -1))
        assertEquals(5, prefs.getInt("motion.maskExitStyle", -1))
        assertEquals(340, prefs.getInt("motion.maskExitDuration", -1))
        assertEquals(DrawerAnimStyle.FADE, DrawerPrefs.openStyle(prefs))
        assertEquals(DrawerAnimStyle.SLIDE_DOWN, DrawerPrefs.closeStyle(prefs))
        assertEquals(MaskExitStyle.SLIDE_FADE_RIGHT, MaskExitPolicy.style(prefs))
        assertEquals(340, MaskExitPolicy.duration(prefs))
        assertTrue(saved.showIconOnOpenMask)
        assertFalse(saved.closeFollowsIcon)

        // Back/cancel restores the snapshot captured when the dialog opened.
        restoreMotionSnapshot(openedSpec, prefs, opened)
        assertEquals(opened, currentMotionValues(prefs))
        assertEquals(false, prefs.getBoolean("motion.allOff", false))
        val restored = MotionSpec(prefs)
        assertEquals(420, restored.duration)
        assertEquals(MotionStyle.TRADITIONAL, restored.openStyle)
        assertEquals(MotionStyle.MODERN, restored.closeStyle)
        assertEquals(MotionSpec.FOLLOW_FORCE, restored.followMode)
        assertEquals(4, restored.preset)
        assertEquals(17, restored.radius)
        assertEquals(300, restored.maskDurationMs)
        assertEquals(0xFF112233.toInt(), restored.transitionMaskColor)
        assertFalse(restored.showIconOnOpenMask)
        assertTrue(restored.keepConstantCornerRadius)
        assertTrue(restored.drawerDimEnabled)
        assertFalse(restored.openTileFade)
        assertFalse(restored.closeTileFade)
        assertTrue(restored.customCurve)
        assertEquals(2, restored.entrance)
        assertEquals(4, restored.nonHomeOpen)
        assertEquals(2, restored.nonHomeClose)
        assertEquals(2, prefs.getInt("garaho.drawer.openStyle", -1))
        assertEquals(3, prefs.getInt("garaho.drawer.closeStyle", -1))
        assertEquals(4, prefs.getInt("motion.maskExitStyle", -1))
        assertEquals(320, prefs.getInt("motion.maskExitDuration", -1))
    }

    @Test
    fun rollbackDiscardsModelEditsAndResetsToTheOpenedSnapshot() {
        val opened = MotionValues(duration = 600, openStyle = 1)
        val model = MotionListModel(opened)
        assertTrue(model.select(MotionRowId.OPEN_DURATION))
        assertTrue(model.adjust(1))
        assertTrue(model.select(MotionRowId.OPEN_STYLE))
        assertTrue(model.adjust(1))
        assertTrue(model.select(MotionRowId.NONHOME_OPEN))
        assertTrue(model.adjust(1))
        assertTrue(model.select(MotionRowId.DRAWER_OPEN_STYLE))
        assertTrue(model.adjust(1))
        assertTrue(model.select(MotionRowId.MASK_EXIT_DURATION))
        assertTrue(model.adjust(1))
        assertTrue(model.setMaskColor(0xFFABCDEF.toInt()))
        assertNotEquals(opened, model.values)
        assertEquals(opened, model.rollback())
        assertEquals(opened, model.values)
        assertTrue(model.rows.any { it.id == model.selectedId })
        assertEquals(34, model.rows.size)
    }

    @Test
    fun rowKindsCoverTheFullInventory() {
        val kinds = MotionRowId.values().associateWith { motionRowKind(it) }
        assertEquals(34, MotionRowId.values().size)
        assertEquals(12, kinds.values.count { it == MotionRowKind.TOGGLE })
        assertEquals(12, kinds.values.count { it == MotionRowKind.CHOICE })
        assertEquals(7, kinds.values.count { it == MotionRowKind.NUMBER })
        assertEquals(1, kinds.values.count { it == MotionRowKind.COLOR })
        assertEquals(1, kinds.values.count { it == MotionRowKind.ACTION })
        assertEquals(1, kinds.values.count { it == MotionRowKind.STATUS })
        assertEquals(MotionRowKind.COLOR, kinds[MotionRowId.MASK_COLOR])
        assertEquals(MotionRowKind.ACTION, kinds[MotionRowId.RESET])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.OPEN_STYLE])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.CURVE_PRESET])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.NONHOME_OPEN])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.NONHOME_CLOSE])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.DRAWER_OPEN_STYLE])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.DRAWER_CLOSE_STYLE])
        assertEquals(MotionRowKind.CHOICE, kinds[MotionRowId.MASK_EXIT_STYLE])
        assertEquals(MotionRowKind.NUMBER, kinds[MotionRowId.MASK_EXIT_DURATION])
        assertEquals(MotionRowKind.STATUS, kinds[MotionRowId.MASK_EXIT_STATUS])
        for (id in numericIds) assertEquals(MotionRowKind.NUMBER, kinds[id])
        for (id in toggleIds) assertEquals(MotionRowKind.TOGGLE, kinds[id])
    }
}
