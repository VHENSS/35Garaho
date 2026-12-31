package zes.grh.core.grid

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.min

class SpaceLayoutTest {
    private val edge = Layout.MAX_SPACE_CELL
    private fun space() = Layout(6, 4, paged = true, infinite = true)
    private fun restore(tiles: List<Tile>) =
        Tile.parse(JSONArray(JSONArray(tiles.map { it.json() }).toString()))

    private fun verify(layout: Layout, count: Int) {
        assertEquals(count, layout.spans.size)
        val used = HashSet<Pair<Int, Int>>()
        for (s in layout.spans) {
            assertEquals(s.tile.w, s.w)
            assertEquals(s.tile.h, s.h)
            for (x in s.x until s.x + s.w) for (y in s.y until s.y + s.h) {
                assertTrue(x in -edge..edge && y in -edge..edge)
                assertTrue("collision at $x,$y", used.add(x to y))
            }
        }
    }

    @Test fun legacyTilesSeedSpaceOnceThenCoordinatesSurviveIndependentEdits() {
        val tile = Tile("clock", 4, 2, 8, 2)
        assertFalse(tile.json().has("spaceX"))
        val layout = space()
        assertFalse(layout.paged)
        layout.arrange(listOf(tile))
        assertNull(tile.spaceX)
        layout.commit()
        assertEquals(8 to 2, tile.spaceX to tile.spaceY)
        layout.arrange(listOf(tile), tile, -1, -1)
        layout.commit()
        assertEquals(8 to 2, tile.col to tile.row)
        val normal = Layout(12, 8, true)
        normal.arrange(listOf(tile), tile, 4, 6)
        normal.commit()
        val restored = restore(listOf(tile))
        assertEquals(4 to 6, restored.single().let { it.col to it.row })
        layout.arrange(restored)
        assertEquals(-1 to -1, layout.spans.single().let { it.x to it.y })
    }

    @Test fun signedBlocksHandleFarCoordinatesChunkEdgesAndOrdinaryKeyAliases() {
        val points = listOf(0 to 16, 1 to 0, -1 to 0, 0 to -16, -edge to edge, edge to -edge, edge to edge)
        val tiles = points.mapIndexed { i, (x, y) -> Tile("sample.t$i/.Main", 1, 1, spaceX = x, spaceY = y) }
        val layout = space()
        layout.arrange(tiles)
        assertEquals(points, layout.spans.map { it.x to it.y })
        for (corner in listOf(-17, -1, 15, 999983)) {
            val group = listOf(Tile("widget/48", 8, 8, spaceX = corner, spaceY = corner)) +
                List(32) { Tile("test.app$it/.A", 2, 2, spaceX = corner+1, spaceY = corner+1) }
            layout.arrange(group)
            verify(layout, group.size)
            layout.commit()
            assertEquals(group, restore(group))
        }
    }

    @Test fun swapResizeAndClampPreserveOtherPositionsAndTheFullWidgetSize() {
        val widget = Tile("widget/7", 2, 2, 2, 0, 800, -600)
        val other = Tile("drawer", 2, 2, 4, 0, -300, 400)
        val neighbour = Tile("settings", 2, 2, 6, 0, -298, 400)
        val tiles = listOf(widget, other, neighbour)
        val layout = space()
        layout.arrange(tiles, widget, -300, 400)
        layout.commit()
        assertEquals(800 to -600, other.spaceX to other.spaceY)
        widget.w = 8
        widget.h = 8
        layout.arrange(tiles, widget, -300, 400)
        verify(layout, tiles.size)
        layout.commit()
        assertEquals(-300 to 400, widget.spaceX to widget.spaceY)
        assertTrue(neighbour.spaceX!! in -306..-290 && neighbour.spaceY!! in 392..408)
        layout.arrange(tiles, widget, Int.MIN_VALUE, Int.MAX_VALUE)
        verify(layout, tiles.size)
        layout.commit()
        assertEquals(-edge to edge-7, widget.spaceX to widget.spaceY)
        assertEquals(2 to 0, widget.col to widget.row)
        assertEquals(tiles, restore(tiles))
    }

    @Test fun newTilesStartAtCustomHomeAndSpillLeftWhenTheRightEdgeIsFull() {
        val layout = space()
        val existing = Tile("clock", 4, 4, spaceX = edge-3, spaceY = -400)
        val tiles = listOf(existing, Tile("settings"), Tile("drawer"))
        layout.arrange(tiles, freshX = edge-5, freshY = -400)
        layout.commit()
        assertEquals(edge-5 to -400, tiles[1].spaceX to tiles[1].spaceY)
        assertEquals(edge-5 to -398, tiles[2].spaceX to tiles[2].spaceY)
        val expanded = tiles + Tile("widget/13")
        layout.arrange(expanded, freshX = edge-5, freshY = -400)
        verify(layout, expanded.size)
        layout.commit()
        assertEquals(edge-7 to -400, expanded.last().spaceX to expanded.last().spaceY)
        layout.compact(expanded)
        verify(layout, expanded.size)
        assertTrue(layout.spans.all { it.x >= edge-10 && it.y < -390 })
    }

    @Test fun homeRequiresCompleteTilesAndAtLeastOneOccupant() {
        val layout = space()
        layout.arrange(listOf(
            Tile("clock", 4, 4, spaceX = -6, spaceY = -4),
            Tile("settings", 2, 2, spaceX = -2, spaceY = -2),
            Tile("drawer", 2, 2, spaceX = 0, spaceY = 0)
        ))
        assertTrue(layout.validHome(-6, -4))
        assertTrue(layout.validHome(0, 0))
        assertFalse(layout.validHome(-5, -4))
        assertFalse(layout.validHome(-7, -4))
        assertFalse(layout.validHome(-6, -3))
        assertFalse(layout.validHome(-6, -5))
        assertFalse(layout.validHome(2, 2))
        assertFalse(layout.validHome(Int.MAX_VALUE, Int.MIN_VALUE))
    }

    @Test fun fullHomeGridFitsAndIsCentredInBothOrientations() {
        for ((w, h) in listOf(1600 to 800, 800 to 1600)) {
            val layout = space()
            val g = Geometry(w, h, layout, false, 22f, 32f, 30f, 42f, 8f, 12f)
            val side = min((w-52f-5*8)/6, (h-74f-3*12)/4)
            assertEquals(side, g.ux, .001f)
            assertEquals(side, g.uy, .001f)
            assertEquals(g.startX-22, w-30-g.x(5)-side, .001f)
            assertEquals(g.startY-32, h-42-g.startY-3*g.dy-side, .001f)
            assertEquals(-10, g.col(g.x(-10)))
        }
    }

    @Test fun rejectInvalidOrIncompleteSpaceCoordinatesAndMalformedHostIds() {
        fun rejected(tile: org.json.JSONObject) {
            assertTrue(runCatching { Tile.parse(JSONArray().put(tile)) }.isFailure)
        }
        val tile = Tile("widget/13", spaceX = -1, spaceY = 0)
        rejected(tile.json().apply { remove("spaceX") })
        rejected(tile.json().put("spaceY", -edge-1))
        rejected(tile.json().put("spaceX", edge+1))
        rejected(tile.json().put("spaceY", .5))
        rejected(tile.json().put("spaceX", "10"))
        for (id in listOf("widget/0", "widget/abc", "widget/-1", "widget/2147483648")) {
            rejected(tile.json().put("id", id))
        }
    }
}
