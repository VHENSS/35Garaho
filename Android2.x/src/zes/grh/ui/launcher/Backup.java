package zes.grh.ui.launcher;

import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.compat.Compat;
import zes.grh.core.Languages;
import zes.grh.core.anim.MotionSpec;
import zes.grh.core.anim.MotionStyle;
import zes.grh.core.anim.SettingsRepository;
import zes.grh.core.grid.Layout;
import zes.grh.core.grid.Tile;
import zes.grh.ui.settings.WidgetTune;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetParts;
import zes.grh.widget.WidgetSpacing;

/**
 * Legacy v1 layout codec plus the whitelist shared with the ZIP archive.
 * Only portable preferences are represented here. Binary files and weather-private
 * values are handled by BackupArchive; nothing in this object is base64 encoded.
 */
public final class Backup {
    public static final int LIMIT = 4 * 1024 * 1024;
    public static final int PRESET_LIMIT = 64;

    private static final Set<String> flags;
    private static final Set<String> followKeys;
    private static final Set<String> widgetLayoutKeys;
    private static final Set<String> widgetTargetKeys;
    private static final Set<String> widgetTuneKeys;
    private static final Set<String> rectTileLayoutKeys;
    private static final Set<String> text;
    private static final Set<String> lists;
    private static final Pattern clock = Pattern.compile("widgets\\.clock\\.(padding\\.)?(4x4|4x2|2x2)");
    private static final Map<String, int[]> ints;

    static {
        LinkedHashSet<String> flagSet = new LinkedHashSet<String>(Arrays.asList(
            "homeShortcuts", "locked", "hideSettings", "widgets.magnetic", "paged", "all", "stretch", "dots",
            "nav", "status", "visual.labels", "visual.uniform", "visual.tint", "visual.blur", "visual.iconShadow",
            "widgets.calendar.month", "widgets.calendar.year", "widgets.calendar.list", "widgets.monday",
            "widgets.agenda", "motion.unlock", "motion.follow", "motion.openEnabled", "motion.closeEnabled",
            "motion.openMaskEnabled", "motion.closeMaskEnabled", "motion.maskEnabled",
            SettingsRepository.SHOW_ICON_OPEN,
            SettingsRepository.SHOW_ICON_CLOSE,
            SettingsRepository.SHOW_ICON_LEGACY,
            "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
            "motion.overlay", "motion.overlayIcon", "motion.closeOverlay", "motion.closeOverlayIcon",
            "motion.openTileFade", "motion.closeTileFade", "motion.customCurve",
            "motion.editEnabled", "gesture.swipeDrawer", "gesture.swipeSettings", "drawer.showLabels",
            "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent", "board.autoCompact",
            "board.infinite", "board.customHome",
            "controls.showTitle", "controls.showArtist", "controls.showAlbum", "gapLinked", "motion.allOff",
            "drawer.textFollow",
            "lockscreen.enabled", "lockscreen.dateVisible", "lockscreen.dateAbove",
            "lockscreen.showStatus", "lockscreen.showNav", "lockscreen.snap", "lockscreen.hintVisible",
            "lockscreen.dateFollow", "lockscreen.customWall", "lock.maskEnabled",
            "widgets.part.snap", "menu.horizontal", "dialog.cornersDisabled"
        ));
        List<String> partKeys = WidgetParts.allKeys();
        for (int i = 0; i < partKeys.size(); i++) {
            String key = partKeys.get(i);
            if (key.endsWith(".visible")) flagSet.add(key);
        }
        flags = Collections.unmodifiableSet(flagSet);

        LinkedHashSet<String> followSet = new LinkedHashSet<String>();
        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            followSet.add(WidgetSpacing.followKey(WidgetSpacing.IDS.get(i)));
        }
        followKeys = Collections.unmodifiableSet(followSet);

