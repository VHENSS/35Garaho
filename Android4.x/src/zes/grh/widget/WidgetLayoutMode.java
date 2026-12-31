package zes.grh.widget;

/**
 * Internal arrangement of a weather or alarm tile.
 *
 * {@link #GRID} is the default and keeps the shared {@link WidgetGrid} optical alignment:
 * a left icon box and one X baseline for the primary text. {@link #STACK} centres the
 * icon, primary text and helper rows inside the tile. {@link #MINIMAL} shows only the
 * icon and the primary value.
 *
 * The persisted {@link #key} values are stable strings so a fine-grained backup can
 * carry them; an absent or unknown value always falls back to {@link #GRID}.
 */
public enum WidgetLayoutMode {
    GRID("grid"),
    STACK("stack"),
    MINIMAL("minimal");

    public final String key;

    WidgetLayoutMode(String key) {
        this.key = key;
    }

    public static WidgetLayoutMode parse(String raw) {
        if (raw != null) {
            WidgetLayoutMode[] all = values();
            for (int i = 0; i < all.length; i++) {
                if (all[i].key.equals(raw)) return all[i];
            }
        }
        return GRID;
    }
}
