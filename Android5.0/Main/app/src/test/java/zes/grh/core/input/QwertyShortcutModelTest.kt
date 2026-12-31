package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM contract for the QWERTY shortcut model: A–Z/0–9 mapping, 400/500/650 thresholds, the
 * `qwerty.*` preference codec (off by default), conflict detection and one-binding-per-key
 * replacement semantics.
 */
class QwertyShortcutModelTest {
    private val app = QwertyShortcutTarget.App("com.example.notes/.MainActivity", "Notes")
    private val appNoLabel = QwertyShortcutTarget.App("com.example.notes/.MainActivity")

    // ---- key mapping ----------------------------------------------------------------

    @Test fun everyLetterAndDigitKeycodeMapsInOrder() {
        for (i in 0..25) {
            assertEquals(QwertyKey.ALL[i], QwertyKey.fromKeyCode(KeyEvent.KEYCODE_A + i))
            assertEquals(('A' + i).toString(), QwertyKey.ALL[i].label)
        }
        for (i in 0..9) {
            val letterIndex = 26 + i
            assertEquals(QwertyKey.ALL[letterIndex], QwertyKey.fromKeyCode(KeyEvent.KEYCODE_0 + i))
            assertEquals(QwertyKey.ALL[letterIndex], QwertyKey.fromKeyCode(KeyEvent.KEYCODE_NUMPAD_0 + i))
            assertEquals(i.toString(), QwertyKey.ALL[letterIndex].label)
        }
        assertEquals(36, QwertyKey.ALL.size)
        assertEquals(26, QwertyKey.LETTERS.size)
        assertEquals(10, QwertyKey.DIGITS.size)
        assertEquals(QwertyKey.A, QwertyKey.fromLabel('a'))
        assertEquals(QwertyKey.NUM_3, QwertyKey.fromLabel('3'))
        assertNull(QwertyKey.fromLabel('#'))
    }

    @Test fun nonQwertyKeycodesAreNotShortcutKeys() {
        val ignored = listOf(
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_SHIFT_LEFT,
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND
        )
        for (code in ignored) assertNull("keyCode $code", QwertyKey.fromKeyCode(code))
        assertNull(QwertyKey.fromKeyCode(0))
    }

    @Test fun modifiersAreExcludedButShiftIsAllowed() {
        assertNotNull(QwertyShortcutModel.shortcutKeyFor(KeyEvent.KEYCODE_A, 0))
        assertEquals(QwertyKey.A,
            QwertyShortcutModel.shortcutKeyFor(KeyEvent.KEYCODE_A, KeyEvent.META_SHIFT_ON))
        for (meta in listOf(
            KeyEvent.META_ALT_ON, KeyEvent.META_ALT_LEFT_ON, KeyEvent.META_ALT_RIGHT_ON,
            KeyEvent.META_SYM_ON, KeyEvent.META_CTRL_ON, KeyEvent.META_CTRL_LEFT_ON,
            KeyEvent.META_META_ON, KeyEvent.META_META_LEFT_ON
        )) {
            assertNull("meta $meta", QwertyShortcutModel.shortcutKeyFor(KeyEvent.KEYCODE_A, meta))
        }
        assertNull(QwertyShortcutModel.shortcutKeyFor(KeyEvent.KEYCODE_DPAD_UP, 0))
    }

    // ---- thresholds -----------------------------------------------------------------

    @Test fun thresholdsAreExactly400500650() {
        assertEquals(listOf(400, 500, 650), QwertyShortcutModel.THRESHOLDS_MS)
        assertEquals(500, QwertyShortcutModel.DEFAULT_THRESHOLD_MS)
        assertEquals(400, QwertyShortcutModel.sanitizeThreshold(400))
        assertEquals(500, QwertyShortcutModel.sanitizeThreshold(500))
        assertEquals(650, QwertyShortcutModel.sanitizeThreshold(650))
        // Unknown / corrupt values safely fall back to the default.
        assertEquals(500, QwertyShortcutModel.sanitizeThreshold(0))
        assertEquals(500, QwertyShortcutModel.sanitizeThreshold(401))
        assertEquals(500, QwertyShortcutModel.sanitizeThreshold(-999))
        assertEquals(500, QwertyShortcutModel.sanitizeThreshold(Int.MAX_VALUE))
    }

