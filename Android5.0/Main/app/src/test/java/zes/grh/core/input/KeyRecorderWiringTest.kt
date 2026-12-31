package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig

/**
 * Controller-level (pure JVM) coverage for the press-any-key recorder wiring:
 * `DeviceInputLayer.map(keyCode, metaState, scanCode)` + `mapLongPress` and the
 * HardwareKeyController's scanCode/long-press carry-through.
 *
 * Locks: recorded combo/meta matching, scan-only OEM keys, recorded long-press firing,
 * text-focus suspension, GARAHO_FLIP zero-regression, legacy fall-through for unmatched
 * keys, short/long coexistence, and UP anti-bleedthrough.
 */
class KeyRecorderWiringTest {
    private class Scheduler(var now: Long = 1000L) : HardwareKeyController.KeyScheduler {
        private data class Entry(val at: Long, val task: Runnable)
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
        val prefs = TouchpadTestPrefs()
        val sched = Scheduler()
        val listener = Recording()
        val config: DeviceInputConfig
        val ctrl: HardwareKeyController

        init {
            prefs.edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
            config = DeviceInputConfig(prefs)
            ctrl = HardwareKeyController(KeyConfig(prefs), { sched.now }, sched)
            ctrl.deviceInput = DeviceInputLayer(config, textFocused)
            ctrl.listener = listener
        }

        fun down(keyCode: Int, meta: Int = 0, scan: Int = 0) =
            ctrl.dispatchWithMeta(KeyEvent.ACTION_DOWN, keyCode, meta, scan)

        fun up(keyCode: Int, meta: Int = 0, scan: Int = 0) =
            ctrl.dispatchWithMeta(KeyEvent.ACTION_UP, keyCode, meta, scan)

        fun tap(keyCode: Int, meta: Int = 0, scan: Int = 0) {
            down(keyCode, meta, scan)
            up(keyCode, meta, scan)
            sched.now += 100
        }
    }

    // ---------------------------------------------------------------- recorded combos / scan

