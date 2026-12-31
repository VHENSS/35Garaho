package zes.grh.core.input

import zes.grh.core.keypad.GarahoKey
import java.util.Locale
import kotlin.math.abs

/**
 * Unihertz-style capacitive touchpad / optical pad / trackball → D-pad signal processor.
 *
 * This file is **pure JVM**: no Android imports, no Handler, no MotionEvent. The Android glue is
 * isolated in [TouchpadMotionAdapter] (MotionEvent extraction) and [TouchpadDpadSettings]
 * (SharedPreferences codec), so all of the policy below is directly unit-testable.
 *
 * ## Data flow
 *
 * ```
 * MotionEvent ACTION_SCROLL (AXIS_HSCROLL / AXIS_VSCROLL) ──┐
 * MotionEvent trackball ACTION_MOVE (relative x / y)      ──┼─> TouchpadMotionAdapter
 * raw (dx, dy) from other drivers / tests                 ──┘        │
 *                                                                     v
 *                     feedScroll() / feedTrackballDelta() / feed(dx, dy, source, eventTimeMs)
 *                                                                     │
 *                                                                     v
 *                                              TouchpadStep(direction, repeat)
 * ```
 *
 * ## Coordinate convention
 *
 * [TouchpadDpadProcessor.feed] takes **pointer / finger motion** deltas:
 * `+dx` = pointer moved right, `+dy` = pointer moved down. With the default configuration
 * (no inversion) moving right emits [TouchpadDirection.RIGHT], moving up (`dy < 0`) emits
 * [TouchpadDirection.UP], and so on.
 *
 * Android's `AXIS_HSCROLL` / `AXIS_VSCROLL` values describe **scrolling** (positive
 * `AXIS_VSCROLL` scrolls the viewport up, i.e. the finger moved up — see
 * `MotionEvent.AXIS_VSCROLL`), so [TouchpadDpadProcessor.feedScroll] negates both axes before
 * feeding the pointer convention above. Trackball `MotionEvent.getX()/getY()` are already
 * relative pointer deltas on screen coordinates and are fed unchanged.
 *
 * [TouchpadDpadConfig.invertVertical] and [TouchpadDpadConfig.invertHorizontal] independently
 * flip the emitted direction of one axis (e.g. the "natural scrolling" taste: finger up → DOWN,
 * finger right → LEFT). Inversion never changes the dominant-axis decision because it only
 * flips signs.
 *
 * ## Accumulator, dominant-axis lock and cooldown
 *
 *  - While unlocked, both axes accumulate their effective deltas. Once an accumulator reaches
 *    the step threshold (`stepThreshold × sensitivity.thresholdMultiplier`), the gesture is
 *    committed to the dominant axis only if that axis is at least [TouchpadDpadConfig.AXIS_LOCK_RATIO]
 *    (1.25×) larger than the other accumulator. Ambiguous diagonal motion keeps accumulating
 *    without emitting; a later bias settles the axis. A gesture that stays diagonal throughout
 *    therefore emits nothing (intentional dead-band against wrong-direction steps).
 *  - The locked axis survives until the gesture ends: [TouchpadDpadProcessor.onGestureEnd],
 *    [TouchpadDpadProcessor.reset], a gap **strictly greater** than
 *    [TouchpadDpadConfig.gestureTimeoutMs] or a backwards clock jump. Perpendicular motion is
 *    ignored while locked; motion on the locked axis may reverse direction.
 *  - A step consumes the full threshold. At most **one** step is emitted per [TouchpadDpadProcessor.feed]
 *    call. After a step no further step is emitted until [TouchpadDpadConfig.cooldownMs] have
 *    elapsed; movement arriving during cooldown is held (capped at one threshold) and fires on
 *    the first accepted input at/after the cooldown boundary. Stopping while a step is held
 *    does not auto-repeat.
 *  - [TouchpadStep.repeat] is the zero-based ordinal of the step inside the current gesture
 *    (0 = first step); a new gesture restarts it at 0. It increments for every step regardless
 *    of direction changes on the locked axis.
 *  - Timeout is lazy: it is evaluated on the next accepted [TouchpadDpadProcessor.feed] (and in
 *    [TouchpadDpadProcessor.expireIfIdle]). No timer/Handler is needed.
 *  - Default configuration is **disabled** ([TouchpadDpadConfig.enabled] = false) and
 *    [TouchpadDpadProcessor.feed] returns null while disabled (clearing any stale gesture on
 *    the first disabled call).
 *
 * ## Sources (strict allow-list, see [TouchpadSource])
 *
 * Accepted: `SOURCE_TOUCHPAD`, `SOURCE_MOUSE`, `SOURCE_TRACKBALL` (also any source with the
 * trackball class bit), `SOURCE_DPAD`. Rejected before any state change: `SOURCE_TOUCHSCREEN`
 * (ordinary touch — always, even if combined with another bit), stylus, keyboard, joystick,
 * `SOURCE_UNKNOWN`/0. A rejected event can never emit, accumulate, lock an axis, refresh the
 * gesture timeout or consume cooldown.
 *
 * ## Wiring it up (root integration; this module deliberately does not touch Home/Settings)
 *
 * 1. Keep one processor on the coordinator or Home (main thread):
 *
 *        private val touchpadDpad = TouchpadDpadProcessor(TouchpadDpadSettings.read(p))
 *        fun reloadTouchpadDpad() { touchpadDpad.config = TouchpadDpadSettings.read(p) }
 *
 * 2. Intercept in `Home.dispatchGenericMotionEvent` **before** `super`:
 *
 *        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
 *            if (::board.isInitialized && lockScreen == null) {
 *                val scene = if (garaho.isGarahoDrawerOpen()) TouchpadScene.DRAWER else TouchpadScene.HOME
 *                if (touchpadDpad.config.allows(scene)) {
 *                    val r = TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)
 *                    if (r.step != null) routeTouchpadStep(r.step)
 *                    if (r.consumed) return true
 *                }
 *            }
 *            return super.dispatchGenericMotionEvent(event)
 *        }
 *
 *    and in `Home.dispatchTrackballEvent` (again before `super`, with the same scope gate):
 *
 *        override fun dispatchTrackballEvent(event: MotionEvent): Boolean {
 *            if (::board.isInitialized && lockScreen == null) {
 *                val scene = if (garaho.isGarahoDrawerOpen()) TouchpadScene.DRAWER else TouchpadScene.HOME
 *                if (touchpadDpad.config.allows(scene)) {
 *                    val r = TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)
 *                    if (r.step != null) routeTouchpadStep(r.step)
 *                    if (r.consumed) return true
 *                }
 *            }
 *            return super.dispatchTrackballEvent(event)
 *        }
 *
 * 3. Scope: generic motion / trackball events reach the Home **window** only. Scope
 *    [TouchpadScope.HOME_ONLY] allows Home; [TouchpadScope.HOME_AND_DRAWER] also allows the
 *    in-window Garaho drawer; [TouchpadScope.GLOBAL] additionally allows Garaho dialogs, which
 *    are separate windows, so GLOBAL requires the same two overrides on `KeypadDialog` (or a
 *    shared host) once that wiring exists. Third-party apps are never intercepted
 *    ([TouchpadScene.OTHER] is always rejected). `Home.dispatchGenericMotionEvent` also sees
 *    the in-Home lock screen overlay; classify that as [TouchpadScene.GARAHO_DIALOG] (or skip
 *    when `lockScreen != null`, as in the snippets above) according to the desired scope.
 *
 * 4. Routing a step to the existing D-pad machinery: `step.direction.toGarahoKey()` yields
 *    `GarahoKey.DPAD_UP/DOWN/LEFT/RIGHT`. The natural reuse is `GarahoHomeCoordinator.onRepeatStep`,
 *    which already covers the drawer, keypad move/resize, live preview and selection focus.
 *    **Risk:** on the default Home state `onRepeatStep(key, repeatCount = 0)` runs the
 *    configurable quick action for DPAD_LEFT / DPAD_RIGHT (factory default MAIL / CAMERA). A
 *    touchpad step should normally move focus only, so either add a dedicated
 *    `GarahoHomeCoordinator.onTouchpadStep(step)` that mirrors `onRepeatStep` without the
 *    `repeatCount == 0` shortcut branch, or call `onRepeatStep(key, maxOf(1, step.repeat))`
 *    (repeatCount ≥ 1 skips that branch and reaches `board.handleDpadFocus(key)`).
 *
 * 5. Settings / Backup: persist with [TouchpadDpadSettings] (`read` / `write`, default OFF).
 *    The five keys are listed on [TouchpadDpadSettings.KEY_ENABLED] … `ALL_KEYS`; they are
 *    additive `input.touchpad.*` preferences and can be added to `BackupCatalog` as-is.
 *
 * Threading: not thread-safe. Call everything from the UI thread (as Home dispatch does).
 */

