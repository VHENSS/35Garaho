package zes.grh.widget.weather

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.widget.WidgetGrid
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetParts
import zes.grh.widget.WidgetSize
import zes.grh.widget.WidgetSizes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.min
import kotlin.math.roundToInt

/** Preferences that can change which size the weather tile currently occupies. */
private val WEATHER_SIZE_PREFS = setOf("tiles", "tilesAll", "cols", "rows", "paged", "board.infinite", "all") + WeatherLayout.allKeys()

/** The weather tile has no background service. Only a visible launcher schedules refreshes. */
class Weather(
    val activity: Activity,
    val prefs: SharedPreferences,
    val invalidate: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val privateData = activity.getSharedPreferences("weather_private", Context.MODE_PRIVATE)
    private val cache = activity.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)
    private val client = WeatherClient(cache)
    private val renderer = WeatherRenderer(activity)
    private var periodic: Job? = null
    private var panel: WeatherEditor? = null
    private var running = false
    private var manualRefresh = false
    private var watchingSize = false

    // The layout preset is stored per tile size, so resizing the tile (or restoring a
    // backup) must pick the preset that belongs to the new span without restarts.
    private val sizeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in WEATHER_SIZE_PREFS) {
            syncLayout()
            invalidate()
        }
    }

    internal companion object {
        val intervals = intArrayOf(30, 60, 120, 240, 360)
        val names = listOf("temp", "condition", "high", "low", "humidity", "precipProbability", "windSpeed")
        fun privateString(data: SharedPreferences, key: String, fallback: String = "") =
            data.getString(key, fallback) ?: fallback
    }

    @Suppress("DEPRECATION")
    private fun readQuery(): Query {
        val provider = Source.fromStored(prefs.getInt("weather.source", 0))
        fun read(key: String) = privateString(privateData, key)
        val place = Place(read("name"), read("lat").toDoubleOrNull() ?: 0.0,
            read("lon").toDoubleOrNull() ?: 0.0, read("zone"), country = read("country"))
        val locale = activity.resources.configuration.locale.language
        // A stored JMA office code only belongs to the JMA provider. Keeping it out of every
        // other provider's query prevents a stale area from blocking a non-Japan location.
        val region = if (provider == Source.JMA) read("region") else ""
        return Query(provider, place, region, if (locale in listOf("ja", "zh", "ko")) locale else "en",
            read("key." + provider.name), read("host"), read("url"), read("headers"),
            names.map { privateString(privateData, "field.$it", "$.$it") })
    }

    private fun interval() = prefs.getInt("weather.interval", 60).takeIf { it in intervals } ?: 60

    private fun configured(query: Query) = privateData.getString("active", null) == query.source.name

    fun isConfigured(): Boolean = configured(readQuery())

    /** Concise localized summary of the active weather location and API source. */
    fun statusSummary(): String {
        val query = readQuery()
        if (!configured(query)) return activity.getString(R.string.wx_unconfigured_prompt)
        val sources = activity.resources.getStringArray(R.array.wx_sources)
        val sourceLabel = sources.getOrNull(query.source.ordinal) ?: query.source.name
        val placeLabel = when {
            query.source == Source.JMA && query.jmaCode.isNotBlank() ->
                JmaAreas.label(query.jmaCode, query.language)?.takeIf { it.isNotBlank() } ?: query.place.name
            query.place.name.isNotBlank() -> query.place.name
            query.source == Source.CUSTOM && query.url.isNotBlank() -> query.url.removePrefix("https://").substringBefore('/')
            else -> activity.getString(R.string.wx_here)
        }
        return if (placeLabel.isNotBlank()) "$placeLabel · $sourceLabel" else sourceLabel
    }

    /** Trigger an immediate weather fetch when configured, or open setup if unconfigured. */
    fun refreshNow() {
        val query = readQuery()
        if (!configured(query)) {
            settings()
            return
        }
        // Explicit user retry: bypass the polite cooldown/min-gap for this one request.
        manualRefresh = true
        cache.edit().putLong("timestamp", 0L).apply()
        refresh()
    }
    /**
     * Never hand out a previously cached non-JMA report for a Japan location: after the
     * compliance change the detail page must show the calm JMA notice instead of stale data.
     */
    internal fun currentReport(): Report? =
        if (JmaPolicy.route(readQuery()) == JmaPolicy.Route.ALLOWED) cached() else null

    /** Localized, calm explanation for a blocked stored configuration; null when allowed. */
    internal fun complianceNotice(): String? = when (JmaPolicy.route(readQuery())) {
        JmaPolicy.Route.ALLOWED -> null
        JmaPolicy.Route.NON_JMA_IN_JAPAN -> activity.getString(R.string.garaho_wx_jma_required)
        JmaPolicy.Route.JMA_JAPAN_ONLY, JmaPolicy.Route.JMA_AREA_REQUIRED ->
            activity.getString(R.string.garaho_wx_jma_japan_only)
    }

    internal fun currentSource(): Source = readQuery().source

    private fun cached(): Report? = runCatching {
        if (!configured(readQuery())) null else Report.decode(privateString(cache, "report"))
    }.getOrNull()

    /** Pick the preset remembered for the size the weather tile occupies right now. */
    private fun syncLayout() {
        val size = WidgetSizes.current(prefs, "weather")
        renderer.layout = WeatherLayout.mode(prefs, size)
    }

    private fun accept(report: Report) {
        cache.edit().putString("report", report.encode()).putLong("timestamp", System.currentTimeMillis()).apply()
        renderer.update(report, 0)
        invalidate()
    }

    /** Calm notice shown when a stored configuration violates the Japan-only JMA rule. */
    private fun routeNotice(query: Query): Int? = when (JmaPolicy.route(query)) {
        JmaPolicy.Route.ALLOWED -> null
        JmaPolicy.Route.NON_JMA_IN_JAPAN -> R.string.garaho_wx_jma_required
        JmaPolicy.Route.JMA_JAPAN_ONLY, JmaPolicy.Route.JMA_AREA_REQUIRED ->
            R.string.garaho_wx_jma_japan_only
    }

    private fun refresh() {
        periodic?.cancel()
        syncLayout()
        val query = readQuery()
        if (!configured(query)) {
            renderer.update(null, R.string.wx_tap)
            invalidate()
            return
        }
        // Never send a Japan forecast query to a non-JMA provider and never fall back to one
        // when JMA fails: block before any network work and show a calm, flat notice instead.
        val blocked = routeNotice(query)
        if (blocked != null) {
            manualRefresh = false
            renderer.update(null, blocked)
            invalidate()
            return
        }
        val old = cached()
        renderer.update(old, if (old != null) 0 else R.string.wx_now)
        invalidate()
        if (!running) {
            manualRefresh = false
            return
        }
        val forced = manualRefresh
        manualRefresh = false
        periodic = scope.launch {
            var manual = forced
            while (isActive) {
                val now = System.currentTimeMillis()
                val elapsed = now - cache.getLong("timestamp", 0)
                val frequency = interval() * 60_000L
                // The client's per-provider gate owns min-gap + exponential failure cooldown;
                // never busy-poll while it is waiting.
                val wait = client.waitMs(query.source.name)
                when {
                    manual || (wait <= 0L && elapsed !in 0L until frequency) -> {
                        try {
                            val report = withContext(Dispatchers.IO) { client.fetch(query, manual = manual) }
                            manual = false
                            accept(report)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (throttled: WeatherThrottledException) {
                            manual = false
                            delay(throttled.waitMs.coerceAtLeast(1_000L))
                        } catch (_: Exception) {
                            manual = false
                            renderer.update(cached(), R.string.wx_retry)
                            invalidate()
                        }
                    }
                    wait > 0L -> delay(wait)
                    else -> delay(frequency - elapsed)
                }
            }
        }
    }

    fun start() {
        running = true
        if (!watchingSize) {
            prefs.registerOnSharedPreferenceChangeListener(sizeListener)
            watchingSize = true
        }
        refresh()
    }

    fun stop() {
        running = false
        periodic?.cancel()
        panel?.stopLocation()
        if (watchingSize) {
            prefs.unregisterOnSharedPreferenceChangeListener(sizeListener)
            watchingSize = false
        }
    }

    fun destroy() {
        stop()
        panel?.close()
        scope.cancel()
    }

    fun settings(onClosed: (() -> Unit)? = null) {
        if (activity.isFinishing || activity.isDestroyed || panel != null) return
        val time = cache.getLong("timestamp", 0)
        val last = if (time > 0) {
            val stamp = Date(time)
            DateFormat.getMediumDateFormat(activity).format(stamp) + " " + DateFormat.getTimeFormat(activity).format(stamp)
        } else ""
        val currentSize = WidgetSizes.current(prefs, "weather")
        val layouts = WidgetSize.values().associateWith { WeatherLayout.mode(prefs, it) }
        panel = WeatherEditor(activity, prefs, privateData, client, readQuery(), interval(), last,
            currentSize, layouts, cached(),
            onDismiss = {
                panel = null
                onClosed?.invoke()
            },
            onClear = {
                periodic?.cancel()
                privateData.edit().clear().apply()
                cache.edit().clear().apply()
                WeatherLayout.reset(prefs.edit().remove("weather.source").remove("weather.interval")).apply()
                refresh()
                onClosed?.invoke()
            },
            onSave = { query, minutes, preview, chosen ->
                periodic?.cancel()
                if (query != readQuery()) cache.edit().clear().apply()
                val data = privateData.edit()
                    .putString("active", query.source.name)
                    .putString("name", query.place.name)
                    .putString("lat", query.place.lat.toString())
                    .putString("lon", query.place.lon.toString())
                    .putString("zone", query.place.zone)
                    .putString("country", query.place.country)
                    .putString("region", if (query.source == Source.JMA) query.jmaCode else "")
                    .putString("host", query.host)
                    .putString("url", query.url)
                    .putString("headers", query.headers)
                    .putString("key." + query.source.name, query.key)
                names.forEachIndexed { i, key ->
                    data.putString("field.$key", query.paths.getOrElse(i) { "" })
                }
                data.apply()
                val editor = prefs.edit()
                    .putInt("weather.source", query.source.code)
                    .putInt("weather.interval", minutes)
                WeatherLayout.remember(editor, chosen)
                editor.apply()
                if (preview != null) accept(preview)
                refresh()
                onClosed?.invoke()
            })
        panel?.show()
    }

    fun onPermissionResult() {
        panel?.onPermissionResult()
    }

    fun draw(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, font: Typeface) =
        draw(c, w, h, ink, accent, font, w < h * 1.5f)

    /**
     * Explicit size for grids with independent cell width and height.
     *
     * [oneByOne] is true only for a 1×1 span: the renderer then draws just the condition
     * icon + temperature and leaves city/status/details/forecast hidden (unless one of
     * them was explicitly enabled in the widget parts editor). Wider spans keep the
     * existing detailed presets; the parameter defaults to false for previews/callers.
     */
    fun draw(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, font: Typeface, expanded: Boolean,
             oneByOne: Boolean = false) {
        renderer.draw(c, w, h, ink, accent, font, expanded, oneByOne)
    }
}

