package zes.grh.garaho

import zes.grh.R

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.keypad.SoftkeySlotPolicy
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.ui.launcher.App
import zes.grh.ui.launcher.Home
import kotlin.math.roundToInt

/** One drawer entry snapshot handed to the full-screen search page. */
internal data class DrawerSearchEntry(val app: App, val reading: String)

/**
 * Full-screen, flat MD2 App Drawer search page.
 *
 *  - 22sp neutral page title at the 16dp keyline, no banner/rule;
 *  - one 48dp tonal search field (#F2F3F5 / #1E2023, 12dp radius, no accent stroke);
 *  - a single-column list of 48dp rows (20dp icon, 15sp name, accent matched-substring spans);
 *  - quiet inset focus wash (8% ink, 10dp radius, 8dp horizontal inset) + 2.5dp accent bar;
 *  - every filter change puts focus on the first result immediately.
 *
 * Keypad: digits multi-tap through the phone-keypad groups (abc → ABC → 123 → #+= on the
 * left-top softkey), Up/Down move the result focus, Left/Right move the text cursor, OK opens
 * the focused app, #/left-bottom deletes, star/right-top clears. Back and hardware Backspace exit.
 * Touch: tap the field for the IME (shared EditText buffer), tap a row to open it, and the
 * softkey bar slots run the same actions. KeypadDialog supplies hang-up handling, fresh-press
 * gating, the full-screen window, status inset and OEM softkey synchronization.
 */
