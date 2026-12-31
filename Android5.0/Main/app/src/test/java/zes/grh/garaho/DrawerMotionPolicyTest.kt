package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM coverage for the drawer focus glide, smooth scroll, edge bounce and chrome policy. */
class DrawerMotionPolicyTest {

    @Test fun focusGlideHonorsAllOffLowSpecSwitchAndNoneStyle() {
        assertTrue(DrawerMotionPolicy.focusGlideEnabled(false, false, true, 2))
        assertFalse("all motion off wins", DrawerMotionPolicy.focusGlideEnabled(true, false, true, 2))
        assertFalse("low spec mode wins", DrawerMotionPolicy.focusGlideEnabled(false, true, true, 2))
        assertFalse("animFocusMove off disables glide", DrawerMotionPolicy.focusGlideEnabled(false, false, false, 2))
        assertFalse("FocusMoveAnim.NONE disables glide", DrawerMotionPolicy.focusGlideEnabled(false, false, true, 0))
    }

    @Test fun focusDurationIsClampedToFiftyThroughFiveHundred() {
        assertEquals(50, DrawerMotionPolicy.focusDurationMs(1))
        assertEquals(50, DrawerMotionPolicy.focusDurationMs(50))
        assertEquals(120, DrawerMotionPolicy.focusDurationMs(120))
        assertEquals(500, DrawerMotionPolicy.focusDurationMs(900))
    }

    @Test fun smoothScrollAndBounceGatingMatchTheSettingsMatrix() {
        assertTrue(DrawerMotionPolicy.scrollEnabled(false, false, true))
        assertFalse(DrawerMotionPolicy.scrollEnabled(true, false, true))
        assertFalse(DrawerMotionPolicy.scrollEnabled(false, true, true))
        assertFalse(DrawerMotionPolicy.scrollEnabled(false, false, false))

        assertTrue(DrawerMotionPolicy.bounceEnabled(false, false, true, true))
        assertFalse("anim.scrollBounce off disables bounce", DrawerMotionPolicy.bounceEnabled(false, false, true, false))
        assertFalse("animVerticalScroll off disables bounce", DrawerMotionPolicy.bounceEnabled(false, false, false, true))
        assertFalse(DrawerMotionPolicy.bounceEnabled(true, false, true, true))
        assertFalse(DrawerMotionPolicy.bounceEnabled(false, true, true, true))
    }

    @Test fun bounceAmplitudeIsLightAndScalesWithBoardBounce() {
        assertEquals(0f, DrawerMotionPolicy.bounceAmplitudeDp(0))
        assertEquals(0f, DrawerMotionPolicy.bounceAmplitudeDp(-5))
        val mid = DrawerMotionPolicy.bounceAmplitudeDp(60)
        assertTrue("60% bounce must be visible", mid > 4f)
        assertTrue("bounce must stay light", mid <= 12f)
        assertTrue(DrawerMotionPolicy.bounceAmplitudeDp(100) > mid)
        assertEquals(12f, DrawerMotionPolicy.bounceAmplitudeDp(100))
    }

    @Test fun bounceOffsetGoesOutAndReturnsToZero() {
        assertEquals(0f, DrawerMotionPolicy.bounceOffset(0f, 10f, 0f), 0.001f)
        assertEquals(10f, DrawerMotionPolicy.bounceOffset(0f, 10f, 0.35f), 0.001f)
        assertEquals(0f, DrawerMotionPolicy.bounceOffset(0f, 10f, 1f), 0.001f)
        assertTrue(DrawerMotionPolicy.bounceOffset(0f, 10f, 0.2f) > 0f)
        assertTrue(DrawerMotionPolicy.bounceOffset(0f, 10f, 0.7f) > 0f)
    }

    @Test fun retargetableTweenContinuesFromCurrentInterpolationWithoutQueueing() {
        val tween = RetargetableTween(0f)
        assertTrue(tween.retarget(10f, nowMs = 0L, enabled = true))
        // Halfway through a 100 ms squared ease: 10 * 0.25 = 2.5.
        assertEquals(2.5f, tween.sample(50L, 100L) { it * it }, 0.001f)
        // Interrupt at 2.5 and retarget to 20 -> starts from the current value, not from 0.
        assertTrue(tween.retarget(20f, nowMs = 50L, enabled = true))
        assertEquals(2.5f, tween.value, 0.001f)
        assertEquals(6.875f, tween.sample(100L, 100L) { it * it }, 0.001f)
        assertEquals(20f, tween.sample(150L, 100L) { it * it }, 0.001f)
        assertFalse("tween finishes after its duration", tween.isActive)
        assertEquals(20f, tween.value, 0.001f)
    }

