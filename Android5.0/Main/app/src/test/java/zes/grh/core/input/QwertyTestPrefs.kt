package zes.grh.core.input

import android.content.SharedPreferences

/** In-memory SharedPreferences for the pure-JVM QWERTY shortcut / type-search tests. */
internal class QwertyTestPrefs : SharedPreferences {
    val map = linkedMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? =
        map[k] as? MutableSet<String> ?: d
    override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
    override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
    override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
    override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
    override fun contains(k: String): Boolean = map.containsKey(k)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        val pending = linkedMapOf<String, Any?>()
        override fun putString(k: String, v: String?) = apply { pending[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
        override fun putInt(k: String, v: Int) = apply { pending[k] = v }
        override fun putLong(k: String, v: Long) = apply { pending[k] = v }
        override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
        override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
        override fun remove(k: String) = apply { pending[k] = null }
        override fun clear() = apply { map.clear() }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
        }
    }
}
