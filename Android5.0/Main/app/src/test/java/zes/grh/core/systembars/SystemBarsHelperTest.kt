package zes.grh.core.systembars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.SystemBarsPolicy
import java.io.File

/**
 * Pure policy + source-contract tests for the centralized [SystemBarsHelper].
 *
 * The flag constants are repeated here (instead of touching android.view.View) so the legacy
 * visibility math can be verified on plain JVM without an Android runtime.
 */
class SystemBarsHelperTest {
    private companion object {
        const val HIDE_NAVIGATION = 0x2
        const val FULLSCREEN = 0x4
        const val LIGHT_NAVIGATION_BAR = 0x10
        const val LAYOUT_STABLE = 0x100
        const val LAYOUT_HIDE_NAVIGATION = 0x200
        const val LAYOUT_FULLSCREEN = 0x400
        const val IMMERSIVE_STICKY = 0x1000
        const val LIGHT_STATUS_BAR = 0x2000
        const val LIGHT_MASK = LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR
        const val HIDE_MASK = HIDE_NAVIGATION or FULLSCREEN or IMMERSIVE_STICKY
        const val LAYOUT_MASK = LAYOUT_STABLE or LAYOUT_FULLSCREEN or LAYOUT_HIDE_NAVIGATION
        const val BLACK = 0xFF000000.toInt()
    }

    private fun repoFile(relative: String): File {
        var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (d != null) {
            for (c in listOf(File(d, relative), File(d, "app/$relative"), File(d, "Main/$relative"), File(d, "Main/app/$relative"))) {
                if (c.isFile) return c
            }
            d = d.parentFile
        }
        error("cannot locate $relative")
    }

    private fun src(relativeToMainJava: String): String =
        repoFile("src/main/java/zes/grh/$relativeToMainJava").readText()

    private fun lightEdge(light: Boolean = true, hideStatus: Boolean = false, hideNav: Boolean = false) =
        SystemBarsHelper.edgeToEdgeSpec(
            lightIcons = light,
            statusBarColor = 0,
            navigationBarColor = 0,
            hideStatusBars = hideStatus,
            hideNavigationBars = hideNav
        )

    private fun customPlan(engine: Int, autoHide: Boolean, hideStatusBar: Boolean) =
        SystemBarsPolicy.dialogPlan(engine, autoHide, hideStatusBar)

    // ------------------------------------------------------------ legacy API 23–29 flag math

    @Test fun legacyLightFlagsRespectApiLevelAndPolarity() {
        val light = lightEdge(light = true)
        assertEquals("API 22 has no light-status flag", 0, SystemBarsHelper.legacyFlags(22, light) and LIGHT_MASK)
        val api23 = SystemBarsHelper.legacyFlags(23, light)
        assertEquals(LIGHT_STATUS_BAR, api23 and LIGHT_STATUS_BAR)
        assertEquals("LIGHT_NAVIGATION_BAR is API 26+", 0, api23 and LIGHT_NAVIGATION_BAR)
        val api26 = SystemBarsHelper.legacyFlags(26, light)
        assertEquals(LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR, api26 and LIGHT_MASK)
        // Requested light glyphs (dark icons = false) must clear both flags on every API level.
        assertEquals(0, SystemBarsHelper.legacyFlags(29, lightEdge(light = false)) and LIGHT_MASK)
    }

