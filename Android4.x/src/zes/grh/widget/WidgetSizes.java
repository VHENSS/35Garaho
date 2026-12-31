package zes.grh.widget;

import android.content.SharedPreferences;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import zes.grh.core.grid.Layout;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;

/**
 * Reads the span a widget currently occupies from the desktop preferences.
 *
 * The weather renderer only receives pixel dimensions and an {@code expanded} flag,
 * so its layout preset needs the actual span (2x2 vs 4x2 vs 4x4). Using the
 * same {@link Layout} as the home grid keeps the preset correct after resizing,
 * resetting or restoring a backup. Never call this from {@code onDraw}.
 */
public final class WidgetSizes {
    private WidgetSizes() {}

    public static WidgetSize current(SharedPreferences prefs, String id) {
        String key = prefs.getBoolean("all", false) ? "tilesAll" : "tiles";
        String raw = prefs.getString(key, null);
        List<Tile> tiles = null;
        if (raw != null) {
            try {
                tiles = Tile.parse(new JSONArray(raw));
            } catch (Throwable ignored) {}
        }
        Tile tile = null;
        if (tiles != null) {
            for (int i = 0; i < tiles.size(); i++) {
                Tile t = tiles.get(i);
                if (id.equals(t.id)) {
                    tile = t;
                    break;
                }
            }
        }
        if (tile == null) return defaultSize(id);
        Layout layout = new Layout(
            prefs.getInt("cols", 12),
            prefs.getInt("rows", 8),
            prefs.getBoolean("paged", false),
            prefs.getBoolean("board.infinite", false)
        );
        layout.arrange(Collections.singletonList(tile));
        Span span = layout.spans.isEmpty() ? null : layout.spans.get(0);
        return WidgetSize.of(span != null ? span.w : tile.w, span != null ? span.h : tile.h);
    }

    private static WidgetSize defaultSize(String id) {
        if ("weather".equals(id) || "alarm".equals(id) || "clock".equals(id) || "calendar".equals(id)) {
            return WidgetSize.X4X2;
        }
        return WidgetSize.X2X2;
    }
}
