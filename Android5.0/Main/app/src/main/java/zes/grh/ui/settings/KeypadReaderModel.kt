package zes.grh.ui.settings

/**
 * Presentation-neutral model for the keypad-first Guide, Overview and About readers.
 *
 * Nothing in this file imports Android classes: every rule below is a pure-JVM contract that
 * the full-screen keypad readers assemble into text views and scrolling stops. Keeping the
 * parsing, chunking and navigation here means guide/about content coverage and keypad focus
 * movement can be unit-tested without an emulator.
 */

// ---------------------------------------------------------------------------------------------
// Guide markup
// ---------------------------------------------------------------------------------------------

/**
 * Visual kind of one piece of a localized guide body.
 *
 * The localized content uses a deliberately tiny markup language:
 *   - `## Heading`  -> [HEADING]
 *   - `- item`      -> [BULLET] (continuation lines without a marker belong to the item)
 *   - `! note`      -> [NOTE]
 *   - anything else -> [PARAGRAPH]
 *
 * Blank lines only group a section; they do not introduce content.
 */
internal enum class GuideBlockKind { HEADING, BULLET, NOTE, PARAGRAPH }

internal data class GuideBlock(val kind: GuideBlockKind, val text: String)

internal object GuideMarkup {
    private val BLANK_LINE = Regex("\\n[ \\t]*\\n")

    /**
     * Splits [source] into styled blocks. Every non-whitespace character of the source is kept
     * in exactly one block (only the three markup prefixes are removed); continuation lines are
     * folded into the preceding item with a single space.
     */
    fun parse(source: String): List<GuideBlock> {
        val normalized = source.replace("\r\n", "\n").replace('\r', '\n')
        val out = ArrayList<GuideBlock>()
        for (rawBlock in normalized.split(BLANK_LINE)) {
            val lines = rawBlock.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue

            var currentKind: GuideBlockKind? = null
            val current = StringBuilder()
            fun flush() {
                val text = current.toString().trim()
                if (text.isNotEmpty()) out += GuideBlock(currentKind ?: GuideBlockKind.PARAGRAPH, text)
                current.setLength(0)
                currentKind = null
            }

            for (line in lines) {
                when {
                    line.startsWith("## ") -> {
                        flush()
                        val heading = line.removePrefix("## ").trim()
                        if (heading.isNotEmpty()) out += GuideBlock(GuideBlockKind.HEADING, heading)
                    }
                    line.startsWith("- ") -> {
                        flush()
                        currentKind = GuideBlockKind.BULLET
                        current.append(line.removePrefix("- ").trim())
                    }
                    line.startsWith("! ") -> {
                        flush()
                        currentKind = GuideBlockKind.NOTE
                        current.append(line.removePrefix("! ").trim())
                    }
                    else -> {
                        if (currentKind == null) currentKind = GuideBlockKind.PARAGRAPH
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(line)
                    }
                }
            }
            flush()
        }
        return out
    }

    /** Number of `## ` sections in [source] (a body without headings reports zero). */
    fun sectionCount(source: String): Int = parse(source).count { it.kind == GuideBlockKind.HEADING }
}

// ---------------------------------------------------------------------------------------------
// Chunking: one focus stop in the reader is one comfortably readable chunk of text
// ---------------------------------------------------------------------------------------------

internal object ReaderTextChunks {
    /**
     * Localized guide/overview text is split somewhat below the height of a 480x854 KYF42
     * content viewport so a focused stop (and one or two lines of context) is always visible
     * with normal and enlarged system fonts. Latin licence text is denser and can use wider
     * chunks; callers choose their own limit.
     */
    const val GUIDE_MAX_CHARS = 240
    const val ABOUT_MAX_CHARS = 230
    const val LICENCE_MAX_CHARS = 520
    const val MODULE_MAX_CHARS = 420

    private const val MIN_CHARS = 40
    private const val SENTENCE_END = "。！？.!?؟۔"
    private const val SOFT_BREAK = ",;:，；：、"

