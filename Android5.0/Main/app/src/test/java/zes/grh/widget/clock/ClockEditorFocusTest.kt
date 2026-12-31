package zes.grh.widget.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.theme.DialogFocus

/**
 * Dark-mode focus contrast audit for the Clock Editor surfaces.
 *
 * Focus rows, block/quick menus, the align-and-snap menu, the exact geometry sheet and the
 * confirm buttons all derive their colours from [ClockEditorThemeRules] / [DialogFocus].
 * These assertions mirror the visual contract: opaque fill vs dialog surface >= 2.0:1,
 * 2 dp accent border, and every text/foreground colour >= 4.5:1 on its own background.
 */
class ClockEditorFocusTest {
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

    private fun ratio(a: Int, b: Int): Double = DialogFocus.contrastRatio(a, b)
    private fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    @Test
    fun darkFocusFillIsOpaqueAndAtLeastTwoToOneAgainstSurface() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                val palette = ClockEditorThemeRules.palette(surface, accent, lightInk)
                assertTrue("surface $surface must audit as dark", palette.dark)
                assertEquals("focus fill must be opaque (surface=$surface accent=$accent)", 255, alpha(palette.fill))
                assertEquals("focus border must be opaque", 255, alpha(palette.border))
                assertEquals("focus text must be opaque", 255, alpha(palette.content))
                assertTrue(
                    "fill contrast ${ratio(palette.fill, surface)} < 2 for surface=$surface accent=$accent",
                    ratio(palette.fill, surface) >= DialogFocus.MIN_DARK_FILL_CONTRAST
                )
                assertTrue(
                    "border contrast ${ratio(palette.border, surface)} < 3 for surface=$surface accent=$accent",
                    ratio(palette.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST
                )
                assertTrue(
                    "focused text contrast ${ratio(palette.content, palette.fill)} < 4.5",
                    ratio(palette.content, palette.fill) >= DialogFocus.MIN_TEXT_CONTRAST
                )
            }
        }
    }

    @Test
    fun darkUnfocusedValuesSecondaryHintsAndTitlesMeetTextContrast() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                val title = ClockEditorThemeRules.text(lightInk, surface)
                val value = ClockEditorThemeRules.valueText(surface, accent)
                val secondary = ClockEditorThemeRules.secondaryText(surface, lightInk)
                assertTrue("title contrast ${ratio(title, surface)}", ratio(title, surface) >= 4.5)
                assertTrue("value contrast ${ratio(value, surface)}", ratio(value, surface) >= 4.5)
                assertTrue("secondary contrast ${ratio(secondary, surface)}", ratio(secondary, surface) >= 4.5)
            }
        }
    }

    @Test
    fun darkHudBadgeAndButtonsStayReadable() {
        for (surface in darkSurfaces) {
            for (accent in accents) {
                val hud = ClockEditorThemeRules.hudBackground(surface, lightInk, true)
                assertEquals(255, alpha(hud))
                val hudText = ClockEditorThemeRules.text(lightInk, hud)
                assertTrue("hud contrast ${ratio(hudText, hud)}", ratio(hudText, hud) >= 4.5)

                for (fraction in listOf(0.28f, 0.20f)) {
                    val badge = ClockEditorThemeRules.badgeBackground(surface, accent, fraction)
                    assertEquals(255, alpha(badge))
                    val badgeText = ClockEditorThemeRules.text(accent, badge)
                    assertTrue(
                        "badge text contrast ${ratio(badgeText, badge)} (surface=$surface accent=$accent)",
                        ratio(badgeText, badge) >= 4.5
                    )
                }

                val secondaryBg = ClockEditorThemeRules.secondaryButtonBackground(surface, lightInk)
                assertEquals(255, alpha(secondaryBg))
                val secondaryText = DialogFocus.contentOn(secondaryBg, lightInk)
                assertTrue("cancel button contrast ${ratio(secondaryText, secondaryBg)}", ratio(secondaryText, secondaryBg) >= 4.5)
                val border = DialogFocus.ensureContrast(lightInk, secondaryBg, 3.0)
                assertTrue("cancel border contrast ${ratio(border, secondaryBg)}", ratio(border, secondaryBg) >= 3.0)

                val focusPalette = ClockEditorThemeRules.palette(surface, accent, lightInk)
                assertTrue(
                    "confirm button text contrast ${ratio(focusPalette.content, focusPalette.fill)}",
                    ratio(focusPalette.content, focusPalette.fill) >= 4.5
                )
            }
        }
    }

    @Test
    fun lightThemeKeepsFocusAndSecondaryTextReadable() {
        val surface = 0xFFF8F9FB.toInt()
        val ink = 0xFF111827.toInt()
        val accents = listOf(0xFF3B82F6.toInt(), 0xFF2563EB.toInt(), 0xFFB45309.toInt())
        for (accent in accents) {
            val palette = ClockEditorThemeRules.palette(surface, accent, ink)
            assertFalse(palette.dark)
            assertEquals(255, alpha(palette.fill))
            assertTrue(
                "light focus text contrast ${ratio(palette.content, palette.fill)}",
                ratio(palette.content, palette.fill) >= 4.5
            )
            assertTrue(
                "light focus border contrast ${ratio(palette.border, palette.fill)}",
                ratio(palette.border, palette.fill) >= 2.4
            )
            assertTrue(ratio(ClockEditorThemeRules.text(ink, surface), surface) >= 4.5)
            assertTrue(ratio(ClockEditorThemeRules.valueText(surface, accent), surface) >= 4.5)
            assertTrue(ratio(ClockEditorThemeRules.secondaryText(surface, ink), surface) >= 4.5)
            val badge = ClockEditorThemeRules.badgeBackground(surface, accent, 0.28f)
            assertTrue(ratio(ClockEditorThemeRules.text(accent, badge), badge) >= 4.5)
        }
    }

    @Test
    fun paletteAutoDetectsDarkSurfaceWhenNotSpecified() {
        assertTrue(ClockEditorThemeRules.palette(0xFF202329.toInt(), 0xFF3B82F6.toInt(), lightInk).dark)
        assertFalse(ClockEditorThemeRules.palette(0xFFF8F9FB.toInt(), 0xFF3B82F6.toInt(), 0xFF111827.toInt()).dark)
    }
}
