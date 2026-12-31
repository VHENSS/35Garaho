package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.weather.WeatherKeypadModel

/**
 * Pure-JVM tests for the App Drawer full-screen search page:
 *  - the matching/highlight engine (reusing DrawerSearchPolicy + SearchAndSort T9),
 *  - focus rules (immediate first-result focus, clamped D-pad movement),
 *  - the phone-keypad multi-tap text state and
 *  - the MD2 design tokens.
 */
class DrawerSearchModelTest {

    private val camera = DrawerSearchItem("com.example.camera", "Camera", "camera", "com.example.camera")
    private val clock = DrawerSearchItem("com.example.clock", "Clock", "clock", "com.example.clock")
    private val weixin = DrawerSearchItem("com.tencent.mm", "微信", "Wei Xin", "com.tencent.mm")
    private val kamera = DrawerSearchItem("jp.example.kamera", "カメラ", "かめら", "jp.example.kamera")
    private val settings = DrawerSearchItem("com.example.settings", "Settings", "settings", "com.example.settings")
    private val items = listOf(camera, clock, weixin, kamera, settings)

    // ------------------------------------------------------------------ literal matching

    @Test fun blankQueryKeepsEveryItemInExistingOrderWithoutHighlight() {
        val all = DrawerSearchEngine.search(items, "")
        assertEquals(items.map { it.id }, all.map { it.item.id })
        assertTrue(all.all { it.ranges.isEmpty() && it.score == 0 })
        assertEquals(items.size, DrawerSearchEngine.search(items, "   ").size)
    }

    @Test fun textQueryUsesTheDrawerMatcherAcrossNameReadingAndPackage() {
        assertEquals(listOf(camera.id), DrawerSearchEngine.search(items, "cam").map { it.item.id })
        assertEquals("case-insensitive", listOf(camera.id), DrawerSearchEngine.search(items, "CAMERA").map { it.item.id })
        assertEquals("reading", listOf(weixin.id), DrawerSearchEngine.search(items, "Wei Xin").map { it.item.id })
        assertEquals("package name", listOf(settings.id), DrawerSearchEngine.search(items, "example.settings").map { it.item.id })
        assertTrue("non-matching query yields no rows", DrawerSearchEngine.search(items, "zzzz").isEmpty())
    }

    @Test fun romajiStillReachesJapaneseNamesWithTheExistingMatcher() {
        assertEquals(listOf(kamera.id), DrawerSearchEngine.search(items, "kamera").map { it.item.id })
        assertEquals(listOf(kamera.id), DrawerSearchEngine.search(items, "KAMERA").map { it.item.id })
        assertTrue(DrawerSearchEngine.search(items, "denwa").isEmpty())
    }

    // ------------------------------------------------------------------ T9 / language matching

    @Test fun numericQueryRunsTheExistingT9PinyinAndKanaMatcher() {
        // English T9: 226 -> Camera. Reading T9 is the fallback used by SearchAndSort.
        assertEquals(listOf(camera.id), DrawerSearchEngine.search(items, "226").map { it.item.id })
        // Chinese Pinyin initials: 99 -> Wei Xin (WeiXin -> WX -> 99).
        assertEquals(listOf(weixin.id), DrawerSearchEngine.search(items, "99").map { it.item.id })
        // Japanese 10-key kana: 2 -> かめら (カメラ).
        val kana = DrawerSearchEngine.search(items, "2").map { it.item.id }
        assertTrue("kana row matches 2: $kana", kana.contains(kamera.id))
        assertTrue("T9 numeric matching is only for pure digit queries", DrawerSearchEngine.isNumericQuery("226"))
        assertFalse(DrawerSearchEngine.isNumericQuery("2k"))
        assertFalse(DrawerSearchEngine.isNumericQuery(""))
        assertTrue("a padded numeric query is still the trimmed numeric query", DrawerSearchEngine.isNumericQuery(" 226 "))
        assertFalse(DrawerSearchEngine.isNumericQuery("abc"))
    }

    @Test fun numericQueryKeepsLiteralMatchesAndPrefersTheStrongestScore() {
        val numeric = DrawerSearchItem("app.2048", "2048", "2048", "app.2048")
        val withLiteral = items + numeric
        val results = DrawerSearchEngine.search(withLiteral, "2048")
        assertTrue("a literal digit name stays matchable", results.any { it.item.id == numeric.id })
        assertTrue("the literal score wins over any T9 score",
            results.first().item.id == numeric.id && results.first().score >= 100)
        // A mixed alphanumeric query stays on the literal drawer matcher (never T9).
        val mixed = items + DrawerSearchItem("app.2k", "2K Sports", "2K Sports", "app.2k")
        assertEquals(listOf("app.2k"), DrawerSearchEngine.search(mixed, "2k").map { it.item.id })
    }

    // ------------------------------------------------------------------ highlight

