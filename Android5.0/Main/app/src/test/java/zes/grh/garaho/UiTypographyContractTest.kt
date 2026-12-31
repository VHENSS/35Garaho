package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contract for the restrained classic tile-interface-inspired type hierarchy shared by
 * the Settings hub, the full-screen choice page, keypad context menus and the widget editors.
 *
 * The KYF42 screen is only 320dp wide: the hierarchy must stay close to the existing Settings
 * density (title 22–24sp, section 12–13sp, row 15–16sp, value/hint 12–14sp) and screens must not
 * re-introduce one-off raw sp values or decorative rounded cards.
 */
class UiTypographyContractTest {
    private fun locate(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun src(relativeToMain: String): String = locate(relativeToMain).readText()

    /**
     * Strips comments and string literals so absence checks cannot trip on documentation.
     * Implemented as a linear scan: regex `.*?` over the 160k+ Settings source overflows the
     * JVM regex stack.
     */
    private fun codeOnly(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var block = false
        var line = false
        var string = false
        while (i < text.length) {
            val c = text[i]
            val n = if (i + 1 < text.length) text[i + 1] else '\u0000'
            if (line) {
                if (c == '\n') { line = false; out.append('\n') }
                i++
            } else if (block) {
                if (c == '*' && n == '/') { block = false; i += 2 } else i++
            } else if (string) {
                if (c == '\\') i += 2 else { if (c == '"') string = false; i++ }
            } else if (c == '/' && n == '/') {
                line = true; i += 2
            } else if (c == '/' && n == '*') {
                block = true; i += 2
            } else if (c == '"') {
                string = true; i++
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }

    /** The keypad UI files explicitly covered by the task. */
    private val targetScreens = listOf(
        "src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt",
        "src/main/java/zes/grh/garaho/OptionPickerPopup.kt",
        "src/main/java/zes/grh/garaho/ContextMenuDialog.kt",
        "src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt",
        "src/main/java/zes/grh/widget/calendar/CalendarSettings.kt",
        "src/main/java/zes/grh/widget/alarm/AlarmSettings.kt",
        "src/main/java/zes/grh/widget/weather/WeatherEditor.kt",
        "src/main/java/zes/grh/widget/weather/WeatherKeypadDialogs.kt",
        "src/main/java/zes/grh/widget/controls/Controls.kt",
        "src/main/java/zes/grh/widget/clock/ClockEditor.kt",
        "src/main/java/zes/grh/widget/clock/ClockEditorDialogs.kt"
    )

    @Test fun typeScaleIsRestrainedForThe320dpKeypadScreen() {
        assertEquals(22f, UiTypography.PAGE_TITLE_SP, 0.001f)
        assertTrue("page title 22–24sp", UiTypography.PAGE_TITLE_SP in 22f..24f)
        assertTrue("section label 12–13sp", UiTypography.SECTION_SP in 12f..13f)
        assertTrue("row/body 15–16sp", UiTypography.ROW_SP in 15f..16f)
        assertTrue("value 12–14sp", UiTypography.VALUE_SP in 12f..14f)
        assertTrue("hint 12–14sp", UiTypography.HINT_SP in 12f..14f)
        assertTrue("numeric readout stays restrained", UiTypography.DISPLAY_SP in 22f..26f)
        assertTrue("caption / button never outgrow row text",
            UiTypography.CAPTION_SP <= UiTypography.VALUE_SP && UiTypography.BUTTON_SP <= UiTypography.ROW_SP)
        assertTrue("one clear descending hierarchy",
            UiTypography.SECTION_SP < UiTypography.VALUE_SP &&
                UiTypography.VALUE_SP < UiTypography.ROW_SP &&
                UiTypography.ROW_SP < UiTypography.PAGE_TITLE_SP)
        assertEquals(0.04f, UiTypography.SECTION_TRACKING, 0.0001f)
        // The helper face is the shared bold heading, never a hard-coded 28sp banner. The
        // Typeface itself is Android-only, so the JVM contract checks the source token instead.
        assertTrue(src("src/main/java/zes/grh/garaho/UiTypography.kt").contains("fun headingFace("))
    }

    @Test fun everyKeypadScreenUsesTheSharedTypeScaleInsteadOfRawSpValues() {
        for (path in targetScreens) {
            val name = path.substringAfterLast('/')
            val raw = src(path)
            val code = codeOnly(raw)
            assertTrue("$name missing shared type tokens", raw.contains("UiTypography."))
            assertTrue("$name missing 22sp page title token", raw.contains("UiTypography.PAGE_TITLE_SP"))
            assertTrue("$name missing shared bold heading face", raw.contains("UiTypography.headingFace"))
            assertTrue("$name missing row/body token", raw.contains("UiTypography.ROW_SP") || raw.contains("textSize = fontSp"))
            if (name != "OptionPickerPopup.kt") {
                assertTrue("$name missing secondary text token",
                    raw.contains("UiTypography.VALUE_SP") || raw.contains("UiTypography.HINT_SP") ||
                        raw.contains("UiTypography.BUTTON_SP") || raw.contains("UiTypography.SECTION_SP") ||
                        raw.contains("UiTypography.DISPLAY_SP"))
            }
            // No screen may reintroduce a one-off numeric textSize literal (fonts only via tokens,
            // the user's font.settings preference, or canvas Paint scaling).
            val literal = Regex("""(?<![.\w])textSize\s*=\s*\d""")
            assertFalse("$name has a raw textSize literal", literal.containsMatchIn(code))
        }
    }

    @Test fun calendarSubDialogsUseTheSamePageTitleAndBodyScale() {
        for (path in listOf(
            "src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt",
            "src/main/java/zes/grh/widget/calendar/CalendarHolidayDialog.kt"
        )) {
            val raw = src(path)
            val code = codeOnly(raw)
            val name = path.substringAfterLast('/')
            assertTrue("$name missing page title token", raw.contains("textSize = UiTypography.PAGE_TITLE_SP"))
            assertTrue("$name missing shared heading face", raw.contains("UiTypography.headingFace"))
            assertTrue("$name missing hint token", raw.contains("UiTypography.HINT_SP"))
            assertFalse("$name has a raw textSize literal",
                Regex("""(?<![.\w])textSize\s*=\s*\d""").containsMatchIn(code))
        }
        // The holiday text field uses the shared row/body size, not a one-off 16sp literal.
        val holiday = src("src/main/java/zes/grh/widget/calendar/CalendarHolidayDialog.kt")
        assertTrue(holiday.contains("textSize = UiTypography.ROW_SP"))
        // The numeric value readout stays at the restrained 26sp display token (was 34sp).
        val number = src("src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt")
        assertTrue(number.contains("textSize = UiTypography.DISPLAY_SP"))
        assertFalse(number.contains("textSize = 34f"))
    }

    @Test fun settingsHubUsesRestrainedPageTitleSectionAndTextHierarchy() {
        val settings = src("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        assertTrue("settings page title is the shared 22sp token", settings.contains("textSize = UiTypography.PAGE_TITLE_SP"))
        assertTrue("settings section headers use the shared section token", settings.contains("textSize = UiTypography.SECTION_SP"))
        assertTrue("settings section tracking is shared", settings.contains("letterSpacing = UiTypography.SECTION_TRACKING"))
        assertTrue("settings header uses the shared bold heading face", settings.contains("typeface = UiTypography.headingFace()"))
        assertTrue("settings row text stays driven by font.settings",
            settings.contains("val fontSp = prefs.getInt(\"font.settings\", UiTypography.ROW_SP.roundToInt())"))
        assertTrue("settings value step is capped in the 12–14sp band",
            settings.contains("(fontSp - 2.5f).coerceIn(UiTypography.HINT_SP, 14f)"))
        assertTrue("settings notes use the 12sp hint token", settings.contains("textSize = UiTypography.HINT_SP"))
        assertFalse("old 20sp raw header literal is gone", settings.contains("textSize = 20f"))
        assertFalse("old 11.5sp raw section literal is gone", settings.contains("textSize = 11.5f"))
        assertFalse("old 10.5sp raw note literal is gone", settings.contains("textSize = 10.5f"))
    }

    @Test fun optionPickerIsAFullScreenSettingsStyleChoicePage() {
        val picker = src("src/main/java/zes/grh/garaho/OptionPickerPopup.kt")
        // Flat full-screen page instead of the old centred rounded MD2 card.
        assertTrue("full-screen window configuration", picker.contains("dialog.configureFullscreenWindow(effSurface)"))
        assertTrue("panel motion applied", picker.contains("PanelMotion.applyInstant(dialog)"))
        assertTrue("bound softkey bar", picker.contains("SoftkeyBarView(activity, prefs)") && picker.contains("bindSoftkeyBar(soft)"))
        assertTrue("select / cancel softkey labels reused", picker.contains("R.string.gui_s_397") && picker.contains("R.string.gui_s_007"))
        assertFalse("no dim scrim", picker.contains("0x52000000"))
        assertFalse("no elevation", picker.contains("elevation ="))
        assertFalse("no rounded modal card", picker.contains("cornerRadius"))
        assertFalse("no legacy dim flag", picker.contains("FLAG_DIM_BEHIND"))
        assertFalse("no centred floating wrap", picker.contains("FrameLayout"))
        // Settings main page structure: full-width rows, whitespace separation, tonal highlight + custom vector MD2 radio.
        assertFalse("no row hairlines or title divider", picker.contains("dividerColor") || picker.contains("LayoutParams(-1, dp(1)"))
        assertTrue("same tonal wash as Settings focused rows",
            picker.contains("setAlphaComponent(effAccent, if (dark) 44 else 28)"))
        assertTrue("selected indicator bar", picker.contains("indicatorViews") && picker.contains("LinearLayout.LayoutParams(dp(3), dp(24))"))
        assertTrue("custom vector MD2 radio control", picker.contains("Md2RadioView("))
        assertFalse("no fake Unicode radio glyphs", picker.contains("\"●\"") || picker.contains("\"○\""))
        assertTrue("page title token", picker.contains("textSize = UiTypography.PAGE_TITLE_SP"))
        assertTrue("row label token", picker.contains("textSize = UiTypography.ROW_SP"))
        assertTrue("52dp Settings-aligned row height (matches ContextMenu; top/bottom air = 16dp keyline)", picker.contains("minimumHeight = dp(52)"))
        assertTrue("16dp page keyline", picker.contains("setPadding(dp(16), dp(12), dp(16), dp(10))"))
    }

    @Test fun optionPickerApiKeyboardContractAndCallersArePreserved() {
        val picker = src("src/main/java/zes/grh/garaho/OptionPickerPopup.kt")
        for (token in listOf(
            "object OptionPickerPolicy",
            "fun onOk(popupEnabled: Boolean, isEnumChoice: Boolean, isToggle: Boolean)",
            "fun onLeftRight(hasStep: Boolean)",
            "fun shouldShowPopup(popupEnabled: Boolean, optionCount: Int)",
            "fun move(current: Int, delta: Int, count: Int)",
            "fun digitIndex(digit: Int, count: Int)",
            "internal class OptionPickerPopup(",
            "private val swatchColors: IntArray? = null",
            "private val onDismiss: () -> Unit = {}",
            "private val onSelect: (Int) -> Unit",
            "repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)",
            "OptionPickerPolicy.move(selected, delta, options.size)",
            "OptionPickerPolicy.digitIndex(key.digitValue, options.size)",
            "GarahoKey.OK -> { choose(selected); return true }",
            "onSelect(chosen)"
        )) assertTrue("picker lost contract token: $token", picker.contains(token))
        // Every existing caller still opens the same class (Settings, sub-grid editor, color editor).
        val callers = listOf(
            "src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt",
            "src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt",
            "src/main/java/zes/grh/garaho/KeypadColorEditor.kt"
        )
        for (path in callers) {
            assertTrue("caller lost OptionPickerPopup(): $path", src(path).contains("OptionPickerPopup("))
        }
    }

    @Test fun decorativeCardsAreFlattenedWhilePreviewCanvasesAndFocusStay() {
        // Controls: the old rounded preview card is now a flat Settings-style section, but the
        // WYSIWYG preview canvas and the shared focus row remain.
        val controls = src("src/main/java/zes/grh/widget/controls/Controls.kt")
        assertFalse("controls preview card corner removed", controls.contains("cardCorner"))
        assertFalse("controls preview card fill removed", controls.contains("cardFill"))
        assertTrue("controls preview canvas kept", controls.contains("private inner class PreviewBoard"))
        assertTrue("controls preview still invalidates live", controls.contains("previewBoard.invalidate()"))
        assertTrue("controls rows still use shared focus", controls.contains("DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, d)"))
        assertFalse("no GradientDrawable card background in Controls", controls.contains("GradientDrawable"))

        // Weather: report / text preview strips are flat now, while badge and preview canvas stay.
        val weather = src("src/main/java/zes/grh/widget/weather/WeatherEditor.kt")
        assertFalse("weather report block rounded corner removed", weather.contains("cornerRadius = focusCorner(10)"))
        val weatherDialogs = src("src/main/java/zes/grh/widget/weather/WeatherKeypadDialogs.kt")
        assertFalse("weather text preview strip rounded corner removed", weatherDialogs.contains("cornerRadius = style.focusCorner(10)"))
        assertTrue("weather layout preview API kept", src("src/main/java/zes/grh/widget/weather/WeatherPreviewView.kt").contains("class WeatherPreviewView"))

        // Editors keep DialogFocus for selectable rows and full-screen window config.
        for (path in listOf(
            "src/main/java/zes/grh/widget/calendar/CalendarSettings.kt",
            "src/main/java/zes/grh/widget/alarm/AlarmSettings.kt",
            "src/main/java/zes/grh/widget/weather/WeatherEditor.kt",
            "src/main/java/zes/grh/widget/controls/Controls.kt",
            "src/main/java/zes/grh/widget/clock/ClockEditor.kt"
        )) {
            val raw = src(path)
            assertTrue("$path keeps DialogFocus row contrast", raw.contains("DialogFocus.applyRow"))
            assertTrue("$path keeps full-screen window", raw.contains("configureFullscreenWindow("))
        }
    }
}