    @Test fun recordedComboMatchesExactMetaStateAndWinsOverTheLegacyPolicy() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        assertEquals(
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON),
            f.config.remapOverrides()[KeyRecorderSlot.CONFIRM]
        )

        // Ctrl + A → OK short press (side bits normalized; scanCode forwarded through dispatch).
        f.tap(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_LEFT_ON, 30)
        assertEquals(listOf("short:OK"), f.listener.events)

        // Same key without the modifier is not the recorded combination and stays inert.
        f.listener.events.clear()
        assertFalse(f.down(KeyEvent.KEYCODE_A, 0, 30))
        f.up(KeyEvent.KEYCODE_A, 0, 30)
        assertTrue("plain A must not match the Ctrl+A binding", f.listener.events.isEmpty())
        f.sched.now += 100 // stay clear of the 35 ms contact-bounce debounce for the next A press

        // Extra modifier also fails the exact metaState match.
        assertFalse(f.down(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON, 30))
        f.up(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON, 30)
        assertTrue(f.listener.events.isEmpty())
    }

    @Test fun unmatchedEventsStillFallThroughToTheLegacyPolicy() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        f.tap(KeyEvent.KEYCODE_STAR, 0, 17)
        f.tap(KeyEvent.KEYCODE_POUND, 0, 18)
        f.tap(KeyEvent.KEYCODE_TAB, 0, 61)
        f.tap(KeyEvent.KEYCODE_DEL, 0, 67)
        assertEquals(
            listOf("short:SOFT_LEFT_BOTTOM", "short:SOFT_RIGHT_BOTTOM", "repeat:DPAD_DOWN:0", "short:BACK"),
            f.listener.events
        )
    }

    @Test fun recordedScanOnlyOemKeyMapsByScanCodeEndToEnd() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(f.prefs, KeyRecorderSlot.UP, KeyBinding(0, 200))

        assertTrue(f.down(KeyEvent.KEYCODE_UNKNOWN, 0, 200))
        assertTrue(f.up(KeyEvent.KEYCODE_UNKNOWN, 0, 200))
        assertEquals(listOf("repeat:DPAD_UP:0"), f.listener.events)

        // A different scanCode is not the recorded OEM key and remains unmapped.
        assertFalse(f.down(KeyEvent.KEYCODE_UNKNOWN, 0, 201))
        f.up(KeyEvent.KEYCODE_UNKNOWN, 0, 201)
        assertEquals(listOf("repeat:DPAD_UP:0"), f.listener.events)
    }

    @Test fun recordedSimpleBindingReturnsItsSlotTargetThroughTheLayer() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(f.prefs, KeyRecorderSlot.CONFIRM, KeyBinding(KeyEvent.KEYCODE_MENU, 139))
        val layer = DeviceInputLayer(f.config)
        assertEquals(GarahoKey.OK, layer.map(KeyEvent.KEYCODE_MENU, 0, 139))
        assertNull(layer.map(KeyEvent.KEYCODE_MENU, KeyEvent.META_CTRL_ON, 139))
        assertEquals(GarahoKey.BACK, layer.map(KeyEvent.KEYCODE_DEL, 0))
    }

    // ---------------------------------------------------------------- long press

    @Test fun recordedLongPressFiresOnlyAfterTheHoldThreshold() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, 0, longPress = true)
        )
        val lp = KeyConfig(f.prefs).longPressMs.toLong()

        // Release below the threshold: A has no short mapping, so nothing fires.
        f.down(KeyEvent.KEYCODE_A, 0, 30)
        f.sched.advanceBy(100)
        f.up(KeyEvent.KEYCODE_A, 0, 30)
        f.sched.advanceBy(lp + 50)
        assertTrue("short release must not fire a long-press binding", f.listener.events.isEmpty())

        // Hold past the threshold: fires the recorded target exactly once.
        assertTrue(f.down(KeyEvent.KEYCODE_A, 0, 30))
        f.sched.advanceBy(lp + 10)
        assertEquals(listOf("long:OK"), f.listener.events)
        f.up(KeyEvent.KEYCODE_A, 0, 30)
        assertEquals("release after a long press must not add a short press", listOf("long:OK"), f.listener.events)
        // Repeats / further timer ticks must not fire a second long press.
        f.sched.advanceBy(lp + 100)
        assertEquals(listOf("long:OK"), f.listener.events)
    }

    @Test fun recordedLongPressCoexistsWithLegacyShortMapping() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_DEL, 67, 0, longPress = true)
        )
        val lp = KeyConfig(f.prefs).longPressMs.toLong()

        // Short DEL keeps the legacy Backspace → Back behaviour (the long binding is long-only).
        f.tap(KeyEvent.KEYCODE_DEL, 0, 67)
        assertEquals(listOf("short:BACK"), f.listener.events)

        // Holding DEL fires the recorded long target and suppresses the short press.
        f.listener.events.clear()
        f.down(KeyEvent.KEYCODE_DEL, 0, 67)
        f.sched.advanceBy(lp + 10)
        f.up(KeyEvent.KEYCODE_DEL, 0, 67)
        assertEquals(listOf("long:OK"), f.listener.events)
    }

    @Test fun recordedLongPressOnRepeatableSingleKeyNavFiresAlongsideDpadSteps() {
        val f = Fixture(DevicePreset.QWERTY_PLAIN)
        f.prefs.edit().putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true).apply()
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_I, 23, 0, longPress = true)
        )
        val lp = KeyConfig(f.prefs).longPressMs.toLong()

        assertTrue(f.down(KeyEvent.KEYCODE_I, 0, 23))
        assertEquals("short I still steps the D-pad", listOf("repeat:DPAD_UP:0"), f.listener.events)
        f.sched.advanceBy(lp + 10)
        assertTrue("holding I fires the recorded long target", "long:OK" in f.listener.events)
        f.up(KeyEvent.KEYCODE_I, 0, 23)
        assertTrue("no short press after the recorded long press", f.listener.events.none { it.startsWith("short:") })
    }

    // ---------------------------------------------------------------- focus / GARAHO gates

    @Test fun textInputFocusSuspendsRecordedComboAndLongBindings() {
        var focused = true
        val f = Fixture(DevicePreset.TOUCH_T9) { focused }
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.UP,
            KeyBinding(KeyEvent.KEYCODE_A, 30, 0, longPress = true)
        )

        f.tap(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON, 30)
        assertTrue("text focus must suspend the recorded combo", f.listener.events.isEmpty())

        focused = false
        f.sched.now += 100
        f.tap(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON, 30)
        assertEquals(listOf("short:OK"), f.listener.events)
    }

    @Test fun garahoFlipPresetIgnoresRecordedBindingsCompletely() {
        val f = Fixture(DevicePreset.GARAHO_FLIP)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.UP,
            KeyBinding(KeyEvent.KEYCODE_A, 30, 0, longPress = true)
        )
        // Overrides are stored, but the layer and controller keep GARAHO_FLIP byte-for-byte inert.
        assertTrue(f.config.remapOverrides().isNotEmpty())
        val layer = DeviceInputLayer(f.config)
        assertNull(layer.map(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON, 30))
        assertNull(layer.mapLongPress(KeyEvent.KEYCODE_A, 0, 30))
        f.tap(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON, 30)
        f.down(KeyEvent.KEYCODE_A, 0, 30)
        f.sched.advanceBy(KeyConfig(f.prefs).longPressMs + 20L)
        f.up(KeyEvent.KEYCODE_A, 0, 30)
        assertTrue("GARAHO must stay inert with recorded bindings present", f.listener.events.isEmpty())
    }

    @Test fun resetMappingsClearsRecordedBindingsAndLegacyMirrors() {
        val f = Fixture(DevicePreset.TOUCH_T9)
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.SOFT_LEFT,
            KeyBinding(KeyEvent.KEYCODE_MENU, 139)
        )
        assertEquals(KeyEvent.KEYCODE_MENU, f.prefs.getInt(KeyRecorderSlot.SOFT_LEFT.legacyPrefKey, 0))
        f.config.resetMappings()
        assertTrue("resetMappings must clear recorded bindings", f.config.remapOverrides().isEmpty())
        assertEquals(0, f.prefs.getInt(KeyRecorderSlot.SOFT_LEFT.legacyPrefKey, 0))
        for (key in KeyRecorderStore.PREF_KEYS) assertNull(f.prefs.getString(key, null))
    }

    @Test fun recordedBindingWorksWhenPresetIsNotGarahoButDeviceLayerHasNoOverridesBeforehand() {
        // Baseline: no recorded override → TOUCH_T9 defaults unchanged.
        val f = Fixture(DevicePreset.TOUCH_T9)
        f.tap(KeyEvent.KEYCODE_STAR, 0, 17)
        f.tap(KeyEvent.KEYCODE_POUND, 0, 18)
        assertEquals(listOf("short:SOFT_LEFT_BOTTOM", "short:SOFT_RIGHT_BOTTOM"), f.listener.events)
        f.listener.events.clear()
        // Recording a combo on the fly takes effect on the very next event (read live from prefs).
        KeyRecorderStore.writeOverride(
            f.prefs, KeyRecorderSlot.CONFIRM,
            KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
        )
        f.sched.now += 100
        f.tap(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON, 30)
        assertEquals(listOf("short:OK"), f.listener.events)
    }
}
