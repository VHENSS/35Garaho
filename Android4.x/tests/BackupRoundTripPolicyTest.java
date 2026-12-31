import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.json.JSONObject;
import org.json.JSONArray;

import zes.grh.core.OrientationPolicy;
import zes.grh.ui.launcher.Backup;
import zes.grh.ui.launcher.BackupCatalog;
import zes.grh.ui.launcher.BackupLeaf;

/**
 * Pure-JVM round-trip checks for backup coverage of default portrait orientation,
 * Modern theme value 4, Home/Drawer text RGB, and panel motion preferences. Uses the
 * real Backup/BackupCatalog codec, real leaf ownership, and real range validation
 * with an in-memory SharedPreferences.
 *
 * Run through tests/run_b2_tests.sh (plain JVM + android.jar + org.json + a tiny
 * Looper/Handler test shim so Compat's static initialiser can load).
 */
public final class BackupRoundTripPolicyTest {
    private static int passed = 0;

    private static final String[] NEW_KEYS = new String[]{
        "ui.screenOrientation",
        "visual.textMode", "visual.textR", "visual.textG", "visual.textB",
        "drawer.textFollow", "drawer.textR", "drawer.textG", "drawer.textB",
        "motion.panelOpenStyle", "motion.panelCloseStyle", "motion.panelDuration"
    };

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static boolean isNewKey(String key) {
        if ("visual.theme".equals(key) || "tiles".equals(key) || "tilesAll".equals(key)) return true;
        for (int i = 0; i < NEW_KEYS.length; i++) if (NEW_KEYS[i].equals(key)) return true;
        return false;
    }

