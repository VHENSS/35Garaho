package zes.grh.widget.weather;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Scalar JSONPath selection. Dot and bracket members, array indices (including
 * negative indices), wildcards and descendant axes. A multi-match query returns
 * the first scalar in traversal order. No scripts or evaluation of expressions.
 */
public final class JsonField {

    private JsonField() {}

    private static void req(boolean condition) {
        if (!condition) throw new IllegalArgumentException();
    }

    private static Integer parseIntOrNull(String s) {
        if (s == null || (s.length() == 0)) return null;
        try {
            return Integer.valueOf(Integer.parseInt(s));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void visit(Object node, int depth, String key, boolean quoted, boolean wildcard,
                              boolean deep, List<Object> next, int[] remaining) {
        req(depth <= 64 && --remaining[0] >= 0);
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (!deep && !wildcard) {
                child(obj.opt(key), true, depth, key, quoted, wildcard, deep, next, remaining);
            } else {
                Iterator<?> it = obj.keys();
                while (it.hasNext()) {
                    String name = (String) it.next();
                    child(obj.opt(name), wildcard || name.equals(key),
                        depth, key, quoted, wildcard, deep, next, remaining);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            Integer idx = null;
            if (!quoted) {
                Integer parsed = parseIntOrNull(key);
                if (parsed != null) {
                    int v = parsed.intValue();
                    idx = Integer.valueOf(v < 0 ? arr.length() + v : v);
                }
            }
            if (wildcard || deep) {
                int len = arr.length();
                for (int n = 0; n < len; n++) {
                    boolean matches = wildcard || (idx != null && n == idx.intValue());
                    child(arr.opt(n), matches, depth, key, quoted, wildcard, deep, next, remaining);
                }
            } else if (idx != null) {
                child(arr.opt(idx.intValue()), true, depth, key, quoted, wildcard, deep, next, remaining);
            }
        }
        req(next.size() <= 20000);
    }

    private static void child(Object value, boolean matches, int depth, String key, boolean quoted,
                              boolean wildcard, boolean deep, List<Object> next, int[] remaining) {
        if (value == null || value == JSONObject.NULL) return;
        if (matches) next.add(value);
        if (deep) visit(value, depth + 1, key, quoted, wildcard, deep, next, remaining);
    }

    public static Object select(Object root, String path) {
        if (path == null) return null;
        String p = path.trim();
        if ((p.length() == 0)) return null;
        int i = p.charAt(0) == '$' ? 1 : 0;
        List<Object> nodes = new ArrayList<Object>(1);
        nodes.add(root);
        int[] remaining = new int[]{20000};
        req(p.length() <= 512);
        while (i < p.length()) {
            boolean deep = p.startsWith("..", i);
            if (deep) {
                i += 2;
            } else if (p.charAt(i) == '.') {
                i++;
            } else {
                req(p.charAt(i) == '[' || i == 0);
            }
            req(i < p.length());
            String key;
            boolean quoted = false;
            if (p.charAt(i) == '[') {
                i++;
                req(i < p.length());
                char quote = p.charAt(i);
                quoted = quote == '\'' || quote == '"';
                if (quoted) {
                    i++;
                    StringBuilder text = new StringBuilder();
                    while (i < p.length() && p.charAt(i) != quote) {
                        if (p.charAt(i) == '\\') i++;
                        req(i < p.length());
                        text.append(p.charAt(i++));
                    }
                    key = text.toString();
                    i++;
                } else {
                    int end = p.indexOf(']', i);
                    req(end > i);
                    key = p.substring(i, end).trim();
                    req("*".equals(key) || parseIntOrNull(key) != null);
                    i = end;
                }
                req(i < p.length() && p.charAt(i++) == ']');
            } else {
                int start = i;
                while (i < p.length() && p.charAt(i) != '[' && p.charAt(i) != '.') i++;
                req(i > start);
                key = p.substring(start, i);
            }
            ArrayList<Object> next = new ArrayList<Object>();
            boolean wildcard = !quoted && "*".equals(key);
            for (int n = 0; n < nodes.size(); n++) {
                visit(nodes.get(n), 0, key, quoted, wildcard, deep, next, remaining);
            }
            nodes = next;
        }
        for (int n = 0; n < nodes.size(); n++) {
            Object candidate = nodes.get(n);
            if (!(candidate instanceof JSONObject) && !(candidate instanceof JSONArray) && candidate != JSONObject.NULL) {
                return candidate;
            }
        }
        return null;
    }

    public static WeatherModels.Report parse(String input, String place, List<String> paths) throws Exception {
        Object root = new JSONTokener(input).nextValue();
        req(root != null);
        req(paths != null && paths.size() >= 5);
        List<Object> values = new ArrayList<Object>(paths.size());
        for (int i = 0; i < paths.size(); i++) {
            values.add(select(root, paths.get(i)));
        }
        Object condVal = values.get(1);
        String raw = "";
        if (condVal != null) {
            raw = condVal.toString().trim();
            if (raw.length() > 70) raw = raw.substring(0, 70);
        }
        Integer code = parseIntOrNull(raw);
        WeatherModels.Sky sky = code != null
            ? WeatherModels.Sky.wmo(code.intValue())
            : WeatherModels.Sky.symbol(raw);
        Integer temp = WeatherModels.numeric(values.get(0));
        req(temp != null);
        String desc = (code == null || sky == WeatherModels.Sky.UNKNOWN) ? raw : "";
        return new WeatherModels.Report(
            place,
            temp,
            sky,
            WeatherModels.numeric(values.get(2)),
            WeatherModels.numeric(values.get(3)),
            WeatherModels.numeric(values.get(4)),
            null,
            Collections.<WeatherModels.Day>emptyList(),
            desc
        );
    }
}
