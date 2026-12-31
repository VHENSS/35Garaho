package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM tests for the edit-motion helpers: the "what if" drag / resize preview planner
 * must produce exactly the layout Desktop.place() would commit, without mutating any Tile
 * or the live Layout, and the box / timing helpers must stay bounded.
 */
class EditMotionTest {

    private fun sampleTiles(): MutableList<Tile> = mutableListOf(
        Tile("clock", 4, 4, 0, 0), Tile("calendar", 4, 4, 4, 0),
        Tile("weather", 4, 2, 0, 4), Tile("alarm", 4, 2, 0, 6),
        Tile("music", 4, 4), Tile("controls", 4, 2),
        Tile("settings"), Tile("drawer", 1, 1),
        Tile("sample.app0/.Main"), Tile("sample.app1/.Main"), Tile("sample.app2/.Main")
    )

    private fun scenario(
        cols: Int = 12, rows: Int = 8, paged: Boolean = false,
        tiles: MutableList<Tile> = sampleTiles(),
        stretch: Boolean = false
    ): Triple<MutableList<Tile>, Layout, Geometry> {
        val layout = Layout(cols, rows, paged)
        layout.arrange(tiles)
        layout.commit()
        val geo = Geometry(1200, 800, layout, stretch, 50f, 50f, 50f, 50f, 15f, 15f)
        return Triple(tiles, layout, geo)
    }

    private fun fingerprint(layout: Layout): Map<String, List<Int>> = fingerprint(layout.spans)

    private fun fingerprint(spans: List<Span>): Map<String, List<Int>> =
        spans.associate { it.tile.id to listOf(it.x, it.y, it.w, it.h) }

    private fun assertNoOverlap(layout: Layout, tag: String) = assertNoOverlap(layout.spans, layout.rows, tag)

    private fun assertNoOverlap(spans: List<Span>, rows: Int, tag: String) {
        val used = HashMap<Int, String>()
        for (s in spans) {
            assertTrue("$tag bad span ${s.tile.id}", s.x >= 0 && s.y >= 0 && s.y + s.h <= rows)
            for (x in s.x until s.x + s.w) for (y in s.y until s.y + s.h) {
                val key = x * 16 + y
                val other = used.put(key, s.tile.id)
                assertTrue("$tag overlap $other/${s.tile.id} at $x,$y", other == null)
            }
        }
    }

    @Test
    fun dragPreviewYieldsTilesLikePlaceWouldButLeavesStateUntouched() {
        val (tiles, layout, geo) = scenario()
        val clock = tiles.first { it.id == "clock" }
        val clockBefore = layout.spans.first { it.tile.id == "clock" }
        val calendarBefore = layout.spans.first { it.tile.id == "calendar" }
        val tilesBefore = tiles.map { it.copy() }
        val layoutBefore = fingerprint(layout)

        val planner = EditPreviewPlanner()
        assertTrue(planner.plan(geo, tiles, "clock", calendarBefore.x, calendarBefore.y))

        val moved = planner.span("clock")!!
        assertEquals(calendarBefore.x, moved.x)
        assertEquals(calendarBefore.y, moved.y)
        assertEquals(clockBefore.w, moved.w)
        assertEquals(clockBefore.h, moved.h)
        // The calendar was occupying the target slot, so it must yield to the vacated slot.
        val yielded = planner.span("calendar")!!
        assertEquals(clockBefore.x, yielded.x)
        assertEquals(clockBefore.y, yielded.y)
        // The preview is exactly the arrangement Desktop.place() would commit.
        val copies = tiles.map { it.copy() }
        val movedCopy = copies.first { it.id == "clock" }
        val oracle = Layout(layout.cols, layout.rows, layout.paged)
        oracle.arrange(copies, movedCopy, calendarBefore.x, calendarBefore.y)
        assertEquals(fingerprint(oracle), fingerprint(planner.spans))
        assertNoOverlap(planner.spans, layout.rows, "drag preview")
        // Preview only: no tile (col/row/w/h) and no live span changed.
        assertEquals(tilesBefore, tiles)
        assertEquals(layoutBefore, fingerprint(layout))
        assertEquals(tiles.size, planner.spans.size)

        // Planning the original slot again restores the original arrangement.
        val clockNow = tiles.first { it.id == "clock" }
        assertTrue(planner.plan(geo, tiles, "clock", clockNow.col, clockNow.row))
        assertEquals(layoutBefore, fingerprint(planner.spans))
    }

