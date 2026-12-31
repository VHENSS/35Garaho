package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Static source / resource contract for the keypad-first Theme and Icon editors.
 *
 * The old `VisualEditor` opened a touch `Sheet` with `SeekBar` / `SwitchCompat` /
 * `GridView` / `EditText` / `Spinner` / `AppTileEditor`.  These tests pin the replacement:
 *  - the fixed `VisualEditor.themeSettings / iconSettings / editIcon / editGlyph` signatures
 *    still exist and delegate to the new keypad screens (coordinator untouched);
 *  - no old touch widget or touch flow can be reached from the new sources;
 *  - every original theme / icon preference key and numeric range is still wired;
 *  - the shared keypad chrome is used (KeypadDialog, SoftkeyBarView, DialogFocus,
 *    OptionPickerPopup, KeypadColorEditor, PanelMotion.apply, hardware key listener);
 *  - app-icon / glyph editing is pack / import / reset, all keypad first;
 *  - the SAF request codes and `result()` import contract are byte-for-byte compatible;
 *  - every referenced string resource exists in all 14 locales (no locale edits needed).
 */
class KeypadVisualEditorContractTest {

    private val editorSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/VisualEditor.kt").readText()
    private val supportSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/KeypadVisualSupport.kt").readText()
    private val themeSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/KeypadThemeEditor.kt").readText()
    private val iconSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/KeypadIconEditor.kt").readText()
    private val gridSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/KeypadIconGridPicker.kt").readText()
    private val gridModelSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/IconGridModel.kt").readText()
    private val modelSrc: String get() = visualFile("src/main/java/zes/grh/core/theme/VisualKeypadModel.kt").readText()
    private val uiSources: String get() = listOf(editorSrc, supportSrc, themeSrc, iconSrc, gridSrc).joinToString("\n")
    private val allUi: String get() = uiSources + "\n" + modelSrc + "\n" + gridModelSrc

    // ---------------------------------------------------------------- entry points

    @Test fun fixedVisualEditorEntrySignaturesDelegateToKeypadScreens() {
        val src = editorSrc
        // The exact signatures GarahoHomeCoordinator / Visuals call — no coordinator edit needed.
        assertTrue(src.contains("fun themeSettings(host: LinearLayout? = null)"))
        assertTrue(src.contains("fun iconSettings(host: LinearLayout? = null)"))
        assertTrue(src.contains("fun editIcon(component: ComponentName)"))
        assertTrue(src.contains("fun editGlyph(id: String)"))
        assertTrue(src.contains("fun result(code: Int, uri: Uri?)"))
        assertTrue(src.contains("internal fun colorsChanged()"))
        // Entry points open the new full-screen keypad editors.
        assertTrue(src.contains("KeypadThemeEditor(a, prefs, visuals, this, surface, uiInk(), uiAccent(surface)).show()"))
        assertTrue(src.contains("KeypadIconEditor(a, prefs, visuals, icons, this, scope, surface, uiInk(), uiAccent(surface)).show()"))
        assertTrue(src.contains(".editIcon(component)"))
        assertTrue(src.contains(".editGlyph(id)"))
        // No host may resurrect the old embedded sheet: host is accepted and ignored.
        assertTrue(src.contains("retained only for the legacy SettingsPanel caller"))
        assertFalse("must not open the legacy SettingsPanel", src.contains("SettingsPanel("))
        // Shared helper API the two keypad editors consume from this class.
        for (fn in listOf(
            "internal fun applyVisual(", "internal fun pickColor(", "internal fun openWallpaperPicker()",
            "internal fun beginIconImport(", "internal fun beginGlyphImport(", "internal fun writeAsset("
        )) assertTrue("missing VisualEditor helper $fn", src.contains(fn))
    }

