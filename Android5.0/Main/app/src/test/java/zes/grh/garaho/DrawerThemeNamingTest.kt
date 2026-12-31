package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.R
import zes.grh.core.theme.ThemePolicy
import java.io.File

/**
 * Pure-JVM contract for the App Drawer material policy and the 14-language
 * Neumorphism / Glass naming. No Android runtime is required.
 */
class DrawerThemeNamingTest {

    private val expectedNeo = linkedMapOf(
        "values" to "Neumorphism",
        "values-zh-rCN" to "新拟态",
        "values-zh-rTW" to "新擬態",
        "values-zh-rHK" to "新擬態",
        "values-zh-rMO" to "新擬態",
        "values-ja" to "ニューモーフィズム",
        "values-ko" to "뉴모피즘",
        "values-de" to "Neumorphismus",
        "values-es" to "Neomorfismo",
        "values-fr" to "Neumorphisme",
        "values-ru" to "Неоморфизм",
        "values-vi" to "Neumorphism",
        "values-mn" to "Неоморфизм",
        "values-ug" to "نېئومورفىزم"
    )

    private val expectedGlass = linkedMapOf(
        "values" to "Glass",
        "values-zh-rCN" to "玻璃拟态",
        "values-zh-rTW" to "玻璃擬態",
        "values-zh-rHK" to "玻璃擬態",
        "values-zh-rMO" to "玻璃擬態",
        "values-ja" to "グラス",
        "values-ko" to "글래스모피즘",
        "values-de" to "Glasmorphismus",
        "values-es" to "Glassmorfismo",
        "values-fr" to "Glassmorphisme",
        "values-ru" to "Глассморфизм",
        "values-vi" to "Glassmorphism",
        "values-mn" to "Глассморфизм",
        "values-ug" to "گىلاسمورفىزم"
    )

    private val drawerLabels = listOf(
        "drawer_anim_section", "drawer_open_anim", "drawer_open_anim_hint",
        "drawer_close_anim", "drawer_close_anim_hint", "drawer_anim_all_off",
        "drawer_hide_hint"
    )

    @Test fun materialIndicesAreFrozenAtZeroFlatOneNeumorphismTwoGlassThreeDynamic() {
        assertEquals(listOf(0, 1, 2, 4), ThemePolicy.orderedThemes)
        assertEquals(0, ThemePolicy.FLAT)
        assertEquals(1, ThemePolicy.NEUMORPHISM)
        assertEquals(2, ThemePolicy.GLASS)
        assertEquals(R.string.v_flat, ThemePolicy.labelResFor(0))
        assertEquals(R.string.v_neo, ThemePolicy.labelResFor(1))
        assertEquals(R.string.v_glass, ThemePolicy.labelResFor(2))
        assertEquals(4, ThemePolicy.MODERN)
        assertEquals(R.string.v_modern, ThemePolicy.labelResFor(4))
        assertFalse("MODERN must not alias Flat", ThemePolicy.isFlat(ThemePolicy.MODERN))
        assertFalse("Dynamic color is removed from the choice list", ThemePolicy.orderedThemes.contains(3))
    }

    @Test fun onlyNeumorphismUsesReliefAndGlassNeverStacksIt() {
        assertTrue(ThemePolicy.usesRelief(ThemePolicy.NEUMORPHISM))
        assertFalse(ThemePolicy.usesRelief(ThemePolicy.FLAT))
        assertFalse(ThemePolicy.usesRelief(ThemePolicy.GLASS))
        assertFalse(ThemePolicy.usesRelief(3))
        assertFalse(ThemePolicy.usesRelief(4))
        assertFalse(ThemePolicy.usesRelief(ThemePolicy.MODERN))

        assertTrue(ThemePolicy.usesGlass(ThemePolicy.GLASS))
        assertFalse(ThemePolicy.usesGlass(ThemePolicy.NEUMORPHISM))
        assertFalse(ThemePolicy.usesGlass(ThemePolicy.FLAT))
        assertFalse(ThemePolicy.usesGlass(3))

        assertTrue(ThemePolicy.isFlat(ThemePolicy.FLAT))
        assertFalse(ThemePolicy.isFlat(ThemePolicy.NEUMORPHISM))
        assertFalse(ThemePolicy.isFlat(ThemePolicy.GLASS))
        assertTrue("legacy Dynamic theme 3 falls back to Flat", ThemePolicy.isFlat(3))
    }

