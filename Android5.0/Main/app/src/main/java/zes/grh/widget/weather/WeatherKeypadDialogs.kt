package zes.grh.widget.weather

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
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

/** Shared colour/typography rules for the Weather keypad sub-dialogs. */
internal class WeatherKeypadStyle(
    val activity: Activity,
    val prefs: SharedPreferences,
    val surface: Int,
    val ink: Int,
    val accent: Int
) {
    val density: Float = activity.resources.displayMetrics.density
    val palette: DialogFocusPalette = DialogFocus.palette(surface, accent, ink)
    val font: Typeface get() = FontManager.current
    val textColor: Int = DialogFocus.contentOn(surface, ink)
    val valueColor: Int = DialogFocus.ensureContrast(accent, surface, 4.5)
    val secondaryColor: Int = DialogFocus.ensureContrast(DialogFocus.blend(ink, surface, 0.30f), surface, 4.0)
    val borderPx: Float get() = 2f * density
    val secondaryButtonBg: Int = DialogFocus.blend(surface, ink, if (palette.dark) 0.16f else 0.06f)
    val secondaryButtonText: Int = DialogFocus.contentOn(secondaryButtonBg, ink)

    fun dp(n: Int): Int = (n * density).roundToInt()
    fun focusCorner(halfHeightDp: Int): Float =
        min(DialogCorners.radiusPx(prefs, density), halfHeightDp * density)
}

/** Both weather sub-dialogs can be dismissed by their parent (hang-up, Home reset, close()). */
internal interface WeatherKeypadChild {
    fun dismiss()
}

/**
 * Full-screen keypad choice list used for provider/size/layout/interval/JMA-area/city pickers,
 * the quick menu and clear confirmation. D-pad Up/Down or Left/Right wraps through every entry,
 * digit keys quick-pick 1..9/0, OK applies, Back/right-bottom cancels. Rows are touch-clickable
 * and use the shared high-contrast [DialogFocus] palette.
 */
internal class WeatherChoiceDialog(
    private val style: WeatherKeypadStyle,
    private val keyConfig: KeyConfig,
    private val title: String,
    private val items: List<String>,
    initialIndex: Int = 0,
    private val message: String? = null,
    private val onPick: (Int) -> Unit
) : WeatherKeypadChild {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val rows = ArrayList<TextView>()
    private var selected = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    private lateinit var scroll: ScrollView
    private lateinit var countView: TextView
    private var picked = false

    override fun dismiss() = dialog.dismiss()

    private fun move(delta: Int) {
        if (items.isEmpty()) return
        selected = WeatherKeypadModel.wrap(selected, delta, items.size)
        refresh()
    }

    private fun refresh() {
        for (i in rows.indices) {
            val tv = rows[i]
            val focused = i == selected
            DialogFocus.applyRow(tv, focused, style.palette, style.focusCorner(17), style.density)
            tv.text = "${i + 1}. ${items[i]}"
            tv.setTextColor(style.textColor)
            tv.setTypeface(style.font, if (focused) Typeface.BOLD else Typeface.NORMAL)
        }
        if (::countView.isInitialized) {
            countView.text = "${selected + 1}/${items.size}"
            countView.setTextColor(style.secondaryColor)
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
        if (picked) return
        val index = selected
        if (index !in items.indices) return
        picked = true
        dialog.dismiss()
        onPick(index)
    }

    fun show() {
        if (items.isEmpty()) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.keyController.longPressableKeys = emptySet()
        dialog.keyController.doublePressKeys = emptySet()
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

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    pick()
                    true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> {
                    dialog.dismiss()
                    true
                }
                else -> {
                    if (key.isDigit) {
                        val index = if (key.digitValue == 0) 9 else key.digitValue - 1
                        if (index in items.indices) {
                            selected = index
                            refresh()
                            pick()
                        }
                        true
                    } else false
                }
            }
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(4))
        }
        header.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.textColor)
            maxLines = 2
        }, LinearLayout.LayoutParams(0, -2, 1f))
        countView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryColor)
            gravity = Gravity.END
            setPadding(style.dp(8), 0, 0, 0)
        }
        header.addView(countView, LinearLayout.LayoutParams(-2, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        if (!message.isNullOrEmpty()) {
            root.addView(TextView(activity).apply {
                text = message
                textSize = UiTypography.ROW_SP
                typeface = style.font
                setTextColor(style.secondaryColor)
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
            DialogFocus.stripNativeFocus(tv)
            rows.add(tv)
            listBox.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(2) })
        }
        scroll = ScrollView(activity).apply {
            addView(listBox)
            clipToPadding = false
            isFillViewport = true
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.garaho_font_editor_pick_hint)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryColor)
            setPadding(style.dp(16), style.dp(2), style.dp(16), style.dp(2))
            maxLines = 2
        }, LinearLayout.LayoutParams(-1, -2))

        val soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        DialogFocus.blockDescendantFocus(root)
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

