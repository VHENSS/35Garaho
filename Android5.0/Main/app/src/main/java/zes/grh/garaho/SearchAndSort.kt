package zes.grh.garaho

import zes.grh.ui.drawer.ReadingIndex
import java.util.Locale

enum class CnKanaMode(val id: Int) {
    KANA_FIRST(0),
    ROMAJI_MIXED(1);
    companion object { fun fromId(id: Int) = values().firstOrNull { it.id == id } ?: KANA_FIRST }
}

enum class JpSortMode(val id: Int) {
    GOJUON_FIRST(0),
    LATIN_FIRST(1),
    ROMAJI_MIXED(2);
    companion object { fun fromId(id: Int) = values().firstOrNull { it.id == id } ?: GOJUON_FIRST }
}

enum class SearchLangMode(val id: Int) {
    AUTO(0),
    EN_T9(1),
    ZH_PINYIN(2),
    JA_KANA10(3);

    fun next(): SearchLangMode = values()[(ordinal + 1) % values().size]
    companion object { fun fromId(id: Int) = values().firstOrNull { it.id == id } ?: AUTO }
}

/**
 * Pure JVM-testable multilingual sorting & zero-IME numeric T9/Pinyin/10-key Kana search engine.
 */
object SearchAndSort {
    /** Converts Katakana (U+30A1..U+30F6) to Hiragana (U+3041..U+3096) and normalizes small/voiced kana. */
    fun toHiragana(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            if (code in 0x30A1..0x30F6) sb.append((code - 0x60).toChar())
            else sb.append(ch)
        }
        return sb.toString()
    }

    /** Standard Japanese Gojuon normalization: voiced/semi-voiced/yoon/sokuon/choon unified. */
    fun normalizeGojuon(input: String): String {
        val hira = toHiragana(input)
        val sb = StringBuilder(hira.length)
        var lastVowel = 'あ'
        for (ch in hira) {
            val base = when (ch) {
                'ぁ' -> 'あ'; 'ぃ' -> 'い'; 'ぅ' -> 'う'; 'ぇ' -> 'え'; 'ぉ' -> 'お'
                'っ' -> 'つ'; 'ゃ' -> 'や'; 'ゅ' -> 'ゆ'; 'ょ' -> 'よ'; 'ゎ' -> 'わ'
                'が' -> 'か'; 'ぎ' -> 'き'; 'ぐ' -> 'く'; 'げ' -> 'け'; 'ご' -> 'こ'
                'ざ' -> 'さ'; 'じ' -> 'し'; 'ず' -> 'す'; 'ぜ' -> 'せ'; 'ぞ' -> 'そ'
                'だ' -> 'た'; 'ぢ' -> 'ち'; 'づ' -> 'つ'; 'で' -> 'て'; 'ど' -> 'と'
                'ば', 'ぱ' -> 'は'; 'び', 'ぴ' -> 'ひ'; 'ぶ', 'ぷ' -> 'ふ'; 'べ', 'ぺ' -> 'へ'; 'ぼ', 'ぽ' -> 'ほ'
                'ゔ' -> 'う'
                'ー' -> lastVowel
                else -> ch
            }
            sb.append(base)
            lastVowel = vowelOf(base) ?: lastVowel
        }
        return sb.toString()
    }

    private fun vowelOf(hira: Char): Char? = when (hira) {
        'あ', 'か', 'さ', 'た', 'な', 'は', 'ま', 'や', 'ら', 'わ' -> 'あ'
        'い', 'き', 'し', 'ち', 'に', 'ひ', 'み', 'り' -> 'い'
        'う', 'く', 'す', 'つ', 'ぬ', 'ふ', 'む', 'ゆ', 'る' -> 'う'
        'え', 'け', 'せ', 'て', 'ね', 'へ', 'め', 'れ' -> 'え'
        'お', 'こ', 'そ', 'と', 'の', 'ほ', 'も', 'よ', 'ろ', 'を' -> 'お'
        else -> null
    }

    /** Maps a Hiragana/Katakana string to Hepburn-like ASCII Romaji for mixed sorting and T9 search. */
    fun kanaToRomaji(input: String): String {
        val hira = toHiragana(input)
        val sb = StringBuilder(hira.length * 2)
        for (ch in hira) {
            val r = KANA_ROMAJI[ch]
            if (r != null) sb.append(r) else sb.append(ch)
        }
        return sb.toString()
    }

    /** Returns the Japanese Gojuon 10-key digit ('1'..'9','0') for a Hiragana/Katakana char, or 0. */
    fun kanaTo10KeyDigit(ch: Char): Char {
        val norm = normalizeGojuon(ch.toString())
        val c = norm.firstOrNull() ?: return '\u0000'
        return when (c) {
            in 'あ'..'お' -> '1'
            in 'か'..'こ' -> '2'
            in 'さ'..'そ' -> '3'
            in 'た'..'と' -> '4'
            in 'な'..'の' -> '5'
            in 'は'..'ほ' -> '6'
            in 'ま'..'も' -> '7'
            'や', 'ゆ', 'よ' -> '8'
            in 'ら'..'ろ' -> '9'
            'わ', 'を', 'ん' -> '0'
            else -> '\u0000'
        }
    }

    /** Standard phone keypad T9 digit for an ASCII letter (A-Z -> 2..9). */
    fun latinToT9Digit(ch: Char): Char = when (ch.lowercaseChar()) {
        'a', 'b', 'c' -> '2'
        'd', 'e', 'f' -> '3'
        'g', 'h', 'i' -> '4'
        'j', 'k', 'l' -> '5'
        'm', 'n', 'o' -> '6'
        'p', 'q', 'r', 's' -> '7'
        't', 'u', 'v' -> '8'
        'w', 'x', 'y', 'z' -> '9'
        in '0'..'9' -> ch
        else -> '\u0000'
    }

    fun toT9Sequence(ascii: String): String {
        val sb = StringBuilder(ascii.length)
        for (ch in ascii) {
            val d = latinToT9Digit(ch)
            if (d != '\u0000') sb.append(d)
        }
        return sb.toString()
    }

    fun toKana10KeySequence(kana: String): String {
        val sb = StringBuilder(kana.length)
        for (ch in kana) {
            val d = kanaTo10KeyDigit(ch)
            if (d != '\u0000') sb.append(d)
        }
        return sb.toString()
    }

    fun isKana(ch: Char): Boolean {
        val c = ch.code
        return c in 0x3041..0x3096 || c in 0x30A1..0x30F6
    }

    fun isLatin(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z'

    /**
     * Computes a deterministic Garaho sort key and index group label for an app.
     * [reading] is the spoken Pinyin / Kana / custom reading from ReadingIndex or user override.
     */
    data class SortEntry(val sortKey: String, val group: String)

    fun buildSortEntry(
        displayName: String,
        reading: String,
        language: String,
        cnKanaMode: CnKanaMode = CnKanaMode.KANA_FIRST,
        jpSortMode: JpSortMode = JpSortMode.GOJUON_FIRST,
        symbolsOnTop: Boolean = false
    ): SortEntry {
        val basis = (if (reading.isNotBlank()) reading else displayName).trim()
        val first = basis.firstOrNull() ?: '#'
        val symBucket = if (symbolsOnTop) "0" else "9"

        if (language == "ja") {
            val hira = normalizeGojuon(basis)
            val firstHira = hira.firstOrNull() ?: '#'
            return when {
                isKana(firstHira) -> {
                    val row = gojuonRow(firstHira)
                    when (jpSortMode) {
                        JpSortMode.GOJUON_FIRST -> SortEntry("2$hira\u0000$displayName", row)
                        JpSortMode.LATIN_FIRST -> SortEntry("4$hira\u0000$displayName", row)
                        JpSortMode.ROMAJI_MIXED -> {
                            val rom = kanaToRomaji(basis).lowercase(Locale.US)
                            val grp = rom.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: row
                            SortEntry("2$rom\u0000$hira\u0000$displayName", grp)
                        }
                    }
                }
                isLatin(first) -> {
                    val low = basis.lowercase(Locale.US)
                    val grp = first.uppercaseChar().toString()
                    val b = when (jpSortMode) {
                        JpSortMode.GOJUON_FIRST -> "4"
                        JpSortMode.LATIN_FIRST -> "2"
                        JpSortMode.ROMAJI_MIXED -> "2"
                    }
                    SortEntry("$b$low\u0000$displayName", grp)
                }
                else -> SortEntry("$symBucket${basis.lowercase(Locale.US)}\u0000$displayName", "#")
            }
        }

        if (language == "zh") {
            val firstNorm = toHiragana(basis).firstOrNull() ?: '#'
            if (isKana(firstNorm)) {
                return if (cnKanaMode == CnKanaMode.KANA_FIRST) {
                    val hira = normalizeGojuon(basis)
                    SortEntry("1$hira\u0000$displayName", gojuonRow(hira.firstOrNull() ?: 'あ'))
                } else {
                    val rom = kanaToRomaji(basis).lowercase(Locale.US)
                    val grp = rom.firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: "#"
                    SortEntry("2$rom\u0000$displayName", grp)
                }
            }
            // Chinese Pinyin + English/Latin mixed A-Z sorting
            val low = basis.lowercase(Locale.US)
            return if (isLatin(first)) {
                SortEntry("2$low\u0000$displayName", first.uppercaseChar().toString())
            } else {
                SortEntry("$symBucket$low\u0000$displayName", "#")
            }
        }

        // Korean and all other locales: preserve reading order with configurable symbol placement.
        val low = basis.lowercase(Locale.US)
        val grp = when {
            isLatin(first) -> first.uppercaseChar().toString()
            first.code in 0xAC00..0xD7A3 -> first.toString()
            else -> "#"
        }
        val bucket = if (grp == "#") symBucket else "2"
        return SortEntry("$bucket$low\u0000$displayName", grp)
    }

    fun gojuonRow(hira: Char): String = when (hira) {
        in 'あ'..'お' -> "あ"
        in 'か'..'こ' -> "か"
        in 'さ'..'そ' -> "さ"
        in 'た'..'と' -> "た"
        in 'な'..'の' -> "な"
        in 'は'..'ほ' -> "は"
        in 'ま'..'も' -> "ま"
        'や', 'ゆ', 'よ' -> "や"
        in 'ら'..'ろ' -> "ら"
        'わ', 'を', 'ん' -> "わ"
        else -> "#"
    }

    /**
     * Zero-IME numeric quick search matcher.
     * Supports English T9, Chinese Pinyin initials + full Pinyin T9 (e.g. "99" -> WeiXin / WX),
     * and Japanese 10-key Kana (e.g. "2" -> か/カメラ/カレンダー).
     * Returns match score (> 0 = matched; higher = stronger match).
     */
    fun numericMatchScore(
        digits: String,
        displayName: String,
        reading: String,
        customReading: String = "",
        mode: SearchLangMode = SearchLangMode.AUTO
    ): Int {
        if (digits.isEmpty()) return 1
        val rawName = displayName.trim()
        val rawRead = reading.trim()
        val rawCustom = customReading.trim()

        // 0. Direct digit match in name
        if (rawName.contains(digits)) return 90

        var best = 0

        // 1. Japanese 10-key Kana match (1=あ, 2=か, ..., 0=わ)
        if (mode == SearchLangMode.AUTO || mode == SearchLangMode.JA_KANA10) {
            for (cand in listOf(rawCustom, rawRead, rawName)) {
                if (cand.isEmpty()) continue
                val seq = toKana10KeySequence(cand)
                if (seq.startsWith(digits)) best = maxOf(best, 100)
                else if (seq.contains(digits)) best = maxOf(best, 70)
            }
        }

        // 2. Chinese Pinyin initials + full Pinyin T9 & English T9 & Romaji T9
        if (mode == SearchLangMode.AUTO || mode == SearchLangMode.EN_T9 || mode == SearchLangMode.ZH_PINYIN) {
            val candidates = listOf(rawCustom, rawRead, rawName, kanaToRomaji(rawRead), kanaToRomaji(rawName))
            for (cand in candidates) {
                if (cand.isEmpty()) continue
                // Word / syllable initials (e.g., "Wei Xin" -> "wx" -> "99", "Zhi Fu Bao" -> "zfb" -> "932")
                val initials = extractInitials(cand)
                val initT9 = toT9Sequence(initials)
                if (initT9.startsWith(digits)) best = maxOf(best, 110)
                else if (initT9.contains(digits)) best = maxOf(best, 80)

                val fullT9 = toT9Sequence(cand)
                if (fullT9.startsWith(digits)) best = maxOf(best, 95)
                else if (fullT9.contains(digits)) best = maxOf(best, 60)
            }
        }

        return best
    }

    /** Extracts word/camelCase/space-separated initials (e.g., "Wei Xin" -> "WX", "WeChat" -> "WC"). */
    fun extractInitials(text: String): String {
        val sb = StringBuilder()
        var atBoundary = true
        var prevLower = false
        for (ch in text) {
            if (isLatin(ch)) {
                if (atBoundary || (prevLower && ch.isUpperCase())) {
                    sb.append(ch.lowercaseChar())
                }
                atBoundary = false
                prevLower = ch.isLowerCase()
            } else {
                atBoundary = true
                prevLower = false
            }
        }
        return sb.toString()
    }

    private val KANA_ROMAJI = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'っ' to "t",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo", 'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n", 'ゔ' to "vu", 'ー' to ""
    )
}
