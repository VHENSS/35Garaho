package zes.grh.core.grid

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.min

class LayoutTest {
    private val modes = listOf(false, true)

    private fun mixedTiles(): List<Tile> = listOf(
        Tile("clock", 4, 4, 0, 0), Tile("calendar", 4, 4, 4, 0),
        Tile("weather", 4, 2, 0, 4), Tile("alarm", 4, 2, 0, 6),
        Tile("music", 4, 4), Tile("controls", 4, 2), Tile("settings"), Tile("drawer", 1, 1)
    ) + List(33) { i ->
        val side = 1 + i % 2
        Tile("example.app$i/.Main", side, side)
    }

    private fun verify(layout: Layout, source: List<Tile>) {
        val tag = "cols=" + layout.cols + ", rows=" + layout.rows + ", paged=" + layout.paged
        assertEquals(tag, source.size, layout.spans.size)
        assertEquals(tag, source.map { it.id }.toSet(), layout.spans.map { it.tile.id }.toSet())
        // Independent lookup by cell coordinates, including row 14 and page boundaries.
        val used = mutableSetOf<Pair<Int, Int>>()
        for (s in layout.spans) {
            assertTrue(tag, s.w in 1..s.tile.w && s.h in 1..s.tile.h)
            assertTrue(tag, s.x >= 0 && s.y >= 0 && s.y + s.h <= layout.rows)
            if (layout.paged) assertEquals(tag, s.x / layout.cols, (s.x + s.w - 1) / layout.cols)
            if (s.tile.app) assertEquals(tag, s.w, s.h)
            for (x in s.x until s.x + s.w) for (y in s.y until s.y + s.h) {
                assertTrue("$tag collision at $x,$y", used.add(x to y))
            }
        }
        assertEquals(tag, (used.maxOfOrNull { it.first } ?: -1) + 1, layout.end)
    }

    @Test fun allGridSizesKeepDistinctCellsDuringDragAndRestore() {
        for (columns in 1..16) for (rows in 1..16) for (paged in modes) {
            val layout = Layout(columns, rows, paged)
            val items = mixedTiles()
            val before = items.map { it.copy() }
            layout.arrange(items)
            verify(layout, items)
            assertEquals(before, items)
            layout.commit()

            val moving = items.first()
            val target = 2 * columns - 1
            layout.arrange(items, moving, target, rows)
            verify(layout, items)
            val active = layout.spans.single { it.tile.id == moving.id }
            assertEquals(if (paged) 2 * columns - active.w else target, active.x)
            assertEquals(rows - active.h, active.y)
            layout.commit()

            val restored = Tile.parse(JSONArray(JSONArray(items.map { it.json() }).toString()))
            assertEquals(items, restored)
            val reopened = Layout(columns, rows, paged)
            reopened.arrange(restored)
            assertEquals(layout.spans.associateBy { it.tile.id }, reopened.spans.associateBy { it.tile.id })
        }
    }

