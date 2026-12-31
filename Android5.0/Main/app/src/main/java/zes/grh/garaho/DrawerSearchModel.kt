package zes.grh.garaho

import zes.grh.widget.weather.WeatherKeypadModel
import java.util.Locale

/**
 * Pure-JVM design tokens for the App Drawer full-screen search page.
 *
 * The search page is a flat MD2 surface with one tonal search field and a single 48dp list.
 * Keeping the numbers in one plain object makes the visual contract executable in JUnit
 * (and lets a source-contract test prove the screen actually reads the same values).
 */
object DrawerSearchSpec {
    const val TITLE_SP = 22f
    const val SEARCH_BAR_HEIGHT_DP = 48
    const val SEARCH_BAR_RADIUS_DP = 12
    const val SEARCH_BAR_LIGHT = 0xFFF2F3F5.toInt()
    const val SEARCH_BAR_DARK = 0xFF1E2023.toInt()

    const val ROW_HEIGHT_DP = 48
    const val ROW_ICON_DP = 20
    const val ROW_NAME_SP = 15f
    const val ROW_KEYLINE_DP = 16
    const val ICON_TEXT_GAP_DP = 12

    const val FOCUS_INSET_DP = 8
    const val FOCUS_CORNER_DP = 10
    const val FOCUS_FILL_FRACTION = 0.08f
    const val FOCUS_BAR_DP = 2.5f
    const val FOCUS_BAR_HEIGHT_DP = 24
    const val PRESS_FILL_FRACTION = 0.10f

    /** A repeated digit inside this window cycles the phone-keypad candidate character. */
    const val MULTITAP_TIMEOUT_MS = 900L
}

/** The plain data the full-text engine needs; no Android types, so it is plain-JUnit testable. */
data class DrawerSearchItem(
    val id: String,
    val name: String,
    val reading: String,
    val packageName: String
)

/** One filtered row plus the visible name ranges that the page paints in accent. */
data class DrawerSearchResult(
    val item: DrawerSearchItem,
    val ranges: List<IntRange> = emptyList(),
    val score: Int = 0
)

/**
 * Search matching for the full-screen page. It stays on the drawer's existing matcher
 * ([DrawerSearchPolicy]: name / reading / package, caseless, romaji fallback) and keeps the
 * existing T9 / Pinyin / 10-key Kana matcher ([SearchAndSort.numericMatchScore]) for a
 * numeric query typed in the 123 mode.
 *
 * Language behaviour is preserved: readings come from the drawer's already-localized
 * [DrawerSearchItem.reading], and numeric queries run through [SearchLangMode.AUTO] so an
 * English T9, Chinese Pinyin or Japanese Kana reading all keep matching.
 */
object DrawerSearchEngine {
    fun normalize(raw: String): String = DrawerSearchPolicy.normalize(raw)

    /** True only for a non-empty ASCII digit query (the 123-mode T9 path). */
    fun isNumericQuery(raw: String): Boolean {
        val q = normalize(raw)
        return q.isNotEmpty() && q.all { it in '0'..'9' }
    }

    /**
     * All case-insensitive occurrences of the trimmed query inside [name]. Ranges are
     * half-open ([IntRange] with inclusive last), non-overlapping and in ascending order.
     */
    fun highlightRanges(name: String, rawQuery: String): List<IntRange> {
        val query = normalize(rawQuery)
        if (query.isEmpty() || name.isEmpty()) return emptyList()
        val haystack = name.lowercase(Locale.ROOT)
        val needle = query.lowercase(Locale.ROOT)
        if (needle.isEmpty() || needle.length > haystack.length) return emptyList()
        val out = ArrayList<IntRange>()
        var from = 0
        while (from <= haystack.length - needle.length) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) break
            out.add(at until at + needle.length)
            from = at + needle.length
        }
        return out
    }

    /**
     * Filters [items] in their existing drawer order (Reading or Free sort) for a text query.
     * A blank query keeps every item. Numeric queries additionally run the shared T9/Pinyin/
     * Kana matcher and rank the strongest matches first (stable for equal scores).
     */
    fun search(
        items: List<DrawerSearchItem>,
        rawQuery: String,
        mode: SearchLangMode = SearchLangMode.AUTO
    ): List<DrawerSearchResult> {
        val query = normalize(rawQuery)
        if (query.isEmpty()) return items.map { DrawerSearchResult(it) }

        if (isNumericQuery(query)) {
            val scored = items.mapNotNull { item ->
                val literal = DrawerSearchPolicy.matches(query, item.name, item.reading, item.packageName)
                val t9 = SearchAndSort.numericMatchScore(
                    query, item.name, item.reading, customReading = "", mode = mode
                )
                if (!literal && t9 <= 0) return@mapNotNull null
                DrawerSearchResult(
                    item = item,
                    ranges = highlightRanges(item.name, query),
                    score = if (literal) maxOf(t9, 100) else t9
                )
            }
            // sortedWith is stable: equal T9 scores keep the current drawer order.
            return scored.sortedWith(compareByDescending { it.score })
        }

        return items
            .filter { DrawerSearchPolicy.matches(query, it.name, it.reading, it.packageName) }
            .map { DrawerSearchResult(it, highlightRanges(it.name, query)) }
    }
}