    @Test
    fun resizePreviewAvoidsOtherTilesUsingCopiedCandidateSize() {
        val small = mutableListOf(
            Tile("clock", 2, 2, 0, 0), Tile("sample.app0/.Main", 1, 1),
            Tile("sample.app1/.Main", 1, 1), Tile("weather", 4, 2, 0, 2)
        )
        val (tiles, layout, geo) = scenario(6, 4, false, small)
        val clock = tiles.first { it.id == "clock" }
        val before = tiles.map { it.copy() }
        val layoutBefore = fingerprint(layout)

        val planner = EditPreviewPlanner()
        assertTrue(planner.plan(geo, tiles, "clock", clock.col, clock.row, 4, 2))
        val resized = planner.span("clock")!!
        assertEquals(clock.col, resized.x)
        assertEquals(clock.row, resized.y)
        assertEquals(4, resized.w)
        assertEquals(2, resized.h)

        // Ground truth: arrange copies where only the candidate's w/h differ.
        val copies = tiles.map { it.copy() }
        val resizedCopy = copies.first { it.id == "clock" }
        resizedCopy.w = 4
        resizedCopy.h = 2
        val oracle = Layout(layout.cols, layout.rows, layout.paged).also {
            it.arrange(copies, resizedCopy, clock.col, clock.row)
        }
        assertEquals(fingerprint(oracle), fingerprint(planner.spans))
        assertNoOverlap(planner.spans, layout.rows, "resize preview")

        // A larger candidate must displace at least one neighbour somewhere in the preview.
        assertTrue(
            "resize preview should move at least one other tile",
            planner.spans.any {
                it.tile.id != "clock" && layoutBefore[it.tile.id] !=
                    listOf(it.x, it.y, it.w, it.h)
            }
        )
        // Still a preview: the real tile sizes and positions are untouched.
        assertEquals(before, tiles)
        assertEquals(layoutBefore, fingerprint(layout))

        // Backing the candidate out to the current size restores the original arrangement.
        assertTrue(planner.plan(geo, tiles, "clock", clock.col, clock.row, 2, 2))
        assertEquals(layoutBefore, fingerprint(planner.spans))
    }

    @Test
    fun previewPlanStaysConsistentOnPagedGridsAndAcrossReuse() {
        val (tiles, layout, geo) = scenario(6, 4, true)
        val planner = EditPreviewPlanner()
        // Target page 2, column 1 (col = 6 + 1), row 0.
        assertTrue(planner.plan(geo, tiles, "clock", 7, 0))
        val moved = planner.span("clock")!!
        assertEquals(1, moved.x / layout.cols)
        assertEquals(7, moved.x)
        assertEquals(0, moved.y)
        assertTrue(moved.x % layout.cols + moved.w <= layout.cols)
        assertNoOverlap(planner.spans, layout.rows, "paged preview")

        // Reusing the planner for a resize lands on the same Layout instance but is fresh.
        assertTrue(planner.plan(geo, tiles, "clock", 0, 0, 4, 2))
        assertEquals(4, planner.span("clock")!!.w)
        assertEquals(2, planner.span("clock")!!.h)
        assertEquals(tiles.size, planner.spans.size)

        // Unknown tile id: refuse to plan (never half-apply).
        assertFalse(planner.plan(geo, tiles, "missing", 0, 0))
    }

