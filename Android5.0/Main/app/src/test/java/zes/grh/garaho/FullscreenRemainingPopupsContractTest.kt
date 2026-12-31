package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import zes.grh.core.keypad.GarahoKey

/**
 * Contract for the last floating/AlertDialog holdouts: the Settings exact-number editor,
 * the Home tile-background and album-cover-radius editors and the auto-brightness confirmation.
 *
 * They must all use the full-screen MD2 Settings page composition (flat surface, 22sp neutral
 * title on the 16dp keyline, bound SoftkeyBar, tonal focus) with no floating rounded window and
 * no page transition. The source slices also lock in every original key binding and the exact
 * live-preview / apply / cancel semantics.
 */
class FullscreenRemainingPopupsContractTest {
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

    private fun segment(relativeToMain: String, startMarker: String, endMarker: String): String {
        val text = src(relativeToMain)
        val start = text.indexOf(startMarker)
        assertTrue("$startMarker missing from $relativeToMain", start >= 0)
        val end = text.indexOf(endMarker, start + startMarker.length)
        assertTrue("$endMarker missing after $startMarker in $relativeToMain", end >= 0)
        return text.substring(start, end)
    }

    private fun assertTokens(name: String, body: String, tokens: List<String>) {
        for (token in tokens) assertTrue("$name lost token: $token", body.contains(token))
    }

    private fun assertNoTokens(name: String, body: String, tokens: List<String>) {
        for (token in tokens) assertFalse("$name still contains: $token", body.contains(token))
    }

    private val settingsPath = "src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt"
    private val coordinatorPath = "src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt"
    private val controlsPath = "src/main/java/zes/grh/widget/controls/Controls.kt"

    /** Tokens shared by every converted full-screen page. */
    private val fullScreenChrome = listOf(
        "configureFullscreenWindow(",
        "SoftkeyBarView(",
        "bindSoftkeyBar(",
        "PanelMotion.applyInstant(",
        "FullscreenDialogChrome.bindSoftkeyTaps(",
        "SoftkeyScene.MENU",
        "SoftkeyBarView.defaultLabels("
    )

    private val floatingForbidden = listOf(
        "applyFloatingWindowCorners(",
        "Theme_DeviceDefault_Dialog_NoActionBar",
        "WRAP_CONTENT",
        "0.9f",
        "setDimAmount(",
        "AlertDialog",
        "instantEntry"
    )

    // ── 1. Settings exact-number editor ─────────────────────────────────────────────

    @Test fun settingsNumberEditorIsFullScreenMd2AndKeepsEveryKeyAndApplySemantic() {
        val number = segment(settingsPath, "private fun openNumberInput(", "private fun openScreenCornerRadiusDialog(")
        assertTokens("Settings number editor", number, fullScreenChrome + listOf(
            "val dlg = KeypadDialog(activity, keyConfig, prefs)",
            "dlg.configureFullscreenWindow(surfaceColor)",
            "SoftkeyBarView(activity, prefs)",
            "dlg.bindSoftkeyBar(soft)",
            "PanelMotion.applyInstant(dlg)",
            "FullscreenDialogChrome.title(activity, title, inkColor)",
            "UiTypography.DISPLAY_SP",
            "fontFeatureSettings = UiTypography.TABULAR_FEATURES",
            "DialogFocus.blockDescendantFocus(this)",
            "settings_v2_num_dialog_current",
            "settings_v2_num_dialog_range",
            "settings_v2_num_dialog_invalid",
            "settings_v2_num_dialog_hint"
        ))
        // The old floating dialog path is gone completely.
        assertNoTokens("Settings number editor", number, floatingForbidden + listOf("setLayout("))

        // Exact keypad semantics: ↑↓ ±1, ← backspace, digits, * clear, OK apply-if-valid, Back cancel.
        assertTokens("Settings number editor keys", number, listOf(
            "GarahoKey.DPAD_UP -> { adjust(1); true }",
            "GarahoKey.DPAD_DOWN -> { adjust(-1); true }",
            "GarahoKey.DPAD_LEFT -> { backspace(); true }",
            "if (key.isDigit) { appendDigit(key.digitValue); return true }",
            "GarahoKey.STAR -> { buffer = \"\"; render(); true }",
            "if (c == null || c !in min..max)",
            "onApply(c)",
            "dlg.dismiss()",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { dlg.dismiss(); true }"
        ))
        // Empty buffer is still not applied; invalid input still re-renders instead of applying.
        assertTrue(number.contains("val base = candidate()?.takeIf { it in min..max } ?: initial.coerceIn(min, max)"))
        assertTrue(number.contains("buffer = (base + delta).coerceIn(min, max).toString()"))
        assertTrue(number.contains("if (buffer.length >= maxDigits) return"))
        // The page title / 16dp keyline live in the shared chrome helper.
        val chrome = src("src/main/java/zes/grh/garaho/FullscreenDialogChrome.kt")
        assertTokens("FullscreenDialogChrome", chrome, listOf(
            "textSize = UiTypography.PAGE_TITLE_SP",
            "typeface = UiTypography.headingFace()",
            "setPadding(dp(16), dp(12), dp(16), dp(4))",
            "SoftkeySlotPolicy.logicalKey(slot)",
            "onShortPress("
        ))
    }

