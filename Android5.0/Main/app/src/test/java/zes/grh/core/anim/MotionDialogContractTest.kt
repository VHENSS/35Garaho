package zes.grh.core.anim

import zes.grh.core.theme.DialogFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static / resource contract for the MotionDialog rewrite:
 * the embedded surface and both value timelines are gone, no focus-trapping widgets remain,
 * all input routes through KeypadDialog, every row has a localized title and every new string
 * exists in all 14 locale folders.
 */
class MotionDialogContractTest {
    private val dialogSource: String
        get() = MotionDialogTestFiles.file("src/main/java/zes/grh/core/anim/MotionDialog.kt").readText()
    private val modelSource: String
        get() = MotionDialogTestFiles.file("src/main/java/zes/grh/core/anim/MotionListModel.kt").readText()

    private val newKeys = listOf(
        "garaho_motion_hint",
        "garaho_motion_position",
        "garaho_motion_on",
        "garaho_motion_off",
        "garaho_motion_follow_smart",
        "garaho_motion_follow_force",
        "garaho_motion_entrance",
        "garaho_motion_nonhome_open",
        "garaho_motion_nonhome_close",
        "garaho_motion_nonhome_slide_up",
        "garaho_motion_nonhome_slide_down",
        "garaho_motion_nonhome_fade",
        "garaho_motion_nonhome_scale",
        "garaho_motion_nonhome_none",
        "garaho_motion_mask_exit_style",
        "garaho_motion_mask_exit_duration",
        "garaho_motion_mask_exit_status",
        "garaho_motion_mask_exit_none",
        "garaho_motion_mask_exit_fade_out",
        "garaho_motion_mask_exit_slide_top",
        "garaho_motion_mask_exit_slide_bottom",
        "garaho_motion_mask_exit_slide_left",
        "garaho_motion_mask_exit_slide_right",
        "garaho_motion_mask_exit_status_overlay",
        "garaho_motion_mask_exit_status_fallback",
        "garaho_motion_mask_exit_status_instant",
        "garaho_motion_drawer_open_style",
        "garaho_motion_drawer_close_style",
        "garaho_motion_drawer_style_slide_up",
        "garaho_motion_drawer_style_slide_down",
        "garaho_motion_drawer_style_center_scale",
        "garaho_motion_drawer_style_fade",
        "garaho_motion_edit",
        "garaho_motion_apply",
        "garaho_motion_number_hint",
        "garaho_motion_number_range",
        "garaho_motion_number_invalid",
        "garaho_motion_unit_ms",
        "garaho_motion_unit_dp",
        "garaho_motion_reset_confirm",
        "garaho_motion_reset_hint",
        "garaho_motion_open_engine_mode",
        "garaho_motion_close_engine_mode",
        "garaho_motion_engine_mask",
        "garaho_motion_engine_native",
        "garaho_motion_engine_native_hint"
    )

    @Test
    fun embeddedSurfaceAndBothValueTimelinesAreRemoved() {
        for (source in listOf(dialogSource, modelSource)) {
            val lower = source.lowercase()
            assertFalse("embedded surface code must be gone", lower.contains("preview"))
            assertFalse("ValueAnimator must be gone", lower.contains("valueanimator"))
            assertFalse("animator references must be gone", lower.contains("animator"))
            assertFalse("SeekBar focus trap must be gone", lower.contains("seekbar"))
            assertFalse("Spinner focus trap must be gone", lower.contains("spinner"))
            assertFalse("CheckBox rows must be gone", lower.contains("checkbox"))
            assertFalse("touch-first NumberEdit dialog must not be used", source.contains("ui.settings.NumberEdit"))
            assertFalse("touch-first NumberEdit.attach must not be used", source.contains("NumberEdit.attach"))
            assertFalse("raw enum display (`.name`) must not be used", Regex("\\.name\\b").containsMatchIn(source))
            assertFalse("hard-coded CJK copy must not exist in Kotlin", Regex("[\\u4e00-\\u9fff]").containsMatchIn(source))
            assertFalse("no TODOs", source.contains("TODO"))
            assertFalse("no FIXMEs", source.contains("FIXME"))
        }
        assertFalse("the old replay path must be gone", Regex("\\bplay\\s*\\(").containsMatchIn(dialogSource))
        assertFalse("style labels must not be rendered from enum names", dialogSource.contains("MotionStyle"))
        assertFalse("focus fills must not use alpha tints", dialogSource.contains("setAlphaComponent"))
    }

