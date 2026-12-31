package zes.grh.compat;

import android.view.animation.Interpolator;

/**
 * Pure-Java exact cubic Bezier curve interpolator (API 1 native, zero AndroidX).
 * Supports overshoot control points (y1, y2 up to 1.3f) matching PathInterpolatorCompat.
 */
public final class CubicBezier implements Interpolator {
    private final float x1, y1, x2, y2;

    public CubicBezier(float x1, float y1, float x2, float y2) {
        this.x1 = Compat.clamp(x1, 0f, 1f);
        this.y1 = y1;
        this.x2 = Compat.clamp(x2, 0f, 1f);
        this.y2 = y2;
    }

    public static Interpolator create(float x1, float y1, float x2, float y2) {
        return new CubicBezier(x1, y1, x2, y2);
    }

    @Override
    public float getInterpolation(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        // Binary search for parameter s where BezierX(s) == t (strictly monotonic for x1, x2 in [0,1]).
        float lo = 0f, hi = 1f;
        for (int i = 0; i < 14; i++) {
            float mid = 0.5f * (lo + hi);
            float x = sampleX(mid);
            if (x < t) lo = mid; else hi = mid;
        }
        return sampleY(0.5f * (lo + hi));
    }

    private float sampleX(float s) {
        float inv = 1f - s;
        return 3f * inv * inv * s * x1 + 3f * inv * s * s * x2 + s * s * s;
    }

    private float sampleY(float s) {
        float inv = 1f - s;
        return 3f * inv * inv * s * y1 + 3f * inv * s * s * y2 + s * s * s;
    }
}
