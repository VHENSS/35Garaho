package zes.grh.compat;

import android.graphics.Color;

/**
 * Pure-Java exact port of ColorUtils (WCAG luminance/contrast, ARGB blending/compositing,
 * CIE LAB & HSL conversion). Zero AndroidX dependency; API 1 native.
 */
public final class ColorMath {
    private static final double XYZ_WHITE_REFERENCE_X = 95.047;
    private static final double XYZ_WHITE_REFERENCE_Y = 100.0;
    private static final double XYZ_WHITE_REFERENCE_Z = 108.883;
    private static final double XYZ_EPSILON = 0.008856;
    private static final double XYZ_KAPPA = 903.3;

    private ColorMath() {}

    public static int setAlpha(int color, int alpha) {
        return setAlphaComponent(color, alpha);
    }

    public static int setAlphaComponent(int color, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (color & 0x00ffffff) | (a << 24);
    }

    public static int blendARGB(int color1, int color2, float ratio) {
        float inv = 1f - ratio;
        float a = Color.alpha(color1) * inv + Color.alpha(color2) * ratio;
        float r = Color.red(color1) * inv + Color.red(color2) * ratio;
        float g = Color.green(color1) * inv + Color.green(color2) * ratio;
        float b = Color.blue(color1) * inv + Color.blue(color2) * ratio;
        return Color.argb(Math.round(a), Math.round(r), Math.round(g), Math.round(b));
    }

    public static int compositeColors(int fg, int bg) {
        int bgA = Color.alpha(bg);
        int fgA = Color.alpha(fg);
        int a = 0xFF - (((0xFF - bgA) * (0xFF - fgA)) / 0xFF);
        int r = compositeChannel(Color.red(fg), fgA, Color.red(bg), bgA, a);
        int g = compositeChannel(Color.green(fg), fgA, Color.green(bg), bgA, a);
        int b = compositeChannel(Color.blue(fg), fgA, Color.blue(bg), bgA, a);
        return Color.argb(a, r, g, b);
    }

    private static int compositeChannel(int fgC, int fgA, int bgC, int bgA, int a) {
        if (a == 0) return 0;
        return ((0xFF * fgC * fgA) + (bgC * bgA * (0xFF - fgA))) / (a * 0xFF);
    }

    public static double calculateLuminance(int color) {
        double r = linearize(Color.red(color) / 255.0);
        double g = linearize(Color.green(color) / 255.0);
        double b = linearize(Color.blue(color) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double v) {
        return v < 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    public static double calculateContrast(int fg, int bg) {
        if (Color.alpha(fg) < 255) fg = compositeColors(fg, bg);
        double l1 = calculateLuminance(fg) + 0.05;
        double l2 = calculateLuminance(bg) + 0.05;
        return Math.max(l1, l2) / Math.min(l1, l2);
    }

    public static void colorToLAB(int color, double[] outLab) {
        double sr = linearize(Color.red(color) / 255.0);
        double sg = linearize(Color.green(color) / 255.0);
        double sb = linearize(Color.blue(color) / 255.0);
        double x = 100.0 * (sr * 0.4124 + sg * 0.3576 + sb * 0.1805);
        double y = 100.0 * (sr * 0.2126 + sg * 0.7152 + sb * 0.0722);
        double z = 100.0 * (sr * 0.0193 + sg * 0.1192 + sb * 0.9505);
        double fx = pivotXyz(x / XYZ_WHITE_REFERENCE_X);
        double fy = pivotXyz(y / XYZ_WHITE_REFERENCE_Y);
        double fz = pivotXyz(z / XYZ_WHITE_REFERENCE_Z);
        outLab[0] = Math.max(0.0, 116.0 * fy - 16.0);
        outLab[1] = 500.0 * (fx - fy);
        outLab[2] = 200.0 * (fy - fz);
    }

    private static double pivotXyz(double c) {
        return c > XYZ_EPSILON ? Math.pow(c, 1.0 / 3.0) : (XYZ_KAPPA * c + 16.0) / 116.0;
    }

    public static int LABToColor(double l, double a, double b) {
        double fy = (l + 16.0) / 116.0;
        double fx = a / 500.0 + fy;
        double fz = fy - b / 200.0;
        double tmp = Math.pow(fx, 3.0);
        double xr = tmp > XYZ_EPSILON ? tmp : (116.0 * fx - 16.0) / XYZ_KAPPA;
        double yr = l > XYZ_KAPPA * XYZ_EPSILON ? Math.pow(fy, 3.0) : l / XYZ_KAPPA;
        tmp = Math.pow(fz, 3.0);
        double zr = tmp > XYZ_EPSILON ? tmp : (116.0 * fz - 16.0) / XYZ_KAPPA;
        double x = xr * XYZ_WHITE_REFERENCE_X;
        double y = yr * XYZ_WHITE_REFERENCE_Y;
        double z = zr * XYZ_WHITE_REFERENCE_Z;
        double r = (x * 3.2406 + y * -1.5372 + z * -0.4986) / 100.0;
        double g = (x * -0.9689 + y * 1.8758 + z * 0.0415) / 100.0;
        double bl = (x * 0.0557 + y * -0.2040 + z * 1.0570) / 100.0;
        return Color.rgb(toSrgb(r), toSrgb(g), toSrgb(bl));
    }

    private static int toSrgb(double v) {
        double c = v > 0.0031308 ? 1.055 * Math.pow(v, 1.0 / 2.4) - 0.055 : 12.92 * v;
        int i = (int) Math.round(c * 255.0);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    public static void colorToHSL(int color, float[] outHsl) {
        float rf = Color.red(color) / 255f;
        float gf = Color.green(color) / 255f;
        float bf = Color.blue(color) / 255f;
        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;
        float h, s;
        float l = (max + min) / 2f;
        if (max == min) {
            h = s = 0f;
        } else {
            if (max == rf) h = ((gf - bf) / delta) % 6f;
            else if (max == gf) h = ((bf - rf) / delta) + 2f;
            else h = ((rf - gf) / delta) + 4f;
            s = delta / (1f - Math.abs(2f * l - 1f));
        }
        h = (h * 60f) % 360f;
        if (h < 0f) h += 360f;
        outHsl[0] = Compat.clamp(h, 0f, 360f);
        outHsl[1] = Compat.clamp(s, 0f, 1f);
        outHsl[2] = Compat.clamp(l, 0f, 1f);
    }

    public static int HSLToColor(float[] hsl) {
        float h = hsl[0], s = hsl[1], l = hsl[2];
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float m = l - 0.5f * c;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        int seg = (int) h / 60;
        float r = 0, g = 0, b = 0;
        switch (seg) {
            case 0: r = c + m; g = x + m; b = m; break;
            case 1: r = x + m; g = c + m; b = m; break;
            case 2: r = m; g = c + m; b = x + m; break;
            case 3: r = m; g = x + m; b = c + m; break;
            case 4: r = x + m; g = m; b = c + m; break;
            default: r = c + m; g = m; b = x + m; break;
        }
        return Color.rgb(
            Compat.clamp(Math.round(r * 255f), 0, 255),
            Compat.clamp(Math.round(g * 255f), 0, 255),
            Compat.clamp(Math.round(b * 255f), 0, 255)
        );
    }
}
