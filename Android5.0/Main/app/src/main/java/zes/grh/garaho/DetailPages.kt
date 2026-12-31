package zes.grh.garaho

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.CancellationSignal
import android.provider.CalendarContract
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import zes.grh.R
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.ui.settings.DialogCorners
import zes.grh.widget.weather.JmaBulletinText
import zes.grh.widget.weather.Sky
import zes.grh.widget.weather.Source
import zes.grh.widget.weather.Weather
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import kotlin.math.roundToInt


/** Pure calendar date arithmetic shared by the keypad calendar and its JVM boundary tests. */
internal object CalendarDateMath {
    fun shiftDays(y: Int, m: Int, d: Int, delta: Int): IntArray {
        val c = Calendar.getInstance().apply { set(y, m, d); add(Calendar.DAY_OF_MONTH, delta) }
        return intArrayOf(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
    }
    fun shiftMonth(y: Int, m: Int, d: Int, delta: Int): IntArray {
        val c = Calendar.getInstance().apply { set(y, m, 1); add(Calendar.MONTH, delta) }
        val max = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        return intArrayOf(c.get(Calendar.YEAR), c.get(Calendar.MONTH), d.coerceIn(1, max))
    }
}

/** Agenda queries are strictly permission-gated and exception-safe; never forces a popup. */
internal object CalendarAgendaPolicy {
    fun canQuery(permissionGranted: Boolean): Boolean = permissionGranted
    fun <T> query(permissionGranted: Boolean, block: () -> T, empty: T): T =
        if (!permissionGranted) empty else runCatching(block).getOrDefault(empty)
    fun hasEvents(events: List<*>): Boolean = events.isNotEmpty()

    // Android stores all-day events at UTC midnight, even west of Greenwich.
    fun dayOfMonth(millis: Long, year: Int, month: Int, clock: Calendar): Int? {
        clock.timeInMillis = millis
        return if (clock.get(Calendar.YEAR) == year && clock.get(Calendar.MONTH) == month)
            clock.get(Calendar.DAY_OF_MONTH) else null
    }
}

/**
 * Keypad-operated Calendar Detail Page & Weather Detail Page.
 * - Calendar Detail: D-pad date stepping (L/R +/-1 day, U/D +/-7 days), softkey prev/next month, OK today.
 * - Weather Detail: current conditions + D-pad scrollable multi-day forecast + JMA attribution when JMA active.
 */
object DetailPages {

    /** Drawable table in Sky enum ordinal order (same assets as the weather tile renderer). */
    private val WEATHER_ICON_RES = intArrayOf(
        R.drawable.weather_sun, R.drawable.weather_moon, R.drawable.weather_partly,
        R.drawable.weather_partly_night, R.drawable.weather_cloud, R.drawable.weather_drizzle,
        R.drawable.weather_rain, R.drawable.weather_storm, R.drawable.weather_snow_light,
        R.drawable.weather_snow, R.drawable.weather_sleet, R.drawable.weather_mist,
        R.drawable.weather_wind, R.drawable.weather_unknown
    )

    private fun weatherIcon(sky: Sky): Int =
        WEATHER_ICON_RES.getOrElse(sky.ordinal) { R.drawable.weather_unknown }

    fun showCalendarDetail(
        activity: Activity,
        keyConfig: KeyConfig,
        surfaceColor: Int,
        inkColor: Int,
        accentColor: Int,
        onOpenSystemCalendar: () -> Unit,
        originRect: RectF? = null
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n * d).roundToInt()
        val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
        val followBackdrop = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
        val pageBackground = if (followBackdrop) android.graphics.Color.TRANSPARENT else surfaceColor
        val focusPalette = DialogFocus.palette(surfaceColor, accentColor, inkColor)
        val focusCorner = minOf(DialogCorners.radiusPx(prefs, d), dp(11).toFloat())

        val cal = Calendar.getInstance()
        val todayY = cal.get(Calendar.YEAR)
        val todayM = cal.get(Calendar.MONTH)
        val todayD = cal.get(Calendar.DAY_OF_MONTH)
        var selY = todayY; var selM = todayM; var selD = todayD
        var closing = false

