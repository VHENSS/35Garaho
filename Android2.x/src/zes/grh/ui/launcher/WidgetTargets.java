package zes.grh.ui.launcher;

import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import zes.grh.R;
import zes.grh.compat.Compat;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Tap destinations for the built-in components.
 *
 * Each component stores one preference: widget.open.<id>. An empty string asks for the
 * automatic recommendation, @none explicitly disables tap-to-open, and any other value is
 * a flattened ComponentName chosen from the installed-app list.
 */
public final class WidgetTargets {

    public static final List<String> WIDGETS = Collections.unmodifiableList(
        Arrays.asList("clock", "weather", "calendar", "alarm", "music", "controls")
    );
    public static final String NONE = "@none";

    private static final String ACTION_SHOW_ALARMS = "android.intent.action.SHOW_ALARMS";

    private static final String[] CLOCK_WORDS = new String[]{
        "clock", "deskclock", "\u6642\u8a08", "\u65f6\u949f", "\uc2dc\uacc4"
    };
    private static final String[] ALARM_WORDS = new String[]{
        "alarm", "clock", "deskclock", "\u76ee\u899a\u307e\u3057", "\u6642\u8a08", "\u65f6\u949f", "\uc2dc\uacc4"
    };
    private static final String[] CALENDAR_WORDS = new String[]{
        "calendar", "schedule", "agenda", "\u30ab\u30ec\u30f3\u30c0\u30fc", "\u65e5\u5386", "\uce98\ub9b0\ub354"
    };
    private static final String[] WEATHER_WORDS = new String[]{
        "weather", "forecast", "meteo", "\u5929\u6c17", "\u5929\u6c14", "\ub0a0\uc528"
    };
    private static final String[] MUSIC_WORDS = new String[]{
        "music", "player", "spotify", "melon", "genie",
        "\u97f3\u697d", "\u97f3\u4e50", "\uc74c\uc545"
    };
    private static final String[] SETTINGS_WORDS = new String[]{
        "settings", "setting", "\u8a2d\u5b9a", "\u8bbe\u7f6e", "\uc124\uc815"
    };

    private static final class Resolved {
        final App app;
        final Intent intent;
        final String label;

        Resolved(App app, Intent intent, String label) {
            this.app = app;
            this.intent = intent;
            this.label = label;
        }
    }

    private WidgetTargets() {}

    public static String key(String id) {
        return "widget.open." + id;
    }

    public static String stored(SharedPreferences prefs, String id) {
        String s = prefs.getString(key(id), "");
        return s != null ? s : "";
    }

    public static void set(SharedPreferences prefs, String id, String value) {
        Compat.applyPrefs(prefs.edit().putString(key(id), value));
    }

    /** A one-line label for the automatic choice, e.g. "Automatic · Clock". */
    public static String autoSummary(Home home, String id) {
        Resolved res = auto(home, id);
        if (res == null || res.label == null) {
            return home.getString(R.string.widget_studio_open_auto_none);
        }
        return home.getString(R.string.widget_studio_open_auto, res.label);
    }

    /** A one-line description of the effective tap target (used in menu rows). */
    public static String describe(Home home, String id) {
        String raw = stored(home.p, id);
        if (NONE.equals(raw)) {
            return home.getString(R.string.widget_studio_open_none);
        }
        if ((raw.length() == 0)) {
            return autoSummary(home, id);
        }
        String lbl = labelFor(home, raw);
        if (lbl != null) return lbl;
        int slash = raw.lastIndexOf('/');
        String tail = slash >= 0 ? raw.substring(slash + 1) : raw;
        return (tail.length() == 0) ? raw : tail;
    }

    /** Launch the chosen target, with the same tile animation as an installed-app launch. */
    public static boolean launch(Home home, String id, RectF rect) {
        String raw = stored(home.p, id);
        if (NONE.equals(raw)) return true;
        if ((raw.length() == 0)) {
            Resolved target = auto(home, id);
            if (target == null) {
                home.toast("weather".equals(id) ? R.string.wx_no_app : R.string.z_unavailable);
                return false;
            }
            if (target.app != null) {
                home.launch(target.app, rect, id);
                return true;
            }
            if (target.intent != null) {
                home.launchIntentAnimated(target.intent, rect, id);
                return true;
            }
            return false;
        }
        ComponentName component = ComponentName.unflattenFromString(raw);
        if (component == null) {
            home.toast(R.string.z_unavailable);
            return false;
        }
        App installed = null;
        for (App a : home.model.installed.values()) {
            if (component.equals(a.component)) {
                installed = a;
                break;
            }
        }
        String fallbackName = labelFor(home, raw);
        App app = installed != null ? installed : new App(component, fallbackName != null ? fallbackName : component.getPackageName());
        home.launch(app, rect, id);
        return true;
    }

