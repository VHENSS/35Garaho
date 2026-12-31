package zes.grh.ui.launcher

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import zes.grh.core.grid.Layout
import zes.grh.core.grid.Tile
import zes.grh.ui.settings.Reset

class SpaceBackupTest {
    private val defaults = mapOf(
        "board.infinite" to false, "board.customHome" to false,
        "board.homeX" to 0, "board.homeY" to 0
    )

    @Test fun everySpaceSettingCanBeSelectedAndResetIndependentlyOfGestures() {
        for ((key, value) in defaults) {
            assertEquals(value, BackupCatalog.defaultValue(key))
            val leaf = BackupCatalog.leaves.values.single { key in it.keys }
            assertEquals(setOf(key), BackupCatalog.desktopFields(setOf(leaf.id)))
            assertEquals(mapOf(key to value), Backup.decodeFields(JSONObject().put(key, value)))
            for (group in listOf(Reset.Group.GRID, Reset.Group.LAYOUT, Reset.Group.ALL)) {
                assertTrue(Reset.matches(group, key))
            }
            assertFalse(Reset.matches(Reset.Group.GESTURE, key))
        }
    }

    @Test fun spaceAndRegularTileCoordinatesSurviveTheSameBackup() {
        val tile = Tile("clock", 4, 2, 3, 1, -1, -64)
        val values = mapOf(
            "board.infinite" to true, "board.customHome" to true,
            "board.homeX" to -4, "board.homeY" to -64, "paged" to true,
            "gesture.swipeDrawer" to true, "gesture.swipeSettings" to false,
            "tiles" to JSONArray().put(tile.json()).toString()
        )
        val restored = Backup.decode(Backup.encode(values))
        assertEquals(listOf(tile), Tile.parse(JSONArray(restored["tiles"] as String)))
        assertEquals(values - "tiles", restored - "tiles")
        val old = tile.json().apply { remove("spaceX"); remove("spaceY") }
        val legacy = Backup.decodeFields(JSONObject().put("tiles", JSONArray().put(old)))
        assertNull(Tile.parse(JSONArray(legacy.getValue("tiles") as String)).single().spaceX)
        assertFalse("board.infinite" in legacy)
    }

    @Test fun rejectInvalidHomeCoordinatesAndPartialTilePositions() {
        val limit = Layout.MAX_SPACE_CELL
        for (axis in listOf("board.homeX", "board.homeY")) {
            for (edge in listOf(-limit, limit)) {
                assertEquals(edge, Backup.decodeFields(JSONObject().put(axis, edge))[axis])
            }
            for (bad in listOf(-limit - 1, limit + 1, 1.25, "0", false)) {
                assertTrue(runCatching { Backup.decodeFields(JSONObject().put(axis, bad)) }.isFailure)
            }
        }
        val tile = Tile("clock", 2, 2, 0, 0).json().put("spaceY", 0)
        val partial = JSONObject().put("tiles", JSONArray().put(tile))
        assertTrue(runCatching { Backup.decodeFields(partial) }.isFailure)
    }
}
