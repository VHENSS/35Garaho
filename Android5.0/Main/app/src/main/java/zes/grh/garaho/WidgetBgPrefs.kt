package zes.grh.garaho

import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Pure-JVM per-widget Tile Background configuration for third-party AppWidgets (`widget/<id>`).
 *
 * Stores an explicit independent `enabled` toggle plus `opacity` (0..100%) per widget tile ID
 * inside `tile.widgetBg` JSON so turning Tile Background OFF remembers the user's preferred
 * opacity when turned back ON, and round-trips cleanly through `.vhlbackup`.
 */
object WidgetBgPrefs {
    const val KEY = "tile.widgetBg"
    const val DEFAULT_ENABLED = false
    const val DEFAULT_OPACITY = 85

    data class Config(
        val enabled: Boolean = DEFAULT_ENABLED,
        val opacity: Int = DEFAULT_OPACITY
    )

    // Home.paintTile runs on every frame. Cache just the last immutable JSON value and
    // parsed entries. No listener or Activity/SharedPreferences reference survives a redraw.
    private data class Snapshot(val raw: String, val values: Map<String, Config>)
    @Volatile private var cached = Snapshot("{}", emptyMap())
    private val defaults = Config()

    fun readAll(prefs: SharedPreferences): Map<String, Config> {
        val raw = prefs.getString(KEY, "{}").orEmpty()
        val snapshot = cached
        if (raw == snapshot.raw) return snapshot.values
        val values = parse(raw)
        cached = Snapshot(raw, values)
        return values
    }

    private fun parse(raw: String): Map<String, Config> {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Config>()
        val it = obj.keys()
        while (it.hasNext()) {
            val id = it.next()
            if (!id.startsWith("widget/") || id.length > 64) continue
            val item = obj.optJSONObject(id) ?: continue
            out[id] = Config(
                enabled = item.optBoolean("on", DEFAULT_ENABLED),
                opacity = item.optInt("alpha", DEFAULT_OPACITY).coerceIn(0, 100)
            )
        }
        return java.util.Collections.unmodifiableMap(out)
    }

    fun get(prefs: SharedPreferences, tileId: String, legacyCustomAlpha: Int? = null): Config {
        val map = readAll(prefs)
        map[tileId]?.let { return it }
        if (legacyCustomAlpha != null) {
            return Config(enabled = true, opacity = legacyCustomAlpha.coerceIn(0, 100))
        }
        return defaults
    }

    fun set(prefs: SharedPreferences, tileId: String, config: Config) {
        val raw = prefs.getString(KEY, "{}").orEmpty()
        val obj = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        obj.put(
            tileId,
            JSONObject()
                .put("on", config.enabled)
                .put("alpha", config.opacity.coerceIn(0, 100))
        )
        prefs.edit().putString(KEY, obj.toString()).apply()
    }

    fun remove(prefs: SharedPreferences, tileId: String) {
        val raw = prefs.getString(KEY, "{}").orEmpty()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (obj.has(tileId)) {
            obj.remove(tileId)
            prefs.edit().putString(KEY, obj.toString()).apply()
        }
    }

    /** Returns the effective opacity (0..100) when tile background should be drawn, or `null` when disabled. */
    fun effectiveOpacity(prefs: SharedPreferences, tileId: String, legacyCustomAlpha: Int? = null): Int? {
        val cfg = readAll(prefs)[tileId] ?: return legacyCustomAlpha?.coerceIn(0, 100)
        return if (cfg.enabled) cfg.opacity else null
    }
}