    @Test fun legacyFlagsAreEdgeToEdgeForHomeAndOnlyHideWhenAsked() {
        val visible = SystemBarsHelper.legacyFlags(29, lightEdge(light = false))
        assertEquals(LAYOUT_STABLE or LAYOUT_FULLSCREEN or LAYOUT_HIDE_NAVIGATION, visible)
        assertEquals("no hide flags when the user leaves both bars visible", 0, visible and HIDE_MASK)

        val hideStatus = SystemBarsHelper.legacyFlags(29, lightEdge(hideStatus = true))
        assertEquals(FULLSCREEN, hideStatus and FULLSCREEN)
        assertTrue(hideStatus and IMMERSIVE_STICKY != 0)
        assertEquals("hiding the top bar never adds a bottom hide flag", 0, hideStatus and HIDE_NAVIGATION)
        assertEquals(LAYOUT_FULLSCREEN, hideStatus and LAYOUT_FULLSCREEN)
        assertEquals(LAYOUT_HIDE_NAVIGATION, hideStatus and LAYOUT_HIDE_NAVIGATION)

        val hideNav = SystemBarsHelper.legacyFlags(29, lightEdge(hideNav = true))
        assertEquals(HIDE_NAVIGATION, hideNav and HIDE_NAVIGATION)
        assertEquals("hiding the bottom bar never adds a top fullscreen flag", 0, hideNav and FULLSCREEN)
        assertTrue(hideNav and IMMERSIVE_STICKY != 0)
    }

    @Test fun unspecifiedPolarityPreservesOnlyExistingLightFlags() {
        // Dialog pre-show chrome (plain AlertDialogs) must not flip the icon appearance it
        // never owned; it only carries the light-bar bits through the visibility rewrite.
        val preserve = SystemBarsHelper.Spec()
        val existing = LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR or FULLSCREEN or HIDE_NAVIGATION or 0x1
        val flags = SystemBarsHelper.legacyFlags(29, preserve, existing)
        assertEquals(LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR, flags and LIGHT_MASK)
        assertEquals("stale hide flags are never carried over", 0, flags and HIDE_MASK)

        val base = SystemBarsHelper.legacyFlags(29, preserve, 0)
        assertEquals(0, base and LIGHT_MASK)
        assertEquals(LAYOUT_MASK, base and LAYOUT_MASK)

        val onlyStatus = SystemBarsHelper.legacyFlags(29, preserve, LIGHT_STATUS_BAR)
        assertEquals(LIGHT_STATUS_BAR, onlyStatus and LIGHT_MASK)
    }

    // ------------------------------------------------------------ dialog plan → spec mapping

    @Test fun appCustomDialogHidesOnlyTheBottomBarWhenAutoHideIsOn() {
        val plan = customPlan(SystemBarsPolicy.ENGINE_APP_CUSTOM, autoHide = true, hideStatusBar = false)
        val spec = SystemBarsHelper.dialogSpec(
            plan, oemNative = false,
            appearance = SystemBarsHelper.DialogAppearance(lightStatusIcons = true, lightNavigationIcons = true)
        )
        assertFalse("top status bar stays visible unless the user hid it", spec.hideStatusBars)
        assertTrue(spec.hideNavigationBars)
        assertFalse(spec.decorFitsSystemWindows)
        assertTrue(spec.legacyHideNavigation)
        assertTrue(spec.legacyLayoutHideNavigation)
        assertFalse(spec.legacyFullscreen)
        assertFalse(spec.legacyLayoutFullscreen)

        val flags = SystemBarsHelper.legacyFlags(29, spec)
        assertEquals(0, flags and FULLSCREEN)
        assertEquals(HIDE_NAVIGATION, flags and HIDE_NAVIGATION)
        assertEquals("hiding only the bottom bar must not add layout-fullscreen", 0, flags and LAYOUT_FULLSCREEN)
        assertEquals(LAYOUT_HIDE_NAVIGATION, flags and LAYOUT_HIDE_NAVIGATION)
        assertEquals(LIGHT_STATUS_BAR or LIGHT_NAVIGATION_BAR, flags and LIGHT_MASK)
    }

