package zes.grh.widget.calendar

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

class MonthTest {
    @Test fun fiveYearsOfLocalMonthsMatchWeekStartsHolidaysAndDst() {
        val original = TimeZone.getDefault()
        try {
            for (region in listOf("Asia/Shanghai", "America/Los_Angeles", "Europe/London", "Pacific/Auckland")) {
                val zone = ZoneId.of(region)
                TimeZone.setDefault(TimeZone.getTimeZone(region))
                for (n in 0L until 60L) {
                    val day = LocalDate.of(2024, 1, 1).plusMonths(n)
                    val millis = day.atStartOfDay(zone).toInstant().toEpochMilli()
                    for (locale in listOf(Locale.US, Locale.SIMPLIFIED_CHINESE, Locale.JAPAN, Locale.KOREA)) {
                        for (monday in listOf(false, true)) {
                            val model = Month(millis, monday, setOf("02-29", "2026-12-22"), locale)
                            val leading = (day.dayOfWeek.value - if (monday) 1 else 0) % 7
                            assertEquals(leading, model.leading)
                            assertEquals(day.lengthOfMonth(), model.count)
                            assertEquals(1, model.today)
                            assertEquals((leading + model.count + 6) / 7, model.lines)
                            assertEquals(7, model.weekdays.toSet().size)
                            for (i in 0 until model.count) {
                                val date = day.plusDays(i.toLong())
                                val weekend = date.dayOfWeek.value > 5
                                val holiday = date.toString().endsWith("-02-29") || date.toString() == "2026-12-22"
                                assertEquals(weekend, model.restColumn((leading + i) % 7))
                                assertEquals(weekend || holiday, model.red[i])
                                assertEquals(date.atStartOfDay(zone).toInstant().toEpochMilli(), model.starts[i])
                            }
                        }
                    }
                }
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }
}
