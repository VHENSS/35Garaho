package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.TestMemoryPrefs
import java.io.File

/**
 * Exhaustive unit tests for Live Preview Layout Editor target routing, bounded stepping,
 * homeColumns isolation, atomic Cancel rollback, and softkey contract.
 */
class LivePreviewTargetTest {

    private fun src(path: String) = File("src/main/java/zes/grh/$path").readText()

    @Test fun everyLayoutAndDrawerRowMapsToItsExactDistinctTarget() {
        val expected = mapOf(
            "grid_cols" to LivePreviewTarget.HOME_COLS,
            "grid_rows" to LivePreviewTarget.HOME_ROWS,
            "grid_gap" to LivePreviewTarget.HOME_GAP,
            "gap_x" to LivePreviewTarget.HOME_GAP_X,
            "gap_y" to LivePreviewTarget.HOME_GAP_Y,
            "grid_margin" to LivePreviewTarget.HOME_MARGIN_ALL,
            "margin_left" to LivePreviewTarget.HOME_MARGIN_LEFT,
            "margin_right" to LivePreviewTarget.HOME_MARGIN_RIGHT,
            "margin_top" to LivePreviewTarget.HOME_MARGIN_TOP,
            "margin_bottom" to LivePreviewTarget.HOME_MARGIN_BOTTOM,
            "grid_radius" to LivePreviewTarget.HOME_TILE_RADIUS,
            "screen_corner_radius" to LivePreviewTarget.HOME_SCREEN_CORNER_RADIUS,
            "bg_opacity" to LivePreviewTarget.BG_OPACITY,
            "fg_opacity" to LivePreviewTarget.FG_OPACITY,
            "focus_width" to LivePreviewTarget.FOCUS_WIDTH,
            "focus_opacity" to LivePreviewTarget.FOCUS_OPACITY,
            "focus_radius" to LivePreviewTarget.FOCUS_RADIUS,
            "focus_scale" to LivePreviewTarget.FOCUS_SCALE,
            "focus_ms" to LivePreviewTarget.FOCUS_DURATION,
            "drawer_icon_size" to LivePreviewTarget.DRAWER_ICON_SIZE,
            "drawer_cols" to LivePreviewTarget.DRAWER_COLS,
            "drawer_rows" to LivePreviewTarget.DRAWER_ROWS,
            "drawer_tile_corner" to LivePreviewTarget.DRAWER_TILE_CORNER,
            "drawer_backdrop_opacity" to LivePreviewTarget.DRAWER_BACKDROP_OPACITY,
            "drawer_backdrop_blur_radius" to LivePreviewTarget.DRAWER_BACKDROP_BLUR_RADIUS
        )
        // Every listed distinct row maps to a distinct enum target (never collapsing onto HOME_COLS).
        assertEquals(expected.size, expected.values.toSet().size)
        for ((rowId, target) in expected) {
            assertEquals("Row $rowId routed to wrong target", target, LivePreviewTarget.fromRowId(rowId))
            if (rowId != "grid_cols") {
                assertNotEquals("Non-column row $rowId must NEVER map to HOME_COLS", LivePreviewTarget.HOME_COLS, target)
            }
        }
    }

