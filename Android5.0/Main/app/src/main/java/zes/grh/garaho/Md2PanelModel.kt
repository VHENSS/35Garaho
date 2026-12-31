package zes.grh.garaho

import zes.grh.widget.weather.Day
import zes.grh.widget.weather.Report
import zes.grh.widget.weather.Sky
import zes.grh.widget.weather.highs
import kotlin.math.roundToInt

/**
 * Pure-JVM layout/navigation policies for the restrained MD2 small-screen panels:
 * Control Center, Music Control and Weather Detail. Keeping the arithmetic here makes the
 * 320dp × 569dp KYF42 budget and the D-pad focus graph testable without an Activity.
 */

/**
 * Control Center focus graph: a 2-column tonal toggle grid, two full-width sliders and two
 * full-width system settings rows.
 *
 *  row 0: 0 Wi-Fi        | 1 Bluetooth
 *  row 1: 2 Airplane     | 3 Auto brightness
 *  row 2: 4 Silent       | 5 DND
 *  row 3: 6 Vibrate      | 7 Ring
 *  row 4: 8 Brightness   (full width, Left/Right adjusts)
 *  row 5: 9 Media volume (full width, Left/Right adjusts)
 *  row 6: 10 Sound settings
 *  row 7: 11 Network settings
 */
internal object ControlCenterGridPolicy {
    const val COLUMNS = 1
    const val ITEM_COUNT = 12
    const val GRID_COUNT = 8
    const val BRIGHTNESS = 8
    const val VOLUME = 9
    const val SOUND_SETTINGS = 10
    const val NETWORK_SETTINGS = 11

    /** Toggle tiles in reading order (row-major, 2 columns). */
    val GRID_KEYS = listOf(
        "wifi", "bluetooth",
        "airplane", "auto_brightness",
        "silent", "dnd",
        "vibrate", "ring"
    )
    /** Full-width sliders adjusted with Left/Right. */
    val SLIDER_KEYS = listOf("brightness", "volume")
    /** Full-width rows that open the matching system settings page. */
    val LINK_KEYS = listOf("sound_settings", "network_settings")
    val ITEM_KEYS: List<String> = GRID_KEYS + SLIDER_KEYS + LINK_KEYS

    fun isGrid(index: Int): Boolean = index in 0 until GRID_COUNT
    fun isSlider(index: Int): Boolean = index == BRIGHTNESS || index == VOLUME
    fun isLink(index: Int): Boolean = index == SOUND_SETTINGS || index == NETWORK_SETTINGS
    fun column(index: Int): Int = if (isGrid(index)) index % COLUMNS else 0
    fun row(index: Int): Int = when {
        isGrid(index) -> index / COLUMNS
        isSlider(index) -> GRID_COUNT + (index - BRIGHTNESS)
        isLink(index) -> GRID_COUNT + 2 + (index - SOUND_SETTINGS)
        else -> -1
    }

    /**
     * Vertical focus movement over the pure single-column list: leaving the last toggle row
     * lands on the first full-width slider. Up from the first slider returns to the last toggle
     * row, so a pure Up/Down walk is closed and predictable.
     */
    fun moveVertical(index: Int, delta: Int): Int {
        if (index !in 0 until ITEM_COUNT || delta == 0) return index.coerceIn(0, ITEM_COUNT - 1)
        if (isGrid(index)) {
            val next = index + delta * COLUMNS
            return when {
                next in 0 until GRID_COUNT -> next
                next >= GRID_COUNT -> BRIGHTNESS
                else -> index
            }
        }
        return if (index == BRIGHTNESS && delta < 0) GRID_COUNT - COLUMNS
        else (index + delta).coerceIn(GRID_COUNT, ITEM_COUNT - 1)
    }

    /** Single-column list has no row mate; Left/Right must not jump elsewhere. */
    fun rowMate(index: Int): Int = if (COLUMNS <= 1) index else if (isGrid(index)) index xor 1 else index

    /** 1..9, *, 0, # → 0..11, or -1 for non-grid keys. */
    fun digitIndex(grid3x4Index: Int): Int =
        if (grid3x4Index in 0 until ITEM_COUNT) grid3x4Index else -1

    /** Rounded percent readout for the 0..255 brightness scale and 0..max volume scale. */
    fun percent(value: Int, max: Int): Int =
        if (max <= 0) 0 else ((value.coerceAtLeast(0).toFloat() / max) * 100f).roundToInt().coerceIn(0, 100)

    /** ~8% hardware brightness step, clamped away from a fully black screen. */
    fun nextBrightness(current: Int, delta: Int): Int = (current + delta * 20).coerceIn(10, 255)

