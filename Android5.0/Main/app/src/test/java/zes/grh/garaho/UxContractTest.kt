package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Source/resource contracts for the UX overhaul (wizard paths, transitions, preview dock, MD2). */
class UxContractTest {
    private fun src(path: String) = File("src/main/java/zes/grh/$path").readText()
    private fun res(locale: String, name: String) = File("src/main/res/$locale/$name")

    @Test fun setupWizardExposesThreeExplicitPathsAndRestoreStartsPicker() {
        val s = src("garaho/SetupWizardDialog.kt")
        for (token in listOf("modeStep", "applySimpleDefaults", "wiz_mode_simple", "wiz_mode_pro",
            "wiz_mode_restore", "SettingsModel.setAdvancedCustomizationEnabled(prefs, false)",
            "SettingsModel.setAdvancedCustomizationEnabled(prefs, true)", "onOpenBackupImport()"))
            assertTrue("missing wizard token $token", s.contains(token))
        assertTrue("default path applies clean grid/home preset", s.contains("onApplyGrid(3, 4)") && s.contains("HomeLayoutPreset.CLOCK_FIRST"))
        val dirs = File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .filter { res(it.name, "garaho_key_learning.xml").isFile }
        assertEquals(14, dirs.size)
        for (d in dirs) {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(res(d.name, "garaho_key_learning.xml")).documentElement
            val keys = (0 until root.childNodes.length).mapNotNull { i ->
                val n = root.childNodes.item(i)
                if (n.nodeName == "string") n.attributes.getNamedItem("name").nodeValue else null
            }.toSet()
            for (k in listOf("wiz_mode_header", "wiz_mode_desc", "wiz_mode_simple", "wiz_mode_simple_detail",
                "wiz_mode_pro", "wiz_mode_pro_detail", "wiz_mode_restore", "wiz_mode_restore_detail"))
                assertTrue("${d.name} missing $k", k in keys)
        }
    }

    @Test fun settingsHasZeroPageTransitionAnimationsAndCleanMd2Surface() {
        val s = src("garaho/GarahoSettingsScreen.kt")
        assertFalse("Settings page transition helper must be completely removed", s.contains("runPageTransition"))
        assertFalse("Settings must not animate translationX on page switch", s.contains("translationX"))
        assertTrue("Live preview handoff disables window animations", s.contains("setWindowAnimations(0)"))
        assertFalse("header-to-content divider line must be removed", s.contains("headerDivider"))
        // Stray grey-band fix: Settings no longer uses a full-viewport focus overlay; only
        // the single active row receives a tonal GradientDrawable background and the OS
        // default focus highlight is disabled (no second grey/blue block from View state).
        assertTrue("deterministic per-row tonal focus", s.contains("v.background = if (focused) focusedFill else null"))
        assertTrue("focused tonal drawable", s.contains("val focusedFill = Md2RowFocus.drawable("))
        assertFalse("no full-viewport Settings FocusGlide overlay", s.contains("FocusGlideOverlay"))
        assertTrue("OS default focus highlight disabled", s.contains("defaultFocusHighlightEnabled = false"))
        assertTrue("native focus stripped on rows", s.contains("DialogFocus.stripNativeFocus"))
        // MD2 correction: unified surface, clean single-line title, no counter/banner/tinted header.
        assertTrue("single-line title", s.contains("headerTv.text = pageTitle(page.id)"))
        assertFalse("no subheader counter", s.contains("subHeaderTv"))
        assertFalse("old tutorial hint sentence must not be rendered", s.contains("settings_v2_hint_root"))
        assertTrue("unified surface / backdrop background", s.contains("val innerBg = if (followBackdrop) Color.TRANSPARENT else surfaceColor"))
        assertTrue("flat tonal MD2 focus", s.contains("md2RowFocus") && s.contains("setAlphaComponent(accent, if (dark) 36 else 28)"))
        assertFalse("no hairline section divider (22dp whitespace instead)", s.contains("md2DividerColor"))
        assertFalse("no pill chevrons", s.contains("\"‹ \$raw ›\"") || s.contains("\"\$raw ›\""))
    }

    @Test fun livePreviewIsTopDockedBelowStatusBarAndConcise() {
        val s = src("garaho/LivePreviewOverlay.kt")
        assertTrue(s.contains("Gravity.TOP or Gravity.CENTER_HORIZONTAL"))
        assertTrue(s.contains("systemStatusBarHeightPx"))
        assertTrue(s.contains("topMargin = statusInset"))
        assertFalse("old bottom-docked bar must be gone", s.contains("Gravity.BOTTOM") || s.contains("bottomMargin = dp(48)"))
        assertTrue(s.contains("\"${'$'}{item.label}: ${'$'}{item.get()}${'$'}{item.unit}\""))
    }

