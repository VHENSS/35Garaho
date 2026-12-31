package zes.grh.core.keypad

import zes.grh.R

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowInsets
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsCompat
import zes.grh.core.Localization
import zes.grh.core.theme.FontManager
import kotlin.math.roundToInt

/** Dual-Mode Bottom Softkey Bar engine (Default = APP_CUSTOM; Optional = OEM_NATIVE). */
enum class SoftkeyBarEngine(val id: Int) {
    APP_CUSTOM(0),
    OEM_NATIVE(1);

    companion object {
        fun fromId(id: Int): SoftkeyBarEngine =
            values().firstOrNull { it.id == id } ?: APP_CUSTOM
    }
}

/** Display mode of the launcher-rendered bottom softkey hint bar. */
enum class SoftkeyMode(val id: Int) {
    DUAL(0),    // Left | Center OK | Right
    QUAD(1),    // Left-Top & Left-Bottom | tall Center OK | Right-Top & Right-Bottom (KYF42 style)
    HIDDEN(2);  // Hidden

    companion object {
        fun fromId(id: Int): SoftkeyMode = values().firstOrNull { it.id == id } ?: QUAD
    }
}

enum class SoftkeyDisplayStyle(val id: Int) {
    TEXT_ONLY(0),
    ICON_ONLY(1),
    ICON_AND_TEXT(2);

    companion object {
        fun fromId(id: Int): SoftkeyDisplayStyle = values().firstOrNull { it.id == id } ?: TEXT_ONLY
    }
}

/** Semantic screen contexts driving the dynamic softkey bar labels. */
enum class SoftkeyScene {
    HOME_DEFAULT,
    HOME_SELECTED,
    HOME_STATUS_BAR,
    TILE_MOVE,
    TILE_RESIZE,
    DRAWER_GRID,
    DRAWER_LIST,
    DRAWER_SEARCH,
    SETTINGS,
    EDITOR,
    MUSIC,
    CONTROL_CENTER,
    MENU,
    PREVIEW,
    TWO_LAYER_GROUP1,
    TWO_LAYER_GROUP2
}

data class SoftkeyLabels(
    val leftTop: String = "",
    val leftBottom: String = "",
    val center: String = "",
    val rightTop: String = "",
    val rightBottom: String = ""
)

/** Persistent softkey bar styling & behavior configuration. */
class SoftkeyConfig(private val prefs: SharedPreferences) {
    /** Saved engine; absent -> auto (OEM_NATIVE when the OEM native bottom bar is detected, else APP_CUSTOM). */
    var engine: SoftkeyBarEngine = SoftkeyBarEngine.fromId(prefs.getInt(KEY_ENGINE, SoftkeyBarEngine.APP_CUSTOM.id))
    /** Default ON in APP_CUSTOM mode: hides OEM system nav bar to prevent double-layer stacking. */
    var autoHideSystemNavInCustom: Boolean = prefs.getBoolean(KEY_AUTO_HIDE_SYS_NAV, true)

    var mode: SoftkeyMode = SoftkeyMode.fromId(prefs.getInt(KEY_MODE, SoftkeyMode.QUAD.id))
    var displayStyle: SoftkeyDisplayStyle = SoftkeyDisplayStyle.fromId(prefs.getInt(KEY_STYLE, SoftkeyDisplayStyle.TEXT_ONLY.id))
    var heightDp: Int = prefs.getInt(KEY_HEIGHT_DP, 42).coerceIn(28, 64)
    /** 0 = follow theme surface color. */
    var bgColor: Int = prefs.getInt(KEY_BG_COLOR, 0)
    var bgOpacity: Int = prefs.getInt(KEY_BG_OPACITY, 92).coerceIn(0, 100)
    var fontSizeSp: Int = prefs.getInt(KEY_FONT_SP, 12).coerceIn(9, 18)
    var boldCenter: Boolean = prefs.getBoolean(KEY_BOLD_CENTER, true)
    var dividerWidthDp: Int = prefs.getInt(KEY_DIVIDER_W, 1).coerceIn(0, 3)
    /**
     * Completely hide the bottom bar on the normal Home scenes (default, tile selection,
     * status-bar focus and two-layer prompts). Key input is unaffected; editing flows and
     * every non-Home screen keep their bottom bar.
     */
    var hideOnHomeCompletely: Boolean = prefs.getBoolean(KEY_HIDE_ON_HOME_COMPLETELY, false)

