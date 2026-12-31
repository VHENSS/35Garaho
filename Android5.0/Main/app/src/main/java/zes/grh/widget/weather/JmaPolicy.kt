package zes.grh.widget.weather

import java.io.IOException

/**
 * Japan Meteorological Service Act compliance policy.
 *
 * A location is in Japan when any of these official/observable signals says so:
 *  - the user selected a JMA forecast office (`jmaCode` present);
 *  - the device geocoder / Open-Meteo city search reported country code `JP`;
 *  - the coordinates fall inside the approximate Japanese archipelago fence below.
 *
 * Japan locations may only use the official Japan Meteorological Agency forecast.
 * No non-JMA provider may receive a Japan forecast query, and a failed JMA request is
 * never retried against another provider.
 */
internal object JmaPolicy {
    enum class Route {
        /** The selected provider is permitted for this location. */
        ALLOWED,
        /** A Japan location is configured with a non-JMA provider: block the query. */
        NON_JMA_IN_JAPAN,
        /** JMA was selected for a known non-Japan location: JMA covers Japan only. */
        JMA_JAPAN_ONLY,
        /** JMA was selected for Japan without a forecast office code. */
        JMA_AREA_REQUIRED
    }

    /**
     * Coarse land boxes covering Hokkaido, Honshu, Shikoku, Kyushu, the Nansei islands,
     * the Izu/Ogasawara chain and the remote southern islands. This is deliberately a
     * conservative support-area fence, not an official boundary: nearby foreign cities
     * (Seoul, Busan, Jeju, Taipei, Shanghai, Vladivostok, Sakhalin) stay outside it.
     * Exact area selection always uses the official JMA area master in [JmaAreas].
     */
    private val japanBoxes: List<DoubleArray> = listOf(
        doubleArrayOf(41.35, 45.60, 139.30, 145.90), // Hokkaido
        doubleArrayOf(36.90, 41.60, 139.45, 142.15), // Tohoku
        doubleArrayOf(34.55, 38.10, 136.40, 140.95), // Kanto / Chubu
        doubleArrayOf(33.35, 36.05, 130.80, 136.55), // Kansai / Chugoku / Kii
        doubleArrayOf(32.65, 34.55, 131.95, 134.85), // Shikoku
        doubleArrayOf(30.90, 34.05, 128.55, 132.15), // Kyushu
        doubleArrayOf(34.05, 34.75, 129.10, 129.55), // Tsushima
        doubleArrayOf(32.55, 33.30, 128.55, 129.05), // Goto
        doubleArrayOf(29.90, 30.90, 129.50, 131.20), // Tanegashima / Yakushima
        doubleArrayOf(25.85, 27.10, 126.55, 128.45), // Okinawa main island
        doubleArrayOf(27.00, 29.65, 128.30, 130.20), // Amami / Tokara
        doubleArrayOf(24.60, 25.05, 124.60, 125.55), // Miyako
        doubleArrayOf(24.00, 24.70, 122.85, 124.45), // Yaeyama / Yonaguni
        doubleArrayOf(25.55, 26.10, 131.00, 131.60), // Daito
        doubleArrayOf(29.70, 34.80, 139.30, 140.40), // Izu islands
        doubleArrayOf(26.40, 27.30, 141.90, 142.50), // Ogasawara
        doubleArrayOf(24.00, 24.60, 153.70, 154.20), // Minamitorishima
        doubleArrayOf(20.20, 20.70, 135.80, 136.40)  // Okinotorishima
    )

    /** True when country/coordinate evidence places a point in Japan. */
    fun isJapanPlace(place: Place): Boolean {
        if (place.country.equals("JP", ignoreCase = true)) return true
        val lat = place.lat
        val lon = place.lon
        if (!lat.isFinite() || !lon.isFinite()) return false
        return japanBoxes.any { lon >= it[2] && lon <= it[3] && lat >= it[0] && lat <= it[1] }
    }

    /**
     * A stored JMA office code itself is a Japan selection. For non-JMA providers the
     * contract test may still carry an old office code; that query must be blocked too.
     */
    fun isJapan(place: Place, jmaCode: String = ""): Boolean =
        jmaCode.isNotBlank() || isJapanPlace(place)

