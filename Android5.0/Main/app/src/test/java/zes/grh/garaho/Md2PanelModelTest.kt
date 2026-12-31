package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.weather.Day
import zes.grh.widget.weather.JmaBulletin
import zes.grh.widget.weather.Report
import zes.grh.widget.weather.Sky

/**
 * Pure-JVM cover for the small-screen MD2 panel arithmetic: Control Center D-pad graph,
 * Music Control zero-scroll budget and Weather Detail hero/metric/row formatting.
 */
class Md2PanelModelTest {

    // ── Music Control: one-screen zero-scroll budget ─────────────────────────────

    @Test fun controlCenterColumnAndRowHelpersMatchTheVisualGrid() {
        assertEquals("pure list: every item sits in column 0", 1, ControlCenterGridPolicy.COLUMNS)
        for (i in 0 until ControlCenterGridPolicy.ITEM_COUNT) assertEquals(0, ControlCenterGridPolicy.column(i))
        assertEquals(0, ControlCenterGridPolicy.row(0))
        assertEquals(7, ControlCenterGridPolicy.row(7))
        assertEquals(8, ControlCenterGridPolicy.row(8))
        assertEquals(9, ControlCenterGridPolicy.row(9))
        assertEquals(10, ControlCenterGridPolicy.row(10))
        assertEquals(11, ControlCenterGridPolicy.row(11))
        assertEquals(-1, ControlCenterGridPolicy.row(-1))
        assertEquals(-1, ControlCenterGridPolicy.row(12))
    }

    @Test fun musicCoverStaysInsideTheRequested136To164Band() {
        assertEquals(136, MusicControlLayoutPolicy.coverDp(320))
        assertEquals(136, MusicControlLayoutPolicy.coverDp(480))
        assertEquals(136, MusicControlLayoutPolicy.coverDp(520))
        assertEquals(137, MusicControlLayoutPolicy.coverDp(569))
        assertEquals(164, MusicControlLayoutPolicy.coverDp(900))
        assertEquals(164, MusicControlLayoutPolicy.coverDp(1200))
        for (h in 300..1200) {
            val c = MusicControlLayoutPolicy.coverDp(h)
            assertTrue("cover $c out of band at $h", c in 136..164)
        }
    }

    @Test fun musicContentFitsTheKyf42ViewportWithNoScroll() {
        // KYF42: 854px / 1.5 = 569dp tall; status bar 54px = 36dp, softkey worst case 64dp.
        assertTrue("KYF42 569dp must fit zero-scroll", MusicControlLayoutPolicy.fitsZeroScroll(569))
        assertEquals(137, MusicControlLayoutPolicy.coverDp(569))
        assertEquals(469, MusicControlLayoutPolicy.availableHeightDp(569))
        val content = MusicControlLayoutPolicy.contentHeightDp(569)
        val available = MusicControlLayoutPolicy.availableHeightDp(569)
        assertTrue("content $content must stay inside $available", content <= available)
        // 560dp is the tightest height that still fits with the minimum ~136dp cover.
        assertTrue(MusicControlLayoutPolicy.fitsZeroScroll(560))
        assertFalse("below 560dp the minimum 136dp cover cannot keep the page zero-scroll",
            MusicControlLayoutPolicy.fitsZeroScroll(540))
        // With the default 42dp softkey bar there is extra breathing room.
        assertTrue(MusicControlLayoutPolicy.fitsZeroScroll(569, softkeyDp = 42))
        assertTrue(MusicControlLayoutPolicy.availableHeightDp(569, softkeyDp = 42) >
            MusicControlLayoutPolicy.availableHeightDp(569))
        assertTrue(MusicControlLayoutPolicy.contentHeightDp(569) <
            MusicControlLayoutPolicy.contentHeightDp(640))
    }

    // ── Weather Detail: hero height, metrics, vertical rows ─────────────────────

    private fun report(
        temp: Int? = 24,
        sky: Sky = Sky.PARTLY,
        high: Int? = 26,
        low: Int? = 18,
        humidity: Int? = 60,
        feels: Int? = 22,
        days: List<Day> = emptyList(),
        description: String = "",
        precipProbability: Int? = null,
        windSpeed: Int? = null
    ) = Report("Tokyo", temp, sky, high, low, humidity, feels, days, description, precipProbability, windSpeed)