    /**
     * Hide the bottom bar in the untouched Home default state only. It appears as soon as
     * the user enters tile selection, status-bar focus, a two-layer prompt, tile editing
     * or any non-Home screen, and disappears again when Home returns to its default state.
     */
    var hideOnHomeByDefault: Boolean = prefs.getBoolean(KEY_HIDE_ON_HOME_BY_DEFAULT, false)

    /** Re-reads all persisted softkey preferences (e.g. after backup restore, preset or reset). */
    fun reload() {
        engine = SoftkeyBarEngine.fromId(prefs.getInt(KEY_ENGINE, SoftkeyBarEngine.APP_CUSTOM.id))
        autoHideSystemNavInCustom = prefs.getBoolean(KEY_AUTO_HIDE_SYS_NAV, true)
        mode = SoftkeyMode.fromId(prefs.getInt(KEY_MODE, SoftkeyMode.QUAD.id))
        displayStyle = SoftkeyDisplayStyle.fromId(prefs.getInt(KEY_STYLE, SoftkeyDisplayStyle.TEXT_ONLY.id))
        heightDp = prefs.getInt(KEY_HEIGHT_DP, 42).coerceIn(28, 64)
        bgColor = prefs.getInt(KEY_BG_COLOR, 0)
        bgOpacity = prefs.getInt(KEY_BG_OPACITY, 92).coerceIn(0, 100)
        fontSizeSp = prefs.getInt(KEY_FONT_SP, 12).coerceIn(9, 18)
        boldCenter = prefs.getBoolean(KEY_BOLD_CENTER, true)
        dividerWidthDp = prefs.getInt(KEY_DIVIDER_W, 1).coerceIn(0, 3)
        hideOnHomeCompletely = prefs.getBoolean(KEY_HIDE_ON_HOME_COMPLETELY, false)
        hideOnHomeByDefault = prefs.getBoolean(KEY_HIDE_ON_HOME_BY_DEFAULT, false)
    }

    fun save() {
        prefs.edit()
            .putInt(KEY_ENGINE, engine.id)
            .putBoolean(KEY_AUTO_HIDE_SYS_NAV, autoHideSystemNavInCustom)
            .putInt(KEY_MODE, mode.id)
            .putInt(KEY_STYLE, displayStyle.id)
            .putInt(KEY_HEIGHT_DP, heightDp.coerceIn(28, 64))
            .putInt(KEY_BG_COLOR, bgColor)
            .putInt(KEY_BG_OPACITY, bgOpacity.coerceIn(0, 100))
            .putInt(KEY_FONT_SP, fontSizeSp.coerceIn(9, 18))
            .putBoolean(KEY_BOLD_CENTER, boldCenter)
            .putInt(KEY_DIVIDER_W, dividerWidthDp.coerceIn(0, 3))
            .putBoolean(KEY_HIDE_ON_HOME_COMPLETELY, hideOnHomeCompletely)
            .putBoolean(KEY_HIDE_ON_HOME_BY_DEFAULT, hideOnHomeByDefault)
            .apply()
    }

