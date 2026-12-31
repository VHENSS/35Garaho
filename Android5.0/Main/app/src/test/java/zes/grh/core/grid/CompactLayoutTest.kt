package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactLayoutTest {
    private fun enclosedHoles(l: Layout): Int {
        val used = l.spans.flatMap { s -> (s.x until s.x + s.w).flatMap { x -> (s.y until s.y + s.h).map { y -> x to y } } }.toSet()
        val pages = if (l.spans.isEmpty()) 0 else l.spans.maxOf { it.x / l.cols } + 1
        var holes = 0
        for (p in 0 until pages) {
            val empty = (0 until l.cols).flatMap { x -> (0 until l.rows).map { y -> p * l.cols + x to y } }
                .filter { it !in used }.toMutableSet()
            val seen = ArrayDeque<Pair<Int, Int>>()
            empty.filter { it.first % l.cols == 0 || it.first % l.cols == l.cols - 1 || it.second == 0 || it.second == l.rows - 1 }
                .forEach { if (empty.remove(it)) seen.add(it) }
            while (seen.isNotEmpty()) {
                val (x, y) = seen.removeFirst()
                for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val n = x + dx to y + dy
                    if (empty.remove(n)) seen.add(n)
                }
            }
            holes += empty.size
        }
        return holes
    }

    @Test fun mixedShapesFindAHoleFreeOrder() {
        // The original reading order wraps the 2x2 into the middle and traps one cell.
        val tiles = listOf(
            Tile("example.app0/.Main", 4, 4), Tile("example.app1/.Main", 1, 1),
            Tile("example.app2/.Main", 4, 2), Tile("example.app3/.Main", 2, 1),
            Tile("example.app4/.Main", 2, 2), Tile("example.app5/.Main", 4, 4),
            Tile("example.app6/.Main", 1, 1)
        )
        val l = Layout(12, 8, true)
        l.compact(tiles)
        l.commit()
        assertEquals(7, l.spans.size)
        assertEquals(0, enclosedHoles(l))
        assertTrue(l.spans.all { it.y >= 0 && it.y + it.h <= 8 && it.x % 12 + it.w <= 12 })
        assertEquals("all tiles should be committed", setOf(0, 1, 2, 3, 4, 5, 6), l.spans.map { it.tile.id.substringAfter("app").substringBefore("/").toInt() }.toSet())
    }

    @Test fun ordinaryWidgetsStillPackTightlyAfterRemoval() {
        val tiles = listOf(
            Tile("calendar", 4, 4, 4, 0), Tile("music", 4, 4, 8, 0),
            Tile("weather", 4, 2, 0, 4), Tile("settings", 2, 2, 4, 4), Tile("drawer", 2, 2, 6, 4)
        )
        val l = Layout(12, 8, true)
        l.compact(tiles)
        l.commit()
        assertEquals(1, l.spans.maxOf { it.x / 12 } + 1)
        assertEquals(0, enclosedHoles(l))
    }
}
