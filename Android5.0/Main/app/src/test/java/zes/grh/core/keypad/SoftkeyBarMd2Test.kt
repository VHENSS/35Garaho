package zes.grh.core.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Visual + interaction contract for the restrained MD2 Virtual Bottom Bar.
 * Pure JVM: tokens, slot hit-testing and the source invariants that keep pills/gradients out.
 */
class SoftkeyBarMd2Test {
    private val allLabels = SoftkeyLabels(
        leftTop = "Notify", leftBottom = "Edit", center = "Apps",
        rightTop = "Control", rightBottom = "Settings"
    )

    // ---- MD2 tokens -------------------------------------------------------------

    @Test fun metricsNormaliseLegacyPrefsIntoTheMd2Envelope() {
        val p = TestMemoryPrefs()
        val cfg = SoftkeyConfig(p) // legacy defaults: 42dp, 92%, 12sp, 1dp divider
        val m = SoftkeyBarMd2.metrics(cfg)
        assertEquals(42, m.heightDp)
        assertEquals(13f, m.fontSp, 0f)       // 12sp legacy default renders 13sp MD2
        assertEquals(92, m.bgOpacity)
        assertEquals(0.5f, m.hairlineDp, 0f)  // 1dp legacy default capped at 0.5dp
        assertEquals(11f, m.keyCueSp, 0f)
        assertTrue(m.hairlineAlpha >= 0.06f && m.hairlineAlpha <= 0.08f)
    }

    @Test fun metricsClampExtremes() {
        val cfg = SoftkeyConfig(TestMemoryPrefs()).apply {
            heightDp = 28; fontSizeSp = 9; bgOpacity = 0; dividerWidthDp = 3
        }
        val low = SoftkeyBarMd2.metrics(cfg)
        assertEquals(42, low.heightDp)
        assertEquals(13f, low.fontSp, 0f)
        assertEquals(92, low.bgOpacity)
        assertEquals(0.5f, low.hairlineDp, 0f)

        cfg.heightDp = 64; cfg.fontSizeSp = 18; cfg.bgOpacity = 100
        val high = SoftkeyBarMd2.metrics(cfg)
        assertEquals(46, high.heightDp)
        assertEquals(14f, high.fontSp, 0f)
        assertEquals(96, high.bgOpacity)
        assertEquals(0.5f, high.hairlineDp, 0f)
    }

    @Test fun hairlineIsOptionalAndNeverWiderThanHalfDp() {
        val cfg = SoftkeyConfig(TestMemoryPrefs()).apply { dividerWidthDp = 0 }
        assertEquals(0f, SoftkeyBarMd2.metrics(cfg).hairlineDp, 0f)
        cfg.dividerWidthDp = 1
        assertEquals(0.5f, SoftkeyBarMd2.metrics(cfg).hairlineDp, 0f)
    }

    @Test fun surfaceContinuationKeepsThemeRgbAt92To96Percent() {
        val white = 0xFFFFFFFF.toInt()
        val argb = SoftkeyBarMd2.surfaceArgb(white, 96)
        assertEquals(0xFFFFFFFF.toInt() and 0x00FFFFFF, argb and 0x00FFFFFF)
        val alpha = argb ushr 24
        assertTrue("alpha=$alpha", alpha in 235..246) // 92–96%
        val dark = 0xFF121212.toInt()
        val darkArgb = SoftkeyBarMd2.surfaceArgb(dark, 92)
        assertEquals(0x121212, darkArgb and 0x00FFFFFF)
        assertEquals((92 * 255 / 100), darkArgb ushr 24)
        // Clamp to the MD2 band even when called directly.
        assertEquals(96 * 255 / 100, SoftkeyBarMd2.surfaceArgb(white, 100) ushr 24)
        assertEquals(92 * 255 / 100, SoftkeyBarMd2.surfaceArgb(white, 10) ushr 24)
    }

    @Test fun inkStatesStayInkNotAccent() {
        assertEquals(244, SoftkeyBarMd2.inkAlpha(SoftkeySlot.CENTER, pressed = false)) // 0.96
        assertEquals(209, SoftkeyBarMd2.inkAlpha(SoftkeySlot.LEFT_TOP, pressed = false)) // 0.82
        assertEquals(255, SoftkeyBarMd2.inkAlpha(SoftkeySlot.LEFT_TOP, pressed = true))
    }

