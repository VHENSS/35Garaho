package zes.grh.garaho

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import zes.grh.core.theme.BackdropScrimPolicy
import zes.grh.core.theme.TextColorPolicy
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Wiring + schema contract for the new Home / Drawer text-colour and backdrop-tone controls:
 * Settings row placement, label-key coverage, 14-locale resource parity, BackupCatalog /
 * Backup range ownership, portable round-trip and the picker's shared-scaffold wiring.
 */
class TextColorSettingsContractTest {

    private val resDir: File by lazy {
        listOf(File("app/src/main/res"), File("src/main/res")).firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private val javaDir: File by lazy {
        listOf(File("app/src/main/java"), File("src/main/java")).firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
    }

    private val newPreferenceKeys = listOf(
        "visual.textColorMode", "visual.textColorValue", "visual.backdropTone",
        "garaho.drawer.textColorMode", "garaho.drawer.textColorValue"
    )

    /** Every new `garaho_settings_v2.xml` key used by rows, picker and labels. */
    private val newStringKeys = listOf(
        "settings_v2_home_text_color", "settings_v2_drawer_text_color",
        "settings_v2_text_color_follow_home", "settings_v2_text_color_auto",
        "settings_v2_text_color_light", "settings_v2_text_color_dark",
        "settings_v2_text_color_presets", "settings_v2_text_color_custom",
        "settings_v2_text_color_preview_sample",
        "settings_v2_text_color_hex", "settings_v2_text_color_r",
        "settings_v2_text_color_g", "settings_v2_text_color_b",
        "settings_v2_text_color_rgb",
        "settings_v2_theme_backdrop_tone", "settings_v2_backdrop_tone_auto",
        "settings_v2_backdrop_tone_light", "settings_v2_backdrop_tone_dark",
        "settings_v2_backdrop_tone_note"
    )

    private val expectedLocales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr",
        "values-ru", "values-vi", "values-mn", "values-ug"
    )

    // ---- Settings rows ---------------------------------------------------------------

    @Test fun newRowsLiveInTheExpectedPagesAndOrder() {
        val appearance = SettingsModel.page("appearance")!!.nodes.map { it.id }
        assertTrue("home_text_color missing", "home_text_color" in appearance)
        assertTrue("home_text_color should follow app_theme_dark",
            appearance.indexOf("home_text_color") > appearance.indexOf("app_theme_dark"))
        val dim = appearance.indexOf("theme_wall_dim")
        assertTrue("theme_wall_dim present", dim >= 0)
        assertEquals("theme_backdrop_tone should sit immediately after theme_wall_dim",
            dim + 1, appearance.indexOf("theme_backdrop_tone"))

        val drawer = SettingsModel.page("drawer")!!.nodes.map { it.id }
        val section = drawer.indexOf("sec_drawer_backdrop")
        val text = drawer.indexOf("drawer_text_color")
        val opacity = drawer.indexOf("drawer_backdrop_opacity")
        assertTrue("drawer_text_color in drawer page", text >= 0)
        assertTrue("drawer_text_color belongs to the backdrop section",
            text > section && text < opacity)

        for (id in listOf("home_text_color", "theme_backdrop_tone", "drawer_text_color")) {
            assertTrue("$id missing from REQUIRED_NEW_IDS", id in SettingsModel.REQUIRED_NEW_IDS)
        }
    }

    @Test fun newLabelKeysArePartOfTheSharedLabelKeySetAndUnique() {
        val all = SettingsModel.ALL_LABEL_KEYS
        assertEquals("ALL_LABEL_KEYS must remain unique", all.size, all.toSet().size)
        val expected = TextColorPolicy.HOME_MODE_LABEL_KEYS +
            TextColorPolicy.DRAWER_ONLY_LABEL_KEYS + BackdropScrimPolicy.MODE_LABEL_KEYS
        for (key in expected) assertTrue("missing label key $key", key in all)
        assertEquals("drawer mode labels = follow-home + 5 home labels",
            6, TextColorPolicy.DRAWER_MODE_LABEL_KEYS.size)
    }

    // ---- 14-language resources -------------------------------------------------------

    private fun parseLocaleStrings(locale: String): Map<String, String> {
        val file = File(resDir, "$locale/garaho_settings_v2.xml")
        assertTrue("Missing locale file $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = linkedMapOf<String, String>()
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val e = nodes.item(i)
            val name = e.attributes?.getNamedItem("name")?.nodeValue ?: continue
            out[name] = e.textContent ?: ""
        }
        return out
    }

    @Test fun all14LocalesDefineEveryNewStringWithFormatParity() {
        val localesWithFile = resDir.listFiles { f -> f.isDirectory && File(f, "garaho_settings_v2.xml").isFile }
            ?.map { it.name }?.sorted().orEmpty()
        assertEquals("Expected exactly the 14 supported locale XMLs",
            expectedLocales.sorted(), localesWithFile)
        val base = parseLocaleStrings("values")
        for (key in newStringKeys) {
            assertTrue("default values missing $key", base.containsKey(key))
            assertTrue("default value for $key must not be blank", !base.getValue(key).isBlank())
        }
        val fmt = Regex("%(?:\\d+\\$)?[sdfxXeEgGcbo]")
        for (locale in expectedLocales) {
            val map = parseLocaleStrings(locale)
            val missing = newStringKeys.filterNot { map.containsKey(it) }
            assertTrue("$locale missing new strings: $missing", missing.isEmpty())
            for (key in newStringKeys) {
                val expectedFormats = fmt.findAll(base.getValue(key)).map { it.value }.sorted().toList()
                val actualFormats = fmt.findAll(map.getValue(key)).map { it.value }.sorted().toList()
                assertEquals("$locale format mismatch for $key", expectedFormats, actualFormats)
                assertTrue("$locale has a blank value for $key", map.getValue(key).isNotBlank())
            }
        }
    }