    @Test fun modernDefaultsDoNotForceTextOrIconShadow() {
        val s = src("core/theme/ThemeStateGuard.kt")
        val modern = s.substringAfter("fun applyModernDefaults").substringBefore("fun switchTheme")
        assertFalse("MODERN must not set focus.textShadow=true", modern.contains("focus.textShadow = true"))
        assertFalse("MODERN must not set focus.iconShadow=true", modern.contains("focus.iconShadow = true"))
        assertFalse("MODERN must not write visual.iconShadow=true", modern.contains(".putBoolean(\"visual.iconShadow\", true)"))
        assertTrue(modern.contains("focus.bgOpacity = 0"))
        assertTrue(modern.contains("WALL_SYSTEM"))
    }

    @Test fun oneClickStandardModeRemovedCompletelyAndEightRootsUseV2Keys() {
        val allSource = File("src/main/java/zes/grh").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }
        assertFalse("legacy preset UI token must be gone", allSource.contains("theme_preset_standard"))
        assertFalse("StandardMode object must be gone", allSource.contains("object StandardMode"))
        assertFalse("settings_v3 key prefix must be merged", allSource.contains("settings_v3_"))
        val model = src("garaho/SettingsModel.kt")
        assertTrue(model.contains("RootEntry(\"1\", \"root_appearance\"") && model.contains("RootEntry(\"8\", \"root_system_backup\""))
        assertEquals(8, SettingsModel.ROOTS.size)
    }
    @Test fun fontPreviewShowsExactCjkJapaneseAndEnglishBlocksOnAllLocales() {
        val zh = "盛夏的蝉鸣震耳欲聋，而我们在香樟树下悄无声息地走散，连同那年没写完的草稿纸一起泛黄"
        // Traditional locales must preview Traditional Han glyphs (not a Simplified codepoint leak).
        val zhHant = "盛夏的蟬鳴震耳欲聾，而我們在香樟樹下悄無聲息地走散，連同那年沒寫完的草稿紙一起泛黃"
        val traditional = setOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")
        val ja = "なついろの そらへきえゆく ほしのかけ\nわすれぬこひを むねにだき\nちるはなよ せめてあまねく みちてゆけ\nろじうらのおく ひとりたたずむ"
        val en = "The quick brown fox jumps over the lazy dog"
        val dirs = File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .filter { res(it.name, "garaho_font_editor.xml").isFile }
        assertEquals(14, dirs.size)
        for (d in dirs) {
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(res(d.name, "garaho_font_editor.xml")).documentElement
            val map = linkedMapOf<String, String>()
            for (i in 0 until root.childNodes.length) {
                val n = root.childNodes.item(i)
                if (n.nodeName == "string") map[n.attributes.getNamedItem("name").nodeValue] = n.textContent
            }
            assertEquals("${d.name} Chinese preview", if (d.name in traditional) zhHant else zh, map["garaho_font_editor_preview_sample"])
            assertEquals("${d.name} Japanese preview", ja, map["garaho_font_editor_preview_sample_ja"].orEmpty().replace("\\n", "\n"))
            assertEquals("${d.name} English preview", en, map["garaho_font_editor_preview_sample_en"])
            assertTrue("${d.name} numeral line", map["garaho_font_editor_preview_digits"].orEmpty().contains("0123456789"))
        }
        val src = src("garaho/FontEditorDialog.kt")
        assertTrue(src.contains("previewSampleJa") && src.contains("previewSampleEn"))
        assertTrue(src.contains("garaho_font_editor_preview_sample_ja") && src.contains("garaho_font_editor_preview_sample_en"))
        assertTrue("compact CJK preview must not remain 20sp", !src.contains("textSize = 20f\n            setTextColor(ink)"))
    }

    @Test fun manualStatusBarIconModeIsWiredAcrossHomeAndAllKeypadWindows() {
        val home = src("ui/launcher/Home.kt")
        assertTrue(home.contains("StatusBarIconPolicy.darkIcons("))
        assertTrue(home.contains("SystemBarsHelper.apply("))
        val kd = src("core/keypad/KeypadDialog.kt")
        assertTrue(kd.contains("StatusBarIconPolicy.darkIcons(prefs, lightSurface)"))
        assertTrue(kd.contains("override fun onStart()") && kd.contains("applyChrome()"))
        assertTrue(kd.contains("SystemBarsHelper.applyDialogWindowChrome("))
        // All raw window-flag / WindowInsetsController wiring now lives in the shared helper.
        val bars = src("core/systembars/SystemBarsHelper.kt")
        assertTrue(bars.contains("FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS"))
        assertTrue(bars.contains("FLAG_TRANSLUCENT_STATUS"))
        assertTrue(bars.contains("SYSTEM_UI_FLAG_LIGHT_STATUS_BAR"))
        assertTrue(bars.contains("SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR"))
        assertTrue(bars.contains("isAppearanceLightStatusBars") && bars.contains("isAppearanceLightNavigationBars"))
        assertTrue(kd.contains("statusBarIconMode"))
        val settings = src("garaho/GarahoSettingsScreen.kt")
        assertTrue(settings.contains("dialog.applyChrome()"))
        val base = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(res("values", "garaho_settings_v2.xml")).documentElement
        val zh = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(res("values-zh-rCN", "garaho_settings_v2.xml")).documentElement
        val ja = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(res("values-ja", "garaho_settings_v2.xml")).documentElement
        fun values(root: org.w3c.dom.Element): Map<String, String> {
            val out = linkedMapOf<String, String>()
            for (i in 0 until root.childNodes.length) {
                val n = root.childNodes.item(i)
                if (n.nodeName == "string") out[n.attributes.getNamedItem("name").nodeValue] = n.textContent
            }
            return out
        }
        val b = values(base); val c = values(zh); val j = values(ja)
        assertEquals("状态栏图标颜色", c["settings_v2_status_bar_icon_mode"])
        assertEquals("跟随主题自动", c["settings_v2_status_auto"])
        assertEquals("深色图标", c["settings_v2_status_dark"])
        assertEquals("浅色图标", c["settings_v2_status_light"])
        assertEquals("ステータスバーアイコン色", j["settings_v2_status_bar_icon_mode"])
        assertEquals("自動", j["settings_v2_status_auto"])
        assertEquals("ダーク", j["settings_v2_status_dark"])
        assertEquals("ライト", j["settings_v2_status_light"])
        assertTrue(b["settings_v2_status_bar_icon_mode"].orEmpty().isNotBlank())
    }

    @Test fun motionDialogReusesSharedFocusGlideWithSnapAndGlobalGuards() {
        val s = src("core/anim/MotionDialog.kt")
        assertTrue("flat MD2 tonal focus row palette", s.contains("md2RowFocus"))
        assertTrue("uses the shared Follow-Home-aware internal backdrop tokens",
            s.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue("Follow-Home root/header stay transparent over the shared backdrop",
            s.contains("if (followBackdrop) Color.TRANSPARENT else surface"))
        assertTrue("no thick capsule border", s.contains("border = Color.TRANSPARENT"))
        assertTrue("left 3dp accent indicator bar", s.contains("indicatorViews"))
        assertTrue("no duplicate save softkey", s.contains("leftTop = \"\""))
        assertTrue("applies MD2 row focus", s.contains("DialogFocus.applyRow(rowView, focused, md2RowFocus"))
    }

    @Test fun fontEditorMainListUsesSharedFocusGlideWithSnapAndGlobalGuards() {
        val s = src("garaho/FontEditorDialog.kt")
        assertTrue(s.contains("FocusGlideOverlay(home)"))
        assertTrue(s.contains("mainGlide?.followScroll()"))
        assertTrue(s.contains("mainGlide?.focusOn(selectedView, focusPalette, focusCorner"))
        assertTrue(s.contains("selectedView.height > 0"))
        assertTrue(s.contains("mainGlideReady && measured && cfg.animFocusMove && !cfg.lowPerfMode"))
        assertTrue(s.contains("DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, density)"))
        assertTrue("glide hidden outside main screen", s.contains("mainGlide?.visibility = if (next == Screen.MAIN) View.VISIBLE else View.GONE"))
    }

    @Test fun controlCenterUsesMd2GridSlidersTonalTilesAndTabularValues() {
        val s = src("garaho/ControlCenterScreen.kt")
        assertTrue("grid focus graph delegated to the pure policy", s.contains("ControlCenterGridPolicy"))
        assertTrue("single-column toggle list", s.contains("ControlCenterGridPolicy.COLUMNS") && s.contains("gridCell("))
        assertTrue("full-width sliders", s.contains("Md2SlimBar(activity)") && s.contains("sliderRow("))
        assertTrue("pure-white flat list: no tonal blocks, slim focus bar", s.contains("itemFocusBars") &&
            s.contains("root?.background = null") && s.contains("focusBar()"))
        assertFalse("no tonal block fills", s.contains("Md2PanelStyle.focusTone") || s.contains("Md2PanelStyle.neutralTone"))
        assertTrue("tabular percentages", s.contains("UiTypography.TABULAR_FEATURES"))
        assertTrue("22sp shared page title", s.contains("textSize = UiTypography.PAGE_TITLE_SP"))
        assertTrue("18dp optical left keyline", s.contains("setPadding(dp(18), dp(10), dp(16), dp(4))"))
        assertTrue("compact 48dp list rows", s.contains("minimumHeight = dp(48)"))
        assertTrue("monochrome vector icons", s.contains("ic_cc_") && s.contains("ImageView"))
        assertTrue("link rows reuse the settings label string", s.contains("R.string.gui_s_059") && s.contains("R.string.gui_s_052"))
        assertTrue(s.contains("DialogFocus.stripNativeFocus") && s.contains("DialogFocus.blockDescendantFocus"))
        assertFalse("no divider rows", s.contains("dividerBefore") || s.contains("dividerColor()"))
        assertFalse("no heavy accent adjust banner block", s.contains("adjustBanner"))
        assertFalse("no legacy 1D list rows", s.contains("rowViews"))
        assertFalse("no card radius", s.contains("GradientDrawable"))
        val icons = listOf("wifi", "bluetooth", "airplane", "silent", "dnd", "vibrate", "ring",
            "brightness", "auto_brightness", "volume", "sound_settings", "network_settings")
        for (k in icons) {
            val f = File("src/main/res/drawable/ic_cc_$k.xml")
            assertTrue("missing icon $k", f.isFile)
            val x = f.readText()
            assertTrue("$k is a vector", x.contains("<vector") && x.contains("viewportWidth=\"24\""))
        }
    }

    @Test fun settingsBottomInsetPreventsHalfCutRowsAndFocusOverlayStaysGluedOnScroll() {
        val s = src("garaho/GarahoSettingsScreen.kt")
        assertTrue(s.contains("applyListBottomInset()"))
        assertTrue(s.contains("listContainer.setPadding(0, 0, 0, barPx + dp(16))"))
        assertTrue(s.contains("scrollView.clipToPadding = false"))
        assertTrue(s.contains("OemSoftkeyBridge.systemNavBarHeightPx(activity)"))
        assertTrue(s.contains("softkeyBar.reservedHeightPx()"))
        assertTrue("focused row breathes above bottom inset", s.contains("row.bottom + dp(16) - vh"))
        assertTrue("rows are background-free unless focused", s.contains("v.background = if (focused) focusedFill else null"))
        assertTrue("no leftover pressed/activated grey tint", s.contains("v.isActivated = false") && s.contains("v.isActivated = false") && s.contains("v.isPressed = false"))
        val glide = src("garaho/FocusGlideOverlay.kt")
        val follow = glide.substringAfter("fun followScroll()").substringBefore("fun clearTarget()")
        assertTrue("scroll glue: snap current to target when not animating", follow.contains("current.set(target)") && follow.contains("invalidate()"))
        assertTrue("bottom inset is applied to each fresh list before rows", s.contains("host.addView(scrollView, insertAt, LinearLayout.LayoutParams(-1, 0, 1f))\n            applyListBottomInset()"))
    }

    @Test fun settingsRebuildRecreatesScrollViewAndFullscreenBackdropClosesGreyBands() {
        val s = src("garaho/GarahoSettingsScreen.kt")
        // KYF42: mutating an already-laid-out ScrollView's children left its hardware layer
        // dimmed (~7.5% grey veil). Each page rebuild must install a fresh ScrollView.
        assertTrue("root container retained", s.contains("private var rootContainer: LinearLayout? = null"))
        assertTrue("old scrollView detached", s.contains("if (::scrollView.isInitialized) (scrollView.parent as? ViewGroup)?.removeView(scrollView)"))
        assertTrue("fresh ScrollView created per rebuild", s.contains("scrollView = ScrollView(activity).apply {\n                isVerticalScrollBarEnabled = true"))
        assertTrue("fresh ScrollView inserted into host", s.contains("host.addView(scrollView, insertAt, LinearLayout.LayoutParams(-1, 0, 1f))"))
        assertTrue("scroll canvas follows solid surface or transparent backdrop", s.contains("scrollView.setBackgroundColor(innerBg)") && s.contains("listContainer.setBackgroundColor(innerBg)"))
        assertTrue("22dp whitespace sections keep the next row above the bar",
            s.contains("setPadding(dp(16), if (listContainer.childCount == 0) dp(10) else dp(22), dp(16), dp(2))"))
        assertFalse("no alpha fade on Settings page transition", s.contains(".alpha(0.88f)") || s.contains(".alpha(0.55f)"))
        assertFalse("no temporary Settings debug logging", s.contains("35Garaho.SettingsBg"))
        val kd = src("core/keypad/KeypadDialog.kt")
        assertTrue("fullscreen Window backdrop matches rounded surface",
            kd.contains("window?.setBackgroundDrawable(") && kd.contains("DialogCorners.roundedBackground(originalRootBgColor ?: windowBgColor, radius)"))
        val panel = src("ui/settings/Panel.kt")
        assertFalse("no hardcoded white ripple content in Panel", panel.contains("setColor(Color.WHITE)"))
        assertTrue("adaptive Panel card color", panel.contains("private fun cardColor(): Int"))
        // The legacy touch row builders (and their hardcoded ripple colours) were removed
        // together with the unreachable SettingsPanel.
        val perm = src("ui/settings/PermissionsPanel.kt")
        assertFalse("legacy PermissionsPanel touch row builder removed", perm.contains("addStatusRow("))
        val guide = src("ui/settings/Guide.kt")
        assertFalse("legacy Guide touch card body removed", guide.contains("chapterBody("))
    }

    @Test fun controlCenterFooterIsGoneAndOpensInstantlyWithoutOverscroll() {
        val s = src("garaho/ControlCenterScreen.kt")
        assertFalse("no tutorial footer", s.contains("buildShortcutFooter"))
        assertFalse("no shortcut hints block", s.contains("ControlCenterShortcutPolicy.showHints"))
        assertFalse("no forced page jump", s.contains("selectedIndex == ControlCenterGridPolicy.ITEM_COUNT - 1 &&"))
        assertTrue("no clamp/overscroll bounce", s.contains("overScrollMode = View.OVER_SCROLL_NEVER"))
        // Settings sub-pages/sub-dialogs enter directly with no window transition.
        val pm = src("garaho/PanelMotion.kt")
        assertTrue(pm.contains("fun applyInstant(dialog: Dialog)"))
        assertTrue("option picker is instant", src("garaho/OptionPickerPopup.kt").contains("PanelMotion.applyInstant("))
        assertTrue("icon grid is instant", src("core/theme/KeypadIconGridPicker.kt").contains("PanelMotion.applyInstant("))
        assertTrue("sub-grid dialogs are instant", src("garaho/KeypadSubGridEditorDialog.kt").contains("PanelMotion.applyInstant("))
    }

    @Test fun contextMenuMd2SurfaceRowsFocusDividersAndBottomInset() {
        val s = src("garaho/ContextMenuDialog.kt")
        assertTrue("Follow mode header is transparent over the shared backdrop; Solid keeps the flat surface",
            s.contains("setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)"))
        assertFalse("no tinted header block", s.contains("setAlphaComponent(accentColor, 26)"))
        assertFalse("no numeric/bullet row prefix", s.contains("val prefix = if (i < 9)") || s.contains("\"· \" + items[i].label"))
        assertTrue("52dp rows", s.contains("minimumHeight = dp(52)"))
        // Direct 16dp left keyline without a decorative accent rail.
        assertTrue("16dp keylines", s.contains("setPadding(dp(16), 0, dp(16), 0)"))
        assertTrue("flat tonal focus", s.contains("setAlphaComponent(tone, if (dark) 41 else 31)"))
        assertTrue("left accent indicator", s.contains("rowIndicators") && s.contains("LinearLayout.LayoutParams(dp(3), dp(24))"))
        assertFalse("row hairlines removed", s.contains("dividerColor"))
        assertTrue("numeric keys remain functional", s.contains("key.digitValue in 1..9") && s.contains("triggerSelected()"))
        assertTrue("bottom inset bar+16dp", s.contains("listBox.setPadding(0, dp(4), 0, barPx + dp(16))"))
        assertTrue("clipToPadding false", s.contains("clipToPadding = false"))
        assertTrue("OS default focus highlight disabled", s.contains("defaultFocusHighlightEnabled = false"))
        val coordinator = src("garaho/GarahoHomeCoordinator.kt")
        assertTrue("desktop edit menu uses MD2 surface not Flat face",
            coordinator.contains("home.getString(R.string.gui_s_092)") && coordinator.contains("ContextMenuDialog("))
        assertTrue("context menus use md2 palette", coordinator.contains("md2Surface(), md2Ink(), md2Accent()"))
    }

}
