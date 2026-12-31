package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.TestMemoryPrefs

/**
 * End-to-end (controller-level, pure JVM) checks that the device input layer is actually wired
 * into HardwareKeyController.dispatchWithMeta: GARAHO remains untouched, while non-GARAHO
 * presets produce real logical key events through the same anti-bleedthrough state machine.
 */
class DeviceInputDispatchTest {
    private class Scheduler(var now: Long = 1000L) : HardwareKeyController.KeyScheduler {
        data class Entry(val at: Long, val task: Runnable)
        private val queue = mutableListOf<Entry>()
        override fun postDelayed(delayMs: Long, task: Runnable) {
            queue.removeAll { it.task === task }
            queue.add(Entry(now + delayMs, task))
        }
        override fun cancel(task: Runnable) { queue.removeAll { it.task === task } }
        fun advanceBy(ms: Long) {
            val target = now + ms
            while (true) {
                val next = queue.filter { it.at <= target }.minByOrNull { it.at } ?: break
                queue.remove(next)
                now = next.at
                next.task.run()
            }
            now = target
        }
    }

    private class Recording : HardwareKeyController.Listener {
        val events = mutableListOf<String>()
        override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
            events.add("repeat:$key:$repeatCount"); return true
        }
        override fun onShortPress(key: GarahoKey): Boolean {
            if (key == GarahoKey.UNKNOWN) return false
            events.add("short:$key"); return true
        }
        override fun onLongPress(key: GarahoKey): Boolean { events.add("long:$key"); return true }
    }

    private class Fixture(preset: DevicePreset, textFocused: () -> Boolean = { false }) {
        val prefs = TestMemoryPrefs()
        val cfg: DeviceInputConfig
        val sched = Scheduler()
        val listener = Recording()
        val ctrl: HardwareKeyController

        init {
            prefs.edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
            cfg = DeviceInputConfig(prefs)
            ctrl = HardwareKeyController(KeyConfig(prefs), { sched.now }, sched)
            ctrl.deviceInput = DeviceInputLayer(cfg, textFocused)
            ctrl.listener = listener
        }

        fun down(keyCode: Int, meta: Int = 0) = ctrl.dispatchWithMeta(KeyEvent.ACTION_DOWN, keyCode, meta)
        fun up(keyCode: Int, meta: Int = 0) = ctrl.dispatchWithMeta(KeyEvent.ACTION_UP, keyCode, meta)
        fun tap(keyCode: Int, meta: Int = 0) {
            down(keyCode, meta); up(keyCode, meta); sched.now += 100 // stay clear of the 35ms debounce
        }
    }

    // ---------------------------------------------------------------- GARAHO zero regression

    @Test fun garahoStarPoundRemainDialKeysAndNewMappingsAreNeverDispatched() {
        val f = Fixture(DevicePreset.GARAHO_FLIP)
        f.tap(KeyEvent.KEYCODE_STAR)
        f.tap(KeyEvent.KEYCODE_POUND)
        assertEquals(listOf("short:STAR", "short:POUND"), f.listener.events)

        f.listener.events.clear()
        assertFalse("BACKSPACE is not Back on GARAHO", f.down(KeyEvent.KEYCODE_DEL))
        assertFalse("TAB is not mapped on GARAHO", f.down(KeyEvent.KEYCODE_TAB))
        assertFalse(f.down(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON))
        assertFalse(f.down(KeyEvent.KEYCODE_I))
        assertTrue(f.listener.events.isEmpty())
    }

    @Test fun garahoDispatchMatchesLegacyWhenDeviceLayerAbsent() {
        fun run(withLayer: Boolean): List<String> {
            val f = Fixture(DevicePreset.GARAHO_FLIP)
            if (!withLayer) f.ctrl.deviceInput = null
            f.tap(KeyEvent.KEYCODE_STAR)
            f.tap(KeyEvent.KEYCODE_DPAD_DOWN)
            f.tap(KeyEvent.KEYCODE_DPAD_CENTER)
            return f.listener.events
        }
        assertEquals(run(false), run(true))
        assertTrue(run(true).contains("short:STAR"))
    }

    // ---------------------------------------------------------------- non-GARAHO real dispatch

    @Test fun softkeySubstitutesReachTheSoftkeyListener() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        f.tap(KeyEvent.KEYCODE_STAR)
        f.tap(KeyEvent.KEYCODE_POUND)
        assertEquals(listOf("short:SOFT_LEFT_BOTTOM", "short:SOFT_RIGHT_BOTTOM"), f.listener.events)
    }

    @Test fun customSoftkeyAndConfirmRemapsReachTheListener() {
        val f = Fixture(DevicePreset.QWERTY_PLAIN)
        f.cfg.softLeftKeyCode = KeyEvent.KEYCODE_LEFT_BRACKET
        f.cfg.softRightKeyCode = KeyEvent.KEYCODE_RIGHT_BRACKET
        f.cfg.confirmKeyCode = KeyEvent.KEYCODE_SPACE
        f.tap(KeyEvent.KEYCODE_LEFT_BRACKET)
        f.tap(KeyEvent.KEYCODE_RIGHT_BRACKET)
        f.tap(KeyEvent.KEYCODE_SPACE)
        assertEquals(
            listOf("short:SOFT_LEFT_BOTTOM", "short:SOFT_RIGHT_BOTTOM", "short:OK"),
            f.listener.events
        )
    }

    @Test fun backspaceBecomesBackAndTabShiftTabCycle() {
        val f = Fixture(DevicePreset.KEYPAD_T9)
        f.tap(KeyEvent.KEYCODE_DEL)
        f.tap(KeyEvent.KEYCODE_TAB)
        f.tap(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON)
        assertEquals(
            listOf("short:BACK", "repeat:DPAD_DOWN:0", "repeat:DPAD_UP:0"),
            f.listener.events
        )
    }

    @Test fun altSymAndSingleKeyLettersProduceRealDpadSteps() {
        val f = Fixture(DevicePreset.QWERTY_TOUCHPAD)
        f.tap(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON)
        f.tap(KeyEvent.KEYCODE_K, KeyEvent.META_SYM_ON)
        f.tap(KeyEvent.KEYCODE_W, KeyEvent.META_ALT_ON)
        assertEquals(listOf("repeat:DPAD_UP:0", "repeat:DPAD_DOWN:0", "repeat:DPAD_UP:0"), f.listener.events)

        f.listener.events.clear()
        f.tap(KeyEvent.KEYCODE_I)
        assertTrue("bare I is inert while single-key nav is off", f.listener.events.isEmpty())

        f.cfg.singleKeyNav = true
        f.tap(KeyEvent.KEYCODE_J)
        f.tap(KeyEvent.KEYCODE_L)
        assertEquals(listOf("repeat:DPAD_LEFT:0", "repeat:DPAD_RIGHT:0"), f.listener.events)
    }

    @Test fun textFocusSuspendsEveryNewMappingAtTheControllerLevel() {
        var textFocused = true
        val f = Fixture(DevicePreset.QWERTY_PLAIN) { textFocused }
        f.cfg.singleKeyNav = true
        f.cfg.confirmKeyCode = KeyEvent.KEYCODE_SPACE
        f.cfg.softLeftKeyCode = KeyEvent.KEYCODE_LEFT_BRACKET

        assertFalse("Backspace is left to the text field", f.down(KeyEvent.KEYCODE_DEL)); f.up(KeyEvent.KEYCODE_DEL); f.sched.now += 100
        assertFalse("TAB is left to the text field", f.down(KeyEvent.KEYCODE_TAB)); f.up(KeyEvent.KEYCODE_TAB); f.sched.now += 100
        assertFalse("Alt+I is a text/IME action", f.down(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON)); f.up(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON); f.sched.now += 100
        assertFalse("bare I stays typed text", f.down(KeyEvent.KEYCODE_I)); f.up(KeyEvent.KEYCODE_I); f.sched.now += 100
        assertFalse("remapped confirm is suspended", f.down(KeyEvent.KEYCODE_SPACE)); f.up(KeyEvent.KEYCODE_SPACE); f.sched.now += 100
        assertFalse("remapped softkey is suspended", f.down(KeyEvent.KEYCODE_LEFT_BRACKET)); f.up(KeyEvent.KEYCODE_LEFT_BRACKET); f.sched.now += 100
        assertTrue(f.listener.events.isEmpty())

        textFocused = false
        f.sched.now += 100
        f.tap(KeyEvent.KEYCODE_DEL)
        assertEquals(listOf("short:BACK"), f.listener.events)
    }

    @Test fun longPressEnterOpensContextMenuPathWithOkLongPress() {
        val f = Fixture(DevicePreset.QWERTY_DPAD)
        f.ctrl.longPressableKeys = setOf(GarahoKey.OK)
        f.down(KeyEvent.KEYCODE_ENTER)
        f.sched.advanceBy(KeyConfig(f.prefs).longPressMs.toLong() + 10L)
        f.up(KeyEvent.KEYCODE_ENTER)
        assertEquals(listOf("long:OK"), f.listener.events)
    }

    @Test fun remappedConfirmSupportsLongPressToo() {
        val f = Fixture(DevicePreset.KEYPAD_T9)
        f.cfg.confirmKeyCode = KeyEvent.KEYCODE_SPACE
        f.ctrl.longPressableKeys = setOf(GarahoKey.OK)
        f.down(KeyEvent.KEYCODE_SPACE)
        f.sched.advanceBy(KeyConfig(f.prefs).longPressMs.toLong() + 10L)
        f.up(KeyEvent.KEYCODE_SPACE)
        assertEquals(listOf("long:OK"), f.listener.events)
    }

    @Test fun upAfterMappedDownIsAlwaysConsumedAndDoesNotFireShortTwice() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        assertTrue(f.down(KeyEvent.KEYCODE_TAB))
        assertTrue(f.up(KeyEvent.KEYCODE_TAB))
        // A stray second UP for the unmapped TAB code is not a new short press.
        f.up(KeyEvent.KEYCODE_TAB)
        assertEquals(listOf("repeat:DPAD_DOWN:0"), f.listener.events)
    }
}
