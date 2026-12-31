package zes.grh.core.grid

import zes.grh.core.keypad.GarahoKey
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Logical home-screen focus target (idle, status bar, or a focused tile). */
sealed class FocusTarget {
    object None : FocusTarget()
    object StatusBar : FocusTarget()
    data class TileFocus(val tileId: String) : FocusTarget()
}

/** Numeric quick-launch mode when the grid has more than 12 cells. */
enum class LargeGridNumericMode(val id: Int) {
    FIRST_12_CELLS(0),   // First 12 cells left-to-right, top-to-bottom
    PAGED_3X4_ZONE(1),   // 3x4 active zone switched via softkey
    FIXED_BINDINGS(2);   // Fixed custom key-to-app bindings

    companion object {
        fun fromId(id: Int): LargeGridNumericMode = values().firstOrNull { it.id == id } ?: FIRST_12_CELLS
    }
}

/**
 * Pure JVM-testable smart whole-tile D-pad focus navigation engine with:
 * - Whole-tile movement (never steps cell-by-cell inside multi-cell tiles)
 * - Skips blank cells and non-interactive slots
 * - Projection-overlap + shortest-distance neighbor scoring
 * - Horizontal & vertical axis/track memory
 * - Top-row Up -> Status Bar focus transition
 * - Whole-row viewport auto-scroll calculation (including tall tiles > 1 viewport)
 * - Numeric keypad positional lookup for 3x4, 3x3, and >12 grids
 */
class FocusNavigator {
    var target: FocusTarget = FocusTarget.None
        private set

    /** Axis memory: preferred horizontal center when stepping vertically, and vice versa. */
    var anchorX: Float = -1f
        private set
    var anchorY: Float = -1f
        private set

    var wrapRowEdges: Boolean = false

    fun clear() {
        target = FocusTarget.None
        anchorX = -1f
        anchorY = -1f
    }

    fun focusTile(span: Span, resetAnchors: Boolean = true) {
        target = FocusTarget.TileFocus(span.tile.id)
        if (resetAnchors) {
            anchorX = span.x + span.w * 0.5f
            anchorY = span.y + span.h * 0.5f
        }
    }

    fun focusStatusBar() {
        target = FocusTarget.StatusBar
    }

    /**
     * Enters Selection State from Default State:
     * - [fromTop] = true (D-pad Down): focuses topmost first actionable tile in viewport.
     * - [fromTop] = false (D-pad Up): focuses bottommost last actionable tile in viewport.
     */
    fun enterFromDefault(
        spans: List<Span>,
        viewportTopRow: Int,
        viewportRows: Int,
        fromTop: Boolean
    ): FocusTarget {
        if (spans.isEmpty()) {
            // Empty desktop: pressing Up still allows reaching Status Bar cleanly.
            if (!fromTop) focusStatusBar() else clear()
            return target
        }
        val visible = spans.filter { s ->
            s.y + s.h > viewportTopRow && s.y < viewportTopRow + viewportRows
        }.ifEmpty { spans }

        val chosen = if (fromTop) {
            visible.minWithOrNull(compareBy<Span>({ it.y }, { it.x }))
        } else {
            visible.maxWithOrNull(compareBy<Span>({ it.y + it.h }, { it.x + it.w }))
        }
        if (chosen != null) focusTile(chosen, resetAnchors = true)
        return target
    }

