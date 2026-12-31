package zes.grh.garaho

import zes.grh.R

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import kotlin.math.roundToInt

/**
 * Pure policy for the single-choice Option Picker page.
 * Default is ON; when OFF, settings rows fall back to direct inline cycling.
 */
object OptionPickerPolicy {
    enum class OkAction { OPEN_PICKER, CYCLE_NEXT, TOGGLE, ACTIVATE }
    enum class StepAction { STEP, IGNORE }

    fun onOk(popupEnabled: Boolean, isEnumChoice: Boolean, isToggle: Boolean): OkAction = when {
        isEnumChoice && popupEnabled -> OkAction.OPEN_PICKER
        isEnumChoice -> OkAction.CYCLE_NEXT
        isToggle -> OkAction.TOGGLE
        else -> OkAction.ACTIVATE
    }

    fun onLeftRight(hasStep: Boolean): StepAction =
        if (hasStep) StepAction.STEP else StepAction.IGNORE

    fun shouldShowPopup(popupEnabled: Boolean, optionCount: Int): Boolean =
        popupEnabled && optionCount >= 2

    fun move(current: Int, delta: Int, count: Int): Int {
        if (count <= 0) return 0
        return ((current + delta) % count + count) % count
    }

    fun digitIndex(digit: Int, count: Int): Int =
        if (digit in 1..9 && digit - 1 < count) digit - 1 else -1
}

/**
 * Keypad-first, full-screen single-choice page in the Settings hub's visual language.
 *
 * The page replaces the old centred MD2 card (dim scrim + elevation + rounded corners) with the
 * exact composition of a Settings main page: one flat surface, a 22sp page title, full-width
 * 48dp rows and a bound bottom [SoftkeyBarView]. The current choice gets the same light tonal
 * accent wash as a focused Settings row plus a left indicator bar and a radio marker. No dim
 * scrim, elevation, round-rect card, row hairline or divider is used.
 *
 * Keyboard behaviour is unchanged: Up/Down (with hold-repeat) move the choice, OK selects it,
 * Back / right softkeys dismiss without writing, and 1–9 jump straight to that option. Rows are
 * also touch-clickable. The window is configured through [KeypadDialog.configureFullscreenWindow]
 * and [PanelMotion.apply] so it follows the shared screen corners, status inset and panel motion.
 */
