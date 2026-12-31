package zes.grh.core.theme;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.compat.CompatFilePicker;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.PanelMotion;
import zes.grh.core.anim.PanelMotionPolicy;
import zes.grh.core.icon.IconPack;
import zes.grh.core.icon.IconStore;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.AppTileEditor;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.IconSizePreview;
import zes.grh.ui.settings.NumberEdit;
import zes.grh.ui.settings.Panel;
import zes.grh.ui.settings.Reset;

/**
 * Pure-Java 1:1 port of the Kotlin VisualEditor: theme, dark mode, wallpapers, dynamic
 * colours, icon packs, custom icons, icon shapes, shadow tuning and the full colour picker.
 *
 * <p>The legacy tier replaces the SAF picker with {@link CompatFilePicker} while keeping the
 * original {@code visual-picker} transfer preferences and the public {@code result()} entry
 * so a Home activity can still hand back content URIs if it wants to.</p>
 */
public final class VisualEditor {
    private static final int WALL = 611;
    private static final int ICON = 612;
    private static final int DYNAMIC_WALL = 613;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final String[] ICON_EXTENSIONS = new String[] {
            "png", "jpg", "jpeg", "webp", "bmp", "gif", "ico"
    };
    private static final String[] WALL_EXTENSIONS = new String[] {
            "png", "jpg", "jpeg", "webp", "bmp", "gif"
    };

    private final Activity a;
    private final SharedPreferences prefs;
    private final Visuals visuals;
    private final IconStore icons;
    private final SharedPreferences transfer;

    private Sheet openTheme = null;
    private IconSizePreview iconPreview = null;

    private interface Action {
        void run();
    }

    private interface IntAction {
        void run(int value);
    }

    private interface BoolAction {
        void run(boolean value);
    }

    private interface Body {
        void run(Sheet sheet);
    }

    public VisualEditor(Activity a, SharedPreferences prefs, Visuals visuals, IconStore icons) {
        this.a = a;
        this.prefs = prefs;
        this.visuals = visuals;
        this.icons = icons;
        this.transfer = a.getSharedPreferences("visual-picker", Context.MODE_PRIVATE);
    }

    public void colorsChanged() {
        if (openTheme != null) openTheme.refresh();
        if (iconPreview != null) iconPreview.refresh();
    }

    private float dp() {
        return a.getResources().getDisplayMetrics().density;
    }

    private int px(int n) {
        return Math.round(n * dp());
    }

    private String text(int id) {
        return a.getString(id);
    }

    private int number(String key, int def) {
        return prefs.getInt("visual." + key, def);
    }

    private boolean bool(String key, boolean def) {
        return prefs.getBoolean("visual." + key, def);
    }

    private void toast(int id) {
        Toast.makeText(a, id, Toast.LENGTH_SHORT).show();
    }

    private void update(String key, Object value) {
        SharedPreferences.Editor e = prefs.edit();
        if (value instanceof Integer) {
            e.putInt("visual." + key, ((Integer) value).intValue());
        } else if (value instanceof Boolean) {
            e.putBoolean("visual." + key, ((Boolean) value).booleanValue());
        } else if (value instanceof String) {
            e.putString("visual." + key, (String) value);
        }
        Compat.applyPrefs(e);
        boolean reset = "pack".equals(key) || "shape".equals(key) || "uniform".equals(key)
                || "zoom".equals(key) || "corner".equals(key) || "tint".equals(key);
        boolean repaint = !reset
                && !"accent".equals(key) && !"labels".equals(key) && !"labelSp".equals(key)
                && !"iconScale".equals(key) && !"iconShadow".equals(key)
                && !"iconShadowIntensity".equals(key) && !"iconShadowOffset".equals(key)
                && !"iconShadowSoft".equals(key) && !"iconShadowAngle".equals(key)
                && !"wallDim".equals(key);
        visuals.update(reset, repaint);
        if (iconPreview != null) iconPreview.refresh();
    }

    /** Effective global dark choice: 0 follows system, 1 light, 2 dark. */
    private int darkModeValue() {
        int raw;
        if (prefs.contains("visual.darkMode")) {
            raw = prefs.getInt("visual.darkMode", 0);
        } else if (number("theme", 0) == DynamicColors.THEME) {
            raw = prefs.getInt("visual.dynamicMode", 0);
        } else {
            raw = 0;
        }
        return Compat.clamp(raw, 0, 2);
    }

    /**
     * Dark mode is global. For the dynamic theme we also mirror it into the legacy
     * visual.dynamicMode key so the old appearance selector stays coherent for users
     * upgrading from a build that only had that key.
     */
    private void setDarkMode(int value) {
        int v = Compat.clamp(value, 0, 2);
        SharedPreferences.Editor e = prefs.edit().putInt("visual.darkMode", v);
        if (number("theme", 0) == DynamicColors.THEME) e.putInt("visual.dynamicMode", v);
        Compat.applyPrefs(e);
        visuals.update(false, true);
        if (iconPreview != null) iconPreview.refresh();
    }

    /** Writes a dialog.* preference; the dialog-corner keys are not under the visual. namespace. */
    private void updateDialog(String key, int value) {
        Compat.applyPrefs(prefs.edit().putInt(key, value));
    }

    private GradientDrawable box(int color) {
        return box(color, 12);
    }

    private GradientDrawable box(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius((float) px(radius));
        d.setColor(color);
        return d;
    }

    private String hex(int c) {
        return String.format(Compat.ROOT, "#%06X", Integer.valueOf(c & 0xFFFFFF));
    }

    private static List<Integer> ints(int... values) {
        ArrayList<Integer> out = new ArrayList<Integer>(values.length);
        for (int i = 0; i < values.length; i++) out.add(Integer.valueOf(values[i]));
        return out;
    }

    private static List<Integer> list(int[] values) {
        ArrayList<Integer> out = new ArrayList<Integer>(values.length);
        for (int i = 0; i < values.length; i++) out.add(Integer.valueOf(values[i]));
        return out;
    }

