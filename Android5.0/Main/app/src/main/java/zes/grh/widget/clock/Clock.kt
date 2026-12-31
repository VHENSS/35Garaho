package zes.grh.widget.clock

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
import android.os.Build
import android.os.BatteryManager
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.R
import zes.grh.core.theme.FontManager
import java.text.BreakIterator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Anchors are in quarter-tile grid units, with optional hundredths for fine positioning. */
internal data class Block(
    var pattern: String, var x: Int, var y: Int, var size: Int,
    var weight: Int = 2, var align: Int = 1, var spacing: Int = 0,
    var opacity: Int = 100, var accent: Boolean = false, var split: Boolean = false,
    var widthLimit: Int = 16, var yearSide: Int = 0, var literal: Boolean = false,
    var visible: Boolean = true, var direction: Int = 0, var language: Int = 0,
    var family: Int = 0, var leading: Int = 100, var fineX: Int = 0, var fineY: Int = 0,
    // 0 = ordinary clock/date block; 1 = brightness, 2 = volume, 3 = battery.
    var metric: Int = 0, var metricDisplay: Int = 0, var ringWidth: Int = 12,
    // Optional per-block colour (ARGB); 0 follows the theme ink. `accent` still takes priority.
    var color: Int = 0
) {
    val bounds = RectF()
    val square get() = yearSide > 0 && split
    val lines = ArrayList<String>()
    val first get() = lines.getOrNull(0).orEmpty()
    val second get() = lines.getOrNull(1).orEmpty()
    val seconds get() = metric == 0 && !literal && visible && pattern.any { it == 's' || it == 'S' }
    /** Current metric percentage (0..100); 0 for ordinary blocks. Runtime only. */
    var metricValue: Int = 0
        private set
    /** Cached "40%" text so drawing a ring never allocates a string per frame. */
    var metricPercentText: String = "0%"
        private set
    private var metricText: String = ""
    private var cachedMetricLabel: String? = null
    private var cachedMetricValue: Int = Int.MIN_VALUE
    private var metricInitialized: Boolean = false
    var displayLocale: Locale = Locale.getDefault()
        private set
    private var formatter: SimpleDateFormat? = null
    private var cachedPattern: String? = null
    private var cachedTime = Long.MIN_VALUE

    fun update(date: Date, locale: Locale, force: Boolean = false): Boolean {
        if (metric > 0) {
            // Metric blocks are refreshed from system readings in Clock.tick().
            if (lines.isEmpty()) lines.add(if (metricText.isNotEmpty()) metricText else "—")
            return true
        }
        val tick = if (literal) 0L else date.time / (if (seconds) 1000 else 60000)
        if (!force && cachedPattern == pattern && tick == cachedTime) return lines.isNotEmpty()
        if (pattern.isBlank() || pattern.length > 128) return false
        if (pattern != cachedPattern || force) {
            displayLocale = when (language) {
                1 -> Locale.SIMPLIFIED_CHINESE
                2 -> Locale.US
                3 -> Locale.JAPAN
                4 -> Locale.KOREA
                else -> locale
            }
            formatter = if (literal) null else runCatching { SimpleDateFormat(pattern, displayLocale) }.getOrNull()
            cachedPattern = pattern
        }
        val text = if (literal) pattern else runCatching { formatter?.format(date) }.getOrNull() ?: return false
        cachedTime = tick
        lines.clear()
        if (direction == 1) {
            val chars = BreakIterator.getCharacterInstance(displayLocale)
            chars.setText(text)
            var from = chars.first()
            var to = chars.next()
            while (to != BreakIterator.DONE) {
                lines.add(text.substring(from, to))
                from = to
                to = chars.next()
            }
        } else if (split && text.codePointCount(0, text.length) >= 2) {
            val cut = text.offsetByCodePoints(0, text.codePointCount(0, text.length) / 2)
            lines.add(text.substring(0, cut))
            lines.add(text.substring(cut))
        } else lines.add(text)
        return lines.isNotEmpty()
    }

    fun json() = JSONObject().put("pattern", pattern).put("x", x).put("y", y)
        .put("size", size).put("weight", weight).put("align", align)
        .put("spacing", spacing).put("opacity", opacity).put("accent", accent)
        .put("split", split).put("width", widthLimit).put("yearSide", yearSide)
        .put("literal", literal).put("visible", visible).put("direction", direction)
        .put("language", language).put("family", family).put("leading", leading)
        .put("fineX", fineX).put("fineY", fineY)
        .put("metric", metric).put("metricDisplay", metricDisplay).put("ringWidth", ringWidth)
        .put("color", color)

    /** Refresh a metric block's displayed label/value. Returns true when it has content. */
    fun updateMetric(label: String, value: Int, force: Boolean = false): Boolean {
        if (metric <= 0) return false
        val v = value.coerceIn(0, 100)
        if (!force && cachedMetricLabel == label && cachedMetricValue == v && metricInitialized) return lines.isNotEmpty()
        cachedMetricLabel = label
        cachedMetricValue = v
        metricValue = v
        metricPercentText = "$v%"
        metricInitialized = true
        metricText = "$label  $v%"
        lines.clear()
        if (metricDisplay == 0) lines.add(metricText) else lines.add(label)
        return true
    }
}

