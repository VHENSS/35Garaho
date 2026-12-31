package zes.grh.core.keypad;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import zes.grh.compat.ColorMath;
import zes.grh.core.theme.FontManager;

/** Pure-Java API 4+ Live Key Tester & Interactive Press-to-Learn Dialog. */
public final class KeyTesterDialog {
    public interface OnLearned {
        void onLearned(GarahoKey target, int keyCode, int scanCode);
    }

    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final GarahoKey learnTarget;
    private final OnLearned onLearned;

    public KeyTesterDialog(Activity activity, GarahoKey.KeyConfig keyConfig,
                           int surfaceColor, int inkColor, int accentColor,
                           GarahoKey learnTarget, OnLearned onLearned) {
        this.activity = activity;
        this.keyConfig = keyConfig;
        this.surfaceColor = surfaceColor;
        this.inkColor = inkColor;
        this.accentColor = accentColor;
        this.learnTarget = learnTarget;
        this.onLearned = onLearned;
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final TextView infoTv = new TextView(activity);
        final TextView hintTv = new TextView(activity);
        final long[] lastBack = new long[] { 0L };

        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                int act = event.getAction();
                if (act != KeyEvent.ACTION_DOWN && act != KeyEvent.ACTION_UP) return super.dispatchKeyEvent(event);
                int kc = event.getKeyCode();
                int sc = event.getScanCode();
                boolean isDown = act == KeyEvent.ACTION_DOWN;
                if (learnTarget != null) {
                    if (isDown && event.getRepeatCount() == 0) {
                        if (kc == KeyEvent.KEYCODE_BACK && learnTarget != GarahoKey.BACK) {
                            dismiss();
                            return true;
                        }
                        keyConfig.learn(learnTarget, kc, sc);
                        if (onLearned != null) onLearned.onLearned(learnTarget, kc, sc);
                        dismiss();
                        return true;
                    }
                    return true;
                }
                GarahoKey resolved = keyConfig.resolveKey(kc, sc);
                infoTv.setText(
                    "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n" +
                    "Profile: " + keyConfig.profile.name() + "\n\n" +
                    "KeyName: " + GarahoKey.keyCodeName(kc) + "\n" +
                    "KeyCode: " + kc + "   ScanCode: " + sc + "\n" +
                    "State: " + (isDown ? "DOWN" : "UP") + "   Repeat: " + event.getRepeatCount() + "\n" +
                    "Logical: " + resolved.name()
                );
                if (kc == KeyEvent.KEYCODE_BACK && isDown && event.getRepeatCount() == 0) {
                    long now = System.currentTimeMillis();
                    if (now - lastBack[0] <= 700L) {
                        dismiss();
                        return true;
                    }
                    lastBack[0] = now;
                    hintTv.setText("Press Back again to exit / 再按一次返回键退出");
                }
                return true;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);
        int pad = Math.round(14 * d);
        root.setPadding(pad, pad, pad, pad);

        TextView titleTv = new TextView(activity);
        titleTv.setText(learnTarget != null ? ("Learn Key: " + learnTarget.name()) : "35Garaho Live Key Tester");
        titleTv.setTextSize(16f);
        titleTv.setTextColor(accentColor);
        titleTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        root.addView(titleTv);

        infoTv.setText(learnTarget != null
            ? "Press any physical key to assign to " + learnTarget.name() + "\n(Back to cancel)"
            : "Press any physical key to inspect KeyCode / ScanCode / Logical Key.\nDouble-press Back to exit.");
        infoTv.setTextSize(13.5f);
        infoTv.setTextColor(inkColor);
        infoTv.setTypeface(FontManager.current);
        infoTv.setPadding(0, Math.round(14 * d), 0, Math.round(14 * d));
        root.addView(infoTv, new LinearLayout.LayoutParams(-1, 0, 1f));

        hintTv.setText("Double-press Back to exit");
        hintTv.setTextSize(11.5f);
        hintTv.setTextColor(ColorMath.setAlpha(inkColor, 170));
        hintTv.setTypeface(FontManager.current);
        root.addView(hintTv);

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.show();
    }
}
