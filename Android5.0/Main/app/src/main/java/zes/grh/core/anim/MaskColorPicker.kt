package zes.grh.core.anim

import android.app.Activity
import android.content.SharedPreferences
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.theme.Material
import zes.grh.garaho.KeypadColorEditor
import java.util.Locale

/**
 * Transition Mask & Theme Color Picker facade for 35Garaho.
 * Delegates all color editing to the 100% keypad-operable [KeypadColorEditor]
 * (RGB + Alpha + Hex with physical-key A-F selector, Before/After preview,
 * Follow Current Theme, Reset Default, and Recent Colors; 2D color wheel removed).
 */
internal object MaskColorPicker {
    internal data class Preset(val labelRes: Int, val color: Int)

    /** Exact Light, Dark, and per-theme surface color presets matched from [Material]. */
    val PRESETS: List<Preset> = listOf(
        Preset(R.string.motion_color_preset_light, 0xFFF7F8FA.toInt()),
        Preset(R.string.motion_color_preset_dark, 0xFF121417.toInt()),
        Preset(R.string.motion_color_preset_flat_light, 0xFFFAFAFA.toInt()),
        Preset(R.string.motion_color_preset_flat_dark, 0xFF1C1F24.toInt()),
        Preset(R.string.motion_color_preset_neo_light, 0xFFE4E7EC.toInt()),
        Preset(R.string.motion_color_preset_neo_dark, 0xFF141518.toInt()),
        Preset(R.string.motion_color_preset_glass_light, 0xFFEAF1F4.toInt()),
        Preset(R.string.motion_color_preset_glass_dark, 0xFF171E28.toInt()),
        Preset(R.string.motion_color_preset_dynamic_light, 0xFFF6F9FE.toInt()),
        Preset(R.string.motion_color_preset_dynamic_dark, 0xFF1A1D24.toInt())
    )

    /** Parse `#RRGGBB`, `RRGGBB`, `#AARRGGBB`, or `AARRGGBB`; returns null on invalid input. */
    fun parseHex(raw: String): Int? {
        val clean = raw.trim().removePrefix("#")
        if (clean.length != 6 && clean.length != 8) return null
        val parsed = clean.toLongOrNull(16) ?: return null
        return if (clean.length == 6) {
            (parsed.toInt() and 0x00FFFFFF) or 0xFF000000.toInt()
        } else {
            parsed.toInt()
        }
    }

    /** Format ARGB color to `#RRGGBB` (or `#AARRGGBB` if non-opaque alpha is set). */
    fun formatHex(color: Int): String {
        val a = (color ushr 24) and 0xFF
        return if (a == 255) {
            String.format(Locale.US, "#%06X", color and 0x00FFFFFF)
        } else {
            String.format(Locale.US, "#%08X", color)
        }
    }

    fun show(
        activity: Activity,
        prefs: SharedPreferences,
        initialStoredColor: Int,
        themeFallbackColor: Int,
        onCommit: (storedColor: Int) -> Unit
    ) {
        val d = activity.resources.displayMetrics.density
        val mat = Material(prefs, d, activity)
        val dark = ColorUtils.calculateLuminance(mat.ink) > 0.45
        val surfaceBg = if (dark) 0xFF171A20.toInt() else 0xFFFCFCFE.toInt()
        val keyConfig = KeyConfig(prefs)
        val initial = if (initialStoredColor == MotionSpec.FOLLOW_THEME_COLOR) 0 else initialStoredColor
        KeypadColorEditor(
            activity = activity,
            prefs = prefs,
            keyConfig = keyConfig,
            title = activity.getString(R.string.motion_mask_color),
            initialColor = initial,
            defaultColor = themeFallbackColor or 0xFF000000.toInt(),
            allowAlpha = true,
            allowFollowTheme = true,
            surfaceColor = surfaceBg,
            inkColor = mat.ink,
            accentColor = mat.accent,
            onCommit = { chosen ->
                onCommit(if (chosen == 0) MotionSpec.FOLLOW_THEME_COLOR else chosen)
            }
        ).show()
    }
}
