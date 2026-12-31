package zes.grh.widget

import android.content.SharedPreferences

/**
 * Pure visibility rules for the non-clock built-in widgets whose elements are stored by
 * [WidgetParts] (`widgets.part.<widget>.<part>.visible`).
 *
 * Clock blocks have their own `visible` field in the clock JSON; this helper only covers
 * calendar, weather, alarm, music and controls. An explicit pref always wins. When no pref is
 * stored the size-aware default applies:
 *
 *  - calendar.weekday is hidden by default (unchanged behaviour);
 *  - a 1x1 weather tile only shows Icon and Temperature; city/status/details/forecast are
 *    hidden but can be added (explicit `true`) at any time;
 *  - every other part defaults to visible.
 *
 * A part is never deleted: hiding only stores `visible = false`, so add/restore brings the
 * element back with its saved position, scale and alignment.
 */
internal object WidgetElements {
    /** Weather parts that stay hidden on a 1x1 tile until the user adds them explicitly. */
    val WEATHER_ONE_BY_ONE_HIDDEN: Set<String> = setOf("city", "status", "details", "forecast")

    fun partsOf(widget: String): List<String> = WidgetParts.parts[widget].orEmpty()

    fun defaultVisible(widget: String, part: String, oneByOne: Boolean = false): Boolean {
        if (widget == "calendar" && part == "weekday") return false
        if (widget == "weather" && oneByOne && part in WEATHER_ONE_BY_ONE_HIDDEN) return false
        return true
    }

    /** Explicit pref first, then the size-aware default. */
    fun isVisible(
        prefs: SharedPreferences?,
        widget: String,
        part: String,
        oneByOne: Boolean = false
    ): Boolean {
        if (prefs != null) {
            val key = WidgetParts.key(widget, part, WidgetParts.VISIBLE)
            if (prefs.contains(key)) return prefs.getBoolean(key, true)
        }
        return defaultVisible(widget, part, oneByOne)
    }

    fun visibleParts(
        prefs: SharedPreferences,
        widget: String,
        oneByOne: Boolean = false
    ): List<String> = partsOf(widget).filter { isVisible(prefs, widget, it, oneByOne) }

    /** Parts that are hidden and can therefore be restored from the Add element list. */
    fun hiddenParts(
        prefs: SharedPreferences,
        widget: String,
        oneByOne: Boolean = false
    ): List<String> = partsOf(widget).filter { !isVisible(prefs, widget, it, oneByOne) }

    /**
     * Shows or hides one part. Returns false when the request changes nothing or would hide the
     * last visible element (the canvas/tile can never be emptied by hiding).
     */
    fun setVisible(
        prefs: SharedPreferences,
        widget: String,
        part: String,
        visible: Boolean,
        oneByOne: Boolean = false
    ): Boolean {
        if (part !in partsOf(widget)) return false
        if (isVisible(prefs, widget, part, oneByOne) == visible) return false
        if (!visible) {
            if (visibleAfterHiding(prefs, widget, part, oneByOne) <= 0) return false
            // Weather resizes between 1x1 and wider spans. Never let a hide at a wider span
            // leave the 1x1 default set (icon + value) completely empty.
            if (widget == "weather" && !oneByOne &&
                visibleAfterHiding(prefs, widget, part, oneByOne = true) <= 0
            ) return false
        }
        prefs.edit().putBoolean(WidgetParts.key(widget, part, WidgetParts.VISIBLE), visible).apply()
        return true
    }

    /** Visible parts that would remain if [hidingPart] were hidden in this context. */
    private fun visibleAfterHiding(
        prefs: SharedPreferences,
        widget: String,
        hidingPart: String,
        oneByOne: Boolean
    ): Int = partsOf(widget).count { it != hidingPart && isVisible(prefs, widget, it, oneByOne) }

    /**
     * Removes the explicit visibility flags for [widget] so its default element set returns
     * (1x1 weather: icon + temperature; other sizes: all elements; calendar weekday hidden).
     * Positions, scales and alignments are kept. Returns true when anything was removed.
     */
    fun restoreDefaults(prefs: SharedPreferences, widget: String, oneByOne: Boolean = false): Boolean {
        val edit = prefs.edit()
        var changed = false
        for (part in partsOf(widget)) {
            val key = WidgetParts.key(widget, part, WidgetParts.VISIBLE)
            if (prefs.contains(key)) {
                edit.remove(key)
                changed = true
            }
        }
        if (changed) edit.apply()
        return changed
    }

    /**
     * True when the current weather tile spans exactly 1x1. Weather is the only widget whose
     * default element set depends on the tile span.
     */
    fun weatherOneByOne(prefs: SharedPreferences?): Boolean {
        if (prefs == null) return false
        val span = WidgetSizes.currentSpan(prefs, "weather")
        return span.first == 1 && span.second == 1
    }
}