        val dlg = KeypadDialog(activity, keyConfig)
        val transitions = DetailTransitions(activity, dlg, prefs, "calendar", originRect)
        val agendaScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var queryJob: Job? = null
        var signal: CancellationSignal? = null
        val appContext = activity.applicationContext
        val noTitle = activity.getString(R.string.gui_s_062)
        data class CalEvent(val title: String, val start: Long, val allDay: Boolean)

        fun hasCalendarPermission(): Boolean =
            ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED

        fun queryMonthEvents(y: Int, m: Int, cancel: CancellationSignal): Map<Int, List<CalEvent>> {
            val permission = ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED
            return CalendarAgendaPolicy.query(permission, {
                val local = Calendar.getInstance()
                val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                fun monthStart(clock: Calendar): Long {
                    clock.clear()
                    clock.set(y, m, 1)
                    return clock.timeInMillis
                }
                val start = minOf(monthStart(local), monthStart(utc))
                local.add(Calendar.MONTH, 1)
                utc.add(Calendar.MONTH, 1)
                val end = maxOf(local.timeInMillis, utc.timeInMillis)
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                    .appendPath(start.toString()).appendPath(end.toString()).build()
                val projection = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.ALL_DAY)
                val out = HashMap<Int, MutableList<CalEvent>>()
                appContext.contentResolver.query(uri, projection, null, null,
                    CalendarContract.Instances.BEGIN + " ASC", cancel)?.use { c ->
                    while (!cancel.isCanceled && c.moveToNext()) {
                        val begin = c.getLong(1)
                        val allDay = c.getInt(2) == 1
                        val day = CalendarAgendaPolicy.dayOfMonth(begin, y, m, if (allDay) utc else local) ?: continue
                        val events = out.getOrPut(day) { mutableListOf() }
                        // The UI shows the first ten rows per day. A busy month must not hide every day.
                        if (events.size < 10) {
                            events.add(CalEvent(c.getString(0)?.trim().orEmpty().ifEmpty { noTitle }, begin, allDay))
                        }
                    }
                }
                out
            }, emptyMap())
        }

        var eventsByDay: Map<Int, List<CalEvent>> = emptyMap()
        var eventMonthKey = ""
        lateinit var monthTv: TextView
        lateinit var infoTv: TextView
        lateinit var gridBox: LinearLayout
        lateinit var agendaBox: LinearLayout
        lateinit var rootView: LinearLayout

        fun relativeLabel(): String {
            val a = Calendar.getInstance().apply { set(todayY, todayM, todayD, 0, 0, 0); set(Calendar.MILLISECOND, 0) }
            val b = Calendar.getInstance().apply { set(selY, selM, selD, 0, 0, 0); set(Calendar.MILLISECOND, 0) }
            val diff = ((b.timeInMillis - a.timeInMillis) / 86400000L).toInt()
            return when {
                diff == 0 -> activity.getString(R.string.detail_today)
                diff == 1 -> activity.getString(R.string.detail_tomorrow)
                diff == -1 -> activity.getString(R.string.detail_yesterday)
                diff in 2..60 -> activity.getString(R.string.detail_in_days, diff)
                diff in -60..-2 -> activity.getString(R.string.detail_days_ago, -diff)
                else -> ""
            }
        }

        fun cancelQuery() {
            queryJob?.cancel()
            queryJob = null
            signal?.cancel()
            signal = null
        }

        dlg.setOnDismissListener {
            cancelQuery()
            agendaScope.cancel()
        }

