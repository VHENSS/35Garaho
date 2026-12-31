package zes.grh.widget.controls

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure geometry/selection checks for the 4×2 brightness & volume widget (no Android needed). */
class ControlsLayoutTest {
    private val sizes = listOf(
        400f to 200f, 500f to 250f, 360f to 180f, 600f to 240f,
        320f to 300f, 420f to 150f, 800f to 160f
    )

    @Test fun prefKeysAndDefaultsAreStable() {
        assertEquals("controls.buttons", CONTROLS_BUTTONS_KEY)
        assertEquals("controls.controlsLayout", CONTROLS_LAYOUT_KEY)
        assertEquals("bright_down,bright_up,vol_down,vol_up,mute", ControlsLayout.DEFAULT_BUTTONS)
        assertEquals(ControlsLayout.ALL, ControlsLayout.mask(null))
        assertEquals(ControlsLayout.ALL, ControlsLayout.mask(ControlsLayout.DEFAULT_BUTTONS))
        assertEquals(ControlsLayout.ROW, ControlsLayout.layoutOf(0))
        assertEquals(ControlsLayout.GRID, ControlsLayout.layoutOf(1))
        assertEquals(ControlsLayout.COMPACT, ControlsLayout.layoutOf(2))
        assertEquals(ControlsLayout.ROW, ControlsLayout.layoutOf(3))
        assertEquals(ControlsLayout.ROW, ControlsLayout.layoutOf(-1))
    }

