package zes.grh.core;

import android.graphics.RectF;

/**
 * Reusable element-to-element magnetic snapping engine (shared by every visual editor:
 * LockScreen, ClockEditor, WidgetLayoutEditor, AppTileEditor).
 *
 * Usage per drag frame:
 *   aligner.reset(width, height)          // canvas edges + centre axes added
 *   aligner.addTarget(rectOfOther)        // left/centre/right + top/centre/bottom
 *   aligner.snap(draggedRect, threshold)  // writes deltaX/deltaY and guideX/guideY
 *   draggedRect.offset(aligner.deltaX, aligner.deltaY)
 *
 * Allocation-free: fixed float arrays and a reusable RectF supplied by the caller.
 * Release hysteresis keeps a snapped axis locked until the pointer leaves
 * threshold * 1.6, so the snap feels crisp instead of jittering.
 */
public class SnapAligner {
    public float guideX = Float.NaN;
    public float guideY = Float.NaN;
    public float deltaX = 0f;
    public float deltaY = 0f;
    public boolean snappedX = false;
    public boolean snappedY = false;

    private static final int MAX_TARGETS = 120;
    public static final float HYSTERESIS = 1.6f;

    private float canvasW = 0f;
    private float canvasH = 0f;
    private final float[] xs = new float[MAX_TARGETS];
    private final float[] ys = new float[MAX_TARGETS];
    private int nx = 0;
    private int ny = 0;
    private float lockedX = Float.NaN;
    private float lockedY = Float.NaN;

    /** Start a fresh drag: drops hysteresis locks. */
    public void begin(float w, float h) {
        lockedX = Float.NaN;
        lockedY = Float.NaN;
        reset(w, h);
    }

    /** Per-frame reset: canvas edges, canvas centre and (optionally) a safe rect. */
    public void reset(float w, float h) {
        canvasW = w;
        canvasH = h;
        nx = 0;
        ny = 0;
        guideX = Float.NaN;
        guideY = Float.NaN;
        deltaX = 0f;
        deltaY = 0f;
        snappedX = false;
        snappedY = false;
        addX(0f); addX(w * .5f); addX(w);
        addY(0f); addY(h * .5f); addY(h);
    }

    /** Reset without implicit canvas axes; callers add their own canvas rect via addTarget. */
    public void resetEmpty() {
        nx = 0;
        ny = 0;
        guideX = Float.NaN;
        guideY = Float.NaN;
        deltaX = 0f;
        deltaY = 0f;
        snappedX = false;
        snappedY = false;
    }

    public void addX(float v) { if (nx < MAX_TARGETS) xs[nx++] = v; }
    public void addY(float v) { if (ny < MAX_TARGETS) ys[ny++] = v; }

    /** Add a full element rectangle: left / centre / right and top / centre / bottom. */
    public void addTarget(RectF r) {
        if (r == null || r.isEmpty()) return;
        addX(r.left); addX(r.centerX()); addX(r.right);
        addY(r.top); addY(r.centerY()); addY(r.bottom);
    }
    public void addTarget(float left, float top, float right, float bottom) {
        addX(left); addX((left + right) * .5f); addX(right);
        addY(top); addY((top + bottom) * .5f); addY(bottom);
    }
    /** Anchored single-point elements (widget part handles) contribute both axes. */
    public void addPoint(float x, float y) { addX(x); addY(y); }

    public void clearTargets() { nx = 3; ny = 3; } // keeps canvas edges + centre only

    /** Snap a full rectangle; deltas must be added to its left/top. */
    public void snap(RectF rect, float threshold) {
        snapBounds(rect.left, rect.top, rect.right, rect.bottom, threshold);
    }

    /** Float-only overload (also keeps the engine framework-free for unit tests). */
    public void snapBounds(float left, float top, float right, float bottom, float threshold) {
        float cx = (left + right) * .5f;
        float cy = (top + bottom) * .5f;

        float bestAbs = Float.MAX_VALUE;
        float bestDelta = 0f;
        float bestTarget = Float.NaN;
        if (!Float.isNaN(lockedX)) {
            float d = nearestDelta(lockedX, left, cx, right);
            if (Math.abs(d) <= threshold * HYSTERESIS) { bestAbs = Math.abs(d); bestDelta = d; bestTarget = lockedX; }
        }
        if (Float.isNaN(bestTarget)) {
            for (int i = 0; i < nx; i++) {
                float t = xs[i];
                float d = nearestDelta(t, left, cx, right);
                float ad = Math.abs(d);
                if (ad <= threshold && ad < bestAbs) { bestAbs = ad; bestDelta = d; bestTarget = t; }
            }
        }
        snappedX = !Float.isNaN(bestTarget);
        deltaX = snappedX ? bestDelta : 0f;
        guideX = snappedX ? bestTarget : Float.NaN;
        lockedX = snappedX ? bestTarget : Float.NaN;

        bestAbs = Float.MAX_VALUE;
        bestDelta = 0f;
        bestTarget = Float.NaN;
        if (!Float.isNaN(lockedY)) {
            float d = nearestDelta(lockedY, top, cy, bottom);
            if (Math.abs(d) <= threshold * HYSTERESIS) { bestAbs = Math.abs(d); bestDelta = d; bestTarget = lockedY; }
        }
        if (Float.isNaN(bestTarget)) {
            for (int i = 0; i < ny; i++) {
                float t = ys[i];
                float d = nearestDelta(t, top, cy, bottom);
                float ad = Math.abs(d);
                if (ad <= threshold && ad < bestAbs) { bestAbs = ad; bestDelta = d; bestTarget = t; }
            }
        }
        snappedY = !Float.isNaN(bestTarget);
        deltaY = snappedY ? bestDelta : 0f;
        guideY = snappedY ? bestTarget : Float.NaN;
        lockedY = snappedY ? bestTarget : Float.NaN;
    }

    /** Clear guides and locks when the drag ends (ACTION_UP / ACTION_CANCEL). */
    public void end() {
        guideX = Float.NaN;
        guideY = Float.NaN;
        deltaX = 0f;
        deltaY = 0f;
        snappedX = false;
        snappedY = false;
        lockedX = Float.NaN;
        lockedY = Float.NaN;
    }

    /** Signed delta from the closest of the three anchors to target. */
    private float nearestDelta(float target, float a, float b, float c) {
        float da = target - a;
        float db = target - b;
        float dc = target - c;
        float aa = Math.abs(da);
        float ab = Math.abs(db);
        float ac = Math.abs(dc);
        if (aa <= ab && aa <= ac) return da;
        if (ab <= ac) return db;
        return dc;
    }
}
