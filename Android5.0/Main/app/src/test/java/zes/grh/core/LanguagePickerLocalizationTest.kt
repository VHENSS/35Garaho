package zes.grh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Language-picker localization contract.
 *
 *  - The four Chinese options are universal native endonyms, byte-for-byte identical in all
 *    14 UI locales (`简体中文（中国大陆）`, `繁體中文（中國台灣）`, `繁體中文（中國香港）`,
 *    `繁體中文（中國澳門）`). They are never translated into other UI languages.
 *  - Only the "Follow System" row is localized per UI locale.
 *  - Every explicit language-picker row pins its own exact BCP-47 `textLocale`, and so does the
 *    Settings language current-value summary, so native glyphs render under any UI language.
 *  - Picker highlight maps all 14 explicit tags + Follow System; pinned rows stay single-line
 *    within the 320dp budget while the radio highlight stays intact.
 */
class LanguagePickerLocalizationTest {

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

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private val nameKeys = listOf(
        "language_name_zh_hans_cn",
        "language_name_zh_hant_tw",
        "language_name_zh_hant_hk",
        "language_name_zh_hant_mo"
    )

    /** Exact universal native endonyms: identical in every UI locale, in this order. */
    private val universalChineseEndonyms = listOf(
        "简体中文（中国大陆）",
        "繁體中文（中國台灣）",
        "繁體中文（中國香港）",
        "繁體中文（中國澳門）"
    )

    private val appChoiceTags = listOf(
        "zh-Hans-CN", "zh-Hant-TW", "zh-Hant-HK", "zh-Hant-MO",
        "en", "ja", "ko", "de", "fr", "es", "ru", "vi", "ug", "mn"
    )

    /**
     * Per-locale Chinese labels used in widget language lists and guide copy.
     * Checked below to ensure consistent qualified regional labels across resources.
     */
    private val localizedLegacyLabels = mapOf(
        "values" to listOf(
            "Chinese (Mainland China)", "Chinese (Taiwan, China)",
            "Chinese (Hong Kong, China)", "Chinese (Macao, China)"
        ),
        "values-zh-rCN" to listOf(
            "简体中文（中国大陆）", "繁體中文（中国台湾）",
            "繁體中文（中国香港）", "繁體中文（中国澳门）"
        ),
        "values-zh-rTW" to listOf(
            "簡體中文（中國大陸）", "繁體中文（中國臺灣）",
            "繁體中文（中國香港）", "繁體中文（中國澳門）"
        ),
        "values-zh-rHK" to listOf(
            "簡體中文（中國大陸）", "繁體中文（中國台灣）",
            "繁體中文（中國香港）", "繁體中文（中國澳門）"
        ),
        "values-zh-rMO" to listOf(
            "簡體中文（中國大陸）", "繁體中文（中國台灣）",
            "繁體中文（中國香港）", "繁體中文（中國澳門）"
        ),
        "values-ja" to listOf(
            "中国語（中国大陸）", "中国語（中国台湾）", "中国語（中国香港）", "中国語（中国マカオ）"
        ),
        "values-ko" to listOf(
            "중국어(중국 본토)", "중국어(중국 타이완)", "중국어(중국 홍콩)", "중국어(중국 마카오)"
        ),
        "values-de" to listOf(
            "Chinesisch (Festlandchina)", "Chinesisch (Taiwan, China)",
            "Chinesisch (Hongkong, China)", "Chinesisch (Macao, China)"
        ),
        "values-es" to listOf(
            "Chino (China continental)", "Chino (Taiwán, China)",
            "Chino (Hong Kong, China)", "Chino (Macao, China)"
        ),
        "values-fr" to listOf(
            "Chinois (Chine continentale)", "Chinois (Taïwan, Chine)",
            "Chinois (Hong Kong, Chine)", "Chinois (Macao, Chine)"
        ),
        "values-ru" to listOf(
            "Китайский (материковый Китай)", "Китайский (Тайвань, Китай)",
            "Китайский (Гонконг, Китай)", "Китайский (Макао, Китай)"
        ),
        "values-vi" to listOf(
            "Tiếng Trung (Trung Quốc đại lục)", "Tiếng Trung (Đài Loan, Trung Quốc)",
            "Tiếng Trung (Hồng Kông, Trung Quốc)", "Tiếng Trung (Ma Cao, Trung Quốc)"
        ),
        "values-mn" to listOf(
            "Хятад хэл (Хятадын эх газар)", "Хятад хэл (Тайвань, Хятад)",
            "Хятад хэл (Хонг Конг, Хятад)", "Хятад хэл (Макао, Хятад)"
        ),
        "values-ug" to listOf(
            "خەنزۇچە (جۇڭگو چوڭ قۇرۇقلۇقى)", "خەنزۇچە (تايۋان، جۇڭگو)",
            "خەنزۇچە (شياڭگاڭ، جۇڭگو)", "خەنزۇچە (ئاۋمېن، جۇڭگو)"
        )
    )

