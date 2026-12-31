package zes.grh.widget.weather

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

internal enum class Source(val code: Int) {
    OPEN(0), JMA(1), QWEATHER(3), OPEN_WEATHER(4), SENIVERSE(5), CUSTOM(6);

    companion object {
        /**
         * Resolve a stored provider id. Old builds wrote 0 OPEN, 1 JMA, 2 MET (now
         * removed), 3 QWEATHER, 4 OPEN_WEATHER, 5 SENIVERSE, 6 CUSTOM. The removed MET
         * id (2) and any unknown value transparently fall back to Open-Meteo.
         */
        fun fromStored(raw: Int): Source = when (raw) {
            1 -> JMA
            3 -> QWEATHER
            4 -> OPEN_WEATHER
            5 -> SENIVERSE
            6 -> CUSTOM
            else -> OPEN
        }
    }
}
internal enum class Sky {
    SUN, MOON, PARTLY, PARTLY_NIGHT, CLOUD, DRIZZLE, RAIN, STORM, SNOW_LIGHT, SNOW, SLEET, MIST, WIND, UNKNOWN;

    companion object {
        fun wmo(code: Int, day: Boolean = true) = when (code) {
            0 -> if (day) SUN else MOON
            1, 2 -> if (day) PARTLY else PARTLY_NIGHT
            3 -> CLOUD
            45, 48 -> MIST
            51, 53, 55, 61, 80 -> DRIZZLE
            56, 57, 66, 67 -> SLEET
            63, 65, 81, 82 -> RAIN
            71, 77, 85 -> SNOW_LIGHT
            73, 75, 86 -> SNOW
            95, 96, 99 -> STORM
            else -> UNKNOWN
        }

        fun jma(code: Int) = when (code) {
            100, 130 -> SUN
            101, 110, 111, 131, 132, 201, 210, 211, 223 -> PARTLY
            200, 209, 250 -> CLOUD
            104, 105, 115, 116, 117, 204, 205, 215, 216, 217, in 400..499 -> SNOW
            106, 107, 118, 119, 206, 207, 218, 219, 303, 304, 309, 314, 315, 316, 317, 322, 329 -> SLEET
            308, 350 -> STORM
            102, 103, 202, 203 -> DRIZZLE
            in 100..399 -> RAIN
            else -> UNKNOWN
        }

        fun symbol(name: String): Sky {
            val s = name.lowercase(Locale.ROOT)
            val night = s.endsWith("_night") || s.endsWith("_polartwilight")
            return when {
                "thunder" in s -> STORM
                "sleet" in s -> SLEET
                "lightsnow" in s -> SNOW_LIGHT
                "snow" in s -> SNOW
                "lightrain" in s || "drizzle" in s -> DRIZZLE
                "rain" in s -> RAIN
                "mist" in s || "fog" in s || "haze" in s -> MIST
                "wind" in s -> WIND
                "partly" in s || "fair" in s -> if (night) PARTLY_NIGHT else PARTLY
                "cloud" in s || "overcast" in s -> CLOUD
                "clear" in s || "sun" in s -> if (night) MOON else SUN
                else -> UNKNOWN
            }
        }

        fun owm(id: Int, night: Boolean) = when (id) {
            in 200..299 -> STORM
            in 300..399, 500, 520 -> DRIZZLE
            511, in 611..616 -> SLEET
            in 500..599 -> RAIN
            600, 620 -> SNOW_LIGHT
            in 600..699 -> SNOW
            771, 781 -> WIND
            in 700..799 -> MIST
            800 -> if (night) MOON else SUN
            801, 802 -> if (night) PARTLY_NIGHT else PARTLY
            803, 804 -> CLOUD
            else -> UNKNOWN
        }

        fun qweather(id: Int) = when (id) {
            100 -> SUN
            150 -> MOON
            101, 102, 103 -> PARTLY
            151, 152, 153 -> PARTLY_NIGHT
            104, 154 -> CLOUD
            in 200..299 -> WIND
            302, 303, 304 -> STORM
            300, 305, 309, 350 -> DRIZZLE
            313, in 404..406, 456 -> SLEET
            in 300..399 -> RAIN
            400 -> SNOW_LIGHT
            in 400..499 -> SNOW
            in 500..599 -> MIST
            else -> UNKNOWN
        }

        fun seniverse(id: Int) = when (id) {
            0, 2 -> SUN
            1, 3 -> MOON
            4, 5, 7 -> PARTLY
            6, 8 -> PARTLY_NIGHT
            9 -> CLOUD
            10, 13 -> DRIZZLE
            11, 12 -> STORM
            in 14..18 -> RAIN
            19 -> SLEET
            20, 21 -> SNOW_LIGHT
            in 22..25 -> SNOW
            in 26..31 -> MIST
            in 32..36 -> WIND
            else -> UNKNOWN
        }
    }
}

internal data class Place(
    val name: String,
    val lat: Double,
    val lon: Double,
    val zone: String,
    val label: String = name,
    /** ISO 3166-1 alpha-2 country reported by the geocoder, or blank when unknown. */
    val country: String = ""
)

