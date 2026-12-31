package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Music Control page open/close transition policy + safe duplicate-close guard. */
class MusicAnimationPolicyTest {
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

    @Test fun openAndCloseAnimationPreferencesDefaultOnAndPersistIndependently() {
        val p = MemoryPrefs()
        // New factory defaults: master open/close switches are ON (Native Animation default).
        assertTrue(MusicAnimationPolicy.openPrefEnabled(p))
        assertTrue(MusicAnimationPolicy.closePrefEnabled(p))
        assertTrue(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertTrue(MusicAnimationPolicy.shouldAnimateClose(p))
        p.edit().putBoolean(MusicAnimationPolicy.KEY_OPEN, false).apply()
        assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertTrue(MusicAnimationPolicy.shouldAnimateClose(p))
        p.edit().putBoolean(MusicAnimationPolicy.KEY_CLOSE, false).apply()
        assertFalse(MusicAnimationPolicy.shouldAnimateClose(p))
        p.edit().putBoolean(MusicAnimationPolicy.KEY_OPEN, true).apply()
        assertTrue(MusicAnimationPolicy.shouldAnimateOpen(p))
    }

    @Test fun globalDisableAllAnimationsOverridesBothManualSwitches() {
        val p = MemoryPrefs().apply {
            map[MusicAnimationPolicy.KEY_OPEN] = true
            map[MusicAnimationPolicy.KEY_CLOSE] = true
            map[MusicAnimationPolicy.KEY_ALL_OFF] = true
        }
        assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertFalse(MusicAnimationPolicy.shouldAnimateClose(p))
    }

    @Test fun lowPerformanceModeOverridesBothManualSwitches() {
        val p = MemoryPrefs().apply {
            map[MusicAnimationPolicy.KEY_OPEN] = true
            map[MusicAnimationPolicy.KEY_CLOSE] = true
            map[MusicAnimationPolicy.KEY_LOW_PERF] = true
        }
        assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertFalse(MusicAnimationPolicy.shouldAnimateClose(p))
    }

    @Test fun duplicateBackSoftkeyAndHangupCloseRequestsAreSwallowed() {
        val guard = MusicAnimationPolicy.CloseGuard()
        assertTrue(guard.beginClose())
        assertFalse("second Back during close", guard.beginClose())
        assertFalse("softkey during close", guard.beginClose())
        assertFalse("hang-up during close", guard.beginClose())
        assertTrue(guard.complete())
        assertFalse("duplicate dismissal callback", guard.complete())
        assertFalse("closed page cannot restart close", guard.beginClose())
    }

    @Test fun interruptedCloseCanBeRetriedExactlyOnce() {
        val guard = MusicAnimationPolicy.CloseGuard()
        assertTrue(guard.beginClose())
        guard.cancel()
        assertFalse(guard.closed)
        assertTrue(guard.beginClose())
        assertTrue(guard.complete())
        assertFalse(guard.beginClose())
    }

    @Test fun oldMusicOverridesDoNotChangeTheAppSwitches() {
        val p = MemoryPrefs()
        p.edit().putBoolean("garaho.music.openAnim", true).putBoolean("garaho.music.closeAnim", false)
            .putBoolean("motion.openEnabled", false).putBoolean("motion.closeEnabled", true).apply()
        assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertTrue(MusicAnimationPolicy.shouldAnimateClose(p))
    }
}
