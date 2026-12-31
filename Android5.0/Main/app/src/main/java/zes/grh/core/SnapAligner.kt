package zes.grh.core

import android.graphics.RectF
import kotlin.math.abs

/**
 * Reusable element-to-element magnetic snapping engine shared by every visual editor
 * (LockScreen, ClockEditor, WidgetLayoutEditor, AppTileEditor).
 *
 * Usage per drag frame:
 *   aligner.reset(width, height)          // canvas edges + centre axes added
 *   aligner.addTarget(rectOfOther)        // left/centre/right + top/centre/bottom
 *   aligner.snap(draggedRect, threshold)  // writes deltaX/deltaY and guideX/guideY
 *   draggedRect.offset(aligner.deltaX, aligner.deltaY)
 *
 * All maths is allocation-free: the engine keeps its own fixed float arrays and the
 * caller passes a reusable RectF. Release hysteresis keeps a snapped axis locked until
 * the pointer leaves threshold * 1.6, so the snap feels crisp instead of jittering.
 */
class SnapAligner {
    /** Vertical guide line position (canvas x), or NaN when no X snap is active. */
    var guideX = Float.NaN
        private set
    /** Horizontal guide line position (canvas y), or NaN when no Y snap is active. */
    var guideY = Float.NaN
        private set
    var deltaX = 0f
        private set
    var deltaY = 0f
        private set
    var snappedX = false
        private set
    var snappedY = false
        private set

    private var canvasW = 0f
    private var canvasH = 0f
    private val xs = FloatArray(MAX_TARGETS)
    private val ys = FloatArray(MAX_TARGETS)
    private var nx = 0
    private var ny = 0
    private var lockedX = Float.NaN
    private var lockedY = Float.NaN

    /** Start a fresh drag: drops hysteresis locks. */
    fun begin(w: Float, h: Float) {
        lockedX = Float.NaN
        lockedY = Float.NaN
        reset(w, h)
    }

    /** Per-frame reset: canvas edges, canvas centre and (optionally) a safe rect. */
    fun reset(w: Float, h: Float) {
        canvasW = w
        canvasH = h
        nx = 0
        ny = 0
        guideX = Float.NaN
        guideY = Float.NaN
        deltaX = 0f
        deltaY = 0f
        snappedX = false
        snappedY = false
        addX(0f); addX(w * .5f); addX(w)
        addY(0f); addY(h * .5f); addY(h)
    }

    /** Reset without implicit canvas axes; callers add their own canvas rect via addTarget. */
    fun resetEmpty() {
        nx = 0
        ny = 0
        guideX = Float.NaN
        guideY = Float.NaN
        deltaX = 0f
        deltaY = 0f
        snappedX = false
        snappedY = false
    }

    fun addX(v: Float) { if (nx < MAX_TARGETS) xs[nx++] = v }
    fun addY(v: Float) { if (ny < MAX_TARGETS) ys[ny++] = v }

    /** Add a full element rectangle: left / centre / right and top / centre / bottom. */
    fun addTarget(r: RectF) {
        if (r.isEmpty) return
        addX(r.left); addX(r.centerX()); addX(r.right)
        addY(r.top); addY(r.centerY()); addY(r.bottom)
    }
    fun addTarget(left: Float, top: Float, right: Float, bottom: Float) {
        addX(left); addX((left + right) * .5f); addX(right)
        addY(top); addY((top + bottom) * .5f); addY(bottom)
    }
    /** Anchored single-point elements (widget part handles) contribute both axes. */
    fun addPoint(x: Float, y: Float) { addX(x); addY(y) }

    fun clearTargets() { nx = 3; ny = 3 } // keeps canvas edges + centre only

    /**
     * Snap [rect] to the nearest candidate on each axis. Deltas must be added to the
     * rectangle's left/top (the caller decides how to apply them). Guide positions are
     * the exact reference axis values so the caller can draw the line through both the
     * dragged element and the element it references.
     */
    fun snap(rect: RectF, threshold: Float) {
        snapBounds(rect.left, rect.top, rect.right, rect.bottom, threshold)
    }

    /** Float-only overload (used by unit tests so no Android framework classes are touched). */
    fun snapBounds(left: Float, top: Float, right: Float, bottom: Float, threshold: Float) {
        val cx = (left + right) * .5f
        val cy = (top + bottom) * .5f
        var bestAbs = Float.MAX_VALUE
        var bestDelta = 0f
        var bestTarget = Float.NaN
        if (!lockedX.isNaN()) {
            val d = nearestDelta(lockedX, left, cx, right)
            if (abs(d) <= threshold * HYSTERESIS) { bestAbs = abs(d); bestDelta = d; bestTarget = lockedX }
        }
        if (bestTarget.isNaN()) {
            for (i in 0 until nx) {
                val t = xs[i]
                val d = nearestDelta(t, left, cx, right)
                val ad = abs(d)
                if (ad <= threshold && ad < bestAbs) { bestAbs = ad; bestDelta = d; bestTarget = t }
            }
        }
        snappedX = !bestTarget.isNaN()
        deltaX = if (snappedX) bestDelta else 0f
        guideX = if (snappedX) bestTarget else Float.NaN
        lockedX = if (snappedX) bestTarget else Float.NaN

        bestAbs = Float.MAX_VALUE
        bestDelta = 0f
        bestTarget = Float.NaN
        if (!lockedY.isNaN()) {
            val d = nearestDelta(lockedY, top, cy, bottom)
            if (abs(d) <= threshold * HYSTERESIS) { bestAbs = abs(d); bestDelta = d; bestTarget = lockedY }
        }
        if (bestTarget.isNaN()) {
            for (i in 0 until ny) {
                val t = ys[i]
                val d = nearestDelta(t, top, cy, bottom)
                val ad = abs(d)
                if (ad <= threshold && ad < bestAbs) { bestAbs = ad; bestDelta = d; bestTarget = t }
            }
        }
        snappedY = !bestTarget.isNaN()
        deltaY = if (snappedY) bestDelta else 0f
        guideY = if (snappedY) bestTarget else Float.NaN
        lockedY = if (snappedY) bestTarget else Float.NaN
    }

    /** Clear guides and locks when the drag ends (ACTION_UP / ACTION_CANCEL). */
    fun end() {
        guideX = Float.NaN
        guideY = Float.NaN
        deltaX = 0f
        deltaY = 0f
        snappedX = false
        snappedY = false
        lockedX = Float.NaN
        lockedY = Float.NaN
    }

    /** Signed delta from the closest of the three anchors to target. */
    private fun nearestDelta(target: Float, a: Float, b: Float, c: Float): Float {
        val da = target - a
        val db = target - b
        val dc = target - c
        val aa = abs(da)
        val ab = abs(db)
        val ac = abs(dc)
        return if (aa <= ab && aa <= ac) da else if (ab <= ac) db else dc
    }

    companion object {
        private const val MAX_TARGETS = 120
        /** A locked axis releases after the pointer leaves 1.6× the capture threshold. */
        const val HYSTERESIS = 1.6f
    }
}