internal data class Query(
    val source: Source,
    val place: Place,
    val jmaCode: String,
    val language: String,
    val key: String,
    val host: String,
    val url: String,
    val headers: String,
    val paths: List<String>
)

/**
 * One forecast day. [precipProbability] is a 0–100 percentage and [windSpeed] is a whole
 * km/h value; both stay null when the provider did not explicitly supply them.
 */
internal data class Day(
    val date: String, val sky: Sky, val high: Int?, val low: Int?,
    val precipProbability: Int? = null, val windSpeed: Int? = null,
    /** Official JMA `weathers` wording for this day, verbatim; null for other providers. */
    val weatherText: String? = null,
    /** Official JMA `winds` wording for this day, verbatim; null for other providers. */
    val windText: String? = null
) {
    val range = highs(high, low)
}

internal fun highs(high: Int?, low: Int?) = if (high == null && low == null) "" else
    (high?.let { "$it°" } ?: "–") + " / " + (low?.let { "$it°" } ?: "–")

/** Wind speeds are normalised to whole km/h for every provider; null means unavailable. */
internal const val WIND_SPEED_UNIT = "km/h"

/** A 0–100 precipitation percentage; anything else is treated as unavailable. */
internal fun probability(value: Any?): Int? = value.numeric()?.takeIf { it in 0..100 }

/** Parse a km/h wind value (plain number or a string such as "18 km/h"); null if invalid. */
internal fun windKmh(value: Any?): Int? {
    val text = value?.toString()?.trim()?.lowercase(Locale.ROOT)
        ?.removeSuffix("km/h")?.removeSuffix("kmh")?.trim()
    return text?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..400.0 }?.roundToInt()
}

/** Convert a provider wind speed supplied in m/s to whole km/h. */
internal fun mpsToKmh(value: Any?): Int? = value?.toString()?.toDoubleOrNull()
    ?.takeIf { it.isFinite() && it in 0.0..120.0 }?.let { (it * 3.6).roundToInt() }

/** Convert a 0–1 probability fraction (OpenWeather `pop`) to a 0–100 percentage. */
internal fun fractionToProbability(value: Any?): Int? = value?.toString()?.toDoubleOrNull()
    ?.takeIf { it.isFinite() && it in 0.0..1.0 }?.let { (it * 100.0).roundToInt().coerceIn(0, 100) }

internal data class Report(
    val city: String, val temp: Int?, val sky: Sky,
    val high: Int? = null, val low: Int? = null, val humidity: Int? = null, val feels: Int? = null,
    val days: List<Day> = emptyList(), val description: String = "",
    // Optional enhancements: 0–100 precipitation probability and km/h wind speed for the
    // current period. Providers without these values keep them null (never defaulted to 0).
    val precipProbability: Int? = null, val windSpeed: Int? = null,
    /** Verbatim JMA bulletin for the official relay; null for every non-JMA provider. */
    val jma: JmaBulletin? = null
) {
    fun encode(): String {
        val series = JSONArray()
        for (d in days) series.put(JSONObject().put("date", d.date).put("sky", d.sky.name)
            .put("high", d.high).put("low", d.low)
            .put("precip", d.precipProbability).put("wind", d.windSpeed)
            .apply {
                d.weatherText?.let { put("weatherText", it) }
                d.windText?.let { put("windText", it) }
            })
        val root = JSONObject().put("city", city).put("temp", temp).put("sky", sky.name)
            .put("high", high).put("low", low).put("humid", humidity).put("feels", feels)
            .put("precip", precipProbability).put("wind", windSpeed)
            .put("days", series).put("desc", description)
        jma?.let { root.put("jma", it.encode()) }
        return root.toString()
    }

    companion object {
        fun decode(input: String): Report {
            val root = JSONObject(input)
            val days = root.getJSONArray("days").objects().map {
                Day(it.getString("date"), Sky.valueOf(it.getString("sky")), it.number("high"), it.number("low"),
                    probability(it.opt("precip")), windKmh(it.opt("wind")),
                    it.optString("weatherText").takeIf { text -> text.isNotEmpty() },
                    it.optString("windText").takeIf { text -> text.isNotEmpty() })
            }.take(5).toList()
            return Report(root.getString("city"), root.number("temp"), Sky.valueOf(root.getString("sky")),
                root.number("high"), root.number("low"), root.number("humid"), root.number("feels"),
                days, root.getString("desc"),
                probability(root.opt("precip")), windKmh(root.opt("wind")),
                root.optJSONObject("jma")?.let { JmaBulletin.decode(it) })
        }
    }
}

internal fun JSONArray.objects() = (0 until length()).asSequence().mapNotNull { optJSONObject(it) }
internal fun Any?.numeric(): Int? = this?.toString()?.trim()?.removeSuffix("%")?.removeSuffix("°C")
    ?.removeSuffix("°")?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -300.0..500.0 }?.roundToInt()
internal fun JSONObject.number(name: String) = opt(name).numeric()
internal fun JSONObject.at(name: String, i: Int) = optJSONArray(name)?.opt(i).numeric()
internal fun dateFormat(pattern: String, zone: TimeZone) = SimpleDateFormat(pattern, Locale.US).apply {
    timeZone = zone
    isLenient = false
}
