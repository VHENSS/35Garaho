package zes.grh.ui.launcher;

import zes.grh.core.AutoCompact;
import android.content.SharedPreferences;
import org.json.JSONArray;
import zes.grh.compat.Compat;
import zes.grh.core.grid.Layout;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Desktop {
    public final SharedPreferences p;
    public Map<String, App> installed = Collections.emptyMap();
    public Set<String> removed = new HashSet<String>();
    public Set<String> hidden = new HashSet<String>();
    public List<Tile> tiles = new ArrayList<Tile>();
    public Layout layout = new Layout(3, 4, false);
    private String lastUndoTilesJson = null;

    public Desktop(SharedPreferences p) {
        this.p = p;
        zes.grh.core.grid.GarahoGrid.ensureDefaults(p);
    }

    public boolean all() {
        return p.getBoolean("all", false);
    }

    public String key() {
        return all() ? "tilesAll" : "tiles";
    }

    private boolean infinite() {
        return false;
    }

    private Layout newLayout() {
        int c = Math.max(1, Math.min(8, number("cols", 3)));
        int r = Math.max(1, Math.min(8, number("rows", 4)));
        return new Layout(c, r, false, false);
    }

    public void recordUndoSnapshot() {
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < tiles.size(); i++) arr.put(tiles.get(i).json());
            lastUndoTilesJson = arr.toString();
        } catch (Throwable ignored) {}
    }

    public boolean undoLastLayoutChange() {
        if (lastUndoTilesJson == null) return false;
        try {
            List<Tile> restored = Tile.parse(new JSONArray(lastUndoTilesJson));
            tiles = new ArrayList<Tile>(restored);
            lastUndoTilesJson = null;
            reflow();
            save();
            return true;
        } catch (Throwable e) { return false; }
    }

    public void applyHomePreset(int preset) {
        recordUndoSnapshot();
        List<String> ids = new ArrayList<String>(installed.keySet());
        tiles = zes.grh.core.grid.GarahoGrid.buildDefaultLayoutByIds(ids, preset);
        reflow();
        save();
    }

    public void adaptSizesForColumns(int cols) {
        recordUndoSnapshot();
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            if (t.w > cols) {
                Tile.Size ns = zes.grh.core.grid.GarahoGrid.mapSizeForColumns(t, cols);
                t.w = ns.w; t.h = ns.h;
            }
            if (t.col >= 0 && t.col + t.w > cols) t.col = Math.max(0, cols - t.w);
        }
        reflow();
        save();
    }

    public int number(String key, int def) {
        return p.getInt(key, def);
    }

    public void load(List<App> apps) {
        LinkedHashMap<String, App> byId = new LinkedHashMap<String, App>(apps.size() * 2);
        for (int i = 0; i < apps.size(); i++) {
            App a = apps.get(i);
            byId.put(a.id, a);
        }
        installed = byId;

        removed = new HashSet<String>(Compat.getStringSet(p, "removedAll"));
        hidden = new HashSet<String>(Compat.getStringSet(p, "hidden"));

        List<Tile> saved = null;
        String raw = p.getString(key(), null);
        if (raw != null) {
            try {
                saved = Tile.parse(new JSONArray(raw));
            } catch (Throwable ignored) {
                saved = null;
            }
        }
        // A fresh drawer-mode desktop is deliberately quiet: a balanced widget board
        // only, with no third-party app tiles added behind the user's back.
        if (saved != null) {
            tiles = new ArrayList<Tile>(saved);
        } else {
            List<String> ids = new ArrayList<String>(apps.size());
            for (int i = 0; i < apps.size(); i++) ids.add(apps.get(i).id);
            tiles = zes.grh.core.grid.GarahoGrid.buildDefaultLayoutByIds(ids, zes.grh.core.grid.GarahoGrid.PRESET_CLOCK_FIRST);
        }
        if (all()) {
            HashSet<String> current = new HashSet<String>(tiles.size() * 2);
            for (int i = 0; i < tiles.size(); i++) {
                current.add(tiles.get(i).id);
            }
            for (int i = 0; i < apps.size(); i++) {
                App a = apps.get(i);
                if (!current.contains(a.id) && !removed.contains(a.id)) {
                    tiles.add(new Tile(a.id));
                }
            }
        }
        reflow();
    }

    public List<Tile> visible() {
        boolean hideSettings = p.getBoolean("hideSettings", false);
        ArrayList<Tile> out = new ArrayList<Tile>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            boolean show;
            if (t.id.startsWith("widget/")) {
                show = true; // hosted app widgets: always visible
            } else if ("settings".equals(t.id)) {
                show = !hideSettings;
            } else {
                show = !t.isApp() || (installed.containsKey(t.id) && !hidden.contains(t.id));
            }
            if (show) out.add(t);
        }
        return out;
    }

    public void reflow() {
        layout = newLayout();
        if (layout.infinite && p.getBoolean("board.customHome", false)) {
            layout.arrange(visible(), null, 0, 0, number("board.homeX", 0), number("board.homeY", 0));
        } else {
            layout.arrange(visible());
        }
        // Save new entries without destroying locations in a different grid.
        if (layout.infinite) {
            layout.commit();
        } else {
            for (int i = 0; i < layout.spans.size(); i++) {
                Span s = layout.spans.get(i);
                if (s.tile.col < 0) {
                    s.tile.col = s.x;
                    s.tile.row = s.y;
                }
            }
        }
        save();
    }

    /** Resize a tile from a settings page without moving it to its other layout's coordinates. */
    public void replaceAtCurrentPosition(Tile tile) {
        Span span = null;
        for (int i = 0; i < layout.spans.size(); i++) {
            Span s = layout.spans.get(i);
            if (s.tile.id.equals(tile.id)) {
                span = s;
                break;
            }
        }
        if (span == null) reflow();
        else place(tile, span.x, span.y);
    }

    public void place(Tile tile, int x, int y) {
        layout.arrange(visible(), tile, x, y);
        layout.commit();
        save();
    }

    /**
     * Remove one tile. Auto-compact is hidden and disabled for now (AutoCompact);
     * positions (and the hole) are always preserved by reflow(). The old preference and
     * compact() remain intact so the behaviour can be restored after a fix.
     */
    public void removeTile(Tile tile) {
        int index = -1;
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).id.equals(tile.id)) {
                index = i;
                break;
            }
        }
        if (index < 0) return;
        tiles.remove(index);
        compactIfEnabled();
    }

    /** Compact after another kind of removal (hiding an app) too, when auto-fill is on. */
    public void compactIfEnabled() {
        // Hidden + disabled (AutoCompact.RUNTIME_ENABLED = false): reflow only. An imported
        // backup carrying board.autoCompact=true still cannot trigger the twitchy pack.
        if (AutoCompact.isEnabled(p) && !infinite()) compact();
        else reflow();
    }

    private static final class IndexedTile {
        final int index;
        final Tile tile;

        IndexedTile(int index, Tile tile) {
            this.index = index;
            this.tile = tile;
        }
    }

    /**
     * Explicit auto-compact: snapshot the visible reading order (top-to-bottom, then
     * left-to-right), reset those positions, and let Layout.compact pack them again.
     * Hidden tiles are not part of the occupied layout and keep their old positions.
     */
    public void compact() {
        final HashMap<String, Span> positions = new HashMap<String, Span>(layout.spans.size() * 2);
        for (int i = 0; i < layout.spans.size(); i++) {
            Span s = layout.spans.get(i);
            positions.put(s.tile.id, s);
        }
        List<Tile> vis = visible();
        ArrayList<IndexedTile> indexed = new ArrayList<IndexedTile>(vis.size());
        for (int i = 0; i < vis.size(); i++) {
            indexed.add(new IndexedTile(i, vis.get(i)));
        }
        Collections.sort(indexed, new Comparator<IndexedTile>() {
            @Override
            public int compare(IndexedTile a, IndexedTile b) {
                Span sa = positions.get(a.tile.id);
                Span sb = positions.get(b.tile.id);
                int ya = sa != null ? sa.y : a.tile.row;
                int yb = sb != null ? sb.y : b.tile.row;
                if (ya != yb) return ya < yb ? -1 : 1;
                int xa = sa != null ? sa.x : a.tile.col;
                int xb = sb != null ? sb.x : b.tile.col;
                if (xa != xb) return xa < xb ? -1 : 1;
                return a.index < b.index ? -1 : (a.index > b.index ? 1 : 0);
            }
        });
        ArrayList<Tile> ordered = new ArrayList<Tile>(indexed.size());
        for (int i = 0; i < indexed.size(); i++) {
            ordered.add(indexed.get(i).tile);
        }
        Layout next = newLayout();
        if (!next.infinite) {
            for (int i = 0; i < ordered.size(); i++) {
                Tile t = ordered.get(i);
                t.col = -1;
                t.row = -1;
            }
        }
        if (!ordered.isEmpty()) {
            next.compact(ordered);
            next.commit();
        }
        layout = next;
        reflow();
    }

    public void save() {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < tiles.size(); i++) {
            arr.put(tiles.get(i).json());
        }
        SharedPreferences.Editor editor = p.edit().putString(key(), arr.toString());
        Compat.putStringSet(editor, "hidden", hidden);
        Compat.putStringSet(editor, "removedAll", removed);
        Compat.applyPrefs(editor);
    }
}
