package zes.grh.garaho

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import zes.grh.ui.launcher.Home

/**
 * Single, shared home-return coordinator for every physical-key entry point.
 *
 * Two paths converge here:
 *  1. Hardware hang-up key (`KEYCODE_ENDCALL` plus the KYF42 power/hang-up scan-code 116
 *     when Android reports KEYCODE_UNKNOWN). Short presses trigger [returnToHomeRoot];
 *     long holds are never converted into a short action (the UP is consumed without a
 *     home action or lock). Home also consumes the fresh DOWN for every hang-up it handles:
 *     on KYF42 an unhandled ENDCALL lets the Kyocera `KCfpEndKeyManagerService` run its
 *     end-key "go home" behavior (`moveTaskToBack` + system `START HOME`), which kills and
 *     restarts the Home task/Activity — the visible theme/wallpaper rebind this prevents.
 *     Dialogs keep the historical pass-through (they call [handleHangupKey] without
 *     `consumeDown`).
 *  2. HOME intent (ACTION_MAIN + CATEGORY_HOME) or the explicit internal reset intent on
 *     `Home.onNewIntent`. Both carry FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP,
 *     and this app has no secondary activities; if a future secondary Activity calls
 *     [returnThroughHomeIntent], it is finished cleanly after delivering the reset intent.
 *
 * Every dialog registers a dismisser while started (KeypadDialog does this centrally) and the
 * Home root installs its reset handler. [returnToHomeRoot] closes every open modal/overlay
 * (topmost first), then runs the Home root reset (rollback move/resize/preview/editor state,
 * leave music playback untouched, clear selection/status-bar/two-layer state, scroll home to
 * top and re-sync softkeys). Fresh-press barriers are re-applied at the end.
 */
object GlobalHomeNavigator {
    private const val TAG = "35Garaho.Nav"

    const val ACTION_RETURN_HOME = "zes.grh.action.RETURN_HOME"
    const val EXTRA_RESET_TOKEN = "zes.grh.extra.RESET_TOKEN"

    /**
     * Per-process unguessable token authenticating the internal reset intent. Home is an
     * exported launcher activity, so an arbitrary app can send `ACTION_RETURN_HOME` to it.
     * Only this unguessable value (written by [internalResetIntent]) may authorize that
     * custom action. The public HOME intent (ACTION_MAIN + CATEGORY_HOME) stays accepted as
     * the launcher contract. Do not persist or expose this token.
     */
    internal val INTERNAL_RESET_TOKEN: String = java.util.UUID.randomUUID().toString()

    /** Hold longer than this and the event belongs to the platform (e.g. power menu), never to us. */
    const val HANGUP_LONG_PRESS_MS = 650L

    /**
     * KYF42 `/system/usr/keylayout/qpnp_pon.kl` maps scan-code 116 to ENDCALL. Android normally
     * reports KEYCODE_ENDCALL already, but some HAL paths collapse the code to KEYCODE_UNKNOWN;
     * this fallback is only honoured for an unknown key-code (never for KEYCODE_F4/scan 62).
     */
    private val KYF42_HANGUP_SCAN_CODES = intArrayOf(116)

    enum class HangupDecision { NONE, CONSUMED, RETURN_HOME }

    private data class Dismisser(val owner: Any, val action: () -> Unit)

    private val dismissers = ArrayList<Dismisser>()
    private var homeOwner: Any? = null
    private var homeReset: (() -> Unit)? = null
    private var topActionOwner: Any? = null
    private var topAction: (() -> Boolean)? = null

    private var downAtMs: Long = -1L
    private var downKeyCode: Int = -1
    private var downScanCode: Int = -1
    private var downAtRoot: Boolean = false
    private var returning: Boolean = false

    /**
     * Number of modals the most recent [returnToHomeRoot] closed. Home's Hangup no-op fast
     * path only takes its zero-visual-work branch when this is 0: a dismissed dialog may
     * have left state to unwind, in which case the full reset path still runs.
     */
    var lastReturnDismissedCount: Int = 0
        private set

    /** Production logging must never turn an isolated dismisser failure into a crash. */
    private fun logFailure(message: String, error: Throwable) {
        // `android.util.Log` is not mocked in plain JVM unit tests, so guard the call as well.
        runCatching { Log.w(TAG, message, error) }
    }

    /** Clears the per-press tracker. Called on window transitions and after a home return. */
    fun resetHangupTracker() {
        downAtMs = -1L
        downKeyCode = -1
        downScanCode = -1
        downAtRoot = false
    }

