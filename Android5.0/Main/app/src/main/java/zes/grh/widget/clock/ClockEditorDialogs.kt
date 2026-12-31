package zes.grh.widget.clock

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.FontManager
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import zes.grh.ui.settings.DialogCorners
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Theme-aware style shared by every secondary Clock Editor dialog.
 *
 * Focus rows use the restrained MD2 [DialogFocus.applyRow] tonal wash + 2.5dp start-edge accent
 * bar (no outline capsule). Text contrast is >= 4.5:1 on the dialog surface.
 */
internal class ClockDialogStyle(
    val activity: Activity,
    val prefs: SharedPreferences,
    val surface: Int,
    val ink: Int,
    val accent: Int,
    val dark: Boolean
) {
    val density: Float get() = activity.resources.displayMetrics.density
    val palette: DialogFocusPalette = ClockEditorThemeRules.palette(surface, accent, ink, dark)
    val font: Typeface get() = FontManager.current

    fun dp(n: Int): Int = (n * density).roundToInt()
    fun focusCorner(halfHeightDp: Int): Float =
        min(DialogCorners.radiusPx(prefs, density), halfHeightDp * density)
    fun text(): Int = ClockEditorThemeRules.text(ink, surface)
    fun valueText(): Int = ClockEditorThemeRules.valueText(surface, accent)
    fun secondaryText(): Int = ClockEditorThemeRules.secondaryText(surface, ink)
}

/** Block picker / choice list / block menu / align-and-snap menu / confirm rows. */
internal class ClockListDialog(
    private val style: ClockDialogStyle,
    private val keyConfig: KeyConfig,
    private val title: String,
    private val items: List<String>,
    initialIndex: Int = 0,
    private val message: String? = null,
    private val onPick: (Int) -> Unit
) {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val rows = ArrayList<TextView>()
    private var selected = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    private lateinit var scroll: ScrollView

    private fun move(delta: Int) {
        if (items.isEmpty()) return
        selected = ((selected + delta) % items.size + items.size) % items.size
        refresh()
    }

    private fun refresh() {
        for (i in rows.indices) {
            val tv = rows[i]
            val focused = i == selected
            DialogFocus.applyRow(tv, focused, style.palette, style.focusCorner(17), style.density)
            tv.text = "${i + 1}. ${items[i]}"
            tv.setTextColor(style.text())
            tv.setTypeface(style.font, if (focused) Typeface.BOLD else Typeface.NORMAL)
        }
        scrollToSelected()
    }

    private fun scrollToSelected() {
        if (!::scroll.isInitialized) return
        val current = rows.getOrNull(selected) ?: return
        scroll.post {
            if (current.top < scroll.scrollY) scroll.smoothScrollTo(0, current.top)
            else if (current.bottom > scroll.scrollY + scroll.height) {
                scroll.smoothScrollTo(0, current.bottom - scroll.height)
            }
        }
    }

    private fun pick() {
        val idx = selected
        if (idx !in items.indices) return
        dialog.dismiss()
        onPick(idx)
    }

    fun show() {
        if (items.isEmpty()) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> {
                    move(-1)
                    true
                }
                GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> {
                    move(1)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> {
                        pick()
                        return true
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> {
                        dialog.dismiss()
                        return true
                    }
                    else -> {
                        if (key.isDigit) {
                            val idx = if (key.digitValue == 0) 9 else key.digitValue - 1
                            if (idx in items.indices) {
                                selected = idx
                                refresh()
                                pick()
                                return true
                            }
                        }
                        return false
                    }
                }
            }
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
        }
        root.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.text())
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(4))
        }, LinearLayout.LayoutParams(-1, -2))
        if (!message.isNullOrEmpty()) {
            root.addView(TextView(activity).apply {
                text = message
                textSize = UiTypography.ROW_SP
                typeface = style.font
                setTextColor(style.secondaryText())
                setLineSpacing(0f, 1.1f)
                setPadding(style.dp(16), 0, style.dp(16), style.dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, style.dp(4), 0, style.dp(8))
        }
        rows.clear()
        for (i in items.indices) {
            val tv = TextView(activity).apply {
                textSize = UiTypography.ROW_SP
                typeface = style.font
                setPadding(style.dp(16), style.dp(9), style.dp(16), style.dp(9))
                maxLines = 2
                isFocusable = false
                isFocusableInTouchMode = false
                setOnClickListener {
                    selected = i
                    refresh()
                    pick()
                }
            }
            rows.add(tv)
            listBox.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(2) })
        }
        scroll = ScrollView(activity).apply { addView(listBox) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(soft)
        dialog.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(
                center = activity.getString(R.string.ce_soft_ok),
                rightBottom = activity.getString(R.string.ce_soft_back)
            )
        )
        PanelMotion.applyInstant(dialog)
        refresh()
        dialog.show()
    }
}

