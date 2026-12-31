package zes.grh.core.keypad

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM coverage for the guided five-key learning state machine:
 * slot order, fresh-press gating, misbind rejection, Clear capture without cancellation,
 * conflict rebinding, staged edits/cancel, clear-slot/reset, dual-softkey skip and
 * startKey semantics.
 */
class KeyLearningModelTest {
    private val openedAt = 1_000L
    private val beginAt = 2_000L
    private val captureAt = 2_100L

    private fun kyocera(): KeyConfig =
        KeyConfig(TestMemoryPrefs()).apply { profile = OemProfile.KYOCERA }

    private fun modelOf(cfg: KeyConfig, dual: Boolean = false, start: GarahoKey? = null): KeyLearningModel =
        KeyLearningModel(cfg, dual, start).also { it.onOpened(openedAt) }

    private fun begin(m: KeyLearningModel, at: Long = beginAt) {
        assertTrue(m.selectAction(LearningAction.LEARN))
        assertEquals(LearningAction.LEARN, m.activateSelected(at))
        assertEquals(LearningPhase.CAPTURE, m.phase)
    }

    private fun capture(
        m: KeyLearningModel,
        keyCode: Int,
        scanCode: Int = 0,
        at: Long = captureAt,
        repeat: Int = 0
    ): CaptureKeyResult = m.captureKey(
        action = KeyEvent.ACTION_DOWN,
        keyCode = keyCode,
        scanCode = scanCode,
        repeatCount = repeat,
        downTime = at,
        eventTime = at
    )

    // ---- Slot order / startKey / D-pad+OK action set ----------------------------------

    @Test fun slotsRunInGuidedOrderLtRtLbRbClearWithOneBasedStepNumbers() {
        assertEquals(
            listOf(
                LearningSlot.LEFT_TOP,
                LearningSlot.RIGHT_TOP,
                LearningSlot.LEFT_BOTTOM,
                LearningSlot.RIGHT_BOTTOM,
                LearningSlot.CLEAR
            ),
            LearningSlot.ALL
        )
        assertEquals(listOf("LT", "RT", "LB", "RB", "C"), LearningSlot.ALL.map { it.slotCode })
        assertEquals(listOf(1, 2, 3, 4, 5), LearningSlot.ALL.map { it.stepNumber })

        val cfg = kyocera()
        val m = modelOf(cfg)
        for ((index, expected) in LearningSlot.ALL.withIndex()) {
            assertEquals(expected, m.slot)
            assertEquals(index + 1, m.slot.stepNumber)
            assertEquals(LearningPhase.EDIT, m.phase)
            assertTrue(m.selectAction(LearningAction.NEXT))
            assertEquals(LearningAction.NEXT, m.activateSelected(beginAt + index * 10L))
            if (index < LearningSlot.ALL.lastIndex) {
                assertEquals(LearningPhase.EDIT, m.phase)
                assertEquals(LearningSlot.ALL[index + 1], m.slot)
            }
        }
        assertTrue(m.isClosed)
        assertEquals(LearningResult.COMMITTED, m.result)
        assertTrue("skipping everything commits an unchanged empty draft", cfg.learnedKeyCodes.isEmpty())
        assertTrue(cfg.learnedScanCodes.isEmpty())
    }

