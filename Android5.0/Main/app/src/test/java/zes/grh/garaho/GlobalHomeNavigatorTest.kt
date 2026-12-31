package zes.grh.garaho

import android.view.KeyEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import zes.grh.garaho.GlobalHomeNavigator.HangupDecision
import java.io.File

/**
 * Pure JVM coverage for the shared hang-up key state machine and the global home-return
 * orchestration. No Android framework method is invoked at runtime: KeyEvent constants are
 * compile-time inlined, and the orchestrator tests use plain callbacks / fakes.
 */
class GlobalHomeNavigatorTest {

    @Before
    fun setUp() {
        GlobalHomeNavigator.resetForTest()
    }

    @After
    fun tearDown() {
        GlobalHomeNavigator.resetForTest()
    }

    private fun down(
        key: Int = KeyEvent.KEYCODE_ENDCALL,
        scan: Int = 0,
        now: Long,
        repeat: Int = 0
    ): HangupDecision = GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_DOWN, key, scan, repeat, now)

    private fun up(
        key: Int = KeyEvent.KEYCODE_ENDCALL,
        scan: Int = 0,
        now: Long,
        repeat: Int = 0
    ): HangupDecision = GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_UP, key, scan, repeat, now)

    // ---------------------------------------------------------------------------------------
    // Hang-up key state machine
    // ---------------------------------------------------------------------------------------

    @Test
    fun shortEndcallPressReturnsHome() {
        assertEquals(HangupDecision.NONE, down(now = 1_000))
        assertEquals(HangupDecision.RETURN_HOME, up(now = 1_100))
        // Tracker was cleared by the return: a duplicated trailing UP must be ignored.
        assertEquals(HangupDecision.NONE, up(now = 1_120))
    }

    @Test
    fun longPressAt650msIsConsumedAndDoesNotReturnHome() {
        assertEquals(650L, GlobalHomeNavigator.HANGUP_LONG_PRESS_MS)
        assertEquals(HangupDecision.NONE, down(now = 1_000))
        assertEquals(HangupDecision.CONSUMED, up(now = 1_650))
        // 649 ms is still a short press.
        assertEquals(HangupDecision.NONE, down(now = 2_000))
        assertEquals(HangupDecision.RETURN_HOME, up(now = 2_649))
    }

    @Test
    fun veryLongPressNeverReturnsHome() {
        assertEquals(HangupDecision.NONE, down(now = 1_000))
        assertEquals(HangupDecision.CONSUMED, up(now = 5_000))
        assertEquals(HangupDecision.NONE, up(now = 5_010))
    }

    @Test
    fun autoRepeatDownEventsAreIgnoredAndDoNotResetTheHoldTimer() {
        assertEquals(HangupDecision.NONE, down(now = 1_000))
        assertEquals(HangupDecision.NONE, down(now = 1_200, repeat = 1))
        assertEquals(HangupDecision.NONE, down(now = 1_400, repeat = 2))
        // Hold is measured from the original fresh DOWN at 1_000, not from the last repeat.
        assertEquals(HangupDecision.CONSUMED, up(now = 1_700))
    }

    @Test
    fun repeatDownWithoutAFreshPressIsIgnored() {
        assertEquals(HangupDecision.NONE, down(now = 1_000, repeat = 2))
        assertEquals(HangupDecision.NONE, up(now = 1_050))
    }

    @Test
    fun f4AndScan62AreNeverHangupKeys() {
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_F4, 62))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_UNKNOWN, 62))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_F4, 116))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_F1, 59))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_F2, 60))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_F3, 61))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_BACK, 116))

        assertEquals(HangupDecision.NONE, down(KeyEvent.KEYCODE_F4, 62, now = 1_000))
        assertEquals(HangupDecision.NONE, up(KeyEvent.KEYCODE_F4, 62, now = 1_100))
        // F4 must not be left half-tracked either: a following real hang-up still works.
        assertEquals(HangupDecision.NONE, down(now = 2_000))
        assertEquals(HangupDecision.RETURN_HOME, up(now = 2_050))
    }

    @Test
    fun unknownKeyWithScan116IsTheKyf42HangupFallback() {
        assertTrue(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_ENDCALL, 0))
        assertTrue(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_ENDCALL, 116))
        assertTrue(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_UNKNOWN, 116))
        assertFalse(GlobalHomeNavigator.isHangupKey(KeyEvent.KEYCODE_UNKNOWN, 0))

        assertEquals(HangupDecision.NONE, down(KeyEvent.KEYCODE_UNKNOWN, 116, now = 1_000))
        assertEquals(HangupDecision.RETURN_HOME, up(KeyEvent.KEYCODE_UNKNOWN, 116, now = 1_050))
    }

    @Test
    fun unpairedUpEventsAreIgnored() {
        assertEquals(HangupDecision.NONE, up(now = 1_000))
        assertEquals(HangupDecision.NONE, up(KeyEvent.KEYCODE_UNKNOWN, 116, now = 1_001))
        // A later genuine press still works.
        assertEquals(HangupDecision.NONE, down(now = 2_000))
        assertEquals(HangupDecision.RETURN_HOME, up(now = 2_020))
    }

    @Test
    fun nonKeyActionsDoNotChangeTheTracker() {
        assertEquals(HangupDecision.NONE, GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_MULTIPLE, KeyEvent.KEYCODE_ENDCALL, 0, 0, 1_000))
        assertEquals(HangupDecision.NONE, GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_MULTIPLE, KeyEvent.KEYCODE_ENDCALL, 0, 0, 1_100))
        assertEquals(HangupDecision.NONE, up(now = 1_200))
    }

    // ---------------------------------------------------------------------------------------
    // Dismisser stack / Home reset orchestration
    // ---------------------------------------------------------------------------------------

    @Test
    fun dismissersRunTopmostFirstThenHomeReset() {
        val events = mutableListOf<String>()
        val first = Any()
        val second = Any()
        val home = Any()
        GlobalHomeNavigator.registerDismisser(first) { events += "dismiss:first" }
        GlobalHomeNavigator.registerDismisser(second) { events += "dismiss:second" }
        GlobalHomeNavigator.installHomeReset(home) { events += "homeReset" }
        assertTrue(GlobalHomeNavigator.hasHomeReset())

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("dismiss:second", "dismiss:first", "homeReset"), events)
    }

    @Test
    fun registeringTheSameOwnerReplacesItsOldHook() {
        val owner = Any()
        val events = mutableListOf<String>()
        GlobalHomeNavigator.registerDismisser(owner) { events += "old" }
        GlobalHomeNavigator.registerDismisser(owner) { events += "new" }

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("new"), events)
    }

    @Test
    fun throwingDismisserIsIsolatedAndRemainingDialogsStillClose() {
        val events = mutableListOf<String>()
        val a = Any()
        val b = Any()
        val c = Any()
        val home = Any()
        GlobalHomeNavigator.registerDismisser(a) { events += "a" }
        GlobalHomeNavigator.registerDismisser(b) {
            events += "b"
            error("dismisser boom")
        }
        GlobalHomeNavigator.registerDismisser(c) { events += "c" }
        GlobalHomeNavigator.installHomeReset(home) { events += "reset" }

        // Must not throw, and the failing dismisser must not stop c, a or the home reset.
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("c", "b", "a", "reset"), events)

        // Failed entries were already removed by the snapshot; they are not retried.
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("c", "b", "a", "reset", "reset"), events)
    }

    @Test
    fun throwingHomeResetIsIsolatedAndTheReentrancyFlagIsRestored() {
        val home = Any()
        var resetCalls = 0
        GlobalHomeNavigator.installHomeReset(home) {
            resetCalls++
            error("home reset boom")
        }
        GlobalHomeNavigator.registerDismisser(Any()) { }

        // Must not throw.
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(1, resetCalls)
        // `returning` was cleared in finally, so a subsequent return runs again.
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(2, resetCalls)
    }

    @Test
    fun dismisserThatCallsReturnAgainDoesNotRecurse() {
        val events = mutableListOf<String>()
        val a = Any()
        val b = Any()
        val home = Any()
        GlobalHomeNavigator.registerDismisser(a) {
            events += "dismiss:a"
            GlobalHomeNavigator.returnToHomeRoot()
            events += "dismiss:a:done"
        }
        GlobalHomeNavigator.registerDismisser(b) { events += "dismiss:b" }
        GlobalHomeNavigator.installHomeReset(home) { events += "reset" }

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("dismiss:b", "dismiss:a", "dismiss:a:done", "reset"), events)
    }

    @Test
    fun homeResetThatCallsReturnAgainDoesNotRecurse() {
        val events = mutableListOf<String>()
        val home = Any()
        GlobalHomeNavigator.registerDismisser(Any()) { events += "dismiss" }
        GlobalHomeNavigator.installHomeReset(home) {
            events += "reset"
            GlobalHomeNavigator.returnToHomeRoot()
            events += "reset:done"
        }

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("dismiss", "reset", "reset:done"), events)
    }

    @Test
    fun dismisserRegisteredWhileClosingIsDeferredToTheNextReturn() {
        val events = mutableListOf<String>()
        val a = Any()
        val b = Any()
        val late = Any()
        GlobalHomeNavigator.registerDismisser(a) { events += "a" }
        GlobalHomeNavigator.registerDismisser(b) {
            events += "b"
            GlobalHomeNavigator.registerDismisser(late) { events += "late" }
        }

        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("b", "a"), events)

        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("b", "a", "late"), events)
    }

    @Test
    fun trackerIsResetBeforeTheHomeResetRunsSoATrailingUpCannotRetrigger() {
        val events = mutableListOf<String>()
        GlobalHomeNavigator.installHomeReset(Any()) {
            events += "reset"
            // An OEM dispatcher may deliver a trailing release after the modal window goes.
            val trailing = GlobalHomeNavigator.decideHangup(
                KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENDCALL, 0, 0, 1_200
            )
            events += "trailing=$trailing"
        }
        GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENDCALL, 0, 0, 1_000)

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("reset", "trailing=${HangupDecision.NONE}"), events)
    }

    @Test
    fun dismissAllScreensClosesTopmostFirstWithoutRunningTheHomeReset() {
        val events = mutableListOf<String>()
        val a = Any()
        val b = Any()
        GlobalHomeNavigator.registerDismisser(a) { events += "a" }
        GlobalHomeNavigator.registerDismisser(b) { events += "b" }
        GlobalHomeNavigator.installHomeReset(Any()) { events += "reset" }

        GlobalHomeNavigator.dismissAllScreens()

        assertEquals(listOf("b", "a"), events)
        assertTrue("Home reset is only uninstalled explicitly", GlobalHomeNavigator.hasHomeReset())
    }

    @Test
    fun uninstallHomeResetClearsTheResetOwnedDismissersAndTheHangupTracker() {
        val owner = Any()
        val other = Any()
        val events = mutableListOf<String>()
        GlobalHomeNavigator.installHomeReset(owner) { events += "reset" }
        GlobalHomeNavigator.registerDismisser(owner) { events += "owner-dismiss" }
        GlobalHomeNavigator.registerDismisser(other) { events += "other-dismiss" }
        GlobalHomeNavigator.decideHangup(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENDCALL, 0, 0, 1_000)

        GlobalHomeNavigator.uninstallHomeReset(owner)

        assertFalse(GlobalHomeNavigator.hasHomeReset())
        // The tracked DOWN was cleared as well, so its UP is unpaired.
        assertEquals(HangupDecision.NONE, up(now = 1_050))
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("other-dismiss"), events)
    }

    @Test
    fun uninstallingAnUnrelatedOwnerLeavesTheInstalledResetInPlace() {
        val home = Any()
        val events = mutableListOf<String>()
        GlobalHomeNavigator.installHomeReset(home) { events += "reset" }
        GlobalHomeNavigator.uninstallHomeReset(Any())
        assertTrue(GlobalHomeNavigator.hasHomeReset())
        GlobalHomeNavigator.returnToHomeRoot()
        assertEquals(listOf("reset"), events)
    }

    // ---------------------------------------------------------------------------------------
    // Rollback / preview / music contract simulation
    // ---------------------------------------------------------------------------------------

    /**
     * Mirrors the intended Home.performGlobalHomeReturn() + coordinator resetForGlobalHome()
     * contract: roll back uncommitted move/resize/preview, clear transient modes and scroll
     * home to top, while music playback state is never touched by a global home return.
     */
    private class FakeHomeReturnState {
        var keypadMoveActive = true
        var keypadResizeActive = true
        var previewActive = true
        var previewCommitted = false
        var selectionActive = true
        var twoLayerActive = true
        var musicPlaying = true
        var musicTrack = "ambient"
        var scrolledToTop = false

        fun resetForGlobalHome(events: MutableList<String>) {
            events += "homeReset"
            if (keypadMoveActive) {
                keypadMoveActive = false
                events += "rollback:move"
            }
            if (keypadResizeActive) {
                keypadResizeActive = false
                events += "rollback:resize"
            }
            if (previewActive) {
                previewActive = false
                previewCommitted = false
                events += "rollback:preview"
            }
            selectionActive = false
            twoLayerActive = false
            scrolledToTop = true
        }
    }

    @Test
    fun globalHomeReturnRollsBackUncommittedEditsAndLeavesMusicAlone() {
        val events = mutableListOf<String>()
        val state = FakeHomeReturnState()
        val editor = Any()
        GlobalHomeNavigator.registerDismisser(editor) { events += "dismiss:editor" }
        GlobalHomeNavigator.installHomeReset(state) { state.resetForGlobalHome(events) }

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(
            listOf(
                "dismiss:editor",
                "homeReset",
                "rollback:move",
                "rollback:resize",
                "rollback:preview"
            ),
            events
        )
        assertFalse("uncommitted move is rolled back", state.keypadMoveActive)
        assertFalse("uncommitted resize is rolled back", state.keypadResizeActive)
        assertFalse("uncommitted live preview is rolled back", state.previewActive)
        assertFalse("home return must never commit the preview", state.previewCommitted)
        assertFalse("selection state is left", state.selectionActive)
        assertFalse("two-layer * / # mode is left", state.twoLayerActive)
        assertTrue("home scrolls to top", state.scrolledToTop)

        // Music playback is deliberately untouched.
        assertTrue(state.musicPlaying)
        assertEquals("ambient", state.musicTrack)
    }

    @Test
    fun globalHomeReturnWithNoHomeResetStillDismissesEveryDialog() {
        val events = mutableListOf<String>()
        GlobalHomeNavigator.registerDismisser(Any()) { events += "a" }
        GlobalHomeNavigator.registerDismisser(Any()) { events += "b" }

        GlobalHomeNavigator.returnToHomeRoot()

        assertEquals(listOf("b", "a"), events)
        assertFalse(GlobalHomeNavigator.hasHomeReset())
    }

    // ---------------------------------------------------------------------------------------
    // F4: exported-Home reset intent trust boundary
    // ---------------------------------------------------------------------------------------

    @Test
    fun customResetActionRequiresTheCurrentProcessToken() {
        val token = GlobalHomeNavigator.INTERNAL_RESET_TOKEN
        assertTrue("the internally issued action + token is accepted",
            GlobalHomeNavigator.isTrustedResetIntent(GlobalHomeNavigator.ACTION_RETURN_HOME, emptySet(), token))
        assertFalse("custom action without a token is a foreign caller",
            GlobalHomeNavigator.isTrustedResetIntent(GlobalHomeNavigator.ACTION_RETURN_HOME, emptySet(), null))
        assertFalse("guessed/stale token must not authorize the custom action",
            GlobalHomeNavigator.isTrustedResetIntent(GlobalHomeNavigator.ACTION_RETURN_HOME, emptySet(), "forged"))
        assertFalse("arbitrary action + stolen token is not a reset",
            GlobalHomeNavigator.isTrustedResetIntent("android.intent.action.VIEW", emptySet(), token))
    }

    @Test
    fun homeLauncherIntentStaysTrustedWhilePlainBooleanExtraIsGone() {
        // Public HOME contract (needed when another app launches the launcher / HOME key).
        assertTrue(GlobalHomeNavigator.isTrustedResetIntent(
            "android.intent.action.MAIN", setOf("android.intent.category.HOME"), null))
        assertFalse("MAIN without CATEGORY_HOME is not a launcher reset",
            GlobalHomeNavigator.isTrustedResetIntent("android.intent.action.MAIN", emptySet(), null))
        assertFalse("wrong category is not a launcher reset",
            GlobalHomeNavigator.isTrustedResetIntent("android.intent.action.MAIN", setOf("android.intent.category.LAUNCHER"), null))

        // Source contract: the old untrusted boolean-extra gate is removed; internalResetIntent
        // carries the per-process token and the receiver reads/validates it.
        val src = File("src/main/java/zes/grh/garaho/GlobalHomeNavigator.kt").readText()
        assertFalse("old EXTRA_RETURN_HOME gate must be gone", src.contains("EXTRA_RETURN_HOME"))
        assertFalse("getBooleanExtra reset gate must be gone", src.contains("getBooleanExtra("))
        assertTrue("internalResetIntent must attach the random token",
            src.contains("putExtra(EXTRA_RESET_TOKEN, INTERNAL_RESET_TOKEN)"))
        assertTrue("isHomeResetIntent must validate the token",
            src.contains("intent.getStringExtra(EXTRA_RESET_TOKEN)"))
        assertTrue("isHomeResetIntent must route through the pure trust decision",
            src.contains("isTrustedResetIntent("))
    }
}