    private static String labelFor(Home home, String raw) {
        for (App a : home.model.installed.values()) {
            if (raw.equals(a.id)) return a.name;
        }
        ComponentName component = ComponentName.unflattenFromString(raw);
        if (component == null) return null;
        String label = null;
        try {
            PackageManager pm = home.getPackageManager();
            CharSequence cs = pm.getActivityInfo(component, 0).loadLabel(pm);
            if (cs != null) label = cs.toString();
        } catch (Throwable ignored) {}
        if (label != null && !(label.trim().length() == 0)) return label;
        String pkg = component.getPackageName();
        return (pkg != null && !(pkg.trim().length() == 0)) ? pkg : null;
    }

    private static Resolved appTarget(App app) {
        return new Resolved(app, null, app.name);
    }

    private static Resolved intentTarget(Home home, Intent intent, int fallbackResId) {
        String label = resolveLabel(home, intent);
        return new Resolved(null, intent, label != null ? label : home.getString(fallbackResId));
    }

    private static Intent alarmIntent(Home home) {
        Intent show = new Intent(ACTION_SHOW_ALARMS);
        if (resolveLabel(home, show) != null) return show;
        return new Intent(AlarmClock.ACTION_SET_ALARM);
    }

    private static Intent calendarIntent() {
        Intent selector = Compat.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR);
        if (selector != null) return selector;
        return new Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time"));
    }

    @SuppressWarnings("deprecation")
    private static Intent musicIntent() {
        Intent selector = Compat.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC);
        if (selector != null) return selector;
        return new Intent(MediaStore.INTENT_ACTION_MUSIC_PLAYER);
    }

    private static Resolved auto(Home home, String id) {
        Collection<App> apps = home.model.installed.values();
        if ("clock".equals(id)) {
            App match = pick(apps, CLOCK_WORDS);
            return match != null ? appTarget(match)
                : intentTarget(home, alarmIntent(home), R.string.widget_studio_system_alarm);
        }
        if ("alarm".equals(id)) {
            App match = pick(apps, ALARM_WORDS);
            return match != null ? appTarget(match)
                : intentTarget(home, alarmIntent(home), R.string.widget_studio_system_alarm);
        }
        if ("calendar".equals(id)) {
            App match = pick(apps, CALENDAR_WORDS);
            return match != null ? appTarget(match)
                : intentTarget(home, calendarIntent(), R.string.widget_studio_system_calendar);
        }
        if ("weather".equals(id)) {
            App match = pick(apps, WEATHER_WORDS);
            return match != null ? appTarget(match) : null;
        }
        if ("music".equals(id)) {
            App match = pick(apps, MUSIC_WORDS);
            if (match != null) return appTarget(match);
            Intent intent = musicIntent();
            String label = resolveLabel(home, intent);
            return label == null ? null : new Resolved(null, intent, label);
        }
        if ("controls".equals(id)) {
            App match = pick(apps, SETTINGS_WORDS);
            return match != null ? appTarget(match)
                : intentTarget(home, new Intent(Settings.ACTION_SETTINGS), R.string.widget_studio_system_settings);
        }
        return null;
    }

    /** Prefer a label match, then a package match; exact matches get a small bonus. */
    private static App pick(Collection<App> apps, String[] words) {
        App best = null;
        int bestScore = 0;
        for (App app : apps) {
            String name = app.name.toLowerCase(Compat.ROOT);
            String pkg = app.component.getPackageName().toLowerCase(Compat.ROOT);
            int score = 0;
            for (int i = 0; i < words.length; i++) {
                String word = words[i].toLowerCase(Compat.ROOT);
                int bonus = Math.min(word.length(), 12);
                if (name.contains(word)) {
                    score += name.equals(word) ? 40 : (20 + bonus);
                }
                if (pkg.contains(word)) {
                    score += 12 + bonus;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = app;
            }
        }
        return best;
    }

    private static String resolveLabel(Home home, Intent intent) {
        try {
            PackageManager pm = home.getPackageManager();
            ResolveInfo info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (info == null || info.activityInfo == null) return null;
            CharSequence cs = info.activityInfo.loadLabel(pm);
            if (cs == null) return null;
            String trimmed = cs.toString().trim();
            return (trimmed.length() == 0) ? null : trimmed;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
