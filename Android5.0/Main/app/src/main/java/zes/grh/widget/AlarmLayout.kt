package zes.grh.widget.alarm

import android.content.SharedPreferences
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize

/**
 * Persisted alarm-tile arrangements, remembered per tile size.
 *
 * The legacy single `widgets.alarm.layout` key is still read as a fallback; the
 * next save writes all three per-size keys and drops the legacy key.
 */
internal object AlarmLayout {
    const val LEGACY = "widgets.alarm.layout"
    private const val PREFIX = "widgets.alarm.layout."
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