    @Test fun geometryMatchesAvailableSpaceInBothOrientationsAndModes() {
        val left = 21f
        val top = 11f
        val right = 33f
        val bottom = 27f
        val gapX = 13f
        val gapY = 7f
        val eps = .002f
        for ((width, height) in listOf(1280 to 768, 768 to 1280)) {
            val aw = width - left - right
            val ah = height - top - bottom
        for (columns in 1..16) for (rows in 1..16) for (paged in modes) {
                val layout = Layout(columns, rows, paged)
                // Anchor the final occupied column on page three.
                layout.arrange(listOf(Tile("drawer", 1, 1, columns * 3 - 1, rows - 1)))
                for (stretch in modes) {
                    val g = Geometry(width, height, layout, stretch, left, top, right, bottom, gapX, gapY)
                    val cellW = (aw - (columns - 1) * gapX) / columns
                    val cellH = (ah - (rows - 1) * gapY) / rows
                    val square = if (paged) min(cellW, cellH) else cellH
                    assertEquals(if (stretch) cellW else square, g.ux, eps)
                    assertEquals(if (stretch) cellH else square, g.uy, eps)
                    if (!stretch) assertEquals(g.ux, g.uy, 0f)
                    val rightSlack = width - right - (g.x(columns - 1) + g.ux)
                    val bottomSlack = height - bottom - (g.startY + rows * g.uy + (rows - 1) * gapY)
                    if (stretch) {
                        assertEquals(left, g.startX, eps)
                        assertEquals(top, g.startY, eps)
                        assertEquals(0f, rightSlack, eps)
                        assertEquals(0f, bottomSlack, eps)
                    }
                    if (paged) {
                        assertEquals(g.startX - left, rightSlack, eps)
                        assertEquals(g.startY - top, bottomSlack, eps)
                        assertEquals(3, g.pages)
                        assertEquals(width * 2, g.limit)
                        assertEquals(g.startX + width, g.x(columns), eps)
                    } else {
                        assertEquals(left, g.startX, eps)
                        assertEquals(top, g.startY, eps)
                        assertEquals(g.dx, g.x(columns) - g.x(columns - 1), eps)
                        val end = g.x(layout.end - 1) + g.ux + right
                        assertEquals(ceil(end - width).coerceAtLeast(0f), g.limit.toFloat(), 1f)
                    }
                    for (col in 0 until layout.end) assertEquals(col, g.col(g.x(col)))
                }
            }
        }
    }

    @Test fun smallestPageRetainsOriginalSizesAndLargestPageFillsEveryCell() {
        val tiny = Layout(1, 1, true)
        val tiles = mixedTiles()
        tiny.arrange(tiles)
        assertTrue(tiny.spans.all { it.w == 1 && it.h == 1 })
        assertEquals(tiles.size, tiny.end)
        assertEquals(4 to 4, tiles.first().let { it.w to it.h })
        val continuous = Layout(1, 1, false)
        continuous.arrange(tiles)
        assertEquals(4, continuous.spans.single { it.tile.id == "weather" }.w)
        assertTrue(continuous.spans.all { it.h == 1 })

        val dots = List(226) { Tile("sample.app$it/.Entry", 1, 1) }
        val big = Layout(15, 15, true)
        big.arrange(dots)
        verify(big, dots)
        assertEquals(14 to 14, big.spans[224].let { it.x to it.y })
        assertEquals(15 to 0, big.spans.last().let { it.x to it.y })
        for (stretch in modes) {
            val tight = Geometry(320, 360, big, stretch, 120f, 120f, 120f, 120f, 40f, 40f)
            assertTrue(tight.ux > 0 && tight.uy > 0)
            assertTrue(tight.gx < 40 && tight.gy < 40)
            assertEquals(2, tight.pages)
            assertEquals(320, tight.limit)
        }
    }

    @Test fun collisionSwapsOneTileAndReflowsSeveralWithoutOverlap() {
        for (paged in modes) {
            val layout = Layout(4, 4, paged)
            val a = Tile("one/.A", 2, 2, 0, 0)
            val b = Tile("two/.B", 2, 2, 2, 0)
            val other = Tile("drawer", 1, 1, 6, 1)
            val small = List(4) { i -> Tile("small$i/.App", 1, 1, i % 2, 2 + i / 2) }
            val items = listOf(a, b, other) + small
            layout.arrange(items, a, 2, 0)
            layout.commit()
            assertEquals(2 to 0, a.col to a.row)
            assertEquals(0 to 0, b.col to b.row)
            layout.arrange(items, a, 0, 2)
            layout.commit()
            verify(layout, items)
            assertEquals(0 to 2, a.col to a.row)
            assertEquals(6 to 1, other.col to other.row)
            assertTrue(small.all { it.col >= 2 || it.row < 2 })
            layout.arrange(items, a, -1, -1)
            layout.commit()
            assertEquals(0 to 0, a.col to a.row)
            verify(layout, items)
        }
    }

