import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;

import org.json.JSONArray;
import org.json.JSONObject;

import zes.grh.widget.weather.JmaAreas;
import zes.grh.widget.weather.JmaCompliance;
import zes.grh.widget.weather.WeatherClient;
import zes.grh.widget.weather.WeatherModels;
import zes.grh.widget.weather.WeatherModels.Day;
import zes.grh.widget.weather.WeatherModels.Place;
import zes.grh.widget.weather.WeatherModels.Query;
import zes.grh.widget.weather.WeatherModels.Report;
import zes.grh.widget.weather.WeatherModels.Sky;
import zes.grh.widget.weather.WeatherModels.Source;

/**
 * Pure-JVM checks for JMA weather compliance: 気象業務法 JMA-only gate, Japan location
 * detection, non-JMA rejection before any network access, verbatim JMA metadata parsing,
 * and secure-TLS failure classification.
 *
 * Run through tests/run_b2_tests.sh (plain JVM + android.jar + org.json).
 */
public final class JmaCompliancePolicyTest {
    private static int passed = 0;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static Place jp(String name, double lat, double lon) {
        return new Place(name, lat, lon, "Asia/Tokyo", name + " \u00b7 Japan", "JP");
    }

    private static Query query(Source source, Place place, String jmaCode) {
        return new Query(source, place, jmaCode, "en", "key", "host", "", "", "", null);
    }

    public static void main(String[] args) throws Exception {
        gateAndDetection();
        clientRejectsBeforeNetwork();
        verbatimMetadataParsing();
        tlsBehaviour();
        System.out.println("OK " + passed + " JMA checks passed");
    }

