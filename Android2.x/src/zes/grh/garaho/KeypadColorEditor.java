package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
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
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Keypad-Native RGB + Alpha + Hex Color Editor.
 * Replaces ColorWheelView globally across Legacy/ with 100% physical keypad operation.
 */
public final class KeypadColorEditor {
    public interface OnCommit { void onCommit(int color); }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final GarahoKey.KeyConfig keyConfig;
    private final String title;
    private final int initialColor, defaultColor, surfaceColor, inkColor, accentColor;
    private final boolean allowAlpha, allowFollowTheme;
    private final OnCommit onCommit;

    private int r, g, b, a;
    private boolean followTheme;
    private final List<Integer> recent;
    private int selectedRow = 0;
    private int hexCursor = 0;
    private boolean sawDown = false;
    private final List<TextView> rows = new ArrayList<TextView>();
    private View beforeSwatch, afterSwatch;
    private TextView hexTv;

    public KeypadColorEditor(Activity activity, SharedPreferences prefs, GarahoKey.KeyConfig keyConfig,
                             String title, int initialColor, int defaultColor, boolean allowAlpha,
                             boolean allowFollowTheme, int surfaceColor, int inkColor, int accentColor,
                             OnCommit onCommit) {
        this.activity = activity; this.prefs = prefs; this.keyConfig = keyConfig;
        this.title = title; this.initialColor = initialColor; this.defaultColor = defaultColor;
        this.allowAlpha = allowAlpha; this.allowFollowTheme = allowFollowTheme;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor;
        this.onCommit = onCommit;
        int seed = (initialColor == 0) ? defaultColor : initialColor;
        this.r = Color.red(seed); this.g = Color.green(seed); this.b = Color.blue(seed);
        this.a = allowAlpha ? Color.alpha(seed) : 255;
        this.followTheme = allowFollowTheme && initialColor == 0;
        this.recent = loadRecent(prefs);
    }

