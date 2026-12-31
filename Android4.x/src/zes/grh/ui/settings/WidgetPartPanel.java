package zes.grh.ui.settings;

import java.util.List;
import zes.grh.core.grid.Tile;
import zes.grh.ui.launcher.Home;

/**
 * Legacy entry point kept for compatibility. Per-element editing now lives in the
 * unified Clock-style {@link WidgetLayoutEditor}, reachable from a widget's single Edit action.
 */
public final class WidgetPartPanel {
    private WidgetPartPanel() {}

    public static void showWidgetParts(Home h, String widget) {
        List<Tile> tiles = h.model.tiles;
        Tile found = null;
        for (int i = 0; i < tiles.size(); i++) {
            Tile t = tiles.get(i);
            if (widget.equals(t.id)) {
                found = t;
                break;
            }
        }
        if (found == null) return;
        WidgetLayoutEditor.show(h, found);
    }
}
