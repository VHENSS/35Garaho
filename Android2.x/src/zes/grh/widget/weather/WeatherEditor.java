package zes.grh.widget.weather;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.os.Process;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetSize;
import zes.grh.widget.weather.WeatherClient.HttpStatus;
import zes.grh.widget.weather.WeatherClient.Region;
import zes.grh.widget.weather.WeatherModels.Day;
import zes.grh.widget.weather.WeatherModels.Place;
import zes.grh.widget.weather.WeatherModels.Query;
import zes.grh.widget.weather.WeatherModels.Report;
import zes.grh.widget.weather.WeatherModels.Source;

/** A draft belongs to this dialog. Cancel never changes the active provider or its credentials. */
public final class WeatherEditor {
    private static final Pattern HOST_PATTERN = Pattern.compile("[A-Za-z0-9.-]+");

    private interface ChoiceCallback {
        void onSelect(int index);
    }

    private interface FetchWork<T> {
        T execute() throws Exception;
    }

    private interface FetchResult<T> {
        void accept(T data);
    }

    private static final class TaskOutcome<T> {
        final T value;
        final Exception error;

        TaskOutcome(T value, Exception error) {
            this.value = value;
            this.error = error;
        }
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final WeatherClient client;
    private final Query initial;
    private int interval;
    private final String last;
    private final Weather.EditorListener listener;

    private final String[] sources;
    private final String[] conditions;
    private final String[] frequencies;
    private final float density;
    private final Material material;
    private final int ink;
    private final int background;
    private final int accent;
    private final int dim;
    private final WeatherPreviewView layoutPreview;
    private final EnumMap<WidgetSize, WidgetLayoutMode> layoutPresets;
    private WidgetSize activeSize;
    private final ArrayList<TextView> sizeButtons = new ArrayList<TextView>();
    private final ArrayList<TextView> layoutButtons = new ArrayList<TextView>();
    private final LinearLayout form;
    private final ScrollView scroll;
    private final AlertDialog dialog;

    private Source source;
    private Place chosen;
    private String region;
    private String regionName;
    private Query previewQuery = null;
    private Report previewResult = null;
    private final EnumMap<Source, String> keys;

    private final EditText city;
    private final EditText key;
    private final EditText host;
    private final EditText url;
    private final EditText headers;
    private final String[] mappings;
    private final EditText[] fields;
    private final TextView result;
    private final TextView selected;
    private final TextView area;

    private AsyncPool.Task action = null;
    private int taskGen = 0;
    private LocationListener locationListener = null;
    private Runnable locationTimeout = null;
    private boolean awaitingPermission = false;
    private boolean dismissed = false;
    private AlertDialog child = null;

    public WeatherEditor(
        Activity activity,
        SharedPreferences prefs,
        SharedPreferences credentials,
        WeatherClient client,
        Query initial,
        int interval,
        String last,
        WidgetSize currentSize,
        Map<WidgetSize, WidgetLayoutMode> initialLayouts,
        Report previewReport,
        Weather.EditorListener listener
    ) {
        this.activity = activity;
        this.prefs = prefs;
        this.client = client;
        this.initial = initial;
        this.interval = interval;
        this.last = last != null ? last : "";
        this.listener = listener;

        this.sources = activity.getResources().getStringArray(R.array.wx_sources);
        this.conditions = activity.getResources().getStringArray(R.array.wx_skies);
        this.frequencies = activity.getResources().getStringArray(R.array.wx_intervals);
        this.density = activity.getResources().getDisplayMetrics().density;
        this.material = new Material(prefs, density, activity);
        this.ink = material.ink;
        this.background = ColorMath.compositeColors(material.face, material.base);
        this.accent = ColorMath.calculateContrast(material.accent, background) >= 3.0 ? material.accent : ink;
        this.dim = ColorMath.blendARGB(ink, background, 0.27f);
        this.layoutPreview = new WeatherPreviewView(activity, ink, accent, previewReport);

        this.layoutPresets = new EnumMap<WidgetSize, WidgetLayoutMode>(WidgetSize.class);
        if (initialLayouts != null) {
            this.layoutPresets.putAll(initialLayouts);
        }
        WidgetSize[] allSizes = WidgetSize.values();
        for (int i = 0; i < allSizes.length; i++) {
            if (!layoutPresets.containsKey(allSizes[i])) {
                layoutPresets.put(allSizes[i], WidgetLayoutMode.GRID);
            }
        }
        this.activeSize = currentSize != null ? currentSize : WidgetSize.X4X2;
        this.layoutPreview.show(activeSize, presetFor(activeSize));

        this.form = new LinearLayout(activity);
        this.form.setOrientation(LinearLayout.VERTICAL);
        this.form.setPadding(dp(22), dp(12), dp(22), dp(12));

        this.scroll = new ScrollView(activity);
        this.scroll.addView(form);

        this.dialog = new AlertDialog.Builder(activity)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.wx_save, null)
            .create();

