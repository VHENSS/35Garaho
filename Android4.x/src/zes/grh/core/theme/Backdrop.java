package zes.grh.core.theme;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import java.io.File;
import zes.grh.compat.Compat;
import zes.grh.core.icon.IconStore;

/** Pre-rendered backdrop wallpaper and optional frosted blur layer for glass surfaces. */
public final class Backdrop {
    public final Bitmap wall;
    public final Bitmap blurred;

    public Backdrop(Bitmap wall, Bitmap blurred) {
        this.wall = wall;
        this.blurred = blurred;
    }

    public static File image(Context context) {
        return image(context, false);
    }

    public static File image(Context context, boolean dynamic) {
        return new File(context.getFilesDir(), dynamic ? "dynamic-wall.png" : "wall.png");
    }

    public static Backdrop create(Context context, Material m, int width, int height) {
        if (width <= 0 || height <= 0 || m == null) return new Backdrop(null, null);

        // System wallpapers stay behind FLAG_SHOW_WALLPAPER. Context.getWallpaper() is API 1,
        // so on API<=4 we can still generate the frosted glass layer from the legacy drawable
        // while keeping wall == null so the system wallpaper stays visible behind.
        if (m.source == 1) {
            if (!m.blur || context == null) {
                return new Backdrop(null, null);
            }
            return createBlurredSystemWallpaper(context, m, width, height);
        }

        Bitmap src = null;
        if (m.source == 2 && context != null) {
            File file = image(context, m.palette != null);
            if (file.exists()) {
                src = IconStore.sampled(Compat.LOW_RAM ? 1024 : 2048, file);
            }
        }
        if (src == null && !m.glass) return new Backdrop(null, null);

        int maxDim = Math.max(width, height);
        int limit = Compat.LOW_RAM
                ? 640
                : (Runtime.getRuntime().maxMemory() < (100L << 20) ? 1100 : 1890);
        float down = Math.min(1f, (src == null ? 480f : (float) limit) / (float) maxDim);
        int w = Math.max(1, Math.round(width * down));
        int h = Math.max(1, Math.round(height * down));

        Bitmap wall;
        try {
            wall = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            if (src != null && !src.isRecycled()) src.recycle();
            return new Backdrop(null, null);
        }

        Canvas c = new Canvas(wall);
        c.drawColor(m.base);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (src == null) {
            int start = m.dark ? Material.rgb(0x222B36) : Material.rgb(0xEFF2F4);
            int end = m.dark ? Material.rgb(0x0D131A) : Material.rgb(0xC3D2DC);
            paint.setShader(new LinearGradient(0f, 0f, (float) w, (float) h, start, end, Shader.TileMode.CLAMP));
            c.drawPaint(paint);
            paint.setShader(new RadialGradient(
                    0.35f * w, 0.5f * h, 0.6f * w,
                    m.dark ? 0x1CFFFFFF : 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawPaint(paint);
        } else {
            float ratio = Math.max((float) w / (float) src.getWidth(), (float) h / (float) src.getHeight());
            float left = (w - src.getWidth() * ratio) * 0.5f;
            float top = (h - src.getHeight() * ratio) * 0.5f;
            c.drawBitmap(src, null, new RectF(left, top, w - left, h - top), paint);
            if (!src.isRecycled()) src.recycle();
            // Dark mode tones down a custom background before it is blurred for glass.
            // Dynamic palettes already apply their own night wallpaperTint at draw time.
            if (m.dark && m.palette == null) c.drawColor(0x8C000000);
        }

        if (!m.blur) return new Backdrop(wall, null);
        Bitmap frost = buildFrost(wall, m, width, height);
        return new Backdrop(wall, frost);
    }

    private static Backdrop createBlurredSystemWallpaper(Context context, Material m, int width, int height) {
        try {
            Drawable sys = Compat.getWallpaperDrawable(context);
            if (sys == null) return new Backdrop(null, null);

            int maxDim = Math.max(width, height);
            float factor = blurFactor(maxDim);
            int smallW = Math.max(1, Math.round(width * factor));
            int smallH = Math.max(1, Math.round(height * factor));

            Bitmap base = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888);
            try {
                Canvas bc = new Canvas(base);
                bc.drawColor(m.base);
                if (sys instanceof BitmapDrawable) {
                    Bitmap b = ((BitmapDrawable) sys).getBitmap();
                    if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
                        float ratio = Math.max((float) smallW / (float) b.getWidth(), (float) smallH / (float) b.getHeight());
                        float left = (smallW - b.getWidth() * ratio) * 0.5f;
                        float top = (smallH - b.getHeight() * ratio) * 0.5f;
                        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                        bc.drawBitmap(b, null, new RectF(left, top, smallW - left, smallH - top), p);
                    } else {
                        sys.setBounds(0, 0, smallW, smallH);
                        sys.draw(bc);
                    }
                } else {
                    int iw = sys.getIntrinsicWidth();
                    int ih = sys.getIntrinsicHeight();
                    if (iw > 0 && ih > 0) {
                        float ratio = Math.max((float) smallW / (float) iw, (float) smallH / (float) ih);
                        int dw = Math.max(1, Math.round(iw * ratio));
                        int dh = Math.max(1, Math.round(ih * ratio));
                        int left = (smallW - dw) / 2;
                        int top = (smallH - dh) / 2;
                        sys.setBounds(left, top, left + dw, top + dh);
                    } else {
                        sys.setBounds(0, 0, smallW, smallH);
                    }
                    sys.draw(bc);
                }
                if (m.dark && m.palette == null) bc.drawColor(0x8C000000);
                Bitmap frost = buildFrost(base, m, width, height);
                return new Backdrop(null, frost);
            } finally {
                if (!base.isRecycled()) base.recycle();
            }
        } catch (OutOfMemoryError e) {
            return new Backdrop(null, null);
        } catch (Throwable t) {
            return new Backdrop(null, null);
        }
    }

    private static float blurFactor(int maxDim) {
        int maxBlurDim = Compat.LOW_RAM ? 256 : 520;
        float scaleCap = 1f / (float) Math.max(1, Compat.MAX_BLUR_SCALE);
        return Math.min(scaleCap, Math.min(1f, (float) maxBlurDim / (float) maxDim));
    }

    private static Bitmap buildFrost(Bitmap source, Material m, int width, int height) {
        int maxDim = Math.max(width, height);
        float factor = blurFactor(maxDim);
        int smallW = Math.max(1, Math.round(width * factor));
        int smallH = Math.max(1, Math.round(height * factor));
        Bitmap frost = null;
        try {
            frost = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(m.saturation / 100f);
            paint.setColorFilter(new ColorMatrixColorFilter(cm));
            new Canvas(frost).drawBitmap(source, null, new Rect(0, 0, smallW, smallH), paint);
            int[] pixels = new int[smallW * smallH];
            frost.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH);
            int radius = Compat.clamp(Math.round(m.blurRadius * factor), 0, 128);
            FastBlur.apply(pixels, smallW, smallH, radius);
            frost.setPixels(pixels, 0, smallW, 0, 0, smallW, smallH);
            return frost;
        } catch (OutOfMemoryError e) {
            if (frost != null && !frost.isRecycled()) frost.recycle();
            return null;
        }
    }
}
