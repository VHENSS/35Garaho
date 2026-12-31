package zes.grh.widget.clock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.SnapAligner;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.NumberEdit;
import zes.grh.ui.settings.Reset;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.ui.settings.StyledSpinner;

/** Editing happens on a private copy. No partial changes survive a cancelled dialog. */
public final class ClockEditor {
    private interface IntCallback {
        void onSelect(int value);
    }

    private interface BoolCallback {
        void onChange(boolean checked);
    }

    private final Activity a;
    private final SharedPreferences prefs;
    private final Clock clock;
    private final Locale locale;
    private final Runnable closed;

    private final float density;
    private final Material theme;
    private final int surface;
    private final int accent;
    private final int marker;
    private final int gridColor;
    private final int axisColor;
    private final boolean dark;
    private final Dialog dialog;

    private boolean magnetic;
    private SeekBar fineXControl = null;
    private SeekBar fineYControl = null;
    private final LinearLayout controls;
    private final Board board;
    private int selected = 0;
    private EditText field = null;
    private final Spinner picker;
    private final ScrollView scroll;
    private SeekBar sizeControl = null;
    private final Button save;
    private final Button add;
    private final Button remove;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            clock.tick(now, false);
            board.invalidate();
            boolean fast = false;
            for (int i = 0; i < clock.blocks.size(); i++) {
                Block b = clock.blocks.get(i);
                if (b.hasSeconds() || b.metric > 0) {
                    fast = true;
                    break;
                }
            }
            long interval = fast ? 1000L : 60000L;
            board.postDelayed(this, interval - (now % interval));
        }
    };

    public ClockEditor(Activity a, SharedPreferences prefs, Clock clock, Locale locale, Runnable closed) {
        this.a = a;
        this.prefs = prefs;
        this.clock = clock;
        this.locale = locale != null ? locale : Locale.getDefault();
        this.closed = closed;
        this.density = a.getResources().getDisplayMetrics().density;
        this.theme = new Material(prefs, density, a);
        this.surface = ColorMath.compositeColors(theme.face, theme.base);
        this.accent = theme.accent;
        this.marker = ColorMath.calculateContrast(accent, surface) > 2.0 ? accent : theme.ink;
        this.gridColor = ColorMath.setAlphaComponent(theme.ink, 26);
        this.axisColor = ColorMath.setAlphaComponent(marker, 92);
        this.dark = ColorMath.calculateLuminance(theme.ink) > 0.45;
        this.dialog = new Dialog(
            a,
            dark ? android.R.style.Theme_Holo_Dialog_NoActionBar
                : android.R.style.Theme_Holo_Light_Dialog_NoActionBar
        );
        this.magnetic = prefs.getBoolean("widgets.magnetic", true);
        this.controls = column();
        this.board = new Board();
        this.picker = new Spinner(a);
        this.scroll = new ScrollView(a);

        this.save = button(R.string.widget_save, new Runnable() {
            @Override
            public void run() {
                if (ClockEditor.this.a instanceof Home) {
                    SettingsHistory.recordCurrent((Home) ClockEditor.this.a);
                }
                Compat.applyPrefs(ClockEditor.this.prefs.edit().putBoolean("widgets.magnetic", magnetic));
                ClockEditor.this.clock.save(ClockEditor.this.prefs);
                dialog.dismiss();
            }
        });
        this.add = button(R.string.widget_clock_add, new Runnable() {
            @Override
            public void run() {
                addBlock();
            }
        });
        this.remove = button(R.string.widget_clock_remove, new Runnable() {
            @Override
            public void run() {
                if (currentBlock() != null) {
                    ClockEditor.this.clock.blocks.remove(selected);
                    selected = Math.max(0, Math.min(selected, ClockEditor.this.clock.blocks.size() - 1));
                    render();
                }
            }
        });
    }

    private Typeface font() {
        return FontManager.current;
    }

    private Block currentBlock() {
        return (selected >= 0 && selected < clock.blocks.size()) ? clock.blocks.get(selected) : null;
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

    private Button button(int res, final Runnable action) {
        Button btn = new Button(a, null, android.R.attr.borderlessButtonStyle);
        btn.setText(res);
        btn.setTextColor(res == R.string.widget_save ? marker : theme.ink);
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

    public void pause() {
        board.removeCallbacks(tick);
    }

    public void resume() {
        pause();
        if (dialog.isShowing()) tick.run();
    }

    public void dismiss() {
        dialog.dismiss();
    }

    public void show() {
        clock.load(prefs);
        Configuration cfg = a.getResources().getConfiguration();
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int screenWdp = Compat.screenWidthDp(cfg) > 0 ? Compat.screenWidthDp(cfg) : Math.round(dm.widthPixels / density);
        int screenHdp = Compat.screenHeightDp(cfg) > 0 ? Compat.screenHeightDp(cfg) : Math.round(dm.heightPixels / density);
        boolean wide = screenWdp >= 610 && screenWdp > screenHdp;

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body = column();
        GradientDrawable bodyBg = new GradientDrawable();
        bodyBg.setColor(dark ? 0xff202329 : 0xfff8f9fb);
        bodyBg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        Compat.setBackground(body, bodyBg);
        body.setPadding(dp(18), dp(10), dp(18), dp(14));

        LinearLayout header = row();
        TextView titleView = text(a.getString(R.string.widget_clock_editor) + "  " + clock.cols + "\u00d7" + clock.rows);
        titleView.setTextSize(19f);
        titleView.setTypeface(font(), Typeface.BOLD);
        header.addView(titleView, weight());
        header.addView(button(android.R.string.cancel, new Runnable() {
            @Override
            public void run() {
                dialog.dismiss();
            }
        }));
        header.addView(save);
        body.addView(header);

        LinearLayout left = column();
        left.addView(board, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView guidance = text(a.getString(R.string.widget_clock_guidance));
        guidance.setGravity(Gravity.CENTER);
        left.addView(guidance);

        LinearLayout right = column();
        if (wide) right.setPadding(dp(20), 0, 0, 0);
        LinearLayout toolbar = row();
        picker.setContentDescription(a.getString(R.string.widget_clock_block));
        toolbar.addView(picker, weight());
        toolbar.addView(add);
        toolbar.addView(remove);
        right.addView(toolbar);
        scroll.addView(controls);
        right.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = wide ? row() : column();
        if (wide) {
            content.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            content.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            float leftWeight = (clock.cols > clock.rows) ? 0.32f : 0.43f;
            float rightWeight = (clock.cols > clock.rows) ? 0.68f : 0.57f;
            content.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, leftWeight));
            content.addView(right, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, rightWeight));
        }
        body.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(body);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                pause();
                if (closed != null) closed.run();
            }
        });
        if (a instanceof Home) {
            ((Home) a).showDialogKeepingBars(dialog);
        } else {
            CompatDialogChrome.show(dialog);
        }
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            Compat.setDimAmount(w, 0.34f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setLayout(
                Math.min(dp(1100), dp(screenWdp - 14)),
                Math.min(dp(900), dp(screenHdp - 42))
            );
        }
        CompatDialogChrome.applyWindowFix(dialog);
        render();
    }

    private void addBlock() {
        final String[] baseNames = a.getString(R.string.widget_clock_sources).split(",");
        int[] metricRes = new int[]{
            R.string.clock_metrics_brightness,
            R.string.clock_metrics_volume,
            R.string.clock_metrics_battery
        };
        String[] names = new String[baseNames.length + metricRes.length];
        for (int i = 0; i < baseNames.length; i++) names[i] = baseNames[i];
        for (int i = 0; i < metricRes.length; i++) names[baseNames.length + i] = a.getString(metricRes[i]);

        AlertDialog metricDialog = new AlertDialog.Builder(a).setItems(names, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int i) {
                int metricKind = (i >= baseNames.length) ? (i - baseNames.length + 1) : 0;
                if (metricKind > 0) {
                    Block mb = new Block(a.getString(metricNameRes(metricKind)), clock.gx / 2, clock.gy / 2, 15);
                    mb.widthLimit = clock.gx;
                    mb.metric = metricKind;
                    clock.blocks.add(mb);
                    selected = clock.blocks.size() - 1;
                    render();
                    return;
                }
                String[] patterns = new String[]{
                    "HH:mm", "ss", "MM.dd", "EEEE", "yyyy", "yyyy.MM.dd",
                    a.getString(R.string.widget_clock_literal)
                };
                String pattern = patterns[i];
                Block b = new Block(
                    pattern,
                    clock.gx / 2,
                    clock.gy / 2,
                    (i == 4) ? (clock.defaultSide * 5) : 14
                );
                b.split = (i == 4);
                b.widthLimit = clock.gx;
                b.yearSide = (i == 4) ? clock.defaultSide : 0;
                b.literal = (i == 6);
                clock.blocks.add(b);
                selected = clock.blocks.size() - 1;
                render();
                if (i >= 5 && i < baseNames.length && field != null) {
                    field.requestFocus();
                    field.selectAll();
                }
            }
        }).create();
        CompatDialogChrome.show(metricDialog);
    }

    private int metricNameRes(int kind) {
        if (kind == 1) return R.string.clock_metrics_brightness;
        if (kind == 2) return R.string.clock_metrics_volume;
        return R.string.clock_metrics_battery;
    }

    private String blockLabel(Block b) {
        return b.metric > 0 ? a.getString(metricNameRes(b.metric)) : b.pattern;
    }

    private void bindSpinner(final Spinner view, final List<String> values, int initial, final IntCallback change) {
        view.setOnItemSelectedListener(null);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
            a, android.R.layout.simple_spinner_item, values
        ) {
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
                    i, view, theme.ink, surface, marker, font()
                );
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        view.setAdapter(adapter);
        StyledSpinner.configure(view, a, theme.ink, surface);
        int clamped = values.isEmpty() ? 0 : Compat.clamp(initial, 0, values.size() - 1);
        if (!values.isEmpty()) view.setSelection(clamped, false);
        final int[] previous = new int[]{ clamped };
        view.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> v, View child, int i, long id) {
                if (i >= 0 && i < values.size() && i == v.getSelectedItemPosition() && previous[0] != i) {
                    previous[0] = i;
                    change.onSelect(i);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> v) {}
        });
    }

    private LinearLayout choice(int labelRes, int labelsRes, int index, final IntCallback change) {
        LinearLayout col = column();
        col.addView(text(a.getString(labelRes)));
        Spinner view = new Spinner(a);
        view.setContentDescription(a.getString(labelRes));
        bindSpinner(view, Arrays.asList(a.getString(labelsRes).split(",")), index, new IntCallback() {
            @Override
            public void onSelect(int v) {
                change.onSelect(v);
                board.invalidate();
            }
        });
        col.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        return col;
    }

    private String formatSliderDescription(int labelRes, int n, int divisor) {
        String val;
        if (divisor == -1) {
            val = (n / 10f) + "%";
        } else if (divisor == 0) {
            val = n + "%";
        } else if (divisor == 1) {
            val = Integer.toString(n);
        } else {
            val = Float.toString((float) n / divisor);
        }
        return a.getString(labelRes) + "   " + val;
    }

    private void slider(final int labelRes, final int low, int high, int value, final int divisor,
                        final IntCallback change) {
        final int[] current = new int[]{ Compat.clamp(value, low, high) };
        final TextView caption = text(formatSliderDescription(labelRes, current[0], divisor));
        controls.addView(caption);

        final SeekBar bar = new SeekBar(a);
        bar.setContentDescription(a.getString(labelRes));
        bar.setMax(high - low);
        bar.setProgress(current[0] - low);
        if (labelRes == R.string.widget_clock_year_side) sizeControl = bar;
        if (labelRes == R.string.widget_clock_x) fineXControl = bar;
        if (labelRes == R.string.widget_clock_y) fineYControl = bar;
        Compat.tintSeekBar(bar, marker);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seek, int progress, boolean user) {
                int n = progress + low;
                current[0] = n;
                caption.setText(formatSliderDescription(labelRes, n, divisor));
                if (user) {
                    change.onSelect(n);
                    board.invalidate();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seek) {}

            @Override
            public void onStopTrackingTouch(SeekBar seek) {}
        });
        controls.addView(bar, ViewGroup.LayoutParams.MATCH_PARENT, dp(40));

        int scale;
        if (divisor == -1) scale = 10;
        else if (divisor == 0 || divisor == 1) scale = 1;
        else scale = divisor;

        int decimals;
        if (divisor == -1 || divisor == 10) decimals = 1;
        else if (divisor == 100) decimals = 2;
        else decimals = 0;

        String unit = (divisor == -1 || divisor == 0) ? "%" : "";
        NumberEdit.attach(
            caption, a, a.getString(labelRes), unit, low, high,
            scale, decimals,
            new NumberEdit.IntSupplier() {
                @Override
                public int get() {
                    return current[0];
                }
            },
            theme.ink, marker,
            new NumberEdit.IntConsumer() {
                @Override
                public void accept(int v) {
                    current[0] = v;
                    bar.setProgress(v - low);
                    caption.setText(formatSliderDescription(labelRes, v, divisor));
                    change.onSelect(v);
                    board.invalidate();
                }
            }
        );
    }

    private CheckBox toggle(int labelRes, boolean initial, final BoolCallback change) {
        CheckBox cb = new CheckBox(a);
        cb.setTypeface(font());
        cb.setText(labelRes);
        cb.setTextColor(theme.ink);
        cb.setChecked(initial);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                change.onChange(checked);
                board.invalidate();
            }
        });
        return cb;
    }

    private void select(int index) {
        if (index == selected || !save.isEnabled()) return;
        selected = index;
        render();
    }

    private void render() {
        controls.removeAllViews();
        sizeControl = null;
        fineXControl = null;
        fineYControl = null;
        field = null;
        scroll.scrollTo(0, 0);
        board.removeCallbacks(tick);
        tick.run();

        save.setEnabled(true);
        add.setEnabled(clock.blocks.size() < 64);
        Block b = currentBlock();
        remove.setEnabled(b != null);
        picker.setEnabled(b != null);

        ArrayList<String> pickerItems = new ArrayList<String>(clock.blocks.size());
        for (int i = 0; i < clock.blocks.size(); i++) {
            pickerItems.add((i + 1) + "   " + blockLabel(clock.blocks.get(i)));
        }
        bindSpinner(picker, pickerItems, selected, new IntCallback() {
            @Override
            public void onSelect(int idx) {
                select(idx);
            }
        });

        LinearLayout presetRow = row();
        presetRow.addView(button(R.string.widget_clock_horizontal, new Runnable() {
            @Override
            public void run() {
                clock.horizontal();
                selected = 0;
                render();
            }
        }), weight());
        presetRow.addView(button(R.string.widget_clock_default, new Runnable() {
            @Override
            public void run() {
                Reset.ask(a, R.string.widget_clock_default, new Runnable() {
                    @Override
                    public void run() {
                        clock.reset();
                        selected = 0;
                        render();
                    }
                });
            }
        }), weight());
        controls.addView(presetRow);

        if (b != null) renderBlock(b);

        TextView padHeading = text(a.getString(R.string.widget_clock_padding));
        padHeading.setTextSize(17f);
        controls.addView(padHeading);
        int[] labels = new int[]{
            R.string.widget_clock_left, R.string.widget_clock_top,
            R.string.widget_clock_right, R.string.widget_clock_bottom
        };
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            slider(labels[i], 0, 450, clock.padding[i], -1, new IntCallback() {
                @Override
                public void onSelect(int v) {
                    clock.padding[idx] = v;
                }
            });
        }
    }

    private void renderBlock(final Block b) {
        LinearLayout topToggles = row();
        topToggles.addView(toggle(R.string.widget_clock_visible, b.visible, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                b.visible = checked;
                b.update(new Date(), locale, true);
                resume();
            }
        }), weight());
        topToggles.addView(toggle(R.string.widget_clock_accent, b.accent, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                b.accent = checked;
            }
        }), weight());
        controls.addView(topToggles);

        controls.addView(toggle(R.string.z_magnetic, magnetic, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                magnetic = checked;
            }
        }));

        if (b.metric > 0) {
            TextView metricSec = text(a.getString(R.string.clock_metrics_section));
            metricSec.setTextSize(17f);
            controls.addView(metricSec);
            TextView metricHint = text(a.getString(R.string.clock_metrics_hint));
            metricHint.setTextSize(12f);
            controls.addView(metricHint);
            controls.addView(choice(R.string.clock_metrics_kind, R.string.clock_metrics_kinds, b.metric - 1,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.metric = v + 1;
                        clock.tick(System.currentTimeMillis(), true);
                        render();
                    }
                }));
            controls.addView(choice(R.string.clock_metrics_display, R.string.clock_metrics_displays, b.metricDisplay,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.metricDisplay = v;
                        clock.tick(System.currentTimeMillis(), true);
                    }
                }));
            slider(R.string.clock_metrics_ring_width, 3, 35, b.ringWidth, 0, new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.ringWidth = v;
                }
            });
        }

        String[] names = a.getString(R.string.z_align).split(",");
        if (names.length >= 6) {
            for (int axis = 0; axis <= 1; axis++) {
                final int ax = axis;
                LinearLayout alignRow = row();
                for (int i = 0; i <= 2; i++) {
                    final int edge = i;
                    Button btn = button(R.string.z_align, new Runnable() {
                        @Override
                        public void run() {
                            board.quick(b, ax, edge);
                        }
                    });
                    btn.setText(names[axis * 3 + i]);
                    btn.setTextSize(13f);
                    btn.setTextColor(marker);
                    alignRow.addView(btn, weight());
                }
                controls.addView(alignRow);
            }
        }

        if (b.yearSide > 0) {
            controls.addView(choice(R.string.widget_clock_layout, R.string.widget_clock_layouts, b.split ? 0 : 1,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.split = (v == 0);
                        if (!b.split && b.direction == 1) b.direction = 0;
                        b.update(new Date(), locale, true);
                        render();
                    }
                }));
            if (b.isSquare()) {
                controls.addView(text(a.getString(R.string.widget_clock_resize)));
                slider(R.string.widget_clock_year_side, 2, Math.min(clock.gx, clock.gy), b.yearSide, 1,
                    new IntCallback() {
                        @Override
                        public void onSelect(int v) {
                            b.yearSide = v;
                        }
                    });
            }
        }

        if (b.metric > 0) {
            controls.addView(choice(R.string.widget_clock_family, R.string.widget_clock_families, b.family,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.family = v;
                    }
                }));
            LinearLayout waRow = row();
            waRow.addView(choice(R.string.widget_clock_weight, R.string.widget_clock_weights, b.weight,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.weight = v;
                    }
                }), weight());
            waRow.addView(choice(R.string.widget_clock_align, R.string.widget_clock_alignments, b.align,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.align = v;
                    }
                }), weight());
            controls.addView(waRow);
            controls.addView(choice(R.string.widget_clock_direction, R.string.widget_clock_directions, b.direction,
                new IntCallback() {
                    @Override
                    public void onSelect(int v) {
                        b.direction = v;
                    }
                }));
            addCommonSliders(b, false);
            return;
        }

        final EditText input = new EditText(a);
        input.setTypeface(font());
        input.setTextColor(theme.ink);
        input.setSingleLine();
        input.setHint(a.getString(b.literal ? R.string.widget_clock_literal : R.string.widget_clock_pattern));
        input.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(128) });
        input.setText(b.pattern);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable value) {
                String old = b.pattern;
                b.pattern = value != null ? value.toString() : "";
                boolean valid = b.update(new Date(), locale, true);
                if (!valid) {
                    b.pattern = old;
                    b.update(new Date(), locale, true);
                }
                input.setError(valid ? null : a.getString(R.string.widget_clock_invalid));
                save.setEnabled(valid);
                add.setEnabled(valid && clock.blocks.size() < 64);
                picker.setEnabled(valid);
                if (valid) {
                    View selView = picker.getSelectedView();
                    if (selView instanceof TextView) {
                        ((TextView) selView).setText((selected + 1) + "   " + b.pattern);
                    }
                    board.removeCallbacks(tick);
                    tick.run();
                }
            }
        });
        field = input;
        controls.addView(input);

        if (!b.literal) {
            TextView fmtHint = text(a.getString(R.string.widget_clock_format_hint));
            fmtHint.setTextSize(12f);
            controls.addView(fmtHint);
        }

        LinearLayout dlRow = row();
        dlRow.addView(choice(R.string.widget_clock_direction, R.string.widget_clock_directions, b.direction,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.direction = v;
                    b.update(new Date(), locale, true);
                }
            }), weight());
        dlRow.addView(choice(R.string.widget_clock_language, R.string.widget_clock_languages, b.language,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.language = v;
                    b.update(new Date(), locale, true);
                }
            }), weight());
        controls.addView(dlRow);

        controls.addView(choice(R.string.widget_clock_family, R.string.widget_clock_families, b.family,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.family = v;
                }
            }));
        if (FontManager.original == null || FontManager.imported == null) {
            TextView fontHint = text(a.getString(R.string.widget_clock_font_hint));
            fontHint.setTextSize(12f);
            controls.addView(fontHint);
        }

        LinearLayout waRow = row();
        waRow.addView(choice(R.string.widget_clock_weight, R.string.widget_clock_weights, b.weight,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.weight = v;
                }
            }), weight());
        waRow.addView(choice(R.string.widget_clock_align, R.string.widget_clock_alignments, b.align,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.align = v;
                }
            }), weight());
        controls.addView(waRow);

        addCommonSliders(b, b.isSquare());
        if (b.yearSide == 0) {
            controls.addView(toggle(R.string.widget_clock_split, b.split, new BoolCallback() {
                @Override
                public void onChange(boolean checked) {
                    b.split = checked;
                    b.update(new Date(), locale, true);
                }
            }));
        }
    }

    private void addCommonSliders(final Block b, boolean isSquare) {
        slider(R.string.widget_clock_size, 3, 80, b.size, 10, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.size = v;
            }
        });
        if (!isSquare) {
            slider(R.string.widget_clock_width, 1, clock.gx, b.widthLimit, 1, new IntCallback() {
                @Override
                public void onSelect(int v) {
                    b.widthLimit = v;
                }
            });
        }
        slider(R.string.widget_clock_space, -10, 40, b.spacing, 100, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.spacing = v;
            }
        });
        slider(R.string.widget_clock_opacity, 0, 100, b.opacity, 0, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.opacity = v;
            }
        });
        slider(R.string.widget_clock_leading, 40, 250, b.leading, 0, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.leading = v;
            }
        });
        slider(R.string.widget_clock_x, -100, 100, b.fineX, 100, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.fineX = v;
            }
        });
        slider(R.string.widget_clock_y, -100, 100, b.fineY, 100, new IntCallback() {
            @Override
            public void onSelect(int v) {
                b.fineY = v;
            }
        });
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    private final class Board extends View {
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float sx = 0f;
        private float sy = 0f;
        private float dx = 0f;
        private float dy = 0f;
        private float step = 0f;
        private boolean dragging = false;
        private boolean resizing = false;
        private float guideX = Float.NaN;
        private float guideY = Float.NaN;
        private boolean moved = false;
        private float startX = 0f;
        private float startY = 0f;
        private final RectF area = clock.content;
        private final SnapAligner aligner = new SnapAligner();
        private final RectF alignRect = new RectF();

        Board() {
            super(a);
            grid.setStyle(Paint.Style.STROKE);
        }

        private float ux() {
            return area.width() / clock.gx;
        }

        private float uy() {
            return area.height() / clock.gy;
        }

        @Override
        protected void onDraw(Canvas c) {
            step = Math.min((float) getWidth() / clock.gx, (float) getHeight() / clock.gy);
            if (step <= 0f) return;
            float w = step * clock.gx;
            float h = step * clock.gy;
            sx = (getWidth() - w) * 0.5f;
            sy = (getHeight() - h) * 0.5f;
            c.save();
            c.translate(sx, sy);
            c.clipRect(0f, 0f, w, h);
            c.drawColor(surface);
            clock.measure(w, h);
            float uX = ux();
            float uY = uy();
            grid.setStrokeWidth(density * 0.6f);
            for (int x = 0; x <= clock.gx; x++) {
                grid.setColor(x == clock.gx / 2 ? axisColor : gridColor);
                c.drawLine(area.left + uX * x, area.top, area.left + uX * x, area.bottom, grid);
            }
            for (int y = 0; y <= clock.gy; y++) {
                grid.setColor(y == clock.gy / 2 ? axisColor : gridColor);
                c.drawLine(area.left, area.top + uY * y, area.right, area.top + uY * y, grid);
            }
            clock.draw(c, w, h, theme.ink, accent, font());
            Block current = currentBlock();
            grid.setColor(axisColor);
            c.drawRect(area, grid);
            for (int i = 0; i < clock.blocks.size(); i++) {
                Block b = clock.blocks.get(i);
                if (b.visible && b.isSquare()) c.drawRect(b.bounds, grid);
            }
            if (current != null && current.visible) {
                grid.setColor(marker);
                grid.setStrokeWidth(density);
                c.drawRect(current.bounds, grid);
                c.drawCircle(
                    area.left + uX * (current.x + current.fineX / 100f),
                    area.top + uY * (current.y + current.fineY / 100f),
                    3f * density,
                    grid
                );
                if (current.isSquare()) {
                    grid.setStyle(Paint.Style.FILL);
                    c.drawCircle(current.bounds.right, current.bounds.bottom, density * 6f, grid);
                    grid.setStyle(Paint.Style.STROKE);
                }
            }
            if (dragging && magnetic && !resizing) {
                grid.setColor(marker);
                grid.setStrokeWidth(density * 1.15f);
                if (isFinite(guideX)) c.drawLine(guideX, 0f, guideX, h, grid);
                if (isFinite(guideY)) c.drawLine(0f, guideY, w, guideY, grid);
            }
            c.restore();
        }

        // Convert edge and centre alignments back to the block's own text anchor.
        private void place(Block b, int axis, float position) {
            int max = (axis == 0) ? clock.gx : clock.gy;
            float exact = Compat.clamp(position, 0f, (float) max);
            int cell = Math.round(exact);
            int fine = Math.round((exact - cell) * 100f);
            if (axis == 0) {
                b.x = cell;
                b.fineX = fine;
                if (fineXControl != null) fineXControl.setProgress(fine + 100);
            } else {
                b.y = cell;
                b.fineY = fine;
                if (fineYControl != null) fineYControl.setProgress(fine + 100);
            }
        }

        void quick(Block b, int axis, int edge) {
            if (!b.visible || area.isEmpty()) return;
            float anchor = (axis == 0 && !b.isSquare()) ? (b.align * 0.5f) : 0.5f;
            float size = (axis == 0) ? (b.bounds.width() / ux()) : (b.bounds.height() / uy());
            int count = (axis == 0) ? clock.gx : clock.gy;
            place(b, axis, edge * 0.5f * (count - size) + size * anchor);
            invalidate();
        }

        /**
         * Element-to-element magnetic snapping through the shared SnapAligner:
         * every block edge and centre snaps to every other block's edges and centre,
         * to the widget content area edges/centre, and to the canvas edges/centre.
         * Falls back to the 1-cell grid snap on any axis with no target in range.
         */
        private void snapBlock(Block b, float rawX, float rawY) {
            guideX = Float.NaN;
            guideY = Float.NaN;
            boolean snappedX = false;
            boolean snappedY = false;
            float px = rawX;
            float py = rawY;
            if (magnetic && !b.bounds.isEmpty()) {
                float curAX = area.left + ux() * (b.x + b.fineX / 100f);
                float curAY = area.top + uy() * (b.y + b.fineY / 100f);
                alignRect.set(b.bounds);
                alignRect.offset(area.left + ux() * rawX - curAX, area.top + uy() * rawY - curAY);
                aligner.resetEmpty();
                aligner.addTarget(area.left, area.top, area.right, area.bottom);
                for (int i = 0; i < clock.blocks.size(); i++) {
                    Block other = clock.blocks.get(i);
                    if (other == b || !other.visible || other.bounds.isEmpty()) continue;
                    aligner.addTarget(other.bounds);
                }
                aligner.snap(alignRect, Math.min(8f * density, Math.min(ux(), uy()) * 0.36f));
                if (aligner.snappedX) { px = rawX + aligner.deltaX / ux(); guideX = aligner.guideX; snappedX = true; }
                if (aligner.snappedY) { py = rawY + aligner.deltaY / uy(); guideY = aligner.guideY; snappedY = true; }
            }
            place(b, 0, snappedX ? px : (float) snap(rawX, clock.gx));
            place(b, 1, snappedY ? py : (float) snap(rawY, clock.gy));
        }

        private int snap(float v, int count) {
            if (Math.abs(v - count / 2f) < 0.63f) return count / 2;
            if (Math.abs(v - 1f) < 0.59f) return 1;
            if (Math.abs(v - count + 1f) < 0.59f) return count - 1;
            return Compat.clamp(Math.round(v), 0, count);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (step <= 0f || currentBlock() == null) return false;
            float x = event.getX() - sx;
            float y = event.getY() - sy;
            int action = Compat.getActionMasked(event);
            if (action == MotionEvent.ACTION_DOWN) {
                guideX = Float.NaN;
                guideY = Float.NaN;
                startX = x;
                startY = y;
                moved = false;
                Block current = currentBlock();
                if (current == null) return false;
                resizing = current.visible && current.isSquare()
                    && Math.abs(current.bounds.right - x) < dp(15)
                    && Math.abs(current.bounds.bottom - y) < dp(15);
                if (resizing) {
                    dx = x + y;
                    dy = (float) current.yearSide;
                } else {
                    int hit = -1;
                    for (int i = clock.blocks.size() - 1; i >= 0; i--) {
                        Block cand = clock.blocks.get(i);
                        if (cand.visible && cand.bounds.contains(x, y)) {
                            hit = i;
                            break;
                        }
                    }
                    if (hit >= 0) select(hit);
                    Block b = currentBlock();
                    if (b == null || !b.visible) return false;
                    dx = (hit < 0) ? 0f : (b.x + b.fineX / 100f - (x - area.left) / ux());
                    dy = (hit < 0) ? 0f : (b.y + b.fineY / 100f - (y - area.top) / uy());
                }
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                aligner.end();
                guideX = Float.NaN;
                guideY = Float.NaN;
                invalidate();
                return true;
            }
            if (dragging) {
                Block b = currentBlock();
                if (b == null) return false;
                if (resizing) {
                    b.yearSide = Compat.clamp(
                        Math.round(dy + (x + y - dx) / Math.min(ux(), uy())),
                        2,
                        Math.min(clock.gx, clock.gy)
                    );
                    if (sizeControl != null) sizeControl.setProgress(b.yearSide - 2);
                } else {
                    if (Math.abs(x - startX) > dp(3) || Math.abs(y - startY) > dp(3)) moved = true;
                    if (moved) {
                        snapBlock(b, (x - area.left) / ux() + dx, (y - area.top) / uy() + dy);
                    }
                }
                invalidate();
                if (action == MotionEvent.ACTION_UP) {
                    dragging = false;
                    aligner.end();
                    guideX = Float.NaN;
                    guideY = Float.NaN;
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
