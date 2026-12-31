package zes.grh.widget.weather;

import zes.grh.compat.Compat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Pattern;

public final class WeatherModels {

    private WeatherModels() {}

    public enum Source {
        OPEN(0), JMA(1), QWEATHER(3), OPEN_WEATHER(4), SENIVERSE(5), CUSTOM(6);

        public final int code;

        Source(int code) { this.code = code; }

        /**
         * Old builds stored 0 OPEN, 1 JMA, 2 MET (removed), 3 QWEATHER, 4 OPEN_WEATHER,
         * 5 SENIVERSE, 6 CUSTOM. The removed MET id (2) and any unknown value
         * transparently fall back to Open-Meteo so old preferences and backups never crash.
         */
        public static Source fromStored(int raw) {
            switch (raw) {
                case 1: return JMA;
                case 3: return QWEATHER;
                case 4: return OPEN_WEATHER;
                case 5: return SENIVERSE;
                case 6: return CUSTOM;
                default: return OPEN;
            }
        }
    }

    public enum Sky {
        SUN, MOON, PARTLY, PARTLY_NIGHT, CLOUD, DRIZZLE, RAIN, STORM,
        SNOW_LIGHT, SNOW, SLEET, MIST, WIND, UNKNOWN;

        public static Sky wmo(int code) {
            return wmo(code, true);
        }

        public static Sky wmo(int code, boolean day) {
            switch (code) {
                case 0: return day ? SUN : MOON;
                case 1:
                case 2: return day ? PARTLY : PARTLY_NIGHT;
                case 3: return CLOUD;
                case 45:
                case 48: return MIST;
                case 51:
                case 53:
                case 55:
                case 61:
                case 80: return DRIZZLE;
                case 56:
                case 57:
                case 66:
                case 67: return SLEET;
                case 63:
                case 65:
                case 81:
                case 82: return RAIN;
                case 71:
                case 77:
                case 85: return SNOW_LIGHT;
                case 73:
                case 75:
                case 86: return SNOW;
                case 95:
                case 96:
                case 99: return STORM;
                default: return UNKNOWN;
            }
        }

        public static Sky jma(int code) {
            switch (code) {
                case 100:
                case 130:
                    return SUN;
                case 101:
                case 110:
                case 111:
                case 131:
                case 132:
                case 201:
                case 210:
                case 211:
                case 223:
                    return PARTLY;
                case 200:
                case 209:
                case 250:
                    return CLOUD;
                case 104:
                case 105:
                case 115:
                case 116:
                case 117:
                case 204:
                case 205:
                case 215:
                case 216:
                case 217:
                    return SNOW;
                case 106:
                case 107:
                case 118:
                case 119:
                case 206:
                case 207:
                case 218:
                case 219:
                case 303:
                case 304:
                case 309:
                case 314:
                case 315:
                case 316:
                case 317:
                case 322:
                case 329:
                    return SLEET;
                case 308:
                case 350:
                    return STORM;
                case 102:
                case 103:
                case 202:
                case 203:
                    return DRIZZLE;
                default:
                    if (code >= 400 && code <= 499) return SNOW;
                    if (code >= 100 && code <= 399) return RAIN;
                    return UNKNOWN;
            }
        }

        public static Sky symbol(String name) {
            if (name == null) return UNKNOWN;
            String s = name.toLowerCase(Compat.ROOT);
            boolean night = s.endsWith("_night") || s.endsWith("_polartwilight");
            if (s.contains("thunder")) return STORM;
            if (s.contains("sleet")) return SLEET;
            if (s.contains("lightsnow")) return SNOW_LIGHT;
            if (s.contains("snow")) return SNOW;
            if (s.contains("lightrain") || s.contains("drizzle")) return DRIZZLE;
            if (s.contains("rain")) return RAIN;
            if (s.contains("mist") || s.contains("fog") || s.contains("haze")) return MIST;
            if (s.contains("wind")) return WIND;
            if (s.contains("partly") || s.contains("fair")) return night ? PARTLY_NIGHT : PARTLY;
            if (s.contains("cloud") || s.contains("overcast")) return CLOUD;
            if (s.contains("clear") || s.contains("sun")) return night ? MOON : SUN;
            return UNKNOWN;
        }

