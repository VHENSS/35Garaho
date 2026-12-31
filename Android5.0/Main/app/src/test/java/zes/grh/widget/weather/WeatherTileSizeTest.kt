package zes.grh.widget.weather

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.Layout
import zes.grh.core.grid.Tile

class WeatherTileSizeTest {
    @Test
    fun weatherSupports2x2_4x2_4x4() {
        val supported = Tile("weather").sizes()
        for (size in listOf(1 to 1, 2 to 2, 3 to 1, 3 to 2, 3 to 3, 4 to 2, 4 to 4)) {
            assertTrue("weather supports $size", size in supported)
            val tile = Tile("weather", size.first, size.second)
            val parsed = Tile.parse(JSONArray().put(tile.json())).single()
            assertEquals(size, parsed.w to parsed.h)
        }
        assertEquals(4 to 2, Tile("weather", 4, 2).let { it.w to it.h })
    }

    @Test
    fun weatherSpansFollowStoredSize() {
        fun span(w: Int, h: Int, cols: Int = 12, rows: Int = 8, paged: Boolean = false) =
            Layout(cols, rows, paged).apply { arrange(listOf(Tile("weather", w, h, 0, 0))) }
                .spans.single().let { it.w to it.h }
        assertEquals(2 to 2, span(2, 2))
        assertEquals(4 to 2, span(4, 2))
        assertEquals(4 to 4, span(4, 4))
        // A 4×4 weather tile still shrinks to the largest size a short grid allows.
        assertEquals(4 to 2, span(4, 4, rows = 2))
        assertEquals(2 to 2, span(4, 2, cols = 2, rows = 2, paged = true))
    }

    @Test
    fun appTilesAcceptWideSizesAndKeepStoredAspect() {
        val app = "sample.app/.Main"
        val appSizes = Tile(app).sizes()
        for (size in listOf(1 to 1, 2 to 2, 2 to 1, 4 to 2, 1 to 2, 2 to 4, 3 to 1, 3 to 2, 3 to 3, 4 to 4, 8 to 8)) {
            assertTrue("app supports $size", size in appSizes)
            val parsed = Tile.parse(JSONArray().put(Tile(app, size.first, size.second).json())).single()
            assertEquals(size, parsed.w to parsed.h)
        }
        fun span(w: Int, h: Int, cols: Int = 12, rows: Int = 8, paged: Boolean = false) =
            Layout(cols, rows, paged).apply { arrange(listOf(Tile(app, w, h, 0, 0))) }
                .spans.single().let { it.w to it.h }
        assertEquals(4 to 2, span(4, 2))
        assertEquals(2 to 1, span(2, 1))
        assertEquals(2 to 2, span(2, 2))
        assertEquals(1 to 1, span(1, 1))
        assertEquals(1 to 2, span(1, 2))
        assertEquals(4 to 4, span(4, 4))
        assertEquals(8 to 8, span(8, 8, paged = true))
        assertEquals(1 to 1, span(2, 2, rows = 1))
        assertEquals(2 to 1, span(4, 2, cols = 2, rows = 2, paged = true))
        assertEquals(4 to 1, span(4, 2, rows = 1))
        assertEquals(1 to 1, span(2, 1, cols = 1, paged = true))
        assertTrue((1 to 1) in Tile("drawer").sizes() && (2 to 2) in Tile("drawer").sizes())
        assertTrue((1 to 1) in Tile("settings").sizes() && (2 to 2) in Tile("settings").sizes())
        assertTrue((1 to 1) in Tile("control_center").sizes() && (2 to 2) in Tile("control_center").sizes())
        assertTrue((1 to 1) in Tile("alarm").sizes() && (4 to 2) in Tile("alarm").sizes())
        assertTrue((3 to 1) in Tile("music").sizes() && (4 to 2) in Tile("music").sizes())
        assertTrue((2 to 1) in Tile("controls").sizes() && (4 to 2) in Tile("controls").sizes())
    }

    @Test
    fun squareAppTilesStaySquareInSmallGrids() {
        // Mirrors LayoutTest's app invariant: a stored square app tile must not turn
        // into a wide bar when a small grid reduces its visible span.
        for (cols in 1..15) for (rows in 1..15) for (paged in listOf(false, true)) {
            val layout = Layout(cols, rows, paged)
            val tiles = listOf(Tile("a.app/.A", 2, 2, 0, 0), Tile("b.app/.B", 1, 1, 0, 0))
            layout.arrange(tiles)
            for (s in layout.spans.filter { it.tile.app }) {
                assertEquals("cols=$cols rows=$rows paged=$paged ${s.tile.id}", s.w, s.h)
            }
        }
    }
}
