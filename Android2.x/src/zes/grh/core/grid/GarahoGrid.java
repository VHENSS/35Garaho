package zes.grh.core.grid;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import zes.grh.compat.Compat;

/**
 * Pure-Java API 4+ Garaho Portrait Vertical Grid & Preset Builder.
 */
public final class GarahoGrid {
    public static final int DEFAULT_COLS = 3;
    public static final int DEFAULT_ROWS = 4;

    public static final int PRESET_CLOCK_FIRST = 0;
    public static final int PRESET_APP_FIRST = 1;
    public static final int PRESET_INFO_FIRST = 2;
    public static final int PRESET_MINIMAL_TRANSPARENT = 3;

    public static void ensureDefaults(SharedPreferences prefs) {
        if (prefs.getBoolean("garaho.grid.init", false)) return;
        SharedPreferences.Editor e = prefs.edit();
        e.putBoolean("garaho.grid.init", true);
        e.putBoolean("vertical", true);
        e.putBoolean("paged", false);
        e.putBoolean("board.infinite", false);
        e.putBoolean("board.autoCompact", false);
        if (!prefs.contains("cols")) e.putInt("cols", DEFAULT_COLS);
        if (!prefs.contains("rows")) e.putInt("rows", DEFAULT_ROWS);
        if (!prefs.contains("top")) e.putInt("top", 6);
        if (!prefs.contains("bottom")) e.putInt("bottom", 6);
        if (!prefs.contains("left")) e.putInt("left", 6);
        if (!prefs.contains("right")) e.putInt("right", 6);
        if (!prefs.contains("gapX")) e.putInt("gapX", 6);
        if (!prefs.contains("gapY")) e.putInt("gapY", 6);
        Compat.apply(e);
    }

    public static Tile.Size mapSizeForColumns(Tile tile, int cols) {
        int c = Math.max(1, Math.min(8, cols));
        int w = tile.w;
        int h = tile.h;
        boolean odd = (c % 2) != 0;
        if (tile.isApp()) {
            int nw = Math.min(w, c);
            int nh = Math.min(h, 4);
            if (w == 4 && h == 2) { nw = odd ? Math.min(3, c) : Math.min(4, c); nh = 2; }
            else if (w == 2 && h == 4) { nw = Math.min(2, c); nh = odd ? 3 : 4; }
            else if (w >= 4 && h >= 4) { nw = Math.min(2, c); nh = 2; }
            return new Tile.Size(Math.max(1, nw), Math.max(1, nh));
        }
        int nw, nh;
        if (odd) {
            if (w == 4 && h == 4) { nw = c >= 3 ? 3 : 2; nh = nw; }
            else if (w == 4 && h == 2) { nw = c >= 3 ? 3 : 2; nh = c >= 3 ? 2 : 1; }
            else if (w == 2 && h == 4) { nw = Math.min(2, c); nh = 3; }
            else { nw = Math.min(w, c); nh = Math.min(h, 3); }
        } else {
            if (w == 4 && h == 4) { nw = c >= 4 ? 3 : 2; nh = nw; }
            else if (w == 4 && h == 2) { nw = c >= 4 ? 4 : 2; nh = c >= 4 ? 2 : 1; }
            else if (w == 2 && h == 4) { nw = Math.min(2, c); nh = c >= 2 ? 4 : 2; }
            else { nw = Math.min(w, c); nh = Math.min(h, 4); }
        }
        return new Tile.Size(Math.max(1, Math.min(nw, c)), Math.max(1, nh));
    }

    public static ArrayList<Tile> buildDefaultLayoutByIds(List<String> installedIds, int preset) {
        ArrayList<Tile> out = new ArrayList<Tile>();
        String phone = findApp(installedIds, new String[] { "dialer", "telecom", "phone", "contacts" });
        String camera = findApp(installedIds, new String[] { "camera", "cam" });
        String mail = findApp(installedIds, new String[] { "mail", "mms", "messaging", "sms" });
        String browser = findApp(installedIds, new String[] { "browser", "chrome" });

        if (preset == PRESET_APP_FIRST) {
            out.add(new Tile("clock", 3, 1, 0, 0));
            int col = 0, row = 1;
            String[] picks = new String[] { phone, mail, browser, camera, "control_center", "music", "weather", "calendar", "settings" };
            for (int i = 0; i < picks.length; i++) {
                String id = picks[i];
                if (id == null) continue;
                out.add(new Tile(id, 1, 1, col, row));
                col++; if (col >= 3) { col = 0; row++; }
            }
            return out;
        }
        if (preset == PRESET_INFO_FIRST) {
            out.add(new Tile("clock", 3, 1, 0, 0));
            out.add(new Tile("weather", 2, 1, 0, 1));
            out.add(new Tile("calendar", 1, 1, 2, 1));
            out.add(new Tile("music", 3, 1, 0, 2));
            if (phone != null) out.add(new Tile(phone, 1, 1, 0, 3));
            out.add(new Tile("control_center", 1, 1, 1, 3));
            if (camera != null) out.add(new Tile(camera, 1, 1, 2, 3));
            return out;
        }
        if (preset == PRESET_MINIMAL_TRANSPARENT) {
            out.add(new Tile("clock", 3, 2, 0, 0));
            if (phone != null) out.add(new Tile(phone, 1, 1, 0, 3));
            out.add(new Tile("control_center", 1, 1, 1, 3));
            if (camera != null) out.add(new Tile(camera, 1, 1, 2, 3));
            return out;
        }
        // Default 3x4 CLOCK_FIRST layout
        out.add(new Tile("clock", 2, 2, 0, 0));
        out.add(new Tile("calendar", 1, 1, 2, 0));
        out.add(new Tile("weather", 1, 1, 2, 1));
        out.add(new Tile("music", 3, 1, 0, 2));
        if (phone != null) out.add(new Tile(phone, 1, 1, 0, 3));
        out.add(new Tile("control_center", 1, 1, 1, 3));
        if (camera != null) out.add(new Tile(camera, 1, 1, 2, 3));
        return out;
    }

    private static String findApp(List<String> ids, String[] keys) {
        if (ids == null) return null;
        for (int k = 0; k < keys.length; k++) {
            String needle = keys[k];
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i);
                if (id != null && id.toLowerCase(Locale.US).indexOf(needle) >= 0) return id;
            }
        }
        return null;
    }
}
