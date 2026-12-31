package zes.grh.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import zes.grh.core.keypad.GarahoKey

/**
 * Pure-JVM coverage for the touchpad / optical-pad / trackball → D-pad signal processor:
 * opt-in defaults, strict source filtering (SOURCE_TOUCHSCREEN zero interference), accumulator
 * threshold, dominant-axis lock 1.25, independent inversion, sensitivity presets, cooldown,
 * continuous sliding, lazy timeout and resets.
 */
class TouchpadDpadProcessorTest {
    private val on = TouchpadDpadConfig(enabled = true)

    private fun proc(cfg: TouchpadDpadConfig = on) = TouchpadDpadProcessor(cfg)

    private fun TouchpadDpadProcessor.push(
        dx: Float,
        dy: Float,
        at: Long,
        source: Int = TouchpadSource.TOUCHPAD
    ): TouchpadStep? = feed(dx, dy, source, at)

    private fun directionOf(
        dx: Float,
        dy: Float,
        cfg: TouchpadDpadConfig = TouchpadDpadConfig(enabled = true)
    ): TouchpadDirection? =
        TouchpadDpadProcessor(cfg).feed(dx, dy, TouchpadSource.TOUCHPAD, 1_000L)?.direction

    private fun assertRejects(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // ---------------------------------------------------------------------------------------
    // Config defaults, validation, enable/disable
    // ---------------------------------------------------------------------------------------

    @Test fun defaultConfigIsOptInWithSafeDefaults() {
        val cfg = TouchpadDpadConfig()
        assertFalse("touchpad → D-pad must default OFF", cfg.enabled)
        assertEquals(TouchpadScope.HOME_ONLY, cfg.scope)
        assertEquals(TouchpadSensitivity.MEDIUM, cfg.sensitivity)
        assertFalse(cfg.invertVertical)
        assertFalse(cfg.invertHorizontal)
        assertEquals(1.0f, cfg.stepThreshold, 0f)
        assertEquals(1.25f, cfg.axisLockRatio, 0f)
        assertEquals(1.25f, TouchpadDpadConfig.AXIS_LOCK_RATIO, 0f)
        assertEquals(1.25f, TouchpadDpadConfig.DEFAULT_AXIS_LOCK_RATIO, 0f)
        assertEquals(90L, cfg.cooldownMs)
        assertEquals(200L, cfg.gestureTimeoutMs)
        assertEquals(1.0f, cfg.effectiveStepThreshold, 0f)
        assertFalse("disabled config must not allow any scene", cfg.allows(TouchpadScene.HOME))
        assertFalse(cfg.allows(drawerOpen = false, garahoDialogOpen = false))
        assertFalse(TouchpadDpadProcessor().feed(100f, 0f, TouchpadSource.TOUCHPAD, 1_000L) != null)
    }

    @Test fun disabledProcessorNeverEmitsAndStaysClean() {
        val p = TouchpadDpadProcessor()
        assertNull(p.push(100f, 0f, 1_000L))
        assertNull(p.push(0f, 100f, 1_001L))
        assertEquals(TouchpadDpadState(), p.state)
        assertFalse(p.state.isGestureActive)
    }

    @Test fun disablingMidGestureResetsAndReEnablingStartsFresh() {
        val p = proc()
        val first = p.push(1f, 0f, 1_000L)!!
        assertEquals(0, first.repeat)
        p.config = p.config.copy(enabled = false)
        assertEquals(TouchpadDpadState(), p.state)
        assertNull(p.push(1f, 0f, 1_001L))
        assertEquals(TouchpadDpadState(), p.state)

        p.config = p.config.copy(enabled = true)
        val again = p.push(1f, 0f, 1_002L)!!
        assertEquals(TouchpadDirection.RIGHT, again.direction)
        assertEquals("new gesture after re-enable starts at repeat 0", 0, again.repeat)
    }

    @Test fun assigningConfigResetsTheGestureAndItsCooldown() {
        val p = proc()
        p.push(1f, 0f, 1_000L)!!
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)

        p.config = p.config.copy(sensitivity = TouchpadSensitivity.HIGH)
        assertEquals(TouchpadDpadState(), p.state)

        val s = p.push(0f, 1f, 1_001L)!!
        assertEquals("fresh gesture may pick another axis immediately", TouchpadDirection.DOWN, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)
    }

