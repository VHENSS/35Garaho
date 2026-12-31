package zes.grh.widget.weather

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xml.sax.InputSource
import zes.grh.ui.launcher.BackupArchive
import zes.grh.ui.launcher.BackupCatalog
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Offline JVM compliance contract for the Japan Meteorological Service Act
 * work. Zero live network: every transport is a fake and the only URLs it sees are asserted.
 *
 * Covers: Japan-only routing (area, country, coordinates), no non-JMA query and no
 * fallback/blend, strict official-endpoint relay, verbatim bulletin preservation with
 * missing values kept missing, mandatory attribution/localization, BackupCatalog round-trip
 * of the JMA area/provider, and the F6 rate-limit/cooldown/backoff + 2 MB cap gate.
 */
class JmaComplianceTest {
    private val tokyo = Place("Tokyo", 35.6895, 139.7619, "Asia/Tokyo")
    private val chiyoda = Place("千代田区", 35.6938, 139.7536, "Asia/Tokyo")
    private val paris = Place("Paris", 48.8566, 2.3522, "Europe/Paris", country = "FR")

    private val zone = TimeZone.getTimeZone("Asia/Tokyo")
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
    private fun day(offset: Int): String = dateFormat.format(Date(System.currentTimeMillis() + offset * 86_400_000L))

    private inline fun <reified T : Throwable> fails(message: String, block: () -> Unit): T {
        try {
            block()
        } catch (error: Throwable) {
            if (error is T) return error
            throw AssertionError("$message: expected ${T::class.java.simpleName}, got $error", error)
        }
        throw AssertionError("$message: expected ${T::class.java.simpleName}")
    }