    // ---- BackupCatalog + portable codec ----------------------------------------------

    @Test fun backupCatalogOwnsEveryNewPreferenceExactlyOnce() {
        val catalogKeys = BackupCatalog.leaves.values.flatMap { it.keys }
        assertEquals("Catalog keys must be unique", catalogKeys.size, catalogKeys.toSet().size)
        for (key in newPreferenceKeys) {
            assertEquals("$key must have exactly one catalog owner", 1, catalogKeys.count { it == key })
            assertTrue("$key must be portable", Backup.portable(key))
        }
        // All five keys are exported by the full-catalog collection with their defaults.
        val defaults = newPreferenceKeys.associateWith { BackupCatalog.defaultValue(it) }
        assertEquals(TextColorPolicy.HOME_DEFAULT_MODE, defaults["visual.textColorMode"])
        assertEquals(TextColorPolicy.DEFAULT_VALUE, defaults["visual.textColorValue"])
        assertEquals(BackdropScrimPolicy.DEFAULT_MODE, defaults["visual.backdropTone"])
        assertEquals(TextColorPolicy.DRAWER_DEFAULT_MODE, defaults["garaho.drawer.textColorMode"])
        assertEquals(TextColorPolicy.DEFAULT_VALUE, defaults["garaho.drawer.textColorValue"])
    }

    @Test fun newPreferenceValuesRoundTripThroughThePortableFieldCodec() {
        val values = mapOf<String, Any>(
            "visual.textColorMode" to 4,
            "visual.textColorValue" to 0xFF112233.toInt(),
            "visual.backdropTone" to 2,
            "garaho.drawer.textColorMode" to 5,
            "garaho.drawer.textColorValue" to 0xFF445566.toInt()
        )
        val json = Backup.fieldsJson(values)
        for ((k, v) in values) assertEquals("$k escaped fieldsJson", v, json.get(k))
        val decoded = Backup.decodeFields(json, false)
        for ((k, v) in values) assertEquals("$k round-trip", v, decoded[k])
    }

    @Test fun outOfRangeModesAreRejectedButColourValuesAllowFullArgb() {
        for ((key, bad) in listOf(
            "visual.textColorMode" to 5,
            "visual.backdropTone" to 3,
            "garaho.drawer.textColorMode" to 6,
            "visual.textColorMode" to -1
        )) {
            try {
                Backup.decodeFields(JSONObject().put(key, bad), false)
                fail("Expected $key=$bad to be rejected")
            } catch (expected: IllegalArgumentException) {
                // expected: Backup's require() range check
            }
        }
        // ARGB values are full 32-bit ints (0xFFRRGGBB is negative in Kotlin/Int JSON).
        val decoded = Backup.decodeFields(JSONObject()
            .put("visual.textColorValue", 0xFF112233.toInt())
            .put("garaho.drawer.textColorValue", 0xFF445566.toInt()), false)
        assertEquals(0xFF112233.toInt(), decoded["visual.textColorValue"])
        assertEquals(0xFF445566.toInt(), decoded["garaho.drawer.textColorValue"])
    }

    // ---- wiring contracts -------------------------------------------------------------

    @Test fun settingsScreenWiresAllThreeRowsAndTheSharedPicker() {
        val src = File(javaDir, "zes/grh/garaho/GarahoSettingsScreen.kt").readText()
        for (token in listOf(
            "add(\"home_text_color\")", "add(\"theme_backdrop_tone\")", "add(\"drawer_text_color\")",
            "openTextColorPicker", "TextColorTarget.HOME", "TextColorTarget.DRAWER",
            "SettingsText.homeTextColorSummary", "SettingsText.drawerTextColorSummary",
            "BackdropScrimPolicy.nextTone", "BackdropScrimPolicy.tone(prefs)"
        )) assertTrue("missing Settings wiring token: $token", src.contains(token))
    }

    @Test fun pickerReusesTheMd2ScaffoldAndStaysUiAccentDecoupled() {
        val picker = File(javaDir, "zes/grh/core/theme/TextColorPickerScreen.kt")
        assertTrue("picker file missing", picker.isFile)
        val src = picker.readText()
        for (token in listOf(
            "KeypadVisualEditorScreen", "KeypadVisualNumberDialog", "UiTypography.TABULAR_FEATURES",
            "ColorPresets", "OptionPickerPopup", "TextColorPolicy.stepChannel",
            "settings_v2_text_color_preview_sample"
        )) assertTrue("missing picker token: $token", src.contains(token))
        assertFalse("picker must stay UiAccent-decoupled (no UiAccent reference)", src.contains("UiAccent"))
        assertFalse("picker must not read ui.accent", src.contains("ui.accent"))
        assertFalse("picker must not use old card/dialog colour editor", src.contains("KeypadColorEditor"))
    }
}