    @Test fun invalidTuningValuesAreRejected() {
        assertRejects { TouchpadDpadConfig(stepThreshold = 0f) }
        assertRejects { TouchpadDpadConfig(stepThreshold = -1f) }
        assertRejects { TouchpadDpadConfig(stepThreshold = Float.NaN) }
        assertRejects { TouchpadDpadConfig(stepThreshold = Float.POSITIVE_INFINITY) }
        assertRejects { TouchpadDpadConfig(axisLockRatio = 0.99f) }
        assertRejects { TouchpadDpadConfig(axisLockRatio = Float.NaN) }
        assertRejects { TouchpadDpadConfig(cooldownMs = -1L) }
        assertRejects { TouchpadDpadConfig(gestureTimeoutMs = 0L) }
        // Boundary values that are legal and useful for tests / tuning.
        TouchpadDpadConfig(axisLockRatio = 1.0f, cooldownMs = 0L, gestureTimeoutMs = 1L)
    }

    // ---------------------------------------------------------------------------------------
    // Source filtering: touchpad / mouse / trackball / D-pad accepted, touchscreen inert
    // ---------------------------------------------------------------------------------------

    @Test fun sourceAllowListMatchesAndroidInputDeviceFlags() {
        assertTrue(TouchpadSource.accepts(TouchpadSource.TOUCHPAD))
        assertTrue(TouchpadSource.accepts(TouchpadSource.MOUSE))
        assertTrue(TouchpadSource.accepts(TouchpadSource.TRACKBALL))
        assertTrue(TouchpadSource.accepts(TouchpadSource.DPAD))
        assertTrue("touchpad + pointer class bit", TouchpadSource.accepts(TouchpadSource.TOUCHPAD or 0x2))
        assertTrue("DPAD + keyboard bit", TouchpadSource.accepts(TouchpadSource.DPAD or 0x101))
        assertTrue("bare SOURCE_CLASS_TRACKBALL class bit", TouchpadSource.accepts(0x4))

        assertTrue(TouchpadSource.isTouchscreen(TouchpadSource.TOUCHSCREEN))
        assertFalse(TouchpadSource.isTouchscreen(TouchpadSource.TOUCHPAD))
        assertFalse(TouchpadSource.isTouchscreen(TouchpadSource.MOUSE))

        assertFalse(TouchpadSource.accepts(0))
        assertFalse(TouchpadSource.accepts(TouchpadSource.TOUCHSCREEN))
        assertFalse("touchscreen bit always wins", TouchpadSource.accepts(TouchpadSource.TOUCHSCREEN or TouchpadSource.TOUCHPAD))
        assertFalse("touchscreen + mouse must stay rejected", TouchpadSource.accepts(TouchpadSource.TOUCHSCREEN or TouchpadSource.MOUSE))
        assertFalse("touchscreen + trackball must stay rejected", TouchpadSource.accepts(TouchpadSource.TOUCHSCREEN or TouchpadSource.TRACKBALL))
        assertFalse(TouchpadSource.accepts(0x101)) // SOURCE_KEYBOARD
        assertFalse(TouchpadSource.accepts(0x401)) // SOURCE_GAMEPAD
        assertFalse(TouchpadSource.accepts(0x4002)) // SOURCE_STYLUS
        assertFalse(TouchpadSource.accepts(0x2)) // bare pointer class without a device type
        assertFalse(TouchpadSource.accepts(0x1000010)) // SOURCE_JOYSTICK-like
    }

    @Test fun everyAllowedSourceCanEmitAndEchoesItsSource() {
        val sources = listOf(
            TouchpadSource.TOUCHPAD,
            TouchpadSource.MOUSE,
            TouchpadSource.TRACKBALL,
            TouchpadSource.DPAD,
            TouchpadSource.TOUCHPAD or 0x2
        )
        for (source in sources) {
            val p = proc()
            val s = p.push(1f, 0f, 1_000L, source)
            assertNotNull("source $source must be accepted", s)
            assertEquals(TouchpadDirection.RIGHT, s!!.direction)
            assertEquals(source, s.source)
            assertEquals(1_000L, s.eventTimeMs)
        }
    }

    @Test fun touchscreenFeedIsCompletelyInert() {
        val p = proc()
        assertNull(p.push(100f, 0f, 1_000L, TouchpadSource.TOUCHSCREEN))
        assertNull(p.push(0f, 100f, 1_001L, TouchpadSource.TOUCHSCREEN or TouchpadSource.TOUCHPAD))
        assertNull(p.push(100f, 100f, 1_002L, TouchpadSource.TOUCHSCREEN or TouchpadSource.MOUSE))
        assertEquals(TouchpadDpadState(), p.state)
        assertFalse(p.state.isGestureActive)
    }