/** Accent keeps its original "use accent colour" meaning; a custom block colour is used otherwise. */
private fun blockColor(b: Block, ink: Int, accent: Int): Int = when {
    b.accent -> accent
    b.color != 0 -> b.color
    else -> ink
}

internal class Clock(val cols: Int, val rows: Int, private val locale: Locale, private val context: Context? = null) {
    private val key = ClockEditorStorage.clockKey(cols, rows)
    private val paddingKey = ClockEditorStorage.paddingKey(cols, rows)
    val gx = cols * 4
    val gy = rows * 4
    val defaultSide = min(gx, gy) * 3 / 8
    val padding = IntArray(4)
    val content = RectF()
    val blocks = ArrayList<Block>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val ringBox = RectF()
    private val align = arrayOf(Paint.Align.LEFT, Paint.Align.CENTER, Paint.Align.RIGHT)
    private val weights = intArrayOf(100, 300, 400, 500, 700)
    private val sans = arrayOf("sans-serif-thin", "sans-serif-light", "sans-serif", "sans-serif-medium", "sans-serif")
    private val faces = arrayOfNulls<Typeface>(30)
    private val bases = arrayOfNulls<Typeface>(6)
    private val now = Date()

    /** First-run default: one clean, centred HH:mm block sized for the tile width. */
    fun reset() {
        blocks.clear()
        padding.fill(0)
        // Narrow spans (e.g. a 1x1 clock) must still get a visible size instead of 0.
        val k = max(1, gx / 8)
        blocks.add(Block("HH:mm", gx / 2, gy / 2, 24 * k, weight = 0, widthLimit = 7 * k))
        tick(System.currentTimeMillis(), true)
    }

    fun horizontal() {
        blocks.clear()
        padding.fill(0)
        val k = max(1, gx / 8)
        blocks.add(Block("HH:mm", 2*k, gy/2, 14*k, weight = 0, widthLimit = 4*k))
        blocks.add(Block("yyyy", 5*k, gy/2, 7*k, weight = 1, widthLimit = 2*k, yearSide = defaultSide))
        blocks.add(Block("MM.dd", 7*k, gy/2, 6*k, widthLimit = 2*k))
        tick(System.currentTimeMillis(), true)
    }

