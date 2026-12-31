package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the keypad text-entry subpage state machine used by every Weather text
 * field: URL, headers, API keys, JSONPath mappings and city/coordinate input.
 */
class WeatherKeypadTextModelTest {
    private val lower = WeatherKeypadModel.TextMode.LOWER
    private val upper = WeatherKeypadModel.TextMode.UPPER
    private val digits = WeatherKeypadModel.TextMode.DIGITS
    private val symbols = WeatherKeypadModel.TextMode.SYMBOLS

    private fun modelAt(mode: WeatherKeypadModel.TextMode, initial: String = "", max: Int = 100): WeatherKeypadTextModel {
        val model = WeatherKeypadTextModel(initial, max)
        repeat(WeatherKeypadModel.TextMode.values().indexOf(mode)) { model.cycleMode(1) }
        assertEquals(mode, model.mode)
        return model
    }

    @Test
    fun characterPalettesCoverEverythingTheWeatherFieldsNeed() {
        val union = WeatherKeypadModel.TextMode.values().flatMap { it.palette.toSet() }.toSet()
        val samples = listOf(
            "https://example.com/w?lat={lat}&lon={lon}&city={city}&key={key}",
            "Authorization: Bearer {key}",
            "X-QW-Api-Key: K",
            "$.now.temp[0].value",
            "https://api.qweather.com",
            "35.68, 139.76",
            "api.openweathermap.org"
        )
        for (sample in samples) {
            for (ch in sample) {
                if (ch == '\n' || ch == '\t') continue
                assertTrue("palette is missing '$ch' from $sample", ch in union)
            }
        }
        assertEquals(listOf("abc", "ABC", "123", "#+="), WeatherKeypadModel.TextMode.values().map { it.label })
        assertEquals(upper, lower.next(1))
        assertEquals(digits, upper.next(1))
        assertEquals(symbols, digits.next(1))
        assertEquals(lower, symbols.next(1))
        assertEquals(symbols, lower.next(-1))
        assertTrue(lower.palette.isNotEmpty() && upper.palette.isNotEmpty())
        assertTrue(digits.palette.isNotEmpty() && symbols.palette.isNotEmpty())
    }

    @Test
    fun digitGroupsMatchAPhoneKeypad() {
        assertEquals("abc", WeatherKeypadModel.digitGroup(lower, 2))
        assertEquals("def", WeatherKeypadModel.digitGroup(lower, 3))
        assertEquals("ghi", WeatherKeypadModel.digitGroup(lower, 4))
        assertEquals("jkl", WeatherKeypadModel.digitGroup(lower, 5))
        assertEquals("mno", WeatherKeypadModel.digitGroup(lower, 6))
        assertEquals("pqrs", WeatherKeypadModel.digitGroup(lower, 7))
        assertEquals("tuv", WeatherKeypadModel.digitGroup(lower, 8))
        assertEquals("wxyz", WeatherKeypadModel.digitGroup(lower, 9))
        assertEquals(" ", WeatherKeypadModel.digitGroup(lower, 0))
        assertEquals("ABC", WeatherKeypadModel.digitGroup(upper, 2))
        assertEquals("WXYZ", WeatherKeypadModel.digitGroup(upper, 9))
        assertEquals("", WeatherKeypadModel.digitGroup(digits, 4))
        assertTrue('$' in WeatherKeypadModel.digitGroup(symbols, 7))
        assertTrue('/' in WeatherKeypadModel.digitGroup(symbols, 2))
    }

    @Test
    fun initialStateStartsAtTheEndWithNoPendingCharacter() {
        val model = WeatherKeypadTextModel("hello", 256)
        assertEquals("hello", model.text)
        assertEquals(5, model.cursor)
        assertNull(model.pending)
        assertEquals(lower, model.mode)
        assertFalse(model.atLimit)
        assertEquals("hello▌", model.preview())
    }

    @Test
    fun upDownSelectsAndCyclesThenOkApplies() {
        val model = WeatherKeypadTextModel("", 10)
        assertTrue(model.step(1))
        assertEquals('a', model.pending)
        assertEquals("[a]", model.preview())
        assertTrue(model.step(1))
        assertEquals('b', model.pending)
        assertTrue(model.step(-1))
        assertEquals('a', model.pending)
        assertEquals("a", model.apply())
        assertEquals("a", model.text)
        assertEquals(1, model.cursor)
        assertNull(model.pending)
        assertEquals("a▌", model.preview())
    }