    @Test fun highlightRangesAreCaseInsensitiveNonOverlappingAndOrdered() {
        assertEquals(listOf(0..2, 7..9), DrawerSearchEngine.highlightRanges("Camera Camera", "cam"))
        assertEquals(listOf(0..2), DrawerSearchEngine.highlightRanges("CAMERA", "cam"))
        assertEquals(listOf(1..2), DrawerSearchEngine.highlightRanges("aCa", "ca"))
        assertEquals("overlaps never double-highlight", listOf(0..1), DrawerSearchEngine.highlightRanges("aaa", "aa"))
        assertEquals("unicode substrings", listOf(0..0, 2..2), DrawerSearchEngine.highlightRanges("相机相片", "相"))
        assertTrue("blank query has no ranges", DrawerSearchEngine.highlightRanges("Camera", "  ").isEmpty())
        assertTrue("no literal match has no ranges", DrawerSearchEngine.highlightRanges("Camera", "zzz").isEmpty())
        assertTrue("query longer than name has no ranges", DrawerSearchEngine.highlightRanges("Cam", "camera").isEmpty())
    }

    @Test fun textSearchResultCarriesTheHighlightRangesForTheDisplayName() {
        val results = DrawerSearchEngine.search(items, "cam")
        assertEquals(listOf(0..2), results.single().ranges)
        assertTrue("a reading-only match still yields a row (nothing to highlight in the name)",
            DrawerSearchEngine.search(items, "Wei Xin").single().ranges.isEmpty())
        assertEquals("T9 result without literal digits highlights nothing",
            emptyList<IntRange>(), DrawerSearchEngine.search(items, "226").single().ranges)
    }

    // ------------------------------------------------------------------ focus

    @Test fun everyQueryChangeFocusesTheFirstResultImmediately() {
        assertEquals(0, DrawerSearchFocusPolicy.first(5))
        assertEquals(0, DrawerSearchFocusPolicy.afterQueryChange(1))
        assertEquals(-1, DrawerSearchFocusPolicy.first(0))
        assertEquals(-1, DrawerSearchFocusPolicy.afterQueryChange(0))
    }

    @Test fun focusMovementClampsAtListEdgesAndNeverEscapes() {
        assertEquals(1, DrawerSearchFocusPolicy.move(0, 1, 3))
        assertEquals(0, DrawerSearchFocusPolicy.move(0, -1, 3))
        assertEquals(2, DrawerSearchFocusPolicy.move(2, 1, 3))
        assertEquals(0, DrawerSearchFocusPolicy.move(1, -1, 3))
        assertEquals(-1, DrawerSearchFocusPolicy.move(0, 1, 0))
        assertEquals(0, DrawerSearchFocusPolicy.clamp(-4, 3))
        assertEquals(2, DrawerSearchFocusPolicy.clamp(99, 3))
        assertEquals(-1, DrawerSearchFocusPolicy.clamp(0, 0))
    }

    // ------------------------------------------------------------------ keypad text state

    @Test fun multiTapCyclesTheSameDigitAndCommitsDifferentDigits() {
        val m = DrawerSearchTextModel("", 32)
        assertTrue(m.tapDigit(2, 0))
        assertEquals("a", m.text)
        m.tapDigit(2, 100)
        assertEquals("b", m.text)
        m.tapDigit(2, 200)
        assertEquals("c", m.text)
        m.tapDigit(2, 300)
        assertEquals("a", m.text)
        // A different digit commits the current character and starts the next one.
        m.tapDigit(3, 350)
        assertEquals("ad", m.text)
        assertEquals(2, m.cursor)
    }

    @Test fun sameDigitAfterTheMultiTapTimeoutStartsANewCharacter() {
        val m = DrawerSearchTextModel("", 32)
        m.tapDigit(2, 0)          // a
        m.tapDigit(2, 100)
        m.tapDigit(2, 200)        // c
        assertEquals("c", m.text)
        // 900 ms + 1: no cycle -> a new 'a' is appended rather than cycling the old 'c'.
        m.tapDigit(2, 200 + DrawerSearchSpec.MULTITAP_TIMEOUT_MS + 1)
        assertEquals("ca", m.text)
    }

    @Test fun keypadCanTypeCameraAndBookWithTheDocumentedFlow() {
        val camera = DrawerSearchTextModel("", 32)
        repeat(3) { camera.tapDigit(2, 0) }         // c
        camera.tapDigit(2, 1000)                    // a (same key, after pause)
        camera.tapDigit(6, 1000)                    // m
        repeat(2) { camera.tapDigit(3, 1000) }      // e
        repeat(3) { camera.tapDigit(7, 1000) }      // r
        camera.tapDigit(2, 1000)                    // a
        assertEquals("camera", camera.text)

        val book = DrawerSearchTextModel("", 32)
        repeat(2) { book.tapDigit(2, 0) }           // b
        repeat(3) { book.tapDigit(6, 1000) }        // o
        repeat(3) { book.tapDigit(6, 2000) }        // second o after timeout
        repeat(2) { book.tapDigit(5, 3000) }        // k
        assertEquals("book", book.text)
    }

