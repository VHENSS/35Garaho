package zes.grh.garaho

import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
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
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import zes.grh.widget.WidgetFonts
import kotlin.math.roundToInt

/**
 * Full-screen, 100% physical-keypad Global Font & Weight screen.
 *
 * Fixed entry signature for the coordinator:
 * `FontEditorDialog(home, keyConfig, prefs = home.p).show()`
 *
 * Structure (one vertical list, one focus at a time):
 *  - Global font family: bundled VHENSSans (`font=0`), System default (`font=1`) and the
 *    imported TTF/OTF file (`font=2`, only offered while `File(filesDir, "font")` exists).
 *  - Global font weight: `font.weight` 0..5 = Thin, Light, Regular, Medium, Bold, Black.
 *    Weight applies to the bundled VHENSSans faces only; another family keeps the saved
 *    value and the screen says so explicitly.
 *  - Live preview card: renders the localized sample with the focused row's real face
 *    (global family + weight, or the focused per-component role's resolved face).
 *  - Custom font file: import via ACTION_OPEN_DOCUMENT request 401, reset custom font
 *    (deletes the file, back to bundled), restore default fonts (clears `font` and
 *    `font.weight`; per-component choices stay untouched).
 *  - Per-component fonts: all 12 [WidgetFonts] roles, each with GLOBAL/BUNDLED/SANS/SERIF/
 *    MONO/IMPORTED and its `widgets.font.<widget>.<part>` preference, plus "all follow global".
 *
 * Input: D-pad Up/Down moves across 0..lastIndex with wrap-around, long-press repeat and
 * auto-scroll; Left/Right changes the focused value; OK opens the family/weight/role
 * picker, starts the import or asks to confirm a reset; Back steps back one level. All
 * state changes are persisted and applied immediately (`home.font`, `home.loadFont`,
 * `home.prepare` + `home.board.invalidate`). The dialog is a [KeypadDialog], so hardware
 * hang-up / home navigation and the shared window corners are inherited, and the
 * [SoftkeyBarView] keeps APP_CUSTOM and OEM_NATIVE labels in sync.
 */
