package zes.grh.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM coverage for the keypad Guide/Overview/About reader model:
 *  - all 14 localizations of guide.xml survive the markup parser and stop chunker intact;
 *  - GuideReaderState walks every chapter/body stop, toggles the accordion, switches chapters;
 *  - About links/assets/module grouping cover the legacy About screen with no lost dependency.
 */
class KeypadReaderModelTest {

    // -----------------------------------------------------------------------------------------
    //  Fixtures / helpers
    // -----------------------------------------------------------------------------------------

    private val localeDirs: List<String> = File("src/main/res").listFiles()!!
        .filter { it.isDirectory && it.name != "values-v28" && it.name != "values-v29" }
        .filter { File(it, "guide.xml").isFile }
        .map { it.name }
        .sorted()

    private fun androidString(raw: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val n = raw[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    '\'' -> sb.append('\'')
                    '"' -> sb.append('"')
                    'u' -> {
                        if (i + 5 < raw.length) {
                            sb.append(raw.substring(i + 2, i + 6).toInt(16).toChar())
                            i += 4
                        }
                    }
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** Reads all <string> and <string-array> resources from one values-&lt;locale&gt;/name XML file. */
    private fun resources(locale: String, fileName: String): Map<String, List<String>> {
        val file = File("src/main/res/$locale/$fileName")
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val out = linkedMapOf<String, MutableList<String>>()
        for (i in 0 until root.childNodes.length) {
            val node = root.childNodes.item(i)
            if (node !is Element) continue
            val name = node.getAttribute("name")
            when (node.tagName) {
                "string" -> out[name] = mutableListOf(androidString(node.textContent))
                "string-array" -> {
                    val items = ArrayList<String>()
                    for (j in 0 until node.childNodes.length) {
                        val child = node.childNodes.item(j)
                        if (child is Element && child.tagName == "item") {
                            items += androidString(child.textContent)
                        }
                    }
                    out[name] = items
                }
            }
        }
        return out
    }

    /** Merges every values-&lt;locale&gt; XML file of one locale (reader labels live in several files). */
    private fun allResources(locale: String): Map<String, List<String>> {
        val merged = linkedMapOf<String, List<String>>()
        val files = File("src/main/res/$locale").listFiles()?.filter { it.isFile && it.extension == "xml" }
            ?.sortedBy { it.name }.orEmpty()
        for (file in files) merged.putAll(resources(locale, file.name))
        return merged
    }

    private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim()
    private fun stem(s: String) = s.replace(Regex("\\s+"), "")

    /** Removes the tiny guide markup only; used as an independent content-completeness oracle. */
    private fun stripMarkup(source: String): String =
        source.replace("\r\n", "\n").replace('\r', '\n').split('\n').joinToString(" ") { raw ->
            val line = raw.trim()
            when {
                line.startsWith("## ") -> line.removePrefix("## ").trim()
                line.startsWith("- ") -> line.removePrefix("- ").trim()
                line.startsWith("! ") -> line.removePrefix("! ").trim()
                else -> line
            }
        }

    // -----------------------------------------------------------------------------------------
    //  Guide markup + chunking
    // -----------------------------------------------------------------------------------------

    @Test fun allGuideAndOverviewChaptersAreParsedAndKeptIntactInAllFourteenLocales() {
        assertEquals("expected 14 localized guide.xml files", 14, localeDirs.size)
        assertTrue(localeDirs.containsAll(listOf("values", "values-ja", "values-zh-rCN", "values-vi", "values-ug")))
        for (locale in localeDirs) {
            val values = resources(locale, "guide.xml")
            val guideTitles = values["guide_titles"].orEmpty()
            val guideBodies = values["guide_bodies"].orEmpty()
            val overviewTitles = values["overview_titles"].orEmpty()
            val overviewBodies = values["overview_bodies"].orEmpty()
            assertEquals("$locale guide_titles", 8, guideTitles.size)
            assertEquals("$locale guide_bodies", 8, guideBodies.size)
            assertEquals("$locale overview_titles", 6, overviewTitles.size)
            assertEquals("$locale overview_bodies", 6, overviewBodies.size)
            for (title in guideTitles + overviewTitles) assertTrue("$locale empty title", title.isNotBlank())

            for ((label, bodies) in listOf("guide" to guideBodies, "overview" to overviewBodies)) {
                for ((index, body) in bodies.withIndex()) {
                    val blocks = GuideMarkup.parse(body)
                    assertTrue("$locale $label[$index] parsed no blocks", blocks.isNotEmpty())
                    // Independent markup-strip oracle: every non-whitespace character of the
                    // localized body must be present in the parsed blocks (no chapter text lost).
                    assertEquals(
                        "$locale $label[$index] parser lost content",
                        stem(stripMarkup(body)),
                        stem(blocks.joinToString(" ") { it.text })
                    )
                    val chunks = GuideSections.chunks(body)
                    assertTrue("$locale $label[$index] produced no stops", chunks.isNotEmpty())
                    for (chunk in chunks) {
                        assertTrue("$locale $label[$index] empty stop", chunk.text.isNotBlank())
                        assertTrue(
                            "$locale $label[$index] chunk ${chunk.text.length} > limit",
                            chunk.text.length <= ReaderTextChunks.GUIDE_MAX_CHARS
                        )
                        assertTrue(chunk.section >= 0)
                    }
                    assertEquals(
                        "$locale $label[$index] chunker lost content",
                        stem(stripMarkup(body)),
                        stem(chunks.joinToString(" ") { it.text })
                    )
                }
            }
        }
    }

    @Test fun markupKindsAndContinuationsMatchLegacyGuideSemantics() {
        val source =
            "## Section one\n" +
                "- first bullet\n" +
                "  continued on the next line\n" +
                "- second bullet\n" +
                "\n" +
                "! Remember this\n" +
                "\n" +
                "Plain paragraph\n" +
                "spans two lines."
        val blocks = GuideMarkup.parse(source)
        assertEquals(
            listOf(
                GuideBlock(GuideBlockKind.HEADING, "Section one"),
                GuideBlock(GuideBlockKind.BULLET, "first bullet continued on the next line"),
                GuideBlock(GuideBlockKind.BULLET, "second bullet"),
                GuideBlock(GuideBlockKind.NOTE, "Remember this"),
                GuideBlock(GuideBlockKind.PARAGRAPH, "Plain paragraph spans two lines.")
            ),
            blocks
        )
        assertEquals(1, GuideMarkup.sectionCount(source))
        assertEquals(listOf(GuideBlock(GuideBlockKind.HEADING, "Only heading")), GuideMarkup.parse("## Only heading"))
        assertEquals(
            listOf(GuideBlock(GuideBlockKind.HEADING, "A"), GuideBlock(GuideBlockKind.BULLET, "x")),
            GuideMarkup.parse("## A\r\n- x\r\n")
        )
        assertTrue(GuideMarkup.parse("   \n\n  ").isEmpty())
        assertEquals(0, GuideMarkup.sectionCount("A paragraph without headings."))
    }

    @Test fun longLocalizedChunksSplitAtSentenceOrWordBoundariesWithoutDroppingCharacters() {
        val sentence = "The quick brown fox jumps over the lazy dog. "
        val english = sentence.repeat(40)
        val englishChunks = ReaderTextChunks.split(english, 120)
        assertTrue(englishChunks.size > 1)
        for (chunk in englishChunks) {
            assertTrue(chunk.isNotEmpty())
            assertTrue("chunk too long: ${chunk.length}", chunk.length <= 120)
        }
        assertEquals(stem(english), stem(englishChunks.joinToString(" ")))

        val cjkSentence = "这是一段用于测试阅读器分块的中文句子，不能丢字。"
        val cjk = cjkSentence.repeat(20)
        val cjkChunks = ReaderTextChunks.split(cjk, 60)
        assertTrue(cjkChunks.size > 1)
        for (chunk in cjkChunks) assertTrue("CJK chunk ${chunk.length} > 60", chunk.length <= 60)
        assertEquals(stem(cjk), stem(cjkChunks.joinToString(" ")))

        // An unbroken run (URL/token) still gets cut rather than silently truncated.
        val token = "x".repeat(300)
        val tokenChunks = ReaderTextChunks.split(token, 100)
        assertEquals(3, tokenChunks.size)
        assertEquals(token, tokenChunks.joinToString(""))
        for (chunk in tokenChunks) assertEquals(100, chunk.length)

        assertEquals(emptyList<String>(), ReaderTextChunks.split("   \n  ", 100))
        assertEquals(listOf("short text"), ReaderTextChunks.split("  short text  ", 100))
    }

    @Test fun guideSectionsTreatHeadingsAsOwnStopsAndNumberSectionsFromZero() {
        val body = "## Alpha\n- a1\n- a2\n\n## Beta\n- b1\n\n## Gamma\n- c1"
        val chunks = GuideSections.chunks(body)
        assertEquals(
            listOf(
                GuideBlockKind.HEADING, GuideBlockKind.BULLET, GuideBlockKind.BULLET,
                GuideBlockKind.HEADING, GuideBlockKind.BULLET,
                GuideBlockKind.HEADING, GuideBlockKind.BULLET
            ),
            chunks.map { it.kind }
        )
        assertEquals(listOf(0, 0, 0, 1, 1, 2, 2), chunks.map { it.section })
        assertEquals(3, GuideSections.sectionCount(body))
        assertEquals(0, GuideSections.sectionCount("no headings here"))
    }

    // -----------------------------------------------------------------------------------------
    //  GuideReaderState (accordion) navigation
    // -----------------------------------------------------------------------------------------

    @Test fun guideReaderStateStartsAtFirstChapterAndWalksEveryStopWithWrap() {
        val state = GuideReaderState(3, listOf(2, 1, 3))
        assertEquals(
            listOf(
                GuideStop.Lead, GuideStop.Header(0), GuideStop.Header(1),
                GuideStop.Header(2), GuideStop.OtherDocument, GuideStop.Footer
            ),
            state.stops
        )
        assertEquals(1, state.selected)
        assertEquals(GuideStop.Header(0), state.selectedStop)
        assertEquals(0, state.selectedChapter)
        assertTrue(state.selectedIsHeader)

        state.move(-1)
        assertEquals(GuideStop.Lead, state.selectedStop)
        assertEquals(null, state.selectedChapter)
        state.move(-1)
        assertEquals(GuideStop.Footer, state.selectedStop)
        state.move(1)
        assertEquals(GuideStop.Lead, state.selectedStop)
        state.move(1)
        assertEquals(GuideStop.Header(0), state.selectedStop)
        state.move(2)
        assertEquals(GuideStop.Header(2), state.selectedStop)
        state.move(1)
        assertEquals(GuideStop.OtherDocument, state.selectedStop)
        state.move(1)
        assertEquals(GuideStop.Footer, state.selectedStop)
        state.move(1)
        assertEquals(GuideStop.Lead, state.selectedStop)
    }

    @Test fun guideReaderStateMovesBetweenChapterHeadersWithWrap() {
        val state = GuideReaderState(3, listOf(2, 1, 3))
        assertTrue(state.moveChapter(1))
        assertEquals(1, state.selectedChapter)
        assertEquals(GuideStop.Header(1), state.selectedStop)
        assertTrue(state.moveChapter(1))
        assertEquals(2, state.selectedChapter)
        assertTrue(state.moveChapter(1))
        assertEquals(0, state.selectedChapter) // wraps forward
        assertTrue(state.moveChapter(-1))
        assertEquals(2, state.selectedChapter) // wraps backward

        assertTrue(state.selectChapter(1))
        state.move(1)
        state.move(1)
        assertEquals(GuideStop.OtherDocument, state.selectedStop)
        assertTrue(state.moveChapter(-1))
        assertEquals(GuideStop.Header(2), state.selectedStop)
    }

    @Test fun guideReaderStateTogglesAccordionAndKeepsFocusOnTheHeader() {
        val state = GuideReaderState(3, listOf(2, 1, 3))
        state.selectChapter(1)
        assertTrue(state.toggleChapter())
        assertEquals(1, state.expandedChapter)
        assertEquals(
            listOf(
                GuideStop.Lead, GuideStop.Header(0), GuideStop.Header(1),
                GuideStop.Body(1, 0), GuideStop.Header(2), GuideStop.OtherDocument, GuideStop.Footer
            ),
            state.stops
        )
        assertEquals(GuideStop.Header(1), state.selectedStop)
        assertEquals(1, state.selectedChapter)
        assertEquals(1, state.openChunkCount())

        state.move(1)
        assertEquals(GuideStop.Body(1, 0), state.selectedStop)
        assertEquals(1, state.selectedChapter)
        state.move(1)
        assertEquals(GuideStop.Header(2), state.selectedStop)

        // OK on a body stop collapses its chapter and puts focus back on its header.
        assertTrue(state.selectChapter(1))
        state.move(1)
        assertEquals(GuideStop.Body(1, 0), state.selectedStop)
        assertFalse(state.toggleChapter())
        assertEquals(null, state.expandedChapter)
        assertEquals(GuideStop.Header(1), state.selectedStop)
        assertEquals(6, state.stops.size)
        assertEquals(0, state.openChunkCount())
    }

    @Test fun guideReaderStateAccordionKeepsOnlyOneChapterOpenAtATime() {
        val state = GuideReaderState(3, listOf(2, 1, 3))
        assertTrue(state.toggleChapter()) // chapter 0
        assertEquals(0, state.expandedChapter)
        assertEquals(GuideStop.Body(0, 1), state.stops[3])
        assertTrue(state.selectChapter(1))
        assertTrue(state.toggleChapter())
        assertEquals(1, state.expandedChapter)
        assertFalse(state.stops.contains(GuideStop.Body(0, 0)))
        assertFalse(state.stops.contains(GuideStop.Body(0, 1)))
        assertTrue(state.stops.contains(GuideStop.Body(1, 0)))
    }

    @Test fun guideReaderStateHandlesBoundariesAndInvalidInitialValues() {
        val zero = GuideReaderState(0, emptyList())
        assertEquals(listOf(GuideStop.Lead, GuideStop.OtherDocument, GuideStop.Footer), zero.stops)
        assertFalse(zero.moveChapter(1))
        assertFalse(zero.toggleChapter())
        assertEquals(null, zero.selectedChapter)

        val clamped = GuideReaderState(2, listOf(1), initialExpanded = 99, initialChapter = 99)
        assertEquals(null, clamped.expandedChapter)
        assertEquals(GuideStop.Header(1), clamped.selectedStop)
        assertTrue(clamped.toggleChapter()) // chapter 1 has no chunk count -> opens empty
        assertEquals(1, clamped.expandedChapter)
        assertEquals(0, clamped.openChunkCount())
        assertFalse(clamped.stops.contains(GuideStop.Body(1, 0)))

        val state = GuideReaderState(2, listOf(1, 1))
        assertTrue(state.selectChapter(0))
        state.move(1)
        assertEquals(GuideStop.Header(1), state.selectedStop)
        assertFalse(state.selectChapter(-1))
        assertFalse(state.selectChapter(2))
        assertFalse(state.select(99))
        assertTrue(state.select(0))
        assertEquals(GuideStop.Lead, state.selectedStop)
        assertTrue(state.selectChapter(1))
        assertEquals(GuideStop.Header(1), state.selectedStop)
    }

    // -----------------------------------------------------------------------------------------
    //  About links / assets / module grouping
    // -----------------------------------------------------------------------------------------

    @Test fun aboutLinksAreHttpsAndCoverTheLegacyCredits() {
        for (url in AboutLinks.all) assertTrue("not https: $url", url.startsWith("https://"))
        assertTrue(AboutLinks.all.contains("https://open-meteo.com/"))
        assertTrue(AboutLinks.all.contains("https://creativecommons.org/licenses/by/4.0/"))
        assertTrue(AboutLinks.all.contains("https://www.jma.go.jp/"))
        assertTrue(AboutLinks.all.contains("https://www.jma.go.jp/jma/kishou/info/coment.html"))
        assertTrue(AboutLinks.all.contains("https://www.apache.org/licenses/LICENSE-2.0"))
        assertTrue(AboutLinks.all.contains("https://www.unicode.org/license.txt"))
    }

    @Test fun everyBundledLicenceAssetExistsAndStillContainsItsSourceText() {
        for (path in AboutAssets.all) {
            val file = File("src/main/assets/$path")
            assertTrue("missing bundled licence asset: $path", file.isFile)
            assertTrue("empty bundled licence asset: $path", file.readText().isNotBlank())
        }
        val apache = File("src/main/assets/${AboutAssets.APACHE_LICENSE}").readText()
        assertTrue(apache.contains("Apache License"))
        assertTrue(apache.contains("Version 2.0"))
        assertTrue(File("src/main/assets/${AboutAssets.UNICODE_LICENSE}").readText().contains("Unicode"))
        assertTrue(File("src/main/assets/${AboutAssets.UNICODE_NOTICE}").readText().contains("Unicode"))
        val weather = File("src/main/assets/${AboutAssets.WEATHER_SOURCES}").readText()
        assertTrue(weather.contains("Open-Meteo"))
        assertTrue(weather.contains("JMA") || weather.contains("Japan Meteorological Agency"))
        val summary = File("src/main/assets/${AboutAssets.LICENSE_SUMMARY}").readText()
        assertTrue(summary.contains("AndroidX"))
        assertTrue(summary.contains("Apache"))
    }

    @Test fun moduleGroupingPreservesEveryResolvedCoordinateAndLegacyFamilyOrder() {
        val text = File("src/main/assets/${AboutAssets.MODULES}").readText()
        val input = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val groups = AboutModules.groups(text)
        val flattened = groups.flatMap { it.second }
        assertEquals("module count changed", input.size, flattened.size)
        assertEquals("module set changed", input.toSet(), flattened.toSet())
        assertEquals(
            listOf(
                "AndroidX",
                "Guava",
                "Kotlin",
                "Kotlin Coroutines",
                "JetBrains Annotations",
                "Google desugar_jdk_libs · GPL-2.0-with-classpath-exception"
            ),
            groups.map { it.first }
        )
        assertEquals(37, groups.first { it.first == "AndroidX" }.second.size)
        assertTrue(flattened.any { it.startsWith("androidx.appcompat:appcompat:") })
        assertTrue(flattened.any { it.startsWith("org.jetbrains.kotlinx:kotlinx-coroutines-android:") })
        assertTrue(flattened.any { it.startsWith("com.android.tools:desugar_jdk_libs:") })
        assertTrue(flattened.any { it.startsWith("com.google.guava:listenablefuture:") })
    }

    @Test fun moduleDisplayMatchesLegacyCoordinateFormatting() {
        assertEquals(
            "androidx.activity:activity   1.7.0",
            AboutModules.display("androidx.activity:activity:1.7.0")
        )
        assertEquals(
            "com.google.guava:listenablefuture   1.0",
            AboutModules.display("com.google.guava:listenablefuture:1.0")
        )
        assertEquals("java.base   17", AboutModules.display("java.base:17"))
        assertEquals("not-a-coordinate", AboutModules.display("not-a-coordinate"))
        assertEquals(
            "AndroidX",
            AboutModules.family("androidx.core:core:1.15.0")
        )
        assertEquals(
            "Kotlin Coroutines",
            AboutModules.family("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        )
        assertEquals("Kotlin", AboutModules.family("org.jetbrains.kotlin:kotlin-stdlib:2.2.10"))
        assertEquals("JetBrains Annotations", AboutModules.family("org.jetbrains:annotations:23.0.0"))
        assertEquals(
            "Google desugar_jdk_libs · GPL-2.0-with-classpath-exception",
            AboutModules.family("com.android.tools:desugar_jdk_libs:2.1.5")
        )
        assertEquals("Guava", AboutModules.family("com.google.guava:listenablefuture:1.0"))
        val line = AboutModules.lines(listOf("androidx.core:core:1.15.0", "com.google.guava:listenablefuture:1.0"))
        assertEquals("androidx.core:core   1.15.0\ncom.google.guava:listenablefuture   1.0", line)
    }

    // -----------------------------------------------------------------------------------------
    //  Localized About content parity (for the strings the reader actually shows)
    // -----------------------------------------------------------------------------------------

    @Test fun aboutAndGuideDisplayStringsArePresentAndNonBlankInEveryLocale() {
        assertEquals(14, localeDirs.size)
        val aboutKeys = listOf(
            "z_about", "about_tag", "about_intro", "about_free", "about_permission", "about_calendar",
            "about_location", "about_music", "about_controls", "about_files", "about_private",
            "about_weather", "about_attribution", "about_terms", "about_repo", "about_unpublished",
            "about_project", "about_license", "about_status", "about_font", "about_third",
            "about_dependencies", "about_icons", "about_independent", "about_weather_disclaimer",
            "perm_title", "wx_jma"
        )
        val guideKeys = listOf(
            "z_guide", "z_overview", "guide_lead", "overview_lead", "guide_state_open",
            "guide_state_closed", "guide_expand_action", "guide_collapse_action", "guide_a11y",
            "guide_footer"
        )
        val softKeys = listOf(
            "garaho_font_editor_hint", "garaho_font_editor_key_prev", "garaho_font_editor_key_next",
            "garaho_font_editor_key_back", "garaho_font_editor_key_close", "garaho_font_editor_key_select",
            "gui_s_023"
        )
        for (locale in localeDirs) {
            val all = allResources(locale)
            for (key in aboutKeys) {
                assertTrue("$locale missing About/reader string $key", all.containsKey(key))
                assertTrue("$locale blank About/reader string $key", all[key]!!.firstOrNull().orEmpty().isNotBlank())
            }
            for (key in guideKeys) {
                assertTrue("$locale missing guide reader string $key", all.containsKey(key))
                assertTrue("$locale blank guide reader string $key", all[key]!!.firstOrNull().orEmpty().isNotBlank())
            }
            for (key in softKeys) {
                assertTrue("$locale missing localized reader label $key", all.containsKey(key))
                assertTrue("$locale blank reader label $key", all[key]!!.firstOrNull().orEmpty().isNotBlank())
            }
        }
    }

    @Test fun aboutLinksAndAssetsConstantsAreNotAccidentallyDuplicatedByLocale() {
        // Guard that the licence path constants point at real assets (all locales share them).
        assertNotNull(AboutAssets.licenceDocuments.firstOrNull { it.endsWith("Apache-2.0.txt") })
        assertEquals(5, AboutAssets.licenceDocuments.size)
        assertEquals(6, AboutAssets.all.size)
        assertFalse(AboutAssets.all.any { it.contains("values-") })
    }
}