/** Single-value stepper/numeric input used by every numeric list row. */
internal class ClockNumberDialog(
    private val style: ClockDialogStyle,
    private val keyConfig: KeyConfig,
    private val title: String,
    initial: Int,
    private val range: IntRange,
    private val step: Int,
    private val format: (Int) -> String,
    private val onCommit: (Int) -> Unit
) {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private var value = initial.coerceIn(range.first, range.last)
    private var buffer = ""
    private lateinit var valueView: TextView
    private lateinit var errorView: TextView

    private fun refresh() {
        valueView.text = if (buffer.isNotEmpty()) buffer else format(value)
        if (buffer.isEmpty()) errorView.text = "" else errorView.text = activity.getString(R.string.ce_number_typing)
        valueView.setTextColor(style.valueText())
    }

    private fun adjust(delta: Int, big: Boolean, repeatCount: Int = 0) {
        buffer = ""
        val multiplier = if (big) 1 else clockEditorRepeatMultiplier(repeatCount)
        val amount = step * (if (big) 10 else 1) * multiplier
        value = (value + delta * amount).coerceIn(range.first, range.last)
        refresh()
    }

    private fun typeDigit(digit: Int) {
        if (buffer.length >= 8) return
        buffer += digit.toString()
        refresh()
    }

    private fun toggleSign() {
        buffer = when {
            buffer.startsWith("-") -> buffer.substring(1)
            buffer.isEmpty() -> "-"
            else -> "-$buffer"
        }
        refresh()
    }

    private fun submit() {
        if (buffer.isNotEmpty()) {
            val parsed = buffer.toIntOrNull()
            if (parsed == null) {
                errorView.text = activity.getString(R.string.ce_number_error)
                return
            }
            value = parsed.coerceIn(range.first, range.last)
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
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_LEFT -> {
                    adjust(-1, false, repeatCount)
                    true
                }
                GarahoKey.DPAD_RIGHT -> {
                    adjust(1, false, repeatCount)
                    true
                }
                GarahoKey.DPAD_UP -> {
                    adjust(-1, true)
                    true
                }
                GarahoKey.DPAD_DOWN -> {
                    adjust(1, true)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    submit()
                    true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    back()
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> {
                    adjust(-1, false)
                    true
                }
                GarahoKey.SOFT_RIGHT_TOP -> {
                    adjust(1, false)
                    true
                }
                GarahoKey.STAR -> {
                    toggleSign()
                    true
                }
                else -> {
                    if (key.isDigit) {
                        typeDigit(key.digitValue)
                        true
                    } else false
                }
            }
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(10))
        }
        root.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.text())
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(-1, -2))
        valueView = TextView(activity).apply {
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            typeface = Typeface.create(style.font, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, style.dp(14), 0, style.dp(6))
            setTextIsSelectable(false)
        }
        root.addView(valueView, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_number_range_fmt, range.first, range.last)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2))
        errorView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.valueText())
            gravity = Gravity.CENTER
            setPadding(0, style.dp(4), 0, 0)
        }
        root.addView(errorView, LinearLayout.LayoutParams(-1, -2))
        root.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_number_hint)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            gravity = Gravity.CENTER
            setPadding(0, style.dp(6), 0, style.dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(
            ClockDialogButtons.confirmRow(
                style,
                activity.getString(R.string.ce_soft_cancel),
                { dialog.dismiss() },
                activity.getString(R.string.ce_soft_ok),
                { submit() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(8) }
        )

        val soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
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
        PanelMotion.applyInstant(dialog)
        refresh()
        dialog.show()
    }
}

/**
 * Exact geometry panel: a full-screen Settings-style keypad page (flat surface, 22sp page title,
 * full-width rows, bound SoftkeyBar, shared PanelMotion) instead of the old bottom sheet.
 * Edits are transactional: OK commits one undo snapshot, Back restores the pre-open snapshot.
 */
