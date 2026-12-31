package zes.grh.widget

import android.content.SharedPreferences
import android.graphics.Canvas

/**
 * Fine-grained per-element layout for every non-clock component. Each part can be
 * hidden, moved (percent of the tile size), or scaled around its own anchor, on top
 * of the existing per-part font, per-widget padding and whole-widget transform.
 *
 * Clock is intentionally not listed: its block editor already exposes drag position,
 * content, size, weight, family, alignment and width per block.
 */
object WidgetParts {
    const val VISIBLE = "visible"
    const val DX = "dx"
    const val DY = "dy"
    /** Hundredths of a percent (-10000..10000 => -100.00%..100.00%) for 4x sub-grid & stepless precision. */
    const val DX_FINE = "dxFine"
    const val DY_FINE = "dyFine"
    const val SCALE = "scale"
    /** 0 = follow the widget preset, 1 = left, 2 = centre, 3 = right. */
    const val ALIGN = "align"
    /** Row/line spacing as a percentage (50..200, 100 = preset spacing). */
    const val LINE = "line"
    /** Actual music-caption font size as a percentage (30..150, 90 = preset glyph size). */
    const val TEXT_SIZE = "textSize"
    const val TEXT_SIZE_MIN = 30
    const val TEXT_SIZE_MAX = 150
    const val TEXT_SIZE_DEFAULT = 90

    val parts: Map<String, List<String>> = linkedMapOf(
        "calendar" to listOf("title", "weekday", "day", "agenda"),
        "weather" to listOf("icon", "value", "city", "status", "details", "forecast"),
        "alarm" to listOf("icon", "time", "weekday", "countdown"),
        "music" to listOf("cover", "caption"),
        "controls" to listOf("bright_down", "bright_up", "vol_down", "vol_up", "mute")
    )

    /**
     * Parts that are no longer drawn but whose preferences must stay readable (and
     * restorable) for older backups and layouts: the Home music tile lost its transport
     * buttons, so `prev`, `play` and `next` are retired editor parts. They are excluded
     * from [parts] so the layout editor cannot offer dead controls, while [allKeys] still
     * accepts their old keys for backup import compatibility.
     */
    private val retiredParts: Map<String, List<String>> = mapOf(
        "music" to listOf("prev", "play", "next")
    )

    /**
     * Editor-only hook: records each part's un-transformed anchor in the canvas's
     * current coordinate system (the editor maps it to its preview). null in normal drawing.
     */
    fun interface Recorder {
        fun onAnchor(c: Canvas, widget: String, part: String, anchorX: Float, anchorY: Float,
                     w: Float, h: Float, visible: Boolean)
    }
    @Volatile var recorder: Recorder? = null

    private val fields = listOf(VISIBLE,DX,DY,DX_FINE,DY_FINE,SCALE,ALIGN,LINE,TEXT_SIZE)
    private val allParts: Map<String, List<String>> = linkedMapOf<String, List<String>>().apply {
        parts.forEach { (widget, roles) -> put(widget, roles) }
        retiredParts.forEach { (widget, roles) -> put(widget, (get(widget).orEmpty() + roles).distinct()) }
    }
    private val names = allParts.mapValues { (widget,roles) ->
        roles.associateWith { role -> fields.associateWith { "widgets.part.$widget.$role.$it" } }
    }
    fun key(widget:String, part:String, field:String) = names[widget]?.get(part)?.get(field)
        ?: "widgets.part.$widget.$part.$field"

    fun allKeys(): List<String> = allParts.flatMap { (widget, ps) ->
        ps.flatMap { part -> fields.map { key(widget, part, it) } }
    }

    /** Native built-in visibility defaults (matches compact 1x1 Weather & clean Calendar). */
    fun defaultVisible(widget: String, part: String): Boolean = when {
        widget == "calendar" && part == "weekday" -> false
        widget == "weather" -> when (part) {
            "icon" -> zes.grh.garaho.FactoryDefaults.WX_ICON_VISIBLE
            "value" -> zes.grh.garaho.FactoryDefaults.WX_VALUE_VISIBLE
            "city" -> zes.grh.garaho.FactoryDefaults.WX_CITY_VISIBLE
            "status" -> zes.grh.garaho.FactoryDefaults.WX_STATUS_VISIBLE
            "details" -> zes.grh.garaho.FactoryDefaults.WX_DETAILS_VISIBLE
            "forecast" -> zes.grh.garaho.FactoryDefaults.WX_FORECAST_VISIBLE
            else -> true
        }
        else -> true
    }

    fun defaultDx(widget: String, part: String): Int = if (widget == "weather") when (part) {
        "icon" -> zes.grh.garaho.FactoryDefaults.WX_ICON_DX
        "value" -> zes.grh.garaho.FactoryDefaults.WX_VALUE_DX
        "city" -> zes.grh.garaho.FactoryDefaults.WX_CITY_DX
        "status" -> zes.grh.garaho.FactoryDefaults.WX_STATUS_DX
        else -> 0
    } else 0

    fun defaultDy(widget: String, part: String): Int = if (widget == "weather") when (part) {
        "icon" -> zes.grh.garaho.FactoryDefaults.WX_ICON_DY
        "value" -> zes.grh.garaho.FactoryDefaults.WX_VALUE_DY
        "city" -> zes.grh.garaho.FactoryDefaults.WX_CITY_DY
        "status" -> zes.grh.garaho.FactoryDefaults.WX_STATUS_DY
        else -> 0
    } else 0