/** D-pad direction emitted for one touchpad/trackball step. */
enum class TouchpadDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT;

    /** Maps to the logical Garaho key understood by the coordinator / HardwareKeyController. */
    fun toGarahoKey(): GarahoKey = when (this) {
        UP -> GarahoKey.DPAD_UP
        DOWN -> GarahoKey.DPAD_DOWN
        LEFT -> GarahoKey.DPAD_LEFT
        RIGHT -> GarahoKey.DPAD_RIGHT
    }
}

/** Axis holding the dominant-axis lock for the running gesture. */
enum class TouchpadAxis {
    HORIZONTAL,
    VERTICAL
}

/**
 * Sensitivity presets: the effective step threshold is
 * `stepThreshold × thresholdMultiplier` (HIGH needs half the base travel, LOW twice the base
 * travel). Sensitivity changes only the distance threshold, not the cooldown.
 */
enum class TouchpadSensitivity(val thresholdMultiplier: Float) {
    LOW(2.0f),
    MEDIUM(1.0f),
    HIGH(0.5f);

    companion object {
        /** Parses a persisted wire value (`LOW`/`MEDIUM`/`HIGH`, or 0/1/2); unknown → MEDIUM. */
        fun fromWire(raw: String?): TouchpadSensitivity =
            when (raw?.trim()?.uppercase(Locale.ROOT)) {
                "LOW", "0" -> LOW
                "HIGH", "2" -> HIGH
                "MEDIUM", "1" -> MEDIUM
                else -> MEDIUM
            }
    }
}