    @Test fun settingsSubPagesAndConvertedPopupsEnterDirectlyWithoutWindowAnimation() {
        val settings = src(settingsPath)
        // Only the top-level Settings dialog (opened from Home) keeps the panel animation.
        val showBody = settings.substring(settings.indexOf("fun show() {"))
        assertTrue("Home -> Settings top-level keeps panel animation",
            showBody.contains("PanelMotion.apply(dialog, prefs)"))
        assertEquals("exactly one animated PanelMotion.apply (the top-level Settings dialog)",
            1, Regex("PanelMotion\\.apply\\(dialog, prefs\\)").findAll(settings).count())
        assertFalse("no exit-animated instantEntry path", settings.contains("instantEntry"))
        assertTrue("the remaining settings subdialogs use applyInstant",
            Regex("PanelMotion\\.applyInstant\\(").findAll(settings).count() >= 6)
        val pm = src("src/main/java/zes/grh/garaho/PanelMotion.kt")
        assertTokens("PanelMotion", pm, listOf(
            "fun applyInstant(dialog: Dialog)",
            "win.setWindowAnimations(0)"
        ))
        assertTrue("openNumberInput is instant",
            segment(settingsPath, "private fun openNumberInput(", "private fun openScreenCornerRadiusDialog(")
                .contains("PanelMotion.applyInstant(dlg)"))
    }

    // ── 2. Home widget background + album cover radius editors ──────────────────────

    @Test fun widgetBackgroundEditorIsFullScreenAndKeepsLivePreviewAndKeys() {
        val widget = segment(coordinatorPath, "private fun openWidgetBgDialog(", "private fun openMusicCoverRadiusDialog(")
        assertTokens("Widget background editor", widget, fullScreenChrome + listOf(
            "val dlg = KeypadDialog(home, keyConfig, home.p)",
            "dlg.configureFullscreenWindow(surface)",
            "SoftkeyBarView(home, home.p)",
            "dlg.bindSoftkeyBar(soft)",
            "PanelMotion.applyInstant(dlg)",
            "FullscreenDialogChrome.title(home, home.getString(R.string.gui_s_131), ink)",
            "FullscreenDialogChrome.applyFlatRowFocus(rows[i], focused, surface, accent)",
            "UiTypography.ROW_SP",
            "UiTypography.VALUE_SP",
            "fontFeatureSettings = UiTypography.TABULAR_FEATURES",
            "getString(R.string.settings_v2_widget_bg_enable)",
            "getString(R.string.settings_v2_widget_bg_opacity)"
        ))
        assertNoTokens("Widget background editor", widget, floatingForbidden + listOf("setWindowAnimations"))
        assertTokens("Widget background live preview", widget, listOf(
            "WidgetBgPrefs.set(home.p, widgetId, WidgetBgPrefs.Config(enabled, opacity))",
            "home.board.invalidate()",
            "applyLive()",
            "dlg.setOnDismissListener { keyController.barrier(); syncSoftkeys() }"
        ))
        // Every existing key: ↑↓ row select, ←→ toggle/step (+10 after repeatCount > 2), OK, Back/softkeys.
        assertTokens("Widget background keys", widget, listOf(
            "GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN -> { sel = if (sel == 0) 1 else 0; render(); true }",
            "if (sel == 0) enabled = !enabled else opacity = (opacity - if (repeatCount > 2) 10 else 5).coerceIn(0, 100)",
            "if (sel == 0) enabled = !enabled else opacity = (opacity + if (repeatCount > 2) 10 else 5).coerceIn(0, 100)",
            "if (sel == 0) { enabled = !enabled; applyLive() } else dlg.dismiss()",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM"
        ))
    }

