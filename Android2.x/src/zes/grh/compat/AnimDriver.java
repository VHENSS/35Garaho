package zes.grh.compat;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;

/**
 * Unified animation driver (Tier 1 Legacy4: wraps ValueAnimator; Tier 2/3 Legacy2/1: pure
 * Handler+SystemClock stepper). Keeps all callers (Motion, MotionDialog, Board, Drawer) 100%
 * identical across all 3 tiers.
 *
 * <p>This Legacy2 implementation never touches android.animation. Each frame is scheduled on
 * the main looper every ~16ms, the fraction is derived from SystemClock.uptimeMillis() and the
 * shared Interpolator is applied by us. Cancellation mirrors the old ValueAnimator-backed
 * behaviour: cancel() stops the driver without notifying the EndListener (callers that want
 * the end callback clear it first), while natural completion delivers onEnd(false).</p>
 */
public final class AnimDriver {
    public interface UpdateListener {
        void onUpdate(float value, float fraction);
    }

    public interface EndListener {
        void onEnd(boolean cancelled);
    }

    private static final long FRAME_MS = 16L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final float from;
    private final float to;
    private long durationMs = 300L;
    private Interpolator interpolator = new LinearInterpolator();
    private boolean infiniteRepeat = false;
    private UpdateListener updateListener;
    private EndListener endListener;

    private boolean running = false;
    private long startedAt = 0L;
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
        }
    };

    private AnimDriver(float from, float to) {
        this.from = from;
        this.to = to;
    }

    public static AnimDriver ofFloat(float from, float to) {
        return new AnimDriver(from, to);
    }

    public AnimDriver setDuration(long ms) {
        this.durationMs = ms < 1L ? 1L : ms;
        return this;
    }

    public AnimDriver setInterpolator(Interpolator i) {
        this.interpolator = i != null ? i : new LinearInterpolator();
        return this;
    }

    public AnimDriver setInfinite(boolean infinite) {
        this.infiniteRepeat = infinite;
        return this;
    }

    public AnimDriver setUpdateListener(UpdateListener l) {
        this.updateListener = l;
        return this;
    }

    public AnimDriver setEndListener(EndListener l) {
        this.endListener = l;
        return this;
    }

    public void start() {
        stopTicker();
        running = true;
        startedAt = SystemClock.uptimeMillis();
        MAIN.post(ticker);
    }

    private void tick() {
        if (!running) return;
        long elapsed = SystemClock.uptimeMillis() - startedAt;
        if (elapsed < 0L) elapsed = 0L;
        long dur = durationMs < 1L ? 1L : durationMs;
        float fraction;
        if (infiniteRepeat) {
            fraction = (elapsed % dur) / (float) dur;
        } else {
            fraction = elapsed >= dur ? 1f : elapsed / (float) dur;
        }
        float eased;
        try {
            eased = interpolator.getInterpolation(fraction);
        } catch (Throwable t) {
            eased = fraction;
        }
        float value = from + (to - from) * eased;

        UpdateListener ul = updateListener;
        if (ul != null) ul.onUpdate(value, fraction);
        if (!running) return;

        if (!infiniteRepeat && fraction >= 1f) {
            running = false;
            EndListener el = endListener;
            if (el != null) el.onEnd(false);
            return;
        }
        long next = FRAME_MS - ((SystemClock.uptimeMillis() - startedAt) % FRAME_MS);
        if (next < 1L) next = 1L;
        MAIN.postDelayed(ticker, next);
    }

    private void stopTicker() {
        running = false;
        MAIN.removeCallbacks(ticker);
    }

    public void cancel() {
        stopTicker();
    }

    public boolean isRunning() {
        return running;
    }
}
