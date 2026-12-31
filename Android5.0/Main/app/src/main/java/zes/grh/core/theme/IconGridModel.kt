package zes.grh.core.theme

/**
 * Pure-JVM navigation policy for the keypad icon-pack thumbnail picker.
 *
 * The picker shows the candidates of one icon pack as a 3-column × 4-row page of real
 * thumbnails (12 slots per page).  This object owns every navigation rule so the D-pad
 * behaviour can be verified without Android:
 *
 *  - Left/Right move one cell inside the current grid row and clamp at column 0/2.
 *  - Up/Down keep the column and clamp at the first/last real icon.  Because a page is
 *    exactly four rows tall, stepping past the top/bottom row naturally changes the page.
 *  - The top softkeys jump a whole page while keeping the same 3×4 slot where possible.
 *  - Missing pack drawables fall back to the first letter/digit of the icon name.
 *
 * The catalog may be arbitrarily large; every index in `0 until total` is reachable with
 * repeated Down/Up (and faster with the page softkeys), and no move can leave that range.
 */
internal object IconGridModel {
    const val COLUMNS = 3
    const val ROWS = 4
    const val PAGE_SIZE = COLUMNS * ROWS
    const val FALLBACK_INITIAL = "?"

    fun pageCount(total: Int): Int = if (total <= 0) 0 else (total + PAGE_SIZE - 1) / PAGE_SIZE

    fun pageOf(index: Int, total: Int): Int {
        if (total <= 0) return 0
        return index.coerceIn(0, total - 1) / PAGE_SIZE
    }

    fun startOfPage(page: Int, total: Int): Int {
        val pages = pageCount(total)
        if (pages <= 0) return 0
        return page.coerceIn(0, pages - 1) * PAGE_SIZE
    }

    /** Global icon indices visible on [page], in row-major reading order. */
    fun pageRange(page: Int, total: Int): IntRange {
        if (total <= 0) return IntRange.EMPTY
        val start = startOfPage(page, total)
        return start until minOf(start + PAGE_SIZE, total)
    }

    fun cellCount(page: Int, total: Int): Int = pageRange(page, total).let { if (it.isEmpty()) 0 else it.last - it.first + 1 }

    /**
     * One D-pad step: `dx` changes the column, `dy` changes the row.  Both clamp at the
     * grid edges instead of wrapping; a vertical step across a page boundary moves to the
     * same column on the adjacent page.  Never returns an index outside `0 until total`.
     */
    fun move(index: Int, dx: Int, dy: Int, total: Int): Int {
        if (total <= 0) return 0
        val current = index.coerceIn(0, total - 1)
        if (dx == 0 && dy == 0) return current
        val column = current % COLUMNS
        val row = current / COLUMNS
        val rowCount = (total + COLUMNS - 1) / COLUMNS
        val nextColumn = (column + dx).coerceIn(0, COLUMNS - 1)
        val nextRow = (row + dy).coerceIn(0, rowCount - 1)
        return (nextRow * COLUMNS + nextColumn).coerceAtMost(total - 1)
    }

    /**
     * Top-softkey page jump: moves [delta] pages and keeps the current slot (row/column)
     * whenever the destination page has that cell, otherwise lands on its last icon.
     */
    fun pageStep(index: Int, delta: Int, total: Int): Int {
        if (total <= 0) return 0
        val current = index.coerceIn(0, total - 1)
        val pages = pageCount(total)
        val targetPage = (pageOf(current, total) + delta).coerceIn(0, pages - 1)
        val slot = current % PAGE_SIZE
        return (targetPage * PAGE_SIZE + slot).coerceAtMost(total - 1)
    }

    /** True when [index] is the first cell of its page (page jump -1 would be a no-op). */
    fun isFirstPage(index: Int, total: Int): Boolean = pageOf(index, total) == 0

    fun isLastPage(index: Int, total: Int): Boolean = pageOf(index, total) == pageCount(total) - 1

    /**
     * Legible one-character fallback for an icon whose drawable could not be loaded:
     * the first letter or digit in the name, upper-cased; a dot/underscore-only name falls
     * back to its first character and an empty name to [FALLBACK_INITIAL].
     */
    fun fallbackInitial(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return FALLBACK_INITIAL
        val ch = trimmed.firstOrNull { it.isLetterOrDigit() } ?: trimmed[0]
        return ch.toString().uppercase(java.util.Locale.ROOT)
    }
}

/** Pre-indexed searchable entry for a single icon-pack drawable candidate. */
internal data class IconSearchEntry(
    val drawableName: String,
    val lowerName: String,
    val normalizedName: String,
    val searchText: String
)

