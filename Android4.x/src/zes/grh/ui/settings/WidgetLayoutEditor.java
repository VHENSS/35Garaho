package zes.grh.ui.settings;

import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextPaint;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.Languages;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;
import zes.grh.core.SnapAligner;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.launcher.WidgetTargets;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetParts;

/**
 * Unified Clock-style editor for the non-clock built-in components. The left hand side
 * draws the real widget, anchors are recorded from WidgetParts.begin while drawing, and
 * all dragging operates on raw screen coordinates. Everything is live: there is no draft.
 */
public final class WidgetLayoutEditor {
    private interface IntChange {
        void run(int value);
    }

    private interface BoolChange {
        void run(boolean value);
    }

    private WidgetLayoutEditor() {}

    /** Human name of a widget element, shared by the layout editor and old entry points. */
    public static String widgetPartLabel(Home h, String widget, String part) {
        String key = widget + "." + part;
        int res;
        switch (key) {
            case "calendar.title": res = R.string.widget_fonts_cal_title; break;
            case "calendar.weekday": res = R.string.widget_fonts_cal_weekday; break;
            case "calendar.day": res = R.string.widget_fonts_cal_day; break;
            case "calendar.agenda": res = R.string.widget_fonts_cal_agenda; break;
            case "weather.icon":
            case "alarm.icon": res = R.string.widget_parts_icon; break;
            case "weather.value": res = R.string.widget_fonts_wx_value; break;
            case "weather.city": res = R.string.widget_fonts_wx_city; break;
            case "weather.status": res = R.string.widget_fonts_wx_status; break;
            case "weather.details": res = R.string.widget_fonts_wx_details; break;
            case "weather.forecast": res = R.string.widget_parts_forecast; break;
            case "alarm.time": res = R.string.widget_fonts_alarm_time; break;
            case "alarm.weekday": res = R.string.widget_fonts_alarm_weekday; break;
            case "alarm.countdown": res = R.string.widget_fonts_alarm_countdown; break;
            case "music.cover": res = R.string.widget_parts_cover; break;
            case "music.caption": res = R.string.widget_fonts_music_caption; break;
            case "music.prev": res = R.string.widget_parts_prev; break;
            case "music.play": res = R.string.widget_parts_play; break;
            case "music.next": res = R.string.widget_parts_next; break;
            case "controls.bright_down": res = R.string.widget_parts_bright_down; break;
            case "controls.bright_up": res = R.string.widget_parts_bright_up; break;
            case "controls.vol_down": res = R.string.widget_parts_vol_down; break;
            case "controls.vol_up": res = R.string.widget_parts_vol_up; break;
            case "controls.mute": res = R.string.widget_parts_mute; break;
            default: res = R.string.widget_parts_title; break;
        }
        return h.getString(res);
    }

    public static void show(Home h, Tile tile) {
        if (tile == null || !WidgetParts.parts.containsKey(tile.id)) return;
        new Editor(h, tile).show();
    }

    private static void setMarginEnd(LinearLayout.LayoutParams params, int px) {
        try {
            java.lang.reflect.Method end = LinearLayout.LayoutParams.class.getMethod("setMarginEnd", int.class);
            end.invoke(params, Integer.valueOf(px));
        } catch (Throwable ignored) {
            params.setMargins(0, 0, px, 0);
        }
    }

    private static final class Editor {
        private final Home h;
        private final Tile tile;
        private final SharedPreferences prefs;
        private final String widget;
        private final List<String> parts;
        private final float density;
        private final Material theme;
        private final int ink;
        private final int accent;
        private final int surface;
        private final int marker;
        private final boolean dark;
        private final Dialog dialog;
        private String selectedPart;
        private TextView titleView = null;
        private TextView weatherSummaryView = null;
        private Button weatherRefreshBtn = null;
        private final Spinner partSpinner;
        private final LinearLayout controls;
        private final ScrollView scroll;
        private final Board board;
        private IntSlider dxSlider = null;
        private IntSlider dySlider = null;
        private Runnable syncOffsets = new Runnable() {
            @Override
            public void run() {}
        };
        private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;

