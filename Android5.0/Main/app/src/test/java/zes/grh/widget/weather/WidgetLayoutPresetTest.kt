package zes.grh.widget.weather

import android.content.SharedPreferences
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.Tile
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import zes.grh.widget.WidgetSizes
import zes.grh.widget.alarm.AlarmLayout
import zes.grh.widget.alarm.AlarmStyle

class WidgetLayoutPresetTest {
    /** In-memory SharedPreferences so the per-size preset contract is testable on the JVM. */
    private class MemoryPrefs : SharedPreferences {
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

            private fun set(key: String, value: Any?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor {
                pending.remove(key)
                removed.add(key)
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                pending.clear(); removed.clear(); cleared = true
                return this
            }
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

    @Test
    fun layoutModeStringsAreStableAndFallBackToGrid() {
        assertEquals("grid", WidgetLayoutMode.GRID.key)
        assertEquals("stack", WidgetLayoutMode.STACK.key)
        assertEquals("minimal", WidgetLayoutMode.MINIMAL.key)
        assertEquals(WidgetLayoutMode.GRID, WidgetLayoutMode.parse(null))
        assertEquals(WidgetLayoutMode.GRID, WidgetLayoutMode.parse(""))
        assertEquals(WidgetLayoutMode.GRID, WidgetLayoutMode.parse("unknown"))
        assertEquals(WidgetLayoutMode.STACK, WidgetLayoutMode.parse("stack"))
        assertEquals(WidgetLayoutMode.MINIMAL, WidgetLayoutMode.parse("minimal"))
    }

    @Test
    fun widgetSizeMappingCoversAllThreeSpans() {
        assertEquals(WidgetSize.X2X2, WidgetSize.of(2, 2))
        assertEquals(WidgetSize.X4X2, WidgetSize.of(4, 2))
        assertEquals(WidgetSize.X4X4, WidgetSize.of(4, 4))
        assertEquals(WidgetSize.X4X2, WidgetSize.of(4, 1))
        assertEquals(WidgetSize.X2X2, WidgetSize.of(2, 1))
        assertEquals(WidgetSize.X2X2, WidgetSize.of(1, 2))
        assertEquals(listOf("2x2", "4x2", "4x4"), WidgetSize.values().map { it.key })
    }

    @Test
    fun weatherLayoutsAreRememberedPerSizeWithLegacyFallback() {
        val p = MemoryPrefs()
        // Nothing saved yet → the shared left-grid alignment.
        for (size in WidgetSize.values()) assertEquals(WidgetLayoutMode.GRID, WeatherLayout.mode(p, size))
        // A value saved before per-size keys existed is still honoured for every size.
        p.values[WeatherLayout.LEGACY] = "stack"
        for (size in WidgetSize.values()) assertEquals(WidgetLayoutMode.STACK, WeatherLayout.mode(p, size))
        // An explicit per-size key wins over the legacy value and never leaks to others.
        p.values[WeatherLayout.key(WidgetSize.X2X2)] = "minimal"
        assertEquals(WidgetLayoutMode.MINIMAL, WeatherLayout.mode(p, WidgetSize.X2X2))
        assertEquals(WidgetLayoutMode.STACK, WeatherLayout.mode(p, WidgetSize.X4X2))
        assertEquals(WidgetLayoutMode.STACK, WeatherLayout.mode(p, WidgetSize.X4X4))
        // Saving writes every size and drops the legacy key.
        val weatherEdit = p.edit()
        WeatherLayout.remember(weatherEdit, mapOf(
            WidgetSize.X2X2 to WidgetLayoutMode.STACK,
            WidgetSize.X4X2 to WidgetLayoutMode.GRID,
            WidgetSize.X4X4 to WidgetLayoutMode.MINIMAL
        ))
        weatherEdit.apply()
        assertFalse(p.values.containsKey(WeatherLayout.LEGACY))
        assertEquals(WidgetLayoutMode.STACK, WeatherLayout.mode(p, WidgetSize.X2X2))
        assertEquals(WidgetLayoutMode.GRID, WeatherLayout.mode(p, WidgetSize.X4X2))
        assertEquals(WidgetLayoutMode.MINIMAL, WeatherLayout.mode(p, WidgetSize.X4X4))
        // Reset clears every preset so the default returns.
        WeatherLayout.reset(p.edit()).apply()
        for (size in WidgetSize.values()) assertEquals(WidgetLayoutMode.GRID, WeatherLayout.mode(p, size))
    }

    @Test
    fun alarmLayoutsAndStyleResetClearEveryPreset() {
        val p = MemoryPrefs()
        for (size in WidgetSize.values()) assertEquals(WidgetLayoutMode.GRID, AlarmLayout.mode(p, size))
        p.values[AlarmLayout.LEGACY] = "minimal"
        assertEquals(WidgetLayoutMode.MINIMAL, AlarmLayout.mode(p, WidgetSize.X2X2))
        p.values[AlarmLayout.key(WidgetSize.X4X4)] = "stack"
        assertEquals(WidgetLayoutMode.STACK, AlarmLayout.mode(p, WidgetSize.X4X4))
        assertEquals(WidgetLayoutMode.MINIMAL, AlarmLayout.mode(p, WidgetSize.X4X2))
        val alarmEdit = p.edit()
        AlarmLayout.remember(alarmEdit, mapOf(
            WidgetSize.X2X2 to WidgetLayoutMode.GRID,
            WidgetSize.X4X2 to WidgetLayoutMode.STACK,
            WidgetSize.X4X4 to WidgetLayoutMode.MINIMAL
        ))
        alarmEdit.apply()
        assertFalse(p.values.containsKey(AlarmLayout.LEGACY))
        assertEquals(WidgetLayoutMode.STACK, AlarmLayout.mode(p, WidgetSize.X4X2))
        p.values[AlarmStyle.WEEKDAY] = false
        p.values[AlarmStyle.COUNTDOWN] = false
        p.values[AlarmStyle.ACCENT] = false
        AlarmStyle.reset(p.edit()).apply()
        for (size in WidgetSize.values()) assertEquals(WidgetLayoutMode.GRID, AlarmLayout.mode(p, size))
        assertFalse(p.values.containsKey(AlarmStyle.WEEKDAY))
        assertFalse(p.values.containsKey(AlarmLayout.LEGACY))
        // Reset also recovers the switch defaults.
        assertTrue(AlarmStyle.weekday(p))
        assertTrue(AlarmStyle.countdown(p))
        assertTrue(AlarmStyle.accent(p))
    }

    @Test
    fun preferenceNamesAreStableForBackupWiring() {
        assertEquals(
            listOf("weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4"),
            WeatherLayout.allKeys()
        )
        assertEquals(
            listOf(
                "widgets.alarm.layout", "widgets.alarm.layout.2x2",
                "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4"
            ),
            AlarmLayout.allKeys()
        )
    }

    @Test
    fun currentWidgetSizeComesFromTheSavedTileSpan() {
        val p = MemoryPrefs()
        // Fresh installs (no saved tiles): weather and alarm default to 4×2.
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "weather"))
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "alarm"))
        p.values["cols"] = 12
        p.values["rows"] = 8
        p.values["tiles"] = JSONArray().put(Tile("weather", 2, 2, 0, 0).json()).toString()
        assertEquals(WidgetSize.X2X2, WidgetSizes.current(p, "weather"))
        p.values["tiles"] = JSONArray().put(Tile("weather", 4, 4, 0, 0).json()).toString()
        assertEquals(WidgetSize.X4X4, WidgetSizes.current(p, "weather"))
        // A short grid shrinks the visible 4×4 span to 4×2, so the 4×2 preset applies.
        p.values["rows"] = 2
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "weather"))
        // "all" mode reads tilesAll instead of tiles.
        p.values["rows"] = 8
        p.values["all"] = true
        p.values["tilesAll"] = JSONArray().put(Tile("alarm", 2, 2, 0, 0).json())
            .put(Tile("weather", 4, 2, 2, 0).json()).toString()
        assertEquals(WidgetSize.X2X2, WidgetSizes.current(p, "alarm"))
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "weather"))
        // Corrupt or missing tiles never throw; the default 4×2 is used.
        p.values["tilesAll"] = "{not json"
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "weather"))
        assertEquals(WidgetSize.X4X2, WidgetSizes.current(p, "alarm"))
    }
}
