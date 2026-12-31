package zes.grh.ui.drawer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ReadingIndexTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun japaneseScriptsAndGroupsSortAsOneIndex() {
        val index = ReadingIndex(context, Locale.JAPANESE)
        val entries = listOf(
            "音楽" to "あ", "大阪" to "あ", "ｶﾒﾗ" to "か", "ぎんこう" to "か", "銀行" to "か",
            "設定" to "さ", "写真" to "さ", "時計" to "た", "電卓" to "た", "ヂ" to "た",
            "猫" to "な", "日本語" to "な", "花" to "は", "バス" to "は", "パソコン" to "は",
            "漫画" to "ま", "山" to "や", "連絡先" to "ら", "和食" to "わ", "ＡＢＣ" to "A",
            "35Garaho" to "Z", "123" to "#"
        )
        for ((name, expected) in entries) assertEquals(name, expected, index.group(name))
        val ordered = entries.reversed().sortedBy { index.key(it.first) }.map { index.group(it.first) }
        assertEquals(entries.map { it.second }, ordered)
        assertTrue(index.key("時計") < index.key("とまと"))
        assertTrue(index.key("東京") < index.key("時計"))
        assertTrue(index.key("時計") < index.key("トマト"))
    }

    @Test fun pinyinIsToneIndependentAndAccountsForCommonPolyphones() {
        val index = ReadingIndex(context, Locale.SIMPLIFIED_CHINESE)
        for ((name, expected) in mapOf("重庆" to "C", "重启" to "C", "重要" to "Z",
            "微信" to "W", "天气" to "T", "支付寶" to "Z", "行程" to "X", "银行" to "Y",
            "行业" to "H", "网易云音乐" to "W", "相册" to "X", "语" to "Y", "測試" to "C")) {
            assertEquals(name, expected, index.group(name))
        }
        assertTrue(index.key("北京") < index.key("本地"))
        assertTrue(index.key("阿里") < index.key("百度"))
    }

    @Test fun hangulInitialsAndLatinNames() {
        val ko = ReadingIndex(context, Locale.KOREAN)
        assertEquals("ㄱ", ko.group("계산기"))
        assertEquals("ㅅ", ko.group("시계"))
        assertEquals("ㅇ", ko.group("음악"))
        assertEquals("ㅎ", ko.group("한글"))
        assertEquals("ㅈ", ko.group("電話"))
        assertTrue(ko.key("전화") < ko.key("Android"))
        val en = ReadingIndex(context, Locale.ENGLISH)
        assertEquals("E", en.group("  Éclair"))
        assertEquals("A", en.group("Ａlpha"))
        assertEquals("#", en.group(""))
        assertEquals("#", en.group("123"))
        assertTrue(en.key("35Garaho") < en.key("123"))
    }
}
