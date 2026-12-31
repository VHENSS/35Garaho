package zes.grh.widget

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.Tile
import zes.grh.core.keypad.TestMemoryPrefs

/**
 * Pure-JVM contract for built-in (non-clock) widget element visibility: WidgetParts visible
 * flags stay the single source of truth, hiding never deletes layout, at least one element
 * stays visible, defaults are size-aware (1x1 weather = icon + temperature only), and
 * restore-default removes only the explicit visibility flags.
 */
class WidgetElementsTest {
    private val weatherParts = listOf("icon", "value", "city", "status", "details", "forecast")

    private fun weatherPrefs(span: Int = 2): TestMemoryPrefs {
        val p = TestMemoryPrefs()
        p.map["cols"] = 12
        p.map["rows"] = 8
        p.map["tiles"] = JSONArray().put(Tile("weather", span, span, 0, 0).json()).toString()
        return p
    }

    private fun visibleKey(part: String) = WidgetParts.key("weather", part, WidgetParts.VISIBLE)

    // ---------------------------------------------------------------- defaults

    @Test
    fun nonWeatherWidgetsKeepTheirExistingDefaults() {
        val p = TestMemoryPrefs()
        for (widget in listOf("calendar", "alarm", "music", "controls")) {
            for (part in WidgetParts.parts.getValue(widget)) {
                val expected = !(widget == "calendar" && part == "weekday")
                assertEquals("$widget.$part", expected, WidgetElements.isVisible(p, widget, part))
                assertEquals("$widget.$part", expected, WidgetElements.defaultVisible(widget, part))
            }
        }
    }

