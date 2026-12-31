package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bug 5 contract: KYF42 (480x854, 240dpi) Home grids 3x5 / 3x6 / 4x6 scroll via D-pad to the
 * last row and leave it fully visible (tile + focus ring + breathing room) above the 96px
 * OEM bottom bar. Also covers 3x4 / 4x5 and a matrix of API22 / API27 / API29+ insets.
 *
 * Root cause locked in by [legacyViewportRowsReproduceTheKyf42Clip]:
 *  - `Layout.rows` is the configured grid extent, not the number of rows that fit. In
 *    square flow on KYF42 only four 155px rows fit in the 690.5px content viewport, yet the
 *    old code passed `layout.rows` (5/6) as `viewportRows` and derived
 *    `maxTop = bottomRow - rows`. For a full 3x5 grid that is 5-5 = 0 → D-pad never
 *    scrolled; the real default 3x5 layout is six rows tall (3x2 clock) → maxTop was 1,
 *    so the board scrolled 155px instead of the needed 225px and the last row stayed
 *    56px clipped behind the bar.
 *  - The scroll limit only respected marginBottom; with marginBottom=0 (or an 8dp/115%
 *    focus frame) the ring could reach under the bar. HomeScrollLimits adds the missing
 *    ring + breathing clearance to the bottom/right margin before geometry is built and
 *    the maximum-scroll clamp is computed from that same geometry.
 *
 * These tests mirror Board.rebuild()'s pure geometry pipeline exactly:
 *   computeSquareMetrics -> base Geometry -> bottom/right clearance -> final Geometry ->
 *   verticalLimit/horizontalLimit -> visibleRows/maxTop -> FocusNavigator look-ahead.
 */
class HomeScrollLimitsTest {

    private data class Screen(
        val api: Int,
        val width: Int,
        val height: Int,
        val topInset: Int,
        val barInset: Int,
        val density: Float = 1.5f
    )

    private data class FocusCfg(
        val strokeDp: Int = 1,
        val scalePct: Int = 105,
        val shadow: Boolean = true,
        val style: FocusVisualStyle = FocusVisualStyle.FILL_AND_BORDER
    )

    private data class Sim(
        val geo: Geometry,
        val layout: Layout,
        val maxY: Int,
        val visibleRows: Int,
        val maxTop: Int,
        val ringOutset: Int,
        val barInset: Int,
        val screen: Screen,
        val focus: FocusCfg
    )

    private data class Case(val label: String, val cols: Int, val rows: Int, val tiles: List<Tile>)
    private data class Fixture(val label: String, val cols: Int, val rows: Int, val tiles: List<Tile>)

    private val kyf42 = Screen(api = 29, width = 480, height = 854, topInset = 54, barInset = 96)

    // --- geometry simulation (mirrors Board.rebuild) ---------------------------------

    private fun arrange(cols: Int, rows: Int, tiles: List<Tile>, horizontal: Boolean): Layout {
        val l = if (horizontal) Layout(cols, rows, false, vertical = true, horizontal = true)
                else Layout(cols, rows, false, vertical = true)
        l.arrange(tiles.toMutableList())
        return l
    }