    private fun locate(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun source(relativeToMain: String): String = locate(relativeToMain).readText(Charsets.UTF_8)

    // ---------------------------------------------------------------- Japan jurisdiction policy

    @Test fun japanCoordinatesCountryAndAreaAreRecognizedButNeighboursAreNot() {
        assertTrue(JmaPolicy.isJapanPlace(tokyo))
        assertTrue(JmaPolicy.isJapanPlace(chiyoda))
        assertTrue(JmaPolicy.isJapanPlace(Place("Naha", 26.2124, 127.6809, "Asia/Tokyo")))
        assertTrue(JmaPolicy.isJapanPlace(Place("Sapporo", 43.0618, 141.3545, "Asia/Tokyo")))
        assertTrue(JmaPolicy.isJapanPlace(Place("Ishigaki", 24.3374, 124.1570, "Asia/Tokyo")))
        assertTrue("explicit country JP is enough", JmaPolicy.isJapanPlace(Place("Japan", 0.0, 0.0, "", country = "jp")))
        assertTrue("a JMA area code is a Japan selection", JmaPolicy.isJapan(paris, "130000"))
        for (foreign in listOf(
            paris,
            Place("Seoul", 37.5665, 126.9780, "Asia/Seoul"),
            Place("Busan", 35.1796, 129.0756, "Asia/Seoul"),
            Place("Jeju", 33.4996, 126.5312, "Asia/Seoul"),
            Place("Taipei", 25.0330, 121.5654, "Asia/Taipei"),
            Place("Shanghai", 31.2304, 121.4737, "Asia/Shanghai"),
            Place("Vladivostok", 43.1155, 131.8855, "Asia/Vladivostok"),
            Place("New York", 40.7128, -74.0060, "America/New_York")
        )) {
            assertFalse("${foreign.name} must not be treated as Japan", JmaPolicy.isJapanPlace(foreign))
        }
    }

    @Test fun japanLocationsRejectEveryNonJmaProviderBeforeAnyTransport() {
        val calls = mutableListOf<String>()
        val transport = WeatherGet { url, _ -> calls += url; error("transport must not be called") }
        val client = WeatherClient { url, headers -> transport.get(url, headers) }
        val providers = listOf(Source.OPEN, Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE, Source.CUSTOM)
        for (source in providers) {
            for (place in listOf(tokyo, chiyoda, Place("Tokyo", 0.0, 0.0, "", country = "JP"))) {
                val query = Query(source, place, "", "en", "k", "example.org",
                    "https://example.org/{lat}/{lon}", "", listOf("$.temp"))
                assertEquals("$source $place", JmaPolicy.Route.NON_JMA_IN_JAPAN, JmaPolicy.route(query))
                fails<JmaComplianceException>("$source for ${place.name}") { client.fetch(query) }
            }
        }
        // A JMA area code combined with a non-JMA provider is also a Japan query.
        val areaMismatch = Query(Source.OPEN, paris, "130000", "en", "", "", "", "", listOf("$.temp"))
        assertEquals(JmaPolicy.Route.NON_JMA_IN_JAPAN, JmaPolicy.route(areaMismatch))
        fails<JmaComplianceException>("non-JMA with JMA area") { client.fetch(areaMismatch) }
        assertTrue("no provider may have received a Japan query", calls.isEmpty())
    }

    @Test fun nonJapanLocationsKeepGlobalProvidersAndJmaOutsideJapanSaysJapanOnly() {
        val calls = mutableListOf<String>()
        val client = WeatherClient { url, _ ->
            calls += url
            """{"current":{"temperature_2m":12.0,"weather_code":0,"is_day":1},
               "daily":{"time":["2099-01-01","2099-01-02"],"temperature_2m_max":[13,14],
               "temperature_2m_min":[4,5],"weather_code":[0,1]}}"""
        }
        val query = Query(Source.OPEN, paris, "", "en", "", "", "", "", listOf("$.temp"))
        assertEquals(JmaPolicy.Route.ALLOWED, JmaPolicy.route(query))
        val report = client.fetch(query)
        assertEquals(12, report.temp)
        assertTrue(calls.single().startsWith("https://api.open-meteo.com/v1/forecast"))

        for (source in listOf(Source.QWEATHER, Source.OPEN_WEATHER, Source.SENIVERSE, Source.CUSTOM)) {
            assertEquals(JmaPolicy.Route.ALLOWED, JmaPolicy.route(Query(source, paris, "", "en", "k", "", "https://example.org/{lat}", "", emptyList())))
        }
        // Selecting JMA for a known non-Japan place is not a fallback target: tell the user
        // JMA covers Japan only and make no request.
        val jmaOutside = Query(Source.JMA, paris, "", "en", "", "", "", "", emptyList())
        assertEquals(JmaPolicy.Route.JMA_JAPAN_ONLY, JmaPolicy.route(jmaOutside))
        val before = calls.size
        fails<JmaComplianceException>("JMA outside Japan") { client.fetch(jmaOutside) }
        assertEquals("JMA outside Japan must not make a request", before, calls.size)
    }

    // ---------------------------------------------------------------- strict verbatim JMA relay

    private class JmaFixture(val zone: TimeZone) {
        val today: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
            .format(Date())
        val d1: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
            .format(Date(System.currentTimeMillis() + 86_400_000L))
        val d2: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
            .format(Date(System.currentTimeMillis() + 2 * 86_400_000L))
        val d3: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
            .format(Date(System.currentTimeMillis() + 3 * 86_400_000L))
        val stamp: String = today.replace("-", "")
        val calls = mutableListOf<String>()
        var failForecast = false
        var failOverview = false
        var failObservation = false
        var failEverything = false
        var minimal = false

        val transport = WeatherGet { url, _ ->
            calls += url
            if (failEverything) throw IOException("offline")
            when {
                "/forecast/data/forecast/" in url -> {
                    if (failForecast) throw IOException("forecast offline")
                    forecastJson()
                }
                "/forecast/data/overview_forecast/" in url -> {
                    if (failOverview) throw IOException("overview offline")
                    overviewJson()
                }
                "latest_time" in url -> {
                    if (failObservation) throw IOException("amedas offline")
                    "${today}T20:00:00+09:00"
                }
                "/amedas/data/point/" in url -> {
                    if (failObservation) throw IOException("amedas offline")
                    """{"${stamp}200000":{"temp":[6.2,0],"humidity":[89,0],"wind":[3.0,0],
                        "maxTemp":[11.0,0],"minTemp":[-0.8,0]}}"""
                }
                else -> throw IOException("unexpected URL $url")
            }
        }

        private fun forecastJson(): String {
            if (minimal) return """[{"publishingOffice":"気象庁","reportDatetime":"${today}T11:00:00+09:00",
                "timeSeries":[{"areas":[{"area":{"name":"東京地方","code":"130010"}}]},
                {"areas":[{}]},{"areas":[{"area":{"name":"東京","code":"44132"}}]}]}]"""
            return """[
              {"publishingOffice":"札幌管区気象台","reportDatetime":"${today}T11:00:00+09:00","timeSeries":[
                {"timeDefines":["${today}T11:00:00+09:00","${d1}T00:00:00+09:00","${d2}T00:00:00+09:00"],
                 "areas":[{"area":{"name":"東京地方","code":"130010"},"weatherCodes":["100","101","201"],
                   "weathers":["晴れ","晴れ　時々　くもり","くもり　所により　雨"],
                   "winds":["南西の風　やや強く","北の風","西の風"],
                   "waves":["０．５メートル","","１メートル"]}]},
                {"timeDefines":["${today}T12:00:00+09:00","${today}T18:00:00+09:00","${d1}T00:00:00+09:00",
                   "${d1}T06:00:00+09:00","${d1}T12:00:00+09:00","${d1}T18:00:00+09:00"],
                 "areas":[{"pops":["0","10","","20","30","40"]}]},
                {"timeDefines":["${today}T09:00:00+09:00","${today}T00:00:00+09:00",
                   "${d1}T00:00:00+09:00","${d1}T09:00:00+09:00"],
                 "areas":[{"area":{"name":"東京","code":"44132"},"temps":["11","3","1","12"]}]}
              ]},
              {"publishingOffice":"札幌管区気象台","reportDatetime":"${today}T11:00:00+09:00","timeSeries":[
                {"timeDefines":["${d1}T00:00:00+09:00","${d2}T00:00:00+09:00","${d3}T00:00:00+09:00"],
                 "areas":[{"weatherCodes":["111","202","100"],"pops":["","10","50"],
                   "reliabilities":["","C","B"]}]},
                {"timeDefines":["${d1}T00:00:00+09:00","${d2}T00:00:00+09:00","${d3}T00:00:00+09:00"],
                 "areas":[{"tempsMin":["","2","-1"],"tempsMax":["","9","10"]}]}
              ]}
            ]"""
        }

        private fun overviewJson(): String = if (minimal) "{}" else
            """{"publishingOffice":"気象庁","reportDatetime":"${today}T10:35:00+09:00",
               "targetArea":"東京都","headlineText":"雷注意報",
               "text":"　東京地方は晴れています。\n\n　２８日は晴れるでしょう。\n　２９日はくもり時々晴れ。"}"""

        val query = Query(Source.JMA, Place("東京地方", 35.6895, 139.7619, "Asia/Tokyo"), "130000",
            "ja", "", "", "", "", emptyList())
    }

    private fun fixture() = JmaFixture(zone)

    @Test fun jmaParserPreservesEveryOfficialFieldVerbatimAndMissingValuesStayMissing() {
        val f = fixture()
        val client = WeatherClient { url, headers -> f.transport.get(url, headers) }
        val report = client.fetch(f.query)
        val bulletin = requireNotNull(report.jma)

        // Publishing office / report time / overview are untouched copies.
        assertEquals("札幌管区気象台", bulletin.publishingOffice)
        assertEquals("${f.today}T11:00:00+09:00", bulletin.reportDatetime)
        assertEquals("${f.today}T10:35:00+09:00", bulletin.overviewReportDatetime)
        assertEquals("気象庁", bulletin.overviewPublishingOffice)
        assertEquals("東京都", bulletin.overviewTargetArea)
        assertEquals("雷注意報", bulletin.overviewHeadlineText)
        assertEquals(
            "　東京地方は晴れています。\n\n　２８日は晴れるでしょう。\n　２９日はくもり時々晴れ。",
            bulletin.overviewText
        )
        // Weather wording, winds, waves, pops (including a blank), temperatures and the
        // weekly outlook arrays are exactly what the feed published.
        assertEquals(listOf("晴れ", "晴れ　時々　くもり", "くもり　所により　雨"), bulletin.weathers)
        assertEquals(listOf("南西の風　やや強く", "北の風", "西の風"), bulletin.winds)
        assertEquals(listOf("０．５メートル", "", "１メートル"), bulletin.waves)
        assertEquals(listOf("0", "10", "", "20", "30", "40"), bulletin.pops)
        assertEquals(listOf("11", "3", "1", "12"), bulletin.temperatures)
        assertEquals(listOf("100", "101", "201"), bulletin.weatherCodes)
        assertEquals(listOf("111", "202", "100"), bulletin.outlookWeatherCodes)
        assertEquals(listOf("", "10", "50"), bulletin.outlookPops)
        assertEquals(listOf("", "C", "B"), bulletin.outlookReliabilities)
        assertEquals(listOf("", "2", "-1"), bulletin.outlookTempsMin)
        assertEquals(listOf("", "9", "10"), bulletin.outlookTempsMax)
        assertEquals("東京地方", bulletin.areaName)
        assertEquals("130010", bulletin.areaCode)

        // Current conditions are the raw AMeDAS observation; forecast highs/lows come only
        // from the official short-term temperature series (09:00 high, 00:00 low).
        val obs = requireNotNull(bulletin.observation)
        assertEquals("44132", obs.stationCode)
        assertEquals("東京", obs.stationName)
        assertEquals("${f.today}T20:00:00+09:00", obs.observedAt)
        assertEquals("6.2", obs.temperature)
        assertEquals("89", obs.humidity)
        assertEquals("3.0", obs.wind)
        assertEquals("11.0", obs.maxTemperature)
        assertEquals("-0.8", obs.minTemperature)
        assertEquals(11, report.high)
        assertEquals(3, report.low)
        assertEquals(6, report.temp)
        assertEquals(89, report.humidity)
        assertEquals("晴れ", report.description)
        assertEquals("東京地方", report.city)

        // Daily rows: official short-term wording/winds, official temps, single official
        // weekly pop only (a blank stays null; short-term 6-hour pops are not aggregated).
        assertEquals(listOf(f.d1, f.d2, f.d3), report.days.map { it.date })
        val d1 = report.days[0]
        assertEquals("晴れ　時々　くもり", d1.weatherText)
        assertEquals("北の風", d1.windText)
        assertEquals(Sky.PARTLY, d1.sky)
        assertEquals(12, d1.high)
        assertEquals(1, d1.low)
        assertNull("blank weekly pop stays null", d1.precipProbability)
        assertNull("JMA has no numeric wind forecast", d1.windSpeed)
        val d2 = report.days[1]
        assertEquals("くもり　所により　雨", d2.weatherText)
        assertEquals("西の風", d2.windText)
        assertEquals(9, d2.high)
        assertEquals(2, d2.low)
        assertEquals(10, d2.precipProbability)
        val d3 = report.days[2]
        assertNull("no short-term wording for day 3", d3.weatherText)
        assertNull("no short-term wind for day 3", d3.windText)
        assertEquals(10, d3.high)
        assertEquals(-1, d3.low)
        assertEquals(50, d3.precipProbability)

        // Never a synthetic current probability or converted observation wind.
        assertNull(report.precipProbability)
        assertNull(report.windSpeed)
        // Exact cached round-trip keeps the whole bulletin.
        assertEquals(report, Report.decode(report.encode()))

        // Only the four official HTTPS JMA endpoints were contacted; never another provider.
        assertTrue(f.calls.isNotEmpty() && f.calls.all { JmaEndpoints.isOfficial(it) })
        assertEquals(4, f.calls.size)
        assertTrue(f.calls.any { "/forecast/data/forecast/130000.json" in it })
        assertTrue(f.calls.any { "/forecast/data/overview_forecast/130000.json" in it })
        assertTrue(f.calls.any { "amedas/data/latest_time.txt" in it })
        assertTrue(f.calls.any { "/amedas/data/point/44132/${f.stamp}_18.json" in it })
        assertTrue(f.calls.none { "open-meteo" in it || "qweather" in it || "openweathermap" in it || "seniverse" in it })
    }

    @Test fun missingOfficialFieldsStayNullAndNeverBlendWithAnotherSource() {
        val f = fixture()
        f.minimal = true
        f.failOverview = true
        f.failObservation = true
        val calls = f.calls
        val client = WeatherClient { url, _ -> f.transport.get(url, mapOf()) }
        val report = client.fetch(f.query)
        assertNotNull("the forecast block itself is still relayed", report.jma)
        assertEquals("気象庁", report.jma!!.publishingOffice)
        assertEquals("${f.today}T11:00:00+09:00", report.jma!!.reportDatetime)
        assertTrue("a failed overview is left empty, not invented", report.jma!!.overviewText.isEmpty())
        assertNull("a failed AMeDAS read stays missing", report.jma!!.observation)
        assertNull("no current temperature is invented", report.temp)
        assertNull("no high is invented", report.high)
        assertNull("no low is invented", report.low)
        assertNull(report.humidity)
        assertTrue("no forecast day is fabricated", report.days.isEmpty())
        assertEquals(Sky.UNKNOWN, report.sky)
        assertTrue(report.description.isEmpty())
        assertTrue("only JMA endpoints were tried", calls.isNotEmpty() && calls.all { JmaEndpoints.isOfficial(it) })
        assertTrue(calls.none { "open-meteo" in it || "qweather" in it || "openweathermap" in it || "seniverse" in it })
        assertEquals(report, Report.decode(report.encode()))
    }

    @Test fun failedJmaNeverFallsBackToAnotherProvider() {
        val f = fixture()
        f.failEverything = true
        f.failForecast = true
        val client = WeatherClient { url, _ -> f.transport.get(url, mapOf()) }
        fails<IOException>("JMA failure") { client.fetch(f.query) }
        assertTrue("only official JMA endpoints attempted", f.calls.isNotEmpty() && f.calls.all { JmaEndpoints.isOfficial(it) })
        assertTrue("failed forecast stops the relay (no overview/other provider call)",
            f.calls.all { "/forecast/data/forecast/" in it })
        assertEquals(1, f.calls.size)
        assertTrue(f.calls.none { "open-meteo" in it || "qweather" in it || "openweathermap" in it || "seniverse" in it || "example." in it })
    }

    @Test fun jmaEndpointsAreStrictOfficialHttpsOnly() {
        assertEquals("https://www.jma.go.jp/bosai/common/const/area.json", JmaEndpoints.AREA_TABLE)
        assertEquals("https://www.jma.go.jp/bosai/forecast/data/forecast/130000.json", JmaEndpoints.forecast("130000"))
        assertEquals("https://www.jma.go.jp/bosai/forecast/data/overview_forecast/130000.json", JmaEndpoints.overview("130000"))
        assertEquals("https://www.jma.go.jp/bosai/amedas/data/latest_time.txt", JmaEndpoints.LATEST_TIME)
        assertEquals("https://www.jma.go.jp/bosai/amedas/data/point/44132/20261228_18.json",
            JmaEndpoints.amedasPoint("44132", "20261228", "18"))
        assertTrue(JmaEndpoints.isOfficial(JmaEndpoints.forecast("130000")))
        assertTrue(JmaEndpoints.isOfficial(JmaEndpoints.overview("130000")))
        assertTrue(JmaEndpoints.isOfficial(JmaEndpoints.amedasPoint("44132", "20261228", "18")))
        assertTrue(JmaEndpoints.isOfficial(JmaEndpoints.AREA_TABLE))
        for (bad in listOf(
            "http://www.jma.go.jp/bosai/forecast/data/forecast/130000.json",
            "https://www.jma.go.jp.evil.example/bosai/forecast/data/forecast/130000.json",
            "https://evil.example/bosai/forecast/data/forecast/130000.json",
            "https://www.jma.go.jp/bosai/forecast/data/forecast/130000.json?x=1",
            "https://www.jma.go.jp/bosai/forecast/data/forecast/../x.json",
            "https://user@www.jma.go.jp/bosai/forecast/data/forecast/130000.json",
            "https://www.jma.go.jp/bosai/forecast/data/forecast/13000.json",
            "https://www.jma.go.jp/bosai/amedas/data/point/44132/../../x.json",
            "https://www.jma.go.jp/other.json"
        )) {
            assertFalse(bad, JmaEndpoints.isOfficial(bad))
        }
        val weatherClient = source("src/main/java/zes/grh/widget/weather/WeatherClient.kt")
        assertTrue("2 MB cap constant kept", weatherClient.contains("2 * 1024 * 1024"))
        assertTrue("decompressed bounded reader kept", weatherClient.contains("readWeatherBody("))
        assertTrue("redirects disabled", weatherClient.contains("connection.instanceFollowRedirects = false"))
        assertTrue("HTTPS-only transport", weatherClient.contains("address.protocol == \"https\""))
        assertTrue("JMA URLs gated by official endpoint check", weatherClient.contains("JmaEndpoints.isOfficial(url)"))
    }

    // ---------------------------------------------------------------- attribution / locales

    private val allLocales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private val requiredKeys = listOf(
        "attribution", "verbatim", "source_title", "about", "forecast_heading", "overview_heading",
        "pop_heading", "observation_heading", "issued", "observation_temp", "title", "blocked",
        "switch", "change_location", "japan_only", "required", "rate_limited"
    )

    private fun localeStrings(locale: String): Map<String, String> {
        val file = locate("src/main/res/$locale/garaho_weather_jma.xml")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(InputSource(file.inputStream()))
        val nodes = doc.getElementsByTagName("string")
        val out = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
            out[name] = node.textContent ?: ""
        }
        return out
    }

