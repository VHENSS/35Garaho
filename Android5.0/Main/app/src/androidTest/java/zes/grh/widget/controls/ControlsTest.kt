package zes.grh.widget.controls

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import zes.grh.R

/** Offscreen rendering only. No launches, permission changes, media keys or settings writes. */
@RunWith(AndroidJUnit4::class)
class ControlsTest {
    private val instr = InstrumentationRegistry.getInstrumentation()

    private class RenderHost(context: Context) : Activity() {
        init {
            attachBaseContext(context)
        }
        override fun getTheme(): android.content.res.Resources.Theme = baseContext.theme
        override fun getSystemService(name: String): Any? = baseContext.getSystemService(name)
    }

    private fun testWidget(radius: Int? = null, block: (Controls, Activity) -> Unit) {
        var failure: Throwable? = null
        instr.runOnMainSync {
            runCatching {
                val host = RenderHost(instr.targetContext)
                val base = instr.targetContext.getSharedPreferences("control-render-tests", Context.MODE_PRIVATE)
                val config = object : SharedPreferences by base {
                    override fun getInt(key: String?, fallback: Int) =
                        if (key == "controls.coverRadius" && radius != null) radius else fallback
                }
                val controls = Controls(host,config) {}
                try {
                    if (radius != null) controls.start()
                    block(controls,host)
                } finally {
                    controls.destroy()
                }
            }.onFailure { failure = it }
        }
        failure?.let { throw it }
    }

    private fun render(controls: Controls, type: String, expanded: Boolean = false): Bitmap {
        val h = if (expanded) 400 else 200
        val image = Bitmap.createBitmap(400,h,Bitmap.Config.ARGB_8888)
        controls.draw(type,Canvas(image),400f,h.toFloat(),expanded,Color.BLACK,Color.BLUE,Typeface.SANS_SERIF)
        return image
    }

    private fun Bitmap.count(left: Int, top: Int, right: Int, bottom: Int): Int {
        var visible = 0
        for (y in top until bottom) for (x in left until right) {
            if (Color.alpha(getPixel(x,y)) > 0) visible++
        }
        return visible
    }

    @Test fun compactAndExpandedMusicHaveTitleAndThreeKeys() = testWidget { controls,_ ->
        for (expanded in listOf(false,true)) {
            val image = render(controls,"music",expanded)
            val titleY = if (expanded) 277 else 53
            val controlsY = if (expanded) 345 else 137
            assertTrue("album title",image.count(15,titleY-21,385,titleY+21) > 30)
            for (cx in listOf(84,200,316)) {
                assertTrue("music key at $cx",image.count(cx-30,controlsY-30,cx+30,controlsY+30) > 20)
            }
            if (expanded) assertTrue("album cover",image.count(100,30,300,230)>35000)
            else assertEquals("no cover on compact tile",0,image.count(0,0,400,15))
        }
    }

    @Test fun albumRadiusRangesFromSquareToCircle() {
        for (percent in listOf(0,25,50)) testWidget(percent) { controls,_ ->
            val image = render(controls,"music",true)
            assertEquals("center of cover",true,Color.alpha(image.getPixel(200,128))>0)
            assertEquals("outer corner",percent == 0,Color.alpha(image.getPixel(99,27))>0)
            assertEquals("quarter radius",percent < 50,Color.alpha(image.getPixel(114,43))>0)
        }
    }

    @Test fun levelKeysUseFiveSeparateHorizontalSlotsInOrder() = testWidget { controls,host ->
        val image = render(controls,"controls")
        val ids = intArrayOf(R.drawable.ic_brightness_down,R.drawable.ic_brightness_up,
            R.drawable.ic_volume_down,R.drawable.ic_volume_up,R.drawable.ic_volume_mute)
        for ((i,id) in ids.withIndex()) {
            val expected = Bitmap.createBitmap(80,200,Bitmap.Config.ARGB_8888)
            val glyph = requireNotNull(host.getDrawable(id)).mutate()
            glyph.setTint(Color.BLACK)
            glyph.setBounds(18,78,61,121)
            glyph.draw(Canvas(expected))
            val actual = Bitmap.createBitmap(image,i*80,0,80,200)
            assertTrue("empty key $i",actual.count(0,0,80,200)>20)
            assertTrue("incorrect glyph or position $i",expected.sameAs(actual))
        }
    }
}