    /**
     * Moves focus by one D-pad step. Returns the new [FocusTarget].
     * When [target] is [FocusTarget.StatusBar]:
     * - DPAD_DOWN returns to the topmost tile (respecting [anchorX] if set).
     * - DPAD_UP stays at StatusBar (never wraps or triggers OK).
     */
    fun move(
        direction: GarahoKey,
        spans: List<Span>,
        viewportTopRow: Int,
        viewportRows: Int,
        allowStatusBar: Boolean = true,
        horizontal: Boolean = false,
        viewportLeftColumn: Int = 0,
        viewportCols: Int = 0
    ): FocusTarget {
        if (!direction.isDpad) return target

        if (target == FocusTarget.None) {
            if (horizontal) {
                if (spans.isEmpty()) {
                    if (direction == GarahoKey.DPAD_UP) focusStatusBar() else clear()
                    return target
                }
                val visible = spans.filter { s ->
                    s.x + s.w > viewportLeftColumn && s.x < viewportLeftColumn + viewportCols.coerceAtLeast(1)
                }.ifEmpty { spans }
                val forward = direction == GarahoKey.DPAD_DOWN || direction == GarahoKey.DPAD_RIGHT
                val chosen = if (forward) {
                    visible.minWithOrNull(compareBy<Span>({ it.y }, { it.x }))
                } else {
                    visible.maxWithOrNull(compareBy<Span>({ it.y + it.h }, { it.x + it.w }))
                }
                if (chosen != null) focusTile(chosen, resetAnchors = true)
                return target
            }
            return when (direction) {
                GarahoKey.DPAD_DOWN -> enterFromDefault(spans, viewportTopRow, viewportRows, fromTop = true)
                GarahoKey.DPAD_UP -> enterFromDefault(spans, viewportTopRow, viewportRows, fromTop = false)
                else -> target
            }
        }

        if (target == FocusTarget.StatusBar) {
            if (direction == GarahoKey.DPAD_DOWN && spans.isNotEmpty()) {
                val scope = if (horizontal) {
                    spans.filter { s ->
                        s.x + s.w > viewportLeftColumn && s.x < viewportLeftColumn + viewportCols.coerceAtLeast(1)
                    }.ifEmpty { spans }
                } else spans
                val topRow = scope.minOf { it.y }
                val topRowSpans = scope.filter { it.y == topRow }
                val best = if (anchorX >= 0f) {
                    topRowSpans.minByOrNull { abs((it.x + it.w * 0.5f) - anchorX) }
                } else {
                    topRowSpans.minByOrNull { it.x }
                }
                if (best != null) focusTile(best, resetAnchors = false)
            }
            return target
        }

        val currentId = (target as FocusTarget.TileFocus).tileId
        val cur = spans.firstOrNull { it.tile.id == currentId }
        if (cur == null) {
            return enterFromDefault(spans, viewportTopRow, viewportRows, fromTop = true)
        }

        if (anchorX < 0f) anchorX = cur.x + cur.w * 0.5f
        if (anchorY < 0f) anchorY = cur.y + cur.h * 0.5f

        val next = when (direction) {
            GarahoKey.DPAD_UP -> findVerticalNeighbor(cur, spans, up = true)
            GarahoKey.DPAD_DOWN -> findVerticalNeighbor(cur, spans, up = false)
            GarahoKey.DPAD_LEFT -> findHorizontalNeighbor(cur, spans, left = true)
            GarahoKey.DPAD_RIGHT -> findHorizontalNeighbor(cur, spans, left = false)
            else -> null
        }

        if (next != null) {
            target = FocusTarget.TileFocus(next.tile.id)
            // Axis memory rule:
            // Moving vertically preserves anchorX (unless anchorX is completely outside the new span).
            // Moving horizontally preserves anchorY (unless anchorY is completely outside the new span).
            if (direction == GarahoKey.DPAD_UP || direction == GarahoKey.DPAD_DOWN) {
                anchorY = next.y + next.h * 0.5f
                if (anchorX < next.x || anchorX > next.x + next.w) {
                    anchorX = anchorX.coerceIn(next.x.toFloat(), (next.x + next.w).toFloat())
                }
            } else {
                anchorX = next.x + next.w * 0.5f
                if (anchorY < next.y || anchorY > next.y + next.h) {
                    anchorY = anchorY.coerceIn(next.y.toFloat(), (next.y + next.h).toFloat())
                }
            }
            return target
        }

        // At top edge + scrolled to top: pressing UP focuses the unified Status Bar.
        if (direction == GarahoKey.DPAD_UP && allowStatusBar && viewportTopRow <= 0) {
            focusStatusBar()
            return target
        }

        // Optional Left/Right row wrapping (default OFF -> stops at edge).
        if (wrapRowEdges && (direction == GarahoKey.DPAD_LEFT || direction == GarahoKey.DPAD_RIGHT)) {
            val ordered = spans.sortedWith(compareBy<Span>({ it.y }, { it.x }))
            val idx = ordered.indexOfFirst { it.tile.id == cur.tile.id }
            if (idx >= 0) {
                val targetIdx = if (direction == GarahoKey.DPAD_RIGHT) idx + 1 else idx - 1
                ordered.getOrNull(targetIdx)?.let { focusTile(it, resetAnchors = true) }
            }
        }
        return target
    }

