package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.R
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.theme.ThemeStateGuard
import zes.grh.core.theme.ThemeMaterial
import zes.grh.core.theme.ThemePolicy
import java.io.File

/** Flat remains original; Modern is a first-class isolated theme; legacy Standard maps once. */
class ModernThemeTest {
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

    @Test fun allFourFirstClassThemesExistAndDynamicIsNeverSelectable() {
        assertEquals(listOf(0, 1, 2, 4), ThemePolicy.orderedThemes)
        assertEquals(listOf(0, 1, 2, 4), SettingsModel.THEME_VALUES)
        assertEquals(ThemePolicy.MODERN, 4)
        assertEquals(R.string.v_modern, ThemePolicy.labelResFor(4))
        assertTrue(ThemePolicy.materialFor(4) == ThemeMaterial.MODERN)
        assertFalse("Dynamic 3 is excluded", ThemePolicy.orderedThemes.contains(3))
        assertFalse("Dynamic never appears in THEME_LABEL_KEYS", "settings_v2_theme_dynamic" in SettingsModel.THEME_LABEL_KEYS)
        assertEquals("legacy Dynamic falls back to Flat", 0, ThemePolicy.normalizeTheme(3))
        assertEquals(4, ThemePolicy.normalizeTheme(4))
        assertFalse(ThemePolicy.isFlat(ThemePolicy.MODERN))
        assertFalse(ThemePolicy.usesRelief(ThemePolicy.MODERN))
    }

    @Test fun flatDefaultsAreOriginalNonTransparentAndModernNeverAliasesFlat() {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        // Original Flat defaults (restored): opaque tiles, no forced shadows, no Modern flag.
        assertEquals(100, focus.bgOpacity)
        assertEquals(100, focus.fgOpacity)
        assertFalse(focus.textShadow)
        assertFalse(focus.iconShadow)
        assertEquals(0, SettingsModel.theme(p))
        assertEquals(0, p.getInt("visual.wall", 0))
        assertFalse(p.getBoolean("visual.standardMode", false))
        // A user-customised Flat appearance.
        focus.bgOpacity = 72
        focus.fgOpacity = 90
        focus.textShadow = true
        focus.save()
        p.edit().putInt("visual.wall", 1).putInt("visual.alpha", 64).putInt("visual.base", 0xFF123456.toInt()).apply()
        val flatSnapshot = mapOf(
            "tile.bgOpacity" to 72, "tile.fgOpacity" to 90, "visual.wall" to 1,
            "visual.alpha" to 64, "visual.base" to 0xFF123456.toInt()
        )
        p.edit().putInt("visual.theme", ThemePolicy.MODERN).apply()
        ThemeStateGuard.switchTheme(p, FocusAndLayerConfig(p), ThemePolicy.FLAT, ThemePolicy.MODERN)
        assertEquals("Modern default tile background opacity 0%", 0, p.getInt("tile.bgOpacity", 100))
        assertEquals("Modern default system wallpaper", 1, p.getInt("visual.wall", -1))
        assertTrue("explicit Flat textShadow preserved", p.getBoolean("tile.textShadow", false))
        assertFalse("Modern does not force icon shadow", p.getBoolean("tile.iconShadow", true))
        assertFalse("Modern does not force material iconShadow", p.getBoolean("visual.iconShadow", false))
        assertEquals(FocusVisualStyle.FILL_AND_BORDER.id, p.getInt("focus.style", 0))
        // Switch back to Flat → snapshot restored exactly (no leftover Modern values).
        p.edit().putInt("visual.theme", ThemePolicy.FLAT).apply()
        ThemeStateGuard.switchTheme(p, FocusAndLayerConfig(p), ThemePolicy.MODERN, ThemePolicy.FLAT)
        for ((k, v) in flatSnapshot) assertEquals("Flat $k restored", v, p.getInt(k, -999))
        assertFalse("Flat must not retain Modern's forced visual.iconShadow", p.getBoolean("visual.iconShadow", false))
        val after = FocusAndLayerConfig(p)
        assertEquals(72, after.bgOpacity)
        assertEquals(90, after.fgOpacity)
    }

