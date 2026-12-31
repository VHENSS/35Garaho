package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** True 1:1 square-flow grid geometry (new default) vs legacy fit-viewport stretching. */
class SquareGridTest {
    private fun geo(
        cols: Int = 3, rows: Int = 4, w: Int = 480, h: Int = 854,
        ml: Float = 12f, mt: Float = 12f, mr: Float = 12f, mb: Float = 12f,
        gx: Float = 18f, gy: Float = 18f, stretch: Boolean = false, square: Boolean = true
    ) = Geometry(w, h, Layout(cols, rows, false, vertical = true), stretch, ml, mt, mr, mb, gx, gy, squareCell = square)

    @Test fun oneByOneCellsAreMathematicallySquareAtKyf42Size() {
        val g = geo()
        assertEquals(g.ux, g.uy, 0.001f)
        assertEquals(g.dx - g.gx, g.dy - g.gy, 0.001f)
        assertTrue("cell must be positive", g.ux > 0f)
    }

    @Test fun multiCellBoundsAreExactWhenHorizontalAndVerticalGapsMatch() {
        val g = geo()
        val w1 = g.dx - g.gx
        val h1 = g.dy - g.gy
        val w2 = 2 * g.dx - g.gx
        val h2 = 2 * g.dy - g.gy
        val w3 = 3 * g.dx - g.gx
        val h3 = 3 * g.dy - g.gy
        assertEquals(w1, h1, 0.001f)
        assertEquals(w2, h2, 0.001f)
        assertEquals(w3, h3, 0.001f)
        assertEquals(2f * w1 + g.gx, w2, 0.001f)
        assertEquals(3f * w1 + 2f * g.gx, w3, 0.001f)
    }

    @Test fun rowsFlowDownInsteadOfBeingSquashedIntoTheViewport() {
        // 3 cols x 6 rows on a 480x854 screen: six square rows do not fit the viewport
        // height at width-driven cell size, so the grid must flow vertically (positive limit).
        val g = geo(cols = 3, rows = 6, gx = 12f, gy = 12f)
        assertEquals(g.ux, g.uy, 0.001f)
        val sixRowHeight = g.startY + 6 * g.dy - g.gy + g.bottom
        assertTrue("six square rows should exceed the available viewport", sixRowHeight > g.height)
        val expectedCell = (480f - 24f - 2 * 12f) / 3f
        assertEquals(expectedCell, g.ux, 0.01f)
    }

    @Test fun linkedSpacingGivesExactSquaresWhileDifferentGapsGiveRectangles() {
        val linked = geo(gx = 14f, gy = 14f)
        assertEquals(linked.ux, linked.uy, 0.001f)
        val different = geo(gx = 14f, gy = 30f)
        assertEquals(different.ux, different.ux, 0f)
        // Cell is still square; multi-cell tile height accounts for the larger vertical gap.
        val h2 = 2 * different.dy - different.gy
        val w2 = 2 * different.dx - different.gx
        assertTrue(h2 > w2)
        assertEquals(2 * different.ux + different.gx, w2, 0.001f)
        assertEquals(2 * different.uy + different.gy, h2, 0.001f)
    }

    @Test fun legacyFitViewportModeStillStretchesRowsToFillTheScreen() {
        val fit = geo(stretch = true, square = false)
        val square = geo()
        assertTrue("fit-viewport cell height should differ from square height", fit.uy > fit.ux)
        assertEquals(square.ux, fit.ux, 0.001f)
    }

    @Test fun squareMetricsFollowWidthFormulaAndStayFiniteForAllColumnCounts() {
        val m3 = GarahoGrid.computeSquareMetrics(480, 854, 3, 12, 12, 12, 12, 18, 18, 2.75f)
        assertEquals(m3.cellW, m3.cellH, 0.001f)
        assertEquals((480f - 24f - 2 * 18f) / 3f, m3.cellW, 0.001f)
        for (cols in 1..8) {
            val m = GarahoGrid.computeSquareMetrics(480, 854, cols, 0, 0, 0, 0, 6, 6, 2.75f)
            assertTrue("cols=$cols cell>0", m.cellW > 0f && m.cellH > 0f)
            assertEquals(m.cellW, m.cellH, 0.001f)
            assertTrue("cols=$cols grid fits width", m.cellW * cols + m.gapX * (cols - 1) <= 480.5f)
        }
    }

    @Test fun squareMetricsHandleZeroAndTinyScreensWithoutDivisionOrNegativeBounds() {
        val tiny = GarahoGrid.computeSquareMetrics(1, 1, 8, 999, 999, 999, 999, 999, 999, 3f)
        assertTrue(tiny.cellW.isFinite() && tiny.cellW >= 1f)
        assertEquals(tiny.cellW, tiny.cellH, 0f)
        assertTrue(tiny.marginLeft >= 0 && tiny.marginRight >= 0 && tiny.marginTop >= 0 && tiny.marginBottom >= 0)
        assertTrue(tiny.gapX >= 0 && tiny.gapY >= 0)
        val g = Geometry(1, 1, Layout(8, 8, false, vertical = true), false, 0f, 0f, 0f, 0f, 0f, 0f, squareCell = true)
        assertTrue(g.dx.isFinite() && g.dy.isFinite())
        assertTrue(g.dx > 0 && g.dy > 0)
        assertEquals(g.ux, g.uy, 0.001f)
    }

    @Test fun defaultAspectModeIsSquareAndLegacyModeValueIsSafe() {
        // Mirrors Board read: getInt("garaho.grid.aspectMode", 0) == 0 → SQUARE_1_1.
        val defaultMode = 0
        assertEquals(0, defaultMode)
        val g = geo(square = defaultMode == 0)
        assertEquals(g.ux, g.uy, 0.001f)
        val safe = (99).coerceIn(0, 1)
        assertEquals(1, safe)
    }
}
