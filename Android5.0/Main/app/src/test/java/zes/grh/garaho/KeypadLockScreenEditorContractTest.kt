package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source + resource contract for the keypad-first lock-screen appearance editor.
 *
 * It pins the promises the old touch-first LockScreenSettings could not make:
 *  - `LockScreenSettings.show(home)` keeps its exact signature and delegates to one full-screen
 *    [KeypadDialog] editor (no legacy touch controls, no inline old body, no spinner);
 *  - the editor uses the shared physical-keypad components (KeypadDialog + SoftkeyBarView +
 *    DialogFocus + PanelMotion + OptionPickerPopup + ContextMenuDialog + the existing numeric
 *    input, keypad text page and color editor) and wires every hardware key;
 *  - every row id is handled, every format/page route exists, and the shared live LockScreen
 *    preview is the real renderer (with measurement-only edit overlay and no touch editing);
 *  - all `R.string` references used by the new UI exist in all 14 locale directories, without
 *    adding or editing a locale resource;
 *  - Save / Cancel rollback / history semantics are wired via the pure-JVM model.
 */
class KeypadLockScreenEditorContractTest {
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

    private fun src(relativeToJava: String): String = locate("src/main/java/zes/grh/$relativeToJava").readText()

    private fun exists(relativeToMain: String): Boolean = runCatching { locate(relativeToMain) }.isSuccess

    private val editorSource: String get() = src("garaho/KeypadLockScreenEditor.kt")
    private val modelSource: String get() = src("garaho/LockScreenEditorModel.kt")
    private val entrySource: String get() = src("ui/settings/LockScreenSettings.kt")
    private val lockScreenSource: String get() = src("ui/launcher/LockScreen.kt")
    private val homeSource: String get() = src("ui/launcher/Home.kt")

