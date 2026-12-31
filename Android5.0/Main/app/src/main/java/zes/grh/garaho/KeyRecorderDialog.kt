package zes.grh.garaho

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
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
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.input.CaptureOutcome
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.KeyBinding
import zes.grh.core.input.KeyModifiers
import zes.grh.core.input.KeyRecorderAction
import zes.grh.core.input.KeyRecorderModel
import zes.grh.core.input.KeyRecorderPhase
import zes.grh.core.input.KeyRecorderSlot
import zes.grh.core.input.KeyRecorderStore
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.UiAccent

/**
 * Full-screen, MD2 "press any key" recorder for one existing `device_remap_*` slot.
 *
 * Fixed wiring API (same shape as KeyLearningDialog):
 * ```
 * KeyRecorderDialog(
 *     activity = activity,
 *     keyConfig = keyConfig,
 *     prefs = prefs,
 *     slot = KeyRecorderSlot.fromRowId("device_remap_soft_left")!!,
 *     surfaceColor = surfaceColor,
 *     inkColor = inkColor,
 *     onFinished = { refreshValuesOnly() }
 * ).show()
 * ```
 *
 * The dialog captures the real `KeyEvent` at `KeypadDialog.rawKeyInterceptor` — i.e. inside
 * `dispatchKeyEvent` before the shared HardwareKeyController / IME / SoftkeyBar see it:
 *  - keyCode + scanCode + normalized metaState (Ctrl/Alt/Shift/Meta/Sym/Fn) + short/long press,
 *  - pure modifier presses only update the live badge and never become a binding,
 *  - D-pad, center OK, Back, Home, End-call and Power stay reserved for the recorder controls;
 *    Enter, Menu, TAB, Backspace, `*`, `#`, letters and scan-only OEM keys are recordable,
 *  - holding a key for [KeyRecorderModel.LONG_PRESS_MS] records a long-press binding,
 *  - a key already used by another slot (or the optional single-key navigation letters) is
 *    reported as a conflict and is NOT committed; press another key or Back to retry,
 *  - a second press of the slot's current combination is recognised as a no-op.
 *
 * Input: D-pad Up/Down + OK for the action list, Back cancels (or aborts capture), hang-up
 * returns Home via the inherited GlobalHomeNavigator registration, touches on every row and
 * the bound SoftkeyBar do exactly the same action. Staged edits are persisted only by
 * "Save and apply"; Cancel / Back / hang-up discard them.
 *
 * Visual: flat App-UI surface, 22sp neutral page title on the 16dp keyline, accent section
 * label, flat borderless typographic binding block, 48dp full-width rows with a quiet MD2
 * inset tonal focus + slim left accent bar, no card borders, no animation
 * (`PanelMotion.applyInstant`), SoftkeyBar bound for both APP_CUSTOM and OEM_NATIVE.
 */
class KeyRecorderDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val prefs: SharedPreferences = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE),
    private val slot: KeyRecorderSlot,
    private val surfaceColor: Int,
    inkColor: Int,
    private val onFinished: ((saved: Boolean) -> Unit)? = null
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(n: Int): Int = (n * density + 0.5f).toInt()

    private val accent: Int = UiAccent.forSurface(prefs, surfaceColor)
    private val dark: Boolean = DialogFocus.isDarkSurface(surfaceColor)
    private val ink: Int = DialogFocus.contentOn(surfaceColor, inkColor)
    private val secondary: Int = ColorUtils.setAlphaComponent(ink, 190)
    private val dim: Int = ColorUtils.setAlphaComponent(ink, 140)
    private val accentText: Int = DialogFocus.ensureContrast(accent, surfaceColor, 4.5)
    private val errorText: Int = DialogFocus.ensureContrast(
        if (dark) 0xFFF28B82.toInt() else 0xFFB3261E.toInt(), surfaceColor, 4.5
    )
    private val warningText: Int = DialogFocus.ensureContrast(
        if (dark) 0xFFFDD663.toInt() else 0xFF8A5A00.toInt(), surfaceColor, 4.5
    )
    private val focusCorner: Float = minOf(
        zes.grh.ui.settings.DialogCorners.radiusPx(prefs, density), dp(40) * 0.5f
    )
    private val focusFill: Int = ColorUtils.setAlphaComponent(accent, if (dark) 36 else 28)

    // Use the live keymap long-press threshold (KeyConfig, 220..1500ms; default 480ms) so a
    // recording becomes a long-press binding at exactly the same hold time the controller uses.
    private val model = KeyRecorderModel(
        slot = slot,
        initialOverrides = KeyRecorderStore.readOverrides(prefs),
        preset = DeviceInputConfig(prefs).preset,
        singleKeyNav = prefs.getBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, false),
        navLayout = DeviceInputConfig(prefs).navLayout,
        longPressMs = keyConfig.longPressMs.toLong()
    )

    private val handler = Handler(Looper.getMainLooper())
    private var holdTask: Runnable? = null
    private var pendingCaptureKeyCode: Int = 0
    private var pendingCaptureDownTime: Long = 0L
    private var pendingSwallowKeyCode: Int = 0
    private var pendingSwallowDownTime: Long = 0L
    private var finishedNotified: Boolean = false

    private lateinit var descriptionView: TextView
    private lateinit var inactiveView: TextView
    private lateinit var badgeCaption: TextView
    private lateinit var badgeTag: TextView
    private lateinit var badgeMain: TextView
    private lateinit var badgeDetail: TextView
    private lateinit var noticeView: TextView
    private lateinit var actionBox: LinearLayout
    private lateinit var hintView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var bindingBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView

    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            when (model.phase) {
                KeyRecorderPhase.CAPTURE -> abortCaptureFromBack()
                KeyRecorderPhase.EDIT -> cancelAndClose()
                KeyRecorderPhase.CLOSED -> Unit
            }
        }
    }

    init {
        dialog.setCanceledOnTouchOutside(false)
        dialog.rawKeyInterceptor = { event -> handleRawKey(event) }
        dialog.returnHomeAction = { cancelAndClose() }
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (model.phase == KeyRecorderPhase.EDIT) {
                    when (key) {
                        GarahoKey.DPAD_UP -> {
                            model.moveSelection(-1); render(); return true
                        }
                        GarahoKey.DPAD_DOWN -> {
                            model.moveSelection(1); render(); return true
                        }
                        else -> return true
                    }
                }
                return true
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (model.phase == KeyRecorderPhase.CAPTURE) {
                    when (key) {
                        GarahoKey.BACK -> abortCaptureFromBack()
                        GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM,
                        GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> abortCapture()
                        else -> Unit
                    }
                    return true
                }
                if (model.phase != KeyRecorderPhase.EDIT) return true
                when (key) {
                    GarahoKey.OK -> runSelectedAction()
                    GarahoKey.BACK -> cancelAndClose()
                    GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM -> cancelAndClose()
                    GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> saveFromSoftkey()
                    else -> Unit
                }
                return true
            }

            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.setOnDismissListener {
            cancelHold()
            if (!finishedNotified) {
                finishedNotified = true
                onFinished?.invoke(model.saved)
            }
        }
    }

    /** Shows the recorder. Calling twice while open is a no-op. */
    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = buildRoot()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.window?.setWindowAnimations(0)
        dialog.bindSoftkeyBar(softBar)
        FullscreenDialogChrome.bindSoftkeyTaps(dialog, softBar)
        PanelMotion.applyInstant(dialog)
        render()
        dialog.show()
        dialog.keyController.barrier()
    }

    /** Public cancel path (same rollback semantics as Back in edit phase). */
    fun dismiss() {
        if (dialog.isShowing) cancelAndClose() else dialog.dismiss()
    }

    // ---- Raw KeyEvent capture (runs inside dispatchKeyEvent, before KeyController/IME) ----

    private fun handleRawKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        if (model.phase == KeyRecorderPhase.CAPTURE) {
            val now = SystemClock.uptimeMillis()
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount > 0) {
                    val outcome = model.onHold(now)
                    if (outcome == CaptureOutcome.ACCEPTED || outcome == CaptureOutcome.CONFLICT) {
                        finishCaptureAttempt(outcome, event.keyCode, event.downTime)
                    }
                    return true
                }
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    abortCaptureFromBack()
                    return true
                }
                val outcome = model.onKeyDown(event.keyCode, event.scanCode, event.metaState, now)
                if (outcome == CaptureOutcome.PENDING) {
                    pendingCaptureKeyCode = event.keyCode
                    pendingCaptureDownTime = event.downTime
                    scheduleHold()
                }
                render()
                return true
            }
            // ACTION_UP while capturing: resolve the pending shortcut/long press or just refresh
            // the live modifier badge. Stray releases are consumed and never reach the controller.
            val outcome = model.onKeyUp(event.keyCode, event.metaState, now)
            if (outcome == CaptureOutcome.ACCEPTED || outcome == CaptureOutcome.CONFLICT) {
                finishCaptureAttempt(outcome, event.keyCode, event.downTime)
            } else {
                render()
            }
            return true
        }

        // Residual events of the press that just ended a capture must not reach the list.
        if (pendingSwallowKeyCode != 0 && event.keyCode == pendingSwallowKeyCode) {
            val residual = event.action == KeyEvent.ACTION_UP || event.repeatCount > 0 ||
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

    private fun scheduleHold() {
        cancelHold()
        val task = Runnable {
            holdTask = null
            if (model.phase != KeyRecorderPhase.CAPTURE) return@Runnable
            val keyCode = pendingCaptureKeyCode
            val downTime = pendingCaptureDownTime
            val outcome = model.onHold(SystemClock.uptimeMillis())
            if (outcome == CaptureOutcome.ACCEPTED || outcome == CaptureOutcome.CONFLICT) {
                finishCaptureAttempt(outcome, keyCode, downTime)
            } else {
                render()
            }
        }
        holdTask = task
        handler.postDelayed(task, model.longPressMs)
    }

    private fun cancelHold() {
        holdTask?.let { handler.removeCallbacks(it) }
        holdTask = null
    }

    private fun finishCaptureAttempt(outcome: CaptureOutcome, keyCode: Int, downTime: Long) {
        cancelHold()
        if (outcome == CaptureOutcome.ACCEPTED) {
            pendingSwallowKeyCode = keyCode
            pendingSwallowDownTime = downTime
        }
        pendingCaptureKeyCode = 0
        pendingCaptureDownTime = 0L
        dialog.keyController.barrier()
        render()
    }

    // ---- Actions -------------------------------------------------------------------------

    private fun runSelectedAction() {
        if (model.phase != KeyRecorderPhase.EDIT) return
        val now = SystemClock.uptimeMillis()
        val action = model.activateSelected(now) ?: return
        when (action) {
            KeyRecorderAction.RECORD -> {
                pendingCaptureKeyCode = 0
                pendingCaptureDownTime = 0L
                dialog.keyController.barrier()
                render()
            }
            KeyRecorderAction.CLEAR, KeyRecorderAction.RESET_PRESET -> render()
            KeyRecorderAction.SAVE -> {
                KeyRecorderStore.saveOverrides(prefs, model.draftOverrides)
                dialog.dismiss()
            }
            KeyRecorderAction.CANCEL -> dialog.dismiss()
        }
    }

    private fun saveFromSoftkey() {
        if (model.phase != KeyRecorderPhase.EDIT) return
        model.selectAction(KeyRecorderAction.SAVE)
        runSelectedAction()
    }

    private fun cancelAndClose() {
        cancelHold()
        if (model.phase != KeyRecorderPhase.CLOSED) model.cancelAndClose()
        dialog.dismiss()
    }

    private fun abortCapture() {
        if (model.phase != KeyRecorderPhase.CAPTURE) return
        cancelHold()
        pendingCaptureKeyCode = 0
        pendingCaptureDownTime = 0L
        model.abortCapture()
        dialog.keyController.barrier()
        render()
    }

    private fun abortCaptureFromBack() {
        if (model.phase != KeyRecorderPhase.CAPTURE) return
        pendingSwallowKeyCode = KeyEvent.KEYCODE_BACK
        pendingSwallowDownTime = 0L
        abortCapture()
    }

    // ---- View construction ---------------------------------------------------------------

    private fun buildRoot(): LinearLayout {
        val followHome = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followHome) android.graphics.Color.TRANSPARENT else surfaceColor)
        }
        val header = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        header.addView(TextView(activity).apply {
            text = activity.getString(R.string.key_recorder_section)
            textSize = UiTypography.SECTION_SP
            letterSpacing = UiTypography.SECTION_TRACKING
            typeface = UiTypography.headingFace()
            setTextColor(accentText)
            setPadding(dp(16), dp(14), dp(16), 0)
        }, LinearLayout.LayoutParams(-1, -2))
        header.addView(
            FullscreenDialogChrome.title(activity, KeyRecorderText.slotTitle(activity, slot), ink, ::dp),
            LinearLayout.LayoutParams(-1, -2)
        )
        descriptionView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current ?: Typeface.DEFAULT
            setTextColor(secondary)
            setLineSpacing(0f, 1.25f)
            setPadding(dp(16), dp(4), dp(16), dp(10))
        }
        header.addView(descriptionView, LinearLayout.LayoutParams(-1, -2))
        inactiveView = TextView(activity).apply {
            text = activity.getString(R.string.key_recorder_notice_inactive)
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current ?: Typeface.DEFAULT
            setTextColor(warningText)
            setLineSpacing(0f, 1.2f)
            setPadding(dp(16), 0, dp(16), dp(8))
            visibility = View.GONE
        }
        header.addView(inactiveView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(12))
        }
        bindingBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(12))
            minimumHeight = dp(96)
            setOnClickListener {
                if (model.phase == KeyRecorderPhase.EDIT) {
                    model.selectAction(KeyRecorderAction.RECORD)
                    runSelectedAction()
                }
            }
            DialogFocus.stripNativeFocus(this)
        }
        val captionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        badgeCaption = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = UiTypography.headingFace()
            letterSpacing = 0.02f
            setTextColor(secondary)
        }
        badgeTag = TextView(activity).apply {
            textSize = UiTypography.CAPTION_SP
            typeface = FontManager.current ?: Typeface.DEFAULT
            setTextColor(dim)
            gravity = Gravity.END
        }
        captionRow.addView(badgeCaption, LinearLayout.LayoutParams(0, -2, 1f))
        captionRow.addView(badgeTag, LinearLayout.LayoutParams(-2, -2))
        badgeMain = TextView(activity).apply {
            textSize = 24f
            typeface = UiTypography.headingFace()
            setTextColor(ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(0f, 1.08f)
        }
        badgeDetail = TextView(activity).apply {
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current ?: Typeface.DEFAULT
            setTextColor(secondary)
            setPadding(0, dp(4), 0, 0)
            setLineSpacing(0f, 1.15f)
            UiTypography.tabular(this)
        }
        bindingBox.addView(captionRow, LinearLayout.LayoutParams(-1, -2))
        bindingBox.addView(badgeMain, LinearLayout.LayoutParams(-1, -2))
        bindingBox.addView(badgeDetail, LinearLayout.LayoutParams(-1, -2))
        content.addView(bindingBox, LinearLayout.LayoutParams(-1, -2))

        noticeView = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current ?: Typeface.DEFAULT
            setLineSpacing(0f, 1.2f)
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        content.addView(noticeView, LinearLayout.LayoutParams(-1, -2))

        actionBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(actionBox, LinearLayout.LayoutParams(-1, -2))

        hintView = TextView(activity).apply {
            textSize = 11.5f
            typeface = FontManager.current ?: Typeface.DEFAULT
            setTextColor(dim)
            setLineSpacing(0f, 1.15f)
            setPadding(0, dp(12), 0, 0)
        }
        content.addView(hintView, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, ink, accent)
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
        DialogFocus.blockDescendantFocus(content)
        return root
    }

    private fun actionRow(
        label: String,
        focused: Boolean,
        textColor: Int = ink,
        onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            background = GradientDrawable().apply {
                setColor(if (focused) focusFill else ColorUtils.setAlphaComponent(ink, 0))
                cornerRadius = focusCorner
            }
            setOnClickListener { onClick() }
            DialogFocus.stripNativeFocus(this)
        }
        val bar = View(activity).apply {
            setBackgroundColor(if (focused) accent else ColorUtils.setAlphaComponent(ink, 0))
        }
        row.addView(bar, LinearLayout.LayoutParams(dp(3), dp(30)).apply { leftMargin = dp(6) })
        val text = TextView(activity).apply {
            this.text = label
            textSize = UiTypography.ROW_SP
            typeface = if (focused) UiTypography.headingFace() else (FontManager.current ?: Typeface.DEFAULT)
            setTextColor(textColor)
            setPadding(dp(12), dp(12), dp(10), dp(12))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    // ---- Rendering -----------------------------------------------------------------------

    private fun render() {
        val capturing = model.phase == KeyRecorderPhase.CAPTURE
        descriptionView.text = if (capturing) {
            activity.getString(R.string.key_recorder_capture_hint, model.longPressMs.toInt())
        } else {
            activity.getString(R.string.key_recorder_description)
        }
        inactiveView.visibility = if (model.remapActive) View.GONE else View.VISIBLE

        if (capturing) {
            badgeCaption.text = activity.getString(R.string.key_recorder_capture_title)
            badgeTag.visibility = View.GONE
            val live = model.live
            val detail: String
            if (live != null) {
                badgeMain.text = KeyRecorderText.bindingLabel(activity, live)
                detail = KeyRecorderText.detailText(activity, live)
            } else if (model.liveModifiers != 0) {
                badgeMain.text = KeyRecorderText.modifiersLabel(activity, model.liveModifiers)
                detail = activity.getString(R.string.key_recorder_modifier_only)
            } else {
                badgeMain.text = activity.getString(R.string.key_recorder_capture_waiting)
                detail = ""
            }
            badgeMain.setTextColor(ink)
            badgeDetail.text = detail
            badgeDetail.visibility = if (detail.isEmpty()) View.GONE else View.VISIBLE
        } else {
            val current = model.binding
            badgeCaption.text = activity.getString(R.string.kl_section_binding)
            badgeTag.visibility = View.VISIBLE
            badgeTag.text = activity.getString(
                if (model.isCustom) R.string.key_recorder_custom_tag else R.string.key_recorder_default_tag
            )
            badgeMain.text = KeyRecorderText.bindingLabel(activity, current)
            badgeDetail.text = KeyRecorderText.detailText(activity, current)
            badgeDetail.visibility = View.VISIBLE
            badgeMain.setTextColor(ink)
        }

        val notice = KeyRecorderText.noticeText(activity, model)
        if (notice == null || notice.text.isEmpty()) {
            noticeView.visibility = View.GONE
        } else {
            noticeView.text = notice.text
            noticeView.setTextColor(if (notice.isError) errorText else accentText)
            noticeView.visibility = View.VISIBLE
        }

        actionBox.removeAllViews()
        if (capturing) {
            actionBox.addView(
                actionRow(
                    label = activity.getString(R.string.key_recorder_action_abort),
                    focused = false,
                    textColor = accentText
                ) { abortCapture() },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) }
            )
            hintView.visibility = View.GONE
        } else {
            var focusedRow: View? = null
            for ((index, action) in model.actions.withIndex()) {
                val focused = index == model.selectedIndex
                val row = actionRow(
                    label = KeyRecorderText.actionLabel(activity, action),
                    focused = focused
                ) { onActionTapped(index) }
                actionBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
                if (focused) focusedRow = row
            }
            hintView.visibility = View.VISIBLE
            hintView.text = activity.getString(R.string.key_recorder_hint_edit)
            focusedRow?.let { row ->
                scrollView.post { row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height), true) }
            }
        }

        val labels = if (capturing) {
            val abort = activity.getString(R.string.key_recorder_action_abort)
            SoftkeyLabels(leftTop = abort, leftBottom = abort)
        } else {
            SoftkeyLabels(
                leftTop = activity.getString(R.string.kl_softkey_cancel),
                leftBottom = activity.getString(R.string.kl_softkey_cancel),
                center = activity.getString(R.string.key_recorder_soft_record),
                rightTop = activity.getString(R.string.kl_softkey_save),
                rightBottom = activity.getString(R.string.kl_softkey_save)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.EDITOR, labels)
    }

    private fun onActionTapped(index: Int) {
        if (model.phase != KeyRecorderPhase.EDIT) return
        val action = model.actions.getOrNull(index) ?: return
        model.selectAction(action)
        runSelectedAction()
    }
}

