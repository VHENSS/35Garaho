package zes.grh.ui.settings

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.ui.launcher.Home

/**
 * Small undo history for settings commits. Before a Save applies, the previous values
 * are recorded; "Restore previous version" reapplies the latest snapshot and consumes
 * it. Kept in the local SharedPreferences as JSON (at most 5 snapshots).
 */
object SettingsHistory {
    internal const val KEY = "settings_history"
    private const val MAX = 5

    private const val LIMIT = 512 * 1024
    private const val ENTRY_LIMIT = 128 * 1024

    /** Old builds serialized history inside itself. Discard only unusable undo data. */
    fun trimLegacy(prefs: SharedPreferences) {
        val raw = prefs.all[KEY] ?: return
        if (raw !is String || raw.length > LIMIT) prefs.edit().remove(KEY).apply()
    }

    private fun previous(raw: String): JSONArray {
        if (raw.length > LIMIT) return JSONArray()
        val parsed = runCatching { JSONArray(raw) }.getOrNull() ?: return JSONArray()
        val clean = JSONArray()
        for (i in 0 until minOf(parsed.length(), MAX)) {
            val entry = parsed.optJSONObject(i) ?: continue
            val fields = entry.optJSONObject("prefs") ?: continue
            fields.remove(KEY)
            fields.remove("local_presets")
            if (fields.length() > 0) clean.put(entry)
        }
        return clean
    }

    fun recordCurrent(home: Home) = record(home,home.p.all)

    internal fun append(raw: String, values: Map<String, Any?>): String? {
        val fields = JSONObject()
        var budget = ENTRY_LIMIT
        for ((key,value) in values) {
            // Exclude history and the independent local preset library from every snapshot.
            if (key == KEY || key == "local_presets" || value == null) continue
            budget -= key.length + 12
            when(value) {
                is String -> budget -= value.length
                is Set<*> -> for (s in value) budget -= (s as? String)?.length?.plus(3) ?: 0
            }
            if (budget < 0) return null
            when(value) {
                is Set<*> -> fields.put(key,JSONArray(value.toList()))
                is Float -> if (value.isFinite()) fields.put(key,value.toDouble()) else return null
                else -> fields.put(key,value)
            }
        }
        if (fields.length()==0) return null
        val item = JSONObject().put("time",System.currentTimeMillis()).put("prefs",fields)
        val history=previous(raw)
        val result=JSONArray().put(item)
        var size=item.toString().length + 2
        if (size > ENTRY_LIMIT) return null
        for (i in 0 until minOf(history.length(),MAX-1)) {
            val old=history.getJSONObject(i)
            size+=old.toString().length+1
            if (size > LIMIT) break
            result.put(old)
        }
        return result.toString()
    }

    fun record(home: Home, previous: Map<String, Any?>) {
        val next = append(home.p.all[KEY] as? String ?: "[]",previous) ?: return
        home.p.edit().putString(KEY,next).apply()
    }

    /** Restore the latest snapshot, consume it, and refresh the home surfaces. */
    fun restoreLatest(home: Home): Boolean {
        val arr = previous(home.p.all[KEY] as? String ?: "[]")
        if (arr.length() == 0) return false
        val entry = arr.getJSONObject(0)
        val prefs = entry.optJSONObject("prefs") ?: JSONObject()
        val e = home.p.edit()
        for (key in home.p.all.keys) if (key != KEY && key != "local_presets") e.remove(key)
        for (key in prefs.keys()) {
            val v = prefs.get(key)
            when (v) {
                is String -> e.putString(key, v)
                is Int -> e.putInt(key, v)
                is Boolean -> e.putBoolean(key, v)
                is Long -> e.putLong(key, v)
                is Double -> e.putFloat(key, v.toFloat())
                is JSONArray -> e.putStringSet(key, (0 until v.length()).mapNotNull { v.optString(it) }.toSet())
            }
        }
        val rest = JSONArray()
        for (i in 1 until arr.length()) rest.put(arr.get(i))
        e.putString(KEY, rest.toString()).apply()
        home.refresh(); home.changed(); home.board.invalidate()
        return true
    }
}