        public static Sky owm(int id, boolean night) {
            if (id >= 200 && id <= 299) return STORM;
            if ((id >= 300 && id <= 399) || id == 500 || id == 520) return DRIZZLE;
            if (id == 511 || (id >= 611 && id <= 616)) return SLEET;
            if (id >= 500 && id <= 599) return RAIN;
            if (id == 600 || id == 620) return SNOW_LIGHT;
            if (id >= 600 && id <= 699) return SNOW;
            if (id == 771 || id == 781) return WIND;
            if (id >= 700 && id <= 799) return MIST;
            if (id == 800) return night ? MOON : SUN;
            if (id == 801 || id == 802) return night ? PARTLY_NIGHT : PARTLY;
            if (id == 803 || id == 804) return CLOUD;
            return UNKNOWN;
        }

        public static Sky qweather(int id) {
            if (id == 100) return SUN;
            if (id == 150) return MOON;
            if (id == 101 || id == 102 || id == 103) return PARTLY;
            if (id == 151 || id == 152 || id == 153) return PARTLY_NIGHT;
            if (id == 104 || id == 154) return CLOUD;
            if (id >= 200 && id <= 299) return WIND;
            if (id == 302 || id == 303 || id == 304) return STORM;
            if (id == 300 || id == 305 || id == 309 || id == 350) return DRIZZLE;
            if (id == 313 || (id >= 404 && id <= 406) || id == 456) return SLEET;
            if (id >= 300 && id <= 399) return RAIN;
            if (id == 400) return SNOW_LIGHT;
            if (id >= 400 && id <= 499) return SNOW;
            if (id >= 500 && id <= 599) return MIST;
            return UNKNOWN;
        }

        public static Sky seniverse(int id) {
            if (id == 0 || id == 2) return SUN;
            if (id == 1 || id == 3) return MOON;
            if (id == 4 || id == 5 || id == 7) return PARTLY;
            if (id == 6 || id == 8) return PARTLY_NIGHT;
            if (id == 9) return CLOUD;
            if (id == 10 || id == 13) return DRIZZLE;
            if (id == 11 || id == 12) return STORM;
            if (id >= 14 && id <= 18) return RAIN;
            if (id == 19) return SLEET;
            if (id == 20 || id == 21) return SNOW_LIGHT;
            if (id >= 22 && id <= 25) return SNOW;
            if (id >= 26 && id <= 31) return MIST;
            if (id >= 32 && id <= 36) return WIND;
            return UNKNOWN;
        }
    }

    public static final class Place {
        public final String name;
        public final double lat;
        public final double lon;
        public final String zone;
        public final String label;
        /** ISO country code from the geocoder/reverse geocoder, e.g. "JP"; may be "". */
        public final String country;

        public Place(String name, double lat, double lon, String zone) {
            this(name, lat, lon, zone, name, "");
        }

        public Place(String name, double lat, double lon, String zone, String label) {
            this(name, lat, lon, zone, label, "");
        }

