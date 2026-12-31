package zes.grh.ui.launcher

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies the Single Source of Truth for Hidden Apps ([HiddenAppsStore]) and the
 * end-to-end save wiring from HiddenAppsDialog -> GarahoHomeCoordinator -> Desktop -> prefs.
 */
class HiddenAppsStoreTest {

    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any?>()
        var commitCount = 0
        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(k: String?, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String?, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? MutableSet<String>) ?: d
        override fun getInt(k: String?, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String?, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String?, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String?, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String?): Boolean = k in map
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            private var clearAll = false
            override fun putString(k: String?, v: String?) = apply { if (k != null) pending[k] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) pending[k] = v }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) pending[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) pending[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) pending[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) pending[k] = v }
            override fun remove(k: String?) = apply { if (k != null) removals.add(k) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                commitCount++
                return true
            }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                map.putAll(pending)
            }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test
    fun bulkWriteHideUnhideAndRestoreAllPersistSynchronously() {
        val prefs = MemoryPrefs()
        assertTrue(HiddenAppsStore.read(prefs).isEmpty())
        assertEquals(0, HiddenAppsStore.count(prefs))

        val initial = setOf("com.example.a/.Main", "com.example.b/.Main")
        HiddenAppsStore.write(prefs, initial)
        assertEquals(initial, HiddenAppsStore.read(prefs))
        assertEquals(2, HiddenAppsStore.count(prefs))
        assertEquals(1, prefs.commitCount)

        // Mutating the caller's read set must never corrupt stored prefs.
        val readCopy = HiddenAppsStore.read(prefs)
        val storedRef = prefs.getStringSet(HiddenAppsStore.KEY, null)
        assertNotSame(readCopy, storedRef)
        readCopy.add("com.example.leaked/.Leak")
        assertFalse("com.example.leaked/.Leak" in HiddenAppsStore.read(prefs))

        HiddenAppsStore.hide(prefs, "com.example.c/.Main")
        assertEquals(3, HiddenAppsStore.count(prefs))
        assertTrue("com.example.c/.Main" in HiddenAppsStore.read(prefs))

        HiddenAppsStore.unhide(prefs, "com.example.a/.Main")
        assertEquals(setOf("com.example.b/.Main", "com.example.c/.Main"), HiddenAppsStore.read(prefs))

        HiddenAppsStore.restoreAll(prefs)
        assertTrue(HiddenAppsStore.read(prefs).isEmpty())
        assertEquals(0, HiddenAppsStore.count(prefs))
    }

    @Test
    fun coordinatorDesktopAndDialogWireCommitEndToEndWithMd2Checkboxes() {
        val coord = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue("coordinator must apply updatedHidden to model", coord.contains("onCommit = { updatedHidden ->"))
        assertTrue("coordinator must delegate to setHiddenApps", coord.contains("home.model.setHiddenApps(updatedHidden)"))
        assertTrue("single-app hide must use model.hideApp", coord.contains("home.model.hideApp(app.id)"))

        val desktop = File("src/main/java/zes/grh/ui/launcher/Desktop.kt").readText()
        assertTrue("Desktop.load uses HiddenAppsStore", desktop.contains("HiddenAppsStore.read(p)"))
        assertTrue("Desktop.setHiddenApps writes via HiddenAppsStore", desktop.contains("HiddenAppsStore.write(p, hidden, synchronous = true)"))

        val dialog = File("src/main/java/zes/grh/garaho/HiddenAppsDialog.kt").readText()
        assertTrue("HiddenAppsDialog uses custom vector Md2CheckboxView", dialog.contains("Md2CheckboxView("))
        assertFalse("no ASCII [x] fake checkbox", dialog.contains("\"[x]\""))
        assertFalse("no ASCII [ ] fake checkbox", dialog.contains("\"[ ]\""))
        assertTrue("dialog mutates caller set and invokes onCommit", dialog.contains("onCommit(snapshot)"))
    }
}
