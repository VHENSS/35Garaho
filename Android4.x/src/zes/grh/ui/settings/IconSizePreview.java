package zes.grh.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.view.View;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Visuals;

/**
 * Live sample tile for icon & label size controls. It mirrors the 1x1 home-tile
 * sizing (icon scale, label reserve, label size and corner radius) so the icon
 * visibly grows, shrinks and re-centres while the sliders move.
 */
public class IconSizePreview extends View {
    private static final String SAMPLE_LABEL = "35Garaho";

    private final SharedPreferences prefs;
    private final Visuals visuals;
    private final float density;
    private final float scaled;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final RectF dest = new RectF();
    private final RectF zoom = new RectF();
    private final Path shape = new Path();
    private final Bitmap sample;

    private boolean labels = true;
    private float scale = 0.39f;
    private float labelSp = 15f;
    private float radius = 0f;
    private int ink = 0;
    private int surface = 0;
    private boolean uniform = false;
    private int iconShape = 0;
    private int iconCorner = 24;
    private int iconZoom = 100;

    public IconSizePreview(Context context, SharedPreferences prefs, Visuals visuals) {
        super(context);
        this.prefs = prefs;
        this.visuals = visuals;
        this.density = getResources().getDisplayMetrics().density;
        this.scaled = getResources().getDisplayMetrics().scaledDensity;
        this.sample = loadSampleBitmap(context);
        if (Build.VERSION.SDK_INT >= 11 && Build.VERSION.SDK_INT < 18) {
            Compat.setLayerTypeSoftware(this);
        }
        refresh();
    }

    private static Bitmap loadSampleBitmap(Context context) {
        try {
            Drawable d = Compat.getDrawable(context, R.drawable.ic_launcher);
            if (d == null) {
                try {
                    d = context.getApplicationInfo().loadIcon(context.getPackageManager());
                } catch (Throwable ignored) {}
            }
            if (d == null) return null;
            Drawable mutated = d.mutate();
            Bitmap bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            mutated.setBounds(0, 0, 192, 192);
            mutated.draw(new Canvas(bmp));
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Call after the visual settings changed (also from a slider's live callback). */
    public void refresh() {
        labels = visuals.getLabels();
        scale = visuals.getIconScale();
        labelSp = visuals.getLabelSp();
        radius = visuals.getRadius();
        ink = visuals.getInk();
        surface = visuals.getSurface();
        uniform = prefs.getBoolean("visual.uniform", false);
        iconShape = prefs.getInt("visual.shape", 0);
        iconCorner = prefs.getInt("visual.corner", 24);
        iconZoom = Compat.clamp(prefs.getInt("visual.zoom", 100), 50, 140);
        invalidate();
    }

    private float dp(int n) {
        return n * density;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float side = Math.max(1f, Math.min(Math.min(dp(96), h - dp(16)), w - dp(28)));
        float tileRadius = Math.min(radius, side * 0.5f);
        box.set((w - side) * 0.5f, (h - side) * 0.5f, (w + side) * 0.5f, (h + side) * 0.5f);
        paint.setColor(surface);
        c.drawRoundRect(box, tileRadius, tileRadius, paint);

        text.setTypeface(FontManager.current);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(ink);
        text.setTextSize(Math.min(side * 0.18f, labelSp * scaled));

        boolean hasLabel = labels;
        float gap = hasLabel ? Math.min(dp(7), side * 0.25f) : 0f;
        float reserve = hasLabel ? (text.descent() - text.ascent() + gap) : 0f;
        float iconSide = Math.min(side * scale, Math.max(1f, side * (hasLabel ? 0.91f : 1f) - reserve));
        float cx = box.centerX();
        float cy = box.centerY() - reserve * 0.5f;
        dest.set(cx - iconSide * 0.5f, cy - iconSide * 0.5f, cx + iconSide * 0.5f, cy + iconSide * 0.5f);

        if (sample != null) {
            float sidePx = dest.width();
            // Shadow parameters adjust live in the same panel; draw the same cached
            // soft silhouette the desktop uses before the icon (clipped or not).
            visuals.drawIconShadow(c, sample, dest);
            if (uniform) {
                shape.rewind();
                switch (iconShape) {
                    case 0:
                        shape.addOval(dest, Path.Direction.CW);
                        break;
                    case 1:
                        shape.addRect(dest, Path.Direction.CW);
                        break;
                    case 2:
                        shape.addRoundRect(dest, sidePx * 0.46f, sidePx * 0.46f, Path.Direction.CW);
                        break;
                    case 3:
                        shape.addRoundRect(dest, sidePx * 0.30f, sidePx * 0.30f, Path.Direction.CW);
                        break;
                    default: {
                        float r = sidePx * Compat.clamp(iconCorner, 0, 50) / 100f;
                        shape.addRoundRect(dest, r, r, Path.Direction.CW);
                        break;
                    }
                }
                c.save();
                try {
                    c.clipPath(shape);
                } catch (UnsupportedOperationException ignored) {}
                float z = sidePx * iconZoom / 100f;
                zoom.set(cx - z * 0.5f, cy - z * 0.5f, cx + z * 0.5f, cy + z * 0.5f);
                c.drawBitmap(sample, null, zoom, paint);
                c.restore();
            } else {
                c.drawBitmap(sample, null, dest, paint);
            }
        }

        if (hasLabel) {
            float maxWidth = side * 0.88f;
            float measured = text.measureText(SAMPLE_LABEL);
            if (measured > maxWidth && measured > 0f) {
                text.setTextSize(text.getTextSize() * (maxWidth / measured));
            }
            c.drawText(SAMPLE_LABEL, cx, dest.bottom + gap - text.ascent(), text);
        }
    }
}
