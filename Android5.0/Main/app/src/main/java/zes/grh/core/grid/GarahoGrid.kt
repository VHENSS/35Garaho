package zes.grh.core.grid

import android.content.SharedPreferences
import zes.grh.ui.launcher.App
import kotlin.math.max
import kotlin.math.min

/** Placement rules during keypad Fast Tile Move. */
enum class MovePlacementMode(val id: Int) {
    SWAP(0),
    DISPLACE(1),
    EMPTY_ONLY(2);

    companion object {
        fun fromId(id: Int): MovePlacementMode = values().firstOrNull { it.id == id } ?: DISPLACE
    }
}

/** First-launch and one-tap Garaho portrait home layout presets. */
enum class HomeLayoutPreset(val id: Int) {
    CLOCK_FIRST(0),         // Fresh default 3x4: 3x2 Clock, 3x1 Weather, 3x1 Music (only these three)
    APP_FIRST(1),           // Top compact 3x1 Clock + 9 1x1 app slots
    INFO_FIRST(2),          // Clock + Calendar + Weather + Music + Alarm info dashboard
    MINIMAL_TRANSPARENT(3); // Transparent bg preset with Clock + Calendar + Weather + key apps

    companion object {
        fun fromId(id: Int): HomeLayoutPreset = values().firstOrNull { it.id == id } ?: CLOCK_FIRST
    }
}

/**
 * Portrait vertical-grid geometry, odd/even column size mapping, default 3x4 layout builder,
 * and single-page vertical continuous layout engine (fixed cols 1..8, unlimited rows y >= 0).
 */
object GarahoGrid {
    const val DEFAULT_COLS = 3
    const val DEFAULT_ROWS = 4
    const val MIN_GRID = 1
    const val MAX_GRID = 8

    /** Standard Garaho grid presets: 3x3, 3x4 (default), 4x5, 4x6. */
    val GRID_PRESETS: List<Pair<Int, Int>> = listOf(
        3 to 3,
        3 to 4,
        4 to 5,
        4 to 6
    )

    fun isWidgetTile(id: String): Boolean =
        id in setOf("clock", "calendar", "alarm", "weather", "music", "controls") || id.startsWith("widget/")

    fun isBuiltInShortcutTile(id: String): Boolean =
        id in setOf("drawer", "settings", "control_center")

    /**
     * Authoritative default grid span `(w, h)` when pinning any item onto the Home Screen.
     * - Regular apps pinned from the App Drawer ALWAYS default strictly to `1×1`.
     * - Built-in widgets use clean portrait spans adapted to [cols].
     */
    fun defaultPinSize(id: String, cols: Int = DEFAULT_COLS): Pair<Int, Int> {
        val c = cols.coerceIn(MIN_GRID, MAX_GRID)
        return when (id) {
            "clock" -> min(3, c) to 2
            "calendar" -> min(3, c) to 2
            "weather" -> 1 to 1
            "music" -> min(2, c) to 1
            "alarm", "controls" -> min(2, c) to 1
            else -> 1 to 1
        }
    }

