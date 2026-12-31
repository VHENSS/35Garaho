package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lock-screen "follow theme (auto contrast)" ink selection policy. */
class LockScreenInkPolicyTest {
    @Test fun defaultBlackMaskOverDarkWallpaperPicksLightInk() {
        val ocean = 0xFF263B4F.toInt()
        assertEquals(LockScreenInkPolicy.LIGHT_INK,
            LockScreenInkPolicy.chooseInk(ocean, 0x4D000000))
    }

    @Test fun lightSolidGlassWithDefaultMaskPicksDarkInk() {
        val glass = 0xFFEFF2F4.toInt()
        assertEquals(LockScreenInkPolicy.DARK_INK,
            LockScreenInkPolicy.chooseInk(glass, 0x4D000000))
    }

    @Test fun aLightMaskFlipsInkToDarkAndADarkMaskFlipsItToLight() {
        val ocean = 0xFF263B4F.toInt()
        val lightMask = 0xCCFFFFFF.toInt() // 80% white
        assertEquals(LockScreenInkPolicy.DARK_INK,
            LockScreenInkPolicy.chooseInk(ocean, lightMask))

        val white = 0xFFEFF2F4.toInt()
        val darkMask = 0xCC000000.toInt() // 80% black
        assertEquals(LockScreenInkPolicy.LIGHT_INK,
            LockScreenInkPolicy.chooseInk(white, darkMask))
    }

    @Test fun autoScrimIsAccountedForWhenChoosingInk() {
        // Dark ocean, no mask; an auto scrim with a light candidate is black 20%, with a dark
        // candidate is white 20%. The light candidate still wins.
        val ocean = 0xFF263B4F.toInt()
        val ink = LockScreenInkPolicy.chooseInk(ocean, 0) { cand ->
            if (cand == LockScreenInkPolicy.LIGHT_INK) 0x33000000 else 0x33FFFFFF
        }
        assertEquals(LockScreenInkPolicy.LIGHT_INK, ink)
    }

    @Test fun maskAndScrimUseSrcOverAndAverageSkipsTransparentPixels() {
        val white = 0xFFFFFFFF.toInt()
        val halfBlack = 0x80000000.toInt()
        val mixed = LockScreenInkPolicy.over(white, halfBlack)
        assertTrue(LockScreenInkPolicy.luminance(mixed) in 0.2..0.3)
        val avg = LockScreenInkPolicy.averageColor(intArrayOf(
            0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0x00FFFFFF
        ))
        assertEquals(0xFF800080.toInt(), avg)
    }
}
