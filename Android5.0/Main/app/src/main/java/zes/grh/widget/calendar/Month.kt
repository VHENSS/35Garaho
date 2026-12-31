package zes.grh.widget.calendar

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

internal data class Entry(val id: Long, val begin: Long, val end: Long, val title: String, val time: String)

internal class Agenda(val events: List<Entry> = emptyList(), val days: BooleanArray = BooleanArray(31),
                      val missing: Boolean = false)

/** Local midnight and UTC midnight differ for all-day events, including across DST. */
internal class Month(now: Long, monday: Boolean, holidays: Set<String>, private val locale: Locale) {
    private val cal = GregorianCalendar().apply { timeInMillis = now }
    val today = cal.get(Calendar.DAY_OF_MONTH)
    val count = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    private val first = if (monday) Calendar.MONDAY else Calendar.SUNDAY
    private val header = when (locale.language) {
        "zh", "ja" -> "yyyy年 M月"
        "ko" -> "yyyy년 M월"
        else -> "MMMM yyyy"
    }
    val title = SimpleDateFormat(header, locale).format(cal.time)
    private val monthOnly = SimpleDateFormat(when (locale.language) {
        "ja", "zh" -> "M月"
        "ko" -> "M월"
        else -> "MMMM"
    }, locale).format(cal.time)
    private val yearOnly = SimpleDateFormat(when (locale.language) {
        "ja", "zh" -> "yyyy年"
        "ko" -> "yyyy년"
        else -> "yyyy"
    }, locale).format(cal.time)

    fun heading(style: CalendarStyle) = when {
        style.month && style.year -> title
        style.month -> monthOnly
        style.year -> yearOnly
        else -> ""
    }
    val leading: Int
    val lines: Int
    val weekdays = Array(7) { "" }
    val red = BooleanArray(count)
    val dates = Array(count) { (it + 1).toString() }
    val starts = LongArray(count + 8)
    private val utc = LongArray(count + 8)
    private val zone = cal.timeZone

    init {
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        leading = (cal.get(Calendar.DAY_OF_WEEK) - first + 7) % 7
        lines = (leading + count + 6) / 7
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val symbols = java.text.DateFormatSymbols(locale)
        for (i in starts.indices) {
            val instant = cal.timeInMillis
            starts[i] = instant
            utc[i] = instant + zone.getOffset(instant)
            val day = cal.get(Calendar.DAY_OF_WEEK)
            if (i < 7) {
                // Full locale short forms: Sun / Mon / Mo. / пн / Th 2 / Да …
                val label = symbols.shortWeekdays[day].trim()
                // CJK calendars traditionally use the one-character weekday (一 / 月 / 월).
                // Other languages keep their own short form: Mon, Mo., пн, Th 2, Да ...
                weekdays[(i + leading) % 7] = if (locale.language in setOf("zh", "ja", "ko")) {
                    label.takeLast(1)
                } else label
            }
            if (i < count) {
                val key = fmt.format(cal.time)
                red[i] = day == Calendar.SATURDAY || day == Calendar.SUNDAY ||
                    key in holidays || key.substring(5) in holidays
            }
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
    }

    fun restColumn(i: Int): Boolean {
        val d = (i + first - 1) % 7
        return d == 0 || d == 6
    }

    /** Instances supplies expanded occurrences and the corresponding Events columns. */
    fun query(resolver: ContentResolver, now: Long, untitled: String, allDayLabel: String): Agenda {
        val uri = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, minOf(starts.first(), utc.first()))
        ContentUris.appendId(uri, max(starts.last(), utc.last()))
        val projection = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END,
            Events.TITLE, Events.ALL_DAY)
        val days = BooleanArray(31)
        val list = ArrayList<Entry>(8)
        val date = SimpleDateFormat("M/d", locale)
        val utcDate = SimpleDateFormat("M/d", locale).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val time = SimpleDateFormat("HH:mm", locale)
        val events = resolver.query(uri.build(), projection, "${Instances.VISIBLE}=1 AND ${Events.DELETED}=0",
            null, "${Instances.BEGIN} ASC") ?: return Agenda(missing = true)
        events.use {
            while (it.moveToNext()) {
                val start = it.getLong(1)
                val end = it.getLong(2)
                val allDay = it.getInt(4) != 0
                val daysAt = if (allDay) utc else starts
                for (day in 0 until count) {
                    if (start < daysAt[day + 1] && max(end, start + 1) > daysAt[day]) days[day] = true
                }
                val current = if (allDay) now + zone.getOffset(now) else now
                if (list.size >= 8 || max(end, start + 1) <= current ||
                    start >= daysAt[today + 6]) continue
                val label = when {
                    allDay && start < daysAt[today] -> allDayLabel
                    allDay -> utcDate.format(Date(start))
                    start < daysAt[today] && start >= daysAt[today - 1] -> time.format(Date(start))
                    else -> date.format(Date(start)) + " " + time.format(Date(start))
                }
                list.add(Entry(it.getLong(0), start, end,
                    it.getString(3)?.take(140)?.replace('\n', ' ')?.ifBlank { untitled } ?: untitled, label))
            }
        }
        return Agenda(list, days)
    }
}
