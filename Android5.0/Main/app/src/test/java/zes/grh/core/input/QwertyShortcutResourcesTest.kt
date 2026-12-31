package zes.grh.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Guards the 14-language `garaho_qwerty.xml` resource contract for the new QWERTY management
 * page and the source-level contract of that page (full-screen, keypad-driven, no animation,
 * mapped action labels, no TODO/FIXME placeholders).
 */
class QwertyShortcutResourcesTest {
    private val appDir: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "src/main/res").isDirectory }
        ?: error("Could not locate the app module (src/main/res) from ${File("").absolutePath}")
    private val resDir = File(appDir, "src/main/res")
    private val screenFile = File(appDir, "src/main/java/zes/grh/garaho/QwertyShortcutSettingsScreen.kt")
    private val modelFile = File(appDir, "src/main/java/zes/grh/core/input/QwertyShortcutModel.kt")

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
            val name = el.getAttribute("name")
            assertTrue("duplicate key $name in $file", !out.containsKey(name))
            out[name] = el.textContent
        }
        return out
    }

    private fun qwerty(locale: String): Map<String, String> =
        parseStrings(File(resDir, "$locale/garaho_qwerty.xml"))

    private fun screenSource(): String = screenFile.readText()

    @Test fun allFourteenLocalesShipTheSameNonBlankQwertyKeys() {
        assertEquals("expected exactly 14 locale directories", 14, locales.size)
        val maps = locales.map { qwerty(it) }
        val base = maps[0]
        assertTrue("expected a substantial localized surface", base.size >= 44)
        for ((k, v) in base) {
            assertTrue("key prefix $k", k.startsWith("qwerty_"))
            assertTrue("blank English value $k", v.isNotBlank())
        }
        for (i in locales.indices) {
            assertEquals("key set mismatch in ${locales[i]}", base.keys, maps[i].keys)
            for ((k, v) in maps[i]) {
                assertTrue("blank translation ${locales[i]}/$k", v.isNotBlank())
            }
        }
    }

    @Test fun formatPlaceholdersAreIdenticalInEveryLocale() {
        val placeholder = Regex("""%(\d+)\$[sd]""")
        val base = qwerty("values")
        for ((k, v) in base) {
            val expected = placeholder.findAll(v).map { it.value }.toList()
            for (locale in locales.drop(1)) {
                val actual = placeholder.findAll(qwerty(locale)[k] ?: "").map { it.value }.toList()
                assertEquals("format mismatch $locale/$k", expected, actual)
            }
        }
        // The threshold label and the two-argument binding row keep their placeholders.
        assertTrue(qwerty("values")["qwerty_value_ms"]!!.contains("%1\$d"))
        assertTrue(qwerty("values")["qwerty_binding_value"]!!.contains("%1\$s"))
        assertTrue(qwerty("values")["qwerty_binding_value"]!!.contains("%2\$s"))
        assertTrue(qwerty("values")["qwerty_key_replace_hint"]!!.contains("%1\$s"))
        assertTrue(qwerty("values")["qwerty_key_replace_hint"]!!.contains("%2\$s"))
    }

    @Test fun everyStringReferencedByTheScreenExistsInAllLocales() {
        val src = screenSource()
        val referenced = Regex("""R\.string\.(qwerty_[a-z0-9_]+)""")
            .findAll(src).map { it.groupValues[1] }.toSet()
        assertTrue("screen should reference its localized labels", referenced.size >= 40)
        for (locale in locales) {
            val names = qwerty(locale).keys
            val missing = referenced - names
            assertTrue("$locale is missing strings: $missing", missing.isEmpty())
        }
        // Every key defined in the resource file is actually used somewhere in the screen or model.
        val model = modelFile.readText()
        val modelLabels = Regex("""labelRes\s*=\s*"(qwerty_[a-z0-9_]+)"""")
            .findAll(model).map { it.groupValues[1] }.toSet()
        val used = referenced + modelLabels
        assertEquals("orphan qwerty strings", emptySet<String>(), qwerty("values").keys - used)
    }

    @Test fun allTenQuickActionsHaveLocalizedLabelsInTheResourceTree() {
        assertEquals(10, QwertyQuickAction.values().size)
        for (action in QwertyQuickAction.values()) {
            assertTrue("labelRes should use qwerty_ prefix: ${action.labelRes}",
                action.labelRes.startsWith("qwerty_action_"))
            for (locale in locales) {
                val v = qwerty(locale)[action.labelRes]
                assertTrue("$locale missing ${action.labelRes}", v != null && v.isNotBlank())
            }
        }
        // The screen maps each action to an explicit R.string constant (no raw enum name leak).
        val src = screenSource()
        for (action in QwertyQuickAction.values()) {
            assertTrue("screen must reference R.string.${action.labelRes}",
                src.contains("R.string.${action.labelRes}"))
        }
    }

    @Test fun actionLabelsStayDistinctAndNaturalInEveryLocale() {
        // All ten actions must have distinct labels (an enum-name fallback would collide or
        // expose English names); this guards against copy/paste mistakes in translations.
        for (locale in locales) {
            val map = qwerty(locale)
            val labels = QwertyQuickAction.values().map { map[it.labelRes]!! }
            assertEquals("duplicate action labels in $locale", labels.size, labels.toSet().size)
        }
    }

    @Test fun screenIsFullScreenKeypadMd2WithNoPlaceholders() {
        val src = screenSource()
        val required = listOf(
            "KeypadDialog(", "configureFullscreenWindow(surface)", "SoftkeyBarView(",
            "bindSoftkeyBar", "syncSoftkeys(", "SoftkeyScene.SETTINGS", "onSlotClick",
            "QwertyShortcutStore(", "DrawerTypeSearchPolicy", "QwertyShortcutModel",
            "PanelMotion.applyInstant(", "DialogFocus.applyRow", "InternalBackdropPolicy.resolveTokens",
            "Md2RadioView", "translucentBackdrop = followHome",
            "UiTypography.stylePageTitle", "QwertyKey.ALL", "QwertyQuickAction.values()",
            "isReserved(", "qwerty_key_reserved"
        )
        for (needle in required) assertTrue("missing contract token: $needle", src.contains(needle))
        assertFalse("legacy ThemePolarity token path is gone", src.contains("ThemePolarity"))
        assertFalse("raw window-animation reset is gone", src.contains("setWindowAnimations(0)"))
        assertFalse("no unicode tick/bullet markers", src.contains("✓") || src.contains("•"))
        assertFalse("no TODO placeholders", src.contains("TODO"))
        assertFalse("no FIXME placeholders", src.contains("FIXME"))
        assertFalse("no raw action enum .name used for display", src.contains("action.name"))
    }

    @Test fun screenExposesTheDocumentedEntryPointAndManagesEveryRequiredAction() {
        val src = screenSource()
        assertTrue(src.contains("internal class QwertyShortcutSettingsScreen("))
        assertTrue(src.contains("fun show()"))
        assertTrue(src.contains("fun dismiss()"))
        // Master switch, three thresholds, binding add/edit/clear, action + app pickers.
        assertTrue(src.contains("MainKind.ENABLE"))
        assertTrue(src.contains("MainKind.THRESHOLD"))
        assertTrue(src.contains("MainKind.DRAWER_SEARCH"))
        assertTrue(src.contains("MainKind.ADD"))
        assertTrue(src.contains("MainKind.BINDING"))
        assertTrue(src.contains("TargetOption.Quick"))
        assertTrue(src.contains("TargetOption.ChooseApp"))
        assertTrue(src.contains("TargetOption.Clear"))
        assertTrue(src.contains("Intent.CATEGORY_LAUNCHER"))
        // Threshold cycling comes from the pure model, never a thrown-together local list.
        assertTrue(src.contains("QwertyShortcutModel.nextThreshold"))
    }

    @Test fun coreModelSourceKeepsItsDocumentedPreferenceSurface() {
        val src = modelFile.readText()
        for (key in listOf(
            "qwerty.enabled", "qwerty.thresholdMs", "qwerty.binding."
        )) assertTrue("missing pref key $key", src.contains(key))
        for (action in listOf(
            "control_center", "notifications", "settings", "wifi", "bluetooth",
            "flashlight", "mute", "lock_screen", "drawer", "search"
        )) assertTrue("missing action id $action", src.contains("\"$action\""))
        assertTrue("thresholds must be 400/500/650", src.contains("listOf(400, 500, 650)"))
        assertTrue("default threshold is 500", src.contains("DEFAULT_THRESHOLD_MS = 500"))
    }
}
