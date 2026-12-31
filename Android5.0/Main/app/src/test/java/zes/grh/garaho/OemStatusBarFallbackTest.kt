package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.TestMemoryPrefs
import java.io.File

/** Pseudo-immersive bar + native gradient-shadow policy; native system bar stays the default. */
class OemStatusBarFallbackTest {
    private val p = TestMemoryPrefs()

    @Test fun defaultsAreShadowStyleAndAllFourStylesSelectable() {
        assertEquals(SettingsModel.STATUS_BAR_SHADOW, SettingsModel.statusBarStyle(p))
        assertTrue(OemStatusBarPolicy.shadowEnabled(p))
        assertFalse(OemStatusBarPolicy.pseudoEnabled(p))
        val seen = mutableSetOf<Int>()
        repeat(4) { SettingsModel.nextStatusBarStyle(p, 1); seen += SettingsModel.statusBarStyle(p) }
        assertEquals(setOf(0, 1, 2, 3), seen)
    }

    @Test fun pseudoBarIsBackgroundDrivenLikeSpecified() {
        assertTrue(OemStatusBarPolicy.autoDarkIcons(0xFFFFFFFF.toInt())) // white settings -> dark glyphs
        assertTrue(OemStatusBarPolicy.autoDarkIcons(0xFFDDDDDD.toInt())) // light desktop
        assertFalse(OemStatusBarPolicy.autoDarkIcons(0xFF5F686D.toInt())) // light-grey desktop -> light glyphs
        assertFalse(OemStatusBarPolicy.autoDarkIcons(0xFF121212.toInt()))
        assertFalse(OemStatusBarPolicy.autoDarkIcons(0xFF000000.toInt()))
        assertEquals(0xFF000000.toInt(), OemStatusBarPolicy.homeBarColor(true, 0xFFDDDDDD.toInt()))
        assertEquals(0xFFDDDDDD.toInt(), OemStatusBarPolicy.homeBarColor(false, 0xFFDDDDDD.toInt()))
        // Pseudo mode: light page with white-only glyphs uses transparent+shadow; dark page gets its
        // opaque page-colour block.
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_PSEUDO)
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true,
            oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        assertEquals(0xFF121212.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = false,
            oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFF121212.toInt()))
        // True immersive: no shadow; light OEM dialog falls back to readable slate; dark = surface.
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_IMMERSIVE)
        assertEquals(StatusBarIconPolicy.OEM_LIGHT_SURFACE_BAR_COLOR,
            StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true,
                isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        // Custom colour block: an explicit dark colour is used verbatim (no white-on-white block).
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_CUSTOM)
        SettingsModel.setStatusBarFollowDesktop(p, false)
        SettingsModel.setStatusBarCustomColor(p, 0xFF1A73E8.toInt())
        assertEquals(0xFF1A73E8.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true,
            oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_SHADOW)
    }

    @Test fun shadowOnlyForLightSurfacesWithActuallyLightGlyphs() {
        assertTrue(OemStatusBarPolicy.nativeShadowNeeded(oemWhiteOnly = true, requestedDarkIcons = true, surface = 0xFFFFFFFF.toInt()))
        assertFalse(OemStatusBarPolicy.nativeShadowNeeded(oemWhiteOnly = true, requestedDarkIcons = true, surface = 0xFF1C1F24.toInt()))
        assertFalse(OemStatusBarPolicy.nativeShadowNeeded(oemWhiteOnly = false, requestedDarkIcons = true, surface = 0xFFFFFFFF.toInt()))
        assertTrue(OemStatusBarPolicy.nativeShadowNeeded(oemWhiteOnly = false, requestedDarkIcons = false, surface = 0xFFFFFFFF.toInt()))
        assertTrue(OemStatusBarPolicy.homeShadowNeeded(true, true, wallpaper = true, solid = 0xFF1C1F24.toInt()))
        assertFalse(OemStatusBarPolicy.homeShadowNeeded(false, true, wallpaper = false, solid = 0xFFFFFFFF.toInt()))
    }

    @Test fun wiringIsPresentForHomeDialogsAndSettings() {
        fun src(path: String): String {
            var d: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
            while (d != null) {
                for (c in listOf(File(d, path), File(d, "app/$path"), File(d, "Main/$path"), File(d, "Main/app/$path"))) if (c.isFile) return c.readText()
                d = d.parentFile
            }
            error(path)
        }
        val home = src("src/main/java/zes/grh/ui/launcher/Home.kt")
        val dialog = src("src/main/java/zes/grh/core/keypad/KeypadDialog.kt")
        val settings = src("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        val model = src("src/main/java/zes/grh/garaho/SettingsModel.kt")
        val policy = src("src/main/java/zes/grh/garaho/StatusBarIconPolicy.kt")
        assertTrue(home.contains("attachStatusBarShadow()"))
        assertFalse("no custom-drawn status bar may remain", home.contains("PseudoStatusBarView"))
        assertTrue(home.contains("StatusBarShadowView(this)"))
        assertTrue(home.contains("OemStatusBarPolicy.homeBarColor("))
        assertTrue(dialog.contains("syncOemStatusBarOverlays()"))
        assertFalse("no custom-drawn status bar may remain in dialogs", dialog.contains("PseudoStatusBarView"))
        assertTrue(policy.contains("SettingsModel.statusBarStyle(prefs)"))
        assertTrue(policy.contains("SettingsModel.STATUS_BAR_CUSTOM"))
        assertTrue(settings.contains("add(\"status_bar_style\")"))
        assertTrue(settings.contains("add(\"status_bar_custom_color\")"))
        assertTrue(model.contains("KEY_STATUS_BAR_STYLE"))
        assertTrue(model.contains("KEY_STATUS_BAR_CUSTOM_COLOR"))
        assertTrue(policy.contains("SettingsModel.statusBarShadowEnabled(prefs)"))
        assertTrue("native transparent path still uses the real system status bar", policy.contains("if (!isDialogSurface) return Color.TRANSPARENT"))
    }

    @Test fun dialogShadowRespectsFollowHomePolarityAndCustomColor() {
        val p = TestMemoryPrefs()
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_SHADOW)

        // Follow-Home dark frosted wallpaper (white text) must NOT get a top shadow even if
        // the underlying App UI surface colour is light.
        assertFalse(
            OemStatusBarPolicy.dialogShadowNeeded(
                prefs = p, fullscreenWindow = true, statusHidden = false,
                oemWhiteOnly = true, requestedDarkIcons = false,
                followBackdrop = true, followTextIsBlack = false, windowBgColor = 0xFFFFFFFF.toInt()
            )
        )
        // Follow-Home light frosted wallpaper (black text) on an OEM white-icon device DOES
        // need the top shadow even if App UI polarity was dark.
        assertTrue(
            OemStatusBarPolicy.dialogShadowNeeded(
                prefs = p, fullscreenWindow = true, statusHidden = false,
                oemWhiteOnly = true, requestedDarkIcons = true,
                followBackdrop = true, followTextIsBlack = true, windowBgColor = 0xFF121212.toInt()
            )
        )
        // Explicit dark custom status-bar colour (#1A73E8) on a light dialog must NOT paint a shadow.
        SettingsModel.setStatusBarStyle(p, SettingsModel.STATUS_BAR_CUSTOM)
        SettingsModel.setStatusBarFollowDesktop(p, false)
        SettingsModel.setStatusBarCustomColor(p, 0xFF1A73E8.toInt())
        assertFalse(
            OemStatusBarPolicy.dialogShadowNeeded(
                prefs = p, fullscreenWindow = true, statusHidden = false,
                oemWhiteOnly = true, requestedDarkIcons = false,
                followBackdrop = false, followTextIsBlack = true, windowBgColor = 0xFFFFFFFF.toInt()
            )
        )
        // Explicit light custom status-bar colour on an OEM white-icon device DOES get a shadow.
        SettingsModel.setStatusBarCustomColor(p, 0xFFF5F5F5.toInt())
        assertTrue(
            OemStatusBarPolicy.dialogShadowNeeded(
                prefs = p, fullscreenWindow = true, statusHidden = false,
                oemWhiteOnly = true, requestedDarkIcons = true,
                followBackdrop = false, followTextIsBlack = true, windowBgColor = 0xFFFFFFFF.toInt()
            )
        )
    }
}