    @Test fun cursorEditingBackspaceClearAndModesWork() {
        val m = DrawerSearchTextModel("ac", 8)
        assertEquals(2, m.cursor)
        assertTrue(m.moveLeft())
        assertEquals(1, m.cursor)
        m.tapDigit(2, 1000) // 'a' inserted at cursor 1 -> aac
        assertEquals("aac", m.text)
        assertEquals(2, m.cursor)
        assertTrue(m.moveLeft())
        assertEquals(1, m.cursor)
        m.tapDigit(3, 2000) // 'd' inserted at cursor 1 -> adac
        assertEquals("adac", m.text)
        assertTrue(m.backspace())
        assertEquals("aac", m.text)
        assertTrue(m.clear())
        assertEquals("", m.text)
        assertEquals(0, m.cursor)
        assertFalse(m.backspace())

        assertEquals(WeatherKeypadModel.TextMode.UPPER, m.cycleMode(1))
        m.tapDigit(2, 0)
        assertEquals("A", m.text)
        assertEquals(WeatherKeypadModel.TextMode.DIGITS, m.cycleMode(1))
        m.tapDigit(2, 10)
        m.tapDigit(2, 20)
        m.tapDigit(6, 30)
        assertEquals("A226", m.text)
        assertEquals(WeatherKeypadModel.TextMode.SYMBOLS, m.cycleMode(1))
        assertEquals(WeatherKeypadModel.TextMode.LOWER, m.cycleMode(1))
    }

    @Test fun updateFromTextMirrorsImeEditsAndRespectsMaxLength() {
        val m = DrawerSearchTextModel("", 8)
        m.updateFromText("camera", 3)
        assertEquals("camera", m.text)
        assertEquals(3, m.cursor)
        m.tapDigit(2, 0)
        assertEquals("camaera", m.text) // character inserted at cursor 3

        val limited = DrawerSearchTextModel("", 5)
        limited.updateFromText("camera", 5)
        assertEquals("camer", limited.text)
        assertTrue(limited.atLimit)
        assertFalse(limited.tapDigit(6, 0))
        assertEquals("camer", limited.text)

        val noRoom = DrawerSearchTextModel("abcde", 5)
        assertFalse("cannot append past maxLength", noRoom.tapDigit(6, 0))
        assertEquals("abcde", noRoom.text)
        // At the limit the same digit may still cycle (it does not grow the buffer).
        val cycleAtLimit = DrawerSearchTextModel("", 1)
        cycleAtLimit.tapDigit(2, 0)
        cycleAtLimit.tapDigit(2, 100)
        cycleAtLimit.tapDigit(2, 200)
        assertEquals("c", cycleAtLimit.text)
    }

    @Test fun movedCursorAndResetCompositionStartANewDigitCandidate() {
        val m = DrawerSearchTextModel("", 32)
        m.tapDigit(2, 0)    // a
        m.moveLeft()        // cursor 0, composition reset
        m.tapDigit(2, 10)   // inserts a new 'a' at 0 -> aa
        assertEquals("aa", m.text)
        assertTrue(m.moveLeft())
        m.resetComposition()
        m.tapDigit(2, 20)
        assertEquals("aaa", m.text)
    }

    // ------------------------------------------------------------------ design tokens

    @Test fun md2GeometryTokensMatchTheQuietFullScreenSpec() {
        assertEquals(12, DrawerSearchSpec.SEARCH_BAR_RADIUS_DP)
        assertEquals(0xFFF2F3F5.toInt(), DrawerSearchSpec.SEARCH_BAR_LIGHT)
        assertEquals(0xFF1E2023.toInt(), DrawerSearchSpec.SEARCH_BAR_DARK)
        assertEquals(48, DrawerSearchSpec.ROW_HEIGHT_DP)
        assertEquals(20, DrawerSearchSpec.ROW_ICON_DP)
        assertEquals(15f, DrawerSearchSpec.ROW_NAME_SP)
        assertEquals(22f, DrawerSearchSpec.TITLE_SP)
        assertEquals(8, DrawerSearchSpec.FOCUS_INSET_DP)
        assertEquals(10, DrawerSearchSpec.FOCUS_CORNER_DP)
        assertEquals(0.08f, DrawerSearchSpec.FOCUS_FILL_FRACTION)
        assertEquals(2.5f, DrawerSearchSpec.FOCUS_BAR_DP)
        assertEquals(16, DrawerSearchSpec.ROW_KEYLINE_DP)
        assertEquals(12, DrawerSearchSpec.ICON_TEXT_GAP_DP)
        assertEquals("20dp icon + 12dp gap stops at the 48dp text keyline",
            16 + 20 + 12, 48)
        assertEquals("title keyline == row keyline", 16, DrawerSearchSpec.ROW_KEYLINE_DP)
    }
}
