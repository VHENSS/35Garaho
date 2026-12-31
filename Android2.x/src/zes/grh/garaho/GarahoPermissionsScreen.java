package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import zes.grh.compat.ColorMath;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/** Pure-Java API 4+ Full-Screen Categorized Permissions & Diagnostics Screen. */
public final class GarahoPermissionsScreen {
    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final String widgetSummary;

    private int selIdx = 0;
    private boolean sawDown = false;
    private final List<TextView> rows = new ArrayList<TextView>();

    public GarahoPermissionsScreen(Activity activity, GarahoKey.KeyConfig keyConfig,
                                   int surfaceColor, int inkColor, int accentColor, String widgetSummary) {
        this.activity = activity; this.keyConfig = keyConfig;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor;
        this.widgetSummary = widgetSummary;
    }

    private boolean isDefaultHome() {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo res = activity.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        return res != null && res.activityInfo != null && activity.getPackageName().equals(res.activityInfo.packageName);
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final int p8 = Math.round(8 * d);
        final String[] entries = new String[] {
            "[1] Default Home: " + (isDefaultHome() ? "Active / 已设为默认" : "Not Default / 未设为默认"),
            "[2] System & Widgets: API " + Build.VERSION.SDK_INT + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · Widgets " + widgetSummary,
            "[3] INTERNET: WeatherClient ONLY (6 compliant sources, zero ads/telemetry)",
            "[4] ACCESS_COARSE_LOCATION: Manual city lookup only (NO fine GPS, NO background)",
            "[5] READ_CALENDAR: Agenda events on calendar tile (optional)",
            "[6] WRITE_SETTINGS / AUDIO / WIFI / BT: Control Center toggles & sliders",
            "[7] STORAGE: Local .vhlbackup export/import & custom fonts/wallpapers"
        };
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP) { selIdx = (selIdx - 1 + entries.length) % entries.length; sync(); return true; }
                    if (key == GarahoKey.DPAD_DOWN) { selIdx = (selIdx + 1) % entries.length; sync(); return true; }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    return key == GarahoKey.OK;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    try { activity.startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored) {}
                    return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        TextView head = new TextView(activity);
        head.setText("Permissions & Diagnostics / 权限与诊断");
        head.setTextSize(15f); head.setTextColor(accentColor); head.setPadding(p8, p8, p8, p8);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        root.addView(head);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL); list.setPadding(p8, 0, p8, p8);
        rows.clear();
        for (int i = 0; i < entries.length; i++) {
            TextView tv = new TextView(activity);
            tv.setText(entries[i]); tv.setTextSize(12.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
            tv.setPadding(p8, p8, p8, p8);
            rows.add(tv);
            list.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        ScrollView sv = new ScrollView(activity); sv.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "", "Settings", "", "Back");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        sync();
        dlg.show();
    }

    private void sync() {
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setBackgroundColor(i == selIdx ? ColorMath.setAlpha(accentColor, 58) : Color.TRANSPARENT);
        }
    }
}
