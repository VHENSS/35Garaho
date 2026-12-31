package zes.grh.ui.settings

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Window/dialog corner radius contract (0..32 dp, independent from tile/icon corners).
 * The old three-way follow selector is supported only as a clamped migration source.
 */
class DialogCornersTest {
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

    private fun prefs(vararg values: Pair<String, Any>): MemoryPrefs = MemoryPrefs().apply {
        for ((key, value) in values) this.values[key] = value
    }

    @Test fun defaultsAreIndependentTwelveDp() {
        val p = prefs()
        assertEquals(DialogCorners.MODE_INDEPENDENT, DialogCorners.mode(p))
        assertEquals(DialogCorners.DEFAULT_DP, DialogCorners.radiusDp(p))
        assertEquals(12, DialogCorners.radiusDp(p))
        assertEquals(33f, DialogCorners.radiusPx(p, 2.75f), 0f)
    }

    @Test fun keysAreWindowScopedNotTileOrIconScoped() {
        val p = prefs(
            "visual.cornerMode" to 2, "visual.corner" to 33,
            "visual.theme" to 0, "visual.radius" to 40, "grid.radius" to 24
        )
        assertEquals(DialogCorners.DEFAULT_DP, DialogCorners.radiusDp(p))
    }

    @Test fun independentRadiusIgnoresTileAndIconCorners() {
        val p = prefs(
            DialogCorners.MODE_KEY to DialogCorners.MODE_INDEPENDENT,
            DialogCorners.RADIUS_KEY to 27,
            "visual.radius" to 120, "visual.corner" to 50
        )
        assertEquals(27, DialogCorners.radiusDp(p))
        assertEquals(27f, DialogCorners.radiusPx(p, 1f), 0f)
    }

    @Test fun radiusIsClampedToZeroThroughThirtyTwo() {
        val low = prefs(DialogCorners.RADIUS_KEY to -12, "visual.radius" to 30)
        val high = prefs(DialogCorners.RADIUS_KEY to 999, "visual.radius" to 30)
        assertEquals(0, DialogCorners.radiusDp(low))
        assertEquals(32, DialogCorners.MAX_DP)
        assertEquals(DialogCorners.MAX_DP, DialogCorners.radiusDp(high))
        assertEquals(0, DialogCorners.radiusDp(prefs(DialogCorners.RADIUS_KEY to 0)))
    }

    @Test fun zeroDpProducesSharpSquareCorners() {
        val p = prefs(DialogCorners.RADIUS_KEY to 0)
        assertEquals(0, DialogCorners.radiusDp(p))
        assertEquals(0f, DialogCorners.radiusPx(p, 3f), 0f)
        assertEquals(0f, DialogCorners.resolveDp(DialogCorners.MODE_INDEPENDENT, 0, 80, 44).toFloat(), 0f)
    }

    @Test fun legacyTileModeIsMigratedAndClampedToThirtyTwo() {
        for (theme in listOf(0, 1, 2)) {
            val p = prefs(
                DialogCorners.MODE_KEY to DialogCorners.MODE_TILE, DialogCorners.RADIUS_KEY to 7,
                "visual.theme" to theme, "visual.radius" to 42, "visual.dynamicRadius" to 88
            )
            assertEquals("theme $theme", 32, DialogCorners.radiusDp(p))
        }
        val small = prefs(
            DialogCorners.MODE_KEY to DialogCorners.MODE_TILE,
            "visual.radius" to 21, "visual.corner" to 12
        )
        assertEquals(21, DialogCorners.radiusDp(small))
        assertEquals("visual.dynamicRadius", DialogCorners.tileRadiusKey(3))
        assertEquals("visual.radius", DialogCorners.tileRadiusKey(0))
    }

    @Test fun legacyIconModeIsMigratedAndClampedToThirtyTwo() {
        val p = prefs(
            DialogCorners.MODE_KEY to DialogCorners.MODE_ICON, DialogCorners.RADIUS_KEY to 7,
            "visual.corner" to 31
        )
        assertEquals(31, DialogCorners.radiusDp(p))
        val high = prefs(DialogCorners.MODE_KEY to DialogCorners.MODE_ICON, "visual.corner" to 500)
        assertEquals(32, DialogCorners.radiusDp(high))
    }

    @Test fun newWritesClearLegacyFollowModeAndPersist() {
        val p = prefs(
            DialogCorners.MODE_KEY to DialogCorners.MODE_TILE,
            DialogCorners.RADIUS_KEY to 24, "visual.radius" to 240
        )
        assertEquals(32, DialogCorners.setRadiusDp(p, 77))
        assertEquals(32, p.getInt(DialogCorners.RADIUS_KEY, -1))
        assertEquals(DialogCorners.MODE_INDEPENDENT, p.getInt(DialogCorners.MODE_KEY, -1))
        assertEquals(32, DialogCorners.radiusDp(p))
        assertEquals(0, DialogCorners.setRadiusDp(p, -9))
        assertEquals(0, DialogCorners.radiusDp(p))
    }

    @Test fun resolveDpIsPureAndCappedAtThirtyTwo() {
        assertEquals(13, DialogCorners.resolveDp(DialogCorners.MODE_INDEPENDENT, 13, 80, 44))
        assertEquals(32, DialogCorners.resolveDp(DialogCorners.MODE_TILE, 13, 80, 44))
        assertEquals(32, DialogCorners.resolveDp(DialogCorners.MODE_ICON, 13, 80, 44))
        assertEquals(32, DialogCorners.resolveDp(DialogCorners.MODE_INDEPENDENT, 80, 0, 0))
        assertEquals(0, DialogCorners.resolveDp(DialogCorners.MODE_TILE, 20, -5, 20))
        assertEquals(32, DialogCorners.MAX_EFFECTIVE_DP)
    }

    @Test fun unknownLegacyModeFallsBackToIndependentRadius() {
        val p = prefs(
            DialogCorners.MODE_KEY to 9, DialogCorners.RADIUS_KEY to 28,
            "visual.radius" to 60, "visual.corner" to 40
        )
        assertEquals(28, DialogCorners.radiusDp(p))
    }

    @Test fun windowRadiusIsIndependentFromTileRadiusPreference() {
        val p = prefs("visual.radius" to 18, "grid.radius" to 9)
        DialogCorners.setRadiusDp(p, 32)
        assertEquals(32, DialogCorners.radiusDp(p))
        assertEquals(18, p.getInt("visual.radius", -1))
        assertEquals(9, p.getInt("grid.radius", -1))
        p.edit().putInt("visual.radius", 4).apply()
        assertEquals(32, DialogCorners.radiusDp(p))
    }
}
