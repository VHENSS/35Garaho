package zes.grh.ui.settings

import zes.grh.R
import zes.grh.ui.launcher.Home

/** Human name of a widget element, shared by the keypad sub-grid editor. */
internal fun widgetPartLabel(h: Home, widget: String, part: String): String {
    val res = when ("$widget.$part") {
        "calendar.title" -> R.string.widget_fonts_cal_title
        "calendar.weekday" -> R.string.widget_fonts_cal_weekday
        "calendar.day" -> R.string.widget_fonts_cal_day
        "calendar.agenda" -> R.string.widget_fonts_cal_agenda
        "weather.icon", "alarm.icon" -> R.string.widget_parts_icon
        "weather.value" -> R.string.widget_fonts_wx_value
        "weather.city" -> R.string.widget_fonts_wx_city
        "weather.status" -> R.string.widget_fonts_wx_status
        "weather.details" -> R.string.widget_fonts_wx_details
        "weather.forecast" -> R.string.widget_parts_forecast
        "alarm.time" -> R.string.widget_fonts_alarm_time
        "alarm.weekday" -> R.string.widget_fonts_alarm_weekday
        "alarm.countdown" -> R.string.widget_fonts_alarm_countdown
        "music.cover" -> R.string.widget_parts_cover
        "music.caption" -> R.string.widget_fonts_music_caption
        "music.prev" -> R.string.widget_parts_prev
        "music.play" -> R.string.widget_parts_play
        "music.next" -> R.string.widget_parts_next
        "controls.bright_down" -> R.string.widget_parts_bright_down
        "controls.bright_up" -> R.string.widget_parts_bright_up
        "controls.vol_down" -> R.string.widget_parts_vol_down
        "controls.vol_up" -> R.string.widget_parts_vol_up
        "controls.mute" -> R.string.widget_parts_mute
        else -> R.string.widget_parts_title
    }
    return h.getString(res)
}
