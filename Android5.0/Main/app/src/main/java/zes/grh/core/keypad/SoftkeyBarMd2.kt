package zes.grh.core.keypad

import kotlin.math.abs

/**
 * Restrained Material Design 2 tokens for the launcher-rendered Virtual Bottom Bar.
 *
 * The bar is a surface-continuous strip: no pills, no accent borders, no vertical pipes,
 * no gradients and no heavy shadows. A single optional 0.5dp ink hairline separates it
 * from content. All numbers here are pure JVM so the visual contract is unit-testable.
 */
object SoftkeyBarMd2 {
    const val MIN_HEIGHT_DP = 42
    const val MAX_HEIGHT_DP = 46
    const val MIN_FONT_SP = 13f
    const val MAX_FONT_SP = 14f
    const val KEY_CUE_SP = 11f
    const val MIN_BG_OPACITY = 92
    const val MAX_BG_OPACITY = 96
    const val HAIRLINE_DP = 0.5f
    /** Ink opacity of the optional top hairline (6–8% per the MD2 brief). */
    const val HAIRLINE_ALPHA = 0.07f
    /** Side labels sit slightly back from the centre/active ink. */
    const val INACTIVE_INK_ALPHA = 0.82f
    const val ACTIVE_INK_ALPHA = 0.96f
    const val PRESSED_INK_ALPHA = 1f
    /** Flat state layer drawn on the touched slot (no rounded pill). */
    const val PRESSED_LAYER_ALPHA = 0.10f
    /** Key cue ink opacity (only shown for non-touch remapped keys). */
    const val KEY_CUE_INK_ALPHA = 0.64f
    const val LABEL_SIDE_PAD_DP = 6f

    /** Canonical MD2 surface targets (used when no matching theme surface is available). */
    const val LIGHT_SURFACE = 0xFFFFFFFF.toInt()
    const val DARK_SURFACE = 0xFF121212.toInt()
    const val LIGHT_GREY_SURFACE = 0xFF5F686D.toInt()

    data class Metrics(
        val heightDp: Int,
        val fontSp: Float,
        val bgOpacity: Int,
        val hairlineDp: Float,
        val hairlineAlpha: Float,
        val keyCueSp: Float
    )

    /**
     * Maps the user's stored style prefs onto the MD2 envelope. Legacy prefs outside the
     * envelope (e.g. a saved 28dp/9sp bar) are visually normalised instead of rendering a
     * non-MD2 strip; the prefs themselves are untouched so Settings keeps its own model.
     */
    fun metrics(config: SoftkeyConfig): Metrics = Metrics(
        heightDp = config.heightDp.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP),
        fontSp = config.fontSizeSp.toFloat().coerceIn(MIN_FONT_SP, MAX_FONT_SP),
        bgOpacity = config.bgOpacity.coerceIn(MIN_BG_OPACITY, MAX_BG_OPACITY),
        hairlineDp = if (config.dividerWidthDp <= 0) 0f else HAIRLINE_DP,
        hairlineAlpha = HAIRLINE_ALPHA,
        keyCueSp = KEY_CUE_SP
    )

    /**
     * 92–96% surface continuation as an ARGB int. The RGB channels are the theme's own
     * surface so the bar blends into the desk instead of introducing a foreign strip.
     */
    fun surfaceArgb(base: Int, opacityPercent: Int): Int {
        val alpha = opacityPercent.coerceIn(MIN_BG_OPACITY, MAX_BG_OPACITY) * 255 / 100
        return (alpha shl 24) or (base and 0x00FFFFFF)
    }

    /** 0..255 ink alpha for the slot's active/inactive/pressed text state. */
    fun inkAlpha(slot: SoftkeySlot, pressed: Boolean): Int = when {
        pressed -> (PRESSED_INK_ALPHA * 255f).toInt()
        slot == SoftkeySlot.CENTER -> (ACTIVE_INK_ALPHA * 255f).toInt()
        else -> (INACTIVE_INK_ALPHA * 255f).toInt()
    }
}

/** A touch/pointer region of the launcher-rendered virtual bottom bar. */
enum class SoftkeySlot(val barIndex: Int) {
    LEFT_TOP(0),
    LEFT_BOTTOM(1),
    CENTER(2),
    RIGHT_TOP(3),
    RIGHT_BOTTOM(4)
}

/**
 * Pure hit-testing + semantic mapping shared by the bar's touch handler and tests.
 * A slot is only hit when it actually carries a label, so empty quadrants in e.g.
 * TILE_RESIZE never perform a phantom action.
 */