    @Test
    fun rightCommitsThePendingCharacterAndAdvances() {
        val model = WeatherKeypadTextModel("", 10)
        model.step(1)
        assertTrue(model.moveRight())
        assertEquals("a", model.text)
        assertEquals(1, model.cursor)
        assertNull(model.pending)
        model.step(1)
        model.step(1)
        assertEquals('b', model.pending)
        assertTrue(model.moveRight())
        assertEquals("ab", model.text)
        assertEquals(2, model.cursor)
        assertEquals("ab", model.apply())

        // Right on an empty cursor at the end is a no-op.
        assertFalse(model.moveRight())
        assertEquals(2, model.cursor)
    }

    @Test
    fun leftMovesCursorWithoutInsertingAndDiscardsPending() {
        val model = WeatherKeypadTextModel("abc", 10)
        model.step(1)
        assertEquals('a', model.pending)
        assertTrue(model.moveLeft())
        assertEquals(2, model.cursor)
        assertNull(model.pending)
        assertEquals("abc", model.text)
        assertTrue(model.moveLeft())
        assertTrue(model.moveLeft())
        assertFalse(model.moveLeft())
        assertEquals(0, model.cursor)
        assertEquals("▌abc", model.preview())
        assertTrue(model.moveRight())
        assertEquals(1, model.cursor)
        assertEquals("abc", model.text)
    }

    @Test
    fun charactersCanBeInsertedInTheMiddleOfExistingText() {
        val model = WeatherKeypadTextModel("ac", 10)
        assertTrue(model.moveLeft())
        assertEquals(1, model.cursor)
        model.step(1)
        assertEquals('a', model.pending)
        model.step(1)
        assertEquals('b', model.pending)
        assertTrue(model.moveRight())
        assertEquals("abc", model.text)
        assertEquals(2, model.cursor)
        assertEquals("abc", model.apply())
    }

    @Test
    fun digitKeysJumpThroughGroupsAndRepeatedPressesCycle() {
        val model = WeatherKeypadTextModel("", 20)
        assertTrue(model.tapDigit(4))
        assertEquals('g', model.pending)
        model.tapDigit(4)
        assertEquals('h', model.pending)
        model.tapDigit(4)
        assertEquals('i', model.pending)
        model.tapDigit(4)
        assertEquals('g', model.pending)
        // A different digit starts its own group.
        model.tapDigit(3)
        assertEquals('d', model.pending)
        model.tapDigit(3)
        assertEquals('e', model.pending)
        assertTrue(model.moveRight())
        assertEquals("e", model.text)
        assertEquals("e", model.apply())
    }

    @Test
    fun upperModeDigitGroupsAreUppercase() {
        val model = modelAt(upper)
        model.tapDigit(2)
        assertEquals('A', model.pending)
        model.tapDigit(2)
        assertEquals('B', model.pending)
        model.tapDigit(6)
        assertEquals('M', model.pending)
        assertEquals("M", model.apply())
    }

    @Test
    fun digitsModeInsertsDigitsDirectly() {
        val model = modelAt(digits, "ab")
        assertTrue(model.tapDigit(1))
        assertEquals("ab1", model.text)
        assertEquals(3, model.cursor)
        assertTrue(model.tapDigit(0))
        assertTrue(model.tapDigit(5))
        assertEquals("ab105", model.text)
        assertNull(model.pending)
        assertEquals("ab105", model.apply())
        assertEquals("ab105▌", model.preview())
    }

    @Test
    fun symbolsModeSupportsPunctuationThroughGroupsAndDpadCycling() {
        val model = modelAt(symbols)
        model.tapDigit(7)
        assertEquals('|', model.pending)
        model.tapDigit(7)
        assertEquals('^', model.pending)
        model.tapDigit(7)
        assertEquals('$', model.pending)
        model.tapDigit(7)
        assertEquals('*', model.pending)
        assertEquals("*", model.apply())

        val cycled = modelAt(symbols)
        val seen = LinkedHashSet<Char>()
        repeat(symbols.palette.length) {
            cycled.step(1)
            seen.add(cycled.pending!!)
        }
        assertEquals(symbols.palette.toSet(), seen)
    }

    @Test
    fun everyPaletteCharacterIsReachableWithDpadSteps() {
        for (mode in WeatherKeypadModel.TextMode.values()) {
            val model = modelAt(mode)
            val seen = LinkedHashSet<Char>()
            repeat(mode.palette.length) {
                assertTrue(model.step(1))
                seen.add(model.pending!!)
            }
            assertEquals("$mode palette reachable", mode.palette.toSet(), seen)
            // Up from the first candidate wraps to the last palette character.
            assertEquals(mode.palette.last(), model.pending)
            model.step(1)
            assertEquals(mode.palette.first(), model.pending)
        }
    }

