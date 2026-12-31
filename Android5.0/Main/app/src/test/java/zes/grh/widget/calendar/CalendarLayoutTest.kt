package zes.grh.widget.calendar

import org.junit.Assert.*
import org.junit.Test
import java.util.GregorianCalendar
import java.util.Locale

class CalendarLayoutTest {
    private val now = GregorianCalendar(2026, 11, 22, 10, 0).timeInMillis
    private val month = Month(now, true, emptySet(), Locale.SIMPLIFIED_CHINESE)

    @Test fun eachTitlePartCanBeHiddenWithoutLeavingAnEmptyHeader() {
        val style = CalendarStyle(month = true, year = true, list = true)
        val area = CalendarLayout()
        area.arrange(style, 4, 4, true)
        assertEquals(.258f, area.top, .001f)
        assertEquals(.102f, area.titleY, .001f)
        assertEquals(.724f, area.bottom, .001f)
        assertEquals("2026年 12月", month.heading(style))
        style.month = false
        assertEquals("2026年", month.heading(style))
        style.month = true
        style.year = false
        assertEquals("12月", month.heading(style))
        style.month = false
        assertEquals("", month.heading(style))
        area.arrange(style, 4, 4, true)
        assertTrue(area.top < .2f)
    }

    @Test fun closingAgendaRecoversListSpaceWithoutWideSideBySideList() {
        val area = CalendarLayout()
        val style = CalendarStyle(month = true, year = true, list = true)
        area.arrange(style, 4, 4, true)
        assertTrue(area.list)
        assertEquals(.724f, area.bottom, .001f)
        assertEquals(.91f, area.width, .001f)
        assertTrue(area.inList(.5f, .9f))
        style.list = false
        area.arrange(style, 4, 4, true)
        assertFalse(area.list)
        assertEquals(.955f, area.bottom, .001f)
        assertFalse(area.inList(.5f, .9f))
        // The old 4×2 side-by-side list is gone: the list switch alone never reserves half the tile.
        style.list = true
        area.arrange(style, 4, 2, true)
        assertFalse(area.list)
        assertFalse(area.agendaOnly)
        assertEquals(.95f, area.width, .001f)
        assertFalse(area.inList(.7f, .3f))
        area.arrange(CalendarStyle(), 4, 2, false)
        assertFalse(area.list)
        assertEquals(.95f, area.width, .001f)
    }

