package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM state-machine coverage for QWERTY long-press Home shortcuts:
 * fresh down → pending → tick → fire once; early up / repeat / slide cancel; text-focus and
 * non-HOME scene suspension; modifiers; per-press re-arming; threshold boundaries.
 */
class QwertyLongPressControllerTest {
    private val wifi = QwertyShortcutTarget.Action(QwertyQuickAction.WIFI)
    private val search = QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH)
    private val app = QwertyShortcutTarget.App("com.example.notes/.MainActivity", "Notes")

    private fun controller(
        bindings: Map<QwertyKey, QwertyShortcutTarget> = mapOf(
            QwertyKey.A to wifi,
            QwertyKey.S to search,
            QwertyKey.NUM_1 to app
        ),
        threshold: Int = 500,
        enabled: Boolean = true,
        scene: QwertyScene = QwertyScene.HOME,
        textFocused: Boolean = false
    ) = QwertyLongPressController(
        bindings = bindings,
        thresholdMs = threshold,
        enabled = enabled,
        scene = scene,
        textInputFocused = textFocused
    )

    private fun down(c: QwertyLongPressController, keyCode: Int, at: Long, meta: Int = 0) =
        c.onDown(keyCode, meta, at)

    // ---- happy path -----------------------------------------------------------------

    @Test fun hold500msFiresExactlyOnceAtTheThreshold() {
        val c = controller()
        val pending = down(c, KeyEvent.KEYCODE_A, 1000)
        assertTrue(pending is QwertyLongPressEvent.Pending)
        assertTrue(pending.consume)
        assertEquals(1500L, (pending as QwertyLongPressEvent.Pending).deadlineMs)
        assertEquals(1500L, c.pendingDeadlineMs)
        assertEquals(QwertyKey.A, c.pendingKey)
        assertEquals(wifi, c.pendingTarget)
        assertTrue(c.isPending)

        assertTrue(c.onTick(1499) is QwertyLongPressEvent.None)
        val fired = c.onTick(1500)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), fired)
        assertTrue(fired.consume)
        assertTrue(c.hasFired)
        assertFalse(c.isPending)
        assertNull(c.pendingDeadlineMs)

        // A late tick, auto-repeat or the eventual UP never fires a second time.
        assertTrue(c.onTick(1501) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(99_000) is QwertyLongPressEvent.None)
        assertTrue(c.onRepeat(KeyEvent.KEYCODE_A, 1600) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onTick(5000) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 2000) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onTick(99_000) is QwertyLongPressEvent.None)
    }

    @Test fun nextFreshPressAfterFiringFiresAgain() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 0)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(500))
        c.onUp(KeyEvent.KEYCODE_A, 600)
        val second = down(c, KeyEvent.KEYCODE_A, 1000)
        assertTrue(second is QwertyLongPressEvent.Pending)
        assertEquals(1500L, (second as QwertyLongPressEvent.Pending).deadlineMs)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(1500))
    }

    @Test fun digitsAndAppTargetsFireOnTheirOwnKeys() {
        val c = controller()
        assertTrue(down(c, KeyEvent.KEYCODE_1, 0) is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.NUM_1, app), c.onTick(500))
        c.onUp(KeyEvent.KEYCODE_1, 600)

        assertTrue(down(c, KeyEvent.KEYCODE_NUMPAD_1, 1000) is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.NUM_1, app), c.onTick(1500))
    }

    @Test fun allThreeThresholdsAreHonoured() {
        for (threshold in listOf(400, 500, 650)) {
            val c = controller(threshold = threshold)
            val pending = down(c, KeyEvent.KEYCODE_A, 1000) as QwertyLongPressEvent.Pending
            assertEquals(1000L + threshold, pending.deadlineMs)
            assertTrue(c.onTick(1000L + threshold - 1) is QwertyLongPressEvent.None)
            assertTrue(c.onTick(1000L + threshold) is QwertyLongPressEvent.Fired)
        }
    }

    @Test fun corruptThresholdFallsBackTo500() {
        val c = controller(threshold = 777)
        val pending = down(c, KeyEvent.KEYCODE_A, 100) as QwertyLongPressEvent.Pending
        assertEquals(600L, pending.deadlineMs)
        assertTrue(c.onTick(599) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(600) is QwertyLongPressEvent.Fired)
    }

    // ---- cancellation paths ----------------------------------------------------------

    @Test fun earlyReleaseCancelsAndNeverFires() {
        val c = controller()
        assertTrue(down(c, KeyEvent.KEYCODE_A, 1000) is QwertyLongPressEvent.Pending)
        assertTrue(c.onTick(1200) is QwertyLongPressEvent.None)
        val up = c.onUp(KeyEvent.KEYCODE_A, 1300)
        assertTrue(up is QwertyLongPressEvent.Cancelled)
        assertTrue(up.consume)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(9000) is QwertyLongPressEvent.None)
        assertNull(c.pendingDeadlineMs)
        // A fresh down after the cancelled press immediately arms again.
        assertTrue(down(c, KeyEvent.KEYCODE_A, 2000) is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(2500))
    }

    @Test fun autoRepeatCancelsPendingAndItsUpIsSuppressed() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        val cancelled = c.onRepeat(KeyEvent.KEYCODE_A, 1100)
        assertEquals(QwertyLongPressEvent.Cancelled(QwertyKey.A), cancelled)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(5000) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 1600) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 1700) is QwertyLongPressEvent.None)
        // Fresh press after the repeat-cancelled press works again.
        assertTrue(down(c, KeyEvent.KEYCODE_S, 3000) is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.S, search), c.onTick(3500))
    }

    @Test fun earlyKeyboardRepeatCanBeToleratedWithoutReArmingWhenConfigured() {
        val c = controller(threshold = 650)
        c.cancelOnRepeat = false
        val pending = down(c, KeyEvent.KEYCODE_A, 0) as QwertyLongPressEvent.Pending
        assertEquals(650L, pending.deadlineMs)
        val repeat = c.onRepeat(KeyEvent.KEYCODE_A, 500)
        assertTrue(repeat is QwertyLongPressEvent.Pending)
        assertTrue(repeat.consume)
        assertEquals(650L, (repeat as QwertyLongPressEvent.Pending).deadlineMs)
        assertTrue(c.onTick(649) is QwertyLongPressEvent.None)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(650))
        // After firing, repeats stay suppressed even in tolerant mode.
        assertTrue(c.onRepeat(KeyEvent.KEYCODE_A, 700) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
    }

    @Test fun repeatCancelsByDefaultToMatchTheBrief() {
        val c = controller(threshold = 650)
        assertTrue(c.cancelOnRepeat)
        down(c, KeyEvent.KEYCODE_A, 0)
        assertTrue(c.onRepeat(KeyEvent.KEYCODE_A, 500) is QwertyLongPressEvent.Cancelled)
        assertTrue(c.onTick(650) is QwertyLongPressEvent.None)
    }

    @Test fun slideOrGestureCancelStopsPendingPress() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        val cancelled = c.onCancel()
        assertEquals(QwertyLongPressEvent.Cancelled(QwertyKey.A), cancelled)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 1600) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onCancel() is QwertyLongPressEvent.None)
        // After an actual fire, cancelling does not undo it and the UP stays suppressed.
        down(c, KeyEvent.KEYCODE_A, 2000)
        assertTrue(c.onTick(2500) is QwertyLongPressEvent.Fired)
        assertTrue(c.onCancel() is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 2600) is QwertyLongPressEvent.Suppressed)
    }

    @Test fun repeatBeforeThresholdIsConsumedButRepeatAfterFireNeverRetriggers() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 0)
        assertTrue(c.onRepeat(KeyEvent.KEYCODE_A, 100) is QwertyLongPressEvent.Cancelled)
        c.onUp(KeyEvent.KEYCODE_A, 200)

        down(c, KeyEvent.KEYCODE_A, 1000)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Fired)
        repeat(5) { assertTrue(c.onRepeat(KeyEvent.KEYCODE_A, 1600L + it) is QwertyLongPressEvent.Suppressed) }
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 9999) is QwertyLongPressEvent.Suppressed)
    }

    @Test fun repeatedFreshDownForSameHeldKeyDoesNotExtendDeadlineOrFireTwice() {
        val c = controller()
        val first = down(c, KeyEvent.KEYCODE_A, 1000) as QwertyLongPressEvent.Pending
        val again = down(c, KeyEvent.KEYCODE_A, 1300) as QwertyLongPressEvent.Pending
        assertEquals(1500L, first.deadlineMs)
        assertEquals(1500L, again.deadlineMs)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Fired)
        // An unexpected duplicate "fresh" down before the UP cannot re-arm the same press.
        assertTrue(down(c, KeyEvent.KEYCODE_A, 1600) is QwertyLongPressEvent.Suppressed)
        assertTrue(c.onTick(2100) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 2200) is QwertyLongPressEvent.Suppressed)
        // Only after the physical release does a new press arm again.
        assertTrue(down(c, KeyEvent.KEYCODE_A, 3000) is QwertyLongPressEvent.Pending)
        assertTrue(c.onTick(3500) is QwertyLongPressEvent.Fired)
    }

    @Test fun pressingAnotherBoundKeySupersedesThePendingOne() {
        val c = controller()
        val a = down(c, KeyEvent.KEYCODE_A, 0) as QwertyLongPressEvent.Pending
        assertEquals(500L, a.deadlineMs)
        val s = down(c, KeyEvent.KEYCODE_S, 100) as QwertyLongPressEvent.Pending
        assertEquals(600L, s.deadlineMs)
        assertEquals(QwertyKey.S, c.pendingKey)
        assertTrue(c.onTick(500) is QwertyLongPressEvent.None)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.S, search), c.onTick(600))
    }

    @Test fun upOrRepeatForAnotherKeyDoesNotDisturbPendingPress() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 0)
        assertTrue(c.onUp(KeyEvent.KEYCODE_S, 100) is QwertyLongPressEvent.None)
        assertTrue(c.onRepeat(KeyEvent.KEYCODE_S, 100) is QwertyLongPressEvent.None)
        assertTrue(c.isPending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(500))
    }

    @Test fun timeGoingBackwardsNeverFires() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        assertTrue(c.onTick(999) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(1000) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(1499) is QwertyLongPressEvent.None)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Fired)
    }

    // ---- suspension: modifiers, text focus, scene, disabled -------------------------

    @Test fun modifierCombinationsAreNeverShortcutKeysAndAreNotConsumed() {
        val c = controller()
        for (meta in listOf(
            KeyEvent.META_ALT_ON, KeyEvent.META_ALT_LEFT_ON, KeyEvent.META_SYM_ON,
            KeyEvent.META_CTRL_ON, KeyEvent.META_META_ON
        )) {
            val r = down(c, KeyEvent.KEYCODE_A, 1000, meta)
            assertTrue("meta=$meta", r is QwertyLongPressEvent.None)
            assertFalse(r.consume)
            assertFalse(c.isPending)
            assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        }
    }

    @Test fun shiftAndUppercaseLetterStillArmTheShortcut() {
        val c = controller()
        val pending = down(c, KeyEvent.KEYCODE_A, 0, KeyEvent.META_SHIFT_ON)
        assertTrue(pending is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, wifi), c.onTick(500))
    }

    @Test fun textInputFocusSuspendsEverythingAndDoesNotConsumeTypedKeys() {
        val c = controller(textFocused = true)
        val r = down(c, KeyEvent.KEYCODE_A, 1000)
        assertTrue(r is QwertyLongPressEvent.None)
        assertFalse(r.consume)
        assertFalse(c.isPending)
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
    }

    @Test fun losingFocusMidPressCancelsInsteadOfFiring() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        c.textInputFocused = true
        val tick = c.onTick(1500)
        assertTrue(tick is QwertyLongPressEvent.Cancelled)
        assertFalse(c.hasFired)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 1600) is QwertyLongPressEvent.Suppressed)
        // Once focus leaves a text field a fresh press works normally.
        c.textInputFocused = false
        assertTrue(down(c, KeyEvent.KEYCODE_A, 2000) is QwertyLongPressEvent.Pending)
        assertTrue(c.onTick(2500) is QwertyLongPressEvent.Fired)
    }

    @Test fun onlyHomeSceneArmsShortcuts() {
        for (scene in listOf(QwertyScene.DRAWER, QwertyScene.OTHER)) {
            val c = controller(scene = scene)
            val r = down(c, KeyEvent.KEYCODE_A, 1000)
            assertTrue(r is QwertyLongPressEvent.None)
            assertFalse(r.consume)
            assertFalse(c.isPending)
            assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        }
    }

    @Test fun leavingHomeMidPressCancelsPendingPress() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        c.scene = QwertyScene.DRAWER
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Cancelled)
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        c.scene = QwertyScene.HOME
        c.onUp(KeyEvent.KEYCODE_A, 1600)
        assertTrue(down(c, KeyEvent.KEYCODE_A, 2000) is QwertyLongPressEvent.Pending)
        assertTrue(c.onTick(2500) is QwertyLongPressEvent.Fired)
    }

    @Test fun disabledMasterSwitchSuspendsAndMidPressDisableCancels() {
        val off = controller(enabled = false)
        val r = down(off, KeyEvent.KEYCODE_A, 1000)
        assertTrue(r is QwertyLongPressEvent.None)
        assertFalse(r.consume)
        assertTrue(off.onTick(9999) is QwertyLongPressEvent.None)

        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 1000)
        c.enabled = false
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Cancelled)
        c.enabled = true
        c.onUp(KeyEvent.KEYCODE_A, 1600)
    }

    @Test fun singleKeyNavReservedLettersAreLeftToTheNavigationLayer() {
        val c = controller(
            bindings = mapOf(QwertyKey.I to wifi, QwertyKey.A to search),
            scene = QwertyScene.HOME,
            textFocused = false
        )
        c.navReservedKeys = setOf(QwertyKey.I, QwertyKey.J, QwertyKey.K, QwertyKey.L)
        val reserved = down(c, KeyEvent.KEYCODE_I, 1000)
        assertTrue(reserved is QwertyLongPressEvent.None)
        assertFalse(reserved.consume)
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        // A non-reserved letter still fires.
        assertTrue(down(c, KeyEvent.KEYCODE_A, 2000) is QwertyLongPressEvent.Pending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.A, search), c.onTick(2500))
    }

    @Test fun syncReadsTheNavigationReservationsFromTheStore() {
        val prefs = QwertyTestPrefs()
        prefs.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_DPAD.id)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_IJKL)
            .apply()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        // Bind while nav is off, then enable it: the stale binding must no longer fire.
        prefs.edit().putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, false).apply()
        store.bind(QwertyKey.I, wifi)
        prefs.edit().putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true).apply()
        val c = QwertyLongPressController()
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertEquals(setOf(QwertyKey.I, QwertyKey.J, QwertyKey.K, QwertyKey.L), c.navReservedKeys)
        val r = down(c, KeyEvent.KEYCODE_I, 1000)
        assertTrue(r is QwertyLongPressEvent.None)
        assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
    }

    @Test fun unboundOrNonQwertyKeysAreIgnoredWithoutConsuming() {
        val c = controller()
        for (code in listOf(
            KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK
        )) {
            val r = down(c, code, 0)
            assertTrue("code=$code", r is QwertyLongPressEvent.None)
            assertFalse(r.consume)
            assertFalse(c.isPending)
            assertTrue(c.onTick(9999) is QwertyLongPressEvent.None)
        }
    }

    // ---- live sync + reset -----------------------------------------------------------

    @Test fun syncRefreshesStoreConfigSceneAndFocus() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.thresholdMs = 400
        store.bind(QwertyKey.Q, QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER))
        val c = QwertyLongPressController()
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        val pending = down(c, KeyEvent.KEYCODE_Q, 0) as QwertyLongPressEvent.Pending
        assertEquals(400L, pending.deadlineMs)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.Q,
            QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER)), c.onTick(400))

        // A later sync sees a changed threshold and a cleared store.
        c.onUp(KeyEvent.KEYCODE_Q, 500)
        store.thresholdMs = 650
        store.clearAll()
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 1000) is QwertyLongPressEvent.None)

        // Disabled store + focus flag come from sync too.
        store.bind(QwertyKey.Q, QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER))
        c.sync(store, QwertyScene.HOME, textInputFocused = true)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 2000) is QwertyLongPressEvent.None)
        c.sync(store, QwertyScene.DRAWER, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 3000) is QwertyLongPressEvent.None)
        store.enabled = false
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 4000) is QwertyLongPressEvent.None)
    }

    @Test fun syncAbandonsAPendingPressWhenTheSceneOrFocusSuspends() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.bind(QwertyKey.Q, QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER))
        val c = QwertyLongPressController()
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 0) is QwertyLongPressEvent.Pending)

        // Drawer opens before the timer: the pending HOME press is abandoned, never fired there.
        c.sync(store, QwertyScene.DRAWER, textInputFocused = false)
        assertFalse(c.isPending)
        assertTrue(c.onTick(500) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_Q, 600) is QwertyLongPressEvent.None)

        // Text focus gained before the timer has the same effect.
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 1000) is QwertyLongPressEvent.Pending)
        c.sync(store, QwertyScene.HOME, textInputFocused = true)
        assertFalse(c.isPending)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.None)

        // A no-op sync while still eligible keeps the pending press intact.
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(down(c, KeyEvent.KEYCODE_Q, 2000) is QwertyLongPressEvent.Pending)
        c.sync(store, QwertyScene.HOME, textInputFocused = false)
        assertTrue(c.isPending)
        assertEquals(QwertyLongPressEvent.Fired(QwertyKey.Q,
            QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER)), c.onTick(2500))
    }

    @Test fun resetClearsAnyInFlightPress() {
        val c = controller()
        down(c, KeyEvent.KEYCODE_A, 0)
        c.reset()
        assertFalse(c.isPending)
        assertNull(c.pendingKey)
        assertNull(c.pendingDeadlineMs)
        assertTrue(c.onTick(500) is QwertyLongPressEvent.None)
        assertTrue(c.onUp(KeyEvent.KEYCODE_A, 600) is QwertyLongPressEvent.None)
        // A fresh press after reset is unaffected.
        assertTrue(down(c, KeyEvent.KEYCODE_A, 1000) is QwertyLongPressEvent.Pending)
        assertTrue(c.onTick(1500) is QwertyLongPressEvent.Fired)
    }

    @Test fun consumedFlagsDistinguishRecognisedPressesFromOrdinaryEvents() {
        val c = controller()
        assertFalse(c.onTick(0).consume)
        val pending = down(c, KeyEvent.KEYCODE_A, 0)
        assertTrue(pending.consume)
        val fired = c.onTick(500)
        assertTrue(fired.consume)
        val up = c.onUp(KeyEvent.KEYCODE_A, 600)
        assertTrue(up.consume)
        assertFalse(c.onUp(KeyEvent.KEYCODE_A, 700).consume)
        assertFalse(down(c, KeyEvent.KEYCODE_Z, 800).consume)
    }
}