/**
 * Locale-aware labels shared by the recorder dialog and (after wiring) the Settings row value.
 * Pure formatting helpers; no state.
 */
internal object KeyRecorderText {
    data class NoticeText(val text: String, val isError: Boolean)

    fun slotTitle(context: Context, slot: KeyRecorderSlot): String = context.getString(when (slot) {
        KeyRecorderSlot.SOFT_LEFT -> R.string.device_input_remap_left
        KeyRecorderSlot.SOFT_RIGHT -> R.string.device_input_remap_right
        KeyRecorderSlot.CONFIRM -> R.string.device_input_remap_confirm
        KeyRecorderSlot.UP -> R.string.device_input_remap_up
        KeyRecorderSlot.DOWN -> R.string.device_input_remap_down
        KeyRecorderSlot.LEFT -> R.string.device_input_remap_left_key
        KeyRecorderSlot.RIGHT -> R.string.device_input_remap_right_key
    })

    fun actionLabel(context: Context, action: KeyRecorderAction): String = context.getString(when (action) {
        KeyRecorderAction.RECORD -> R.string.key_recorder_action_record
        KeyRecorderAction.CLEAR -> R.string.key_recorder_action_clear
        KeyRecorderAction.RESET_PRESET -> R.string.key_recorder_action_reset
        KeyRecorderAction.SAVE -> R.string.key_recorder_action_save
        KeyRecorderAction.CANCEL -> R.string.kl_action_cancel
    })

