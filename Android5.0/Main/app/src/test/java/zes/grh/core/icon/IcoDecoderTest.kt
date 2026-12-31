package zes.grh.core.icon

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class IcoDecoderTest {
    private fun ico(bits: Int, table: Int, pixels: ByteArray, mask: ByteArray): ByteArray {
        val size = 40 + table * 4 + pixels.size + mask.size
        val b = ByteBuffer.allocate(22 + size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0).putShort(1).putShort(1).put(2).put(2).put(0).put(0)
            .putShort(1).putShort(bits.toShort()).putInt(size).putInt(22)
        b.putInt(40).putInt(2).putInt(4).putShort(1).putShort(bits.toShort())
        b.position(22+40)
        if (table > 0) b.putInt(0xff00).putInt(0xff)
        b.put(pixels).put(mask)
        return b.array()
    }

    private fun decode(d: ByteArray) = IcoDecoder.dib(d, IcoDecoder.directory(d).single())

    @Test fun paletteRowsAndMaskPadding() {
        val file = ico(1, 2, byteArrayOf(-128, 0, 0, 0, 64, 0, 0, 0), byteArrayOf(0, 0, 0, 0, 64, 0, 0, 0))
        assertArrayEquals(intArrayOf(0xff00ff00.toInt(), 0, 0xff0000ff.toInt(), 0xff00ff00.toInt()), decode(file))
    }

    @Test fun alphaFallbackAndMask() {
        val raw = ByteArray(16) { if (it % 4 == 2) -1 else 0 }
        val file = ico(32, 0, raw, byteArrayOf(-128, 0, 0, 0, 0, 0, 0, 0))
        assertArrayEquals(intArrayOf(-65536, -65536, 0, -65536), decode(file))
        raw[11] = -128
        assertEquals(0x80ff0000.toInt(), decode(ico(32, 0, raw, byteArrayOf()))[0])
    }

    @Test fun boundedFrameDirectory() {
        val file = ico(24, 0, ByteArray(16), ByteArray(8))
        for (i in file.indices) assertTrue(IcoDecoder.directory(file.copyOf(i)).isEmpty())
        ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).putInt(18, Int.MAX_VALUE)
        assertTrue(IcoDecoder.directory(file).isEmpty())
    }

    @Test fun largestFrameFirst() {
        val d = ByteBuffer.allocate(90).order(ByteOrder.LITTLE_ENDIAN)
        d.putShort(0).putShort(1).putShort(2)
        for (side in listOf(16, 0)) d.put(side.toByte()).put(side.toByte()).putShort(0).putShort(1)
            .putShort(32).putInt(12).putInt(38)
        assertEquals(256, IcoDecoder.directory(d.array()).first().w)
    }
}