    /**
     * Odd-column vs even-column size mapping.
     * Returns all legal candidate sizes (w to h) that fit [cols], ordered from smallest to largest.
     */
    fun legalSizesFor(tile: Tile, cols: Int): List<Pair<Int, Int>> {
        val c = cols.coerceIn(MIN_GRID, MAX_GRID)
        val raw = if (isBuiltInShortcutTile(tile.id)) {
            listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2)
        } else if (isWidgetTile(tile.id)) {
            if (c % 2 == 1) {
                // Odd columns (1, 3, 5, 7)
                listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 1, 1 to 3, 3 to 2, 2 to 3, 3 to 3)
            } else {
                // Even columns (2, 4, 6, 8)
                listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 4 to 1, 1 to 4, 3 to 3, 4 to 2, 2 to 4, 4 to 4)
            }
        } else {
            // App tiles default to 1x1 and support any valid shape fitting cols
            listOf(1 to 1, 2 to 1, 1 to 2, 2 to 2, 3 to 1, 1 to 3, 3 to 2, 2 to 3, 3 to 3, 4 to 1, 1 to 4, 4 to 2, 2 to 4)
        }
        return raw.filter { it.first <= c }.ifEmpty { listOf(1 to 1) }
    }

    /**
     * Maps a logical or tablet-imported (w, h) into the exact Garaho size for [cols] (odd vs even).
     */
    fun mapSizeForColumns(tile: Tile, cols: Int): Pair<Int, Int> {
        val c = cols.coerceIn(MIN_GRID, MAX_GRID)
        val w = tile.w
        val h = tile.h
        val odd = (c % 2 == 1)

        if (isBuiltInShortcutTile(tile.id)) {
            return min(w, min(2, c)).coerceAtLeast(1) to min(h, 2).coerceAtLeast(1)
        }

        if (!isWidgetTile(tile.id)) {
            // App tile mapping: 2x2->1x1, 2x1->2x1, 1x2->1x2, 1x1->1x1, 4x2->2x1, 2x4->1x2, 4x4->2x2
            val mapped = when (w to h) {
                2 to 2 -> 1 to 1
                2 to 1 -> 2 to 1
                1 to 2 -> 1 to 2
                1 to 1 -> 1 to 1
                4 to 2 -> 2 to 1
                2 to 4 -> 1 to 2
                4 to 4 -> 2 to 2
                8 to 8 -> 2 to 2
                else -> min(w, c).coerceAtLeast(1) to h.coerceIn(1, 4)
            }
            return min(mapped.first, c).coerceAtLeast(1) to mapped.second.coerceAtLeast(1)
        }

        // Widget mapping (odd vs even columns)
        val mapped = if (odd) {
            when (w to h) {
                4 to 4 -> if (c >= 3) 3 to 3 else 2 to 2
                4 to 2 -> if (c >= 3) 3 to 2 else 2 to 1
                2 to 4 -> if (c >= 2) 2 to 3 else 1 to 3
                2 to 2 -> if (c >= 2) 2 to 2 else 1 to 1
                else -> min(w, c).coerceAtLeast(1) to h.coerceIn(1, 3)
            }
        } else {
            when (w to h) {
                4 to 4 -> if (c >= 4) 3 to 3 else 2 to 2
                4 to 2 -> if (c >= 4) 4 to 2 else 2 to 1
                2 to 4 -> if (c >= 2) 2 to 4 else 1 to 2
                2 to 2 -> if (c >= 2) 2 to 2 else 1 to 1
                else -> min(w, c).coerceAtLeast(1) to h.coerceIn(1, 4)
            }
        }
        return min(mapped.first, c).coerceAtLeast(1) to mapped.second.coerceAtLeast(1)
    }

    /**
     * Builds the fresh-install default 3x4 portrait layout ([HomeLayoutPreset.CLOCK_FIRST]):
     * - Rows 0-1: 3x2 Clock at (0,0)
     * - Row 2: 3x1 Weather at (0,2)
     * - Row 3: 3x1 Music at (0,3)
     *
     * These three tiles fill the 3x4 grid exactly. No app shortcuts (phone/camera) and no
     * calendar/control_center tiles are added to the fresh default; the other presets
     * ([APP_FIRST], [INFO_FIRST], [MINIMAL_TRANSPARENT]) keep their own richer layouts.
     */
    fun buildDefaultLayout(
        installed: List<App>,
        preset: HomeLayoutPreset = HomeLayoutPreset.CLOCK_FIRST
    ): MutableList<Tile> = buildDefaultLayoutByIds(installed.map { it.id }, preset)

    fun buildDefaultLayoutByIds(
        installedIds: List<String>,
        preset: HomeLayoutPreset = HomeLayoutPreset.CLOCK_FIRST
    ): MutableList<Tile> {
        val phoneId = findSystemAppId(installedIds, listOf("dialer", "telecom", "phone", "contacts"))
        val cameraId = findSystemAppId(installedIds, listOf("camera", "cam"))
        val mailId = findSystemAppId(installedIds, listOf("mail", "mms", "messaging", "sms"))
        val browserId = findSystemAppId(installedIds, listOf("browser", "chrome", "webview"))

        return when (preset) {
            HomeLayoutPreset.CLOCK_FIRST -> {
                val list = mutableListOf(
                    Tile("clock", 3, 2, 0, 0),
                    Tile("weather", 1, 1, 0, 2),
                    Tile("music", 2, 1, 1, 2)
                )
                val calId = findSystemAppId(installedIds, listOf("calendar"))
                val alarmId = findSystemAppId(installedIds, listOf("deskclock", "clock", "alarm"))
                val row3 = listOfNotNull(mailId ?: phoneId, calId, alarmId ?: cameraId).distinct().take(3)
                row3.forEachIndexed { idx, appId ->
                    list.add(Tile(appId, 1, 1, idx, 3))
                }
                list
            }
            HomeLayoutPreset.MINIMAL_TRANSPARENT -> {
                val list = mutableListOf(
                    Tile("clock", 2, 2, 0, 0),
                    Tile("calendar", 1, 1, 2, 0),
                    Tile("weather", 1, 1, 2, 1),
                    Tile("music", 3, 1, 0, 2)
                )
                if (phoneId != null) list.add(Tile(phoneId, 1, 1, 0, 3))
                list.add(Tile("control_center", 1, 1, 1, 3))
                if (cameraId != null) list.add(Tile(cameraId, 1, 1, 2, 3))
                list
            }
            HomeLayoutPreset.APP_FIRST -> {
                val list = mutableListOf(Tile("clock", 3, 1, 0, 0))
                val picked = mutableListOf<String>()
                for (id in listOfNotNull(phoneId, mailId, browserId, cameraId)) {
                    if (id !in picked) picked.add(id)
                }
                picked.add("control_center")
                for (id in installedIds) {
                    if (picked.size >= 9) break
                    if (id !in picked) picked.add(id)
                }
                for (i in picked.indices) {
                    list.add(Tile(picked[i], 1, 1, i % 3, 1 + i / 3))
                }
                list
            }
            HomeLayoutPreset.INFO_FIRST -> {
                mutableListOf(
                    Tile("clock", 2, 2, 0, 0),
                    Tile("alarm", 1, 1, 2, 0),
                    Tile("calendar", 1, 1, 2, 1),
                    Tile("weather", 3, 1, 0, 2),
                    Tile("music", 2, 1, 0, 3),
                    Tile("control_center", 1, 1, 2, 3)
                )
            }
        }
    }

    private fun findSystemAppId(ids: List<String>, keywords: List<String>): String? {
        for (kw in keywords) {
            val hit = ids.firstOrNull { kw in it.lowercase() }
            if (hit != null) return hit
        }
        return null
    }

    /**
     * Dynamically clamps margins & spacing on compact Garaho screens (240x320 .. 720x1280)
     * so tiles NEVER collapse to invisible or unusable dimensions.
     */
    data class ClampedMetrics(
        val marginLeft: Int,
        val marginTop: Int,
        val marginRight: Int,
        val marginBottom: Int,
        val gapX: Int,
        val gapY: Int,
        val cellW: Float,
        val cellH: Float
    )

    fun computeMetrics(
        usableWidthPx: Int,
        usableHeightPx: Int,
        cols: Int,
        rows: Int,
        rawML: Int,
        rawMT: Int,
        rawMR: Int,
        rawMB: Int,
        rawGapX: Int,
        rawGapY: Int,
        stretch: Boolean,
        density: Float
    ): ClampedMetrics {
        val c = cols.coerceIn(MIN_GRID, MAX_GRID)
        val r = rows.coerceIn(MIN_GRID, MAX_GRID)
        val minCellPx = max(24f, 32f * density)

        val maxHorizPad = max(0, (usableWidthPx - (minCellPx * c).toInt()))
        var ml = rawML.coerceAtLeast(0)
        var mr = rawMR.coerceAtLeast(0)
        if (ml + mr > maxHorizPad * 2 / 3) {
            val budget = maxHorizPad * 2 / 3
            val sum = max(1, ml + mr)
            ml = ml * budget / sum
            mr = mr * budget / sum
        }
        val availW = max(1, usableWidthPx - ml - mr)
        val gx = if (c > 1) min(rawGapX.coerceAtLeast(0), max(0, (availW - (minCellPx * c).toInt()) / (c - 1))) else 0

        val maxVertPad = max(0, (usableHeightPx - (minCellPx * r).toInt()))
        var mt = rawMT.coerceAtLeast(0)
        var mb = rawMB.coerceAtLeast(0)
        if (mt + mb > maxVertPad * 2 / 3) {
            val budget = maxVertPad * 2 / 3
            val sum = max(1, mt + mb)
            mt = mt * budget / sum
            mb = mb * budget / sum
        }
        val availH = max(1, usableHeightPx - mt - mb)
        val gy = if (r > 1) min(rawGapY.coerceAtLeast(0), max(0, (availH - (minCellPx * r).toInt()) / (r - 1))) else 0

        val cellW = max(1f, (availW - gx * (c - 1)).toFloat() / c)
        val rawCellH = max(1f, (availH - gy * (r - 1)).toFloat() / r)
        val cellH = if (stretch) rawCellH else min(cellW, rawCellH)

        return ClampedMetrics(ml, mt, mr, mb, gx, gy, cellW, cellH)
    }

    /**
     * True 1:1 square-flow grid (default mode):
     *  - `cellSize = (usableWidth - (cols - 1) * hGap) / cols`, floored by a compact minimum
     *    only when the screen can accommodate it;
     *  - both cell width and cell height are that same `cellSize`; rows flow downward in the
     *    single-page vertical scroller instead of being squashed/stretched to the viewport;
     *  - vertical spacing is never reduced to make rows fit the screen, so with
     *    `hGap == vGap` every 1x1, 2x2 and 3x3 tile is a mathematically exact square and
     *    2x1 / 1x2 tiles are exact 2:1 / 1:2 rectangles.
     * Pure-JVM, overflow-safe for tiny screens and all 1..8 column settings.
     */
    fun computeSquareMetrics(
        usableWidthPx: Int,
        usableHeightPx: Int,
        cols: Int,
        rawML: Int,
        rawMT: Int,
        rawMR: Int,
        rawMB: Int,
        rawGapX: Int,
        rawGapY: Int,
        density: Float
    ): ClampedMetrics {
        val c = cols.coerceIn(MIN_GRID, MAX_GRID)
        val minCellPx = max(16f, 20f * density)
        val maxHorizPad = max(0, usableWidthPx - (minCellPx * c).toInt())
        var ml = rawML.coerceAtLeast(0)
        var mr = rawMR.coerceAtLeast(0)
        if (ml + mr > maxHorizPad * 2 / 3) {
            val budget = maxHorizPad * 2 / 3
            val sum = max(1, ml + mr)
            ml = ml * budget / sum
            mr = mr * budget / sum
        }
        val availW = max(1, usableWidthPx - ml - mr)
        val gx = if (c > 1) min(rawGapX.coerceAtLeast(0), max(0, (availW - (minCellPx * c).toInt()) / (c - 1))) else 0
        // Vertical margins keep the viewport's safety budget but rows are not forced into it.
        var mt = rawMT.coerceAtLeast(0)
        var mb = rawMB.coerceAtLeast(0)
        val maxVertPad = max(0, usableHeightPx - minCellPx.toInt())
        if (mt + mb > maxVertPad * 2 / 3) {
            val budget = maxVertPad * 2 / 3
            val sum = max(1, mt + mb)
            mt = mt * budget / sum
            mb = mb * budget / sum
        }
        val gy = rawGapY.coerceIn(0, 96)
        // Square-grid cell size: max(minCellPx, width formula), clamped so extreme 8-column
        // layouts on compact screens stay inside the row width.
        val formula = max(1f, (availW - gx * (c - 1)).toFloat() / c)
        val floored = max(minCellPx, formula)
        // On an extreme 8-column compact screen the 20dp optical floor can be wider than
        // the row itself; prefer an exact width fit (still a square) over horizontal overflow.
        val cell = if (floored * c + gx * (c - 1) <= availW + 0.5f) floored else formula
        return ClampedMetrics(ml, mt, mr, mb, gx, gy, cell, cell)
    }

    /**
     * Horizontal counterpart of [computeSquareMetrics] for the "无限向右" Home flow:
     * exactly the configured [rows] (`homeRows`) fill the viewport height and become the
     * fixed cross-axis; columns are square and stream to the right without limit.
     *
     * Only the vertical axis drives the cell size, so switching axes never loses or
     * overlaps tiles. Horizontal gaps/margins reuse the same compact-screen clamping
     * budget as the square grid; vertical gaps stay within the available height.
     */
    fun computeHorizontalSquareMetrics(
        usableWidthPx: Int,
        usableHeightPx: Int,
        rows: Int,
        rawML: Int,
        rawMT: Int,
        rawMR: Int,
        rawMB: Int,
        rawGapX: Int,
        rawGapY: Int,
        density: Float
    ): ClampedMetrics {
        val r = rows.coerceIn(MIN_GRID, MAX_GRID)
        val minCellPx = max(16f, 20f * density)
        val maxHorizPad = max(0, usableWidthPx - minCellPx.toInt())
        var ml = rawML.coerceAtLeast(0)
        var mr = rawMR.coerceAtLeast(0)
        if (ml + mr > maxHorizPad * 2 / 3) {
            val budget = maxHorizPad * 2 / 3
            val sum = max(1, ml + mr)
            ml = ml * budget / sum
            mr = mr * budget / sum
        }
        val availW = max(1, usableWidthPx - ml - mr)
        val gx = rawGapX.coerceIn(0, 96)
        var mt = rawMT.coerceAtLeast(0)
        var mb = rawMB.coerceAtLeast(0)
        val maxVertPad = max(0, usableHeightPx - minCellPx.toInt())
        if (mt + mb > maxVertPad * 2 / 3) {
            val budget = maxVertPad * 2 / 3
            val sum = max(1, mt + mb)
            mt = mt * budget / sum
            mb = mb * budget / sum
        }
        val availH = max(1, usableHeightPx - mt - mb)
        val gy = if (r > 1) min(rawGapY.coerceAtLeast(0), max(0, (availH - minCellPx.toInt() * r) / (r - 1))) else 0
        val cell = max(1f, (availH - gy * (r - 1)).toFloat() / r)
        // The width budget never shrinks cells below the height-driven fit; columns simply
        // become wider than the screen and scroll horizontally.
        return ClampedMetrics(ml, mt, mr, mb, gx, gy, cell, cell)
    }

    /** Grid defaults are read natively from [zes.grh.garaho.FactoryDefaults] with zero runtime seeding. */
    fun ensureDefaults(prefs: SharedPreferences) {
        // Intentionally no-op: Board, Desktop, and SettingsModel read native code defaults directly.
    }
}

