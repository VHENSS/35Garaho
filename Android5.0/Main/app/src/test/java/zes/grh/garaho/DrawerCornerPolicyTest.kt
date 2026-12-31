package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure-JVM contract for the independent App Drawer tile corner radius and its "Follow Home"
 * toggle: pref keys/defaults/clamping, live Home tracking, independent value, safe fallbacks,
 * and the drawing wiring that applies the resolved radius to Grid + List tiles, focus frames
 * and selection highlights without ever mutating Home's own prefs.
 */
class DrawerCornerPolicyTest {

    @Test fun cornerPrefKeysAndDefaultsAreStable() {
        assertEquals("drawer.followHomeCornerRadius", DrawerPrefs.KEY_FOLLOW_HOME_CORNER)
        assertEquals("drawer.tileCornerRadius", DrawerPrefs.KEY_TILE_CORNER)
        assertEquals(0, DrawerPrefs.MIN_TILE_CORNER_DP)
        assertEquals(32, DrawerPrefs.MAX_TILE_CORNER_DP)
        assertEquals(12, DrawerPrefs.DEFAULT_TILE_CORNER_DP)
        assertTrue(DrawerPrefs.DEFAULT_FOLLOW_HOME_CORNER)

        val p = DrawerMemoryPrefs()
        assertTrue("Follow Home defaults ON", DrawerPrefs.followHomeCornerRadius(p))
        assertEquals("independent radius defaults to 12 dp", 12, DrawerPrefs.drawerTileCornerRadius(p))
        assertEquals("Follow ON resolves the Home native default (0 dp)", 0, DrawerCornerPolicy.resolveDp(p))
        assertEquals(0, DrawerCornerPolicy.DEFAULT_HOME_RADIUS_DP)
    }

    @Test fun followOnTracksHomeVisualRadiusLive() {
        val p = DrawerMemoryPrefs()
        assertTrue(DrawerPrefs.followHomeCornerRadius(p))
        for (homeDp in listOf(0, 6, 14, 28, 32)) {
            p.edit().putInt("visual.radius", homeDp).apply()
            assertEquals("Follow ON mirrors visual.radius=$homeDp", homeDp, DrawerCornerPolicy.resolveDp(p))
        }
        // Never cached: each call reads the live Home value, and the independent value is ignored.
        p.edit().putInt(DrawerPrefs.KEY_TILE_CORNER, 3).apply()
        p.edit().putInt("visual.radius", 22).apply()
        assertEquals(22, DrawerCornerPolicy.resolveDp(p))
        p.edit().putInt("visual.radius", 9).apply()
        assertEquals(9, DrawerCornerPolicy.resolveDp(p))
    }

    @Test fun followOffUsesTheIndependentDrawerRadius() {
        val p = DrawerMemoryPrefs()
        p.edit().putInt("visual.radius", 24).apply()
        DrawerPrefs.setFollowHomeCornerRadius(p, false)
        assertFalse(DrawerPrefs.followHomeCornerRadius(p))
        assertEquals("independent default 12 while Follow is off", 12, DrawerCornerPolicy.resolveDp(p))

        DrawerPrefs.setDrawerTileCornerRadius(p, 20)
        assertEquals(20, DrawerPrefs.drawerTileCornerRadius(p))
        assertEquals(20, DrawerCornerPolicy.resolveDp(p))
        // Changing Home's radius must not move the independent drawer radius.
        p.edit().putInt("visual.radius", 4).apply()
        assertEquals(20, DrawerCornerPolicy.resolveDp(p))

        DrawerPrefs.setFollowHomeCornerRadius(p, true)
        assertEquals(4, DrawerCornerPolicy.resolveDp(p))
        assertTrue(DrawerPrefs.followHomeCornerRadius(p))
    }

