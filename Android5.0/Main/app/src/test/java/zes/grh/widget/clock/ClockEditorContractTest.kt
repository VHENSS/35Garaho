package zes.grh.widget.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static contract checks for the Clock Editor rewrite: 14-locale string parity (keys and
 * printf placeholders), zero TODO/FIXME/empty callbacks, no raw enum `.name` leakage, keypad
 * wiring through KeypadDialog.dispatchKeyEvent and the DialogFocus dark-mode audit hooks.
 */
class ClockEditorContractTest {
    private fun locate(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private val sourceDir: File
        get() = locate("src/main/java/zes/grh/widget/clock/ClockEditor.kt").parentFile!!

    private val resRoot: File
        get() = locate("src/main/res/values/garaho_clock_editor.xml").parentFile!!.parentFile!!

    private val localeDirs = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de", "values-es",
        "values-fr", "values-ru", "values-vi"
    )

    private val editor: String get() = File(sourceDir, "ClockEditor.kt").readText()
    private val dialogs: String get() = File(sourceDir, "ClockEditorDialogs.kt").readText()
    private val model: String get() = File(sourceDir, "ClockEditorModel.kt").readText()
    private val state: String get() = File(sourceDir, "ClockEditorStateMachine.kt").readText()
    private val clock: String get() = File(sourceDir, "Clock.kt").readText()

    private fun sourceFiles(): List<File> =
        sourceDir.listFiles { f -> f.isFile && f.extension == "kt" }!!.sortedBy { it.name }

    private fun androidStrings(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        return Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    private fun codeOnly(text: String): String {
        var t = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("(?m)//.*$"), "")
        t = t.replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
        return t
    }

    @Test
    fun allFourteenLocalesDefineIdenticalKeysAndPlaceholders() {
        val base = androidStrings(File(resRoot, "values/garaho_clock_editor.xml"))
        assertTrue("expected new clock editor strings", base.size >= 100)
        assertTrue(base.keys.all { it.startsWith("ce_") })
        for (locale in localeDirs) {
            val file = File(resRoot, "$locale/garaho_clock_editor.xml")
            assertTrue("missing $file", file.isFile)
            val table = androidStrings(file)
            assertEquals("key set mismatch in $locale", base.keys, table.keys)
            for ((key, baseValue) in base) {
                val value = table.getValue(key)
                assertTrue("empty string $locale/$key", value.isNotBlank())
                assertEquals("placeholder mismatch $locale/$key", placeholders(baseValue), placeholders(value))
            }
        }
    }

    @Test
    fun everyStringReferencedByTheEditorIsDefinedInAllLocales() {
        val referenced = Regex("R\\.string\\.(ce_[A-Za-z0-9_]+)")
            .findAll(editor + dialogs + model + state)
            .map { it.groupValues[1] }
            .toSet()
        val defined = androidStrings(File(resRoot, "values/garaho_clock_editor.xml")).keys
        assertEquals(defined, referenced)
    }

    @Test
    fun noTodoFixmeEmptyCallbacksOrRawEnumNamesInClockSources() {
        for (file in sourceFiles()) {
            val raw = file.readText()
            val code = codeOnly(raw)
            assertFalse("TODO in ${file.name}", raw.contains("TODO"))
            assertFalse("FIXME in ${file.name}", raw.contains("FIXME"))
            assertFalse("empty callback in ${file.name}", Regex("\\{\\s*\\}").containsMatchIn(code))
            assertFalse("raw enum .name leak in ${file.name}", Regex("\\.name\\b").containsMatchIn(code))
            assertFalse("raw enum name() leak in ${file.name}", Regex("\\.name\\(\\)").containsMatchIn(code))
        }
    }

    @Test
    fun keypadThreeStateMachineIsWiredThroughDispatchKeyEvent() {
        assertTrue(editor.contains("override fun dispatchKeyEvent"))
        assertTrue(editor.contains("KeypadDialog(a, keyConfig, prefs)"))
        assertTrue(editor.contains("doublePressKeys = setOf(GarahoKey.OK)"))
        assertTrue(editor.contains("longPressableKeys = setOf(GarahoKey.OK)"))
        assertTrue(editor.contains("override fun onLongPress"))
        assertTrue(editor.contains("override fun onDoublePress"))
        assertTrue(editor.contains("override fun onRepeatStep"))
        assertTrue(editor.contains("override fun onShortPress"))
        assertTrue(editor.contains("returnHomeAction = { cancelAndClose() }"))
        assertTrue(editor.contains("GarahoKey.STAR -> ClockEditorKey.PREV_BLOCK"))
        assertTrue(editor.contains("GarahoKey.POUND -> ClockEditorKey.NEXT_BLOCK"))
        assertTrue(editor.contains("GarahoKey.DIGIT_5 -> ClockEditorKey.CENTER"))
        assertTrue(model.contains("LIST, CANVAS_SELECT, CANVAS_MOVE"))
        assertTrue(state.contains("ClockEditorMode.CANVAS_SELECT -> handleSelect"))
        assertTrue(state.contains("ClockEditorMode.CANVAS_MOVE -> handleMove"))
        assertTrue(state.contains("ClockEditorKey.DOUBLE_OK"))
        assertTrue(state.contains("ClockEditorKey.LONG_OK"))
    }