/**
 * Single-page vertical continuous layout engine (fixed horizontal [cols] 1..8,
 * unlimited vertical content rows y >= 0). Auto-reflow stays disabled: removing a tile
 * leaves every other tile in its exact row & column.
 */
class VerticalLayout(val cols: Int, val viewportRows: Int) {
    init {
        require(cols in GarahoGrid.MIN_GRID..GarahoGrid.MAX_GRID)
        require(viewportRows in GarahoGrid.MIN_GRID..GarahoGrid.MAX_GRID)
    }

    private val occupied = HashMap<Long, Span>()
    val spans = ArrayList<Span>()

    /** Row index immediately after the lowest occupied tile (0 if empty). */
    val bottomRow: Int get() = spans.maxOfOrNull { it.y + it.h } ?: 0

    private fun cellKey(x: Int, y: Int): Long = (y.toLong() shl 5) + x.toLong()

    fun valid(w: Int, h: Int, x: Int, y: Int): Boolean =
        x >= 0 && y >= 0 && x + w <= cols && w >= 1 && h >= 1

    fun isFree(w: Int, h: Int, x: Int, y: Int, ignoreId: String? = null): Boolean {
        if (!valid(w, h, x, y)) return false
        for (cx in x until x + w) {
            for (cy in y until y + h) {
                val occ = occupied[cellKey(cx, cy)]
                if (occ != null && occ.tile.id != ignoreId) return false
            }
        }
        return true
    }