    private fun simulate(
        cols: Int,
        rows: Int,
        tiles: List<Tile>,
        screen: Screen = kyf42,
        horizontal: Boolean = false,
        marginLeftDp: Int = 10,
        marginRightDp: Int = 10,
        marginTopDp: Int = 0,
        marginBottomDp: Int = 9,
        gapDp: Int = 10,
        focus: FocusCfg = FocusCfg()
    ): Sim {
        val layout = arrange(cols, rows, tiles, horizontal)
        val d = screen.density
        val rawML = marginLeftDp * d
        val rawMR = marginRightDp * d
        val rawMT = marginTopDp * d + screen.topInset
        val rawMB = marginBottomDp * d + screen.barInset
        val rawG = gapDp * d
        fun buildGeo(mb: Float, mr: Float): Geometry {
            return if (horizontal) {
                val m = GarahoGrid.computeHorizontalSquareMetrics(
                    screen.width, screen.height, rows,
                    rawML.roundToInt(), rawMT.roundToInt(), mr.roundToInt(), mb.roundToInt(),
                    rawG.roundToInt(), rawG.roundToInt(), d
                )
                Geometry(screen.width, screen.height, layout, false,
                    m.marginLeft.toFloat(), m.marginTop.toFloat(), m.marginRight.toFloat(), m.marginBottom.toFloat(),
                    m.gapX.toFloat(), m.gapY.toFloat(), squareCell = true)
            } else {
                val m = GarahoGrid.computeSquareMetrics(
                    screen.width, screen.height, cols,
                    rawML.roundToInt(), rawMT.roundToInt(), mr.roundToInt(), mb.roundToInt(),
                    rawG.roundToInt(), rawG.roundToInt(), d
                )
                Geometry(screen.width, screen.height, layout, false,
                    m.marginLeft.toFloat(), m.marginTop.toFloat(), m.marginRight.toFloat(), m.marginBottom.toFloat(),
                    m.gapX.toFloat(), m.gapY.toFloat(), squareCell = true)
            }
        }
        val base = buildGeo(rawMB, rawMR)
        val extraBottom = HomeScrollLimits.bottomScrollExtraPx(
            base, screen.barInset, focus.strokeDp, focus.scalePct, focus.shadow, focus.style, d
        )
        val extraRight = HomeScrollLimits.rightScrollExtraPx(
            base, focus.strokeDp, focus.scalePct, focus.shadow, focus.style, d
        )
        val geo = if (extraBottom > 0 || extraRight > 0) buildGeo(rawMB + extraBottom, rawMR + extraRight) else base
        val maxY = if (horizontal) HomeScrollLimits.horizontalScrollLimit(geo)
                   else HomeScrollLimits.verticalScrollLimit(geo)
        val vis = HomeScrollLimits.visibleRows(geo)
        val maxTop = HomeScrollLimits.maxTopRow(geo, vis)
        val scalesAtRest = focus.style == FocusVisualStyle.SLIGHT_SCALE ||
            focus.style == FocusVisualStyle.ELEVATION_SHADOW
        val extent = if (horizontal) HomeScrollLimits.rightEdgeTileExtentPx(geo)
                     else HomeScrollLimits.bottomEdgeTileExtentPx(geo)
        val ring = HomeScrollLimits.focusRingOutsetPx(
            extent, focus.strokeDp, focus.scalePct, focus.shadow, scalesAtRest, d
        )
        return Sim(geo, layout, maxY, vis, maxTop, ring, screen.barInset, screen, focus)
    }

    // --- tile fixtures ----------------------------------------------------------------

    private fun plainTiles(cols: Int, count: Int): List<Tile> =
        List(count) { Tile("app.$it", 1, 1, it % cols, it / cols) }

    /** Fresh default-like layout: 3x2 clock at origin, all remaining cells filled row-major. */
    private fun clockFirstTiles(cols: Int, rows: Int, extraRows: Int = 0): List<Tile> {
        val list = mutableListOf(Tile("clock", 3, 2, 0, 0))
        var i = 0
        for (r in 0 until rows + extraRows) for (c in 0 until cols) {
            if (r < 2 && c < 3) continue
            list.add(Tile("app.${i++}", 1, 1, c, r))
        }
        return list
    }

    /** Horizontal flow: [columns] columns x [rows] fixed rows, filled top-to-bottom per column. */
    private fun hTiles(columns: Int, rows: Int): List<Tile> =
        List(columns * rows) { Tile("app.$it", 1, 1, it / rows, it % rows) }

    // --- shared assertions ------------------------------------------------------------

    private fun bottomRowSpan(geo: Geometry): Span =
        geo.layout.spans.maxByOrNull { it.y + it.h }!!

    private fun tileBottomOnScreen(geo: Geometry, sp: Span, offset: Int): Float =
        geo.startY + (sp.y + sp.h) * geo.dy - geo.gy - offset

    private fun tileTopOnScreen(geo: Geometry, sp: Span, offset: Int): Float =
        geo.startY + sp.y * geo.dy - offset

    private fun tileRightOnScreen(geo: Geometry, sp: Span, offset: Int): Float =
        geo.startX + (sp.x + sp.w) * geo.dx - geo.gx - offset

    private fun tileLeftOnScreen(geo: Geometry, sp: Span, offset: Int): Float =
        geo.startX + sp.x * geo.dx - offset

    private fun assertBottomFits(sim: Sim, sp: Span, offset: Int, label: String) {
        val barTop = sim.screen.height - sim.barInset
        val bottom = tileBottomOnScreen(sim.geo, sp, offset)
        val breathing = HomeScrollLimits.BOTTOM_BREATHING_DP * sim.screen.density
        assertTrue(
            "$label: bottom row (${sp.tile.id}) clipped: bottom=$bottom ring=${sim.ringOutset} " +
                "breathing=$breathing barTop=$barTop offset=$offset maxY=${sim.maxY}",
            bottom + sim.ringOutset + breathing <= barTop + 0.51f
        )
    }