        this.source = initial.source;
        this.chosen = !isBlank(initial.place.name) ? initial.place : null;
        this.region = initial.jmaCode != null ? initial.jmaCode : "";
        if (isBlank(region)) {
            this.regionName = "";
        } else {
            String lbl = JmaAreas.label(region, initial.language);
            this.regionName = lbl != null ? lbl : region;
        }

        this.keys = new EnumMap<Source, String>(Source.class);
        Source[] allSources = Source.values();
        for (int i = 0; i < allSources.length; i++) {
            Source s = allSources[i];
            keys.put(s, Weather.privateString(credentials, "key." + s.name()));
        }

        this.city = field(chosen != null ? chosen.name : "", str(R.string.wx_location_hint), false, false);
        this.key = field(initial.key, str(R.string.wx_key), true, false);
        this.host = field(initial.host, str(R.string.wx_host), false, false);
        this.url = field(initial.url, "https://\u2026", false, false);
        this.headers = field(initial.headers, "Authorization: Bearer {key}", false, true);
        this.mappings = activity.getResources().getStringArray(R.array.wx_fields);
        this.fields = new EditText[mappings.length];
        for (int i = 0; i < mappings.length; i++) {
            String path = i < initial.paths.size() ? initial.paths.get(i) : "";
            this.fields[i] = field(path, mappings[i], false, false);
        }
        this.result = label("", 14f, ink);
        this.selected = label("", 13f, dim);
        this.area = button(regionName, 0, new Runnable() {
            @Override
            public void run() {
                areas();
            }
        });
    }

    private WidgetLayoutMode presetFor(WidgetSize size) {
        WidgetLayoutMode m = layoutPresets.get(size);
        return m != null ? m : WidgetLayoutMode.GRID;
    }

    private static boolean isBlank(String s) {
        return s == null || (s.trim().length() == 0);
    }

    private int dp(int size) {
        return Math.round(size * density);
    }

    private String str(int id) {
        return activity.getString(id);
    }

    private int color(int alpha) {
        return ColorMath.setAlphaComponent(ink, alpha);
    }

    private void add(View view) {
        add(view, 0);
    }

    private void add(View view, int margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(margin);
        form.addView(view, lp);
    }

    private TextView label(String value) {
        return label(value, 13f, dim);
    }

