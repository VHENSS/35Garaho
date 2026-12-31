package zes.grh.core.grid

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import zes.grh.core.theme.DialogFocus
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Single source of truth for focus-frame geometry, stroke/fill rendering, and focused label ink
 * shared synchronously by BOTH the Home Screen ([Board]) and the App Drawer ([GarahoDrawerView]).
 *
 * Zero object allocations inside [draw]: caller reuses one [FocusFrameRenderer] instance.
 */
class FocusFrameRenderer {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val drawRect = RectF()
    private val innerRect = RectF()

    fun draw(
        canvas: Canvas,
        baseRect: RectF,
        config: FocusAndLayerConfig,
        themeAccent: Int,
        tileCornerRadiusPx: Float,
        density: Float,
        animAlpha: Float = 1f,
        animScale: Float = 1f,
        conflict: Boolean = false,
        forceScale: Boolean = false
    ) {
        if (baseRect.width() <= 0f || baseRect.height() <= 0f) return
        val style = config.focusStyle
        val scale = resolveScale(config, animScale, forceScale)
        if (scale == 1f) {
            drawRect.set(baseRect)
        } else {
            val cx = baseRect.centerX()
            val cy = baseRect.centerY()
            val hw = baseRect.width() * 0.5f * scale
            val hh = baseRect.height() * 0.5f * scale
            drawRect.set(cx - hw, cy - hh, cx + hw, cy + hh)
        }
        val rad = resolveRadiusPx(config, tileCornerRadiusPx, drawRect.width(), drawRect.height(), density)
        val mainColor = resolveAccentColor(config, themeAccent, conflict)
        val op = resolveOpacityAlpha(config, animAlpha)
        if (op <= 0) return
        val strokePx = resolveStrokePx(config, density)

        if (config.focusShadow && !config.lowPerfMode &&
            (style == FocusVisualStyle.ELEVATION_SHADOW || style == FocusVisualStyle.SLIGHT_SCALE || forceScale)
        ) {
            outerPaint.strokeWidth = strokePx * 1.8f
            outerPaint.color = ColorUtils.setAlphaComponent(mainColor, (op * 0.25f).roundToInt())
            canvas.drawRoundRect(drawRect, rad, rad, outerPaint)
        }

        when (style) {
            FocusVisualStyle.SOLID_FILL -> {
                fillPaint.color = ColorUtils.setAlphaComponent(mainColor, (op * 0.42f).roundToInt())
                canvas.drawRoundRect(drawRect, rad, rad, fillPaint)
            }
            FocusVisualStyle.TRANSLUCENT_FILL -> {
                fillPaint.color = ColorUtils.setAlphaComponent(mainColor, (op * 0.26f).roundToInt())
                canvas.drawRoundRect(drawRect, rad, rad, fillPaint)
            }
            FocusVisualStyle.BRIGHTNESS_SHIFT -> {
                fillPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (op * 0.24f).roundToInt())
                canvas.drawRoundRect(drawRect, rad, rad, fillPaint)
            }
            FocusVisualStyle.SINGLE_BORDER, FocusVisualStyle.SLIGHT_SCALE, FocusVisualStyle.ELEVATION_SHADOW -> {
                strokePaint.strokeWidth = strokePx
                strokePaint.color = ColorUtils.setAlphaComponent(mainColor, op)
                canvas.drawRoundRect(drawRect, rad, rad, strokePaint)
            }
            FocusVisualStyle.DOUBLE_BORDER -> {
                outerPaint.strokeWidth = strokePx
                outerPaint.color = ColorUtils.setAlphaComponent(mainColor, op)
                canvas.drawRoundRect(drawRect, rad, rad, outerPaint)
                innerRect.set(drawRect)
                val inset = max(1f * density, strokePx * 0.85f)
                innerRect.inset(inset, inset)
                strokePaint.strokeWidth = max(1f * density, strokePx * 0.45f)
                strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, op)
                val innerRad = max(0f, rad - inset * 0.6f)
                canvas.drawRoundRect(innerRect, innerRad, innerRad, strokePaint)
            }
            FocusVisualStyle.FILL_AND_BORDER -> {
                fillPaint.color = ColorUtils.setAlphaComponent(mainColor, (op * 0.22f).roundToInt())
                canvas.drawRoundRect(drawRect, rad, rad, fillPaint)
                strokePaint.strokeWidth = strokePx
                strokePaint.color = ColorUtils.setAlphaComponent(mainColor, op)
                canvas.drawRoundRect(drawRect, rad, rad, strokePaint)
            }
        }
    }

    companion object {
        const val CONFLICT_COLOR: Int = 0xFFDC2626.toInt()

        fun resolveAccentColor(config: FocusAndLayerConfig, themeAccent: Int, conflict: Boolean = false): Int =
            when {
                conflict -> CONFLICT_COLOR
                config.focusColor != 0 -> config.focusColor
                else -> themeAccent
            }

        fun resolveStrokePx(config: FocusAndLayerConfig, density: Float): Float =
            max(1f, config.focusStrokeDp.coerceIn(1, 8) * density)

        fun resolveOpacityAlpha(config: FocusAndLayerConfig, animAlpha: Float = 1f): Int =
            (config.focusOpacity.coerceIn(10, 100) * 255 / 100f * animAlpha.coerceIn(0f, 1f))
                .roundToInt()
                .coerceIn(0, 255)

        fun resolveRadiusPx(
            config: FocusAndLayerConfig,
            tileCornerRadiusPx: Float,
            rectW: Float,
            rectH: Float,
            density: Float
        ): Float {
            val raw = if (config.focusRadiusDp >= 0) config.focusRadiusDp * density else tileCornerRadiusPx
            return raw.coerceIn(0f, min(rectW, rectH) * 0.5f)
        }

        fun resolveScale(config: FocusAndLayerConfig, animScale: Float = 1f, forceScale: Boolean = false): Float =
            if (config.focusStyle == FocusVisualStyle.SLIGHT_SCALE || forceScale) {
                (config.focusScalePercent.coerceIn(100, 115) / 100f) * animScale
            } else {
                animScale
            }

        /**
         * Resolves focused tile/row text color without flipping crisp white ink to harsh black on
         * medium-dark surfaces such as Light Grey (`#5F686D` / `#6E787E`).
         *
         * Evaluates contrast against the ACTUAL composited focused tile fill (rather than an
         * artificial opaque brightened fill): preserves [baseInk] whenever it keeps readable
         * contrast (`>= 3.0`), and only switches to higher-contrast ink when readability would fail.
         */
        fun focusedTextColor(
            config: FocusAndLayerConfig,
            tileSurface: Int,
            baseInk: Int,
            themeAccent: Int,
            animAlpha: Float = 1f
        ): Int {
            if (config.focusTextColor != 0) return config.focusTextColor
            val mainColor = resolveAccentColor(config, themeAccent)
            val opRatio = resolveOpacityAlpha(config, animAlpha) / 255f
            val composited = when (config.focusStyle) {
                FocusVisualStyle.SOLID_FILL -> DialogFocus.blend(tileSurface, mainColor, opRatio * 0.42f)
                FocusVisualStyle.TRANSLUCENT_FILL -> DialogFocus.blend(tileSurface, mainColor, opRatio * 0.26f)
                FocusVisualStyle.FILL_AND_BORDER -> DialogFocus.blend(tileSurface, mainColor, opRatio * 0.22f)
                FocusVisualStyle.BRIGHTNESS_SHIFT -> DialogFocus.blend(tileSurface, Color.WHITE, opRatio * 0.24f)
                FocusVisualStyle.SINGLE_BORDER,
                FocusVisualStyle.DOUBLE_BORDER,
                FocusVisualStyle.SLIGHT_SCALE,
                FocusVisualStyle.ELEVATION_SHADOW -> tileSurface
            }
            val opaqueBase = baseInk or 0xFF000000.toInt()
            val opaqueSurface = composited or 0xFF000000.toInt()
            // Preserve the theme's harmonious base ink (e.g. crisp white on Light Grey `#6E787E`)
            // unless the focus fill actually makes it hard to read.
            if (DialogFocus.contrastRatio(opaqueBase, opaqueSurface) >= 3.0) {
                return baseInk
            }
            return DialogFocus.contentOn(opaqueSurface, opaqueBase)
        }
    }
}
