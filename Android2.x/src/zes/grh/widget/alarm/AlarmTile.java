package zes.grh.widget.alarm;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.widget.Toast;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetGrid;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetParts;
import zes.grh.widget.WidgetSize;

public final class AlarmTile {
    /** Same action string as AlarmClock.ACTION_SHOW_ALARMS (API 19) and ACTION_SET_ALARM (API 9). */
    private static final String ACTION_SHOW_ALARMS = "android.intent.action.SHOW_ALARMS";
    private static final String ACTION_SET_ALARM = "android.intent.action.SET_ALARM";

    private final Activity a;
    private final SharedPreferences prefs;
    private final Locale locale;
    private final Runnable invalidate;
    private final Drawable bell;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final WidgetGrid grid = new WidgetGrid();
    private final String none;

    private AsyncPool.Task task = null;
    private boolean refreshing = false;
    private boolean hasAlarm = false;
    private long triggerMillis = -1L;
    private String time = "";
    private String weekday = "";
    private String left = "";
    private long minutes = -1L;
    private int tint = 0;
    private boolean hasTint = false;
    private float tileW = 0f;
    private float tileH = 0f;

    public AlarmTile(Activity a, SharedPreferences prefs, Locale locale, Runnable invalidate) {
        this.a = a;
        this.prefs = prefs;
        this.locale = locale != null ? locale : Locale.getDefault();
        this.invalidate = invalidate;
        Drawable d = Compat.getDrawable(a, R.drawable.ic_alarm);
        this.bell = d != null ? d.mutate() : null;
        this.none = a.getString(R.string.widget_alarm_empty);
    }

    public void refresh() {
        if (task != null) task.cancel();
        refreshing = true;
        task = AsyncPool.ioToMain(
            new AsyncPool.Producer<String>() {
                @Override
                public String run() {
                    return Compat.getNextAlarmText(a);
                }
            },
            new AsyncPool.Consumer<String>() {
                @Override
                public void accept(String raw) {
                    refreshing = false;
                    applyAlarmText(raw);
                    if (invalidate != null) invalidate.run();
                }
            }
        );
    }

