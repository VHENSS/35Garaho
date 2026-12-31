package zes.grh.core.keypad

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.R
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.garaho.FullscreenDialogChrome
import zes.grh.garaho.Md2RowFocus
import zes.grh.garaho.PanelMotion
import zes.grh.garaho.UiTypography
import kotlin.math.roundToInt

/**
 * Reusable guided five-key physical-key learning dialog (Restrained MD2).
 *
 * Fixed public signature (used by Settings / Coordinator / Setup Wizard):
 * `KeyLearningDialog(activity, keyConfig, surfaceColor, inkColor, accentColor, startKey, onFinished)`.
 *
 * Visual contract:
 *  - Flat MD2 surface (or unified Follow-Home blurred backdrop), zero dark-grey legacy overlay.
 *  - `16dp` optical left alignment, `22sp` neutral ink title, quiet slot label (no counter badge).
 *  - Borderless typographic status block (zero heavy blue bordered cards).
 *  - Unified restrained MD2 row focus (`8%` tint + `2.5dp` left `UiAccent` bar, zero pill/stroke).
 *  - Concise scannable micro-copy and clean touch-wired [SoftkeyBarView] (`PanelMotion.applyInstant`).
 */
class KeyLearningDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    startKey: GarahoKey? = null,
    private val onFinished: (() -> Unit)? = null
) {
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    private val softkeyConfig = SoftkeyConfig(prefs)
    private val dualSoftkeys: Boolean = softkeyConfig.mode != SoftkeyMode.QUAD
    private val model = KeyLearningModel(keyConfig, dualSoftkeys, startKey)

    private val density = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()

    private val sysNight: Boolean = (activity.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val pageSurface: Int = tokens.surface
    private val pageInk: Int = tokens.ink
    private val secondaryInk: Int = tokens.secondaryInk
    private val mutedInk: Int = tokens.mutedInk
    private val pageAccent: Int = tokens.accent

    private var finishedNotified = false
    private var pendingSwallowKeyCode = 0
    private var pendingSwallowDownTime = 0L

    private lateinit var titleView: TextView
    private lateinit var stepView: TextView
    private lateinit var bindingTitleView: TextView
    private lateinit var bindingLineView: TextView
    private lateinit var lastKeyView: TextView
    private lateinit var noticeView: TextView
    private lateinit var actionsBox: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var softkeyBar: SoftkeyBarView

    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            handleSystemBack()
        }
    }

    init {
        dialog.rawKeyInterceptor = { event -> handleRawKey(event) }
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (model.phase != LearningPhase.EDIT) return true
                when (key) {
                    GarahoKey.DPAD_UP -> {
                        model.moveSelection(-1)
                        render()
                        return true
                    }
                    GarahoKey.DPAD_DOWN -> {
                        model.moveSelection(1)
                        render()
                        return true
                    }
                    GarahoKey.DPAD_LEFT -> {
                        changeSlot(-1)
                        return true
                    }
                    GarahoKey.DPAD_RIGHT -> {
                        changeSlot(1)
                        return true
                    }
                    else -> return false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (model.phase == LearningPhase.EDIT) {
                    when (key) {
                        GarahoKey.OK -> runSelectedAction()
                        GarahoKey.BACK -> cancelAndClose()
                        GarahoKey.SOFT_LEFT_TOP -> changeSlot(-1)
                        GarahoKey.SOFT_LEFT_BOTTOM -> cancelAndClose()
                        GarahoKey.SOFT_RIGHT_TOP -> runNextAction()
                        GarahoKey.SOFT_RIGHT_BOTTOM -> finishAndClose()
                        else -> Unit
                    }
                }
                return true
            }

            override fun onLongPress(key: GarahoKey): Boolean = false

            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.setOnDismissListener {
            if (model.phase != LearningPhase.CLOSED) model.cancelAndClose()
            notifyFinished()
        }
    }

    /** Shows the learning dialog. Safe to construct and call once from any Activity. */
    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = buildRoot()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(pageSurface)
        dialog.bindSoftkeyBar(softkeyBar)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, softkeyBar)
        model.onOpened(SystemClock.uptimeMillis())
        render()
        PanelMotion.applyInstant(dialog)
        dialog.show()
        dialog.keyController.barrier()
    }

    // ---- Raw key routing ---------------------------------------------------------------

    private fun handleRawKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false

        if (model.phase == LearningPhase.CAPTURE) {
            if (event.action == KeyEvent.ACTION_UP) return true
            val result = model.captureKey(
                action = event.action,
                keyCode = event.keyCode,
                scanCode = event.scanCode,
                repeatCount = event.repeatCount,
                downTime = event.downTime,
                eventTime = event.eventTime
            )
            when (result.outcome) {
                CaptureOutcome.IGNORED -> return true
                CaptureOutcome.REJECTED -> {
                    render()
                    return true
                }
                CaptureOutcome.ABORTED, CaptureOutcome.BOUND -> {
                    pendingSwallowKeyCode = event.keyCode
                    pendingSwallowDownTime = event.downTime
                    dialog.keyController.barrier()
                    render()
                    return true
                }
            }
        }

        if (pendingSwallowKeyCode != 0 && event.keyCode == pendingSwallowKeyCode) {
            val residual = event.action == KeyEvent.ACTION_UP ||
                event.repeatCount > 0 ||
                (event.action == KeyEvent.ACTION_DOWN && event.downTime > 0L &&
                    event.downTime <= pendingSwallowDownTime)
            if (residual) {
                if (event.action == KeyEvent.ACTION_UP) pendingSwallowKeyCode = 0
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                pendingSwallowKeyCode = 0
            }
        }
        return false
    }

    private fun handleSystemBack() {
        when (model.phase) {
            LearningPhase.CAPTURE -> {
                val result = model.onSystemBackWhileCapturing(SystemClock.uptimeMillis())
                if (result.outcome == CaptureOutcome.BOUND || result.outcome == CaptureOutcome.ABORTED) {
                    pendingSwallowKeyCode = KeyEvent.KEYCODE_BACK
                    pendingSwallowDownTime = 0L
                    dialog.keyController.barrier()
                    render()
                }
            }
            LearningPhase.EDIT -> cancelAndClose()
            LearningPhase.CLOSED -> Unit
        }
    }

    // ---- Action execution --------------------------------------------------------------

    private fun runSelectedAction() {
        if (model.phase != LearningPhase.EDIT) return
        val action = model.activateSelected(SystemClock.uptimeMillis()) ?: return
        afterAction(action)
    }

    private fun runNextAction() {
        if (model.phase != LearningPhase.EDIT) return
        if (!model.selectAction(LearningAction.NEXT)) return
        val action = model.activateSelected(SystemClock.uptimeMillis()) ?: return
        afterAction(action)
    }

    private fun afterAction(action: LearningAction) {
        when (action) {
            LearningAction.LEARN -> {
                dialog.keyController.barrier()
                render()
            }
            LearningAction.NEXT -> {
                if (model.phase == LearningPhase.CLOSED) {
                    closeDialog()
                } else {
                    dialog.keyController.barrier()
                    render()
                }
            }
            LearningAction.FINISH, LearningAction.CANCEL -> closeDialog()
            LearningAction.CLEAR_SLOT, LearningAction.RESET_ALL -> {
                dialog.keyController.barrier()
                render()
            }
        }
    }

    private fun changeSlot(delta: Int) {
        if (model.phase != LearningPhase.EDIT) return
        val before = model.slotIndex
        model.stepSlot(delta)
        if (model.slotIndex != before) dialog.keyController.barrier()
        render()
    }

    private fun finishAndClose() {
        if (model.phase != LearningPhase.EDIT) return
        model.finishAndSave()
        closeDialog()
    }

    private fun cancelAndClose() {
        if (model.phase == LearningPhase.CLOSED) return
        model.cancelAndClose()
        closeDialog()
    }

    private fun closeDialog() {
        dialog.dismiss()
        notifyFinished()
    }

    private fun notifyFinished() {
        if (finishedNotified) return
        finishedNotified = true
        onFinished?.invoke()
    }

    // ---- View construction / rendering -------------------------------------------------

    private fun buildRoot(): LinearLayout {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (tokens.followHome) Color.TRANSPARENT else pageSurface)
            DialogFocus.blockDescendantFocus(this)
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(8))
        }
        titleView = TextView(activity).apply {
            textSize = UiTypography.PAGE_TITLE_SP
            setTextColor(pageInk)
            typeface = UiTypography.headingFace()
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        stepView = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            setTextColor(secondaryInk)
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setPadding(0, dp(3), 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        header.addView(stepView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }

        // Borderless typographic status block (zero heavy blue card or white border).
        val bindingBlock = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(14))
        }
        bindingTitleView = TextView(activity).apply {
            text = activity.getString(R.string.kl_section_binding)
            textSize = UiTypography.SECTION_SP
            letterSpacing = UiTypography.SECTION_TRACKING
            setTextColor(pageAccent)
            typeface = UiTypography.headingFace()
        }
        bindingLineView = TextView(activity).apply {
            textSize = UiTypography.ROW_SP
            setTextColor(pageInk)
            typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setPadding(0, dp(4), 0, 0)
        }
        lastKeyView = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            setTextColor(mutedInk)
            typeface = FontManager.current
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setPadding(0, dp(3), 0, 0)
        }
        bindingBlock.addView(bindingTitleView, LinearLayout.LayoutParams(-1, -2))
        bindingBlock.addView(bindingLineView, LinearLayout.LayoutParams(-1, -2))
        bindingBlock.addView(lastKeyView, LinearLayout.LayoutParams(-1, -2))
        content.addView(bindingBlock, LinearLayout.LayoutParams(-1, -2))

        // Borderless tonal status/capture strip (8% accent tint + 2.5dp left bar).
        noticeView = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            setTextColor(pageInk)
            typeface = FontManager.current
            background = Md2RowFocus.drawable(pageSurface, pageAccent, density, barInsetLeftDp = 0f, barInsetVerticalDp = 4f)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setLineSpacing(0f, 1.18f)
            visibility = View.GONE
        }
        content.addView(noticeView, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        actionsBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(actionsBox, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(activity).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            DialogFocus.blockDescendantFocus(this)
        }
        softkeyBar = SoftkeyBarView(activity, prefs).apply {
            applyTheme(pageSurface, pageInk, pageAccent)
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(softkeyBar, LinearLayout.LayoutParams(-1, -2))
        return root
    }

    private fun slotLabel(slot: LearningSlot): String = activity.getString(
        when (slot) {
            LearningSlot.LEFT_TOP -> R.string.kl_slot_lt
            LearningSlot.RIGHT_TOP -> R.string.kl_slot_rt
            LearningSlot.LEFT_BOTTOM -> R.string.kl_slot_lb
            LearningSlot.RIGHT_BOTTOM -> R.string.kl_slot_rb
            LearningSlot.CLEAR -> R.string.kl_slot_clear
        }
    )

    private fun keyLabel(keyCode: Int): String =
        if (keyCode > 0) KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_") else activity.getString(R.string.kl_unknown_key)

    private fun bindingText(): String {
        val slot = model.slot
        val learned = model.draftBindingFor(slot)
        if (learned != null) {
            return activity.getString(
                R.string.kl_binding_learned,
                keyLabel(learned.keyCode), learned.keyCode, learned.scanCode
            )
        }
        val preset = keyConfig.defaultBindingFor(slot.logical)
        if (preset != null) {
            return activity.getString(
                R.string.kl_binding_default,
                keyLabel(preset.keyCode), preset.keyCode, preset.scanCode
            )
        }
        return activity.getString(R.string.kl_binding_none)
    }

    private fun lastKeyText(): String {
        val last = model.lastSeenKey ?: return activity.getString(R.string.kl_last_key_none)
        return activity.getString(
            R.string.kl_last_key,
            keyLabel(last.keyCode), last.keyCode, last.scanCode
        )
    }

    private fun noticeText(): String? {
        val n = model.notice
        return when (n.kind) {
            NoticeKind.NONE -> null
            NoticeKind.REJECTED_DPAD_OK -> activity.getString(R.string.kl_notice_rejected_dpad_ok)
            NoticeKind.REJECTED_HOME -> activity.getString(R.string.kl_notice_rejected_home)
            NoticeKind.CAPTURE_ABORTED_OK -> activity.getString(R.string.kl_notice_aborted_ok)
            NoticeKind.CAPTURE_ABORTED_RESERVED -> activity.getString(R.string.kl_notice_aborted_reserved)
            NoticeKind.CLEARED_SLOT -> activity.getString(
                R.string.kl_notice_cleared, slotLabel(n.slot ?: model.slot)
            )
            NoticeKind.NOTHING_TO_CLEAR -> activity.getString(
                R.string.kl_notice_nothing_to_clear, slotLabel(n.slot ?: model.slot)
            )
            NoticeKind.RESET_DONE -> activity.getString(R.string.kl_notice_reset)
            NoticeKind.BOUND, NoticeKind.BOUND_REBOUND -> {
                val binding = n.binding ?: return null
                val slotName = slotLabel(n.slot ?: model.slot)
                val parts = ArrayList<String>()
                parts.add(
                    activity.getString(
                        R.string.kl_notice_bound,
                        slotName, keyLabel(binding.keyCode), binding.keyCode, binding.scanCode
                    )
                )
                if (n.clearedSlots.isNotEmpty()) {
                    val separator = activity.getString(R.string.kl_list_separator)
                    parts.add(
                        activity.getString(
                            R.string.kl_notice_rebound,
                            n.clearedSlots.joinToString(separator) { slotLabel(it) },
                            slotName
                        )
                    )
                } else if (n.clearedOtherCount > 0) {
                    parts.add(activity.getString(R.string.kl_notice_rebound_other))
                }
                n.defaultOwnerSlot?.let { owner ->
                    parts.add(activity.getString(R.string.kl_notice_default_owner, slotLabel(owner)))
                }
                parts.joinToString("\n")
            }
        }
    }

    private fun actionLabel(action: LearningAction): String = activity.getString(
        when (action) {
            LearningAction.LEARN ->
                if (model.draftBindingFor(model.slot) != null) R.string.kl_action_relearn
                else R.string.kl_action_learn
            LearningAction.NEXT -> when {
                model.isLastSlot -> R.string.kl_action_finish
                model.isStepTouched -> R.string.kl_action_next
                else -> R.string.kl_action_skip
            }
            LearningAction.CLEAR_SLOT -> R.string.kl_action_clear
            LearningAction.RESET_ALL -> R.string.kl_action_reset
            LearningAction.FINISH -> R.string.kl_action_finish
            LearningAction.CANCEL -> R.string.kl_action_cancel
        }
    )

    private fun rebuildActions() {
        actionsBox.removeAllViews()
        var selectedRow: TextView? = null
        val actions = model.actions()
        for ((index, action) in actions.withIndex()) {
            val selected = index == model.selectedIndex
            val row = TextView(activity).apply {
                text = actionLabel(action)
                textSize = UiTypography.ROW_SP
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                typeface = if (selected) Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
                else FontManager.current
                setTextColor(if (selected) pageAccent else pageInk)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener {
                    if (model.phase == LearningPhase.EDIT) {
                        model.selectAction(action)
                        runSelectedAction()
                    }
                }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            Md2RowFocus.apply(row, selected, pageSurface, pageAccent, density)
            actionsBox.addView(row, LinearLayout.LayoutParams(-1, -2))
            if (selected) selectedRow = row
        }
        selectedRow?.let { row ->
            scrollView.post {
                row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true)
            }
        }
    }

    private fun render() {
        val capturing = model.phase == LearningPhase.CAPTURE
        titleView.text = activity.getString(if (capturing) R.string.kl_capture_title else R.string.kl_title)
        stepView.text = slotLabel(model.slot)
        bindingLineView.text = bindingText()
        lastKeyView.text = lastKeyText()

        if (capturing) {
            actionsBox.visibility = View.GONE
            val base = activity.getString(R.string.kl_capture_prompt) + "\n" +
                activity.getString(
                    if (model.slot == LearningSlot.CLEAR) R.string.kl_capture_clear_hint
                    else R.string.kl_capture_other_hint
                )
            val warning = noticeText()
            noticeView.text = if (warning.isNullOrEmpty()) base else "$base\n$warning"
            noticeView.visibility = View.VISIBLE
        } else {
            actionsBox.visibility = View.VISIBLE
            val notice = noticeText()
            val dualHint = if (dualSoftkeys &&
                (model.slot == LearningSlot.LEFT_BOTTOM || model.slot == LearningSlot.RIGHT_BOTTOM)
            ) activity.getString(R.string.kl_dual_hint) else null
            val banner = notice ?: dualHint
            if (banner.isNullOrEmpty()) {
                noticeView.visibility = View.GONE
            } else {
                noticeView.text = banner
                noticeView.visibility = View.VISIBLE
            }
            rebuildActions()
        }

        val labels = if (capturing) {
            SoftkeyLabels(center = activity.getString(R.string.kl_softkey_capture))
        } else {
            SoftkeyLabels(
                leftTop = activity.getString(R.string.kl_softkey_prev),
                leftBottom = activity.getString(R.string.kl_softkey_cancel),
                center = activity.getString(R.string.kl_softkey_select),
                rightTop = activity.getString(R.string.kl_softkey_next),
                rightBottom = activity.getString(R.string.kl_softkey_save)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }
}
