package zes.grh.ui.launcher

import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.graphics.RectF
import zes.grh.R

/**
 * Tap destinations for the six built-in components.
 *
 * Each component stores one preference: `widget.open.<id>`. An empty string asks for the
 * automatic recommendation, `@none` explicitly disables tap-to-open, and any other value is
 * a flattened ComponentName chosen from the installed-app list.
 */
object WidgetTargets {
    val WIDGETS = listOf("clock", "weather", "calendar", "alarm", "music", "controls")
    const val NONE = "@none"

    fun key(id: String) = "widget.open.$id"
    fun stored(prefs: SharedPreferences, id: String): String =
        prefs.getString(key(id), "").orEmpty()

    fun set(prefs: SharedPreferences, id: String, value: String) {
        prefs.edit().putString(key(id), value).apply()
    }

    private data class Resolved(val app: App? = null, val intent: Intent? = null, val label: String)

    private val CLOCK_WORDS = arrayOf("clock", "deskclock", "時計", "时钟", "시계")
    private val ALARM_WORDS = arrayOf("alarm", "clock", "deskclock", "目覚まし", "時計", "时钟", "시계")
    private val CALENDAR_WORDS = arrayOf("calendar", "schedule", "agenda", "カレンダー", "日历", "캘린더")
    private val WEATHER_WORDS = arrayOf("weather", "forecast", "meteo", "天気", "天气", "날씨")
    private val MUSIC_WORDS = arrayOf("music", "player", "spotify", "melon", "genie",
        "音楽", "音乐", "음악")
    private val SETTINGS_WORDS = arrayOf("settings", "setting", "設定", "设置", "설정")

    /** A one-line label for the automatic choice, e.g. `Automatic · Clock`. */
    fun autoSummary(home: Home, id: String): String {
        val label = auto(home, id)?.label
            ?: return home.getString(R.string.widget_studio_open_auto_none)
        return home.getString(R.string.widget_studio_open_auto, label)
    }

    /** A one-line description of the effective tap target (used in menu rows). */
    fun describe(home: Home, id: String): String {
        val raw = stored(home.p, id)
        return when {
            raw == NONE -> home.getString(R.string.widget_studio_open_none)
            raw.isEmpty() -> autoSummary(home, id)
            else -> labelFor(home, raw) ?: raw.substringAfterLast('/').ifEmpty { raw }
        }
    }

    /** Launch the chosen target, with the same tile animation as an installed-app launch. */
    fun launch(home: Home, id: String, rect: RectF?): Boolean {
        val raw = stored(home.p, id)
        if (raw == NONE) return true
        if (raw.isEmpty()) {
            val target = auto(home, id)
            if (target == null) {
                home.toast(if (id == "weather") R.string.wx_no_app else R.string.z_unavailable)
                return false
            }
            target.app?.let { home.launch(it, rect, tileId = id); return true }
            target.intent?.let { home.launchIntentAnimated(it, rect, id); return true }
            return false
        }
        val component = ComponentName.unflattenFromString(raw)
        if (component == null) {
            home.toast(R.string.z_unavailable)
            return false
        }
        val installed = home.model.installed.values.firstOrNull { it.component == component }
        val app = installed ?: App(component, labelFor(home, raw) ?: component.packageName)
        home.launch(app, rect, tileId = id)
        return true
    }

    private fun labelFor(home: Home, raw: String): String? {
        home.model.installed.values.firstOrNull { it.id == raw }?.let { return it.name }
        val component = ComponentName.unflattenFromString(raw) ?: return null
        val label = runCatching {
            home.packageManager.getActivityInfo(component, 0).loadLabel(home.packageManager).toString()
        }.getOrNull()
        return label?.takeIf { it.isNotBlank() } ?: component.packageName.takeIf { it.isNotBlank() }
    }

    private fun auto(home: Home, id: String): Resolved? {
        val apps = home.model.installed.values
        fun byWords(vararg words: String): App? = pick(apps, *words)
        fun appTarget(app: App) = Resolved(app = app, label = app.name)
        fun intentTarget(intent: Intent, fallback: Int) =
            Resolved(intent = intent, label = resolveLabel(home, intent) ?: home.getString(fallback))
        return when (id) {
            "clock" -> byWords(*CLOCK_WORDS)?.let(::appTarget)
                ?: intentTarget(Intent(AlarmClock.ACTION_SHOW_ALARMS), R.string.widget_studio_system_alarm)
            "alarm" -> byWords(*ALARM_WORDS)?.let(::appTarget)
                ?: intentTarget(Intent(AlarmClock.ACTION_SHOW_ALARMS), R.string.widget_studio_system_alarm)
            "calendar" -> byWords(*CALENDAR_WORDS)?.let(::appTarget)
                ?: intentTarget(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                    R.string.widget_studio_system_calendar)
            "weather" -> byWords(*WEATHER_WORDS)?.let(::appTarget)
            "music" -> byWords(*MUSIC_WORDS)?.let(::appTarget) ?: run {
                val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
                val label = resolveLabel(home, intent)
                if (label == null) null
                else Resolved(intent = intent, label = label)
            }
            "controls" -> byWords(*SETTINGS_WORDS)?.let(::appTarget)
                ?: intentTarget(Intent(Settings.ACTION_SETTINGS), R.string.widget_studio_system_settings)
            else -> null
        }
    }

    /** Prefer a label match, then a package match; exact matches get a small bonus. */
    private fun pick(apps: Collection<App>, vararg words: String): App? {
        var best: App? = null
        var bestScore = 0
        for (app in apps) {
            val name = app.name.lowercase()
            val pkg = app.component.packageName.lowercase()
            var score = 0
            for (raw in words) {
                val word = raw.lowercase()
                if (name.contains(word)) score += if (name == word) 40 else 20 + word.length.coerceAtMost(12)
                if (pkg.contains(word)) score += 12 + word.length.coerceAtMost(12)
            }
            if (score > bestScore) {
                bestScore = score
                best = app
            }
        }
        return best
    }

    private fun resolveLabel(home: Home, intent: Intent): String? {
        val pm = home.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return info?.activityInfo?.loadLabel(pm)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }
}