    fun defaultScale(widget: String, part: String): Int = when {
        widget == "weather" -> when (part) {
            "icon" -> zes.grh.garaho.FactoryDefaults.WX_ICON_SCALE
            "value" -> zes.grh.garaho.FactoryDefaults.WX_VALUE_SCALE
            "city" -> zes.grh.garaho.FactoryDefaults.WX_CITY_SCALE
            "status" -> zes.grh.garaho.FactoryDefaults.WX_STATUS_SCALE
            else -> 100
        }
        widget == "music" && part == "caption" -> zes.grh.garaho.FactoryDefaults.MUSIC_CAPTION_SCALE
        else -> 100
    }

    fun isVisible(prefs: SharedPreferences?, widget: String, part: String): Boolean {
        val def = defaultVisible(widget, part)
        return prefs?.getBoolean(key(widget, part, VISIBLE), def) ?: def
    }

    fun dx(prefs: SharedPreferences?, widget: String, part: String): Int {
        val def = defaultDx(widget, part)
        return prefs?.getInt(key(widget, part, DX), def)?.coerceIn(-100, 100) ?: def
    }

    fun dy(prefs: SharedPreferences?, widget: String, part: String): Int {
        val def = defaultDy(widget, part)
        return prefs?.getInt(key(widget, part, DY), def)?.coerceIn(-100, 100) ?: def
    }

    /** Exact horizontal offset in percent (-100.00f..100.00f), reading [DX_FINE] when stored and falling back to [DX]. */
    fun dxPercent(prefs: SharedPreferences?, widget: String, part: String): Float {
        if (prefs == null) return defaultDx(widget, part).toFloat()
        val fk = key(widget, part, DX_FINE)
        return if (prefs.contains(fk)) prefs.getInt(fk, 0).coerceIn(-10000, 10000) / 100f
        else dx(prefs, widget, part).toFloat()
    }

    /** Exact vertical offset in percent (-100.00f..100.00f), reading [DY_FINE] when stored and falling back to [DY]. */
    fun dyPercent(prefs: SharedPreferences?, widget: String, part: String): Float {
        if (prefs == null) return defaultDy(widget, part).toFloat()
        val fk = key(widget, part, DY_FINE)
        return if (prefs.contains(fk)) prefs.getInt(fk, 0).coerceIn(-10000, 10000) / 100f
        else dy(prefs, widget, part).toFloat()
    }

    /** Persists both high-precision hundredths-of-percent and legacy rounded integer percent keys together. */
    fun setOffsetPercent(prefs: SharedPreferences, widget: String, part: String, dxPct: Float, dyPct: Float) {
        val fx = kotlin.math.round(dxPct.coerceIn(-100f, 100f) * 100f).toInt().coerceIn(-10000, 10000)
        val fy = kotlin.math.round(dyPct.coerceIn(-100f, 100f) * 100f).toInt().coerceIn(-10000, 10000)
        prefs.edit()
            .putInt(key(widget, part, DX_FINE), fx)
            .putInt(key(widget, part, DY_FINE), fy)
            .putInt(key(widget, part, DX), kotlin.math.round(fx / 100f).toInt().coerceIn(-100, 100))
            .putInt(key(widget, part, DY), kotlin.math.round(fy / 100f).toInt().coerceIn(-100, 100))
            .apply()
    }

    fun scale(prefs: SharedPreferences?, widget: String, part: String): Int {
        val def = defaultScale(widget, part)
        return prefs?.getInt(key(widget, part, SCALE), def)?.coerceIn(50, 200) ?: def
    }

    fun align(prefs: SharedPreferences?, widget: String, part: String): Int =
        prefs?.getInt(key(widget, part, ALIGN), 0)?.coerceIn(0, 3) ?: 0

    fun line(prefs: SharedPreferences?, widget: String, part: String): Int =
        prefs?.getInt(key(widget, part, LINE), 100)?.coerceIn(50, 200) ?: 100

    /**
     * Music-caption glyph size as a percentage of the preset title/artist heights. This is
     * applied to Paint.textSize and re-runs layout/ellipsis — unlike [SCALE], which scales
     * the whole caption canvas (and its position) as a bitmap-like transform.
     */
    fun textSize(prefs: SharedPreferences?, widget: String, part: String): Int =
        prefs?.getInt(key(widget, part, TEXT_SIZE), TEXT_SIZE_DEFAULT)
            ?.coerceIn(TEXT_SIZE_MIN, TEXT_SIZE_MAX) ?: TEXT_SIZE_DEFAULT

    /**
     * Saves the canvas and applies the part's visibility/offset/scale around [anchorX],
     * [anchorY]. Returns false when the part is hidden (nothing saved); when true the
     * caller MUST call [Canvas.restore] after drawing.
     */
    fun begin(c: Canvas, prefs: SharedPreferences?, widget: String, part: String,
              anchorX: Float, anchorY: Float, w: Float, h: Float): Boolean {
        val visible = isVisible(prefs, widget, part)
        recorder?.onAnchor(c, widget, part, anchorX, anchorY, w, h, visible)
        if (!visible) return false
        c.save()
        if (prefs != null) {
            val ox = dxPercent(prefs, widget, part) * w / 100f
            val oy = dyPercent(prefs, widget, part) * h / 100f
            val s = scale(prefs, widget, part) / 100f
            if (ox != 0f || oy != 0f) c.translate(ox, oy)
            if (s != 1f) c.scale(s, s, anchorX, anchorY)
        }
        return true
    }
}
