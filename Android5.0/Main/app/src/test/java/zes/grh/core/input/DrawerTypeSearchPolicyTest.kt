package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM coverage for App Drawer direct type-to-search: default ON only for the QWERTY
 * presets, printable A–Z/0–9 opening and editing, modifier/Alt+Sym+IJKL exclusion, single-key
 * navigation reservation, Backspace/Escape exit, corrupt prefs and the explicit override.
 */
class DrawerTypeSearchPolicyTest {
    private val qwertyPresets = listOf(
        DevicePreset.QWERTY_DPAD, DevicePreset.QWERTY_TOUCHPAD, DevicePreset.QWERTY_PLAIN
    )
    private val nonQwertyPresets = listOf(
        DevicePreset.GARAHO_FLIP, DevicePreset.TOUCH_T9, DevicePreset.KEYPAD_T9
    )

    private fun prefs(preset: DevicePreset): QwertyTestPrefs = QwertyTestPrefs().apply {
        edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
    }

    // ---- toggle defaults ---------------------------------------------------------------

    @Test fun defaultIsOnForEveryQwertyPreset() {
        assertEquals(qwertyPresets.toSet(), DrawerTypeSearchPolicy.QWERTY_PRESETS)
        for (preset in qwertyPresets) {
            assertTrue("expected ON for $preset", DrawerTypeSearchPolicy.defaultEnabledFor(preset))
            assertTrue(DrawerTypeSearchPolicy.isEnabled(prefs(preset)))
            assertNull(DrawerTypeSearchPolicy.explicitEnabled(prefs(preset)))
        }
    }

    @Test fun defaultIsOffForGarahoFlipAndNineKeyPresets() {
        for (preset in nonQwertyPresets) {
            assertFalse("expected OFF for $preset", DrawerTypeSearchPolicy.defaultEnabledFor(preset))
            assertFalse(DrawerTypeSearchPolicy.isEnabled(prefs(preset)))
        }
        // A fresh store with no preset written defaults to GARAHO_FLIP -> OFF (zero regression).
        assertFalse(DrawerTypeSearchPolicy.isEnabled(QwertyTestPrefs()))
    }

    @Test fun explicitOverrideWinsAndResetFollowsPresetAgain() {
        val p = prefs(DevicePreset.QWERTY_DPAD)
        DrawerTypeSearchPolicy.setEnabled(p, false)
        assertFalse(DrawerTypeSearchPolicy.isEnabled(p))
        assertEquals(false, DrawerTypeSearchPolicy.explicitEnabled(p))
        assertEquals(false, p.map[DrawerTypeSearchPolicy.KEY_ENABLED])

        // Explicit ON on a non-QWERTY preset is possible for a touch 9-key + BT keyboard.
        val t9 = prefs(DevicePreset.TOUCH_T9)
        DrawerTypeSearchPolicy.setEnabled(t9, true)
        assertTrue(DrawerTypeSearchPolicy.isEnabled(t9))

        DrawerTypeSearchPolicy.resetToPresetDefault(p)
        DrawerTypeSearchPolicy.resetToPresetDefault(t9)
        assertTrue(DrawerTypeSearchPolicy.isEnabled(p))
        assertFalse(DrawerTypeSearchPolicy.isEnabled(t9))
        assertFalse(p.contains(DrawerTypeSearchPolicy.KEY_ENABLED))
        assertFalse(t9.contains(DrawerTypeSearchPolicy.KEY_ENABLED))
    }

    @Test fun prefsKeyAndAllKeysContractIsStable() {
        assertEquals("device.drawerTypeSearch", DrawerTypeSearchPolicy.KEY_ENABLED)
        assertEquals(listOf("device.drawerTypeSearch"), DrawerTypeSearchPolicy.ALL_KEYS)
        assertEquals(96, DrawerTypeSearchPolicy.MAX_QUERY_LENGTH)
        assertEquals(96, zes.grh.garaho.DrawerSearchPolicy.MAX_QUERY_LENGTH)
    }

    // ---- classification ---------------------------------------------------------------

