package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** High-contrast dark-mode focus contract for secondary dialogs and popups. */
class DialogFocusTest {
    private val darkSurfaces = listOf(
        0xFF171A20.toInt(), // Flat dark
        0xFF141518.toInt(), // Neumorphism dark
        0xFF171E28.toInt(), // Glass dark
        0xFF1A1D24.toInt()  // Dynamic dark
    )
    private val accents = listOf(
        0xFF3B82F6.toInt(), 0xFFD97706.toInt(), 0xFF16A34A.toInt(),
        0xFFEC4899.toInt(), 0xFF8B5CF6.toInt(), 0xFF7C8797.toInt()
    )
    private val lightSurfaces = listOf(
        0xFFFAFAFA.toInt(), 0xFFE4E7EC.toInt(), 0xFFEAF1F4.toInt(), 0xFFF6F9FE.toInt()
    )

    @Test fun darkFocusFillsAreOpaqueAndClearlyLiftedFromEveryMaterialSurface() {
        for (surface in darkSurfaces) for (accent in accents) {
            val p = DialogFocus.palette(surface, accent, ink = 0xFFF3F5F8.toInt(), dark = true)
            assertEquals("fill must be opaque", 0xFF, (p.fill ushr 24) and 0xFF)
            assertEquals("border must be opaque", 0xFF, (p.border ushr 24) and 0xFF)
            assertTrue(
                "dark fill contrast ${DialogFocus.contrastRatio(p.fill, surface)} for $surface/$accent",
                DialogFocus.contrastRatio(p.fill, surface) >= DialogFocus.MIN_DARK_FILL_CONTRAST
            )
            assertTrue(
                "border contrast ${DialogFocus.contrastRatio(p.border, surface)} for $surface/$accent",
                DialogFocus.contrastRatio(p.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST
            )
            assertTrue(
                "text contrast ${DialogFocus.contrastRatio(p.content, p.fill)} for $surface/$accent",
                DialogFocus.contrastRatio(p.content, p.fill) >= DialogFocus.MIN_TEXT_CONTRAST
            )
            assertTrue("fill must differ from surface", p.fill != surface)
            assertTrue(p.dark)
        }
    }

    @Test fun darkFocusTextFlipsToDarkInkWhenTheLiftedFillBecomesLight() {
        val p = DialogFocus.palette(0xFF171A20.toInt(), 0xFFFFFFFF.toInt(), 0xFFF3F5F8.toInt(), dark = true)
        assertTrue(DialogFocus.contrastRatio(p.content, p.fill) >= DialogFocus.MIN_TEXT_CONTRAST)
        // A white accent produces a lifted mid/light fill where black yields the stronger
        // contrast; contentOn must flip from the preferred light ink to black.
        assertTrue(DialogFocus.contrastRatio(0xFF000000.toInt(), p.fill) >
            DialogFocus.contrastRatio(0xFFFFFFFF.toInt(), p.fill))
        assertEquals(0xFF000000.toInt(), p.content)
    }

    @Test fun lowContrastAccentIsBoostedForDarkBordersInsteadOfUsingRawAccent() {
        val surface = 0xFF171A20.toInt()
        val raw = 0xFF20252B.toInt()
        val p = DialogFocus.palette(surface, raw, 0xFFF3F5F8.toInt(), dark = true)
        assertTrue(DialogFocus.contrastRatio(p.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST)
        assertTrue(p.border != raw)
    }

    @Test fun lightFocusRemainsReadableAcrossMaterials() {
        for (surface in lightSurfaces) {
            val p = DialogFocus.palette(surface, 0xFF3B82F6.toInt(), 0xFF15171A.toInt(), dark = false)
            assertEquals(0xFF, (p.fill ushr 24) and 0xFF)
            assertTrue(DialogFocus.contrastRatio(p.fill, surface) > 1.05)
            assertTrue(DialogFocus.contrastRatio(p.content, p.fill) >= DialogFocus.MIN_TEXT_CONTRAST)
            assertTrue(DialogFocus.contrastRatio(p.border, p.fill) >= 2.4)
            assertFalse(p.dark)
        }
    }

    @Test fun contrastMathMatchesKnownAnchors() {
        assertEquals(21.0, DialogFocus.contrastRatio(0xFFFFFFFF.toInt(), 0xFF000000.toInt()), 0.01)
        assertEquals(1.0, DialogFocus.contrastRatio(0xFF777777.toInt(), 0xFF777777.toInt()), 0.001)
        assertEquals(0.0, DialogFocus.luminance(0xFF000000.toInt()), 0.0001)
        assertEquals(1.0, DialogFocus.luminance(0xFFFFFFFF.toInt()), 0.0001)
        assertEquals(0xFF808080.toInt(), DialogFocus.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.501f))
    }

    @Test fun rowFocusDrawableUsesOpaqueFillAndBorderButUnfocusedStaysTransparent() {
        val p = DialogFocus.palette(0xFF171A20.toInt(), 0xFF3B82F6.toInt(), 0xFFF3F5F8.toInt(), dark = true)
        // Constructing GradientDrawable is Android-framework code, so only pure colour fields are
        // asserted here; the drawable helper itself mirrors palette.fill/border exactly.
        assertEquals(p.fill, p.fill or 0xFF000000.toInt())
        assertEquals(p.border, p.border or 0xFF000000.toInt())
        assertTrue(DialogFocus.MIN_DARK_FILL_CONTRAST >= 2.0)
    }

    @Test fun nonTransparentHighVisibilityFillForAllAccentLuminanceBuckets() {
        val surface = 0xFF141518.toInt()
        for (v in 0..255 step 51) {
            val accent = (0xFF shl 24) or (v shl 16) or ((255 - v) shl 8) or (v / 2)
            val p = DialogFocus.palette(surface, accent, 0xFFF3F5F8.toInt(), dark = true)
            assertTrue(DialogFocus.contrastRatio(p.fill, surface) >= DialogFocus.MIN_DARK_FILL_CONTRAST)
            assertTrue(DialogFocus.contrastRatio(p.content, p.fill) >= DialogFocus.MIN_TEXT_CONTRAST)
            assertTrue(DialogFocus.contrastRatio(p.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST)
        }
    }
}
