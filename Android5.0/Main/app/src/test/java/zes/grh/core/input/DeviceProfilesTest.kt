package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.TestMemoryPrefs
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM contract for the multi-device input layer:
 *  - 6 device presets + smart first-run detection,
 *  - GARAHO default never touches the new mappings (KYF42 zero-regression),
 *  - softkey substitutes, confirm/direction/softkey remaps,
 *  - Backspace→Back, TAB/Shift+TAB, Alt/Sym + IJKL/WASD, optional single-key navigation,
 *  - text-input focus suspends every new mapping,
 *  - persisted prefs / per-preset defaults and the 14-language label contract.
 */
class DeviceProfilesTest {
    private fun cfg(preset: DevicePreset? = null): DeviceInputConfig {
        val p = TestMemoryPrefs()
        if (preset != null) p.edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
        return DeviceInputConfig(p)
    }

    private fun map(c: DeviceInputConfig, keyCode: Int, meta: Int = 0): GarahoKey? =
        DeviceInputPolicy.map(keyCode, meta, c)

    // ---------------------------------------------------------------- presets / detection

    @Test fun sixPresetsWithUniqueIdsAndLabels() {
        assertEquals(6, DevicePreset.values().size)
        assertEquals(6, DevicePreset.values().map { it.id }.toSet().size)
        assertEquals(6, DevicePreset.values().map { it.labelRes }.toSet().size)
        assertEquals(DevicePreset.GARAHO_FLIP, DevicePreset.DEFAULT)
        assertEquals(DevicePreset.GARAHO_FLIP, DevicePreset.fromId("garaho_flip"))
        assertEquals(DevicePreset.DEFAULT, DevicePreset.fromId("no_such_id"))
        assertTrue(DevicePreset.GARAHO_FLIP.isGaraho)
        assertFalse(DevicePreset.TOUCH_T9.isGaraho)
        for (p in DevicePreset.values()) {
            assertEquals(p, DevicePreset.fromId(p.id))
            assertFalse("new mappings must be off for GARAHO only", p.usesSoftkeySubstitutes == p.isGaraho)
        }
    }

    @Test fun smartDetectionPicksClosestPresetAndKeepsKyf42Garaho() {
        assertEquals(DevicePreset.GARAHO_FLIP,
            DevicePresetDetector.detect(DeviceHardware("KYOCERA", "KYF42", hasTouchscreen = true, hasQwertyKeyboard = true, hasDpad = true)))
        assertEquals(DevicePreset.GARAHO_FLIP,
            DevicePresetDetector.detect(DeviceHardware("Generic", "KYF42", hasTouchscreen = false)))
        assertEquals(DevicePreset.TOUCH_T9,
            DevicePresetDetector.detect(DeviceHardware("Samsung", "SM-X", hasTouchscreen = true)))
        assertEquals(DevicePreset.KEYPAD_T9,
            DevicePresetDetector.detect(DeviceHardware("Nokia", "X", hasTouchscreen = false)))
        assertEquals(DevicePreset.QWERTY_DPAD,
            DevicePresetDetector.detect(DeviceHardware("BlackBerry", "KEY2", hasTouchscreen = true, hasQwertyKeyboard = true, hasDpad = true)))
        assertEquals(DevicePreset.QWERTY_TOUCHPAD,
            DevicePresetDetector.detect(DeviceHardware("Unihertz", "Titan", hasTouchscreen = true, hasQwertyKeyboard = true, hasTouchpad = true)))
        assertEquals(DevicePreset.QWERTY_PLAIN,
            DevicePresetDetector.detect(DeviceHardware("Pine64", "PinePhone", hasTouchscreen = true, hasQwertyKeyboard = true)))
    }

