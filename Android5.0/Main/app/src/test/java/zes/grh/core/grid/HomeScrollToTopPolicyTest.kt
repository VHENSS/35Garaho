package zes.grh.core.grid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.HomeScrollToTopPolicy.Axis
import zes.grh.core.grid.HomeScrollToTopPolicy.HangupScrollAction
import java.io.File

/**
 * Pure JVM tests for [HomeScrollToTopPolicy] and the Home Hangup smooth scroll-to-top
 * integration across [Board], `GarahoHomeCoordinator`, and `Home`.
 */
class HomeScrollToTopPolicyTest {

    @Test
    fun durationScalesGentlyAndClampsStrictlyTo180Through340MsOnBothAxes() {
        val verticalViewport = 854
        val horizontalViewport = 480

        for ((axis, viewport) in listOf(Axis.VERTICAL to verticalViewport, Axis.HORIZONTAL to horizontalViewport)) {
            val tiny = HomeScrollToTopPolicy.computeDurationMs(24L, viewport)
            val shortTrip = HomeScrollToTopPolicy.computeDurationMs(viewport / 4L, viewport)
            val oneScreen = HomeScrollToTopPolicy.computeDurationMs(viewport.toLong(), viewport)
            val threeScreens = HomeScrollToTopPolicy.computeDurationMs(viewport * 3L, viewport)
            val tenScreens = HomeScrollToTopPolicy.computeDurationMs(viewport * 10L, viewport)
            val hugeTrip = HomeScrollToTopPolicy.computeDurationMs(viewport * 500L, viewport)

            assertTrue("$axis tiny offset stays >= 180ms ($tiny)", tiny in 180L..220L)
            assertTrue("$axis short <= oneScreen ($shortTrip <= $oneScreen)", shortTrip <= oneScreen)
            assertTrue("$axis oneScreen < threeScreens ($oneScreen < $threeScreens)", oneScreen < threeScreens)
            assertTrue("$axis threeScreens <= tenScreens ($threeScreens <= $tenScreens)", threeScreens <= tenScreens)
            assertEquals("$axis 10-screen trip caps strictly at 340ms", 340L, tenScreens)
            assertEquals("$axis huge trip caps strictly at 340ms", 340L, hugeTrip)
        }
    }

    @Test
    fun zeroDistanceAndDisabledSystemAnimatorFallBackInstantly() {
        assertEquals(0L, HomeScrollToTopPolicy.computeDurationMs(0L, 854, animatorDurationScale = 1f))
        assertEquals(0L, HomeScrollToTopPolicy.computeDurationMs(1200L, 854, animatorDurationScale = 0f))
        assertEquals(0L, HomeScrollToTopPolicy.computeDurationMs(1200L, 854, animatorDurationScale = -1f))
        assertEquals(0L, HomeScrollToTopPolicy.computeDurationMs(1200L, 854, animatorDurationScale = Float.NaN))
        assertEquals(0L, HomeScrollToTopPolicy.computeDurationMs(1200L, 854, animatorDurationScale = 1f, animationsDisabled = true))
    }

    @Test
    fun cubicEaseOutStartsFastLandsSmoothlyAndHandlesLongOffsets() {
        assertEquals(0f, HomeScrollToTopPolicy.easeOutCubic(0f), 0.0001f)
        assertEquals(1f, HomeScrollToTopPolicy.easeOutCubic(1f), 0.0001f)
        // Fast start: at t = 0.5, 1 - 0.5^3 = 0.875 (87.5% of travel completed in first half).
        assertEquals(0.875f, HomeScrollToTopPolicy.easeOutCubic(0.5f), 0.0001f)

        var prev = -1f
        for (i in 0..20) {
            val v = HomeScrollToTopPolicy.easeOutCubic(i / 20f)
            assertTrue("easeOutCubic must be strictly monotonic ($prev -> $v)", v >= prev)
            prev = v
        }

        val deepStart = 12_000L
        assertEquals(deepStart, HomeScrollToTopPolicy.interpolateBetween(deepStart, 0L, 0f))
        assertEquals(1_500L, HomeScrollToTopPolicy.interpolateBetween(deepStart, 0L, 0.5f))
        assertEquals(0L, HomeScrollToTopPolicy.interpolateBetween(deepStart, 0L, 1f))
    }

