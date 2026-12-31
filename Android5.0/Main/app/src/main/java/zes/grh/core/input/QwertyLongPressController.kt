package zes.grh.core.input

import android.view.KeyEvent

/**
 * Which screen the key event belongs to. QWERTY long-press Home shortcuts are only armed while
 * [HOME] is the active scene; the caller passes the current scene on every dispatch so the
 * controller never fires a shortcut from the Drawer, a dialog, the lock screen or an editor.
 */
enum class QwertyScene { HOME, DRAWER, OTHER }

/**
 * Result of feeding one raw key event / timer tick into [QwertyLongPressController].
 *
 * [consume] tells the dispatcher whether the physical event must be swallowed. It is true for
 * the whole lifetime of a bound key press (pending → fired/cancelled → trailing up/repeat) so a
 * letter never leaks to the Home board / a search field while a shortcut is being recognised.
 */
sealed class QwertyLongPressEvent(val consume: Boolean) {
    /** Irrelevant event: not A–Z/0–9, modified, unbound, not on Home or text input is focused. */
    object None : QwertyLongPressEvent(false)

    /** Bound key is held; schedule [QwertyLongPressController.onTick] at [deadlineMs]. */
    data class Pending(
        val key: QwertyKey,
        val target: QwertyShortcutTarget,
        val deadlineMs: Long
    ) : QwertyLongPressEvent(true)

    /** Threshold elapsed while still held: execute [target] exactly once for this press. */
    data class Fired(val key: QwertyKey, val target: QwertyShortcutTarget) : QwertyLongPressEvent(true)

    /** The pending press ended before the threshold (early release, repeat or slide). Never fires. */
    data class Cancelled(val key: QwertyKey) : QwertyLongPressEvent(true)

    /** Trailing event of a press that already fired/cancelled: consume, never re-trigger. */
    data class Suppressed(val key: QwertyKey) : QwertyLongPressEvent(true)
}

/**
 * Pure, clock-injected state machine for long-press QWERTY shortcuts on Home.
 *
 * Wiring contract (see `Home.dispatchKeyEvent` / coordinator):
 *  1. On every hardware event (DOWN, UP and auto-repeat), call [sync] with the current store +
 *     scene + `TextInputFocus.isEditing(...)`, then [onKeyEvent].
 *  2. If the result is [QwertyLongPressEvent.Pending], post [onTick] to a Handler at
 *     [pendingDeadlineMs] (or a short 16 ms poll). On each tick, a [QwertyLongPressEvent.Fired]
 *     executes its target exactly once.
 *  3. Whenever an event result says `consume`, swallow the event before the regular key
 *     controller/super dispatch. `None` leaves the event untouched.
 *  4. On a slide gesture, focus/scene change or window pause call [onCancel] / [reset].
 *
 * Rules enforced here (all covered by JVM tests):
 *  - fresh ACTION_DOWN arms the timer, a second down for the same held key never re-arms it;
 *  - holding past [thresholdMs] (400/500/650, default 500) fires at most once;
 *  - UP, auto-REPEAT or a slide before the deadline cancels the press (no fire);
 *  - after a fire every repeat / UP is [Suppressed] and never triggers a second time;
 *  - `Ctrl/Alt/Meta/Sym + key` is ignored; text focus or a non-HOME scene suspends everything;
 *  - a new fresh down after the press ends works immediately (no stale barrier).
 */
