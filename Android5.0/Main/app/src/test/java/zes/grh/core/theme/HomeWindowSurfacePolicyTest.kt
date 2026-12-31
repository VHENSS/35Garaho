package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Window-flag/opacity contract for the F-03L System-lockscreen / idle-lock leak fix.
 *
 * Two failure modes were observed on F-03L:
 *  1. Solid Home + transparent window + FLAG_SHOW_WALLPAPER → default ROM wallpaper visible
 *     in the hidden 96 px OEM NavigationBar strip while the keyguard is showing.
 *  2. Keeping FLAG_SHOW_WALLPAPER on an opaque solid Home still let Home stay visible above
 *     the physical-wake keyguard (input went to StatusBar; OEM bottom bar was missing).
 * Therefore: a solid / LIGHT_GREY / custom-bitmap Home must be opaque AND must never carry
 * FLAG_SHOW_WALLPAPER; only live system wallpaper (source 1) may do transparent + flag.
 */
class HomeWindowSurfacePolicyTest {
    @Test fun solidAndLightGreyHomeNeverUseWallpaperFlagAndAlwaysOpaque() {
        val backgrounds = listOf(
            0xFFDDDDDD.toInt(), // light flat default
            ThemePolarity.KYF42_SOFTKEY_BAR_BG, // LIGHT_GREY (#5F686D)
            0xFF121212.toInt(), // dark flat
            0xFF202124.toInt()
        )
        for (bg in backgrounds) {
            assertFalse(HomeWindowSurfacePolicy.usesSystemWallpaperFlag(HomeWindowSurfacePolicy.SOURCE_SOLID))
            assertEquals(255, HomeWindowSurfacePolicy.windowBackgroundAlpha(HomeWindowSurfacePolicy.SOURCE_SOLID))
            assertEquals(0xFF000000.toInt() or bg,
                HomeWindowSurfacePolicy.windowBackgroundColor(HomeWindowSurfacePolicy.SOURCE_SOLID, bg))
        }
    }

    @Test fun customBitmapBackdropIsOpaqueAndNeverUsesWallpaperFlag() {
        val base = 0xFF1C1F24.toInt()
        assertFalse(HomeWindowSurfacePolicy.usesSystemWallpaperFlag(HomeWindowSurfacePolicy.SOURCE_CUSTOM_BITMAP))
        assertEquals(255, HomeWindowSurfacePolicy.windowBackgroundAlpha(HomeWindowSurfacePolicy.SOURCE_CUSTOM_BITMAP))
        assertEquals(base, HomeWindowSurfacePolicy.windowBackgroundColor(HomeWindowSurfacePolicy.SOURCE_CUSTOM_BITMAP, base))
    }

    @Test fun onlyLiveSystemWallpaperUsesTransparentWindowAndWallpaperFlag() {
        assertTrue(HomeWindowSurfacePolicy.usesSystemWallpaperFlag(HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER))
        assertEquals(0, HomeWindowSurfacePolicy.windowBackgroundAlpha(HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER))
        assertEquals(0, HomeWindowSurfacePolicy.windowBackgroundColor(HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER, 0xFFAABBCC.toInt()))
    }

    @Test fun solidColorNeverBecomesTransparentRegardlessOfInputAlpha() {
        val semi = 0x80AABBCC.toInt()
        assertEquals(0xFFAABBCC.toInt(), HomeWindowSurfacePolicy.windowBackgroundColor(HomeWindowSurfacePolicy.SOURCE_SOLID, semi))
        assertEquals(255, HomeWindowSurfacePolicy.windowBackgroundAlpha(HomeWindowSurfacePolicy.SOURCE_SOLID))
        assertFalse(HomeWindowSurfacePolicy.usesSystemWallpaperFlag(HomeWindowSurfacePolicy.SOURCE_SOLID))
    }
}
