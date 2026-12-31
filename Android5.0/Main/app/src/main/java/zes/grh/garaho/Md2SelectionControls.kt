package zes.grh.garaho

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.graphics.ColorUtils
import zes.grh.core.theme.DialogFocus
import kotlin.math.roundToInt

/**
 * Unified, zero-allocation Material Design 2 selection controls and restrained row-focus helper.
 *
 * Replaces every legacy ASCII checkbox (`[●]` / `[ ]`), bordered pill capsule (`DialogFocus.applyRow`),
 * and ad-hoc row tint across secondary screens, widget editors, Key Learning, Hidden Apps, and
 * Permissions & System Diagnostics.
 */
internal object Md2RowFocus {
    /**
     * Restrained MD2 row focus: subtle accent tonal wash only, with no left accent rail,
     * no border, no rounded pill capsule, and no `defaultFocusHighlightEnabled`.
     */
    fun apply(
        view: View,
        focused: Boolean,
        surface: Int,
        accent: Int,
        density: Float,
        barInsetLeftDp: Float = 0f,
        barInsetVerticalDp: Float = 6f
    ) {
        if (!focused) {
            view.background = null
            return
        }
        view.background = drawable(surface, accent, density, barInsetLeftDp, barInsetVerticalDp)
    }

    fun drawable(
        surface: Int,
        accent: Int,
        density: Float,
        barInsetLeftDp: Float = 0f,
        barInsetVerticalDp: Float = 6f
    ): Drawable {
        val dark = DialogFocus.isDarkSurface(surface)
        val washColor = ColorUtils.setAlphaComponent(accent, if (dark) 48 else 32)
        // barWidthPx = 0: Md2FocusBarDrawable's guard skips the bar; wash-only row focus.
        return DialogFocus.Md2FocusBarDrawable(washColor, accent, 0, 0, 0)
    }
}

/**
 * Crisp custom-drawn Material Design 2 Checkbox (`18dp` square, `2dp` radius, `1.8dp` neutral
 * stroke when unchecked, flat `UiAccent` fill + contrast checkmark when checked).
 * Zero object allocations inside `onDraw()`.
 */
internal class Md2CheckboxView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val boxRect = RectF()
    private val checkPath = Path()
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 2.0f * density
    }

    var checked: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var indeterminate: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var accentColor: Int = 0xFF1A73E8.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var uncheckedStrokeColor: Int = 0x99141619.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var checkMarkColor: Int = Color.WHITE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    fun applyColors(accent: Int, ink: Int) {
        accentColor = accent
        uncheckedStrokeColor = ColorUtils.setAlphaComponent(ink, 148)
        checkMarkColor = DialogFocus.contentOn(accent, Color.WHITE)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (22f * density).roundToInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val box = minOf(18f * density, minOf(w, h) - 2f * density).coerceAtLeast(8f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val half = box * 0.5f
        val radius = 2f * density
        boxRect.set(cx - half, cy - half, cx + half, cy + half)
        if (checked || indeterminate) {
            fillPaint.color = accentColor
            canvas.drawRoundRect(boxRect, radius, radius, fillPaint)
            checkPath.reset()
            if (checked) {
                checkPath.moveTo(boxRect.left + box * 0.22f, boxRect.top + box * 0.52f)
                checkPath.lineTo(boxRect.left + box * 0.43f, boxRect.top + box * 0.72f)
                checkPath.lineTo(boxRect.left + box * 0.78f, boxRect.top + box * 0.30f)
            } else {
                checkPath.moveTo(boxRect.left + box * 0.24f, cy)
                checkPath.lineTo(boxRect.right - box * 0.24f, cy)
            }
            checkPaint.color = checkMarkColor
            canvas.drawPath(checkPath, checkPaint)
        } else {
            val inset = strokePaint.strokeWidth * 0.5f
            boxRect.inset(inset, inset)
            strokePaint.color = uncheckedStrokeColor
            canvas.drawRoundRect(boxRect, radius, radius, strokePaint)
        }
    }
}

/**
 * Crisp custom-drawn Material Design 2 Radio Button (`18dp` outer ring, `9dp` accent dot).
 * Zero object allocations inside `onDraw()`.
 */
internal class Md2RadioView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    var selectedState: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var accentColor: Int = 0xFF1A73E8.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var unselectedColor: Int = 0x99141619.toInt()
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    fun applyColors(accent: Int, ink: Int) {
        accentColor = accent
        unselectedColor = ColorUtils.setAlphaComponent(ink, 148)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (22f * density).roundToInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f
        val cy = h * 0.5f
        val outerR = minOf(9f * density, minOf(w, h) * 0.5f - ringPaint.strokeWidth)
        ringPaint.color = if (selectedState) accentColor else unselectedColor
        canvas.drawCircle(cx, cy, outerR, ringPaint)
        if (selectedState) {
            dotPaint.color = accentColor
            canvas.drawCircle(cx, cy, outerR * 0.50f, dotPaint)
        }
    }
}
