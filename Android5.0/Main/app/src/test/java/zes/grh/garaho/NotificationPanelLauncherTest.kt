package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notification panel choice persistence + Kyocera/native fallback decision contract. */
class NotificationPanelLauncherTest {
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

    @Test fun defaultModeIsAndroidNativeAndUnknownValuesAreSafe() {
        val p = MemoryPrefs()
        assertEquals(NotificationPanelLauncher.MODE_ANDROID_NATIVE, NotificationPanelLauncher.mode(p))
        for (raw in listOf(-7, 2, 99, Int.MIN_VALUE, Int.MAX_VALUE)) {
            p.edit().putInt(NotificationPanelLauncher.PREFS_KEY, raw).apply()
            assertEquals(NotificationPanelLauncher.MODE_ANDROID_NATIVE, NotificationPanelLauncher.mode(p))
        }
        p.edit().putInt(NotificationPanelLauncher.PREFS_KEY, NotificationPanelLauncher.MODE_KYOCERA_OEM).apply()
        assertEquals(NotificationPanelLauncher.MODE_KYOCERA_OEM, NotificationPanelLauncher.mode(p))
    }

    @Test fun modePersistsUnderStableBackupKeyAndCycles() {
        val p = MemoryPrefs()
        NotificationPanelLauncher.setMode(p, NotificationPanelLauncher.MODE_KYOCERA_OEM)
        assertEquals("garaho.notif.panel", NotificationPanelLauncher.PREFS_KEY)
        assertEquals(1, p.getInt("garaho.notif.panel", -1))
        assertEquals(NotificationPanelLauncher.MODE_KYOCERA_OEM, NotificationPanelLauncher.nextMode(p, 1))
        assertEquals(NotificationPanelLauncher.MODE_ANDROID_NATIVE, NotificationPanelLauncher.nextMode(p, -1))
        assertEquals(0, p.getInt("garaho.notif.panel", -1))
    }

    @Test fun kyoceraAttemptFallsBackToNativeWhenUnavailableOrBlocked() {
        assertEquals(
            listOf(NotificationPanelLauncher.MODE_KYOCERA_OEM, NotificationPanelLauncher.MODE_ANDROID_NATIVE),
            NotificationPanelLauncher.attemptOrder(NotificationPanelLauncher.MODE_KYOCERA_OEM, kyoceraLaunchable = true)
        )
        assertEquals(
            listOf(NotificationPanelLauncher.MODE_ANDROID_NATIVE),
            NotificationPanelLauncher.attemptOrder(NotificationPanelLauncher.MODE_KYOCERA_OEM, kyoceraLaunchable = false)
        )
        // Native mode never tries the OEM component even when present.
        assertEquals(
            listOf(NotificationPanelLauncher.MODE_ANDROID_NATIVE),
            NotificationPanelLauncher.attemptOrder(NotificationPanelLauncher.MODE_ANDROID_NATIVE, kyoceraLaunchable = true)
        )
        assertEquals(
            listOf(NotificationPanelLauncher.MODE_ANDROID_NATIVE),
            NotificationPanelLauncher.attemptOrder(12345, kyoceraLaunchable = true)
        )
    }

    @Test fun exportedAndPermissionEligibilityMatchesThirdPartyLaunchRules() {
        assertTrue(NotificationPanelLauncher.isLaunchable(true, null, false))
        assertTrue(NotificationPanelLauncher.isLaunchable(true, "", false))
        assertTrue(NotificationPanelLauncher.isLaunchable(true, "x", true))
        assertFalse("non-exported component must never be considered launchable",
            NotificationPanelLauncher.isLaunchable(false, null, true))
        assertFalse("unheld permission would SecurityException → must fall back",
            NotificationPanelLauncher.isLaunchable(true, "android.permission.STATUS_BAR_SERVICE", false))
    }

    @Test fun verifiedKyoceraComponentIsExactSystemUiNotificationActivity() {
        // ComponentName getters are Android framework stubs on the JVM; assert the exact live
        // ADB-verified constants that kyoceraComponent() feeds into ComponentName(...).
        assertEquals("com.android.systemui", NotificationPanelLauncher.KYOCERA_PACKAGE)
        assertEquals("com.android.systemui.statusbar.NotificationActivity", NotificationPanelLauncher.KYOCERA_CLASS)
        assertEquals(
            "com.android.systemui/.statusbar.NotificationActivity",
            NotificationPanelLauncher.KYOCERA_PACKAGE + "/." + NotificationPanelLauncher.KYOCERA_CLASS.removePrefix("com.android.systemui.")
        )
    }
}