    @Test fun musicCoverRadiusEditorIsFullScreenAndKeepsLivePreviewAndKeys() {
        val cover = segment(coordinatorPath, "private fun openMusicCoverRadiusDialog(", "private fun openPerTileLayerMenu(")
        assertTokens("Music cover radius editor", cover, fullScreenChrome + listOf(
            "val dlg = KeypadDialog(home, keyConfig, home.p)",
            "dlg.configureFullscreenWindow(surface)",
            "SoftkeyBarView(home, home.p)",
            "dlg.bindSoftkeyBar(soft)",
            "PanelMotion.applyInstant(dlg)",
            "FullscreenDialogChrome.title(home, home.getString(R.string.settings_v2_music_cover_radius), ink)",
            "UiTypography.DISPLAY_SP",
            "fontFeatureSettings = UiTypography.TABULAR_FEATURES",
            "home.getString(R.string.gui_s_139)",
            "dlg.setOnDismissListener { keyController.barrier(); syncSoftkeys() }"
        ))
        assertNoTokens("Music cover radius editor", cover, floatingForbidden + listOf("setWindowAnimations"))
        assertTokens("Music cover radius live preview", cover, listOf(
            "home.p.edit().putInt(\"controls.coverRadius\", cur).apply()",
            "home.board.invalidate()",
            "cur = v.coerceIn(0, 50)",
            "valueTv.text = \"\$cur%\""
        ))
        assertTokens("Music cover radius keys/rollback", cover, listOf(
            "val step = if (repeatCount > 3) 5 else 2",
            "GarahoKey.DPAD_LEFT -> { applyLive(cur - step); true }",
            "GarahoKey.DPAD_RIGHT -> { applyLive(cur + step); true }",
            "dlg.returnHomeAction = {",
            "home.p.edit().putInt(\"controls.coverRadius\", initial).apply()",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM"
        ))
    }

    // ── 3. Auto-brightness confirmation ──────────────────────────────────────────────

