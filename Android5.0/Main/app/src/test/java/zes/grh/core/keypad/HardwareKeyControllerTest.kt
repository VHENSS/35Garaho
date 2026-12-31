package zes.grh.core.keypad

import android.content.SharedPreferences
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.garaho.DrawerPrefs

class HardwareKeyControllerTest {
    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? = map[k] as? MutableSet<String> ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    private class VirtualScheduler(var now: Long = 1000L) : HardwareKeyController.KeyScheduler {
        data class Entry(val runAt: Long, val task: Runnable)
        private val queue = mutableListOf<Entry>()
        override fun postDelayed(delayMs: Long, task: Runnable) {
            queue.removeAll { it.task === task }
            queue.add(Entry(now + delayMs, task))
        }
        override fun cancel(task: Runnable) {
            queue.removeAll { it.task === task }
        }
        fun advanceBy(ms: Long) {
            val target = now + ms
            while (true) {
                val next = queue.filter { it.runAt <= target }.minByOrNull { it.runAt } ?: break
                queue.remove(next)
                now = next.runAt
                next.task.run()
            }
            now = target
        }
    }

    @Test fun longPressNeverTriggersShortPressOnRelease() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        val events = mutableListOf<String>()
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onShortPress(key: GarahoKey): Boolean { events.add("short:$key"); return true }
            override fun onLongPress(key: GarahoKey): Boolean { events.add("long:$key"); return true }
        }

        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(cfg.longPressMs.toLong() + 10L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)

        assertEquals(listOf("long:OK"), events)
    }

    @Test fun barrierPreventsHeldKeyBleedthroughAcrossScreenTransition() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        val events = mutableListOf<String>()
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onShortPress(key: GarahoKey): Boolean { events.add("short:$key"); return true }
            override fun onLongPress(key: GarahoKey): Boolean { events.add("long:$key"); return true }
        }

        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(100L)
        // Screen/dialog opens while key is still physically held down
        ctrl.barrier()
        sched.advanceBy(600L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)

        assertTrue("Residual held key must produce zero events after barrier", events.isEmpty())

        // Fresh press after barrier works immediately
        sched.advanceBy(100L)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(40L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("short:OK"), events)
    }

    @Test fun homeOkHasZeroDoublePressDelayWhileEditorGatedDoublePressWorks() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        val events = mutableListOf<String>()
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onShortPress(key: GarahoKey): Boolean { events.add("short:$key"); return true }
            override fun onDoublePress(key: GarahoKey): Boolean { events.add("double:$key"); return true }
        }

        // Home context: doublePressKeys is empty -> immediate short press on UP (0ms delay)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(50L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("short:OK"), events)

        // Editor context: enable double press for OK
        events.clear()
        ctrl.doublePressKeys = setOf(GarahoKey.OK)
        sched.advanceBy(100L)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(40L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(events.isEmpty()) // waiting for potential second tap
        sched.advanceBy(80L)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        sched.advanceBy(40L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("double:OK"), events)
    }

    @Test fun twoLayerShortcutsEnterDispatchAndTimeoutCleanly() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        ctrl.twoLayerEnabled = true
        val events = mutableListOf<String>()
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onTwoLayerChanged(group: Int) { events.add("g:$group") }
            override fun onTwoLayerDigit(group: Int, digit: Int): Boolean { events.add("hit:$group:$digit"); return true }
            override fun onShortPress(key: GarahoKey): Boolean { events.add("short:$key"); return true }
        }

        // Long-press '*' enters Group 1, releasing '*' does NOT fire short press
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)
        sched.advanceBy(cfg.longPressMs.toLong() + 10L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR)
        assertEquals(1, ctrl.twoLayerGroup)

        // Press digit 5 triggers Group 1 slot 5 and exits two-layer cleanly
        sched.advanceBy(100L)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)
        assertEquals(0, ctrl.twoLayerGroup)
        assertEquals(listOf("g:1", "g:0", "hit:1:5"), events)

        // Long-press '#' enters Group 2, timeout exits automatically
        events.clear()
        sched.advanceBy(100L)
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)
        sched.advanceBy(cfg.longPressMs.toLong() + 10L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)
        assertEquals(2, ctrl.twoLayerGroup)
        sched.advanceBy(cfg.twoLayerTimeoutMs.toLong() + 50L)
        assertEquals(0, ctrl.twoLayerGroup)
        assertEquals(listOf("g:2", "g:0"), events)
    }

    @Test fun debounceDropsBounceAndRepeatAccelerates() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        var steps = 0
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean { steps++; return true }
        }

        // Initial down triggers step 0, hold triggers repeats
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(1, steps)
        sched.advanceBy(cfg.repeatInitialMs.toLong() + cfg.repeatIntervalMs.toLong() * 3L)
        assertTrue("Expected >= 4 repeat steps, got $steps", steps >= 4)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)

        // Immediate contact bounce within debounceMs is ignored
        val before = steps
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(before, steps)
    }

    @Test fun keyConfigProfilesLearnAndJsonRoundTrip() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        cfg.profile = OemProfile.KYOCERA
        // Calibrated real KYF42 4-softkey + Custom Keys I/II/III mapping
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F2, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F3, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4, 62))
        assertEquals(GarahoKey.F1, cfg.resolveKey(KeyEvent.KEYCODE_APP_SWITCH, 63))
        assertEquals(GarahoKey.F2, cfg.resolveKey(KeyEvent.KEYCODE_F11, 64))
        assertEquals(GarahoKey.F3, cfg.resolveKey(KeyEvent.KEYCODE_F12, 65))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_MENU))
        // scanCode fallback when Android emits KEYCODE_UNKNOWN (0)
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 62))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))
        assertEquals(GarahoKey.OK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 28))

        cfg.learn(GarahoKey.F2, keyCode = 244, scanCode = 0)
        assertEquals(GarahoKey.F2, cfg.resolveKey(244))
        cfg.setTwoLayerAction(1, 3, KeyAction.CONTROL_CENTER)
        cfg.save()

        val exported = cfg.exportJson()
        val prefs2 = MemoryPrefs()
        val cfg2 = KeyConfig(prefs2)
        assertTrue(cfg2.importJson(exported))
        assertEquals(OemProfile.KYOCERA, cfg2.profile)
        assertEquals(GarahoKey.F2, cfg2.resolveKey(244))
        assertEquals(KeyAction.CONTROL_CENTER, cfg2.twoLayerAction(1, 3))
        // Legacy F1–F3 shortcut fields/actions are retired and never exported.
        assertFalse(exported.contains("f1Short"))
        assertEquals(KeyAction.NONE, cfg2.actionForKey(GarahoKey.F1, false))
        assertEquals(KeyAction.NONE, cfg2.actionForKey(GarahoKey.F3, true))

        cfg2.resetDefaults()
        assertFalse(cfg2.learnedKeyCodes.containsKey(244))
        assertEquals(KeyAction.NONE, cfg2.twoLayerAction(1, 3))
    }

    @Test fun f1F2F3LongPressAndShortcutActionsAreRetired() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        cfg.profile = OemProfile.KYOCERA
        val sched = VirtualScheduler()
        val ctrl = HardwareKeyController(cfg, { sched.now }, sched)
        assertFalse(GarahoKey.F1 in ctrl.longPressableKeys)
        assertFalse(GarahoKey.F2 in ctrl.longPressableKeys)
        assertFalse(GarahoKey.F3 in ctrl.longPressableKeys)
        assertTrue(GarahoKey.OK in ctrl.longPressableKeys)
        assertTrue(GarahoKey.BACK in ctrl.longPressableKeys)

        val events = mutableListOf<String>()
        ctrl.listener = object : HardwareKeyController.Listener {
            override fun onShortPress(key: GarahoKey): Boolean { events.add("short:$key"); return true }
            override fun onLongPress(key: GarahoKey): Boolean { events.add("long:$key"); return true }
        }
        // Custom Key I resolves to GarahoKey.F1, but holding it no longer schedules a long press.
        ctrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_APP_SWITCH, 63)
        sched.advanceBy(cfg.longPressMs.toLong() + 100L)
        ctrl.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_APP_SWITCH, 63)
        assertFalse("F1 must not fire onLongPress", events.any { it.startsWith("long:") })
        assertEquals(listOf("short:F1"), events)
        for (key in listOf(GarahoKey.F1, GarahoKey.F2, GarahoKey.F3)) {
            assertEquals(KeyAction.NONE, cfg.actionForKey(key, false))
            assertEquals(KeyAction.NONE, cfg.actionForKey(key, true))
        }
        // The four KYOCERA softkeys are untouched (F4 / scan 62 is still SOFT_RIGHT_BOTTOM).
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4, 62))
    }

    @Test fun menuOpenedByLongPressIgnoresRepeatAndReleaseUntilFreshPress() {
        val prefs = MemoryPrefs()
        val cfg = KeyConfig(prefs)
        val sched = VirtualScheduler(now = 5000L)
        val homeCtrl = HardwareKeyController(cfg, { sched.now }, sched)
        var menuCtrl: HardwareKeyController? = null
        val menuExecutions = mutableListOf<String>()

        homeCtrl.listener = object : HardwareKeyController.Listener {
            override fun onLongPress(key: GarahoKey): Boolean {
                // Simulate opening ContextMenuDialog on long-press OK
                homeCtrl.barrier()
                val mc = HardwareKeyController(cfg, { sched.now }, sched)
                mc.barrier()
                mc.listener = object : HardwareKeyController.Listener {
                    override fun onShortPress(key: GarahoKey): Boolean {
                        if (key == GarahoKey.OK) {
                            menuExecutions.add("item0")
                            return true
                        }
                        return false
                    }
                }
                menuCtrl = mc
                return true
            }
        }

        // User presses & holds OK on Home at t=5000
        val downTime = sched.now
        homeCtrl.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, eventDownTime = downTime)
        sched.advanceBy(cfg.longPressMs.toLong() + 10L)
        assertTrue("Menu should have opened on long-press OK", menuCtrl != null)

        // Android transfers focus to menu dialog and delivers trailing repeat ACTION_DOWN + ACTION_UP
        sched.advanceBy(25L)
        assertTrue(menuCtrl!!.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, systemRepeatCount = 1, eventDownTime = downTime))
        sched.advanceBy(25L)
        assertTrue(menuCtrl!!.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, systemRepeatCount = 0, eventDownTime = downTime))
        sched.advanceBy(30L)
        assertTrue(menuCtrl!!.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, eventDownTime = downTime))

        assertTrue("Releasing long-pressed OK must execute ZERO menu actions, got $menuExecutions", menuExecutions.isEmpty())

        // Now user performs a genuine fresh press (repeatCount == 0, downTime >= barrierAtMs)
        sched.advanceBy(120L)
        val freshDown = sched.now
        menuCtrl!!.handleKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, systemRepeatCount = 0, eventDownTime = freshDown)
        sched.advanceBy(40L)
        menuCtrl!!.handleKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, eventDownTime = freshDown)
        assertEquals(listOf("item0"), menuExecutions)
    }

    @Test fun softkeyDualModeAndDrawerPrefsPersistCorrectly() {
        val prefs = MemoryPrefs()
        val sc = SoftkeyConfig(prefs)
        assertEquals(SoftkeyBarEngine.APP_CUSTOM, sc.engine)
        assertTrue(sc.autoHideSystemNavInCustom)
        sc.engine = SoftkeyBarEngine.OEM_NATIVE
        sc.autoHideSystemNavInCustom = false
        sc.save()
        val sc2 = SoftkeyConfig(prefs)
        assertEquals(SoftkeyBarEngine.OEM_NATIVE, sc2.engine)
        assertFalse(sc2.autoHideSystemNavInCustom)

        // App Drawer List/Grid mode persistence
        assertFalse(DrawerPrefs.isListMode(prefs))
        DrawerPrefs.setListMode(prefs, true)
        assertTrue(DrawerPrefs.isListMode(prefs))
        assertEquals(1, prefs.getInt(DrawerPrefs.KEY_MODE, 0))
        DrawerPrefs.setListMode(prefs, false)
        assertFalse(DrawerPrefs.isListMode(prefs))

        // App Drawer icon size bounds & persistence
        assertEquals(100, DrawerPrefs.iconSizePct(prefs))
        DrawerPrefs.setIconSizePct(prefs, 10)
        assertEquals(DrawerPrefs.MIN_ICON_SIZE_PCT, DrawerPrefs.iconSizePct(prefs))
        DrawerPrefs.setIconSizePct(prefs, 250)
        assertEquals(DrawerPrefs.MAX_ICON_SIZE_PCT, DrawerPrefs.iconSizePct(prefs))
        DrawerPrefs.setIconSizePct(prefs, 85)
        assertEquals(85, DrawerPrefs.iconSizePct(prefs))

        // Shortcut key indicators visibility flag (defaults OFF per KYF42 curated defaults)
        assertFalse(DrawerPrefs.showShortcutIndicators(prefs))
        DrawerPrefs.setShowShortcutIndicators(prefs, true)
        assertTrue(DrawerPrefs.showShortcutIndicators(prefs))
        assertTrue(FocusAndLayerConfig(prefs).showNumericBadges)
        DrawerPrefs.setShowShortcutIndicators(prefs, false)
        assertFalse(DrawerPrefs.showShortcutIndicators(prefs))
        assertFalse(FocusAndLayerConfig(prefs).showNumericBadges)
    }
}
