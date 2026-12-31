package zes.grh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Locale-routing contract for the 14-language UI.
 *
 * Covers the exact BCP-47 locale table (script + region for all four Chinese variants),
 * legacy tag normalisation, the resource qualifier mapping (including zh-rMO), the Android 13
 * localeConfig, the absence of bundled CJK fonts, and the source-level textLocale wiring into
 * TextViews and custom Canvas TextPaints. All checks are plain JVM (no Android runtime needed to
 * construct a `java.util.Locale`).
 */
class LocalizationContractTest {

    private val resDir: File by lazy {
        listOf(File("app/src/main/res"), File("src/main/res"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
    }

    private val javaDir: File by lazy {
        listOf(File("app/src/main/java"), File("src/main/java"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
    }

    /** Exact BCP-47 choice -> Android resource directory that must back it. */
    private val expected = listOf(
        "zh-Hans-CN" to "values-zh-rCN",
        "zh-Hant-TW" to "values-zh-rTW",
        "zh-Hant-HK" to "values-zh-rHK",
        "zh-Hant-MO" to "values-zh-rMO",
        "en" to "values",
        "ja" to "values-ja",
        "ko" to "values-ko",
        "de" to "values-de",
        "fr" to "values-fr",
        "es" to "values-es",
        "ru" to "values-ru",
        "vi" to "values-vi",
        "ug" to "values-ug",
        "mn" to "values-mn"
    )

    @Test fun languageChoicesUseExactScriptQualifiedBcp47Tags() {
        assertEquals(expected.map { it.first }, Languages.tags)
        assertEquals(14, Languages.appChoices.size)
        assertEquals(14, Languages.appChoices.map { it.tag }.toSet().size)
        assertEquals(14, Languages.appChoices.map { it.label }.toSet().size)
        assertEquals(listOf("zh-Hans-CN", "zh-Hant-TW", "zh-Hant-HK", "zh-Hant-MO"), Localization.regionalChinese)
        for (choice in Languages.appChoices) {
            assertTrue("Label must be non-empty for ${choice.tag}", choice.label.isNotBlank())
        }
    }

    @Test fun everyChineseLocaleCarriesItsOwnScriptAndRegion() {
        val expectedChinese = listOf(
            Triple("zh-Hans-CN", "Hans", "CN"),
            Triple("zh-Hant-TW", "Hant", "TW"),
            Triple("zh-Hant-HK", "Hant", "HK"),
            Triple("zh-Hant-MO", "Hant", "MO")
        )
        for ((tag, script, region) in expectedChinese) {
            val locale = Localization.localeFor(tag)
            assertNotNull("Missing locale for $tag", locale)
            val loc = locale!!
            assertEquals("zh", loc.language)
            assertEquals("$tag must carry script $script", script, loc.script)
            assertEquals("$tag must carry region $region", region, loc.country)
            assertEquals(tag, loc.toLanguageTag())
        }
        for ((tag, _) in expected.drop(4)) {
            val locale = Localization.localeFor(tag)
            assertNotNull("Missing locale for $tag", locale)
            assertEquals(tag, locale!!.toLanguageTag())
        }
    }

    @Test fun zhMoNeverFallsBackToTaiwanOrHongKong() {
        val mo = Localization.localeFor("zh-Hant-MO")!!
        val tw = Localization.localeFor("zh-Hant-TW")!!
        val hk = Localization.localeFor("zh-Hant-HK")!!
        assertNotEquals("zh-MO must not collapse to zh-TW", tw, mo)
        assertNotEquals("zh-MO must not collapse to zh-HK", hk, mo)
        assertNotEquals(tw, hk)
        assertEquals("MO", mo.country)
        assertEquals("Hant", mo.script)
        assertEquals("zh-Hant-MO", mo.toLanguageTag())
        assertNotEquals("TW", mo.country)
        assertNotEquals("HK", mo.country)
        // A Taiwan-specific locale must not be silently reused for Macau.
        assertNotEquals(Localization.localeFor("zh-Hant-TW")!!.toLanguageTag(), mo.toLanguageTag())
    }

    @Test fun textLocaleMappingUsesTheExactSavedTagAndFallsBackToTheWindow() {
        assertEquals("zh-Hant-MO", Localization.textLocaleFor("zh-MO", Locale.US).toLanguageTag())
        assertEquals("zh-Hant-MO", Localization.textLocaleFor("zh-Hant-MO", Locale.TAIWAN).toLanguageTag())
        assertEquals("zh-Hant-HK", Localization.textLocaleFor("zh-Hant-HK", Locale.TAIWAN).toLanguageTag())
        assertEquals("zh-Hant-TW", Localization.textLocaleFor("zh-Hant-TW", Locale.US).toLanguageTag())
        assertEquals("zh-Hans-CN", Localization.textLocaleFor("zh-CN", Locale.US).toLanguageTag())
        assertEquals("ja", Localization.textLocaleFor("ja", Locale.US).toLanguageTag())
        assertEquals(Locale.US, Localization.textLocaleFor("", Locale.US))
        assertEquals(Locale.US, Localization.textLocaleFor("not-a-tag", Locale.US))
    }

    @Test fun legacyScriptFreeTagsNormaliseToExactLocales() {
        val legacy = mapOf(
            "zh-CN" to "zh-Hans-CN",
            "zh-TW" to "zh-Hant-TW",
            "zh-HK" to "zh-Hant-HK",
            "zh-MO" to "zh-Hant-MO",
            "zh_CN" to "zh-Hans-CN",
            "zh_hant_mo" to "zh-Hant-MO",
            "ZH-hant-hk" to "zh-Hant-HK"
        )
        for ((raw, canonical) in legacy) {
            assertEquals(canonical, Languages.canonicalTag(raw))
            assertEquals(canonical, Localization.canonicalTag(raw))
            assertEquals(canonical, Localization.localeFor(raw)!!.toLanguageTag())
            assertTrue("Legacy $raw must be accepted by backup validation", Languages.isKnownTag(raw))
        }
        assertEquals(setOf("zh-CN", "zh-TW", "zh-HK", "zh-MO"), Languages.legacyTags)
        for (legacyTag in Languages.legacyTags) assertTrue(Languages.isKnownTag(legacyTag))
        assertEquals("", Languages.canonicalTag(""))
        assertEquals("", Languages.canonicalTag("   "))
        assertNull(Localization.localeFor(""))
        assertNull(Localization.localeFor("xx-unknown"))
        assertFalse(Languages.isKnownTag("xx-unknown"))
    }

    @Test fun everyLanguageChoiceResolvesToItsRegionalResourceDirectory() {
        for ((tag, dir) in expected) {
            val folder = File(resDir, dir)
            assertTrue("$tag must resolve to $dir (${folder.absolutePath})", folder.isDirectory)
            val values = folder.listFiles { f -> f.isFile && f.name.endsWith(".xml") }.orEmpty()
            assertTrue("$dir must contain resources", values.isNotEmpty())
        }
        // The exact qualifier mapping that Android's locale matcher uses for the Chinese variants.
        assertEquals("values-zh-rCN", expected.first { it.first == "zh-Hans-CN" }.second)
        assertEquals("values-zh-rTW", expected.first { it.first == "zh-Hant-TW" }.second)
        assertEquals("values-zh-rHK", expected.first { it.first == "zh-Hant-HK" }.second)
        assertEquals("values-zh-rMO", expected.first { it.first == "zh-Hant-MO" }.second)
    }

    @Test fun android13LocaleConfigUsesTheSameExactTags() {
        val config = File(resDir, "xml/locales_config.xml")
        assertTrue("locales_config.xml must exist", config.isFile)
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(config)
            .getElementsByTagName("locale")
        val declared = (0 until nodes.length).mapNotNull { index ->
            val attrs = nodes.item(index).attributes ?: return@mapNotNull null
            (0 until attrs.length).map { attrs.item(it) }
                .firstOrNull { it.nodeName == "android:name" || it.localName == "name" }
                ?.nodeValue
        }.toSet()
        assertEquals(expected.map { it.first }.toSet(), declared)
        for (scriptFree in listOf("zh-CN", "zh-TW", "zh-HK", "zh-MO", "zh", "zh-Hans", "zh-Hant")) {
            assertFalse("localeConfig must not use script-free/ambiguous tag $scriptFree", declared.contains(scriptFree))
        }
    }

    @Test fun noBundledCjkFontsAreShipped() {
        // The only bundled typeface is the Latin-only VHENSSans family; regional Han glyphs
        // must come from the ROM's own system font fallback (hence textLocale propagation).
        val assets = File(resDir.parentFile, "assets")
        val fontFiles = File(assets, "fonts").listFiles { f ->
            f.isFile && f.extension.lowercase() in setOf("ttf", "otf", "ttc")
        }.orEmpty()
        assertTrue("VHENSSans font family is expected", fontFiles.isNotEmpty())
        assertTrue("Only VHENSSans may be bundled: ${fontFiles.map { it.name }}", fontFiles.all { it.name.startsWith("VHENSSans-") })
        assertTrue(
            "Bundled fonts must stay Latin-only (a CJK font would be megabytes): ${fontFiles.map { "${it.name}=${it.length()}" }}",
            fontFiles.all { it.length() < 500_000 }
        )
        assertFalse("No res/font CJK font resources may be added", File(resDir, "font").exists())
    }

    @Test fun exactLocaleWiringCoversConfigurationAndCanvasPaints() {
        fun src(rel: String) = File(javaDir, rel).readText()

        // API-aware wrapping: API 24+ LocaleList, API<24 Configuration.setLocale, Locale.Builder
        // for script+region Chinese locales, and process defaults for Paint/TextView creation.
        val loc = src("zes/grh/core/Localization.kt")
        assertTrue(loc.contains("Locale.Builder()"))
        assertTrue(loc.contains("config.setLocales(LocaleList(locale))"))
        assertTrue(loc.contains("config.setLocale(locale)"))
        assertTrue(loc.contains("LocaleList.setDefault(LocaleList(locale))"))
        assertTrue(loc.contains("Locale.setDefault(locale)"))
        assertTrue(loc.contains("Localization.wrap") || loc.contains("fun wrap("))
        assertTrue(loc.contains("fun applyTextLocale"))

        // Activity: attachBaseContext wraps with the exact tag; Home tree + tile canvas pinned.
        val home = src("zes/grh/ui/launcher/Home.kt")
        assertTrue(home.contains("Localization.wrap(base,tag)"))
        assertTrue(home.contains("Localization.installProcessLocale(tag)"))
        assertTrue(home.contains("Localization.applyTextLocale(root)"))
        assertTrue(home.contains("Localization.applyTextLocale(caption,tileTextLocale)"))
        assertTrue(home.contains("rectPainter.setTextLocale(tileTextLocale)"))

        // Dialog base: every KeypadDialog tree gets the exact text locale (covers TextViews in
        // Settings, editors, pickers, toasts/dialogs and Setup Wizard).
        val dialog = src("zes/grh/core/keypad/KeypadDialog.kt")
        assertTrue(dialog.contains("Localization.applyTextLocale(view)"))
        assertTrue(dialog.contains("Localization.applyTextLocale(window?.decorView)"))

        // Custom Canvas text paints: softkey bar, drawer, board, widgets and editors.
        val softkey = src("zes/grh/core/keypad/SoftkeyBarView.kt")
        assertTrue(softkey.contains("Localization.textLocale(context)"))
        assertTrue(softkey.contains("Localization.applyTextLocale(labelPaint, textLocale)"))
        val canvasPinned = listOf(
            "zes/grh/core/grid/Board.kt",
            "zes/grh/garaho/GarahoDrawerView.kt",
            "zes/grh/widget/weather/Weather.kt",
            "zes/grh/widget/alarm/AlarmTile.kt",
            "zes/grh/widget/controls/Controls.kt",
            "zes/grh/ui/launcher/LockScreen.kt",
            "zes/grh/widget/clock/ClockEditor.kt",
            "zes/grh/garaho/KeypadSubGridEditorDialog.kt",
            "zes/grh/core/theme/TextColorPickerScreen.kt",
            "zes/grh/ui/settings/IconSizePreview.kt"
        )
        for (rel in canvasPinned) {
            assertTrue(
                "$rel must pin the regional textLocale on its Canvas TextPaint",
                src(rel).contains("textLocale = Localization.textLocale(")
            )
        }
        val calendar = src("zes/grh/widget/calendar/CalendarTile.kt")
        assertTrue(calendar.contains("paint.textLocale = loc"))
        assertTrue(calendar.contains("Localization.localeFor(tag)"))
        assertTrue(src("zes/grh/ui/launcher/AppTileLayout.kt").contains("fun setTextLocale(locale: java.util.Locale)"))
    }
}
