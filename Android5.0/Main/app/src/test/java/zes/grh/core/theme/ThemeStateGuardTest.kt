package zes.grh.core.theme

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.FocusAndLayerConfig
import java.io.File

/** Lossless theme isolation: Flat/Neumorphism/Glass ↔ Modern, and legacy one-click recovery. */
class ThemeStateGuardTest {
    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? = map[k] as? MutableSet<String> ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { pending.clear(); map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    private fun roundTrip(theme: Int): MemoryPrefs {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        // A customised non-Modern appearance: opacity, fill colour/alpha, backdrop, shadows, focus.
        p.edit().putInt("visual.theme", theme)
            .putInt("tile.bgOpacity", 64).putInt("tile.fgOpacity", 92)
            .putBoolean("tile.textShadow", true).putBoolean("tile.iconShadow", true)
            .putInt("visual.wall", 0).putInt("visual.wallDim", 12)
            .putInt("visual.base", 0xFF102030.toInt()).putInt("visual.face", 0xFF445566.toInt())
            .putInt("visual.alpha", 78).putBoolean("visual.iconShadow", true)
            .putInt("visual.radius", 19).putInt("visual.neo", 3).putInt("visual.blurRadius", 42)
            .putInt("focus.style", 2).putInt("focus.strokeDp", 5).putInt("focus.opacity", 77)
            .putBoolean("focus.shadow", false).putInt("focus.color", 0xFFAA5500.toInt())
            .putInt("focus.textColor", 0xFFEEEEEE.toInt())
            .apply()
        // Capture every key we expect to come back exactly.
        val keys = listOf(
            "tile.bgOpacity", "tile.fgOpacity", "tile.textShadow", "tile.iconShadow",
            "visual.wall", "visual.wallDim", "visual.base", "visual.face", "visual.alpha",
            "visual.iconShadow", "visual.radius", "visual.neo", "visual.blurRadius",
            "focus.style", "focus.strokeDp", "focus.opacity", "focus.shadow", "focus.color",
            "focus.textColor"
        )
        val before = keys.associateWith { p.all[it] }
        val f = FocusAndLayerConfig(p)
        ThemeStateGuard.switchTheme(p, f, theme, ThemePolicy.MODERN)
        assertEquals("Modern applies 0% tile background", 0, p.getInt("tile.bgOpacity", -1))
        assertEquals("Modern applies system wallpaper", 1, p.getInt("visual.wall", -1))
        assertEquals("Modern applies 20% scrim", 20, p.getInt("visual.wallDim", 20))
        assertTrue("Modern enables text shadow", p.getBoolean("tile.textShadow", false))
        assertTrue("Modern enables icon shadow", p.getBoolean("tile.iconShadow", false))
        assertTrue("Modern enables material icon shadow", p.getBoolean("visual.iconShadow", false))
        assertEquals("modern live focus synced", 0, f.bgOpacity)
        assertEquals(100, f.focusOpacity)
        // Return to the starting theme: every single pre-customised value must come back.
        ThemeStateGuard.switchTheme(p, f, ThemePolicy.MODERN, theme)
        assertEquals("theme id restored", theme, p.getInt("visual.theme", -1))
        for ((k, v) in before) {
            if (v == null) assertFalse("extra $k must be removed", p.contains(k))
            else assertEquals("$k restored losslessly", v, p.all[k])
        }
        val f2 = FocusAndLayerConfig(p)
        assertEquals(before["tile.bgOpacity"], f2.bgOpacity)
        assertEquals(before["focus.opacity"], f2.focusOpacity)
        return p
    }

    @Test fun flatModernFlatRoundTripIsLossless() = roundTrip(ThemePolicy.FLAT).let { }
    @Test fun neumorphismModernNeumorphismRoundTripIsLossless() = roundTrip(ThemePolicy.NEUMORPHISM).let { }
    @Test fun glassModernGlassRoundTripIsLossless() = roundTrip(ThemePolicy.GLASS).let { }

    @Test fun switchingBetweenNonModernThemesIsAlsoLossless() {
        val p = MemoryPrefs()
        val f = FocusAndLayerConfig(p)
        p.edit().putInt("visual.theme", ThemePolicy.FLAT).putInt("tile.bgOpacity", 61)
            .putInt("visual.face", 0xFF112233.toInt()).putInt("visual.alpha", 55).apply()
        ThemeStateGuard.switchTheme(p, f, ThemePolicy.FLAT, ThemePolicy.NEUMORPHISM)
        assertEquals("Neo without snapshot gets clean defaults", 100, p.getInt("tile.bgOpacity", -1))
        assertEquals(0, p.getInt("visual.wall", -1))
        ThemeStateGuard.switchTheme(p, f, ThemePolicy.NEUMORPHISM, ThemePolicy.GLASS)
        ThemeStateGuard.switchTheme(p, f, ThemePolicy.GLASS, ThemePolicy.FLAT)
        assertEquals("Flat restores its snapshot even after hopping through other themes", 61, p.getInt("tile.bgOpacity", -1))
        assertEquals(0xFF112233.toInt(), p.getInt("visual.face", -1))
        assertEquals(55, p.getInt("visual.alpha", -1))
    }

    @Test fun modernSnapshotRestoresPolarityBackdropBlurTextAndOceanWallpaper() {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        p.edit().putInt("visual.theme", ThemePolicy.FLAT)
            .putInt("visual.darkMode", ThemePolarity.LIGHT_GREY)
            .putInt("visual.appDarkMode", ThemePolarity.LIGHT)
            .putInt(InternalBackdropPolicy.KEY_MODE, InternalBackdropPolicy.MODE_SOLID)
            .putInt(InternalBackdropPolicy.KEY_BLUR, InternalBackdropPolicy.DEFAULT_BLUR)
            .putInt(InternalBackdropPolicy.KEY_TEXT_COLOR, InternalBackdropPolicy.TEXT_BLACK)
            .putInt("visual.wall", ThemeStateGuard.WALL_SOLID)
            .apply()
        ThemeStateGuard.switchTheme(p, focus, ThemePolicy.FLAT, ThemePolicy.MODERN)
        // User configures the Modern ocean look: dark home, light app UI, follow-home 5% blur,
        // white text, custom image wallpaper and a saved URI.
        p.edit()
            .putInt("visual.darkMode", ThemePolarity.DARK)
            .putInt("visual.appDarkMode", ThemePolarity.LIGHT)
            .putInt(InternalBackdropPolicy.KEY_MODE, InternalBackdropPolicy.MODE_FOLLOW_HOME)
            .putInt(InternalBackdropPolicy.KEY_BLUR, 5)
            .putInt(InternalBackdropPolicy.KEY_TEXT_COLOR, InternalBackdropPolicy.TEXT_WHITE)
            .putInt("visual.wall", ThemeStateGuard.WALL_CUSTOM)
            .putString("visual.wallUri", "content://user/ocean")
            .putInt("visual.wallDim", 20)
            .apply()
        ThemeStateGuard.switchTheme(p, focus, ThemePolicy.MODERN, ThemePolicy.FLAT)
        // Flat keeps its own defaults; Modern's customisation must not leak into it.
        assertEquals(ThemePolarity.LIGHT_GREY, p.getInt("visual.darkMode", -1))
        assertEquals(ThemeStateGuard.WALL_SOLID, p.getInt("visual.wall", -1))
        // Returning to Modern restores the complete snapshot instead of re-applying defaults.
        ThemeStateGuard.switchTheme(p, focus, ThemePolicy.FLAT, ThemePolicy.MODERN)
        assertEquals(ThemePolarity.DARK, p.getInt("visual.darkMode", -1))
        assertEquals(ThemePolarity.LIGHT, p.getInt("visual.appDarkMode", -1))
        assertEquals(InternalBackdropPolicy.MODE_FOLLOW_HOME, p.getInt(InternalBackdropPolicy.KEY_MODE, -1))
        assertEquals(5, p.getInt(InternalBackdropPolicy.KEY_BLUR, -1))
        assertEquals(InternalBackdropPolicy.TEXT_WHITE, p.getInt(InternalBackdropPolicy.KEY_TEXT_COLOR, -1))
        assertEquals(ThemeStateGuard.WALL_CUSTOM, p.getInt("visual.wall", -1))
        assertEquals("content://user/ocean", p.getString("visual.wallUri", null))
    }

    @Test fun resetThemeToDefaultsClearsOnlyCurrentThemeAndRestoresBaseDefaults() {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        p.edit().putInt("visual.theme", ThemePolicy.FLAT)
            .putInt("visual.darkMode", ThemePolarity.DARK)
            .putInt("visual.appDarkMode", ThemePolarity.DARK)
            .putInt(InternalBackdropPolicy.KEY_MODE, InternalBackdropPolicy.MODE_FOLLOW_HOME)
            .putInt(InternalBackdropPolicy.KEY_BLUR, 5)
            .putInt(InternalBackdropPolicy.KEY_TEXT_COLOR, InternalBackdropPolicy.TEXT_WHITE)
            .putInt("tile.bgOpacity", 42).apply()
        ThemeStateGuard.switchTheme(p, focus, ThemePolicy.FLAT, ThemePolicy.MODERN)
        assertTrue(ThemeStateGuard.hasSnapshot(p, ThemePolicy.FLAT))
        // Reset while Modern is active: clears Modern snapshot (there was none), reinstalls
        // Modern defaults and shared base defaults; Flat's snapshot stays intact.
        ThemeStateGuard.resetThemeToDefaults(p, focus, ThemePolicy.MODERN)
        assertFalse(ThemeStateGuard.hasSnapshot(p, ThemePolicy.MODERN))
        assertTrue("other theme snapshot must survive", ThemeStateGuard.hasSnapshot(p, ThemePolicy.FLAT))
        assertEquals(0, p.getInt("tile.bgOpacity", -1))
        assertEquals(ThemeStateGuard.WALL_SYSTEM, p.getInt("visual.wall", -1))
        assertEquals(ThemePolarity.LIGHT_GREY, p.getInt("visual.darkMode", -1))
        assertEquals(InternalBackdropPolicy.MODE_SOLID, p.getInt(InternalBackdropPolicy.KEY_MODE, -1))
        assertEquals(InternalBackdropPolicy.DEFAULT_BLUR, p.getInt(InternalBackdropPolicy.KEY_BLUR, -1))
        assertEquals(InternalBackdropPolicy.TEXT_BLACK, p.getInt(InternalBackdropPolicy.KEY_TEXT_COLOR, -1))
        // Flat snapshot still holds the pre-switch custom opacity, so a later switch restores it.
        ThemeStateGuard.switchTheme(p, focus, ThemePolicy.MODERN, ThemePolicy.FLAT)
        assertEquals(42, p.getInt("tile.bgOpacity", -1))
    }

    @Test fun legacyMacroFlatStateRecoversToOpaqueDefaultsOnce() {
        val p = MemoryPrefs()
        p.edit().putInt("visual.theme", 0)
            .putInt("tile.bgOpacity", 0).putInt("tile.fgOpacity", 50)
            .putInt("visual.wall", 1).putInt("visual.wallDim", 20)
            .putBoolean("tile.textShadow", true).putBoolean("tile.iconShadow", true)
            .putInt("focus.opacity", 100).putInt("focus.strokeDp", 3)
            .putBoolean("visual.iconShadow", true).putBoolean("visual.standardMode", false).apply()
        assertFalse(ThemePolicy.migrateLegacyStandardMode(p))
        assertEquals("broken Flat macro opacity restored to 100", 100, p.getInt("tile.bgOpacity", -1))
        assertEquals("broken Flat wall source restored to solid", 0, p.getInt("visual.wall", -1))
        assertEquals(0, p.getInt("visual.wallDim", -1))
        assertFalse(p.getBoolean("tile.textShadow", true))
        assertFalse(p.getBoolean("visual.iconShadow", true))
        assertTrue(p.getBoolean("visual.legacyMacroRecovered", false))
        // A deliberate Flat 0% setting made after recovery is never clobbered again.
        p.edit().putInt("tile.bgOpacity", 0).putInt("visual.wall", 1).putInt("visual.wallDim", 20)
            .putBoolean("tile.textShadow", true).putBoolean("tile.iconShadow", true).apply()
        assertFalse(ThemePolicy.migrateLegacyStandardMode(p))
        assertEquals(0, p.getInt("tile.bgOpacity", -1))
    }

    @Test fun legacyStandardFlagMapsToModernAndRemovesKey() {
        val p = MemoryPrefs()
        p.edit().putBoolean("visual.standardMode", true).putInt("visual.theme", 0).apply()
        assertTrue(ThemePolicy.migrateLegacyStandardMode(p))
        assertEquals(ThemePolicy.MODERN, p.getInt("visual.theme", -1))
        assertFalse("dead standardMode key removed", p.contains("visual.standardMode"))
        assertFalse("flag migration does not trigger Flat macro recovery", p.contains("tile.bgOpacity"))
        // Normal fresh Flat remains Flat with no marker leakage into appearance values.
        val flat = MemoryPrefs()
        flat.edit().putInt("visual.theme", 0).putInt("tile.bgOpacity", 100).apply()
        assertFalse(ThemePolicy.migrateLegacyStandardMode(flat))
        assertEquals(0, flat.getInt("visual.theme", -1))
        assertEquals(100, flat.getInt("tile.bgOpacity", -1))
    }

    @Test fun wallSourceAndFallbackHelpersKeepWorking() {
        assertEquals(ThemeStateGuard.WALL_SYSTEM, ThemeStateGuard.resolveWallSource(2, "content://old/wall", false))
        assertEquals(ThemeStateGuard.WALL_CUSTOM, ThemeStateGuard.resolveWallSource(2, "content://new/wall", true))
        assertEquals(ThemeStateGuard.WALL_SOLID, ThemeStateGuard.resolveWallSource(0, null, false))
        assertEquals(ThemeStateGuard.WALL_SYSTEM, ThemeStateGuard.resolveWallSource(1, null, false))
        val p = MemoryPrefs()
        p.map["visual.wall"] = 2
        p.map["visual.wallUri"] = "content://gone/wall"
        val dir = File(System.getProperty("java.io.tmpdir"), "garaho-theme-${System.nanoTime()}").apply { mkdirs() }
        try {
            val missing = File(dir, "wall.png")
            assertTrue(ThemeStateGuard.fallbackAfterRestore(p, missing, File(dir, "dynamic-wall.png")))
            assertEquals(1, p.getInt("visual.wall", -1))
            assertFalse(p.contains("visual.wallUri"))
            val present = File(dir, "wall.png").apply { writeBytes(byteArrayOf(1)) }
            p.map["visual.wall"] = 2
            assertFalse(ThemeStateGuard.fallbackAfterRestore(p, present, File(dir, "dynamic-wall.png")))
            assertEquals(2, p.getInt("visual.wall", -1))
            assertTrue(ThemeStateGuard.clampWallDim(-5) == 0 && ThemeStateGuard.clampWallDim(500) == 100)
        } finally {
            dir.deleteRecursively()
        }
    }
}