    @Test fun mandatoryAttributionAndAllLabelsExistInAll14Locales() {
        assertEquals(14, allLocales.size)
        val base = localeStrings("values")
        for (locale in allLocales) {
            val values = localeStrings(locale)
            for (key in requiredKeys) {
                val name = "garaho_wx_jma_$key"
                assertTrue("$locale must define $name", values[name]?.isNotBlank() == true)
            }
            assertEquals("the official Japanese source credit is verbatim in every locale",
                JmaAttribution.CREDIT, values["garaho_wx_jma_attribution"])
            assertTrue("credit names the JMA homepage", values["garaho_wx_jma_attribution"]!!.contains("気象庁ホームページ"))
            assertTrue("credit includes the official URL", values["garaho_wx_jma_attribution"]!!.contains("https://www.jma.go.jp/"))
            assertTrue("$locale must state verbatim relay", values["garaho_wx_jma_verbatim"]!!.contains("JMA") ||
                values["garaho_wx_jma_verbatim"] != base["garaho_wx_jma_verbatim"])
            val formats = { text: String -> Regex("%[0-9]+\\$[sd]").findAll(text).map { it.value }.sorted().toList() }
            assertEquals("format specifier parity for $locale", formats(base["garaho_wx_jma_rate_limited"]!!),
                formats(values["garaho_wx_jma_rate_limited"]!!))
        }
        assertEquals("出典：気象庁ホームページ (https://www.jma.go.jp/)", JmaAttribution.CREDIT)
        assertEquals("https://www.jma.go.jp/", JmaAttribution.SITE)
        assertEquals("出典：気象庁ホームページ (https://www.jma.go.jp/)", JmaAttribution.CREDIT)

        // Source contract: the detail page always shows the credit + verbatim statement for
        // JMA, renders the official overview verbatim and keeps metadata in tabular figures.
        val detail = source("src/main/java/zes/grh/garaho/DetailPages.kt")
        val weatherDetail = detail.substring(detail.indexOf("fun showWeatherDetail("))
        assertTrue(weatherDetail.contains("Source.JMA -> R.string.garaho_wx_jma_attribution"))
        assertTrue(weatherDetail.contains("R.string.garaho_wx_jma_verbatim"))
        assertTrue(weatherDetail.contains("R.string.garaho_wx_jma_overview_heading"))
        assertTrue(weatherDetail.contains("jma.overviewText"))
        assertTrue(weatherDetail.contains("JmaBulletinText.metadata(jma)"))
        assertTrue(weatherDetail.contains("tabular = true"))
        assertTrue(weatherDetail.contains("R.string.garaho_wx_jma_observation_heading"))
        assertTrue(weatherDetail.contains("JmaBulletinText.observationRows("))
        // Editor: JMA switch notice + attribution hints exist; Weather: route notice exists.
        val editor = source("src/main/java/zes/grh/widget/weather/WeatherEditor.kt")
        assertTrue(editor.contains("R.string.garaho_wx_jma_blocked"))
        assertTrue(editor.contains("R.string.garaho_wx_jma_switch"))
        assertTrue(editor.contains("R.string.garaho_wx_jma_attribution"))
        assertTrue(editor.contains("JmaPolicy.route(query)"))
        val weather = source("src/main/java/zes/grh/widget/weather/Weather.kt")
        assertTrue(weather.contains("JmaPolicy.route(query)"))
        assertTrue(weather.contains("R.string.garaho_wx_jma_required"))
        // About/source notice: reader + licence asset.
        val about = source("src/main/java/zes/grh/ui/settings/KeypadAboutReader.kt")
        assertTrue(about.contains("R.string.garaho_wx_jma_about"))
        assertTrue(about.contains("R.string.garaho_wx_jma_attribution"))
        assertTrue(about.contains("R.string.garaho_wx_jma_verbatim"))
        val license = source("src/main/assets/licenses/WEATHER-SOURCES.txt")
        assertTrue(license.contains(JmaAttribution.CREDIT))
        assertTrue(license.contains("relayed verbatim, without modification"))
        assertTrue(license.contains("JMA only"))
    }