    // --- D-pad simulation (mirrors Board.handleDpadFocus + scrollToRow clamp) ----------

    private fun currentTop(sim: Sim, offset: Int): Int =
        ceil(offset.toDouble() / sim.geo.dy).toInt().coerceAtLeast(0)

    private fun currentLeft(sim: Sim, offset: Int): Int =
        ceil(offset.toDouble() / sim.geo.dx).toInt().coerceAtLeast(0)

    /** D-pad-walk every row from the top; returns visited (tileId, scrollOffset) pairs. */
    private fun walkDownToLastRow(sim: Sim): List<Pair<String, Int>> {
        val geo = sim.geo
        val nav = FocusNavigator()
        val spans = geo.layout.spans
        var offset = 0
        var target = nav.enterFromDefault(spans, 0, sim.visibleRows, fromTop = true) as FocusTarget.TileFocus
        val visited = mutableListOf<Pair<String, Int>>()
        var guard = 0
        while (guard++ < 200) {
            val sp = spans.first { it.tile.id == target.tileId }
            val top = currentTop(sim, offset)
            val nextTop = nav.computeScrollRowFor(sp, top, sim.visibleRows, sim.maxTop)
            if (nextTop != top) {
                // Board.scrollToRow floors the target so ceil(offset/dy) == nextTop.
                offset = min(max(0, (nextTop * geo.dy).toInt()), sim.maxY)
            }
            assertTrue("$geo: focused ${sp.tile.id} top clipped at offset=$offset", tileTopOnScreen(geo, sp, offset) >= geo.startY - 0.51f)
            assertBottomFits(sim, sp, offset, "dpad-down ${sp.tile.id}")
            visited.add(sp.tile.id to offset)
            val next = nav.move(
                direction = GarahoKey.DPAD_DOWN,
                spans = spans,
                viewportTopRow = currentTop(sim, offset),
                viewportRows = sim.visibleRows,
                allowStatusBar = true
            )
            if (next !is FocusTarget.TileFocus || next.tileId == target.tileId) break
            target = next
        }
        return visited
    }

    /** D-pad-walk right until the rightmost column; mirrors Board.handleDpadFocus horizontal. */
    private fun walkRightToLastColumn(sim: Sim): List<Pair<String, Int>> {
        val geo = sim.geo
        val nav = FocusNavigator()
        val spans = geo.layout.spans
        val visCols = HomeScrollLimits.visibleCols(geo)
        var offset = 0
        var target = nav.move(
            direction = GarahoKey.DPAD_RIGHT, spans = spans,
            viewportTopRow = 0, viewportRows = geo.layout.rows,
            allowStatusBar = true, horizontal = true,
            viewportLeftColumn = 0, viewportCols = visCols
        ) as FocusTarget.TileFocus
        val visited = mutableListOf<Pair<String, Int>>()
        var guard = 0
        while (guard++ < 300) {
            val sp = spans.first { it.tile.id == target.tileId }
            val left = currentLeft(sim, offset)
            val maxLeft = HomeScrollLimits.maxLeftColumn(geo, visCols)
            val nextLeft = nav.computeScrollColumnFor(sp, left, visCols, maxLeft)
            if (nextLeft != left) {
                offset = min(max(0, (nextLeft * geo.dx).toInt()), sim.maxY)
            }
            val l = tileLeftOnScreen(geo, sp, offset)
            val r = tileRightOnScreen(geo, sp, offset)
            val breathing = HomeScrollLimits.RIGHT_BREATHING_DP * sim.screen.density
            assertTrue("horizontal ${sp.tile.id}: left clipped l=$l offset=$offset", l >= geo.startX - 0.51f)
            assertTrue(
                "horizontal ${sp.tile.id}: right clipped r=$r ring=${sim.ringOutset} offset=$offset maxX=${sim.maxY}",
                r + sim.ringOutset + breathing <= geo.width + 0.51f
            )
            visited.add(sp.tile.id to offset)
            val next = nav.move(
                direction = GarahoKey.DPAD_RIGHT, spans = spans,
                viewportTopRow = 0, viewportRows = geo.layout.rows,
                allowStatusBar = true, horizontal = true,
                viewportLeftColumn = currentLeft(sim, offset), viewportCols = visCols
            )
            if (next !is FocusTarget.TileFocus || next.tileId == target.tileId) break
            target = next
        }
        return visited
    }

    // --- visibleRows / maxTop root math ------------------------------------------------

