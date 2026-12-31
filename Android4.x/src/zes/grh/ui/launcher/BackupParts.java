package zes.grh.ui.launcher;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.widget.clock.Block;

/**
 * Full selections retain the original v2 preference representation. A sparse
 * selection travels separately, so even an older reader cannot apply it as a
 * replacement block. No unselected text or neighbouring values go into the ZIP.
 */
public final class BackupParts {
    private static final Map<String, String> composite;
    private static final List<String> sides = Collections.unmodifiableList(
        Arrays.asList("left", "top", "right", "bottom")
    );
    private static final JSONObject fieldTypes = new Block("HH:mm", 0, 0, 24).json();

    static {
        LinkedHashMap<String, String> map = new LinkedHashMap<String, String>();
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            if (leaf.keys.size() != 1) continue;
            String key = leaf.keys.get(0);
            if (key.startsWith("widgets.clock.") || "tile.opacity".equals(key)) {
                map.put(leaf.id, key);
            }
        }
        composite = Collections.unmodifiableMap(map);
    }

    private BackupParts() {}

    public static String parent(String id) {
        int idx = id.indexOf('#');
        return idx >= 0 ? id.substring(0, idx) : id;
    }

    public static Set<String> owners(Set<String> ids) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        for (String id : ids) {
            out.add(parent(id));
        }
        if (out.isEmpty() || !BackupCatalog.allIds.containsAll(out)) {
            throw new IllegalArgumentException("Invalid backup selection");
        }
        return out;
    }

    private static String initial(String key) {
        if ("tile.opacity".equals(key)) return "{}";
        if (key.contains(".padding.")) return "[0,0,0,0]";
        int dot = key.lastIndexOf('.');
        String size = dot >= 0 ? key.substring(dot + 1) : key;
        int first = Character.digit(size.charAt(0), 10);
        int last = Character.digit(size.charAt(size.length() - 1), 10);
        int k = first / 2;
        Block b = new Block("HH:mm", 4 * k, 2 * last, 24 * k);
        b.weight = 0;
        b.widthLimit = 7 * k;
        return new JSONArray().put(b.json()).toString();
    }

    private static Map<String, Object> data(String id, String key, String raw) throws JSONException {
        LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
        if ("tile.opacity".equals(key)) {
            JSONObject o = new JSONObject(raw);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(id + "#item." + k, Integer.valueOf(o.getInt(k)));
            }
        } else if (key.contains(".padding.")) {
            JSONArray values = new JSONArray(raw);
            for (int i = 0; i < sides.size(); i++) {
                out.put(id + "#edge." + sides.get(i), Integer.valueOf(values.getInt(i)));
            }
        } else {
            JSONArray blocks = new JSONArray(raw);
            if (blocks.length() > 64) {
                throw new IllegalArgumentException("Clock blocks exceed limit");
            }
            for (int i = 0; i < blocks.length(); i++) {
                JSONObject block = blocks.getJSONObject(i);
                Iterator<String> fields = fieldTypes.keys();
                while (fields.hasNext()) {
                    String field = fields.next();
                    if (block.has(field)) {
                        out.put(id + "#" + i + "." + field, block.get(field));
                    }
                }
            }
        }
        return out;
    }

    public static Set<String> choices(Set<String> ids, Map<String, ?> values) throws JSONException {
        return choices(ids, values, new JSONObject());
    }

    public static Set<String> choices(Set<String> ids, Map<String, ?> values, JSONObject sparse) throws JSONException {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        for (String id : ids) {
            String key = composite.get(id);
            Set<String> children;
            if (key == null) {
                children = Collections.emptySet();
            } else if (sparse != null && sparse.has(id)) {
                JSONObject obj = sparse.getJSONObject(id);
                LinkedHashSet<String> set = new LinkedHashSet<String>();
                Iterator<String> it = obj.keys();
                while (it.hasNext()) set.add(it.next());
                children = set;
            } else {
                Object rawObj = values != null ? values.get(key) : null;
                String raw = rawObj instanceof String ? (String) rawObj : initial(key);
                children = data(id, key, raw).keySet();
            }
            if (children.isEmpty()) out.add(id);
            else out.addAll(children);
        }
        return out;
    }

    /** Only whitelisted scalar fields can be patched. */
    public static JSONObject read(JSONObject settings, JSONObject flat) throws JSONException {
        if (settings == null || !settings.has("parts")) return new JSONObject();
        JSONObject patches = settings.getJSONObject("parts");
        Iterator<String> ids = patches.keys();
        while (ids.hasNext()) {
            String id = ids.next();
            String key = composite.get(id);
            if (key == null) throw new IllegalArgumentException("Unknown composite patch: " + id);
            if (flat.has(key)) throw new IllegalArgumentException("Duplicate composite field: " + key);
            JSONObject fields = patches.getJSONObject(id);
            if (fields.length() < 1 || fields.length() > 4096) {
                throw new IllegalArgumentException("Invalid patch field count");
            }
            Iterator<String> parts = fields.keys();
            while (parts.hasNext()) {
                String part = parts.next();
                if (!id.equals(parent(part))) throw new IllegalArgumentException("Mismatched patch parent: " + part);
                int hash = part.indexOf('#');
                String path = hash >= 0 ? part.substring(hash + 1) : "";
                int dot = path.indexOf('.');
                String group = dot >= 0 ? path.substring(0, dot) : path;
                String name = dot >= 0 ? path.substring(dot + 1) : "";
                Object value = fields.get(part);
                if ("tile.opacity".equals(key)) {
                    if (!"item".equals(group) || name.length() < 1 || name.length() > 512
                        || !(value instanceof Integer)) {
                        throw new IllegalArgumentException("Invalid opacity patch");
                    }
                    int v = ((Integer) value).intValue();
                    if (v < 0 || v > 100) throw new IllegalArgumentException("Opacity out of range");
                } else if (key.contains(".padding.")) {
                    if (!"edge".equals(group) || !sides.contains(name) || !(value instanceof Integer)) {
                        throw new IllegalArgumentException("Invalid padding patch");
                    }
                    int v = ((Integer) value).intValue();
                    if (v < 0 || v > 450) throw new IllegalArgumentException("Padding out of range");
                } else {
                    int index = Integer.parseInt(group);
                    if (index < 0 || index > 63 || !Integer.toString(index).equals(group)) {
                        throw new IllegalArgumentException("Invalid clock block index");
                    }
                    Object template = fieldTypes.get(name);
                    if (template instanceof String) {
                        if (!(value instanceof String) || ((String) value).length() > 128) {
                            throw new IllegalArgumentException("Invalid string clock field");
                        }
                    } else if (template instanceof Boolean) {
                        if (!(value instanceof Boolean)) {
                            throw new IllegalArgumentException("Invalid boolean clock field");
                        }
                    } else {
                        if (!(value instanceof Integer)) {
                            throw new IllegalArgumentException("Invalid int clock field");
                        }
                    }
                }
            }
        }
        return patches;
    }

    public static JSONObject export(Set<String> selected, Map<String, Object> desktop) throws JSONException {
        JSONObject patches = new JSONObject();
        for (String id : owners(selected)) {
            String key = composite.get(id);
            if (key == null) continue;
            Object rawObj = desktop.get(key);
            String raw = rawObj instanceof String ? (String) rawObj : initial(key);
            Map<String, Object> all = data(id, key, raw);
            LinkedHashMap<String, Object> chosen = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> e : all.entrySet()) {
                if (selected.contains(e.getKey())) chosen.put(e.getKey(), e.getValue());
            }
            if (selected.contains(id) || (chosen.size() == all.size() && !chosen.isEmpty())) {
                desktop.put(key, raw);
            } else {
                if (chosen.isEmpty()) {
                    throw new IllegalArgumentException("The selected module changed during export");
                }
                desktop.remove(key);
                JSONObject patchObj = new JSONObject();
                for (Map.Entry<String, Object> e : chosen.entrySet()) {
                    patchObj.put(e.getKey(), e.getValue());
                }
                patches.put(id, patchObj);
            }
        }
        return patches;
    }

    public static Map<String, Object> merge(
        SharedPreferences prefs,
        Map<String, Object> src,
        Set<String> selected,
        JSONObject patches
    ) throws Exception {
        Set<String> allowedFields = BackupCatalog.desktopFields(owners(selected));
        LinkedHashMap<String, Object> dst = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : src.entrySet()) {
            if (allowedFields.contains(e.getKey())) dst.put(e.getKey(), e.getValue());
        }

        for (Map.Entry<String, String> comp : composite.entrySet()) {
            String id = comp.getKey();
            String key = comp.getValue();
            boolean hasChild = selected.contains(id);
            if (!hasChild) {
                for (String s : selected) {
                    if (id.equals(parent(s))) {
                        hasChild = true;
                        break;
                    }
                }
            }
            if (!hasChild) continue;

            JSONObject fields = patches != null ? patches.optJSONObject(id) : null;
            LinkedHashMap<String, Object> all = new LinkedHashMap<String, Object>();
            if (fields != null) {
                Iterator<String> it = fields.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    all.put(k, fields.get(k));
                }
            } else {
                Object srcVal = src.get(key);
                if (!(srcVal instanceof String)) continue;
                all.putAll(data(id, key, (String) srcVal));
            }

            LinkedHashMap<String, Object> chosen;
            if (selected.contains(id)) {
                chosen = all;
            } else {
                chosen = new LinkedHashMap<String, Object>();
                for (Map.Entry<String, Object> e : all.entrySet()) {
                    if (selected.contains(e.getKey())) chosen.put(e.getKey(), e.getValue());
                }
            }
            if (fields == null && chosen.size() == all.size() && (!all.isEmpty() || selected.contains(id))) {
                continue;
            }
            dst.remove(key);
            if (chosen.isEmpty()) continue;

            String raw = prefs.getString(key, null);
            if (raw == null) raw = initial(key);
            if ("tile.opacity".equals(key)) {
                JSONObject map = new JSONObject(raw);
                for (Map.Entry<String, Object> e : chosen.entrySet()) {
                    String part = e.getKey();
                    int idx = part.indexOf("#item.");
                    String itemKey = idx >= 0 ? part.substring(idx + 6) : part;
                    map.put(itemKey, e.getValue());
                }
                dst.put(key, map.toString());
            } else {
                JSONArray list = new JSONArray(raw);
                for (Map.Entry<String, Object> e : chosen.entrySet()) {
                    String part = e.getKey();
                    int hash = part.indexOf('#');
                    String path = hash >= 0 ? part.substring(hash + 1) : "";
                    int dot = path.indexOf('.');
                    String group = dot >= 0 ? path.substring(0, dot) : path;
                    String name = dot >= 0 ? path.substring(dot + 1) : "";
                    if ("edge".equals(group)) {
                        list.put(sides.indexOf(name), e.getValue());
                    } else {
                        int index = Integer.parseInt(group);
                        // A partial patch must not create empty modules in between.
                        if (index >= list.length()) {
                            throw new IllegalArgumentException("A matching clock module is required");
                        }
                        list.getJSONObject(index).put(name, e.getValue());
                    }
                }
                dst.put(key, list.toString());
            }
        }
        Backup.decodeFields(Backup.fieldsJson(dst), false);
        return dst;
    }
}
