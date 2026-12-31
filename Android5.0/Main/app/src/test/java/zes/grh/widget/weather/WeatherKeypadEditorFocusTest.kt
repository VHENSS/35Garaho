package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.theme.DialogFocus

/**
 * Pure-JVM contrast audit for the colours used by the Weather keypad editor and its sub-dialogs
 * (same formulas as WeatherKeypadStyle / WeatherDialogButtons / the header badge and pill).
 */
class WeatherKeypadEditorFocusTest {
    private val darkSurfaces = listOf(
        0xFF111318.toInt(),
        0xFF1A1E24.toInt(),
        0xFF202329.toInt(),
        0xFF2A2F3A.toInt()
    )
    private val accents = listOf(
        0xFF3B82F6.toInt(),
        0xFF2563EB.toInt(),
        0xFFF59E0B.toInt(),
        0xFF10B981.toInt(),
        0xFF8B5CF6.toInt(),
        0xFF1E3A8A.toInt()
    )
    private val lightInk = 0xFFF5F7FA.toInt()
    private val darkInk = 0xFF111827.toInt()
    private val lightSurface = 0xFFF8F9FB.toInt()

    private fun ratio(a: Int, b: Int): Double = DialogFocus.contrastRatio(a, b)
    private fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    private fun secondaryButtonBg(surface: Int, ink: Int): Int =
        DialogFocus.blend(surface, ink, if (DialogFocus.isDarkSurface(surface)) 0.16f else 0.06f)

    private fun secondaryColor(surface: Int, ink: Int): Int =
        DialogFocus.ensureContrast(DialogFocus.blend(ink, surface, 0.30f), surface, 4.0)

    private fun valueColor(surface: Int, accent: Int): Int =
        DialogFocus.ensureContrast(accent, surface, 4.5)

    private fun badgeBg(surface: Int, accent: Int): Int =
        DialogFocus.blend(surface, accent, if (DialogFocus.isDarkSurface(surface)) 0.30f else 0.14f)

    private fun pillBg(surface: Int, accent: Int): Int =
        DialogFocus.blend(surface, accent, if (DialogFocus.isDarkSurface(surface)) 0.38f else 0.18f)

