package zes.grh.core.keypad

import android.app.Activity
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.R
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import kotlin.math.roundToInt

/**
 * Full-screen keypad-operated Live Key Tester.
 *
 * The legacy single-key "press one key to learn" mode was replaced by the unified five-key
 * [KeyLearningDialog]: when [learnTarget] is supplied this class simply delegates to that flow
 * (so Clear can be learned with Back/Del/Clear without ever dismissing the dialog).
 *
 * The live tester itself runs on [KeypadDialog], which centrally registers the global hang-up
 * dismisser and consumes the global hang-up key before this screen sees it. It remains 100%
 * operable with the hardware keypad: press any physical key (including the four softkeys) to
 * inspect KeyCode / ScanCode / mapping, press Back twice to exit.
 */
class KeyTesterDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val learnTarget: GarahoKey? = null,
    private val onLearned: ((GarahoKey, Int, Int) -> Unit)? = null
) {
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private val density = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()

    private val dark = DialogFocus.isDarkSurface(surfaceColor)
    private val surfaceContent = DialogFocus.contentOn(surfaceColor, inkColor)
    private val secondaryColor = DialogFocus.ensureContrast(
        DialogFocus.blend(surfaceColor, inkColor, if (dark) 0.72f else 0.68f), surfaceColor, 4.5
    )
    private val followHome = InternalBackdropPolicy.isFollowHome(prefs)
    private val pageBackground = if (followHome) android.graphics.Color.TRANSPARENT else surfaceColor

    private var openedAtMs = 0L
    private var lastBackDownAtMs = -10_000L
    private val history = ArrayDeque<String>()

    private lateinit var infoView: TextView
    private lateinit var historyView: TextView
    private lateinit var hintView: TextView

    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            // Platform Back gesture (predictive back) fallback; hardware Back is handled in rawKeyInterceptor.
            dialogDismiss()
        }
    }

    init {
        dialog.rawKeyInterceptor = { event -> handleLiveKey(event) }
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            // Raw interceptor consumes the live-tester keys; this is only a defensive fallback.
            override fun onShortPress(key: GarahoKey): Boolean = true
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = true
        }
    }

    private fun dialogDismiss() {
        runCatching { dialog.dismiss() }
    }

    fun show() {
        if (learnTarget != null) {
            showUnifiedLearning(learnTarget)
            return
        }
        showLiveTester()
    }

    /**
     * Legacy learning entry point now delegates to the unified five-key learning flow.
     * Back/Del/Clear are captured there as Clear-slot bindings and never dismiss the dialog.
     */
    private fun showUnifiedLearning(target: GarahoKey) {
        val before = keyConfig.learnedBindingFor(target)
        KeyLearningDialog(
            activity = activity,
            keyConfig = keyConfig,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            startKey = target,
            onFinished = {
                val after = keyConfig.learnedBindingFor(target)
                if (after != before) {
                    onLearned?.invoke(target, after?.keyCode ?: 0, after?.scanCode ?: 0)
                }
            }
        ).show()
    }

    private fun showLiveTester() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = buildRoot()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.bindSoftkeyBar(softkeyBar)
        openedAtMs = SystemClock.uptimeMillis()
        syncSoftkeys()
        PanelMotion.applyInstant(dialog)
        dialog.show()
        dialog.keyController.barrier()
    }

    private lateinit var softkeyBar: SoftkeyBarView

    private fun buildRoot(): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(4))
        }
        val title = TextView(activity).apply {
            text = activity.getString(R.string.kt_title)
            UiTypography.stylePageTitle(this, surfaceContent)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, 0, dp(4))
        }
        val backend = OemSoftkeyBridge.detectedBackend(activity)
        val deviceMeta = TextView(activity).apply {
            text = listOf(
                "${Build.MANUFACTURER} ${Build.MODEL}",
                activity.getString(R.string.kt_meta_profile, profileLabel(keyConfig.profile)),
                activity.getString(R.string.kt_meta_oem_bar, backend.label)
            ).joinToString("  |  ")
            setTextColor(secondaryColor)
            textSize = 11f
            typeface = FontManager.current
            setPadding(0, 0, 0, dp(8))
        }
        infoView = TextView(activity).apply {
            text = activity.getString(R.string.kt_hint_intro)
            setTextColor(surfaceContent)
            textSize = 13f
            typeface = FontManager.current
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(4), 0, dp(8))
        }
        historyView = TextView(activity).apply {
            setTextColor(surfaceContent)
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val scroll = ScrollView(activity).apply {
            addView(historyView, ViewGroup.LayoutParams(-1, -2))
        }
        hintView = TextView(activity).apply {
            text = activity.getString(R.string.kt_hint_exit_twice)
            setTextColor(secondaryColor)
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = FontManager.current
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }
        softkeyBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        header.addView(title, LinearLayout.LayoutParams(-1, -2))
        header.addView(deviceMeta, LinearLayout.LayoutParams(-1, -2))
        header.addView(infoView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(hintView, LinearLayout.LayoutParams(-1, -2))
        root.addView(softkeyBar, LinearLayout.LayoutParams(-1, -2))
        return root
    }

    private fun syncSoftkeys() {
        // Keep only a neutral title label: all four physical softkeys must remain testable keys.
        dialog.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(center = activity.getString(R.string.kt_softkey_center))
        )
    }

    /** Handles every fresh hardware key press for the live tester (runs before keyController). */
    private fun handleLiveKey(event: KeyEvent): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        val kc = event.keyCode
        val sc = event.scanCode
        val name = KeyEvent.keyCodeToString(kc)
        val resolved = keyConfig.resolveKey(kc, sc)
        val isDown = action == KeyEvent.ACTION_DOWN
        val held = if (isDown) (event.eventTime - event.downTime).coerceAtLeast(0L) else 0L

        val stamp = maxOf(event.downTime, event.eventTime)
        val freshDown = isDown && event.repeatCount == 0 && (stamp <= 0L || stamp >= openedAtMs)

        updateDisplay(
            keyName = name,
            keyCode = kc,
            scanCode = sc,
            state = if (isDown) "DOWN" else "UP",
            heldMs = held,
            repeat = event.repeatCount,
            logical = resolved,
            bound = keyConfig.actionForKey(resolved, held >= keyConfig.longPressMs)
        )

        // Double-Back exits cleanly so Back itself can be tested without a single tap dismissing.
        // Softkeys are deliberately NOT wired to exit: the tester must be able to inspect F1–F4.
        if (kc == KeyEvent.KEYCODE_BACK && freshDown) {
            val now = if (event.eventTime > 0L) event.eventTime else SystemClock.uptimeMillis()
            if (now - lastBackDownAtMs <= 700L) {
                dialogDismiss()
                return true
            }
            lastBackDownAtMs = now
            hintView.text = activity.getString(R.string.kt_hint_exit_once)
        }
        return true
    }

    private fun profileLabel(profile: OemProfile): String = activity.getString(
        when (profile) {
            OemProfile.KYOCERA -> R.string.settings_v2_oem_kyocera
            OemProfile.SHARP -> R.string.settings_v2_oem_sharp
            OemProfile.FUJITSU -> R.string.settings_v2_oem_fujitsu
            OemProfile.GENERIC -> R.string.settings_v2_oem_generic
        }
    )

    private fun slotHint(logical: GarahoKey): String = when (logical) {
        GarahoKey.SOFT_LEFT_TOP -> activity.getString(R.string.kl_slot_lt)
        GarahoKey.SOFT_RIGHT_TOP -> activity.getString(R.string.kl_slot_rt)
        GarahoKey.SOFT_LEFT_BOTTOM -> activity.getString(R.string.kl_slot_lb)
        GarahoKey.SOFT_RIGHT_BOTTOM -> activity.getString(R.string.kl_slot_rb)
        GarahoKey.OK -> activity.getString(R.string.ce_soft_ok)
        GarahoKey.BACK -> activity.getString(R.string.kl_slot_clear)
        // Standalone F1–F3 shortcut actions were retired; these logical keys only describe the
        // physical custom keys I/II/III and have no action.
        GarahoKey.F1 -> activity.getString(R.string.kt_custom_key_1)
        GarahoKey.F2 -> activity.getString(R.string.kt_custom_key_2)
        GarahoKey.F3 -> activity.getString(R.string.kt_custom_key_3)
        else -> logical.name
    }

    private fun updateDisplay(
        keyName: String,
        keyCode: Int,
        scanCode: Int,
        state: String,
        heldMs: Long,
        repeat: Int,
        logical: GarahoKey,
        bound: String
    ) {
        val actionLabel = bound.ifEmpty { "-" }
        val slot = slotHint(logical)
        infoView.text = buildString {
            append(activity.getString(R.string.kt_hint_key, keyName)).append('\n')
            append(activity.getString(R.string.kt_hint_keycode, keyCode)).append("   ")
            append(activity.getString(R.string.kt_hint_scancode, scanCode)).append('\n')
            append(activity.getString(R.string.kt_hint_state, state)).append("   ")
            append(activity.getString(R.string.kt_hint_held, heldMs)).append("   ")
            append(activity.getString(R.string.kt_hint_repeat, repeat)).append('\n')
            append(activity.getString(R.string.kt_hint_slot, slot, logical.name)).append('\n')
            append(activity.getString(R.string.kt_hint_action, actionLabel))
        }
        val line = "$state kc=$keyCode sc=$scanCode -> ${logical.name} (rep=$repeat)"
        history.addFirst(line)
        while (history.size > 20) history.removeLast()
        historyView.text = history.joinToString("\n")
    }
}
