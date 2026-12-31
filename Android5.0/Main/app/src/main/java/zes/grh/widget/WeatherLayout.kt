package zes.grh.widget.weather

import android.content.SharedPreferences
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import kotlin.math.min

/**
 * Persisted weather-tile arrangements, remembered per tile size.
 *
 * The legacy single `weather.layout` key is still read as a fallback so a
 * preset saved before the per-size selectors existed keeps working; the next
 * save writes all three per-size keys and drops the legacy key.
 */
internal object WeatherLayout {
    const val LEGACY = "weather.layout"
    private const val PREFIX = "weather.layout."
    val DEFAULT = WidgetLayoutMode.GRID

    fun key(size: WidgetSize): String = PREFIX + size.key

    fun mode(prefs: SharedPreferences, size: WidgetSize): WidgetLayoutMode =
        WidgetLayoutMode.parse(prefs.getString(key(size), null) ?: prefs.getString(LEGACY, null))

    fun remember(edit: SharedPreferences.Editor, layouts: Map<WidgetSize, WidgetLayoutMode>) {
        WidgetSize.values().forEach { edit.putString(key(it), (layouts[it] ?: DEFAULT).key) }
        edit.remove(LEGACY)
    }

    fun reset(edit: SharedPreferences.Editor): SharedPreferences.Editor {
        edit.remove(LEGACY)
        WidgetSize.values().forEach { edit.remove(key(it)) }
        return edit
    }

    /** Every preference name owned by this object, for reset and backup wiring. */
    fun allKeys(): List<String> = listOf(LEGACY) + WidgetSize.values().map { key(it) }
}

/**
 * Ultra-minimal 1×1 weather contract.
 *
 * A 1×1 tile shows only the condition icon and the temperature. City, status/hint,
 * details and forecast stay hidden unless the user explicitly marks one of them visible
 * through the existing `widgets.part.weather.<part>.visible` keys. The geometry lives
 * here, free of Android types, so it can be verified by JVM tests and stays the single
 * source of truth for [WeatherRenderer].
 */
internal object WeatherOneByOne {
    /** Parts visible by default on a 1×1 tile. */
    val parts: List<String> = listOf("icon", "value")

    /** Wider-size parts that only appear on 1×1 when explicitly enabled. */
    val optionalParts: List<String> = listOf("city", "status", "details", "forecast")

    const val NO_TEMPERATURE = "--°"

    fun isOneByOne(w: Int, h: Int): Boolean = w == 1 && h == 1

    /** Temperature text, or the `--°` placeholder when no reading is available. */
    fun temperature(degrees: String): String = degrees.trim().ifEmpty { NO_TEMPERATURE }

    fun iconSide(w: Float, h: Float): Float = min(w, h) * .34f
    fun iconCenterY(h: Float): Float = h * .32f
    fun temperatureCenterY(h: Float): Float = h * .69f
    fun temperatureSize(w: Float, h: Float): Float = min(w, h) * .32f
    fun textWidth(w: Float): Float = w * .86f
}