    private fun parseFileValues(file: File): List<Pair<String, String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val out = mutableListOf<Pair<String, String>>()
        val strings = doc.getElementsByTagName("string")
        for (i in 0 until strings.length) {
            val e = strings.item(i)
            val name = e.attributes?.getNamedItem("name")?.nodeValue ?: continue
            out += name to (e.textContent ?: "")
        }
        val arrays = doc.getElementsByTagName("string-array")
        for (i in 0 until arrays.length) {
            val arr = arrays.item(i)
            val name = arr.attributes?.getNamedItem("name")?.nodeValue ?: continue
            val children = arr.childNodes
            for (j in 0 until children.length) {
                val item = children.item(j)
                if (item.nodeName == "item") out += "$name[$j]" to (item.textContent ?: "")
            }
        }
        return out
    }

    private fun stringMap(locale: String, file: String): Map<String, String> =
        parseFileValues(File(resDir, "$locale/$file")).toMap()

    /** Rough 320dp text measurement: full-width glyphs = 1em, Latin/Cyrillic/Arabic = ~0.58em. */
    private fun estimatedWidthDp(label: String, textSp: Float): Float {
        var w = 0f
        for (ch in label) {
            w += when {
                ch.isWhitespace() -> textSp * 0.28f
                ch.code >= 0x2E80 -> textSp
                else -> textSp * 0.58f
            }
        }
        return w
    }

    // ---------------------------------------------------------------- universal endonyms

    @Test fun all14LocalesUseIdenticalUniversalNativeChineseEndonyms() {
        val tables = linkedMapOf<String, List<String>>()
        for (loc in locales) {
            val file = File(resDir, "$loc/garaho_language_names.xml")
            assertTrue("$loc missing garaho_language_names.xml", file.isFile)
            val map = stringMap(loc, "garaho_language_names.xml")
            assertEquals("$loc language-name key set", nameKeys.toSet(), map.keys)
            val labels = nameKeys.map { map.getValue(it) }
            assertEquals("$loc must use the exact universal native endonyms", universalChineseEndonyms, labels)
            tables[loc] = labels
            for (label in labels) {
                assertFalse("$loc '$label' must not be an unqualified autonym", label in BARE_AUTONYMS)
                assertTrue("$loc '$label' must keep the full regional endonym", label.contains("中国") || label.contains("中國"))
                assertTrue("$loc '$label' must stay 320dp-safe (<= 40 chars)", label.length <= 40)
                assertFalse("$loc '$label' must not contain a format placeholder", label.contains('%'))
                // Native endonyms only: no Latin/ASCII translation words (e.g. "Chinese").
                assertFalse("$loc '$label' must not be translated into Latin text",
                    label.any { it in 'A'..'Z' || it in 'a'..'z' })
            }
            assertTrue("$loc labels must be distinct", labels.toSet().size == 4)
            assertTrue("$loc Simplified option is 简体中文", labels[0].startsWith("简体中文（"))
            for (i in 1..3) assertTrue("$loc Traditional option is 繁體中文", labels[i].startsWith("繁體中文（"))
            assertTrue("$loc TW endonym", labels[1].endsWith("中國台灣）"))
            assertTrue("$loc HK endonym", labels[2].endsWith("中國香港）"))
            assertTrue("$loc MO endonym", labels[3].endsWith("中國澳門）"))
        }
        assertEquals("all 14 locale tables must contain identical labels", 1, tables.values.toSet().size)
        // The four Chinese options must never be translated into the other 10 UI languages.
        for (loc in locales) {
            if (loc == "values") continue
            for (i in universalChineseEndonyms.indices) {
                assertEquals("$loc ${nameKeys[i]} must stay the universal native endonym",
                    universalChineseEndonyms[i], tables.getValue(loc)[i])
            }
        }

        // Pure-JVM fallback table + tag order agree with the resources.
        assertEquals(universalChineseEndonyms, Languages.appChoices.take(4).map { it.label })
        assertEquals(appChoiceTags, Languages.tags)
        assertEquals(14, Languages.appChoices.size)
        assertEquals(14, Languages.appChoices.map { it.tag }.toSet().size)
        assertEquals(14, Languages.appChoices.map { it.label }.toSet().size)
    }

    @Test fun followSystemRowIsLocalizedInAll14Locales() {
        val values = linkedMapOf<String, String>()
        for (loc in locales) {
            val map = stringMap(loc, "garaho_ui_strings.xml")
            val label = map["gui_s_095"]
            assertNotNull("$loc missing Follow System string gui_s_095", label)
            assertTrue("$loc Follow System label must not be blank", label!!.isNotBlank())
            values[loc] = label
        }
        assertEquals("English base Follow System", "Follow System", values["values"])
        for ((loc, label) in values) {
            if (loc == "values") continue
            assertNotEquals("$loc Follow System row must be localized, not English", "Follow System", label)
            assertFalse("$loc Follow System row must not reuse a Chinese endonym", label in universalChineseEndonyms)
            assertTrue("$loc Follow System label is 320dp-safe (<= 24 chars)", label.length <= 24)
        }
        assertEquals("跟随系统", values["values-zh-rCN"])
        for (loc in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            assertEquals("跟隨系統", values[loc])
        }
        assertTrue("ja Follow System", values.getValue("values-ja").contains("システム"))
        assertTrue("ko Follow System", values.getValue("values-ko").contains("시스템"))
        assertTrue("Follow System must have a genuinely localized table, not one shared word",
            values.values.toSet().size >= 10)

        // The language-name table has no per-locale Follow System value: only the four universal
        // endonyms are defined there, and the localized row lives in gui_s_095 instead.
        for (loc in locales) {
            val names = stringMap(loc, "garaho_language_names.xml")
            assertFalse("$loc language-name file must not carry a localized Follow System key",
                names.keys.any { it.contains("follow", ignoreCase = true) })
        }
    }

    // ---------------------------------------------------------------- resource/compat scans

    @Test fun noUnqualifiedRegionLabelsRemainInAnyLocaleResources() {
        val hanBare = Regex("""(?<!中國)(?<!中国)(?:台灣|臺灣|香港|澳門)""")
        val enRegion = Regex("""(?i)(Taiwan|Hong Kong|Macao|Macau)""")
        val expectedLabels = (localizedLegacyLabels.values.flatten() + universalChineseEndonyms).toSet()
        val offenders = mutableListOf<String>()
        for (loc in locales) {
            val dir = File(resDir, loc)
            for (f in dir.listFiles { x -> x.isFile && x.name.endsWith(".xml") }.orEmpty()) {
                for ((name, value) in parseFileValues(f)) {
                    if (hanBare.containsMatchIn(value)) {
                        offenders += "$loc/${f.name} $name (unqualified Chinese region label): ${value.take(90)}"
                    }
                    if (loc == "values" && enRegion.containsMatchIn(value) && value !in expectedLabels) {
                        offenders += "values/${f.name} $name (unqualified English region label): ${value.take(90)}"
                    }
                }
            }
        }
        assertTrue("Unqualified regional labels found: ${offenders.take(12)}", offenders.isEmpty())
    }

    @Test fun widgetAndGuideLanguageListsKeepConsistentChineseLabels() {
        // Clock-widget language lists and guide language enumerations keep their full
        // localized Chinese variant labels instead of bare 简体中文/簡體中文.
        for (loc in locales) {
            val widgets = stringMap(loc, "widgets.xml")
            val clockLanguages = widgets["widget_clock_languages"]
                ?: error("$loc missing widget_clock_languages")
            val entries = clockLanguages.split(',')
            assertEquals("$loc clock language entries", 5, entries.size)
            assertTrue("$loc clock language list must use ${localizedLegacyLabels.getValue(loc)[0]}",
                entries.contains(localizedLegacyLabels.getValue(loc)[0]))
            assertFalse("$loc clock language list has a bare Chinese label",
                entries.any { it == "简体中文" || it == "簡體中文" })
        }
        for (loc in listOf("values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ko", "values-vi", "values-mn", "values-ug")) {
            val guide = File(resDir, "$loc/guide.xml").readText()
            assertTrue("$loc guide should show ${localizedLegacyLabels.getValue(loc)[0]}",
                guide.contains(localizedLegacyLabels.getValue(loc)[0]))
        }
        // No resource string may retain a bare Simplified-Chinese language label.
        val bareLabel = Regex("""(?:简体中文|簡體中文)(?!（(?:中国大陆|中國大陸)）)""")
        for (loc in locales) {
            val dir = File(resDir, loc)
            for (f in dir.listFiles { x -> x.isFile && x.name.endsWith(".xml") }.orEmpty()) {
                for ((name, value) in parseFileValues(f)) {
                    assertFalse("$loc/${f.name} $name has a bare Simplified-Chinese label: ${value.take(80)}",
                        bareLabel.containsMatchIn(value))
                }
            }
        }
    }

    // ---------------------------------------------------------------- highlight + picker wiring

    @Test fun languagePickerHighlightsActiveExplicitLocaleAndKeepsFollowSystem() {
        // 0 = Follow System; 1..14 = Languages.tags order.
        assertEquals(0, Languages.languagePickerIndex(""))
        assertEquals(0, Languages.languagePickerIndex("   "))
        assertEquals(0, Languages.languagePickerIndex("xx-unknown"))
        assertEquals(0, Languages.languagePickerIndex("fr-FR"))
        for ((i, tag) in Languages.tags.withIndex()) {
            assertEquals("row for $tag", i + 1, Languages.languagePickerIndex(tag))
        }
        // Legacy script-free tags map to their canonical explicit row (not Follow System).
        assertEquals(1, Languages.languagePickerIndex("zh-CN"))
        assertEquals(2, Languages.languagePickerIndex("zh-TW"))
        assertEquals(3, Languages.languagePickerIndex("zh-HK"))
        assertEquals(4, Languages.languagePickerIndex("zh-MO"))
        assertEquals(5, Languages.languagePickerIndex("en"))
        assertEquals(14, Languages.languagePickerIndex("mn"))
        assertEquals(15, Languages.tags.size + 1)

        // ContextMenuDialog seeds keyboard focus on the selected addChoice row.
        val menu = File(javaDir, "zes/grh/garaho/ContextMenuDialog.kt").readText()
        assertTrue("addChoice selected rows exist", menu.contains("val selected: Boolean? = null"))
        assertTrue("show() seeds selectedIndex from selected==true",
            menu.contains("items.indexOfFirst { it.selected == true }") && menu.contains("selectedIndex = it"))
        assertTrue("active highlight still keys off selectedIndex", menu.contains("val active = i == selectedIndex"))
        assertTrue("radio rows still render the active selection",
            menu.contains("selectedState = items[i].selected == true"))

        // Language picker adds Follow System + universal native endonyms as radio rows and
        // highlights the active row (activeIndex 0 = follow system, i+1 = explicit locale).
        val coordinator = File(javaDir, "zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue(coordinator.contains("Languages.languagePickerIndex"))
        assertTrue(coordinator.contains("Localization.localizedLanguageChoices"))
        assertTrue(coordinator.contains("menu.addChoice(home.getString(R.string.gui_s_095), activeIndex == 0)"))
        assertTrue(coordinator.contains("activeIndex == i + 1"))
        assertFalse("language picker must not add non-selectable follow-system rows",
            coordinator.contains("menu.add(home.getString(R.string.gui_s_095))"))

        // Localized label mapping lives in Localization and covers all four Chinese variants.
        val loc = File(javaDir, "zes/grh/core/Localization.kt").readText()
        for (key in nameKeys) assertTrue("Localization must map $key", loc.contains(key))
        assertTrue(loc.contains("localizedLanguageChoices"))
    }

    @Test fun languagePickerPinsExactPerRowTextLocalesForEveryOption() {
        // Every explicit choice's exact BCP-47 text locale: script+region for Chinese, and the
        // matching language for ja/ko/en/de/... so each endonym shapes with its own glyphs.
        for (tag in appChoiceTags) {
            val locale = Localization.localeFor(tag)
            assertNotNull("$tag must resolve to a Locale", locale)
            assertEquals("$tag BCP-47 tag", tag, locale!!.toLanguageTag())
            assertEquals("$tag per-row textLocale", locale, Localization.choiceTextLocale(tag))
        }
        assertEquals("zh-Hans-CN", Localization.choiceTextLocale("zh-Hans-CN")!!.toLanguageTag())
        assertEquals("zh-Hant-TW", Localization.choiceTextLocale("zh-Hant-TW")!!.toLanguageTag())
        assertEquals("zh-Hant-HK", Localization.choiceTextLocale("zh-Hant-HK")!!.toLanguageTag())
        assertEquals("zh-Hant-MO", Localization.choiceTextLocale("zh-Hant-MO")!!.toLanguageTag())
        assertEquals("ja", Localization.choiceTextLocale("ja")!!.toLanguageTag())
        assertEquals("ko", Localization.choiceTextLocale("ko")!!.toLanguageTag())
        assertEquals("en", Localization.choiceTextLocale("en")!!.toLanguageTag())
        // Legacy tags still resolve to the correct region's shaping locale.
        assertEquals("zh-Hant-MO", Localization.choiceTextLocale("zh-MO")!!.toLanguageTag())
        assertEquals("zh-Hans-CN", Localization.choiceTextLocale("zh-CN")!!.toLanguageTag())
        assertNull("Follow System inherits the UI locale", Localization.choiceTextLocale(""))
        assertNull("unknown tag inherits the UI locale", Localization.choiceTextLocale("xx-unknown"))

        val menu = File(javaDir, "zes/grh/garaho/ContextMenuDialog.kt").readText()
        assertTrue("MenuItem carries an optional textLocale", menu.contains("val textLocale: Locale? = null"))
        assertTrue("addChoice accepts optional textLocale without breaking existing callers",
            Regex("""fun addChoice\(\s*label: String,\s*selected: Boolean,\s*textLocale: Locale\? = null,\s*action: \(\) -> Unit\s*\)""")
                .containsMatchIn(menu))
        assertTrue("each row TextView gets its own textLocale",
            menu.contains("items[i].textLocale?.let { tv.textLocale = it }"))
        assertTrue("row locale writes TextView.textLocale", menu.contains("rows[i].textLocale = locale"))
        assertTrue("per-row locales are re-applied after show()", menu.contains("applyRowTextLocales()"))
        assertTrue("textLocale must be applied after KeypadDialog.onStart pinned the UI locale",
            menu.indexOf("applyRowTextLocales()", menu.indexOf("PanelMotion.applyInstant(dialog)")) >
                menu.indexOf("dialog.show()", menu.indexOf("PanelMotion.applyInstant(dialog)")))

        val coordinator = File(javaDir, "zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue("language picker passes each choice's exact locale to addChoice",
            coordinator.contains("zes.grh.core.Localization.choiceTextLocale(choice.tag)"))
        assertTrue("picker still seeds the active explicit row", coordinator.contains("activeIndex == i + 1"))
        assertTrue("Follow System row stays localized & unpinned",
            coordinator.contains("menu.addChoice(home.getString(R.string.gui_s_095), activeIndex == 0)"))
        // The four Chinese options keep universal native labels when added (not translated).
        assertTrue("picker uses the choice's native endonym label", coordinator.contains("choice.label"))
    }

    @Test fun settingsLanguageSummaryShowsTheNativeEndonymWithItsOwnTextLocale() {
        // Pure mapping: explicit tags → own endonym + own shaping locale; Follow System → nulls.
        for ((i, tag) in appChoiceTags.withIndex()) {
            assertEquals("$tag summary endonym", Languages.appChoices[i].label, Languages.endonymForTag(tag))
            if (i < 4) {
                assertEquals("$tag summary must be the universal endonym",
                    universalChineseEndonyms[i], Languages.endonymForTag(tag))
            }
            assertEquals("$tag summary textLocale", Localization.localeFor(tag), Localization.choiceTextLocale(tag))
        }
        assertEquals("繁體中文（中國香港）", Languages.endonymForTag("zh-HK"))
        assertEquals("zh-Hant-HK", Localization.choiceTextLocale("zh-HK")!!.toLanguageTag())
        assertEquals("简体中文（中国大陆）", Languages.endonymForTag("zh-CN"))
        assertNull("Follow System has no explicit summary endonym", Languages.endonymForTag(""))
        assertNull("unknown tag has no explicit summary endonym", Languages.endonymForTag("xx-unknown"))
        assertNull("Follow System inherits UI text locale", Localization.choiceTextLocale(""))

        val settings = File(javaDir, "zes/grh/garaho/GarahoSettingsScreen.kt").readText()
        assertTrue("open_lang row provides the current-language summary value",
            settings.contains("valueProvider = { languageSummary() }"))
        assertTrue("open_lang row provides the current-language summary textLocale",
            settings.contains("valueLocale = { languageSummaryLocale() }"))
        assertTrue("summary uses the native endonym for explicit locales",
            settings.contains("Languages.endonymForTag(Localization.appTag(activity))"))
        assertTrue("summary only localizes Follow System",
            settings.contains("?: activity.getString(R.string.gui_s_095)"))
        assertTrue("summary locale follows the current explicit tag",
            settings.contains("Localization.choiceTextLocale(Localization.appTag(activity))"))
        assertTrue("value pill pins its own per-row locale on build",
            settings.contains("pillLocale(item)?.let { valTv.textLocale = it }"))
        assertTrue("value pills re-apply per-row locale on refresh",
            settings.contains("applyValueLocales()"))
        val showBody = settings.substringAfter("    fun show() {")
        assertTrue("value locales are re-applied after KeypadDialog.onStart pinned the UI locale",
            showBody.indexOf("applyValueLocales()") > showBody.indexOf("dialog.show()"))

        // Settings summary width budget at 320dp (45% value column, minus 10dp start padding)
        // at the default value text size (13sp): the 10-glyph universal endonyms must fit.
        val summaryTextBudgetDp = 320f * 0.45f - 10f
        for (label in universalChineseEndonyms) {
            assertTrue("summary '$label' must fit one line at 320dp: ${estimatedWidthDp(label, 13f)}dp",
                estimatedWidthDp(label, 13f) <= summaryTextBudgetDp)
        }
    }

    @Test fun languagePickerRowsStaySingleLineWithin320dp() {
        // ContextMenuDialog row budget at 320dp:
        // 320 - 16dp row end padding - (6+3+7)dp indicator block - (10+22)dp radio block = 256dp.
        val pickerTextBudgetDp = 320f - 16f - 16f - 32f
        val followLabels = locales.map { stringMap(it, "garaho_ui_strings.xml").getValue("gui_s_095") }
        val allPickerLabels = (Languages.appChoices.map { it.label } + followLabels).toSet()
        for (label in allPickerLabels) {
            val width = estimatedWidthDp(label, 15f)
            assertTrue("picker row '$label' must fit single-line at 320dp (est ${width}dp > $pickerTextBudgetDp)",
                width <= pickerTextBudgetDp)
            assertTrue("picker row '$label' must be short enough for one line", label.length <= 18)
        }
        // The four universal Chinese endonyms must be far inside the single-line budget.
        for (label in universalChineseEndonyms) {
            assertTrue("endonym '$label' must fit one line", estimatedWidthDp(label, 15f) <= pickerTextBudgetDp - 60f)
        }

        val menu = File(javaDir, "zes/grh/garaho/ContextMenuDialog.kt").readText()
        assertTrue("locale-pinned picker rows are single-line at 320dp",
            menu.contains("maxLines = if (items[i].textLocale != null) 1 else 2"))
        assertTrue("rows ellipsize rather than overflow", menu.contains("ellipsize = TextUtils.TruncateAt.END"))
        assertTrue("52dp minimum row height is kept", menu.contains("minimumHeight = dp(52)"))
        assertTrue("radio column is accounted for", menu.contains("LinearLayout.LayoutParams(dp(22), dp(22))"))
        // Selection highlight is still applied via the shared active predicate + radio state.
        assertTrue("selected row highlight remains", menu.contains("val active = i == selectedIndex"))
        // Decorative left rail stays hidden; tonal wash + radio remain.
        assertTrue("decorative left indicator stays hidden",
            menu.contains("indicator.visibility = View.GONE"))
        assertTrue("selected radio state remains", menu.contains("selectedState = items[i].selected == true"))
    }

    private companion object {
        val BARE_AUTONYMS = setOf(
            "简体中文", "簡體中文", "繁体中文", "繁體中文", "中文", "Chinese", "中国語", "中國語", "중국어",
            "Chinesisch", "Chino", "Chinois", "Китайский", "Tiếng Trung", "Хятад хэл", "خەنزۇچە"
        )
    }
}
