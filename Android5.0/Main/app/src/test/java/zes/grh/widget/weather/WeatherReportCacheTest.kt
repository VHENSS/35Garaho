package zes.grh.widget.weather

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cache compatibility for the enhanced weather report. Old builds wrote only city/temp/sky/
 * high/low/humid/feels/days/desc; those payloads must decode with null precipitation probability
 * and wind speed (no invented 0), and new payloads must round-trip including real zeros.
 */
class WeatherReportCacheTest {
    @Test fun oldCacheWithoutEnhancedFieldsDecodesWithNulls() {
        val old = """{"city":"Tokyo","temp":24,"sky":"PARTLY","high":26,"low":18,"humid":60,"feels":22,
            "days":[{"date":"2026-12-28","sky":"RAIN","high":20,"low":12}],"desc":""}"""
        val report = Report.decode(old)
        assertEquals(
            Report("Tokyo", 24, Sky.PARTLY, 26, 18, 60, 22,
                listOf(Day("2026-12-28", Sky.RAIN, 20, 12)), ""),
            report
        )
        assertNull(report.precipProbability)
        assertNull(report.windSpeed)
        assertNull(report.days.single().precipProbability)
        assertNull(report.days.single().windSpeed)
        // Encoding an old-shaped report omits the optional keys, so old builds can still read it.
        val encoded = report.encode()
        assertFalse(encoded.contains("precip"))
        assertFalse(encoded.contains("wind"))
        assertEquals(report, Report.decode(encoded))
    }

    @Test fun enhancedFieldsSurviveEncodeDecodeIncludingRealZeros() {
        val report = Report(
            "Tokyo", 24, Sky.RAIN, 26, 18, 60, 22,
            listOf(
                Day("2026-12-28", Sky.RAIN, 20, 12, precipProbability = 0, windSpeed = 0),
                Day("2026-12-29", Sky.SUN, 22, 10, precipProbability = 40, windSpeed = 12)
            ),
            "Rain",
            precipProbability = 0, windSpeed = 0
        )
        val json = report.encode()
        val root = JSONObject(json)
        assertEquals(0, root.getInt("precip"))
        assertEquals(0, root.getInt("wind"))
        assertEquals(0, root.getJSONArray("days").getJSONObject(0).getInt("precip"))
        assertEquals(0, root.getJSONArray("days").getJSONObject(0).getInt("wind"))
        assertEquals(report, Report.decode(json))

        val partial = Report(
            "Tokyo", 24, Sky.CLOUD, 26, 18, 60, 22,
            listOf(Day("2026-12-28", Sky.RAIN, 20, 12, precipProbability = 75)),
            "", precipProbability = 75
        )
        assertEquals(partial, Report.decode(partial.encode()))
        assertNull(Report.decode(partial.encode()).windSpeed)
        assertNull(Report.decode(partial.encode()).days.single().windSpeed)
    }

    @Test fun outOfRangeStoredValuesAreDroppedNotDisplayed() {
        val corrupt = """{"city":"Tokyo","temp":24,"sky":"RAIN","high":26,"low":18,"humid":60,"feels":22,
            "days":[{"date":"2026-12-28","sky":"RAIN","high":20,"low":12,"precip":150,"wind":-3}],
            "desc":"","precip":101,"wind":-1}"""
        val report = Report.decode(corrupt)
        assertNull(report.precipProbability)
        assertNull(report.windSpeed)
        assertNull(report.days.single().precipProbability)
        assertNull(report.days.single().windSpeed)
        // Reading a corrupt cache still keeps the core forecast intact.
        assertEquals(24, report.temp)
        assertEquals(20, report.days.single().high)
    }

    @Test fun unknownFutureCacheFieldsAreIgnored() {
        val future = """{"city":"Tokyo","temp":24,"sky":"SUN","high":26,"low":18,"humid":60,"feels":22,
            "days":[{"date":"2026-12-28","sky":"SUN","high":20,"low":12,"precip":40,"wind":12,"uv":7}],
            "desc":"","precip":40,"wind":12,"gust":55}"""
        val report = Report.decode(future)
        assertEquals(40, report.precipProbability)
        assertEquals(12, report.windSpeed)
        assertEquals(40, report.days.single().precipProbability)
        assertEquals(12, report.days.single().windSpeed)
        assertTrue(report.description.isEmpty())
    }
}
