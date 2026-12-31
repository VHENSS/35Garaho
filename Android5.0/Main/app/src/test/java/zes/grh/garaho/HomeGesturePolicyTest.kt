package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.TestMemoryPrefs
import java.io.File

/**
 * Pure JVM policy for the Home touch-gesture layer + opt-in bar hiding.
 * Also pins the wiring that keeps gestures on empty space only and dialogs untouched.
 */
class HomeGesturePolicyTest {
    private val p = TestMemoryPrefs()

    @Test fun defaultsAreConservativeAndKeepLegacySwitchesHonoured() {
        assertTrue(HomeGesturePolicy.touchGesturesEnabled(p))
        assertTrue(HomeGesturePolicy.swipeUpEnabled(p))
        assertEquals(HomeGesturePolicy.DownAction.CONTROL_CENTER, HomeGesturePolicy.swipeDownAction(p))
        assertTrue(HomeGesturePolicy.longPressQuickMenuEnabled(p))
        assertEquals(HomeGesturePolicy.DoubleTapAction.NONE, HomeGesturePolicy.doubleTapAction(p))
        assertFalse(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = true))
        assertFalse(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = false))
    }

    @Test fun existingSwipeDownSwitchOffKeepsLegacyNotificationFallback() {
        p.edit().putBoolean(HomeGesturePolicy.KEY_SWIPE_DOWN_ENABLED, false).apply()
        assertEquals(HomeGesturePolicy.DownAction.NOTIFICATIONS, HomeGesturePolicy.swipeDownAction(p))
        assertEquals(HomeGesturePolicy.SwipeIntent.DOWN,
            HomeGesturePolicy.resolveSwipe(p, 0f, 120f, 38f))
    }

    @Test fun swipeDownTargetIsSeparatelySelectableAndCycles() {
        p.edit().putString(HomeGesturePolicy.KEY_SWIPE_DOWN_TARGET, HomeGesturePolicy.DOWN_NOTIFICATIONS).apply()
        assertEquals(HomeGesturePolicy.DownAction.NOTIFICATIONS, HomeGesturePolicy.swipeDownAction(p))
        p.edit().putString(HomeGesturePolicy.KEY_SWIPE_DOWN_TARGET, HomeGesturePolicy.DOWN_SETTINGS).apply()
        assertEquals(HomeGesturePolicy.DownAction.SETTINGS, HomeGesturePolicy.swipeDownAction(p))
        p.edit().putString(HomeGesturePolicy.KEY_SWIPE_DOWN_TARGET, HomeGesturePolicy.DOWN_OFF).apply()
        assertEquals(HomeGesturePolicy.DownAction.OFF, HomeGesturePolicy.swipeDownAction(p))

        p.edit().putBoolean(HomeGesturePolicy.KEY_SWIPE_DOWN_ENABLED, false).apply()
        val seen = mutableListOf<HomeGesturePolicy.DownAction>()
        repeat(4) { seen += HomeGesturePolicy.cycleSwipeDownTarget(p) }
        // With the legacy switch off the effective action is NOTIFICATIONS (legacy fallback),
        // so the cycle starts from there and re-enables the switch on the first pick.
        assertEquals(
            listOf(
                HomeGesturePolicy.DownAction.SETTINGS,
                HomeGesturePolicy.DownAction.OFF,
                HomeGesturePolicy.DownAction.CONTROL_CENTER,
                HomeGesturePolicy.DownAction.NOTIFICATIONS
            ),
            seen
        )
        // Cycling re-enables the legacy switch so the picked target actually applies.
        assertTrue(p.getBoolean(HomeGesturePolicy.KEY_SWIPE_DOWN_ENABLED, false))
    }

    @Test fun masterSwitchDisablesEveryNewGestureButNotTheStoredValues() {
        p.edit().putString(HomeGesturePolicy.KEY_DOUBLE_TAP, HomeGesturePolicy.DOUBLE_LOCK).apply()
        p.edit().putBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, true).apply()
        assertEquals(HomeGesturePolicy.DoubleTapAction.LOCK, HomeGesturePolicy.doubleTapAction(p))
        assertTrue(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = true))

        p.edit().putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, false).apply()
        assertFalse(HomeGesturePolicy.swipeUpEnabled(p))
        assertFalse(HomeGesturePolicy.longPressQuickMenuEnabled(p))
        assertEquals(HomeGesturePolicy.DoubleTapAction.NONE, HomeGesturePolicy.doubleTapAction(p))
        assertFalse(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = true))
        assertNull(HomeGesturePolicy.resolveSwipe(p, 0f, -120f, 38f))
        assertNull(HomeGesturePolicy.resolveSwipe(p, 0f, 120f, 38f))
    }

    @Test fun doubleTapCyclesOffLockSettingsOff() {
        assertEquals(HomeGesturePolicy.DoubleTapAction.LOCK, HomeGesturePolicy.cycleDoubleTapAction(p))
        assertEquals(HomeGesturePolicy.DoubleTapAction.SETTINGS, HomeGesturePolicy.cycleDoubleTapAction(p))
        assertEquals(HomeGesturePolicy.DoubleTapAction.NONE, HomeGesturePolicy.cycleDoubleTapAction(p))
    }

    @Test fun hideOnHomeRequiresTouchscreenAndGestureMasterAndOptIn() {
        p.edit().putBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, true).apply()
        assertTrue(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = true))
        assertFalse(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = false))
        p.edit().putBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, false).apply()
        assertFalse(HomeGesturePolicy.shouldHideBarOnHome(p, touchDevice = true))
    }

    @Test fun resolveSwipeOnlyClaimsAxisDominantVerticalGestures() {
        assertEquals(HomeGesturePolicy.SwipeIntent.DRAWER, HomeGesturePolicy.resolveSwipe(p, 8f, -120f, 38f))
        assertEquals(HomeGesturePolicy.SwipeIntent.DOWN, HomeGesturePolicy.resolveSwipe(p, -6f, 90f, 38f))
        assertNull(HomeGesturePolicy.resolveSwipe(p, 120f, -20f, 38f)) // horizontal wins
        assertNull(HomeGesturePolicy.resolveSwipe(p, 4f, 30f, 38f))    // below threshold
        p.edit().putString(HomeGesturePolicy.KEY_SWIPE_DOWN_TARGET, HomeGesturePolicy.DOWN_OFF).apply()
        assertEquals(HomeGesturePolicy.SwipeIntent.CONSUME_ONLY,
            HomeGesturePolicy.resolveSwipe(p, 0f, 120f, 38f))
    }

    @Test fun upSwipeSwitchIsOwnedByItsOwnToggle() {
        p.edit().putBoolean(HomeGesturePolicy.KEY_SWIPE_DRAWER, false).apply()
        assertFalse(HomeGesturePolicy.swipeUpEnabled(p))
        assertNull(HomeGesturePolicy.resolveSwipe(p, 0f, -120f, 38f))
        // Down target is untouched by the up switch.
        assertEquals(HomeGesturePolicy.SwipeIntent.DOWN, HomeGesturePolicy.resolveSwipe(p, 0f, 120f, 38f))
    }

    @Test fun horizontalInfinitePagedModeStillAllowsVerticalSwipeOverride() {
        assertTrue(HomeGesturePolicy.allowsVerticalSwipeOverride(infinite = false, paged = false))
        assertTrue(HomeGesturePolicy.allowsVerticalSwipeOverride(infinite = false, paged = true))
        assertTrue(HomeGesturePolicy.allowsVerticalSwipeOverride(infinite = true, paged = true))
        // Legacy free 2D infinite space keeps its documented all-axis panning.
        assertFalse(HomeGesturePolicy.allowsVerticalSwipeOverride(infinite = true, paged = false))
    }

    // ---- wiring invariants ------------------------------------------------------

    @Test fun homeDispatchesTouchThroughTheGestureLayerOnlyForEmptySpace() {
        val home = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        val gestures = File("src/main/java/zes/grh/ui/launcher/HomeTouchGestures.kt").readText()
        assertTrue(home.contains("homeTouchGestures.onTouch(ev)"))
        assertTrue(home.contains("forwardCancelToChildren"))
        assertTrue(home.contains("homeTouchGestures.cancel()"))
        assertTrue(gestures.contains("isEmptyAt("))
        assertTrue(gestures.contains("b.visibleRect(span.tile.id)"))
        assertTrue(gestures.contains("if (bar.visibility == View.VISIBLE"))
        assertTrue(gestures.contains("b.isEditing || b.isSelectionState || b.isKeypadMoving || b.isKeypadResizing"))
        assertTrue(gestures.contains("coordinator.isHomeOverlayActive()"))
        assertTrue(gestures.contains("home.isLockShowing()"))
        assertTrue(gestures.contains("ACTION_CANCEL"))
        assertTrue(gestures.contains("allowsVerticalSwipeOverride"))
        assertTrue(gestures.contains("openQuickHomeMenu()"))
        assertTrue(gestures.contains("coordinator.isGarahoDrawerOpen()"))
    }

    @Test fun drawerBarSlotsAreWiredToTheSameDispatcher() {
        val src = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue(src.contains("wireDrawerSoftkeyBar(drawer)"))
        assertTrue(src.contains("fun onDrawerSoftkeySlotTapped(slot: SoftkeySlot)"))
        assertTrue(src.contains("drawer.handleShortPress(SoftkeySlotPolicy.logicalKey(slot))"))
        assertTrue(src.contains("bar.onSlotClick = { slot -> onDrawerSoftkeySlotTapped(slot) }"))
    }

    @Test fun quickHomeMenuAndGestureTogglesReuseExistingLocalisedStrings() {
        val src = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue(src.contains("fun openQuickHomeMenu()"))
        for (needle in listOf(
            "R.string.gui_s_092", "R.string.gui_s_077", "R.string.settings_v2_sec_wallpaper",
            "R.string.gui_s_035", "R.string.z_gestures", "R.string.gui_s_246",
            "R.string.z_swipe_drawer", "R.string.gui_s_111", "R.string.gui_s_110",
            "R.string.gui_s_264", "R.string.gui_s_216", "R.string.gui_s_245"
        )) {
            assertTrue("missing $needle", src.contains(needle))
        }
        assertTrue(src.contains("HomeGesturePolicy.cycleSwipeDownTarget(home.p)"))
        assertTrue(src.contains("HomeGesturePolicy.cycleDoubleTapAction(home.p)"))
    }
}