    private int currentColor() { return followTheme ? 0 : Color.argb(a, r, g, b); }
    private int displayColor() { return followTheme ? defaultColor : Color.argb(a, r, g, b); }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final int p8 = Math.round(8 * d);
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    int step = event.getRepeatCount() > 10 ? 10 : (event.getRepeatCount() > 3 ? 4 : 1);
                    if (key == GarahoKey.DPAD_UP) {
                        selectedRow = (selectedRow - 1 + rows.size()) % rows.size();
                        refreshUi(); return true;
                    }
                    if (key == GarahoKey.DPAD_DOWN) {
                        selectedRow = (selectedRow + 1) % rows.size();
                        refreshUi(); return true;
                    }
                    if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) {
                        int dir = (key == GarahoKey.DPAD_RIGHT) ? 1 : -1;
                        adjustRow(dir * step);
                        refreshUi(); return true;
                    }
                    if (key == GarahoKey.SOFT_RIGHT_TOP) {
                        commitAndDismiss(this); return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
                        dismiss(); return true;
                    }
                    if (key == GarahoKey.OK) return true;
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    int hexIdx = allowAlpha ? 4 : 3;
                    int followIdx = allowFollowTheme ? (hexIdx + 1) : -1;
                    int resetIdx = (allowFollowTheme ? followIdx : hexIdx) + 1;
                    if (selectedRow == hexIdx) {
                        cycleHexNibble(); refreshUi();
                    } else if (selectedRow == followIdx) {
                        followTheme = true; refreshUi();
                    } else if (selectedRow == resetIdx) {
                        followTheme = false;
                        r = Color.red(defaultColor); g = Color.green(defaultColor); b = Color.blue(defaultColor);
                        a = allowAlpha ? Color.alpha(defaultColor) : 255;
                        refreshUi();
                    } else if (selectedRow > resetIdx) {
                        int ri = selectedRow - resetIdx - 1;
                        if (ri >= 0 && ri < recent.size()) {
                            int c = recent.get(ri).intValue();
                            followTheme = false;
                            r = Color.red(c); g = Color.green(c); b = Color.blue(c);
                            a = allowAlpha ? Color.alpha(c) : 255;
                            refreshUi();
                        }
                    } else {
                        commitAndDismiss(this);
                    }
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
        head.setText(title); head.setTextSize(15f); head.setTextColor(accentColor);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        head.setPadding(p8, p8, p8, p8);
        root.addView(head);

        // Before / After Swatch Comparison Bar
        LinearLayout swRow = new LinearLayout(activity);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setPadding(p8, 0, p8, p8);
        beforeSwatch = new View(activity);
        beforeSwatch.setBackgroundColor(initialColor == 0 ? defaultColor : initialColor);
        afterSwatch = new View(activity);
        swRow.addView(beforeSwatch, new LinearLayout.LayoutParams(0, Math.round(34 * d), 1f));
        View spacer = new View(activity);
        swRow.addView(spacer, new LinearLayout.LayoutParams(Math.round(8 * d), Math.round(34 * d)));
        swRow.addView(afterSwatch, new LinearLayout.LayoutParams(0, Math.round(34 * d), 1f));
        root.addView(swRow);

        hexTv = new TextView(activity);
        hexTv.setTextSize(13f); hexTv.setTextColor(inkColor); hexTv.setTypeface(FontManager.current);
        hexTv.setPadding(p8, 0, p8, p8);
        root.addView(hexTv);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        rows.clear();
        int count = (allowAlpha ? 4 : 3) + 1 + (allowFollowTheme ? 1 : 0) + 1 + recent.size();
        for (int i = 0; i < count; i++) {
            final int idx = i;
            TextView tv = new TextView(activity);
            tv.setTextSize(13.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
            tv.setPadding(p8, p8, p8, p8);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectedRow = idx; refreshUi(); }
            });
            rows.add(tv);
            list.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        ScrollView sv = new ScrollView(activity);
        sv.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        SoftkeyBarView soft = new SoftkeyBarView(activity, prefs);
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", "L/R ±", "OK / Save", "Save", "Cancel");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));

        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        refreshUi();
        dlg.show();
    }

    private void adjustRow(int delta) {
        int hexIdx = allowAlpha ? 4 : 3;
        if (selectedRow == 0) { followTheme = false; r = clamp(r + delta, 0, 255); }
        else if (selectedRow == 1) { followTheme = false; g = clamp(g + delta, 0, 255); }
        else if (selectedRow == 2) { followTheme = false; b = clamp(b + delta, 0, 255); }
        else if (allowAlpha && selectedRow == 3) { followTheme = false; a = clamp(a + delta, 0, 255); }
        else if (selectedRow == hexIdx) {
            int maxDigits = allowAlpha ? 8 : 6;
            hexCursor = (hexCursor + (delta > 0 ? 1 : -1) + maxDigits) % maxDigits;
        }
    }

    private void cycleHexNibble() {
        followTheme = false;
        int val = allowAlpha ? Color.argb(a, r, g, b) : (Color.rgb(r, g, b) & 0x00FFFFFF);
        int maxDigits = allowAlpha ? 8 : 6;
        int shift = (maxDigits - 1 - hexCursor) * 4;
        int nib = ((val >>> shift) + 1) & 0xF;
        val = (val & ~(0xF << shift)) | (nib << shift);
        if (allowAlpha) {
            a = (val >>> 24) & 0xFF; r = (val >>> 16) & 0xFF; g = (val >>> 8) & 0xFF; b = val & 0xFF;
        } else {
            r = (val >>> 16) & 0xFF; g = (val >>> 8) & 0xFF; b = val & 0xFF;
        }
    }

    private void commitAndDismiss(Dialog dlg) {
        int c = currentColor();
        if (c != 0) recordRecent(prefs, c);
        dlg.dismiss();
        if (onCommit != null) onCommit.onCommit(c);
    }

    private void refreshUi() {
        afterSwatch.setBackgroundColor(displayColor());
        String hex = formatHex(displayColor(), allowAlpha);
        hexTv.setText((followTheme ? "[Theme] " : "") + hex + "   (R:" + r + " G:" + g + " B:" + b + (allowAlpha ? " A:" + a : "") + ")");
        int idx = 0;
        setRow(idx++, "R (Red):    " + r);
        setRow(idx++, "G (Green):  " + g);
        setRow(idx++, "B (Blue):   " + b);
        if (allowAlpha) setRow(idx++, "A (Alpha):  " + a);
        setRow(idx++, "Hex [0-9/A-F] pos " + (hexCursor + 1) + ": " + hex + " (OK +1)");
        if (allowFollowTheme) setRow(idx++, (followTheme ? "✓ " : "") + "Follow Theme / 跟随主题");
        setRow(idx++, "Reset Default / 恢复默认");
        for (int i = 0; i < recent.size(); i++) {
            setRow(idx++, "Recent: " + formatHex(recent.get(i).intValue(), allowAlpha));
        }
    }

    private void setRow(int i, String text) {
        if (i < 0 || i >= rows.size()) return;
        TextView tv = rows.get(i);
        tv.setText((i == selectedRow ? "▶ " : "   ") + text);
        tv.setBackgroundColor(i == selectedRow ? ColorMath.setAlpha(accentColor, 62) : Color.TRANSPARENT);
    }

    public static String formatHex(int color, boolean withAlpha) {
        if (withAlpha && ((color >>> 24) & 0xFF) != 255) {
            return String.format(Locale.US, "#%08X", Integer.valueOf(color));
        }
        return String.format(Locale.US, "#%06X", Integer.valueOf(color & 0x00FFFFFF));
    }

    public static Integer parseHex(String raw) {
        if (raw == null) return null;
        String clean = raw.trim();
        if (clean.startsWith("#")) clean = clean.substring(1);
        if (clean.length() != 6 && clean.length() != 8) return null;
        try {
            long parsed = Long.parseLong(clean, 16);
            if (clean.length() == 6) return Integer.valueOf(((int) parsed & 0x00FFFFFF) | 0xFF000000);
            return Integer.valueOf((int) parsed);
        } catch (Throwable e) { return null; }
    }

    public static List<Integer> loadRecent(SharedPreferences prefs) {
        List<Integer> out = new ArrayList<Integer>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("color.recent", "[]"));
            for (int i = 0; i < Math.min(6, arr.length()); i++) {
                int c = arr.optInt(i, 0);
                if (c != 0) out.add(Integer.valueOf(c));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void recordRecent(SharedPreferences prefs, int color) {
        List<Integer> list = loadRecent(prefs);
        list.remove(Integer.valueOf(color));
        list.add(0, Integer.valueOf(color));
        JSONArray arr = new JSONArray();
        for (int i = 0; i < Math.min(6, list.size()); i++) arr.put(list.get(i).intValue());
        Compat.apply(prefs.edit().putString("color.recent", arr.toString()));
    }

    private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
}
