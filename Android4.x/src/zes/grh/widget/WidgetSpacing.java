package zes.grh.widget;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import zes.grh.compat.Compat;

/**
 * Inner margins for every widget surface plus one-tap "follow another widget".
 * Values are dp per edge (0..80); a non-blank follow source overrides the widget's
 * own values and resolves through at most five links, so followers update live.
 */
public final class WidgetSpacing {
    public static final List<String> IDS = Collections.unmodifiableList(
        Arrays.asList("clock", "calendar", "alarm", "weather", "music", "controls"));
    public static final List<String> EDGES = Collections.unmodifiableList(
        Arrays.asList("left", "top", "right", "bottom"));
    public static final int DEFAULT_DP = 0;
    public static final int MAX_DP = 80;

    private WidgetSpacing() {}

    public static String key(String id, String edge) {
        return "widgets.padding." + id + "." + edge;
    }

    public static String followKey(String id) {
        return "widgets.padding." + id + ".follow";
    }

    /** Resolve to left/top/right/bottom dp; cycles and unknown followers fall back safely. */
    public static int[] resolve(SharedPreferences prefs, String id) {
        String current = id;
        int steps = 0;
        int limit = IDS.size();
        while (steps++ < limit) {
            String next = prefs.getString(followKey(current), "");
            if (next == null || next.trim().length() == 0 || next.equals(current) || !IDS.contains(next)) {
                break;
            }
            current = next;
        }
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            out[i] = Compat.clamp(prefs.getInt(key(current, EDGES.get(i)), DEFAULT_DP), 0, MAX_DP);
        }
        return out;
    }

    public static boolean changed(SharedPreferences prefs, String id) {
        return prefs.getBoolean("widgets.padding." + id + ".changed", false);
    }
}
