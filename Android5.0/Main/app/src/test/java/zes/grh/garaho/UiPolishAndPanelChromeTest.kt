package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** UI chrome, auto-contrast ink, backdrop polarity, and panel-motion contracts. */
class UiPolishAndPanelChromeTest {
    private fun read(path: String) = File(path).readText()

    @Test fun homeAutoTextFollowsBrightWallpaperAndScrim() {
        val v = read("src/main/java/zes/grh/core/theme/Visuals.kt")
        assertTrue(v.contains("if (material.homeTextMode == TextColorPolicy.MODE_AUTO) resolveAutoTextInk()"))
        assertTrue(v.contains("LockScreenInkPolicy.chooseInk(bg, 0)"))
        assertTrue(v.contains("backgroundScrimForInk(candidate)"))
        assertTrue(v.contains("autoTextShadowCache = m.homeTextAutoShadow"))
        assertTrue(v.contains("ColorUtils.calculateLuminance(ink) >= 0.4"))
        assertTrue("opaque Flat tiles keep their tile ink instead of sampling behind them",
            v.contains("val flatOpaque = m.theme == ThemePolicy.FLAT &&") &&
                v.contains("prefs.getInt(\"visual.alpha\", 100) >= 100 && flatTilesAreOpaque()"))
        assertTrue("per-tile opacity state participates in auto cache key",
            v.contains("autoInkCacheFlatOpaque == flatOpaque"))
        assertTrue("status-bar AUTO uses wallpaper polarity for Flat opaque tiles",
            v.contains("homeSurfaceIsLight: Boolean get() {") &&
                v.contains("val statusInk = LockScreenInkPolicy.chooseInk(bg, 0)"))
        assertTrue("tile opacity JSON is parsed (explicit 100 stays opaque)",
            v.contains("private fun anyOpacityBelow100") &&
                v.contains("private fun anyTileBgOpacityBelow100"))
        assertTrue("Glass face ink, not raw wallpaper sampling", v.contains("if (m.glass) {"))
        assertTrue("lightGrey Glass uses light ink", v.contains("if (!m.dark && !m.lightGrey) 0xFF22282F.toInt() else m.ink"))
        assertTrue("system-wallpaper change invalidates auto ink cache",
            v.contains("ModernWallpaperTone.invalidate()\n        autoInkCacheValid = false"))
    }

    @Test fun trueImmersiveSuppressesAppShadowWhileShadowStylePreservesIt() {
        val h = read("src/main/java/zes/grh/ui/launcher/Home.kt")
        val shadowFn = h.substringAfter("internal fun syncStatusBarShadow()").substringBefore("fun applyBarsTo(")
        assertTrue("Home status-bar shadow delegates to OemStatusBarPolicy.homeShadowActive",
            shadowFn.contains("OemStatusBarPolicy.homeShadowActive(") &&
                shadowFn.contains("if(need) { shadow.setActive(true)"))
        assertTrue("LockScreen shadow delegates to OemStatusBarPolicy.lockShadowActive",
            h.contains("OemStatusBarPolicy.lockShadowActive("))
        val policy = read("src/main/java/zes/grh/garaho/OemStatusBarFallback.kt")
        assertTrue("True Immersive returns false from homeShadowActive and lockShadowActive",
            policy.contains("if (style == SettingsModel.STATUS_BAR_IMMERSIVE) return false"))
    }

    @Test fun lockScreenHidesHomeSoftkeysAndRestoresOnUnlock() {
        val c = read("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt")
        assertTrue(c.contains("if (home.isLockShowing()) {\n            softkeyBar.visibility = View.GONE\n            return\n        }"))
        val h = read("src/main/java/zes/grh/ui/launcher/Home.kt")
        assertTrue(h.contains("applyLockBars()\n        garaho.syncSoftkeys()\n        lock.requestApplyInsets()"))
        assertTrue(h.contains("bars()\n        garaho.syncSoftkeys()\n        if(!started) motion.playUnlockEntrance"))
    }

    @Test fun german20spCanBreakAfterHyphenAndUiAreaLabelFits() {
        val s = read("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        assertTrue(s.contains("item.title.replace(\"-\", \"-\\u200B\")"))
        assertTrue(s.contains("breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY"))
        val de = read("src/main/res/values-de/garaho_settings_v2.xml")
        assertTrue(de.contains("<string name=\"settings_v2_ui_backdrop_mode\">UI-Fläche</string>"))
    }

    @Test fun simplifiedChineseDesktopCenterSoftkeyIsGongNengBiao() {
        val zh = read("src/main/res/values-zh-rCN/garaho_ui_strings.xml")
        assertTrue(zh.contains("<string name=\"gui_s_003\">功能表</string>"))
        assertTrue(zh.contains("<string name=\"gui_s_277\">控制中心</string>"))
        assertTrue(zh.contains("<string name=\"gui_s_263\">锁屏样式</string>"))
    }

