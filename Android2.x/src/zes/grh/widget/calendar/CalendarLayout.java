package zes.grh.widget.calendar;

import zes.grh.compat.Compat;

/**
 * Relative geometry shared by the live preview, widget and event hit testing.
 *
 * A 4x2 tile is never split side by side: {@link #grid} is either the full-width month
 * grid ({@link CalendarStyle#WIDE_CALENDAR_ONLY}) or off, while {@link #agendaOnly} draws
 * the list across the usable tile ({@link CalendarStyle#WIDE_AGENDA_ONLY}). 4x4 keeps its
 * bottom list and 2x2 never has one. List rows and hit-testing both derive from the same
 * list geometry.
 */
public final class CalendarLayout {
    public boolean wide = false;
    /** 4x2 agenda-only: no date grid; the agenda list fills the usable tile. */
    public boolean agendaOnly = false;
    /** True when an agenda list is drawn for this tile. */
    public boolean list = false;
    /** True when the month date grid is drawn for this tile. */
    public boolean grid = true;
    public float left = 0f;
    public float width = 0f;
    public float top = 0f;
    public float bottom = 0f;
    public float weekdays = 0f;
    public float titleLeft = 0f;
    public float titleWidth = 0f;
    public float titleTop = 0f;
    public float titleBottom = 0f;
    public float titleY = 0f;
    public float titleScale = 0f;
    /** Agenda list column, normalised to tile width. */
    public float listLeft = 0f;
    public float listWidth = 0f;
    /** Agenda rows are centred at (listTop + (i + .5) * listStep) * h. */
    public float listTop = 0f;
    public float listStep = 0f;
    public int listCount = 0;
    /** Vertical centre of the empty / permission message, normalised to tile height. */
    public float listMessageY = 0f;

    public void arrange(CalendarStyle style, int cols, int rows, boolean enabled) {
        wide = cols > rows;
        // Agenda-only is a 4x2 mode that needs both the system events and the list switch on.
        agendaOnly = wide && style.wideMode == CalendarStyle.WIDE_AGENDA_ONLY && enabled && style.list;
        list = wide ? agendaOnly : (enabled && style.list && cols == 4 && rows == 4);
        grid = !agendaOnly;
        left = wide ? 0.025f : 0.045f;
        width = 1f - 2f * left;
        bottom = (!wide && list) ? 0.724f : 0.955f;
        top = 0.132f;
        weekdays = 0.079f;
        titleLeft = left;
        titleWidth = width;
        titleTop = 0.025f;
        titleBottom = bottom;
        titleY = (titleTop + titleBottom) / 2f;
        titleScale = style.size * 0.00096f;
        if (agendaOnly) {
            arrangeAgenda(style);
            return;
        }
        if (list) {
            // 4x4 bottom list; same rows as before.
            listLeft = 0.052f;
            listWidth = 0.896f;
            listTop = 0.766f;
            listStep = 0.093f;
            listCount = 2;
            listMessageY = 0.855f;
        }
        if (!style.month && !style.year) return;
        float band = 0.126f + (style.size - 100) * 0.0009f;
        switch (style.edge) {
            case 0:
                top += band;
                weekdays += band;
                titleY = 0.039f + band * 0.5f;
                titleBottom = weekdays - 0.039f;
                break;
            case 1:
                titleY = bottom - band * 0.5f;
                titleTop = bottom - band + 0.005f;
                bottom -= band + 0.014f;
                break;
            default: {
                float share = (style.month && style.year) ? 0.37f : 0.30f;
                titleWidth = width * share;
                float gutter = width * 0.035f;
                width -= titleWidth + gutter;
                if (style.edge == 2) left += titleWidth + gutter;
                else titleLeft += width + gutter;
                break;
            }
        }
    }

    /**
     * 4x2 agenda-only: the list spans the usable tile. A compact month/year
     * heading keeps the top band when the user enabled either title part.
     */
    private void arrangeAgenda(CalendarStyle style) {
        left = 0.045f;
        width = 0.91f;
        top = 0.10f;
        bottom = 0.955f;
        weekdays = 0.079f;
        titleLeft = left;
        titleWidth = width;
        titleTop = 0.03f;
        titleBottom = 0.205f;
        titleY = (titleTop + titleBottom) / 2f;
        if (style.month || style.year) top = 0.255f;
        listLeft = left;
        listWidth = width;
        listTop = top;
        listStep = 0.20f;
        listCount = Compat.clamp((int) ((bottom - listTop) / listStep), 1, 4);
        listMessageY = (listTop + bottom) / 2f;
    }

    /** Day index (0..month.count-1) at a normalised point, or -1 when outside. */
    public int dayAt(float x, float y, Month month) {
        if (!grid) return -1;
        if (x < left || x >= left + width || y < top || y >= bottom) return -1;
        int col = (int) ((x - left) * 7f / width);
        int row = (int) ((y - top) * month.lines / (bottom - top));
        int index = row * 7 + col - month.leading;
        return (index >= 0 && index < month.count) ? index : -1;
    }

    /** True inside the agenda list area. The whole tile is the list in 4x2 agenda-only mode. */
    public boolean inList(float x, float y) {
        if (!list) return false;
        if (agendaOnly) return true;
        return y >= 0.745f;
    }

    /** Index into the agenda rows at a normalised point, or -1 when no row sits there. */
    public int eventAt(float x, float y) {
        if (!list || !inList(x, y)) return -1;
        if (y < listTop || y >= listTop + listCount * listStep) return -1;
        int index = (int) ((y - listTop) / listStep);
        return (index >= 0 && index < listCount) ? index : -1;
    }

    /** The range extends only to the edge of the reserved band, never over a date. */
    public float move(float center, float low, float high, int delta) {
        if (low >= high) return (low + high) / 2f;
        float origin = Compat.clamp(center, low, high);
        return origin + (delta < 0 ? origin - low : high - origin) * delta / 100f;
    }
}