    @Test fun togglePersistsAndBothDirectionsTakeEffectImmediately() {
        val p = DrawerMemoryPrefs()
        p.edit().putInt("visual.radius", 18).apply()
        DrawerPrefs.setDrawerTileCornerRadius(p, 5)
        DrawerPrefs.setFollowHomeCornerRadius(p, true)
        assertEquals(18, DrawerCornerPolicy.resolveDp(p))
        assertTrue(p.getBoolean(DrawerPrefs.KEY_FOLLOW_HOME_CORNER, false))

        DrawerPrefs.setFollowHomeCornerRadius(p, false)
        assertEquals(5, DrawerCornerPolicy.resolveDp(p))
        assertFalse(p.getBoolean(DrawerPrefs.KEY_FOLLOW_HOME_CORNER, true))

        DrawerPrefs.setFollowHomeCornerRadius(p, true)
        assertEquals(18, DrawerCornerPolicy.resolveDp(p))
    }

    @Test fun boundsClampBothModesToZeroThroughThirtyTwo() {
        val p = DrawerMemoryPrefs()
        // Follow ON: Home's own pref range is wider (0..240 in old backups) -> clamp to 0..32.
        for (raw in listOf(-5, 0, 28, 32, 33, 240)) {
            p.edit().putInt("visual.radius", raw).apply()
            assertEquals(raw.coerceIn(0, 32), DrawerCornerPolicy.resolveDp(p))
        }
        // Follow OFF: invalid stored independent values coerce to 0..32 on read.
        DrawerPrefs.setFollowHomeCornerRadius(p, false)
        p.edit().putInt(DrawerPrefs.KEY_TILE_CORNER, -9).apply()
        assertEquals(0, DrawerCornerPolicy.resolveDp(p))
        p.edit().putInt(DrawerPrefs.KEY_TILE_CORNER, 500).apply()
        assertEquals(32, DrawerCornerPolicy.resolveDp(p))
        p.edit().putInt(DrawerPrefs.KEY_TILE_CORNER, 0).apply()
        assertEquals(0, DrawerCornerPolicy.resolveDp(p))
        p.edit().putInt(DrawerPrefs.KEY_TILE_CORNER, 32).apply()
        assertEquals(32, DrawerCornerPolicy.resolveDp(p))
    }

    @Test fun settersStoreClampedValues() {
        val p = DrawerMemoryPrefs()
        DrawerPrefs.setDrawerTileCornerRadius(p, 55)
        assertEquals(32, p.getInt(DrawerPrefs.KEY_TILE_CORNER, -1))
        assertEquals(32, DrawerPrefs.drawerTileCornerRadius(p))
        DrawerPrefs.setDrawerTileCornerRadius(p, -4)
        assertEquals(0, p.getInt(DrawerPrefs.KEY_TILE_CORNER, -1))
        assertEquals(0, DrawerPrefs.drawerTileCornerRadius(p))
        DrawerPrefs.setDrawerTileCornerRadius(p, 17)
        assertEquals(17, p.getInt(DrawerPrefs.KEY_TILE_CORNER, -1))
    }

    @Test fun invalidUnknownAndWrongTypeValuesFallBackSafely() {
        // Simulate a real Android SharedPreferences type mismatch: getters throw, we must not.
        val p = DrawerMemoryPrefs(strictTypes = true)
        p.edit()
            .putString(DrawerPrefs.KEY_FOLLOW_HOME_CORNER, "not-a-boolean")
            .putString(DrawerPrefs.KEY_TILE_CORNER, "not-an-int")
            .putString("visual.radius", "not-an-int")
            .apply()
        assertTrue("wrong-typed follow flag -> default ON", DrawerPrefs.followHomeCornerRadius(p))
        assertEquals("wrong-typed independent value -> default 12", 12, DrawerPrefs.drawerTileCornerRadius(p))
        assertEquals("wrong-typed Home radius -> Home native default 0", 0, DrawerCornerPolicy.resolveDp(p))

        p.edit().clear().putBoolean(DrawerPrefs.KEY_FOLLOW_HOME_CORNER, false)
            .putString(DrawerPrefs.KEY_TILE_CORNER, "oops").apply()
        assertEquals(12, DrawerCornerPolicy.resolveDp(p))
    }

