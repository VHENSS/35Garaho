package zes.grh.garaho

import android.content.SharedPreferences
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.ui.launcher.Home
import zes.grh.ui.launcher.LockScreen
import zes.grh.ui.settings.KeypadListStyle
import zes.grh.ui.settings.SettingsHistory
import zes.grh.widget.WidgetKeypadNumberDialog
import zes.grh.widget.clock.ClockDialogStyle
import zes.grh.widget.weather.WeatherKeypadStyle
import zes.grh.widget.weather.WeatherTextDialog
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 100% physical-keypad, full-screen lock-screen appearance editor.
 *
 * Entry point (kept unchanged for the coordinator):
 * `LockScreenSettings.show(home)` -> `KeypadLockScreenEditor(home).show()`.
 *
 * Layout: a compact title/status bar, a pinned live [LockScreen] preview (same renderer as the
 * real lock page, in its 1/32-grid edit overlay + ghost hint so quick-align has real rects),
 * one wrapping single-column list, and the shared bottom [SoftkeyBarView].
 *
 * Keys:
 *  - D-pad Up/Down: previous/next row across 0..lastIndex (wraps) with hold-repeat and
 *    auto-scroll; the preview's selected element follows the focused element row.
 *  - D-pad Left/Right: toggle, cycle a choice (once per press, no flicker while held), or
 *    nudge a number (hold accelerates; offset rows honour `lockscreen.snap`).
 *  - OK: toggle / open the OptionPickerPopup choice page / the existing numeric input /
 *    the keypad text page / the existing color editor / quick-align / reset / save / cancel.
 *  - Back: cancel and roll back the draft.
 *  - Softkeys: left-top Reset (context menu + destructive confirmation), left-bottom Cancel,
 *    center Select, right-bottom Save. (`SOFT_RIGHT_TOP` is reserved / inert.)
 *  - Hang-up / global Home: [KeypadDialog] invokes [returnHomeAction], the same cancel path.
 *
 * The live preview shows the draft immediately because the draft is written to the existing
 * preferences while editing (exactly like the old draft); [LockScreenEditorModel.capture]
 * + [LockScreenEditorModel.restore] make Cancel / Back / hang-up put every key (and absence of
 * keys) back exactly. Save records the opened snapshot in [SettingsHistory] and keeps the
 * draft. Enabling the lock while it was previously off and pressing Save locks immediately
 * (the old hint's behaviour); the "Lock now" row commits, closes the whole settings stack and
 * shows the lock page directly.
 *
 * Nothing here opens the legacy touch-first settings page, sliders, inline text fields,
 * sliders or gesture editing. The preview's edit overlay is measurement/selection only; its
 * touch events are consumed, so all editing is keypad-driven.
 */
internal class KeypadLockScreenEditor(
    private val home: Home,
    private val keyConfig: KeyConfig = KeyConfig(home.p),
    private val prefs: SharedPreferences = home.p
) {
    private companion object {
        const val MAX_FORMAT_LENGTH = 128
        const val PREVIEW_HEIGHT_FRACTION = 0.38f
        const val WALL_RELOAD_DELAY_MS = 550L
        const val WALL_RELOAD_RETRY_MS = 1450L
    }

    private val style = KeypadListStyle(home)
    private val density: Float = style.density
    private fun dp(n: Int): Int = style.dp(n)

    private val rows: List<LockScreenEditorModel.Row> = LockScreenEditorModel.ROWS

    // ---- transient state ----------------------------------------------------------------
    private var focused = 0
    private var openedPrefs: Map<String, Any?> = emptyMap()
    private var snapshot: Map<String, Any?> = emptyMap()
    private var saved = false
    private var finished = false
    private var rolledBack = false
    private var wallpaperPending = false

    // ---- views -------------------------------------------------------------------------
    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var previewLabel: TextView
    private lateinit var previewView: LockScreen
    private lateinit var scrollView: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView
    private val rowRoots = arrayOfNulls<LinearLayout>(LockScreenEditorModel.ROW_COUNT)
    private val rowMarkers = arrayOfNulls<TextView>(LockScreenEditorModel.ROW_COUNT)
    private val rowTitles = arrayOfNulls<TextView>(LockScreenEditorModel.ROW_COUNT)
    private val rowValues = arrayOfNulls<TextView>(LockScreenEditorModel.ROW_COUNT)

    private val dialog = object : KeypadDialog(home, keyConfig, prefs) {
        override fun onBackPressed() {
            if (finished) {
                if (isShowing) dismiss()
            } else {
                cancelAndClose()
            }
        }
    }

    init {
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = handleRepeat(key, repeatCount)
            override fun onShortPress(key: GarahoKey): Boolean = handleShort(key)
            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.onFocusGained = { onFocusReturned() }
        dialog.returnHomeAction = {
            if (finished) dialog.dismiss() else cancelAndClose(notify = false)
        }
        dialog.setOnDismissListener { handleDismiss() }
    }

    /** Shows the editor against the current lock-screen draft. */
    fun show() {
        if (dialog.isShowing || home.isFinishing || home.isDestroyed) return
        openedPrefs = HashMap(prefs.all)
        snapshot = LockScreenEditorModel.capture(prefs)
        focused = 0
        saved = false
        finished = false
        rolledBack = false
        wallpaperPending = false

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(softBar)
        syncSoftkeys()
        refreshAll()
        PanelMotion.applyInstant(dialog)
        home.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollToSelected(false) }
    }

    // ====================================================================================
    //  View construction
    // ====================================================================================

    private fun buildUi() {
        root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }

        val header = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(4))
        }
        titleView = style.title(home.getString(R.string.lock_screen_title))
        statusView = style.status("")
        val titleRow = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
            addView(statusView, LinearLayout.LayoutParams(-2, -2))
        }
        // Keep header concise (title + status only); the setting rows carry their own labels.
        header.addView(titleRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        previewLabel = TextView(home).apply {
            textSize = 11.5f
            setTypeface(FontManager.current, Typeface.BOLD)
            setTextColor(style.accentText)
            setPadding(dp(14), dp(1), dp(14), dp(1))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        root.addView(previewLabel, LinearLayout.LayoutParams(-1, -2))
        root.addView(
            buildPreview(),
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), 0, dp(8), dp(2)) }
        )

        listBox = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(18))
            DialogFocus.blockDescendantFocus(this)
        }
        scrollView = ScrollView(home).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            addView(
                listBox,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(home, prefs).apply { applyTheme(style.surface, style.ink, style.accent) }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))

        buildRows()
    }

    /**
     * The pinned preview is the real [LockScreen] renderer in preview mode, kept at the display
     * aspect ratio and centred. `editMode` is enabled ONLY so the shared renderer draws the
     * selected-element outline, the 1/32 grid and the ghost charging hint (which also gives
     * [LockScreen.alignPart] real measured rectangles for hidden-until-charging hint text).
     * An OnTouchListener swallows every pointer event, so no gesture path exists: all element
     * positioning is done through the keypad rows, numeric input and quick-align.
     */
    private fun buildPreview(): View {
        val dm = home.resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(1)
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val maxW = (screenW - dp(28)).coerceAtLeast(dp(80))
        // Preserve the real display's portrait/landscape aspect from displayMetrics.
        val previewSize = LockPreviewGeometry.fit(
            screenW, screenH, maxW, dp(96), PREVIEW_HEIGHT_FRACTION
        )
        val pw = previewSize.width
        val ph = previewSize.height
        val corner = style.cardCorner
        val frame = FrameLayout(home).apply {
            setBackgroundColor(style.cardFill)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, min(corner, view.height / 2f))
                }
            }
        }
        previewView = LockScreen(home, preview = true).apply {
            editMode = true
            selectedPart = "time"
            setOnTouchListener { _, _ -> true }
        }
        frame.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        val holder = FrameLayout(home).apply { setPadding(0, dp(2), 0, dp(2)) }
        holder.addView(frame, FrameLayout.LayoutParams(pw, ph, Gravity.CENTER))
        return holder
    }

    private fun buildRows() {
        listBox.removeAllViews()
        rowRoots.fill(null)
        rowMarkers.fill(null)
        rowTitles.fill(null)
        rowValues.fill(null)

        var section = ""
        var part = ""
        for (i in rows.indices) {
            val row = rows[i]
            if (row.section != section) {
                section = row.section
                part = ""
                listBox.addView(
                    style.section(sectionTitle(row.section)),
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
            if (row.part != null && row.part != part) {
                part = row.part
                listBox.addView(partHeader(partLabel(part)), LinearLayout.LayoutParams(-1, -2))
            }
            addRow(i, row)
            when (row.id) {
                // Keep the non-security-lock safety qualifier; the rest was prose noise.
                "enabled" -> addNote(R.string.lock_screen_enable_hint)
            }
        }
    }

    private fun addRow(index: Int, row: LockScreenEditorModel.Row) {
        val marker = TextView(home).apply {
            textSize = 12f
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setTextColor(style.accentText)
        }
        val title = TextView(home).apply {
            textSize = 14.5f
            typeface = FontManager.current
            setTextColor(style.ink)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        val value = TextView(home).apply {
            textSize = 13f
            typeface = FontManager.current
            setTextColor(style.secondary)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, 0, 0)
            maxWidth = dp(128)
        }
        val rowRoot = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(6), dp(7), dp(6), dp(7))
            setOnClickListener {
                if (!dialog.isShowing || finished) return@setOnClickListener
                focused = index
                refreshAll()
                scrollToSelected(false)
                activate(row)
            }
            DialogFocus.stripNativeFocus(this)
        }
        rowRoot.addView(marker, LinearLayout.LayoutParams(dp(16), -2))
        rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(value, LinearLayout.LayoutParams(-2, -2))
        rowMarkers[index] = marker
        rowTitles[index] = title
        rowValues[index] = value
        rowRoots[index] = rowRoot
        listBox.addView(
            rowRoot,
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
        )
    }

    private fun addNote(resId: Int) {
        listBox.addView(
            style.note(home.getString(resId)).apply {
                setPadding(dp(22), dp(1), dp(10), dp(6))
                setLineSpacing(0f, 1.12f)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
    }

    private fun partHeader(text: String): TextView = TextView(home).apply {
        this.text = text
        textSize = 13f
        setTypeface(FontManager.current, Typeface.BOLD)
        setTextColor(style.ink)
        setPadding(dp(22), dp(9), dp(10), dp(2))
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    // ====================================================================================
    //  Labels / values
    // ====================================================================================

    private fun sectionTitle(section: String): String = home.getString(
        when (section) {
            LockScreenEditorModel.SEC_LOCK -> R.string.settings_v2_sec_lock
            LockScreenEditorModel.SEC_WALL -> R.string.settings_v2_sec_wallpaper
            LockScreenEditorModel.SEC_MASK -> R.string.lock_screen_mask_section
            LockScreenEditorModel.SEC_TEXT -> R.string.lock_screen_text_section
            LockScreenEditorModel.SEC_CLOCK -> R.string.lock_screen_clock_section
            LockScreenEditorModel.SEC_FORMATS -> R.string.lock_screen_formats_section
            LockScreenEditorModel.SEC_ELEMENTS -> R.string.lock_screen_edit_section
            LockScreenEditorModel.SEC_BARS -> R.string.lock_screen_bars_section
            else -> R.string.settings_section_reset
        }
    )

    private fun partLabel(part: String): String = home.getString(
        when (part) {
            "time" -> R.string.lock_screen_part_time
            "date" -> R.string.lock_screen_part_date
            else -> R.string.lock_screen_part_hint
        }
    )

    private fun onOff(value: Boolean): String =
        home.getString(if (value) R.string.gui_s_111 else R.string.gui_s_110)

    private fun unlockMethodLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.UNLOCK_METHOD_COUNT - 1)) {
            0 -> R.string.gui_s_264
            1 -> R.string.gui_s_216
            2 -> R.string.gui_s_202
            else -> R.string.gui_s_208
        }
    )

    private fun fontFamilyLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.FONT_FAMILY_COUNT - 1)) {
            0 -> R.string.lock_screen_font_follow
            1 -> R.string.lock_screen_font_vhenssans
            2 -> R.string.lock_screen_font_sans
            3 -> R.string.lock_screen_font_serif
            4 -> R.string.lock_screen_font_mono
            else -> R.string.lock_screen_font_imported
        }
    )

    private fun fontWeightLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.FONT_WEIGHT_COUNT - 1)) {
            0 -> R.string.lock_screen_weight_thin
            1 -> R.string.lock_screen_weight_light
            2 -> R.string.lock_screen_weight_regular
            3 -> R.string.lock_screen_weight_medium
            else -> R.string.lock_screen_weight_bold
        }
    )

    private fun clockStyleLabel(index: Int): String = home.getString(
        if (index.coerceIn(0, 1) == 0) R.string.lock_screen_style_horizontal else R.string.lock_screen_style_vertical
    )

    private fun dateAlignLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.DATE_ALIGN_COUNT - 1)) {
            0 -> R.string.lock_screen_align_left
            1 -> R.string.lock_screen_align_center
            else -> R.string.lock_screen_align_right
        }
    )

    private fun partAlignLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.PART_ALIGN_COUNT - 1)) {
            0 -> R.string.lock_screen_part_align_follow
            1 -> R.string.lock_screen_part_align_left
            2 -> R.string.lock_screen_part_align_center
            else -> R.string.lock_screen_part_align_right
        }
    )

    private fun quickAlignLabel(index: Int): String = home.getString(
        when (index.coerceIn(0, LockScreenEditorModel.QUICK_ALIGN_COUNT - 1)) {
            0 -> R.string.lock_screen_align_h_left
            1 -> R.string.lock_screen_align_h_center
            2 -> R.string.lock_screen_align_h_right
            3 -> R.string.lock_screen_align_v_top
            4 -> R.string.lock_screen_align_v_center
            else -> R.string.lock_screen_align_v_bottom
        }
    )

    private fun dateAboveLabel(index: Int): String = home.getString(
        if (index == 0) R.string.lock_screen_date_above else R.string.lock_screen_date_below
    )

    private fun titleFor(row: LockScreenEditorModel.Row): String = home.getString(
        when (row.id) {
            "enabled" -> R.string.lock_screen_enable
            "lock_now" -> R.string.lock_screen_lock_now
            "unlock_method" -> R.string.gui_s_254
            "flip_guard" -> R.string.gui_s_224
            "wall_custom" -> R.string.lock_screen_wall_custom
            "wall_choose" -> R.string.lock_screen_wall_choose
            "mask_enabled" -> R.string.lock_screen_mask_enabled
            "mask_opacity" -> R.string.lock_screen_mask_opacity
            "mask_color" -> R.string.lock_screen_mask_color
            "font_family" -> R.string.lock_screen_font_family
            "font_weight" -> R.string.lock_screen_font_weight
            "text_color" -> R.string.lock_screen_text_color
            "text_color_follow" -> R.string.lock_screen_text_color_follow
            "clock_style" -> R.string.lock_screen_clock_style
            "date_visible" -> R.string.lock_screen_date_visible
            "date_follow" -> R.string.lock_screen_date_follow
            "date_above" -> R.string.lock_screen_date_position
            "date_align" -> R.string.lock_screen_date_align
            "height" -> R.string.lock_screen_height
            "time_format" -> R.string.lock_screen_time_format
            "date_format" -> R.string.lock_screen_date_format
            "hint_format" -> R.string.lock_screen_hint_format
            "snap" -> R.string.lock_screen_snap
            "show_status" -> R.string.lock_screen_show_status
            "show_nav" -> R.string.lock_screen_show_nav
            "reset_all" -> R.string.lock_screen_reset
            "save" -> R.string.z_save
            "cancel" -> R.string.z_cancel
            else -> when {
                row.id.endsWith(":visible") -> R.string.lock_screen_show_hint
                row.id.endsWith(":dx") -> R.string.widget_parts_dx
                row.id.endsWith(":dy") -> R.string.widget_parts_dy
                row.id.endsWith(":scale") -> R.string.lock_screen_part_scale
                row.id.endsWith(":line") -> R.string.lock_screen_part_line
                row.id.endsWith(":align") -> R.string.lock_screen_part_align
                row.id.endsWith(":quick") -> R.string.lock_screen_quick_align
                row.id.endsWith(":reset") -> R.string.lock_screen_part_reset
                else -> R.string.lock_screen_title
            }
        }
    )

    private fun choiceLabels(row: LockScreenEditorModel.Row): List<String> = when (row.id) {
        "unlock_method" -> (0 until LockScreenEditorModel.UNLOCK_METHOD_COUNT).map(::unlockMethodLabel)
        "font_family" -> (0 until LockScreenEditorModel.FONT_FAMILY_COUNT).map(::fontFamilyLabel)
        "font_weight" -> (0 until LockScreenEditorModel.FONT_WEIGHT_COUNT).map(::fontWeightLabel)
        "clock_style" -> listOf(clockStyleLabel(0), clockStyleLabel(1))
        "date_above" -> listOf(dateAboveLabel(0), dateAboveLabel(1))
        "date_align" -> (0 until LockScreenEditorModel.DATE_ALIGN_COUNT).map(::dateAlignLabel)
        else -> if (row.id.endsWith(":align")) {
            (0 until LockScreenEditorModel.PART_ALIGN_COUNT).map(::partAlignLabel)
        } else {
            emptyList()
        }
    }

    private fun choiceValueText(row: LockScreenEditorModel.Row): String {
        val value = LockScreenEditorModel.choiceValue(prefs, row)
        return when (row.id) {
            "unlock_method" -> unlockMethodLabel(value)
            "font_family" -> fontFamilyLabel(value)
            "font_weight" -> fontWeightLabel(value)
            "clock_style" -> clockStyleLabel(value)
            "date_above" -> dateAboveLabel(value)
            "date_align" -> dateAlignLabel(value)
            else -> if (row.id.endsWith(":align")) partAlignLabel(value) else ""
        }
    }

    private fun formatValue(raw: String): String =
        if (raw.isEmpty()) home.getString(R.string.gui_s_149) else raw.replace("\r", "").replace("\n", "\\n")

    private fun valueFor(row: LockScreenEditorModel.Row): String {
        val model = LockScreenEditorModel
        return when {
            row.kind == LockScreenEditorModel.RowKind.TOGGLE -> onOff(model.readBool(prefs, row.key!!))
            row.kind == LockScreenEditorModel.RowKind.CHOICE -> choiceValueText(row)
            row.kind == LockScreenEditorModel.RowKind.NUMBER -> {
                val value = model.readNumeric(prefs, row)
                if (row.id.endsWith(":dx") || row.id.endsWith(":dy")) model.formatOffset(value)
                else "$value${model.numericSpec(row)?.unit ?: ""}"
            }
            row.id == "mask_color" -> model.formatHex(
                prefs.getInt(model.KEY_MASK_COLOR, model.DEFAULT_MASK_COLOR), includeAlpha = false
            )
            row.id == "text_color" -> {
                val color = prefs.getInt(model.KEY_TEXT_COLOR, LockScreen.FOLLOW_THEME_TEXT)
                if (color == LockScreen.FOLLOW_THEME_TEXT) home.getString(R.string.gui_s_332)
                else model.formatHex(color, includeAlpha = true)
            }
            row.kind == LockScreenEditorModel.RowKind.FORMAT ->
                formatValue(prefs.getString(row.key, "").orEmpty())
            row.kind == LockScreenEditorModel.RowKind.SAVE ||
                row.kind == LockScreenEditorModel.RowKind.CANCEL -> ""
            else -> "›"
        }
    }

    private fun formatHintRes(key: String): Int = when (key) {
        LockScreenEditorModel.KEY_TIME_FORMAT -> R.string.lock_screen_time_format_hint
        LockScreenEditorModel.KEY_DATE_FORMAT -> R.string.lock_screen_date_format_hint
        else -> R.string.lock_screen_hint_format_hint
    }

    // ====================================================================================
    //  Rendering / focus
    // ====================================================================================

    private fun refreshAll() {
        if (rowRoots.none { it != null }) return
        for (i in rows.indices) {
            rowTitles[i]?.text = titleFor(rows[i])
            rowValues[i]?.text = valueFor(rows[i])
        }
        updateHighlight()
        updateHeader()
        home.refreshLockScreen()
    }

    private fun updateHeader() {
        if (!::statusView.isInitialized) return
        statusView.text = "${focused + 1} / ${rows.size}"
        if (::previewLabel.isInitialized && ::previewView.isInitialized) {
            val part = previewView.selectedPart ?: "time"
            previewLabel.text = home.getString(R.string.lock_screen_preview) + " · " + partLabel(part)
        }
    }

    private fun updateHighlight() {
        for (i in rows.indices) {
            val rowRoot = rowRoots[i] ?: continue
            val on = i == focused
            DialogFocus.applyRow(rowRoot, on, style.palette, style.focusCorner, density, showBar = false)
            rowMarkers[i]?.text = if (on) "▸" else ""
            rowMarkers[i]?.setTextColor(style.palette.indicator)
            rowTitles[i]?.setTextColor(if (on) style.palette.content else style.ink)
            rowTitles[i]?.setTypeface(FontManager.current, if (on) Typeface.BOLD else Typeface.NORMAL)
            rowValues[i]?.setTextColor(if (on) style.palette.content else style.secondary)
        }
        val part = rows.getOrNull(focused)?.part
        if (part != null && ::previewView.isInitialized) previewView.selectedPart = part
        if (::previewView.isInitialized) previewView.invalidate()
    }

    private fun scrollToSelected(smooth: Boolean) {
        val target = rowRoots.getOrNull(focused) ?: return
        if (!::scrollView.isInitialized) return
        scrollView.post {
            if (target.parent == null) return@post
            val viewport = scrollView.height
            if (viewport <= 0) return@post
            val top = target.top
            val bottom = top + target.height
            val current = scrollView.scrollY
            val destination = when {
                top < current + dp(2) -> (top - dp(6)).coerceAtLeast(0)
                bottom > current + viewport - dp(6) -> (bottom - viewport + dp(10)).coerceAtLeast(0)
                else -> -1
            }
            if (destination >= 0) {
                if (smooth) scrollView.smoothScrollTo(0, destination)
                else scrollView.scrollTo(0, destination)
            }
        }
    }

    private fun moveFocus(delta: Int) {
        val next = LockScreenEditorModel.moveSelection(focused, delta, rows.size)
        if (next == focused) return
        focused = next
        updateHighlight()
        updateHeader()
        scrollToSelected(true)
    }

    private fun afterRowChange(row: LockScreenEditorModel.Row) {
        refreshAll()
        if (row.key == LockScreenEditorModel.KEY_SHOW_STATUS ||
            row.key == LockScreenEditorModel.KEY_SHOW_NAV
        ) {
            if (home.isLockShowing()) home.applyLockBars()
        }
        if (row.key == LockScreenEditorModel.KEY_ENABLED) {
            val enabled = LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED)
            if (!enabled && home.isLockShowing()) home.hideLockScreen()
            if (enabled && home.isLockShowing()) home.applyLockBars()
        }
    }

    // ====================================================================================
    //  Key dispatch
    // ====================================================================================

    private fun handleRepeat(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
        GarahoKey.DPAD_UP -> { moveFocus(-1); true }
        GarahoKey.DPAD_DOWN -> { moveFocus(1); true }
        GarahoKey.DPAD_LEFT -> adjustFocused(-1, repeatCount)
        GarahoKey.DPAD_RIGHT -> adjustFocused(1, repeatCount)
        else -> false
    }

    private fun adjustFocused(direction: Int, repeatCount: Int): Boolean {
        val row = rows.getOrNull(focused) ?: return false
        val kind = row.kind
        if (kind != LockScreenEditorModel.RowKind.TOGGLE &&
            kind != LockScreenEditorModel.RowKind.CHOICE &&
            kind != LockScreenEditorModel.RowKind.NUMBER
        ) return false
        val changed = LockScreenEditorModel.adjust(prefs, row, direction, repeatCount)
        if (changed) afterRowChange(row)
        return true
    }

    private fun handleShort(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK -> { activateFocused(); true }
        GarahoKey.BACK -> { cancelAndClose(); true }
        GarahoKey.SOFT_LEFT_TOP -> { openResetMenu(); true }
        GarahoKey.SOFT_LEFT_BOTTOM -> { cancelAndClose(); true }
        GarahoKey.SOFT_RIGHT_TOP -> true
        GarahoKey.SOFT_RIGHT_BOTTOM -> { saveAndClose(); true }
        else -> true
    }

    private fun activateFocused() {
        val row = rows.getOrNull(focused) ?: return
        activate(row)
    }

    private fun activate(row: LockScreenEditorModel.Row) {
        when (row.id) {
            "lock_now" -> saveAndClose(lockNow = true)
            "wall_choose" -> chooseWallpaper()
            "text_color_follow" -> {
                LockScreenEditorModel.writeInt(
                    prefs, LockScreenEditorModel.KEY_TEXT_COLOR, LockScreen.FOLLOW_THEME_TEXT
                )
                refreshAll()
            }
            "reset_all" -> openResetMenu()
            "save" -> saveAndClose()
            "cancel" -> cancelAndClose()
            else -> when (row.kind) {
                LockScreenEditorModel.RowKind.TOGGLE -> {
                    LockScreenEditorModel.toggle(prefs, row)
                    afterRowChange(row)
                }
                LockScreenEditorModel.RowKind.CHOICE -> openChoice(row)
                LockScreenEditorModel.RowKind.NUMBER -> openNumber(row)
                LockScreenEditorModel.RowKind.COLOR -> openColor(row)
                LockScreenEditorModel.RowKind.FORMAT -> openFormatMenu(row)
                LockScreenEditorModel.RowKind.QUICK_ALIGN -> row.part?.let { openQuickAlign(it) }
                LockScreenEditorModel.RowKind.RESET_PART -> row.part?.let { resetPart(it) }
                else -> Unit
            }
        }
    }

    // ====================================================================================
    //  Nested pickers / inputs / colors / text
    // ====================================================================================

    private fun openChoice(row: LockScreenEditorModel.Row) {
        val labels = choiceLabels(row)
        if (labels.isEmpty()) return
        val initial = LockScreenEditorModel.choiceValue(prefs, row).coerceIn(0, labels.lastIndex)
        OptionPickerPopup(
            activity = home,
            keyConfig = keyConfig,
            prefs = prefs,
            title = titleFor(row),
            options = labels,
            initialIndex = initial,
            surfaceColor = style.surface,
            inkColor = style.ink,
            accentColor = style.accent,
            onDismiss = {
                dialog.keyController.barrier()
                refreshAll()
            },
            onSelect = { index ->
                LockScreenEditorModel.writeChoice(prefs, row, index)
                afterRowChange(row)
            }
        ).show()
    }

    private fun openNumber(row: LockScreenEditorModel.Row) {
        val spec = LockScreenEditorModel.numericSpec(row) ?: return
        val initial = LockScreenEditorModel.readNumeric(prefs, row)
        val title = titleFor(row)
        WidgetKeypadNumberDialog(
            style = ClockDialogStyle(home, prefs, style.surface, style.ink, style.accent, style.dark),
            keyConfig = keyConfig,
            title = title,
            initial = initial,
            range = spec.range,
            step = spec.step,
            format = { value -> "$value${spec.unit}" }
        ) { value ->
            LockScreenEditorModel.writeNumericValue(prefs, row, value)
            afterRowChange(row)
        }.show()
    }

    private fun openColor(row: LockScreenEditorModel.Row) {
        when (row.id) {
            "mask_color" -> KeypadColorEditor(
                activity = home,
                prefs = prefs,
                keyConfig = keyConfig,
                title = home.getString(R.string.lock_screen_mask_color),
                initialColor = prefs.getInt(
                    LockScreenEditorModel.KEY_MASK_COLOR, LockScreenEditorModel.DEFAULT_MASK_COLOR
                ),
                defaultColor = LockScreenEditorModel.DEFAULT_MASK_COLOR,
                allowAlpha = false,
                allowFollowTheme = false,
                surfaceColor = style.surface,
                inkColor = style.ink,
                accentColor = style.accent,
                onCommit = { color ->
                    LockScreenEditorModel.writeInt(prefs, LockScreenEditorModel.KEY_MASK_COLOR, color)
                    refreshAll()
                }
            ).show()
            "text_color" -> KeypadColorEditor(
                activity = home,
                prefs = prefs,
                keyConfig = keyConfig,
                title = home.getString(R.string.lock_screen_text_color),
                initialColor = prefs.getInt(
                    LockScreenEditorModel.KEY_TEXT_COLOR, LockScreen.FOLLOW_THEME_TEXT
                ),
                defaultColor = home.ink,
                allowAlpha = true,
                allowFollowTheme = true,
                surfaceColor = style.surface,
                inkColor = style.ink,
                accentColor = style.accent,
                onCommit = { color ->
                    LockScreenEditorModel.writeInt(prefs, LockScreenEditorModel.KEY_TEXT_COLOR, color)
                    refreshAll()
                }
            ).show()
        }
    }

    /**
     * Format row: Default (empty), the curated presets, or "Custom" which opens the shared
     * keypad text page ([WeatherTextDialog]) so arbitrary SimpleDateFormat patterns remain
     * reachable without an on-screen keyboard or inline text field.
     */
    private fun openFormatMenu(row: LockScreenEditorModel.Row) {
        val key = row.key ?: return
        val presets = LockScreenEditorModel.formatPresets(key)
        val current = prefs.getString(key, "").orEmpty()
        val options = ArrayList<String>(presets.size + 2)
        options.add(home.getString(R.string.gui_s_149))
        options.addAll(presets)
        options.add(home.getString(R.string.gui_s_330))
        val initial = LockScreenEditorModel.formatMenuInitial(current, presets)
            .coerceIn(0, options.lastIndex)
        OptionPickerPopup(
            activity = home,
            keyConfig = keyConfig,
            prefs = prefs,
            title = titleFor(row),
            options = options,
            initialIndex = initial,
            surfaceColor = style.surface,
            inkColor = style.ink,
            accentColor = style.accent,
            onDismiss = {
                dialog.keyController.barrier()
                refreshAll()
            },
            onSelect = { index ->
                when {
                    index == 0 -> {
                        LockScreenEditorModel.writeText(prefs, key, "")
                        refreshAll()
                    }
                    index in 1..presets.size -> {
                        LockScreenEditorModel.writeText(prefs, key, presets[index - 1])
                        refreshAll()
                    }
                    else -> openFormatText(row)
                }
            }
        ).show()
    }

    private fun openFormatText(row: LockScreenEditorModel.Row) {
        val key = row.key ?: return
        WeatherTextDialog(
            style = WeatherKeypadStyle(home, prefs, style.surface, style.ink, style.accent),
            keyConfig = keyConfig,
            title = titleFor(row),
            hint = home.getString(formatHintRes(key)),
            initial = prefs.getString(key, "").orEmpty(),
            multiLine = true,
            password = false,
            maxLength = MAX_FORMAT_LENGTH,
            onApply = { raw ->
                LockScreenEditorModel.writeText(prefs, key, raw.take(MAX_FORMAT_LENGTH))
                refreshAll()
            }
        ).show()
    }

    private fun openQuickAlign(part: String) {
        previewView.selectedPart = part
        previewView.invalidate()
        val options = (0 until LockScreenEditorModel.QUICK_ALIGN_COUNT).map(::quickAlignLabel)
        OptionPickerPopup(
            activity = home,
            keyConfig = keyConfig,
            prefs = prefs,
            title = home.getString(R.string.lock_screen_quick_align) + " · " + partLabel(part),
            options = options,
            initialIndex = 0,
            surfaceColor = style.surface,
            inkColor = style.ink,
            accentColor = style.accent,
            onDismiss = {
                dialog.keyController.barrier()
                refreshAll()
            },
            onSelect = { index ->
                val target = LockScreenEditorModel.quickAlignTarget(index)
                if (target != null) {
                    previewView.selectedPart = part
                    // The existing renderer computes the current edited rectangles and applies
                    // the same edge/centre alignment (incl. date-follow for the time element).
                    previewView.alignPart(part, target.first, target.second)
                }
                refreshAll()
            }
        ).show()
    }

    private fun resetPart(part: String) {
        previewView.selectedPart = part
        LockScreenEditorModel.resetPart(prefs, part)
        previewView.invalidate()
        refreshAll()
        home.toast(R.string.lock_screen_part_reset_done)
    }

    private fun chooseWallpaper() {
        if (!LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_CUSTOM_WALL)) {
            // The old screen only showed "Choose image" while the custom-wall switch was on;
            // with a keypad row always present, selecting it turns that switch on for you.
            LockScreenEditorModel.writeBool(prefs, LockScreenEditorModel.KEY_CUSTOM_WALL, true)
            refreshAll()
        }
        wallpaperPending = true
        home.chooseLockWallpaper()
    }

    /**
     * Reset uses the shared keypad ContextMenuDialog without an extra confirmation layer:
     * it only updates this editor's unsaved draft (still cancellable until Save) and confirms
     * with a toast.
     */
    private fun openResetMenu() {
        ContextMenuDialog(
            home,
            keyConfig,
            home.getString(R.string.lock_screen_title),
            null,
            style.surface,
            style.ink,
            style.accent,
            onDismissCallback = {
                dialog.keyController.barrier()
                refreshAll()
            }
        ).add(
            home.getString(R.string.lock_screen_reset),
            destructive = true
        ) {
            LockScreenEditorModel.resetAll(prefs)
            if (home.isLockShowing()) home.hideLockScreen()
            previewView.loadWall()
            previewView.invalidate()
            refreshAll()
            home.toast(R.string.lock_screen_reset_done)
        }.add(home.getString(R.string.z_cancel)) {
            // Dismissing the menu is the cancel action.
        }.show()
    }

    // ====================================================================================
    //  Save / cancel / lifecycle
    // ====================================================================================

    /**
     * Save keeps the already-written draft, records the opened snapshot for "Restore previous
     * version", closes the editor (and the settings stack when a lock screen must appear) and
     * acknowledges with the shared "Saved" toast.
     *
     * [lockNow] is the "Lock now" row: it locks even if the enable switch is off. A normal
     * Save locks when the enable switch flipped from off to on, matching the old screen's
     * "Turning this on locks immediately" hint without breaking Cancel rollback.
     */
    private fun saveAndClose(lockNow: Boolean = false) {
        if (finished) return
        finished = true
        saved = true
        val lockAfter = lockNow || LockScreenEditorModel.newlyEnabled(snapshot, prefs)
        if (openedPrefs.isNotEmpty()) SettingsHistory.record(home, openedPrefs)
        if (lockAfter) {
            // The lock page lives on the Home root behind any Dialog window (Settings, this
            // editor, ...). Clear the tracked modal stack first so the lock page is visible.
            GlobalHomeNavigator.dismissAllScreens()
            if (dialog.isShowing) dialog.dismiss()
        } else {
            dialog.dismiss()
        }
        home.refreshLockScreen()
        if (home.isLockShowing()) home.applyLockBars()
        if (!lockAfter) home.toast(R.string.gui_s_297)
        if (lockAfter) {
            home.board.post {
                if (!home.isFinishing && !home.isDestroyed && !home.isLockShowing()) {
                    home.showLockScreen()
                }
            }
        }
    }

    /** Cancel / Back / hang-up: roll the complete draft back and close. */
    private fun cancelAndClose(notify: Boolean = true) {
        if (finished) {
            if (dialog.isShowing) dialog.dismiss()
            return
        }
        finished = true
        saved = false
        rollback()
        dialog.dismiss()
        if (notify) home.toast(R.string.gui_s_197)
    }

    private fun rollback() {
        if (rolledBack) return
        rolledBack = true
        LockScreenEditorModel.restore(prefs, snapshot)
        if (::previewView.isInitialized) {
            previewView.loadWall()
            previewView.invalidate()
        }
        home.refreshLockScreen()
        if (home.isLockShowing()) home.applyLockBars()
    }

    private fun handleDismiss() {
        if (!saved) rollback()
        dialog.keyController.barrier()
    }

    /**
     * Returning focus means a nested picker / numeric / text / color dialog just closed, or
     * the system wallpaper picker returned. Refresh values + barrier, and reload the preview
     * wallpaper once the asynchronous lock-wall copy from Home's 541 result has landed.
     */
    private fun onFocusReturned() {
        if (finished) return
        dialog.keyController.barrier()
        if (::scrollView.isInitialized) refreshAll()
        if (wallpaperPending && ::previewView.isInitialized) {
            wallpaperPending = false
            previewView.loadWall()
            val retry = Runnable { if (!finished && dialog.isShowing) previewView.loadWall() }
            previewView.postDelayed(retry, WALL_RELOAD_DELAY_MS)
            previewView.postDelayed(retry, WALL_RELOAD_RETRY_MS)
        }
    }

    private fun syncSoftkeys() {
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftTop = home.getString(R.string.settings_section_reset),
                leftBottom = home.getString(R.string.z_cancel),
                center = home.getString(R.string.gui_s_034),
                rightTop = "",
                rightBottom = home.getString(R.string.z_save)
            )
        )
    }
}
