package zes.grh.ui.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.SnapAligner;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.launcher.RectTilePainter;
import zes.grh.ui.launcher.RectTileSpec;

/**
 * Visual grid-and-drag layout editor for rectangular software tiles (2x1, 4x2, 1x2, 2x4),
 * modeled directly after {@code zes.grh.widget.clock.ClockEditor}: drag the icon or app name
 * freely on the exact aspect-ratio tile canvas with magnetic grid/edge/center/sibling snapping,
 * quick-align buttons, horizontal/vertical text orientation, weight/size/width/lines/leading/opacity
 * sliders, and full-range X/Y position sliders. Edits stay on private copies until Save is tapped.
 */
public final class AppTileEditor {

    private interface IntCallback {
        void onValue(int value);
    }

    private interface BoolCallback {
        void onChange(boolean value);
    }

    private static final class SliderRef {
        final SeekBar bar;
        final TextView label;

        SliderRef(SeekBar bar, TextView label) {
            this.bar = bar;
            this.label = label;
        }
    }

    private final Activity a;
    private final SharedPreferences prefs;
    private final Runnable closed;
    private final float density;
    private final Material theme;
    private final int surface;
    private final int accent;
    private final int marker;
    private final int gridColor;
    private final int axisColor;
    private final boolean dark;
    private final int dialogBg;
    private final Dialog dialog;

    private final LinkedHashMap<String, RectTileSpec> drafts;
    private String currentKey;
    private boolean magnetic;
    // 0 = Icon, 1 = Label
    private int selected = 0;
    private SeekBar posXControl = null;
    private SeekBar posYControl = null;
    private TextView posXLabel = null;
    private TextView posYLabel = null;
    private TextView headerTitle = null;

    private final RectTilePainter painter;
    private final Bitmap sampleIcon;
    private final String sampleName;
    private final Spinner sizePicker;
    private final Spinner elementPicker;
    private final LinearLayout controls;
    private final ScrollView scroll;
    private final Board board;

    public AppTileEditor(Activity a, SharedPreferences prefs) {
        this(a, prefs, "4x2", null, null);
    }

    public AppTileEditor(Activity a, SharedPreferences prefs, String initialSize) {
        this(a, prefs, initialSize, null, null);
    }

    public AppTileEditor(Activity a, SharedPreferences prefs, String initialSize, App sampleApp) {
        this(a, prefs, initialSize, sampleApp, null);
    }

    public AppTileEditor(Activity a, SharedPreferences prefs, String initialSize, App sampleApp, Runnable closed) {
        this.a = a;
        this.prefs = prefs;
        this.closed = closed != null ? closed : new Runnable() {
            @Override
            public void run() {}
        };
        this.density = a.getResources().getDisplayMetrics().density;
        this.theme = new Material(prefs, density, a);
        this.surface = ColorMath.compositeColors(theme.face, theme.base);
        this.accent = theme.accent;
        this.marker = ColorMath.calculateContrast(accent, surface) > 2.0 ? accent : theme.ink;
        this.gridColor = ColorMath.setAlphaComponent(theme.ink, 26);
        this.axisColor = ColorMath.setAlphaComponent(marker, 92);
        this.dark = ColorMath.calculateLuminance(theme.ink) > 0.45;
        this.dialogBg = dark ? 0xff202329 : 0xfff8f9fb;
        this.dialog = new Dialog(
            a,
            dark ? android.R.style.Theme_Holo_Dialog_NoActionBar
                : android.R.style.Theme_Holo_Light_Dialog_NoActionBar
        );

        this.drafts = new LinkedHashMap<String, RectTileSpec>();
        for (int i = 0; i < RectTileSpec.SIZES.size(); i++) {
            String k = RectTileSpec.SIZES.get(i);
            drafts.put(k, RectTileSpec.load(prefs, k));
        }
        this.currentKey = (initialSize != null && RectTileSpec.SIZES.contains(initialSize)) ? initialSize : "4x2";
        this.magnetic = prefs.getBoolean("widgets.magnetic", true);

        Home home = (a instanceof Home) ? (Home) a : null;
        App chosen = sampleApp;
        if (chosen == null && home != null && home.model != null && home.model.installed != null) {
            for (App candidate : home.model.installed.values()) {
                if (home.icon(candidate) != null) {
                    chosen = candidate;
                    break;
                }
            }
            if (chosen == null) {
                for (App candidate : home.model.installed.values()) {
                    chosen = candidate;
                    break;
                }
            }
        }
        Bitmap liveIcon = (home != null && chosen != null) ? home.icon(chosen) : null;
        this.sampleIcon = liveIcon != null ? liveIcon : renderFallbackIcon();
        this.sampleName = (chosen != null && chosen.name != null) ? chosen.name : "35Garaho";

        this.painter = new RectTilePainter();
        this.sizePicker = new Spinner(a);
        this.elementPicker = new Spinner(a);
        this.controls = column();
        this.scroll = new ScrollView(a);
        this.board = new Board();
    }