    @Test fun visibleRowsIsMeasuredFromTheViewportNotTheConfiguredRowCount() {
        // KYF42: 480x854, status top=54, bottom bar=96 + marginBottom 13.5, gap 15.
        val g35 = simulate(3, 5, plainTiles(3, 15)).geo
        assertEquals(54f, g35.startY, 0.01f)
        assertEquals(140f, g35.uy, 0.01f)
        assertEquals(155f, g35.dy, 0.01f)
        assertEquals(4, HomeScrollLimits.visibleRows(g35)) // floor((854-54-109.5+15)/155)
        assertEquals(5, g35.layout.rows)                    // configured grid still 5
        assertEquals(5, g35.layout.bottomRow)
        assertEquals(1, HomeScrollLimits.maxTopRow(g35))    // was 0

        val g36 = simulate(3, 6, plainTiles(3, 18)).geo
        assertEquals(4, HomeScrollLimits.visibleRows(g36))
        assertEquals(2, HomeScrollLimits.maxTopRow(g36))

        // 4 columns: 101.25px cells / 116.25 pitch → six rows fit on KYF42, so a full
        // 4x6 grid fits; a 7th row (28 tiles) is the scrolling dense case.
        val g46fit = simulate(4, 6, plainTiles(4, 24)).geo
        assertEquals(6, HomeScrollLimits.visibleRows(g46fit))
        assertEquals(0, HomeScrollLimits.maxTopRow(g46fit))
        assertEquals(0, HomeScrollLimits.verticalScrollLimit(g46fit))
        val g46 = simulate(4, 6, plainTiles(4, 28)).geo
        assertEquals(6, HomeScrollLimits.visibleRows(g46))
        assertEquals(1, HomeScrollLimits.maxTopRow(g46))

        // 4 columns are 109.6875 cells; 5 rows fit on KYF42.
        val g45 = simulate(4, 5, plainTiles(4, 20)).geo
        assertEquals(5, HomeScrollLimits.visibleRows(g45))
        assertEquals(0, HomeScrollLimits.maxTopRow(g45))
        assertTrue("4x5 full grid fits without scrolling", HomeScrollLimits.verticalScrollLimit(g45) == 0)
        // The pure mirror must stay identical to Geometry.verticalLimit (Board's clamp).
        for (g in listOf(g35, g36, g46, g45)) {
            assertEquals("vertical scroll limit must mirror Geometry.verticalLimit", g.verticalLimit(), HomeScrollLimits.verticalScrollLimit(g))
        }

        // 3x3 must stay 3 visible rows so its 9-key numeric zone is not promoted to 3x4.
        val g33 = simulate(3, 3, plainTiles(3, 9)).geo
        assertEquals(3, HomeScrollLimits.visibleRows(g33))
    }

    @Test fun legacyViewportRowsReproduceTheKyf42Clip() {
        // 1) Full 3x5 (15 1x1 tiles): old maxTop = bottomRow - rows = 5 - 5 = 0, so the
        //    focus path returned row 0 and scrollToRow was never called -> row 4 is clipped.
        val plain = simulate(3, 5, plainTiles(3, 15))
        val bottomPlain = bottomRowSpan(plain.geo)
        val legacyTop = max(0, plain.geo.layout.bottomRow - plain.geo.layout.rows)
        assertEquals(0, legacyTop)
        val legacyRow = FocusNavigator().computeScrollRowFor(
            bottomPlain, 0, plain.geo.layout.rows, legacyTop
        )
        assertEquals(0, legacyRow)
        val legacyOffset = min((legacyRow * plain.geo.dy).toInt(), plain.maxY)
        assertEquals(0, legacyOffset)
        val barTop = kyf42.height - kyf42.barInset
        val legacyBottom = tileBottomOnScreen(plain.geo, bottomPlain, legacyOffset)
        assertTrue("legacy offset leaves the bottom row clipped ($legacyBottom > $barTop)", legacyBottom > barTop)

        // New: maxTop=1 → target row 1 = 155px → clamped to maxY=70 → bottom row ends at 744.5.
        assertEquals(1, plain.maxTop)
        val newRow = FocusNavigator().computeScrollRowFor(bottomPlain, 0, plain.visibleRows, plain.maxTop)
        assertEquals(1, newRow)
        val newOffset = min((newRow * plain.geo.dy).toInt(), plain.maxY)
        assertEquals(70, plain.maxY)
        assertEquals(70, newOffset)
        assertBottomFits(plain, bottomPlain, newOffset, "3x5 plain fixed")

        // 2) The real KYF42 default layout: 3x5 setting with a 3x2 clock → 6 content rows.
        //    Old viewportRows=5 and maxTop=1 scrolled exactly one row (155px) while 225px
        //    was needed; the bottom row still ended at 814 → 56px behind the 758px bar.
        val clock = simulate(3, 5, clockFirstTiles(3, 5, extraRows = 1))
        assertEquals(6, clock.geo.layout.bottomRow)
        assertEquals(225, clock.maxY)
        val bottomClock = bottomRowSpan(clock.geo)
        val legacyClockTop = max(0, clock.geo.layout.bottomRow - clock.geo.layout.rows)
        assertEquals(1, legacyClockTop)
        val legacyClockRow = FocusNavigator().computeScrollRowFor(
            bottomClock, 0, clock.geo.layout.rows, legacyClockTop
        )
        assertEquals(1, legacyClockRow)
        val legacyClockOffset = min((legacyClockRow * clock.geo.dy).toInt(), clock.maxY)
        assertEquals(155, legacyClockOffset)
        val legacyClockBottom = tileBottomOnScreen(clock.geo, bottomClock, legacyClockOffset)
        assertEquals(814f, legacyClockBottom, 0.01f)
        assertTrue("legacy default 3x5 bottom row is 56px clipped", legacyClockBottom - barTop > 55f)

        // New: maxTop = 6 - 4 = 2 → target row 2 = 310px → clamped to maxY=225.
        assertEquals(2, clock.maxTop)
        val fixedRow = FocusNavigator().computeScrollRowFor(bottomClock, 0, clock.visibleRows, clock.maxTop)
        assertEquals(2, fixedRow)
        val fixedOffset = min((fixedRow * clock.geo.dy).toInt(), clock.maxY)
        assertEquals(225, fixedOffset)
        assertBottomFits(clock, bottomClock, fixedOffset, "3x5 clock fixed")
    }

