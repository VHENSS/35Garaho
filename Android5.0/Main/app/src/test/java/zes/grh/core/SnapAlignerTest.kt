package zes.grh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapAlignerTest {
    private fun aligner(w: Float = 1000f, h: Float = 600f): SnapAligner =
        SnapAligner().apply { begin(w, h) }

    @Test fun snapsLeftToCanvasEdge() {
        val a = aligner()
        a.snapBounds(4f, 100f, 104f, 140f, 8f)
        assertTrue(a.snappedX)
        assertEquals(-4f, a.deltaX, 0.001f)
        assertEquals(0f, a.guideX, 0.001f)
        assertFalse(a.snappedY)
        assertTrue(a.guideY.isNaN())
    }

    @Test fun snapsCentreToCanvasCentre() {
        val a = aligner()
        // centre x = 497 -> 3 px from canvas centre 500
        a.snapBounds(447f, 100f, 547f, 140f, 8f)
        assertTrue(a.snappedX)
        assertEquals(3f, a.deltaX, 0.001f)
        assertEquals(500f, a.guideX, 0.001f)
    }

    @Test fun snapsRightEdgeToOtherElementLeftEdge() {
        val a = aligner()
        a.addTarget(400f, 50f, 600f, 90f)
        // dragged right edge 404 -> 4 px past other's left edge 400
        a.snapBounds(304f, 300f, 404f, 340f, 8f)
        assertTrue(a.snappedX)
        assertEquals(-4f, a.deltaX, 0.001f)
        assertEquals(400f, a.guideX, 0.001f)
    }

    @Test fun snapsElementToElementEdgesAndCentre() {
        val a = aligner()
        a.addTarget(200f, 100f, 400f, 180f)
        // dragged centre 300 == target centre; top 102 -> target top 100
        a.snapBounds(250f, 102f, 350f, 142f, 8f)
        assertTrue(a.snappedX)
        assertEquals(0f, a.deltaX, 0.001f)
        assertEquals(300f, a.guideX, 0.001f)
        assertTrue(a.snappedY)
        assertEquals(-2f, a.deltaY, 0.001f)
        assertEquals(100f, a.guideY, 0.001f)
    }

    @Test fun snapsBottomToOtherTop() {
        val a = aligner()
        a.addTarget(100f, 400f, 300f, 500f)
        // dragged bottom at 404 -> snaps to other top at 400
        a.snapBounds(600f, 324f, 700f, 404f, 8f)
        assertTrue(a.snappedY)
        assertEquals(-4f, a.deltaY, 0.001f)
        assertEquals(400f, a.guideY, 0.001f)
    }

    @Test fun noSnapOutsideThreshold() {
        val a = aligner()
        a.addTarget(400f, 50f, 600f, 90f)
        a.snapBounds(20f, 200f, 120f, 240f, 8f)
        assertFalse(a.snappedX)
        assertFalse(a.snappedY)
        assertTrue(a.guideX.isNaN())
        assertEquals(0f, a.deltaX, 0.001f)
    }

    @Test fun hysteresisKeepsSnapJustPastThresholdThenReleases() {
        val a = aligner()
        a.addTarget(400f, 50f, 600f, 90f)
        a.snapBounds(304f, 300f, 404f, 340f, 8f) // right 404 -> snaps to 400
        assertTrue(a.snappedX)
        // pointer drifts 10 px further: still within 8 * 1.6 = 12.8 -> stays locked to 400
        a.snapBounds(290f, 300f, 390f, 340f, 8f)
        assertTrue(a.snappedX)
        assertEquals(400f, a.guideX, 0.001f)
        // pointer leaves the hysteresis band -> releases
        a.snapBounds(320f, 300f, 420f, 340f, 8f)
        assertFalse(a.snappedX)
        assertTrue(a.guideX.isNaN())
    }

    @Test fun endClearsGuidesAndLocks() {
        val a = aligner()
        a.addTarget(400f, 50f, 600f, 90f)
        a.snapBounds(304f, 300f, 404f, 340f, 8f)
        assertTrue(a.snappedX)
        a.end()
        assertFalse(a.snappedX)
        assertFalse(a.snappedY)
        assertTrue(a.guideX.isNaN())
        assertTrue(a.guideY.isNaN())
        // the next drag starts unlocked
        a.reset(1000f, 600f)
        a.addTarget(400f, 50f, 600f, 90f)
        a.snapBounds(320f, 300f, 420f, 340f, 8f)
        assertFalse(a.snappedX)
    }

    @Test fun clearTargetsKeepsOnlyCanvasAxes() {
        val a = aligner()
        a.addTarget(400f, 50f, 600f, 90f)
        a.clearTargets()
        a.snapBounds(304f, 300f, 404f, 340f, 8f)
        assertFalse(a.snappedX) // 400 target gone; canvas centre 500 not within 8
    }
}
