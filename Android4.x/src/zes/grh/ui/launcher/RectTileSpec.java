package zes.grh.ui.launcher;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;
import zes.grh.compat.Compat;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Fully customizable per-size layout specification for rectangular software app tiles
 * (2x1, 4x2, 1x2, 2x4). Uses the same integer grid + hundredth fine-offset model
 * as the clock editor (16x8 for horizontal tiles, 8x16 for vertical tiles).
 */
public final class RectTileSpec {

    public static final List<String> SIZES = Collections.unmodifiableList(
        Arrays.asList("2x1", "4x2", "1x2", "2x4")
    );
    public static final List<String> LABELS = Collections.unmodifiableList(
        Arrays.asList("2 \u00d7 1", "4 \u00d7 2", "1 \u00d7 2", "2 \u00d7 4")
    );

    public final String key;
    public final int cols;
    public final int rows;
    public final int gx;
    public final int gy;

    public boolean iconVisible;
    public int iconX;
    public int iconY;
    public int iconFineX;
    public int iconFineY;
    public int iconSize;
    public int iconOpacity;

    public boolean labelVisible;
    public int labelX;
    public int labelY;
    public int labelFineX;
    public int labelFineY;
    public int labelDir;
    public int labelAlign;
    public int labelWeight;
    public int labelSize;
    public int labelWidth;
    public int labelMaxLines;
    public int labelLeading;
    public int labelOpacity;

    public RectTileSpec(
        String key, int cols, int rows, int gx, int gy,
        boolean iconVisible, int iconX, int iconY, int iconFineX, int iconFineY, int iconSize, int iconOpacity,
        boolean labelVisible, int labelX, int labelY, int labelFineX, int labelFineY,
        int labelDir, int labelAlign, int labelWeight, int labelSize, int labelWidth,
        int labelMaxLines, int labelLeading, int labelOpacity
    ) {
        this.key = key;
        this.cols = cols;
        this.rows = rows;
        this.gx = gx;
        this.gy = gy;
        this.iconVisible = iconVisible;
        this.iconX = iconX;
        this.iconY = iconY;
        this.iconFineX = iconFineX;
        this.iconFineY = iconFineY;
        this.iconSize = iconSize;
        this.iconOpacity = iconOpacity;
        this.labelVisible = labelVisible;
        this.labelX = labelX;
        this.labelY = labelY;
        this.labelFineX = labelFineX;
        this.labelFineY = labelFineY;
        this.labelDir = labelDir;
        this.labelAlign = labelAlign;
        this.labelWeight = labelWeight;
        this.labelSize = labelSize;
        this.labelWidth = labelWidth;
        this.labelMaxLines = labelMaxLines;
        this.labelLeading = labelLeading;
        this.labelOpacity = labelOpacity;
    }

    public RectTileSpec copy() {
        return new RectTileSpec(
            key, cols, rows, gx, gy,
            iconVisible, iconX, iconY, iconFineX, iconFineY, iconSize, iconOpacity,
            labelVisible, labelX, labelY, labelFineX, labelFineY, labelDir, labelAlign,
            labelWeight, labelSize, labelWidth, labelMaxLines, labelLeading, labelOpacity
        );
    }

    public void resetToDefault() {
        RectTileSpec d = defaultFor(key);
        iconVisible = d.iconVisible;
        iconX = d.iconX;
        iconY = d.iconY;
        iconFineX = d.iconFineX;
        iconFineY = d.iconFineY;
        iconSize = d.iconSize;
        iconOpacity = d.iconOpacity;
        labelVisible = d.labelVisible;
        labelX = d.labelX;
        labelY = d.labelY;
        labelFineX = d.labelFineX;
        labelFineY = d.labelFineY;
        labelDir = d.labelDir;
        labelAlign = d.labelAlign;
        labelWeight = d.labelWeight;
        labelSize = d.labelSize;
        labelWidth = d.labelWidth;
        labelMaxLines = d.labelMaxLines;
        labelLeading = d.labelLeading;
        labelOpacity = d.labelOpacity;
    }

