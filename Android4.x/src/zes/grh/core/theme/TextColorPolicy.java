package zes.grh.core.theme;

/**
 * Pure-JVM state and resolution for the Home / App Drawer text-colour controls.
 *
 * <p>Home stores a mode ({@code visual.textMode}: 0 theme default, 1 custom RGB) plus the
 * three primary channels {@code visual.textR/G/B}. The Drawer has a leading
 * {@code drawer.textFollow} switch: when true it reuses Home's resolved text colour, when
 * false it resolves its own {@code drawer.textR/G/B}. Defaults are chosen so an untouched
 * device keeps the theme-derived ink (no visible change) and switching to custom starts on
 * the legacy flat ink (#15171A) rather than white-on-light-grey.</p>
 *
 * <p>No Android classes are referenced so the rules stay unit-testable on a plain JVM.</p>
 */
public final class TextColorPolicy {
    // ---- Preference keys ------------------------------------------------------------
    public static final String KEY_HOME_MODE = "visual.textMode";
    public static final String KEY_HOME_R = "visual.textR";
    public static final String KEY_HOME_G = "visual.textG";
    public static final String KEY_HOME_B = "visual.textB";
    public static final String KEY_DRAWER_FOLLOW = "drawer.textFollow";
    public static final String KEY_DRAWER_R = "drawer.textR";
    public static final String KEY_DRAWER_G = "drawer.textG";
    public static final String KEY_DRAWER_B = "drawer.textB";

    // ---- Domains / defaults ---------------------------------------------------------
    public static final int MODE_THEME_DEFAULT = 0;
    public static final int MODE_CUSTOM = 1;
    public static final int CHANNEL_MIN = 0;
    public static final int CHANNEL_MAX = 255;
    /** Legacy flat ink, a readable starting point for a custom colour on light surfaces. */
    public static final int DEFAULT_R = 0x15;
    public static final int DEFAULT_G = 0x17;
    public static final int DEFAULT_B = 0x1A;
    public static final boolean DEFAULT_DRAWER_FOLLOW = true;

    private TextColorPolicy() {}

    public static int normalizeMode(int raw) {
        return raw == MODE_CUSTOM ? MODE_CUSTOM : MODE_THEME_DEFAULT;
    }

    public static boolean isCustom(int mode) {
        return normalizeMode(mode) == MODE_CUSTOM;
    }

    public static int channel(int raw) {
        return raw < CHANNEL_MIN ? CHANNEL_MIN : (raw > CHANNEL_MAX ? CHANNEL_MAX : raw);
    }

    /** Opaque ARGB from the three primary channels. */
    public static int rgb(int r, int g, int b) {
        return 0xFF000000 | (channel(r) << 16) | (channel(g) << 8) | channel(b);
    }

    public static int red(int color) { return (color >> 16) & 0xFF; }
    public static int green(int color) { return (color >> 8) & 0xFF; }
    public static int blue(int color) { return color & 0xFF; }

    /** Home text colour: custom RGB when enabled, otherwise the theme-derived ink. */
    public static int resolveHome(int mode, int r, int g, int b, int themeInk) {
        return isCustom(mode) ? rgb(r, g, b) : themeInk;
    }

    /**
     * Drawer text colour: follow Home when {@code followHome} is true, otherwise the Drawer's
     * own RGB. While following Home's theme default, the Drawer keeps its own theme ink
     * (they are equal today; keeping the parameter makes the rule explicit and testable).
     */
    public static int resolveDrawer(boolean followHome,
                                    int drawerR, int drawerG, int drawerB,
                                    int homeMode, int homeR, int homeG, int homeB,
                                    int homeThemeInk, int drawerThemeInk) {
        if (followHome) {
            if (isCustom(homeMode)) return rgb(homeR, homeG, homeB);
            return drawerThemeInk;
        }
        return rgb(drawerR, drawerG, drawerB);
    }

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /** #RRGGBB live swatch value (alpha is always opaque for text). API 8-safe. */
    public static String hex(int color) {
        char[] out = new char[] { '#', '0', '0', '0', '0', '0', '0' };
        for (int i = 0; i < 6; i++) {
            out[6 - i] = HEX[(color >> (i * 4)) & 0xF];
        }
        return new String(out);
    }

    /** True when the Drawer colour is independent (i.e. not following Home). */
    public static boolean drawerIndependent(boolean followHome) {
        return !followHome;
    }

    // ---- Modern Auto ink over the system wallpaper (luminance-aware) ----------------
    /** Average relative luminance at/above which a wallpaper counts as light. */
    public static final double MODERN_LIGHT_LUMINANCE = 0.50d;
    /** Dark ink used on a light wallpaper (same as the legacy Flat ink). */
    public static final int MODERN_DARK_INK = 0xFF15171A;
    /** Light ink used on a dark wallpaper. */
    public static final int MODERN_LIGHT_INK = 0xFFF3F5F8;

    /** Pure threshold: light wallpaper -> dark ink; dark wallpaper -> light ink. */
    public static boolean isLightWallpaper(double averageLuminance) {
        return averageLuminance >= MODERN_LIGHT_LUMINANCE;
    }

    /** Safe fallback for an unknown/unreadable wallpaper is light -> readable dark ink. */
    public static int modernInk(boolean lightWallpaper) {
        return lightWallpaper ? MODERN_DARK_INK : MODERN_LIGHT_INK;
    }
}