/**
 * Keypad-first text entry subpage. An EditText stays available for touch/IME input while the
 * physical keypad edits the same buffer through [WeatherKeypadTextModel]:
 *
 *  - D-pad Left/Right moves the cursor, Up/Down chooses/cycles the pending character;
 *  - OK commits the pending character and applies; Right commits; # / Delete removes; * / Clear clears;
 *  - digit keys jump through phone-keypad groups (digit input in 123 mode);
 *  - the left-top softkey cycles abc → ABC → 123 → #+=.
 *
 * No focus trap: the field is not requested on open and the dialog never traps Back.
 */
internal class WeatherTextDialog(
    private val style: WeatherKeypadStyle,
    private val keyConfig: KeyConfig,
    private val title: String,
    private val hint: String?,
    initial: String,
    private val multiLine: Boolean,
    private val password: Boolean,
    private val maxLength: Int,
    private val onApply: (String) -> Unit
) : WeatherKeypadChild {
    private val activity = style.activity
    private val dialog = KeypadDialog(activity, keyConfig, style.prefs)
    private val model = WeatherKeypadTextModel(initial, maxLength)
    private lateinit var input: EditText
    private lateinit var previewView: TextView
    private lateinit var statusView: TextView
    private lateinit var soft: SoftkeyBarView
    private var syncing = false
    private var submitted = false

    override fun dismiss() = dialog.dismiss()

    private fun pushToEditor() {
        if (!::input.isInitialized) return
        syncing = true
        input.setText(model.text)
        input.setSelection(model.cursor.coerceIn(0, model.text.length))
        syncing = false
    }

    /** Mirrors a touch/IME edit back into the model unless the two are already in sync. */
    private fun pullFromEditor() {
        if (!::input.isInitialized) return
        val value = input.text?.toString().orEmpty()
        val selection = input.selectionStart.coerceAtLeast(0)
        if (value != model.text || selection != model.cursor) model.updateFromText(value, selection)
    }

    private fun refreshPreview() {
        if (!::previewView.isInitialized) return
        previewView.text = model.preview(password)
        if (!::statusView.isInitialized) return
        val pending = model.pending
        statusView.text = buildString {
            append(model.mode.label)
            append("  ·  ")
            append(model.cursor + 1)
            append('/')
            append(model.text.length + 1)
            if (pending != null) {
                append("  ·  [")
                append(pending)
                append(']')
            }
        }
    }

    private fun refresh() {
        pushToEditor()
        refreshPreview()
        if (::soft.isInitialized) {
            soft.updateScene(
                SoftkeyScene.EDITOR,
                SoftkeyLabels(
                    leftTop = model.mode.label,
                    leftBottom = activity.getString(R.string.widget_clock_remove),
                    center = activity.getString(R.string.ce_soft_apply),
                    rightTop = activity.getString(R.string.ce_soft_clear),
                    rightBottom = activity.getString(R.string.ce_soft_cancel)
                )
            )
        }
    }

    private fun cursor(delta: Int) {
        pullFromEditor()
        if (delta < 0) model.moveLeft() else model.moveRight()
        refresh()
    }

    private fun choose(delta: Int) {
        pullFromEditor()
        model.step(delta)
        refresh()
    }

    private fun digit(value: Int) {
        pullFromEditor()
        model.tapDigit(value)
        refresh()
    }

    private fun delete() {
        pullFromEditor()
        model.backspace()
        refresh()
    }

    private fun clear() {
        model.clear()
        refresh()
    }

    private fun cycleMode() {
        pullFromEditor()
        model.cycleMode(1)
        refresh()
    }

    private fun submit() {
        if (submitted) return
        pullFromEditor()
        submitted = true
        val value = model.apply()
        dialog.dismiss()
        onApply(value)
    }

    private fun labelButton(text: String, primary: Boolean, click: () -> Unit): TextView =
        if (primary) WeatherDialogButtons.primary(style, text, click)
        else WeatherDialogButtons.secondary(style, text, click)

    private fun buttonRow(vararg buttons: TextView): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        for (i in buttons.indices) {
            addView(buttons[i], LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i > 0) leftMargin = style.dp(8)
            })
        }
    }

    @Suppress("DEPRECATION")
    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.keyController.longPressableKeys = emptySet()
        dialog.keyController.doublePressKeys = emptySet()
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_LEFT -> {
                    cursor(-1)
                    true
                }
                GarahoKey.DPAD_RIGHT -> {
                    cursor(1)
                    true
                }
                GarahoKey.DPAD_UP -> {
                    choose(-1)
                    true
                }
                GarahoKey.DPAD_DOWN -> {
                    choose(1)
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
                    dialog.dismiss()
                    true
                }
                GarahoKey.SOFT_LEFT_TOP -> {
                    cycleMode()
                    true
                }
                GarahoKey.SOFT_LEFT_BOTTOM -> {
                    delete()
                    true
                }
                GarahoKey.SOFT_RIGHT_TOP -> {
                    clear()
                    true
                }
                GarahoKey.STAR -> {
                    clear()
                    true
                }
                GarahoKey.POUND -> {
                    delete()
                    true
                }
                else -> {
                    if (key.isDigit) {
                        digit(key.digitValue)
                        true
                    } else false
                }
            }
        }

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(8))
        }

        content.addView(TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace(style.font)
            setTextColor(style.textColor)
            maxLines = 2
        }, LinearLayout.LayoutParams(-1, -2))
        if (!hint.isNullOrEmpty()) {
            content.addView(TextView(activity).apply {
                text = hint
                textSize = UiTypography.HINT_SP
                typeface = style.font
                setTextColor(style.secondaryColor)
                setLineSpacing(0f, 1.1f)
                setPadding(0, style.dp(3), 0, style.dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        }

        input = EditText(activity).apply {
            typeface = style.font
            textSize = UiTypography.ROW_SP
            setTextColor(style.textColor)
            setHintTextColor(style.secondaryColor)
            hint = title
            contentDescription = title
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or when {
                password -> InputType.TYPE_TEXT_VARIATION_PASSWORD
                multiLine -> InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else -> InputType.TYPE_TEXT_VARIATION_NORMAL
            }
            if (multiLine) {
                minLines = 3
                maxLines = 6
                gravity = Gravity.TOP or Gravity.START
            } else {
                setSingleLine(true)
            }
            filters = arrayOf(InputFilter.LengthFilter(maxLength))
            isSaveEnabled = false
            setText(model.text)
            setSelection(model.text.length)
            backgroundTintList = android.content.res.ColorStateList.valueOf(style.palette.indicator)
        }
        input.doAfterTextChanged { editable ->
            if (syncing) return@doAfterTextChanged
            model.updateFromText(editable?.toString().orEmpty(), input.selectionStart.coerceAtLeast(0))
            refreshPreview()
        }
        content.addView(input, LinearLayout.LayoutParams(-1, -2))

        previewView = TextView(activity).apply {
            textSize = UiTypography.ROW_SP
            typeface = style.font
            setTextColor(style.valueColor)
            setPadding(style.dp(10), style.dp(8), style.dp(10), style.dp(8))
            // Flat preview strip (no rounded card); the fill only separates the composed text.
            background = GradientDrawable().apply {
                setColor(DialogFocus.blend(style.surface, style.ink, if (style.palette.dark) 0.12f else 0.05f))
            }
            setLineSpacing(0f, 1.15f)
            setTextIsSelectable(false)
        }
        content.addView(previewView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = style.dp(8) })

        statusView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryColor)
            setPadding(0, style.dp(4), 0, style.dp(8))
        }
        content.addView(statusView, LinearLayout.LayoutParams(-1, -2))

        content.addView(
            buttonRow(
                labelButton(activity.getString(R.string.ce_soft_clear), false) { clear() },
                labelButton(activity.getString(R.string.widget_clock_remove), false) { delete() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = style.dp(2) }
        )
        content.addView(
            buttonRow(
                labelButton(activity.getString(R.string.ce_soft_cancel), false) { dialog.dismiss() },
                labelButton(activity.getString(R.string.ce_soft_apply), true) { submit() }
            ),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = style.dp(8) }
        )

        val scroll = ScrollView(activity).apply {
            addView(content)
            clipToPadding = false
            isFillViewport = true
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.garaho_motion_number_hint)
            textSize = UiTypography.HINT_SP
            typeface = style.font
            setTextColor(style.secondaryColor)
            setPadding(style.dp(16), style.dp(2), style.dp(16), style.dp(2))
            maxLines = 2
        }, LinearLayout.LayoutParams(-1, -2))

        soft = SoftkeyBarView(activity, style.prefs).apply {
            applyTheme(style.surface, style.ink, style.accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.bindSoftkeyBar(soft)
        dialog.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = model.mode.label,
                leftBottom = activity.getString(R.string.widget_clock_remove),
                center = activity.getString(R.string.ce_soft_apply),
                rightTop = activity.getString(R.string.ce_soft_clear),
                rightBottom = activity.getString(R.string.ce_soft_cancel)
            )
        )
        PanelMotion.applyInstant(dialog)
        refresh()
        dialog.show()
        // The keypad is the primary input path: keep focus on the page so the soft IME does not
        // pop up by itself. Tapping the EditText still focuses it and opens the IME for touch use.
        root.requestFocus()
        val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        root.post { imm?.hideSoftInputFromWindow(root.windowToken, 0) }
    }
}

