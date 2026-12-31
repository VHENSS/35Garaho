package zes.grh.widget.controls

import kotlin.math.min

/** SharedPreferences keys for the 4×2 brightness & volume ("controls") widget. */
const val CONTROLS_BUTTONS_KEY = "controls.buttons"
const val CONTROLS_LAYOUT_KEY = "controls.controlsLayout"

/**
 * Android-free layout and hit testing for the brightness & volume tile.
 *
 * Coordinates are fractions of the tile width/height unless a function takes pixel sizes.
 * Draw code in [Controls] and [hit] share these values so the click zones follow the visible
 * buttons. The five functions always keep their canonical order:
 * brightness down, brightness up, volume down, volume up, mute.
 */
object ControlsLayout {
    /** Even single row across the full width — the original layout and the default. */
    const val ROW = 0
    /** Two rows (top row has the extra button when the count is odd). */
    const val GRID = 1
    /** Single row clustered in the middle with the same button size as [ROW]. */
    const val COMPACT = 2

    const val COUNT = 5
    const val ALL = (1 shl COUNT) - 1

    /** Stable ids used in the CSV preference, in canonical button order. */
    val IDS = arrayOf("bright_down", "bright_up", "vol_down", "vol_up", "mute")
    const val DEFAULT_BUTTONS = "bright_down,bright_up,vol_down,vol_up,mute"

    private const val COMPACT_STEP = .18f
    private const val COMPACT_MAX = .70f

    fun layoutOf(value: Int): Int = when (value) {
        GRID -> GRID
        COMPACT -> COMPACT
        else -> ROW
    }

    /**
     * Parses the CSV button list into a bitmask. Unknown ids and duplicates are ignored;
     * an empty or entirely invalid list falls back to all five buttons so at least one
     * button always remains visible.
     */
    fun mask(csv: String?): Int {
        if (csv == null) return ALL
        var bits = 0
        for (raw in csv.split(',')) {
            val index = IDS.indexOf(raw.trim().lowercase())
            if (index >= 0) bits = bits or (1 shl index)
        }
        return if (bits == 0) ALL else bits
    }

    /** Canonical CSV for a mask (canonical button order, never empty unless the mask is 0). */
    fun encode(mask: Int): String =
        IDS.indices.filter { mask and (1 shl it) != 0 }.joinToString(",") { IDS[it] }

    /** Function ids selected by a mask, in canonical order. */
    fun ordered(mask: Int): IntArray {
        val out = IntArray(Integer.bitCount(mask and ALL))
        var at = 0
        for (i in 0 until COUNT) if (mask and (1 shl i) != 0) out[at++] = i
        return out
    }

    /** Number of buttons in the top row of [GRID]. */
    private fun top(n: Int): Int = (n + 1) / 2

    /** Width of the centered cluster for [COMPACT], as a fraction of the tile width. */
    fun compactSpan(n: Int): Float = min(COMPACT_MAX, COMPACT_STEP * n)

    /** Normalized centre X of the button at [position] among [n] visible buttons. */
    fun x(position: Int, n: Int, layout: Int, w: Float): Float = when (layoutOf(layout)) {
        GRID -> if (n <= 1) w * .5f
                else if (position < top(n)) w * (position + .5f) / top(n)
                else w * (position - top(n) + .5f) / (n - top(n))
        COMPACT -> w * (.5f + (position - (n - 1) * .5f) * compactSpan(n) / n)
        else -> w * (position + .5f) / n
    }

    /** Normalized centre Y of the button at [position] among [n] visible buttons. */
    fun y(position: Int, n: Int, layout: Int, h: Float): Float = when (layoutOf(layout)) {
        GRID -> if (n <= 1) h * .5f else if (position < top(n)) h * .25f else h * .75f
        else -> h * .5f
    }

    /** Side of a button's square glyph box. ROW/COMPACT keep the original side. */
    fun side(w: Float, h: Float, layout: Int): Float = when (layoutOf(layout)) {
        // .32 keeps even the mute halo inside the top/bottom edges of the two rows.
        GRID -> min(w * .13f, h * .32f)
        else -> min(w * .108f, h * .5f)
    }

    /**
     * Maps a tap (normalized to 0..1) to a position in the active button list, or -1 when the
     * tap misses a button. ROW keeps the original whole-width zones; GRID picks a row by Y and
     * then a slot within that row; COMPACT only accepts taps around the centered cluster.
     */
    fun hit(x: Float, y: Float, n: Int, layout: Int): Int {
        if (n <= 0) return -1
        return when (layoutOf(layout)) {
            GRID -> if (n == 1) 0 else {
                val top = top(n)
                if (y < .5f) (x * top).toInt().coerceIn(0, top - 1)
                else top + (x * (n - top)).toInt().coerceIn(0, n - top - 1)
            }
            COMPACT -> {
                val span = compactSpan(n)
                val start = .5f - span * .5f
                if (x < start || x >= start + span) -1
                else ((x - start) / (span / n)).toInt().coerceIn(0, n - 1)
            }
            else -> (x * n).toInt().coerceIn(0, n - 1)
        }
    }
}
