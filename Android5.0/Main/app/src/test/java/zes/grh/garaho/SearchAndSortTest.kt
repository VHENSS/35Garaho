package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndSortTest {
    @Test fun chineseLocaleMixesPinyinAndLatinAndHandlesJapaneseKanaModes() {
        val weixin = SearchAndSort.buildSortEntry("微信", "weixin", "zh")
        val weather = SearchAndSort.buildSortEntry("Weather", "Weather", "zh")
        val whatsapp = SearchAndSort.buildSortEntry("WhatsApp", "WhatsApp", "zh")
        val kanaFirst = SearchAndSort.buildSortEntry("カメラ", "カメラ", "zh", cnKanaMode = CnKanaMode.KANA_FIRST)
        val kanaRomaji = SearchAndSort.buildSortEntry("カメラ", "カメラ", "zh", cnKanaMode = CnKanaMode.ROMAJI_MIXED)

        assertEquals("W", weixin.group)
        assertTrue(weather.sortKey < weixin.sortKey)
        assertTrue(weixin.sortKey < whatsapp.sortKey)
        assertTrue("Kana-first places Japanese kana block above A-Z", kanaFirst.sortKey < weather.sortKey)
        assertEquals("K", kanaRomaji.group)
    }

    @Test fun japaneseLocaleUnifiesGojuonVoicedYoonChoonAndSupportsThreeModes() {
        assertEquals("かめら", SearchAndSort.normalizeGojuon("カメラ"))
        assertEquals("かめら", SearchAndSort.normalizeGojuon("がめら"))
        assertEquals("はは", SearchAndSort.normalizeGojuon("ぱば"))
        assertEquals("かあ", SearchAndSort.normalizeGojuon("カー"))

        val a = SearchAndSort.buildSortEntry("アプリ", "アプリ", "ja", jpSortMode = JpSortMode.GOJUON_FIRST)
        val ka = SearchAndSort.buildSortEntry("カメラ", "カメラ", "ja", jpSortMode = JpSortMode.GOJUON_FIRST)
        val en = SearchAndSort.buildSortEntry("Chrome", "Chrome", "ja", jpSortMode = JpSortMode.GOJUON_FIRST)
        assertTrue(a.sortKey < ka.sortKey)
        assertTrue(ka.sortKey < en.sortKey)

        val enFirst = SearchAndSort.buildSortEntry("Chrome", "Chrome", "ja", jpSortMode = JpSortMode.LATIN_FIRST)
        val kaAfter = SearchAndSort.buildSortEntry("カメラ", "カメラ", "ja", jpSortMode = JpSortMode.LATIN_FIRST)
        assertTrue(enFirst.sortKey < kaAfter.sortKey)
    }

    @Test fun zeroImeNumericSearchMatchesT9PinyinInitialsAndJapanese10KeyKana() {
        // Chinese Pinyin initials: WX -> 99, ZFB -> 932
        assertTrue(SearchAndSort.numericMatchScore("99", "微信", "Wei Xin", mode = SearchLangMode.ZH_PINYIN) > 0)
        assertTrue(SearchAndSort.numericMatchScore("932", "支付宝", "Zhi Fu Bao", mode = SearchLangMode.ZH_PINYIN) > 0)
        // English T9: "226" -> Camera
        assertTrue(SearchAndSort.numericMatchScore("226", "Camera", "Camera", mode = SearchLangMode.EN_T9) > 0)
        // Japanese 10-key Kana: 2=か, 7=ま, 9=ら -> カメラ = "279"
        assertTrue(SearchAndSort.numericMatchScore("279", "カメラ", "カメラ", mode = SearchLangMode.JA_KANA10) > 0)
        // Custom reading override matches cleanly
        assertTrue(SearchAndSort.numericMatchScore("624", "メール", "メール", customReading = "Mail", mode = SearchLangMode.AUTO) > 0)
    }
}