internal class WeatherRenderer(val activity: Activity) {
    private val fontPrefs = activity.getSharedPreferences("desktop", Context.MODE_PRIVATE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(activity) }
    private val grid = WidgetGrid()
    private val icons = intArrayOf(
        R.drawable.weather_sun, R.drawable.weather_moon, R.drawable.weather_partly,
        R.drawable.weather_partly_night, R.drawable.weather_cloud, R.drawable.weather_drizzle,
        R.drawable.weather_rain, R.drawable.weather_storm, R.drawable.weather_snow_light,
        R.drawable.weather_snow, R.drawable.weather_sleet, R.drawable.weather_mist,
        R.drawable.weather_wind, R.drawable.weather_unknown
    )
    private val skies = activity.resources.getStringArray(R.array.wx_skies)
    private data class Column(val day: String, val symbol: Drawable, val range: String)

    /** One of the per-size layout presets; [Weather.syncLayout] keeps this in step. */
    var layout = WidgetLayoutMode.GRID

    private var icon = iconFor(Sky.UNKNOWN)
    private var city = activity.getString(R.string.wx_choose)
    private var degrees = ""
    private var status = activity.getString(R.string.wx_tap)
    private var range = ""
    private var measured = ""
    private var days = emptyList<Column>()
    private var stale = false