    @Test fun oldTouchSheetControlsAndFlowsAreGone() {
        val all = uiSources
        for (token in listOf(
            "SeekBar(", "SwitchCompat(", "GridView(", "AppTileEditor(",
            "Spinner(", "AlertDialog(", "Sheet(", "NumberEdit(", "BaseAdapter",
            "inner class Sheet", "class Sheet("
        )) {
            assertFalse("old touch token must be gone: $token", all.contains(token))
        }
        // No old imports can sneak back in (EditText is only permitted in KeypadIconGridPicker's search bar).
        for (imp in listOf(
            "android.widget.SeekBar", "androidx.appcompat.widget.SwitchCompat",
            "android.widget.GridView", "android.widget.Spinner",
            "zes.grh.ui.settings.NumberEdit", "zes.grh.ui.settings.AppTileEditor"
        )) {
            assertFalse("old touch import must be gone: $imp", all.contains("import $imp"))
        }
        // The only UI references to these top-level flows are KDoc prose, never calls.
        assertFalse(editorSrc.contains("visuals.editIcon("))
        assertFalse(editorSrc.contains("visuals.themeSettings("))
        assertFalse(editorSrc.contains("visuals.iconSettings("))
        // `sheet` (lowercase) must not name a live class/field.
        assertFalse(Regex("\\bvar\\s+openTheme\\b").containsMatchIn(editorSrc))
        assertFalse(editorSrc.contains("openTheme?.refresh"))
        assertFalse(editorSrc.contains("iconPreview?.refresh"))
    }

    // ---------------------------------------------------------------- shared keypad chrome