    public void stop() {
        refreshing = false;
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void applyAlarmText(String raw) {
        if (raw == null || raw.trim().length() == 0) {
            hasAlarm = false;
            triggerMillis = -1L;
            time = "";
            weekday = "";
            left = "";
            minutes = -1L;
            return;
        }
        String trimmed = raw.trim();
        hasAlarm = true;
        triggerMillis = -1L;
        time = trimmed;
        weekday = "";
        left = "";
        minutes = -1L;

        // Parse standard NEXT_ALARM_FORMATTED forms like "Mon 07:30", "Tue 7:30 AM", "周一 07:30", etc.
        int colon = trimmed.indexOf(':');
        if (colon <= 0 || colon + 2 >= trimmed.length()) return;
        int mStart = colon + 1;
        if (!isDigit(trimmed.charAt(mStart)) || !isDigit(trimmed.charAt(mStart + 1))) return;
        int minute = (trimmed.charAt(mStart) - '0') * 10 + (trimmed.charAt(mStart + 1) - '0');
        if (minute < 0 || minute > 59) return;
        int hStart = colon - 1;
        if (!isDigit(trimmed.charAt(hStart))) return;
        if (hStart > 0 && isDigit(trimmed.charAt(hStart - 1))) hStart--;
        int hour = 0;
        for (int i = hStart; i < colon; i++) {
            hour = hour * 10 + (trimmed.charAt(i) - '0');
        }
        if (hour < 0 || hour > 23) return;

        // Detect AM/PM markers around the time token.
        String lower = trimmed.toLowerCase(Locale.US);
        boolean isPm = lower.contains("pm") || trimmed.contains("\u4e0b\u5348")
            || trimmed.contains("\u5348\u5f8c") || trimmed.contains("\uc624\ud6c4");
        boolean isAm = !isPm && (lower.contains("am") || trimmed.contains("\u4e0a\u5348")
            || trimmed.contains("\u5348\u524d") || trimmed.contains("\uc624\uc804"));
        if (isPm && hour < 12) hour += 12;
        if (isAm && hour == 12) hour = 0;

        String timePart = trimmed.substring(hStart, mStart + 2);
        String rem = (trimmed.substring(0, hStart) + " " + trimmed.substring(mStart + 2)).trim();
        rem = stripAmPm(rem);

        long now = System.currentTimeMillis();
        int targetDow = parseWeekday(rem);
        if (targetDow > 0 || rem.length() == 0) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(now);
            cal.set(Calendar.HOUR_OF_DAY, hour);
            cal.set(Calendar.MINUTE, minute);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (targetDow > 0) {
                for (int d = 0; d < 8; d++) {
                    if (cal.get(Calendar.DAY_OF_WEEK) == targetDow && cal.getTimeInMillis() > now) break;
                    cal.add(Calendar.DAY_OF_MONTH, 1);
                }
            } else if (cal.getTimeInMillis() <= now) {
                cal.add(Calendar.DAY_OF_MONTH, 1);
            }
            triggerMillis = cal.getTimeInMillis();
            Date value = new Date(triggerMillis);
            time = new SimpleDateFormat("HH:mm", locale).format(value);
            weekday = new SimpleDateFormat("EEEE", locale).format(value);
            minutes = -1L;
            tick(now);
        } else {
            time = formatTwoDigits(hour) + ":" + formatTwoDigits(minute);
            weekday = rem.length() > 0 ? rem : timePart;
        }
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static String formatTwoDigits(int v) {
        return v < 10 ? ("0" + v) : Integer.toString(v);
    }

    private static String stripAmPm(String s) {
        String out = s;
        String[] markers = new String[]{
            "AM", "PM", "am", "pm", "a.m.", "p.m.", "A.M.", "P.M.",
            "\u4e0a\u5348", "\u4e0b\u5348", "\u5348\u524d", "\u5348\u5f8c", "\uc624\uc804", "\uc624\ud6c4"
        };
        for (int i = 0; i < markers.length; i++) {
            out = out.replace(markers[i], "");
        }
        out = out.trim();
        while (out.length() > 0) {
            char last = out.charAt(out.length() - 1);
            if (last == ',' || last == '.' || last == '\u3001' || last == '\uff0c') {
                out = out.substring(0, out.length() - 1).trim();
            } else {
                break;
            }
        }
        return out;
    }

    private int parseWeekday(String token) {
        if (token == null || token.length() == 0) return -1;
        String clean = token.trim();
        int match = matchWeekdayInLocale(clean, locale);
        if (match > 0) return match;
        return matchWeekdayInLocale(clean, Locale.US);
    }

    private static int matchWeekdayInLocale(String token, Locale loc) {
        DateFormatSymbols sym = new DateFormatSymbols(loc);
        String tLower = token.toLowerCase(loc);
        String[] shorts = sym.getShortWeekdays();
        String[] longs = sym.getWeekdays();
        for (int dow = Calendar.SUNDAY; dow <= Calendar.SATURDAY; dow++) {
            if (matchesDayName(tLower, shorts, dow, loc) || matchesDayName(tLower, longs, dow, loc)) {
                return dow;
            }
        }
        return -1;
    }

    private static boolean matchesDayName(String tokenLower, String[] names, int dow, Locale loc) {
        if (names == null || dow >= names.length || names[dow] == null) return false;
        String candidate = names[dow].trim().toLowerCase(loc);
        if (candidate.length() == 0) return false;
        if (candidate.equals(tokenLower)) return true;
        if (candidate.endsWith(".") && candidate.substring(0, candidate.length() - 1).equals(tokenLower)) {
            return true;
        }
        return false;
    }

    public void tick(long now) {
        if (!hasAlarm || triggerMillis <= 0L) return;
        long ms = triggerMillis - now;
        long total = (Math.max(0L, ms) + 59999L) / 60000L;
        if (total == minutes) return;
        minutes = total;
        ArrayList<String> parts = new ArrayList<String>(3);
        if (total >= 1440L) parts.add(a.getString(R.string.widget_alarm_d, total / 1440L));
        if ((total / 60L) % 24L > 0L) parts.add(a.getString(R.string.widget_alarm_h, (total / 60L) % 24L));
        if (total % 60L > 0L || parts.isEmpty()) parts.add(a.getString(R.string.widget_alarm_m, total % 60L));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(parts.get(i));
        }
        left = a.getString(R.string.widget_alarm_remaining, sb.toString());
        if (ms <= 0L && !refreshing) refresh();
    }

    public void click() {
        try {
            a.startActivity(new Intent(ACTION_SHOW_ALARMS));
            return;
        } catch (Throwable ignored) {}
        try {
            a.startActivity(new Intent(ACTION_SET_ALARM));
            return;
        } catch (Throwable ignored) {}
        Toast.makeText(a, R.string.widget_alarm_missing, Toast.LENGTH_SHORT).show();
    }

    public void settings() {
        if (Compat.isActivityGone(a)) return;
        new AlarmSettings(a, prefs, this, new Runnable() {
            @Override
            public void run() {
                if (invalidate != null) invalidate.run();
            }
        }).show();
    }

