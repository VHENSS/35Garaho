package zes.grh.garaho

import android.content.SharedPreferences
import android.graphics.Color
import zes.grh.core.theme.ThemePolarity

/**
 * Status-bar icon polarity & immersive/surface-matched status-bar color policy:
 *  0 AUTO  – dark icons on light surfaces, light icons on dark surfaces (default)
 *  1 DARK  – force dark icons (manual inversion)
 *  2 LIGHT – force light icons
 *
 * Used by Home's bar policy and every [zes.grh.core.keypad.KeypadDialog] window.
 * On API 23–29 this maps to `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR`; on API 30+ it uses
 * `WindowInsetsControllerCompat.isAppearanceLightStatusBars`.
 *
 * Immersive behavior (verified on KYF42 Android 10):
 *  - Home is truly edge-to-edge: status bar is `Color.TRANSPARENT` and the desktop background
 *    or wallpaper extends underneath it. Light surfaces use dark icons; dark surfaces use light
 *    icons via `AUTO` (or the manual `DARK_ICONS` / `LIGHT_ICONS` modes).
 *  - Full-screen dialogs on AOSP match their own surface (`#FFFFFF` / `#121212` / theme surface);
 *    on KYF42 keypad windows, where white-only status icons cannot be inverted reliably, a
 *    harmonious slate bar is still used for light surfaces so icons remain readable.
 *  - Home never uses the old fixed slate tint (`OEM_CONTRAST_BAR_COLOR`); that was the
 *    fake-immersive grey band seen in light mode. The constant remains only for compatibility.
 */
internal object StatusBarIconPolicy {
    const val AUTO = 0
    const val DARK_ICONS = 1
    const val LIGHT_ICONS = 2
    const val DEFAULT = AUTO

    /** Soft translucent slate scrim for Light Home on OEMs with white-only status icons. */
    const val OEM_CONTRAST_BAR_COLOR: Int = 0xCC5F686D.toInt()
    /** Harmonious slate grey matching KYF42's Light Grey / OEM bottom bar (replaces stark black slab). */
    const val OEM_LIGHT_SURFACE_BAR_COLOR: Int = ThemePolarity.KYF42_SOFTKEY_BAR_BG
    /** Legacy constant alias kept for source compatibility with older tests/callers. */
    const val OEM_SOLID_BAR_COLOR: Int = OEM_LIGHT_SURFACE_BAR_COLOR

    fun mode(prefs: SharedPreferences): Int {
        val raw = prefs.getInt(SettingsModel.KEY_STATUS_BAR_ICON_MODE, DEFAULT)
        return if (raw == AUTO || raw == DARK_ICONS || raw == LIGHT_ICONS) raw else DEFAULT
    }

    fun setMode(prefs: SharedPreferences, mode: Int) {
        prefs.edit().putInt(SettingsModel.KEY_STATUS_BAR_ICON_MODE, mode.coerceIn(0, 2)).apply()
    }

    /** Pure mode resolution for callers that already hold the validated mode (Home policy). */
    fun darkIcons(iconMode: Int, autoLightSurface: Boolean): Boolean = when (iconMode) {
        DARK_ICONS -> true
        LIGHT_ICONS -> false
        else -> autoLightSurface
    }

    /** True means request dark (black) status-bar icons. */
    fun darkIcons(prefs: SharedPreferences, autoLightSurface: Boolean): Boolean =
        darkIcons(mode(prefs), autoLightSurface)

    /**
     * Resolves the immersive / surface-matched status bar background color:
     * - Standard Android ROMs: dialogs match [surfaceColor] seamlessly (`#FFFFFF` / `#121212` / `#5F686D`),
     *   Home stays [Color.TRANSPARENT] edge-to-edge.
     * - Kyocera OEM (hardware-locked white status icons): matches [surfaceColor] / [Color.TRANSPARENT]
     *   when light icons are requested, and applies [OEM_LIGHT_SURFACE_BAR_COLOR] (`#5F686D`) /
     *   [OEM_CONTRAST_BAR_COLOR] (`#CC5F686D`) when dark icons are requested over a light surface so
     *   white icons stay razor-sharp without any harsh black block.
     */
    fun statusBarColor(
        prefs: SharedPreferences,
        autoLightSurface: Boolean,
        oemLockedWhiteIcons: Boolean,
        isDialogSurface: Boolean = false,
        surfaceColor: Int = if (autoLightSurface) Color.WHITE else 0xFF121212.toInt()
    ): Int {
        val cleanSurface = if (surfaceColor != Color.TRANSPARENT) (surfaceColor or 0xFF000000.toInt())
        else if (autoLightSurface) Color.WHITE else 0xFF121212.toInt()
        // Home is truly edge-to-edge: the desktop background / wallpaper extends through the
        // status-bar area (no fixed tint band), and icon polarity follows the surface.
        if (!isDialogSurface) return Color.TRANSPARENT
        // Dialogs: AOSP matches the surface and lets dark icons show through. On KYF42 the
        // white-only icons cannot be inverted. Status-bar style decides the option:
        //  true immersive: transparent native bar; shadow: + soft gradient for light glyphs;
        //  pseudo: native opaque page-colour block; custom: opaque chosen/followed colour.
        val lightDialogSurface = luminanceArgb(cleanSurface) > 0.5
        val requestedDark = darkIcons(prefs, autoLightSurface)
        val actualLightIcons = if (oemLockedWhiteIcons) true else !requestedDark
        val style = SettingsModel.statusBarStyle(prefs)
        // True Immersive (style 0): completely transparent native status bar on dialogs as well;
        // never substitute an opaque fallback slate block or solid colour band.
        if (style == SettingsModel.STATUS_BAR_IMMERSIVE) return Color.TRANSPARENT
        val shadowOn = SettingsModel.statusBarShadowEnabled(prefs)
        if (style == SettingsModel.STATUS_BAR_CUSTOM && !SettingsModel.statusBarFollowDesktop(prefs)) {
            val custom = SettingsModel.statusBarCustomColor(prefs)
            if (luminanceArgb(custom) > 0.5 && actualLightIcons && shadowOn) return Color.TRANSPARENT
            return custom
        }
        val pageBlock = style == SettingsModel.STATUS_BAR_PSEUDO ||
            (style == SettingsModel.STATUS_BAR_CUSTOM && SettingsModel.statusBarFollowDesktop(prefs))
        if (lightDialogSurface && actualLightIcons && shadowOn) return Color.TRANSPARENT
        if (pageBlock) return cleanSurface
        return if (oemLockedWhiteIcons && requestedDark && lightDialogSurface)
            OEM_LIGHT_SURFACE_BAR_COLOR else cleanSurface
    }

    private fun luminanceArgb(color: Int): Double {
        fun linear(channel: Int): Double {
            val c = channel / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear((color shr 16) and 0xFF) +
            0.7152 * linear((color shr 8) and 0xFF) + 0.0722 * linear(color and 0xFF)
    }
}
