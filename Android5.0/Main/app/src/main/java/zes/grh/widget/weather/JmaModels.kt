package zes.grh.widget.weather

import org.json.JSONArray
import org.json.JSONObject

/**
 * Raw official AMeDAS observation used for "current conditions" on the JMA source.
 *
 * Every value is kept as the exact official JSON scalar string (no rounding, no unit
 * conversion). Empty string means the official feed did not publish a usable value
 * (missing or non-zero quality flag) — the UI renders `—`, never 0.
 */
internal data class JmaObservation(
    val stationCode: String = "",
    val stationName: String = "",
    val observedAt: String = "",
    val temperature: String = "",
    val humidity: String = "",
    val wind: String = "",
    val maxTemperature: String = "",
    val minTemperature: String = ""
) {
    fun encode(): JSONObject = JSONObject()
        .put("stationCode", stationCode)
        .put("stationName", stationName)
        .put("observedAt", observedAt)
        .put("temperature", temperature)
        .put("humidity", humidity)
        .put("wind", wind)
        .put("maxTemperature", maxTemperature)
        .put("minTemperature", minTemperature)

    companion object {
        fun decode(root: JSONObject): JmaObservation = JmaObservation(
            stationCode = root.optString("stationCode"),
            stationName = root.optString("stationName"),
            observedAt = root.optString("observedAt"),
            temperature = root.optString("temperature"),
            humidity = root.optString("humidity"),
            wind = root.optString("wind"),
            maxTemperature = root.optString("maxTemperature"),
            minTemperature = root.optString("minTemperature")
        )
    }
}

/**
 * The official JMA bulletin exactly as relayed. Lists are the official arrays in official
 * order; values are raw strings (including blank strings where the source says nothing).
 *
 * [publishingOffice] / [reportDatetime] belong to the forecast block; the overview
 * (`overview_forecast`) carries its own copies in `overviewPublishingOffice` /
 * `overviewReportDatetime` and its unmodified `overviewText` / `overviewHeadlineText`.
 */
internal data class JmaBulletin(
    val publishingOffice: String = "",
    val reportDatetime: String = "",
    val areaName: String = "",
    val areaCode: String = "",
    val weatherTimeDefines: List<String> = emptyList(),
    val weatherCodes: List<String> = emptyList(),
    val weathers: List<String> = emptyList(),
    val winds: List<String> = emptyList(),
    val waves: List<String> = emptyList(),
    val popTimeDefines: List<String> = emptyList(),
    val pops: List<String> = emptyList(),
    val temperatureTimeDefines: List<String> = emptyList(),
    val temperatures: List<String> = emptyList(),
    val outlookTimeDefines: List<String> = emptyList(),
    val outlookWeatherCodes: List<String> = emptyList(),
    val outlookPops: List<String> = emptyList(),
    val outlookReliabilities: List<String> = emptyList(),
    val outlookTempsMin: List<String> = emptyList(),
    val outlookTempsMax: List<String> = emptyList(),
    val overviewPublishingOffice: String = "",
    val overviewReportDatetime: String = "",
    val overviewTargetArea: String = "",
    val overviewHeadlineText: String = "",
    val overviewText: String = "",
    val observation: JmaObservation? = null
) {
    fun encode(): JSONObject = JSONObject()
        .put("publishingOffice", publishingOffice)
        .put("reportDatetime", reportDatetime)
        .put("areaName", areaName)
        .put("areaCode", areaCode)
        .put("weatherTimeDefines", strings(weatherTimeDefines))
        .put("weatherCodes", strings(weatherCodes))
        .put("weathers", strings(weathers))
        .put("winds", strings(winds))
        .put("waves", strings(waves))
        .put("popTimeDefines", strings(popTimeDefines))
        .put("pops", strings(pops))
        .put("temperatureTimeDefines", strings(temperatureTimeDefines))
        .put("temperatures", strings(temperatures))
        .put("outlookTimeDefines", strings(outlookTimeDefines))
        .put("outlookWeatherCodes", strings(outlookWeatherCodes))
        .put("outlookPops", strings(outlookPops))
        .put("outlookReliabilities", strings(outlookReliabilities))
        .put("outlookTempsMin", strings(outlookTempsMin))
        .put("outlookTempsMax", strings(outlookTempsMax))
        .put("overviewPublishingOffice", overviewPublishingOffice)
        .put("overviewReportDatetime", overviewReportDatetime)
        .put("overviewTargetArea", overviewTargetArea)
        .put("overviewHeadlineText", overviewHeadlineText)
        .put("overviewText", overviewText)
        .apply { observation?.let { put("observation", it.encode()) } }

    companion object {
        private fun strings(values: List<String>): JSONArray = JSONArray().apply { values.forEach { put(it) } }

        private fun reading(root: JSONObject, name: String): List<String> {
            val array = root.optJSONArray(name) ?: return emptyList()
            return (0 until array.length()).map { i ->
                val value = array.opt(i)
                if (value == null || value == JSONObject.NULL) "" else value.toString()
            }
        }

        fun decode(root: JSONObject): JmaBulletin = JmaBulletin(
            publishingOffice = root.optString("publishingOffice"),
            reportDatetime = root.optString("reportDatetime"),
            areaName = root.optString("areaName"),
            areaCode = root.optString("areaCode"),
            weatherTimeDefines = reading(root, "weatherTimeDefines"),
            weatherCodes = reading(root, "weatherCodes"),
            weathers = reading(root, "weathers"),
            winds = reading(root, "winds"),
            waves = reading(root, "waves"),
            popTimeDefines = reading(root, "popTimeDefines"),
            pops = reading(root, "pops"),
            temperatureTimeDefines = reading(root, "temperatureTimeDefines"),
            temperatures = reading(root, "temperatures"),
            outlookTimeDefines = reading(root, "outlookTimeDefines"),
            outlookWeatherCodes = reading(root, "outlookWeatherCodes"),
            outlookPops = reading(root, "outlookPops"),
            outlookReliabilities = reading(root, "outlookReliabilities"),
            outlookTempsMin = reading(root, "outlookTempsMin"),
            outlookTempsMax = reading(root, "outlookTempsMax"),
            overviewPublishingOffice = root.optString("overviewPublishingOffice"),
            overviewReportDatetime = root.optString("overviewReportDatetime"),
            overviewTargetArea = root.optString("overviewTargetArea"),
            overviewHeadlineText = root.optString("overviewHeadlineText"),
            overviewText = root.optString("overviewText"),
            observation = root.optJSONObject("observation")?.let { JmaObservation.decode(it) }
        )
    }
}