    private static void gateAndDetection() {
        Place tokyo = jp("Tokyo", 35.6895, 139.7619);
        Place busanKr = new Place("Busan", 35.1796, 129.0756, "Asia/Seoul",
            "Busan \u00b7 Busan \u00b7 South Korea", "KR");
        Place busanUnknown = new Place("Busan", 35.1796, 129.0756, "", "Busan", "");
        Place seoulUnknown = new Place("Seoul", 37.5665, 126.9780, "", "Seoul", "");
        Place taipeiUnknown = new Place("Taipei", 25.0330, 121.5654, "", "Taipei", "");

        check(JmaCompliance.isJapan(tokyo, ""), "JP country code -> Japan");
        check("country".equals(JmaCompliance.japanBasis(tokyo, "")), "country is the detection basis");
        check(JmaCompliance.isJapan(new Place("Unknown", 0.0, 0.0, "", "Unknown", "JP"), ""),
            "explicit JP country alone is enough");
        check(JmaCompliance.isJapan(new Place("Area only", 0.0, 0.0, "", ""), "130000"),
            "JMA area selector -> Japan");
        check("area".equals(JmaCompliance.japanBasis(new Place("Area only", 0.0, 0.0, "", ""), "130000")),
            "area selector is the detection basis");
        check(JmaCompliance.isJapanArea("130000") && JmaCompliance.isJapanArea("471000"),
            "real JMA office codes accepted by area selector");
        check(!JmaCompliance.isJapanArea("999999") && !JmaCompliance.isJapanArea("13000")
                && !JmaCompliance.isJapanArea(""),
            "unknown/malformed JMA codes are not an area selection");
        check(!JmaCompliance.isJapan(new Place("Area only", 0.0, 0.0, "", ""), "999999"),
            "invalid JMA code does not make a location Japanese");

        Place manualTokyo = new Place("35.69, 139.76", 35.69, 139.76, "", "35.69, 139.76", "");
        check("coords".equals(JmaCompliance.japanBasis(manualTokyo, "")),
            "JP coordinates without country/name -> Japan");
        Place manualSapporo = new Place("43.06, 141.35", 43.06, 141.35, "", "43.06, 141.35", "");
        check("coords".equals(JmaCompliance.japanBasis(manualSapporo, "")),
            "Sapporo coordinates without country/name -> Japan");
        Place hachijo = new Place("33.11, 139.79", 33.1094, 139.7856, "", "33.11, 139.79", "");
        check("coords".equals(JmaCompliance.japanBasis(hachijo, "")),
            "remote Japanese island (Hachijojima) coordinates still detected");
        Place ogasawara = new Place("27.09, 142.19", 27.0949, 142.1919, "", "27.09, 142.19", "");
        check("coords".equals(JmaCompliance.japanBasis(ogasawara, "")),
            "Ogasawara coordinates still detected");
        Place nameHint = new Place("Tokyo", 0.0, 0.0, "", "Tokyo, Japan", "");
        check("name".equals(JmaCompliance.japanBasis(nameHint, "")),
            "Japan name hint without coordinates -> Japan");

        check(!JmaCompliance.isJapan(busanKr, ""), "explicit foreign country KR overrides island proximity");
        check(!JmaCompliance.isJapan(busanUnknown, ""),
            "Busan without country code is not mistaken for Japan");
        check(!JmaCompliance.isJapan(seoulUnknown, ""), "Seoul without country code is not Japan");
        check(!JmaCompliance.isJapan(taipeiUnknown, ""), "Taipei without country code is not Japan");
        check(!JmaCompliance.isJapan(new Place("New York", 40.7128, -74.0060,
            "America/New_York", "New York \u00b7 United States", "US"), ""), "New York is not Japan");

        Source[] nonJma = new Source[]{
            Source.OPEN, Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE, Source.CUSTOM
        };
        for (int i = 0; i < nonJma.length; i++) {
            JmaCompliance.Verdict v = JmaCompliance.evaluate(nonJma[i], tokyo, "");
            check(v.japan && v.blocked && !v.allowed, "JP + " + nonJma[i] + " is blocked");
            check(v.requiredSource == Source.JMA, "JP + " + nonJma[i] + " requires JMA");
            Query q = query(nonJma[i], tokyo, "");
            check(JmaCompliance.requiresJma(q), "requiresJma(Query) true for JP + " + nonJma[i]);
        }
        JmaCompliance.Verdict jma = JmaCompliance.evaluate(Source.JMA, tokyo, "130000");
        check(jma.japan && jma.allowed && !jma.blocked, "JP + JMA is allowed");
        check(!JmaCompliance.requiresJma(query(Source.JMA, tokyo, "130000")), "JMA-only gate lets JMA through");
        check(JmaCompliance.evaluate(Source.OPEN, busanKr, "").allowed,
            "non-JP + Open-Meteo allowed");
        check(JmaCompliance.evaluate(Source.QWEATHER, busanKr, "").allowed,
            "non-JP + QWeather allowed");
        check(JmaCompliance.evaluate(Source.OPEN, new Place("Area", 0, 0, "", ""), "130000").blocked,
            "area selector alone forces JMA for any source");

        JmaAreas.Area office = JmaCompliance.nearestArea(tokyo);
        check(office != null && "130000".equals(office.code), "Tokyo maps to JMA office 130000");
        JmaAreas.Area sapporo = JmaCompliance.nearestArea(
            new Place("Sapporo", 43.0618, 141.3545, "", "Sapporo", "JP"));
        check(sapporo != null && "016000".equals(sapporo.code), "Sapporo maps to JMA office 016000");
        JmaAreas.Area naha = JmaCompliance.nearestArea(
            new Place("Naha", 26.2124, 127.6809, "", "Naha", "JP"));
        check(naha != null && "471000".equals(naha.code), "Naha maps to JMA office 471000");
    }

    private static void clientRejectsBeforeNetwork() throws Exception {
        final int[] calls = new int[]{0};
        WeatherClient.WeatherGet counting = new WeatherClient.WeatherGet() {
            @Override
            public String get(String url, Map<String, String> headers) {
                calls[0]++;
                return "{}";
            }
        };
        WeatherClient client = new WeatherClient(null, counting);
        Place tokyo = jp("Tokyo", 35.6895, 139.7619);
        Source[] nonJma = new Source[]{
            Source.OPEN, Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE, Source.CUSTOM
        };
        for (int i = 0; i < nonJma.length; i++) {
            Query q = query(nonJma[i], tokyo, "");
            boolean rejected = false;
            try {
                client.fetch(q);
            } catch (WeatherClient.JmaOnlyException expected) {
                rejected = true;
            }
            check(rejected, "WeatherClient rejects JP + " + nonJma[i] + " with JmaOnlyException");
        }
        check(calls[0] == 0, "blocked JP queries perform zero network calls");
    }