    private fun pin(s: Span, x: Int, y: Int) {
        s.x = x
        s.y = y
        for (cx in x until x + s.w) {
            for (cy in y until y + s.h) {
                occupied[cellKey(cx, cy)] = s
            }
        }
        spans.add(s)
    }

    private fun shape(tile: Tile): Span {
        val w = tile.w.coerceIn(1, cols)
        val h = tile.h.coerceAtLeast(1)
        return Span(tile, w, h, tile.col, tile.row)
    }

    /**
     * Arranges [tiles] vertically. When [moved] is provided, places it at ([targetCol], [targetRow])
     * according to [placementMode]. Returns `true` if placement succeeded (always true for SWAP/DISPLACE;
     * false in EMPTY_ONLY if blocked by another tile).
     */
    fun arrange(
        tiles: List<Tile>,
        moved: Tile? = null,
        targetCol: Int = 0,
        targetRow: Int = 0,
        placementMode: MovePlacementMode = MovePlacementMode.DISPLACE
    ): Boolean {
        occupied.clear()
        spans.clear()
        val shaped = tiles.map { shape(it) }.toMutableList()
        val active = moved?.let { m -> shaped.firstOrNull { it.tile.id == m.id } }

        if (active != null) {
            val tx = targetCol.coerceIn(0, (cols - active.w).coerceAtLeast(0))
            val ty = targetRow.coerceAtLeast(0)
            val ox = active.x
            val oy = active.y

            if (placementMode == MovePlacementMode.EMPTY_ONLY) {
                // Check collision against all other stationary tiles first.
                val blocked = shaped.any { other ->
                    other !== active && other.x >= 0 && other.y >= 0 &&
                        other.x < tx + active.w && other.x + other.w > tx &&
                        other.y < ty + active.h && other.y + other.h > ty
                }
                if (blocked) {
                    arrange(tiles, moved = null)
                    return false
                }
            }

            shaped.remove(active)
            pin(active, tx, ty)

            val colliding = shaped.filter { other ->
                other.x >= 0 && other.y >= 0 &&
                    other.x < tx + active.w && other.x + other.w > tx &&
                    other.y < ty + active.h && other.y + other.h > ty
            }
            if (placementMode == MovePlacementMode.SWAP && colliding.size == 1 && ox >= 0 && oy >= 0) {
                val other = colliding[0]
                if (valid(other.w, other.h, ox, oy) && isFree(other.w, other.h, ox, oy)) {
                    other.x = ox
                    other.y = oy
                } else {
                    other.x = -1; other.y = -1
                }
            } else {
                // DISPLACE: try placing colliding tiles into old slot if compatible, else push downward.
                for (other in colliding) {
                    if (ox >= 0 && oy >= 0 && other.w == active.w && other.h == active.h && valid(other.w, other.h, ox, oy)) {
                        other.x = ox; other.y = oy
                    } else {
                        other.x = -1; other.y = -1
                    }
                }
            }
        }

        val displaced = ArrayList<Span>()
        for (s in shaped) {
            if (s.x >= 0 && s.y >= 0 && isFree(s.w, s.h, s.x, s.y)) {
                pin(s, s.x, s.y)
            } else {
                displaced.add(s)
            }
        }
        // Scan row-major downward (y = 0, 1, 2..., x = 0 until cols) so overflow always grows downward.
        for (s in displaced) {
            val startY = max(0, s.tile.row)
            var placed = false
            var y = startY
            while (!placed) {
                for (x in 0..cols - s.w) {
                    if (isFree(s.w, s.h, x, y)) {
                        pin(s, x, y)
                        placed = true
                        break
                    }
                }
                if (!placed) y++
            }
        }
        return true
    }

