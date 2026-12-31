package zes.grh.core.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Soft drop shadow for app icons, cached as a low-resolution alpha silhouette and
 * rasterised on a worker. All settings reuse the same 0–200% intensity, 0–24dp
 * distance, 0–36dp softness and 0–360° lighting angle ranges as the tile shadow.
 */
internal class IconShadows(private val scope: CoroutineScope, private val onReady: () -> Unit) {
    private class Slot(val generation: Int) {
        var failed = false
        var bitmap: Bitmap? = null
        var pad = 0f
    }

    // Weak keys let evicted icon bitmaps release their shadow frames as well.
    private val cache = WeakHashMap<Bitmap, android.util.SparseArray<Slot>>()
    private val icons = arrayOfNulls<Bitmap>(256)
    private val sizes = IntArray(icons.size)
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var count = 0
    private val drain = Runnable {
        val n = count
        count = 0
        for (i in 0 until n) {
            val image = icons[i] ?: continue
            icons[i] = null
            if (enabled && scope.isActive && !image.isRecycled) request(image, sizes[i])
        }
    }
    private var generation = 0
    private var enabled = true
    private var intensity = 100
    private var offset = 0f
    private var soft = 0f
    private var angle = 315
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val drawBounds = RectF()

    fun configure(enabled: Boolean, intensity: Int, offset: Float, soft: Float, angle: Int) {
        if (this.enabled == enabled && this.intensity == intensity &&
            this.offset == offset && this.soft == soft && this.angle == angle) return
        this.enabled = enabled
        this.intensity = intensity.coerceIn(0, 200)
        this.offset = offset.coerceAtLeast(0f)
        this.soft = soft.coerceAtLeast(0f)
        this.angle = angle
        generation++
        cache.clear()
    }

    fun clear() {
        handler.removeCallbacks(drain)
        icons.fill(null)
        count = 0
        generation++
        cache.clear()
    }

    /** Called from the draw pass. Returns while the silhouette is prepared on IO. */
    fun draw(c: Canvas, icon: Bitmap, bounds: RectF) {
        if (!enabled || intensity <= 0 || icon.isRecycled || bounds.width() <= 1f || bounds.height() <= 1f) return
        val side = bounds.width().roundToInt().coerceAtLeast(1)
        val slot = cache[icon]?.get(side)
        if (slot == null) {
            if (count < icons.size) {
                icons[count] = icon
                sizes[count++] = side
                if (count==1) handler.post(drain)
            }
            return
        }
        if (slot.failed || slot.bitmap == null || slot.generation != generation) return
        val shadow = slot.bitmap ?: return
        val p = slot.pad
        drawBounds.set(bounds.left - p, bounds.top - p, bounds.right + p, bounds.bottom + p)
        c.drawBitmap(shadow, null, drawBounds, paint)
    }

    private fun request(icon:Bitmap, side:Int) {
        var slots = cache[icon]
        if (slots == null) {
            slots = android.util.SparseArray(2)
            cache[icon] = slots
        }
        val slot = slots[side]
        if (slot == null) {
            if (!scope.isActive) return
            // Preserve a bounded set of sampled sizes when the user resizes a tile.
            if (slots.size() >= 4) slots.removeAt(0)
            val created = Slot(generation)
            slots.put(side, created)
            val options = intArrayOf(intensity, angle)
            val distances = floatArrayOf(offset, soft)
            val gen = generation
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) { build(icon, side, options[0], distances[0], distances[1], options[1]) }
                }.getOrNull()
                if (!scope.isActive || generation != gen || created.generation != gen) {
                    result?.first?.recycle()
                    return@launch
                }
                if (result == null) {
                    created.failed = true
                    return@launch
                }
                created.bitmap = result.first
                created.pad = result.second
                onReady()
            }
            return
        }
    }

    /**
     * The silhouette is built at no more than 128px for speed and memory. The cached
     * frame carries its blur margin; [Slot.pad] maps it back to the live icon size.
     */
    private fun build(icon: Bitmap, side: Int, intensity: Int, offset: Float, soft: Float, angle: Int): Pair<Bitmap, Float>? {
        if (icon.isRecycled || side <= 1) return null
        val workSide = min(side, 128).coerceAtLeast(1)
        val scale = workSide.toFloat() / side
        val workOffset = offset * scale
        val workSoft = soft * scale
        val margin = ceil(workOffset + workSoft * 2.5f + 1f).toInt().coerceIn(1, workSide * 2)
        val total = workSide + 2 * margin
        val bitmap = Bitmap.createBitmap(total, total, Bitmap.Config.ARGB_8888)
        val radians = Math.toRadians(angle.toDouble())
        val dx = (-sin(radians) * workOffset).toFloat()
        val dy = (cos(radians) * workOffset).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val source = Rect(0,0,icon.width,icon.height)
        val target = RectF()
        target.set(margin + dx, margin + dy, margin + dx + workSide, margin + dy + workSide)
        paint.alpha = 255
        Canvas(bitmap).drawBitmap(icon, source, target, paint)

        val pixels = IntArray(total * total)
        bitmap.getPixels(pixels, 0, total, 0, 0, total, total)
        for (i in pixels.indices) {
            val a = (pixels[i] ushr 24) and 255
            pixels[i] = (0xFF shl 24) or (a shl 16) or (a shl 8) or a
        }
        val radius = workSoft.roundToInt().coerceIn(0, min(128, margin))
        FastBlur.apply(pixels, total, total, radius)
        for (i in pixels.indices) {
            val a = (((pixels[i] ushr 16) and 255) * intensity / 100).coerceAtMost(255)
            pixels[i] = a shl 24
        }
        bitmap.setPixels(pixels, 0, total, 0, 0, total, total)
        return bitmap to (margin / scale)
    }
}
