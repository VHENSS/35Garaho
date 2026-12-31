package zes.grh.core.theme

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import kotlin.math.roundToInt

/**
 * Shared restrained-MD2 colour/typography tokens for the keypad-first Theme and Icon screens.
 *
 * Resolves live through [InternalBackdropPolicy.resolveTokens] so Solid Light (`#FFFFFF`),
 * Solid Dark (`#121212`), and Follow Home Background (blurred backdrop + Black/White text
 * polarity + matching native status-bar inversion) stay 100% consistent with Settings and
 * Control Center.
 */
internal class KeypadVisualStyle(
    val activity: Activity,
    val prefs: SharedPreferences,
    surfaceFallback: Int,
    inkFallback: Int,
    accentFallback: Int
) {
    private val systemNight: Boolean =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    val tokens: InternalBackdropPolicy.Tokens = InternalBackdropPolicy.resolveTokens(prefs, systemNight)
    val surface: Int = tokens.surface
    val ink: Int = tokens.ink
    val accent: Int = tokens.accent
    val followHome: Boolean = tokens.followHome
    val dark: Boolean = tokens.dark
    val density: Float = activity.resources.displayMetrics.density
    fun dp(n: Int): Int = (n * density).roundToInt()
    val palette: DialogFocusPalette = DialogFocus.palette(surface, accent, ink, dark)
    val accentText: Int = DialogFocus.ensureContrast(accent, surface, 4.5)
    val secondary: Int = tokens.secondaryInk
    val focusCorner: Float = minOf(DialogCorners.radiusPx(prefs, density), dp(44) * 0.5f)
}

/**
 * Zero-allocation restrained MD2 slim slider track (`2dp` inactive track, `3.5dp` active
 * [UiAccent] track, `12dp` thumb + subtle translucent focus halo when the row is focused).
 */
internal class Md2RowSlider(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackRect = RectF()
    private val activeRect = RectF()

    var fraction: Float = 0f
        set(value) {
            val next = value.coerceIn(0f, 1f)
            if (next != field) {
                field = next
                invalidate()
            }
        }

    var focusedRow: Boolean = false
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    var trackColor: Int = 0
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    var activeColor: Int = 0
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    var haloColor: Int = 0
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val thumbR = 6f * density
        val haloR = 10.5f * density
        val inset = haloR
        val trackLeft = inset
        val trackRight = (w - inset).coerceAtLeast(trackLeft + 1f)
        val cy = h * 0.5f
        val inactiveHalf = 1f * density
        val activeHalf = 1.75f * density

        trackRect.set(trackLeft, cy - inactiveHalf, trackRight, cy + inactiveHalf)
        trackPaint.color = trackColor
        canvas.drawRoundRect(trackRect, inactiveHalf, inactiveHalf, trackPaint)

        val thumbX = trackLeft + (trackRight - trackLeft) * fraction
        if (thumbX > trackLeft) {
            activeRect.set(trackLeft, cy - activeHalf, thumbX, cy + activeHalf)
            activePaint.color = activeColor
            canvas.drawRoundRect(activeRect, activeHalf, activeHalf, activePaint)
        }
        if (focusedRow && haloColor != 0) {
            haloPaint.color = haloColor
            canvas.drawCircle(thumbX, cy, haloR, haloPaint)
        }
        thumbPaint.color = activeColor
        canvas.drawCircle(thumbX, cy, thumbR, thumbPaint)
    }
}

/**
 * One vertical single-column restrained-MD2 keypad list used by both visual editors.
 *
 * Rows are either non-selectable section headings (separated by generous `20dp` whitespace,
 * zero divider lines) or selectable focus rows aligned on the `16dp` optical left axis.
 * Focus uses [DialogFocus.applyRow] (`Md2FocusBarDrawable` — subtle `8%–13%` tonal wash +
 * `2.5dp` left accent bar, zero outline capsule). Numeric rows carry an inline zero-allocation
 * [Md2RowSlider] and right-aligned tabular numerals (`tnum`).
 */
