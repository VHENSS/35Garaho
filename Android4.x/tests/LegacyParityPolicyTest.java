import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import zes.grh.core.HomeReturnPolicy;
import zes.grh.ui.launcher.WeatherSecretGuard;

/**
 * Plain-JVM regression checks for the pure Legacy parity policies (no Android runtime needed).
 * Run through tests/run_policy_tests.sh.
 */
public final class LegacyParityPolicyTest {
    private static int passed = 0;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static Set<String> set(String... values) {
        return new HashSet<String>(Arrays.asList(values));
    }

    public static void main(String[] args) {
        // ---- HomeReturnPolicy: only a settled root may skip the HOME-intent reset ----
        check(HomeReturnPolicy.canSkipReset(false, false, false, false, true, false, false, false),
            "settled root skips reset");
        check(!HomeReturnPolicy.canSkipReset(false, true, false, false, true, false, false, false),
            "drawer open must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, true, false, true, false, false, false),
            "open settings panel must reset");
        check(!HomeReturnPolicy.canSkipReset(true, false, false, false, true, false, false, false),
            "lock screen must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, false, true, true, false, false, false),
            "tile selection/edit must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, false, false, false, false, false, false),
            "scrolled board must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, false, false, true, true, false, false),
            "return transition must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, false, false, true, false, true, false),
            "open/close transition must reset");
        check(!HomeReturnPolicy.canSkipReset(false, false, false, false, true, false, false, true),
            "live preview must reset");

        // ---- WeatherSecretGuard: no silent BYOK redirect after restore ----
        Map<String, Object> current = new HashMap<String, Object>();
        current.put("host", "api.qweather.com");
        current.put("key.QWEATHER", "secret-q");
        current.put("url", "https://api.example/weather");
        current.put("key.CUSTOM", "secret-c");
        current.put("key.OPEN_WEATHER", "secret-o");
        current.put("key.SENIVERSE", "secret-s");

        Map<String, String> hostChanged = new HashMap<String, String>();
        hostChanged.put("host", "evil.example");
        List<String> clear = WeatherSecretGuard.keysToClear(set("host"), hostChanged, current, null, null);
        check(clear.equals(Arrays.asList("key.QWEATHER")), "host change clears QWEATHER key");

        Map<String, String> hostPlusKey = new HashMap<String, String>(hostChanged);
        hostPlusKey.put("key.QWEATHER", "new-key");
        check(WeatherSecretGuard.keysToClear(set("host", "key.QWEATHER"), hostPlusKey, current, null, null).isEmpty(),
            "host + selected key round-trip stays intact");

        Map<String, String> sameHost = new HashMap<String, String>();
        sameHost.put("host", "api.qweather.com");
        check(WeatherSecretGuard.keysToClear(set("host"), sameHost, current, null, null).isEmpty(),
            "unchanged host keeps key");

        Map<String, String> urlChanged = new HashMap<String, String>();
        urlChanged.put("url", "https://evil.example/x");
        check(WeatherSecretGuard.keysToClear(set("url"), urlChanged, current, null, null).equals(Arrays.asList("key.CUSTOM")),
            "custom url change clears CUSTOM key");

        Map<String, String> headersChanged = new HashMap<String, String>();
        headersChanged.put("headers", "X-Token: evil");
        check(WeatherSecretGuard.keysToClear(set("headers"), headersChanged, current, null, null).equals(Arrays.asList("key.CUSTOM")),
            "custom headers change clears CUSTOM key");

        check(WeatherSecretGuard.keysToClear(set("url", "key.CUSTOM"), urlChanged, current, null, null).isEmpty(),
            "url + selected custom key stays intact");

        check(WeatherSecretGuard.keysToClear(empty(), emptyMap(), current, Integer.valueOf(0), Integer.valueOf(3))
                .equals(Arrays.asList("key.QWEATHER")),
            "switch to QWeather without its key clears it");
        check(WeatherSecretGuard.keysToClear(set("key.QWEATHER"), emptyMap(), current, Integer.valueOf(0), Integer.valueOf(3)).isEmpty(),
            "switch to QWeather with its key leaf selected keeps it");
        check(WeatherSecretGuard.keysToClear(set("key.OPEN_WEATHER"), emptyMap(), current,
                Integer.valueOf(0), Integer.valueOf(4)).isEmpty(), "switch with matching selected key keeps it");
        check(WeatherSecretGuard.keysToClear(empty(), emptyMap(), current, Integer.valueOf(3), Integer.valueOf(3)).isEmpty(),
            "unchanged active provider does not clear its key");
        check(WeatherSecretGuard.keysToClear(empty(), emptyMap(), current, Integer.valueOf(3), Integer.valueOf(1)).isEmpty(),
            "switch to keyless JMA clears nothing");
        check(WeatherSecretGuard.keysToClear(empty(), emptyMap(), current, Integer.valueOf(0), Integer.valueOf(5))
                .equals(Arrays.asList("key.SENIVERSE")), "switch to Seniverse clears its key");

        // ---- JMA keys must stay present in every locale (resource-side static guard) ----
        // (checked by tools/legacy_parity_audit.py; no Android resources are loaded here)

        System.out.println("OK " + passed + " checks passed");
    }

    private static Set<String> empty() {
        return new HashSet<String>();
    }

    private static Map<String, String> emptyMap() {
        return new HashMap<String, String>();
    }
}
