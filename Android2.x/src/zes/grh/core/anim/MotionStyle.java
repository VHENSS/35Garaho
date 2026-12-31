package zes.grh.core.anim;

import android.view.animation.Interpolator;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import zes.grh.compat.CubicBezier;

/**
 * Six independent, trademark-free transition styles.
 * Open and close transitions pick a {@link MotionStyle} independently and can be mixed freely (6 x 6).
 */
public enum MotionStyle {
    /** Icon-following launch/return with deep spatial camera push through the desktop grid. */
    TRADITIONAL(0, true, 380, 360,
        0.22f, 0.94f, 0.36f, 1.0f,
        0.22f, 0.90f, 0.34f, 1.0f),

    /** Icon-following dynamic rounded-card morph with restrained desktop depth recede. */
    MODERN(1, true, 350, 350,
        0.20f, 0.90f, 0.30f, 1.0f,
        0.22f, 0.88f, 0.30f, 1.0f),

    /** Centered screen-center expand (open) / simultaneous 100%->70% shrink-and-fade (close); does not follow icons. */
    CENTER_SCALE(2, false, 470, 470,
        0.20f, 0.76f, 0.26f, 1.0f,
        0.20f, 0.76f, 0.26f, 1.0f),

    /** Vertical full-screen card slide up (open) / slide down (close); desktop stays static. */
    VERTICAL_SLIDE(3, false, 470, 470,
        0.16f, 0.95f, 0.22f, 1.0f,
        0.22f, 0.68f, 0.28f, 1.0f),

    /** Icon-following 90-degree anti-mirror 3D card flip with grounded desktop depth. */
    FLIPPING_TILE(4, true, 330, 420,
        0.24f, 0.82f, 0.32f, 1.0f,
        0.42f, 0.0f, 0.22f, 1.0f),

    /** Direct eased half-turn, with the original symmetrical camera distance. */
    FLIPPING_TILE_PRO(5, true, 310, 300,
        0.22f, 0.85f, 0.30f, 1.0f,
        0.22f, 0.85f, 0.30f, 1.0f);

    public final int id;
    public final boolean followsIcon;
    public final int defaultOpenMs;
    public final int defaultCloseMs;

    private final float openX1, openY1, openX2, openY2;
    private final float closeX1, closeY1, closeX2, closeY2;

    MotionStyle(
        int id,
        boolean followsIcon,
        int defaultOpenMs,
        int defaultCloseMs,
        float openX1, float openY1, float openX2, float openY2,
        float closeX1, float closeY1, float closeX2, float closeY2
    ) {
        this.id = id;
        this.followsIcon = followsIcon;
        this.defaultOpenMs = defaultOpenMs;
        this.defaultCloseMs = defaultCloseMs;
        this.openX1 = openX1;
        this.openY1 = openY1;
        this.openX2 = openX2;
        this.openY2 = openY2;
        this.closeX1 = closeX1;
        this.closeY1 = closeY1;
        this.closeX2 = closeX2;
        this.closeY2 = closeY2;
    }

    public Interpolator defaultOpenInterpolator() {
        return CubicBezier.create(openX1, openY1, openX2, openY2);
    }

    public Interpolator defaultCloseInterpolator() {
        return CubicBezier.create(closeX1, closeY1, closeX2, closeY2);
    }

    public void copyCurve(boolean opening, float[] out) {
        if (opening) {
            out[0] = openX1;
            out[1] = openY1;
            out[2] = openX2;
            out[3] = openY2;
        } else {
            out[0] = closeX1;
            out[1] = closeY1;
            out[2] = closeX2;
            out[3] = closeY2;
        }
    }

    public static final MotionStyle DEFAULT = FLIPPING_TILE_PRO;
    private static final MotionStyle[] VALUES = values();
    public static final List<MotionStyle> ALL = Collections.unmodifiableList(Arrays.asList(VALUES));
    public static final Set<String> NAMES;

    static {
        HashSet<String> set = new HashSet<String>(VALUES.length * 2);
        for (int i = 0; i < VALUES.length; i++) {
            set.add(VALUES[i].name());
        }
        NAMES = Collections.unmodifiableSet(set);
    }

    public static List<MotionStyle> ordered() {
        return ALL;
    }

    public static MotionStyle fromId(int id) {
        return (id >= 0 && id < VALUES.length) ? VALUES[id] : DEFAULT;
    }

    public static MotionStyle fromNameOrNull(String raw) {
        if (raw == null) return null;
        String key = raw.trim().toUpperCase(Locale.US);
        if ((key.length() == 0)) return null;
        for (int i = 0; i < VALUES.length; i++) {
            if (VALUES[i].name().equals(key)) return VALUES[i];
        }
        // Smooth migration for removed or legacy symbolic names:
        // TRADITIONAL_PRO -> TRADITIONAL, MODERN_PRO -> MODERN, FLYING_TILES -> FLIPPING_TILE_PRO.
        if ("TRADITIONAL_PRO".equals(key) || "ANCHOR".equals(key)
            || "OPEN_ANCHOR".equals(key) || "ZOOM".equals(key)) {
            return TRADITIONAL;
        }
        if ("MODERN_PRO".equals(key) || "ICON".equals(key)
            || "OPEN_ICON".equals(key) || "DIRECT".equals(key)
            || "OPEN_DIRECT".equals(key) || "FOLLOW".equals(key)) {
            return MODERN;
        }
        if ("CENTER".equals(key) || "OPEN_CENTER".equals(key)
            || "CLOSE_SCALE".equals(key) || "SHRINK".equals(key)) {
            return CENTER_SCALE;
        }
        if ("RISE".equals(key) || "OPEN_RISE".equals(key)
            || "SLIDE".equals(key) || "CLOSE_SLIDE".equals(key) || "DROP".equals(key)) {
            return VERTICAL_SLIDE;
        }
        if ("FLYING_TILES".equals(key) || "TURNSTILE".equals(key)
            || "CASCADE".equals(key) || "FLIP".equals(key) || "OPEN_FLIP".equals(key)) {
            return FLIPPING_TILE_PRO;
        }
        return null;
    }

    /** Smooth migration from pre-refactor numeric {@code motion.open} (0..7). */
    public static MotionStyle fromLegacyOpen(int legacyOpen) {
        switch (legacyOpen) {
            case 0: return CENTER_SCALE;
            case 1: return VERTICAL_SLIDE;
            case 2: return MODERN;
            case 3: return TRADITIONAL;
            case 4: return MODERN;
            case 5:
            case 6: return FLIPPING_TILE;
            case 7: return FLIPPING_TILE_PRO;
            default: return DEFAULT;
        }
    }

    /** Smooth migration from pre-refactor numeric {@code motion.close} (0..7) + {@code motion.follow}. */
    public static MotionStyle fromLegacyClose(int legacyClose, boolean legacyFollow) {
        if (legacyClose == 2 || legacyClose == 3) return MODERN;
        if (legacyClose == 4) return CENTER_SCALE;
        if (legacyClose == 5) return VERTICAL_SLIDE;
        if (legacyClose == 6) return FLIPPING_TILE;
        if (legacyClose == 7) return FLIPPING_TILE_PRO;
        if (legacyFollow) return MODERN;
        if (legacyClose == 0) return VERTICAL_SLIDE;
        return CENTER_SCALE;
    }
}