    private static Integer parseHex(EditText input) {
        CharSequence rawText = input.getText();
        String s = rawText != null ? rawText.toString() : "";
        s = s.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() != 6) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            char lower = Character.toLowerCase(c);
            if (!Character.isDigit(c) && (lower < 'a' || lower > 'f')) return null;
        }
        try {
            return Integer.valueOf(Material.rgb(Integer.parseInt(s, 16)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean containsIgnoreCase(String value, String query) {
        int max = value.length() - query.length();
        for (int i = 0; i <= max; i++) {
            if (value.regionMatches(true, i, query, 0, query.length())) return true;
        }
        return false;
    }

    /** TextView.setLetterSpacing is API 21+; reach it reflectively so the dex stays API 14 clean. */
    private static void setLetterSpacing(TextView view, float spacing) {
        if (Build.VERSION.SDK_INT < 21) return;
        try {
            TextView.class.getMethod("setLetterSpacing", float.class)
                    .invoke(view, Float.valueOf(spacing));
        } catch (Throwable ignored) {}
    }

    private static final class OpenedPack {
        final IconPack pack;
        final List<String> names;

        OpenedPack(IconPack pack, List<String> names) {
            this.pack = pack;
            this.names = names;
        }
    }

    private static final class StringListRef {
        List<String> value;

        StringListRef(List<String> value) {
            this.value = value;
        }
    }

    // ------------------------------------------------------------------------------------
    // Sheet: the shared scrolling dialog / inline host used by every VisualEditor screen.
    // ------------------------------------------------------------------------------------

    private final class Sheet {
        private final int title;
        private final LinearLayout host;
        private final Body body;
        final Dialog dialog;
        final LinearLayout column;
        final ScrollView scroll;
        private final LinearLayout outer;
        private final LinearLayout bar;

        Sheet(int title, LinearLayout host, Body body) {
            this.title = title;
            this.host = host;
            this.body = body;
            this.dialog = new Dialog(a);
            this.column = new LinearLayout(a);
            column.setOrientation(LinearLayout.VERTICAL);
            this.scroll = new ScrollView(a);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(column, MATCH, WRAP);
            this.outer = new LinearLayout(a);
            this.bar = new LinearLayout(a);

            if (host == null) dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            outer.setOrientation(LinearLayout.VERTICAL);
            Compat.setBackground(outer, box(paper(), DialogCorners.radiusDp(prefs)));
            outer.setPadding(px(22), px(12), px(22), px(16));
            outer.addView(bar, MATCH, WRAP);
            if (host == null) {
                outer.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP, 1f));
                dialog.setContentView(outer);
                CompatDialogChrome.applyWindowFix(dialog);
                Window window = dialog.getWindow();
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    Compat.setDimAmount(window, 0f);
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                }
                dialog.setCanceledOnTouchOutside(true);
                refresh();
                if (a instanceof Home) {
                    ((Home) a).showDialogKeepingBars(dialog);
                } else {
                    CompatDialogChrome.show(dialog);
                }
                CompatDialogChrome.applyWindowFix(dialog);
                DisplayMetrics dm = a.getResources().getDisplayMetrics();
                Window shown = dialog.getWindow();
                if (shown != null) {
                    shown.setLayout(Math.min(px(500), dm.widthPixels - px(20)), WRAP);
                }
                // Settings internal sub-pages/pickers are strictly 0 ms instant (no enter
                // fade/scale); only top-level main panels use the PanelMotion slide engine.
                Compat.setViewAlpha(outer, 1f);
                Compat.setViewScale(outer, 1f, 1f);
            } else {
                scroll.removeView(column);
                outer.addView(column, MATCH, WRAP);
                refresh();
                host.addView(outer, MATCH, WRAP);
            }
        }

        private boolean dark() {
            return ColorMath.calculateLuminance(visuals.getInk()) > .5;
        }

        private int paper() {
            DynamicColors colors = visuals.getColors();
            if (colors != null) return Material.rgb(colors.face);
            return dark() ? Material.rgb(0x202226) : Material.rgb(0xFAFAFA);
        }

        private int ink() {
            DynamicColors colors = visuals.getColors();
            if (colors != null) return colors.ink;
            return dark() ? Material.rgb(0xF3F5F7) : Material.rgb(0x1D2025);
        }

        private int muted() {
            return ColorMath.blendARGB(ink(), paper(), .31f);
        }

        private int faint() {
            return ColorMath.blendARGB(paper(), ink(), .055f);
        }

        private int accent() {
            if (ColorMath.calculateContrast(visuals.getAccent(), paper()) < 2.1) {
                return ColorMath.blendARGB(visuals.getAccent(), ink(), .50f);
            }
            return visuals.getAccent();
        }

        void onClosed(final Action action) {
            if (host == null) {
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface d) {
                        action.run();
                    }
                });
            } else {
                Compat.addOnAttachStateChangeListener(outer, new Compat.AttachStateListener() {
                    @Override
                    public void onAttachedToWindow(View v) {}

                    @Override
                    public void onDetachedFromWindow(View v) {
                        Compat.removeOnAttachStateChangeListener(v, this);
                        action.run();
                    }
                });
            }
        }

        void refresh() {
            final int oldY = scroll.getScrollY();
            Compat.setBackground(outer, box(paper(), DialogCorners.radiusDp(prefs)));
            bar.removeAllViews();
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(0, px(2), 0, px(4));
            bar.addView(label(text(title), 24f), new LinearLayout.LayoutParams(0, WRAP, 1f));
            if (host == null) {
                TextView done = label(text(R.string.v_done), 15f, accent());
                done.setPadding(px(16), 0, px(2), 0);
                done.setMinHeight(px(48));
                done.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dialog.dismiss();
                    }
                });
                Fx.press(done, prefs, .94f);
                bar.addView(done);
            }
            column.removeAllViews();
            body.run(this);
            if (oldY != 0) {
                scroll.post(new Runnable() {
                    @Override
                    public void run() {
                        scroll.scrollTo(0, oldY);
                    }
                });
            }
        }

        TextView label(String value) {
            return label(value, 15f, ink());
        }

        TextView label(String value, float sp) {
            return label(value, sp, ink());
        }

        TextView label(String value, float sp, int tint) {
            TextView view = new TextView(a);
            view.setTypeface(FontManager.current);
            view.setText(value);
            view.setTextSize(sp);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setTextColor(tint);
            return view;
        }

        void heading(int id) {
            TextView view = label(text(id), 13.5f, accent());
            view.setTypeface(FontManager.current, Typeface.BOLD);
            setLetterSpacing(view, .03f);
            view.setPadding(0, px(20), 0, px(7));
            column.addView(view, MATCH, WRAP);
        }

        /** Reference-style radio rows grouped inside one soft card (no divider lines). */
        void radioGroup(List<Integer> items, int current, final IntAction select) {
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            Compat.setBackground(card, box(faint(), 16));
            card.setPadding(px(5), px(5), px(5), px(5));
            for (int i = 0; i < items.size(); i++) {
                final int index = i;
                boolean checked = i == current;
                TextView row = label((checked ? "●  " : "○  ") + text(items.get(i).intValue()),
                        checked ? 15.5f : 15f, checked ? accent() : ink());
                row.setPadding(px(14), px(12), px(14), px(12));
                row.setMinHeight(px(52));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        select.run(index);
                    }
                });
                Fx.press(row, prefs, .97f);
                card.addView(row, MATCH, WRAP);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.topMargin = px(5);
            column.addView(card, params);
        }

        void note(int id) {
            note(text(id));
        }

        void note(String value) {
            TextView view = label(value, 13f, muted());
            view.setLineSpacing((float) px(2), 1f);
            view.setPadding(0, px(6), 0, px(9));
            column.addView(view, MATCH, WRAP);
        }

        void action(String name, final Action onTap) {
            action(name, false, onTap);
        }

        void action(String name, boolean selected, final Action onTap) {
            TextView view = label(name);
            Compat.setBackground(view, box(selected
                    ? ColorMath.blendARGB(paper(), accent(), .19f) : faint()));
            view.setPadding(px(16), px(12), px(16), px(12));
            view.setMinHeight(px(48));
            view.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onTap.run();
                }
            });
            Fx.press(view, prefs, .96f);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.topMargin = px(6);
            column.addView(view, params);
        }

        void toggle(int id, boolean value, final BoolAction commit) {
            ToggleSwitch sw = new ToggleSwitch(a, accent(), muted(), ink(), px(10), dp());
            sw.setText(a.getString(id));
            sw.setTextSize(15f);
            sw.setTypeface(FontManager.current);
            sw.setTextColor(ink());
            sw.setChecked(value);
            sw.setMinHeight(px(56));
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean v) {
                    commit.run(v);
                }
            });
            Fx.press(sw, prefs, .985f);
            column.addView(sw, MATCH, WRAP);
        }

        void choices(List<Integer> items, int current, final IntAction select) {
            choices(items, current, 3, select);
        }

        void choices(List<Integer> items, int current, int count, final IntAction select) {
            for (int start = 0; start < items.size(); start += count) {
                LinearLayout row = new LinearLayout(a);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
                rowParams.topMargin = px(5);
                column.addView(row, rowParams);
                int limit = Math.min(items.size(), start + count);
                for (int i = start; i < limit; i++) {
                    final int index = i;
                    boolean checked = current == i;
                    int fg = ColorMath.calculateLuminance(accent()) > .2
                            ? Material.rgb(0x111317) : Color.WHITE;
                    TextView cell = label(text(items.get(i).intValue()), 14f, checked ? fg : ink());
                    Compat.setBackground(cell, box(checked ? accent() : faint(), 10));
                    cell.setGravity(Gravity.CENTER);
                    cell.setSelected(checked);
                    cell.setMinHeight(px(46));
                    cell.setPadding(px(3), px(4), px(3), px(4));
                    cell.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            select.run(index);
                        }
                    });
                    Fx.press(cell, prefs, .95f);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH, 1f);
                    if (i > start) params.leftMargin = px(4);
                    row.addView(cell, params);
                }
            }
        }

        SeekBar slider(int id, int from, int to, int initial, String unit, IntAction commit) {
            return slider(id, from, to, initial, unit, false, commit);
        }

        SeekBar slider(
                final int id, final int from, final int to, int initial, final String unit,
                final boolean live, final IntAction commit) {
            LinearLayout row = new LinearLayout(a);
            row.setPadding(0, px(11), 0, 0);
            final int[] current = new int[] { Compat.clamp(initial, from, to) };
            final TextView value = label(current[0] + unit, 14f, muted());
            row.addView(label(text(id)), new LinearLayout.LayoutParams(0, WRAP, 1f));
            row.addView(value);
            column.addView(row, MATCH, WRAP);
            final SeekBar bar = new SeekBar(a);
            bar.setMax(to - from);
            bar.setProgress(current[0] - from);
            bar.setContentDescription(text(id));
            Compat.tintSeekBar(bar, accent());
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                boolean tracking = false;

                @Override
                public void onProgressChanged(SeekBar seek, int n, boolean user) {
                    current[0] = n + from;
                    value.setText(current[0] + unit);
                    if (user && (live || !tracking)) commit.run(current[0]);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seek) {
                    tracking = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar seek) {
                    tracking = false;
                    if (!live) commit.run(seek.getProgress() + from);
                }
            });
            NumberEdit.attach(
                    value, a, text(id), unit, from, to,
                    new NumberEdit.IntSupplier() {
                        @Override
                        public int get() {
                            return current[0];
                        }
                    },
                    ink(), accent(),
                    new NumberEdit.IntConsumer() {
                        @Override
                        public void accept(int v) {
                            bar.setProgress(v - from);
                            current[0] = v;
                            value.setText(v + unit);
                            commit.run(v);
                        }
                    });
            column.addView(bar, MATCH, px(42));
            return bar;
        }

        void parameter(int id, String key, int from, int to, int def, String unit) {
            parameter(id, key, from, to, def, unit, null);
        }

        void parameter(
                final int id, final String key, final int from, final int to,
                final int def, final String unit, final Action after) {
            slider(id, from, to, Compat.clamp(number(key, def), from, to), unit, false,
                    new IntAction() {
                        @Override
                        public void run(int value) {
                            update(key, value);
                            if (after != null) after.run();
                        }
                    });
        }

        /** Rebuilds only the sheet's outer frame so live changes follow the shared dialog radius. */
        void applyDialogCorner() {
            Compat.setBackground(outer, box(paper(), DialogCorners.radiusDp(prefs)));
        }

        /**
         * "Dialog corner radius": a 3-way source plus the independent slider. Every change is
         * persisted at once; mode changes rebuild this sheet and the outer frame is re-read
         * through DialogCorners, so the open dialog reflects it without closing.
         */
        void dialogCorner() {
            heading(R.string.dialog_radius_heading);
            note(R.string.dialog_radius_hint);
            final int mode = DialogCorners.mode(prefs);
            radioGroup(ints(
                    R.string.dialog_radius_mode_independent,
                    R.string.dialog_radius_mode_tile,
                    R.string.dialog_radius_mode_icon), mode, new IntAction() {
                @Override
                public void run(int it) {
                    updateDialog(DialogCorners.MODE_KEY, it);
                    refresh();
                }
            });
            if (mode == DialogCorners.MODE_INDEPENDENT) {
                final int current = prefs.getInt(DialogCorners.RADIUS_KEY, DialogCorners.DEFAULT_DP);
                slider(R.string.dialog_radius_slider, DialogCorners.MIN_DP, DialogCorners.MAX_DP,
                        current, " dp", true, new IntAction() {
                            @Override
                            public void run(int value) {
                                updateDialog(DialogCorners.RADIUS_KEY, value);
                                applyDialogCorner();
                            }
                        });
            } else {
                note(a.getString(R.string.dialog_radius_following,
                        Integer.valueOf(DialogCorners.radiusDp(prefs))));
            }
            toggle(R.string.dialog_corners_disable, DialogCorners.disabled(prefs), new BoolAction() {
                @Override
                public void run(boolean disabled) {
                    Compat.applyPrefs(prefs.edit().putBoolean(DialogCorners.DISABLED_KEY, disabled));
                    applyDialogCorner();
                    Panel.refreshAllChrome();
                }
            });
            note(R.string.dialog_corners_disable_hint);
        }

        void color(int id, String key, int def) {
            color(id, key, def, Collections.emptyList());
        }

        void color(final int id, final String key, int def, List<Integer> palette) {
            final int current = Material.rgb(number(key, def));
            heading(id);
            if (palette != null && !palette.isEmpty()) {
                int columns = palette.size() > 5 ? 5 : palette.size();
                for (int start = 0; start < palette.size(); start += columns) {
                    LinearLayout row = new LinearLayout(a);
                    int limit = Math.min(palette.size(), start + columns);
                    for (int index = start; index < limit; index++) {
                        final int v = palette.get(index).intValue();
                        final int foreground = ColorMath.calculateLuminance(v) > .2
                                ? Color.BLACK : Color.WHITE;
                        final String value = hex(v);
                        TextView cell = label(v == current ? "✓" : "", 16f, foreground);
                        cell.setContentDescription(value);
                        cell.setSelected(v == current);
                        cell.setGravity(Gravity.CENTER);
                        GradientDrawable swatch = box(v, 9);
                        swatch.setStroke(px(1), ColorMath.setAlphaComponent(ink(), 30));
                        Compat.setBackground(cell, swatch);
                        cell.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View x) {
                                update(key, v);
                                refresh();
                            }
                        });
                        Fx.press(cell, prefs, .93f);
                        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, px(42), 1f);
                        params.setMargins(px(2), px(2), px(2), px(2));
                        row.addView(cell, params);
                    }
                    column.addView(row, MATCH, WRAP);
                }
            }
            action(text(R.string.v_color) + "     " + hex(current), new Action() {
                @Override
                public void run() {
                    picker(current, new IntAction() {
                        @Override
                        public void run(int value) {
                            update(key, value);
                            refresh();
                        }
                    });
                }
            });
        }

        void dynamicEditor() {
            final int palette = Compat.clamp(number("dynamicPalette", 0), 0, DynamicColors.MAX_SOURCE);
            final int mode = darkModeValue();
            final DynamicColors colors = visuals.getColors();
            if (colors == null) return;
            heading(R.string.v_appearance);
            choices(ints(R.string.v_system, R.string.v_day, R.string.v_night), mode,
                    new IntAction() {
                        @Override
                        public void run(int it) {
                            setDarkMode(it);
                            refresh();
                        }
                    });
            heading(R.string.v_palette);
            choices(ints(R.string.v_system_colors, R.string.v_seed, R.string.v_manual), palette,
                    new IntAction() {
                        @Override
                        public void run(int it) {
                            update("dynamicPalette", it);
                            refresh();
                        }
                    });
            if (palette == 0) {
                note(colors.fromSystem ? R.string.v_system_dynamic : R.string.v_fallback);
            }
            if (palette == 1 || (palette == 0 && !colors.fromSystem)) {
                color(R.string.v_seed, "dynamicSeed", DynamicColors.defaultSeed, list(Material.accents));
            }
            if (palette == 2) {
                note(R.string.v_dynamic_contrast);
                color(R.string.v_base, "dynamicBase", DynamicColors.defaultBase, list(Material.flatBases));
                color(R.string.v_face, "dynamicFace", DynamicColors.defaultFace);
                color(R.string.v_accent, "dynamicAccent", DynamicColors.defaultSeed, list(Material.accents));
            }
            final LinearLayout paletteRow = new LinearLayout(a);
            Compat.setBackground(paletteRow, box(colors.base));
            paletteRow.setPadding(px(10), px(10), px(10), px(10));
            final TextView tile = label(text(R.string.v_face), 14f, colors.ink);
            Compat.setBackground(tile, box(colors.face, 8));
            tile.setGravity(Gravity.CENTER);
            paletteRow.addView(tile, new LinearLayout.LayoutParams(0, px(44), 1f));
            TextView accentLabel = label(text(R.string.v_accent), 14f, colors.accent);
            accentLabel.setGravity(Gravity.CENTER);
            paletteRow.addView(accentLabel, new LinearLayout.LayoutParams(0, px(44), 1f));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(MATCH, WRAP);
            rowParams.topMargin = px(12);
            column.addView(paletteRow, rowParams);
            slider(R.string.v_opacity, 0, 100, number("dynamicAlpha", 100), "%", new IntAction() {
                @Override
                public void run(int it) {
                    update("dynamicAlpha", it);
                    DynamicColors next = visuals.getColors();
                    if (next != null) Compat.setBackground(tile, box(next.face, 8));
                }
            });
        }
    }

    // ------------------------------------------------------------------------------------
    // Colour picker
    // ------------------------------------------------------------------------------------

    private void picker(final int current, final IntAction commit) {
        boolean dark = ColorMath.calculateLuminance(visuals.getInk()) > 0.5;
        int surfaceBg = visuals.getColors() != null ? (visuals.getColors().face | 0xFF000000) : (dark ? 0xFF202226 : 0xFFFAFAFA);
        zes.grh.core.keypad.GarahoKey.KeyConfig kc = new zes.grh.core.keypad.GarahoKey.KeyConfig(prefs);
        new zes.grh.garaho.KeypadColorEditor(
            a, prefs, kc, text(R.string.v_color),
            current | 0xFF000000, current | 0xFF000000,
            false, false, surfaceBg, visuals.getInk(), visuals.getAccent(),
            new zes.grh.garaho.KeypadColorEditor.OnCommit() {
                @Override public void onCommit(int chosen) {
                    if (chosen != 0) commit.run(chosen | 0xFF000000);
                }
            }
        ).show();
    }

    // ------------------------------------------------------------------------------------
    // Theme settings
    // ------------------------------------------------------------------------------------

    public void themeSettings() {
        themeSettings(null);
    }

    // ------------------------------------------------------------------------------------
    // Home / Drawer text colour and panel motion
    // ------------------------------------------------------------------------------------

    private void writeRawPref(String key, int value) {
        Compat.applyPrefs(prefs.edit().putInt(key, value));
        visuals.update(false, true);
    }

    private void writeRawPref(String key, boolean value) {
        Compat.applyPrefs(prefs.edit().putBoolean(key, value));
        visuals.update(false, true);
    }

    /** Home text colour: Theme default (theme ink) or Custom RGB. */
    private void homeTextEditor(final Sheet s) {
        final int mode = prefs.getInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_THEME_DEFAULT);
        s.choices(ints(R.string.dsh_text_theme_default, R.string.dsh_text_custom),
                mode == TextColorPolicy.MODE_CUSTOM ? 1 : 0, 2, new IntAction() {
                    @Override
                    public void run(int it) {
                        writeRawPref(TextColorPolicy.KEY_HOME_MODE,
                                it == 1 ? TextColorPolicy.MODE_CUSTOM : TextColorPolicy.MODE_THEME_DEFAULT);
                        s.refresh();
                    }
                });
        if (mode == TextColorPolicy.MODE_CUSTOM) textColorEditor(s, false);
    }

    /** Drawer text colour: Follow Home (default) or an independent RGB colour. */
    private void drawerTextEditor(final Sheet s) {
        final boolean follow = prefs.getBoolean(TextColorPolicy.KEY_DRAWER_FOLLOW,
                TextColorPolicy.DEFAULT_DRAWER_FOLLOW);
        s.choices(ints(R.string.dsh_follow_home, R.string.dsh_independent), follow ? 0 : 1, 2,
                new IntAction() {
                    @Override
                    public void run(int it) {
                        writeRawPref(TextColorPolicy.KEY_DRAWER_FOLLOW, it == 0);
                        s.refresh();
                    }
                });
        if (!follow) textColorEditor(s, true);
    }

    /** RGB 3-primary sliders + preset swatches + live "Aa 123" sample and #RRGGBB value. */
    private void textColorEditor(final Sheet s, final boolean drawer) {
        final String kr = drawer ? TextColorPolicy.KEY_DRAWER_R : TextColorPolicy.KEY_HOME_R;
        final String kg = drawer ? TextColorPolicy.KEY_DRAWER_G : TextColorPolicy.KEY_HOME_G;
        final String kb = drawer ? TextColorPolicy.KEY_DRAWER_B : TextColorPolicy.KEY_HOME_B;
        final int[] rgb = new int[] {
                Compat.clamp(prefs.getInt(kr, TextColorPolicy.DEFAULT_R), 0, 255),
                Compat.clamp(prefs.getInt(kg, TextColorPolicy.DEFAULT_G), 0, 255),
                Compat.clamp(prefs.getInt(kb, TextColorPolicy.DEFAULT_B), 0, 255)
        };
        final LinearLayout swatchRow = new LinearLayout(a);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        swatchRow.setGravity(Gravity.CENTER_VERTICAL);
        swatchRow.setPadding(0, px(8), 0, px(2));
        final GradientDrawable chipBg = new GradientDrawable();
        chipBg.setCornerRadius(px(6));
        chipBg.setStroke(Math.max(1, px(1)), ColorMath.blendARGB(s.ink(), s.paper(), .35f));
        final View chip = new View(a);
        Compat.setBackground(chip, chipBg);
        swatchRow.addView(chip, new LinearLayout.LayoutParams(px(44), px(28)));
        final TextView hexView = s.label(
                TextColorPolicy.hex(TextColorPolicy.rgb(rgb[0], rgb[1], rgb[2])), 15f, s.ink());
        LinearLayout.LayoutParams hexLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        hexLp.leftMargin = px(12);
        swatchRow.addView(hexView, hexLp);
        final TextView sample = s.label("Aa 123", 22f, TextColorPolicy.rgb(rgb[0], rgb[1], rgb[2]));
        sample.setTypeface(FontManager.current, Typeface.BOLD);
        LinearLayout.LayoutParams sampleLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        sampleLp.leftMargin = px(14);
        swatchRow.addView(sample, sampleLp);
        s.column.addView(swatchRow, MATCH, WRAP);
        final Runnable sync = new Runnable() {
            @Override
            public void run() {
                int c = TextColorPolicy.rgb(rgb[0], rgb[1], rgb[2]);
                chipBg.setColor(c);
                hexView.setText(TextColorPolicy.hex(c));
                sample.setTextColor(c);
            }
        };
        s.column.addView(s.label(text(R.string.dsh_text_presets), 13f, s.muted()), MATCH, WRAP);
        final int[] presets = new int[] { 0xFFFFFF, 0x15171A, 0x1E88E5, 0xE53935, 0xFACC15, 0x43A047 };
        final SeekBar[] bars = new SeekBar[3];
        LinearLayout presetRow = new LinearLayout(a);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, px(4), 0, px(2));
        for (int i = 0; i < presets.length; i++) {
            final int preset = presets[i];
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(px(7));
            bg.setColor(0xFF000000 | preset);
            bg.setStroke(Math.max(1, px(1)), ColorMath.blendARGB(s.ink(), s.paper(), .28f));
            View sw = new View(a);
            Compat.setBackground(sw, bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(32), 1f);
            if (i > 0) lp.leftMargin = px(5);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rgb[0] = TextColorPolicy.red(preset);
                    rgb[1] = TextColorPolicy.green(preset);
                    rgb[2] = TextColorPolicy.blue(preset);
                    if (bars[0] != null) bars[0].setProgress(rgb[0]);
                    if (bars[1] != null) bars[1].setProgress(rgb[1]);
                    if (bars[2] != null) bars[2].setProgress(rgb[2]);
                    Compat.applyPrefs(prefs.edit().putInt(kr, rgb[0]).putInt(kg, rgb[1]).putInt(kb, rgb[2]));
                    visuals.update(false, true);
                    sync.run();
                }
            });
            presetRow.addView(sw, lp);
        }
        s.column.addView(presetRow, MATCH, WRAP);
        bars[0] = s.slider(R.string.dsh_red, 0, 255, rgb[0], "", true, new IntAction() {
            @Override
            public void run(int it) {
                rgb[0] = Compat.clamp(it, 0, 255);
                writeRawPref(kr, rgb[0]);
                sync.run();
            }
        });
        bars[1] = s.slider(R.string.dsh_green, 0, 255, rgb[1], "", true, new IntAction() {
            @Override
            public void run(int it) {
                rgb[1] = Compat.clamp(it, 0, 255);
                writeRawPref(kg, rgb[1]);
                sync.run();
            }
        });
        bars[2] = s.slider(R.string.dsh_blue, 0, 255, rgb[2], "", true, new IntAction() {
            @Override
            public void run(int it) {
                rgb[2] = Compat.clamp(it, 0, 255);
                writeRawPref(kb, rgb[2]);
                sync.run();
            }
        });
    }

    /** Top-level main panel open/close style + duration (motion.panel* preferences). */
    private void panelMotionEditor(final Sheet s) {
        s.heading(R.string.dsh_panel_motion);
        s.note(R.string.dsh_panel_motion_hint);
        s.column.addView(s.label(text(R.string.dsh_panel_open_style), 13f, s.muted()), MATCH, WRAP);
        s.choices(ints(R.string.dsh_panel_instant, R.string.dsh_panel_slide, R.string.dsh_panel_fade),
                PanelMotion.openStyle(prefs), 3, new IntAction() {
                    @Override
                    public void run(int it) {
                        Compat.applyPrefs(prefs.edit().putInt(PanelMotionPolicy.KEY_OPEN_STYLE, it));
                        s.refresh();
                    }
                });
        s.column.addView(s.label(text(R.string.dsh_panel_close_style), 13f, s.muted()), MATCH, WRAP);
        s.choices(ints(R.string.dsh_panel_instant, R.string.dsh_panel_slide, R.string.dsh_panel_fade),
                PanelMotion.closeStyle(prefs), 3, new IntAction() {
                    @Override
                    public void run(int it) {
                        Compat.applyPrefs(prefs.edit().putInt(PanelMotionPolicy.KEY_CLOSE_STYLE, it));
                        s.refresh();
                    }
                });
        s.slider(R.string.dsh_panel_duration, PanelMotionPolicy.MIN_DURATION, PanelMotionPolicy.MAX_DURATION,
                PanelMotion.duration(prefs), " ms", true, new IntAction() {
                    @Override
                    public void run(int it) {
                        Compat.applyPrefs(prefs.edit().putInt(PanelMotionPolicy.KEY_DURATION,
                                Compat.clamp(it, PanelMotionPolicy.MIN_DURATION, PanelMotionPolicy.MAX_DURATION)));
                    }
                });
    }

    public void themeSettings(final LinearLayout host) {
        if (host == null && openTheme != null) openTheme.dialog.dismiss();
        final Sheet current = new Sheet(R.string.v_theme, host, new Body() {
            @Override
            public void run(final Sheet s) {
                // 0 Flat, 1 Neumorphism, 2 Glass, 4 Modern, 3 legacy Dynamic (shown last).
                final int theme = ThemePolicy.normalizeTheme(number("theme", 0));
                final boolean dynamic = theme == DynamicColors.THEME;
                final boolean modern = ThemePolicy.isModern(theme);
                s.note(R.string.settings_theme_live);
                s.heading(R.string.v_theme);
                int themeChoice = ThemePolicy.choiceIndex(theme);
                if (themeChoice < 0) themeChoice = 0;
                s.choices(ints(R.string.v_flat, R.string.v_neo, R.string.v_glass,
                                R.string.dsh_v_modern, R.string.v_dynamic),
                        themeChoice, 2, new IntAction() {
                            @Override
                            public void run(int it) {
                                update("theme", ThemePolicy.themeAtChoice(it));
                                s.refresh();
                            }
                        });
                s.heading(R.string.v_dark_mode);
                s.note(R.string.v_dark_hint);
                final int darkChoice = darkModeValue();
                s.radioGroup(ints(R.string.v_dark_follow, R.string.v_dark_light, R.string.v_dark_dark),
                        darkChoice, new IntAction() {
                            @Override
                            public void run(int it) {
                                setDarkMode(it);
                                s.refresh();
                            }
                        });
                s.heading(R.string.settings_theme_shape);
                s.parameter(R.string.v_corner, dynamic ? "dynamicRadius" : "radius", 0, 240, 0, " dp",
                        new Action() {
                            @Override
                            public void run() {
                                if (DialogCorners.mode(prefs) == DialogCorners.MODE_TILE) s.refresh();
                            }
                        });
                s.dialogCorner();
                if (theme != 1) {
                    final String wallKey = dynamic ? "dynamicWall" : "wall";
                    // Modern defaults to the system wallpaper; other materials keep solid.
                    final int wall = Compat.clamp(number(wallKey, modern ? 1 : 0), 0, 2);
                    final int picker = dynamic ? DYNAMIC_WALL : WALL;
                    final Sheet editedSheet = s;
                    s.heading(R.string.v_wall);
                    s.choices(ints(theme == 2 ? R.string.v_mist : R.string.v_solid,
                            R.string.v_system, R.string.v_file), wall, new IntAction() {
                        @Override
                        public void run(int it) {
                            if (it == 2) {
                                AsyncPool.ioToMain(new AsyncPool.Producer<Boolean>() {
                                    @Override
                                    public Boolean run() {
                                        return Boolean.valueOf(Backdrop.image(a, dynamic).isFile());
                                    }
                                }, new AsyncPool.Consumer<Boolean>() {
                                    @Override
                                    public void accept(Boolean exists) {
                                        if (editedSheet != openTheme) return;
                                        if (exists != null && exists.booleanValue() && wall != 2) {
                                            update(wallKey, 2);
                                            editedSheet.refresh();
                                        } else {
                                            if (host == null) editedSheet.dialog.dismiss();
                                            open(picker);
                                        }
                                    }
                                });
                                return;
                            }
                            update(wallKey, it);
                            s.refresh();
                        }
                    });
                    if (wall == 2) {
                        s.action(text(R.string.v_select), new Action() {
                            @Override
                            public void run() {
                                if (host == null) s.dialog.dismiss();
                                open(picker);
                            }
                        });
                    }
                    if (wall == 2) {
                        s.slider(R.string.v_wall_dim, 0, 100, number("wallDim", 0), "%", true,
                                new IntAction() {
                                    @Override
                                    public void run(int it) {
                                        update("wallDim", it);
                                    }
                                });
                        s.note(R.string.v_wall_dim_hint);
                    }
                    if (wall == 1 && theme == 2) s.note(R.string.v_wall_hint);
                    if (wall != 0 && dynamic) s.note(R.string.v_wall_tint);
                    if (wall == 0 && (theme == 0 || modern)) {
                        s.color(R.string.v_base, "base", Material.flatBases[0], list(Material.flatBases));
                    }
                }
                switch (theme) {
                    case DynamicColors.THEME:
                        s.dynamicEditor();
                        break;
                    case 0:
                        s.heading(R.string.settings_theme_surface);
                        s.color(R.string.v_face, "face", Material.rgb(0xFAFAFA),
                                ints(Material.rgb(0xFAFAFA), Material.rgb(0xD1D5DB),
                                        Material.rgb(0x30343A)));
                        s.parameter(R.string.v_opacity, "alpha", 0, 100, 100, "%");
                        break;
                    case 1: {
                        s.heading(R.string.settings_theme_lighting);
                        final int neo = Compat.clamp(number("neo", 0), 0, 9);
                        s.heading(R.string.v_neo_base);
                        s.choices(ints(R.string.v_light, R.string.v_gray, R.string.v_dark,
                                R.string.v_white, R.string.v_black, R.string.neo_custom),
                                neo < 3 ? neo : (neo < 6 ? 3 : (neo < 9 ? 4 : 5)),
                                new IntAction() {
                                    @Override
                                    public void run(int it) {
                                        update("neo", it >= 3 ? (it - 2) * 3 : it);
                                        s.refresh();
                                    }
                                });
                        if (visuals.isDark()) s.note(R.string.v_dark_neo_note);
                        if (neo == 9) {
                            s.color(R.string.v_base, "neoBase", Material.neoBases[0],
                                    ints(Material.neoBases[0], Material.neoBases[1], Material.neoBases[2],
                                            Material.rgb(0xDCE8E6), Material.rgb(0xEADDD8)));
                        }
                        if (neo >= 3 && neo <= 8) {
                            List<Integer> white = ints(R.string.v_a_white, R.string.v_b_white,
                                    R.string.v_c_white);
                            List<Integer> black = ints(R.string.v_a_black, R.string.v_b_black,
                                    R.string.v_c_black);
                            s.choices(neo < 6 ? white : black, neo % 3, 1, new IntAction() {
                                @Override
                                public void run(int it) {
                                    update("neo", (neo < 6 ? 3 : 6) + it);
                                    s.refresh();
                                }
                            });
                        }
                        s.parameter(R.string.neo_shadow, "shadow", 0, 200, 100, "%");
                        s.parameter(R.string.neo_gloss, "gloss", 0, 200, 100, "%");
                        s.parameter(R.string.v_depth, "offset", 0, 24, 6, " dp");
                        s.parameter(R.string.v_soft, "soft", 0, 36, 10, " dp");
                        s.parameter(R.string.v_angle, "angle", 0, 360, 315, "°");
                        s.parameter(R.string.v_press, "press", 0, 100, 80, "%");
                        s.action(text(R.string.reset_lights), new Action() {
                            @Override
                            public void run() {
                                Reset.confirm(a, Reset.Group.SHADOW, new Runnable() {
                                    @Override
                                    public void run() {
                                        s.refresh();
                                    }
                                });
                            }
                        });
                        break;
                    }
                    case 4: {
                        s.note(R.string.dsh_modern_hint);
                        s.heading(R.string.settings_theme_surface);
                        s.color(R.string.v_face, "face", Material.rgb(0xFAFAFA),
                                ints(Material.rgb(0xFAFAFA), Material.rgb(0xD1D5DB),
                                        Material.rgb(0x30343A)));
                        s.parameter(R.string.v_opacity, "alpha", 0, 100, 0, "%");
                        break;
                    }
                    default: {
                        s.heading(R.string.settings_theme_frost);
                        s.parameter(R.string.v_frost, "frost", 0, 100, 53, "%");
                        final boolean enabled = bool("blur", !Compat.LOW_RAM);
                        s.toggle(R.string.v_blur, enabled, new BoolAction() {
                            @Override
                            public void run(boolean it) {
                                update("blur", it);
                                s.refresh();
                            }
                        });
                        if (enabled) {
                            s.parameter(R.string.v_blur_radius, "blurRadius", 0, 64, 18, " dp");
                            s.parameter(R.string.v_saturation, "saturation", 0, 160, 65, "%");
                        }
                        break;
                    }
                }
                if (!dynamic) {
                    s.color(R.string.v_accent, "accent", Material.accents[5], list(Material.accents));
                }
                s.heading(R.string.dsh_text_color);
                s.note(R.string.dsh_text_hint);
                homeTextEditor(s);
                s.heading(R.string.dsh_drawer_text);
                drawerTextEditor(s);
                panelMotionEditor(s);
                s.action(text(R.string.reset_theme), new Action() {
                    @Override
                    public void run() {
                        Reset.confirm(a, Reset.Group.THEME, new Runnable() {
                            @Override
                            public void run() {
                                if (host == null) s.dialog.dismiss();
                                else s.refresh();
                            }
                        });
                    }
                });
            }
        });
        openTheme = current;
        current.onClosed(new Action() {
            @Override
            public void run() {
                if (openTheme == current) openTheme = null;
            }
        });
    }

    // ------------------------------------------------------------------------------------
    // Icon settings
    // ------------------------------------------------------------------------------------

    public void iconSettings() {
        iconSettings(null);
    }

    public void iconSettings(final LinearLayout host) {
        final IconSizePreview preview = new IconSizePreview(a, prefs, visuals);
        iconPreview = preview;
        final Sheet sheet = new Sheet(R.string.v_icons, host, new Body() {
            @Override
            public void run(final Sheet s) {
                s.column.addView(preview, MATCH, px(126));
                s.heading(R.string.v_icon_preview);
                final boolean names = bool("labels", true);
                s.toggle(R.string.v_hide, !names, new BoolAction() {
                    @Override
                    public void run(boolean it) {
                        update("labels", !it);
                        s.refresh();
                    }
                });
                s.parameter(R.string.v_size, "iconScale", 12, 100, 39, "%");
                if (names) s.parameter(R.string.v_label, "labelSp", 7, 36, 15, " sp");
                s.heading(R.string.tile_layout_editor);
                s.action(text(R.string.tile_layout_2x1), new Action() {
                    @Override
                    public void run() {
                        new AppTileEditor(a, prefs, "2x1").show();
                    }
                });
                s.action(text(R.string.tile_layout_4x2), new Action() {
                    @Override
                    public void run() {
                        new AppTileEditor(a, prefs, "4x2").show();
                    }
                });
                s.action(text(R.string.tile_layout_1x2), new Action() {
                    @Override
                    public void run() {
                        new AppTileEditor(a, prefs, "1x2").show();
                    }
                });
                s.action(text(R.string.tile_layout_2x4), new Action() {
                    @Override
                    public void run() {
                        new AppTileEditor(a, prefs, "2x4").show();
                    }
                });
                final boolean iconShadow = bool("iconShadow", false);
                s.heading(R.string.v_icon_shadow);
                s.toggle(R.string.v_icon_shadow, iconShadow, new BoolAction() {
                    @Override
                    public void run(boolean it) {
                        update("iconShadow", it);
                        s.refresh();
                    }
                });
                if (iconShadow) {
                    s.parameter(R.string.neo_shadow, "iconShadowIntensity", 0, 200, 100, "%");
                    s.parameter(R.string.v_depth, "iconShadowOffset", 0, 24, 3, " dp");
                    s.parameter(R.string.v_soft, "iconShadowSoft", 0, 36, 6, " dp");
                    s.parameter(R.string.v_angle, "iconShadowAngle", 0, 360, 315, "°");
                }
                String pack = prefs.getString("visual.pack", "");
                if (pack == null) pack = "";
                final String packLabel = pack.length() == 0 ? text(R.string.v_system) : pack;
                s.heading(R.string.v_pack);
                s.action(packLabel, new Action() {
                    @Override
                    public void run() {
                        selectPack(null, new Action() {
                            @Override
                            public void run() {
                                s.refresh();
                            }
                        });
                    }
                });
                final boolean uniform = bool("uniform", false);
                s.toggle(R.string.v_uniform, uniform, new BoolAction() {
                    @Override
                    public void run(boolean it) {
                        update("uniform", it);
                        s.refresh();
                    }
                });
                if (uniform) {
                    final int shape = number("shape", 0);
                    s.heading(R.string.v_shape);
                    s.choices(ints(R.string.v_circle, R.string.v_square, R.string.v_squircle,
                            R.string.v_continuous, R.string.v_custom), shape, new IntAction() {
                                @Override
                                public void run(int it) {
                                    update("shape", it);
                                    s.refresh();
                                }
                            });
                    if (shape == 4) {
                        s.parameter(R.string.v_radius, "corner", 0, 50, 24, "%", new Action() {
                            @Override
                            public void run() {
                                if (DialogCorners.mode(prefs) == DialogCorners.MODE_ICON) {
                                    s.applyDialogCorner();
                                }
                            }
                        });
                    }
                    s.parameter(R.string.v_zoom, "zoom", 50, 140, 100, "%");
                    s.toggle(R.string.v_tint, bool("tint", false), new BoolAction() {
                        @Override
                        public void run(boolean it) {
                            update("tint", it);
                        }
                    });
                }
                s.action(text(R.string.reset_default), new Action() {
                    @Override
                    public void run() {
                        Reset.confirm(a, Reset.Group.ICONS, new Runnable() {
                            @Override
                            public void run() {
                                if (host == null) s.dialog.dismiss();
                                else s.refresh();
                            }
                        });
                    }
                });
            }
        });
        sheet.onClosed(new Action() {
            @Override
            public void run() {
                if (iconPreview == preview) iconPreview = null;
            }
        });
    }

    // ------------------------------------------------------------------------------------
    // Icon pack chooser
    // ------------------------------------------------------------------------------------

    private void selectPack(final ComponentName target, final Action after) {
        final Sheet packs = new Sheet(R.string.v_pack, null, new Body() {
            @Override
            public void run(final Sheet s) {
                if (target == null) {
                    String selected = prefs.getString("visual.pack", "");
                    s.action(text(R.string.v_system), selected == null || selected.length() == 0,
                            new Action() {
                                @Override
                                public void run() {
                                    update("pack", "");
                                    s.dialog.dismiss();
                                    if (after != null) after.run();
                                }
                            });
                }
                s.note(R.string.v_loading);
            }
        });
        AsyncPool.ioToMain(new AsyncPool.Producer<List<IconPack.Entry>>() {
            @Override
            public List<IconPack.Entry> run() {
                try {
                    return IconPack.discover(a);
                } catch (Throwable t) {
                    return new ArrayList<IconPack.Entry>();
                }
            }
        }, new AsyncPool.Consumer<List<IconPack.Entry>>() {
            @Override
            public void accept(List<IconPack.Entry> list) {
                if (list == null) list = new ArrayList<IconPack.Entry>();
                if (packs.dialog == null || !packs.dialog.isShowing()) return;
                int count = packs.column.getChildCount();
                if (count > 0) packs.column.removeViewAt(count - 1);
                if (list.isEmpty()) packs.note(R.string.v_no_pack);
                for (int i = 0; i < list.size(); i++) {
                    final IconPack.Entry entry = list.get(i);
                    String selected = prefs.getString("visual.pack", "");
                    boolean on = target == null && entry.pkg.equals(selected);
                    packs.action(entry.label, on, new Action() {
                        @Override
                        public void run() {
                            packs.dialog.dismiss();
                            if (target == null) {
                                update("pack", entry.pkg);
                            } else {
                                chooseIcon(entry.pkg, target);
                            }
                            if (after != null) after.run();
                        }
                    });
                }
            }
        });
    }

    private void chooseIcon(final String pkg, final ComponentName target) {
        final Sheet sheet = new Sheet(R.string.v_from_pack, null, new Body() {
            @Override
            public void run(final Sheet s) {
                s.note(R.string.v_loading);
            }
        });
        final boolean[] cancelled = new boolean[] { false };
        final AsyncPool.Task[] loadingTask = new AsyncPool.Task[1];
        final AsyncPool.Task[] filterTask = new AsyncPool.Task[1];
        final WeakHashMap<ImageView, AsyncPool.Task> jobs = new WeakHashMap<ImageView, AsyncPool.Task>();
        sheet.dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                cancelled[0] = true;
                if (loadingTask[0] != null) loadingTask[0].cancel();
                if (filterTask[0] != null) filterTask[0].cancel();
                for (AsyncPool.Task task : jobs.values()) {
                    if (task != null) task.cancel();
                }
                jobs.clear();
            }
        });
        loadingTask[0] = AsyncPool.ioToMain(new AsyncPool.Producer<OpenedPack>() {
            @Override
            public OpenedPack run() {
                try {
                    IconPack pack = IconPack.open(a, pkg, true);
                    if (pack == null) return null;
                    return new OpenedPack(pack, pack.names());
                } catch (Throwable t) {
                    return null;
                }
            }
        }, new AsyncPool.Consumer<OpenedPack>() {
            @Override
            public void accept(OpenedPack opened) {
                if (cancelled[0]) return;
                sheet.column.removeAllViews();
                if (opened == null || opened.names == null || opened.names.isEmpty()) {
                    sheet.note(R.string.v_no_items);
                    return;
                }
                final IconPack pack = opened.pack;
                final List<String> names = opened.names;
                final EditText search = new EditText(a);
                search.setHint(R.string.v_query);
                search.setHintTextColor(sheet.muted());
                search.setTextColor(sheet.ink());
                search.setTypeface(FontManager.current);
                search.setSingleLine();
                sheet.column.addView(search, MATCH, px(50));
                final GridView grid = new GridView(a);
                grid.setNumColumns(5);
                grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
                grid.setVerticalSpacing(px(4));
                grid.setHorizontalSpacing(px(4));
                sheet.column.addView(grid, MATCH,
                        Math.min(a.getResources().getDisplayMetrics().heightPixels / 2, px(380)));
                final StringListRef matches = new StringListRef(names);
                final BaseAdapter adapter = new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return matches.value.size();
                    }

                    @Override
                    public Object getItem(int i) {
                        return matches.value.get(i);
                    }

                    @Override
                    public long getItemId(int i) {
                        return (long) i;
                    }

                    @Override
                    public View getView(int i, View reuse, ViewGroup parent) {
                        final String name = matches.value.get(i);
                        final ImageView v;
                        if (reuse instanceof ImageView) {
                            v = (ImageView) reuse;
                        } else {
                            v = new ImageView(a);
                            v.setLayoutParams(new AbsListView.LayoutParams(MATCH, px(66)));
                            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            v.setPadding(px(6), px(6), px(6), px(6));
                            Compat.setBackground(v, box(sheet.faint()));
                        }
                        v.setContentDescription(name);
                        v.setImageDrawable(null);
                        AsyncPool.Task previous = jobs.remove(v);
                        if (previous != null) previous.cancel();
                        AsyncPool.Task job = AsyncPool.ioToMain(new AsyncPool.Producer<Bitmap>() {
                            @Override
                            public Bitmap run() {
                                try {
                                    Drawable d = pack.drawable(name);
                                    if (d == null) return null;
                                    Bitmap thumb = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888);
                                    d.setBounds(0, 0, 112, 112);
                                    d.draw(new Canvas(thumb));
                                    return thumb;
                                } catch (Throwable t) {
                                    return null;
                                }
                            }
                        }, new AsyncPool.Consumer<Bitmap>() {
                            @Override
                            public void accept(Bitmap b) {
                                if (cancelled[0]) return;
                                v.setImageBitmap(b);
                            }
                        });
                        jobs.put(v, job);
                        return v;
                    }
                };
                grid.setAdapter(adapter);
                search.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    @Override
                    public void afterTextChanged(Editable editable) {
                        final String query = editable != null ? editable.toString().trim() : "";
                        if (filterTask[0] != null) filterTask[0].cancel();
                        if (query.length() == 0) {
                            matches.value = names;
                            adapter.notifyDataSetChanged();
                            grid.setSelection(0);
                            return;
                        }
                        filterTask[0] = AsyncPool.ioToMain(new AsyncPool.Producer<List<String>>() {
                            @Override
                            public List<String> run() {
                                ArrayList<String> result = new ArrayList<String>();
                                for (int j = 0; j < names.size(); j++) {
                                    String candidate = names.get(j);
                                    if (containsIgnoreCase(candidate, query)) result.add(candidate);
                                }
                                return result;
                            }
                        }, new AsyncPool.Consumer<List<String>>() {
                            @Override
                            public void accept(List<String> filtered) {
                                if (cancelled[0]) return;
                                matches.value = filtered != null ? filtered : new ArrayList<String>();
                                adapter.notifyDataSetChanged();
                                grid.setSelection(0);
                            }
                        });
                    }
                });
                grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                    @Override
                    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                        Object item = adapter.getItem(position);
                        final String name = item == null ? "" : item.toString();
                        writeAsset(null, new Action() {
                            @Override
                            public void run() {
                                Drawable d = pack.drawable(name);
                                if (d == null) throw new IllegalArgumentException("Null drawable");
                                icons.set(target, d);
                            }
                        });
                        sheet.dialog.dismiss();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------------------------
    // Per-icon chooser
    // ------------------------------------------------------------------------------------

    public void editIcon(final ComponentName component) {
        new Sheet(R.string.v_choose, null, new Body() {
            @Override
            public void run(final Sheet s) {
                s.action(text(R.string.v_from_pack), new Action() {
                    @Override
                    public void run() {
                        s.dialog.dismiss();
                        selectPack(component, null);
                    }
                });
                s.action(text(R.string.v_import), new Action() {
                    @Override
                    public void run() {
                        Compat.applyPrefs(transfer.edit().putString("component", component.flattenToString()));
                        s.dialog.dismiss();
                        open(ICON);
                    }
                });
                s.action(text(R.string.v_reset), new Action() {
                    @Override
                    public void run() {
                        Reset.ask(a, R.string.v_reset, new Runnable() {
                            @Override
                            public void run() {
                                s.dialog.dismiss();
                                writeAsset(null, new Action() {
                                    @Override
                                    public void run() {
                                        icons.reset(component);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    /** The built-in settings and drawer entries can use a custom bitmap too. */
    public void editGlyph(final String id) {
        final ComponentName component = icons.glyphComponent(id);
        new Sheet(R.string.v_choose, null, new Body() {
            @Override
            public void run(final Sheet s) {
                s.action(text(R.string.v_from_pack), new Action() {
                    @Override
                    public void run() {
                        s.dialog.dismiss();
                        selectPack(component, null);
                    }
                });
                s.action(text(R.string.v_import), new Action() {
                    @Override
                    public void run() {
                        Compat.applyPrefs(transfer.edit().putString("glyph", id));
                        s.dialog.dismiss();
                        open(ICON);
                    }
                });
                s.action(text(R.string.v_reset), new Action() {
                    @Override
                    public void run() {
                        Reset.ask(a, R.string.v_reset, new Runnable() {
                            @Override
                            public void run() {
                                s.dialog.dismiss();
                                writeAsset(null, new Action() {
                                    @Override
                                    public void run() {
                                        icons.reset(component);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------------------------
    // Legacy in-app file picker (API 4-19 instead of SAF) and the shared result handler.
    // ------------------------------------------------------------------------------------

    private void open(final int code) {
        String title = a.getString(code == ICON ? R.string.v_import : R.string.v_select);
        String[] extensions = code == ICON ? ICON_EXTENSIONS : WALL_EXTENSIONS;
        CompatFilePicker.pickFile(a, title, Environment.getExternalStorageDirectory(), extensions,
                new CompatFilePicker.FileCallback() {
                    @Override
                    public void onPicked(File file) {
                        if (file != null) result(code, Uri.fromFile(file));
                    }
                });
    }

    private void writeAsset(final String wallKey, final Action action) {
        AsyncPool.ioToMain(new AsyncPool.Producer<Boolean>() {
            @Override
            public Boolean run() {
                try {
                    action.run();
                    return Boolean.TRUE;
                } catch (Throwable t) {
                    return Boolean.FALSE;
                }
            }
        }, new AsyncPool.Consumer<Boolean>() {
            @Override
            public void accept(Boolean ok) {
                if (ok == null || !ok.booleanValue()) {
                    toast(R.string.v_failed);
                } else if (wallKey != null) {
                    update(wallKey, 2);
                    if (openTheme != null) openTheme.refresh();
                } else {
                    visuals.update(true, false);
                }
            }
        });
    }

    /**
     * Compatibility entry for Home.onActivityResult (codes 600..699) and any content URI a
     * legacy host may hand back. The in-app picker feeds the same transfer keys and handler.
     */
    public void result(final int code, final Uri uri) {
        if (code == ICON) {
            String glyph = transfer.getString("glyph", "");
            if (glyph == null) glyph = "";
            if (glyph.length() > 0) {
                Compat.applyPrefs(transfer.edit().remove("glyph"));
                if (uri != null) {
                    final String glyphId = glyph;
                    writeAsset(null, new Action() {
                        @Override
                        public void run() {
                            icons.importGlyph(glyphId, uri);
                        }
                    });
                }
                return;
            }
            String key = transfer.getString("component", "");
            Compat.applyPrefs(transfer.edit().remove("component"));
            final ComponentName component = key == null ? null : ComponentName.unflattenFromString(key);
            if (component == null) return;
            if (uri != null) {
                writeAsset(null, new Action() {
                    @Override
                    public void run() {
                        icons.importFile(component, uri);
                    }
                });
            }
        } else if ((code == WALL || code == DYNAMIC_WALL) && uri != null) {
            final boolean dynamic = code == DYNAMIC_WALL;
            writeAsset(dynamic ? "dynamicWall" : "wall", new Action() {
                @Override
                public void run() {
                    Bitmap bitmap = IconStore.sampled(2160, a.getContentResolver(), uri);
                    if (bitmap == null) throw new IllegalArgumentException("Unable to decode wallpaper");
                    IconStore.writeBitmap(Backdrop.image(a, dynamic), bitmap);
                }
            });
        }
    }

    // ------------------------------------------------------------------------------------
    // API 14-safe switch (pure CheckBox + pill drawable, no SwitchCompat / API 21 tint calls).
    // ------------------------------------------------------------------------------------

    private static final class ToggleSwitch extends CheckBox {
        private final TogglePill pill;

        ToggleSwitch(Context context, int accent, int muted, int ink, int padding, float density) {
            super(context);
            setButtonDrawable(new ColorDrawable(Color.TRANSPARENT));
            setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            this.pill = new TogglePill(this, accent, muted, ink, density);
            int w = Math.round(44f * density);
            int h = Math.round(26f * density);
            pill.setBounds(0, 0, w, h);
            setCompoundDrawables(null, null, pill, null);
            setCompoundDrawablePadding(padding);
        }

        @Override
        public void setChecked(boolean checked) {
            super.setChecked(checked);
            if (pill != null) pill.invalidateSelf();
        }
    }

    private static final class TogglePill extends Drawable {
        private final CheckBox owner;
        private final int accent;
        private final int muted;
        private final int trackOnColor;
        private final int trackOffColor;
        private final float density;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final int intrinsicW;
        private final int intrinsicH;

        TogglePill(CheckBox owner, int accent, int muted, int ink, float density) {
            this.owner = owner;
            this.accent = accent;
            this.muted = muted;
            this.trackOnColor = ColorMath.setAlphaComponent(accent, 115);
            this.trackOffColor = ColorMath.setAlphaComponent(ink, 38);
            this.density = density;
            this.intrinsicW = Math.round(44f * density);
            this.intrinsicH = Math.round(26f * density);
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsicW;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsicH;
        }

        @Override
        public void draw(Canvas canvas) {
            boolean checked = owner.isChecked();
            Rect bounds = getBounds();
            float w = bounds.width();
            float h = bounds.height();
            if (w <= 0f || h <= 0f) return;
            float trackH = Math.min(h * 0.58f, 15f * density);
            float trackTop = bounds.top + (h - trackH) * 0.5f;
            float insetX = 3f * density;
            trackRect.set(bounds.left + insetX, trackTop, bounds.right - insetX, trackTop + trackH);
            trackPaint.setColor(checked ? trackOnColor : trackOffColor);
            canvas.drawRoundRect(trackRect, trackH * 0.5f, trackH * 0.5f, trackPaint);
            float thumbR = Math.min(h * 0.42f, 10.5f * density);
            float cx = checked ? (bounds.right - thumbR - 1.5f * density)
                    : (bounds.left + thumbR + 1.5f * density);
            float cy = bounds.exactCenterY();
            thumbPaint.setColor(checked ? accent : muted);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            trackPaint.setAlpha(alpha);
            thumbPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            trackPaint.setColorFilter(cf);
            thumbPaint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
