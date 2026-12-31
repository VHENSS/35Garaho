package zes.grh.compat;

import android.content.Context;
import android.widget.Scroller;

/**
 * Unified scroller shim for Legacy1 (API&lt;=4): android.widget.Scroller (API 1) replaces
 * android.widget.OverScroller (API 9) while keeping the same public surface for callers.
 *
 * <p>OverScroller-only extras (overscroll distances in fling, springBack) degrade to the
 * Scroller equivalents: the overscroll arguments are ignored and springBack is emulated
 * with a bounded startScroll.</p>
 */
public final class ScrollDriver {
    private final Scroller scroller;

    public ScrollDriver(Context ctx) {
        this.scroller = new Scroller(ctx);
    }

    public boolean computeScrollOffset() { return scroller.computeScrollOffset(); }
    public int getCurrX() { return scroller.getCurrX(); }
    public int getCurrY() { return scroller.getCurrY(); }
    public int getFinalX() { return scroller.getFinalX(); }
    public int getFinalY() { return scroller.getFinalY(); }
    public boolean isFinished() { return scroller.isFinished(); }
    public void forceFinished(boolean finished) { scroller.forceFinished(finished); }
    public void abortAnimation() { scroller.abortAnimation(); }

    public void startScroll(int startX, int startY, int dx, int dy, int duration) {
        scroller.startScroll(startX, startY, dx, dy, duration);
    }

    /**
     * Scroller.fling(int,int,int,int,int,int,int,int) is API 1; the OverScroller-only
     * overX/overY travel distances have no API&lt;=4 counterpart and are ignored.
     */
    public void fling(int startX, int startY, int vx, int vy, int minX, int maxX, int minY, int maxY, int overX, int overY) {
        scroller.fling(startX, startY, vx, vy, minX, maxX, minY, maxY);
    }

    /**
     * Scroller has no springBack on API&lt;=4. Emulate it: if the given position lies outside
     * the bounds, scroll it back to the nearest in-range coordinate.
     */
    public boolean springBack(int startX, int startY, int minX, int maxX, int minY, int maxY) {
        int endX = startX < minX ? minX : (startX > maxX ? maxX : startX);
        int endY = startY < minY ? minY : (startY > maxY ? maxY : startY);
        if (endX == startX && endY == startY) return false;
        scroller.startScroll(startX, startY, endX - startX, endY - startY, 250);
        return true;
    }
}
