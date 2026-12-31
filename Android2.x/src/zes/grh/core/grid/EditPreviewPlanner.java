package zes.grh.core.grid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reusable "what if" planner for drag and resize previews.
 *
 * plan() runs Layout.arrange on a throw-away Layout over a copied moved tile, so the live
 * Desktop layout, every Tile's col/row/w/h and persisted state stay untouched until the
 * gesture is actually committed. It is only called from touch handling (never onDraw).
 */
public final class EditPreviewPlanner {
    private int cols = -1;
    private int rows = -1;
    private boolean paged = false;
    private boolean infinite = false;
    private Layout layout = null;
    private final ArrayList<Tile> scratch = new ArrayList<Tile>();

    public boolean plan(Geometry geo, List<Tile> tiles, String movedId, int col, int row) {
        return plan(geo, tiles, movedId, col, row, 0, 0);
    }

    public boolean plan(Geometry geo, List<Tile> tiles, String movedId, int col, int row, int w, int h) {
        int nextCols = geo.layout.cols;
        int nextRows = geo.layout.rows;
        boolean nextPaged = geo.layout.paged;
        boolean nextInfinite = geo.layout.infinite;
        if (this.cols != nextCols || this.rows != nextRows
                || this.paged != nextPaged || this.infinite != nextInfinite) {
            this.cols = nextCols;
            this.rows = nextRows;
            this.paged = nextPaged;
            this.infinite = nextInfinite;
            this.layout = new Layout(nextCols, nextRows, nextPaged, nextInfinite);
        }
        Layout target = layout;
        if (target == null) return false;
        scratch.clear();
        Tile moved = null;
        for (int i = 0; i < tiles.size(); i++) {
            Tile tile = tiles.get(i);
            if (tile.id.equals(movedId)) {
                Tile copy = (w > 0 && h > 0 && (tile.w != w || tile.h != h))
                        ? tile.copyWithSize(w, h)
                        : tile;
                moved = copy;
                scratch.add(copy);
            } else {
                scratch.add(tile);
            }
        }
        if (moved == null) return false;
        target.arrange(scratch, moved, col, row);
        return true;
    }

    public List<Span> spans() {
        return layout != null ? layout.spans : Collections.<Span>emptyList();
    }

    public Span span(String id) {
        if (layout == null || id == null) return null;
        ArrayList<Span> list = layout.spans;
        for (int i = 0; i < list.size(); i++) {
            Span s = list.get(i);
            if (id.equals(s.tile.id)) return s;
        }
        return null;
    }

    public boolean box(String id, Geometry geo, boolean stretch, float appInset, EditBox out) {
        return box(id, geo, stretch, appInset, out, 0L, 0L);
    }

    /** Writes the rectangle the board would draw for id after committing this plan. */
    public boolean box(String id, Geometry geo, boolean stretch, float appInset, EditBox out,
                       long baseX, long baseY) {
        Span s = span(id);
        if (s == null) return false;
        out.setSpan(s, geo, stretch, appInset, baseX, baseY);
        return true;
    }
}
