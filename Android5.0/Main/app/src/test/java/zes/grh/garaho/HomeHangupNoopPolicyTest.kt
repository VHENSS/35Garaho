package zes.grh.garaho

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bug 1 regression contract: Hangup at the settled Home root is a true visual no-op and
 * Drawer→Hangup only dismisses the drawer, with no full reset / window-flag / inset / scroll
 * work. Pure JVM policy tests + source-contract wiring assertions (no Android runtime).
 */
class HomeHangupNoopPolicyTest {

    private val clean = HomeHangupNoopPolicy.State()

    @Test
    fun cleanSettledRootIsRecognised() {
        assertTrue(HomeHangupNoopPolicy.isCleanRoot(clean))
        assertTrue(clean.isCleanRoot)
        // The same state after closing an in-root drawer is clean too.
        assertTrue(HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(clean))
        assertTrue(HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(clean.copy(drawerOpen = true)))
    }

    @Test
    fun anyTransientStateDisqualifiesTheNoopFastPath() {
        val dirty = listOf(
            clean.copy(boardReady = false),
            clean.copy(finishing = true),
            clean.copy(homeResetPending = true),
            clean.copy(hiddenSettingsOpen = true),
            clean.copy(spacePickerOpen = true),
            clean.copy(drawerOpen = true),
            clean.copy(globalScreensOpen = true),
            clean.copy(motionOpening = true),
            clean.copy(motionReturning = true),
            clean.copy(livePreviewActive = true),
            clean.copy(widgetFocusActive = true),
            clean.copy(twoLayerGroup = 1),
            clean.copy(editing = true),
            clean.copy(selectionState = true),
            clean.copy(keypadMoving = true),
            clean.copy(keypadResizing = true),
            clean.copy(scrolledDown = true),
            clean.copy(scrollIdle = false),
            clean.copy(dismissedByThisReturn = 1)
        )
        for (state in dirty) {
            assertFalse("must not be clean: $state", HomeHangupNoopPolicy.isCleanRoot(state))
        }
    }

    @Test
    fun drawerDismissFastPathOnlyIgnoresTheDrawerFlag() {
        val drawerOpen = clean.copy(drawerOpen = true)
        assertFalse(HomeHangupNoopPolicy.isCleanRoot(drawerOpen))
        assertTrue(HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(drawerOpen))
        assertFalse(
            HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(drawerOpen.copy(selectionState = true))
        )
        assertFalse(
            HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(drawerOpen.copy(scrolledDown = true))
        )
        assertFalse(
            HomeHangupNoopPolicy.isCleanRootAfterDrawerDismiss(drawerOpen.copy(dismissedByThisReturn = 1))
        )
    }

    // ---------------------------------------------------------------------------------------
    // ENDCALL DOWN consumption (defence for devices/variants where the platform honours it)
    // ---------------------------------------------------------------------------------------

