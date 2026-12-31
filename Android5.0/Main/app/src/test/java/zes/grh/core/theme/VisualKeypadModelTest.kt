package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the keypad Theme/Icon editor policy:
 * D-pad wrap/clamp stepping, repeat acceleration, all four materials, the four home
 * polarities, wallpaper semantics, Neumorphism finish/variant mapping and every original
 * numeric range/default from the old touch VisualEditor sheet.
 */
class VisualKeypadModelTest {

    // ---------------------------------------------------------------- generic D-pad

    @Test fun selectionWrapsAroundAndIsSafeForSmallCounts() {
        assertEquals(4, VisualKeypadModel.moveSelection(0, -1, 5))
        assertEquals(0, VisualKeypadModel.moveSelection(4, 1, 5))
        assertEquals(2, VisualKeypadModel.moveSelection(1, 6, 5))
        assertEquals(0, VisualKeypadModel.moveSelection(3, 1, 0))
        assertEquals(0, VisualKeypadModel.moveSelection(0, -1, 1))
    }

    @Test fun numericStepsClampInsteadOfWrapping() {
        assertEquals(0, VisualKeypadModel.step(0, -1, 0, 240))
        assertEquals(240, VisualKeypadModel.step(240, 5, 0, 240))
        assertEquals(30, VisualKeypadModel.step(29, 1, 0, 240))
        assertEquals(8, VisualKeypadModel.step(7, 1, 7, 36))
        assertEquals(36, VisualKeypadModel.step(36, 1, 7, 36))
    }

    @Test fun repeatAccelerationAndHoldSteps() {
        assertEquals(1, VisualKeypadModel.repeatMultiplier(0))
        assertEquals(1, VisualKeypadModel.repeatMultiplier(5))
        assertEquals(5, VisualKeypadModel.repeatMultiplier(6))
        assertEquals(5, VisualKeypadModel.repeatMultiplier(12))
        assertEquals(10, VisualKeypadModel.repeatMultiplier(13))
        assertEquals(10, VisualKeypadModel.repeatStep(0, 1, 0, 240, 13))
        assertEquals(5, VisualKeypadModel.repeatStep(0, 1, 0, 240, 6))
        assertEquals(240, VisualKeypadModel.repeatStep(240, 1, 0, 240, 13))
        assertEquals(0, VisualKeypadModel.repeatStep(0, -1, 0, 240, 13))
        // Unit-step specs stay within range too.
        assertEquals(10, VisualKeypadModel.repeatStep(0, 1, 0, 50, 13))
        assertEquals(50, VisualKeypadModel.repeatStep(45, 1, 0, 50, 13))
        assertEquals(50, VisualKeypadModel.repeatStep(50, 1, 0, 50, 3))
    }

    // ---------------------------------------------------------------- theme material

    @Test fun themeOrderMatchesTheFourFirstClassMaterialsIncludingModern() {
        assertEquals(listOf(0, 1, 2, 4), VisualKeypadModel.themeOrder)
        assertEquals(listOf(0, 1, 2, 4), ThemePolicy.orderedThemes)
        assertEquals(0, VisualKeypadModel.themeIndex(0))
        assertEquals(3, VisualKeypadModel.themeIndex(4))
        // Legacy dynamic (3) and unknown values normalise to Flat.
        assertEquals(0, VisualKeypadModel.themeIndex(3))
        assertEquals(0, VisualKeypadModel.themeIndex(99))
    }

    @Test fun themeCyclesForwardAndBackwardIncludingModernToFlat() {
        assertEquals(1, VisualKeypadModel.nextTheme(0, 1))
        assertEquals(2, VisualKeypadModel.nextTheme(1, 1))
        assertEquals(4, VisualKeypadModel.nextTheme(2, 1))
        assertEquals(0, VisualKeypadModel.nextTheme(4, 1))
        assertEquals(4, VisualKeypadModel.nextTheme(0, -1))
        assertEquals(2, VisualKeypadModel.nextTheme(0, 2))
        // A legacy dynamic value first resolves to Flat before stepping.
        assertEquals(1, VisualKeypadModel.nextTheme(3, 1))
    }