    @Test
    fun backspaceCancelsPendingThenDeletesBeforeCursor() {
        val model = WeatherKeypadTextModel("abc", 10)
        model.step(1)
        assertTrue(model.backspace())
        assertNull(model.pending)
        assertEquals("abc", model.text)
        assertTrue(model.backspace())
        assertEquals("ab", model.text)
        assertEquals(2, model.cursor)
        assertTrue(model.backspace())
        assertTrue(model.backspace())
        assertEquals("", model.text)
        assertEquals(0, model.cursor)
        assertFalse(model.backspace())

        val middle = WeatherKeypadTextModel("abc", 10)
        middle.moveLeft()
        assertTrue(middle.backspace())
        assertEquals("ac", middle.text)
        assertEquals(1, middle.cursor)
    }

    @Test
    fun clearResetsTextCursorModeAndPending() {
        val model = WeatherKeypadTextModel("abc", 10)
        model.step(1)
        assertTrue(model.clear())
        assertEquals("", model.text)
        assertEquals(0, model.cursor)
        assertNull(model.pending)
        assertFalse(model.clear())
        // Clear is also what the * key and the Clear softkey call.
    }

    @Test
    fun cycleModeWrapsAndDropsAnyPendingCandidate() {
        val model = WeatherKeypadTextModel("", 10)
        model.step(1)
        assertEquals('a', model.pending)
        assertTrue(model.cycleMode(1))
        assertEquals(upper, model.mode)
        assertNull(model.pending)
        model.cycleMode(1)
        assertEquals(digits, model.mode)
        model.cycleMode(1)
        assertEquals(symbols, model.mode)
        model.cycleMode(1)
        assertEquals(lower, model.mode)
        model.cycleMode(-1)
        assertEquals(symbols, model.mode)
    }

    @Test
    fun maxLengthBlocksAnyFurtherInsertion() {
        val model = WeatherKeypadTextModel("abc", 3)
        assertTrue(model.atLimit)
        assertFalse(model.step(1))
        assertNull(model.pending)
        assertFalse(model.tapDigit(2))
        assertFalse(model.moveRight())
        assertEquals("abc", model.apply())
        val digitsModel = modelAt(digits, "abc", max = 3)
        assertFalse(digitsModel.tapDigit(5))
        assertEquals("abc", digitsModel.text)
    }

    @Test
    fun applyCommitsPendingAtTheEndAndNeverExceedsMaxLength() {
        val model = WeatherKeypadTextModel("ab", 3)
        model.step(1)
        assertEquals('a', model.pending)
        assertEquals("aba", model.apply())
        assertEquals("aba", model.text)
        assertEquals(3, model.cursor)
        assertNull(model.pending)

        // No candidate can be started or committed once the buffer is full.
        val full = WeatherKeypadTextModel("ab", 2)
        assertFalse(full.step(1))
        assertNull(full.pending)
        assertFalse(full.commitPending())
        assertEquals("ab", full.text)
    }

    @Test
    fun updateFromTextMirrorsImeEditsAndClampsCursorAndLength() {
        val model = WeatherKeypadTextModel("old", 50)
        model.step(1)
        model.updateFromText("new text", 4)
        assertEquals("new text", model.text)
        assertEquals(4, model.cursor)
        assertNull(model.pending)
        model.step(1)
        assertEquals("new [a]text", model.preview())
        assertEquals("new atext", model.apply())

        val tiny = WeatherKeypadTextModel("", 3)
        tiny.updateFromText("abcdef", 99)
        assertEquals("abc", tiny.text)
        assertEquals(3, tiny.cursor)
        tiny.updateFromText("x", -5)
        assertEquals("x", tiny.text)
        assertEquals(0, tiny.cursor)
    }

    @Test
    fun previewShowsCaretPendingCandidateAndPasswordMask() {
        val model = WeatherKeypadTextModel("key", 10)
        assertEquals("key▌", model.preview())
        assertEquals("•••▌", model.preview(mask = true))
        model.moveLeft()
        assertEquals("ke▌y", model.preview())
        model.step(1)
        assertEquals("ke[a]y", model.preview())
        assertEquals("••[a]•", model.preview(mask = true))
        model.moveRight()
        assertEquals("keay", model.text)
        assertEquals(3, model.cursor)
    }

    @Test
    fun candidateAtTheStartAndEndUsesTheCursorPosition() {
        val start = WeatherKeypadTextModel("abc", 10)
        start.moveLeft()
        start.moveLeft()
        start.moveLeft()
        assertEquals(0, start.cursor)
        start.step(1)
        assertEquals("[a]abc", start.preview())
        start.moveRight()
        assertEquals("aabc", start.text)
        assertEquals(1, start.cursor)

        val end = WeatherKeypadTextModel("abc", 10)
        end.step(1)
        assertEquals("abc[a]", end.preview())
    }
}
