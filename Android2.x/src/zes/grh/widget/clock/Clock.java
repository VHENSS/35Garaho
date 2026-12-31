package zes.grh.widget.clock;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;

public final class Clock {
    public final int cols;
    public final int rows;
    private final Locale locale;
    private final Context context;
    private final String key;
    private final String paddingKey;
    public final int gx;
    public final int gy;
    public final int defaultSide;
    public final int[] padding = new int[4];
    public final RectF content = new RectF();
    public final ArrayList<Block> blocks = new ArrayList<Block>();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint.FontMetrics fm = new Paint.FontMetrics();
    private final RectF ringBox = new RectF();
    private final Paint.Align[] align = new Paint.Align[]{
        Paint.Align.LEFT, Paint.Align.CENTER, Paint.Align.RIGHT
    };
    private final String[] sans = new String[]{
        "sans-serif-thin", "sans-serif-light", "sans-serif", "sans-serif-medium", "sans-serif"
    };
    private final Typeface[] faces = new Typeface[30];
    private final Typeface[] bases = new Typeface[6];
    private final Date now = new Date();

    public Clock(int cols, int rows, Locale locale) {
        this(cols, rows, locale, null);
    }

    public Clock(int cols, int rows, Locale locale, Context context) {
        this.cols = cols;
        this.rows = rows;
        this.locale = locale != null ? locale : Locale.getDefault();
        this.context = context;
        this.key = "widgets.clock." + cols + "x" + rows;
        this.paddingKey = "widgets.clock.padding." + cols + "x" + rows;
        this.gx = cols * 4;
        this.gy = rows * 4;
        this.defaultSide = Math.min(gx, gy) * 3 / 8;
    }

    /** First-run default: one clean, centred HH:mm block sized for the tile width. */
    public void reset() {
        blocks.clear();
        Arrays.fill(padding, 0);
        int k = gx / 8;
        Block b = new Block("HH:mm", gx / 2, gy / 2, 24 * k);
        b.weight = 0;
        b.widthLimit = 7 * k;
        blocks.add(b);
        tick(System.currentTimeMillis(), true);
    }

    public void horizontal() {
        blocks.clear();
        Arrays.fill(padding, 0);
        int k = gx / 8;
        Block b1 = new Block("HH:mm", 2 * k, gy / 2, 14 * k);
        b1.weight = 0;
        b1.widthLimit = 4 * k;
        blocks.add(b1);
        Block b2 = new Block("yyyy", 5 * k, gy / 2, 7 * k);
        b2.weight = 1;
        b2.widthLimit = 2 * k;
        b2.yearSide = defaultSide;
        blocks.add(b2);
        Block b3 = new Block("MM.dd", 7 * k, gy / 2, 6 * k);
        b3.widthLimit = 2 * k;
        blocks.add(b3);
        tick(System.currentTimeMillis(), true);
    }

    public void load(SharedPreferences prefs) {
        JSONArray array = null;
        try {
            String raw = prefs.getString(key, null);
            if (raw != null && raw.length() > 0) array = new JSONArray(raw);
        } catch (Throwable ignored) {}
        if (array == null) {
            reset();
            return;
        }
        JSONArray insets = null;
        try {
            String rawInsets = prefs.getString(paddingKey, null);
            if (rawInsets != null && rawInsets.length() > 0) insets = new JSONArray(rawInsets);
        } catch (Throwable ignored) {}
        for (int i = 0; i < padding.length; i++) {
            padding[i] = Compat.clamp(insets != null ? insets.optInt(i) : 0, 0, 450);
        }
        blocks.clear();
        int limit = Math.min(array.length(), 64);
        int minGrid = Math.min(gx, gy);
        for (int index = 0; index < limit; index++) {
            JSONObject obj = array.optJSONObject(index);
            if (obj == null) continue;
            String pattern = obj.optString("pattern", "");
            if (pattern.length() > 128) pattern = pattern.substring(0, 128);
            int side = obj.optInt("yearSide", "yyyy".equals(pattern) ? defaultSide : 0);
            Block block = new Block(
                pattern,
                Compat.clamp(obj.optInt("x"), 0, gx),
                Compat.clamp(obj.optInt("y"), 0, gy),
                Compat.clamp(obj.optInt("size", 15), 3, 80),
                Compat.clamp(obj.optInt("weight", 2), 0, 4),
                Compat.clamp(obj.optInt("align", 1), 0, 2),
                Compat.clamp(obj.optInt("spacing"), -10, 40),
                Compat.clamp(obj.optInt("opacity", 100), 0, 100),
                obj.optBoolean("accent"),
                obj.optBoolean("split"),
                Compat.clamp(obj.optInt("width", gx), 1, gx),
                side <= 0 ? 0 : Compat.clamp(side, 2, minGrid),
                obj.optBoolean("literal"),
                obj.optBoolean("visible", true),
                Compat.clamp(obj.optInt("direction"), 0, 4),
                Compat.clamp(obj.optInt("language"), 0, 4),
                Compat.clamp(obj.optInt("family"), 0, 5),
                Compat.clamp(obj.optInt("leading", 100), 40, 250),
                Compat.clamp(obj.optInt("fineX"), -100, 100),
                Compat.clamp(obj.optInt("fineY"), -100, 100),
                Compat.clamp(obj.optInt("metric"), 0, 3),
                Compat.clamp(obj.optInt("metricDisplay"), 0, 2),
                Compat.clamp(obj.optInt("ringWidth", 12), 3, 35)
            );
            if (block.metric > 0) {
                block.updateMetric(metricLabel(block.metric), readMetric(block.metric), true);
                blocks.add(block);
            } else if (block.update(now, locale, true)) {
                blocks.add(block);
            }
        }
        if (array.length() > 0 && blocks.isEmpty()) reset();
    }