    companion object {
        const val KEY_ENGINE = "softkey.engine"
        const val KEY_AUTO_HIDE_SYS_NAV = "softkey.autoHideSysNav"
        const val KEY_MODE = "softkey.mode"
        /** Historical pref key, kept so existing backups and upgrades keep their setting. */
        const val KEY_HIDE_ON_HOME_BY_DEFAULT = "softkey.autoHideIdle"
        const val KEY_STYLE = "softkey.style"
        const val KEY_HEIGHT_DP = "softkey.heightDp"
        const val KEY_BG_COLOR = "softkey.bgColor"
        const val KEY_BG_OPACITY = "softkey.bgOpacity"
        const val KEY_FONT_SP = "softkey.fontSp"
        const val KEY_BOLD_CENTER = "softkey.boldCenter"
        const val KEY_DIVIDER_W = "softkey.dividerW"
        /** Historical pref key, kept so existing backups and upgrades keep their setting. */
        const val KEY_HIDE_ON_HOME_COMPLETELY = "softkey.hideInDefault"
    }
}

/**
 * Pure-JVM visibility policy for Home's bottom softkey bar (both APP_CUSTOM and OEM_NATIVE).
 *
 * Two independent switches:
 *  - [SoftkeyConfig.hideOnHomeByDefault]: hide only the untouched Home default state. Arrow-key
 *    selection, status-bar focus, two-layer prompts, tile editing, menus and every non-Home
 *    screen show the bar again.
 *  - [SoftkeyConfig.hideOnHomeCompletely]: hide all normal Home interaction scenes (default,
 *    selection, status-bar focus and two-layer prompts). Only editing flows and non-Home
 *    screens (drawer, Control Center, Settings, editors, menus) show the bar.
 *
 * Hiding only changes drawing/visibility; physical keys and softkeys still dispatch normally.
 */
object HomeBottomBarPolicy {
    private val NORMAL_HOME_SCENES = setOf(
        SoftkeyScene.HOME_DEFAULT,
        SoftkeyScene.HOME_SELECTED,
        SoftkeyScene.HOME_STATUS_BAR
    )
    private val COMPLETE_HIDE_SCENES = NORMAL_HOME_SCENES + setOf(
        SoftkeyScene.TWO_LAYER_GROUP1,
        SoftkeyScene.TWO_LAYER_GROUP2
    )

    /** True when Home's own bottom bar must stay hidden for [scene]. */
    fun shouldHideOnHome(
        scene: SoftkeyScene,
        hideByDefault: Boolean,
        hideCompletely: Boolean
    ): Boolean =
        (hideCompletely && scene in COMPLETE_HIDE_SCENES) ||
            (hideByDefault && scene == SoftkeyScene.HOME_DEFAULT)

    /**
     * Pure-JVM decision used by `Home.applyBarsTo` and the coordinator for both engines.
     * `overlayOrLockActive` lets a covering screen (drawer, editor dialog, preview, lock)
     * own the bottom bar instead of Home's home-screen policy.
     */
    fun isHomeBarHidden(
        mode: SoftkeyMode,
        hideByDefault: Boolean,
        hideCompletely: Boolean,
        scene: SoftkeyScene,
        overlayOrLockActive: Boolean
    ): Boolean {
        if (overlayOrLockActive) return false
        if (mode == SoftkeyMode.HIDDEN) return true
        return shouldHideOnHome(scene, hideByDefault, hideCompletely)
    }
}

/**
 * Dynamic launcher-rendered bottom softkey bar, restyled to a restrained Material Design 2
 * surface (see [SoftkeyBarMd2]): surface-continuous fill, optional 0.5dp hairline, 13–14sp
 * Medium single-line labels, no pills / borders / pipes / gradients / shadows.
 *
 * Every labelled slot is touch-clickable and reports through [onSlotClick] using the exact
 * same logical key ([SoftkeySlotPolicy.logicalKey]) as its physical softkey counterpart.
 * The view still keeps the Home viewport stable when hidden (reserved height), and accepts
 * an optional navigation-bar inset so labels clear the system nav bar on edge-to-edge windows.
 */
