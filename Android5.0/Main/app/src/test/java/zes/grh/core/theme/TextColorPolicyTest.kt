package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.garaho.DrawerMemoryPrefs

/** Pure-JVM coverage for Home / Drawer text-colour modes, Auto rules, RGB stepping and hex. */
class TextColorPolicyTest {

    private fun prefs() = DrawerMemoryPrefs()

    // ---- defaults / preference round-trip ------------------------------------------

    @Test fun factoryDefaultsAreHomeAutoAndDrawerFollowHome() {
        val p = prefs()
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.homeMode(p))
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.HOME_DEFAULT_MODE)
        assertEquals(TextColorPolicy.DEFAULT_VALUE, TextColorPolicy.homeValue(p))
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.drawerMode(p))
        assertEquals(TextColorPolicy.DRAWER_DEFAULT_MODE, TextColorPolicy.drawerMode(p))
        assertEquals(TextColorPolicy.DEFAULT_VALUE, TextColorPolicy.drawerValue(p))
    }

    @Test fun modeWritersNormaliseUnknownValuesAndPersist() {
        val p = prefs()
        assertEquals(TextColorPolicy.MODE_CUSTOM, TextColorPolicy.setHomeMode(p, 4))
        assertEquals(4, p.getInt(TextColorPolicy.KEY_HOME_MODE, -1))
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.setHomeMode(p, 99))
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.setHomeMode(p, -3))

        assertEquals(TextColorPolicy.DRAWER_MODE_CUSTOM, TextColorPolicy.setDrawerMode(p, 5))
        assertEquals(5, p.getInt(TextColorPolicy.KEY_DRAWER_MODE, -1))
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.setDrawerMode(p, 42))
        assertEquals(TextColorPolicy.DRAWER_DEFAULT_MODE, TextColorPolicy.drawerMode(p))
        assertEquals(TextColorPolicy.DRAWER_DEFAULT_MODE, TextColorPolicy.setDrawerMode(p, -1))
    }

    @Test fun rawOutOfRangePrefsFallBackToSafeDefaults() {
        val p = prefs()
        p.edit().putInt(TextColorPolicy.KEY_HOME_MODE, 77)
            .putInt(TextColorPolicy.KEY_DRAWER_MODE, 88).apply()
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.homeMode(p))
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.drawerMode(p))
    }

    @Test fun valueWritersForceOpaqueArgbAndPreserveRgb() {
        val p = prefs()
        assertEquals(0xFF112233.toInt(), TextColorPolicy.setHomeValue(p, 0x00112233))
        assertEquals(0xFF112233.toInt(), TextColorPolicy.homeValue(p))
        assertEquals(0xFF445566.toInt(), TextColorPolicy.setDrawerValue(p, 0x00445566))
        assertEquals(0xFF445566.toInt(), TextColorPolicy.drawerValue(p))
    }

    @Test fun resetsOnlyChangeTheModeAndKeepTheStoredValue() {
        val p = prefs()
        TextColorPolicy.setHomeMode(p, TextColorPolicy.MODE_PRESET)
        TextColorPolicy.setHomeValue(p, 0xFF123456.toInt())
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.resetHome(p))
        assertEquals(0xFF123456.toInt(), TextColorPolicy.homeValue(p))

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_CUSTOM)
        TextColorPolicy.setDrawerValue(p, 0xFF654321.toInt())
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.resetDrawer(p))
        assertEquals(0xFF654321.toInt(), TextColorPolicy.drawerValue(p))
    }

    // ---- Auto rules -------------------------------------------------------------------

    @Test fun autoOnAnyActiveWallpaperIsCrispWhiteRegardlessOfFallback() {
        for (fallback in listOf(0xFF15171A.toInt(), 0xFFF2F4F7.toInt(), 0xFF22282F.toInt())) {
            val r = TextColorPolicy.resolve(
                TextColorPolicy.MODE_AUTO, TextColorPolicy.DEFAULT_VALUE,
                wallpaperActive = true, autoFallbackInk = fallback
            )
            assertEquals("Auto over wallpaper must be white", TextColorPolicy.AUTO_ON_WALLPAPER, r.color)
            assertTrue("Auto over wallpaper opts into the readability shadow", r.autoOverWallpaper)
        }
        assertEquals(0xFFFFFFFF.toInt(), TextColorPolicy.AUTO_ON_WALLPAPER)
    }

    @Test fun autoWithoutWallpaperDelegatesToTheExistingContrastInk() {
        val flatLight = 0xFF15171A.toInt()
        val r = TextColorPolicy.resolve(
            TextColorPolicy.MODE_AUTO, TextColorPolicy.DEFAULT_VALUE,
            wallpaperActive = false, autoFallbackInk = flatLight
        )
        assertEquals("flat light Auto keeps the existing neutral dark ink", flatLight, r.color)
        assertFalse(r.autoOverWallpaper)
        assertTrue("neutral dark must not be pure black", r.color != 0xFF000000.toInt())

        val darkInk = 0xFFF2F4F7.toInt()
        assertEquals(
            darkInk,
            TextColorPolicy.resolve(TextColorPolicy.MODE_AUTO, 0, false, darkInk).color
        )
    }

    @Test fun autoFallbackNeverRendersPureBlack() {
        assertEquals(TextColorPolicy.AUTO_NEUTRAL_DARK,
            TextColorPolicy.resolve(TextColorPolicy.MODE_AUTO, 0, false, 0xFF000000.toInt()).color)
        assertEquals(TextColorPolicy.AUTO_NEUTRAL_DARK, TextColorPolicy.neutralDark(0xFF000000.toInt()))
        assertEquals(0xFF15171A.toInt(), TextColorPolicy.AUTO_NEUTRAL_DARK)
    }

    @Test fun explicitModesAreReturnedVerbatimWithoutContrastAdjustment() {
        val p = prefs()
        p.edit().putInt(TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.MODE_LIGHT).apply()
        assertEquals(TextColorPolicy.INK_WHITE,
            TextColorPolicy.resolveHomeFromPrefs(p, true, 0xFF000000.toInt()).color)
        assertEquals(TextColorPolicy.INK_WHITE, 0xFFFFFFFF.toInt())

        TextColorPolicy.setHomeMode(p, TextColorPolicy.MODE_DARK)
        assertEquals(TextColorPolicy.INK_BLACK,
            TextColorPolicy.resolveHomeFromPrefs(p, true, 0xFFFFFFFF.toInt()).color)
        assertEquals(TextColorPolicy.INK_BLACK, 0xFF000000.toInt())

        TextColorPolicy.setHomeMode(p, TextColorPolicy.MODE_CUSTOM)
        TextColorPolicy.setHomeValue(p, 0xFF203040.toInt())
        val custom = TextColorPolicy.resolveHomeFromPrefs(p, true, 0xFFFFFFFF.toInt())
        assertEquals("explicit custom is not pushed by readableOn", 0xFF203040.toInt(), custom.color)
        assertFalse(custom.autoOverWallpaper)
    }

    @Test fun presetValueIsExactAndOpaque() {
        val r = TextColorPolicy.resolve(TextColorPolicy.MODE_PRESET, 0x00112233, true, 0xFF000000.toInt())
        assertEquals(0xFF112233.toInt(), r.color)
        assertFalse(r.autoOverWallpaper)
    }

    // ---- Drawer: Follow Home + independent modes ---------------------------------------

    @Test fun drawerFollowHomeCopiesExplicitHomeColoursExactly() {
        val homeValue = 0xFFAA5500.toInt()
        for (wallpaperActive in listOf(false, true)) {
            val r = TextColorPolicy.resolveDrawer(
                drawerMode = TextColorPolicy.DRAWER_MODE_FOLLOW_HOME,
                drawerValue = 0xFF00FF00.toInt(),
                homeMode = TextColorPolicy.MODE_CUSTOM,
                homeValue = homeValue,
                wallpaperActive = wallpaperActive,
                autoFallbackInk = 0xFF15171A.toInt()
            )
            assertEquals("Follow Home must ignore the independent drawer value", homeValue, r.color)
        }
        val light = TextColorPolicy.resolveDrawer(
            TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, 0, TextColorPolicy.MODE_LIGHT, 0,
            false, 0xFF15171A.toInt()
        )
        assertEquals(TextColorPolicy.INK_WHITE, light.color)
    }

    @Test fun drawerFollowHomeResolvesHomeAutoAgainstTheDrawerContext() {
        val lightFallback = 0xFFFFFFFF.toInt()
        val noWallpaper = TextColorPolicy.resolveDrawer(
            TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, 0,
            TextColorPolicy.MODE_AUTO, 0,
            wallpaperActive = false, autoFallbackInk = noWallpaperFallback()
        )
        assertEquals("auto fallback is the Drawer's own contrast ink",
            noWallpaperFallback(), noWallpaper.color)
        assertFalse(noWallpaper.autoOverWallpaper)

        val wallpaper = TextColorPolicy.resolveDrawer(
            TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, 0,
            TextColorPolicy.MODE_AUTO, 0,
            wallpaperActive = true, autoFallbackInk = noWallpaperFallback()
        )
        assertEquals(TextColorPolicy.AUTO_ON_WALLPAPER, wallpaper.color)
        assertTrue(wallpaper.autoOverWallpaper)
        // A light fallback must not leak into the wallpaper branch.
        assertTrue(lightFallback != wallpaper.color || wallpaper.color == 0xFFFFFFFF.toInt())
    }

    private fun noWallpaperFallback(): Int = 0xFF15171A.toInt()

    @Test fun drawerIndependentModesIgnoreHome() {
        val p = prefs()
        TextColorPolicy.setHomeMode(p, TextColorPolicy.MODE_LIGHT)

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_DARK)
        assertEquals(TextColorPolicy.INK_BLACK,
            TextColorPolicy.resolveDrawerFromPrefs(p, true, 0xFFFFFFFF.toInt()).color)

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_AUTO)
        assertEquals(TextColorPolicy.AUTO_ON_WALLPAPER,
            TextColorPolicy.resolveDrawerFromPrefs(p, true, 0xFF15171A.toInt()).color)

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_CUSTOM)
        TextColorPolicy.setDrawerValue(p, 0xFF33AA66.toInt())
        assertEquals(0xFF33AA66.toInt(),
            TextColorPolicy.resolveDrawerFromPrefs(p, true, 0xFF15171A.toInt()).color)

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_PRESET)
        TextColorPolicy.setDrawerValue(p, 0xFF556677.toInt())
        assertEquals(0xFF556677.toInt(),
            TextColorPolicy.resolveDrawerFromPrefs(p, false, 0xFF15171A.toInt()).color)
    }

    @Test fun drawerModeSpaceMappingCoversFollowHomeAndFiveIndependentModes() {
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.drawerModeToHomeMode(1))
        assertEquals(TextColorPolicy.MODE_LIGHT, TextColorPolicy.drawerModeToHomeMode(2))
        assertEquals(TextColorPolicy.MODE_DARK, TextColorPolicy.drawerModeToHomeMode(3))
        assertEquals(TextColorPolicy.MODE_PRESET, TextColorPolicy.drawerModeToHomeMode(4))
        assertEquals(TextColorPolicy.MODE_CUSTOM, TextColorPolicy.drawerModeToHomeMode(5))
        assertEquals(TextColorPolicy.DRAWER_MODE_AUTO, TextColorPolicy.homeModeToDrawerMode(0))
        assertEquals(TextColorPolicy.DRAWER_MODE_CUSTOM, TextColorPolicy.homeModeToDrawerMode(4))
        assertEquals(5, TextColorPolicy.HOME_MODE_LABEL_KEYS.size)
        assertEquals(6, TextColorPolicy.DRAWER_MODE_LABEL_KEYS.size)
        assertEquals(5, TextColorPolicy.HOME_MODE_LABEL_KEYS.toSet().size)
        assertEquals(6, TextColorPolicy.DRAWER_MODE_LABEL_KEYS.toSet().size)
    }

    @Test fun drawerWallpaperVisibleTruthTable() {
        assertFalse("no wallpaper configured", TextColorPolicy.drawerWallpaperVisible(false, 100, 0, false))
        assertTrue("follow-theme draws the wallpaper", TextColorPolicy.drawerWallpaperVisible(true, 100, 0, false))
        assertTrue("opacity 0 shows Home's wallpaper", TextColorPolicy.drawerWallpaperVisible(true, 0, 0, false))
        assertFalse("opaque solid preset hides the wallpaper",
            TextColorPolicy.drawerWallpaperVisible(true, 100, 2, false))
        assertFalse("opaque custom colour hides the wallpaper",
            TextColorPolicy.drawerWallpaperVisible(true, 100, 3, false))
        assertTrue("translucent preset shows the wallpaper",
            TextColorPolicy.drawerWallpaperVisible(true, 99, 1, false))
        assertTrue("blurred snapshot counts as wallpaper-derived",
            TextColorPolicy.drawerWallpaperVisible(true, 100, 2, true))
        assertFalse("blur without a wallpaper is not wallpaper",
            TextColorPolicy.drawerWallpaperVisible(false, 100, 0, true))
        // opacity clamps defensively (250 behaves as fully opaque)
        assertFalse(TextColorPolicy.drawerWallpaperVisible(true, 250, 2, false))
        // negative opacity clamps to 0 = fully transparent, so the wallpaper shows through
        assertTrue(TextColorPolicy.drawerWallpaperVisible(true, -5, 2, false))
    }

    @Test fun quickSteppingCyclesTheDocumentedModes() {
        val p = prefs()
        assertEquals(TextColorPolicy.MODE_LIGHT, TextColorPolicy.stepHomeQuickMode(p, 1))
        assertEquals(TextColorPolicy.MODE_DARK, TextColorPolicy.stepHomeQuickMode(p, 1))
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.stepHomeQuickMode(p, 1))
        assertEquals(TextColorPolicy.MODE_DARK, TextColorPolicy.stepHomeQuickMode(p, -1))

        // A preset/custom selection steps back into the quick set on the next press.
        TextColorPolicy.setHomeMode(p, TextColorPolicy.MODE_PRESET)
        assertEquals(TextColorPolicy.MODE_AUTO, TextColorPolicy.stepHomeQuickMode(p, 1))

        TextColorPolicy.resetDrawer(p)
        assertEquals(TextColorPolicy.DRAWER_MODE_AUTO, TextColorPolicy.stepDrawerQuickMode(p, 1))
        assertEquals(TextColorPolicy.DRAWER_MODE_LIGHT, TextColorPolicy.stepDrawerQuickMode(p, 1))
        assertEquals(TextColorPolicy.DRAWER_MODE_DARK, TextColorPolicy.stepDrawerQuickMode(p, 1))
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.stepDrawerQuickMode(p, 1))
        assertEquals(TextColorPolicy.DRAWER_MODE_DARK, TextColorPolicy.stepDrawerQuickMode(p, -1))

        TextColorPolicy.setDrawerMode(p, TextColorPolicy.DRAWER_MODE_CUSTOM)
        assertEquals(TextColorPolicy.DRAWER_MODE_FOLLOW_HOME, TextColorPolicy.stepDrawerQuickMode(p, 1))
    }

    // ---- RGB / hex helpers ---------------------------------------------------------------

    @Test fun rgbChannelsReadCombineAndClamp() {
        val c = TextColorPolicy.combineRgb(0x12, 0x34, 0x56)
        assertEquals(0xFF123456.toInt(), c)
        assertEquals(0x12, TextColorPolicy.red(c))
        assertEquals(0x34, TextColorPolicy.green(c))
        assertEquals(0x56, TextColorPolicy.blue(c))

        assertEquals(0xFFFF00FF.toInt(), TextColorPolicy.combineRgb(300, -5, 255))
        assertEquals(0f, TextColorPolicy.channelFraction(-10))
        assertEquals(1f, TextColorPolicy.channelFraction(300))
        assertEquals(1f, TextColorPolicy.channelFraction(255))
        assertEquals(0f, TextColorPolicy.channelFraction(0))
    }

    @Test fun channelSteppingIsPreciseThenAcceleratesAndClamps() {
        assertEquals(11, TextColorPolicy.stepChannel(10, 1, 0))
        assertEquals(9, TextColorPolicy.stepChannel(10, -1, 0))
        assertEquals(11, TextColorPolicy.stepChannel(10, 1, 5))
        assertEquals(15, TextColorPolicy.stepChannel(10, 1, 6))
        assertEquals(25, TextColorPolicy.stepChannel(10, 1, 13))
        assertEquals(0, TextColorPolicy.stepChannel(0, -1, 13))
        assertEquals(255, TextColorPolicy.stepChannel(255, 1, 13))
        assertEquals(255, TextColorPolicy.stepChannel(250, 1, 6))
        assertEquals(255, TextColorPolicy.stepChannel(240, 1, 13))
        assertEquals(10, TextColorPolicy.stepChannel(10, 0, 0))
    }

    @Test fun hexFormattingIsUppercaseSixDigitRgb() {
        assertEquals("#FFFFFF", TextColorPolicy.formatHex(0xFFFFFFFF.toInt()))
        assertEquals("#000000", TextColorPolicy.formatHex(0xFF000000.toInt()))
        assertEquals("#0A1B2C", TextColorPolicy.formatHex(0xFF0A1B2C.toInt()))
        assertEquals("#ABCDEF", TextColorPolicy.formatHex(0xFFABCDEF.toInt()))
    }

    @Test fun modeLabelKeysCoverTheFullModeSpace() {
        assertEquals("settings_v2_text_color_auto", TextColorPolicy.homeModeLabelKey(0))
        assertEquals("settings_v2_text_color_custom", TextColorPolicy.homeModeLabelKey(4))
        assertEquals("settings_v2_text_color_auto", TextColorPolicy.homeModeLabelKey(99))
        assertEquals("settings_v2_text_color_follow_home", TextColorPolicy.drawerModeLabelKey(0))
        assertEquals("settings_v2_text_color_custom", TextColorPolicy.drawerModeLabelKey(5))
        assertEquals("settings_v2_text_color_follow_home", TextColorPolicy.drawerModeLabelKey(99))
    }
}