    @Test fun oemNativeDialogKeepsBothRealBarsAndFitsContentAboveThem() {
        val plan = customPlan(SystemBarsPolicy.ENGINE_OEM_NATIVE, autoHide = true, hideStatusBar = false)
        val spec = SystemBarsHelper.dialogSpec(
            plan, oemNative = true,
            appearance = SystemBarsHelper.DialogAppearance(lightStatusIcons = true, lightNavigationIcons = true)
        )
        assertFalse(spec.hideStatusBars)
        assertFalse(spec.hideNavigationBars)
        assertTrue(spec.decorFitsSystemWindows)
        assertEquals("OEM native nav bar keeps its black backdrop", BLACK, spec.navigationBarColor)
        val flags = SystemBarsHelper.legacyFlags(29, spec)
        assertEquals("only layout-stable + light flags remain in OEM_NATIVE", LAYOUT_STABLE or LIGHT_MASK, flags)
    }

    @Test fun noDialogHidesTheStatusBarWithoutTheExplicitPreference() {
        for (engine in listOf(SystemBarsPolicy.ENGINE_APP_CUSTOM, SystemBarsPolicy.ENGINE_OEM_NATIVE)) {
            for (autoHide in listOf(false, true)) {
                val plan = customPlan(engine, autoHide, hideStatusBar = false)
                val spec = SystemBarsHelper.dialogSpec(plan, engine == SystemBarsPolicy.ENGINE_OEM_NATIVE)
                assertFalse("engine=$engine autoHide=$autoHide must not hide the top bar", spec.hideStatusBars)
                assertFalse(spec.legacyFullscreen)
                assertEquals(0, SystemBarsHelper.legacyFlags(29, spec) and FULLSCREEN)
            }
        }
        val hidden = SystemBarsHelper.dialogSpec(customPlan(SystemBarsPolicy.ENGINE_APP_CUSTOM, true, true), false)
        assertTrue(hidden.hideStatusBars)
        assertTrue(hidden.legacyFullscreen)
        assertTrue(hidden.legacyLayoutFullscreen)
        assertTrue(hidden.hideNavigationBars)
        val oemHidden = SystemBarsHelper.dialogSpec(customPlan(SystemBarsPolicy.ENGINE_OEM_NATIVE, true, true), true)
        assertTrue(oemHidden.hideStatusBars)
        assertTrue("OEM_NATIVE still fits decor to the remaining system bars", oemHidden.decorFitsSystemWindows)
    }

    @Test fun dialogAppearanceCarriesSeparateStatusAndNavigationPolarityAndColors() {
        val plan = customPlan(SystemBarsPolicy.ENGINE_APP_CUSTOM, autoHide = false, hideStatusBar = false)
        val spec = SystemBarsHelper.dialogSpec(
            plan, oemNative = false,
            appearance = SystemBarsHelper.DialogAppearance(
                lightStatusIcons = true,
                lightNavigationIcons = false,
                statusBarColor = 0xFF1A73E8.toInt(),
                navigationBarColor = 0xFF121212.toInt()
            )
        )
        assertEquals(0xFF1A73E8.toInt(), spec.statusBarColor)
        assertEquals(0xFF121212.toInt(), spec.navigationBarColor)
        assertEquals(true, spec.lightStatusIcons)
        assertEquals(false, spec.lightNavigationIcons)
        val flags = SystemBarsHelper.legacyFlags(29, spec)
        assertEquals(LIGHT_STATUS_BAR, flags and LIGHT_MASK)
        // With auto-hide off both bars stay visible and the dialog fits the system decor.
        assertFalse(spec.hideStatusBars)
        assertFalse(spec.hideNavigationBars)
        assertTrue(spec.decorFitsSystemWindows)
        assertEquals(0, flags and HIDE_MASK)
    }

    @Test fun fullscreenWindowFlagIsOnlyAnExplicitOptIn() {
        val plan = customPlan(SystemBarsPolicy.ENGINE_APP_CUSTOM, autoHide = false, hideStatusBar = false)
        assertNull(SystemBarsHelper.edgeToEdgeSpec(true, 0, 0).windowFullscreenFlag)
        assertNull(SystemBarsHelper.dialogSpec(plan, false).windowFullscreenFlag)
        assertEquals(true, SystemBarsHelper.dialogSpec(plan, false, windowFullscreenFlag = true).windowFullscreenFlag)
        assertEquals(false, SystemBarsHelper.dialogSpec(plan, false, windowFullscreenFlag = false).windowFullscreenFlag)
    }

