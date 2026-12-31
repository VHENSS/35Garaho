package zes.grh.widget.weather;

import java.util.List;
import java.util.Locale;

/**
 * Hard gate for Japan forecast data (気象業務法 / Meteorological Service Act).
 *
 * <p>Forecast information about Japan may only come from the Japan Meteorological
 * Agency (JMA). A location is considered Japanese when any of these independent
 * signals is true:</p>
 * <ul>
 *   <li>the user selected a JMA forecast area code (official area selector);</li>
 *   <li>the place carries an explicit JP country code (reverse geocoder / geocoder);</li>
 *   <li>the place label or name is a JMA office/prefecture name or says Japan/日本; or</li>
 *   <li>the coordinates fall inside Japan's approximate bounding box and are within
 *       {@link #COORD_PROXIMITY_KM} km of a JMA forecast-office anchor.</li>
 * </ul>
 *
 * <p>When a location is Japanese, every source other than {@link
 * WeatherModels.Source#JMA} is blocked. The gate lives in the network client and
 * is checked again before saving, so there is no silent fallback, blending,
 * relabelling or cached foreign forecast for a Japanese location.</p>
 *
 * <p>This class is deliberately free of Android framework imports; the JVM policy
 * tests exercise it directly.</p>
 */
public final class JmaCompliance {

    /** Official attribution required whenever JMA data is displayed. */
    public static final String OFFICIAL_ATTRIBUTION =
        "出典：気象庁ホームページ (https://www.jma.go.jp/)";

    /** Approximate land/territory bounding box (Okinawa to Hokkaido, Ogasawara included). */
    private static final double LAT_MIN = 24.0;
    private static final double LAT_MAX = 46.0;
    private static final double LON_MIN = 122.0;
    private static final double LON_MAX = 154.0;

    /**
     * Coordinates must also be close to a JMA office anchor. This deliberately be
     * conservative for legacy places without a country code: points far from the
     * Japanese islands (Seoul, Taipei, Shanghai, ...) are not treated as Japan.
     */
    private static final double COORD_PROXIMITY_KM = 80.0;

    /**
     * Remote Japanese islands without their own forecast-office anchor in JmaAreas.
     * Kept so the coordinate fallback also recognises places such as Hachijojima or
     * Chichijima (Ogasawara) when an older saved place has no country code.
     */
    private static final double[][] REMOTE_ISLANDS = new double[][]{
        {33.1094, 139.7856}, // Hachijojima
        {32.4578, 139.7644}, // Aogashima
        {27.0949, 142.1919}, // Chichijima, Ogasawara
        {26.6498, 142.1574}, // Hahajima, Ogasawara
        {24.2897, 153.9824}, // Minamitorishima
        {24.4686, 123.0044}, // Yonaguni
        {24.3448, 123.8052}, // Iriomote
        {26.3407, 126.7953}, // Kumejima
        {27.3723, 128.5750}, // Okinoerabu
        {30.3767, 130.9642}, // Tanegashima
        {30.3584, 130.5468}, // Yakushima
        {45.3022, 141.0415}, // Rebun
        {45.1823, 141.2288}  // Rishiri
    };

    /** Result of evaluating one weather source/location pair. */
    public static final class Verdict {
        public final boolean japan;
        public final boolean allowed;
        public final boolean blocked;
        /** The only forecast source permitted for this location. */
        public final WeatherModels.Source requiredSource;
        /** "area", "country", "name", "coords" or "" for a non-Japanese location. */
        public final String basis;

        Verdict(boolean japan, boolean blocked, WeatherModels.Source requiredSource, String basis) {
            this.japan = japan;
            this.blocked = blocked;
            this.allowed = !blocked;
            this.requiredSource = requiredSource;
            this.basis = basis != null ? basis : "";
        }
    }

    private JmaCompliance() {}

