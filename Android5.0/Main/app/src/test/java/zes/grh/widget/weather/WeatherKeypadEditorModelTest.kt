package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize

/**
 * Pure-JVM contract for the Weather keypad editor model: row inventory for all six providers,
 * wrapping D-pad navigation, picker cycling, the old draft() validation contract and the test
 * preview summary formatter. No Android runtime is required.
 */
class WeatherKeypadEditorModelTest {
    private val fallback = Place("Fallback", 1.0, 2.0, "UTC")
    private val mapping = listOf("$.now.temp", "$.now.text", "$.daily.high", "$.daily.low", "$.now.humidity")
    private val tokyo = Place("Tokyo", 35.68, 139.76, "Asia/Tokyo")

    private fun input(
        source: Source,
        name: String = "",
        chosen: Place? = null,
        region: String = "",
        language: String = "en",
        key: String = "",
        host: String = "",
        url: String = "",
        headers: String = "",
        paths: List<String> = mapping,
        fallbackTitle: String = "Weather"
    ) = WeatherDraftInput(source, name, chosen, region, language, key, host, url, headers, paths, fallback, fallbackTitle)

    private fun ready(result: WeatherDraftResult): Query {
        assertTrue("expected Ready but was $result", result is WeatherDraftResult.Ready)
        return (result as WeatherDraftResult.Ready).query
    }

    // ---------------------------------------------------------------- row inventory

    @Test
    fun rowsCoverAllSixProvidersInTheOriginalFormOrder() {
        assertEquals(
            listOf(
                WeatherEditorRow.SOURCE, WeatherEditorRow.CITY, WeatherEditorRow.SEARCH,
                WeatherEditorRow.GPS, WeatherEditorRow.SIZE, WeatherEditorRow.LAYOUT,
                WeatherEditorRow.HIDE_ELEMENT, WeatherEditorRow.ADD_ELEMENT,
                WeatherEditorRow.RESTORE_ELEMENTS, WeatherEditorRow.REFRESH,
                WeatherEditorRow.TEST, WeatherEditorRow.CLEAR, WeatherEditorRow.SAVE,
                WeatherEditorRow.CANCEL
            ),
            WeatherKeypadModel.rowsFor(Source.OPEN)
        )
        assertEquals(
            listOf(
                WeatherEditorRow.SOURCE, WeatherEditorRow.AREA, WeatherEditorRow.GPS,
                WeatherEditorRow.SIZE, WeatherEditorRow.LAYOUT, WeatherEditorRow.HIDE_ELEMENT,
                WeatherEditorRow.ADD_ELEMENT, WeatherEditorRow.RESTORE_ELEMENTS,
                WeatherEditorRow.REFRESH, WeatherEditorRow.TEST, WeatherEditorRow.CLEAR,
                WeatherEditorRow.SAVE, WeatherEditorRow.CANCEL
            ),
            WeatherKeypadModel.rowsFor(Source.JMA)
        )
        for (source in listOf(Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE)) {
            val rows = WeatherKeypadModel.rowsFor(source)
            assertTrue("$source needs the city search flow", WeatherEditorRow.CITY in rows && WeatherEditorRow.SEARCH in rows)
            assertTrue("$source needs the one-shot location row", WeatherEditorRow.GPS in rows)
            assertTrue("$source needs the API key row", WeatherEditorRow.KEY in rows)
            assertTrue(WeatherEditorRow.SIZE in rows && WeatherEditorRow.LAYOUT in rows)
            assertTrue(WeatherEditorRow.TEST in rows && WeatherEditorRow.SAVE in rows && WeatherEditorRow.CANCEL in rows)
            assertFalse("$source is not JMA", WeatherEditorRow.AREA in rows)
        }
        assertTrue("QWeather exposes the host", WeatherEditorRow.HOST in WeatherKeypadModel.rowsFor(Source.QWEATHER))
        assertFalse(WeatherEditorRow.HOST in WeatherKeypadModel.rowsFor(Source.OPEN_WEATHER))
        assertFalse(WeatherEditorRow.HOST in WeatherKeypadModel.rowsFor(Source.SENIVERSE))
    }

