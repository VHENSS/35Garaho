package zes.grh.core.theme;

/**
 * Pure-JVM material policy shared by {@link Material}, {@link Visuals}, {@link VisualEditor}
 * and the board focus renderer.
 *
 * <p>Legacy material ids are 0 Flat, 1 Neumorphism, 2 Glassmorphism and 3 Dynamic color.
 * The parity upgrade adds a first-class <b>Modern</b> material at id 4: transparent 0%
 * tiles sitting directly on the wallpaper, with a clean single-stroke focus ring. Dynamic
 * (3) keeps its legacy meaning so old preferences and backups stay valid; the visual editor
 * simply lists Modern before Dynamic.</p>
 *
 * <p>No Android classes are referenced here so the rules stay unit-testable on a plain JVM.</p>
 */
public final class ThemePolicy {
    public static final int FLAT = 0;
    public static final int NEUMORPHISM = 1;
    public static final int GLASS = 2;
    public static final int DYNAMIC = 3;
    /** Transparent tiles + wallpaper + clean focus ring. */
    public static final int MODERN = 4;

    /** Theme ids in the visual editor's choice order (Modern before legacy Dynamic). */
    public static final int[] CHOICE_ORDER = new int[] { FLAT, NEUMORPHISM, GLASS, MODERN, DYNAMIC };

    private ThemePolicy() {}

    /** Unknown/out-of-range values fall back to Flat; every 0..4 id is preserved. */
    public static int normalizeTheme(int raw) {
        return (raw >= FLAT && raw <= MODERN) ? raw : FLAT;
    }

    public static boolean isModern(int raw) {
        return normalizeTheme(raw) == MODERN;
    }

    /** True for Flat, Modern and legacy Dynamic: themes that paint their own flat face. */
    public static boolean isFlat(int raw) {
        int theme = normalizeTheme(raw);
        return theme == FLAT || theme == MODERN || theme == DYNAMIC;
    }

    public static boolean isNeumorphic(int raw) {
        return normalizeTheme(raw) == NEUMORPHISM;
    }

    public static boolean isGlass(int raw) {
        return normalizeTheme(raw) == GLASS;
    }

    public static boolean isDynamic(int raw) {
        return normalizeTheme(raw) == DYNAMIC;
    }

    /** Index of a theme id in {@link #CHOICE_ORDER}; -1 when unknown. */
    public static int choiceIndex(int raw) {
        int theme = normalizeTheme(raw);
        for (int i = 0; i < CHOICE_ORDER.length; i++) {
            if (CHOICE_ORDER[i] == theme) return i;
        }
        return -1;
    }

    /** Theme id for a choice index; Flat for out-of-range indexes. */
    public static int themeAtChoice(int index) {
        if (index < 0 || index >= CHOICE_ORDER.length) return FLAT;
        return CHOICE_ORDER[index];
    }

    /**
     * Modern defaults to the active system wallpaper; every other material defaults to the
     * solid theme background. A missing custom image falls back to the theme's natural
     * default (Modern -> system wallpaper, others -> solid).
     */
    public static int defaultWallSource(int raw) {
        return normalizeTheme(raw) == MODERN ? 1 : 0;
    }

    /** Effective default tile opacity for the material (Modern = 0% transparent tiles). */
    public static int defaultTileAlpha(int raw) {
        return normalizeTheme(raw) == MODERN ? 0 : 100;
    }

    /** Wall source 0 solid, 1 system wallpaper, 2 custom image. */
    public static int normalizeWallSource(int raw) {
        return (raw >= 0 && raw <= 2) ? raw : 0;
    }

    /**
     * Modern's clean focus ring: a single accent stroke, no fill and no outer halo. Other
     * materials keep the user's configured focus style.
     */
    public static boolean usesCleanFocusRing(int raw) {
        return normalizeTheme(raw) == MODERN;
    }
}
