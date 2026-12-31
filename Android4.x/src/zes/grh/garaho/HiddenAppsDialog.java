package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import zes.grh.compat.ColorMath;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.App;

/** Pure-Java API 4+ Keypad Hidden Apps Manager. */
public final class HiddenAppsDialog {
    private final Activity activity;
    private final GarahoKey.KeyConfig keyConfig;
    private final List<App> allApps;
    private final Set<String> hiddenIds;
    private final int surfaceColor, inkColor, accentColor;
    private final Runnable onCommit;

    private int selIdx = 0;
    private boolean sawDown = false;
    private final List<TextView> rows = new ArrayList<TextView>();
    private ScrollView scrollView;

    public HiddenAppsDialog(Activity activity, GarahoKey.KeyConfig keyConfig, List<App> allApps,
                            Set<String> hiddenIds, int surfaceColor, int inkColor, int accentColor,
                            Runnable onCommit) {
        this.activity = activity; this.keyConfig = keyConfig; this.allApps = allApps;
        this.hiddenIds = hiddenIds; this.surfaceColor = surfaceColor; this.inkColor = inkColor;
        this.accentColor = accentColor; this.onCommit = onCommit;
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final int p8 = Math.round(8 * d);
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP && !allApps.isEmpty()) {
                        selIdx = (selIdx - 1 + allApps.size()) % allApps.size(); syncUi(); return true;
                    }
                    if (key == GarahoKey.DPAD_DOWN && !allApps.isEmpty()) {
                        selIdx = (selIdx + 1) % allApps.size(); syncUi(); return true;
                    }
                    if (key == GarahoKey.SOFT_LEFT_BOTTOM) {
                        hiddenIds.clear(); syncUi(); if (onCommit != null) onCommit.run(); return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
                        dismiss(); return true;
                    }
                    if (key == GarahoKey.OK) return true;
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK && !allApps.isEmpty()) {
                    String id = allApps.get(selIdx).id;
                    if (hiddenIds.contains(id)) hiddenIds.remove(id); else hiddenIds.add(id);
                    syncUi();
                    if (onCommit != null) onCommit.run();
                    return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(surfaceColor);

        TextView head = new TextView(activity);
        head.setText("Hidden Apps Manager / 隐藏应用管理");
        head.setTextSize(15f); head.setTextColor(accentColor);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        head.setPadding(p8, p8, p8, p8);
        root.addView(head);

        TextView note = new TextView(activity);
        note.setText("Hide hides apps from both Home & Drawer (distinct from Unpin). Preserves icon/settings.");
        note.setTextSize(11f); note.setTextColor(ColorMath.setAlpha(inkColor, 175)); note.setTypeface(FontManager.current);
        note.setPadding(p8, 0, p8, p8);
        root.addView(note);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        rows.clear();
        for (int i = 0; i < allApps.size(); i++) {
            final int idx = i;
            TextView tv = new TextView(activity);
            tv.setTextSize(13.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
            tv.setPadding(p8, p8, p8, p8);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selIdx = idx;
                    String id = allApps.get(idx).id;
                    if (hiddenIds.contains(id)) hiddenIds.remove(id); else hiddenIds.add(id);
                    syncUi();
                    if (onCommit != null) onCommit.run();
                }
            });
            rows.add(tv);
            list.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        scrollView = new ScrollView(activity);
        scrollView.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));

        SoftkeyBarView soft = new SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE));
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "Unhide All", "Toggle", "", "Back");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        syncUi();
        dlg.show();
    }

    private void syncUi() {
        for (int i = 0; i < allApps.size(); i++) {
            App a = allApps.get(i);
            boolean h = hiddenIds.contains(a.id);
            TextView tv = rows.get(i);
            tv.setText((h ? "[Hidden] " : "[Shown]  ") + a.name);
            tv.setBackgroundColor(i == selIdx ? ColorMath.setAlpha(accentColor, 58) : Color.TRANSPARENT);
        }
    }
}