    private Bitmap renderFallbackIcon() {
        try {
            Drawable drawable = Compat.getDrawable(a, R.drawable.ic_launcher);
            if (drawable == null) return null;
            int size = Compat.clamp(dp(96), 64, 192);
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            drawable.setBounds(0, 0, size, size);
            drawable.draw(c);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private Typeface font() {
        return FontManager.current;
    }

    private int dp(int n) {
        return Math.round(n * density);
    }

    private LinearLayout column() {
        LinearLayout ll = new LinearLayout(a);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    private LinearLayout row() {
        LinearLayout ll = new LinearLayout(a);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private TextView text(String value) {
        TextView tv = new TextView(a);
        tv.setText(value);
        tv.setTypeface(font());
        tv.setTextSize(14f);
        tv.setTextColor(theme.ink);
        tv.setPadding(dp(4), dp(6), dp(4), dp(3));
        return tv;
    }

    private Button button(int res, boolean highlight, final Runnable action) {
        Button btn = new Button(a, null, android.R.attr.borderlessButtonStyle);
        btn.setText(res);
        btn.setTextColor(highlight ? marker : theme.ink);
        Compat.setAllCaps(btn, false);
        btn.setTypeface(font());
        btn.setMinWidth(dp(48));
        btn.setPadding(dp(8), 0, dp(8), 0);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return btn;
    }

    public void dismiss() {
        dialog.dismiss();
    }

    private String titleString() {
        int idx = Math.max(RectTileSpec.SIZES.indexOf(currentKey), 0);
        String sizeLabel = idx < RectTileSpec.LABELS.size() ? RectTileSpec.LABELS.get(idx) : currentKey;
        return a.getString(R.string.tile_layout_editor) + "  " + sizeLabel;
    }

    public void show() {
        final android.content.res.Configuration cfg = a.getResources().getConfiguration();
        final boolean wide = Compat.screenWidthDp(cfg) >= 610 && Compat.screenWidthDp(cfg) > Compat.screenHeightDp(cfg);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout body = column();
        GradientDrawable bodyBg = new GradientDrawable();
        bodyBg.setColor(dialogBg);
        bodyBg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        Compat.setBackground(body, bodyBg);
        body.setPadding(dp(18), dp(10), dp(18), dp(14));

        // Clean 3-item header matching ClockEditor: title + Cancel + Save
        LinearLayout header = row();
        final TextView titleView = text(titleString());
        titleView.setTextSize(19f);
        titleView.setTypeface(font(), Typeface.BOLD);
        titleView.setMaxLines(1);
        headerTitle = titleView;
        header.addView(titleView, weight());
        header.addView(button(android.R.string.cancel, false, new Runnable() {
            @Override
            public void run() {
                dialog.dismiss();
            }
        }));
        header.addView(button(R.string.widget_save, true, new Runnable() {
            @Override
            public void run() {
                Home home = (a instanceof Home) ? (Home) a : null;
                if (home != null) SettingsHistory.recordCurrent(home);
                Compat.applyPrefs(prefs.edit().putBoolean("widgets.magnetic", magnetic));
                for (RectTileSpec s : drafts.values()) s.save(prefs);
                if (home != null) {
                    home.prepare();
                    home.changed();
                }
                dialog.dismiss();
            }
        }));
        body.addView(header);

        LinearLayout left = column();
        left.addView(board, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView guidance = text(a.getString(R.string.tile_layout_guidance));
        guidance.setGravity(Gravity.CENTER);
        guidance.setTextSize(13f);
        left.addView(guidance);

        // Toolbar row matching ClockEditor: Element picker + Size picker + Reset
        final String[] elemLabels = a.getString(R.string.tile_layout_elements).split(",");
        bindSpinner(elementPicker, Arrays.asList(elemLabels), selected, new IntCallback() {
            @Override
            public void onValue(int pos) {
                if (pos >= 0 && pos <= 1) {
                    selected = pos;
                    render();
                }
            }
        });
        int sizeIndex = Math.max(RectTileSpec.SIZES.indexOf(currentKey), 0);
        bindSpinner(sizePicker, RectTileSpec.LABELS, sizeIndex, new IntCallback() {
            @Override
            public void onValue(int pos) {
                if (pos < 0 || pos >= RectTileSpec.SIZES.size()) return;
                String next = RectTileSpec.SIZES.get(pos);
                if (!next.equals(currentKey)) {
                    currentKey = next;
                    if (headerTitle != null) headerTitle.setText(titleString());
                    render();
                }
            }
        });
        sizePicker.setMinimumWidth(dp(82));

        final LinearLayout right = column();
        if (wide) right.setPadding(dp(20), 0, 0, 0);
        LinearLayout toolbar = row();
        toolbar.addView(elementPicker, weight());
        LinearLayout.LayoutParams sizeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
        // Kotlin sets marginStart; setMargins keeps the same LTR gap on API 14.
        sizeLp.setMargins(dp(6), 0, 0, 0);
        toolbar.addView(sizePicker, sizeLp);
        toolbar.addView(button(R.string.reset_default, false, new Runnable() {
            @Override
            public void run() {
                spec().resetToDefault();
                render();
            }
        }));
        right.addView(toolbar);
        scroll.addView(controls);
        right.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = wide ? row() : column();
        if (wide) {
            content.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            content.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            content.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.36f));
            content.addView(right, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.64f));
        }
        body.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dialog.setContentView(body);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                closed.run();
            }
        });