    @Test
    fun weatherDefaultsAreIconAndTemperatureOnlyAtOneByOne() {
        val p = weatherPrefs(span = 1)
        assertTrue(WidgetElements.weatherOneByOne(p))
        val before = p.map.keys.toSet()
        assertTrue(WidgetElements.isVisible(p, "weather", "icon", oneByOne = true))
        assertTrue(WidgetElements.isVisible(p, "weather", "value", oneByOne = true))
        for (part in listOf("city", "status", "details", "forecast")) {
            assertFalse(part, WidgetElements.isVisible(p, "weather", part, oneByOne = true))
        }
        assertEquals(
            listOf("city", "status", "details", "forecast"),
            WidgetElements.hiddenParts(p, "weather", oneByOne = true)
        )
        assertEquals(listOf("icon", "value"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
        // Derived defaults never write prefs: reading visibility leaves the store untouched.
        assertEquals(before, p.map.keys.toSet())
    }

    @Test
    fun weatherDefaultsAtLargerSpansKeepEveryElementAndExplicitFlagWins() {
        val p = weatherPrefs(span = 2)
        assertFalse(WidgetElements.weatherOneByOne(p))
        for (part in weatherParts) assertTrue("$part default", WidgetElements.isVisible(p, "weather", part, oneByOne = false))
        assertTrue(WidgetElements.hiddenParts(p, "weather", oneByOne = false).isEmpty())

        // Explicit false/true always wins, at both sizes.
        p.map[visibleKey("city")] = false
        assertFalse(WidgetElements.isVisible(p, "weather", "city", oneByOne = false))
        assertFalse(WidgetElements.isVisible(p, "weather", "city", oneByOne = true))
        p.map[visibleKey("city")] = true
        assertTrue(WidgetElements.isVisible(p, "weather", "city", oneByOne = true))
        // A 1x1 tile hides the unset extras by default even when another extra was added.
        val one = weatherPrefs(span = 1)
        one.map[visibleKey("city")] = true
        assertTrue(WidgetElements.isVisible(one, "weather", "city", oneByOne = true))
        assertFalse(WidgetElements.isVisible(one, "weather", "status", oneByOne = true))
    }

    // ---------------------------------------------------------------- hide -> re-add roundtrip

    @Test
    fun hideThenAddRestoresTheSamePartWithItsLayoutPrefsIntact() {
        val p = weatherPrefs(span = 2)
        p.map[WidgetParts.key("weather", "city", WidgetParts.DX)] = 24
        p.map[WidgetParts.key("weather", "city", WidgetParts.DY)] = -12
        p.map[WidgetParts.key("weather", "city", WidgetParts.SCALE)] = 140
        p.map[WidgetParts.key("weather", "city", WidgetParts.ALIGN)] = 2
        p.map[WidgetParts.key("weather", "city", WidgetParts.LINE)] = 120

        assertTrue(WidgetElements.setVisible(p, "weather", "city", false))
        assertEquals(false, p.map[visibleKey("city")])
        // Hiding only flips the visibility bit: every layout preference is untouched.
        assertEquals(24, p.map[WidgetParts.key("weather", "city", WidgetParts.DX)])
        assertEquals(-12, p.map[WidgetParts.key("weather", "city", WidgetParts.DY)])
        assertEquals(140, p.map[WidgetParts.key("weather", "city", WidgetParts.SCALE)])
        assertEquals(2, p.map[WidgetParts.key("weather", "city", WidgetParts.ALIGN)])
        assertEquals(120, p.map[WidgetParts.key("weather", "city", WidgetParts.LINE)])
        assertTrue(WidgetElements.hiddenParts(p, "weather").contains("city"))

        assertTrue(WidgetElements.setVisible(p, "weather", "city", true))
        assertTrue(WidgetElements.isVisible(p, "weather", "city"))
        assertEquals(24, p.map[WidgetParts.key("weather", "city", WidgetParts.DX)])
        assertEquals(140, p.map[WidgetParts.key("weather", "city", WidgetParts.SCALE)])
        assertFalse(WidgetElements.hiddenParts(p, "weather").contains("city"))
    }

    @Test
    fun visibilityFlagsPersistInSharedPreferences() {
        val p = weatherPrefs(span = 1)
        assertTrue(WidgetElements.setVisible(p, "weather", "city", true, oneByOne = true))
        assertEquals(true, p.map["widgets.part.weather.city.visible"])
        // A fresh helper call through the public pref object reads the same state.
        val reread = p
        assertTrue(WidgetElements.isVisible(reread, "weather", "city", oneByOne = true))
        assertFalse(WidgetElements.isVisible(reread, "weather", "status", oneByOne = true))

        assertTrue(WidgetElements.setVisible(p, "weather", "icon", false, oneByOne = true))
        assertEquals(false, p.map["widgets.part.weather.icon.visible"])
        assertFalse(WidgetElements.isVisible(p, "weather", "icon", oneByOne = true))
        // city was explicitly added before hiding the icon, so it stays visible next to value.
        assertEquals(listOf("value", "city"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
    }

    // ---------------------------------------------------------------- at-least-one safety

    @Test
    fun theLastVisibleElementCannotBeHidden() {
        val p = weatherPrefs(span = 1)
        assertTrue(WidgetElements.setVisible(p, "weather", "icon", false, oneByOne = true))
        assertFalse(WidgetElements.setVisible(p, "weather", "value", false, oneByOne = true))
        assertFalse(WidgetElements.setVisible(p, "weather", "city", false, oneByOne = true))
        assertTrue(WidgetElements.isVisible(p, "weather", "value", oneByOne = true))
        assertEquals(listOf("value"), WidgetElements.visibleParts(p, "weather", oneByOne = true))

        val calendar = TestMemoryPrefs()
        assertTrue(WidgetElements.setVisible(calendar, "calendar", "title", false))
        assertTrue(WidgetElements.setVisible(calendar, "calendar", "day", false))
        assertFalse(WidgetElements.setVisible(calendar, "calendar", "agenda", false))
        assertFalse(WidgetElements.setVisible(calendar, "calendar", "title", false))
        assertEquals(listOf("agenda"), WidgetElements.visibleParts(calendar, "calendar"))
    }

    @Test
    fun aHideAtTwoByTwoCannotLeaveTheOneByOneDefaultSetEmpty() {
        val p = weatherPrefs(span = 2)
        assertTrue(WidgetElements.setVisible(p, "weather", "value", false))
        // icon + value are the only 1x1 defaults left; hiding the icon would blank a 1x1 tile.
        assertFalse(WidgetElements.setVisible(p, "weather", "icon", false))
        assertTrue(WidgetElements.isVisible(p, "weather", "icon"))
        assertFalse(WidgetElements.isVisible(p, "weather", "value"))
        // An explicitly added extra keeps the 1x1 tile non-empty, so the icon can now go.
        assertTrue(WidgetElements.setVisible(p, "weather", "city", true, oneByOne = true))
        assertTrue(WidgetElements.setVisible(p, "weather", "icon", false))
        assertEquals(listOf("city"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
        // At 4x4 the remaining parts are still visible, so the tile is not empty there either.
        assertTrue(WidgetElements.visibleParts(p, "weather").contains("status"))
    }

    @Test
    fun calendarWeekdayCanStillBeExplicitlyShownAndHidden() {
        val p = TestMemoryPrefs()
        assertFalse(WidgetElements.isVisible(p, "calendar", "weekday"))
        assertTrue(WidgetElements.setVisible(p, "calendar", "weekday", true))
        assertTrue(WidgetElements.isVisible(p, "calendar", "weekday"))
        assertTrue(WidgetElements.setVisible(p, "calendar", "weekday", false))
        assertFalse(WidgetElements.isVisible(p, "calendar", "weekday"))
        assertTrue(WidgetElements.hiddenParts(p, "calendar").contains("weekday"))
    }

    // ---------------------------------------------------------------- restore defaults

    @Test
    fun restoreDefaultsRemovesOnlyVisibilityFlagsAndReturnsOneByOneWeatherToIconAndTemp() {
        val p = weatherPrefs(span = 1)
        p.map[visibleKey("city")] = true
        p.map[visibleKey("icon")] = false
        p.map[WidgetParts.key("weather", "city", WidgetParts.DX)] = 33
        p.map[WidgetParts.key("weather", "city", WidgetParts.SCALE)] = 150

        assertTrue(WidgetElements.restoreDefaults(p, "weather", oneByOne = true))
        for (part in weatherParts) assertFalse(part, p.map.containsKey(visibleKey(part)))
        assertEquals(33, p.map[WidgetParts.key("weather", "city", WidgetParts.DX)])
        assertEquals(150, p.map[WidgetParts.key("weather", "city", WidgetParts.SCALE)])
        assertEquals(listOf("icon", "value"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
        assertFalse(WidgetElements.restoreDefaults(p, "weather", oneByOne = true))

        // At 2x2 the same cleanup restores every element (still keeping offsets/scales).
        val two = weatherPrefs(span = 2)
        two.map[visibleKey("city")] = false
        two.map[visibleKey("forecast")] = false
        two.map[WidgetParts.key("weather", "forecast", WidgetParts.DY)] = 18
        assertTrue(WidgetElements.restoreDefaults(two, "weather", oneByOne = false))
        for (part in weatherParts) assertTrue(part, WidgetElements.isVisible(two, "weather", part))
        assertEquals(18, two.map[WidgetParts.key("weather", "forecast", WidgetParts.DY)])
    }

    @Test
    fun restoringWeatherDefaultsAtOneByOneReHidesPreviouslyAddedExtras() {
        val p = weatherPrefs(span = 1)
        assertTrue(WidgetElements.setVisible(p, "weather", "city", true, oneByOne = true))
        assertTrue(WidgetElements.setVisible(p, "weather", "details", true, oneByOne = true))
        assertEquals(listOf("icon", "value", "city", "details"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
        assertTrue(WidgetElements.restoreDefaults(p, "weather", oneByOne = true))
        assertEquals(listOf("icon", "value"), WidgetElements.visibleParts(p, "weather", oneByOne = true))
    }

    // ---------------------------------------------------------------- span detection

    @Test
    fun weatherOneByOneReadsTheCurrentTileSpanIncludingAllModeAndCorruptTiles() {
        val one = weatherPrefs(span = 1)
        assertTrue(WidgetElements.weatherOneByOne(one))
        assertEquals(1 to 1, WidgetSizes.currentSpan(one, "weather"))

        val two = weatherPrefs(span = 2)
        assertFalse(WidgetElements.weatherOneByOne(two))
        assertEquals(2 to 2, WidgetSizes.currentSpan(two, "weather"))

        val all = TestMemoryPrefs()
        all.map["cols"] = 12
        all.map["rows"] = 8
        all.map["all"] = true
        all.map["tilesAll"] = JSONArray().put(Tile("weather", 1, 1, 0, 0).json()).toString()
        assertTrue(WidgetElements.weatherOneByOne(all))
        assertEquals(1 to 1, WidgetSizes.currentSpan(all, "weather"))

        val corrupt = TestMemoryPrefs()
        corrupt.map["tiles"] = "{not json"
        assertFalse(WidgetElements.weatherOneByOne(corrupt))
        // Missing tiles fall back to the legacy 4x2 default.
        assertEquals(4 to 2, WidgetSizes.currentSpan(corrupt, "weather"))
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(corrupt, "weather"))
    }

    @Test
    fun hidingAndShowingUnknownPartsIsRejected() {
        val p = TestMemoryPrefs()
        assertFalse(WidgetElements.setVisible(p, "weather", "unknown", false))
        assertFalse(WidgetElements.setVisible(p, "unknown", "icon", false))
        assertFalse(WidgetElements.restoreDefaults(p, "unknown"))
        assertTrue(WidgetElements.hiddenParts(p, "unknown").isEmpty())
    }
}