    // ------------------------------------------------------------ source contracts

    private fun bodyOf(source: String, marker: String): String {
        val start = source.indexOf(marker)
        assertTrue("missing declaration: $marker", start >= 0)
        val brace = source.indexOf('{', start)
        assertTrue("missing body for: $marker", brace >= 0)
        var depth = 0
        var i = brace
        var inString = false
        var inChar = false
        var inLine = false
        var inBlock = false
        while (i < source.length) {
            val c = source[i]
            val n = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inLine -> if (c == '\n') inLine = false
                inBlock -> if (c == '*' && n == '/') { inBlock = false; i++ }
                inString -> when { c == '\\' -> i++; c == '"' -> inString = false }
                inChar -> when { c == '\\' -> i++; c == '\'' -> inChar = false }
                c == '/' && n == '/' -> inLine = true
                c == '/' && n == '*' -> { inBlock = true; i++ }
                c == '"' -> inString = true
                c == '\'' -> inChar = true
                c == '{' -> depth++
                c == '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
            i++
        }
        error("unbalanced body for $marker")
    }

    private val rawBarWriteTokens = listOf(
        "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS",
        "FLAG_TRANSLUCENT_STATUS",
        "FLAG_TRANSLUCENT_NAVIGATION",
        "SYSTEM_UI_FLAG_LIGHT_STATUS_BAR",
        "SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR",
        "SYSTEM_UI_FLAG_FULLSCREEN",
        "SYSTEM_UI_FLAG_HIDE_NAVIGATION",
        "SYSTEM_UI_FLAG_IMMERSIVE_STICKY",
        "SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN",
        "SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION",
        "SYSTEM_UI_FLAG_LAYOUT_STABLE",
        "isAppearanceLightStatusBars",
        "isAppearanceLightNavigationBars",
        "systemUiVisibility",
        "WindowCompat.getInsetsController",
        "FLAG_FULLSCREEN"
    )

