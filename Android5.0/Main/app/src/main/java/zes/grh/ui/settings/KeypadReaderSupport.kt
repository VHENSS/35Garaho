package zes.grh.ui.settings

import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.garaho.GarahoPermissionsScreen
import zes.grh.garaho.Md2RowFocus
import zes.grh.ui.launcher.Home
import kotlin.math.roundToInt

/**
 * Shared colours, type and row-focus tokens for the keypad Guide/Overview/About readers.
 *
 * The readers resolve the unified internal UI [InternalBackdropPolicy] token snapshot so
 * Solid Light (`#FFFFFF`), Solid Dark (`#121212`), and Follow Home Background (blurred
 * backdrop + Black/White text polarity + native status-bar inversion) stay atomic with
 * Settings, Permissions & Diagnostics and the other keypad editors. Rows are flat: focus is
 * the restrained MD2 tonal wash + 2.5dp start-edge accent bar ([Md2RowFocus] /
 * [DialogFocus.Md2FocusBarDrawable]); there are no cards, outlines, rules or pills.
 */
internal class KeypadReaderStyle(val home: Home) {
    val density: Float = home.resources.displayMetrics.density
    fun dp(n: Int): Int = (n * density).roundToInt()

    private val prefs = home.p
    private val sysNight: Boolean =
        (home.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    private val tokens: InternalBackdropPolicy.Tokens =
        InternalBackdropPolicy.resolveTokens(prefs, sysNight)

    val surface: Int = tokens.surface
    val ink: Int = tokens.ink
    val accent: Int = tokens.accent
    val dark: Boolean = tokens.dark
    val followHome: Boolean = tokens.followHome
    /** Opaque page surface in Solid mode; transparent so the Follow-Home backdrop can show through. */
    val pageBackground: Int = if (tokens.followHome) Color.TRANSPARENT else tokens.surface
    val palette: DialogFocusPalette = DialogFocus.palette(surface, accent, ink, dark)
    val accentText: Int = tokens.accent
    val secondary: Int = tokens.secondaryInk

    fun typeface(bold: Boolean = false, italic: Boolean = false): Typeface {
        val base = FontManager.current ?: Typeface.DEFAULT
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return if (style == Typeface.NORMAL) base else Typeface.create(base, style)
    }

    /**
     * Flat MD2 row focus: a subtle 8–13% accent wash plus the 2.5dp start-edge accent bar.
     * Unfocused rows have no background at all, so prose reads like paper and chapter/action
     * rows are plain rows rather than bordered cards.
     */
    fun applyRowFocus(view: View, focused: Boolean) {
        Md2RowFocus.apply(view, focused, surface, accent, density)
    }
}

/**
 * Keypad-first Permissions & Diagnostics route shared by About and the legacy standalone
 * `PermissionsPanel.show(h)` entry. It reuses the already keypad-operated full-screen
 * [GarahoPermissionsScreen] built for Settings (same caller wiring as
 * `GarahoHomeCoordinator.openPermissionsScreen`), so About never opens the touch `Panel`.
 */
internal fun showKeypadPermissions(home: Home) {
    val style = KeypadReaderStyle(home)
    GarahoPermissionsScreen(
        activity = home,
        keyConfig = KeyConfig(home.p),
        surfaceColor = style.surface,
        inkColor = style.ink,
        accentColor = style.accent
    ) {
        val total = home.model.tiles.count { it.id.startsWith("widget/") }
        val active = home.widgetViews.size
        "$active/$total"
    }.show()
}
