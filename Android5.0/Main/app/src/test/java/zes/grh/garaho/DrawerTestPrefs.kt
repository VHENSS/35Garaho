package zes.grh.garaho

import android.content.SharedPreferences

/**
 * In-memory SharedPreferences for pure-JVM Drawer tests. With [strictTypes] the getters
 * throw on a wrongly-typed stored value the way Android's real SharedPreferences do, so
 * the "invalid/unknown value falls back safely" contract can be exercised.
 */
internal class DrawerMemoryPrefs(private val strictTypes: Boolean = false) : SharedPreferences {
    val values = linkedMapOf<String, Any>()

    override fun getAll(): MutableMap<String, *> = HashMap(values)
    override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        values[key] as? MutableSet<String> ?: defValues

    override fun getInt(key: String, defValue: Int): Int {
        val v = values[key]
        if (v is Int) return v
        if (v != null && strictTypes) throw ClassCastException("pref $key is not an Int")
        return defValue
    }

    override fun getLong(key: String, defValue: Long): Long {
        val v = values[key]
        if (v is Long) return v
        if (v != null && strictTypes) throw ClassCastException("pref $key is not a Long")
        return defValue
    }

    override fun getFloat(key: String, defValue: Float): Float {
        val v = values[key]
        if (v is Float) return v
        if (v != null && strictTypes) throw ClassCastException("pref $key is not a Float")
        return defValue
    }

    override fun getBoolean(key: String, defValue: Boolean): Boolean {
        val v = values[key]
        if (v is Boolean) return v
        if (v != null && strictTypes) throw ClassCastException("pref $key is not a Boolean")
        return defValue
    }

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
