package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey

class GarahoGridAndFocusTest {
    private val installedIds = listOf(
        "com.android.dialer/com.android.dialer.DialtactsActivity",
        "com.android.calendar/com.android.calendar.AllInOneActivity",
        "com.android.camera/com.android.camera.CameraActivity"
    )

    private fun defaultTiles() = GarahoGrid.buildDefaultLayoutByIds(installedIds, HomeLayoutPreset.CLOCK_FIRST)

    private fun defaultSpans(): List<Span> {
        val vl = VerticalLayout(3, 4)
        vl.arrange(defaultTiles())
        return vl.spans
    }

    @Test fun freshDefault3x4IsExactlyClockWeatherMusic() {
        val tiles = defaultTiles()
        // Curated KYF42 backup default: Clock 3x2 (0,0), Weather 1x1 (0,2), Music 2x1 (1,2),
        // plus up to 3 pinned 1x1 apps on row 3 (or 3 widgets only when installedIds is empty).
        val widgetsOnly = GarahoGrid.buildDefaultLayoutByIds(emptyList(), HomeLayoutPreset.CLOCK_FIRST)
        assertEquals(listOf("clock", "weather", "music"), widgetsOnly.map { it.id })
        assertEquals(listOf(3 to 2, 1 to 1, 2 to 1), widgetsOnly.map { it.w to it.h })
        assertEquals(listOf(0 to 0, 0 to 2, 1 to 2), widgetsOnly.map { it.col to it.row })

        assertTrue(tiles.size in 3..6)
        assertEquals(listOf("clock", "weather", "music"), tiles.take(3).map { it.id })
        assertTrue("row 3 apps are strictly 1x1", tiles.drop(3).all { it.w == 1 && it.h == 1 && it.row == 3 })

        val spans = defaultSpans()
        val clock = spans.first { it.tile.id == "clock" }
        val weather = spans.first { it.tile.id == "weather" }
        val music = spans.first { it.tile.id == "music" }
        assertEquals(listOf(0, 0, 3, 2), listOf(clock.x, clock.y, clock.w, clock.h))
        assertEquals(listOf(0, 2, 1, 1), listOf(weather.x, weather.y, weather.w, weather.h))
        assertEquals(listOf(1, 2, 2, 1), listOf(music.x, music.y, music.w, music.h))
        // No collision anywhere on the 3x4 grid.
        val used = hashSetOf<Pair<Int, Int>>()
        for (s in spans) {
            for (x in s.x until s.x + s.w) for (y in s.y until s.y + s.h) {
                assertTrue("Collision at ($x,$y)", used.add(x to y))
            }
        }
        assertEquals(4, spans.maxOf { it.y + it.h })
    }

    @Test fun defaultLayoutReflowsOnAShorterGrid() {
        val vl = VerticalLayout(3, 3)
        vl.arrange(defaultTiles())
        assertTrue(vl.spans.size >= 3)
        val clock = vl.spans.first { it.tile.id == "clock" }
        val weather = vl.spans.first { it.tile.id == "weather" }
        val music = vl.spans.first { it.tile.id == "music" }
        assertEquals(listOf(0, 0, 3, 2), listOf(clock.x, clock.y, clock.w, clock.h))
        assertEquals(listOf(0, 2, 1, 1), listOf(weather.x, weather.y, weather.w, weather.h))
        assertEquals(listOf(1, 2, 2, 1), listOf(music.x, music.y, music.w, music.h))
        val used = hashSetOf<Pair<Int, Int>>()
        for (s in vl.spans) for (x in s.x until s.x + s.w) for (y in s.y until s.y + s.h) {
            assertTrue("Collision at ($x,$y)", used.add(x to y))
        }
    }

    @Test fun defaultFitsTheProductionVerticalLayoutAndReflowsThereToo() {
        val full = Layout(3, 4, paged = false, vertical = true).apply { arrange(defaultTiles()) }
        assertTrue(full.spans.size >= 3)
        for ((id, pos, size) in listOf(
            Triple("clock", 0 to 0, 3 to 2),
            Triple("weather", 0 to 2, 1 to 1),
            Triple("music", 1 to 2, 2 to 1)
        )) {
            val s = full.spans.first { it.tile.id == id }
            assertEquals(listOf(pos.first, pos.second, size.first, size.second),
                listOf(s.x, s.y, s.w, s.h))
        }
        assertEquals(4, full.bottomRow)

        val short = Layout(3, 3, paged = false, vertical = true).apply { arrange(defaultTiles()) }
        assertEquals(2, short.spans.first { it.tile.id == "music" }.y)
        assertEquals(4, short.bottomRow)
    }

