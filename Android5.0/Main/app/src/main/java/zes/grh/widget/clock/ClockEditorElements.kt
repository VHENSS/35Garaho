package zes.grh.widget.clock

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Standard clock elements offered by the "Add element" list. The [addKind] values mirror the
 * long-standing add-block presets (0..9); 10 adds the AM/PM marker that old editors could only
 * reach by typing a custom pattern.
 */
internal enum class ClockElementKind(val addKind: Int) {
    TIME(0),
    SECONDS(1),
    AMPM(10),
    DATE(2),
    WEEKDAY(3),
    YEAR(4),
    FULL_DATE(5),
    CUSTOM(6),
    BRIGHTNESS(7),
    VOLUME(8),
    BATTERY(9);

    /** The exact pattern a freshly added preset uses; null for literal and metric elements. */
    val presetPattern: String?
        get() = when (this) {
            TIME -> "HH:mm"
            SECONDS -> "ss"
            AMPM -> "a"
            DATE -> "MM.dd"
            WEEKDAY -> "EEEE"
            YEAR -> "yyyy"
            FULL_DATE -> "yyyy.MM.dd"
            else -> null
        }

    val metric: Int
        get() = when (this) {
            BRIGHTNESS -> 1
            VOLUME -> 2
            BATTERY -> 3
            else -> 0
        }

    companion object {
        /** Maps a saved block back to its standard element kind when it uses one of the presets. */
        fun forBlock(block: ClockBlockState): ClockElementKind? = when {
            block.metric in 1..3 -> entries.firstOrNull { it.metric == block.metric }
            block.literal -> CUSTOM
            else -> entries.firstOrNull { it.presetPattern != null && it.presetPattern == block.pattern }
        }
    }
}

/**
 * One entry in the Add element list. A non-negative [hiddenBlock] restores an existing hidden
 * block (its saved position and style are kept); otherwise [kind] is a standard element that is
 * not on the canvas yet and gets a fresh, non-overlapping default.
 */
internal data class ClockElementOption(
    val hiddenBlock: Int = -1,
    val kind: ClockElementKind? = null
) {
    val isHidden: Boolean get() = hiddenBlock >= 0
}

/**
 * Pure-JVM geometry shared by clock element placement. All coordinates are in the editor's
 * 8x8-per-cell sub-grid, so the same rules work for 2x2, 4x2, 4x4 and stretched grid spans
 * (SQUARE_1_1 / FIT_VIEWPORT) without relying on screen pixels.
 */
internal object ClockElementLayout {
    /** 8 sub-grid steps per desktop cell. */
    private const val SUB_PER_UNIT = 2

    /**
     * Approximate rendered size (width, height) of a block in sub-grid units. The clock scales
     * text to fit, so the estimate is only used to choose a sensible default anchor.
     */
    fun estimatedSize(block: ClockBlockState, subCols: Int, subRows: Int): FloatArray {
        if (block.square) {
            val side = (block.yearSide.coerceAtLeast(2) * SUB_PER_UNIT).toFloat()
                .coerceAtMost(min(subCols, subRows).toFloat())
            return floatArrayOf(side, side)
        }
        val chars = when {
            block.metric > 0 -> if (block.metricDisplay == 0) 10 else 5
            else -> block.pattern.replace("\n", " ").length.coerceAtLeast(1)
        }
        val textSize = 0.2f * block.size
        var width = chars * 0.6f * textSize
        var height = 1.2f * textSize
        if (block.direction == 1 || block.split) height *= 2f
        width = width.coerceAtMost(min(subCols.toFloat(), block.widthLimit * SUB_PER_UNIT.toFloat()))
            .coerceAtLeast(1f)
        height = height.coerceAtMost(subRows.toFloat()).coerceAtLeast(1f)
        return floatArrayOf(width, height)
    }

    /** Estimated box (left, top, right, bottom) of an already placed block in sub-grid units. */
    fun boxOf(block: ClockBlockState, subCols: Int, subRows: Int): FloatArray {
        val size = estimatedSize(block, subCols, subRows)
        val cx = block.x * SUB_PER_UNIT + block.fineX / 50f
        val cy = block.y * SUB_PER_UNIT + block.fineY / 50f
        val left = cx - size[0] * block.align / 2f
        return floatArrayOf(left, cy - size[1] / 2f, left + size[0], cy + size[1] / 2f)
    }

    /**
     * Scans candidate anchors in 1-sub-grid steps and picks the position with the least overlap
     * against [occupied]; ties prefer the canvas centre. The anchor is always inside the canvas,
     * so new elements cannot be placed outside a shortened/rotated span.
     */
    fun place(
        subCols: Int,
        subRows: Int,
        width: Float,
        height: Float,
        occupied: List<FloatArray>
    ): Pair<Int, Int> {
        val w = width.coerceIn(1f, subCols.coerceAtLeast(1).toFloat())
        val h = height.coerceIn(1f, subRows.coerceAtLeast(1).toFloat())
        val minX = w / 2f
        val maxX = subCols - w / 2f
        val minY = h / 2f
        val maxY = subRows - h / 2f
        val centreX = subCols / 2f
        val centreY = subRows / 2f
        var bestX = centreX
        var bestY = centreY
        var bestScore = Float.MAX_VALUE

        var y = minY
        while (y <= maxY + 0.001f) {
            var x = minX
            while (x <= maxX + 0.001f) {
                val left = x - w / 2f
                val top = y - h / 2f
                val right = left + w
                val bottom = top + h
                var overlap = 0f
                for (box in occupied) {
                    val ow = min(right, box[2]) - max(left, box[0])
                    val oh = min(bottom, box[3]) - max(top, box[1])
                    if (ow > 0f && oh > 0f) overlap += ow * oh
                }
                // Overlap dominates; among equally free anchors the one closest to the centre wins.
                val score = overlap * 100_000f + abs(x - centreX) + abs(y - centreY)
                if (score < bestScore) {
                    bestScore = score
                    bestX = x
                    bestY = y
                }
                x += 1f
            }
            y += 1f
        }
        // Round only inside the integer anchors whose whole box still fits the canvas.
        val lowX = ceil(minX).toInt().coerceIn(0, subCols)
        val highX = floor(maxX).toInt().coerceIn(lowX, subCols)
        val lowY = ceil(minY).toInt().coerceIn(0, subRows)
        val highY = floor(maxY).toInt().coerceIn(lowY, subRows)
        return bestX.roundToInt().coerceIn(lowX, highX) to bestY.roundToInt().coerceIn(lowY, highY)
    }

    /** Converts a sub-grid anchor to the persisted quarter-cell x/y plus fine hundredths. */
    fun positionFromSub(sub: Int): Pair<Int, Int> {
        val hundredths = sub.coerceAtLeast(0) * 50
        return (hundredths / 100) to (hundredths % 100)
    }
}