    @Test fun bulletinTextHelperNeverRewritesOfficialValues() {
        val f = fixture()
        val client = WeatherClient { url, _ -> f.transport.get(url, mapOf()) }
        val report = client.fetch(f.query)
        val jma = requireNotNull(report.jma)
        assertEquals("札幌管区気象台  ·  ${f.today}T11:00:00+09:00", JmaBulletinText.metadata(jma))
        assertEquals("気象庁  ·  ${f.today}T10:35:00+09:00  ·  東京都", JmaBulletinText.overviewMetadata(jma))
        val rows = JmaBulletinText.weatherRows(jma)
        val md = f.today.substring(5).replace('-', '/')
        assertEquals("$md 11:00", rows[0].label)
        assertEquals("晴れ  ·  南西の風　やや強く", rows[0].text)
        assertEquals("くもり　所により　雨  ·  西の風", rows[2].text)
        val pops = JmaBulletinText.popRows(jma)
        assertEquals(listOf("0%", "10%", "—", "20%", "30%", "40%"), pops.map { it.text })
        val obs = JmaBulletinText.observationRows(requireNotNull(jma.observation), JmaBulletinText.ObservationLabels(
            temperature = "Temp", humidity = "Hum", wind = "Wind", high = "High", low = "Low"
        ))
        val joined = obs.joinToString("\n") { it.text }
        assertTrue(joined.contains("東京 (44132)"))
        assertTrue(joined.contains("${f.today}T20:00:00+09:00"))
        assertTrue(joined.contains("Temp 6.2°C"))
        assertTrue(joined.contains("Hum 89%"))
        assertTrue(joined.contains("Wind 3.0 m/s"))
        assertTrue(joined.contains("High 11.0°C"))
        assertTrue(joined.contains("Low -0.8°C"))
        assertFalse("missing helper values never become zero", joined.contains("0°C  ·  Hum"))
    }