    @Test
    fun customJsonCarriesUrlHeadersKeyAndAllSevenJsonPathFields() {
        val rows = WeatherKeypadModel.rowsFor(Source.CUSTOM)
        assertEquals(
            listOf(
                WeatherEditorRow.SOURCE, WeatherEditorRow.CITY, WeatherEditorRow.SEARCH,
                WeatherEditorRow.GPS, WeatherEditorRow.URL, WeatherEditorRow.HEADERS,
                WeatherEditorRow.KEY, WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC,
                WeatherEditorRow.FIELD_HIGH, WeatherEditorRow.FIELD_LOW, WeatherEditorRow.FIELD_HUMID,
                WeatherEditorRow.FIELD_PRECIP, WeatherEditorRow.FIELD_WIND,
                WeatherEditorRow.SIZE, WeatherEditorRow.LAYOUT, WeatherEditorRow.HIDE_ELEMENT,
                WeatherEditorRow.ADD_ELEMENT, WeatherEditorRow.RESTORE_ELEMENTS,
                WeatherEditorRow.REFRESH, WeatherEditorRow.TEST, WeatherEditorRow.CLEAR,
                WeatherEditorRow.SAVE, WeatherEditorRow.CANCEL
            ),
            rows
        )
        assertEquals(7, WeatherEditorRow.mappingRows.size)
        assertEquals(
            listOf(
                WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC, WeatherEditorRow.FIELD_HIGH,
                WeatherEditorRow.FIELD_LOW, WeatherEditorRow.FIELD_HUMID,
                WeatherEditorRow.FIELD_PRECIP, WeatherEditorRow.FIELD_WIND
            ),
            WeatherEditorRow.mappingRows
        )
        for ((index, row) in WeatherEditorRow.mappingRows.withIndex()) {
            assertEquals(index, row.mappingIndex)
            assertTrue(row.isMappingField)
            assertTrue(row.isTextField)
            assertEquals(WeatherEditorRow.mapping(index), row)
        }
        assertEquals(-1, WeatherEditorRow.SOURCE.mappingIndex)
        assertFalse(WeatherEditorRow.SOURCE.isMappingField)
    }

    @Test
    fun everyRowIsUniqueAndAll26CapabilitiesAppearSomewhere() {
        val all = LinkedHashSet<WeatherEditorRow>()
        for (source in Source.values()) {
            val rows = WeatherKeypadModel.rowsFor(source)
            assertEquals("duplicate row for $source", rows.size, rows.toSet().size)
            assertEquals("SOURCE must stay the first row for $source", WeatherEditorRow.SOURCE, rows.first())
            assertEquals("CANCEL must stay the last row for $source", WeatherEditorRow.CANCEL, rows.last())
            all += rows
        }
        assertEquals(WeatherEditorRow.values().size, all.size)
        assertEquals(26, WeatherEditorRow.values().size)
        assertTrue(WeatherEditorRow.AREA in all && WeatherEditorRow.HOST in all && WeatherEditorRow.URL in all)
        assertTrue(WeatherEditorRow.FIELD_TEMP in all && WeatherEditorRow.FIELD_HUMID in all)
        assertTrue(WeatherEditorRow.FIELD_PRECIP in all && WeatherEditorRow.FIELD_WIND in all)
    }