    /**
     * Splits [text] into readable pieces no longer than [maxChars] where possible. Newlines and
     * sentence ends are preferred, then commas/spaces, and only truly unbroken runs are cut
     * hard. Whitespace at a cut is dropped; no visible character is ever dropped.
     */
    fun split(text: String, maxChars: Int = GUIDE_MAX_CHARS): List<String> {
        val limit = maxChars.coerceAtLeast(MIN_CHARS)
        val source = text.trim()
        if (source.isEmpty()) return emptyList()
        if (source.length <= limit) return listOf(source)

        val result = ArrayList<String>()
        var start = 0
        while (start < source.length) {
            while (start < source.length && source[start].isWhitespace()) start++
            if (start >= source.length) break
            if (source.length - start <= limit) {
                result += source.substring(start).trim()
                break
            }

            val lower = start + limit / 2
            val upper = start + limit - 1
            var cut = -1

            // 1) blank-line/newline or sentence boundary
            for (pos in upper downTo lower) {
                val c = source[pos]
                if (c == '\n') {
                    cut = pos + 1
                    break
                }
                if (c in SENTENCE_END && isSentenceBoundary(source, pos)) {
                    cut = pos + 1
                    break
                }
            }
            // 2) comma / semicolon / whitespace
            if (cut <= start) {
                for (pos in upper downTo lower) {
                    val c = source[pos]
                    if (c.isWhitespace() || c in SOFT_BREAK) {
                        cut = pos + 1
                        break
                    }
                }
            }
            // 3) unbroken run (long URL / CJK run): hard cut, never splitting a surrogate pair
            if (cut <= start) {
                cut = start + limit
                if (cut < source.length && source[cut - 1].isHighSurrogate() && source[cut].isLowSurrogate()) cut--
                if (cut <= start) cut = (start + limit).coerceAtMost(source.length)
            }

            val piece = source.substring(start, cut).trim()
            if (piece.isNotEmpty()) result += piece
            start = cut
        }
        return result
    }

    private fun isSentenceBoundary(s: String, pos: Int): Boolean {
        val c = s[pos]
        if (c == '.' || c == '!' || c == '?') {
            if (pos + 1 >= s.length) return true
            val next = s[pos + 1]
            return next.isWhitespace() || next == '"' || next == '”' || next == '」' || next == '』' ||
                next == ')' || next == '）' || next == ']'
        }
        return true
    }
}

/** One focus stop of an opened guide chapter: a heading, a bullet, a note or a paragraph. */
internal data class GuideBodyChunk(
    val kind: GuideBlockKind,
    val text: String,
    /** Zero-based index of the `## ` section this chunk belongs to (0 when there are no headings). */
    val section: Int
)

internal object GuideSections {
    /**
     * Turns a localized chapter body into ordered focus stops. Headings stay their own stop so
     * the keypad reader can step section-by-section; a long bullet or paragraph is split at a
     * sentence boundary into continuation stops (the continuation is no longer bulleted).
     */
    fun chunks(
        body: String,
        maxChars: Int = ReaderTextChunks.GUIDE_MAX_CHARS
    ): List<GuideBodyChunk> {
        val out = ArrayList<GuideBodyChunk>()
        var section = 0
        var seenHeading = false
        for (block in GuideMarkup.parse(body)) {
            if (block.kind == GuideBlockKind.HEADING) {
                if (seenHeading) section++
                seenHeading = true
                out += GuideBodyChunk(GuideBlockKind.HEADING, block.text, section)
                continue
            }
            val parts = ReaderTextChunks.split(block.text, maxChars)
            for ((index, part) in parts.withIndex()) {
                val kind = if (block.kind == GuideBlockKind.BULLET && index > 0) {
                    GuideBlockKind.PARAGRAPH
                } else {
                    block.kind
                }
                out += GuideBodyChunk(kind, part, section)
            }
        }
        return out
    }

    fun sectionCount(body: String): Int = GuideMarkup.sectionCount(body)
}

// ---------------------------------------------------------------------------------------------
// Guide / Overview keypad navigation state
// ---------------------------------------------------------------------------------------------

/**
 * Flat, ordered focus stops of a guide document. The same order is used for D-pad Up/Down,
 * auto-scroll and drawing, so "what the highlight is on" and "what OK activates" can never
 * drift apart.
 *
 * Layout:
 *   Lead, Header(0), [Body(0,0..n) while chapter 0 is open], Header(1), ...,
 *   OtherDocument (cross-link to Guide <-> Overview), Footer.
 */