    fun load(prefs: SharedPreferences) {
        val array = runCatching { JSONArray(prefs.getString(key, null) ?: "") }.getOrNull()
        if (array == null) return reset()
        val insets = runCatching { JSONArray(prefs.getString(paddingKey, null) ?: "") }.getOrNull()
        for (i in padding.indices) padding[i] = (insets?.optInt(i) ?: 0).coerceIn(0, 450)
        blocks.clear()
        for (index in 0 until min(array.length(), 64)) {
            val obj = array.optJSONObject(index) ?: continue
            val pattern = obj.optString("pattern", "").take(128)
            val side = obj.optInt("yearSide", if (pattern == "yyyy") defaultSide else 0)
            val block = Block(
                pattern, obj.optInt("x").coerceIn(0, gx), obj.optInt("y").coerceIn(0, gy),
                obj.optInt("size", 15).coerceIn(3, 80), obj.optInt("weight", 2).coerceIn(0, 4),
                obj.optInt("align", 1).coerceIn(0, 2), obj.optInt("spacing").coerceIn(-10, 40),
                obj.optInt("opacity", 100).coerceIn(0, 100),
                obj.optBoolean("accent"), obj.optBoolean("split"), obj.optInt("width", gx).coerceIn(1, gx),
                if (side <= 0) 0 else side.coerceIn(2, min(gx, gy)),
                obj.optBoolean("literal"), obj.optBoolean("visible", true),
                obj.optInt("direction").coerceIn(0, 4), obj.optInt("language").coerceIn(0, 4),
                obj.optInt("family").coerceIn(0, 5), obj.optInt("leading", 100).coerceIn(40, 250),
                obj.optInt("fineX").coerceIn(-100, 100), obj.optInt("fineY").coerceIn(-100, 100),
                obj.optInt("metric").coerceIn(0, 3), obj.optInt("metricDisplay").coerceIn(0, 2),
                obj.optInt("ringWidth", 12).coerceIn(3, 35), obj.optInt("color", 0)
            )
            if (block.metric > 0) {
                block.updateMetric(metricLabel(block.metric), readMetric(block.metric), true)
                blocks.add(block)
            } else if (block.update(now, locale, true)) blocks.add(block)
        }
        if (array.length() > 0 && blocks.isEmpty()) reset()
    }

    fun save(prefs: SharedPreferences) {
        val array = JSONArray()
        blocks.forEach { array.put(it.json()) }
        val insets = JSONArray()
        padding.forEach { insets.put(it) }
        prefs.edit().putString(key, array.toString()).putString(paddingKey, insets.toString()).apply()
    }

    fun tick(millis: Long, force: Boolean) {
        now.time = millis
        for (b in blocks) if (b.visible) {
            if (b.metric > 0) b.updateMetric(metricLabel(b.metric), readMetric(b.metric), force)
            else b.update(now, locale, force)
        }
    }

    private fun metricLabel(kind: Int): String = when (kind) {
        1 -> context?.getString(R.string.clock_metrics_brightness) ?: "Brightness"
        2 -> context?.getString(R.string.clock_metrics_volume) ?: "Volume"
        3 -> context?.getString(R.string.clock_metrics_battery) ?: "Battery"
        else -> ""
    }

