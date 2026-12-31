package zes.grh.core.theme

import org.junit.Assert.*
import org.junit.Test

class FastBlurTest {
    @Test fun constantFieldStaysConstant() {
        val img = IntArray(10 * 11) { rgb(0x294677) }
        FastBlur.apply(img, 10, 11, 16)
        assertTrue(img.all { it == rgb(0x294677) })
    }

    @Test fun blurSpreadsWithoutShifting() {
        val img = IntArray(9 * 7) { rgb(0) }
        img[31] = -1
        FastBlur.apply(img, 9, 7, 1)
        assertTrue((img[31] and 255) in 1..254)
        assertTrue((img[30] and 255) > 0)
        assertEquals(img[30],img[32])
        assertEquals(img[22],img[40])
        assertEquals(img[40],img[32])
    }
}