class QwertyLongPressController(
    /** Snapshot of the current bindings (refresh via [sync] before dispatch, or assign). */
    var bindings: Map<QwertyKey, QwertyShortcutTarget> = emptyMap(),
    /** Long-press threshold in ms; sanitized to 400/500/650 when a press is armed. */
    var thresholdMs: Int = QwertyShortcutModel.DEFAULT_THRESHOLD_MS,
    /** Master QWERTY shortcut switch (`qwerty.enabled`), default OFF in the store. */
    var enabled: Boolean = true,
    /** Active scene; only [QwertyScene.HOME] can arm a shortcut. */
    var scene: QwertyScene = QwertyScene.HOME,
    /** True while an EditText (or AutoCompleteTextView) has focus. Suspends everything. */
    var textInputFocused: Boolean = false,
    /**
     * Keys reserved by the optional single-key D-pad navigation layout. A press on one of
     * these is ignored (not consumed) so it reaches the navigation layer instead.
     */
    var navReservedKeys: Set<QwertyKey> = emptySet(),
    /**
     * The brief asks for an auto-repeat to cancel a pending long press (default true). Some
     * hardware keyboards start repeating around ~500 ms, which would make the 650 ms threshold
     * unreachable; a caller targeting such a device may set this to false so repeat events are
     * consumed but neither re-arm nor cancel the pending timer.
     */
    var cancelOnRepeat: Boolean = true
) {
    private enum class Phase { IDLE, PENDING, FIRED, CANCELLED }

    private var phase = Phase.IDLE
    private var activeKey: QwertyKey? = null
    private var activeKeyCode: Int = 0
    private var activeTarget: QwertyShortcutTarget? = null
    private var startedAtMs: Long = 0L
    private var deadlineMs: Long = 0L

    /** True while a bound key is held and waiting for the threshold. */
    val isPending: Boolean get() = phase == Phase.PENDING

    /** Key whose press is currently pending (null otherwise). */
    val pendingKey: QwertyKey? get() = if (phase == Phase.PENDING) activeKey else null

    /** Target that will fire when the pending deadline is reached. */
    val pendingTarget: QwertyShortcutTarget? get() = if (phase == Phase.PENDING) activeTarget else null

    /** Uptime at which [onTick] must be called to fire the pending press (null when idle). */
    val pendingDeadlineMs: Long? get() = if (phase == Phase.PENDING) deadlineMs else null

    /** True after the current press fired, until its UP arrives (all trailing events suppressed). */
    val hasFired: Boolean get() = phase == Phase.FIRED

    /**
     * Refreshes the live config from [store] plus the caller-supplied scene and text-focus flag.
     * Call once per dispatched event (and on focus/scene transitions). Does not arm or fire.
     */
    fun sync(store: QwertyShortcutStore, scene: QwertyScene, textInputFocused: Boolean) {
        bindings = store.bindings()
        thresholdMs = store.thresholdMs
        enabled = store.enabled
        this.scene = scene
        this.textInputFocused = textInputFocused
        this.navReservedKeys = store.navReservedKeys()
        // Opening the drawer / a dialog / a text field while a key is held must never let the
        // previously armed deadline fire on the new scene.
        if (phase == Phase.PENDING && (!enabled || scene != QwertyScene.HOME || textInputFocused)) {
            clearState()
        }
    }

    /**
     * Fresh ACTION_DOWN (repeatCount == 0) for [keyCode]/[metaState].
     * Returns [QwertyLongPressEvent.None] for anything that is not a bound, unmodified A–Z/0–9
     * key on Home while text input is not focused. In that suspended case any previously armed
     * pending press is abandoned silently so the current event can go to the text field.
     */
    fun onDown(keyCode: Int, metaState: Int, nowMs: Long): QwertyLongPressEvent {
        if (!enabled || scene != QwertyScene.HOME || textInputFocused) {
            abandonPending()
            return QwertyLongPressEvent.None
        }
        val key = QwertyShortcutModel.shortcutKeyFor(keyCode, metaState) ?: return QwertyLongPressEvent.None
        // Single-key navigation owns these letters; leave the event untouched for it.
        if (key in navReservedKeys) return QwertyLongPressEvent.None
        val target = bindings[key] ?: return QwertyLongPressEvent.None

        // A repeated fresh DOWN for the key that is already pending must not push the deadline.
        if (phase == Phase.PENDING && activeKeyCode == keyCode) {
            return QwertyLongPressEvent.Pending(key, target, deadlineMs)
        }
        // A duplicate DOWN before the matching UP of a press that already fired/cancelled must
        // never re-arm: one physical press produces at most one shortcut, even on bouncy hardware.
        if ((phase == Phase.FIRED || phase == Phase.CANCELLED) && activeKeyCode == keyCode) {
            activeKey?.let { return QwertyLongPressEvent.Suppressed(it) }
        }
        // A different bound key pressed while one is pending supersedes it (no fire for the old).
        val threshold = QwertyShortcutModel.sanitizeThreshold(thresholdMs)
        activeKey = key
        activeKeyCode = keyCode
        activeTarget = target
        startedAtMs = nowMs
        deadlineMs = if (nowMs > Long.MAX_VALUE - threshold) Long.MAX_VALUE else nowMs + threshold
        phase = Phase.PENDING
        return QwertyLongPressEvent.Pending(key, target, deadlineMs)
    }

    /** Auto-repeat DOWN (repeatCount > 0): cancels a pending press, never arms or fires one. */
    fun onRepeat(keyCode: Int, nowMs: Long): QwertyLongPressEvent {
        when (phase) {
            Phase.PENDING -> if (keyCode == activeKeyCode) {
                val key = activeKey ?: return QwertyLongPressEvent.None
                if (!cancelOnRepeat) {
                    // Tolerate early keyboard repeat: consume it, keep the original deadline.
                    return QwertyLongPressEvent.Pending(key, activeTarget ?: return QwertyLongPressEvent.None, deadlineMs)
                }
                phase = Phase.CANCELLED // keep key so the trailing UP is still consumed
                return QwertyLongPressEvent.Cancelled(key)
            }
            Phase.FIRED, Phase.CANCELLED -> if (keyCode == activeKeyCode) {
                activeKey?.let { return QwertyLongPressEvent.Suppressed(it) }
            }
            Phase.IDLE -> Unit
        }
        return QwertyLongPressEvent.None
    }

    /** ACTION_UP: cancels a pending press or ends a fired/cancelled one; never fires. */
    fun onUp(keyCode: Int, nowMs: Long): QwertyLongPressEvent {
        when (phase) {
            Phase.PENDING -> if (keyCode == activeKeyCode) {
                val key = activeKey ?: return QwertyLongPressEvent.None
                clearState()
                return QwertyLongPressEvent.Cancelled(key)
            }
            Phase.FIRED, Phase.CANCELLED -> if (keyCode == activeKeyCode) {
                val key = activeKey ?: return QwertyLongPressEvent.None
                clearState()
                return QwertyLongPressEvent.Suppressed(key)
            }
            Phase.IDLE -> Unit
        }
        return QwertyLongPressEvent.None
    }

    /**
     * Timer tick. Fires [QwertyLongPressEvent.Fired] exactly when the pending deadline has been
     * reached, provided the shortcut is still enabled, on Home and no text field gained focus.
     * If any of those conditions changed mid-press the press is cancelled instead.
     */
    fun onTick(nowMs: Long): QwertyLongPressEvent {
        if (phase != Phase.PENDING) return QwertyLongPressEvent.None
        val key = activeKey ?: return QwertyLongPressEvent.None
        if (!enabled || scene != QwertyScene.HOME || textInputFocused) {
            phase = Phase.CANCELLED // cancel, never fire; trailing up/repeat stays suppressed
            return QwertyLongPressEvent.Cancelled(key)
        }
        if (nowMs < startedAtMs || nowMs < deadlineMs) return QwertyLongPressEvent.None
        val target = activeTarget ?: return QwertyLongPressEvent.None
        phase = Phase.FIRED
        return QwertyLongPressEvent.Fired(key, target)
    }

    /**
     * Slide / gesture / lifecycle cancellation. A pending press is cancelled (its UP is still
     * suppressed so it cannot leak); an already-fired press is left to its trailing UP handler.
     */
    fun onCancel(): QwertyLongPressEvent {
        if (phase != Phase.PENDING) return QwertyLongPressEvent.None
        val key = activeKey ?: return QwertyLongPressEvent.None
        phase = Phase.CANCELLED
        return QwertyLongPressEvent.Cancelled(key)
    }

    /** Android-facing adapter: routes a raw KeyEvent (DOWN/repeat/UP) into the pure machine. */
    fun onKeyEvent(event: KeyEvent, nowMs: Long): QwertyLongPressEvent = when (event.action) {
        KeyEvent.ACTION_DOWN ->
            if (event.repeatCount > 0) onRepeat(event.keyCode, nowMs)
            else onDown(event.keyCode, event.metaState, nowMs)
        KeyEvent.ACTION_UP -> onUp(event.keyCode, nowMs)
        else -> QwertyLongPressEvent.None
    }

    /** Clears every in-flight press (e.g. on Home pause, dialog open, or handover). */
    fun reset() {
        clearState()
    }

    private fun abandonPending() {
        if (phase == Phase.PENDING) clearState()
    }

    private fun clearState() {
        phase = Phase.IDLE
        activeKey = null
        activeKeyCode = 0
        activeTarget = null
        startedAtMs = 0L
        deadlineMs = 0L
    }
}