    // --- dense grid D-pad matrix -------------------------------------------------------

    @Test fun dpadScrollReachesAndFullyRevealsTheLastRowOnAllDenseGrids() {
        val cases = listOf(
            Case("3x4 fresh-like (4 rows, fits)", 3, 4, clockFirstTiles(3, 4, 0)),
            Case("3x4 plain full", 3, 4, plainTiles(3, 12)),
            Case("3x4 overflow (5 rows)", 3, 4, clockFirstTiles(3, 4, 1)),
            Case("3x4 plain overflow (5 rows)", 3, 4, plainTiles(3, 15)),
            Case("3x5 plain full (15 tiles)", 3, 5, plainTiles(3, 15)),
            Case("3x5 plain overflow (18 tiles)", 3, 5, plainTiles(3, 18)),
            Case("3x5 clock default repro (6 rows)", 3, 5, clockFirstTiles(3, 5, 1)),
            Case("3x6 plain full (18 tiles)", 3, 6, plainTiles(3, 18)),
            Case("3x6 plain overflow (21 tiles)", 3, 6, plainTiles(3, 21)),
            Case("3x6 clock (7 rows)", 3, 6, clockFirstTiles(3, 6, 1)),
            Case("4x5 plain full (20 tiles, fits)", 4, 5, plainTiles(4, 20)),
            Case("4x5 plain overflow (24 tiles)", 4, 5, plainTiles(4, 24)),
            Case("4x5 clock (6 rows)", 4, 5, clockFirstTiles(4, 5, 1)),
            Case("4x6 plain full (24 tiles)", 4, 6, plainTiles(4, 24)),
            Case("4x6 plain overflow (28 tiles)", 4, 6, plainTiles(4, 28)),
            Case("4x6 clock (6 rows)", 4, 6, clockFirstTiles(4, 6, 0))
        )
        for (c in cases) {
            val sim = simulate(c.cols, c.rows, c.tiles)
            val visited = walkDownToLastRow(sim)
            val bottom = bottomRowSpan(sim.geo)
            val last = visited.last()
            val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
            assertTrue("${c.label}: D-pad did not reach a bottom-row tile", lastSpan.y + lastSpan.h == bottom.y + bottom.h)
            assertTrue("${c.label}: bottom row tile was never focused", visited.any { (id, _) ->
                val s = sim.geo.layout.spans.first { it.tile.id == id }
                s.y + s.h == bottom.y + bottom.h
            })
            assertBottomFits(sim, lastSpan, last.second, "${c.label} last")
            assertTrue("${c.label}: last-row scroll must not exceed maxY", last.second <= sim.maxY)
            // Confirm the last row was NOT already fully visible at offset 0 when scrolling is needed.
            if (sim.maxY > 0) {
                assertTrue("${c.label}: expected a non-zero scroll to reveal the bottom row", last.second > 0)
            }
        }
    }

