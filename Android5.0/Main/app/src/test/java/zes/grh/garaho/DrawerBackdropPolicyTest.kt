package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM coverage for the custom drawer backdrop colour/opacity/blur/contrast policy. */
class DrawerBackdropPolicyTest {

    @Test fun colourModesSelectFollowThemeLightDarkOrCustom() {
        val theme = 0xFFCCDDEE.toInt()
        val custom = 0xFF336699.toInt()
        assertEquals(theme, DrawerBackdropPolicy.colorFor(0, theme, custom))
        assertEquals(DrawerBackdropPolicy.LIGHT_PRESET, DrawerBackdropPolicy.colorFor(1, theme, custom))
        assertEquals(DrawerBackdropPolicy.DARK_PRESET, DrawerBackdropPolicy.colorFor(2, theme, custom))
        assertEquals(custom, DrawerBackdropPolicy.colorFor(3, theme, custom))
        assertTrue("light preset is bright", (DrawerBackdropPolicy.LIGHT_PRESET and 0xFF) > 200)
        assertTrue("dark preset should be dark", (DrawerBackdropPolicy.DARK_PRESET and 0xFF) < 40)
    }

    @Test fun opacityMapsZeroToTransparentAndHundredToOpaque() {
        assertEquals(0, DrawerBackdropPolicy.alphaFor(0))
        assertEquals(255, DrawerBackdropPolicy.alphaFor(100))
        assertEquals(127, DrawerBackdropPolicy.alphaFor(50))
        assertEquals(0, DrawerBackdropPolicy.alphaFor(-20))
        assertEquals(255, DrawerBackdropPolicy.alphaFor(250))
    }

    @Test fun blurRequiresRequestNotLowSpecAndASnapshot() {
        assertTrue(DrawerBackdropPolicy.blurActive(true, false, true))
        assertFalse(DrawerBackdropPolicy.blurActive(false, false, true))
        assertFalse("low-spec bypasses blur", DrawerBackdropPolicy.blurActive(true, true, true))
        assertFalse("no blurrable source means no blur", DrawerBackdropPolicy.blurActive(true, false, false))
    }

    @Test fun drawerRadiusMapsMonotonicallyOntoTheSharedBlurPercentScale() {
        // 1..25 (Drawer control) -> 4..100% (same scale as Settings/ControlCenter StackBlur).
        assertEquals(4, DrawerBackdropPolicy.blurPercentForRadius(1))
        assertEquals(28, DrawerBackdropPolicy.blurPercentForRadius(7))
        assertEquals(52, DrawerBackdropPolicy.blurPercentForRadius(13))
        assertEquals(100, DrawerBackdropPolicy.blurPercentForRadius(25))
        assertEquals(100, DrawerBackdropPolicy.blurPercentForRadius(999))
        assertEquals(4, DrawerBackdropPolicy.blurPercentForRadius(-5))
        var last = -1
        for (r in 1..25) {
            val pct = DrawerBackdropPolicy.blurPercentForRadius(r)
            assertTrue("percent is on the shared 0..100 scale", pct in 0..100)
            assertTrue("mapping must be non-decreasing", pct >= last)
            last = pct
        }
    }

    @Test fun foregroundInkAdaptsToLightAndDarkBackdrops() {
        val darkInk = 0xFF15171A.toInt()
        assertEquals("dark ink stays on a light preset",
            darkInk, DrawerBackdropPolicy.foregroundInk(DrawerBackdropPolicy.LIGHT_PRESET, darkInk))
        val onDark = DrawerBackdropPolicy.foregroundInk(DrawerBackdropPolicy.DARK_PRESET, darkInk)
        assertTrue("dark ink must flip to a light tone on a dark preset",
            DrawerBackdropPolicy.foregroundInk(DrawerBackdropPolicy.DARK_PRESET, onDark) == onDark)
        assertTrue("flipped ink is light", (onDark and 0xFF) > 180)
        val lightInk = 0xFFF2F4F7.toInt()
        val onLight = DrawerBackdropPolicy.foregroundInk(DrawerBackdropPolicy.LIGHT_PRESET, lightInk)
        assertTrue("light ink must flip to a dark tone on a light preset", (onLight and 0xFF) < 80)
    }

    @Test fun textBackgroundBlendsTileFaceAlphaOverTheBackdrop() {
        val face = 0xFFFFFFFF.toInt()
        val backdrop = 0xFF000000.toInt()
        assertEquals("0% face is transparent", backdrop, DrawerBackdropPolicy.textBackground(face, 0, backdrop))
        assertEquals("100% face is the face colour", face, DrawerBackdropPolicy.textBackground(face, 100, backdrop))
        val half = DrawerBackdropPolicy.textBackground(face, 50, backdrop)
        assertTrue("50% is a mid grey", (half and 0xFF) in 100..155)
    }

    @Test fun estimateBackdropHonoursOpacityColourAndBlurTint() {
        val behind = 0xFF222222.toInt()
        assertEquals("opacity 0 = behind", behind,
            DrawerBackdropPolicy.estimateBackdrop(behind, behind, 1, 0, 0, false, 0))
        assertEquals("opacity 100 light preset = preset", DrawerBackdropPolicy.LIGHT_PRESET,
            DrawerBackdropPolicy.estimateBackdrop(behind, behind, 1, 0, 100, false, 0))
        assertEquals("opacity 100 dark preset = preset", DrawerBackdropPolicy.DARK_PRESET,
            DrawerBackdropPolicy.estimateBackdrop(behind, behind, 2, 0, 100, false, 0))
        val custom = 0xFF336699.toInt()
        assertEquals(custom,
            DrawerBackdropPolicy.estimateBackdrop(behind, behind, 3, custom, 100, false, 0))

        val snapshot = 0xFFDDDDDD.toInt()
        val blurred = DrawerBackdropPolicy.estimateBackdrop(behind, behind, 1, 0, 100, true, snapshot)
        assertTrue("blur path keeps both snapshot and tint",
            blurred != DrawerBackdropPolicy.LIGHT_PRESET && blurred != snapshot)
    }
}
