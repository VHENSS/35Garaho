package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusRevealPlacement
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.grid.LargeGridNumericMode
import zes.grh.core.grid.MovePlacementMode
import zes.grh.core.keypad.KeyAction
import zes.grh.core.keypad.OemProfile
import zes.grh.core.keypad.SoftkeyDisplayStyle
import zes.grh.core.keypad.SoftkeyMode

/**
 * Guards the 14-language `garaho_settings_v2.xml` contract and the "no raw enum `.name`"
 * rule. Reads the real resource tree / screen source from the app module on disk so a
 * missing translation, a dropped placeholder or a re-introduced `.name` leak fails fast.
 */
class SettingsResourcesTest {

    private val appDir: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "src/main/res").isDirectory }
        ?: error("Could not locate the app module (src/main/res) from ${File("").absolutePath}")
    private val resDir = File(appDir, "src/main/res")
    private val srcDir = File(appDir, "src/main/java/zes/grh/garaho")

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de",
        "values-es", "values-fr", "values-ru", "values-vi"
    )

    private fun parseStrings(file: File): Map<String, String> {
        assertTrue("missing resource file: $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            out[el.getAttribute("name")] = el.textContent
        }
        return out
    }

    private fun allStringNames(locale: String): Set<String> {
        val names = hashSetOf<String>()
        val files = File(resDir, locale).listFiles { f -> f.name.endsWith(".xml") } ?: emptyArray()
        for (f in files) {
            runCatching {
                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
                val nodes = doc.getElementsByTagName("string")
                for (i in 0 until nodes.length) names.add((nodes.item(i) as Element).getAttribute("name"))
            }
        }
        return names
    }

    private fun settingsV2(locale: String): Map<String, String> =
        parseStrings(File(resDir, "$locale/garaho_settings_v2.xml"))

    private fun screenSource(): String = File(srcDir, "GarahoSettingsScreen.kt").readText()
    private fun modelSource(): String = File(srcDir, "SettingsModel.kt").readText()
    private fun textSource(): String = File(srcDir, "SettingsText.kt").readText()

    // -----------------------------------------------------------------------------
    // 14-language parity
    // -----------------------------------------------------------------------------

    @Test fun fourteenSettingsV2FilesExistWithIdenticalKeySets() {
        assertEquals("expected exactly 14 locale directories", 14, locales.size)
        val maps = locales.map { settingsV2(it) }
        val base = maps[0].keys
        assertTrue("settings_v2 should cover many strings, got ${base.size}", base.size > 150)
        for (i in locales.indices) {
            assertEquals("key set mismatch in ${locales[i]}", base, maps[i].keys)
            for ((k, v) in maps[i]) assertTrue("blank translation ${locales[i]}/$k", v.isNotBlank())
        }
        // No duplicate <string name> in the values/ file.
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(resDir, "values/garaho_settings_v2.xml"))
        assertEquals(base.size, doc.getElementsByTagName("string").length)
    }

    @Test fun formatPlaceholdersAreIdenticalAcrossLocales() {
        val fmt = Regex("%(?:\\d+\\$)?[sd]")
        val en = settingsV2("values")
        for (locale in locales.drop(1)) {
            val loc = settingsV2(locale)
            for ((k, value) in en) {
                val expected = fmt.findAll(value).map { it.value }.sorted().toList()
                val actual = fmt.findAll(loc[k] ?: "").map { it.value }.sorted().toList()
                assertEquals("format mismatch $locale/$k", expected, actual)
            }
        }
        // Sanity: the exact-number dialog formats keep all three arguments in every locale.
        for (locale in locales) {
            val v = settingsV2(locale)["settings_v2_num_dialog_invalid"] ?: ""
            assertTrue(locale, v.contains("%1\$d") && v.contains("%2\$d") && v.contains("%3\$s"))
        }
    }

    @Test fun everyKeyUsedByTheScreenOrModelExistsInEveryLocale() {
        val sources = screenSource() + "\n" + modelSource() + "\n" + textSource()
        val used = Regex("\"(settings_v2_[a-z0-9_]+)\"").findAll(sources).map { it.groupValues[1] }.toMutableSet()
        for (side in listOf("left", "right", "top", "bottom")) used.add("settings_v2_margin_$side")
        val en = settingsV2("values").keys
        assertEquals("source/model referenced keys missing from values/garaho_settings_v2.xml",
            emptySet<String>(), used - en)
        for (locale in locales) {
            val names = allStringNames(locale)
            val missing = used.filter { it !in names }
            assertTrue("$locale missing strings: $missing", missing.isEmpty())
            // Keys referenced from model metadata (include e.g. drawer_anim_section).
            val meta = SettingsModel.ALL_LABEL_KEYS +
                SettingsModel.ROOTS.map { it.titleRes } +
                SettingsModel.ALL_PAGES.map { it.titleRes } +
                SettingsModel.ALL_PAGES.flatMap { p -> p.nodes.mapNotNull { it.titleRes } }
            val missingMeta = meta.filter { it !in names }
            assertTrue("$locale missing model strings: $missingMeta", missingMeta.isEmpty())
        }
    }

    @Test fun removedDynamicThemeStringIsRetainedButNotExposed() {
        for (locale in locales) {
            assertTrue("$locale keeps legacy settings_v2_theme_dynamic", "settings_v2_theme_dynamic" in settingsV2(locale))
        }
        assertFalse("settings_v2_theme_dynamic" in SettingsModel.THEME_LABEL_KEYS)
    }

    @Test fun externalDrawerKeysAreNotDuplicatedInSettingsV2() {
        // Owned by theme-dev in garaho_drawer.xml; the settings screen only references them.
        val external = listOf(
            "drawer_anim_section", "drawer_open_anim", "drawer_close_anim",
            "drawer_anim_all_off", "drawer_hide_hint"
        )
        val en = settingsV2("values").keys
        for (k in external) assertFalse("$k must not be duplicated in garaho_settings_v2.xml", k in en)
        for (locale in locales) {
            val drawer = parseStrings(File(resDir, "$locale/garaho_drawer.xml"))
            for (k in external) assertTrue("$locale garaho_drawer.xml missing $k", k in drawer)
            assertTrue(drawer["drawer_anim_all_off"].orEmpty().isNotBlank())
        }
    }

    @Test fun noResourceKeyIsDefinedTwiceInAnyLocale() {
        val v2Keys = settingsV2("values").keys
        for (locale in locales) {
            val dir = File(resDir, locale)
            val text = (dir.listFiles { f -> f.name.endsWith(".xml") } ?: emptyArray())
                .filter { it.name != "garaho_settings_v2.xml" }
                .joinToString("\n") { it.readText() }
            for (k in v2Keys) {
                // No other resource file in the same locale may define the same key.
                if (Regex("name=\"${Regex.escape(k)}\"").containsMatchIn(text)) {
                    throw AssertionError("$locale defines $k outside garaho_settings_v2.xml")
                }
            }
        }
    }

    @Test fun englishEnumLabelsAreNaturalAndNeverRawEnumIdentifiers() {
        val en = settingsV2("values")
        val rawNames = (FocusVisualStyle.values().map { it.name } +
            FocusMoveAnim.values().map { it.name } +
            FocusRevealPlacement.values().map { it.name } +
            LargeGridNumericMode.values().map { it.name } +
            MovePlacementMode.values().map { it.name } +
            OemProfile.values().map { it.name } +
            SoftkeyMode.values().map { it.name } +
            SoftkeyDisplayStyle.values().map { it.name }).toSet()
        val groups = listOf(
            SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS,
            SettingsModel.FOCUS_MOVE_ANIM_LABEL_KEYS,
            SettingsModel.FOCUS_REVEAL_PLACEMENT_LABEL_KEYS,
            SettingsModel.LARGE_GRID_NUMERIC_MODE_LABEL_KEYS,
            SettingsModel.MOVE_PLACEMENT_MODE_LABEL_KEYS,
            SettingsModel.OEM_PROFILE_LABEL_KEYS,
            SettingsModel.SOFTKEY_MODE_LABEL_KEYS,
            SettingsModel.SOFTKEY_DISPLAY_STYLE_LABEL_KEYS
        )
        for (group in groups) {
            val labels = group.map { en[it] ?: error("missing English label $it") }
            assertEquals("enum label labels must be distinct", labels.size, labels.toSet().size)
            for (label in labels) {
                assertTrue("enum label looks like a raw identifier: $label", label !in rawNames)
                assertFalse("enum label still SCREAMING_SNAKE: $label", Regex("^[A-Z0-9_]+$").matches(label))
                assertTrue("enum label should be human text: $label", label.length >= 2 && label.any { it.isLowerCase() })
            }
        }
        // Built-in KeyAction label ids must also be natural English, not "action:*".
        for (key in SettingsModel.KEY_ACTION_LABEL_KEYS.values) {
            val label = en[key] ?: error("missing key action label $key")
            assertFalse("raw action id leaked: $label", label.startsWith("action:") || label.startsWith("app:"))
            assertFalse("raw enum name leaked: $label", label in rawNames)
        }
        assertTrue(en["settings_v2_ka_none"] == "Unbound")
    }

    @Test fun requiredTranslationsAreNaturalInKeyLocales() {
        val cn = settingsV2("values-zh-rCN")
        val tw = settingsV2("values-zh-rTW")
        val ja = settingsV2("values-ja")
        val en = settingsV2("values")
        assertEquals("外观与主题", cn["settings_v2_cat_appearance"])
        assertEquals("外觀與主題", tw["settings_v2_cat_appearance"])
        assertEquals("按键与交互", cn["settings_v2_cat_keys"])
        assertEquals("按鍵與底欄", tw["settings_v2_cat_keys"])
        assertEquals("窗口圆角（对话框外框）", cn["settings_v2_window_radius"])
        assertEquals("ウィンドウの角丸（ダイアログ枠）", ja["settings_v2_window_radius"])
        assertEquals("0dp（直角）", cn["settings_v2_window_radius_zero"])
        assertEquals("隐藏顶部系统状态栏", cn["settings_v2_status_bar_hide"])
        assertTrue(ja["settings_v2_status_bar_hide"]!!.contains("ステータスバー"))
        assertEquals("Neumorphism", en["settings_v2_theme_neo"])
        assertEquals("新拟态", cn["settings_v2_theme_neo"])
        assertEquals("ニューモーフィズム", ja["settings_v2_theme_neo"])
        assertEquals("Glassmorphism", en["settings_v2_theme_glass"])
        assertEquals("玻璃拟态", cn["settings_v2_theme_glass"])
        // Four first-class themes: Flat / Neumorphism / Glass / Modern (Dynamic removed).
        assertEquals(listOf("Flat", "Neumorphism", "Glassmorphism", "Modern"), SettingsModel.THEME_LABEL_KEYS.map { en[it] })
        assertEquals(4, SettingsModel.THEME_LABEL_KEYS.size)
        assertEquals("现代风", cn["settings_v2_theme_modern"])
        assertEquals("モダン", ja["settings_v2_theme_modern"])
        assertEquals("Modern", en["settings_v2_theme_modern"])
        for (label in SettingsModel.THEME_LABEL_KEYS.map { en[it] ?: "" })
            assertFalse(label.contains("Dynamic"))
        assertEquals("背景不透明度", cn["settings_v2_drawer_backdrop_opacity"])
        assertEquals("磁贴宽高比", cn["settings_v2_grid_aspect"])
        assertFalse("settings_v2_music_open_anim" in en)
        assertFalse("settings_v2_music_close_anim" in cn)
        assertEquals("非桌面应用", cn["settings_v2_sec_other_app_motion"])
        assertEquals("全局遮罩", cn["settings_v2_sec_global_mask"])
        assertEquals("桌面遮罩图标大小", cn["settings_v2_home_mask_icon_size"])
        assertEquals("抽屉遮罩图标大小", cn["settings_v2_drawer_mask_icon_size"])
        assertFalse("superseded Standard Mode preset label must be removed", "settings_v2_theme_preset_standard" in cn)
        assertEquals("抽屉背景", cn["settings_v2_sec_drawer_backdrop"])
        assertEquals("通知栏类型", cn["settings_v2_notif_panel"])
        assertEquals("原生通知栏", cn["settings_v2_notif_android"])
        assertEquals("Kyocera 通知栏", cn["settings_v2_notif_kyocera"])
        assertEquals("京セラ通知一覧", ja["settings_v2_notif_kyocera"])
        assertEquals("Android 標準通知パネル", ja["settings_v2_notif_android"])
        // Simplified Chinese must be simplified, not copied Traditional.
        assertTrue(cn["settings_v2_hint_page"]!!.contains("左右调值"))
        assertTrue(tw["settings_v2_hint_page"]!!.contains("左右調值"))
        // No third-party product branding in the new labels.
        for (label in en.values) {
            for (brand in listOf("Material Design", "iOS", "Samsung One UI", "Pixel", "MIUI", "HyperOS"))
                assertFalse("third-party brand in label: $label", label.contains(brand, ignoreCase = true))
        }
    }

    // -----------------------------------------------------------------------------
    // Source-level wiring guarantees ("no fake switches")
    // -----------------------------------------------------------------------------

    @Test fun screenNoLongerLeaksRawEnumNames() {
        val src = screenSource()
        // Old leak expressions from the pre-refactor baseline must be gone.
        for (leak in listOf(
            "focusStyle.name", "focusMoveAnim.name", "focusRevealPlacement.name",
            "largeGridNumericMode.name", "movePlacementMode.name", "profile.name",
            "mode.name", "displayStyle.name", "softkeyConfig.mode.name",
            "keyConfig.profile.name", "f1Short", "f2Short", "f3Short"
        )) assertFalse("raw enum .name leak still present: $leak", src.contains(leak))
        // No valueProvider directly prints an enum name.
        assertFalse(Regex("valueProvider\\s*=\\s*\\{[^}]*\\.name\\b").containsMatchIn(src))
        // Removed F1-F3 row builders are really gone from the screen.
        for (removed in SettingsModel.REMOVED_IDS) assertFalse("removed row still built: $removed", src.contains("\"$removed\""))
        // Screen must not keep the old direct KeyTesterDialog learnTarget call.
        assertFalse(src.contains("learnTarget"))
        assertFalse(src.contains("learnKey("))
    }

    @Test fun screenRoutesAllFiveKeyLearningEntriesThroughTheSharedCallback() {
        val src = screenSource()
        assertTrue(src.contains("fun onOpenKeyLearning(start: GarahoKey?)"))
        assertTrue("guided entry", src.contains("onOpenKeyLearning(null)"))
        assertTrue("clear entry", src.contains("onOpenKeyLearning(GarahoKey.BACK)"))
        assertTrue(src.contains("onOpenKeyLearning(GarahoKey.SOFT_LEFT_TOP)"))
        assertTrue(src.contains("onOpenKeyLearning(GarahoKey.SOFT_RIGHT_TOP)"))
        assertTrue(src.contains("onOpenKeyLearning(GarahoKey.SOFT_LEFT_BOTTOM)"))
        assertTrue(src.contains("onOpenKeyLearning(GarahoKey.SOFT_RIGHT_BOTTOM)"))
        // Row ids preserved.
        for (id in listOf("key_learn_guided", "key_learn_clear", "key_learn_lt", "key_learn_rt", "key_learn_l", "key_learn_r", "key_tester"))
            assertTrue(id, src.contains("\"$id\""))
        // Interface is abstract (no silent empty default): lead must implement it in coordinator.
        assertTrue(src.contains("fun onOpenKeyLearning(start: GarahoKey?)"))
        assertFalse(Regex("fun onOpenKeyLearning\\(start: GarahoKey\\?\\)\\s*\\{\\s*}").containsMatchIn(src))
    }

    @Test fun screenWiresDrawerAnimWindowRadiusAndStandardMode() {
        val src = screenSource()
        for (token in listOf(
            "DrawerPrefs.openAnimEnabled", "DrawerPrefs.setOpenAnimEnabled",
            "DrawerPrefs.closeAnimEnabled", "DrawerPrefs.setCloseAnimEnabled",
            "DrawerPrefs.shouldAnimateOpen", "DrawerPrefs.shouldAnimateClose",
            "DrawerPrefs.hideTopHint", "DrawerPrefs.setHideTopHint",
            "R.string.drawer_open_anim", "R.string.drawer_close_anim",
            "R.string.drawer_anim_all_off", "R.string.drawer_hide_hint",
            "SettingsModel.nextTheme", "\"theme_wall_reset\"", "\"theme_wall_blur\"",
            "\"theme_wall_blur_radius\"", "\"theme_wall_system_picker\"",
            "Intent.ACTION_OPEN_DOCUMENT", "WALLPAPER_PICK_REQUEST", "startActivityForResult",
            "SettingsModel.effectiveWindowRadius", "SettingsModel.setWindowRadius",
            "DialogCorners.DEFAULT_DP", "\"window_radius\"", "openNumberInput",
            "SettingsModel.statusBarHidden", "SettingsModel.setStatusBarHidden",
            "\"status_bar_hide\"", "dialog.applyChrome()",
            "DialogFocus.palette", "md2RowFocus", "FullscreenDialogChrome.title",
            "SettingsModel.moveFocus", "SettingsModel.digitSelect", "SettingsModel.sectionHeaderIndex",
            "onOpenHiddenApps", "onOpenPermissionsScreen", "onOpenKeyLearning",
            "\"grid_aspect\"", "SettingsModel.nextGridAspect",
            "\"drawer_backdrop_opacity\"", "\"drawer_backdrop_blur\"", "\"drawer_backdrop_blur_radius\"",
            "\"drawer_backdrop_color_mode\"", "\"drawer_backdrop_custom_color\"",
            "SettingsModel.drawerBackdropOpacity", "SettingsModel.setDrawerBackdropOpacity",
            "SettingsModel.drawerBackdropBlur", "SettingsModel.drawerBackdropColorMode",
            "SettingsModel.drawerBackdropCustomColor", "SettingsModel.setDrawerBackdropCustomColor",
            "openDrawerBackdropColorPicker", "KeypadColorEditor",
            "PanelMotion.OPEN", "PanelMotion.CLOSE", "PanelMotion.apply",
            "\"notif_panel\"", "\"notif_panel_status\"",
            "NotificationPanelLauncher.nextMode", "NotificationPanelLauncher.kyoceraAvailable",
            "SettingsModel.notifPanelMode", "SettingsModel.toggleNotifPanelMode"
        )) assertTrue("missing wiring token: $token", src.contains(token))
        // Numeric entry dialog: pure keypad input, no EditText/IME dependency.
        val dialogSection = src.substringAfter("private fun openNumberInput", "").substringBefore("private fun openWindowRadiusDialog")
        assertTrue(dialogSection.contains("HardwareKeyController.Listener"))
        assertTrue(dialogSection.contains("key.isDigit"))
        assertFalse("number dialog must not use EditText", dialogSection.contains("EditText"))
        assertFalse("number dialog must not touch IME", dialogSection.contains("InputType"))
        // Window radius writes through the model (dialog.corner + dialog.cornerMode=0).
        val model = modelSource()
        for (token in listOf(
            "const val KEY_WINDOW_RADIUS = \"dialog.corner\"",
            "const val KEY_WINDOW_RADIUS_MODE = \"dialog.cornerMode\"",
            "const val WINDOW_RADIUS_MAX = 32",
            "fun setWindowRadius", "fun effectiveWindowRadius",
            "const val KEY_STATUS_BAR_HIDE = \"status\"",
            "const val KEY_BLUR = \"visual.blur\"",
            "const val KEY_BLUR_RADIUS = \"visual.blurRadius\"",
            "const val KEY_GRID_ASPECT = \"garaho.grid.aspectMode\"",
            "const val KEY_DRAWER_BACKDROP_OPACITY = \"garaho.drawer.backdropOpacity\"",
            "const val KEY_DRAWER_BACKDROP_BLUR = \"garaho.drawer.backdropBlur\"",
            "const val KEY_DRAWER_BACKDROP_BLUR_RADIUS = \"garaho.drawer.backdropBlurRadius\"",
            "const val KEY_DRAWER_BACKDROP_COLOR_MODE = \"garaho.drawer.backdropColorMode\"",
            "const val KEY_DRAWER_BACKDROP_CUSTOM_COLOR = \"garaho.drawer.backdropCustomColor\"",
            "const val THEME_MAX = 4"
        )) assertTrue("missing model token: $token", model.contains(token))
    }

    @Test fun screenUsesModelTreeInsteadOfOwnRootList() {
        val src = screenSource()
        assertTrue("pages must be built from SettingsModel.page()", src.contains("SettingsModel.page(pageId)"))
        assertTrue(src.contains("SettingsModel.leafPages"))
        assertTrue(src.contains("SettingsModel.ROOTS"))
        assertTrue(src.contains("SettingsModel.rootIndexForKey"))
        assertTrue(src.contains("SettingsModel.starJumpPage()"))
        assertTrue(src.contains("SettingsModel.poundJumpPage()"))
        assertTrue("back navigation restores by row id", src.contains("pendingRestoreId"))
        // MD2 Top App Bar: single-line page title, no breadcrumb/counter banner.
        assertTrue("clean single-line title", src.contains("headerTv.text = pageTitle(page.id)"))
        assertFalse("no breadcrumb banner", src.contains("joinToString(\" › \")"))
        assertFalse("no position counter field", src.contains("subHeaderTv"))
        assertTrue("section header scroll", src.contains("SettingsModel.sectionHeaderIndex"))
        assertTrue("flat MD2 tonal focus", src.contains("md2RowFocus"))
        assertFalse("no section hairlines", src.contains("md2DividerColor"))
        assertFalse("no capsule pill suffix", src.contains("\"‹ \$raw ›\"") || src.contains("\"\$raw ›\""))
    }
}
