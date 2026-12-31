package zes.grh.core.keypad;

import android.content.SharedPreferences;
import android.os.Build;
import android.view.KeyEvent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import zes.grh.compat.Compat;

/**
 * Pure-Java API 4+ Garaho key definitions, 4 OEM profiles, F1-F3 & two-layer shortcuts,
 * press-to-learn overrides, and JSON export/import. Zero API > 4 references.
 */
public enum GarahoKey {
    DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    OK, BACK, HOME,
    SOFT_LEFT_TOP, SOFT_LEFT_BOTTOM, SOFT_RIGHT_TOP, SOFT_RIGHT_BOTTOM,
    F1, F2, F3, MAIL, BROWSER, CAMERA, TV, SIDE_1, SIDE_2,
    DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4, DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9,
    STAR, POUND, UNKNOWN;

    public boolean isDpad() {
        return this == DPAD_UP || this == DPAD_DOWN || this == DPAD_LEFT || this == DPAD_RIGHT;
    }

    public boolean isDigit() {
        int o = ordinal();
        return o >= DIGIT_0.ordinal() && o <= DIGIT_9.ordinal();
    }

    public int digitValue() {
        return isDigit() ? (ordinal() - DIGIT_0.ordinal()) : -1;
    }

    public boolean isDialChar() {
        return isDigit() || this == STAR || this == POUND;
    }

    public char dialChar() {
        if (isDigit()) return (char) ('0' + digitValue());
        if (this == STAR) return '*';
        if (this == POUND) return '#';
        return '\0';
    }

    public int grid3x4Index() {
        switch (this) {
            case DIGIT_1: return 0; case DIGIT_2: return 1; case DIGIT_3: return 2;
            case DIGIT_4: return 3; case DIGIT_5: return 4; case DIGIT_6: return 5;
            case DIGIT_7: return 6; case DIGIT_8: return 7; case DIGIT_9: return 8;
            case STAR: return 9; case DIGIT_0: return 10; case POUND: return 11;
            default: return -1;
        }
    }

    public static GarahoKey fromName(String raw) {
        if (raw == null || raw.length() == 0) return UNKNOWN;
        GarahoKey[] vals = values();
        for (int i = 0; i < vals.length; i++) {
            if (vals[i].name().equals(raw)) return vals[i];
        }
        return UNKNOWN;
    }