/**
 * Pure-JVM keyword search index for custom icon-pack pickers.
 *
 * Matches case-insensitively across:
 *  - raw drawable resource names (`ic_google_maps`, `com_android_camera`),
 *  - humanized word splits (`_`, `-`, `.`, `/`, and camelCase boundaries),
 *  - `appfilter.xml` mapped package / activity component aliases and localized app labels.
 */
internal object IconSearchIndex {
    private val SEPARATOR_REGEX = Regex("[_\\-./:$;]+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /** Normalizes separators and camelCase boundaries into lowercase space-separated words. */
    fun normalizeTokens(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length + 8)
        var prev: Char = '\u0000'
        for (ch in raw) {
            when {
                ch == '_' || ch == '-' || ch == '.' || ch == '/' || ch == ':' || ch == '$' || ch == ';' -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                }
                ch.isUpperCase() && prev.isLowerCase() -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                    sb.append(ch.lowercaseChar())
                }
                ch.isDigit() && prev.isLetter() -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                    sb.append(ch)
                }
                ch.isWhitespace() -> {
                    if (sb.isNotEmpty() && sb[sb.length - 1] != ' ') sb.append(' ')
                }
                else -> sb.append(ch.lowercaseChar())
            }
            prev = ch
        }
        return sb.toString().trim()
    }

    fun buildEntry(
        drawableName: String,
        appFilterAliases: Collection<String> = emptyList(),
        appLabels: Collection<String> = emptyList()
    ): IconSearchEntry {
        val lower = drawableName.lowercase(java.util.Locale.ROOT)
        val normalizedName = normalizeTokens(drawableName)
        val parts = ArrayList<String>(2 + appFilterAliases.size * 2 + appLabels.size)
        parts.add(lower)
        if (normalizedName.isNotEmpty() && normalizedName != lower) parts.add(normalizedName)
        for (alias in appFilterAliases) {
            val a = alias.trim()
            if (a.isEmpty()) continue
            val aLower = a.lowercase(java.util.Locale.ROOT)
            parts.add(aLower)
            val aNorm = normalizeTokens(a)
            if (aNorm.isNotEmpty() && aNorm != aLower) parts.add(aNorm)
        }
        for (label in appLabels) {
            val l = label.trim().lowercase(java.util.Locale.ROOT)
            if (l.isNotEmpty()) parts.add(l)
        }
        return IconSearchEntry(
            drawableName = drawableName,
            lowerName = lower,
            normalizedName = normalizedName,
            searchText = parts.joinToString(" ")
        )
    }

    /**
     * Filters [entries] by [query] with deterministic relevance ranking:
     *  0 = exact or prefix match on drawable name,
     *  1 = word-start match on humanized drawable name,
     *  2 = substring match on drawable name,
     *  3 = match via `appfilter.xml` package/component alias or installed app label.
     */
    fun filter(entries: List<IconSearchEntry>, query: String): List<IconSearchEntry> {
        val trimmed = query.trim().lowercase(java.util.Locale.ROOT)
        if (trimmed.isEmpty()) return entries
        val normalizedQuery = SEPARATOR_REGEX.replace(trimmed, " ").trim()
        val tokens = WHITESPACE_REGEX.split(normalizedQuery).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return entries
        val firstToken = tokens[0]
        val bucket0 = ArrayList<IconSearchEntry>()
        val bucket1 = ArrayList<IconSearchEntry>()
        val bucket2 = ArrayList<IconSearchEntry>()
        val bucket3 = ArrayList<IconSearchEntry>()
        for (entry in entries) {
            var matched = true
            for (tok in tokens) {
                if (!entry.searchText.contains(tok)) {
                    matched = false
                    break
                }
            }
            if (!matched) continue
            when {
                entry.lowerName == trimmed || entry.lowerName.startsWith(trimmed) ||
                    entry.normalizedName.startsWith(normalizedQuery) -> bucket0.add(entry)
                hasWordPrefix(entry.normalizedName, firstToken) -> bucket1.add(entry)
                entry.lowerName.contains(trimmed) || entry.normalizedName.contains(normalizedQuery) -> bucket2.add(entry)
                else -> bucket3.add(entry)
            }
        }
        val out = ArrayList<IconSearchEntry>(bucket0.size + bucket1.size + bucket2.size + bucket3.size)
        out.addAll(bucket0)
        out.addAll(bucket1)
        out.addAll(bucket2)
        out.addAll(bucket3)
        return out
    }

    private fun hasWordPrefix(normalized: String, token: String): Boolean {
        if (normalized.startsWith(token)) return true
        return normalized.contains(" $token")
    }
}