    public String toJsonString() {
        try {
            return new JSONObject()
                .put("iv", iconVisible)
                .put("ix", Compat.clamp(iconX, 0, gx))
                .put("iy", Compat.clamp(iconY, 0, gy))
                .put("ifx", Compat.clamp(iconFineX, -100, 100))
                .put("ify", Compat.clamp(iconFineY, -100, 100))
                .put("is", Compat.clamp(iconSize, 15, 120))
                .put("io", Compat.clamp(iconOpacity, 0, 100))
                .put("lv", labelVisible)
                .put("lx", Compat.clamp(labelX, 0, gx))
                .put("ly", Compat.clamp(labelY, 0, gy))
                .put("lfx", Compat.clamp(labelFineX, -100, 100))
                .put("lfy", Compat.clamp(labelFineY, -100, 100))
                .put("ld", Compat.clamp(labelDir, 0, 1))
                .put("la", Compat.clamp(labelAlign, 0, 2))
                .put("lw", Compat.clamp(labelWeight, 0, 4))
                .put("ls", Compat.clamp(labelSize, 8, 60))
                .put("lwl", Compat.clamp(labelWidth, 1, Math.max(gx, gy)))
                .put("lml", Compat.clamp(labelMaxLines, 1, 6))
                .put("ll", Compat.clamp(labelLeading, 60, 220))
                .put("lo", Compat.clamp(labelOpacity, 0, 100))
                .toString();
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    public void save(SharedPreferences prefs) {
        Compat.applyPrefs(prefs.edit().putString(prefKey(key), toJsonString()));
    }

    public static String prefKey(String sizeKey) {
        return "tile.layout." + sizeKey;
    }

    public static String sizeKeyFor(int w, int h) {
        if (w == 2 && h == 1) return "2x1";
        if (w == 4 && h == 2) return "4x2";
        if (w == 1 && h == 2) return "1x2";
        if (w == 2 && h == 4) return "2x4";
        return null;
    }

    public static RectTileSpec defaultFor(String sizeKey) {
        if ("2x1".equals(sizeKey)) {
            return new RectTileSpec(
                "2x1", 2, 1, 16, 8,
                true, 3, 4, 0, 0, 56, 100,
                true, 6, 4, 0, 0,
                0, 0, 2, 27, 9, 1, 115, 100
            );
        }
        if ("4x2".equals(sizeKey)) {
            return new RectTileSpec(
                "4x2", 4, 2, 16, 8,
                true, 3, 4, 0, 0, 52, 100,
                true, 6, 4, 0, 0,
                0, 0, 2, 22, 9, 2, 118, 100
            );
        }
        if ("1x2".equals(sizeKey)) {
            return new RectTileSpec(
                "1x2", 1, 2, 8, 16,
                true, 4, 3, 0, 0, 62, 100,
                true, 4, 10, 0, 0,
                1, 1, 2, 24, 9, 6, 116, 100
            );
        }
        return new RectTileSpec(
            "2x4", 2, 4, 8, 16,
            true, 4, 4, 0, 0, 52, 100,
            true, 4, 10, 0, 0,
            1, 1, 2, 20, 9, 6, 118, 100
        );
    }

    public static RectTileSpec load(SharedPreferences prefs, String sizeKey) {
        RectTileSpec base = defaultFor(sizeKey);
        String raw = prefs.getString(prefKey(sizeKey), null);
        if (raw == null) return base;
        RectTileSpec parsed = parse(sizeKey, raw);
        return parsed != null ? parsed : base;
    }

    public static RectTileSpec parse(String sizeKey, String raw) {
        try {
            RectTileSpec base = defaultFor(sizeKey);
            if (raw == null || (raw.trim().length() == 0)) return base;
            JSONObject o = new JSONObject(raw);
            int maxSpan = Math.max(base.gx, base.gy);
            return new RectTileSpec(
                base.key, base.cols, base.rows, base.gx, base.gy,
                o.optBoolean("iv", base.iconVisible),
                Compat.clamp(o.optInt("ix", base.iconX), 0, base.gx),
                Compat.clamp(o.optInt("iy", base.iconY), 0, base.gy),
                Compat.clamp(o.optInt("ifx", base.iconFineX), -100, 100),
                Compat.clamp(o.optInt("ify", base.iconFineY), -100, 100),
                Compat.clamp(o.optInt("is", base.iconSize), 15, 120),
                Compat.clamp(o.optInt("io", base.iconOpacity), 0, 100),
                o.optBoolean("lv", base.labelVisible),
                Compat.clamp(o.optInt("lx", base.labelX), 0, base.gx),
                Compat.clamp(o.optInt("ly", base.labelY), 0, base.gy),
                Compat.clamp(o.optInt("lfx", base.labelFineX), -100, 100),
                Compat.clamp(o.optInt("lfy", base.labelFineY), -100, 100),
                Compat.clamp(o.optInt("ld", base.labelDir), 0, 1),
                Compat.clamp(o.optInt("la", base.labelAlign), 0, 2),
                Compat.clamp(o.optInt("lw", base.labelWeight), 0, 4),
                Compat.clamp(o.optInt("ls", base.labelSize), 8, 60),
                Compat.clamp(o.optInt("lwl", base.labelWidth), 1, maxSpan),
                Compat.clamp(o.optInt("lml", base.labelMaxLines), 1, 6),
                Compat.clamp(o.optInt("ll", base.labelLeading), 60, 220),
                Compat.clamp(o.optInt("lo", base.labelOpacity), 0, 100)
            );
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void checkBool(JSONObject o, String k) throws JSONException {
        if (o.has(k)) {
            if (!(o.get(k) instanceof Boolean)) throw new IllegalArgumentException();
        }
    }

    private static void checkNum(JSONObject o, String k, int lo, int hi) throws JSONException {
        if (o.has(k)) {
            Object v = o.get(k);
            if (!(v instanceof Integer)) throw new IllegalArgumentException();
            int n = ((Integer) v).intValue();
            if (n < lo || n > hi) throw new IllegalArgumentException();
        }
    }

    /** Strict validation used by Backup decode before accepting imported JSON. */
    public static void validateJson(String sizeKey, String raw) throws Exception {
        if (raw == null || raw.length() > 2048) throw new IllegalArgumentException();
        if ((raw.length() == 0)) return;
        JSONObject o = new JSONObject(raw);
        RectTileSpec d = defaultFor(sizeKey);
        int maxSpan = Math.max(d.gx, d.gy);
        checkBool(o, "iv");
        checkBool(o, "lv");
        checkNum(o, "ix", 0, d.gx);
        checkNum(o, "iy", 0, d.gy);
        checkNum(o, "ifx", -100, 100);
        checkNum(o, "ify", -100, 100);
        checkNum(o, "is", 15, 120);
        checkNum(o, "io", 0, 100);
        checkNum(o, "lx", 0, d.gx);
        checkNum(o, "ly", 0, d.gy);
        checkNum(o, "lfx", -100, 100);
        checkNum(o, "lfy", -100, 100);
        checkNum(o, "ld", 0, 1);
        checkNum(o, "la", 0, 2);
        checkNum(o, "lw", 0, 4);
        checkNum(o, "ls", 8, 60);
        checkNum(o, "lwl", 1, maxSpan);
        checkNum(o, "lml", 1, 6);
        checkNum(o, "ll", 60, 220);
        checkNum(o, "lo", 0, 100);
    }
}