    @Test fun allLettersAndDigitsArePrintable() {
        for (i in 0..25) {
            assertEquals(
                DrawerTypeSearchKey.Type(('A' + i)),
                DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_A + i, 0)
            )
        }
        for (i in 0..9) {
            assertEquals(
                DrawerTypeSearchKey.Type(('0' + i)),
                DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_0 + i, 0)
            )
            assertEquals(
                DrawerTypeSearchKey.Type(('0' + i)),
                DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_NUMPAD_0 + i, 0)
            )
        }
        assertEquals(DrawerTypeSearchKey.Type('A'),
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_A, KeyEvent.META_SHIFT_ON))
    }

    @Test fun nonPrintableAndNavigationKeysAreIgnored() {
        for (code in listOf(
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_BACK
        )) {
            assertEquals("code=$code", DrawerTypeSearchKey.Ignore,
                DrawerTypeSearchPolicy.classify(code, 0))
        }
    }

    @Test fun modificationKeysNeverEnterTheSearchQuery() {
        for (meta in listOf(
            KeyEvent.META_ALT_ON, KeyEvent.META_ALT_LEFT_ON, KeyEvent.META_ALT_RIGHT_ON,
            KeyEvent.META_SYM_ON, KeyEvent.META_CTRL_ON, KeyEvent.META_CTRL_LEFT_ON,
            KeyEvent.META_META_ON, KeyEvent.META_META_LEFT_ON
        )) {
            for (keyCode in listOf(
                KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_J,
                KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_5
            )) {
                assertEquals("meta=$meta key=$keyCode", DrawerTypeSearchKey.Ignore,
                    DrawerTypeSearchPolicy.classify(keyCode, meta))
            }
        }
        // The specific Alt/Sym+IJKL combination stays a D-pad gesture, never query text.
        for (meta in listOf(KeyEvent.META_ALT_ON, KeyEvent.META_SYM_ON)) {
            for (code in listOf(
                KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_L
            )) {
                assertNull(DrawerTypeSearchPolicy.openingChar(
                    prefs(DevicePreset.QWERTY_DPAD), code, meta))
            }
        }
    }

    @Test fun backspaceAndEscapeAreExitKeysOnlyWithoutModifiers() {
        assertEquals(DrawerTypeSearchKey.Backspace,
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_DEL, 0))
        assertEquals(DrawerTypeSearchKey.Backspace,
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_FORWARD_DEL, 0))
        assertEquals(DrawerTypeSearchKey.Exit,
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_ESCAPE, 0))
        assertTrue(DrawerTypeSearchPolicy.isExitKey(KeyEvent.KEYCODE_DEL, 0))
        assertTrue(DrawerTypeSearchPolicy.isExitKey(KeyEvent.KEYCODE_ESCAPE, 0))
        assertFalse(DrawerTypeSearchPolicy.isExitKey(KeyEvent.KEYCODE_A, 0))
        // Ctrl+Backspace is a text-editing chord, not our exit.
        assertEquals(DrawerTypeSearchKey.Ignore,
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON))
        assertFalse(DrawerTypeSearchPolicy.isExitKey(KeyEvent.KEYCODE_DEL, KeyEvent.META_CTRL_ON))
    }

    // ---- single-key navigation reservation -------------------------------------------

    @Test fun singleKeyNavLayoutLettersAreNeverSearchText() {
        val ijkl = prefs(DevicePreset.QWERTY_DPAD).apply {
            edit().putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true).apply()
        }
        for (code in listOf(
            KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_L
        )) {
            assertNull("ijkl $code", DrawerTypeSearchPolicy.openingChar(ijkl, code, 0))
            assertEquals(DrawerTypeSearchKey.Ignore,
                DrawerTypeSearchPolicy.classify(code, 0, singleKeyNav = true,
                    navLayout = DeviceInputConfig.LAYOUT_IJKL))
        }
        // Non-layout letters and digits still type.
        assertEquals('A', DrawerTypeSearchPolicy.openingChar(ijkl, KeyEvent.KEYCODE_A, 0))
        assertEquals('W', DrawerTypeSearchPolicy.openingChar(ijkl, KeyEvent.KEYCODE_W, 0))
        assertEquals('5', DrawerTypeSearchPolicy.openingChar(ijkl, KeyEvent.KEYCODE_5, 0))

        val wasd = prefs(DevicePreset.QWERTY_DPAD).apply {
            edit()
                .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
                .putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_WASD)
                .apply()
        }
        for (code in listOf(
            KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D
        )) {
            assertNull("wasd $code", DrawerTypeSearchPolicy.openingChar(wasd, code, 0))
        }
        assertEquals('I', DrawerTypeSearchPolicy.openingChar(wasd, KeyEvent.KEYCODE_I, 0))
    }

    @Test fun singleKeyNavDoesNotReserveLettersWhenItIsOffOrOnGaraho() {
        val qwertyOff = prefs(DevicePreset.QWERTY_DPAD)
        assertEquals('I', DrawerTypeSearchPolicy.openingChar(qwertyOff, KeyEvent.KEYCODE_I, 0))

        // On the GARAHO flip preset singleKeyNav is inert, and type-to-search explicit ON still types.
        val garaho = prefs(DevicePreset.GARAHO_FLIP).apply {
            edit()
                .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
                .putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, true)
                .apply()
        }
        assertEquals('I', DrawerTypeSearchPolicy.openingChar(garaho, KeyEvent.KEYCODE_I, 0))
        assertEquals('J', DrawerTypeSearchPolicy.openingChar(garaho, KeyEvent.KEYCODE_J, 0))
    }

    @Test fun openingCharRespectsTheMasterToggle() {
        val off = prefs(DevicePreset.QWERTY_DPAD).apply {
            edit().putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, false).apply()
        }
        assertNull(DrawerTypeSearchPolicy.openingChar(off, KeyEvent.KEYCODE_A, 0))
        assertEquals(DrawerTypeSearchKey.Type('A'),
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_A, 0))
        // Classification itself is pure/toggle-agnostic; only openingChar applies the switch.
        assertNull(DrawerTypeSearchPolicy.openingChar(prefs(DevicePreset.GARAHO_FLIP),
            KeyEvent.KEYCODE_A, 0))
    }

    // ---- query editing ----------------------------------------------------------------

    @Test fun typingAppendsCharactersInOrderUpToTheLimit() {
        var edit = DrawerTypeSearchPolicy.applyEdit("", DrawerTypeSearchKey.Type('C'))
        assertEquals(DrawerTypeSearchEdit("C", close = false, handled = true), edit)
        edit = DrawerTypeSearchPolicy.applyEdit(edit.query, DrawerTypeSearchKey.Type('A'))
        edit = DrawerTypeSearchPolicy.applyEdit(edit.query, DrawerTypeSearchKey.Type('T'))
        assertEquals("CAT", edit.query)
        assertFalse(edit.close)

        val full = "x".repeat(DrawerTypeSearchPolicy.MAX_QUERY_LENGTH)
        val capped = DrawerTypeSearchPolicy.applyEdit(full, DrawerTypeSearchKey.Type('Z'))
        assertEquals(DrawerTypeSearchPolicy.MAX_QUERY_LENGTH, capped.query.length)
        assertEquals(full, capped.query)
        assertEquals(96, DrawerTypeSearchPolicy.appendChar(full, 'Z').length)
    }

    @Test fun backspaceDeletesWhileTextRemainsAndClosesOnEmpty() {
        val deleted = DrawerTypeSearchPolicy.applyEdit("ca", DrawerTypeSearchKey.Backspace)
        assertEquals("c", deleted.query)
        assertFalse(deleted.close)
        assertTrue(deleted.handled)

        val empty = DrawerTypeSearchPolicy.applyEdit("", DrawerTypeSearchKey.Backspace)
        assertEquals("", empty.query)
        assertTrue(empty.close)
        assertTrue(empty.handled)

        // Typing again after a non-empty backspace keeps the search open.
        val next = DrawerTypeSearchPolicy.applyEdit(deleted.query, DrawerTypeSearchKey.Type('a'))
        assertEquals("ca", next.query)
        assertFalse(next.close)
    }

    @Test fun escapeAlwaysClosesAndIgnoredKeysPassThrough() {
        val esc = DrawerTypeSearchPolicy.applyEdit("cam", DrawerTypeSearchKey.Exit)
        assertEquals("cam", esc.query)
        assertTrue(esc.close)
        assertTrue(esc.handled)

        val escEmpty = DrawerTypeSearchPolicy.applyEdit("", DrawerTypeSearchKey.Exit)
        assertTrue(escEmpty.close)

        val ignored = DrawerTypeSearchPolicy.applyEdit("cam", DrawerTypeSearchKey.Ignore)
        assertEquals("cam", ignored.query)
        assertFalse(ignored.close)
        assertFalse(ignored.handled)
    }

    @Test fun endToEndTypingThenBackspaceThenEscape() {
        var query = ""
        val keys = listOf(
            KeyEvent.KEYCODE_C, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_DEL
        )
        var closed = false
        for (code in keys) {
            val edit = DrawerTypeSearchPolicy.applyEdit(
                query, DrawerTypeSearchPolicy.classify(code, 0)
            )
            assertTrue(edit.handled)
            query = edit.query
            closed = edit.close
        }
        assertEquals("", query)
        assertTrue("backspace on an already empty query closes the search", closed)

        val esc = DrawerTypeSearchPolicy.applyEdit("abc",
            DrawerTypeSearchPolicy.classify(KeyEvent.KEYCODE_ESCAPE, 0))
        assertTrue(esc.close)
        assertTrue(esc.handled)
    }

    @Test fun tabEscapeAndCorruptOverridesAreSafe() {
        val p = QwertyTestPrefs()
        p.edit().putString(DrawerTypeSearchPolicy.KEY_ENABLED, "not-a-bool").apply()
        // Wrong type: SharedPreferences getBoolean returns the fallback (false), no crash.
        assertFalse(DrawerTypeSearchPolicy.isEnabled(p))
        p.edit().putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, true).apply()
        assertTrue(DrawerTypeSearchPolicy.isEnabled(p))
    }
}
