package zes.grh.ui.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Restore-time BYOK redirect guard (pure Java so it is JVM-testable).
 *
 * <p>A backup may contain {@code wp:host}, {@code wp:url}, {@code wp:headers} or
 * {@code wp:active} without carrying the matching API key leaf. Restoring such a file
 * would silently point an <em>existing</em> stored API key at an attacker-controlled
 * endpoint. After a restore we remove that key whenever the endpoint/active provider
 * changed without the key leaf being explicitly selected.</p>
 */
public final class WeatherSecretGuard {
    public static final String KEY_HOST = "host";
    public static final String KEY_URL = "url";
    public static final String KEY_HEADERS = "headers";
    public static final String KEY_SOURCE = "weather.source";

    private WeatherSecretGuard() {}

    /**
     * @param chosenPrivate  private-pref key names selected by the user (may include keys absent from the archive)
     * @param restored       private values actually carried by the selected leaves (may be empty)
     * @param currentPrivate current values before the restore
     * @param currentSource  current {@code weather.source} value (may be null)
     * @param restoredSource {@code weather.source} value after the restore (may be null when not changed)
     * @return private-pref keys that must be removed after the preferences are committed
     */
    public static List<String> keysToClear(Set<String> chosenPrivate, Map<String, String> restored,
                                           Map<String, ?> currentPrivate, Integer currentSource,
                                           Integer restoredSource) {
        ArrayList<String> out = new ArrayList<String>();
        String host = changed(chosenPrivate, restored, currentPrivate, KEY_HOST);
        if (host != null && !chosenPrivate.contains("key.QWEATHER") && !out.contains("key.QWEATHER")) {
            out.add("key.QWEATHER");
        }
        boolean endpointChanged = changed(chosenPrivate, restored, currentPrivate, KEY_URL) != null
                || changed(chosenPrivate, restored, currentPrivate, KEY_HEADERS) != null;
        if (endpointChanged && !chosenPrivate.contains("key.CUSTOM") && !out.contains("key.CUSTOM")) {
            out.add("key.CUSTOM");
        }
        int before = currentSource != null ? currentSource.intValue() : 0;
        int after = restoredSource != null ? restoredSource.intValue() : before;
        if (after != before) {
            String provider = byokName(after);
            if (provider != null) {
                String key = "key." + provider;
                if (!chosenPrivate.contains(key) && !out.contains(key)) out.add(key);
            }
        }
        return out;
    }

    /** Returns the restored value when the selected endpoint field actually changed, else null. */
    private static String changed(Set<String> chosenPrivate, Map<String, String> restored,
                                  Map<String, ?> currentPrivate, String field) {
        if (!chosenPrivate.contains(field)) return null;
        if (restored == null || !restored.containsKey(field)) return null;
        String next = restored.get(field);
        Object prev = currentPrivate != null ? currentPrivate.get(field) : null;
        String before = prev != null ? String.valueOf(prev) : "";
        if (next == null) next = "";
        return before.equals(next) ? null : next;
    }

    /** Provider name for a stored weather.source code, only when that provider uses a BYOK key. */
    public static String byokName(int sourceCode) {
        switch (sourceCode) {
            case 3: return "QWEATHER";
            case 4: return "OPEN_WEATHER";
            case 5: return "SENIVERSE";
            case 6: return "CUSTOM";
            default: return null;
        }
    }
}
