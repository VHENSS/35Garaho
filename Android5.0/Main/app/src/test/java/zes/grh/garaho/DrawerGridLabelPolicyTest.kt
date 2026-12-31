package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drawer grid label sits centered between the icon and tile bottom with equal margin. */
class DrawerGridLabelPolicyTest {
    private val eps = 0.01f

    @Test fun oneLineLabelHasEqualGapToIconAndTileBottom() {
        val cellBottom = 300f; val iconBottom = 230f; val lineH = 24f
        val top = DrawerGridLabelPolicy.blockTop(cellBottom, iconBottom, lineH, 1)
        val bottom = top + DrawerGridLabelPolicy.blockHeight(lineH, 1)
        assertEquals("gap above == gap below", top - iconBottom, cellBottom - bottom, eps)
        assertEquals("single line block is one line high", lineH, bottom - top, eps)
    }

    @Test fun twoLineLabelHasEqualGapToIconAndTileBottom() {
        val cellBottom = 300f; val iconBottom = 214f; val lineH = 22f
        val top = DrawerGridLabelPolicy.blockTop(cellBottom, iconBottom, lineH, 2)
        val bottom = top + DrawerGridLabelPolicy.blockHeight(lineH, 2)
        assertEquals(top - iconBottom, cellBottom - bottom, eps)
        assertEquals(44f, bottom - top, eps)
    }

    @Test fun gapsFollowIconAndTextSize() {
        val cellBottom = 300f; val lineH = 24f
        val smallIconGap = DrawerGridLabelPolicy.gap(cellBottom, 240f, lineH, 1)
        val largeIconGap = DrawerGridLabelPolicy.gap(cellBottom, 220f, lineH, 1)
        // A larger icon ends lower in the same tile, so the equal top/bottom air grows.
        assertTrue("larger icon -> equal air grows with icon size", largeIconGap > smallIconGap)

        val smallTextGap = DrawerGridLabelPolicy.gap(cellBottom, 230f, 18f, 1)
        val largeTextGap = DrawerGridLabelPolicy.gap(cellBottom, 230f, 28f, 1)
        assertTrue("larger text -> smaller air around it", largeTextGap < smallTextGap)
        assertTrue("default text is higher than the old bottom-5 baseline area", smallTextGap > 20f)
    }

    @Test fun noRoomNeverPlacesLabelAboveIcon() {
        val top = DrawerGridLabelPolicy.blockTop(300f, 280f, 24f, 2)
        assertEquals(280f, top, eps)
        assertEquals(0f, DrawerGridLabelPolicy.gap(300f, 280f, 24f, 2), eps)
    }

    @Test fun invalidLineCountClampsToTwo() {
        assertEquals(48f, DrawerGridLabelPolicy.blockHeight(24f, 9), eps)
        assertEquals(24f, DrawerGridLabelPolicy.blockHeight(24f, 0), eps)
    }
}