internal class KeypadVisualRowList(
    private val style: KeypadVisualStyle,
    private val scroll: ScrollView,
    private val onActivate: (String) -> Unit = {}
) {
    class Row(
        val id: String,
        val title: String,
        val value: String = "",
        val detail: String = "",
        val section: Boolean = false,
        val swatch: Int? = null,
        val chevron: Boolean = false,
        val sliderFraction: Float? = null,
        val onStep: ((direction: Int, repeatCount: Int) -> Unit)? = null,
        val onOk: (() -> Unit)? = null
    )

    private class Holder(
        val row: Row,
        val root: LinearLayout,
        val title: TextView,
        val value: TextView,
        val detail: TextView,
        val slider: Md2RowSlider?
    )

    val box: LinearLayout = LinearLayout(style.activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, style.dp(2), 0, style.dp(18))
        DialogFocus.blockDescendantFocus(this)
    }

    private var rows: List<Row> = emptyList()
    private var selectable: List<Row> = emptyList()
    private val holders = ArrayList<Holder>()
    private var focused = 0
    var selectedId: String? = null
        private set

    init {
        scroll.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    val selectedRow: Row? get() = selectable.getOrNull(focused)
    val selectableCount: Int get() = selectable.size
    val selectedPosition: Int get() = if (selectable.isEmpty()) -1 else focused

    fun setRows(newRows: List<Row>, keepId: String?) {
        rows = newRows
        selectable = newRows.filter { !it.section }
        if (selectable.isEmpty()) {
            focused = 0
            selectedId = null
            render()
            return
        }
        val byId = if (keepId != null) selectable.indexOfFirst { it.id == keepId } else -1
        focused = if (byId >= 0) byId else focused.coerceIn(0, selectable.lastIndex)
        selectedId = selectable[focused].id
        render()
        scrollToSelection(false)
    }

    /** Moves the focus with wrap-around; returns true when the selection changed. */
    fun moveBy(delta: Int): Boolean {
        if (selectable.isEmpty()) return false
        focused = VisualKeypadModel.moveSelection(focused, delta, selectable.size)
        selectedId = selectable[focused].id
        highlight()
        scrollToSelection(true)
        return true
    }

    fun step(direction: Int, repeatCount: Int): Boolean {
        val row = selectable.getOrNull(focused) ?: return false
        val callback = row.onStep ?: return false
        callback(direction, repeatCount)
        return true
    }

    fun activate(): Boolean {
        val row = selectable.getOrNull(focused) ?: return false
        val callback = row.onOk ?: return false
        callback()
        return true
    }

    private fun selectIndex(index: Int) {
        if (index !in selectable.indices) return
        focused = index
        selectedId = selectable[focused].id
        highlight()
    }

    private fun render() {
        box.removeAllViews()
        holders.clear()
        var selectableIndex = -1
        for (row in rows) {
            if (row.section) {
                val header = TextView(style.activity).apply {
                    text = row.title
                    UiTypography.styleSection(this, style.accentText)
                    setPadding(style.dp(16), style.dp(20), style.dp(16), style.dp(6))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
                DialogFocus.stripNativeFocus(header)
                box.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                continue
            }
            selectableIndex++
            val index = selectableIndex
            val hasSlider = row.sliderFraction != null
            val root = LinearLayout(style.activity).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = style.dp(if (hasSlider) 56 else 48)
                setPadding(style.dp(16), style.dp(if (hasSlider) 8 else 10), style.dp(16), style.dp(if (hasSlider) 6 else 10))
                setOnClickListener {
                    selectIndex(index)
                    onActivate(selectable.getOrNull(index)?.id.orEmpty())
                }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }

            val topLine = LinearLayout(style.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                DialogFocus.stripNativeFocus(this)
            }
            row.swatch?.let { color ->
                val swatch = View(style.activity).apply {
                    background = GradientDrawable().apply {
                        setColor(color)
                        cornerRadius = style.dp(4).toFloat()
                        setStroke(style.dp(1).coerceAtLeast(1), ColorUtils.setAlphaComponent(style.ink, 64))
                    }
                    DialogFocus.stripNativeFocus(this)
                }
                topLine.addView(swatch, LinearLayout.LayoutParams(style.dp(18), style.dp(18)).apply {
                    marginEnd = style.dp(10)
                })
            }
            val textColumn = LinearLayout(style.activity).apply {
                orientation = LinearLayout.VERTICAL
                DialogFocus.stripNativeFocus(this)
            }
            val title = TextView(style.activity).apply {
                text = row.title
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                setTextColor(style.ink)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                DialogFocus.stripNativeFocus(this)
            }
            textColumn.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val detail = TextView(style.activity).apply {
                text = row.detail
                textSize = UiTypography.CAPTION_SP
                typeface = FontManager.current
                setTextColor(style.secondary)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, 1.05f)
                visibility = if (row.detail.isEmpty()) View.GONE else View.VISIBLE
                DialogFocus.stripNativeFocus(this)
            }
            textColumn.addView(detail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(2)
            })
            topLine.addView(textColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val value = TextView(style.activity).apply {
                text = row.value
                textSize = UiTypography.VALUE_SP
                typeface = FontManager.current
                UiTypography.tabular(this)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setTextColor(style.secondary)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(style.dp(10), 0, 0, 0)
                visibility = if (row.value.isEmpty()) View.GONE else View.VISIBLE
                DialogFocus.stripNativeFocus(this)
            }
            topLine.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            root.addView(topLine, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            val slider: Md2RowSlider? = row.sliderFraction?.let { frac ->
                Md2RowSlider(style.activity).apply {
                    fraction = frac
                    DialogFocus.stripNativeFocus(this)
                }.also { s ->
                    root.addView(s, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(22)).apply {
                        topMargin = style.dp(2)
                    })
                }
            }

            box.addView(root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            holders.add(Holder(row, root, title, value, detail, slider))
        }
        highlight()
    }

    private fun highlight() {
        val trackInactive = when {
            style.followHome -> ColorUtils.setAlphaComponent(style.ink, 68)
            style.dark -> 0xFF3A3D42.toInt()
            else -> 0xFFDADCE0.toInt()
        }
        val haloTone = ColorUtils.setAlphaComponent(style.accent, if (style.dark) 56 else 36)
        for ((index, holder) in holders.withIndex()) {
            val isFocused = index == focused
            DialogFocus.applyRow(holder.root, isFocused, style.palette, 0f, style.density)
            holder.title.setTextColor(style.ink)
            holder.value.setTextColor(if (isFocused) style.accentText else style.secondary)
            holder.detail.setTextColor(style.secondary)
            holder.slider?.let { s ->
                s.focusedRow = isFocused
                s.trackColor = trackInactive
                s.activeColor = style.accent
                s.haloColor = haloTone
            }
        }
    }

    private fun topInBox(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== box) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToSelection(smooth: Boolean) {
        val target = holders.getOrNull(focused)?.root ?: return
        scroll.post {
            val viewport = scroll.height
            if (viewport <= 0 || target.parent == null) return@post
            val top = topInBox(target)
            val bottom = top + target.height
            val current = scroll.scrollY
            val destination = when {
                top < current + style.dp(2) -> (top - style.dp(4)).coerceAtLeast(0)
                bottom > current + viewport - style.dp(2) -> (bottom - viewport + style.dp(6)).coerceAtLeast(0)
                else -> -1
            }
            if (destination >= 0) {
                if (smooth) scroll.smoothScrollTo(0, destination) else scroll.scrollTo(0, destination)
            }
        }
    }
}