internal class ClockGeometryDialog(
    private val style: ClockDialogStyle,
    private val keyConfig: KeyConfig,
    private val model: ClockEditorModel,
    private val before: String,
    private val onChanged: () -> Unit,
    private val onClosed: () -> Unit
) {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val fields: List<ClockEditorGeometry> = model.geometryFields()
    private val rows = ArrayList<LinearLayout>()
    private val labels = ArrayList<TextView>()
    private val values = ArrayList<TextView>()
    private var selectedField = 0
    private var buffer = ""
    private var error = ""
    private var resolved = false
    private lateinit var scroll: ScrollView
    private lateinit var rangeView: TextView
    private lateinit var errorView: TextView

    private fun labelFor(field: ClockEditorGeometry): String = when (field) {
        ClockEditorGeometry.SUB_X -> activity.getString(R.string.ce_geometry_row_x)
        ClockEditorGeometry.SUB_Y -> activity.getString(R.string.ce_geometry_row_y)
        ClockEditorGeometry.FINE_X -> activity.getString(R.string.ce_geometry_row_fine_x)
        ClockEditorGeometry.FINE_Y -> activity.getString(R.string.ce_geometry_row_fine_y)
        ClockEditorGeometry.SIZE -> activity.getString(R.string.widget_clock_size)
        ClockEditorGeometry.WIDTH -> activity.getString(R.string.widget_clock_width)
        ClockEditorGeometry.YEAR_SIDE -> activity.getString(R.string.widget_clock_year_side)
        ClockEditorGeometry.OPACITY -> activity.getString(R.string.widget_clock_opacity)
        ClockEditorGeometry.LEADING -> activity.getString(R.string.widget_clock_leading)
    }

    private fun displayValue(field: ClockEditorGeometry): String {
        val value = model.geometryValue(field)
        return when (field) {
            ClockEditorGeometry.SUB_X -> activity.getString(R.string.ce_geometry_sub_fmt, value, model.subCols)
            ClockEditorGeometry.SUB_Y -> activity.getString(R.string.ce_geometry_sub_fmt, value, model.subRows)
            ClockEditorGeometry.FINE_X, ClockEditorGeometry.FINE_Y,
            ClockEditorGeometry.SIZE, ClockEditorGeometry.WIDTH,
            ClockEditorGeometry.YEAR_SIDE -> value.toString()
            ClockEditorGeometry.OPACITY, ClockEditorGeometry.LEADING -> "$value%"
        }
    }

    private fun refresh() {
        val field = fields.getOrNull(selectedField) ?: return
        for (i in fields.indices) {
            val focused = i == selectedField
            DialogFocus.applyRow(rows[i], focused, style.palette, style.focusCorner(15), style.density)
            labels[i].setTextColor(if (focused) style.palette.content else style.text())
            values[i].setTextColor(if (focused) style.palette.content else style.valueText())
            labels[i].typeface = style.font
            values[i].typeface = style.font
            labels[i].text = labelFor(fields[i])
            values[i].text = if (focused && buffer.isNotEmpty()) buffer else displayValue(fields[i])
        }
        val range = model.geometryRange(field)
        rangeView.text = activity.getString(R.string.ce_number_range_fmt, range.first, range.last)
        errorView.text = if (error.isNotEmpty()) error else if (buffer.isNotEmpty()) {
            activity.getString(R.string.ce_number_typing)
        } else ""
        val current = rows.getOrNull(selectedField) ?: return
        scroll.post {
            if (current.top < scroll.scrollY) scroll.smoothScrollTo(0, current.top)
            else if (current.bottom > scroll.scrollY + scroll.height) {
                scroll.smoothScrollTo(0, current.bottom - scroll.height)
            }
        }
    }

    private fun moveField(delta: Int) {
        if (fields.isEmpty()) return
        selectedField = ((selectedField + delta) % fields.size + fields.size) % fields.size
        buffer = ""
        error = ""
        refresh()
    }

    private fun adjust(delta: Int, repeatCount: Int) {
        val field = fields.getOrNull(selectedField) ?: return
        buffer = ""
        error = ""
        if (model.adjustGeometry(field, delta, repeatCount)) onChanged()
        refresh()
    }

    private fun applyTyped() {
        val field = fields.getOrNull(selectedField) ?: return
        val parsed = buffer.toIntOrNull()
        if (parsed == null) {
            error = activity.getString(R.string.ce_number_error)
            refresh()
            return
        }
        error = ""
        buffer = ""
        model.setGeometry(field, parsed)
        onChanged()
        refresh()
    }

    private fun applyTypedOrFinish() {
        if (buffer.isNotEmpty()) applyTyped() else close(commit = true)
    }

    private fun finishFromButton() {
        if (buffer.isNotEmpty()) {
            applyTyped()
            if (buffer.isNotEmpty()) return
        }
        close(commit = true)
    }

    private fun cancelFromButton() {
        buffer = ""
        error = ""
        close(commit = false)
    }

    private fun cancelOrClear() {
        if (buffer.isNotEmpty()) {
            buffer = ""
            error = ""
            refresh()
        } else {
            close(commit = false)
        }
    }

    private fun close(commit: Boolean) {
        if (resolved) return
        resolved = true
        if (commit) model.commitUndoBefore(before) else model.restore(before)
        onChanged()
        dialog.dismiss()
    }

    fun show() {
        if (fields.isEmpty()) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> {
                    moveField(-1)
                    true
                }
                GarahoKey.DPAD_DOWN -> {
                    moveField(1)
                    true
                }
                GarahoKey.DPAD_LEFT -> {
                    adjust(-1, repeatCount)
                    true
                }
                GarahoKey.DPAD_RIGHT -> {
                    adjust(1, repeatCount)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    applyTypedOrFinish()
                    true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    cancelOrClear()
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> {
                    adjust(-1, 0)
                    true
                }
                GarahoKey.SOFT_RIGHT_TOP -> {
                    adjust(1, 0)
                    true
                }
                GarahoKey.STAR -> {
                    buffer = when {
                        buffer.startsWith("-") -> buffer.substring(1)
                        buffer.isEmpty() -> "-"
                        else -> "-$buffer"
                    }
                    refresh()
                    true
                }
                else -> {
                    if (key.isDigit && buffer.length < 8) {
                        buffer += key.digitValue.toString()
                        error = ""
                        refresh()
                        true
                    } else false
                }
            }
        }
        dialog.returnHomeAction = { cancelOrClear() }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(4))
        }
        header.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_geometry_title)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.text())
        })
        header.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_geometry_hint)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            setPadding(0, style.dp(2), 0, 0)
        })
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, style.dp(2), 0, style.dp(2))
        }
        rows.clear()
        labels.clear()
        values.clear()
        for (field in fields) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(style.dp(16), style.dp(7), style.dp(16), style.dp(7))
                isClickable = true
                isFocusable = false
                isFocusableInTouchMode = false
                setOnClickListener {
                    selectedField = fields.indexOf(field)
                    buffer = ""
                    error = ""
                    refresh()
                }
            }
            val label = TextView(activity).apply {
                textSize = UiTypography.ROW_SP
                typeface = style.font
                maxLines = 1
            }
            val value = TextView(activity).apply {
                textSize = UiTypography.VALUE_SP
                typeface = style.font
                gravity = Gravity.END
                maxLines = 1
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(value, LinearLayout.LayoutParams(-2, -2))
            rows.add(row)
            labels.add(label)
            values.add(value)
            listBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(2) })
        }
        scroll = ScrollView(activity).apply { addView(listBox) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        rangeView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            gravity = Gravity.CENTER
            setPadding(style.dp(8), style.dp(2), style.dp(8), 0)
        }
        root.addView(rangeView, LinearLayout.LayoutParams(-1, -2))
        errorView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.valueText())
            gravity = Gravity.CENTER
            setPadding(style.dp(8), style.dp(1), style.dp(8), style.dp(2))
        }
        root.addView(errorView, LinearLayout.LayoutParams(-1, -2))
        root.addView(
            ClockDialogButtons.confirmRow(
                style,
                activity.getString(R.string.ce_soft_cancel),
                { cancelFromButton() },
                activity.getString(R.string.ce_soft_finish),
                { finishFromButton() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(6) }
        )

        val soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(soft)
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = "−",
                center = activity.getString(R.string.ce_soft_finish),
                rightTop = "+",
                rightBottom = activity.getString(R.string.ce_soft_cancel)
            )
        )
        PanelMotion.applyInstant(dialog)
        dialog.setOnDismissListener {
            if (!resolved) {
                model.restore(before)
                onChanged()
            }
            onClosed()
        }
        refresh()
        dialog.show()
    }
}

