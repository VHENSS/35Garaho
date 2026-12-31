package zes.grh.core

import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.os.Build
import android.content.res.Configuration
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import zes.grh.core.icon.IcoDecoder
import zes.grh.core.icon.IconStore
import zes.grh.core.theme.Backdrop
import zes.grh.core.theme.Material
import zes.grh.core.theme.Relief
import zes.grh.core.theme.rgb
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class VisualTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val context = instr.targetContext
    private val prefs = context.getSharedPreferences("visual-render-tests", Context.MODE_PRIVATE)
    @Before @After fun clear() { prefs.edit().clear().commit() }

    @Test fun allReliefFinishesRenderOuterAndInsetShadows() {
        val colors = listOf(0xE4E7EC,0xC8CDD4,0x2B2E33,0xF4F5F7,0xFFFFFF,0xFFFFFF,0x141518,0x000000,0x0D0E10)
        colors.forEachIndexed { variant, color ->
            prefs.edit().putInt("visual.theme",1).putInt("visual.neo",variant).putInt("visual.radius",9).commit()
            val m = Material(prefs,1f)
            val stamp = Relief.create(m,140,96)
            assertEquals(rgb(color), m.face)
            assertEquals(m.face, stamp.up.getPixel(stamp.up.width/2, stamp.up.height/2))
            assertFalse(stamp.up.sameAs(stamp.down))
            assertEquals(Color.TRANSPARENT, stamp.up.getPixel(0,0))
            val canvas = Canvas(Bitmap.createBitmap(240,156,Bitmap.Config.ARGB_8888))
            val tile = RectF(50f,30f,190f,126f)
            stamp.draw(canvas,tile,true,RectF(),Paint())
            stamp.draw(canvas,tile,false,RectF(),Paint())
        }
    }

    @Test fun staticBackdropMatchesOrientationAndDisablesBlur() {
        prefs.edit().putInt("visual.theme", 2).putBoolean("visual.blur", true).commit()
        for ((w,h) in listOf(1280 to 800,800 to 1280)) {
            val scene = Backdrop.create(context,Material(prefs, 1f),w,h)
            val wall = requireNotNull(scene.wall)
            val frost = requireNotNull(scene.blurred)
            assertEquals(w.toFloat()/h, wall.width.toFloat()/wall.height, .01f)
            assertEquals(w.toFloat()/h, frost.width.toFloat()/frost.height, .01f)
            assertNotEquals(frost.getPixel(0,0), frost.getPixel(frost.width-1, frost.height-1))
        }
        prefs.edit().putBoolean("visual.blur",false).commit()
        assertNull(Backdrop.create(context,Material(prefs,1f),320,180).blurred)
    }

    @Test fun icoSelectsLargestEmbeddedPng() {
        fun png(n: Int, color: Int): ByteArray {
            val bmp = Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888)
            bmp.eraseColor(color)
            return ByteArrayOutputStream().apply { bmp.compress(Bitmap.CompressFormat.PNG,100,this) }.toByteArray()
        }
        val small = png(16, Color.RED)
        val big = png(256, Color.BLUE)
        val b = ByteBuffer.allocate(38 + small.size + big.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0).putShort(1).putShort(2)
        b.put(16).put(16).putShort(0).putShort(1).putShort(32).putInt(small.size).putInt(38)
        b.put(0).put(0).putShort(0).putShort(1).putShort(32).putInt(big.size).putInt(38 + small.size)
        val decoded = requireNotNull(IcoDecoder.decode(b.put(small).put(big).array()))
        assertEquals(256, decoded.width)
        assertEquals(Color.BLUE, decoded.getPixel(0, 0))
    }

    @Test fun asynchronousSystemIconsHonorAllFiveMasks() {
        val component = ComponentName(context.packageName, context.packageName + ".ui.launcher.Home")
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try {
            repeat(5) { shape ->
                prefs.edit().putBoolean("visual.uniform",true).putInt("visual.shape",shape).commit()
                val latch = CountDownLatch(1)
                val store = IconStore(context, prefs, scope) { latch.countDown() }
                instr.runOnMainSync { store.get(component) }
                assertTrue("icon timed out", latch.await(10, TimeUnit.SECONDS))
                var result: Bitmap? = null
                instr.runOnMainSync { result = store.get(component) }
                val bitmap = requireNotNull(result)
                assertEquals(if (shape == 1) 255 else 0, Color.alpha(bitmap.getPixel(0,0)))
                assertEquals(255, Color.alpha(bitmap.getPixel(bitmap.width/2,bitmap.height/2)))
            }
        } finally { scope.cancel() }
    }

    @Test fun dynamicUsesCurrentSystemTonesOrFallsBackToSeed() {
        prefs.edit().putInt("visual.theme",3).putInt("visual.dynamicSeed",Color.MAGENTA).commit()
        for (night in listOf(false,true)) {
            val override = Configuration(context.resources.configuration)
            override.uiMode = (override.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            val configured = context.createConfigurationContext(override)
            val m = Material(prefs,1f,configured)
            val colors = requireNotNull(m.palette)
            assertEquals(night,colors.dark)
            assertTrue(m.flat)
            assertFalse(m.glass)
            if (Build.VERSION.SDK_INT >= 31) {
                assertTrue(colors.fromSystem)
                val base = if (night) android.R.color.system_neutral2_900 else android.R.color.system_neutral2_100
                val face = if (night) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_10
                assertEquals(configured.getColor(base),m.base)
                assertEquals(configured.getColor(face),m.face)
            } else {
                assertFalse(colors.fromSystem)
                prefs.edit().putInt("visual.dynamicPalette",1).commit()
                assertEquals(colors,Material(prefs,1f,configured).palette)
                prefs.edit().putInt("visual.dynamicPalette",0).commit()
            }
        }
    }

    @Test fun dynamicPaletteKeepsFlatValuesAndWallpaperSeparate() {
        prefs.edit().putInt("visual.accent",Color.GREEN).putInt("visual.face",Color.YELLOW)
            .putInt("visual.base",Color.BLUE).putInt("visual.wall",2).putInt("visual.radius",18)
            .putInt("visual.alpha",50).commit()
        val flat = Material(prefs,2f,context)
        prefs.edit().putInt("visual.theme",3).putInt("visual.dynamicPalette",1)
            .putInt("visual.dynamicRadius",9).putInt("visual.dynamicSeed",Color.RED)
            .putInt("visual.dynamicAlpha",80).commit()
        val dynamic = Material(prefs,2f,context)
        assertEquals(0,dynamic.source)
        assertEquals(18f,dynamic.radius,0f)
        assertEquals(204,Color.alpha(dynamic.face))
        assertNotEquals(Backdrop.image(context),Backdrop.image(context,true))
        prefs.edit().putInt("visual.dynamicSeed",Color.CYAN).commit()
        assertNotEquals(dynamic.accent,Material(prefs,2f,context).accent)
        prefs.edit().putInt("visual.theme",0).commit()
        val restored = Material(prefs,2f,context)
        assertEquals(flat.face,restored.face)
        assertEquals(flat.base,restored.base)
        assertEquals(flat.radius,restored.radius,0f)
        assertEquals(flat.source,restored.source)
        assertEquals(flat.accent,restored.accent)
    }

    @Test fun dynamicContrastsAcrossWallpaperAndTransparencyExtremes() {
        prefs.edit().putInt("visual.theme",3).putInt("visual.dynamicWall",1).commit()
        for (source in 0..2) for (mode in 1..2) for (alpha in listOf(0,50,100)) {
            val input = if (mode == 1) Color.BLACK else Color.WHITE
            prefs.edit().putInt("visual.dynamicPalette",source).putInt("visual.dynamicMode",mode)
                .putInt("visual.dynamicSeed",input).putInt("visual.dynamicAlpha",alpha)
                .putInt("visual.dynamicBase",input).putInt("visual.dynamicFace",input)
                .putInt("visual.dynamicAccent",if (mode == 1) Color.WHITE else Color.BLACK).commit()
            val m = Material(prefs,1f,context)
            val palette = requireNotNull(m.palette)
            assertEquals(mode == 2,palette.dark)
            for (wall in listOf(Color.BLACK,Color.WHITE)) {
                val base = ColorUtils.compositeColors(palette.wallpaperTint,wall)
                val background = ColorUtils.compositeColors(m.face,base)
                assertTrue(ColorUtils.calculateContrast(m.ink,background) >= 4.5)
                assertTrue(ColorUtils.calculateContrast(m.accent,background) >= 4.5)
            }
        }
    }
}