    @Test fun followOnNeverMutatesOrClearsHomePrefs() {
        val p = DrawerMemoryPrefs()
        p.edit().putInt("visual.radius", 18).putInt("visual.dynamicRadius", 7).apply()
        val before = HashMap(p.values)
        assertTrue(DrawerPrefs.followHomeCornerRadius(p))
        assertEquals(18, DrawerCornerPolicy.resolveDp(p))
        DrawerPrefs.setFollowHomeCornerRadius(p, false)
        assertEquals(18, p.getInt("visual.radius", -1))
        assertEquals(7, p.getInt("visual.dynamicRadius", -1))
        DrawerPrefs.setFollowHomeCornerRadius(p, true)
        assertEquals(18, DrawerCornerPolicy.resolveDp(p))
        assertEquals(18, p.getInt("visual.radius", -1))
        assertEquals(7, p.getInt("visual.dynamicRadius", -1))
        assertEquals(before["visual.radius"], p.values["visual.radius"])
        assertEquals(before["visual.dynamicRadius"], p.values["visual.dynamicRadius"])
    }

    @Test fun resolvePxScalesResolvedDpByDensity() {
        val p = DrawerMemoryPrefs()
        p.edit().putInt("visual.radius", 14).apply()
        assertEquals(35f, DrawerCornerPolicy.resolvePx(p, 2.5f), 0.001f)
        DrawerPrefs.setFollowHomeCornerRadius(p, false)
        DrawerPrefs.setDrawerTileCornerRadius(p, 9)
        assertEquals(13.5f, DrawerCornerPolicy.resolvePx(p, 1.5f), 0.001f)
        p.edit().putInt("visual.radius", 99).apply()
        DrawerPrefs.setFollowHomeCornerRadius(p, true)
        assertEquals(32f * 3f, DrawerCornerPolicy.resolvePx(p, 3f), 0.001f)
    }

    // ---------- Static wiring assertions (the Android View itself is not JVM-instantiable) ----------

    @Test fun gridUsesResolvedCornersAndListHasOnlyFlatRectangles() {
        val src = drawerSource()
        val listStart = src.indexOf("private fun drawList(c: Canvas)")
        val gridStart = src.indexOf("private fun drawGrid(c: Canvas)")
        assertTrue("drawList must exist before drawGrid", listStart > 0 && gridStart > listStart)
        val listBody = src.substring(listStart, gridStart)
        val gridBody = src.substring(gridStart)

        assertTrue(listBody.contains("c.drawRect(cellRect, listPaint)"))
        assertFalse(listBody.contains("home.visuals.tile("))
        assertFalse(listBody.contains("divider", ignoreCase = true))
        assertFalse(listBody.contains("drawLine("))
        assertFalse(listBody.contains("drawRoundRect("))
        assertTrue(src.contains("if (listMode) 0f else drawerCornerPx()"))
        assertTrue("Grid tiles use the resolved corner override",
            gridBody.contains("val cornerPx = drawerCornerPx()"))
        assertTrue("Grid tiles pass cornerRadiusPx to the material renderer",
            gridBody.contains("home.visuals.tile(c, cellRect, false, cornerRadiusPx = cornerPx)"))

        val focusStart = src.indexOf("private fun focusRadiusFor")
        val focusEnd = src.indexOf("private fun focusedContent", focusStart)
        assertTrue("focusRadiusFor must exist", focusStart > 0 && focusEnd > focusStart)
        val focusBody = src.substring(focusStart, focusEnd)
        assertTrue("focus frames + selection highlights use the resolved drawer corner via shared FocusFrameRenderer",
            focusBody.contains("drawerCornerPx()") && focusBody.contains("FocusFrameRenderer.resolveRadiusPx"))
        assertFalse("drawer focus must not read Home's live tile radius directly",
            focusBody.contains("home.visuals.radius"))

        val prepareStart = src.indexOf("private fun prepareDrawerMaterial")
        val prepareEnd = src.indexOf("// ---------- Open / close transitions ----------", prepareStart)
        val prepareBody = src.substring(prepareStart, prepareEnd)
        assertTrue("relief / glass-rim stamps are prepared with the resolved drawer corner",
            prepareBody.contains("home.visuals.prepare(width, height, sizes, cornerPx)"))
        assertTrue("preparation remembers the corner used", prepareBody.contains("preparedCornerPx = cornerPx"))
        assertTrue("header/search plates share the drawer corner",
            src.contains("home.visuals.tile(canvas, plate, false, cornerRadiusPx = cornerPx)"))
        assertTrue("a radius change without a layout re-prepares the stamps on draw",
            src.contains("if (drawerCornerPx() != preparedCornerPx) prepareDrawerMaterial()"))
        assertTrue("the live radius helper reads DrawerCornerPolicy each call",
            src.contains("private fun drawerCornerPx(): Float = DrawerCornerPolicy.resolvePx(home.p, d)"))
        assertFalse("drawer must never write Home's visual.radius",
            src.contains("putInt(\"visual.radius\""))
        assertFalse("drawer must never write Home's dynamic radius",
            src.contains("putInt(\"visual.dynamicRadius\""))
    }

