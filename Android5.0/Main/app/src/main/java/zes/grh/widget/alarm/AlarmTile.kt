package zes.grh.widget.alarm

import android.app.Activity
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.provider.AlarmClock
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.widget.WidgetGrid
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetParts
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

internal class AlarmTile(private val a: Activity, private val prefs: SharedPreferences,
                         private val scope: CoroutineScope, private val locale: Locale,
                         private val invalidate: () -> Unit) {
    private val manager = a.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val bell = AppCompatResources.getDrawable(a, R.drawable.ic_alarm)?.mutate()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(a) }
    private val grid = WidgetGrid()
    private val none = a.getString(R.string.widget_alarm_empty)
    private var alarm: AlarmManager.AlarmClockInfo? = null
    private var job: Job? = null
    private var time = ""
    private var weekday = ""
    private var left = ""
    private var minutes = -1L
    private var tint = 0
    private var tileW = 0f
    private var tileH = 0f

    fun refresh() {
        job?.cancel()
        job = scope.launch {
            alarm = withContext(Dispatchers.IO) { runCatching { manager.nextAlarmClock }.getOrNull() }
            val next = alarm
            if (next != null) {
                val value = Date(next.triggerTime)
                time = SimpleDateFormat("HH:mm", locale).format(value)
                weekday = SimpleDateFormat("EEEE", locale).format(value)
                minutes = -1L
                tick(System.currentTimeMillis())
            }
            invalidate()
        }
    }

    fun stop() { job?.cancel() }

    fun tick(now: Long) {
        val ms = (alarm?.triggerTime ?: return) - now
        val total = (ms.coerceAtLeast(0L) + 59999) / 60000
        if (total == minutes) return
        minutes = total
        val parts = ArrayList<String>(3)
        if (total >= 1440) parts.add(a.getString(R.string.widget_alarm_d, total / 1440))
        if (total / 60 % 24 > 0) parts.add(a.getString(R.string.widget_alarm_h, total / 60 % 24))
        if (total % 60 > 0 || parts.isEmpty()) parts.add(a.getString(R.string.widget_alarm_m, total % 60))
        left = a.getString(R.string.widget_alarm_remaining, parts.joinToString(" "))
        if (ms <= 0L && job?.isActive != true) refresh()
    }

    fun click() {
        if (runCatching { a.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }.isSuccess) return
        val pending = alarm?.showIntent
        if (pending != null && runCatching { pending.send() }.isSuccess) return
        if (runCatching { a.startActivity(Intent(AlarmClock.ACTION_SET_ALARM)) }.isFailure) {
            Toast.makeText(a, R.string.widget_alarm_missing, Toast.LENGTH_SHORT).show()
        }
    }

    fun settings() {
        if (a.isFinishing || a.isDestroyed) return
        AlarmSettings(a, prefs, this) { invalidate() }.show()
    }

    /**
     * One text block with per-part visibility, scale, offset and optional horizontal
     * alignment. [preset] defines the original alignment; align=0 keeps it exactly.
     */
    private fun partText(c: Canvas, text: String, regionLeft: Float, regionRight: Float, centerY: Float,
                         size: Float, face: Typeface, part: String, preset: Paint.Align) {
        val mode = WidgetParts.align(prefs, "alarm", part)
        paint.typeface = face
        paint.textAlign = when (mode) {
            1 -> Paint.Align.LEFT
            2 -> Paint.Align.CENTER
            3 -> Paint.Align.RIGHT
            else -> preset
        }
        // align=0 (or "left" on the already-left grid line) keeps the preset text
        // column. Centre/right override the whole tile so the part can really move
        // across the tile instead of only within its original preset box.
        val keepPreset = mode == 0 || (mode == 1 && preset == Paint.Align.LEFT)
        val left = if (keepPreset) regionLeft else tileW * .06f
        val right = if (keepPreset) regionRight else tileW * .94f
        val width = right - left
        if (text.isEmpty() || width <= 0f) return
        paint.textSize = size
        val measured = paint.measureText(text)
        if (measured > width) paint.textSize = size * width / measured
        val visible = paint.measureText(text)
        val drawX = when (paint.textAlign) {
            Paint.Align.LEFT -> left
            Paint.Align.RIGHT -> right
            else -> (left + right) * .5f
        }
        val anchorX = when (paint.textAlign) {
            Paint.Align.LEFT -> drawX + visible * .5f
            Paint.Align.RIGHT -> drawX - visible * .5f
            else -> drawX
        }
        if (!WidgetParts.begin(c, prefs, "alarm", part, anchorX, centerY, tileW, tileH)) return
        c.drawText(text, drawX, centerY - (paint.ascent() + paint.descent()) * .5f, paint)
        c.restore()
    }

    /** Preset left-aligned grid line; align override still works. */
    private fun line(c: Canvas, text: String, x: Float, centerY: Float, size: Float, width: Float,
                     face: Typeface, part: String) {
        partText(c, text, x, x + width, centerY, size, face, part, Paint.Align.LEFT)
    }

    /** Preset centred stack line; align override still works. */
    private fun centered(c: Canvas, text: String, x: Float, centerY: Float, size: Float, width: Float,
                         face: Typeface, part: String) {
        partText(c, text, x - width * .5f, x + width * .5f, centerY, size, face, part, Paint.Align.CENTER)
    }

    private fun tintBell(color: Int) {
        val icon = bell ?: return
        if (tint != color) {
            tint = color
            icon.setTint(color)
        }
    }

    private fun alignedIconX(x: Float, side: Float): Float = when (WidgetParts.align(prefs, "alarm", "icon")) {
        1 -> tileW * .06f + side * .5f
        2 -> tileW * .5f
        3 -> tileW * .94f - side * .5f
        else -> x
    }

    private fun rowY(previousDefault: Float, defaultY: Float, previousY: Float, part: String): Float =
        previousY + (defaultY - previousDefault) * (WidgetParts.line(prefs, "alarm", part) / 100f)

    private fun shown(part: String, enabled: Boolean, text: String): Boolean =
        enabled && text.isNotEmpty() && WidgetParts.isVisible(prefs, "alarm", part)

    private fun bellAt(c: Canvas, cx: Float, cy: Float, side: Float, accentOn: Boolean, ink: Int, accent: Int) {
        val icon = bell ?: return
        val ax = alignedIconX(cx, side)
        if (!WidgetParts.begin(c, prefs, "alarm", "icon", ax, cy, tileW, tileH)) return
        tintBell(if (accentOn) accent else ink)
        val radius = (side / 2).roundToInt().coerceAtLeast(1)
        val x = ax.roundToInt()
        val y = cy.roundToInt()
        icon.setBounds(x - radius, y - radius, x + radius, y + radius)
        icon.draw(c)
        c.restore()
    }

    private fun bellAt(c: Canvas, left: Int, top: Int, side: Int, accentOn: Boolean, ink: Int, accent: Int) {
        val icon = bell ?: return
        val cx = alignedIconX(left + side * .5f, side.toFloat())
        val cy = top + side * .5f
        if (!WidgetParts.begin(c, prefs, "alarm", "icon", cx, cy, tileW, tileH)) return
        tintBell(if (accentOn) accent else ink)
        val l = (cx - side * .5f).roundToInt()
        icon.setBounds(l, top, l + side, top + side)
        icon.draw(c)
        c.restore()
    }

    /**
     * Left icon + right primary time in the shared [WidgetGrid] core row.
     * [cols]/[rows] describe the tile span so 4×4 and 2×2 never fall back to
     * the old centred layout; the actual geometry comes from the pixel size.
     * The layout preset is remembered per size (2×2, 4×2, 4×4).
     */
    fun draw(c: Canvas, w: Float, h: Float, cols: Int, rows: Int, ink: Int, accent: Int, font: Typeface) {
        if (w < 2f || h < 2f) return
        val size = WidgetSize.of(cols, rows)
        render(c, w, h, size, AlarmLayout.mode(prefs, size), AlarmStyle.weekday(prefs),
            AlarmStyle.countdown(prefs), AlarmStyle.accent(prefs), ink, accent, font)
    }

    /** Draft preview for the settings dialog; never persists a preset or touches the alarm job. */
    internal fun preview(c: Canvas, w: Float, h: Float, size: WidgetSize, mode: WidgetLayoutMode,
                         weekdayOn: Boolean, countdownOn: Boolean, accentOn: Boolean,
                         ink: Int, accent: Int, font: Typeface) {
        render(c, w, h, size, mode, weekdayOn, countdownOn, accentOn, ink, accent, font)
    }

    private fun render(c: Canvas, w: Float, h: Float, size: WidgetSize, mode: WidgetLayoutMode,
                       weekdayOn: Boolean, countdownOn: Boolean, accentOn: Boolean,
                       ink: Int, accent: Int, font: Typeface) {
        if (w < 2f || h < 2f) return
        val timeFont = WidgetFonts.resolve(prefs, "alarm", "time", font)
        val weekdayFont = WidgetFonts.resolve(prefs, "alarm", "weekday", font)
        val countdownFont = WidgetFonts.resolve(prefs, "alarm", "countdown", font)
        tileW = w
        tileH = h
        paint.color = ink
        paint.textAlign = Paint.Align.LEFT
        paint.alpha = 255
        when (mode) {
            WidgetLayoutMode.GRID -> renderGrid(c, w, h, weekdayOn, countdownOn, accentOn, ink, accent,
                timeFont, weekdayFont, countdownFont)
            WidgetLayoutMode.STACK -> renderStack(c, w, h, size, weekdayOn, countdownOn, accentOn, ink, accent,
                false, timeFont, weekdayFont, countdownFont)
            WidgetLayoutMode.MINIMAL -> renderStack(c, w, h, size, weekdayOn, countdownOn, accentOn, ink, accent,
                true, timeFont, weekdayFont, countdownFont)
        }
    }

    /** The default left-grid mode: the strict shared [WidgetGrid] alignment. */
    private fun renderGrid(c: Canvas, w: Float, h: Float, weekdayOn: Boolean, countdownOn: Boolean,
                           accentOn: Boolean, ink: Int, accent: Int,
                           timeFont: Typeface, weekdayFont: Typeface, countdownFont: Typeface) {
        grid.measure(w, h)
        if (bell != null) bellAt(c, grid.iconLeft, grid.iconTop, grid.iconSide, accentOn, ink, accent)
        if (alarm == null) {
            line(c, none, grid.textX, grid.coreY, grid.primary * 0.62f, grid.textW, timeFont, "time")
            return
        }
        val showWeekday = shown("weekday", weekdayOn, weekday)
        val showCountdown = shown("countdown", countdownOn, left)
        val timeY = grid.coreY
        line(c, time, grid.textX, timeY, grid.primary, grid.textW, timeFont, "time")
        if (showWeekday) {
            val wy = rowY(grid.coreY, grid.row2, timeY, "weekday")
            line(c, weekday, grid.textX, wy, grid.secondary, grid.textW, weekdayFont, "weekday")
            if (showCountdown) {
                val cy = rowY(grid.row2, grid.row3, wy, "countdown")
                line(c, left, grid.textX, cy, grid.tertiary, grid.textW, countdownFont, "countdown")
            }
        } else if (showCountdown) {
            val cy = rowY(grid.coreY, grid.row2, timeY, "countdown")
            line(c, left, grid.textX, cy, grid.tertiary, grid.textW, countdownFont, "countdown")
        }
    }

    /**
     * Centred presets. [minimal] keeps only the bell and the time; the full stack
     * adds the weekday/countdown rows and, on 4×4, spaces them around the centre.
     * All geometry is derived from the pixel box, so 2×2, 4×2 and 4×4 all fit.
     */
    private fun renderStack(c: Canvas, w: Float, h: Float, size: WidgetSize, weekdayOn: Boolean,
                            countdownOn: Boolean, accentOn: Boolean, ink: Int, accent: Int, minimal: Boolean,
                            timeFont: Typeface, weekdayFont: Typeface, countdownFont: Typeface) {
        val expanded = size == WidgetSize.X4X4
        val cx = w * 0.5f
        val hasWeekday = shown("weekday", weekdayOn, weekday)
        val hasCountdown = shown("countdown", countdownOn, left)
        if (alarm == null) {
            when {
                minimal && expanded -> {
                    bellAt(c, cx, h * 0.36f, w * 0.30f, accentOn, ink, accent)
                    centered(c, none, cx, h * 0.64f, w * 0.11f, w * 0.86f, timeFont, "time")
                }
                minimal -> {
                    bellAt(c, cx, h * 0.28f, min(h * 0.34f, w * 0.24f), accentOn, ink, accent)
                    centered(c, none, cx, h * 0.64f, min(h * 0.32f, w * 0.16f), w * 0.86f, timeFont, "time")
                }
                expanded -> {
                    bellAt(c, cx, h * 0.36f, w * 0.30f, accentOn, ink, accent)
                    centered(c, none, cx, h * 0.63f, w * 0.11f, w * 0.86f, timeFont, "time")
                }
                else -> {
                    bellAt(c, cx, h * 0.32f, min(h * 0.34f, w * 0.24f), accentOn, ink, accent)
                    centered(c, none, cx, h * 0.64f, min(h * 0.30f, w * 0.15f), w * 0.86f, timeFont, "time")
                }
            }
            return
        }
        if (minimal) {
            if (expanded) {
                bellAt(c, cx, h * 0.34f, w * 0.32f, accentOn, ink, accent)
                centered(c, time, cx, h * 0.64f, w * 0.23f, w * 0.86f, timeFont, "time")
            } else {
                bellAt(c, cx, h * 0.28f, min(h * 0.34f, w * 0.24f), accentOn, ink, accent)
                centered(c, time, cx, h * 0.64f, min(h * 0.50f, w * 0.24f), w * 0.86f, timeFont, "time")
            }
            return
        }
        if (expanded) {
            bellAt(c, cx, h * 0.285f, w * 0.255f, accentOn, ink, accent)
            val timeY = h * 0.485f
            centered(c, time, cx, timeY, w * 0.205f, w * 0.86f, timeFont, "time")
            val weekdaySize = w * 0.068f
            val countdownSize = w * 0.052f
            if (hasWeekday) {
                val defaultWeekday = if (hasCountdown) h * 0.655f else h * 0.70f
                val wy = rowY(timeY, defaultWeekday, timeY, "weekday")
                centered(c, weekday, cx, wy, weekdaySize, w * 0.86f, weekdayFont, "weekday")
                if (hasCountdown) {
                    val cy = rowY(h * 0.655f, h * 0.74f, wy, "countdown")
                    centered(c, left, cx, cy, countdownSize, w * 0.86f, countdownFont, "countdown")
                }
            } else if (hasCountdown) {
                val cy = rowY(timeY, h * 0.70f, timeY, "countdown")
                centered(c, left, cx, cy, countdownSize, w * 0.86f, countdownFont, "countdown")
            }
            return
        }
        bellAt(c, cx, h * 0.22f, min(h * 0.30f, w * 0.22f), accentOn, ink, accent)
        val timeY = h * 0.53f
        centered(c, time, cx, timeY, min(h * 0.46f, w * 0.20f), w * 0.86f, timeFont, "time")
        val weekdaySize = min(h * 0.15f, w * 0.078f)
        val countdownSize = min(h * 0.11f, w * 0.060f)
        if (hasWeekday) {
            val defaultWeekday = if (hasCountdown) h * 0.775f else h * 0.80f
            val wy = rowY(timeY, defaultWeekday, timeY, "weekday")
            centered(c, weekday, cx, wy, weekdaySize, w * 0.88f, weekdayFont, "weekday")
            if (hasCountdown) {
                val cy = rowY(h * 0.775f, h * 0.93f, wy, "countdown")
                centered(c, left, cx, cy, countdownSize, w * 0.88f, countdownFont, "countdown")
            }
        } else if (hasCountdown) {
            val cy = rowY(timeY, h * 0.80f, timeY, "countdown")
            centered(c, left, cx, cy, countdownSize, w * 0.88f, countdownFont, "countdown")
        }
    }
}
