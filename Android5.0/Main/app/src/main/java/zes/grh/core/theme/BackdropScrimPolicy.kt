package zes.grh.core.theme

import android.content.SharedPreferences

/**
 * Pure-JVM policy for the Home & Drawer backdrop lightness/darkness control.
 *
 * `visual.backdropTone` selects the scrim polarity over a wallpaper or blur backdrop while the
 * existing `visual.wallDim` (0..100) is reused unchanged as the scrim depth. AUTO derives the
 * polarity from the resolved text ink: light text gets a dark scrim, dark text gets a light
 * scrim. Defaults (AUTO + depth 0) reproduce today's look: no new scrim, and the legacy
 * dark-wallpaper fallback still runs for a system wallpaper + dark Home.
 *
 * Only `Visuals.background()` paints this scrim. Internal-UI backdrops
 * (`InternalBackdropPolicy` / `BackdropBlurCache`) stay owned by their existing policy, and
 * `UiAccent` is never involved.
 */
object BackdropScrimPolicy {
    const val KEY_TONE = "visual.backdropTone"

    const val MODE_AUTO = 0
    const val MODE_LIGHTEN = 1
    const val MODE_DARKEN = 2
    const val MODE_MIN = MODE_AUTO
    const val MODE_MAX = MODE_DARKEN
    const val DEFAULT_MODE = MODE_AUTO

    /** Legacy darkening fallback that used to live in `Visuals.background()` when wallDim == 0. */
    const val LEGACY_DARK_FALLBACK: Int = 0x8C000000.toInt()

    private const val SCRIM_WHITE = 0xFFFFFF
    private const val SCRIM_BLACK = 0x000000

    /** At/above this luminance the resolved text counts as light -> dark scrim. */
    const val LIGHT_TEXT_LUMINANCE = 0.4

    val MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_backdrop_tone_auto",
        "settings_v2_backdrop_tone_light",
        "settings_v2_backdrop_tone_dark"
    )

    fun normalizeMode(raw: Int): Int =
        if (raw in MODE_MIN..MODE_MAX) raw else DEFAULT_MODE

    fun modeLabelKey(mode: Int): String =
        MODE_LABEL_KEYS.getOrElse(normalizeMode(mode)) { MODE_LABEL_KEYS[0] }

    fun tone(p: SharedPreferences): Int =
        normalizeMode(runCatching { p.getInt(KEY_TONE, DEFAULT_MODE) }.getOrDefault(DEFAULT_MODE))

    fun setTone(p: SharedPreferences, value: Int): Int {
        val clean = normalizeMode(value)
        p.edit().putInt(KEY_TONE, clean).apply()
        return clean
    }

    fun nextTone(p: SharedPreferences, dir: Int): Int {
        val size = MODE_MAX - MODE_MIN + 1
        val next = MODE_MIN + (((tone(p) - MODE_MIN) + dir) % size + size) % size
        return setTone(p, next)
    }

    /**
     * Tone applies to every wallpaper backdrop plus a Glass blur backdrop even when the Glass
     * theme has no wallpaper (a generated gradient is blurred by `Backdrop.create`).
     */
    fun applies(hasWallpaper: Boolean, glassBlur: Boolean): Boolean = hasWallpaper || glassBlur

    /**
     * Scrim polarity as an opaque RGB tint: LIGHTEN -> white, DARKEN -> black, AUTO -> dark for
     * light resolved text (so the text stays readable) and white for dark resolved text.
     */
    fun tint(tone: Int, textInk: Int): Int = when (normalizeMode(tone)) {
        MODE_LIGHTEN -> SCRIM_WHITE
        MODE_DARKEN -> SCRIM_BLACK
        else -> if (DialogFocus.luminance(textInk) >= LIGHT_TEXT_LUMINANCE) SCRIM_BLACK else SCRIM_WHITE
    }

    fun alphaForDepth(depthPct: Int): Int =
        depthPct.coerceIn(0, 100) * 255 / 100

    /**
     * Full-screen scrim to draw over the composited Home/Drawer backdrop, or 0 when nothing
     * should be drawn.
     *
     * @param systemWallpaper true for `Material.source == 1` only (the legacy fallback was
     *                        never applied to custom source 2 backdrops).
     * @param darkTheme       resolved Home polarity is DARK.
     */
    fun scrim(
        tone: Int,
        depthPct: Int,
        textInk: Int,
        hasWallpaper: Boolean,
        systemWallpaper: Boolean,
        glassBlur: Boolean,
        darkTheme: Boolean
    ): Int {
        if (!applies(hasWallpaper, glassBlur)) return 0
        val depth = depthPct.coerceIn(0, 100)
        if (depth > 0) {
            return (alphaForDepth(depth) shl 24) or tint(tone, textInk)
        }
        // Depth 0 keeps the historical dark system-wallpaper fallback, but an explicit
        // LIGHTEN/DARKEN polarity opts out of that fallback.
        return if (normalizeMode(tone) == MODE_AUTO && hasWallpaper && systemWallpaper && darkTheme) {
            LEGACY_DARK_FALLBACK
        } else 0
    }
}
