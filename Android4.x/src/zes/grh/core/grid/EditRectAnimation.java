package zes.grh.core.grid;

import android.graphics.RectF;
import android.view.animation.Interpolator;
import zes.grh.compat.Compat;

/**
 * Eased rectangle follower used by the drag target highlight / landing preview so the
 * accent target rectangle glides to the new grid slot instead of teleporting. Sampling is
 * allocation-free.
 */
public final class EditRectAnimation {
    public final RectF value = new RectF();
    private final RectF from = new RectF();
    private final RectF to = new RectF();
    private long start = 0L;
    private int duration = 1;
    private Interpolator curve = null;
    private boolean active = false;

    public boolean isActive() {
        return active;
    }

    public void snap(RectF r) {
        value.set(r);
        from.set(r);
        to.set(r);
        active = false;
    }

    public void moveTo(long now, int durationMs, Interpolator interpolator, RectF target) {
        from.set(value);
        to.set(target);
        start = now;
        duration = durationMs < 1 ? 1 : durationMs;
        curve = interpolator;
        active = true;
    }

    public void cancel() {
        active = false;
    }

    /**
     * Moves the current value and both animation endpoints by the same delta. Used while
     * edge auto-scroll shifts the content under a target highlight.
     */
    public void shift(float dx, float dy) {
        value.offset(dx, dy);
        from.offset(dx, dy);
        to.offset(dx, dy);
    }

    /** Advances value; returns whether the animation is still running. */
    public boolean update(long now) {
        if (!active) return false;
        float linear = Compat.clamp((float) (now - start) / duration, 0f, 1f);
        if (linear >= 1f) {
            value.set(to);
            active = false;
            return false;
        }
        float t = curve != null ? curve.getInterpolation(linear) : linear;
        value.set(
                from.left + (to.left - from.left) * t,
                from.top + (to.top - from.top) * t,
                from.right + (to.right - from.right) * t,
                from.bottom + (to.bottom - from.bottom) * t
        );
        return true;
    }
}