    /** True while drawing a 1×1 span: non-core parts default to hidden. */
    private var oneByOne = false

    private fun iconFor(sky: Sky): Drawable = requireNotNull(ContextCompat.getDrawable(activity, icons[sky.ordinal])).mutate()

    @Suppress("DEPRECATION")
    fun update(report: Report?, notice: Int) {
        stale = notice == R.string.wx_retry && report != null
        city = report?.city ?: activity.getString(if (notice == R.string.wx_tap) R.string.wx_choose else R.string.wx_title)
        icon = iconFor(report?.sky ?: Sky.UNKNOWN)
        degrees = report?.temp?.let { "$it°" }.orEmpty()
        status = when {
            report == null -> activity.getString(notice)
            // JMA weathers are official Japanese wording; keep the tile's summary localized
            // from the Sky mapping (the verbatim bulletin stays in Weather Detail).
            report.jma != null -> skies.getOrNull(report.sky.ordinal)?.takeIf { it.isNotBlank() }
                ?: activity.getString(R.string.wx_unavailable)
            report.description.isNotBlank() -> report.description
            report.sky == Sky.UNKNOWN -> activity.getString(R.string.wx_unavailable)
            else -> skies[report.sky.ordinal]
        }
        range = highs(report?.high, report?.low)
        measured = listOfNotNull(
            report?.feels?.let { activity.getString(R.string.wx_feels) + " $it°" },
            report?.humidity?.let { activity.getString(R.string.wx_humid) + " $it%" },
            if (report != null && report.temp == null) activity.getString(R.string.wx_forecast_only) else null
        ).joinToString("   ")
        val dates = dateFormat("yyyy-MM-dd", TimeZone.getDefault())
        val week = SimpleDateFormat("EEE", activity.resources.configuration.locale)
        days = report?.days?.mapNotNull { day ->
            runCatching { Column(week.format(requireNotNull(dates.parse(day.date))), iconFor(day.sky), day.range) }
                .getOrNull()
        }.orEmpty()
    }

