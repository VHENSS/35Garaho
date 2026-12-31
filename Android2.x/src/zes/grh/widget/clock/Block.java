package zes.grh.widget.clock;

import android.graphics.RectF;
import java.text.BreakIterator;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.compat.Compat;

/** Anchors are in quarter-tile grid units, with optional hundredths for fine positioning. */
public final class Block {
    public String pattern;
    public int x;
    public int y;
    public int size;
    public int weight;
    public int align;
    public int spacing;
    public int opacity;
    public boolean accent;
    public boolean split;
    public int widthLimit;
    public int yearSide;
    public boolean literal;
    public boolean visible;
    public int direction;
    public int language;
    public int family;
    public int leading;
    public int fineX;
    public int fineY;
    /** 0 = ordinary clock/date block; 1 = brightness, 2 = volume, 3 = battery. */
    public int metric;
    public int metricDisplay;
    public int ringWidth;

    public final RectF bounds = new RectF();
    public final ArrayList<String> lines = new ArrayList<String>();

    /** Current metric percentage (0..100); 0 for ordinary blocks. Runtime only. */
    private int metricValue = 0;
    /** Cached "40%" text so drawing a ring never allocates a string per frame. */
    private String metricPercentText = "0%";
    private String metricText = "";
    private String cachedMetricLabel = null;
    private int cachedMetricValue = Integer.MIN_VALUE;
    private boolean metricInitialized = false;
    private Locale displayLocale = Locale.getDefault();
    private SimpleDateFormat formatter = null;
    private String cachedPattern = null;
    private long cachedTime = Long.MIN_VALUE;

    public Block(String pattern, int x, int y, int size) {
        this(pattern, x, y, size, 2, 1, 0, 100, false, false, 16, 0, false, true,
            0, 0, 0, 100, 0, 0, 0, 0, 12);
    }

    public Block(String pattern, int x, int y, int size,
                 int weight, int align, int spacing, int opacity,
                 boolean accent, boolean split, int widthLimit, int yearSide,
                 boolean literal, boolean visible, int direction, int language,
                 int family, int leading, int fineX, int fineY,
                 int metric, int metricDisplay, int ringWidth) {
        this.pattern = pattern != null ? pattern : "";
        this.x = x;
        this.y = y;
        this.size = size;
        this.weight = weight;
        this.align = align;
        this.spacing = spacing;
        this.opacity = opacity;
        this.accent = accent;
        this.split = split;
        this.widthLimit = widthLimit;
        this.yearSide = yearSide;
        this.literal = literal;
        this.visible = visible;
        this.direction = direction;
        this.language = language;
        this.family = family;
        this.leading = leading;
        this.fineX = fineX;
        this.fineY = fineY;
        this.metric = metric;
        this.metricDisplay = metricDisplay;
        this.ringWidth = ringWidth;
    }

    public boolean isSquare() {
        return yearSide > 0 && split;
    }

    public String getFirst() {
        return lines.size() > 0 ? lines.get(0) : "";
    }

    public String getSecond() {
        return lines.size() > 1 ? lines.get(1) : "";
    }

    public boolean hasSeconds() {
        if (metric != 0 || literal || !visible || pattern == null) return false;
        for (int i = 0; i < pattern.length(); i++) {
            char ch = pattern.charAt(i);
            if (ch == 's' || ch == 'S') return true;
        }
        return false;
    }

    public int getMetricValue() {
        return metricValue;
    }

    public String getMetricPercentText() {
        return metricPercentText;
    }

    public Locale getDisplayLocale() {
        return displayLocale;
    }

    public boolean update(Date date, Locale locale) {
        return update(date, locale, false);
    }

    public boolean update(Date date, Locale locale, boolean force) {
        if (metric > 0) {
            // Metric blocks are refreshed from system readings in Clock.tick().
            if (lines.isEmpty()) {
                lines.add(metricText.length() > 0 ? metricText : "\u2014");
            }
            return true;
        }
        long tick = literal ? 0L : date.getTime() / (hasSeconds() ? 1000L : 60000L);
        if (!force && pattern != null && pattern.equals(cachedPattern) && tick == cachedTime) {
            return !lines.isEmpty();
        }
        if (pattern == null || pattern.trim().length() == 0 || pattern.length() > 128) {
            return false;
        }
        if (!pattern.equals(cachedPattern) || force) {
            switch (language) {
                case 1: displayLocale = Locale.SIMPLIFIED_CHINESE; break;
                case 2: displayLocale = Locale.US; break;
                case 3: displayLocale = Locale.JAPAN; break;
                case 4: displayLocale = Locale.KOREA; break;
                default: displayLocale = locale != null ? locale : Locale.getDefault(); break;
            }
            if (literal) {
                formatter = null;
            } else {
                try {
                    formatter = new SimpleDateFormat(pattern, displayLocale);
                } catch (Throwable t) {
                    formatter = null;
                }
            }
            cachedPattern = pattern;
        }
        String text;
        if (literal) {
            text = pattern;
        } else {
            if (formatter == null) return false;
            try {
                text = formatter.format(date);
            } catch (Throwable t) {
                return false;
            }
            if (text == null) return false;
        }
        cachedTime = tick;
        lines.clear();
        if (direction == 1) {
            BreakIterator chars = BreakIterator.getCharacterInstance(displayLocale);
            chars.setText(text);
            int from = chars.first();
            int to = chars.next();
            while (to != BreakIterator.DONE) {
                lines.add(text.substring(from, to));
                from = to;
                to = chars.next();
            }
        } else if (split && text.codePointCount(0, text.length()) >= 2) {
            int cut = text.offsetByCodePoints(0, text.codePointCount(0, text.length()) / 2);
            lines.add(text.substring(0, cut));
            lines.add(text.substring(cut));
        } else {
            lines.add(text);
        }
        return !lines.isEmpty();
    }

    public JSONObject json() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("pattern", pattern)
                .put("x", x).put("y", y)
                .put("size", size).put("weight", weight).put("align", align)
                .put("spacing", spacing).put("opacity", opacity).put("accent", accent)
                .put("split", split).put("width", widthLimit).put("yearSide", yearSide)
                .put("literal", literal).put("visible", visible).put("direction", direction)
                .put("language", language).put("family", family).put("leading", leading)
                .put("fineX", fineX).put("fineY", fineY)
                .put("metric", metric).put("metricDisplay", metricDisplay).put("ringWidth", ringWidth);
        } catch (JSONException ignored) {}
        return obj;
    }

    /** Refresh a metric block's displayed label/value. Returns true when it has content. */
    public boolean updateMetric(String label, int value) {
        return updateMetric(label, value, false);
    }

    public boolean updateMetric(String label, int value, boolean force) {
        if (metric <= 0) return false;
        int v = Compat.clamp(value, 0, 100);
        String safeLabel = label != null ? label : "";
        if (!force && safeLabel.equals(cachedMetricLabel) && cachedMetricValue == v && metricInitialized) {
            return !lines.isEmpty();
        }
        cachedMetricLabel = safeLabel;
        cachedMetricValue = v;
        metricValue = v;
        metricPercentText = v + "%";
        metricInitialized = true;
        metricText = safeLabel + "  " + v + "%";
        lines.clear();
        if (metricDisplay == 0) lines.add(metricText);
        else lines.add(safeLabel);
        return true;
    }
}
