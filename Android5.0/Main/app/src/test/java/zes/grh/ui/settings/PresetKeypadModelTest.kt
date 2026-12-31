package zes.grh.ui.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.Tile
import zes.grh.core.keypad.TestMemoryPrefs
import zes.grh.ui.launcher.Backup

/**
 * Pure-JVM coverage for the keypad-first Presets screen and the untouched `local_presets`
 * storage contract: existing JSON schema, limits, round trip, apply/delete, name validation,
 * keypad text entry, and focus-row arithmetic.
 */
class PresetKeypadModelTest {

    private fun basePrefs(): TestMemoryPrefs = TestMemoryPrefs().apply {
        map["cols"] = 5
        map["rows"] = 6
        map["top"] = 2
        map["marginTop"] = 2
        map["gapX"] = 7
        map["gapY"] = 8
        map["visual.theme"] = 1
        map["visual.accent"] = 0xFF123456.toInt()
        map["visual.wall"] = 1
        map["visual.labels"] = false
        map["tiles"] = JSONArray().put(Tile("clock", 4, 4, 0, 0).json()).toString()
        map["readings"] = "{}"
        map["font"] = 1
    }

    // ------------------------------------------------------------------ persisted format

    @Test
    fun keysCoverExactlyTheFivePresetGroupsAndExcludePrivateLibraries() {
        val keys = Presets.keys
        for (key in listOf("cols", "rows", "top", "marginTop", "gapX", "gapY", "visual.theme",
            "visual.accent", "visual.wall", "visual.labels", "tiles")) {
            assertTrue("Presets.keys missing $key", key in keys)
        }
        assertFalse("local_presets must never be nested in a preset", "local_presets" in keys)
        assertFalse("readings must never be nested in a preset", "readings" in keys)
        assertFalse("unrelated prefs must not be captured", "font" in keys)
    }

    @Test
    fun saveKeepsTheLegacyLocalPresetsJsonSchemaAndSnapshotValues() {
        val p = basePrefs()
        assertTrue(Presets.save(p, "  First  "))
        val raw = p.getString("local_presets", null)
        assertNotNull(raw)
        val arr = JSONArray(raw)
        assertEquals(1, arr.length())
        val obj = arr.getJSONObject(0)
        assertEquals("First", obj.getString("name"))
        assertTrue(obj.getLong("time") > 0L)
        assertTrue(obj.has("values"))
        val values = obj.getJSONObject("values")
        assertEquals(5, values.getInt("cols"))
        assertEquals(6, values.getInt("rows"))
        assertEquals(7, values.getInt("gapX"))
        assertEquals(1, values.getInt("visual.theme"))
        assertEquals(0xFF123456.toInt(), values.getInt("visual.accent"))
        assertEquals(false, values.getBoolean("visual.labels"))
        assertFalse("private preset library must not be nested", values.has("local_presets"))
        assertFalse("readings must not be nested", values.has("readings"))
        assertEquals(listOf("First"), Presets.read(p).map { it.name })
    }

    @Test
    fun applyRestoresPresetFieldsOnlyAndLeavesUnrelatedPrefsAndLibraryAlone() {
        val p = basePrefs()
        assertTrue(Presets.save(p, "Snap"))
        val presetsRaw = p.getString("local_presets", null)
        val preset = Presets.read(p).single()

        p.map["cols"] = 9
        p.map["visual.theme"] = 2
        p.map["visual.labels"] = true
        p.map["tiles"] = "[]"
        p.map["font"] = 0
        p.map["unknown.pref"] = "keep me"

        assertTrue(Presets.apply(p, preset))
        assertEquals(5, p.getInt("cols", -1))
        assertEquals(6, p.getInt("rows", -1))
        assertEquals(1, p.getInt("visual.theme", -1))
        assertEquals(false, p.getBoolean("visual.labels", true))
        assertEquals(JSONArray().put(Tile("clock", 4, 4, 0, 0).json()).toString(), p.getString("tiles", null))
        // Keys outside the five preset groups are never touched by apply().
        assertEquals(0, p.getInt("font", -1))
        assertEquals("keep me", p.getString("unknown.pref", null))
        assertEquals(presetsRaw, p.getString("local_presets", null))
        // The original JSON object is not mutated by decodeFields / apply.
        assertEquals(5, preset.values.getInt("cols"))
    }

