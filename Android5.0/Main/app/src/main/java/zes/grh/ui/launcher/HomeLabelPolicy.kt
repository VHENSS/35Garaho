package zes.grh.ui.launcher

import kotlin.math.min

/**
 * Home tile label sizing.
 *
 * Keeps the base label size proportional to tile height while capping the configured sp
 * at [MAX_SP]; if a label is still wider than the tile, scales it down toward [MIN_SP]
 * before falling back to ellipsis truncation.
 */
internal object HomeLabelPolicy {
    const val BASE_HEIGHT_FRACTION = 0.18f
    const val MAX_SP = 13f
    const val MIN_SP = 9f
    const val WIDTH_FRACTION = 0.92f

    fun baseTextSize(minorPx: Float, configuredSp: Float, scaledDensity: Float): Float {
        val capSp = min(configuredSp.coerceAtLeast(0f), MAX_SP)
        return min(
            minorPx.coerceAtLeast(0f) * BASE_HEIGHT_FRACTION,
            capSp * scaledDensity.coerceAtLeast(0f)
        )
    }

    /** Width available to the label inside a tile of [tileWidthPx]. */
    fun availableWidth(tileWidthPx: Float): Float = tileWidthPx.coerceAtLeast(0f) * WIDTH_FRACTION

    /**
     * Scale [baseSize] down to fit [availableWidth] when the label measured wider; never
     * below [minSize] (the caller's ellipsis path then handles whatever still overflows).
     */
    fun fittedTextSize(
        measuredWidthAtBase: Float,
        baseSize: Float,
        availableWidth: Float,
        minSize: Float
    ): Float {
        if (baseSize <= 0f || measuredWidthAtBase <= 0f || availableWidth <= 0f) return baseSize
        if (measuredWidthAtBase <= availableWidth) return baseSize
        val fitted = baseSize * (availableWidth / measuredWidthAtBase)
        return fitted.coerceIn(min(minSize, baseSize), baseSize)
    }
}
