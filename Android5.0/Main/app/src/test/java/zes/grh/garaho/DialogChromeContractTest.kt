package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contracts for shared MD2 tokens and controls across FontEditor, QWERTY shortcut
 * settings, KeypadColorEditor, and the Sub-grid editor (replacing light/dark-only token paths
 * and ASCII glyph markers).
 */
class DialogChromeContractTest {

    private fun source(relative: String): String {
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var dir: File? = start
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relative),
                File(dir, "Main/$relative"),
                File(dir, "app/$relative"),
                File(dir, "Main/app/$relative")
            )) if (candidate.exists()) return candidate.readText(Charsets.UTF_8)
            dir = dir.parentFile
        }
        error("Cannot locate $relative from $start")
    }

    private val fontEditor get() = source("src/main/java/zes/grh/garaho/FontEditorDialog.kt")
    private val qwerty get() = source("src/main/java/zes/grh/garaho/QwertyShortcutSettingsScreen.kt")
    private val colorEditor get() = source("src/main/java/zes/grh/garaho/KeypadColorEditor.kt")
    private val subGrid get() = source("src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt")

    @Test fun fontEditorMovesToInternalBackdropTokensAndFlatPreview() {
        val s = fontEditor
        assertTrue(s.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue(s.contains("tokens.followHome"))
        assertTrue(s.contains("translucentBackdrop = followHome"))
        assertFalse("legacy ThemePolarity token path removed", s.contains("ThemePolarity"))
        assertFalse("bordered preview card stroke removed", s.contains("setStroke("))
        assertFalse("card border/fill fields removed", s.contains("cardBorder") || s.contains("cardFill"))
        assertTrue("flat preview stage remains pinned", s.contains("buildPreviewCard(),"))
        // No position counter, no check/arrow glyphs; real radio + instant motion.
        assertFalse(s.contains("garaho_font_editor_position"))
        assertFalse(s.contains("✓") || s.contains("▸"))
        assertTrue(s.contains("Md2RadioView"))
        assertTrue(s.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse(s.contains("setWindowAnimations(0)"))
    }

    @Test fun qwertyUsesTokensRadiosNeutralBoundDotAndInstantMotion() {
        val s = qwerty
        assertTrue(s.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue(s.contains("translucentBackdrop = followHome"))
        assertTrue(s.contains("if (followHome) Color.TRANSPARENT else surface"))
        assertFalse("legacy ThemePolarity token path removed", s.contains("ThemePolarity"))
        assertFalse("legacy UiAccent direct accent removed", s.contains("UiAccent.forSurface"))
        assertFalse("text tick/bullet markers removed", s.contains("✓") || s.contains("•"))
        assertTrue("target picker uses a real radio", s.contains("Md2RadioView"))
        assertTrue("bound key uses a neutral dot drawable", s.contains("GradientDrawable.OVAL"))
        assertTrue(s.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse(s.contains("setWindowAnimations(0)"))
    }

    @Test fun colorEditorReplacesAsciiControlsAndObeysFollowHome() {
        val s = colorEditor
        assertFalse("ASCII block slider removed", s.contains("█") || s.contains("░"))
        assertFalse("square recent glyph removed", s.contains("■"))
        assertFalse("bracket hex cursor removed", s.contains("sb.append('[')"))
        assertTrue("RGB/A rows use the shared slim bar", s.contains("Md2SlimBar"))
        assertTrue("row bars are tracked in a list", s.contains("rowBars"))
        assertTrue("recent colours carry a real swatch", s.contains("GradientDrawable().apply"))
        assertTrue("per-character hex cells", s.contains("hexCells"))
        assertTrue("follow-home transparent page background", s.contains("pageBackground"))
        assertTrue(s.contains("translucentBackdrop = followBackdrop"))
        assertTrue("hex subdialog is instant", s.contains("PanelMotion.applyInstant(hexDlg)"))
        assertTrue("main dialog is instant", s.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse(s.contains("setWindowAnimations(0)"))
    }

    @Test fun subGridFollowsHomeAndUsesTwoLineTitlesWhereComposed() {
        val s = subGrid
        assertTrue(s.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue(s.contains("pageBackground"))
        assertFalse("no opaque surface backgrounds defeat follow-home", s.contains("setBackgroundColor(surfaceColor)"))
        assertTrue(s.contains("translucentBackdrop = followHome"))
        assertFalse("duplicate raw window animation reset removed", s.contains("setWindowAnimations(0)"))
        // Composed titles are allowed two lines (the long localized elements-manager/main titles).
        val titles = Regex("maxLines = 2").findAll(s).count()
        assertTrue("at least two composed titles wrap", titles >= 2)
    }
}