    @Test fun focusRingAndBreathingClearanceIsAppliedWhenMarginsAreTight() {
        // marginBottom=0 plus the largest focus ring (8dp stroke, 115% ELEVATION_SHADOW).
        val cfg = FocusCfg(
            strokeDp = 8, scalePct = 115, shadow = true,
            style = FocusVisualStyle.ELEVATION_SHADOW
        )
        val sim = simulate(3, 5, clockFirstTiles(3, 5, 1), marginBottomDp = 0, focus = cfg)
        // ring = max(140*7.5% + 12/2, 12*1.8/2) = max(16.5, 10.8) = 17; +4dp*1.5=6 → need 23px.
        assertEquals(17, sim.ringOutset)
        val breathing = HomeScrollLimits.BOTTOM_BREATHING_DP * kyf42.density
        // The final geometry must include extra bottom margin so the largest ring still fits.
        assertTrue(
            "extra bottom clearance was not baked into geometry (bottom=${sim.geo.bottom})",
            sim.geo.bottom >= kyf42.barInset - 0.01f + sim.ringOutset + breathing - 0.01f
        )
        val visited = walkDownToLastRow(sim)
        val last = visited.last()
        val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
        assertBottomFits(sim, lastSpan, last.second, "extreme ring")
        // And the default config must keep the geometry byte-identical (no extra margin).
        val baseDefault = simulate(3, 5, clockFirstTiles(3, 5, 1)).geo
        val fixedDefault = simulate(3, 5, clockFirstTiles(3, 5, 1)).geo
        // Board rounds raw margins to Int px before metrics: 96 + round(9dp*1.5) = 110.
        assertEquals(96f + 14f, baseDefault.bottom, 0.01f)
        assertEquals(96f + 14f, fixedDefault.bottom, 0.01f)
    }

    // --- bottom inset matrix: API22 / API27 / API29+ -----------------------------------

    @Test fun bottomInsetsAcrossApiLevelsStillRevealTheLastRow() {
        val screens = listOf(
            // API22 / KYF31-like: the 96px OEM nav bar sits outside the 758px Home window.
            Screen(api = 22, width = 480, height = 758, topInset = 54, barInset = 0),
            // API27: 96px nav bar inside the Home window (no fitSystemWindows double padding).
            Screen(api = 27, width = 480, height = 854, topInset = 54, barInset = 96),
            // API29 KYF42: 96px OEM bar overlays the full-height 854px Board.
            Screen(api = 29, width = 480, height = 854, topInset = 54, barInset = 96),
            // API30+ gesture / edge-to-edge, status hidden: 48px nav inset, top inset 0.
            Screen(api = 30, width = 480, height = 854, topInset = 0, barInset = 48),
            Screen(api = 33, width = 480, height = 854, topInset = 54, barInset = 48)
        )
        val fixtures = listOf(
            Fixture("3x5 plain", 3, 5, plainTiles(3, 15)),
            Fixture("3x5 clock", 3, 5, clockFirstTiles(3, 5, 1)),
            Fixture("3x6 plain", 3, 6, plainTiles(3, 18)),
            Fixture("4x6 plain", 4, 6, plainTiles(4, 24))
        )
        for (s in screens) {
            for ((label, cols, rows, tiles) in fixtures) {
                val sim = simulate(cols, rows, tiles, screen = s)
                val bottom = bottomRowSpan(sim.geo)
                val visited = walkDownToLastRow(sim)
                val last = visited.last()
                val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
                assertEquals("API${s.api} $label: last visited tile is the bottom row",
                    bottom.y + bottom.h, lastSpan.y + lastSpan.h)
                assertBottomFits(sim, lastSpan, last.second, "API${s.api} $label")
                val barTop = s.height - s.barInset
                // The bar top itself must never be crossed by the ring, regardless of margin.
                val bottomScreen = tileBottomOnScreen(sim.geo, lastSpan, last.second)
                assertTrue("API${s.api} $label: ring crosses the bottom bar top", bottomScreen + sim.ringOutset <= barTop + 0.51f)
            }
        }
    }

    @Test fun bottomMarginZeroStillClearsTheBar() {
        // No configured marginBottom: the old limit sat exactly on the bar top (ring clipped).
        val sim = simulate(3, 5, plainTiles(3, 15), marginBottomDp = 0)
        val bottom = bottomRowSpan(sim.geo)
        val visited = walkDownToLastRow(sim)
        val last = visited.last()
        val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
        assertBottomFits(sim, lastSpan, last.second, "marginBottom=0")
        val breathing = HomeScrollLimits.BOTTOM_BREATHING_DP * kyf42.density
        assertTrue("marginBottom=0 must still gain ring+breathing clearance",
            sim.geo.bottom >= kyf42.barInset + sim.ringOutset + breathing - 0.01f)
        assertTrue("scroll still reaches the last row", lastSpan.y + lastSpan.h == bottom.y + bottom.h)
    }