    @Test
    fun shouldConsumeHangupDownOnlyForAGestureOwner() {
        val end = KeyEvent.KEYCODE_ENDCALL
        val unknown = KeyEvent.KEYCODE_UNKNOWN
        assertTrue(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, end, 0, 0, true))
        assertTrue(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, unknown, 116, 0, true))
        // Repeats of an already-consumed DOWN stay consumed (never a half-handled ENDCALL).
        assertTrue(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, end, 0, 2, true))
        // Dialog callers keep the historical pass-through (consumeDown = false).
        assertFalse(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, end, 0, 0, false))
        // Never consume the UP here (it is decided by the short/long state machine) or other keys.
        assertFalse(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_UP, end, 0, 0, true))
        assertFalse(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F4, 62, 0, true))
        assertFalse(GlobalHomeNavigator.shouldConsumeHangupDown(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0, true))
    }

    // ---------------------------------------------------------------------------------------
    // Source-contract wiring
    // ---------------------------------------------------------------------------------------

    private fun homeSrc(): String = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
    private fun coordSrc(): String =
        File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
    private fun navSrc(): String =
        File("src/main/java/zes/grh/garaho/GlobalHomeNavigator.kt").readText()

    /** Drop line comments so contract checks look at code, not at explanatory prose. */
    private fun codeOnly(src: String): String =
        src.lines().joinToString("\n") { line -> line.substringBefore("//") }

    @Test
    fun homeConsumesHangupDownAndOwnsThePress() {
        val src = homeSrc()
        val dispatch = src.substringAfter("override fun dispatchKeyEvent(event:KeyEvent):Boolean {")
            .substringBefore("private fun touchpadSceneOrNull()")
        assertTrue(
            "Home must consume the ENDCALL DOWN for presses it owns",
            dispatch.contains("handleHangupKey(event, atRootSnapshot = rootAtDown, consumeDown = true)")
        )
        // Lock screen keeps its own unlock policy (not passed through the global handler).
        assertTrue(dispatch.contains("if(lockScreen==null) {"))
    }

    @Test
    fun homeHasTrueNoopFastPathBeforeAnyVisualWork() {
        val src = homeSrc()
        val body = src.substringAfter("private fun performGlobalHomeReturn() {")
            .substringBefore("private fun performHangupTopAction()")
        val firstFastPath = body.indexOf("HomeHangupNoopPolicy.isCleanRoot(hangupNoopState())")
        assertTrue("no-op fast path missing", firstFastPath >= 0)
        // The clean-root branch must return before cancelOpening / Panel / drawer / scroll /
        // bars / prepare / resetForGlobalHome are touched.
        val beforeFirstVisual = codeOnly(body.substring(0, body.indexOf("motion.cancelOpening()")))
        assertTrue(beforeFirstVisual.contains("HomeHangupNoopPolicy.isCleanRoot(hangupNoopState())"))
        assertTrue(beforeFirstVisual.contains("garaho.onHangupAtSettledRoot()"))
        assertFalse(beforeFirstVisual.contains("bars()"))
        assertFalse(beforeFirstVisual.contains("prepare()"))
        assertFalse(beforeFirstVisual.contains("smoothScrollToTopForHangup"))
        assertFalse(beforeFirstVisual.contains("resetForGlobalHome"))
        // The no-op branch must not call the full reset below it: it returns.
        val branch = beforeFirstVisual.substringAfter("if (HomeHangupNoopPolicy.isCleanRoot(hangupNoopState())) {")
        assertTrue(branch.contains("onHangupAtSettledRoot()"))
        assertTrue(branch.contains("return"))
    }

    @Test
    fun drawerOnlyHangupFastReturnsAfterSynchronousDismiss() {
        val src = homeSrc()
        val body = src.substringAfter("private fun performGlobalHomeReturn() {")
            .substringBefore("private fun performHangupTopAction()")
        val dismiss = body.indexOf("val hadDrawer = isDrawerOpen()")
        val fast = body.indexOf("if (hadDrawer && !isDrawerOpen() && HomeHangupNoopPolicy.isCleanRoot(hangupNoopState()))")
        val fullReset = body.indexOf("garaho.resetForGlobalHome()")
        assertTrue(dismiss in 0 until fast)
        assertTrue("drawer fast path must run before the full reset", fast in 0 until fullReset)
        val drawerBranch = codeOnly(body.substring(fast, body.indexOf("return", fast)))
        assertTrue(drawerBranch.contains("prepare()"))
        assertTrue(drawerBranch.contains("onHangupAtSettledRoot()"))
        assertFalse(drawerBranch.contains("bars()"))
        assertFalse(drawerBranch.contains("smoothScrollToTopForHangup"))
        assertFalse(drawerBranch.contains("resetForGlobalHome"))
        // The drawer is dismissed synchronously before the fast-path snapshot is taken.
        assertTrue(body.indexOf("dismissDrawerForReturn()") < fast)
    }

    @Test
    fun coordinatorNoopBookkeepingIsNonVisual() {
        val src = coordSrc()
        val fn = src.substringAfter("fun onHangupAtSettledRoot() {").substringBefore("\n    }")
        assertTrue(fn.contains("cancelQwertyPending()"))
        assertTrue(fn.contains("keyController.barrier()"))
        assertTrue(fn.contains("guardHangupTop()"))
        assertFalse(fn.contains("bars()"))
        assertFalse(fn.contains("requestApplyInsets"))
        assertFalse(fn.contains("invalidate()"))
        assertFalse(fn.contains("smoothScrollToTopForHangup"))
        assertFalse(fn.contains("prepare("))
        // The full reset (other states) is unchanged.
        val reset = src.substringAfter("fun resetForGlobalHome() {").substringBefore("fun barrierAfterHomeReturn()")
        assertTrue(reset.contains("syncThemeAndInsets()"))
        assertTrue(reset.contains("b.smoothScrollToTopForHangup"))
        assertTrue(reset.contains("if (wasGlidingToTop)"))
    }

    @Test
    fun navigatorTracksDismissedScreensAndKeepsDialogPassThrough() {
        val src = navSrc()
        assertTrue(src.contains("var lastReturnDismissedCount: Int = 0"))
        assertTrue(src.contains("lastReturnDismissedCount = snapshot.size"))
        assertTrue(src.contains("fun shouldConsumeHangupDown("))
        assertTrue(src.contains("consumeDown: Boolean = false"))
        // KeypadDialog/other dialog callers do not pass consumeDown -> unchanged pass-through.
        val keypad = File("src/main/java/zes/grh/core/keypad/KeypadDialog.kt").readText()
        assertFalse(keypad.contains("consumeDown = true"))
    }

    @Test
    fun homeThemeAvoidsOpaqueGreyStartingWindow() {
        // KYF42's KCfpEndKeyManagerService finishes the Home task pre-dispatch and starts a new
        // one; the manifest HomeTheme must not flash the opaque #DDDDDD starting window.
        for (path in listOf(
            "src/main/res/values/styles.xml",
            "src/main/res/values-v28/styles.xml",
            "src/main/res/values-v29/styles.xml"
        )) {
            val styles = File(path).readText()
            val homeTheme = codeOnly(
                styles.substringAfter("<style name=\"HomeTheme\" parent=\"AppTheme\">")
                    .substringBefore("</style>")
            )
            assertTrue("$path: HomeTheme needs windowDisablePreview", homeTheme.contains("android:windowDisablePreview"))
            assertTrue("$path: HomeTheme needs transparent windowBackground", homeTheme.contains("android:windowBackground"))
            assertFalse("$path: HomeTheme must not use opaque #DDDDDD", homeTheme.contains("#DDDDDD"))
        }
    }
}