    @Test fun thresholdCycleWrapsBothDirections() {
        assertEquals(500, QwertyShortcutModel.nextThreshold(400))
        assertEquals(650, QwertyShortcutModel.nextThreshold(500))
        assertEquals(400, QwertyShortcutModel.nextThreshold(650))
        assertEquals(650, QwertyShortcutModel.nextThreshold(400, -1))
        assertEquals(500, QwertyShortcutModel.nextThreshold(650, -1))
        assertEquals(400, QwertyShortcutModel.nextThreshold(500, -1))
        // Corrupt current value starts from the default index, then steps.
        assertEquals(650, QwertyShortcutModel.nextThreshold(12345))
        assertEquals(400, QwertyShortcutModel.nextThreshold(12345, -1))
    }

    // ---- codec ----------------------------------------------------------------------

    @Test fun everyActionRoundTripsThroughItsWireId() {
        for (action in QwertyQuickAction.values()) {
            val encoded = QwertyShortcutCodec.encode(QwertyShortcutTarget.Action(action))
            assertEquals("action:" + action.id, encoded)
            assertEquals(QwertyShortcutTarget.Action(action), QwertyShortcutCodec.decode(encoded))
        }
        assertEquals(10, QwertyQuickAction.values().size)
        assertEquals(
            listOf("control_center", "notifications", "settings", "wifi", "bluetooth",
                "flashlight", "mute", "lock_screen", "drawer", "search"),
            QwertyQuickAction.values().map { it.id }
        )
    }

    @Test fun appComponentAndOptionalLabelRoundTrip() {
        assertEquals("app:com.example.notes/.MainActivity|Notes", QwertyShortcutCodec.encode(app))
        assertEquals(app, QwertyShortcutCodec.decode(QwertyShortcutCodec.encode(app)))
        assertEquals(appNoLabel, QwertyShortcutCodec.decode(QwertyShortcutCodec.encode(appNoLabel)))
        assertEquals("app:com.example.notes/.MainActivity", QwertyShortcutCodec.encode(appNoLabel))
        // A label containing the separator is flattened rather than breaking the codec.
        val odd = QwertyShortcutTarget.App("com.example.notes/.MainActivity", "a|b")
        val decoded = QwertyShortcutCodec.decode(QwertyShortcutCodec.encode(odd))
        assertEquals("a b", (decoded as QwertyShortcutTarget.App).label)
        assertTrue(QwertyShortcutCodec.decode("app:com.example.a/.B") is QwertyShortcutTarget.App)
    }

    @Test fun corruptOrUnknownBindingValuesDecodeToNull() {
        for (raw in listOf(
            null, "", "   ", "action:does_not_exist", "app:", "app:no_slash",
            "app:/", "app:pkg/", "app:pkg/a b", "garbage",
            "app:a/b/c", "action"
        )) {
            assertNull("raw=$raw", QwertyShortcutCodec.decode(raw))
        }
    }

