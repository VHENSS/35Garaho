package zes.grh.core.theme;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/** Flat surfaces sourced from a local seed or separate colors with WCAG contrast guarantees. */
public final class DynamicColors {
    public static final int THEME = 3;
    public static final int MAX_SOURCE = 2;
    public static final int defaultSeed = Material.rgb(0x5482B8);
    public static final int defaultBase = Material.rgb(0xDFE6F0);
    public static final int defaultFace = Material.rgb(0xF6F9FE);

    public final int base;
    public final int face;
    public final int ink;
    public final int accent;
    public final boolean dark;
    public final boolean fromSystem;
    public final int wallpaperTint;

    private static final class Scheme {
        final int base;
        final int tile;
        final int ink;
        final int accent;

        Scheme(int base, int tile, int ink, int accent) {
            this.base = base;
            this.tile = tile;
            this.ink = ink;
            this.accent = accent;
        }
    }

    public DynamicColors(
            int base, int face, int ink, int accent,
            boolean dark, boolean fromSystem, int wallpaperTint) {
        this.base = base;
        this.face = face;
        this.ink = ink;
        this.accent = accent;
        this.dark = dark;
        this.fromSystem = fromSystem;
        this.wallpaperTint = wallpaperTint;
    }

    public static DynamicColors resolve(SharedPreferences p, Context context, int source) {
        return resolve(p, context, source, null);
    }

    public static DynamicColors resolve(SharedPreferences p, Context context, int source, Boolean forceNight) {
        int mode = p.getInt("visual.dynamicMode", 0);
        boolean night;
        if (forceNight != null) {
            night = forceNight.booleanValue();
        } else if (mode == 1) {
            night = false;
        } else if (mode == 2) {
            night = true;
        } else {
            // Configuration.uiMode is API 8; false (light) on API<=4 where no night mode exists.
            night = Compat.isSystemNight(context);
        }

        int choice = Compat.clamp(p.getInt("visual.dynamicPalette", 0), 0, MAX_SOURCE);
        // API 31 system dynamic color overlay is unavailable on API <= 19; fall back to built-in palettes.
        Scheme colors;
        if (choice == 2) {
            colors = new Scheme(
                    Material.rgb(p.getInt("visual.dynamicBase", defaultBase)),
                    Material.rgb(p.getInt("visual.dynamicFace", defaultFace)),
                    night ? Material.rgb(0xF3F5F8) : Material.rgb(0x17191F),
                    Material.rgb(p.getInt("visual.dynamicAccent", defaultSeed))
            );
        } else {
            colors = seeded(Material.rgb(p.getInt("visual.dynamicSeed", defaultSeed)), night);
        }

        int base = surface(colors.base, night);
        int face = surface(colors.tile, night);
        int alpha = Compat.clamp(p.getInt("visual.dynamicAlpha", 100), 0, 100);
        int tint = (source == 0) ? base : ColorMath.setAlphaComponent(base, 204);
        // A translucent tile can reveal any wallpaper. Check contrast at the
        // worst end of the range, including a completely transparent tile.
        int worst = ColorMath.compositeColors(tint, night ? Color.WHITE : Color.BLACK);
        int target = night ? Color.WHITE : Color.BLACK;
        return new DynamicColors(
                base,
                ColorMath.setAlphaComponent(face, alpha * 255 / 100),
                readable(colors.ink, worst, face, target),
                readable(colors.accent, worst, face, target),
                night,
                false,
                tint
        );
    }

    private static Scheme seeded(int seed, boolean night) {
        double[] lab = new double[3];
        ColorMath.colorToLAB(seed, lab);
        double chroma = Math.hypot(lab[1], lab[2]);
        return new Scheme(
                tone(lab, chroma, night ? 10.0 : 90.0, 9.0),
                tone(lab, chroma, night ? 20.0 : 98.0, 4.5),
                tone(lab, chroma, night ? 96.0 : 10.0, 5.0),
                tone(lab, chroma, night ? 80.0 : 36.0, 48.0)
        );
    }

    private static int tone(double[] lab, double chroma, double lightness, double maxChroma) {
        double scale = chroma > 0.0 ? Math.min(maxChroma / chroma, 1.0) : 0.0;
        return ColorMath.LABToColor(lightness, lab[1] * scale, lab[2] * scale);
    }

    private static int surface(int value, boolean night) {
        int target = night ? Color.BLACK : Color.WHITE;
        for (int i = 0; i <= 40; i++) {
            int color = ColorMath.blendARGB(value, target, i / 40f);
            double luminance = ColorMath.calculateLuminance(color);
            if (night ? luminance <= 0.070 : luminance >= 0.72) return color;
        }
        return target;
    }

    private static int readable(int preferred, int worst, int face, int target) {
        for (int i = 0; i <= 64; i++) {
            int color = ColorMath.blendARGB(preferred, target, i / 64f);
            if (ColorMath.calculateContrast(color, worst) >= 4.5
                    && ColorMath.calculateContrast(color, face) >= 4.5) {
                return color;
            }
        }
        return target;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DynamicColors)) return false;
        DynamicColors other = (DynamicColors) o;
        return base == other.base
                && face == other.face
                && ink == other.ink
                && accent == other.accent
                && dark == other.dark
                && fromSystem == other.fromSystem
                && wallpaperTint == other.wallpaperTint;
    }

    @Override
    public int hashCode() {
        int result = base;
        result = 31 * result + face;
        result = 31 * result + ink;
        result = 31 * result + accent;
        result = 31 * result + (dark ? 1 : 0);
        result = 31 * result + (fromSystem ? 1 : 0);
        result = 31 * result + wallpaperTint;
        return result;
    }
}