    /**
     * One text block with per-part visibility, scale, offset and optional horizontal
     * alignment. {@code preset} defines the original alignment; align=0 keeps it exactly.
     */
    private void partText(Canvas c, String text, float regionLeft, float regionRight, float centerY,
                          float size, Typeface face, String part, Paint.Align preset) {
        int mode = WidgetParts.align(prefs, "alarm", part);
        paint.setTypeface(face);
        Paint.Align chosenAlign;
        switch (mode) {
            case 1: chosenAlign = Paint.Align.LEFT; break;
            case 2: chosenAlign = Paint.Align.CENTER; break;
            case 3: chosenAlign = Paint.Align.RIGHT; break;
            default: chosenAlign = preset; break;
        }
        paint.setTextAlign(chosenAlign);
        // align=0 (or "left" on the already-left grid line) keeps the preset text
        // column. Centre/right override the whole tile so the part can really move
        // across the tile instead of only within its original preset box.
        boolean keepPreset = mode == 0 || (mode == 1 && preset == Paint.Align.LEFT);
        float l = keepPreset ? regionLeft : tileW * 0.06f;
        float r = keepPreset ? regionRight : tileW * 0.94f;
        float width = r - l;
        if (text == null || text.length() == 0 || width <= 0f) return;
        paint.setTextSize(size);
        float measured = paint.measureText(text);
        if (measured > width) paint.setTextSize(size * width / measured);
        float visible = paint.measureText(text);
        float drawX;
        if (chosenAlign == Paint.Align.LEFT) drawX = l;
        else if (chosenAlign == Paint.Align.RIGHT) drawX = r;
        else drawX = (l + r) * 0.5f;
        float anchorX;
        if (chosenAlign == Paint.Align.LEFT) anchorX = drawX + visible * 0.5f;
        else if (chosenAlign == Paint.Align.RIGHT) anchorX = drawX - visible * 0.5f;
        else anchorX = drawX;
        if (!WidgetParts.begin(c, prefs, "alarm", part, anchorX, centerY, tileW, tileH)) return;
        c.drawText(text, drawX, centerY - (paint.ascent() + paint.descent()) * 0.5f, paint);
        c.restore();
    }

    /** Preset left-aligned grid line; align override still works. */
    private void line(Canvas c, String text, float x, float centerY, float size, float width,
                      Typeface face, String part) {
        partText(c, text, x, x + width, centerY, size, face, part, Paint.Align.LEFT);
    }

    /** Preset centred stack line; align override still works. */
    private void centered(Canvas c, String text, float x, float centerY, float size, float width,
                          Typeface face, String part) {
        partText(c, text, x - width * 0.5f, x + width * 0.5f, centerY, size, face, part, Paint.Align.CENTER);
    }

    private void tintBell(int color) {
        if (bell == null) return;
        if (!hasTint || tint != color) {
            tint = color;
            hasTint = true;
            Compat.setTint(bell, color);
        }
    }

    private float alignedIconX(float x, float side) {
        switch (WidgetParts.align(prefs, "alarm", "icon")) {
            case 1: return tileW * 0.06f + side * 0.5f;
            case 2: return tileW * 0.5f;
            case 3: return tileW * 0.94f - side * 0.5f;
            default: return x;
        }
    }

    private float rowY(float previousDefault, float defaultY, float previousY, String part) {
        return previousY + (defaultY - previousDefault) * (WidgetParts.line(prefs, "alarm", part) / 100f);
    }

    private boolean shown(String part, boolean enabled, String text) {
        return enabled && text != null && text.length() > 0 && WidgetParts.isVisible(prefs, "alarm", part);
    }

    private void bellAt(Canvas c, float cx, float cy, float side, boolean accentOn, int ink, int accent) {
        if (bell == null) return;
        float ax = alignedIconX(cx, side);
        if (!WidgetParts.begin(c, prefs, "alarm", "icon", ax, cy, tileW, tileH)) return;
        tintBell(accentOn ? accent : ink);
        int radius = Math.max(1, Math.round(side / 2f));
        int x = Math.round(ax);
        int y = Math.round(cy);
        bell.setBounds(x - radius, y - radius, x + radius, y + radius);
        bell.draw(c);
        c.restore();
    }