/** Where the touchpad → D-pad conversion may run. */
enum class TouchpadScope {
    /** Only the default Home surface. */
    HOME_ONLY,

    /** Home plus the in-window Garaho app drawer. */
    HOME_AND_DRAWER,

    /** Every Garaho surface: Home, drawer and Garaho dialogs/editors (never third-party apps). */
    GLOBAL;

    /** True when this scope covers [scene]. [TouchpadScene.OTHER] is never covered. */
    fun allows(scene: TouchpadScene): Boolean = when (this) {
        HOME_ONLY -> scene == TouchpadScene.HOME
        HOME_AND_DRAWER -> scene == TouchpadScene.HOME || scene == TouchpadScene.DRAWER
        GLOBAL -> scene == TouchpadScene.HOME || scene == TouchpadScene.DRAWER ||
            scene == TouchpadScene.GARAHO_DIALOG
    }

    /**
     * Convenience for a host that only knows "drawer open?" and "Garaho dialog open?".
     * Outside Garaho use [TouchpadScene.OTHER] explicitly instead of this helper.
     */
    fun allows(drawerOpen: Boolean, garahoDialogOpen: Boolean): Boolean = allows(
        when {
            garahoDialogOpen -> TouchpadScene.GARAHO_DIALOG
            drawerOpen -> TouchpadScene.DRAWER
            else -> TouchpadScene.HOME
        }
    )

    companion object {
        /** Parses a persisted wire value; unknown → [HOME_ONLY]. */
        fun fromWire(raw: String?): TouchpadScope =
            when (raw?.trim()?.uppercase(Locale.ROOT)) {
                "HOME_AND_DRAWER", "HOME_DRAWER", "DRAWER", "1" -> HOME_AND_DRAWER
                "GLOBAL", "2" -> GLOBAL
                "HOME_ONLY", "HOME", "0" -> HOME_ONLY
                else -> HOME_ONLY
            }
    }
}

/** Garaho surface a motion event arrived on; used only for [TouchpadScope] gating. */
enum class TouchpadScene {
    HOME,
    DRAWER,
    GARAHO_DIALOG,

    /** Anything outside Garaho (third-party apps, system UI, …). Never allowed. */
    OTHER
}

/**
 * Pure source bit-masks mirrored from `android.view.InputDevice` so the policy stays JVM-only
 * and no API-33 `SOURCE_TOUCHPAD` symbol is needed at runtime on older devices.
 *
 * Values verified against Android 15 `android.jar`:
 * `SOURCE_TOUCHSCREEN=0x1002`, `SOURCE_MOUSE=0x2002`, `SOURCE_TRACKBALL=0x10004`,
 * `SOURCE_TOUCHPAD=0x100008`, `SOURCE_DPAD=0x201`, `SOURCE_CLASS_TRACKBALL=0x4`.
 */