    private static boolean isFinite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().length() == 0;
    }

    /** A real JMA forecast office code selected through the area selector. */
    public static boolean isJapanArea(String jmaCode) {
        if (isBlank(jmaCode)) return false;
        return JmaAreas.area(jmaCode.trim()) != null;
    }

    /** "JP", "JPN", "Japan", "日本" (the values geocoders/country pickers can return). */
    public static boolean isJapanCountry(String country) {
        if (isBlank(country)) return false;
        String c = country.trim().toLowerCase(Locale.US);
        return "jp".equals(c) || "jpn".equals(c) || "japan".equals(c) || "日本".equals(c);
    }

    /** True only for a real country code that is not Japan. */
    public static boolean isForeignCountry(String country) {
        return !isBlank(country) && !isJapanCountry(country);
    }

    private static boolean insideJapanBox(double lat, double lon) {
        return isFinite(lat) && isFinite(lon)
            && lat >= LAT_MIN && lat <= LAT_MAX && lon >= LON_MIN && lon <= LON_MAX;
    }

    private static double distanceKm(double lat, double lon, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat);
        double dLon = Math.toRadians(lon2 - lon);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
            + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(lat2))
            * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        if (a < 0.0) a = 0.0;
        if (a > 1.0) a = 1.0;
        return 2.0 * 6371.0 * Math.asin(Math.sqrt(a));
    }

    private static double nearestJapanAnchorKm(double lat, double lon) {
        double best = JmaAreas.nearestDistanceKm(lat, lon);
        for (int i = 0; i < REMOTE_ISLANDS.length; i++) {
            double km = distanceKm(lat, lon, REMOTE_ISLANDS[i][0], REMOTE_ISLANDS[i][1]);
            if (km < best) best = km;
        }
        return best;
    }

    private static boolean mentionsJapan(String text) {
        if (isBlank(text)) return false;
        String s = text.toLowerCase(Locale.US);
        if (s.indexOf("japan") >= 0 || s.indexOf("日本") >= 0) return true;
        List<JmaAreas.Area> offices = JmaAreas.offices();
        for (int i = 0; i < offices.size(); i++) {
            JmaAreas.Area area = offices.get(i);
            if (!isBlank(area.name) && text.indexOf(area.name) >= 0) return true;
            if (!isBlank(area.enName) && s.indexOf(area.enName.toLowerCase(Locale.US)) >= 0) return true;
        }
        return false;
    }

    /**
     * Why this location is Japan, or "" when it is not. An explicit foreign country
     * code always wins (so a nearby Korean/Taiwanese city never becomes Japanese just
     * because it is close to an island office).
     */
    public static String japanBasis(WeatherModels.Place place, String jmaCode) {
        if (isJapanArea(jmaCode)) return "area";
        if (place == null) return "";
        if (isJapanCountry(place.country)) return "country";
        if (isForeignCountry(place.country)) return "";
        if (mentionsJapan(place.name) || mentionsJapan(place.label)) return "name";
        if (!insideJapanBox(place.lat, place.lon)) return "";
        if (nearestJapanAnchorKm(place.lat, place.lon) <= COORD_PROXIMITY_KM) return "coords";
        return "";
    }

    public static boolean isJapan(WeatherModels.Place place, String jmaCode) {
        return japanBasis(place, jmaCode).length() > 0;
    }

    public static boolean isJapan(WeatherModels.Query query) {
        return query != null && isJapan(query.place, query.jmaCode);
    }

    /** True when this query must be refused because Japan is paired with a non-JMA source. */
    public static boolean requiresJma(WeatherModels.Query query) {
        return query != null && requiresJma(query.source, query.place, query.jmaCode);
    }

    public static boolean requiresJma(WeatherModels.Source source, WeatherModels.Place place,
                                      String jmaCode) {
        WeatherModels.Source s = source != null ? source : WeatherModels.Source.OPEN;
        return s != WeatherModels.Source.JMA && isJapan(place, jmaCode);
    }

    public static Verdict evaluate(WeatherModels.Query query) {
        if (query == null) {
            return new Verdict(false, false, WeatherModels.Source.JMA, "");
        }
        return evaluate(query.source, query.place, query.jmaCode);
    }

    public static Verdict evaluate(WeatherModels.Source source, WeatherModels.Place place,
                                   String jmaCode) {
        WeatherModels.Source s = source != null ? source : WeatherModels.Source.OPEN;
        String basis = japanBasis(place, jmaCode);
        boolean japan = basis.length() > 0;
        boolean blocked = japan && s != WeatherModels.Source.JMA;
        WeatherModels.Source required = japan ? WeatherModels.Source.JMA : s;
        return new Verdict(japan, blocked, required, basis);
    }

    /**
     * The closest JMA forecast office for the place, or null when it cannot be
     * resolved. Used for the one-step "Switch to JMA" action.
     */
    public static JmaAreas.Area nearestArea(WeatherModels.Place place) {
        if (place == null) return null;
        if (isFinite(place.lat) && isFinite(place.lon)
            && place.lat >= -90.0 && place.lat <= 90.0
            && place.lon >= -180.0 && place.lon <= 180.0) {
            JmaAreas.Area area = JmaAreas.nearest(place.lat, place.lon);
            if (area != null) return area;
        }
        return null;
    }
}