    @Test fun legacyDynamicThemeThreeAndStaleThemeFourFallBackToFlat() {
        assertEquals("removed Dynamic color falls back to Flat", 0, ThemePolicy.normalizeTheme(3))
        assertEquals("new Modern theme 4 is valid", ThemePolicy.MODERN, ThemePolicy.normalizeTheme(4))
        assertEquals(0, ThemePolicy.normalizeTheme(-3))
        assertEquals(0, ThemePolicy.normalizeTheme(99))
        assertEquals(2, ThemePolicy.normalizeTheme(2))
        assertEquals(0, ThemePolicy.materialFor(3).index)
        assertEquals(ThemePolicy.MODERN, ThemePolicy.materialFor(4).index)
        assertEquals("legacy 3 resolves to the Flat label", R.string.v_flat, ThemePolicy.labelResFor(3))
        assertEquals("new theme 4 resolves to the Modern label", R.string.v_modern, ThemePolicy.labelResFor(4))
    }

    @Test fun allFourteenLocalesNameNeumorphismAccurately() {
        val actualDirs = resDir().listFiles().orEmpty()
            .filter { it.isDirectory && File(it, "visual.xml").isFile }
            .map { it.name }
            .toSet()
        assertEquals("14 visual.xml locales", expectedNeo.keys, actualDirs)
        assertEquals(14, expectedNeo.size)
        for ((dir, expected) in expectedNeo) {
            val strings = readStrings(File(resDir(), "$dir/visual.xml"))
            assertEquals("$dir v_neo", expected, strings["v_neo"])
            assertNotEquals("$dir must not keep the old Relief name", "Relief", strings["v_neo"])
            assertNotEquals("$dir must not keep the old ja Relief name", "立体感", strings["v_neo"])
        }
        assertEquals("Neumorphism", readStrings(File(resDir(), "values/visual.xml"))["v_neo"])
        assertEquals("ニューモーフィズム", readStrings(File(resDir(), "values-ja/visual.xml"))["v_neo"])
    }

    @Test fun allFourteenLocalesNameGlassAccurately() {
        for ((dir, expected) in expectedGlass) {
            val strings = readStrings(File(resDir(), "$dir/visual.xml"))
            assertEquals("$dir v_glass", expected, strings["v_glass"])
            assertNotEquals("$dir must not keep the old glass word as a theme name", "ガラス", strings["v_glass"])
        }
        assertEquals("Glass", readStrings(File(resDir(), "values/visual.xml"))["v_glass"])
        assertEquals("グラス", readStrings(File(resDir(), "values-ja/visual.xml"))["v_glass"])
    }

    @Test fun allFourteenLocalesShareTheSameVisualKeySet() {
        val baseline = readStrings(File(resDir(), "values/visual.xml")).keys
        // 81 minus the 27 retired touch Appearance panel strings removed in the unused-resource cleanup.
        assertEquals(54, baseline.size)
        for (dir in expectedNeo.keys) {
            assertEquals("$dir key set", baseline, readStrings(File(resDir(), "$dir/visual.xml")).keys)
        }
    }

    @Test fun allFourteenLocalesProvideTheNewDrawerAnimationLabels() {
        val baseline = readStrings(File(resDir(), "values/garaho_drawer.xml"))
        assertEquals(drawerLabels.toSet(), baseline.keys)
        for (dir in expectedNeo.keys) {
            val file = File(resDir(), "$dir/garaho_drawer.xml")
            assertTrue("missing $file", file.isFile)
            val strings = readStrings(file)
            assertEquals("$dir drawer label key set", drawerLabels.toSet(), strings.keys)
            for (key in drawerLabels) {
                assertTrue("$dir/$key must not be empty", strings.getValue(key).isNotBlank())
            }
            // The all-off label is a short status pill, not a sentence.
            val off = strings.getValue("drawer_anim_all_off")
            assertFalse("$dir all-off label must be short", off.endsWith(".") || off.endsWith("。"))
            assertTrue("$dir all-off label too long: $off", off.length <= 32)
        }
    }

