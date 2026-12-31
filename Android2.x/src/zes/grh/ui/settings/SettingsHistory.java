package zes.grh.ui.settings;

import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.compat.Compat;
import zes.grh.ui.launcher.Home;

/**
 * Small undo history for settings commits. Before a Save applies, the previous values
 * are recorded; "Restore previous version" reapplies the latest snapshot and consumes
 * it. Kept in the local SharedPreferences as JSON (at most 5 snapshots).
 */
public final class SettingsHistory {
    public static final String KEY = "settings_history";
    private static final int MAX = 5;

    private static final int LIMIT = 512 * 1024;
    private static final int ENTRY_LIMIT = 128 * 1024;

    private SettingsHistory() {}

    /** Old builds serialized history inside itself. Discard only unusable undo data. */
    public static void trimLegacy(SharedPreferences prefs) {
        Object raw = prefs.getAll().get(KEY);
        if (raw == null) return;
        if (!(raw instanceof String) || ((String) raw).length() > LIMIT) {
            Compat.applyPrefs(prefs.edit().remove(KEY));
        }
    }

    private static JSONArray previous(String raw) {
        if (raw == null || raw.length() > LIMIT) return new JSONArray();
        JSONArray parsed;
        try {
            parsed = new JSONArray(raw);
        } catch (Throwable t) {
            return new JSONArray();
        }
        JSONArray clean = new JSONArray();
        int count = Math.min(parsed.length(), MAX);
        for (int i = 0; i < count; i++) {
            JSONObject entry = parsed.optJSONObject(i);
            if (entry == null) continue;
            JSONObject fields = entry.optJSONObject("prefs");
            if (fields == null) continue;
            fields.remove(KEY);
            fields.remove("local_presets");
            if (fields.length() > 0) {
                clean.put(entry);
            }
        }
        return clean;
    }

    public static void recordCurrent(Home home) {
        record(home, home.p.getAll());
    }

    public static String append(String raw, Map<String, ?> values) {
        try {
            JSONObject fields = new JSONObject();
            int budget = ENTRY_LIMIT;
            for (Map.Entry<String, ?> entry : values.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                // Exclude history and the independent local preset library from every snapshot.
                if (key == null || KEY.equals(key) || "local_presets".equals(key) || value == null) {
                    continue;
                }
                budget -= key.length() + 12;
                if (value instanceof String) {
                    budget -= ((String) value).length();
                } else if (value instanceof Set<?>) {
                    for (Object s : (Set<?>) value) {
                        if (s instanceof String) {
                            budget -= ((String) s).length() + 3;
                        }
                    }
                }
                if (budget < 0) return null;

                if (value instanceof Set<?>) {
                    JSONArray arr = new JSONArray();
                    for (Object s : (Set<?>) value) {
                        arr.put(s);
                    }
                    fields.put(key, arr);
                } else if (value instanceof Float) {
                    float f = ((Float) value).floatValue();
                    if (!Float.isNaN(f) && !Float.isInfinite(f)) {
                        fields.put(key, (double) f);
                    } else {
                        return null;
                    }
                } else {
                    fields.put(key, value);
                }
            }
            if (fields.length() == 0) return null;

            JSONObject item = new JSONObject()
                .put("time", System.currentTimeMillis())
                .put("prefs", fields);
            JSONArray history = previous(raw);
            JSONArray result = new JSONArray().put(item);
            int size = item.toString().length() + 2;
            if (size > ENTRY_LIMIT) return null;

            int keep = Math.min(history.length(), MAX - 1);
            for (int i = 0; i < keep; i++) {
                JSONObject old = history.getJSONObject(i);
                size += old.toString().length() + 1;
                if (size > LIMIT) break;
                result.put(old);
            }
            return result.toString();
        } catch (JSONException e) {
            return null;
        }
    }

    public static void record(Home home, Map<String, ?> previous) {
        Object rawObj = home.p.getAll().get(KEY);
        String raw = (rawObj instanceof String) ? (String) rawObj : "[]";
        String next = append(raw, previous);
        if (next == null) return;
        Compat.applyPrefs(home.p.edit().putString(KEY, next));
    }

    /** Restore the latest snapshot, consume it, and refresh the home surfaces. */
    public static boolean restoreLatest(Home home) {
        Object rawObj = home.p.getAll().get(KEY);
        String raw = (rawObj instanceof String) ? (String) rawObj : "[]";
        JSONArray arr = previous(raw);
        if (arr.length() == 0) return false;

        try {
            JSONObject entry = arr.getJSONObject(0);
            JSONObject prefs = entry.optJSONObject("prefs");
            if (prefs == null) prefs = new JSONObject();

            SharedPreferences.Editor e = home.p.edit();
            for (String key : home.p.getAll().keySet()) {
                if (!KEY.equals(key) && !"local_presets".equals(key)) {
                    e.remove(key);
                }
            }

            Iterator<String> keys = prefs.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object v = prefs.get(key);
                if (v instanceof String) {
                    e.putString(key, (String) v);
                } else if (v instanceof Integer) {
                    e.putInt(key, ((Integer) v).intValue());
                } else if (v instanceof Boolean) {
                    e.putBoolean(key, ((Boolean) v).booleanValue());
                } else if (v instanceof Long) {
                    e.putLong(key, ((Long) v).longValue());
                } else if (v instanceof Double) {
                    e.putFloat(key, ((Double) v).floatValue());
                } else if (v instanceof JSONArray) {
                    JSONArray jsonArr = (JSONArray) v;
                    HashSet<String> set = new HashSet<String>(jsonArr.length());
                    for (int i = 0; i < jsonArr.length(); i++) {
                        String item = jsonArr.optString(i, null);
                        if (item != null) set.add(item);
                    }
                    Compat.putStringSet(e, key, set);
                }
            }

            JSONArray rest = new JSONArray();
            for (int i = 1; i < arr.length(); i++) {
                rest.put(arr.get(i));
            }
            e.putString(KEY, rest.toString());
            Compat.applyPrefs(e);

            home.refresh();
            home.changed();
            home.board.invalidate();
            return true;
        } catch (JSONException ex) {
            return false;
        }
    }
}
