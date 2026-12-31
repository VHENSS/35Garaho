package zes.grh.widget

import android.view.Gravity
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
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
import zes.grh.widget.clock.ClockDialogButtons
import zes.grh.widget.clock.ClockDialogStyle

/**
 * Keypad-first numeric sub-page used by the Calendar editor (title size, X / Y offsets).
 *
 * It is the keypad equivalent of the old slider + double-tap [zes.grh.ui.settings.NumberEdit]
 * combination, with the same range and exact whole-number entry:
 *  - D-pad Left / Right step by 1 (hold accelerates), Up / Down step by 10;
 *  - digits type an exact value, `*` toggles the sign (for the -100..100 offsets);
 *  - OK applies, Back / right-bottom softkey cancels, left-top / right-top softkeys step -/+;
 *  - touch users get real −10 / −1 / +1 / +10 buttons plus the shared Cancel / Apply row
 *    (softkey labels alone are display-only).
 *
 * Layout follows [ClockDialogStyle] / [ClockDialogButtons] so focus, colours, corners and
 * typography are the same family as ClockEditor and every other keypad sub-page here.
 */
internal class WidgetKeypadNumberDialog(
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
        errorView.text = if (buffer.isEmpty()) "" else activity.getString(R.string.ce_number_typing)
    }

    private fun adjust(delta: Int, big: Boolean, repeatCount: Int = 0) {
        buffer = ""
        val multiplier = if (big) 1 else KeypadWidgetEditorMath.repeatMultiplier(repeatCount)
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

    private fun stepButton(label: String, delta: Int, big: Boolean): TextView =
        ClockDialogButtons.secondary(style, label) { adjust(delta, big) }.apply {
            minimumHeight = style.dp(44)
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
                else -> if (key.isDigit) {
                    typeDigit(key.digitValue)
                    true
                } else false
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
        }, LinearLayout.LayoutParams(-1, -2))
        valueView = TextView(activity).apply {
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            typeface = UiTypography.headingFace(style.font)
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
        root.addView(android.view.View(activity), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.ce_number_hint)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            gravity = Gravity.CENTER
            setPadding(0, style.dp(6), 0, style.dp(8))
        }, LinearLayout.LayoutParams(-1, -2))

        // Touch fallback: the four step buttons mirror D-pad Left/Right (1) and Up/Down (10).
        val stepRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val steps = listOf(
            "−10" to (-1 to true),
            "−1" to (-1 to false),
            "+1" to (1 to false),
            "+10" to (1 to true)
        )
        steps.forEachIndexed { index, (label, action) ->
            stepRow.addView(
                stepButton(label, action.first, action.second),
                LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index < steps.lastIndex) rightMargin = style.dp(6)
                }
            )
        }
        root.addView(stepRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(
            ClockDialogButtons.confirmRow(
                style,
                activity.getString(R.string.ce_soft_cancel),
                { dialog.dismiss() },
                activity.getString(R.string.ce_soft_ok),
                { submit() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = style.dp(8)
                bottomMargin = style.dp(6)
            }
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
