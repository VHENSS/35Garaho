package zes.grh.core.grid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public final class Tile {
    public static final class Size {
        public final int w;
        public final int h;

        public Size(int w, int h) {
            this.w = w;
            this.h = h;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Size)) return false;
            Size other = (Size) o;
            return w == other.w && h == other.h;
        }

        @Override
        public int hashCode() {
            return 31 * w + h;
        }

        @Override
        public String toString() {
            return w + "x" + h;
        }
    }

    private static final Pattern COMPONENT = Pattern.compile("[a-zA-Z0-9_.]+/[a-zA-Z0-9_$.]+");
    private static final Set<String> BUILT_INS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("clock", "calendar", "alarm", "weather", "music", "controls", "control_center", "drawer", "settings")
    ));

    private static final List<Size> SIZES_WIDGET = Collections.unmodifiableList(Arrays.asList(
            new Size(1, 1), new Size(2, 1), new Size(1, 2), new Size(3, 1), new Size(1, 3),
            new Size(2, 2), new Size(3, 2), new Size(2, 3), new Size(4, 2), new Size(2, 4),
            new Size(3, 3), new Size(4, 4)
    ));
    private static final List<Size> SIZES_MUSIC = Collections.unmodifiableList(Arrays.asList(
            new Size(1, 1), new Size(2, 1), new Size(3, 1), new Size(2, 2), new Size(3, 2), new Size(4, 2), new Size(4, 4)
    ));
    private static final List<Size> SIZES_CONTROLS = Collections.unmodifiableList(Arrays.asList(
            new Size(1, 1), new Size(2, 1), new Size(3, 1), new Size(2, 2), new Size(4, 2)
    ));
    private static final List<Size> SIZES_GLYPH = Collections.unmodifiableList(Arrays.asList(
            new Size(1, 1), new Size(2, 1), new Size(1, 2), new Size(2, 2)
    ));
    private static final List<Size> SIZES_APP = Collections.unmodifiableList(Arrays.asList(
            new Size(1, 1), new Size(2, 1), new Size(1, 2), new Size(3, 1), new Size(1, 3),
            new Size(2, 2), new Size(3, 2), new Size(2, 3), new Size(4, 2), new Size(2, 4),
            new Size(3, 3), new Size(4, 4), new Size(8, 8)
    ));

    public final String id;
    public int w;
    public int h;
    public int col;
    public int row;
    // A real space position can be (-1, -1). Only absence means "use the regular layout".
    public Integer spaceX;
    public Integer spaceY;

    public Tile(String id) {
        this(id, 2, 2, -1, -1, null, null);
    }

    public Tile(String id, int w, int h) {
        this(id, w, h, -1, -1, null, null);
    }

    public Tile(String id, int w, int h, int col, int row) {
        this(id, w, h, col, row, null, null);
    }

    public Tile(String id, int w, int h, int col, int row, Integer spaceX, Integer spaceY) {
        this.id = id;
        this.w = w;
        this.h = h;
        this.col = col;
        this.row = row;
        this.spaceX = spaceX;
        this.spaceY = spaceY;
    }

    public Tile copy() {
        return new Tile(id, w, h, col, row, spaceX, spaceY);
    }

    public Tile copyWithSize(int newW, int newH) {
        return new Tile(id, newW, newH, col, row, spaceX, spaceY);
    }

    public boolean isApp() {
        return id.indexOf('/') >= 0;
    }

    public List<Size> sizes() {
        if ("clock".equals(id) || "calendar".equals(id) || "alarm".equals(id) || "weather".equals(id)) {
            return SIZES_WIDGET;
        }
        if ("music".equals(id)) {
            return SIZES_MUSIC;
        }
        if ("controls".equals(id)) {
            return SIZES_CONTROLS;
        }
        // The drawer and settings glyphs stay compact; installed app tiles support
        // horizontal (2x1, 4x2) and vertical (1x2, 2x4) rectangles plus squares.
        if ("drawer".equals(id) || "settings".equals(id)) {
            return SIZES_GLYPH;
        }
        return SIZES_APP;
    }

    public boolean supportsSize(int width, int height) {
        List<Size> list = sizes();
        for (int i = 0; i < list.size(); i++) {
            Size s = list.get(i);
            if (s.w == width && s.h == height) return true;
        }
        return false;
    }

    public JSONObject json() {
        try {
            JSONObject obj = new JSONObject()
                    .put("id", id)
                    .put("w", w)
                    .put("h", h)
                    .put("x", col)
                    .put("y", row);
            if (spaceX != null && spaceY != null) {
                obj.put("spaceX", spaceX.intValue()).put("spaceY", spaceY.intValue());
            }
            return obj;
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean supportedId(String id) {
        if (!id.startsWith("widget/")) {
            return BUILT_INS.contains(id) || COMPONENT.matcher(id).matches();
        }
        String suffix = id.substring(7);
        int hostId;
        try {
            hostId = Integer.parseInt(suffix);
        } catch (NumberFormatException e) {
            return false;
        }
        return hostId > 0 && id.equals("widget/" + hostId);
    }

    private static Integer coordinate(JSONObject j, String key) throws JSONException {
        if (!j.has(key)) return null;
        Object value = j.get(key);
        if (!(value instanceof Integer)) {
            throw new IllegalArgumentException("Invalid space coordinate: " + key);
        }
        int v = ((Integer) value).intValue();
        if (v < -Layout.MAX_SPACE_CELL || v > Layout.MAX_SPACE_CELL) {
            throw new IllegalArgumentException("Space coordinate out of range: " + key);
        }
        return Integer.valueOf(v);
    }

    public static ArrayList<Tile> parse(JSONArray a) throws JSONException {
        if (a.length() > 4096) {
            throw new IllegalArgumentException("Tile array exceeds limit");
        }
        HashSet<String> seen = new HashSet<String>();
        ArrayList<Tile> list = new ArrayList<Tile>(a.length());
        for (int i = 0; i < a.length(); i++) {
            JSONObject j = a.getJSONObject(i);
            Tile t = new Tile(
                    j.getString("id"),
                    j.getInt("w"),
                    j.getInt("h"),
                    j.getInt("x"),
                    j.getInt("y"),
                    coordinate(j, "spaceX"),
                    coordinate(j, "spaceY")
            );
            if (t.id.length() < 1 || t.id.length() > 512 || !seen.add(t.id)) {
                throw new IllegalArgumentException("Invalid or duplicate tile id: " + t.id);
            }
            if (!supportedId(t.id) || (t.spaceX == null) != (t.spaceY == null)) {
                throw new IllegalArgumentException("Unsupported tile or mismatched space coordinates: " + t.id);
            }
            if (!t.supportsSize(t.w, t.h) || t.col < -1 || t.col > 20000 || t.row < -1 || t.row > 15) {
                throw new IllegalArgumentException("Invalid tile geometry: " + t.id);
            }
            list.add(t);
        }
        return list;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Tile)) return false;
        Tile other = (Tile) o;
        return w == other.w && h == other.h && col == other.col && row == other.row
                && (id == null ? other.id == null : id.equals(other.id))
                && (spaceX == null ? other.spaceX == null : spaceX.equals(other.spaceX))
                && (spaceY == null ? other.spaceY == null : spaceY.equals(other.spaceY));
    }

    @Override
    public int hashCode() {
        int result = id != null ? id.hashCode() : 0;
        result = 31 * result + w;
        result = 31 * result + h;
        result = 31 * result + col;
        result = 31 * result + row;
        result = 31 * result + (spaceX != null ? spaceX.hashCode() : 0);
        result = 31 * result + (spaceY != null ? spaceY.hashCode() : 0);
        return result;
    }

    @Override
    public String toString() {
        return "Tile(id=" + id + ", w=" + w + ", h=" + h + ", col=" + col + ", row=" + row
                + ", spaceX=" + spaceX + ", spaceY=" + spaceY + ")";
    }
}
