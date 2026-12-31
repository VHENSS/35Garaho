package zes.grh.core

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockMaskTest {
    private class Prefs : SharedPreferences {
        val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun putStringSet(key: String, value: MutableSet<String>?) = apply { pending[key] = value }
            override fun putInt(key: String, value: Int) = apply { pending[key] = value }
            override fun putLong(key: String, value: Long) = apply { pending[key] = value }
            override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
            override fun remove(key: String) = apply { pending[key] = null }
            override fun clear() = apply { values.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { for ((k, v) in pending) if (v == null) values.remove(k) else values[k] = v }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test fun defaultsAreExplicitBlackMaskAtThirtyPercent() {
        val p = Prefs()
        assertTrue(LockMask.enabled(p))
        assertEquals(30, LockMask.opacity(p))
        assertEquals(0xFF000000.toInt(), LockMask.color(p))
        assertEquals(30 * 255 / 100, LockMask.alpha(true, 30))
    }

    @Test fun switchOffDrawsZeroOverlay() {
        val p = Prefs()
        p.values[LockMask.ENABLED_KEY] = false
        assertEquals(0, LockMask.paintColor(p))
        assertFalse(LockMask.enabled(p))
    }

    @Test fun zeroOpacityDrawsZeroOverlayEvenWhenEnabled() {
        val p = Prefs()
        p.values[LockMask.OPACITY_KEY] = 0
        assertEquals(0, LockMask.paintColor(p))
        assertEquals(0, LockMask.alpha(true, 0))
    }

    @Test fun opacityIsClampedAndUsesArgbColour() {
        val p = Prefs()
        p.values[LockMask.OPACITY_KEY] = 250
        p.values[LockMask.COLOR_KEY] = 0xFF112233.toInt()
        assertEquals(100, LockMask.opacity(p))
        assertEquals(0xFF112233.toInt(), LockMask.paintColor(p))
        // 50 % of a custom colour keeps its RGB and derives the alpha
        p.values[LockMask.OPACITY_KEY] = 50
        p.values[LockMask.COLOR_KEY] = 0xFFABCDEF.toInt()
        assertEquals((50 * 255 / 100 shl 24) or 0x00ABCDEF, LockMask.paintColor(p))
    }
}