internal sealed interface GuideStop {
    data object Lead : GuideStop
    data class Header(val chapter: Int) : GuideStop
    data class Body(val chapter: Int, val chunk: Int) : GuideStop
    data object OtherDocument : GuideStop
    data object Footer : GuideStop
}

internal object GuideStopLayout {
    fun build(
        chapterCount: Int,
        expandedChapter: Int?,
        chunkCounts: List<Int>
    ): List<GuideStop> {
        val out = ArrayList<GuideStop>()
        out += GuideStop.Lead
        val expanded = expandedChapter?.takeIf { it in 0 until chapterCount }
        for (chapter in 0 until chapterCount) {
            out += GuideStop.Header(chapter)
            if (chapter == expanded) {
                val count = chunkCounts.getOrElse(chapter) { 0 }.coerceAtLeast(0)
                for (chunk in 0 until count) out += GuideStop.Body(chapter, chunk)
            }
        }
        out += GuideStop.OtherDocument
        out += GuideStop.Footer
        return out
    }
}

/**
 * Accordion state machine for one Guide or Overview document: one chapter may be open at a
 * time, D-pad Up/Down cycles all stops (lead, headers, opened chapter body, other document,
 * footer), Left/Right jumps between chapter headers and OK toggles the focused chapter.
 */
internal class GuideReaderState(
    val chapterCount: Int,
    private val chunkCounts: List<Int>,
    initialExpanded: Int? = null,
    initialChapter: Int = 0
) {
    var expandedChapter: Int? = initialExpanded?.takeIf { it in 0 until chapterCount }
        private set
    var stops: List<GuideStop> = GuideStopLayout.build(chapterCount, expandedChapter, chunkCounts)
        private set
    var selected: Int = 0
        private set

    init {
        require(chapterCount >= 0) { "chapterCount must not be negative" }
        val start = if (chapterCount == 0) 0 else initialChapter.coerceIn(0, chapterCount - 1)
        if (chapterCount > 0) selected = stops.indexOf(GuideStop.Header(start)).coerceAtLeast(0)
    }

    val selectedStop: GuideStop get() = stops.getOrElse(selected) { GuideStop.Lead }

    /** Chapter owning the focused stop; null on the lead, cross-link or footer. */
    val selectedChapter: Int?
        get() = when (val stop = selectedStop) {
            is GuideStop.Header -> stop.chapter
            is GuideStop.Body -> stop.chapter
            else -> null
        }

    val selectedIsHeader: Boolean get() = selectedStop is GuideStop.Header

    /** Number of body chunks in the chapter currently open (0 when collapsed). */
    fun openChunkCount(): Int = expandedChapter?.let { chunkCounts.getOrElse(it) { 0 }.coerceAtLeast(0) } ?: 0

    /** Moves the focus one stop with wrap-around. */
    fun move(delta: Int) {
        if (stops.isEmpty()) return
        val size = stops.size
        selected = ((selected + delta) % size + size) % size
    }

    /**
     * Left/Right: focus the previous/next chapter header relative to the current position,
     * wrapping at both ends. Works from any stop (lead -> first header, footer -> first header).
     */
    fun moveChapter(delta: Int): Boolean {
        if (chapterCount <= 0) return false
        val headerPositions = stops.indices.filter { stops[it] is GuideStop.Header }
        if (headerPositions.isEmpty()) return false
        val target = when {
            delta > 0 -> headerPositions.firstOrNull { it > selected } ?: headerPositions.first()
            else -> headerPositions.lastOrNull { it < selected } ?: headerPositions.last()
        }
        selected = target
        return true
    }

    /** Focus a stop directly (used by touch taps that mirror the keypad cursor). */
    fun select(index: Int): Boolean {
        if (index !in stops.indices) return false
        selected = index
        return true
    }

    /** Focus a chapter header without changing which chapter is open. */
    fun selectChapter(chapter: Int): Boolean {
        if (chapter !in 0 until chapterCount) return false
        val index = stops.indexOf(GuideStop.Header(chapter))
        if (index < 0) return false
        selected = index
        return true
    }

    /**
     * OK on a chapter header (or any of its body stops): open it when closed, close it when
     * open. The accordion keeps at most one chapter open; focus lands on that chapter's header
     * so a second OK closes it again and Down enters its content.
     */
    fun toggleChapter(): Boolean {
        val chapter = selectedChapter ?: return false
        expandedChapter = if (expandedChapter == chapter) null else chapter
        stops = GuideStopLayout.build(chapterCount, expandedChapter, chunkCounts)
        selected = stops.indexOf(GuideStop.Header(chapter)).coerceAtLeast(0)
        return expandedChapter == chapter
    }

    /** Focus the "other document" cross-link (Guide <-> Overview). */
    fun selectOtherDocument(): Boolean {
        val index = stops.indexOf(GuideStop.OtherDocument)
        if (index < 0) return false
        selected = index
        return true
    }
}