    @Test
    fun noSpinnerSeekBarOrInlineEditTextFocusTrapsInClockEditor() {
        for (file in listOf("ClockEditor.kt", "ClockEditorDialogs.kt", "ClockEditorModel.kt", "ClockEditorStateMachine.kt")) {
            val code = codeOnly(File(sourceDir, file).readText())
            assertFalse("Spinner in $file", code.contains("Spinner"))
            assertFalse("SeekBar in $file", code.contains("SeekBar"))
            assertFalse("ListView in $file", code.contains("ListView"))
        }
        val editorCode = codeOnly(editor)
        assertFalse("inline EditText focus trap in ClockEditor.kt", editorCode.contains("EditText"))
    }

    @Test
    fun dialogFocusDarkAuditIsWiredForRowsMenusGeometryAndConfirmButtons() {
        val editorCode = codeOnly(editor)
        val dialogCode = codeOnly(dialogs)
        assertTrue(editorCode.contains("DialogFocus.applyRow"))
        assertTrue(dialogCode.contains("DialogFocus.applyRow"))
        assertTrue(editorCode.contains("dialogStyle.palette"))
        assertTrue(dialogCode.contains("ClockEditorThemeRules.palette"))
        assertTrue(dialogs.contains("DialogCorners.radiusPx"))
        assertTrue(dialogCode.contains("ClockDialogButtons.confirmRow"))
        // Confirm / cancel are borderless MD2 text actions (accent confirm, muted cancel),
        // never 2dp-outlined tinted capsules.
        assertTrue(dialogCode.contains("fun primary(") && dialogCode.contains("fun secondary("))
        assertTrue(dialogCode.contains("setTextColor(style.valueText())"))
        assertTrue(dialogCode.contains("setTextColor(style.secondaryText())"))
        assertFalse("confirm buttons must be borderless", dialogCode.contains("setStroke"))
        assertFalse("confirm buttons must not use an outlined focus drawable", dialogCode.contains("DialogFocus.focusDrawable"))
        assertFalse("no 2dp button border token remains", dialogs.contains("2f * density"))
        // Confirm / cancel rows use the shared plain list dialog and inherited ContextMenuDialog
        // is not used at all, so no unfixed secondary menu leaks the old translucent black fills.
        assertFalse(editorCode.contains("ContextMenuDialog"))
        assertFalse(editorCode.contains("ColorUtils.setAlphaComponent(accent, 60)"))
    }

    @Test
    fun blockColourIsOptionalLegacyFriendlyAndUsedByRendering() {
        assertTrue(clock.contains("var color: Int = 0"))
        assertTrue(clock.contains(".put(\"color\", color)"))
        assertTrue(clock.contains("obj.optInt(\"color\", 0)"))
        assertTrue(clock.contains("blockColor(b, ink, accent)"))
        assertTrue(clock.contains("b.accent -> accent"))
        assertTrue(clock.contains("b.color != 0 -> b.color"))
        assertTrue(clock.contains("ClockEditorStorage.clockKey(cols, rows)"))
        assertTrue(clock.contains("ClockEditorStorage.paddingKey(cols, rows)"))
    }

    @Test
    fun sourceNeverEditsPrefsUntilSaveAndStopsTheTickOnDismiss() {
        val code = codeOnly(editor)
        assertTrue(code.contains("fun pause()"))
        assertTrue(code.contains("fun resume()"))
        assertTrue(code.contains("board.removeCallbacks(tick)"))
        assertTrue(code.contains("clock.save(prefs)"))
        assertTrue(code.contains("if (!saved) rollbackOriginal()"))
        assertTrue(code.contains("originalSnapshot = model.snapshotJson()"))
        assertTrue(code.contains("model.restore(originalSnapshot)"))
        // The only prefs writes are the magnetic flag and clock.save(prefs).
        val writes = Regex("prefs\\.edit\\(\\)").findAll(code).count()
        assertEquals(1, writes)
    }
}
