package zes.grh.widget.calendar

import android.content.SharedPreferences

/** First-run defaults are deliberately minimal: date grid only until the user opts in. */
internal data class CalendarStyle(
    var month: Boolean = false, var year: Boolean = false, var list: Boolean = false,
    var size: Int = 100, var edge: Int = 0, var align: Int = 1, var x: Int = 0, var y: Int = 0,
    /** 4×2 content: [WIDE_CALENDAR_ONLY] month grid, or [WIDE_AGENDA_ONLY] event list. */
    var wideMode: Int = WIDE_CALENDAR_ONLY
) {
    fun save(edit: SharedPreferences.Editor) = edit
        .putBoolean("widgets.calendar.month", month).putBoolean("widgets.calendar.year", year)
        .putBoolean("widgets.calendar.list", list).putInt("widgets.calendar.size", size)
        .putInt("widgets.calendar.edge", edge).putInt("widgets.calendar.align", align)
        .putInt("widgets.calendar.x", x).putInt("widgets.calendar.y", y)
        .putInt(KEY_WIDE_MODE, wideMode)

    companion object {
        const val WIDE_CALENDAR_ONLY = 0
        const val WIDE_AGENDA_ONLY = 1
        const val KEY_WIDE_MODE = "widgets.calendar.wideMode"

        fun read(p: SharedPreferences) = CalendarStyle(
            p.getBoolean("widgets.calendar.month", false), p.getBoolean("widgets.calendar.year", false),
            p.getBoolean("widgets.calendar.list", false), p.getInt("widgets.calendar.size", 100).coerceIn(50, 200),
            p.getInt("widgets.calendar.edge", 0).coerceIn(0, 3), p.getInt("widgets.calendar.align", 1).coerceIn(0, 2),
            p.getInt("widgets.calendar.x", 0).coerceIn(-100, 100), p.getInt("widgets.calendar.y", 0).coerceIn(-100, 100),
            p.getInt(KEY_WIDE_MODE, WIDE_CALENDAR_ONLY).coerceIn(WIDE_CALENDAR_ONLY, WIDE_AGENDA_ONLY)
        )
    }
}

/**
 * Relative geometry shared by the live preview, widget and event hit testing.
 *
 * A 4×2 tile is never split side by side: [grid] is either the full-width month
 * grid ([WIDE_CALENDAR_ONLY]) or off, while [agendaOnly] draws the list across
 * the usable tile ([WIDE_AGENDA_ONLY]). 4×4 keeps its bottom list and 2×2 never
 * has one. List rows and hit-testing both derive from the same list geometry.
 */
internal class CalendarLayout {
    var wide = false
    /** 4×2 agenda-only: no date grid; the agenda list fills the usable tile. */
    var agendaOnly = false
    /** True when an agenda list is drawn for this tile. */
    var list = false
    /** True when the month date grid is drawn for this tile. */
    var grid = true
    var left = 0f
    var width = 0f
    var top = 0f
    var bottom = 0f
    var weekdays = 0f
    var titleLeft = 0f
    var titleWidth = 0f
    var titleTop = 0f
    var titleBottom = 0f
    var titleY = 0f
    var titleScale = 0f
    /** Agenda list column, normalised to tile width. */
    var listLeft = 0f
    var listWidth = 0f
    /** Agenda rows are centred at (listTop + (i + .5) * listStep) * h. */
    var listTop = 0f
    var listStep = 0f
    var listCount = 0
    /** Vertical centre of the empty / permission message, normalised to tile height. */
    var listMessageY = 0f

    fun arrange(style: CalendarStyle, cols: Int, rows: Int, enabled: Boolean) {
        wide = cols > rows
        // Agenda-only is a 4×2 mode that needs both the system events and the list switch on.
        agendaOnly = wide && style.wideMode == CalendarStyle.WIDE_AGENDA_ONLY && enabled && style.list
        list = if (wide) agendaOnly else enabled && style.list && cols == 4 && rows == 4
        grid = !agendaOnly
        left = if (wide) 0.025f else 0.045f
        width = 1f - 2f * left
        bottom = if (!wide && list) 0.724f else 0.955f
        top = 0.132f
        weekdays = 0.079f
        titleLeft = left
        titleWidth = width
        titleTop = 0.025f
        titleBottom = bottom
        titleY = (titleTop + titleBottom) / 2
        titleScale = style.size * 0.00096f
        if (agendaOnly) {
            arrangeAgenda(style)
            return
        }
        if (list) {
            // 4×4 bottom list; same rows as before.
            listLeft = 0.052f
            listWidth = 0.896f
            listTop = 0.766f
            listStep = 0.093f
            listCount = 2
            listMessageY = 0.855f
        }
        if (!style.month && !style.year) return
        val band = 0.126f + (style.size - 100) * 0.0009f
        when (style.edge) {
            0 -> {
                top += band
                weekdays += band
                titleY = 0.039f + band * 0.5f
                titleBottom = weekdays - 0.039f
            }
            1 -> {
                titleY = bottom - band * 0.5f
                titleTop = bottom - band + 0.005f
                bottom -= band + 0.014f
            }
            else -> {
                val share = if (style.month && style.year) 0.37f else 0.30f
                titleWidth = width * share
                val gutter = width * 0.035f
                width -= titleWidth + gutter
                if (style.edge == 2) left += titleWidth + gutter
                else titleLeft += width + gutter
            }
        }
    }

    /**
     * 4×2 agenda-only: the list spans the usable tile. A compact month/year
     * heading keeps the top band when the user enabled either title part.
     */
    private fun arrangeAgenda(style: CalendarStyle) {
        left = 0.045f
        width = 0.91f
        top = 0.10f
        bottom = 0.955f
        weekdays = 0.079f
        titleLeft = left
        titleWidth = width
        titleTop = 0.03f
        titleBottom = 0.205f
        titleY = (titleTop + titleBottom) / 2
        if (style.month || style.year) top = 0.255f
        listLeft = left
        listWidth = width
        listTop = top
        listStep = 0.20f
        listCount = ((bottom - listTop) / listStep).toInt().coerceIn(1, 4)
        listMessageY = (listTop + bottom) / 2
    }

    fun dayAt(x: Float, y: Float, month: Month): Int? {
        if (!grid) return null
        if (x < left || x >= left + width || y < top || y >= bottom) return null
        val col = ((x - left) * 7 / width).toInt()
        val row = ((y - top) * month.lines / (bottom - top)).toInt()
        val index = row * 7 + col - month.leading
        return if (index in 0 until month.count) index else null
    }

    /** True inside the agenda list area. The whole tile is the list in 4×2 agenda-only mode. */
    fun inList(x: Float, y: Float): Boolean = when {
        !list -> false
        agendaOnly -> true
        else -> y >= 0.745f
    }

    /** Index into the agenda rows at a normalised point, or null when no row sits there. */
    fun eventAt(x: Float, y: Float): Int? {
        if (!list || !inList(x, y)) return null
        if (y < listTop || y >= listTop + listCount * listStep) return null
        val index = ((y - listTop) / listStep).toInt()
        return if (index in 0 until listCount) index else null
    }

    /** The range extends only to the edge of the reserved band, never over a date. */
    fun move(center: Float, low: Float, high: Float, delta: Int): Float {
        if (low >= high) return (low + high) / 2
        val origin = center.coerceIn(low, high)
        return origin + (if (delta < 0) origin - low else high - origin) * delta / 100f
    }
}