    @Test fun firstRunDetectionPersistsOnceAndUserChoiceWins() {
        val p = TestMemoryPrefs()
        assertEquals(DevicePreset.GARAHO_FLIP, DeviceInputConfig(p).preset)
        assertEquals(DevicePreset.GARAHO_FLIP, DeviceInputConfig.ensureDetected(p, DevicePreset.GARAHO_FLIP))
        assertEquals("garaho_flip", p.getString(DeviceInputConfig.KEY_PRESET, null))
        assertEquals(DevicePreset.GARAHO_FLIP, DeviceInputConfig.ensureDetected(p, DevicePreset.QWERTY_PLAIN))
        assertEquals(DevicePreset.GARAHO_FLIP, DeviceInputConfig(p).preset)

        val q = TestMemoryPrefs()
        assertEquals(DevicePreset.TOUCH_T9, DeviceInputConfig.ensureDetected(q, DevicePreset.TOUCH_T9))
        assertEquals("touch_t9", q.getString(DeviceInputConfig.KEY_PRESET, null))
    }

    // ---------------------------------------------------------------- GARAHO zero-regression

    @Test fun garahoPresetNeverUsesAnyNewMappingEvenWithRemapsAndToggles() {
        val c = cfg(DevicePreset.GARAHO_FLIP)
        c.softLeftKeyCode = KeyEvent.KEYCODE_SPACE
        c.softRightKeyCode = KeyEvent.KEYCODE_MENU
        c.confirmKeyCode = KeyEvent.KEYCODE_TAB
        c.upKeyCode = KeyEvent.KEYCODE_W
        c.singleKeyNav = true
        c.navLayout = DeviceInputConfig.LAYOUT_WASD

        assertNull("softkey substitute must be off on GARAHO", map(c, KeyEvent.KEYCODE_STAR))
        assertNull(map(c, KeyEvent.KEYCODE_POUND))
        assertNull(map(c, KeyEvent.KEYCODE_DEL))
        assertNull(map(c, KeyEvent.KEYCODE_TAB))
        assertNull(map(c, KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON))
        assertNull(map(c, KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON))
        assertNull(map(c, KeyEvent.KEYCODE_W))
        assertNull(map(c, KeyEvent.KEYCODE_SPACE))
        assertNull(map(c, KeyEvent.KEYCODE_MENU))
        assertNull(map(c, KeyEvent.KEYCODE_ENTER, KeyEvent.META_ALT_ON))
    }

    @Test fun defaultPresetIsGarahoAndRemapDefaultsAreUnset() {
        val c = cfg()
        assertEquals(DevicePreset.GARAHO_FLIP, c.preset)
        assertTrue(c.isGarahoPreset)
        assertEquals(0, c.softLeftKeyCode)
        assertEquals(0, c.softRightKeyCode)
        assertEquals(0, c.confirmKeyCode)
        assertEquals(0, c.upKeyCode)
        assertEquals(0, c.downKeyCode)
        assertEquals(0, c.leftKeyCode)
        assertEquals(0, c.rightKeyCode)
        assertTrue(c.longPressOkMenu)
        assertFalse("single-key navigation is OFF by default", c.singleKeyNav)
        assertEquals(DeviceInputConfig.LAYOUT_IJKL, c.navLayout)
        assertEquals(KeyEvent.KEYCODE_STAR, c.effectiveSoftLeftKeyCode())
        assertEquals(KeyEvent.KEYCODE_POUND, c.effectiveSoftRightKeyCode())
    }

    // ---------------------------------------------------------------- non-GARAHO mappings

