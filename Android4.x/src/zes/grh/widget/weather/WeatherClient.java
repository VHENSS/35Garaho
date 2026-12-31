package zes.grh.widget.weather;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import zes.grh.compat.Compat;
import zes.grh.compat.Tls12SocketFactory;
import zes.grh.widget.weather.WeatherModels.Day;
import zes.grh.widget.weather.WeatherModels.Place;
import zes.grh.widget.weather.WeatherModels.Query;
import zes.grh.widget.weather.WeatherModels.Report;
import zes.grh.widget.weather.WeatherModels.Sky;
import zes.grh.widget.weather.WeatherModels.Source;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SimpleTimeZone;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.net.ssl.HttpsURLConnection;

/**
 * Blocking weather network client across all 6 supported providers.
 * Always invoke on an IO thread (e.g. via AsyncPool).
 */
public final class WeatherClient {

    /** Thrown when a Japanese location is paired with a non-JMA forecast source. */
    public static final class JmaOnlyException extends IllegalArgumentException {
        public JmaOnlyException() {
            super("Japan locations accept official JMA forecast data only");
        }
    }

    public static final class HttpStatus extends IOException {
        public final int code;

        public HttpStatus(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    public interface WeatherGet {
        String get(String url, Map<String, String> headers) throws IOException;
    }

    public static final class Region {
        public final String code;
        public final String name;

        public Region(String code, String name) {
            this.code = code;
            this.name = name;
        }
    }

    /** No redirects with user-supplied credentials. Limit decompressed input on older tablets. */
    public static final class WeatherHttp implements WeatherGet {
        private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z0-9_-]+");

        /** Last-Modified of the most recent 200 response; null otherwise (kept volatile for IO reads). */
        public volatile String lastModified;

        @Override
        public String get(String url, Map<String, String> headers) throws IOException {
            if (url == null || url.length() > 8192) throw new IllegalArgumentException();
            URL address = new URL(url);
            if (!"https".equals(address.getProtocol())
                || address.getHost() == null || (address.getHost().trim().length() == 0)
                || address.getUserInfo() != null) {
                throw new IllegalArgumentException();
            }
            HttpsURLConnection connection = (HttpsURLConnection) address.openConnection();
            InputStream raw = null;
            InputStream input = null;
            try {
                Tls12SocketFactory.applyIfHttps(connection);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(8500);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("User-Agent", "35Garaho/" + zes.grh.BuildConfig.VERSION_NAME + " (zes.grh; Android)");
                connection.setRequestProperty("Accept-Encoding", "gzip");
                if (headers != null) {
                    for (Map.Entry<String, String> entry : headers.entrySet()) {
                        String name = entry.getKey();
                        String value = entry.getValue();
                        if (name == null || value == null
                            || !HEADER_NAME.matcher(name).matches()
                            || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                            throw new IllegalArgumentException();
                        }
                        connection.setRequestProperty(name, value);
                    }
                }
                int status;
                try {
                    status = connection.getResponseCode();
                } catch (IOException e) {
                    throw e;
                } catch (Throwable t) {
                    throw Compat.ioException("Connection error", t);
                }
                if (status == 304) throw new HttpStatus(304);
                if (status < 200 || status > 299) throw new HttpStatus(status);
                lastModified = connection.getHeaderField("Last-Modified");
                raw = connection.getInputStream();
                input = "gzip".equalsIgnoreCase(connection.getContentEncoding())
                    ? new GZIPInputStream(raw)
                    : raw;
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                while (true) {
                    int count = input.read(buffer);
                    if (count < 0) break;
                    if (data.size() + count > 2 * 1024 * 1024) {
                        throw new IllegalArgumentException("Response too large");
                    }
                    data.write(buffer, 0, count);
                }
                return data.toString("UTF-8");
            } catch (IOException e) {
                throw e;
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Throwable t) {
                throw Compat.ioException("TLS/HTTP failure", t);
            } finally {
                if (input != null) {
                    try { input.close(); } catch (Throwable ignored) {}
                } else if (raw != null) {
                    try { raw.close(); } catch (Throwable ignored) {}
                }
                try { connection.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private static final class Sample {
        final long at;
        final int temp;
        final Sky sky;

        Sample(long at, int temp, Sky sky) {
            this.at = at;
            this.temp = temp;
            this.sky = sky;
        }
    }

    private static final String JMA_ROOT = "https://www.jma.go.jp/bosai";
    private static final Pattern STATION_RE = Pattern.compile("[0-9]{5}");
    private static final Pattern JMA_CODE_RE = Pattern.compile("[0-9]{6}");
    private static final Pattern HOST_RE = Pattern.compile("[A-Za-z0-9.-]+");
    private static final Pattern TOKEN_RE = Pattern.compile("\\{(lat|lon|city|key)\\}");

    private final SharedPreferences cachePrefs;
    private final WeatherGet transport;

    public WeatherClient() {
        this(null, new WeatherHttp());
    }

    public WeatherClient(SharedPreferences cachePrefs) {
        this(cachePrefs, new WeatherHttp());
    }

    public WeatherClient(SharedPreferences cachePrefs, WeatherGet transport) {
        this.cachePrefs = cachePrefs;
        this.transport = transport != null ? transport : new WeatherHttp();
    }

    private static boolean isBlank(String s) {
        return s == null || (s.trim().length() == 0);
    }

    /**
     * True for TLS handshake / certificate / hostname failures. Used only to show a
     * calm "secure connection could not be established — no data shown" notice; the
     * client never disables verification, downgrades or retries over cleartext.
     */
    public static boolean isTlsFailure(Throwable throwable) {
        Throwable t = throwable;
        for (int depth = 0; t != null && depth < 8; depth++, t = t.getCause()) {
            if (t instanceof javax.net.ssl.SSLException
                || t instanceof java.security.cert.CertificateException) {
                return true;
            }
            String name = t.getClass().getName().toLowerCase(Locale.US);
            String message = t.getMessage() != null ? t.getMessage().toLowerCase(Locale.US) : "";
            if (name.indexOf("ssl") >= 0 || name.indexOf("certificate") >= 0
                || message.indexOf("sslhandshake") >= 0 || message.indexOf("certificate") >= 0
                || message.indexOf("trust anchor") >= 0 || message.indexOf("hostname") >= 0) {
                return true;
            }
        }
        return false;
    }

    private static String encode(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    private static String coord(double x) {
        return String.format(Locale.US, "%.4f", Double.valueOf(x));
    }

    private JSONObject request(String url) throws Exception {
        return request(url, Collections.<String, String>emptyMap());
    }

    private JSONObject request(String url, Map<String, String> headers) throws Exception {
        return new JSONObject(transport.get(url, headers));
    }

    public List<Place> cities(String phrase, String language) throws Exception {
        if (isBlank(phrase)) throw new IllegalArgumentException();
        String url = "https://geocoding-api.open-meteo.com/v1/search?name=" + encode(phrase.trim())
            + "&count=12&language=" + language + "&format=json";
        JSONArray results = request(url).optJSONArray("results");
        if (results == null) return Collections.emptyList();
        List<JSONObject> objs = WeatherModels.objects(results);
        List<Place> out = new ArrayList<Place>(objs.size());
        for (int i = 0; i < objs.size(); i++) {
            JSONObject obj = objs.get(i);
            String name = obj.getString("name");
            LinkedHashSet<String> parts = new LinkedHashSet<String>();
            if (!isBlank(name)) parts.add(name);
            String admin1 = obj.optString("admin1");
            if (!isBlank(admin1)) parts.add(admin1);
            String country = obj.optString("country");
            if (!isBlank(country)) parts.add(country);
            StringBuilder label = new StringBuilder();
            for (String part : parts) {
                if (label.length() > 0) label.append(" \u00b7 ");
                label.append(part);
            }
            out.add(new Place(
                name,
                obj.getDouble("latitude"),
                obj.getDouble("longitude"),
                obj.optString("timezone"),
                label.toString(),
                obj.optString("country_code", "")
            ));
        }
        return out;
    }

    public List<Region> regions(String language) throws Exception {
        JSONObject offices = request(JMA_ROOT + "/common/const/area.json").getJSONObject("offices");
        List<String> keys = new ArrayList<String>();
        Iterator<?> it = offices.keys();
        while (it.hasNext()) {
            keys.add((String) it.next());
        }
        Collections.sort(keys);
        List<Region> out = new ArrayList<Region>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            String code = keys.get(i);
            JSONObject office = offices.getJSONObject(code);
            String name = "en".equals(language)
                ? office.optString("enName", office.getString("name"))
                : office.getString("name");
            out.add(new Region(code, name));
        }
        return out;
    }

    public Report fetch(Query q) throws Exception {
        if (q == null) throw new IllegalArgumentException();
        // 気象業務法 hard gate: Japanese locations accept the official JMA source only.
        // Checked before any network access or credential validation so there is no
        // chance of a silent fallback, blending or foreign forecast for Japan.
        if (JmaCompliance.requiresJma(q)) throw new JmaOnlyException();
        double lat = q.place.lat;
        double lon = q.place.lon;
        if (Double.isNaN(lat) || Double.isNaN(lon) || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException();
        }
        if ((q.source == Source.QWEATHER || q.source == Source.OPEN_WEATHER || q.source == Source.SENIVERSE)
            && isBlank(q.key)) {
            throw new IllegalArgumentException();
        }
        switch (q.source) {
            case OPEN: return open(q.place);
            case JMA: return jma(q.jmaCode);
            case QWEATHER: return qweather(q);
            case OPEN_WEATHER: return openWeather(q);
            case SENIVERSE: return seniverse(q);
            case CUSTOM: return custom(q);
            default: throw new IllegalArgumentException();
        }
    }

    private Report open(Place p) throws Exception {
        JSONObject root = request(
            "https://api.open-meteo.com/v1/forecast?latitude=" + coord(p.lat)
                + "&longitude=" + coord(p.lon)
                + "&models=best_match&timezone=auto&forecast_days=6"
                + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m"
                + "&daily=temperature_2m_max,temperature_2m_min,weather_code"
        );
        JSONObject current = root.getJSONObject("current");
        JSONObject daily = root.getJSONObject("daily");
        JSONArray dates = daily.getJSONArray("time");
        JSONArray codes = daily.getJSONArray("weather_code");
        int count = Math.min(5, Math.max(0, dates.length() - 1));
        List<Day> days = new ArrayList<Day>(count);
        for (int i = 1; i < dates.length() && days.size() < 5; i++) {
            days.add(new Day(
                dates.getString(i),
                Sky.wmo(codes.getInt(i)),
                WeatherModels.at(daily, "temperature_2m_max", i),
                WeatherModels.at(daily, "temperature_2m_min", i)
            ));
        }
        int code = current.getInt("weather_code");
        double wind = current.optDouble("wind_speed_10m");
        Sky sky = (code >= 0 && code <= 3 && !Double.isNaN(wind) && wind >= 50.0)
            ? Sky.WIND
            : Sky.wmo(code, current.optInt("is_day", 1) == 1);
        Integer temp = WeatherModels.number(current, "temperature_2m");
        if (temp == null) throw new IllegalArgumentException("Missing temperature");
        return new Report(
            p.name,
            temp,
            sky,
            WeatherModels.at(daily, "temperature_2m_max", 0),
            WeatherModels.at(daily, "temperature_2m_min", 0),
            WeatherModels.number(current, "relative_humidity_2m"),
            WeatherModels.number(current, "apparent_temperature"),
            days,
            ""
        );
    }

    private JSONObject observation(String station) throws Exception {
        if (station == null || !STATION_RE.matcher(station).matches()) {
            throw new IllegalArgumentException();
        }
        String stamp = transport.get(JMA_ROOT + "/amedas/data/latest_time.txt",
            Collections.<String, String>emptyMap()).trim();
        String datePart = stamp.length() >= 10 ? stamp.substring(0, 10) : stamp;
        String date = datePart.replace("-", "");
        int hr = Integer.parseInt(stamp.substring(11, 13)) / 3 * 3;
        String hour = hr < 10 ? ("0" + hr) : String.valueOf(hr);
        JSONObject recent = request(JMA_ROOT + "/amedas/data/point/" + station + "/" + date + "_" + hour + ".json");
        String maxKey = null;
        Iterator<?> it = recent.keys();
        while (it.hasNext()) {
            String k = (String) it.next();
            if (maxKey == null || k.compareTo(maxKey) > 0) maxKey = k;
        }
        if (maxKey == null) throw new IllegalStateException("No observations");
        return recent.getJSONObject(maxKey);
    }

    private static Integer jmaObsValue(JSONObject obs, String key) {
        if (obs == null) return null;
        Integer flag = WeatherModels.at(obs, key, 1);
        if (flag == null || flag.intValue() != 0) return null;
        return WeatherModels.at(obs, key, 0);
    }

    private static final class JmaOverview {
        final String publishingOffice;
        final String reportDatetime;
        final String targetArea;
        final String headlineText;
        final String text;

        JmaOverview(String publishingOffice, String reportDatetime, String targetArea,
                    String headlineText, String text) {
            this.publishingOffice = publishingOffice;
            this.reportDatetime = reportDatetime;
            this.targetArea = targetArea;
            this.headlineText = headlineText;
            this.text = text;
        }
    }

    private static String exactText(JSONObject obj, String name) {
        if (obj == null || !obj.has(name) || obj.isNull(name)) return "";
        String value = obj.optString(name, "");
        return value != null ? value : "";
    }

    /**
     * Official 天気概況 bulletin: every field is kept exactly as published, including
     * whitespace and line breaks. Values are never trimmed, rewritten or combined with
     * another provider.
     */
    private JmaOverview jmaOverview(String code) throws Exception {
        JSONObject obj = request(JMA_ROOT + "/forecast/data/overview_forecast/" + code + ".json");
        return new JmaOverview(
            exactText(obj, "publishingOffice"),
            exactText(obj, "reportDatetime"),
            exactText(obj, "targetArea"),
            exactText(obj, "headlineText"),
            exactText(obj, "text")
        );
    }

    private Report jma(String code) throws Exception {
        if (code == null || !JMA_CODE_RE.matcher(code).matches()) {
            throw new IllegalArgumentException();
        }
        JSONArray root = new JSONArray(transport.get(
            JMA_ROOT + "/forecast/data/forecast/" + code + ".json",
            Collections.<String, String>emptyMap()
        ));
        JSONArray shortSeries = root.getJSONObject(0).getJSONArray("timeSeries");
        JSONObject brief = shortSeries.getJSONObject(0).getJSONArray("areas").getJSONObject(0);
        JSONObject station = shortSeries.getJSONObject(2).getJSONArray("areas").getJSONObject(0).getJSONObject("area");
        JSONObject obs = null;
        try {
            obs = observation(station.getString("code"));
        } catch (Throwable ignored) {}
        TimeZone zone = TimeZone.getTimeZone("Asia/Tokyo");
        String dateNow = WeatherModels.dateFormat("yyyy-MM-dd", zone).format(new Date());
        int hour = Calendar.getInstance(zone).get(Calendar.HOUR_OF_DAY);
        Sky kind = Sky.jma(brief.getJSONArray("weatherCodes").getInt(0));
        Sky sky;
        if (kind == Sky.SUN) {
            sky = (hour >= 6 && hour <= 17) ? kind : Sky.MOON;
        } else if (kind == Sky.PARTLY) {
            sky = (hour >= 6 && hour <= 17) ? kind : Sky.PARTLY_NIGHT;
        } else {
            sky = kind;
        }
        JSONObject sec1 = root.optJSONObject(1);
        JSONArray outlook = sec1 != null ? sec1.optJSONArray("timeSeries") : null;
        JSONObject forecast = outlook != null ? outlook.optJSONObject(0) : null;
        JSONArray dates = forecast != null ? forecast.optJSONArray("timeDefines") : null;
        JSONArray fcAreas = forecast != null ? forecast.optJSONArray("areas") : null;
        JSONObject fcArea0 = fcAreas != null ? fcAreas.optJSONObject(0) : null;
        JSONArray conditions = fcArea0 != null ? fcArea0.optJSONArray("weatherCodes") : null;
        JSONObject tempsBlock = outlook != null ? outlook.optJSONObject(1) : null;
        JSONArray tempAreas = tempsBlock != null ? tempsBlock.optJSONArray("areas") : null;
        JSONObject temps = tempAreas != null ? tempAreas.optJSONObject(0) : null;

        List<Day> days = new ArrayList<Day>(5);
        int nDates = dates != null ? dates.length() : 0;
        for (int i = 0; i < nDates && days.size() < 5; i++) {
            String rawDate = dates.getString(i);
            String date = rawDate.length() >= 10 ? rawDate.substring(0, 10) : rawDate;
            if (date.compareTo(dateNow) <= 0) continue;
            int condCode = conditions != null ? conditions.optInt(i, -1) : -1;
            days.add(new Day(
                date,
                Sky.jma(condCode),
                WeatherModels.at(temps, "tempsMax", i),
                WeatherModels.at(temps, "tempsMin", i)
            ));
        }
        JmaOverview overview = null;
        try {
            overview = jmaOverview(code);
        } catch (Throwable ignored) {
            // Missing overview is displayed as "—". Never substitute another source.
            overview = null;
        }
        // Never substitute a tomorrow forecast for the current temperature.
        return new Report(
            station.getString("name"),
            jmaObsValue(obs, "temp"),
            sky,
            jmaObsValue(obs, "maxTemp"),
            jmaObsValue(obs, "minTemp"),
            jmaObsValue(obs, "humidity"),
            null,
            days,
            "",
            overview != null ? overview.publishingOffice : "",
            overview != null ? overview.reportDatetime : "",
            overview != null ? overview.text : "",
            overview != null ? overview.headlineText : "",
            overview != null ? overview.targetArea : ""
        );
    }

    private List<Day> byDate(List<Sample> rows, TimeZone zone) {
        SimpleDateFormat format = WeatherModels.dateFormat("yyyy-MM-dd", zone);
        Calendar clock = Calendar.getInstance(zone);
        String today = format.format(new Date());
        Map<String, List<Sample>> grouped = new HashMap<String, List<Sample>>();
        for (int i = 0; i < rows.size(); i++) {
            Sample s = rows.get(i);
            String d = format.format(new Date(s.at));
            if (d.compareTo(today) < 0) continue;
            List<Sample> bucket = grouped.get(d);
            if (bucket == null) {
                bucket = new ArrayList<Sample>();
                grouped.put(d, bucket);
            }
            bucket.add(s);
        }
        List<Day> out = new ArrayList<Day>(grouped.size());
        for (Map.Entry<String, List<Sample>> entry : grouped.entrySet()) {
            String date = entry.getKey();
            List<Sample> data = entry.getValue();
            Sample middle = data.get(0);
            int bestDiff = Integer.MAX_VALUE;
            int maxTemp = Integer.MIN_VALUE;
            int minTemp = Integer.MAX_VALUE;
            for (int i = 0; i < data.size(); i++) {
                Sample item = data.get(i);
                clock.setTimeInMillis(item.at);
                int diff = Math.abs(clock.get(Calendar.HOUR_OF_DAY) - 12);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    middle = item;
                }
                if (item.temp > maxTemp) maxTemp = item.temp;
                if (item.temp < minTemp) minTemp = item.temp;
            }
            out.add(new Day(date, middle.sky, Integer.valueOf(maxTemp), Integer.valueOf(minTemp)));
        }
        Collections.sort(out, new Comparator<Day>() {
            @Override
            public int compare(Day a, Day b) {
                return a.date.compareTo(b.date);
            }
        });
        return out;
    }

    private static Sky owmCondition(JSONObject obj) throws Exception {
        JSONObject weather = obj.getJSONArray("weather").getJSONObject(0);
        return Sky.owm(weather.getInt("id"), weather.optString("icon").endsWith("n"));
    }

    private Report openWeather(Query q) throws Exception {
        String root = "https://api.openweathermap.org/data/2.5/";
        String query = "?units=metric&lat=" + coord(q.place.lat) + "&lon=" + coord(q.place.lon)
            + "&appid=" + encode(q.key);
        JSONObject now = request(root + "weather" + query);
        JSONObject main = now.getJSONObject("main");
        TimeZone zone = new SimpleTimeZone(now.optInt("timezone") * 1000, "city");
        List<Day> days;
        try {
            List<JSONObject> list = WeatherModels.objects(request(root + "forecast" + query).getJSONArray("list"));
            List<Sample> data = new ArrayList<Sample>(list.size());
            for (int i = 0; i < list.size(); i++) {
                JSONObject r = list.get(i);
                Integer degrees = WeatherModels.number(r.getJSONObject("main"), "temp");
                if (degrees == null) continue;
                data.add(new Sample(r.getLong("dt") * 1000L, degrees.intValue(), owmCondition(r)));
            }
            days = byDate(data, zone);
        } catch (Throwable ignored) {
            days = Collections.emptyList();
        }
        String todayStr = WeatherModels.dateFormat("yyyy-MM-dd", zone).format(new Date());
        Day today = (!days.isEmpty() && todayStr.equals(days.get(0).date)) ? days.get(0) : null;
        List<Day> future = new ArrayList<Day>(5);
        for (int i = 0; i < days.size() && future.size() < 5; i++) {
            Day d = days.get(i);
            if (d != today) future.add(d);
        }
        Integer temp = WeatherModels.number(main, "temp");
        if (temp == null) throw new IllegalArgumentException("Missing temperature");
        return new Report(
            q.place.name,
            temp,
            owmCondition(now),
            today != null && today.high != null ? today.high : WeatherModels.number(main, "temp_max"),
            today != null && today.low != null ? today.low : WeatherModels.number(main, "temp_min"),
            WeatherModels.number(main, "humidity"),
            WeatherModels.number(main, "feels_like"),
            future,
            ""
        );
    }

    private List<Day> qweatherDaily(String root, int count, String loc, Map<String, String> headers) throws Exception {
        List<JSONObject> list = WeatherModels.objects(request(root + count + "d" + loc, headers).getJSONArray("daily"));
        List<Day> out = new ArrayList<Day>(list.size());
        for (int i = 0; i < list.size(); i++) {
            JSONObject obj = list.get(i);
            out.add(new Day(
                obj.getString("fxDate"),
                Sky.qweather(obj.getInt("iconDay")),
                WeatherModels.number(obj, "tempMax"),
                WeatherModels.number(obj, "tempMin")
            ));
        }
        return out;
    }

    private Report qweather(Query q) throws Exception {
        String host = q.host;
        if (host.startsWith("https://")) host = host.substring("https://".length());
        while (host.endsWith("/")) host = host.substring(0, host.length() - 1);
        if (!HOST_RE.matcher(host).matches()) throw new IllegalArgumentException();
        String root = "https://" + host + "/v7/weather/";
        String loc = String.format(Locale.US, "?location=%.2f,%.2f",
            Double.valueOf(q.place.lon), Double.valueOf(q.place.lat));
        Map<String, String> headers = Collections.singletonMap("X-QW-Api-Key", q.key);
        JSONObject now = request(root + "now" + loc, headers).getJSONObject("now");
        List<Day> days;
        try {
            days = qweatherDaily(root, 7, loc, headers);
        } catch (Throwable t7) {
            try {
                days = qweatherDaily(root, 3, loc, headers);
            } catch (Throwable t3) {
                days = Collections.emptyList();
            }
        }
        Day first = days.isEmpty() ? null : days.get(0);
        List<Day> future = new ArrayList<Day>(5);
        for (int i = 1; i < days.size() && future.size() < 5; i++) {
            future.add(days.get(i));
        }
        Integer temp = WeatherModels.number(now, "temp");
        if (temp == null) throw new IllegalArgumentException("Missing temperature");
        return new Report(
            q.place.name,
            temp,
            Sky.qweather(now.getInt("icon")),
            first != null ? first.high : null,
            first != null ? first.low : null,
            WeatherModels.number(now, "humidity"),
            WeatherModels.number(now, "feelsLike"),
            future,
            ""
        );
    }

    private Report seniverse(Query q) throws Exception {
        String root = "https://api.seniverse.com/v3/weather/";
        String params = "?key=" + encode(q.key) + "&location=" + coord(q.place.lat) + ":" + coord(q.place.lon) + "&unit=c";
        JSONObject now = request(root + "now.json" + params)
            .getJSONArray("results").getJSONObject(0).getJSONObject("now");
        List<Day> days;
        try {
            List<JSONObject> list = WeatherModels.objects(
                request(root + "daily.json" + params + "&start=0&days=6")
                    .getJSONArray("results").getJSONObject(0).getJSONArray("daily")
            );
            days = new ArrayList<Day>(list.size());
            for (int i = 0; i < list.size(); i++) {
                JSONObject obj = list.get(i);
                days.add(new Day(
                    obj.getString("date"),
                    Sky.seniverse(obj.getInt("code_day")),
                    WeatherModels.number(obj, "high"),
                    WeatherModels.number(obj, "low")
                ));
            }
        } catch (Throwable ignored) {
            days = Collections.emptyList();
        }
        Day first = days.isEmpty() ? null : days.get(0);
        List<Day> future = new ArrayList<Day>(5);
        for (int i = 1; i < days.size() && future.size() < 5; i++) {
            future.add(days.get(i));
        }
        Integer temp = WeatherModels.number(now, "temperature");
        if (temp == null) throw new IllegalArgumentException("Missing temperature");
        return new Report(
            q.place.name,
            temp,
            Sky.seniverse(now.getInt("code")),
            first != null ? first.high : null,
            first != null ? first.low : null,
            WeatherModels.number(now, "humidity"),
            WeatherModels.number(now, "feels_like"),
            future,
            ""
        );
    }

    private static String fillTokens(String text, Map<String, String> tokens, boolean escape) throws IOException {
        Matcher m = TOKEN_RE.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String value = tokens.get(m.group(1));
            if (value == null) value = "";
            String rep = escape ? encode(value) : value;
            m.appendReplacement(sb, Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private Report custom(Query q) throws Exception {
        // Expand each placeholder once, so braces in a city or token cannot redirect another substitution.
        Map<String, String> tokens = new HashMap<String, String>(4);
        tokens.put("lat", coord(q.place.lat));
        tokens.put("lon", coord(q.place.lon));
        tokens.put("city", q.place.name);
        tokens.put("key", q.key);

        Map<String, String> headers = new HashMap<String, String>();
        String[] lines = q.headers.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (isBlank(line)) continue;
            int colon = line.indexOf(':');
            if (colon < 0) throw new IllegalArgumentException();
            String name = line.substring(0, colon).trim();
            String value = fillTokens(line.substring(colon + 1).trim(), tokens, false);
            headers.put(name, value);
        }
        String result = transport.get(fillTokens(q.url, tokens, true), headers);
        return JsonField.parse(result, q.place.name, q.paths);
    }
}