    @Test fun dialogsUseWashOnlyFocusAndConciseChrome() {
        val md = read("src/main/java/zes/grh/garaho/Md2SelectionControls.kt")
        assertTrue(md.contains("Md2FocusBarDrawable(washColor, accent, 0, 0, 0)"))
        val df = read("src/main/java/zes/grh/core/theme/DialogFocus.kt")
        assertTrue("all DialogFocus rows are wash-only by default", df.contains("showBar: Boolean = false"))
        val motion = read("src/main/java/zes/grh/core/anim/MotionDialog.kt")
        assertFalse("motion editor no longer paints its own accent rail", motion.contains("setBackgroundColor(if (focused) accent else Color.TRANSPARENT)"))
        val lock = read("src/main/java/zes/grh/garaho/KeypadLockScreenEditor.kt")
        assertTrue(lock.contains("showBar = false"))
        assertFalse(lock.contains("R.string.garaho_motion_hint"))
        val settings = read("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        assertFalse(settings.contains("note = s(\"settings_v2_theme_style_note\")"))
        assertFalse(settings.contains("note = s(\"settings_v2_backdrop_tone_note\")"))
        assertTrue("wall blur keeps its only conditional note", settings.contains("note = s(\"settings_v2_theme_wall_blur_note\")"))
        assertTrue("20sp titles may use 3 lines", settings.contains("maxLines = 3"))
        val model = read("src/main/java/zes/grh/garaho/LockScreenEditorModel.kt")
        assertFalse(model.contains("add(Row(\"reset_all\""))
        val picker = read("src/main/java/zes/grh/garaho/OptionPickerPopup.kt")
        assertTrue(picker.contains("indicatorViews[i].visibility = View.GONE"))
        val menu = read("src/main/java/zes/grh/garaho/ContextMenuDialog.kt")
        assertTrue(menu.contains("indicator.visibility = View.GONE"))
    }

    // ── Follow-aware colors, explicit backdrop mode options, and panel motion ──────

    @Test fun appPolarityChoiceOverridesFollowHomeBackdropImmediately() {
        val s = read("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        assertTrue("app polarity row switches Follow-Home to Follow-App in the same press",
            s.contains("val ensureAppPolarityVisible: () -> Unit = {") &&
                s.contains("zes.grh.core.theme.InternalBackdropPolicy.setMode(") &&
                s.contains("prefs, zes.grh.core.theme.InternalBackdropPolicy.MODE_SOLID") &&
                s.contains("zes.grh.core.theme.BackdropBlurCache.invalidate()") &&
                s.contains("pendingRestoreId = \"app_theme_dark\""))
        assertTrue("all three app-polarity input paths apply the switch",
            s.contains("onStep = { dir ->\n                    SettingsModel.nextAppDarkMode(prefs, dir)\n                    ensureAppPolarityVisible()") &&
                s.contains("SettingsModel.nextAppDarkMode(prefs, 1)\n                    ensureAppPolarityVisible()") &&
                s.contains("SettingsModel.setAppDarkMode(prefs, i)\n                    ensureAppPolarityVisible()"))
        assertTrue("Follow mode shows its active source instead of a misleading inert value",
            s.contains("if (zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs))\n                        s(\"settings_v2_backdrop_mode_follow_home\")"))
    }

    @Test fun backdropModeOptionsClarifyFollowAppVsFollowHomeInAllLocales() {
        val expected = mapOf(
            "values" to ("Follow app light/dark" to "Follow Home"),
            "values-zh-rCN" to ("跟随应用内明暗" to "跟随桌面背景"),
            "values-zh-rTW" to ("跟隨應用內明暗" to "跟隨桌面背景"),
            "values-zh-rHK" to ("跟隨應用內明暗" to "跟隨桌面背景"),
            "values-zh-rMO" to ("跟隨應用內明暗" to "跟隨桌面背景"),
            "values-ja" to ("アプリ内の明暗に連動" to "ホーム背景に連動"),
            "values-ko" to ("앱 밝기 연동" to "홈 배경 따라가기"),
            "values-de" to ("App-Helligkeit folgen" to "Startseite folgen"),
            "values-es" to ("Seguir claridad de la app" to "Seguir inicio"),
            "values-fr" to ("Suivre la clarté de l’app" to "Suivre l’accueil"),
            "values-ru" to ("По яркости приложения" to "Как на рабочем столе"),
            "values-vi" to ("Theo độ sáng ứng dụng" to "Theo màn hình chính"),
            "values-mn" to ("Аппын гэрлийг дагах" to "Нүүр дэвсгэр дагах"),
            "values-ug" to ("ئەپ يورۇقلۇقىغا ئەگىشىش" to "ئۈستەليۈزىگە ئەگىشىش")
        )
        for ((dir, pair) in expected) {
            val xml = read("src/main/res/$dir/garaho_settings_v2.xml")
            assertTrue("$dir solid label", xml.contains("<string name=\"settings_v2_backdrop_mode_solid\">${pair.first}</string>"))
            assertTrue("$dir follow label", xml.contains("<string name=\"settings_v2_backdrop_mode_follow_home\">${pair.second}</string>"))
        }
    }

