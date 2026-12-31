package zes.grh.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import zes.grh.compat.Compat;
import zes.grh.core.theme.DynamicColors;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;

/**
 * One outer corner radius shared by every settings dialog.
 *
 * {@link #MODE_KEY} picks the source:
 *   0 = {@link #RADIUS_KEY} as an independent dp value (0..64, default 20),
 *   1 = the corner the active theme actually draws its tiles with
 *       (visual.dynamicRadius on the dynamic theme, visual.radius otherwise),
 *   2 = the custom icon corner value (visual.corner, 0..50) read as dp.
 *
 * A very large tile radius would otherwise turn a tall dialog into a pill, so the
 * resolved dialog radius is capped at {@link #MAX_EFFECTIVE_DP} dp. Tiles and icons keep
 * drawing with their full values; inner dialog cards keep their own small radii.
 */
public final class DialogCorners {
    public static final String MODE_KEY = "dialog.cornerMode";
    public static final String RADIUS_KEY = "dialog.corner";
    /** When checked, every resolved dialog radius is forced to 0 (square corners). */
    public static final String DISABLED_KEY = "dialog.cornersDisabled";

    public static final int MODE_INDEPENDENT = 0;
    public static final int MODE_TILE = 1;
    public static final int MODE_ICON = 2;
    public static final int DEFAULT_MODE = MODE_INDEPENDENT;

    public static final int DEFAULT_DP = 20;
    public static final int MIN_DP = 0;
    public static final int MAX_DP = 64;
    public static final int MAX_EFFECTIVE_DP = 96;

    private static final int MAX_TILE_DP = 240;
    private static final int MAX_ICON_DP = 50;
    private static final int DEFAULT_ICON_CORNER = 24;

    private DialogCorners() {}

    /** Selected mode; unknown values fall back to the independent radius. */
    public static int mode(SharedPreferences prefs) {
        int value = prefs.getInt(MODE_KEY, DEFAULT_MODE);
        return (value >= MODE_INDEPENDENT && value <= MODE_ICON) ? value : DEFAULT_MODE;
    }

    /** True when the sharp-corner preference is enabled. */
    public static boolean disabled(SharedPreferences prefs) {
        return prefs != null && prefs.getBoolean(DISABLED_KEY, false);
    }

    /** Resolved outer corner in dp for the current prefs. */
    public static int radiusDp(SharedPreferences prefs) {
        if (disabled(prefs)) return 0;
        return resolveDp(
            mode(prefs),
            prefs.getInt(RADIUS_KEY, DEFAULT_DP),
            prefs.getInt(tileRadiusKey(prefs.getInt("visual.theme", 0)), 0),
            prefs.getInt("visual.corner", DEFAULT_ICON_CORNER)
        );
    }

    /** Resolved outer corner in pixels for the current prefs. */
    public static float radiusPx(SharedPreferences prefs, float density) {
        return radiusDp(prefs) * density;
    }

    /** Surface colour for platform AlertDialogs; follows the active theme when available. */
    public static int surfaceColor(Context context) {
        if (context == null) return 0xFFF7F8FA;
        try {
            if (context instanceof Home) {
                Home home = (Home) context;
                if (home.visuals != null) return home.visuals.getSurface();
            }
        } catch (Throwable ignored) {}
        try {
            SharedPreferences p = context.getSharedPreferences("desktop", Context.MODE_PRIVATE);
            Material m = new Material(p, context.getResources().getDisplayMetrics().density, context);
            return Material.rgb(m.face);
        } catch (Throwable ignored) {}
        return Color.rgb(247, 248, 250);
    }

    /** Which {@code visual.*} key currently backs the tile corner: dynamic themes have their own. */
    public static String tileRadiusKey(int theme) {
        // Only legacy Dynamic (3) owns the separate dynamic radius. Modern (4) uses the
        // regular tile corner radius like Flat, so clamping it into 3 would be wrong.
        return theme == DynamicColors.THEME ? "visual.dynamicRadius" : "visual.radius";
    }

    /**
     * Pure resolution shared by {@link #radiusDp(SharedPreferences)} and unit tests. Each input
     * is clamped to the range its own slider allows before the dialog cap is applied.
     */
    public static int resolveDp(int mode, int independentDp, int tileDp, int iconCorner) {
        int chosen;
        if (mode == MODE_TILE) {
            chosen = Compat.clamp(tileDp, 0, MAX_TILE_DP);
        } else if (mode == MODE_ICON) {
            chosen = Compat.clamp(iconCorner, 0, MAX_ICON_DP);
        } else {
            chosen = Compat.clamp(independentDp, MIN_DP, MAX_DP);
        }
        return Compat.clamp(chosen, 0, MAX_EFFECTIVE_DP);
    }
}
