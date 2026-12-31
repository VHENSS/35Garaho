package zes.grh.ui.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SettingsHistoryTest {
    @Test fun repeatingEditsNeverSerializePreviousHistoryOrPresets() {
        var raw = "[]"
        repeat(150) { n ->
            raw=requireNotNull(SettingsHistory.append(raw,mapOf(
                "motion.open" to n%5,
                "motion.openEnabled" to (n%2==0),
                "local_presets" to "private snapshots",
                SettingsHistory.KEY to raw
            )))
            assertTrue(raw.length < 1024)
            assertFalse(raw.contains(SettingsHistory.KEY))
            assertFalse(raw.contains("local_presets"))
        }
        assertEquals(5,JSONArray(raw).length())
        assertEquals(4,JSONArray(raw).getJSONObject(0).getJSONObject("prefs").getInt("motion.open"))
    }

    @Test fun nestedLegacyAndMalformedHistoryAreContained() {
        val old = JSONObject().put("rows",8).put(SettingsHistory.KEY,"nested")
        val legacy = JSONArray().put(JSONObject().put("prefs",old)).toString()
        val next=requireNotNull(SettingsHistory.append(legacy,mapOf("rows" to 9)))
        assertFalse(next.contains("nested"))
        assertEquals(8,JSONArray(next).getJSONObject(1).getJSONObject("prefs").getInt("rows"))
        for (raw in listOf("invalid","[null]","A".repeat(600000))) {
            assertEquals(1,JSONArray(SettingsHistory.append(raw,mapOf("rows" to 10))).length())
        }
        assertNull(SettingsHistory.append("[]", mapOf("tiles" to "L".repeat(200000))))
    }
}