    private void bellAt(Canvas c, int leftPx, int topPx, int side, boolean accentOn, int ink, int accent) {
        if (bell == null) return;
        float cx = alignedIconX(leftPx + side * 0.5f, (float) side);
        float cy = topPx + side * 0.5f;
        if (!WidgetParts.begin(c, prefs, "alarm", "icon", cx, cy, tileW, tileH)) return;
        tintBell(accentOn ? accent : ink);
        int l = Math.round(cx - side * 0.5f);
        bell.setBounds(l, topPx, l + side, topPx + side);
        bell.draw(c);
        c.restore();
    }

    /**
     * Left icon + right primary time in the shared {@link WidgetGrid} core row.
     * {@code cols}/{@code rows} describe the tile span so 4x4 and 2x2 never fall back to
     * the old centred layout; the actual geometry comes from the pixel size.
     * The layout preset is remembered per size (2x2, 4x2, 4x4).
     */
    public void draw(Canvas c, float w, float h, int cols, int rows, int ink, int accent, Typeface font) {
        if (w < 2f || h < 2f) return;
        WidgetSize size = WidgetSize.of(cols, rows);
        render(c, w, h, size, AlarmLayout.mode(prefs, size), AlarmStyle.weekday(prefs),
            AlarmStyle.countdown(prefs), AlarmStyle.accent(prefs), ink, accent, font);
    }

    /** Draft preview for the settings dialog; never persists a preset or touches the alarm task. */
    public void preview(Canvas c, float w, float h, WidgetSize size, WidgetLayoutMode mode,
                        boolean weekdayOn, boolean countdownOn, boolean accentOn,
                        int ink, int accent, Typeface font) {
        render(c, w, h, size, mode, weekdayOn, countdownOn, accentOn, ink, accent, font);
    }

    private void render(Canvas c, float w, float h, WidgetSize size, WidgetLayoutMode mode,
                        boolean weekdayOn, boolean countdownOn, boolean accentOn,
                        int ink, int accent, Typeface font) {
        if (w < 2f || h < 2f) return;
        Typeface timeFont = WidgetFonts.resolve(prefs, "alarm", "time", font);
        Typeface weekdayFont = WidgetFonts.resolve(prefs, "alarm", "weekday", font);
        Typeface countdownFont = WidgetFonts.resolve(prefs, "alarm", "countdown", font);
        tileW = w;
        tileH = h;
        paint.setColor(ink);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setAlpha(255);
        switch (mode) {
            case GRID:
                renderGrid(c, w, h, weekdayOn, countdownOn, accentOn, ink, accent,
                    timeFont, weekdayFont, countdownFont);
                break;
            case STACK:
                renderStack(c, w, h, size, weekdayOn, countdownOn, accentOn, ink, accent,
                    false, timeFont, weekdayFont, countdownFont);
                break;
            case MINIMAL:
                renderStack(c, w, h, size, weekdayOn, countdownOn, accentOn, ink, accent,
                    true, timeFont, weekdayFont, countdownFont);
                break;
        }
    }

    /** The default left-grid mode: the strict shared {@link WidgetGrid} alignment. */
    private void renderGrid(Canvas c, float w, float h, boolean weekdayOn, boolean countdownOn,
                            boolean accentOn, int ink, int accent,
                            Typeface timeFont, Typeface weekdayFont, Typeface countdownFont) {
        grid.measure(w, h);
        if (bell != null) bellAt(c, grid.iconLeft(), grid.iconTop(), grid.iconSide(), accentOn, ink, accent);
        if (!hasAlarm) {
            line(c, none, grid.textX, grid.coreY, grid.primary * 0.62f, grid.textW, timeFont, "time");
            return;
        }
        boolean showWeekday = shown("weekday", weekdayOn, weekday);
        boolean showCountdown = shown("countdown", countdownOn, left);
        float timeY = grid.coreY;
        line(c, time, grid.textX, timeY, grid.primary, grid.textW, timeFont, "time");
        if (showWeekday) {
            float wy = rowY(grid.coreY, grid.row2, timeY, "weekday");
            line(c, weekday, grid.textX, wy, grid.secondary, grid.textW, weekdayFont, "weekday");
            if (showCountdown) {
                float cy = rowY(grid.row2, grid.row3, wy, "countdown");
                line(c, left, grid.textX, cy, grid.tertiary, grid.textW, countdownFont, "countdown");
            }
        } else if (showCountdown) {
            float cy = rowY(grid.coreY, grid.row2, timeY, "countdown");
            line(c, left, grid.textX, cy, grid.tertiary, grid.textW, countdownFont, "countdown");
        }
    }