    @Test
    fun rowFocusUsesTheSharedDialogFocusPaletteAndCornerRadius() {
        val src = dialogSource
        assertTrue(src.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(src.contains("DialogFocus.applyRow("))
        assertTrue(src.contains("DialogCorners.radiusPx(prefs, density)"))
        assertTrue(src.contains("DialogFocus.ensureContrast("))
        assertTrue(src.contains("DialogFocus.contentOn("))
        // Same contract as the lead's DialogFocusTest, pinned here for the surfaces this dialog uses.
        val surfaces = listOf(0xFF171A20, 0xFF141518, 0xFF171E28, 0xFF1A1D24).map { it.toInt() }
        val accents = listOf(
            0xFF3B82F6, 0xFFD97706, 0xFF16A34A, 0xFFEC4899, 0xFF8B5CF6, 0xFF7C8797
        ).map { it.toInt() }
        val ink = 0xFFF3F5F8.toInt()
        for (surface in surfaces) for (accent in accents) {
            val palette = DialogFocus.palette(surface, accent, ink, dark = true)
            assertEquals("focus fill must be opaque", 0xFF, (palette.fill ushr 24) and 0xFF)
            assertEquals("focus border must be opaque", 0xFF, (palette.border ushr 24) and 0xFF)
            assertTrue(
                "dark fill must reach 2.0:1 against $surface",
                DialogFocus.contrastRatio(palette.fill, surface) >= DialogFocus.MIN_DARK_FILL_CONTRAST
            )
            assertTrue(
                "dark border must reach 3.0:1 against $surface",
                DialogFocus.contrastRatio(palette.border, surface) >= DialogFocus.MIN_DARK_BORDER_CONTRAST
            )
            assertTrue(
                "focused text must reach 4.5:1",
                DialogFocus.contrastRatio(palette.content, palette.fill) >= DialogFocus.MIN_TEXT_CONTRAST
            )
            assertTrue(
                "focus indicator must reach 3.0:1",
                DialogFocus.contrastRatio(palette.indicator, palette.fill) >= 3.0
            )
            assertTrue(palette.dark)
        }
    }

    @Test
    fun everyKeyRouteGoesThroughKeypadDialogAndTheFullListModel() {
        val src = dialogSource
        assertTrue(src.contains("KeypadDialog("))
        assertTrue(src.contains("HardwareKeyController.Listener"))
        assertTrue(src.contains("dialog.keyController.listener"))
        assertTrue(src.contains("onRepeatStep"))
        assertTrue(src.contains("onShortPress"))
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK", "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_RIGHT_TOP",
            "GarahoKey.SOFT_RIGHT_BOTTOM", "GarahoKey.DIGIT_1", "GarahoKey.DIGIT_2"
        )) {
            assertTrue("missing key route: $key", src.contains(key))
        }
        assertTrue(src.contains("SoftkeyBarView("))
        assertTrue(src.contains("syncSoftkeys"))
        assertTrue(src.contains("SoftkeyLabels("))
        assertTrue(src.contains("scrollToSelected"))
        assertTrue(src.contains("MotionListModel("))
        assertTrue(src.contains("MotionNumberEntry("))
        assertTrue(src.contains("MaskColorPicker.show("))
        assertTrue(src.contains("Reset.matches(Reset.Group.MOTION"))
        assertTrue(src.contains("home.recreate()"))
        assertTrue(src.contains("SettingsHistory.recordCurrent(a)"))
        assertTrue(src.contains("restoreMotionSnapshot("))
        assertTrue(src.contains("persistMotionValues("))
        assertTrue("hang-up must use the rollback path", src.contains("dialog.returnHomeAction = { cancelAndClose() }"))
        assertTrue(src.contains("MotionSpec.FOLLOW_THEME_COLOR"))
        assertTrue(src.contains("MotionSpec.FOLLOW_FORCE"))
        assertTrue(src.contains("NonHomeAppAnim.fromId"))
        assertTrue(src.contains("DrawerAnimStyle.fromId"))
        assertTrue(src.contains("MaskExitStyle.fromId"))
        assertTrue(src.contains("MaskExitPolicy.route("))
        assertTrue(src.contains("MaskExitController.overlayGranted(a)"))
        assertTrue(src.contains("MotionSpec.MAX_MASK_DURATION_MS") || src.contains("motionNumberRange"))
        assertTrue(src.contains("allOffChanged()"))
    }

    @Test
    fun everyOneOfTheThirtyFourRowsHasALocalizedTitleResource() {
        val titles = MotionRowId.values().map { motionRowTitleRes(it) }
        assertEquals(34, titles.size)
        assertEquals("all 34 rows need distinct title resources", 34, titles.toSet().size)
        val src = dialogSource
        for (id in MotionRowId.values()) {
            assertTrue("title mapping missing for $id", src.contains("MotionRowId.${id.name}"))
        }
        // Every R.string reference used by the dialog (including all titles) is localized in all 14 locales.
        // Note: garaho_motion_hint & garaho_motion_position were retired from header per MD2 unification.
        val refs = Regex("R\\.string\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet()
        val retiredHeaderKeys = setOf("garaho_motion_hint", "garaho_motion_position")
        assertTrue(refs.containsAll(newKeys.filterNot { it in retiredHeaderKeys }))
        for (dir in MotionDialogTestFiles.localeDirs) {
            val strings = allStrings(dir)
            for (key in refs) {
                assertTrue("$dir is missing R.string.$key", strings.containsKey(key))
                assertTrue("$dir has an empty $key", strings[key]!!.isNotBlank())
            }
        }
    }

    @Test
    fun fourteenLocaleFilesCarryEveryNewStringWithMatchingPlaceholders() {
        assertEquals(14, MotionDialogTestFiles.localeDirs.size)
        assertEquals(14, MotionDialogTestFiles.localeDirs.toSet().size)

        val baseFile = MotionDialogTestFiles.file("src/main/res/values/garaho_motion_dialog.xml")
        val base = MotionDialogTestFiles.stringResources(baseFile)
        assertEquals(newKeys.toSet(), base.keys)
        assertTrue(base.keys.all { it.startsWith("garaho_motion_") })

        for (dir in MotionDialogTestFiles.localeDirs) {
            val file = MotionDialogTestFiles.file("src/main/res/$dir/garaho_motion_dialog.xml")
            assertTrue("missing $dir/garaho_motion_dialog.xml", file.isFile)
            val text = file.readText(Charsets.UTF_8)
            assertEquals("duplicate/missing <string> in $dir", newKeys.size, Regex("<string ").findAll(text).count())
            val strings = MotionDialogTestFiles.stringResources(file)
            assertEquals("key set mismatch in $dir", newKeys.toSet(), strings.keys)
            for (key in newKeys) {
                val value = strings[key]!!
                assertTrue("empty $key in $dir", value.isNotBlank())
                assertEquals(
                    "placeholder mismatch for $key in $dir",
                    placeholders(base[key]!!),
                    placeholders(value)
                )
            }
        }
        // Spot check that the new copy really is localized rather than copied English.
        assertTrue(MotionDialogTestFiles.stringResources(
            MotionDialogTestFiles.file("src/main/res/values-zh-rCN/garaho_motion_dialog.xml")
        )["garaho_motion_edit"] != base["garaho_motion_edit"])
        assertTrue(MotionDialogTestFiles.stringResources(
            MotionDialogTestFiles.file("src/main/res/values-ja/garaho_motion_dialog.xml")
        )["garaho_motion_apply"] != base["garaho_motion_apply"])
        assertTrue(MotionDialogTestFiles.stringResources(
            MotionDialogTestFiles.file("src/main/res/values-ru/garaho_motion_dialog.xml")
        )["garaho_motion_reset_confirm"] != base["garaho_motion_reset_confirm"])
    }

    @Test
    fun modelStaysPlainJvmWithoutUiImports() {
        val src = modelSource
        assertFalse(src.contains("android.view"))
        assertFalse(src.contains("android.widget"))
        assertFalse(src.contains("android.graphics"))
        assertFalse(src.contains("android.app."))
        assertTrue(src.contains("class MotionListModel"))
        assertTrue(src.contains("class MotionNumberEntry"))
        assertTrue(src.contains("fun motionRows("))
        assertTrue(src.contains("fun motionNonHomeOptions("))
        assertTrue(src.contains("fun motionDrawerOptions("))
        assertTrue(src.contains("fun motionMaskExitOptions("))
        assertTrue(src.contains("fun writeMotionExtras("))
        assertTrue(src.contains("fun persistMotionValues("))
        assertTrue(src.contains("fun restoreMotionSnapshot("))
        assertEquals(34, Regex("MotionRowId\\.[A-Z_]+").findAll(src).map { it.value }.toSet().size)
    }

    @Test
    fun noFakeSwitchesOrPlaceholderCallbacksWereAdded() {
        for (source in listOf(dialogSource, modelSource)) {
            assertFalse(source.contains("TODO"))
            assertFalse(source.contains("FIXME"))
            assertFalse(source.contains("placeholder"))
            assertFalse(Regex("\\{\\s*}").containsMatchIn(source))
            assertFalse(Regex("=\\s*\\{\\s*}").containsMatchIn(source))
        }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    private fun allStrings(localeDir: String): Map<String, String> {
        val resRoot = MotionDialogTestFiles.file("src/main/res/values/garaho_motion_dialog.xml")
            .parentFile!!.parentFile!!
        val dir = File(resRoot, localeDir)
        assertTrue("missing locale directory $localeDir", dir.isDirectory)
        val out = linkedMapOf<String, String>()
        dir.listFiles { f -> f.isFile && f.extension == "xml" }?.sortedBy { it.name }?.forEach { file ->
            out.putAll(MotionDialogTestFiles.stringResources(file))
        }
        return out
    }
}