object TouchpadSource {
    const val TOUCHSCREEN = 0x00001002
    const val MOUSE = 0x00002002
    const val TRACKBALL = 0x00010004
    const val TOUCHPAD = 0x00100008
    const val DPAD = 0x00000201

    const val CLASS_MASK = 0x000000ff
    const val CLASS_TRACKBALL = 0x00000004

    /** True for any event that carries the touchscreen bit (ordinary finger touch). */
    fun isTouchscreen(source: Int): Boolean = (source and TOUCHSCREEN) == TOUCHSCREEN

    /**
     * Strict allow-list for touchpad-like pointing devices. Touchscreen always wins: a source
     * that combines touchscreen with any allowed bit is rejected. Unknown, 0, stylus, keyboard
     * and joystick sources are rejected.
     */
    fun accepts(source: Int): Boolean {
        if (source == 0 || isTouchscreen(source)) return false
        if ((source and TOUCHPAD) == TOUCHPAD) return true
        if ((source and MOUSE) == MOUSE) return true
        if ((source and TRACKBALL) == TRACKBALL) return true
        if ((source and DPAD) == DPAD) return true
        if ((source and CLASS_MASK) == CLASS_TRACKBALL) return true
        return false
    }
}

/**
 * Tunables + user-facing settings for [TouchpadDpadProcessor].
 *
 * [enabled] defaults to **false** (opt-in). The first five properties are the persisted settings
 * ([TouchpadDpadSettings]); the remaining four are policy tuning constants that are not written
 * to prefs by the codec but may be overridden programmatically (e.g. after device testing).
 *
 * @property stepThreshold pointer-travel threshold for one step at MEDIUM sensitivity, in the
 *   same units as the fed deltas (Android scroll-axis units for [TouchpadDpadProcessor.feedScroll]).
 *   With the default of 1.0 one mouse-wheel notch (±1.0) is exactly one step.
 * @property axisLockRatio dominant-axis ratio (≥ 1.0) required before locking an axis.
 * @property cooldownMs minimum time between two emitted steps of the same gesture.
 * @property gestureTimeoutMs inactivity gap after which the next accepted input starts a new
 *   gesture (clears lock, accumulators, repeat ordinal and cooldown).
 */
data class TouchpadDpadConfig(
    val enabled: Boolean = false,
    val scope: TouchpadScope = TouchpadScope.HOME_ONLY,
    val sensitivity: TouchpadSensitivity = TouchpadSensitivity.MEDIUM,
    val invertVertical: Boolean = false,
    val invertHorizontal: Boolean = false,
    val stepThreshold: Float = DEFAULT_STEP_THRESHOLD,
    val axisLockRatio: Float = AXIS_LOCK_RATIO,
    val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    val gestureTimeoutMs: Long = DEFAULT_GESTURE_TIMEOUT_MS
) {
    init {
        require(stepThreshold.isFinite() && stepThreshold > 0f) {
            "stepThreshold must be finite and > 0, was $stepThreshold"
        }
        require(axisLockRatio.isFinite() && axisLockRatio >= 1f) {
            "axisLockRatio must be finite and >= 1.0, was $axisLockRatio"
        }
        require(cooldownMs >= 0L) { "cooldownMs must be >= 0, was $cooldownMs" }
        require(gestureTimeoutMs > 0L) { "gestureTimeoutMs must be > 0, was $gestureTimeoutMs" }
    }

    /** Effective step threshold after applying the sensitivity preset. */
    val effectiveStepThreshold: Float
        get() = stepThreshold * sensitivity.thresholdMultiplier

    /** True when the feature is enabled and [scene] is inside [scope]. */
    fun allows(scene: TouchpadScene): Boolean = enabled && scope.allows(scene)

    /** Convenience for hosts that track drawer / Garaho-dialog visibility as booleans. */
    fun allows(drawerOpen: Boolean, garahoDialogOpen: Boolean): Boolean =
        enabled && scope.allows(drawerOpen, garahoDialogOpen)

    companion object {
        /** Base distance for one step at MEDIUM sensitivity. */
        const val DEFAULT_STEP_THRESHOLD = 1.0f

        /** Dominant-axis lock ratio: the winning axis must be ≥ 1.25× the other accumulator. */
        const val AXIS_LOCK_RATIO = 1.25f
        const val DEFAULT_AXIS_LOCK_RATIO = AXIS_LOCK_RATIO

        /** Minimum interval between emitted steps in one gesture. */
        const val DEFAULT_COOLDOWN_MS = 90L

        /** Inactivity gap that ends the gesture (next accepted input starts a fresh one). */
        const val DEFAULT_GESTURE_TIMEOUT_MS = 200L
    }
}

