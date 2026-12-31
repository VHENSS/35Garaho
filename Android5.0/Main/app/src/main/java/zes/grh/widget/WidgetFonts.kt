package zes.grh.widget

import android.content.SharedPreferences
import android.graphics.Typeface
import zes.grh.core.theme.FontManager

/**
 * Per-part typeface overrides for widgets that are not the clock's block editor.
 * Every role resolves with no allocation: [resolve] returns an existing Typeface.
 * 0 = follow the global font (default), 1 = bundled VHENSSans, 2 = system sans,
 * 3 = system serif, 4 = system monospace, 5 = imported user font (falls back when absent).
 */
object WidgetFonts {
    const val GLOBAL = 0
    const val BUNDLED = 1
    const val SANS = 2
    const val SERIF = 3
    const val MONO = 4
    const val IMPORTED = 5

    /** Widget id → independent text roles. Clock stays driven by its own block editor. */
    val parts: Map<String, List<String>> = linkedMapOf(
        "calendar" to listOf("title", "weekday", "day", "agenda"),
        "weather" to listOf("value", "city", "status", "details"),
        "alarm" to listOf("time", "weekday", "countdown"),
        "music" to listOf("caption")
    )

    private val keys = parts.mapValues { (widget,roles) ->
        roles.associateWith { "widgets.font.$widget.$it" }
    }
    fun key(widget:String, part:String) = keys[widget]?.get(part) ?: "widgets.font.$widget.$part"

    fun allKeys(): List<String> = parts.flatMap { (w, ps) -> ps.map { key(w, it) } }

    fun option(prefs: SharedPreferences, widget: String, part: String): Int =
        prefs.getInt(key(widget, part), GLOBAL).coerceIn(GLOBAL, IMPORTED)

    fun resolve(prefs: SharedPreferences?, widget: String, part: String, global: Typeface): Typeface {
        if (prefs == null) return global
        return when (prefs.getInt(key(widget, part), GLOBAL)) {
            BUNDLED -> FontManager.original ?: global
            SANS -> Typeface.SANS_SERIF
            SERIF -> Typeface.SERIF
            MONO -> Typeface.MONOSPACE
            IMPORTED -> FontManager.imported ?: global
            else -> global
        }
    }
}
