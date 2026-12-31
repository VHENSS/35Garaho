package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.WidgetElements
import zes.grh.widget.WidgetParts
import java.io.File

/**
 * Contract + pure geometry for the ultra-minimal 1×1 weather tile.
 *
 * A 1×1 span defaults to only the condition icon and the temperature (`--°` without a
 * reading). City, status/hint, details and forecast remain hidden unless the user
 * explicitly enables one through the existing `widgets.part.weather.<part>.visible` keys;
 * in that case Weather.kt falls back to the detailed grid for that span. Wider tiles keep
 * their existing detailed content.
 */
class WeatherOneByOneTest {
    private fun file(relativeToMain: String): File {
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

    private val weather: String get() = file("src/main/java/zes/grh/widget/weather/Weather.kt").readText()
    private val home: String get() = file("src/main/java/zes/grh/ui/launcher/Home.kt").readText()

    @Test fun oneByOneOnlyForThe1x1Span() {
        assertTrue(WeatherOneByOne.isOneByOne(1, 1))
        for (size in listOf(2 to 1, 1 to 2, 3 to 1, 2 to 2, 4 to 2, 4 to 4)) {
            assertFalse("$size is not 1x1", WeatherOneByOne.isOneByOne(size.first, size.second))
        }
    }

    @Test fun defaultPartsAreOnlyIconAndTemperature() {
        assertEquals(listOf("icon", "value"), WeatherOneByOne.parts)
        assertEquals(setOf("city", "status", "details", "forecast"), WeatherOneByOne.optionalParts.toSet())
        for (hidden in listOf("city", "status", "details", "forecast")) {
            assertFalse("$hidden must not be a default 1x1 part", hidden in WeatherOneByOne.parts)
        }
        // The widget-elements editor helper and this renderer contract must agree exactly.
        assertEquals(WidgetElements.WEATHER_ONE_BY_ONE_HIDDEN, WeatherOneByOne.optionalParts.toSet())
        assertEquals(WidgetParts.parts["weather"].orEmpty().toSet(),
            WeatherOneByOne.parts.toSet() + WeatherOneByOne.optionalParts.toSet())
    }

    @Test fun temperatureFallsBackToTheDoubleDashDegreePlaceholder() {
        assertEquals("18°", WeatherOneByOne.temperature("18°"))
        assertEquals("-3°", WeatherOneByOne.temperature("-3°"))
        assertEquals("--°", WeatherOneByOne.temperature(""))
        assertEquals("--°", WeatherOneByOne.temperature("   "))
        assertEquals("--°", WeatherOneByOne.NO_TEMPERATURE)
    }

    @Test fun geometryFitsASquareTileAndKeepsTheIconAboveTheTemperature() {
        for (side in listOf(240f, 360f, 720f, 1080f)) {
            val icon = WeatherOneByOne.iconSide(side, side)
            val iconCy = WeatherOneByOne.iconCenterY(side)
            val tempCy = WeatherOneByOne.temperatureCenterY(side)
            val tempSize = WeatherOneByOne.temperatureSize(side, side)
            val textW = WeatherOneByOne.textWidth(side)
            assertTrue("$side icon positive", icon > 0f)
            assertTrue("$side icon inside", iconCy - icon * .5f >= 0f && iconCy + icon * .5f <= side)
            assertTrue("$side temp inside", tempCy - tempSize * .5f >= 0f && tempCy + tempSize * .5f <= side)
            assertTrue("$side text fits", textW > 0f && textW <= side)
            assertTrue("$side icon above temperature", iconCy + icon * .5f <= tempCy - tempSize * .5f)
            // The composition is optically centred: icon + temperature block spans the middle.
            val top = iconCy - icon * .5f
            val bottom = tempCy + tempSize * .5f
            assertEquals("$side block centred", side, top + bottom, side * .03f)
        }
    }

    @Test fun rendererUsesTheMinimalPathOnlyWhenNoWiderPartWasAdded() {
        val src = weather
        assertTrue(src.contains("oneByOne: Boolean = false"))
        assertTrue(src.contains("WeatherOneByOne.isOneByOne") || src.contains("WeatherOneByOne"))
        assertTrue("the 1x1 visibility defaults come from the shared contract", src.contains("part in WeatherOneByOne.parts"))
        assertTrue("explicit extras are detected", src.contains("WeatherOneByOne.optionalParts"))
        assertTrue("explicit prefs win", src.contains("fontPrefs.contains(key)"))
        assertTrue("detailed grid handles added extras", src.contains("drawGridParts(c, w, h, ink, accent, true,"))
        assertTrue("temperature placeholder is used", src.contains("WeatherOneByOne.temperature(degrees)"))
        // The dedicated 1x1 draw must not reference city/status/details/forecast/stale dot.
        val body = src.substringAfter("private fun drawOneByOne").substringBefore("fun draw(c: Canvas")
        assertTrue(body.contains("partIcon"))
        assertTrue(body.contains("\"value\""))
        for (forbidden in listOf("city", "status", "details", "forecast", "staleDot", "drawGridParts", "drawStackParts")) {
            assertFalse("1x1 minimal body must not draw $forbidden", body.contains(forbidden))
        }
    }

    @Test fun homePassesTheExactSpanToTheWeatherRenderer() {
        val src = home
        assertTrue(src.contains("weather.draw(c,w,h,textInk,accent,FontManager.current,s.h==4,"))
        assertTrue(Regex("oneByOne\\s*=\\s*s\\.w\\s*==\\s*1\\s*&&\\s*s\\.h\\s*==\\s*1").containsMatchIn(src))
        // Other callers (previews) do not pass oneByOne, so the default false keeps them detailed.
        assertTrue(weather.contains("fun draw(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, font: Typeface) ="))
        assertTrue(weather.contains("oneByOne: Boolean = false"))
    }

    @Test fun widerSizesStillUseTheExistingDetailedPresets() {
        val src = weather
        // The normal dispatch is still present for non-oneByOne calls.
        assertTrue(src.contains("WidgetLayoutMode.GRID -> drawGridParts(c, w, h, ink, accent, expanded,"))
        assertTrue(src.contains("WidgetLayoutMode.STACK -> drawStackParts(c, w, h, ink, accent, expanded, minimal = false,"))
        assertTrue(src.contains("WidgetLayoutMode.MINIMAL -> drawStackParts(c, w, h, ink, accent, expanded, minimal = true,"))
    }
}