    public void save(SharedPreferences prefs) {
        JSONArray array = new JSONArray();
        for (int i = 0; i < blocks.size(); i++) {
            array.put(blocks.get(i).json());
        }
        JSONArray insets = new JSONArray();
        for (int i = 0; i < padding.length; i++) {
            insets.put(padding[i]);
        }
        Compat.applyPrefs(prefs.edit()
            .putString(key, array.toString())
            .putString(paddingKey, insets.toString()));
    }

    public void tick(long millis, boolean force) {
        now.setTime(millis);
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b.visible) {
                if (b.metric > 0) {
                    b.updateMetric(metricLabel(b.metric), readMetric(b.metric), force);
                } else {
                    b.update(now, locale, force);
                }
            }
        }
    }

    private String metricLabel(int kind) {
        switch (kind) {
            case 1: return context != null ? context.getString(R.string.clock_metrics_brightness) : "Brightness";
            case 2: return context != null ? context.getString(R.string.clock_metrics_volume) : "Volume";
            case 3: return context != null ? context.getString(R.string.clock_metrics_battery) : "Battery";
            default: return "";
        }
    }

    private int readMetric(int kind) {
        Context c = context;
        if (c == null) return 0;
        try {
            switch (kind) {
                case 1: {
                    int raw = Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
                    return raw < 0 ? 0 : Compat.clamp(raw * 100 / 255, 0, 100);
                }
                case 2: {
                    Object svc = c.getSystemService(Context.AUDIO_SERVICE);
                    if (!(svc instanceof AudioManager)) return 0;
                    AudioManager audio = (AudioManager) svc;
                    int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    if (max <= 0) return 0;
                    return Compat.clamp(audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max, 0, 100);
                }
                case 3: {
                    Intent sticky = null;
                    try {
                        sticky = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                    } catch (Throwable ignored) {}
                    if (sticky == null) return 0;
                    int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                    if (level >= 0 && scale > 0) {
                        return Compat.clamp(level * 100 / scale, 0, 100);
                    }
                    return 0;
                }
                default:
                    return 0;
            }
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private Typeface face(Block b, Typeface global) {
        Typeface base;
        switch (b.family) {
            case 1: base = FontManager.original != null ? FontManager.original : global; break;
            case 2: base = Typeface.SANS_SERIF; break;
            case 3: base = Typeface.SERIF; break;
            case 4: base = Typeface.MONOSPACE; break;
            case 5: base = FontManager.imported != null ? FontManager.imported : global; break;
            default: base = global; break;
        }
        int offset = 5 * b.family;
        if (bases[b.family] != base) {
            bases[b.family] = base;
            for (int k = 0; k < 5; k++) faces[offset + k] = null;
        }
        int i = b.weight;
        if (faces[offset + i] != null) return faces[offset + i];
        if (b.family == 1 || (b.family == 0 && base == FontManager.original)) {
            Typeface bundled = FontManager.bundledFor(i);
            if (bundled != null) {
                faces[offset + i] = bundled;
                return bundled;
            }
        }
        Typeface result;
        if (i == 2) {
            result = base;
        } else if (base == Typeface.DEFAULT || base == Typeface.SANS_SERIF) {
            result = Typeface.create(sans[i], i == 4 ? Typeface.BOLD : Typeface.NORMAL);
        } else {
            result = Compat.typefaceForWeight(base, i);
        }
        faces[offset + i] = result;
        return result;
    }

    /** Zero-allocation spaced text measurement (API 1 native, replaces API 21 Paint.setLetterSpacing). */
    private float measureSpaced(String text, int spacing) {
        int len = text.length();
        if (spacing == 0 || len <= 1) return paint.measureText(text);
        float extra = paint.getTextSize() * (spacing / 100f);
        float total = 0f;
        int idx = 0;
        boolean first = true;
        while (idx < len) {
            int next = idx + Character.charCount(text.codePointAt(idx));
            if (!first) total += extra;
            total += paint.measureText(text, idx, next);
            first = false;
            idx = next;
        }
        return total > 0f ? total : 0f;
    }

    /** Zero-allocation spaced text drawing respecting current Paint.Align (API 1 native). */
    private void drawSpaced(Canvas c, String text, float x, float y, int spacing) {
        int len = text.length();
        if (spacing == 0 || len <= 1) {
            c.drawText(text, x, y, paint);
            return;
        }
        float extra = paint.getTextSize() * (spacing / 100f);
        float totalW = measureSpaced(text, spacing);
        Paint.Align prevAlign = paint.getTextAlign();
        float curX;
        if (prevAlign == Paint.Align.CENTER) {
            curX = x - totalW * 0.5f;
        } else if (prevAlign == Paint.Align.RIGHT) {
            curX = x - totalW;
        } else {
            curX = x;
        }
        paint.setTextAlign(Paint.Align.LEFT);
        int idx = 0;
        while (idx < len) {
            int next = idx + Character.charCount(text.codePointAt(idx));
            c.drawText(text, idx, next, curX, y, paint);
            curX += paint.measureText(text, idx, next) + extra;
            idx = next;
        }
        paint.setTextAlign(prevAlign);
    }

    public void measure(float w, float h) {
        content.set(
            w * padding[0] / 1000f,
            h * padding[1] / 1000f,
            w * (1000 - padding[2]) / 1000f,
            h * (1000 - padding[3]) / 1000f
        );
    }

    /** Ring / ring+label representation of a brightness, volume or battery metric. */
    private void drawMetricRing(Canvas c, Block b, float cell, float sx, float sy,
                                int ink, int accent, Typeface font) {
        int display = b.metricDisplay;
        float diameter = Math.max(6f, b.size * 0.1f * cell * 2f);
        float capW = Math.max(6f, Math.min(content.width(), b.widthLimit * sx));
        float d = Math.max(6f, Math.min(diameter, Math.min(capW, content.height() * (display == 2 ? 0.74f : 1f))));
        float labelSize = Math.max(8f, d * 0.21f);
        float totalW = d;
        float totalH = display == 2 ? d + labelSize * 1.55f : d;
        float x = content.left + (b.x + b.fineX / 100f) * sx;
        float y = content.top + (b.y + b.fineY / 100f) * sy;
        float left = Compat.clamp(x - totalW * (b.align / 2f), content.left, Math.max(content.left, content.right - totalW));
        float top = Compat.clamp(y - totalH / 2f, content.top, Math.max(content.top, content.bottom - totalH));
        b.bounds.set(left, top, left + totalW, top + totalH);
        int state = c.save();
        c.translate(b.bounds.centerX(), b.bounds.centerY());
        int turn = b.direction >= 2 ? b.direction - 1 : 0;
        if (turn != 0) c.rotate(turn * 90f);
        float cx = 0f;
        float cy = display == 2 ? -(totalH - d) * 0.5f : 0f;
        float stroke = Math.min(d * 0.45f, Math.max(1.5f, (d * 0.5f) * b.ringWidth / 100f));
        ringBox.set(
            cx - d * 0.5f + stroke * 0.5f,
            cy - d * 0.5f + stroke * 0.5f,
            cx + d * 0.5f - stroke * 0.5f,
            cy + d * 0.5f - stroke * 0.5f
        );
        paint.setTypeface(face(b, font));
        paint.setColor(b.accent ? accent : ink);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(stroke);
        paint.setAlpha((int) (255f * b.opacity / 100f * 0.26f));
        c.drawArc(ringBox, -90f, 360f, false, paint);
        paint.setAlpha((int) (255f * b.opacity / 100f));
        float sweep = Math.min(359.9f, 360f * Compat.clamp(b.getMetricValue(), 0, 100) / 100f);
        if (sweep > 0f) c.drawArc(ringBox, -90f, sweep, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setTextAlign(Paint.Align.CENTER);
        String value = b.getMetricPercentText();
        paint.setTextSize(Math.max(9f, d * 0.32f));
        float inner = Math.max(4f, d - stroke * 2f - 2f);
        float measured = measureSpaced(value, b.spacing);
        if (measured > inner && measured > 0f) paint.setTextSize(paint.getTextSize() * (inner / measured));
        paint.getFontMetrics(fm);
        drawSpaced(c, value, cx, cy - (fm.ascent + fm.descent) * 0.5f, b.spacing);
        if (display == 2) {
            String label = b.getFirst();
            if (label.length() > 0) {
                paint.setTextSize(labelSize);
                float labelWidth = paint.measureText(label);
                if (labelWidth > totalW && labelWidth > 0f) {
                    paint.setTextSize(paint.getTextSize() * (totalW / labelWidth));
                }
                paint.setAlpha((int) (255f * b.opacity / 100f * 0.82f));
                paint.getFontMetrics(fm);
                float labelCenter = (d * 0.5f + totalH * 0.5f) * 0.5f;
                c.drawText(label, cx, labelCenter - (fm.ascent + fm.descent) * 0.5f, paint);
            }
        }
        paint.setAlpha(255);
        c.restoreToCount(state);
    }

    public void draw(Canvas c, float w, float h, int ink, int accent, Typeface font) {
        if (w <= 0f || h <= 0f) return;
        measure(w, h);
        float sx = content.width() / gx;
        float sy = content.height() / gy;
        float cell = Math.min(sx, sy);
        int saved = c.save();
        c.clipRect(content);
        paint.setStyle(Paint.Style.FILL);
        int nBlocks = blocks.size();
        for (int i = 0; i < nBlocks; i++) {
            Block b = blocks.get(i);
            if (!b.visible || b.lines.isEmpty()) {
                b.bounds.setEmpty();
                continue;
            }
            paint.setTypeface(face(b, font));
            Compat.syncTextLocale(paint, b.getDisplayLocale());
            boolean square = b.isSquare();
            paint.setTextSize(b.size * 0.1f * cell * (square ? (float) b.yearSide / defaultSide : 1f));
            paint.setTextAlign(align[b.align]);
            paint.setColor(b.accent ? accent : ink);
            paint.setAlpha(paint.getAlpha() * b.opacity / 100);
            int turn = b.direction >= 2 ? b.direction - 1 : 0;
            boolean odd = (turn % 2) == 1;
            if (b.metric > 0 && b.metricDisplay > 0) {
                drawMetricRing(c, b, cell, sx, sy, ink, accent, font);
                continue;
            }
            float side = b.yearSide * cell;
            float limitWidth = odd ? content.height() : content.width();
            float limitHeight = odd ? content.width() : content.height();
            float cap = square ? side * 0.96f : Math.min(limitWidth, b.widthLimit * (odd ? sy : sx));
            int lineCount = b.lines.size();
            float lineStep = square ? side / lineCount : paint.getTextSize();
            float line = lineStep * b.leading / 100f;
            int count = lineCount - 1;
            float width = 0f;
            for (int j = 0; j < lineCount; j++) {
                width = Math.max(width, measureSpaced(b.lines.get(j), b.spacing));
            }
            float ascentDescent = paint.descent() - paint.ascent();
            float height = ascentDescent + line * count;
            float capHeight = square ? side : limitHeight;
            if (square && count > 0) line = Math.min(line, side * 0.86f / count);
            float fitHeight = square
                ? (capHeight - line * count) / Math.max(ascentDescent, 0.001f)
                : capHeight / Math.max(height, 0.001f);
            float fit = Math.min(1f, Math.min(cap / Math.max(width, 0.001f), fitHeight));
            paint.setTextSize(paint.getTextSize() * fit);
            if (!square) line *= fit;
            float bw = square ? side : (odd ? height : width) * fit;
            float bh = square ? side : (odd ? width : height) * fit;
            float x = content.left + (b.x + b.fineX / 100f) * sx;
            float y = content.top + (b.y + b.fineY / 100f) * sy;
            float left = Compat.clamp(
                x - bw * (square ? 0.5f : b.align / 2f),
                content.left,
                Math.max(content.left, content.right - bw)
            );
            float top = Compat.clamp(
                y - bh / 2f,
                content.top,
                Math.max(content.top, content.bottom - bh)
            );
            b.bounds.set(left, top, left + bw, top + bh);
            int state = c.save();
            c.translate(b.bounds.centerX(), b.bounds.centerY());
            if (turn != 0) c.rotate(turn * 90f);
            float tx = (b.align - 1) * (square ? cap : width * fit) / 2f;
            float baseline = -(paint.ascent() + paint.descent() + line * count) * 0.5f;
            for (int j = 0; j < lineCount; j++) {
                drawSpaced(c, b.lines.get(j), tx, baseline + line * j, b.spacing);
            }
            c.restoreToCount(state);
        }
        c.restoreToCount(saved);
    }
}
