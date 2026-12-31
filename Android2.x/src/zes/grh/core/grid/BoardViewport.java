package zes.grh.core.grid;

import java.util.ArrayList;
import zes.grh.compat.Compat;

/**
 * Logical space is sparse. Only the viewport, never the whole surface, is rasterised.
 * The world coordinates are Long pixels; the painter and edit poses share a nearby
 * floating origin so a one-pixel drag still works a million cells away from home.
 */
public final class BoardViewport {
    private long x = 0L;
    private long y = 0L;
    private long baseX = 0L;
    private long baseY = 0L;
    private long minX = 0L;
    private long minY = 0L;
    private long maxX = 0L;
    private long maxY = 0L;
    private long homeX = 0L;
    private long homeY = 0L;
    private int minCol = 0;
    private int minRow = 0;
    private boolean infinite = false;
    private float cellX = 1f;
    private float cellY = 1f;

    public long x() { return x; }
    public long y() { return y; }
    public long baseX() { return baseX; }
    public long baseY() { return baseY; }
    public float shiftX() { return (float) (baseX - x); }
    public float shiftY() { return (float) (baseY - y); }
    public long minX() { return minX; }
    public long minY() { return minY; }
    public long maxX() { return maxX; }
    public long maxY() { return maxY; }
    public long homeX() { return homeX; }
    public long homeY() { return homeY; }

    public void configure(Geometry geo, boolean custom, int homeCol, int homeRow, boolean reset) {
        infinite = geo.layout.infinite;
        cellX = geo.dx;
        cellY = geo.dy;
        int limit = Layout.MAX_SPACE_CELL;
        // Clearing the custom home must not strand existing tiles above or left of zero.
        if (!infinite) {
            minCol = 0;
            minRow = 0;
        } else if (custom) {
            minCol = -limit;
            minRow = -limit;
        } else {
            int loCol = 0;
            int loRow = 0;
            ArrayList<Span> spans = geo.layout.spans;
            for (int i = 0; i < spans.size(); i++) {
                Span s = spans.get(i);
                if (s.x < loCol) loCol = s.x;
                if (s.y < loRow) loRow = s.y;
            }
            minCol = loCol;
            minRow = loRow;
        }
        minX = pixel(minCol, cellX);
        minY = pixel(minRow, cellY);
        maxX = infinite ? pixel(limit, cellX) : (long) geo.limit;
        maxY = infinite ? pixel(limit, cellY) : 0L;
        homeX = (infinite && custom) ? pixel(Compat.clamp(homeCol, -limit, limit), cellX) : 0L;
        homeY = (infinite && custom) ? pixel(Compat.clamp(homeRow, -limit, limit), cellY) : 0L;
        if (reset) move(homeX, homeY);
        else move(x, y);
        if (reset || !infinite) rebase();
    }

    /**
     * Select the nearest page relative to home, or at least the adjacent page on a
     * deliberate fling. Round once, after multiplication, to avoid accumulated drift.
     */
    public long page(long value, long start, long home, double pitch, float velocity, float threshold) {
        if (pitch <= 0.0) return home;
        long current = Math.round((value - home) / pitch);
        long from = Math.round((start - home) / pitch);
        long index;
        if (velocity > threshold) index = Math.min(current, from - 1L);
        else if (velocity < -threshold) index = Math.max(current, from + 1L);
        else index = current;
        return home + Math.round(index * pitch);
    }

    public void move(long nextX, long nextY) {
        move(nextX, nextY, 0L);
    }

    public void move(long nextX, long nextY, long extraX) {
        x = Compat.clamp(nextX, minX, maxX + extraX);
        y = Compat.clamp(nextY, minY, maxY);
    }

    public boolean needsRebase() {
        return infinite && (Math.abs(x - baseX) > 16384L || Math.abs(y - baseY) > 16384L);
    }

    public void rebase() {
        baseX = infinite ? x : 0L;
        baseY = infinite ? y : 0L;
    }

    public int column() {
        return column(0f, 1);
    }

    public int column(float screen) {
        return column(screen, 1);
    }

    public int column(float screen, int span) {
        return cell(x, screen, cellX, minCol, span);
    }

    public int row() {
        return row(0f, 1);
    }

    public int row(float screen) {
        return row(screen, 1);
    }

    public int row(float screen, int span) {
        return cell(y, screen, cellY, minRow, span);
    }

    private int cell(long offset, float screen, float pitch, int low, int span) {
        long rounded = Math.round(((double) offset + screen) / pitch);
        return (int) Compat.clamp(rounded, (long) low, (long) (Layout.MAX_SPACE_CELL + 1 - span));
    }

    public long pixel(int index, float pitch) {
        return Math.round(index * (double) pitch);
    }
}