/**
 * Pattern / literal text editor. Built on KeypadDialog (window corners + hang-up registration)
 * and forwards ordinary typing keys to the focused EditText so the system IME can compose text;
 * OK applies (only when valid) and Back cancels. Invalid input never reaches the model.
 */
internal class ClockTextDialog(
    private val style: ClockDialogStyle,
    private val keyConfig: KeyConfig,
    private val title: String,
    initial: String,
    private val literal: Boolean,
    private val onApply: (String) -> Boolean,
    private val onClosed: () -> Unit
) {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val input: EditText
    private lateinit var errorView: TextView

    init {
        input = EditText(activity).apply {
            typeface = style.font
            textSize = UiTypography.ROW_SP
            setTextColor(style.text())
            setHintTextColor(style.secondaryText())
            hint = activity.getString(if (literal) R.string.widget_clock_literal else R.string.widget_clock_pattern)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(128))
            setText(initial)
            setSelection(text.length)
            backgroundTintList = android.content.res.ColorStateList.valueOf(style.palette.indicator)
        }
    }

    private fun validNow(): Boolean = ClockEditorPatterns.isValid(input.text.toString(), literal)

    private fun refreshError() {
        val text = input.text.toString()
        val valid = ClockEditorPatterns.isValid(text, literal)
        errorView.text = if (valid) "" else activity.getString(R.string.ce_text_invalid)
    }

    private fun submit() {
        if (!validNow()) {
            refreshError()
            return
        }
        val text = input.text.toString()
        if (onApply(text)) dialog.dismiss() else refreshError()
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.rawKeyInterceptor = { event ->
            val logical = keyConfig.resolveKey(event.keyCode, event.scanCode)
            when {
                event.keyCode == KeyEvent.KEYCODE_BACK || logical == GarahoKey.BACK ||
                    logical == GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    if (event.action == KeyEvent.ACTION_UP) dialog.dismiss()
                    true
                }
                logical == GarahoKey.OK ||
                    event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN) submit()
                    true
                }
                logical == GarahoKey.SOFT_LEFT_TOP -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        input.setText("")
                        input.setSelection(0)
                    }
                    true
                }
                else -> {
                    input.dispatchKeyEvent(event)
                    true
                }
            }
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(8))
        }
        root.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.text())
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(activity).apply {
            text = activity.getString(if (literal) R.string.ce_text_hint_literal else R.string.ce_text_hint_pattern)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            setPadding(0, style.dp(3), 0, style.dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(input, LinearLayout.LayoutParams(-1, -2))
        errorView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.valueText())
            setPadding(0, style.dp(4), 0, 0)
        }
        root.addView(errorView, LinearLayout.LayoutParams(-1, -2))
        if (!literal) {
            root.addView(TextView(activity).apply {
                text = activity.getString(R.string.widget_clock_format_hint)
                textSize = UiTypography.HINT_SP
                typeface = style.font
                setTextColor(style.secondaryText())
                setPadding(0, style.dp(6), 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(
            ClockDialogButtons.confirmRow(
                style,
                activity.getString(R.string.ce_soft_cancel),
                { dialog.dismiss() },
                activity.getString(R.string.ce_soft_apply),
                { submit() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = style.dp(10)
                bottomMargin = style.dp(6)
            }
        )
        root.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(soft)
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = activity.getString(R.string.ce_soft_clear),
                center = activity.getString(R.string.ce_soft_apply),
                rightBottom = activity.getString(R.string.ce_soft_cancel)
            )
        )
        input.doAfterTextChanged { refreshError() }
        dialog.setOnDismissListener { onClosed() }
        PanelMotion.applyInstant(dialog)
        refreshError()
        dialog.show()
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        input.requestFocus()
    }
}

/**
 * Shared borderless MD2 text actions for secondary dialogs: neutral cancel and accent confirm.
 * No fill, no outline capsule — only the 13sp Medium label and a 44dp touch target.
 */
internal object ClockDialogButtons {
    fun confirmRow(
        style: ClockDialogStyle,
        cancelText: String,
        onCancel: () -> Unit,
        confirmText: String,
        onConfirm: () -> Unit
    ): LinearLayout = LinearLayout(style.activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(
            secondary(style, cancelText, onCancel),
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = style.dp(8) }
        )
        addView(primary(style, confirmText, onConfirm), LinearLayout.LayoutParams(0, -2, 1f))
    }

    fun primary(style: ClockDialogStyle, text: String, onClick: () -> Unit): TextView =
        TextView(style.activity).apply {
            this.text = text
            textSize = UiTypography.BUTTON_SP
            typeface = Typeface.create(style.font, Typeface.BOLD)
            gravity = Gravity.CENTER
            minimumHeight = style.dp(44)
            setPadding(style.dp(12), style.dp(9), style.dp(12), style.dp(9))
            isFocusable = false
            isFocusableInTouchMode = false
            background = null
            setTextColor(style.valueText())
            setOnClickListener { onClick() }
        }

    fun secondary(style: ClockDialogStyle, text: String, onClick: () -> Unit): TextView =
        TextView(style.activity).apply {
            this.text = text
            textSize = UiTypography.BUTTON_SP
            typeface = style.font
            gravity = Gravity.CENTER
            minimumHeight = style.dp(44)
            setPadding(style.dp(12), style.dp(9), style.dp(12), style.dp(9))
            isFocusable = false
            isFocusableInTouchMode = false
            background = null
            setTextColor(style.secondaryText())
            setOnClickListener { onClick() }
        }
}