    @Test fun materialParameterBlocksMatchTheRenderer() {
        // Neumorphism has no wallpaper block (Material forces source 0), other themes do.
        assertFalse(VisualKeypadModel.hasWallpaper(ThemePolicy.NEUMORPHISM))
        assertTrue(VisualKeypadModel.hasWallpaper(ThemePolicy.FLAT))
        assertTrue(VisualKeypadModel.hasWallpaper(ThemePolicy.GLASS))
        assertTrue(VisualKeypadModel.hasWallpaper(ThemePolicy.MODERN))
        assertTrue(VisualKeypadModel.usesNeo(1))
        assertFalse(VisualKeypadModel.usesNeo(0))
        assertTrue(VisualKeypadModel.usesGlass(2))
        assertFalse(VisualKeypadModel.usesGlass(0))
        // Flat and Modern share the surface block (base/face/alpha).
        assertTrue(VisualKeypadModel.usesSurface(0))
        assertTrue(VisualKeypadModel.usesSurface(4))
        assertFalse(VisualKeypadModel.usesSurface(1))
        assertFalse(VisualKeypadModel.usesSurface(2))
        // Modern's tile opacity defaults to 0%; Flat keeps the original 100%.
        assertEquals(0, VisualKeypadModel.defaultTileAlpha(4))
        assertEquals(100, VisualKeypadModel.defaultTileAlpha(0))
        assertEquals(100, VisualKeypadModel.defaultTileAlpha(1))
        assertEquals(100, VisualKeypadModel.defaultTileAlpha(2))
    }

    // ---------------------------------------------------------------- wallpaper

    @Test fun wallpaperSourceStepsAndNeedsPickerOnlyWithoutAnImage() {
        assertEquals(listOf(0, 1, 2), VisualKeypadModel.wallOrder)
        assertEquals(1, VisualKeypadModel.nextWallSource(0, 1))
        assertEquals(2, VisualKeypadModel.nextWallSource(1, 1))
        assertEquals(0, VisualKeypadModel.nextWallSource(2, 1))
        assertEquals(2, VisualKeypadModel.nextWallSource(0, -1))
        assertTrue(VisualKeypadModel.needsWallpaperPicker(VisualKeypadModel.WALL_IMAGE, false))
        assertFalse(VisualKeypadModel.needsWallpaperPicker(VisualKeypadModel.WALL_IMAGE, true))
        assertFalse(VisualKeypadModel.needsWallpaperPicker(VisualKeypadModel.WALL_SYSTEM, false))
    }

    @Test fun neumorphismIgnoresStoredWallpaperAndWallDimVisibilityFollowsSource() {
        assertEquals(0, VisualKeypadModel.effectiveWallSource(ThemePolicy.NEUMORPHISM, 2))
        assertEquals(2, VisualKeypadModel.effectiveWallSource(ThemePolicy.FLAT, 2))
        assertEquals(1, VisualKeypadModel.effectiveWallSource(ThemePolicy.MODERN, 1))
        assertTrue(VisualKeypadModel.wallDimVisible(ThemePolicy.FLAT, 1))
        assertTrue(VisualKeypadModel.wallDimVisible(ThemePolicy.FLAT, 2))
        assertFalse(VisualKeypadModel.wallDimVisible(ThemePolicy.FLAT, 0))
        assertFalse(VisualKeypadModel.wallDimVisible(ThemePolicy.NEUMORPHISM, 2))
    }

    @Test fun glassBlurControlsOnlyAppearForGlassWhileBlurIsOn() {
        assertTrue(VisualKeypadModel.blurRadiusVisible(ThemePolicy.GLASS, true))
        assertFalse(VisualKeypadModel.blurRadiusVisible(ThemePolicy.GLASS, false))
        assertFalse(VisualKeypadModel.blurRadiusVisible(ThemePolicy.FLAT, true))
        assertFalse(VisualKeypadModel.blurRadiusVisible(ThemePolicy.MODERN, true))
    }

