package zes.grh.core.theme;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/**
 * Samples the live system wallpaper's average luminance so Modern's Auto text ink stays
 * readable: dark ink on a light wallpaper, light ink on a dark wallpaper.
 *
 * <p>API 8-safe and API 1-only: the wallpaper is read through
 * {@link Compat#getWallpaperDrawable(Context)} (Context.getWallpaper(), API 1),
 * downsampled onto a 16x16 ARGB_8888 bitmap and measured with
 * {@link ColorMath#calculateLuminance(int)}. No WallpaperManager, no palette API, no
 * full-size copy. The result is cached per application Context and invalidated by
 * {@link Visuals} when ACTION_WALLPAPER_CHANGED arrives.</p>
 *
 * <p>Safe fallback: when the wallpaper cannot be read (live wallpaper / OEM restriction /
 * OOM) the sample reports <b>light</b>, so Modern gets dark ink on the legacy light-grey
 * default instead of invisible white text.</p>
 */
public final class ModernWallpaperTone {
    /** Sample grid edge; 256 pixels is enough for an average and cheap on low-RAM devices. */
    private static final int SAMPLE = 16;
    /** Average relative luminance at/above which the wallpaper counts as light. */
    public static final double LIGHT_THRESHOLD = TextColorPolicy.MODERN_LIGHT_LUMINANCE;

    private static Context cachedContext;
    private static boolean cachedKnown;
    private static boolean cachedLight = true;

    private ModernWallpaperTone() {}

    /** Forget the cached sample (called when the system wallpaper changes). */
    public static void invalidate() {
        cachedContext = null;
        cachedKnown = false;
    }

    /**
     * True when the system wallpaper is light (average luminance >= {@link #LIGHT_THRESHOLD}).
     * Unknown / unreadable wallpapers return true: dark ink is the safe default.
     */
    public static boolean isLight(Context context) {
        if (context == null) return true;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        if (cachedKnown && cachedContext == app) return cachedLight;
        boolean light = sample(app);
        cachedContext = app;
        cachedLight = light;
        cachedKnown = true;
        return light;
    }

    /** Pure threshold helper (also used by the JVM tests through TextColorPolicy). */
    public static boolean isLightLuminance(double averageLuminance) {
        return TextColorPolicy.isLightWallpaper(averageLuminance);
    }

    private static boolean sample(Context context) {
        Bitmap bmp = null;
        try {
            Drawable d = Compat.getWallpaperDrawable(context);
            if (d == null) return true;
            bmp = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, SAMPLE, SAMPLE);
            d.draw(c);
            int[] pixels = new int[SAMPLE * SAMPLE];
            bmp.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE);
            double sum = 0d;
            int count = 0;
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                if ((p >>> 24) < 128) continue;
                sum += ColorMath.calculateLuminance(p);
                count++;
            }
            if (count == 0) return true;
            return isLightLuminance(sum / count);
        } catch (Throwable ignored) {
            return true; // safe: dark ink on the legacy light default
        } finally {
            if (bmp != null) {
                try { bmp.recycle(); } catch (Throwable ignored) {}
            }
        }
    }
}
