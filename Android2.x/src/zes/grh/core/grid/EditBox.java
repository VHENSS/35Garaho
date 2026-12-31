package zes.grh.core.grid;

/**
 * Mutable float rectangle used by pure edit-motion layout maths.
 *
 * Board draws from android.graphics.RectF; this small value type keeps the "what if"
 * preview planner and its duration policy on a plain JVM without framework dependencies.
 */
public final class EditBox {
    public float left = 0f;
    public float top = 0f;
    public float right = 0f;
    public float bottom = 0f;

    public float width() {
        return right - left;
    }

    public float height() {
        return bottom - top;
    }

    public EditBox set(float left, float top, float right, float bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        return this;
    }

    public EditBox set(EditBox other) {
        return set(other.left, other.top, other.right, other.bottom);
    }

    public void inset(float dx, float dy) {
        left += dx;
        top += dy;
        right -= dx;
        bottom -= dy;
    }

    public EditBox setSpan(Span span, Geometry geo, boolean stretch, float appInset) {
        return setSpan(span, geo, stretch, appInset, 0L, 0L);
    }

    /**
     * Fills this box with the board rectangle for span, using exactly the formulas the
     * board has always used: optional square-lock inset for square spans, then the app
     * icon inset. Keeping this in one pure place guarantees drag/resize previews line up
     * with the rectangles rebuild() draws after a commit.
     */
    public EditBox setSpan(Span span, Geometry geo, boolean stretch, float appInset,
                           long baseX, long baseY) {
        float w = span.w * geo.dx - geo.gx;
        float h = span.h * geo.dy - geo.gy;
        float x = geo.layout.infinite ? EditMotion.localX(geo, span.x, baseX) : geo.x(span.x);
        float y = geo.layout.infinite ? EditMotion.localY(geo, span.y, baseY) : geo.startY + span.y * geo.dy;
        set(x, y, x + w, y + h);
        if (!stretch && span.w == span.h) {
            inset(Math.max(0f, w - h) / 2f, Math.max(0f, h - w) / 2f);
        }
        if (span.tile.isApp()) {
            float pad = Math.min(appInset, Math.min(width(), height()) * 0.36f);
            inset(pad, pad);
        }
        return this;
    }

    /** Linear blend of from and to at t, written into this box. */
    public EditBox blend(EditBox from, EditBox to, float t) {
        return set(
                from.left + (to.left - from.left) * t,
                from.top + (to.top - from.top) * t,
                from.right + (to.right - from.right) * t,
                from.bottom + (to.bottom - from.bottom) * t
        );
    }

    public boolean sameAs(EditBox other) {
        return sameAs(other, 0.01f);
    }

    public boolean sameAs(EditBox other, float eps) {
        return Math.abs(left - other.left) <= eps
                && Math.abs(top - other.top) <= eps
                && Math.abs(right - other.right) <= eps
                && Math.abs(bottom - other.bottom) <= eps;
    }
}
