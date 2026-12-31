package zes.grh.core.anim;

/**
 * Pure-JVM policy for the top-level main panel motion (Control Center, Settings root,
 * Weather detail, Music control).
 *
 * <p>Both directions default to a symmetric bottom slide: the panel body slides in from
 * the bottom and out to the bottom while the softkey bar stays fixed. Only the four
 * top-level main panels use this engine; Settings internal sub-pages, pickers and the
 * language picker Panel stay strictly 0 ms instant.</p>
 *
 * <p>The single {@code motion.allOff} master switch ({@link Fx#ALL_OFF}) disables this
 * engine entirely; no separate enabled flag exists.</p>
 */
public final class PanelMotionPolicy {
    public static final String KEY_OPEN_STYLE = "motion.panelOpenStyle";
    public static final String KEY_CLOSE_STYLE = "motion.panelCloseStyle";
    public static final String KEY_DURATION = "motion.panelDuration";

    public static final int STYLE_INSTANT = 0;
    public static final int STYLE_SLIDE = 1;
    public static final int STYLE_FADE = 2;

    public static final int DEFAULT_OPEN_STYLE = STYLE_SLIDE;
    public static final int DEFAULT_CLOSE_STYLE = STYLE_SLIDE;
    public static final int DEFAULT_DURATION = 220;
    public static final int MIN_DURATION = 80;
    public static final int MAX_DURATION = 500;

    private PanelMotionPolicy() {}

    public static int normalizeStyle(int raw, int fallback) {
        return (raw >= STYLE_INSTANT && raw <= STYLE_FADE) ? raw : fallback;
    }

    public static int openStyle(int rawOpen) {
        return normalizeStyle(rawOpen, DEFAULT_OPEN_STYLE);
    }

    public static int closeStyle(int rawClose) {
        return normalizeStyle(rawClose, DEFAULT_CLOSE_STYLE);
    }

    public static int duration(int raw) {
        if (raw <= 0) return DEFAULT_DURATION;
        if (raw < MIN_DURATION) return MIN_DURATION;
        if (raw > MAX_DURATION) return MAX_DURATION;
        return raw;
    }

    /** True when the style is not instant (still gated by the motion.allOff master switch). */
    public static boolean animated(int style) {
        return normalizeStyle(style, STYLE_SLIDE) != STYLE_INSTANT;
    }

    /** The defaults are a symmetric bottom slide in and out. */
    public static boolean symmetricDefault() {
        return DEFAULT_OPEN_STYLE == STYLE_SLIDE && DEFAULT_CLOSE_STYLE == STYLE_SLIDE;
    }
}