    private fun readMetric(kind: Int): Int {
        val c = context ?: return 0
        return runCatching {
            when (kind) {
                1 -> {
                    val raw = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
                    if (raw < 0) 0 else (raw * 100 / 255).coerceIn(0, 100)
                }
                2 -> {
                    val audio = c.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return@runCatching 0
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    if (max <= 0) 0 else (audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max).coerceIn(0, 100)
                }
                3 -> {
                    val sticky = runCatching {
                        c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    }.getOrNull()
                    val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                    if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100)
                    else {
                        val bm = c.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 0
                    }
                }
                else -> 0
            }
        }.getOrDefault(0)
    }

    private fun face(b: Block, global: Typeface): Typeface {
        val base = when (b.family) {
            1 -> FontManager.original ?: global
            2 -> Typeface.SANS_SERIF
            3 -> Typeface.SERIF
            4 -> Typeface.MONOSPACE
            5 -> FontManager.imported ?: global
            else -> global
        }
        val offset = 5 * b.family
        if (bases[b.family] !== base) {
            bases[b.family] = base
            for (i in 0..4) faces[offset + i] = null
        }
        val i = b.weight
        faces[offset + i]?.let { return it }
        if (b.family == 1 || b.family == 0 && base === FontManager.original) FontManager.bundledFor(i)?.let { faces[offset + i] = it; return it }
        val result = when {
            i == 2 -> base
            base == Typeface.DEFAULT || base == Typeface.SANS_SERIF ->
                Typeface.create(sans[i], if (i == 4) Typeface.BOLD else Typeface.NORMAL)
            Build.VERSION.SDK_INT >= 28 -> Typeface.create(base, weights[i], false)
            else -> Typeface.create(base, if (i == 4) Typeface.BOLD else Typeface.NORMAL)
        }
        faces[offset + i] = result
        return result
    }

    fun measure(w: Float, h: Float) {
        content.set(w * padding[0] / 1000f, h * padding[1] / 1000f,
            w * (1000 - padding[2]) / 1000f, h * (1000 - padding[3]) / 1000f)
    }

    /** Ring / ring+label representation of a brightness, volume or battery metric. */
    private fun drawMetricRing(c: Canvas, b: Block, cell: Float, sx: Float, sy: Float,
                               ink: Int, accent: Int, font: Typeface) {
        val display = b.metricDisplay
        val diameter = (b.size * 0.1f * cell * 2f).coerceAtLeast(6f)
        val capW = min(content.width(), b.widthLimit * sx).coerceAtLeast(6f)
        val d = min(diameter, min(capW, content.height() * (if (display == 2) 0.74f else 1f))).coerceAtLeast(6f)
        val labelSize = max(8f, d * 0.21f)
        val totalW = d
        val totalH = if (display == 2) d + labelSize * 1.55f else d
        val x = content.left + (b.x + b.fineX / 100f) * sx
        val y = content.top + (b.y + b.fineY / 100f) * sy
        val left = (x - totalW * (b.align / 2f)).coerceIn(content.left, max(content.left, content.right - totalW))
        val top = (y - totalH / 2f).coerceIn(content.top, max(content.top, content.bottom - totalH))
        b.bounds.set(left, top, left + totalW, top + totalH)
        val state = c.save()
        c.translate(b.bounds.centerX(), b.bounds.centerY())
        val turn = if (b.direction >= 2) b.direction - 1 else 0
        if (turn != 0) c.rotate(turn * 90f)
        val cx = 0f
        val cy = if (display == 2) -(totalH - d) * 0.5f else 0f
        val stroke = max(1.5f, (d * 0.5f) * b.ringWidth / 100f).coerceAtMost(d * 0.45f)
        ringBox.set(cx - d * 0.5f + stroke * 0.5f, cy - d * 0.5f + stroke * 0.5f,
            cx + d * 0.5f - stroke * 0.5f, cy + d * 0.5f - stroke * 0.5f)
        paint.typeface = face(b, font)
        paint.letterSpacing = b.spacing / 100f
        paint.color = blockColor(b, ink, accent)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = stroke
        paint.alpha = (255f * b.opacity / 100f * 0.26f).toInt()
        c.drawArc(ringBox, -90f, 360f, false, paint)
        paint.alpha = (255f * b.opacity / 100f).toInt()
        val sweep = (360f * b.metricValue.coerceIn(0, 100) / 100f).coerceAtMost(359.9f)
        if (sweep > 0f) c.drawArc(ringBox, -90f, sweep, false, paint)
        paint.style = Paint.Style.FILL
        paint.strokeCap = Paint.Cap.BUTT
        paint.textAlign = Paint.Align.CENTER
        val value = b.metricPercentText
        paint.textSize = max(9f, d * 0.32f)
        val inner = (d - stroke * 2f - 2f).coerceAtLeast(4f)
        val measured = paint.measureText(value)
        if (measured > inner && measured > 0f) paint.textSize *= inner / measured
        val vf = paint.fontMetrics
        c.drawText(value, cx, cy - (vf.ascent + vf.descent) * 0.5f, paint)
        if (display == 2) {
            val label = b.lines.firstOrNull().orEmpty()
            if (label.isNotEmpty()) {
                paint.textSize = labelSize
                paint.letterSpacing = 0f
                val labelWidth = paint.measureText(label)
                if (labelWidth > totalW && labelWidth > 0f) paint.textSize *= totalW / labelWidth
                paint.alpha = (255f * b.opacity / 100f * 0.82f).toInt()
                val lf = paint.fontMetrics
                val labelCenter = (d * 0.5f + totalH * 0.5f) * 0.5f
                c.drawText(label, cx, labelCenter - (lf.ascent + lf.descent) * 0.5f, paint)
            }
        }
        paint.alpha = 255
        c.restoreToCount(state)
    }

    fun draw(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, font: Typeface) {
        if (w <= 0 || h <= 0) return
        measure(w, h)
        val sx = content.width() / gx
        val sy = content.height() / gy
        val cell = min(sx, sy)
        val saved = c.save()
        c.clipRect(content)
        for (i in blocks.indices) {
            val b = blocks[i]
            if (!b.visible || b.lines.isEmpty()) { b.bounds.setEmpty(); continue }
            paint.typeface = face(b, font)
            if (paint.textLocale != b.displayLocale) paint.textLocale = b.displayLocale
            paint.textSize = b.size * 0.1f * cell * (if (b.square) b.yearSide.toFloat() / defaultSide else 1f)
            paint.letterSpacing = b.spacing / 100f
            paint.textAlign = align[b.align]
            paint.color = blockColor(b, ink, accent)
            paint.alpha = paint.alpha * b.opacity / 100
            val turn = if (b.direction >= 2) b.direction - 1 else 0
            val odd = turn % 2 == 1
            if (b.metric > 0 && b.metricDisplay > 0) {
                drawMetricRing(c, b, cell, sx, sy, ink, accent, font)
                continue
            }
            val side = b.yearSide * cell
            val limitWidth = if (odd) content.height() else content.width()
            val limitHeight = if (odd) content.width() else content.height()
            val cap = if (b.square) side * 0.96f else min(limitWidth, b.widthLimit * (if (odd) sy else sx))
            val lineStep = if (b.square) side / b.lines.size else paint.textSize
            var line = lineStep * b.leading / 100f
            val count = b.lines.size - 1
            var width = 0f
            for (j in b.lines.indices) width = max(width, paint.measureText(b.lines[j]))
            val height = paint.descent() - paint.ascent() + line * count
            val capHeight = if (b.square) side else limitHeight
            if (b.square && count > 0) line = min(line, side * 0.86f / count)
            val fitHeight = if (b.square) (capHeight - line * count) /
                max(paint.descent() - paint.ascent(), 0.001f) else capHeight / max(height, 0.001f)
            val fit = min(1f, min(cap / max(width, 0.001f), fitHeight))
            paint.textSize *= fit
            if (!b.square) line *= fit
            val bw = if (b.square) side else (if (odd) height else width) * fit
            val bh = if (b.square) side else (if (odd) width else height) * fit
            val x = content.left + (b.x + b.fineX / 100f) * sx
            val y = content.top + (b.y + b.fineY / 100f) * sy
            val left = (x - bw * (if (b.square) 0.5f else b.align / 2f))
                .coerceIn(content.left, max(content.left, content.right - bw))
            val top = (y - bh / 2f).coerceIn(content.top, max(content.top, content.bottom - bh))
            b.bounds.set(left, top, left + bw, top + bh)
            val state = c.save()
            c.translate(b.bounds.centerX(), b.bounds.centerY())
            if (turn != 0) c.rotate(turn * 90f)
            val tx = (b.align - 1) * (if (b.square) cap else width * fit) / 2f
            val baseline = -(paint.ascent() + paint.descent() + line * count) * 0.5f
            for (j in b.lines.indices) c.drawText(b.lines[j], tx, baseline + line * j, paint)
            c.restoreToCount(state)
        }
        c.restoreToCount(saved)
    }
}
