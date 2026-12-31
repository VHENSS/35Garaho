package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import zes.grh.core.anim.PanelMotion;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import zes.grh.compat.ColorMath;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Full-Screen Portrait Music Control Page.
 * - Never auto-toggles play/pause on open.
 * - Up/Down adjust media volume; OK toggles play/pause.
 * - Left/Right short press skip prev/next; long press sends FF/REW media keys without triggering prev/next on release!
 * - Back returns home cleanly without stopping playback.
 */
public final class MusicControlScreen {
    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final Runnable onDismiss;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean sawDown = false;
    private GarahoKey lrDownKey = null;
    private boolean seeking = false;
    private Runnable lrLongTask;
    private TextView stateTv, volTv;

    public MusicControlScreen(Activity activity, GarahoKey.KeyConfig keyConfig,
                              int surfaceColor, int inkColor, int accentColor, Runnable onDismiss) {
        this.activity = activity; this.keyConfig = keyConfig;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor;
        this.onDismiss = onDismiss;
    }

    private AudioManager audio() { return (AudioManager) activity.getSystemService(Context.AUDIO_SERVICE); }

    private void sendMediaKey(int keyCode) {
        try {
            long t = android.os.SystemClock.uptimeMillis();
            Intent down = new Intent(Intent.ACTION_MEDIA_BUTTON);
            down.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(t, t, KeyEvent.ACTION_DOWN, keyCode, 0));
            activity.sendOrderedBroadcast(down, null);
            Intent up = new Intent(Intent.ACTION_MEDIA_BUTTON);
            up.putExtra(Intent.EXTRA_KEY_EVENT, new KeyEvent(t, t, KeyEvent.ACTION_UP, keyCode, 0));
            activity.sendOrderedBroadcast(up, null);
        } catch (Throwable ignored) {}
    }

    private void stepVolume(int dir) {
        AudioManager am = audio();
        if (am == null) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.max(0, Math.min(max, cur + dir)), AudioManager.FLAG_SHOW_UI);
        refreshUi();
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final int p12 = Math.round(12 * d);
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
                final GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP) { stepVolume(1); return true; }
                    if (key == GarahoKey.DPAD_DOWN) { stepVolume(-1); return true; }
                    if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) {
                        if (event.getRepeatCount() == 0) {
                            lrDownKey = key;
                            seeking = false;
                            if (lrLongTask != null) handler.removeCallbacks(lrLongTask);
                            lrLongTask = new Runnable() {
                                @Override public void run() {
                                    if (lrDownKey != key) return;
                                    seeking = true;
                                    sendMediaKey(key == GarahoKey.DPAD_RIGHT ? KeyEvent.KEYCODE_MEDIA_FAST_FORWARD : KeyEvent.KEYCODE_MEDIA_REWIND);
                                    refreshUi();
                                }
                            };
                            handler.postDelayed(lrLongTask, keyConfig.longPressMs);
                        }
                        return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    if (key == GarahoKey.OK) return true;
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (key == GarahoKey.OK) {
                        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                        handler.postDelayed(new Runnable() { @Override public void run() { refreshUi(); } }, 200L);
                        return true;
                    }
                    if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) {
                        if (lrLongTask != null) { handler.removeCallbacks(lrLongTask); lrLongTask = null; }
                        boolean wasSeeking = seeking;
                        seeking = false;
                        lrDownKey = null;
                        if (!wasSeeking) {
                            sendMediaKey(key == GarahoKey.DPAD_LEFT ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_NEXT);
                        }
                        refreshUi();
                        return true;
                    }
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);

        TextView head = new TextView(activity);
        head.setText("Music Control / 音乐控制");
        head.setTextSize(16f); head.setTextColor(accentColor);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        head.setPadding(p12, p12, p12, p12);

        // Sliding body: header + centre content; the softkey bar below never moves.
        LinearLayout motion = new LinearLayout(activity);
        motion.setOrientation(LinearLayout.VERTICAL);
        motion.addView(head);

        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setPadding(p12, p12, p12, p12);

        stateTv = new TextView(activity);
        stateTv.setTextSize(18f); stateTv.setTextColor(inkColor); stateTv.setGravity(Gravity.CENTER);
        stateTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        center.addView(stateTv);

        volTv = new TextView(activity);
        volTv.setTextSize(13f); volTv.setTextColor(ColorMath.setAlpha(inkColor, 185));
        volTv.setGravity(Gravity.CENTER); volTv.setTypeface(FontManager.current);
        volTv.setPadding(0, p12, 0, 0);
        center.addView(volTv);

        motion.addView(center, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(motion, new LinearLayout.LayoutParams(-1, 0, 1f));
        motionBody[0] = motion;

        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "U/D Vol", "Play/Pause", "", "Back");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dIf) {
                if (lrLongTask != null) handler.removeCallbacks(lrLongTask);
                if (onDismiss != null) onDismiss.run();
            }
        });
        refreshUi();
        dlg.show();
        PanelMotion.enter(motionBody[0], prefs);
    }

    private void refreshUi() {
        AudioManager am = audio();
        boolean active = am != null && am.isMusicActive();
        int max = am != null ? Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) : 15;
        int cur = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 0;
        if (stateTv != null) {
            stateTv.setText(seeking ? "Seeking / 快进退中" : (active ? "Playing / 正在播放" : "Paused / 已暂停"));
        }
        if (volTv != null) {
            volTv.setText("Volume " + (cur * 100 / max) + "%\nUp/Down: volume · Left/Right: previous/next · Hold: seek · OK: play/pause");
        }
    }
}