    // ---------------------------------------------------------------- F6 gate: gap / cooldown / backoff / manual bypass

    private class FakeNetworkFailure : IOException("fake network failure")

    private fun openQuery() = Query(Source.OPEN, paris, "", "en", "", "", "", "", listOf("$.temp"))

    private val openPayload = """{"current":{"temperature_2m":12.0,"weather_code":0,"is_day":1},
        "daily":{"time":["2099-01-01","2099-01-02"],"temperature_2m_max":[13,14],
        "temperature_2m_min":[4,5],"weather_code":[0,1]}}"""

    @Test fun minGapBlocksRapidRepeatAndAllowsAfterTheGap() {
        var now = 1_000_000L
        val gate = WeatherRequestGate(minGapMs = 1_000L, baseCooldownMs = 2_000L, clock = { now })
        var calls = 0
        val client = WeatherClient(gate = gate) { _, _ -> calls++; openPayload }
        val q = openQuery()
        client.fetch(q)
        assertEquals(1, calls)
        val blocked = fails<WeatherThrottledException>("min gap") { client.fetch(q) }
        assertEquals(1_000L, blocked.waitMs)
        now += 999L
        assertEquals(1L, fails<WeatherThrottledException>("min gap edge") { client.fetch(q) }.waitMs)
        now += 1L
        client.fetch(q)
        assertEquals(2, calls)
    }

