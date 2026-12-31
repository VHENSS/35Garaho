package zes.grh.core.keypad

import android.view.KeyEvent

/** Actions selectable with D-pad + OK in the five-key learning dialog. */
enum class LearningAction {
    LEARN,
    NEXT,
    CLEAR_SLOT,
    RESET_ALL,
    FINISH,
    CANCEL
}

enum class LearningPhase { EDIT, CAPTURE, CLOSED }

enum class LearningResult { NONE, COMMITTED, CANCELLED }

enum class CaptureOutcome { IGNORED, REJECTED, ABORTED, BOUND }

enum class NoticeKind {
    NONE,
    REJECTED_DPAD_OK,
    REJECTED_HOME,
    CAPTURE_ABORTED_OK,
    CAPTURE_ABORTED_RESERVED,
    BOUND,
    BOUND_REBOUND,
    CLEARED_SLOT,
    NOTHING_TO_CLEAR,
    RESET_DONE
}

/** Structured, locale-neutral notice data rendered by KeyLearningDialog. */
data class LearningNotice(
    val kind: NoticeKind = NoticeKind.NONE,
    val slot: LearningSlot? = null,
    val binding: KeyBinding? = null,
    val clearedSlots: List<LearningSlot> = emptyList(),
    val clearedOtherCount: Int = 0,
    val defaultOwnerSlot: LearningSlot? = null
)

data class CaptureKeyResult(
    val outcome: CaptureOutcome,
    val slot: LearningSlot? = null,
    val binding: KeyBinding? = null,
    val clearedLogicalKeys: List<GarahoKey> = emptyList(),
    val notice: LearningNotice = LearningNotice()
)

/**
 * Pure-JVM state machine for the guided five-key learning dialog.
 *
 * Flow: LT → RT → LB → RB → Clear (slot C → [GarahoKey.BACK]).
 * - Edits are staged in a draft snapshot; only [finishAndSave] writes to [KeyConfig].
 * - [cancelAndClose] (and the dialog's non-capture Back) discards the draft: no accidental edits.
 * - [captureKey] only accepts a fresh ACTION_DOWN (`repeatCount == 0`, timestamp not before the
 *   capture barrier) so held keys and trailing ACTION_UP events never get bound.
 * - D-pad, OK/Enter and Home are rejected as bindings. Back/Del/Clear are reserved for the Clear
 *   slot: capturing Clear with them binds BACK without closing/cancelling the dialog.
 * - Capturing a keyCode/scanCode already owned by another slot clears that other slot first.
 */
