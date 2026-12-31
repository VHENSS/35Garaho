package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.anim.MaskExitPolicy
import zes.grh.core.anim.MaskExitStyle
import zes.grh.core.anim.NonHomeAppAnim
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.NonHomeAppAnimConfig

/** Pure JVM cover for the newest Control Center / non-home / mask / drawer / calendar policies. */
class RecentEnhancementPoliciesTest {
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
            private val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { pending.clear(); map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    @Test fun nonHomeDefaultsAndOptionOrdersMatchSpec() {
        val p = MemoryPrefs()
        assertEquals(NonHomeAppAnim.SLIDE_UP, NonHomeAppAnimConfig.readOpen(p))
        assertEquals(NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnimConfig.readClose(p))
        assertEquals(
            listOf(NonHomeAppAnim.SLIDE_UP, NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnim.FADE, NonHomeAppAnim.SCALE, NonHomeAppAnim.NONE),
            NonHomeAppAnim.openOptions
        )
        assertEquals(
            listOf(NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnim.SLIDE_UP, NonHomeAppAnim.FADE, NonHomeAppAnim.SCALE, NonHomeAppAnim.NONE),
            NonHomeAppAnim.closeOptions
        )
        assertEquals(NonHomeAppAnim.SLIDE_UP, NonHomeAppAnim.fromId(999))
    }

    @Test fun nonHomeRoutingHonoursHomePresenceGlobalSwitchesAndLowSpec() {
        val p = MemoryPrefs()
        // Apps present on Home keep the normal tile-zoom path — no non-home decision.
        assertEquals(null, NonHomeAppAnimConfig.openRoute(p, homePresent = true))
        assertEquals(null, NonHomeAppAnimConfig.closeRoute(p, homePresent = true))
        // New factory defaults: master switches ON, so non-home fallback styles apply immediately.
        assertEquals(NonHomeAppAnim.SLIDE_UP, NonHomeAppAnimConfig.openRoute(p, homePresent = false))
        assertEquals(NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnimConfig.closeRoute(p, homePresent = false))
        p.edit().putBoolean("motion.openEnabled", true).putBoolean("motion.closeEnabled", true).apply()
        assertEquals(NonHomeAppAnim.SLIDE_UP, NonHomeAppAnimConfig.openRoute(p, homePresent = false))
        assertEquals(NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnimConfig.closeRoute(p, homePresent = false))
        p.edit().putBoolean("motion.allOff", true).apply()
        assertEquals(null, NonHomeAppAnimConfig.openRoute(p, homePresent = false))
        assertEquals(null, NonHomeAppAnimConfig.closeRoute(p, homePresent = false))
        p.edit().putBoolean("motion.allOff", false).putBoolean("perf.lowSpecMode", true).apply()
        assertEquals(null, NonHomeAppAnimConfig.openRoute(p, homePresent = false))
        p.edit().putBoolean("perf.lowSpecMode", false).putBoolean("motion.openEnabled", false).apply()
        assertEquals(null, NonHomeAppAnimConfig.openRoute(p, homePresent = false))
        assertEquals(NonHomeAppAnim.SLIDE_DOWN, NonHomeAppAnimConfig.closeRoute(p, homePresent = false))
        NonHomeAppAnimConfig.writeOpen(p, NonHomeAppAnim.SCALE)
        assertEquals(NonHomeAppAnim.SCALE, NonHomeAppAnimConfig.readOpen(p))
        NonHomeAppAnimConfig.writeClose(p, NonHomeAppAnim.NONE)
        assertEquals(NonHomeAppAnim.NONE, NonHomeAppAnimConfig.readClose(p))
        assertEquals(null, NonHomeAppAnimConfig.closeRoute(p, homePresent = false))
    }

    @Test fun maskExitDefaultsClampAndUnknownFallback() {
        val p = MemoryPrefs()
        assertEquals(MaskExitStyle.NONE, MaskExitPolicy.style(p))
        assertEquals(220, MaskExitPolicy.duration(p))
        p.edit().putInt(MaskExitPolicy.KEY_STYLE, 777).putInt(MaskExitPolicy.KEY_DURATION, 5).apply()
        assertEquals("unknown style → NONE", MaskExitStyle.NONE, MaskExitPolicy.style(p))
        assertEquals("low duration clamps to 80", 80, MaskExitPolicy.duration(p))
        p.edit().putInt(MaskExitPolicy.KEY_DURATION, 5000).apply()
        assertEquals(800, MaskExitPolicy.duration(p))
        MaskExitPolicy.setDuration(p, 225)
        assertEquals("duration snaps to valid 80..800 range", 225, MaskExitPolicy.duration(p))
        MaskExitPolicy.setStyle(p, MaskExitStyle.SLIDE_FADE_LEFT)
        assertEquals(MaskExitStyle.SLIDE_FADE_LEFT, MaskExitPolicy.style(p))
        assertEquals(6, MaskExitStyle.options.size)
    }

    @Test fun maskExitRouteAndGlobalOverridesMatchSpec() {
        val p = MemoryPrefs()
        // This policy is the legacy Mask-engine route; select Mask explicitly (Native is the new default).
        p.edit().putInt(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .putInt(NativeMotionPolicy.CLOSE_PREF_KEY, NativeMotionPolicy.MODE_MASK).apply()
        assertEquals("fresh default NONE → instant", MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        MaskExitPolicy.setStyle(p, MaskExitStyle.FADE_OUT)
        assertEquals(MaskExitPolicy.Route.OVERLAY, MaskExitPolicy.route(p, overlayGranted = true))
        assertEquals(MaskExitPolicy.Route.FALLBACK_ANIMATION, MaskExitPolicy.route(p, overlayGranted = false))
        p.edit().putBoolean("motion.allOff", true).apply()
        assertEquals(MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        p.edit().putBoolean("motion.allOff", false).putBoolean("perf.lowSpecMode", true).apply()
        assertEquals(MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        p.edit().putBoolean("perf.lowSpecMode", false).apply()
        MaskExitPolicy.setStyle(p, MaskExitStyle.NONE)
        assertEquals(MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        MaskExitPolicy.setStyle(p, MaskExitStyle.SLIDE_FADE_TOP)
        p.edit().putBoolean("motion.openMaskEnabled", false).putBoolean("motion.closeMaskEnabled", false).apply()
        assertEquals("mask itself disabled → skip", MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        p.edit().putBoolean("motion.openMaskEnabled", true).apply()
        assertEquals(MaskExitPolicy.Route.OVERLAY, MaskExitPolicy.route(p, true))
        val res = MaskExitStyle.options.map { MaskExitPolicy.exitAnimRes(it) }
        assertTrue(res.all { it != 0 })
        // Distinct directional fallback animations (FADE_OUT and NONE both resolve to fade/exits).
        assertNotEquals(res[2], res[3]); assertNotEquals(res[2], res[4]); assertNotEquals(res[2], res[5])
    }

    @Test fun drawerStyleDefaultsUnknownAndOptionOrders() {
        assertEquals(DrawerAnimStyle.SLIDE_UP, DrawerAnimStyle.fromId(88))
        assertEquals(DrawerAnimStyle.SLIDE_DOWN, DrawerAnimStyle.fromIdClose(88))
        assertEquals(
            listOf(DrawerAnimStyle.SLIDE_UP, DrawerAnimStyle.SLIDE_DOWN, DrawerAnimStyle.CENTER_SCALE, DrawerAnimStyle.FADE),
            DrawerAnimStyle.openOptions
        )
        assertEquals(
            listOf(DrawerAnimStyle.SLIDE_DOWN, DrawerAnimStyle.SLIDE_UP, DrawerAnimStyle.CENTER_SCALE, DrawerAnimStyle.FADE),
            DrawerAnimStyle.closeOptions
        )
        val p = MemoryPrefs()
        assertEquals(DrawerAnimStyle.SLIDE_UP, DrawerPrefs.openStyle(p))
        assertEquals(DrawerAnimStyle.SLIDE_DOWN, DrawerPrefs.closeStyle(p))
        DrawerPrefs.setOpenStyle(p, DrawerAnimStyle.CENTER_SCALE)
        DrawerPrefs.setCloseStyle(p, DrawerAnimStyle.FADE)
        assertEquals(DrawerAnimStyle.CENTER_SCALE, DrawerPrefs.openStyle(p))
        assertEquals(DrawerAnimStyle.FADE, DrawerPrefs.closeStyle(p))
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertTrue("fresh default close ON (SLIDE_DOWN)", DrawerPrefs.shouldAnimateClose(p))
        DrawerPrefs.setCloseAnimEnabled(p, false)
        assertFalse(DrawerPrefs.shouldAnimateClose(p))
        DrawerPrefs.setCloseAnimEnabled(p, true)
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
        p.edit().putBoolean("motion.allOff", true).apply()
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
        assertFalse(DrawerPrefs.shouldAnimateClose(p))
        p.edit().putBoolean("motion.allOff", false).putBoolean("perf.lowSpecMode", true).apply()
        assertFalse(DrawerPrefs.shouldAnimateOpen(p))
    }

    @Test fun controlCenterGridTraversalAndItemPreservation() {
        assertEquals(12, ControlCenterGridPolicy.ITEM_COUNT)
        assertEquals(12, ControlCenterGridPolicy.ITEM_KEYS.toSet().size)
        assertEquals("pure single-column list", 1, ControlCenterGridPolicy.COLUMNS)
        assertEquals(8, ControlCenterGridPolicy.GRID_KEYS.size)
        assertEquals("wifi", ControlCenterGridPolicy.ITEM_KEYS.first())
        assertEquals("network_settings", ControlCenterGridPolicy.ITEM_KEYS.last())
        // All 12 legacy Control Center capabilities are still present.
        assertEquals(setOf("wifi", "bluetooth", "airplane", "silent", "dnd", "vibrate", "ring",
            "brightness", "auto_brightness", "volume", "sound_settings", "network_settings"),
            ControlCenterGridPolicy.ITEM_KEYS.toSet())
        // Pure 1D list: Up/Down steps one row; Left/Right has no row-mate to jump to.
        assertEquals(1, ControlCenterGridPolicy.moveVertical(0, 1))
        assertEquals(2, ControlCenterGridPolicy.moveVertical(1, 1))
        assertEquals(0, ControlCenterGridPolicy.moveVertical(0, -1))
        assertEquals(0, ControlCenterGridPolicy.rowMate(0))
        assertEquals(1, ControlCenterGridPolicy.rowMate(1))
        // Last toggle row lands on the full-width sliders, then the settings links.
        assertEquals(7, ControlCenterGridPolicy.moveVertical(6, 1))
        assertEquals(8, ControlCenterGridPolicy.moveVertical(7, 1))
        assertEquals(9, ControlCenterGridPolicy.moveVertical(8, 1))
        assertEquals(10, ControlCenterGridPolicy.moveVertical(9, 1))
        assertEquals(11, ControlCenterGridPolicy.moveVertical(10, 1))
        assertEquals(11, ControlCenterGridPolicy.moveVertical(11, 1))
        assertEquals(7, ControlCenterGridPolicy.moveVertical(8, -1))
        // BFS over Up/Down/Left/Right: every item reachable from the initial focus.
        val seen = mutableSetOf(0)
        val queue = ArrayDeque(listOf(0))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for (next in listOf(
                ControlCenterGridPolicy.moveVertical(cur, -1),
                ControlCenterGridPolicy.moveVertical(cur, 1),
                ControlCenterGridPolicy.rowMate(cur)
            )) if (seen.add(next)) queue.add(next)
        }
        assertEquals((0..11).toSet(), seen)
        // Slider / link ranges and numeric direct-jump mapping (1..9, *, 0, # → 0..11).
        assertTrue(ControlCenterGridPolicy.isSlider(8) && ControlCenterGridPolicy.isSlider(9))
        assertFalse(ControlCenterGridPolicy.isSlider(7))
        assertTrue(ControlCenterGridPolicy.isLink(10) && ControlCenterGridPolicy.isLink(11))
        assertFalse(ControlCenterGridPolicy.isLink(9))
        for (i in 0 until 12) assertEquals(i, ControlCenterGridPolicy.digitIndex(i))
        assertEquals(-1, ControlCenterGridPolicy.digitIndex(12))
        assertEquals(-1, ControlCenterGridPolicy.digitIndex(-1))
        // Tabular percentage rounding + slider clamp math.
        assertEquals(0, ControlCenterGridPolicy.percent(0, 255))
        assertEquals(50, ControlCenterGridPolicy.percent(128, 255))
        assertEquals(100, ControlCenterGridPolicy.percent(255, 255))
        assertEquals(0, ControlCenterGridPolicy.percent(5, 0))
        assertEquals(10, ControlCenterGridPolicy.nextBrightness(0, -1))
        assertEquals(255, ControlCenterGridPolicy.nextBrightness(250, 1))
        assertEquals(0, ControlCenterGridPolicy.nextVolume(0, -1, 15))
        assertEquals(15, ControlCenterGridPolicy.nextVolume(15, 1, 15))
    }

    @Test fun calendarDaySteppingHandlesMonthYearAndLeapBoundaries() {
        fun days(y: Int, m: Int, d: Int, delta: Int) = CalendarDateMath.shiftDays(y, m, d, delta).toList()
        assertEquals(listOf(2024, 1, 29), days(2024, 1, 28, 1)) // leap Feb
        assertEquals(listOf(2024, 2, 1), days(2024, 1, 29, 1))
        assertEquals(listOf(2023, 2, 1), days(2023, 1, 28, 1)) // non-leap Feb
        assertEquals(listOf(2024, 11, 31), days(2025, 0, 1, -1)) // year boundary
        assertEquals(listOf(2025, 0, 1), days(2024, 11, 31, 1))
        assertEquals(listOf(2024, 2, 5), days(2024, 1, 27, 7)) // D-pad Down ±7 crosses Feb
        assertEquals(listOf(2024, 0, 27), days(2024, 1, 3, -7)) // crosses into January
        assertEquals(listOf(2024, 1, 4), days(2024, 0, 28, 7))
        assertEquals(listOf(2024, 11, 28), days(2024, 11, 28, 0))
    }

    @Test fun calendarMonthSteppingClampsDayForShortMonthsAndLeapYears() {
        fun month(y: Int, m: Int, d: Int, delta: Int) = CalendarDateMath.shiftMonth(y, m, d, delta).toList()
        assertEquals(listOf(2024, 1, 29), month(2024, 0, 31, 1)) // Jan 31 → Feb 29 (leap)
        assertEquals(listOf(2023, 1, 28), month(2023, 0, 31, 1)) // Jan 31 → Feb 28
        assertEquals(listOf(2024, 11, 31), month(2025, 0, 31, -1)) // Jan 31 → Dec 31, prev year
        assertEquals(listOf(2025, 0, 31), month(2024, 11, 31, 1))
        assertEquals(listOf(2024, 3, 30), month(2024, 2, 31, 1)) // Mar 31 → Apr 30
        assertEquals(listOf(2025, 1, 28), month(2024, 1, 29, 12)) // leap day + 1 year → Feb 28
    }

    @Test fun calendarAgendaQueryIsPermissionGatedAndExceptionSafe() {
        var called = false
        val denied = CalendarAgendaPolicy.query(false, { called = true; listOf("secret") }, emptyList())
        assertTrue(denied.isEmpty())
        assertFalse("no calendar provider query without permission", called)
        val failing = CalendarAgendaPolicy.query(true, { throw SecurityException("denied") }, emptyList<String>())
        assertTrue(failing.isEmpty())
        val ok = CalendarAgendaPolicy.query(true, { listOf("Event") }, emptyList())
        assertEquals(listOf("Event"), ok)
        assertTrue(CalendarAgendaPolicy.hasEvents(ok))
        assertFalse(CalendarAgendaPolicy.hasEvents(emptyList<String>()))
        assertFalse(CalendarAgendaPolicy.canQuery(false))
        assertTrue(CalendarAgendaPolicy.canQuery(true))
    }

    @Test fun detailTransitionRoutingFollowsNonHomeAndGlobalSwitches() {
        val p = MemoryPrefs()
        // This route is the Mask-engine detail transition: select Mask + masters OFF explicitly.
        p.edit().putInt(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .putInt(NativeMotionPolicy.CLOSE_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .putBoolean("motion.openEnabled", false).putBoolean("motion.closeEnabled", false).apply()
        assertFalse(DetailTransitions.willAnimateOpen(p, originRect = null))
        assertFalse(DetailTransitions.willAnimateClose(p, originRect = null))
        p.edit().putBoolean("motion.openEnabled", true).putBoolean("motion.closeEnabled", true).apply()
        assertTrue(DetailTransitions.willAnimateOpen(p, originRect = null))
        assertTrue(DetailTransitions.willAnimateClose(p, originRect = null))
        p.edit().putBoolean("motion.openEnabled", false).apply()
        assertFalse(DetailTransitions.willAnimateOpen(p, originRect = null))
        assertTrue(DetailTransitions.willAnimateClose(p, originRect = null))
        p.edit().putBoolean("motion.openEnabled", true).putBoolean("motion.allOff", true).apply()
        assertFalse(DetailTransitions.willAnimateOpen(p, originRect = null))
        assertFalse(DetailTransitions.willAnimateClose(p, originRect = null))
        p.edit().putBoolean("motion.allOff", false).putBoolean("perf.lowSpecMode", true).apply()
        assertFalse(DetailTransitions.willAnimateOpen(p, originRect = null))
        p.edit().putBoolean("perf.lowSpecMode", false).apply()
        NonHomeAppAnimConfig.writeOpen(p, NonHomeAppAnim.NONE)
        assertFalse(DetailTransitions.willAnimateOpen(p, originRect = null))
        assertTrue(DetailTransitions.willAnimateClose(p, originRect = null))
        p.edit().putBoolean("motion.closeEnabled", false).apply()
        assertFalse(DetailTransitions.willAnimateClose(p, originRect = null))
    }

    @Test fun hangupTopModeDefaultsClampAndUnknownFallback() {
        val p = MemoryPrefs()
        assertEquals(HangupTopMode.OFF, HangupTopActionPolicy.mode(p))
        for (raw in listOf(-1, 4, 999)) {
            p.edit().putInt(HangupTopActionPolicy.KEY, raw).apply()
            assertEquals("unknown → OFF", HangupTopMode.OFF, HangupTopActionPolicy.mode(p))
        }
        HangupTopActionPolicy.setMode(p, HangupTopMode.SYSTEM_LOCK)
        assertEquals(HangupTopMode.SYSTEM_LOCK, HangupTopActionPolicy.mode(p))
        assertEquals(
            listOf(HangupTopMode.OFF, HangupTopMode.SYSTEM_LOCK, HangupTopMode.BLACK_SCREEN, HangupTopMode.BUILTIN_LOCK),
            HangupTopMode.options
        )
    }

    @Test fun hangupTopReadyStateRequiresEveryPrecondition() {
        val ready = HomeTopSnapshot()
        assertTrue(ready.ready)
        for (blocked in listOf(
            ready.copy(drawerOpen = true),
            ready.copy(dialogOpen = true),
            ready.copy(selectionMode = true),
            ready.copy(twoLayerMode = true),
            ready.copy(scrolledDown = true),
            ready.copy(scrolling = true),
            ready.copy(livePreview = true),
            ready.copy(windowFocused = false),
            ready.copy(freshGuardActive = true)
        )) assertFalse("not-ready snapshot must never qualify: $blocked", blocked.ready)
    }

    @Test fun hangupTopStateMachineNeverLocksWhenLeavingAnyNonRootState() {
        val p = MemoryPrefs()
        HangupTopActionPolicy.setMode(p, HangupTopMode.SYSTEM_LOCK)
        val m = HangupTopActionPolicy.mode(p)
        // Tile Selection Mode + at top → exit selection ONLY (normal return).
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(m, HomeTopSnapshot(selectionMode = true), true, false))
        // Exited selection, but scrolled down (>2px) → scroll top ONLY.
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(m, HomeTopSnapshot(scrolledDown = true), true, false))
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(m, HomeTopSnapshot(scrolling = true), true, false))
        // Dialog / Drawer / Music Control / detail / preview / two-layer → home root ONLY.
        for (s in listOf(HomeTopSnapshot(dialogOpen = true), HomeTopSnapshot(drawerOpen = true),
            HomeTopSnapshot(twoLayerMode = true), HomeTopSnapshot(livePreview = true))) {
            assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
                HangupTopActionPolicy.decide(m, s, true, false))
        }
        // Arriving from another app/subscreen (fresh guard) → never lock on that press.
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(m, HomeTopSnapshot(freshGuardActive = true), true, false))
    }

    @Test fun hangupTopStateMachineOnlyTriggersConfiguredModeWhenAlreadyReady() {
        val ready = HomeTopSnapshot()
        val p = MemoryPrefs()
        // OFF: a ready short press is still just the normal return; never locks.
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(HangupTopMode.OFF, ready, true, false))
        for (m in listOf(HangupTopMode.SYSTEM_LOCK, HangupTopMode.BLACK_SCREEN, HangupTopMode.BUILTIN_LOCK)) {
            assertEquals(HangupTopActionPolicy.Result.TOP_ACTION,
                HangupTopActionPolicy.decide(m, ready, true, false))
            assertTrue(HangupTopActionPolicy.shouldRunTopAction(m, ready, true))
        }
        // Long press (OS power menu) and non-short/repeat are always ignored even when ready.
        assertEquals(HangupTopActionPolicy.Result.IGNORE,
            HangupTopActionPolicy.decide(HangupTopMode.SYSTEM_LOCK, ready, true, true))
        assertEquals(HangupTopActionPolicy.Result.IGNORE,
            HangupTopActionPolicy.decide(HangupTopMode.SYSTEM_LOCK, ready, false, false))
        assertFalse(HangupTopActionPolicy.shouldRunTopAction(HangupTopMode.SYSTEM_LOCK, ready, true, true))
        // Unknown mode value (restored on a new device) safely behaves as OFF.
        p.edit().putInt(HangupTopActionPolicy.KEY, 9876).apply()
        assertEquals(HangupTopActionPolicy.Result.NORMAL_RETURN,
            HangupTopActionPolicy.decide(HangupTopActionPolicy.mode(p), ready, true, false))
    }

    @Test fun callKeyActionDefaultsPersistenceAndFallbackPlan() {
        val p = MemoryPrefs()
        assertEquals(CallKeyAction.CALL_LOG, CallLogLauncher.action(p))
        for (raw in listOf(-3, 3, 999)) {
            p.edit().putInt(CallLogLauncher.PREFS_KEY, raw).apply()
            assertEquals("unknown call-key action → CALL_LOG", CallKeyAction.CALL_LOG, CallLogLauncher.action(p))
        }
        CallLogLauncher.setAction(p, CallKeyAction.SYSTEM_DIALER)
        assertEquals(CallKeyAction.SYSTEM_DIALER, CallLogLauncher.action(p))
        assertEquals(
            listOf(CallKeyAction.CALL_LOG, CallKeyAction.SYSTEM_DIALER, CallKeyAction.OFF),
            CallKeyAction.options
        )
        // CALL_LOG fallback ordering: Kyocera OEM first when launchable, then Android Call Log, Dialer.
        assertEquals(
            listOf(CallLogLauncher.Target.KYOCERA_PAIR, CallLogLauncher.Target.ANDROID_CALL_LOG, CallLogLauncher.Target.ANDROID_DIALER),
            CallLogLauncher.plan(CallKeyAction.CALL_LOG, kyoceraLaunchable = true)
        )
        assertEquals(
            listOf(CallLogLauncher.Target.ANDROID_CALL_LOG, CallLogLauncher.Target.ANDROID_DIALER),
            CallLogLauncher.plan(CallKeyAction.CALL_LOG, kyoceraLaunchable = false)
        )
        assertEquals(listOf(CallLogLauncher.Target.ANDROID_DIALER),
            CallLogLauncher.plan(CallKeyAction.SYSTEM_DIALER, kyoceraLaunchable = true))
        assertTrue(CallLogLauncher.plan(CallKeyAction.OFF, kyoceraLaunchable = true).isEmpty())
        assertEquals("jp.kyocera.pairFunction", CallLogLauncher.KYOCERA_PACKAGE)
        assertEquals("jp.kyocera.pairFunction.PairActivity", CallLogLauncher.KYOCERA_ACTIVITY)
        assertEquals("jp.kyocera.pairFunction.action.start", CallLogLauncher.KYOCERA_ACTION)
        assertEquals("garaho.callKey.action", CallLogLauncher.PREFS_KEY)
    }

    @Test fun drawerSourceIconRectMathUsesRenderedSizeAtAllPercentSteps() {
        val maxFit = 70f; val minPx = 10f
        val s40 = DrawerSizePolicy.gridIconPx(maxFit, 40, minPx)
        val s100 = DrawerSizePolicy.gridIconPx(maxFit, 100, minPx)
        val s130 = DrawerSizePolicy.gridIconPx(maxFit, 130, minPx)
        assertTrue(s40 < s100 && s100 < s130)
        assertEquals(s100 * 1.3f, s130, 0.001f)
        assertEquals(s100 * 0.4f, s40, 0.001f)
        assertEquals(s130, maxFit, 0.001f) // 100% reserves 1.3x headroom so 130% exactly fills maxFit
        val l40 = DrawerSizePolicy.listIconPx(28f, 40, 10f, 40f)
        val l100 = DrawerSizePolicy.listIconPx(28f, 100, 10f, 40f)
        val l130 = DrawerSizePolicy.listIconPx(28f, 130, 10f, 40f)
        assertTrue(l40 < l100 && l100 < l130)
    }
}
