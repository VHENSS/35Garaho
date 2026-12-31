package zes.grh.widget;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import zes.grh.compat.Compat;

/**
 * Fine-grained per-element layout for every non-clock component. Each part can be
 * hidden, moved (percent of the tile size), or scaled around its own anchor, on top
 * of the existing per-part font, per-widget padding and whole-widget transform.
 *
 * Clock is intentionally not listed: its block editor already exposes drag position,
 * content, size, weight, family, alignment and width per block.
 */
public final class WidgetParts {
    public static final String VISIBLE = "visible";
    public static final String DX = "dx";
    public static final String DY = "dy";
    public static final String SCALE = "scale";
    /** 0 = follow the widget preset, 1 = left, 2 = centre, 3 = right. */
    public static final String ALIGN = "align";
    /** Row/line spacing as a percentage (50..200, 100 = preset spacing). */
    public static final String LINE = "line";

    public static final Map<String, List<String>> parts;

    /**
     * Editor-only hook: records each part's un-transformed anchor in the canvas's
     * current coordinate system (the editor maps it to its preview). null in normal drawing.
     */
    public interface Recorder {
        void onAnchor(Canvas c, String widget, String part, float anchorX, float anchorY,
                      float w, float h, boolean visible);
    }

    public static volatile Recorder recorder = null;

    private static final String[] FIELDS = new String[]{VISIBLE, DX, DY, SCALE, ALIGN, LINE};
    private static final Map<String, Map<String, Map<String, String>>> names;

    static {
        LinkedHashMap<String, List<String>> map = new LinkedHashMap<String, List<String>>();
        map.put("calendar", Collections.unmodifiableList(Arrays.asList("title", "weekday", "day", "agenda")));
        map.put("weather", Collections.unmodifiableList(Arrays.asList("icon", "value", "city", "status", "details", "forecast")));
        map.put("alarm", Collections.unmodifiableList(Arrays.asList("icon", "time", "weekday", "countdown")));
        map.put("music", Collections.unmodifiableList(Arrays.asList("cover", "caption", "prev", "play", "next")));
        map.put("controls", Collections.unmodifiableList(Arrays.asList("bright_down", "bright_up", "vol_down", "vol_up", "mute")));
        parts = Collections.unmodifiableMap(map);

        HashMap<String, Map<String, Map<String, String>>> n = new HashMap<String, Map<String, Map<String, String>>>();
        for (Map.Entry<String, List<String>> entry : parts.entrySet()) {
            String widget = entry.getKey();
            List<String> roles = entry.getValue();
            HashMap<String, Map<String, String>> roleMap = new HashMap<String, Map<String, String>>();
            for (int r = 0; r < roles.size(); r++) {
                String role = roles.get(r);
                HashMap<String, String> fieldMap = new HashMap<String, String>();
                for (int f = 0; f < FIELDS.length; f++) {
                    String field = FIELDS[f];
                    fieldMap.put(field, "widgets.part." + widget + "." + role + "." + field);
                }
                roleMap.put(role, fieldMap);
            }
            n.put(widget, roleMap);
        }
        names = n;
    }

    private WidgetParts() {}

    public static String key(String widget, String part, String field) {
        Map<String, Map<String, String>> roleMap = names.get(widget);
        if (roleMap != null) {
            Map<String, String> fieldMap = roleMap.get(part);
            if (fieldMap != null) {
                String cached = fieldMap.get(field);
                if (cached != null) return cached;
            }
        }
        return "widgets.part." + widget + "." + part + "." + field;
    }

    public static List<String> allKeys() {
        ArrayList<String> out = new ArrayList<String>();
        for (Map.Entry<String, List<String>> entry : parts.entrySet()) {
            String widget = entry.getKey();
            List<String> ps = entry.getValue();
            for (int i = 0; i < ps.size(); i++) {
                String part = ps.get(i);
                for (int f = 0; f < FIELDS.length; f++) {
                    out.add(key(widget, part, FIELDS[f]));
                }
            }
        }
        return out;
    }

    public static boolean isVisible(SharedPreferences prefs, String widget, String part) {
        return prefs == null || prefs.getBoolean(key(widget, part, VISIBLE),
            !"calendar".equals(widget) || !"weekday".equals(part));
    }

    public static int dx(SharedPreferences prefs, String widget, String part) {
        if (prefs == null) return 0;
        return Compat.clamp(prefs.getInt(key(widget, part, DX), 0), -100, 100);
    }

    public static int dy(SharedPreferences prefs, String widget, String part) {
        if (prefs == null) return 0;
        return Compat.clamp(prefs.getInt(key(widget, part, DY), 0), -100, 100);
    }

    public static int scale(SharedPreferences prefs, String widget, String part) {
        if (prefs == null) return 100;
        return Compat.clamp(prefs.getInt(key(widget, part, SCALE), 100), 50, 200);
    }

    public static int align(SharedPreferences prefs, String widget, String part) {
        if (prefs == null) return 0;
        return Compat.clamp(prefs.getInt(key(widget, part, ALIGN), 0), 0, 3);
    }

    public static int line(SharedPreferences prefs, String widget, String part) {
        if (prefs == null) return 100;
        return Compat.clamp(prefs.getInt(key(widget, part, LINE), 100), 50, 200);
    }

    /**
     * Saves the canvas and applies the part's visibility/offset/scale around {@code anchorX},
     * {@code anchorY}. Returns false when the part is hidden (nothing saved); when true the
     * caller MUST call {@link Canvas#restore()} after drawing.
     */
    public static boolean begin(Canvas c, SharedPreferences prefs, String widget, String part,
                                float anchorX, float anchorY, float w, float h) {
        boolean visible = isVisible(prefs, widget, part);
        Recorder rec = recorder;
        if (rec != null) {
            rec.onAnchor(c, widget, part, anchorX, anchorY, w, h, visible);
        }
        if (!visible) return false;
        c.save();
        if (prefs != null) {
            float ox = dx(prefs, widget, part) * w / 100f;
            float oy = dy(prefs, widget, part) * h / 100f;
            float s = scale(prefs, widget, part) / 100f;
            if (ox != 0f || oy != 0f) c.translate(ox, oy);
            if (s != 1f) c.scale(s, s, anchorX, anchorY);
        }
        return true;
    }
}
