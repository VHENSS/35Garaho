package zes.grh.ui.settings

import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.theme.FontManager
import zes.grh.garaho.GlobalHomeNavigator
import zes.grh.garaho.PanelMotion
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * Double-tap a slider's numeric readout to open a small keyboard dialog. No EditText
 * is added to the settings row itself; the text field is created only inside the dialog.
 *
 * [scale] maps the stored integer slider value to the printed number (for example a
 * 0.0–45.0% clock padding slider stores 0–450 with scale 10).
 */
internal object NumberEdit {
    fun attach(
        view: TextView, activity: Context, title: String, unit: String,
        low: Int, high: Int, scale: Int = 1, decimals: Int = 0,
        current: () -> Int, ink: Int, accent: Int, onValue: (Int) -> Unit
    ) {
        val density = activity.resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        fun format(raw: Int): String = if (decimals == 0 || scale == 1) raw.toString()
        else String.format(Locale.US, "%.${decimals}f", raw.toDouble() / scale)
        fun shown(raw: Int) = format(raw) + unit
        fun parsed(text: String): Int? {
            val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
            if (!value.isFinite()) return null
            val scaled = value * scale
            val rawLong = round(scaled).toLong()
            if (rawLong !in low.toLong()..high.toLong()) return null
            if (scale == 1 && abs(value - rawLong.toDouble()) > 1e-6) return null
            return rawLong.toInt()
        }

        var dialog: AlertDialog? = null
        fun open() {
            if (dialog?.isShowing == true) return
            val input = EditText(activity).apply {
                typeface = FontManager.current
                setTextColor(ink)
                setHintTextColor(ColorUtils.setAlphaComponent(ink, 120))
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                setSingleLine()
                filters = arrayOf(InputFilter.LengthFilter(16))
                hint = unit.trim().ifEmpty { null }
                setText(format(current()))
                selectAll()
                imeOptions = EditorInfo.IME_ACTION_DONE
            }
            val body = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(6), dp(24), 0)
                addView(input, LinearLayout.LayoutParams(-1, -2))
                addView(TextView(activity).apply {
                    text = activity.getString(R.string.number_edit_range, shown(low), shown(high))
                    textSize = 12f
                    setTextColor(ColorUtils.setAlphaComponent(ink, 155))
                    typeface = FontManager.current
                    setPadding(0, dp(8), 0, 0)
                }, LinearLayout.LayoutParams(-1, -2))
            }
            val next = AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(body)
                .setNegativeButton(R.string.z_cancel, null)
                .setPositiveButton(R.string.gui_s_023, null)
                .create()
            fun submit() {
                val raw = parsed(input.text.toString())
                if (raw == null) {
                    input.error = activity.getString(R.string.number_edit_error, shown(low), shown(high))
                    return
                }
                onValue(raw)
                next.dismiss()
            }
            next.setOnShowListener {
                GlobalHomeNavigator.registerDismisser(next) { next.dismiss() }
                next.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
            }
            input.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
            }
            // Hang-up / global home equals Cancel: submit() is not called, so no value is written.
            next.setOnKeyListener { _, _, event -> GlobalHomeNavigator.handleHangupKey(event) }
            next.setOnDismissListener { GlobalHomeNavigator.unregisterDismisser(next) }
            dialog = next
            // Numeric editor opened from a Settings slider: internal child dialog, 0ms.
            PanelMotion.applyInstant(next)
            next.show()
            next.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            input.requestFocus()
            input.selectAll()
        }

        val detector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                open()
                return true
            }
        })
        view.isClickable = true
        view.isFocusable = true
        view.setOnClickListener { }
        view.contentDescription = title + ", " + shown(current()) + ". " + activity.getString(R.string.number_edit_hint)
        view.setOnTouchListener { v, event ->
            val handled = detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            handled || event.actionMasked == MotionEvent.ACTION_UP
        }
    }
}