    @Test fun searchMirrorsDrawerBackdropInFollowModeAndMenusOptIntoPanelMotion() {
        val drawer = read("src/main/java/zes/grh/garaho/GarahoDrawerView.kt")
        val search = read("src/main/java/zes/grh/garaho/DrawerSearchScreen.kt")
        val keypad = read("src/main/java/zes/grh/core/keypad/KeypadDialog.kt")
        val coordinator = read("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt")
        assertTrue("drawer renders its own backdrop at the search viewport",
            drawer.contains("internal fun drawSearchBackdrop(c: Canvas, viewW: Int, viewH: Int)") &&
                drawer.contains("private fun drawDrawerBackdrop(c: Canvas, viewW: Int, viewH: Int)") &&
                drawer.contains("internal fun canMirrorBackdropForSearch()"))
        assertTrue("search receives the drawer backdrop + ink only when it can mirror 1:1",
            drawer.contains("drawerBackdrop = if (mirrorBackdrop) DrawerBackdropDrawable(this) else null") &&
                drawer.contains("drawerInk = if (mirrorBackdrop) searchBackdropInk() else null") &&
                search.contains("customFollowBackdrop = if (followBackdrop) drawerBackdrop else null"))
        assertTrue("KeypadDialog supports a follow-backdrop override without breaking the unified path",
            keypad.contains("var customFollowBackdrop: Drawable? = null") &&
                keypad.contains("customFollowBackdrop?.let { custom ->") &&
                keypad.contains("root.background = custom"))
        assertTrue("search and Home menus use the shared panel motion, while Language stays instant",
            search.contains("PanelMotion.apply(this, home.p)") &&
                coordinator.contains("openAppContextMenu(app, fromDrawer = true") &&
                coordinator.contains("animatePanel = true") &&
                read("src/main/java/zes/grh/garaho/ContextMenuDialog.kt")
                    .contains("if (animatePanel) PanelMotion.apply(dialog, prefs) else PanelMotion.applyInstant(dialog)"))
    }

    @Test fun homeMenusDrawBackdropEdgeToEdgeInFollowMode() {
        val menu = read("src/main/java/zes/grh/garaho/ContextMenuDialog.kt")
        assertTrue("Follow mode resolves unified backdrop tokens instead of the opaque surface",
            menu.contains("private val followBackdrop: Boolean = InternalBackdropPolicy.isFollowHome(prefs)") &&
                menu.contains("private val effectSurface = if (followBackdrop) uiTokens.surface else surfaceColor") &&
                menu.contains("private val effectInk = if (followBackdrop) uiTokens.ink else inkColor") &&
                menu.contains("private val effectAccent = if (followBackdrop) uiTokens.accent else accentColor"))
        assertTrue("root + header (and confirm page) are transparent over the shared backdrop in Follow mode",
            menu.contains("setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)"))
        assertFalse("no opaque surface strip remains on menu root/header/confirm",
            menu.contains("setBackgroundColor(surfaceColor)"))
        assertTrue("softkeys and window use the effective Follow tokens",
            menu.contains("applyTheme(effectSurface, effectInk, effectAccent)") &&
                menu.contains("configureFullscreenWindow(effectSurface)"))
    }

    @Test fun homeAppLabelsAreSmallerAndShrinkToFitLongNames() {
        val home = read("src/main/java/zes/grh/ui/launcher/Home.kt")
        val policy = read("src/main/java/zes/grh/ui/launcher/HomeLabelPolicy.kt")
        assertTrue("Home label base size goes through the policy",
            home.contains("HomeLabelPolicy.baseTextSize(u,visuals.labelSp,resources.displayMetrics.scaledDensity)"))
        assertTrue("draw path measures available width and shrinks long labels to fit",
            home.contains("HomeLabelPolicy.availableWidth(r.width())") &&
                home.contains("HomeLabelPolicy.fittedTextSize(") &&
                home.contains("caption.measureText(label)"))
        assertTrue("labels cap at 13sp and never shrink below 9sp before ellipsis",
            policy.contains("const val MAX_SP = 13f") &&
                policy.contains("const val MIN_SP = 9f") &&
                policy.contains("const val WIDTH_FRACTION = 0.92f"))
    }
}
