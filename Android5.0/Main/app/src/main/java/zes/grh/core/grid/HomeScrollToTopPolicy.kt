package zes.grh.core.grid

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Pure-JVM motion & interaction policy for the Home Hangup smooth scroll-to-top glide.
 *
 * Design guarantees:
 *  - Axis-aware: works identically for vertical infinite scroll (`scrollY -> 0`) and
 *    horizontal infinite scroll (`scrollX -> 0`, `无限向右`), using `Long` offsets so
 *    arbitrarily deep multi-screen distances never overflow `Int`.
 *  - Snappy, capped timing: scales gently with scroll distance in screen multiples and
 *    clamps strictly to `[180ms, 340ms]` so even 10+ screens never drag.
 *  - Fast-start, zero-overshoot deceleration: Cubic Ease-Out `1 - (1 - t)^3`.
 *  - Accessibility / zero-distance fallback: returns `0ms` (instant completion) whenever
 *    distance is `<= 0`, `animatorDurationScale <= 0f`, or app animations are disabled.
 *  - Safe Hangup / interruption state machine:
 *    - Mid-flight D-pad / touch / modal open cancels cleanly at current offset.
 *    - Mid-flight second Hangup snaps immediately to `0` and NEVER triggers screen-off.
 *    - Settled-at-top Hangup continues to invoke the configured top-state action cleanly.
 */
internal object HomeScrollToTopPolicy {
    const val MIN_DURATION_MS: Long = 180L
    const val MAX_DURATION_MS: Long = 340L
    const val SETTLED_EPSILON_PX: Long = 2L
    private const val MAX_RAMP_SCREENS: Float = 4.0f

    enum class Axis { VERTICAL, HORIZONTAL }

    enum class HangupScrollAction {
        /** Home is already settled at top/start and uncovered: run configured top action (e.g. lock/screen-off). */
        TOP_ACTION,
        /** Home is scrolled away from top and not yet gliding: launch smooth glide to `0`. */
        START_SMOOTH_GLIDE,
        /** Smooth return-to-top glide is already in flight: snap straight to `0`, never lock/screen-off. */
        SNAP_MID_FLIGHT_TO_TOP,
        /** Already at `0` (and either top action is OFF or a transient mode was just exited): no scroll needed. */
        ALREADY_AT_TOP_NOOP
    }

    /**
     * Computes the scroll-to-top animation duration in milliseconds.
     *
     * Returns `0L` (instant jump) when distance is `<= 0`, `animationsDisabled` is true, or
     * system `Settings.Global.ANIMATOR_DURATION_SCALE <= 0f`. Otherwise returns a value
     * strictly within `[MIN_DURATION_MS, MAX_DURATION_MS]` (`180..340 ms`).
     */
    fun computeDurationMs(
        distancePx: Long,
        viewportExtentPx: Int,
        animatorDurationScale: Float = 1f,
        animationsDisabled: Boolean = false
    ): Long {
        val dist = abs(distancePx)
        if (dist <= 0L || animationsDisabled || !animatorDurationScale.isFinite() || animatorDurationScale <= 0f) {
            return 0L
        }
        val extent = viewportExtentPx.coerceAtLeast(1).toFloat()
        val screens = (dist.toFloat() / extent).coerceAtLeast(0f)
        val normalized = (screens / MAX_RAMP_SCREENS).coerceIn(0f, 1f)
        // Sub-linear ramp: short offsets stay nimble (~190-220ms), deep scrolls cap crisply at 340ms.
        val curve = sqrt(normalized.toDouble())
        val raw = MIN_DURATION_MS + ((MAX_DURATION_MS - MIN_DURATION_MS) * curve).roundToLong()
        return raw.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
    }

    /** Cubic Ease-Out: fast start (`slope = 3` at `t = 0`), smooth landing (`slope = 0` at `t = 1`). */
    fun easeOutCubic(rawFraction: Float): Float {
        val t = rawFraction.coerceIn(0f, 1f)
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    /** Interpolates a 1D scroll offset from [startOffset] to [targetOffset] with Cubic Ease-Out. */
    fun interpolateBetween(startOffset: Long, targetOffset: Long, rawFraction: Float): Long {
        if (rawFraction <= 0f) return startOffset
        if (rawFraction >= 1f) return targetOffset
        val eased = easeOutCubic(rawFraction).toDouble()
        val delta = targetOffset - startOffset
        return startOffset + (delta * eased).roundToLong()
    }

    /**
     * Pure Hangup decision helper combining top-ready snapshot, mid-flight glide flag, and distance.
     *
     * Guarantees:
     *  - While `isReturnToTopAnimating == true`, Hangup ALWAYS returns [HangupScrollAction.SNAP_MID_FLIGHT_TO_TOP]
     *    and can NEVER return [HangupScrollAction.TOP_ACTION] (screen-off/lock).
     *  - Only when settled at top (`atTopReady == true` and `!isReturnToTopAnimating` and
     *    `distancePx <= SETTLED_EPSILON_PX`) does an enabled top action return [HangupScrollAction.TOP_ACTION].
     */
    fun decideHangupAction(
        topActionEnabled: Boolean,
        atTopReady: Boolean,
        isReturnToTopAnimating: Boolean,
        distancePx: Long
    ): HangupScrollAction {
        if (isReturnToTopAnimating) return HangupScrollAction.SNAP_MID_FLIGHT_TO_TOP
        val dist = abs(distancePx)
        if (topActionEnabled && atTopReady && dist <= SETTLED_EPSILON_PX) {
            return HangupScrollAction.TOP_ACTION
        }
        return if (dist > 0L) HangupScrollAction.START_SMOOTH_GLIDE else HangupScrollAction.ALREADY_AT_TOP_NOOP
    }
}
