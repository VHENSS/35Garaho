package zes.grh.ui.launcher

import android.content.SharedPreferences

/**
 * Single Source of Truth for hidden app IDs (`SharedPreferences` key `"hidden"`).
 *
 * Shared identically by:
 *  - App Drawer single-app hide/unhide,
 *  - Hidden Apps Manager bulk Save / Restore All,
 *  - Desktop model load/save (`Desktop.kt`),
 *  - Settings hidden-count readout, and
 *  - `BackupCatalog` export/import.
 *
 * Always writes a fresh defensive [HashSet] copy and flushes synchronously via [commit] on
 * explicit user mutations so Android's `SharedPreferencesImpl` never skips persisting an
 * in-place mutated set reference and changes survive an immediate process force-stop.
 */
object HiddenAppsStore {
    const val KEY = "hidden"

    fun read(prefs: SharedPreferences): MutableSet<String> =
        HashSet(prefs.getStringSet(KEY, emptySet()).orEmpty())

    fun write(prefs: SharedPreferences, ids: Set<String>, synchronous: Boolean = true): Set<String> {
        val snapshot = LinkedHashSet(ids)
        val editor = prefs.edit().putStringSet(KEY, HashSet(snapshot))
        if (synchronous) editor.commit() else editor.apply()
        return snapshot
    }

    fun hide(prefs: SharedPreferences, appId: String): Set<String> {
        val next = read(prefs)
        next.add(appId)
        return write(prefs, next)
    }

    fun unhide(prefs: SharedPreferences, appId: String): Set<String> {
        val next = read(prefs)
        next.remove(appId)
        return write(prefs, next)
    }

    fun restoreAll(prefs: SharedPreferences): Set<String> =
        write(prefs, emptySet())

    fun count(prefs: SharedPreferences): Int = read(prefs).size
}
