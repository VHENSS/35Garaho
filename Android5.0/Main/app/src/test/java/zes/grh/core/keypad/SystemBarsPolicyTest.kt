package zes.grh.core.keypad

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** APP_CUSTOM bottom nav-bar hiding must stay strictly decoupled from top status-bar visibility. */
class SystemBarsPolicyTest {
    @Test fun appCustomBottomHidingNeverHidesTheTopStatusBarByDefault() {
        val plan = SystemBarsPolicy.dialogPlan(
            engineId = SystemBarsPolicy.ENGINE_APP_CUSTOM,
            autoHideSystemNavInCustom = true,
            hideStatusBar = false
        )
        assertTrue(plan.hideNav)
        assertFalse(plan.hideStatus)
        assertFalse("legacy FULLSCREEN must not be set when status bar stays visible", plan.legacyFullscreen)
        assertFalse("layout-fullscreen must not be tied to bottom bar hiding", plan.legacyLayoutFullscreen)
        assertTrue(plan.legacyHideNavigation)
        assertTrue(plan.legacyLayoutHideNavigation)
        assertTrue(plan.legacyImmersiveSticky)
        assertFalse(plan.hideStatusBars)
        assertTrue(plan.hideNavigationBars)
    }

    @Test fun explicitTopStatusBarHideAddsFullscreenFlags() {
        val plan = SystemBarsPolicy.dialogPlan(
            engineId = SystemBarsPolicy.ENGINE_APP_CUSTOM,
            autoHideSystemNavInCustom = true,
            hideStatusBar = true
        )
        assertTrue(plan.hideStatus)
        assertTrue(plan.legacyFullscreen)
        assertTrue(plan.legacyLayoutFullscreen)
        assertTrue(plan.hideStatusBars)
        assertTrue(plan.hideNavigationBars)
    }

    @Test fun oemNativeKeepsSystemBarsUnlessExplicitlyHidden() {
        val plan = SystemBarsPolicy.dialogPlan(
            engineId = SystemBarsPolicy.ENGINE_OEM_NATIVE,
            autoHideSystemNavInCustom = true,
            hideStatusBar = false
        )
        assertFalse(plan.hideNav)
        assertFalse(plan.hideStatus)
        assertFalse(plan.legacyFullscreen)
        assertFalse(plan.legacyHideNavigation)
        assertFalse(plan.hideStatusBars)
        assertFalse(plan.hideNavigationBars)
    }

    @Test fun appCustomAutoHideOffAlsoLeavesBothBarsVisibleByDefault() {
        val plan = SystemBarsPolicy.dialogPlan(
            engineId = SystemBarsPolicy.ENGINE_APP_CUSTOM,
            autoHideSystemNavInCustom = false,
            hideStatusBar = false
        )
        assertFalse(plan.hideNav)
        assertFalse(plan.hideStatus)
        assertFalse(plan.legacyFullscreen)
        assertFalse(plan.hideStatusBars)
        assertFalse(plan.hideNavigationBars)
    }

    @Test fun homePolicyHasTheSameDecoupling() {
        val plan = SystemBarsPolicy.homePlan(hideStatusBar = false, hideNavBar = true, oemNative = false)
        assertTrue(plan.hideNav)
        assertFalse(plan.hideStatus)
        assertFalse(plan.legacyFullscreen)
        assertFalse(plan.hideStatusBars)
        assertTrue(plan.hideNavigationBars)
        val hidden = SystemBarsPolicy.homePlan(hideStatusBar = true, hideNavBar = true, oemNative = false)
        assertTrue(hidden.legacyFullscreen)
        assertTrue(hidden.hideStatusBars)
        val native = SystemBarsPolicy.homePlan(hideStatusBar = false, hideNavBar = true, oemNative = true)
        assertFalse(native.hideNav)
        assertFalse(native.hideStatus)
    }

    @Test fun statusBarPreferenceDefaultIsVisibleFalseHide() {
        // Mirrors Home/OemSoftkeyBridge reads: getBoolean("status", false).
        val defaultHide: Boolean = false
        val plan = SystemBarsPolicy.dialogPlan(
            engineId = SystemBarsPolicy.ENGINE_APP_CUSTOM,
            autoHideSystemNavInCustom = true,
            hideStatusBar = defaultHide
        )
        assertFalse(plan.hideStatusBars)
        assertFalse(plan.legacyFullscreen)
    }
}
