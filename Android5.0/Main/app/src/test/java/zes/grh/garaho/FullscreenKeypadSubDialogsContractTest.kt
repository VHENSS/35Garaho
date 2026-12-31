package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Full-screen contract for the numeric / text / choice / confirm keypad sub-pages.
 *
 * The editor sub-dialogs used to be a centred 90%-wide, rounded, wrap-content floating window
 * over a dimmed parent. They now share the Settings page composition: one flat surface,
 * [KeypadDialog.configureFullscreenWindow], a 22sp page title, a bound [SoftkeyBarView] and
 * the shared [PanelMotion] transition. This source contract locks that in and also proves the
 * D-pad / digit input handlers were left untouched while the window chrome was converted.
 */
class FullscreenKeypadSubDialogsContractTest {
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

    private fun count(text: String, token: String): Int {
        var from = 0
        var n = 0
        while (true) {
            val at = text.indexOf(token, from)
            if (at < 0) return n
            n++
            from = at + token.length
        }
    }

    /**
     * PanelMotion call count for a dialog file: the manual open/close pair
     * (`PanelMotion.apply(dialog, prefs)`) and the immediate-entry helper
     * (`PanelMotion.applyInstant(dialog)`) are both shared PanelMotion transitions.
     */
    private fun panelMotionCalls(text: String): Int =
        count(text, "PanelMotion.apply(") + count(text, "PanelMotion.applyInstant(")

    /** Slice one dialog / function body so assertions cannot be satisfied by a sibling page. */
    private fun segment(relativeToMain: String, startMarker: String, endMarker: String): String {
        val text = src(relativeToMain)
        val start = text.indexOf(startMarker)
        assertTrue("$startMarker missing from $relativeToMain", start >= 0)
        val end = text.indexOf(endMarker, start + startMarker.length)
        assertTrue("$endMarker missing after $startMarker in $relativeToMain", end >= 0)
        return text.substring(start, end)
    }

    /**
     * Every KeypadDialog constructed by these editor files is a full-screen Settings-style page:
     * one configureFullscreenWindow, one bound softkey bar and one PanelMotion call per window.
     */
    private val subDialogFiles = listOf(
        "src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt",
        "src/main/java/zes/grh/widget/weather/WeatherKeypadDialogs.kt",
        "src/main/java/zes/grh/widget/clock/ClockEditorDialogs.kt",
        "src/main/java/zes/grh/widget/calendar/CalendarHolidayDialog.kt",
        "src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt"
    )

    /** Parent editors whose own dialog must keep the same chrome. */
    private val editorScreens = listOf(
        "src/main/java/zes/grh/widget/calendar/CalendarSettings.kt",
        "src/main/java/zes/grh/widget/alarm/AlarmSettings.kt",
        "src/main/java/zes/grh/widget/weather/WeatherEditor.kt",
        "src/main/java/zes/grh/widget/controls/Controls.kt",
        "src/main/java/zes/grh/widget/clock/ClockEditor.kt"
    )

    @Test
    fun everyEditorSubDialogIsAFullScreenSettingsPage() {
        for (path in subDialogFiles) {
            val name = path.substringAfterLast('/')
            val text = src(path)
            val dialogs = count(text, "KeypadDialog(")
            assertTrue("$name should construct at least one KeypadDialog", dialogs > 0)
            assertEquals(
                "$name must configure every KeypadDialog as full screen",
                dialogs, count(text, "configureFullscreenWindow(")
            )
            assertEquals(
                "$name must give every full-screen sub-page its own SoftkeyBarView",
                dialogs, count(text, "SoftkeyBarView(")
            )
            assertEquals(
                "$name must bind every SoftkeyBarView to its dialog",
                dialogs, count(text, "bindSoftkeyBar(")
            )
            assertEquals(
                "$name must apply PanelMotion to every full-screen sub-page",
                dialogs, panelMotionCalls(text)
            )
            // No centred rounded floating window, dim scrim, old dialog theme or wrap-content
            // 90%-wide layout may come back for a keypad sub-page.
            assertFalse("$name still uses the floating rounded window path", text.contains("applyFloatingWindowCorners("))
            assertFalse("$name still forces a legacy floating dialog theme", text.contains("Theme_DeviceDefault_Dialog_NoActionBar"))
            assertFalse("$name still sets a wrap-content window layout", Regex("""setLayout\([^\n]*WRAP_CONTENT""").containsMatchIn(text))
            assertFalse("$name still sets a dim amount", text.contains("setDimAmount("))
            // Shared Settings typography: 22sp page title on the bold heading face.
            assertTrue("$name missing 22sp page title token", text.contains("UiTypography.PAGE_TITLE_SP"))
            assertTrue("$name missing shared heading face", text.contains("UiTypography.headingFace"))
            // Flat surface, not a card: the full-screen root paints the page surface directly.
            assertTrue("$name missing flat surface background", text.contains("setBackgroundColor(style.surface)") ||
                text.contains("setBackgroundColor(surfaceColor)") || text.contains("setBackgroundColor(background)") ||
                text.contains("setBackgroundColor(pageBackground)"))
        }
    }