    // ---------------------------------------------------------------- Neumorphism finish

    @Test fun neoFinishMappingMatchesTheLegacySixChoices() {
        val finish = (0..9).map { VisualKeypadModel.neoFinishIndex(it) }
        assertEquals(listOf(0, 1, 2, 3, 3, 3, 4, 4, 4, 5), finish)
        assertEquals(listOf(0, 1, 2, 3, 6, 9), (0..5).map { VisualKeypadModel.neoFromFinish(it) })
        // Finish 0/1/2 map back to the same value; white/black/custom round trip via index.
        assertEquals(0, VisualKeypadModel.neoFromFinish(VisualKeypadModel.neoFinishIndex(0)))
        assertEquals(1, VisualKeypadModel.neoFromFinish(VisualKeypadModel.neoFinishIndex(1)))
        assertEquals(2, VisualKeypadModel.neoFromFinish(VisualKeypadModel.neoFinishIndex(2)))
        assertEquals(3, VisualKeypadModel.neoFromFinish(VisualKeypadModel.neoFinishIndex(5)))
        assertEquals(9, VisualKeypadModel.neoFromFinish(VisualKeypadModel.neoFinishIndex(9)))
    }

    @Test fun neoVariantOnlyAppliesToTheWhiteAndBlackFamilies() {
        assertFalse(VisualKeypadModel.neoShowsVariant(0))
        assertFalse(VisualKeypadModel.neoShowsVariant(2))
        assertTrue(VisualKeypadModel.neoShowsVariant(3))
        assertTrue(VisualKeypadModel.neoShowsVariant(5))
        assertTrue(VisualKeypadModel.neoShowsVariant(6))
        assertTrue(VisualKeypadModel.neoShowsVariant(8))
        assertFalse(VisualKeypadModel.neoShowsVariant(9))
        assertEquals(0, VisualKeypadModel.neoVariant(3))
        assertEquals(2, VisualKeypadModel.neoVariant(5))
        assertEquals(0, VisualKeypadModel.neoVariant(6))
        assertEquals(2, VisualKeypadModel.neoVariant(8))
        assertEquals(0, VisualKeypadModel.neoVariant(0))
        assertEquals(4, VisualKeypadModel.neoWithVariant(3, 1))
        assertEquals(8, VisualKeypadModel.neoWithVariant(6, 2))
        assertEquals(9, VisualKeypadModel.neoWithVariant(9, 2))
        assertEquals(0, VisualKeypadModel.neoWithVariant(0, 2))
        assertTrue(VisualKeypadModel.neoCustomBase(9))
        assertFalse(VisualKeypadModel.neoCustomBase(5))
    }

    @Test fun colourPalettesStayAtTheLegacySizes() {
        assertEquals(5, VisualKeypadModel.neoBasePalette.size)
        assertEquals(3, VisualKeypadModel.flatFacePalette.size)
        assertEquals(3, VisualKeypadModel.flatBasePalette.size)
        // Every quick colour is opaque so the swatch never disappears.
        for (c in VisualKeypadModel.neoBasePalette + VisualKeypadModel.flatFacePalette + VisualKeypadModel.flatBasePalette) {
            assertEquals(0xFF, (c ushr 24) and 0xFF)
        }
    }

    // ---------------------------------------------------------------- icon shape logic

    @Test fun iconShapeCyclesAcrossAllFiveChoices() {
        assertEquals(5, VisualKeypadModel.ICON_SHAPE_COUNT)
        assertEquals(1, VisualKeypadModel.stepIconShape(0, 1))
        assertEquals(4, VisualKeypadModel.stepIconShape(3, 1))
        assertEquals(0, VisualKeypadModel.stepIconShape(4, 1))
        assertEquals(4, VisualKeypadModel.stepIconShape(0, -1))
        assertEquals(0, VisualKeypadModel.stepIconShape(12, 1))
    }