internal class FontEditorDialog(
    private val home: Home,
    private val keyConfig: KeyConfig,
    private val prefs: SharedPreferences = home.p
) {
    private companion object {
        const val FONT_IMPORT_REQUEST = 401
        const val FOCUS_MAX_HEIGHT_DP = 40
        const val IMPORT_POLL_MS_1 = 300L
        const val IMPORT_POLL_MS_2 = 750L
        const val IMPORT_POLL_MS_3 = 1400L
        const val IMPORT_CLOSE_POLL_MS_1 = 250L
        const val IMPORT_CLOSE_POLL_MS_2 = 700L
        const val IMPORT_CLOSE_POLL_MS_3 = 1300L
    }

    private enum class Screen { MAIN, FAMILY, WEIGHT, ROLE, CONFIRM }

    private enum class ConfirmAction { RESET_CUSTOM, RESTORE_DEFAULTS, RESET_ROLES }

    private class MainRowView(
        val root: LinearLayout,
        val marker: TextView,
        val title: TextView,
        val value: TextView,
        val arrow: TextView
    )

    private class PickerRowView(
        val root: LinearLayout,
        val marker: TextView,
        val title: TextView,
        val detail: TextView,
        val sample: TextView,
        val radio: Md2RadioView
    )

    private val density = home.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()

    private val sysNight = (home.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val surface = tokens.surface
    private val ink = tokens.ink
    private val dark = tokens.dark
    private val accent = tokens.accent
    private val followHome = tokens.followHome
    private val pageBackground = if (followHome) Color.TRANSPARENT else surface
    private val focusPalette = DialogFocus.palette(surface, accent, ink, dark)
    private val dangerPalette = DialogFocus.palette(surface, 0xFFDC2626.toInt(), ink, dark)
    private val accentText = DialogFocus.ensureContrast(accent, surface, 4.5)
    private val dangerText = DialogFocus.ensureContrast(0xFFEF4444.toInt(), surface, 4.5)
    private val warningText = DialogFocus.ensureContrast(0xFFF59E0B.toInt(), surface, 4.5)
    private val secondary = ColorUtils.setAlphaComponent(ink, 190)
    private val dim = ColorUtils.setAlphaComponent(ink, 150)
    private val focusCorner = minOf(DialogCorners.radiusPx(prefs, density), dp(FOCUS_MAX_HEIGHT_DP) * 0.5f)

    // ---- transient UI state ------------------------------------------------------------
    private var screen = Screen.MAIN
    private var mainIndex = 0
    private var mainGlide: FocusGlideOverlay? = null
    private var mainGlideReady = false
    private var pickerIndex = 0
    private var pickerOptions: List<Int> = emptyList()
    private var pickerRole: FontEditorModel.Role? = null
    private var confirmIndex = 0
    private var pendingConfirm: ConfirmAction? = null
    private var importPending = false
    private var windowFeatureRequested = false

    // ---- views -------------------------------------------------------------------------
    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var hintView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var mainBox: LinearLayout
    private lateinit var pickerBox: LinearLayout
    private lateinit var confirmBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView
    private lateinit var weightNote: TextView
    private lateinit var familyNote: TextView
    private lateinit var rolesSummary: TextView
    private lateinit var previewCard: LinearLayout
    private lateinit var previewSampleA: TextView
    private lateinit var previewSampleJa: TextView
    private lateinit var previewSampleEn: TextView
    private lateinit var previewSampleB: TextView
    private lateinit var previewScope: TextView

    private val mainRowViews = arrayOfNulls<MainRowView>(FontEditorModel.ROW_COUNT)
    private val pickerViews = ArrayList<PickerRowView>()
    private val confirmViews = ArrayList<TextView>()

    private val dialog = object : KeypadDialog(home, keyConfig, prefs) {
        override fun onBackPressed() {
            handleBack()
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
        dialog.setOnDismissListener { dialog.keyController.barrier() }
    }

    /** Shows the dialog. Safe to call on a fresh instance; calling twice while open is a no-op. */
    fun show() {
        if (dialog.isShowing) return
        if (!windowFeatureRequested) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            windowFeatureRequested = true
        }
        screen = Screen.MAIN
        mainIndex = 0
        pickerIndex = 0
        pickerOptions = emptyList()
        pickerRole = null
        confirmIndex = 0
        pendingConfirm = null
        importPending = false
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surface)
        dialog.bindSoftkeyBar(softBar)
        switchTo(Screen.MAIN)
        PanelMotion.applyInstant(dialog)
        home.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
    }

    /** Closes the dialog (all accepted changes are already persisted and applied). */
    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    // ====================================================================================
    //  View construction
    // ====================================================================================

    private fun buildUi() {
        root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }

        val header = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
        }
        titleView = TextView(home).apply {
            textSize = 18f
            setTextColor(ink)
            setTypeface(FontManager.current, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val titleRow = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        }
        hintView = TextView(home).apply {
            textSize = 11f
            typeface = FontManager.current
            setTextColor(secondary)
            setPadding(0, dp(4), 0, 0)
            maxLines = 3
            setLineSpacing(0f, 1.08f)
        }
        header.addView(titleRow, LinearLayout.LayoutParams(-1, -2))
        header.addView(hintView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        // The live preview stays pinned above the scrolling list so every focus change
        // (global family, six weights or any per-component role) is visible immediately.
        root.addView(
            buildPreviewCard(),
            LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(10), dp(4), dp(10), dp(6))
            }
        )

        stack = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        mainBox = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(18))
            DialogFocus.blockDescendantFocus(this)
        }
        pickerBox = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(16))
            visibility = View.GONE
            DialogFocus.blockDescendantFocus(this)
        }
        confirmBox = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(16))
            visibility = View.GONE
            DialogFocus.blockDescendantFocus(this)
        }
        // Shared Focus Glide card behind the main rows (same layer language as Settings/
        // MotionDialog/ControlCenter); picker/confirm screens keep their own list highlight.
        val overlay = FocusGlideOverlay(home)
        mainGlide = overlay
        val mainFrame = FrameLayout(home).apply {
            addView(overlay, FrameLayout.LayoutParams(-1, -1))
            addView(mainBox, FrameLayout.LayoutParams(-1, -2))
        }
        stack.addView(mainFrame, LinearLayout.LayoutParams(-1, -2))
        stack.addView(pickerBox, LinearLayout.LayoutParams(-1, -2))
        stack.addView(confirmBox, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(home).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(stack, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scrollView.viewTreeObserver.addOnScrollChangedListener {
            if (screen == Screen.MAIN) runCatching { mainGlide?.followScroll() }
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(home, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surface, ink, accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))

        buildMainRows()
    }

    private fun sectionHeader(text: String): TextView = TextView(home).apply {
        this.text = text
        textSize = 11.5f
        setTypeface(FontManager.current, Typeface.BOLD)
        setTextColor(accentText)
        setPadding(dp(10), dp(13), dp(10), dp(4))
    }

    private fun subHeader(text: String): TextView = TextView(home).apply {
        this.text = text
        textSize = 12f
        setTypeface(FontManager.current, Typeface.BOLD)
        setTextColor(ink)
        setPadding(dp(10), dp(8), dp(10), dp(2))
    }

    private fun noteView(text: String): TextView = TextView(home).apply {
        this.text = text
        textSize = 11.5f
        typeface = FontManager.current
        setTextColor(dim)
        setPadding(dp(26), 0, dp(10), dp(8))
        setLineSpacing(0f, 1.1f)
    }

    private fun buildMainRows() {
        mainGlideReady = false
        mainGlide?.clearTarget()
        mainBox.removeAllViews()
        for (i in mainRowViews.indices) mainRowViews[i] = null

        mainBox.addView(sectionHeader(home.getString(R.string.garaho_font_editor_section_global)))
        addMainRow(FontEditorModel.ROW_FAMILY)
        addMainRow(FontEditorModel.ROW_WEIGHT)

        weightNote = noteView("")
        mainBox.addView(weightNote, LinearLayout.LayoutParams(-1, -2))
        familyNote = noteView("").apply { visibility = View.GONE }
        mainBox.addView(familyNote, LinearLayout.LayoutParams(-1, -2))

        mainBox.addView(sectionHeader(home.getString(R.string.garaho_font_editor_section_custom)))
        addMainRow(FontEditorModel.ROW_IMPORT)
        mainBox.addView(
            noteView(home.getString(R.string.garaho_font_editor_import_note)),
            LinearLayout.LayoutParams(-1, -2)
        )
        addMainRow(FontEditorModel.ROW_RESET_CUSTOM)
        addMainRow(FontEditorModel.ROW_RESTORE_DEFAULTS)

        mainBox.addView(sectionHeader(home.getString(R.string.garaho_font_editor_section_components)))
        mainBox.addView(noteView(home.getString(R.string.widget_fonts_intro)), LinearLayout.LayoutParams(-1, -2))
        mainBox.addView(noteView(home.getString(R.string.widget_fonts_clock_note)), LinearLayout.LayoutParams(-1, -2))
        rolesSummary = TextView(home).apply {
            textSize = 11.5f
            setTypeface(FontManager.current, Typeface.BOLD)
            setTextColor(accentText)
            setPadding(dp(26), 0, dp(10), dp(4))
        }
        mainBox.addView(rolesSummary, LinearLayout.LayoutParams(-1, -2))

        var index = FontEditorModel.ROW_FIRST_ROLE
        for ((widget, roles) in WidgetFonts.parts) {
            mainBox.addView(subHeader(widgetNameLabel(widget)), LinearLayout.LayoutParams(-1, -2))
            repeat(roles.size) {
                addMainRow(index)
                index++
            }
        }
        addMainRow(FontEditorModel.ROW_RESET_ROLES)

        refreshMainValues()
        updateMainHighlight()
        // Row heights are measured after this pass; snap the glide card to the real bounds.
        scrollView.post { if (screen == Screen.MAIN) updateMainHighlight() }
    }

    private fun addMainRow(index: Int) {
        if (index !in FontEditorModel.rows.indices) return
        val marker = TextView(home).apply {
            textSize = 12f
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setTextColor(focusPalette.indicator)
        }
        val title = TextView(home).apply {
            textSize = 14f
            typeface = FontManager.current
            setTextColor(ink)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        val value = TextView(home).apply {
            textSize = 12.5f
            typeface = FontManager.current
            setTextColor(secondary)
            gravity = Gravity.END
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, 0, 0)
            maxWidth = dp(140)
        }
        val arrow = TextView(home).apply {
            text = "›"
            textSize = 16f
            typeface = FontManager.current
            setTextColor(dim)
            setPadding(dp(4), 0, 0, 0)
        }
        val rowRoot = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(9), dp(8), dp(9))
            minimumHeight = dp(48)
            setOnClickListener {
                if (screen == Screen.MAIN && index in FontEditorModel.rows.indices) {
                    mainIndex = index
                    updateMainHighlight()
                    updateHeader()
                    activateMain()
                }
            }
            DialogFocus.stripNativeFocus(this)
        }
        rowRoot.addView(marker, LinearLayout.LayoutParams(dp(16), -2))
        rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(value, LinearLayout.LayoutParams(-2, -2))
        rowRoot.addView(arrow, LinearLayout.LayoutParams(-2, -2))
        mainRowViews[index] = MainRowView(rowRoot, marker, title, value, arrow)
        mainBox.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
    }

    private fun buildPreviewCard(): View {
        previewCard = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val previewLabel = TextView(home).apply {
            text = home.getString(R.string.garaho_font_editor_section_preview)
            textSize = 10.5f
            setTypeface(FontManager.current, Typeface.BOLD)
            setTextColor(accentText)
            setPadding(0, 0, 0, dp(4))
        }
        previewSampleA = TextView(home).apply {
            text = home.getString(R.string.garaho_font_editor_preview_sample)
            textSize = 16f
            setTextColor(ink)
            setLineSpacing(0f, 1.08f)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
        }
        previewSampleJa = TextView(home).apply {
            text = home.getString(R.string.garaho_font_editor_preview_sample_ja)
            textSize = 12f
            setTextColor(ink)
            setLineSpacing(0f, 1.05f)
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        }
        previewSampleEn = TextView(home).apply {
            text = home.getString(R.string.garaho_font_editor_preview_sample_en)
            textSize = 11.5f
            setTextColor(secondary)
            setLineSpacing(0f, 1.05f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        }
        previewSampleB = TextView(home).apply {
            text = home.getString(R.string.garaho_font_editor_preview_digits)
            textSize = 12f
            typeface = FontManager.current
            setTextColor(secondary)
            setPadding(0, dp(4), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        previewScope = TextView(home).apply {
            textSize = 10.5f
            typeface = FontManager.current
            setTextColor(dim)
            setPadding(0, dp(5), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        previewCard.addView(previewLabel, LinearLayout.LayoutParams(-1, -2))
        previewCard.addView(previewSampleA, LinearLayout.LayoutParams(-1, -2))
        previewCard.addView(previewSampleJa, LinearLayout.LayoutParams(-1, -2))
        previewCard.addView(previewSampleEn, LinearLayout.LayoutParams(-1, -2))
        previewCard.addView(previewSampleB, LinearLayout.LayoutParams(-1, -2))
        previewCard.addView(previewScope, LinearLayout.LayoutParams(-1, -2))
        return previewCard
    }

    // ====================================================================================
    //  Main-screen labels and live preview
    // ====================================================================================

    private fun customAvailable(): Boolean = FontEditorModel.hasCustomFont(home.filesDir)

    private fun familyLabel(family: Int): String = home.getString(
        when (family) {
            FontEditorModel.FAMILY_SYSTEM -> R.string.garaho_font_editor_family_system
            FontEditorModel.FAMILY_CUSTOM -> R.string.garaho_font_editor_family_custom
            else -> R.string.garaho_font_editor_family_bundled
        }
    )

    private fun familyDetail(family: Int): String = home.getString(
        when (family) {
            FontEditorModel.FAMILY_SYSTEM -> R.string.garaho_font_editor_family_system_detail
            FontEditorModel.FAMILY_CUSTOM -> R.string.garaho_font_editor_family_custom_detail
            else -> R.string.garaho_font_editor_family_bundled_detail
        }
    )

    private fun weightNameRes(weight: Int): Int = when (weight.coerceIn(0, FontEditorModel.WEIGHT_COUNT - 1)) {
        0 -> R.string.garaho_font_editor_weight_0
        1 -> R.string.garaho_font_editor_weight_1
        2 -> R.string.garaho_font_editor_weight_2
        3 -> R.string.garaho_font_editor_weight_3
        4 -> R.string.garaho_font_editor_weight_4
        else -> R.string.garaho_font_editor_weight_5
    }

    private fun weightLabel(weight: Int): String = home.getString(weightNameRes(weight))

    private fun widgetNameRes(widget: String): Int = when (widget) {
        "calendar" -> R.string.widget_fonts_calendar
        "weather" -> R.string.widget_fonts_weather
        "alarm" -> R.string.widget_fonts_alarm
        else -> R.string.widget_fonts_music
    }

    private fun partNameRes(widget: String, part: String): Int = when ("$widget.$part") {
        "calendar.title" -> R.string.widget_fonts_cal_title
        "calendar.weekday" -> R.string.widget_fonts_cal_weekday
        "calendar.day" -> R.string.widget_fonts_cal_day
        "calendar.agenda" -> R.string.widget_fonts_cal_agenda
        "weather.value" -> R.string.widget_fonts_wx_value
        "weather.city" -> R.string.widget_fonts_wx_city
        "weather.status" -> R.string.widget_fonts_wx_status
        "weather.details" -> R.string.widget_fonts_wx_details
        "alarm.time" -> R.string.widget_fonts_alarm_time
        "alarm.weekday" -> R.string.widget_fonts_alarm_weekday
        "alarm.countdown" -> R.string.widget_fonts_alarm_countdown
        else -> R.string.widget_fonts_music_caption
    }

    private fun widgetNameLabel(widget: String): String = home.getString(widgetNameRes(widget))

    private fun partLabel(role: FontEditorModel.Role): String =
        home.getString(partNameRes(role.widget, role.part))

    private fun roleLabel(role: FontEditorModel.Role?): String =
        if (role == null) "" else widgetNameLabel(role.widget) + " · " + partLabel(role)

    private fun roleOptionLabel(option: Int): String = home.getString(
        when (option.coerceIn(0, FontEditorModel.ROLE_OPTION_COUNT - 1)) {
            WidgetFonts.BUNDLED -> R.string.widget_fonts_builtin
            WidgetFonts.SANS -> R.string.widget_fonts_sans
            WidgetFonts.SERIF -> R.string.widget_fonts_serif
            WidgetFonts.MONO -> R.string.widget_fonts_mono
            WidgetFonts.IMPORTED ->
                if (FontManager.imported != null) R.string.widget_fonts_imported
                else R.string.widget_fonts_imported_missing
            else -> R.string.widget_fonts_follow
        }
    )

    private fun titleFor(row: FontEditorModel.Row): String = when (row.kind) {
        FontEditorModel.RowKind.FAMILY -> home.getString(R.string.garaho_font_editor_family)
        FontEditorModel.RowKind.WEIGHT -> home.getString(R.string.garaho_font_editor_weight)
        FontEditorModel.RowKind.IMPORT -> home.getString(R.string.garaho_font_editor_import)
        FontEditorModel.RowKind.RESET_CUSTOM -> home.getString(R.string.garaho_font_editor_reset_custom)
        FontEditorModel.RowKind.RESTORE_DEFAULTS -> home.getString(R.string.garaho_font_editor_restore_defaults)
        FontEditorModel.RowKind.ROLE -> roleLabel(row.role)
        FontEditorModel.RowKind.RESET_ROLES -> home.getString(R.string.garaho_font_editor_reset_roles)
    }

    private fun valueFor(row: FontEditorModel.Row, family: Int, weight: Int): String = when (row.kind) {
        FontEditorModel.RowKind.FAMILY -> familyLabel(family)
        FontEditorModel.RowKind.WEIGHT -> home.getString(
            R.string.garaho_font_editor_weight_value,
            weightLabel(weight), weight + 1, FontEditorModel.WEIGHT_COUNT
        )
        FontEditorModel.RowKind.ROLE -> row.role?.let {
            roleOptionLabel(FontEditorModel.roleOption(prefs, it))
        } ?: ""
        else -> ""
    }

    private fun refreshMainValues() {
        if (mainRowViews[0] == null) return
        val custom = customAvailable()
        val rawFamily = prefs.getInt(FontEditorModel.KEY_FAMILY, FontEditorModel.DEFAULT_FAMILY)
        val family = FontEditorModel.readFamily(prefs, custom)
        val weight = FontEditorModel.readWeight(prefs)
        for (i in 0 until FontEditorModel.ROW_COUNT) {
            val row = FontEditorModel.rows[i]
            val view = mainRowViews[i] ?: continue
            view.title.text = titleFor(row)
            view.value.text = valueFor(row, family, weight)
        }

        val bundled = FontEditorModel.weightAppliesTo(family)
        weightNote.text = home.getString(
            if (bundled) R.string.garaho_font_editor_weight_hint_bundled
            else R.string.garaho_font_editor_weight_hint_other
        )
        weightNote.setTextColor(if (bundled) dim else warningText)

        val missingCustom = rawFamily == FontEditorModel.FAMILY_CUSTOM && !custom
        familyNote.visibility = if (missingCustom) View.VISIBLE else View.GONE
        if (missingCustom) {
            familyNote.text = home.getString(R.string.garaho_font_editor_custom_missing_note)
            familyNote.setTextColor(warningText)
        }

        var overridden = 0
        for (role in FontEditorModel.roles) {
            if (FontEditorModel.roleOption(prefs, role) != WidgetFonts.GLOBAL) overridden++
        }
        rolesSummary.text = home.getString(R.string.garaho_font_editor_roles_summary, overridden)
    }

    private fun updateMainHighlight() {
        val useGlide = mainGlide != null
        for (i in 0 until FontEditorModel.ROW_COUNT) {
            val view = mainRowViews[i] ?: continue
            val focused = i == mainIndex
            if (useGlide) view.root.background = null
            else DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, density)
            view.marker.text = ""
            view.marker.setTextColor(focusPalette.indicator)
            view.title.setTextColor(if (focused) focusPalette.content else ink)
            view.title.setTypeface(FontManager.current, if (focused) Typeface.BOLD else Typeface.NORMAL)
            view.value.setTextColor(if (focused) focusPalette.content else secondary)
            view.arrow.setTextColor(if (focused) focusPalette.content else dim)
        }
        val selectedView = mainRowViews.getOrNull(mainIndex)?.root
        if (useGlide && selectedView != null) {
            val measured = selectedView.height > 0
            val cfg = FocusAndLayerConfig(prefs)
            val animate = mainGlideReady && measured && cfg.animFocusMove && !cfg.lowPerfMode &&
                !prefs.getBoolean("motion.allOff", false)
            mainGlide?.focusOn(selectedView, focusPalette, focusCorner, cfg.focusAnimDurationMs, animate)
            if (measured) mainGlideReady = true
        }
        updatePreview()
    }

    /**
     * Renders the localized sample with the face that the current focus actually resolves to:
     * the focused main row (global family + `font.weight`, or that per-component role), the
     * highlighted family/weight/role picker option, or the applied global face on a confirm
     * screen. [FontManager.typefaceFor] and the picker sample faces use the already-cached
     * Typefaces, so the preview changes on the same key press while Home.loadFont() reloads
     * in the background.
     */
    private fun updatePreview() {
        if (!::previewSampleA.isInitialized) return
        val custom = customAvailable()
        val family = FontEditorModel.readFamily(prefs, custom)
        val weight = FontEditorModel.readWeight(prefs)
        val globalFace = FontManager.typefaceFor(family, weight)
        var face = globalFace
        var scope: String
        when (screen) {
            Screen.MAIN -> {
                val row = FontEditorModel.rows.getOrNull(mainIndex)
                val role = row?.takeIf { it.kind == FontEditorModel.RowKind.ROLE }?.role
                if (role != null) {
                    face = WidgetFonts.resolve(prefs, role.widget, role.part, globalFace)
                    scope = home.getString(
                        R.string.garaho_font_editor_preview_scope_role,
                        widgetNameLabel(role.widget), partLabel(role),
                        roleOptionLabel(FontEditorModel.roleOption(prefs, role))
                    )
                } else {
                    scope = home.getString(
                        R.string.garaho_font_editor_preview_scope_global,
                        familyLabel(family), weightLabel(weight)
                    )
                }
            }
            Screen.FAMILY -> {
                val option = pickerOptions.getOrNull(pickerIndex)
                if (option != null) face = FontManager.typefaceFor(option, weight)
                scope = home.getString(
                    R.string.garaho_font_editor_preview_scope_global,
                    familyLabel(option ?: family), weightLabel(weight)
                )
            }
            Screen.WEIGHT -> {
                val option = pickerOptions.getOrNull(pickerIndex)
                if (option != null) face = FontManager.typefaceFor(family, option)
                scope = home.getString(
                    R.string.garaho_font_editor_preview_scope_global,
                    familyLabel(family), weightLabel(option ?: weight)
                )
            }
            Screen.ROLE -> {
                val option = pickerOptions.getOrNull(pickerIndex)
                val role = pickerRole
                if (role != null && option != null) {
                    face = roleOptionFace(option, globalFace)
                    scope = home.getString(
                        R.string.garaho_font_editor_preview_scope_role,
                        widgetNameLabel(role.widget), partLabel(role), roleOptionLabel(option)
                    )
                } else {
                    scope = home.getString(
                        R.string.garaho_font_editor_preview_scope_global,
                        familyLabel(family), weightLabel(weight)
                    )
                }
            }
            Screen.CONFIRM -> {
                scope = home.getString(
                    R.string.garaho_font_editor_preview_scope_global,
                    familyLabel(family), weightLabel(weight)
                )
            }
        }
        previewSampleA.typeface = face
        previewSampleJa.typeface = face
        previewSampleEn.typeface = face
        previewSampleB.typeface = face
        previewScope.text = scope
    }

    // ====================================================================================
    //  Picker screens (family / weight / per-component role)
    // ====================================================================================

    private fun openFamilyPicker() {
        val custom = customAvailable()
        pickerRole = null
        pickerOptions = FontEditorModel.familyOptions(custom)
        pickerIndex = FontEditorModel.familyOptionIndex(FontEditorModel.readFamily(prefs, custom), custom)
        switchTo(Screen.FAMILY)
    }

    private fun openWeightPicker() {
        pickerRole = null
        pickerOptions = (0 until FontEditorModel.WEIGHT_COUNT).toList()
        pickerIndex = FontEditorModel.readWeight(prefs)
        switchTo(Screen.WEIGHT)
    }

    private fun openRolePicker(role: FontEditorModel.Role) {
        pickerRole = role
        pickerOptions = (0 until FontEditorModel.ROLE_OPTION_COUNT).toList()
        pickerIndex = FontEditorModel.roleOption(prefs, role)
        switchTo(Screen.ROLE)
    }

    private fun movePicker(delta: Int) {
        pickerIndex = FontEditorModel.moveSelection(pickerIndex, delta, pickerOptions.size)
        updatePickerHighlight()
        updateHeader()
        scrollToSelected(true)
    }

    private fun appliedPickerOption(): Int = when (screen) {
        Screen.FAMILY -> FontEditorModel.readFamily(prefs, customAvailable())
        Screen.WEIGHT -> FontEditorModel.readWeight(prefs)
        Screen.ROLE -> pickerRole?.let { FontEditorModel.roleOption(prefs, it) } ?: 0
        else -> -1
    }

    /** Face used for the little sample glyph of a picker row (tries the option, not the pref). */
    private fun roleOptionFace(option: Int, global: Typeface): Typeface = when (option) {
        WidgetFonts.BUNDLED -> FontManager.original ?: global
        WidgetFonts.SANS -> Typeface.SANS_SERIF
        WidgetFonts.SERIF -> Typeface.SERIF
        WidgetFonts.MONO -> Typeface.MONOSPACE
        WidgetFonts.IMPORTED -> FontManager.imported ?: global
        else -> global
    }

    private fun rebuildPicker() {
        pickerViews.clear()
        pickerBox.removeAllViews()
        val applied = appliedPickerOption()
        val globalFace = FontManager.typefaceFor(
            FontEditorModel.readFamily(prefs, customAvailable()),
            FontEditorModel.readWeight(prefs)
        )
        val role = pickerRole
        for ((i, option) in pickerOptions.withIndex()) {
            val title: String
            val detail: String
            val sampleFace: Typeface
            when (screen) {
                Screen.FAMILY -> {
                    title = familyLabel(option)
                    detail = familyDetail(option)
                    sampleFace = FontManager.typefaceFor(option, FontEditorModel.readWeight(prefs))
                }
                Screen.WEIGHT -> {
                    title = weightLabel(option)
                    detail = FontEditorModel.weightFile(option)
                    sampleFace = FontManager.typefaceFor(FontEditorModel.FAMILY_BUNDLED, option)
                }
                else -> {
                    title = roleOptionLabel(option)
                    detail = ""
                    sampleFace = if (role != null) roleOptionFace(option, globalFace) else globalFace
                }
            }
            val view = buildPickerRow(i, title, detail, sampleFace, option == applied)
            pickerViews.add(view)
            pickerBox.addView(view.root, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) })
        }
        updatePickerHighlight()
    }

    private fun buildPickerRow(
        index: Int,
        title: String,
        detail: String,
        sampleFace: Typeface,
        checked: Boolean
    ): PickerRowView {
        val marker = TextView(home).apply {
            textSize = 12f
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setTextColor(focusPalette.indicator)
        }
        val rowTitle = TextView(home).apply {
            text = title
            textSize = 14f
            typeface = FontManager.current
            setTextColor(ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val rowDetail = TextView(home).apply {
            text = detail
            textSize = 10.5f
            typeface = FontManager.current
            setTextColor(dim)
            setPadding(0, dp(2), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (detail.isEmpty()) View.GONE else View.VISIBLE
        }
        val textBox = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            addView(rowTitle, LinearLayout.LayoutParams(-1, -2))
            addView(rowDetail, LinearLayout.LayoutParams(-1, -2))
        }
        val sample = TextView(home).apply {
            text = "Aa"
            textSize = 20f
            typeface = sampleFace
            setTextColor(ink)
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(4), 0)
            includeFontPadding = false
        }
        val radio = Md2RadioView(home).apply {
            applyColors(accentText, ink)
            selectedState = checked
        }
        val rowRoot = LinearLayout(home).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            minimumHeight = dp(46)
            setOnClickListener {
                if (screen == Screen.FAMILY || screen == Screen.WEIGHT || screen == Screen.ROLE) {
                    pickerIndex = index
                    updatePickerHighlight()
                    updateHeader()
                    activatePicker()
                }
            }
            DialogFocus.stripNativeFocus(this)
        }
        rowRoot.addView(marker, LinearLayout.LayoutParams(dp(16), -2))
        rowRoot.addView(textBox, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(sample, LinearLayout.LayoutParams(-2, -2))
        rowRoot.addView(radio, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
        return PickerRowView(rowRoot, marker, rowTitle, rowDetail, sample, radio)
    }

    private fun updatePickerHighlight() {
        val applied = appliedPickerOption()
        for (i in pickerViews.indices) {
            val view = pickerViews[i]
            val focused = i == pickerIndex
            DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, density)
            view.marker.text = ""
            view.marker.setTextColor(focusPalette.indicator)
            view.title.setTextColor(if (focused) focusPalette.content else ink)
            view.title.setTypeface(FontManager.current, if (focused) Typeface.BOLD else Typeface.NORMAL)
            view.detail.setTextColor(if (focused) focusPalette.content else dim)
            view.sample.setTextColor(if (focused) focusPalette.content else ink)
            view.radio.selectedState = pickerOptions.getOrNull(i) == applied
            view.radio.applyColors(accentText, if (focused) focusPalette.content else ink)
        }
        updatePreview()
    }

    private fun refreshFamilyPicker() {
        if (screen != Screen.FAMILY) return
        val custom = customAvailable()
        val selected = pickerOptions.getOrNull(pickerIndex) ?: FontEditorModel.readFamily(prefs, custom)
        val options = FontEditorModel.familyOptions(custom)
        if (options != pickerOptions) {
            pickerOptions = options
            pickerIndex = FontEditorModel.familyOptionIndex(selected, custom)
            rebuildPicker()
        }
        updateHeader()
    }

    private fun activatePicker() {
        val option = pickerOptions.getOrNull(pickerIndex) ?: return
        when (screen) {
            Screen.FAMILY -> applyFamily(option)
            Screen.WEIGHT -> applyWeight(option)
            Screen.ROLE -> pickerRole?.let { applyRole(it, option) }
            else -> return
        }
        switchTo(Screen.MAIN)
    }

    // ====================================================================================
    //  Confirm screens
    // ====================================================================================

    private fun openConfirm(action: ConfirmAction) {
        pendingConfirm = action
        confirmIndex = 0
        switchTo(Screen.CONFIRM)
    }

    private fun confirmTitleRes(action: ConfirmAction): Int = when (action) {
        ConfirmAction.RESET_CUSTOM -> R.string.garaho_font_editor_reset_custom
        ConfirmAction.RESTORE_DEFAULTS -> R.string.garaho_font_editor_restore_defaults
        ConfirmAction.RESET_ROLES -> R.string.garaho_font_editor_reset_roles
    }

    private fun confirmPromptRes(action: ConfirmAction): Int = when (action) {
        ConfirmAction.RESET_CUSTOM ->
            if (customAvailable()) R.string.garaho_font_editor_reset_custom_confirm
            else R.string.garaho_font_editor_reset_custom_confirm_none
        ConfirmAction.RESTORE_DEFAULTS -> R.string.garaho_font_editor_restore_confirm
        ConfirmAction.RESET_ROLES -> R.string.garaho_font_editor_reset_roles_confirm
    }

    private fun rebuildConfirm() {
        confirmViews.clear()
        confirmBox.removeAllViews()
        val action = pendingConfirm ?: return
        val heading = TextView(home).apply {
            text = home.getString(confirmTitleRes(action))
            textSize = 16f
            setTypeface(FontManager.current, Typeface.BOLD)
            setTextColor(if (action == ConfirmAction.RESET_CUSTOM) dangerText else ink)
            setPadding(dp(2), 0, dp(2), dp(6))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val prompt = TextView(home).apply {
            text = home.getString(confirmPromptRes(action))
            textSize = 13f
            typeface = FontManager.current
            setTextColor(secondary)
            setLineSpacing(0f, 1.12f)
            setPadding(dp(2), 0, dp(2), dp(14))
        }
        confirmBox.addView(heading, LinearLayout.LayoutParams(-1, -2))
        confirmBox.addView(prompt, LinearLayout.LayoutParams(-1, -2))
        val labels = listOf(
            "1. " + home.getString(R.string.garaho_font_editor_confirm_cancel),
            "2. " + home.getString(R.string.garaho_font_editor_confirm_yes)
        )
        for (i in labels.indices) {
            val option = TextView(home).apply {
                text = labels[i]
                textSize = 14f
                typeface = FontManager.current
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener {
                    confirmIndex = i
                    updateConfirmHighlight()
                    updateHeader()
                    activateConfirm()
                }
                DialogFocus.stripNativeFocus(this)
            }
            confirmViews.add(option)
            confirmBox.addView(option, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
        updateConfirmHighlight()
    }

    private fun updateConfirmHighlight() {
        for (i in confirmViews.indices) {
            val option = confirmViews[i]
            val focused = i == confirmIndex
            val destructive = i == 1
            val palette = if (destructive) dangerPalette else focusPalette
            DialogFocus.applyRow(option, focused, palette, focusCorner, density)
            if (!focused) option.setTextColor(if (destructive) dangerText else ink)
        }
        updatePreview()
    }

    private fun cancelConfirm() {
        pendingConfirm = null
        switchTo(Screen.MAIN)
    }

    private fun activateConfirm() {
        val action = pendingConfirm
        if (confirmIndex == 0 || action == null) {
            pendingConfirm = null
            switchTo(Screen.MAIN)
            return
        }
        when (action) {
            ConfirmAction.RESET_CUSTOM -> {
                FontEditorModel.resetCustomFont(prefs, home.filesDir)
                home.font(0)
                home.toast(R.string.garaho_font_editor_reset_custom_done)
            }
            ConfirmAction.RESTORE_DEFAULTS -> {
                FontEditorModel.restoreDefaults(prefs)
                home.font(0)
                home.toast(R.string.garaho_font_editor_restore_done)
            }
            ConfirmAction.RESET_ROLES -> {
                FontEditorModel.resetRoleOptions(prefs)
                home.prepare()
                home.board.invalidate()
                home.toast(R.string.garaho_font_editor_reset_roles_done)
            }
        }
        pendingConfirm = null
        switchTo(Screen.MAIN)
    }

    // ====================================================================================
    //  Main-row actions
    // ====================================================================================

    private fun activateMain() {
        val row = FontEditorModel.rows.getOrNull(mainIndex) ?: return
        when (row.kind) {
            FontEditorModel.RowKind.FAMILY -> openFamilyPicker()
            FontEditorModel.RowKind.WEIGHT -> openWeightPicker()
            FontEditorModel.RowKind.IMPORT -> startImport()
            FontEditorModel.RowKind.RESET_CUSTOM -> openConfirm(ConfirmAction.RESET_CUSTOM)
            FontEditorModel.RowKind.RESTORE_DEFAULTS -> openConfirm(ConfirmAction.RESTORE_DEFAULTS)
            FontEditorModel.RowKind.ROLE -> row.role?.let { openRolePicker(it) }
            FontEditorModel.RowKind.RESET_ROLES -> openConfirm(ConfirmAction.RESET_ROLES)
        }
    }

    private fun applyFamily(family: Int) {
        val value = FontEditorModel.writeFamily(prefs, family, customAvailable())
        home.font(value)
    }

    private fun applyWeight(weight: Int) {
        FontEditorModel.writeWeight(prefs, weight)
        home.loadFont()
    }

    private fun applyRole(role: FontEditorModel.Role, option: Int) {
        FontEditorModel.writeRoleOption(prefs, role, option)
        home.prepare()
        home.board.invalidate()
    }

    /** Left/Right on the focused main row: cycles the value and applies it immediately. */
    private fun adjustMain(direction: Int, repeatCount: Int) {
        val row = FontEditorModel.rows.getOrNull(mainIndex) ?: return
        when (row.kind) {
            FontEditorModel.RowKind.FAMILY -> if (repeatCount == 0) {
                val custom = customAvailable()
                val next = FontEditorModel.stepFamily(FontEditorModel.readFamily(prefs, custom), direction, custom)
                applyFamily(next)
                refreshMainAfterChange()
            }
            FontEditorModel.RowKind.WEIGHT -> if (repeatCount == 0) {
                val next = FontEditorModel.stepWeight(FontEditorModel.readWeight(prefs), direction)
                applyWeight(next)
                refreshMainAfterChange()
            }
            FontEditorModel.RowKind.ROLE -> row.role?.let { role ->
                val next = FontEditorModel.stepRoleOption(FontEditorModel.roleOption(prefs, role), direction)
                applyRole(role, next)
                refreshMainAfterChange()
            }
            else -> Unit
        }
    }

    private fun refreshMainAfterChange() {
        refreshMainValues()
        updateMainHighlight()
        updateHeader()
    }

    // ====================================================================================
    //  TTF/OTF import (request 401 is handled by Home)
    // ====================================================================================

    private fun startImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        val launched = runCatching { home.startActivityForResult(intent, FONT_IMPORT_REQUEST) }.isSuccess
        if (!launched) {
            home.toast(R.string.z_unavailable)
            return
        }
        importPending = true
        dialog.keyController.barrier()
        scheduleImportRefresh(IMPORT_POLL_MS_1, IMPORT_POLL_MS_2, IMPORT_POLL_MS_3)
    }

    private fun scheduleImportRefresh(vararg delays: Long) {
        for (delay in delays) {
            scrollView.postDelayed({
                if (!dialog.isShowing) return@postDelayed
                if (screen == Screen.MAIN) {
                    refreshMainValues()
                    updateMainHighlight()
                    updateHeader()
                } else if (screen == Screen.FAMILY) {
                    refreshFamilyPicker()
                }
            }, delay)
        }
    }

    /**
     * Fired by KeypadDialog.onWindowFocusChanged when the screen comes back (for example
     * after the document picker). Home installs the chosen file and calls font(2) from a
     * coroutine, so the new availability is polled briefly rather than assumed immediately.
     */
    private fun onFocusReturned() {
        if (!dialog.isShowing) return
        when (screen) {
            Screen.MAIN -> {
                refreshMainValues()
                updateMainHighlight()
                updateHeader()
            }
            Screen.FAMILY -> refreshFamilyPicker()
            Screen.CONFIRM -> {
                rebuildConfirm()
                updateHeader()
            }
            else -> Unit
        }
        if (importPending) {
            importPending = false
            scheduleImportRefresh(IMPORT_CLOSE_POLL_MS_1, IMPORT_CLOSE_POLL_MS_2, IMPORT_CLOSE_POLL_MS_3)
        }
    }

    // ====================================================================================
    //  Navigation and hardware key handling
    // ====================================================================================

    private fun handleRepeat(key: GarahoKey, repeatCount: Int): Boolean = when (screen) {
        Screen.MAIN -> when (key) {
            GarahoKey.DPAD_UP -> {
                mainIndex = FontEditorModel.moveSelection(mainIndex, -1, FontEditorModel.ROW_COUNT)
                onMainSelectionMoved(); true
            }
            GarahoKey.DPAD_DOWN -> {
                mainIndex = FontEditorModel.moveSelection(mainIndex, 1, FontEditorModel.ROW_COUNT)
                onMainSelectionMoved(); true
            }
            GarahoKey.DPAD_LEFT -> { adjustMain(-1, repeatCount); true }
            GarahoKey.DPAD_RIGHT -> { adjustMain(1, repeatCount); true }
            else -> false
        }
        Screen.FAMILY, Screen.WEIGHT, Screen.ROLE -> when (key) {
            GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> { movePicker(-1); true }
            GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> { movePicker(1); true }
            else -> false
        }
        Screen.CONFIRM -> when (key) {
            GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> {
                confirmIndex = FontEditorModel.moveSelection(confirmIndex, -1, 2)
                onConfirmSelectionMoved(); true
            }
            GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> {
                confirmIndex = FontEditorModel.moveSelection(confirmIndex, 1, 2)
                onConfirmSelectionMoved(); true
            }
            else -> false
        }
    }

    private fun handleShort(key: GarahoKey): Boolean = when (screen) {
        Screen.MAIN -> when (key) {
            GarahoKey.OK -> { activateMain(); true }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> { dialog.dismiss(); true }
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
            else -> false
        }
        Screen.FAMILY, Screen.WEIGHT, Screen.ROLE -> when (key) {
            GarahoKey.OK -> { activatePicker(); true }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> { switchTo(Screen.MAIN); true }
            GarahoKey.SOFT_LEFT_TOP -> { movePicker(-1); true }
            GarahoKey.SOFT_RIGHT_TOP -> { movePicker(1); true }
            else -> false
        }
        Screen.CONFIRM -> when (key) {
            GarahoKey.OK -> { activateConfirm(); true }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> { cancelConfirm(); true }
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
            else -> false
        }
    }

    private fun handleBack() {
        if (!dialog.isShowing) return
        when (screen) {
            Screen.MAIN -> dialog.dismiss()
            Screen.CONFIRM -> cancelConfirm()
            Screen.FAMILY, Screen.WEIGHT, Screen.ROLE -> switchTo(Screen.MAIN)
        }
    }

    private fun onMainSelectionMoved() {
        updateMainHighlight()
        updateHeader()
        scrollToSelected(true)
    }

    private fun onConfirmSelectionMoved() {
        updateConfirmHighlight()
        updateHeader()
        scrollToSelected(true)
    }

    private fun switchTo(next: Screen) {
        val changed = screen != next
        screen = next
        mainBox.visibility = if (next == Screen.MAIN) View.VISIBLE else View.GONE
        mainGlide?.visibility = if (next == Screen.MAIN) View.VISIBLE else View.GONE
        if (next == Screen.MAIN) mainGlideReady = false
        pickerBox.visibility = if (next == Screen.FAMILY || next == Screen.WEIGHT || next == Screen.ROLE) View.VISIBLE else View.GONE
        confirmBox.visibility = if (next == Screen.CONFIRM) View.VISIBLE else View.GONE
        when (next) {
            Screen.MAIN -> {
                refreshMainValues()
                updateMainHighlight()
            }
            Screen.CONFIRM -> {
                rebuildConfirm()
                updateConfirmHighlight()
            }
            else -> {
                rebuildPicker()
                updatePickerHighlight()
            }
        }
        if (changed) dialog.keyController.barrier()
        updateHeader()
        syncSoftkeys()
        scrollView.post {
            scrollView.scrollTo(0, 0)
            scrollToSelected(false)
        }
    }

    // ====================================================================================
    //  Header, softkeys, scrolling
    // ====================================================================================

    private fun updateHeader() {
        if (!::titleView.isInitialized) return
        titleView.text = when (screen) {
            Screen.MAIN -> home.getString(R.string.garaho_font_editor_title)
            Screen.FAMILY -> home.getString(R.string.garaho_font_editor_family)
            Screen.WEIGHT -> home.getString(R.string.garaho_font_editor_weight)
            Screen.ROLE -> home.getString(R.string.garaho_font_editor_role_title, roleLabel(pickerRole))
            Screen.CONFIRM -> home.getString(
                pendingConfirm?.let { confirmTitleRes(it) } ?: R.string.garaho_font_editor_title
            )
        }
        hintView.text = home.getString(
            when (screen) {
                Screen.MAIN -> R.string.garaho_font_editor_hint
                Screen.CONFIRM -> R.string.garaho_font_editor_confirm_hint
                else -> R.string.garaho_font_editor_pick_hint
            }
        )
    }

    private fun syncSoftkeys() {
        if (!::softBar.isInitialized) return
        val labels = when (screen) {
            Screen.MAIN -> SoftkeyLabels(
                leftBottom = home.getString(R.string.garaho_font_editor_key_close),
                center = home.getString(R.string.garaho_font_editor_key_select),
                rightBottom = home.getString(R.string.garaho_font_editor_key_back)
            )
            Screen.CONFIRM -> SoftkeyLabels(
                leftBottom = home.getString(R.string.garaho_font_editor_key_back),
                center = home.getString(R.string.garaho_font_editor_key_select),
                rightBottom = home.getString(R.string.garaho_font_editor_key_cancel)
            )
            else -> SoftkeyLabels(
                leftTop = home.getString(R.string.garaho_font_editor_key_prev),
                leftBottom = home.getString(R.string.garaho_font_editor_key_back),
                center = home.getString(R.string.garaho_font_editor_key_apply),
                rightTop = home.getString(R.string.garaho_font_editor_key_next),
                rightBottom = home.getString(R.string.garaho_font_editor_key_cancel)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }

    private fun topInStack(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== stack) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToSelected(smooth: Boolean) {
        val target: View? = when (screen) {
            Screen.MAIN -> mainRowViews.getOrNull(mainIndex)?.root
            Screen.FAMILY, Screen.WEIGHT, Screen.ROLE -> pickerViews.getOrNull(pickerIndex)?.root
            Screen.CONFIRM -> confirmViews.getOrNull(confirmIndex)
        }
        if (target == null) return
        scrollView.post {
            if (!::scrollView.isInitialized || target.parent == null) return@post
            val viewport = scrollView.height
            if (viewport <= 0) return@post
            val top = topInStack(target)
            val bottom = top + target.height
            val current = scrollView.scrollY
            val destination = when {
                top < current + dp(2) -> (top - dp(4)).coerceAtLeast(0)
                bottom > current + viewport - dp(2) -> (bottom - viewport + dp(6)).coerceAtLeast(0)
                else -> -1
            }
            if (destination >= 0) {
                if (smooth) scrollView.smoothScrollTo(0, destination) else scrollView.scrollTo(0, destination)
            }
        }
    }
}