    @Test
    fun deleteRemovesOnlyTheRequestedIndexAndRejectsInvalidIndexes() {
        val p = basePrefs()
        assertTrue(Presets.save(p, "A"))
        assertTrue(Presets.save(p, "B"))
        assertTrue(Presets.save(p, "C"))
        assertTrue(Presets.delete(p, 1))
        assertEquals(listOf("A", "C"), Presets.read(p).map { it.name })
        assertEquals(2, JSONArray(p.getString("local_presets", "[]")).length())
        assertFalse(Presets.delete(p, 5))
        assertFalse(Presets.delete(p, -1))
        assertEquals(listOf("A", "C"), Presets.read(p).map { it.name })
    }

    @Test
    fun savesRespectThe60CharacterCapLimitAndEmptyNameRule() {
        val p = basePrefs()
        assertFalse(Presets.save(p, "   "))
        assertTrue(Presets.save(p, "  " + "n".repeat(80) + "  "))
        val only = Presets.read(p).single()
        assertEquals(60, only.name.length)
        assertEquals("n".repeat(60), only.name)

        val q = TestMemoryPrefs()
        repeat(Backup.PRESET_LIMIT) { i -> assertTrue("save #$i", Presets.save(q, "P$i")) }
        assertFalse("31st preset must fail", Presets.save(q, "overflow"))
        assertEquals(Backup.PRESET_LIMIT, Presets.read(q).size)
        assertEquals("P0", Presets.read(q).first().name)
        assertEquals("P29", Presets.read(q).last().name)
    }

    @Test
    fun malformedLibraryEntriesAreSkippedWithoutLosingValidPresets() {
        val p = TestMemoryPrefs()
        p.map["local_presets"] = JSONArray()
            .put(JSONObject().put("name", "ok").put("time", 1L).put("values", JSONObject().put("cols", 5)))
            .put(JSONObject().put("name", "").put("values", JSONObject()))
            .put(JSONObject().put("name", "bad").put("values", JSONObject().put("cols", "oops")))
            .put("not-an-object")
            .toString()
        val list = Presets.read(p)
        assertEquals(listOf("ok"), list.map { it.name })
        assertFalse(Presets.delete(p, 4))
        assertEquals(1, Presets.read(p).size)

        p.map["local_presets"] = "not json"
        assertTrue(Presets.read(p).isEmpty())
        assertFalse(Presets.delete(p, 0))
    }

    @Test
    fun invalidPresetValuesFailApplyWithoutChangingPrefs() {
        val p = basePrefs()
        val before = LinkedHashMap(p.map)
        val bad = Presets.Preset("bad", 0L, JSONObject().put("cols", "oops"))
        assertFalse(Presets.apply(p, bad))
        assertEquals(before, p.map)

        val unknown = Presets.Preset("unknown", 0L, JSONObject().put("not.a.key", 1))
        assertFalse("unknown fields are not portable", Presets.apply(p, unknown))
        assertEquals(before, p.map)
    }

    @Test
    fun savedSnapshotFallsBackToCatalogueDefaultsForFreshPrefs() {
        // Fresh prefs: snapshot fills catalogue defaults so a preset always has a full set.
        val p = TestMemoryPrefs()
        assertTrue(Presets.save(p, "Defaults"))
        val values = JSONArray(p.getString("local_presets", "[]")).getJSONObject(0).getJSONObject("values")
        assertEquals(3, values.getInt("cols"))
        assertEquals(4, values.getInt("rows"))
        assertEquals(0, values.getInt("top"))
        // Restore the saved defaults after changing them.
        val preset = Presets.read(p).single()
        p.map["cols"] = 42
        p.map["rows"] = 42
        assertTrue(Presets.apply(p, preset))
        assertEquals(3, p.getInt("cols", -1))
        assertEquals(4, p.getInt("rows", -1))
    }

    // ------------------------------------------------------------------ name rules / keypad entry

    @Test
    fun nameRulesTrimCapAndReportEmptyNames() {
        assertEquals("abc", PresetNameRules.clean("  abc  "))
        assertEquals("", PresetNameRules.clean("   "))
        assertEquals(PresetNameRules.MAX_LENGTH, PresetNameRules.clean("x".repeat(999)).length)
        assertEquals(60, PresetNameRules.MAX_LENGTH)
        assertEquals(PresetNameIssue.EMPTY, PresetNameRules.issue("   "))
        assertNull(PresetNameRules.issue("abc"))
    }

