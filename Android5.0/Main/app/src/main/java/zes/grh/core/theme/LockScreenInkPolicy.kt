package zes.grh.core.theme

/**
 * Auto-contrast ink selection ("follow theme") for the in-launcher lock page.
 *
 * Unlike the frosted Home board, the lock page renders the raw Home/custom wallpaper
 * (plus any optional lock mask) or the theme's solid surface. This pure policy estimates
 * the composited backdrop colour (including candidate scrim and lock mask) and picks
 * whichever neutral ink yields higher WCAG contrast.
 *
 * Kept free of Android framework classes so it is unit-testable on a plain JVM.
 */
object LockScreenInkPolicy {
    /** Neutral dark used by Home Auto on light surfaces (never pure black). */
    const val DARK_INK: Int = 0xFF15171A.toInt()
    /** Neutral light used by Home Auto on dark surfaces. */
    const val LIGHT_INK: Int = 0xFFF3F5F8.toInt()

    fun red(c: Int): Int = (c ushr 16) and 0xFF
    fun green(c: Int): Int = (c ushr 8) and 0xFF
    fun blue(c: Int): Int = c and 0xFF
    fun alpha(c: Int): Int = (c ushr 24) and 0xFF

    private fun lin(v: Int): Double {
        val f = v / 255.0
        return if (f <= 0.04045) f / 12.92 else Math.pow((f + 0.055) / 1.055, 2.4)
    }

    fun luminance(c: Int): Double = 0.2126 * lin(red(c)) + 0.7152 * lin(green(c)) + 0.0722 * lin(blue(c))

    fun contrastRatio(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    /** SRC-over blend of an ARGB [overlay] onto an opaque RGB [background]. */
    fun over(background: Int, overlay: Int): Int {
        val a = alpha(overlay) / 255.0
        if (a <= 0.0) return background or 0xFF000000.toInt()
        if (a >= 1.0) return (overlay and 0x00FFFFFF) or 0xFF000000.toInt()
        val r = (red(overlay) * a + red(background) * (1.0 - a) + 0.5).toInt().coerceIn(0, 255)
        val g = (green(overlay) * a + green(background) * (1.0 - a) + 0.5).toInt().coerceIn(0, 255)
        val b = (blue(overlay) * a + blue(background) * (1.0 - a) + 0.5).toInt().coerceIn(0, 255)
        return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    }

    /** Average colour of sampled opaque pixels; returns a neutral mid colour when empty. */
    fun averageColor(pixels: IntArray): Int {
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        for (c in pixels) {
            if (alpha(c) < 16) continue
            r += red(c); g += green(c); b += blue(c); n++
        }
        if (n == 0) return 0xFF6B7278.toInt()
        val half = n / 2
        return 0xFF000000.toInt() or
            ((((r + half) / n).toInt() and 0xFF) shl 16) or
            ((((g + half) / n).toInt() and 0xFF) shl 8) or
            (((b + half) / n).toInt() and 0xFF)
    }

    /**
     * Pick DARK_INK or LIGHT_INK for [background] after applying the candidate scrim and the
     * (possibly transparent) lock [maskArgb]. [scrimForInk] mirrors what Visuals.background()
     * will draw for that candidate (0 for the custom-lock-wall path).
     */
    fun chooseInk(
        background: Int,
        maskArgb: Int,
        scrimForInk: (Int) -> Int = { 0 }
    ): Int {
        var darkScore = -1.0
        var lightScore = -1.0
        for (ink in intArrayOf(DARK_INK, LIGHT_INK)) {
            var bg = over(background, scrimForInk(ink))
            bg = over(bg, maskArgb)
            val score = contrastRatio(ink, bg)
            if (ink == DARK_INK) darkScore = score else lightScore = score
        }
        return if (darkScore >= lightScore) DARK_INK else LIGHT_INK
    }
}
