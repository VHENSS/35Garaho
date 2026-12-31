package zes.grh.core.theme

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Shared, theme-aware focus highlight for secondary dialogs, menus, pickers and lists.
 *
 * The old screens mixed hard-coded black-alpha fills (for example 0x1A000000) with the
 * accent colour. On a dark dialog surface those values are nearly indistinguishable.
 * Every secondary surface should instead use [palette] / [applyRow] / [focusDrawable]:
 *
 *  - DARK surfaces: a lifted fill blended 42–60% toward a contrast-boosted accent plus a
 *    crisp 2 dp accent border and a content colour chosen for WCAG contrast. The result is
 *    always opaque and at least 2.0:1 against the dialog surface.
 *  - LIGHT surfaces: a restrained 20% accent tint with a contrast-safe accent border and
 *    ordinary ink content; still clearly distinguishable without looking like a selected tab.
 *
 * The row corner radius is derived from the shared Window Corner Radius (see
 * [zes.grh.ui.settings.DialogCorners]) and capped at half the row height, so a 0 dp window
 * yields square focus rows, 12 dp yields soft rounded rows and large values never produce a
 * broken pill-corner mismatch.
 */
internal data class DialogFocusPalette(
    val surface: Int,
    val fill: Int,
    val border: Int,
    val content: Int,
    val indicator: Int,
    val unfocusedContent: Int,
    val dark: Boolean
)

internal object DialogFocus {
    const val MIN_DARK_FILL_CONTRAST = 2.0
    const val MIN_DARK_BORDER_CONTRAST = 3.0
    const val MIN_TEXT_CONTRAST = 4.5

    // sRGB primaries used by the contrast calculations.
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()

