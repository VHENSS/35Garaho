package zes.grh.core.anim;

/**
 * Deterministic state machine separating System Lock Screen lock/unlock cycles from genuine
 * external-app returns. Handles real-device callback races where {@code onResume()} arrives either
 * before or after {@code ACTION_USER_PRESENT} (e.g. fast biometric unlock) and suppresses false
 * app-close animations even when the Unlock Entrance animation is disabled.
 */
public final class LockUnlockGuard {
    public static final long DEFAULT_UNLOCK_WINDOW_MS = 3000L;
    public static final long DEFAULT_POST_UNLOCK_GRACE_MS = 1200L;

    public static final class ResumeDecision {
        public final boolean suppressClose;
        public final boolean playUnlockEntrance;

        public ResumeDecision(boolean suppressClose, boolean playUnlockEntrance) {
            this.suppressClose = suppressClose;
            this.playUnlockEntrance = playUnlockEntrance;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ResumeDecision)) return false;
            ResumeDecision other = (ResumeDecision) o;
            return suppressClose == other.suppressClose
                && playUnlockEntrance == other.playUnlockEntrance;
        }

        @Override
        public int hashCode() {
            return (suppressClose ? 31 : 0) + (playUnlockEntrance ? 1 : 0);
        }

        @Override
        public String toString() {
            return "ResumeDecision(suppressClose=" + suppressClose
                + ", playUnlockEntrance=" + playUnlockEntrance + ")";
        }
    }

    private final long unlockWindowMs;
    private final long postUnlockGraceMs;

    private boolean screenLockedWhileOnLauncher = false;
    private boolean suppressCloseOnNextUnlock = false;
    private boolean unlockPending = false;
    private long unlockTimestampMs = 0L;
    private long lastUnlockConsumedAtMs = 0L;

    public LockUnlockGuard() {
        this(DEFAULT_UNLOCK_WINDOW_MS, DEFAULT_POST_UNLOCK_GRACE_MS);
    }

    public LockUnlockGuard(long unlockWindowMs, long postUnlockGraceMs) {
        this.unlockWindowMs = unlockWindowMs;
        this.postUnlockGraceMs = postUnlockGraceMs;
    }

    public boolean isScreenLockedWhileOnLauncher() {
        return screenLockedWhileOnLauncher;
    }

    public boolean isSuppressCloseOnNextUnlock() {
        return suppressCloseOnNextUnlock;
    }

    public boolean isUnlockPending() {
        return unlockPending;
    }

    public long getUnlockTimestampMs() {
        return unlockTimestampMs;
    }

    public long getLastUnlockConsumedAtMs() {
        return lastUnlockConsumedAtMs;
    }

    public boolean isLockSuppressionArmed() {
        return screenLockedWhileOnLauncher || suppressCloseOnNextUnlock;
    }

    /**
     * Called from {@code Motion.stop()}. Returns true if the launcher stopped due to screen-off or
     * system keyguard rather than an app switch, so {@code wentBackground} must NOT be armed.
     */
    public boolean shouldSkipBackgroundArm(boolean isInteractive, boolean isKeyguardLocked) {
        if (!isInteractive || isKeyguardLocked) {
            screenLockedWhileOnLauncher = true;
            suppressCloseOnNextUnlock = true;
            return true;
        }
        return screenLockedWhileOnLauncher;
    }

    /**
     * Called on {@code Intent.ACTION_SCREEN_OFF}.
     * When {@code launcherWasForeground} is true, arms unconditional close-suppression for the next
     * unlock and returns true so the caller clears any stale return state.
     */
    public boolean onScreenOff(boolean launcherWasForeground) {
        if (launcherWasForeground) {
            screenLockedWhileOnLauncher = true;
            suppressCloseOnNextUnlock = true;
            unlockPending = false;
            return true;
        }
        return false;
    }

    /**
     * Called on {@code Intent.ACTION_USER_PRESENT}.
     * Always suppresses stray close animations on unlock (even when {@code unlockAnimEnabled} is
     * false), deduplicates fast-unlock races where {@code onResume()} already handled the unlock,
     * and returns true if the caller should immediately play the Unlock Entrance animation.
     */
    public boolean onUserPresent(
        long nowMs,
        boolean launcherActive,
        boolean blocked,
        boolean idle,
        boolean unlockAnimEnabled
    ) {
        long dtConsumed = nowMs - lastUnlockConsumedAtMs;
        boolean recentlyConsumed = lastUnlockConsumedAtMs > 0L
            && dtConsumed >= 0L && dtConsumed <= postUnlockGraceMs;
        if (recentlyConsumed) {
            screenLockedWhileOnLauncher = false;
            suppressCloseOnNextUnlock = false;
            unlockPending = false;
            return false;
        }
        if (launcherActive && !blocked && idle) {
            screenLockedWhileOnLauncher = false;
            suppressCloseOnNextUnlock = false;
            unlockPending = false;
            lastUnlockConsumedAtMs = nowMs;
            return unlockAnimEnabled;
        }
        unlockPending = true;
        unlockTimestampMs = nowMs;
        if (screenLockedWhileOnLauncher) {
            suppressCloseOnNextUnlock = true;
        }
        return false;
    }

    /** Called when the user explicitly launches an app from Desktop or App Drawer. */
    public void onAppLaunched() {
        screenLockedWhileOnLauncher = false;
        suppressCloseOnNextUnlock = false;
        unlockPending = false;
        lastUnlockConsumedAtMs = 0L;
    }

    /**
     * Called from {@code Motion.resume()} when the launcher enters foreground.
     * Deterministically separates system unlock from genuine Back/Home app returns.
     */
    public ResumeDecision onResume(
        long nowMs,
        boolean blocked,
        boolean allOff,
        boolean isInteractive,
        boolean isKeyguardLocked,
        boolean unlockAnimEnabled,
        boolean explicitAppLaunchWaiting,
        boolean returningToHome
    ) {
        if (!isInteractive || isKeyguardLocked) {
            screenLockedWhileOnLauncher = true;
            suppressCloseOnNextUnlock = true;
            return new ResumeDecision(true, false);
        }

        long dtUnlock = nowMs - unlockTimestampMs;
        boolean unlockFresh = unlockPending && dtUnlock >= 0L && dtUnlock <= unlockWindowMs;
        long dtGrace = nowMs - lastUnlockConsumedAtMs;
        boolean inPostUnlockGrace = !explicitAppLaunchWaiting
            && lastUnlockConsumedAtMs > 0L
            && dtGrace >= 0L && dtGrace <= postUnlockGraceMs;
        boolean fromSystemUnlock = screenLockedWhileOnLauncher
            || suppressCloseOnNextUnlock
            || (unlockFresh && (!explicitAppLaunchWaiting || !returningToHome));

        screenLockedWhileOnLauncher = false;
        suppressCloseOnNextUnlock = false;
        unlockPending = false;

        if (fromSystemUnlock) {
            lastUnlockConsumedAtMs = nowMs;
            return new ResumeDecision(true, !blocked && !allOff && unlockAnimEnabled);
        }
        if (inPostUnlockGrace) {
            return new ResumeDecision(true, false);
        }
        return new ResumeDecision(false, false);
    }

    public void reset() {
        screenLockedWhileOnLauncher = false;
        suppressCloseOnNextUnlock = false;
        unlockPending = false;
        unlockTimestampMs = 0L;
        lastUnlockConsumedAtMs = 0L;
    }
}