    /** Strip comments so absence checks never trip over explanatory prose. */
    private fun withoutComments(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var block = false
        var line = false
        var string = false
        while (i < text.length) {
            val c = text[i]
            val n = if (i + 1 < text.length) text[i + 1] else '\u0000'
            if (line) {
                if (c == '\n') { line = false; out.append(c) }
                i++
                continue
            }
            if (block) {
                if (c == '*' && n == '/') { block = false; i += 2 } else i++
                continue
            }
            if (string) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) { out.append(text[i + 1]); i += 2; continue }
                if (c == '"') string = false
                i++
                continue
            }
            if (c == '/' && n == '/') { line = true; i += 2; continue }
            if (c == '/' && n == '*') { block = true; i += 2; continue }
            if (c == '"') string = true
            out.append(c)
            i++
        }
        return out.toString()
    }

    private val editorCode: String get() = withoutComments(editorSource)
    private val modelCode: String get() = withoutComments(modelSource)
    private val entryCode: String get() = withoutComments(entrySource)

    // ---------------------------------------------------------------- entry point & no old touch UI

    @Test
    fun entryPointKeepsSignatureAndDelegatesToTheKeypadEditor() {
        assertTrue(entrySource.contains("package zes.grh.ui.settings"))
        assertTrue(entrySource.contains("object LockScreenSettings"))
        assertTrue(entrySource.contains("fun show(h: Home)"))
        assertTrue(entrySource.contains("KeypadLockScreenEditor(h).show()"))
        assertTrue(entrySource.contains("package zes.grh.garaho") || editorSource.contains("package zes.grh.garaho"))
        assertTrue(editorSource.contains("internal class KeypadLockScreenEditor("))
        assertTrue(editorSource.contains("private val home: Home"))
        assertTrue(editorSource.contains("private val keyConfig: KeyConfig"))
        assertTrue(editorSource.contains("private val prefs: SharedPreferences = home.p"))
        assertTrue(editorSource.contains("fun show()"))
    }

    @Test
    fun theOldTouchScreenIsNotOpenedByShow() {
        for ((name, code) in listOf(
            "LockScreenSettings.kt" to entryCode,
            "KeypadLockScreenEditor.kt" to editorCode,
            "LockScreenEditorModel.kt" to modelCode
        )) {
            for (banned in listOf(
                "SeekBar", "EditText", "Spinner", "CheckBox", "AlertDialog", "ValueAnimator",
                "onPartMoved", "MaskColorPicker", "SettingsPanel", "handleEditTouch",
                "handleKeypadEvent", "restoreFocus"
            )) {
                assertFalse("$name must not reference legacy touch component $banned", code.contains(banned))
            }
        }
        // The new editor file is in the keypad layer, not the old ui.settings Panel layer.
        assertFalse(editorCode.contains("ui.settings.Panel"))
        assertFalse(editorCode.contains("LockScreenSettings.inline"))

        // The old SettingsPanel-only compatibility bridge was removed with its last caller.
        assertFalse("legacy LockScreenSettings.inline bridge file is gone",
            exists("src/main/java/zes/grh/ui/settings/LockScreenSettingsInline.kt"))
        assertFalse("no inline bridge call remains in the entry point", entryCode.contains("LockScreenSettings.inline"))
    }

    @Test
    fun editorIsOneFullScreenKeypadSurfaceUsingTheSharedComponents() {
        val src = editorCode
        for (must in listOf(
            "KeypadDialog(home, keyConfig, prefs)",
            "SoftkeyBarView(home, prefs)",
            "SoftkeyScene.SETTINGS",
            "SoftkeyLabels(",
            "syncSoftkeys(",
            "configureFullscreenWindow(style.surface)",
            "bindSoftkeyBar(softBar)",
            "showDialogKeepingBars(dialog)",
            "PanelMotion.applyInstant(dialog)",
            "KeypadListStyle(home)",
            "DialogFocus.applyRow(",
            "DialogFocus.blockDescendantFocus(",
            "DialogFocus.stripNativeFocus(",
            "FOCUS_BLOCK_DESCENDANTS",
            "OptionPickerPopup(",
            "ContextMenuDialog(",
            "WidgetKeypadNumberDialog(",
            "WeatherTextDialog(",
            "WeatherKeypadStyle(",
            "ClockDialogStyle(",
            "KeypadColorEditor(",
            "LockScreen(home, preview = true)",
            "alignPart(",
            "chooseLockWallpaper(",
            "showLockScreen(",
            "hideLockScreen(",
            "applyLockBars(",
            "refreshLockScreen(",
            "isLockShowing(",
            "GlobalHomeNavigator.dismissAllScreens()",
            "SettingsHistory.record(",
            "home.board.post",
            "returnHomeAction",
            "onFocusGained",
            "onBackPressed",
            "setOnDismissListener",
            "keyController.barrier()",
            "HardwareKeyController.Listener",
            "onRepeatStep",
            "onShortPress",
            "onLongPress",
            "onDoublePress",
            "scrollToSelected(",
            "moveSelection(",
            "updateHighlight(",
            "refreshAll("
        )) assertTrue("editor is missing shared component/route: $must", src.contains(must))

        // The shared DialogFocus palette is reached through KeypadListStyle.palette.
        assertTrue(src.contains("style.palette"))
        assertTrue(src.contains("style.focusCorner"))
    }

    @Test
    fun everyPhysicalKeyOnTheScreenIsWired() {
        val src = editorCode
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_LEFT_BOTTOM",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) assertTrue("missing key route: $key", src.contains(key))

        assertTrue(editorSource.contains("override fun onBackPressed()"))
        assertTrue(src.contains("override fun onRepeatStep"))
        assertTrue(src.contains("override fun onShortPress"))
        assertTrue(src.contains("override fun onLongPress"))
        assertTrue(src.contains("override fun onDoublePress"))

        // Softkey wiring: left-top reset, left-bottom cancel, right-bottom save, centre Select.
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_TOP -> { openResetMenu(); true }"))
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_BOTTOM -> { cancelAndClose(); true }"))
        assertTrue(src.contains("GarahoKey.SOFT_RIGHT_BOTTOM -> { saveAndClose(); true }"))
        assertTrue(src.contains("leftTop = home.getString(R.string.settings_section_reset)"))
        assertTrue(src.contains("leftBottom = home.getString(R.string.z_cancel)"))
        assertTrue(src.contains("rightBottom = home.getString(R.string.z_save)"))
        assertTrue(src.contains("center = home.getString(R.string.gui_s_034)"))
    }

    // ---------------------------------------------------------------- no legacy UI idioms / hygiene

    @Test
    fun newSourcesStayHygienic() {
        for ((name, raw) in listOf(
            "KeypadLockScreenEditor.kt" to editorSource,
            "LockScreenEditorModel.kt" to modelSource,
            "LockScreenSettings.kt" to entrySource
        )) {
            assertFalse("$name must not contain TODO", raw.contains("TODO"))
            assertFalse("$name must not contain FIXME", raw.contains("FIXME"))
            assertFalse("$name must not contain a placeholder stub", raw.contains("NotImplementedError"))
            val code = withoutComments(raw)
            assertFalse("$name must not leak raw enum .name", Regex("\\.name\\b").containsMatchIn(code))
            assertFalse("$name must not hard-code CJK copy", Regex("[\\u4e00-\\u9fff]").containsMatchIn(raw))
        }
        // All new UI copy re-uses existing 14-language resources
        // (verified in allReferencedStringsExistInEveryLocaleWithoutEditingLocales).
        assertTrue(editorSource.contains("R.string.lock_screen_title"))
    }

    // ---------------------------------------------------------------- every row has a title + activation route

    @Test
    fun everyRowIdIsPresentInTheEditorRouting() {
        val src = editorCode
        val nonPartRows = listOf(
            "enabled", "lock_now", "unlock_method", "flip_guard", "wall_custom", "wall_choose",
            "mask_enabled", "mask_opacity", "mask_color", "font_family", "font_weight",
            "text_color", "text_color_follow", "clock_style", "date_visible", "date_follow",
            "date_above", "date_align", "height", "time_format", "date_format", "hint_format",
            "snap", "show_status", "show_nav", "reset_all", "save", "cancel"
        )
        for (id in nonPartRows) {
            assertTrue("row id $id needs a title mapping", src.contains("\"$id\""))
        }
        for (suffix in listOf(":visible", ":dx", ":dy", ":scale", ":line", ":align", ":quick", ":reset")) {
            assertTrue("part row suffix $suffix must be handled", src.contains("\"$suffix\""))
        }
        // Every row from the model must be handled by the editor's title map / activation switch.
        for (row in LockScreenEditorModel.ROWS) {
            if (row.part == null) {
                assertTrue("unrouted row ${row.id}", src.contains("\"${row.id}\""))
            } else {
                val suffix = row.id.substringAfterLast(':')
                assertTrue("unrouted part row ${row.id}", src.contains("\":$suffix\""))
            }
        }
    }

    @Test
    fun originalSettingsAndActionsAreStillReachable() {
        val src = editorCode
        // The complete key surface is owned by the pure-JVM model (see LockScreenEditorModelTest);
        // the editor goes through its typed helpers rather than ad-hoc pref access.
        for (helper in listOf(
            "LockScreenEditorModel.readBool(", "LockScreenEditorModel.writeBool(",
            "LockScreenEditorModel.readNumeric(", "LockScreenEditorModel.writeNumericValue(",
            "LockScreenEditorModel.choiceValue(", "LockScreenEditorModel.writeChoice(",
            "LockScreenEditorModel.writeText(", "LockScreenEditorModel.toggle(",
            "LockScreenEditorModel.adjust(", "LockScreenEditorModel.resetPart(",
            "LockScreenEditorModel.resetAll(", "LockScreenEditorModel.capture(",
            "LockScreenEditorModel.restore(", "LockScreenEditorModel.newlyEnabled(",
            "LockScreenEditorModel.formatPresets(", "LockScreenEditorModel.formatMenuInitial(",
            "LockScreenEditorModel.quickAlignTarget("
        )) assertTrue("editor must route through $helper", src.contains(helper))

        // Every legacy key literal is still owned (and backed up) through the model.
        for (key in listOf(
            "lockscreen.enabled", "garaho.lock.mode", "garaho.lock.flipGuard",
            "lockscreen.customWall", "lockscreen.clockStyle", "lockscreen.dateVisible",
            "lockscreen.dateFollow", "lockscreen.dateAbove", "lockscreen.dateAlign",
            "lockscreen.height", "lockscreen.showStatus", "lockscreen.showNav"
        )) assertTrue("the lock editor model must own $key", modelSource.contains("\"$key\""))
        // Format keys are owned through LockScreen's aliases (their literal values are lockscreen.*Format).
        assertTrue("the lock editor model must own time/date/hint formats via LockScreen aliases",
            modelSource.contains("LockScreen.TIME_FORMAT_KEY") &&
            modelSource.contains("LockScreen.DATE_FORMAT_KEY") &&
            modelSource.contains("LockScreen.HINT_FORMAT_KEY"))
        // Renderer-owned mask/font/text keys are aliased to LockScreen's own constants, so the
        // editor can never drift from the drawing code.
        for (alias in listOf(
            "MASK_ENABLED_KEY", "MASK_OPACITY_KEY", "MASK_COLOR_KEY", "FONT_FAMILY_KEY",
            "FONT_WEIGHT_KEY", "TEXT_COLOR_KEY", "SNAP_KEY", "HINT_VISIBLE_KEY",
            "TIME_FORMAT_KEY", "DATE_FORMAT_KEY", "HINT_FORMAT_KEY"
        )) assertTrue("the lock editor model must alias LockScreen.$alias", modelSource.contains("LockScreen.$alias"))
        assertTrue("per-element keys are still built from LockScreen.partKey",
            modelSource.contains("fun partKey(part: String, field: String): String = LockScreen.partKey(part, field)"))

        // Action paths from the original screen.
        assertTrue("quick align reaches alignPart", src.contains("previewView.alignPart(part, target.first, target.second)"))
        assertTrue("reset part", src.contains("LockScreenEditorModel.resetPart(prefs, part)"))
        assertTrue("reset all", src.contains("LockScreenEditorModel.resetAll(prefs)"))
        assertTrue("follow theme action", src.contains("LockScreen.FOLLOW_THEME_TEXT"))
        assertTrue("wallpaper chooser", src.contains("home.chooseLockWallpaper()"))
        assertTrue("lock now", src.contains("saveAndClose(lockNow = true)"))
        // It uses the shared keypad text page for formats, so the old inline text field is gone.
        assertTrue(src.contains("WeatherTextDialog("))
        assertTrue(src.contains("multiLine = true"))
        assertTrue(src.contains("MAX_FORMAT_LENGTH = 128"))
        // The existing numeric input and color editor are the only numeric/color pages.
        assertTrue(src.contains("WidgetKeypadNumberDialog("))
        assertTrue(src.contains("KeypadColorEditor("))
        assertFalse(src.contains("NumberEdit"))
        assertFalse(src.contains("SeekBar"))
    }

    // ---------------------------------------------------------------- preview / rollback / save contract

    @Test
    fun previewIsTheRealRendererAndCannotBeDragged() {
        val src = editorCode
        assertTrue(src.contains("previewView = LockScreen(home, preview = true)"))
        assertTrue("edit overlay is only for measurement/selection", src.contains("editMode = true"))
        assertTrue("all pointer events must be swallowed", src.contains("setOnTouchListener { _, _ -> true }"))
        assertFalse("no drag callback may be wired", src.contains("onPartMoved"))
        assertFalse("preview keypad edit mode must not be invoked", src.contains("handleKeypadEvent"))
        assertTrue("selected part follows the focused element row", src.contains("previewView.selectedPart = part"))
        assertTrue("preview label reflects the selected element", src.contains("lock_screen_preview"))
        assertTrue("wallpaper reload after SAF result", src.contains("previewView.loadWall()"))
        assertTrue("grid overlay/ghost hint measured by alignPart", src.contains("editMode = true"))
    }

    @Test
    fun cancelRollsBackAndSaveKeepsTheDraftWithHistory() {
        val src = editorCode
        assertTrue(src.contains("LockScreenEditorModel.capture(prefs)"))
        assertTrue(src.contains("LockScreenEditorModel.restore(prefs, snapshot)"))
        assertTrue(src.contains("LockScreenEditorModel.newlyEnabled(snapshot, prefs)"))
        assertTrue(src.contains("private fun cancelAndClose("))
        assertTrue(src.contains("private fun rollback()"))
        assertTrue(src.contains("private fun handleDismiss()"))
        assertTrue(src.contains("private fun saveAndClose("))
        assertTrue(src.contains("if (!saved) rollback()"))
        assertTrue(src.contains("if (row.key == LockScreenEditorModel.KEY_ENABLED)"))
        assertTrue(src.contains("SettingsHistory.record(home, openedPrefs)"))
        assertTrue(src.contains("GlobalHomeNavigator.dismissAllScreens()"))
        assertTrue("global hang-up uses the cancel path", src.contains("dialog.returnHomeAction = {"))
        assertTrue(src.contains("if (finished) dialog.dismiss() else cancelAndClose(notify = false)"))
        // Enabling from off + Save and the Lock now row both show the lock page after closing.
        assertTrue(src.contains("val lockAfter = lockNow || LockScreenEditorModel.newlyEnabled(snapshot, prefs)"))
        assertTrue(src.contains("home.showLockScreen()"))
        assertTrue(src.contains("R.string.gui_s_297"))
        assertTrue(src.contains("R.string.gui_s_197"))
    }

    // ---------------------------------------------------------------- locale parity of every reused string

    @Test
    fun allReferencedStringsExistInEveryLocaleWithoutEditingLocales() {
        val refs = Regex("R\\.string\\.([A-Za-z0-9_]+)").findAll(editorSource)
            .map { it.groupValues[1] }.toSet()
        assertTrue("expected a substantial localized surface, got ${refs.size}", refs.size > 90)
        // Reuses existing localized resources across all 14 locales without a separate lock-editor file.
        val resDir = locate("src/main/res/values/lock_screen.xml").parentFile!!.parentFile!!
        assertFalse(File(resDir, "values/garaho_lock_editor.xml").exists())
        // Translation locales only: the project also has values-v28 / values-v29 qualifier dirs.
        val localeDirs = resDir.listFiles { f ->
            f.isDirectory && (f.name == "values" || f.name.startsWith("values-")) &&
                !Regex("values-v\\d+").matches(f.name)
        }?.map { it.name }?.sorted().orEmpty()
        assertEquals(14, localeDirs.size)
        assertEquals(14, localeDirs.toSet().size)
        assertTrue(localeDirs.contains("values"))
        assertTrue(localeDirs.contains("values-ja"))
        assertTrue(localeDirs.contains("values-zh-rCN"))
        assertTrue(localeDirs.contains("values-vi"))

        val stringName = Regex("<string\\s+name=\"([^\"]+)\"")
        for (locale in localeDirs) {
            val dir = File(resDir, locale)
            val keys = HashSet<String>()
            dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { file ->
                stringName.findAll(file.readText()).forEach { keys.add(it.groupValues[1]) }
            }
            val missing = refs.filter { it !in keys }
            assertTrue("$locale is missing ${missing.size} referenced strings: ${missing.take(8)}", missing.isEmpty())
        }
    }

    // ---------------------------------------------------------------- the shared renderer stays intact

    @Test
    fun sharedLockScreenApiUsedByTheEditorStillExists() {
        // The editor relies on these existing LockScreen APIs rather than forking the renderer.
        for (api in listOf(
            "val PARTS", "fun partKey(", "fun alignPart(", "fun loadWall(", "var editMode",
            "var selectedPart", "const val SNAP_KEY", "const val MASK_ENABLED_KEY",
            "const val FONT_FAMILY_KEY", "const val TEXT_COLOR_KEY", "FOLLOW_THEME_TEXT"
        )) assertTrue("LockScreen API missing: $api", lockScreenSource.contains(api))
        // LockScreen itself must keep reading the same preferences (no silent key rename).
        for (key in listOf(
            "lockscreen.clockStyle", "lockscreen.dateVisible", "lockscreen.dateAbove",
            "lockscreen.dateAlign", "lockscreen.height", "lockscreen.dateFollow",
            "lockscreen.customWall", "lockscreen.snap", "lock.maskEnabled", "lock.maskOpacity",
            "lock.maskColor", "lockscreen.fontFamily", "lockscreen.fontWeight",
            "lockscreen.textColor", "lockscreen.timeFormat", "lockscreen.dateFormat",
            "lockscreen.hintFormat", "lockscreen.hintVisible", "garaho.lock.mode"
        )) assertTrue("LockScreen no longer reads $key", lockScreenSource.contains("\"$key\""))

        // Home still owns the enable / bar keys the editor writes.
        for (key in listOf("lockscreen.enabled", "lockscreen.showStatus", "lockscreen.showNav")) {
            assertTrue("Home no longer reads $key", homeSource.contains("\"$key\""))
        }
    }
}
