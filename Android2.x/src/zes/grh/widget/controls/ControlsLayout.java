package zes.grh.widget.controls;

import zes.grh.compat.Compat;
import java.util.Locale;

/**
 * Android-free layout and hit testing for the brightness & volume tile.
 *
 * Coordinates are fractions of the tile width/height unless a function takes pixel sizes.
 * Draw code in Controls and hit() share these values so the click zones follow the visible
 * buttons. The five functions always keep their canonical order:
 * brightness down, brightness up, volume down, volume up, mute.
 */
public final class ControlsLayout {

    /** SharedPreferences keys for the 4x2 brightness & volume ("controls") widget. */
    public static final String CONTROLS_BUTTONS_KEY = "controls.buttons";
    public static final String CONTROLS_LAYOUT_KEY = "controls.controlsLayout";

    /** Even single row across the full width — the original layout and the default. */
    public static final int ROW = 0;
    /** Two rows (top row has the extra button when the count is odd). */
    public static final int GRID = 1;
    /** Single row clustered in the middle with the same button size as ROW. */
    public static final int COMPACT = 2;

    public static final int COUNT = 5;
    public static final int ALL = (1 << COUNT) - 1;

    /** Stable ids used in the CSV preference, in canonical button order. */
    public static final String[] IDS = new String[]{
        "bright_down", "bright_up", "vol_down", "vol_up", "mute"
    };
    public static final String DEFAULT_BUTTONS = "bright_down,bright_up,vol_down,vol_up,mute";

    private static final float COMPACT_STEP = 0.18f;
    private static final float COMPACT_MAX = 0.70f;

    private ControlsLayout() {}

    public static int layoutOf(int value) {
        if (value == GRID) return GRID;
        if (value == COMPACT) return COMPACT;
        return ROW;
    }

    /**
     * Parses the CSV button list into a bitmask. Unknown ids and duplicates are ignored;
     * an empty or entirely invalid list falls back to all five buttons so at least one
     * button always remains visible.
     */
    public static int mask(String csv) {
        if (csv == null) return ALL;
        int bits = 0;
        String[] parts = csv.split(",");
        for (int p = 0; p < parts.length; p++) {
            String token = parts[p].trim().toLowerCase(Compat.ROOT);
            for (int i = 0; i < IDS.length; i++) {
                if (IDS[i].equals(token)) {
                    bits |= (1 << i);
                    break;
                }
            }
        }
        return bits == 0 ? ALL : bits;
    }

    /** Canonical CSV for a mask (canonical button order, never empty unless the mask is 0). */
    public static String encode(int mask) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < IDS.length; i++) {
            if ((mask & (1 << i)) != 0) {
                if (sb.length() > 0) sb.append(',');
                sb.append(IDS[i]);
            }
        }
        return sb.toString();
    }

    /** Function ids selected by a mask, in canonical order. */
    public static int[] ordered(int mask) {
        int[] out = new int[Integer.bitCount(mask & ALL)];
        int at = 0;
        for (int i = 0; i < COUNT; i++) {
            if ((mask & (1 << i)) != 0) out[at++] = i;
        }
        return out;
    }

    /** Number of buttons in the top row of GRID. */
    private static int top(int n) {
        return (n + 1) / 2;
    }

    /** Width of the centered cluster for COMPACT, as a fraction of the tile width. */
    public static float compactSpan(int n) {
        return Math.min(COMPACT_MAX, COMPACT_STEP * n);
    }

    /** Normalized centre X of the button at position among n visible buttons. */
    public static float x(int position, int n, int layout, float w) {
        int mode = layoutOf(layout);
        if (mode == GRID) {
            if (n <= 1) return w * 0.5f;
            int t = top(n);
            if (position < t) return w * (position + 0.5f) / t;
            return w * (position - t + 0.5f) / (n - t);
        }
        if (mode == COMPACT) {
            return w * (0.5f + (position - (n - 1) * 0.5f) * compactSpan(n) / n);
        }
        return w * (position + 0.5f) / n;
    }

    /** Normalized centre Y of the button at position among n visible buttons. */
    public static float y(int position, int n, int layout, float h) {
        if (layoutOf(layout) == GRID) {
            if (n <= 1) return h * 0.5f;
            return position < top(n) ? (h * 0.25f) : (h * 0.75f);
        }
        return h * 0.5f;
    }

    /** Side of a button's square glyph box. ROW/COMPACT keep the original side. */
    public static float side(float w, float h, int layout) {
        if (layoutOf(layout) == GRID) {
            // 0.32 keeps even the mute halo inside the top/bottom edges of the two rows.
            return Math.min(w * 0.13f, h * 0.32f);
        }
        return Math.min(w * 0.108f, h * 0.5f);
    }

    /**
     * Maps a tap (normalized to 0..1) to a position in the active button list, or -1 when the
     * tap misses a button. ROW keeps the original whole-width zones; GRID picks a row by Y and
     * then a slot within that row; COMPACT only accepts taps around the centered cluster.
     */
    public static int hit(float x, float y, int n, int layout) {
        if (n <= 0) return -1;
        int mode = layoutOf(layout);
        if (mode == GRID) {
            if (n == 1) return 0;
            int t = top(n);
            if (y < 0.5f) {
                return Compat.clamp((int) (x * t), 0, t - 1);
            }
            return t + Compat.clamp((int) (x * (n - t)), 0, n - t - 1);
        }
        if (mode == COMPACT) {
            float span = compactSpan(n);
            float start = 0.5f - span * 0.5f;
            if (x < start || x >= start + span) return -1;
            return Compat.clamp((int) ((x - start) / (span / n)), 0, n - 1);
        }
        return Compat.clamp((int) (x * n), 0, n - 1);
    }
}