    fun isHangupKey(keyCode: Int, scanCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ENDCALL) return true
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode in KYF42_HANGUP_SCAN_CODES) return true
        return false
    }

    /**
     * Pure state machine for the hang-up key (JVM unit-testable).
     * DOWN/repeat are left for the platform; a short matching UP becomes RETURN_HOME; a long
     * matching UP is consumed without triggering a home reset (power-off path stays intact).
     */
    fun decideHangup(action: Int, keyCode: Int, scanCode: Int, repeatCount: Int, nowMs: Long): HangupDecision {
        if (action == KeyEvent.ACTION_DOWN) {
            if (!isHangupKey(keyCode, scanCode)) return HangupDecision.NONE
            if (repeatCount > 0) return HangupDecision.NONE
            downAtMs = nowMs
            downKeyCode = keyCode
            downScanCode = scanCode
            return HangupDecision.NONE
        }
        if (action == KeyEvent.ACTION_UP) {
            if (downAtMs < 0L || !isHangupKey(keyCode, scanCode)) return HangupDecision.NONE
            if (keyCode != downKeyCode && !(keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode == downScanCode)) {
                return HangupDecision.NONE
            }
            val held = (nowMs - downAtMs).coerceAtLeast(0L)
            resetHangupTracker()
            return if (held < HANGUP_LONG_PRESS_MS) HangupDecision.RETURN_HOME else HangupDecision.CONSUMED
        }
        return HangupDecision.NONE
    }

    /**
     * Wrapper for Android KeyEvent dispatchers. Returns true when the event was consumed.
     *
     * [consumeDown] is passed by the Home Activity for hang-ups it owns (no lock screen is
     * showing): it consumes the fresh ENDCALL DOWN (and repeats) so the platform's unhandled
     * end-key fallback can never move the Home task to back and start a brand-new Home task.
     * Dialogs keep the default `false` (historical pass-through).
     */
    fun handleHangupKey(
        event: KeyEvent,
        nowMs: Long = SystemClock.uptimeMillis(),
        atRootSnapshot: Boolean = false,
        consumeDown: Boolean = false
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && isHangupKey(event.keyCode, event.scanCode)) {
            downAtRoot = atRootSnapshot
        }
        val wasRootAtDown = downAtRoot || atRootSnapshot
        return when (decideHangup(event.action, event.keyCode, event.scanCode, event.repeatCount, nowMs)) {
            HangupDecision.NONE -> shouldConsumeHangupDown(
                event.action, event.keyCode, event.scanCode, event.repeatCount, consumeDown
            )
            HangupDecision.CONSUMED -> true
            HangupDecision.RETURN_HOME -> {
                // Strict two-branch state machine: only a DOWN-time snapshot that was already
                // Default+top+uncovered may consume this short release as a Home-top action.
                // Otherwise the existing return-to-root behavior runs (and never locks).
                val top = topAction
                if (wasRootAtDown && top != null && runCatching { top() }.getOrDefault(false)) {
                    return true
                }
                returnToHomeRoot()
                true
            }
        }
    }

    /**
     * Pure JVM-testable decision for consuming a hang-up ACTION_DOWN. Only a caller that owns
     * the whole gesture passes [consumeDown]; repeats of that consumed DOWN are consumed too
     * so the platform never sees a half-handled ENDCALL press. Non-hang-up keys are untouched.
     */
    fun shouldConsumeHangupDown(
        action: Int,
        keyCode: Int,
        scanCode: Int,
        repeatCount: Int,
        consumeDown: Boolean
    ): Boolean = consumeDown && action == KeyEvent.ACTION_DOWN && isHangupKey(keyCode, scanCode)

    /** Registers a dialog / popup / modal currently on screen. Re-registering replaces the old hook. */
    fun registerDismisser(owner: Any, action: () -> Unit) {
        dismissers.removeAll { it.owner === owner }
        dismissers.add(Dismisser(owner, action))
    }

    fun unregisterDismisser(owner: Any) {
        dismissers.removeAll { it.owner === owner }
    }

    /** Installs the Home-root reset handler (normally from Home.create / coordinator attach). */
    fun installHomeReset(owner: Any, reset: () -> Unit) {
        homeOwner = owner
        homeReset = reset
    }

    /** Home registers the opt-in top-of-Home Hangup action; returns true when it handled it. */
    fun installTopAction(owner: Any, action: () -> Boolean) {
        topActionOwner = owner
        topAction = action
    }

    fun uninstallTopAction(owner: Any) {
        if (topActionOwner === owner || topActionOwner == owner) {
            topActionOwner = null
            topAction = null
        }
    }

    /** True while any modal/dialog/popup dismisser is registered (drawer is checked separately). */
    fun hasOpenScreens(): Boolean = dismissers.isNotEmpty()

    fun uninstallHomeReset(owner: Any) {
        if (homeOwner === owner || homeOwner == owner) {
            homeOwner = null
            homeReset = null
        }
        dismissers.removeAll { it.owner === owner || it.owner == owner }
        resetHangupTracker()
    }

    fun hasHomeReset(): Boolean = homeReset != null

    /**
     * Closes every registered modal and runs the Home root reset. Re-entrancy is ignored so a
     * dismiss listener that posts another event can never recurse into a second reset.
     */
    fun returnToHomeRoot() {
        if (returning) return
        returning = true
        try {
            // A home-return may be triggered while a dialog owns the focused window. Close the
            // modal stack from top to bottom. Each hook must either commit its own cancel path
            // (rollback) or merely call dismiss(); exceptions are isolated so one bad screen
            // cannot prevent the remaining dialogs from being removed (WindowLeaked guard).
            val snapshot = dismissers.toList().asReversed()
            lastReturnDismissedCount = snapshot.size
            dismissers.clear()
            for (entry in snapshot) {
                runCatching { entry.action() }
                    .onFailure { logFailure("Dismisser failed for ${entry.owner.javaClass.simpleName}", it) }
            }
            resetHangupTracker()
            val reset = homeReset
            if (reset != null) {
                runCatching { reset() }.onFailure { logFailure("Home root reset failed", it) }
            }
        } finally {
            resetHangupTracker()
            // The no-op fast path reads this only from inside the reset callback above; clear
            // it so a later unrelated Hangup at the clean root always sees a fresh 0.
            lastReturnDismissedCount = 0
            returning = false
        }
    }

    /** Dismisses every tracked modal without touching Home state (used while destroying Home). */
    fun dismissAllScreens() {
        val snapshot = dismissers.toList().asReversed()
        dismissers.clear()
        for (entry in snapshot) {
            runCatching { entry.action() }
                .onFailure { logFailure("Dismisser failed while destroying", it) }
        }
        resetHangupTracker()
    }

    /**
     * Wires an ordinary platform [Dialog]/`AlertDialog` (not a `KeypadDialog`) into the
     * hang-up path and the home-return dismisser stack. Call before the first `show()`.
     *
     * This owns the dialog's OnKey / OnShow / OnDismiss listeners, so only use it on a fresh
     * dialog that has no listeners yet. Dialog subclasses (or dialogs that already set their
     * own listeners) should merge [registerDismisser]/[unregisterDismisser] into the existing
     * listener bodies and route keys through [handleHangupKey] instead.
     *
     * [rollback] is invoked for a global home return (e.g. cancel an uncommitted edit); when
     * omitted the dialog is simply dismissed WITHOUT pressing any positive button.
     */
    fun wirePlainDialog(dialog: Dialog, owner: Any = dialog, rollback: (() -> Unit)? = null) {
        dialog.setOnKeyListener { _, _, event -> handleHangupKey(event) }
        dialog.setOnShowListener {
            registerDismisser(owner) {
                if (rollback != null) rollback() else dialog.dismiss()
            }
        }
        dialog.setOnDismissListener { unregisterDismisser(owner) }
    }

    /**
     * Same contract as [wirePlainDialog] for a dialog that is already visible (for example a
     * one-shot `AlertDialog.Builder(...).show()` with no other listeners). The dialog is
     * registered immediately, and its OnKey / OnDismiss listeners are installed in place.
     */
    fun wireShownDialog(dialog: Dialog, owner: Any = dialog, rollback: (() -> Unit)? = null) {
        dialog.setOnKeyListener { _, _, event -> handleHangupKey(event) }
        dialog.setOnDismissListener { unregisterDismisser(owner) }
        registerDismisser(owner) {
            if (rollback != null) rollback() else dialog.dismiss()
        }
    }

    /** Test-only: clears all process-wide state so pure JVM tests stay independent. */
    internal fun resetForTest() {
        dismissers.clear()
        homeOwner = null
        homeReset = null
        topActionOwner = null
        topAction = null
        returning = false
        lastReturnDismissedCount = 0
        resetHangupTracker()
    }

    /** HOME intent that re-delivers onNewIntent to the singleTask Home Activity. */
    fun homeIntent(context: Context): Intent =
        Intent(context, Home::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

    /** Internal reset intent (same singleTask delivery path, explicit action/flag). */
    fun internalResetIntent(context: Context): Intent =
        Intent(context, Home::class.java).apply {
            action = ACTION_RETURN_HOME
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_RESET_TOKEN, INTERNAL_RESET_TOKEN)
        }

    fun isHomeResetIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val categories: Set<String> = intent.categories ?: emptySet()
        return isTrustedResetIntent(
            intent.action,
            categories,
            intent.getStringExtra(EXTRA_RESET_TOKEN),
            INTERNAL_RESET_TOKEN
        )
    }

    /**
     * Pure trust decision for [isHomeResetIntent] (JVM-testable):
     *  - the public HOME intent is the launcher contract and is always a reset;
     *  - the internal reset action is honoured only with the current process's random token.
     * A plain boolean extra is deliberately not consulted: any caller can set extras on an
     * intent directed at this exported Activity.
     */
    internal fun isTrustedResetIntent(
        action: String?,
        categories: Set<String>,
        resetToken: String?,
        expectedToken: String = INTERNAL_RESET_TOKEN
    ): Boolean {
        if (action == ACTION_RETURN_HOME) return resetToken != null && resetToken == expectedToken
        return action == "android.intent.action.MAIN" && "android.intent.category.HOME" in categories
    }

    /**
     * Full intent fallback for any future secondary Activity: deliver the reset intent with
     * CLEAR_TOP | SINGLE_TOP, then finish the caller so it cannot linger behind Home.
     * Main currently has only the singleTask Home Activity; this helper keeps the contract
     * available for secondary screens without importing a second Activity.
     */
    fun returnThroughHomeIntent(activity: Activity) {
        if (activity is Home) {
            returnToHomeRoot()
            return
        }
        dismissAllScreens()
        runCatching {
            activity.startActivity(internalResetIntent(activity))
            activity.finish()
        }
    }
}
