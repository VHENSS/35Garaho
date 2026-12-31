package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.garaho.DrawerMemoryPrefs

/** Pure-JVM coverage for the Home/Drawer backdrop tone (scrim polarity + existing wallDim depth). */
class BackdropScrimPolicyTest {

    private fun prefs() = DrawerMemoryPrefs()

    private val lightInk = 0xFFFFFFFF.toInt()
    private val darkInk = 0xFF15171A.toInt()

    @Test fun factoryDefaultIsAutoWithNoExtraPrefs() {
        val p = prefs()
        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.tone(p))
        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.DEFAULT_MODE)
    }

    @Test fun toneWritesAndNextCycleAcrossTheThreeModes() {
        val p = prefs()
        assertEquals(BackdropScrimPolicy.MODE_LIGHTEN, BackdropScrimPolicy.nextTone(p, 1))
        assertEquals(BackdropScrimPolicy.MODE_DARKEN, BackdropScrimPolicy.nextTone(p, 1))
        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.nextTone(p, 1))
        assertEquals(BackdropScrimPolicy.MODE_DARKEN, BackdropScrimPolicy.nextTone(p, -1))
        assertEquals(BackdropScrimPolicy.MODE_LIGHTEN, BackdropScrimPolicy.nextTone(p, -1))
        assertEquals(1, p.getInt(BackdropScrimPolicy.KEY_TONE, -1))

        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.setTone(p, 77))
        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.setTone(p, -4))
        assertEquals(BackdropScrimPolicy.MODE_DARKEN, BackdropScrimPolicy.setTone(p, 2))
        assertEquals(2, BackdropScrimPolicy.tone(p))
    }

    @Test fun outOfRangeStoredToneFallsBackToAuto() {
        val p = prefs()
        p.edit().putInt(BackdropScrimPolicy.KEY_TONE, 99).apply()
        assertEquals(BackdropScrimPolicy.MODE_AUTO, BackdropScrimPolicy.tone(p))
    }

    @Test fun toneAppliesOnlyOverWallpaperOrGlassBlur() {
        assertFalse(BackdropScrimPolicy.applies(false, false))
        assertTrue(BackdropScrimPolicy.applies(true, false))
        assertTrue(BackdropScrimPolicy.applies(false, true))
        assertTrue(BackdropScrimPolicy.applies(true, true))
    }

    @Test fun autoPolarityFollowsTheResolvedTextInk() {
        assertEquals(0x000000, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_AUTO, lightInk))
        assertEquals(0xFFFFFF, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_AUTO, darkInk))
        // Explicit polarities ignore the text ink.
        assertEquals(0xFFFFFF, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_LIGHTEN, lightInk))
        assertEquals(0x000000, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_DARKEN, darkInk))
        // A mid-tone custom ink is light enough to want a dark scrim.
        assertEquals(0x000000, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_AUTO, 0xFFAAAAAA.toInt()))
        assertEquals(0xFFFFFF, BackdropScrimPolicy.tint(BackdropScrimPolicy.MODE_AUTO, 0xFF222222.toInt()))
    }

    @Test fun depthMapsZeroToTransparentAndHundredToFullAlpha() {
        assertEquals(0, BackdropScrimPolicy.alphaForDepth(0))
        assertEquals(127, BackdropScrimPolicy.alphaForDepth(50))
        assertEquals(255, BackdropScrimPolicy.alphaForDepth(100))
        assertEquals(0, BackdropScrimPolicy.alphaForDepth(-20))
        assertEquals(255, BackdropScrimPolicy.alphaForDepth(250))
    }

    @Test fun scrimIsZeroWhenNothingToToneAndDepthZero() {
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 0, lightInk,
            hasWallpaper = false, systemWallpaper = false, glassBlur = false, darkTheme = false))
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_DARKEN, 30, lightInk,
            hasWallpaper = false, systemWallpaper = false, glassBlur = false, darkTheme = true))
    }

    @Test fun explicitDepthPaintsThePolarityAtTheLegacyWallDimAlpha() {
        // depth 20 -> alpha 20*255/100 = 51 = 0x33
        assertEquals(0x33000000, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 20, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
        // depth 30 -> 76 = 0x4C (integer truncation, identical to the old wallDim formula)
        assertEquals(0x4C000000, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_DARKEN, 30, lightInk,
            hasWallpaper = true, systemWallpaper = false, glassBlur = false, darkTheme = false))
        // explicit Lighten wins even with light text and a system wallpaper
        assertEquals(0x33FFFFFF, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_LIGHTEN, 20, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
        // AUTO with dark text lifts with a white scrim on a wallpaper
        assertEquals(0x33FFFFFF, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 20, darkInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
    }

    @Test fun glassBlurWithoutWallpaperAlsoGetsTheManualScrim() {
        assertEquals(0x33000000, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 20, lightInk,
            hasWallpaper = false, systemWallpaper = false, glassBlur = true, darkTheme = false))
        // No blur and no wallpaper -> nothing, even when a depth is configured.
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 20, lightInk,
            hasWallpaper = false, systemWallpaper = false, glassBlur = false, darkTheme = false))
    }

    @Test fun legacyDarkSystemWallpaperFallbackSurvivesAtAutoDepthZeroOnly() {
        assertEquals(BackdropScrimPolicy.LEGACY_DARK_FALLBACK, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 0, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
        // Never for custom wallpapers, light theme, or explicit polarity.
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 0, lightInk,
            hasWallpaper = true, systemWallpaper = false, glassBlur = false, darkTheme = true))
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 0, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = false))
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_LIGHTEN, 0, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
        assertEquals(0, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_DARKEN, 0, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
        // A manual depth (not zero) paints the modern, polarity-aware scrim instead.
        assertEquals(0x33000000, BackdropScrimPolicy.scrim(
            BackdropScrimPolicy.MODE_AUTO, 20, lightInk,
            hasWallpaper = true, systemWallpaper = true, glassBlur = false, darkTheme = true))
    }

    @Test fun labelKeysAreThreeAndStable() {
        assertEquals(3, BackdropScrimPolicy.MODE_LABEL_KEYS.size)
        assertEquals(3, BackdropScrimPolicy.MODE_LABEL_KEYS.toSet().size)
        assertEquals("settings_v2_backdrop_tone_auto", BackdropScrimPolicy.modeLabelKey(0))
        assertEquals("settings_v2_backdrop_tone_light", BackdropScrimPolicy.modeLabelKey(1))
        assertEquals("settings_v2_backdrop_tone_dark", BackdropScrimPolicy.modeLabelKey(2))
        assertEquals("settings_v2_backdrop_tone_auto", BackdropScrimPolicy.modeLabelKey(99))
    }
}
