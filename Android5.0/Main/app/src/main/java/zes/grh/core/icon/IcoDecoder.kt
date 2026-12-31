package zes.grh.core.icon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** ICO frame offsets and lengths are relative to the start of the file. */
object IcoDecoder {
    internal data class Frame(val w: Int, val h: Int, val bits: Int, val offset: Int, val length: Int)
    private val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)

    fun decode(bytes: ByteArray): Bitmap? {
        for (f in directory(bytes)) {
            try {
                if (f.length >= 24 && png.indices.all { bytes[f.offset + it] == png[it] }) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, f.offset, f.length, bounds)
                    if (bounds.outWidth != f.w || bounds.outHeight != f.h) continue
                    BitmapFactory.decodeByteArray(bytes, f.offset, f.length)?.let { return it }
                } else {
                    return Bitmap.createBitmap(dib(bytes, f), f.w, f.h, Bitmap.Config.ARGB_8888)
                }
            } catch (_: RuntimeException) {
                // A damaged frame must not prevent the next-largest valid frame from loading.
            }
        }
        return null
    }

    internal fun directory(bytes: ByteArray): List<Frame> {
        if (bytes.size < 22) return emptyList()
        val d = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (d.getShort(0).toInt() != 0 || d.getShort(2).toInt() != 1) return emptyList()
        val n = d.getShort(4).toInt() and 65535
        if (n !in 1..1024 || 6 + n * 16 > bytes.size) return emptyList()
        fun size(i: Int) = (d[i].toInt() and 255).let { if (it == 0) 256 else it }
        return (0 until n).mapNotNull { i ->
            val p = 6 + i * 16
            val length = d.getInt(p + 8)
            val offset = d.getInt(p + 12)
            if (length < 12 || offset < 6 + n * 16 || offset > bytes.size - length) null
            else Frame(size(p), size(p + 1), d.getShort(p + 6).toInt() and 65535, offset, length)
        }.sortedWith(compareByDescending<Frame> { it.w * it.h }.thenByDescending { it.bits })
    }

    internal fun dib(src: ByteArray, f: Frame): IntArray {
        val b = ByteBuffer.wrap(src, f.offset, f.length).slice().order(ByteOrder.LITTLE_ENDIAN)
        fun u8(p: Int) = b[p].toInt() and 255
        fun u16(p: Int) = b.getShort(p).toInt() and 65535
        val header = b.getInt(0)
        val core = header == 12
        require(core || header in 40..f.length)
        val width = if (core) u16(4) else b.getInt(4)
        val height = if (core) u16(6) else b.getInt(8)
        val depth = u16(if (core) 10 else 14)
        val mode = if (core) 0 else b.getInt(16)
        require(width == f.w && (kotlin.math.abs(height) == f.h * 2 || kotlin.math.abs(height) == f.h))
        require(depth == 1 || depth == 4 || depth == 8 || depth == 16 || depth == 24 || depth == 32)
        require(mode == 0 || ((depth == 16 || depth == 32) && (mode == 3 || mode == 6)))
        val masks = if (mode == 0) {
            if (depth == 16) intArrayOf(0x7c00, 0x3e0, 31, 0)
            else intArrayOf(0xff0000, 0xff00, 255, -0x1000000)
        } else {
            intArrayOf(b.getInt(40), b.getInt(44), b.getInt(48), if (mode == 6 || header >= 56) b.getInt(52) else 0)
        }
        val colorTable = header + if (header != 40 || mode == 0) 0 else if (mode == 6) 16 else 12
        val used = if (core) 0 else b.getInt(32)
        val count = if (used == 0 && depth <= 8) 1 shl depth else used
        require(count in 0..256)
        val entry = if (core) 3 else 4
        val start = colorTable + entry * count
        val stride = (f.w * depth + 31) / 32 * 4
        val maskStart = start + stride * f.h
        val maskStride = (f.w + 31) / 32 * 4
        require(maskStart <= f.length)
        val hasMask = maskStart + maskStride * f.h <= f.length
        val pixels = IntArray(f.w * f.h)
        fun channel(value: Int, mask: Int): Int {
            if (mask == 0) return 0
            val shift = Integer.numberOfTrailingZeros(mask)
            val max = (mask ushr shift).toLong() and 0xffffffffL
            val part = ((value and mask) ushr shift).toLong() and 0xffffffffL
            return ((part * 255 + max / 2) / max).toInt()
        }
        fun rgb(p: Int) = (u8(p + 2) shl 16) or (u8(p + 1) shl 8) or u8(p)
        var alphaPresent = false
        for (y in 0 until f.h) {
            val row = start + (if (height < 0) y else f.h - y - 1) * stride
            for (x in 0 until f.w) {
                val pos = row + x * depth / 8
                val pixel = when (depth) {
                    1, 4, 8 -> {
                        val index = (u8(pos) ushr (8 - depth - x * depth % 8)) and ((1 shl depth) - 1)
                        require(index < count)
                        rgb(colorTable + entry * index)
                    }
                    24 -> rgb(pos)
                    else -> {
                        val raw = if (depth == 16) u16(pos) else b.getInt(pos)
                        (channel(raw, masks[3]) shl 24) or (channel(raw, masks[0]) shl 16) or
                            (channel(raw, masks[1]) shl 8) or channel(raw, masks[2])
                    }
                }
                if (pixel ushr 24 != 0) alphaPresent = true
                pixels[y * f.w + x] = pixel
            }
        }
        // Many legacy 32-bit files leave the alpha byte entirely zero and supply only AND.
        for (y in 0 until f.h) {
            val row = maskStart + (if (height < 0) y else f.h - y - 1) * maskStride
            for (x in 0 until f.w) {
                val i = y * f.w + x
                if (hasMask && (u8(row + x / 8) and (128 ushr (x % 8))) != 0) pixels[i] = 0
                else if (!alphaPresent) pixels[i] = pixels[i] or -0x1000000
            }
        }
        return pixels
    }
}
