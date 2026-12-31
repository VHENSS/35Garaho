package zes.grh.ui.settings

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.Home

/**
 * Local named snapshots of desktop layout, spacing, theme, icon labels and the
 * selected wallpaper source/value. Wallpaper images and weather secrets are not
 * copied into a preset. The JSON list lives in the desktop prefs under local_presets.
 */
internal object Presets {
    private val groups = setOf("layout", "margins", "theme", "icons", "wallpaper")
    private val excluded = setOf("local_presets", "readings")
    val keys: Set<String> = BackupCatalog.groups.filter { it.id in groups }
        .flatMap { group -> BackupCatalog.desktopFields(group.leaves.map { it.id }.toSet()) }
        .filter { it !in excluded }.toSet()

    data class Preset(val name: String, val time: Long, val values: JSONObject)

    fun read(p: SharedPreferences): List<Preset> {
        val array = runCatching { JSONArray(p.getString("local_presets", "[]").orEmpty()) }.getOrNull()
            ?: return emptyList()
        val out = ArrayList<Preset>()
        for (i in 0 until array.length()) {
            if (out.size >= Backup.PRESET_LIMIT) break
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val values = obj.optJSONObject("values") ?: continue
            if (name.isEmpty()) continue
            if (runCatching { Backup.decodeFields(values, false) }.isFailure) continue
            out += Preset(name, obj.optLong("time", 0L), values)
        }
        return out
    }

    private fun snapshot(p: SharedPreferences): JSONObject {
        val source = linkedMapOf<String, Any>()
        for (key in keys.sorted()) {
            val value = (if (p.contains(key)) p.all[key] else BackupCatalog.defaultValue(key)) ?: continue
            source[key] = value
        }
        val values = Backup.fieldsJson(source)
        // Validate through the same whitelist as imported presets before persisting.
        Backup.decodeFields(values, false)
        return values
    }

    fun save(p: SharedPreferences, name: String): Boolean {
        val clean = name.trim().take(60)
        if (clean.isEmpty()) return false
        return runCatching {
            val array = JSONArray(p.getString("local_presets", "[]").orEmpty())
            require(array.length() < Backup.PRESET_LIMIT)
            array.put(JSONObject().put("name", clean).put("time", System.currentTimeMillis()).put("values", snapshot(p)))
            val raw = array.toString()
            Backup.validatePresets(raw)
            p.edit().putString("local_presets", raw).apply()
            true
        }.getOrDefault(false)
    }

    fun delete(p: SharedPreferences, index: Int): Boolean = runCatching {
        val array = JSONArray(p.getString("local_presets", "[]").orEmpty())
        if (index !in 0 until array.length()) return false
        val next = JSONArray()
        for (i in 0 until array.length()) if (i != index) next.put(array.get(i))
        val raw = next.toString()
        Backup.validatePresets(raw)
        p.edit().putString("local_presets", raw).apply()
        true
    }.getOrDefault(false)

    fun apply(p: SharedPreferences, preset: Preset): Boolean = runCatching {
        val data = Backup.decodeFields(preset.values, false).filterKeys { it in keys }
        val edit = p.edit()
        for (key in keys) edit.remove(key)
        for ((k, v) in data) when (v) {
            is Int -> edit.putInt(k, v)
            is Boolean -> edit.putBoolean(k, v)
            is String -> edit.putString(k, v)
            is Set<*> -> edit.putStringSet(k, v.filterIsInstance<String>().toSet())
        }
        edit.apply()
        true
    }.getOrDefault(false)
}

/**
 * Open the local preset list. The entry signature is unchanged, but the legacy touch
 * preset flow is replaced by the full-screen keypad-first [PresetKeypadDialog]: D-pad
 * list/apply/save/delete, keypad name entry, confirmations.
 */
fun showPresets(h: Home) {
    PresetKeypadDialog(h).show()
}