    @Test fun decoderToleratesBareActionIdsAndBareComponents() {
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS),
            QwertyShortcutCodec.decode("settings"))
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.CONTROL_CENTER),
            QwertyShortcutCodec.decode(" ACTION:Control_Center "))
        assertEquals(QwertyShortcutTarget.App("com.pkg/.Main"),
            QwertyShortcutCodec.decode("com.pkg/.Main"))
    }

    @Test fun componentValidationMatchesComponentNameFlattening() {
        assertTrue(QwertyShortcutCodec.isValidComponent("com.example.notes/.MainActivity"))
        assertTrue(QwertyShortcutCodec.isValidComponent("com.example/com.example.MainActivity"))
        assertFalse(QwertyShortcutCodec.isValidComponent(""))
        assertFalse(QwertyShortcutCodec.isValidComponent("com.example"))
        assertFalse(QwertyShortcutCodec.isValidComponent("com.example/"))
        assertFalse(QwertyShortcutCodec.isValidComponent("/Main"))
        assertFalse(QwertyShortcutCodec.isValidComponent("com.example/a b"))
        assertFalse(QwertyShortcutCodec.isValidComponent("com.example/a/b"))
    }

    // ---- preference storage ----------------------------------------------------------

    @Test fun freshStoreIsOffWithDefaultThresholdAndNoBindings() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        assertFalse(store.enabled)
        assertEquals(500, store.thresholdMs)
        assertTrue(store.bindings().isEmpty())
        assertEquals(38, QwertyShortcutModel.ALL_KEYS.size)
        assertEquals(38, QwertyShortcutModel.ALL_KEYS.toSet().size)
        assertTrue(QwertyShortcutModel.ALL_KEYS.all { it.startsWith("qwerty.") })
        assertTrue(QwertyShortcutModel.isShortcutPrefKey("qwerty.binding.A"))
        assertFalse(QwertyShortcutModel.isShortcutPrefKey("device.preset"))
    }

    @Test fun enableThresholdAndBindingsPersistUnderDocumentedKeys() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.thresholdMs = 650
        val result = store.bind(QwertyKey.Q, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH))
        assertTrue(result.applied)
        assertFalse(result.replaced != null)
        prefs.edit()
            .putString(QwertyShortcutModel.bindingKey(QwertyKey.NUM_5),
                QwertyShortcutCodec.encode(app))
            .apply()

        // A brand-new store instance sees exactly the persisted values (no in-memory cache).
        val reread = QwertyShortcutStore(prefs)
        assertTrue(reread.enabled)
        assertEquals(650, reread.thresholdMs)
        assertEquals(
            mapOf(
                QwertyKey.Q to QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH),
                QwertyKey.NUM_5 to app
            ),
            reread.bindings()
        )
        assertEquals(true, prefs.map["qwerty.enabled"])
        assertEquals(650, prefs.map["qwerty.thresholdMs"])
        assertEquals("action:search", prefs.map["qwerty.binding.Q"])
        assertEquals(QwertyShortcutModel.bindingKey(QwertyKey.NUM_5), "qwerty.binding.5")
        // bindings() is ordered A–Z/0–9 regardless of write order.
        assertEquals(listOf(QwertyKey.Q, QwertyKey.NUM_5), reread.bindings().keys.toList())
    }

    @Test fun invalidStoredThresholdFallsBackAndWriteSanitizes() {
        val prefs = QwertyTestPrefs()
        prefs.edit().putInt(QwertyShortcutModel.KEY_THRESHOLD_MS, 777).apply()
        val store = QwertyShortcutStore(prefs)
        assertEquals(500, store.thresholdMs)
        store.thresholdMs = 9999
        assertEquals(500, prefs.map["qwerty.thresholdMs"])
        store.thresholdMs = 400
        assertEquals(400, store.thresholdMs)
    }

    @Test fun corruptBindingEntriesAreSkippedNeverThrown() {
        val prefs = QwertyTestPrefs()
        prefs.edit()
            .putString("qwerty.binding.A", "action:nope")
            .putString("qwerty.binding.B", "app:broken")
            .putString("qwerty.binding.C", "action:settings")
            .putString("qwerty.binding.1", "app:com.pkg/.Main")
            .apply()
        val map = QwertyShortcutStore(prefs).bindings()
        assertEquals(setOf(QwertyKey.C, QwertyKey.NUM_1), map.keys)
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS), map[QwertyKey.C])
    }

    @Test fun sameKeyCanOnlyHoldOneBindingAndReplaceReturnsOld() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        val first = store.bind(QwertyKey.A, QwertyShortcutTarget.Action(QwertyQuickAction.WIFI))
        assertTrue(first.applied)
        assertNull(first.replaced)
        assertEquals(1, store.bindings().size)

        val second = store.bind(QwertyKey.A, app)
        assertTrue(second.applied)
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.WIFI), second.replaced)
        assertEquals(1, store.bindings().size)
        assertEquals(app, store.targetFor(QwertyKey.A))

        // A different key is independent.
        assertTrue(store.bind(QwertyKey.B, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH)).applied)
        assertEquals(2, store.bindings().size)
    }

    @Test fun replaceExistingFalseRejectsConflictAndLeavesOldBinding() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.bind(QwertyKey.A, QwertyShortcutTarget.Action(QwertyQuickAction.WIFI))
        val rejected = store.bind(QwertyKey.A, app, replaceExisting = false)
        assertFalse(rejected.applied)
        assertTrue(QwertyConflict.KEY_ALREADY_BOUND in rejected.conflicts)
        assertNull(rejected.replaced)
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.WIFI), store.targetFor(QwertyKey.A))
    }

    @Test fun invalidAppTargetIsRejected() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        val result = store.bind(QwertyKey.A, QwertyShortcutTarget.App("not-a-component"))
        assertFalse(result.applied)
        assertTrue(QwertyConflict.INVALID_TARGET in result.conflicts)
        assertTrue(store.bindings().isEmpty())
        assertNull(prefs.map["qwerty.binding.A"])
    }

    @Test fun reservedSingleKeyNavLettersAreRejectedOnlyWhenNavApplies() {
        val prefs = QwertyTestPrefs()
        prefs.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_DPAD.id)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_IJKL)
            .apply()
        val store = QwertyShortcutStore(prefs)
        val rejected = store.bind(QwertyKey.I, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH))
        assertFalse(rejected.applied)
        assertTrue(QwertyConflict.RESERVED_FOR_SINGLE_KEY_NAV in rejected.conflicts)
        // A is not part of IJKL, so it is fine.
        assertTrue(store.bind(QwertyKey.A, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH)).applied)

        // Switch layout to WASD: W becomes reserved and I becomes free again.
        prefs.edit().putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_WASD).apply()
        val w = store.bind(QwertyKey.W, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH))
        assertFalse(w.applied)
        assertTrue(QwertyConflict.RESERVED_FOR_SINGLE_KEY_NAV in w.conflicts)
        assertTrue(store.bind(QwertyKey.I, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH)).applied)

        // GARAHO flip preset never uses single-key navigation: no reservation there.
        prefs.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.GARAHO_FLIP.id).apply()
        assertTrue(store.bind(QwertyKey.J, QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS)).applied)
    }

    @Test fun navReservedKeysTracksTheLiveSingleKeyNavigationLayout() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        assertEquals(emptySet<QwertyKey>(), store.navReservedKeys())

        prefs.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_DPAD.id)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .apply()
        assertEquals(setOf(QwertyKey.I, QwertyKey.J, QwertyKey.K, QwertyKey.L), store.navReservedKeys())

        prefs.edit().putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_WASD).apply()
        assertEquals(setOf(QwertyKey.W, QwertyKey.A, QwertyKey.S, QwertyKey.D), store.navReservedKeys())

        prefs.edit().putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, false).apply()
        assertEquals(emptySet<QwertyKey>(), store.navReservedKeys())

        prefs.edit()
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.GARAHO_FLIP.id)
            .apply()
        assertEquals(emptySet<QwertyKey>(), store.navReservedKeys())
    }

    @Test fun pureConflictSetReportsAlreadyBoundAndReservedTogether() {
        val bindings = mapOf(QwertyKey.A to QwertyShortcutTarget.Action(QwertyQuickAction.WIFI))
        val c = QwertyShortcutModel.conflictsFor(
            QwertyKey.A, app, bindings, singleKeyNav = false
        )
        assertEquals(setOf(QwertyConflict.KEY_ALREADY_BOUND), c)
        val reserved = QwertyShortcutModel.conflictsFor(
            QwertyKey.K, app, bindings, singleKeyNav = true, navLayout = DeviceInputConfig.LAYOUT_IJKL
        )
        assertEquals(setOf(QwertyConflict.RESERVED_FOR_SINGLE_KEY_NAV), reserved)
        assertEquals(emptySet<QwertyConflict>(),
            QwertyShortcutModel.conflictsFor(QwertyKey.A, app, emptyMap()))
    }

    @Test fun clearClearAllAndResetAllRespectScope() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.thresholdMs = 400
        store.bind(QwertyKey.A, QwertyShortcutTarget.Action(QwertyQuickAction.WIFI))
        store.bind(QwertyKey.B, QwertyShortcutTarget.Action(QwertyQuickAction.SEARCH))

        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.WIFI), store.clear(QwertyKey.A))
        assertNull(store.clear(QwertyKey.A))
        assertEquals(setOf(QwertyKey.B), store.bindings().keys)

        store.clearAll()
        assertTrue(store.bindings().isEmpty())
        assertTrue(store.enabled)
        assertEquals(400, store.thresholdMs)

        store.bind(QwertyKey.C, QwertyShortcutTarget.Action(QwertyQuickAction.DRAWER))
        store.resetAll()
        assertTrue(store.bindings().isEmpty())
        assertFalse(store.enabled)
        assertEquals(500, store.thresholdMs)
        assertTrue(prefs.map.keys.none { it.startsWith("qwerty.") })
    }

    @Test fun allKeysListMatchesTheWrittenSurface() {
        val prefs = QwertyTestPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.thresholdMs = 500
        for (key in QwertyKey.ALL) {
            store.bind(key, QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS),
                replaceExisting = true)
        }
        assertEquals(QwertyShortcutModel.ALL_KEYS.toSet(), prefs.map.keys)
    }
}
