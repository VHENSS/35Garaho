package zes.grh.core.theme

import android.content.Context
import android.graphics.*
import zes.grh.core.icon.sampled
import java.io.File
import kotlin.math.*

/** Three separable box passes. Runtime is independent of the chosen blur radius. */
internal object FastBlur {
    fun apply(pixels: IntArray, width: Int, height: Int, radius: Int) {
        if (radius < 1) return
        val tmp = IntArray(pixels.size)
        val diameter = radius * 2 + 1
        fun transpose(input: IntArray, output: IntArray, w: Int, h: Int) {
            for (y in 0 until h) {
                val start = y * w
                var r = 0
                var g = 0
                var b = 0
                fun add(color: Int, sign: Int) {
                    r += ((color ushr 16) and 255) * sign
                    g += ((color ushr 8) and 255) * sign
                    b += (color and 255) * sign
                }
                for (x in -radius..radius) add(input[start+x.coerceIn(0,w-1)], 1)
                for (x in 0 until w) {
                    output[x*h+y] = rgb((((r+radius)/diameter) shl 16) or
                        (((g+radius)/diameter) shl 8) or ((b+radius)/diameter))
                    add(input[start+max(0,x-radius)], -1)
                    add(input[start+min(w-1,x+radius+1)], 1)
                }
            }
        }
        repeat(3) {
            transpose(pixels, tmp, width, height)
            transpose(tmp, pixels, height, width)
        }
    }
}

internal class Backdrop(val wall: Bitmap?, val blurred: Bitmap?) {
    companion object {
        fun image(context: Context, dynamic: Boolean = false) = File(context.filesDir, if (dynamic) "dynamic-wall.png" else "wall.png")

        fun create(context: Context, m: Material, width: Int, height: Int): Backdrop {
            // System wallpapers stay behind FLAG_SHOW_WALLPAPER. The app never requests
            // access to private wallpaper pixels, so live and static ones use the tint layer.
            if (m.source == 1) return Backdrop(null, null)
            val src = if (m.source == 2) sampled(2048) {
                image(context, m.palette != null).takeIf { it.exists() }?.inputStream()
            } else null
            if (src == null && !m.glass) return Backdrop(null, null)
            val limit = if (Runtime.getRuntime().maxMemory() < 100L shl 20) 1100 else 1890
            val down = min(1f, (if (src == null) 480f else limit.toFloat()) / max(width, height))
            val w = max(1, (width*down).roundToInt())
            val h = max(1, (height*down).roundToInt())
            val wall = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(wall)
            c.drawColor(m.base)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            if (src == null) {
                val start = if (m.dark) rgb(0x222B36) else rgb(0xEFF2F4)
                val end = if (m.dark) rgb(0x0D131A) else rgb(0xC3D2DC)
                paint.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), start, end, Shader.TileMode.CLAMP)
                c.drawPaint(paint)
                paint.shader = RadialGradient(.35f*w, .5f*h, .6f*w,
                    if (m.dark) 0x1CFFFFFF else 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawPaint(paint)
            } else {
                val ratio = max(w.toFloat()/src.width, h.toFloat()/src.height)
                val left = (w-src.width*ratio)*.5f
                val top = (h-src.height*ratio)*.5f
                c.drawBitmap(src, null, RectF(left, top, w-left, h-top), paint)
                // Dark mode tones down a custom background before it is blurred for glass.
                // Dynamic palettes already apply their own night wallpaperTint at draw time.
                if (m.dark && m.palette == null) c.drawColor(0x8C000000.toInt())
            }
            if (!m.blur) return Backdrop(wall, null)
            val factor = min(1f, 520f/max(width, height))
            val smallW = max(1, (width*factor).roundToInt())
            val smallH = max(1, (height*factor).roundToInt())
            val frost = Bitmap.createBitmap(smallW, smallH, Bitmap.Config.ARGB_8888)
            paint.shader = null
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(m.saturation / 100f) })
            Canvas(frost).drawBitmap(wall, null, Rect(0, 0, smallW, smallH), paint)
            val pixels = IntArray(smallW * smallH)
            frost.getPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
            FastBlur.apply(pixels, smallW, smallH, (m.blurRadius * factor).roundToInt().coerceIn(0,128))
            frost.setPixels(pixels, 0, smallW, 0, 0, smallW, smallH)
            return Backdrop(wall, frost)
        }
    }
}
