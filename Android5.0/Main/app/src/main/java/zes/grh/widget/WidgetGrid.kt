package zes.grh.widget

import kotlin.math.min

/**
 * Shared optical grid for the weather and alarm tiles.
 *
 * Every horizontal value is derived from the tile width, so a 4×2 tile and a
 * 4×4 tile (and every other size) keep the same icon centre line, primary
 * text left edge, helper text left edge and core-row centre. The icon slot is
 * a square optical box: the normalised 24×24 artwork is drawn centred in it,
 * and the primary text starts after [gap] on the same [coreY] line.
 *
 * [measure] only writes fields; renderers keep one instance and reuse it, so
 * `onDraw` never allocates.
 */
internal class WidgetGrid {
    /** Left edge of the square icon optical box (0.14w). */
    var start = 0f
        private set

    /** Side of the square icon optical box (0.20w). */
    var box = 0f
        private set

    /** Fixed icon-to-primary-text gap (0.055w). */
    var gap = 0f
        private set

    /** Shared left edge of primary and helper text (0.395w). */
    var textX = 0f
        private set

    /** Right edge of the text column (0.925w). */
    var right = 0f
        private set

    /** Usable width of the text column. */
    var textW = 0f
        private set

    /** Vertical centre of the icon + primary text core row (0.20w from top). */
    var coreY = 0f
        private set

    /** Primary text size (temperature / alarm time), shared by both tiles. */
    var primary = 0f
        private set

    /** Secondary helper size (city / weekday). */
    var secondary = 0f
        private set

    /** Tertiary helper size (condition / countdown / details). */
    var tertiary = 0f
        private set

    /** First helper row centre; clamped on unusually short tiles. */
    var row2 = 0f
        private set

    /** Second helper row centre; clamped on unusually short tiles. */
    var row3 = 0f
        private set

    /** Integer bounds of the square icon slot, derived from the same metrics. */
    val iconLeft get() = (start + 0.5f).toInt()
    val iconTop get() = (coreY - box * 0.5f + 0.5f).toInt()
    val iconSide get() = (box + 0.5f).toInt().coerceAtLeast(1)

    fun measure(w: Float, h: Float) {
        start = w * START
        // Keep the two text columns aligned even at extreme free-fill ratios.
        val scale = min(w, h * 2.1f)
        box = scale * BOX
        gap = w * (BOX + GAP) - box
        textX = w * (START + BOX + GAP)
        right = w * RIGHT
        textW = right - textX
        coreY = scale * CORE
        primary = scale * PRIMARY
        secondary = scale * SECONDARY
        tertiary = scale * TERTIARY
        // Width-derived rows line up across 4×2 and 4×4; short tiles pull them up.
        row2 = min(w * ROW2, h * SHORT_ROW2)
        row3 = min(w * ROW3, h * SHORT_ROW3)
    }

    companion object {
        const val START = 0.14f
        const val BOX = 0.20f
        const val GAP = 0.055f
        const val RIGHT = 0.925f
        const val CORE = 0.20f
        const val PRIMARY = 0.18f
        const val SECONDARY = 0.072f
        const val TERTIARY = 0.056f
        const val ROW2 = 0.34f
        const val ROW3 = 0.425f
        private const val SHORT_ROW2 = 0.70f
        private const val SHORT_ROW3 = 0.875f
    }
}
