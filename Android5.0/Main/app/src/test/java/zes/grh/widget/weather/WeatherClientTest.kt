package zes.grh.widget.weather

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class WeatherClientTest {
    // Non-Japan fixture so the global providers stay routable; JMA tests use the office code.
    private val place = Place("A & B", 48.8566, 2.3522, "Europe/Paris")
    private fun draft(
        source: Source,
        paths: List<String> = listOf("$.temp", "$.condition", "$.high", "$.low", "$.humidity")
    ) = Query(source, place, if (source == Source.JMA) "130000" else "", "en", "", "", "", "", paths)

    @Test fun jsonPath() {
        val obj = JSONObject("""{"now":{"a.b":[null, {"temp":10.4}, {"temp":9, "humidity":59}]}}""")
        assertEquals(9, JsonField.select(obj, "$.now['a.b'][-1].temp"))
        assertEquals(9, JsonField.select(obj, "$[\"now\"][\"a.b\"][2].temp"))
        assertEquals(10, JsonField.select(obj, "$.now['a.b'][*].temp").numeric())
        assertEquals(59, JsonField.select(obj, "$..humidity"))
        assertNull(JsonField.select(obj, "$.missing"))
        assertTrue(runCatching { JsonField.select(obj, "$.now[") }.isFailure)
        assertTrue(runCatching { JsonField.parse("{}", "X", draft(Source.CUSTOM).paths) }.isFailure)
    }

    @Test fun customUrlEncodingAndRoundTrip() {
        val engine = WeatherClient { uri, headers ->
            assertTrue(uri.endsWith("/A%20%26%20B/48.8566/2.3522?q=%2F%26"))
            assertEquals("Bearer /&", headers["Authorization"])
            """{"temp":"12.6","humidity":"57%","condition":"95","high":14,"low":4}"""
        }
        val report = engine.fetch(draft(Source.CUSTOM).copy(key = "/&",
            url = "https://example.org/{city}/{lat}/{lon}?q={key}", headers = "Authorization: Bearer {key}"))
        assertEquals(Report("A & B", 13, Sky.STORM, 14, 4, 57), report)
        assertEquals(report, Report.decode(report.encode()))
    }

    @Test fun weatherCodesAndNight() {
        assertEquals(Sky.MOON, Sky.wmo(0, false))
        assertEquals(Sky.PARTLY_NIGHT, Sky.symbol("partlycloudy_night"))
        assertEquals(Sky.SLEET, Sky.wmo(67))
        assertEquals(Sky.MIST, Sky.wmo(45))
        assertEquals(Sky.SNOW, Sky.wmo(75))
        assertEquals(Sky.UNKNOWN, Sky.wmo(500))
        assertEquals(Sky.PARTLY, Sky.jma(101))
        assertEquals(Sky.RAIN, Sky.jma(300))
        assertEquals(Sky.SNOW, Sky.jma(400))
    }

    @Test fun openForecast() {
        val client = WeatherClient { _, _ ->
            """{"current":{"temperature_2m":-4.4,"weather_code":0,"is_day":0,"relative_humidity_2m":66},
               "daily":{"time":["2026-01-01","2026-01-02"],"temperature_2m_max":[1,2],"temperature_2m_min":[-5,-6],
               "weather_code":[0,2]}}"""
        }
        val data = client.fetch(draft(Source.OPEN))
        assertEquals(Sky.MOON, data.sky)
        assertEquals(-4, data.temp)
        assertEquals(66, data.humidity)
        assertEquals(Day("2026-01-02", Sky.PARTLY, 2, -6), data.days.single())
        assertNull("a payload without precipitation_probability must not invent one", data.precipProbability)
        assertNull("a payload without wind must not invent one", data.windSpeed)
        assertNull(data.days.single().precipProbability)
        assertNull(data.days.single().windSpeed)
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun openForecastCarriesPrecipitationProbabilityAndWindInKmh() {
        val client = WeatherClient { url, _ ->
            assertTrue("wind unit must be pinned to km/h", "wind_speed_unit=kmh" in url)
            assertTrue("hourly precipitation probability requested", "hourly=precipitation_probability" in url)
            assertTrue("daily precipitation probability requested", "precipitation_probability_max" in url)
            assertTrue("daily wind requested", "wind_speed_10m_max" in url)
            """{"current":{"time":"2026-01-01T12:00","temperature_2m":10.4,"apparent_temperature":8.6,
                    "relative_humidity_2m":52,"weather_code":3,"is_day":1,"wind_speed_10m":18.6},
               "hourly":{"time":["2026-01-01T11:00","2026-01-01T12:00","2026-01-01T13:00"],
                    "precipitation_probability":[20,65,70]},
               "daily":{"time":["2026-01-01","2026-01-02","2026-01-03"],
                    "temperature_2m_max":[11.2,9.4,7.0],"temperature_2m_min":[3.1,1.2,-2.0],
                    "weather_code":[3,61,0],"precipitation_probability_max":[65,80,0],
                    "wind_speed_10m_max":[22.4,31.6,8.2]}}"""
        }
        val data = client.fetch(draft(Source.OPEN))
        assertEquals(65, data.precipProbability)
        assertEquals(19, data.windSpeed)
        assertEquals(11, data.high)
        assertEquals(3, data.low)
        assertEquals(Day("2026-01-02", Sky.DRIZZLE, 9, 1, 80, 32), data.days[0])
        // A real 0% / 8 km/h forecast day survives; it is not treated as missing.
        assertEquals(Day("2026-01-03", Sky.SUN, 7, -2, 0, 8), data.days[1])
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun openPrecipitationProbabilityNeedsAMatchingHourlySlot() {
        val client = WeatherClient { _, _ ->
            """{"current":{"time":"2026-01-01T12:00","temperature_2m":10.4,"weather_code":3,"is_day":1},
               "hourly":{"time":["2026-01-01T11:00"],"precipitation_probability":[20]},
               "daily":{"time":["2026-01-01","2026-01-02"],"temperature_2m_max":[11,9],
                    "temperature_2m_min":[3,1],"weather_code":[3,61]}}"""
        }
        val data = client.fetch(draft(Source.OPEN))
        assertNull("an hourly value from another hour must not be substituted", data.precipProbability)
        assertNull(data.days.single().precipProbability)
    }

    @Test fun openWeatherParsesCurrentWindAndDailyPopWind() {
        val client = WeatherClient { url, _ ->
            when {
                "/2.5/weather" in url -> """{"main":{"temp":12.4,"humidity":70,"feels_like":11.2,
                        "temp_max":14,"temp_min":5},"weather":[{"id":800,"icon":"01d"}],
                    "wind":{"speed":10.0},"timezone":0}"""
                "/2.5/forecast" in url -> """{"list":[
                    {"dt":4102455600,"main":{"temp":3.0},"weather":[{"id":501,"icon":"10d"}],
                        "pop":0.2,"wind":{"speed":2.0}},
                    {"dt":4102466400,"main":{"temp":1.0},"weather":[{"id":501,"icon":"10d"}],
                        "pop":0.9,"wind":{"speed":5.0}},
                    {"dt":4102531200,"main":{"temp":6.0},"weather":[{"id":800,"icon":"01d"}],
                        "pop":0.0,"wind":{"speed":1.0}},
                    {"dt":4102542000,"main":{"temp":4.0},"weather":[{"id":800,"icon":"01d"}],
                        "wind":{"speed":3.0}}]}"""
                else -> error("unexpected url $url")
            }
        }
        val data = client.fetch(draft(Source.OPEN_WEATHER).copy(key = "k"))
        // OpenWeather `units=metric` reports wind.speed in m/s: 10 m/s -> 36 km/h.
        assertEquals(36, data.windSpeed)
        assertNull("the 2.5 current endpoint has no precipitation probability", data.precipProbability)
        assertEquals(14, data.high)
        assertEquals(5, data.low)
        assertEquals(2, data.days.size)
        // Daily pop is the max of the 3-hour samples (0.2, 0.9 -> 90%); wind is the day's max.
        assertEquals(Day("2100-01-01", Sky.RAIN, 3, 1, 90, 18), data.days[0])
        // A real 0.0 pop is kept as 0%, and a sample without pop does not erase it.
        assertEquals(Day("2100-01-02", Sky.SUN, 6, 4, 0, 11), data.days[1])
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun qweatherParsesWindAndOptionalHourlyPrecipProbability() {
        val client = WeatherClient { url, _ ->
            when {
                "/v7/weather/now" in url ->
                    """{"now":{"temp":"15","icon":"101","humidity":"55","feelsLike":"14","windSpeed":"13"}}"""
                "/v7/weather/24h" in url ->
                    """{"hourly":[{"time":"2026-01-01T20:00+09:00","pop":"40"},
                        {"time":"2026-01-01T21:00+09:00","pop":"80"}]}"""
                "/v7/weather/7d" in url -> """{"daily":[
                    {"fxDate":"2026-01-02","iconDay":"100","tempMax":"18","tempMin":"8",
                        "windSpeedDay":"22","windSpeedNight":"9"},
                    {"fxDate":"2026-01-03","iconDay":"101","tempMax":"17","tempMin":"7",
                        "windSpeedDay":"18","windSpeedNight":"6"}]}"""
                else -> throw HttpStatus(404)
            }
        }
        val data = client.fetch(draft(Source.QWEATHER).copy(host = "example.org", key = "sample"))
        assertEquals(40, data.precipProbability)
        assertEquals(13, data.windSpeed)
        assertEquals("2026-01-03", data.days.single().date)
        assertEquals(18, data.days.single().windSpeed)
        assertNull("the QWeather daily forecast has no precipitation probability", data.days.single().precipProbability)
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun seniverseParsesWindFromCurrentAndDaily() {
        val client = WeatherClient { url, _ ->
            when {
                "/v3/weather/now" in url -> """{"results":[{"now":{"temperature":"18","code":"9",
                    "humidity":"60","feels_like":"17","wind_speed":"14.5"}}]}"""
                "/v3/weather/daily" in url -> """{"results":[{"daily":[
                    {"date":"2999-01-01","code_day":"0","high":"20","low":"10","wind_speed":"24"},
                    {"date":"2999-01-02","code_day":"1","high":"21","low":"11","wind_speed":"26"}]}]}"""
                else -> throw HttpStatus(404)
            }
        }
        val data = client.fetch(draft(Source.SENIVERSE).copy(key = "k"))
        assertEquals(15, data.windSpeed)
        assertNull(data.precipProbability)
        assertEquals(26, data.days.single().windSpeed)
        assertNull(data.days.single().precipProbability)
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun jmaParsesAmedasWindAndForecastPrecipitationProbability() {
        val zone = TimeZone.getTimeZone("Asia/Tokyo")
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
        val today = format.format(Date())
        val tomorrow = format.format(Date(System.currentTimeMillis() + 86_400_000L))
        val stamp = today.replace("-", "")
        val urls = mutableListOf<String>()
        val client = WeatherClient { url, _ ->
            urls += url
            when {
                "/forecast/data/forecast/" in url -> """[
                    {"publishingOffice":"気象庁","reportDatetime":"${today}T11:00:00+09:00","timeSeries":[
                    {"timeDefines":["${today}T11:00:00+09:00","${tomorrow}T00:00:00+09:00"],
                     "areas":[{"area":{"name":"東京地方","code":"130010"},
                        "weatherCodes":["100","101"],
                        "weathers":["晴れ","晴れ　時々　くもり"],
                        "winds":["南西の風","北の風"]}]},
                    {"timeDefines":["${today}T12:00:00+09:00","${today}T18:00:00+09:00","${tomorrow}T00:00:00+09:00",
                        "${tomorrow}T06:00:00+09:00","${tomorrow}T12:00:00+09:00","${tomorrow}T18:00:00+09:00"],
                     "areas":[{"pops":["10","20","30","40","50","60"]}]},
                    {"timeDefines":["${today}T09:00:00+09:00","${today}T00:00:00+09:00",
                        "${tomorrow}T00:00:00+09:00","${tomorrow}T09:00:00+09:00"],
                     "areas":[{"area":{"name":"東京","code":"44132"},"temps":["11","9","2","12"]}]}]},
                    {"publishingOffice":"気象庁","reportDatetime":"${today}T11:00:00+09:00","timeSeries":[
                    {"timeDefines":["${tomorrow}T00:00:00+09:00"],
                     "areas":[{"weatherCodes":["111"],"pops":[""],"reliabilities":[""]}]},
                    {"timeDefines":["${tomorrow}T00:00:00+09:00"],
                     "areas":[{"tempsMin":["3"],"tempsMax":["11"]}]}]}]"""
                "/forecast/data/overview_forecast/" in url ->
                    """{"publishingOffice":"気象庁","reportDatetime":"${today}T10:35:00+09:00",
                        "targetArea":"東京都","headlineText":"","text":"　東京地方は晴れています。"}"""
                "latest_time" in url -> "${today}T20:00:00+09:00"
                else -> {
                    assertEquals(true, url.endsWith("44132/${stamp}_18.json"))
                    """{"${stamp}200000":{"temp":[6.2,0],"humidity":[89,0],
                        "wind":[3.0,0],"maxTemp":[11,0],"minTemp":[4,0]}}"""
                }
            }
        }
        val data = client.fetch(draft(Source.JMA))
        // A multi-slot short-term pop series is never max-aggregated into a synthetic daily %.
        assertNull(data.precipProbability)
        // The raw AMeDAS wind (m/s) stays verbatim in the observation block; the tile summary
        // does not convert/round observation values.
        assertNull(data.windSpeed)
        val bulletin = requireNotNull(data.jma)
        assertEquals(listOf("10", "20", "30", "40", "50", "60"), bulletin.pops)
        assertEquals(listOf("晴れ", "晴れ　時々　くもり"), bulletin.weathers)
        assertEquals(listOf("南西の風", "北の風"), bulletin.winds)
        assertEquals("気象庁", bulletin.publishingOffice)
        assertEquals("${today}T11:00:00+09:00", bulletin.reportDatetime)
        assertEquals("　東京地方は晴れています。", bulletin.overviewText)
        assertEquals("${today}T10:35:00+09:00", bulletin.overviewReportDatetime)
        assertEquals("3.0", bulletin.observation?.wind)
        assertEquals("6.2", bulletin.observation?.temperature)
        assertEquals("東京地方", data.city)
        assertEquals("晴れ", data.description)
        assertEquals(11, data.high)
        assertEquals(9, data.low)
        assertEquals(6, data.temp)
        assertEquals(89, data.humidity)
        val day = data.days.single()
        assertEquals(tomorrow, day.date)
        assertEquals("晴れ　時々　くもり", day.weatherText)
        assertEquals("北の風", day.windText)
        assertEquals(12, day.high)
        assertEquals(2, day.low)
        // Tomorrow's weekly pop is blank, so the flat day value is missing (all official
        // short-term pop slots remain visible in the bulletin's own pop series).
        assertNull(day.precipProbability)
        assertNull("JMA does not publish a wind forecast", day.windSpeed)
        assertTrue("only official JMA HTTPS endpoints may be contacted", urls.isNotEmpty() &&
            urls.all { JmaEndpoints.isOfficial(it) })
        assertTrue(urls.any { "/overview_forecast/" in it })
        assertEquals(data, Report.decode(data.encode()))
    }

    @Test fun customParsesOptionalPrecipProbabilityAndKmhWind() {
        val client = WeatherClient(gate = WeatherRequestGate(minGapMs = 0)) { _, _ ->
            """{"temp":"12.6","condition":"95","high":14,"low":4,"humidity":"57%",
                "rain":35,"wind":"18 km/h"}"""
        }
        val paths = listOf("$.temp", "$.condition", "$.high", "$.low", "$.humidity", "$.rain", "$.wind")
        val data = client.fetch(draft(Source.CUSTOM, paths))
        assertEquals(13, data.temp)
        assertEquals(35, data.precipProbability)
        assertEquals(18, data.windSpeed)
        assertEquals(data, Report.decode(data.encode()))
        // A legacy 5-path custom configuration still parses and leaves the extras null.
        val legacy = client.fetch(draft(Source.CUSTOM))
        assertNull(legacy.precipProbability)
        assertNull(legacy.windSpeed)
    }

    @Test fun customRejectsOutOfRangeEnhancedValues() {
        val client = WeatherClient { _, _ ->
            """{"temp":12,"condition":"0","high":14,"low":4,"humidity":57,"rain":150,"wind":"-3 km/h"}"""
        }
        val paths = listOf("$.temp", "$.condition", "$.high", "$.low", "$.humidity", "$.rain", "$.wind")
        val data = client.fetch(draft(Source.CUSTOM, paths))
        assertNull(data.precipProbability)
        assertNull(data.windSpeed)
    }

    @Test fun observationsAndOutlook() {
        val client = WeatherClient { url, _ ->
            when {
                "/forecast/data/forecast/" in url -> """[{"publishingOffice":"気象庁",
                    "reportDatetime":"2026-12-22T17:00:00+09:00","timeSeries":[{"areas":[{"weatherCodes":["200"]}]},{},
                    {"areas":[{"area":{"name":"Tokyo","code":"44132"}}]}]},
                    {"timeSeries":[{"timeDefines":["2999-12-23"],"areas":[{"weatherCodes":["111"]}]},
                    {"areas":[{"tempsMax":["11"],"tempsMin":["3"]}]}]}]"""
                "/forecast/data/overview_forecast/" in url ->
                    """{"publishingOffice":"気象庁","reportDatetime":"2026-12-22T16:00:00+09:00",
                        "targetArea":"東京都","text":"overview"}"""
                "latest_time" in url -> "2026-12-22T22:10:00+09:00"
                else -> {
                    assertTrue(url.endsWith("44132/20261222_21.json"))
                    """{"20261222210000":{"temp":[6.5,0]},"20261222221000":{"temp":[6.2,0],"humidity":[89,0],"maxTemp":[11,1]}}"""
                }
            }
        }
        val data = client.fetch(draft(Source.JMA))
        assertEquals("Tokyo", data.city)
        assertEquals(6, data.temp)
        assertNull(data.high)
        assertEquals(89, data.humidity)
        assertEquals(11, data.days.single().high)
        assertNull("a fixture without pops must not invent a probability", data.precipProbability)
        assertNull("a fixture without wind must not invent a wind speed", data.windSpeed)
        assertNull(data.days.single().precipProbability)
        assertNull(data.days.single().weatherText)
        assertEquals("", data.jma?.observation?.maxTemperature)
        assertEquals("overview", data.jma?.overviewText)
    }

    @Test fun metNorwayStoredIdFallsBackToOpenMeteo() {
        // Old builds stored 0 OPEN, 1 JMA, 2 MET (removed), 3 QWEATHER, 4 OPEN_WEATHER,
        // 5 SENIVERSE, 6 CUSTOM. MET must resolve to Open-Meteo without throwing.
        assertEquals(6, Source.values().size)
        assertEquals(Source.OPEN, Source.fromStored(0))
        assertEquals(Source.JMA, Source.fromStored(1))
        assertEquals(Source.OPEN, Source.fromStored(2))
        assertEquals(Source.QWEATHER, Source.fromStored(3))
        assertEquals(Source.OPEN_WEATHER, Source.fromStored(4))
        assertEquals(Source.SENIVERSE, Source.fromStored(5))
        assertEquals(Source.CUSTOM, Source.fromStored(6))
        assertEquals(Source.OPEN, Source.fromStored(-1))
        assertEquals(Source.OPEN, Source.fromStored(99))
        // New writes store the explicit provider code, not the enum ordinal.
        assertEquals(0, Source.OPEN.code)
        assertEquals(1, Source.JMA.code)
        assertEquals(3, Source.QWEATHER.code)
        assertEquals(4, Source.OPEN_WEATHER.code)
        assertEquals(5, Source.SENIVERSE.code)
        assertEquals(6, Source.CUSTOM.code)
        assertTrue(Source.values().none { it.name == "MET" })
    }

    @Test fun keyTemplates() {
        val client = WeatherClient { url, headers ->
            when {
                "/v7/weather/now" in url -> {
                    assertEquals("sample", headers["X-QW-Api-Key"])
                    """{"now":{"temp":"15","icon":"101"}}"""
                }
                "/v7/weather/7d" in url -> """{"daily":[{"fxDate":"2025-01-02","iconDay":"100","tempMax":"18"}]}"""
                "/2.5/weather" in url -> """{"main":{"temp":12.4},"weather":[{"id":800,"icon":"01n"}]}"""
                "/v3/weather/now" in url -> """{"results":[{"now":{"temperature":"18","code":"9"}}]}"""
                else -> throw HttpStatus(403)
            }
        }
        fun response(src: Source) = client.fetch(draft(src).copy(host = "example.org", key = "sample"))
        assertEquals(18, response(Source.QWEATHER).high)
        assertEquals(Sky.MOON, response(Source.OPEN_WEATHER).sky)
        assertEquals(Sky.CLOUD, response(Source.SENIVERSE).sky)
    }

    // Opt-in only. A standard build never sends network requests from the tests.
    @Test fun livePublicEndpoints() {
        assumeTrue(System.getenv("ZES_WEATHER_LIVE") == "1")
        val client = WeatherClient()
        val failures = mutableListOf<String>()
        for (source in listOf(Source.OPEN, Source.JMA)) {
            runCatching {
                if (source == Source.OPEN) check(client.cities("Tokyo", "en").isNotEmpty())
                if (source == Source.JMA) check(client.regions("en").any { it.first == "130000" })
                val report = client.fetch(draft(source))
                check(report.temp != null && report.days.size >= 3)
                check(Report.decode(report.encode()) == report)
            }.onFailure {
                failures += "$source $it " + (it as? HttpStatus)?.code
            }
        }
        assertTrue(failures.joinToString(), failures.isEmpty())
    }
}
