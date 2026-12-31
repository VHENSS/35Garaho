package zes.grh.garaho

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.core.graphics.ColorUtils
import zes.grh.core.theme.DialogFocus

/**
 * Small, shared restrained-MD2 vocabulary for the dedicated panels.
 *
 * The Settings hub already owns the type scale ([UiTypography]) and contrast helpers
 * ([DialogFocus]). These panel tokens add only what the four special screens share:
 * light `#F5F6F8` / dark `#1E1F22` tonal fills, a flat accent wash for focus/active state
 * and a hairline-thin, hand-drawn slider track that uses the app accent instead of the
 * platform teal.
 */
internal object Md2PanelStyle {
    /** MD2 small-tile corner. Deliberately tiny — these are not floating cards. */
    const val TILE_CORNER_DP = 4f

    fun dark(surface: Int): Boolean = DialogFocus.isDarkSurface(surface)

    fun mutedInk(surface: Int, ink: Int, fraction: Float = 0.62f): Int =
        DialogFocus.ensureContrast(DialogFocus.blend(surface, ink, fraction), surface, DialogFocus.MIN_TEXT_CONTRAST)

    fun neutralTone(surface: Int): Int = if (dark(surface)) 0xFF1E1F22.toInt() else 0xFFF5F6F8.toInt()

    /** Strong = focused tile; restrained = focused full-width slider/settings row. */
    fun focusTone(surface: Int, accent: Int, strong: Boolean): Int =
        ColorUtils.setAlphaComponent(accent, when {
            dark(surface) -> if (strong) 72 else 41
            else -> if (strong) 56 else 31
        })

    fun activeTone(surface: Int, accent: Int): Int =
        ColorUtils.setAlphaComponent(accent, if (dark(surface)) 44 else 28)

    fun focusBlendFraction(surface: Int, strong: Boolean): Float =
        when {
            strong -> if (dark(surface)) 72f / 255f else 56f / 255f
            else -> if (dark(surface)) 41f / 255f else 31f / 255f
        }

    /** Contrast-safe accent text/icon colour on a tonal wash. */
    fun accentOnTone(surface: Int, accent: Int, strong: Boolean): Int =
        DialogFocus.ensureContrast(accent, DialogFocus.blend(surface, accent, focusBlendFraction(surface, strong)),
            DialogFocus.MIN_TEXT_CONTRAST)

    fun fill(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = radiusPx.coerceAtLeast(0f)
        setColor(color)
    }
}

/**
 * Flat 4dp slider/progress track. Hand-drawn for two reasons: the platform horizontal
 * `ProgressBar` brings its own teal accent and a 16dp-tall 9-patch, both wrong for the
 * 320dp MD2 panels; and stepping must repaint without allocating in `onDraw`.
 */
internal class Md2SlimBar(context: Context) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val trackRect = RectF()
    private val fillRect = RectF()

    /** 0..1 fill fraction. */
    var fraction: Float = 0f
        set(value) {
            val next = value.coerceIn(0f, 1f)
            if (next != field) {
                field = next
                invalidate()
            }
        }

    var trackColor: Int = 0
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    var fillColor: Int = 0
        set(value) {
            if (value != field) {
                field = value
                invalidate()
            }
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = h * 0.5f
        if (trackColor != 0) {
            trackRect.set(0f, 0f, w, h)
            trackPaint.color = trackColor
            canvas.drawRoundRect(trackRect, radius, radius, trackPaint)
        }
        if (fraction > 0f && fillColor != 0) {
            val end = (w * fraction).coerceAtLeast(h).coerceAtMost(w)
            fillRect.set(0f, 0f, end, h)
            fillPaint.color = fillColor
            canvas.drawRoundRect(fillRect, radius, radius, fillPaint)
        }
    }
}
