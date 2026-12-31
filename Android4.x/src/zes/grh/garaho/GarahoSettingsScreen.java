package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.OrientationPolicy;
import zes.grh.core.anim.PanelMotion;
import zes.grh.core.grid.FocusAndLayerConfig;
import zes.grh.core.grid.GarahoGrid;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.KeyTesterDialog;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.ThemePolicy;
import zes.grh.ui.launcher.Home;

/**
 * Pure-Java API 4+ Full-Screen Single-Column Hierarchical Keypad Settings.
 *
 * <p>The root is a compact 8-category index mirroring the top-level settings categories
 * (Appearance &amp; Theme, Motion &amp; Smoothness, Desktop Layout, App Drawer, Widgets &amp; Tiles,
 * Notifications/Controls/Lock Screen, Keys &amp; Interaction, System/Language/Backup) plus Quick Live
 * Preview on #. Every entry and action stays reachable inside those category pages; non-focusable
 * section captions group longer pages and D-pad Up/Down skips them. Copy follows the saved language
 * (English / Simplified Chinese / Japanese; other languages fall back to English). The top-level
 * 1-8 keys select a category, # / 9 run Quick Live Preview, * opens Backup and 0 opens System.</p>
 */
public final class GarahoSettingsScreen {
    public interface Callbacks {
        void onSettingsChanged();
        void onApplyGrid(int cols, int rows, int preset);
        void onLaunchLivePreview(boolean drawer, List<LivePreviewOverlay.PreviewParam> params);
        void onOpenThemeEditor();
        void onOpenIconEditor();
        void onOpenMotionEditor();
        void onOpenClockEditor();
        void onOpenWeatherSettings();
        void onOpenControlCenter();
        void onOpenBackupPanel();
        void onOpenPresetsPanel();
        void onOpenPermissions();
        void onOpenHiddenApps();
        void onOpenSetupWizard();
        void onOpenLegacySettings();
        boolean onUndo();
        void onResetAll();
        void onDismissed();
    }

    private static final int LANG_EN = 0, LANG_ZH = 1, LANG_JA = 2;

    private interface StrGet { String get(); }
    private interface IntStep { void step(int dir); }

    private static final class Row {
        final String id, title, badge;
        final StrGet val;
        final Runnable onOk;
        final IntStep onStep;
        Row(String id, String title, String badge, StrGet val, Runnable onOk, IntStep onStep) {
            this.id = id; this.title = title; this.badge = badge; this.val = val; this.onOk = onOk; this.onStep = onStep;
        }
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final GarahoKey.KeyConfig keyConfig;
    private final FocusAndLayerConfig focusConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final Callbacks cb;

    private final List<String> pageStack = new ArrayList<String>();
    private final List<Integer> selStack = new ArrayList<Integer>();
    private final List<Row> currentRows = new ArrayList<Row>();
    private final List<Object> displayRows = new ArrayList<Object>();
    private final List<LinearLayout> rowViews = new ArrayList<LinearLayout>();
    private final List<TextView> valViews = new ArrayList<TextView>();
    private int selIdx = 0;
    private boolean sawDown = false;
    private TextView headTv;
    private LinearLayout listBox;
    private ScrollView scrollView;
    private Dialog dlg;
    private int uiLang = LANG_EN;

    public GarahoSettingsScreen(Activity activity, SharedPreferences prefs, GarahoKey.KeyConfig keyConfig,
                                FocusAndLayerConfig focusConfig, int surfaceColor, int inkColor, int accentColor,
                                Callbacks cb) {
        this.activity = activity; this.prefs = prefs; this.keyConfig = keyConfig; this.focusConfig = focusConfig;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor; this.cb = cb;
        resolveLang();
    }