    @Test fun drawerSourceReadsLiveVisualsAndContainsNoConstructionTimeColourCopy() {
        val src = File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()
        assertFalse(src.contains("private val surface = home.visuals.surface"))
        assertFalse(src.contains("private val ink = home.ink"))
        assertFalse(src.contains("private val accent = home.accent"))
        assertTrue(src.contains("private val surface: Int get() = home.visuals.surface"))
        assertTrue(src.contains("private val ink: Int get() = home.ink"))
        assertTrue(src.contains("private val accent: Int get() = home.accent"))
        assertTrue("drawer must draw live material tiles", src.contains("home.visuals.tile("))
        assertTrue("drawer must draw the live backdrop", src.contains("home.visuals.background("))
        assertTrue("drawer must re-read visuals on sync", src.contains("fun syncTheme()"))
    }

    @Test fun glassTilePathIsSeparateFromTheNeumorphicReliefFamily() {
        val src = File(mainJavaDir(), "zes/grh/core/theme/Visuals.kt").readText()
        assertTrue("neumorphic relief must explicitly exclude Modern", src.contains("if (!m.flat && !m.glass && !m.modern)"))
        assertTrue("glass rims must be stored separately", src.contains("private var glassRims"))
        assertTrue("glass path must only use glass rims", src.contains("for (rim in glassRims)"))
        assertFalse("old relief branch that also ran for glass must be gone", src.contains("if (!m.flat) {\n            for (asset in reliefs)"))
    }

    @Test fun gridBadgeStaysButListModeDrawsNoBadgesOrHints() {
        val src = File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()
        val gridStart = src.indexOf("private fun drawGrid(c: Canvas)")
        val gridBody = src.substring(gridStart)
        val iconCall = gridBody.indexOf("c.drawBitmap(bmp, null, iconRect, null)")
        val badgeCall = gridBody.indexOf("drawShortcutBadge(c, badge, badgeRect, focused)")
        assertTrue("grid icon draw must exist", iconCall > 0)
        assertTrue("grid badge must exist", badgeCall > 0)
        assertTrue("grid badge must be drawn after the icon (Z-order)", badgeCall > iconCall)
        assertTrue("grid badge must be gated by the shortcut toggle",
            gridBody.lastIndexOf("if (showShortcutIndicators)", badgeCall) > iconCall)

        val listStart = src.indexOf("private fun drawList(c: Canvas)")
        assertTrue("drawList must exist before drawGrid", listStart > 0 && listStart < gridStart)
        val listBody = src.substring(listStart, gridStart)
        assertTrue("list icon draw must still exist", listBody.contains("c.drawBitmap(bmp, null, iconRect, null)"))
        assertFalse("list mode must draw no shortcut badges", listBody.contains("drawShortcutBadge"))
        assertFalse("list mode must reserve no badge geometry", listBody.contains("badgeRect"))
        assertFalse("list mode must not render group labels", listBody.contains("e.group"))
        assertFalse("list mode must not read the grid badge toggle", listBody.contains("showShortcutIndicators"))
        assertFalse("list mode must not mention any badge", listBody.contains("badge", ignoreCase = true))
        assertFalse("list mode must not mention any hint", listBody.contains("hint", ignoreCase = true))
        assertFalse("list mode has no numeric-search hint text", src.contains("速搜"))
        assertFalse("list mode has no numeric-search state", src.contains("searchDigits"))
        assertFalse("list mode has no T9 search language switch", src.contains("EN T9") || src.contains("KANA10"))
        assertTrue("list mode key ignore policy is wired", src.contains("DrawerKeyPolicy.listIgnores(key)"))
        assertTrue("grid numeric launch policy is wired", src.contains("DrawerKeyPolicy.gridLaunchIndex("))
    }

    @Test fun drawerSynchronizesFocusFrameWithHomeAndKeepsHeaderHidePolicies() {
        val src = File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()
        assertTrue("drawer must share FocusFrameRenderer with Home Board", src.contains("FocusFrameRenderer()"))
        assertTrue("drawer must draw focus using shared FocusFrameRenderer.draw", src.contains("focusFrameRenderer.draw("))
        assertTrue("drawer must resolve focused ink via FocusFrameRenderer.focusedTextColor",
            src.contains("FocusFrameRenderer.focusedTextColor("))
        assertTrue("header is GONE when hiding top hint", src.contains("DrawerChromePolicy.headerVisible("))
        assertTrue("search safeguard is independent of header", src.contains("DrawerChromePolicy.searchBannerVisible("))
        assertTrue("no hard-coded white focus label remains", !src.contains("if (focused) Color.WHITE else ink"))
    }

