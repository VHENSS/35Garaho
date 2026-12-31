package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/** Regression contract for the KYF31 Drawer bottom gap (96px double nav inset) and API tiers. */
class DrawerInsetPolicyTest {
    @Test fun kyf31ContentWindowEndsAboveOemBarSoBottomPaddingIsZero() {
        // KYF31 API22: Drawer 0..758 inside content window, Decor 0..854, OEM bar 758..854, nav=96.
        for (mode in listOf(DrawerInsetPolicy.GRID, DrawerInsetPolicy.LIST)) {
            assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(758, 854, oemNativeActive = true, systemNavBarHeightPx = 96))
            assertEquals(0, DrawerInsetPolicy.bottomPaddingForMode(mode, 758, 854, true, 96))
        }
    }

    @Test fun f03lAndKyf42FullWindowDrawerReservesOemNavInset() {
        // F-03L API27 / KYF42 API29: Drawer 0..854 spans full Decor; OEM bar overlays bottom 96.
        for ((api, nav) in listOf(27 to 96, 29 to 96)) {
            for (mode in listOf(DrawerInsetPolicy.GRID, DrawerInsetPolicy.LIST)) {
                assertEquals("API $api $mode", nav,
                    DrawerInsetPolicy.bottomPaddingForMode(mode, 854, 854, true, nav))
            }
        }
    }

    @Test fun appDrawnSoftkeyBarNeverDoubleReservesNavInset() {
        // APP_CUSTOM: SoftkeyBarView is a child of the Drawer and reserves its own height.
        for (api in listOf(21, 22, 27, 29, 33, 35, 36, 37)) {
            assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(854, 854, oemNativeActive = false, systemNavBarHeightPx = 96))
            assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(758, 854, oemNativeActive = false, systemNavBarHeightPx = 96))
        }
    }

    @Test fun unknownPreLayoutGeometryDoesNotInventPadding() {
        assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(0, 0, true, 96))
        assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(0, 854, true, 96))
        assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(854, 0, true, 96))
        assertEquals(0, DrawerInsetPolicy.bottomPaddingPx(854, 854, true, -5))
    }

    @Test fun topPaddingUsesMeasuredStatusInsetAndClampsNegative() {
        assertEquals(54, DrawerInsetPolicy.topPaddingPx(54))
        assertEquals(0, DrawerInsetPolicy.topPaddingPx(0))
        assertEquals(0, DrawerInsetPolicy.topPaddingPx(-1))
    }

    @Test fun policyIsIndependentOfApiLevelAndIdenticalInGridAndList() {
        // Geometry-based: same inputs produce same result regardless of API ladder 21..37.
        val apiTiers = listOf(21, 22, 23, 27, 29, 33, 35, 36, 37)
        for (api in apiTiers) {
            assertEquals("API $api", 0, DrawerInsetPolicy.bottomPaddingPx(758, 854, true, 96))
            assertEquals("API $api", 96, DrawerInsetPolicy.bottomPaddingPx(854, 854, true, 96))
        }
        assertEquals(DrawerInsetPolicy.bottomPaddingPx(758, 854, true, 96),
            DrawerInsetPolicy.bottomPaddingForMode(DrawerInsetPolicy.GRID, 758, 854, true, 96))
        assertEquals(DrawerInsetPolicy.bottomPaddingPx(758, 854, true, 96),
            DrawerInsetPolicy.bottomPaddingForMode(DrawerInsetPolicy.LIST, 758, 854, true, 96))
    }
}
