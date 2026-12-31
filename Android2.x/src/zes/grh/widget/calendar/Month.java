package zes.grh.widget.calendar;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/** Local midnight and UTC midnight differ for all-day events, including across DST. */
public final class Month {
    private final Locale locale;
    public final int today;
    public final int count;
    private final int first;
    public final String title;
    private final String monthOnly;
    private final String yearOnly;
    public final int leading;
    public final int lines;
    public final String[] weekdays = new String[7];
    public final boolean[] red;
    public final String[] dates;
    public final long[] starts;
    private final long[] utc;
    private final TimeZone zone;

    public Month(long now, boolean monday, Set<String> holidays, Locale locale) {
        this.locale = locale != null ? locale : Locale.getDefault();
        GregorianCalendar cal = new GregorianCalendar();
        cal.setTimeInMillis(now);
        this.today = cal.get(Calendar.DAY_OF_MONTH);
        this.count = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
        this.first = monday ? Calendar.MONDAY : Calendar.SUNDAY;
        String lang = this.locale.getLanguage();
        String header;
        String monthFmt;
        String yearFmt;
        if ("zh".equals(lang) || "ja".equals(lang)) {
            header = "yyyy\u5e74 M\u6708";
            monthFmt = "M\u6708";
            yearFmt = "yyyy\u5e74";
        } else if ("ko".equals(lang)) {
            header = "yyyy\ub144 M\uc6d4";
            monthFmt = "M\uc6d4";
            yearFmt = "yyyy\ub144";
        } else {
            header = "MMMM yyyy";
            monthFmt = "MMMM";
            yearFmt = "yyyy";
        }
        Date nowDate = cal.getTime();
        this.title = new SimpleDateFormat(header, this.locale).format(nowDate);
        this.monthOnly = new SimpleDateFormat(monthFmt, this.locale).format(nowDate);
        this.yearOnly = new SimpleDateFormat(yearFmt, this.locale).format(nowDate);

        this.red = new boolean[count];
        this.dates = new String[count];
        for (int i = 0; i < count; i++) {
            this.dates[i] = Integer.toString(i + 1);
        }
        this.starts = new long[count + 8];
        this.utc = new long[count + 8];
        this.zone = cal.getTimeZone();

        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        this.leading = (cal.get(Calendar.DAY_OF_WEEK) - first + 7) % 7;
        this.lines = (leading + count + 6) / 7;

        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        DateFormatSymbols symbols = new DateFormatSymbols(this.locale);
        String[] shortDays = symbols.getShortWeekdays();
        boolean cjk = "zh".equals(lang) || "ja".equals(lang) || "ko".equals(lang);
        for (int i = 0; i < 7; i++) {
            this.weekdays[i] = "";
        }
        for (int i = 0; i < starts.length; i++) {
            long instant = cal.getTimeInMillis();
            starts[i] = instant;
            utc[i] = instant + zone.getOffset(instant);
            int day = cal.get(Calendar.DAY_OF_WEEK);
            if (i < 7 && day >= 0 && day < shortDays.length) {
                // Full locale short forms; CJK calendars traditionally use the single character.
                String label = shortDays[day] != null ? shortDays[day].trim() : "";
                weekdays[(i + leading) % 7] = (cjk && label.length() > 0)
                    ? label.substring(label.length() - 1)
                    : label;
            }
            if (i < count) {
                String key = fmt.format(cal.getTime());
                red[i] = day == Calendar.SATURDAY || day == Calendar.SUNDAY
                    || (holidays != null && (holidays.contains(key)
                        || (key.length() >= 5 && holidays.contains(key.substring(5)))));
            }
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
    }

    public String heading(CalendarStyle style) {
        if (style.month && style.year) return title;
        if (style.month) return monthOnly;
        if (style.year) return yearOnly;
        return "";
    }

    public boolean restColumn(int i) {
        int d = (i + first - 1) % 7;
        return d == 0 || d == 6;
    }

    /**
     * Instances supplies expanded occurrences and the corresponding Events columns. Legacy2
     * always uses the pre-ICE-CREAM-SANDWICH calendar provider (content://com.android.calendar/
     * instances/when on 2.2-2.3, content://calendar/instances/when on 1.6-2.1); no
     * android.provider.CalendarContract type or constant is referenced anywhere.
     */
    public Agenda query(ContentResolver resolver, long now, String untitled, String allDayLabel) {
        if (resolver == null) return new Agenda(true);
        return queryLegacyCalendar(resolver, now, untitled, allDayLabel);
    }

    /**
     * Legacy provider query for Android 1.6 - 2.3: content://com.android.calendar/instances/when
     * (2.2+) or content://calendar/instances/when (1.6-2.1). All failures are swallowed and
     * produce an empty agenda.
     */
    private Agenda queryLegacyCalendar(ContentResolver resolver, long now, String untitled, String allDayLabel) {
        long rangeStart = Math.min(starts[0], utc[0]);
        long rangeEnd = Math.max(starts[starts.length - 1], utc[utc.length - 1]);
        String[] authorities = new String[]{ "com.android.calendar", "calendar" };
        String[] projection = new String[]{ "event_id", "begin", "end", "title", "allDay" };
        for (int a = 0; a < authorities.length; a++) {
            Cursor events = null;
            try {
                Uri uri = Uri.parse("content://" + authorities[a] + "/instances/when/" + rangeStart + "/" + rangeEnd);
                events = resolver.query(uri, projection, null, null, "begin ASC");
                if (events != null) {
                    return readCursor(this, events, now, untitled, allDayLabel);
                }
            } catch (Throwable ignored) {
                if (events != null) {
                    try { events.close(); } catch (Throwable ignored2) {}
                }
            }
        }
        return new Agenda(new ArrayList<Entry>(0), new boolean[31], false);
    }

    private static Agenda readCursor(Month m, Cursor events, long now, String untitled, String allDayLabel) {
        boolean[] days = new boolean[31];
        ArrayList<Entry> list = new ArrayList<Entry>(8);
        SimpleDateFormat date = new SimpleDateFormat("M/d", m.locale);
        SimpleDateFormat utcDate = new SimpleDateFormat("M/d", m.locale);
        utcDate.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat time = new SimpleDateFormat("HH:mm", m.locale);
        try {
            while (events.moveToNext()) {
                long start = events.getLong(1);
                long end = events.getLong(2);
                boolean allDay = events.getInt(4) != 0;
                long[] daysAt = allDay ? m.utc : m.starts;
                long effectiveEnd = Math.max(end, start + 1L);
                for (int day = 0; day < m.count; day++) {
                    if (start < daysAt[day + 1] && effectiveEnd > daysAt[day]) {
                        days[day] = true;
                    }
                }
                long current = allDay ? now + m.zone.getOffset(now) : now;
                if (list.size() >= 8 || effectiveEnd <= current || start >= daysAt[m.today + 6]) {
                    continue;
                }
                String label;
                if (allDay && start < daysAt[m.today]) {
                    label = allDayLabel;
                } else if (allDay) {
                    label = utcDate.format(new Date(start));
                } else if (start < daysAt[m.today] && start >= daysAt[m.today - 1]) {
                    label = time.format(new Date(start));
                } else {
                    Date d = new Date(start);
                    label = date.format(d) + " " + time.format(d);
                }
                String rawTitle = events.getString(3);
                String cleanTitle = untitled;
                if (rawTitle != null) {
                    if (rawTitle.length() > 140) rawTitle = rawTitle.substring(0, 140);
                    rawTitle = rawTitle.replace('\n', ' ');
                    if (rawTitle.trim().length() > 0) cleanTitle = rawTitle;
                }
                list.add(new Entry(events.getLong(0), start, end, cleanTitle, label));
            }
        } finally {
            events.close();
        }
        return new Agenda(list, days, false);
    }

}