    fun route(query: Query): Route {
        val japan = isJapan(query.place, query.jmaCode)
        return if (query.source == Source.JMA) {
            when {
                query.jmaCode.isNotBlank() -> Route.ALLOWED
                japan -> Route.JMA_AREA_REQUIRED
                else -> Route.JMA_JAPAN_ONLY
            }
        } else if (japan) Route.NON_JMA_IN_JAPAN else Route.ALLOWED
    }

    /** Nearest official JMA forecast office for a Japanese point, or null outside Japan. */
    fun areaFor(place: Place): JmaAreas.Area? =
        if (isJapanPlace(place)) JmaAreas.resolve(place.lat, place.lon, null) else null
}

/** Thrown before any transport call when a query violates the Japan-only JMA rule. */
internal class JmaComplianceException(val route: JmaPolicy.Route) : IOException("JMA compliance: $route")

/**
 * Official JMA relay endpoints. Forecast and overview URLs are built only from these
 * HTTPS `www.jma.go.jp/bosai` roots; [isOfficial] rejects other hosts, plain HTTP, user
 * info, path traversal, queries and fragments.
 */
internal object JmaEndpoints {
    const val ROOT = "https://www.jma.go.jp/bosai"
    const val SITE = "https://www.jma.go.jp/"
    const val AREA_TABLE = "$ROOT/common/const/area.json"
    const val LATEST_TIME = "$ROOT/amedas/data/latest_time.txt"

    private const val FORECAST_PREFIX = "$ROOT/forecast/data/forecast/"
    private const val OVERVIEW_PREFIX = "$ROOT/forecast/data/overview_forecast/"
    private const val AMEDAS_PREFIX = "$ROOT/amedas/data/point/"

    private val codePattern = Regex("[0-9]{6}")
    private val stationPattern = Regex("[0-9]{5}")
    private val datePattern = Regex("[0-9]{8}")
    private val hourPattern = Regex("[0-9]{2}")

    fun forecast(officeCode: String): String {
        require(codePattern.matches(officeCode)) { "JMA forecast office code must be six digits" }
        return FORECAST_PREFIX + officeCode + ".json"
    }

    fun overview(officeCode: String): String {
        require(codePattern.matches(officeCode)) { "JMA forecast office code must be six digits" }
        return OVERVIEW_PREFIX + officeCode + ".json"
    }

    fun amedasPoint(stationCode: String, date: String, hour: String): String {
        require(stationPattern.matches(stationCode)) { "JMA station code must be five digits" }
        require(datePattern.matches(date)) { "JMA observation date must be yyyyMMdd" }
        require(hourPattern.matches(hour)) { "JMA observation hour must be two digits" }
        return "$AMEDAS_PREFIX$stationCode/${date}_$hour.json"
    }

    /** True only for the official, exact endpoints used by the JMA relay. */
    fun isOfficial(url: String): Boolean {
        val value = url.trim()
        if (!value.startsWith(ROOT + "/")) return false
        if (value.any { it == '?' || it == '#' || it == '\\' || it == '@' || it.isWhitespace() }) return false
        if (".." in value) return false
        val path = value.removePrefix(ROOT + "/")
        return when {
            path == "common/const/area.json" -> true
            path == "amedas/data/latest_time.txt" -> true
            path.startsWith(FORECAST_PREFIX.removePrefix(ROOT + "/")) &&
                Regex("forecast/data/forecast/[0-9]{6}\\.json").matches(path) -> true
            path.startsWith(OVERVIEW_PREFIX.removePrefix(ROOT + "/")) &&
                Regex("forecast/data/overview_forecast/[0-9]{6}\\.json").matches(path) -> true
            path.startsWith(AMEDAS_PREFIX.removePrefix(ROOT + "/")) &&
                Regex("amedas/data/point/[0-9]{5}/[0-9]{8}_[0-9]{2}\\.json").matches(path) -> true
            else -> false
        }
    }
}

/**
 * The mandatory, unmistakable attribution text. The Japanese credit is kept verbatim in
 * every language (the surrounding labels are localized in `garaho_weather_jma.xml`).
 */
internal object JmaAttribution {
    const val CREDIT = "出典：気象庁ホームページ (https://www.jma.go.jp/)"
    const val SITE = JmaEndpoints.SITE
    const val VERBATIM_EN = "JMA forecasts are relayed verbatim, without modification."
}