    @Test fun drawerBackdropIsOpaqueForStandardModeSystemWallpaper() {
        val src = File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()
        val visuals = File(mainJavaDir(), "zes/grh/core/theme/Visuals.kt").readText()
        assertTrue("Visuals must expose an opaque backdrop base", visuals.contains("val backdropBase: Int get()"))
        assertTrue("drawer backdrop starts with the opaque material base", src.contains("val followTheme = home.visuals.backdropBase"))
        assertTrue("drawer still layers Visuals.background() (wallpaper/tint/wallDim) with its resolved ink",
            src.contains("home.visuals.background(c, labelInk)"))
        assertFalse("0% Home tile bgOpacity must not be forwarded to drawer tiles", src.contains("effectiveBgOpacity"))
        assertTrue("drawer tiles use the theme surface + resolved drawer corner, not Home's 0% alpha override",
            src.contains("home.visuals.tile(c, cellRect, false, cornerRadiusPx = cornerPx)"))
        assertTrue("drawer header/search plates use the theme surface + resolved drawer corner",
            src.contains("home.visuals.tile(canvas, plate, false, cornerRadiusPx = cornerPx)"))
    }

    @Test fun drawerBackdropUsesSharedStackBlurCacheAndKeepsControls() {
        val src = File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()
        val cache = File(mainJavaDir(), "zes/grh/core/theme/BackdropBlurCache.kt").readText()
        assertFalse("legacy pre-drawer Home snapshot is gone", src.contains("captureHomeSnapshot"))
        assertFalse("drawer no longer runs its own FastBlur", src.contains("FastBlur.apply("))
        assertTrue("drawer resolves through the shared StackBlur cache",
            src.contains("BackdropBlurCache.resolveForDrawer("))
        assertTrue("shared blur pipeline is the only StackBlur entry point",
            cache.contains("BackdropGeometry.downsampleSize(") && cache.contains("StackBlur.blur("))
        assertTrue("drawer radius maps onto the shared 0..100% scale",
            src.contains("DrawerBackdropPolicy.blurPercentForRadius("))
        assertTrue("low-spec bypasses blur via DrawerBackdropPolicy.blurActive", src.contains("DrawerBackdropPolicy.blurActive("))
        assertTrue("cache-owned blur reference is dropped on detach", src.contains("clearBlurredBackdrop()"))
        assertFalse("drawer never recycles a cache-owned bitmap", src.contains("blurredBackdrop?.takeUnless { it.isRecycled }?.recycle()"))
        assertTrue("opacity applied to the backdrop", src.contains("DrawerBackdropPolicy.alphaFor("))
        assertTrue("colour modes resolved", src.contains("DrawerBackdropPolicy.colorFor("))
        assertTrue("blur + tint keeps both visible at opacity 100", src.contains("DrawerBackdropPolicy.BLUR_TINT_ALPHA"))
        assertTrue("contrast ink derived from final background", src.contains("DrawerBackdropPolicy.foregroundInk("))
        assertTrue("foreground background estimate accounts for tile alpha", src.contains("DrawerBackdropPolicy.textBackground("))
        assertTrue("opacity 0 makes the backdrop transparent", src.contains("if (opacity <= 0) return"))
    }

    // ---------- Small filesystem helpers (unit tests run from the app module) ----------

    private fun appRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res").isDirectory) return dir
            if (File(dir, "app/src/main/res").isDirectory) return File(dir, "app")
            dir = dir.parentFile
        }
        error("Cannot locate Main/app from ${System.getProperty("user.dir")}")
    }

    private fun resDir(): File = File(appRoot(), "src/main/res")
    private fun mainJavaDir(): File = File(appRoot(), "src/main/java")

    private fun readStrings(file: File): Map<String, String> {
        val text = file.readText()
        val re = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        return re.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
    }
}