/**
 * Shared full-screen restrained-MD2 keypad scaffold for the Theme and Icon editors.
 *
 * Layout: clean `22sp` neutral title on the `16dp` optical left axis (no counter pills,
 * no tutorial hint walls, no dividers), optional borderless live preview, scrolling
 * single-column row list with [DialogFocus.Md2FocusBarDrawable] and [Md2RowSlider], and
 * the unified [SoftkeyBarView]. Wired to [InternalBackdropPolicy] + `SystemBarsHelper`
 * (via [KeypadDialog.configureFullscreenWindow]) and `0ms` [PanelMotion.applyInstant].
 */
internal abstract class KeypadVisualEditorScreen(
    protected val activity: Activity,
    protected val keyConfig: KeyConfig,
    protected val prefs: SharedPreferences,
    surfaceArg: Int,
    inkArg: Int,
    accentArg: Int
) {
    protected val style = KeypadVisualStyle(activity, prefs, surfaceArg, inkArg, accentArg)
    protected val surface: Int get() = style.surface
    protected val ink: Int get() = style.ink
    protected val accent: Int get() = style.accent
    protected fun dp(n: Int): Int = style.dp(n)
    protected val home: Home? get() = activity as? Home

    protected val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            handleBack()
        }
    }

    protected lateinit var root: LinearLayout
    protected lateinit var titleView: TextView
    protected lateinit var scrollView: ScrollView
    protected lateinit var rows: KeypadVisualRowList
    protected lateinit var softBar: SoftkeyBarView

    private var ready = false
    private var listenerInstalled = false
    private var windowFeatureRequested = false

    // ---- subclass hooks -------------------------------------------------------------

    /** Static screen title, e.g. "Icons & labels". */
    protected abstract fun pageTitle(): String

    /** Legacy hook kept optional; restrained MD2 headers do not show tutorial walls. */
    protected open fun pageHint(): String = ""

    /** Full row list; rebuilt after every accepted change. */
    protected abstract fun pageRows(): List<KeypadVisualRowList.Row>

    /** Softkey labels for the main page (also pushed to OEM native softkeys). */
    protected abstract fun pageSoftkeys(): SoftkeyLabels

    /** Optional borderless live preview pinned above the scrolling list. */
    protected open fun buildAboveList(): View? = null

    /** Height in dp for the optional pinned preview stage. */
    protected open fun aboveListHeightDp(): Int = 104

    /** Digit keys on the main page (unused by default). */
    protected open fun handleDigit(digit: Int): Boolean = false

    /** Physical softkeys on the main page. */
    protected open fun handleSoftkey(key: GarahoKey): Boolean = false

    /** Called after the rows/header/softkeys were refreshed (icon preview refresh). */
    protected open fun onAfterRefresh() {}

    /** Called once after the dialog is shown (e.g. clear a loading flag). */
    protected open fun onScreenShown() {}

    /** Called on Back / right-bottom softkey on the main page. */
    protected open fun handleBack() {
        dismiss()
    }

    // ---- lifecycle -------------------------------------------------------------------

    init {
        dialog.setCanceledOnTouchOutside(false)
        dialog.onFocusGained = { onFocusReturned() }
        dialog.setOnDismissListener { dialog.keyController.barrier() }
    }

    fun show() {
        if (dialog.isShowing) return
        if (!windowFeatureRequested) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            windowFeatureRequested = true
        }
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surface)
        dialog.bindSoftkeyBar(softBar)
        installKeyHandler()
        refresh()
        dialog.keyController.barrier()
        PanelMotion.applyInstant(dialog)
        home?.showDialogKeepingBars(dialog) ?: dialog.show()
        dialog.keyController.barrier()
        onScreenShown()
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    protected fun isShowing(): Boolean = dialog.isShowing

    // ---- building ---------------------------------------------------------------------

    private fun buildUi() {
        ready = false
        val followHome = style.followHome
        root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followHome) Color.TRANSPARENT else surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            DialogFocus.stripNativeFocus(this)
        }
        titleView = TextView(activity).apply {
            UiTypography.stylePageTitle(this, ink)
            setPadding(dp(16), dp(14), dp(16), dp(8))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            DialogFocus.stripNativeFocus(this)
        }
        root.addView(titleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        buildAboveList()?.let { preview ->
            root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(aboveListHeightDp())).apply {
                setMargins(dp(16), 0, dp(16), dp(4))
            })
        }

        scrollView = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setBackgroundColor(Color.TRANSPARENT)
            DialogFocus.blockDescendantFocus(this)
        }
        rows = KeypadVisualRowList(style, scrollView) { id -> rowTouched(id) }
        root.addView(scrollView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        softBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surface, ink, accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ready = true
    }

    private fun installKeyHandler() {
        if (listenerInstalled) return
        listenerInstalled = true
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { moveFocus(-1); true }
                GarahoKey.DPAD_DOWN -> { moveFocus(1); true }
                GarahoKey.DPAD_LEFT -> { stepFocused(-1, repeatCount); true }
                GarahoKey.DPAD_RIGHT -> { stepFocused(1, repeatCount); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { rows.activate(); true }
                GarahoKey.BACK -> { handleBack(); true }
                else -> when {
                    key.isDigit -> handleDigit(key.digitValue)
                    key == GarahoKey.SOFT_LEFT_TOP || key == GarahoKey.SOFT_LEFT_BOTTOM ||
                        key == GarahoKey.SOFT_RIGHT_TOP || key == GarahoKey.SOFT_RIGHT_BOTTOM ->
                        handleSoftkey(key)
                    else -> false
                }
            }
        }
    }

    // ---- refresh / header -------------------------------------------------------------

    /** Rebuilds rows after a value change; keeps the same row focused whenever it exists. */
    protected fun refresh(keepId: String? = rows.selectedId) {
        if (!ready) return
        rows.setRows(pageRows(), keepId)
        syncHeader()
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, pageSoftkeys())
        onAfterRefresh()
    }

    protected fun syncHeader() {
        if (!ready) return
        titleView.text = pageTitle()
    }

    private fun moveFocus(delta: Int) {
        if (rows.moveBy(delta)) syncHeader()
    }

    private fun stepFocused(direction: Int, repeatCount: Int) {
        if (rows.step(direction, repeatCount)) syncHeader()
    }

    private fun rowTouched(id: String) {
        if (id.isEmpty()) return
        refresh(id)
        rows.activate()
    }

    private fun onFocusReturned() {
        if (!ready || !dialog.isShowing) return
        dialog.keyController.barrier()
        dialog.refreshWindowCorners()
        refresh()
    }
}