    @Test
    fun sectionsGroupTheListAndActionsHasNoHeader() {
        for (row in WeatherEditorRow.mappingRows) {
            assertEquals(WeatherEditorSection.CUSTOM_JSON, WeatherKeypadModel.sectionFor(row))
        }
        assertEquals(WeatherEditorSection.CONNECTION, WeatherKeypadModel.sectionFor(WeatherEditorRow.SOURCE))
        assertEquals(WeatherEditorSection.CONNECTION, WeatherKeypadModel.sectionFor(WeatherEditorRow.KEY))
        assertEquals(WeatherEditorSection.CONNECTION, WeatherKeypadModel.sectionFor(WeatherEditorRow.URL))
        assertEquals(WeatherEditorSection.LAYOUT, WeatherKeypadModel.sectionFor(WeatherEditorRow.SIZE))
        assertEquals(WeatherEditorSection.LAYOUT, WeatherKeypadModel.sectionFor(WeatherEditorRow.LAYOUT))
        for (row in listOf(
            WeatherEditorRow.HIDE_ELEMENT, WeatherEditorRow.ADD_ELEMENT, WeatherEditorRow.RESTORE_ELEMENTS
        )) assertEquals(WeatherEditorSection.ELEMENTS, WeatherKeypadModel.sectionFor(row))
        for (row in listOf(
            WeatherEditorRow.REFRESH, WeatherEditorRow.TEST, WeatherEditorRow.CLEAR,
            WeatherEditorRow.SAVE, WeatherEditorRow.CANCEL
        )) assertEquals(WeatherEditorSection.ACTIONS, WeatherKeypadModel.sectionFor(row))
    }

    @Test
    fun keyAndLocationCapabilitiesMatchTheOldPerSourceForm() {
        assertFalse(WeatherKeypadModel.usesKey(Source.OPEN))
        assertFalse(WeatherKeypadModel.usesKey(Source.JMA))
        assertTrue(WeatherKeypadModel.usesKey(Source.QWEATHER))
        assertTrue(WeatherKeypadModel.usesKey(Source.OPEN_WEATHER))
        assertTrue(WeatherKeypadModel.usesKey(Source.SENIVERSE))
        assertTrue(WeatherKeypadModel.usesKey(Source.CUSTOM))
        assertTrue(WeatherEditorRow.GPS in WeatherKeypadModel.rowsFor(Source.JMA))
        assertFalse(WeatherEditorRow.KEY in WeatherKeypadModel.rowsFor(Source.JMA))
        assertFalse(WeatherEditorRow.KEY in WeatherKeypadModel.rowsFor(Source.OPEN))
    }

    // ---------------------------------------------------------------- navigation

    @Test
    fun dpadSelectionWrapsBothWaysThroughEveryRow() {
        for (source in Source.values()) {
            val count = WeatherKeypadModel.rowsFor(source).size
            var index = 0
            val seen = LinkedHashSet<Int>()
            repeat(count) {
                seen += index
                index = WeatherKeypadModel.wrap(index, 1, count)
            }
            assertEquals("every row reachable for $source", (0 until count).toSet(), seen)
            assertEquals("forward wrap returns to the first row", 0, index)
            assertEquals("up from the first row wraps to the last", count - 1, WeatherKeypadModel.wrap(0, -1, count))
            assertEquals("down from the last row wraps to the first", 0, WeatherKeypadModel.wrap(count - 1, 1, count))
            index = 0
            repeat(count) { index = WeatherKeypadModel.wrap(index, -1, count) }
            assertEquals("reverse wrap returns to the first row", 0, index)
        }
        assertEquals(0, WeatherKeypadModel.wrap(5, 3, 0))
        assertEquals(2, WeatherKeypadModel.wrap(0, -1, 3))
        assertEquals(0, WeatherKeypadModel.wrap(2, 1, 3))
        assertEquals(4, WeatherKeypadModel.wrap(2, 2, 5))
        assertEquals(4, WeatherKeypadModel.wrap(1, -7, 5))
    }

