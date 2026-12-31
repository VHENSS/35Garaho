package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static / resource contract for the Global Font & Weight screen:
 *  - [FontEditorDialog] is a KeypadDialog + SoftkeyBarView single-column screen using the
 *    shared DialogFocus palette and window-corner radius, with no touch-only widgets;
 *  - every preference route (family, six weights, import 401, resets, 12 roles) exists;
 *  - the new `garaho_font_editor.xml` is present in all 14 locales with identical keys and
 *    placeholders, and every `R.string` reference in the dialog resolves;
 *  - FontManager carries all six VHENSSans weights while the clock order stays 0..4.
 */
class FontEditorContractTest {
    private val dialogSource: String get() = FontEditorTestFiles.file("src/main/java/zes/grh/garaho/FontEditorDialog.kt").readText()
    private val modelSource: String get() = FontEditorTestFiles.file("src/main/java/zes/grh/garaho/FontEditorModel.kt").readText()
    private val fontManagerSource: String get() = FontEditorTestFiles.file("src/main/java/zes/grh/core/theme/FontManager.kt").readText()

    private val newKeys = listOf(
        "title", "hint", "pick_hint", "confirm_hint", "position",
        "section_global", "section_preview", "section_custom", "section_components",
        "family", "weight", "weight_value",
        "weight_0", "weight_1", "weight_2", "weight_3", "weight_4", "weight_5",
        "weight_hint_bundled", "weight_hint_other",
        "family_bundled", "family_system", "family_custom",
        "family_bundled_detail", "family_system_detail", "family_custom_detail",
        "custom_missing_note", "import", "import_note",
        "reset_custom", "restore_defaults", "reset_roles",
        "preview_scope_global", "preview_scope_role", "preview_sample", "preview_sample_ja", "preview_sample_en", "preview_digits",
        "reset_custom_confirm", "reset_custom_confirm_none", "restore_confirm", "reset_roles_confirm",
        "confirm_cancel", "confirm_yes",
        "key_close", "key_back", "key_select", "key_apply", "key_cancel", "key_prev", "key_next",
        "role_title", "reset_custom_done", "restore_done", "reset_roles_done", "roles_summary"
    ).map { "garaho_font_editor_$it" }

    // ---------------------------------------------------------------- one keypad screen

    @Test fun fixedEntrySignatureAndSingleKeypadDialogSurface() {
        val src = dialogSource
        assertTrue(src.contains("package zes.grh.garaho"))
        assertTrue(src.contains("internal class FontEditorDialog("))
        assertTrue(src.contains("private val home: Home"))
        assertTrue(src.contains("private val keyConfig: KeyConfig"))
        assertTrue(src.contains("private val prefs: SharedPreferences = home.p"))
        assertTrue(src.contains("fun show()"))
        assertTrue(src.contains("fun dismiss()"))
        assertTrue(src.contains("KeypadDialog(home, keyConfig, prefs)"))
        assertTrue(src.contains("SoftkeyBarView(home, prefs)"))
        assertTrue(src.contains("SoftkeyScene.SETTINGS"))
        assertTrue(src.contains("SoftkeyLabels("))
        assertTrue(src.contains("syncSoftkeys("))
        assertTrue(src.contains("configureFullscreenWindow(surface)"))
        assertTrue(src.contains("bindSoftkeyBar(softBar)"))
        assertTrue(src.contains("showDialogKeepingBars(dialog)"))
        assertFalse("must not fall back to the old SettingsPanel route", src.contains("SettingsPanel"))
        assertFalse("must not create a nested AlertDialog", src.contains("AlertDialog"))
        assertFalse("must not use Spinner", src.contains("Spinner"))
        assertFalse("must not use SeekBar", src.contains("SeekBar"))
        assertFalse("must not use CheckBox", src.contains("CheckBox"))
        assertFalse("must not use ValueAnimator", src.contains("ValueAnimator"))
        assertFalse("touch-only focus may not be restored", src.contains("restoreFocus"))
    }

