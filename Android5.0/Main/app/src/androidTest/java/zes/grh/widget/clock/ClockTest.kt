package zes.grh.widget.clock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class ClockTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("test.clock.layout", Context.MODE_PRIVATE)
    private val now = GregorianCalendar(2026, 11, 22, 2, 35, 7).timeInMillis
    @Before @After fun clean() { prefs.edit().clear().commit() }

    @Test fun splitYearSecondsAndInvalidFields() {
        val year = Block("yyyy", 10, 10, 15, split = true)
        assertTrue(year.update(Date(now), Locale.US))
        assertEquals("20", year.first)
        assertEquals("26", year.second)
        val sec = Block("HH:mm:ss", 3, 3, 10)
        assertTrue(sec.seconds)
        sec.update(Date(now), Locale.US)
        assertEquals("02:35:07", sec.first)
        sec.update(Date(now + 1000L), Locale.US)
        assertEquals("02:35:08", sec.first)
        assertFalse(Block("", 3, 3, 10).update(Date(now), Locale.US))
    }

    @Test fun allThreeRatiosHaveIndependentEditableLayouts() {
        val image = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        for ((cols, rows) in listOf(2 to 2, 4 to 2, 4 to 4)) {
            val clock = Clock(cols, rows, Locale.US)
            clock.load(prefs)
            clock.tick(now, true)
            assertEquals(cols * 4, clock.gx)
            assertEquals(rows * 4, clock.gy)
            assertEquals("02:35", clock.blocks.first().first)
            clock.draw(canvas, 320f, 320f * rows / cols, Color.BLACK, Color.BLUE, Typeface.SANS_SERIF)
            assertTrue(clock.blocks.all { !it.bounds.isEmpty })
            clock.blocks.clear()
            val added = Block("ss", clock.gx / 2, clock.gy / 2, 12, 3, 1, 7, 62, true, false, clock.gx)
            clock.blocks.add(added)
            clock.save(prefs)
            val copy = Clock(cols, rows, Locale.US)
            copy.load(prefs)
            assertEquals(added, copy.blocks.single())
            image.eraseColor(Color.TRANSPARENT)
            copy.tick(now, true)
            copy.draw(canvas, 320f, 320f * rows / cols, Color.BLACK, Color.BLUE, Typeface.SANS_SERIF)
            val pixels = IntArray(320 * 320)
            image.getPixels(pixels, 0, 320, 0, 0, 320, 320)
            assertTrue(pixels.any { Color.alpha(it) in 90..160 && Color.blue(it) > 200 })
        }
        assertEquals(6, prefs.all.size)
    }

    @Test fun oldYearBlockMigratesAndStaysSquareOnStretchedCells() {
        prefs.edit().putString("widgets.clock.4x4",
            """[{"pattern":"yyyy","x":11,"y":9,"weight":1,"size":24,"split":true}]""").commit()
        val clock = Clock(4, 4, Locale.US)
        clock.load(prefs)
        val year = clock.blocks.single()
        assertTrue(year.square)
        assertEquals(11, year.x)
        assertEquals(1, year.weight)
        val canvas = Canvas(Bitmap.createBitmap(480, 320, Bitmap.Config.ARGB_8888))
        for (n in 2..9) {
            year.yearSide = n
            clock.tick(now, true)
            clock.draw(canvas, 480f, 320f, Color.BLACK, Color.BLUE, Typeface.SANS_SERIF)
            assertEquals(n * 20f, year.bounds.width(), 0.1f)
            assertEquals(year.bounds.width(), year.bounds.height(), 0.1f)
            assertEquals(listOf("20", "26"), year.lines)
        }
        year.split = false
        clock.tick(now, true)
        assertEquals(listOf("2026"), year.lines)
        clock.horizontal()
        assertTrue(clock.blocks.all { it.y == 8 && !it.split })
        assertTrue(clock.blocks.any { it.pattern == "yyyy" })
    }

    @Test fun individualLanguagesFontsDirectionsVisibilityAndInsetsPersist() {
        val clock = Clock(4, 2, Locale.US)
        clock.padding[0] = 25
        clock.padding[1] = 110
        clock.padding[2] = 115
        clock.padding[3] = 40
        val custom = Block("Print 2030", 3, 4, 7, literal = true, direction = 1,
            family = 4, leading = 93, fineX = -12, fineY = 55)
        clock.blocks.add(custom)
        val day = Block("EEEE", 10, 4, 9, language = 3)
        clock.blocks.add(day)
        val canvas = Canvas(Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888))
        for (i in 0..5) {
            day.direction = i % 5
            day.family = i
            clock.tick(now, true)
            clock.draw(canvas, 480f, 240f, Color.BLACK, Color.BLUE, Typeface.DEFAULT)
            assertEquals("火曜日", day.lines.joinToString(""))
            assertEquals("Print 2030", custom.lines.joinToString(""))
            assertTrue(clock.content.contains(day.bounds))
            assertEquals(12f, clock.content.left, 0.01f)
        }
        day.visible = false
        clock.draw(canvas, 480f, 240f, Color.BLACK, Color.BLUE, Typeface.DEFAULT)
        assertTrue(day.bounds.isEmpty)
        clock.save(prefs)
        val copy = Clock(4, 2, Locale.US)
        copy.load(prefs)
        assertEquals(clock.blocks, copy.blocks)
        assertArrayEquals(clock.padding, copy.padding)
    }

    @Test fun malformedSavedLayoutRecoversToUsableTime() {
        prefs.edit().putString("widgets.clock.2x2", "[{}]").commit()
        val clock = Clock(2, 2, Locale.JAPAN)
        clock.load(prefs)
        assertTrue(clock.blocks.isNotEmpty())
        assertEquals("HH:mm", clock.blocks[0].pattern)
    }
}
