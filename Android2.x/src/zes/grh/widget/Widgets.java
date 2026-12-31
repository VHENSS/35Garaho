package zes.grh.widget;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.util.Locale;
import zes.grh.compat.Compat;
import zes.grh.widget.alarm.AlarmTile;
import zes.grh.widget.calendar.CalendarTile;
import zes.grh.widget.clock.Block;
import zes.grh.widget.clock.Clock;
import zes.grh.widget.clock.ClockEditor;

public final class Widgets {
    private static final String ACTION_ALARM_CHANGED = "android.intent.action.ALARM_CHANGED";
    private static final String ACTION_NEXT_ALARM_CLOCK_CHANGED = "android.app.action.NEXT_ALARM_CLOCK_CHANGED";

    public final Activity activity;
    public final SharedPreferences prefs;
    public final Runnable invalidate;

    private final Locale locale;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Clock[] clocks;
    private final AlarmTile alarm;
    private final CalendarTile calendar;

    private ClockEditor editor = null;
    private boolean started = false;
    private boolean awake = false;
    private boolean alarmObserverRegistered = false;
    private long interval = 60000L;
    private int calendarCols = 4;
    private int calendarRows = 4;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!started || !awake) return;
            long now = System.currentTimeMillis();
            for (int i = 0; i < clocks.length; i++) {
                clocks[i].tick(now, false);
            }
            alarm.tick(now);
            calendar.tick(now);
            if (invalidate != null) invalidate.run();
            handler.postDelayed(this, interval - (now % interval));
        }
    };

    private final ContentObserver alarmObserver = new ContentObserver(handler) {
        @Override
        public void onChange(boolean selfChange) {
            if (started && awake) alarm.refresh();
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : null;
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                Compat.notifyScreenOff(true);
                pause();
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                Compat.notifyScreenOff(false);
                wake();
            } else if (ACTION_NEXT_ALARM_CLOCK_CHANGED.equals(action)
                    || ACTION_ALARM_CHANGED.equals(action)) {
                if (awake) alarm.refresh();
            } else {
                if (awake) wake();
            }
        }
    };

    private final SharedPreferences.OnSharedPreferenceChangeListener settingsChanged =
        new SharedPreferences.OnSharedPreferenceChangeListener() {
            @Override
            public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                if (started && awake) {
                    if (key == null) {
                        wake();
                    } else if (key.startsWith("widgets.clock.")) {
                        refreshClocks();
                    } else if (key.startsWith("widgets.alarm.")) {
                        if (invalidate != null) invalidate.run();
                    } else if (key.startsWith("widgets.")) {
                        calendar.start();
                    }
                }
            }
        };

    public Widgets(Activity activity, SharedPreferences prefs, Runnable invalidate) {
        this.activity = activity;
        this.prefs = prefs;
        this.invalidate = invalidate;
        this.locale = resolveLocale(activity);
        this.clocks = new Clock[]{
            new Clock(2, 2, locale, activity),
            new Clock(4, 2, locale, activity),
            new Clock(4, 4, locale, activity)
        };
        this.alarm = new AlarmTile(activity, prefs, locale, invalidate);
        this.calendar = new CalendarTile(activity, prefs, locale, invalidate);
    }

    @SuppressWarnings("deprecation")
    private static Locale resolveLocale(Activity activity) {
        Locale loc = activity.getResources().getConfiguration().locale;
        return loc != null ? loc : Locale.getDefault();
    }

    private void refreshClocks() {
        handler.removeCallbacks(tick);
        boolean fast = false;
        for (int i = 0; i < clocks.length; i++) {
            clocks[i].load(prefs);
            for (int j = 0; j < clocks[i].blocks.size(); j++) {
                Block b = clocks[i].blocks.get(j);
                if (b.hasSeconds() || b.metric > 0) {
                    fast = true;
                }
            }
        }
        interval = fast ? 1000L : 60000L;
        tick.run();
    }

    private void wake() {
        if (!started) return;
        awake = true;
        alarm.refresh();
        calendar.start();
        refreshClocks();
        if (editor != null) editor.resume();
    }

    private void pause() {
        awake = false;
        handler.removeCallbacks(tick);
        if (editor != null) editor.pause();
        calendar.stop();
        alarm.stop();
    }

    @SuppressWarnings("deprecation")
    public void start() {
        if (started) return;
        started = true;
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_ALARM_CHANGED);
        filter.addAction(ACTION_NEXT_ALARM_CLOCK_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(Intent.ACTION_DATE_CHANGED);
        try {
            activity.registerReceiver(receiver, filter);
        } catch (Throwable ignored) {}
        try {
            Uri alarmUri = Settings.System.getUriFor(Settings.System.NEXT_ALARM_FORMATTED);
            if (alarmUri != null) {
                activity.getContentResolver().registerContentObserver(alarmUri, false, alarmObserver);
                alarmObserverRegistered = true;
            }
        } catch (Throwable ignored) {}
        prefs.registerOnSharedPreferenceChangeListener(settingsChanged);
        if (Compat.isScreenOn(activity)) wake();
    }

    public void stop() {
        if (!started) return;
        started = false;
        pause();
        prefs.unregisterOnSharedPreferenceChangeListener(settingsChanged);
        if (alarmObserverRegistered) {
            alarmObserverRegistered = false;
            try {
                activity.getContentResolver().unregisterContentObserver(alarmObserver);
            } catch (Throwable ignored) {}
        }
        try {
            activity.unregisterReceiver(receiver);
        } catch (Throwable ignored) {}
    }

    public void destroy() {
        stop();
        if (editor != null) {
            editor.dismiss();
            editor = null;
        }
    }

    public void draw(String type, Canvas c, float w, float h, int cols, int rows,
                     int ink, int accent, Typeface font) {
        if (w <= 0f || h <= 0f) return;
        if ("clock".equals(type)) {
            int idx = cols <= 2 ? 0 : (rows == 2 ? 1 : 2);
            clocks[idx].draw(c, w, h, ink, accent, font);
        } else if ("calendar".equals(type)) {
            calendarCols = cols;
            calendarRows = rows;
            calendar.draw(c, w, h, cols, rows, ink, accent, font);
        } else if ("alarm".equals(type)) {
            alarm.draw(c, w, h, cols, rows, ink, accent, font);
        }
    }

    public void click(String type, float x, float y) {
        click(type, x, y, calendarCols, calendarRows);
    }

    public void click(String type, float x, float y, int cols, int rows) {
        if ("alarm".equals(type)) {
            alarm.click();
        } else if ("clock".equals(type)) {
            editClock(cols, rows);
        } else if ("calendar".equals(type)) {
            calendar.click(x, y, cols, rows);
        }
    }

    public void editClock(int cols, int rows) {
        if (editor != null) editor.dismiss();
        Clock clock = new Clock(cols <= 2 ? 2 : 4, (cols <= 2 || rows <= 2) ? 2 : 4, locale, activity);
        editor = new ClockEditor(activity, prefs, clock, locale, new Runnable() {
            @Override
            public void run() {
                editor = null;
            }
        });
        editor.show();
    }

    public void calendarSettings() {
        calendar.settings();
    }

    public void alarmSettings() {
        alarm.settings();
    }

    public void onPermissionResult() {
        calendar.permissionResult();
    }
}
