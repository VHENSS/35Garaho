package zes.grh.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLabelPolicyTest {
    @Test fun capsHomeLabelsAt13spEvenWhenConfigured15sp() {
        // 480x854 3x4 tile: minor side ~140px, scaledDensity 1.5 -> previously 15sp (22.5px).
        assertEquals(13f * 1.5f, HomeLabelPolicy.baseTextSize(140f, 15f, 1.5f), 0.01f)
    }

    @Test fun keepsSmallerConfiguredLabelSize() {
        assertEquals(10f * 1.5f, HomeLabelPolicy.baseTextSize(140f, 10f, 1.5f), 0.01f)
    }

    @Test fun tileHeightStillLimitsBaseSizeForSmallTiles() {
        assertEquals(100f * HomeLabelPolicy.BASE_HEIGHT_FRACTION,
            HomeLabelPolicy.baseTextSize(100f, 15f, 1.5f), 0.01f)
    }

    @Test fun longLabelShrinksToFitBeforeMinClamp() {
        val base = HomeLabelPolicy.baseTextSize(140f, 15f, 1.5f)
        val avail = HomeLabelPolicy.availableWidth(140f)
        assertEquals(140f * HomeLabelPolicy.WIDTH_FRACTION, avail, 0.01f)
        val fitted = HomeLabelPolicy.fittedTextSize(avail * 1.25f, base, avail, 9f * 1.5f)
        assertEquals(base * 0.8f, fitted, 0.01f)
        val tiny = HomeLabelPolicy.fittedTextSize(avail * 4f, base, avail, 9f * 1.5f)
        assertEquals(9f * 1.5f, tiny, 0.01f)
    }

    @Test fun shortLabelKeepsBaseSize() {
        val base = HomeLabelPolicy.baseTextSize(140f, 15f, 1.5f)
        val avail = HomeLabelPolicy.availableWidth(140f)
        assertEquals(base, HomeLabelPolicy.fittedTextSize(avail * 0.7f, base, avail, 9f * 1.5f), 0.01f)
    }
}