    @Test fun retargetableTweenDisabledOrSnapIsImmediate() {
        val tween = RetargetableTween(0f)
        assertFalse(tween.retarget(7f, nowMs = 10L, enabled = false))
        assertEquals(7f, tween.value, 0.001f)
        assertFalse(tween.isActive)
        tween.snap(3f)
        assertEquals(3f, tween.value, 0.001f)
        tween.retarget(9f, nowMs = 20L, enabled = true)
        tween.snap(1f)
        assertFalse(tween.isActive)
        assertEquals(1f, tween.sample(1000L, 100L) { it }, 0.001f)
    }

    @Test fun headerHideCollapsesHeaderButNeverSuppressesTextSearchBanner() {
        assertTrue(DrawerChromePolicy.headerVisible(hideTopHint = false))
        assertFalse(DrawerChromePolicy.headerVisible(hideTopHint = true))
        assertTrue("list text search still shows the banner when the header is hidden",
            DrawerChromePolicy.searchBannerVisible(listMode = true, query = "camera"))
        assertFalse("numeric quick search is gone: digits never show a banner",
            DrawerChromePolicy.searchBannerVisible(listMode = true, query = ""))
        assertFalse("banner hides again after clearing search",
            DrawerChromePolicy.searchBannerVisible(listMode = true, query = "   "))
        assertTrue("grid mode also shows search banner when a query is active",
            DrawerChromePolicy.searchBannerVisible(listMode = false, query = "camera"))
        assertFalse("grid mode hides search banner when query is empty",
            DrawerChromePolicy.searchBannerVisible(listMode = false, query = ""))
    }

    @Test fun iconSliderScalesLinearlyAcrossTheWhole40To130RangeInBothModes() {
        val base = 28f
        val minPx = 10f
        val maxPx = 40f
        assertEquals(base * 0.40f, DrawerSizePolicy.listIconPx(base, 40, minPx, maxPx), 0.001f)
        assertEquals(base, DrawerSizePolicy.listIconPx(base, 100, minPx, maxPx), 0.001f)
        assertEquals(base * 1.30f, DrawerSizePolicy.listIconPx(base, 130, minPx, maxPx), 0.001f)
        assertTrue(DrawerSizePolicy.listIconPx(base, 40, minPx, maxPx) < DrawerSizePolicy.listIconPx(base, 100, minPx, maxPx))
        assertTrue(DrawerSizePolicy.listIconPx(base, 100, minPx, maxPx) < DrawerSizePolicy.listIconPx(base, 130, minPx, maxPx))
        // Out-of-range requests are clamped by the same 40–130 contract as DrawerPrefs.
        assertEquals(DrawerSizePolicy.listIconPx(base, 130, minPx, maxPx), DrawerSizePolicy.listIconPx(base, 999, minPx, maxPx), 0.001f)

        val maxFit = 100f
        val g40 = DrawerSizePolicy.gridIconPx(maxFit, 40, minPx)
        val g100 = DrawerSizePolicy.gridIconPx(maxFit, 100, minPx)
        val g130 = DrawerSizePolicy.gridIconPx(maxFit, 130, minPx)
        assertTrue(g40 < g100)
        assertTrue(g100 < g130)
        assertEquals("130% uses the full fitting area", maxFit, g130, 0.001f)
        assertTrue("grid icon never exceeds the cell fit", g130 <= maxFit)
        // List row height grows with the icon and always leaves label spacing without clipping.
        val row40 = DrawerSizePolicy.listRowHeightPx(DrawerSizePolicy.listIconPx(base, 40, minPx, maxPx), 36f, 14f)
        val row130 = DrawerSizePolicy.listRowHeightPx(DrawerSizePolicy.listIconPx(base, 130, minPx, maxPx), 36f, 14f)
        assertEquals(36f, row40, 0.001f)
        assertTrue(row130 >= DrawerSizePolicy.listIconPx(base, 130, minPx, maxPx) + 14f)
        assertTrue(row130 > row40)
    }
}
