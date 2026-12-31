package zes.grh.garaho

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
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
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager

/**
 * Pure two-action selection model for the keypad full-screen confirmation page.
 * Cancel is index 0 and the safe default; Confirm is index 1. D-pad Up/Left select Cancel,
 * Down/Right select Confirm, digits 1/2 jump directly, and [isConfirm] is the only gate
 * that allows the caller's action to run.
 */
internal object Md2ConfirmModel {
    const val CANCEL = 0
    const val CONFIRM = 1
    const val COUNT = 2

    fun move(current: Int, key: GarahoKey): Int? = when (key) {
        GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> CANCEL
        GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> CONFIRM
        else -> null
    }

    fun digitIndex(digit: Int): Int? = when (digit) {
        1 -> CANCEL
        2 -> CONFIRM
        else -> null
    }

    fun isConfirm(index: Int): Boolean = index == CONFIRM

    fun normalize(index: Int): Int = index.coerceIn(CANCEL, CONFIRM)
}

/**
 * Borderless MD2 confirmation page shared by widget controls that used to open a stock
 * platform dialog: flat surface, 22sp neutral title on the 16dp keyline, 15sp body, two flat
 * tonal text actions (Cancel muted / Confirm accent), a bound bottom [SoftkeyBarView], D-pad /
 * OK / 1-2 / Back and touch row taps. The screen is full height and starts with no transition.
 */
internal object Md2ConfirmPage {
    fun show(
        activity: Activity,
        prefs: SharedPreferences,
        keyConfig: KeyConfig,
        title: String,
        message: String,
        cancelLabel: String,
        confirmLabel: String,
        onConfirm: () -> Unit
    ) {
        val density = activity.resources.displayMetrics.density
        fun dp(n: Int): Int = (n * density + 0.5f).toInt()
        // Resolve the shared InternalBackdropPolicy tokens so full-screen Follow-Home dialogs
        // render readable ink over the shared desktop backdrop.
        val sysNight = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val tokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
        val surface = tokens.surface
        val ink = tokens.ink
        val accent = tokens.accent
        val followHome = tokens.followHome
        val dark = tokens.dark
        val accentText = if (followHome) accent else FullscreenDialogChrome.accentText(accent, surface)
        val mutedInk = if (followHome) tokens.secondaryInk else DialogFocus.ensureContrast(
            DialogFocus.blend(surface, ink, 0.68f), surface, DialogFocus.MIN_TEXT_CONTRAST
        )
        val focusTone = if (followHome) tokens.focusFill
        else ColorUtils.setAlphaComponent(accent, if (dark) 42 else 28)

        val dlg = KeypadDialog(activity, keyConfig, prefs)
        var chosen = Md2ConfirmModel.CANCEL
        val actionViews = ArrayList<TextView>(Md2ConfirmModel.COUNT)

        fun render() {
            for (i in actionViews.indices) {
                val view = actionViews[i]
                val focused = i == chosen
                view.background = GradientDrawable().apply {
                    setColor(if (focused) focusTone else Color.TRANSPARENT)
                    cornerRadius = dp(10).toFloat()
                }
                view.setTextColor(
                    when {
                        focused -> ink
                        i == Md2ConfirmModel.CONFIRM -> accentText
                        else -> mutedInk
                    }
                )
                view.typeface = if (focused) UiTypography.headingFace() else FontManager.current
                view.isSelected = focused
            }
        }

        fun activate() {
            val confirmed = Md2ConfirmModel.isConfirm(chosen)
            dlg.dismiss()
            if (confirmed) onConfirm()
        }

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followHome) Color.TRANSPARENT else surface)
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(
            FullscreenDialogChrome.title(activity, title, ink) { dp(it) },
            LinearLayout.LayoutParams(-1, -2)
        )
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        content.addView(TextView(activity).apply {
            text = message
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(ColorUtils.setAlphaComponent(ink, 225))
            setLineSpacing(0f, 1.2f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val actions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
            DialogFocus.blockDescendantFocus(this)
        }
        val labels = listOf(cancelLabel, confirmLabel)
        for (i in labels.indices) {
            val tv = TextView(activity).apply {
                text = labels[i]
                textSize = UiTypography.BUTTON_SP
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener {
                    chosen = i
                    render()
                    activate()
                }
                DialogFocus.stripNativeFocus(this)
            }
            actionViews.add(tv)
            actions.addView(tv, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (i == 0) rightMargin = dp(8)
            })
        }
        root.addView(actions, LinearLayout.LayoutParams(-1, -2))

        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(surface, ink, accent)
            translucentBackdrop = followHome
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                val next = Md2ConfirmModel.move(chosen, key) ?: return false
                if (next != chosen) {
                    chosen = next
                    render()
                }
                return true
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (key.isDigit) {
                    val index = Md2ConfirmModel.digitIndex(key.digitValue) ?: return false
                    chosen = index
                    render()
                    activate()
                    return true
                }
                return when (key) {
                    GarahoKey.OK -> {
                        activate()
                        true
                    }
                    // Cancel is the default; Back / the right-bottom softkey / hang-up never
                    // run the caller's action.
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                        dlg.dismiss()
                        true
                    }
                    else -> false
                }
            }
        }

        render()
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surface)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MENU))
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        PanelMotion.applyInstant(dlg)
        dlg.show()
    }
}