/**
 * Focus rules for the search result list. Every query change lands on the first result
 * immediately (the "immediate first-result focus" requirement); empty result sets use -1.
 */
object DrawerSearchFocusPolicy {
    fun first(count: Int): Int = if (count > 0) 0 else -1

    fun afterQueryChange(count: Int): Int = first(count)

    fun clamp(focus: Int, count: Int): Int =
        if (count <= 0) -1 else focus.coerceIn(0, count - 1)

    /** D-pad up/down movement: plain clamp at the edges (no unexpected wrap to row 0). */
    fun move(focus: Int, delta: Int, count: Int): Int {
        if (count <= 0) return -1
        val current = if (focus in 0 until count) focus else 0
        return (current + delta).coerceIn(0, count - 1)
    }
}

/**
 * Deterministic phone-keypad text state for the search field.
 *
 * Typing a digit inserts the first character of its phone group at the cursor. Repeating the
 * same digit cycles that character (a → b → c) while inside [DrawerSearchSpec.MULTITAP_TIMEOUT_MS];
 * after the timeout, or after any other action, the same digit starts a new character. This is
 * the standard multi-tap experience and keeps the query itself live: every committed character
 * is immediately in [text], so the result list can update on every key.
 *
 * Left/Right move the cursor, #/Delete removes the previous character, * clears, and the
 * left-top softkey cycles abc → ABC → 123 → #+=. Touch/IME edits call [updateFromText] so both
 * input paths share one buffer. No Android types are referenced.
 */
internal class DrawerSearchTextModel(initial: String, val maxLength: Int) {
    var text: String = initial.take(maxLength)
        private set
    var cursor: Int = text.length
        private set
    var mode: WeatherKeypadModel.TextMode = WeatherKeypadModel.TextMode.LOWER
        private set

    private var lastDigit: Int = -1
    private var lastTapAt: Long = -1_000_000L

    val atLimit: Boolean get() = text.length >= maxLength

    /** Ends a multi-tap cycle so the next same digit starts a new character. */
    fun resetComposition() {
        lastDigit = -1
        lastTapAt = -1_000_000L
    }

    fun moveLeft(): Boolean {
        resetComposition()
        if (cursor <= 0) return false
        cursor -= 1
        return true
    }

    fun moveRight(): Boolean {
        resetComposition()
        if (cursor >= text.length) return false
        cursor += 1
        return true
    }

    /**
     * Types [digit] at [nowMs]. In 123 mode the digit is inserted literally; otherwise the
     * phone group's first character is inserted, or the last typed character is cycled when
     * the same digit is pressed again within the multi-tap timeout.
     */
    fun tapDigit(digit: Int, nowMs: Long = 0L): Boolean {
        if (digit !in 0..9) return false
        if (mode == WeatherKeypadModel.TextMode.DIGITS) {
            resetComposition()
            if (atLimit) return false
            insert(('0'.code + digit).toChar())
            return true
        }
        val group = WeatherKeypadModel.digitGroup(mode, digit)
        if (group.isEmpty()) return false
        val cycling = lastDigit == digit &&
            nowMs >= lastTapAt &&
            nowMs - lastTapAt <= DrawerSearchSpec.MULTITAP_TIMEOUT_MS &&
            cursor > 0 &&
            text[cursor - 1] in group
        if (cycling) {
            val index = group.indexOf(text[cursor - 1])
            val next = group[(index + 1) % group.length]
            text = text.substring(0, cursor - 1) + next + text.substring(cursor)
            lastTapAt = nowMs
            return true
        }
        if (atLimit) return false
        insert(group[0])
        lastDigit = digit
        lastTapAt = nowMs
        return true
    }

    /** Removes the character before the cursor (the pending candidate is already in [text]). */
    fun backspace(): Boolean {
        resetComposition()
        if (cursor <= 0) return false
        text = text.substring(0, cursor - 1) + text.substring(cursor)
        cursor -= 1
        return true
    }

    fun clear(): Boolean {
        resetComposition()
        if (text.isEmpty()) return false
        text = ""
        cursor = 0
        return true
    }

    fun cycleMode(delta: Int = 1): WeatherKeypadModel.TextMode {
        resetComposition()
        mode = mode.next(delta)
        return mode
    }

    /** Mirrors an EditText/IME edit back into the shared buffer. */
    fun updateFromText(value: String, selection: Int) {
        text = value.take(maxLength)
        cursor = selection.coerceIn(0, text.length)
        resetComposition()
    }

    private fun insert(char: Char) {
        text = text.substring(0, cursor) + char + text.substring(cursor)
        cursor += 1
    }
}