    private fun findVerticalNeighbor(cur: Span, spans: List<Span>, up: Boolean): Span? {
        val candidates = spans.filter { s ->
            s.tile.id != cur.tile.id && if (up) (s.y + s.h <= cur.y) else (s.y >= cur.y + cur.h)
        }
        if (candidates.isEmpty()) return null
        val prefX = anchorX.coerceIn(cur.x.toFloat(), (cur.x + cur.w).toFloat())

        return candidates.minWithOrNull(
            compareBy<Span>(
                // 1. Prefer candidates that actually overlap cur horizontally
                { s ->
                    val overlap = min(cur.x + cur.w, s.x + s.w) - max(cur.x, s.x)
                    if (overlap > 0) 0 else 1
                },
                // 2. Shortest vertical gap in movement direction
                { s -> if (up) (cur.y - (s.y + s.h)) else (s.y - (cur.y + cur.h)) },
                // 3. Axis memory: prefer neighbor covering or closest to remembered anchorX
                { s ->
                    val containsAnchor = prefX >= s.x && prefX <= s.x + s.w
                    if (containsAnchor) 0f else min(abs(prefX - s.x), abs(prefX - (s.x + s.w)))
                },
                // 4. Highest projection overlap tie-breaker
                { s -> -(min(cur.x + cur.w, s.x + s.w) - max(cur.x, s.x)) },
                // 5. Distance between anchorX and candidate center
                { s -> abs((s.x + s.w * 0.5f) - prefX) }
            )
        )
    }

    private fun findHorizontalNeighbor(cur: Span, spans: List<Span>, left: Boolean): Span? {
        val candidates = spans.filter { s ->
            s.tile.id != cur.tile.id && if (left) (s.x + s.w <= cur.x) else (s.x >= cur.x + cur.w)
        }
        if (candidates.isEmpty()) return null
        val prefY = anchorY.coerceIn(cur.y.toFloat(), (cur.y + cur.h).toFloat())

        // Require vertical overlap for horizontal movement so we stay in the same horizontal band.
        val overlapping = candidates.filter { s ->
            min(cur.y + cur.h, s.y + s.h) - max(cur.y, s.y) > 0
        }
        val pool = overlapping.ifEmpty { return null }

        return pool.minWithOrNull(
            compareBy<Span>(
                // 1. Shortest horizontal gap
                { s -> if (left) (cur.x - (s.x + s.w)) else (s.x - (cur.x + cur.w)) },
                // 2. Axis memory: prefer neighbor covering or closest to remembered anchorY
                { s ->
                    val containsAnchor = prefY >= s.y && prefY <= s.y + s.h
                    if (containsAnchor) 0f else min(abs(prefY - s.y), abs(prefY - (s.y + s.h)))
                },
                // 3. Highest vertical projection overlap
                { s -> -(min(cur.y + cur.h, s.y + s.h) - max(cur.y, s.y)) },
                { s -> abs((s.y + s.h * 0.5f) - prefY) }
            )
        )
    }

    /**
     * Computes the new snapped whole-row [viewportTopRow] so [span] stays cleanly inside view.
     * Supports tiles taller than one viewport without trapping focus.
     */
    fun computeScrollRowFor(
        span: Span,
        currentTopRow: Int,
        viewportRows: Int,
        maxTopRow: Int
    ): Int {
        var top = currentTopRow
        if (span.y < top) {
            top = span.y
        } else if (span.y + span.h > top + viewportRows) {
            // If the tile itself is taller than the viewport, align its top edge cleanly.
            top = if (span.h >= viewportRows) span.y else (span.y + span.h - viewportRows)
        }
        return top.coerceIn(0, max(0, maxTopRow))
    }

    /**
     * Horizontal mirror of [computeScrollRowFor]: returns the snapped left column that
     * keeps [span] fully visible. Supports tiles wider than one viewport without trapping
     * focus (align their left edge cleanly), just like tall tiles above.
     */
    fun computeScrollColumnFor(
        span: Span,
        currentLeftColumn: Int,
        viewportCols: Int,
        maxLeftColumn: Int
    ): Int {
        var left = currentLeftColumn
        if (span.x < left) {
            left = span.x
        } else if (span.x + span.w > left + viewportCols) {
            left = if (span.w >= viewportCols) span.x else (span.x + span.w - viewportCols)
        }
        return left.coerceIn(0, max(0, maxLeftColumn))
    }

