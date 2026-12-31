package zes.grh.widget.calendar

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetParts
import java.util.Locale
import zes.grh.core.Languages
import zes.grh.core.Localization
import kotlin.math.min

internal class CalendarTile(private val a: Activity, private val prefs: SharedPreferences,
                            private val scope: CoroutineScope, private val locale: Locale,
                            private val invalidate: () -> Unit) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val red = 0xffc85a5a.toInt()
    private var style = CalendarStyle.read(prefs)
    private val layout = CalendarLayout()
    private var lastLang: String? = null
    private var month = newMonth()
    private var agenda = Agenda()
    private var enabled = false
    private var allowed = false
    private var listening = false
    private var queryJob: Job? = null
    private var lastPoll = 0L
    private val resolver = a.contentResolver
    private val empty = a.getString(R.string.widget_agenda_none)
    private val missing = a.getString(R.string.widget_agenda_missing)
    private val prompt = a.getString(R.string.widget_agenda_permission)
    private val untitled = a.getString(R.string.widget_agenda_untitled)
    private val allDay = a.getString(R.string.widget_agenda_day)
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            if (listening) query()
        }
    }

    private fun newMonth(): Month {
        val tag = prefs.getString(Languages.CALENDAR_KEY, "").orEmpty().trim()
        lastLang = tag
        val loc = calendarLocale()
        // Calendar text is custom Canvas drawing: pin the regional text locale on its paint.
        paint.textLocale = loc
        return Month(System.currentTimeMillis(),
            prefs.getBoolean("widgets.monday", false),
            prefs.getString("widgets.holidays", "").orEmpty().split(' ').toSet(), loc)
    }

    /** The calendar can use its own language, independent from the launcher language. */
    private fun calendarLocale(): Locale {
        val tag = prefs.getString(Languages.CALENDAR_KEY, "").orEmpty().trim()
        if(tag.isEmpty()) return locale
        // Legacy zh-TW/zh-HK/zh-MO values are normalised to exact BCP-47 tags with script.
        return Localization.localeFor(tag) ?: locale
    }

    fun start() {
        stop()
        style = CalendarStyle.read(prefs)
        enabled = prefs.getBoolean("widgets.agenda", false)
        allowed = ContextCompat.checkSelfPermission(a, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        month = newMonth()
        if (enabled && allowed) {
            listening = runCatching {
                resolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
                true
            }.getOrDefault(false)
            query()
        } else agenda = Agenda()
        invalidate()
    }

    fun stop() {
        queryJob?.cancel()
        if (listening) {
            listening = false
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }

    fun tick(now: Long) {
        if (now !in month.starts[month.today - 1] until month.starts[month.today]) {
            start()
        } else if (enabled && allowed &&
            (now - lastPoll >= 900000L || agenda.events.any { it.end in (lastPoll + 1)..now })) {
            query()
        }
    }

    private fun query() {
        queryJob?.cancel()
        val current = month
        val now = System.currentTimeMillis()
        lastPoll = now
        queryJob = scope.launch {
            agenda = withContext(Dispatchers.IO) {
                try { current.query(resolver, now, untitled, allDay) }
                catch (_: RuntimeException) { Agenda(missing = true) }
            }
            invalidate()
        }
    }

    fun request() {
        if (Build.VERSION.SDK_INT >= 23 && !allowed) {
            a.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 502)
        }
    }

    fun settings() {
        CalendarSettings(a, prefs, calendarLocale(), ::render).show {
            start()
            if (enabled && !allowed) request()
        }
    }

    fun permissionResult() {
        start()
        if (!allowed) Toast.makeText(a, R.string.widget_agenda_denied, Toast.LENGTH_LONG).show()
    }

    private fun label(c: Canvas, str: String, x: Float, y: Float, size: Float,
                      width: Float, color: Int, align: Paint.Align = Paint.Align.CENTER,
                      face: Typeface = paint.typeface) {
        paint.typeface = face
        paint.color = color
        paint.textAlign = align
        paint.textSize = size
        val measured = paint.measureText(str)
        if (measured > width) paint.textSize *= width / measured
        c.drawText(str, x, y - (paint.ascent() + paint.descent()) * 0.5f, paint)
    }

    private fun blockTargetX(align: Int, w: Float): Float = when (align) {
        1 -> w * .25f
        3 -> w * .75f
        else -> w * .5f
    }

    fun draw(c: Canvas, w: Float, h: Float, cols: Int, rows: Int, ink: Int, accent: Int, font: Typeface) {
        val lang = prefs.getString(Languages.CALENDAR_KEY, "").orEmpty().trim()
        if(lang != lastLang) {
            month = newMonth()
            if(enabled && allowed) query()
        }
        render(c, w, h, cols, rows, ink, accent, font, style, month, enabled)
    }

    private fun render(c: Canvas, w: Float, h: Float, cols: Int, rows: Int, ink: Int, accent: Int,
                       font: Typeface, design: CalendarStyle, m: Month, sync: Boolean) {
        if (w <= 0 || h <= 0) return
        layout.arrange(design, cols, rows, sync)
        val gw = w * layout.width
        // A 4×2 tile is wide and short: scale the grid type from its width, not its height.
        val size = if (layout.wide) gw else min(gw, h)
        val titleFont = WidgetFonts.resolve(prefs, "calendar", "title", font)
        val weekdayFont = WidgetFonts.resolve(prefs, "calendar", "weekday", font)
        val dayFont = WidgetFonts.resolve(prefs, "calendar", "day", font)
        val agendaFont = WidgetFonts.resolve(prefs, "calendar", "agenda", font)
        paint.typeface = titleFont
        paint.style = Paint.Style.FILL
        val heading = m.heading(design)
        if (heading.isNotEmpty()) {
            val left = layout.titleLeft * w
            val range = layout.titleWidth * w
            val capacity = (layout.titleBottom - layout.titleTop) * h
            paint.textSize = min(min(w, h), maxOf(gw, range)) * layout.titleScale
            val scale = min(1f, min(range / paint.measureText(heading).coerceAtLeast(0.01f),
                capacity / (paint.descent() - paint.ascent()).coerceAtLeast(0.01f)))
            paint.textSize *= scale
            val half = paint.measureText(heading) * 0.5f
            val rise = (paint.descent() - paint.ascent()) * 0.5f
            val titleAlignOverride = WidgetParts.align(prefs, "calendar", "title")
            val titleAlign = if (titleAlignOverride == 0) design.align else titleAlignOverride - 1
            val anchor = left + half + (range - 2f * half) * titleAlign / 2f
            val x = layout.move(anchor, left + half, left + range - half, design.x)
            val y = layout.move(layout.titleY * h, layout.titleTop * h + rise, layout.titleBottom * h - rise, design.y)
            if (WidgetParts.begin(c, prefs, "calendar", "title", x, y, w, h)) {
                label(c, heading, x, y, paint.textSize, range, ink, Paint.Align.CENTER, titleFont)
                c.restore()
            }
        }
        if (layout.grid) {
            val x0 = w * layout.left
            val cell = gw / 7
            val gridTop = if (WidgetParts.isVisible(prefs,"calendar","weekday")) layout.top
                else (layout.top - .078f).coerceAtLeast(.054f)
            val line = h * (layout.bottom - gridTop) / m.lines
            val radius = min(line, cell) * 0.45f
            val weekdaySize = if (layout.wide) min(size * 0.057f, line * 0.55f) else size * 0.057f
            paint.typeface = weekdayFont
            val weekdayAnchor = x0 + 3.5f * cell
            val weekdayAlign = WidgetParts.align(prefs, "calendar", "weekday")
            val weekdayTarget = if (weekdayAlign == 0) weekdayAnchor else blockTargetX(weekdayAlign, w)
            if (WidgetParts.begin(c, prefs, "calendar", "weekday", weekdayTarget, h * layout.weekdays, w, h)) {
                if (weekdayAlign != 0) c.translate(weekdayTarget - weekdayAnchor, 0f)
                for (i in 0..6) {
                    label(c, m.weekdays[i], x0 + (i + 0.5f) * cell, h * layout.weekdays, weekdaySize,
                        cell * 0.91f, if (m.restColumn(i)) red else ink, Paint.Align.CENTER, weekdayFont)
                }
                c.restore()
            }
            paint.typeface = dayFont
            val dayAnchor = x0 + 3.5f * cell
            val dayCenter = h * gridTop + m.lines * 0.5f * line
            val dayAlign = WidgetParts.align(prefs, "calendar", "day")
            val dayTarget = if (dayAlign == 0) dayAnchor else blockTargetX(dayAlign, w)
            val rowFactor = WidgetParts.line(prefs, "calendar", "day") / 100f
            if (WidgetParts.begin(c, prefs, "calendar", "day", dayTarget, dayCenter, w, h)) {
                if (dayAlign != 0) c.translate(dayTarget - dayAnchor, 0f)
                for (day in 0 until m.count) {
                    val index = day + m.leading
                    val x = x0 + (index % 7 + 0.5f) * cell
                    val row = index / 7
                    val y = dayCenter + (row + 0.5f - m.lines * 0.5f) * line * rowFactor
                    val today = day + 1 == m.today
                    if (today) {
                        paint.color = accent
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = radius * 0.092f
                        c.drawCircle(x, y, radius, paint)
                        paint.style = Paint.Style.FILL
                    }
                    val color = if (m.red[day]) red else ink
                    label(c, m.dates[day], x, y, min(size * 0.068f, line * 0.61f), cell * 0.83f, color,
                        Paint.Align.CENTER, dayFont)
                    if (sync && agenda.days[day]) {
                        paint.color = accent
                        c.drawCircle(x, y + radius * 0.86f, radius * if (layout.wide) 0.14f else 0.097f, paint)
                    }
                }
                c.restore()
            }
        }
        if (!layout.list) return
        val agendaLine = WidgetParts.line(prefs, "calendar", "agenda") / 100f
        val agendaCenterY = if (agenda.events.isEmpty()) layout.listMessageY else {
            val rows = min(agenda.events.size, layout.listCount).coerceAtLeast(1)
            layout.listTop + rows * layout.listStep * 0.5f
        }
        val agendaAnchor = w * (layout.listLeft + layout.listWidth * 0.5f)
        val agendaAlign = WidgetParts.align(prefs, "calendar", "agenda")
        val agendaTarget = if (agendaAlign == 0) agendaAnchor else blockTargetX(agendaAlign, w)
        if (WidgetParts.begin(c, prefs, "calendar", "agenda", agendaTarget, h * agendaCenterY, w, h)) {
            if (agendaAlign != 0) c.translate(agendaTarget - agendaAnchor, 0f)
            renderAgenda(c, w, h, ink, accent, size, agendaFont, agendaLine)
            c.restore()
        }
    }

    /** Agenda rows: the 4×4 bottom list or the whole 4×2 tile in agenda-only mode. */
    private fun renderAgenda(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, size: Float,
                             face: Typeface, lineFactor: Float = 1f) {
        paint.typeface = face
        val left = w * layout.listLeft
        val width = w * layout.listWidth
        // Width-relative type scale keeps the short 4×2 agenda-only tile legible.
        val base = if (layout.agendaOnly) w * 1.2f else size
        if (agenda.events.isEmpty()) {
            val message = when {
                !allowed -> prompt
                agenda.missing -> missing
                else -> empty
            }
            if (layout.agendaOnly) {
                label(c, message, left + width / 2f, h * layout.listMessageY, w * 0.062f, width, ink,
                    Paint.Align.CENTER, face)
            } else {
                label(c, message, left, h * layout.listMessageY, size * 0.05f, width, ink,
                    Paint.Align.LEFT, face)
            }
            return
        }
        val rows = min(agenda.events.size, layout.listCount).coerceAtLeast(1)
        val mid = layout.listTop + rows * layout.listStep * 0.5f
        for (i in 0 until min(agenda.events.size, layout.listCount)) {
            val event = agenda.events[i]
            val center = h * (mid + (i + 0.5f - rows * 0.5f) * layout.listStep * lineFactor)
            paint.color = accent
            c.drawCircle(left + base * 0.014f, center, base * 0.011f, paint)
            val x = left + base * 0.044f
            val timeWidth = width * if (event.time.length > 6) 0.35f else 0.205f
            label(c, event.time, x, center, base * 0.05f, timeWidth, ink, Paint.Align.LEFT, face)
            val titleX = x + timeWidth + width * 0.025f
            paint.textSize = base * 0.05f
            val avail = left + width - titleX
            val y = center - (paint.descent() + paint.ascent()) * 0.5f
            if (paint.measureText(event.title) <= avail) c.drawText(event.title, titleX, y, paint)
            else {
                val n = paint.breakText(event.title, true, avail - paint.measureText("…"), null)
                c.drawText(event.title, 0, n, titleX, y, paint)
                c.drawText("…", titleX + paint.measureText(event.title, 0, n), y, paint)
            }
        }
    }

    fun click(x: Float, y: Float, cols: Int, rows: Int) {
        layout.arrange(style, cols, rows, enabled)
        val inList = layout.inList(x, y)
        if (inList && !allowed) return request()
        val event = if (inList) layout.eventAt(x, y)?.let { agenda.events.getOrNull(it) } else null
        if (event != null) {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)
            val intent = Intent(Intent.ACTION_VIEW, uri)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
            if (runCatching { a.startActivity(intent) }.isSuccess) return
        }
        val day = layout.dayAt(x, y, month)
        val time = if (day != null) month.starts[day] else event?.begin ?: System.currentTimeMillis()
        val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(time.toString()).build()
        if (runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.isFailure) {
            val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
            if (runCatching { a.startActivity(intent) }.isFailure)
                Toast.makeText(a, missing, Toast.LENGTH_SHORT).show()
        }
    }
}
