package zes.grh.widget.alarm

import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
import zes.grh.core.theme.Material
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.SettingsHistory
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import zes.grh.widget.WidgetSizes
import zes.grh.widget.clock.ClockDialogStyle
import zes.grh.widget.clock.ClockListDialog
import kotlin.math.min
import kotlin.math.roundToInt

/** Preference keys for the alarm style switches. All three default to on. */
internal object AlarmStyle {
    const val WEEKDAY = "widgets.alarm.weekday"
    const val COUNTDOWN = "widgets.alarm.countdown"
    const val ACCENT = "widgets.alarm.accent"
    const val DEFAULT_WEEKDAY = true
    const val DEFAULT_COUNTDOWN = true
    const val DEFAULT_ACCENT = true

    fun weekday(p: SharedPreferences) = p.getBoolean(WEEKDAY, DEFAULT_WEEKDAY)
    fun countdown(p: SharedPreferences) = p.getBoolean(COUNTDOWN, DEFAULT_COUNTDOWN)
    fun accent(p: SharedPreferences) = p.getBoolean(ACCENT, DEFAULT_ACCENT)

    /** Also clears every per-size alarm layout preset. */
    fun reset(edit: SharedPreferences.Editor): SharedPreferences.Editor =
        edit.remove(WEEKDAY).remove(COUNTDOWN).remove(ACCENT).also { AlarmLayout.reset(it) }
}

/**
 * Keypad-first, full-screen Alarm Style editor (same family as ClockEditor and
 * KeypadSubGridEditorDialog), replacing the old touch-only switch rows.
 *
 *   Up / Down ......... previous / next row (wraps, scroll follows focus, D-pad hold repeats)
 *   Left / Right ...... cycle size preset / layout preset, toggle a switch
 *   OK ................ toggle the switch, open the size/layout choice list, reset confirmation,
 *                       Save or Cancel
 *   Back .............. cancel and close (draft switches/layouts never touch prefs)
 *   Left-top softkey .. Reset style and layouts (keypad confirm, then AlarmStyle.reset)
 *   Left-bottom ....... Cancel
 *   Right-bottom ...... Save
 *
 * All the old capabilities survive with the same prefs keys: the three global switches
 * (`widgets.alarm.weekday/countdown/accent`), the three size presets, the three layout presets
 * stored per size through [AlarmLayout.remember], the live preview, reset and Save/Cancel.
 * Every draft lives in [AlarmEditorModel]; Save is the only place the switches and the full
 * per-size layout map are applied, so Back / hang-up / Cancel roll everything back.
 * GlobalHomeNavigator's hang-up handling is inherited from [KeypadDialog]: it invokes
 * `returnHomeAction`, which is wired to the same cancel path as Back.
 */