    @Test fun weatherHeroTempIsAiry46spAndHeroStaysUnder40Percent() {
        assertTrue("hero temperature 42–48sp", WeatherDetailPolicy.HERO_TEMP_SP in 42f..48f)
        assertEquals(46f, WeatherDetailPolicy.HERO_TEMP_SP, 0.001f)
        // KYF42 content viewport: 569 - 64 softkey = 505dp; 40% = 202dp.
        assertTrue("hero must be <= 40% of viewport", WeatherDetailPolicy.heroFits(505))
        assertTrue(WeatherDetailPolicy.HERO_HEIGHT_DP <= WeatherDetailPolicy.heroMaxHeightDp(505))
        assertEquals(202, WeatherDetailPolicy.heroMaxHeightDp(505))
        assertFalse("a 124dp hero cannot be <= 40% of a 300dp viewport",
            WeatherDetailPolicy.heroFits(300))
    }

    @Test fun weatherMetricsFlowInTwoColumnsAndOmitUnavailableEnhancedValues() {
        assertEquals(2, WeatherDetailPolicy.METRIC_COLUMNS)
        val full = WeatherDetailPolicy.metrics(
            report(feels = 22, humidity = 60, precipProbability = 40, windSpeed = 12),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertEquals(listOf("Feels like", "Humidity", "Precipitation", "Wind speed"), full.map { it.label })
        assertEquals(listOf("22°", "60%", "40%", "12 km/h"), full.map { it.value })
        val rows = WeatherDetailPolicy.metricRows(full)
        assertEquals(2, rows.size)
        assertTrue("each metric row holds at most two cells", rows.all { it.size == 2 })
        assertEquals("Precipitation", rows[1][0].label)
        assertEquals("Wind speed", rows[1][1].label)

        // Providers without precipitation/wind only get the two base metrics: no fake 0.
        val base = WeatherDetailPolicy.metrics(
            report(feels = 22, humidity = 60),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertEquals(listOf("Feels like", "Humidity"), base.map { it.label })
        assertEquals(1, WeatherDetailPolicy.metricRows(base).size)

        // Real zero values are data and survive; invalid stored values are omitted.
        val zero = WeatherDetailPolicy.metrics(
            report(precipProbability = 0, windSpeed = 0),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertEquals(listOf("0%", "0 km/h"), zero.takeLast(2).map { it.value })
        val invalid = WeatherDetailPolicy.metrics(
            report(precipProbability = 120, windSpeed = -1),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertEquals(2, invalid.size)
    }

    @Test fun weatherMetricsOmitMissingBaseMetricsInsteadOfShowingUnavailable() {
        val missing = WeatherDetailPolicy.metrics(
            report(feels = null, humidity = null),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertTrue("missing metrics are omitted, never rendered as unavailable", missing.isEmpty())
        // JMA has humidity but no feels-like: exactly one compact metric instead of a
        // "temporarily unavailable" card that would undercut the real-data promise.
        val jma = WeatherDetailPolicy.metrics(
            report(feels = null, humidity = 66),
            "Feels like", "Humidity", "Precipitation", "Wind speed", "km/h"
        )
        assertEquals(listOf("Humidity"), jma.map { it.label })
        assertEquals(listOf("66%"), jma.map { it.value })
    }

    @Test fun weatherForecastRowsShowOnlyTheEnhancedValuesActuallySupplied() {
        val both = Day("2026-12-28", Sky.RAIN, 20, 12, precipProbability = 40, windSpeed = 12)
        assertEquals(listOf("40%", "12 km/h"), WeatherDetailPolicy.dayMetrics(both, "km/h"))
        assertEquals("40%  ·  12 km/h", WeatherDetailPolicy.dayMetricsText(both, "km/h"))
        assertEquals(
            "Precipitation 40%  ·  Wind speed 12 km/h",
            WeatherDetailPolicy.dayMetricsDescription(both, "Precipitation", "Wind speed", "km/h")
        )
        assertEquals("40%", WeatherDetailPolicy.dayMetricsText(both.copy(windSpeed = null), "km/h"))
        assertEquals("12 km/h", WeatherDetailPolicy.dayMetricsText(both.copy(precipProbability = null), "km/h"))
        val bare = Day("2026-12-28", Sky.SUN, 20, 12)
        assertTrue(WeatherDetailPolicy.dayMetrics(bare, "km/h").isEmpty())
        assertEquals("", WeatherDetailPolicy.dayMetricsText(bare, "km/h"))
        assertEquals("", WeatherDetailPolicy.dayMetricsDescription(bare, "Precipitation", "Wind speed", "km/h"))
        // Zero is a real forecast value, not a missing value.
        assertEquals(
            "0%  ·  0 km/h",
            WeatherDetailPolicy.dayMetricsText(both.copy(precipProbability = 0, windSpeed = 0), "km/h")
        )
        // Out-of-range values are dropped instead of rendered.
        assertEquals(
            "",
            WeatherDetailPolicy.dayMetricsText(both.copy(precipProbability = 101, windSpeed = -5), "km/h")
        )
        // The unit comes from the caller's locale resource, never hardcoded in the policy.
        assertEquals("12 км/ч", WeatherDetailPolicy.windText(12, "км/ч"))
    }

    @Test fun weatherConditionFallsBackFromDescriptionToSkyLabelToUnavailable() {
        val skies = arrayOf("Sunny", "Clear", "Partly cloudy", "Partly cloudy", "Overcast", "Drizzle",
            "Rain", "Storm", "Light snow", "Snow", "Sleet", "Mist", "Wind", "Unknown")
        assertEquals("Custom text", WeatherDetailPolicy.conditionText(report(description = "Custom text"), skies, "Unavailable"))
        assertEquals("Partly cloudy", WeatherDetailPolicy.conditionText(report(description = ""), skies, "Unavailable"))
        assertEquals("Unavailable", WeatherDetailPolicy.conditionText(report(sky = Sky.UNKNOWN), skies, "Unavailable"))
        // JMA carries official Japanese weathers text: the compact summary uses the localized
        // Sky label, while the English provider keeps its own description.
        val jma = report(description = "晴れ").copy(jma = JmaBulletin())
        assertEquals("Partly cloudy", WeatherDetailPolicy.conditionText(jma, skies, "Unavailable"))
        val jmaDay = Day("2026-12-28", Sky.SUN, 20, 12, weatherText = "晴れ")
        assertEquals("Sunny", WeatherDetailPolicy.dailyCondition(jma, jmaDay, skies, "Unavailable"))
        assertEquals("晴れ", WeatherDetailPolicy.dailyCondition(report(), jmaDay, skies, "Unavailable"))
    }

    @Test fun jmaTimestampsAreHumanisedForDisplayWithoutChangingRawFields() {
        assertEquals(
            "Issued 2026/12/28 17:00  ·  Tokyo",
            WeatherDetailPolicy.humanizeJmaDates("Issued 2026-12-28T17:00:00+09:00  ·  Tokyo")
        )
        assertEquals("no timestamp", WeatherDetailPolicy.humanizeJmaDates("no timestamp"))
    }

    @Test fun weatherHeroRangeAndForecastRowsUseTabularLowHighOrder() {
        val r = report(high = 26, low = 18)
        assertEquals("26° / 18°", WeatherDetailPolicy.heroRange(r))
        assertEquals("", WeatherDetailPolicy.heroRange(report(high = null, low = null)))
        assertEquals("18° / 26°", WeatherDetailPolicy.lowHigh(Day("2026-12-27", Sky.SUN, 26, 18)))
        assertEquals("— / —", WeatherDetailPolicy.lowHigh(Day("2026-12-27", Sky.UNKNOWN, null, null)))
        assertEquals("— / 26°", WeatherDetailPolicy.lowHigh(Day("2026-12-27", Sky.SUN, 26, null)))
    }

    @Test fun forecastDayLabelUsesLocalizedTodayThenWeekdayThenRawDate() {
        assertEquals("Today", WeatherDetailPolicy.dayLabel("2026-12-27", "2026-12-27", "Today", "Sun"))
        assertEquals("Mon", WeatherDetailPolicy.dayLabel("2026-12-28", "2026-12-27", "Today", "Mon"))
        assertEquals("2026-12-28", WeatherDetailPolicy.dayLabel("2026-12-28", "2026-12-27", "Today", ""))
    }
}