    private fun channel(component: Int): Double {
        val c = component.coerceIn(0, 255) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** WCAG relative luminance, 0 (black) .. 1 (white). */
    fun luminance(color: Int): Double {
        val r = channel((color ushr 16) and 0xFF)
        val g = channel((color ushr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG contrast ratio (1..21). */
    fun contrastRatio(a: Int, b: Int): Double {
        val l1 = luminance(a)
        val l2 = luminance(b)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /** Per-channel sRGB blend; fraction 0 returns base, 1 returns over. */
    fun blend(base: Int, over: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        fun mix(shift: Int): Int {
            val b = (base ushr shift) and 0xFF
            val o = (over ushr shift) and 0xFF
            return (b + (o - b) * f + 0.5f).toInt().coerceIn(0, 255) shl shift
        }
        return (0xFF shl 24) or mix(16) or mix(8) or mix(0)
    }

    /** Returns [color] when it meets [minimum] against [background], otherwise pushes it toward white/black. */
    fun ensureContrast(color: Int, background: Int, minimum: Double = 3.0): Int {
        if (contrastRatio(color, background) >= minimum) return color
        val bgLum = luminance(background)
        val target = if (bgLum < 0.45) WHITE else BLACK
        var best = color
        for (step in 1..20) {
            val candidate = blend(color, target, step / 20f)
            best = candidate
            if (contrastRatio(candidate, background) >= minimum) return candidate
        }
        return best
    }

    /** Text/icon colour with the strongest contrast against [background], preferring the given ink. */
    fun contentOn(background: Int, preferred: Int): Int {
        if (contrastRatio(preferred, background) >= MIN_TEXT_CONTRAST) return preferred
        return if (contrastRatio(WHITE, background) >= contrastRatio(BLACK, background)) WHITE else BLACK
    }

    fun isDarkSurface(surface: Int): Boolean = luminance(surface) < 0.34

    fun palette(surface: Int, accent: Int, ink: Int, dark: Boolean = isDarkSurface(surface)): DialogFocusPalette {
        val baseFill = blend(surface, accent, if (dark) 0.42f else 0.20f)
        val fill = if (dark) {
            var candidate = baseFill
            if (contrastRatio(candidate, surface) < MIN_DARK_FILL_CONTRAST) {
                // Lift the tint further toward the accent; keep moving toward white only if
                // the theme accent itself is too dark to produce a distinct dark-mode row.
                candidate = blend(surface, accent, 0.60f)
                if (contrastRatio(candidate, surface) < MIN_DARK_FILL_CONTRAST) {
                    candidate = ensureContrast(candidate, surface, MIN_DARK_FILL_CONTRAST)
                }
            }
            candidate
        } else baseFill
        val border = ensureContrast(
            accent, if (dark) surface else fill,
            if (dark) MIN_DARK_BORDER_CONTRAST else 2.4
        )
        val content = contentOn(fill, ink)
        val indicator = ensureContrast(accent, fill, if (dark) 3.0 else 2.4)
        return DialogFocusPalette(
            surface = surface,
            fill = fill,
            border = border,
            content = content,
            indicator = indicator,
            unfocusedContent = ink,
            dark = dark
        )
    }

    /** Builds the shared focus row/card background; 0 dp produces sharp square corners. */
    fun focusDrawable(palette: DialogFocusPalette, cornerPx: Float, borderPx: Float, unfocused: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(if (unfocused) Color.TRANSPARENT else palette.fill)
            cornerRadius = cornerPx.coerceAtLeast(0f)
            if (!unfocused) setStroke(max(1, borderPx.toInt()), palette.border)
        }

    /**
     * API-21+ zero-allocation restrained MD2 row focus drawable:
     * paints a subtle tonal wash across the row plus a crisp vertical accent bar on the start edge.
     */
    internal class Md2FocusBarDrawable(
        washColor: Int,
        barColor: Int,
        private val barWidthPx: Int,
        private val barInsetStartPx: Int,
        private val barInsetVerticalPx: Int
    ) : android.graphics.drawable.Drawable() {
        private val washPaint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.FILL
            color = washColor
        }
        private val barPaint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.FILL
            color = barColor
        }

        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            if (b.isEmpty) return
            canvas.drawRect(b, washPaint)
            val top = (b.top + barInsetVerticalPx).coerceAtMost(b.bottom)
            val bottom = (b.bottom - barInsetVerticalPx).coerceAtLeast(top)
            val left = b.left + barInsetStartPx
            val right = (left + barWidthPx).coerceAtMost(b.right)
            if (right > left && bottom > top) {
                canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), barPaint)
            }
        }

        override fun setAlpha(alpha: Int) {
            washPaint.alpha = alpha
            barPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            washPaint.colorFilter = colorFilter
            barPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * Applies the unified restrained Material Design 2 focus state to one secondary-dialog row:
     * subtle `8%–13%` accent tonal wash + crisp `2.5dp` left accent bar, ZERO thick outline border
     * and ZERO rounded pill capsule. Unfocused rows stay flat (`baseUnfocusedColor`, normally
     * transparent) with high-contrast neutral ink.
     */
    fun applyRow(
        view: View,
        focused: Boolean,
        palette: DialogFocusPalette,
        cornerPx: Float,
        density: Float,
        baseUnfocusedColor: Int = Color.TRANSPARENT,
        showBar: Boolean = false
    ) {
        if (focused) {
            val barColor = palette.indicator
            val washAlpha = if (palette.dark) 38 else 24
            val washColor = (washAlpha shl 24) or (barColor and 0x00FFFFFF)
            val barWidthPx = if (showBar) max(2, (2.5f * density + 0.5f).toInt()) else 0
            val vInsetPx = max(0, (5f * density + 0.5f).toInt())
            view.background = Md2FocusBarDrawable(washColor, barColor, barWidthPx, 0, vInsetPx)
        } else {
            view.background = if (baseUnfocusedColor == Color.TRANSPARENT) null
            else android.graphics.drawable.ColorDrawable(baseUnfocusedColor)
        }
        if (view is TextView) {
            view.setTextColor(palette.unfocusedContent)
        }
    }

    /** Compact text colour for a secondary-button label rendered over the focus fill. */
    fun buttonContent(surface: Int, accent: Int, ink: Int, dark: Boolean = isDarkSurface(surface)): Int =
        palette(surface, accent, ink, dark).content

    /**
     * Strips Android's native View focus highlight / selector / foreground / stateListAnimator
     * from custom keypad-managed rows and containers so non-touch devices (e.g. KYF42 Android 10)
     * never paint a stray OS grey focus block behind row 0 alongside the app's custom focus state.
     *
     * Call AFTER `setOnClickListener` (which can otherwise restore `FOCUSABLE_AUTO` on API 26+).
     */
    fun stripNativeFocus(view: View) {
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        if (android.os.Build.VERSION.SDK_INT >= 26) view.defaultFocusHighlightEnabled = false
        if (android.os.Build.VERSION.SDK_INT >= 23) view.foreground = null
        view.stateListAnimator = null
        view.isSelected = false
        view.isActivated = false
        view.isPressed = false
        if (view is android.widget.AbsListView) {
            view.selector = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        }
    }

    /** Blocks descendant native input focus on keypad-managed list/scroll containers. */
    fun blockDescendantFocus(group: android.view.ViewGroup) {
        group.descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
        stripNativeFocus(group)
    }
}
