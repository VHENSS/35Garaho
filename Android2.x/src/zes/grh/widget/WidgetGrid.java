package zes.grh.widget;

/**
 * Shared optical grid for the weather and alarm tiles.
 *
 * Every horizontal value is derived from the tile width, so a 4x2 tile and a
 * 4x4 tile (and every other size) keep the same icon centre line, primary
 * text left edge, helper text left edge and core-row centre. The icon slot is
 * a square optical box: the normalised 24x24 artwork is drawn centred in it,
 * and the primary text starts after {@link #gap} on the same {@link #coreY} line.
 *
 * {@link #measure(float, float)} only writes fields; renderers keep one instance
 * and reuse it, so {@code onDraw} never allocates.
 */
public final class WidgetGrid {
    public static final float START = 0.14f;
    public static final float BOX = 0.20f;
    public static final float GAP = 0.055f;
    public static final float RIGHT = 0.925f;
    public static final float CORE = 0.20f;
    public static final float PRIMARY = 0.18f;
    public static final float SECONDARY = 0.072f;
    public static final float TERTIARY = 0.056f;
    public static final float ROW2 = 0.34f;
    public static final float ROW3 = 0.425f;
    private static final float SHORT_ROW2 = 0.70f;
    private static final float SHORT_ROW3 = 0.875f;

    /** Left edge of the square icon optical box (0.14w). */
    public float start = 0f;

    /** Side of the square icon optical box (0.20w). */
    public float box = 0f;

    /** Fixed icon-to-primary-text gap (0.055w). */
    public float gap = 0f;

    /** Shared left edge of primary and helper text (0.395w). */
    public float textX = 0f;

    /** Right edge of the text column (0.925w). */
    public float right = 0f;

    /** Usable width of the text column. */
    public float textW = 0f;

    /** Vertical centre of the icon + primary text core row (0.20w from top). */
    public float coreY = 0f;

    /** Primary text size (temperature / alarm time), shared by both tiles. */
    public float primary = 0f;

    /** Secondary helper size (city / weekday). */
    public float secondary = 0f;

    /** Tertiary helper size (condition / countdown / details). */
    public float tertiary = 0f;

    /** First helper row centre; clamped on unusually short tiles. */
    public float row2 = 0f;

    /** Second helper row centre; clamped on unusually short tiles. */
    public float row3 = 0f;

    /** Integer bounds of the square icon slot, derived from the same metrics. */
    public int iconLeft() {
        return (int) (start + 0.5f);
    }

    public int iconTop() {
        return (int) (coreY - box * 0.5f + 0.5f);
    }

    public int iconSide() {
        int s = (int) (box + 0.5f);
        return s < 1 ? 1 : s;
    }

    public void measure(float w, float h) {
        start = w * START;
        // Keep the two text columns aligned even at extreme free-fill ratios.
        float scale = Math.min(w, h * 2.1f);
        box = scale * BOX;
        gap = w * (BOX + GAP) - box;
        textX = w * (START + BOX + GAP);
        right = w * RIGHT;
        textW = right - textX;
        coreY = scale * CORE;
        primary = scale * PRIMARY;
        secondary = scale * SECONDARY;
        tertiary = scale * TERTIARY;
        // Width-derived rows line up across 4x2 and 4x4; short tiles pull them up.
        row2 = Math.min(w * ROW2, h * SHORT_ROW2);
        row3 = Math.min(w * ROW3, h * SHORT_ROW3);
    }
}