    @Test fun touchscreenDoesNotPolluteAccumulatorOrLockAxis() {
        val p = proc()
        assertNull(p.push(0.75f, 0f, 1_000L))
        assertNull(p.push(0f, 50f, 1_020L, TouchpadSource.TOUCHSCREEN))
        assertNull(p.push(50f, 0f, 1_021L, TouchpadSource.TOUCHSCREEN))
        assertEquals(0.75f, p.state.accumulatedX, 0f)
        assertEquals(0f, p.state.accumulatedY, 0f)
        assertNull(p.state.lockedAxis)
        assertEquals(1_000L, p.state.lastEventTimeMs)

        val s = p.push(0.25f, 0f, 1_030L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(0, s.repeat)
    }

    @Test fun touchscreenDoesNotConsumeCooldown() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_030L)!!.repeat)
        // Touchscreen noise inside the cooldown window must not move lastStepAt.
        assertNull(p.push(1f, 0f, 1_050L, TouchpadSource.TOUCHSCREEN))
        assertNull(p.push(1f, 0f, 1_060L))
        assertEquals(1f, p.state.accumulatedX, 0f) // held at threshold, still cooling down
        val s = p.push(1f, 0f, 1_120L)!!
        assertEquals("cooldown measured from the emitted step at 1030", 1, s.repeat)
    }

    @Test fun touchscreenDoesNotRefreshTheGestureTimeout() {
        val q = proc()
        assertNull(q.push(0.5f, 0f, 2_000L))
        assertNull(q.push(50f, 0f, 2_100L, TouchpadSource.TOUCHSCREEN))
        // Gap from the last ACCEPTED touchpad event is 201 ms > 200 ms: new gesture. If the
        // touchscreen event had refreshed the timeout, 0.5 + 0.5 would emit RIGHT here.
        assertNull(q.push(0.5f, 0f, 2_201L))
        assertEquals(0.5f, q.state.accumulatedX, 0f)
        assertNull(q.state.lockedAxis)
    }

    // ---------------------------------------------------------------------------------------
    // Accumulator and directions
    // ---------------------------------------------------------------------------------------

    @Test fun subThresholdDeltasAccumulateAcrossFeedsAndEmitExactlyAtThreshold() {
        val p = proc()
        assertNull(p.push(0.25f, 0f, 1_000L))
        assertNull(p.push(0.25f, 0f, 1_010L))
        assertNull(p.push(0.25f, 0f, 1_020L))
        assertEquals(0.75f, p.state.accumulatedX, 0f)
        assertNull("no axis is locked before a step is committed", p.state.lockedAxis)

        val s = p.push(0.25f, 0f, 1_030L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(1_030L, s.eventTimeMs)
        assertEquals(TouchpadSource.TOUCHPAD, s.source)
        assertEquals("emitting consumes the threshold", 0f, p.state.accumulatedX, 0f)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    @Test fun belowThresholdDoesNotEmit() {
        val p = proc()
        assertNull(p.push(0.75f, 0f, 1_000L))
        assertNull(p.push(0.24f, 0f, 1_100L))
        assertEquals(0.99f, p.state.accumulatedX, 0.0001f)
        assertNull(p.state.lockedAxis)
        assertEquals(0, p.state.stepsInGesture)
    }

    @Test fun verticalSubThresholdMovementAccumulatesToo() {
        val up = proc()
        assertNull(up.push(0f, -0.25f, 1_000L))
        assertNull(up.push(0f, -0.25f, 1_010L))
        assertNull(up.push(0f, -0.25f, 1_020L))
        val s = up.push(0f, -0.25f, 1_030L)!!
        assertEquals(TouchpadDirection.UP, s.direction)
        assertEquals(TouchpadAxis.VERTICAL, up.state.lockedAxis)

        val down = proc()
        assertNull(down.push(0f, 0.5f, 1_000L))
        val d = down.push(0f, 0.5f, 1_010L)!!
        assertEquals(TouchpadDirection.DOWN, d.direction)
    }

    @Test fun emitsAllFourDirectionsFromPointerSigns() {
        assertEquals(TouchpadDirection.RIGHT, directionOf(1f, 0f))
        assertEquals(TouchpadDirection.LEFT, directionOf(-1f, 0f))
        assertEquals(TouchpadDirection.UP, directionOf(0f, -1f))
        assertEquals(TouchpadDirection.DOWN, directionOf(0f, 1f))
    }

    @Test fun directionMapsToGarahoDpadKeys() {
        assertEquals(GarahoKey.DPAD_UP, TouchpadDirection.UP.toGarahoKey())
        assertEquals(GarahoKey.DPAD_DOWN, TouchpadDirection.DOWN.toGarahoKey())
        assertEquals(GarahoKey.DPAD_LEFT, TouchpadDirection.LEFT.toGarahoKey())
        assertEquals(GarahoKey.DPAD_RIGHT, TouchpadDirection.RIGHT.toGarahoKey())

        val p = proc()
        val step = p.push(1f, 0f, 1_000L)!!
        assertEquals(GarahoKey.DPAD_RIGHT, step.key)
        assertFalse(step.isRepeat)
    }

    @Test fun zeroAndNonFiniteDeltasAreIgnoredWithoutTouchingState() {
        val p = proc()
        p.push(0.5f, 0f, 1_000L)
        val before = p.state
        assertNull(p.push(0f, 0f, 1_100L))
        assertNull(p.push(Float.NaN, 0f, 1_100L))
        assertNull(p.push(0f, Float.NaN, 1_100L))
        assertNull(p.push(Float.POSITIVE_INFINITY, 0f, 1_100L))
        assertNull(p.push(Float.NEGATIVE_INFINITY, 0f, 1_100L))
        assertEquals("ignored inputs must not refresh lastEventTimeMs", before, p.state)

        val s = p.push(0.5f, 0f, 1_100L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
    }

    @Test fun stepConsumesThresholdAndLeavesNoResidual() {
        val p = proc()
        p.push(1f, 0f, 1_000L)!!
        assertEquals(0f, p.state.accumulatedX, 0f)
        assertNull(p.push(0.5f, 0f, 1_100L))
        assertEquals(0.5f, p.state.accumulatedX, 0f)
        val s = p.push(0.5f, 0f, 1_200L)!!
        assertEquals(1, s.repeat)
        assertEquals(TouchpadDirection.RIGHT, s.direction)
    }

    @Test fun singleHugeDeltaEmitsExactlyOneStepAndCannotBankExtraSteps() {
        val p = proc()
        val s = p.push(100f, 0f, 1_000L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(0f, p.state.accumulatedX, 0f)

        // Sub-threshold + held-at-threshold during cooldown must not queue multiple steps.
        assertNull(p.push(0.5f, 0f, 1_050L))
        assertNull(p.push(0.5f, 0f, 1_060L))
        assertEquals(1f, p.state.accumulatedX, 0f)
        assertNull("zero delta never emits a held step", p.push(0f, 0f, 1_080L))

        val s2 = p.push(1f, 0f, 1_090L)!!
        assertEquals(1, s2.repeat)
        assertEquals(TouchpadDirection.RIGHT, s2.direction)
        assertEquals(0f, p.state.accumulatedX, 0f)
    }

    // ---------------------------------------------------------------------------------------
    // Dominant-axis lock (1.25 ratio)
    // ---------------------------------------------------------------------------------------

    @Test fun exact125RatioLocksTheDominantAxis() {
        val p = proc()
        val s = p.push(1.25f, 1.0f, 1_000L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    @Test fun ratioJustBelow125StaysUnlockedAndWaitsForABias() {
        val below = proc()
        assertNull(below.push(1.24f, 1.0f, 1_000L))
        assertNull(below.state.lockedAxis)
        assertEquals(1.24f, below.state.accumulatedX, 0f)
        assertEquals(1.0f, below.state.accumulatedY, 0f)

        // 1.125 / 1.0 = 1.125 (ambiguous), then +0.125 → 1.25 / 1.0 = 1.25 unlocks the step.
        val bias = proc()
        assertNull(bias.push(1.125f, 1.0f, 1_000L))
        assertNull(bias.state.lockedAxis)
        assertEquals(1.125f, bias.state.accumulatedX, 0f)
        assertEquals(1.0f, bias.state.accumulatedY, 0f)

        val s = bias.push(0.125f, 0f, 1_010L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(TouchpadAxis.HORIZONTAL, bias.state.lockedAxis)
        assertEquals(0f, bias.state.accumulatedX, 0f)
        assertEquals("perpendicular accumulator is discarded on lock", 0f, bias.state.accumulatedY, 0f)
    }

    @Test fun horizontalLockIgnoresPerpendicularMovementUntilGestureEnds() {
        val p = proc()
        val s = p.push(1.25f, 1.0f, 1_000L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)

        assertNull("huge vertical delta ignored while horizontal", p.push(0f, 5f, 1_100L))
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
        assertEquals(0f, p.state.accumulatedY, 0f)

        val s2 = p.push(1f, 0f, 1_200L)!!
        assertEquals(TouchpadDirection.RIGHT, s2.direction)
        assertEquals(1, s2.repeat)

        p.onGestureEnd()
        val s3 = p.push(0f, 1f, 1_300L)!!
        assertEquals(TouchpadDirection.DOWN, s3.direction)
        assertEquals("gesture end resets the repeat ordinal", 0, s3.repeat)
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)
    }

    @Test fun verticalLockIgnoresHorizontalMovementAndAllowsReversalOnLockedAxis() {
        val p = proc()
        val s = p.push(1.0f, 1.25f, 1_000L)!!
        assertEquals(TouchpadDirection.DOWN, s.direction)
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)

        assertNull(p.push(5f, 0f, 1_100L))
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)
        assertEquals(0f, p.state.accumulatedX, 0f)

        val s2 = p.push(0f, -1f, 1_200L)!!
        assertEquals("reversing on the locked axis emits the opposite direction", TouchpadDirection.UP, s2.direction)
        assertEquals(1, s2.repeat)
    }

    @Test fun lockedAxisReversalsKeepIncrementingTheGestureRepeatOrdinal() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        val left = p.push(-1f, 0f, 1_100L)!!
        assertEquals(TouchpadDirection.LEFT, left.direction)
        assertEquals(1, left.repeat)
        val right = p.push(1f, 0f, 1_200L)!!
        assertEquals(TouchpadDirection.RIGHT, right.direction)
        assertEquals(2, right.repeat)
    }

    @Test fun pureDiagonalMotionNeverEmits() {
        val p = proc()
        for (i in 0 until 10) {
            assertNull(p.push(0.5f, 0.5f, 1_000L + i * 16L))
        }
        assertEquals(5f, p.state.accumulatedX, 0.01f)
        assertEquals(5f, p.state.accumulatedY, 0.01f)
        assertNull(p.state.lockedAxis)
        assertEquals(0, p.state.stepsInGesture)

        // Enough bias afterwards finally commits the axis and emits one step.
        val s = p.push(2.5f, 0f, 1_160L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    @Test fun opposingMovementWhileUnlockedCancelsInsteadOfLocking() {
        val p = proc()
        assertNull(p.push(0.5f, 0f, 1_000L))
        assertNull(p.push(-0.5f, 0f, 1_010L))
        assertEquals(0f, p.state.accumulatedX, 0f)
        assertEquals(0f, p.state.accumulatedY, 0f)
        assertNull(p.state.lockedAxis)
    }

    @Test fun timeoutClearsTheAxisLockAndStartsANewGesture() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)

        val s = p.push(0f, 1f, 1_201L)!!
        assertEquals("gap 201 > timeout 200 → new gesture, axis may change", TouchpadDirection.DOWN, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)
    }

    @Test fun timeoutBoundaryIsInclusiveAndDoesNotResetTheGesture() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        // Gap exactly 200 ms is still the same gesture: horizontal stays locked, vertical ignored.
        assertNull(p.push(0f, 1f, 1_200L))
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
        val s = p.push(1f, 0f, 1_201L)!!
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(1, s.repeat)
    }

    @Test fun backwardsClockJumpStartsANewGesture() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        val s = p.push(1f, 0f, 900L)!!
        assertEquals(0, s.repeat)
        assertEquals(900L, s.eventTimeMs)
    }

    @Test fun expireIfIdleIsStrictlyGreaterThanTimeoutAndReturnsWhetherItCleared() {
        val p = proc()
        assertFalse("no gesture → nothing to expire", p.expireIfIdle(9_999L))
        p.push(1f, 0f, 1_000L)!!
        assertFalse(p.expireIfIdle(1_200L))
        assertTrue(p.state.isGestureActive)
        assertTrue(p.expireIfIdle(1_201L))
        assertFalse(p.state.isGestureActive)
        assertNull(p.state.lockedAxis)
        assertEquals(0, p.state.stepsInGesture)
        assertNull(p.state.lastStepAtMs)
        assertFalse(p.expireIfIdle(5_000L))
    }

    // ---------------------------------------------------------------------------------------
    // Gesture end / reset
    // ---------------------------------------------------------------------------------------

    @Test fun gestureEndClearsLockAccumulatorsRepeatAndCooldown() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)

        p.onGestureEnd()
        assertEquals(TouchpadDpadState(), p.state)

        // No cooldown carries over, another axis can be locked immediately, repeat restarts.
        val s = p.push(0f, 1f, 1_001L)!!
        assertEquals(TouchpadDirection.DOWN, s.direction)
        assertEquals(0, s.repeat)
        assertEquals(TouchpadAxis.VERTICAL, p.state.lockedAxis)
    }

    @Test fun resetIsEquivalentToGestureEndAndDropsSubThresholdAccumulation() {
        val p = proc()
        p.push(0.5f, 0f, 1_000L)
        p.reset()
        assertEquals(TouchpadDpadState(), p.state)
        assertFalse(p.state.isGestureActive)
        assertNull("accumulation does not survive reset", p.push(0.5f, 0f, 1_001L))

        p.push(1f, 0f, 1_100L)
        p.reset()
        val s = p.push(1f, 0f, 1_101L)!!
        assertEquals(0, s.repeat)
        assertEquals(TouchpadDirection.RIGHT, s.direction)
    }

    @Test fun repeatOrdinalCountsStepsInsideOneGesture() {
        val p = proc()
        val repeats = (0..2).map { i -> p.push(1f, 0f, 1_000L + i * 100L)!!.repeat }
        assertEquals(listOf(0, 1, 2), repeats)
        assertEquals(3, p.state.stepsInGesture)
        assertEquals(1_200L, p.state.lastStepAtMs)
    }

    // ---------------------------------------------------------------------------------------
    // Cooldown
    // ---------------------------------------------------------------------------------------

    @Test fun cooldownSuppressesStepsInsideTheWindowAndAllowsTheExactBoundary() {
        val p = proc() // cooldown 90 ms
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        assertNull(p.push(1f, 0f, 1_050L)) // 50 ms < 90
        assertNull(p.push(1f, 0f, 1_089L)) // 89 ms < 90
        assertEquals(1f, p.state.accumulatedX, 0f) // clamped while held
        val s = p.push(1f, 0f, 1_090L)!! // exactly 90 ms → emit
        assertEquals(1, s.repeat)
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(0f, p.state.accumulatedX, 0f)
    }

    @Test fun afterHeldStepFiresImmediateMoreInputIsSuppressedAgain() {
        val p = proc()
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        assertNull(p.push(1f, 0f, 1_050L))
        assertEquals(1, p.push(1f, 0f, 1_090L)!!.repeat)
        assertNull(p.push(1f, 0f, 1_090L)) // same timestamp → cooldown 0 < 90
        assertEquals(1f, p.state.accumulatedX, 0f)
        assertEquals(2, p.push(1f, 0f, 1_180L)!!.repeat)
    }

    @Test fun zeroCooldownAllowsBackToBackSteps() {
        val p = proc(on.copy(cooldownMs = 0L))
        assertEquals(0, p.push(1f, 0f, 1_000L)!!.repeat)
        assertEquals(1, p.push(1f, 0f, 1_000L)!!.repeat)
        assertEquals(2, p.push(1f, 0f, 1_000L)!!.repeat)
    }

    @Test fun fastContinuousSlideEmitsCooldownSpacedRepeats() {
        val p = proc() // threshold 1.0, cooldown 90, timeout 200
        val steps = (0 until 41).mapNotNull { i -> p.push(0.25f, 0f, i * 20L) }
        assertEquals(
            listOf(60L, 160L, 260L, 360L, 460L, 560L, 660L, 760L),
            steps.map { it.eventTimeMs }
        )
        assertEquals((0..7).toList(), steps.map { it.repeat })
        assertTrue(steps.all { it.direction == TouchpadDirection.RIGHT })
        steps.zipWithNext().forEach { (a, b) ->
            assertTrue("step spacing ${b.eventTimeMs - a.eventTimeMs} must be >= cooldown", b.eventTimeMs - a.eventTimeMs >= 90L)
        }
        assertEquals(8, p.state.stepsInGesture)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    @Test fun slowContinuousSlideProducesRepeatStepsWithoutLosingTheGesture() {
        val p = proc()
        val steps = (0 until 17).mapNotNull { i -> p.push(0.25f, 0f, i * 50L) }
        assertEquals(listOf(150L, 350L, 550L, 750L), steps.map { it.eventTimeMs })
        assertEquals(listOf(0, 1, 2, 3), steps.map { it.repeat })
        assertTrue(steps.all { it.direction == TouchpadDirection.RIGHT })
    }

    // ---------------------------------------------------------------------------------------
    // Inversion (independent vertical / horizontal)
    // ---------------------------------------------------------------------------------------

    @Test fun verticalInversionFlipsOnlyVerticalDirections() {
        val v = TouchpadDpadConfig(enabled = true, invertVertical = true)
        assertEquals(TouchpadDirection.DOWN, directionOf(0f, -1f, v)) // natural: finger up → DOWN
        assertEquals(TouchpadDirection.UP, directionOf(0f, 1f, v))
        assertEquals(TouchpadDirection.RIGHT, directionOf(1f, 0f, v))
        assertEquals(TouchpadDirection.LEFT, directionOf(-1f, 0f, v))
    }

    @Test fun horizontalInversionFlipsOnlyHorizontalDirections() {
        val h = TouchpadDpadConfig(enabled = true, invertHorizontal = true)
        assertEquals(TouchpadDirection.LEFT, directionOf(1f, 0f, h)) // natural: finger right → LEFT
        assertEquals(TouchpadDirection.RIGHT, directionOf(-1f, 0f, h))
        assertEquals(TouchpadDirection.UP, directionOf(0f, -1f, h))
        assertEquals(TouchpadDirection.DOWN, directionOf(0f, 1f, h))
    }

    @Test fun bothInversionsFlipBothAxesIndependently() {
        val both = TouchpadDpadConfig(enabled = true, invertVertical = true, invertHorizontal = true)
        assertEquals(TouchpadDirection.LEFT, directionOf(1f, 0f, both))
        assertEquals(TouchpadDirection.RIGHT, directionOf(-1f, 0f, both))
        assertEquals(TouchpadDirection.DOWN, directionOf(0f, -1f, both))
        assertEquals(TouchpadDirection.UP, directionOf(0f, 1f, both))
    }

    @Test fun inversionDoesNotChangeDominantAxisDecision() {
        val p = proc(on.copy(invertVertical = true, invertHorizontal = true))
        val s = p.push(1.25f, 1.0f, 1_000L)!!
        assertEquals(TouchpadDirection.LEFT, s.direction)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    // ---------------------------------------------------------------------------------------
    // Sensitivity
    // ---------------------------------------------------------------------------------------

    @Test fun sensitivityPresetsScaleTheStepThreshold() {
        assertEquals(2.0f, TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.LOW).effectiveStepThreshold, 0f)
        assertEquals(1.0f, TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.MEDIUM).effectiveStepThreshold, 0f)
        assertEquals(0.5f, TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.HIGH).effectiveStepThreshold, 0f)

        val high = proc(TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.HIGH))
        val hs = high.push(0.5f, 0f, 1_000L)!!
        assertEquals(TouchpadDirection.RIGHT, hs.direction)

        val medium = proc(TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.MEDIUM))
        assertNull(medium.push(0.5f, 0f, 1_000L))
        assertEquals(0.5f, medium.state.accumulatedX, 0f)
        assertNotNull(medium.push(0.5f, 0f, 1_010L))

        val low = proc(TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.LOW))
        assertNull(low.push(1f, 0f, 1_000L))
        assertNull(low.push(0.5f, 0f, 1_010L)) // 1.5 < 2.0
        assertEquals(1.5f, low.state.accumulatedX, 0f)
        val ls = low.push(0.5f, 0f, 1_020L)!! // 2.0 → emit
        assertEquals(TouchpadDirection.RIGHT, ls.direction)
    }

    @Test fun sensitivityOnlyScalesDistanceNotTheAxisRatio() {
        val p = proc(TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.HIGH))
        val s = p.push(0.625f, 0.5f, 1_000L)!! // exactly 1.25 ratio, just above HIGH threshold 0.5
        assertEquals(TouchpadDirection.RIGHT, s.direction)
        assertEquals(TouchpadAxis.HORIZONTAL, p.state.lockedAxis)
    }

    @Test fun highSensitivityStillHonoursCooldown() {
        val p = proc(TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.HIGH))
        assertEquals(0, p.push(0.5f, 0f, 1_000L)!!.repeat)
        assertNull(p.push(0.5f, 0f, 1_050L))
        assertEquals(1, p.push(0.5f, 0f, 1_090L)!!.repeat)
    }

    // ---------------------------------------------------------------------------------------
    // Scroll-axis / trackball normalization helpers
    // ---------------------------------------------------------------------------------------

    @Test fun feedScrollNegatesAndroidViewportScrollIntoPointerDirection() {
        // Android scroll-axis convention: +AXIS_VSCROLL scrolls viewport up = finger moved up.
        assertEquals(TouchpadDirection.RIGHT, proc().feedScroll(-1f, 0f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)
        assertEquals(TouchpadDirection.LEFT, proc().feedScroll(1f, 0f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)
        assertEquals(TouchpadDirection.UP, proc().feedScroll(0f, 1f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)
        assertEquals(TouchpadDirection.DOWN, proc().feedScroll(0f, -1f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)
    }

    @Test fun feedScrollRespectsInversionAndSourceFilter() {
        val natural = TouchpadDpadConfig(enabled = true, invertVertical = true)
        assertEquals(TouchpadDirection.DOWN, proc(natural).feedScroll(0f, 1f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)

        val naturalH = TouchpadDpadConfig(enabled = true, invertHorizontal = true)
        assertEquals(TouchpadDirection.LEFT, proc(naturalH).feedScroll(-1f, 0f, TouchpadSource.TOUCHPAD, 1_000L)!!.direction)

        val p = proc()
        assertNull(p.feedScroll(1f, 1f, TouchpadSource.TOUCHSCREEN, 1_000L))
        assertEquals(TouchpadDpadState(), p.state)
        assertNull(p.feedScroll(Float.NaN, 0f, TouchpadSource.TOUCHPAD, 1_000L))
        assertEquals(TouchpadDpadState(), p.state)
    }

    @Test fun feedTrackballDeltaUsesRelativeDeltasDirectlyAndFiltersSources() {
        assertEquals(TouchpadDirection.RIGHT, proc().feedTrackballDelta(1f, 0f, TouchpadSource.TRACKBALL, 1_000L)!!.direction)
        assertEquals(TouchpadDirection.UP, proc().feedTrackballDelta(0f, -1f, TouchpadSource.TRACKBALL, 1_000L)!!.direction)

        val naturalH = TouchpadDpadConfig(enabled = true, invertHorizontal = true)
        assertEquals(TouchpadDirection.LEFT, proc(naturalH).feedTrackballDelta(1f, 0f, TouchpadSource.TRACKBALL, 1_000L)!!.direction)

        val p = proc()
        assertNull(p.feedTrackballDelta(1f, 0f, TouchpadSource.TOUCHSCREEN, 1_000L))
        assertNull(p.feedTrackballDelta(0f, 0f, TouchpadSource.TRACKBALL, 1_000L))
        assertEquals(TouchpadDpadState(), p.state)
    }

    // ---------------------------------------------------------------------------------------
    // Scope gating
    // ---------------------------------------------------------------------------------------

    @Test fun scopePolicyCoversOnlyTheConfiguredGarahoSurfaces() {
        for (scope in TouchpadScope.values()) {
            assertFalse("$scope must never claim third-party apps", scope.allows(TouchpadScene.OTHER))
        }

        assertTrue(TouchpadScope.HOME_ONLY.allows(TouchpadScene.HOME))
        assertFalse(TouchpadScope.HOME_ONLY.allows(TouchpadScene.DRAWER))
        assertFalse(TouchpadScope.HOME_ONLY.allows(TouchpadScene.GARAHO_DIALOG))

        assertTrue(TouchpadScope.HOME_AND_DRAWER.allows(TouchpadScene.HOME))
        assertTrue(TouchpadScope.HOME_AND_DRAWER.allows(TouchpadScene.DRAWER))
        assertFalse(TouchpadScope.HOME_AND_DRAWER.allows(TouchpadScene.GARAHO_DIALOG))

        assertTrue(TouchpadScope.GLOBAL.allows(TouchpadScene.HOME))
        assertTrue(TouchpadScope.GLOBAL.allows(TouchpadScene.DRAWER))
        assertTrue(TouchpadScope.GLOBAL.allows(TouchpadScene.GARAHO_DIALOG))
    }

    @Test fun scopeBooleanHelperMatchesTheSceneResolver() {
        assertTrue(TouchpadScope.HOME_ONLY.allows(drawerOpen = false, garahoDialogOpen = false))
        assertFalse(TouchpadScope.HOME_ONLY.allows(drawerOpen = true, garahoDialogOpen = false))
        assertFalse(TouchpadScope.HOME_ONLY.allows(drawerOpen = false, garahoDialogOpen = true))

        assertTrue(TouchpadScope.HOME_AND_DRAWER.allows(drawerOpen = true, garahoDialogOpen = false))
        assertFalse(TouchpadScope.HOME_AND_DRAWER.allows(drawerOpen = false, garahoDialogOpen = true))

        assertTrue(TouchpadScope.GLOBAL.allows(drawerOpen = true, garahoDialogOpen = false))
        assertTrue(TouchpadScope.GLOBAL.allows(drawerOpen = false, garahoDialogOpen = true))
        assertTrue(TouchpadScope.GLOBAL.allows(drawerOpen = false, garahoDialogOpen = false))
    }

    @Test fun configAllowsRequiresEnabledAndMatchingScope() {
        val offGlobal = TouchpadDpadConfig(enabled = false, scope = TouchpadScope.GLOBAL)
        assertFalse(offGlobal.allows(TouchpadScene.HOME))
        assertFalse(offGlobal.allows(drawerOpen = false, garahoDialogOpen = false))

        val onDrawer = TouchpadDpadConfig(enabled = true, scope = TouchpadScope.HOME_AND_DRAWER)
        assertTrue(onDrawer.allows(TouchpadScene.HOME))
        assertTrue(onDrawer.allows(TouchpadScene.DRAWER))
        assertFalse(onDrawer.allows(TouchpadScene.GARAHO_DIALOG))
        assertFalse(onDrawer.allows(TouchpadScene.OTHER))

        val onGlobal = TouchpadDpadConfig(enabled = true, scope = TouchpadScope.GLOBAL)
        assertTrue(onGlobal.allows(TouchpadScene.GARAHO_DIALOG))
        assertTrue(onGlobal.allows(drawerOpen = true, garahoDialogOpen = false))
        assertTrue(onGlobal.allows(drawerOpen = false, garahoDialogOpen = true))
        assertFalse(onGlobal.allows(TouchpadScene.OTHER))
    }
}