    private static Set<String> newLeafIds() {
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                if (isNewKey(leaf.keys.get(i))) ids.add(leaf.id);
            }
        }
        return ids;
    }

    private static int leafCountForKey(String key) {
        int count = 0;
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            if (leaf.keys.contains(key)) count++;
        }
        return count;
    }

    private static void catalogOwnership() {
        Set<String> allIds = new LinkedHashSet<String>();
        int keyTotal = 0;
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            allIds.add(leaf.id);
            keyTotal += leaf.keys.size();
        }
        check(allIds.size() == BackupCatalog.allIds.size() && allIds.size() == BackupCatalog.leaves.size(),
            "BackupCatalog leaf ids are unique (" + allIds.size() + " leaves)");
        for (int i = 0; i < NEW_KEYS.length; i++) {
            check(leafCountForKey(NEW_KEYS[i]) == 1,
                "exactly one backup leaf owns " + NEW_KEYS[i]);
            check(BackupCatalog.desktopFields(BackupCatalog.allIds).contains(NEW_KEYS[i]),
                NEW_KEYS[i] + " is reachable from BackupCatalog.allIds");
        }
        for (int i = 0; i < NEW_KEYS.length; i++) {
            check(Backup.portable(NEW_KEYS[i]), NEW_KEYS[i] + " is portable in the v1 codec");
        }
        check(Backup.portable("visual.theme"), "visual.theme remains portable");
        // 15 leaf ids: orientation (1), text (4), drawer text (4), panel motion (3),
        // plus the existing theme/tiles/tilesAll leaves exercised by the round-trip.
        check(newLeafIds().size() == 15,
            "new keys map to 15 leaves (12 new + existing theme/tiles/tilesAll)");

        // BYOK guard sensitivity metadata must survive across all catalog entries.
        String[] sensitiveKeys = new String[]{
            "wp:host", "wp:url", "wp:headers", "wp:active", "wp:key.QWEATHER", "wp:key.CUSTOM"
        };
        for (int i = 0; i < sensitiveKeys.length; i++) {
            BackupLeaf found = null;
            for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
                if (leaf.keys.contains(sensitiveKeys[i])) found = leaf;
            }
            check(found != null && found.sensitive,
                "BYOK sensitivity retained for " + sensitiveKeys[i]);
        }
    }

    private static void defaultValues() {
        check(Integer.valueOf(1).equals(BackupCatalog.defaultValue("ui.screenOrientation")),
            "default ui.screenOrientation = 1 (PORTRAIT)");
        check(Integer.valueOf(0).equals(BackupCatalog.defaultValue("visual.theme")),
            "default visual.theme remains 0 (Flat / LIGHT_GREY)");
        check(Integer.valueOf(0).equals(BackupCatalog.defaultValue("visual.textMode")),
            "default visual.textMode = 0 (theme default)");
        check(Integer.valueOf(21).equals(BackupCatalog.defaultValue("visual.textR"))
                && Integer.valueOf(23).equals(BackupCatalog.defaultValue("visual.textG"))
                && Integer.valueOf(26).equals(BackupCatalog.defaultValue("visual.textB")),
            "default Home text RGB = 21,23,26");
        check(Boolean.TRUE.equals(BackupCatalog.defaultValue("drawer.textFollow")),
            "default drawer.textFollow = true");
        check(Integer.valueOf(21).equals(BackupCatalog.defaultValue("drawer.textR"))
                && Integer.valueOf(23).equals(BackupCatalog.defaultValue("drawer.textG"))
                && Integer.valueOf(26).equals(BackupCatalog.defaultValue("drawer.textB")),
            "default Drawer text RGB = 21,23,26");
        check(Integer.valueOf(1).equals(BackupCatalog.defaultValue("motion.panelOpenStyle"))
                && Integer.valueOf(1).equals(BackupCatalog.defaultValue("motion.panelCloseStyle")),
            "default panel open/close style = 1 (Bottom slide)");
        check(Integer.valueOf(220).equals(BackupCatalog.defaultValue("motion.panelDuration")),
            "default motion.panelDuration = 220 ms");

        FakePrefs empty = new FakePrefs();
        check(OrientationPolicy.read(empty) == OrientationPolicy.PORTRAIT,
            "absent orientation key reads as factory PORTRAIT");
        Map<String, Object> defaults = BackupCatalog.collectDesktop(empty, newLeafIds());
        check(Integer.valueOf(1).equals(defaults.get("ui.screenOrientation"))
                && Integer.valueOf(0).equals(defaults.get("visual.theme"))
                && Boolean.TRUE.equals(defaults.get("drawer.textFollow"))
                && Integer.valueOf(220).equals(defaults.get("motion.panelDuration")),
            "collectDesktop exports effective defaults for absent new keys");
    }

    private static void roundTrip() throws Exception {
        FakePrefs a = new FakePrefs();
        a.data.put("ui.screenOrientation", Integer.valueOf(2));
        a.data.put("visual.theme", Integer.valueOf(4));
        a.data.put("visual.textMode", Integer.valueOf(1));
        a.data.put("visual.textR", Integer.valueOf(10));
        a.data.put("visual.textG", Integer.valueOf(20));
        a.data.put("visual.textB", Integer.valueOf(30));
        a.data.put("drawer.textFollow", Boolean.FALSE);
        a.data.put("drawer.textR", Integer.valueOf(111));
        a.data.put("drawer.textG", Integer.valueOf(122));
        a.data.put("drawer.textB", Integer.valueOf(133));
        a.data.put("motion.panelOpenStyle", Integer.valueOf(2));
        a.data.put("motion.panelCloseStyle", Integer.valueOf(0));
        a.data.put("motion.panelDuration", Integer.valueOf(350));
        a.data.put("tiles", "[]");
        a.data.put("tilesAll", "[]");
        a.data.put("not.a.portable.key", "must not leak");

        Set<String> ids = newLeafIds();
        Map<String, Object> desktop = BackupCatalog.collectDesktop(a, ids);
        check(Integer.valueOf(2).equals(desktop.get("ui.screenOrientation")),
            "collectDesktop exports orientation 2");
        check(Integer.valueOf(4).equals(desktop.get("visual.theme")),
            "collectDesktop exports Modern theme value 4");
        check(Integer.valueOf(1).equals(desktop.get("visual.textMode"))
                && Integer.valueOf(10).equals(desktop.get("visual.textR"))
                && Integer.valueOf(20).equals(desktop.get("visual.textG"))
                && Integer.valueOf(30).equals(desktop.get("visual.textB")),
            "collectDesktop exports Home text mode + RGB");
        check(Boolean.FALSE.equals(desktop.get("drawer.textFollow"))
                && Integer.valueOf(111).equals(desktop.get("drawer.textR"))
                && Integer.valueOf(122).equals(desktop.get("drawer.textG"))
                && Integer.valueOf(133).equals(desktop.get("drawer.textB")),
            "collectDesktop exports Drawer text follow + RGB");
        check(Integer.valueOf(2).equals(desktop.get("motion.panelOpenStyle"))
                && Integer.valueOf(0).equals(desktop.get("motion.panelCloseStyle"))
                && Integer.valueOf(350).equals(desktop.get("motion.panelDuration")),
            "collectDesktop exports panel motion prefs");
        check(!desktop.containsKey("not.a.portable.key"), "non-portable preference is not exported");

        JSONObject fields = Backup.fieldsJson(desktop);
        Map<String, Object> decoded = Backup.decodeFields(fields, false);
        check(decoded.equals(desktop), "fieldsJson -> decodeFields round-trip is lossless");

        FakePrefs b = new FakePrefs();
        Backup.applySelected(b, decoded, decoded.keySet());
        check(Integer.valueOf(2).equals(b.data.get("ui.screenOrientation")),
            "applySelected restores orientation 2");
        check(Integer.valueOf(4).equals(b.data.get("visual.theme")),
            "applySelected restores theme 4");
        check(Boolean.FALSE.equals(b.data.get("drawer.textFollow")),
            "applySelected restores drawer.textFollow=false");
        check(Integer.valueOf(350).equals(b.data.get("motion.panelDuration")),
            "applySelected restores panel duration 350");
        check(OrientationPolicy.read(b) == OrientationPolicy.LANDSCAPE,
            "OrientationPolicy reads the restored landscape choice");

        // Full v1 JSON envelope path (the same codec the ZIP archive groups use).
        String encoded = Backup.encode(desktop);
        Map<String, Object> decoded2 = Backup.decode(encoded);
        FakePrefs c = new FakePrefs();
        Backup.applySelected(c, decoded2, decoded2.keySet());
        check(Integer.valueOf(2).equals(c.data.get("ui.screenOrientation"))
                && Integer.valueOf(4).equals(c.data.get("visual.theme"))
                && Integer.valueOf(1).equals(c.data.get("visual.textMode"))
                && Integer.valueOf(30).equals(c.data.get("visual.textB"))
                && Boolean.FALSE.equals(c.data.get("drawer.textFollow"))
                && Integer.valueOf(111).equals(c.data.get("drawer.textR"))
                && Integer.valueOf(2).equals(c.data.get("motion.panelOpenStyle"))
                && Integer.valueOf(0).equals(c.data.get("motion.panelCloseStyle"))
                && Integer.valueOf(350).equals(c.data.get("motion.panelDuration")),
            "Backup.encode -> Backup.decode -> applySelected restores every new key");
    }

    private static void validationRejectsOutOfRange() throws Exception {
        FakePrefs empty = new FakePrefs();
        Map<String, Object> base = BackupCatalog.collectDesktop(empty, newLeafIds());
        base.put("tiles", "[]");
        base.put("tilesAll", "[]");
        JSONObject valid = Backup.fieldsJson(base);
        check(Backup.decodeFields(new JSONObject(valid.toString()), false) != null,
            "defaults validate");

        Object[][] bad = new Object[][]{
            {"visual.theme", Integer.valueOf(5)},
            {"visual.theme", Integer.valueOf(-1)},
            {"ui.screenOrientation", Integer.valueOf(3)},
            {"ui.screenOrientation", "2"},
            {"visual.textMode", Integer.valueOf(2)},
            {"visual.textR", Integer.valueOf(256)},
            {"visual.textG", Integer.valueOf(-1)},
            {"visual.textB", Integer.valueOf(256)},
            {"drawer.textFollow", "yes"},
            {"drawer.textR", Integer.valueOf(-1)},
            {"drawer.textG", Integer.valueOf(256)},
            {"drawer.textB", Integer.valueOf(999)},
            {"motion.panelOpenStyle", Integer.valueOf(3)},
            {"motion.panelCloseStyle", Integer.valueOf(-1)},
            {"motion.panelDuration", Integer.valueOf(79)},
            {"motion.panelDuration", Integer.valueOf(501)}
        };
        for (int i = 0; i < bad.length; i++) {
            JSONObject obj = new JSONObject(valid.toString());
            obj.put((String) bad[i][0], bad[i][1]);
            boolean rejected = false;
            try {
                Backup.decodeFields(obj, false);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            check(rejected, "decode rejects invalid " + bad[i][0] + "=" + bad[i][1]);
        }

        // Valid boundaries accepted (AUTO=0 and LANDSCAPE=2, 255 RGB, 80/500 ms, style 2).
        JSONObject edge = new JSONObject(valid.toString());
        edge.put("ui.screenOrientation", Integer.valueOf(0));
        edge.put("visual.theme", Integer.valueOf(4));
        edge.put("visual.textR", Integer.valueOf(255));
        edge.put("drawer.textB", Integer.valueOf(255));
        edge.put("motion.panelOpenStyle", Integer.valueOf(2));
        edge.put("motion.panelCloseStyle", Integer.valueOf(2));
        edge.put("motion.panelDuration", Integer.valueOf(80));
        Map<String, Object> edgeOut = Backup.decodeFields(edge, false);
        check(Integer.valueOf(0).equals(edgeOut.get("ui.screenOrientation"))
                && Integer.valueOf(4).equals(edgeOut.get("visual.theme"))
                && Integer.valueOf(255).equals(edgeOut.get("visual.textR"))
                && Integer.valueOf(80).equals(edgeOut.get("motion.panelDuration")),
            "boundary values accepted (AUTO, Modern=4, 255 RGB, 80 ms)");

        edge = new JSONObject(valid.toString());
        edge.put("motion.panelDuration", Integer.valueOf(500));
        check(Integer.valueOf(500).equals(
                Backup.decodeFields(edge, false).get("motion.panelDuration")),
            "500 ms upper boundary accepted");
    }

    private static void oldBackupCompatibility() throws Exception {
        // Pre-B2 archive: only legacy portable fields, no orientation/text/panel keys.
        JSONObject old = new JSONObject();
        old.put("tiles", new JSONArray());
        old.put("tilesAll", new JSONArray());
        old.put("visual.theme", Integer.valueOf(3));
        old.put("visual.alpha", Integer.valueOf(90));
        old.put("motion.allOff", Boolean.FALSE);
        Map<String, Object> decoded = Backup.decodeFields(old, true);
        check(Integer.valueOf(3).equals(decoded.get("visual.theme")),
            "old archive (theme 3, no B2 keys) still decodes");
        FakePrefs target = new FakePrefs();
        target.data.put("visual.theme", Integer.valueOf(0));
        Backup.applySelected(target, decoded, decoded.keySet());
        check(OrientationPolicy.read(target) == OrientationPolicy.PORTRAIT,
            "old archive without orientation keeps the portrait default");
        check(!target.data.containsKey("visual.textMode")
                && !target.data.containsKey("motion.panelDuration"),
            "old archive does not invent B2 keys on apply; defaults remain effective");

        // A new archive restores 1/0/2 orientation values exactly.
        for (int v = 0; v <= 2; v++) {
            JSONObject obj = new JSONObject();
            obj.put("tiles", new JSONArray());
            obj.put("tilesAll", new JSONArray());
            obj.put("ui.screenOrientation", Integer.valueOf(v));
            Map<String, Object> data = Backup.decodeFields(obj, true);
            FakePrefs p = new FakePrefs();
            Backup.applySelected(p, data, data.keySet());
            check(OrientationPolicy.read(p) == v, "orientation " + v + " round-trips exactly");
        }

        // Still rejects an old archive that has no layout in strict v1 decode.
        boolean rejectedNoLayout = false;
        try {
            JSONObject noLayout = new JSONObject();
            noLayout.put("ui.screenOrientation", Integer.valueOf(2));
            Backup.decodeFields(noLayout, true);
        } catch (IllegalArgumentException expected) {
            rejectedNoLayout = true;
        }
        check(rejectedNoLayout, "strict v1 decode still requires a layout block");
    }

    private static Set<String> leafIdsFor(String... keys) {
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        for (BackupLeaf leaf : BackupCatalog.leaves.values()) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                for (int j = 0; j < keys.length; j++) {
                    if (keys[j].equals(leaf.keys.get(i))) ids.add(leaf.id);
                }
            }
        }
        return ids;
    }

    private static void modernEffectiveDefaults() throws Exception {
        Set<String> ids = new LinkedHashSet<String>(newLeafIds());
        ids.addAll(leafIdsFor("visual.wall", "visual.alpha", "visual.theme"));

        // Default Modern (theme 4): no stored wall/alpha -> effective wall=1, alpha=0.
        // Exporting the effective defaults keeps restore visually identical.
        FakePrefs modern = new FakePrefs();
        modern.data.put("visual.theme", Integer.valueOf(4));
        modern.data.put("tiles", "[]");
        modern.data.put("tilesAll", "[]");
        Map<String, Object> out = BackupCatalog.collectDesktop(modern, ids);
        check(Integer.valueOf(4).equals(out.get("visual.theme")),
            "Modern theme value 4 collected");
        check(Integer.valueOf(1).equals(out.get("visual.wall")),
            "Modern absent visual.wall exports effective system wallpaper (1)");
        check(Integer.valueOf(0).equals(out.get("visual.alpha")),
            "Modern absent visual.alpha exports effective 0% tile opacity");
        Map<String, Object> decoded = Backup.decodeFields(Backup.fieldsJson(out), false);
        FakePrefs restored = new FakePrefs();
        Backup.applySelected(restored, decoded, decoded.keySet());
        check(Integer.valueOf(4).equals(restored.data.get("visual.theme"))
                && Integer.valueOf(1).equals(restored.data.get("visual.wall"))
                && Integer.valueOf(0).equals(restored.data.get("visual.alpha")),
            "Modern effective defaults survive the backup round-trip");

        // Explicit Modern choices are exported unchanged.
        FakePrefs explicit = new FakePrefs();
        explicit.data.put("visual.theme", Integer.valueOf(4));
        explicit.data.put("visual.wall", Integer.valueOf(0));
        explicit.data.put("visual.alpha", Integer.valueOf(35));
        explicit.data.put("tiles", "[]");
        explicit.data.put("tilesAll", "[]");
        Map<String, Object> chosen = BackupCatalog.collectDesktop(explicit, ids);
        check(Integer.valueOf(0).equals(chosen.get("visual.wall"))
                && Integer.valueOf(35).equals(chosen.get("visual.alpha")),
            "explicit Modern wall/alpha are not overwritten by contextual defaults");

        // Flat (theme 0) keeps the legacy defaults: solid wallpaper, 100% opacity.
        FakePrefs flat = new FakePrefs();
        flat.data.put("tiles", "[]");
        flat.data.put("tilesAll", "[]");
        Map<String, Object> flatOut = BackupCatalog.collectDesktop(flat, ids);
        check(Integer.valueOf(0).equals(flatOut.get("visual.theme"))
                && Integer.valueOf(0).equals(flatOut.get("visual.wall"))
                && Integer.valueOf(100).equals(flatOut.get("visual.alpha")),
            "Flat absent wall/alpha still export legacy defaults 0/100");
    }

    public static void main(String[] args) throws Exception {
        catalogOwnership();
        defaultValues();
        roundTrip();
        validationRejectsOutOfRange();
        oldBackupCompatibility();
        modernEffectiveDefaults();
        System.out.println("OK " + passed + " backup checks passed");
    }

    /** Minimal in-memory SharedPreferences for the pure-JVM backup codec test. */
    static final class FakePrefs implements SharedPreferences {
        final Map<String, Object> data = new LinkedHashMap<String, Object>();

        @Override public Map<String, ?> getAll() { return new LinkedHashMap<String, Object>(data); }
        @Override public String getString(String key, String defValue) {
            Object v = data.get(key);
            return v instanceof String ? (String) v : defValue;
        }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = data.get(key);
            if (v instanceof Set<?>) return new LinkedHashSet<String>((Set<String>) v);
            return defValues;
        }
        @Override public int getInt(String key, int defValue) {
            Object v = data.get(key);
            return v instanceof Integer ? ((Integer) v).intValue() : defValue;
        }
        @Override public long getLong(String key, long defValue) {
            Object v = data.get(key);
            return v instanceof Long ? ((Long) v).longValue() : defValue;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = data.get(key);
            return v instanceof Float ? ((Float) v).floatValue() : defValue;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = data.get(key);
            return v instanceof Boolean ? ((Boolean) v).booleanValue() : defValue;
        }
        @Override public boolean contains(String key) { return data.containsKey(key); }
        @Override public Editor edit() { return new FakeEditor(); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

        final class FakeEditor implements SharedPreferences.Editor {
            final Map<String, Object> pending = new LinkedHashMap<String, Object>();
            final Set<String> removed = new LinkedHashSet<String>();
            boolean clear = false;

            @Override public Editor putString(String key, String value) { set(key, value); return this; }
            @Override public Editor putStringSet(String key, Set<String> values) { set(key, values); return this; }
            @Override public Editor putInt(String key, int value) { set(key, Integer.valueOf(value)); return this; }
            @Override public Editor putLong(String key, long value) { set(key, Long.valueOf(value)); return this; }
            @Override public Editor putFloat(String key, float value) { set(key, Float.valueOf(value)); return this; }
            @Override public Editor putBoolean(String key, boolean value) { set(key, Boolean.valueOf(value)); return this; }
            private void set(String key, Object value) {
                removed.remove(key);
                pending.put(key, value);
            }
            @Override public Editor remove(String key) {
                pending.remove(key);
                removed.add(key);
                return this;
            }
            @Override public Editor clear() {
                clear = true;
                pending.clear();
                removed.addAll(data.keySet());
                return this;
            }
            @Override public boolean commit() {
                if (clear) data.clear();
                for (String key : removed) data.remove(key);
                data.putAll(pending);
                return true;
            }
            @Override public void apply() { commit(); }
        }
    }
}