    @Test fun kyf31WindowThatAlreadyExcludesTheNavBarDoesNotReserveItTwice() {
        // API22 / KYF31 evidence (dsh_closeout_0p): DecorView 854, content + Board 758,
        // OEM NavigationBar window 758..854. The coordinator still passes the 96px
        // navigation_bar_height as extraBottomInsetPx; Board must not subtract it again.
        assertEquals(
            0,
            HomeScrollLimits.effectiveBottomBarInsetPx(
                requestedInsetPx = 96, systemNavHeightPx = 96,
                boardBottomOnScreenPx = 758, windowHeightPx = 854, appDrawnBarVisible = false
            )
        )
        // F-03L and KYF42: Board extends to the DecorView bottom (854) -> keep the 96px inset.
        assertEquals(
            96,
            HomeScrollLimits.effectiveBottomBarInsetPx(96, 96, 854, 854, appDrawnBarVisible = false)
        )
        // APP_CUSTOM's own bar (63px on KYF31, 63+96px on KYF42) is always kept.
        assertEquals(63, HomeScrollLimits.effectiveBottomBarInsetPx(63, 96, 758, 854, appDrawnBarVisible = true))
        assertEquals(63, HomeScrollLimits.effectiveBottomBarInsetPx(63, 96, 758, 854, appDrawnBarVisible = false))
        assertEquals(159, HomeScrollLimits.effectiveBottomBarInsetPx(159, 96, 854, 854, appDrawnBarVisible = true))
        // Unknown geometry (root not measured yet) keeps the conservative value.
        assertEquals(96, HomeScrollLimits.effectiveBottomBarInsetPx(96, 96, 0, 0, appDrawnBarVisible = false))
        // Zero request stays zero.
        assertEquals(0, HomeScrollLimits.effectiveBottomBarInsetPx(0, 96, 854, 854, appDrawnBarVisible = false))

        // With the corrected effective inset the 3x5 clock layout on API22 shows four full
        // rows and its last row ends 14px above the bar (the normal marginBottom).
        val kyf31 = Screen(api = 22, width = 480, height = 758, topInset = 54, barInset = 0)
        val sim = simulate(3, 5, clockFirstTiles(3, 5, 1), screen = kyf31)
        assertEquals(4, sim.visibleRows)
        assertEquals(225, sim.maxY)
        val visited = walkDownToLastRow(sim)
        val lastSpan = sim.geo.layout.spans.first { it.tile.id == visited.last().first }
        assertEquals(6, lastSpan.y + lastSpan.h)
        val gapToBar = kyf31.height - tileBottomOnScreen(sim.geo, lastSpan, visited.last().second)
        assertEquals("last row should sit on the normal 14px bottom margin", 14f, gapToBar, 0.01f)

        // The old double-reserved value would only fit 3 rows and leave the last row ~110px
        // above the bar (96px of it wasted) — this is what the policy prevents.
        val doubled = simulate(3, 5, clockFirstTiles(3, 5, 1), screen = Screen(22, 480, 758, 54, 96))
        assertEquals(3, doubled.visibleRows)
        val dVisited = walkDownToLastRow(doubled)
        val dLast = doubled.geo.layout.spans.first { it.tile.id == dVisited.last().first }
        val dGap = 758f - tileBottomOnScreen(doubled.geo, dLast, dVisited.last().second)
        assertTrue("double-reserved inset leaves ~110px gap; got $dGap", dGap > 100f)
    }

    // --- horizontal infinite flow rightmost column clearance ---------------------------

    @Test fun horizontalFlowRightmostColumnClearsTheRightEdge() {
        // 8 streaming columns × 4 fixed rows on KYF42; two columns fit, so the rightmost
        // column must be reached via D-pad look-ahead and stay fully inside the screen.
        val sim = simulate(3, 4, hTiles(8, 4), horizontal = true)
        assertTrue("horizontal flow expected", sim.geo.horizontal)
        assertEquals(4, sim.geo.layout.rows)
        assertEquals(8, sim.geo.layout.end)
        val visited = walkRightToLastColumn(sim)
        val last = visited.last()
        val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
        assertEquals("D-pad did not reach the rightmost column", 8, lastSpan.x + lastSpan.w)
        val r = tileRightOnScreen(sim.geo, lastSpan, last.second)
        val breathing = HomeScrollLimits.RIGHT_BREATHING_DP * kyf42.density
        assertTrue("rightmost column clipped: r=$r offset=${last.second} maxX=${sim.maxY}",
            r + sim.ringOutset + breathing <= kyf42.width + 0.51f)
        assertTrue("horizontal scroll was needed", last.second > 0)
        assertTrue("never scroll past maxX", last.second <= sim.maxY)
    }