    companion object {
        /**
         * Resolves a numeric keypad positional shortcut:
         * - 3x4: 1,2,3 / 4,5,6 / 7,8,9 / *,0,#
         * - 3x3: 1..9 (leaving *,0,# free)
         * - Grids > 12 cells: respects [largeMode] (First 12 cells, Paged 3x4 zone, or Fixed bindings)
         */
        fun resolveNumericTile(
            key: GarahoKey,
            spans: List<Span>,
            cols: Int,
            viewportRows: Int,
            viewportTopRow: Int,
            multiCellAnyKey: Boolean = true,
            largeMode: LargeGridNumericMode = LargeGridNumericMode.FIRST_12_CELLS,
            zoneColOffset: Int = 0,
            zoneRowOffset: Int = 0,
            horizontal: Boolean = false,
            viewportLeftColumn: Int = 0
        ): Span? {
            val idx = key.grid3x4Index
            if (idx < 0) return null
            if (largeMode == LargeGridNumericMode.FIXED_BINDINGS) return null

            if (horizontal) {
                // Fixed rows scroll right: the visible 3x4 pad is laid out left-to-right
                // across the current viewport columns starting at viewportLeftColumn.
                val mapCols = cols.coerceAtLeast(1)
                if (cols == 3 && viewportRows == 3 && idx >= 9) return null
                if (idx >= mapCols * viewportRows) return null
                val targetCol = viewportLeftColumn + idx % mapCols
                val targetRow = idx / mapCols
                return spans.firstOrNull { s ->
                    if (multiCellAnyKey) {
                        targetCol in s.x until (s.x + s.w) && targetRow in s.y until (s.y + s.h)
                    } else {
                        s.x == targetCol && s.y == targetRow
                    }
                }
            }

            val totalCells = cols * viewportRows
            // 3x3 mode leaves *, 0, # unbound for custom bindings.
            if (cols == 3 && viewportRows == 3 && idx >= 9) return null
            if (idx >= totalCells && totalCells <= 12) return null

            val targetCol: Int
            val targetRow: Int
            if (totalCells > 12 && largeMode == LargeGridNumericMode.PAGED_3X4_ZONE) {
                targetCol = (zoneColOffset + (idx % 3)).coerceAtMost(cols - 1)
                targetRow = viewportTopRow + zoneRowOffset + (idx / 3)
            } else {
                // Standard row-major mapping across visible columns (3x4, 3x3, or first 12 cells).
                val mapCols = min(cols, if (totalCells <= 12) cols else cols)
                targetCol = idx % mapCols
                targetRow = viewportTopRow + (idx / mapCols)
            }

            return spans.firstOrNull { s ->
                if (multiCellAnyKey) {
                    targetCol in s.x until (s.x + s.w) && targetRow in s.y until (s.y + s.h)
                } else {
                    s.x == targetCol && s.y == targetRow
                }
            }
        }

        /** Returns the short key badge string ("1".."9", "*", "0", "#") for a cell inside viewport, or "". */
        fun badgeLabelForCell(
            col: Int,
            row: Int,
            cols: Int,
            viewportRows: Int,
            viewportTopRow: Int,
            largeMode: LargeGridNumericMode = LargeGridNumericMode.FIRST_12_CELLS,
            zoneColOffset: Int = 0,
            zoneRowOffset: Int = 0,
            horizontal: Boolean = false,
            viewportLeftColumn: Int = 0
        ): String {
            if (largeMode == LargeGridNumericMode.FIXED_BINDINGS) return ""
            if (horizontal) {
                val relCol = col - viewportLeftColumn
                if (row < 0 || row >= viewportRows || relCol < 0 || relCol >= cols) return ""
                val totalCells = cols * viewportRows
                val i = row * cols + relCol
                val limit = if (cols == 3 && viewportRows == 3) 9 else min(12, totalCells)
                if (i >= limit) return ""
                return when (i) {
                    in 0..8 -> (i + 1).toString()
                    9 -> "*"
                    10 -> "0"
                    11 -> "#"
                    else -> ""
                }
            }
            val relRow = row - viewportTopRow
            if (relRow < 0 || relRow >= viewportRows || col < 0 || col >= cols) return ""
            val totalCells = cols * viewportRows
            val idx = if (totalCells > 12 && largeMode == LargeGridNumericMode.PAGED_3X4_ZONE) {
                val dc = col - zoneColOffset
                val dr = relRow - zoneRowOffset
                if (dc !in 0..2 || dr !in 0..3) return ""
                dr * 3 + dc
            } else {
                val i = relRow * cols + col
                val limit = if (cols == 3 && viewportRows == 3) 9 else min(12, totalCells)
                if (i >= limit) return ""
                i
            }
            return when (idx) {
                in 0..8 -> (idx + 1).toString()
                9 -> "*"
                10 -> "0"
                11 -> "#"
                else -> ""
            }
        }
    }
}
