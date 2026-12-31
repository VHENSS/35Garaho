package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Keypad Shortcuts block: toggle default/persistence + dynamic softkey label resolution. */
class ControlCenterShortcutPolicyTest {
    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? = map[k] as? MutableSet<String> ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { pending.clear(); map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    @Test fun shortcutHintsDefaultOnAndTogglePersists() {
        val p = MemoryPrefs()
        assertTrue(ControlCenterShortcutPolicy.showHints(p))
        assertTrue(SettingsModel.ccShortcutHints(p))
        assertFalse(ControlCenterShortcutPolicy.setShowHints(p, false))
        assertFalse(ControlCenterShortcutPolicy.showHints(p))
        assertFalse(SettingsModel.ccShortcutHints(p))
        assertEquals(false, p.map[ControlCenterShortcutPolicy.KEY_SHOW_HINTS])
        SettingsModel.setCcShortcutHints(p, true)
        assertTrue(ControlCenterShortcutPolicy.showHints(p))
        assertEquals(ControlCenterShortcutPolicy.KEY_SHOW_HINTS, SettingsModel.KEY_CC_SHORTCUT_HINTS)
    }

    @Test fun softkeySummaryUsesActualLabelsDropsBlanksAndAppendsLearnedKeyCodes() {
        val unmodified = listOf(
            ControlCenterShortcutPolicy.SoftkeyHint("System Settings"),
            ControlCenterShortcutPolicy.SoftkeyHint("Toggle"),
            ControlCenterShortcutPolicy.SoftkeyHint("Back")
        )
        assertEquals("System Settings · Toggle · Back", ControlCenterShortcutPolicy.softkeySummary(unmodified))
        val learned = listOf(
            ControlCenterShortcutPolicy.SoftkeyHint("System Settings", learnedKeyCode = 62),
            ControlCenterShortcutPolicy.SoftkeyHint("Toggle"),
            ControlCenterShortcutPolicy.SoftkeyHint("", 0),
            ControlCenterShortcutPolicy.SoftkeyHint("Back", learnedKeyCode = 66)
        )
        assertEquals("System Settings (Key 62) · Toggle · Back (Key 66)",
            ControlCenterShortcutPolicy.softkeySummary(learned))
        assertEquals("", ControlCenterShortcutPolicy.softkeySummary(listOf(ControlCenterShortcutPolicy.SoftkeyHint(""))))
    }
}