    /** One hardware media-volume step per D-pad press. */
    fun nextVolume(current: Int, delta: Int, max: Int): Int = (current + delta).coerceIn(0, max.coerceAtLeast(0))
}

/**
 * Music Control must fit one 480×854 viewport without scrolling.
 *
 * The cover scales with the screen height inside the requested 136–164dp band. The fixed
 * vertical stack below is a conservative worst case (two-line title, two-line key hint).
 */
internal object MusicControlLayoutPolicy {
    const val MIN_COVER_DP = 136
    const val MAX_COVER_DP = 164
    const val COVER_HEIGHT_RATIO = 0.24f
    /** Tallest selectable softkey bar; the zero-scroll budget assumes this worst case. */
    const val SOFTKEY_FALLBACK_DP = 64
    /** KYF42 status bar = 54px / 1.5 = 36dp (dialogs keep the real system status bar). */
    const val STATUS_BAR_DP = 36

    // Worst-case fixed stack in dp, excluding the cover, status bar and softkey bar.
    // Deliberately conservative: two-line 22sp title, two-line key hint, 64dp-tall transport.
    const val HEADER_DP = 44
    const val BODY_PADDING_DP = 10
    const val COVER_GAP_DP = 10
    const val TITLE_TWO_LINE_DP = 64
    const val ARTIST_DP = 20
    const val STATE_DP = 20
    const val PROGRESS_BLOCK_DP = 34
    const val TRANSPORT_BLOCK_DP = 60
    const val VOLUME_BLOCK_DP = 24
    const val HINT_TWO_LINE_DP = 34

    fun coverDp(screenHeightDp: Int): Int =
        (screenHeightDp * COVER_HEIGHT_RATIO).roundToInt().coerceIn(MIN_COVER_DP, MAX_COVER_DP)

    fun contentHeightDp(screenHeightDp: Int): Int {
        return HEADER_DP + BODY_PADDING_DP + coverDp(screenHeightDp) + COVER_GAP_DP +
            TITLE_TWO_LINE_DP + ARTIST_DP + STATE_DP + PROGRESS_BLOCK_DP +
            TRANSPORT_BLOCK_DP + VOLUME_BLOCK_DP + HINT_TWO_LINE_DP
    }

    /** Content space left inside a full-screen dialog on KYF42 after status + softkey chrome. */
    fun availableHeightDp(
        screenHeightDp: Int,
        softkeyDp: Int = SOFTKEY_FALLBACK_DP,
        statusBarDp: Int = STATUS_BAR_DP
    ): Int = (screenHeightDp - softkeyDp - statusBarDp).coerceAtLeast(0)

    fun fitsZeroScroll(
        screenHeightDp: Int,
        softkeyDp: Int = SOFTKEY_FALLBACK_DP,
        statusBarDp: Int = STATUS_BAR_DP
    ): Boolean = contentHeightDp(screenHeightDp) <= availableHeightDp(screenHeightDp, softkeyDp, statusBarDp)
}

/**
 * Weather Detail hero + metric + forecast-row formatting. The cached [Report] exposes
 * temperature, condition, high/low, feels-like, humidity and — only when the provider actually
 * supplied them — precipitation probability (0–100%) and wind speed (whole km/h). Missing
 * enhanced values are omitted from the two-column metric grid and the forecast rows; they are
 * never replaced by an invented 0.
 */
internal object WeatherDetailPolicy {
    /** Airy 42–48sp hero temperature, tabular so stepping never shifts digits. */
    const val HERO_TEMP_SP = 46f
    /** Hero must stay at or below 35–40% of the content viewport. */
    const val HERO_MAX_HEIGHT_FRACTION = 0.40f
    /** Conservative hero height: 12dp top + city 28 + temp 58 + condition 20 + 6dp bottom. */
    const val HERO_HEIGHT_DP = 124
    /** Metric cells always flow into a two-column grid. */
    const val METRIC_COLUMNS = 2

    fun heroMaxHeightDp(viewportHeightDp: Int): Int =
        (viewportHeightDp * HERO_MAX_HEIGHT_FRACTION).toInt()

    fun heroFits(viewportHeightDp: Int): Boolean = HERO_HEIGHT_DP <= heroMaxHeightDp(viewportHeightDp)

    data class Metric(val label: String, val value: String)

