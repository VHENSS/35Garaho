package zes.grh.widget.calendar

import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.ConfigurationCompat
import zes.grh.R
import zes.grh.core.Languages
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.Material
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.Reset
import zes.grh.ui.settings.SettingsHistory
import zes.grh.widget.WidgetKeypadNumberDialog
import zes.grh.widget.clock.ClockDialogStyle
import zes.grh.widget.clock.ClockListDialog
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keypad-first, full-screen Calendar Settings editor (same family as ClockEditor and
 * KeypadSubGridEditorDialog).
 *
 * Layout: compact title + status header, live tile preview, one scrollable column of rows,
 * a key hint strip and the app/OEM softkey bar. Every control of the former touch dialog is
 * still present, now reachable with the physical D-pad:
 *
 *   Up / Down ......... previous / next row (wraps, scroll follows focus, D-pad hold repeats)
 *   Left / Right ...... toggle, cycle choice or adjust numeric value (accelerating repeat)
 *   OK ................ toggle / open choice list / numeric entry / holiday text sub-page /
 *                       reset confirmation / Save / Cancel
 *   Back .............. cancel and close (drafts never touch prefs)
 *   Left-top softkey .. Reset defaults (keypad confirmation + the exact Reset.Group.CALENDAR)
 *   Left-bottom ....... Cancel
 *   Right-bottom ...... Save
 *
 * The live preview (month grid, title position/size, week start, days off, events) updates on
 * every draft change. Touch still works because every row is clickable and the preview size /
 * choice / numeric / holiday sub-pages are ordinary tappable full-screen lists.
 *
 * Persistence semantics are unchanged: all edits live in a [CalendarEditorModel] draft; only
 * Save writes the original prefs keys (`widgets.calendar.*`, `widgets.monday`, `widgets.agenda`,
 * `widgets.holidays` and the existing calendar language key) exactly like before. Cancel, Back
 * and the global hang-up action dismiss without writing anything, which rolls the draft back.
 * GlobalHomeNavigator's hang-up handling is inherited from [KeypadDialog]: it invokes
 * `returnHomeAction`, which is wired to the same cancel path as Back.
 */