    @Test fun failuresEnterExponentialCooldownAndSuccessClearsIt() {
        var now = 0L
        val gate = WeatherRequestGate(minGapMs = 0L, baseCooldownMs = 2_000L, maxCooldownMs = 8_000L, clock = { now })
        var calls = 0
        var fail = true
        val client = WeatherClient(gate = gate) { _, _ ->
            calls++
            if (fail) throw FakeNetworkFailure()
            openPayload
        }
        val q = openQuery()
        fails<FakeNetworkFailure>("first failure") { client.fetch(q) }
        assertEquals(2_000L, gate.waitMs("OPEN"))
        assertEquals(1L, now.let { now = 1_999L; gate.waitMs("OPEN") })
        assertEquals(1L, fails<WeatherThrottledException>("cooldown") { client.fetch(q) }.waitMs)
        assertEquals("blocked attempt must not reach transport", 1, calls)
        now = 2_000L
        fails<FakeNetworkFailure>("second failure") { client.fetch(q) }
        assertEquals(4_000L, gate.waitMs("OPEN"))
        now = 5_999L
        assertEquals(1L, gate.waitMs("OPEN"))
        now = 6_000L
        fails<FakeNetworkFailure>("third failure") { client.fetch(q) }
        assertEquals(8_000L, gate.waitMs("OPEN"))
        now = 13_999L
        assertEquals(1L, gate.waitMs("OPEN"))
        now = 14_000L
        fail = false
        client.fetch(q)
        assertEquals(0L, gate.waitMs("OPEN"))
        assertEquals(4, calls)
        // A success resets the failure count: the next failure starts at the base cooldown.
        fail = true
        fails<FakeNetworkFailure>("after reset") { client.fetch(q) }
        assertEquals(2_000L, gate.waitMs("OPEN"))
    }