        widgetLayoutKeys = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(
            "weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4",
            "widgets.alarm.layout", "widgets.alarm.layout.2x2", "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4"
        )));

        LinkedHashSet<String> targetSet = new LinkedHashSet<String>();
        LinkedHashSet<String> tuneSet = new LinkedHashSet<String>();
        for (int i = 0; i < WidgetTargets.WIDGETS.size(); i++) {
            String id = WidgetTargets.WIDGETS.get(i);
            targetSet.add(WidgetTargets.key(id));
            tuneSet.add(WidgetTune.scaleKey(id));
            tuneSet.add(WidgetTune.dxKey(id));
            tuneSet.add(WidgetTune.dyKey(id));
        }
        widgetTargetKeys = Collections.unmodifiableSet(targetSet);
        widgetTuneKeys = Collections.unmodifiableSet(tuneSet);

        LinkedHashSet<String> rectSet = new LinkedHashSet<String>();
        for (int i = 0; i < RectTileSpec.SIZES.size(); i++) {
            rectSet.add(RectTileSpec.prefKey(RectTileSpec.SIZES.get(i)));
        }
        rectTileLayoutKeys = Collections.unmodifiableSet(rectSet);

        LinkedHashSet<String> textSet = new LinkedHashSet<String>(Arrays.asList(
            "lang", "visual.pack", "widgets.holidays", "local_presets", "tile.opacity", "controls.buttons",
            "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat", "widgets.calendar.lang",
            "motion.openStyle", "motion.closeStyle"
        ));
        textSet.addAll(followKeys);
        textSet.addAll(widgetLayoutKeys);
        textSet.addAll(widgetTargetKeys);
        textSet.addAll(rectTileLayoutKeys);
        text = Collections.unmodifiableSet(textSet);

        lists = Collections.unmodifiableSet(new LinkedHashSet<String>(Arrays.asList(
            "tiles", "tilesAll", "hidden", "removedAll", "drawerOrder", "readings"
        )));

        LinkedHashMap<String, int[]> map = new LinkedHashMap<String, int[]>();
        range(map, 1, 16, "rows", "cols", "drawercols");
        range(map, 1, 8, "drawerRows");
        range(map, 0, 100, "board.bounce");
        range(map, -Layout.MAX_SPACE_CELL, Layout.MAX_SPACE_CELL, "board.homeX", "board.homeY");
        range(map, 0, 1, "lockscreen.clockStyle", "lockscreen.unlockMode");
        range(map, 0, 2, "lockscreen.dateAlign");
        range(map, 180, 640, "lockscreen.height");
        String[] lockParts = new String[]{"time", "date", "hint"};
        for (int i = 0; i < lockParts.length; i++) {
            String part = lockParts[i];
            range(map, 50, 200, "lockscreen.part." + part + ".scale", "lockscreen.part." + part + ".line");
            range(map, 0, 3, "lockscreen.part." + part + ".align");
            range(map, -600, 600, "lockscreen.part." + part + ".dx", "lockscreen.part." + part + ".dy");
        }
        List<String> fontKeys = WidgetFonts.allKeys();
        range(map, 0, 5, fontKeys.toArray(new String[fontKeys.size()]));
        List<String> widgetPartKeys = WidgetParts.allKeys();
        for (int i = 0; i < widgetPartKeys.size(); i++) {
            String key = widgetPartKeys.get(i);
            if (key.endsWith("." + WidgetParts.SCALE) || key.endsWith("." + WidgetParts.LINE)) {
                map.put(key, new int[]{50, 200});
            } else if (key.endsWith("." + WidgetParts.DX) || key.endsWith("." + WidgetParts.DY)) {
                map.put(key, new int[]{-100, 100});
            } else if (key.endsWith("." + WidgetParts.ALIGN)) {
                map.put(key, new int[]{0, 3});
            }
        }
        range(map, 0, 120, "top", "bottom", "left", "right");
        range(map, 50, 150, "tile.2x1.icon", "tile.2x1.label", "tile.4x2.icon", "tile.4x2.label");
        range(map, 0, 200, "tile.2x1.gap", "tile.2x1.pad", "tile.4x2.gap", "tile.4x2.pad");
        range(map, 0, 40, "gapX", "gapY", "appInset", "labelGap", "drawerGapX", "drawerGapY");
        range(map, 0, 2, "drawerMode", "font", "visual.wall", "visual.dynamicWall", "visual.dynamicMode",
            "visual.dynamicPalette", "motion.entrance");
        range(map, 0, 4, "visual.theme");
        // Accept legacy 0..7 numeric style indices from older 8-preset archives for smooth migration.
        range(map, 0, 7, "motion.open", "motion.close");
        range(map, 0, MotionSpec.FOLLOW_FORCE, "motion.followMode");
        for (int i = 0; i < WidgetTargets.WIDGETS.size(); i++) {
            String id = WidgetTargets.WIDGETS.get(i);
            range(map, 50, 150, WidgetTune.scaleKey(id));
            range(map, -80, 80, WidgetTune.dxKey(id), WidgetTune.dyKey(id));
        }
        range(map, 0, 9, "visual.neo");
        range(map, 0, 200, "visual.gloss", "visual.shadow");
        range(map, 50, 200, "widgets.calendar.size");
        range(map, 0, 3, "widgets.calendar.edge");
        range(map, 0, 2, "widgets.calendar.align");
        range(map, 0, 1, "widgets.calendar.wideMode");
        range(map, 0, 1, "controls.musicLayout", "controls.musicLayout.4x2", "controls.musicLayout.4x4");
        range(map, 0, 2, "controls.controlsLayout");
        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            String id = WidgetSpacing.IDS.get(i);
            for (int e = 0; e < WidgetSpacing.EDGES.size(); e++) {
                map.put(WidgetSpacing.key(id, WidgetSpacing.EDGES.get(e)), new int[]{0, 80});
            }
        }
        range(map, -100, 100, "widgets.calendar.x", "widgets.calendar.y");
        range(map, 0, 240, "visual.radius", "visual.dynamicRadius");
        range(map, 0, 24, "visual.offset");
        range(map, 0, 36, "visual.soft");
        range(map, 0, 360, "visual.angle");
        range(map, 0, 100, "visual.press", "visual.alpha", "visual.frost", "visual.dynamicAlpha");
        range(map, 0, 64, "visual.blurRadius");
        range(map, 0, 160, "visual.saturation");
        range(map, 12, 100, "visual.iconScale");
        range(map, 7, 36, "visual.labelSp");
        range(map, 0, 4, "visual.shape");
        range(map, 0, 50, "visual.corner", "controls.coverRadius");
        range(map, 0, 200, "visual.iconShadowIntensity");
        range(map, 0, 24, "visual.iconShadowOffset");
        range(map, 0, 36, "visual.iconShadowSoft");
        range(map, 0, 360, "visual.iconShadowAngle");
        range(map, 0, 2, "visual.darkMode");
        range(map, 0, 100, "visual.wallDim");
        range(map, 0, 1, "visual.textMode");
        range(map, 0, 255, "visual.textR", "visual.textG", "visual.textB",
            "drawer.textR", "drawer.textG", "drawer.textB");
        range(map, 0, 2, "motion.panelOpenStyle", "motion.panelCloseStyle");
        range(map, 80, 500, "motion.panelDuration");
        range(map, 0, 2, "ui.screenOrientation");
        range(map, 0, 2, "dialog.cornerMode");
        range(map, 0, 64, "dialog.corner");
        range(map, 50, 140, "visual.zoom");
        range(map, Integer.MIN_VALUE, Integer.MAX_VALUE, "visual.accent", "visual.neoBase", "visual.base",
            "visual.face", "visual.dynamicSeed", "visual.dynamicBase", "visual.dynamicFace", "visual.dynamicAccent",
            "motion.maskColor", "lock.maskColor", "lockscreen.textColor");
        range(map, 0, 100, "lock.maskOpacity");
        range(map, 0, 5, "lockscreen.fontFamily");
        range(map, 0, 4, "lockscreen.fontWeight");
        range(map, 100, 2000, "motion.duration", "motion.closeDuration");
        range(map, 0, MotionSpec.MAX_MASK_DURATION_MS, "motion.maskDurationMs");
        range(map, 32, 128, "motion.maskIconSizeDp");
        range(map, 0, 48, "motion.radius");
        range(map, 0, 3, "drawerAnimation");
        range(map, 0, 9, "motion.preset");
        range(map, 0, 1000, "motion.p0", "motion.p2");
        range(map, 0, 1300, "motion.p1", "motion.p3");
        range(map, 0, 6, "weather.source");
        range(map, 30, 360, "weather.interval");
        ints = Collections.unmodifiableMap(map);
    }

    private Backup() {}

    private static void range(Map<String, int[]> map, int low, int high, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            map.put(keys[i], new int[]{low, high});
        }
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Failed requirement.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    public static boolean portable(String k) {
        return flags.contains(k) || ints.containsKey(k) || text.contains(k) || lists.contains(k)
            || clock.matcher(k).matches();
    }

    /** Convert one preference into the same JSON-native representation used by v1 files. */
    public static Object jsonValue(String k, Object v) throws JSONException {
        if ("hidden".equals(k) || "removedAll".equals(k)) {
            if (v == null) throw new NullPointerException();
            ArrayList<String> sorted = new ArrayList<String>();
            if (v instanceof String) {
                // Legacy tiers persist these two sets as JSON strings through Compat.putStringSet.
                JSONArray parsed = new JSONArray((String) v);
                for (int i = 0; i < parsed.length(); i++) sorted.add(parsed.optString(i, ""));
            } else {
                Set<?> values = (Set<?>) v;
                for (Object item : values) sorted.add(String.valueOf(item));
            }
            Collections.sort(sorted);
            JSONArray array = new JSONArray();
            for (int i = 0; i < sorted.size(); i++) array.put(sorted.get(i));
            return array;
        }
        if ("readings".equals(k)) return new JSONObject((String) v);
        if (lists.contains(k) || clock.matcher(k).matches()) return new JSONArray((String) v);
        if (v == null) throw new NullPointerException();
        return v;
    }

    /** JSON object holding only portable fields; used by both backup formats and presets. */
    public static JSONObject fieldsJson(Map<String, ?> source) throws JSONException {
        JSONObject data = new JSONObject();
        ArrayList<String> sorted = new ArrayList<String>(source.keySet());
        Collections.sort(sorted);
        for (int i = 0; i < sorted.size(); i++) {
            String k = sorted.get(i);
            if (!portable(k)) continue;
            data.put(k, jsonValue(k, source.get(k)));
        }
        return data;
    }

    public static String encode(Map<String, ?> source) throws Exception {
        JSONObject data = fieldsJson(source);
        String json = new JSONObject().put("format", "zes.grh").put("version", 1).put("desktop", data).toString(2);
        require(json.getBytes().length <= LIMIT);
        decode(json);
        return json;
    }

    public static Map<String, Object> read(InputStream stream) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        while (true) {
            int n = stream.read(buf);
            if (n < 0) break;
            require(bytes.size() + n <= LIMIT);
            bytes.write(buf, 0, n);
        }
        return decode(bytes.toString("UTF-8"));
    }

    public static Map<String, Object> decode(String raw) throws Exception {
        require(raw.length() <= LIMIT);
        JSONObject root = new JSONObject(raw);
        String fmt = root.optString("format");
        require(("zes.grh".equals(fmt) || "zes.tab".equals(fmt)) && Integer.valueOf(1).equals(root.get("version")));
        JSONObject obj = root.getJSONObject("desktop");
        return decodeFields(obj, true);
    }

    public static Map<String, Object> decodeFields(JSONObject obj) throws Exception {
        return decodeFields(obj, false);
    }

    /** Validate portable fields from an arbitrary flat object (ZIP groups, presets). */
    public static Map<String, Object> decodeFields(JSONObject obj, boolean requireLayout) throws Exception {
        if (requireLayout) require(obj.has("tiles") || obj.has("tilesAll"));
        LinkedHashMap<String, Object> output = new LinkedHashMap<String, Object>();
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            Object v = obj.get(k);
            require(portable(k));
            Object value;
            if (flags.contains(k)) {
                require(v instanceof Boolean);
                value = v;
            } else if (ints.containsKey(k)) {
                require(v instanceof Integer);
                int iv = ((Integer) v).intValue();
                int[] bounds = ints.get(k);
                require(iv >= bounds[0] && iv <= bounds[1]);
                if ("weather.interval".equals(k)) {
                    require(iv == 30 || iv == 60 || iv == 120 || iv == 240 || iv == 360);
                }
                value = v;
            } else if ("local_presets".equals(k)) {
                require(v instanceof String);
                String raw = (String) v;
                require(raw.length() <= LIMIT);
                validatePresets(raw);
                value = v;
            } else if (rectTileLayoutKeys.contains(k)) {
                require(v instanceof String);
                String prefix = "tile.layout.";
                RectTileSpec.validateJson(k.startsWith(prefix) ? k.substring(prefix.length()) : k, (String) v);
                value = v;
            } else if ("tile.opacity".equals(k)) {
                require(v instanceof String);
                String raw = (String) v;
                require(raw.length() <= 200000);
                JSONObject map = new JSONObject(raw);
                require(map.length() <= 4096);
                Iterator<String> ids = map.keys();
                while (ids.hasNext()) {
                    String id = ids.next();
                    require(id.length() >= 1 && id.length() <= 512);
                    int opacity = map.getInt(id);
                    require(opacity >= 0 && opacity <= 100);
                }
                value = v;
            } else if (followKeys.contains(k)) {
                require(v instanceof String
                    && ((((String) v).length() == 0) || WidgetSpacing.IDS.contains(v)));
                value = v;
            } else if (widgetLayoutKeys.contains(k)) {
                require(v instanceof String && ((((String) v).length() == 0) || "grid".equals(v)
                    || "stack".equals(v) || "minimal".equals(v)));
                value = v;
            } else if (widgetTargetKeys.contains(k)) {
                require(v instanceof String && ((((String) v).length() == 0) || WidgetTargets.NONE.equals(v)
                    || (((String) v).length() <= 512 && ((String) v).indexOf('/') >= 0)));
                value = v;
            } else if (text.contains(k)) {
                require(v instanceof String);
                String s = (String) v;
                require(s.length() <= 4096);
                if ("lang".equals(k)) require((s.length() == 0) || Languages.tags.contains(s));
                if ("motion.openStyle".equals(k) || "motion.closeStyle".equals(k)) {
                    MotionStyle parsed = MotionStyle.fromNameOrNull(s);
                    require(parsed != null);
                    value = parsed.name();
                } else {
                    value = v;
                }
            } else if ("hidden".equals(k) || "removedAll".equals(k)) {
                require(v instanceof JSONArray);
                JSONArray arr = (JSONArray) v;
                require(arr.length() <= 4096);
                LinkedHashSet<String> set = new LinkedHashSet<String>();
                for (int i = 0; i < arr.length(); i++) {
                    String id = (String) arr.get(i);
                    require(id.indexOf('/') >= 0 && id.length() <= 512);
                    set.add(id);
                }
                value = set;
            } else if ("drawerOrder".equals(k)) {
                require(v instanceof JSONArray);
                JSONArray arr = (JSONArray) v;
                require(arr.length() <= 4096);
                LinkedHashSet<String> known = new LinkedHashSet<String>();
                for (int i = 0; i < arr.length(); i++) {
                    Object item = arr.get(i);
                    require(item instanceof String);
                    String s = (String) item;
                    require((s.length() == 0) || (s.length() <= 512 && s.indexOf('/') >= 0 && known.add(s)));
                }
                value = v.toString();
            } else if ("readings".equals(k)) {
                require(v instanceof JSONObject);
                JSONObject readings = (JSONObject) v;
                require(readings.length() <= 4096);
                Iterator<String> ids = readings.keys();
                while (ids.hasNext()) {
                    String id = ids.next();
                    require(id.length() <= 512 && id.indexOf('/') >= 0);
                    require(readings.getString(id).length() <= 96);
                }
                value = v.toString();
            } else if ("tiles".equals(k) || "tilesAll".equals(k)) {
                require(v instanceof JSONArray);
                ArrayList<Tile> parsed = Tile.parse((JSONArray) v);
                JSONArray normalized = new JSONArray();
                for (int i = 0; i < parsed.size(); i++) normalized.put(parsed.get(i).json());
                value = normalized.toString();
            } else {
                require(v instanceof JSONArray);
                JSONArray arr = (JSONArray) v;
                require(arr.length() <= 64);
                if (k.startsWith("widgets.clock.padding.")) {
                    require(arr.length() == 4);
                    for (int i = 0; i < 4; i++) {
                        int iv = arr.getInt(i);
                        require(iv >= 0 && iv <= 450);
                    }
                } else {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject block = arr.getJSONObject(i);
                        require(block.getString("pattern").length() <= 128
                            && block.toString().length() < 8192);
                    }
                }
                value = v.toString();
            }
            output.put(k, value);
        }
        return output;
    }

    /**
     * Validate the compact local preset list. Each preset stores a portable flat object
     * (the same JSON-native value conventions as a v1 desktop object), never a nested
     * preset list. Snapshot values are applied as a full replacement by Presets.
     */
    public static String validatePresets(String raw) throws Exception {
        require(raw.length() <= LIMIT);
        JSONArray arr = new JSONArray(raw);
        require(arr.length() <= PRESET_LIMIT);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.getJSONObject(i);
            require(item.getString("name").length() <= 80);
            require(item.optLong("time", 0L) >= 0L);
            JSONObject values = item.getJSONObject("values");
            require(!values.has("local_presets"));
            decodeFields(values, false);
        }
        return raw;
    }

    /** Apply only the named fields; unselected fields are left untouched. */
    public static void applySelected(SharedPreferences p, Map<String, ?> data, Set<String> fields) {
        SharedPreferences.Editor edit = p.edit();
        for (Map.Entry<String, ?> entry : data.entrySet()) {
            String k = entry.getKey();
            if (!fields.contains(k)) continue;
            putPreference(edit, k, entry.getValue());
        }
        Compat.applyPrefs(edit);
    }

    /** Legacy full replacement, retained for old import callers and tests. */
    public static void apply(SharedPreferences p, Map<String, ?> data) {
        SharedPreferences.Editor edit = p.edit();
        for (String k : p.getAll().keySet()) if (portable(k)) edit.remove(k);
        for (Map.Entry<String, ?> entry : data.entrySet()) {
            putPreference(edit, entry.getKey(), entry.getValue());
        }
        Compat.applyPrefs(edit);
    }

    private static void putPreference(SharedPreferences.Editor edit, String key, Object value) {
        if (value instanceof Integer) {
            edit.putInt(key, ((Integer) value).intValue());
        } else if (value instanceof Boolean) {
            edit.putBoolean(key, ((Boolean) value).booleanValue());
        } else if (value instanceof String) {
            edit.putString(key, (String) value);
        } else if (value instanceof Set<?>) {
            LinkedHashSet<String> strings = new LinkedHashSet<String>();
            for (Object item : (Set<?>) value) {
                if (item instanceof String) strings.add((String) item);
            }
            Compat.putStringSet(edit, key, strings);
        }
    }
}
