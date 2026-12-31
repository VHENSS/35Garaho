package zes.grh.garaho;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import zes.grh.core.anim.MotionSpec;

/** Pure-Java API 4+ Tablet-to-Garaho Backup Migration Engine. */
public final class BackupMigration {
    public static final class Report {
        public final Map<String, Object> prefs;
        public final List<String> notes;
        public Report(Map<String, Object> p, List<String> n) { this.prefs = p; this.notes = n; }
    }

    public static Report migrate(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<String, Object>(raw);
        List<String> notes = new ArrayList<String>();
        boolean wasPaged = Boolean.TRUE.equals(out.get("paged"));
        boolean wasInf = Boolean.TRUE.equals(out.get("board.infinite"));
        int oldCols = out.get("cols") instanceof Integer ? ((Integer) out.get("cols")).intValue() : 3;
        int oldRows = out.get("rows") instanceof Integer ? ((Integer) out.get("rows")).intValue() : 4;
        int targetCols = oldCols > 4 ? 3 : Math.max(1, Math.min(8, oldCols));
        int targetRows = oldCols > 4 ? 4 : Math.max(1, Math.min(8, oldRows));
        if (wasPaged || wasInf) notes.add("Converted horizontal/infinite tablet canvas -> vertical scroll.");
        out.put("paged", Boolean.FALSE);
        out.put("board.infinite", Boolean.FALSE);
        out.put("vertical", Boolean.TRUE);
        out.put("board.autoCompact", Boolean.FALSE);
        if (oldCols != targetCols || oldRows != targetRows) {
            notes.add("Adapted tablet grid " + oldCols + "x" + oldRows + " -> " + targetCols + "x" + targetRows + ".");
        }
        out.put("cols", Integer.valueOf(targetCols));
        out.put("rows", Integer.valueOf(targetRows));

        Object dm = out.get("drawerMode");
        if (dm instanceof Integer && ((Integer) dm).intValue() == 2) {
            out.put("drawerMode", Integer.valueOf(0));
            notes.add("Converted removed Icon-Color sort -> Reading sort.");
        }
        Object preset = out.get("motion.preset");
        if (preset instanceof Integer && ((Integer) preset).intValue() >= MotionSpec.PRESETS.length) {
            int p0 = out.get("motion.p0") instanceof Integer ? ((Integer) out.get("motion.p0")).intValue() : 200;
            int p1 = out.get("motion.p1") instanceof Integer ? ((Integer) out.get("motion.p1")).intValue() : 800;
            int p2 = out.get("motion.p2") instanceof Integer ? ((Integer) out.get("motion.p2")).intValue() : 250;
            int p3 = out.get("motion.p3") instanceof Integer ? ((Integer) out.get("motion.p3")).intValue() : 1000;
            out.put("motion.preset", Integer.valueOf(MotionSpec.closestPreset(p0, p1, p2, p3)));
            notes.add("Mapped custom Bezier curve -> closest keypad easing preset.");
        }
        Object wx = out.get("weather.source");
        if (wx instanceof Integer && ((Integer) wx).intValue() == 2) {
            out.put("weather.source", Integer.valueOf(0));
            notes.add("Replaced removed MET weather source -> Open-Meteo.");
        }
        return new Report(out, notes);
    }
}