    @Test fun helperIsTheSinglePlaceThatWritesOfficialBarFlags() {
        val helperFile = repoFile("src/main/java/zes/grh/core/systembars/SystemBarsHelper.kt")
        val mainJava: File = helperFile.parentFile!!.parentFile!!.parentFile!!.parentFile!!
        val offenders = mutableListOf<String>()
        mainJava.walkTopDown().filter { it.isFile && it.extension == "kt" && it != helperFile }.forEach { f ->
            val code = f.readText()
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("//[^\\n]*"), "")
            for (token in rawBarWriteTokens) {
                if (code.contains(token)) offenders += "${f.name}:$token"
            }
        }
        assertTrue(
            "raw system-bar flag writes must only exist in SystemBarsHelper, found: $offenders",
            offenders.isEmpty()
        )
    }

    @Test fun helperUsesTheRealPlatformApisAndNeverDrawsOrHidesABarOnItsOwn() {
        val helper = src("core/systembars/SystemBarsHelper.kt")
        for (token in listOf(
            "WindowCompat.setDecorFitsSystemWindows",
            "WindowCompat.getInsetsController",
            "isAppearanceLightStatusBars",
            "isAppearanceLightNavigationBars",
            "SYSTEM_UI_FLAG_LIGHT_STATUS_BAR",
            "SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR",
            "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS",
            "FLAG_TRANSLUCENT_STATUS",
            "FLAG_TRANSLUCENT_NAVIGATION",
            "WindowInsetsCompat.Type.statusBars()",
            "WindowInsetsCompat.Type.navigationBars()",
            "BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE",
            "FLAG_FULLSCREEN"
        )) assertTrue("helper must use real system API token: $token", helper.contains(token))
        for (forbidden in listOf("addView(", "Canvas", "drawRect", "PseudoStatusBarView", "setText(", "TODO", "FIXME")) {
            assertFalse("helper must never fabricate/draw a bar: $forbidden", helper.contains(forbidden))
        }
        // The 4 status-bar style / OEM policy is resolved elsewhere; the helper only applies it.
        assertFalse(helper.contains("STATUS_BAR_PSEUDO"))
        assertFalse(helper.contains("STATUS_BAR_CUSTOM"))
        assertFalse(helper.contains("statusBarCustomColor"))
        assertFalse(helper.contains("hasOemLockedWhiteStatusIcons"))
    }

    @Test fun homeDelegatesEveryBarEntryPointToTheHelper() {
        val home = src("ui/launcher/Home.kt")
        val barsBody = bodyOf(home, "fun applyBarsTo(")
        assertTrue(barsBody.contains("SystemBarsHelper.apply("))
        assertTrue(barsBody.contains("SystemBarsHelper.edgeToEdgeSpec("))
        assertTrue(barsBody.contains("SystemBarsHelper.syncVisibility("))

        val lockBody = bodyOf(home, "fun applyLockBars(")
        assertTrue(lockBody.contains("SystemBarsHelper.apply("))
        assertTrue(lockBody.contains("SystemBarsHelper.edgeToEdgeSpec("))
        assertTrue("lock bar toggles stay user-driven", lockBody.contains("\"lockscreen.showStatus\""))
        assertTrue(lockBody.contains("\"lockscreen.showNav\""))

        val dialogBody = bodyOf(home, "private fun applyDialogBars(")
        assertTrue(dialogBody.contains("SystemBarsHelper.applyDialogWindowChrome("))

        for (token in listOf(
            "WindowCompat.getInsetsController", "isAppearanceLightStatusBars", "isAppearanceLightNavigationBars",
            "SYSTEM_UI_FLAG_", "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS", "FLAG_TRANSLUCENT_STATUS",
            "systemUiVisibility", "FLAG_FULLSCREEN"
        )) assertFalse("Home must not hand-write bar flags anymore: $token", home.contains(token))
    }

    @Test fun keypadDialogAndOemBridgeDelegateToTheHelper() {
        val keypad = src("core/keypad/KeypadDialog.kt")
        val chromeBody = bodyOf(keypad, "fun applyChrome(")
        assertTrue(chromeBody.contains("SystemBarsHelper.applyDialogWindowChrome("))
        assertTrue(chromeBody.contains("StatusBarIconPolicy.darkIcons(prefs, lightSurface)"))
        val insetBody = bodyOf(keypad, "private fun applyStatusBarInset(")
        assertTrue(insetBody.contains("SystemBarsHelper.dialogStatusBarTopInsetPx("))
        for (token in listOf(
            "WindowCompat.getInsetsController", "isAppearanceLightStatusBars", "isAppearanceLightNavigationBars",
            "SYSTEM_UI_FLAG_", "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS", "FLAG_TRANSLUCENT_STATUS", "systemUiVisibility",
            "FLAG_FULLSCREEN"
        )) assertFalse("KeypadDialog must not hand-write bar flags anymore: $token", keypad.contains(token))

        val bridge = src("core/keypad/OemSoftkeyBridge.kt")
        assertTrue(bridge.contains("SystemBarsHelper.applyDialogWindowChrome("))
        assertTrue(bridge.contains("SystemBarsHelper.navigationBarHeightPx("))
        assertTrue(bridge.contains("SystemBarsHelper.statusBarHeightPx("))
        for (token in listOf("WindowCompat.getInsetsController", "SYSTEM_UI_FLAG_", "systemUiVisibility", "FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS")) {
            assertFalse("OemSoftkeyBridge must not hand-write bar flags anymore: $token", bridge.contains(token))
        }
    }

    @Test fun independentWindowSitesAlsoUseTheHelper() {
        val black = src("garaho/BlackScreenActivity.kt")
        assertTrue(black.contains("SystemBarsHelper.apply("))
        assertTrue(black.contains("SystemBarsHelper.edgeToEdgeSpec("))
        assertFalse(black.contains("systemUiVisibility"))
        assertFalse(black.contains("SYSTEM_UI_FLAG_"))
        // BlackScreen is the only other Activity; both real windows now share one implementation.
        val helper = src("core/systembars/SystemBarsHelper.kt")
        assertTrue(helper.contains("fun applyDialogWindowChrome("))
    }

    @Test fun fourStatusBarStylesAndKyf42FallbackWiringSurvive() {
        val home = src("ui/launcher/Home.kt")
        for (token in listOf(
            "STATUS_BAR_PSEUDO", "STATUS_BAR_CUSTOM", "statusBarFollowDesktop",
            "OemStatusBarPolicy.homeBarColor(", "StatusBarIconPolicy.statusBarColor(",
            "hasOemLockedWhiteStatusIcons(", "syncStatusBarShadow()", "attachStatusBarShadow()",
            "StatusBarShadowView"
        )) assertTrue("Home lost status-bar style/OEM wiring: $token", home.contains(token))
        assertFalse(home.contains("PseudoStatusBarView"))

        val keypad = src("core/keypad/KeypadDialog.kt")
        for (token in listOf(
            "StatusBarIconPolicy.statusBarColor(", "hasOemLockedWhiteStatusIcons(",
            "syncOemStatusBarOverlays()", "OemStatusBarPolicy.pseudoEnabled(", "OemStatusBarPolicy.shadowEnabled(",
            "OemStatusBarPolicy.nativeShadowNeeded(", "StatusBarShadowView"
        )) assertTrue("KeypadDialog lost status-bar style/OEM wiring: $token", keypad.contains(token))
        assertFalse(keypad.contains("PseudoStatusBarView"))

        // Status bar insets all resolve through the helper's single px source.
        val bridge = src("core/keypad/OemSoftkeyBridge.kt")
        assertTrue(bridge.contains("fun systemStatusBarHeightPx(context: Context): Int = SystemBarsHelper.statusBarHeightPx(context)"))
        assertTrue(bridge.contains("fun systemNavBarHeightPx(context: Context): Int = SystemBarsHelper.navigationBarHeightPx(context)"))
    }

    @Test fun fitInsetsTypesClearsWhenHiddenAndRestoresWhenShownAgain() {
        val statusBit = 1
        val navBit = 2
        val imeBit = 8
        val initial = statusBit or navBit or imeBit

        val bothHidden = SystemBarsHelper.resolveFitInsetsTypes(initial, statusBit, navBit, hideStatusBars = true, hideNavigationBars = true)
        assertEquals(imeBit, bothHidden)

        val statusRestored = SystemBarsHelper.resolveFitInsetsTypes(bothHidden, statusBit, navBit, hideStatusBars = false, hideNavigationBars = true)
        assertEquals(statusBit or imeBit, statusRestored)

        val bothRestored = SystemBarsHelper.resolveFitInsetsTypes(statusRestored, statusBit, navBit, hideStatusBars = false, hideNavigationBars = false)
        assertEquals(initial, bothRestored)
    }

    @Test fun dialogTopInsetSkipsManualPaddingWhenDecorAlreadyFitsSystemWindows() {
        val keypad = src("core/keypad/KeypadDialog.kt")
        val insetBody = bodyOf(keypad, "private fun applyStatusBarInset(")
        assertTrue(insetBody.contains("decorFitsSystemWindows = decorFits"))
        val helper = src("core/systembars/SystemBarsHelper.kt")
        assertTrue(helper.contains("if (statusHidden || oemNative || decorFitsSystemWindows) 0 else statusBarHeightPx(context)"))
    }
}
