package zes.grh.widget.calendar;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.NumberEdit;
import zes.grh.ui.settings.Reset;
import zes.grh.ui.settings.SettingsHistory;

public final class CalendarSettings {
    private static final Pattern DATE_PATTERN = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern SPLIT_PATTERN = Pattern.compile("[,\\uff0c\\s\\u3001]+");

    private interface IntCallback {
        void onSelect(int value);
    }

    private interface BoolCallback {
        void onChange(boolean checked);
    }

    /** A single-select option bar; {@link #select} lets related toggles keep it in sync. */
    private static final class Choice {
        final LinearLayout view;
        final IntCallback select;

        Choice(LinearLayout view, IntCallback select) {
            this.view = view;
            this.select = select;
        }
    }

    private final Activity a;
    private final SharedPreferences prefs;
    private final Locale locale;
    private final CalendarTile.Renderer renderTile;

    private final float density;
    private final Material theme;
    private final int ink;
    private final boolean light;
    private final int paper;
    private final int accent;
    private final int tint;
    private final CalendarStyle design;
    private boolean monday;
    private boolean sync;
    private final String days;
    private Month month;
    private int cols = 4;
    private int rows = 4;
    private final View preview;

    public CalendarSettings(Activity a, SharedPreferences prefs, Locale locale, CalendarTile.Renderer renderTile) {
        this.a = a;
        this.prefs = prefs;
        this.locale = locale != null ? locale : Locale.getDefault();
        this.renderTile = renderTile;
        this.density = a.getResources().getDisplayMetrics().density;
        this.theme = new Material(prefs, density, a);
        this.ink = theme.ink;
        this.light = ColorMath.calculateLuminance(ink) < 0.4;
        this.paper = light ? 0xfff1f3f6 : 0xff1c2025;
        this.accent = ColorMath.calculateContrast(theme.accent, paper) > 2.1 ? theme.accent : ink;
        this.tint = ColorMath.setAlphaComponent(accent, 42);
        this.design = CalendarStyle.read(prefs);
        this.monday = prefs.getBoolean("widgets.monday", false);
        this.sync = prefs.getBoolean("widgets.agenda", false);
        String rawDays = prefs.getString("widgets.holidays", "");
        this.days = rawDays != null ? rawDays : "";
        this.month = currentMonth();
        this.preview = new View(a) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF box = new RectF();
            {
                paint.setColor(ColorMath.compositeColors(theme.face, theme.base));
            }

            @Override
            protected void onDraw(Canvas c) {
                float unit = Math.min((float) getWidth() / cols, (float) getHeight() / rows);
                float w = unit * cols;
                float h = unit * rows;
                int state = c.save();
                c.translate((getWidth() - w) * 0.5f, (getHeight() - h) * 0.5f);
                float round = theme.round(w, h);
                Compat.drawRoundRect(c, box, 0f, 0f, w, h, round, round, paint);
                renderTile.render(c, w, h, cols, rows, ink, theme.accent, FontManager.current, design, month, sync);
                c.restoreToCount(state);
            }
        };
    }

    private Month currentMonth() {
        Set<String> set = new HashSet<String>();
        if (days.length() > 0) {
            String[] tokens = days.split(" ");
            for (int i = 0; i < tokens.length; i++) {
                set.add(tokens[i]);
            }
        }
        return new Month(System.currentTimeMillis(), monday, set, locale);
    }

    private int dp(int n) {
        return Math.round(n * density);
    }

    private LinearLayout.LayoutParams fill() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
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

    private TextView label(int id) {
        return label(id, 15f);
    }

    private TextView label(int id, float size) {
        TextView tv = new TextView(a);
        tv.setText(id);
        tv.setTextSize(size);
        tv.setTextColor(ink);
        tv.setTypeface(FontManager.current);
        tv.setPadding(dp(6), dp(6), dp(6), dp(6));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        return tv;
    }

    private TextView action(int id, final Runnable change) {
        TextView tv = label(id);
        tv.setTextColor(accent);
        tv.setMinHeight(dp(46));
        tv.setGravity(Gravity.CENTER);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                change.run();
            }
        });
        return tv;
    }

    private TextView section(int id) {
        TextView tv = label(id, 14f);
        tv.setTextColor(accent);
        tv.setTypeface(FontManager.current, Typeface.BOLD);
        tv.setPadding(dp(6), dp(16), dp(6), dp(4));
        return tv;
    }

    private Choice choice(final List<String> labels, int initial, final IntCallback change) {
        final LinearLayout bar = row();
        final IntCallback mark = new IntCallback() {
            @Override
            public void onSelect(int i) {
                for (int j = 0; j < labels.size(); j++) {
                    TextView item = (TextView) bar.getChildAt(j);
                    boolean sel = (i == j);
                    item.setSelected(sel);
                    item.setTextColor(sel ? accent : ink);
                    if (sel) {
                        GradientDrawable gd = new GradientDrawable();
                        gd.setColor(tint);
                        gd.setCornerRadius((float) dp(12));
                        Compat.setBackground(item, gd);
                    } else {
                        Compat.setBackground(item, null);
                    }
                }
            }
        };
        for (int i = 0; i < labels.size(); i++) {
            final int idx = i;
            TextView item = new TextView(a);
            item.setText(labels.get(i));
            item.setGravity(Gravity.CENTER);
            item.setTypeface(FontManager.current);
            item.setTextSize(14f);
            item.setMinHeight(dp(44));
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    mark.onSelect(idx);
                    change.onSelect(idx);
                    preview.invalidate();
                }
            });
            bar.addView(item, fill());
        }
        mark.onSelect(initial);
        return new Choice(bar, mark);
    }

    private LinearLayout options(List<String> labels, int initial, IntCallback change) {
        return choice(labels, initial, change).view;
    }

    private CheckBox toggle(int id, boolean initial, final BoolCallback change) {
        CheckBox cb = new CheckBox(a);
        cb.setText(id);
        cb.setTypeface(FontManager.current);
        cb.setTextColor(ink);
        cb.setChecked(initial);
        cb.setTextSize(15f);
        cb.setMinHeight(dp(48));
        cb.setPadding(dp(6), 0, dp(6), 0);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                change.onChange(checked);
                preview.invalidate();
            }
        });
        return cb;
    }

    private void addSlider(LinearLayout host, final int id, final int low, int high, int value,
                           final IntCallback change) {
        final TextView title = label(id);
        final int[] current = new int[]{ value };
        final IntCallback showNumber = new IntCallback() {
            @Override
            public void onSelect(int n) {
                current[0] = n;
                title.setText(a.getString(id) + "    " + n + "%");
            }
        };
        showNumber.onSelect(value);
        host.addView(title);

        final SeekBar bar = new SeekBar(a);
        bar.setContentDescription(a.getString(id));
        bar.setMax(high - low);
        bar.setProgress(value - low);
        Compat.tintSeekBar(bar, accent);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seek, int pos, boolean user) {
                int v = pos + low;
                showNumber.onSelect(v);
                change.onSelect(v);
                preview.invalidate();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seek) {}

            @Override
            public void onStopTrackingTouch(SeekBar seek) {}
        });
        host.addView(bar, ViewGroup.LayoutParams.MATCH_PARENT, dp(40));

        // Double-tap the numeric readout to type an exact value; the editor only exists in a dialog.
        NumberEdit.attach(
            title, a, a.getString(id), "%", low, high, 1, 0,
            new NumberEdit.IntSupplier() {
                @Override
                public int get() {
                    return current[0];
                }
            },
            ink, accent,
            new NumberEdit.IntConsumer() {
                @Override
                public void accept(int v) {
                    bar.setProgress(v - low);
                    showNumber.onSelect(v);
                    change.onSelect(v);
                    preview.invalidate();
                }
            }
        );
    }

    private boolean valid(String value) {
        String date = (value.length() == 5) ? ("2000-" + value) : value;
        if (!DATE_PATTERN.matcher(date).matches()) return false;
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            fmt.setLenient(false);
            return fmt.parse(date) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void show(final Runnable saved) {
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Configuration cfg = a.getResources().getConfiguration();
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int screenWdp = Compat.screenWidthDp(cfg) > 0 ? Compat.screenWidthDp(cfg) : Math.round(dm.widthPixels / density);
        int screenHdp = Compat.screenHeightDp(cfg) > 0 ? Compat.screenHeightDp(cfg) : Math.round(dm.heightPixels / density);
        boolean wide = screenWdp >= 620 && screenWdp > screenHdp;

        final EditText holidays = new EditText(a);
        holidays.setText(days);
        holidays.setTypeface(FontManager.current);
        holidays.setTextColor(ink);
        holidays.setHintTextColor(ColorMath.setAlphaComponent(ink, 126));
        holidays.setHint("01-01  2026-12-25");
        holidays.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(4096) });
        holidays.setMinLines(2);
        holidays.setMaxLines(6);

        final Runnable save = new Runnable() {
            @Override
            public void run() {
                String raw = holidays.getText().toString().trim();
                ArrayList<String> dates = new ArrayList<String>();
                if (raw.length() > 0) {
                    String[] tokens = SPLIT_PATTERN.split(raw);
                    for (int i = 0; i < tokens.length; i++) {
                        String t = tokens[i].trim();
                        if (t.length() > 0) dates.add(t);
                    }
                }
                String error = null;
                for (int i = 0; i < dates.size(); i++) {
                    if (!valid(dates.get(i))) {
                        error = dates.get(i);
                        break;
                    }
                }
                if (error != null) {
                    holidays.requestFocus();
                    String shortErr = error.length() > 24 ? error.substring(0, 24) : error;
                    holidays.setError(a.getString(R.string.widget_holiday_error, shortErr));
                    return;
                }
                if (a instanceof Home) {
                    SettingsHistory.recordCurrent((Home) a);
                }
                LinkedHashSet<String> unique = new LinkedHashSet<String>(dates);
                StringBuilder joined = new StringBuilder();
                for (String d : unique) {
                    if (joined.length() > 0) joined.append(' ');
                    joined.append(d);
                }
                Compat.applyPrefs(
                    design.save(prefs.edit())
                        .putBoolean("widgets.monday", monday)
                        .putBoolean("widgets.agenda", sync)
                        .putString("widgets.holidays", joined.toString())
                );
                dialog.dismiss();
                if (saved != null) saved.run();
            }
        };

        final LinearLayout titleControls = column();
        titleControls.addView(label(R.string.cal_edge));
        titleControls.addView(options(
            Arrays.asList(a.getString(R.string.cal_edges).split(",")),
            design.edge,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    design.edge = v;
                }
            }
        ));
        titleControls.addView(label(R.string.cal_align));
        titleControls.addView(options(
            Arrays.asList(a.getString(R.string.cal_aligns).split(",")),
            design.align,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    design.align = v;
                }
            }
        ));
        addSlider(titleControls, R.string.cal_size, 50, 200, design.size, new IntCallback() {
            @Override
            public void onSelect(int v) {
                design.size = v;
            }
        });
        addSlider(titleControls, R.string.cal_offset_x, -100, 100, design.x, new IntCallback() {
            @Override
            public void onSelect(int v) {
                design.x = v;
            }
        });
        addSlider(titleControls, R.string.cal_offset_y, -100, 100, design.y, new IntCallback() {
            @Override
            public void onSelect(int v) {
                design.y = v;
            }
        });

        final Runnable updateTitleVis = new Runnable() {
            @Override
            public void run() {
                titleControls.setVisibility((design.month || design.year) ? View.VISIBLE : View.GONE);
            }
        };
        updateTitleVis.run();

        final IntCallback[] wideSelectRef = new IntCallback[1];
        final IntCallback[] previewSelectRef = new IntCallback[1];

        final Runnable backToCalendarWide = new Runnable() {
            @Override
            public void run() {
                if (design.wideMode == CalendarStyle.WIDE_AGENDA_ONLY) {
                    design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY;
                    if (wideSelectRef[0] != null) wideSelectRef[0].onSelect(CalendarStyle.WIDE_CALENDAR_ONLY);
                }
            }
        };

        final CheckBox list = toggle(R.string.cal_list, design.list, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                design.list = checked;
                // 4x2 agenda-only needs the list; hiding it falls back to the month grid.
                if (!checked) backToCalendarWide.run();
            }
        });
        final TextView note = label(R.string.cal_list_hint, 13f);
        Compat.setViewAlpha(note, 0.72f);

        final Runnable showList = new Runnable() {
            @Override
            public void run() {
                int vis = sync ? View.VISIBLE : View.GONE;
                list.setVisibility(vis);
                note.setVisibility(vis);
            }
        };

        if (!sync) {
            // The list only has meaning while device events are on; keep saved state honest.
            design.list = false;
            design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY;
            list.setChecked(false);
        }
        // A stale agenda-only mode without its list cannot take effect; show calendar-only instead.
        if (design.wideMode == CalendarStyle.WIDE_AGENDA_ONLY && !design.list) {
            design.wideMode = CalendarStyle.WIDE_CALENDAR_ONLY;
        }

        final CheckBox agenda = toggle(R.string.widget_agenda, sync, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                sync = checked;
                // Turning device events on brings the list along; turning it off removes both.
                design.list = checked;
                list.setChecked(checked);
                if (!checked) backToCalendarWide.run();
                showList.run();
            }
        });
        showList.run();

        Choice wideChoice = choice(
            Arrays.asList(a.getString(R.string.cal_wide_calendar), a.getString(R.string.cal_wide_agenda)),
            design.wideMode,
            new IntCallback() {
                @Override
                public void onSelect(int mode) {
                    design.wideMode = mode;
                    if (mode == CalendarStyle.WIDE_AGENDA_ONLY) {
                        // Agenda-only is meaningful only with system events and the event list on.
                        if (!sync) agenda.setChecked(true);
                        if (!design.list) list.setChecked(true);
                        showList.run();
                    }
                    // Show the 4x2 tile this choice affects right away.
                    cols = 4;
                    rows = 2;
                    if (previewSelectRef[0] != null) previewSelectRef[0].onSelect(1);
                }
            }
        );
        wideSelectRef[0] = wideChoice.select;

        LinearLayout form = column();
        form.setPadding(wide ? dp(18) : 0, 0, 0, dp(8));
        form.addView(section(R.string.cal_heading));
        form.addView(toggle(R.string.cal_year, design.year, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                design.year = checked;
                updateTitleVis.run();
            }
        }));
        form.addView(toggle(R.string.cal_month, design.month, new BoolCallback() {
            @Override
            public void onChange(boolean checked) {
                design.month = checked;
                updateTitleVis.run();
            }
        }));
        TextView allOffNote = label(R.string.cal_all_off, 13f);
        Compat.setViewAlpha(allOffNote, 0.72f);
        form.addView(allOffNote);
        form.addView(titleControls);
        form.addView(section(R.string.cal_events));
        form.addView(agenda);
        form.addView(list);
        form.addView(note);
        form.addView(section(R.string.cal_wide_mode));
        form.addView(wideChoice.view);
        TextView wideHint = label(R.string.cal_wide_hint, 13f);
        Compat.setViewAlpha(wideHint, 0.72f);
        form.addView(wideHint);
        form.addView(section(R.string.cal_dates));
        form.addView(label(R.string.widget_week));
        form.addView(options(
            Arrays.asList(a.getString(R.string.widget_sunday), a.getString(R.string.widget_monday)),
            monday ? 1 : 0,
            new IntCallback() {
                @Override
                public void onSelect(int v) {
                    monday = (v == 1);
                    month = currentMonth();
                }
            }
        ));
        form.addView(label(R.string.widget_holidays));
        form.addView(holidays);
        TextView holidayHelp = label(R.string.widget_holiday_help, 13f);
        Compat.setViewAlpha(holidayHelp, 0.72f);
        form.addView(holidayHelp);
        form.addView(action(R.string.reset_default, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(a, Reset.Group.CALENDAR, new Runnable() {
                    @Override
                    public void run() {
                        dialog.dismiss();
                    }
                });
            }
        }));

        ScrollView scroll = new ScrollView(a);
        scroll.addView(form);

        LinearLayout display = column();
        display.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        Choice previewChoice = choice(
            Arrays.asList("4 \u00d7 4", "4 \u00d7 2", "2 \u00d7 2"),
            0,
            new IntCallback() {
                @Override
                public void onSelect(int idx) {
                    cols = (idx == 2) ? 2 : 4;
                    rows = (idx == 0) ? 4 : 2;
                }
            }
        );
        previewSelectRef[0] = previewChoice.select;
        previewChoice.view.setContentDescription(a.getString(R.string.cal_preview));
        display.addView(previewChoice.view);

        LinearLayout body = column();
        body.setPadding(dp(16), dp(8), dp(16), dp(12));
        LinearLayout header = row();
        header.addView(label(R.string.widget_calendar, 19f), fill());
        header.addView(action(android.R.string.cancel, new Runnable() {
            @Override
            public void run() {
                dialog.dismiss();
            }
        }));
        header.addView(action(R.string.widget_save, save));
        body.addView(header);

        LinearLayout content = wide ? row() : column();
        if (wide) {
            content.addView(display, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            content.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            content.addView(display, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.44f));
            content.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.56f));
        }
        body.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        dialog.setContentView(body);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(paper);
        bg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        Compat.setBackground(body, bg);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        CompatDialogChrome.show(dialog);
        if (w != null) {
            w.setLayout(
                Math.min(dp(980), dp(screenWdp) * 96 / 100),
                Math.min(dp(840), dp(screenHdp) * 94 / 100)
            );
        }
        CompatDialogChrome.applyWindowFix(dialog);
    }
}