    @Test fun explicitManualRetryBypassesCooldownOnceWithoutDisablingTheGate() {
        var now = 5_000L
        val gate = WeatherRequestGate(minGapMs = 1_000L, baseCooldownMs = 5_000L, clock = { now })
        var calls = 0
        var fail = true
        val client = WeatherClient(gate = gate) { _, _ ->
            calls++
            if (fail) throw FakeNetworkFailure()
            openPayload
        }
        val q = openQuery()
        fails<FakeNetworkFailure>("initial failure") { client.fetch(q) }
        assertEquals(5_000L, gate.waitMs("OPEN"))
        fails<WeatherThrottledException>("automatic retry is held") { client.fetch(q) }
        assertEquals(1, calls)
        // The editor's Test/retry passes manual=true: one immediate attempt, even in cooldown.
        fail = false
        val report = client.fetch(q, manual = true)
        assertEquals(12, report.temp)
        assertEquals(2, calls)
        // Success clears the failure cooldown, but the min gap still applies afterwards.
        assertEquals(1_000L, gate.waitMs("OPEN"))
        fails<WeatherThrottledException>("min gap after manual success") { client.fetch(q) }
        now += 1_000L
        client.fetch(q)
        assertEquals(3, calls)
    }

    @Test fun climateGateStateIsPersistedThroughTheWeatherCacheStore() {
        val prefs = FakePrefs()
        var now = 0L
        val firstGate = WeatherRequestGate(minGapMs = 500L, load = { prefs.getString("gate.$it", null) },
            save = { key, value -> prefs.edit().putString("gate.$key", value).apply() }, clock = { now })
        var calls = 0
        val first = WeatherClient(cachePrefs = prefs, gate = firstGate) { _, _ -> calls++; openPayload }
        val q = openQuery()
        first.fetch(q)
        // A new client (next app session) reads the persisted state: the min gap still holds.
        val secondGate = WeatherRequestGate(minGapMs = 500L, load = { prefs.getString("gate.$it", null) },
            save = { key, value -> prefs.edit().putString("gate.$key", value).apply() }, clock = { now })
        val second = WeatherClient(cachePrefs = prefs, gate = secondGate) { _, _ -> calls++; openPayload }
        val blocked = fails<WeatherThrottledException>("persisted gap") { second.fetch(q) }
        assertEquals(500L, blocked.waitMs)
        now += 500L
        second.fetch(q)
        assertEquals(2, calls)
    }