internal class DrawerSearchScreen(
    private val home: Home,
    keyConfig: KeyConfig,
    entries: List<DrawerSearchEntry>,
    initialQuery: String,
    private val onQueryChange: (String, List<String>) -> Unit,
    private val onLaunch: (App) -> Unit,
    /**
     * Fired exactly once when the page is dismissed — the signal GarahoDrawerView's sizing
     * lock uses to arm its post-dismiss settle window (never while the dialog is still up).
     */
    private val onDismissed: () -> Unit = {},
    /**
     * Drawer-rendered backdrop (Follow-Home mode only) so Search's background matches the
     * drawer behind it (opacity, colour, blur, and theme).
     */
    private val drawerBackdrop: Drawable? = null,
    /** Drawer-resolved label ink for [drawerBackdrop]; null keeps the internal tokens. */
    private val drawerInk: Int? = null,
    /** Estimated composed drawer backdrop colour, for contrast-safe search ink. */
    private val drawerBackdropSurface: Int? = null
) : KeypadDialog(home, keyConfig, home.p) {

    private val density = home.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).roundToInt()

    private val sysNight = (home.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    // Search is a Drawer child and follows the same backdrop policy: Follow-Home mode mirrors
    // the drawer's backdrop/ink (or the unified internal Follow-Home backdrop when translucent),
    // while Solid mode follows App-UI light/dark like Settings.
    private val uiTokens = InternalBackdropPolicy.resolveTokens(home.p, sysNight)
    private val followBackdrop = uiTokens.followHome
    private val surface = uiTokens.surface
    private val backdropRef = if (followBackdrop && drawerBackdropSurface != null && drawerBackdropSurface != 0)
        drawerBackdropSurface else uiTokens.surface
    private val ink = if (followBackdrop && drawerInk != null) drawerInk else uiTokens.ink
    private val dark = if (followBackdrop) ColorUtils.calculateLuminance(ink) > 0.5 else uiTokens.dark
    private val accent = if (followBackdrop) DialogFocus.ensureContrast(uiTokens.accent, backdropRef, 4.5)
    else uiTokens.accent
    private val tonal = if (dark) DrawerSearchSpec.SEARCH_BAR_DARK else DrawerSearchSpec.SEARCH_BAR_LIGHT
    // Follow mode paints over the real drawer/internal backdrop: focus washes stay translucent
    // and inks are derived from the backdrop, never from the virtual reference surface.
    private val focusFill = if (followBackdrop) uiTokens.focusFill
    else DialogFocus.blend(surface, ink, DrawerSearchSpec.FOCUS_FILL_FRACTION)
    private val pressFill = if (followBackdrop)
        ColorUtils.setAlphaComponent(ink, (DrawerSearchSpec.PRESS_FILL_FRACTION * 255).roundToInt())
    else DialogFocus.blend(surface, ink, DrawerSearchSpec.PRESS_FILL_FRACTION)
    private val rowInk = if (followBackdrop) ink else DialogFocus.ensureContrast(ink, focusFill, 7.0)
    private val highlightInk = if (followBackdrop) accent else DialogFocus.ensureContrast(accent, focusFill, 4.5)
    private val queryInk = DialogFocus.contentOn(tonal, ink)
    private val cursorInk = DialogFocus.ensureContrast(accent, tonal, 4.5)
    private val secondary = if (followBackdrop) uiTokens.secondaryInk
    else DialogFocus.ensureContrast(
        DialogFocus.blend(surface, ink, if (dark) 0.68f else 0.62f), surface, 4.5
    )
    private val hintInk = DialogFocus.ensureContrast(secondary, tonal, 4.5)
    private val emptyInk = if (followBackdrop) DialogFocus.ensureContrast(secondary, backdropRef, 4.5)
    else DialogFocus.ensureContrast(secondary, surface, 4.5)

    private val items: List<DrawerSearchItem> = entries.map {
        DrawerSearchItem(
            id = it.app.id,
            name = it.app.name,
            reading = it.reading,
            packageName = it.app.component.packageName
        )
    }
    private val appsById: Map<String, App> = entries.associate { it.app.id to it.app }
    private val model = DrawerSearchTextModel(
        DrawerSearchPolicy.normalize(initialQuery), DrawerSearchPolicy.MAX_QUERY_LENGTH
    )

    private lateinit var input: EditText
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout
    private lateinit var empty: TextView
    private lateinit var soft: SoftkeyBarView

    private val rowBackgrounds = ArrayList<RowFocusDrawable>()
    private var results: List<DrawerSearchResult> = emptyList()
    private var selected: Int = -1
    private var syncing = false
    private var openedAtMs = 0L
    private var dismissedNotified = false

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        buildUi()
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = handleRepeat(key)
            override fun onShortPress(key: GarahoKey): Boolean = handleLogicalKey(key)
        }
        rawKeyInterceptor = { event ->
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                event.eventTime >= openedAtMs &&
                (event.keyCode == KeyEvent.KEYCODE_DEL || event.keyCode == KeyEvent.KEYCODE_FORWARD_DEL ||
                    event.keyCode == KeyEvent.KEYCODE_ESCAPE)
            ) {
                // The physical Backspace/Clear key and ESC both exit the search page (a
                // dedicated hardware Backspace is not the text-edit gesture here; # / the
                // left-bottom softkey delete characters instead). The soft IME backspace never
                // reaches this interceptor, so touch typo correction keeps working normally.
                close()
                true
            } else false
        }
        returnHomeAction = { close() }
        refreshResults(resetFocus = true)
    }

    private fun buildUi() {
        val root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) android.graphics.Color.TRANSPARENT else surface)
        }

        root.addView(TextView(home).apply {
            text = home.getString(R.string.gui_s_075)
            UiTypography.stylePageTitle(this, ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(14), dp(16), dp(10))
            setBackgroundColor(if (followBackdrop) android.graphics.Color.TRANSPARENT else surface)
        }, LinearLayout.LayoutParams(-1, -2))

        input = EditText(home).apply {
            textSize = DrawerSearchSpec.ROW_NAME_SP
            typeface = FontManager.current
            setTextColor(queryInk)
            setHintTextColor(hintInk)
            hint = home.getString(R.string.gui_s_076)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(DrawerSearchPolicy.MAX_QUERY_LENGTH))
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(16), 0, dp(16), 0)
            includeFontPadding = false
            isSaveEnabled = false
            setHighlightColor(ColorUtils.setAlphaComponent(accent, 64))
            background = GradientDrawable().apply {
                setColor(tonal)
                cornerRadius = dp(DrawerSearchSpec.SEARCH_BAR_RADIUS_DP).toFloat()
            }
            if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            if (Build.VERSION.SDK_INT >= 29) {
                runCatching {
                    textCursorDrawable = GradientDrawable().apply {
                        setColor(cursorInk)
                        cornerRadius = dp(1).toFloat()
                        setSize(dp(2), dp(20))
                    }
                }
            }
            setText(model.text)
            setSelection(model.cursor)
            // The keypad is the primary input path: opening the page must never pop the IME.
            // A touch press arms the IME explicitly in armTouchIme().
            showSoftInputOnFocus = false
        }
        root.addView(input, LinearLayout.LayoutParams(-1, dp(DrawerSearchSpec.SEARCH_BAR_HEIGHT_DP)).apply {
            leftMargin = dp(DrawerSearchSpec.ROW_KEYLINE_DP)
            rightMargin = dp(DrawerSearchSpec.ROW_KEYLINE_DP)
            topMargin = dp(2)
            bottomMargin = dp(10)
        })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                model.updateFromText(s?.toString().orEmpty(), input.selectionStart.coerceAtLeast(0))
                refreshResults(resetFocus = true)
            }
        })
        input.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) armTouchIme()
            false
        }
        input.setOnEditorActionListener { _, actionId, event ->
            val imeSearch = actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
            val hardEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (imeSearch || hardEnter) {
                launchFocused()
                true
            } else false
        }

        val resultsHost = FrameLayout(home).apply {
            setBackgroundColor(if (followBackdrop) android.graphics.Color.TRANSPARENT else surface)
        }
        list = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) android.graphics.Color.TRANSPARENT else surface)
            setPadding(0, dp(2), 0, dp(8))
            DialogFocus.blockDescendantFocus(this)
        }
        scroll = ScrollView(home).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = false
            setBackgroundColor(if (followBackdrop) android.graphics.Color.TRANSPARENT else surface)
            clipToPadding = false
            addView(list, LinearLayout.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        resultsHost.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        empty = TextView(home).apply {
            text = home.getString(R.string.gui_s_073)
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(emptyInk)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            visibility = View.GONE
        }
        resultsHost.addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.addView(resultsHost, LinearLayout.LayoutParams(-1, 0, 1f))

        soft = SoftkeyBarView(home, home.p).apply {
            applyTheme(surface, ink, accent)
            translucentBackdrop = followBackdrop
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        followInternalBackdrop = true
        customFollowBackdrop = if (followBackdrop) drawerBackdrop else null
        configureFullscreenWindow(surface)
        bindSoftkeyBar(soft)
        soft.onSlotClick = { slot -> handleLogicalKey(SoftkeySlotPolicy.logicalKey(slot)) }
        syncSoftkeys(softScene(), softLabels())
    }

    private fun softScene(): SoftkeyScene = SoftkeyScene.EDITOR

    private fun softLabels(): SoftkeyLabels = SoftkeyLabels(
        leftTop = model.mode.label,
        leftBottom = home.getString(R.string.widget_clock_remove),
        center = home.getString(R.string.ce_soft_ok),
        rightTop = home.getString(R.string.ce_soft_clear),
        rightBottom = home.getString(R.string.ce_soft_back)
    )

    private fun refreshSoftkeys() {
        if (::soft.isInitialized) syncSoftkeys(softScene(), softLabels())
    }

    override fun show() {
        openedAtMs = SystemClock.uptimeMillis()
        window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        // Open/close with the shared PanelMotion styles (Motion=NONE / Fx off / low-perf still 0ms).
        PanelMotion.apply(this, home.p)
        super.show()
        // Focus the field so the cursor is visible immediately, while showSoftInputOnFocus=false
        // keeps the soft IME hidden until the user actually touches the field.
        input.requestFocus()
        input.post {
            val imm = home.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
        }
    }

    /**
     * The search page is a dialog with its OWN window: entering/exiting it must never rewrite
     * the host Home/Drawer window's status-bar or fullscreen flags (all chrome — status bar
     * inset, soft-key mode, fullscreen flags — is applied to this dialog's `window` only, in
     * [configureFullscreenWindow]/[show]/KeypadDialog.applyChrome).
     *
     * After the dialog window is gone, request one inset pass on the host decor so the
     * Drawer's top/bottom padding is recomputed from the settled insets. Home's focus
     * callback re-applies the host bar flags at the same time and GarahoDrawerView's sizing
     * lock keeps tile/icon sizes frozen on the pre-Search viewport through any transient
     * frame until this pass has settled.
     */
    override fun dismiss() {
        super.dismiss()
        // Report the dismissal once: the drawer's sizing lock holds through the whole dialog
        // lifetime and only starts its post-dismiss settle window from this signal (a focus
        // blip while the dialog is opening must never release it).
        if (!dismissedNotified) {
            dismissedNotified = true
            runCatching { onDismissed() }
        }
        runCatching {
            if (home.isFinishing) return@runCatching
            val decor = home.window?.decorView ?: return@runCatching
            decor.post { decor.requestApplyInsets() }
        }
    }

    // ------------------------------------------------------------------ model ↔ views

    private fun pushToEditor() {
        syncing = true
        if (input.text?.toString().orEmpty() != model.text) input.setText(model.text)
        input.setSelection(model.cursor.coerceIn(0, input.text?.length ?: 0))
        syncing = false
    }

    private fun pullFromEditor() {
        val value = input.text?.toString().orEmpty()
        val selection = input.selectionStart.coerceAtLeast(0)
        if (value != model.text || selection != model.cursor) {
            model.updateFromText(value, selection)
        }
    }

    private fun refreshResults(resetFocus: Boolean) {
        results = DrawerSearchEngine.search(items, model.text)
        selected = if (resetFocus) DrawerSearchFocusPolicy.afterQueryChange(results.size)
        else DrawerSearchFocusPolicy.clamp(selected, results.size)
        rebuildRows()
        val hasResults = results.isNotEmpty()
        scroll.visibility = if (hasResults) View.VISIBLE else View.GONE
        empty.visibility = if (hasResults) View.GONE else View.VISIBLE
        if (resetFocus) scroll.scrollTo(0, 0)
        scroll.post { scrollToSelected() }
        onQueryChange(model.text, results.map { it.item.id })
    }

    private fun rebuildRows() {
        list.removeAllViews()
        rowBackgrounds.clear()
        for ((index, result) in results.withIndex()) {
            list.addView(createRow(index, result), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(DrawerSearchSpec.ROW_HEIGHT_DP)
            ))
        }
    }

    private fun createRow(index: Int, result: DrawerSearchResult): View {
        val background = RowFocusDrawable()
        background.focused = index == selected
        val row = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                dp(DrawerSearchSpec.ROW_KEYLINE_DP), 0,
                dp(DrawerSearchSpec.ROW_KEYLINE_DP), 0
            )
            this.background = background
            setOnClickListener { onRowTapped(index) }
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> background.pressed = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> background.pressed = false
                }
                false
            }
            DialogFocus.stripNativeFocus(this)
            if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
        }
        val icon = ImageView(home).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(appsById[result.item.id]?.let { home.visuals.icon(it.component) })
            contentDescription = null
            DialogFocus.stripNativeFocus(this)
        }
        row.addView(icon, LinearLayout.LayoutParams(
            dp(DrawerSearchSpec.ROW_ICON_DP), dp(DrawerSearchSpec.ROW_ICON_DP)
        ))
        row.addView(TextView(home).apply {
            text = highlightedName(result.item.name, result.ranges)
            textSize = DrawerSearchSpec.ROW_NAME_SP
            typeface = FontManager.current
            setTextColor(rowInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            DialogFocus.stripNativeFocus(this)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply {
            leftMargin = dp(DrawerSearchSpec.ICON_TEXT_GAP_DP)
        })
        rowBackgrounds.add(background)
        return row
    }

    private fun highlightedName(name: String, ranges: List<IntRange>): CharSequence {
        if (ranges.isEmpty()) return name
        val spannable = SpannableString(name)
        for (range in ranges) {
            val start = range.first.coerceAtLeast(0)
            val end = (range.last + 1).coerceAtMost(name.length)
            if (start >= end) continue
            spannable.setSpan(
                ForegroundColorSpan(highlightInk), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            spannable.setSpan(
                StyleSpan(Typeface.BOLD), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return spannable
    }

    private fun syncFocus() {
        for (i in rowBackgrounds.indices) rowBackgrounds[i].focused = i == selected
    }

    private fun scrollToSelected() {
        if (!::scroll.isInitialized || selected !in results.indices || scroll.height <= 0) return
        val row = list.getChildAt(selected) ?: return
        val top = row.top
        val bottom = row.bottom
        val visibleTop = scroll.scrollY
        val visibleBottom = visibleTop + scroll.height
        if (top < visibleTop) scroll.scrollTo(0, top)
        else if (bottom > visibleBottom) scroll.scrollTo(0, bottom - scroll.height)
    }

    // ------------------------------------------------------------------ keypad / touch actions

    private fun armTouchIme() {
        pullFromEditor()
        model.resetComposition()
        input.showSoftInputOnFocus = true
        input.requestFocus()
        input.post {
            val imm = home.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun handleRepeat(key: GarahoKey): Boolean = when (key) {
        GarahoKey.DPAD_UP -> { moveSelection(-1); true }
        GarahoKey.DPAD_DOWN -> { moveSelection(1); true }
        GarahoKey.DPAD_LEFT -> { moveCursor(-1); true }
        GarahoKey.DPAD_RIGHT -> { moveCursor(1); true }
        else -> false
    }

    private fun handleLogicalKey(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK -> { launchFocused(); true }
        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { close(); true }
        GarahoKey.SOFT_LEFT_TOP -> { cycleMode(); true }
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.POUND -> { deleteChar(); true }
        GarahoKey.SOFT_RIGHT_TOP, GarahoKey.STAR -> { clearQuery(); true }
        else -> if (key.isDigit) { typeDigit(key.digitValue); true } else false
    }

    private fun moveSelection(delta: Int) {
        model.resetComposition()
        selected = DrawerSearchFocusPolicy.move(selected, delta, results.size)
        syncFocus()
        scrollToSelected()
    }

    private fun moveCursor(delta: Int) {
        pullFromEditor()
        val moved = if (delta < 0) model.moveLeft() else model.moveRight()
        if (moved) pushToEditor()
    }

    private fun typeDigit(digit: Int) {
        pullFromEditor()
        if (model.tapDigit(digit, SystemClock.uptimeMillis())) {
            pushToEditor()
            refreshResults(resetFocus = true)
        }
    }

    private fun deleteChar() {
        pullFromEditor()
        if (model.backspace()) {
            pushToEditor()
            refreshResults(resetFocus = true)
        }
    }

    private fun clearQuery() {
        pullFromEditor()
        if (model.clear()) {
            pushToEditor()
            refreshResults(resetFocus = true)
        }
    }

    private fun cycleMode() {
        pullFromEditor()
        model.cycleMode(1)
        pushToEditor()
        refreshSoftkeys()
    }

    private fun onRowTapped(index: Int) {
        if (index !in results.indices) return
        selected = index
        syncFocus()
        launchFocused()
    }

    private fun launchFocused() {
        pullFromEditor()
        val result = results.getOrNull(selected) ?: return
        val app = appsById[result.item.id] ?: return
        close()
        onLaunch(app)
    }

    private fun close() {
        runCatching {
            val imm = home.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
        }
        dismiss()
    }

    // ------------------------------------------------------------------ quiet MD2 row focus

    /**
     * Inset tonal focus wash (8% ink, 10dp radius, 8dp horizontal inset) with a 2.5dp rounded
     * accent bar on the left edge; a 10% flat press layer for touch. No outline, no divider.
     */
    private inner class RowFocusDrawable : Drawable() {
        var focused: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }
        var pressed: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }

        private val wash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accent
        }
        private val washRect = RectF()
        private val barRect = RectF()

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            val left = b.left.toFloat()
            val top = b.top.toFloat()
            val right = b.right.toFloat()
            val bottom = b.bottom.toFloat()
            if (focused || pressed) {
                wash.color = if (focused) focusFill else pressFill
                washRect.set(
                    left + dp(DrawerSearchSpec.FOCUS_INSET_DP), top + dp(2),
                    right - dp(DrawerSearchSpec.FOCUS_INSET_DP), bottom - dp(2)
                )
                val radius = dp(DrawerSearchSpec.FOCUS_CORNER_DP).toFloat()
                canvas.drawRoundRect(washRect, radius, radius, wash)
            }
            if (focused) {
                val barWidth = DrawerSearchSpec.FOCUS_BAR_DP * density
                val barHeight = dp(DrawerSearchSpec.FOCUS_BAR_HEIGHT_DP).toFloat()
                val barLeft = left + dp(DrawerSearchSpec.FOCUS_INSET_DP)
                val centerY = b.exactCenterY()
                barRect.set(barLeft, centerY - barHeight / 2f, barLeft + barWidth, centerY + barHeight / 2f)
                canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, bar)
            }
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