    @Test fun visualsSupportsAnOptionalCornerOverrideWithoutChangingDefaultCalls() {
        val visuals = File(mainJavaDir(), "zes/grh/core/theme/Visuals.kt").readText()
        assertTrue("tile keeps its old signature plus an optional corner override",
            visuals.contains("fun tile(c: Canvas, rect: RectF, pressed: Boolean, alphaOverride: Int? = null, cornerRadiusPx: Float? = null)"))
        assertTrue("prepare keeps its old signature plus an optional corner override",
            visuals.contains("fun prepare(w: Int, h: Int, sizes: List<Pair<Int, Int>>, cornerRadiusPx: Float? = null)"))
        assertTrue("prepared-corner state is part of the freshness check",
            visuals.contains("private var preparedCorner: Float? = null"))
        assertTrue(visuals.contains("targets == prepared && corner == preparedCorner"))
        assertTrue("relief stamps are baked at the override corner",
            visuals.contains("Relief.create(m, cw, ch, corner)"))
        assertTrue("relief selection is corner-family aware",
            visuals.contains("asset.fits(w.roundToInt(), h.roundToInt(), corner)"))
        assertTrue("glass-rim selection is corner-family aware",
            visuals.contains("rim.fits(w.roundToInt(), h.roundToInt(), corner)"))
        assertTrue("material refresh preserves the drawer corner",
            visuals.contains("val corner = preparedCorner") &&
                visuals.contains("prepare(display.width().toInt(), display.height().toInt(), sizes, corner)"))

        val material = File(mainJavaDir(), "zes/grh/core/theme/Material.kt").readText()
        assertTrue("Relief.create keeps the old overload",
            material.contains("fun create(m: Material, w: Int, h: Int): Relief = create(m, w, h, null)"))
        assertTrue("Relief.create accepts an optional corner override",
            material.contains("fun create(m: Material, w: Int, h: Int, cornerRadiusPx: Float?): Relief"))
        assertTrue("Relief.fits accepts an optional corner family",
            material.contains("fun fits(w: Int, h: Int, cornerRadiusPx: Float?): Boolean"))
        assertTrue("Relief remembers the override corner",
            material.contains("cornerRadiusPx: Float = -1f"))
        assertTrue("relief rendering uses the override radius",
            material.contains("val corner = override?.coerceIn(0f, min(w, h) * .5f) ?: m.round(w.toFloat(), h.toFloat())"))
    }

    private fun drawerSource(): String =
        File(mainJavaDir(), "zes/grh/garaho/GarahoDrawerView.kt").readText()

    private fun mainJavaDir(): File = File(appRoot(), "src/main/java")

    private fun appRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res").isDirectory) return dir
            if (File(dir, "app/src/main/res").isDirectory) return File(dir, "app")
            dir = dir.parentFile
        }
        error("Cannot locate Main/app from ${System.getProperty("user.dir")}")
    }
}