    @Test fun twoMegabyteResponseCapHoldsForFakeTransportAndBoundedReader() {
        assertEquals(2 * 1024 * 1024, WEATHER_RESPONSE_LIMIT_BYTES)
        val oversized = "x".repeat(WEATHER_RESPONSE_LIMIT_BYTES + 1)
        val client = WeatherClient(gate = WeatherRequestGate(minGapMs = 0L)) { _, _ -> oversized }
        fails<WeatherResponseTooLargeException>("oversized transport body") { client.fetch(openQuery()) }

        val exact = ByteArray(WEATHER_RESPONSE_LIMIT_BYTES) { 'a'.code.toByte() }
        assertEquals(WEATHER_RESPONSE_LIMIT_BYTES, readWeatherBody(ByteArrayInputStream(exact)).length)
        fails<WeatherResponseTooLargeException>("reader cap") {
            readWeatherBody(ByteArrayInputStream(exact + 'b'.code.toByte()))
        }
        assertEquals("abc", readWeatherBody(ByteArrayInputStream("abc".toByteArray()), 3))
        fails<WeatherResponseTooLargeException>("small reader cap") {
            readWeatherBody(ByteArrayInputStream("abcd".toByteArray()), 3)
        }
    }

    // ---------------------------------------------------------------- area table source

    @Test fun areaPickerUsesOfficialAreaJsonAndFallsBackToTheBundledOfficialTable() {
        val urls = mutableListOf<String>()
        val online = WeatherClient { url, _ ->
            urls += url
            """{"offices":{"130000":{"name":"東京都","enName":"Tokyo"},"270000":{"name":"大阪府","enName":"Osaka"}}}"""
        }
        val areas = online.regions("en")
        assertEquals(listOf("130000" to "Tokyo", "270000" to "Osaka"), areas)
        assertEquals(JmaEndpoints.AREA_TABLE, urls.single())

        val offline = WeatherClient { url, _ -> urls += url; throw IOException("offline") }
        val fallback = offline.regions("en")
        assertEquals("the official 58-office table is bundled for offline selection", 58, fallback.size)
        assertTrue(fallback.any { it.first == "130000" && it.second == "Tokyo" })
        assertTrue(fallback.any { it.first == "474000" && it.second == "Yaeyama" })
        assertTrue(JmaAreas.offices.all { office -> fallback.any { it.first == office.code } })
    }

    // ---------------------------------------------------------------- Backup round-trip

    private class FakePrefs : SharedPreferences {
        val values = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removed = linkedSetOf<String>()
            private var cleared = false
            private fun set(key: String, value: Any?): SharedPreferences.Editor { pending[key] = value; return this }
            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor { pending.remove(key); removed.add(key); return this }
            override fun clear(): SharedPreferences.Editor { pending.clear(); removed.clear(); cleared = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test fun backupRoundTripPreservesJmaAreaProviderAndCountry() {
        val locationLeaves = listOf(
            "widgets.weatherLocation/wp:name", "widgets.weatherLocation/wp:lat",
            "widgets.weatherLocation/wp:lon", "widgets.weatherLocation/wp:zone",
            "widgets.weatherLocation/wp:region", "widgets.weatherLocation/wp:country"
        )
        val selected = setOf("widgets.weatherSource", "widgets.weatherApi/wp:active") + locationLeaves
        for (leaf in selected) {
            assertTrue("BackupCatalog must own $leaf", BackupCatalog.leaves.containsKey(leaf))
        }
        val root = Files.createTempDirectory("vhl-jma-backup-").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val prefs = FakePrefs()
            val privatePrefs = FakePrefs()
            prefs.edit().putInt("weather.source", 1)
                .putInt("weather.interval", 60).commit()
            privatePrefs.edit()
                .putString("active", "JMA")
                .putString("name", "東京地方")
                .putString("lat", "35.6895")
                .putString("lon", "139.7619")
                .putString("zone", "Asia/Tokyo")
                .putString("region", "130000")
                .putString("country", "JP")
                .commit()
            val archive = File(root, "jma.vhlbackup")
            archive.outputStream().use { BackupArchive.exportLocal(prefs, privatePrefs, selected, it, filesDir) }

            val restored = FakePrefs()
            val restoredPrivate = FakePrefs()
            BackupArchive.restoreLocal(archive, restored, restoredPrivate, selected, filesDir)

            assertEquals("JMA provider survives", 1, restored.getInt("weather.source", -1))
            assertEquals("JMA active marker survives", "JMA", restoredPrivate.getString("active", null))
            assertEquals("JMA forecast area survives", "130000", restoredPrivate.getString("region", null))
            assertEquals("resolved location name survives", "東京地方", restoredPrivate.getString("name", null))
            assertEquals("latitude survives", "35.6895", restoredPrivate.getString("lat", null))
            assertEquals("longitude survives", "139.7619", restoredPrivate.getString("lon", null))
            assertEquals("timezone survives", "Asia/Tokyo", restoredPrivate.getString("zone", null))
            assertEquals("country hint survives", "JP", restoredPrivate.getString("country", null))
            // The restored configuration is still a valid JMA Japan route.
            val place = Place("東京地方", 35.6895, 139.7619, "Asia/Tokyo", country = "JP")
            assertEquals(JmaPolicy.Route.ALLOWED,
                JmaPolicy.route(Query(Source.JMA, place, "130000", "en", "", "", "", "", emptyList())))
        } finally {
            root.deleteRecursively()
        }
    }
}