    fun commit() {
        for (s in spans) {
            s.tile.col = s.x
            s.tile.row = s.y
        }
    }

    fun atCell(col: Int, row: Int): Span? = occupied[cellKey(col, row)]
}

/**
 * Horizontal continuous layout engine: fixed [rows] (1..8) and unlimited columns x >= 0.
 * Mirrors [VerticalLayout] with the axes swapped — tiles fill each column top-to-bottom and
 * the flow grows to the right. Placement/collision semantics (DISPLACE / SWAP /
 * EMPTY_ONLY, swap back to the old slot, row wrap inside fixed rows) match the vertical
 * engine, so switching axes is a pure reflow and never drops or overlaps a tile.
 */
class HorizontalLayout(val rows: Int, val visibleCols: Int) {
    init {
        require(rows in GarahoGrid.MIN_GRID..GarahoGrid.MAX_GRID)
        require(visibleCols in GarahoGrid.MIN_GRID..GarahoGrid.MAX_GRID)
    }

    private val occupied = HashMap<Long, Span>()
    val spans = ArrayList<Span>()

    /** Column index immediately after the rightmost occupied tile (0 if empty). */
    val endColumn: Int get() = spans.maxOfOrNull { it.x + it.w } ?: 0

    private fun cellKey(x: Int, y: Int): Long = (x.toLong() shl 5) + y.toLong()

