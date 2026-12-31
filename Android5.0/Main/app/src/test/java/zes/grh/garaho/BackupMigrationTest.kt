package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.anim.MotionSpec
import zes.grh.core.grid.Span
import zes.grh.core.grid.Tile

class BackupMigrationTest {

    @Test
    fun migratesTabletHorizontalInfiniteAndOversizedTilesToVerticalGaraho() {
        val raw = mapOf<String, Any>(
            "paged" to true,
            "board.infinite" to true,
            "cols" to 12,
            "rows" to 8,
            "compact" to true,
            "drawer.mode" to 2, // removed Icon-Color categorization
            "motion.open.preset" to 9, // removed custom Bezier slot
            "motion.open.x1" to 0.20f,
            "motion.open.y1" to 0.80f,
            "motion.open.x2" to 0.25f,
            "motion.open.y2" to 1.00f,
            "weather.source" to 2 // removed MET Norway
        )
        val tiles = listOf(
            Span(Tile("clock", 4, 2), 4, 2, 0, 0),
            Span(Tile("weather", 4, 4), 4, 4, 4, 0),
            Span(Tile("com.a/.A", 2, 1), 2, 1, 12, 0) // page 2 on tablet!
        )

        val report = BackupMigration.migrate(raw, tiles)
        assertTrue(report.hadConversions)
        assertEquals(false, report.migratedPrefs["paged"])
        assertEquals(false, report.migratedPrefs["board.infinite"])
        assertEquals(true, report.migratedPrefs["vertical"])
        assertEquals(3, report.migratedPrefs["cols"])
        assertEquals(4, report.migratedPrefs["rows"])
        assertEquals(false, report.migratedPrefs["compact"])
        assertEquals(0, report.migratedPrefs["drawer.mode"])
        assertEquals(0, report.migratedPrefs["weather.source"])
        val mappedPreset = report.migratedPrefs["motion.open.preset"] as Int
        assertTrue(mappedPreset in MotionSpec.presets.indices)

        val migrated = requireNotNull(report.migratedTiles)
        assertEquals(3, migrated.size)
        // All tiles must fit cleanly within 3 columns and have ZERO overlaps!
        for (i in migrated.indices) {
            val a = migrated[i]
            assertTrue("x=${a.x} w=${a.w} exceeds 3 cols", a.x >= 0 && a.x + a.w <= 3)
            assertTrue("y=${a.y} must be >= 0", a.y >= 0)
            for (j in i + 1 until migrated.size) {
                val b = migrated[j]
                val overlap = a.x < b.x + b.w && a.x + a.w > b.x && a.y < b.y + b.h && a.y + a.h > b.y
                assertFalse("Tiles $a and $b overlapped after migration", overlap)
            }
        }
    }

    @Test
    fun leavesCleanGarahoBackupUnchanged() {
        val raw = mapOf<String, Any>(
            "paged" to false,
            "board.infinite" to false,
            "vertical" to true,
            "cols" to 3,
            "rows" to 4,
            "compact" to false,
            "weather.source" to 0
        )
        val report = BackupMigration.migrate(raw)
        assertFalse(report.hadConversions)
    }
}
