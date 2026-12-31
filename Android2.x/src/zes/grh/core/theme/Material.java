package zes.grh.core.theme;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/**
 * Immutable snapshot of visual theme parameters: Flat, Neumorphism, Glassmorphism,
 * Dynamic and the parity-upgrade Modern material (transparent tiles on the wallpaper).
 */
public final class Material {
    public static final int[] accents = new int[] {
        rgb(0xC85A5A), rgb(0xD4844A), rgb(0xC9A449), rgb(0x52A373), rgb(0x4E9AA0),
        rgb(0x5482B8), rgb(0x866EB2), rgb(0x2B2D30), rgb(0xF2F3F5), rgb(0x7D848D)
    };
    public static final int[] neoBases = new int[] {
        rgb(0xE4E7EC), rgb(0xC8CDD4), rgb(0x2B2E33), rgb(0xF4F5F7), rgb(0xFFFFFF), rgb(0xFFFFFF),
        rgb(0x141518), rgb(0x000000), rgb(0x000000)
    };
    public static final int[] flatBases = new int[] {
        rgb(0xDDDDDD), rgb(0x696969), rgb(0x262626)
    };
    /** Solid backdrop colors used when dark mode replaces the light palette. */
    public static final int darkFlatBase = rgb(0x1C1F24);
    public static final int darkGlassBase = rgb(0x121820);

    public static int rgb(int value) {
        return value | 0xFF000000;
    }

    /** Blend a foreground until it reaches minimum contrast against background. */
    public static int readableOn(int preferred, int background, int target) {
        return readableOn(preferred, background, target, 4.5);
    }

    /** Blend a foreground until it reaches minimum contrast against background. */
    public static int readableOn(int preferred, int background, int target, double minimum) {
        if (ColorMath.calculateContrast(preferred, background) >= minimum) return preferred;
        for (int i = 1; i <= 64; i++) {
            int color = ColorMath.blendARGB(preferred, target, i / 64f);
            if (ColorMath.calculateContrast(color, background) >= minimum) return color;
        }
        return target;
    }

    public final float dp;
    public final int theme;
    public final boolean flat;
    /** First-class Modern material: 0% tiles on the wallpaper, clean accent focus ring. */
    public final boolean modern;
    /** Modern with a wallpaper source (auto text follows the wallpaper's luminance). */
    public final boolean modernWallpaper;
    /** True when that Modern wallpaper is light -> dark ink; false -> light ink. */
    public final boolean modernWallLight;
    /** Opaque sheet colour for Modern dialogs/drawer; matches the resolved ink polarity. */
    public final int modernSurface;
    /** Global night state. Manual choices 1/2 win; 0 follows the system night mode. */
    public final boolean dark;
    /** Black overlay opacity over custom wallpaper images only (0..100). */
    public final int wallDim;
    public final int neo;
    public final float shadow;
    public final float gloss;
    public final boolean iconShadow;
    public final int iconShadowIntensity;
    public final float iconShadowOffset;
    public final float iconShadowSoft;
    public final int iconShadowAngle;
    public final float radius;
    public final float offset;
    public final float soft;
    public final int angle;
    public final float press;
    public final int source;
    public final DynamicColors palette;
    public final int base;
    public final boolean glass;
    public final boolean blur;
    public final float blurRadius;
    public final int saturation;
    public final int face;
    public final int ink;
    public final int accent;
    /** Resolved Home text colour (visual.textMode / visual.textR/G/B or theme ink). */
    public final int homeTextInk;
    /** Auto text on a Modern wallpaper needs a subtle readability shadow (paint-only). */
    public final boolean homeTextAutoShadow;
    /** Resolved App Drawer text colour (follows Home or independent drawer RGB). */
    public final int drawerTextInk;
    /** Solid flat-theme base for current prefs, ignoring glass blur/images. Dark uses darkFlatBase. */
    public final int flatBackground;
    public final boolean labels;
    public final float scale;
    public final float labelSp;

    public Material(SharedPreferences p, float dp) {
        this(p, dp, null);
    }