    fun valid(w: Int, h: Int, x: Int, y: Int): Boolean =
        x >= 0 && y >= 0 && y + h <= rows && w >= 1 && h >= 1

    fun isFree(w: Int, h: Int, x: Int, y: Int, ignoreId: String? = null): Boolean {
        if (!valid(w, h, x, y)) return false
        for (cx in x until x + w) {
            for (cy in y until y + h) {
                val occ = occupied[cellKey(cx, cy)]
                if (occ != null && occ.tile.id != ignoreId) return false
            }
        }
        return true
    }

    private fun pin(s: Span, x: Int, y: Int) {
        s.x = x
        s.y = y
        for (cx in x until x + s.w) {
            for (cy in y until y + s.h) {
                occupied[cellKey(cx, cy)] = s
            }
        }
        spans.add(s)
    }

    private fun shape(tile: Tile): Span {
        // The fixed cross-axis is rows: height is clamped to it exactly like width is
        // clamped to cols in VerticalLayout. Width is unbounded (flows to the right).
        val h = tile.h.coerceIn(1, rows)
        val w = tile.w.coerceAtLeast(1)
        return Span(tile, w, h, tile.col, tile.row)
    }

    /**
     * Arranges [tiles] horizontally. When [moved] is provided, places it at
     * ([targetCol], [targetRow]) according to [placementMode]; columns never go below 0
     * and rows are clamped inside the fixed [rows]. Returns false only for a blocked
     * EMPTY_ONLY placement (same contract as [VerticalLayout.arrange]).
     */
    fun arrange(
        tiles: List<Tile>,
        moved: Tile? = null,
        targetCol: Int = 0,
        targetRow: Int = 0,
        placementMode: MovePlacementMode = MovePlacementMode.DISPLACE
    ): Boolean {
        occupied.clear()
        spans.clear()
        val shaped = tiles.map { shape(it) }.toMutableList()
        val active = moved?.let { m -> shaped.firstOrNull { it.tile.id == m.id } }

        if (active != null) {
            val tx = targetCol.coerceAtLeast(0)
            val ty = targetRow.coerceIn(0, (rows - active.h).coerceAtLeast(0))
            val ox = active.x
            val oy = active.y

            if (placementMode == MovePlacementMode.EMPTY_ONLY) {
                val blocked = shaped.any { other ->
                    other !== active && other.x >= 0 && other.y >= 0 &&
                        other.x < tx + active.w && other.x + other.w > tx &&
                        other.y < ty + active.h && other.y + other.h > ty
                }
                if (blocked) {
                    arrange(tiles, moved = null)
                    return false
                }
            }

            shaped.remove(active)
            pin(active, tx, ty)

            val colliding = shaped.filter { other ->
                other.x >= 0 && other.y >= 0 &&
                    other.x < tx + active.w && other.x + other.w > tx &&
                    other.y < ty + active.h && other.y + other.h > ty
            }
            if (placementMode == MovePlacementMode.SWAP && colliding.size == 1 && ox >= 0 && oy >= 0) {
                val other = colliding[0]
                if (valid(other.w, other.h, ox, oy) && isFree(other.w, other.h, ox, oy)) {
                    other.x = ox
                    other.y = oy
                } else {
                    other.x = -1; other.y = -1
                }
            } else {
                for (other in colliding) {
                    if (ox >= 0 && oy >= 0 && other.w == active.w && other.h == active.h &&
                        valid(other.w, other.h, ox, oy) && isFree(other.w, other.h, ox, oy)) {
                        other.x = ox; other.y = oy
                    } else {
                        other.x = -1; other.y = -1
                    }
                }
            }
        }

        val displaced = ArrayList<Span>()
        for (s in shaped) {
            if (s.x >= 0 && s.y >= 0 && isFree(s.w, s.h, s.x, s.y)) {
                pin(s, s.x, s.y)
            } else {
                displaced.add(s)
            }
        }
        // Column-major downward scan: y = 0..rows-h, then x = startCol, startCol+1...
        // so overflow always grows to the right.
        for (s in displaced) {
            var x = max(0, s.tile.col)
            var placed = false
            while (!placed) {
                for (y in 0..rows - s.h) {
                    if (isFree(s.w, s.h, x, y)) {
                        pin(s, x, y)
                        placed = true
                        break
                    }
                }
                if (!placed) x++
            }
        }
        return true
    }

    fun commit() {
        for (s in spans) {
            s.tile.col = s.x
            s.tile.row = s.y
        }
    }

    fun atCell(col: Int, row: Int): Span? = occupied[cellKey(col, row)]
}