    private fun buildHomeGridParams(prefs: TestMemoryPrefs): List<LivePreviewOverlay.PreviewParam> = listOf(
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_COLS, "桌面列数", "", 1, 8, 1,
            { prefs.getInt("cols", 3) },
            { v -> prefs.edit().putInt("cols", v).apply() }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_ROWS, "每屏行数", "", 1, 8, 1,
            { prefs.getInt("rows", 4) },
            { v -> prefs.edit().putInt("rows", v).apply() }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_GAP, "磁贴间距", "dp", 0, 40, 1,
            { SettingsModel.gapX(prefs) },
            { v -> SettingsModel.setBothGaps(prefs, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_GAP_X, "水平间距", "dp", 0, 40, 1,
            { SettingsModel.gapX(prefs) },
            { v -> SettingsModel.setGapX(prefs, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_GAP_Y, "垂直间距", "dp", 0, 40, 1,
            { SettingsModel.gapY(prefs) },
            { v -> SettingsModel.setGapY(prefs, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_MARGIN_ALL, "四周边距", "dp", 0, 48, 1,
            { SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT) },
            { v -> SettingsModel.setAllMargins(prefs, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_MARGIN_LEFT, "左边距", "dp", 0, 48, 1,
            { SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT) },
            { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.LEFT, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_MARGIN_RIGHT, "右边距", "dp", 0, 48, 1,
            { SettingsModel.margin(prefs, SettingsModel.MarginSide.RIGHT) },
            { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.RIGHT, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_MARGIN_TOP, "上边距", "dp", 0, 48, 1,
            { SettingsModel.margin(prefs, SettingsModel.MarginSide.TOP) },
            { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.TOP, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_MARGIN_BOTTOM, "下边距", "dp", 0, 48, 1,
            { SettingsModel.margin(prefs, SettingsModel.MarginSide.BOTTOM) },
            { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.BOTTOM, v) }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_TILE_RADIUS, "磁贴圆角", "dp", 0, 28, 1,
            { prefs.getInt("visual.radius", 8) },
            { v -> prefs.edit().putInt("visual.radius", v).apply() }
        ),
        LivePreviewOverlay.PreviewParam(
            LivePreviewTarget.HOME_SCREEN_CORNER_RADIUS, "全局屏幕圆角", "dp", 0, 28, 1,
            { SettingsModel.screenCornerRadius(prefs) },
            { v ->
                SettingsModel.setScreenCornerEnabled(prefs, v > 0)
                SettingsModel.setScreenCornerRadius(prefs, v)
            }
        )
    )

    @Test fun enteringFromEachNonColumnHomeTargetAdjustsOnlyThatPropertyAndNeverMutatesCols() {
        val nonColumnTargets = listOf(
            LivePreviewTarget.HOME_ROWS,
            LivePreviewTarget.HOME_GAP,
            LivePreviewTarget.HOME_GAP_X,
            LivePreviewTarget.HOME_GAP_Y,
            LivePreviewTarget.HOME_MARGIN_ALL,
            LivePreviewTarget.HOME_MARGIN_LEFT,
            LivePreviewTarget.HOME_MARGIN_RIGHT,
            LivePreviewTarget.HOME_MARGIN_TOP,
            LivePreviewTarget.HOME_MARGIN_BOTTOM,
            LivePreviewTarget.HOME_TILE_RADIUS,
            LivePreviewTarget.HOME_SCREEN_CORNER_RADIUS
        )
        for (target in nonColumnTargets) {
            val prefs = TestMemoryPrefs()
            prefs.edit().putInt("cols", 3).putInt("rows", 4).putInt("visual.radius", 8).apply()
            SettingsModel.setGapsLinked(prefs, false)
            SettingsModel.setGapX(prefs, 6)
            SettingsModel.setGapY(prefs, 10)
            SettingsModel.setMargin(prefs, SettingsModel.MarginSide.LEFT, 4)
            SettingsModel.setMargin(prefs, SettingsModel.MarginSide.RIGHT, 8)
            SettingsModel.setMargin(prefs, SettingsModel.MarginSide.TOP, 12)
            SettingsModel.setMargin(prefs, SettingsModel.MarginSide.BOTTOM, 16)
            SettingsModel.setScreenCornerRadius(prefs, 12)

            val params = buildHomeGridParams(prefs)
            val snap = LivePreviewPrefsSnapshot.capture(prefs, LivePreviewTarget.snapshotKeysFor(LivePreviewGroup.HOME_GRID))
            val session = LivePreviewSession(params, target) { snap.restore(prefs) }

            assertEquals("Session must initialize directly to $target", target, session.activeTarget)
            assertNotEquals("Non-column target $target must not land on index 0", 0, session.activeIndex)

            val before = session.activeParam!!.get()
            val steppedUp = session.stepActive(1)!!
            assertEquals((before + target.step).coerceIn(target.min, target.max), steppedUp)
            // Crucial invariant: homeColumns MUST NEVER change when stepping any non-column target!
            assertEquals("Stepping $target clobbered homeColumns!", 3, prefs.getInt("cols", -1))

            // Verify upper bound clamping
            for (i in 0..80) session.stepActive(1)
            assertEquals("$target upper clamp", target.max, session.activeParam!!.get())
            assertEquals("Max stepping $target clobbered homeColumns!", 3, prefs.getInt("cols", -1))

            // Verify lower bound clamping
            for (i in 0..80) session.stepActive(-1)
            assertEquals("$target lower clamp", target.min, session.activeParam!!.get())
            assertEquals("Min stepping $target clobbered homeColumns!", 3, prefs.getInt("cols", -1))

            // Commit preserves new value while still leaving cols = 3
            session.finish(commit = true)
            assertEquals(target.min, session.activeParam!!.get())
            assertEquals(3, prefs.getInt("cols", -1))
        }
    }

    @Test fun cancelAtomicallyRevertsAllModifiedParamsAndPreservesAsymmetricPrefs() {
        val prefs = TestMemoryPrefs()
        prefs.edit().putInt("cols", 3).putInt("rows", 4).putInt("visual.radius", 8).apply()
        SettingsModel.setGapsLinked(prefs, false)
        SettingsModel.setGapX(prefs, 6)
        SettingsModel.setGapY(prefs, 14)
        SettingsModel.setMargin(prefs, SettingsModel.MarginSide.LEFT, 4)
        SettingsModel.setMargin(prefs, SettingsModel.MarginSide.TOP, 12)
        SettingsModel.setMargin(prefs, SettingsModel.MarginSide.RIGHT, 8)
        SettingsModel.setMargin(prefs, SettingsModel.MarginSide.BOTTOM, 20)

        val snap = LivePreviewPrefsSnapshot.capture(prefs, LivePreviewTarget.snapshotKeysFor(LivePreviewGroup.HOME_GRID))
        val session = LivePreviewSession(buildHomeGridParams(prefs), LivePreviewTarget.HOME_GAP) {
            snap.restore(prefs)
        }
        assertEquals(LivePreviewTarget.HOME_GAP, session.activeTarget)
        // Modify gap, switch to margin_top and modify it too
        session.stepActive(1)
        session.stepActive(1)
        assertEquals(8, SettingsModel.gapX(prefs))
        assertEquals(8, SettingsModel.gapY(prefs))
        assertEquals(3, prefs.getInt("cols", -1))

        // Switch via Up/Down to HOME_MARGIN_TOP and modify
        while (session.activeTarget != LivePreviewTarget.HOME_MARGIN_TOP) session.switchTarget(1)
        session.stepActive(1)
        assertEquals(13, SettingsModel.margin(prefs, SettingsModel.MarginSide.TOP))

        // Cancel MUST roll back EVERY change including asymmetric gapY=14 and margins!
        session.finish(commit = false)
        assertEquals(3, prefs.getInt("cols", -1))
        assertEquals(4, prefs.getInt("rows", -1))
        assertFalse(SettingsModel.gapLinked(prefs))
        assertEquals(6, SettingsModel.gapX(prefs))
        assertEquals(14, SettingsModel.gapY(prefs))
        assertEquals(4, SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT))
        assertEquals(12, SettingsModel.margin(prefs, SettingsModel.MarginSide.TOP))
        assertEquals(8, SettingsModel.margin(prefs, SettingsModel.MarginSide.RIGHT))
        assertEquals(20, SettingsModel.margin(prefs, SettingsModel.MarginSide.BOTTOM))
    }

    @Test fun drawerPreviewRoutesAndRevertsFollowHomeCornerCleanly() {
        val prefs = TestMemoryPrefs()
        prefs.edit().putInt("cols", 3).putInt("visual.radius", 8).apply()
        DrawerPrefs.setIconSizePct(prefs, 100)
        DrawerPrefs.setCols(prefs, 3)
        DrawerPrefs.setRows(prefs, 4)
        DrawerPrefs.setFollowHomeCornerRadius(prefs, true)
        DrawerPrefs.setDrawerTileCornerRadius(prefs, 10)

        val snap = LivePreviewPrefsSnapshot.capture(prefs, LivePreviewTarget.snapshotKeysFor(LivePreviewGroup.DRAWER))
        val params = listOf(
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_ICON_SIZE, "图标大小", "%", 40, 130, 5,
                { DrawerPrefs.iconSizePct(prefs) },
                { v -> DrawerPrefs.setIconSizePct(prefs, v) }
            ),
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_COLS, "抽屉宫格列数", "", 2, 6, 1,
                { DrawerPrefs.cols(prefs) },
                { v -> DrawerPrefs.setCols(prefs, v) }
            ),
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_ROWS, "抽屉每屏行数", "", 3, 8, 1,
                { DrawerPrefs.rows(prefs) },
                { v -> DrawerPrefs.setRows(prefs, v) }
            ),
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_TILE_CORNER, "抽屉磁贴圆角", "dp", 0, 32, 1,
                { if (DrawerPrefs.followHomeCornerRadius(prefs)) prefs.getInt("visual.radius", 8) else DrawerPrefs.drawerTileCornerRadius(prefs) },
                { v -> DrawerPrefs.setFollowHomeCornerRadius(prefs, false); DrawerPrefs.setDrawerTileCornerRadius(prefs, v) }
            )
        )

        val session = LivePreviewSession(params, LivePreviewTarget.DRAWER_ROWS) { snap.restore(prefs) }
        assertEquals(LivePreviewTarget.DRAWER_ROWS, session.activeTarget)
        session.stepActive(1)
        assertEquals(5, DrawerPrefs.rows(prefs))
        assertEquals(3, DrawerPrefs.cols(prefs))
        assertEquals(3, prefs.getInt("cols", -1))

        // Switch to DRAWER_TILE_CORNER, modify it, then Cancel -> followHomeCornerRadius must be restored to true!
        session.switchTarget(1)
        assertEquals(LivePreviewTarget.DRAWER_TILE_CORNER, session.activeTarget)
        session.stepActive(1)
        assertFalse(DrawerPrefs.followHomeCornerRadius(prefs))

        session.finish(commit = false)
        assertEquals(4, DrawerPrefs.rows(prefs))
        assertTrue(DrawerPrefs.followHomeCornerRadius(prefs))
        assertEquals(10, DrawerPrefs.drawerTileCornerRadius(prefs))
        assertEquals(3, prefs.getInt("cols", -1))

        // Regression test: fresh prefs where KEY_ROWS / KEY_COLS were initially absent
        // must also revert legacy mirror keys ("drawer.rows" / "drawer.cols") on Cancel!
        val freshPrefs = TestMemoryPrefs()
        assertEquals(4, DrawerPrefs.rows(freshPrefs))
        assertEquals(3, DrawerPrefs.cols(freshPrefs))
        val freshSnap = LivePreviewPrefsSnapshot.capture(freshPrefs, LivePreviewTarget.snapshotKeysFor(LivePreviewGroup.DRAWER))
        val freshParams = listOf(
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_COLS, "抽屉宫格列数", "", 2, 6, 1,
                { DrawerPrefs.cols(freshPrefs) },
                { v -> DrawerPrefs.setCols(freshPrefs, v) }
            ),
            LivePreviewOverlay.PreviewParam(
                LivePreviewTarget.DRAWER_ROWS, "抽屉每屏行数", "", 3, 8, 1,
                { DrawerPrefs.rows(freshPrefs) },
                { v -> DrawerPrefs.setRows(freshPrefs, v) }
            )
        )
        val freshSession = LivePreviewSession(freshParams, LivePreviewTarget.DRAWER_ROWS) { freshSnap.restore(freshPrefs) }
        freshSession.stepActive(1)
        assertEquals(5, DrawerPrefs.rows(freshPrefs))
        freshSession.finish(commit = false)
        assertEquals("Legacy mirror drawer.rows must also roll back on Cancel", 4, DrawerPrefs.rows(freshPrefs))
        assertEquals("Legacy mirror drawer.cols must also roll back on Cancel", 3, DrawerPrefs.cols(freshPrefs))
    }

    @Test fun livePreviewSourceContractsEnforceTypeSafeRoutingAndTrueCancel() {
        val settingsSrc = src("garaho/GarahoSettingsScreen.kt")
        val overlaySrc = src("garaho/LivePreviewOverlay.kt")
        val coordSrc = src("garaho/GarahoHomeCoordinator.kt")

        assertFalse("Old zero-arg launchHomeGridPreview must be gone", settingsSrc.contains("fun launchHomeGridPreview("))
        assertFalse("Old zero-arg launchLayerPreview must be gone", settingsSrc.contains("fun launchLayerPreview("))
        assertFalse("Old zero-arg launchDrawerPreview must be gone", settingsSrc.contains("fun launchDrawerPreview("))
        assertTrue("Settings must route via LivePreviewTarget.fromRowId", settingsSrc.contains("LivePreviewTarget.fromRowId("))
        assertTrue("Settings must resume to exact page/row after preview", settingsSrc.contains("fun resumeAfterPreview("))

        assertTrue("Overlay must accept explicit initialTarget", overlaySrc.contains("initialTarget: LivePreviewTarget"))
        assertTrue("Cancel softkey must immediately cancel with commit=false", overlaySrc.contains("key == GarahoKey.SOFT_RIGHT_BOTTOM -> {\n                finish(commit = false)"))
        assertFalse("Unlabeled RT must never silently commit", overlaySrc.contains("key == GarahoKey.OK || key == GarahoKey.SOFT_RIGHT_TOP"))

        assertTrue("Coordinator must snapshot tiles before Home live preview", coordSrc.contains("snapshotTilesJson()"))
        assertTrue("Coordinator must restore tiles on Cancel", coordSrc.contains("restoreTilesJson("))
        assertTrue("Coordinator must block long-presses during live preview", coordSrc.contains("if (livePreview?.isActive == true) return true"))
        val syncBody = coordSrc.substringAfter("fun syncSoftkeys()")
        assertTrue(
            "syncSoftkeys must check livePreview before isGarahoDrawerOpen",
            syncBody.indexOf("livePreview?.isActive == true") < syncBody.indexOf("isGarahoDrawerOpen()")
        )
        assertNotNull(LivePreviewTarget.fromRowId("margin_top"))
    }
}
