package zes.grh.core.anim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class MotionTest {
    private val prefs = InstrumentationRegistry.getInstrumentation().targetContext
        .getSharedPreferences("test.motion.settings", Context.MODE_PRIVATE)
    private val tile = RectF(20f, 20f, 80f, 80f)
    private val icon = RectF(35f, 35f, 65f, 65f)
    @Before @After fun clean() { prefs.edit().clear().commit() }

    private fun hasRedIconPixels(image: Bitmap): Boolean {
        for (py in 0 until image.height step 2) for (px in 0 until image.width step 2) {
            val c = image.getPixel(px, py)
            if (Color.alpha(c) > 30 && Color.red(c) > 130 && Color.red(c) > Color.blue(c) + 50 && Color.red(c) > Color.green(c) + 50) {
                return true
            }
        }
        return false
    }

    private fun hasExactColorPixels(image: Bitmap, target: Int): Boolean {
        for (py in 0 until image.height step 2) for (px in 0 until image.width step 2) {
            if (image.getPixel(px, py) == target) return true
        }
        return false
    }

    @Test fun timingCurvesReachEndpointsAndClampExtremeControlPointsSafely() {
        val spec = MotionSpec(prefs)
        assertEquals(6, MotionStyle.ordered.size)
        for (style in MotionStyle.ordered) {
            val openC = style.defaultOpenInterpolator()
            val closeC = style.defaultCloseInterpolator()
            assertEquals(0f, openC.getInterpolation(0f), 0.001f)
            assertEquals(1f, openC.getInterpolation(1f), 0.001f)
            assertEquals(0f, closeC.getInterpolation(0f), 0.001f)
            assertEquals(1f, closeC.getInterpolation(1f), 0.001f)
        }
        for (index in MotionSpec.presets.indices) {
            spec.usePreset(index)
            spec.save(prefs)
            assertEquals(index, MotionSpec(prefs).preset)
            assertArrayEquals(spec.points, MotionSpec(prefs).points, .001f)
            val curve = spec.interpolator()
            assertEquals(0f, curve.getInterpolation(0f), 0.001f)
            assertEquals(1f, curve.getInterpolation(1f), 0.001f)
            if (index == 0) assertEquals(0.42f, curve.getInterpolation(0.42f), 0.01f)
            if (index == 3) assertTrue((1..99).any { curve.getInterpolation(it / 100f) > 1f })
        }
        val extreme = listOf(
            floatArrayOf(0f, 1.3f, 0f, 1.3f),
            floatArrayOf(1f, 0f, 0f, 1f),
            floatArrayOf(1f, 0f, 1f, 0f)
        )
        for (pts in extreme) {
            for (i in 0..3) spec.points[i] = pts[i]
            val curve = spec.interpolator()
            assertEquals(0f, curve.getInterpolation(0f), 0.001f)
            assertEquals(1f, curve.getInterpolation(1f), 0.001f)
        }
        spec.usePreset(MotionSpec.presets.size)
        spec.customCurve = true
        spec.points[0] = 0.18f
        spec.points[1] = 0.74f
        spec.points[2] = 0.18f
        spec.points[3] = 1.18f
        spec.duration = 800
        spec.radius = 48
        spec.openStyle = MotionStyle.TRADITIONAL
        spec.closeStyle = MotionStyle.MODERN
        spec.unlocked = false
        spec.save(prefs)
        val restored = MotionSpec(prefs)
        assertArrayEquals(spec.points, restored.points, 0.001f)
        assertEquals(MotionSpec.presets.size, restored.preset)
        assertEquals(5, prefs.getInt("motion.preset", -1))
        assertEquals(800, restored.duration)
        assertEquals(48, restored.radius)
        assertTrue(restored.customCurve)
        assertEquals(MotionStyle.TRADITIONAL, restored.openStyle)
        assertEquals(MotionStyle.MODERN, restored.closeStyle)
        assertFalse(restored.unlocked)
    }

    @Test fun maskOffNeverKillsAnimationAcrossAllSixStylesAndFreshDefaultShowsMaskAndIcon() {
        val image = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val picture = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val customBlue = 0xFF1E3A5F.toInt()
        val scene = MotionScene().apply {
            source(tile, icon, picture, 240f, 160f)
            surface = customBlue
            tileSurface = Color.WHITE
        }
        val spec = MotionSpec(prefs)

        // Fresh-install default must be FLIPPING_TILE_PRO with both mask & icon visible!
        assertEquals(MotionStyle.FLIPPING_TILE_PRO, spec.openStyle)
        assertEquals(MotionStyle.FLIPPING_TILE_PRO, spec.closeStyle)
        assertTrue(spec.openEnabled && spec.closeEnabled)
        assertTrue(spec.openMaskEnabled && spec.closeMaskEnabled)

        fun frame(open: Boolean, t: Float, p: Float = t, maskEnv: Float = 1f) {
            image.eraseColor(Color.TRANSPARENT)
            scene.draw(canvas, 240f, 160f, 1f, spec, open, t, p, maskEnvelope = maskEnv)
        }

        // Verify fresh-install default FLIPPING_TILE renders BOTH solid mask AND crisp un-mirrored icon!
        frame(true, 0.75f, 0.75f, maskEnv = 1f)
        assertTrue("fresh FLIPPING_TILE open draws red icon above mask", hasRedIconPixels(image))
        assertTrue("fresh FLIPPING_TILE open draws solid mask surface", hasExactColorPixels(image, customBlue))
        frame(false, 0.25f, 0.25f, maskEnv = 1f)
        assertTrue("fresh FLIPPING_TILE close draws red icon above mask", hasRedIconPixels(image))
        assertTrue("fresh FLIPPING_TILE close draws solid mask surface", hasExactColorPixels(image, customBlue))

        // 1. CRITICAL INVARIANT (Bug #1): Using REAL openCurveFor() / closeCurveFor(), when Mask is OFF
        //    (even with overlayIcon=false & openTileFade=true), ALL 8 Open & ALL 8 Close styles draw
        //    ZERO solid blue transition mask anywhere AND STILL visibly animate Layer B across mid-flight!
        for (style in MotionStyle.ordered) {
            spec.openStyle = style
            spec.closeStyle = style
            spec.customCurve = false
            spec.openMaskEnabled = false
            spec.closeMaskEnabled = false
            spec.showIconOnOpenMask = false
            spec.showIconOnCloseMask = false
            spec.openTileFade = true
            spec.closeTileFade = true
            spec.radius = 24
            spec.keepConstantCornerRadius = false

            val openCurve = spec.openCurveFor()
            val closeCurve = spec.closeCurveFor()

            // Open with real curve: check early/mid/late frames (skipping FLIPPING_TILE exact 90° instant).
            val openSamples = if (style == MotionStyle.FLIPPING_TILE) listOf(0.25f, 0.65f) else listOf(0.30f, 0.50f, 0.65f)
            for (t in openSamples) {
                val p = openCurve.getInterpolation(t)
                frame(true, t, p, maskEnv = 1f)
                assertFalse("openMask OFF draws ZERO custom mask surface ($style t=$t)", hasExactColorPixels(image, customBlue))
                assertEquals("openMask OFF leaves screen corner transparent ($style t=$t)", Color.TRANSPARENT, image.getPixel(3, 3))
                assertTrue("openMask OFF STILL visibly animates icon ($style t=$t)", hasRedIconPixels(image))
            }

            // Close with real curve: check early/mid/late frames (catches premature melt extinction!).
            val closeSamples = when {
                style == MotionStyle.FLIPPING_TILE -> listOf(0.20f, 0.65f)
                style == MotionStyle.VERTICAL_SLIDE || style == MotionStyle.CENTER_SCALE -> listOf(0.08f, 0.15f, 0.25f)
                else -> listOf(0.25f, 0.50f, 0.70f)
            }
            for (t in closeSamples) {
                val p = closeCurve.getInterpolation(t)
                frame(false, t, p, maskEnv = 1f)
                assertFalse("closeMask OFF draws ZERO custom mask surface ($style t=$t)", hasExactColorPixels(image, customBlue))
                assertEquals("closeMask OFF leaves screen corner transparent ($style t=$t)", Color.TRANSPARENT, image.getPixel(3, 3))
                assertTrue("closeMask OFF STILL visibly animates icon ($style t=$t)", hasRedIconPixels(image))
            }

            // 2. When openMaskEnabled == true, Layer A renders custom mask color and honors keepConstantCornerRadius!
            spec.openMaskEnabled = true
            spec.showIconOnOpenMask = false
            spec.showIconOnCloseMask = false
            spec.openTileFade = false
            frame(true, 1f, 1f, maskEnv = 1f)
            assertEquals("openMask ON renders custom mask color center ($style)", customBlue, image.getPixel(120, 80))
            assertEquals("openMask ON collapses corner to sharp when keepConstantCornerRadius=false ($style)", customBlue, image.getPixel(1, 1))

            spec.showIconOnOpenMask = true
            spec.showIconOnCloseMask = true
            frame(true, 1f, 1f, maskEnv = 1f)
            assertTrue("Layer B icon strictly ABOVE custom mask surface ($style)", hasRedIconPixels(image))

            // 3. Keep Constant Corner Radius: corner pixel (1,1) stays TRANSPARENT at full screen t=1.0!
            spec.keepConstantCornerRadius = true
            spec.radius = 36
            spec.showIconOnOpenMask = false
            spec.showIconOnCloseMask = false
            val fFull = scene.evaluate(240f, 160f, 1f, spec, true, 1f, 1f)
            assertTrue("keepConstantCornerRadius holds >= 30px at full screen ($style)", fFull.cornerRadius >= 30f)
            frame(true, 1f, 1f, maskEnv = 1f)
            assertEquals("constant rounded corner clips (1,1) cleanly at full screen ($style)", Color.TRANSPARENT, image.getPixel(1, 1))
            assertEquals("center still solid custom mask color ($style)", customBlue, image.getPixel(120, 80))
            spec.keepConstantCornerRadius = false
        }

        // 4. Verify MODERN user-adjustable corner radius (0dp sharp, 12dp < 40dp, keepConstantCornerRadius)
        //    and real-curve Close icon follow!
        spec.openStyle = MotionStyle.MODERN
        spec.closeStyle = MotionStyle.MODERN
        spec.customCurve = false
        spec.openMaskEnabled = true
        spec.closeMaskEnabled = true
        spec.openTileFade = true
        spec.closeTileFade = true
        spec.showIconOnOpenMask = true
        spec.showIconOnCloseMask = true
        val mOpenCurve = spec.openCurveFor()
        val mCloseCurve = spec.closeCurveFor()

        scene.fromRadius = 0f
        spec.keepConstantCornerRadius = false
        spec.radius = 0
        val mZeroOpenR = scene.evaluate(240f, 160f, 1f, spec, true, 0.40f, mOpenCurve.getInterpolation(0.40f)).cornerRadius
        val mZeroCloseR = scene.evaluate(240f, 160f, 1f, spec, false, 0.45f, mCloseCurve.getInterpolation(0.45f)).cornerRadius
        assertTrue("MODERN open radius=0dp renders sharp corners ($mZeroOpenR)", mZeroOpenR < 1f)
        assertTrue("MODERN close radius=0dp renders sharp corners ($mZeroCloseR)", mZeroCloseR < 1f)

        spec.radius = 12
        val mSmallOpenR = scene.evaluate(240f, 160f, 1f, spec, true, 0.25f, 0.45f).cornerRadius
        val mSmallCloseR = scene.evaluate(240f, 160f, 1f, spec, false, 0.45f, mCloseCurve.getInterpolation(0.45f)).cornerRadius
        spec.radius = 40
        val mLargeOpenR = scene.evaluate(240f, 160f, 1f, spec, true, 0.25f, 0.45f).cornerRadius
        val mLargeCloseR = scene.evaluate(240f, 160f, 1f, spec, false, 0.45f, mCloseCurve.getInterpolation(0.45f)).cornerRadius
        assertTrue("MODERN open scales with slider ($mSmallOpenR < $mLargeOpenR)", mLargeOpenR > mSmallOpenR + 20f)
        assertTrue("MODERN close scales with slider ($mSmallCloseR < $mLargeCloseR)", mLargeCloseR > mSmallCloseR + 20f)

        spec.keepConstantCornerRadius = true
        spec.radius = 36
        assertTrue("MODERN open holds constant radius at t=1.0", scene.evaluate(240f, 160f, 1f, spec, true, 1f, 1f).cornerRadius >= 34f)
        assertTrue("MODERN close holds constant radius at t=0.0", scene.evaluate(240f, 160f, 1f, spec, false, 0f, 0f).cornerRadius >= 34f)
        spec.keepConstantCornerRadius = false

        for (closeMask in listOf(true, false)) {
            spec.closeMaskEnabled = closeMask
            val f50 = scene.evaluate(240f, 160f, 1f, spec, false, 0.50f, mCloseCurve.getInterpolation(0.50f))
            val c50 = f50.cardAlpha
            val i50Show = f50.showIcon
            val i50Alpha = f50.iconAlpha
            val f70 = scene.evaluate(240f, 160f, 1f, spec, false, 0.70f, mCloseCurve.getInterpolation(0.70f))
            val i70Show = f70.showIcon
            val i70Alpha = f70.iconAlpha
            val f85 = scene.evaluate(240f, 160f, 1f, spec, false, 0.85f, mCloseCurve.getInterpolation(0.85f))
            val x85 = f85.iconCenterX
            val y85 = f85.iconCenterY
            assertTrue("MODERN close (mask=$closeMask) card solid at t=0.50 ($c50)", c50 >= 0.99f)
            assertTrue("MODERN close (mask=$closeMask) icon strong at t=0.50 ($i50Alpha)", i50Show && i50Alpha >= 0.45f)
            assertTrue("MODERN close (mask=$closeMask) icon full at t=0.70 ($i70Alpha)", i70Show && i70Alpha >= 0.90f)
            assertTrue("MODERN close (mask=$closeMask) converges onto target icon X ($x85)", abs(x85 - icon.centerX()) < 14f)
            assertTrue("MODERN close (mask=$closeMask) converges onto target icon Y ($y85)", abs(y85 - icon.centerY()) < 14f)
            frame(false, 0.70f, mCloseCurve.getInterpolation(0.70f), maskEnv = if (closeMask) 1f else 0f)
            assertTrue("MODERN close (mask=$closeMask) paints red icon at t=0.70", hasRedIconPixels(image))
        }

        // 5. Verify status-bar zero shadow flash on CENTER_SCALE & VERTICAL_SLIDE at top edge (t=0 Close / t=1 Open),
        //    independent Open vs Close duration scaling, and exact visual-mirror reverse playback of CENTER_SCALE Close!
        spec.openMaskEnabled = true
        spec.closeMaskEnabled = true
        val freshSpec = MotionSpec(prefs)
        assertEquals(350, freshSpec.duration)
        assertEquals(350, freshSpec.closeDuration)
        assertEquals(470L, spec.openDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(470L, spec.closeDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(470L, spec.openDurationMs(MotionStyle.VERTICAL_SLIDE))
        assertEquals(470L, spec.closeDurationMs(MotionStyle.VERTICAL_SLIDE))
        spec.duration = 700
        spec.closeDuration = 175
        assertEquals(940L, spec.openDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(235L, spec.closeDurationMs(MotionStyle.CENTER_SCALE))
        spec.duration = 350
        spec.closeDuration = 350

        // Simultaneous 100% -> 70% shrink & 1.0 -> 0.0 fade on CENTER_SCALE Close (no opacity hold plateau).
        spec.openStyle = MotionStyle.CENTER_SCALE
        spec.closeStyle = MotionStyle.CENTER_SCALE
        spec.showIconOnCloseMask = true
        spec.radius = 24
        val csCloseCurve = spec.closeCurveFor()
        for (constCorner in listOf(false, true)) {
            spec.keepConstantCornerRadius = constCorner
            val f0 = scene.evaluate(240f, 160f, 1f, spec, false, 0f, 0f)
            assertEquals("t=0 scale=1.0 width ($constCorner)", 240f, f0.card.width(), 0.01f)
            assertEquals("t=0 scale=1.0 height ($constCorner)", 160f, f0.card.height(), 0.01f)
            assertEquals("t=0 alpha=1.0 ($constCorner)", 1f, f0.cardAlpha, 0.001f)
            assertEquals("t=0 iconAlpha=1.0 ($constCorner)", 1f, f0.iconAlpha, 0.001f)
            assertEquals("t=0 cornerRadius ($constCorner)", if (constCorner) 24f else 0f, f0.cornerRadius, 0.01f)

            val pMid = csCloseCurve.getInterpolation(0.5f)
            val fMid = scene.evaluate(240f, 160f, 1f, spec, false, 0.5f, pMid)
            val midScaleW = fMid.card.width() / 240f
            val midScaleH = fMid.card.height() / 160f
            assertEquals("t=0.5 exact center X ($constCorner)", 120f, fMid.card.centerX(), 0.01f)
            assertEquals("t=0.5 exact center Y ($constCorner)", 80f, fMid.card.centerY(), 0.01f)
            assertEquals("t=0.5 uniform scale ($constCorner)", midScaleW, midScaleH, 0.001f)
            assertTrue("t=0.5 shrunk below 1.0 and above 0.70 ($midScaleW)", midScaleW < 1f && midScaleW > 0.70f)
            assertTrue("t=0.5 simultaneous fade (no plateau, alpha=${fMid.cardAlpha})", fMid.cardAlpha < 1f && fMid.cardAlpha > 0f)
            assertEquals("t=0.5 alpha == 1 - easedT", 1f - pMid, fMid.cardAlpha, 0.001f)
            assertEquals("t=0.5 iconAlpha lockstep with cardAlpha", fMid.cardAlpha, fMid.iconAlpha, 0.001f)

            val f1 = scene.evaluate(240f, 160f, 1f, spec, false, 1f, 1f)
            assertEquals("t=1 scale=0.70 width ($constCorner)", 240f * 0.70f, f1.card.width(), 0.01f)
            assertEquals("t=1 scale=0.70 height ($constCorner)", 160f * 0.70f, f1.card.height(), 0.01f)
            assertEquals("t=1 exact center X ($constCorner)", 120f, f1.card.centerX(), 0.01f)
            assertEquals("t=1 exact center Y ($constCorner)", 80f, f1.card.centerY(), 0.01f)
            assertEquals("t=1 alpha=0.0 ($constCorner)", 0f, f1.cardAlpha, 0.001f)
            assertEquals("t=1 iconAlpha=0.0 ($constCorner)", 0f, f1.iconAlpha, 0.001f)
            assertFalse("t=1 icon hidden ($constCorner)", f1.showIcon)
            assertEquals("t=1 backdropScrim=0.0 ($constCorner)", 0f, f1.backdropScrim, 0.001f)
            assertEquals("t=1 shadowStrength=0.0 ($constCorner)", 0f, f1.shadowStrength, 0.001f)
            assertEquals("t=1 cornerRadius=24 ($constCorner)", 24f, f1.cornerRadius, 0.01f)
            assertEquals("t=1 gridScale=1.0 ($constCorner)", 1f, f1.gridScale, 0.001f)
        }
        spec.keepConstantCornerRadius = false

        for (pageStyle in listOf(MotionStyle.CENTER_SCALE, MotionStyle.VERTICAL_SLIDE)) {
            spec.openStyle = pageStyle
            spec.closeStyle = pageStyle
            val c0 = scene.evaluate(240f, 160f, 1f, spec, false, 0f, 0f)
            assertEquals("zero topEdgeShadow at t=0 Close ($pageStyle)", 0f, c0.topEdgeShadowAlpha, 0.001f)
            assertEquals("zero hairline at t=0 Close ($pageStyle)", 0f, c0.hairlineAlpha, 0.001f)
            assertEquals("zero outer shadow at t=0 Close ($pageStyle)", 0f, c0.shadowStrength, 0.001f)
            assertEquals("zero backdropScrim pop at t=0 Close ($pageStyle)", 0f, c0.backdropScrim, 0.001f)
            val o1 = scene.evaluate(240f, 160f, 1f, spec, true, 1f, 1f)
            assertEquals("zero topEdgeShadow at t=1 Open ($pageStyle)", 0f, o1.topEdgeShadowAlpha, 0.001f)
            assertEquals("zero hairline at t=1 Open ($pageStyle)", 0f, o1.hairlineAlpha, 0.001f)
            assertEquals("zero outer shadow at t=1 Open ($pageStyle)", 0f, o1.shadowStrength, 0.001f)
            assertEquals("zero backdropScrim at t=1 Open ($pageStyle)", 0f, o1.backdropScrim, 0.001f)
            if (pageStyle == MotionStyle.VERTICAL_SLIDE) {
                val c50 = scene.evaluate(240f, 160f, 1f, spec, false, 0.50f, spec.closeCurveFor().getInterpolation(0.50f))
                assertEquals("VERTICAL_SLIDE holds solid alpha=1.0 at t=0.50", 1f, c50.cardAlpha, 0.001f)
            }
            val cEnd = scene.evaluate(240f, 160f, 1f, spec, false, 1f, 1f)
            assertEquals("page sheet dissolves to 0.0 at t=1.0 ($pageStyle)", 0f, cEnd.cardAlpha, 0.001f)
        }

        // 6. Verify FLIPPING_TILE 90° midpoint timing with real curve (not flashing past in 2 frames).
        spec.openStyle = MotionStyle.FLIPPING_TILE
        spec.closeStyle = MotionStyle.FLIPPING_TILE
        spec.openMaskEnabled = true
        spec.closeMaskEnabled = true
        val flipOpenCurve = spec.openCurveFor()
        assertTrue("FLIPPING_TILE open still on tile front at t=0.25", scene.evaluate(240f, 160f, 1f, spec, true, 0.25f, flipOpenCurve.getInterpolation(0.25f)).showingTileFront)
        assertFalse("FLIPPING_TILE open crossed to app face by t=0.65", scene.evaluate(240f, 160f, 1f, spec, true, 0.65f, flipOpenCurve.getInterpolation(0.65f)).showingTileFront)
    }

    @Test fun actualTileSurvivesAllFollowingReturnsAndNoFinalMaskFlash() {
        val scene = MotionScene().apply { surface = Color.BLUE }
        val image = Bitmap.createBitmap(240,160,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val snapshot = Bitmap.createBitmap(60,60,Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.GREEN)
            Canvas(this).drawRect(4f,4f,22f,22f,Paint().apply { color = Color.YELLOW })
        }
        val glyph = Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val spec = MotionSpec(prefs)
        for (style in MotionStyle.ordered) {
            spec.openStyle = style
            spec.closeStyle = style
            scene.source(tile,icon,glyph,240f,160f)
            scene.setTileSnapshot(snapshot)
            for (opening in listOf(false,true)) for (icons in listOf(false,true)) {
                spec.showIconOnOpenMask = icons
                spec.showIconOnCloseMask = icons
                val t = if (opening) .76f else .04f
                image.eraseColor(Color.TRANSPARENT)
                scene.draw(canvas,240f,160f,1f,spec,opening,t,t,maskEnvelope=1f)
                assertEquals("floating glyph $style $opening $icons", icons, hasRedIconPixels(image))
            }
            spec.showIconOnOpenMask=false
            if (style.followsIcon) {
                for (tick in 82..100) {
                    val t=tick/100f
                    val p=spec.closeCurveFor().getInterpolation(t)
                    image.eraseColor(Color.TRANSPARENT)
                    scene.drawMotion(canvas,240f,160f,1f,spec,false,t,p)
                    assertTrue("snapshot $style $t",hasExactColorPixels(image,Color.GREEN))
                    assertTrue("unmirrored content $style $t",hasExactColorPixels(image,Color.YELLOW))
                }
                assertEquals(Color.YELLOW,image.getPixel(32,32))
                assertEquals(Color.GREEN,image.getPixel(65,65))
            }
            image.eraseColor(Color.TRANSPARENT)
            scene.drawMaskSurface(canvas,240f,160f,1f,spec,false,1f,1f,1f)
            assertFalse("late mask $style",hasExactColorPixels(image,Color.BLUE))
            assertEquals(1,canvas.saveCount)
        }
    }

    @Test fun fullBleedIconWithoutSnapshotCanLandInASmallTile() {
        val glyph = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val scene = MotionScene().apply { source(tile, tile, glyph, 240f, 160f) }
        val spec = MotionSpec(prefs)
        for (style in MotionStyle.ordered) {
            spec.closeStyle = style
            val curve = spec.closeCurveFor()
            for (step in 0..100) {
                val t = step / 100f
                val frame = scene.evaluate(240f, 160f, 1f, spec, false, t, curve.getInterpolation(t))
                assertTrue(frame.iconSize.isFinite())
                if (step == 14 && style.followsIcon)
                    assertTrue("early icon $style", frame.showIcon && frame.iconAlpha > .2f)
            }
        }
    }

    @Test fun flipsUseDistinctTimingAndAnExactFullScreenReturnOrigin() {
        val scene = MotionScene()
        val spec = MotionSpec(prefs)
        scene.source(tile,icon,null,240f,160f)
        for (style in listOf(MotionStyle.FLIPPING_TILE,MotionStyle.FLIPPING_TILE_PRO)) {
            spec.closeStyle=style
            val start=scene.evaluate(240f,160f,1f,spec,false,0f,0f)
            assertEquals(RectF(0f,0f,240f,160f),start.card)
            assertEquals(0f,start.rotateYDeg,0f)
        }
        val regular=MotionStyle.FLIPPING_TILE
        val pro=MotionStyle.FLIPPING_TILE_PRO
        assertEquals(420L,spec.closeDurationMs(regular))
        assertEquals(310L,spec.openDurationMs(pro))
        assertEquals(300L,spec.closeDurationMs(pro))
        assertTrue(spec.closeCurveFor(regular).getInterpolation(.10f)<.04f)
        assertTrue(spec.closeCurveFor(pro).getInterpolation(.10f)>.3f)
        spec.openStyle=pro
        for (step in 0..100) {
            val p=step/100f
            val f=scene.evaluate(240f,160f,1f,spec,true,.10f,p)
            assertEquals(p<.5f,f.showingTileFront)
            assertEquals(if(p<.5f) 180f*p else 180f*(p-1f),f.rotateYDeg,.001f)
            assertEquals(12f,f.cameraDistFactor,.001f)
            val back=scene.evaluate(240f,160f,1f,spec,false,.10f,p)
            assertEquals(p>=.5f,back.showingTileFront)
            assertEquals(if(p<.5f) -180f*p else 180f*(1f-p),back.rotateYDeg,.001f)
        }
        scene.clearBounds()
        for(style in listOf(MotionStyle.CENTER_SCALE,MotionStyle.VERTICAL_SLIDE,pro)){
            spec.closeStyle=style
            assertEquals(RectF(0f,0f,240f,160f),scene.evaluate(240f,160f,1f,spec,false,0f,0f).card)
            assertFalse(scene.evaluate(240f,160f,1f,spec,false,.45f,.45f).card.isEmpty)
        }
    }

    @Test fun entranceTransformsKeepCanvasBalancedAndFinishAtTilePosition() {
        val bitmap = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val curve = MotionSpec(prefs).interpolator()
        val paint = Paint().apply { color = Color.RED }
        for (continuous in listOf(false, true)) for (style in 0..2) {
            for (step in 0..10) {
                bitmap.eraseColor(Color.TRANSPARENT)
                val count = canvas.save()
                enterTile(canvas, tile, 1234, 1, 456, 240f, 160f, style, step / 10f, curve, continuous)
                canvas.drawRect(tile, paint)
                canvas.restoreToCount(count)
                assertEquals(1, canvas.saveCount)
                if (step == 0 && !continuous) assertEquals(Color.TRANSPARENT, bitmap.getPixel(50, 50))
                if (step == 0 && continuous) assertNotEquals(Color.TRANSPARENT, bitmap.getPixel(50, 50))
                if (step == 10) assertEquals(Color.RED, bitmap.getPixel(50, 50))
            }
        }
    }

    @Test fun closingInterpolatorIsBoundedAndPreservesEndpointsEvenForSpringPresets() {
        val spec = MotionSpec(prefs)
        for (index in MotionSpec.presets.indices) {
            spec.usePreset(index)
            val close = spec.closingInterpolator()
            assertEquals(0f, close.getInterpolation(0f), 0.001f)
            assertEquals(1f, close.getInterpolation(1f), 0.001f)
            var prev = 0f
            for (step in 1..40) {
                val cur = close.getInterpolation(step / 40f)
                assertTrue("closing curve bounded [0,1] preset=$index", cur in -0.001f..1.001f)
                assertTrue("closing curve monotonic preset=$index", cur + 0.001f >= prev)
                prev = cur
            }
        }
    }
}