    @Test fun invalidDimensionsAndTileRecordsAreRejected() {
        for (n in listOf(0, 17)) {
            assertThrows(IllegalArgumentException::class.java) { Layout(n, 1, true) }
            assertThrows(IllegalArgumentException::class.java) { Layout(1, n, false) }
        }
        for (record in listOf(Tile("clock", 5, 5), Tile("controls", 4, 4), Tile("settings", 2, 2, 0, 20001),
            Tile("drawer", 1, 1, 20001, 0), Tile("invalid"))) {
            assertThrows(IllegalArgumentException::class.java) { Tile.parse(JSONArray().put(record.json())) }
        }
        val duplicate = Tile("app/.Activity").json()
        assertThrows(IllegalArgumentException::class.java) { Tile.parse(JSONArray().put(duplicate).put(duplicate)) }
    }

    @Test fun emptyDesktopHasNoScrollableExtent() {
        for (paged in modes) {
            val layout = Layout(15, 15, paged)
            layout.arrange(emptyList())
            val g = Geometry(1024, 600, layout, false, 0f, 0f, 0f, 0f, 0f, 0f)
            assertEquals(1, g.pages)
            assertEquals(0, g.limit)
            assertEquals(0, layout.end)
        }
    }

    @Test fun tile8x8WorksInContinuousPagedInfiniteAndRoundTrips() {
        val bigApp = Tile("example.big/.Main", 8, 8, 0, 0)
        val bigWidget = Tile("widget/42", 8, 8, 8, 0)
        val neighbor = Tile("example.small/.Main", 2, 2, 0, 0)
        // 1. Default continuous-scroll tablet grid (12x8): must preserve full 8x8 span!
        val continuous12x8 = Layout(12, 8, false)
        continuous12x8.arrange(listOf(bigApp.copy(), bigWidget.copy(), neighbor.copy()))
        assertEquals(8 to 8, continuous12x8.spans.single { it.tile.id == bigApp.id }.let { it.w to it.h })
        assertEquals(8 to 8, continuous12x8.spans.single { it.tile.id == bigWidget.id }.let { it.w to it.h })
        verify(continuous12x8, listOf(bigApp.copy(), bigWidget.copy(), neighbor.copy()))

        // 2. 8x8 grid preset in both continuous and paged modes
        for (paged in modes) {
            val grid8x8 = Layout(8, 8, paged)
            val a = Tile("example.big/.Main", 8, 8)
            val b = Tile("example.other/.Main", 2, 2)
            grid8x8.arrange(listOf(a, b), a, 0, 0)
            verify(grid8x8, listOf(a, b))
            val sa = grid8x8.spans.single { it.tile.id == a.id }
            assertEquals(8 to 8, sa.w to sa.h)
            assertEquals(0 to 0, sa.x to sa.y)
            grid8x8.commit()
            // Geometry produces positive cell sizes for 8x8 grid
            val g = Geometry(1280, 800, grid8x8, false, 50f, 50f, 50f, 50f, 15f, 15f)
            assertTrue(g.ux > 0f && g.uy > 0f)
            // JSON round-trip preserves 8x8
            val restored = Tile.parse(JSONArray().put(a.json()).put(b.json()))
            assertEquals(8 to 8, restored.first().let { it.w to it.h })
        }

        // 3. Infinite Space mode supports 8x8 anywhere
        val space = Layout(6, 6, false, infinite = true)
        val saTile = Tile("example.space/.Main", 8, 8)
        space.arrange(listOf(saTile), saTile, 4, 2)
        val ss = space.spans.single { it.tile.id == saTile.id }
        assertEquals(8 to 8, ss.w to ss.h)

        // 4. Grid shorter than 8 rows gracefully scales display span to 4x4 while preserving logical 8x8
        val shortGrid = Layout(12, 6, false)
        val logical = Tile("example.big/.Main", 8, 8)
        shortGrid.arrange(listOf(logical))
        assertEquals(4 to 4, shortGrid.spans.single().let { it.w to it.h })
        assertEquals(8 to 8, logical.w to logical.h)
    }
}
