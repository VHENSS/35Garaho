package zes.grh.core.input

import android.view.MotionEvent

/**
 * Android `MotionEvent` glue for [TouchpadDpadProcessor]. It contains **no policy**: it only
 * decides which action/source is relevant, extracts the axis values and hands them to the pure
 * processor. The full wiring guide lives in the `TouchpadDpad.kt` file header; the short version:
 *
 * ```
 * // Home.kt — before super, only while Home owns the input (no lock screen / no modal)
 * override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
 *     if (::board.isInitialized && lockScreen == null) {
 *         val scene = if (garaho.isGarahoDrawerOpen()) TouchpadScene.DRAWER else TouchpadScene.HOME
 *         if (touchpadDpad.config.allows(scene)) {
 *             val r = TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)
 *             if (r.step != null) routeTouchpadStep(r.step)   // see TouchpadDpad.kt header §4
 *             if (r.consumed) return true
 *         }
 *     }
 *     return super.dispatchGenericMotionEvent(event)
 * }
 *
 * override fun dispatchTrackballEvent(event: MotionEvent): Boolean {
 *     if (::board.isInitialized && lockScreen == null) {
 *         val scene = if (garaho.isGarahoDrawerOpen()) TouchpadScene.DRAWER else TouchpadScene.HOME
 *         if (touchpadDpad.config.allows(scene)) {
 *             val r = TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)
 *             if (r.step != null) routeTouchpadStep(r.step)
 *             if (r.consumed) return true
 *         }
 *     }
 *     return super.dispatchTrackballEvent(event)
 * }
 * ```
 *
 * ## What is handled
 *
 *  - **Generic motion** (`dispatchGenericMotionEvent` → `ACTION_SCROLL`): reads
 *    `MotionEvent.AXIS_HSCROLL` / `MotionEvent.AXIS_VSCROLL` and delegates to
 *    [TouchpadDpadProcessor.feedScroll], which negates Android's viewport-scroll sign convention
 *    into finger/pointer motion. `ACTION_UP` / `ACTION_CANCEL` / `ACTION_HOVER_EXIT` end the
 *    gesture. Other generic actions (hover moves, joystick axes, buttons) are left untouched.
 *  - **Trackball** (`dispatchTrackballEvent` → `ACTION_MOVE`): `MotionEvent.getX()/getY()` are
 *    the relative trackball deltas and are fed unchanged through
 *    [TouchpadDpadProcessor.feedTrackballDelta]. `ACTION_UP` / `ACTION_CANCEL` end the gesture.
 *  - **Sources**: only [TouchpadSource.accepts] sources are looked at (`SOURCE_TOUCHPAD`,
 *    `SOURCE_MOUSE`, `SOURCE_TRACKBALL` / trackball class, `SOURCE_DPAD`). A `SOURCE_TOUCHSCREEN`
 *    event — including ordinary finger touch and any combined source carrying the touchscreen
 *    bit — is returned as [Result.IGNORED] without touching processor state. This is what keeps
 *    normal touch gestures on touch-screen devices working exactly as before.
 *
 * ## What `consumed` means
 *
 * The returned [Result.consumed] tells the host to swallow the event (`return true`) so the
 * gesture is not also handled by the view hierarchy (e.g. the drawer list scrolling under a
 * drawer swipe). It is true for an allowed-source `ACTION_SCROLL` / trackball `ACTION_MOVE`
 * whenever the feature is enabled in the current scope — even if the event produced no step
 * (sub-threshold movement, cooldown, ambiguous diagonal). It is false for rejected sources
 * (touchscreen), for disabled config and for actions we do not handle. Only handle events when
 * [TouchpadDpadConfig.allows] the current [TouchpadScene].
 *
 * Scope note: both entry points only see events delivered to the Home window. [TouchpadScope.GLOBAL]
 * requires wiring the same two calls into `KeypadDialog` (a separate window) as well.
 */
object TouchpadMotionAdapter {
    /**
     * Result of handing one MotionEvent to the adapter.
     *
     * @property consumed host should return true from its dispatch override.
     * @property step the D-pad step emitted by this event, if any.
     */
    data class Result(
        val consumed: Boolean,
        val step: TouchpadStep? = null
    ) {
        companion object {
            /** Not ours: wrong source (e.g. touchscreen), disabled config or unhandled action. */
            val IGNORED = Result(consumed = false, step = null)
        }
    }

    /**
     * Handles one generic-motion event from `Home.dispatchGenericMotionEvent`.
     *
     * @param event the MotionEvent received by the host.
     * @param processor shared touchpad processor.
     * @return whether the host should consume the event and the optional emitted step.
     */
    fun onGenericMotion(event: MotionEvent, processor: TouchpadDpadProcessor): Result {
        val source = event.source
        if (!processor.config.enabled || !TouchpadSource.accepts(source)) return Result.IGNORED
        return when (event.actionMasked) {
            MotionEvent.ACTION_SCROLL -> Result(
                consumed = true,
                step = processor.feedScroll(
                    hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                    vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                    source = source,
                    eventTimeMs = event.eventTime
                )
            )
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            MotionEvent.ACTION_HOVER_EXIT -> {
                processor.onGestureEnd()
                Result.IGNORED
            }
            else -> Result.IGNORED
        }
    }

    /**
     * Handles one trackball event from `Home.dispatchTrackballEvent`.
     *
     * `MotionEvent.getX()/getY()` on a trackball ACTION_MOVE are relative deltas in screen
     * direction (`+x` right, `+y` down), which is exactly the convention of
     * [TouchpadDpadProcessor.feed]. Accepted sources: trackball (also the trackball class bit),
     * touchpad, mouse, D-pad. Touchscreen is rejected.
     *
     * @param event the MotionEvent received by the host.
     * @param processor shared touchpad processor.
     * @return whether the host should consume the event and the optional emitted step.
     */
    fun onTrackballEvent(event: MotionEvent, processor: TouchpadDpadProcessor): Result {
        val source = event.source
        if (!processor.config.enabled || !TouchpadSource.accepts(source)) return Result.IGNORED
        return when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> Result(
                consumed = true,
                step = processor.feedTrackballDelta(
                    dx = event.x,
                    dy = event.y,
                    source = source,
                    eventTimeMs = event.eventTime
                )
            )
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                processor.onGestureEnd()
                Result.IGNORED
            }
            else -> Result.IGNORED
        }
    }
}