    @Test
    fun parentEditorsKeepTheirFullScreenWindowAndPanelMotion() {
        for (path in editorScreens) {
            val name = path.substringAfterLast('/')
            val text = src(path)
            val dialogs = count(text, "KeypadDialog(")
            assertTrue("$name should construct a KeypadDialog", dialogs > 0)
            assertEquals("$name configureFullscreenWindow count", dialogs, count(text, "configureFullscreenWindow("))
            assertEquals("$name PanelMotion count", dialogs, panelMotionCalls(text))
            assertFalse("$name reintroduced a floating dialog", text.contains("applyFloatingWindowCorners("))
            assertTrue("$name missing 22sp page title", text.contains("UiTypography.PAGE_TITLE_SP"))
        }
    }

    @Test
    fun clockGeometryDialogIsNoLongerABottomSheet() {
        val path = "src/main/java/zes/grh/widget/clock/ClockEditorDialogs.kt"
        val geometry = segment(path, "internal class ClockGeometryDialog(", "internal class ClockTextDialog(")
        for (token in listOf(
            "dialog.configureFullscreenWindow(style.surface)",
            "dialog.bindSoftkeyBar(soft)",
            "PanelMotion.applyInstant(dialog)",
            "SoftkeyBarView(activity, style.prefs)",
            "UiTypography.PAGE_TITLE_SP",
            "DialogFocus.applyRow",
            "ClockDialogButtons.confirmRow",
            "dialog.returnHomeAction = { cancelOrClear() }"
        )) assertTrue("ClockGeometryDialog lost full-screen token: $token", geometry.contains(token))
        // The old bottom-docked 62%-height, 90%-dim, wrap-width sheet is gone completely.
        for (forbidden in listOf(
            "applyFloatingWindowCorners(",
            "setGravity(Gravity.BOTTOM)",
            "setDimAmount(",
            "0.62f",
            "setLayout(ViewGroup.LayoutParams.MATCH_PARENT"
        )) assertFalse("ClockGeometryDialog still contains floating-sheet code: $forbidden", geometry.contains(forbidden))
        // Transactional editing semantics stay exactly as before.
        for (token in listOf(
            "model.commitUndoBefore(before)",
            "model.restore(before)",
            "applyTypedOrFinish()",
            "finishFromButton()",
            "cancelFromButton()",
            "cancelOrClear()",
            "model.adjustGeometry(field, delta, repeatCount)",
            "model.setGeometry(field, parsed)"
        )) assertTrue("ClockGeometryDialog lost editing logic: $token", geometry.contains(token))
    }

    @Test
    fun subGridNumericPagesAreFullScreenAndKeepTheirInputLogic() {
        val path = "src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt"
        val textSize = segment(path, "private fun openPartTextSizeEditor(", "private fun openMusicCoverRadiusPicker(")
        val integer = segment(path, "private fun openKeypadIntegerEditor(", "private fun openWidgetPaddingMenu(")
        for ((name, body) in listOf("text size" to textSize, "integer" to integer)) {
            assertTrue("$name page must configure a full-screen window",
                body.contains("dlg.configureFullscreenWindow(surfaceColor)"))
            assertTrue("$name page must bind a SoftkeyBarView",
                body.contains("SoftkeyBarView(activity, prefs)") && body.contains("dlg.bindSoftkeyBar(soft)"))
            assertTrue("$name page must apply PanelMotion", body.contains("PanelMotion.applyInstant(dlg)"))
            assertTrue("$name page must keep the 22sp page title", body.contains("UiTypography.PAGE_TITLE_SP"))
            assertTrue("$name page must use the shared heading face", body.contains("UiTypography.headingFace"))
            assertTrue("$name page must keep the full-width flat title keyline",
                body.contains("setPadding(dp(16), dp(12), dp(16), dp(4))"))
            assertFalse("$name page must not use floating rounded corners", body.contains("applyFloatingWindowCorners("))
            assertFalse("$name page must not use the old 90%-wide floating layout", body.contains("0.9f"))
            assertFalse("$name page must not set a wrap-content window height",
                Regex("""setLayout\([^\n]*WRAP_CONTENT""").containsMatchIn(body))
        }

        // Exact numeric input behaviour is intentionally unchanged.
        for (token in listOf(
            "GarahoKey.DPAD_UP -> { adjust(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1); true }",
            "GarahoKey.DPAD_DOWN -> { adjust(-(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1)); true }",
            "GarahoKey.DPAD_LEFT -> { backspace(); true }",
            "GarahoKey.STAR -> { buffer = \"\"; render(); true }",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { dlg.dismiss(); true }",
            "settings_v2_num_dialog_current",
            "settings_v2_num_dialog_range",
            "settings_v2_num_dialog_invalid",
            "settings_v2_num_dialog_hint"
        )) assertTrue("text-size editor lost input contract: $token", textSize.contains(token))

        for (token in listOf(
            "GarahoKey.POUND -> { toggleSign(); true }",
            "GarahoKey.STAR -> { buffer = \"\"; negative = false; render(); true }",
            "GarahoKey.DPAD_LEFT -> { backspace(); true }",
            "val maxDigits = maxOf(abs(min), abs(max)).toString().length.coerceAtLeast(1)",
            "onApply(v.coerceIn(min, max))",
            "settings_v2_num_dialog_current",
            "settings_v2_num_dialog_range",
            "settings_v2_num_dialog_invalid",
            "settings_v2_num_dialog_hint"
        )) assertTrue("integer editor lost input contract: $token", integer.contains(token))
    }