internal class AlarmSettings(
    private val a: Activity,
    private val prefs: SharedPreferences,
    private val tile: AlarmTile,
    private val onSaved: () -> Unit
) {
    private val density = a.resources.displayMetrics.density
    private val sysNight = (a.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val ink = uiTokens.ink
    private val light = !uiTokens.dark
    private val paper = uiTokens.surface
    private val accent = uiTokens.accent
    private val palette = DialogFocus.palette(paper, accent, ink)
    private val style = ClockDialogStyle(a, prefs, paper, ink, accent, uiTokens.dark)
    private val keyConfig = KeyConfig(prefs)
    private val dialog = KeypadDialog(a, keyConfig, prefs)

    private lateinit var model: AlarmEditorModel
    private var dismissed = false

    private lateinit var badgeView: TextView
    private lateinit var statusView: TextView
    private lateinit var previewView: AlarmPreviewView
    private lateinit var listScroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var hintView: TextView

    private val rowViews = ArrayList<LinearLayout>()
    private val rowLabels = ArrayList<TextView>()
    private val rowValues = ArrayList<TextView>()
    private val rowHints = ArrayList<TextView>()
    private var rowIds: List<AlarmRow> = emptyList()

    private fun dp(n: Int) = (n * density).roundToInt()

    // ---------------------------------------------------------------- lifecycle

    fun show() {
        if (a.isFinishing || a.isDestroyed) return
        model = AlarmEditorModel(
            activeSize = WidgetSizes.current(prefs, "alarm"),
            layouts = WidgetSize.values().associateWith { AlarmLayout.mode(prefs, it) },
            weekday = AlarmStyle.weekday(prefs),
            countdown = AlarmStyle.countdown(prefs),
            accent = AlarmStyle.accent(prefs)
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
        val editor = prefs.edit()
            .putBoolean(AlarmStyle.WEEKDAY, model.weekday)
            .putBoolean(AlarmStyle.COUNTDOWN, model.countdown)
            .putBoolean(AlarmStyle.ACCENT, model.accent)
        (a as? Home)?.let { SettingsHistory.recordCurrent(it) }
        AlarmLayout.remember(editor, model.layouts)
        editor.apply()
        dialog.dismiss()
        onSaved()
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
        previewView = AlarmPreviewView(a, tile, ink, accent)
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
            text = a.getString(R.string.alarm_style)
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
        badgeView.text = "${model.activeSize.cols}×${model.activeSize.rows}"
        statusView.text = "${model.activeSize.cols}×${model.activeSize.rows} · " + layoutLabel(model.currentLayout()) + " · " +
            a.getString(R.string.alarm_weekday) + " " + onOff(model.weekday) + " · " +
            a.getString(R.string.alarm_countdown) + " " + onOff(model.countdown) + " · " +
            a.getString(R.string.alarm_accent) + " " + onOff(model.accent)
    }

    private fun refreshSoftkeys() {
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = a.getString(R.string.alarm_style_reset),
                leftBottom = a.getString(R.string.ce_soft_cancel),
                center = a.getString(centerLabelRes(model.currentRow())),
                rightBottom = a.getString(R.string.ce_soft_save)
            )
        )
    }

    private fun centerLabelRes(row: AlarmRow): Int = when (row) {
        AlarmRow.RESET -> R.string.alarm_style_reset
        AlarmRow.SAVE -> R.string.widget_save
        AlarmRow.CANCEL -> R.string.z_cancel
        else -> R.string.ce_soft_edit
    }

    private fun refreshPreview() {
        previewView.show(
            model.activeSize,
            model.currentLayout(),
            model.weekday,
            model.countdown,
            model.accent
        )
    }

    private fun onOff(value: Boolean): String =
        a.getString(if (value) R.string.ce_on else R.string.ce_off)

    private fun layoutLabel(mode: WidgetLayoutMode) = a.getString(when (mode) {
        WidgetLayoutMode.GRID -> R.string.widget_layout_grid
        WidgetLayoutMode.STACK -> R.string.widget_layout_stack
        WidgetLayoutMode.MINIMAL -> R.string.widget_layout_minimal
    })

    // ---------------------------------------------------------------- row list

    private fun rebuildRows(rows: List<AlarmRow>) {
        rowIds = rows
        rowViews.clear()
        rowLabels.clear()
        rowValues.clear()
        rowHints.clear()
        listBox.removeAllViews()
        for (row in rows) {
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

    private fun rowLabel(row: AlarmRow): String = a.getString(when (row) {
        AlarmRow.SIZE -> R.string.widget_studio_size
        AlarmRow.LAYOUT -> R.string.widget_layout
        AlarmRow.WEEKDAY -> R.string.alarm_weekday
        AlarmRow.COUNTDOWN -> R.string.alarm_countdown
        AlarmRow.ACCENT -> R.string.alarm_accent
        AlarmRow.RESET -> R.string.alarm_style_reset
        AlarmRow.SAVE -> R.string.widget_save
        AlarmRow.CANCEL -> R.string.z_cancel
    })

    private fun rowValue(row: AlarmRow): String = when (row) {
        AlarmRow.SIZE -> "${model.activeSize.cols} × ${model.activeSize.rows}"
        AlarmRow.LAYOUT -> layoutLabel(model.currentLayout())
        AlarmRow.WEEKDAY -> onOff(model.weekday)
        AlarmRow.COUNTDOWN -> onOff(model.countdown)
        AlarmRow.ACCENT -> onOff(model.accent)
        AlarmRow.RESET, AlarmRow.SAVE, AlarmRow.CANCEL -> "›"
    }

    private fun rowHint(row: AlarmRow): String? = when (row) {
        AlarmRow.SIZE -> a.getString(R.string.widget_layout_hint)
        AlarmRow.WEEKDAY -> a.getString(R.string.alarm_style_hint)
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
        if (model.adjust(delta, repeatCount)) refreshAll()
    }

    private fun onRowTapped(row: AlarmRow) {
        if (dismissed) return
        if (!model.select(row)) return
        refreshList()
        refreshSoftkeys()
        activateCurrent()
    }

    private fun activateCurrent() {
        if (dismissed) return
        when (model.actionForCurrent()) {
            AlarmAction.CHOICE -> openChoice()
            AlarmAction.TOGGLE -> {
                model.toggle(model.currentRow())
                refreshAll()
            }
            AlarmAction.RESET -> openResetConfirm()
            AlarmAction.SAVE -> saveAndClose()
            AlarmAction.CANCEL -> cancelAndClose()
        }
    }

    // ---------------------------------------------------------------- sub pages

    private fun openChoice() {
        val row = model.currentRow()
        val labels = when (row) {
            AlarmRow.SIZE -> WidgetSize.values().map { "${it.cols} × ${it.rows}" }
            AlarmRow.LAYOUT -> WidgetLayoutMode.values().map { layoutLabel(it) }
            else -> return
        }
        if (labels.isEmpty()) return
        val initial = model.choiceIndex(row).coerceIn(0, labels.lastIndex)
        ClockListDialog(style, keyConfig, rowLabel(row), labels, initial) { index ->
            if (model.choose(row, index)) refreshAll()
        }.show()
    }

    private fun openResetConfirm() {
        ClockListDialog(
            style, keyConfig, a.getString(R.string.alarm_style_reset),
            listOf(a.getString(R.string.z_cancel), a.getString(R.string.reset_default)),
            initialIndex = 0,
            message = a.getString(R.string.reset_question)
        ) { index ->
            if (index == 1) performReset()
        }.show()
    }

    /** Mirrors the legacy alarm style reset confirmation: clear switches + every layout, close. */
    private fun performReset() {
        AlarmStyle.reset(prefs.edit()).apply()
        dialog.dismiss()
        onSaved()
    }

    private companion object {
        /** Height share of the pinned preview; the parameter list takes the rest. */
        const val PREVIEW_WEIGHT = 0.46f
    }
}

/**
 * Small in-dialog preview of the alarm tile for the selected size preset. It
 * reuses [AlarmTile.preview] on the current next-alarm/no-alarm state and the
 * draft switches, so choosing size/layout/toggles is visible before Save.
 *
 * The editor pins it inside a weighted preview holder, so [onMeasure] honours the
 * available height as well as the available width and keeps the tile's aspect ratio.
 */
private class AlarmPreviewView(
    private val a: Activity,
    private val tile: AlarmTile,
    private val ink: Int,
    private val accent: Int
) : View(a) {
    private val density = a.resources.displayMetrics.density
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private var size = WidgetSize.X4X2
    private var mode = WidgetLayoutMode.GRID
    private var weekday = false
    private var countdown = false
    private var accentOn = false

    init {
        card.color = ColorUtils.setAlphaComponent(ink, 16)
    }

    fun show(size: WidgetSize, mode: WidgetLayoutMode, weekday: Boolean, countdown: Boolean, accentOn: Boolean) {
        if (this.size == size && this.mode == mode && this.weekday == weekday &&
            this.countdown == countdown && this.accentOn == accentOn) return
        this.size = size
        this.mode = mode
        this.weekday = weekday
        this.countdown = countdown
        this.accentOn = accentOn
        requestLayout()
        invalidate()
    }

    private fun dp(value: Int) = (value * density).toInt()

    /** Largest tile width that fits both the available width and the height cap. */
    private fun fitWidth(available: Int, maxHeight: Int): Int {
        val cap = min(available, dp(300))
        val byHeight = if (maxHeight == Int.MAX_VALUE) cap else {
            val usable = (maxHeight - dp(12)).coerceAtLeast(1)
            if (size == WidgetSize.X4X2) usable * 2 else usable
        }
        val limit = min(cap, byHeight).coerceAtLeast(1)
        return when (size) {
            WidgetSize.X2X2 -> min(limit, dp(150))
            WidgetSize.X4X4 -> min(limit, dp(230))
            WidgetSize.X4X2 -> limit
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val availableH = MeasureSpec.getSize(heightMeasureSpec)
        val tileW = fitWidth(available, if (hMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else availableH)
        val tileH = if (size == WidgetSize.X4X2) tileW / 2 else tileW
        val desiredH = tileH + dp(12)
        val measuredH = when (hMode) {
            MeasureSpec.EXACTLY -> availableH
            MeasureSpec.AT_MOST -> min(desiredH, availableH)
            else -> desiredH
        }
        setMeasuredDimension(available, measuredH)
    }

    override fun onDraw(canvas: Canvas) {
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW < 2f || viewH < 2f) return
        val tileW = fitWidth(width, height).toFloat()
        val tileH = if (size == WidgetSize.X4X2) tileW * 0.5f else tileW
        val left = (viewW - tileW) * 0.5f
        val top = (viewH - tileH) * 0.5f
        rect.set(left, top, left + tileW, top + tileH)
        val radius = dp(16).toFloat()
        clip.rewind()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(rect, card)
        canvas.translate(left, top)
        tile.preview(canvas, tileW, tileH, size, mode, weekday, countdown, accentOn, ink, accent, FontManager.current)
        canvas.restoreToCount(save)
    }
}