// ---------------------------------------------------------------------------------------------
// About routes, bundled licence assets and module grouping
// ---------------------------------------------------------------------------------------------

internal object AboutLinks {
    const val OPEN_METEO = "https://open-meteo.com/"
    const val CC_BY_4_0 = "https://creativecommons.org/licenses/by/4.0/"
    const val JMA = "https://www.jma.go.jp/"
    const val JMA_TERMS = "https://www.jma.go.jp/jma/kishou/info/coment.html"
    const val APACHE_2_0 = "https://www.apache.org/licenses/LICENSE-2.0"
    const val UNICODE_LICENSE = "https://www.unicode.org/license.txt"

    val all: List<String> = listOf(OPEN_METEO, CC_BY_4_0, JMA, JMA_TERMS, APACHE_2_0, UNICODE_LICENSE)
}

internal object AboutAssets {
    const val APACHE_LICENSE = "licenses/Apache-2.0.txt"
    const val UNICODE_LICENSE = "readings/LICENSE.txt"
    const val UNICODE_NOTICE = "readings/NOTICE.txt"
    const val WEATHER_SOURCES = "licenses/WEATHER-SOURCES.txt"
    const val LICENSE_SUMMARY = "licenses/LICENSE-SUMMARY.txt"
    const val MODULES = "licenses/modules.txt"

    /** The six documents the legacy About component screen loaded (same names, same order). */
    val licenceDocuments: List<String> = listOf(
        APACHE_LICENSE, UNICODE_LICENSE, UNICODE_NOTICE, WEATHER_SOURCES, LICENSE_SUMMARY
    )

    val all: List<String> = licenceDocuments + MODULES
}

/** Page ids for the stack inside [KeypadAboutReader]; pure strings so tests can pin them. */
internal object AboutPages {
    const val ROOT = "about"
    const val PRIVACY = "privacy"
    const val WEATHER = "weather"
    const val PROJECT = "project"
    const val COMPONENTS = "components"
    const val LIC_APACHE = "lic_apache"
    const val LIC_UNICODE = "lic_unicode"
    const val LIC_NOTICE = "lic_notice"
    const val LIC_WEATHER = "lic_weather"
    const val LIC_SUMMARY = "lic_summary"
}

internal object AboutModules {
    /**
     * Groups `licenses/modules.txt` exactly the way the legacy About screen grouped it.
     * The family buckets and their first-appearance order are preserved so no resolved
     * dependency disappears from the keypad view.
     */
    fun groups(modulesText: String): List<Pair<String, List<String>>> =
        modulesText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .groupBy { family(it) }
            .map { (family, coordinates) -> family to coordinates }

    fun family(coordinate: String): String = when {
        coordinate.startsWith("androidx.") -> "AndroidX"
        coordinate.startsWith("org.jetbrains.kotlinx:") -> "Kotlin Coroutines"
        coordinate.startsWith("org.jetbrains.kotlin:") -> "Kotlin"
        coordinate.startsWith("org.jetbrains:") -> "JetBrains Annotations"
        coordinate.startsWith("com.android.tools:desugar_jdk_libs") ->
            "Google desugar_jdk_libs · GPL-2.0-with-classpath-exception"
        else -> "Guava"
    }

    /** `group:artifact:version` -> `group:artifact   version` (the legacy display format). */
    fun display(coordinate: String): String {
        val c = coordinate.trim()
        if (!c.contains(':')) return c
        return c.substringBeforeLast(':') + "   " + c.substringAfterLast(':')
    }

    fun lines(coordinates: List<String>): String = coordinates.joinToString("\n") { display(it) }
}