        fun rebuildAgenda() {
            agendaBox.removeAllViews()
            val events = eventsByDay[selD].orEmpty()
            val rel = relativeLabel()
            agendaBox.addView(TextView(activity).apply {
                text = "${activity.getString(R.string.detail_agenda)}  ·  $selY-${selM + 1}-$selD" + if (rel.isNotEmpty()) "  ·  $rel" else ""
                textSize = 12f; typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(DialogFocus.ensureContrast(accentColor, surfaceColor, 4.5))
            })
            if (signal != null) return
            if (events.isEmpty()) {
                agendaBox.addView(TextView(activity).apply {
                    text = activity.getString(R.string.detail_no_events)
                    textSize = 14f; typeface = FontManager.current; setTextColor(inkColor)
                    setPadding(0, dp(8), 0, dp(2))
                })
                agendaBox.addView(TextView(activity).apply {
                    text = activity.getString(R.string.detail_empty_hint)
                    textSize = 11.5f; typeface = FontManager.current
                    setTextColor(DialogFocus.ensureContrast(DialogFocus.blend(surfaceColor, inkColor, .68f), surfaceColor, 4.5))
                    setPadding(0, 0, 0, dp(6))
                })
            } else {
                val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                for (e in events) {
                    val time = if (e.allDay) activity.getString(R.string.detail_all_day) else timeFmt.format(java.util.Date(e.start))
                    agendaBox.addView(TextView(activity).apply {
                        text = "$time   ${e.title}"
                        textSize = 13f; typeface = FontManager.current; setTextColor(inkColor)
                        setPadding(dp(8), dp(6), dp(8), dp(6))
                    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
                }
            }
        }

        fun rebuildGrid() {
            val key = "$selY-$selM"
            if (eventMonthKey != key) {
                cancelQuery()
                eventMonthKey = key
                eventsByDay = emptyMap()
                if (hasCalendarPermission()) {
                    val year = selY
                    val month = selM
                    val request = CancellationSignal()
                    signal = request
                    queryJob = agendaScope.launch {
                        val result = withContext(Dispatchers.IO) { queryMonthEvents(year, month, request) }
                        if (request !== signal || closing || !dlg.isShowing ||
                            activity.isFinishing || activity.isDestroyed) return@launch
                        signal = null
                        eventsByDay = if (hasCalendarPermission()) result else emptyMap()
                        rebuildGrid()
                    }
                }
            }
            val ym = String.format(Locale.US, "%04d-%02d", selY, selM + 1)
            monthTv.text = activity.getString(R.string.detail_month_fmt, ym)
            val locale = activity.resources.configuration.locale
            val weekday = Calendar.getInstance().apply { set(selY, selM, selD) }
                .getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, locale).orEmpty()
            val rel = relativeLabel()
            infoTv.text = "$selY-${selM + 1}-$selD  $weekday" + if (rel.isNotEmpty()) "  ·  $rel" else ""

            gridBox.removeAllViews()
            val viewCal = Calendar.getInstance().apply { set(selY, selM, 1) }
            val maxDay = viewCal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val firstDow = viewCal.get(Calendar.DAY_OF_WEEK) - 1
            val headerRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 7) {
                val c = Calendar.getInstance().apply { set(2024, 0, 7) ; add(Calendar.DAY_OF_WEEK, i) }
                val name = c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, locale).orEmpty().take(2)
                headerRow.addView(TextView(activity).apply {
                    text = name; textSize = 11f; gravity = Gravity.CENTER; typeface = FontManager.current
                    setTextColor(DialogFocus.ensureContrast(DialogFocus.blend(surfaceColor, inkColor, .70f), surfaceColor, 4.5))
                }, LinearLayout.LayoutParams(0, dp(24), 1f))
            }
            gridBox.addView(headerRow)
            var dayNum = 1
            for (row in 0 until 6) {
                if (dayNum > maxDay) break
                val r = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until 7) {
                    val cellIdx = row * 7 + c
                    val tv = TextView(activity).apply {
                        textSize = 13f; gravity = Gravity.CENTER; typeface = FontManager.current
                        setPadding(0, 0, 0, 0)
                    }
                    if (cellIdx >= firstDow && dayNum <= maxDay) {
                        val cur = dayNum++
                        val selected = cur == selD
                        val today = (selY == todayY && selM == todayM && cur == todayD)
                        val hasEvents = eventsByDay[cur].orEmpty().isNotEmpty()
                        val label = if (hasEvents) "$cur •" else "$cur"
                        val sp = SpannableString(label)
                        if (hasEvents && !selected) {
                            sp.setSpan(ForegroundColorSpan(accentColor), label.length - 1, label.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        tv.text = sp
                        when {
                            selected -> {
                                val selectedFill = ColorUtils.setAlphaComponent(
                                    accentColor, if (focusPalette.dark) 40 else 28
                                )
                                tv.background = GradientDrawable().apply {
                                    cornerRadius = focusCorner
                                    setColor(selectedFill)
                                }
                                tv.setTextColor(DialogFocus.contentOn(selectedFill, inkColor))
                            }
                            today -> {
                                tv.setTextColor(DialogFocus.ensureContrast(accentColor, surfaceColor, 4.5))
                                tv.setTypeface(FontManager.current, Typeface.BOLD)
                            }
                            else -> tv.setTextColor(inkColor)
                        }
                    }
                    r.addView(tv, LinearLayout.LayoutParams(0, dp(34), 1f))
                }
                gridBox.addView(r, LinearLayout.LayoutParams(-1, -2))
            }
            rebuildAgenda()
        }