    @Test
    fun keypadNameEntryDefaultsAndSubmitsTheTrimmedName() {
        val entry = PresetNameEntry("  Preset 2  ")
        assertEquals("Preset 2", entry.preview().removeSuffix("▌"))
        assertEquals("abc", entry.modeLabel)
        assertEquals("Preset 2", entry.submit())
        assertEquals(8, entry.length)
        assertEquals(8, entry.cursor)

        val empty = PresetNameEntry("   ")
        assertEquals("", empty.submit())
        assertEquals(PresetNameIssue.EMPTY, PresetNameRules.issue(empty.submit()))
    }

    @Test
    fun digitKeysUsePhoneKeypadGroupsAndACaretCommit() {
        val entry = PresetNameEntry("")
        assertTrue(entry.digit(7))          // pending 'p'
        assertEquals('p', entry.pending)
        assertTrue(entry.preview().contains("[p]"))
        assertTrue(entry.cursorRight())      // commits 'p' and advances
        assertEquals(null, entry.pending)
        assertEquals("p▌", entry.preview())
        assertTrue(entry.digit(2))           // a
        assertTrue(entry.digit(2))           // b
        assertTrue(entry.digit(2))           // c
        assertEquals('c', entry.pending)
        assertEquals("pc", entry.submit())
    }

    @Test
    fun modeCycleAndDirectDigitInsertionWorkLikeTheWeatherTextControl() {
        val upper = PresetNameEntry("")
        assertTrue(upper.cycleMode()) // abc -> ABC
        assertEquals("ABC", upper.modeLabel)
        assertTrue(upper.digit(2)) // A
        assertTrue(upper.digit(2)) // B
        assertEquals("B", upper.submit())

        val digits = PresetNameEntry("")
        digits.cycleMode(); digits.cycleMode() // abc -> ABC -> 123
        assertEquals("123", digits.modeLabel)
        digits.digit(4); digits.digit(2)
        assertEquals("42", digits.submit())
    }

    @Test
    fun deleteClearAndCaretMovementStayInsideTheBuffer() {
        val entry = PresetNameEntry("abc")
        assertTrue(entry.cursorLeft())
        assertEquals(2, entry.cursor)
        assertTrue(entry.cursorRight())
        assertEquals(3, entry.cursor)
        assertFalse(entry.cursorRight())
        assertTrue(entry.delete())
        assertEquals("ab", entry.preview().removeSuffix("▌"))
        assertTrue(entry.clear())
        assertTrue(entry.preview().startsWith("▌"))
        assertFalse(entry.delete())
        assertEquals("", entry.submit())

        // Pending candidates are cleared without removing committed text.
        val pending = PresetNameEntry("hi")
        assertTrue(pending.digit(9))
        assertEquals('w', pending.pending)
        assertTrue(pending.delete())
        assertNull(pending.pending)
        assertEquals("hi", pending.submit())
        assertTrue(pending.digit(9))
        assertTrue(pending.clear())
        assertEquals("", pending.submit())
    }

    @Test
    fun nameEntryNeverExceedsTheStoredCap() {
        val entry = PresetNameEntry("a".repeat(59))
        assertTrue(entry.digit(2))
        assertTrue(entry.cursorRight()) // commits the 60th character
        assertEquals(60, entry.submit().length)
        assertFalse(entry.digit(2))
        assertFalse(entry.step(1))
        assertEquals(60, entry.submit().length)
    }

    // ------------------------------------------------------------------ focus-row arithmetic

    @Test
    fun presetNavigationRowsWrapAndRecoverAfterDeleteOrSave() {
        assertEquals(1, PresetNavModel.rowCount(0))
        assertEquals(4, PresetNavModel.rowCount(3))
        assertEquals(0, PresetNavModel.ROW_SAVE)
        assertEquals(1, PresetNavModel.presetRow(0))
        assertEquals(3, PresetNavModel.presetRow(2))
        assertEquals(3, PresetNavModel.wrap(0, -1, 4))
        assertEquals(0, PresetNavModel.wrap(3, 1, 4))
        assertEquals(0, PresetNavModel.wrap(0, 2, 2))

        // Deleting a middle preset focuses the next survivor; deleting the last focuses the
        // new last; deleting the only preset falls back to the save row.
        assertEquals(2, PresetNavModel.rowAfterDelete(1, 3))
        assertEquals(2, PresetNavModel.rowAfterDelete(2, 2))
        assertEquals(0, PresetNavModel.rowAfterDelete(0, 0))
        assertEquals(0, PresetNavModel.rowAfterDelete(9, 0))
        // A fresh preset is appended at the end.
        assertEquals(3, PresetNavModel.rowAfterSave(3))
        assertEquals(1, PresetNavModel.rowAfterSave(1))
    }
}
