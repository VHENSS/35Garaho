package zes.grh.garaho

import zes.grh.core.anim.MotionSpec
import zes.grh.core.grid.GarahoGrid
import zes.grh.core.grid.Span
import zes.grh.core.grid.Tile

/**
 * Tablet-to-Garaho Backup Migration Engine.
 *
 * Detects and automatically converts ZESLauncher tablet backups when restoring into 35Garaho:
 *  1. Horizontal Paged / Horizontal Continuous / 2D Infinite canvas -> Single-page Vertical Continuous Grid.
 *  2. Oversized tiles exceeding target column count -> adapted via GarahoGrid.mapSizeForColumns & placed without overlap.
 *  3. Removed Icon-Color drawer sort (mode == 2) -> Reading sort (mode == 0).
 *  4. Removed Custom Bezier curve -> closest preset via MotionSpec.closestPreset(x1, y1, x2, y2).
 *  5. Removed MET Norway weather source (2) -> Open-Meteo (0).
 *  6. Auto-reflow / auto-compact permanently disabled (compact = false).
 *  7. Preserves all compatible data (icons, fonts, weather, clock, calendar, alarm, wallpapers) and produces
 *     a human-readable Conversion Preview list so the user can inspect changes before committing.
 */
object BackupMigration {

    data class ConversionReport(
        val migratedPrefs: MutableMap<String, Any>,
        val migratedTiles: List<Span>?,
        val notes: List<String>
    ) {
        val hadConversions: Boolean get() = notes.isNotEmpty()
    }

