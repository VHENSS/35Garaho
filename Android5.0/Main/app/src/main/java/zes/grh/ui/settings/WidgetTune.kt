package zes.grh.ui.settings

import android.content.SharedPreferences

/** Per-component drawing transform: scale % and offset in dp around the tile centre. */
internal object WidgetTune {
    const val SCALE_DEFAULT = 100
    const val OFFSET_DEFAULT = 0
    const val SCALE_MIN = 50
    const val SCALE_MAX = 150
    const val OFFSET_MIN = -80
    const val OFFSET_MAX = 80

    fun scaleKey(id: String) = "widgets.tune.$id.scale"
    fun dxKey(id: String) = "widgets.tune.$id.dx"
    fun dyKey(id: String) = "widgets.tune.$id.dy"
    fun scale(prefs: SharedPreferences, id: String): Int =
        prefs.getInt(scaleKey(id), SCALE_DEFAULT).coerceIn(SCALE_MIN, SCALE_MAX)
    fun dx(prefs: SharedPreferences, id: String): Int =
        prefs.getInt(dxKey(id), OFFSET_DEFAULT).coerceIn(OFFSET_MIN, OFFSET_MAX)
    fun dy(prefs: SharedPreferences, id: String): Int =
        prefs.getInt(dyKey(id), OFFSET_DEFAULT).coerceIn(OFFSET_MIN, OFFSET_MAX)
}
