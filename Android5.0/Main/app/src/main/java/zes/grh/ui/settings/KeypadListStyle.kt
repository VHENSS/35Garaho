package zes.grh.ui.settings

import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.ThemePolarity
import zes.grh.garaho.Md2RowFocus
import zes.grh.ui.launcher.Home
import kotlin.math.roundToInt

/**
 * Shared visual language for the keypad-first Backup Center and Presets screens.
 *
 * Mirrors the live App UI polarity, window corner radius and high-contrast [DialogFocus]
 * palette used by the other keypad-first editors, so a dark / light / light-grey theme and
 * 0..32 dp window corners are respected without any touch-only widgets.
 */
internal class KeypadListStyle(val home: Home) {
    val density: Float = home.resources.displayMetrics.density
    fun dp(n: Int): Int = (n * density).roundToInt()

    private val sysNight: Boolean = (home.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val uiTokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(home.p, sysNight)
    val surface: Int = uiTokens.surface
    val ink: Int = uiTokens.ink
    val dark: Boolean = uiTokens.dark
    val accent: Int = uiTokens.accent
    val palette: DialogFocusPalette = DialogFocus.palette(surface, accent, ink, dark)
    val dangerPalette: DialogFocusPalette = DialogFocus.palette(surface, 0xFFDC2626.toInt(), ink, dark)
    val accentText: Int = uiTokens.accent
    val dangerText: Int = DialogFocus.ensureContrast(0xFFEF4444.toInt(), surface, 4.5)
    val secondary: Int = uiTokens.secondaryInk
    val dim: Int = uiTokens.mutedInk
    val focusCorner: Float = minOf(DialogCorners.radiusPx(home.p, density), dp(40) * 0.5f)
    val cardCorner: Float = minOf(DialogCorners.radiusPx(home.p, density), dp(12).toFloat())
    val cardFill: Int = DialogFocus.blend(surface, ink, if (dark) 0.08f else 0.03f)
    val cardBorder: Int = DialogFocus.blend(surface, ink, if (dark) 0.18f else 0.12f)

    fun typeface(bold: Boolean = false): Typeface =
        if (bold) Typeface.create(FontManager.current, Typeface.BOLD) else FontManager.current

    fun title(text: CharSequence, size: Float = 18f): TextView = TextView(home).apply {
        this.text = text
        textSize = size
        setTextColor(ink)
        typeface = typeface(true)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    fun status(text: CharSequence = ""): TextView = TextView(home).apply {
        this.text = text
        textSize = 12f
        typeface = typeface(false)
        setTextColor(accentText)
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(8), 0, 0, 0)
    }

    fun body(text: CharSequence, size: Float = 13f, color: Int = ink): TextView = TextView(home).apply {
        this.text = text
        textSize = size
        typeface = typeface(false)
        setTextColor(color)
        setLineSpacing(0f, 1.1f)
    }

    fun note(text: CharSequence, color: Int = dim): TextView = TextView(home).apply {
        this.text = text
        textSize = 11.5f
        typeface = typeface(false)
        setTextColor(color)
        setPadding(dp(10), dp(3), dp(10), dp(5))
        setLineSpacing(0f, 1.12f)
    }

    fun section(text: CharSequence): TextView = TextView(home).apply {
        this.text = text
        textSize = 11.5f
        typeface = typeface(true)
        setTextColor(accentText)
        setPadding(dp(10), dp(10), dp(10), dp(4))
    }

    /**
     * Restrained MD2 row focus (tonal wash + 2.5dp left accent bar, zero pill/border).
     * Used by the Backup & Presets surfaces; other legacy editors may still call
     * [DialogFocus.applyRow] directly with their own corner policy.
     */
    fun applyFocus(row: android.view.View, focused: Boolean) {
        Md2RowFocus.apply(row, focused, surface, accent, density)
    }

    fun marker(focused: Boolean): String = if (focused) "▸" else ""

}