/**
 * One discrete D-pad step emitted by [TouchpadDpadProcessor.feed] (never more than one per feed).
 *
 * @property direction direction to apply.
 * @property repeat zero-based ordinal of this step inside its gesture (0 = first step; resets
 *   on gesture end/timeout/reset). Passed through as `repeatCount` to the D-pad dispatcher.
 * @property source raw Android source bit-mask that produced the step (already allow-listed).
 * @property eventTimeMs caller-supplied event time the step was emitted at.
 */
data class TouchpadStep(
    val direction: TouchpadDirection,
    val repeat: Int = 0,
    val source: Int = TouchpadSource.TOUCHPAD,
    val eventTimeMs: Long = 0L
) {
    /** True for every step after the first one of a gesture. */
    val isRepeat: Boolean get() = repeat > 0

    /** Shortcut for `direction.toGarahoKey()`. */
    val key: GarahoKey get() = direction.toGarahoKey()
}

/** Immutable debug/test snapshot of the processor. */
data class TouchpadDpadState(
    val lockedAxis: TouchpadAxis? = null,
    val accumulatedX: Float = 0f,
    val accumulatedY: Float = 0f,
    val stepsInGesture: Int = 0,
    val lastStepAtMs: Long? = null,
    val lastEventTimeMs: Long? = null
) {
    val isGestureActive: Boolean get() = lastEventTimeMs != null
}

/**
 * Stateful, deterministic touchpad → D-pad processor. See the file header for the full policy.
 *
 * @param config initial configuration; default is disabled. Assigning [config] resets any
 *   in-flight gesture (safe place to apply a Settings change).
 * @param clock monotonic milliseconds used only when `eventTimeMs` is omitted. Pass
 *   `MotionEvent.eventTime` in production; tests pass explicit fake times.
 */