    private static String jmaFixtureForecast() throws Exception {
        JSONArray root = new JSONArray();
        JSONObject shortTerm = new JSONObject();
        shortTerm.put("publishingOffice", "\u6c17\u8c61\u5e81");
        shortTerm.put("reportDatetime", "2026-12-28T11:00:00+09:00");
        JSONArray series = new JSONArray();

        JSONObject s0 = new JSONObject();
        s0.put("timeDefines", new JSONArray().put("2026-12-28T11:00:00+09:00"));
        JSONObject a0 = new JSONObject();
        a0.put("area", new JSONObject().put("name", "\u6771\u4eac\u5730\u65b9").put("code", "130010"));
        a0.put("weatherCodes", new JSONArray().put(100));
        a0.put("weathers", new JSONArray().put("\u6674\u308c"));
        s0.put("areas", new JSONArray().put(a0));
        series.put(s0);

        JSONObject s1 = new JSONObject();
        s1.put("timeDefines", new JSONArray());
        s1.put("areas", new JSONArray());
        series.put(s1);

        JSONObject stationArea = new JSONObject();
        stationArea.put("area", new JSONObject().put("name", "\u6771\u4eac").put("code", "44132"));
        JSONObject s2 = new JSONObject();
        s2.put("timeDefines", new JSONArray());
        s2.put("areas", new JSONArray().put(stationArea));
        series.put(s2);

        shortTerm.put("timeSeries", series);
        root.put(shortTerm);

        JSONObject outlook = new JSONObject();
        outlook.put("publishingOffice", "\u6c17\u8c61\u5e81");
        outlook.put("reportDatetime", "2026-12-28T11:00:00+09:00");
        JSONArray weekly = new JSONArray();

        JSONObject w0 = new JSONObject();
        w0.put("timeDefines", new JSONArray()
            .put("2099-01-01T00:00:00+09:00").put("2099-01-02T00:00:00+09:00"));
        JSONObject wa0 = new JSONObject();
        wa0.put("area", new JSONObject().put("name", "\u6771\u4eac\u5730\u65b9").put("code", "130010"));
        wa0.put("weatherCodes", new JSONArray().put(100).put(200));
        w0.put("areas", new JSONArray().put(wa0));
        weekly.put(w0);

        JSONObject w1 = new JSONObject();
        w1.put("timeDefines", new JSONArray()
            .put("2099-01-01T00:00:00+09:00").put("2099-01-02T00:00:00+09:00"));
        JSONObject wa1 = new JSONObject();
        wa1.put("area", new JSONObject().put("name", "\u6771\u4eac\u5730\u65b9").put("code", "130010"));
        wa1.put("tempsMin", new JSONArray().put("3").put("1"));
        wa1.put("tempsMax", new JSONArray().put("12").put("10"));
        w1.put("areas", new JSONArray().put(wa1));
        weekly.put(w1);

        outlook.put("timeSeries", weekly);
        root.put(outlook);
        return root.toString();
    }

