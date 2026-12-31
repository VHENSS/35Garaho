package zes.grh.widget.alarm;

import android.content.SharedPreferences;

/** Preference keys for the alarm style switches. All three default to on. */
public final class AlarmStyle {
    public static final String WEEKDAY = "widgets.alarm.weekday";
    public static final String COUNTDOWN = "widgets.alarm.countdown";
    public static final String ACCENT = "widgets.alarm.accent";
    public static final boolean DEFAULT_WEEKDAY = true;
    public static final boolean DEFAULT_COUNTDOWN = true;
    public static final boolean DEFAULT_ACCENT = true;

    private AlarmStyle() {}

    public static boolean weekday(SharedPreferences p) {
        return p.getBoolean(WEEKDAY, DEFAULT_WEEKDAY);
    }

    public static boolean countdown(SharedPreferences p) {
        return p.getBoolean(COUNTDOWN, DEFAULT_COUNTDOWN);
    }

    public static boolean accent(SharedPreferences p) {
        return p.getBoolean(ACCENT, DEFAULT_ACCENT);
    }

    /** Also clears every per-size alarm layout preset. */
    public static SharedPreferences.Editor reset(SharedPreferences.Editor edit) {
        edit.remove(WEEKDAY).remove(COUNTDOWN).remove(ACCENT);
        AlarmLayout.reset(edit);
        return edit;
    }
}