    public Material(SharedPreferences p, float dp, Context context) {
        this.dp = dp;
        // 0 Flat, 1 Neumorphism, 2 Glass, 3 legacy Dynamic, 4 Modern. Unknown ids fall
        // back to Flat so an old or corrupt value can never select a missing renderer.
        this.theme = ThemePolicy.normalizeTheme(p.getInt("visual.theme", 0));
        this.modern = ThemePolicy.isModern(this.theme);
        this.flat = ThemePolicy.isFlat(this.theme);
        boolean dynamic = (this.theme == DynamicColors.THEME);
        int storedNeo = n(p, "neo", 0, 9);

        int rawDark;
        if (p.contains("visual.darkMode")) {
            rawDark = p.getInt("visual.darkMode", 0);
        } else if (dynamic) {
            rawDark = p.getInt("visual.dynamicMode", 0);
        } else {
            rawDark = 0;
        }
        int darkMode = Compat.clamp(rawDark, 0, 2);

        // Configuration.uiMode is API 8; Compat reads it reflectively and reports light on API<=4.
        boolean systemNight = Compat.isSystemNight(context);
        if (darkMode == 1) {
            this.dark = false;
        } else if (darkMode == 2) {
            this.dark = true;
        } else {
            this.dark = systemNight;
        }

        this.wallDim = Compat.clamp(p.getInt("visual.wallDim", 0), 0, 100);

        // All relief bases become the dark family 6..8 while dark mode is on. The stored
        // light-mode choice is preserved and returns unchanged when light mode is selected.
        if (!this.dark) {
            this.neo = storedNeo;
        } else if (storedNeo >= 0 && storedNeo <= 5) {
            this.neo = 6 + (storedNeo % 3);
        } else {
            this.neo = storedNeo;
        }

        this.shadow = n(p, "shadow", 100, 200) / 100f;
        this.gloss = n(p, "gloss", 100, 200) / 100f;
        this.iconShadow = p.getBoolean("visual.iconShadow", false);
        this.iconShadowIntensity = n(p, "iconShadowIntensity", 100, 200);
        this.iconShadowOffset = dp * n(p, "iconShadowOffset", 3, 24);
        this.iconShadowSoft = dp * n(p, "iconShadowSoft", 6, 36);
        this.iconShadowAngle = n(p, "iconShadowAngle", 315, 360);
        this.radius = n(p, dynamic ? "dynamicRadius" : "radius", 0, 240) * dp;
        this.offset = dp * n(p, "offset", 6, 24);
        this.soft = dp * n(p, "soft", 10, 36);
        this.angle = n(p, "angle", 315, 360);
        this.press = n(p, "press", 80, 100) / 100f;
        // Modern defaults to the active system wallpaper; every other material keeps the
        // legacy solid (or explicitly chosen) backdrop.
        this.source = (this.theme == 1) ? 0
                : n(p, dynamic ? "dynamicWall" : "wall", this.modern ? 1 : 0, 2);
        this.modernWallpaper = this.modern && this.source != 0;
        // Luminance-aware Auto ink: sample the live system wallpaper (16x16 cached, API 1);
        // unreadable wallpapers fall back to "light" -> safe dark ink on the legacy light default.
        this.modernWallLight = this.modernWallpaper && ModernWallpaperTone.isLight(context);
        this.palette = dynamic ? DynamicColors.resolve(p, context, this.source, Boolean.valueOf(this.dark)) : null;

        if (this.palette != null) {
            this.base = this.palette.base;
        } else if (this.theme == 1) {
            if (this.neo == 9) {
                int custom = rgb(p.getInt("visual.neoBase", neoBases[0]));
                this.base = this.dark ? ColorMath.blendARGB(custom, darkFlatBase, 0.88f) : custom;
            } else {
                this.base = neoBases[this.neo];
            }
        } else if (this.theme == 2) {
            this.base = this.dark ? darkGlassBase : rgb(0xDCE5EB);
        } else {
            this.base = this.dark ? darkFlatBase : rgb(p.getInt("visual.base", flatBases[0]));
        }

        this.glass = (this.theme == 2);
        // Legacy1 (LOW_RAM, 16MB heap): full-screen blur is opt-in, not the default.
        // The existing visual.blur switch still lets the user turn it on.
        this.blur = p.getBoolean("visual.blur", !Compat.LOW_RAM) && this.glass;
        this.blurRadius = dp * n(p, "blurRadius", 18, 64);
        this.saturation = n(p, "saturation", 65, 160);

        if (this.palette != null) {
            this.face = this.palette.face;
        } else if (this.theme == 1) {
            this.face = (this.neo == 8) ? rgb(0x0D0E10) : this.base;
        } else if (this.theme == 2) {
            int tint = this.dark ? rgb(0x1B2430) : rgb(0xF6FAFC);
            this.face = ColorMath.setAlphaComponent(tint, n(p, "frost", 53, 100) * 255 / 100);
        } else {
            int chosen = rgb(p.getInt("visual.face", rgb(0xFAFAFA)));
            int tint = this.dark ? ColorMath.blendARGB(chosen, darkFlatBase, 0.90f) : chosen;
            // Modern defaults to 0% tile background opacity; Flat keeps 100%.
            this.face = ColorMath.setAlphaComponent(tint, n(p, "alpha", this.modern ? 0 : 100, 100) * 255 / 100);
        }

        int composed = ColorMath.compositeColors(this.face, this.base);
        if (this.palette != null) {
            this.ink = this.palette.ink;
        } else if (this.dark) {
            this.ink = readableOn(rgb(0xF2F4F7), composed, Color.WHITE);
        } else if (this.modernWallpaper) {
            // Modern sits on the wallpaper: dark ink on a light wallpaper, crisp light ink
            // (with a label shadow in Home) on a dark one. Never white-on-light-grey.
            this.ink = this.modernWallLight
                    ? rgb(0x15171A)
                    : readableOn(rgb(0xF3F5F8), rgb(0x1C1F24), Color.WHITE);
        } else if (ColorMath.calculateLuminance(composed) < 0.22) {
            this.ink = rgb(0xF3F5F8);
        } else if (this.theme == 0) {
            this.ink = rgb(0x15171A);
        } else {
            this.ink = rgb(0x22282F);
        }

        if (this.palette != null) {
            this.accent = this.palette.accent;
        } else {
            int chosen = rgb(p.getInt("visual.accent", accents[5]));
            if (this.dark) this.accent = readableOn(chosen, composed, this.ink);
            else if (this.modernWallpaper) {
                this.accent = this.modernWallLight
                        ? readableOn(chosen, rgb(0xDDDDDD), this.ink)
                        : readableOn(chosen, rgb(0x1C1F24), this.ink);
            } else this.accent = chosen;
        }

        int homeTextMode = p.getInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_THEME_DEFAULT);
        // The readability shadow is only for light ink over a dark wallpaper; dark ink on a
        // light wallpaper needs none.
        this.homeTextAutoShadow = this.modernWallpaper && !TextColorPolicy.isCustom(homeTextMode)
                && (this.dark || !this.modernWallLight);
        this.homeTextInk = TextColorPolicy.resolveHome(
                homeTextMode,
                p.getInt(TextColorPolicy.KEY_HOME_R, TextColorPolicy.DEFAULT_R),
                p.getInt(TextColorPolicy.KEY_HOME_G, TextColorPolicy.DEFAULT_G),
                p.getInt(TextColorPolicy.KEY_HOME_B, TextColorPolicy.DEFAULT_B),
                this.ink);
        // The App Drawer and Settings/Control Center dialogs paint their own opaque sheet.
        // In Modern that sheet must match the resolved ink polarity: light sheet + dark ink
        // on a light wallpaper, dark sheet + light ink on a dark wallpaper. "Follow Home"
        // Auto ink is resolved against this DRAWER sheet (not the wallpaper) so labels are
        // always readable on the sheet; explicit Home custom RGB still carries over
        // verbatim and independent drawer RGB wins as before.
        this.modernSurface = (this.modern && this.modernWallpaper && !this.modernWallLight && !this.dark)
                ? rgb(0x22252B) : rgb(this.face);
        int drawerAutoInk = this.ink;
        if (this.modern) {
            drawerAutoInk = ColorMath.calculateLuminance(this.modernSurface) < 0.22d
                    ? readableOn(rgb(0xF3F5F8), rgb(0x1C1F24), Color.WHITE)
                    : rgb(0x15171A);
        }
        this.drawerTextInk = TextColorPolicy.resolveDrawer(
                p.getBoolean(TextColorPolicy.KEY_DRAWER_FOLLOW, TextColorPolicy.DEFAULT_DRAWER_FOLLOW),
                p.getInt(TextColorPolicy.KEY_DRAWER_R, TextColorPolicy.DEFAULT_R),
                p.getInt(TextColorPolicy.KEY_DRAWER_G, TextColorPolicy.DEFAULT_G),
                p.getInt(TextColorPolicy.KEY_DRAWER_B, TextColorPolicy.DEFAULT_B),
                p.getInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_THEME_DEFAULT),
                p.getInt(TextColorPolicy.KEY_HOME_R, TextColorPolicy.DEFAULT_R),
                p.getInt(TextColorPolicy.KEY_HOME_G, TextColorPolicy.DEFAULT_G),
                p.getInt(TextColorPolicy.KEY_HOME_B, TextColorPolicy.DEFAULT_B),
                this.ink, drawerAutoInk);

        this.flatBackground = this.dark ? darkFlatBase : rgb(p.getInt("visual.base", flatBases[0]));
        this.labels = p.getBoolean("visual.labels", true);
        this.scale = Compat.clamp(p.getInt("visual.iconScale", 39), 12, 100) / 100f;
        this.labelSp = (float) Compat.clamp(p.getInt("visual.labelSp", 15), 7, 36);
    }

    private static int n(SharedPreferences p, String key, int def, int max) {
        return Compat.clamp(p.getInt("visual." + key, def), 0, max);
    }

    public float round(float w, float h) {
        return Math.min(radius, Math.min(w, h) * 0.5f);
    }
}
