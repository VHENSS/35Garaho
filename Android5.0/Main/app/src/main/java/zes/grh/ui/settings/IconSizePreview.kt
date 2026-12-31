package zes.grh.ui.settings

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.text.TextPaint
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.Visuals
import kotlin.math.min

/**
 * Calm, borderless live WYSIWYG sample stage for icon contour, foreground scale,
 * shadow and label controls.
 *
 * On API 26+ the launcher's own layered [AdaptiveIconDrawable] is unpacked once at
 * construction into unmasked full-bleed background and foreground bitmaps so contour
 * clipping (Circle / Square / Squircle / Rounded / Custom %) and foreground scale
 * (`visual.zoom`) preview accurately with zero allocations inside [onDraw].
 */
internal class IconSizePreview(
    context: Context,
    private val prefs: SharedPreferences,
    private val visuals: Visuals
) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textLocale = Localization.textLocale(context) }
    private val box = RectF()
    private val dest = RectF()
    private val bgRect = RectF()
    private val zoom = RectF()
    private val shape = Path()

    private val sampleBg: Bitmap?
    private val sampleFg: Bitmap?
    private val sample: Bitmap?

    private var labels = true
    private var scale = .39f
    private var labelSp = 15f
    private var radius = 0f
    private var uiInk = 0xFF141619.toInt()
    private var darkUi = false
    private var followHome = false
    private var uniform = false
    private var iconShape = 0
    private var iconCorner = 24
    private var iconZoom = 100

    init {
        var bgBmp: Bitmap? = null
        var fgBmp: Bitmap? = null
        var flatBmp: Bitmap? = null
        runCatching {
            val d = requireNotNull(AppCompatResources.getDrawable(context, R.mipmap.ic_launcher)).mutate()
            if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
                val layerSize = 216
                d.background?.mutate()?.let { bg ->
                    val b = Bitmap.createBitmap(layerSize, layerSize, Bitmap.Config.ARGB_8888)
                    bg.setBounds(0, 0, layerSize, layerSize)
                    bg.draw(Canvas(b))
                    bgBmp = b
                }
                d.foreground?.mutate()?.let { fg ->
                    val b = Bitmap.createBitmap(layerSize, layerSize, Bitmap.Config.ARGB_8888)
                    fg.setBounds(0, 0, layerSize, layerSize)
                    fg.draw(Canvas(b))
                    fgBmp = b
                }
            }
            val bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 192, 192)
            d.draw(Canvas(bmp))
            flatBmp = bmp
        }
        sampleBg = bgBmp
        sampleFg = fgBmp
        sample = flatBmp
        refresh()
    }

    /** Aligns the borderless preview stage with the enclosing MD2 / Follow-Home backdrop tokens. */
    fun applyBackdropTokens(ink: Int, dark: Boolean, followBackdrop: Boolean) {
        uiInk = ink
        darkUi = dark
        followHome = followBackdrop
        invalidate()
    }

    /** Call after the visual settings changed (also from live keypad stepping). */
    fun refresh() {
        labels = visuals.labels
        scale = visuals.iconScale
        labelSp = visuals.labelSp
        radius = visuals.radius
        uniform = prefs.getBoolean("visual.uniform", false)
        iconShape = prefs.getInt("visual.shape", 0)
        iconCorner = prefs.getInt("visual.corner", zes.grh.garaho.FactoryDefaults.ICON_CORNER_PCT)
        iconZoom = prefs.getInt("visual.zoom", 100).coerceIn(50, 140)
        invalidate()
    }

    private fun dp(n: Int) = n * density

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val side = min(min(dp(86), h - dp(10)), w - dp(32)).coerceAtLeast(1f)
        val tileRadius = min(radius, side * .5f).coerceAtLeast(dp(10))
        box.set((w - side) * .5f, (h - side) * .5f, (w + side) * .5f, (h + side) * .5f)

        // Whisper-subtle, borderless tonal mat (no heavy dark sticker box or stroke border).
        val matAlpha = when {
            followHome && darkUi -> 34
            followHome -> 22
            darkUi -> 24
            else -> 13
        }
        matPaint.color = ColorUtils.setAlphaComponent(uiInk, matAlpha)
        c.drawRoundRect(box, tileRadius, tileRadius, matPaint)

        text.typeface = FontManager.current
        text.textAlign = Paint.Align.CENTER
        text.color = uiInk
        text.textSize = min(side * .17f, labelSp * scaled)
        val hasLabel = labels
        val gap = if (hasLabel) min(dp(6), side * .22f) else 0f
        val reserve = if (hasLabel) text.descent() - text.ascent() + gap else 0f
        val iconSide = min(side * scale, maxOf(1f, side * (if (hasLabel) .91f else 1f) - reserve))
        val cx = box.centerX()
        val cy = box.centerY() - reserve * .5f
        dest.set(cx - iconSide * .5f, cy - iconSide * .5f, cx + iconSide * .5f, cy + iconSide * .5f)

        sample?.let { flat ->
            val sidePx = dest.width()
            visuals.drawIconShadow(c, flat, dest)
            if (uniform) {
                shape.rewind()
                when (iconShape) {
                    0 -> shape.addOval(dest, Path.Direction.CW)
                    1 -> shape.addRect(dest, Path.Direction.CW)
                    2 -> shape.addRoundRect(dest, sidePx * .46f, sidePx * .46f, Path.Direction.CW)
                    3 -> shape.addRoundRect(dest, sidePx * .30f, sidePx * .30f, Path.Direction.CW)
                    else -> {
                        val r = sidePx * iconCorner.coerceIn(0, 50) / 100f
                        shape.addRoundRect(dest, r, r, Path.Direction.CW)
                    }
                }
                c.save()
                c.clipPath(shape)
                val bgLayer = sampleBg
                val fgLayer = sampleFg
                if (bgLayer != null && fgLayer != null) {
                    // Official 108dp/72dp = 1.5x canvas so full-bleed background fills every contour cleanly
                    // while visual.zoom scales the foreground independently in real time.
                    val fullBg = sidePx * 1.5f
                    bgRect.set(cx - fullBg * .5f, cy - fullBg * .5f, cx + fullBg * .5f, cy + fullBg * .5f)
                    c.drawBitmap(bgLayer, null, bgRect, paint)
                    val z = fullBg * iconZoom / 100f
                    zoom.set(cx - z * .5f, cy - z * .5f, cx + z * .5f, cy + z * .5f)
                    c.drawBitmap(fgLayer, null, zoom, paint)
                } else {
                    val z = sidePx * iconZoom / 100f
                    zoom.set(cx - z * .5f, cy - z * .5f, cx + z * .5f, cy + z * .5f)
                    c.drawBitmap(flat, null, zoom, paint)
                }
                c.restore()
            } else {
                c.drawBitmap(flat, null, dest, paint)
            }
        }
        if (hasLabel) {
            val value = "35Garaho"
            val maxWidth = side * .88f
            val measured = text.measureText(value)
            if (measured > maxWidth) text.textSize *= maxWidth / measured
            c.drawText(value, cx, dest.bottom + gap - text.ascent(), text)
        }
    }
}
