package zes.grh.core.grid;

import java.util.List;
import zes.grh.core.keypad.GarahoKey;

/**
 * Pure-Java API 4+ Whole-Tile Smart D-Pad Focus Navigator.
 * Skips blank cells, uses projection-overlap scoring + axis memory, supports KYF42 top Status Bar
 * focus, whole-row scroll, and 3x4 / 3x3 / >12-cell numeric tile resolution.
 */
public final class FocusNavigator {
    public static final int TARGET_NONE = 0;
    public static final int TARGET_STATUS_BAR = 1;
    public static final int TARGET_TILE = 2;

    public int targetType = TARGET_NONE;
    public String focusedTileId = null;
    private float anchorX = 0f;
    private float anchorY = 0f;

    public void clear() {
        targetType = TARGET_NONE;
        focusedTileId = null;
    }

    public void focusTile(Span sp, boolean resetAnchors) {
        targetType = TARGET_TILE;
        focusedTileId = sp.tile.id;
        if (resetAnchors) {
            anchorX = sp.x + sp.w * 0.5f;
            anchorY = sp.y + sp.h * 0.5f;
        }
    }

    public void focusStatusBar() {
        targetType = TARGET_STATUS_BAR;
        focusedTileId = null;
    }

    public boolean move(GarahoKey dir, List<Span> spans, int viewportTopRow, int viewportRows, boolean wrapEdges) {
        if (spans == null || spans.isEmpty()) return false;
        if (targetType == TARGET_NONE) {
            Span pick = (dir == GarahoKey.DPAD_UP) ? bottomMostVisible(spans, viewportTopRow, viewportRows)
                : topMostVisible(spans, viewportTopRow, viewportRows);
            if (pick != null) { focusTile(pick, true); return true; }
            return false;
        }
        if (targetType == TARGET_STATUS_BAR) {
            if (dir == GarahoKey.DPAD_DOWN) {
                Span top = topMostVisible(spans, viewportTopRow, viewportRows);
                if (top != null) { focusTile(top, true); return true; }
            }
            return false;
        }
        Span cur = null;
        for (int i = 0; i < spans.size(); i++) {
            if (spans.get(i).tile.id.equals(focusedTileId)) { cur = spans.get(i); break; }
        }
        if (cur == null) {
            Span top = topMostVisible(spans, viewportTopRow, viewportRows);
            if (top != null) focusTile(top, true);
            return top != null;
        }

        if (dir == GarahoKey.DPAD_UP || dir == GarahoKey.DPAD_DOWN) {
            boolean up = (dir == GarahoKey.DPAD_UP);
            Span best = findVertical(cur, spans, up);
            if (best != null) {
                targetType = TARGET_TILE;
                focusedTileId = best.tile.id;
                anchorY = best.y + best.h * 0.5f;
                return true;
            }
            if (up) {
                focusStatusBar();
                return true;
            }
            return false;
        }
        if (dir == GarahoKey.DPAD_LEFT || dir == GarahoKey.DPAD_RIGHT) {
            boolean left = (dir == GarahoKey.DPAD_LEFT);
            Span best = findHorizontal(cur, spans, left);
            if (best != null) {
                targetType = TARGET_TILE;
                focusedTileId = best.tile.id;
                anchorX = best.x + best.w * 0.5f;
                return true;
            }
            if (wrapEdges) {
                Span nextRow = findVertical(cur, spans, left);
                if (nextRow != null) { focusTile(nextRow, true); return true; }
            }
            return false;
        }
        return false;
    }

    private Span findVertical(Span cur, List<Span> spans, boolean up) {
        Span best = null;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s == cur) continue;
            int gap = up ? (cur.y - (s.y + s.h)) : (s.y - (cur.y + cur.h));
            if (gap < 0) continue;
            float overlap = Math.min(cur.x + cur.w, s.x + s.w) - Math.max(cur.x, s.x);
            float distX = Math.abs((s.x + s.w * 0.5f) - anchorX);
            float score = gap * 100f + (overlap > 0f ? 0f : 35f) + distX * 10f;
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    private Span findHorizontal(Span cur, List<Span> spans, boolean left) {
        Span best = null;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s == cur) continue;
            int gap = left ? (cur.x - (s.x + s.w)) : (s.x - (cur.x + cur.w));
            if (gap < 0) continue;
            float overlap = Math.min(cur.y + cur.h, s.y + s.h) - Math.max(cur.y, s.y);
            if (overlap <= 0f) continue;
            float distY = Math.abs((s.y + s.h * 0.5f) - anchorY);
            float score = gap * 100f + distY * 12f;
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }

    private static Span topMostVisible(List<Span> spans, int topRow, int rows) {
        Span best = null;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s.y + s.h <= topRow) continue;
            if (best == null || s.y < best.y || (s.y == best.y && s.x < best.x)) best = s;
        }
        return best != null ? best : spans.get(0);
    }

    private static Span bottomMostVisible(List<Span> spans, int topRow, int rows) {
        int endRow = topRow + rows;
        Span best = null;
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (s.y >= endRow) continue;
            if (best == null || s.y + s.h > best.y + best.h || (s.y + s.h == best.y + best.h && s.x < best.x)) best = s;
        }
        return best != null ? best : spans.get(spans.size() - 1);
    }

    public static int computeScrollRowFor(Span sp, int currentTopRow, int viewportRows, int maxTopRow) {
        if (sp.y < currentTopRow) return Math.max(0, sp.y);
        if (sp.y + sp.h > currentTopRow + viewportRows) {
            int desired = sp.h >= viewportRows ? sp.y : (sp.y + sp.h - viewportRows);
            return Math.max(0, Math.min(maxTopRow, desired));
        }
        return currentTopRow;
    }

    public static Span resolveNumericTile(GarahoKey key, List<Span> spans, int cols, int rows, int viewportTopRow, int largeMode) {
        int idx = key.grid3x4Index();
        if (idx < 0 || largeMode == 2) return null;
        if (cols == 3 && rows == 3 && idx >= 9) return null;
        int total = cols * rows;
        if (idx >= total && total <= 12) return null;
        int targetCol = idx % Math.min(cols, 3);
        int targetRow = viewportTopRow + (idx / Math.min(cols, 3));
        for (int i = 0; i < spans.size(); i++) {
            Span s = spans.get(i);
            if (targetCol >= s.x && targetCol < s.x + s.w && targetRow >= s.y && targetRow < s.y + s.h) return s;
        }
        return null;
    }

    public static String badgeForCell(int col, int localRow, int cols, int rows) {
        if (col < 0 || localRow < 0 || col >= cols || localRow >= rows) return null;
        if (cols == 3 && rows == 3) {
            int i = localRow * 3 + col;
            return i < 9 ? String.valueOf(i + 1) : null;
        }
        int stepCols = Math.min(cols, 3);
        if (col >= stepCols || localRow >= 4) return null;
        int i = localRow * stepCols + col;
        if (i < 9) return String.valueOf(i + 1);
        if (i == 9) return "*";
        if (i == 10) return "0";
        if (i == 11) return "#";
        return null;
    }
}
