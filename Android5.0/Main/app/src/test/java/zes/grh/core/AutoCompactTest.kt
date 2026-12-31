package zes.grh.core

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCompactTest {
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

    @Test fun defaultIsOff() {
        val p = Prefs()
        assertEquals(false, p.getBoolean(AutoCompact.KEY, AutoCompact.DEFAULT))
        assertFalse(AutoCompact.DEFAULT)
        assertFalse(AutoCompact.isEnabled(p))
    }

    @Test fun hidingAndRuntimeGateAreOff() {
        assertFalse(AutoCompact.VISIBLE_IN_SETTINGS)
        assertFalse(AutoCompact.RUNTIME_ENABLED)
    }

    @Test fun importedTrueCannotTriggerAutoCompact() {
        val p = Prefs()
        p.values[AutoCompact.KEY] = true // an old .vhlbackup / existing pref
        assertTrue(p.getBoolean(AutoCompact.KEY, AutoCompact.DEFAULT))
        assertFalse(AutoCompact.isEnabled(p)) // runtime gate still suppresses it
    }
}
