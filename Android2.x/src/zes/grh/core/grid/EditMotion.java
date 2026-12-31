package zes.grh.core.grid;

import android.view.animation.Interpolator;
import zes.grh.compat.CubicBezier;

/** Shared world-to-viewport coordinate projection and Bezier helper for board edit motion. */
public final class EditMotion {
    private EditMotion() {}

    // Project in double precision *before* converting to Canvas coordinates. Clamp
    // distant, culled boxes so their local dimensions (used by size caches) stay valid.
    private static float localPosition(int index, float pitch, long origin) {
        double v = index * (double) pitch - origin;
        if (v < -1000000.0) v = -1000000.0;
        else if (v > 1000000.0) v = 1000000.0;
        return (float) v;
    }

    public static float localX(Geometry geo, int col, long origin) {
        return geo.startX + localPosition(col, geo.dx, origin);
    }

    public static float localY(Geometry geo, int row, long origin) {
        return geo.startY + localPosition(row, geo.dy, origin);
    }

    public static Interpolator bezier(float x1, float y1, float x2, float y2) {
        return CubicBezier.create(x1, y1, x2, y2);
    }
}