internal class OptionPickerPopup(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val prefs: android.content.SharedPreferences = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE),
    private val title: String,
    private val options: List<String>,
    initialIndex: Int,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val swatchColors: IntArray? = null,
    private val onDismiss: () -> Unit = {},
    private val onSelect: (Int) -> Unit
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private val sysNight: Boolean = (activity.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val tokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val effSurface = if (tokens.followHome) tokens.surface else surfaceColor
    private val effInk = if (tokens.followHome) tokens.ink else inkColor
    private val effAccent = if (tokens.followHome) tokens.accent else accentColor
    private val dark = DialogFocus.isDarkSurface(effSurface)
    private val accentText = DialogFocus.ensureContrast(effAccent, effSurface, 4.5)
    private val rowViews = mutableListOf<LinearLayout>()
    private val indicatorViews = mutableListOf<View>()
    private val radioViews = mutableListOf<Md2RadioView>()
    private val labelViews = mutableListOf<TextView>()
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout
    private var selected = initialIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))

    private val dialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { move(-1); true }
                GarahoKey.DPAD_DOWN -> { move(1); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { choose(selected); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { dismiss(); return true }
                    else -> {
                        if (key.isDigit) {
                            val idx = OptionPickerPolicy.digitIndex(key.digitValue, options.size)
                            if (idx >= 0) { choose(idx); return true }
                        }
                        return false
                    }
                }
            }
        }
    }

    private fun move(delta: Int) {
        selected = OptionPickerPolicy.move(selected, delta, options.size)
        syncSelection()
    }

    private fun choose(index: Int) {
        val chosen = index.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        dialog.dismiss()
        onSelect(chosen)
    }

    private fun syncSelection() {
        // Same flat tonal wash as a focused Settings row (no border, no rounded fill).
        val focusedFill = ColorDrawable(ColorUtils.setAlphaComponent(effAccent, if (dark) 44 else 28))
        val unfocused = ColorDrawable(Color.TRANSPARENT)
        for (i in rowViews.indices) {
            val focused = i == selected
            val row = rowViews[i]
            row.isActivated = false
            row.isSelected = false
            row.isPressed = false
            row.background = if (focused) focusedFill else unfocused
            // Focus is indicated by the tonal wash and radio control (no left rail).
            indicatorViews[i].visibility = View.GONE
            radioViews[i].selectedState = focused
            labelViews[i].setTextColor(effInk)
        }
        scrollToSelected()
    }

    private fun scrollToSelected() {
        val cur = rowViews.getOrNull(selected) ?: return
        if (!::scroll.isInitialized) return
        if (scroll.height > 0) {
            scrollRowIntoView(cur)
        } else {
            scroll.post { scrollRowIntoView(rowViews.getOrNull(selected) ?: return@post) }
        }
    }

    private fun scrollRowIntoView(row: View) {
        if (scroll.height <= 0) return
        val top = row.top
        val bottom = row.bottom
        val sy = scroll.scrollY
        val vh = scroll.height
        if (top < sy) scroll.scrollTo(0, top)
        else if (bottom > sy + vh) scroll.scrollTo(0, bottom - vh)
    }

    fun show() {
        if (options.isEmpty()) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (tokens.followHome) Color.TRANSPARENT else effSurface)
            DialogFocus.blockDescendantFocus(this)
        }

        // Flat Settings-style top app bar: page title only, same 16dp keyline and 22sp heading.
        val header = TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(effInk)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(10))
            setBackgroundColor(Color.TRANSPARENT)
        }
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.TRANSPARENT)
            setPadding(0, 0, 0, dp(8))
            DialogFocus.blockDescendantFocus(this)
        }
        rowViews.clear(); indicatorViews.clear(); radioViews.clear(); labelViews.clear()
        for (i in options.indices) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // Match ContextMenu 52dp rows with a 16dp horizontal text keyline.
                minimumHeight = dp(52)
                setPadding(dp(16), 0, dp(16), 0)
                background = ColorDrawable(Color.TRANSPARENT)
                setOnClickListener { choose(i) }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            val indicator = View(activity).apply {
                setBackgroundColor(effAccent)
                visibility = View.GONE
            }
            row.addView(indicator, LinearLayout.LayoutParams(dp(3), dp(24)).apply {
                leftMargin = dp(6); rightMargin = dp(7)
            })
            val sw = swatchColors?.getOrNull(i)
            if (sw != null) {
                val swatch = View(activity).apply {
                    background = GradientDrawable().apply {
                        setColor(sw)
                        setStroke(maxOf(1, dp(1)), if (dark) 0x55FFFFFF else 0x33000000)
                    }
                    DialogFocus.stripNativeFocus(this)
                }
                row.addView(swatch, LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                    rightMargin = dp(10)
                })
            }
            val label = TextView(activity).apply {
                text = options[i]
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                setTextColor(effInk)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(10), 0, dp(10))
                setLineSpacing(0f, 1.06f)
                DialogFocus.stripNativeFocus(this)
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            val radio = Md2RadioView(activity).apply {
                applyColors(accentText, effInk)
                selectedState = i == selected
            }
            row.addView(radio, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(10) })
            rowViews.add(row); indicatorViews.add(indicator); radioViews.add(radio); labelViews.add(label)
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = false
            setBackgroundColor(Color.TRANSPARENT)
            addView(list, ViewGroup.LayoutParams(-1, -2))
            clipToPadding = false
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(effSurface, effInk, effAccent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(effSurface)
        dialog.bindSoftkeyBar(soft)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, soft)
        dialog.setOnDismissListener { onDismiss() }
        dialog.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(
                leftTop = "",
                leftBottom = "",
                center = activity.getString(R.string.gui_s_397),
                rightTop = "",
                rightBottom = activity.getString(R.string.gui_s_007)
            )
        )
        syncSelection()
        PanelMotion.applyInstant(dialog)
        dialog.show()
        dialog.window?.decorView?.let { decor ->
            if (Build.VERSION.SDK_INT >= 26) decor.defaultFocusHighlightEnabled = false
        }
        scroll.post { syncSelection() }
    }
}