    @Test
    fun boxMatchesTheBoardsOriginalRebuildGeometry() {
        for (paged in listOf(false, true)) for (stretch in listOf(false, true)) {
            for (appInset in listOf(0f, 4f, 12f)) {
                val (_, layout, geo) = scenario(12, 8, paged, stretch = stretch)
                for (s in layout.spans) {
                    // Independent re-statement of the formula Board.rebuild() has always used.
                    val w = s.w * geo.dx - geo.gx
                    val h = s.h * geo.dy - geo.gy
                    var l = geo.x(s.x)
                    var t = geo.startY + s.y * geo.dy
                    var r = l + w
                    var b = t + h
                    if (!stretch && s.w == s.h) {
                        l += max(0f, w - h) / 2f
                        r -= max(0f, w - h) / 2f
                        t += max(0f, h - w) / 2f
                        b -= max(0f, h - w) / 2f
                    }
                    if (s.tile.app) {
                        val pad = min(appInset, min(r - l, b - t) * .36f)
                        l += pad; t += pad; r -= pad; b -= pad
                    }
                    val box = EditBox().setSpan(s, geo, stretch, appInset)
                    assertEquals("left ${s.tile.id}", l, box.left, .001f)
                    assertEquals("top ${s.tile.id}", t, box.top, .001f)
                    assertEquals("right ${s.tile.id}", r, box.right, .001f)
                    assertEquals("bottom ${s.tile.id}", b, box.bottom, .001f)
                }
            }
        }
    }

    @Test
    fun timingAndBlendStayBounded() {
        assertEquals(120, EditTiming.base(0))
        assertEquals(800, EditTiming.base(100000))
        for (base in listOf(120, 240, 340, 480, 800)) {
            val preview = EditTiming.preview(base)
            val target = EditTiming.target(base)
            val settle = EditTiming.settle(base)
            assertTrue("preview $preview", preview in EditTiming.PREVIEW_MIN..EditTiming.PREVIEW_MAX)
            assertTrue("target $target", target in EditTiming.TARGET_MIN..EditTiming.TARGET_MAX)
            assertTrue("settle $settle", settle in EditTiming.SETTLE_MIN..EditTiming.SETTLE_MAX)
            // Durations never disappear (the caller may pass an out-of-range preference).
            assertTrue(preview >= 80 && target >= 80 && settle >= 160)
        }
        // Out-of-range preferences are clamped instead of producing runaway durations.
        assertEquals(EditTiming.PREVIEW_MIN, EditTiming.preview(-50))
        assertEquals(EditTiming.PREVIEW_MAX, EditTiming.preview(99999))
        assertEquals(EditTiming.SETTLE_MAX, EditTiming.settle(99999))

        val from = EditBox().set(0f, 0f, 10f, 10f)
        val to = EditBox().set(10f, 20f, 30f, 40f)
        val out = EditBox()
        out.blend(from, to, 0f)
        assertTrue(out.sameAs(from))
        out.blend(from, to, 1f)
        assertTrue(out.sameAs(to))
        out.blend(from, to, .5f)
        assertTrue(out.sameAs(EditBox().set(5f, 10f, 20f, 25f)))
        assertTrue(abs(out.width - 15f) < .001f)
        assertEquals(2.5f, EditBox().apply { blend(from, to, .25f) }.left, .001f)
    }
    @Test fun infinitePreviewAndRegularPreviewDoNotShareRowConstraints() {
        val tiles = sampleTiles()
        val planner = EditPreviewPlanner()
        val (regular, _, oldGeo) = scenario(tiles = tiles)
        val space = Layout(12, 8, false, infinite = true)
        space.arrange(regular)
        val geo = Geometry(1200, 800, space, false, 50f, 50f, 50f, 50f, 15f, 15f)
        assertTrue(planner.plan(oldGeo, tiles, "clock", 22, 21))
        assertEquals(4, planner.span("clock")!!.y)
        val original = tiles.map { it.copy() }
        assertTrue(planner.plan(geo, tiles, "clock", -37, 65))
        assertEquals(-37, planner.span("clock")!!.x)
        assertEquals(65, planner.span("clock")!!.y)
        val placed = Layout(12, 8, false, infinite = true)
        placed.arrange(tiles, tiles.first(), -37, 65)
        assertEquals(fingerprint(placed), fingerprint(planner.spans))
        assertEquals(original, tiles)
        assertTrue(planner.plan(oldGeo, tiles, "clock", 22, 21))
        assertEquals(4, planner.span("clock")!!.y)
    }

