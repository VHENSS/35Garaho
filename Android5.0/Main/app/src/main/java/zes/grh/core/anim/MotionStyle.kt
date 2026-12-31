package zes.grh.core.anim

import android.view.animation.Interpolator
import androidx.core.view.animation.PathInterpolatorCompat

/** A single source for the editor handles and the timing used by both live layers. */
private class Cubic(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
    fun interpolator(): Interpolator = PathInterpolatorCompat.create(x1, y1, x2, y2)
}

/**
 * Six independent, trademark-free transition styles.
 * Open and close transitions pick a [MotionStyle] independently and can be mixed freely (6 × 6).
 */
enum class MotionStyle(
    val id: Int,
    val followsIcon: Boolean,
    val defaultOpenMs: Int,
    val defaultCloseMs: Int,
    private val openingCurve: Cubic,
    private val closingCurve: Cubic
) {
    /** Icon-following launch/return with deep spatial camera push through the desktop grid. */
    TRADITIONAL(0, followsIcon = true, defaultOpenMs = 380, defaultCloseMs = 360,
        openingCurve = Cubic(0.22f, 0.94f, 0.36f, 1.0f), closingCurve = Cubic(0.22f, 0.90f, 0.34f, 1.0f)),

    /** Icon-following dynamic rounded-card morph with restrained desktop depth recede. */
    MODERN(1, followsIcon = true, defaultOpenMs = 350, defaultCloseMs = 350,
        openingCurve = Cubic(0.20f, 0.90f, 0.30f, 1.0f), closingCurve = Cubic(0.22f, 0.88f, 0.30f, 1.0f)),

    /** Centered screen-center expand (open) / simultaneous 100%->70% shrink-and-fade (close); does not follow icons. */
    CENTER_SCALE(2, followsIcon = false, defaultOpenMs = 470, defaultCloseMs = 470,
        openingCurve = Cubic(0.20f, 0.76f, 0.26f, 1.0f), closingCurve = Cubic(0.20f, 0.76f, 0.26f, 1.0f)),

    /** Vertical full-screen card slide up (open) / slide down (close); desktop stays static. */
    VERTICAL_SLIDE(3, followsIcon = false, defaultOpenMs = 470, defaultCloseMs = 470,
        openingCurve = Cubic(0.16f, 0.95f, 0.22f, 1.0f), closingCurve = Cubic(0.22f, 0.68f, 0.28f, 1.0f)),

    /** Icon-following 90° anti-mirror 3D card flip with grounded desktop depth. */
    FLIPPING_TILE(4, followsIcon = true, defaultOpenMs = 330, defaultCloseMs = 420,
        openingCurve = Cubic(0.24f, 0.82f, 0.32f, 1.0f), closingCurve = Cubic(0.42f, 0.0f, 0.22f, 1.0f)),

    /** Direct eased half-turn, with the original symmetrical camera distance. */
    FLIPPING_TILE_PRO(5, followsIcon = true, defaultOpenMs = 310, defaultCloseMs = 300,
        openingCurve = Cubic(0.22f, 0.85f, 0.30f, 1.0f), closingCurve = Cubic(0.22f, 0.85f, 0.30f, 1.0f));

    fun defaultOpenInterpolator(): Interpolator = openingCurve.interpolator()
    fun defaultCloseInterpolator(): Interpolator = closingCurve.interpolator()

    internal fun copyCurve(opening: Boolean, out: FloatArray) {
        val curve = if (opening) openingCurve else closingCurve
        out[0] = curve.x1
        out[1] = curve.y1
        out[2] = curve.x2
        out[3] = curve.y2
    }

    companion object {
        val DEFAULT: MotionStyle = FLIPPING_TILE_PRO
        val ALL: List<MotionStyle> = entries
        val ordered: List<MotionStyle> get() = ALL
        val NAMES: Set<String> = entries.mapTo(HashSet()) { it.name }

        fun fromId(id: Int): MotionStyle = entries.getOrNull(id) ?: DEFAULT

        fun fromNameOrNull(raw: String?): MotionStyle? {
            if (raw.isNullOrBlank()) return null
            val key = raw.trim().uppercase()
            entries.firstOrNull { it.name == key }?.let { return it }
            // Smooth migration for removed or legacy symbolic names:
            // TRADITIONAL_PRO -> TRADITIONAL, MODERN_PRO -> MODERN, FLYING_TILES -> FLIPPING_TILE_PRO.
            return when (key) {
                "TRADITIONAL_PRO", "ANCHOR", "OPEN_ANCHOR", "ZOOM" -> TRADITIONAL
                "MODERN_PRO", "ICON", "OPEN_ICON", "DIRECT", "OPEN_DIRECT", "FOLLOW" -> MODERN
                "CENTER", "OPEN_CENTER", "CLOSE_SCALE", "SHRINK" -> CENTER_SCALE
                "RISE", "OPEN_RISE", "SLIDE", "CLOSE_SLIDE", "DROP" -> VERTICAL_SLIDE
                "FLYING_TILES", "TURNSTILE", "CASCADE", "FLIP", "OPEN_FLIP" -> FLIPPING_TILE_PRO
                else -> null
            }
        }

        /** Smooth migration from pre-refactor numeric `motion.open` (0..7). */
        fun fromLegacyOpen(legacyOpen: Int): MotionStyle = when (legacyOpen) {
            0 -> CENTER_SCALE
            1 -> VERTICAL_SLIDE
            2 -> MODERN
            3 -> TRADITIONAL
            4 -> MODERN
            5, 6 -> FLIPPING_TILE
            7 -> FLIPPING_TILE_PRO
            else -> DEFAULT
        }

        /** Smooth migration from pre-refactor numeric `motion.close` (0..7) + `motion.follow`. */
        fun fromLegacyClose(legacyClose: Int, legacyFollow: Boolean): MotionStyle = when {
            legacyClose == 2 || legacyClose == 3 -> MODERN
            legacyClose == 4 -> CENTER_SCALE
            legacyClose == 5 -> VERTICAL_SLIDE
            legacyClose == 6 -> FLIPPING_TILE
            legacyClose == 7 -> FLIPPING_TILE_PRO
            legacyFollow -> MODERN
            legacyClose == 0 -> VERTICAL_SLIDE
            else -> CENTER_SCALE
        }
    }
}
