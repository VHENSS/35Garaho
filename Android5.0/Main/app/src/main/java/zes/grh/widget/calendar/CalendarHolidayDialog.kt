package zes.grh.widget.calendar

import android.content.res.ColorStateList
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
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
 * Keypad-first full-screen sub-page for "Additional days off".
 *
 * The only text field of the Calendar editor lives here, inside a real [KeypadDialog] with the
 * same softkey bar / hang-up wiring / fresh-press barrier as every other editor page:
 *  - D-pad and the physical number keys are forwarded to the [EditText] (touch + IME still work);
 *  - OK applies, Back / right-bottom softkey cancels, left-top softkey clears;
 *  - invalid dates never reach the draft: the exact legacy validator reports
 *    `widget_holiday_error` (first offending token, truncated to 24 chars like the old dialog).
 *
 * Nothing is persisted here — the caller only receives the raw text and normalises/dedupes it at
 * Save, exactly like the old EditText did.
 */
internal class CalendarHolidayDialog(
    private val style: ClockDialogStyle,
    private val keyConfig: KeyConfig,
    private val initial: String,
    private val onApply: (String) -> Unit,
    private val onClosed: () -> Unit
) {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val input: EditText = EditText(activity).apply {
        typeface = style.font
        textSize = UiTypography.ROW_SP
        setTextColor(style.text())
        setHintTextColor(style.secondaryText())
        hint = "01-01  2026-12-25"
        setText(initial)
        setSelection(text.length)
        filters = arrayOf(InputFilter.LengthFilter(4096))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        minLines = 3
        maxLines = 10
        gravity = Gravity.TOP or Gravity.START
        setPadding(style.dp(10), style.dp(8), style.dp(10), style.dp(8))
        backgroundTintList = ColorStateList.valueOf(style.palette.indicator)
    }
    private lateinit var errorView: TextView

    private fun errorText(token: String): String =
        activity.getString(R.string.widget_holiday_error, token.take(24))

    private fun refreshError() {
        if (!::errorView.isInitialized) return
        val token = CalendarEditorModel.holidayError(input.text.toString())
        errorView.text = if (token == null) "" else errorText(token)
    }

    private fun submit() {
        val text = input.text.toString()
        val token = CalendarEditorModel.holidayError(text)
        if (token != null) {
            errorView.text = errorText(token)
            return
        }
        onApply(text)
        dialog.dismiss()
    }

    private fun clear() {
        input.setText("")
        input.setSelection(0)
        refreshError()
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
                    if (event.action == KeyEvent.ACTION_DOWN) clear()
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
            text = activity.getString(R.string.widget_holidays)
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.text())
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.widget_holiday_help)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryText())
            setPadding(0, style.dp(3), 0, style.dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(input, LinearLayout.LayoutParams(-1, 0, 1f))
        errorView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.valueText())
            setPadding(0, style.dp(4), 0, 0)
        }
        root.addView(errorView, LinearLayout.LayoutParams(-1, -2))
        // Touch users get the same Apply / Cancel actions as the OK / Back hardware path:
        // softkey labels alone are display-only, so the sub-page needs real tappable buttons.
        root.addView(
            ClockDialogButtons.confirmRow(
                style,
                activity.getString(R.string.ce_soft_cancel),
                { dialog.dismiss() },
                activity.getString(R.string.ce_soft_apply),
                { submit() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = style.dp(8)
                bottomMargin = style.dp(4)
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
        // Keypad-first: keep the IME out of the way on entry so hardware keys reach the field;
        // touching the EditText still opens the soft keyboard normally.
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        )
        input.requestFocus()
    }
}
