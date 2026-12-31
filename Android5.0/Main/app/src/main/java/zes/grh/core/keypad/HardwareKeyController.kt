package zes.grh.core.keypad

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import zes.grh.core.input.DeviceInputLayer

/**
 * Hardware physical-key state machine with strict anti-bleedthrough guarantees:
 * 1. One physical press triggers at most ONE logical outcome (short, long, or double).
 * 2. Once a long-press fires, releasing the key NEVER fires a short-press.
 * 3. Calling [barrier] on any screen/dialog/menu transition, app resume, flip-open, or unlock
 *    invalidates every currently held key until a fresh ACTION_DOWN arrives.
 * 4. Double-press detection is strictly context-gated via [doublePressKeys] so Home/Drawer/Settings
 *    NEVER pay double-press latency on single OK presses.
 * 5. Includes contact-bounce debouncing, accelerating D-pad repeat, two-layer (* / #) shortcut groups,
 *    and a raw event observer for the live Key Tester.
 */
class HardwareKeyController(
    val config: KeyConfig,
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
    private val scheduler: KeyScheduler = MainHandlerScheduler()
) {
    interface KeyScheduler {
        fun postDelayed(delayMs: Long, task: Runnable)
        fun cancel(task: Runnable)
    }

    class MainHandlerScheduler : KeyScheduler {
        private val handler = Handler(Looper.getMainLooper())
        override fun postDelayed(delayMs: Long, task: Runnable) { handler.postDelayed(task, delayMs) }
        override fun cancel(task: Runnable) { handler.removeCallbacks(task) }
    }

    /** Live diagnostic snapshot delivered to the Key Tester screen. */
    data class KeySnapshot(
        val keyCode: Int,
        val scanCode: Int,
        val keyName: String,
        val logicalKey: GarahoKey,
        val isDown: Boolean,
        val heldMs: Long,
        val repeatCount: Int,
        val longFired: Boolean,
        val boundAction: String
    )

    interface Listener {
        /** Fires immediately on D-pad step (both initial down and repeat ticks) when repeatable. */
        fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = false
        /** Fires on short press (on ACTION_UP for non-repeatable keys, or after double-press window if enabled). */
        fun onShortPress(key: GarahoKey): Boolean = false
        /** Fires once when held >= longPressMs; matching ACTION_UP is then suppressed. */
        fun onLongPress(key: GarahoKey): Boolean = false
        /** Optional notification when a long-pressed key is physically released (never fires onShortPress). */
        fun onLongRelease(key: GarahoKey) {}
        /** Fires only when double-press is explicitly enabled for this key in the active context. */
        fun onDoublePress(key: GarahoKey): Boolean = false
        /** Fires when two-layer mode changes (0=IDLE, 1=Group1 *, 2=Group2 #). */
        fun onTwoLayerChanged(group: Int) {}
        /** Fires when a digit 0..9 is pressed inside Two-Layer Group 1 or Group 2. */
        fun onTwoLayerDigit(group: Int, digit: Int): Boolean = false
    }

    private class KeyState(val keyCode: Int, val scanCode: Int, val logical: GarahoKey) {
        var downTime: Long = 0L
        var isDown: Boolean = false
        var longFired: Boolean = false
        var invalidated: Boolean = false
        var repeatCount: Int = 0
        var longTask: Runnable? = null
        var repeatTask: Runnable? = null
    }

    private val states = linkedMapOf<Int, KeyState>()
    private val freshDownKeys = hashSetOf<Int>()
    private val longPressConsumedKeys = hashSetOf<Int>()
    /** Logical override chosen on ACTION_DOWN so the matching ACTION_UP uses the same mapping. */
    private val deviceLogicalByKeyCode = hashMapOf<Int, GarahoKey>()
    private val lastDownAt = linkedMapOf<Int, Long>()
    private val lastUpAt = linkedMapOf<Int, Long>()
    private var barrierAtMs: Long = clock()
    private var pendingDoubleKey: GarahoKey? = null
    private var pendingDoubleTask: Runnable? = null

    /** Current two-layer group: 0 = idle, 1 = '*' long-press group, 2 = '#' long-press group. */
    var twoLayerGroup: Int = 0
        private set
    private var twoLayerTimeoutTask: Runnable? = null

    /** Context gates updated by the active screen. */
    var listener: Listener? = null
    /**
     * Optional non-GARAHO device input layer (softkey substitutes, remaps, TAB cycling,
     * Backspace→Back, Alt/Sym + IJKL/WASD dpad, optional single-key navigation).
     * `null` — the default — keeps the legacy dispatch byte-for-byte unchanged.
     */
    var deviceInput: DeviceInputLayer? = null
    var twoLayerEnabled: Boolean = false
    var repeatableKeys: Set<GarahoKey> = setOf(
        GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT
    )
    // Standalone F1/F2/F3 shortcut actions were retired (the enum values remain for physical
    // custom-key resolution only), so they are intentionally absent from longPressableKeys.
    var longPressableKeys: Set<GarahoKey> = setOf(
        GarahoKey.OK, GarahoKey.BACK, GarahoKey.STAR, GarahoKey.POUND,
        GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM,
        GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM
    )
    /** Strictly empty on Home/Drawer/Settings so OK has zero delay; non-empty only in Editor/LockScreen. */
    var doublePressKeys: Set<GarahoKey> = emptySet()

    /** Optional observer for the live Key Tester or interactive key learning. */
    var keyObserver: ((KeySnapshot) -> Unit)? = null

    /**
     * Transition barrier: call on every screen/dialog/menu open or close, app resume, flip-open,
     * or unlock. Marks all currently held keys as invalidated and clears [freshDownKeys] so their
     * residual auto-repeats and ACTION_UP events are unconditionally consumed and NEVER bleed into
     * the new screen or menu.
     */
    fun barrier() {
        barrierAtMs = clock()
        cancelPendingDouble()
        exitTwoLayer(notify = true)
        freshDownKeys.clear()
        deviceLogicalByKeyCode.clear()
        for ((id, st) in states) {
            cancelTimers(st)
            if (st.isDown) {
                st.invalidated = true
                st.longFired = true
                longPressConsumedKeys.add(id)
            }
        }
    }

    fun exitTwoLayer(notify: Boolean = true) {
        twoLayerTimeoutTask?.let { scheduler.cancel(it) }
        twoLayerTimeoutTask = null
        if (twoLayerGroup != 0) {
            twoLayerGroup = 0
            if (notify) listener?.onTwoLayerChanged(0)
        }
    }

    private fun enterTwoLayer(group: Int) {
        exitTwoLayer(notify = false)
        twoLayerGroup = group
        val timeout = Runnable {
            twoLayerTimeoutTask = null
            if (twoLayerGroup != 0) {
                twoLayerGroup = 0
                listener?.onTwoLayerChanged(0)
            }
        }
        twoLayerTimeoutTask = timeout
        scheduler.postDelayed(config.twoLayerTimeoutMs.toLong(), timeout)
        listener?.onTwoLayerChanged(group)
    }

    private fun cancelTimers(st: KeyState) {
        st.longTask?.let { scheduler.cancel(it) }
        st.longTask = null
        st.repeatTask?.let { scheduler.cancel(it) }
        st.repeatTask = null
    }

    private fun cancelPendingDouble() {
        pendingDoubleTask?.let { scheduler.cancel(it) }
        pendingDoubleTask = null
        pendingDoubleKey = null
    }

    fun dispatch(event: KeyEvent): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        return dispatchWithMeta(
            action = action,
            keyCode = event.keyCode,
            metaState = event.metaState,
            scanCode = event.scanCode,
            systemRepeatCount = event.repeatCount,
            keyName = KeyEvent.keyCodeToString(event.keyCode),
            eventDownTime = event.downTime
        )
    }

    /**
     * KeyEvent-free dispatch entry (also used by the pure-JVM device-input tests).
     * Applies the optional [deviceInput] layer first; when it yields a logical key the normal
     * anti-bleedthrough state machine processes that logical key under the ORIGINAL keyCode id,
     * so DOWN/UP pairing, long-press, debounce and barriers stay intact.
     */
    internal fun dispatchWithMeta(
        action: Int,
        keyCode: Int,
        metaState: Int,
        scanCode: Int = 0,
        systemRepeatCount: Int = 0,
        keyName: String = "KEY_$keyCode",
        eventDownTime: Long = 0L
    ): Boolean {
        val layer = deviceInput
        if (layer != null) {
            val mapped = if (action == KeyEvent.ACTION_UP) {
                deviceLogicalByKeyCode.remove(keyCode)
            } else {
                layer.map(keyCode, metaState, scanCode)?.also { deviceLogicalByKeyCode[keyCode] = it }
            }
            // Recorded long-press bindings are resolved on the fresh DOWN and carried into the
            // long-press timer; they never fire on a short press or release.
            val longMapped = if (action == KeyEvent.ACTION_DOWN) {
                layer.mapLongPress(keyCode, metaState, scanCode)
            } else null
            if (mapped != null || longMapped != null) {
                return handleKey(
                    action = action,
                    keyCode = keyCode,
                    scanCode = scanCode,
                    systemRepeatCount = systemRepeatCount,
                    keyName = keyName,
                    eventDownTime = eventDownTime,
                    logicalOverride = mapped,
                    longLogicalOverride = longMapped
                )
            }
        }
        return handleKey(
            action = action,
            keyCode = keyCode,
            scanCode = scanCode,
            systemRepeatCount = systemRepeatCount,
            keyName = keyName,
            eventDownTime = eventDownTime
        )
    }

    /** Core pure-JVM entry point for both Android KeyEvents and unit tests. */
    fun handleKey(
        action: Int,
        keyCode: Int,
        scanCode: Int = 0,
        systemRepeatCount: Int = 0,
        keyName: String = "KEY_$keyCode",
        eventDownTime: Long = 0L,
        logicalOverride: GarahoKey? = null,
        longLogicalOverride: GarahoKey? = null
    ): Boolean {
        val now = clock()
        val logical = logicalOverride ?: config.resolveKey(keyCode, scanCode)
        val recordedLong = longLogicalOverride
        val id = if (keyCode > 0) keyCode else -scanCode
        if (id == 0) return false

        val bound = config.actionForKey(logical, false)

        if (action == KeyEvent.ACTION_DOWN) {
            // Strict fresh-press gate: reject stale key holds originating before this screen's barrier
            // (including OEM InputDispatchers that resend ACTION_DOWN across window focus transfer).
            if (eventDownTime > 0L && eventDownTime < barrierAtMs) {
                longPressConsumedKeys.add(id)
                return logical != GarahoKey.UNKNOWN || keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            }

            val existing = states[id]
            // Eat ALL system auto-repeats (repeatCount > 0) AND duplicate downs.
            // Critically: if a newly opened Dialog receives repeatCount > 0 from a key held BEFORE
            // it opened (id !in freshDownKeys), consume (return true) and NEVER mark it as fresh!
            if (systemRepeatCount > 0 || (existing != null && existing.isDown)) {
                val held = if (existing != null) (now - existing.downTime).coerceAtLeast(0L) else 0L
                emitSnapshot(keyCode, scanCode, keyName, logical, true, held, existing?.repeatCount ?: systemRepeatCount, existing?.longFired ?: false, bound)
                if (id !in freshDownKeys) {
                    longPressConsumedKeys.add(id)
                    return logical != GarahoKey.UNKNOWN || keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                }
                return existing != null && (existing.invalidated || logical != GarahoKey.UNKNOWN)
            }

            // Debounce contact bounce (both down-down and release-down chatter)
            val prevDown = lastDownAt[id]
            val prevUp = lastUpAt[id]
            if (config.debounceMs > 0 &&
                ((prevDown != null && now - prevDown < config.debounceMs) ||
                 (prevUp != null && now - prevUp < config.debounceMs))
            ) {
                return true
            }
            lastDownAt[id] = now

            // Genuine fresh ACTION_DOWN (repeatCount == 0, after barrier)
            freshDownKeys.add(id)
            longPressConsumedKeys.remove(id)
            val st = KeyState(keyCode, scanCode, logical).apply {
                downTime = now
                isDown = true
            }
            states[id] = st
            emitSnapshot(keyCode, scanCode, keyName, logical, true, 0L, 0, false, bound)

            // A recorded long-press binding may be the only meaning of this key (e.g. Ctrl+A → OK
            // with no short mapping): keep it in the state machine so the hold timer can fire.
            if (logical == GarahoKey.UNKNOWN && recordedLong == null) return false

            // Active Two-Layer shortcut capture
            if (twoLayerGroup != 0) {
                if (logical == GarahoKey.BACK) {
                    st.invalidated = true
                    freshDownKeys.remove(id)
                    exitTwoLayer(notify = true)
                    return true
                }
                if (logical.isDigit) {
                    val g = twoLayerGroup
                    val d = logical.digitValue
                    st.invalidated = true
                    freshDownKeys.remove(id)
                    exitTwoLayer(notify = true)
                    return listener?.onTwoLayerDigit(g, d) ?: true
                }
                // Any other key cancels two-layer cleanly and proceeds normally.
                exitTwoLayer(notify = true)
            }

            // Schedule long-press if allowed in current context (or two-layer trigger for * / #).
            // A recorded long-press binding is a target in its own right: after the hold
            // threshold it replaces the legacy long-press target and never triggers two-layer.
            val allowLong = (logical in longPressableKeys) ||
                (twoLayerEnabled && (logical == GarahoKey.STAR || logical == GarahoKey.POUND)) ||
                recordedLong != null
            fun scheduleLongPress() {
                if (!allowLong || st.longTask != null) return
                val lt = Runnable {
                    st.longTask = null
                    if (!st.isDown || st.invalidated) return@Runnable
                    st.longFired = true
                    freshDownKeys.remove(id)
                    longPressConsumedKeys.add(id)
                    cancelTimers(st)
                    cancelPendingDouble()
                    val target = recordedLong ?: logical
                    emitSnapshot(keyCode, scanCode, keyName, target, true, clock() - st.downTime, st.repeatCount, true, config.actionForKey(target, true))
                    if (recordedLong == null && twoLayerEnabled && (logical == GarahoKey.STAR || logical == GarahoKey.POUND)) {
                        enterTwoLayer(if (logical == GarahoKey.STAR) 1 else 2)
                    } else {
                        listener?.onLongPress(target)
                    }
                }
                st.longTask = lt
                scheduler.postDelayed(config.longPressMs.toLong(), lt)
            }
            // A recorded long-press binding must still fire when the short logical is a
            // repeatable D-pad (single-key navigation): schedule the hold timer up front.
            if (recordedLong != null) scheduleLongPress()

            // Repeatable keys (e.g., D-pad): step immediately on DOWN, then schedule calibrated repeat.
            if (logical in repeatableKeys) {
                val handled = listener?.onRepeatStep(logical, 0) ?: false
                if (handled) {
                    scheduleRepeat(st, config.repeatInitialMs.toLong())
                    return true
                }
            }

            scheduleLongPress()
            return true
        }

        // ACTION_UP
        lastUpAt[id] = now
        val hadFreshDown = freshDownKeys.remove(id)
        val wasLongConsumed = longPressConsumedKeys.remove(id)
        val st = states.remove(id)
        if (!hadFreshDown || wasLongConsumed || st == null || (eventDownTime > 0L && eventDownTime < barrierAtMs)) {
            // Strict anti-bleedthrough: unmatched UP (from a long-press or prior screen before barrier)
            // MUST be consumed (return true) so Dialog/View focus never fires a phantom click!
            val longEnded = st?.longFired == true && st.invalidated == false
            st?.let { it.isDown = false; cancelTimers(it) }
            emitSnapshot(keyCode, scanCode, keyName, logical, false, 0L, 0, true, bound)
            if (longEnded) listener?.onLongRelease(logical)
            return logical != GarahoKey.UNKNOWN || keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                wasLongConsumed
        }
        val held = (now - st.downTime).coerceAtLeast(0L)
        val wasInvalidated = st.invalidated
        val wasLong = st.longFired
        val repeats = st.repeatCount
        st.isDown = false
        cancelTimers(st)
        emitSnapshot(keyCode, scanCode, keyName, st.logical, false, held, repeats, wasLong, bound)

        if (wasInvalidated || wasLong) {
            // Strict anti-bleedthrough: NEVER trigger short press after long press or screen barrier.
            return true
        }
        if (logical == GarahoKey.UNKNOWN && recordedLong != null) {
            // A recorded long-press-only key released before the threshold: consume the UP so a
            // View/Dialog default click can never fire, but do not run any short action.
            return true
        }
        if (st.logical in repeatableKeys) {
            // Repeatable key already dispatched step 0 on DOWN (and any repeats).
            return true
        }

        // Context-gated double-press (only active where explicitly enabled, e.g. 8x8 Editor OK)
        if (st.logical in doublePressKeys) {
            if (pendingDoubleKey == st.logical) {
                cancelPendingDouble()
                return listener?.onDoublePress(st.logical) ?: true
            }
            cancelPendingDouble()
            pendingDoubleKey = st.logical
            val dt = Runnable {
                val k = pendingDoubleKey
                pendingDoubleTask = null
                pendingDoubleKey = null
                if (k != null) listener?.onShortPress(k)
            }
            pendingDoubleTask = dt
            scheduler.postDelayed(config.doublePressMs.toLong(), dt)
            return true
        }

        return listener?.onShortPress(st.logical) ?: false
    }

    private fun scheduleRepeat(st: KeyState, delayMs: Long) {
        val task = Runnable {
            st.repeatTask = null
            if (!st.isDown || st.invalidated || st.longFired) return@Runnable
            st.repeatCount++
            val keepGoing = listener?.onRepeatStep(st.logical, st.repeatCount) ?: false
            if (keepGoing && st.isDown && !st.invalidated) {
                val base = config.repeatIntervalMs
                val nextDelay = if (config.repeatAccel) {
                    (base - st.repeatCount * 8).coerceAtLeast(55)
                } else {
                    base
                }
                scheduleRepeat(st, nextDelay.toLong())
            }
        }
        st.repeatTask = task
        scheduler.postDelayed(delayMs, task)
    }

    private fun emitSnapshot(
        keyCode: Int,
        scanCode: Int,
        keyName: String,
        logical: GarahoKey,
        isDown: Boolean,
        heldMs: Long,
        repeatCount: Int,
        longFired: Boolean,
        boundAction: String
    ) {
        keyObserver?.invoke(
            KeySnapshot(keyCode, scanCode, keyName, logical, isDown, heldMs, repeatCount, longFired, boundAction)
        )
    }
}