    private fun image(c: Canvas, drawable: Drawable, x: Float, y: Float, size: Float) {
        val radius = (size / 2).roundToInt().coerceAtLeast(1)
        val cx = x.roundToInt()
        val cy = y.roundToInt()
        drawable.setBounds(cx - radius, cy - radius, cx + radius, cy + radius)
        drawable.draw(c)
    }

    /** Square optical box centred on ([cx], [cy]) for the normalised 24×24 weather art. */
    private fun drawIcon(c: Canvas, cx: Float, cy: Float, size: Float) {
        val radius = (size / 2).roundToInt().coerceAtLeast(1)
        val x = cx.roundToInt()
        val y = cy.roundToInt()
        icon.setBounds(x - radius, y - radius, x + radius, y + radius)
        icon.draw(c)
    }

    private fun line(c: Canvas, value: String, x: Float, centerY: Float, size: Float, width: Float,
                     align: Paint.Align, face: Typeface) {
        if (value.isEmpty() || width <= 0f) return
        paint.typeface = face
        paint.textAlign = align
        paint.textSize = size
        val required = paint.measureText(value)
        if (required > width) paint.textSize = size * width / required
        c.drawText(value, x, centerY - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    private fun centered(c: Canvas, value: String, centerX: Float, centerY: Float, size: Float, width: Float,
                         face: Typeface) {
        if (value.isEmpty() || width <= 0f) return
        paint.typeface = face
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        val required = paint.measureText(value)
        if (required > width) paint.textSize = size * width / required
        c.drawText(value, centerX, centerY - (paint.ascent() + paint.descent()) / 2f, paint)
    }

    private fun staleDot(c: Canvas, w: Float, accent: Int, ink: Int) {
        if (!stale) return
        paint.color = accent
        c.drawCircle(w * 0.92f, w * 0.075f, w * 0.014f, paint)
        paint.color = ink
    }

    private fun blockTargetX(align: Int, w: Float): Float = when (align) {
        1 -> w * .25f
        3 -> w * .75f
        else -> w * .5f
    }

    private fun iconTargetX(align: Int, w: Float): Float = when (align) {
        1 -> w * .20f
        3 -> w * .80f
        else -> w * .5f
    }

    /** Draw one text row either with the preset placement or the tile-wide alignment override. */
    private fun drawRow(c: Canvas, value: String, x: Float, y: Float, size: Float, width: Float,
                        align: Paint.Align, face: Typeface, w: Float, override: Int) {
        if (override == 0) {
            if (align == Paint.Align.CENTER) centered(c, value, x, y, size, width, face)
            else line(c, value, x, y, size, width, align, face)
        } else {
            val area = w * .88f
            when (override) {
                1 -> line(c, value, w * .06f, y, size, area, Paint.Align.LEFT, face)
                2 -> centered(c, value, w * .5f, y, size, area, face)
                else -> line(c, value, w * .94f, y, size, area, Paint.Align.RIGHT, face)
            }
        }
    }

    /**
     * Single text role (value/city/status): hidden parts are skipped; scale/move use
     * the preset visual anchor, or the left/centre/right anchor when alignment is explicit.
     */
    private fun partText(c: Canvas, part: String, value: String, x: Float, y: Float, size: Float,
                         width: Float, align: Paint.Align, face: Typeface, w: Float, h: Float,
                         anchorX: Float, anchorY: Float = y) {
        if (value.isEmpty() || width <= 0f) return
        val a = WidgetParts.align(fontPrefs, "weather", part)
        val ax = if (a == 0) anchorX else when (a) {
            1 -> w * .06f
            2 -> w * .5f
            else -> w * .94f
        }
        if (!beginPart(c, part, ax, anchorY, w, h)) return
        drawRow(c, value, x, y, size, width, align, face, w, a)
        c.restore()
    }

    /** Main weather icon; forecast column icons are owned by the forecast part instead. */
    private fun partIcon(c: Canvas, cx: Float, cy: Float, size: Float, w: Float, h: Float) {
        val a = WidgetParts.align(fontPrefs, "weather", "icon")
        val ax = if (a == 0) cx else iconTargetX(a, w)
        if (!beginPart(c, "icon", ax, cy, w, h)) return
        if (a != 0) c.translate(ax - cx, 0f)
        drawIcon(c, cx, cy, size)
        c.restore()
    }

    /**
     * `details` group: range + measured rows share one transform and one line-spacing
     * factor. [measuredAlwaysGap] keeps the grid preset's fixed second-row offset even
     * when the range text is empty; the stack preset omits the gap in that case.
     */
    private fun detailsPart(c: Canvas, w: Float, h: Float, defaultX: Float, anchorX: Float,
                            anchorY: Float, yRange: Float, sizeRange: Float, sizeMeasured: Float,
                            gap: Float, width: Float, face: Typeface, defaultAlign: Paint.Align,
                            measuredAlwaysGap: Boolean) {
        if (range.isBlank() && measured.isBlank()) return
        val a = WidgetParts.align(fontPrefs, "weather", "details")
        val ax = if (a == 0) anchorX else when (a) {
            1 -> w * .06f
            2 -> w * .5f
            else -> w * .94f
        }
        if (!beginPart(c, "details", ax, anchorY, w, h)) return
        val lf = WidgetParts.line(fontPrefs, "weather", "details") / 100f
        if (range.isNotBlank()) drawRow(c, range, defaultX, yRange, sizeRange, width, defaultAlign, face, w, a)
        if (measured.isNotBlank()) {
            val y = if (range.isNotBlank() || measuredAlwaysGap) yRange + gap * lf else yRange
            drawRow(c, measured, defaultX, y, sizeMeasured, width, defaultAlign, face, w, a)
        }
        c.restore()
    }

    /**
     * 1×1 visibility rule: explicit `widgets.part.weather.<part>.visible` wins; otherwise
     * only [WeatherOneByOne.parts] (icon + value) show. Wider spans keep [WidgetParts]
     * defaults (handled by [WidgetParts.begin] itself; the extra gate is a no-op there).
     */
    private fun weatherPartVisible(part: String): Boolean {
        if (!oneByOne) return true
        val key = WidgetParts.key("weather", part, WidgetParts.VISIBLE)
        return if (fontPrefs.contains(key)) fontPrefs.getBoolean(key, true)
        else part in WeatherOneByOne.parts
    }

    /** True when the user explicitly enabled a wider-only weather part for a 1×1 tile. */
    private fun hasOneByOneExtras(): Boolean = WeatherOneByOne.optionalParts.any { part ->
        val key = WidgetParts.key("weather", part, WidgetParts.VISIBLE)
        fontPrefs.contains(key) && fontPrefs.getBoolean(key, true)
    }

    /**
     * Shared part gate. [WidgetParts.begin] still records the anchor for the layout editor
     * and applies the user's move/scale transforms; a 1×1 span then hides the non-core
     * parts unless they were explicitly enabled.
     */
    private fun beginPart(c: Canvas, part: String, ax: Float, ay: Float, w: Float, h: Float): Boolean {
        val started = WidgetParts.begin(c, fontPrefs, "weather", part, ax, ay, w, h)
        if (!started) return false
        if (!weatherPartVisible(part)) {
            c.restore()
            return false
        }
        return true
    }

    /** Ultra-minimal 1×1 content: only the condition icon and the temperature. */
    private fun drawOneByOne(c: Canvas, w: Float, h: Float, valueFont: Typeface) {
        val cx = w * .5f
        partIcon(c, cx, WeatherOneByOne.iconCenterY(h), WeatherOneByOne.iconSide(w, h), w, h)
        partText(c, "value", WeatherOneByOne.temperature(degrees), cx,
            WeatherOneByOne.temperatureCenterY(h), WeatherOneByOne.temperatureSize(w, h),
            WeatherOneByOne.textWidth(w), Paint.Align.CENTER, valueFont, w, h, cx)
    }

    fun draw(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, font: Typeface, expanded: Boolean,
             oneByOne: Boolean = false) {
        if (w < 2f || h < 2f) return
        val valueFont = WidgetFonts.resolve(fontPrefs, "weather", "value", font)
        val cityFont = WidgetFonts.resolve(fontPrefs, "weather", "city", font)
        val statusFont = WidgetFonts.resolve(fontPrefs, "weather", "status", font)
        val detailFont = WidgetFonts.resolve(fontPrefs, "weather", "details", font)
        paint.color = ink
        paint.alpha = 255
        this.oneByOne = oneByOne
        try {
            if (oneByOne && !hasOneByOneExtras()) {
                drawOneByOne(c, w, h, valueFont)
                return
            }
            if (oneByOne) {
                // The user added one or more wider-size parts to this 1×1 tile: reuse the
                // detailed grid with the 1×1 visibility rule and details/forecast enabled.
                drawGridParts(c, w, h, ink, accent, true,
                    valueFont, cityFont, statusFont, detailFont)
                return
            }
            when (layout) {
                WidgetLayoutMode.GRID -> drawGridParts(c, w, h, ink, accent, expanded,
                    valueFont, cityFont, statusFont, detailFont)
                WidgetLayoutMode.STACK -> drawStackParts(c, w, h, ink, accent, expanded, minimal = false,
                    valueFont = valueFont, cityFont = cityFont, statusFont = statusFont, detailFont = detailFont)
                WidgetLayoutMode.MINIMAL -> drawStackParts(c, w, h, ink, accent, expanded, minimal = true,
                    valueFont = valueFont, cityFont = cityFont, statusFont = statusFont, detailFont = detailFont)
            }
        } finally {
            this.oneByOne = false
        }
    }

    // --- per-part edit paths (visibility / position / scale / alignment / line spacing) ---

    /** Grid preset with each part isolated so it can be hidden, moved, scaled and aligned. */
    private fun drawGridParts(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, expanded: Boolean,
                              valueFont: Typeface, cityFont: Typeface, statusFont: Typeface,
                              detailFont: Typeface) {
        grid.measure(w, h)
        val side = grid.iconSide
        val icx = grid.iconLeft + side * .5f
        val icy = grid.iconTop + side * .5f
        val ia = WidgetParts.align(fontPrefs, "weather", "icon")
        val iax = if (ia == 0) icx else iconTargetX(ia, w)
        if (beginPart(c, "icon", iax, icy, w, h)) {
            if (ia != 0) c.translate(iax - icx, 0f)
            icon.setBounds(grid.iconLeft, grid.iconTop, grid.iconLeft + side, grid.iconTop + side)
            icon.draw(c)
            c.restore()
        }
        val tx = grid.textX
        val tw = grid.textW
        val anchorX = tx + tw * .5f
        if (degrees.isNotEmpty()) {
            partText(c, "value", degrees, tx, grid.coreY, grid.primary, tw,
                Paint.Align.LEFT, valueFont, w, h, anchorX)
            partText(c, "city", city, tx, grid.row2, grid.secondary, tw,
                Paint.Align.LEFT, cityFont, w, h, anchorX)
            paint.alpha = 188
            partText(c, "status", status, tx, grid.row3, grid.tertiary, tw,
                Paint.Align.LEFT, statusFont, w, h, anchorX)
            paint.alpha = 255
        } else {
            partText(c, "city", city, tx, grid.coreY, grid.primary * .62f, tw,
                Paint.Align.LEFT, cityFont, w, h, anchorX)
            paint.alpha = 188
            partText(c, "status", status, tx, grid.row2, grid.tertiary, tw,
                Paint.Align.LEFT, statusFont, w, h, anchorX)
            paint.alpha = 255
        }
        staleDot(c, w, accent, ink)
        if (!expanded) return
        val extra = days.isNotEmpty() || range.isNotBlank() || measured.isNotBlank()
        if (!extra) return
        val detailY = w * .53f
        val detailGap = w * .082f
        detailsPart(c, w, h, tx, anchorX,
            detailY + (if (measured.isNotBlank()) {
                if (range.isBlank()) detailGap else detailGap * .5f
            } else 0f),
            detailY, grid.tertiary * 1.08f, grid.tertiary * .86f, detailGap, tw,
            detailFont, Paint.Align.LEFT, measuredAlwaysGap = true)
        if (days.isEmpty()) return
        val fa = WidgetParts.align(fontPrefs, "weather", "forecast")
        val fx = grid.start + (grid.right - grid.start) * .5f
        val fy = w * .8025f
        val fax = if (fa == 0) fx else blockTargetX(fa, w)
        if (!beginPart(c, "forecast", fax, fy, w, h)) return
        if (fa != 0) c.translate(fax - fx, 0f)
        val lf = WidgetParts.line(fontPrefs, "weather", "forecast") / 100f
        val baseStep = (grid.right - grid.start) / days.size
        val step = baseStep * lf
        val labelY = w * .70f
        val iconY = w * .80f
        val rangeY = w * .905f
        val iconSize = min(baseStep * .62f, w * .105f)
        for (i in days.indices) {
            val col = days[i]
            val cx = fx + (i + .5f - days.size * .5f) * step
            paint.alpha = 180
            line(c, col.day, cx, labelY, w * .046f, baseStep * .86f, Paint.Align.CENTER, detailFont)
            image(c, col.symbol, cx, iconY, iconSize)
            paint.alpha = 255
            line(c, col.range, cx, rangeY, w * .044f, baseStep * .90f, Paint.Align.CENTER, detailFont)
        }
        c.restore()
    }

    /** Stack / minimal presets with the same per-part overrides. */
    private fun drawStackParts(c: Canvas, w: Float, h: Float, ink: Int, accent: Int, expanded: Boolean,
                               minimal: Boolean, valueFont: Typeface, cityFont: Typeface,
                               statusFont: Typeface, detailFont: Typeface) {
        val cx = w * .5f
        val extra = days.isNotEmpty() || range.isNotBlank() || measured.isNotBlank()
        if (minimal) {
            if (expanded) {
                partIcon(c, cx, h * .33f, w * .30f, w, h)
                if (degrees.isNotEmpty()) {
                    partText(c, "value", degrees, cx, h * .63f, w * .23f, w * .86f,
                        Paint.Align.CENTER, valueFont, w, h, cx)
                } else {
                    partText(c, "city", city, cx, h * .63f, w * .14f, w * .86f,
                        Paint.Align.CENTER, cityFont, w, h, cx)
                }
            } else {
                partIcon(c, cx, h * .28f, min(h * .34f, w * .24f), w, h)
                if (degrees.isNotEmpty()) {
                    partText(c, "value", degrees, cx, h * .64f, min(h * .50f, w * .24f), w * .86f,
                        Paint.Align.CENTER, valueFont, w, h, cx)
                } else {
                    partText(c, "city", city, cx, h * .64f, min(h * .30f, w * .14f), w * .86f,
                        Paint.Align.CENTER, cityFont, w, h, cx)
                }
            }
            staleDot(c, w, accent, ink)
            return
        }
        if (!expanded) {
            partIcon(c, cx, h * .22f, min(h * .30f, w * .22f), w, h)
            if (degrees.isNotEmpty()) {
                partText(c, "value", degrees, cx, h * .53f, min(h * .46f, w * .20f), w * .86f,
                    Paint.Align.CENTER, valueFont, w, h, cx)
                partText(c, "city", city, cx, h * .775f, min(h * .15f, w * .078f), w * .88f,
                    Paint.Align.CENTER, cityFont, w, h, cx)
                paint.alpha = 188
                partText(c, "status", status, cx, h * .93f, min(h * .11f, w * .060f), w * .88f,
                    Paint.Align.CENTER, statusFont, w, h, cx)
                paint.alpha = 255
            } else {
                partText(c, "city", city, cx, h * .55f, min(h * .30f, w * .13f), w * .88f,
                    Paint.Align.CENTER, cityFont, w, h, cx)
                paint.alpha = 188
                partText(c, "status", status, cx, h * .74f, min(h * .12f, w * .065f), w * .88f,
                    Paint.Align.CENTER, statusFont, w, h, cx)
                paint.alpha = 255
            }
            staleDot(c, w, accent, ink)
            return
        }
        if (extra) {
            val iconSize = min(w * .24f, h * .26f)
            partIcon(c, cx, h * .165f, iconSize, w, h)
            if (degrees.isNotEmpty()) {
                partText(c, "value", degrees, cx, h * .36f, w * .20f, w * .86f,
                    Paint.Align.CENTER, valueFont, w, h, cx)
                partText(c, "city", city, cx, h * .515f, w * .068f, w * .86f,
                    Paint.Align.CENTER, cityFont, w, h, cx)
                paint.alpha = 188
                partText(c, "status", status, cx, h * .595f, w * .050f, w * .86f,
                    Paint.Align.CENTER, statusFont, w, h, cx)
                paint.alpha = 255
            } else {
                partText(c, "city", city, cx, h * .39f, w * .115f, w * .86f,
                    Paint.Align.CENTER, cityFont, w, h, cx)
                paint.alpha = 188
                partText(c, "status", status, cx, h * .52f, w * .055f, w * .86f,
                    Paint.Align.CENTER, statusFont, w, h, cx)
                paint.alpha = 255
            }
            staleDot(c, w, accent, ink)
            var detailY = h * (if (degrees.isNotEmpty()) .675f else .635f)
            val detailGap = h * .06f
            detailsPart(c, w, h, cx, cx,
                detailY + (if (range.isNotBlank() && measured.isNotBlank()) detailGap * .5f else 0f),
                detailY, w * .050f, w * .042f, detailGap, w * .86f,
                detailFont, Paint.Align.CENTER, measuredAlwaysGap = false)
            if (days.isEmpty()) return
            val fa = WidgetParts.align(fontPrefs, "weather", "forecast")
            val fx = w * .5f
            val fy = h * .885f
            val fax = if (fa == 0) fx else blockTargetX(fa, w)
            if (!beginPart(c, "forecast", fax, fy, w, h)) return
            if (fa != 0) c.translate(fax - fx, 0f)
            val lf = WidgetParts.line(fontPrefs, "weather", "forecast") / 100f
            val baseStep = (w * .88f) / days.size
            val step = baseStep * lf
            for (i in days.indices) {
                val col = days[i]
                val x = fx + (i + .5f - days.size * .5f) * step
                paint.alpha = 180
                line(c, col.day, x, h * .815f, w * .043f, baseStep * .88f, Paint.Align.CENTER, detailFont)
                paint.alpha = 255
                drawIcon(c, x, h * .885f, min(baseStep * .50f, w * .105f))
                line(c, col.range, x, h * .955f, w * .040f, baseStep * .88f, Paint.Align.CENTER, detailFont)
            }
            c.restore()
            return
        }
        // 4×4 with no detail/forecast rows: centre the main block vertically.
        if (degrees.isNotEmpty()) {
            partIcon(c, cx, h * .28f, min(w * .26f, h * .26f), w, h)
            partText(c, "value", degrees, cx, h * .50f, w * .21f, w * .86f,
                Paint.Align.CENTER, valueFont, w, h, cx)
            partText(c, "city", city, cx, h * .665f, w * .070f, w * .86f,
                Paint.Align.CENTER, cityFont, w, h, cx)
            paint.alpha = 188
            partText(c, "status", status, cx, h * .755f, w * .052f, w * .86f,
                Paint.Align.CENTER, statusFont, w, h, cx)
            paint.alpha = 255
        } else {
            partIcon(c, cx, h * .31f, min(w * .26f, h * .26f), w, h)
            partText(c, "city", city, cx, h * .53f, w * .125f, w * .86f,
                Paint.Align.CENTER, cityFont, w, h, cx)
            paint.alpha = 188
            partText(c, "status", status, cx, h * .67f, w * .058f, w * .86f,
                Paint.Align.CENTER, statusFont, w, h, cx)
            paint.alpha = 255
        }
        staleDot(c, w, accent, ink)
    }
}
