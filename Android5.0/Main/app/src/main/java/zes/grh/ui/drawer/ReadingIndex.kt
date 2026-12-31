package zes.grh.ui.drawer

import android.content.Context
import java.io.DataInputStream
import java.text.Normalizer
import java.util.Locale

/**
 * Construct on the app-list worker. Group and key derive from the same reading so
 * every visible index segment is contiguous, including labels containing mixed scripts.
 */
class ReadingIndex(context: Context, locale: Locale) {
    private val language = locale.language
    private val table = when (language) {
        "ja", "ko", "zh" -> Dictionary(context, language)
        else -> null
    }
    private data class Token(val key: String, val group: String)
    private val cache = HashMap<String, Token>()

    fun key(label: String): String = token(label).key
    fun group(label: String): String = token(label).group

    private fun token(label: String): Token = cache.getOrPut(label) {
        val normalized = Normalizer.normalize(label, Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)
        val spoken = table?.convert(normalized) ?: normalized
        val folded = if (language == "ja") japanese(spoken) else spoken
        // Decompose Latin diacritics without breaking modern Hangul syllables.
        val text = buildString {
            for (ch in folded) {
                if (ch in '\u00C0'..'\u024f' || ch in '\u1e00'..'\u1eff') {
                    when (ch) {
                        'æ' -> append("ae")
                        'ø', 'œ' -> append('o')
                        'ł' -> append('l')
                        'ß' -> append("ss")
                        'đ', 'ð' -> append('d')
                        else -> append(Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)[0])
                    }
                } else if (ch !in '\u0300'..'\u036f') append(ch)
            }
        }
        val first = text.firstOrNull() ?: '\u0000'
        val initial = when {
            language == "ja" && first in 'あ'..'ん' -> kanaRow(first)
            language == "ko" && first in '가'..'힣' -> KOREAN_INITIALS[(first - '가') / 588]
            language == "ko" && first in '\u1100'..'\u1112' -> KOREAN_INITIALS[first - '\u1100']
            first in 'a'..'z' -> first.uppercaseChar()
            else -> '#'
        }
        val bucket = when (initial) {
            '#' -> '2'
            in 'A'..'Z' -> '1'
            else -> '0'
        }
        Token("$bucket$initial$text\u0000$spoken\u0000$normalized", initial.toString())
    }

    private fun kanaRow(ch: Char) = when {
        ch < 'か' -> 'あ'
        ch < 'さ' -> 'か'
        ch < 'た' -> 'さ'
        ch < 'な' -> 'た'
        ch < 'は' -> 'な'
        ch < 'ま' -> 'は'
        ch < 'や' -> 'ま'
        ch < 'ら' -> 'や'
        ch < 'わ' -> 'ら'
        else -> 'わ'
    }

    private fun japanese(input: String): String = buildString {
        val raw = Normalizer.normalize(input, Normalizer.Form.NFD)
        for (ch in raw) {
            if (ch == '\u3099' || ch == '\u309a') continue
            val kana = if (ch in 'ァ'..'ヶ') ch - 0x60 else ch
            val small = SMALL.indexOf(kana)
            when {
                small >= 0 -> append(FULL[small])
                kana == 'ー' && isNotEmpty() -> append(vowel(last()))
                kana == 'ゝ' || kana == 'ヽ' -> append(lastOrNull() ?: kana)
                else -> append(kana)
            }
        }
    }

    private fun vowel(previous: Char) = when (previous) {
        in "あかさたなはまやらわ" -> 'あ'
        in "いきしちにひみりゐ" -> 'い'
        in "うくすつぬふむゆる" -> 'う'
        in "えけせてねへめれゑ" -> 'え'
        in "おこそとのほもよろを" -> 'お'
        else -> 'ー'
    }

    /** One sorted integer per code point plus a shared syllable table. */
    private class Dictionary(context: Context, language: String) {
        private val sounds: Array<String>
        private val records: IntArray
        private val words: Map<Char, List<Pair<String, String>>>
        init {
            val path = "readings/$language"
            DataInputStream(context.assets.open("$path.bin").buffered()).use { data ->
                sounds = Array(data.readUnsignedShort()) { data.readUTF() }
                records = IntArray(data.readInt()) { data.readInt() }
            }
            words = if (language == "ko") emptyMap() else {
                context.assets.open("$path.tsv").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() }.map { it.substringBefore('\t') to it.substringAfter('\t') }
                        .sortedByDescending { it.first.length }.groupBy { it.first[0] }
                }
            }
        }

        private fun lookup(code: Int): String? {
            if (code !in 0x3400..0x3ffff) return null
            var low = 0
            var high = records.lastIndex
            while (low <= high) {
                val mid = (low + high) ushr 1
                val entry = records[mid]
                val current = entry ushr 12
                when {
                    current < code -> low = mid + 1
                    current > code -> high = mid - 1
                    else -> return sounds[entry and 0xfff]
                }
            }
            return null
        }

        fun convert(label: String): String = buildString {
            var index = 0
            while (index < label.length) {
                val cp = Character.codePointAt(label, index)
                val after = index + Character.charCount(cp)
                val word = words[label[index]]?.firstOrNull { (spelling, _) ->
                    // Single-character native readings apply to standalone words.
                    (spelling.length > 1 || (index == 0 && (after == label.length ||
                        Character.codePointAt(label, after) !in 0x3400..0x9fff))) &&
                        label.startsWith(spelling, index)
                }
                if (word != null) {
                    append(word.second)
                    index += word.first.length
                } else {
                    val sound = lookup(cp)
                    if (sound == null) appendCodePoint(cp) else append(sound)
                    index = after
                }
            }
        }
    }

    companion object {
        /** Gojūon rows shown as a complete Japanese index, including rows with no app yet. */
        val japaneseRows: List<String> = listOf("あ", "か", "さ", "た", "な", "は", "ま", "や", "ら", "わ")
        const val SMALL = "ぁぃぅぇぉっゃゅょゎゕゖ"
        const val FULL = "あいうえおつやゆよわかけ"
        const val KOREAN_INITIALS = "ㄱㄱㄴㄷㄷㄹㅁㅂㅂㅅㅅㅇㅈㅈㅊㅋㅌㅍㅎ"
    }
}