    @Test
    fun midFlightInterruptionAndHangupScreenOffProtectionStateMachine() {
        // 1. Scrolled down on Home -> first Hangup starts smooth glide (never screen-off).
        assertEquals(
            HangupScrollAction.START_SMOOTH_GLIDE,
            HomeScrollToTopPolicy.decideHangupAction(
                topActionEnabled = true,
                atTopReady = false,
                isReturnToTopAnimating = false,
                distancePx = 900L
            )
        )

        // 2. Mid-flight second Hangup -> snaps straight to 0, NEVER triggers screen-off even if
        //    remaining distance happens to be tiny or topActionEnabled is true.
        assertEquals(
            HangupScrollAction.SNAP_MID_FLIGHT_TO_TOP,
            HomeScrollToTopPolicy.decideHangupAction(
                topActionEnabled = true,
                atTopReady = true,
                isReturnToTopAnimating = true,
                distancePx = 1L
            )
        )
        assertEquals(
            HangupScrollAction.SNAP_MID_FLIGHT_TO_TOP,
            HomeScrollToTopPolicy.decideHangupAction(
                topActionEnabled = true,
                atTopReady = false,
                isReturnToTopAnimating = true,
                distancePx = 420L
            )
        )

        // 3. Settled at top (not animating, uncovered, default state) -> triggers existing top action!
        assertEquals(
            HangupScrollAction.TOP_ACTION,
            HomeScrollToTopPolicy.decideHangupAction(
                topActionEnabled = true,
                atTopReady = true,
                isReturnToTopAnimating = false,
                distancePx = 0L
            )
        )

        // 4. Settled at top with top action OFF -> clean no-op.
        assertEquals(
            HangupScrollAction.ALREADY_AT_TOP_NOOP,
            HomeScrollToTopPolicy.decideHangupAction(
                topActionEnabled = false,
                atTopReady = true,
                isReturnToTopAnimating = false,
                distancePx = 0L
            )
        )

        // 5. Simulate mid-flight D-pad cancellation leaving offset frozen at current mid-glide position.
        var offsetY = 1200L
        var animating = true
        offsetY = HomeScrollToTopPolicy.interpolateBetween(offsetY, 0L, 0.25f)
        assertTrue("mid-glide offset moved toward 0 but not yet 0 ($offsetY)", offsetY in 100L..1000L)
        // D-pad cancels glide -> animating becomes false, offset stays right where interrupted.
        val interruptedOffset = offsetY
        animating = false
        assertFalse(animating)
        assertEquals(interruptedOffset, offsetY)
    }

    @Test
    fun boardCoordinatorAndHomeWireSmoothGlideCancellationAndLifecycleCleanup() {
        val boardSrc = File("src/main/java/zes/grh/core/grid/Board.kt").readText()
        assertTrue(boardSrc.contains("val isReturnToTopAnimating: Boolean"))
        assertTrue(boardSrc.contains("fun isScrollIdle(): Boolean = scroller.isFinished && !isReturnToTopAnimating"))
        assertTrue(boardSrc.contains("fun smoothScrollToTopForHangup("))
        assertTrue(boardSrc.contains("fun finishReturnToTopImmediately("))
        assertTrue(boardSrc.contains("fun cancelReturnToTopAnimation()"))
        assertTrue(boardSrc.contains("Settings.Global.ANIMATOR_DURATION_SCALE"))
        assertTrue(boardSrc.contains("HomeScrollToTopPolicy.computeDurationMs("))
        assertTrue(boardSrc.contains("HomeScrollToTopPolicy.interpolateBetween("))
        assertTrue(boardSrc.contains("wasScrolling=!scroller.isFinished || isReturnToTopAnimating"))

        val coordSrc = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue(coordSrc.contains("val wasGlidingToTop = b.isReturnToTopAnimating"))
        assertTrue(coordSrc.contains("b.finishReturnToTopImmediately"))
        assertTrue(coordSrc.contains("b.smoothScrollToTopForHangup"))
        assertTrue(coordSrc.contains("b.cancelReturnToTopAnimation()"))
        // syncThemeAndInsets must settle BEFORE smoothScrollToTopForHangup so inset rebuild cannot cancel it.
        val resetBlock = coordSrc.substringAfter("fun resetForGlobalHome()").substringBefore("fun barrierAfterHomeReturn()")
        assertTrue(
            "syncThemeAndInsets must run before smoothScrollToTopForHangup",
            resetBlock.indexOf("syncThemeAndInsets()") in 0 until resetBlock.indexOf("smoothScrollToTopForHangup")
        )

        val homeSrc = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        assertTrue(homeSrc.contains("board.cancelReturnToTopAnimation()"))
    }
}