    fun modifierLabel(context: Context, bit: Int): String = context.getString(when (bit) {
        KeyModifiers.CTRL -> R.string.key_recorder_mod_ctrl
        KeyModifiers.ALT -> R.string.key_recorder_mod_alt
        KeyModifiers.SHIFT -> R.string.key_recorder_mod_shift
        KeyModifiers.META -> R.string.key_recorder_mod_meta
        KeyModifiers.SYM -> R.string.key_recorder_mod_sym
        KeyModifiers.FUNCTION -> R.string.key_recorder_mod_fn
        else -> R.string.kl_unknown_key
    })

    fun modifiersLabel(context: Context, metaState: Int): String =
        KeyModifiers.parts(metaState).map { modifierLabel(context, it) }.joinToString(" + ")

    /** Human-readable physical key name; common keys reuse the existing 14-language names. */
    fun keyName(context: Context, keyCode: Int): String {
        val res = when (keyCode) {
            KeyEvent.KEYCODE_STAR -> R.string.device_input_key_star
            KeyEvent.KEYCODE_POUND -> R.string.device_input_key_pound
            KeyEvent.KEYCODE_ENTER -> R.string.device_input_key_enter
            KeyEvent.KEYCODE_DPAD_CENTER -> R.string.device_input_key_dpad_center
            KeyEvent.KEYCODE_MENU -> R.string.device_input_key_menu
            KeyEvent.KEYCODE_DEL -> R.string.device_input_key_backspace
            KeyEvent.KEYCODE_TAB -> R.string.device_input_key_tab
            KeyEvent.KEYCODE_SPACE -> R.string.device_input_key_space
            KeyEvent.KEYCODE_LEFT_BRACKET -> R.string.device_input_key_left_bracket
            KeyEvent.KEYCODE_RIGHT_BRACKET -> R.string.device_input_key_right_bracket
            KeyEvent.KEYCODE_DPAD_UP -> R.string.device_input_key_dpad_up
            KeyEvent.KEYCODE_DPAD_DOWN -> R.string.device_input_key_dpad_down
            KeyEvent.KEYCODE_DPAD_LEFT -> R.string.device_input_key_dpad_left
            KeyEvent.KEYCODE_DPAD_RIGHT -> R.string.device_input_key_dpad_right
            KeyEvent.KEYCODE_I -> R.string.device_input_key_i
            KeyEvent.KEYCODE_J -> R.string.device_input_key_j
            KeyEvent.KEYCODE_K -> R.string.device_input_key_k
            KeyEvent.KEYCODE_L -> R.string.device_input_key_l
            KeyEvent.KEYCODE_W -> R.string.device_input_key_w
            KeyEvent.KEYCODE_A -> R.string.device_input_key_a
            KeyEvent.KEYCODE_S -> R.string.device_input_key_s
            KeyEvent.KEYCODE_D -> R.string.device_input_key_d
            else -> 0
        }
        if (res != 0) return context.getString(res)
        val raw = runCatching { KeyEvent.keyCodeToString(keyCode) }.getOrNull()
        if (!raw.isNullOrBlank()) return raw.removePrefix("KEYCODE_").replace('_', ' ')
        return context.getString(R.string.kl_unknown_key)
    }

