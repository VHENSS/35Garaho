package zes.grh.garaho

import kotlin.math.roundToInt

/**
 * Resolution-aware lock editor preview sizing.
 *
 * Preserves the host display's actual aspect ratio from displayMetrics (tall preview on
 * portrait phones, wide preview on landscape screens) while fitting inside the available
 * width and height budget.
 */
internal object LockPreviewGeometry {
    data class Size(val width: Int, val height: Int)

    fun fit(screenW: Int, screenH: Int, maxWidth: Int, minHeight: Int, heightFraction: Float): Size {
        val sw = screenW.coerceAtLeast(1)
        val sh = screenH.coerceAtLeast(1)
        var ph = (sh * heightFraction).roundToInt().coerceAtLeast(minHeight.coerceAtLeast(1))
        var pw = (ph.toFloat() * sw / sh).roundToInt().coerceAtLeast(1)
        if (pw > maxWidth.coerceAtLeast(1)) {
            pw = maxWidth.coerceAtLeast(1)
            ph = (pw.toFloat() * sh / sw).roundToInt().coerceAtLeast(1)
        }
        return Size(pw, ph)
    }

    /** True when the fitted preview keeps the real display's portrait/landscape orientation. */
    fun preservesAspect(screenW: Int, screenH: Int, size: Size): Boolean {
        val sw = screenW.coerceAtLeast(1).toDouble()
        val sh = screenH.coerceAtLeast(1).toDouble()
        val a = sw / sh
        val b = size.width.toDouble() / size.height.coerceAtLeast(1).toDouble()
        return kotlin.math.abs(a - b) <= 0.035 * kotlin.math.max(a, b) + 0.02
    }
}