    @Test
    fun leftRightCyclesEveryPickerIncludingBothDirections() {
        val sources = Source.values()
        var s = sources.first()
        val seenSources = LinkedHashSet<Source>()
        repeat(sources.size) {
            seenSources += s
            s = WeatherKeypadModel.nextSource(s, 1)
        }
        assertEquals(sources.toSet(), seenSources)
        assertEquals(sources.first(), s)
        assertEquals(sources.last(), WeatherKeypadModel.nextSource(sources.first(), -1))

        val sizes = WidgetSize.values()
        var size = sizes.first()
        val seenSizes = LinkedHashSet<WidgetSize>()
        repeat(sizes.size) {
            seenSizes += size
            size = WeatherKeypadModel.nextSize(size, 1)
        }
        assertEquals(sizes.toSet(), seenSizes)
        assertEquals(sizes.first(), size)
        assertEquals(sizes.last(), WeatherKeypadModel.nextSize(sizes.first(), -1))

        val modes = WidgetLayoutMode.values()
        var mode = modes.first()
        val seenModes = LinkedHashSet<WidgetLayoutMode>()
        repeat(modes.size) {
            seenModes += mode
            mode = WeatherKeypadModel.nextLayout(mode, 1)
        }
        assertEquals(modes.toSet(), seenModes)
        assertEquals(modes.first(), mode)
        assertEquals(modes.last(), WeatherKeypadModel.nextLayout(modes.first(), -1))

        val intervals = intArrayOf(30, 60, 120, 240, 360)
        var minutes = intervals.first()
        val seenIntervals = LinkedHashSet<Int>()
        repeat(intervals.size) {
            seenIntervals += minutes
            minutes = WeatherKeypadModel.nextInterval(minutes, 1, intervals)
        }
        assertEquals(intervals.toSet(), seenIntervals)
        assertEquals(intervals.first(), minutes)
        assertEquals(intervals.last(), WeatherKeypadModel.nextInterval(intervals.first(), -1, intervals))
        assertEquals(60, WeatherKeypadModel.nextInterval(30, 1, intervals))
        assertEquals(2, WeatherKeypadModel.intervalIndex(120, intervals))
        assertEquals(0, WeatherKeypadModel.intervalIndex(999, intervals))
        assertEquals(30, WeatherKeypadModel.nextInterval(999, 0, intervals))
        assertEquals(7, WeatherKeypadModel.nextInterval(7, 1, intArrayOf()))
    }

    // ---------------------------------------------------------------- validation helpers

    @Test
    fun manualCoordinatesAcceptBothCommasAndRejectOutOfRangeValues() {
        val ascii = WeatherKeypadModel.manualPlace("35.68, 139.76")
        assertEquals("35.68, 139.76", ascii?.name)
        assertEquals(35.68, ascii!!.lat, 0.0001)
        assertEquals(139.76, ascii.lon, 0.0001)

        val fullWidth = WeatherKeypadModel.manualPlace("35.68，139.76")
        assertEquals(ascii.lat, fullWidth!!.lat, 0.0001)
        assertEquals(ascii.lon, fullWidth.lon, 0.0001)

        val trimmed = WeatherKeypadModel.manualPlace("  -33.9 , 151.2 ")
        assertEquals(-33.9, trimmed!!.lat, 0.0001)
        assertEquals(151.2, trimmed.lon, 0.0001)
        assertEquals("-33.90, 151.20", trimmed.name)

        assertNull(WeatherKeypadModel.manualPlace("91, 0"))
        assertNull(WeatherKeypadModel.manualPlace("-90.1, 0"))
        assertNull(WeatherKeypadModel.manualPlace("0, 181"))
        assertNull(WeatherKeypadModel.manualPlace("0, -180.1"))
        assertNull(WeatherKeypadModel.manualPlace("35.68"))
        assertNull(WeatherKeypadModel.manualPlace("Tokyo, Japan"))
        assertNull(WeatherKeypadModel.manualPlace("1, 2, 3"))
        assertNull(WeatherKeypadModel.manualPlace(""))
        assertNull(WeatherKeypadModel.manualPlace("NaN, 0"))
        assertNull(WeatherKeypadModel.manualPlace("Infinity, 0"))
    }

    @Test
    fun customJsonOnlyNeedsAPositionWhenPlaceholdersAskForIt() {
        assertTrue(WeatherKeypadModel.needsPosition(Source.OPEN, "", ""))
        assertTrue(WeatherKeypadModel.needsPosition(Source.JMA, "", ""))
        assertFalse(WeatherKeypadModel.needsPosition(Source.CUSTOM, "https://example.com/weather", ""))
        assertTrue(WeatherKeypadModel.needsPosition(Source.CUSTOM, "https://example.com/?lat={lat}", ""))
        assertTrue(WeatherKeypadModel.needsPosition(Source.CUSTOM, "https://example.com/?lon={lon}", ""))
        assertTrue(WeatherKeypadModel.needsPosition(Source.CUSTOM, "https://example.com/weather", "X-Lon: {lon}"))
        assertTrue(WeatherKeypadModel.needsPosition(Source.CUSTOM, "https://example.com/weather", "X-Lat: {lat}"))
    }

