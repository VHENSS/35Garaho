package zes.grh.widget

import android.content.SharedPreferences

/**
 * Inner margins for every widget surface plus one-tap "follow another widget".
 * Values are dp per edge (0..80); a non-blank follow source overrides the widget's
 * own values and resolves through at most five links, so followers update live.
 */
object WidgetSpacing {
    val IDS = listOf("clock", "calendar", "alarm", "weather", "music", "controls")
    val EDGES = listOf("left", "top", "right", "bottom")
    const val DEFAULT_DP = 0
    const val MAX_DP = 80

    fun key(id: String, edge: String) = "widgets.padding.$id.$edge"
    fun followKey(id: String) = "widgets.padding.$id.follow"

    /** Resolve to left/top/right/bottom dp; cycles and unknown followers fall back safely. */
    fun resolve(prefs: SharedPreferences, id: String): IntArray {
        var current = id
        var steps = 0
        while (steps++ < IDS.size) {
            val next = prefs.getString(followKey(current), "").orEmpty()
            if (next.isBlank() || next == current || next !in IDS) break
            current = next
        }
        return IntArray(4) { i -> prefs.getInt(key(current, EDGES[i]), DEFAULT_DP).coerceIn(0, MAX_DP) }
    }

    fun changed(prefs: SharedPreferences, id: String) = prefs.getBoolean("widgets.padding.$id.changed", false)
}