/** Opaque, contrast-safe touch buttons reused by the Weather text subpage. */
internal object WeatherDialogButtons {
    fun primary(style: WeatherKeypadStyle, text: String, onClick: () -> Unit): TextView =
        TextView(style.activity).apply {
            this.text = text
            textSize = UiTypography.BUTTON_SP
            typeface = Typeface.create(style.font, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(style.dp(16), style.dp(9), style.dp(16), style.dp(9))
            isFocusable = false
            isFocusableInTouchMode = false
            background = DialogFocus.focusDrawable(style.palette, style.focusCorner(18), style.borderPx)
            setTextColor(style.palette.content)
            setOnClickListener { onClick() }
        }

    fun secondary(style: WeatherKeypadStyle, text: String, onClick: () -> Unit): TextView =
        TextView(style.activity).apply {
            this.text = text
            textSize = UiTypography.BUTTON_SP
            typeface = style.font
            gravity = Gravity.CENTER
            setPadding(style.dp(16), style.dp(9), style.dp(16), style.dp(9))
            isFocusable = false
            isFocusableInTouchMode = false
            background = GradientDrawable().apply {
                setColor(style.secondaryButtonBg)
                cornerRadius = style.focusCorner(18)
                setStroke(2, DialogFocus.ensureContrast(style.ink, style.secondaryButtonBg, 3.0))
            }
            setTextColor(style.secondaryButtonText)
            setOnClickListener { onClick() }
        }
}
