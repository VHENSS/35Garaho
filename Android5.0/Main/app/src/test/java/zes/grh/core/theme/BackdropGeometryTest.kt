package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM contract for the shared wallpaper center-crop and the blur downsample.
 *
 * `BackdropGeometry` also documents the corrected KYF31 content geometry: after
 * `Home.clearSystemWindowFits` removes the framework fitsSystemWindows inset, both Home and
 * Drawer use a 480x758 Board (top at y=0) instead of the old 480x704 board at y=54, so the
 * Home<->Drawer return cannot re-crop the wallpaper.
 */
class BackdropGeometryTest {
    @Test fun centerCropIsCentredFillsAndPreservesAspect() {
        val c = BackdropGeometry.centerCropSource(1200, 1600, 480, 854)
        assertEquals(600f, (c[0] + c[2]) / 2f, 0.01f)
        assertEquals(800f, (c[1] + c[3]) / 2f, 0.01f)
        assertTrue(c[0] >= 0f && c[1] >= 0f && c[2] <= 1200f && c[3] <= 1600f)
        assertEquals(480f / 854f, (c[2] - c[0]) / (c[3] - c[1]), 0.0001f)
        // One crop dimension must fill the source exactly (no letterboxing).
        assertTrue(c[3] - c[1] == 1600f || c[2] - c[0] == 1200f)

        val landscape = BackdropGeometry.centerCropSource(1600, 1200, 480, 854)
        assertEquals(800f, (landscape[0] + landscape[2]) / 2f, 0.01f)
        assertEquals(600f, (landscape[1] + landscape[3]) / 2f, 0.01f)
        assertEquals(480f / 854f,
            (landscape[2] - landscape[0]) / (landscape[3] - landscape[1]), 0.0001f)
    }

    @Test fun equalAspectCropIsTheWholeSource() {
        val c = BackdropGeometry.centerCropSource(480, 758, 480, 758)
        assertEquals(0f, c[0], 0.001f)
        assertEquals(0f, c[1], 0.001f)
        assertEquals(480f, c[2], 0.001f)
        assertEquals(758f, c[3], 0.001f)
    }

    @Test fun sharedBlurDownsampleMatchesTheSettings180Bucket() {
        // Home and Drawer now share the same 480x758 content viewport (after the fits fix).
        assertEquals(114, BackdropGeometry.downsampleSize(480, 758, 180)[0])
        assertEquals(180, BackdropGeometry.downsampleSize(480, 758, 180)[1])
        assertEquals(101, BackdropGeometry.downsampleSize(480, 854, 180)[0])
        assertEquals(180, BackdropGeometry.downsampleSize(480, 854, 180)[1])
        assertEquals(100, BackdropGeometry.downsampleSize(100, 100, 180)[0])
        assertEquals(100, BackdropGeometry.downsampleSize(100, 100, 180)[1])
        val wide = BackdropGeometry.downsampleSize(3000, 1000, 180)
        assertEquals(180, wide[0])
        assertEquals(60, wide[1])
    }

    @Test fun downsampleNeverExceedsMaxSideAndNeverDropsBelow32() {
        val d = BackdropGeometry.downsampleSize(480, 758, 180)
        assertTrue(d[0] in 32..180 && d[1] in 32..180)
        val tiny = BackdropGeometry.downsampleSize(40, 4000, 180)
        assertEquals(32, tiny[0])
        assertEquals(180, tiny[1])
    }
}
