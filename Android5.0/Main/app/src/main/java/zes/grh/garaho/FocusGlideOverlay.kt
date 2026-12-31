package zes.grh.garaho

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import kotlin.math.abs
import kotlin.math.exp

/**
 * Shared, interruptible focus-highlight layer used by full-screen keypad lists.
 *
 * The overlay sits *behind* a transparent scroll view (inside a FrameLayout) and paints one
 * shared focus card. Its rect smoothly glides/morphs from the previous item to the new item,
 * including x/y/width/height and the corner radius. Rapid or held D-pad presses retarget
 * from the current interpolated rect; logical focus and text contrast update immediately, and
 * OK always acts on the logical target. With focus animation disabled (manual switch, global
 * all-off, low-performance mode) it snaps to the target at zero extra cost.
 */
internal class FocusGlideOverlay(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val current = RectF()
    private val target = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val location = IntArray(2)
    private val ownLocation = IntArray(2)

    private var targetView: View? = null
    private var palette: DialogFocusPalette? = null
    private var cornerPx: Float = 0f
    private var durationMs: Int = 120
    private var animating = false
    private var initialized = false
    private var lastFrameMs = 0L
    private var lastTargetHash: Int = 0

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
    }

    /** Binds the highlight to a row (or clears it) and schedules the next glide frame. */
    fun focusOn(
        view: View?,
        palette: DialogFocusPalette,
        cornerPx: Float,
        durationMs: Int,
        animate: Boolean
    ) {
        this.palette = palette
        this.cornerPx = cornerPx.coerceAtLeast(0f)
        this.durationMs = durationMs.coerceIn(50, 500)
        targetView = view
        if (view == null) {
            initialized = false
            animating = false
            invalidate()
            return
        }
        val moved = computeTarget(view)
        val targetChanged = moved != lastTargetHash
        lastTargetHash = moved
        when {
            !animate || !initialized || !targetChanged && !animating -> {
                if (!animate || !initialized) {
                    current.set(target)
                    initialized = true
                }
                animating = false
                invalidate()
            }
            else -> {
                animating = true
                lastFrameMs = 0L
                postOnAnimation(::frame)
            }
        }
    }

    /** Re-reads the target when the list scrolls without changing the logical selection. */
    fun followScroll() {
        val v = targetView ?: return
        if (v.parent == null || !v.isAttachedToWindow) return
        val moved = computeTarget(v)
        lastTargetHash = moved
        if (animating) {
            postOnAnimation(::frame)
        } else {
            // The row moved on screen because its ScrollView scrolled. Keep the drawn card
            // glued to the target immediately; previously `current` stayed at the old
            // window position and could look like a stray full-width grey band over lower
            // rows after a focus-triggered scroll.
            current.set(target)
            invalidate()
        }
    }

    fun clearTarget() {
        targetView = null
        initialized = false
        animating = false
        lastTargetHash = 0
        invalidate()
    }

    private fun computeTarget(view: View): Int {
        view.getLocationInWindow(location)
        getLocationInWindow(ownLocation)
        target.set(
            (location[0] - ownLocation[0]).toFloat(),
            (location[1] - ownLocation[1]).toFloat(),
            (location[0] - ownLocation[0] + view.width).toFloat(),
            (location[1] - ownLocation[1] + view.height).toFloat()
        )
        return (target.left.toInt() * 31 + target.top.toInt() * 17 +
            target.right.toInt() * 13 + target.bottom.toInt() * 7)
    }

    private fun frame() {
        if (!animating || !initialized) return
        val v = targetView
        if (v == null || v.parent == null || !v.isAttachedToWindow) {
            animating = false
            return
        }
        computeTarget(v)
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 16L else (now - lastFrameMs).coerceIn(1L, 48L)
        lastFrameMs = now
        // Exponential retarget: quick response, never restarts from scratch when interrupted.
        val tau = (durationMs * 0.38f).coerceAtLeast(24f)
        val k = (1f - exp(-(dt.toFloat() / tau))).coerceIn(0.08f, 1f)
        current.left += (target.left - current.left) * k
        current.top += (target.top - current.top) * k
        current.right += (target.right - current.right) * k
        current.bottom += (target.bottom - current.bottom) * k
        val close = abs(current.left - target.left) + abs(current.top - target.top) +
            abs(current.right - target.right) + abs(current.bottom - target.bottom) < 0.7f
        if (close) {
            current.set(target)
            animating = false
        }
        invalidate()
        if (animating) postOnAnimation(::frame)
    }

    override fun onDraw(c: Canvas) {
        val p = palette ?: return
        if (!initialized || current.width() <= 0f || current.height() <= 0f) return
        fillPaint.color = p.fill
        borderPaint.color = p.border
        borderPaint.strokeWidth = 2f * density
        // Inset the stroke so the outer edge never clips at the list frame's edge.
        val inset = borderPaint.strokeWidth * 0.5f
        val r = cornerPx.coerceAtMost(current.height() * 0.5f)
        val box = RectF(current.left + inset, current.top + inset, current.right - inset, current.bottom - inset)
        if (box.width() <= 0f || box.height() <= 0f) return
        c.drawRoundRect(box, r, r, fillPaint)
        c.drawRoundRect(box, r, r, borderPaint)
    }

    /** Convenience factory used by the Settings list: overlay sits behind the transparent scroller. */
    fun attachBehind(frame: FrameLayout, scroll: View) {
        frame.addView(this, 0, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        frame.addView(scroll, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
    }
}
