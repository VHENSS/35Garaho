package zes.grh.widget.weather;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetGrid;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetParts;
import zes.grh.widget.weather.WeatherModels.Day;
import zes.grh.widget.weather.WeatherModels.Report;
import zes.grh.widget.weather.WeatherModels.Sky;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public final class WeatherRenderer {

    private static final int[] ICONS = new int[]{
        R.drawable.weather_sun, R.drawable.weather_moon, R.drawable.weather_partly,
        R.drawable.weather_partly_night, R.drawable.weather_cloud, R.drawable.weather_drizzle,
        R.drawable.weather_rain, R.drawable.weather_storm, R.drawable.weather_snow_light,
        R.drawable.weather_snow, R.drawable.weather_sleet, R.drawable.weather_mist,
        R.drawable.weather_wind, R.drawable.weather_unknown
    };

    private static final class Column {
        final String day;
        final Drawable symbol;
        final String range;

        Column(String day, Drawable symbol, String range) {
            this.day = day;
            this.symbol = symbol;
            this.range = range;
        }
    }

    public final Activity activity;
    private final SharedPreferences fontPrefs;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final WidgetGrid grid = new WidgetGrid();
    private final String[] skies;

    /** One of the per-size layout presets; Weather.syncLayout() keeps this in step. */
    public WidgetLayoutMode layout = WidgetLayoutMode.GRID;

    private Drawable icon;
    private String city;
    private String degrees = "";
    private String status;
    private String range = "";
    private String measured = "";
    private List<Column> days = Collections.emptyList();
    private boolean stale = false;

    public WeatherRenderer(Activity activity) {
        this.activity = activity;
        this.fontPrefs = activity.getSharedPreferences("desktop", Context.MODE_PRIVATE);
        this.skies = activity.getResources().getStringArray(R.array.wx_skies);
        this.icon = iconFor(Sky.UNKNOWN);
        this.city = activity.getString(R.string.wx_choose);
        this.status = activity.getString(R.string.wx_tap);
    }

    private Drawable iconFor(Sky sky) {
        Drawable d = Compat.getDrawable(activity, ICONS[sky.ordinal()]);
        return d != null ? d.mutate() : null;
    }

    private static boolean isBlank(String s) {
        if (s == null) return true;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (!Character.isWhitespace(s.charAt(i))) return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    public void update(Report report, int notice) {
        boolean forcedNotice = notice == R.string.dsh_wx_tls_failure
            || notice == R.string.dsh_wx_jma_blocked_tile;
        stale = (notice == R.string.wx_retry || notice == R.string.dsh_wx_tls_failure)
            && report != null;
        city = report != null
            ? report.city
            : activity.getString(notice == R.string.wx_tap ? R.string.wx_choose : R.string.wx_title);
        icon = iconFor(report != null ? report.sky : Sky.UNKNOWN);
        degrees = (report != null && report.temp != null) ? (report.temp.intValue() + "\u00b0") : "";
        if (forcedNotice) {
            status = activity.getString(notice);
        } else if (report == null) {
            status = notice != 0 ? activity.getString(notice) : "";
        } else if (!isBlank(report.description)) {
            status = report.description;
        } else if (report.sky == Sky.UNKNOWN) {
            status = activity.getString(R.string.wx_unavailable);
        } else {
            status = skies[report.sky.ordinal()];
        }
        range = report != null ? WeatherModels.highs(report.high, report.low) : "";

        StringBuilder m = new StringBuilder();
        if (report != null) {
            if (report.feels != null) {
                m.append(activity.getString(R.string.wx_feels)).append(' ')
                    .append(report.feels.intValue()).append('\u00b0');
            }
            if (report.humidity != null) {
                if (m.length() > 0) m.append("   ");
                m.append(activity.getString(R.string.wx_humid)).append(' ')
                    .append(report.humidity.intValue()).append('%');
            }
            if (report.temp == null) {
                if (m.length() > 0) m.append("   ");
                m.append(activity.getString(R.string.wx_forecast_only));
            }
        }
        measured = m.toString();

        if (report == null || report.days.isEmpty()) {
            days = Collections.emptyList();
        } else {
            SimpleDateFormat dates = WeatherModels.dateFormat("yyyy-MM-dd", TimeZone.getDefault());
            Locale loc = activity.getResources().getConfiguration().locale;
            SimpleDateFormat week = new SimpleDateFormat("EEE", loc != null ? loc : Locale.getDefault());
            List<Column> cols = new ArrayList<Column>(report.days.size());
            for (int i = 0; i < report.days.size(); i++) {
                Day day = report.days.get(i);
                try {
                    Date parsed = dates.parse(day.date);
                    if (parsed != null) {
                        cols.add(new Column(week.format(parsed), iconFor(day.sky), day.range));
                    }
                } catch (Throwable ignored) {}
            }
            days = cols;
        }
    }

    private void image(Canvas c, Drawable drawable, float x, float y, float size) {
        if (drawable == null) return;
        int radius = Math.max(1, Math.round(size / 2f));
        int cx = Math.round(x);
        int cy = Math.round(y);
        drawable.setBounds(cx - radius, cy - radius, cx + radius, cy + radius);
        drawable.draw(c);
    }

    /** Square optical box centred on (cx, cy) for the normalised 24x24 weather art. */
    private void drawIcon(Canvas c, float cx, float cy, float size) {
        if (icon == null) return;
        int radius = Math.max(1, Math.round(size / 2f));
        int x = Math.round(cx);
        int y = Math.round(cy);
        icon.setBounds(x - radius, y - radius, x + radius, y + radius);
        icon.draw(c);
    }

    private void line(Canvas c, String value, float x, float centerY, float size, float width,
                      Paint.Align align, Typeface face) {
        if (value == null || (value.length() == 0) || width <= 0f) return;
        paint.setTypeface(face);
        paint.setTextAlign(align);
        paint.setTextSize(size);
        float required = paint.measureText(value);
        if (required > width) paint.setTextSize(size * width / required);
        c.drawText(value, x, centerY - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    private void centered(Canvas c, String value, float centerX, float centerY, float size, float width,
                          Typeface face) {
        if (value == null || (value.length() == 0) || width <= 0f) return;
        paint.setTypeface(face);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        float required = paint.measureText(value);
        if (required > width) paint.setTextSize(size * width / required);
        c.drawText(value, centerX, centerY - (paint.ascent() + paint.descent()) / 2f, paint);
    }

    private void staleDot(Canvas c, float w, int accent, int ink) {
        if (!stale) return;
        paint.setColor(accent);
        c.drawCircle(w * 0.92f, w * 0.075f, w * 0.014f, paint);
        paint.setColor(ink);
    }

    private static float blockTargetX(int align, float w) {
        if (align == 1) return w * 0.25f;
        if (align == 3) return w * 0.75f;
        return w * 0.5f;
    }

    private static float iconTargetX(int align, float w) {
        if (align == 1) return w * 0.20f;
        if (align == 3) return w * 0.80f;
        return w * 0.5f;
    }

    /** Draw one text row either with the preset placement or the tile-wide alignment override. */
    private void drawRow(Canvas c, String value, float x, float y, float size, float width,
                         Paint.Align align, Typeface face, float w, int overrideAlign) {
        if (overrideAlign == 0) {
            if (align == Paint.Align.CENTER) centered(c, value, x, y, size, width, face);
            else line(c, value, x, y, size, width, align, face);
        } else {
            float area = w * 0.88f;
            if (overrideAlign == 1) {
                line(c, value, w * 0.06f, y, size, area, Paint.Align.LEFT, face);
            } else if (overrideAlign == 2) {
                centered(c, value, w * 0.5f, y, size, area, face);
            } else {
                line(c, value, w * 0.94f, y, size, area, Paint.Align.RIGHT, face);
            }
        }
    }

    /**
     * Single text role (value/city/status): hidden parts are skipped; scale/move use
     * the preset visual anchor, or the left/centre/right anchor when alignment is explicit.
     */
    private void partText(Canvas c, String part, String value, float x, float y, float size,
                          float width, Paint.Align align, Typeface face, float w, float h,
                          float anchorX) {
        partText(c, part, value, x, y, size, width, align, face, w, h, anchorX, y);
    }

    private void partText(Canvas c, String part, String value, float x, float y, float size,
                          float width, Paint.Align align, Typeface face, float w, float h,
                          float anchorX, float anchorY) {
        if (value == null || (value.length() == 0) || width <= 0f) return;
        int a = WidgetParts.align(fontPrefs, "weather", part);
        float ax;
        if (a == 0) ax = anchorX;
        else if (a == 1) ax = w * 0.06f;
        else if (a == 2) ax = w * 0.5f;
        else ax = w * 0.94f;
        if (!WidgetParts.begin(c, fontPrefs, "weather", part, ax, anchorY, w, h)) return;
        drawRow(c, value, x, y, size, width, align, face, w, a);
        c.restore();
    }

    /** Main weather icon; forecast column icons are owned by the forecast part instead. */
    private void partIcon(Canvas c, float cx, float cy, float size, float w, float h) {
        int a = WidgetParts.align(fontPrefs, "weather", "icon");
        float ax = (a == 0) ? cx : iconTargetX(a, w);
        if (!WidgetParts.begin(c, fontPrefs, "weather", "icon", ax, cy, w, h)) return;
        if (a != 0) c.translate(ax - cx, 0f);
        drawIcon(c, cx, cy, size);
        c.restore();
    }

    /**
     * details group: range + measured rows share one transform and one line-spacing
     * factor. measuredAlwaysGap keeps the grid preset's fixed second-row offset even
     * when the range text is empty; the stack preset omits the gap in that case.
     */
    private void detailsPart(Canvas c, float w, float h, float defaultX, float anchorX,
                             float anchorY, float yRange, float sizeRange, float sizeMeasured,
                             float gap, float width, Typeface face, Paint.Align defaultAlign,
                             boolean measuredAlwaysGap) {
        boolean rangePresent = !isBlank(range);
        boolean measuredPresent = !isBlank(measured);
        if (!rangePresent && !measuredPresent) return;
        int a = WidgetParts.align(fontPrefs, "weather", "details");
        float ax;
        if (a == 0) ax = anchorX;
        else if (a == 1) ax = w * 0.06f;
        else if (a == 2) ax = w * 0.5f;
        else ax = w * 0.94f;
        if (!WidgetParts.begin(c, fontPrefs, "weather", "details", ax, anchorY, w, h)) return;
        float lf = WidgetParts.line(fontPrefs, "weather", "details") / 100f;
        if (rangePresent) {
            drawRow(c, range, defaultX, yRange, sizeRange, width, defaultAlign, face, w, a);
        }
        if (measuredPresent) {
            float y = (rangePresent || measuredAlwaysGap) ? (yRange + gap * lf) : yRange;
            drawRow(c, measured, defaultX, y, sizeMeasured, width, defaultAlign, face, w, a);
        }
        c.restore();
    }

    public void draw(Canvas c, float w, float h, int ink, int accent, Typeface font, boolean expanded) {
        if (w < 2f || h < 2f) return;
        Typeface valueFont = WidgetFonts.resolve(fontPrefs, "weather", "value", font);
        Typeface cityFont = WidgetFonts.resolve(fontPrefs, "weather", "city", font);
        Typeface statusFont = WidgetFonts.resolve(fontPrefs, "weather", "status", font);
        Typeface detailFont = WidgetFonts.resolve(fontPrefs, "weather", "details", font);
        paint.setColor(ink);
        paint.setAlpha(255);
        if (layout == WidgetLayoutMode.GRID) {
            drawGridParts(c, w, h, ink, accent, expanded, valueFont, cityFont, statusFont, detailFont);
        } else if (layout == WidgetLayoutMode.STACK) {
            drawStackParts(c, w, h, ink, accent, expanded, false, valueFont, cityFont, statusFont, detailFont);
        } else {
            drawStackParts(c, w, h, ink, accent, expanded, true, valueFont, cityFont, statusFont, detailFont);
        }
    }

    /** Grid preset with each part isolated so it can be hidden, moved, scaled and aligned. */
    private void drawGridParts(Canvas c, float w, float h, int ink, int accent, boolean expanded,
                               Typeface valueFont, Typeface cityFont, Typeface statusFont,
                               Typeface detailFont) {
        grid.measure(w, h);
        int side = grid.iconSide();
        int iLeft = grid.iconLeft();
        int iTop = grid.iconTop();
        float icx = iLeft + side * 0.5f;
        float icy = iTop + side * 0.5f;
        int ia = WidgetParts.align(fontPrefs, "weather", "icon");
        float iax = (ia == 0) ? icx : iconTargetX(ia, w);
        if (WidgetParts.begin(c, fontPrefs, "weather", "icon", iax, icy, w, h)) {
            if (ia != 0) c.translate(iax - icx, 0f);
            if (icon != null) {
                icon.setBounds(iLeft, iTop, iLeft + side, iTop + side);
                icon.draw(c);
            }
            c.restore();
        }
        float tx = grid.textX;
        float tw = grid.textW;
        float anchorX = tx + tw * 0.5f;
        if (!(degrees.length() == 0)) {
            partText(c, "value", degrees, tx, grid.coreY, grid.primary, tw,
                Paint.Align.LEFT, valueFont, w, h, anchorX);
            partText(c, "city", city, tx, grid.row2, grid.secondary, tw,
                Paint.Align.LEFT, cityFont, w, h, anchorX);
            paint.setAlpha(188);
            partText(c, "status", status, tx, grid.row3, grid.tertiary, tw,
                Paint.Align.LEFT, statusFont, w, h, anchorX);
            paint.setAlpha(255);
        } else {
            partText(c, "city", city, tx, grid.coreY, grid.primary * 0.62f, tw,
                Paint.Align.LEFT, cityFont, w, h, anchorX);
            paint.setAlpha(188);
            partText(c, "status", status, tx, grid.row2, grid.tertiary, tw,
                Paint.Align.LEFT, statusFont, w, h, anchorX);
            paint.setAlpha(255);
        }
        staleDot(c, w, accent, ink);
        if (!expanded) return;
        boolean rangePresent = !isBlank(range);
        boolean measuredPresent = !isBlank(measured);
        boolean extra = !days.isEmpty() || rangePresent || measuredPresent;
        if (!extra) return;
        float detailY = w * 0.53f;
        float detailGap = w * 0.082f;
        float detailAnchorY = detailY + (measuredPresent ? (!rangePresent ? detailGap : detailGap * 0.5f) : 0f);
        detailsPart(c, w, h, tx, anchorX, detailAnchorY,
            detailY, grid.tertiary * 1.08f, grid.tertiary * 0.86f, detailGap, tw,
            detailFont, Paint.Align.LEFT, true);
        if (days.isEmpty()) return;
        int fa = WidgetParts.align(fontPrefs, "weather", "forecast");
        float fx = grid.start + (grid.right - grid.start) * 0.5f;
        float fy = w * 0.8025f;
        float fax = (fa == 0) ? fx : blockTargetX(fa, w);
        if (!WidgetParts.begin(c, fontPrefs, "weather", "forecast", fax, fy, w, h)) return;
        if (fa != 0) c.translate(fax - fx, 0f);
        float lf = WidgetParts.line(fontPrefs, "weather", "forecast") / 100f;
        int count = days.size();
        float baseStep = (grid.right - grid.start) / count;
        float step = baseStep * lf;
        float labelY = w * 0.70f;
        float iconY = w * 0.80f;
        float rangeY = w * 0.905f;
        float iconSize = Math.min(baseStep * 0.62f, w * 0.105f);
        for (int i = 0; i < count; i++) {
            Column col = days.get(i);
            float cx = fx + (i + 0.5f - count * 0.5f) * step;
            paint.setAlpha(180);
            line(c, col.day, cx, labelY, w * 0.046f, baseStep * 0.86f, Paint.Align.CENTER, detailFont);
            image(c, col.symbol, cx, iconY, iconSize);
            paint.setAlpha(255);
            line(c, col.range, cx, rangeY, w * 0.044f, baseStep * 0.90f, Paint.Align.CENTER, detailFont);
        }
        c.restore();
    }

    /** Stack / minimal presets with the same per-part overrides. */
    private void drawStackParts(Canvas c, float w, float h, int ink, int accent, boolean expanded,
                                boolean minimal, Typeface valueFont, Typeface cityFont,
                                Typeface statusFont, Typeface detailFont) {
        float cx = w * 0.5f;
        boolean rangePresent = !isBlank(range);
        boolean measuredPresent = !isBlank(measured);
        boolean extra = !days.isEmpty() || rangePresent || measuredPresent;
        if (minimal) {
            if (expanded) {
                partIcon(c, cx, h * 0.33f, w * 0.30f, w, h);
                if (!(degrees.length() == 0)) {
                    partText(c, "value", degrees, cx, h * 0.63f, w * 0.23f, w * 0.86f,
                        Paint.Align.CENTER, valueFont, w, h, cx);
                } else {
                    partText(c, "city", city, cx, h * 0.63f, w * 0.14f, w * 0.86f,
                        Paint.Align.CENTER, cityFont, w, h, cx);
                }
            } else {
                partIcon(c, cx, h * 0.28f, Math.min(h * 0.34f, w * 0.24f), w, h);
                if (!(degrees.length() == 0)) {
                    partText(c, "value", degrees, cx, h * 0.64f, Math.min(h * 0.50f, w * 0.24f), w * 0.86f,
                        Paint.Align.CENTER, valueFont, w, h, cx);
                } else {
                    partText(c, "city", city, cx, h * 0.64f, Math.min(h * 0.30f, w * 0.14f), w * 0.86f,
                        Paint.Align.CENTER, cityFont, w, h, cx);
                }
            }
            staleDot(c, w, accent, ink);
            return;
        }
        if (!expanded) {
            partIcon(c, cx, h * 0.22f, Math.min(h * 0.30f, w * 0.22f), w, h);
            if (!(degrees.length() == 0)) {
                partText(c, "value", degrees, cx, h * 0.53f, Math.min(h * 0.46f, w * 0.20f), w * 0.86f,
                    Paint.Align.CENTER, valueFont, w, h, cx);
                partText(c, "city", city, cx, h * 0.775f, Math.min(h * 0.15f, w * 0.078f), w * 0.88f,
                    Paint.Align.CENTER, cityFont, w, h, cx);
                paint.setAlpha(188);
                partText(c, "status", status, cx, h * 0.93f, Math.min(h * 0.11f, w * 0.060f), w * 0.88f,
                    Paint.Align.CENTER, statusFont, w, h, cx);
                paint.setAlpha(255);
            } else {
                partText(c, "city", city, cx, h * 0.55f, Math.min(h * 0.30f, w * 0.13f), w * 0.88f,
                    Paint.Align.CENTER, cityFont, w, h, cx);
                paint.setAlpha(188);
                partText(c, "status", status, cx, h * 0.74f, Math.min(h * 0.12f, w * 0.065f), w * 0.88f,
                    Paint.Align.CENTER, statusFont, w, h, cx);
                paint.setAlpha(255);
            }
            staleDot(c, w, accent, ink);
            return;
        }
        if (extra) {
            float iconSize = Math.min(w * 0.24f, h * 0.26f);
            partIcon(c, cx, h * 0.165f, iconSize, w, h);
            if (!(degrees.length() == 0)) {
                partText(c, "value", degrees, cx, h * 0.36f, w * 0.20f, w * 0.86f,
                    Paint.Align.CENTER, valueFont, w, h, cx);
                partText(c, "city", city, cx, h * 0.515f, w * 0.068f, w * 0.86f,
                    Paint.Align.CENTER, cityFont, w, h, cx);
                paint.setAlpha(188);
                partText(c, "status", status, cx, h * 0.595f, w * 0.050f, w * 0.86f,
                    Paint.Align.CENTER, statusFont, w, h, cx);
                paint.setAlpha(255);
            } else {
                partText(c, "city", city, cx, h * 0.39f, w * 0.115f, w * 0.86f,
                    Paint.Align.CENTER, cityFont, w, h, cx);
                paint.setAlpha(188);
                partText(c, "status", status, cx, h * 0.52f, w * 0.055f, w * 0.86f,
                    Paint.Align.CENTER, statusFont, w, h, cx);
                paint.setAlpha(255);
            }
            staleDot(c, w, accent, ink);
            float detailY = h * (!(degrees.length() == 0) ? 0.675f : 0.635f);
            float detailGap = h * 0.06f;
            float detailAnchorY = detailY + (rangePresent && measuredPresent ? detailGap * 0.5f : 0f);
            detailsPart(c, w, h, cx, cx, detailAnchorY,
                detailY, w * 0.050f, w * 0.042f, detailGap, w * 0.86f,
                detailFont, Paint.Align.CENTER, false);
            if (days.isEmpty()) return;
            int fa = WidgetParts.align(fontPrefs, "weather", "forecast");
            float fx = w * 0.5f;
            float fy = h * 0.885f;
            float fax = (fa == 0) ? fx : blockTargetX(fa, w);
            if (!WidgetParts.begin(c, fontPrefs, "weather", "forecast", fax, fy, w, h)) return;
            if (fa != 0) c.translate(fax - fx, 0f);
            float lf = WidgetParts.line(fontPrefs, "weather", "forecast") / 100f;
            int count = days.size();
            float baseStep = (w * 0.88f) / count;
            float step = baseStep * lf;
            float colIconSize = Math.min(baseStep * 0.50f, w * 0.105f);
            for (int i = 0; i < count; i++) {
                Column col = days.get(i);
                float x = fx + (i + 0.5f - count * 0.5f) * step;
                paint.setAlpha(180);
                line(c, col.day, x, h * 0.815f, w * 0.043f, baseStep * 0.88f, Paint.Align.CENTER, detailFont);
                paint.setAlpha(255);
                image(c, col.symbol, x, h * 0.885f, colIconSize);
                line(c, col.range, x, h * 0.955f, w * 0.040f, baseStep * 0.88f, Paint.Align.CENTER, detailFont);
            }
            c.restore();
            return;
        }
        // 4x4 with no detail/forecast rows: centre the main block vertically.
        if (!(degrees.length() == 0)) {
            partIcon(c, cx, h * 0.28f, Math.min(w * 0.26f, h * 0.26f), w, h);
            partText(c, "value", degrees, cx, h * 0.50f, w * 0.21f, w * 0.86f,
                Paint.Align.CENTER, valueFont, w, h, cx);
            partText(c, "city", city, cx, h * 0.665f, w * 0.070f, w * 0.86f,
                Paint.Align.CENTER, cityFont, w, h, cx);
            paint.setAlpha(188);
            partText(c, "status", status, cx, h * 0.755f, w * 0.052f, w * 0.86f,
                Paint.Align.CENTER, statusFont, w, h, cx);
            paint.setAlpha(255);
        } else {
            partIcon(c, cx, h * 0.31f, Math.min(w * 0.26f, h * 0.26f), w, h);
            partText(c, "city", city, cx, h * 0.53f, w * 0.125f, w * 0.86f,
                Paint.Align.CENTER, cityFont, w, h, cx);
            paint.setAlpha(188);
            partText(c, "status", status, cx, h * 0.67f, w * 0.058f, w * 0.86f,
                Paint.Align.CENTER, statusFont, w, h, cx);
            paint.setAlpha(255);
        }
        staleDot(c, w, accent, ink);
    }
}