    @Test
    fun textAndChoiceSubPagesKeepTheirKeyboardLogic() {
        val weather = src("src/main/java/zes/grh/widget/weather/WeatherKeypadDialogs.kt")
        for (token in listOf(
            "internal class WeatherChoiceDialog(",
            "internal class WeatherTextDialog(",
            "WeatherKeypadModel.wrap(selected, delta, items.size)",
            "WeatherKeypadTextModel(initial, maxLength)",
            "GarahoKey.DPAD_LEFT ->",
            "GarahoKey.DPAD_UP ->",
            "GarahoKey.SOFT_LEFT_TOP ->",
            "GarahoKey.SOFT_RIGHT_TOP ->",
            "model.cycleMode(1)",
            "model.tapDigit(value)",
            "model.apply()"
        )) assertTrue("Weather sub-dialog lost keyboard contract: $token", weather.contains(token))

        val holiday = src("src/main/java/zes/grh/widget/calendar/CalendarHolidayDialog.kt")
        for (token in listOf(
            "CalendarEditorModel.holidayError(text)",
            "event.keyCode == KeyEvent.KEYCODE_BACK",
            "logical == GarahoKey.SOFT_LEFT_TOP ->",
            "input.dispatchKeyEvent(event)",
            "dialog.rawKeyInterceptor = { event ->",
            "dialog.configureFullscreenWindow(style.surface)",
            "PanelMotion.applyInstant(dialog)"
        )) assertTrue("CalendarHolidayDialog lost keyboard/validation contract: $token", holiday.contains(token))

        val clockText = segment(
            "src/main/java/zes/grh/widget/clock/ClockEditorDialogs.kt",
            "internal class ClockTextDialog(", "internal object ClockDialogButtons"
        )
        for (token in listOf(
            "ClockEditorPatterns.isValid",
            "input.dispatchKeyEvent(event)",
            "dialog.rawKeyInterceptor = { event ->",
            "dialog.configureFullscreenWindow(style.surface)",
            "PanelMotion.applyInstant(dialog)"
        )) assertTrue("ClockTextDialog lost input contract: $token", clockText.contains(token))
    }

    @Test
    fun noEditorOrWidgetFileStillUsesTheFloatingWindowPath() {
        val grhRoot = locate("src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt").parentFile!!.parentFile!!
        assertTrue("expected src/main/java/zes/grh root", grhRoot.name == "grh")
        val sources = grhRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val floating = sources.filter { it.readText().contains("applyFloatingWindowCorners(") }
        val names = floating.map { it.name }.toSet()
        // Legacy floating-dialog exceptions kept for compatibility until migrated to full-screen chrome.
        val allowedFloatingCallers = setOf("KeypadDialog.kt", "GarahoHomeCoordinator.kt", "GarahoSettingsScreen.kt")
        assertTrue(
            "A new floating KeypadDialog appeared outside the allowed exceptions: ${names - allowedFloatingCallers}",
            names.all { it in allowedFloatingCallers }
        )
        assertTrue(
            "No widget/ or editor KeypadDialog may keep the floating rounded window",
            floating.none { it.path.contains("/widget/") || it.name == "KeypadSubGridEditorDialog.kt" }
        )
        // And every file that builds a KeypadDialog in widget/ now configures it full screen.
        val widgetDialogFiles = sources.filter {
            it.path.contains("/widget/") && it.readText().contains("KeypadDialog(")
        }
        assertTrue("expected the editor sub-dialogs to be found", widgetDialogFiles.size >= 5)
        for (file in widgetDialogFiles) {
            val text = file.readText()
            assertTrue("${file.name} lacks configureFullscreenWindow", text.contains("configureFullscreenWindow("))
        }
    }
}
