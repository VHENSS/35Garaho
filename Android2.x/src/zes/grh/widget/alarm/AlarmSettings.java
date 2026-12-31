package zes.grh.widget.alarm;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.EnumMap;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.Reset;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetSize;
import zes.grh.widget.WidgetSizes;

/** Small theme-aware dialog for the alarm style switches, size presets and layouts. */
public final class AlarmSettings {
    private final Activity a;
    private final SharedPreferences prefs;
    private final AlarmTile tile;
    private final Runnable onSaved;

    private final float density;
    private final Material theme;
    private final int ink;
    private final boolean light;
    private final int paper;
    private final int accent;
    private final WidgetSize currentSize;
    private final EnumMap<WidgetSize, WidgetLayoutMode> layouts;
    private WidgetSize activeSize;
    private final ArrayList<TextView> sizeButtons = new ArrayList<TextView>();
    private final ArrayList<TextView> layoutButtons = new ArrayList<TextView>();
    private final AlarmPreviewView preview;
    private CheckBox weekdaySwitch = null;
    private CheckBox countdownSwitch = null;
    private CheckBox accentSwitch = null;

    public AlarmSettings(Activity a, SharedPreferences prefs, AlarmTile tile, Runnable onSaved) {
        this.a = a;
        this.prefs = prefs;
        this.tile = tile;
        this.onSaved = onSaved;
        this.density = a.getResources().getDisplayMetrics().density;
        this.theme = new Material(prefs, density, a);
        this.ink = theme.ink;
        this.light = ColorMath.calculateLuminance(ink) < 0.4;
        this.paper = light ? 0xfff1f3f6 : 0xff1c2025;
        this.accent = ColorMath.calculateContrast(theme.accent, paper) > 2.1 ? theme.accent : ink;
        this.currentSize = WidgetSizes.current(prefs, "alarm");
        this.layouts = new EnumMap<WidgetSize, WidgetLayoutMode>(WidgetSize.class);
        WidgetSize[] allSizes = WidgetSize.values();
        for (int i = 0; i < allSizes.length; i++) {
            WidgetSize s = allSizes[i];
            layouts.put(s, AlarmLayout.mode(prefs, s));
        }
        this.activeSize = currentSize;
        this.preview = new AlarmPreviewView(a, tile, ink, accent);
    }

    private WidgetLayoutMode modeFor(WidgetSize size) {
        WidgetLayoutMode m = layouts.get(size);
        return m != null ? m : WidgetLayoutMode.GRID;
    }

