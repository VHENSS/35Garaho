package zes.grh.widget.weather;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import zes.grh.widget.WidgetLayoutMode;
import zes.grh.widget.WidgetSize;

/**
 * Persisted weather-tile arrangements, remembered per tile size.
 *
 * The legacy single {@code weather.layout} key is still read as a fallback so a
 * preset saved before the per-size selectors existed keeps working; the next
 * save writes all three per-size keys and drops the legacy key.
 */
public final class WeatherLayout {
    public static final String LEGACY = "weather.layout";
    private static final String PREFIX = "weather.layout.";
    public static final WidgetLayoutMode DEFAULT = WidgetLayoutMode.GRID;

    private WeatherLayout() {}

    public static String key(WidgetSize size) {
        return PREFIX + size.key;
    }

    public static WidgetLayoutMode mode(SharedPreferences prefs, WidgetSize size) {
        String raw = prefs.getString(key(size), null);
        if (raw == null) raw = prefs.getString(LEGACY, null);
        return WidgetLayoutMode.parse(raw);
    }

    public static void remember(SharedPreferences.Editor edit, Map<WidgetSize, WidgetLayoutMode> layouts) {
        WidgetSize[] sizes = WidgetSize.values();
        for (int i = 0; i < sizes.length; i++) {
            WidgetSize s = sizes[i];
            WidgetLayoutMode mode = layouts != null ? layouts.get(s) : null;
            edit.putString(key(s), (mode != null ? mode : DEFAULT).key);
        }
        edit.remove(LEGACY);
    }

    public static SharedPreferences.Editor reset(SharedPreferences.Editor edit) {
        edit.remove(LEGACY);
        WidgetSize[] sizes = WidgetSize.values();
        for (int i = 0; i < sizes.length; i++) {
            edit.remove(key(sizes[i]));
        }
        return edit;
    }

    /** Every preference name owned by this object, for reset and backup wiring. */
    public static List<String> allKeys() {
        WidgetSize[] sizes = WidgetSize.values();
        ArrayList<String> keys = new ArrayList<String>(1 + sizes.length);
        keys.add(LEGACY);
        for (int i = 0; i < sizes.length; i++) {
            keys.add(key(sizes[i]));
        }
        return keys;
    }
}
