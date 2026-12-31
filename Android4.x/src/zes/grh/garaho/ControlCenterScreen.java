package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import zes.grh.compat.ColorMath;
import zes.grh.core.anim.PanelMotion;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Built-in Full-Screen Keypad Control Center.
 * 12 real-state items; uses reflection for Bluetooth/DND/Airplane; gracefully jumps to System Settings
 * on permission/API restriction and NEVER fakes toggle states.
 */
public final class ControlCenterScreen {
    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final Runnable onDismiss;

    private int selIdx = 0;
    private boolean sawDown = false;
    private final List<TextView> rows = new ArrayList<TextView>();
    private TextView statusTv;
    private ScrollView ccScroll;

    public ControlCenterScreen(Activity activity, GarahoKey.KeyConfig keyConfig,
                               int surfaceColor, int inkColor, int accentColor, Runnable onDismiss) {
        this.activity = activity; this.keyConfig = keyConfig;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor;
        this.onDismiss = onDismiss;
    }

    private AudioManager audio() { return (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE); }

    private WifiManager wifi() {
        return (WifiManager) activity.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    private boolean isWifiOn() {
        try { WifiManager w = wifi(); return w != null && w.isWifiEnabled(); } catch (Throwable e) { return false; }
    }

    private boolean isBtOn() {
        try {
            Class<?> cls = Class.forName("android.bluetooth.BluetoothAdapter");
            Method def = cls.getMethod("getDefaultAdapter");
            Object adapter = def.invoke(null);
            if (adapter == null) return false;
            return Boolean.TRUE.equals(cls.getMethod("isEnabled").invoke(adapter));
        } catch (Throwable e) { return false; }
    }

    private boolean isAirplaneOn() {
        try {
            return Settings.System.getInt(activity.getContentResolver(), Settings.System.AIRPLANE_MODE_ON, 0) != 0;
        } catch (Throwable e) { return false; }
    }

    private int brightnessPct() {
        try {
            int raw = Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
            return Math.max(0, Math.min(100, raw * 100 / 255));
        } catch (Throwable e) { return 50; }
    }

    private boolean isAutoBright() {
        try {
            return Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1;
        } catch (Throwable e) { return false; }
    }

    private int mediaVolPct() {
        AudioManager am = audio();
        if (am == null) return 0;
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max;
    }

    private int ringerMode() {
        AudioManager am = audio();
        return am != null ? am.getRingerMode() : AudioManager.RINGER_MODE_NORMAL;
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final int p8 = Math.round(8 * d);
        final SharedPreferences prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE);
        final View[] motionBody = new View[1];
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override
            public void dismiss() {
                View body = motionBody[0];
                if (body != null && PanelMotion.isExiting(body)) return;
                if (body != null && PanelMotion.exit(body, prefs, new Runnable() {
                    @Override public void run() { dismissNow(); }
                })) return;
                super.dismiss();
            }
            void dismissNow() { super.dismiss(); }
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (motionBody[0] != null && PanelMotion.isExiting(motionBody[0])) return true;
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP) { selIdx = (selIdx - 1 + 12) % 12; refreshUi(); return true; }
                    if (key == GarahoKey.DPAD_DOWN) { selIdx = (selIdx + 1) % 12; refreshUi(); return true; }
                    if (key == GarahoKey.DPAD_LEFT) { stepItem(selIdx, -1); return true; }
                    if (key == GarahoKey.DPAD_RIGHT) { stepItem(selIdx, 1); return true; }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    if (key == GarahoKey.SOFT_LEFT_BOTTOM) { openSystemSettings(selIdx); return true; }
                    if (key == GarahoKey.OK) return true;
                    int gi = key.grid3x4Index();
                    if (gi >= 0 && gi < 12) { selIdx = gi; toggleItem(gi); return true; }
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    toggleItem(selIdx); return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);

        TextView title = new TextView(activity);
        title.setText("Control Center / 控制中心");
        title.setTextSize(15.5f); title.setTextColor(accentColor);
        title.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        title.setPadding(p8, p8, p8, Math.round(4 * d));

        statusTv = new TextView(activity);
        statusTv.setTextSize(11f); statusTv.setTextColor(ColorMath.setAlpha(inkColor, 180));
        statusTv.setTypeface(FontManager.current);
        statusTv.setPadding(p8, 0, p8, p8);

        // Sliding body: everything above the fixed softkey bar (PanelMotion moves only this).
        LinearLayout motion = new LinearLayout(activity);
        motion.setOrientation(LinearLayout.VERTICAL);
        motion.addView(title);
        motion.addView(statusTv);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        rows.clear();
        for (int i = 0; i < 12; i++) {
            final int idx = i;
            TextView tv = new TextView(activity);
            tv.setTextSize(13f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
            tv.setPadding(p8, Math.round(7 * d), p8, Math.round(7 * d));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selIdx = idx; toggleItem(idx); }
            });
            rows.add(tv);
            list.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        CueScrollView sv = new CueScrollView(activity, inkColor, d);
        ccScroll = sv;
        sv.addView(list, new ViewGroup.LayoutParams(-1, -2));
        motion.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(motion, new LinearLayout.LayoutParams(-1, 0, 1f));
        motionBody[0] = motion;

        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "Sys Set", "Toggle", "", "Back");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dIf) { if (onDismiss != null) onDismiss.run(); }
        });
        refreshUi();
        dlg.show();
        PanelMotion.enter(motionBody[0], prefs);
    }

    private void toggleItem(int i) {
        switch (i) {
            case 0: // Wi-Fi
                try {
                    WifiManager w = wifi();
                    if (w != null && !w.setWifiEnabled(!w.isWifiEnabled())) openSystemSettings(0);
                } catch (Throwable e) { openSystemSettings(0); }
                break;
            case 1: // Bluetooth
                try {
                    Class<?> cls = Class.forName("android.bluetooth.BluetoothAdapter");
                    Object ad = cls.getMethod("getDefaultAdapter").invoke(null);
                    if (ad != null) {
                        boolean on = Boolean.TRUE.equals(cls.getMethod("isEnabled").invoke(ad));
                        cls.getMethod(on ? "disable" : "enable").invoke(ad);
                    } else openSystemSettings(1);
                } catch (Throwable e) { openSystemSettings(1); }
                break;
            case 2: openSystemSettings(2); break; // Airplane (system protected)
            case 3: setRinger(AudioManager.RINGER_MODE_SILENT); break;
            case 4: setRinger(AudioManager.RINGER_MODE_VIBRATE); break;
            case 5: setRinger(AudioManager.RINGER_MODE_NORMAL); break;
            case 6: openSystemSettings(6); break; // DND / Sound
            case 7: stepItem(7, 1); break; // Brightness
            case 8: // Auto Brightness
                try {
                    int next = isAutoBright() ? 0 : 1;
                    Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, next);
                } catch (Throwable e) { openSystemSettings(8); }
                break;
            case 9: stepItem(9, 1); break; // Media Vol
            case 10: openSystemSettings(10); break;
            case 11: openSystemSettings(11); break;
        }
        refreshUi();
    }

    private void setRinger(int mode) {
        try {
            AudioManager am = audio();
            if (am != null) am.setRingerMode(mode);
        } catch (Throwable e) { openSystemSettings(6); }
    }

    private void stepItem(int i, int dir) {
        if (i == 7) {
            try {
                int cur = Settings.System.getInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128);
                int next = Math.max(10, Math.min(255, cur + dir * 25));
                Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
                Settings.System.putInt(activity.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, next);
            } catch (Throwable e) { openSystemSettings(7); }
        } else if (i == 9) {
            AudioManager am = audio();
            if (am != null) {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(max, cur + dir)), AudioManager.FLAG_SHOW_UI);
            }
        }
        refreshUi();
    }

    private void openSystemSettings(int i) {
        String action;
        switch (i) {
            case 0: action = Settings.ACTION_WIFI_SETTINGS; break;
            case 1: action = Settings.ACTION_BLUETOOTH_SETTINGS; break;
            case 2: action = Settings.ACTION_AIRPLANE_MODE_SETTINGS; break;
            case 3: case 4: case 5: case 6: case 9: case 10: action = Settings.ACTION_SOUND_SETTINGS; break;
            case 7: case 8: action = Settings.ACTION_DISPLAY_SETTINGS; break;
            default: action = Settings.ACTION_WIRELESS_SETTINGS; break;
        }
        try { activity.startActivity(new Intent(action)); }
        catch (Throwable e) { Toast.makeText(activity, "System settings unavailable", Toast.LENGTH_SHORT).show(); }
    }

    private void refreshUi() {
        int rm = ringerMode();
        statusTv.setText("Wi-Fi " + (isWifiOn() ? "On" : "Off")
                + "  ·  Bluetooth " + (isBtOn() ? "On" : "Off")
                + "  ·  Brightness " + brightnessPct() + "%"
                + "  ·  Volume " + mediaVolPct() + "%");
        String[] keys = new String[] { "1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#" };
        String[] labels = new String[] {
            "Wi-Fi: " + (isWifiOn() ? "ON" : "OFF"),
            "Bluetooth: " + (isBtOn() ? "ON" : "OFF"),
            "Airplane Mode: " + (isAirplaneOn() ? "ON" : "OFF"),
            "Silent Mode: " + (rm == AudioManager.RINGER_MODE_SILENT ? "ACTIVE" : "OFF"),
            "Vibrate Mode: " + (rm == AudioManager.RINGER_MODE_VIBRATE ? "ACTIVE" : "OFF"),
            "Ring Mode: " + (rm == AudioManager.RINGER_MODE_NORMAL ? "ACTIVE" : "OFF"),
            "Do Not Disturb / Sound Settings",
            "Brightness (L/R): " + brightnessPct() + "%",
            "Auto Brightness: " + (isAutoBright() ? "ON" : "OFF"),
            "Media Volume (L/R): " + mediaVolPct() + "%",
            "System Sound Settings",
            "System Network Settings"
        };
        for (int i = 0; i < 12; i++) {
            TextView tv = rows.get(i);
            // Flat MD2 row: a plain numeric key label instead of an ASCII "[1]" badge.
            tv.setText(keys[i] + "   " + labels[i]);
            tv.setBackgroundColor(i == selIdx ? ColorMath.setAlpha(accentColor, 60) : Color.TRANSPARENT);
        }
        ensureSelectedVisible();
    }

    /** Keep the D-pad-selected row inside the viewport (Legacy had no scroll-to-selection). */
    private void ensureSelectedVisible() {
        final ScrollView scroll = ccScroll;
        if (scroll == null || selIdx < 0 || selIdx >= rows.size()) return;
        final TextView row = rows.get(selIdx);
        scroll.post(new Runnable() {
            @Override public void run() {
                if (scroll.getHeight() <= 0 || row.getHeight() <= 0) return;
                int top = row.getTop();
                int bottom = top + row.getHeight();
                int pad = Math.round(8 * activity.getResources().getDisplayMetrics().density);
                int y = scroll.getScrollY();
                int target = y;
                if (top < y + pad) target = top - pad;
                else if (bottom > y + scroll.getHeight() - pad) target = bottom - scroll.getHeight() + pad;
                target = Math.max(0, target);
                if (target != y) scroll.smoothScrollTo(0, target);
            }
        });
    }

    /**
     * Thin always-on scroll cue for Control Center (2dp rail + 4dp
     * thumb over the content). Hidden when all 12 rows already fit.
     */
    private static final class CueScrollView extends ScrollView {
        private final Paint railPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private final RectF thumb = new RectF();
        private final int cueInk;
        private final float cueDensity;

        CueScrollView(Context context, int ink, float density) {
            super(context);
            cueInk = ink;
            cueDensity = density;
            railPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setStyle(Paint.Style.FILL);
        }

        @Override protected void onScrollChanged(int l, int t, int oldl, int oldt) {
            super.onScrollChanged(l, t, oldl, oldt);
            invalidate();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            drawCue(canvas);
        }

        private void drawCue(Canvas canvas) {
            View child = getChildAt(0);
            if (child == null) return;
            int viewport = getHeight();
            int content = child.getHeight();
            int max = Math.max(0, content - viewport);
            if (max <= 0 || content <= 0) return;
            float progress = Math.max(0f, Math.min(1f, getScrollY() / (float) max));
            float frac = Math.max(0.18f, Math.min(1f, viewport / (float) content));
            float rail = 2f * cueDensity;
            float thumbW = 4f * cueDensity;
            float top = 10f * cueDensity;
            float bottom = Math.max(top + thumbW, viewport - 10f * cueDensity);
            float trackH = Math.max(1f, bottom - top);
            float thumbH = Math.max(22f * cueDensity, Math.min(trackH, trackH * frac));
            float thumbTop = top + (trackH - thumbH) * progress;
            float cx = getWidth() - 3.5f * cueDensity;
            track.set(cx - rail * 0.5f, top, cx + rail * 0.5f, bottom);
            thumb.set(cx - thumbW * 0.5f, thumbTop, cx + thumbW * 0.5f, thumbTop + thumbH);
            railPaint.setColor(ColorMath.setAlpha(cueInk, 46));
            canvas.drawRoundRect(track, rail, rail, railPaint);
            thumbPaint.setColor(ColorMath.setAlpha(cueInk, 170));
            canvas.drawRoundRect(thumb, thumbW, thumbW, thumbPaint);
        }
    }
}
