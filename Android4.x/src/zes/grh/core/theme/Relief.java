package zes.grh.core.theme;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/** Cache pre-rendered soft masks by physical tile size. Each asset includes its penumbra. */
public final class Relief {
    private final int width;
    private final int height;
    private final float pad;
    public final Bitmap up;
    public final Bitmap down;

    public Relief(int width, int height, float pad, Bitmap up, Bitmap down) {
        this.width = width;
        this.height = height;
        this.pad = pad;
        this.up = up;
        this.down = down;
    }

    public boolean fits(int w, int h) {
        return Math.abs(width - w) <= 1 && Math.abs(height - h) <= 1;
    }

    /** Zero-allocation draw pass using caller-provided RectF and Paint. */
    public void draw(Canvas c, RectF src, boolean pressed, RectF dest, Paint paint) {
        Bitmap bmp = pressed ? down : up;
        if (bmp == null || bmp.isRecycled()) return;
        dest.set(src);
        dest.inset(-pad, -pad);
        c.drawBitmap(bmp, null, dest, paint);
    }

    public static Relief create(Material m, int w, int h) {
        if (m == null || w <= 0 || h <= 0) return null;
        try {
            boolean glass = m.glass;
            float soft = glass ? m.dp * 7f : m.soft;
            float distance = glass ? m.dp * 4.5f : m.offset;
            float pad = (float) Math.ceil(distance + 2.4f * soft * (glass ? 1f : Math.max(1f, m.gloss)) + 1f);
            float maxCap = Compat.LOW_RAM ? 256f : 448f;
            float scale = Math.min(1f, maxCap / (Math.max(w, h) + 2f * pad));
            double angleRad = Math.toRadians((double) m.angle);
            // Degrees clockwise from up. The light source at 315 deg casts a southeast shadow.
            float x = glass ? 0f : (float) (-Math.sin(angleRad) * distance * scale);
            float y = glass ? (distance * scale) : (float) (Math.cos(angleRad) * distance * scale);
            RectF bounds = new RectF(pad * scale, pad * scale, (pad + w) * scale, (pad + h) * scale);
            float radius = m.round((float) w, (float) h) * scale;

            int high;
            if (m.dark && m.neo == 9) {
                high = ColorMath.blendARGB(m.face, Color.WHITE, 0.20f);
            } else {
                switch (m.neo) {
                    case 2:
                        high = Material.rgb(0x41454D);
                        break;
                    case 4:
                    case 5:
                        high = Color.TRANSPARENT;
                        break;
                    case 6:
                        high = Material.rgb(0x25282E);
                        break;
                    case 7:
                    case 8:
                        high = 0x16ffffff;
                        break;
                    case 9:
                        high = ColorMath.blendARGB(m.face, Color.WHITE, 0.54f);
                        break;
                    default:
                        high = Color.WHITE;
                        break;
                }
            }

            int low;
            if (m.dark && m.neo == 9) {
                low = ColorMath.blendARGB(m.face, Color.BLACK, 0.55f);
            } else {
                switch (m.neo) {
                    case 0:
                        low = Material.rgb(0xB5BECF);
                        break;
                    case 1:
                        low = Material.rgb(0x979FAC);
                        break;
                    case 2:
                        low = Material.rgb(0x121519);
                        break;
                    case 3:
                        low = Material.rgb(0xD5D9E0);
                        break;
                    case 4:
                        low = 0x554D5874;
                        break;
                    case 5:
                        low = 0x38617488;
                        break;
                    case 9:
                        low = ColorMath.blendARGB(m.face, Material.rgb(0x101520), 0.24f);
                        break;
                    default:
                        low = Color.BLACK;
                        break;
                }
            }

            int bright = strength(high, m.gloss, Color.WHITE);
            int shade = strength(low, m.shadow, Color.BLACK);
            Bitmap up = render(m, w, h, pad, scale, glass, soft, x, y, bounds, radius, bright, shade, false);
            Bitmap down = glass ? up : render(m, w, h, pad, scale, glass, soft, x, y, bounds, radius, bright, shade, true);
            return new Relief(w, h, pad, up, down);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private static int strength(int color, float level, int target) {
        if (level <= 1f) {
            return ColorMath.setAlphaComponent(color, Math.round(Color.alpha(color) * level));
        }
        return ColorMath.blendARGB(color, target, (level - 1f) * 0.60f);
    }

    private static Bitmap render(
            Material m, int w, int h, float pad, float scale, boolean glass, float soft,
            float x, float y, RectF bounds, float radius, int bright, int shade, boolean pressed) {
        int bmpW = Math.max(1, (int) Math.ceil((w + 2f * pad) * scale));
        int bmpH = Math.max(1, (int) Math.ceil((h + 2f * pad) * scale));
        Bitmap bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        if (glass) {
            drawEdge(c, bmp, p, bounds, radius, scale, 0x403B5062, x, y, false, 1f, soft);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            c.drawRoundRect(bounds, radius, radius, p);
            return bmp;
        }

        if (!pressed) {
            drawEdge(c, bmp, p, bounds, radius, scale, bright, -x, -y, false, 1f, soft * Math.max(1f, m.gloss));
            drawEdge(c, bmp, p, bounds, radius, scale, shade, x, y, false, 1f, soft);
        }
        p.setColor(m.face);
        c.drawRoundRect(bounds, radius, radius, p);

        if (pressed) {
            int pressBright = (m.neo >= 7 && m.neo <= 8) ? strength(0x31FFFFFF, m.gloss, Color.WHITE) : bright;
            drawEdge(c, bmp, p, bounds, radius, scale, pressBright, -x, -y, true, m.press, soft);
            drawEdge(c, bmp, p, bounds, radius, scale, shade, x, y, true, m.press, soft);
        } else if (m.neo == 4) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(0.8f * m.dp * scale);
            p.setColor(strength(Material.rgb(0xECEEF2), m.gloss, Material.rgb(0xBEC6D6)));
            c.drawRoundRect(bounds, radius, radius, p);
        } else if (m.neo == 5) {
            drawEdge(c, bmp, p, bounds, radius, scale,
                    strength(0x29A5B2C8, m.shadow, 0x66738698), x * 0.33f, y * 0.33f, true, 1f, m.dp * 3f);
            drawEdge(c, bmp, p, bounds, radius, scale,
                    strength(0x1D94A0B5, m.gloss, 0x558996AA), -x * 0.2f, -y * 0.2f, true, 1f, m.dp * 1.5f);
        } else if (m.neo == 7 || m.neo == 8) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(0.75f, 0.8f * m.dp * scale));
            float dx = (m.neo == 8) ? 0f : x;
            float dy = (m.neo == 8 || (x == 0f && y == 0f)) ? 1f : y;
            float span = (float) (0.5f * Math.min(w, h) * scale / Math.hypot(dx, dy));
            p.setShader(new LinearGradient(
                    bounds.centerX() - dx * span, bounds.centerY() - dy * span,
                    bounds.centerX() + dx * span, bounds.centerY() + dy * span,
                    strength(0x1affffff, m.gloss, 0x70ffffff), 0x00ffffff, Shader.TileMode.CLAMP));
            c.drawRoundRect(bounds, radius, radius, p);
        }
        return bmp;
    }

    private static void drawEdge(
            Canvas c, Bitmap bmp, Paint p, RectF bounds, float radius, float scale,
            int col, float dx, float dy, boolean inner, float level, float softness) {
        if (Color.alpha(col) == 0 || level == 0f) return;
        float blur = softness * scale;
        p.setColor(col);
        p.setAlpha(Compat.clamp(Math.round(p.getAlpha() * level), 0, 255));
        if (blur >= 0.01f) p.setMaskFilter(new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL));
        if (inner) {
            Path inverse = new Path();
            inverse.setFillType(Path.FillType.EVEN_ODD);
            inverse.addRect(-bmp.getWidth(), -bmp.getHeight(), bmp.getWidth() * 2f, bmp.getHeight() * 2f, Path.Direction.CW);
            inverse.addRoundRect(bounds, radius, radius, Path.Direction.CW);
            Path clip = new Path();
            clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.translate(dx, dy);
            c.drawPath(inverse, p);
            c.restore();
        } else {
            c.save();
            c.translate(dx, dy);
            c.drawRoundRect(bounds, radius, radius, p);
            c.restore();
        }
        p.setMaskFilter(null);
    }
}