    public static String keyCodeName(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_UP: return "DPAD_UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DPAD_DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "DPAD_LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "DPAD_RIGHT";
            case KeyEvent.KEYCODE_DPAD_CENTER: return "DPAD_CENTER";
            case KeyEvent.KEYCODE_ENTER: return "ENTER";
            case KeyEvent.KEYCODE_BACK: return "BACK";
            case KeyEvent.KEYCODE_MENU: return "MENU";
            case KeyEvent.KEYCODE_SOFT_LEFT: return "SOFT_LEFT";
            case KeyEvent.KEYCODE_SOFT_RIGHT: return "SOFT_RIGHT";
            case KeyEvent.KEYCODE_STAR: return "STAR";
            case KeyEvent.KEYCODE_POUND: return "POUND";
            case KeyEvent.KEYCODE_DEL: return "DEL";
            case KeyEvent.KEYCODE_CALL: return "CALL";
            case 131: return "F1";
            case 132: return "F2";
            case 133: return "F3";
            default: return "KEY_" + kc;
        }
    }

    public enum OemProfile {
        KYOCERA("kyocera"), SHARP("sharp"), FUJITSU("fujitsu"), GENERIC("generic");
        public final String id;
        OemProfile(String id) { this.id = id; }

        public static OemProfile fromId(String raw) {
            if (raw != null) {
                OemProfile[] vals = values();
                for (int i = 0; i < vals.length; i++) {
                    if (vals[i].id.equalsIgnoreCase(raw)) return vals[i];
                }
            }
            return GENERIC;
        }

        public static OemProfile detect() {
            String mfr = Build.MANUFACTURER != null ? Build.MANUFACTURER.toLowerCase(Locale.US) : "";
            String model = Build.MODEL != null ? Build.MODEL.toLowerCase(Locale.US) : "";
            String combined = mfr + " " + model;
            if (combined.indexOf("kyocera") >= 0 || combined.indexOf("kyf") >= 0 || combined.indexOf("ky-") >= 0) return KYOCERA;
            if (combined.indexOf("sharp") >= 0 || combined.indexOf("sh-") >= 0 || combined.indexOf("shf") >= 0) return SHARP;
            if (combined.indexOf("fujitsu") >= 0 || combined.indexOf("fcnt") >= 0 || combined.indexOf("f-") >= 0) return FUJITSU;
            return GENERIC;
        }
    }

    public static final class KeyAction {
        public static final String NONE = "";
        public static final String OPEN_DRAWER = "open_drawer";
        public static final String OPEN_SETTINGS = "open_settings";
        public static final String CONTROL_CENTER = "control_center";
        public static final String MUSIC_CONTROL = "music_control";
        public static final String NOTIFICATIONS = "notifications";
        public static final String DESKTOP_EDIT = "desktop_edit";
        public static final String CONTACTS = "contacts";
        public static final String CALL_LOG = "call_log";
        public static final String MAIL = "mail";
        public static final String CAMERA = "camera";
        public static final String WEATHER = "weather";
        public static final String LOCK_SCREEN = "lock_screen";
        public static final String SEARCH = "search";
        public static final String APP_PREFIX = "app:";

        public static final String[] BUILT_IN = new String[] {
            NONE, OPEN_DRAWER, OPEN_SETTINGS, CONTROL_CENTER, MUSIC_CONTROL,
            NOTIFICATIONS, DESKTOP_EDIT, CONTACTS, CALL_LOG, MAIL, CAMERA,
            WEATHER, LOCK_SCREEN, SEARCH
        };
    }

    public static final class KeyConfig {
        private final SharedPreferences prefs;
        public OemProfile profile;
        public final Map<Integer, GarahoKey> learnedKeyCodes = new LinkedHashMap<Integer, GarahoKey>();
        public final Map<Integer, GarahoKey> learnedScanCodes = new LinkedHashMap<Integer, GarahoKey>();

        public int debounceMs;
        public int longPressMs;
        public int doublePressMs;
        public int repeatInitialMs;
        public int repeatIntervalMs;
        public boolean repeatAccel;
        public int twoLayerTimeoutMs;
        public String defaultLeftAction;
        public String defaultRightAction;
        public boolean statusBarSwap;
        public String f1Short, f1Long, f2Short, f2Long, f3Short, f3Long;
        public boolean showF1F3StripInDefault;
        public String mailKeyAction, browserKeyAction, cameraKeyAction, tvKeyAction, side1KeyAction, side2KeyAction;
        public final String[] group1 = new String[10];
        public final String[] group2 = new String[10];

        public KeyConfig(SharedPreferences prefs) {
            this.prefs = prefs;
            reload();
        }

        public void reload() {
            String pId = prefs.getString("key.profile", null);
            profile = OemProfile.fromId(pId != null ? pId : OemProfile.detect().id);
            debounceMs = clamp(prefs.getInt("key.debounceMs", 35), 0, 200);
            longPressMs = clamp(prefs.getInt("key.longPressMs", 480), 220, 1500);
            doublePressMs = clamp(prefs.getInt("key.doublePressMs", 280), 150, 600);
            repeatInitialMs = clamp(prefs.getInt("key.repeatInitialMs", 380), 150, 900);
            repeatIntervalMs = clamp(prefs.getInt("key.repeatIntervalMs", 110), 45, 350);
            repeatAccel = prefs.getBoolean("key.repeatAccel", true);
            twoLayerTimeoutMs = clamp(prefs.getInt("key.twoLayerTimeoutMs", 3000), 1000, 10000);
            defaultLeftAction = nonNull(prefs.getString("key.defaultLeft", KeyAction.MAIL), KeyAction.MAIL);
            defaultRightAction = nonNull(prefs.getString("key.defaultRight", KeyAction.CAMERA), KeyAction.CAMERA);
            statusBarSwap = prefs.getBoolean("key.statusBarSwap", false);
            f1Short = nonNull(prefs.getString("key.f1.short", KeyAction.CONTROL_CENTER), KeyAction.CONTROL_CENTER);
            f1Long = nonNull(prefs.getString("key.f1.long", KeyAction.OPEN_SETTINGS), KeyAction.OPEN_SETTINGS);
            f2Short = nonNull(prefs.getString("key.f2.short", KeyAction.MUSIC_CONTROL), KeyAction.MUSIC_CONTROL);
            f2Long = nonNull(prefs.getString("key.f2.long", KeyAction.NOTIFICATIONS), KeyAction.NOTIFICATIONS);
            f3Short = nonNull(prefs.getString("key.f3.short", KeyAction.CAMERA), KeyAction.CAMERA);
            f3Long = nonNull(prefs.getString("key.f3.long", KeyAction.DESKTOP_EDIT), KeyAction.DESKTOP_EDIT);
            showF1F3StripInDefault = prefs.getBoolean("key.f1f3Strip", false);
            mailKeyAction = nonNull(prefs.getString("key.oem.mail", KeyAction.NONE), KeyAction.NONE);
            browserKeyAction = nonNull(prefs.getString("key.oem.browser", KeyAction.NONE), KeyAction.NONE);
            cameraKeyAction = nonNull(prefs.getString("key.oem.camera", KeyAction.NONE), KeyAction.NONE);
            tvKeyAction = nonNull(prefs.getString("key.oem.tv", KeyAction.NONE), KeyAction.NONE);
            side1KeyAction = nonNull(prefs.getString("key.oem.side1", KeyAction.NONE), KeyAction.NONE);
            side2KeyAction = nonNull(prefs.getString("key.oem.side2", KeyAction.NONE), KeyAction.NONE);
            for (int i = 0; i < 10; i++) {
                group1[i] = nonNull(prefs.getString("key.g1." + i, KeyAction.NONE), KeyAction.NONE);
                group2[i] = nonNull(prefs.getString("key.g2." + i, KeyAction.NONE), KeyAction.NONE);
            }
            loadMap(prefs.getString("key.learned.kc", "{}"), learnedKeyCodes);
            loadMap(prefs.getString("key.learned.sc", "{}"), learnedScanCodes);
        }

        private static void loadMap(String raw, Map<Integer, GarahoKey> dst) {
            dst.clear();
            try {
                JSONObject o = new JSONObject(raw != null ? raw : "{}");
                Iterator<?> it = o.keys();
                while (it.hasNext()) {
                    String k = String.valueOf(it.next());
                    int code = Integer.parseInt(k);
                    GarahoKey gk = GarahoKey.fromName(o.optString(k));
                    if (gk != UNKNOWN) dst.put(Integer.valueOf(code), gk);
                }
            } catch (Throwable ignored) {}
        }

        public void learn(GarahoKey logical, int keyCode, int scanCode) {
            removeValue(learnedKeyCodes, logical);
            removeValue(learnedScanCodes, logical);
            if (keyCode > 0) learnedKeyCodes.put(Integer.valueOf(keyCode), logical);
            else if (scanCode > 0) learnedScanCodes.put(Integer.valueOf(scanCode), logical);
            save();
        }

        private static void removeValue(Map<Integer, GarahoKey> m, GarahoKey target) {
            Iterator<Map.Entry<Integer, GarahoKey>> it = m.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue() == target) it.remove();
            }
        }

        public GarahoKey resolveKey(int keyCode, int scanCode) {
            if (scanCode > 0) {
                GarahoKey sc = learnedScanCodes.get(Integer.valueOf(scanCode));
                if (sc != null) return sc;
            }
            if (keyCode > 0) {
                GarahoKey kc = learnedKeyCodes.get(Integer.valueOf(keyCode));
                if (kc != null) return kc;
            }
            if (profile == OemProfile.KYOCERA) {
                // KYF31/KYF42 four physical soft keys: Linux scan codes 59..62 map to
                // LT/RT/LB/RB even when the keyCode is shared or missing, ensuring the
                // right soft key (F4=134/scan 62, "Next"/"Done") resolves cleanly.
                if (scanCode == 59) return SOFT_LEFT_TOP;
                if (scanCode == 60) return SOFT_RIGHT_TOP;
                if (scanCode == 61) return SOFT_LEFT_BOTTOM;
                if (scanCode == 62) return SOFT_RIGHT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_F1 || keyCode == 131) return SOFT_LEFT_TOP;
                if (keyCode == KeyEvent.KEYCODE_F2 || keyCode == 132) return SOFT_RIGHT_TOP;
                if (keyCode == KeyEvent.KEYCODE_F3 || keyCode == 133) return SOFT_LEFT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_F4 || keyCode == 134) return SOFT_RIGHT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SOFT_LEFT) return SOFT_LEFT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_NOTIFICATION || keyCode == 165) return SOFT_LEFT_TOP;
                if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) return SOFT_RIGHT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == 164) return SOFT_RIGHT_TOP;
            } else if (profile == OemProfile.SHARP) {
                if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SOFT_LEFT) return SOFT_LEFT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT || keyCode == KeyEvent.KEYCODE_CLEAR) return SOFT_RIGHT_BOTTOM;
            } else if (profile == OemProfile.FUJITSU) {
                if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SOFT_LEFT) return SOFT_LEFT_BOTTOM;
                if (keyCode == KeyEvent.KEYCODE_SOFT_RIGHT) return SOFT_RIGHT_BOTTOM;
            }
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP: return DPAD_UP;
                case KeyEvent.KEYCODE_DPAD_DOWN: return DPAD_DOWN;
                case KeyEvent.KEYCODE_DPAD_LEFT: return DPAD_LEFT;
                case KeyEvent.KEYCODE_DPAD_RIGHT: return DPAD_RIGHT;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case 160: return OK;
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_DEL:
                case 111: return BACK;
                case KeyEvent.KEYCODE_HOME: return HOME;
                case KeyEvent.KEYCODE_SOFT_LEFT:
                case KeyEvent.KEYCODE_MENU: return SOFT_LEFT_BOTTOM;
                case KeyEvent.KEYCODE_SOFT_RIGHT: return SOFT_RIGHT_BOTTOM;
                case 131: return F1;
                case 132: return F2;
                case 133: return F3;
                case KeyEvent.KEYCODE_ENVELOPE: return MAIL;
                case KeyEvent.KEYCODE_EXPLORER: return BROWSER;
                case KeyEvent.KEYCODE_CAMERA: return CAMERA;
                case 170: return TV;
                case KeyEvent.KEYCODE_0: return DIGIT_0;
                case KeyEvent.KEYCODE_1: return DIGIT_1;
                case KeyEvent.KEYCODE_2: return DIGIT_2;
                case KeyEvent.KEYCODE_3: return DIGIT_3;
                case KeyEvent.KEYCODE_4: return DIGIT_4;
                case KeyEvent.KEYCODE_5: return DIGIT_5;
                case KeyEvent.KEYCODE_6: return DIGIT_6;
                case KeyEvent.KEYCODE_7: return DIGIT_7;
                case KeyEvent.KEYCODE_8: return DIGIT_8;
                case KeyEvent.KEYCODE_9: return DIGIT_9;
                case KeyEvent.KEYCODE_STAR: return STAR;
                case KeyEvent.KEYCODE_POUND: return POUND;
                default: return UNKNOWN;
            }
        }

        public void save() {
            SharedPreferences.Editor e = prefs.edit();
            e.putString("key.profile", profile.id);
            e.putInt("key.debounceMs", debounceMs);
            e.putInt("key.longPressMs", longPressMs);
            e.putInt("key.doublePressMs", doublePressMs);
            e.putInt("key.repeatInitialMs", repeatInitialMs);
            e.putInt("key.repeatIntervalMs", repeatIntervalMs);
            e.putBoolean("key.repeatAccel", repeatAccel);
            e.putInt("key.twoLayerTimeoutMs", twoLayerTimeoutMs);
            e.putString("key.defaultLeft", defaultLeftAction);
            e.putString("key.defaultRight", defaultRightAction);
            e.putBoolean("key.statusBarSwap", statusBarSwap);
            e.putString("key.f1.short", f1Short); e.putString("key.f1.long", f1Long);
            e.putString("key.f2.short", f2Short); e.putString("key.f2.long", f2Long);
            e.putString("key.f3.short", f3Short); e.putString("key.f3.long", f3Long);
            e.putBoolean("key.f1f3Strip", showF1F3StripInDefault);
            e.putString("key.oem.mail", mailKeyAction);
            e.putString("key.oem.browser", browserKeyAction);
            e.putString("key.oem.camera", cameraKeyAction);
            e.putString("key.oem.tv", tvKeyAction);
            e.putString("key.oem.side1", side1KeyAction);
            e.putString("key.oem.side2", side2KeyAction);
            for (int i = 0; i < 10; i++) {
                e.putString("key.g1." + i, group1[i]);
                e.putString("key.g2." + i, group2[i]);
            }
            try {
                JSONObject kc = new JSONObject();
                for (Map.Entry<Integer, GarahoKey> en : learnedKeyCodes.entrySet()) kc.put(String.valueOf(en.getKey()), en.getValue().name());
                JSONObject sc = new JSONObject();
                for (Map.Entry<Integer, GarahoKey> en : learnedScanCodes.entrySet()) sc.put(String.valueOf(en.getKey()), en.getValue().name());
                e.putString("key.learned.kc", kc.toString());
                e.putString("key.learned.sc", sc.toString());
            } catch (Throwable ignored) {}
            Compat.apply(e);
        }

        public void resetDefaults() {
            learnedKeyCodes.clear();
            learnedScanCodes.clear();
            profile = OemProfile.detect();
            debounceMs = 35; longPressMs = 480; doublePressMs = 280;
            repeatInitialMs = 380; repeatIntervalMs = 110; repeatAccel = true;
            twoLayerTimeoutMs = 3000;
            defaultLeftAction = KeyAction.MAIL; defaultRightAction = KeyAction.CAMERA;
            statusBarSwap = false;
            f1Short = KeyAction.CONTROL_CENTER; f1Long = KeyAction.OPEN_SETTINGS;
            f2Short = KeyAction.MUSIC_CONTROL; f2Long = KeyAction.NOTIFICATIONS;
            f3Short = KeyAction.CAMERA; f3Long = KeyAction.DESKTOP_EDIT;
            showF1F3StripInDefault = false;
            mailKeyAction = KeyAction.NONE; browserKeyAction = KeyAction.NONE;
            cameraKeyAction = KeyAction.NONE; tvKeyAction = KeyAction.NONE;
            side1KeyAction = KeyAction.NONE; side2KeyAction = KeyAction.NONE;
            for (int i = 0; i < 10; i++) { group1[i] = KeyAction.NONE; group2[i] = KeyAction.NONE; }
            save();
        }

        public String exportJson() {
            try {
                JSONObject root = new JSONObject();
                root.put("format", "35garaho-keymap-v1");
                root.put("manufacturer", Build.MANUFACTURER);
                root.put("model", Build.MODEL);
                root.put("profile", profile.id);
                root.put("debounceMs", debounceMs);
                root.put("longPressMs", longPressMs);
                root.put("doublePressMs", doublePressMs);
                root.put("f1Short", f1Short); root.put("f2Short", f2Short); root.put("f3Short", f3Short);
                root.put("statusBarSwap", statusBarSwap);
                JSONArray g1 = new JSONArray(); JSONArray g2 = new JSONArray();
                for (int i = 0; i < 10; i++) { g1.put(group1[i]); g2.put(group2[i]); }
                root.put("group1", g1); root.put("group2", g2);
                return root.toString(2);
            } catch (Throwable e) { return "{}"; }
        }

        public boolean importJson(String raw) {
            try {
                JSONObject root = new JSONObject(raw);
                if (!root.optString("format").startsWith("35garaho-keymap")) return false;
                profile = OemProfile.fromId(root.optString("profile", profile.id));
                debounceMs = clamp(root.optInt("debounceMs", debounceMs), 0, 200);
                longPressMs = clamp(root.optInt("longPressMs", longPressMs), 220, 1500);
                doublePressMs = clamp(root.optInt("doublePressMs", doublePressMs), 150, 600);
                f1Short = root.optString("f1Short", f1Short);
                f2Short = root.optString("f2Short", f2Short);
                f3Short = root.optString("f3Short", f3Short);
                statusBarSwap = root.optBoolean("statusBarSwap", statusBarSwap);
                JSONArray g1 = root.optJSONArray("group1");
                if (g1 != null) for (int i = 0; i < Math.min(10, g1.length()); i++) group1[i] = g1.optString(i, KeyAction.NONE);
                JSONArray g2 = root.optJSONArray("group2");
                if (g2 != null) for (int i = 0; i < Math.min(10, g2.length()); i++) group2[i] = g2.optString(i, KeyAction.NONE);
                save();
                return true;
            } catch (Throwable e) { return false; }
        }

        private static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }
        private static String nonNull(String s, String def) { return s != null ? s : def; }
    }
}
