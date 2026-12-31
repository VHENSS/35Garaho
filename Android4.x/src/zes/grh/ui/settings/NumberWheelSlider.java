package zes.grh.ui.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;

/**
 * Drum-style vertical number picker: the value lives inside the thumb, and
 * dragging up increases it. No text field is ever shown. Values snap to steps.
 */
public class NumberWheelSlider extends View {
    public interface OnValueChangeListener {
        void onChange(int value);
    }

    private final String label;
    private final int low;
    private final int high;
    private final OnValueChangeListener onChange;
    private final float density;
    private final float scaled;

    private int value;
    private String valueText;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics numberFm = new Paint.FontMetrics();
    private final RectF box = new RectF();
    private final RectF trackRect = new RectF();
    private boolean dragging = false;

    public NumberWheelSlider(
        Context context,
        String label,
        int initial,
        int accent,
        int ink,
        OnValueChangeListener onChange
    ) {
        this(context, label, initial, 1, 16, accent, ink, onChange);
    }

    public NumberWheelSlider(
        Context context,
        String label,
        int initial,
        int low,
        int high,
        int accent,
        int ink,
        OnValueChangeListener onChange
    ) {
        super(context);
        this.label = label != null ? label : "";
        this.low = low;
        this.high = high;
        this.onChange = onChange;
        this.density = getResources().getDisplayMetrics().density;
        this.scaled = getResources().getDisplayMetrics().scaledDensity;
        this.value = Compat.clamp(initial, low, high);
        this.valueText = Integer.toString(this.value);

        track.setColor(ColorMath.setAlphaComponent(ink, 30));
        knob.setColor(accent);

        labelPaint.setColor(ink);
        labelPaint.setTextSize(14f * scaled);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTypeface(FontManager.current);

        numberPaint.setColor(ColorMath.calculateLuminance(accent) > 0.55 ? 0xFF15171A : 0xFFFFFFFF);
        numberPaint.setTextSize(29f * scaled);
        numberPaint.setTextAlign(Paint.Align.CENTER);
        numberPaint.setTypeface(FontManager.current);
        numberPaint.setFakeBoldText(true);

        tickPaint.setColor(ColorMath.setAlphaComponent(ink, 42));
        tickPaint.setStrokeWidth(density);

        setFocusable(true);
        setContentDescription(this.label);
    }

    public int getValue() {
        return value;
    }

    /** Programmatic sync (presets, reset) must not invoke onChange again. */
    public void setValue(int v) {
        int n = Compat.clamp(v, low, high);
        if (n != value) {
            value = n;
            valueText = Integer.toString(n);
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float cx = getWidth() * 0.5f;
        float base = (labelPaint.ascent() + labelPaint.descent()) * 0.5f;
        c.drawText(label, cx, 22f * density - base, labelPaint);

        float top = 56f * density;
        float bottom = Math.max(top + density, getHeight() - 28f * density);
        float trackHalf = 7f * density;
        Compat.drawRoundRect(
            c, trackRect,
            cx - trackHalf, 40f * density, cx + trackHalf, getHeight() - 8f * density,
            trackHalf, trackHalf, track
        );

        // Small ticks for every selectable value make the wheel legible without a text box.
        int steps = Math.max(1, high - low);
        float span = bottom - top;
        float tickGap = 5f * density;
        for (int i = 0; i <= steps; i++) {
            float y = bottom - ((float) i / (float) steps) * span;
            float len = (i % 2 == 0) ? 10f * density : 6f * density;
            c.drawLine(cx - trackHalf - tickGap - len, y, cx - trackHalf - tickGap, y, tickPaint);
            c.drawLine(cx + trackHalf + tickGap, y, cx + trackHalf + tickGap + len, y, tickPaint);
        }

        float fraction = (float) (value - low) / (float) steps;
        float cy = bottom - fraction * span;
        float halfW = 37f * density;
        float halfH = 21f * density;
        box.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH);
        c.drawRoundRect(box, halfH, halfH, knob);
        numberPaint.getFontMetrics(numberFm);
        c.drawText(valueText, cx, cy - (numberFm.ascent + numberFm.descent) * 0.5f, numberPaint);
    }

    private void update(float y) {
        float top = 56f * density;
        float bottom = Math.max(top + density, getHeight() - 28f * density);
        float span = Math.max(1f, bottom - top);
        float fraction = Compat.clamp(1f - (y - top) / span, 0f, 1f);
        int n = Compat.clamp(Math.round(low + fraction * (high - low)), low, high);
        if (n != value) {
            value = n;
            valueText = Integer.toString(n);
            invalidate();
            if (onChange != null) {
                onChange.onChange(n);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = Compat.getActionMasked(event);
        ViewParent p = getParent();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                update(event.getY());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) {
                    update(event.getY());
                    return true;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    dragging = false;
                    update(event.getY());
                    performClick();
                    if (p != null) p.requestDisallowInterceptTouchEvent(false);
                    return true;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    dragging = false;
                    if (p != null) p.requestDisallowInterceptTouchEvent(false);
                }
                return true;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
