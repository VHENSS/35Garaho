package zes.grh.core.theme

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.ui.launcher.BackupCatalog
import java.io.File

/**
 * Verifies the unified internal UI backdrop policy, StackBlur pixel engine,
 * Black/White atomic contrast tokens, BackupCatalog coverage, and zero READ_EXTERNAL_STORAGE.
 */
class InternalBackdropPolicyTest {

    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(k: String?, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String?, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? MutableSet<String>) ?: d
        override fun getInt(k: String?, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String?, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String?, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String?, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String?): Boolean = k in map
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            override fun putString(k: String?, v: String?) = apply { if (k != null) pending[k] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) pending[k] = v }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) pending[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) pending[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) pending[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) pending[k] = v }
            override fun remove(k: String?) = apply { if (k != null) removals.add(k) }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { removals.forEach { map.remove(it) }; map.putAll(pending) }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test
    fun factoryDefaultsAndClampingAreSafe() {
        val prefs = MemoryPrefs()
        assertEquals(InternalBackdropPolicy.MODE_SOLID, InternalBackdropPolicy.mode(prefs))
        assertFalse(InternalBackdropPolicy.isFollowHome(prefs))
        assertEquals(50, InternalBackdropPolicy.blurPercent(prefs))
        assertEquals(InternalBackdropPolicy.TEXT_BLACK, InternalBackdropPolicy.textColorMode(prefs))
        assertTrue(InternalBackdropPolicy.isTextBlack(prefs))

        assertEquals(0, InternalBackdropPolicy.setBlurPercent(prefs, -40))
        assertEquals(100, InternalBackdropPolicy.setBlurPercent(prefs, 250))
        assertEquals(0, InternalBackdropPolicy.stackBlurRadius(0))
        assertTrue(InternalBackdropPolicy.stackBlurRadius(50) in 6..24)
        assertTrue(InternalBackdropPolicy.stackBlurRadius(100) >= InternalBackdropPolicy.stackBlurRadius(50))
    }

    @Test
    fun followHomeSwitchesAllTokensAtomicallyForBlackAndWhiteText() {
        val prefs = MemoryPrefs()
        // Solid default (light UI): opaque light surface, lightStatusIcons = true.
        val solid = InternalBackdropPolicy.resolveTokens(prefs, systemNight = false)
        assertFalse(solid.followHome)
        assertTrue(solid.lightStatusIcons)
        assertFalse(solid.dark)

        // Follow Home + Black text: light frosted scrim, dark ink, lightStatusIcons = true.
        InternalBackdropPolicy.setMode(prefs, InternalBackdropPolicy.MODE_FOLLOW_HOME)
        InternalBackdropPolicy.setTextColorMode(prefs, InternalBackdropPolicy.TEXT_BLACK)
        val black = InternalBackdropPolicy.resolveTokens(prefs, systemNight = true)
        assertTrue(black.followHome)
        assertTrue(black.textIsBlack)
        assertFalse(black.dark)
        assertTrue(black.lightStatusIcons)
        assertEquals(InternalBackdropPolicy.INK_BLACK, black.ink)

        // Follow Home + White text: dark frosted scrim, pure white ink, lightStatusIcons = false.
        InternalBackdropPolicy.setTextColorMode(prefs, InternalBackdropPolicy.TEXT_WHITE)
        val white = InternalBackdropPolicy.resolveTokens(prefs, systemNight = false)
        assertTrue(white.followHome)
        assertFalse(white.textIsBlack)
        assertTrue(white.dark)
        assertFalse(white.lightStatusIcons)
        assertEquals(InternalBackdropPolicy.INK_WHITE, white.ink)

        // Frosted scrim alpha responds monotonically to blur slider.
        val lowScrim = InternalBackdropPolicy.frostedScrimColor(true, 0, isLiveFallback = true) ushr 24
        val highScrim = InternalBackdropPolicy.frostedScrimColor(true, 100, isLiveFallback = true) ushr 24
        assertTrue("scrim alpha must increase with blur ($lowScrim -> $highScrim)", highScrim > lowScrim)

        // Modern's wallpaper-only 5% blur snapshot gets a deeper veil than a solid Home so
        // white text clears 4.5:1 on bright ocean crests without hiding the photo.
        val solid5 = InternalBackdropPolicy.frostedScrimColor(false, 5, isLiveFallback = false) ushr 24
        val wallpaper5 = InternalBackdropPolicy.frostedScrimColor(
            false, 5, isLiveFallback = false, wallpaperOnly = true
        ) ushr 24
        assertTrue("wallpaper-only veil must be stronger ($solid5 -> $wallpaper5)", wallpaper5 > solid5)
        assertTrue("5% wallpaper veil should be at least 30% ($wallpaper5/255)", wallpaper5 >= 76)
        val wallpaper0 = InternalBackdropPolicy.frostedScrimColor(
            false, 0, isLiveFallback = false, wallpaperOnly = true
        ) ushr 24
        val wallpaper100 = InternalBackdropPolicy.frostedScrimColor(
            false, 100, isLiveFallback = false, wallpaperOnly = true
        ) ushr 24
        assertTrue(wallpaper100 > wallpaper0)
    }

    @Test
    fun stackBlurSmoothsSharpEdgeWithoutCrashingOnSmallInputs() {
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            if (idx % w < w / 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        StackBlur.blur(pixels, w, h, 4)
        // Boundary pixels should transition smoothly between 0 and 255.
        val boundaryR = (pixels[8 * w + 7] ushr 16) and 0xFF
        assertTrue("boundary pixel should be smoothed (got $boundaryR)", boundaryR in 20..235)

        // Edge inputs (0 radius / 1x1) must never throw.
        StackBlur.blur(IntArray(1) { 0xFF112233.toInt() }, 1, 1, 5)
        StackBlur.blur(pixels, w, h, 0)
    }

    @Test
    fun contrastSafeScrimOnlyRaisesAlphaWhenFollowInkWouldBeUnreadable() {
        // White ink on a light solid Home falls near 2:1 contrast without a contrast-safe scrim.
        val lightBg = 0xFFE9EDF0.toInt()
        val base = InternalBackdropPolicy.frostedScrimColor(false, 5, isLiveFallback = false)
        val safe = InternalBackdropPolicy.contrastSafeScrimForSolid(lightBg, false, base)
        val safeAlpha = safe ushr 24
        assertTrue("light Home must get a stronger dark scrim", safeAlpha > (base ushr 24))
        val mixed = DialogFocus.blend(
            lightBg, 0xFF000000.toInt() or (safe and 0x00FFFFFF), safeAlpha / 255f
        )
        assertTrue(
            "white ink must reach 4.5:1, got ${DialogFocus.contrastRatio(InternalBackdropPolicy.INK_WHITE, mixed)}",
            DialogFocus.contrastRatio(InternalBackdropPolicy.INK_WHITE, mixed) >=
                InternalBackdropPolicy.MIN_FOLLOW_TEXT_CONTRAST
        )

        // Black ink on a dark solid Home used to fail at ~2.3:1; the white scrim is lifted.
        val darkBg = 0xFF1E2023.toInt()
        val baseDark = InternalBackdropPolicy.frostedScrimColor(true, 5, isLiveFallback = false)
        val safeDark = InternalBackdropPolicy.contrastSafeScrimForSolid(darkBg, true, baseDark)
        val mixedDark = DialogFocus.blend(
            darkBg, 0xFF000000.toInt() or (safeDark and 0x00FFFFFF), (safeDark ushr 24) / 255f
        )
        assertTrue(
            "black ink must reach 4.5:1",
            DialogFocus.contrastRatio(InternalBackdropPolicy.INK_BLACK, mixedDark) >=
                InternalBackdropPolicy.MIN_FOLLOW_TEXT_CONTRAST
        )

        // A baseline light-grey Home already passes with white ink: its approved scrim is
        // left byte-for-byte unchanged (no visual regression to Flat baseline).
        val grey = 0xFF5F686D.toInt()
        assertEquals(
            base,
            InternalBackdropPolicy.contrastSafeScrimForSolid(grey, false, base)
        )
        // Sampled wallpaper path: a mixed bright/dark backdrop is raised only as far as needed.
        val mixedBg = intArrayOf(0xFF0A0C10.toInt(), 0xFFF2F5F8.toInt())
        val safeMixed = InternalBackdropPolicy.contrastSafeScrimForBackgrounds(mixedBg, false, base)
        assertTrue((safeMixed ushr 24) > (base ushr 24))
        for (bg in mixedBg) {
            val m = DialogFocus.blend(
                bg, 0xFF000000.toInt() or (safeMixed and 0x00FFFFFF), (safeMixed ushr 24) / 255f
            )
            assertTrue(DialogFocus.contrastRatio(InternalBackdropPolicy.INK_WHITE, m) >= 4.5)
        }
    }

    @Test
    fun keysAreRegisteredInBackupCatalogAndManifestDeclaresNoStorageReadPermission() {
        val allCatalogKeys = BackupCatalog.desktopFields(BackupCatalog.allIds)
        assertTrue(InternalBackdropPolicy.KEY_MODE in allCatalogKeys)
        assertTrue(InternalBackdropPolicy.KEY_BLUR in allCatalogKeys)
        assertTrue(InternalBackdropPolicy.KEY_TEXT_COLOR in allCatalogKeys)

        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("must never declare READ_EXTERNAL_STORAGE", manifest.contains("READ_EXTERNAL_STORAGE"))
        assertFalse("must never declare READ_MEDIA_IMAGES", manifest.contains("READ_MEDIA_IMAGES"))
    }
}
