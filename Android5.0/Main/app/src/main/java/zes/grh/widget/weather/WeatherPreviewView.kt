package zes.grh.widget.weather

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.theme.FontManager
import zes.grh.widget.WidgetLayoutMode
import zes.grh.widget.WidgetSize
import kotlin.math.min

/**
 * Small in-dialog preview of the weather tile for the currently selected size
 * preset. It paints with the real [WeatherRenderer] on the cached report (or the
 * same empty state as the tile), so switching size or layout is visible before
 * Save. Cancel discards the draft; the tile itself is only rewritten on Save.
 */
internal class WeatherPreviewView(
    private val activity: Activity,
    private val ink: Int,
    private val accent: Int,
    report: Report?
) : View(activity) {
    private val density = activity.resources.displayMetrics.density
    private val renderer = WeatherRenderer(activity)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val rect = RectF()
    private var size = WidgetSize.X4X2
    private var mode = WidgetLayoutMode.GRID

    init {
        if (report == null) renderer.update(null, R.string.wx_tap) else renderer.update(report, 0)
        card.color = ColorUtils.setAlphaComponent(ink, 16)
    }

    fun show(size: WidgetSize, mode: WidgetLayoutMode) {
        if (this.size == size && this.mode == mode) return
        this.size = size
        this.mode = mode
        renderer.layout = mode
        requestLayout()
        invalidate()
    }

    /** Shows a successful "Test and preview" report without touching the saved cache. */
    fun showReport(report: Report?) {
        if (report == null) renderer.update(null, R.string.wx_tap) else renderer.update(report, 0)
        invalidate()
    }

    private fun dp(value: Int) = (value * density).toInt()

    private fun tileWidth(available: Int): Int {
        val cap = min(available, dp(300))
        return when (size) {
            WidgetSize.X2X2 -> min(cap, dp(150))
            WidgetSize.X4X4 -> min(cap, dp(230))
            WidgetSize.X4X2 -> cap
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        if (heightMode == MeasureSpec.EXACTLY) {
            // The keypad editor hosts this preview in a weighted pane: use the full pane and
            // scale the tile inside onDraw instead of requesting a natural height.
            setMeasuredDimension(available, MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1))
            return
        }
        val tileW = tileWidth(available).coerceAtLeast(1)
        val tileH = if (size == WidgetSize.X4X2) tileW / 2 else tileW
        setMeasuredDimension(available, tileH + dp(12))
    }

    override fun onDraw(canvas: Canvas) {
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        if (viewW < 2f || viewH < 2f) return
        val aspect = if (size == WidgetSize.X4X2) 0.5f else 1f
        val usableH = (viewH - dp(12)).coerceAtLeast(1f)
        val tileW = min(tileWidth(width).toFloat(), usableH / aspect).coerceAtLeast(1f)
        val tileH = tileW * aspect
        val left = (viewW - tileW) * 0.5f
        val top = (viewH - tileH) * 0.5f
        rect.set(left, top, left + tileW, top + tileH)
        val radius = dp(16).toFloat()
        clip.rewind()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(rect, card)
        canvas.translate(left, top)
        renderer.draw(canvas, tileW, tileH, ink, accent, FontManager.current, size == WidgetSize.X4X4)
        canvas.restoreToCount(save)
    }
}