    @Test fun conditionalRowsMatchTheLegacyVisibilityRules() {
        assertTrue(VisualKeypadModel.iconCornerVisible(true, 4))
        assertFalse(VisualKeypadModel.iconCornerVisible(true, 3))
        assertFalse(VisualKeypadModel.iconCornerVisible(false, 4))
        assertTrue(VisualKeypadModel.labelSizeVisible(true))
        assertFalse(VisualKeypadModel.labelSizeVisible(false))
    }

    // ---------------------------------------------------------------- numeric specs

    @Test fun everyOriginalThemeNumericRangeAndDefaultIsPreserved() {
        fun check(spec: VisualKeypadModel.Num, min: Int, max: Int, default: Int, unit: String) {
            assertEquals(spec.name, min, spec.min)
            assertEquals(spec.name, max, spec.max)
            assertEquals(spec.name, default, spec.default)
            assertEquals(spec.name, unit, spec.unit)
            assertEquals(spec.name, 1, spec.step)
        }
        check(VisualKeypadModel.Num.TILE_RADIUS, 0, 240, 0, " dp")
        check(VisualKeypadModel.Num.DIALOG_CORNER, 0, 32, 12, " dp")
        check(VisualKeypadModel.Num.WALL_DIM, 0, 100, 0, "%")
        check(VisualKeypadModel.Num.TILE_ALPHA, 0, 100, 100, "%")
        check(VisualKeypadModel.Num.NEO_SHADOW, 0, 200, 100, "%")
        check(VisualKeypadModel.Num.NEO_GLOSS, 0, 200, 100, "%")
        check(VisualKeypadModel.Num.NEO_OFFSET, 0, 24, 6, " dp")
        check(VisualKeypadModel.Num.NEO_SOFT, 0, 36, 10, " dp")
        check(VisualKeypadModel.Num.NEO_ANGLE, 0, 360, 315, "°")
        check(VisualKeypadModel.Num.NEO_PRESS, 0, 100, 80, "%")
        check(VisualKeypadModel.Num.GLASS_FROST, 0, 100, 53, "%")
        check(VisualKeypadModel.Num.GLASS_BLUR_RADIUS, 0, 64, 18, " dp")
        check(VisualKeypadModel.Num.GLASS_SATURATION, 0, 160, 65, "%")
    }

    @Test fun everyOriginalIconNumericRangeAndDefaultIsPreserved() {
        fun check(spec: VisualKeypadModel.Num, min: Int, max: Int, default: Int, unit: String) {
            assertEquals(spec.name, min, spec.min)
            assertEquals(spec.name, max, spec.max)
            assertEquals(spec.name, default, spec.default)
            assertEquals(spec.name, unit, spec.unit)
        }
        check(VisualKeypadModel.Num.ICON_SCALE, 12, 100, 39, "%")
        check(VisualKeypadModel.Num.ICON_LABEL_SP, 7, 36, 15, " sp")
        check(VisualKeypadModel.Num.ICON_ZOOM, 50, 140, 100, "%")
        check(VisualKeypadModel.Num.ICON_CORNER, 0, 50, 30, "%")
        check(VisualKeypadModel.Num.ICON_SHADOW_INTENSITY, 0, 200, 100, "%")
        check(VisualKeypadModel.Num.ICON_SHADOW_OFFSET, 0, 24, 3, " dp")
        check(VisualKeypadModel.Num.ICON_SHADOW_SOFT, 0, 36, 6, " dp")
        check(VisualKeypadModel.Num.ICON_SHADOW_ANGLE, 0, 360, 315, "°")
    }