class SoftkeyBarView(context: Context, private val prefs: SharedPreferences) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val divPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val statePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val centerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val cuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    var config = SoftkeyConfig(prefs)
    var hostWindow: Window? = null
    var scene: SoftkeyScene = SoftkeyScene.HOME_DEFAULT
        private set
    var labels: SoftkeyLabels = SoftkeyLabels()
        private set

    /**
     * Optional 11sp key cues (5 entries in [SoftkeySlot.barIndex] order), populated only for
     * non-touch remapped keys. Empty entries draw nothing, so the default bar stays clean.
     */
    var keyCues: Array<String>? = null
        set(value) { field = value; invalidate() }

    /** Slot click listener wired by the coordinator to the shared key dispatcher. */
    var onSlotClick: ((SoftkeySlot) -> Unit)? = null
        set(value) {
            field = value
            isClickable = value != null
        }

    /** Invoked when the effective navigation-bar inset changes, so the Home inset can follow. */
    var onNavInsetChanged: (() -> Unit)? = null

    /** True while Home's touch gestures own the bottom strip (bar is hidden on Home only). */
    var suppressedByHomeGestures: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
            invalidate()
        }

    /** True when the host internal dialog uses Follow-Home translucent blurred backdrop. */
    var translucentBackdrop: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private var navInsetBottomPx: Int = 0
    private var rawNavInsetBottomPx: Int = 0
    private var pressedSlot: SoftkeySlot? = null
    private var autoKeyCues: Array<String>? = null

    private var themeSurface: Int = 0xFF1A1E24.toInt()
    private var themeInk: Int = 0xFFFFFFFF.toInt()
    private var feedbackPulseSlot: Int = -1
    private val clearFeedback = Runnable { feedbackPulseSlot = -1; invalidate() }

    init {
        isLongClickable = false
    }

    /** True when OEM_NATIVE mode is active and supported on this device. */
    fun isOemNativeActive(): Boolean =
        OemSoftkeyBridge.effectiveEngine(context, config, hostWindow) == SoftkeyBarEngine.OEM_NATIVE

    /** True when the system nav bar is intentionally visible alongside the app-drawn bar. */
    private fun navBarVisibleByPolicy(): Boolean =
        !config.autoHideSystemNavInCustom && !prefs.getBoolean("nav", true)

    /** Reserved height in px (0 in OEM_NATIVE / HIDDEN / gesture-suppressed mode). */
    fun reservedHeightPx(): Int {
        if (isOemNativeActive()) return 0
        if (config.mode == SoftkeyMode.HIDDEN || suppressedByHomeGestures) return 0
        val m = SoftkeyBarMd2.metrics(config)
        return (m.heightDp * density).roundToInt() + navInsetBottomPx
    }

    fun applyTheme(surface: Int, ink: Int, accent: Int) {
        themeSurface = surface
        themeInk = ink
        invalidate()
    }

    fun reloadConfig() {
        config = SoftkeyConfig(prefs)
        autoKeyCues = null
        updateNavInset(rawNavInsetBottomPx)
        updateScene(scene, labels)
        requestLayout()
        invalidate()
    }

    fun updateScene(nextScene: SoftkeyScene, nextLabels: SoftkeyLabels) {
        scene = nextScene
        labels = nextLabels
        val hiddenOnHome = HomeBottomBarPolicy.shouldHideOnHome(
            nextScene, config.hideOnHomeByDefault, config.hideOnHomeCompletely
        )
        if (isOemNativeActive()) {
            visibility = GONE
            if (config.mode == SoftkeyMode.HIDDEN || hiddenOnHome) {
                OemSoftkeyBridge.hideSystemGuide(context, hostWindow)
                return
            }
            val pushed = OemSoftkeyBridge.pushLabels(context, hostWindow, nextScene, nextLabels)
            if (pushed) return
            // Runtime reflection failure fallback -> cleanly show APP_CUSTOM bar without crashing
        }
        val hiddenNow = config.mode == SoftkeyMode.HIDDEN || hiddenOnHome
        visibility = when {
            config.mode == SoftkeyMode.HIDDEN -> GONE
            suppressedByHomeGestures -> GONE
            hiddenNow -> INVISIBLE
            else -> VISIBLE
        }
        invalidate()
    }

    /** Brief visual press feedback on softkey/OK confirmation (slot: 0=LT,1=LB,2=C,3=RT,4=RB). */
    fun pulse(slot: Int, animated: Boolean = true) {
        if (!animated || visibility != VISIBLE) return
        removeCallbacks(clearFeedback)
        feedbackPulseSlot = slot
        invalidate()
        postDelayed(clearFeedback, 110L)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = reservedHeightPx()
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec))
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val nav = WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        updateNavInset(nav)
        return super.onApplyWindowInsets(insets)
    }

    private fun updateNavInset(rawBottomPx: Int) {
        rawNavInsetBottomPx = rawBottomPx.coerceAtLeast(0)
        val effective = if (navBarVisibleByPolicy()) rawNavInsetBottomPx else 0
        if (effective == navInsetBottomPx) return
        navInsetBottomPx = effective
        requestLayout()
        invalidate()
        onNavInsetChanged?.invoke()
    }

    // ------------------------------------------------------------------ touch slots

    /** Content area excluding the navigation-bar inset. */
    private fun contentHeight(): Float = (height - navInsetBottomPx).coerceAtLeast(0).toFloat()

    private fun slotAtPoint(x: Float, y: Float): SoftkeySlot? {
        val h = contentHeight()
        if (h <= 0f || y < 0f || y > h) return null
        return SoftkeySlotPolicy.hit(
            mode = config.mode,
            labels = labels,
            x = x,
            y = y,
            width = width.toFloat(),
            height = h,
            fullWidthCenter = scene == SoftkeyScene.TWO_LAYER_GROUP1 || scene == SoftkeyScene.TWO_LAYER_GROUP2
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (visibility != VISIBLE || suppressedByHomeGestures) return false
        if (config.mode == SoftkeyMode.HIDDEN || width <= 0 || height <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only a bar wired to a dispatcher consumes touches. Dialog-owned bars that
                // were not wired keep their historical pass-through behaviour instead of
                // swallowing a tap on a slot that has no action.
                if (onSlotClick == null) return false
                val slot = slotAtPoint(event.x, event.y)
                pressedSlot = slot
                if (slot == null) return false
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val current = pressedSlot ?: return false
                val slot = slotAtPoint(event.x, event.y)
                if (slot != current) {
                    pressedSlot = slot
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val downSlot = pressedSlot
                val upSlot = slotAtPoint(event.x, event.y)
                pressedSlot = null
                invalidate()
                if (downSlot != null && downSlot == upSlot) {
                    performClick()
                    onSlotClick?.invoke(downSlot)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (pressedSlot == null) return false
                pressedSlot = null
                invalidate()
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(clearFeedback)
        pressedSlot = null
        super.onDetachedFromWindow()
    }

    // ------------------------------------------------------------------ drawing

    private fun inkColor(slot: SoftkeySlot, pressed: Boolean): Int =
        ColorUtils.setAlphaComponent(themeInk, SoftkeyBarMd2.inkAlpha(slot, pressed))

    private fun slotPressed(slot: SoftkeySlot): Boolean =
        pressedSlot == slot || feedbackPulseSlot == slot.barIndex

    private fun drawStateLayer(c: Canvas, slot: SoftkeySlot, l: Float, t: Float, r: Float, b: Float) {
        if (!slotPressed(slot)) return
        statePaint.style = Paint.Style.FILL
        statePaint.color = ColorUtils.setAlphaComponent(themeInk, (SoftkeyBarMd2.PRESSED_LAYER_ALPHA * 255f).roundToInt())
        c.drawRect(l, t, r, b, statePaint)
    }

    private fun cueAt(slot: SoftkeySlot): String {
        val cues = keyCues ?: autoKeyCues ?: buildAutoKeyCues().also { autoKeyCues = it }
        return cues.getOrNull(slot.barIndex)?.trim().orEmpty()
    }

    /**
     * Dialog-owned bars get the same 11sp remap cues automatically: only logical keys with a
     * learned (non-default) physical binding show a cue, so the default bar stays clean.
     */
    private fun buildAutoKeyCues(): Array<String> {
        val cfg = KeyConfig(prefs)
        val cues = Array(5) { "" }
        fun cue(logical: GarahoKey): String {
            val binding = cfg.learnedBindingFor(logical) ?: return ""
            if (binding.isEmpty) return ""
            return if (binding.keyCode > 0) {
                android.view.KeyEvent.keyCodeToString(binding.keyCode).removePrefix("KEYCODE_").take(8)
            } else {
                "SC${binding.scanCode}"
            }
        }
        cues[0] = cue(GarahoKey.SOFT_LEFT_TOP)
        cues[1] = cue(GarahoKey.SOFT_LEFT_BOTTOM)
        cues[3] = cue(GarahoKey.SOFT_RIGHT_TOP)
        cues[4] = cue(GarahoKey.SOFT_RIGHT_BOTTOM)
        return cues
    }

    /**
     * Draws one slot label + optional 11sp key cue on a single baseline. The label is
     * ellipsized to fit and stays single-line; no parentheses or pill backgrounds.
     */
    private fun drawSlot(
        c: Canvas,
        slot: SoftkeySlot,
        raw: String,
        l: Float,
        t: Float,
        r: Float,
        b: Float
    ) {
        drawStateLayer(c, slot, l, t, r, b)
        if (raw.isEmpty()) return
        val pressed = slotPressed(slot)
        val paint = if (slot == SoftkeySlot.CENTER) centerPaint else labelPaint
        paint.typeface = mediumTypeface
        paint.textSize = SoftkeyBarMd2.metrics(config).fontSp * scaledDensity
        paint.color = inkColor(slot, pressed)
        paint.textAlign = Paint.Align.LEFT

        val cue = if (slot == SoftkeySlot.CENTER) "" else cueAt(slot)
        cuePaint.typeface = mediumTypeface
        cuePaint.textSize = SoftkeyBarMd2.KEY_CUE_SP * scaledDensity
        cuePaint.color = ColorUtils.setAlphaComponent(themeInk, (SoftkeyBarMd2.KEY_CUE_INK_ALPHA * 255f).roundToInt())
        cuePaint.textAlign = Paint.Align.LEFT

        val pad = SoftkeyBarMd2.LABEL_SIDE_PAD_DP * density
        val gap = 3f * density
        val avail = (r - l - 2f * pad).coerceAtLeast(1f)
        val cueW = if (cue.isNotEmpty()) cuePaint.measureText(cue) else 0f
        val labelAvail = (avail - cueW - if (cue.isNotEmpty()) gap else 0f).coerceAtLeast(1f)
        val shown = if (paint.measureText(raw) <= labelAvail) raw
        else TextUtils.ellipsize(raw, paint, labelAvail, TextUtils.TruncateAt.END).toString()
        val labelW = paint.measureText(shown)
        val totalW = labelW + if (cue.isNotEmpty()) gap + cueW else 0f
        var x = (l + r) * 0.5f - totalW * 0.5f
        val baseline = (t + b) * 0.5f - (paint.ascent() + paint.descent()) * 0.5f
        c.drawText(shown, x, baseline, paint)
        if (cue.isNotEmpty()) {
            x += labelW + gap
            c.drawText(cue, x, baseline, cuePaint)
        }
    }

    private val mediumTypeface: Typeface
        get() {
            val base = FontManager.current ?: Typeface.DEFAULT
            return if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, 500, false)
            else Typeface.create(base, Typeface.NORMAL)
        }

    override fun onDraw(c: Canvas) {
        if (config.mode == SoftkeyMode.HIDDEN || width <= 0 || height <= 0) return
        if (suppressedByHomeGestures) return
        if (HomeBottomBarPolicy.shouldHideOnHome(
                scene, config.hideOnHomeByDefault, config.hideOnHomeCompletely
            )
        ) return

        // Softkey labels are drawn by hand: pin the regional text locale on each TextPaint so
        // TW/HK/MO get the matching Han glyph forms on every screen and dialog.
        val textLocale = Localization.textLocale(context)
        Localization.applyTextLocale(labelPaint, textLocale)
        Localization.applyTextLocale(centerPaint, textLocale)
        Localization.applyTextLocale(cuePaint, textLocale)

        val w = width.toFloat()
        val h = height.toFloat()
        val contentBottom = contentHeight()
        if (contentBottom <= 0f) return
        val m = SoftkeyBarMd2.metrics(config)
        val baseBg = if (config.bgColor != 0) config.bgColor else themeSurface

        // Surface-continuous fill (92–96% of the current theme surface), no gradient/shadow.
        // In Follow-Home blurred backdrop mode, stay transparent so the blurred wallpaper flows seamlessly.
        if (!translucentBackdrop) {
            bgPaint.style = Paint.Style.FILL
            bgPaint.color = SoftkeyBarMd2.surfaceArgb(baseBg, m.bgOpacity)
            c.drawRect(0f, 0f, w, h, bgPaint)
        }

        // Optional single hairline: at most 0.5dp at 7% ink. Never a thick divider.
        val hairlinePx = m.hairlineDp * density
        if (hairlinePx > 0f) {
            divPaint.style = Paint.Style.FILL
            divPaint.color = ColorUtils.setAlphaComponent(
                themeInk, (m.hairlineAlpha * 255f).roundToInt().coerceIn(0, 255)
            )
            c.drawRect(0f, 0f, w, hairlinePx, divPaint)
        }

        // Two-layer shortcut prompt: flat full-width single line, no accent fill.
        if (scene == SoftkeyScene.TWO_LAYER_GROUP1 || scene == SoftkeyScene.TWO_LAYER_GROUP2) {
            drawSlot(c, SoftkeySlot.CENTER, labels.center, 0f, 0f, w, contentBottom)
            return
        }

        val sideW = w * 0.34f
        val centerL = sideW
        val centerR = w - sideW
        val midY = contentBottom * 0.5f

        if (config.mode == SoftkeyMode.QUAD) {
            drawSlot(c, SoftkeySlot.LEFT_TOP, labels.leftTop, 0f, 0f, centerL, midY)
            drawSlot(c, SoftkeySlot.LEFT_BOTTOM, labels.leftBottom, 0f, midY, centerL, contentBottom)
            drawSlot(c, SoftkeySlot.CENTER, labels.center, centerL, 0f, centerR, contentBottom)
            drawSlot(c, SoftkeySlot.RIGHT_TOP, labels.rightTop, centerR, 0f, w, midY)
            drawSlot(c, SoftkeySlot.RIGHT_BOTTOM, labels.rightBottom, centerR, midY, w, contentBottom)
        } else {
            // DUAL shows the bottom-side label when present, mirroring the physical mapping.
            val left = if (labels.leftBottom.isNotEmpty()) labels.leftBottom else labels.leftTop
            val right = if (labels.rightBottom.isNotEmpty()) labels.rightBottom else labels.rightTop
            val leftSlot = if (labels.leftBottom.isNotEmpty()) SoftkeySlot.LEFT_BOTTOM else SoftkeySlot.LEFT_TOP
            val rightSlot = if (labels.rightBottom.isNotEmpty()) SoftkeySlot.RIGHT_BOTTOM else SoftkeySlot.RIGHT_TOP
            drawSlot(c, leftSlot, left, 0f, 0f, centerL, contentBottom)
            drawSlot(c, SoftkeySlot.CENTER, labels.center, centerL, 0f, centerR, contentBottom)
            drawSlot(c, rightSlot, right, centerR, 0f, w, contentBottom)
        }
    }

    companion object {
        /** Localized default softkey labels per scene (idiomatic Japanese Garaho terms for ja). */
        fun defaultLabels(context: Context, scene: SoftkeyScene, keyConfig: KeyConfig? = null): SoftkeyLabels {
            return when (scene) {
                SoftkeyScene.HOME_DEFAULT -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_021),
                    leftBottom = context.getString(R.string.gui_s_012),
                    center = context.getString(R.string.gui_s_003),
                    rightTop = context.getString(R.string.gui_s_009),
                    rightBottom = context.getString(R.string.gui_s_035)
                )
                SoftkeyScene.HOME_SELECTED -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_020),
                    leftBottom = context.getString(R.string.gui_s_018),
                    center = context.getString(R.string.gui_s_024),
                    rightTop = context.getString(R.string.gui_s_012),
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.HOME_STATUS_BAR -> SoftkeyLabels(
                    leftTop = "",
                    leftBottom = context.getString(R.string.gui_s_010),
                    center = context.getString(R.string.gui_s_022),
                    rightTop = "",
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.TILE_MOVE -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_031),
                    leftBottom = context.getString(R.string.gui_s_016),
                    center = context.getString(R.string.gui_s_026),
                    rightTop = context.getString(R.string.gui_s_042),
                    rightBottom = context.getString(R.string.gui_s_006)
                )
                SoftkeyScene.TILE_RESIZE -> SoftkeyLabels(
                    leftTop = "",
                    leftBottom = context.getString(R.string.gui_s_020),
                    center = context.getString(R.string.gui_s_032),
                    rightTop = "",
                    rightBottom = context.getString(R.string.gui_s_006)
                )
                SoftkeyScene.DRAWER_GRID -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_017),
                    leftBottom = context.getString(R.string.gui_s_038),
                    center = context.getString(R.string.gui_s_024),
                    rightTop = context.getString(R.string.gui_s_033),
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.DRAWER_LIST -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_015),
                    leftBottom = context.getString(R.string.gui_s_038),
                    center = context.getString(R.string.gui_s_024),
                    rightTop = context.getString(R.string.gui_s_033),
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.DRAWER_SEARCH -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_001),
                    leftBottom = context.getString(R.string.gui_s_000),
                    center = context.getString(R.string.gui_s_024),
                    rightTop = context.getString(R.string.gui_s_008),
                    rightBottom = context.getString(R.string.gui_s_011)
                )
                SoftkeyScene.SETTINGS -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_013),
                    leftBottom = context.getString(R.string.gui_s_029),
                    center = context.getString(R.string.gui_s_034),
                    rightTop = context.getString(R.string.gui_s_032),
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.EDITOR -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_025),
                    leftBottom = context.getString(R.string.gui_s_002),
                    center = context.getString(R.string.gui_s_014),
                    rightTop = context.getString(R.string.gui_s_032),
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.MUSIC -> SoftkeyLabels(
                    leftTop = "",
                    leftBottom = context.getString(R.string.gui_s_028),
                    center = context.getString(R.string.gui_s_027),
                    rightTop = "",
                    rightBottom = context.getString(R.string.gui_s_019)
                )
                SoftkeyScene.CONTROL_CENTER -> SoftkeyLabels(
                    leftTop = "",
                    leftBottom = context.getString(R.string.gui_s_040),
                    center = context.getString(R.string.gui_s_041),
                    rightTop = "",
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.MENU -> SoftkeyLabels(
                    leftTop = "",
                    leftBottom = "",
                    center = context.getString(R.string.gui_s_023),
                    rightTop = "",
                    rightBottom = context.getString(R.string.gui_s_004)
                )
                SoftkeyScene.PREVIEW -> SoftkeyLabels(
                    leftTop = context.getString(R.string.gui_s_039),
                    leftBottom = context.getString(R.string.gui_s_005),
                    center = context.getString(R.string.gui_s_032),
                    rightTop = context.getString(R.string.gui_s_030),
                    rightBottom = context.getString(R.string.gui_s_007)
                )
                SoftkeyScene.TWO_LAYER_GROUP1 -> SoftkeyLabels(
                    center = context.getString(R.string.gui_s_036)
                )
                SoftkeyScene.TWO_LAYER_GROUP2 -> SoftkeyLabels(
                    center = context.getString(R.string.gui_s_037)
                )
            }
        }
    }
}
