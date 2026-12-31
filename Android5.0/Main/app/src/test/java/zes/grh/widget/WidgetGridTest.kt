package zes.grh.widget

import org.junit.Assert.*
import org.junit.Test

class WidgetGridTest {
    @Test fun sharedWeatherAndAlarmGeometry() {
        for (w in 96..1200 step 7) {
            val wide = WidgetGrid().apply { measure(w.toFloat(),w*.48f) }
            val square = WidgetGrid().apply { measure(w.toFloat(),w.toFloat()) }
            assertEquals(wide.iconLeft,square.iconLeft)
            assertEquals(wide.iconSide,square.iconSide)
            assertEquals(wide.iconTop,square.iconTop)
            assertEquals(wide.textX,square.textX,.001f)
            assertEquals(wide.primary,square.primary,.001f)
            assertTrue(wide.iconLeft+wide.iconSide < wide.textX)
        }
    }

    @Test fun shallowFreeFillDoesNotClipOrMoveTextColumn() {
        val short = WidgetGrid().apply { measure(800f,88f) }
        assertTrue(short.iconTop >= 0 && short.iconTop + short.iconSide <= 88)
        assertTrue(short.coreY + short.primary*.5f < short.row2)
        assertTrue(short.row3 + short.tertiary*.5f < 88)
        assertEquals(316f,short.textX,.001f)
    }
}
