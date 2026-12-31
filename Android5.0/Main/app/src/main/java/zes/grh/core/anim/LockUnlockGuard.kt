package zes.grh.core.anim

/**
 * Deterministic state machine separating System Lock Screen lock/unlock cycles from genuine
 * external-app returns. Handles real-device callback races where `onResume()` arrives either
 * before or after `ACTION_USER_PRESENT` (e.g. fast biometric unlock) and suppresses false
 * app-close animations even when the Unlock Entrance animation is disabled.
 */
internal class LockUnlockGuard(
    private val unlockWindowMs: Long = DEFAULT_UNLOCK_WINDOW_MS,
    private val postUnlockGraceMs: Long = DEFAULT_POST_UNLOCK_GRACE_MS
) {
    data class ResumeDecision(
        val suppressClose: Boolean,
        val playUnlockEntrance: Boolean
    )

    var screenLockedWhileOnLauncher: Boolean = false
        private set
    var suppressCloseOnNextUnlock: Boolean = false
        private set
    var unlockPending: Boolean = false
        private set
    var unlockTimestampMs: Long = 0L
        private set
    var lastUnlockConsumedAtMs: Long = 0L
        private set

    val isLockSuppressionArmed: Boolean
        get() = screenLockedWhileOnLauncher || suppressCloseOnNextUnlock

    /**
     * Called from `Motion.stop()`. Returns true if the launcher stopped due to screen-off or
     * system keyguard rather than an app switch, so `wentBackground` must NOT be armed.
     */
    fun shouldSkipBackgroundArm(isInteractive: Boolean, isKeyguardLocked: Boolean): Boolean {
        if (!isInteractive || isKeyguardLocked) {
            screenLockedWhileOnLauncher = true
            suppressCloseOnNextUnlock = true
            return true
        }
        return screenLockedWhileOnLauncher
    }

    /**
     * Called on `Intent.ACTION_SCREEN_OFF`.
     * When [launcherWasForeground] is true, arms unconditional close-suppression for the next unlock
     * and returns true so the caller clears any stale return state.
     */
    fun onScreenOff(launcherWasForeground: Boolean): Boolean {
        if (launcherWasForeground) {
            screenLockedWhileOnLauncher = true
            suppressCloseOnNextUnlock = true
            unlockPending = false
            return true
        }
        return false
    }

    /**
     * Called on `Intent.ACTION_USER_PRESENT`.
     * Always suppresses stray close animations on unlock (even when [unlockAnimEnabled] is false),
     * deduplicates fast-unlock races where `onResume()` already handled the unlock, and returns
     * true if the caller should immediately play the Unlock Entrance animation.
     */
    fun onUserPresent(
        nowMs: Long,
        launcherActive: Boolean,
        blocked: Boolean,
        idle: Boolean,
        unlockAnimEnabled: Boolean
    ): Boolean {
        val recentlyConsumed = lastUnlockConsumedAtMs > 0L &&
            (nowMs - lastUnlockConsumedAtMs) in 0L..postUnlockGraceMs
        if (recentlyConsumed) {
            screenLockedWhileOnLauncher = false
            suppressCloseOnNextUnlock = false
            unlockPending = false
            return false
        }
        if (launcherActive && !blocked && idle) {
            screenLockedWhileOnLauncher = false
            suppressCloseOnNextUnlock = false
            unlockPending = false
            lastUnlockConsumedAtMs = nowMs
            return unlockAnimEnabled
        }
        unlockPending = true
        unlockTimestampMs = nowMs
        if (screenLockedWhileOnLauncher) {
            suppressCloseOnNextUnlock = true
        }
        return false
    }

    /** Called when the user explicitly launches an app from Desktop or App Drawer. */
    fun onAppLaunched() {
        screenLockedWhileOnLauncher = false
        suppressCloseOnNextUnlock = false
        unlockPending = false
        lastUnlockConsumedAtMs = 0L
    }

    /**
     * Called from `Motion.resume()` when the launcher enters foreground.
     * Deterministically separates system unlock from genuine Back/Home app returns.
     */
    fun onResume(
        nowMs: Long,
        blocked: Boolean,
        allOff: Boolean,
        isInteractive: Boolean,
        isKeyguardLocked: Boolean,
        unlockAnimEnabled: Boolean,
        explicitAppLaunchWaiting: Boolean,
        returningToHome: Boolean
    ): ResumeDecision {
        if (!isInteractive || isKeyguardLocked) {
            screenLockedWhileOnLauncher = true
            suppressCloseOnNextUnlock = true
            return ResumeDecision(suppressClose = true, playUnlockEntrance = false)
        }

        val unlockFresh = unlockPending && (nowMs - unlockTimestampMs) in 0L..unlockWindowMs
        val inPostUnlockGrace = !explicitAppLaunchWaiting && lastUnlockConsumedAtMs > 0L &&
            (nowMs - lastUnlockConsumedAtMs) in 0L..postUnlockGraceMs
        val fromSystemUnlock = screenLockedWhileOnLauncher ||
            suppressCloseOnNextUnlock ||
            (unlockFresh && (!explicitAppLaunchWaiting || !returningToHome))

        screenLockedWhileOnLauncher = false
        suppressCloseOnNextUnlock = false
        unlockPending = false

        if (fromSystemUnlock) {
            lastUnlockConsumedAtMs = nowMs
            return ResumeDecision(
                suppressClose = true,
                playUnlockEntrance = !blocked && !allOff && unlockAnimEnabled
            )
        }
        if (inPostUnlockGrace) {
            return ResumeDecision(suppressClose = true, playUnlockEntrance = false)
        }
        return ResumeDecision(suppressClose = false, playUnlockEntrance = false)
    }

    fun reset() {
        screenLockedWhileOnLauncher = false
        suppressCloseOnNextUnlock = false
        unlockPending = false
        unlockTimestampMs = 0L
        lastUnlockConsumedAtMs = 0L
    }

    companion object {
        const val DEFAULT_UNLOCK_WINDOW_MS = 3000L
        const val DEFAULT_POST_UNLOCK_GRACE_MS = 1200L
    }
}