    @Test fun defaultsShowOnlyTheMinimalDateGrid() {
        val style = CalendarStyle()
        assertFalse(style.year)
        assertFalse(style.month)
        assertFalse(style.list)
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, style.wideMode)
        assertEquals("", month.heading(style))
        val area = CalendarLayout()
        for ((cols, rows) in listOf(2 to 2, 4 to 2, 4 to 4)) {
            area.arrange(style, cols, rows, true)
            assertFalse(area.list)
            assertFalse(area.agendaOnly)
            assertTrue(area.grid)
            val wide = cols > rows
            assertEquals(if (wide) .025f else .045f, area.left, .001f)
            assertEquals(if (wide) .95f else .91f, area.width, .001f)
            assertEquals(.132f, area.top, .001f)
            assertEquals(.955f, area.bottom, .001f)
            assertEquals(.079f, area.weekdays, .001f)
            for (i in 0 until month.count) {
                val at = month.leading + i
                val x = area.left + area.width * (at % 7 + .5f) / 7f
                val y = area.top + (area.bottom - area.top) * (at / 7 + .5f) / month.lines
                assertEquals(i, area.dayAt(x, y, month))
            }
        }
    }

    @Test fun wideModeShowsEitherCalendarOrAgendaButNeverBoth() {
        val area = CalendarLayout()
        val calendarOnly = CalendarStyle(wideMode = CalendarStyle.WIDE_CALENDAR_ONLY)
        area.arrange(calendarOnly, 4, 2, true)
        assertTrue(area.wide)
        assertTrue(area.grid)
        assertFalse(area.agendaOnly)
        assertFalse(area.list)
        assertEquals(.025f, area.left, .001f)
        assertEquals(.95f, area.width, .001f)
        assertFalse(area.inList(.5f, .3f))
        assertFalse(area.inList(.7f, .9f))
        for (i in 0 until month.count) {
            val at = month.leading + i
            val x = area.left + area.width * (at % 7 + .5f) / 7f
            val y = area.top + (area.bottom - area.top) * (at / 7 + .5f) / month.lines
            assertFalse(area.inList(x, y))
            assertEquals(i, area.dayAt(x, y, month))
        }

        val agendaOnly = CalendarStyle(list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY)
        area.arrange(agendaOnly, 4, 2, true)
        assertTrue(area.wide)
        assertTrue(area.agendaOnly)
        assertTrue(area.list)
        assertFalse(area.grid)
        assertEquals(.045f, area.left, .001f)
        assertEquals(.91f, area.width, .001f)
        assertEquals(.10f, area.listTop, .001f)
        assertEquals(4, area.listCount)
        assertTrue(area.listTop + area.listCount * area.listStep <= .955f + .001f)
        assertTrue(area.inList(.5f, .5f))
        // No invisible date grid: a 4×2 agenda-only tile never returns a day.
        for (x in listOf(.02f, .1f, .5f, .9f, .98f)) for (y in listOf(.02f, .2f, .5f, .9f, .98f)) {
            assertNull(area.dayAt(x, y, month))
        }
        assertNull(area.eventAt(.5f, area.listTop / 2f))
        assertEquals(0, area.eventAt(.5f, area.listTop + area.listStep * .5f))
        assertEquals(1, area.eventAt(.5f, area.listTop + area.listStep * 1.5f))
        assertEquals(area.listCount - 1, area.eventAt(.5f, area.listTop + area.listStep * (area.listCount - .5f)))
        assertNull(area.eventAt(.5f, area.listTop + area.listStep * (area.listCount + .5f)))
    }

    @Test fun wideAgendaNeedsEventsAndListAndKeepsCompactTitle() {
        val area = CalendarLayout()
        // System events off: fall back to the month grid, never an empty agenda-only tile.
        area.arrange(CalendarStyle(list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY), 4, 2, false)
        assertFalse(area.agendaOnly)
        assertFalse(area.list)
        assertTrue(area.grid)
        assertEquals(.95f, area.width, .001f)
        // Event list off: the 4×2 tile falls back to the calendar as well.
        area.arrange(CalendarStyle(list = false, wideMode = CalendarStyle.WIDE_AGENDA_ONLY), 4, 2, true)
        assertFalse(area.agendaOnly)
        assertFalse(area.list)
        assertTrue(area.grid)
        assertEquals(.95f, area.width, .001f)

        val titled = CalendarStyle(month = true, list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY)
        area.arrange(titled, 4, 2, true)
        assertTrue(area.agendaOnly)
        assertFalse(area.grid)
        assertEquals(3, area.listCount)
        assertEquals(.255f, area.listTop, .001f)
        assertTrue(area.titleBottom <= area.listTop)
        assertTrue(area.listTop + area.listCount * area.listStep <= .955f + .001f)
        assertNull(area.dayAt(.5f, .5f, month))

        // 4×4 and 2×2 keep their previous behaviour regardless of the 4×2 content mode.
        area.arrange(CalendarStyle(list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY), 4, 4, true)
        assertFalse(area.agendaOnly)
        assertTrue(area.grid)
        assertTrue(area.list)
        assertEquals(.724f, area.bottom, .001f)
        assertEquals(.91f, area.width, .001f)
        area.arrange(CalendarStyle(list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY), 2, 2, true)
        assertFalse(area.agendaOnly)
        assertTrue(area.grid)
        assertFalse(area.list)
        assertEquals(.955f, area.bottom, .001f)
    }

    @Test fun everyDateRemainsClickableAtAllEdgesAndSizeExtremes() {
        val area = CalendarLayout()
        for ((cols, rows) in listOf(2 to 2, 4 to 2, 4 to 4)) {
            for (edge in 0..3) for (size in listOf(50, 100, 200)) for (list in listOf(false, true)) {
                area.arrange(CalendarStyle(size = size, edge = edge, list = list), cols, rows, true)
                assertTrue(area.width > 0f && area.weekdays < area.top && area.top < area.bottom)
                for (i in 0 until month.count) {
                    val at = month.leading + i
                    val x = area.left + area.width * (at % 7 + .5f) / 7f
                    val y = area.top + (area.bottom - area.top) * (at / 7 + .5f) / month.lines
                    assertFalse(area.inList(x, y))
                    assertEquals(i, area.dayAt(x, y, month))
                }
            }
        }
        assertEquals(3f, area.move(6f, 3f, 10f, -100), .001f)
        assertEquals(10f, area.move(6f, 3f, 10f, 100), .001f)
    }
}