    @Test fun horizontalExtremeRingGetsRightClearanceAndZeroMarginIsProtected() {
        val cfg = FocusCfg(
            strokeDp = 8, scalePct = 115, shadow = true,
            style = FocusVisualStyle.ELEVATION_SHADOW
        )
        val sim = simulate(3, 4, hTiles(6, 4), horizontal = true,
            marginRightDp = 0, focus = cfg)
        assertTrue("expected ring outset > 0", sim.ringOutset >= 17)
        assertTrue("zero marginRight must gain extra clearance", sim.geo.right >= sim.ringOutset + 6f - 0.01f)
        val visited = walkRightToLastColumn(sim)
        val last = visited.last()
        val lastSpan = sim.geo.layout.spans.first { it.tile.id == last.first }
        assertEquals(6, lastSpan.x + lastSpan.w)
        val r = tileRightOnScreen(sim.geo, lastSpan, last.second)
        assertTrue("extreme ring clipped at right: r=$r ring=${sim.ringOutset} width=${kyf42.width}",
            r + sim.ringOutset <= kyf42.width + 0.51f)
        // Without clearance the old limit ended at width - 15 → 19px ring crossed the edge.
        val baseRight = kyf42.width - 15f
        assertTrue("old right margin would have clipped this ring", baseRight + sim.ringOutset > kyf42.width)
    }

    // --- source contract: Board actually uses the tested helpers -----------------------

    private fun projectFile(rel: String): File {
        val candidates = listOf(File("app/$rel"), File(rel), File("../app/$rel"))
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    @Test fun boardUsesMeasuredViewportRowsAndEdgeClearance() {
        val board = projectFile("src/main/java/zes/grh/core/grid/Board.kt").readText()
        assertTrue("Board must use measured visible rows for D-pad focus",
            board.contains("HomeScrollLimits.visibleRows(geo)"))
        assertTrue("Board must use maxTopRow instead of bottomRow - rows",
            board.contains("HomeScrollLimits.maxTopRow(geo, visibleRows)"))
        assertTrue("Board must bake bottom focus-ring clearance into geometry",
            board.contains("HomeScrollLimits.bottomScrollExtraPx("))
        assertTrue("Board must bake right focus-ring clearance into horizontal geometry",
            board.contains("HomeScrollLimits.rightScrollExtraPx("))
        assertTrue("Board must drop an already-excluded system nav inset (API22/KYF31 double count)",
            board.contains("HomeScrollLimits.effectiveBottomBarInsetPx("))
        assertTrue("Board must resolve the effective bottom inset in rebuild()",
            board.contains("effectiveBottomInsetPx = resolveBottomInsetPx()"))
        assertFalse("raw extraBottomInsetPx must not be added to the geometry directly",
            board.contains("+ extraBottomInsetPx else"))
        assertTrue("currentTopRow must use ceil so a partially clipped top row is not 'visible'",
            board.contains("ceil(offsetY.toDouble() / geo.dy)"))
        assertFalse("old zero-maxTop bug formula must be gone",
            board.contains("geo.layout.bottomRow - geo.layout.rows"))
        assertFalse("old bottomRow + rows - rows no-op must be gone",
            board.contains("model.layout.bottomRow + geo.layout.rows - geo.layout.rows"))
        assertFalse("focus navigation must not use the configured row count as viewportRows",
            board.contains("viewportRows = geo.layout.rows"))
        assertFalse("badge mapping must not use the configured row count as viewportRows",
            board.contains("viewportRows = geo.layout.rows,"))

        val helper = projectFile("src/main/java/zes/grh/core/grid/HomeScrollLimits.kt").readText()
        assertTrue(helper.contains("object HomeScrollLimits"))
        assertTrue(helper.contains("fun visibleRows(geo: Geometry)"))
        assertTrue(helper.contains("fun maxTopRow("))
        assertTrue(helper.contains("fun focusRingOutsetPx("))
        assertTrue(helper.contains("fun bottomScrollExtraPx("))
        assertTrue(helper.contains("fun rightScrollExtraPx("))
    }
}
