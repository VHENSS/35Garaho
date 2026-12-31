package zes.grh.ui.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import zes.grh.core.icon.sampled
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.animation.PathInterpolatorCompat
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.LockMask
import zes.grh.core.SnapAligner
import zes.grh.core.anim.Fx
import zes.grh.core.systembars.ProtectedSystemBroadcastReceiver
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.LockScreenInkPolicy
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Optional in-launcher lock page. It lives above the desktop in Home.root, draws
 * its own edge-to-edge background and handles its own unlock gesture.
 *
 * `preview = true` is used by LockScreenSettings: it draws the same layout at a
 * smaller fixed scale, does not touch the window bars and does not intercept touches.
 */
class LockScreen(
    private val home: Home,
    private val preview: Boolean = false,
    private val onUnlocked: () -> Unit = {}
) : View(home) {
    companion object {
        val PARTS = listOf("time", "date", "hint")
        const val FIELD_SCALE = "scale"
        const val FIELD_DX = "dx"
        const val FIELD_DY = "dy"
        const val FIELD_ALIGN = "align"
        const val FIELD_LINE = "line"
        const val SNAP_KEY = "lockscreen.snap"
        const val TIME_FORMAT_KEY = "lockscreen.timeFormat"
        const val DATE_FORMAT_KEY = "lockscreen.dateFormat"
        const val HINT_FORMAT_KEY = "lockscreen.hintFormat"
        const val HINT_VISIBLE_KEY = "lockscreen.hintVisible"
        /** Lock screen mask/veil: toggle, opacity 0–100 and ARGB colour. */
        const val MASK_ENABLED_KEY = "lock.maskEnabled"
        const val MASK_OPACITY_KEY = "lock.maskOpacity"
        const val MASK_COLOR_KEY = "lock.maskColor"
        const val DEFAULT_MASK_OPACITY = 30
        const val DEFAULT_MASK_COLOR = 0xFF000000.toInt()
        /** Lock screen text: font family / weight and optional custom colour (0 = follow theme). */
        const val FONT_FAMILY_KEY = "lockscreen.fontFamily"
        const val FONT_WEIGHT_KEY = "lockscreen.fontWeight"
        const val TEXT_COLOR_KEY = "lockscreen.textColor"
        const val FOLLOW_THEME_TEXT = 0
        private val keys = PARTS.associateWith { part ->
            listOf(FIELD_SCALE,FIELD_DX,FIELD_DY,FIELD_ALIGN,FIELD_LINE).associateWith { "lockscreen.part.$part.$it" }
        }
        fun partKey(part:String, field:String) = keys.getValue(part).getValue(field)
        fun allLayoutKeys(): List<String> = PARTS.flatMap { part ->
            listOf(FIELD_SCALE, FIELD_DX, FIELD_DY, FIELD_ALIGN, FIELD_LINE).map { partKey(part, it) }
        } + listOf(SNAP_KEY, TIME_FORMAT_KEY, DATE_FORMAT_KEY, HINT_FORMAT_KEY, HINT_VISIBLE_KEY,
            MASK_ENABLED_KEY, MASK_OPACITY_KEY, MASK_COLOR_KEY, FONT_FAMILY_KEY, FONT_WEIGHT_KEY, TEXT_COLOR_KEY)
    }

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(home).scaledTouchSlop

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(home) }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(home) }
    private val chargePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textLocale = Localization.textLocale(home) }
    private val scrimPaint = Paint()
    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var wallBitmap: Bitmap? = null
    private val wallFrame = RectF()
    private var wallRequest:Job? = null
    private val prefChanges = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("lockscreen.") || key.startsWith("lock.")) {
            if (key == null || key == "lockscreen.customWall") loadWall()
            refreshTime()
            scheduleTick()
            invalidate()
        }
    }

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var attached = false

    private var clockText = ""
    private var hoursText = ""
    private var minutesText = ""
    private var dateText = ""
    private var timeLines: List<String> = emptyList()
    private var dateLines: List<String> = emptyList()
    private var hintLines: List<String> = emptyList()
    private var lastContentKey = ""
    private var editorHint = emptyList<String>()
    private var lastMinute = -1
    private var localeTag = ""

    /**
     * Last resolved follow-theme ink drawn by this page. Home.applyLockBars uses it for the
     * lock page's independent status-bar icon polarity/shadow; null until first draw.
     */
    @Volatile var currentBarInk: Int? = null
        private set

    private var charging = false
    private var batteryPercent = 0
    private var chargingText: String? = null

    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            applyBattery(intent)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            refreshTime()
            scheduleTick()
        }
    }

    private var activePointer = -1
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastMoveTime = 0L
    private var rawVy = 0f
    private var gestureMode = 0
    private var velocity: VelocityTracker? = null
    private var animating = false
    private var unlocked = false
    private val sheetEase = PathInterpolatorCompat.create(0.18f, 0.88f, 0.22f, 1f)

    // --- Keypad Unlock & Flip-Open Anti-Accidental-Unlock Guard ---
    private var wakeGuardUntilMs = 0L
    private var keyUnlockSawDown = false
    private var longOkTask: Runnable? = null
    private var lastOkTapAt = 0L
    private var starPressedAt = 0L

    /** Call when screen wakes or flip opens so held/bouncing keys cannot accidentally unlock. */
    fun armWakeGuard(guardMs: Long = 550L) {
        wakeGuardUntilMs = android.os.SystemClock.uptimeMillis() + guardMs
        keyUnlockSawDown = false
        longOkTask?.let { handler.removeCallbacks(it) }
        longOkTask = null
        lastOkTapAt = 0L
        starPressedAt = 0L
    }

    /** Handle physical keypad events for keypad unlock or 3-element D-pad edit mode. */
    fun handleKeypadEvent(event: android.view.KeyEvent, keyConfig: zes.grh.core.keypad.KeyConfig): Boolean {
        if (preview && !editMode) return false
        val key = keyConfig.resolveKey(event.keyCode, event.scanCode)
        val now = android.os.SystemClock.uptimeMillis()

        // D-pad 3-element lock screen editor (time / date / hint)
        if (editMode) {
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return true
            val cur = selectedPart ?: PARTS.first()
            when (key) {
                zes.grh.core.keypad.GarahoKey.OK -> {
                    val idx = PARTS.indexOf(cur)
                    selectedPart = PARTS[(idx + 1) % PARTS.size]
                    invalidate()
                    return true
                }
                zes.grh.core.keypad.GarahoKey.DPAD_LEFT, zes.grh.core.keypad.GarahoKey.DPAD_RIGHT,
                zes.grh.core.keypad.GarahoKey.DPAD_UP, zes.grh.core.keypad.GarahoKey.DPAD_DOWN -> {
                    val dxKey = partKey(cur, FIELD_DX)
                    val dyKey = partKey(cur, FIELD_DY)
                    var dx = home.p.getInt(dxKey, 0)
                    var dy = home.p.getInt(dyKey, 0)
                    when (key) {
                        zes.grh.core.keypad.GarahoKey.DPAD_LEFT -> dx = (dx - 20).coerceIn(-600, 600)
                        zes.grh.core.keypad.GarahoKey.DPAD_RIGHT -> dx = (dx + 20).coerceIn(-600, 600)
                        zes.grh.core.keypad.GarahoKey.DPAD_UP -> dy = (dy - 20).coerceIn(-600, 600)
                        zes.grh.core.keypad.GarahoKey.DPAD_DOWN -> dy = (dy + 20).coerceIn(-600, 600)
                        else -> Unit
                    }
                    home.p.edit().putInt(dxKey, dx).putInt(dyKey, dy).apply()
                    onPartMoved?.invoke(cur, dx, dy)
                    invalidate()
                    return true
                }
                else -> return false
            }
        }

        if (unlocked) return true
        // Flip-open / wake anti-accidental-unlock guard
        if (home.p.getBoolean("garaho.lock.flipGuard", true) && now < wakeGuardUntilMs) return true

        val unlockMode = home.p.getInt("garaho.lock.mode", 0) // 0=Long OK, 1=Double OK, 2=Combo *+#, 3=Custom key
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            keyUnlockSawDown = true
            when (unlockMode) {
                0 -> {
                    if (key == zes.grh.core.keypad.GarahoKey.OK && event.repeatCount == 0) {
                        val task = Runnable {
                            longOkTask = null
                            if (!unlocked) animateUnlock()
                        }
                        longOkTask?.let { handler.removeCallbacks(it) }
                        longOkTask = task
                        handler.postDelayed(task, keyConfig.longPressMs.toLong())
                    }
                }
                1 -> {
                    if (key == zes.grh.core.keypad.GarahoKey.OK && event.repeatCount == 0) {
                        if (now - lastOkTapAt in 1..450L) {
                            lastOkTapAt = 0L
                            animateUnlock()
                        } else {
                            lastOkTapAt = now
                        }
                    }
                }
                2 -> {
                    if (key == zes.grh.core.keypad.GarahoKey.STAR) {
                        starPressedAt = now
                    } else if (key == zes.grh.core.keypad.GarahoKey.POUND && now - starPressedAt in 1..1500L) {
                        starPressedAt = 0L
                        animateUnlock()
                    }
                }
                3 -> {
                    val customCode = home.p.getInt("garaho.lock.customKeyCode", android.view.KeyEvent.KEYCODE_MENU)
                    if (event.keyCode == customCode && event.repeatCount == 0) {
                        animateUnlock()
                    }
                }
            }
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_UP) {
            if (!keyUnlockSawDown) return true
            if (key == zes.grh.core.keypad.GarahoKey.OK) {
                longOkTask?.let { handler.removeCallbacks(it) }
                longOkTask = null
            }
            return true
        }
        return true
    }

    // -------- interactive per-part editing (used by the large settings preview)
    var editMode = false
    var selectedPart: String? = null
    var onPartMoved: ((String, Int, Int) -> Unit)? = null
    private val timeRect = RectF()
    private val dateRect = RectF()
    private val hintRect = RectF()
    private val editBaseRect = RectF()
    private val editCandidate = RectF()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val selectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var editDragging = false
    private var editPart: String? = null
    private var pendingPart: String? = null
    private var editDownX = 0f
    private var editDownY = 0f
    private var editBaseDx = 0
    private var editBaseDy = 0
    private var editBaseDateDx = 0
    private var editBaseDateDy = 0
    private var lastEditDx = 0
    private var lastEditDy = 0
    private var guideX = Float.NaN
    private var guideY = Float.NaN
    private val snapAligner = SnapAligner()

    init {
        isClickable = !preview
        isFocusable = !preview
        if (!preview) {
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
                insetLeft = bars.left
                insetTop = bars.top
                insetRight = bars.right
                insetBottom = max(bars.bottom, ime.bottom)
                invalidate()
                insets
            }
        }
        refreshTime()
        refreshBatteryFromSticky()
    }

    // ---------------------------------------------------------------- data refresh

    private fun needsSeconds(): Boolean {
        val p = home.p
        val tf = p.getString(TIME_FORMAT_KEY, "").orEmpty()
        val df = p.getString(DATE_FORMAT_KEY, "").orEmpty()
        return tf.any { it == 's' || it == 'S' } || df.any { it == 's' || it == 'S' }
    }

    /** Format a SimpleDateFormat pattern; literal "\\n" (and real newlines) split lines. */
    private fun formatLines(pattern: String, locale: Locale, now: Date): List<String>? {
        val segments = pattern.replace("\\n", "\n").split('\n')
        val out = ArrayList<String>(segments.size)
        for (segment in segments) {
            val value = runCatching {
                if (segment.isEmpty()) "" else SimpleDateFormat(segment, locale).format(now)
            }.getOrNull() ?: return null
            out.add(value)
        }
        return out
    }

    private fun formatHintLines(pattern: String): List<String> {
        val pct = batteryPercent.toString()
        return pattern.replace("\\n", "\n").split('\n').map {
            it.replace("{p}", pct).replace("%1\$d", pct).replace("%d", pct)
        }
    }

    /**
     * Rebuild displayed strings on ticks, visibility, preference and battery changes.
     * The key makes live format/visibility/battery edits apply on the next frame without
     * allocating new strings on every drag frame.
     */
    private fun refreshTime() {
        val now = Date()
        val cal = Calendar.getInstance()
        cal.time = now
        val locale = currentLocale()
        val p = home.p
        val style = p.getInt("lockscreen.clockStyle", 0).coerceIn(0, 1)
        val tf = p.getString(TIME_FORMAT_KEY, "").orEmpty()
        val df = p.getString(DATE_FORMAT_KEY, "").orEmpty()
        val hf = p.getString(HINT_FORMAT_KEY, "").orEmpty()
        val dateVisible = p.getBoolean("lockscreen.dateVisible", true)
        val hintVisible = p.getBoolean(HINT_VISIBLE_KEY, true)
        val seconds = if (needsSeconds()) cal.get(Calendar.SECOND) else 0
        val key = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}-${cal.get(Calendar.HOUR_OF_DAY)}-" +
            "${cal.get(Calendar.MINUTE)}|$seconds|${locale.toLanguageTag()}|$style|$tf|$df|$hf|" +
            "$dateVisible|$hintVisible|$charging|$batteryPercent"
        if (key == lastContentKey) return
        lastContentKey = key
        editorHint = listOf(home.getString(R.string.lock_screen_charging,batteryPercent))
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val mm = cal.get(Calendar.MINUTE)
        hoursText = String.format(Locale.US, "%02d", hh)
        minutesText = String.format(Locale.US, "%02d", mm)
        clockText = "$hoursText:$minutesText"
        dateText = runCatching { DateFormat.getDateInstance(DateFormat.FULL, locale).format(now) }.getOrDefault("")
        val builtinTime = if (style == 1) listOf(hoursText, minutesText) else listOf(clockText)
        val customTime = if (tf.isNotBlank()) formatLines(tf, locale, now)?.takeIf { lines -> lines.any { it.isNotBlank() } } else null
        timeLines = customTime ?: builtinTime
        val builtinDate = listOf(dateText)
        val customDate = if (df.isNotBlank()) formatLines(df, locale, now)?.takeIf { lines -> lines.any { it.isNotBlank() } } else null
        dateLines = if (!dateVisible) emptyList() else (customDate ?: builtinDate)
        hintLines = when {
            !hintVisible -> emptyList()
            hf.isNotBlank() -> formatHintLines(hf).takeIf { lines -> lines.any { it.isNotBlank() } } ?: emptyList()
            charging -> listOf(home.getString(R.string.lock_screen_charging, batteryPercent))
            else -> emptyList()
        }
        invalidate()
    }

    @Suppress("DEPRECATION")
    private fun currentLocale(): Locale {
        val c = resources.configuration
        return if (Build.VERSION.SDK_INT >= 24) {
            val list = c.locales
            if (list.isEmpty) Locale.getDefault() else list[0]
        } else c.locale ?: Locale.getDefault()
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        if (preview || !attached || windowVisibility != VISIBLE) return
        val delay = if (needsSeconds()) {
            val now = System.currentTimeMillis()
            1000L - (now % 1000L) + 24L
        } else {
            val now = System.currentTimeMillis()
            60_000L - now % 60_000L + 60L
        }
        handler.postDelayed(tick, delay)
    }

    fun loadWall() {
        wallRequest?.cancel()
        if (!home.p.getBoolean("lockscreen.customWall", false)) {
            wallBitmap = null
            invalidate()
            return
        }
        val side = max(width,height).takeIf { it>0 } ?: resources.displayMetrics.widthPixels
        wallRequest = home.scope.launch {
            val image = withContext(Dispatchers.IO) {
                val file = java.io.File(home.filesDir,"lock-wall.png")
                runCatching { sampled(side.coerceIn(720,2048)) { file.inputStream() } }.getOrNull()
            }
            wallBitmap = image
            invalidate()
        }
    }

    override fun onWindowVisibilityChanged(visibility:Int) {
        super.onWindowVisibilityChanged(visibility)
        if (!attached) return
        if (visibility == VISIBLE) refreshTime()
        scheduleTick()
    }

    private fun applyBattery(intent: Intent?) {
        if (intent == null) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (level >= 0 && scale > 0) batteryPercent = (level * 100f / scale).toInt().coerceIn(0, 100)
        val nowCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
        if (nowCharging != charging) {
            charging = nowCharging
            invalidate()
        }
        refreshTime()
    }

    private fun refreshBatteryFromSticky() {
        val intent = runCatching { home.registerReceiver(null, batteryFilter) }.getOrNull()
        if (intent != null) {
            applyBattery(intent)
        } else {
            // Some platforms refuse the null-receiver sticky query; use BatteryManager.
            val bm = home.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val cap = runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 }.getOrDefault(-1)
            if (cap in 0..100) batteryPercent = cap
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        home.p.registerOnSharedPreferenceChangeListener(prefChanges)
        loadWall()
        refreshTime()
        if (!preview) {
            runCatching {
                // ACTION_BATTERY_CHANGED is a protected system broadcast: API < 33 needs
                // EXPORTED, API 33+ NOT_EXPORTED (see ProtectedSystemBroadcastReceiver).
                ProtectedSystemBroadcastReceiver.register(home, batteryReceiver, batteryFilter)
            }
            ViewCompat.requestApplyInsets(this)
            refreshTime()
            scheduleTick()
        }
    }

    override fun onDetachedFromWindow() {
        attached = false
        home.p.unregisterOnSharedPreferenceChangeListener(prefChanges)
        wallRequest?.cancel()
        wallBitmap=null
        handler.removeCallbacks(tick)
        if (!preview) runCatching { home.unregisterReceiver(batteryReceiver) }
        velocity?.recycle(); velocity = null
        animate().cancel()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- drawing

    /** Resolve the lock-screen typeface: family 0 = global, 1 = VHENSSans weight, 2..5 system/imported. */
    private fun lockTypeface(p: android.content.SharedPreferences): Typeface {
        val family = p.getInt(FONT_FAMILY_KEY, 0).coerceIn(0, 5)
        val weight = p.getInt(FONT_WEIGHT_KEY, 2).coerceIn(0, 4)
        return when (family) {
            1 -> FontManager.bundledFor(weight) ?: FontManager.original ?: FontManager.current
            2 -> styleFor(Typeface.SANS_SERIF, weight)
            3 -> styleFor(Typeface.SERIF, weight)
            4 -> styleFor(Typeface.MONOSPACE, weight)
            5 -> styleFor(FontManager.imported ?: FontManager.current, weight)
            else -> if (weight == 2) FontManager.current else styleFor(FontManager.current, weight)
        }
    }
    private fun styleFor(base: Typeface, weight: Int): Typeface =
        Typeface.create(base, if (weight >= 3) Typeface.BOLD else Typeface.NORMAL)

    private fun rectFor(part: String): RectF = when (part) {
        "time" -> timeRect
        "date" -> dateRect
        else -> hintRect
    }

    /**
     * Auto-contrast ink for `lockscreen.textColor == follow theme`.
     * - Custom lock wallpaper: sample the loaded bitmap, then apply the lock mask.
     * - Lock editor preview (no custom wall): evaluate flatBackground with the lock mask.
     * - Normal Home-drawn backdrop: sample the prepared wallpaper/bitmap or system
     *   WallpaperColors, then evaluate each candidate with its corresponding scrim plus
     *   the configured mask and pick the higher-contrast ink.
     */
    private fun lockFollowInk(wall: Bitmap?, preview: Boolean): Int {
        val mask = LockMask.paintColor(home.p)
        if (wall != null) {
            return LockScreenInkPolicy.chooseInk(sampleBitmapColor(wall), mask)
        }
        if (preview) {
            return LockScreenInkPolicy.chooseInk(home.visuals.flatBackground, mask)
        }
        val bg = home.visuals.sampledBackdropColor() ?: return home.ink
        return LockScreenInkPolicy.chooseInk(bg, mask) { ink ->
            home.visuals.backgroundScrimForInk(ink)
        }
    }

    private fun sampleBitmapColor(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return 0xFF6B7278.toInt()
        val px = IntArray(64)
        var i = 0
        for (yy in 0 until 8) for (xx in 0 until 8) {
            val x = ((xx + 0.5f) * w / 8f).toInt().coerceIn(0, w - 1)
            val y = ((yy + 0.5f) * h / 8f).toInt().coerceIn(0, h - 1)
            px[i++] = bmp.getPixel(x, y)
        }
        return LockScreenInkPolicy.averageColor(px)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val prefs = home.p
        val wall = wallBitmap
        val customText = prefs.getInt(TEXT_COLOR_KEY, FOLLOW_THEME_TEXT)
        // Follow-theme auto-contrast: the lock page draws the raw wallpaper/solid surface
        // plus mask rather than a frosted Home board, so pick neutral ink against that backdrop.
        val textInk = if (customText == FOLLOW_THEME_TEXT)
            lockFollowInk(wall, preview) else customText
        if (!preview && currentBarInk != textInk) {
            currentBarInk = textInk
            post { home.applyLockBars() }
        }
        val systemWall = if (home.p.getInt("visual.theme", 0) == 3) {
            home.p.getInt("visual.dynamicWall", 0) == 1
        } else {
            home.p.getInt("visual.wall", 0) == 1
        }
        if (wall != null) {
            val scale = max(w / wall.width.toFloat(), h / wall.height.toFloat())
            val dw = wall.width * scale
            val dh = wall.height * scale
            wallFrame.set((w-dw)/2f,(h-dh)/2f,(w+dw)/2f,(h+dh)/2f)
            c.drawBitmap(wall,null,wallFrame,wallPaint)
        } else if (preview) c.drawColor(home.visuals.flatBackground)
        else if (systemWall && dragging) c.drawColor(home.visuals.flatBackground)
        else home.background(c, textInk)
        // Configurable mask/veil. The old forced pale-white wash on light themes is gone:
        // when the mask is off, or its opacity is 0, ZERO pixels are drawn over the wallpaper.
        val maskColor = LockMask.paintColor(prefs)
        if ((maskColor ushr 24) != 0) {
            scrimPaint.color = maskColor
            c.drawRect(0f, 0f, w, h, scrimPaint)
        }

        val style = prefs.getInt("lockscreen.clockStyle", 0).coerceIn(0, 1)
        val dateVisible = prefs.getBoolean("lockscreen.dateVisible", true)
        val dateAbove = prefs.getBoolean("lockscreen.dateAbove", true)
        val dateAlign = prefs.getInt("lockscreen.dateAlign", 0).coerceIn(0, 2)
        val heightDp = prefs.getInt("lockscreen.height", 320).coerceIn(180, 640)
        // The preview has the same aspect ratio as the display, so all geometry is
        // proportional: height / real screen height is the one uniform scale.
        val scale = if (preview) (height.toFloat() / home.resources.displayMetrics.heightPixels.toFloat()).coerceIn(.04f, 1f) else 1f
        val safeH = (h - insetTop - insetBottom).coerceAtLeast(1f)
        val blockH = min(heightDp * density * scale, safeH * .72f)
        val left = insetLeft + dp(34) * scale
        val top = insetTop + dp(46) * scale
        val rightPad = insetRight + dp(34) * scale
        val maxW = (w - left - rightPad).coerceAtLeast(1f)
        val safeLeft = insetLeft + dp(24) * scale
        val safeRight = w - insetRight - dp(24) * scale
        val contentCx = (safeLeft + safeRight) * .5f

        val face = lockTypeface(prefs)
        textPaint.typeface = face
        datePaint.typeface = face
        chargePaint.typeface = face

        fun pInt(part: String, field: String, def: Int) = prefs.getInt(partKey(part, field), def)
        fun pScale(part: String) = pInt(part, FIELD_SCALE, 100).coerceIn(50, 200) / 100f
        fun pLine(part: String) = pInt(part, FIELD_LINE, 100).coerceIn(50, 200) / 100f
        fun pAlign(part: String) = pInt(part, FIELD_ALIGN, 0).coerceIn(0, 3)
        fun pDx(part: String) = pInt(part, FIELD_DX, 0).coerceIn(-600, 600) / 1000f * w
        fun pDy(part: String) = pInt(part, FIELD_DY, 0).coerceIn(-600, 600) / 1000f * h

        val timeS = pScale("time")
        val timeL = pLine("time")
        val timeA = pAlign("time")
        val dateS = pScale("date")
        val dateL = pLine("date")
        val dateA = pAlign("date")
        val hintS = pScale("hint")
        val hintL = pLine("hint")
        val hintA = pAlign("hint")
        val hasDate = dateVisible && dateLines.isNotEmpty()

        // ---- time block: horizontal HH:mm, vertical two rows, or a custom pattern ---
        var baseTime = blockH * (if (timeLines.size > 1) .40f else .56f)
        textPaint.textSize = baseTime
        var timeW = timeLines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
        if (timeW > maxW && timeW > 0f) {
            baseTime *= maxW / timeW
            textPaint.textSize = baseTime
        }
        if (timeLines.size > 1) {
            val lh = textPaint.descent() - textPaint.ascent()
            val total = lh * timeLines.size + blockH * .02f * (timeLines.size - 1)
            if (total > blockH * 1.15f && total > 0f) {
                baseTime *= blockH * 1.15f / total
                textPaint.textSize = baseTime
            }
        }
        textPaint.textSize = baseTime * timeS
        val timeAscent = textPaint.ascent()
        val timeLineH = textPaint.descent() - timeAscent
        val timeGap = if (timeLines.size > 1) blockH * .02f * timeS else 0f
        val timeStep = (timeLineH + timeGap) * timeL
        val timeHeight = timeLineH + (timeLines.size - 1).coerceAtLeast(0) * timeStep
        timeW = timeLines.maxOfOrNull { textPaint.measureText(it) } ?: 0f

        // ---- date block (multiline custom supported) ---------------------------------
        var baseDate = blockH * .13f * dateS
        datePaint.textSize = baseDate
        var dateW = if (hasDate) (dateLines.maxOfOrNull { datePaint.measureText(it) } ?: 0f) else 0f
        val effDateAlign = if (dateA in 1..3) dateA - 1 else dateAlign
        val dateMax = (if (effDateAlign == 0) safeRight - left else safeRight - safeLeft).coerceAtLeast(1f)
        if (hasDate && dateW > dateMax && dateW > 0f) {
            baseDate *= dateMax / dateW
            datePaint.textSize = baseDate
            dateW = dateLines.maxOfOrNull { datePaint.measureText(it) } ?: 0f
        }
        val dateLineH = datePaint.descent() - datePaint.ascent()
        val dateStep = dateLineH * dateL
        val dateHeight = if (hasDate) dateLineH + (dateLines.size - 1).coerceAtLeast(0) * dateStep else 0f

        // ---- base auto-layout: date above/below, date align to clock edge ----------
        var clockLeft = left
        if (timeA in 1..3) {
            clockLeft = when (timeA) {
                1 -> safeLeft
                2 -> contentCx - timeW * .5f
                else -> safeRight - timeW
            }
        } else if (hasDate) {
            val maxClockLeft = max(left, safeRight - timeW)
            if (effDateAlign == 1) clockLeft = max(left, safeLeft + dateW * .5f - timeW * .5f).coerceAtMost(maxClockLeft)
            else if (effDateAlign == 2) clockLeft = max(left, safeLeft + dateW - timeW).coerceAtMost(maxClockLeft)
        }
        val blockGap = blockH * .055f
        val clockTop = if (hasDate && dateAbove) top + dateHeight + blockGap else top
        val dateTop = if (hasDate) (if (dateAbove) top else clockTop + timeHeight + blockGap) else top

        // ---- offsets are in 1/1000 of the screen (x width, y height) ----------------
        val timeX = clockLeft + pDx("time")
        val timeY = clockTop + pDy("time")
        timeRect.set(timeX, timeY, timeX + timeW, timeY + timeHeight)

        textPaint.color = textInk
        textPaint.alpha = 255
        textPaint.textAlign = when {
            timeA == 2 -> Paint.Align.CENTER
            timeA == 3 -> Paint.Align.RIGHT
            timeA == 1 -> Paint.Align.LEFT
            style == 1 -> Paint.Align.CENTER
            else -> Paint.Align.LEFT
        }
        val timeAnchor = when (textPaint.textAlign) {
            Paint.Align.CENTER -> timeX + timeW * .5f
            Paint.Align.RIGHT -> timeX + timeW
            else -> timeX
        }
        for (i in timeLines.indices) {
            c.drawText(timeLines[i], timeAnchor, timeY - timeAscent + i * timeStep, textPaint)
        }

        if (hasDate) {
            val baseDateLeft = when (effDateAlign) {
                1 -> clockLeft + timeW * .5f - dateW * .5f
                2 -> clockLeft + timeW - dateW
                else -> clockLeft
            }
            val edgePad = dp(4) * scale
            val dateX = (baseDateLeft + pDx("date")).coerceIn(
                insetLeft + edgePad,
                max(insetLeft + edgePad, w - insetRight - edgePad - dateW)
            )
            val dateY = dateTop + pDy("date")
            dateRect.set(dateX, dateY, dateX + dateW, dateY + dateHeight)
            datePaint.color = textInk
            datePaint.alpha = 232
            datePaint.textAlign = Paint.Align.LEFT
            for (i in dateLines.indices) {
                c.drawText(dateLines[i], dateX, dateY - datePaint.ascent() + i * dateStep, datePaint)
            }
        } else dateRect.setEmpty()

        // ---- hint: default charging line or custom text (with %d / {p}) ------------
        // In the editor a ghost charging line keeps the hint draggable even when the
        // device is not charging; the real lock page only shows it while charging.
        val hintDraw = if (hintLines.isNotEmpty()) hintLines
            else if (editMode && prefs.getBoolean(HINT_VISIBLE_KEY, true)) editorHint
            else emptyList()
        if (hintDraw.isNotEmpty()) {
            var hSize = 14.5f * scaledDensity * scale * hintS
            chargePaint.textSize = hSize
            val hintSafeLeft = insetLeft + dp(26) * scale
            val hintSafeRight = w - insetRight - dp(26) * scale
            val hintMaxW = (hintSafeRight - hintSafeLeft).coerceAtLeast(1f)
            var hW = hintDraw.maxOfOrNull { chargePaint.measureText(it) } ?: 0f
            if (hW > hintMaxW && hW > 0f) {
                hSize *= hintMaxW / hW
                chargePaint.textSize = hSize
                hW = hintDraw.maxOfOrNull { chargePaint.measureText(it) } ?: 0f
            }
            val hLineH = chargePaint.descent() - chargePaint.ascent()
            val hStep = hLineH * hintL
            val hHeight = hLineH + (hintDraw.size - 1).coerceAtLeast(0) * hStep
            val hBaseLeft = when (hintA) {
                1 -> hintSafeLeft
                3 -> hintSafeRight - hW
                else -> (hintSafeLeft + hintSafeRight) * .5f - hW * .5f
            }
            val hLeft = hBaseLeft + pDx("hint")
            val lastBaseline = h - insetBottom - dp(20) * scale - chargePaint.descent() + pDy("hint")
            val firstBaseline = lastBaseline - (hintDraw.size - 1).coerceAtLeast(0) * hStep
            hintRect.set(hLeft, firstBaseline + chargePaint.ascent(), hLeft + hW, firstBaseline + chargePaint.ascent() + hHeight)
            chargePaint.color = textInk
            chargePaint.alpha = 178
            chargePaint.textAlign = Paint.Align.LEFT
            for (i in hintDraw.indices) c.drawText(hintDraw[i], hLeft, firstBaseline + i * hStep, chargePaint)
        } else hintRect.setEmpty()

        if (editMode) drawEditorOverlay(c, w, h)

    }

    private fun drawEditorOverlay(c: Canvas, w: Float, h: Float) {
        val accent = home.accent
        gridPaint.strokeWidth = max(1f, .8f * density)
        gridPaint.color = ColorUtils.setAlphaComponent(accent, 34)
        for (i in 1 until 32) {
            val x = w * i / 32f
            val y = h * i / 32f
            c.drawLine(x, 0f, x, h, gridPaint)
            c.drawLine(0f, y, w, y, gridPaint)
        }
        val part = selectedPart
        if (part != null) {
            val r = rectFor(part)
            if (!r.isEmpty) {
                selectPaint.strokeWidth = 2f * density
                selectPaint.color = ColorUtils.setAlphaComponent(accent, 230)
                editCandidate.set(r)
                editCandidate.inset(-dp(4), -dp(4))
                val cr = dp(7).toFloat()
                c.drawRoundRect(editCandidate, cr, cr, selectPaint)
            }
        }
        guidePaint.strokeWidth = max(1.5f, 1.5f * density)
        guidePaint.color = ColorUtils.setAlphaComponent(accent, 235)
        if (!guideX.isNaN()) c.drawLine(guideX, 0f, guideX, h, guidePaint)
        if (!guideY.isNaN()) c.drawLine(0f, guideY, w, guideY, guidePaint)
    }

    private fun dp(v: Int) = v * density

    // ---------------------------------------------------------------- gestures

    private fun upThreshold() = max(dp(72), height * .18f)

    private fun unlockNow() {
        if (unlocked) return
        unlocked = true
        animating = false
        animate().cancel()
        onUnlocked()
    }

    private fun animateBack() {
        animating = true
        if (!Fx.enabled(home.p)) {
            translationY = 0f; alpha = 1f; scaleX = 1f; scaleY = 1f
            animating = false
            home.cancelLockDrag()
            return
        }
        val a = animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(240L).setInterpolator(sheetEase)
        a.withEndAction {
            if (!unlocked) {
                animating = false
                home.cancelLockDrag()
            }
        }
        a.start()
    }

    /** Whole-page slider: the page keeps its opaque background and slides upward. */
    private fun animateUnlock() {
        if (unlocked) return
        animating = true
        if (!Fx.enabled(home.p)) {
            translationY = -height.toFloat()
            unlockNow()
            return
        }
        // Hand off seamlessly from the finger drag into the tile cascade so revealed
        // tiles keep gliding smoothly without any backward jump or blank blink.
        home.beginLockUnlock()
        val h = height.coerceAtLeast(1).toFloat()
        val remaining = (h + translationY).coerceIn(0f, h)
        val speedBoost = ((-rawVy) / 3800f).coerceIn(0f, 0.42f)
        val duration = ((150f + 170f * (remaining / h)) * (1f - speedBoost)).roundToLong().coerceIn(130L, 320L)
        animate().translationY(-h)
            .setDuration(duration)
            .setInterpolator(sheetEase)
            .withEndAction { unlockNow() }
            .start()
    }

    private fun resetDrag() {
        animating = false
        translationY = 0f
        alpha = 1f
        scaleX = 1f
        scaleY = 1f
    }

    private fun hitPartAt(x: Float, y: Float): String? {
        val pad = dp(9)
        var best: String? = null
        var bestArea = Float.MAX_VALUE
        for (part in PARTS) {
            val r = rectFor(part)
            if (r.isEmpty) continue
            if (x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad) {
                val area = max(1f, r.width() * r.height())
                if (area < bestArea) { bestArea = area; best = part }
            }
        }
        return best
    }

    /**
     * Magnetic snap through the shared [SnapAligner]: every anchor (left / centre / right,
     * top / centre / bottom) of the dragged element snaps to every anchor of every other
     * element and to the canvas edges + centre lines. Falls back to the 1/32-screen grid
     * on an axis where no element target is in range. Offsets are per-mille of the screen.
     */
    private fun snapEdit(part: String, rawDx: Int, rawDy: Int, w: Float, h: Float): Pair<Int, Int> {
        editCandidate.set(editBaseRect)
        editCandidate.offset(rawDx * w / 1000f, rawDy * h / 1000f)
        val threshold = dp(8).toFloat()
        snapAligner.reset(w, h)
        for (other in PARTS) {
            if (other == part) continue
            val r = rectFor(other)
            if (!r.isEmpty) snapAligner.addTarget(r)
        }
        snapAligner.snap(editCandidate, threshold)
        var nx = rawDx
        var ny = rawDy
        if (snapAligner.snappedX) {
            nx = (rawDx + snapAligner.deltaX / w * 1000f).roundToInt()
            guideX = snapAligner.guideX
        } else {
            guideX = Float.NaN
            val step = 1000f / 32f
            nx = (Math.round(rawDx / step) * step).roundToInt()
        }
        if (snapAligner.snappedY) {
            ny = (rawDy + snapAligner.deltaY / h * 1000f).roundToInt()
            guideY = snapAligner.guideY
        } else {
            guideY = Float.NaN
            val step = 1000f / 32f
            ny = (Math.round(rawDy / step) * step).roundToInt()
        }
        return nx.coerceIn(-600, 600) to ny.coerceIn(-600, 600)
    }

    /**
     * Quick-align a part to the canvas edge or centre on one axis.
     * @param axis 0 = horizontal, 1 = vertical
     * @param edge 0 = left/top, 1 = centre, 2 = right/bottom
     * Returns true when the part had a measured rectangle.
     */
    fun alignPart(part: String, axis: Int, edge: Int): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return false
        val r = rectFor(part)
        if (r.isEmpty) return false
        val p = home.p
        val e = p.edit()
        if (axis == 0) {
            val target = when (edge) { 0 -> 0f; 1 -> (w - r.width()) * .5f; else -> w - r.width() }
            val delta = ((target - r.left) / w * 1000f).roundToInt()
            val cur = p.getInt(partKey(part, FIELD_DX), 0).coerceIn(-600, 600)
            e.putInt(partKey(part, FIELD_DX), (cur + delta).coerceIn(-600, 600))
            if (part == "time" && p.getBoolean("lockscreen.dateFollow", true)) {
                val dc = p.getInt(partKey("date", FIELD_DX), 0).coerceIn(-600, 600)
                e.putInt(partKey("date", FIELD_DX), (dc + delta).coerceIn(-600, 600))
            }
        } else {
            val target = when (edge) { 0 -> 0f; 1 -> (h - r.height()) * .5f; else -> h - r.height() }
            val delta = ((target - r.top) / h * 1000f).roundToInt()
            val cur = p.getInt(partKey(part, FIELD_DY), 0).coerceIn(-600, 600)
            e.putInt(partKey(part, FIELD_DY), (cur + delta).coerceIn(-600, 600))
            if (part == "time" && p.getBoolean("lockscreen.dateFollow", true)) {
                val dc = p.getInt(partKey("date", FIELD_DY), 0).coerceIn(-600, 600)
                e.putInt(partKey("date", FIELD_DY), (dc + delta).coerceIn(-600, 600))
            }
        }
        e.apply()
        invalidate()
        return true
    }

    private fun handleEditTouch(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = hitPartAt(event.x, event.y)
                // A touch directly on any element selects it and starts dragging; a
                // plain tap only leaves it selected. Swipes outside the preview scroll
                // the settings page (the preview consumes touches inside its bounds).
                selectedPart = hit
                guideX = Float.NaN
                guideY = Float.NaN
                pendingPart = hit
                editPart = hit
                editDragging = hit != null
                if (hit != null) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    editDownX = event.x
                    editDownY = event.y
                    editBaseDx = home.p.getInt(partKey(hit, FIELD_DX), 0).coerceIn(-600, 600)
                    editBaseDy = home.p.getInt(partKey(hit, FIELD_DY), 0).coerceIn(-600, 600)
                    if (hit == "time") {
                        editBaseDateDx = home.p.getInt(partKey("date", FIELD_DX), 0).coerceIn(-600, 600)
                        editBaseDateDy = home.p.getInt(partKey("date", FIELD_DY), 0).coerceIn(-600, 600)
                    }
                    lastEditDx = editBaseDx
                    lastEditDy = editBaseDy
                    editBaseRect.set(rectFor(hit))
                    editBaseRect.offset(-editBaseDx * w / 1000f, -editBaseDy * h / 1000f)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val part = editPart
                if (editDragging && part != null) {
                    var nx = (editBaseDx + ((event.x - editDownX) / w * 1000f)).roundToInt().coerceIn(-600, 600)
                    var ny = (editBaseDy + ((event.y - editDownY) / h * 1000f)).roundToInt().coerceIn(-600, 600)
                    if (home.p.getBoolean(SNAP_KEY, true)) {
                        val snapped = snapEdit(part, nx, ny, w, h)
                        nx = snapped.first
                        ny = snapped.second
                    } else {
                        guideX = Float.NaN
                        guideY = Float.NaN
                    }
                    if (nx != lastEditDx || ny != lastEditDy) {
                        lastEditDx = nx
                        lastEditDy = ny
                        home.p.edit()
                            .putInt(partKey(part, FIELD_DX), nx)
                            .putInt(partKey(part, FIELD_DY), ny)
                            .apply()
                        onPartMoved?.invoke(part, nx, ny)
                        if (part == "time" && home.p.getBoolean("lockscreen.dateFollow", true)) {
                            val dateNx = (editBaseDateDx + (nx - editBaseDx)).coerceIn(-600, 600)
                            val dateNy = (editBaseDateDy + (ny - editBaseDy)).coerceIn(-600, 600)
                            home.p.edit()
                                .putInt(partKey("date", FIELD_DX), dateNx)
                                .putInt(partKey("date", FIELD_DY), dateNy)
                                .apply()
                            onPartMoved?.invoke("date", dateNx, dateNy)
                        }
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (editDragging) {
                    val part = editPart
                    editDragging = false
                    guideX = Float.NaN
                    guideY = Float.NaN
                    snapAligner.end()
                    if (part != null) onPartMoved?.invoke(part, lastEditDx, lastEditDy)
                    invalidate()
                }
                editPart = null
                pendingPart = null
                return true
            }
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(event)
        if (preview) return false
        if (unlocked) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (animating) {
                    animate().cancel()
                    resetDrag()
                }
                activePointer = event.getPointerId(0)
                dragging = true
                // Raw screen coordinates: the view itself translates under the finger,
                // so local event.y would double-count the movement and lag/run away.
                downY = event.rawY
                lastY = event.rawY
                lastMoveTime = event.eventTime
                rawVy = 0f
                translationY = 0f
                alpha = 1f
                scaleX = 1f
                scaleY = 1f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                val now = event.eventTime
                val dt = now - lastMoveTime
                if (dt > 0) {
                    val instant = (event.rawY - lastY) * 1000f / dt
                    rawVy = rawVy * 0.3f + instant * 0.7f
                    lastMoveTime = now
                    lastY = event.rawY
                }
                // Exact 1:1 follow while sliding up; softly scrub desktop tiles behind the sheet.
                translationY = min(0f, event.rawY - downY)
                if (translationY < 0f) {
                    val progress = (-translationY / height.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                    home.onLockDrag(progress)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val upId = event.getPointerId(event.actionIndex)
                if (upId == activePointer) finishDrag(event, committed = false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                finishDrag(event, committed = null)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                finishDrag(event, committed = false)
                return true
            }
        }
        return true
    }

    private fun finishDrag(event: MotionEvent, committed: Boolean?) {
        if (!dragging) return
        dragging = false
        val dy = event.rawY - downY
        if (event.eventTime - lastMoveTime > 100L) rawVy = 0f
        val commit = when {
            committed != null -> committed
            else -> (-dy > upThreshold()) || (rawVy < -900f && -dy > dp(24))
        }
        activePointer = -1
        if (commit) animateUnlock() else animateBack()
    }
}