        fun shiftDays(delta: Int) {
            val r = CalendarDateMath.shiftDays(selY, selM, selD, delta)
            selY = r[0]; selM = r[1]; selD = r[2]
            rebuildGrid()
        }

        fun shiftMonth(delta: Int) {
            val r = CalendarDateMath.shiftMonth(selY, selM, selD, delta)
            selY = r[0]; selM = r[1]; selD = r[2]
            eventMonthKey = ""
            rebuildGrid()
        }

        fun openDayMenu() {
            val menu = ContextMenuDialog(
                activity, keyConfig,
                "${activity.getString(R.string.detail_agenda)}  $selY-${selM + 1}-$selD",
                null, surfaceColor, inkColor, accentColor
            )
            menu.add(activity.getString(R.string.detail_view_agenda)) {
                android.widget.Toast.makeText(activity, activity.getString(R.string.detail_agenda), android.widget.Toast.LENGTH_SHORT).show()
            }
            menu.add(activity.getString(R.string.detail_today)) {
                val c = Calendar.getInstance(); selY = c.get(Calendar.YEAR); selM = c.get(Calendar.MONTH); selD = c.get(Calendar.DAY_OF_MONTH)
                eventMonthKey = ""; rebuildGrid()
            }
            menu.add(activity.getString(R.string.detail_refresh)) {
                eventMonthKey = ""; rebuildGrid()
            }
            menu.add(activity.getString(R.string.detail_system_calendar)) {
                runCatching { onOpenSystemCalendar() }
            }
            menu.show()
        }

        fun requestClose() {
            if (closing) return
            closing = true
            cancelQuery()
            transitions.close()
        }

