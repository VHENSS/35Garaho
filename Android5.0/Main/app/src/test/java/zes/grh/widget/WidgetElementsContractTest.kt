package zes.grh.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Static contracts for the 14-locale widget element strings and the hide/add wiring:
 * identical key sets and printf placeholders everywhere, the three named Chinese actions
 * (隐藏元素 / 加入元素 / 恢复默认元素) in Simplified Chinese, no orphaned or missing `we_*`
 * references, and visibility persistence exclusively through the existing WidgetParts keys.
 */
class WidgetElementsContractTest {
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

    private val resRoot: File
        get() = locate("src/main/res/values/garaho_widget_elements.xml").parentFile!!.parentFile!!

    private val sourceRoot: File
        get() = locate("src/main/java/zes/grh/widget/WidgetElements.kt").parentFile!!.parentFile!!

    private val localeDirs = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de", "values-es",
        "values-fr", "values-ru", "values-vi"
    )

    private fun androidStrings(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        return Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    private fun placeholders(value: String): List<String> =
        Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList()

    private fun mainSources(): String {
        val out = StringBuilder()
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach {
            out.append(it.readText(Charsets.UTF_8)).append('\n')
        }
        return out.toString()
    }

    private fun codeOnly(text: String): String {
        var t = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("(?m)//.*$"), "")
        t = t.replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
        return t
    }

    @Test
    fun allFourteenLocalesDefineIdenticalWidgetElementKeysAndPlaceholders() {
        val base = androidStrings(File(resRoot, "values/garaho_widget_elements.xml"))
        assertEquals(24, base.size)
        assertTrue(base.keys.all { it.startsWith("we_") })
        for (locale in localeDirs) {
            val file = File(resRoot, "$locale/garaho_widget_elements.xml")
            assertTrue("missing $file", file.isFile)
            val table = androidStrings(file)
            assertEquals("key set mismatch in $locale", base.keys, table.keys)
            for ((key, baseValue) in base) {
                val value = table.getValue(key)
                assertTrue("blank $locale/$key", value.isNotBlank())
                assertEquals("placeholder mismatch $locale/$key", placeholders(baseValue), placeholders(value))
            }
        }
    }

    @Test
    fun requiredChineseActionLabelsAreLocalizedInAllFourChineseLocales() {
        val expected = mapOf(
            "values-zh-rCN" to listOf("隐藏元素", "加入元素", "恢复默认元素"),
            "values-zh-rTW" to listOf("隱藏元素", "加入元素", "恢復預設元素"),
            "values-zh-rHK" to listOf("隱藏元素", "加入元素", "恢復預設元素"),
            "values-zh-rMO" to listOf("隱藏元素", "加入元素", "恢復預設元素")
        )
        for ((locale, labels) in expected) {
            val table = androidStrings(File(resRoot, "$locale/garaho_widget_elements.xml"))
            assertEquals(labels[0], table.getValue("we_hide_element"))
            assertEquals(labels[1], table.getValue("we_add_element"))
            assertEquals(labels[2], table.getValue("we_restore_defaults"))
        }
    }

    @Test
    fun everyWidgetElementStringReferencedInMainSourcesIsDefinedAndUsed() {
        val referenced = Regex("R\\.string\\.(we_[A-Za-z0-9_]+)")
            .findAll(mainSources())
            .map { it.groupValues[1] }
            .toSet()
        val defined = androidStrings(File(resRoot, "values/garaho_widget_elements.xml")).keys
        assertEquals(defined, referenced)
        assertTrue(referenced.containsAll(listOf("we_hide_element", "we_add_element", "we_restore_defaults")))
    }

    @Test
    fun clockEditorExposesTheDedicatedHideAddAndRestoreActions() {
        val clock = File(sourceRoot, "widget/clock/ClockEditor.kt").readText()
        assertTrue(clock.contains("R.string.we_hide_element"))
        assertTrue(clock.contains("R.string.we_show_element"))
        assertTrue(clock.contains("R.string.we_add_element"))
        assertTrue(clock.contains("R.string.we_restore_defaults"))
        assertTrue(clock.contains("showAddElementPicker()"))
        assertTrue(clock.contains("showConfirmRestoreElements()"))
        assertTrue(clock.contains("R.string.we_add_element_hint"))

        val state = File(sourceRoot, "widget/clock/ClockEditorStateMachine.kt").readText()
        assertTrue(state.contains("fun toggleVisibility()"))
        assertTrue(state.contains("fun restoreElement(index: Int)"))
        assertTrue(state.contains("fun addElement("))
        assertTrue(state.contains("fun confirmRestoreDefaultElements()"))
        assertTrue(state.contains("ClockEditorToast.LAST_VISIBLE"))

        val model = File(sourceRoot, "widget/clock/ClockEditorModel.kt").readText()
        assertTrue(model.contains("fun setElementVisible(index: Int, visible: Boolean)"))
        assertTrue(model.contains("fun hideSelectedElement()"))
        assertTrue(model.contains("fun restoreElement(index: Int)"))
        assertTrue(model.contains("fun elementOptions()"))
        assertTrue(model.contains("fun restoreDefaultElements()"))
        assertTrue(model.contains("if (!visible && visibleElementCount() <= 1) return false"))
    }

    @Test
    fun weatherAndBuiltInEditorsWireHideAddAndRestoreToExistingWidgetPartsKeys() {
        // The dead touch layout editor is gone; visibility is wired through the live keypad
        // sub-grid model, the weather editor and the clock editor instead.
        assertFalse("old touch layout editor is deleted",
            File(sourceRoot, "ui/settings/WidgetLayoutEditor.kt").exists())
        val subGridModel = File(sourceRoot, "garaho/SubGridWidgetModel.kt").readText()
        assertTrue(subGridModel.contains("WidgetElements.setVisible"))
        assertTrue(subGridModel.contains("WidgetElements.restoreDefaults"))
        val keypadEditor = File(sourceRoot, "garaho/KeypadSubGridEditorDialog.kt").readText()
        assertTrue(keypadEditor.contains("SubGridWidgetModel.setPartVisible"))
        assertTrue(keypadEditor.contains("SubGridWidgetModel.restoreDefaultParts"))
        assertTrue(keypadEditor.contains("R.string.we_restore_defaults"))
        val clockEditor = File(sourceRoot, "widget/clock/ClockEditor.kt").readText()
        assertTrue(clockEditor.contains("R.string.we_hide_element"))
        assertTrue(clockEditor.contains("R.string.we_add_element"))
        assertTrue(clockEditor.contains("R.string.we_restore_defaults"))

        val weatherEditor = File(sourceRoot, "widget/weather/WeatherEditor.kt").readText()
        assertTrue(weatherEditor.contains("WidgetElements.weatherOneByOne"))
        assertTrue(weatherEditor.contains("WidgetElements.hiddenParts"))
        assertTrue(weatherEditor.contains("WidgetElements.visibleParts"))
        assertTrue(weatherEditor.contains("WidgetElements.restoreDefaults"))
        assertTrue(weatherEditor.contains("R.string.we_hide_element"))
        assertTrue(weatherEditor.contains("R.string.we_add_element"))
        assertTrue(weatherEditor.contains("R.string.we_elements_title"))

        val helper = File(sourceRoot, "widget/WidgetElements.kt").readText()
        val helperCode = codeOnly(helper)
        // No new pref key family: visibility must go through the existing WidgetParts.VISIBLE key.
        assertTrue(helperCode.contains("WidgetParts.key(widget, part, WidgetParts.VISIBLE)"))
        assertTrue(helperCode.contains("prefs.edit().putBoolean"))
        assertFalse(helperCode.contains("wpart."))
        assertFalse(helperCode.contains("\"widgets.part."))
        // 1x1 weather defaults are explicit and stay limited to the four optional parts.
        assertTrue(helper.contains("\"city\", \"status\", \"details\", \"forecast\""))
        assertFalse(helper.contains("\"icon\", \"status\", \"details\", \"forecast\""))
    }

    @Test
    fun noTodoFixmeOrRawEnumNamesInTheNewWidgetElementSources() {
        val files = listOf(
            File(sourceRoot, "widget/WidgetElements.kt"),
            File(sourceRoot, "widget/clock/ClockEditorElements.kt")
        )
        for (file in files) {
            val raw = file.readText()
            val code = codeOnly(raw)
            assertFalse("TODO in ${file.name}", raw.contains("TODO"))
            assertFalse("FIXME in ${file.name}", raw.contains("FIXME"))
            assertFalse("empty callback in ${file.name}", Regex("\\{\\s*\\}").containsMatchIn(code))
            assertFalse("raw enum .name leak in ${file.name}", Regex("\\.name\\b").containsMatchIn(code))
            assertFalse("raw enum name() leak in ${file.name}", Regex("\\.name\\(\\)").containsMatchIn(code))
        }
    }
}