    // ---------------------------------------------------------------- draft validation

    @Test
    fun jmaNeedsARegionThenResolvesChosenOrFallbackPlace() {
        assertTrue(WeatherKeypadModel.validate(input(Source.JMA)) is WeatherDraftResult.NeedAreas)
        assertTrue(WeatherKeypadModel.validate(input(Source.JMA, region = " ")) is WeatherDraftResult.NeedAreas)

        val withChosen = ready(WeatherKeypadModel.validate(
            input(Source.JMA, chosen = tokyo, region = "130000", language = "ja", key = "ignored", host = "h", url = "u")
        ))
        assertEquals(Source.JMA, withChosen.source)
        assertEquals(tokyo, withChosen.place)
        assertEquals("130000", withChosen.jmaCode)
        assertEquals("ja", withChosen.language)
        assertEquals("ignored", withChosen.key)
        assertEquals("h", withChosen.host)
        assertEquals("u", withChosen.url)

        val noChosen = ready(WeatherKeypadModel.validate(input(Source.JMA, region = "130000")))
        assertEquals(fallback, noChosen.place)
    }

    @Test
    fun openMeteoNeedsAResolvedPlaceAndSupportsManualCoordinates() {
        val named = ready(WeatherKeypadModel.validate(input(Source.OPEN, name = "Tokyo", chosen = tokyo)))
        assertEquals(tokyo, named.place)
        assertEquals(Source.OPEN, named.source)
        assertTrue(named.key.isEmpty())

        // Editing the field to different coordinates resolves them through manual().
        val manual = ready(WeatherKeypadModel.validate(input(Source.OPEN, name = "35.68, 139.76", chosen = tokyo)))
        assertEquals("35.68, 139.76", manual.place.name)
        assertEquals(35.68, manual.place.lat, 0.0001)
        assertEquals(139.76, manual.place.lon, 0.0001)

        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.CITY),
            WeatherKeypadModel.validate(input(Source.OPEN, name = "", chosen = null))
        )
        assertEquals(
            WeatherDraftResult.NeedSearch,
            WeatherKeypadModel.validate(input(Source.OPEN, name = "Paris", chosen = null))
        )
        assertEquals(
            WeatherDraftResult.NeedSearch,
            WeatherKeypadModel.validate(input(Source.OPEN, name = "Paris", chosen = tokyo))
        )
    }

    @Test
    fun keyRequiredProvidersRejectEmptyKeysButKeepOpenMeteoKeyFree() {
        for (source in listOf(Source.SENIVERSE, Source.OPEN_WEATHER)) {
            assertEquals(
                WeatherDraftResult.Invalid(WeatherEditorRow.KEY),
                WeatherKeypadModel.validate(input(source, name = "Tokyo", chosen = tokyo))
            )
            val ok = ready(WeatherKeypadModel.validate(
                input(source, name = "Tokyo", chosen = tokyo, key = "secret")
            ))
            assertEquals("secret", ok.key)
            assertEquals(tokyo, ok.place)
        }
        // Open-Meteo has no key row at all; an empty key must stay valid.
        assertTrue(WeatherKeypadModel.validate(input(Source.OPEN, name = "Tokyo", chosen = tokyo)) is WeatherDraftResult.Ready)
        // JMA does not require a key either.
        assertTrue(WeatherKeypadModel.validate(input(Source.JMA, region = "130000")) is WeatherDraftResult.Ready)
    }

    @Test
    fun qweatherValidatesHostThenKey() {
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.HOST),
            WeatherKeypadModel.validate(input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, key = "k"))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.HOST),
            WeatherKeypadModel.validate(input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, host = "bad host", key = "k"))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.HOST),
            WeatherKeypadModel.validate(input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, host = "api.qweather.com/path", key = "k"))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.KEY),
            WeatherKeypadModel.validate(input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, host = "api.qweather.com"))
        )
        val ok = ready(WeatherKeypadModel.validate(
            input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, host = "api.qweather.com", key = "k")
        ))
        assertEquals("api.qweather.com", ok.host)
        assertEquals("k", ok.key)

        // The old form accepted an https:// prefix; normalization lives in the transport.
        val prefixed = ready(WeatherKeypadModel.validate(
            input(Source.QWEATHER, name = "Tokyo", chosen = tokyo, host = "https://api.qweather.com/", key = "k")
        ))
        assertEquals("https://api.qweather.com/", prefixed.host)
    }

    @Test
    fun customJsonValidatesUrlTemperaturePathHeadersAndPlaceholders() {
        val base = input(
            Source.CUSTOM,
            name = "Tokyo",
            chosen = tokyo,
            key = "K",
            url = "https://example.com/w?lat={lat}&lon={lon}&city={city}&key={key}",
            headers = "Authorization: Bearer {key}\nX-City: {city}",
            paths = mapping
        )
        val ok = ready(WeatherKeypadModel.validate(base))
        assertEquals(Source.CUSTOM, ok.source)
        assertEquals(tokyo, ok.place)
        assertEquals("K", ok.key)
        assertEquals(base.url, ok.url)
        assertEquals(base.headers, ok.headers)
        assertEquals(mapping, ok.paths)

        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.URL),
            WeatherKeypadModel.validate(base.copy(url = "http://example.com/w"))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.URL),
            WeatherKeypadModel.validate(base.copy(url = "https://"))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.URL),
            WeatherKeypadModel.validate(base.copy(url = "https://   "))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.FIELD_TEMP),
            WeatherKeypadModel.validate(base.copy(paths = listOf("", "$.b", "$.c", "$.d", "$.e")))
        )
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.HEADERS),
            WeatherKeypadModel.validate(base.copy(headers = "Authorization Bearer {key}"))
        )
        // Empty header lines are fine; only non-blank lines need a colon.
        assertTrue(WeatherKeypadModel.validate(base.copy(headers = "\n  \nX-A: 1\n")) is WeatherDraftResult.Ready)
    }

    @Test
    fun customJsonPlaceholderRulesMatchTheOldDraftChecks() {
        val minimal = input(
            Source.CUSTOM,
            name = "",
            chosen = null,
            key = "",
            url = "https://example.com/weather",
            headers = "",
            paths = mapping
        )
        // No {lat}/{lon}/{city}/{key}: no location needed and the title names the fallback place.
        val noName = ready(WeatherKeypadModel.validate(minimal))
        assertEquals(Place("Weather", 0.0, 0.0, ""), noName.place)
        assertEquals(0.0, noName.place.lat, 0.0)

        // A user-typed name becomes the place label when no coordinates are required.
        val named = ready(WeatherKeypadModel.validate(minimal.copy(name = "Tokyo")))
        assertEquals(Place("Tokyo", 0.0, 0.0, ""), named.place)

        // {city} requires a name.
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.CITY),
            WeatherKeypadModel.validate(minimal.copy(url = "https://example.com/{city}"))
        )
        // {key} requires a token.
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.KEY),
            WeatherKeypadModel.validate(minimal.copy(url = "https://example.com/?key={key}"))
        )
        // {key} in a header counts too.
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.KEY),
            WeatherKeypadModel.validate(minimal.copy(headers = "X-Key: {key}"))
        )
        // {lat}/{lon} without a position asks for a city; blank names fail the city field first.
        assertEquals(
            WeatherDraftResult.Invalid(WeatherEditorRow.CITY),
            WeatherKeypadModel.validate(minimal.copy(url = "https://example.com/?lat={lat}"))
        )
        assertEquals(
            WeatherDraftResult.NeedSearch,
            WeatherKeypadModel.validate(minimal.copy(name = "Tokyo", url = "https://example.com/?lat={lat}"))
        )
        // Manual coordinates satisfy the missing position on the next attempt.
        val manual = ready(WeatherKeypadModel.validate(
            minimal.copy(name = "35.68, 139.76", url = "https://example.com/?lat={lat}&lon={lon}")
        ))
        assertEquals("35.68, 139.76", manual.place.name)
        assertEquals(35.68, manual.place.lat, 0.0001)
    }

    @Test
    fun readyQueryKeepsAllProviderFieldsLanguageRegionAndTrimmedPaths() {
        val languages = listOf("en", "ja", "zh", "ko")
        for (language in languages) {
            val ok = ready(WeatherKeypadModel.validate(
                input(
                    Source.QWEATHER,
                    name = "Tokyo",
                    chosen = tokyo,
                    region = "130000",
                    language = language,
                    key = "token",
                    host = "api.qweather.com",
                    url = "https://example.com/",
                    headers = "X-A: 1",
                    paths = listOf("$.t", "$.d", "$.h", "$.l", "$.u")
                )
            ))
            assertEquals(language, ok.language)
            assertEquals("130000", ok.jmaCode)
            assertEquals("https://example.com/", ok.url)
            assertEquals("X-A: 1", ok.headers)
            assertEquals(listOf("$.t", "$.d", "$.h", "$.l", "$.u"), ok.paths)
        }
        val missingPaths = ready(WeatherKeypadModel.validate(
            input(Source.CUSTOM, url = "https://example.com/w", paths = listOf("$.t"))
        ))
        assertEquals(listOf("$.t"), missingPaths.paths)
    }

    // ---------------------------------------------------------------- preview summary

    @Test
    fun reportSummaryMatchesTheOldTestPreviewFormatting() {
        val conditions = listOf(
            "Sunny", "Clear", "Partly cloudy", "Partly cloudy", "Overcast", "Light rain", "Rain",
            "Thunderstorms", "Light snow", "Snow", "Sleet", "Fog or haze", "Windy", "Unknown"
        )
        val report = Report(
            city = "Tokyo", temp = 22, sky = Sky.PARTLY, high = 26, low = 17,
            humidity = 54, feels = 21, description = "",
            days = listOf(
                Day("2026-05-01", Sky.SUN, 26, 17),
                Day("2026-05-02", Sky.RAIN, 20, 14)
            )
        )
        val text = WeatherKeypadModel.reportSummary(
            report, conditions, "Forecast only", "Feels like", "Humidity"
        )
        assertEquals(
            "Tokyo  ·  22°C  ·  Partly cloudy  ·  26° / 17°  ·  Feels like 21°  ·  Humidity 54%\n" +
                "2026-05-01   Sunny   26° / 17°\n" +
                "2026-05-02   Rain   20° / 14°",
            text
        )
    }

    @Test
    fun reportSummaryHandlesMissingTemperatureDescriptionAndForecast() {
        val conditions = listOf(
            "Sunny", "Clear", "Partly cloudy", "Partly cloudy", "Overcast", "Light rain", "Rain",
            "Thunderstorms", "Light snow", "Snow", "Sleet", "Fog or haze", "Windy", "Unknown"
        )
        val noTemp = Report(city = "Nowhere", temp = null, sky = Sky.UNKNOWN, description = "")
        assertEquals(
            "Nowhere  ·  Forecast only  ·  Unknown",
            WeatherKeypadModel.reportSummary(noTemp, conditions, "Forecast only", "Feels like", "Humidity")
        )
        val described = Report(
            city = "Osaka", temp = 0, sky = Sky.RAIN, description = "Heavy rain", days = emptyList()
        )
        assertEquals(
            "Osaka  ·  0°C  ·  Heavy rain",
            WeatherKeypadModel.reportSummary(described, conditions, "Forecast only", "Feels like", "Humidity")
        )
        val dayOnly = Report(
            city = "", temp = null, sky = Sky.SUN, description = "Clear",
            days = listOf(Day("2026-01-01", Sky.SNOW, 5, null))
        )
        assertEquals(
            "  ·  Forecast only  ·  Clear\n2026-01-01   Snow   5° / –",
            WeatherKeypadModel.reportSummary(dayOnly, conditions, "Forecast only", "Feels like", "Humidity")
        )
    }
}