    // ---- slot hit-testing -------------------------------------------------------

    @Test fun quadRoutesEveryLabeledSlotToItsOwnRegion() {
        val w = 320f
        val h = 44f
        val mid = w * 0.34f
        assertEquals(SoftkeySlot.LEFT_TOP, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, 10f, 8f, w, h))
        assertEquals(SoftkeySlot.LEFT_BOTTOM, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, 10f, 36f, w, h))
        assertEquals(SoftkeySlot.CENTER, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, w * 0.5f, h * 0.5f, w, h))
        assertEquals(SoftkeySlot.RIGHT_TOP, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, w - 8f, 8f, w, h))
        assertEquals(SoftkeySlot.RIGHT_BOTTOM, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, w - 8f, 36f, w, h))
        assertEquals(5, SoftkeySlotPolicy.hitSlots(SoftkeyMode.QUAD, allLabels).size)
        assertTrue(mid in 0f..w)
    }

    @Test fun quadSkipsEmptySlotsInsteadOfPhantomActions() {
        val sparse = SoftkeyLabels(leftBottom = "Move", center = "Save", rightBottom = "Cancel")
        assertNull(SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, sparse, 10f, 8f, 320f, 44f))
        assertNull(SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, sparse, 310f, 8f, 320f, 44f))
        assertEquals(SoftkeySlot.LEFT_BOTTOM, SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, sparse, 10f, 36f, 320f, 44f))
        assertEquals(3, SoftkeySlotPolicy.hitSlots(SoftkeyMode.QUAD, sparse).size)
        assertNull(SoftkeySlotPolicy.hit(SoftkeyMode.HIDDEN, allLabels, 10f, 10f, 320f, 44f))
        assertNull(SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, allLabels, -1f, 10f, 320f, 44f))
    }

    @Test fun dualUsesDisplayedBottomLabelAndFallsBackToTop() {
        val dual = SoftkeyLabels(leftTop = "Notify", leftBottom = "Edit", center = "Apps",
            rightTop = "Control", rightBottom = "Settings")
        assertEquals(SoftkeySlot.LEFT_BOTTOM, SoftkeySlotPolicy.hit(SoftkeyMode.DUAL, dual, 10f, 10f, 320f, 44f))
        assertEquals(SoftkeySlot.RIGHT_BOTTOM, SoftkeySlotPolicy.hit(SoftkeyMode.DUAL, dual, 310f, 10f, 320f, 44f))
        assertEquals(3, SoftkeySlotPolicy.hitSlots(SoftkeyMode.DUAL, dual).size)

        val topOnly = SoftkeyLabels(leftTop = "Notify", center = "Apps", rightTop = "Control")
        assertEquals(SoftkeySlot.LEFT_TOP, SoftkeySlotPolicy.hit(SoftkeyMode.DUAL, topOnly, 10f, 10f, 320f, 44f))
        assertEquals(SoftkeySlot.RIGHT_TOP, SoftkeySlotPolicy.hit(SoftkeyMode.DUAL, topOnly, 310f, 10f, 320f, 44f))
    }

    @Test fun twoLayerPromptIsAFullWidthCenterTarget() {
        val prompt = SoftkeyLabels(center = "Shortcut Group 1 (*): 0-9 Launch · Back Cancel")
        assertEquals(SoftkeySlot.CENTER,
            SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, prompt, 4f, 4f, 320f, 44f, fullWidthCenter = true))
        assertEquals(SoftkeySlot.CENTER,
            SoftkeySlotPolicy.hit(SoftkeyMode.QUAD, prompt, 316f, 40f, 320f, 44f, fullWidthCenter = true))
    }

    @Test fun touchSlotUsesTheSameLogicalKeyAsThePhysicalSoftkey() {
        assertEquals(GarahoKey.SOFT_LEFT_TOP, SoftkeySlotPolicy.logicalKey(SoftkeySlot.LEFT_TOP))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, SoftkeySlotPolicy.logicalKey(SoftkeySlot.LEFT_BOTTOM))
        assertEquals(GarahoKey.OK, SoftkeySlotPolicy.logicalKey(SoftkeySlot.CENTER))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, SoftkeySlotPolicy.logicalKey(SoftkeySlot.RIGHT_TOP))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, SoftkeySlotPolicy.logicalKey(SoftkeySlot.RIGHT_BOTTOM))
        // Stable pulse/hit indices (LT, LB, C, RT, RB).
        assertEquals(listOf(0, 1, 2, 3, 4), SoftkeySlot.values().map { it.barIndex })
    }

    @Test fun verticalSwipeIsAxisDominant() {
        assertTrue(SoftkeySlotPolicy.isVerticalSwipe(10f, -120f, 38f))
        assertTrue(SoftkeySlotPolicy.isVerticalSwipe(-12f, 90f, 38f))
        assertFalse(SoftkeySlotPolicy.isVerticalSwipe(120f, -20f, 38f))
        assertFalse(SoftkeySlotPolicy.isVerticalSwipe(4f, 30f, 38f))
    }

    // ---- source invariants ------------------------------------------------------

    @Test fun barSourceHasNoPillsGradientsPipesOrRoundRects() {
        val src = File("src/main/java/zes/grh/core/keypad/SoftkeyBarView.kt").readText()
        assertFalse("pills must be gone", src.contains("drawRoundRect"))
        assertFalse("no gradients", src.contains("Gradient") || src.contains("LinearGradient"))
        assertFalse("no accent fills", src.contains("themeAccent"))
        assertFalse("no legacy pill paint", src.contains("pillPaint"))
        assertFalse("no vertical pipes", src.contains("midY - divW") || src.contains("midY + divW"))
        assertFalse("no bold center", src.contains("Typeface.BOLD"))
        assertTrue("MD2 tokens are used", src.contains("SoftkeyBarMd2.metrics(config)"))
        assertTrue("single hairline only", src.contains("hairlinePx"))
        assertTrue("touch handler exists", src.contains("override fun onTouchEvent"))
        assertTrue("slot listener exists", src.contains("var onSlotClick"))
        assertTrue("touch uses shared slot policy", src.contains("SoftkeySlotPolicy.hit("))
        assertTrue("11sp key cue token wired", src.contains("SoftkeyBarMd2.KEY_CUE_SP"))
        assertTrue("remapped-key cues auto-derived for dialog bars", src.contains("buildAutoKeyCues()"))
        assertTrue("nav-bar inset supported", src.contains("onApplyWindowInsets"))
        assertTrue("gesture-only Home suppression flag exists", src.contains("suppressedByHomeGestures"))
        assertTrue("unwired dialog bars do not swallow taps", src.contains("if (onSlotClick == null) return false"))
    }

    @Test fun coordinatorRoutesTouchSlotsThroughTheKeyDispatcherAndPreservesOemDefault() {
        val src = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue(src.contains("softkeyBar.onSlotClick = { slot -> onSoftkeySlotTapped(slot) }"))
        assertTrue(src.contains("onShortPress(SoftkeySlotPolicy.logicalKey(slot))"))
        // KYF42 OEM native default detection must survive the redesign untouched.
        assertTrue(src.contains("OemSoftkeyBridge.defaultEngine(native)"))
        assertTrue(src.contains("if (!home.p.contains(SoftkeyConfig.KEY_ENGINE))"))
        // Quad-softkey dispatch table stays intact (spot-check all five default-state branches).
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_TOP -> { expandSystemNotifications(); return true }"))
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_BOTTOM -> { openDesktopEditMenu(); return true }"))
        assertTrue(src.contains("GarahoKey.SOFT_RIGHT_TOP -> { openControlCenter(); return true }"))
        assertTrue(src.contains("GarahoKey.SOFT_RIGHT_BOTTOM -> { openGarahoSettings(); return true }"))
        // Home-only hide is gated by touch gestures + a touchscreen and keeps dialogs intact.
        assertTrue(src.contains("HomeGesturePolicy.shouldHideBarOnHome(home.p, touchDevice)"))
        assertTrue(src.contains("suppressedByHomeGestures"))
    }
}