    /**
     * Pure-JVM testable migration entry point.
     * Takes decoded preference key/value map + optional parsed tile spans from backup,
     * returns a clean Garaho-compatible map, adapted vertical tile list, and readable conversion summary.
     */
    fun migrate(
        rawPrefs: Map<String, Any>,
        rawTiles: List<Span>? = null,
        targetColsOverride: Int? = null
    ): ConversionReport {
        val out = LinkedHashMap<String, Any>(rawPrefs)
        val notes = ArrayList<String>()

        // 1. Force vertical single-page continuous scroll; strip tablet horizontal/infinite modes
        val wasPaged = (out["paged"] as? Boolean) == true
        val wasInfinite = (out["board.infinite"] as? Boolean) == true
        val oldCols = (out["cols"] as? Int) ?: 3
        val targetCols = (targetColsOverride ?: if (oldCols > 4) 3 else oldCols).coerceIn(1, 8)
        val oldRows = (out["rows"] as? Int) ?: 4
        val targetRows = if (oldCols > 4 && targetColsOverride == null) 4 else oldRows.coerceIn(1, 8)

        if (wasPaged || wasInfinite || out["vertical"] == false) {
            notes.add("Converted tablet horizontal/infinite layout -> vertical continuous scrolling grid.")
        }
        out["paged"] = false
        out["board.infinite"] = false
        out["vertical"] = true

        if (oldCols != targetCols || oldRows != targetRows) {
            notes.add("Adapted tablet grid ${oldCols}×${oldRows} -> portrait Garaho grid ${targetCols}×${targetRows}.")
        }
        out["cols"] = targetCols
        out["rows"] = targetRows

        // 2. Permanently disable auto-reflow / auto-compact
        if ((out["compact"] as? Boolean) == true || (out["autoReflow"] as? Boolean) == true) {
            notes.add("Disabled tablet auto-reflow/auto-compact to keep manual tile positions intact.")
        }
        out["compact"] = false
        out.remove("autoReflow")

        // 3. Removed Icon-Color Categorization (drawer.mode == 2 / garaho.drawer.sort == 2) -> Reading Sort (0)
        val oldDrawerMode = (out["drawer.mode"] as? Int) ?: (out["drawer.sort"] as? Int)
        if (oldDrawerMode == 2) {
            out["drawer.mode"] = 0
            out["drawer.sort"] = 0
            out["garaho.drawer.sort"] = 0
            notes.add("Converted removed Icon-Color categorization -> multilingual Reading Sort.")
        }

        // 4. Removed Custom Bezier curve -> closest keypad easing preset
        val openPreset = out["motion.open.preset"] as? Int
        if (openPreset != null && openPreset >= MotionSpec.presets.size) {
            val p0 = ((out["motion.open.x1"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 200
            val p1 = ((out["motion.open.y1"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 800
            val p2 = ((out["motion.open.x2"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 250
            val p3 = ((out["motion.open.y2"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 1000
            val mapped = MotionSpec.closestPreset(p0, p1, p2, p3)
            out["motion.open.preset"] = mapped
            notes.add("Mapped custom Open Bezier curve -> closest easing preset #$mapped.")
        }
        val closePreset = out["motion.close.preset"] as? Int
        if (closePreset != null && closePreset >= MotionSpec.presets.size) {
            val p0 = ((out["motion.close.x1"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 200
            val p1 = ((out["motion.close.y1"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 800
            val p2 = ((out["motion.close.x2"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 250
            val p3 = ((out["motion.close.y2"] as? Number)?.toFloat()?.times(1000f)?.toInt()) ?: 1000
            val mapped = MotionSpec.closestPreset(p0, p1, p2, p3)
            out["motion.close.preset"] = mapped
            notes.add("Mapped custom Close Bezier curve -> closest easing preset #$mapped.")
        }

        // 5. Removed MET Norway weather source (2) -> Open-Meteo (0)
        val wxSrc = out["weather.source"] as? Int
        if (wxSrc == 2) {
            out["weather.source"] = 0
            notes.add("Replaced removed MET weather source -> Open-Meteo.")
        }

        // 6. Convert tiles from multi-page / negative-row / oversized spans into vertical collision-free grid
        val convertedTiles = if (rawTiles != null) {
            var resizedCount = 0
            var repositionedCount = 0
            // Sort by original page/column band then row then x to preserve relative reading order
            val oldPageW = oldCols.coerceAtLeast(1)
            val ordered = rawTiles.sortedWith(
                compareBy<Span>({ if (it.x >= 0) it.x / oldPageW else 0 }, { it.y }, { it.x })
            )
            val placed = ArrayList<Span>(ordered.size)
            for (s in ordered) {
                val (nw, nh) = if (s.w > targetCols) {
                    GarahoGrid.mapSizeForColumns(s.tile, targetCols)
                } else {
                    s.w.coerceAtMost(targetCols) to s.h
                }
                if (nw != s.w || nh != s.h) resizedCount++
                val desiredX = (if (s.x >= 0) s.x % oldPageW else 0).coerceIn(0, (targetCols - nw).coerceAtLeast(0))
                val desiredY = s.y.coerceAtLeast(0)
                val target = findVerticalSlot(placed, targetCols, desiredX, desiredY, nw, nh)
                if (target.first != s.x || target.second != s.y) repositionedCount++
                placed.add(Span(s.tile, nw, nh, target.first, target.second))
            }
            if (resizedCount > 0) notes.add("Adapted $resizedCount oversized tile(s) to fit $targetCols-column portrait grid.")
            if (repositionedCount > 0) notes.add("Reflowed $repositionedCount multi-page/off-grid tile(s) into vertical flow.")
            placed
        } else null

        return ConversionReport(out, convertedTiles, notes)
    }

    private fun findVerticalSlot(
        placed: List<Span>,
        cols: Int,
        startX: Int,
        startY: Int,
        w: Int,
        h: Int
    ): Pair<Int, Int> {
        fun free(cx: Int, cy: Int): Boolean {
            if (cx < 0 || cy < 0 || cx + w > cols) return false
            for (o in placed) {
                if (cx < o.x + o.w && cx + w > o.x && cy < o.y + o.h && cy + h > o.y) return false
            }
            return true
        }
        if (free(startX, startY)) return startX to startY
        var y = startY
        while (y < 20000) {
            for (x in 0..(cols - w).coerceAtLeast(0)) {
                if (free(x, y)) return x to y
            }
            y++
        }
        return 0 to (placed.maxOfOrNull { it.y + it.h } ?: 0)
    }
}
