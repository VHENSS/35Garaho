package zes.grh.core

import android.content.SharedPreferences

/**
 * Lock screen mask/veil policy (Feature #1).
 *
 * The old build always painted a scrim over the lock page — and on a light theme that
 * scrim was a pale white wash (0x4DFFFFFF) that tinted custom wallpapers. The mask is
 * now an explicit, per-user choice: switch (on/off), opacity 0–100 and any ARGB colour.
 * When the switch is off or opacity is 0, [alpha] returns 0 so [ze.tab.ui.launcher.LockScreen]
 * draws no rectangle at all and the wallpaper stays 100 % untouched.
 */
object LockMask {
    const val ENABLED_KEY = "lock.maskEnabled"
    const val OPACITY_KEY = "lock.maskOpacity"
    const val COLOR_KEY = "lock.maskColor"
    const val DEFAULT_ENABLED = true
    const val DEFAULT_OPACITY = 30
    const val DEFAULT_COLOR = 0xFF000000.toInt()

    fun enabled(p: SharedPreferences): Boolean = p.getBoolean(ENABLED_KEY, DEFAULT_ENABLED)
    fun opacity(p: SharedPreferences): Int = p.getInt(OPACITY_KEY, DEFAULT_OPACITY).coerceIn(0, 100)
    fun color(p: SharedPreferences): Int = p.getInt(COLOR_KEY, DEFAULT_COLOR)

    /** Final scrim alpha (0–255). Zero means "draw nothing over the wallpaper". */
    fun alpha(enabled: Boolean, opacity: Int): Int = if (!enabled) 0 else opacity.coerceIn(0, 100) * 255 / 100

    /** ARGB paint colour ready for the scrim; alpha 0 means the caller must skip drawing. */
    fun paintColor(p: SharedPreferences): Int {
        val a = alpha(enabled(p), opacity(p))
        return if (a <= 0) 0 else (color(p) and 0x00FFFFFF) or (a shl 24)
    }
}
