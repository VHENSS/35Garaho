package zes.grh.widget.calendar;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;
import zes.grh.core.Languages;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetParts;

public final class CalendarTile {
    public interface Renderer {
        void render(Canvas c, float w, float h, int cols, int rows, int ink, int accent,
                    Typeface font, CalendarStyle design, Month m, boolean sync);
    }

    private static final int RED = 0xffc85a5a;
    private static final String ELLIPSIS = "\u2026";
    private static final String CATEGORY_APP_CALENDAR = "android.intent.category.APP_CALENDAR";

    private final Activity a;
    private final SharedPreferences prefs;
    private final Locale locale;
    private final Runnable invalidate;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final CalendarLayout layout = new CalendarLayout();
    private final ContentResolver resolver;
    private final String empty;
    private final String missing;
    private final String prompt;
    private final String untitled;
    private final String allDay;

    private CalendarStyle style;
    private String lastLang = null;
    private Month month;
    private Agenda agenda = new Agenda();
    private boolean enabled = false;
    private boolean allowed = false;
    private boolean listening = false;
    private AsyncPool.Task queryTask = null;
    private long lastPoll = 0L;

    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            if (listening) query();
        }
    };

    private final Renderer previewRenderer = new Renderer() {
        @Override
        public void render(Canvas c, float w, float h, int cols, int rows, int ink, int accent,
                           Typeface font, CalendarStyle design, Month m, boolean sync) {
            CalendarTile.this.render(c, w, h, cols, rows, ink, accent, font, design, m, sync);
        }
    };

    public CalendarTile(Activity a, SharedPreferences prefs, Locale locale, Runnable invalidate) {
        this.a = a;
        this.prefs = prefs;
        this.locale = locale != null ? locale : Locale.getDefault();
        this.invalidate = invalidate;
        this.resolver = a.getContentResolver();
        this.empty = a.getString(R.string.widget_agenda_none);
        this.missing = a.getString(R.string.widget_agenda_missing);
        this.prompt = a.getString(R.string.widget_agenda_permission);
        this.untitled = a.getString(R.string.widget_agenda_untitled);
        this.allDay = a.getString(R.string.widget_agenda_day);
        this.style = CalendarStyle.read(prefs);
        this.month = newMonth();
    }

    private Month newMonth() {
        String rawTag = prefs.getString(Languages.CALENDAR_KEY, "");
        String tag = rawTag != null ? rawTag.trim() : "";
        lastLang = tag;
        String rawHolidays = prefs.getString("widgets.holidays", "");
        Set<String> holidaySet = new HashSet<String>();
        if (rawHolidays != null && rawHolidays.length() > 0) {
            String[] split = rawHolidays.split(" ");
            for (int i = 0; i < split.length; i++) {
                holidaySet.add(split[i]);
            }
        }
        return new Month(
            System.currentTimeMillis(),
            prefs.getBoolean("widgets.monday", false),
            holidaySet,
            calendarLocale()
        );
    }

    /** The calendar can use its own language, independent from the launcher language. */
    private Locale calendarLocale() {
        String rawTag = prefs.getString(Languages.CALENDAR_KEY, "");
        String tag = rawTag != null ? rawTag.trim() : "";
        if (tag.length() == 0) return locale;
        Locale parsed = Compat.parseLocaleTag(tag);
        return (parsed != null && parsed.getLanguage().length() > 0) ? parsed : locale;
    }

    public void start() {
        stop();
        style = CalendarStyle.read(prefs);
        enabled = prefs.getBoolean("widgets.agenda", false);
        allowed = a.checkPermission(Manifest.permission.READ_CALENDAR, Process.myPid(), Process.myUid())
            == PackageManager.PERMISSION_GRANTED;
        month = newMonth();
        if (enabled && allowed) {
            listening = CalendarLegacyBridge.registerObserver(resolver, observer);
            query();
        } else {
            agenda = new Agenda();
        }
        if (invalidate != null) invalidate.run();
    }

    public void stop() {
        if (queryTask != null) {
            queryTask.cancel();
            queryTask = null;
        }
        if (listening) {
            listening = false;
            try {
                resolver.unregisterContentObserver(observer);
            } catch (Throwable ignored) {}
        }
    }

    public void tick(long now) {
        if (now < month.starts[month.today - 1] || now >= month.starts[month.today]) {
            start();
        } else if (enabled && allowed) {
            boolean needRefresh = (now - lastPoll >= 900000L);
            if (!needRefresh) {
                for (int i = 0; i < agenda.events.size(); i++) {
                    long end = agenda.events.get(i).end;
                    if (end >= lastPoll + 1L && end <= now) {
                        needRefresh = true;
                        break;
                    }
                }
            }
            if (needRefresh) query();
        }
    }

    private void query() {
        if (queryTask != null) queryTask.cancel();
        final Month current = month;
        final long now = System.currentTimeMillis();
        lastPoll = now;
        queryTask = AsyncPool.ioToMain(
            new AsyncPool.Producer<Agenda>() {
                @Override
                public Agenda run() {
                    try {
                        return current.query(resolver, now, untitled, allDay);
                    } catch (RuntimeException e) {
                        return new Agenda(true);
                    }
                }
            },
            new AsyncPool.Consumer<Agenda>() {
                @Override
                public void accept(Agenda result) {
                    agenda = result != null ? result : new Agenda(true);
                    if (invalidate != null) invalidate.run();
                }
            }
        );
    }

    public void request() {
        if (Build.VERSION.SDK_INT >= 23 && !allowed) {
            try {
                Method m = Activity.class.getMethod("requestPermissions", String[].class, int.class);
                m.invoke(a, new String[]{Manifest.permission.READ_CALENDAR}, Integer.valueOf(502));
            } catch (Throwable ignored) {}
        }
    }

    public void settings() {
        new CalendarSettings(a, prefs, calendarLocale(), previewRenderer).show(new Runnable() {
            @Override
            public void run() {
                start();
                if (enabled && !allowed) request();
            }
        });
    }

    public void permissionResult() {
        start();
        if (!allowed) Toast.makeText(a, R.string.widget_agenda_denied, Toast.LENGTH_LONG).show();
    }

    private void label(Canvas c, String str, float x, float y, float size,
                       float width, int color, Paint.Align align, Typeface face) {
        paint.setTypeface(face);
        paint.setColor(color);
        paint.setTextAlign(align);
        paint.setTextSize(size);
        float measured = paint.measureText(str);
        if (measured > width && measured > 0f) paint.setTextSize(size * (width / measured));
        c.drawText(str, x, y - (paint.ascent() + paint.descent()) * 0.5f, paint);
    }

    private float blockTargetX(int align, float w) {
        if (align == 1) return w * 0.25f;
        if (align == 3) return w * 0.75f;
        return w * 0.5f;
    }

    public void draw(Canvas c, float w, float h, int cols, int rows, int ink, int accent, Typeface font) {
        String rawLang = prefs.getString(Languages.CALENDAR_KEY, "");
        String lang = rawLang != null ? rawLang.trim() : "";
        if (!lang.equals(lastLang)) {
            month = newMonth();
            if (enabled && allowed) {
                query();
            }
        }
        render(c, w, h, cols, rows, ink, accent, font, style, month, enabled);
    }

    public void render(Canvas c, float w, float h, int cols, int rows, int ink, int accent,
                       Typeface font, CalendarStyle design, Month m, boolean sync) {
        if (w <= 0f || h <= 0f) return;
        layout.arrange(design, cols, rows, sync);
        float gw = w * layout.width;
        // A 4x2 tile is wide and short: scale the grid type from its width, not its height.
        float size = layout.wide ? gw : Math.min(gw, h);
        Typeface titleFont = WidgetFonts.resolve(prefs, "calendar", "title", font);
        Typeface weekdayFont = WidgetFonts.resolve(prefs, "calendar", "weekday", font);
        Typeface dayFont = WidgetFonts.resolve(prefs, "calendar", "day", font);
        Typeface agendaFont = WidgetFonts.resolve(prefs, "calendar", "agenda", font);
        paint.setTypeface(titleFont);
        paint.setStyle(Paint.Style.FILL);
        String heading = m.heading(design);
        if (heading.length() > 0) {
            float left = layout.titleLeft * w;
            float range = layout.titleWidth * w;
            float capacity = (layout.titleBottom - layout.titleTop) * h;
            paint.setTextSize(Math.min(Math.min(w, h), Math.max(gw, range)) * layout.titleScale);
            float scale = Math.min(1f, Math.min(
                range / Math.max(0.01f, paint.measureText(heading)),
                capacity / Math.max(0.01f, paint.descent() - paint.ascent())
            ));
            paint.setTextSize(paint.getTextSize() * scale);
            float half = paint.measureText(heading) * 0.5f;
            float rise = (paint.descent() - paint.ascent()) * 0.5f;
            int titleAlignOverride = WidgetParts.align(prefs, "calendar", "title");
            int titleAlign = titleAlignOverride == 0 ? design.align : titleAlignOverride - 1;
            float anchor = left + half + (range - 2f * half) * titleAlign / 2f;
            float x = layout.move(anchor, left + half, left + range - half, design.x);
            float y = layout.move(layout.titleY * h, layout.titleTop * h + rise, layout.titleBottom * h - rise, design.y);
            if (WidgetParts.begin(c, prefs, "calendar", "title", x, y, w, h)) {
                label(c, heading, x, y, paint.getTextSize(), range, ink, Paint.Align.CENTER, titleFont);
                c.restore();
            }
        }
        if (layout.grid) {
            float x0 = w * layout.left;
            float cell = gw / 7f;
            float gridTop = WidgetParts.isVisible(prefs, "calendar", "weekday")
                ? layout.top
                : Math.max(0.054f, layout.top - 0.078f);
            float line = h * (layout.bottom - gridTop) / m.lines;
            float radius = Math.min(line, cell) * 0.45f;
            float weekdaySize = layout.wide ? Math.min(size * 0.057f, line * 0.55f) : size * 0.057f;
            paint.setTypeface(weekdayFont);
            float weekdayAnchor = x0 + 3.5f * cell;
            int weekdayAlign = WidgetParts.align(prefs, "calendar", "weekday");
            float weekdayTarget = weekdayAlign == 0 ? weekdayAnchor : blockTargetX(weekdayAlign, w);
            if (WidgetParts.begin(c, prefs, "calendar", "weekday", weekdayTarget, h * layout.weekdays, w, h)) {
                if (weekdayAlign != 0) c.translate(weekdayTarget - weekdayAnchor, 0f);
                for (int i = 0; i < 7; i++) {
                    label(c, m.weekdays[i], x0 + (i + 0.5f) * cell, h * layout.weekdays, weekdaySize,
                        cell * 0.91f, m.restColumn(i) ? RED : ink, Paint.Align.CENTER, weekdayFont);
                }
                c.restore();
            }
            paint.setTypeface(dayFont);
            float dayAnchor = x0 + 3.5f * cell;
            float dayCenter = h * gridTop + m.lines * 0.5f * line;
            int dayAlign = WidgetParts.align(prefs, "calendar", "day");
            float dayTarget = dayAlign == 0 ? dayAnchor : blockTargetX(dayAlign, w);
            float rowFactor = WidgetParts.line(prefs, "calendar", "day") / 100f;
            if (WidgetParts.begin(c, prefs, "calendar", "day", dayTarget, dayCenter, w, h)) {
                if (dayAlign != 0) c.translate(dayTarget - dayAnchor, 0f);
                float dayFontSize = Math.min(size * 0.068f, line * 0.61f);
                float dotRadius = radius * (layout.wide ? 0.14f : 0.097f);
                for (int day = 0; day < m.count; day++) {
                    int index = day + m.leading;
                    float x = x0 + (index % 7 + 0.5f) * cell;
                    int row = index / 7;
                    float y = dayCenter + (row + 0.5f - m.lines * 0.5f) * line * rowFactor;
                    boolean today = (day + 1 == m.today);
                    if (today) {
                        paint.setColor(accent);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(radius * 0.092f);
                        c.drawCircle(x, y, radius, paint);
                        paint.setStyle(Paint.Style.FILL);
                    }
                    int color = m.red[day] ? RED : ink;
                    label(c, m.dates[day], x, y, dayFontSize, cell * 0.83f, color, Paint.Align.CENTER, dayFont);
                    if (sync && agenda.days[day]) {
                        paint.setColor(accent);
                        c.drawCircle(x, y + radius * 0.86f, dotRadius, paint);
                    }
                }
                c.restore();
            }
        }
        if (!layout.list) return;
        float agendaLine = WidgetParts.line(prefs, "calendar", "agenda") / 100f;
        float agendaCenterY;
        if (agenda.events.isEmpty()) {
            agendaCenterY = layout.listMessageY;
        } else {
            int rowsShown = Math.max(1, Math.min(agenda.events.size(), layout.listCount));
            agendaCenterY = layout.listTop + rowsShown * layout.listStep * 0.5f;
        }
        float agendaAnchor = w * (layout.listLeft + layout.listWidth * 0.5f);
        int agendaAlign = WidgetParts.align(prefs, "calendar", "agenda");
        float agendaTarget = agendaAlign == 0 ? agendaAnchor : blockTargetX(agendaAlign, w);
        if (WidgetParts.begin(c, prefs, "calendar", "agenda", agendaTarget, h * agendaCenterY, w, h)) {
            if (agendaAlign != 0) c.translate(agendaTarget - agendaAnchor, 0f);
            renderAgenda(c, w, h, ink, accent, size, agendaFont, agendaLine);
            c.restore();
        }
    }

    /** Agenda rows: the 4x4 bottom list or the whole 4x2 tile in agenda-only mode. */
    private void renderAgenda(Canvas c, float w, float h, int ink, int accent, float size,
                              Typeface face, float lineFactor) {
        paint.setTypeface(face);
        float left = w * layout.listLeft;
        float width = w * layout.listWidth;
        // Width-relative type scale keeps the short 4x2 agenda-only tile legible.
        float base = layout.agendaOnly ? w * 1.2f : size;
        if (agenda.events.isEmpty()) {
            String message;
            if (!allowed) message = prompt;
            else if (agenda.missing) message = missing;
            else message = empty;
            if (layout.agendaOnly) {
                label(c, message, left + width / 2f, h * layout.listMessageY, w * 0.062f, width, ink,
                    Paint.Align.CENTER, face);
            } else {
                label(c, message, left, h * layout.listMessageY, size * 0.05f, width, ink,
                    Paint.Align.LEFT, face);
            }
            return;
        }
        int shownCount = Math.min(agenda.events.size(), layout.listCount);
        int rows = Math.max(1, shownCount);
        float mid = layout.listTop + rows * layout.listStep * 0.5f;
        for (int i = 0; i < shownCount; i++) {
            Entry event = agenda.events.get(i);
            float center = h * (mid + (i + 0.5f - rows * 0.5f) * layout.listStep * lineFactor);
            paint.setColor(accent);
            c.drawCircle(left + base * 0.014f, center, base * 0.011f, paint);
            float x = left + base * 0.044f;
            float timeWidth = width * (event.time.length() > 6 ? 0.35f : 0.205f);
            label(c, event.time, x, center, base * 0.05f, timeWidth, ink, Paint.Align.LEFT, face);
            float titleX = x + timeWidth + width * 0.025f;
            paint.setTextSize(base * 0.05f);
            float avail = left + width - titleX;
            float y = center - (paint.descent() + paint.ascent()) * 0.5f;
            if (paint.measureText(event.title) <= avail) {
                c.drawText(event.title, titleX, y, paint);
            } else {
                float ellipsisW = paint.measureText(ELLIPSIS);
                int n = paint.breakText(event.title, true, Math.max(0f, avail - ellipsisW), null);
                c.drawText(event.title, 0, n, titleX, y, paint);
                c.drawText(ELLIPSIS, titleX + paint.measureText(event.title, 0, n), y, paint);
            }
        }
    }

    public void click(float x, float y, int cols, int rows) {
        layout.arrange(style, cols, rows, enabled);
        boolean inList = layout.inList(x, y);
        if (inList && !allowed) {
            request();
            return;
        }
        Entry event = null;
        if (inList) {
            int idx = layout.eventAt(x, y);
            if (idx >= 0 && idx < agenda.events.size()) event = agenda.events.get(idx);
        }
        if (event != null && CalendarLegacyBridge.openEvent(a, event)) return;
        int day = layout.dayAt(x, y, month);
        long time = day >= 0 ? month.starts[day] : (event != null ? event.begin : System.currentTimeMillis());
        if (CalendarLegacyBridge.openTime(a, time)) return;
        if (openCalendarApp()) return;
        Toast.makeText(a, missing, Toast.LENGTH_SHORT).show();
    }

    private boolean openCalendarApp() {
        try {
            Intent intent = Compat.makeMainSelectorActivity(Intent.ACTION_MAIN, CATEGORY_APP_CALENDAR);
            if (intent == null) intent = new Intent(Intent.ACTION_MAIN).addCategory(CATEGORY_APP_CALENDAR);
            a.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Legacy Calendar provider access for Android 1.6-2.3. Uses only content:// URIs
     * (com.android.calendar on 2.2-2.3, calendar on 1.6-2.1) and plain intent extras; no
     * android.provider.CalendarContract type or constant is referenced anywhere.
     */
    private static final class CalendarLegacyBridge {
        private static final String[] AUTHORITIES = new String[]{ "com.android.calendar", "calendar" };

        static boolean registerObserver(ContentResolver resolver, ContentObserver observer) {
            if (resolver == null || observer == null) return false;
            boolean registered = false;
            for (int i = 0; i < AUTHORITIES.length; i++) {
                try {
                    resolver.registerContentObserver(
                        Uri.parse("content://" + AUTHORITIES[i] + "/events"), true, observer);
                    registered = true;
                } catch (Throwable ignored) {}
            }
            return registered;
        }

        static boolean openEvent(Activity a, Entry event) {
            if (a == null || event == null) return false;
            for (int i = 0; i < AUTHORITIES.length; i++) {
                try {
                    Uri uri = ContentUris.withAppendedId(
                        Uri.parse("content://" + AUTHORITIES[i] + "/events"), event.id);
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri)
                        .putExtra("beginTime", event.begin)
                        .putExtra("endTime", event.end);
                    a.startActivity(intent);
                    return true;
                } catch (Throwable ignored) {}
            }
            return false;
        }

        static boolean openTime(Activity a, long time) {
            if (a == null) return false;
            for (int i = 0; i < AUTHORITIES.length; i++) {
                try {
                    Uri uri = Uri.parse("content://" + AUTHORITIES[i] + "/time/" + time);
                    a.startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    return true;
                } catch (Throwable ignored) {}
            }
            return false;
        }
    }
}
