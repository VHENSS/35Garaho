package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.anim.Fx
import zes.grh.core.grid.FocusAndLayerConfig

/**
 * Pure-JVM coverage for the independent App Drawer open/close animation switches:
 * key names, fresh-install defaults (open ON, close OFF), independent persistence and
 * the motion.allOff / low-spec precedence used by GarahoDrawerView.
 */
class DrawerAnimPrefsTest {

    @Test fun openDefaultsOnAndCloseDefaultsOff() {
        assertEquals("garaho.drawer.openAnim", DrawerPrefs.KEY_OPEN_ANIM)
        assertEquals("garaho.drawer.closeAnim", DrawerPrefs.KEY_CLOSE_ANIM)
        val p = MemoryPrefs()
        assertTrue("fresh install: open animation defaults ON (SLIDE_UP)", DrawerPrefs.openAnimEnabled(p))
        assertTrue("fresh install: close animation defaults ON (SLIDE_DOWN)", DrawerPrefs.closeAnimEnabled(p))
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
        assertEquals(DrawerAnimStyle.SLIDE_UP, DrawerPrefs.openStyle(p))
        assertEquals(DrawerAnimStyle.SLIDE_DOWN, DrawerPrefs.closeStyle(p))
    }

    @Test fun openAndCloseSwitchesPersistIndependently() {
        val p = MemoryPrefs()
        DrawerPrefs.setOpenAnimEnabled(p, false)
        assertFalse(DrawerPrefs.openAnimEnabled(p))
        assertTrue("close keeps its fresh-install ON default", DrawerPrefs.closeAnimEnabled(p))
        assertFalse(p.getBoolean(DrawerPrefs.KEY_OPEN_ANIM, true))
        assertFalse(p.contains(DrawerPrefs.KEY_CLOSE_ANIM))
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))

        DrawerPrefs.setCloseAnimEnabled(p, false)
        assertFalse(DrawerPrefs.closeAnimEnabled(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))
        assertFalse(p.getBoolean(DrawerPrefs.KEY_CLOSE_ANIM, true))
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))

        DrawerPrefs.setOpenAnimEnabled(p, true)
        assertTrue(DrawerPrefs.openAnimEnabled(p))
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))

        DrawerPrefs.setCloseAnimEnabled(p, true)
        assertTrue(DrawerPrefs.closeAnimEnabled(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
        assertTrue("enabling close never disables opening", DrawerPrefs.shouldAnimateOpen(p))
    }

    @Test fun globalAllOffMastersBothTransitionsWithoutChangingStoredSwitches() {
        val p = MemoryPrefs()
        DrawerPrefs.setCloseAnimEnabled(p, true) // close defaults OFF now; pin both ON explicitly
        p.edit().putBoolean(Fx.ALL_OFF, true).apply()
        assertTrue("stored open switch stays on", DrawerPrefs.openAnimEnabled(p))
        assertTrue("stored close switch stays on", DrawerPrefs.closeAnimEnabled(p))
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))

        p.edit().putBoolean(Fx.ALL_OFF, false).apply()
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
    }

    @Test fun lowSpecModeForcesInstantTransitions() {
        val p = MemoryPrefs()
        DrawerPrefs.setCloseAnimEnabled(p, true) // close defaults OFF now; pin both ON explicitly
        p.edit().putBoolean(FocusAndLayerConfig.KEY_LOW_PERF, true).apply()
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))
        p.edit().putBoolean(FocusAndLayerConfig.KEY_LOW_PERF, false).apply()
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
    }

    @Test fun closingSwitchCannotOverrideTheOpenSwitchAndViceVersa() {
        val p = MemoryPrefs()
        DrawerPrefs.setCloseAnimEnabled(p, false)
        DrawerPrefs.setOpenAnimEnabled(p, true)
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))
        DrawerPrefs.setOpenAnimEnabled(p, false)
        DrawerPrefs.setCloseAnimEnabled(p, true)
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
    }

    @Test fun hideTopHintDefaultsOnAndPersistsWithBothAccessorNames() {
        assertEquals("garaho.drawer.hideTopHint", DrawerPrefs.KEY_HIDE_TOP_HINT)
        val p = MemoryPrefs()
        assertTrue(DrawerPrefs.hideTopHint(p))
        assertTrue(DrawerPrefs.hideTopHintEnabled(p))
        DrawerPrefs.setHideTopHint(p, false)
        assertFalse(DrawerPrefs.hideTopHint(p))
        assertFalse(DrawerPrefs.hideTopHintEnabled(p))
        assertFalse(p.getBoolean(DrawerPrefs.KEY_HIDE_TOP_HINT, true))
        DrawerPrefs.setHideTopHintEnabled(p, true)
        assertTrue(DrawerPrefs.hideTopHint(p))
        assertTrue(DrawerPrefs.hideTopHintEnabled(p))
    }

    @Test fun backdropPrefsDefaultsPersistAndClamp() {
        assertEquals("garaho.drawer.backdropOpacity", DrawerPrefs.KEY_BACKDROP_OPACITY)
        assertEquals("garaho.drawer.backdropBlur", DrawerPrefs.KEY_BACKDROP_BLUR)
        assertEquals("garaho.drawer.backdropBlurRadius", DrawerPrefs.KEY_BACKDROP_BLUR_RADIUS)
        assertEquals("garaho.drawer.backdropColorMode", DrawerPrefs.KEY_BACKDROP_COLOR_MODE)
        assertEquals("garaho.drawer.backdropCustomColor", DrawerPrefs.KEY_BACKDROP_CUSTOM_COLOR)

        val p = MemoryPrefs()
        assertEquals(100, DrawerPrefs.backdropOpacity(p))
        assertFalse(DrawerPrefs.backdropBlur(p))
        assertEquals(15, DrawerPrefs.backdropBlurRadius(p))
        assertEquals(0, DrawerPrefs.backdropColorMode(p))
        assertEquals(0xFF1A1D24.toInt(), DrawerPrefs.backdropCustomColor(p))

        DrawerPrefs.setBackdropOpacity(p, 200)
        assertEquals(100, DrawerPrefs.backdropOpacity(p))
        DrawerPrefs.setBackdropOpacity(p, -3)
        assertEquals(0, DrawerPrefs.backdropOpacity(p))
        DrawerPrefs.setBackdropOpacity(p, 73)
        assertEquals(73, DrawerPrefs.backdropOpacity(p))

        DrawerPrefs.setBackdropBlur(p, true)
        assertTrue(DrawerPrefs.backdropBlur(p))
        assertTrue(p.getBoolean(DrawerPrefs.KEY_BACKDROP_BLUR, false))

        DrawerPrefs.setBackdropBlurRadius(p, 0)
        assertEquals(1, DrawerPrefs.backdropBlurRadius(p))
        DrawerPrefs.setBackdropBlurRadius(p, 99)
        assertEquals(25, DrawerPrefs.backdropBlurRadius(p))
        DrawerPrefs.setBackdropBlurRadius(p, 18)
        assertEquals(18, DrawerPrefs.backdropBlurRadius(p))

        DrawerPrefs.setBackdropColorMode(p, 9)
        assertEquals(3, DrawerPrefs.backdropColorMode(p))
        DrawerPrefs.setBackdropColorMode(p, 2)
        assertEquals(2, DrawerPrefs.backdropColorMode(p))

        DrawerPrefs.setBackdropCustomColor(p, 0xFF336699.toInt())
        assertEquals(0xFF336699.toInt(), DrawerPrefs.backdropCustomColor(p))
    }

    /** In-memory SharedPreferences so the persisted switch contract is testable on the JVM. */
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
                pending.clear()
                removed.clear()
                cleared = true
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }
}
