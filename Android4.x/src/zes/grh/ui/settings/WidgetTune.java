package zes.grh.ui.settings;

import android.content.SharedPreferences;
import zes.grh.compat.Compat;

/** Per-component drawing transform: scale % and offset in dp around the tile centre. */
public final class WidgetTune {
    public static final int SCALE_DEFAULT = 100;
    public static final int OFFSET_DEFAULT = 0;
    public static final int SCALE_MIN = 50;
    public static final int SCALE_MAX = 150;
    public static final int OFFSET_MIN = -80;
    public static final int OFFSET_MAX = 80;

    private WidgetTune() {}

    public static String scaleKey(String id) {
        return "widgets.tune." + id + ".scale";
    }

    public static String dxKey(String id) {
        return "widgets.tune." + id + ".dx";
    }

    public static String dyKey(String id) {
        return "widgets.tune." + id + ".dy";
    }

    public static int scale(SharedPreferences prefs, String id) {
        return Compat.clamp(prefs.getInt(scaleKey(id), SCALE_DEFAULT), SCALE_MIN, SCALE_MAX);
    }

    public static int dx(SharedPreferences prefs, String id) {
        return Compat.clamp(prefs.getInt(dxKey(id), OFFSET_DEFAULT), OFFSET_MIN, OFFSET_MAX);
    }

    public static int dy(SharedPreferences prefs, String id) {
        return Compat.clamp(prefs.getInt(dyKey(id), OFFSET_DEFAULT), OFFSET_MIN, OFFSET_MAX);
    }
}