        Editor(Home h, Tile tile) {
            this.h = h;
            this.tile = tile;
            this.prefs = h.p;
            this.widget = tile.id;
            List<String> found = WidgetParts.parts.get(widget);
            this.parts = found != null ? found : Collections.<String>emptyList();
            this.density = h.getResources().getDisplayMetrics().density;
            this.theme = new Material(prefs, density, h);
            this.ink = theme.ink;
            this.accent = theme.accent;
            this.surface = ColorMath.compositeColors(theme.face, theme.base);
            this.marker = ColorMath.calculateContrast(accent, surface) > 2.0 ? accent : ink;
            this.dark = ColorMath.calculateLuminance(ink) > 0.45;
            this.dialog = new Dialog(h, dark
                ? android.R.style.Theme_Holo_Dialog_NoActionBar
                : android.R.style.Theme_Holo_Light_Dialog_NoActionBar);
            this.selectedPart = parts.isEmpty() ? "" : parts.get(0);
            this.partSpinner = new Spinner(h);
            this.controls = column();
            this.scroll = new ScrollView(h);
            this.board = new Board();
            this.prefListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                    syncWeatherCard();
                    Compat.postInvalidateOnAnimation(board);
                    h.board.invalidateNextFrame();
                }
            };
        }

        private int dp(int n) {
            return Math.round(n * density);
        }

        private LinearLayout column() {
            LinearLayout ll = new LinearLayout(h);
            ll.setOrientation(LinearLayout.VERTICAL);
            return ll;
        }

        private LinearLayout row() {
            LinearLayout ll = new LinearLayout(h);
            ll.setGravity(Gravity.CENTER_VERTICAL);
            return ll;
        }

        private LinearLayout.LayoutParams weight() {
            return new LinearLayout.LayoutParams(0, -2, 1f);
        }

        private TextView text(String value) {
            TextView tv = new TextView(h);
            tv.setText(value);
            tv.setTypeface(FontManager.current);
            tv.setTextSize(14f);
            tv.setTextColor(ink);
            tv.setPadding(dp(3), dp(5), dp(3), dp(3));
            return tv;
        }

        private TextView heading(int res) {
            TextView tv = text(h.getString(res));
            tv.setTextSize(17f);
            tv.setTypeface(FontManager.current, Typeface.BOLD);
            tv.setPadding(dp(2), dp(13), dp(2), dp(4));
            return tv;
        }

        private TextView hint(int res) {
            TextView tv = text(h.getString(res));
            tv.setTextSize(12f);
            tv.setTextColor(ColorMath.setAlphaComponent(ink, 185));
            return tv;
        }

        private Button button(int res, final Runnable action) {
            Button b = new Button(h, null, android.R.attr.borderlessButtonStyle);
            b.setText(res);
            b.setTextColor(ink);
            Compat.setAllCaps(b, false);
            b.setTypeface(FontManager.current);
            b.setTextSize(14f);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run();
                }
            });
            return b;
        }

        private Button buttonText(String label, final Runnable action) {
            Button b = new Button(h, null, android.R.attr.borderlessButtonStyle);
            b.setText(label);
            b.setTextColor(ink);
            Compat.setAllCaps(b, false);
            b.setTypeface(FontManager.current);
            b.setTextSize(14f);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run();
                }
            });
            return b;
        }

        private CheckBox check(int label, boolean checked, final BoolChange change) {
            CheckBox cb = new CheckBox(h);
            cb.setText(label);
            cb.setTypeface(FontManager.current);
            cb.setTextColor(ink);
            cb.setTextSize(14f);
            cb.setChecked(checked);
            cb.setPadding(0, dp(2), 0, dp(2));
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    change.run(isChecked);
                }
            });
            return cb;
        }

        private void bindSpinner(final Spinner view, final List<String> values, final int initial, final IntChange change) {
            view.setOnItemSelectedListener(null);
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                h, android.R.layout.simple_spinner_item, values
            ) {
                {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                }

                @Override
                public View getView(int i, View old, ViewGroup parent) {
                    TextView tv = (TextView) super.getView(i, old, parent);
                    tv.setTypeface(FontManager.current);
                    tv.setTextColor(ink);
                    return tv;
                }

                @Override
                public View getDropDownView(int i, View old, ViewGroup parent) {
                    TextView tv = (TextView) super.getDropDownView(i, old, parent);
                    return StyledSpinner.dropDown(tv, i, view, ink, surface, marker, FontManager.current);
                }
            };
            view.setAdapter(adapter);
            StyledSpinner.configure(view, h, ink, surface);
            int last = values.size() - 1;
            if (!values.isEmpty()) view.setSelection(Compat.clamp(initial, 0, last), false);
            final int[] previous = new int[] { Compat.clamp(initial, 0, Math.max(0, last)) };
            view.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> v, View child, int i, long id) {
                    if (i >= 0 && i < values.size()
                        && i == (v != null ? v.getSelectedItemPosition() : -1)
                        && previous[0] != i) {
                        previous[0] = i;
                        change.run(i);
                    }
                }

                @Override
                public void onNothingSelected(AdapterView<?> v) {}
            });
        }

        private void selectPart(String part) {
            if (!parts.contains(part)) return;
            selectedPart = part;
            board.invalidate();
            renderControls();
        }

        private String title() {
            return h.getString(R.string.wle_title, h.getString(h.title(widget)))
                + "  " + tile.w + "\u00d7" + tile.h;
        }

        void show() {
            Configuration cfg = h.getResources().getConfiguration();
            boolean wide = Compat.screenWidthDp(cfg) >= 610 && Compat.screenWidthDp(cfg) > Compat.screenHeightDp(cfg);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout body = column();
            GradientDrawable bodyBg = new GradientDrawable();
            bodyBg.setColor(dark ? 0xff202329 : 0xfff8f9fb);
            bodyBg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
            Compat.setBackground(body, bodyBg);
            body.setPadding(dp(18), dp(10), dp(18), dp(14));
            LinearLayout titleRow = row();
            titleView = text(title());
            titleView.setTextSize(19f);
            titleView.setTypeface(FontManager.current, Typeface.BOLD);
            titleRow.addView(titleView, weight());
            titleRow.addView(button(R.string.z_done, new Runnable() {
                @Override
                public void run() {
                    dialog.dismiss();
                }
            }));
            body.addView(titleRow);

            LinearLayout left = column();
            left.addView(board, new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView hintView = hint(R.string.wle_hint);
            hintView.setGravity(Gravity.CENTER);
            left.addView(hintView);

            LinearLayout right = column();
            if (wide) right.setPadding(dp(20), 0, 0, 0);
            if ("weather".equals(widget)) {
                right.addView(buildWeatherSourceCard());
                TextView layoutHdr = heading(R.string.wx_layout_appearance);
                layoutHdr.setPadding(dp(2), dp(6), dp(2), dp(2));
                right.addView(layoutHdr);
            }
            LinearLayout spinnerRow = row();
            partSpinner.setContentDescription(h.getString(R.string.widget_parts_title));
            spinnerRow.addView(partSpinner, weight());
            right.addView(spinnerRow);
            scroll.addView(controls);
            right.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

            LinearLayout content = wide ? row() : column();
            if (wide) {
                content.addView(left, new LinearLayout.LayoutParams(0, -1, 1f));
                content.addView(right, new LinearLayout.LayoutParams(0, -1, 1f));
            } else {
                content.addView(left, new LinearLayout.LayoutParams(-1, 0, tile.w > tile.h ? 0.34f : 0.44f));
                content.addView(right, new LinearLayout.LayoutParams(-1, 0, tile.w > tile.h ? 0.66f : 0.56f));
            }
            body.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
            dialog.setContentView(body);

            dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface d) {
                    prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
                    WidgetParts.recorder = null;
                    board.dragging = false;
                }
            });
            h.showDialogKeepingBars(dialog);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(0));
                Compat.setDimAmount(window, 0.34f);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                window.setLayout(
                    Math.min(dp(1100), dp(Compat.screenWidthDp(cfg) - 14)),
                    Math.min(dp(900), dp(Compat.screenHeightDp(cfg) - 42))
                );
            }
            CompatDialogChrome.applyWindowFix(dialog);
            prefs.registerOnSharedPreferenceChangeListener(prefListener);
            renderControls();
        }

        private void renderControls() {
            controls.removeAllViews();
            dxSlider = null;
            dySlider = null;
            syncOffsets = new Runnable() {
                @Override
                public void run() {}
            };
            if (!parts.contains(selectedPart)) selectedPart = parts.isEmpty() ? "" : parts.get(0);
            String[] labels = new String[parts.size()];
            for (int i = 0; i < parts.size(); i++) {
                labels[i] = (i + 1) + "   " + widgetPartLabel(h, widget, parts.get(i));
            }
            bindSpinner(partSpinner, Arrays.asList(labels), parts.indexOf(selectedPart), new IntChange() {
                @Override
                public void run(int index) {
                    selectPart(parts.get(index));
                }
            });
            final String part = selectedPart;
            controls.addView(check(
                R.string.widget_parts_show,
                WidgetParts.isVisible(prefs, widget, part),
                new BoolChange() {
                    @Override
                    public void run(boolean value) {
                        Compat.applyPrefs(prefs.edit().putBoolean(
                            WidgetParts.key(widget, part, WidgetParts.VISIBLE), value));
                        board.invalidate();
                        h.board.invalidate();
                    }
                }
            ));
            controls.addView(check(
                R.string.wle_snap,
                prefs.getBoolean("widgets.part.snap", true),
                new BoolChange() {
                    @Override
                    public void run(boolean value) {
                        Compat.applyPrefs(prefs.edit().putBoolean("widgets.part.snap", value));
                        board.invalidate();
                    }
                }
            ));
            if (board.hasDrawn && !board.isRecorded(part)) {
                controls.addView(hint(R.string.wle_not_drawn));
            }

            controls.addView(heading(R.string.wle_align_tile));
            LinearLayout alignRow1 = row();
            alignRow1.addView(alignButton(R.string.wle_left, quickAlign(0, 0)), alignParams());
            alignRow1.addView(alignButton(R.string.wle_center, quickAlign(0, 1)), alignParams());
            alignRow1.addView(alignButton(R.string.wle_right, quickAlign(0, 2)), alignParams());
            controls.addView(alignRow1);
            LinearLayout alignRow2 = row();
            alignRow2.addView(alignButton(R.string.wle_top, quickAlign(1, 0)), alignParams());
            alignRow2.addView(alignButton(R.string.wle_middle, quickAlign(1, 1)), alignParams());
            alignRow2.addView(alignButton(R.string.wle_bottom, quickAlign(1, 2)), alignParams());
            controls.addView(alignRow2);

            final Runnable partChanged = new Runnable() {
                @Override
                public void run() {
                    board.invalidate();
                    h.board.invalidate();
                }
            };
            addSlider(R.string.widget_parts_scale, WidgetParts.key(widget, part, WidgetParts.SCALE),
                100, 50, 200, "%", partChanged);
            addSlider(R.string.widget_parts_line, WidgetParts.key(widget, part, WidgetParts.LINE),
                100, 50, 200, "%", partChanged);
            dxSlider = addSlider(R.string.widget_parts_dx, WidgetParts.key(widget, part, WidgetParts.DX),
                0, -100, 100, "%", partChanged);
            dySlider = addSlider(R.string.widget_parts_dy, WidgetParts.key(widget, part, WidgetParts.DY),
                0, -100, 100, "%", partChanged);
            syncOffsets = new Runnable() {
                @Override
                public void run() {
                    if (dxSlider != null) dxSlider.sync(WidgetParts.dx(prefs, widget, part));
                    if (dySlider != null) dySlider.sync(WidgetParts.dy(prefs, widget, part));
                }
            };
            controls.addView(hint(R.string.widget_parts_line_hint));

            final String[] alignLabels = new String[] {
                h.getString(R.string.widget_parts_align_follow),
                h.getString(R.string.widget_parts_align_left),
                h.getString(R.string.widget_parts_align_center),
                h.getString(R.string.widget_parts_align_right)
            };
            LinearLayout alignBox = column();
            alignBox.addView(text(h.getString(R.string.widget_parts_align)));
            final Spinner alignSpinner = new Spinner(h);
            alignSpinner.setContentDescription(h.getString(R.string.widget_parts_align));
            bindSpinner(alignSpinner, Arrays.asList(alignLabels),
                WidgetParts.align(prefs, widget, part), new IntChange() {
                    @Override
                    public void run(int option) {
                        Compat.applyPrefs(prefs.edit().putInt(
                            WidgetParts.key(widget, part, WidgetParts.ALIGN), option));
                        board.invalidate();
                        h.board.invalidate();
                    }
                });
            alignBox.addView(alignSpinner, new LinearLayout.LayoutParams(-1, dp(44)));
            controls.addView(alignBox);

            List<String> fontParts = WidgetFonts.parts.get(widget);
            if (fontParts != null && fontParts.contains(part)) {
                int[] fontRes = new int[] {
                    R.string.widget_fonts_follow, R.string.widget_fonts_builtin,
                    R.string.widget_fonts_sans, R.string.widget_fonts_serif,
                    R.string.widget_fonts_mono, R.string.widget_fonts_imported
                };
                ArrayList<String> fontLabels = new ArrayList<String>(fontRes.length);
                for (int i = 0; i < fontRes.length; i++) {
                    fontLabels.add(h.getString(fontRes[i]));
                }
                controls.addView(text(h.getString(R.string.wle_font)));
                final Spinner fontSpinner = new Spinner(h);
                fontSpinner.setContentDescription(h.getString(R.string.wle_font));
                bindSpinner(fontSpinner, fontLabels, WidgetFonts.option(prefs, widget, part),
                    new IntChange() {
                        @Override
                        public void run(int option) {
                            Compat.applyPrefs(prefs.edit().putInt(WidgetFonts.key(widget, part), option));
                            board.invalidate();
                            h.board.invalidate();
                        }
                    });
                controls.addView(fontSpinner, new LinearLayout.LayoutParams(-1, dp(44)));
                controls.addView(buttonText(h.getString(R.string.widget_fonts_title), new Runnable() {
                    @Override
                    public void run() {
                        WidgetFontsPanel.showWidgetFonts(h);
                    }
                }));
            }

            controls.addView(buttonText(h.getString(R.string.wle_content), new Runnable() {
                @Override
                public void run() {
                    openContent();
                }
            }));
            if ("calendar".equals(widget)) {
                final ArrayList<String> langTags = new ArrayList<String>();
                langTags.add("");
                langTags.addAll(Languages.tags);
                final ArrayList<String> langLabels = new ArrayList<String>();
                langLabels.add(h.getString(R.string.calendar_language_follow));
                for (int i = 0; i < Languages.appChoices.size(); i++) {
                    langLabels.add(Languages.appChoices.get(i).label);
                }
                controls.addView(text(h.getString(R.string.calendar_language)));
                final Spinner langSpinner = new Spinner(h);
                langSpinner.setContentDescription(h.getString(R.string.calendar_language));
                String current = prefs.getString(Languages.CALENDAR_KEY, "");
                if (current == null) current = "";
                int initial = langTags.indexOf(current);
                if (initial < 0) initial = 0;
                bindSpinner(langSpinner, langLabels, initial, new IntChange() {
                    @Override
                    public void run(int option) {
                        Compat.applyPrefs(prefs.edit().putString(
                            Languages.CALENDAR_KEY, langTags.get(option)));
                        board.invalidate();
                        h.board.invalidate();
                    }
                });
                controls.addView(langSpinner, new LinearLayout.LayoutParams(-1, dp(44)));
            }
            controls.addView(buttonText(h.getString(R.string.widget_studio_padding), new Runnable() {
                @Override
                public void run() {
                    WidgetPadding.showWidgetPadding(h);
                }
            }));
            controls.addView(buttonText(
                h.getString(R.string.widget_studio_open_app) + "  \u00b7  " + WidgetTargets.describe(h, widget),
                new Runnable() {
                    @Override
                    public void run() {
                        WidgetStudio.chooseTarget(h, widget, new Runnable() {
                            @Override
                            public void run() {
                                board.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        renderControls();
                                    }
                                });
                            }
                        });
                    }
                }
            ));

            controls.addView(heading(R.string.widget_studio_size));
            LinearLayout sizeRow = row();
            List<Tile.Size> sizes = tile.sizes();
            for (int s = 0; s < sizes.size(); s++) {
                final Tile.Size size = sizes.get(s);
                final int w = size.w;
                final int hh = size.h;
                final boolean selected = w == tile.w && hh == tile.h;
                TextView chip = new TextView(h);
                chip.setText((selected ? "\u2713  " : "") + w + " \u00d7 " + hh);
                chip.setTypeface(FontManager.current);
                chip.setTextSize(14f);
                chip.setGravity(Gravity.CENTER);
                chip.setTextColor(selected ? marker : ink);
                chip.setPadding(dp(10), dp(8), dp(10), dp(8));
                GradientDrawable chipBg = new GradientDrawable();
                chipBg.setCornerRadius((float) dp(10));
                chipBg.setColor(ColorMath.setAlphaComponent(selected ? marker : ink, selected ? 34 : 14));
                Compat.setBackground(chip, chipBg);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (h.isLocked()) {
                            h.toast(R.string.z_locked);
                            return;
                        }
                        Span span = null;
                        List<Span> spans = h.model.layout.spans;
                        for (int i = 0; i < spans.size(); i++) {
                            Span candidate = spans.get(i);
                            if (candidate.tile != null && widget.equals(candidate.tile.id)) {
                                span = candidate;
                                break;
                            }
                        }
                        int sx = span != null ? span.x : 0;
                        int sy = span != null ? span.y : 0;
                        tile.w = w;
                        tile.h = hh;
                        board.resizePreview();
                        h.model.place(tile, sx, sy);
                        h.board.rebuild();
                        h.board.goTo(widget);
                        if (titleView != null) titleView.setText(title());
                        board.invalidate();
                        renderControls();
                    }
                });
                LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(0, -2, 1f);
                setMarginEnd(chipParams, dp(6));
                sizeRow.addView(chip, chipParams);
            }
            controls.addView(sizeRow);

            controls.addView(heading(R.string.wle_whole));
            controls.addView(hint(R.string.wle_whole_hint));
            final Runnable tuneChanged = new Runnable() {
                @Override
                public void run() {
                    h.applyWidgetTune();
                    board.invalidate();
                }
            };
            addSlider(R.string.widget_studio_scale, WidgetTune.scaleKey(widget),
                WidgetTune.SCALE_DEFAULT, WidgetTune.SCALE_MIN, WidgetTune.SCALE_MAX, "%", tuneChanged);
            addSlider(R.string.widget_studio_dx, WidgetTune.dxKey(widget),
                WidgetTune.OFFSET_DEFAULT, WidgetTune.OFFSET_MIN, WidgetTune.OFFSET_MAX, " dp", tuneChanged);
            addSlider(R.string.widget_studio_dy, WidgetTune.dyKey(widget),
                WidgetTune.OFFSET_DEFAULT, WidgetTune.OFFSET_MIN, WidgetTune.OFFSET_MAX, " dp", tuneChanged);
            LinearLayout resetRow = row();
            resetRow.addView(button(R.string.widget_parts_reset, new Runnable() {
                @Override
                public void run() {
                    resetPart();
                }
            }), weight());
            resetRow.addView(button(R.string.wle_reset_layout, new Runnable() {
                @Override
                public void run() {
                    resetLayout();
                }
            }), weight());
            controls.addView(resetRow);
            View spacer = new View(h);
            spacer.setMinimumHeight(dp(8));
            controls.addView(spacer);
        }

        private Runnable quickAlign(final int axis, final int edge) {
            return new Runnable() {
                @Override
                public void run() {
                    board.quickAlign(axis, edge);
                }
            };
        }

        private Button alignButton(int label, final Runnable action) {
            Button b = new Button(h, null, android.R.attr.borderlessButtonStyle);
            b.setText(label);
            b.setTextColor(ink);
            Compat.setAllCaps(b, false);
            b.setTypeface(FontManager.current);
            b.setTextSize(13f);
            b.setMinHeight(dp(38));
            b.setMinimumHeight(dp(38));
            b.setPadding(dp(2), dp(6), dp(2), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius((float) dp(9));
            bg.setColor(ColorMath.setAlphaComponent(ink, 16));
            Compat.setBackground(b, bg);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run();
                }
            });
            return b;
        }

        private LinearLayout.LayoutParams alignParams() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            return lp;
        }

        private IntSlider addSlider(int label, String key, int def, int low, int high, String unit, Runnable onChange) {
            IntSlider s = new IntSlider(h.getString(label), key, def, low, high, unit, onChange);
            controls.addView(s.caption);
            controls.addView(s.bar, new LinearLayout.LayoutParams(-1, dp(40)));
            return s;
        }

        private class IntSlider {
            final TextView caption = text("");
            final SeekBar bar = new SeekBar(h);
            private final String label;
            private final String key;
            private final int def;
            private final int low;
            private final int high;
            private final String unit;
            private final Runnable onChange;

            IntSlider(String label, String key, int def, int low, int high, String unit, final Runnable onChange) {
                this.label = label;
                this.key = key;
                this.def = def;
                this.low = low;
                this.high = high;
                this.unit = unit;
                this.onChange = onChange;
                caption.setTextSize(14f);
                bar.setMax(high - low);
                Compat.tintSeekBar(bar, marker);
                bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        int v = progress + low;
                        caption.setText(description(v));
                        if (fromUser) {
                            set(v);
                            onChange.run();
                        }
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {}

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {}
                });
                NumberEdit.attach(
                    caption, h, label, unit, low, high,
                    new NumberEdit.IntSupplier() {
                        @Override
                        public int get() {
                            return current();
                        }
                    },
                    ink, marker,
                    new NumberEdit.IntConsumer() {
                        @Override
                        public void accept(int v) {
                            set(v);
                            onChange.run();
                        }
                    }
                );
                sync();
            }

            private int current() {
                return Compat.clamp(prefs.getInt(key, def), low, high);
            }

            private String description(int v) {
                return label + "   " + v + unit;
            }

            private void set(int v) {
                int c = Compat.clamp(v, low, high);
                Compat.applyPrefs(prefs.edit().putInt(key, c));
                if (bar.getProgress() != c - low) bar.setProgress(c - low);
                caption.setText(description(c));
            }

            void sync() {
                sync(current());
            }

            void sync(int v) {
                int c = Compat.clamp(v, low, high);
                if (bar.getProgress() != c - low) bar.setProgress(c - low);
                caption.setText(description(c));
            }
        }

        private void resetPart() {
            final String[] fields = new String[] {
                WidgetParts.VISIBLE, WidgetParts.DX, WidgetParts.DY,
                WidgetParts.SCALE, WidgetParts.ALIGN, WidgetParts.LINE
            };
            SharedPreferences.Editor e = prefs.edit();
            for (int i = 0; i < fields.length; i++) {
                e.remove(WidgetParts.key(widget, selectedPart, fields[i]));
            }
            Compat.applyPrefs(e);
            board.invalidate();
            h.board.invalidate();
            renderControls();
            h.toast(R.string.widget_parts_reset_done);
        }

        private void resetLayout() {
            final String[] fields = new String[] {
                WidgetParts.VISIBLE, WidgetParts.DX, WidgetParts.DY,
                WidgetParts.SCALE, WidgetParts.ALIGN, WidgetParts.LINE
            };
            SharedPreferences.Editor e = prefs.edit();
            for (int p = 0; p < parts.size(); p++) {
                for (int f = 0; f < fields.length; f++) {
                    e.remove(WidgetParts.key(widget, parts.get(p), fields[f]));
                }
            }
            e.remove(WidgetTune.scaleKey(widget))
                .remove(WidgetTune.dxKey(widget))
                .remove(WidgetTune.dyKey(widget));
            Compat.applyPrefs(e);
            h.applyWidgetTune();
            board.invalidate();
            h.board.invalidate();
            renderControls();
            h.toast(R.string.wle_reset_done);
        }

        private void syncWeatherCard() {
            if (weatherSummaryView != null) {
                weatherSummaryView.setText(h.weather.statusSummary());
            }
            if (weatherRefreshBtn != null) {
                weatherRefreshBtn.setVisibility(h.weather.isConfigured() ? View.VISIBLE : View.GONE);
            }
        }

        private View buildWeatherSourceCard() {
            LinearLayout card = column();
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius((float) dp(12));
            bg.setColor(ColorMath.setAlphaComponent(marker, 20));
            bg.setStroke(Math.max(1, dp(1)), ColorMath.setAlphaComponent(marker, 64));
            Compat.setBackground(card, bg);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
            cardLp.setMargins(0, dp(4), 0, dp(6));
            card.setLayoutParams(cardLp);

            TextView hdr = text(h.getString(R.string.wx_location_source_title));
            hdr.setTextSize(15f);
            hdr.setTypeface(FontManager.current, Typeface.BOLD);
            hdr.setTextColor(marker);
            hdr.setPadding(0, 0, 0, dp(2));
            card.addView(hdr);

            weatherSummaryView = text(h.weather.statusSummary());
            weatherSummaryView.setTextSize(13f);
            weatherSummaryView.setTextColor(ColorMath.setAlphaComponent(ink, 215));
            weatherSummaryView.setPadding(0, 0, 0, dp(8));
            card.addView(weatherSummaryView);

            LinearLayout actions = row();
            final Runnable afterWeather = new Runnable() {
                @Override
                public void run() {
                    syncWeatherCard();
                    board.invalidate();
                    h.board.invalidate();
                }
            };
            Button cfgBtn = makeCardButton(R.string.wx_configure_now, true, new Runnable() {
                @Override
                public void run() {
                    h.weather.settings(afterWeather);
                }
            });
            LinearLayout.LayoutParams cfgLp = new LinearLayout.LayoutParams(0, -2, 1f);
            setMarginEnd(cfgLp, dp(6));
            actions.addView(cfgBtn, cfgLp);

            weatherRefreshBtn = makeCardButton(R.string.wx_refresh_now, false, new Runnable() {
                @Override
                public void run() {
                    h.weather.refreshNow();
                    syncWeatherCard();
                    board.invalidate();
                    h.board.invalidate();
                }
            });
            actions.addView(weatherRefreshBtn, new LinearLayout.LayoutParams(-2, -2));
            card.addView(actions);
            syncWeatherCard();
            return card;
        }

        private Button makeCardButton(int res, boolean primary, final Runnable action) {
            Button b = new Button(h);
            b.setText(res);
            b.setTextColor(primary ? marker : ink);
            Compat.setAllCaps(b, false);
            b.setTypeface(FontManager.current, primary ? Typeface.BOLD : Typeface.NORMAL);
            b.setTextSize(13f);
            b.setMinHeight(dp(36));
            b.setMinimumHeight(dp(36));
            b.setPadding(dp(10), dp(6), dp(10), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius((float) dp(9));
            bg.setColor(ColorMath.setAlphaComponent(primary ? marker : ink, primary ? 36 : 18));
            Compat.setBackground(b, bg);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    action.run();
                }
            });
            return b;
        }

        private void openContent() {
            if ("weather".equals(widget)) {
                h.weather.settings(new Runnable() {
                    @Override
                    public void run() {
                        syncWeatherCard();
                        board.invalidate();
                        h.board.invalidate();
                    }
                });
            } else if ("calendar".equals(widget)) {
                h.widgets.calendarSettings();
            } else if ("alarm".equals(widget)) {
                h.widgets.alarmSettings();
            } else if ("music".equals(widget) || "controls".equals(widget)) {
                h.controls.settings();
            }
        }

        private static final class Anchor {
            final String part;
            final String label;
            float x = 0f;
            float y = 0f;
            float pxW = 1f;
            float pxH = 1f;
            boolean visible = true;
            boolean recorded = false;

            Anchor(String part, String label) {
                this.part = part;
                this.label = label;
            }
        }

        private class Board extends View {
            private final RectF tileRect = new RectF();
            private Span span = new Span(tile, tile.w, tile.h, 0, 0);
            private final Anchor[] handles;
            private final Map<String, Anchor> anchors;
            private final Runnable refreshControls = new Runnable() {
                @Override
                public void run() {
                    if (Compat.isAttached(Board.this)) renderControls();
                }
            };
            private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint handleFill = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint handleStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            private final Paint labelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF labelRect = new RectF();
            private final Matrix projection = new Matrix();
            private final float[] points = new float[8];
            private float cellW = 1f;
            private float cellH = 1f;
            private float grabX = 0f;
            private float grabY = 0f;
            private float guideX = Float.NaN;
            private float guideY = Float.NaN;
            private final SnapAligner aligner = new SnapAligner();
            private final RectF alignRect = new RectF();
            private final float[] alignOut = new float[2];
            boolean dragging = false;
            private boolean moved = false;
            private boolean pickedFirst = false;
            boolean hasDrawn = false;

            private final WidgetParts.Recorder recorder = new WidgetParts.Recorder() {
                @Override
                public void onAnchor(Canvas c, String widgetId, String part, float anchorX, float anchorY,
                                     float w, float hh, boolean visible) {
                    Anchor a = anchors.get(part);
                    if (a == null) return;
                    if (a.recorded) return;
                    points[0] = anchorX;
                    points[1] = anchorY;
                    points[2] = 0f;
                    points[3] = 0f;
                    points[4] = w;
                    points[5] = 0f;
                    points[6] = 0f;
                    points[7] = hh;
                    c.getMatrix(projection);
                    projection.mapPoints(points);
                    a.x = points[0];
                    a.y = points[1];
                    a.pxW = Math.max(1f, Math.abs(points[4] - points[2]));
                    a.pxH = Math.max(1f, Math.abs(points[7] - points[3]));
                    a.visible = visible;
                    a.recorded = true;
                }
            };

            Board() {
                super(h);
                handles = new Anchor[parts.size()];
                for (int i = 0; i < parts.size(); i++) {
                    handles[i] = new Anchor(parts.get(i), widgetPartLabel(h, widget, parts.get(i)));
                }
                anchors = new LinkedHashMap<String, Anchor>();
                for (int i = 0; i < handles.length; i++) {
                    anchors.put(handles[i].part, handles[i]);
                }
                gridPaint.setStyle(Paint.Style.STROKE);
                handleStroke.setStyle(Paint.Style.STROKE);
                labelPaint.setTypeface(FontManager.current);
                labelPaint.setTextSize(12f * getResources().getDisplayMetrics().scaledDensity);
                setClickable(true);
                setFocusable(true);
            }

            void resizePreview() {
                span = new Span(tile, tile.w, tile.h, 0, 0);
                invalidate();
            }

            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                invalidate();
            }

            private void layoutTile() {
                int p = dp(8);
                float aw = Math.max(1f, getWidth() - p * 2f);
                float ah = Math.max(1f, getHeight() - p * 2f);
                float aspect = tile.w / (float) Math.max(1, tile.h);
                float tw = aw;
                float th = tw / aspect;
                if (th > ah) {
                    th = ah;
                    tw = th * aspect;
                }
                tileRect.set(
                    (getWidth() - tw) / 2f, (getHeight() - th) / 2f,
                    (getWidth() + tw) / 2f, (getHeight() + th) / 2f
                );
                cellW = tileRect.width() / 16f;
                cellH = tileRect.height() / 16f;
            }

            private float displayX(Anchor a) {
                return a.x + WidgetParts.dx(prefs, widget, a.part) / 100f * a.pxW;
            }

            private float displayY(Anchor a) {
                return a.y + WidgetParts.dy(prefs, widget, a.part) / 100f * a.pxH;
            }

            private void ensureAnchors() {
                for (int i = 0; i < handles.length; i++) {
                    Anchor a = handles[i];
                    if (a.recorded) continue;
                    a.x = tileRect.left + tileRect.width() * (0.28f + .14f * (i % 3));
                    a.y = tileRect.top + tileRect.height() * (0.28f + .16f * ((i / 3) % 4));
                    a.pxW = Math.max(1f, tileRect.width());
                    a.pxH = Math.max(1f, tileRect.height());
                    a.visible = WidgetParts.isVisible(prefs, widget, a.part);
                }
            }

            private boolean finite(float v) {
                return !Float.isNaN(v) && !Float.isInfinite(v);
            }

            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                if (getWidth() <= 0 || getHeight() <= 0) return;
                layoutTile();
                for (int i = 0; i < handles.length; i++) handles[i].recorded = false;
                WidgetParts.Recorder old = WidgetParts.recorder;
                WidgetParts.recorder = recorder;
                try {
                    h.paintTile(c, span, tileRect, false);
                } finally {
                    WidgetParts.recorder = old;
                }
                ensureAnchors();
                if (!pickedFirst) {
                    pickedFirst = true;
                    Anchor selectedAnchor = anchors.get(selectedPart);
                    if (selectedAnchor == null || !selectedAnchor.recorded) {
                        for (int i = 0; i < handles.length; i++) {
                            if (handles[i].recorded) {
                                selectedPart = handles[i].part;
                                break;
                            }
                        }
                    }
                    hasDrawn = true;
                    post(refreshControls);
                }

                c.save();
                c.clipRect(tileRect);
                gridPaint.setStrokeWidth(density * .6f);
                gridPaint.setColor(ColorMath.setAlphaComponent(ink, 46));
                for (int i = 1; i < 16; i++) {
                    float x = tileRect.left + cellW * i;
                    float y = tileRect.top + cellH * i;
                    c.drawLine(x, tileRect.top, x, tileRect.bottom, gridPaint);
                    c.drawLine(tileRect.left, y, tileRect.right, y, gridPaint);
                }
                gridPaint.setColor(ColorMath.setAlphaComponent(marker, 120));
                gridPaint.setStrokeWidth(density * .9f);
                c.drawLine(tileRect.centerX(), tileRect.top, tileRect.centerX(), tileRect.bottom, gridPaint);
                c.drawLine(tileRect.left, tileRect.centerY(), tileRect.right, tileRect.centerY(), gridPaint);
                gridPaint.setColor(ColorMath.setAlphaComponent(marker, 160));
                gridPaint.setStrokeWidth(density);
                c.drawRect(tileRect, gridPaint);

                if (dragging && prefs.getBoolean("widgets.part.snap", true)) {
                    gridPaint.setColor(marker);
                    gridPaint.setStrokeWidth(density * 1.4f);
                    if (finite(guideX)) {
                        c.drawLine(guideX, tileRect.top, guideX, tileRect.bottom, gridPaint);
                    }
                    if (finite(guideY)) {
                        c.drawLine(tileRect.left, guideY, tileRect.right, guideY, gridPaint);
                    }
                }

                for (int i = 0; i < handles.length; i++) {
                    Anchor a = handles[i];
                    if (!a.recorded && !a.part.equals(selectedPart)) continue;
                    float x = displayX(a);
                    float y = displayY(a);
                    boolean sel = a.part.equals(selectedPart);
                    float r = sel ? (float) dp(8) : (float) dp(5);
                    handleFill.setColor(a.visible
                        ? (sel ? marker : surface)
                        : ColorMath.setAlphaComponent(surface, 180));
                    c.drawCircle(x, y, r, handleFill);
                    handleStroke.setColor(a.visible ? marker : ColorMath.setAlphaComponent(marker, 120));
                    handleStroke.setStrokeWidth((sel ? 2.4f : 1.5f) * density);
                    if (!a.visible) handleStroke.setStyle(Paint.Style.STROKE);
                    c.drawCircle(x, y, r, handleStroke);
                    if (sel) {
                        handleStroke.setColor(marker);
                        handleStroke.setStrokeWidth(density * 1.2f);
                        c.drawCircle(x, y, r + dp(5), handleStroke);
                    }
                }

                Anchor a = anchors.get(selectedPart);
                if (a != null) {
                    float x = displayX(a);
                    float y = displayY(a);
                    String label = a.label;
                    labelPaint.setColor(ink);
                    float tw = labelPaint.measureText(label);
                    float minLx = tileRect.left + dp(2);
                    float maxLx = Math.max(minLx, tileRect.right - tw - dp(12));
                    float lx = Math.min(maxLx, Math.max(minLx, x + dp(12)));
                    float ly = y - dp(10);
                    if (ly < tileRect.top + dp(22)) ly = y + dp(28);
                    labelBg.setColor(ColorMath.setAlphaComponent(surface, 228));
                    Compat.drawRoundRect(
                        c, labelRect,
                        lx - dp(5), ly - dp(15), lx + tw + dp(5), ly + dp(5),
                        (float) dp(6), (float) dp(6), labelBg
                    );
                    c.drawText(label, lx, ly, labelPaint);
                }
                c.restore();
            }

            private String hitTest(float x, float y) {
                String best = null;
                float bestD = (float) dp(32);
                for (int i = 0; i < handles.length; i++) {
                    Anchor a = handles[i];
                    if (!a.recorded && !a.part.equals(selectedPart)) continue;
                    float d = (float) Math.hypot(displayX(a) - x, displayY(a) - y);
                    if (d < bestD) {
                        bestD = d;
                        best = a.part;
                    }
                }
                return best;
            }

            boolean isRecorded(String part) {
                Anchor a = anchors.get(part);
                return a != null && a.recorded;
            }

            /**
             * Element-to-element snapping through the shared SnapAligner. Every widget
             * part anchor snaps to every other part anchor, to the tile edges and centre,
             * and to the canvas edges and centre. Falls back to the old 1/16-cell grid
             * snap on any axis without a target in range.
             */
            private float[] alignPoints(Anchor a, float rawX, float rawY) {
                guideX = Float.NaN;
                guideY = Float.NaN;
                alignRect.set(rawX, rawY, rawX, rawY);
                aligner.resetEmpty();
                aligner.addTarget(tileRect);
                for (int i = 0; i < handles.length; i++) {
                    Anchor o = handles[i];
                    if (!o.part.equals(a.part) && o.recorded) aligner.addPoint(displayX(o), displayY(o));
                }
                aligner.snap(alignRect, Math.max((float) dp(8), Math.min(cellW, cellH) * .42f));
                float nx = rawX;
                float ny = rawY;
                if (aligner.snappedX) {
                    nx += aligner.deltaX;
                    guideX = aligner.guideX;
                } else {
                    float clamped = Math.min(tileRect.width(), Math.max(0f, rawX - tileRect.left));
                    nx = tileRect.left + Math.round(clamped / cellW) * cellW;
                }
                if (aligner.snappedY) {
                    ny += aligner.deltaY;
                    guideY = aligner.guideY;
                } else {
                    float clamped = Math.min(tileRect.height(), Math.max(0f, rawY - tileRect.top));
                    ny = tileRect.top + Math.round(clamped / cellH) * cellH;
                }
                alignOut[0] = nx;
                alignOut[1] = ny;
                return alignOut;
            }

            void quickAlign(int axis, int edge) {
                Anchor a = anchors.get(selectedPart);
                if (a == null) return;
                float x;
                if (edge == 0) x = tileRect.left + cellW;
                else if (edge == 1) x = tileRect.centerX();
                else x = tileRect.right - cellW;
                float y;
                if (edge == 0) y = tileRect.top + cellH;
                else if (edge == 1) y = tileRect.centerY();
                else y = tileRect.bottom - cellH;
                SharedPreferences.Editor e = prefs.edit();
                if (axis == 0) {
                    int value = Math.round((x - a.x) / a.pxW * 100f);
                    e.putInt(WidgetParts.key(widget, a.part, WidgetParts.DX), Compat.clamp(value, -100, 100));
                } else {
                    int value = Math.round((y - a.y) / a.pxH * 100f);
                    e.putInt(WidgetParts.key(widget, a.part, WidgetParts.DY), Compat.clamp(value, -100, 100));
                }
                Compat.applyPrefs(e);
                syncOffsets.run();
                invalidate();
                h.board.invalidate();
            }

            @Override
            public boolean onTouchEvent(MotionEvent event) {
                if (tileRect.isEmpty() || parts.isEmpty()) return false;
                switch (Compat.getActionMasked(event)) {
                    case MotionEvent.ACTION_DOWN: {
                        guideX = Float.NaN;
                        guideY = Float.NaN;
                        String hit = hitTest(event.getX(), event.getY());
                        if (hit != null && !hit.equals(selectedPart)) selectPart(hit);
                        Anchor a = anchors.get(selectedPart);
                        if (a == null) return true;
                        dragging = true;
                        moved = false;
                        grabX = event.getX() - displayX(a);
                        grabY = event.getY() - displayY(a);
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_MOVE: {
                        if (!dragging) return false;
                        Anchor a = anchors.get(selectedPart);
                        if (a == null) return true;
                        float rawX = event.getX() - grabX;
                        float rawY = event.getY() - grabY;
                        if (Math.abs(rawX - displayX(a)) > dp(3) || Math.abs(rawY - displayY(a)) > dp(3)) {
                            moved = true;
                        }
                        float[] snapped = alignPoints(a, rawX, rawY);
                        float tx = snapped[0];
                        float ty = snapped[1];
                        SharedPreferences.Editor e = prefs.edit();
                        int dxv = Math.round((tx - a.x) / a.pxW * 100f);
                        int dyv = Math.round((ty - a.y) / a.pxH * 100f);
                        e.putInt(WidgetParts.key(widget, a.part, WidgetParts.DX), Compat.clamp(dxv, -100, 100));
                        e.putInt(WidgetParts.key(widget, a.part, WidgetParts.DY), Compat.clamp(dyv, -100, 100));
                        Compat.applyPrefs(e);
                        syncOffsets.run();
                        invalidate();
                        h.board.invalidate();
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        if (!dragging) return false;
                        dragging = false;
                        guideX = Float.NaN;
                        guideY = Float.NaN;
                        aligner.end();
                        invalidate();
                        if (Compat.getActionMasked(event) == MotionEvent.ACTION_UP) performClick();
                        return true;
                    }
                    default:
                        break;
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
}