    @Test fun otherHomePresetsKeepTheirOwnTiles() {
        val minimal = GarahoGrid.buildDefaultLayoutByIds(installedIds, HomeLayoutPreset.MINIMAL_TRANSPARENT)
        assertTrue(minimal.any { it.id == "calendar" })
        assertTrue(minimal.any { it.id == "control_center" })
        assertTrue(minimal.any { it.id == "weather" })
        assertTrue(minimal.any { it.id == "music" })
        assertTrue(minimal.any { it.app })

        val info = GarahoGrid.buildDefaultLayoutByIds(emptyList(), HomeLayoutPreset.INFO_FIRST)
        assertEquals(setOf("clock", "alarm", "calendar", "weather", "music", "control_center"),
            info.map { it.id }.toSet())

        val appFirst = GarahoGrid.buildDefaultLayoutByIds(installedIds, HomeLayoutPreset.APP_FIRST)
        assertEquals("clock", appFirst.first().id)
        assertTrue(appFirst.size > 1)
        assertTrue(appFirst.drop(1).all { it.id != "clock" })
    }

    @Test fun axisMemoryPreservesColumnAcrossWideRows() {
        // top-right (col 2) -> full-width wide row -> bottom-right (col 2): the anchor
        // column must drive the choice, not the first tile of the row.
        val spans = listOf(
            Span(Tile("top-right", 1, 1, 2, 0), 1, 1, 2, 0),
            Span(Tile("wide", 3, 1, 0, 1), 3, 1, 0, 1),
            Span(Tile("bottom-left", 1, 1, 0, 2), 1, 1, 0, 2),
            Span(Tile("bottom-right", 1, 1, 2, 2), 1, 1, 2, 2)
        )
        val nav = FocusNavigator()
        nav.focusTile(spans[0])
        assertEquals(2.5f, nav.anchorX, 0.01f)
        assertEquals(FocusTarget.TileFocus("wide"), nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4))
        assertEquals(2.5f, nav.anchorX, 0.01f)
        assertEquals(FocusTarget.TileFocus("bottom-right"), nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4))
    }

    @Test fun verticalNavigationWalksTheDefaultRowsAndStopsAtTheBottom() {
        val spans = defaultSpans()
        val nav = FocusNavigator()
        nav.focusTile(spans.first { it.tile.id == "weather" })
        assertEquals(0.5f, nav.anchorX, 0.01f)
        val row3Left = spans.first { it.x == 0 && it.y == 3 }.tile.id
        assertEquals(FocusTarget.TileFocus(row3Left), nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4))
        // Already on the bottom row: Down stays on row3Left (no wrap).
        assertEquals(FocusTarget.TileFocus(row3Left), nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4))
        assertEquals(FocusTarget.TileFocus("weather"), nav.move(GarahoKey.DPAD_UP, spans, 0, 4))
        assertEquals(FocusTarget.TileFocus("clock"), nav.move(GarahoKey.DPAD_UP, spans, 0, 4))
        assertEquals(FocusTarget.StatusBar, nav.move(GarahoKey.DPAD_UP, spans, 0, 4))
    }

    @Test fun topRowUpEntersStatusBarAndDownReturnsCleanly() {
        val spans = defaultSpans()
        val nav = FocusNavigator()

        // Enter default state via Down -> topmost first tile (Clock at 0,0)
        assertEquals(FocusTarget.TileFocus("clock"), nav.enterFromDefault(spans, 0, 4, fromTop = true))

        // Pressing Up at top row enters StatusBar
        assertEquals(FocusTarget.StatusBar, nav.move(GarahoKey.DPAD_UP, spans, 0, 4))
        // Continuing Up stays at StatusBar (never triggers OK or wraps)
        assertEquals(FocusTarget.StatusBar, nav.move(GarahoKey.DPAD_UP, spans, 0, 4))
        // Pressing Down returns to top row near remembered anchorX (Clock)
        assertEquals(FocusTarget.TileFocus("clock"), nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4))
    }

    @Test fun numeric3x4And3x3PositionalResolutionRespectsMultiCellRule() {
        val spans = defaultSpans()
        fun hit(key: GarahoKey, rows: Int = 4, any: Boolean = true) =
            FocusNavigator.resolveNumericTile(key, spans, 3, rows, 0, multiCellAnyKey = any)?.tile?.id

        // 3x2 Clock covers keys 1,2,3 (row 0) and 4,5,6 (row 1).
        assertEquals("clock", hit(GarahoKey.DIGIT_1))
        assertEquals("clock", hit(GarahoKey.DIGIT_2))
        assertEquals("clock", hit(GarahoKey.DIGIT_3))
        assertEquals("clock", hit(GarahoKey.DIGIT_4))
        assertEquals("clock", hit(GarahoKey.DIGIT_5))
        assertEquals("clock", hit(GarahoKey.DIGIT_6))
        // Row 2: Weather 1x1 at (0,2) = key 7; Music 2x1 at (1,2)-(2,2) = keys 8, 9.
        assertEquals("weather", hit(GarahoKey.DIGIT_7))
        assertEquals("music", hit(GarahoKey.DIGIT_8))
        assertEquals("music", hit(GarahoKey.DIGIT_9))
        // Row 3: three 1x1 app shortcuts at (*, 0, #).
        val app0 = spans.first { it.x == 0 && it.y == 3 }.tile.id
        val app1 = spans.first { it.x == 1 && it.y == 3 }.tile.id
        val app2 = spans.first { it.x == 2 && it.y == 3 }.tile.id
        assertEquals(app0, hit(GarahoKey.STAR))
        assertEquals(app1, hit(GarahoKey.DIGIT_0))
        assertEquals(app2, hit(GarahoKey.POUND))

        // With multiCellAnyKey=false only a tile's top-left cell maps to it.
        assertEquals("clock", hit(GarahoKey.DIGIT_1, any = false))
        assertNull(hit(GarahoKey.DIGIT_5, any = false))
        assertEquals("weather", hit(GarahoKey.DIGIT_7, any = false))
        assertEquals("music", hit(GarahoKey.DIGIT_8, any = false))
        assertNull(hit(GarahoKey.DIGIT_9, any = false))
        assertEquals(app0, hit(GarahoKey.STAR, any = false))
        assertEquals(app1, hit(GarahoKey.DIGIT_0, any = false))
        assertEquals(app2, hit(GarahoKey.POUND, any = false))

        // 3x3 mode leaves *, 0, # unbound, and the bottom Weather row is still reachable.
        assertNull(hit(GarahoKey.STAR, rows = 3))
        assertNull(hit(GarahoKey.DIGIT_0, rows = 3))
        assertNull(hit(GarahoKey.POUND, rows = 3))
        assertEquals("weather", hit(GarahoKey.DIGIT_7, rows = 3))
        assertEquals("clock", hit(GarahoKey.DIGIT_1, rows = 3))
        assertNull("music is outside the 3x3 viewport", hit(GarahoKey.DIGIT_0, rows = 3))
    }

    @Test fun verticalLayoutSupportsEmptyOnlySwapDisplaceAndUnlimitedRows() {
        val tA = Tile("a/A", 1, 1, 0, 0)
        val tB = Tile("b/B", 1, 1, 1, 0)
        val vl = VerticalLayout(3, 4)

        // EMPTY_ONLY blocks placing A onto B's cell
        assertFalse(vl.arrange(listOf(tA, tB), moved = tA, targetCol = 1, targetRow = 0, placementMode = MovePlacementMode.EMPTY_ONLY))

        // SWAP exchanges A and B cleanly
        assertTrue(vl.arrange(listOf(tA, tB), moved = tA, targetCol = 1, targetRow = 0, placementMode = MovePlacementMode.SWAP))
        vl.commit()
        assertEquals(1 to 0, tA.col to tA.row)
        assertEquals(0 to 0, tB.col to tB.row)

        // Unlimited vertical rows (row 20 works cleanly)
        assertTrue(vl.arrange(listOf(tA, tB), moved = tA, targetCol = 2, targetRow = 20, placementMode = MovePlacementMode.DISPLACE))
        vl.commit()
        assertEquals(21, vl.bottomRow)
    }

    @Test fun oddAndEvenColumnSizeMappingFollowsSpec() {
        val appTile = Tile("com.example/Main", 4, 2)
        assertEquals(2 to 1, GarahoGrid.mapSizeForColumns(appTile, 3))
        assertEquals(2 to 1, GarahoGrid.mapSizeForColumns(appTile, 4))

        val bigClock = Tile("clock", 4, 4)
        assertEquals(3 to 3, GarahoGrid.mapSizeForColumns(bigClock, 3))
        assertEquals(3 to 3, GarahoGrid.mapSizeForColumns(bigClock, 4))

        val wideWeather = Tile("weather", 4, 2)
        assertEquals(3 to 2, GarahoGrid.mapSizeForColumns(wideWeather, 3))
        assertEquals(4 to 2, GarahoGrid.mapSizeForColumns(wideWeather, 4))

        assertNotNull(GarahoGrid.computeMetrics(240, 320, 3, 4, 40, 40, 40, 40, 20, 20, true, 1f))
    }
}