    @Test fun autoBrightnessConfirmationIsBorderlessFullScreenAndKeepsApplySemantics() {
        val controls = src(controlsPath)
        assertFalse("Controls no longer imports the stock AlertDialog", controls.contains("android.app.AlertDialog"))
        assertFalse("Controls no longer uses wirePlainDialog", controls.contains("wirePlainDialog"))
        val fn = segment(controlsPath, "private fun adjustBrightness(delta: Int)", "private fun unavailable()")
        assertNoTokens("adjustBrightness", fn, listOf(
            "AlertDialog", "setPositiveButton", "setNegativeButton", "setMessage(", "wirePlainDialog"
        ))
        assertTokens("adjustBrightness", fn, listOf(
            "if (!automatic) { applyLevel(); return }",
            "Md2ConfirmPage.show(",
            "title = activity.getString(R.string.ctrl_brightness)",
            "message = activity.getString(R.string.ctrl_auto)",
            "cancelLabel = activity.getString(R.string.gui_dlg_cancel)",
            "confirmLabel = activity.getString(R.string.gui_dlg_confirm)",
            "{ applyLevel() }",
            "Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC",
            "check(Settings.System.putInt(resolver,Settings.System.SCREEN_BRIGHTNESS_MODE,",
            "check(Settings.System.putInt(resolver,Settings.System.SCREEN_BRIGHTNESS,(level+delta).coerceIn(8,255)))"
        ))

        val page = src("src/main/java/zes/grh/garaho/Md2ConfirmPage.kt")
        assertTokens("Md2ConfirmPage", page, listOf(
            "internal object Md2ConfirmPage",
            "val dlg = KeypadDialog(activity, keyConfig, prefs)",
            "dlg.configureFullscreenWindow(surface)",
            "SoftkeyBarView(activity, prefs)",
            "dlg.bindSoftkeyBar(soft)",
            "PanelMotion.applyInstant(dlg)",
            "FullscreenDialogChrome.title(activity, title, ink)",
            "SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MENU)",
            "FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)",
            "UiTypography.ROW_SP",
            "UiTypography.BUTTON_SP",
            "InternalBackdropPolicy.resolveTokens(prefs, sysNight)",
            "val followHome = tokens.followHome",
            "val focusTone = if (followHome) tokens.focusFill",
            "setBackgroundColor(if (followHome) Color.TRANSPARENT else surface)",
            "translucentBackdrop = followHome",
            "setColor(if (focused) focusTone else Color.TRANSPARENT)",
            "cornerRadius = dp(10).toFloat()",
            "minimumHeight = dp(48)",
            "setOnClickListener {",
            "onConfirm()"
        ))
        assertNoTokens("Md2ConfirmPage", page, listOf(
            "AlertDialog", "setPositiveButton", "setNegativeButton", "applyFloatingWindowCorners(",
            "setStroke", "WRAP_CONTENT", "0.9f"
        ))
        // Full keypad: D-pad, OK, digits 1/2, Back/right-bottom softkey. Cancel is the safe default.
        assertTokens("Md2ConfirmPage keys", page, listOf(
            "GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> CANCEL",
            "GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> CONFIRM",
            "key.isDigit",
            "Md2ConfirmModel.digitIndex(key.digitValue)",
            "GarahoKey.OK ->",
            "if (confirmed) onConfirm()",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM ->"
        ))
    }

    @Test fun md2ConfirmModelKeepsCancelSafeForEveryKey() {
        assertEquals(0, Md2ConfirmModel.CANCEL)
        assertEquals(1, Md2ConfirmModel.CONFIRM)
        assertEquals(2, Md2ConfirmModel.COUNT)

        for (key in listOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT)) {
            assertEquals("$key selects Cancel", Md2ConfirmModel.CANCEL, Md2ConfirmModel.move(1, key))
        }
        for (key in listOf(GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT)) {
            assertEquals("$key selects Confirm", Md2ConfirmModel.CONFIRM, Md2ConfirmModel.move(0, key))
        }
        assertNull("other keys do not move the selection", Md2ConfirmModel.move(0, GarahoKey.OK))
        assertNull(Md2ConfirmModel.move(0, GarahoKey.BACK))

        assertEquals(Md2ConfirmModel.CANCEL, Md2ConfirmModel.digitIndex(1))
        assertEquals(Md2ConfirmModel.CONFIRM, Md2ConfirmModel.digitIndex(2))
        for (digit in listOf(0, 3, 4, 5, 6, 7, 8, 9)) {
            assertNull("digit $digit is not a confirm shortcut", Md2ConfirmModel.digitIndex(digit))
        }
        assertFalse("Cancel is the safe default", Md2ConfirmModel.isConfirm(Md2ConfirmModel.CANCEL))
        assertFalse("negative index is never Confirm", Md2ConfirmModel.isConfirm(-1))
        assertTrue(Md2ConfirmModel.isConfirm(Md2ConfirmModel.CONFIRM))
        assertEquals(Md2ConfirmModel.CANCEL, Md2ConfirmModel.normalize(-7))
        assertEquals(Md2ConfirmModel.CONFIRM, Md2ConfirmModel.normalize(99))
    }

    // ── 4. No floating path remains in the converted files ─────────────────────────

    @Test fun convertedFilesNoLongerUseTheFloatingRoundedWindowPath() {
        for (path in listOf(settingsPath, coordinatorPath, controlsPath)) {
            assertFalse("$path still calls applyFloatingWindowCorners", src(path).contains("applyFloatingWindowCorners("))
        }
        // KeypadDialog retains the floating-corner helper for dialogs that still opt into floating chrome.
        val base = src("src/main/java/zes/grh/core/keypad/KeypadDialog.kt")
        assertTrue(base.contains("fun applyFloatingWindowCorners("))
    }
}
