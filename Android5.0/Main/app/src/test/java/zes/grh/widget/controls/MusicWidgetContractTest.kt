package zes.grh.widget.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.WidgetParts
import java.io.File

/**
 * Static contract for the button-free Home music tile and the retired transport parts.
 *
 * The pure geometry lives in [MusicLayoutTest]; this test locks the rendering/clicking
 * wiring: no playback icons or transport hit zones are drawn, the text uses bold title +
 * secondary artist with ellipsis and a localized idle state, and any Home tap opens the
 * dedicated Music Control page while the brightness/volume controls are untouched.
 */
class MusicWidgetContractTest {
    private fun file(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun source(relativeToMain: String): String = file(relativeToMain).readText()

    private val controls: String get() = source("src/main/java/zes/grh/widget/controls/Controls.kt")
    private val home: String get() = source("src/main/java/zes/grh/ui/launcher/Home.kt")
    private val partsSource: String get() = source("src/main/java/zes/grh/widget/WidgetParts.kt")

    @Test fun musicWidgetDrawsNoPlaybackIconsOrTransportHitZones() {
        for (icon in listOf("ic_previous", "ic_play", "ic_next", "ic_pause")) {
            assertFalse("playback icon $icon must not be referenced", controls.contains(icon))
        }
        for (literal in listOf("\"prev\"", "\"play\"", "\"next\"")) {
            assertFalse("transport part $literal must not be referenced", controls.contains(literal))
        }
        assertFalse("transport() must be gone", controls.contains("transport("))
        assertFalse("partSymbol() must be gone", controls.contains("partSymbol"))
        assertFalse("music hit zones must be gone from Controls", controls.contains("MusicLayout.hit"))
        assertTrue("new music renderer exists", controls.contains("private fun drawMusic("))
        assertTrue(controls.contains("MusicLayout.frame("))
        assertTrue("caption text size is passed into the layout",
            controls.contains("WidgetParts.textSize(prefs, \"music\", \"caption\")"))
        assertTrue(controls.contains("MusicLayout.frame(w, h, hasArtist, captionTextSize.toFloat())"))
    }

    @Test fun musicWidgetDrawsCoverBoldTitleSecondaryArtistAndLocalizedIdle() {
        assertTrue("title is bold", controls.contains("Typeface.create(captionFont, Typeface.BOLD)"))
        assertTrue("single-line ellipsis", controls.contains("TextUtils.ellipsize"))
        assertTrue("artist uses a secondary ink", controls.contains("ColorUtils.setAlphaComponent(ink, 178)"))
        assertTrue("idle string resource", controls.contains("R.string.ctrl_idle"))
        assertTrue("current title", controls.contains("playback.currentTitle"))
        assertTrue("current artist", controls.contains("playback.currentArtist"))
        assertTrue("cover part visibility", controls.contains("WidgetParts.begin(c, prefs, \"music\", \"cover\""))
        assertTrue("caption part visibility", controls.contains("WidgetParts.begin(c, prefs, \"music\", \"caption\""))
        // The localized idle text already exists in all 14 locale resource files (no new keys).
        val locales = listOf(
            "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ug", "values-mn", "values-ja", "values-ko", "values-de",
            "values-es", "values-fr", "values-ru", "values-vi"
        )
        for (locale in locales) {
            val xml = source("src/main/res/$locale/controls.xml")
            assertTrue("ctrl_idle missing from $locale", xml.contains("name=\"ctrl_idle\""))
        }
    }

    @Test fun homeTapAndControlsClickOpenTheMusicControlPageNeverTransport() {
        assertTrue("Home tap opens the dedicated page",
            home.contains("\"music\" -> garaho.openMusicControlScreen()"))
        assertFalse("Home no longer resolves music layout hit zones", home.contains("MusicLayout.hit"))
        assertFalse("Home no longer reads the legacy music layout", home.contains("MUSIC_LAYOUT_KEY"))
        assertFalse("Home no longer sends music taps into transport", home.contains("controls.click(id,tx,ty,expanded)"))

        val click = controls.substringAfter("fun click(").substringBefore("private fun changeVolume")
        assertTrue(click.contains("\"music\""))
        assertTrue("Controls.click(\"music\") opens the Music Control page", click.contains("openMusicControlScreen"))
        assertFalse("Controls.click(\"music\") never calls transport", click.contains("transport("))
        assertFalse("Controls.click(\"music\") has no hit-zone branch", click.contains("MusicLayout.hit"))
    }

    @Test fun brightnessAndVolumeWidgetStillUsesItsOwnControls() {
        assertTrue(controls.contains("if (type == \"controls\")"))
        assertTrue(controls.contains("ControlsLayout.side(w, h, layout)"))
        assertTrue(controls.contains("ControlsLayout.hit(x, y, active.size, controlsLayout)"))
        for (icon in listOf("ic_brightness_down", "ic_brightness_up", "ic_volume_down", "ic_volume_up", "ic_volume_mute")) {
            assertTrue("$icon must stay wired", controls.contains(icon))
        }
        // The music renderer must not take over the controls branch: it returns before
        // drawMusic is reached and controls click handling stays untouched.
        assertTrue(controls.contains("0 -> adjustBrightness(-16)"))
        assertTrue(controls.contains("1 -> adjustBrightness(16)"))
        assertTrue(controls.contains("2 -> changeVolume(AudioManager.ADJUST_LOWER)"))
        assertTrue(controls.contains("3 -> changeVolume(AudioManager.ADJUST_RAISE)"))
    }

    @Test fun retiredMusicButtonPartsAreNoLongerEditorPartsButOldKeysStayBackupCompatible() {
        assertTrue(partsSource.contains("\"music\" to listOf(\"cover\", \"caption\")"))
        assertTrue("legacy music parts documented as retired", partsSource.contains("retiredParts"))
        assertTrue(partsSource.contains("\"music\" to listOf(\"prev\", \"play\", \"next\")"))
        assertEquals("the layout editor only sees cover + caption", listOf("cover", "caption"), WidgetParts.parts["music"])

        val keys = WidgetParts.allKeys()
        for (part in listOf("cover", "caption", "prev", "play", "next")) {
            for (field in listOf("visible", "dx", "dy", "scale", "align", "line", "textSize")) {
                assertTrue("old backup key widgets.part.music.$part.$field must stay accepted",
                    keys.contains("widgets.part.music.$part.$field"))
            }
        }
    }

    @Test fun musicCaptionTextSizeIsSteplessAndKeepsPracticalRange() {
        assertEquals(30, WidgetParts.TEXT_SIZE_MIN)
        assertEquals(150, WidgetParts.TEXT_SIZE_MAX)
        val sub = source("src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt")
        assertTrue("music text size uses a numeric keypad editor", sub.contains("private fun openPartTextSizeEditor"))
        assertTrue("numeric hint explains digit/±1 editing", sub.contains("R.string.settings_v2_num_dialog_hint"))
        assertTrue("↑/↓ repeat adjusts 1% steps", sub.contains("GarahoKey.DPAD_UP ->"))
        assertFalse("no coarse preset-only picker remains for caption text", sub.contains("val presets = listOf(60, 75, 90, 100, 115, 130, 150)"))
    }

    @Test fun musicEditingUsesKeypadFirstSubGridEditorNotTouchPopup() {
        val homeSource = home
        val coordinatorSource = source("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt")
        assertTrue("live keypad tile menu sends every built-in widget to the keypad editor",
            coordinatorSource.contains("if (id in WidgetParts.parts || id == \"clock\")") &&
                coordinatorSource.contains("openKeypadSubGridEditor(span)"))
        assertFalse("the dead Home touch menu no longer carries widget routing",
            homeSource.contains("WidgetEditorRoute.kindFor(t.id)"))
        val route = source("src/main/java/zes/grh/ui/settings/WidgetEditorRoute.kt")
        assertTrue("WidgetParts widgets route to the keypad editor",
            route.contains("in WidgetParts.parts.keys -> WidgetEditorKind.KEYPAD_SUBGRID"))
        assertFalse("old touch widget layout editor is deleted",
            runCatching { file("src/main/java/zes/grh/ui/settings/WidgetLayoutEditor.kt") }.isSuccess)
        val sub = source("src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt")
        assertTrue("music caption text size lives in keypad tools", sub.contains("openPartTextSizeEditor"))
        assertTrue(sub.contains("WidgetParts.TEXT_SIZE"))
        assertTrue(sub.contains("tileId == \"music\" && curEntry?.key == \"caption\""))
        assertTrue("status line shows caption text size", sub.contains("WidgetParts.textSize(prefs, tileId, cur.key)"))
    }

}