/**
 * Restrained-MD2 keypad exact-number sub-page (digits + Left/Right/Up/Down stepping,
 * live [Md2RowSlider] track, tabular numerals, Follow-Home backdrop support, and unified
 * [SoftkeyBarView] with `0ms` [PanelMotion.applyInstant]).
 */
internal class KeypadVisualNumberDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val prefs: SharedPreferences,
    private val style: KeypadVisualStyle,
    private val title: String,
    initial: Int,
    private val min: Int,
    private val max: Int,
    private val unit: String = "",
    private val step: Int = 1,
    private val onCommit: (Int) -> Unit
) {
    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            back()
        }
    }
    private var value: Int = initial.coerceIn(min, max)
    private var buffer: String = ""
    private var windowFeatureRequested = false
    private lateinit var valueView: TextView
    private lateinit var sliderView: Md2RowSlider
    private lateinit var errorView: TextView

    private fun display(): String = when {
        buffer.isNotEmpty() -> "$buffer$unit"
        else -> "$value$unit"
    }

    private fun currentFraction(): Float {
        val span = (max - min).coerceAtLeast(1)
        return ((value - min).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun refresh() {
        if (!::valueView.isInitialized) return
        valueView.text = display()
        sliderView.fraction = currentFraction()
        errorView.text = if (buffer.isEmpty()) "" else activity.getString(R.string.ce_number_typing)
    }

    private fun adjust(direction: Int, big: Boolean, repeatCount: Int = 0) {
        buffer = ""
        val multiplier = if (big) 10 else VisualKeypadModel.repeatMultiplier(repeatCount)
        value = (value + direction * step * multiplier).coerceIn(min, max)
        refresh()
    }

    private fun typeDigit(digit: Int) {
        if (buffer.length >= 6) return
        buffer += digit.toString()
        refresh()
    }

    private fun submit() {
        if (buffer.isNotEmpty()) {
            val parsed = buffer.toIntOrNull()
            if (parsed == null) {
                errorView.text = activity.getString(R.string.ce_number_error)
                return
            }
            value = parsed.coerceIn(min, max)
            buffer = ""
        }
        dialog.dismiss()
        onCommit(value)
    }

    private fun back() {
        if (buffer.isNotEmpty()) {
            buffer = ""
            refresh()
        } else {
            dialog.dismiss()
        }
    }

    fun show() {
        if (dialog.isShowing) return
        if (!windowFeatureRequested) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            windowFeatureRequested = true
        }
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_LEFT -> { adjust(-1, false, repeatCount); true }
                GarahoKey.DPAD_RIGHT -> { adjust(1, false, repeatCount); true }
                GarahoKey.DPAD_UP -> { adjust(-1, true); true }
                GarahoKey.DPAD_DOWN -> { adjust(1, true); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { submit(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { back(); true }
                GarahoKey.SOFT_LEFT_TOP -> { adjust(-1, false); true }
                GarahoKey.SOFT_RIGHT_TOP -> { adjust(1, false); true }
                else -> if (key.isDigit) {
                    typeDigit(key.digitValue); true
                } else false
            }
        }

        val followHome = style.followHome
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followHome) Color.TRANSPARENT else style.surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            DialogFocus.stripNativeFocus(this)
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(14), style.dp(16), style.dp(12))
            DialogFocus.stripNativeFocus(this)
        }
        body.addView(TextView(activity).apply {
            text = title
            UiTypography.stylePageTitle(this, style.ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            DialogFocus.stripNativeFocus(this)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        valueView = TextView(activity).apply {
            textSize = 32f
            typeface = UiTypography.headingFace()
            UiTypography.tabular(this)
            gravity = Gravity.CENTER
            setTextColor(style.ink)
            setPadding(0, style.dp(28), 0, style.dp(10))
            DialogFocus.stripNativeFocus(this)
        }
        body.addView(valueView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        sliderView = Md2RowSlider(activity).apply {
            focusedRow = true
            trackColor = when {
                followHome -> ColorUtils.setAlphaComponent(style.ink, 68)
                style.dark -> 0xFF3A3D42.toInt()
                else -> 0xFFDADCE0.toInt()
            }
            activeColor = style.accent
            haloColor = ColorUtils.setAlphaComponent(style.accent, if (style.dark) 56 else 36)
            DialogFocus.stripNativeFocus(this)
        }
        body.addView(sliderView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(26)).apply {
            bottomMargin = style.dp(10)
        })
        body.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_number_range_fmt, min, max)
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            UiTypography.tabular(this)
            setTextColor(style.secondary)
            gravity = Gravity.CENTER
            DialogFocus.stripNativeFocus(this)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        errorView = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current
            setTextColor(style.accentText)
            gravity = Gravity.CENTER
            setPadding(0, style.dp(6), 0, 0)
            DialogFocus.stripNativeFocus(this)
        }
        body.addView(errorView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(soft)
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = "−",
                center = activity.getString(R.string.ce_soft_ok),
                rightTop = "+",
                rightBottom = activity.getString(R.string.ce_soft_cancel)
            )
        )
        refresh()
        dialog.keyController.barrier()
        PanelMotion.applyInstant(dialog)
        (activity as? Home)?.showDialogKeepingBars(dialog) ?: dialog.show()
        dialog.keyController.barrier()
    }
}
