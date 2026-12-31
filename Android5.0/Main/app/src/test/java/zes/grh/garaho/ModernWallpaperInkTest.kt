package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Test
import zes.grh.core.theme.modernWallpaperInk

/** Modern 0% tiles over a real wallpaper must stay readable (KYF42 live regression). */
class ModernWallpaperInkTest {
    @Test fun darkSystemWallpaperGetsLightInkAndLightWallpaperGetsDarkInk() {
        assertEquals(0xFFF3F5F8.toInt(), modernWallpaperInk(sampledLight = false, fallbackSurfaceLuminance = 0.9))
        assertEquals(0xFF15171A.toInt(), modernWallpaperInk(sampledLight = true, fallbackSurfaceLuminance = 0.05))
        // Sampled wallpaper tone wins over the (transparent) tile surface estimate.
        assertEquals(0xFFF3F5F8.toInt(), modernWallpaperInk(sampledLight = false, fallbackSurfaceLuminance = 0.95))
        assertEquals(0xFF15171A.toInt(), modernWallpaperInk(sampledLight = true, fallbackSurfaceLuminance = 0.1))
    }

    @Test fun unavailableWallpaperSampleFallsBackToSurfaceLuminance() {
        assertEquals(0xFFF3F5F8.toInt(), modernWallpaperInk(sampledLight = null, fallbackSurfaceLuminance = 0.05))
        assertEquals(0xFF15171A.toInt(), modernWallpaperInk(sampledLight = null, fallbackSurfaceLuminance = 0.8))
    }
}