        dlg.keyController.repeatableKeys = setOf(
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
            GarahoKey.STAR, GarahoKey.POUND
        )
        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (closing) return true
                when (key) {
                    GarahoKey.DPAD_LEFT -> { shiftDays(-1); return true }
                    GarahoKey.DPAD_RIGHT -> { shiftDays(1); return true }
                    GarahoKey.DPAD_UP -> { shiftDays(-7); return true }
                    GarahoKey.DPAD_DOWN -> { shiftDays(7); return true }
                    GarahoKey.STAR -> { shiftMonth(-1); return true }
                    GarahoKey.POUND -> { shiftMonth(1); return true }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                if (closing) return true
                when (key) {
                    GarahoKey.OK -> { openDayMenu(); return true }
                    GarahoKey.DIGIT_0 -> {
                        val c = Calendar.getInstance(); selY = c.get(Calendar.YEAR); selM = c.get(Calendar.MONTH); selD = c.get(Calendar.DAY_OF_MONTH)
                        eventMonthKey = ""; rebuildGrid(); return true
                    }
                    GarahoKey.SOFT_LEFT_TOP, GarahoKey.STAR -> { shiftMonth(-1); return true }
                    GarahoKey.SOFT_RIGHT_TOP, GarahoKey.POUND -> { shiftMonth(1); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM -> {
                        requestClose()
                        runCatching { onOpenSystemCalendar() }
                        return true
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { requestClose(); return true }
                    else -> return false
                }
            }
        }
        dlg.returnHomeAction = { requestClose() }
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        rootView = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(pageBackground) }
        monthTv = TextView(activity).apply {
            textSize = 15f; gravity = Gravity.CENTER; setTextColor(inkColor)
            typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(8), dp(12), dp(2))
        }
        infoTv = TextView(activity).apply {
            textSize = 12f; gravity = Gravity.CENTER; setTextColor(inkColor); typeface = FontManager.current
            setPadding(dp(12), 0, dp(12), dp(4))
        }
        gridBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), dp(2)) }
        agendaBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        rootView.addView(monthTv)
        rootView.addView(infoTv)
        rootView.addView(gridBox, LinearLayout.LayoutParams(-1, -2))
        val agendaScroll = ScrollView(activity).apply { addView(agendaBox) }
        val cardWrap = FrameLayout(activity).apply {
            setPadding(dp(8), dp(2), dp(8), dp(8))
            addView(agendaScroll, FrameLayout.LayoutParams(-1, -1))
        }
        rootView.addView(cardWrap, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followBackdrop
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        rootView.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dlg.setContentView(rootView)
        dlg.configureFullscreenWindow(surfaceColor)
        dlg.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        dlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyLabels(
            leftTop = activity.getString(R.string.detail_prev_month),
            leftBottom = activity.getString(R.string.detail_system_calendar),
            center = activity.getString(R.string.detail_agenda),
            rightTop = activity.getString(R.string.detail_next_month),
            rightBottom = activity.getString(R.string.detail_back)
        ))
        rebuildGrid()
        transitions.show(rootView)
    }

    fun showWeatherDetail(
        activity: Activity,
        keyConfig: KeyConfig,
        weather: Weather,
        surfaceColor: Int,
        inkColor: Int,
        accentColor: Int,
        onConfigure: () -> Unit,
        originRect: RectF? = null
    ) {
        val d = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n * d).roundToInt()

        val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
        var closing = false
        lateinit var scroll: ScrollView
        val dlg = KeypadDialog(activity, keyConfig)
        // Weather Detail is a main panel: default route follows the shared panel open/close pair.
        val transitions = DetailTransitions(activity, dlg, prefs, "weather", originRect, mainPanel = true)
        fun requestClose() {
            if (closing) return
            closing = true
            transitions.close()
        }
        dlg.returnHomeAction = { requestClose() }
        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (closing) return true
                when (key) {
                    GarahoKey.DPAD_UP -> { scroll.smoothScrollBy(0, -dp(44)); return true }
                    GarahoKey.DPAD_DOWN -> { scroll.smoothScrollBy(0, dp(44)); return true }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                if (closing) return true
                when (key) {
                    GarahoKey.OK, GarahoKey.SOFT_RIGHT_TOP -> { weather.refreshNow(); requestClose(); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_LEFT_TOP -> { dlg.dismiss(); onConfigure(); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { requestClose(); return true }
                    else -> return false
                }
            }
        }
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val followBackdrop = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
        val innerBg = if (followBackdrop) android.graphics.Color.TRANSPARENT else surfaceColor
        val secondary = if (followBackdrop) ColorUtils.setAlphaComponent(inkColor, 214)
        else Md2PanelStyle.mutedInk(surfaceColor, inkColor, 0.62f)
        val tileCorner = dp(Md2PanelStyle.TILE_CORNER_DP.toInt()).toFloat()
        val report = weather.currentReport()
        val complianceNotice = weather.complianceNotice()
        val skies = runCatching { activity.resources.getStringArray(R.array.wx_skies) }.getOrDefault(emptyArray())
        val unavailable = activity.getString(R.string.wx_unavailable)
        val precipLabel = activity.getString(R.string.wx_precip)
        val windLabel = activity.getString(R.string.wx_wind)
        val windUnit = activity.getString(R.string.wx_wind_unit)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(innerBg)
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            setBackgroundColor(innerBg)
        }

        if (report != null) {
            val jma = report.jma
            /**
             * Flat JMA typography only (no cards, badges or new chrome). Sizes come from the
             * shared MD2 tokens; official metadata/bulletin strings are never rewritten.
             */
            fun addJmaText(
                text: String,
                sizeSp: Float,
                color: Int,
                top: Int,
                heading: Boolean = false,
                tabular: Boolean = false,
                spacing: Float = 1.12f
            ) {
                if (text.isBlank()) return
                body.addView(TextView(activity).apply {
                    this.text = text
                    textSize = sizeSp
                    typeface = if (heading) UiTypography.headingFace() else FontManager.current
                    if (heading) letterSpacing = UiTypography.SECTION_TRACKING
                    setTextColor(color)
                    setLineSpacing(0f, spacing)
                    if (tabular) fontFeatureSettings = UiTypography.TABULAR_FEATURES
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
            }

            // Compact editorial hero: location + 46sp tabular temperature + icon + condition/H·L.
            val hero = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
            val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            left.addView(TextView(activity).apply {
                text = report.city.ifBlank { activity.getString(R.string.wx_title) }
                textSize = UiTypography.PAGE_TITLE_SP
                typeface = UiTypography.headingFace()
                setTextColor(inkColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2))
            left.addView(TextView(activity).apply {
                text = report.temp?.let { "$it°C" } ?: "—°C"
                textSize = WeatherDetailPolicy.HERO_TEMP_SP
                typeface = UiTypography.headingFace()
                fontFeatureSettings = UiTypography.TABULAR_FEATURES
                setTextColor(inkColor)
                includeFontPadding = false
                maxLines = 1
                setPadding(0, dp(4), 0, dp(4))
            }, LinearLayout.LayoutParams(-1, -2))
            val condition = WeatherDetailPolicy.conditionText(report, skies, unavailable)
            val range = WeatherDetailPolicy.heroRange(report)
            left.addView(TextView(activity).apply {
                text = if (range.isEmpty()) condition else "$condition  ·  $range"
                textSize = UiTypography.VALUE_SP
                typeface = FontManager.current
                setTextColor(secondary)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2))
            hero.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            hero.addView(ImageView(activity).apply {
                setImageResource(weatherIcon(report.sky))
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                marginStart = dp(8)
                topMargin = dp(6)
            })
            body.addView(hero, LinearLayout.LayoutParams(-1, -2))

            // Two-column read-only metric grid: Feels like | Humidity, then Precipitation | Wind
            // only when the provider actually supplied those enhanced values.
            val metrics = WeatherDetailPolicy.metrics(
                report,
                activity.getString(R.string.wx_feels),
                activity.getString(R.string.wx_humid),
                precipLabel,
                windLabel,
                windUnit
            )
            for ((rowIndex, metricCells) in WeatherDetailPolicy.metricRows(metrics).withIndex()) {
                val metricRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                for ((column, metric) in metricCells.withIndex()) {
                    val cell = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        background = Md2PanelStyle.fill(Md2PanelStyle.neutralTone(surfaceColor), tileCorner)
                    }
                    cell.addView(TextView(activity).apply {
                        text = metric.label
                        textSize = UiTypography.SECTION_SP
                        typeface = UiTypography.headingFace()
                        letterSpacing = UiTypography.SECTION_TRACKING
                        setTextColor(secondary)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    cell.addView(TextView(activity).apply {
                        text = metric.value
                        textSize = UiTypography.PAGE_TITLE_SP
                        typeface = UiTypography.headingFace()
                        fontFeatureSettings = UiTypography.TABULAR_FEATURES
                        setTextColor(inkColor)
                        maxLines = 1
                        setPadding(0, dp(2), 0, 0)
                    })
                    metricRow.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply {
                        if (column == 0) marginEnd = dp(4) else marginStart = dp(4)
                    })
                }
                body.addView(metricRow, LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = if (rowIndex == 0) dp(12) else dp(8)
                })
            }

            // Vertical forecast rows: Day → icon → condition → Low / High (tabular, no h-scroll).
            if (report.days.isNotEmpty()) {
                body.addView(TextView(activity).apply {
                    text = activity.getString(R.string.wx_detail)
                    textSize = UiTypography.SECTION_SP
                    typeface = UiTypography.headingFace()
                    letterSpacing = UiTypography.SECTION_TRACKING
                    setTextColor(accentColor)
                }, LinearLayout.LayoutParams(-1, -2).apply {
                    topMargin = dp(20)
                    bottomMargin = dp(2)
                })
                val iso = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US)
                val todayIso = iso.format(java.util.Date())
                val weekdayFmt = java.text.SimpleDateFormat("EEE", activity.resources.configuration.locale)
                val todayLabel = activity.getString(R.string.detail_today)
                for (day in report.days) {
                    val weekday = runCatching {
                        weekdayFmt.format(requireNotNull(iso.parse(day.date)))
                    }.getOrNull().orEmpty()
                    val dayLabel = WeatherDetailPolicy.dayLabel(day.date, todayIso, todayLabel, weekday)
                    // JMA's official `weathers` wording is Japanese-only; show a localized sky
                    // label in the compact forecast and keep the verbatim official bulletin in
                    // the explicitly labelled "original (Japanese)" block below. Other
                    // providers keep their own already-localized description.
                    val dayCondition = WeatherDetailPolicy.dailyCondition(report, day, skies, unavailable)
                    val dayExtras = listOfNotNull(
                        WeatherDetailPolicy.dayMetricsText(day, windUnit).takeIf { it.isNotBlank() }
                    ).joinToString("  ·  ")
                    val dayDescription = WeatherDetailPolicy.dayMetricsDescription(
                        day, precipLabel, windLabel, windUnit
                    )
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(40)
                        setPadding(0, dp(6), 0, dp(6))
                    }
                    row.contentDescription = "$dayLabel · $dayCondition · ${WeatherDetailPolicy.lowHigh(day)}" +
                        if (dayDescription.isBlank()) "" else " · $dayDescription"
                    row.addView(TextView(activity).apply {
                        text = dayLabel
                        textSize = UiTypography.VALUE_SP
                        typeface = UiTypography.headingFace()
                        setTextColor(inkColor)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(dp(68), -2))
                    row.addView(ImageView(activity).apply {
                        setImageResource(weatherIcon(day.sky))
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                        marginStart = dp(4)
                        marginEnd = dp(8)
                    })
                    val conditionColumn = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                    conditionColumn.addView(TextView(activity).apply {
                        text = dayCondition
                        textSize = UiTypography.VALUE_SP
                        typeface = FontManager.current
                        setTextColor(secondary)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(-1, -2))
                    if (dayExtras.isNotBlank()) {
                        conditionColumn.addView(TextView(activity).apply {
                            text = dayExtras
                            textSize = UiTypography.CAPTION_SP
                            typeface = FontManager.current
                            fontFeatureSettings = UiTypography.TABULAR_FEATURES
                            setTextColor(secondary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1) })
                    }
                    row.addView(conditionColumn, LinearLayout.LayoutParams(0, -2, 1f))
                    row.addView(TextView(activity).apply {
                        text = day.low?.let { "$it°" } ?: "—"
                        textSize = UiTypography.VALUE_SP
                        typeface = FontManager.current
                        fontFeatureSettings = UiTypography.TABULAR_FEATURES
                        setTextColor(secondary)
                        gravity = Gravity.END
                        maxLines = 1
                    }, LinearLayout.LayoutParams(dp(36), -2).apply { marginStart = dp(8) })
                    row.addView(TextView(activity).apply {
                        text = "/"
                        textSize = UiTypography.VALUE_SP
                        typeface = FontManager.current
                        setTextColor(secondary)
                        gravity = Gravity.CENTER
                        maxLines = 1
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(2); marginEnd = dp(2) })
                    row.addView(TextView(activity).apply {
                        text = day.high?.let { "$it°" } ?: "—"
                        textSize = UiTypography.VALUE_SP
                        typeface = FontManager.current
                        fontFeatureSettings = UiTypography.TABULAR_FEATURES
                        setTextColor(inkColor)
                        gravity = Gravity.END
                        maxLines = 1
                    }, LinearLayout.LayoutParams(dp(36), -2))
                    body.addView(row, LinearLayout.LayoutParams(-1, -2))
                }
            }

            // JMA official bulletin: metadata in tabular figures, the unmodified overview
            // text, the official short-term wording/winds, every published pop slot, and a
            // clearly separated AMeDAS observation block. Flat text only.
            if (jma != null) {
                val meta = WeatherDetailPolicy.humanizeJmaDates(JmaBulletinText.metadata(jma))
                if (meta.isNotBlank()) {
                    addJmaText(
                        activity.getString(R.string.garaho_wx_jma_issued) + "  " + meta,
                        UiTypography.CAPTION_SP, secondary, 20, tabular = true
                    )
                }
                if (jma.overviewText.isNotBlank() || jma.overviewHeadlineText.isNotBlank()) {
                    addJmaText(
                        activity.getString(R.string.garaho_wx_jma_overview_heading),
                        UiTypography.SECTION_SP, accentColor, 10, heading = true
                    )
                    val overviewMeta = WeatherDetailPolicy.humanizeJmaDates(JmaBulletinText.overviewMetadata(jma))
                    if (overviewMeta.isNotBlank()) {
                        addJmaText(overviewMeta, UiTypography.CAPTION_SP, secondary, 4, tabular = true)
                    }
                    addJmaText(jma.overviewHeadlineText, UiTypography.VALUE_SP, inkColor, 4)
                    addJmaText(jma.overviewText, UiTypography.VALUE_SP, inkColor, 6, spacing = 1.22f)
                }
                val weatherRows = JmaBulletinText.weatherRows(jma)
                val popRows = JmaBulletinText.popRows(jma)
                if (weatherRows.isNotEmpty() || popRows.isNotEmpty()) {
                    addJmaText(
                        activity.getString(R.string.garaho_wx_jma_forecast_heading),
                        UiTypography.SECTION_SP, accentColor, 20, heading = true
                    )
                    for (row in weatherRows) {
                        addJmaText(row.label + "  " + row.text, UiTypography.VALUE_SP, inkColor, 4)
                    }
                    if (popRows.isNotEmpty()) {
                        addJmaText(
                            activity.getString(R.string.garaho_wx_jma_pop_heading),
                            UiTypography.SECTION_SP, secondary, 12, heading = true
                        )
                        for (row in popRows) {
                            addJmaText(
                                row.label + "  " + row.text, UiTypography.VALUE_SP, inkColor, 2, tabular = true
                            )
                        }
                    }
                }
                val observation = jma.observation
                if (JmaBulletinText.hasObservation(observation) && observation != null) {
                    addJmaText(
                        activity.getString(R.string.garaho_wx_jma_observation_heading),
                        UiTypography.SECTION_SP, accentColor, 20, heading = true
                    )
                    val fields = activity.resources.getStringArray(R.array.wx_fields)
                    val labels = JmaBulletinText.ObservationLabels(
                        temperature = activity.getString(R.string.garaho_wx_jma_observation_temp),
                        humidity = activity.getString(R.string.wx_humid),
                        wind = activity.getString(R.string.wx_wind),
                        high = fields.getOrNull(2).orEmpty(),
                        low = fields.getOrNull(3).orEmpty()
                    )
                    for (row in JmaBulletinText.observationRows(observation, labels)) {
                        val rowText = WeatherDetailPolicy.humanizeJmaDates(row.text)
                        addJmaText(
                            if (row.label.isBlank()) rowText else row.label + "  " + rowText,
                            UiTypography.VALUE_SP, inkColor, 4, tabular = true
                        )
                    }
                }
            }

            // Mandatory attribution. JMA always shows the exact Japanese credit plus the
            // "relayed verbatim" statement; Open-Meteo keeps its existing CC BY line.
            val attributionRes = when (weather.currentSource()) {
                Source.JMA -> R.string.garaho_wx_jma_attribution
                Source.OPEN -> R.string.wx_open
                else -> 0
            }
            if (attributionRes != 0) {
                body.addView(TextView(activity).apply {
                    text = activity.getString(attributionRes)
                    textSize = UiTypography.CAPTION_SP
                    typeface = FontManager.current
                    setTextColor(secondary)
                    setLineSpacing(0f, 1.12f)
                    setPadding(0, dp(14), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            if (weather.currentSource() == Source.JMA) {
                body.addView(TextView(activity).apply {
                    text = activity.getString(R.string.garaho_wx_jma_verbatim)
                    textSize = UiTypography.CAPTION_SP
                    typeface = FontManager.current
                    setTextColor(secondary)
                    setLineSpacing(0f, 1.12f)
                    setPadding(0, dp(2), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
        } else {
            val hero = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val left = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            left.addView(TextView(activity).apply {
                text = if (complianceNotice != null) activity.getString(R.string.wx_title)
                else activity.getString(R.string.gui_s_068)
                textSize = UiTypography.PAGE_TITLE_SP
                typeface = UiTypography.headingFace()
                setTextColor(inkColor)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, -2))
            left.addView(TextView(activity).apply {
                text = complianceNotice ?: activity.getString(R.string.gui_s_065)
                textSize = UiTypography.VALUE_SP
                typeface = FontManager.current
                setTextColor(secondary)
                setLineSpacing(0f, 1.12f)
                setPadding(0, dp(8), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            hero.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            hero.addView(ImageView(activity).apply {
                setImageResource(R.drawable.weather_unknown)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginStart = dp(8) })
            body.addView(hero, LinearLayout.LayoutParams(-1, -2))
        }

        scroll = ScrollView(activity).apply {
            isFillViewport = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(innerBg)
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surfaceColor)
        dlg.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        dlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyLabels(
            leftBottom = activity.getString(R.string.gui_s_061),
            center = activity.getString(R.string.gui_s_066),
            rightTop = activity.getString(R.string.gui_s_066),
            rightBottom = activity.getString(R.string.gui_s_004)
        ))
        transitions.show(root)
    }
}
