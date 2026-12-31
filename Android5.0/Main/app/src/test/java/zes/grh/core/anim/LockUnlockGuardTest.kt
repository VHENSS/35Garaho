package zes.grh.core.anim

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockUnlockGuardTest {
    @Test fun screenOffThenUnlockSuppressesCloseWhetherUnlockEntranceIsOnOrOff() {
        for (unlockEnabled in listOf(true, false)) {
            val guard = LockUnlockGuard()
            assertTrue(guard.onScreenOff(launcherWasForeground = true))
            assertTrue(guard.shouldSkipBackgroundArm(isInteractive = false, isKeyguardLocked = true))
            // Normal order: ACTION_USER_PRESENT fires right before onResume().
            assertFalse(
                guard.onUserPresent(
                    nowMs = 10_000L,
                    launcherActive = false,
                    blocked = false,
                    idle = true,
                    unlockAnimEnabled = unlockEnabled
                )
            )
            val decision = guard.onResume(
                nowMs = 10_040L,
                blocked = false,
                allOff = false,
                isInteractive = true,
                isKeyguardLocked = false,
                unlockAnimEnabled = unlockEnabled,
                explicitAppLaunchWaiting = false,
                returningToHome = false
            )
            assertTrue("close must always be suppressed after system unlock (unlockEnabled=$unlockEnabled)", decision.suppressClose)
            assertEquals(unlockEnabled, decision.playUnlockEntrance)
        }
    }

    @Test fun fastBiometricUnlockWhereOnResumeArrivesBeforeUserPresentNeverPlaysCloseOrDoubleEntrance() {
        val guard = LockUnlockGuard()
        assertTrue(guard.onScreenOff(launcherWasForeground = true))
        assertTrue(guard.shouldSkipBackgroundArm(isInteractive = false, isKeyguardLocked = true))

        // Fast fingerprint/face unlock: onResume() runs BEFORE ACTION_USER_PRESENT arrives.
        val decision = guard.onResume(
            nowMs = 50_000L,
            blocked = false,
            allOff = false,
            isInteractive = true,
            isKeyguardLocked = false,
            unlockAnimEnabled = true,
            explicitAppLaunchWaiting = false,
            returningToHome = false
        )
        assertTrue("fast unlock must suppress close even before ACTION_USER_PRESENT", decision.suppressClose)
        assertTrue("fast unlock plays entrance immediately when enabled", decision.playUnlockEntrance)

        // Delayed ACTION_USER_PRESENT arrives 25 ms later: must NOT double-trigger entrance!
        assertFalse(
            guard.onUserPresent(
                nowMs = 50_025L,
                launcherActive = true,
                blocked = false,
                idle = true,
                unlockAnimEnabled = true
            )
        )
    }

    @Test fun stopWhileNonInteractiveOrKeyguardLockedArmsSuppressionEvenWithoutScreenOffBroadcast() {
        val guard = LockUnlockGuard()
        assertTrue(guard.shouldSkipBackgroundArm(isInteractive = true, isKeyguardLocked = true))
        val decision = guard.onResume(
            nowMs = 99_000L,
            blocked = false,
            allOff = false,
            isInteractive = true,
            isKeyguardLocked = false,
            unlockAnimEnabled = false,
            explicitAppLaunchWaiting = false,
            returningToHome = false
        )
        assertTrue(decision.suppressClose)
        assertFalse(decision.playUnlockEntrance)
    }

    @Test fun resumeBehindKeyguardThenUnlockWhileActivePlaysEntranceOnceAndBlocksBounce() {
        val guard = LockUnlockGuard()
        // Screen wakes showing lock screen while Home transiently resumes behind keyguard.
        val behindLock = guard.onResume(
            nowMs = 20_000L,
            blocked = false,
            allOff = false,
            isInteractive = true,
            isKeyguardLocked = true,
            unlockAnimEnabled = true,
            explicitAppLaunchWaiting = false,
            returningToHome = false
        )
        assertTrue(behindLock.suppressClose)
        assertFalse(behindLock.playUnlockEntrance)

        // User unlocks while Home is already resumed/active.
        assertTrue(
            guard.onUserPresent(
                nowMs = 22_000L,
                launcherActive = true,
                blocked = false,
                idle = true,
                unlockAnimEnabled = true
            )
        )

        // Transient OEM focus/resume bounce 150ms after unlock must NOT synthesize a close animation.
        val bounce = guard.onResume(
            nowMs = 22_150L,
            blocked = false,
            allOff = false,
            isInteractive = true,
            isKeyguardLocked = false,
            unlockAnimEnabled = true,
            explicitAppLaunchWaiting = false,
            returningToHome = false
        )
        assertTrue(bounce.suppressClose)
        assertFalse(bounce.playUnlockEntrance)
    }

    @Test fun normalAppLaunchAndReturnWorksImmediatelyEvenRightAfterUnlock() {
        val guard = LockUnlockGuard()
        assertTrue(guard.onScreenOff(launcherWasForeground = true))
        guard.onResume(
            nowMs = 30_000L, blocked = false, allOff = false,
            isInteractive = true, isKeyguardLocked = false, unlockAnimEnabled = true,
            explicitAppLaunchWaiting = false, returningToHome = false
        )

        // User launches an app 200ms after unlocking: clears unlock grace immediately.
        guard.onAppLaunched()
        assertFalse(guard.shouldSkipBackgroundArm(isInteractive = true, isKeyguardLocked = false))

        // User presses Back (returningToHome = false) or Home (returningToHome = true): Close MUST run!
        val backReturn = guard.onResume(
            nowMs = 30_500L, blocked = false, allOff = false,
            isInteractive = true, isKeyguardLocked = false, unlockAnimEnabled = true,
            explicitAppLaunchWaiting = true, returningToHome = false
        )
        assertFalse("normal Back return must NOT be suppressed", backReturn.suppressClose)
        assertFalse(backReturn.playUnlockEntrance)
    }

    @Test fun lockingScreenInsideExternalAppStillAllowsHomeOrLaterBackReturn() {
        val guard = LockUnlockGuard()
        guard.onAppLaunched()
        assertFalse(guard.shouldSkipBackgroundArm(isInteractive = true, isKeyguardLocked = false))

        // Screen turns off while user is inside the launched app (launcher is NOT foreground).
        assertFalse(guard.onScreenOff(launcherWasForeground = false))
        // User unlocks directly back into the external app (launcher is NOT active).
        assertFalse(
            guard.onUserPresent(
                nowMs = 60_000L, launcherActive = false, blocked = false, idle = true, unlockAnimEnabled = true
            )
        )

        // User presses Home 1s later from inside that app -> returningToHome=true + explicitAppLaunchWaiting=true.
        val homeFromApp = guard.onResume(
            nowMs = 61_000L, blocked = false, allOff = false,
            isInteractive = true, isKeyguardLocked = false, unlockAnimEnabled = true,
            explicitAppLaunchWaiting = true, returningToHome = true
        )
        assertFalse("pressing Home from external app after unlock must play Close", homeFromApp.suppressClose)

        // Or user unlocks back into external app, stays 5s, and presses Back -> outside unlock window.
        val guard2 = LockUnlockGuard()
        guard2.onAppLaunched()
        assertFalse(guard2.onScreenOff(launcherWasForeground = false))
        guard2.onUserPresent(nowMs = 60_000L, launcherActive = false, blocked = false, idle = true, unlockAnimEnabled = true)
        val laterBack = guard2.onResume(
            nowMs = 65_000L, blocked = false, allOff = false,
            isInteractive = true, isKeyguardLocked = false, unlockAnimEnabled = true,
            explicitAppLaunchWaiting = true, returningToHome = false
        )
        assertFalse("pressing Back 5s after unlocking into external app must play Close", laterBack.suppressClose)
    }

    @Test fun appReturnTrackerFiltersSystemUiKeyguardDreamAndSelfPackages() {
        val self = "zes.grh"
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.android.systemui", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("android", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.android.keyguard", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.android.dreams.basic", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.vendor.lockscreen", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.vendor.biometric", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.google.android.permissioncontroller", null, self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage("com.example.pkg", "com.example.KeyguardHostActivity", self))
        assertTrue(AppReturnTracker.isIgnoredSystemPackage(self, "zes.grh.ui.launcher.Home", self))

        assertFalse(AppReturnTracker.isIgnoredSystemPackage("org.mozilla.firefox", "org.mozilla.fenix.App", self))
        assertFalse(AppReturnTracker.isIgnoredSystemPackage("com.example.notes", "com.example.notes.MainActivity", self))
    }

    private fun assertEquals(expected: Boolean, actual: Boolean) {
        if (expected) assertTrue(actual) else assertFalse(actual)
    }
}