    @Test fun startKeySelectsInitialSlotAndBackStartsAtClear() {
        val cfg = kyocera()
        assertEquals(LearningSlot.LEFT_TOP, modelOf(cfg, start = null).slot)
        // startKey == BACK -> Clear slot, step 5/5.
        val clearStart = modelOf(cfg, start = GarahoKey.BACK)
        assertEquals(LearningSlot.CLEAR, clearStart.slot)
        assertEquals(5, clearStart.slot.stepNumber)
        // D-pad + OK can finish directly from the Clear slot.
        assertTrue(clearStart.selectAction(LearningAction.NEXT))
        assertEquals(LearningAction.NEXT, clearStart.activateSelected(beginAt))
        assertTrue(clearStart.isClosed)
        assertEquals(LearningResult.COMMITTED, clearStart.result)
        // Other slot keys start at their own slot; non-slot keys fall back to LT.
        assertEquals(LearningSlot.RIGHT_TOP, modelOf(cfg, start = GarahoKey.SOFT_RIGHT_TOP).slot)
        assertEquals(LearningSlot.LEFT_BOTTOM, modelOf(cfg, start = GarahoKey.SOFT_LEFT_BOTTOM).slot)
        assertEquals(LearningSlot.RIGHT_BOTTOM, modelOf(cfg, start = GarahoKey.SOFT_RIGHT_BOTTOM).slot)
        assertEquals(LearningSlot.LEFT_TOP, modelOf(cfg, start = GarahoKey.F1).slot)
        assertEquals(LearningSlot.LEFT_TOP, modelOf(cfg, start = GarahoKey.OK).slot)
    }

    @Test fun actionListIsStableWrapsAndIsUnavailableWhileCapturing() {
        val m = modelOf(kyocera())
        assertEquals(
            listOf(
                LearningAction.LEARN,
                LearningAction.NEXT,
                LearningAction.CLEAR_SLOT,
                LearningAction.RESET_ALL,
                LearningAction.FINISH,
                LearningAction.CANCEL
            ),
            m.actions()
        )
        assertEquals(LearningAction.LEARN, m.selectedAction)
        m.moveSelection(-1)
        assertEquals(LearningAction.CANCEL, m.selectedAction)
        m.moveSelection(1)
        assertEquals(LearningAction.LEARN, m.selectedAction)
        m.moveSelection(KeyLearningModel.ACTION_ORDER.size)
        assertEquals(LearningAction.LEARN, m.selectedAction)
        assertTrue(m.selectAction(LearningAction.FINISH))
        assertEquals(LearningAction.FINISH, m.selectedAction)
        assertTrue(m.selectAction(LearningAction.LEARN))
        assertEquals(LearningAction.LEARN, m.activateSelected(beginAt))
        assertEquals(LearningPhase.CAPTURE, m.phase)
        assertTrue(m.actions().isEmpty())
        assertNull(m.selectedAction)
        assertNull(m.activateSelected(beginAt + 1))
    }

    // ---- Full guided flow / staged commit ----------------------------------------------