    @Test fun freePanCustomHomeAndResetRespectBothAxes() {
        val layout = Layout(12, 8, false, infinite = true)
        val geo = Geometry(1200, 800, layout, true, 0f, 0f, 0f, 0f, 0f, 0f)
        val vp = BoardViewport()
        vp.configure(geo, false, 6, 8, true)
        vp.move(-400, -100)
        assertEquals(0L, vp.x)
        assertEquals(0L, vp.y)
        vp.move(7_451, 2_050)
        assertEquals(75, vp.column())
        assertEquals(21, vp.row())
        vp.configure(geo, true, 75, 21, true)
        assertEquals(7_500L, vp.x)
        assertEquals(2_100L, vp.y)
        vp.move(-4_000L, -2_000L)
        assertEquals(-40, vp.column())
        assertEquals(-20, vp.row())
        layout.arrange(listOf(Tile("clock", 4, 4, 0, 0, -19, -42)))
        vp.configure(geo, false, 0, 0, true)
        assertEquals(0L, vp.x)
        assertEquals(0L, vp.y)
        vp.move(-50_000L, -50_000L)
        assertEquals(-19, vp.column())
        assertEquals(-42, vp.row())
        val regular = Layout(12, 8, false)
        val old = Geometry(1200, 800, regular, true, 0f, 0f, 0f, 0f, 0f, 0f)
        vp.configure(old, true, 75, 21, true)
        vp.move(50_000L, 50_000L)
        assertEquals(0L, vp.y)
        assertEquals(0L, vp.homeX)
        assertEquals(0L, vp.homeY)
    }

    @Test fun snapUsesSignedHomeRelativePageStepsWithoutFractionalDrift() {
        val vp = BoardViewport()
        val pitch = 750.375
        val origin = -953L
        assertEquals(origin, vp.page(origin + 340, origin, origin, pitch, 0f, 470f))
        assertEquals(origin + 750L, vp.page(origin + 20, origin, origin, pitch, -600f, 470f))
        assertEquals(origin - 750L, vp.page(origin - 20, origin, origin, pitch, 600f, 470f))
        assertEquals(origin + 1501L, vp.page(origin + 1400, origin, origin, pitch, -600f, 470f))
        assertEquals(origin - 6003L, vp.page(origin - 6000, origin, origin, pitch, 0f, 470f))
    }

    @Test fun sparseFarCellKeepsOnePixelAccuracyBeyondIntSpace() {
        val geo = Geometry(4200, 3800, Layout(1, 1, false, infinite = true), true,
            30f, 30f, 30f, 30f, 3.2f, 4.7f)
        val vp = BoardViewport()
        vp.configure(geo, true, 999_999, -999_999, true)
        assertTrue(vp.homeX > Int.MAX_VALUE)
        assertTrue(vp.homeY < Int.MIN_VALUE)
        assertEquals(999_999, vp.column())
        assertEquals(-999_999, vp.row())
        val tile = Span(Tile("drawer"), 1, 1, 999_999, -999_999)
        val base = EditBox().setSpan(tile, geo, true, 0f, vp.baseX, vp.baseY)
        assertEquals(geo.startX, base.left, .51f)
        assertEquals(geo.startY, base.top, .51f)
        vp.move(vp.x + 1, vp.y - 1)
        assertEquals(-1f, vp.shiftX, 0f)
        assertEquals(1f, vp.shiftY, 0f)
        vp.rebase()
        val shifted = EditBox().setSpan(tile, geo, true, 0f, vp.baseX, vp.baseY)
        assertEquals(base.left - 1f, shifted.left, .001f)
        assertEquals(base.top + 1f, shifted.top, .001f)
        assertEquals(geo.ux, shifted.width, .001f)
        assertEquals(geo.uy, shifted.height, .001f)
    }
}