    @Test
    fun darkFocusRowsAreOpaqueAndMeetContrastThresholds() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                val palette = DialogFocus.palette(surface, accent, lightInk)
                assertTrue("surface $surface must be dark", palette.dark)
                assertEquals(255, alpha(palette.fill))
                assertEquals(255, alpha(palette.border))
                assertEquals(255, alpha(palette.content))
                assertTrue(
                    "focus fill contrast ${ratio(palette.fill, surface)} < 2",
                    ratio(palette.fill, surface) >= DialogFocus.MIN_DARK_FILL_CONTRAST
                )
                assertTrue(
                    "focus border contrast ${ratio(palette.border, surface)} < 3",
                    ratio(palette.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST
                )
                assertTrue(
                    "focus content contrast ${ratio(palette.content, palette.fill)} < 4.5",
                    ratio(palette.content, palette.fill) >= DialogFocus.MIN_TEXT_CONTRAST
                )
            }
        }
    }

    @Test
    fun darkUnfocusedLabelsValuesHintsAndErrorsStayReadable() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                val label = DialogFocus.contentOn(surface, lightInk)
                assertTrue("label contrast", ratio(label, surface) >= 4.5)
                val value = valueColor(surface, accent)
                assertTrue("value contrast ${ratio(value, surface)}", ratio(value, surface) >= 4.5)
                val secondary = secondaryColor(surface, lightInk)
                assertTrue("secondary contrast ${ratio(secondary, surface)}", ratio(secondary, surface) >= 4.0)
                // The error hint reuses the accent value colour, which is also >= 4.5:1.
                assertTrue("error hint contrast", ratio(value, surface) >= 4.5)
            }
        }
    }

    @Test
    fun darkBadgesPillsAndSecondaryButtonsAreOpaqueAndReadable() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                for (bg in listOf(badgeBg(surface, accent), pillBg(surface, accent), secondaryButtonBg(surface, lightInk))) {
                    assertEquals(255, alpha(bg))
                }
                val badge = badgeBg(surface, accent)
                val badgeText = DialogFocus.contentOn(badge, lightInk)
                assertTrue("badge text contrast ${ratio(badgeText, badge)}", ratio(badgeText, badge) >= 4.5)
                assertTrue(
                    "badge border contrast",
                    ratio(DialogFocus.ensureContrast(accent, badge, 2.4), badge) >= 2.4
                )
                val pill = pillBg(surface, accent)
                val pillText = DialogFocus.contentOn(pill, lightInk)
                assertTrue("pill text contrast ${ratio(pillText, pill)}", ratio(pillText, pill) >= 4.5)

                val secondaryBg = secondaryButtonBg(surface, lightInk)
                val secondaryText = DialogFocus.contentOn(secondaryBg, lightInk)
                assertTrue("secondary button text ${ratio(secondaryText, secondaryBg)}", ratio(secondaryText, secondaryBg) >= 4.5)
                val border = DialogFocus.ensureContrast(lightInk, secondaryBg, 3.0)
                assertTrue("secondary button border ${ratio(border, secondaryBg)}", ratio(border, secondaryBg) >= 3.0)

                val primary = DialogFocus.palette(surface, accent, lightInk)
                assertTrue(
                    "apply button text contrast ${ratio(primary.content, primary.fill)}",
                    ratio(primary.content, primary.fill) >= 4.5
                )
            }
        }
    }

    @Test
    fun lightThemeKeepsFocusValuesHintsAndButtonsReadable() {
        for (accent in listOf(0xFF3B82F6.toInt(), 0xFF2563EB.toInt(), 0xFFB45309.toInt(), 0xFF111827.toInt())) {
            val palette = DialogFocus.palette(lightSurface, accent, darkInk)
            assertFalse(palette.dark)
            assertEquals(255, alpha(palette.fill))
            assertTrue(
                "light focus content ${ratio(palette.content, palette.fill)}",
                ratio(palette.content, palette.fill) >= 4.5
            )
            assertTrue(
                "light focus border ${ratio(palette.border, palette.fill)}",
                ratio(palette.border, palette.fill) >= 2.4
            )
            val label = DialogFocus.contentOn(lightSurface, darkInk)
            assertTrue(ratio(label, lightSurface) >= 4.5)
            assertTrue(ratio(valueColor(lightSurface, accent), lightSurface) >= 4.5)
            assertTrue(ratio(secondaryColor(lightSurface, darkInk), lightSurface) >= 4.0)
            val badge = badgeBg(lightSurface, accent)
            assertTrue(
                "light badge text ${ratio(DialogFocus.contentOn(badge, darkInk), badge)}",
                ratio(DialogFocus.contentOn(badge, darkInk), badge) >= 4.5
            )
            val pill = pillBg(lightSurface, accent)
            assertTrue(
                "light pill text ${ratio(DialogFocus.contentOn(pill, darkInk), pill)}",
                ratio(DialogFocus.contentOn(pill, darkInk), pill) >= 4.5
            )
            val secondaryBg = secondaryButtonBg(lightSurface, darkInk)
            val secondaryText = DialogFocus.contentOn(secondaryBg, darkInk)
            assertTrue(ratio(secondaryText, secondaryBg) >= 4.5)
        }
    }

    @Test
    fun paletteAutoDetectsDarkSurface() {
        assertTrue(DialogFocus.palette(0xFF202329.toInt(), 0xFF3B82F6.toInt(), lightInk).dark)
        assertFalse(DialogFocus.palette(lightSurface, 0xFF3B82F6.toInt(), darkInk).dark)
    }
}
