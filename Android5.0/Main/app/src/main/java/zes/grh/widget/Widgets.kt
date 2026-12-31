package zes.grh.widget

import android.app.Activity
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.os.ConfigurationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import zes.grh.core.systembars.ProtectedSystemBroadcastReceiver
import zes.grh.widget.alarm.AlarmTile
import zes.grh.widget.calendar.CalendarTile
import zes.grh.widget.clock.Clock
import zes.grh.widget.clock.ClockEditor
import java.util.Locale

class Widgets(val activity: Activity, val prefs: SharedPreferences, val invalidate: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val locale = ConfigurationCompat.getLocales(activity.resources.configuration)[0] ?: Locale.getDefault()
    private val handler = Handler(Looper.getMainLooper())
    private val clocks = arrayOf(Clock(2, 2, locale, activity), Clock(4, 2, locale, activity), Clock(4, 4, locale, activity))
    private val alarm = AlarmTile(activity, prefs, scope, locale, invalidate)
    private val calendar = CalendarTile(activity, prefs, scope, locale, invalidate)
    private val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var editor: ClockEditor? = null
    private var started = false
    private var awake = false
    private var interval = 60000L
    private var calendarCols = 4
    private var calendarRows = 4

    private val tick = object : Runnable {
        override fun run() {
            if (!started || !awake) return
            val now = System.currentTimeMillis()
            clocks.forEach { it.tick(now, false) }
            alarm.tick(now)
            calendar.tick(now)
            invalidate()
            handler.postDelayed(this, interval - now % interval)
        }
    }

    private fun refreshClocks() {
        handler.removeCallbacks(tick)
        clocks.forEach { it.load(prefs) }
        interval = if (clocks.any { clock -> clock.blocks.any { it.seconds || it.metric > 0 } }) 1000L else 60000L
        tick.run()
    }

    private fun wake() {
        if (!started) return
        awake = true
        alarm.refresh()
        calendar.start()
        refreshClocks()
        editor?.resume()
    }

    private fun pause() {
        awake = false
        handler.removeCallbacks(tick)
        editor?.pause()
        calendar.stop()
        alarm.stop()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> pause()
                Intent.ACTION_SCREEN_ON -> wake()
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> if (awake) alarm.refresh()
                else -> if (awake) wake()
            }
        }
    }

    private val settingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (started && awake) {
            when {
                key == null -> wake()
                key.startsWith("widgets.clock.") -> refreshClocks()
                key.startsWith("widgets.alarm.") -> invalidate()
                key.startsWith("widgets.") -> calendar.start()
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        // All six actions are protected system broadcasts: API < 33 must use EXPORTED (the
        // AndroidX NOT_EXPORTED permission is held by neither system_server nor SystemUI).
        ProtectedSystemBroadcastReceiver.register(activity, receiver, filter)
        prefs.registerOnSharedPreferenceChangeListener(settingsChanged)
        if (power.isInteractive) wake()
    }

    fun stop() {
        if (!started) return
        started = false
        pause()
        prefs.unregisterOnSharedPreferenceChangeListener(settingsChanged)
        runCatching { activity.unregisterReceiver(receiver) }
    }

    fun destroy() {
        stop()
        editor?.dismiss()
        scope.cancel()
    }

    fun draw(type: String, c: Canvas, w: Float, h: Float, cols: Int, rows: Int, ink: Int, accent: Int, font: Typeface) {
        if (w <= 0f || h <= 0f) return
        when (type) {
            "clock" -> clocks[if (cols <= 2) 0 else if (rows == 2) 1 else 2].draw(c, w, h, ink, accent, font)
            "calendar" -> {
                calendarCols = cols
                calendarRows = rows
                calendar.draw(c, w, h, cols, rows, ink, accent, font)
            }
            "alarm" -> alarm.draw(c, w, h, cols, rows, ink, accent, font)
        }
    }

    fun click(type: String, x: Float, y: Float) = click(type, x, y, calendarCols, calendarRows)

    fun click(type: String, x: Float, y: Float, cols: Int, rows: Int) {
        when (type) {
            "alarm" -> alarm.click()
            "clock" -> editClock(cols, rows)
            "calendar" -> calendar.click(x, y, cols, rows)
        }
    }

    fun editClock(cols: Int, rows: Int) {
        editor?.dismiss()
        val clock = Clock(if (cols <= 2) 2 else 4, if (cols <= 2 || rows <= 2) 2 else 4, locale, activity)
        editor = ClockEditor(activity, prefs, clock, locale) { editor = null }.also { it.show() }
    }

    fun calendarSettings() = calendar.settings()

    fun alarmSettings() = alarm.settings()

    fun onPermissionResult() = calendar.permissionResult()
}