    /** Full readable badge: `Ctrl + Shift + A`, `Long-press` is shown on the detail line. */
    fun bindingLabel(context: Context, binding: KeyBinding): String {
        val key = if (binding.keyCode > 0) {
            keyName(context, binding.keyCode)
        } else {
            context.getString(R.string.key_recorder_scan_only, binding.scanCode)
        }
        val mods = KeyModifiers.parts(binding.metaState).map { modifierLabel(context, it) }
        return (mods + key).joinToString(" + ")
    }

    fun detailText(context: Context, binding: KeyBinding): String {
        val code = if (binding.keyCode > 0) {
            context.getString(R.string.key_recorder_technical, binding.keyCode, binding.scanCode)
        } else {
            context.getString(R.string.key_recorder_scan_only, binding.scanCode)
        }
        val press = context.getString(
            if (binding.longPress) R.string.key_recorder_long_press else R.string.key_recorder_short_press
        )
        return code + "\n" + press
    }

    fun noticeText(context: Context, model: KeyRecorderModel): NoticeText? {
        val n = model.notice
        return when (n.kind) {
            zes.grh.core.input.KeyRecorderNoticeKind.NONE -> null
            zes.grh.core.input.KeyRecorderNoticeKind.CAPTURED -> NoticeText(
                context.getString(
                    R.string.key_recorder_notice_captured,
                    bindingLabel(context, n.binding ?: model.binding)
                ), false
            )
            zes.grh.core.input.KeyRecorderNoticeKind.SAME_AS_CURRENT -> NoticeText(
                context.getString(
                    R.string.key_recorder_notice_same,
                    bindingLabel(context, n.binding ?: model.binding)
                ), false
            )
            zes.grh.core.input.KeyRecorderNoticeKind.REJECTED_RESERVED -> NoticeText(
                context.getString(
                    R.string.key_recorder_notice_rejected,
                    bindingLabel(context, n.binding ?: model.live ?: model.binding)
                ), true
            )
            zes.grh.core.input.KeyRecorderNoticeKind.CONFLICT_OTHER_SLOT -> NoticeText(
                context.getString(
                    R.string.key_recorder_notice_conflict_other,
                    slotTitle(context, n.otherSlot ?: model.slot)
                ), true
            )
            zes.grh.core.input.KeyRecorderNoticeKind.CONFLICT_SINGLE_KEY_NAV -> NoticeText(
                context.getString(
                    R.string.key_recorder_notice_conflict_nav,
                    n.navLetter?.toString() ?: "?"
                ), true
            )
            zes.grh.core.input.KeyRecorderNoticeKind.CAPTURE_ABORTED -> NoticeText(
                context.getString(R.string.key_recorder_notice_aborted), false
            )
            zes.grh.core.input.KeyRecorderNoticeKind.CLEARED_SLOT -> NoticeText(
                context.getString(R.string.key_recorder_notice_cleared), false
            )
            zes.grh.core.input.KeyRecorderNoticeKind.NOTHING_TO_CLEAR -> NoticeText(
                context.getString(R.string.key_recorder_notice_nothing_clear), false
            )
            zes.grh.core.input.KeyRecorderNoticeKind.RESET_PRESET -> NoticeText(
                context.getString(R.string.key_recorder_notice_reset), false
            )
        }
    }
}