    private int dp(int n) {
        return Math.round(n * density);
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

    private TextView plain(float size) {
        TextView tv = new TextView(a);
        tv.setTextSize(size);
        tv.setTextColor(ink);
        tv.setTypeface(FontManager.current);
        tv.setPadding(dp(6), dp(6), dp(6), dp(6));
        tv.setGravity(Gravity.CENTER_VERTICAL);
        return tv;
    }

    private TextView action(int id, final Runnable change) {
        TextView tv = label(id, 15f);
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

    private CheckBox toggle(int id, boolean initial) {
        CheckBox cb = new CheckBox(a);
        cb.setText(id);
        cb.setTypeface(FontManager.current);
        cb.setTextColor(ink);
        cb.setChecked(initial);
        cb.setTextSize(16f);
        cb.setMinHeight(dp(52));
        cb.setPadding(dp(6), 0, dp(6), 0);
        return cb;
    }

    private void choiceStyle(TextView button, boolean selected) {
        button.setTextColor(selected ? accent : ink);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius((float) dp(10));
        gd.setColor(ColorMath.setAlphaComponent(accent, selected ? 44 : 14));
        if (selected) gd.setStroke(dp(1), accent);
        Compat.setBackground(button, gd);
    }

    private View sizeRow() {
        sizeButtons.clear();
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        WidgetSize[] sizes = WidgetSize.values();
        for (int i = 0; i < sizes.length; i++) {
            final WidgetSize size = sizes[i];
            TextView choose = plain(14f);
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
            boolean selected = size == activeSize;
            button.setText((selected ? "\u2713  " : "") + size.cols + " \u00d7 " + size.rows);
            choiceStyle(button, selected);
        }
    }

    private String layoutLabel(WidgetLayoutMode mode) {
        switch (mode) {
            case GRID: return a.getString(R.string.widget_layout_grid);
            case STACK: return a.getString(R.string.widget_layout_stack);
            case MINIMAL: return a.getString(R.string.widget_layout_minimal);
            default: return a.getString(R.string.widget_layout_grid);
        }
    }

    private View layoutRow() {
        layoutButtons.clear();
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        WidgetLayoutMode[] modes = WidgetLayoutMode.values();
        for (int i = 0; i < modes.length; i++) {
            final WidgetLayoutMode mode = modes[i];
            TextView choose = plain(13f);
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
        WidgetLayoutMode selectedMode = modeFor(activeSize);
        for (int i = 0; i < layoutButtons.size() && i < modes.length; i++) {
            WidgetLayoutMode mode = modes[i];
            TextView button = layoutButtons.get(i);
            boolean selected = mode == selectedMode;
            button.setText((selected ? "\u2713  " : "") + layoutLabel(mode));
            choiceStyle(button, selected);
        }
    }

    private void chooseSize(WidgetSize size) {
        if (activeSize == size) return;
        activeSize = size;
        updateSizeButtons();
        updateLayoutButtons();
        updatePreview();
    }

    private void chooseLayout(WidgetLayoutMode mode) {
        if (modeFor(activeSize) == mode) return;
        layouts.put(activeSize, mode);
        updateLayoutButtons();
        updatePreview();
    }

    private void updatePreview() {
        preview.show(
            activeSize,
            modeFor(activeSize),
            weekdaySwitch != null && weekdaySwitch.isChecked(),
            countdownSwitch != null && countdownSwitch.isChecked(),
            accentSwitch != null && accentSwitch.isChecked()
        );
    }

    public void show() {
        if (Compat.isActivityGone(a)) return;
        final Dialog dialog = new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final CheckBox weekday = toggle(R.string.alarm_weekday, AlarmStyle.weekday(prefs));
        final CheckBox countdown = toggle(R.string.alarm_countdown, AlarmStyle.countdown(prefs));
        final CheckBox accentBell = toggle(R.string.alarm_accent, AlarmStyle.accent(prefs));
        weekdaySwitch = weekday;
        countdownSwitch = countdown;
        accentSwitch = accentBell;

        final Runnable save = new Runnable() {
            @Override
            public void run() {
                SharedPreferences.Editor editor = prefs.edit()
                    .putBoolean(AlarmStyle.WEEKDAY, weekday.isChecked())
                    .putBoolean(AlarmStyle.COUNTDOWN, countdown.isChecked())
                    .putBoolean(AlarmStyle.ACCENT, accentBell.isChecked());
                if (a instanceof Home) {
                    SettingsHistory.recordCurrent((Home) a);
                }
                AlarmLayout.remember(editor, layouts);
                Compat.applyPrefs(editor);
                dialog.dismiss();
                if (onSaved != null) onSaved.run();
            }
        };

        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(4), dp(18), dp(8));

        TextView styleHint = label(R.string.alarm_style_hint, 13f);
        Compat.setViewAlpha(styleHint, 0.72f);
        form.addView(styleHint);
        form.addView(label(R.string.widget_layout, 15f));
        TextView layoutHint = label(R.string.widget_layout_hint, 12f);
        Compat.setViewAlpha(layoutHint, 0.72f);
        form.addView(layoutHint);
        form.addView(sizeRow(), 2);
        form.addView(layoutRow(), 4);

        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        previewLp.topMargin = dp(8);
        form.addView(preview, previewLp);
        form.addView(weekday);
        form.addView(countdown);
        form.addView(accentBell);

        TextView resetAction = action(R.string.alarm_style_reset, new Runnable() {
            @Override
            public void run() {
                Reset.ask(a, R.string.alarm_style_reset, new Runnable() {
                    @Override
                    public void run() {
                        Compat.applyPrefs(AlarmStyle.reset(prefs.edit()));
                        dialog.dismiss();
                        if (onSaved != null) onSaved.run();
                    }
                });
            }
        });
        resetAction.setGravity(Gravity.CENTER_VERTICAL);
        form.addView(resetAction);

        updateSizeButtons();
        updateLayoutButtons();
        updatePreview();

        CompoundButton.OnCheckedChangeListener previewWatcher = new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                updatePreview();
            }
        };
        weekday.setOnCheckedChangeListener(previewWatcher);
        countdown.setOnCheckedChangeListener(previewWatcher);
        accentBell.setOnCheckedChangeListener(previewWatcher);

        ScrollView scroll = new ScrollView(a) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int screenHdp = Compat.screenHeightDp(a.getResources().getConfiguration());
                if (screenHdp <= 0) {
                    screenHdp = Math.round(a.getResources().getDisplayMetrics().heightPixels / density);
                }
                int cap = Math.min(dp(680), (int) (screenHdp * density * 0.80f));
                int given = View.MeasureSpec.getSize(heightMeasureSpec);
                int limit = given > 0 ? Math.min(given, cap) : cap;
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(limit, View.MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(form);

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(10), dp(14), dp(12));

        LinearLayout header = new LinearLayout(a);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(R.string.alarm_style, 19f), new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ));
        header.addView(action(android.R.string.cancel, new Runnable() {
            @Override
            public void run() {
                dialog.dismiss();
            }
        }));
        header.addView(action(R.string.widget_save, save));
        body.addView(header);
        body.addView(scroll, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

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
            Configuration cfg = a.getResources().getConfiguration();
            int screenWdp = Compat.screenWidthDp(cfg) > 0
                ? Compat.screenWidthDp(cfg)
                : Math.round(a.getResources().getDisplayMetrics().widthPixels / density);
            w.setLayout(
                Math.min(dp(580), dp(screenWdp) * 92 / 100),
                WindowManager.LayoutParams.WRAP_CONTENT
            );
        }
        CompatDialogChrome.applyWindowFix(dialog);
    }

    /**
     * Small in-dialog preview of the alarm tile for the selected size preset. It
     * reuses {@link AlarmTile#preview} on the current next-alarm/no-alarm state and the
     * draft switches, so choosing size/layout/toggles is visible before Save.
     */
    private static final class AlarmPreviewView extends View {
        private final AlarmTile tile;
        private final int ink;
        private final int accent;
        private final float density;
        private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private WidgetSize size = WidgetSize.X4X2;
        private WidgetLayoutMode mode = WidgetLayoutMode.GRID;
        private boolean weekday = false;
        private boolean countdown = false;
        private boolean accentOn = false;

        AlarmPreviewView(Activity a, AlarmTile tile, int ink, int accent) {
            super(a);
            this.tile = tile;
            this.ink = ink;
            this.accent = accent;
            this.density = a.getResources().getDisplayMetrics().density;
            if (Build.VERSION.SDK_INT < 18) {
                Compat.setLayerTypeSoftware(this);
            }
            card.setColor(ColorMath.setAlphaComponent(ink, 16));
        }

        void show(WidgetSize size, WidgetLayoutMode mode, boolean weekday, boolean countdown, boolean accentOn) {
            if (this.size == size && this.mode == mode && this.weekday == weekday
                && this.countdown == countdown && this.accentOn == accentOn) {
                return;
            }
            this.size = size;
            this.mode = mode;
            this.weekday = weekday;
            this.countdown = countdown;
            this.accentOn = accentOn;
            requestLayout();
            invalidate();
        }

        private int dp(int value) {
            return (int) (value * density);
        }

        private int tileWidth(int available) {
            int cap = Math.min(available, dp(300));
            if (size == WidgetSize.X2X2) return Math.min(cap, dp(150));
            if (size == WidgetSize.X4X4) return Math.min(cap, dp(230));
            return cap;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int available = MeasureSpec.getSize(widthMeasureSpec);
            int tileW = Math.max(1, tileWidth(available));
            int tileH = (size == WidgetSize.X4X2) ? (tileW / 2) : tileW;
            setMeasuredDimension(available, tileH + dp(12));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float viewW = getWidth();
            float viewH = getHeight();
            if (viewW < 2f || viewH < 2f) return;
            float tileW = tileWidth(getWidth());
            float tileH = (size == WidgetSize.X4X2) ? (tileW * 0.5f) : tileW;
            float left = (viewW - tileW) * 0.5f;
            float top = (viewH - tileH) * 0.5f;
            rect.set(left, top, left + tileW, top + tileH);
            float radius = dp(16);
            clip.rewind();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(clip);
            canvas.drawRect(rect, card);
            canvas.translate(left, top);
            tile.preview(canvas, tileW, tileH, size, mode, weekday, countdown, accentOn,
                ink, accent, FontManager.current);
            canvas.restoreToCount(save);
        }
    }
}
