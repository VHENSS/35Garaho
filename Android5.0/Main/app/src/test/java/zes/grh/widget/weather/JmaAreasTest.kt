package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JmaAreasTest {
    private fun code(lat: Double, lon: Double) = JmaAreas.nearest(lat, lon)?.code

    @Test
    fun catalogueContainsAllOfficesOnce() {
        val offices = JmaAreas.offices
        assertEquals(58, offices.size)
        assertEquals(58, offices.map { it.code }.toSet().size)
        for (office in offices) {
            assertTrue(office.code, office.code.matches(Regex("[0-9]{6}")))
            assertTrue(office.code, office.name.isNotBlank())
            assertTrue(office.code, office.enName.isNotBlank())
            assertTrue("${office.code} needs anchors", office.anchors.isNotEmpty())
            assertNotNull(JmaAreas.area(office.code))
            for ((lat, lon) in office.anchors) {
                assertTrue(lat in 20.0..46.0)
                assertTrue(lon in 122.0..154.0)
            }
        }
        assertNull(JmaAreas.area("000000"))
        // A representative sample of the official names in both languages.
        assertEquals("東京都", JmaAreas.area("130000")?.name)
        assertEquals("Tokyo", JmaAreas.area("130000")?.enName)
        assertEquals("宗谷地方", JmaAreas.area("011000")?.name)
        assertEquals("Soya", JmaAreas.area("011000")?.enName)
        assertEquals("鹿児島県（奄美地方除く）", JmaAreas.area("460100")?.name)
        assertEquals("八重山地方", JmaAreas.area("474000")?.name)
    }

    @Test
    fun everyAnchorMapsBackToItsOwnOffice() {
        for (office in JmaAreas.offices) {
            for ((lat, lon) in office.anchors) {
                assertEquals(
                    "anchor $lat,$lon of ${office.code} ${office.name}",
                    office.code, JmaAreas.nearest(lat, lon)?.code
                )
            }
        }
    }

    @Test
    fun representativeCitiesPickTheirNearestOffice() {
        val cases = listOf(
            Triple("Tokyo", 35.6895 to 139.7619, "130000"),
            Triple("Shinjuku", 35.6938 to 139.7036, "130000"),
            Triple("Hachioji", 35.6662 to 139.3157, "130000"),
            Triple("Machida", 35.5483 to 139.4386, "130000"),
            Triple("Chiba", 35.6074 to 140.1065, "120000"),
            Triple("Kashiwa", 35.8676 to 139.9758, "120000"),
            Triple("Kisarazu", 35.3814 to 139.9168, "120000"),
            Triple("Choshi", 35.7348 to 140.8266, "120000"),
            Triple("Saitama", 35.8617 to 139.6455, "110000"),
            Triple("Kawagoe", 35.9251 to 139.4858, "110000"),
            Triple("Kumagaya", 36.1474 to 139.3886, "110000"),
            Triple("Yokohama", 35.4437 to 139.6380, "140000"),
            Triple("Kawasaki", 35.5308 to 139.7029, "140000"),
            Triple("Sapporo", 43.0618 to 141.3545, "016000"),
            Triple("Asahikawa", 43.7706 to 142.3650, "012000"),
            Triple("Hakodate", 41.7687 to 140.7288, "017000"),
            Triple("Obihiro", 42.9232 to 143.1973, "014030"),
            Triple("Kushiro", 42.9850 to 144.3818, "014100"),
            Triple("Muroran", 42.3154 to 140.9738, "015000"),
            Triple("Wakkanai", 45.4154 to 141.6731, "011000"),
            Triple("Abashiri", 44.0202 to 144.2736, "013000"),
            Triple("Sendai", 38.2682 to 140.8694, "040000"),
            Triple("Aomori", 40.8222 to 140.7474, "020000"),
            Triple("Morioka", 39.7036 to 141.1527, "030000"),
            Triple("Mito", 36.3418 to 140.4468, "080000"),
            Triple("Utsunomiya", 36.5551 to 139.8828, "090000"),
            Triple("Maebashi", 36.3895 to 139.0634, "100000"),
            Triple("Nagoya", 35.1815 to 136.9066, "230000"),
            Triple("Gifu", 35.4233 to 136.7606, "210000"),
            Triple("Shizuoka", 34.9756 to 138.3828, "220000"),
            Triple("Kyoto", 35.0116 to 135.7681, "260000"),
            Triple("Osaka", 34.6937 to 135.5023, "270000"),
            Triple("Kobe", 34.6901 to 135.1955, "280000"),
            Triple("Hiroshima", 34.3853 to 132.4553, "340000"),
            Triple("Yamaguchi", 34.1785 to 131.4738, "350000"),
            Triple("Shimonoseki", 33.9578 to 130.9416, "350000"),
            Triple("Kitakyushu", 33.8833 to 130.8753, "400000"),
            Triple("Fukuoka", 33.5903 to 130.4017, "400000"),
            Triple("Nagasaki", 32.7447 to 129.8737, "420000"),
            Triple("Kagoshima", 31.5966 to 130.5571, "460100"),
            Triple("Amami", 28.3774 to 129.4938, "460040"),
            Triple("Naha", 26.2124 to 127.6809, "471000"),
            Triple("Minamidaito", 25.8289 to 131.2323, "472000"),
            Triple("Miyakojima", 24.7933 to 125.2811, "473000"),
            Triple("Ishigaki", 24.3374 to 124.1570, "474000")
        )
        for ((name, point, expected) in cases) {
            assertEquals(name, expected, code(point.first, point.second))
        }
    }

    @Test
    fun prefectureHintResolvesBorderAndIslandCases() {
        // The prefecture reported by the Geocoder narrows the pool, so border cities
        // that sit close to another office's anchor still land in their own area.
        assertEquals("120000", JmaAreas.resolve(35.6074, 140.1065,
            JmaAreas.Reverse("千葉県", null, null, "JP"))?.code)
        assertEquals("110000", JmaAreas.resolve(35.8617, 139.6455,
            JmaAreas.Reverse("埼玉県", null, null, "JP"))?.code)
        assertEquals("350000", JmaAreas.resolve(33.9578, 130.9416,
            JmaAreas.Reverse("山口県", null, null, "JP"))?.code)
        assertEquals("400000", JmaAreas.resolve(33.8833, 130.8753,
            JmaAreas.Reverse("福岡県", null, null, "JP"))?.code)
        assertEquals("130000", JmaAreas.resolve(35.6895, 139.7619,
            JmaAreas.Reverse("Tokyo Metropolis", null, null, "JP"))?.code)
        assertEquals("120000", JmaAreas.resolve(35.6074, 140.1065,
            JmaAreas.Reverse("Chiba", null, null, "JP"))?.code)
        assertEquals("016000", JmaAreas.resolve(43.0618, 141.3545,
            JmaAreas.Reverse("Hokkaido", null, null, "JP"))?.code)
        assertEquals("012000", JmaAreas.resolve(43.7706, 142.3650,
            JmaAreas.Reverse("北海道", null, null, "JP"))?.code)
        assertEquals("017000", JmaAreas.resolve(41.7687, 140.7288,
            JmaAreas.Reverse("北海道", null, null, "JP"))?.code)
        assertEquals("460040", JmaAreas.resolve(28.3774, 129.4938,
            JmaAreas.Reverse("鹿児島県", null, null, "JP"))?.code)
        assertEquals("460100", JmaAreas.resolve(31.5966, 130.5571,
            JmaAreas.Reverse("Kagoshima", null, null, "JP"))?.code)
        assertEquals("471000", JmaAreas.resolve(26.2124, 127.6809,
            JmaAreas.Reverse("沖縄県", null, null, "JP"))?.code)
        assertEquals("474000", JmaAreas.resolve(24.3374, 124.1570,
            JmaAreas.Reverse("Okinawa", null, null, "JP"))?.code)
        // A local string in adminArea also works when the country is not reported.
        assertEquals("120000", JmaAreas.resolve(35.6074, 140.1065,
            JmaAreas.Reverse(null, "千葉県", "千葉市", null))?.code)
    }

    @Test
    fun foreignOrInvalidLocationsAreRejected() {
        assertNull(JmaAreas.resolve(48.8566, 2.3522,
            JmaAreas.Reverse("Île-de-France", null, "Paris", "FR")))
        assertNull(JmaAreas.resolve(40.7128, -74.0060, null))
        assertNull(JmaAreas.resolve(Double.NaN, 139.76, null))
        assertNull(JmaAreas.resolve(95.0, 139.76, null))
        assertNull(JmaAreas.resolve(35.68, 181.0, null))
        // Within Japan without reverse geocoding: nearest-anchor fallback still works.
        assertEquals("130000", JmaAreas.resolve(35.6895, 139.7619, null)?.code)
        assertEquals("016000", JmaAreas.resolve(43.0618, 141.3545, null)?.code)
        assertEquals("474000", JmaAreas.resolve(24.3374, 124.1570, null)?.code)
        // A country-inconsistent admin area must not override a non-JP country.
        assertNull(JmaAreas.resolve(35.6074, 140.1065,
            JmaAreas.Reverse("Chiba", null, null, "US")))
    }

    @Test
    fun labelsIncludeNameAndCodeInEnglishAndJapanese() {
        assertEquals("Tokyo  ·  130000", JmaAreas.label("130000", "en"))
        assertEquals("東京都  ·  130000", JmaAreas.label("130000", "ja"))
        assertEquals("東京都  ·  130000", JmaAreas.label("130000", "zh"))
        assertEquals("東京都  ·  130000", JmaAreas.label("130000", "ko"))
        assertEquals("Soya  ·  011000", JmaAreas.label("011000", "en"))
        assertNull(JmaAreas.label("000000", "en"))
    }
}