object SoftkeySlotPolicy {
    /** The same logical key the matching physical softkey produces. */
    fun logicalKey(slot: SoftkeySlot): GarahoKey = when (slot) {
        SoftkeySlot.LEFT_TOP -> GarahoKey.SOFT_LEFT_TOP
        SoftkeySlot.LEFT_BOTTOM -> GarahoKey.SOFT_LEFT_BOTTOM
        SoftkeySlot.CENTER -> GarahoKey.OK
        SoftkeySlot.RIGHT_TOP -> GarahoKey.SOFT_RIGHT_TOP
        SoftkeySlot.RIGHT_BOTTOM -> GarahoKey.SOFT_RIGHT_BOTTOM
    }

    private fun hasLabel(slot: SoftkeySlot, labels: SoftkeyLabels): Boolean = when (slot) {
        SoftkeySlot.LEFT_TOP -> labels.leftTop.isNotEmpty()
        SoftkeySlot.LEFT_BOTTOM -> labels.leftBottom.isNotEmpty()
        SoftkeySlot.CENTER -> labels.center.isNotEmpty()
        SoftkeySlot.RIGHT_TOP -> labels.rightTop.isNotEmpty()
        SoftkeySlot.RIGHT_BOTTOM -> labels.rightBottom.isNotEmpty()
    }

    /**
     * Maps a bar-local point to the slot it activates under [mode].
     * [height] must be the content height above any navigation-bar inset.
     * [fullWidthCenter] is used by the two-layer (* / #) prompt scenes.
     */
    fun hit(
        mode: SoftkeyMode,
        labels: SoftkeyLabels,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        fullWidthCenter: Boolean = false
    ): SoftkeySlot? {
        if (mode == SoftkeyMode.HIDDEN || width <= 0f || height <= 0f) return null
        if (x < 0f || y < 0f || x > width || y > height) return null
        if (fullWidthCenter) {
            return if (hasLabel(SoftkeySlot.CENTER, labels)) SoftkeySlot.CENTER else null
        }
        val sideW = width * 0.34f
        val midY = height * 0.5f
        if (x < sideW) {
            return when {
                mode == SoftkeyMode.QUAD && y < midY && hasLabel(SoftkeySlot.LEFT_TOP, labels) -> SoftkeySlot.LEFT_TOP
                mode == SoftkeyMode.QUAD && y >= midY && hasLabel(SoftkeySlot.LEFT_BOTTOM, labels) -> SoftkeySlot.LEFT_BOTTOM
                mode != SoftkeyMode.QUAD && hasLabel(SoftkeySlot.LEFT_BOTTOM, labels) -> SoftkeySlot.LEFT_BOTTOM
                mode != SoftkeyMode.QUAD && hasLabel(SoftkeySlot.LEFT_TOP, labels) -> SoftkeySlot.LEFT_TOP
                else -> null
            }
        }
        if (x > width - sideW) {
            return when {
                mode == SoftkeyMode.QUAD && y < midY && hasLabel(SoftkeySlot.RIGHT_TOP, labels) -> SoftkeySlot.RIGHT_TOP
                mode == SoftkeyMode.QUAD && y >= midY && hasLabel(SoftkeySlot.RIGHT_BOTTOM, labels) -> SoftkeySlot.RIGHT_BOTTOM
                mode != SoftkeyMode.QUAD && hasLabel(SoftkeySlot.RIGHT_BOTTOM, labels) -> SoftkeySlot.RIGHT_BOTTOM
                mode != SoftkeyMode.QUAD && hasLabel(SoftkeySlot.RIGHT_TOP, labels) -> SoftkeySlot.RIGHT_TOP
                else -> null
            }
        }
        return if (hasLabel(SoftkeySlot.CENTER, labels)) SoftkeySlot.CENTER else null
    }

    /** Every slot that resolves to a hit under [mode] (used by the touch-slot contract tests). */
    fun hitSlots(mode: SoftkeyMode, labels: SoftkeyLabels, fullWidthCenter: Boolean = false): List<SoftkeySlot> {
        if (mode == SoftkeyMode.HIDDEN) return emptyList()
        val w = 1000f
        val h = 100f
        val points = listOf(
            SoftkeySlot.LEFT_TOP to Pair(w * 0.12f, h * 0.25f),
            SoftkeySlot.LEFT_BOTTOM to Pair(w * 0.12f, h * 0.75f),
            SoftkeySlot.CENTER to Pair(w * 0.5f, h * 0.5f),
            SoftkeySlot.RIGHT_TOP to Pair(w * 0.88f, h * 0.25f),
            SoftkeySlot.RIGHT_BOTTOM to Pair(w * 0.88f, h * 0.75f)
        )
        return points.mapNotNull { (_, p) -> hit(mode, labels, p.first, p.second, w, h, fullWidthCenter) }.distinct()
    }

    /**
     * Axis-dominant vertical swipe test: horizontal paging/scrolling never steals a
     * clearly vertical gesture. [minDistancePx] matches the historical 38dp threshold.
     */
    fun isVerticalSwipe(dx: Float, dy: Float, minDistancePx: Float): Boolean =
        abs(dy) > abs(dx) && abs(dy) > minDistancePx
}