    public void show() {
        float d = activity.getResources().getDisplayMetrics().density;
        int p8 = Math.round(8 * d);
        final View[] motionBody = new View[1];
        dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (motionBody[0] != null && PanelMotion.isExiting(motionBody[0])) return true;
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key == GarahoKey.DPAD_UP && !currentRows.isEmpty()) { selIdx = (selIdx - 1 + currentRows.size()) % currentRows.size(); syncHighlight(); return true; }
                    if (key == GarahoKey.DPAD_DOWN && !currentRows.isEmpty()) { selIdx = (selIdx + 1) % currentRows.size(); syncHighlight(); return true; }
                    if (key == GarahoKey.DPAD_LEFT && selIdx < currentRows.size() && currentRows.get(selIdx).onStep != null) {
                        currentRows.get(selIdx).onStep.step(-1); cb.onSettingsChanged(); refreshValues(); return true;
                    }
                    if (key == GarahoKey.DPAD_RIGHT && selIdx < currentRows.size() && currentRows.get(selIdx).onStep != null) {
                        currentRows.get(selIdx).onStep.step(1); cb.onSettingsChanged(); refreshValues(); return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
                        if (pageStack.size() > 1) {
                            pageStack.remove(pageStack.size() - 1);
                            selStack.remove(selStack.size() - 1);
                            selIdx = selStack.get(selStack.size() - 1).intValue();
                            rebuild();
                        } else dismiss();
                        return true;
                    }
                    if (key == GarahoKey.SOFT_LEFT_BOTTOM) {
                        if (cb.onUndo()) Toast.makeText(activity, tr(R.string.r7_undone), Toast.LENGTH_SHORT).show();
                        rebuild(); return true;
                    }
                    if (key == GarahoKey.OK) return true;
                    boolean root = pageStack.size() == 1;
                    int gi = key.grid3x4Index();
                    if (root && gi == 9) { cb.onOpenBackupPanel(); return true; } // * keeps the Backup shortcut
                    int idx;
                    if (root) {
                        if (gi == 10) idx = 7;       // 0 keeps the System shortcut
                        else if (gi == 11) idx = 8;  // # -> Quick Live Preview
                        else idx = gi;               // 1-8 categories, 9 Quick Live Preview
                    } else {
                        idx = (gi >= 0 && gi < 9) ? ((selIdx / 9) * 9 + gi) : -1;
                    }
                    if (idx >= 0 && idx < currentRows.size()) {
                        selIdx = idx; syncHighlight();
                        if (currentRows.get(idx).onOk != null) currentRows.get(idx).onOk.run();
                        return true;
                    }
                    return false;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK && selIdx < currentRows.size()) {
                    if (currentRows.get(selIdx).onOk != null) currentRows.get(selIdx).onOk.run();
                    return true;
                }
                return false;
            }

            @Override public void dismiss() {
                View body = motionBody[0];
                if (body != null && PanelMotion.isExiting(body)) return;
                if (body != null && PanelMotion.exit(body, prefs, new Runnable() {
                    @Override public void run() { dismissNow(); }
                })) return;
                super.dismiss();
            }

            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                // Returning from a child editor (theme, icons, motion...) refreshes the visible values.
                if (hasFocus && valViews.size() == currentRows.size()) refreshValues();
            }

            void dismissNow() { super.dismiss(); }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        headTv = new TextView(activity); headTv.setTextSize(15.5f); headTv.setTextColor(accentColor);
        headTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        headTv.setPadding(p8, p8, p8, p8); headTv.setBackgroundColor(ColorMath.setAlpha(inkColor, 14));
        listBox = new LinearLayout(activity); listBox.setOrientation(LinearLayout.VERTICAL); listBox.setPadding(p8 / 2, p8 / 2, p8 / 2, p8 / 2);
        scrollView = new ScrollView(activity); scrollView.addView(listBox, new ViewGroup.LayoutParams(-1, -2));
        // Only the page body (header + list) animates; the SoftkeyBarView below stays
        // fixed in place (symmetric bottom slide-in/out via PanelMotion, motion.allOff respected).
        LinearLayout motion = new LinearLayout(activity);
        motion.setOrientation(LinearLayout.VERTICAL);
        motion.addView(headTv);
        motion.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(motion, new LinearLayout.LayoutParams(-1, 0, 1f));
        motionBody[0] = motion;
        SoftkeyBarView soft = new SoftkeyBarView(activity, prefs); soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "", tr(R.string.r7_undo),
                tr(R.string.r7_ok_l_r), "", tr(R.string.r7_back));
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dIf) { cb.onDismissed(); }
        });
        pageStack.clear(); pageStack.add("root"); selIdx = 0;
        selStack.clear(); selStack.add(Integer.valueOf(0));
        rebuild();
        dlg.show();
        PanelMotion.enter(motionBody[0], prefs);
    }

    private void push(String page) {
        if (!selStack.isEmpty()) selStack.set(selStack.size() - 1, Integer.valueOf(selIdx));
        pageStack.add(page);
        selStack.add(Integer.valueOf(0));
        selIdx = 0;
        rebuild();
    }

    // ---- Copy: English default; Simplified Chinese / Japanese follow the saved language. ----
    private void resolveLang() {
        String tag = prefs.getString("lang", "");
        if (tag == null || tag.length() == 0) {
            try { tag = Locale.getDefault().getLanguage(); } catch (Throwable ignored) { tag = ""; }
        }
        if (tag == null) tag = "";
        String low = tag.toLowerCase(Locale.US);
        if (low.startsWith("zh")) uiLang = LANG_ZH;
        else if (low.startsWith("ja")) uiLang = LANG_JA;
        else uiLang = LANG_EN;
    }

    /** Resolves localized settings copy from the 14-locale resource pack. */
    private String tr(int resId) {
        return activity.getString(resId);
    }

    private String t(String en, String zh, String ja) {
        if (uiLang == LANG_ZH) return zh;
        if (uiLang == LANG_JA) return ja;
        return en;
    }

    private String onOff(boolean on) {
        return on ? tr(R.string.r7_on) : tr(R.string.r7_off);
    }

    private String themeName() {
        switch (ThemePolicy.normalizeTheme(prefs.getInt("visual.theme", 0))) {
            case ThemePolicy.NEUMORPHISM: return tr(R.string.r7_relief);
            case ThemePolicy.GLASS: return tr(R.string.r7_glass);
            case ThemePolicy.DYNAMIC: return tr(R.string.r7_dynamic_color);
            case ThemePolicy.MODERN: return tr(R.string.r7_modern);
            default: return tr(R.string.r7_flat);
        }
    }

    private String motionValue() {
        return focusConfig.lowPerfMode ? tr(R.string.r7_low_perf) : tr(R.string.r7_standard);
    }

    private String viewModeValue() {
        return prefs.getInt("garaho.drawer.mode", 0) == 0 ? tr(R.string.r7_grid) : tr(R.string.r7_list);
    }

    private String softkeyModeValue() {
        int m = prefs.getInt("softkey.mode", 1);
        if (m == 0) return tr(R.string.r7_dual);
        if (m == 1) return tr(R.string.r7_quad);
        return tr(R.string.r7_hidden);
    }

    private String unlockMethodValue() {
        int m = prefs.getInt("garaho.lock.mode", 0);
        if (m == 1) return tr(R.string.r7_double_ok);
        if (m == 2) return tr(R.string.r7_combo);
        return tr(R.string.r7_long_ok);
    }

    private String orientationValue() {
        int m = OrientationPolicy.read(prefs);
        if (m == OrientationPolicy.AUTO) return tr(R.string.r7_follow_system);
        if (m == OrientationPolicy.LANDSCAPE) return tr(R.string.r7_landscape);
        return tr(R.string.r7_portrait);
    }

    private void addRow(Row row) {
        currentRows.add(row);
        displayRows.add(row);
    }

    private void section(String title) {
        displayRows.add(title);
    }

    private void launchGridPreview() {
        List<LivePreviewOverlay.PreviewParam> ps = Arrays.asList(
            new LivePreviewOverlay.PreviewParam("Cols", "", 1, 8, 1,
                new LivePreviewOverlay.IntGetter() { @Override public int get() { return prefs.getInt("cols", 3); } },
                new LivePreviewOverlay.IntSetter() { @Override public void set(int v) { cb.onApplyGrid(v, prefs.getInt("rows", 4), -1); } }),
            new LivePreviewOverlay.PreviewParam("Rows", "", 1, 8, 1,
                new LivePreviewOverlay.IntGetter() { @Override public int get() { return prefs.getInt("rows", 4); } },
                new LivePreviewOverlay.IntSetter() { @Override public void set(int v) { cb.onApplyGrid(prefs.getInt("cols", 3), v, -1); } }),
            new LivePreviewOverlay.PreviewParam("Bg Opacity", "%", 0, 100, 5,
                new LivePreviewOverlay.IntGetter() { @Override public int get() { return focusConfig.bgOpacity; } },
                new LivePreviewOverlay.IntSetter() { @Override public void set(int v) { focusConfig.bgOpacity = v; focusConfig.save(); cb.onSettingsChanged(); } })
        );
        dlg.dismiss();
        cb.onLaunchLivePreview(false, ps);
    }

    private void rebuild() {
        String page = pageStack.get(pageStack.size() - 1);
        currentRows.clear();
        displayRows.clear();
        if ("root".equals(page)) {
            headTv.setText(tr(R.string.r7_35garaho_settings));
            addRow(new Row("cat_appearance", tr(R.string.r7_appearance_theme), "1",
                    new StrGet() { @Override public String get() { return themeName(); } },
                    new Runnable() { @Override public void run() { push("theme"); } }, null));
            addRow(new Row("cat_motion", tr(R.string.r7_motion_smoothness), "2",
                    new StrGet() { @Override public String get() { return motionValue(); } },
                    new Runnable() { @Override public void run() { push("motion"); } }, null));
            addRow(new Row("cat_layout", tr(R.string.r7_desktop_layout), "3",
                    new StrGet() { @Override public String get() { return prefs.getInt("cols", 3) + "×" + prefs.getInt("rows", 4); } },
                    new Runnable() { @Override public void run() { push("grid"); } }, null));
            addRow(new Row("cat_drawer", tr(R.string.r7_app_drawer), "4",
                    new StrGet() { @Override public String get() { return viewModeValue(); } },
                    new Runnable() { @Override public void run() { push("drawer"); } }, null));
            addRow(new Row("cat_widgets", tr(R.string.r7_widgets_tiles), "5",
                    null, new Runnable() { @Override public void run() { push("widgets"); } }, null));
            addRow(new Row("cat_notify", tr(R.string.r7_notifications_controls_lock_screen), "6",
                    new StrGet() { @Override public String get() { return onOff(prefs.getBoolean("lockscreen.enabled", false)); } },
                    new Runnable() { @Override public void run() { push("lock"); } }, null));
            addRow(new Row("cat_keys", tr(R.string.r7_keys_interaction), "7",
                    new StrGet() { @Override public String get() { return keyConfig.profile.name(); } },
                    new Runnable() { @Override public void run() { push("keys"); } }, null));
            addRow(new Row("cat_system", tr(R.string.r7_system_language_backup), "8",
                    null, new Runnable() { @Override public void run() { push("sys"); } }, null));
            addRow(new Row("quick_preview", tr(R.string.r7_quick_live_preview), "#",
                    null, new Runnable() { @Override public void run() { launchGridPreview(); } }, null));
        } else if ("theme".equals(page)) {
            headTv.setText(tr(R.string.r7_appearance_theme));
            section(tr(R.string.r7_theme_icons));
            addRow(new Row("th", tr(R.string.r7_theme_material_wallpaper), null, null, new Runnable() { @Override public void run() { cb.onOpenThemeEditor(); } }, null));
            addRow(new Row("ic", tr(R.string.r7_icon_pack_shapes), null, null, new Runnable() { @Override public void run() { cb.onOpenIconEditor(); } }, null));
            section(tr(R.string.r7_tiles_corners));
            addRow(new Row("tl", tr(R.string.r7_tile_transparency_3_layer_style), null,
                    new StrGet() { @Override public String get() { return focusConfig.bgOpacity + "%/" + focusConfig.fgOpacity + "%"; } },
                    new Runnable() { @Override public void run() { push("layer"); } }, null));
            addRow(new Row("rc", tr(R.string.r7_disable_window_rounded_corners_legacy), null,
                    new StrGet() { @Override public String get() { return onOff(prefs.getBoolean("dialog.disableRoundedCorners", false)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putBoolean("dialog.disableRoundedCorners", !prefs.getBoolean("dialog.disableRoundedCorners", false))); } }));
        } else if ("layer".equals(page)) {
            headTv.setText(tr(R.string.r7_tile_transparency_3_layer_style));
            section(tr(R.string.r7_opacity));
            addRow(new Row("bg", tr(R.string.r7_tile_background_opacity_0_transparent), null,
                    new StrGet() { @Override public String get() { return focusConfig.bgOpacity + "%"; } },
                    new Runnable() { @Override public void run() { launchGridPreview(); } },
                    new IntStep() { @Override public void step(int dir) { focusConfig.bgOpacity = Math.max(0, Math.min(100, focusConfig.bgOpacity + dir * 5)); focusConfig.save(); } }));
            addRow(new Row("fg", tr(R.string.r7_icon_label_opacity), null,
                    new StrGet() { @Override public String get() { return focusConfig.fgOpacity + "%"; } },
                    null,
                    new IntStep() { @Override public void step(int dir) { focusConfig.fgOpacity = Math.max(10, Math.min(100, focusConfig.fgOpacity + dir * 5)); focusConfig.save(); } }));
            section(tr(R.string.r7_text_icons));
            addRow(new Row("ts", tr(R.string.r7_text_shadow), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.textShadow); } },
                    new Runnable() { @Override public void run() { focusConfig.textShadow = !focusConfig.textShadow; focusConfig.save(); cb.onSettingsChanged(); refreshValues(); } },
                    new IntStep() { @Override public void step(int dir) { focusConfig.textShadow = !focusConfig.textShadow; focusConfig.save(); } }));
            addRow(new Row("tr", tr(R.string.r7_text_stroke), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.textStroke); } },
                    new Runnable() { @Override public void run() { focusConfig.textStroke = !focusConfig.textStroke; focusConfig.save(); cb.onSettingsChanged(); refreshValues(); } },
                    new IntStep() { @Override public void step(int dir) { focusConfig.textStroke = !focusConfig.textStroke; focusConfig.save(); } }));
            addRow(new Row("hi", tr(R.string.r7_hide_all_icons_text_only), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.hideIconsGlobal); } },
                    new Runnable() { @Override public void run() { focusConfig.hideIconsGlobal = !focusConfig.hideIconsGlobal; focusConfig.save(); cb.onSettingsChanged(); refreshValues(); } },
                    new IntStep() { @Override public void step(int dir) { focusConfig.hideIconsGlobal = !focusConfig.hideIconsGlobal; focusConfig.save(); } }));
        } else if ("focus".equals(page)) {
            headTv.setText(tr(R.string.r7_focus_navigation));
            section(tr(R.string.r7_focus_style));
            addRow(new Row("fs", tr(R.string.r7_focus_style_0_7), null,
                    new StrGet() { @Override public String get() { return "#" + focusConfig.focusStyle; } },
                    null,
                    new IntStep() { @Override public void step(int dir) { focusConfig.focusStyle = (focusConfig.focusStyle + dir + 8) % 8; focusConfig.save(); } }));
            addRow(new Row("fc", tr(R.string.r7_focus_color_rgb_hex), null,
                    new StrGet() { @Override public String get() { return focusConfig.focusColor == 0 ? tr(R.string.r7_theme) : KeypadColorEditor.formatHex(focusConfig.focusColor, false); } },
                    new Runnable() { @Override public void run() {
                        new KeypadColorEditor(activity, prefs, keyConfig, tr(R.string.r7_focus_color), focusConfig.focusColor, accentColor, false, true, surfaceColor, inkColor, accentColor, new KeypadColorEditor.OnCommit() {
                            @Override public void onCommit(int c) { focusConfig.focusColor = c; focusConfig.save(); cb.onSettingsChanged(); refreshValues(); }
                        }).show();
                    }}, null));
            section(tr(R.string.r7_numeric_keys_status_bar));
            addRow(new Row("nb", tr(R.string.r7_show_numeric_badges), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.showNumericBadges); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { focusConfig.showNumericBadges = !focusConfig.showNumericBadges; focusConfig.save(); } }));
            addRow(new Row("nd", tr(R.string.r7_digit_direct_launch), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.numericDirectLaunch); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { focusConfig.numericDirectLaunch = !focusConfig.numericDirectLaunch; focusConfig.save(); } }));
            addRow(new Row("sb", tr(R.string.r7_swap_status_bar_short_long_ok), null,
                    new StrGet() { @Override public String get() { return onOff(keyConfig.statusBarSwap); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { keyConfig.statusBarSwap = !keyConfig.statusBarSwap; keyConfig.save(); } }));
        } else if ("keys".equals(page)) {
            headTv.setText(tr(R.string.r7_keys_interaction));
            section(tr(R.string.r7_keys_softkeys));
            addRow(new Row("pr", tr(R.string.r7_oem_key_profile_4), null,
                    new StrGet() { @Override public String get() { return keyConfig.profile.name(); } },
                    null,
                    new IntStep() { @Override public void step(int dir) {
                        GarahoKey.OemProfile[] vs = GarahoKey.OemProfile.values();
                        keyConfig.profile = vs[(keyConfig.profile.ordinal() + dir + vs.length) % vs.length]; keyConfig.save();
                    }}));
            addRow(new Row("sk", tr(R.string.r7_softkey_bar_mode), null,
                    new StrGet() { @Override public String get() { return softkeyModeValue(); } },
                    null,
                    new IntStep() { @Override public void step(int dir) {
                        Compat.apply(prefs.edit().putInt("softkey.mode", (prefs.getInt("softkey.mode", 1) + dir + 3) % 3));
                    }}));
            addRow(new Row("sk_idle", tr(R.string.r7_softkey_auto_hide_idle), null,
                    new StrGet() { @Override public String get() { return onOff(prefs.getBoolean("softkey.autoHideIdle", false)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) {
                        Compat.apply(prefs.edit().putBoolean("softkey.autoHideIdle", !prefs.getBoolean("softkey.autoHideIdle", false)));
                    }}));
            addRow(new Row("sk_hide", tr(R.string.r7_softkey_hide_on_home), null,
                    new StrGet() { @Override public String get() {
                        return onOff(prefs.getBoolean("softkey.hideInDefault", prefs.getBoolean("softkey.hideDefault", false)));
                    } },
                    null,
                    new IntStep() { @Override public void step(int dir) {
                        boolean next = !prefs.getBoolean("softkey.hideInDefault", prefs.getBoolean("softkey.hideDefault", false));
                        Compat.apply(prefs.edit().putBoolean("softkey.hideInDefault", next).putBoolean("softkey.hideDefault", next));
                    }}));
            addRow(new Row("kt", tr(R.string.r7_open_live_key_tester), null, null, new Runnable() { @Override public void run() { new KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor, null, null).show(); } }, null));
            addRow(new Row("kl", tr(R.string.r7_learn_left_bottom_softkey), null, null, new Runnable() { @Override public void run() { new KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor, GarahoKey.SOFT_LEFT_BOTTOM, null).show(); } }, null));
            addRow(new Row("kr", tr(R.string.r7_learn_right_bottom_softkey), null, null, new Runnable() { @Override public void run() { new KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor, GarahoKey.SOFT_RIGHT_BOTTOM, null).show(); } }, null));
            addRow(new Row("krs", tr(R.string.r7_reset_key_defaults), null, null, new Runnable() { @Override public void run() { keyConfig.resetDefaults(); cb.onSettingsChanged(); refreshValues(); } }, null));
            section(tr(R.string.r7_focus_navigation_2));
            addRow(new Row("fe", tr(R.string.r7_focus_style_navigation), null,
                    new StrGet() { @Override public String get() { return tr(R.string.r7_style) + "#" + focusConfig.focusStyle; } },
                    new Runnable() { @Override public void run() { push("focus"); } }, null));
        } else if ("drawer".equals(page)) {
            headTv.setText(tr(R.string.r7_app_drawer));
            section(tr(R.string.r7_layout));
            addRow(new Row("dm", tr(R.string.r7_default_view), null,
                    new StrGet() { @Override public String get() { return viewModeValue(); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putInt("garaho.drawer.mode", prefs.getInt("garaho.drawer.mode", 0) == 0 ? 1 : 0)); } }));
            addRow(new Row("dc", tr(R.string.r7_grid_columns), null,
                    new StrGet() { @Override public String get() { return String.valueOf(prefs.getInt("garaho.drawer.cols", 3)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putInt("garaho.drawer.cols", Math.max(2, Math.min(6, prefs.getInt("garaho.drawer.cols", 3) + dir)))); } }));
            section(tr(R.string.r7_sorting));
            addRow(new Row("jp", tr(R.string.r7_jp_gojuon_mode_0_2), null,
                    new StrGet() { @Override public String get() { return String.valueOf(prefs.getInt("garaho.sort.jpMode", 0)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putInt("garaho.sort.jpMode", (prefs.getInt("garaho.sort.jpMode", 0) + dir + 3) % 3)); } }));
        } else if ("grid".equals(page)) {
            headTv.setText(tr(R.string.r7_desktop_layout));
            section(tr(R.string.r7_live_preview));
            addRow(new Row("lp", tr(R.string.r7_hide_ui_full_screen_live_preview), null, null, new Runnable() { @Override public void run() { launchGridPreview(); } }, null));
            section(tr(R.string.r7_grid_presets));
            addRow(new Row("c", tr(R.string.r7_columns_1_8), null,
                    new StrGet() { @Override public String get() { return String.valueOf(prefs.getInt("cols", 3)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { cb.onApplyGrid(Math.max(1, Math.min(8, prefs.getInt("cols", 3) + dir)), prefs.getInt("rows", 4), -1); } }));
            addRow(new Row("r", tr(R.string.r7_rows_1_8), null,
                    new StrGet() { @Override public String get() { return String.valueOf(prefs.getInt("rows", 4)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { cb.onApplyGrid(prefs.getInt("cols", 3), Math.max(1, Math.min(8, prefs.getInt("rows", 4) + dir)), -1); } }));
            addRow(new Row("p1", tr(R.string.r7_apply_preset_3x4_clock_first), null, null, new Runnable() { @Override public void run() { cb.onApplyGrid(3, 4, GarahoGrid.PRESET_CLOCK_FIRST); } }, null));
            addRow(new Row("p2", tr(R.string.r7_apply_preset_3x4_app_first), null, null, new Runnable() { @Override public void run() { cb.onApplyGrid(3, 4, GarahoGrid.PRESET_APP_FIRST); } }, null));
            addRow(new Row("p3", tr(R.string.r7_apply_preset_minimal_transparent), null, null, new Runnable() { @Override public void run() { cb.onApplyGrid(3, 4, GarahoGrid.PRESET_MINIMAL_TRANSPARENT); } }, null));
        } else if ("motion".equals(page)) {
            headTv.setText(tr(R.string.r7_motion_smoothness));
            addRow(new Row("mo", tr(R.string.r7_app_open_close_motion_mask_color), null, null, new Runnable() { @Override public void run() { cb.onOpenMotionEditor(); } }, null));
            addRow(new Row("lp", tr(R.string.r7_low_spec_performance_mode), null,
                    new StrGet() { @Override public String get() { return onOff(focusConfig.lowPerfMode); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { focusConfig.lowPerfMode = !focusConfig.lowPerfMode; focusConfig.save(); } }));
            addRow(new Row("ao", tr(R.string.r7_disable_all_animations), null,
                    new StrGet() { @Override public String get() { return onOff(prefs.getBoolean("motion.allOff", false)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putBoolean("motion.allOff", !prefs.getBoolean("motion.allOff", false))); } }));
        } else if ("widgets".equals(page)) {
            headTv.setText(tr(R.string.r7_widgets_tiles));
            addRow(new Row("ck", tr(R.string.r7_clock_layout_editor), null, null, new Runnable() { @Override public void run() { cb.onOpenClockEditor(); } }, null));
            addRow(new Row("wx", tr(R.string.r7_weather_location_source_6_sources), null, null, new Runnable() { @Override public void run() { cb.onOpenWeatherSettings(); } }, null));
        } else if ("lock".equals(page)) {
            headTv.setText(tr(R.string.r7_notifications_controls_lock_screen));
            section(tr(R.string.r7_control_center));
            addRow(new Row("cc", tr(R.string.r7_open_full_screen_control_center), null, null, new Runnable() { @Override public void run() { dlg.dismiss(); cb.onOpenControlCenter(); } }, null));
            section(tr(R.string.r7_lock_screen_wizard));
            addRow(new Row("le", tr(R.string.r7_enable_keypad_lock_screen_non_security), null,
                    new StrGet() { @Override public String get() { return onOff(prefs.getBoolean("lockscreen.enabled", false)); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putBoolean("lockscreen.enabled", !prefs.getBoolean("lockscreen.enabled", false))); } }));
            addRow(new Row("lm", tr(R.string.r7_keypad_unlock_method), null,
                    new StrGet() { @Override public String get() { return unlockMethodValue(); } },
                    null,
                    new IntStep() { @Override public void step(int dir) { Compat.apply(prefs.edit().putInt("garaho.lock.mode", (prefs.getInt("garaho.lock.mode", 0) + dir + 3) % 3)); } }));
            addRow(new Row("wz", tr(R.string.r7_re_run_8_step_setup_wizard), null, null, new Runnable() { @Override public void run() { dlg.dismiss(); cb.onOpenSetupWizard(); } }, null));
        } else {
            headTv.setText(tr(R.string.r7_system_language_backup));
            section(tr(R.string.r7_backup_language));
            addRow(new Row("bk", tr(R.string.r7_backup_migration_presets), null, null, new Runnable() { @Override public void run() { cb.onOpenBackupPanel(); } }, null));
            addRow(new Row("ps", tr(R.string.r7_64_local_presets), null, null, new Runnable() { @Override public void run() { cb.onOpenPresetsPanel(); } }, null));
            addRow(new Row("lg", tr(R.string.r7_classic_settings_panel_language_more), null, null, new Runnable() { @Override public void run() { dlg.dismiss(); cb.onOpenLegacySettings(); } }, null));
            section(tr(R.string.r7_system_permissions));
            addRow(new Row("pm", tr(R.string.r7_permissions_diagnostics), null, null, new Runnable() { @Override public void run() { cb.onOpenPermissions(); } }, null));
            addRow(new Row("so", tr(R.string.r7_screen_orientation_portrait_default), null,
                    new StrGet() { @Override public String get() { return orientationValue(); } },
                    null,
                    new IntStep() { @Override public void step(int dir) {
                        int next = OrientationPolicy.next(OrientationPolicy.read(prefs), dir);
                        Compat.apply(prefs.edit().putInt(OrientationPolicy.KEY, next));
                        if (activity instanceof Home) ((Home) activity).applyScreenOrientation();
                    } }));
            addRow(new Row("hd", tr(R.string.r7_hidden_apps_manager), null, null, new Runnable() { @Override public void run() { cb.onOpenHiddenApps(); } }, null));
            section(tr(R.string.r7_reset));
            addRow(new Row("rs", tr(R.string.r7_reset_all_settings), null, null, new Runnable() { @Override public void run() { cb.onResetAll(); } }, null));
        }

        float d = activity.getResources().getDisplayMetrics().density;
        int p8 = Math.round(8 * d);
        listBox.removeAllViews(); rowViews.clear(); valViews.clear();
        int rowIndex = 0;
        for (int i = 0; i < displayRows.size(); i++) {
            Object entry = displayRows.get(i);
            if (entry instanceof String) {
                TextView sec = new TextView(activity);
                sec.setText((String) entry);
                sec.setTextSize(11.5f);
                sec.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
                sec.setTextColor(ColorMath.setAlpha(accentColor, 200));
                sec.setPadding(p8, Math.round(7 * d), p8, Math.round(2 * d));
                listBox.addView(sec, new LinearLayout.LayoutParams(-1, -2));
                continue;
            }
            final int idx = rowIndex++;
            final Row item = (Row) entry;
            LinearLayout r = new LinearLayout(activity);
            r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(p8, p8, p8, p8);
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selIdx = idx; syncHighlight(); if (item.onOk != null) item.onOk.run(); }
            });
            TextView bTv = new TextView(activity);
            bTv.setText(item.badge != null ? item.badge : String.valueOf((idx % 9) + 1));
            bTv.setTextSize(11f); bTv.setGravity(Gravity.CENTER); bTv.setTextColor(accentColor);
            bTv.setBackgroundColor(ColorMath.setAlpha(accentColor, 28));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Math.round(22 * d), Math.round(22 * d));
            blp.rightMargin = p8;
            r.addView(bTv, blp);

            TextView tTv = new TextView(activity);
            tTv.setText(item.title); tTv.setTextSize(13.5f); tTv.setTextColor(inkColor); tTv.setTypeface(FontManager.current);
            r.addView(tTv, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView vTv = new TextView(activity);
            vTv.setText(item.val != null ? item.val.get() : "");
            vTv.setTextSize(12f); vTv.setTextColor(ColorMath.setAlpha(inkColor, 180)); vTv.setTypeface(FontManager.current);
            r.addView(vTv);
            valViews.add(vTv); rowViews.add(r);
            listBox.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
        selIdx = Math.max(0, Math.min(selIdx, Math.max(0, currentRows.size() - 1)));
        if (!selStack.isEmpty() && selStack.size() == pageStack.size()) selStack.set(selStack.size() - 1, Integer.valueOf(selIdx));
        syncHighlight();
    }

    private void refreshValues() {
        for (int i = 0; i < currentRows.size(); i++) {
            Row r = currentRows.get(i);
            valViews.get(i).setText(r.val != null ? r.val.get() : "");
        }
    }

    private void syncHighlight() {
        for (int i = 0; i < rowViews.size(); i++) {
            rowViews.get(i).setBackgroundColor(i == selIdx ? ColorMath.setAlpha(accentColor, 58) : Color.TRANSPARENT);
        }
        ensureSelectedVisible();
    }

    /** Keep the focused row visible after D-pad navigation (category pages and smaller screens). */
    private void ensureSelectedVisible() {
        if (scrollView == null || selIdx < 0 || selIdx >= rowViews.size()) return;
        final View v = rowViews.get(selIdx);
        scrollView.post(new Runnable() {
            @Override public void run() {
                if (scrollView.getHeight() <= 0) return;
                if (v.getTop() < scrollView.getScrollY()) scrollView.scrollTo(0, v.getTop());
                else if (v.getBottom() > scrollView.getScrollY() + scrollView.getHeight()) {
                    scrollView.scrollTo(0, Math.max(0, v.getBottom() - scrollView.getHeight()));
                }
            }
        });
    }
}
