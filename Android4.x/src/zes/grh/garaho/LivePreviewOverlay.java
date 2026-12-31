package zes.grh.garaho;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;
import zes.grh.compat.ColorMath;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Hide-UI Live Full-Screen Preview Controller.
 */
public final class LivePreviewOverlay {
    public interface IntGetter { int get(); }
    public interface IntSetter { void set(int v); }
    public interface OnFinished { void onFinished(boolean committed); }

    public static final class PreviewParam {
        public final String label, unit;
        public final int min, max, step;
        public final IntGetter getter;
        public final IntSetter setter;
        public PreviewParam(String label, String unit, int min, int max, int step, IntGetter getter, IntSetter setter) {
            this.label = label; this.unit = unit; this.min = min; this.max = max;
            this.step = step; this.getter = getter; this.setter = setter;
        }
    }

    private final Activity activity;
    private final ViewGroup container;
    private final List<PreviewParam> items;
    private final int accentColor;
    private final OnFinished onFinished;
    private final int[] initialValues;

    private int activeIdx = 0;
    private String numericBuf = "";
    private FrameLayout overlayView;
    private TextView badgeTv;

    public LivePreviewOverlay(Activity activity, ViewGroup container, List<PreviewParam> items,
                              int accentColor, OnFinished onFinished) {
        this.activity = activity; this.container = container; this.items = items;
        this.accentColor = accentColor; this.onFinished = onFinished;
        this.initialValues = new int[items.size()];
        for (int i = 0; i < items.size(); i++) initialValues[i] = items.get(i).getter.get();
    }

    public boolean isActive() { return overlayView != null; }

    public void start() {
        if (items.isEmpty() || overlayView != null) return;
        float d = activity.getResources().getDisplayMetrics().density;
        FrameLayout host = new FrameLayout(activity);
        TextView badge = new TextView(activity);
        badge.setTextSize(12f);
        badge.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        badge.setTextColor(Color.WHITE);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(Math.round(10 * d), Math.round(6 * d), Math.round(10 * d), Math.round(6 * d));
        badge.setBackgroundColor(ColorMath.setAlpha(0xFF0F172A, 210));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = Math.round(46 * d);
        host.addView(badge, lp);
        container.addView(host, new ViewGroup.LayoutParams(-1, -1));
        overlayView = host;
        badgeTv = badge;
        refreshBadge();
    }

    public boolean handleKeyDown(GarahoKey key, int repeatCount) {
        if (!isActive()) return false;
        PreviewParam cur = items.get(activeIdx);
        int mult = repeatCount > 10 ? 5 : (repeatCount > 4 ? 2 : 1);
        if (key == GarahoKey.DPAD_LEFT) {
            numericBuf = "";
            cur.setter.set(clamp(cur.getter.get() - cur.step * mult, cur.min, cur.max));
            refreshBadge(); return true;
        }
        if (key == GarahoKey.DPAD_RIGHT) {
            numericBuf = "";
            cur.setter.set(clamp(cur.getter.get() + cur.step * mult, cur.min, cur.max));
            refreshBadge(); return true;
        }
        if (key == GarahoKey.DPAD_UP) {
            numericBuf = "";
            activeIdx = (activeIdx - 1 + items.size()) % items.size();
            refreshBadge(); return true;
        }
        if (key == GarahoKey.DPAD_DOWN) {
            numericBuf = "";
            activeIdx = (activeIdx + 1) % items.size();
            refreshBadge(); return true;
        }
        if (key.isDigit()) {
            numericBuf = (numericBuf + key.digitValue());
            if (numericBuf.length() > 4) numericBuf = numericBuf.substring(numericBuf.length() - 4);
            try {
                int v = Integer.parseInt(numericBuf);
                cur.setter.set(clamp(v, cur.min, cur.max));
            } catch (Throwable ignored) {}
            refreshBadge(); return true;
        }
        if (key == GarahoKey.OK) {
            close(true); return true;
        }
        if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
            for (int i = 0; i < items.size(); i++) items.get(i).setter.set(initialValues[i]);
            close(false); return true;
        }
        return true; // Block dialing / app launches while in Live Preview!
    }

    private void refreshBadge() {
        if (badgeTv == null) return;
        PreviewParam cur = items.get(activeIdx);
        badgeTv.setText(cur.label + ": " + cur.getter.get() + cur.unit + "   [◀ ▶ | ▲ ▼ | OK Save | Back Revert]");
    }

    private void close(boolean committed) {
        if (overlayView != null) {
            container.removeView(overlayView);
            overlayView = null;
            badgeTv = null;
        }
        if (onFinished != null) onFinished.onFinished(committed);
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