    @Test fun deepFocusUsesSharedDialogFocusPaletteAndCornerRadius() {
        val src = dialogSource
        assertTrue(src.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(src.contains("DialogFocus.applyRow("))
        assertTrue(src.contains("DialogFocus.ensureContrast("))
        // App tokens come from InternalBackdropPolicy (Follow-Home + text polarity)
        // rather than the legacy ThemePolarity light/dark-only path.
        assertTrue(src.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue(src.contains("if (followHome) Color.TRANSPARENT else surface"))
        assertTrue(src.contains("translucentBackdrop = followHome"))
        assertFalse("legacy ThemePolarity must be gone", src.contains("ThemePolarity"))
        // Flat borderless preview (no card fill/border).
        assertFalse("preview card border removed", src.contains("cardBorder"))
        assertFalse("preview card stroke removed", src.contains("setStroke("))
        // No legacy glyph markers or position counter; real radio indicator + instant motion.
        assertFalse("no unicode check/arrow glyphs", src.contains("✓") || src.contains("▸"))
        assertTrue("picker selection uses Md2RadioView", src.contains("Md2RadioView"))
        assertTrue("0ms PanelMotion on entry", src.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse("raw window-animation reset replaced by PanelMotion", src.contains("setWindowAnimations(0)"))
        assertFalse("3 / 14 position counter removed", src.contains("garaho_font_editor_position"))
        assertTrue(src.contains("DialogCorners.radiusPx(prefs, density)"))
        assertTrue(src.contains("import zes.grh.core.theme.DialogFocus"))
        assertTrue(src.contains("import zes.grh.core.theme.FontManager"))
        // Focused rows must take both text and fill from the high-contrast palette.
        assertTrue(src.contains("focusPalette.content"))
        assertTrue(src.contains("focusPalette.indicator"))
        assertTrue(src.contains("dangerPalette"))
        assertFalse("ad-hoc alpha focus fill must not replace DialogFocus", src.contains("setAlphaComponent(accent, 62)"))
    }

    @Test fun everyPhysicalKeyRouteIsWired() {
        val src = dialogSource
        assertTrue(src.contains("HardwareKeyController.Listener"))
        assertTrue(src.contains("dialog.keyController.listener"))
        assertTrue(src.contains("override fun onRepeatStep"))
        assertTrue(src.contains("override fun onShortPress"))
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_LEFT_BOTTOM",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) {
            assertTrue("missing key route: $key", src.contains(key))
        }
        assertTrue(src.contains("override fun onBackPressed()"))
        assertTrue(src.contains("dialog.onFocusGained"))
        assertTrue(src.contains("dialog.setOnDismissListener"))
        assertTrue(src.contains("dialog.keyController.barrier()"))
        assertTrue(src.contains("scrollToSelected("))
        assertTrue(src.contains("moveSelection("))
        assertTrue(src.contains("FOCUS_BLOCK_DESCENDANTS"))
        assertFalse("no raw .name enum text", Regex("\\.name\\b").containsMatchIn(src))
        assertFalse("no hard-coded CJK copy", Regex("[\\u4e00-\\u9fff]").containsMatchIn(src))
        assertFalse("no TODO", src.contains("TODO"))
        assertFalse("no FIXME", src.contains("FIXME"))
    }

    @Test fun allFontFeaturesAreWired() {
        val src = dialogSource
        // Global family: bundled / system / imported, and a live re-read after returning from import.
        assertTrue(src.contains("FontEditorModel.familyOptions"))
        assertTrue(src.contains("FontEditorModel.stepFamily"))
        assertTrue(src.contains("FontEditorModel.readFamily"))
        assertTrue(src.contains("FontManager.typefaceFor("))
        assertTrue(src.contains("home.font(value)"))
        // Six weights + immediate reload + explicit non-bundled note.
        assertTrue(src.contains("FontEditorModel.weightFile("))
        assertTrue(src.contains("FontEditorModel.stepWeight"))
        assertTrue(src.contains("FontEditorModel.writeWeight"))
        assertTrue(src.contains("home.loadFont()"))
        assertTrue(src.contains("garaho_font_editor_weight_hint_other"))
        // Import via ACTION_OPEN_DOCUMENT request 401 and the reset / restore procedures.
        assertTrue(src.contains("Intent.ACTION_OPEN_DOCUMENT"))
        assertTrue(src.contains("\"*/*\""))
        assertTrue(src.contains("Intent.CATEGORY_OPENABLE"))
        assertTrue(src.contains("FONT_IMPORT_REQUEST = 401"))
        assertTrue(src.contains("home.startActivityForResult(intent, FONT_IMPORT_REQUEST)"))
        assertTrue(src.contains("FontEditorModel.resetCustomFont(prefs, home.filesDir)"))
        assertTrue(src.contains("FontEditorModel.restoreDefaults(prefs)"))
        assertTrue(src.contains("home.font(0)"))
        // Live preview bound to the focused global/role context.
        assertTrue(src.contains("updatePreview()"))
        assertTrue(src.contains("previewSampleA.typeface = face"))
        assertTrue(src.contains("previewSampleB.typeface = face"))
        assertTrue(src.contains("WidgetFonts.resolve(prefs, role.widget, role.part, globalFace)"))
        assertTrue(src.contains("garaho_font_editor_preview_scope_global"))
        assertTrue(src.contains("garaho_font_editor_preview_scope_role"))
        // Per-component: all 12 roles, cycle + picker + apply + all-follow-global.
        assertTrue(src.contains("WidgetFonts.parts"))
        assertTrue(src.contains("FontEditorModel.roleOption"))
        assertTrue(src.contains("FontEditorModel.stepRoleOption"))
        assertTrue(src.contains("FontEditorModel.writeRoleOption"))
        assertTrue(src.contains("FontEditorModel.resetRoleOptions"))
        assertTrue(src.contains("home.prepare()"))
        assertTrue(src.contains("home.board.invalidate()"))
        // All 12 role labels + the 4 group labels come from the existing widget_fonts resources.
        for (key in listOf(
            "widget_fonts_calendar", "widget_fonts_weather", "widget_fonts_alarm", "widget_fonts_music",
            "widget_fonts_cal_title", "widget_fonts_cal_weekday", "widget_fonts_cal_day", "widget_fonts_cal_agenda",
            "widget_fonts_wx_value", "widget_fonts_wx_city", "widget_fonts_wx_status", "widget_fonts_wx_details",
            "widget_fonts_alarm_time", "widget_fonts_alarm_weekday", "widget_fonts_alarm_countdown",
            "widget_fonts_music_caption"
        )) assertTrue("missing label resource: $key", src.contains("R.string.$key"))
        for (key in listOf(
            "widget_fonts_follow", "widget_fonts_builtin", "widget_fonts_sans",
            "widget_fonts_serif", "widget_fonts_mono", "widget_fonts_imported", "widget_fonts_imported_missing"
        )) assertTrue("missing option label resource: $key", src.contains("R.string.$key"))
    }

    @Test fun livePreviewIsPinnedAndTracksMainFocusAndPickerCandidates() {
        val src = dialogSource
        // The card is pinned between the header and the scrolling list, not scrolled away.
        assertTrue(src.contains("buildPreviewCard(),"))
        assertTrue(src.contains("setMargins(dp(10), dp(4), dp(10), dp(6))"))
        assertTrue(src.contains("previewCard.addView(previewLabel"))
        // Main focus: global family + weight, or the focused per-component role.
        assertTrue(src.contains("WidgetFonts.resolve(prefs, role.widget, role.part, globalFace)"))
        // Picker highlight: candidate family, candidate weight, candidate role face.
        assertTrue(src.contains("FontManager.typefaceFor(option, weight)"))
        assertTrue(src.contains("FontManager.typefaceFor(family, option)"))
        assertTrue(src.contains("roleOptionFace(option, globalFace)"))
        assertTrue(src.contains("previewSampleA.typeface = face"))
        assertTrue(src.contains("previewSampleB.typeface = face"))
        assertTrue(src.contains("previewScope.text = scope"))
        // updateMainHighlight, updatePickerHighlight and updateConfirmHighlight all refresh it.
        assertTrue(Regex("updatePreview\\(\\)").findAll(src).count() >= 4)
        assertTrue(src.contains("garaho_font_editor_section_preview"))
    }

    @Test fun allResourceReferencesResolveInTheBaseLocale() {
        val known = FontEditorTestFiles.allBaseStringNames()
        val used = Regex("R\\.string\\.([A-Za-z0-9_]+)").findAll(dialogSource)
            .map { it.groupValues[1] }.toSet()
        val missing = used - known
        assertTrue("dialog references unknown string resources: $missing", missing.isEmpty())
        val editorKeys = used.filter { it.startsWith("garaho_font_editor_") }.toSet()
        // `garaho_font_editor_position` is retained in the 14 locale files for resource parity,
        // while the UI omits the "3 / 14" position counter and does not reference it.
        assertEquals(newKeys.toSet() - "garaho_font_editor_position", editorKeys)
    }

    // ---------------------------------------------------------------- 14 locales

    @Test fun fourteenLocaleResourceFilesCarryEveryKeyAndMatchingPlaceholders() {
        assertEquals(14, FontEditorTestFiles.localeDirs.size)
        assertEquals(14, FontEditorTestFiles.localeDirs.toSet().size)
        val baseFile = FontEditorTestFiles.file("src/main/res/values/garaho_font_editor.xml")
        val base = FontEditorTestFiles.stringResources(baseFile)
        assertEquals(newKeys.toSet(), base.keys)
        assertTrue(base.keys.all { it.startsWith("garaho_font_editor_") })

        val placeholders = base.mapValues { (_, v) -> FontEditorTestFiles.placeholders(v) }
        for (dir in FontEditorTestFiles.localeDirs) {
            val file = FontEditorTestFiles.file("src/main/res/$dir/garaho_font_editor.xml")
            assertTrue("missing $dir/garaho_font_editor.xml", file.isFile)
            val text = file.readText(Charsets.UTF_8)
            assertEquals("duplicate/missing <string> in $dir", newKeys.size, Regex("<string ").findAll(text).count())
            val strings = FontEditorTestFiles.stringResources(file)
            assertEquals("key set mismatch in $dir", newKeys.toSet(), strings.keys)
            for (key in newKeys) {
                val value = strings[key]!!
                assertTrue("empty $key in $dir", value.isNotBlank())
                assertEquals(
                    "placeholder mismatch for $key in $dir",
                    placeholders[key], FontEditorTestFiles.placeholders(value)
                )
            }
            if (dir != "values") {
                val identical = newKeys.count { strings[it] == base[it] }
                assertTrue(
                    "$dir looks untranslated ($identical identical strings)",
                    identical <= 8
                )
            }
        }
        // Spot-check real localization rather than copied English.
        assertTrue(FontEditorTestFiles.stringResources(
            FontEditorTestFiles.file("src/main/res/values-zh-rCN/garaho_font_editor.xml")
        )["garaho_font_editor_weight_5"] != base["garaho_font_editor_weight_5"])
        assertTrue(FontEditorTestFiles.stringResources(
            FontEditorTestFiles.file("src/main/res/values-ja/garaho_font_editor.xml")
        )["garaho_font_editor_title"] != base["garaho_font_editor_title"])
        assertTrue(FontEditorTestFiles.stringResources(
            FontEditorTestFiles.file("src/main/res/values-ru/garaho_font_editor.xml")
        )["garaho_font_editor_restore_confirm"] != base["garaho_font_editor_restore_confirm"])
        assertTrue(FontEditorTestFiles.stringResources(
            FontEditorTestFiles.file("src/main/res/values-de/garaho_font_editor.xml")
        )["garaho_font_editor_weight_4"] != base["garaho_font_editor_weight_4"])
        // Every locale has exactly six distinct weight names.
        for (dir in FontEditorTestFiles.localeDirs) {
            val strings = FontEditorTestFiles.stringResources(
                FontEditorTestFiles.file("src/main/res/$dir/garaho_font_editor.xml")
            )
            val names = (0..5).map { strings["garaho_font_editor_weight_$it"]!! }
            assertEquals("six weight names in $dir", 6, names.toSet().size)
        }
    }

    // ---------------------------------------------------------------- pure JVM model separation

    @Test fun modelStaysPlainJvmAndOwnsThePreferenceKeys() {
        val src = modelSource
        assertFalse(src.contains("android.view"))
        assertFalse(src.contains("android.widget"))
        assertFalse(src.contains("android.graphics"))
        assertFalse(src.contains("android.app."))
        assertTrue(src.contains("object FontEditorModel"))
        assertTrue(src.contains("const val KEY_FAMILY = \"font\""))
        assertTrue(src.contains("const val KEY_WEIGHT = \"font.weight\""))
        assertTrue(src.contains("const val CUSTOM_FONT_FILE = \"font\""))
        assertTrue(src.contains("fun moveSelection("))
        assertTrue(src.contains("fun stepWeight("))
        assertTrue(src.contains("fun stepFamily("))
        assertTrue(src.contains("fun stepRoleOption("))
        assertTrue(src.contains("fun resetRoleOptions("))
        assertTrue(src.contains("fun resetCustomFont("))
        assertTrue(src.contains("fun restoreDefaults("))
        assertTrue(src.contains("WidgetFonts.key("))
        assertTrue(src.contains("FontManager.GlobalWeights"))
        assertFalse("no raw .name enum text", Regex("\\.name\\b").containsMatchIn(src))
        assertFalse("no hard-coded CJK copy", Regex("[\\u4e00-\\u9fff]").containsMatchIn(src))
        assertFalse("no TODO", src.contains("TODO"))
        assertFalse("no FIXME", src.contains("FIXME"))
    }

    // ---------------------------------------------------------------- FontManager six weights

    @Test fun fontManagerLoadsSixBundledWeightsAndKeepsClockOrder() {
        val src = fontManagerSource
        val files = listOf(
            "VHENSSans-Thin.ttf", "VHENSSans-Light.ttf", "VHENSSans-Regular.ttf",
            "VHENSSans-Medium.ttf", "VHENSSans-Bold.ttf", "VHENSSans-Black.ttf"
        )
        for (file in files) {
            assertTrue("FontManager missing weight $file", src.contains("\"$file\""))
            assertTrue(
                "missing bundled asset $file",
                FontEditorTestFiles.file("src/main/assets/fonts/$file").isFile
            )
        }
        assertTrue(src.contains("object GlobalWeights"))
        assertTrue(src.contains("const val COUNT = 6"))
        assertTrue(src.contains("const val DEFAULT = 2"))
        assertTrue(src.contains("const val CLOCK_COUNT = 5"))
        assertTrue(src.contains("fun clamp("))
        assertTrue(src.contains("fun fileFor("))
        assertTrue(src.contains("fun clockIndex("))
        assertTrue(src.contains("Array<Typeface?>(GlobalWeights.COUNT)"))
        assertTrue(src.contains("fun load(context: Context, mode: Int, weight: Int = GlobalWeights.DEFAULT)"))
        assertTrue(src.contains("fun typefaceFor(mode: Int, weight: Int = GlobalWeights.DEFAULT): Typeface"))
        assertTrue(src.contains("fun bundledFor(weightIndex: Int): Typeface?"))
        // Clock order must never use the six-step clamp (Black is global index 5 only).
        val bundledFor = src.substringAfter("fun bundledFor(weightIndex: Int): Typeface?")
            .substringBefore("\n\n")
        assertTrue(bundledFor.contains("GlobalWeights.clockIndex(weightIndex)"))
        assertFalse(bundledFor.contains("GlobalWeights.clamp("))
        // Legacy two-argument call remains source-compatible via the default weight.
        assertTrue(src.contains("weight: Int = GlobalWeights.DEFAULT"))
    }

    @Test fun importAndResetPreferenceKeysStayTheLegacyContract() {
        val dialog = dialogSource
        assertTrue(dialog.contains("home.filesDir"))
        assertTrue(dialog.contains("FontEditorModel.resetCustomFont"))
        assertTrue(dialog.contains("FontEditorModel.restoreDefaults"))
        // "Restore default fonts" keeps per-component overrides; only the global keys clear.
        val model = modelSource
        val restore = model.substringAfter("fun restoreDefaults(prefs: SharedPreferences)")
            .substringBefore("}\n}")
        assertTrue(restore.contains("remove(KEY_FAMILY)"))
        assertTrue(restore.contains("remove(KEY_WEIGHT)"))
        assertFalse("restoreDefaults must not wipe widgets.font.* keys", restore.contains("roles"))
    }
}

/** Locates sources/resources whether Gradle starts tests from Main/app, Main or the workspace. */
private object FontEditorTestFiles {
    fun file(relativeToMain: String): File {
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

    fun stringResources(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        return Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    fun allBaseStringNames(): Set<String> {
        val dir = file("src/main/res/values")
        val names = linkedSetOf<String>()
        dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { f ->
            names += stringResources(f).keys
        }
        return names
    }

    val localeDirs = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de", "values-es",
        "values-fr", "values-ru", "values-vi"
    )
}