    private static void verbatimMetadataParsing() throws Exception {
        final String bulletin = "\u3000\u95a2\u6771\u7532\u4fe1\u5730\u65b9\u306f\u3001\u9ad8\u6c17\u5727\u306b\u7de9\u3084\u304b\u306b\u8986\u308f\u308c\u3066\u3044\u307e\u3059\u3002\n\n"
            + "\u3000\u6771\u4eac\u5730\u65b9\u306f\u3001\u6674\u308c\u3066\u3044\u307e\u3059\u3002\n\n"
            + "\u3000\uff12\uff19\u65e5\u306f\u6674\u308c\u308b\u3067\u3057\u3087\u3046\u3002";
        final String headline = "\u898b\u51fa\u3057\u30c6\u30ad\u30b9\u30c8";
        final String publishingOffice = "\u6771\u4eac\u7ba1\u533a\u6c17\u8c61\u53f0";
        final String reportDatetime = "2026-12-28T16:35:00+09:00";

        String tz = "Asia/Tokyo";
        SimpleDateFormat stampFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        stampFormat.setTimeZone(TimeZone.getTimeZone(tz));
        String stamp = stampFormat.format(new Date()) + "T15:00:00+09:00";
        String ymd = stamp.substring(0, 10).replace("-", "");

        Map<String, String> pages = new HashMap<String, String>();
        pages.put("https://www.jma.go.jp/bosai/forecast/data/forecast/130000.json",
            jmaFixtureForecast());
        JSONObject overview = new JSONObject();
        overview.put("publishingOffice", publishingOffice);
        overview.put("reportDatetime", reportDatetime);
        overview.put("targetArea", "\u6771\u4eac\u90fd");
        overview.put("headlineText", headline);
        overview.put("text", bulletin);
        pages.put("https://www.jma.go.jp/bosai/forecast/data/overview_forecast/130000.json",
            overview.toString());
        pages.put("https://www.jma.go.jp/bosai/amedas/data/latest_time.txt", stamp + "\n");
        JSONObject obs = new JSONObject();
        obs.put("temp", new JSONArray().put(5.0).put(0));
        obs.put("humidity", new JSONArray().put(50).put(0));
        obs.put("maxTemp", new JSONArray().put(12.0).put(0));
        obs.put("minTemp", new JSONArray().put(1.0).put(0));
        JSONObject point = new JSONObject();
        point.put(ymd + "150000", obs);
        pages.put("https://www.jma.go.jp/bosai/amedas/data/point/44132/" + ymd + "_15.json",
            point.toString());

        final List<String> requested = new ArrayList<String>();
        WeatherClient.WeatherGet transport = new WeatherClient.WeatherGet() {
            @Override
            public String get(String url, Map<String, String> headers) throws IOException {
                requested.add(url);
                String page = pages.get(url);
                if (page == null) throw new IOException("unexpected URL " + url);
                return page;
            }
        };
        WeatherClient client = new WeatherClient(null, transport);
        Place tokyo = jp("Tokyo", 35.6895, 139.7619);
        Report report = client.fetch(query(Source.JMA, tokyo, "130000"));

        check(report != null, "JMA fetch returns a report");
        check("\u6771\u4eac".equals(report.city), "JMA report city comes from the AMeDAS station area");
        check(report.publishingOffice.equals(publishingOffice),
            "publishingOffice is the overview_forecast value verbatim");
        check(report.reportDatetime.equals(reportDatetime),
            "reportDatetime is the overview_forecast value verbatim");
        check(report.overview.equals(bulletin), "overview text is byte-for-byte verbatim");
        check(report.overview.length() == bulletin.length()
                && report.overview.charAt(0) == '\u3000' && report.overview.indexOf("\n\n") >= 0,
            "overview keeps leading full-width space and blank lines");
        check(report.overviewHeadline.equals(headline), "headlineText parsed verbatim");
        check("\u6771\u4eac\u90fd".equals(report.overviewArea), "targetArea parsed verbatim");
        check(report.description.length() == 0,
            "bulletin text is not smuggled into the tile description");
        check(report.temp != null && report.temp.intValue() == 5, "AMeDAS observation temperature parsed");
        check(report.humidity != null && report.humidity.intValue() == 50, "AMeDAS humidity parsed");
        check(report.high != null && report.high.intValue() == 12
            && report.low != null && report.low.intValue() == 1, "AMeDAS observed high/low parsed");
        check(report.days.size() == 2, "two future JMA forecast days parsed");
        check("2099-01-01".equals(report.days.get(0).date)
            && report.days.get(0).high != null && report.days.get(0).high.intValue() == 12
            && report.days.get(0).low != null && report.days.get(0).low.intValue() == 3,
            "first forecast day values are exact");
        check("2099-01-02".equals(report.days.get(1).date)
            && report.days.get(1).high != null && report.days.get(1).high.intValue() == 10
            && report.days.get(1).low != null && report.days.get(1).low.intValue() == 1,
            "second forecast day values are exact");
        // The detail page shows humanised dates while the model keeps raw strings verbatim.
        check("2099/01/01".equals(WeatherModels.humanizeJmaDate(report.days.get(0).date)),
            "display-only JMA date humanisation keeps the raw Day.date untouched");
        check("2026/12/28 16:35".equals(
                WeatherModels.humanizeJmaDate("2026-12-28T16:35:00+09:00")),
            "JMA report timestamps display as YYYY/MM/DD HH:mm without seconds/offset");
        check(report.days.get(0).sky == Sky.SUN && report.days.get(1).sky == Sky.CLOUD,
            "JMA weather codes mapped without changing source text");
        boolean allHttpsJma = !requested.isEmpty();
        for (int i = 0; i < requested.size(); i++) {
            if (!requested.get(i).startsWith("https://www.jma.go.jp/bosai/")) allHttpsJma = false;
        }
        check(allHttpsJma, "all JMA requests are HTTPS to www.jma.go.jp only");
        check(requested.contains("https://www.jma.go.jp/bosai/forecast/data/overview_forecast/130000.json"),
            "official overview_forecast endpoint requested");
        check(requested.contains("https://www.jma.go.jp/bosai/amedas/data/latest_time.txt"),
            "AMeDAS observation fetched separately from the forecast");

        Report decoded = Report.decode(report.encode());
        check(decoded.equals(report), "Report cache round-trip keeps every JMA field");
        check(decoded.overview.equals(bulletin) && decoded.publishingOffice.equals(publishingOffice)
            && decoded.reportDatetime.equals(reportDatetime)
            && decoded.overviewHeadline.equals(headline),
            "cached JMA metadata decodes verbatim");

        // Old caches (before these fields existed) must decode safely with empty metadata.
        JSONObject old = new JSONObject();
        old.put("city", "Tokyo");
        old.put("temp", 5);
        old.put("sky", "SUN");
        old.put("high", 12);
        old.put("low", 1);
        old.put("humid", 50);
        old.put("feels", JSONObject.NULL);
        old.put("days", new JSONArray());
        old.put("desc", "");
        Report legacy = Report.decode(old.toString());
        check(legacy.overview.length() == 0 && legacy.publishingOffice.length() == 0
            && legacy.reportDatetime.length() == 0 && legacy.overviewHeadline.length() == 0
            && legacy.overviewArea.length() == 0,
            "old cached report without JMA metadata still decodes (missing = empty -> —)");

        // Overview missing: forecast data remains, metadata is empty, never substituted.
        final Map<String, String> missingOverview = new HashMap<String, String>(pages);
        missingOverview.remove("https://www.jma.go.jp/bosai/forecast/data/overview_forecast/130000.json");
        WeatherClient noOverview = new WeatherClient(null, new WeatherClient.WeatherGet() {
            @Override
            public String get(String url, Map<String, String> headers) throws IOException {
                String page = missingOverview.get(url);
                if (page == null) throw new IOException("HTTP 404");
                return page;
            }
        });
        Report partial = noOverview.fetch(query(Source.JMA, tokyo, "130000"));
        check(partial.overview.length() == 0 && partial.publishingOffice.length() == 0
                && partial.reportDatetime.length() == 0,
            "missing overview leaves metadata empty (shown as —), no fallback data");
        check(partial.days.size() == 2 && partial.temp != null,
            "missing overview does not discard the official JMA forecast values");
    }

    private static void tlsBehaviour() throws Exception {
        check(WeatherClient.isTlsFailure(new SSLHandshakeException("handshake failed")),
            "SSLHandshakeException classified as TLS failure");
        check(WeatherClient.isTlsFailure(new IOException("wrapped",
                new SSLPeerUnverifiedException("peer not verified"))),
            "wrapped TLS error classified as TLS failure");
        check(!WeatherClient.isTlsFailure(new IOException("HTTP 500")),
            "plain HTTP error is not mislabelled as TLS");
        check(!WeatherClient.isTlsFailure(new RuntimeException("socket closed")),
            "generic failure is not mislabelled as TLS");

        boolean rejectedHttp = false;
        try {
            new WeatherClient.WeatherHttp().get("http://www.jma.go.jp/bosai/forecast/", Collections.<String, String>emptyMap());
        } catch (IllegalArgumentException expected) {
            rejectedHttp = true;
        }
        check(rejectedHttp, "cleartext JMA request is rejected before any socket is opened");
    }
}