    @Test fun buttonCsvParsesAndNeverBecomesEmpty() {
        assertEquals(ControlsLayout.ALL, ControlsLayout.mask(""))
        assertEquals(ControlsLayout.ALL, ControlsLayout.mask("  ,  "))
        assertEquals(ControlsLayout.ALL, ControlsLayout.mask("unknown,nope"))
        for (i in 0..4) assertEquals(1 shl i, ControlsLayout.mask(ControlsLayout.IDS[i]))
        assertEquals(1, ControlsLayout.mask("bright_down"))
        assertEquals(17, ControlsLayout.mask("mute, bright_down"))
        assertEquals(24, ControlsLayout.mask(" mute , VOL_UP "))
        assertEquals(1, ControlsLayout.mask("bright_down,bright_down,nope"))
        assertArrayEquals(intArrayOf(0, 4), ControlsLayout.ordered(17))
        assertArrayEquals(intArrayOf(3, 4), ControlsLayout.ordered(24))
        for (mask in 1..ControlsLayout.ALL) {
            val csv = ControlsLayout.encode(mask)
            assertEquals(mask, ControlsLayout.mask(csv))
            assertTrue(ControlsLayout.ordered(mask).isNotEmpty())
            assertTrue(csv.split(',').all { it in ControlsLayout.IDS })
        }
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 4), ControlsLayout.ordered(ControlsLayout.ALL))
    }

    @Test fun defaultRowKeepsTheOriginalFiveSlotGeometry() {
        val w = 400f
        val h = 200f
        val side = ControlsLayout.side(w, h, ControlsLayout.ROW)
        assertEquals(minOf(w * .108f, h * .5f), side, .0001f)
        for (i in 0..4) {
            assertEquals((i + .5f) * w / 5f, ControlsLayout.x(i, 5, ControlsLayout.ROW, w), .001f)
            assertEquals(h * .5f, ControlsLayout.y(i, 5, ControlsLayout.ROW, h), .001f)
            assertEquals(i, ControlsLayout.hit((i + .5f) / 5f, .61f, 5, ControlsLayout.ROW))
        }
        // The original x*5 whole-width hit zones are preserved exactly.
        for ((x, expected) in listOf(
            .19f to 0, .2f to 1, .39f to 1, .4f to 2,
            .59f to 2, .6f to 3, .79f to 3, .8f to 4, 1f to 4
        )) assertEquals(expected, ControlsLayout.hit(x, .9f, 5, ControlsLayout.ROW))
    }

    @Test fun rowLayoutSpreadsEverySelectionEvenlyAndSafely() {
        for (n in 1..5) for ((w, h) in sizes) {
            val side = ControlsLayout.side(w, h, ControlsLayout.ROW)
            assertTrue("side at ${w}x$h", side > 0f && side <= w * .108f + .0001f)
            for (p in 0 until n) {
                val x = ControlsLayout.x(p, n, ControlsLayout.ROW, w)
                val y = ControlsLayout.y(p, n, ControlsLayout.ROW, h)
                assertEquals(w * (p + .5f) / n, x, .001f)
                assertEquals(h * .5f, y, .001f)
                assertEquals(p, ControlsLayout.hit(x / w, y / h, n, ControlsLayout.ROW))
                assertEquals(p, ControlsLayout.hit((p + .5f) / n, .95f, n, ControlsLayout.ROW))
                assertTrue("glyph inside tile", x - side * .5f >= -.001f && x + side * .5f <= w + .001f)
                assertTrue("halo inside tile", x - side * .76f >= -.001f && x + side * .76f <= w + .001f)
                assertTrue("halo inside tile", y - side * .76f >= -.001f && y + side * .76f <= h + .001f)
            }
        }
    }

    @Test fun gridUsesTwoRowsAndMatchesItsHitZones() {
        for (n in 1..5) for ((w, h) in sizes) {
            val side = ControlsLayout.side(w, h, ControlsLayout.GRID)
            assertTrue("side at ${w}x$h", side > 0f)
            val top = (n + 1) / 2
            for (p in 0 until n) {
                val x = ControlsLayout.x(p, n, ControlsLayout.GRID, w)
                val y = ControlsLayout.y(p, n, ControlsLayout.GRID, h)
                assertEquals("hit $p of $n at ${w}x$h", p, ControlsLayout.hit(x / w, y / h, n, ControlsLayout.GRID))
                assertTrue("glyph inside tile", x - side * .5f >= -.001f && x + side * .5f <= w + .001f)
                assertTrue("glyph inside tile", y - side * .5f >= -.001f && y + side * .5f <= h + .001f)
                assertTrue("halo inside tile", x - side * .76f >= -.001f && x + side * .76f <= w + .001f)
                assertTrue("halo inside tile", y - side * .76f >= -.001f && y + side * .76f <= h + .001f)
                if (n == 1) {
                    assertEquals(w * .5f, x, .001f)
                    assertEquals(h * .5f, y, .001f)
                } else if (p < top) {
                    assertEquals(h * .25f, y, .001f)
                    assertEquals(w * (p + .5f) / top, x, .001f)
                } else {
                    assertEquals(h * .75f, y, .001f)
                    assertEquals(w * (p - top + .5f) / (n - top), x, .001f)
                }
            }
            if (n >= 2) {
                assertEquals(0, ControlsLayout.hit(.01f, .01f, n, ControlsLayout.GRID))
                assertEquals(n - 1, ControlsLayout.hit(.99f, .99f, n, ControlsLayout.GRID))
            }
        }
        // Two remaining buttons stack in two centred rows.
        assertEquals(200f, ControlsLayout.x(0, 2, ControlsLayout.GRID, 400f), .001f)
        assertEquals(200f, ControlsLayout.x(1, 2, ControlsLayout.GRID, 400f), .001f)
        assertEquals(50f, ControlsLayout.y(0, 2, ControlsLayout.GRID, 200f), .001f)
        assertEquals(150f, ControlsLayout.y(1, 2, ControlsLayout.GRID, 200f), .001f)
        // Five buttons: three on top, two below.
        assertEquals(400f / 6f, ControlsLayout.x(0, 5, ControlsLayout.GRID, 400f), .001f)
        assertEquals(200f, ControlsLayout.x(1, 5, ControlsLayout.GRID, 400f), .001f)
        assertEquals(400f * 5f / 6f, ControlsLayout.x(2, 5, ControlsLayout.GRID, 400f), .001f)
        assertEquals(100f, ControlsLayout.x(3, 5, ControlsLayout.GRID, 400f), .001f)
        assertEquals(300f, ControlsLayout.x(4, 5, ControlsLayout.GRID, 400f), .001f)
    }

    @Test fun compactCentresTheClusterAndOnlyHitsItsButtons() {
        for (n in 1..5) for ((w, h) in sizes) {
            val side = ControlsLayout.side(w, h, ControlsLayout.COMPACT)
            val span = ControlsLayout.compactSpan(n)
            assertTrue(span > 0f && span < 1f)
            val start = .5f - span * .5f
            val end = .5f + span * .5f
            assertEquals(-1, ControlsLayout.hit(start - .001f, .5f, n, ControlsLayout.COMPACT))
            assertEquals(-1, ControlsLayout.hit(end + .001f, .5f, n, ControlsLayout.COMPACT))
            assertEquals(0, ControlsLayout.hit(start + .001f, .5f, n, ControlsLayout.COMPACT))
            assertEquals(n - 1, ControlsLayout.hit(end - .0001f, .5f, n, ControlsLayout.COMPACT))
            for (p in 0 until n) {
                val x = ControlsLayout.x(p, n, ControlsLayout.COMPACT, w)
                val y = ControlsLayout.y(p, n, ControlsLayout.COMPACT, h)
                assertEquals(p, ControlsLayout.hit(x / w, y / h, n, ControlsLayout.COMPACT))
                assertEquals(h * .5f, y, .001f)
                assertTrue("glyph in cluster", x - side * .5f >= start * w - .001f && x + side * .5f <= end * w + .001f)
                assertTrue("halo inside tile", x - side * .76f >= -.001f && x + side * .76f <= w + .001f)
                assertTrue("halo inside tile", y - side * .76f >= -.001f && y + side * .76f <= h + .001f)
            }
        }
        assertTrue(ControlsLayout.compactSpan(1) < ControlsLayout.compactSpan(3))
        assertTrue(ControlsLayout.compactSpan(3) < ControlsLayout.compactSpan(5))
        assertEquals(400f * .5f, ControlsLayout.x(0, 1, ControlsLayout.COMPACT, 400f), .001f)
        // The cluster is narrower than the even row, and the middle button is shared.
        assertEquals(200f, ControlsLayout.x(2, 5, ControlsLayout.COMPACT, 400f), .001f)
        assertTrue(ControlsLayout.x(0, 5, ControlsLayout.COMPACT, 400f) > ControlsLayout.x(0, 5, ControlsLayout.ROW, 400f))
    }
}
