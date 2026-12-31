package zes.grh.core.theme;

/**
 * Auto-contrast ink selection ("follow theme") for the in-launcher lock page.
 *
 * The legacy Material.ink is the Home/chrome ink. The lock page draws raw wallpaper or the
 * theme surface plus the configurable LockMask veil; a light mask over a dark background (or
 * the reverse) invalidated the theme ink (white-on-light / dark-on-dark). This pure helper
 * estimates the final masked backdrop and picks the higher-contrast neutral ink.
 */
public final class LockScreenInkPolicy {
    public static final int DARK_INK = 0xFF15171A;
    public static final int LIGHT_INK = 0xFFF3F5F8;

    private LockScreenInkPolicy() {}

    private static int red(int c) { return (c >>> 16) & 0xFF; }
    private static int green(int c) { return (c >>> 8) & 0xFF; }
    private static int blue(int c) { return c & 0xFF; }
    private static int alpha(int c) { return (c >>> 24) & 0xFF; }

    private static double lin(int v) {
        double f = v / 255.0;
        return f <= 0.04045 ? f / 12.92 : Math.pow((f + 0.055) / 1.055, 2.4);
    }

    public static double luminance(int c) {
        return 0.2126 * lin(red(c)) + 0.7152 * lin(green(c)) + 0.0722 * lin(blue(c));
    }

    public static double contrastRatio(int a, int b) {
        double x = luminance(a);
        double y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    /** SRC-over blend of an ARGB overlay onto an opaque RGB background. */
    public static int over(int background, int overlay) {
        double a = alpha(overlay) / 255.0;
        if (a <= 0.0) return background | 0xFF000000;
        if (a >= 1.0) return (overlay & 0x00FFFFFF) | 0xFF000000;
        int r = (int) (red(overlay) * a + red(background) * (1.0 - a) + 0.5);
        int g = (int) (green(overlay) * a + green(background) * (1.0 - a) + 0.5);
        int b = (int) (blue(overlay) * a + blue(background) * (1.0 - a) + 0.5);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static int averageColor(int[] pixels) {
        long r = 0, g = 0, b = 0;
        int n = 0;
        for (int c : pixels) {
            if (alpha(c) < 16) continue;
            r += red(c); g += green(c); b += blue(c); n++;
        }
        if (n == 0) return 0xFF6B7278;
        long half = n / 2;
        return 0xFF000000 | (((int) ((r + half) / n) & 0xFF) << 16)
            | (((int) ((g + half) / n) & 0xFF) << 8) | ((int) ((b + half) / n) & 0xFF);
    }

    /** Pick DARK_INK or LIGHT_INK for a known backdrop after the lock mask. */
    public static int chooseInk(int background, int maskArgb) {
        int bg = over(background, maskArgb);
        return contrastRatio(DARK_INK, bg) >= contrastRatio(LIGHT_INK, bg) ? DARK_INK : LIGHT_INK;
    }

    /**
     * Legacy Home/solid backdrop path where no bitmap average is available: infer a light or
     * dark base from the existing Material ink (which was already chosen for the Home board)
     * and then re-evaluate after the lock mask. Default 30% black keeps the theme ink.
     */
    public static int chooseInkForThemeInk(int themeInk, int maskArgb) {
        int base = luminance(themeInk) >= 0.4 ? 0xFF20252A : 0xFFEDEFF1;
        return chooseInk(base, maskArgb);
    }
}
