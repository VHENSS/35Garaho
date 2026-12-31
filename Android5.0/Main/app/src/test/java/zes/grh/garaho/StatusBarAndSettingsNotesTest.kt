package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Status-bar surface polarity resolution and localized settings note line budgets. */
class StatusBarAndSettingsNotesTest {
    @Test fun resolvedLightHomeGlassSurfaceDrivesStatusBarAutoPolarityAndShadow() {
        val visuals = File("src/main/java/zes/grh/core/theme/Visuals.kt").readText()
        assertTrue("Visuals exposes the light-Glass auto-dark override",
            visuals.contains("val glassLightAutoDark: Boolean get() = material.glassLightAutoDark"))
        assertTrue("homeSurfaceIsLight must include the light Glass override",
            visuals.contains("val homeSurfaceIsLight: Boolean get() {") &&
                visuals.contains("material.glassLightAutoDark ||"))
        assertTrue("homeSurfaceIsLight still uses dark/lightGrey/ink for other themes",
            visuals.contains("!material.dark && !material.lightGrey") &&
                visuals.contains("ColorUtils.calculateLuminance(material.ink) < .4"))

        val home = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        val autoCount = Regex("val autoLightSurface\\s*=\\s*visuals\\.homeSurfaceIsLight")
            .findAll(home).count()
        assertEquals("shadow sync and applyBars both use the resolved surface", 2, autoCount)
        assertTrue("Home passes resolved surface into OemStatusBarPolicy.homeShadowActive",
            home.contains("OemStatusBarPolicy.homeShadowActive(") &&
                home.contains("homeSurfaceIsLight = autoLightSurface"))
    }

    @Test fun localizedSettingNotesAreAllowedFiveLinesAndStayShort() {
        val screen = File("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt").readText()
        assertTrue("note TextView allows five lines for long locales",
            Regex("text = note[\\s\\S]{0,700}?maxLines = 5")
                .containsMatchIn(screen))
        val locales = listOf(
            "values", "values-de", "values-es", "values-fr", "values-ja", "values-ko",
            "values-mn", "values-ru", "values-ug", "values-vi", "values-zh-rCN",
            "values-zh-rHK", "values-zh-rMO", "values-zh-rTW"
        )
        val pattern = Regex(
            "<string name=\"settings_v2_theme_style_note\">(.*?)</string>",
            RegexOption.DOT_MATCHES_ALL
        )
        for (locale in locales) {
            val xml = File("src/main/res/$locale/garaho_settings_v2.xml").readText()
            val value = pattern.find(xml)?.groupValues?.get(1)
            assertTrue("$locale must define the theme snapshot note", value != null)
            assertTrue("$locale theme note must stay concise (was ${value!!.length} chars)",
                value.length <= 110)
        }
    }
}
