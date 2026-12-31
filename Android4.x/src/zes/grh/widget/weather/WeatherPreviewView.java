package zes.grh.widget.weather;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.view.View;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.compat.ColorMath;
import zes.grh.core.theme.FontManager;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetSize;
import zes.grh.widget.weather.WeatherModels.Report;

/**
 * Small in-dialog preview of the weather tile for the currently selected size
 * preset. It paints with the real WeatherRenderer on the cached report (or the
 * same empty state as the tile), so switching size or layout is visible before
 * Save. Cancel discards the draft; the tile itself is only rewritten on Save.
 */
public final class WeatherPreviewView extends View {
    private final int ink;
    private final int accent;
    private final float density;
    private final WeatherRenderer renderer;
    private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private WidgetSize size = WidgetSize.X4X2;
    private WidgetLayoutMode mode = WidgetLayoutMode.GRID;

    public WeatherPreviewView(Activity activity, int ink, int accent, Report report) {
        super(activity);
        this.ink = ink;
        this.accent = accent;
        this.density = activity.getResources().getDisplayMetrics().density;
        this.renderer = new WeatherRenderer(activity);
        if (Build.VERSION.SDK_INT < 18) {
            Compat.setLayerTypeSoftware(this);
        }
        if (report == null) renderer.update(null, R.string.wx_tap);
        else renderer.update(report, 0);
        card.setColor(ColorMath.setAlphaComponent(ink, 16));
    }

    public void show(WidgetSize size, WidgetLayoutMode mode) {
        if (this.size == size && this.mode == mode) return;
        this.size = size;
        this.mode = mode;
        renderer.layout = mode;
        requestLayout();
        invalidate();
    }

    private int dp(int value) {
        return (int) (value * density);
    }

    private int tileWidth(int available) {
        int cap = Math.min(available, dp(300));
        if (size == WidgetSize.X2X2) return Math.min(cap, dp(150));
        if (size == WidgetSize.X4X4) return Math.min(cap, dp(230));
        return cap;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int available = MeasureSpec.getSize(widthMeasureSpec);
        int tileW = Math.max(1, tileWidth(available));
        int tileH = (size == WidgetSize.X4X2) ? (tileW / 2) : tileW;
        setMeasuredDimension(available, tileH + dp(12));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float viewW = getWidth();
        float viewH = getHeight();
        if (viewW < 2f || viewH < 2f) return;
        float tileW = tileWidth(getWidth());
        float tileH = (size == WidgetSize.X4X2) ? (tileW * 0.5f) : tileW;
        float left = (viewW - tileW) * 0.5f;
        float top = (viewH - tileH) * 0.5f;
        rect.set(left, top, left + tileW, top + tileH);
        float radius = dp(16);
        clip.rewind();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(rect, card);
        canvas.translate(left, top);
        renderer.draw(canvas, tileW, tileH, ink, accent, FontManager.current, size == WidgetSize.X4X4);
        canvas.restoreToCount(save);
    }
}