    /**
     * Centred presets. {@code minimal} keeps only the bell and the time; the full stack
     * adds the weekday/countdown rows and, on 4x4, spaces them around the centre.
     * All geometry is derived from the pixel box, so 2x2, 4x2 and 4x4 all fit.
     */
    private void renderStack(Canvas c, float w, float h, WidgetSize size, boolean weekdayOn,
                             boolean countdownOn, boolean accentOn, int ink, int accent, boolean minimal,
                             Typeface timeFont, Typeface weekdayFont, Typeface countdownFont) {
        boolean expanded = size == WidgetSize.X4X4;
        float cx = w * 0.5f;
        boolean hasWeekday = shown("weekday", weekdayOn, weekday);
        boolean hasCountdown = shown("countdown", countdownOn, left);
        if (!hasAlarm) {
            if (minimal && expanded) {
                bellAt(c, cx, h * 0.36f, w * 0.30f, accentOn, ink, accent);
                centered(c, none, cx, h * 0.64f, w * 0.11f, w * 0.86f, timeFont, "time");
            } else if (minimal) {
                bellAt(c, cx, h * 0.28f, Math.min(h * 0.34f, w * 0.24f), accentOn, ink, accent);
                centered(c, none, cx, h * 0.64f, Math.min(h * 0.32f, w * 0.16f), w * 0.86f, timeFont, "time");
            } else if (expanded) {
                bellAt(c, cx, h * 0.36f, w * 0.30f, accentOn, ink, accent);
                centered(c, none, cx, h * 0.63f, w * 0.11f, w * 0.86f, timeFont, "time");
            } else {
                bellAt(c, cx, h * 0.32f, Math.min(h * 0.34f, w * 0.24f), accentOn, ink, accent);
                centered(c, none, cx, h * 0.64f, Math.min(h * 0.30f, w * 0.15f), w * 0.86f, timeFont, "time");
            }
            return;
        }
        if (minimal) {
            if (expanded) {
                bellAt(c, cx, h * 0.34f, w * 0.32f, accentOn, ink, accent);
                centered(c, time, cx, h * 0.64f, w * 0.23f, w * 0.86f, timeFont, "time");
            } else {
                bellAt(c, cx, h * 0.28f, Math.min(h * 0.34f, w * 0.24f), accentOn, ink, accent);
                centered(c, time, cx, h * 0.64f, Math.min(h * 0.50f, w * 0.24f), w * 0.86f, timeFont, "time");
            }
            return;
        }
        if (expanded) {
            bellAt(c, cx, h * 0.285f, w * 0.255f, accentOn, ink, accent);
            float timeY = h * 0.485f;
            centered(c, time, cx, timeY, w * 0.205f, w * 0.86f, timeFont, "time");
            float weekdaySize = w * 0.068f;
            float countdownSize = w * 0.052f;
            if (hasWeekday) {
                float defaultWeekday = hasCountdown ? h * 0.655f : h * 0.70f;
                float wy = rowY(timeY, defaultWeekday, timeY, "weekday");
                centered(c, weekday, cx, wy, weekdaySize, w * 0.86f, weekdayFont, "weekday");
                if (hasCountdown) {
                    float cy = rowY(h * 0.655f, h * 0.74f, wy, "countdown");
                    centered(c, left, cx, cy, countdownSize, w * 0.86f, countdownFont, "countdown");
                }
            } else if (hasCountdown) {
                float cy = rowY(timeY, h * 0.70f, timeY, "countdown");
                centered(c, left, cx, cy, countdownSize, w * 0.86f, countdownFont, "countdown");
            }
            return;
        }
        bellAt(c, cx, h * 0.22f, Math.min(h * 0.30f, w * 0.22f), accentOn, ink, accent);
        float timeY = h * 0.53f;
        centered(c, time, cx, timeY, Math.min(h * 0.46f, w * 0.20f), w * 0.86f, timeFont, "time");
        float weekdaySize = Math.min(h * 0.15f, w * 0.078f);
        float countdownSize = Math.min(h * 0.11f, w * 0.060f);
        if (hasWeekday) {
            float defaultWeekday = hasCountdown ? h * 0.775f : h * 0.80f;
            float wy = rowY(timeY, defaultWeekday, timeY, "weekday");
            centered(c, weekday, cx, wy, weekdaySize, w * 0.88f, weekdayFont, "weekday");
            if (hasCountdown) {
                float cy = rowY(h * 0.775f, h * 0.93f, wy, "countdown");
                centered(c, left, cx, cy, countdownSize, w * 0.88f, countdownFont, "countdown");
            }
        } else if (hasCountdown) {
            float cy = rowY(timeY, h * 0.80f, timeY, "countdown");
            centered(c, left, cx, cy, countdownSize, w * 0.88f, countdownFont, "countdown");
        }
    }
}
