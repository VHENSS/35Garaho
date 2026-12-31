package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 14-locale contract for the precipitation-probability and wind-speed labels plus the two
 * optional custom-JSONPath field names. `LocalizationParityTest` covers `<string>` keys; this
 * also guards the `wx_fields` options the Weather editor shows for Custom JSON.
 */
class WeatherLocalizationTest {
    private val allLocales = listOf(
        "values",
        "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko",
        "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private val resDir: File by lazy {
        listOf(File("app/src/main/res"), File("src/main/res")).firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private data class WeatherLocale(val strings: Map<String, String>, val arrays: Map<String, List<String>>)

    private fun parse(locale: String): WeatherLocale {
        val file = File(resDir, "$locale/weather.xml")
        assertTrue("Missing weather resources for $locale: $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = linkedMapOf<String, String>()
        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val node = stringNodes.item(i) as Element
            strings[node.getAttribute("name")] = node.textContent ?: ""
        }
        val arrays = linkedMapOf<String, List<String>>()
        val arrayNodes = doc.getElementsByTagName("string-array")
        for (i in 0 until arrayNodes.length) {
            val node = arrayNodes.item(i) as Element
            val items = node.getElementsByTagName("item")
            arrays[node.getAttribute("name")] = (0 until items.length).map { items.item(it).textContent ?: "" }
        }
        return WeatherLocale(strings, arrays)
    }

    @Test
    fun all14LocalesDefineThePrecipWindLabelsAndSevenCustomMappingFields() {
        assertEquals(14, allLocales.size)
        assertEquals(14, allLocales.toSet().size)
        for (locale in allLocales) {
            val data = parse(locale)
            for (key in listOf("wx_precip", "wx_wind", "wx_wind_unit")) {
                assertTrue("$locale must define $key", data.strings[key]?.isNotBlank() == true)
            }
            val fields = data.arrays["wx_fields"] ?: error("$locale has no wx_fields array")
            assertEquals("$locale wx_fields must append precipitation and wind", 7, fields.size)
            assertTrue("$locale precipitation field label must show %", fields[5].contains("%"))
            assertTrue(
                "$locale wind field label must state its unit",
                fields[6].contains("km/h") || fields[6].contains("км/")
            )
        }
    }

    @Test
    fun defaultAndCjkLabelsAreTheExpectedConcreteTranslations() {
        val en = parse("values").strings
        assertEquals("Precipitation", en["wx_precip"])
        assertEquals("Wind speed", en["wx_wind"])
        assertEquals("km/h", en["wx_wind_unit"])
        assertEquals("normalised wind-speed unit", WIND_SPEED_UNIT, en["wx_wind_unit"])
        assertEquals("Precipitation probability · %", parse("values").arrays["wx_fields"]!![5])
        assertEquals("Wind speed · km/h", parse("values").arrays["wx_fields"]!![6])

        val zh = parse("values-zh-rCN").strings
        assertEquals("降水概率", zh["wx_precip"])
        assertEquals("风速", zh["wx_wind"])
        val ja = parse("values-ja").strings
        assertEquals("降水確率", ja["wx_precip"])
        assertEquals("風速", ja["wx_wind"])
        val ko = parse("values-ko").strings
        assertEquals("강수 확률", ko["wx_precip"])
        assertEquals("풍속", ko["wx_wind"])
        val ru = parse("values-ru").strings
        assertEquals("Шанс осадков", ru["wx_precip"])
        assertEquals("Скорость ветра", ru["wx_wind"])
        assertEquals("км/ч", ru["wx_wind_unit"])
    }
}
