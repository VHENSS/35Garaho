package zes.grh.widget

import android.content.SharedPreferences
import org.json.JSONArray
import zes.grh.core.grid.Layout
import zes.grh.core.grid.Tile

/**
 * Internal arrangement of a weather or alarm tile.
 *
 * [GRID] is the default and keeps the shared [WidgetGrid] optical alignment:
 * a left icon box and one X baseline for the primary text. [STACK] centres the
 * icon, primary text and helper rows inside the tile. [MINIMAL] shows only the
 * icon and the primary value.
 *
 * The persisted [key] values are stable strings so a fine-grained backup can
 * carry them; an absent or unknown value always falls back to [GRID].
 */
internal enum class WidgetLayoutMode(val key: String) {
    GRID("grid"),
    STACK("stack"),
    MINIMAL("minimal");

    companion object {
        fun parse(raw: String?): WidgetLayoutMode = values().firstOrNull { it.key == raw } ?: GRID
    }
}

/** The three tile sizes shared by the weather and alarm widgets. */
internal enum class WidgetSize(val key: String, val cols: Int, val rows: Int) {
    X2X2("2x2", 2, 2),
    X4X2("4x2", 4, 2),
    X4X4("4x4", 4, 4);

    companion object {
        fun of(cols: Int, rows: Int): WidgetSize = when {
            rows >= 4 -> X4X4
            cols >= 4 -> X4X2
            else -> X2X2
        }
    }
}

/**
 * Reads the span a widget currently occupies from the desktop preferences.
 *
 * The weather renderer only receives pixel dimensions and an `expanded` flag,
 * so its layout preset needs the actual span (2×2 vs 4×2 vs 4×4). Using the
 * same [Layout] as the home grid keeps the preset correct after resizing,
 * resetting or restoring a backup. Never call this from `onDraw`.
 */
internal object WidgetSizes {
    fun current(prefs: SharedPreferences, id: String): WidgetSize {
        val span = currentSpan(prefs, id)
        return WidgetSize.of(span.first, span.second)
    }

    /**
     * The actual tile span in grid cells. Unlike [WidgetSize] this can also be 1x1, which the
     * weather widget treats as its compact default (icon + temperature only).
     */
    fun currentSpan(prefs: SharedPreferences, id: String): Pair<Int, Int> {
        val key = if (prefs.getBoolean("all", false)) "tilesAll" else "tiles"
        val tiles = prefs.getString(key, null)?.let {
            runCatching { Tile.parse(JSONArray(it)) }.getOrNull()
        }
        val tile = tiles?.firstOrNull { it.id == id } ?: return defaultSpan(id)
        val layout = Layout(prefs.getInt("cols", 12), prefs.getInt("rows", 8), prefs.getBoolean("paged", false), prefs.getBoolean("board.infinite", false))
        layout.arrange(listOf(tile))
        val span = layout.spans.firstOrNull()
        return (span?.w ?: tile.w) to (span?.h ?: tile.h)
    }

    private fun defaultSpan(id: String): Pair<Int, Int> = when (id) {
        "weather", "alarm", "clock", "calendar" -> WidgetSize.X4X2.cols to WidgetSize.X4X2.rows
        else -> WidgetSize.X2X2.cols to WidgetSize.X2X2.rows
    }
}