class KeyLearningModel(
    private val keyConfig: KeyConfig,
    val dualSoftkeys: Boolean = false,
    startKey: GarahoKey? = null
) {
    companion object {
        val ACTION_ORDER: List<LearningAction> = listOf(
            LearningAction.LEARN,
            LearningAction.NEXT,
            LearningAction.CLEAR_SLOT,
            LearningAction.RESET_ALL,
            LearningAction.FINISH,
            LearningAction.CANCEL
        )
        val EDIT_ACTIONS: List<LearningAction> = ACTION_ORDER
    }

    private val initialSnapshot: LearnedSnapshot = keyConfig.learnedSnapshot()
    private val draftKeyCodes: LinkedHashMap<Int, GarahoKey> = LinkedHashMap(initialSnapshot.keyCodes)
    private val draftScanCodes: LinkedHashMap<Int, GarahoKey> = LinkedHashMap(initialSnapshot.scanCodes)

    var phase: LearningPhase = LearningPhase.EDIT
        private set
    var result: LearningResult = LearningResult.NONE
        private set
    var slotIndex: Int = LearningSlot.startIndexFor(startKey).coerceIn(0, LearningSlot.ALL.lastIndex)
        private set
    var selectedIndex: Int = 0
        private set
    var notice: LearningNotice = LearningNotice()
        private set
    var lastSeenKey: KeyBinding? = null
        private set
    var openedAtMs: Long = 0L
        private set
    var captureStartedAtMs: Long = 0L
        private set
    private var stepTouched: Boolean = false

    init {
        selectedIndex = defaultSelectionFor(slot)
    }

    val slot: LearningSlot get() = LearningSlot.ALL[slotIndex]
    val isLastSlot: Boolean get() = slotIndex == LearningSlot.ALL.lastIndex
    val isStepTouched: Boolean get() = stepTouched
    val isClosed: Boolean get() = phase == LearningPhase.CLOSED
    val hasChanges: Boolean
        get() = draftKeyCodes != initialSnapshot.keyCodes || draftScanCodes != initialSnapshot.scanCodes
    val selectedAction: LearningAction?
        get() = actions().getOrNull(selectedIndex)

    /** Actions available in the current phase (the list is only shown while editing). */
    fun actions(): List<LearningAction> = if (phase == LearningPhase.EDIT) EDIT_ACTIONS else emptyList()

    /** Dialog calls this once when shown so stale timestamps can be rejected. */
    fun onOpened(nowMs: Long) {
        openedAtMs = nowMs
        captureStartedAtMs = nowMs
    }

    // ---- Draft inspection -------------------------------------------------------------

    /** The learned pair staged for [slot], or null when the profile preset still applies. */
    fun draftBindingFor(slot: LearningSlot): KeyBinding? = bindingOf(draftKeyCodes, draftScanCodes, slot.logical)

    fun initialBindingFor(slot: LearningSlot): KeyBinding? =
        bindingOf(initialSnapshot.keyCodes, initialSnapshot.scanCodes, slot.logical)

    /** What the slot will resolve to if the draft is saved (learned first, then preset). */
    fun effectiveBindingFor(slot: LearningSlot): KeyBinding? =
        draftBindingFor(slot) ?: keyConfig.defaultBindingFor(slot.logical)

    private fun bindingOf(
        keyCodes: Map<Int, GarahoKey>,
        scanCodes: Map<Int, GarahoKey>,
        logical: GarahoKey
    ): KeyBinding? {
        val keyCode = keyCodes.entries.firstOrNull { it.value == logical }?.key ?: 0
        val scanCode = scanCodes.entries.firstOrNull { it.value == logical }?.key ?: 0
        return if (keyCode > 0 || scanCode > 0) KeyBinding(keyCode, scanCode) else null
    }

    // ---- Edit-phase navigation --------------------------------------------------------

    fun moveSelection(delta: Int) {
        if (phase != LearningPhase.EDIT) return
        val count = EDIT_ACTIONS.size
        if (count == 0) return
        selectedIndex = ((selectedIndex + delta) % count + count) % count
    }

    fun selectAction(action: LearningAction): Boolean {
        if (phase != LearningPhase.EDIT) return false
        val index = EDIT_ACTIONS.indexOf(action)
        if (index < 0) return false
        selectedIndex = index
        return true
    }

    /**
     * Moves to another slot (D-pad left/right). Navigation is clamped at the first/last slot;
     * there is no wrap so Clear does not loop back to LT. D-pad forwarding is handled by the
     * dialog, which calls keyController.barrier() on every step change.
     */
    fun stepSlot(delta: Int) {
        if (phase != LearningPhase.EDIT) return
        goToSlot((slotIndex + delta).coerceIn(0, LearningSlot.ALL.lastIndex))
    }

    fun goToSlot(index: Int) {
        if (phase != LearningPhase.EDIT) return
        if (index !in LearningSlot.ALL.indices) return
        slotIndex = index
        stepTouched = false
        notice = LearningNotice()
        selectedIndex = defaultSelectionFor(slot)
    }

    private fun defaultSelectionFor(slot: LearningSlot): Int =
        if (dualSoftkeys && (slot == LearningSlot.LEFT_BOTTOM || slot == LearningSlot.RIGHT_BOTTOM)) {
            EDIT_ACTIONS.indexOf(LearningAction.NEXT)
        } else {
            EDIT_ACTIONS.indexOf(LearningAction.LEARN)
        }

    // ---- Edit-phase actions -----------------------------------------------------------

    /**
     * Executes the highlighted action. Returns the action that ran (or null when closed/capturing).
     * When the action is LEARN the model switches to CAPTURE; the dialog is responsible for
     * calling keyController.barrier() right afterwards.
     */
    fun activateSelected(nowMs: Long): LearningAction? {
        if (phase != LearningPhase.EDIT) return null
        val action = selectedAction ?: return null
        when (action) {
            LearningAction.LEARN -> startCapture(nowMs)
            LearningAction.NEXT -> advance()
            LearningAction.CLEAR_SLOT -> clearCurrentSlot()
            LearningAction.RESET_ALL -> resetAll()
            LearningAction.FINISH -> finishAndSave()
            LearningAction.CANCEL -> cancelAndClose()
        }
        return action
    }

    private fun startCapture(nowMs: Long) {
        phase = LearningPhase.CAPTURE
        captureStartedAtMs = maxOf(nowMs, openedAtMs)
        notice = LearningNotice()
    }

    /** NEXT: skip/keep the current slot and move on; on the Clear slot it saves and closes. */
    private fun advance() {
        if (phase != LearningPhase.EDIT) return
        if (isLastSlot) {
            finishAndSave()
        } else {
            goToSlot(slotIndex + 1)
        }
    }

    private fun clearCurrentSlot() {
        val target = slot
        val removedKeyCode = draftKeyCodes.entries.removeAll { it.value == target.logical }
        val removedScanCode = draftScanCodes.entries.removeAll { it.value == target.logical }
        if (removedKeyCode || removedScanCode) {
            stepTouched = true
            notice = LearningNotice(NoticeKind.CLEARED_SLOT, slot = target)
        } else {
            notice = LearningNotice(NoticeKind.NOTHING_TO_CLEAR, slot = target)
        }
    }

    private fun resetAll() {
        draftKeyCodes.clear()
        draftScanCodes.clear()
        stepTouched = true
        notice = LearningNotice(NoticeKind.RESET_DONE, slot = slot)
    }

    /** FINISH: write the staged draft into KeyConfig and close. */
    fun finishAndSave() {
        if (phase == LearningPhase.CLOSED) return
        if (phase == LearningPhase.CAPTURE) return
        keyConfig.applyLearnedSnapshot(
            LearnedSnapshot(LinkedHashMap(draftKeyCodes), LinkedHashMap(draftScanCodes))
        )
        result = LearningResult.COMMITTED
        phase = LearningPhase.CLOSED
        notice = LearningNotice()
    }

    /** CANCEL/Back in edit phase: discard all staged edits and close without writing prefs. */
    fun cancelAndClose() {
        if (phase == LearningPhase.CLOSED) return
        draftKeyCodes.clear()
        draftKeyCodes.putAll(initialSnapshot.keyCodes)
        draftScanCodes.clear()
        draftScanCodes.putAll(initialSnapshot.scanCodes)
        result = LearningResult.CANCELLED
        phase = LearningPhase.CLOSED
        notice = LearningNotice()
    }

    // ---- Capture phase ----------------------------------------------------------------

    /**
     * Feeds a raw hardware key event while capturing.
     *
     * Only a fresh ACTION_DOWN is considered: `repeatCount == 0`, and the event timestamp
     * (`downTime` or `eventTime`) must not predate [captureStartedAtMs]. ACTION_UP, auto-repeats
     * and stale downs return [CaptureOutcome.IGNORED] without touching any binding.
     */
    fun captureKey(
        action: Int,
        keyCode: Int,
        scanCode: Int,
        repeatCount: Int = 0,
        downTime: Long = 0L,
        eventTime: Long = 0L
    ): CaptureKeyResult {
        if (phase != LearningPhase.CAPTURE) return CaptureKeyResult(CaptureOutcome.IGNORED)
        if (action != KeyEvent.ACTION_DOWN) return CaptureKeyResult(CaptureOutcome.IGNORED)
        if (repeatCount != 0) return CaptureKeyResult(CaptureOutcome.IGNORED)
        val stamp = maxOf(downTime, eventTime)
        if (stamp in 1 until captureStartedAtMs) return CaptureKeyResult(CaptureOutcome.IGNORED)

        val kc = if (keyCode > 0) keyCode else 0
        val sc = if (scanCode > 0) scanCode else 0
        if (kc == 0 && sc == 0) return CaptureKeyResult(CaptureOutcome.IGNORED)
        val seen = KeyBinding(kc, sc)
        lastSeenKey = seen
        val current = slot

        val isDpad = kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN ||
            kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT
        val isOk = kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER ||
            kc == KeyEvent.KEYCODE_NUMPAD_ENTER
        val isHome = kc == KeyEvent.KEYCODE_HOME
        // Back/Del/Clear (and the Linux KEY_CLEAR scan code) belong to the Clear/Back slot.
        val isClearKey = kc == KeyEvent.KEYCODE_BACK || kc == KeyEvent.KEYCODE_DEL ||
            kc == KeyEvent.KEYCODE_CLEAR || sc == 355

        if (isDpad) {
            notice = LearningNotice(NoticeKind.REJECTED_DPAD_OK, slot = current, binding = seen)
            return CaptureKeyResult(CaptureOutcome.REJECTED, current, seen, notice = notice)
        }
        if (isOk) {
            // Rejected as a binding. A fresh OK/Enter also leaves capture so D-pad + OK alone
            // can always escape capture without relying on softkeys or the Clear key.
            phase = LearningPhase.EDIT
            notice = LearningNotice(NoticeKind.CAPTURE_ABORTED_OK, slot = current, binding = seen)
            selectedIndex = defaultSelectionFor(current)
            return CaptureKeyResult(CaptureOutcome.ABORTED, current, seen, notice = notice)
        }
        if (isHome) {
            notice = LearningNotice(NoticeKind.REJECTED_HOME, slot = current, binding = seen)
            return CaptureKeyResult(CaptureOutcome.REJECTED, current, seen, notice = notice)
        }
        if (isClearKey && current != LearningSlot.CLEAR) {
            // Back/Del/Clear are reserved for the Clear slot. Do not dismiss the dialog: abort
            // just this capture attempt and let the user try another key or pick another action.
            phase = LearningPhase.EDIT
            notice = LearningNotice(NoticeKind.CAPTURE_ABORTED_RESERVED, slot = current, binding = seen)
            selectedIndex = defaultSelectionFor(current)
            return CaptureKeyResult(CaptureOutcome.ABORTED, current, seen, notice = notice)
        }

        // Apply the binding to the draft. Back/Del/Clear on the Clear slot learn BACK here.
        val cleared = KeyLearningRules.apply(
            draftKeyCodes, draftScanCodes, current.logical, kc, sc
        )
        val clearedSlots = cleared.mapNotNull { LearningSlot.fromLogical(it) }
        val clearedOtherCount = cleared.size - clearedSlots.size
        val defaultLogical = keyConfig.resolveDefaultKey(kc, sc)
        val defaultOwner = LearningSlot.fromLogical(defaultLogical)
            ?.takeIf { it != current && it !in clearedSlots }
        val kind = if (cleared.isNotEmpty()) NoticeKind.BOUND_REBOUND else NoticeKind.BOUND
        notice = LearningNotice(
            kind = kind,
            slot = current,
            binding = seen,
            clearedSlots = clearedSlots,
            clearedOtherCount = clearedOtherCount,
            defaultOwnerSlot = defaultOwner
        )
        stepTouched = true
        phase = LearningPhase.EDIT
        // After a successful capture the natural OK action is Next / Finish & Save.
        selectedIndex = EDIT_ACTIONS.indexOf(LearningAction.NEXT)
        return CaptureKeyResult(CaptureOutcome.BOUND, current, seen, cleared, notice)
    }

    /**
     * Non-key fallback for a platform Back gesture (e.g. predictive back) that bypasses
     * dispatchKeyEvent. While capturing it behaves like pressing Back:
     * - Clear slot: binds BACK and stays in the dialog;
     * - other slots: aborts the capture without dismissing;
     * In edit phase the caller should use [cancelAndClose].
     */
    fun onSystemBackWhileCapturing(nowMs: Long): CaptureKeyResult {
        if (phase == LearningPhase.CAPTURE) {
            val stamp = maxOf(nowMs, captureStartedAtMs)
            return captureKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0, stamp, stamp)
        }
        return CaptureKeyResult(CaptureOutcome.IGNORED)
    }

    /** Test/UI helper: the next action's index is stable; lets the dialog know what is focused. */
    fun actionIndexOf(action: LearningAction): Int = EDIT_ACTIONS.indexOf(action)
}
