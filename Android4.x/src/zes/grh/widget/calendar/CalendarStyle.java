package zes.grh.widget.calendar;

import android.content.SharedPreferences;
import zes.grh.compat.Compat;

/** First-run defaults are deliberately minimal: date grid only until the user opts in. */
public final class CalendarStyle {
    public static final int WIDE_CALENDAR_ONLY = 0;
    public static final int WIDE_AGENDA_ONLY = 1;
    public static final String KEY_WIDE_MODE = "widgets.calendar.wideMode";

    public boolean month;
    public boolean year;
    public boolean list;
    public int size;
    public int edge;
    public int align;
    public int x;
    public int y;
    /** 4x2 content: {@link #WIDE_CALENDAR_ONLY} month grid, or {@link #WIDE_AGENDA_ONLY} event list. */
    public int wideMode;

    public CalendarStyle() {
        this(false, false, false, 100, 0, 1, 0, 0, WIDE_CALENDAR_ONLY);
    }

    public CalendarStyle(boolean month, boolean year, boolean list, int size, int edge,
                         int align, int x, int y, int wideMode) {
        this.month = month;
        this.year = year;
        this.list = list;
        this.size = size;
        this.edge = edge;
        this.align = align;
        this.x = x;
        this.y = y;
        this.wideMode = wideMode;
    }

    public SharedPreferences.Editor save(SharedPreferences.Editor edit) {
        return edit
            .putBoolean("widgets.calendar.month", month)
            .putBoolean("widgets.calendar.year", year)
            .putBoolean("widgets.calendar.list", list)
            .putInt("widgets.calendar.size", size)
            .putInt("widgets.calendar.edge", edge)
            .putInt("widgets.calendar.align", align)
            .putInt("widgets.calendar.x", x)
            .putInt("widgets.calendar.y", y)
            .putInt(KEY_WIDE_MODE, wideMode);
    }

    public static CalendarStyle read(SharedPreferences p) {
        return new CalendarStyle(
            p.getBoolean("widgets.calendar.month", false),
            p.getBoolean("widgets.calendar.year", false),
            p.getBoolean("widgets.calendar.list", false),
            Compat.clamp(p.getInt("widgets.calendar.size", 100), 50, 200),
            Compat.clamp(p.getInt("widgets.calendar.edge", 0), 0, 3),
            Compat.clamp(p.getInt("widgets.calendar.align", 1), 0, 2),
            Compat.clamp(p.getInt("widgets.calendar.x", 0), -100, 100),
            Compat.clamp(p.getInt("widgets.calendar.y", 0), -100, 100),
            Compat.clamp(p.getInt(KEY_WIDE_MODE, WIDE_CALENDAR_ONLY), WIDE_CALENDAR_ONLY, WIDE_AGENDA_ONLY)
        );
    }
}