    @Test fun softkeySubstitutesAndCustomSoftkeyRemaps() {
        val c = cfg(DevicePreset.KEYPAD_T9)
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, map(c, KeyEvent.KEYCODE_STAR))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, map(c, KeyEvent.KEYCODE_POUND))
        // Old STAR/POUND stop acting as dial characters only once the preset is non-GARAHO.
        assertNull(map(cfg(DevicePreset.GARAHO_FLIP), KeyEvent.KEYCODE_STAR))

        c.softLeftKeyCode = KeyEvent.KEYCODE_LEFT_BRACKET
        c.softRightKeyCode = KeyEvent.KEYCODE_RIGHT_BRACKET
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, map(c, KeyEvent.KEYCODE_LEFT_BRACKET))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, map(c, KeyEvent.KEYCODE_RIGHT_BRACKET))
        // Replaced defaults no longer act as softkeys (the custom remap wins).
        assertNull(map(c, KeyEvent.KEYCODE_STAR))
        assertNull(map(c, KeyEvent.KEYCODE_POUND))
    }

    @Test fun confirmAndDirectionRemapsAreAdditiveAlternatives() {
        val c = cfg(DevicePreset.QWERTY_DPAD)
        c.confirmKeyCode = KeyEvent.KEYCODE_SPACE
        c.upKeyCode = KeyEvent.KEYCODE_I
        c.downKeyCode = KeyEvent.KEYCODE_K
        c.leftKeyCode = KeyEvent.KEYCODE_J
        c.rightKeyCode = KeyEvent.KEYCODE_L
        assertEquals(GarahoKey.OK, map(c, KeyEvent.KEYCODE_SPACE))
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_I))
        assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_K))
        assertEquals(GarahoKey.DPAD_LEFT, map(c, KeyEvent.KEYCODE_J))
        assertEquals(GarahoKey.DPAD_RIGHT, map(c, KeyEvent.KEYCODE_L))
        // The standard physical keys still resolve through KeyConfig (no destructive override).
        assertNull("standard ENTER still goes through the legacy path", map(c, KeyEvent.KEYCODE_ENTER))
        assertNull(map(c, KeyEvent.KEYCODE_DPAD_UP))
        // With a remap on I, Alt+I still resolves through the explicit remap (D-pad up).
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON))
    }

    @Test fun backspaceBecomesBackOnlyOutsideTextFocus() {
        val c = cfg(DevicePreset.TOUCH_T9)
        assertEquals(GarahoKey.BACK, map(c, KeyEvent.KEYCODE_DEL))
        assertNull("GARAHO keeps DEL untouched", map(cfg(DevicePreset.GARAHO_FLIP), KeyEvent.KEYCODE_DEL))

        var textFocused = true
        val layer = DeviceInputLayer(c) { textFocused }
        assertNull("text focus suspends Backspace→Back", layer.map(KeyEvent.KEYCODE_DEL, 0))
        assertNull("text focus suspends softkey substitutes", layer.map(KeyEvent.KEYCODE_STAR, 0))
        assertNull("text focus suspends TAB cycling", layer.map(KeyEvent.KEYCODE_TAB, 0))
        assertNull("text focus suspends Alt+IJKL", layer.map(KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON))
        textFocused = false
        assertEquals(GarahoKey.BACK, layer.map(KeyEvent.KEYCODE_DEL, 0))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, layer.map(KeyEvent.KEYCODE_STAR, 0))
    }

    @Test fun tabAndShiftTabCycleAsDpadDownUp() {
        val c = cfg(DevicePreset.QWERTY_DPAD)
        assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_TAB))
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON))
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON))
        assertNull(map(c, KeyEvent.KEYCODE_TAB, KeyEvent.META_CTRL_ON))
        assertNull("TAB is unchanged on GARAHO", map(cfg(DevicePreset.GARAHO_FLIP), KeyEvent.KEYCODE_TAB))
    }

    @Test fun altOrSymPlusIjklOrWasdMovesTheDpad() {
        val c = cfg(DevicePreset.QWERTY_PLAIN)
        assertFalse(c.singleKeyNav)
        // bare letters do nothing while single-key navigation is off
        for (k in listOf(KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D)) {
            assertNull(map(c, k))
        }
        val alt = KeyEvent.META_ALT_ON
        val sym = KeyEvent.META_SYM_ON
        for (meta in listOf(alt, sym)) {
            assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_I, meta))
            assertEquals(GarahoKey.DPAD_LEFT, map(c, KeyEvent.KEYCODE_J, meta))
            assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_K, meta))
            assertEquals(GarahoKey.DPAD_RIGHT, map(c, KeyEvent.KEYCODE_L, meta))
            assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_W, meta))
            assertEquals(GarahoKey.DPAD_LEFT, map(c, KeyEvent.KEYCODE_A, meta))
            assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_S, meta))
            assertEquals(GarahoKey.DPAD_RIGHT, map(c, KeyEvent.KEYCODE_D, meta))
        }
        assertNull(map(c, KeyEvent.KEYCODE_I, KeyEvent.META_CTRL_ON or alt))
        assertNull("Alt+IJKL stays inert on GARAHO", map(cfg(DevicePreset.GARAHO_FLIP), KeyEvent.KEYCODE_I, alt))
    }

    @Test fun optionalSingleKeyNavigationUsesOnlyTheChosenLayout() {
        val c = cfg(DevicePreset.QWERTY_PLAIN)
        c.singleKeyNav = true
        c.navLayout = DeviceInputConfig.LAYOUT_IJKL
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_I))
        assertEquals(GarahoKey.DPAD_LEFT, map(c, KeyEvent.KEYCODE_J))
        assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_K))
        assertEquals(GarahoKey.DPAD_RIGHT, map(c, KeyEvent.KEYCODE_L))
        assertNull("WASD is not part of the IJKL layout", map(c, KeyEvent.KEYCODE_W))
        assertNull("shifted letters are typing, not navigation", map(c, KeyEvent.KEYCODE_I, KeyEvent.META_SHIFT_ON))
        assertEquals("Alt+I uses modifier mode", GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_I, KeyEvent.META_ALT_ON))

        c.navLayout = DeviceInputConfig.LAYOUT_WASD
        assertEquals(GarahoKey.DPAD_UP, map(c, KeyEvent.KEYCODE_W))
        assertEquals(GarahoKey.DPAD_LEFT, map(c, KeyEvent.KEYCODE_A))
        assertEquals(GarahoKey.DPAD_DOWN, map(c, KeyEvent.KEYCODE_S))
        assertEquals(GarahoKey.DPAD_RIGHT, map(c, KeyEvent.KEYCODE_D))
        assertNull("IJKL stops navigating in WASD layout", map(c, KeyEvent.KEYCODE_I))

        // A text field suspends single-key navigation too.
        val layer = DeviceInputLayer(c) { true }
        assertNull(layer.map(KeyEvent.KEYCODE_W, 0))
    }

    @Test fun persistedPrefsSurviveNewConfigInstancesAndResetRestoresDefaults() {
        val p = TestMemoryPrefs()
        val a = DeviceInputConfig(p)
        a.preset = DevicePreset.QWERTY_TOUCHPAD
        a.softLeftKeyCode = KeyEvent.KEYCODE_LEFT_BRACKET
        a.softRightKeyCode = KeyEvent.KEYCODE_RIGHT_BRACKET
        a.confirmKeyCode = KeyEvent.KEYCODE_SPACE
        a.upKeyCode = KeyEvent.KEYCODE_W
        a.downKeyCode = KeyEvent.KEYCODE_S
        a.leftKeyCode = KeyEvent.KEYCODE_A
        a.rightKeyCode = KeyEvent.KEYCODE_D
        a.longPressOkMenu = false
        a.singleKeyNav = true
        a.navLayout = DeviceInputConfig.LAYOUT_WASD

        val b = DeviceInputConfig(p)
        assertEquals(DevicePreset.QWERTY_TOUCHPAD, b.preset)
        assertEquals(KeyEvent.KEYCODE_LEFT_BRACKET, b.softLeftKeyCode)
        assertEquals(KeyEvent.KEYCODE_RIGHT_BRACKET, b.softRightKeyCode)
        assertEquals(KeyEvent.KEYCODE_SPACE, b.confirmKeyCode)
        assertEquals(KeyEvent.KEYCODE_W, b.upKeyCode)
        assertEquals(KeyEvent.KEYCODE_S, b.downKeyCode)
        assertEquals(KeyEvent.KEYCODE_A, b.leftKeyCode)
        assertEquals(KeyEvent.KEYCODE_D, b.rightKeyCode)
        assertFalse(b.longPressOkMenu)
        assertTrue(b.singleKeyNav)
        assertEquals(DeviceInputConfig.LAYOUT_WASD, b.navLayout)

        b.resetMappings()
        val r = DeviceInputConfig(p)
        assertEquals("reset keeps the preset", DevicePreset.QWERTY_TOUCHPAD, r.preset)
        assertEquals(0, r.softLeftKeyCode)
        assertEquals(0, r.softRightKeyCode)
        assertEquals(0, r.confirmKeyCode)
        assertEquals(0, r.upKeyCode)
        assertEquals(0, r.downKeyCode)
        assertEquals(0, r.leftKeyCode)
        assertEquals(0, r.rightKeyCode)
        assertTrue(r.longPressOkMenu)
        assertFalse(r.singleKeyNav)
        assertEquals(DeviceInputConfig.LAYOUT_IJKL, r.navLayout)
    }

    @Test fun remapChoiceCatalogCoversEveryCandidateWithALabel() {
        val choices = buildList {
            addAll(DeviceInputChoices.softkey)
            addAll(DeviceInputChoices.confirm)
            for (k in listOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT)) {
                addAll(DeviceInputChoices.direction(k))
            }
        }
        assertTrue(choices.contains(0))
        assertTrue(choices.contains(KeyEvent.KEYCODE_DEL))
        assertTrue(choices.contains(KeyEvent.KEYCODE_TAB))
        assertTrue(choices.contains(KeyEvent.KEYCODE_ENTER))
        assertTrue(choices.contains(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(choices.contains(KeyEvent.KEYCODE_STAR))
        assertTrue(choices.contains(KeyEvent.KEYCODE_POUND))
        assertTrue(choices.contains(KeyEvent.KEYCODE_SPACE))
        assertTrue(choices.contains(KeyEvent.KEYCODE_MENU))
        for (c in choices) {
            val key = DeviceInputChoices.labelKey(c)
            assertTrue("missing label key for $c", key.startsWith("device_input_key_"))
        }
    }

    // ---------------------------------------------------------------- 14-language labels

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val e = nodes.item(i)
            out[e.attributes.getNamedItem("name").nodeValue] = e.textContent
        }
        return out
    }

    @Test fun everyDeviceInputLabelExistsInAll14Locales() {
        val resDir = listOf(File("app/src/main/res"), File("src/main/res")).first { it.isDirectory }
        val required = linkedSetOf(
            "device_input_section", "device_input_preset",
            "device_input_remap_left", "device_input_remap_right", "device_input_remap_confirm",
            "device_input_remap_up", "device_input_remap_down",
            "device_input_remap_left_key", "device_input_remap_right_key",
            "device_input_long_ok_menu", "device_input_single_key_nav", "device_input_nav_layout",
            "device_input_layout_ijkl", "device_input_layout_wasd", "device_input_reset",
            "device_input_backup_title"
        )
        required.addAll(DevicePreset.values().map { it.labelRes })
        for (c in DeviceInputChoices.softkey + DeviceInputChoices.confirm +
            DeviceInputChoices.direction(GarahoKey.DPAD_UP) + DeviceInputChoices.direction(GarahoKey.DPAD_DOWN) +
            DeviceInputChoices.direction(GarahoKey.DPAD_LEFT) + DeviceInputChoices.direction(GarahoKey.DPAD_RIGHT)) {
            required.add(DeviceInputChoices.labelKey(c))
        }
        val base = parseStrings(File(resDir, "values/garaho_device_input.xml"))
        assertTrue(required.all { it in base })
        for (loc in locales) {
            val f = File(resDir, "$loc/garaho_device_input.xml")
            assertTrue("missing file $loc", f.isFile)
            val map = parseStrings(f)
            assertEquals("key set mismatch in $loc", base.keys, map.keys)
            for (k in required) assertTrue("$loc missing $k", !map[k].isNullOrBlank())
        }
        // No raw enum identifiers leaked into default English labels.
        val forbidden = DevicePreset.values().map { it.name }.toSet()
        for (v in base.values) assertFalse("raw enum name in label: $v", v in forbidden)
        assertNotNull(base["device_input_preset"])
    }
}