internal class CalendarSettings(
    private val a: Activity,
    private val prefs: SharedPreferences,
    private val locale: Locale,
    private val renderTile: (Canvas, Float, Float, Int, Int, Int, Int, Typeface, CalendarStyle, Month, Boolean) -> Unit
) {
    private val density = a.resources.displayMetrics.density
    /** App-level locale used when the calendar follows the launcher language. */
    private val appLocale: Locale = ConfigurationCompat.getLocales(a.resources.configuration)[0] ?: locale
    private val sysNight = (a.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val ink = uiTokens.ink
    private val light = !uiTokens.dark
    private val paper = uiTokens.surface
    private val accent = uiTokens.accent
    private val palette = DialogFocus.palette(paper, accent, ink)
    private val style = ClockDialogStyle(a, prefs, paper, ink, accent, uiTokens.dark)
    private val tileTheme = Material(prefs, density)
    private val keyConfig = KeyConfig(prefs)
    private val dialog = KeypadDialog(a, keyConfig, prefs)

    private lateinit var model: CalendarEditorModel
    private var onSaved: (() -> Unit)? = null
    private var dismissed = false

    private lateinit var badgeView: TextView
    private lateinit var statusView: TextView
    private lateinit var previewView: PreviewView
    private lateinit var listScroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var hintView: TextView
    private var previewMonth: Month? = null

    private val rowViews = ArrayList<LinearLayout>()
    private val rowLabels = ArrayList<TextView>()
    private val rowValues = ArrayList<TextView>()
    private val rowHints = ArrayList<TextView>()
    private var rowIds: List<CalendarRow> = emptyList()
    private val spaces = Regex("\\s+")

    private fun dp(n: Int) = (n * density).roundToInt()

    // ---------------------------------------------------------------- lifecycle

    fun show(saved: () -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        onSaved = saved
        model = CalendarEditorModel(
            design = CalendarStyle.read(prefs),
            monday = prefs.getBoolean("widgets.monday", false),
            sync = prefs.getBoolean("widgets.agenda", false),
            holidays = prefs.getString("widgets.holidays", "").orEmpty(),
            languageTag = prefs.getString(Languages.CALENDAR_KEY, "").orEmpty()
        )
        configureKeyListener()
        buildLayout()
        dialog.returnHomeAction = { cancelAndClose() }
        dialog.setOnDismissListener { dismissed = true }
        refreshAll()
        PanelMotion.applyInstant(dialog)
        (a as? Home)?.showDialogKeepingBars(dialog) ?: dialog.show()
    }

    private fun configureKeyListener() {
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> {
                    moveSelection(-1)
                    true
                }
                GarahoKey.DPAD_DOWN -> {
                    moveSelection(1)
                    true
                }
                GarahoKey.DPAD_LEFT -> {
                    adjustSelection(-1, repeatCount)
                    true
                }
                GarahoKey.DPAD_RIGHT -> {
                    adjustSelection(1, repeatCount)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    activateCurrent()
                    true
                }
                GarahoKey.BACK -> {
                    cancelAndClose()
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> {
                    openResetConfirm()
                    true
                }
                GarahoKey.SOFT_LEFT_BOTTOM -> {
                    cancelAndClose()
                    true
                }
                GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    saveAndClose()
                    true
                }
                else -> key.isDigit || key == GarahoKey.F1 || key == GarahoKey.F2 || key == GarahoKey.F3
            }
        }
    }

    private fun cancelAndClose() {
        dialog.dismiss()
    }

    private fun saveAndClose() {
        // Defensive re-validation: the holiday sub-page already refuses invalid dates, but the
        // old Save action also validated the draft and kept the editor open on error.
        if (model.holidayError() != null) {
            openHolidayDialog()
            return
        }
        (a as? Home)?.let { SettingsHistory.recordCurrent(it) }
        val editor = prefs.edit()
        model.design.save(editor)
            .putBoolean("widgets.monday", model.monday)
            .putBoolean("widgets.agenda", model.sync)
            .putString("widgets.holidays", model.normalizedHolidays())
            .putString(Languages.CALENDAR_KEY, model.languageTag)
            .apply()
        dialog.dismiss()
        onSaved?.invoke()
    }

    // ---------------------------------------------------------------- layout

    private fun buildLayout() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (uiTokens.followHome) android.graphics.Color.TRANSPARENT else paper)
        }
        root.addView(buildHeader(), LinearLayout.LayoutParams(-1, -2))

        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val previewHolder = FrameLayout(a).apply { setPadding(dp(12), dp(2), dp(12), dp(4)) }
        previewView = PreviewView()
        previewHolder.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        body.addView(previewHolder, LinearLayout.LayoutParams(-1, 0, PREVIEW_WEIGHT))

        listScroll = ScrollView(a).apply {
            setPadding(0, 0, 0, 0)
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isFillViewport = true
        }
        listBox = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        listScroll.addView(listBox)
        body.addView(listScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        hintView = TextView(a).apply { visibility = View.GONE }
        val soft = SoftkeyBarView(a, prefs).apply { applyTheme(paper, ink, accent) }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(paper)
        dialog.bindSoftkeyBar(soft)
        zes.grh.garaho.FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)
    }

    private fun buildHeader(): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(6))
        addView(TextView(a).apply {
            text = a.getString(R.string.widget_calendar)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2))
        badgeView = TextView(a).apply { visibility = View.GONE }
        statusView = TextView(a).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = style.font
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(uiTokens.secondaryInk)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        addView(statusView, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- refresh

    private fun refreshAll() {
        if (dismissed) return
        refreshHeader()
        refreshList()
        refreshSoftkeys()
        refreshPreview()
    }

    private fun refreshHeader() {
        val cols = model.previewCols()
        val rows = model.previewRows()
        badgeView.text = "${cols}×${rows}"
        statusView.text = "${cols}×${rows} · " + a.getString(R.string.cal_heading) + " " + onOff(model.hasTitle()) + " · " +
            a.getString(R.string.cal_events) + " " + onOff(model.sync)
    }

    private fun refreshSoftkeys() {
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = a.getString(R.string.reset_default),
                leftBottom = a.getString(R.string.ce_soft_cancel),
                center = a.getString(centerLabelRes(model.currentRow())),
                rightBottom = a.getString(R.string.ce_soft_save)
            )
        )
    }

    private fun centerLabelRes(row: CalendarRow): Int = when (row) {
        CalendarRow.RESET -> R.string.reset_default
        CalendarRow.SAVE -> R.string.widget_save
        CalendarRow.CANCEL -> R.string.z_cancel
        else -> R.string.ce_soft_edit
    }

    private fun refreshPreview() {
        previewMonth = Month(
            System.currentTimeMillis(),
            model.monday,
            model.holidayPreviewSet(),
            model.previewLocale(appLocale)
        )
        previewView.invalidate()
    }

    private fun onOff(value: Boolean): String =
        a.getString(if (value) R.string.ce_on else R.string.ce_off)

    private fun names(res: Int): List<String> = a.getString(res).split(',').map { it.trim() }

    // ---------------------------------------------------------------- row list

    private fun rebuildRows(rows: List<CalendarRow>) {
        rowIds = rows
        rowViews.clear()
        rowLabels.clear()
        rowValues.clear()
        rowHints.clear()
        listBox.removeAllViews()
        for (row in rows) {
            sectionFor(row)?.let { res ->
                listBox.addView(TextView(a).apply {
                    text = a.getString(res)
                    textSize = UiTypography.SECTION_SP
                    typeface = UiTypography.headingFace(style.font)
                    letterSpacing = UiTypography.SECTION_TRACKING
                    setTextColor(style.valueText())
                    setPadding(dp(16), if (listBox.childCount == 0) dp(4) else dp(22), dp(16), dp(2))
                    isFocusable = false
                    isFocusableInTouchMode = false
                }, LinearLayout.LayoutParams(-1, -2))
            }
            val container = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(6), dp(16), dp(6))
                setOnClickListener { onRowTapped(row) }
                DialogFocus.stripNativeFocus(this)
            }
            val line = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = TextView(a).apply {
                textSize = UiTypography.ROW_SP
                typeface = style.font
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val value = TextView(a).apply {
                textSize = UiTypography.VALUE_SP
                typeface = style.font
                gravity = Gravity.END
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = min(dp(190), (a.resources.displayMetrics.widthPixels * 0.47f).toInt())
                setPadding(dp(8), 0, 0, 0)
            }
            line.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(value, LinearLayout.LayoutParams(-2, -2))
            container.addView(line, LinearLayout.LayoutParams(-1, -2))
            val hint = TextView(a).apply {
                textSize = UiTypography.HINT_SP
                typeface = style.font
                maxLines = 6
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
                setPadding(0, dp(2), 0, 0)
                setLineSpacing(0f, 1.15f)
            }
            container.addView(hint, LinearLayout.LayoutParams(-1, -2))
            listBox.addView(container, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
            rowViews.add(container)
            rowLabels.add(label)
            rowValues.add(value)
            rowHints.add(hint)
        }
    }

    private fun sectionFor(row: CalendarRow): Int? = when (row) {
        CalendarRow.YEAR -> R.string.cal_heading
        CalendarRow.AGENDA -> R.string.cal_events
        CalendarRow.WEEK_START -> R.string.cal_dates
        CalendarRow.PREVIEW_SIZE -> R.string.gui_s_029
        else -> null
    }

    private fun refreshList() {
        val rows = model.rows()
        if (rows != rowIds) rebuildRows(rows)
        val active = model.currentRow()
        for (i in rowIds.indices) {
            val row = rowIds[i]
            val focused = row == active
            DialogFocus.applyRow(rowViews[i], focused, palette, style.focusCorner(15), density)
            rowLabels[i].text = rowLabel(row)
            rowValues[i].text = rowValue(row)
            val hint = rowHint(row)
            if (hint == null) {
                rowHints[i].visibility = View.GONE
            } else {
                rowHints[i].visibility = View.VISIBLE
                rowHints[i].text = hint
            }
            rowHints[i].setTextColor(if (focused) uiTokens.secondaryInk else uiTokens.mutedInk)
            rowLabels[i].setTextColor(ink)
            rowValues[i].setTextColor(if (focused) accent else uiTokens.secondaryInk)
            rowLabels[i].setTypeface(style.font, if (focused) Typeface.BOLD else Typeface.NORMAL)
            rowValues[i].setTypeface(style.font, if (focused) Typeface.BOLD else Typeface.NORMAL)
        }
        scrollToSelectedRow()
    }

    private fun scrollToSelectedRow() {
        if (!::listScroll.isInitialized) return
        val index = rowIds.indexOf(model.currentRow())
        val current = rowViews.getOrNull(index) ?: return
        listScroll.post {
            val top = current.top - dp(4)
            if (current.top < listScroll.scrollY) {
                listScroll.smoothScrollTo(0, top.coerceAtLeast(0))
            } else if (current.bottom > listScroll.scrollY + listScroll.height) {
                listScroll.smoothScrollTo(0, current.bottom - listScroll.height + dp(4))
            }
        }
    }

    private fun rowLabel(row: CalendarRow): String = a.getString(when (row) {
        CalendarRow.YEAR -> R.string.cal_year
        CalendarRow.MONTH -> R.string.cal_month
        CalendarRow.EDGE -> R.string.cal_edge
        CalendarRow.ALIGN -> R.string.cal_align
        CalendarRow.SIZE -> R.string.cal_size
        CalendarRow.OFFSET_X -> R.string.cal_offset_x
        CalendarRow.OFFSET_Y -> R.string.cal_offset_y
        CalendarRow.AGENDA -> R.string.widget_agenda
        CalendarRow.LIST -> R.string.cal_list
        CalendarRow.WIDE_MODE -> R.string.cal_wide_mode
        CalendarRow.WEEK_START -> R.string.widget_week
        CalendarRow.HOLIDAYS -> R.string.widget_holidays
        CalendarRow.PREVIEW_SIZE -> R.string.cal_preview
        CalendarRow.CAL_LANGUAGE -> R.string.calendar_language
        CalendarRow.RESET -> R.string.reset_default
        CalendarRow.SAVE -> R.string.widget_save
        CalendarRow.CANCEL -> R.string.z_cancel
    })

    private fun rowValue(row: CalendarRow): String {
        val edge = names(R.string.cal_edges)
        val align = names(R.string.cal_aligns)
        return when (row) {
            CalendarRow.YEAR -> onOff(model.design.year)
            CalendarRow.MONTH -> onOff(model.design.month)
            CalendarRow.EDGE -> edge.getOrElse(model.design.edge) { model.design.edge.toString() }
            CalendarRow.ALIGN -> align.getOrElse(model.design.align) { model.design.align.toString() }
            CalendarRow.SIZE -> "${model.design.size}%"
            CalendarRow.OFFSET_X -> "${model.design.x}%"
            CalendarRow.OFFSET_Y -> "${model.design.y}%"
            CalendarRow.AGENDA -> onOff(model.sync)
            CalendarRow.LIST -> onOff(model.design.list)
            CalendarRow.WIDE_MODE -> a.getString(
                if (model.design.wideMode == CalendarStyle.WIDE_AGENDA_ONLY) R.string.cal_wide_agenda
                else R.string.cal_wide_calendar
            )
            CalendarRow.WEEK_START -> a.getString(
                if (model.monday) R.string.widget_monday else R.string.widget_sunday
            )
            CalendarRow.HOLIDAYS -> model.holidays.trim().replace(spaces, " ").ifEmpty { "—" }
            CalendarRow.PREVIEW_SIZE -> "${model.previewCols()} × ${model.previewRows()}"
            CalendarRow.CAL_LANGUAGE -> languageLabel()
            CalendarRow.RESET, CalendarRow.SAVE, CalendarRow.CANCEL -> "›"
        }
    }

    private fun languageLabel(): String {
        val index = model.languageIndex()
        if (index == 0) return a.getString(R.string.calendar_language_follow)
        val choice = Languages.appChoices.getOrNull(index - 1)
            ?: return a.getString(R.string.calendar_language_follow)
        return zes.grh.core.Localization.languageChoiceLabel(a, choice)
    }

    private fun rowHint(row: CalendarRow): String? = when (row) {
        CalendarRow.YEAR, CalendarRow.MONTH -> a.getString(R.string.cal_all_off)
        CalendarRow.LIST -> a.getString(R.string.cal_list_hint)
        CalendarRow.WIDE_MODE -> a.getString(R.string.cal_wide_hint)
        CalendarRow.HOLIDAYS -> a.getString(R.string.widget_holiday_help)
        else -> null
    }

    // ---------------------------------------------------------------- input handling

    private fun moveSelection(delta: Int) {
        if (dismissed) return
        model.move(delta)
        refreshList()
        refreshSoftkeys()
    }

    private fun adjustSelection(delta: Int, repeatCount: Int) {
        if (dismissed) return
        val changed = model.adjust(delta, repeatCount)
        // The value preview/hints must follow even when the row clamps at a boundary.
        if (changed) refreshAll()
    }

    private fun onRowTapped(row: CalendarRow) {
        if (dismissed) return
        if (!model.select(row)) return
        refreshList()
        refreshSoftkeys()
        activateCurrent()
    }

    private fun activateCurrent() {
        if (dismissed) return
        when (model.actionForCurrent()) {
            CalendarAction.TOGGLE -> {
                model.toggle(model.currentRow())
                refreshAll()
            }
            CalendarAction.CHOICE -> openChoice()
            CalendarAction.NUMBER -> openNumber()
            CalendarAction.HOLIDAYS -> openHolidayDialog()
            CalendarAction.RESET -> openResetConfirm()
            CalendarAction.SAVE -> saveAndClose()
            CalendarAction.CANCEL -> cancelAndClose()
        }
    }

    // ---------------------------------------------------------------- sub pages

    private fun choiceLabels(row: CalendarRow): List<String> = when (row) {
        CalendarRow.EDGE -> names(R.string.cal_edges)
        CalendarRow.ALIGN -> names(R.string.cal_aligns)
        CalendarRow.WIDE_MODE -> listOf(
            a.getString(R.string.cal_wide_calendar),
            a.getString(R.string.cal_wide_agenda)
        )
        CalendarRow.WEEK_START -> listOf(
            a.getString(R.string.widget_sunday),
            a.getString(R.string.widget_monday)
        )
        CalendarRow.PREVIEW_SIZE -> listOf("4 × 4", "4 × 2", "2 × 2")
        CalendarRow.CAL_LANGUAGE -> listOf(a.getString(R.string.calendar_language_follow)) +
            Languages.appChoices.map { zes.grh.core.Localization.languageChoiceLabel(a, it) }
        else -> emptyList()
    }

    private fun openChoice() {
        val row = model.currentRow()
        val labels = choiceLabels(row)
        if (labels.isEmpty()) return
        val initial = model.choiceIndex(row).coerceIn(0, labels.lastIndex)
        ClockListDialog(style, keyConfig, rowLabel(row), labels, initial) { index ->
            if (model.choose(row, index)) refreshAll()
        }.show()
    }

    private fun openNumber() {
        val row = model.currentRow()
        val range = model.numericRange(row) ?: return
        val value = model.numericValue(row) ?: return
        WidgetKeypadNumberDialog(
            style, keyConfig, rowLabel(row), value, range, 1,
            { v -> "$v%" }
        ) { next ->
            if (model.setNumeric(row, next)) refreshAll()
        }.show()
    }

    private fun openHolidayDialog() {
        CalendarHolidayDialog(
            style, keyConfig, model.holidays,
            onApply = { text ->
                if (model.setHolidays(text)) refreshAll()
            },
            onClosed = {
                dialog.keyController.barrier()
                refreshAll()
            }
        ).show()
    }

    private fun openResetConfirm() {
        ClockListDialog(
            style, keyConfig, a.getString(R.string.z_calendar),
            listOf(a.getString(R.string.z_cancel), a.getString(R.string.reset_default)),
            initialIndex = 0,
            message = a.getString(R.string.reset_question)
        ) { index ->
            if (index == 1) performReset()
        }.show()
    }

    /**
     * Mirrors the legacy Calendar reset confirmation without a touch-only popup: remove every key
     * owned by the Calendar group, close the editor and recreate Home (the exact legacy reset).
     */
    private fun performReset() {
        val home = a as? Home ?: return
        val editor = home.p.edit()
        for (key in home.p.all.keys) if (Reset.matches(Reset.Group.CALENDAR, key)) editor.remove(key)
        editor.apply()
        dialog.dismiss()
        home.recreate()
    }

    // ---------------------------------------------------------------- live preview

    private inner class PreviewView : View(a) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.compositeColors(tileTheme.face, tileTheme.base)
        }

        init {
            contentDescription = a.getString(R.string.cal_preview)
            isFocusable = false
        }

        override fun onDraw(c: Canvas) {
            val month = previewMonth ?: return
            if (width <= 0 || height <= 0) return
            val cols = model.previewCols()
            val rows = model.previewRows()
            val unit = min(width.toFloat() / cols, height.toFloat() / rows)
            val w = unit * cols
            val h = unit * rows
            val state = c.save()
            c.translate((width - w) / 2f, (height - h) / 2f)
            val round = tileTheme.round(w, h)
            c.drawRoundRect(0f, 0f, w, h, round, round, paint)
            renderTile(c, w, h, cols, rows, tileTheme.ink, tileTheme.accent, FontManager.current, model.design, month, model.sync)
            c.restoreToCount(state)
        }
    }

    private companion object {
        /** Height share of the pinned preview; the parameter list takes the rest. */
        const val PREVIEW_WEIGHT = 0.46f
    }
}