    private TextView label(String value, float size, int tint) {
        TextView tv = new TextView(activity);
        tv.setText(value);
        tv.setTextSize(size);
        tv.setTypeface(FontManager.current);
        tv.setTextColor(tint);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    private TextView button(String value, int icon, final Runnable press) {
        TextView tv = label(value, 16f, accent);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setMinHeight(dp(46));
        tv.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius((float) dp(10));
        gd.setColor(color(14));
        Compat.setBackground(tv, gd);
        if (icon != 0) {
            Drawable drawable = Compat.tintedDrawable(activity, icon, accent);
            if (drawable != null) {
                tv.setCompoundDrawablePadding(dp(10));
                tv.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            }
        }
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                press.run();
            }
        });
        return tv;
    }

    private EditText field(String value, String title, boolean password, boolean multi) {
        EditText et = new EditText(activity);
        int extraType;
        if (password) extraType = InputType.TYPE_TEXT_VARIATION_PASSWORD;
        else if (multi) extraType = InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        else extraType = InputType.TYPE_TEXT_VARIATION_NORMAL;
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | extraType);
        if (multi) {
            et.setMinLines(2);
            et.setMaxLines(6);
        } else {
            et.setSingleLine();
        }
        et.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(multi ? 4096 : 2048) });
        et.setSaveEnabled(false);
        et.setTextSize(15f);
        et.setTypeface(FontManager.current);
        et.setTextColor(ink);
        et.setHintTextColor(dim);
        et.setHint(title);
        et.setContentDescription(title);
        et.setText(value);
        Drawable bg = et.getBackground();
        if (bg != null) {
            Compat.setTint(bg.mutate(), accent);
        }
        return et;
    }

    private void showChoice(String title, final List<String> options, final ChoiceCallback select) {
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
            activity, android.R.layout.simple_list_item_1, options
        ) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTypeface(FontManager.current);
                tv.setTextColor(ink);
                tv.setBackgroundColor(background);
                return tv;
            }
        };
        if (child != null) {
            try { child.dismiss(); } catch (Throwable ignored) {}
        }
        TextView titleView = label(title, 18f, ink);
        titleView.setPadding(dp(22), dp(16), dp(22), dp(14));
        titleView.setBackgroundColor(background);
        child = new AlertDialog.Builder(activity)
            .setCustomTitle(titleView)
            .setAdapter(adapter, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    select.onSelect(which);
                }
            })
            .create();
        CompatDialogChrome.show(child);
    }

    public void show() {
        rebuild();
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                dismissed = true;
                if (child != null) {
                    try { child.dismiss(); } catch (Throwable ignored) {}
                    child = null;
                }
                cancelAction();
                stopLocation();
                if (listener != null) listener.onDismiss();
            }
        });
        CompatDialogChrome.show(dialog);
        Window w = dialog.getWindow();
        if (w != null) {
            int maxW = Math.min(dp(520), (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.94f));
            w.setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        CompatDialogChrome.applyWindowFix(dialog);
        int[] btnIds = new int[]{ AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE };
        for (int i = 0; i < btnIds.length; i++) {
            Button btn = dialog.getButton(btnIds[i]);
            if (btn != null) {
                btn.setTextColor(accent);
                btn.setTypeface(FontManager.current);
            }
        }
        Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null) {
            pos.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Query request = draft();
                    if (request == null) return;
                    if (activity instanceof Home) {
                        SettingsHistory.recordCurrent((Home) activity);
                    }
                    Report matchedPreview = (previewQuery != null && previewQuery.equals(request)) ? previewResult : null;
                    if (listener != null) {
                        listener.onSave(
                            request,
                            interval,
                            matchedPreview,
                            new EnumMap<WidgetSize, WidgetLayoutMode>(layoutPresets)
                        );
                    }
                    dialog.dismiss();
                }
            });
        }
    }

    public void close() {
        dialog.dismiss();
    }

    private void cancelAction() {
        taskGen++;
        if (action != null) {
            action.cancel();
            action = null;
        }
    }

    private void detach(View v) {
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private void rebuild() {
        detach(city);
        detach(key);
        detach(host);
        detach(url);
        detach(headers);
        for (int i = 0; i < fields.length; i++) detach(fields[i]);
        detach(result);
        detach(selected);
        detach(area);
        detach(layoutPreview);
        form.removeAllViews();

        add(label(str(R.string.wx_title), 24f, ink));
        if (!isBlank(last)) add(label(str(R.string.wx_cached) + "  \u00b7  " + last));
        add(label(str(R.string.wx_source)), 8);
        add(button(sources[source.ordinal()] + "   \u25be", 0, new Runnable() {
            @Override
            public void run() {
                ArrayList<String> list = new ArrayList<String>(sources.length);
                for (int i = 0; i < sources.length; i++) list.add(sources[i]);
                showChoice(str(R.string.wx_source), list, new ChoiceCallback() {
                    @Override
                    public void onSelect(int which) {
                        cancelAction();
                        stopLocation();
                        keys.put(source, key.getText().toString());
                        source = Source.values()[which];
                        // A JMA area code is only valid for the JMA source. Clearing it on
                        // another provider avoids a stale JP area blocking a foreign city.
                        if (source != Source.JMA) {
                            region = "";
                            regionName = "";
                            area.setText("");
                        }
                        String stored = keys.get(source);
                        key.setText(stored != null ? stored : "");
                        result.setText("");
                        rebuild();
                    }
                });
            }
        }));
        add(label(str(source == Source.JMA ? R.string.wx_area : R.string.wx_location)), 12);
        if (source == Source.JMA) {
            area.setText(isBlank(regionName) ? str(R.string.wx_choose_area) : regionName);
            add(area);
            add(button(str(R.string.wx_gps), R.drawable.weather_location, new Runnable() {
                @Override
                public void run() {
                    locate();
                }
            }), 4);
            add(label(str(R.string.wx_jma_auto)), 4);
            add(label(str(R.string.wx_jma)), 4);
        } else {
            LinearLayout row = new LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(city, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(button(str(R.string.wx_find), 0, new Runnable() {
                @Override
                public void run() {
                    search();
                }
            }));
            add(row);
            updateCaption();
            add(selected);
            add(button(str(R.string.wx_gps), R.drawable.weather_location, new Runnable() {
                @Override
                public void run() {
                    locate();
                }
            }), 4);
            add(label(str(R.string.wx_gps_note)), 4);
            add(label(str(R.string.wx_info)), 5);
        }

        if (source == Source.OPEN) {
            add(label(str(R.string.wx_open)));
        } else if (source != Source.JMA) {
            if (source == Source.QWEATHER) {
                add(label(str(R.string.wx_host)), 8);
                add(host);
            }
            if (source == Source.CUSTOM) {
                add(label(str(R.string.wx_url) + "   {lat}  {lon}  {city}  {key}"), 8);
                add(url);
                add(label(str(R.string.wx_headers)));
                add(headers);
            }
            add(label(str(R.string.wx_key)), 8);
            add(key);
            add(label(str(R.string.wx_secret)));
            if (source == Source.CUSTOM) {
                add(label(str(R.string.wx_mapping), 14f, ink), 12);
                for (int i = 0; i < fields.length; i++) {
                    add(label(mappings[i]));
                    add(fields[i]);
                }
            }
        }

        add(label(str(R.string.widget_layout), 14f, ink), 16);
        add(label(str(R.string.widget_layout_hint), 12f, dim));
        add(sizeRow());
        updateSizeButtons();
        add(layoutRow(), 4);
        updateLayoutButtons();
        layoutPreview.show(activeSize, presetFor(activeSize));
        add(layoutPreview, 8);

        add(label(str(R.string.wx_refresh)), 12);
        final TextView rate = label("", 16f, accent);
        final Runnable updateRate = new Runnable() {
            @Override
            public void run() {
                int idx = intervalIndex(interval);
                rate.setText(frequencies[idx] + "   \u25be");
            }
        };
        updateRate.run();
        rate.setMinHeight(dp(42));
        rate.setGravity(Gravity.CENTER_VERTICAL);
        rate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ArrayList<String> list = new ArrayList<String>(frequencies.length);
                for (int i = 0; i < frequencies.length; i++) list.add(frequencies[i]);
                showChoice(str(R.string.wx_refresh), list, new ChoiceCallback() {
                    @Override
                    public void onSelect(int i) {
                        interval = Weather.intervals[i];
                        updateRate.run();
                    }
                });
            }
        });
        add(rate);

        add(button(str(R.string.wx_preview), R.drawable.weather_refresh, new Runnable() {
            @Override
            public void run() {
                test();
            }
        }), 8);
        add(result, 4);
        add(button(str(R.string.wx_clear), 0, new Runnable() {
            @Override
            public void run() {
                if (child != null) {
                    try { child.dismiss(); } catch (Throwable ignored) {}
                }
                child = new AlertDialog.Builder(activity)
                    .setMessage(R.string.wx_clear_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            if (listener != null) listener.onClear();
                            close();
                        }
                    })
                    .create();
                CompatDialogChrome.show(child);
                Window cw = child.getWindow();
                if (cw != null && cw.getDecorView() != null) {
                    FontManager.bind(cw.getDecorView());
                }
            }
        }), 8);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, 0);
            }
        });
    }

    private int intervalIndex(int value) {
        for (int i = 0; i < Weather.intervals.length; i++) {
            if (Weather.intervals[i] == value) return i;
        }
        return 0;
    }

    private void choiceStyle(TextView button, boolean isSelected) {
        button.setTextColor(isSelected ? accent : ink);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius((float) dp(10));
        gd.setColor(ColorMath.setAlphaComponent(accent, isSelected ? 44 : 14));
        if (isSelected) gd.setStroke(dp(1), accent);
        Compat.setBackground(button, gd);
    }

    private View sizeRow() {
        sizeButtons.clear();
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        WidgetSize[] sizes = WidgetSize.values();
        for (int i = 0; i < sizes.length; i++) {
            final WidgetSize size = sizes[i];
            TextView choose = label("", 14f, ink);
            choose.setGravity(Gravity.CENTER);
            choose.setMinHeight(dp(44));
            choose.setPadding(dp(6), dp(8), dp(6), dp(8));
            choose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    chooseSize(size);
                }
            });
            sizeButtons.add(choose);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            );
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(choose, lp);
        }
        return row;
    }

    private void updateSizeButtons() {
        WidgetSize[] sizes = WidgetSize.values();
        for (int i = 0; i < sizeButtons.size() && i < sizes.length; i++) {
            WidgetSize size = sizes[i];
            TextView button = sizeButtons.get(i);
            boolean isSelected = size == activeSize;
            button.setText((isSelected ? "\u2713  " : "") + size.cols + " \u00d7 " + size.rows);
            choiceStyle(button, isSelected);
        }
    }

    private String layoutLabel(WidgetLayoutMode mode) {
        switch (mode) {
            case GRID: return str(R.string.widget_layout_grid);
            case STACK: return str(R.string.widget_layout_stack);
            case MINIMAL: return str(R.string.widget_layout_minimal);
            default: return str(R.string.widget_layout_grid);
        }
    }

    private View layoutRow() {
        layoutButtons.clear();
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        WidgetLayoutMode[] modes = WidgetLayoutMode.values();
        for (int i = 0; i < modes.length; i++) {
            final WidgetLayoutMode mode = modes[i];
            TextView choose = label("", 13f, ink);
            choose.setGravity(Gravity.CENTER);
            choose.setMinHeight(dp(48));
            choose.setPadding(dp(4), dp(8), dp(4), dp(8));
            choose.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    chooseLayout(mode);
                }
            });
            layoutButtons.add(choose);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            );
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(choose, lp);
        }
        return row;
    }

    private void updateLayoutButtons() {
        WidgetLayoutMode[] modes = WidgetLayoutMode.values();
        WidgetLayoutMode selectedMode = presetFor(activeSize);
        for (int i = 0; i < layoutButtons.size() && i < modes.length; i++) {
            WidgetLayoutMode mode = modes[i];
            TextView button = layoutButtons.get(i);
            boolean isSelected = mode == selectedMode;
            button.setText((isSelected ? "\u2713  " : "") + layoutLabel(mode));
            choiceStyle(button, isSelected);
        }
    }

    private void chooseSize(WidgetSize size) {
        if (activeSize == size) return;
        activeSize = size;
        updateSizeButtons();
        updateLayoutButtons();
        layoutPreview.show(activeSize, presetFor(activeSize));
    }

    private void chooseLayout(WidgetLayoutMode mode) {
        if (presetFor(activeSize) == mode) return;
        layoutPresets.put(activeSize, mode);
        updateLayoutButtons();
        layoutPreview.show(activeSize, mode);
    }

    private void updateCaption() {
        Place place = chosen;
        if (place == null) {
            selected.setText("");
            selected.setVisibility(View.GONE);
        } else {
            selected.setText(String.format(
                Locale.US, "%s  \u00b7  %.4f, %.4f",
                place.name, Double.valueOf(place.lat), Double.valueOf(place.lon)
            ));
            selected.setVisibility(View.VISIBLE);
        }
    }

    private void pick(Place place) {
        chosen = place;
        city.setText(place.name);
        updateCaption();
        result.setText("");
        if (source != Source.JMA && JmaCompliance.isJapan(place, "")) {
            offerJmaSwitch(place);
        }
    }

    /**
     * Calm 気象業務法 notice. A Japanese location may only use the official JMA source;
     * one positive action switches this draft to the nearest JMA forecast office.
     */
    private void offerJmaSwitch(final Place place) {
        final JmaAreas.Area office = JmaCompliance.nearestArea(place);
        String target = office != null
            ? (("en".equals(initial.language) ? office.enName : office.name) + "  \u00b7  " + office.code)
            : "";
        String text = str(R.string.dsh_wx_jma_only_notice);
        if (target.length() > 0) text = text + "\n\n" + target;
        new AlertDialog.Builder(activity)
            .setTitle(R.string.dsh_wx_jma_only_title)
            .setMessage(text)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.dsh_wx_jma_switch, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    applyJmaSwitch(office);
                }
            })
            .show();
    }

    private void applyJmaSwitch(JmaAreas.Area office) {
        if (office == null) {
            message(str(R.string.wx_jma_far));
            return;
        }
        source = Source.JMA;
        region = office.code;
        regionName = office.label(initial.language);
        area.setText(regionName);
        result.setText("");
        rebuild();
        message(activity.getString(R.string.wx_located, regionName));
    }

    private void message(String value) {
        result.setText(value);
        if (result.isShown()) {
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    private void toast(int msg) {
        Toast.makeText(activity, str(msg), Toast.LENGTH_SHORT).show();
    }

    private <T> void runTask(final FetchWork<T> fetch, final boolean previewing, final FetchResult<T> show) {
        cancelAction();
        stopLocation();
        if (previewing) message(str(R.string.wx_now)); else toast(R.string.wx_now);
        final int gen = taskGen;
        action = AsyncPool.ioToMain(
            new AsyncPool.Producer<TaskOutcome<T>>() {
                @Override
                public TaskOutcome<T> run() {
                    try {
                        return new TaskOutcome<T>(fetch.execute(), null);
                    } catch (Exception e) {
                        return new TaskOutcome<T>(null, e);
                    }
                }
            },
            new AsyncPool.Consumer<TaskOutcome<T>>() {
                @Override
                public void accept(TaskOutcome<T> outcome) {
                    if (dismissed || gen != taskGen) return;
                    action = null;
                    if (outcome == null) {
                        if (previewing) message(str(R.string.wx_bad)); else toast(R.string.wx_bad);
                        return;
                    }
                    if (outcome.error != null) {
                        Exception exception = outcome.error;
                        int why;
                        if (WeatherClient.isTlsFailure(exception)) {
                            why = R.string.dsh_wx_tls_failure;
                        } else if (exception instanceof IOException) {
                            why = R.string.wx_fail;
                        } else {
                            why = R.string.wx_bad;
                        }
                        if (previewing) {
                            String extra = (exception instanceof HttpStatus)
                                ? ("  HTTP " + ((HttpStatus) exception).code) : "";
                            message(str(why) + extra);
                        } else {
                            toast(why);
                        }
                    } else {
                        show.accept(outcome.value);
                    }
                }
            }
        );
    }

    private void areas() {
        runTask(
            new FetchWork<List<Region>>() {
                @Override
                public List<Region> execute() throws Exception {
                    return client.regions(initial.language);
                }
            },
            false,
            new FetchResult<List<Region>>() {
                @Override
                public void accept(final List<Region> places) {
                    if (places == null) return;
                    ArrayList<String> labels = new ArrayList<String>(places.size());
                    for (int i = 0; i < places.size(); i++) {
                        Region r = places.get(i);
                        labels.add(r.name + "  \u00b7  " + r.code);
                    }
                    showChoice(str(R.string.wx_choose_area), labels, new ChoiceCallback() {
                        @Override
                        public void onSelect(int index) {
                            Region picked = places.get(index);
                            region = picked.code;
                            regionName = picked.name + "  \u00b7  " + region;
                            area.setText(regionName);
                            result.setText("");
                        }
                    });
                }
            }
        );
    }

    private Place manual() {
        String raw = city.getText().toString().replace('\uff0c', ',');
        String[] values = raw.split(",", -1);
        if (values.length != 2) return null;
        double lat;
        double lon;
        try {
            lat = Double.parseDouble(values[0].trim());
            lon = Double.parseDouble(values[1].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (Double.isNaN(lat) || Double.isNaN(lon) || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return null;
        }
        return new Place(
            String.format(Locale.US, "%.2f, %.2f", Double.valueOf(lat), Double.valueOf(lon)),
            lat, lon, ""
        );
    }

    private void search() {
        Place coordPlace = manual();
        if (coordPlace != null) {
            pick(coordPlace);
            return;
        }
        final String text = city.getText().toString().trim();
        if ((text.length() == 0)) {
            city.setError(str(R.string.wx_choose));
            return;
        }
        runTask(
            new FetchWork<List<Place>>() {
                @Override
                public List<Place> execute() throws Exception {
                    return client.cities(text, initial.language);
                }
            },
            false,
            new FetchResult<List<Place>>() {
                @Override
                public void accept(final List<Place> places) {
                    if (places == null || places.isEmpty()) {
                        toast(R.string.wx_missing);
                        return;
                    }
                    ArrayList<String> labels = new ArrayList<String>(places.size());
                    for (int i = 0; i < places.size(); i++) labels.add(places.get(i).label);
                    showChoice(str(R.string.wx_choose), labels, new ChoiceCallback() {
                        @Override
                        public void onSelect(int idx) {
                            pick(places.get(idx));
                        }
                    });
                }
            }
        );
    }

    private Query bad(EditText view) {
        view.requestFocus();
        view.setError(str(R.string.wx_bad));
        return null;
    }

    private Query draft() {
        String name = city.getText().toString().trim();
        String destination = url.getText().toString().trim();
        String token = key.getText().toString().trim();
        String hostName = host.getText().toString().trim();
        String extra = headers.getText().toString().trim();
        ArrayList<String> paths = new ArrayList<String>(fields.length);
        for (int i = 0; i < fields.length; i++) {
            paths.add(fields[i].getText().toString().trim());
        }
        Place place = chosen;
        if (source == Source.JMA) {
            if (isBlank(region)) {
                areas();
                return null;
            }
        } else {
            if (place == null || !name.equals(place.name)) {
                place = manual();
            }
            boolean needsPosition = source != Source.CUSTOM
                || destination.contains("{lat}") || extra.contains("{lat}")
                || destination.contains("{lon}") || extra.contains("{lon}");
            if (place == null && needsPosition) {
                if (isBlank(name)) return bad(city);
                search();
                return null;
            }
            if (source == Source.CUSTOM) {
                if (!destination.startsWith("https://")
                    || isBlank(destination.substring("https://".length()))) {
                    return bad(url);
                }
                if (paths.isEmpty() || paths.get(0).length() == 0) return bad(fields[0]);
                if (!(extra.length() == 0)) {
                    String[] lines = extra.split("\\r?\\n");
                    for (int i = 0; i < lines.length; i++) {
                        if (!isBlank(lines[i]) && lines[i].indexOf(':') < 0) return bad(headers);
                    }
                }
                if ((name.length() == 0) && (destination.contains("{city}") || extra.contains("{city}"))) {
                    return bad(city);
                }
                if ((destination.contains("{key}") || extra.contains("{key}")) && isBlank(token)) {
                    return bad(key);
                }
                if (place == null) {
                    place = new Place(isBlank(name) ? str(R.string.wx_title) : name, 0.0, 0.0, "");
                }
            }
            if (source == Source.QWEATHER) {
                String cleanedHost = hostName;
                if (cleanedHost.startsWith("https://")) {
                    cleanedHost = cleanedHost.substring("https://".length());
                }
                while (cleanedHost.endsWith("/")) {
                    cleanedHost = cleanedHost.substring(0, cleanedHost.length() - 1);
                }
                if (!HOST_PATTERN.matcher(cleanedHost).matches()) return bad(host);
            }
            if ((token.length() == 0)
                && (source == Source.SENIVERSE || source == Source.OPEN_WEATHER || source == Source.QWEATHER)) {
                return bad(key);
            }
        }
        Query query = new Query(
            source,
            place != null ? place : initial.place,
            source == Source.JMA ? region : "",
            initial.language,
            token,
            hostName,
            initial.contact,
            destination,
            extra,
            paths
        );
        if (JmaCompliance.evaluate(query).blocked) {
            offerJmaSwitch(query.place);
            return null;
        }
        return query;
    }

    private void test() {
        final Query query = draft();
        if (query == null) return;
        runTask(
            new FetchWork<Report>() {
                @Override
                public Report execute() throws Exception {
                    return client.fetch(query);
                }
            },
            true,
            new FetchResult<Report>() {
                @Override
                public void accept(Report report) {
                    if (report == null) return;
                    previewQuery = query;
                    previewResult = report;
                    ArrayList<String> parts = new ArrayList<String>(6);
                    parts.add(report.city);
                    parts.add(report.temp != null
                        ? (report.temp.intValue() + "\u00b0C")
                        : str(R.string.wx_forecast_only));
                    parts.add(isBlank(report.description)
                        ? conditions[report.sky.ordinal()]
                        : report.description);
                    String range = WeatherModels.highs(report.high, report.low);
                    if (!isBlank(range)) parts.add(range);
                    if (report.feels != null) parts.add(str(R.string.wx_feels) + " " + report.feels + "\u00b0");
                    if (report.humidity != null) parts.add(str(R.string.wx_humid) + " " + report.humidity + "%");
                    StringBuilder summary = new StringBuilder();
                    for (int i = 0; i < parts.size(); i++) {
                        if (i > 0) summary.append("  \u00b7  ");
                        summary.append(parts.get(i));
                    }
                    if (!report.days.isEmpty()) {
                        for (int i = 0; i < report.days.size(); i++) {
                            Day d = report.days.get(i);
                            summary.append('\n')
                                .append(d.date)
                                .append("   ")
                                .append(conditions[d.sky.ordinal()])
                                .append("   ")
                                .append(d.range);
                        }
                    }
                    message(summary.toString());
                }
            }
        );
    }

    private LocationManager manager() {
        Object svc = activity.getSystemService(Context.LOCATION_SERVICE);
        return svc instanceof LocationManager ? (LocationManager) svc : null;
    }

    private boolean allowed(String permission) {
        return activity.checkPermission(permission, Process.myPid(), Process.myUid())
            == PackageManager.PERMISSION_GRANTED;
    }

    public void stopLocation() {
        awaitingPermission = false;
        if (locationTimeout != null) {
            AsyncPool.removeMain(locationTimeout);
            locationTimeout = null;
        }
        LocationListener l = locationListener;
        if (l != null) {
            LocationManager mgr = manager();
            if (mgr != null) {
                try { mgr.removeUpdates(l); } catch (Throwable ignored) {}
            }
            locationListener = null;
        }
    }

    public void onPermissionResult() {
        if (!awaitingPermission) return;
        awaitingPermission = false;
        if (allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            locate();
        } else {
            toast(R.string.wx_gps_fail);
        }
    }

    /** Locality + admin area as a readable place name; empty when the address has none. */
    private String placeName(Address address) {
        String locality = address.getLocality() != null ? address.getLocality().trim() : "";
        String admin = address.getAdminArea() != null ? address.getAdminArea().trim() : "";
        String sub = address.getSubAdminArea() != null ? address.getSubAdminArea().trim() : "";
        if (!(locality.length() == 0) && !(admin.length() == 0) && !locality.equalsIgnoreCase(admin)) {
            return locality + ", " + admin;
        }
        if (!(locality.length() == 0)) return locality;
        if (!(sub.length() == 0)) return sub;
        if (!(admin.length() == 0)) return admin;
        return "";
    }

    /** Platform Geocoder lazily, on IO. Any missing service or failure falls back to coordinates. */
    @SuppressWarnings("deprecation")
    private Address reverse(double lat, double lon) {
        // Geocoder.isPresent is API 9; the constructor/getFromLocation try/catch below is the
        // API 1 path and gracefully returns null when no geocoder service exists.
        String tag;
        if ("zh".equals(initial.language)) tag = "zh-CN";
        else if ("ja".equals(initial.language)) tag = "ja";
        else if ("ko".equals(initial.language)) tag = "ko";
        else tag = "en";
        try {
            List<Address> list = new Geocoder(activity, Compat.parseLocaleTag(tag)).getFromLocation(lat, lon, 1);
            return (list != null && !list.isEmpty()) ? list.get(0) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Turns a fresh location fix into the draft selection: a resolved locality for
     * the weather providers, or the nearest JMA forecast office (code + name).
     * Nothing is persisted until Save; Cancel keeps the previous draft untouched.
     */
    private void resolveLocation(final double lat, final double lon) {
        cancelAction();
        final Source target = source;
        final int gen = taskGen;
        message(str(R.string.wx_resolving));
        action = AsyncPool.ioToMain(
            new AsyncPool.Producer<Address>() {
                @Override
                public Address run() {
                    return reverse(lat, lon);
                }
            },
            new AsyncPool.Consumer<Address>() {
                @Override
                public void accept(Address address) {
                    if (dismissed || gen != taskGen) return;
                    action = null;
                    if (target == Source.JMA) {
                        JmaAreas.Reverse rev = address != null
                            ? new JmaAreas.Reverse(
                                address.getAdminArea(),
                                address.getSubAdminArea(),
                                address.getLocality(),
                                address.getCountryCode()
                            )
                            : null;
                        JmaAreas.Area office = JmaAreas.resolve(lat, lon, rev);
                        if (office == null) {
                            message(str(R.string.wx_jma_far));
                        } else {
                            // Keep the draft's place too, so switching provider later starts from
                            // the resolved area name and the device coordinates.
                            String officeName = "en".equals(initial.language) ? office.enName : office.name;
                            pick(new Place(officeName, lat, lon, "", officeName, "JP"));
                            region = office.code;
                            regionName = office.label(initial.language);
                            area.setText(regionName);
                            message(activity.getString(R.string.wx_located, regionName));
                        }
                    } else {
                        String name = address != null ? placeName(address) : "";
                        String country = address != null ? address.getCountryCode() : "";
                        if (!isBlank(name)) {
                            pick(new Place(name, lat, lon, "", name, country));
                            message(activity.getString(R.string.wx_located, name));
                        } else {
                            pick(new Place(str(R.string.wx_here), lat, lon, "", str(R.string.wx_here), country));
                            message(str(R.string.wx_reverse_fallback));
                        }
                    }
                }
            }
        );
    }

    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    private void locate() {
        cancelAction();
        stopLocation();
        if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            if (Build.VERSION.SDK_INT >= 23) {
                try {
                    awaitingPermission = true;
                    Method m = Activity.class.getMethod("requestPermissions", String[].class, int.class);
                    m.invoke(
                        activity,
                        new String[]{
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        },
                        Integer.valueOf(503)
                    );
                    return;
                } catch (Throwable ignored) {
                    awaitingPermission = false;
                }
            }
            toast(R.string.wx_gps_fail);
            return;
        }
        LocationManager service = manager();
        if (service == null) {
            toast(R.string.wx_gps_fail);
            return;
        }
        List<String> available = null;
        try {
            available = service.getAllProviders();
        } catch (Throwable ignored) {}
        ArrayList<String> providers = new ArrayList<String>(2);
        if (available == null || available.contains(LocationManager.NETWORK_PROVIDER)) {
            try {
                if (service.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    providers.add(LocationManager.NETWORK_PROVIDER);
                }
            } catch (SecurityException ignored) {
            } catch (Throwable ignored) {}
        }
        if (Build.VERSION.SDK_INT >= 8 && (available == null || available.contains("passive"))) {
            try {
                if (service.isProviderEnabled("passive")) {
                    providers.add("passive");
                }
            } catch (SecurityException ignored) {
            } catch (Throwable ignored) {}
        }
        if (providers.isEmpty()) {
            toast(R.string.wx_gps_fail);
            return;
        }
        Location recent = null;
        for (int i = 0; i < providers.size(); i++) {
            try {
                Location cand = service.getLastKnownLocation(providers.get(i));
                if (cand != null && (recent == null || cand.getTime() > recent.getTime())) {
                    recent = cand;
                }
            } catch (Throwable ignored) {}
        }
        if (recent != null) {
            long age = System.currentTimeMillis() - recent.getTime();
            if (age >= 0L && age <= 300000L) {
                stopLocation();
                resolveLocation(recent.getLatitude(), recent.getLongitude());
                return;
            }
        }
        final Location fallbackRecent = recent;
        LocationListener listenerObj = new LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                if (!dismissed && this == locationListener && location != null) {
                    stopLocation();
                    resolveLocation(location.getLatitude(), location.getLongitude());
                }
            }

            @Override
            public void onProviderEnabled(String provider) {}

            @Override
            public void onProviderDisabled(String provider) {}

            @Override
            @SuppressWarnings("deprecation")
            public void onStatusChanged(String provider, int status, Bundle extras) {}
        };
        locationListener = listenerObj;
        boolean requested = false;
        for (int i = 0; i < providers.size(); i++) {
            try {
                // requestSingleUpdate is API 9; API 1 requestLocationUpdates with a 0ms/0m
                // interval delivers the first fix and stopLocation() removes it immediately.
                service.requestLocationUpdates(providers.get(i), 0L, 0f, listenerObj, Looper.getMainLooper());
                requested = true;
            } catch (Throwable ignored) {}
        }
        if (!requested) {
            stopLocation();
            if (fallbackRecent != null) {
                resolveLocation(fallbackRecent.getLatitude(), fallbackRecent.getLongitude());
            } else {
                toast(R.string.wx_gps_fail);
            }
            return;
        }
        toast(R.string.wx_now);
        locationTimeout = new Runnable() {
            @Override
            public void run() {
                locationTimeout = null;
                stopLocation();
                if (dismissed) return;
                if (fallbackRecent != null) {
                    resolveLocation(fallbackRecent.getLatitude(), fallbackRecent.getLongitude());
                } else {
                    toast(R.string.wx_gps_fail);
                }
            }
        };
        AsyncPool.postMainDelayed(locationTimeout, 20000L);
    }
}