    @Test fun sharedKeypadChromeAndHardwareKeysAreWired() {
        val src = supportSrc
        assertTrue(src.contains("KeypadDialog(activity, keyConfig, prefs)"))
        assertTrue(src.contains("SoftkeyBarView(activity, prefs)"))
        assertTrue(src.contains("applyTheme(surface, ink, accent)"))
        assertTrue(src.contains("SoftkeyScene.SETTINGS"))
        assertTrue(src.contains("SoftkeyScene.EDITOR"))
        assertTrue(src.contains("dialog.syncSoftkeys("))
        assertTrue(src.contains("dialog.bindSoftkeyBar(softBar)"))
        assertTrue(src.contains("dialog.configureFullscreenWindow(surface)"))
        assertTrue(src.contains("showDialogKeepingBars(dialog)"))
        assertTrue(src.contains("PanelMotion.applyInstant(dialog)"))
        assertTrue(
            "both the list scaffold and the numeric sub-page must animate",
            Regex("PanelMotion\\.applyInstant\\(dialog\\)").findAll(src).count() >= 2
        )
        assertTrue("DialogFocus palette must be shared", src.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue("restrained MD2 focus bar must be used (no thick capsule)", src.contains("DialogFocus.applyRow(holder.root, isFocused, style.palette, 0f, style.density)"))
        assertFalse("must not paint legacy thick focus capsule", src.contains("DialogFocus.focusDrawable("))
        assertFalse("must not paint raw › chevrons", src.contains("text = \"›\""))
        assertTrue("must wire InternalBackdropPolicy", src.contains("InternalBackdropPolicy.resolveTokens("))
        assertTrue("must provide zero-allocation slim MD2 slider", src.contains("class Md2RowSlider"))
        assertTrue("must apply tabular numerals to live values", src.contains("UiTypography.tabular("))
        assertTrue("must style header via shared MD2 typography", src.contains("UiTypography.stylePageTitle("))
        assertTrue(src.contains("DialogFocus.ensureContrast(accent, surface, 4.5)"))
        assertTrue(src.contains("DialogCorners.radiusPx(prefs, density)"))
        assertTrue(src.contains("FOCUS_BLOCK_DESCENDANTS"))
        assertTrue(src.contains("HardwareKeyController.Listener"))
        assertTrue(src.contains("override fun onRepeatStep"))
        assertTrue(src.contains("override fun onShortPress"))
        assertTrue(src.contains("override fun onBackPressed()"))
        assertTrue(src.contains("dialog.onFocusGained"))
        assertTrue(src.contains("dialog.setOnDismissListener"))
        assertTrue(src.contains("dialog.keyController.barrier()"))
        assertTrue(src.contains("rows.moveBy("))
        assertTrue(src.contains("scrollToSelection("))
        assertTrue(src.contains("moveSelection(focused, delta, selectable.size)"))
        assertTrue(src.contains("dialog.refreshWindowCorners()"))
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK", "GarahoKey.SOFT_LEFT_TOP",
            "GarahoKey.SOFT_LEFT_BOTTOM", "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) assertTrue("missing key route: $key", src.contains(key))
        // Numeric sub-page: exact digits + Left/Right/Up/Down stepping, OK/Back, no hint wall.
        assertTrue(src.contains("key.isDigit"))
        assertTrue(src.contains("typeDigit(key.digitValue)"))
        assertFalse("numeric dialog must not render cluttered bottom hint wall", src.contains("ce_number_hint"))
        assertTrue(src.contains("ce_number_range_fmt"))
        assertTrue(src.contains("ce_number_typing"))
        assertTrue(src.contains("ce_soft_ok"))
        assertTrue(src.contains("ce_soft_cancel"))
    }

    // ---------------------------------------------------------------- theme editor coverage

    @Test fun themeEditorKeepsEveryOriginalThemeFeatureAndPrefKey() {
        val src = themeSrc
        // Materials incl. the new first-class Modern theme + all four home polarities.
        assertTrue(src.contains("VisualKeypadModel.themeOrder"))
        assertTrue(src.contains("SettingsText.themeLabel(activity, it)"))
        assertTrue(src.contains("SettingsModel.setTheme(prefs, next)"))
        assertTrue(src.contains("ThemeStateGuard.switchTheme(prefs, FocusAndLayerConfig(prefs), old, next)"))
        assertTrue(src.contains("settings_v2_theme_style"))
        assertTrue(src.contains("settings_v2_theme_home_polarity"))
        assertTrue(src.contains("SettingsModel.darkMode(prefs)"))
        assertTrue(src.contains("SettingsModel.setDarkMode(prefs, darkModes"))
        // Accent: quick palette cycling + keypad colour picker.
        assertTrue(src.contains("R.string.v_accent"))
        assertTrue(src.contains("editor.pickColor("))
        assertTrue(src.contains("applyAccentStep("))
        // Corners: tile radius + independent window/dialog corner 0..32.
        assertTrue(src.contains("R.string.v_corner"))
        assertTrue(src.contains("dialog_radius_heading"))
        assertTrue(src.contains("VisualKeypadModel.Num.TILE_RADIUS"))
        assertTrue(src.contains("VisualKeypadModel.Num.DIALOG_CORNER"))
        assertTrue(src.contains("DialogCorners.setRadiusDp(prefs, value)"))
        // Wallpaper source, image picker, dim, restore system wallpaper.
        assertTrue(src.contains("R.string.v_wall"))
        assertTrue(src.contains("SettingsModel.setWallSource(prefs, wall)"))
        assertTrue(src.contains("SettingsModel.resetWallpaperToSystem(prefs)"))
        assertTrue(src.contains("Backdrop.image(activity, false).isFile"))
        assertTrue(src.contains("editor.openWallpaperPicker()"))
        assertTrue(src.contains("R.string.v_select"))
        assertTrue(src.contains("VisualKeypadModel.Num.WALL_DIM"))
        assertTrue(src.contains("R.string.v_wall_dim"))
        // Surface (Flat/Modern).
        assertTrue(src.contains("settings_theme_surface"))
        assertTrue(src.contains("R.string.v_base"))
        assertTrue(src.contains("R.string.v_face"))
        assertTrue(src.contains("VisualKeypadModel.Num.TILE_ALPHA"))
        assertTrue(src.contains("VisualKeypadModel.flatBasePalette"))
        assertTrue(src.contains("VisualKeypadModel.flatFacePalette"))
        assertTrue(src.contains("VisualKeypadModel.defaultTileAlpha(themeNow())"))
        // Neumorphism base finish, variant, custom base colour + all six light parameters + reset.
        assertTrue(src.contains("settings_theme_lighting"))
        assertTrue(src.contains("R.string.v_neo_base"))
        assertTrue(src.contains("VisualKeypadModel.neoFinishIndex(neo)"))
        assertTrue(src.contains("VisualKeypadModel.neoFromFinish(index)"))
        assertTrue(src.contains("VisualKeypadModel.neoWithVariant(neo, index)"))
        assertTrue(src.contains("VisualKeypadModel.neoCustomBase(neo)"))
        assertTrue(src.contains("VisualKeypadModel.neoBasePalette"))
        assertTrue(src.contains("neoBases[0]"))
        for (spec in listOf("NEO_SHADOW", "NEO_GLOSS", "NEO_OFFSET", "NEO_SOFT", "NEO_ANGLE", "NEO_PRESS")) {
            assertTrue("missing neo spec $spec", src.contains("VisualKeypadModel.Num.$spec"))
        }
        assertTrue(src.contains("R.string.neo_shadow"))
        assertTrue(src.contains("R.string.neo_gloss"))
        assertTrue(src.contains("R.string.v_depth"))
        assertTrue(src.contains("R.string.v_soft"))
        assertTrue(src.contains("R.string.v_angle"))
        assertTrue(src.contains("R.string.v_press"))
        assertTrue(src.contains("R.string.reset_lights"))
        assertTrue(src.contains("Reset.Group.SHADOW"))
        // Glass frost / blur / blur radius / saturation.
        assertTrue(src.contains("settings_theme_frost"))
        assertTrue(src.contains("R.string.v_frost"))
        assertTrue(src.contains("R.string.v_blur"))
        assertTrue(src.contains("R.string.v_blur_radius"))
        assertTrue(src.contains("R.string.v_saturation"))
        for (spec in listOf("GLASS_FROST", "GLASS_BLUR_RADIUS", "GLASS_SATURATION")) {
            assertTrue("missing glass spec $spec", src.contains("VisualKeypadModel.Num.$spec"))
        }
        // Theme reset + shared confirmation popup (no AlertDialog).
        assertTrue(src.contains("R.string.reset_theme"))
        assertTrue(src.contains("Reset.Group.THEME"))
        assertTrue(src.contains("confirmReset {"))
        assertTrue(src.contains("OptionPickerPopup("))
        assertTrue(src.contains("dialog.keyController.barrier()"))
        assertTrue(src.contains("Reset.matches(group, key)"))
        // Reset confirms through the keypad OptionPickerPopup, never Reset.confirm's AlertDialog.
        assertFalse(allUi.contains("Reset.confirm("))
        assertFalse(allUi.contains("Reset.ask("))
    }

    @Test fun themeEditorUsesTheSharedHelpAndKeypadPickers() {
        val src = themeSrc
        assertFalse("theme editor must not show legacy tutorial wall", src.contains("R.string.garaho_font_editor_hint"))
        assertFalse("visual scaffold must not show legacy counter pill", supportSrc.contains("R.string.garaho_font_editor_position"))
        assertTrue(src.contains("R.string.garaho_font_editor_key_back"))
        assertTrue(src.contains("R.string.garaho_font_editor_key_select"))
        assertTrue(src.contains("KeypadVisualNumberDialog("))
        assertTrue(src.contains("activity.getString(titleRes)"))
        assertTrue(src.contains("KeypadVisualRowList.Row"))
        assertTrue(src.contains(": KeypadVisualEditorScreen("))
        assertTrue(src.contains("override fun pageRows()"))
        assertTrue(src.contains("override fun pageSoftkeys()"))
        assertTrue(src.contains("override fun handleSoftkey(key: GarahoKey)"))
    }

    // ---------------------------------------------------------------- icon editor coverage

    @Test fun iconEditorKeepsEveryOriginalIconFeatureAndPrefKey() {
        val src = iconSrc
        // Labels + sizes + live preview.
        assertTrue(src.contains("IconSizePreview(activity, prefs, visuals)"))
        assertTrue(src.contains("preview?.refresh()"))
        assertTrue(src.contains("R.string.v_icons"))
        assertTrue(src.contains("R.string.v_hide"))
        assertTrue(src.contains("R.string.v_size"))
        assertTrue(src.contains("R.string.v_label"))
        assertTrue(src.contains("VisualKeypadModel.Num.ICON_SCALE"))
        assertTrue(src.contains("VisualKeypadModel.Num.ICON_LABEL_SP"))
        assertTrue(src.contains("VisualKeypadModel.labelSizeVisible(labelsVisible)"))
        assertTrue(src.contains("\"labels\""))
        // App icon shadow: toggle + 4 parameters.
        assertTrue(src.contains("R.string.v_icon_shadow"))
        assertTrue(src.contains("\"iconShadow\""))
        for (spec in listOf("ICON_SHADOW_INTENSITY", "ICON_SHADOW_OFFSET", "ICON_SHADOW_SOFT", "ICON_SHADOW_ANGLE")) {
            assertTrue("missing icon shadow spec $spec", src.contains("VisualKeypadModel.Num.$spec"))
        }
        // Icon pack + uniform shape + corner + zoom + tint.
        assertTrue(src.contains("R.string.v_pack"))
        assertTrue(src.contains("R.string.v_system"))
        assertTrue(src.contains("pickPackForSettings()"))
        assertTrue(src.contains("IconPack.discover(activity)"))
        assertTrue(src.contains("R.string.v_uniform"))
        assertTrue(src.contains("R.string.v_shape"))
        assertTrue(src.contains("SettingsModel.ICON_SHAPE_LABEL_KEYS"))
        assertTrue(src.contains("SettingsModel.iconShape(prefs)"))
        assertTrue(src.contains("VisualKeypadModel.iconCornerVisible(uniform, shape)"))
        assertTrue(src.contains("R.string.v_zoom"))
        assertTrue(src.contains("R.string.v_tint"))
        assertTrue(src.contains("VisualKeypadModel.Num.ICON_CORNER"))
        assertTrue(src.contains("VisualKeypadModel.Num.ICON_ZOOM"))
        assertTrue(src.contains("editor.applyVisual(\"shape\", index)"))
        assertTrue(src.contains("toggle(\"uniform\""))
        assertTrue(src.contains("toggle(\"tint\""))
        // Icon cache + reset.
        assertTrue(src.contains("R.string.settings_v2_icon_cache_clear"))
        assertTrue(src.contains("R.string.settings_v2_icon_cache_rebuild"))
        assertTrue(src.contains("visuals.clearIcons()"))
        assertTrue(src.contains("visuals.prewarmIcons("))
        assertTrue(src.contains("Reset.Group.ICONS"))
        assertTrue(src.contains("Reset.matches(group, key)"))
        assertTrue(src.contains("R.string.reset_default"))
        // Tile layout editors replace the touch drag editor.
        assertTrue(src.contains("KeypadTileLayoutEditor("))
        assertTrue(src.contains("RectTileSpec.load(prefs, sizeKey)"))
        assertTrue(src.contains("tile.save(prefs)"))
        assertTrue(src.contains("RectTileSpec.defaultFor(sizeKey).save(prefs)"))
        assertTrue(src.contains("VisualKeypadModel.tileLayoutKeys"))
        for (key in listOf("tile_layout_2x1", "tile_layout_4x2", "tile_layout_1x2", "tile_layout_2x4")) {
            assertTrue("missing tile layout label: $key", src.contains("R.string.$key"))
        }
        assertTrue(src.contains("VisualKeypadModel.TileNum.ICON_SIZE"))
        assertTrue(src.contains("VisualKeypadModel.TileNum.ICON_OPACITY"))
        assertTrue(src.contains("VisualKeypadModel.TileNum.LABEL_SIZE"))
        assertTrue(src.contains("VisualKeypadModel.TileNum.LABEL_OPACITY"))
        assertTrue(src.contains("VisualKeypadModel.TileNum.MAX_LINES"))
        assertTrue(src.contains("VisualKeypadModel.TileChoice.SHOW_ICON"))
        assertTrue(src.contains("VisualKeypadModel.TileChoice.SHOW_LABEL"))
        assertTrue(src.contains("VisualKeypadModel.TileChoice.LABEL_DIRECTION"))
        assertTrue(src.contains("VisualKeypadModel.TileChoice.LABEL_ALIGN"))
        assertTrue(src.contains("VisualKeypadModel.TileChoice.LABEL_WEIGHT"))
        // Both editors and both sub-pickers are instances of the same keypad scaffold.
        assertTrue(iconSrc.contains(": KeypadVisualEditorScreen("))
        assertTrue(iconSrc.contains("KeypadIconGridPicker("))
        assertTrue(iconSrc.contains("KeypadTileLayoutEditor("))
        assertTrue(gridSrc.contains("private fun loadPack()")) // pack + names load asynchronously
        // Softkeys switch between the four rectangular layouts without closing.
        assertTrue(src.contains("switchLayout(-1)"))
        assertTrue(src.contains("switchLayout(1)"))
        assertTrue(src.contains("R.string.garaho_font_editor_key_prev"))
        assertTrue(src.contains("R.string.garaho_font_editor_key_next"))
    }

    @Test fun appIconAndGlyphEditingIsPackImportResetAndKeypadFirst() {
        val src = iconSrc
        // The old `v_choose` sheet becomes a ContextMenuDialog with the same three actions.
        assertTrue(src.contains("ContextMenuDialog("))
        assertTrue(src.contains("activity.getString(R.string.v_choose)"))
        assertTrue(src.contains(".add(activity.getString(R.string.v_from_pack)) { pickPackForIcon(component) }"))
        assertTrue(src.contains("activity.getString(R.string.v_import)"))
        assertTrue(src.contains("activity.getString(R.string.v_reset)"))
        assertTrue(src.contains("confirmPrompt = activity.getString(R.string.reset_question)"))
        assertTrue(src.contains("editor.beginIconImport(component)"))
        assertTrue(src.contains("editor.beginGlyphImport(glyphId)"))
        assertTrue(src.contains("editor.writeAsset { icons.reset(component) }"))
        assertTrue(src.contains("icons.glyphComponent(id)"))
        assertTrue(src.contains("fun editIcon(component: ComponentName)"))
        assertTrue(src.contains("fun editGlyph(id: String)"))
        // Pack list then a full-screen 3×4 real-icon thumbnail grid; D-pad 2D navigation
        // with page jumps; OK applies; Back cancels.
        assertTrue(src.contains("KeypadIconGridPicker("))
        assertTrue(src.contains("IconPack.discover(activity)"))
        assertTrue(src.contains("R.string.v_loading"))
        assertTrue(src.contains("R.string.v_no_pack"))
        assertTrue(gridSrc.contains("IconPack.open(activity, packPackage, true)"))
        assertTrue(gridSrc.contains("R.string.v_no_items"))
        assertTrue(gridSrc.contains("IconGridModel.move("))
        assertTrue(gridSrc.contains("IconGridModel.pageStep("))
        assertTrue(gridSrc.contains("jumpPage(-1)"))
        assertTrue(gridSrc.contains("jumpPage(1)"))
        assertTrue(gridSrc.contains("onPick: (IconPack, String) -> Unit"))
        assertTrue(src.contains("icons.set(component, requireNotNull(pack.drawable(name)))"))
        assertTrue(gridSrc.contains("R.string.v_from_pack"))
        assertTrue(gridSrc.contains("R.string.icon_pack_search_hint"))
        // No old GridView/BaseAdapter remains in this file either.
        assertFalse(src.contains("GridView("))
        assertFalse(src.contains("EditText("))
        assertFalse(src.contains("BaseAdapter"))
    }

    // ---------------------------------------------------------------- SAF / result contract

    @Test fun safRequestCodesAndResultImportContractStayCompatible() {
        val src = editorSrc
        assertTrue(src.contains("private const val WALL = 611"))
        assertTrue(src.contains("private const val ICON = 612"))
        assertTrue(src.contains("private const val DYNAMIC_WALL = 613"))
        assertTrue(src.contains("Intent.ACTION_OPEN_DOCUMENT"))
        assertTrue(src.contains("Intent.CATEGORY_OPENABLE"))
        assertTrue(src.contains("\"*/*\""))
        assertTrue(src.contains("\"image/*\""))
        assertTrue(src.contains("FLAG_GRANT_READ_URI_PERMISSION"))
        assertTrue(src.contains("FLAG_GRANT_PERSISTABLE_URI_PERMISSION"))
        assertTrue(src.contains("a.startActivityForResult(intent, code)"))
        assertTrue(src.contains("takePersistableUriPermission"))
        assertTrue(src.contains("visual.dynamicWallUri"))
        assertTrue(src.contains("visual.wallUri"))
        assertTrue(src.contains("sampled(2160)"))
        assertTrue(src.contains("writeBitmap(Backdrop.image(a, dynamic), requireNotNull(bitmap))"))
        assertTrue(src.contains("transfer.getString(\"glyph\""))
        assertTrue(src.contains("transfer.getString(\"component\""))
        assertTrue(src.contains("visual-picker"))
        assertTrue(src.contains("ComponentName.unflattenFromString(key)"))
        assertTrue(src.contains("icons.importGlyph(glyph, uri)"))
        assertTrue(src.contains("icons.importFile(component, uri)"))
        assertTrue(src.contains("applyVisual(wallKey, 2)"))
        assertTrue(src.contains("visuals.update(reloadIcons = true, repaint = false)"))
        // `result` must remain the public callback Home.onActivityResult(600..699) invokes.
        val resultFn = src.substringAfter("fun result(code: Int, uri: Uri?)")
        assertTrue(resultFn.contains("if (code == ICON)"))
        assertTrue(resultFn.contains("code == WALL || code == DYNAMIC_WALL"))
    }

    @Test fun visualUpdateClassificationKeepsTheOriginalIconAndLightKeys() {
        val src = editorSrc
        for (k in listOf("\"pack\"", "\"shape\"", "\"uniform\"", "\"zoom\"", "\"corner\"", "\"tint\"")) {
            assertTrue("icon-cache reset key missing: $k", src.contains(k))
        }
        assertTrue(src.contains("ICON_RESET_KEYS"))
        assertTrue(src.contains("LIGHT_KEYS"))
        assertTrue(src.contains("visuals.update(resetIcons, !resetIcons && key !in LIGHT_KEYS)"))
        for (k in listOf(
            "\"accent\"", "\"labels\"", "\"labelSp\"", "\"iconScale\"", "\"iconShadow\"",
            "\"wallDim\"", "\"iconShadowIntensity\"", "\"iconShadowOffset\"",
            "\"iconShadowSoft\"", "\"iconShadowAngle\""
        )) assertTrue("light/repaint key missing: $k", src.contains(k))
        assertTrue(src.contains("putInt(\"visual.\$key\""))
        assertTrue(src.contains("putBoolean(\"visual.\$key\""))
        assertTrue(src.contains("putString(\"visual.\$key\""))
    }

    @Test fun everyOldVisualPreferenceKeyIsStillReachable() {
        // Numeric keys come from the shared enum used by both editors.
        val numeric = VisualKeypadModel.Num.entries.map { it.prefKey }.toSet()
        val requiredNumeric = setOf(
            "visual.radius", "dialog.corner", "visual.wallDim", "visual.alpha",
            "visual.shadow", "visual.gloss", "visual.offset", "visual.soft",
            "visual.angle", "visual.press", "visual.frost", "visual.blurRadius",
            "visual.saturation", "visual.iconScale", "visual.labelSp", "visual.zoom",
            "visual.corner", "visual.iconShadowIntensity", "visual.iconShadowOffset",
            "visual.iconShadowSoft", "visual.iconShadowAngle"
        )
        assertTrue("missing numeric keys: ${requiredNumeric - numeric}", numeric.containsAll(requiredNumeric))
        // Remaining (non-numeric) theme/icon keys.
        val all = uiSources
        for (key in listOf(
            "theme", "accent", "wall", "base", "face", "neo", "neoBase",
            "blur", "labels", "iconShadow", "pack", "uniform", "shape", "tint"
        )) {
            assertTrue("non-numeric pref key not referenced: $key", all.contains("\"$key\""))
        }
        assertTrue(themeSrc.contains("SettingsModel.setTheme"))
        assertTrue(themeSrc.contains("SettingsModel.darkMode(prefs)"))
        assertTrue(themeSrc.contains("SettingsModel.setDarkMode(prefs, darkModes"))
        assertTrue(themeSrc.contains("SettingsModel.setWallSource"))
        assertTrue(themeSrc.contains("prefs.getInt(\"visual.wall\""))
        assertTrue(iconSrc.contains("prefs.getString(\"visual.pack\""))
        assertTrue(iconSrc.contains("prefs.getBoolean(\"visual.iconShadow\""))
        assertTrue(iconSrc.contains("prefs.getBoolean(\"visual.labels\""))
        assertTrue(iconSrc.contains("prefs.getBoolean(\"visual.uniform\""))
        // Rectangular tile layouts still use the exact `tile.layout.<size>` JSON prefs
        // (RectTileSpec save/load, no new key names).
        assertTrue(iconSrc.contains("RectTileSpec.load(prefs, sizeKey)"))
        assertTrue(iconSrc.contains("tile.save(prefs)"))
        // The shared dialog corner is written through DialogCorners (resets cornerMode=0).
        assertTrue(themeSrc.contains("DialogCorners.setRadiusDp(prefs, value)"))
        assertTrue(themeSrc.contains("DialogCorners.radiusDp(prefs)"))
    }

    // ---------------------------------------------------------------- resources / hygiene

    @Test fun everyReferencedStringExistsInAllFourteenLocales() {
        val refs = Regex("R\\.string\\.([A-Za-z0-9_]+)")
            .findAll(uiSources).map { it.groupValues[1] }.toSet()
        assertTrue("expected a healthy number of reused resources, got ${refs.size}", refs.size > 60)
        val locales = listOf(
            "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
            "values-vi", "values-mn", "values-ug"
        )
        for (locale in locales) {
            val strings = stringNames(locale)
            val missing = refs - strings
            assertTrue("$locale misses referenced strings: ${missing.take(8)}", missing.isEmpty())
        }
        // The reused keypad label families must be the shared 14-locale files.
        assertTrue(visualFile("src/main/res/values/garaho_font_editor.xml").isFile)
        assertTrue(visualFile("src/main/res/values/garaho_clock_editor.xml").isFile)
    }

    @Test fun newSourcesHaveNoRawEnumNamesCjkOrPlaceholders() {
        for ((name, src) in listOf(
            "VisualEditor.kt" to editorSrc, "KeypadVisualSupport.kt" to supportSrc,
            "KeypadThemeEditor.kt" to themeSrc, "KeypadIconEditor.kt" to iconSrc,
            "VisualKeypadModel.kt" to modelSrc, "KeypadIconGridPicker.kt" to gridSrc,
            "IconGridModel.kt" to gridModelSrc
        )) {
            assertFalse("$name must not leak raw enum .name", Regex("\\.name\\b").containsMatchIn(src))
            assertFalse("$name must not hard-code CJK copy", Regex("[\\u4e00-\\u9fff]").containsMatchIn(src))
            assertFalse("$name has TODO", src.contains("TODO"))
            assertFalse("$name has FIXME", src.contains("FIXME"))
            assertFalse("$name has hard-coded English UI literal 'Cancel'", src.contains("\"Cancel\""))
            assertFalse("$name has hard-coded English UI literal 'Back'", src.contains("\"Back\""))
            assertFalse("$name has a placeholder empty callback", src.contains("{ }"))
        }
        // Locale files are untouched: no new string file was added (14 locales still exist).
        val localeDirs = File(visualFile("src/main/res").absolutePath)
            .listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            .orEmpty().map { it.name }
        assertEquals(14, localeDirs.count { File(File(visualFile("src/main/res").absolutePath, it), "visual.xml").isFile })
        assertEquals(14, localeDirs.count { File(File(visualFile("src/main/res").absolutePath, it), "dark_mode.xml").isFile })
    }

    @Test fun theModelFileIsAndroidFreeAndCoversTheNavigationPolicy() {
        val src = modelSrc
        assertFalse("model must stay pure JVM", src.contains("import android."))
        assertFalse("model must not import Android widgets", src.contains("import android.widget"))
        for (fn in listOf(
            "fun moveSelection(", "fun step(", "fun repeatMultiplier(", "fun repeatStep(",
            "fun themeIndex(", "fun themeAt(", "fun nextTheme(", "fun hasWallpaper(",
            "fun usesSurface(", "fun usesNeo(", "fun usesGlass(", "fun defaultTileAlpha(",
            "fun nextWallSource(", "fun needsWallpaperPicker(", "fun effectiveWallSource(",
            "fun wallDimVisible(", "fun blurRadiusVisible(", "fun neoFinishIndex(",
            "fun neoFromFinish(", "fun neoShowsVariant(", "fun neoVariant(",
            "fun neoWithVariant(", "fun stepIconShape(", "fun iconCornerVisible(",
            "fun labelSizeVisible(", "enum class Num(", "enum class TileNum(",
            "enum class TileChoice("
        )) assertTrue("model missing pure policy: $fn", src.contains(fn))
    }

    // ---------------------------------------------------------------- helpers

    private fun stringNames(locale: String): Set<String> {
        val dir = visualFile("src/main/res/$locale")
        val out = linkedSetOf<String>()
        dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { f ->
            val doc = runCatching { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f) }.getOrNull()
                ?: return@forEach
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                nodes.item(i).attributes?.getNamedItem("name")?.nodeValue?.let { out += it }
            }
        }
        return out
    }

    private companion object {
        /** Locates a repo-relative file whether Gradle starts in Main/app, Main or the workspace. */
        fun visualFile(relativeToMain: String): File {
            val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
            var dir: File? = start
            while (dir != null) {
                for (candidate in listOf(
                    File(dir, relativeToMain),
                    File(dir, "app/$relativeToMain"),
                    File(dir, "Main/$relativeToMain"),
                    File(dir, "Main/app/$relativeToMain")
                )) {
                    if (candidate.exists()) return candidate
                }
                dir = dir.parentFile
            }
            error("Cannot locate $relativeToMain from $start")
        }
    }
}