        public Place(String name, double lat, double lon, String zone, String label, String country) {
            this.name = name != null ? name : "";
            this.lat = lat;
            this.lon = lon;
            this.zone = zone != null ? zone : "";
            this.label = label != null ? label : this.name;
            this.country = country != null ? country : "";
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Place)) return false;
            Place p = (Place) o;
            return Double.compare(p.lat, lat) == 0
                && Double.compare(p.lon, lon) == 0
                && name.equals(p.name)
                && zone.equals(p.zone)
                && label.equals(p.label)
                && country.equals(p.country);
        }

        @Override
        public int hashCode() {
            int r = name.hashCode();
            long t = Double.doubleToLongBits(lat);
            r = 31 * r + (int) (t ^ (t >>> 32));
            t = Double.doubleToLongBits(lon);
            r = 31 * r + (int) (t ^ (t >>> 32));
            r = 31 * r + zone.hashCode();
            r = 31 * r + label.hashCode();
            r = 31 * r + country.hashCode();
            return r;
        }
    }

    public static final class Query {
        public final Source source;
        public final Place place;
        public final String jmaCode;
        public final String language;
        public final String key;
        public final String host;
        public final String contact;
        public final String url;
        public final String headers;
        public final List<String> paths;

        public Query(Source source, Place place, String jmaCode, String language, String key,
                     String host, String contact, String url, String headers, List<String> paths) {
            this.source = source != null ? source : Source.OPEN;
            this.place = place != null ? place : new Place("", 0.0, 0.0, "");
            this.jmaCode = jmaCode != null ? jmaCode : "";
            this.language = language != null ? language : "en";
            this.key = key != null ? key : "";
            this.host = host != null ? host : "";
            this.contact = contact != null ? contact : "";
            this.url = url != null ? url : "";
            this.headers = headers != null ? headers : "";
            this.paths = paths != null
                ? Collections.unmodifiableList(new ArrayList<String>(paths))
                : Collections.<String>emptyList();
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Query)) return false;
            Query q = (Query) o;
            return source == q.source
                && place.equals(q.place)
                && jmaCode.equals(q.jmaCode)
                && language.equals(q.language)
                && key.equals(q.key)
                && host.equals(q.host)
                && contact.equals(q.contact)
                && url.equals(q.url)
                && headers.equals(q.headers)
                && paths.equals(q.paths);
        }

        @Override
        public int hashCode() {
            int r = source.hashCode();
            r = 31 * r + place.hashCode();
            r = 31 * r + jmaCode.hashCode();
            r = 31 * r + language.hashCode();
            r = 31 * r + key.hashCode();
            r = 31 * r + host.hashCode();
            r = 31 * r + contact.hashCode();
            r = 31 * r + url.hashCode();
            r = 31 * r + headers.hashCode();
            r = 31 * r + paths.hashCode();
            return r;
        }
    }

    public static final class Day {
        public final String date;
        public final Sky sky;
        public final Integer high;
        public final Integer low;
        public final String range;

        public Day(String date, Sky sky, Integer high, Integer low) {
            this.date = date != null ? date : "";
            this.sky = sky != null ? sky : Sky.UNKNOWN;
            this.high = high;
            this.low = low;
            this.range = highs(high, low);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Day)) return false;
            Day d = (Day) o;
            return date.equals(d.date)
                && sky == d.sky
                && eq(high, d.high)
                && eq(low, d.low);
        }

        @Override
        public int hashCode() {
            int r = date.hashCode();
            r = 31 * r + sky.hashCode();
            r = 31 * r + (high != null ? high.hashCode() : 0);
            r = 31 * r + (low != null ? low.hashCode() : 0);
            return r;
        }
    }

    public static final class Report {
        public final String city;
        public final Integer temp;
        public final Sky sky;
        public final Integer high;
        public final Integer low;
        public final Integer humidity;
        public final Integer feels;
        public final List<Day> days;
        public final String description;
        /**
         * JMA overview_forecast metadata, kept verbatim from the official bulletin.
         * Empty string means "not available" (never filled from another source).
         */
        public final String publishingOffice;
        public final String reportDatetime;
        public final String overview;
        public final String overviewHeadline;
        public final String overviewArea;

        public Report(String city, Integer temp, Sky sky, Integer high, Integer low,
                      Integer humidity, Integer feels, List<Day> days, String description) {
            this(city, temp, sky, high, low, humidity, feels, days, description,
                "", "", "", "", "");
        }

        public Report(String city, Integer temp, Sky sky, Integer high, Integer low,
                      Integer humidity, Integer feels, List<Day> days, String description,
                      String publishingOffice, String reportDatetime, String overview,
                      String overviewHeadline, String overviewArea) {
            this.city = city != null ? city : "";
            this.temp = temp;
            this.sky = sky != null ? sky : Sky.UNKNOWN;
            this.high = high;
            this.low = low;
            this.humidity = humidity;
            this.feels = feels;
            this.days = days != null
                ? Collections.unmodifiableList(new ArrayList<Day>(days))
                : Collections.<Day>emptyList();
            this.description = description != null ? description : "";
            this.publishingOffice = publishingOffice != null ? publishingOffice : "";
            this.reportDatetime = reportDatetime != null ? reportDatetime : "";
            this.overview = overview != null ? overview : "";
            this.overviewHeadline = overviewHeadline != null ? overviewHeadline : "";
            this.overviewArea = overviewArea != null ? overviewArea : "";
        }

        public String encode() {
            try {
                JSONArray series = new JSONArray();
                for (int i = 0; i < days.size(); i++) {
                    Day d = days.get(i);
                    JSONObject item = new JSONObject();
                    item.put("date", d.date);
                    item.put("sky", d.sky.name());
                    item.put("high", d.high);
                    item.put("low", d.low);
                    series.put(item);
                }
                JSONObject root = new JSONObject();
                root.put("city", city);
                root.put("temp", temp);
                root.put("sky", sky.name());
                root.put("high", high);
                root.put("low", low);
                root.put("humid", humidity);
                root.put("feels", feels);
                root.put("days", series);
                root.put("desc", description);
                root.put("pub", publishingOffice);
                root.put("rdt", reportDatetime);
                root.put("ov", overview);
                root.put("ovh", overviewHeadline);
                root.put("ova", overviewArea);
                return root.toString();
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        }

        public static Report decode(String input) throws JSONException {
            JSONObject root = new JSONObject(input);
            List<JSONObject> arr = objects(root.getJSONArray("days"));
            int limit = Math.min(5, arr.size());
            List<Day> list = new ArrayList<Day>(limit);
            for (int i = 0; i < limit; i++) {
                JSONObject obj = arr.get(i);
                list.add(new Day(
                    obj.getString("date"),
                    Sky.valueOf(obj.getString("sky")),
                    number(obj, "high"),
                    number(obj, "low")
                ));
            }
            return new Report(
                root.getString("city"),
                number(root, "temp"),
                Sky.valueOf(root.getString("sky")),
                number(root, "high"),
                number(root, "low"),
                number(root, "humid"),
                number(root, "feels"),
                list,
                root.getString("desc"),
                root.optString("pub", ""),
                root.optString("rdt", ""),
                root.optString("ov", ""),
                root.optString("ovh", ""),
                root.optString("ova", "")
            );
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Report)) return false;
            Report r = (Report) o;
            return city.equals(r.city)
                && eq(temp, r.temp)
                && sky == r.sky
                && eq(high, r.high)
                && eq(low, r.low)
                && eq(humidity, r.humidity)
                && eq(feels, r.feels)
                && days.equals(r.days)
                && description.equals(r.description)
                && publishingOffice.equals(r.publishingOffice)
                && reportDatetime.equals(r.reportDatetime)
                && overview.equals(r.overview)
                && overviewHeadline.equals(r.overviewHeadline)
                && overviewArea.equals(r.overviewArea);
        }

        @Override
        public int hashCode() {
            int r = city.hashCode();
            r = 31 * r + (temp != null ? temp.hashCode() : 0);
            r = 31 * r + sky.hashCode();
            r = 31 * r + (high != null ? high.hashCode() : 0);
            r = 31 * r + (low != null ? low.hashCode() : 0);
            r = 31 * r + (humidity != null ? humidity.hashCode() : 0);
            r = 31 * r + (feels != null ? feels.hashCode() : 0);
            r = 31 * r + days.hashCode();
            r = 31 * r + description.hashCode();
            r = 31 * r + publishingOffice.hashCode();
            r = 31 * r + reportDatetime.hashCode();
            r = 31 * r + overview.hashCode();
            r = 31 * r + overviewHeadline.hashCode();
            r = 31 * r + overviewArea.hashCode();
            return r;
        }
    }

    private static boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    public static String highs(Integer high, Integer low) {
        if (high == null && low == null) return "";
        String hi = high != null ? (high.intValue() + "\u00b0") : "\u2013";
        String lo = low != null ? (low.intValue() + "\u00b0") : "\u2013";
        return hi + " / " + lo;
    }

    public static List<JSONObject> objects(JSONArray array) {
        if (array == null) return Collections.emptyList();
        int len = array.length();
        List<JSONObject> out = new ArrayList<JSONObject>(len);
        for (int i = 0; i < len; i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj != null) out.add(obj);
        }
        return out;
    }

    public static Integer numeric(Object value) {
        if (value == null || value == JSONObject.NULL) return null;
        String s = value.toString().trim();
        if (s.endsWith("%")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("\u00b0C")) s = s.substring(0, s.length() - 2);
        if (s.endsWith("\u00b0")) s = s.substring(0, s.length() - 1);
        if ((s.length() == 0)) return null;
        try {
            double d = Double.parseDouble(s);
            if (Double.isNaN(d) || Double.isInfinite(d) || d < -300.0 || d > 500.0) return null;
            return Integer.valueOf((int) Math.round(d));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Integer number(JSONObject obj, String name) {
        if (obj == null) return null;
        return numeric(obj.opt(name));
    }

    public static Integer at(JSONObject obj, String name, int index) {
        if (obj == null) return null;
        JSONArray arr = obj.optJSONArray(name);
        if (arr == null) return null;
        return numeric(arr.opt(index));
    }

    public static SimpleDateFormat dateFormat(String pattern, TimeZone zone) {
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.US);
        fmt.setTimeZone(zone);
        fmt.setLenient(false);
        return fmt;
    }

    // Display-only humanisation for JMA machine timestamps; the parsed Report keeps
    // reportDatetime/date verbatim for provenance, backups, and unit tests.
    private static final Pattern JMA_ISO_JST = Pattern.compile(
        "(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):\\d{2}\\+09:00");
    private static final Pattern ISO_DATE_ONLY = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");

    public static String humanizeJmaDate(String raw) {
        if (raw == null) return "";
        String out = JMA_ISO_JST.matcher(raw).replaceAll("$1/$2/$3 $4:$5");
        if (out.equals(raw)) {
            out = ISO_DATE_ONLY.matcher(raw).replaceAll("$1/$2/$3");
        }
        return out;
    }
}