/**
 * Pure formatting helpers for the official JMA bulletin. They only slice timestamps for
 * display labels and add units; every official weather/wind/pop string is passed through
 * unchanged. Missing official values become `—`, never a made-up number.
 */
internal object JmaBulletinText {
    const val MISSING = "—"

    data class Row(val label: String, val text: String)

    data class ObservationLabels(
        val temperature: String,
        val humidity: String,
        val wind: String,
        val high: String,
        val low: String
    )

    /** "気象庁  ·  2026-12-28T11:00:00+09:00" — both official fields untouched. */
    fun metadata(jma: JmaBulletin): String =
        listOf(jma.publishingOffice, jma.reportDatetime).filter { it.isNotBlank() }.joinToString("  ·  ")

    /** The overview bulletin carries its own office/time/target area; all three are verbatim. */
    fun overviewMetadata(jma: JmaBulletin): String = listOf(
        jma.overviewPublishingOffice, jma.overviewReportDatetime, jma.overviewTargetArea
    ).filter { it.isNotBlank() }.joinToString("  ·  ")

    /** Short display label for an official ISO time ("12-28 11:00"); raw fallback otherwise. */
    fun slot(iso: String): String {
        val value = iso.trim()
        if (value.length >= 16 && value.getOrNull(4) == '-' && value.getOrNull(7) == '-' &&
            value.getOrNull(10) == 'T') {
            return value.substring(5, 10).replace('-', '/') + " " + value.substring(11, 16)
        }
        return value
    }

    /** Official weathers and winds for each short-term time slot, in official order. */
    fun weatherRows(jma: JmaBulletin): List<Row> {
        val count = maxOf(jma.weatherTimeDefines.size, jma.weathers.size, jma.winds.size)
        return (0 until count).map { i ->
            val weather = jma.weathers.getOrNull(i).orEmpty()
            val wind = jma.winds.getOrNull(i).orEmpty()
            Row(
                slot(jma.weatherTimeDefines.getOrNull(i).orEmpty()),
                listOf(weather.ifBlank { MISSING }, wind.ifBlank { MISSING }).joinToString("  ·  ")
            )
        }
    }

    /** Official precipitation-probability values for each published time slot. */
    fun popRows(jma: JmaBulletin): List<Row> {
        val count = maxOf(jma.popTimeDefines.size, jma.pops.size)
        return (0 until count).map { i ->
            val raw = jma.pops.getOrNull(i).orEmpty()
            Row(slot(jma.popTimeDefines.getOrNull(i).orEmpty()), if (raw.isBlank()) MISSING else "$raw%")
        }
    }

    fun hasObservation(observation: JmaObservation?): Boolean =
        observation != null && listOf(
            observation.temperature, observation.humidity, observation.wind,
            observation.maxTemperature, observation.minTemperature
        ).any { it.isNotBlank() }

    /**
     * Separate Observation rows: station + official observation time first, then the raw
     * values (temperature, humidity, wind in m/s, observed daily high / low). Values are
     * not rounded or converted.
     */
    fun observationRows(observation: JmaObservation, labels: ObservationLabels): List<Row> {
        val out = ArrayList<Row>(3)
        val station = listOfNotNull(
            observation.stationName.takeIf { it.isNotBlank() }?.let {
                if (observation.stationCode.isNotBlank()) "$it (${observation.stationCode})" else it
            },
            observation.observedAt.takeIf { it.isNotBlank() }
        ).joinToString("  ·  ")
        if (station.isNotBlank()) out.add(Row("", station))
        val values = listOfNotNull(
            observation.temperature.takeIf { it.isNotBlank() }?.let { "${labels.temperature} $it°C" },
            observation.humidity.takeIf { it.isNotBlank() }?.let { "${labels.humidity} $it%" },
            observation.wind.takeIf { it.isNotBlank() }?.let { "${labels.wind} $it m/s" },
            observation.maxTemperature.takeIf { it.isNotBlank() }?.let { "${labels.high} $it°C" },
            observation.minTemperature.takeIf { it.isNotBlank() }?.let { "${labels.low} $it°C" }
        )
        if (values.isNotEmpty()) out.add(Row("", values.joinToString("  ·  ")))
        return out
    }
}