    @Test fun fullGuidedFlowLearnsAllFiveAndWritesOnlyOnFinalNext() {
        val cfg = kyocera()
        val m = modelOf(cfg)
        val expected = listOf(
            KeyBinding(KeyEvent.KEYCODE_F1, 59),
            KeyBinding(KeyEvent.KEYCODE_F2, 60),
            KeyBinding(KeyEvent.KEYCODE_F3, 61),
            KeyBinding(KeyEvent.KEYCODE_F4, 62),
            KeyBinding(KeyEvent.KEYCODE_BACK, 355)
        )
        val keys = listOf(
            KeyEvent.KEYCODE_F1 to 59,
            KeyEvent.KEYCODE_F2 to 60,
            KeyEvent.KEYCODE_F3 to 61,
            KeyEvent.KEYCODE_F4 to 62,
            KeyEvent.KEYCODE_BACK to 355
        )
        for (i in LearningSlot.ALL.indices) {
            val slot = LearningSlot.ALL[i]
            begin(m, beginAt + i * 100L)
            val result = capture(m, keys[i].first, keys[i].second, captureAt + i * 100L)
            assertEquals(CaptureOutcome.BOUND, result.outcome)
            assertEquals(slot, result.slot)
            assertEquals(expected[i], m.draftBindingFor(slot))
            assertEquals(NoticeKind.BOUND, m.notice.kind)
            assertNull("using each slot's own preset key has no default-owner warning", m.notice.defaultOwnerSlot)
            assertFalse(m.isClosed)
            assertEquals(LearningAction.NEXT, m.selectedAction)
            // Staged: nothing has been written to KeyConfig before Finish & Save.
            assertNull(cfg.learnedBindingFor(slot.logical))
            if (i < LearningSlot.ALL.lastIndex) {
                assertEquals(LearningAction.NEXT, m.activateSelected(beginAt + i * 100L + 50L))
                assertEquals(LearningSlot.ALL[i + 1], m.slot)
            }
        }
        // On Clear, NEXT means Finish & Save and commits all five learned pairs.
        assertEquals(LearningAction.NEXT, m.activateSelected(beginAt + 600L))
        assertTrue(m.isClosed)
        assertEquals(LearningResult.COMMITTED, m.result)
        for (i in LearningSlot.ALL.indices) {
            assertEquals(expected[i], cfg.learnedBindingFor(LearningSlot.ALL[i].logical))
        }
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F2, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F3, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4, 62))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK, 355))
    }

    @Test fun finishFromIntermediateSlotCommitsAllStagedChanges() {
        val cfg = kyocera()
        val m = modelOf(cfg)
        begin(m)
        assertEquals(CaptureOutcome.BOUND, capture(m, KeyEvent.KEYCODE_F1, 59).outcome)
        assertTrue(m.selectAction(LearningAction.FINISH))
        assertEquals(LearningAction.FINISH, m.activateSelected(beginAt + 100L))
        assertTrue(m.isClosed)
        assertEquals(LearningResult.COMMITTED, m.result)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
    }

    // ---- Misbind rejection -------------------------------------------------------------

    @Test fun dpadOkEnterAndHomeAreRejectedWithoutEverBinding() {
        for (slot in LearningSlot.ALL) {
            val cfg = kyocera()
            val m = modelOf(cfg, start = slot.logical)
            assertEquals(slot, m.slot)
            begin(m)

            for (kc in listOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT
            )) {
                val r = capture(m, kc)
                assertEquals("$slot $kc", CaptureOutcome.REJECTED, r.outcome)
                assertEquals(LearningPhase.CAPTURE, m.phase)
                assertEquals(NoticeKind.REJECTED_DPAD_OK, m.notice.kind)
                assertNull(m.draftBindingFor(slot))
                assertFalse(m.isClosed)
            }
            val home = capture(m, KeyEvent.KEYCODE_HOME)
            assertEquals(CaptureOutcome.REJECTED, home.outcome)
            assertEquals(NoticeKind.REJECTED_HOME, m.notice.kind)
            assertEquals(LearningPhase.CAPTURE, m.phase)
            assertNull(m.draftBindingFor(slot))

            // Center OK / Enter / Numpad Enter are rejected as bindings. A fresh OK/Enter also
            // exits capture so D-pad + OK alone can always leave the capture state.
            var at = captureAt + 200L
            for (kc in listOf(
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER
            )) {
                if (m.phase != LearningPhase.CAPTURE) begin(m, at)
                at += 100L
                val r = capture(m, kc, at = at)
                assertEquals("$slot $kc", CaptureOutcome.ABORTED, r.outcome)
                assertEquals(LearningPhase.EDIT, m.phase)
                assertEquals(NoticeKind.CAPTURE_ABORTED_OK, m.notice.kind)
                assertNull(m.draftBindingFor(slot))
                assertFalse(m.isClosed)
                at += 100L
            }
            assertTrue(cfg.learnedKeyCodes.isEmpty())
            assertTrue(cfg.learnedScanCodes.isEmpty())
        }
    }

    // ---- Clear/Back capture and reserved keys -----------------------------------------

    @Test fun captureClearWithBackDelOrClearBindsBackAndNeverCancelsOrCloses() {
        for ((kc, sc) in listOf(
            KeyEvent.KEYCODE_BACK to 355,
            KeyEvent.KEYCODE_DEL to 0,
            KeyEvent.KEYCODE_CLEAR to 0
        )) {
            val cfg = kyocera()
            val m = modelOf(cfg, start = GarahoKey.BACK)
            assertEquals(LearningSlot.CLEAR, m.slot)
            begin(m)

            assertEquals(CaptureOutcome.BOUND, capture(m, kc, sc).outcome)
            // The dialog must stay open: capturing Clear never cancels/dismisses.
            assertFalse(m.isClosed)
            assertEquals(LearningPhase.EDIT, m.phase)
            assertEquals(LearningResult.NONE, m.result)
            assertEquals(KeyBinding(kc, sc), m.draftBindingFor(LearningSlot.CLEAR))
            assertEquals(NoticeKind.BOUND, m.notice.kind)
            assertEquals(LearningAction.NEXT, m.selectedAction)
            assertNull("learning is staged until Finish & Save", cfg.learnedBindingFor(GarahoKey.BACK))

            m.finishAndSave()
            assertEquals(LearningResult.COMMITTED, m.result)
            assertEquals(KeyBinding(kc, sc), cfg.learnedBindingFor(GarahoKey.BACK))
            assertEquals(GarahoKey.BACK, cfg.resolveKey(kc, sc))
            assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))
        }
    }

    @Test fun systemBackFallbackWhileCapturingClearBindsBackWithoutClosing() {
        val cfg = kyocera()
        val m = modelOf(cfg, start = GarahoKey.BACK)
        begin(m)
        val r = m.onSystemBackWhileCapturing(captureAt)
        assertEquals(CaptureOutcome.BOUND, r.outcome)
        assertFalse(m.isClosed)
        assertEquals(LearningPhase.EDIT, m.phase)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_BACK, 0), m.draftBindingFor(LearningSlot.CLEAR))
    }

    @Test fun backDelClearAreRejectedOnNonClearSlotsWithoutClosingTheDialog() {
        for (slot in listOf(
            LearningSlot.LEFT_TOP,
            LearningSlot.RIGHT_TOP,
            LearningSlot.LEFT_BOTTOM,
            LearningSlot.RIGHT_BOTTOM
        )) {
            for (kc in listOf(
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_DEL,
                KeyEvent.KEYCODE_CLEAR
            )) {
                val cfg = kyocera()
                val m = modelOf(cfg, start = slot.logical)
                begin(m)
                val r = capture(m, kc)
                assertEquals("$slot $kc", CaptureOutcome.ABORTED, r.outcome)
                // Capture was aborted, but the dialog itself remains open and nothing was bound.
                assertEquals(LearningPhase.EDIT, m.phase)
                assertFalse(m.isClosed)
                assertEquals(LearningResult.NONE, m.result)
                assertNull(m.draftBindingFor(slot))
                assertEquals(NoticeKind.CAPTURE_ABORTED_RESERVED, m.notice.kind)
                assertTrue(cfg.learnedKeyCodes.isEmpty())
                assertTrue(cfg.learnedScanCodes.isEmpty())
            }
        }
        // A KEYCODE_UNKNOWN event whose Linux scanCode is the Clear key (355) is reserved too.
        val m = modelOf(kyocera(), start = GarahoKey.SOFT_LEFT_BOTTOM)
        begin(m)
        assertEquals(CaptureOutcome.ABORTED, capture(m, KeyEvent.KEYCODE_UNKNOWN, 355).outcome)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_BOTTOM))
        assertFalse(m.isClosed)
    }

    @Test fun systemBackFallbackOnSoftkeySlotAbortsCaptureWithoutClosing() {
        val m = modelOf(kyocera())
        begin(m)
        val r = m.onSystemBackWhileCapturing(captureAt)
        assertEquals(CaptureOutcome.ABORTED, r.outcome)
        assertFalse(m.isClosed)
        assertEquals(LearningPhase.EDIT, m.phase)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertEquals(NoticeKind.CAPTURE_ABORTED_RESERVED, m.notice.kind)
    }

    // ---- Fresh-press gating ------------------------------------------------------------

    @Test fun onlyFreshActionDownAfterCaptureBarrierIsAccepted() {
        val cfg = kyocera()
        val m = modelOf(cfg)
        begin(m, at = 2_000L)
        assertEquals(2_000L, m.captureStartedAtMs)

        // Stale held key from before capture started.
        assertEquals(
            CaptureOutcome.IGNORED,
            m.captureKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F1, 59, 0, 1_500L, 1_500L).outcome
        )
        assertEquals(LearningPhase.CAPTURE, m.phase)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))

        // System auto-repeat and ACTION_UP never bind.
        assertEquals(
            CaptureOutcome.IGNORED,
            m.captureKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F1, 59, 1, 2_100L, 2_100L).outcome
        )
        assertEquals(
            CaptureOutcome.IGNORED,
            m.captureKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F1, 59, 0, 2_100L, 2_100L).outcome
        )
        assertEquals(LearningPhase.CAPTURE, m.phase)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))

        // A fresh ACTION_DOWN exactly at the barrier is accepted.
        assertEquals(CaptureOutcome.BOUND, capture(m, KeyEvent.KEYCODE_F1, 59, at = 2_000L).outcome)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), m.draftBindingFor(LearningSlot.LEFT_TOP))

        // Editing phase ignores capture calls entirely.
        assertEquals(CaptureOutcome.IGNORED, capture(m, KeyEvent.KEYCODE_F2, 60, at = 2_200L).outcome)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), m.draftBindingFor(LearningSlot.LEFT_TOP))

        // A new capture gets a new barrier: a stale down is rejected, eventTime can prove freshness.
        begin(m, at = 3_000L)
        assertEquals(CaptureOutcome.IGNORED, capture(m, KeyEvent.KEYCODE_F2, 60, at = 2_999L).outcome)
        val viaEventTime = m.captureKey(
            action = KeyEvent.ACTION_DOWN,
            keyCode = KeyEvent.KEYCODE_F2,
            scanCode = 60,
            repeatCount = 0,
            downTime = 100L,
            eventTime = 3_000L
        )
        assertEquals(CaptureOutcome.BOUND, viaEventTime.outcome)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F2, 60), m.draftBindingFor(LearningSlot.LEFT_TOP))
    }

    // ---- Conflicts / default-owner warnings --------------------------------------------

    @Test fun conflictRebindClearsPreviousSlotAndWarnsAboutBorrowedPresetKey() {
        val cfg = kyocera()
        val m = modelOf(cfg)
        begin(m)
        // Bind F2 (RT's preset key) to LT.
        assertEquals(CaptureOutcome.BOUND, capture(m, KeyEvent.KEYCODE_F2, 60).outcome)
        assertEquals(KeyBinding(132, 60), m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertEquals(NoticeKind.BOUND, m.notice.kind)
        assertEquals(LearningSlot.RIGHT_TOP, m.notice.defaultOwnerSlot)
        assertTrue(m.notice.clearedSlots.isEmpty())

        // Continue to RT and bind the same key there.
        assertEquals(LearningAction.NEXT, m.activateSelected(beginAt + 50L))
        assertEquals(LearningSlot.RIGHT_TOP, m.slot)
        begin(m, at = beginAt + 100L)
        val r = capture(m, KeyEvent.KEYCODE_F2, 60, at = captureAt + 100L)
        assertEquals(CaptureOutcome.BOUND, r.outcome)
        assertEquals(NoticeKind.BOUND_REBOUND, m.notice.kind)
        assertEquals(listOf(LearningSlot.LEFT_TOP), m.notice.clearedSlots)
        assertTrue(m.notice.clearedSlots.contains(LearningSlot.LEFT_TOP))
        assertNotNull(r.clearedLogicalKeys)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_TOP), r.clearedLogicalKeys)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertEquals(KeyBinding(132, 60), m.draftBindingFor(LearningSlot.RIGHT_TOP))
        assertNull("current slot owns its template key; no extra warning", m.notice.defaultOwnerSlot)

        m.finishAndSave()
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(132, 60), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(132, 60))
        // LT's own preset key returns to the profile mapping.
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(131, 59))
    }

    @Test fun conflictByKeyCodeOrScanCodeAloneClearsTheOldSlot() {
        // Existing learned pair for LT. Learning only its keyCode on RT clears the whole old pair.
        val cfg = kyocera()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        val m = modelOf(cfg)
        assertEquals(LearningSlot.LEFT_TOP, m.slot)
        assertTrue(m.selectAction(LearningAction.NEXT))
        m.activateSelected(beginAt)
        assertEquals(LearningSlot.RIGHT_TOP, m.slot)
        begin(m, at = beginAt + 100L)
        val byKeyCode = capture(m, 200, 0, at = captureAt + 100L)
        assertEquals(CaptureOutcome.BOUND, byKeyCode.outcome)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_TOP), byKeyCode.clearedLogicalKeys)
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertEquals(KeyBinding(200, 0), m.draftBindingFor(LearningSlot.RIGHT_TOP))

        // Scan-code-only conflict.
        val cfg2 = kyocera()
        cfg2.learn(GarahoKey.SOFT_LEFT_BOTTOM, 210, 211)
        val m2 = modelOf(cfg2, start = GarahoKey.SOFT_RIGHT_BOTTOM)
        begin(m2)
        val byScan = capture(m2, 0, 211)
        assertEquals(CaptureOutcome.BOUND, byScan.outcome)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_BOTTOM), byScan.clearedLogicalKeys)
        assertNull(m2.draftBindingFor(LearningSlot.LEFT_BOTTOM))
        assertEquals(KeyBinding(0, 211), m2.draftBindingFor(LearningSlot.RIGHT_BOTTOM))
        assertEquals(NoticeKind.BOUND_REBOUND, m2.notice.kind)
    }

    @Test fun usingCurrentSlotsOwnPresetKeyDoesNotRaiseADefaultOwnerWarning() {
        val m = modelOf(kyocera())
        begin(m)
        assertEquals(CaptureOutcome.BOUND, capture(m, KeyEvent.KEYCODE_F1, 59).outcome)
        assertEquals(NoticeKind.BOUND, m.notice.kind)
        assertNull(m.notice.defaultOwnerSlot)
        assertTrue(m.notice.clearedSlots.isEmpty())
    }

    // ---- Dual softkey one-tap skip -----------------------------------------------------

    @Test fun dualLayoutArmsOneTapSkipForLbAndRbOnly() {
        val cfg = kyocera()
        val dual = modelOf(cfg, dual = true)
        assertEquals(LearningAction.LEARN, dual.selectedAction)
        dual.selectAction(LearningAction.NEXT)
        dual.activateSelected(beginAt)
        assertEquals(LearningSlot.RIGHT_TOP, dual.slot)
        assertEquals(LearningAction.LEARN, dual.selectedAction)
        dual.selectAction(LearningAction.NEXT)
        dual.activateSelected(beginAt + 10L)
        // Entering LB in dual layout preselects NEXT: one OK skips it.
        assertEquals(LearningSlot.LEFT_BOTTOM, dual.slot)
        assertEquals(LearningAction.NEXT, dual.selectedAction)
        assertEquals(LearningAction.NEXT, dual.activateSelected(beginAt + 20L))
        assertEquals(LearningSlot.RIGHT_BOTTOM, dual.slot)
        assertEquals(LearningAction.NEXT, dual.selectedAction)
        assertEquals(LearningAction.NEXT, dual.activateSelected(beginAt + 30L))
        // Clear is mandatory-looking (LEARN preselected) even in dual layout.
        assertEquals(LearningSlot.CLEAR, dual.slot)
        assertEquals(LearningAction.LEARN, dual.selectedAction)

        // Quad layout does not auto-arm skip for LB/RB.
        val quad = modelOf(kyocera(), dual = false)
        quad.selectAction(LearningAction.NEXT); quad.activateSelected(beginAt)
        quad.selectAction(LearningAction.NEXT); quad.activateSelected(beginAt + 10L)
        assertEquals(LearningSlot.LEFT_BOTTOM, quad.slot)
        assertEquals(LearningAction.LEARN, quad.selectedAction)
    }

    @Test fun dualSkipKeepsAnExistingLearnedBinding() {
        val cfg = kyocera()
        cfg.learn(GarahoKey.SOFT_LEFT_BOTTOM, 200, 201)
        val m = modelOf(cfg, dual = true)
        m.selectAction(LearningAction.NEXT); m.activateSelected(beginAt) // RT
        m.selectAction(LearningAction.NEXT); m.activateSelected(beginAt + 10L) // LB
        assertEquals(LearningAction.NEXT, m.selectedAction)
        assertEquals(LearningAction.NEXT, m.activateSelected(beginAt + 20L)) // one-tap skip
        assertEquals(LearningSlot.RIGHT_BOTTOM, m.slot)
        m.selectAction(LearningAction.NEXT); m.activateSelected(beginAt + 30L) // CLEAR
        m.finishAndSave()
        assertEquals(KeyBinding(200, 201), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
    }

    // ---- Clear slot / reset all / cancel ------------------------------------------------

    @Test fun clearCurrentSlotAndResetAllAreStagedUntilFinished() {
        val cfg = kyocera()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        cfg.learn(GarahoKey.SOFT_RIGHT_TOP, 202, 203)
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_DEL, 0)
        val m = modelOf(cfg)
        assertFalse(m.hasChanges)

        assertTrue(m.selectAction(LearningAction.CLEAR_SLOT))
        assertEquals(LearningAction.CLEAR_SLOT, m.activateSelected(beginAt))
        assertNull(m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertEquals(NoticeKind.CLEARED_SLOT, m.notice.kind)
        assertTrue(m.hasChanges)
        // Still staged only.
        assertEquals(KeyBinding(200, 201), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))

        assertTrue(m.selectAction(LearningAction.CLEAR_SLOT))
        assertEquals(LearningAction.CLEAR_SLOT, m.activateSelected(beginAt + 10L))
        assertEquals(NoticeKind.NOTHING_TO_CLEAR, m.notice.kind)

        m.finishAndSave()
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(202, 203), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(KeyBinding(67, 0), cfg.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))

        // RESET_ALL clears every learned pair in the draft; finish commits it.
        val cfg2 = kyocera()
        cfg2.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        cfg2.learn(GarahoKey.SOFT_RIGHT_TOP, 202, 203)
        val m2 = modelOf(cfg2)
        assertTrue(m2.selectAction(LearningAction.RESET_ALL))
        assertEquals(LearningAction.RESET_ALL, m2.activateSelected(beginAt))
        assertEquals(NoticeKind.RESET_DONE, m2.notice.kind)
        assertNull(m2.draftBindingFor(LearningSlot.LEFT_TOP))
        assertNull(m2.draftBindingFor(LearningSlot.RIGHT_TOP))
        assertTrue(m2.hasChanges)
        assertNotNull(cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        m2.finishAndSave()
        assertNull(cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertNull(cfg2.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(OemProfile.KYOCERA, cfg2.profile)
    }

    @Test fun cancelAndCloseDiscardsStagedChangesWithoutWritingKeyConfig() {
        val cfg = kyocera()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        val m = modelOf(cfg)
        begin(m)
        assertEquals(CaptureOutcome.BOUND, capture(m, KeyEvent.KEYCODE_F1, 59).outcome)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), m.draftBindingFor(LearningSlot.LEFT_TOP))
        assertTrue(m.hasChanges)

        m.cancelAndClose()
        assertTrue(m.isClosed)
        assertEquals(LearningResult.CANCELLED, m.result)
        assertFalse(m.hasChanges)
        assertEquals(KeyBinding(200, 201), m.draftBindingFor(LearningSlot.LEFT_TOP))
        // Original persisted binding is untouched.
        assertEquals(KeyBinding(200, 201), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(200, 201))
    }

    @Test fun cancelDuringCaptureAlsoDiscardsAndNeverWrites() {
        val cfg = kyocera()
        val m = modelOf(cfg)
        begin(m)
        m.cancelAndClose()
        assertEquals(LearningResult.CANCELLED, m.result)
        assertTrue(m.isClosed)
        assertTrue(cfg.learnedKeyCodes.isEmpty())
        assertTrue(cfg.learnedScanCodes.isEmpty())
    }
}