    @Test fun numericSpecsCoverEveryVisualKeyOfTheOldSheet() {
        val keys = VisualKeypadModel.Num.entries.map { it.prefKey }.toSet()
        val expected = setOf(
            "visual.radius", "dialog.corner", "visual.wallDim", "visual.alpha",
            "visual.shadow", "visual.gloss", "visual.offset", "visual.soft",
            "visual.angle", "visual.press", "visual.frost", "visual.blurRadius",
            "visual.saturation", "visual.iconScale", "visual.labelSp", "visual.zoom",
            "visual.corner", "visual.iconShadowIntensity", "visual.iconShadowOffset",
            "visual.iconShadowSoft", "visual.iconShadowAngle"
        )
        assertTrue("missing numeric pref keys: ${expected - keys}", keys.containsAll(expected))
        assertEquals("unexpected duplicate pref keys", keys.size, VisualKeypadModel.Num.entries.size)
        // Only dialog.corner lives outside the visual.* namespace.
        assertEquals(1, VisualKeypadModel.Num.entries.count { !it.prefKey.startsWith("visual.") })
        assertEquals("dialog.corner", VisualKeypadModel.Num.DIALOG_CORNER.prefKey)
    }

    @Test fun numericFormatAndClampRoundTrip() {
        assertEquals("0 dp", VisualKeypadModel.Num.TILE_RADIUS.format(0))
        assertEquals("240 dp", VisualKeypadModel.Num.TILE_RADIUS.format(240))
        assertEquals("315°", VisualKeypadModel.Num.NEO_ANGLE.format(315))
        assertEquals("15 sp", VisualKeypadModel.Num.ICON_LABEL_SP.format(15))
        assertEquals(240, VisualKeypadModel.Num.TILE_RADIUS.clamp(999))
        assertEquals(0, VisualKeypadModel.Num.TILE_RADIUS.clamp(-5))
        assertEquals(32, VisualKeypadModel.Num.DIALOG_CORNER.clamp(999))
        // repeatStep respects the configured value bounds and hold acceleration.
        assertEquals(6, VisualKeypadModel.Num.NEO_ANGLE.repeatStep(5, 1, 3))
        assertEquals(351, VisualKeypadModel.Num.NEO_ANGLE.repeatStep(350, 1, 5))
        assertEquals(360, VisualKeypadModel.Num.NEO_ANGLE.repeatStep(350, 1, 15))
    }

    // ---------------------------------------------------------------- tile layouts

    @Test fun tileLayoutsAndTileFieldRangesMatchTheRectTileSpecContract() {
        assertEquals(listOf("2x1", "4x2", "1x2", "2x4"), VisualKeypadModel.tileLayoutKeys)
        assertEquals(zes.grh.ui.launcher.RectTileSpec.SIZES, VisualKeypadModel.tileLayoutKeys)
        val nums = VisualKeypadModel.TileNum.entries.associateBy { it.field }
        assertEquals(15, nums.getValue("iconSize").min)
        assertEquals(120, nums.getValue("iconSize").max)
        assertEquals(0, nums.getValue("iconOpacity").min)
        assertEquals(100, nums.getValue("iconOpacity").max)
        assertEquals(8, nums.getValue("labelSize").min)
        assertEquals(60, nums.getValue("labelSize").max)
        assertEquals(0, nums.getValue("labelOpacity").min)
        assertEquals(100, nums.getValue("labelOpacity").max)
        assertEquals(1, nums.getValue("labelMaxLines").min)
        assertEquals(6, nums.getValue("labelMaxLines").max)
        assertEquals(2, VisualKeypadModel.TileChoice.SHOW_ICON.count)
        assertEquals(2, VisualKeypadModel.TileChoice.SHOW_LABEL.count)
        assertEquals(2, VisualKeypadModel.TileChoice.LABEL_DIRECTION.count)
        assertEquals(3, VisualKeypadModel.TileChoice.LABEL_ALIGN.count)
        assertEquals(5, VisualKeypadModel.TileChoice.LABEL_WEIGHT.count)
        assertEquals(5, VisualKeypadModel.TileChoice.entries.size)
        assertEquals(391, VisualKeypadModel.TileNum.entries.sumOf { it.max + 1 })
    }
}