    @Test fun switchThemeRoundTripRestoresFlatSilently() {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        assertEquals(0, SettingsModel.theme(p))
        // Settings cycle: Flat → Neo → Glass → Modern → Flat.
        assertEquals(1, SettingsModel.nextTheme(p, 1))
        assertEquals(2, SettingsModel.nextTheme(p, 1))
        assertEquals(4, SettingsModel.nextTheme(p, 1))
        assertEquals("Modern visible as first-class theme", 4, SettingsModel.theme(p))
        assertEquals(0, p.getInt("tile.bgOpacity", 100))
        assertEquals(1, p.getInt("visual.wall", -1))
        assertEquals(0, SettingsModel.nextTheme(p, 1))
        assertEquals("Flat restored after Modern", 0, SettingsModel.theme(p))
        assertEquals("Flat's original opaque tile restored", 100, p.getInt("tile.bgOpacity", 100))
        assertEquals("Flat's original solid backdrop restored", 0, p.getInt("visual.wall", 0))
        assertFalse("Flat did not inherit Modern's text shadow", FocusAndLayerConfig(p).textShadow)
        assertEquals(100, FocusAndLayerConfig(p).fgOpacity)
    }

    @Test fun legacyStandardFlagMigratesOnceToModernAndNeverMutatesFlat() {
        val p = MemoryPrefs()
        p.edit().putBoolean("visual.standardMode", true).putInt("visual.theme", 0)
            .putInt("tile.bgOpacity", 0).putInt("visual.wall", 1).apply()
        assertTrue(ThemePolicy.migrateLegacyStandardMode(p))
        assertEquals(ThemePolicy.MODERN, p.getInt("visual.theme", -1))
        assertFalse("legacy Standard Mode key removed", p.contains("visual.standardMode"))
        assertTrue(p.getBoolean("visual.modernMigrated", false))
        assertFalse("second call is a no-op", ThemePolicy.migrateLegacyStandardMode(p))
        assertEquals(4, SettingsModel.theme(p))
        // Normal Flat installs are untouched: no flag → no migration.
        val flat = MemoryPrefs()
        flat.edit().putInt("visual.theme", 0).putInt("tile.bgOpacity", 100).apply()
        assertFalse(ThemePolicy.migrateLegacyStandardMode(flat))
        assertEquals(0, flat.getInt("visual.theme", -1))
        assertEquals(100, flat.getInt("tile.bgOpacity", -1))
        assertFalse(flat.contains("visual.standardMode"))
    }

    @Test fun modernDefaultsAreSystemWallpaperZeroOpacityAndNoTextShadow() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.theme(p))
        // Fresh cycle Flat -> Neo -> Glass -> Modern.
        assertEquals(1, SettingsModel.nextTheme(p, 1))
        assertEquals(2, SettingsModel.nextTheme(p, 1))
        assertEquals(4, SettingsModel.nextTheme(p, 1))
        assertEquals("MODERN effective wallpaper = system", 1, p.getInt("visual.wall", 0))
        assertEquals("MODERN effective tile opacity = 0%", 0, p.getInt("tile.bgOpacity", 100))
        assertFalse("MODERN text shadow OFF by default", FocusAndLayerConfig(p).textShadow)
        assertFalse("MODERN icon shadow OFF by default", FocusAndLayerConfig(p).iconShadow)
        assertFalse("MODERN does not force material icon shadow", p.getBoolean("visual.iconShadow", false))
        // Each theme now owns its full appearance snapshot (including Modern, polarity,
        // backdrop and wallpaper): toggling text shadow on Glass does not leak into Modern's
        // saved snapshot, and Glass's own snapshot restores it on the way back.
        assertEquals(2, SettingsModel.nextTheme(p, -1)) // Modern -> Glass
        p.edit().putBoolean("tile.textShadow", true).apply()
        assertEquals(4, SettingsModel.nextTheme(p, 1)) // Glass -> Modern
        assertFalse("Modern snapshot restores its own text shadow state", FocusAndLayerConfig(p).textShadow)
        assertEquals(2, SettingsModel.nextTheme(p, -1)) // Modern -> Glass
        assertTrue("Glass snapshot restores its explicit text shadow", FocusAndLayerConfig(p).textShadow)
    }

    @Test fun glassLightAutoHomeTextStaysDarkOnItsOwnLightBackdrop() {
        // Regression: Flat(lightgrey)→Glass used a near-white Glass gradient while Auto Home
        // text inherited white ink (clock/labels ~1.9:1). Non-dark Glass with solid/custom
        // source must pick the neutral dark ink; dark Glass and system-wallpaper Glass keep
        // the original light-ink path.
        val src = File("src/main/java/zes/grh/core/theme/Material.kt").readText()
        assertTrue(src.contains("val glassLightAutoDark = glass && !dark && source != 1"))
        assertTrue(src.contains("wallpaperActive = source != 0 && !glassLightAutoDark"))
        assertTrue(src.contains("autoFallbackInk = if (glassLightAutoDark) rgb(0x22282F) else ink"))
    }
}