class TouchpadDpadProcessor(
    config: TouchpadDpadConfig = TouchpadDpadConfig(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    /** Current configuration. Any assignment discards in-flight gesture state. */
    var config: TouchpadDpadConfig = config
        set(value) {
            field = value
            reset()
        }

    private var accX: Float = 0f
    private var accY: Float = 0f
    private var axis: TouchpadAxis? = null
    private var stepOrdinal: Int = 0
    private var lastStepAt: Long? = null
    private var lastEventAt: Long? = null

    /** Read-only snapshot for tests / diagnostics. */
    val state: TouchpadDpadState
        get() = TouchpadDpadState(axis, accX, accY, stepOrdinal, lastStepAt, lastEventAt)

    /**
     * Feeds one pointer/finger motion delta in screen coordinates (`+dx` right, `+dy` down) and
     * returns the step it produced, or null.
     *
     * At most one step is returned per call. Events from a source for which
     * [TouchpadSource.accepts] is false (notably `SOURCE_TOUCHSCREEN`) are ignored before any
     * state is touched. Non-finite deltas and zero deltas are ignored without touching state.
     *
     * @param eventTimeMs monotonic event time (e.g. `MotionEvent.eventTime`), default [clock].
     */
    fun feed(dx: Float, dy: Float, source: Int, eventTimeMs: Long = clock()): TouchpadStep? {
        val cfg = config
        if (!cfg.enabled) {
            reset()
            return null
        }
        if (!TouchpadSource.accepts(source)) return null
        if (!dx.isFinite() || !dy.isFinite()) return null
        if (dx == 0f && dy == 0f) return null

        // Lazy timeout: clears lock/accumulators/repeat/cooldown if the gap is too long, so the
        // delta below starts a fresh gesture. No timer or Handler is required.
        expireIfIdle(eventTimeMs)
        lastEventAt = eventTimeMs

        val ex = if (cfg.invertHorizontal) -dx else dx
        val ey = if (cfg.invertVertical) -dy else dy
        val threshold = cfg.effectiveStepThreshold

        val locked = axis
        if (locked == null) {
            // Unlocked: both axes accumulate until one is clearly dominant AND over threshold.
            accX += ex
            accY += ey
            val ax = abs(accX)
            val ay = abs(accY)
            val xDominant = ax >= threshold && ax >= cfg.axisLockRatio * ay
            val yDominant = ay >= threshold && ay >= cfg.axisLockRatio * ax
            when {
                xDominant -> {
                    axis = TouchpadAxis.HORIZONTAL
                    accY = 0f
                }
                yDominant -> {
                    axis = TouchpadAxis.VERTICAL
                    accX = 0f
                }
                else -> return null
            }
        } else {
            // Locked: only the locked axis keeps accumulating; the other axis is ignored.
            if (locked == TouchpadAxis.HORIZONTAL) accX += ex else accY += ey
        }

        val currentAxis = axis ?: return null
        val raw = if (currentAxis == TouchpadAxis.HORIZONTAL) accX else accY
        // Cap at one threshold so a fast flick (or suppressed cooldown input) cannot bank
        // multiple steps; emitting consumes the whole threshold.
        val clamped = raw.coerceIn(-threshold, threshold)
        if (currentAxis == TouchpadAxis.HORIZONTAL) accX = clamped else accY = clamped
        if (abs(clamped) < threshold) return null

        val last = lastStepAt
        if (last != null && eventTimeMs - last < cfg.cooldownMs) return null

        val direction = when (currentAxis) {
            TouchpadAxis.HORIZONTAL -> if (clamped > 0f) TouchpadDirection.RIGHT else TouchpadDirection.LEFT
            TouchpadAxis.VERTICAL -> if (clamped > 0f) TouchpadDirection.DOWN else TouchpadDirection.UP
        }
        val step = TouchpadStep(direction, stepOrdinal, source, eventTimeMs)
        stepOrdinal += 1
        lastStepAt = eventTimeMs
        if (currentAxis == TouchpadAxis.HORIZONTAL) accX = 0f else accY = 0f
        return step
    }

    /**
     * Feeds raw `MotionEvent.AXIS_HSCROLL` / `AXIS_VSCROLL` values (source already extracted).
     *
     * Android's scroll axes describe viewport scroll (positive VSCROLL = viewport up = finger
     * up), so both are negated into the pointer convention of [feed]. `source` still goes
     * through the strict [TouchpadSource] filter.
     */
    fun feedScroll(
        hScroll: Float,
        vScroll: Float,
        source: Int,
        eventTimeMs: Long = clock()
    ): TouchpadStep? = feed(-hScroll, -vScroll, source, eventTimeMs)

    /**
     * Feeds relative trackball deltas (`MotionEvent.getX()/getY()` from `dispatchTrackballEvent`,
     * already screen-direction pointer motion: `+dx` right, `+dy` down).
     */
    fun feedTrackballDelta(
        dx: Float,
        dy: Float,
        source: Int,
        eventTimeMs: Long = clock()
    ): TouchpadStep? = feed(dx, dy, source, eventTimeMs)

    /**
     * Ends the current gesture: clears the axis lock, both accumulators, the repeat ordinal and
     * the cooldown, and forgets the last event time. The next accepted input starts at repeat 0.
     * The Android adapter calls this on ACTION_UP / ACTION_CANCEL / ACTION_HOVER_EXIT.
     */
    fun onGestureEnd() {
        reset()
    }

    /** Hard reset: identical to [onGestureEnd] (kept as the public reset entry point). */
    fun reset() {
        accX = 0f
        accY = 0f
        axis = null
        stepOrdinal = 0
        lastStepAt = null
        lastEventAt = null
    }

    /**
     * Lazy timeout: if the gesture has been idle for more than
     * [TouchpadDpadConfig.gestureTimeoutMs], clears all gesture state and returns true.
     * Called automatically at the start of every accepted [feed]; hosts may also call it from
     * an idle callback. A backwards clock jump is treated as an expired gesture.
     */
    fun expireIfIdle(nowMs: Long = clock()): Boolean {
        val last = lastEventAt ?: return false
        if (nowMs < last || nowMs - last > config.gestureTimeoutMs) {
            reset()
            return true
        }
        return false
    }
}