    /**
     * Two-column metrics in reading order: Feels like, Humidity, then Precipitation probability
     * and Wind speed — each only when the cached report actually carries a value. Missing JMA
     * feels-like (not published by JMA) is omitted entirely instead of showing an unavailable
     * placeholder that undermines a "real JMA data" page. The caller chunks the result via
     * [metricRows].
     */
    fun metrics(
        report: Report,
        feelsLabel: String,
        humidityLabel: String,
        precipLabel: String,
        windLabel: String,
        windUnit: String
    ): List<Metric> {
        val rows = mutableListOf<Metric>()
        report.feels?.let { rows.add(Metric(feelsLabel, "$it°")) }
        report.humidity?.let { rows.add(Metric(humidityLabel, "$it%")) }
        precipitationText(report.precipProbability)?.let { rows.add(Metric(precipLabel, it)) }
        windText(report.windSpeed, windUnit)?.let { rows.add(Metric(windLabel, it)) }
        return rows
    }

    /** Split metric cells into visual rows of at most [METRIC_COLUMNS] cells. */
    fun metricRows(metrics: List<Metric>): List<List<Metric>> = metrics.chunked(METRIC_COLUMNS)

    /** "40%" for a valid 0–100 probability; null when missing or out of range. */
    fun precipitationText(probability: Int?): String? =
        probability?.takeIf { it in 0..100 }?.let { "$it%" }

    /** "12 km/h" for a valid wind speed; null when missing or negative. */
    fun windText(speed: Int?, windUnit: String): String? =
        speed?.takeIf { it >= 0 }?.let { "$it $windUnit" }

    /** Forecast-row extras: precipitation then wind, omitting whatever is unavailable. */
    fun dayMetrics(day: Day, windUnit: String): List<String> = listOfNotNull(
        precipitationText(day.precipProbability),
        windText(day.windSpeed, windUnit)
    )

    /** "40%  ·  12 km/h"; empty when the provider supplied neither value. */
    fun dayMetricsText(day: Day, windUnit: String): String =
        dayMetrics(day, windUnit).joinToString("  ·  ")

    /** Localized labels for the forecast row's accessibility description. */
    fun dayMetricsDescription(day: Day, precipLabel: String, windLabel: String, windUnit: String): String =
        listOfNotNull(
            precipitationText(day.precipProbability)?.let { "$precipLabel $it" },
            windText(day.windSpeed, windUnit)?.let { "$windLabel $it" }
        ).joinToString("  ·  ")

    fun skyLabel(sky: Sky, skies: Array<String>, unavailable: String): String =
        if (sky == Sky.UNKNOWN) unavailable
        else skies.getOrNull(sky.ordinal)?.takeIf { it.isNotBlank() } ?: unavailable

    fun conditionText(report: Report, skies: Array<String>, unavailable: String): String =
        // JMA's `weathers` wording is Japanese-only official text. The summary stays localized
        // (from the Sky mapping); the verbatim bulletin remains in the "original (Japanese)"
        // block below. Other providers keep their already-localized description.
        if (report.jma != null) skyLabel(report.sky, skies, unavailable)
        else report.description.trim().ifEmpty { skyLabel(report.sky, skies, unavailable) }

    /** Localized condition for a forecast row; JMA original wording stays in the bulletin block. */
    fun dailyCondition(report: Report, day: Day, skies: Array<String>, unavailable: String): String =
        if (report.jma != null) skyLabel(day.sky, skies, unavailable)
        else day.weatherText?.takeIf { it.isNotBlank() } ?: skyLabel(day.sky, skies, unavailable)

    /**
     * JMA's machine timestamps (2026-12-28T17:00:00+09:00) are hard to scan in a Chinese or
     * Japanese detail page. Display-only humanisation: keep year/month/day + hour:minute in
     * Japan time, dropping seconds and the ISO "T"/offset tokens. Raw values in the parsed
     * bulletin remain untouched for tests, backups and provenance.
     */
    private val jmaTimestamp = Regex("""(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):\d{2}\+09:00""")

    fun humanizeJmaDates(text: String): String =
        jmaTimestamp.replace(text) { m ->
            "${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]} " +
                "${m.groupValues[4]}:${m.groupValues[5]}"
        }

    fun heroRange(report: Report): String =
        if (report.high == null && report.low == null) "" else highs(report.high, report.low)

    /** "Today" for the current local date, otherwise the short weekday; falls back to the raw date. */
    fun dayLabel(date: String, todayIso: String, todayLabel: String, weekday: String): String =
        when {
            date == todayIso -> todayLabel
            weekday.isNotBlank() -> weekday
            else -> date
        }

    fun lowHigh(day: Day): String {
        val low = day.low?.let { "$it°" } ?: "—"
        val high = day.high?.let { "$it°" } ?: "—"
        return "$low / $high"
    }
}
