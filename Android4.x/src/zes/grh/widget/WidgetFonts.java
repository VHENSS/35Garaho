package zes.grh.widget;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;

/**
 * Per-part typeface overrides for widgets that are not the clock's block editor.
 * Every role resolves with no allocation: {@link #resolve} returns an existing Typeface.
 * 0 = follow the global font (default), 1 = bundled VHENSSans, 2 = system sans,
 * 3 = system serif, 4 = system monospace, 5 = imported user font (falls back when absent).
 */
public final class WidgetFonts {
    public static final int GLOBAL = 0;
    public static final int BUNDLED = 1;
    public static final int SANS = 2;
    public static final int SERIF = 3;
    public static final int MONO = 4;
    public static final int IMPORTED = 5;

    /** Widget id -> independent text roles. Clock stays driven by its own block editor. */
    public static final Map<String, List<String>> parts;

    private static final Map<String, Map<String, String>> keys;

    static {
        LinkedHashMap<String, List<String>> map = new LinkedHashMap<String, List<String>>();
        map.put("calendar", Collections.unmodifiableList(Arrays.asList("title", "weekday", "day", "agenda")));
        map.put("weather", Collections.unmodifiableList(Arrays.asList("value", "city", "status", "details")));
        map.put("alarm", Collections.unmodifiableList(Arrays.asList("time", "weekday", "countdown")));
        map.put("music", Collections.unmodifiableList(Arrays.asList("caption")));
        parts = Collections.unmodifiableMap(map);

        HashMap<String, Map<String, String>> k = new HashMap<String, Map<String, String>>();
        for (Map.Entry<String, List<String>> entry : parts.entrySet()) {
            String widget = entry.getKey();
            List<String> roles = entry.getValue();
            HashMap<String, String> roleMap = new HashMap<String, String>();
            for (int i = 0; i < roles.size(); i++) {
                String role = roles.get(i);
                roleMap.put(role, "widgets.font." + widget + "." + role);
            }
            k.put(widget, roleMap);
        }
        keys = k;
    }

    private WidgetFonts() {}

    public static String key(String widget, String part) {
        Map<String, String> roleMap = keys.get(widget);
        if (roleMap != null) {
            String cached = roleMap.get(part);
            if (cached != null) return cached;
        }
        return "widgets.font." + widget + "." + part;
    }

    public static List<String> allKeys() {
        ArrayList<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String>> entry : parts.entrySet()) {
            String w = entry.getKey();
            List<String> ps = entry.getValue();
            for (int i = 0; i < ps.size(); i++) {
                out.add(key(w, ps.get(i)));
            }
        }
        return out;
    }

    public static int option(SharedPreferences prefs, String widget, String part) {
        return Compat.clamp(prefs.getInt(key(widget, part), GLOBAL), GLOBAL, IMPORTED);
    }

    public static Typeface resolve(SharedPreferences prefs, String widget, String part, Typeface global) {
        if (prefs == null) return global;
        switch (prefs.getInt(key(widget, part), GLOBAL)) {
            case BUNDLED:
                return FontManager.original != null ? FontManager.original : global;
            case SANS:
                return Typeface.SANS_SERIF;
            case SERIF:
                return Typeface.SERIF;
            case MONO:
                return Typeface.MONOSPACE;
            case IMPORTED:
                return FontManager.imported != null ? FontManager.imported : global;
            default:
                return global;
        }
    }
}
