package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lock editor preview follows each display's portrait/landscape aspect ratio. */
class LockPreviewGeometryTest {
    @Test fun portraitPhoneGetsTallPreviewNotLandscapeBox() {
        val s = LockPreviewGeometry.fit(480, 854, 438, 144, 0.38f)
        assertTrue("portrait preview must be taller than wide: $s", s.height > s.width)
        assertTrue("uses the display height budget", s.height in 320..330)
        assertTrue(LockPreviewGeometry.preservesAspect(480, 854, s))
    }

    @Test fun landscapeTabletGetsWidePreview() {
        val s = LockPreviewGeometry.fit(1280, 800, 1252, 144, 0.38f)
        assertTrue("landscape preview wider than tall", s.width > s.height)
        assertTrue(LockPreviewGeometry.preservesAspect(1280, 800, s))
    }

    @Test fun tabletPortraitAlsoFollowsItsOwnAspect() {
        val s = LockPreviewGeometry.fit(800, 1280, 772, 144, 0.38f)
        assertTrue(s.height > s.width)
        assertTrue(LockPreviewGeometry.preservesAspect(800, 1280, s))
    }

    @Test fun narrowScreenIsCappedByWidthWithoutLosingAspect() {
        val s = LockPreviewGeometry.fit(320, 480, 292, 144, 0.80f)
        assertTrue("height reduced to width cap", s.height <= 480 && s.width <= 292)
        assertTrue(LockPreviewGeometry.preservesAspect(320, 480, s))
    }

    @Test fun differentResolutionsProduceDifferentPreviewShapes() {
        val phone = LockPreviewGeometry.fit(480, 854, 438, 144, 0.38f)
        val tall = LockPreviewGeometry.fit(720, 1600, 678, 144, 0.38f)
        assertTrue(tall.height > phone.height)
        assertTrue(tall.width != phone.width)
        assertEquals(false, tall.width == tall.height)
    }
}