        Home home = (a instanceof Home) ? (Home) a : null;
        if (home != null) home.showDialogKeepingBars(dialog);
        else CompatDialogChrome.show(dialog);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            Compat.setDimAmount(w, 0.34f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setLayout(
                Math.min(dp(1100), dp(Compat.screenWidthDp(cfg) - 14)),
                Math.min(dp(900), dp(Compat.screenHeightDp(cfg) - 42))
            );
        }
        CompatDialogChrome.applyWindowFix(dialog);
        render();
    }

    private void bindSpinner(final Spinner view, final List<String> values, int initial, final IntCallback change) {
        view.setOnItemSelectedListener(null);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
            a, android.R.layout.simple_spinner_item, values
        ) {
            {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            }

            @Override
            public View getView(int i, View old, ViewGroup parent) {
                TextView tv = (TextView) super.getView(i, old, parent);
                tv.setTypeface(font());
                tv.setTextColor(theme.ink);
                return tv;
            }

            @Override
            public View getDropDownView(int i, View old, ViewGroup parent) {
                return StyledSpinner.dropDown(
                    (TextView) super.getDropDownView(i, old, parent),
                    i, view, theme.ink, dialogBg, marker, font()
                );
            }
        };
        view.setAdapter(adapter);
        StyledSpinner.configure(view, a, theme.ink, dialogBg);
        int clamped = Compat.clamp(initial, 0, Math.max(values.size() - 1, 0));
        if (!values.isEmpty()) view.setSelection(clamped, false);
        final int[] previous = new int[]{ clamped };
        view.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> v, View child, int i, long id) {
                if (i >= 0 && i < values.size() && i == v.getSelectedItemPosition() && previous[0] != i) {
                    previous[0] = i;
                    change.onValue(i);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> v) {}
        });
    }

    private View choice(final int titleRes, int labelsRes, int current, final IntCallback onChange) {
        final String[] labels = a.getString(labelsRes).split(",");
        final LinearLayout col = column();
        TextView heading = text(a.getString(titleRes));
        heading.setTextSize(13f);
        col.addView(heading);
        final Spinner sp = new Spinner(a);
        sp.setContentDescription(a.getString(titleRes));
        bindSpinner(sp, Arrays.asList(labels), current, new IntCallback() {
            @Override
            public void onValue(int pos) {
                onChange.onValue(pos);
                board.invalidate();
            }
        });
        col.addView(sp, ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        return col;
    }

    private CheckBox toggle(int titleRes, boolean initial, final BoolCallback onChange) {
        CheckBox cb = new CheckBox(a);
        cb.setTypeface(font());
        cb.setText(titleRes);
        cb.setTextColor(theme.ink);
        tintCheckBox(cb, marker);
        cb.setChecked(initial);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                onChange.onChange(checked);
                board.invalidate();
            }
        });
        return cb;
    }

    /**
     * CompoundButton.setButtonTintList is API 21, so it is invoked reflectively to keep the
     * dex free of post-14 bytecode references. On older releases the tint falls back to the
     * button drawable colour filter when one is present.
     */
    private static void tintCheckBox(CheckBox cb, int color) {
        try {
            Method setter = CompoundButton.class.getMethod("setButtonTintList", ColorStateList.class);
            setter.invoke(cb, ColorStateList.valueOf(color));
            return;
        } catch (Throwable ignored) {}
        try {
            Drawable[] drawables = cb.getCompoundDrawables();
            for (int i = 0; i < drawables.length; i++) {
                Drawable d = drawables[i];
                if (d != null) {
                    d.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    private String formatSliderValue(int value, String unit, int divisor) {
        if (divisor == 1) return value + unit;
        if (divisor == 10) return String.format(Locale.US, "%.1f%s", value / 10f, unit);
        return String.format(Locale.US, "%.2f%s", value / (float) divisor, unit);
    }

    private SliderRef slider(
        final int titleRes,
        final int low,
        final int high,
        int initial,
        final String unit,
        final int divisor,
        final IntCallback onChange
    ) {
        final int[] cur = new int[]{ Compat.clamp(initial, low, high) };
        final TextView label = text(a.getString(titleRes) + "   " + formatSliderValue(cur[0], unit, divisor));
        controls.addView(label);
        final SeekBar seek = new SeekBar(a);
        seek.setContentDescription(a.getString(titleRes));
        seek.setMax(high - low);
        seek.setProgress(cur[0] - low);
        Compat.tintSeekBar(seek, marker);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar v, int pos, boolean user) {
                cur[0] = low + pos;
                label.setText(a.getString(titleRes) + "   " + formatSliderValue(cur[0], unit, divisor));
                if (user) {
                    onChange.onValue(cur[0]);
                    board.invalidate();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar v) {}

            @Override
            public void onStopTrackingTouch(SeekBar v) {}
        });
        controls.addView(seek, ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        int decimals;
        if (divisor == 1) decimals = 0;
        else if (divisor == 10) decimals = 1;
        else decimals = 2;

        NumberEdit.attach(
            label, a, a.getString(titleRes), unit, low, high,
            divisor, decimals,
            new NumberEdit.IntSupplier() {
                @Override
                public int get() {
                    return cur[0];
                }
            },
            theme.ink, marker,
            new NumberEdit.IntConsumer() {
                @Override
                public void accept(int v) {
                    cur[0] = Compat.clamp(v, low, high);
                    seek.setProgress(cur[0] - low);
                    label.setText(a.getString(titleRes) + "   " + formatSliderValue(cur[0], unit, divisor));
                    onChange.onValue(cur[0]);
                    board.invalidate();
                }
            }
        );
        return new SliderRef(seek, label);
    }

    private int currentCoordTenths(int axis) {
        RectTileSpec s = spec();
        float total = axis == 0 ? (float) s.gx : (float) s.gy;
        float cell;
        if (selected == 0) {
            cell = axis == 0 ? s.iconX + s.iconFineX / 100f : s.iconY + s.iconFineY / 100f;
        } else {
            cell = axis == 0 ? s.labelX + s.labelFineX / 100f : s.labelY + s.labelFineY / 100f;
        }
        return Compat.clamp(Math.round((cell / total) * 1000f), 0, 1000);
    }

    private void applyCoordTenths(int axis, int tenths) {
        RectTileSpec s = spec();
        int count = axis == 0 ? s.gx : s.gy;
        float exact = (Compat.clamp(tenths, 0, 1000) / 1000f) * count;
        int cell = Compat.clamp(Math.round(exact), 0, count);
        int fine = Compat.clamp(Math.round((exact - cell) * 100f), -100, 100);
        if (selected == 0) {
            if (axis == 0) {
                s.iconX = cell;
                s.iconFineX = fine;
            } else {
                s.iconY = cell;
                s.iconFineY = fine;
            }
        } else {
            if (axis == 0) {
                s.labelX = cell;
                s.labelFineX = fine;
            } else {
                s.labelY = cell;
                s.labelFineY = fine;
            }
        }
    }

    private void syncPositionSliders() {
        int tx = currentCoordTenths(0);
        int ty = currentCoordTenths(1);
        if (posXControl != null) posXControl.setProgress(tx);
        if (posYControl != null) posYControl.setProgress(ty);
        if (posXLabel != null) {
            posXLabel.setText(a.getString(R.string.widget_clock_x) + "   " + formatSliderValue(tx, "%", 10));
        }
        if (posYLabel != null) {
            posYLabel.setText(a.getString(R.string.widget_clock_y) + "   " + formatSliderValue(ty, "%", 10));
        }
    }

    private void selectElement(int idx) {
        if (selected == idx || idx < 0 || idx > 1) return;
        selected = idx;
        render();
    }

    private void render() {
        final RectTileSpec s = spec();
        if (headerTitle != null) headerTitle.setText(titleString());
        final String[] elemLabels = a.getString(R.string.tile_layout_elements).split(",");
        bindSpinner(elementPicker, Arrays.asList(elemLabels), selected, new IntCallback() {
            @Override
            public void onValue(int pos) {
                if (pos >= 0 && pos <= 1 && pos != selected) {
                    selected = pos;
                    render();
                }
            }
        });
        controls.removeAllViews();
        scroll.scrollTo(0, 0);
        posXControl = null;
        posYControl = null;
        posXLabel = null;
        posYLabel = null;

        controls.addView(toggle(R.string.z_magnetic, magnetic, new BoolCallback() {
            @Override
            public void onChange(boolean value) {
                magnetic = value;
            }
        }));

        // Quick-Align 2x3 buttons (exact ClockEditor pattern)
        final String[] alignNames = a.getString(R.string.z_align).split(",");
        if (alignNames.length >= 6) {
            for (int axis = 0; axis < 2; axis++) {
                final int ax = axis;
                LinearLayout alignRow = row();
                for (int edge = 0; edge < 3; edge++) {
                    final int e = edge;
                    Button alignButton = button(R.string.z_align, true, new Runnable() {
                        @Override
                        public void run() {
                            board.quickAlign(ax, e);
                        }
                    });
                    alignButton.setText(alignNames[ax * 3 + e]);
                    alignButton.setTextSize(13f);
                    alignRow.addView(alignButton, weight());
                }
                controls.addView(alignRow);
            }
        }

        if (selected == 0) {
            // --- Icon controls ---
            controls.addView(toggle(R.string.tile_layout_show_icon, s.iconVisible, new BoolCallback() {
                @Override
                public void onChange(boolean value) {
                    s.iconVisible = value;
                }
            }));
            slider(R.string.v_size, 15, 120, s.iconSize, "%", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.iconSize = value;
                }
            });
            slider(R.string.widget_clock_opacity, 0, 100, s.iconOpacity, "%", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.iconOpacity = value;
                }
            });
        } else {
            // --- Label controls ---
            controls.addView(toggle(R.string.tile_layout_show_label, s.labelVisible, new BoolCallback() {
                @Override
                public void onChange(boolean value) {
                    s.labelVisible = value;
                }
            }));
            if (!prefs.getBoolean("visual.labels", true)) {
                TextView hidden = text(a.getString(R.string.tile_layout_global_hidden));
                hidden.setTextSize(12f);
                hidden.setTextColor(ColorMath.setAlphaComponent(theme.ink, 145));
                controls.addView(hidden);
            }
            LinearLayout choicesRow = row();
            choicesRow.addView(choice(R.string.widget_clock_direction, R.string.widget_clock_directions, s.labelDir, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelDir = value;
                    int limit = value == 1 ? s.gy : s.gx;
                    s.labelWidth = Compat.clamp(s.labelWidth, 1, limit);
                    render();
                }
            }), weight());
            choicesRow.addView(choice(R.string.widget_clock_align, R.string.widget_clock_alignments, s.labelAlign, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelAlign = value;
                }
            }), weight());
            controls.addView(choicesRow);
            controls.addView(choice(R.string.widget_clock_weight, R.string.widget_clock_weights, s.labelWeight, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelWeight = value;
                }
            }));
            slider(R.string.widget_clock_size, 8, 60, s.labelSize, "%", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelSize = value;
                }
            });
            final int spanMax = s.labelDir == 1 ? s.gy : s.gx;
            slider(R.string.widget_clock_width, 1, spanMax, Compat.clamp(s.labelWidth, 1, spanMax), "", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelWidth = value;
                }
            });
            if (s.labelDir == 0) {
                slider(R.string.tile_layout_max_lines, 1, 6, s.labelMaxLines, "", 1, new IntCallback() {
                    @Override
                    public void onValue(int value) {
                        s.labelMaxLines = value;
                    }
                });
            }
            slider(R.string.widget_clock_leading, 60, 220, s.labelLeading, "%", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelLeading = value;
                }
            });
            slider(R.string.widget_clock_opacity, 0, 100, s.labelOpacity, "%", 1, new IntCallback() {
                @Override
                public void onValue(int value) {
                    s.labelOpacity = value;
                }
            });
        }

        // Full-range X & Y position sliders (0.0% - 100.0% across the entire tile)
        SliderRef xRef = slider(R.string.widget_clock_x, 0, 1000, currentCoordTenths(0), "%", 10, new IntCallback() {
            @Override
            public void onValue(int value) {
                applyCoordTenths(0, value);
            }
        });
        SliderRef yRef = slider(R.string.widget_clock_y, 0, 1000, currentCoordTenths(1), "%", 10, new IntCallback() {
            @Override
            public void onValue(int value) {
                applyCoordTenths(1, value);
            }
        });
        posXControl = xRef.bar;
        posXLabel = xRef.label;
        posYControl = yRef.bar;
        posYLabel = yRef.label;

        board.invalidate();
    }

    private RectTileSpec spec() {
        return drafts.get(currentKey);
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    private final class Board extends View {
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fallbackIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tileRect = new RectF();
        private final Path clipPath = new Path();
        private float sx = 0f;
        private float sy = 0f;
        private float step = 0f;
        private float ux = 1f;
        private float uy = 1f;
        private boolean dragging = false;
        private boolean moved = false;
        private float startX = 0f;
        private float startY = 0f;
        private float dragDx = 0f;
        private float dragDy = 0f;
        private float guideX = Float.NaN;
        private float guideY = Float.NaN;
        private final SnapAligner aligner = new SnapAligner();
        private final RectF alignRect = new RectF();

        Board() {
            super(a);
            gridPaint.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas c) {
            RectTileSpec s = spec();
            float pad = (float) dp(10);
            float availW = Math.max(getWidth() - pad * 2f, 1f);
            float availH = Math.max(getHeight() - pad * 2f, 1f);
            step = Math.min(availW / s.gx, availH / s.gy);
            if (step <= 0f) return;
            float w = step * s.gx;
            float h = step * s.gy;
            sx = (getWidth() - w) * 0.5f;
            sy = (getHeight() - h) * 0.5f;
            ux = w / s.gx;
            uy = h / s.gy;
            tileRect.set(0f, 0f, w, h);

            c.save();
            c.translate(sx, sy);
            float radius = Math.min(theme.radius, Math.min(w, h) * 0.28f);
            clipPath.rewind();
            clipPath.addRoundRect(tileRect, radius, radius, Path.Direction.CW);
            c.save();
            c.clipPath(clipPath);
            cardPaint.setColor(surface);
            c.drawRect(tileRect, cardPaint);

            // Grid & center crosshairs (exact ClockEditor look)
            gridPaint.setStrokeWidth(density * 0.6f);
            for (int x = 0; x <= s.gx; x++) {
                gridPaint.setColor(x == s.gx / 2 ? axisColor : gridColor);
                c.drawLine(ux * x, 0f, ux * x, h, gridPaint);
            }
            for (int y = 0; y <= s.gy; y++) {
                gridPaint.setColor(y == s.gy / 2 ? axisColor : gridColor);
                c.drawLine(0f, uy * y, w, uy * y, gridPaint);
            }

            // Live tile rendering using the exact same RectTilePainter as the desktop!
            Bitmap bmp = sampleIcon;
            painter.draw(c, s, tileRect, bmp, sampleName, theme.ink, font(), true);
            if (s.iconVisible && bmp == null && s.iconOpacity > 0) {
                fallbackIconPaint.setColor(marker);
                fallbackIconPaint.setAlpha(Compat.clamp(s.iconOpacity * 255 / 100, 0, 255));
                float r = painter.iconBounds.width() * 0.24f;
                c.drawRoundRect(painter.iconBounds, r, r, fallbackIconPaint);
            }

            // Outer subtle frame
            gridPaint.setColor(axisColor);
            gridPaint.setStrokeWidth(density * 0.7f);
            c.drawRoundRect(tileRect, radius, radius, gridPaint);

            // Active selection box & center anchor dot
            boolean selVisible = selected == 0 ? s.iconVisible : s.labelVisible;
            RectF selBox = selected == 0 ? painter.iconBounds : painter.labelBounds;
            if (selVisible && !selBox.isEmpty()) {
                gridPaint.setColor(marker);
                gridPaint.setStrokeWidth(density * 1.15f);
                c.drawRect(selBox, gridPaint);
                float ax = ux * (selected == 0 ? s.iconX + s.iconFineX / 100f : s.labelX + s.labelFineX / 100f);
                float ay = uy * (selected == 0 ? s.iconY + s.iconFineY / 100f : s.labelY + s.labelFineY / 100f);
                c.drawCircle(ax, ay, 3.2f * density, gridPaint);
            }

            // Magnetic snap guides while dragging
            if (dragging && magnetic) {
                gridPaint.setColor(marker);
                gridPaint.setStrokeWidth(density * 1.15f);
                if (isFinite(guideX)) c.drawLine(guideX, 0f, guideX, h, gridPaint);
                if (isFinite(guideY)) c.drawLine(0f, guideY, w, guideY, gridPaint);
            }
            c.restore();
            c.restore();
        }

        private void place(int axis, float pos) {
            RectTileSpec s = spec();
            int maxCell = axis == 0 ? s.gx : s.gy;
            float clamped = Compat.clamp(pos, 0f, (float) maxCell);
            int cell = Math.round(clamped);
            int fine = Compat.clamp(Math.round((clamped - cell) * 100f), -100, 100);
            if (selected == 0) {
                if (axis == 0) {
                    s.iconX = cell;
                    s.iconFineX = fine;
                } else {
                    s.iconY = cell;
                    s.iconFineY = fine;
                }
            } else {
                if (axis == 0) {
                    s.labelX = cell;
                    s.labelFineX = fine;
                } else {
                    s.labelY = cell;
                    s.labelFineY = fine;
                }
            }
            syncPositionSliders();
        }

        public void quickAlign(int axis, int edge) {
            RectTileSpec s = spec();
            if (tileRect.isEmpty()) return;
            painter.measure(s, tileRect, sampleName, font());
            RectF box = selected == 0 ? painter.iconBounds : painter.labelBounds;
            float anchorRatio = (axis == 0 && selected == 1) ? s.labelAlign * 0.5f : 0.5f;
            float unit = axis == 0 ? ux : uy;
            float size = (axis == 0 ? box.width() : box.height()) / Math.max(unit, 1f);
            int count = axis == 0 ? s.gx : s.gy;
            place(axis, edge * 0.5f * (count - size) + size * anchorRatio);
            invalidate();
        }

        private int snapGrid(float v, int count) {
            if (Math.abs(v - count / 2f) < 0.55f) return count / 2;
            if (Math.abs(v - 1f) < 0.5f) return 1;
            if (Math.abs(v - count + 1f) < 0.5f) return count - 1;
            return Compat.clamp(Math.round(v), 0, count);
        }

        /**
         * Element-to-element magnetic snapping through the shared SnapAligner.
         * Both icon and label rectangles snap edge/centre to every other visible
         * element, to the tile edges/centre and to the canvas edges/centre, then fall
         * back to the 1-cell grid snap. Both axes are resolved in one pass.
         */
        private void alignBoth(float rawX, float rawY) {
            RectTileSpec s = spec();
            RectF box = selected == 0 ? painter.iconBounds : painter.labelBounds;
            RectF other = selected == 0 ? painter.labelBounds : painter.iconBounds;
            boolean otherVisible = selected == 0 ? s.labelVisible : s.iconVisible;
            guideX = Float.NaN;
            guideY = Float.NaN;
            float px = magnetic ? snapGrid(rawX, s.gx) : rawX;
            float py = magnetic ? snapGrid(rawY, s.gy) : rawY;
            if (magnetic && !box.isEmpty()) {
                float curX = selected == 0 ? s.iconX + s.iconFineX / 100f : s.labelX + s.labelFineX / 100f;
                float curY = selected == 0 ? s.iconY + s.iconFineY / 100f : s.labelY + s.labelFineY / 100f;
                alignRect.set(box);
                alignRect.offset(rawX * ux - curX * ux, rawY * uy - curY * uy);
                aligner.resetEmpty();
                aligner.addTarget(0f, 0f, ux * s.gx, uy * s.gy);
                if (otherVisible && !other.isEmpty()) aligner.addTarget(other);
                aligner.snap(alignRect, Math.min(8f * density, Math.min(ux, uy) * 0.36f));
                if (aligner.snappedX) { px = rawX + aligner.deltaX / ux; guideX = aligner.guideX; }
                if (aligner.snappedY) { py = rawY + aligner.deltaY / uy; guideY = aligner.guideY; }
            }
            place(0, px);
            place(1, py);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (step <= 0f) return false;
            RectTileSpec s = spec();
            float x = event.getX() - sx;
            float y = event.getY() - sy;
            int action = Compat.getActionMasked(event);
            if (action == MotionEvent.ACTION_DOWN) {
                guideX = Float.NaN;
                guideY = Float.NaN;
                startX = x;
                startY = y;
                moved = false;
                painter.measure(s, tileRect, sampleName, font());
                float pad = (float) dp(10);
                boolean hitIcon = s.iconVisible
                    && x >= painter.iconBounds.left - pad && x <= painter.iconBounds.right + pad
                    && y >= painter.iconBounds.top - pad && y <= painter.iconBounds.bottom + pad;
                boolean hitLabel = s.labelVisible
                    && x >= painter.labelBounds.left - pad && x <= painter.labelBounds.right + pad
                    && y >= painter.labelBounds.top - pad && y <= painter.labelBounds.bottom + pad;
                int hit;
                if (selected == 0 && hitIcon) hit = 0;
                else if (selected == 1 && hitLabel) hit = 1;
                else if (hitIcon) hit = 0;
                else if (hitLabel) hit = 1;
                else hit = -1;
                if (hit >= 0) selectElement(hit);
                boolean curVisible = selected == 0 ? s.iconVisible : s.labelVisible;
                if (!curVisible) return false;
                float curX = selected == 0 ? s.iconX + s.iconFineX / 100f : s.labelX + s.labelFineX / 100f;
                float curY = selected == 0 ? s.iconY + s.iconFineY / 100f : s.labelY + s.labelFineY / 100f;
                dragDx = hit < 0 ? 0f : curX - x / ux;
                dragDy = hit < 0 ? 0f : curY - y / uy;
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                guideX = Float.NaN;
                guideY = Float.NaN;
                aligner.end();
                invalidate();
                return true;
            }
            if (dragging) {
                if (Math.abs(x - startX) > dp(3) || Math.abs(y - startY) > dp(3)) moved = true;
                if (moved) {
                    alignBoth(x / ux + dragDx, y / uy + dragDy);
                }
                invalidate();
                if (action == MotionEvent.ACTION_UP) {
                    dragging = false;
                    guideX = Float.NaN;
                    guideY = Float.NaN;
                    aligner.end();
                    performClick();
                }
            }
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }
    }
}
