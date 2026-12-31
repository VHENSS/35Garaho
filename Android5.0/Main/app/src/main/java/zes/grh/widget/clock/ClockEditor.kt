package zes.grh.widget.clock

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.SnapAligner
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.garaho.UiTypography
import zes.grh.core.theme.Material
import zes.grh.garaho.KeypadColorEditor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Portrait four-zone Advanced Clock Editor with a three-state physical-keypad state machine.
 *
 * Header (title + size badge + block/mode pill), focus live preview canvas (8×8 sub-grid per
 * desktop cell, 35% height normally and ~69% after expanding with the left softkey), a
 * single-column parameter list, and a dynamic softkey hint bar. All keys are routed through
 * [KeypadDialog] so fresh-press gating, long-press suppression, double-press gating, the OEM /
 * app softkey bar and the global hang-up return path stay consistent with every other screen.
 *
 * The existing data format is preserved: x/y remain quarter-cell units, fineX/fineY hundredths,
 * and one 8×8 sub-grid step is half an x-unit (= 50 fine units). Legacy layouts never get
 * normalised until the user moves them. Editing works on a private snapshot; only Save writes
 * to SharedPreferences, and Cancel / Back / hang-up / external dismiss fully restore the clock.
 */
internal class ClockEditor(
    private val a: Activity,
    private val prefs: SharedPreferences,
    private val clock: Clock,
    private val locale: Locale,
    private val closed: () -> Unit
) {
    private val density = a.resources.displayMetrics.density
    private val sysNight = (a.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val surface = uiTokens.surface
    private val ink = uiTokens.ink
    private val accent = uiTokens.accent
    private val marker = accent
    private val dark = uiTokens.dark
    private val dialogStyle = ClockDialogStyle(a, prefs, surface, ink, accent, dark)
    private val palette = dialogStyle.palette

    private val keyConfig = KeyConfig(prefs)
    private val dialog = object : KeypadDialog(a, keyConfig, prefs) {
        /**
         * All three-state editor keys are consumed inside KeypadDialog.dispatchKeyEvent
         * (HardwareKeyController -> state machine) before any View focus/click handling can see
         * them. This override makes the preemption explicit for the Clock Editor window.
         */
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = super.dispatchKeyEvent(event)
    }
    private val model = ClockEditorModel(clock.cols, clock.rows)
    private val state = ClockEditorStateMachine(model)
    private val board = Board()

    private val font: Typeface get() = FontManager.current

    private var originalSnapshot = ""
    private var saved = false
    private var dismissed = false

    private lateinit var canvasHolder: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var pillView: TextView
    private lateinit var hintView: TextView

    private val rowViews = ArrayList<LinearLayout>()
    private val rowLabels = ArrayList<TextView>()
    private val rowValues = ArrayList<TextView>()
    private val rowHints = ArrayList<TextView>()
    private var rowIds: List<ClockEditorRow> = emptyList()

    private var hudLine1 = ""
    private var hudLine2 = ""
    private var hudBadge = ""
    private var hudBg = surface
    private var hudTextColor = ink

    private val tick = object : Runnable {
        override fun run() {
            if (dismissed || !dialog.isShowing) return
            val now = System.currentTimeMillis()
            clock.tick(now, false)
            board.invalidate()
            val interval = if (clock.blocks.any { it.seconds || it.metric > 0 }) 1000L else 60000L
            board.removeCallbacks(this)
            board.postDelayed(this, (interval - now % interval).coerceAtLeast(16L))
        }
    }

    // ---------------------------------------------------------------- lifecycle

    fun pause() {
        board.removeCallbacks(tick)
    }

    fun resume() {
        if (dismissed || !dialog.isShowing) return
        // Widgets.refreshClocks() reloads clocks from prefs on wake; re-apply the working model
        // so an edit session survives screen-off/on without losing the preview.
        applyModelToClock()
        refreshAll()
        restartTick()
    }

    fun dismiss() {
        dialog.dismiss()
    }

    fun show() {
        clock.load(prefs)
        model.initialize(
            clock.blocks.map { it.toState() },
            clock.padding.copyOf(),
            prefs.getBoolean(ClockEditorStorage.MAGNETIC_KEY, true)
        )
        originalSnapshot = model.snapshotJson()
        model.sizeProvider = { selectedBlockSizeSub() }
        model.boundsProvider = { index -> renderedBoundsSub(index) }
        state.onEffect = { effect -> handleEffect(effect) }
        state.onToast = { toast -> showToast(toast) }
        configureKeyListener()
        buildLayout()
        dialog.returnHomeAction = { cancelAndClose() }
        dialog.setOnDismissListener { handleDismiss() }
        applyModelToClock()
        refreshAll()
        zes.grh.garaho.PanelMotion.applyInstant(dialog)
        (a as? zes.grh.ui.launcher.Home)?.showDialogKeepingBars(dialog) ?: dialog.show()
        restartTick()
    }

    private fun configureKeyListener() {
        dialog.keyController.doublePressKeys = setOf(GarahoKey.OK)
        dialog.keyController.longPressableKeys = setOf(GarahoKey.OK)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                val mapped = mapKey(key) ?: return false
                return dispatchKey(mapped, repeatCount)
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                val mapped = mapKey(key)
                if (mapped != null) return dispatchKey(mapped, 0)
                // Consume stray digits and legacy F-keys so the focused View never receives them.
                return key.isDigit || key == GarahoKey.F1 || key == GarahoKey.F2 || key == GarahoKey.F3
            }

            override fun onLongPress(key: GarahoKey): Boolean {
                if (key != GarahoKey.OK) return false
                return dispatchKey(ClockEditorKey.LONG_OK, 0)
            }

            override fun onDoublePress(key: GarahoKey): Boolean {
                if (key != GarahoKey.OK) return false
                return dispatchKey(ClockEditorKey.DOUBLE_OK, 0)
            }
        }
    }

    private fun mapKey(key: GarahoKey): ClockEditorKey? = when (key) {
        GarahoKey.DPAD_UP -> ClockEditorKey.UP
        GarahoKey.DPAD_DOWN -> ClockEditorKey.DOWN
        GarahoKey.DPAD_LEFT -> ClockEditorKey.LEFT
        GarahoKey.DPAD_RIGHT -> ClockEditorKey.RIGHT
        GarahoKey.OK -> ClockEditorKey.OK
        GarahoKey.BACK -> ClockEditorKey.BACK
        GarahoKey.SOFT_LEFT_TOP -> ClockEditorKey.SOFT_LEFT_TOP
        GarahoKey.SOFT_LEFT_BOTTOM -> ClockEditorKey.SOFT_LEFT_BOTTOM
        GarahoKey.SOFT_RIGHT_TOP -> ClockEditorKey.SOFT_RIGHT_TOP
        GarahoKey.SOFT_RIGHT_BOTTOM -> ClockEditorKey.SOFT_RIGHT_BOTTOM
        GarahoKey.STAR -> ClockEditorKey.PREV_BLOCK
        GarahoKey.POUND -> ClockEditorKey.NEXT_BLOCK
        GarahoKey.DIGIT_5 -> ClockEditorKey.CENTER
        else -> null
    }

    private fun dispatchKey(key: ClockEditorKey, repeatCount: Int = 0): Boolean {
        val handled = state.dispatch(key, repeatCount)
        if (handled) afterStateChange()
        return handled
    }

    private fun handleDismiss() {
        if (dismissed) return
        dismissed = true
        board.removeCallbacks(tick)
        if (!saved) rollbackOriginal()
        (a as? zes.grh.ui.launcher.Home)?.let { runCatching { it.changed() } }
        closed()
    }

    private fun rollbackOriginal() {
        model.restore(originalSnapshot)
        applyModelToClock()
    }

    private fun cancelAndClose() {
        saved = false
        dialog.dismiss()
        Toast.makeText(a, a.getString(R.string.ce_toast_canceled), Toast.LENGTH_SHORT).show()
    }

    private fun saveAndClose() {
        (a as? zes.grh.ui.launcher.Home)?.let { zes.grh.ui.settings.SettingsHistory.recordCurrent(it) }
        prefs.edit().putBoolean(ClockEditorStorage.MAGNETIC_KEY, model.magnetic).apply()
        applyModelToClock()
        clock.save(prefs)
        saved = true
        dialog.dismiss()
        Toast.makeText(a, a.getString(R.string.ce_toast_saved), Toast.LENGTH_SHORT).show()
    }

    private fun restartTick() {
        board.removeCallbacks(tick)
        if (!dismissed && dialog.isShowing) tick.run()
    }

    private fun afterStateChange() {
        if (dismissed) return
        model.ensureListRow()
        applyModelToClock()
        syncCanvasWeight()
        refreshHeader()
        refreshSoftkeys()
        refreshList()
        board.invalidate()
        restartTick()
    }

    /** Applies one geometry-panel step: redraw the canvas + HUD without rebuilding the hidden list. */
    private fun previewFromModel() {
        if (dismissed) return
        applyModelToClock()
        refreshHeader()
        board.invalidate()
    }

    private fun refreshAll() {
        syncCanvasWeight()
        refreshHeader()
        refreshSoftkeys()
        refreshList()
        board.invalidate()
    }

    // ---------------------------------------------------------------- model <-> Clock bridge

    private fun applyModelToClock() {
        if (clock.blocks.size == model.blocks.size) {
            for (i in model.blocks.indices) copyInto(clock.blocks[i], model.blocks[i])
        } else {
            clock.blocks.clear()
            for (s in model.blocks) clock.blocks.add(s.toBlock())
        }
        for (i in 0 until 4) clock.padding[i] = model.padding[i]
        clock.tick(System.currentTimeMillis(), true)
    }

    private fun copyInto(target: Block, source: ClockBlockState) {
        target.pattern = source.pattern
        target.x = source.x
        target.y = source.y
        target.size = source.size
        target.weight = source.weight
        target.align = source.align
        target.spacing = source.spacing
        target.opacity = source.opacity
        target.accent = source.accent
        target.split = source.split
        target.widthLimit = source.widthLimit
        target.yearSide = source.yearSide
        target.literal = source.literal
        target.visible = source.visible
        target.direction = source.direction
        target.language = source.language
        target.family = source.family
        target.leading = source.leading
        target.fineX = source.fineX
        target.fineY = source.fineY
        target.metric = source.metric
        target.metricDisplay = source.metricDisplay
        target.ringWidth = source.ringWidth
        target.color = source.color
    }

    private fun selectedBlockSizeSub(): Pair<Float, Float> {
        val b = clock.blocks.getOrNull(model.selected) ?: return 0f to 0f
        val area = clock.content
        if (b.bounds.isEmpty || area.isEmpty) return 0f to 0f
        val ux = area.width() / clock.gx
        val uy = area.height() / clock.gy
        if (ux <= 0f || uy <= 0f) return 0f to 0f
        return (b.bounds.width() / ux * 2f) to (b.bounds.height() / uy * 2f)
    }

    /**
     * Rendered bounds of one block in the editor's 8x8 sub-grid, so a newly added element can
     * be placed in a free gap. Returns null before the first draw; the model then falls back
     * to its text-size estimate.
     */
    private fun renderedBoundsSub(index: Int): FloatArray? {
        val b = clock.blocks.getOrNull(index) ?: return null
        val area = clock.content
        if (b.bounds.isEmpty || area.isEmpty) return null
        val unitX = area.width() / model.subCols
        val unitY = area.height() / model.subRows
        if (unitX <= 0f || unitY <= 0f) return null
        return floatArrayOf(
            (b.bounds.left - area.left) / unitX,
            (b.bounds.top - area.top) / unitY,
            (b.bounds.right - area.left) / unitX,
            (b.bounds.bottom - area.top) / unitY
        )
    }

    // ---------------------------------------------------------------- layout

    private fun dp(n: Int): Int = (n * density).roundToInt()

    private fun canvasWeight(): Float = if (model.expanded) 2.2f else 0.55f

    private fun syncCanvasWeight() {
        if (!::canvasHolder.isInitialized) return
        val lp = canvasHolder.layoutParams as? LinearLayout.LayoutParams ?: return
        val target = canvasWeight()
        if (lp.weight != target) {
            lp.weight = target
            canvasHolder.layoutParams = lp
        }
    }

    private fun buildLayout() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (uiTokens.followHome) android.graphics.Color.TRANSPARENT else surface)
        }

        // 1. Compact MD2 header: neutral 22sp title + quiet muted tabular metadata (no bordered pills).
        val header = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(6))
        }
        header.addView(TextView(a).apply {
            text = a.getString(R.string.widget_clock_editor)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(font)
            setTextColor(ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2))
        pillView = TextView(a).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = font
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(uiTokens.secondaryInk)
            setPadding(0, dp(3), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(pillView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        // 2. Focus live preview canvas (weight 0.55 ≈ 35% height, 2.2 ≈ 69% when expanded).
        val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        canvasHolder = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        canvasHolder.addView(board, LinearLayout.LayoutParams(-1, -1))
        body.addView(canvasHolder, LinearLayout.LayoutParams(-1, 0, canvasWeight()))

        // 3. Single-column parameter list (no Spinner/SeekBar/EditText focus traps).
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

        // 4. Keep hintView out of the viewport + clean touch-wired softkey bar.
        hintView = TextView(a).apply { visibility = View.GONE }
        val soft = SoftkeyBarView(a, prefs).apply { applyTheme(surface, ink, accent) }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surface)
        dialog.bindSoftkeyBar(soft)
        zes.grh.garaho.FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)
    }

    // ---------------------------------------------------------------- header / softkey / HUD

    private fun refreshHeader() {
        val modeName = a.getString(modeLabelRes())
        val block = model.selectedBlock()
        val pill = when {
            block == null -> a.getString(R.string.ce_no_block) + " · " + modeName
            else -> a.getString(R.string.ce_pill_fmt, model.selected + 1, model.blocks.size, modeName)
        }
        pillView.text = "${clock.cols}×${clock.rows} · $pill"
        hintView.text = a.getString(
            when (model.mode) {
                ClockEditorMode.LIST -> R.string.ce_hint_list
                ClockEditorMode.CANVAS_SELECT -> R.string.ce_hint_select
                ClockEditorMode.CANVAS_MOVE -> R.string.ce_hint_move
            }
        )
        hudBadge = modeName
        val label = if (block == null) a.getString(R.string.ce_no_block) else blockLabel(block)
        hudLine1 = if (block == null) a.getString(R.string.ce_no_block)
        else a.getString(R.string.ce_hud_block_fmt, model.selected + 1, model.blocks.size, label)
        hudLine2 = if (block == null) "" else {
            a.getString(
                R.string.ce_hud_coords_fmt,
                model.blockSubX(), model.subCols, model.blockSubY(), model.subRows
            ) + "  ·  " + a.getString(if (model.stepFine) R.string.ce_step_fine else R.string.ce_step_eighth)
        }
        hudBg = ClockEditorThemeRules.hudBackground(surface, ink, dark)
        hudTextColor = ClockEditorThemeRules.text(ink, hudBg)
    }

    private fun modeLabelRes(): Int = when (model.mode) {
        ClockEditorMode.LIST -> R.string.ce_mode_list
        ClockEditorMode.CANVAS_SELECT -> R.string.ce_mode_select
        ClockEditorMode.CANVAS_MOVE -> R.string.ce_mode_move
    }

    private fun refreshSoftkeys() {
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = a.getString(if (model.stepFine) R.string.ce_soft_step_fine else R.string.ce_soft_step_eighth),
                leftBottom = a.getString(if (model.expanded) R.string.ce_soft_collapse else R.string.ce_soft_expand),
                center = a.getString(
                    when (model.mode) {
                        ClockEditorMode.LIST -> R.string.ce_soft_edit
                        ClockEditorMode.CANVAS_SELECT -> R.string.ce_soft_grab
                        ClockEditorMode.CANVAS_MOVE -> R.string.ce_soft_commit
                    }
                ),
                rightTop = a.getString(R.string.ce_soft_menu),
                rightBottom = a.getString(R.string.ce_soft_save)
            )
        )
    }

    // ---------------------------------------------------------------- parameter list

    private fun rebuildRows(rows: List<ClockEditorRow>) {
        rowIds = rows
        rowViews.clear()
        rowLabels.clear()
        rowValues.clear()
        rowHints.clear()
        listBox.removeAllViews()
        for (i in rows.indices) {
            val container = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(6), dp(16), dp(6))
                setOnClickListener { onRowTapped(i) }
                DialogFocus.stripNativeFocus(this)
            }
            val line = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = TextView(a).apply {
                textSize = UiTypography.ROW_SP
                typeface = font
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val value = TextView(a).apply {
                textSize = UiTypography.VALUE_SP
                typeface = font
                gravity = Gravity.END
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), 0, 0, 0)
            }
            line.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(value, LinearLayout.LayoutParams(-2, -2))
            container.addView(line, LinearLayout.LayoutParams(-1, -2))
            val hint = TextView(a).apply {
                textSize = UiTypography.HINT_SP
                typeface = font
                maxLines = 4
                visibility = View.GONE
                setPadding(0, dp(2), 0, 0)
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
        model.ensureListRow()
        if (rows != rowIds) rebuildRows(rows)
        val active = model.listRow
        for (i in rowIds.indices) {
            val row = rowIds[i]
            val focused = i == active && model.mode == ClockEditorMode.LIST
            DialogFocus.applyRow(
                rowViews[i], focused, palette,
                dialogStyle.focusCorner(13), density
            )
            rowLabels[i].text = rowLabel(row)
            rowValues[i].text = rowValue(row)
            val hint = rowHint(row)
            if (hint == null) {
                rowHints[i].visibility = View.GONE
            } else {
                rowHints[i].visibility = View.VISIBLE
                rowHints[i].text = hint
            }
            rowLabels[i].setTextColor(ink)
            rowValues[i].setTextColor(if (focused) accent else uiTokens.secondaryInk)
            rowHints[i].setTextColor(if (focused) uiTokens.secondaryInk else uiTokens.mutedInk)
            rowLabels[i].typeface = if (focused) Typeface.create(font, Typeface.BOLD) else font
            rowValues[i].typeface = if (focused) Typeface.create(font, Typeface.BOLD) else font
        }
        scrollToSelectedRow()
    }

    private fun onRowTapped(index: Int) {
        if (index !in model.rows().indices) return
        if (model.mode == ClockEditorMode.CANVAS_MOVE) {
            model.commitMove()
            model.enterCanvasSelect()
        }
        model.mode = ClockEditorMode.LIST
        model.listRow = index
        model.endAdjust()
        if (!dispatchKey(ClockEditorKey.OK, 0)) afterStateChange()
    }

    private fun scrollToSelectedRow() {
        if (!::listScroll.isInitialized) return
        val current = rowViews.getOrNull(model.listRow) ?: return
        listScroll.post {
            if (current.top < listScroll.scrollY) listScroll.smoothScrollTo(0, current.top)
            else if (current.bottom > listScroll.scrollY + listScroll.height) {
                listScroll.smoothScrollTo(0, current.bottom - listScroll.height)
            }
        }
    }

    // ---------------------------------------------------------------- row text

    private fun names(res: Int): List<String> = a.getString(res).split(',').map { it.trim() }

    private fun nameAt(res: Int, index: Int): String =
        names(res).getOrElse(index) { index.toString() }

    private fun alignNames(): List<String> = names(R.string.z_align)

    private fun metricNameRes(kind: Int): Int = when (kind) {
        1 -> R.string.clock_metrics_brightness
        2 -> R.string.clock_metrics_volume
        else -> R.string.clock_metrics_battery
    }

    private fun blockLabel(b: ClockBlockState): String =
        if (b.metric > 0) a.getString(metricNameRes(b.metric)) else b.pattern.replace('\n', ' ')

    private fun onOff(value: Boolean): String =
        a.getString(if (value) R.string.ce_on else R.string.ce_off)

    private fun colorLabel(b: ClockBlockState): String = when {
        b.accent -> a.getString(R.string.ce_value_accent)
        b.color == 0 -> a.getString(R.string.ce_value_follow_theme)
        else -> String.format(Locale.US, "#%02X%02X%02X", (b.color shr 16) and 0xFF, (b.color shr 8) and 0xFF, b.color and 0xFF)
    }

    private fun formatNumeric(row: ClockEditorRow, value: Int): String = when (row) {
        ClockEditorRow.OPACITY, ClockEditorRow.LEADING, ClockEditorRow.RING_WIDTH -> "$value%"
        ClockEditorRow.SPACING -> String.format(Locale.US, "%.2f", value / 100f)
        ClockEditorRow.FINE_X, ClockEditorRow.FINE_Y -> String.format(Locale.US, "%.2f", value / 100f)
        ClockEditorRow.PAD_LEFT, ClockEditorRow.PAD_TOP,
        ClockEditorRow.PAD_RIGHT, ClockEditorRow.PAD_BOTTOM -> String.format(Locale.US, "%.1f%%", value / 10f)
        else -> value.toString()
    }

    private fun rowLabel(row: ClockEditorRow): String = when (row) {
        ClockEditorRow.BLOCK_PICKER -> a.getString(R.string.ce_row_block)
        ClockEditorRow.MOVE_ELEMENT -> a.getString(R.string.ce_row_move)
        ClockEditorRow.UNDO -> a.getString(R.string.ce_row_undo)
        ClockEditorRow.REDO -> a.getString(R.string.ce_row_redo)
        ClockEditorRow.ADD_ELEMENT -> a.getString(R.string.we_add_element)
        ClockEditorRow.RESTORE_DEFAULT_ELEMENTS -> a.getString(R.string.we_restore_defaults)
        ClockEditorRow.VISIBLE -> a.getString(
            if (model.selectedBlock()?.visible == true) R.string.we_hide_element
            else R.string.we_show_element
        )
        ClockEditorRow.ACCENT -> a.getString(R.string.widget_clock_accent)
        ClockEditorRow.COLOR -> a.getString(R.string.ce_row_color)
        ClockEditorRow.MAGNETIC -> a.getString(R.string.z_magnetic)
        ClockEditorRow.ALIGN_QUICK_H -> a.getString(R.string.ce_row_align_h)
        ClockEditorRow.ALIGN_QUICK_V -> a.getString(R.string.ce_row_align_v)
        ClockEditorRow.METRIC_KIND -> a.getString(R.string.clock_metrics_kind)
        ClockEditorRow.METRIC_DISPLAY -> a.getString(R.string.clock_metrics_display)
        ClockEditorRow.RING_WIDTH -> a.getString(R.string.clock_metrics_ring_width)
        ClockEditorRow.YEAR_LAYOUT -> a.getString(R.string.widget_clock_layout)
        ClockEditorRow.YEAR_SIDE -> a.getString(R.string.widget_clock_year_side)
        ClockEditorRow.PATTERN -> a.getString(
            if (model.selectedBlock()?.literal == true) R.string.widget_clock_literal
            else R.string.widget_clock_pattern
        )
        ClockEditorRow.DIRECTION -> a.getString(R.string.widget_clock_direction)
        ClockEditorRow.LANGUAGE -> a.getString(R.string.widget_clock_language)
        ClockEditorRow.FAMILY -> a.getString(R.string.widget_clock_family)
        ClockEditorRow.WEIGHT -> a.getString(R.string.widget_clock_weight)
        ClockEditorRow.ALIGN -> a.getString(R.string.widget_clock_align)
        ClockEditorRow.SIZE -> a.getString(R.string.widget_clock_size)
        ClockEditorRow.WIDTH -> a.getString(R.string.widget_clock_width)
        ClockEditorRow.SPACING -> a.getString(R.string.widget_clock_space)
        ClockEditorRow.OPACITY -> a.getString(R.string.widget_clock_opacity)
        ClockEditorRow.LEADING -> a.getString(R.string.widget_clock_leading)
        ClockEditorRow.FINE_X -> a.getString(R.string.widget_clock_x)
        ClockEditorRow.FINE_Y -> a.getString(R.string.widget_clock_y)
        ClockEditorRow.SPLIT -> a.getString(R.string.widget_clock_split)
        ClockEditorRow.ADD -> a.getString(R.string.ce_row_add)
        ClockEditorRow.DUPLICATE -> a.getString(R.string.ce_row_duplicate)
        ClockEditorRow.DELETE -> a.getString(R.string.ce_row_delete)
        ClockEditorRow.MOVE_UP -> a.getString(R.string.ce_row_move_up)
        ClockEditorRow.MOVE_DOWN -> a.getString(R.string.ce_row_move_down)
        ClockEditorRow.HORIZONTAL -> a.getString(R.string.ce_row_horizontal)
        ClockEditorRow.RESET -> a.getString(R.string.ce_row_reset)
        ClockEditorRow.PAD_LEFT -> a.getString(R.string.ce_row_pad_fmt, a.getString(R.string.widget_clock_left))
        ClockEditorRow.PAD_TOP -> a.getString(R.string.ce_row_pad_fmt, a.getString(R.string.widget_clock_top))
        ClockEditorRow.PAD_RIGHT -> a.getString(R.string.ce_row_pad_fmt, a.getString(R.string.widget_clock_right))
        ClockEditorRow.PAD_BOTTOM -> a.getString(R.string.ce_row_pad_fmt, a.getString(R.string.widget_clock_bottom))
        ClockEditorRow.SAVE -> a.getString(R.string.ce_row_save)
        ClockEditorRow.CANCEL -> a.getString(R.string.ce_row_cancel)
    }

    private fun rowValue(row: ClockEditorRow): String {
        val b = model.selectedBlock()
        return when (row) {
            ClockEditorRow.BLOCK_PICKER -> if (b == null) a.getString(R.string.ce_no_block)
            else "${model.selected + 1}/${model.blocks.size} · ${blockLabel(b)}"
            ClockEditorRow.MOVE_ELEMENT -> a.getString(R.string.ce_row_move_value)
            ClockEditorRow.UNDO -> if (model.canUndo) model.undoCount.toString() else "—"
            ClockEditorRow.REDO -> if (model.canRedo) model.redoCount.toString() else "—"
            ClockEditorRow.VISIBLE -> onOff(b?.visible == true)
            ClockEditorRow.ACCENT -> onOff(b?.accent == true)
            ClockEditorRow.COLOR -> if (b != null) colorLabel(b) else ""
            ClockEditorRow.MAGNETIC -> onOff(model.magnetic)
            ClockEditorRow.ALIGN_QUICK_H -> alignNames().getOrElse(model.alignH) { model.alignH.toString() }
            ClockEditorRow.ALIGN_QUICK_V -> alignNames().getOrElse(3 + model.alignV) { model.alignV.toString() }
            ClockEditorRow.METRIC_KIND -> if (b != null) nameAt(R.string.clock_metrics_kinds, b.metric - 1) else ""
            ClockEditorRow.METRIC_DISPLAY -> if (b != null) nameAt(R.string.clock_metrics_displays, b.metricDisplay) else ""
            ClockEditorRow.RING_WIDTH -> if (b != null) formatNumeric(row, b.ringWidth) else ""
            ClockEditorRow.YEAR_LAYOUT -> if (b != null) nameAt(R.string.widget_clock_layouts, if (b.split) 0 else 1) else ""
            ClockEditorRow.YEAR_SIDE -> if (b != null) formatNumeric(row, b.yearSide) else ""
            ClockEditorRow.PATTERN -> b?.pattern.orEmpty()
            ClockEditorRow.DIRECTION -> if (b != null) nameAt(R.string.widget_clock_directions, b.direction) else ""
            ClockEditorRow.LANGUAGE -> if (b != null) nameAt(R.string.widget_clock_languages, b.language) else ""
            ClockEditorRow.FAMILY -> if (b != null) nameAt(R.string.widget_clock_families, b.family) else ""
            ClockEditorRow.WEIGHT -> if (b != null) nameAt(R.string.widget_clock_weights, b.weight) else ""
            ClockEditorRow.ALIGN -> if (b != null) nameAt(R.string.widget_clock_alignments, b.align) else ""
            ClockEditorRow.SIZE -> if (b != null) formatNumeric(row, b.size) else ""
            ClockEditorRow.WIDTH -> if (b != null) formatNumeric(row, b.widthLimit) else ""
            ClockEditorRow.SPACING -> if (b != null) formatNumeric(row, b.spacing) else ""
            ClockEditorRow.OPACITY -> if (b != null) formatNumeric(row, b.opacity) else ""
            ClockEditorRow.LEADING -> if (b != null) formatNumeric(row, b.leading) else ""
            ClockEditorRow.FINE_X -> if (b != null) formatNumeric(row, b.fineX) else ""
            ClockEditorRow.FINE_Y -> if (b != null) formatNumeric(row, b.fineY) else ""
            ClockEditorRow.SPLIT -> onOff(b?.split == true)
            ClockEditorRow.ADD, ClockEditorRow.ADD_ELEMENT, ClockEditorRow.RESTORE_DEFAULT_ELEMENTS,
            ClockEditorRow.DUPLICATE, ClockEditorRow.DELETE,
            ClockEditorRow.MOVE_UP, ClockEditorRow.MOVE_DOWN,
            ClockEditorRow.HORIZONTAL, ClockEditorRow.RESET -> "›"
            ClockEditorRow.PAD_LEFT -> formatNumeric(row, model.padding[0])
            ClockEditorRow.PAD_TOP -> formatNumeric(row, model.padding[1])
            ClockEditorRow.PAD_RIGHT -> formatNumeric(row, model.padding[2])
            ClockEditorRow.PAD_BOTTOM -> formatNumeric(row, model.padding[3])
            ClockEditorRow.SAVE, ClockEditorRow.CANCEL -> ""
        }
    }

    private fun rowHint(row: ClockEditorRow): String? = when (row) {
        ClockEditorRow.METRIC_KIND -> a.getString(R.string.clock_metrics_hint)
        ClockEditorRow.PATTERN ->
            if (model.selectedBlock()?.literal == true) null else a.getString(R.string.widget_clock_format_hint)
        ClockEditorRow.FAMILY ->
            if (FontManager.original == null || FontManager.imported == null) a.getString(R.string.widget_clock_font_hint) else null
        ClockEditorRow.YEAR_SIDE -> a.getString(R.string.widget_clock_resize)
        else -> null
    }

    // ---------------------------------------------------------------- effects / dialogs

    private fun handleEffect(effect: ClockEditorEffect) {
        when (effect) {
            ClockEditorEffect.NONE -> Unit
            ClockEditorEffect.OPEN_BLOCK_PICKER -> showBlockPicker()
            ClockEditorEffect.OPEN_ADD_MENU -> showAddMenu()
            ClockEditorEffect.OPEN_ELEMENT_PICKER -> showAddElementPicker()
            ClockEditorEffect.OPEN_CONFIRM_RESTORE_ELEMENTS -> showConfirmRestoreElements()
            ClockEditorEffect.OPEN_CHOICE -> {
                val row = state.pendingRow ?: return
                showChoice(row)
            }
            ClockEditorEffect.OPEN_NUMBER -> {
                val row = state.pendingRow ?: return
                showNumberDialog(row)
            }
            ClockEditorEffect.OPEN_PATTERN -> showPatternDialog()
            ClockEditorEffect.OPEN_COLOR -> showColorDialog()
            ClockEditorEffect.OPEN_GEOMETRY -> showGeometryDialog()
            ClockEditorEffect.OPEN_BLOCK_MENU -> showBlockMenu()
            ClockEditorEffect.OPEN_CONFIRM_RESET -> showConfirmReset()
            ClockEditorEffect.OPEN_CONFIRM_HORIZONTAL -> showConfirmHorizontal()
            ClockEditorEffect.SAVE -> saveAndClose()
            ClockEditorEffect.CANCEL -> cancelAndClose()
        }
    }

    private fun showBlockPicker() {
        if (model.blocks.isEmpty()) return
        val items = model.blocks.map { block ->
            val name = blockLabel(block)
            if (block.visible) name else a.getString(R.string.we_hidden_element_fmt, name)
        }
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.ce_picker_title),
            items, model.selected
        ) { index ->
            state.selectBlock(index)
            afterStateChange()
        }.show()
    }

    private fun showAddMenu() {
        if (model.blocks.size >= CLOCK_EDITOR_MAX_BLOCKS) {
            showToast(ClockEditorToast.LIMIT_REACHED)
            return
        }
        val sources = a.getString(R.string.widget_clock_sources).split(',').map { it.trim() }
        val metricNames = listOf(
            a.getString(R.string.clock_metrics_brightness),
            a.getString(R.string.clock_metrics_volume),
            a.getString(R.string.clock_metrics_battery)
        )
        val items = sources + metricNames
        ClockListDialog(dialogStyle, keyConfig, a.getString(R.string.ce_add_title), items, 0) { index ->
            val added = state.applyAddBlock(index, a.getString(R.string.widget_clock_literal), metricNames)
            afterStateChange()
            if (added && (index == 5 || index == 6)) showPatternDialog()
        }.show()
    }

    private fun elementKindLabel(kind: ClockElementKind): String = when (kind) {
        ClockElementKind.TIME -> a.getString(R.string.we_element_time)
        ClockElementKind.SECONDS -> a.getString(R.string.we_element_seconds)
        ClockElementKind.AMPM -> a.getString(R.string.we_element_ampm)
        ClockElementKind.DATE -> a.getString(R.string.we_element_date)
        ClockElementKind.WEEKDAY -> a.getString(R.string.we_element_weekday)
        ClockElementKind.YEAR -> a.getString(R.string.we_element_year)
        ClockElementKind.FULL_DATE -> a.getString(R.string.we_element_full_date)
        ClockElementKind.CUSTOM -> a.getString(R.string.we_element_custom)
        ClockElementKind.BRIGHTNESS -> a.getString(R.string.clock_metrics_brightness)
        ClockElementKind.VOLUME -> a.getString(R.string.clock_metrics_volume)
        ClockElementKind.BATTERY -> a.getString(R.string.clock_metrics_battery)
    }

    private fun elementOptionLabel(option: ClockElementOption): String {
        if (!option.isHidden) {
            return option.kind?.let { elementKindLabel(it) }.orEmpty()
        }
        val block = model.blocks.getOrNull(option.hiddenBlock)
        val base = option.kind?.let { elementKindLabel(it) } ?: block?.let { blockLabel(it) }.orEmpty()
        return a.getString(R.string.we_hidden_element_fmt, base)
    }

    /**
     * The dedicated Add element list: hidden blocks keep their saved position and style and are
     * restored in place; standard elements that are not on the canvas are appended at a
     * non-overlapping default. The last entry restores the default element set.
     */
    private fun showAddElementPicker() {
        val options = model.elementOptions()
        val metricNames = listOf(
            a.getString(R.string.clock_metrics_brightness),
            a.getString(R.string.clock_metrics_volume),
            a.getString(R.string.clock_metrics_battery)
        )
        val items = ArrayList<String>(options.size + 1)
        for (option in options) items.add(elementOptionLabel(option))
        items.add(a.getString(R.string.we_restore_defaults))
        val message = a.getString(
            if (options.isEmpty()) R.string.we_elements_all_present else R.string.we_add_element_hint
        )
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.we_add_element), items, 0, message
        ) { index ->
            if (index == options.size) {
                showConfirmRestoreElements()
                return@ClockListDialog
            }
            val option = options.getOrNull(index) ?: return@ClockListDialog
            if (option.isHidden) {
                state.restoreElement(option.hiddenBlock)
                afterStateChange()
                return@ClockListDialog
            }
            val kind = option.kind ?: return@ClockListDialog
            val added = state.addElement(kind, a.getString(R.string.widget_clock_literal), metricNames)
            afterStateChange()
            if (added && (kind == ClockElementKind.CUSTOM || kind == ClockElementKind.FULL_DATE)) {
                showPatternDialog()
            }
        }.show()
    }

    private fun showConfirmRestoreElements() {
        val items = listOf(a.getString(R.string.ce_confirm_no), a.getString(R.string.ce_confirm_yes))
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.we_restore_defaults), items, 0,
            message = a.getString(R.string.we_restore_defaults_msg)
        ) { index ->
            if (index == 1) {
                state.confirmRestoreDefaultElements()
                afterStateChange()
            }
        }.show()
    }

    private fun showChoice(row: ClockEditorRow) {
        val options = choiceOptions(row)
        if (options.isEmpty()) return
        val current = model.choiceValue(row) ?: 0
        ClockListDialog(
            dialogStyle, keyConfig, rowLabel(row), options,
            current.coerceIn(0, options.lastIndex)
        ) { index ->
            state.applyChoice(row, index)
            afterStateChange()
        }.show()
    }

    private fun choiceOptions(row: ClockEditorRow): List<String> = when (row) {
        ClockEditorRow.WEIGHT -> names(R.string.widget_clock_weights)
        ClockEditorRow.ALIGN -> names(R.string.widget_clock_alignments)
        ClockEditorRow.DIRECTION -> names(R.string.widget_clock_directions)
        ClockEditorRow.LANGUAGE -> names(R.string.widget_clock_languages)
        ClockEditorRow.FAMILY -> names(R.string.widget_clock_families)
        ClockEditorRow.METRIC_KIND -> names(R.string.clock_metrics_kinds)
        ClockEditorRow.METRIC_DISPLAY -> names(R.string.clock_metrics_displays)
        ClockEditorRow.YEAR_LAYOUT -> names(R.string.widget_clock_layouts)
        ClockEditorRow.ALIGN_QUICK_H -> alignNames().take(3)
        ClockEditorRow.ALIGN_QUICK_V -> alignNames().drop(3).take(3)
        else -> emptyList()
    }

    private fun showNumberDialog(row: ClockEditorRow) {
        val range = model.numericRange(row) ?: return
        val value = model.numericValue(row) ?: return
        ClockNumberDialog(
            dialogStyle, keyConfig, rowLabel(row), value, range, model.numericStep(row),
            { v -> formatNumeric(row, v) }
        ) { next ->
            state.applyNumber(row, next)
            afterStateChange()
        }.show()
    }

    private fun showPatternDialog() {
        val b = model.selectedBlock() ?: return
        val title = a.getString(
            if (b.literal) R.string.ce_text_title_literal else R.string.ce_text_title_pattern
        )
        ClockTextDialog(
            dialogStyle, keyConfig, title, b.pattern, b.literal,
            { text ->
                val ok = state.applyPattern(text)
                if (ok) afterStateChange()
                ok
            },
            { afterStateChange() }
        ).show()
    }

    private fun showColorDialog() {
        val b = model.selectedBlock() ?: return
        KeypadColorEditor(
            activity = a,
            prefs = prefs,
            keyConfig = keyConfig,
            title = a.getString(R.string.ce_row_color),
            initialColor = b.color,
            defaultColor = ink,
            allowAlpha = false,
            allowFollowTheme = true,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent
        ) { color ->
            state.applyColor(color)
            afterStateChange()
        }.show()
    }

    private fun showGeometryDialog() {
        if (model.geometryFields().isEmpty()) return
        val before = model.snapshotJson()
        ClockGeometryDialog(
            dialogStyle, keyConfig, model, before,
            { previewFromModel() },
            { afterStateChange() }
        ).show()
    }

    private fun showConfirmReset() {
        val items = listOf(a.getString(R.string.ce_confirm_no), a.getString(R.string.ce_confirm_yes))
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.ce_row_reset), items, 0,
            message = a.getString(R.string.ce_confirm_reset_msg)
        ) { index ->
            if (index == 1) {
                state.confirmReset()
                afterStateChange()
            }
        }.show()
    }

    private fun showConfirmHorizontal() {
        val items = listOf(a.getString(R.string.ce_confirm_no), a.getString(R.string.ce_confirm_yes))
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.ce_row_horizontal), items, 0,
            message = a.getString(R.string.ce_confirm_horizontal_msg)
        ) { index ->
            if (index == 1) {
                state.confirmHorizontal()
                afterStateChange()
            }
        }.show()
    }

    private fun showBlockMenu() {
        val hasBlock = model.selectedBlock() != null
        val inCanvas = model.mode != ClockEditorMode.LIST
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()
        labels.add(a.getString(R.string.ce_menu_precision))
        actions.add { showGeometryDialog() }
        if (hasBlock) {
            labels.add(a.getString(
                if (model.selectedBlock()?.visible == true) R.string.we_hide_element
                else R.string.we_show_element
            ))
            actions.add {
                state.toggleVisibility()
                afterStateChange()
            }
            labels.add(a.getString(R.string.ce_menu_color))
            actions.add { showColorDialog() }
            labels.add(a.getString(R.string.ce_menu_align_snap))
            actions.add { showAlignSnapMenu() }
            labels.add(a.getString(R.string.ce_menu_center))
            actions.add {
                state.centerCurrent()
                afterStateChange()
            }
            labels.add(a.getString(R.string.ce_menu_duplicate))
            actions.add {
                state.duplicateSelected()
                afterStateChange()
            }
            labels.add(a.getString(R.string.ce_menu_delete))
            actions.add {
                state.deleteSelected()
                afterStateChange()
            }
            labels.add(a.getString(R.string.ce_menu_up))
            actions.add {
                state.moveSelected(-1)
                afterStateChange()
            }
            labels.add(a.getString(R.string.ce_menu_down))
            actions.add {
                state.moveSelected(1)
                afterStateChange()
            }
        }
        labels.add(a.getString(R.string.ce_menu_undo))
        actions.add {
            state.performUndo()
            afterStateChange()
        }
        labels.add(a.getString(R.string.ce_menu_redo))
        actions.add {
            state.performRedo()
            afterStateChange()
        }
        labels.add(a.getString(R.string.ce_menu_add))
        actions.add { showAddMenu() }
        labels.add(a.getString(R.string.we_add_element))
        actions.add { showAddElementPicker() }
        labels.add(a.getString(R.string.we_restore_defaults))
        actions.add { showConfirmRestoreElements() }
        labels.add(a.getString(R.string.ce_menu_horizontal))
        actions.add { showConfirmHorizontal() }
        labels.add(a.getString(R.string.ce_menu_reset))
        actions.add { showConfirmReset() }
        labels.add(a.getString(R.string.ce_menu_save))
        actions.add { saveAndClose() }
        labels.add(a.getString(R.string.ce_menu_cancel))
        actions.add { cancelAndClose() }
        if (inCanvas) {
            labels.add(a.getString(R.string.ce_menu_back_list))
            actions.add {
                state.returnToList()
                afterStateChange()
            }
        }
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.ce_menu_title), labels, 0
        ) { index ->
            actions.getOrNull(index)?.invoke()
        }.show()
    }

    private fun showAlignSnapMenu() {
        val b = model.selectedBlock() ?: return
        if (!b.visible) {
            showToast(ClockEditorToast.HIDDEN_BLOCK)
            return
        }
        val align = alignNames()
        val labels = ArrayList<String>()
        for (i in 0 until 6) labels.add(align.getOrElse(i) { i.toString() })
        labels.add(a.getString(R.string.ce_menu_anchor_center))
        labels.add(a.getString(R.string.ce_menu_magnetic, onOff(model.magnetic)))
        ClockListDialog(
            dialogStyle, keyConfig, a.getString(R.string.ce_menu_align_snap), labels, 0
        ) { index ->
            when {
                index in 0..2 -> state.applyChoice(ClockEditorRow.ALIGN_QUICK_H, index)
                index in 3..5 -> state.applyChoice(ClockEditorRow.ALIGN_QUICK_V, index - 3)
                index == 6 -> state.centerCurrent()
                index == 7 -> state.toggleRow(ClockEditorRow.MAGNETIC)
            }
            afterStateChange()
        }.show()
    }

    private fun showToast(value: ClockEditorToast) {
        val res = when (value) {
            ClockEditorToast.SAVED -> R.string.ce_toast_saved
            ClockEditorToast.CANCELED -> R.string.ce_toast_canceled
            ClockEditorToast.LIMIT_REACHED -> R.string.ce_toast_limit
            ClockEditorToast.DUPLICATED -> R.string.ce_toast_duplicated
            ClockEditorToast.DELETED -> R.string.ce_toast_deleted
            ClockEditorToast.UNDONE -> R.string.ce_toast_undone
            ClockEditorToast.REDONE -> R.string.ce_toast_redone
            ClockEditorToast.UNDO_EMPTY -> R.string.ce_toast_undo_empty
            ClockEditorToast.REDO_EMPTY -> R.string.ce_toast_redo_empty
            ClockEditorToast.CENTERED -> R.string.ce_toast_centered
            ClockEditorToast.HIDDEN_BLOCK -> R.string.ce_toast_hidden
            ClockEditorToast.RESET_DONE -> R.string.ce_toast_reset
            ClockEditorToast.HORIZONTAL_DONE -> R.string.ce_toast_horizontal
            ClockEditorToast.FIRST_BLOCK -> R.string.ce_toast_first
            ClockEditorToast.LAST_BLOCK -> R.string.ce_toast_last
            ClockEditorToast.MOVE_CANCELED -> R.string.ce_toast_move_canceled
            ClockEditorToast.MOVE_COMMITTED -> R.string.ce_toast_move_committed
            ClockEditorToast.PATTERN_INVALID -> R.string.ce_toast_pattern_invalid
            ClockEditorToast.NO_BLOCK -> R.string.ce_toast_no_block
            ClockEditorToast.ELEMENT_HIDDEN -> R.string.we_toast_element_hidden
            ClockEditorToast.ELEMENT_RESTORED -> R.string.we_toast_element_restored
            ClockEditorToast.ELEMENT_ADDED -> R.string.we_toast_element_added
            ClockEditorToast.DEFAULTS_RESTORED -> R.string.we_toast_defaults_restored
            ClockEditorToast.DEFAULTS_UNCHANGED -> R.string.we_toast_defaults_unchanged
            ClockEditorToast.LAST_VISIBLE -> R.string.we_toast_last_visible
        }
        Toast.makeText(a, a.getString(res), Toast.LENGTH_SHORT).show()
    }

    // ---------------------------------------------------------------- canvas

    private fun snapSub(v: Float, count: Int): Int = when {
        abs(v - count / 2f) < 0.63f -> count / 2
        abs(v - 1f) < 0.59f -> 1
        abs(v - count + 1f) < 0.59f -> count - 1
        else -> v.roundToInt().coerceIn(0, count)
    }

    private inner class Board : View(a) {
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val hudText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT; textLocale = Localization.textLocale(a) }
        private val hudFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val minorColor = ColorUtils.setAlphaComponent(ink, 24)
        private val cellColor = ColorUtils.setAlphaComponent(ink, 62)
        private val axisColor = ColorUtils.setAlphaComponent(marker, 120)

        private var sx = 0f
        private var sy = 0f
        private var step = 0f
        private var dragging = false
        private var resizing = false
        private var guideX = Float.NaN
        private var guideY = Float.NaN
        private var moved = false
        private var startX = 0f
        private var startY = 0f
        private var dragOffsetX = 0f
        private var dragOffsetY = 0f
        private val aligner = SnapAligner()
        private val alignRect = RectF()

        private val area: RectF get() = clock.content
        private val ux: Float get() = if (clock.gx > 0) area.width() / clock.gx else 0f
        private val uy: Float get() = if (clock.gy > 0) area.height() / clock.gy else 0f

        init {
            isClickable = true
        }

        override fun onDraw(c: Canvas) {
            val viewW = width.toFloat()
            val viewH = height.toFloat()
            if (viewW <= 0f || viewH <= 0f) return
            step = min(viewW / clock.gx, viewH / clock.gy)
            if (step <= 0f) return
            val w = step * clock.gx
            val h = step * clock.gy
            sx = (viewW - w) * 0.5f
            sy = (viewH - h) * 0.5f
            c.save()
            c.translate(sx, sy)
            c.clipRect(0f, 0f, w, h)
            c.drawColor(surface)
            clock.measure(w, h)
            val bounds = area
            if (bounds.isEmpty) {
                c.restore()
                return
            }
            val nCols = clock.gx * 2
            val nRows = clock.gy * 2
            val subW = bounds.width() / nCols
            val subH = bounds.height() / nRows
            for (x in 0..nCols) {
                grid.color = when {
                    x == nCols / 2 -> axisColor
                    x % 8 == 0 -> cellColor
                    else -> minorColor
                }
                grid.strokeWidth = if (x % 8 == 0) density * 0.8f else density * 0.4f
                c.drawLine(bounds.left + subW * x, bounds.top, bounds.left + subW * x, bounds.bottom, grid)
            }
            for (y in 0..nRows) {
                grid.color = when {
                    y == nRows / 2 -> axisColor
                    y % 8 == 0 -> cellColor
                    else -> minorColor
                }
                grid.strokeWidth = if (y % 8 == 0) density * 0.8f else density * 0.4f
                c.drawLine(bounds.left, bounds.top + subH * y, bounds.right, bounds.top + subH * y, grid)
            }
            clock.draw(c, w, h, ink, accent, font)

            grid.color = axisColor
            grid.strokeWidth = density
            c.drawRect(bounds, grid)
            for (b in clock.blocks) {
                if (b.visible && b.square) {
                    grid.color = ColorUtils.setAlphaComponent(palette.border, 150)
                    grid.strokeWidth = density
                    c.drawRect(b.bounds, grid)
                }
            }
            val current = clock.blocks.getOrNull(model.selected)
            if (current != null && current.visible) {
                val moving = model.mode == ClockEditorMode.CANVAS_MOVE
                if (moving) {
                    fill.color = ColorUtils.setAlphaComponent(palette.fill, 130)
                    c.drawRect(current.bounds, fill)
                    val gx = bounds.left + ux * (current.x + current.fineX / 100f)
                    val gy = bounds.top + uy * (current.y + current.fineY / 100f)
                    grid.color = ColorUtils.setAlphaComponent(palette.border, 150)
                    grid.strokeWidth = density * 0.9f
                    c.drawLine(gx, bounds.top, gx, bounds.bottom, grid)
                    c.drawLine(bounds.left, gy, bounds.right, gy, grid)
                }
                grid.color = palette.border
                grid.strokeWidth = density * 1.6f
                c.drawRect(current.bounds, grid)
                if (moving) drawGrabHandles(c, current.bounds)
                val ax = bounds.left + ux * (current.x + current.fineX / 100f)
                val ay = bounds.top + uy * (current.y + current.fineY / 100f)
                fill.color = palette.border
                c.drawCircle(ax, ay, 3.4f * density, fill)
                if (current.square) {
                    fill.color = palette.border
                    c.drawCircle(current.bounds.right, current.bounds.bottom, density * 6f, fill)
                    grid.color = surface
                    grid.strokeWidth = density * 1.2f
                    c.drawCircle(current.bounds.right, current.bounds.bottom, density * 6f, grid)
                }
            }
            if (dragging && model.magnetic && !resizing) {
                grid.color = palette.border
                grid.strokeWidth = density * 1.15f
                if (guideX.isFinite()) c.drawLine(guideX, 0f, guideX, h, grid)
                if (guideY.isFinite()) c.drawLine(0f, guideY, w, guideY, grid)
            }
            drawHud(c, w)
            c.restore()
        }

        private fun drawGrabHandles(c: Canvas, r: RectF) {
            val len = min(10f * density, min(r.width(), r.height()) * 0.3f)
            if (len <= 0f) return
            grid.color = palette.border
            grid.strokeWidth = density * 2.2f
            c.drawLine(r.left, r.top, r.left + len, r.top, grid)
            c.drawLine(r.left, r.top, r.left, r.top + len, grid)
            c.drawLine(r.right, r.top, r.right - len, r.top, grid)
            c.drawLine(r.right, r.top, r.right, r.top + len, grid)
            c.drawLine(r.left, r.bottom, r.left + len, r.bottom, grid)
            c.drawLine(r.left, r.bottom, r.left, r.bottom - len, grid)
            c.drawLine(r.right, r.bottom, r.right - len, r.bottom, grid)
            c.drawLine(r.right, r.bottom, r.right, r.bottom - len, grid)
        }

        private fun drawHud(c: Canvas, w: Float) {
            hudText.typeface = font
            hudText.textSize = UiTypography.CAPTION_SP * density
            val pad = 6f * density
            val lineH = 12.5f * density
            val left = 5f * density
            val top = 5f * density
            val badgeW = min(hudText.measureText(hudBadge) + pad * 2f, w * 0.5f)
            val textW = max(hudText.measureText(hudLine1), hudText.measureText(hudLine2))
            val boxW = min(textW + pad * 2f, (w - left * 2f - badgeW - 4f * density).coerceAtLeast(1f))
            val boxH = pad * 2f + lineH + (if (hudLine2.isNotEmpty()) lineH else 0f)
            hudFill.color = hudBg
            c.drawRoundRect(left, top, left + boxW, top + boxH, 5f * density, 5f * density, hudFill)
            hudText.color = hudTextColor
            hudText.textAlign = Paint.Align.LEFT
            val fm = hudText.fontMetrics
            val baseline = top + pad - fm.ascent
            c.drawText(hudLine1, left + pad, baseline, hudText)
            if (hudLine2.isNotEmpty()) c.drawText(hudLine2, left + pad, baseline + lineH, hudText)

            hudFill.color = palette.fill
            c.drawRoundRect(w - left - badgeW, top, w - left, top + lineH + pad * 1.2f, 4f * density, 4f * density, hudFill)
            hudText.color = palette.content
            hudText.textAlign = Paint.Align.RIGHT
            c.drawText(hudBadge, w - left - pad, top + pad * 0.6f - fm.ascent, hudText)
            hudText.textAlign = Paint.Align.LEFT
        }

        private fun snapDrag(pointerX: Float, pointerY: Float) {
            val sb = model.selectedBlock() ?: return
            val rendered = clock.blocks.getOrNull(model.selected) ?: return
            guideX = Float.NaN
            guideY = Float.NaN
            val rawX = (pointerX - area.left) / ux + dragOffsetX
            val rawY = (pointerY - area.top) / uy + dragOffsetY
            var tx = rawX
            var ty = rawY
            var snappedX = false
            var snappedY = false
            if (model.magnetic && !rendered.bounds.isEmpty) {
                val curAX = area.left + ux * (sb.x + sb.fineX / 100f)
                val curAY = area.top + uy * (sb.y + sb.fineY / 100f)
                alignRect.set(rendered.bounds)
                alignRect.offset(area.left + ux * rawX - curAX, area.top + uy * rawY - curAY)
                aligner.resetEmpty()
                aligner.addTarget(area.left, area.top, area.right, area.bottom)
                for (other in clock.blocks) {
                    if (other === rendered || !other.visible || other.bounds.isEmpty) continue
                    aligner.addTarget(other.bounds)
                }
                aligner.snap(alignRect, min(8 * density, min(ux, uy) * .36f))
                if (aligner.snappedX) {
                    tx = rawX + aligner.deltaX / ux
                    guideX = aligner.guideX
                    snappedX = true
                }
                if (aligner.snappedY) {
                    ty = rawY + aligner.deltaY / uy
                    guideY = aligner.guideY
                    snappedY = true
                }
            }
            val finalX = if (snappedX) tx else snapSub(rawX * 2f, clock.gx * 2) / 2f
            val finalY = if (snappedY) ty else snapSub(rawY * 2f, clock.gy * 2) / 2f
            model.setPositionHundredthsRaw(0, (finalX * 100f).roundToInt().coerceIn(0, clock.gx * 100))
            model.setPositionHundredthsRaw(1, (finalY * 100f).roundToInt().coerceIn(0, clock.gy * 100))
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (step <= 0f) return super.onTouchEvent(event)
            val x = event.x - sx
            val y = event.y - sy
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    guideX = Float.NaN
                    guideY = Float.NaN
                    startX = x
                    startY = y
                    moved = false
                    if (model.mode == ClockEditorMode.CANVAS_MOVE) {
                        model.cancelMove()
                        model.enterCanvasSelect()
                    }
                    val hit = clock.blocks.indexOfLast { it.visible && it.bounds.contains(x, y) }
                    if (hit >= 0) {
                        model.selectBlock(hit)
                        model.enterCanvasSelect()
                    } else {
                        model.endAdjust()
                    }
                    val current = clock.blocks.getOrNull(model.selected)
                    if (current == null) {
                        afterStateChange()
                        return false
                    }
                    resizing = current.visible && current.square &&
                        abs(current.bounds.right - x) < dp(15) &&
                        abs(current.bounds.bottom - y) < dp(15)
                    if (!resizing && !current.visible) return false
                    val sb = model.selectedBlock() ?: return false
                    model.beginInteraction()
                    if (resizing) {
                        dragOffsetX = x + y
                        dragOffsetY = current.yearSide.toFloat()
                    } else {
                        dragOffsetX = sb.x + sb.fineX / 100f - (x - area.left) / ux
                        dragOffsetY = sb.y + sb.fineY / 100f - (y - area.top) / uy
                    }
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    afterStateChange()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false
                        resizing = false
                        aligner.end()
                        guideX = Float.NaN
                        guideY = Float.NaN
                        model.cancelInteraction()
                        model.enterCanvasSelect()
                        afterStateChange()
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        dragging = false
                        resizing = false
                        aligner.end()
                        guideX = Float.NaN
                        guideY = Float.NaN
                        model.endInteraction()
                        model.enterCanvasSelect()
                        performClick()
                        afterStateChange()
                        return true
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) {
                        val sb = model.selectedBlock() ?: return true
                        if (resizing) {
                            val next = (dragOffsetY + (x + y - dragOffsetX) / min(ux, uy)).roundToInt()
                                .coerceIn(2, min(clock.gx, clock.gy))
                            if (next != sb.yearSide) {
                                model.setYearSideRaw(next)
                                afterStateChange()
                            }
                        } else {
                            if (abs(x - startX) > dp(3) || abs(y - startY) > dp(3)) moved = true
                            if (moved) {
                                snapDrag(x, y)
                                afterStateChange()
                            }
                        }
                        return true
                    }
                }
            }
            return super.onTouchEvent(event)
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }
}

// ---------------------------------------------------------------- Block <-> pure state mapping

internal fun Block.toState(): ClockBlockState = ClockBlockState(
    pattern = pattern, x = x, y = y, size = size, weight = weight, align = align,
    spacing = spacing, opacity = opacity, accent = accent, split = split,
    widthLimit = widthLimit, yearSide = yearSide, literal = literal, visible = visible,
    direction = direction, language = language, family = family, leading = leading,
    fineX = fineX, fineY = fineY, metric = metric, metricDisplay = metricDisplay,
    ringWidth = ringWidth, color = color
)

internal fun ClockBlockState.toBlock(): Block = Block(
    pattern = pattern, x = x, y = y, size = size, weight = weight, align = align,
    spacing = spacing, opacity = opacity, accent = accent, split = split,
    widthLimit = widthLimit, yearSide = yearSide, literal = literal, visible = visible,
    direction = direction, language = language, family = family, leading = leading,
    fineX = fineX, fineY = fineY, metric = metric, metricDisplay = metricDisplay,
    ringWidth = ringWidth, color = color
)
