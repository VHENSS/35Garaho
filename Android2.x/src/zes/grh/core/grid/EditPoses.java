package zes.grh.core.grid;

import android.graphics.RectF;
import android.view.animation.Interpolator;
import java.util.HashMap;
import zes.grh.compat.Compat;

/**
 * Preallocated per-tile from/to rectangles for one edit animation. Coordinates are board
 * content coordinates; Board applies its scroll offset while drawing. Sampling performs no
 * allocations, so it is safe to call from onDraw().
 */
public final class EditPoses {
    private static final class Pose {
        final RectF from = new RectF();
        final RectF to = new RectF();
    }

    private final HashMap<String, Pose> poses = new HashMap<String, Pose>();
    private long start = 0L;
    private int duration = 1;
    private Interpolator curve = null;
    private boolean active = false;

    public boolean isActive() {
        return active;
    }

    /** Starts (or restarts) the timing; previously written from/to poses are kept. */
    public void start(long now, int durationMs, Interpolator interpolator) {
        start = now;
        duration = durationMs < 1 ? 1 : durationMs;
        curve = interpolator;
        active = true;
    }

    public void clear() {
        poses.clear();
        active = false;
        curve = null;
    }

    private Pose obtain(String id) {
        Pose p = poses.get(id);
        if (p == null) {
            p = new Pose();
            poses.put(id, p);
        }
        return p;
    }

    public void put(String id, RectF from, RectF to) {
        Pose p = obtain(id);
        p.from.set(from);
        p.to.set(to);
    }

    public void put(String id, RectF from, EditBox to) {
        Pose p = obtain(id);
        p.from.set(from);
        p.to.set(to.left, to.top, to.right, to.bottom);
    }

    public void put(String id,
                    float fl, float ft, float fr, float fb,
                    float tl, float tt, float tr, float tb) {
        Pose p = obtain(id);
        p.from.set(fl, ft, fr, fb);
        p.to.set(tl, tt, tr, tb);
    }

    /** Eased progress for now; returns 1 when idle or finished. Overshoot curves are kept. */
    public float fraction(long now) {
        if (!active) return 1f;
        float linear = Compat.clamp((float) (now - start) / duration, 0f, 1f);
        if (linear >= 1f) return 1f;
        return curve != null ? curve.getInterpolation(linear) : linear;
    }

    public boolean done(long now) {
        return !active || now - start >= duration;
    }

    /** Writes the displayed content rectangle for id into out. Allocation-free. */
    public boolean sample(String id, float fraction, RectF out) {
        Pose p = poses.get(id);
        if (p == null) return false;
        RectF f = p.from;
        RectF to = p.to;
        out.set(
                f.left + (to.left - f.left) * fraction,
                f.top + (to.top - f.top) * fraction,
                f.right + (to.right - f.right) * fraction,
                f.bottom + (to.bottom - f.bottom) * fraction
        );
        return true;
    }
}
