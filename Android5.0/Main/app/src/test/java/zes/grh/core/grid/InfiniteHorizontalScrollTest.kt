package zes.grh.core.grid

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import zes.grh.garaho.SettingsModel
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.Desktop
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 无限向右 (infinite rightward) contract:
 *  - two independent axis toggles default to the vertical/down behaviour;
 *  - the horizontal layout engine mirrors the vertical one on swapped axes and never
 *    loses or overlaps a tile across a vertical ↔ horizontal reflow;
 *  - horizontal geometry fits exactly `rows` and streams columns to the right;
 *  - D-pad focus look-ahead scrolls columns, numeric pad mapping follows visible columns;
 *  - Settings, Backup and all 14 locale files expose the labels.
 */
class InfiniteHorizontalScrollTest {

    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? Set<String>)?.toMutableSet() ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    /** Unit tests run with the module dir (app/) as CWD; accept both app/ and repo root. */
    private fun projectFile(rel: String): File {
        val candidates = listOf(File("app/$rel"), File(rel), File("../app/$rel"))
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    private fun assertNoOverlap(spans: List<Span>, label: String = "spans") {
        for (i in spans.indices) for (j in i + 1 until spans.size) {
            val a = spans[i]
            val b = spans[j]
            val overlap = a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y
            assertFalse("$label overlap: ${a.tile.id}(${a.x},${a.y},${a.w}x${a.h}) / " +
                "${b.tile.id}(${b.x},${b.y},${b.w}x${b.h})", overlap)
        }
    }

    private fun hLayout(cols: Int = 3, rows: Int = 4) =
        Layout(cols, rows, paged = false, infinite = false, vertical = true, horizontal = true)

    private fun vLayout(cols: Int = 3, rows: Int = 4) =
        Layout(cols, rows, paged = false, infinite = false, vertical = true)

    private fun sampleTiles(): MutableList<Tile> = mutableListOf(
        Tile("clock", 3, 2, 0, 0),
        Tile("weather", 1, 1, 0, 2),
        Tile("music", 2, 1, 1, 2),
        Tile("app.a", 1, 1, 0, 3),
        Tile("app.b", 1, 1, 1, 3),
        Tile("app.c", 1, 1, 2, 3),
        Tile("app.d", 1, 1, 0, 4),
        Tile("app.e", 1, 1, 1, 4),
        Tile("app.f", 1, 1, 2, 4),
        Tile("app.g", 1, 1, 0, 5),
        Tile("app.h", 1, 1, 1, 5),
        Tile("app.i", 1, 1, 2, 5)
    )

    // ---------------------------------------------------------------------------------
    // Toggle policy
    // ---------------------------------------------------------------------------------

    @Test fun bothAxesDefaultToDownAndAreIndependent() {
        val p = MemoryPrefs()
        assertFalse(ScrollAxisPolicy.homeHorizontal(p))
        assertFalse(ScrollAxisPolicy.drawerHorizontal(p))
        assertEquals(ScrollAxisPolicy.Axis.VERTICAL, ScrollAxisPolicy.homeAxis(p))
        assertEquals(ScrollAxisPolicy.Axis.VERTICAL, ScrollAxisPolicy.drawerAxis(p))

        ScrollAxisPolicy.setHomeHorizontal(p, true)
        assertTrue(ScrollAxisPolicy.homeHorizontal(p))
        assertFalse("drawer axis must stay vertical", ScrollAxisPolicy.drawerHorizontal(p))
        assertEquals(ScrollAxisPolicy.KEY_HOME_HORIZONTAL, "home.scrollHorizontal")
        assertEquals(ScrollAxisPolicy.KEY_DRAWER_HORIZONTAL, "drawer.scrollHorizontal")

        ScrollAxisPolicy.toggleDrawerHorizontal(p)
        assertTrue(ScrollAxisPolicy.drawerHorizontal(p))
        assertTrue("home toggle untouched", ScrollAxisPolicy.homeHorizontal(p))

        assertFalse(ScrollAxisPolicy.toggleHomeHorizontal(p))
        assertFalse(ScrollAxisPolicy.homeHorizontal(p))
        assertTrue("drawer toggle untouched", ScrollAxisPolicy.drawerHorizontal(p))
    }

    // ---------------------------------------------------------------------------------
    // Horizontal layout engine
    // ---------------------------------------------------------------------------------

    @Test fun horizontalFlowKeepsFixedRowsAndGrowsRight() {
        val tiles = (0 until 9).map { Tile("app.$it", 1, 1) }
        val l = hLayout()
        l.arrange(tiles)
        assertTrue(l.horizontalFlow)
        assertFalse("horizontal flow is not paged", l.paged)
        assertEquals(9, l.spans.size)
        assertNoOverlap(l.spans)
        assertTrue("all rows stay inside fixed rows=4", l.spans.all { it.x >= 0 && it.y >= 0 && it.y + it.h <= 4 })
        assertTrue("overflow flows to the right", l.spans.any { it.x > 0 })
        assertEquals("9 unit tiles in 4 rows need 3 columns", 3, l.end)
        assertEquals(4, l.spans.count { it.x == 0 })
        assertEquals(4, l.spans.count { it.x == 1 })
        // commit writes horizontal flow coordinates back onto tiles (columns may exceed cols).
        l.commit()
        assertEquals(2, tiles.maxOf { it.col })
    }

    @Test fun horizontalMoveDisplacesWithoutLossOrOverlap() {
        val tiles = sampleTiles()
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        l.arrange(tiles, tiles.first { it.id == "app.a" }, 1, 2, placementMode = MovePlacementMode.DISPLACE)
        assertTrue(l.lastPlacementSucceeded)
        assertEquals(tiles.size, l.spans.size)
        assertNoOverlap(l.spans, "displace")
        assertTrue(l.spans.all { it.y >= 0 && it.y + it.h <= 4 })
        val moved = l.spans.first { it.tile.id == "app.a" }
        assertEquals(1, moved.x)
        assertEquals(2, moved.y)
    }

    @Test fun horizontalEmptyOnlyBlocksAndRestores() {
        val tiles = sampleTiles()
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        val blocker = l.spans.first { it.tile.id == "app.b" }
        l.arrange(tiles, tiles.first { it.id == "app.a" }, blocker.x, blocker.y, placementMode = MovePlacementMode.EMPTY_ONLY)
        assertFalse("empty-only must reject an occupied target", l.lastPlacementSucceeded)
        assertEquals(tiles.size, l.spans.size)
        assertNoOverlap(l.spans, "empty-only restore")
        // the rejected move never commits, so "app.a" is still somewhere valid
        assertTrue(l.spans.any { it.tile.id == "app.a" })
    }

    @Test fun horizontalSwapKeepsBothTiles() {
        val tiles = mutableListOf(Tile("a", 1, 1, 0, 0), Tile("b", 1, 1, 1, 0))
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        l.arrange(tiles, tiles[0], 1, 0, placementMode = MovePlacementMode.SWAP)
        assertTrue(l.lastPlacementSucceeded)
        assertEquals(2, l.spans.size)
        assertNoOverlap(l.spans)
        assertEquals(1 to 0, l.spans.first { it.tile.id == "a" }.let { it.x to it.y })
        assertEquals(0 to 0, l.spans.first { it.tile.id == "b" }.let { it.x to it.y })
    }

    @Test fun verticalAndHorizontalReflowAreLosslessAndNonOverlapping() {
        val tiles = sampleTiles()
        val ids = tiles.map { it.id }.toSet()

        val v = vLayout()
        v.arrange(tiles)
        v.commit()
        assertNoOverlap(v.spans, "vertical initial")
        assertTrue(v.spans.all { it.x >= 0 && it.y >= 0 && it.x + it.w <= 3 })
        assertEquals(ids, v.spans.map { it.tile.id }.toSet())

        val h = hLayout()
        h.arrange(tiles)
        h.commit()
        assertEquals("no tile may be lost switching to horizontal", ids, h.spans.map { it.tile.id }.toSet())
        assertNoOverlap(h.spans, "horizontal reflow")
        assertTrue("fixed rows clamp is respected", h.spans.all { it.x >= 0 && it.y >= 0 && it.y + it.h <= 4 })

        val v2 = vLayout()
        v2.arrange(tiles)
        v2.commit()
        assertEquals("no tile may be lost switching back", ids, v2.spans.map { it.tile.id }.toSet())
        assertNoOverlap(v2.spans, "vertical reflow back")
        assertTrue(v2.spans.all { it.x >= 0 && it.y >= 0 && it.x + it.w <= 3 })
    }

    @Test fun horizontalLayoutClampsOverTallTilesIntoFixedRows() {
        // A 1x4 tile that used to need 4 rows must still fit when only 2 fixed rows exist.
        val tiles = mutableListOf(Tile("tall", 1, 4, 0, 0), Tile("a", 1, 1, 0, 1))
        val l = hLayout(cols = 3, rows = 2)
        l.arrange(tiles)
        assertEquals(2, l.spans.size)
        assertNoOverlap(l.spans)
        assertTrue(l.spans.all { it.y >= 0 && it.y + it.h <= 2 })
    }

    // ---------------------------------------------------------------------------------
    // Geometry
    // ---------------------------------------------------------------------------------

    @Test fun horizontalGeometryFitsRowsAndStreamsColumns() {
        val tiles = (0 until 8).map { Tile("app.$it", 1, 1) }
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        val geo = Geometry(480, 854, l, false, 15f, 20f, 15f, 12f, 15f, 15f)
        assertTrue(geo.horizontal)
        assertEquals("square cells", geo.dx - geo.gx, geo.dy - geo.gy, 0.001f)
        assertTrue("4 fixed rows fit inside the viewport", geo.startY + 4 * geo.dy - geo.gy <= 854f + 0.01f)
        assertEquals("first column starts at the left margin", 15f, geo.startX, 0.01f)
        assertTrue("at least one column is visible", geo.visibleCols >= 1)
        assertEquals("two full columns fit the 480px viewport", 2, geo.visibleCols)
        assertTrue("content can scroll right", geo.horizontalLimit() > 0)
        assertTrue("no vertical overflow for a fixed-row flow", geo.verticalLimit() == 0)
        assertEquals(0, geo.col(geo.startX))
        assertEquals(0, geo.row(geo.startY))
    }

    @Test fun horizontalLimitGrowsWithExtraColumnsDuringEdit() {
        val tiles = (0 until 8).map { Tile("app.$it", 1, 1) }
        val l = hLayout()
        l.arrange(tiles)
        val geo = Geometry(480, 854, l, false, 15f, 20f, 15f, 12f, 15f, 15f)
        val base = geo.horizontalLimit(0)
        assertTrue(geo.horizontalLimit(3) >= base)
        assertEquals(geometryLimitByHand(geo, 0), base)
    }

    private fun geometryLimitByHand(geo: Geometry, extra: Int): Int =
        kotlin.math.max(0, kotlin.math.ceil(geo.startX + kotlin.math.max(3, geo.layout.end + extra) * geo.dx - geo.gx + 15f - 480f).toInt())

    @Test fun boardViewportScrollsRightClampsToLimitAndRebases() {
        val tiles = (0 until 400).map { Tile("app.$it", 1, 1) }
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        assertEquals(100, l.end)
        val geo = Geometry(480, 854, l, false, 15f, 20f, 15f, 12f, 15f, 15f)
        val vp = BoardViewport()
        vp.configure(geo, custom = false, homeCol = 0, homeRow = 0, reset = true)
        assertEquals(0L, vp.x)
        assertEquals(0L, vp.y)
        assertEquals(geo.horizontalLimit(0).toLong(), vp.maxX)
        assertEquals(0L, vp.maxY)
        assertEquals(0L, vp.homeX)
        assertEquals(0L, vp.homeY)

        vp.move(500L, 0L)
        assertEquals(500L, vp.x)
        assertEquals("horizontal flow never scrolls vertically", 0L, vp.y)

        vp.move(10_000_000L, 999L)
        assertEquals(vp.maxX, vp.x)
        assertEquals(0L, vp.y)

        // Far-right travel: the painter rebases the world origin instead of drifting floats.
        vp.move(18_000L, 0L)
        assertTrue("travel > 16384px triggers a rebase", vp.needsRebase())
        vp.rebase()
        assertEquals(18_000L, vp.baseX)
        assertEquals(0L, vp.baseY)
        assertEquals(0f, vp.shiftX, 0.001f)

        // Drop-target mapping: screen content x -> column; fixed rows map y -> row.
        vp.move(0L, 0L)
        vp.rebase()
        for (c in 0..5) {
            val screenLeft = geo.startX + c * geo.dx - vp.x
            assertEquals(c, vp.column(screenLeft - geo.startX, 1))
        }
        for (r in 0..3) {
            val screenTop = geo.startY + r * geo.dy - vp.y
            assertEquals(r, vp.row(screenTop - geo.startY, 1))
        }
        // Reset on axis/geometry change returns to the first column.
        vp.move(900L, 0L)
        vp.configure(geo, custom = false, homeCol = 0, homeRow = 0, reset = true)
        assertEquals(0L, vp.x)
        vp.configure(geo, custom = false, homeCol = 0, homeRow = 0, reset = false, extraCols = 3)
        assertTrue(vp.maxX > geo.horizontalLimit(0))
    }

    @Test fun horizontalMoveCanJumpFarRightAndStillStayInsideRows() {
        val tiles = mutableListOf(Tile("a", 1, 1, 0, 0), Tile("b", 1, 1, 1, 0))
        val l = hLayout()
        l.arrange(tiles)
        l.commit()
        l.arrange(tiles, tiles[0], 7, 3, placementMode = MovePlacementMode.DISPLACE)
        assertTrue(l.lastPlacementSucceeded)
        assertEquals(2, l.spans.size)
        assertNoOverlap(l.spans, "far jump")
        assertEquals(7 to 3, l.spans.first { it.tile.id == "a" }.let { it.x to it.y })
        assertTrue(l.spans.all { it.y + it.h <= 4 })
    }

    // ---------------------------------------------------------------------------------
    // D-pad focus look-ahead + numeric pad mapping in horizontal flow
    // ---------------------------------------------------------------------------------

    private fun rowSpans(): List<Span> = listOf(
        Span(Tile("a", 1, 1, 0, 0), 1, 1, 0, 0),
        Span(Tile("b", 1, 1, 0, 1), 1, 1, 0, 1),
        Span(Tile("c", 1, 1, 0, 2), 1, 1, 0, 2),
        Span(Tile("d", 1, 1, 1, 0), 1, 1, 1, 0),
        Span(Tile("e", 1, 1, 1, 1), 1, 1, 1, 1),
        Span(Tile("f", 1, 1, 1, 2), 1, 1, 1, 2)
    )

    @Test fun horizontalLookAheadScrollsColumnsIntoView() {
        val nav = FocusNavigator()
        val spans = rowSpans()
        // already fully visible → no scroll
        assertEquals(0, nav.computeScrollColumnFor(spans[3], 0, 2, 3))
        // one column visible → moving to column 1 reveals it
        assertEquals(1, nav.computeScrollColumnFor(spans[3], 0, 1, 3))
        // moving back left restores the left edge
        assertEquals(0, nav.computeScrollColumnFor(spans[0], 2, 2, 3))
        // a tile wider than the viewport aligns its left edge
        val wide = Span(Tile("wide", 3, 1, 0, 0), 3, 1, 0, 0)
        assertEquals(0, nav.computeScrollColumnFor(wide, 4, 2, 5))
        assertEquals(0, nav.computeScrollColumnFor(spans[3], 0, 1, 0))
    }

    @Test fun horizontalDpadMovesBetweenColumnsAndRows() {
        val nav = FocusNavigator()
        val spans = rowSpans()
        nav.focusTile(spans[0])
        val right = nav.move(GarahoKey.DPAD_RIGHT, spans, 0, 4, horizontal = true, viewportLeftColumn = 0, viewportCols = 2)
        assertEquals(FocusTarget.TileFocus("d"), right)
        val down = nav.move(GarahoKey.DPAD_DOWN, spans, 0, 4, horizontal = true, viewportLeftColumn = 0, viewportCols = 2)
        assertEquals(FocusTarget.TileFocus("e"), down)
        val left = nav.move(GarahoKey.DPAD_LEFT, spans, 0, 4, horizontal = true, viewportLeftColumn = 0, viewportCols = 2)
        assertEquals(FocusTarget.TileFocus("b"), left)
    }

    @Test fun horizontalDpadEntersFromVisibleColumnOnly() {
        val nav = FocusNavigator()
        val spans = rowSpans()
        // From default state, RIGHT enters at the first visible (leftmost/topmost) tile.
        val first = nav.move(GarahoKey.DPAD_RIGHT, spans, 0, 4, horizontal = true, viewportLeftColumn = 1, viewportCols = 1)
        assertEquals(FocusTarget.TileFocus("d"), first)
        nav.clear()
        val left = nav.move(GarahoKey.DPAD_LEFT, spans, 0, 4, horizontal = true, viewportLeftColumn = 1, viewportCols = 1)
        assertEquals(FocusTarget.TileFocus("f"), left)
    }

    @Test fun horizontalNumericPadFollowsVisibleColumns() {
        assertEquals("1", FocusNavigator.badgeLabelForCell(0, 0, 3, 4, 0, horizontal = true, viewportLeftColumn = 0))
        assertEquals("4", FocusNavigator.badgeLabelForCell(0, 1, 3, 4, 0, horizontal = true, viewportLeftColumn = 0))
        assertEquals("2", FocusNavigator.badgeLabelForCell(1, 0, 3, 4, 0, horizontal = true, viewportLeftColumn = 0))
        assertEquals("", FocusNavigator.badgeLabelForCell(0, 0, 3, 4, 0, horizontal = true, viewportLeftColumn = 1))
        assertEquals("1", FocusNavigator.badgeLabelForCell(1, 0, 3, 4, 0, horizontal = true, viewportLeftColumn = 1))
        assertEquals("*", FocusNavigator.badgeLabelForCell(1, 3, 3, 4, 0, horizontal = true, viewportLeftColumn = 1))
        assertEquals("0", FocusNavigator.badgeLabelForCell(2, 3, 3, 4, 0, horizontal = true, viewportLeftColumn = 1))

        val spans = listOf(
            Span(Tile("a", 1, 1, 2, 1), 1, 1, 2, 1),
            Span(Tile("b", 1, 1, 2, 2), 1, 1, 2, 2)
        )
        // keypad "4" = index 3 → relCol 0, relRow 1 → column 2 + 0, row 1
        val hit = FocusNavigator.resolveNumericTile(
            GarahoKey.DIGIT_4, spans, 3, 4, 0,
            horizontal = true, viewportLeftColumn = 2
        )
        assertEquals("a", hit?.tile?.id)
        // "5" = index 4 → relCol 1, relRow 1 → column 3 (no span)
        assertTrue(FocusNavigator.resolveNumericTile(
            GarahoKey.DIGIT_5, spans, 3, 4, 0, horizontal = true, viewportLeftColumn = 2
        ) == null)
    }

    // ---------------------------------------------------------------------------------
    // App Drawer horizontal policy
    // ---------------------------------------------------------------------------------

    @Test fun drawerHorizontalGridNumericPadMatchesVisibleColumns() {
        // 3 columns × 4 rows visible, left column = 2: keypad "1" is (2,0), "4" is (2,1),
        // "2" is (3,0), "#" is (4,3).
        assertEquals(2 * 4 + 0, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.DIGIT_1, 2, 3, 4))
        assertEquals(2 * 4 + 1, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.DIGIT_4, 2, 3, 4))
        assertEquals(3 * 4 + 0, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.DIGIT_2, 2, 3, 4))
        assertEquals(4 * 4 + 3, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.POUND, 2, 3, 4))
        assertEquals(-1, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.DIGIT_1, 2, 4, 4))
        assertEquals(-1, zes.grh.garaho.DrawerKeyPolicy.horizontalGridLaunchIndex(GarahoKey.DIGIT_1, 2, 3, 3))
    }

    // ---------------------------------------------------------------------------------
    // Desktop wiring: the two toggles are independent, reflow is lossless
    // ---------------------------------------------------------------------------------

    @Test fun desktopAxisSwitchIsLosslessAndIndependentOfDrawerToggle() {
        val p = MemoryPrefs()
        p.edit().putInt("cols", 3).putInt("rows", 4).apply()
        val d = Desktop(p)
        d.tiles = sampleTiles()
        d.reflow()
        assertEquals(12, d.layout.spans.size)
        assertFalse(d.layout.horizontalFlow)
        assertNoOverlap(d.layout.spans, "desktop vertical")

        ScrollAxisPolicy.setDrawerHorizontal(p, true)
        d.reflow()
        assertFalse("drawer toggle must not change Home", d.layout.horizontalFlow)

        ScrollAxisPolicy.setHomeHorizontal(p, true)
        d.reflow()
        assertTrue(d.layout.horizontalFlow)
        assertEquals(12, d.layout.spans.size)
        assertNoOverlap(d.layout.spans, "desktop horizontal")
        assertTrue("homeRows fixed", d.layout.spans.all { it.y >= 0 && it.y + it.h <= 4 })

        ScrollAxisPolicy.setHomeHorizontal(p, false)
        d.reflow()
        assertFalse(d.layout.horizontalFlow)
        assertEquals(12, d.layout.spans.size)
        assertNoOverlap(d.layout.spans, "desktop vertical again")
        assertTrue(d.layout.spans.all { it.x >= 0 && it.x + it.w <= 3 })
    }

    // ---------------------------------------------------------------------------------
    // Settings / Backup / locale contracts
    // ---------------------------------------------------------------------------------

    @Test fun settingsExposeBothIndependentScrollDirectionRows() {
        val layoutIds = SettingsModel.page("layout")!!.nodes.map { it.id }
        val drawerIds = SettingsModel.page("drawer")!!.nodes.map { it.id }
        assertTrue("home_scroll_direction" in layoutIds)
        assertTrue("drawer_scroll_direction" in drawerIds)
        assertTrue(layoutIds.indexOf("home_scroll_direction") > layoutIds.indexOf("grid_aspect"))
        assertTrue(drawerIds.indexOf("drawer_scroll_direction") > drawerIds.indexOf("drawer_rows"))
        // No duplicate ownership anywhere in the settings tree.
        val all = SettingsModel.ALL_PAGES.flatMap { it.nodes }.map { it.id }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun backupCatalogWhitelistsBothAxisPrefsWithVerticalDefaults() {
        val fields = BackupCatalog.leaves.values.flatMap { it.keys }.toSet()
        assertTrue("home.scrollHorizontal" in fields)
        assertTrue("drawer.scrollHorizontal" in fields)
        assertEquals(false, BackupCatalog.defaultValue("home.scrollHorizontal"))
        assertEquals(false, BackupCatalog.defaultValue("drawer.scrollHorizontal"))
    }

    @Test fun settingsScreenWiresTheTwoDirectionRowsToThePolicy() {
        val src = projectFile("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt").readText()
        for (token in listOf(
            "\"home_scroll_direction\"", "\"drawer_scroll_direction\"",
            "ScrollAxisPolicy.homeHorizontal", "ScrollAxisPolicy.drawerHorizontal",
            "ScrollAxisPolicy.setHomeHorizontal", "ScrollAxisPolicy.setDrawerHorizontal",
            "scroll_axis_home_direction", "scroll_axis_drawer_direction"
        )) assertTrue("missing settings wiring token: $token", src.contains(token))
    }

    @Test fun all14LocalesDefineScrollAxisLabels() {
        val dirs = listOf(
            "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
            "values-vi", "values-mn", "values-ug"
        )
        val expected = setOf(
            "scroll_axis_home_direction", "scroll_axis_drawer_direction",
            "scroll_axis_down", "scroll_axis_right"
        )
        val english = linkedMapOf<String, String>()
        val dbf = DocumentBuilderFactory.newInstance()
        for (dir in dirs) {
            val f = projectFile("src/main/res/$dir/garaho_scroll_axis.xml")
            assertTrue("missing locale file: $f", f.isFile)
            val doc = dbf.newDocumentBuilder().parse(f)
            val nodes = doc.getElementsByTagName("string")
            val keys = linkedMapOf<String, String>()
            for (i in 0 until nodes.length) {
                val n = nodes.item(i)
                keys[n.attributes.getNamedItem("name").nodeValue] = n.textContent ?: ""
            }
            assertEquals("$dir scroll-axis key set", expected, keys.keys)
            for (v in keys.values) assertTrue("$dir has a blank label", v.isNotBlank())
            if (dir == "values") english.putAll(keys)
            if (dir in listOf("values-ja", "values-ko", "values-zh-rCN", "values-zh-rTW")) {
                assertFalse("$dir must not fall back to English labels", keys == english)
            }
        }
    }

    @Test fun horizontalWiringContractsRemainInSource() {
        fun src(rel: String) = projectFile("src/main/java/zes/grh/$rel").readText()
        val board = src("core/grid/Board.kt")
        for (t in listOf("horizontalLimit", "scrollToColumn", "currentLeftColumn", "horizontalFlow", "geo.horizontal")) {
            assertTrue("Board missing $t", board.contains(t))
        }
        val drawer = src("garaho/GarahoDrawerView.kt")
        for (t in listOf("ScrollAxisPolicy.drawerHorizontal", "horizontalGridLaunchIndex", "contentRectFor", "onTouchEvent(event: MotionEvent)")) {
            assertTrue("Drawer missing $t", drawer.contains(t))
        }
        val gestures = src("ui/launcher/HomeTouchGestures.kt")
        assertTrue("HomeTouchGestures missing horizontalHome", gestures.contains("horizontalHome"))
        assertTrue("Desktop missing horizontal axis flag", src("ui/launcher/Desktop.kt").contains("horizontal = ScrollAxisPolicy.homeHorizontal(p)"))
    }
}
