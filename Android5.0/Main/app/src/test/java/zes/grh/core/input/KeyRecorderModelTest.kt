package zes.grh.core.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey

/**
 * Pure-JVM coverage of the arbitrary physical-key recorder model:
 * codec, SharedPreferences storage/legacy compatibility, six-preset defaults, real-event
 * capture (keyCode + scanCode + normalized metaState + short/long press), conflict detection,
 * and staged clear/reset/save/cancel semantics.
 */
class KeyRecorderModelTest {
    private val ctrl = KeyEvent.META_CTRL_ON
    private val alt = KeyEvent.META_ALT_ON
    private val shift = KeyEvent.META_SHIFT_ON

    private fun model(
        slot: KeyRecorderSlot = KeyRecorderSlot.CONFIRM,
        overrides: Map<KeyRecorderSlot, KeyBinding> = emptyMap(),
        preset: DevicePreset = DevicePreset.TOUCH_T9,
        singleKeyNav: Boolean = false,
        navLayout: String = DeviceInputConfig.LAYOUT_IJKL
    ) = KeyRecorderModel(slot, overrides, preset, singleKeyNav, navLayout)

    private fun KeyRecorderModel.tap(
        keyCode: Int,
        scanCode: Int = 0,
        metaState: Int = 0,
        downAt: Long = 1000L,
        upAt: Long = 1080L
    ): CaptureOutcome {
        val down = onKeyDown(keyCode, scanCode, metaState, downAt)
        if (down != CaptureOutcome.PENDING) return down
        return onKeyUp(keyCode, metaState, upAt)
    }

    // ---------------------------------------------------------------- codec / KeyBinding

    @Test fun codecRoundTripsKeyCodeScanCodeMetaAndLongPress() {
        val binding = KeyBinding(
            keyCode = KeyEvent.KEYCODE_A,
            scanCode = 30,
            metaState = KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON or KeyEvent.META_ALT_ON,
            longPress = true
        )
        val encoded = KeyBindingCodec.encode(binding)
        assertEquals(
            "v1:kc=${KeyEvent.KEYCODE_A}:sc=30:meta=${KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_ALT_ON}:lp=1",
            encoded
        )
        val decoded = KeyBindingCodec.decode(encoded)!!
        assertEquals(KeyEvent.KEYCODE_A, decoded.keyCode)
        assertEquals(30, decoded.scanCode)
        assertEquals(KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_ALT_ON, decoded.metaState)
        assertTrue(decoded.longPress)

        val simple = KeyBinding(KeyEvent.KEYCODE_TAB, 15)
        assertEquals(
            KeyBinding(KeyEvent.KEYCODE_TAB, 15, 0, false),
            KeyBindingCodec.decode(KeyBindingCodec.encode(simple))
        )
        // Scan-only custom OEM key (KEYCODE_UNKNOWN + scanCode) survives the round trip.
        val scanOnly = KeyBinding(0, 200, 0, false)
        assertEquals(scanOnly, KeyBindingCodec.decode(KeyBindingCodec.encode(scanOnly)))
    }

    @Test fun codecIsTolerantAndRejectsUnusableValues() {
        assertNull(KeyBindingCodec.decode(null))
        assertNull(KeyBindingCodec.decode(""))
        assertNull(KeyBindingCodec.decode("   "))
        assertNull(KeyBindingCodec.decode("garbage"))
        assertNull(KeyBindingCodec.decode("v9:kc=66:sc=0:meta=0:lp=0"))
        assertNull(KeyBindingCodec.decode("v1:kc=0:sc=0:meta=0:lp=0"))
        assertNull(KeyBindingCodec.decode("v1:kc=-1:sc=0:meta=0:lp=0"))
        assertNull(KeyBindingCodec.decode("v1:kc=999999:sc=0:meta=0:lp=0"))
        assertNull(KeyBindingCodec.decode("v1:kc=66:sc=999999:meta=0:lp=0"))
        assertNull(KeyBindingCodec.decode("0"))
        assertNull(KeyBindingCodec.decode("-3"))

        // Legacy plain Int keyCode still decodes (old Settings candidate picker values).
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU), KeyBindingCodec.decode(KeyEvent.KEYCODE_MENU.toString()))

        // Unknown fields are ignored; missing numeric fields default to 0; lp accepts true/1.
        val tolerant = KeyBindingCodec.decode("v1:future=x:kc=66:sc=28:meta=1:lp=true")!!
        assertEquals(KeyEvent.KEYCODE_ENTER, tolerant.keyCode)
        assertEquals(28, tolerant.scanCode)
        assertEquals(KeyEvent.META_SHIFT_ON, tolerant.metaState)
        assertTrue(tolerant.longPress)
        assertEquals(KeyBinding(KEYCODE_X, 12), KeyBindingCodec.decode("v1:kc=$KEYCODE_X:sc=12"))
    }

    @Test fun metaNormalizationCollapsesSidesAndIgnoresLockStates() {
        val left = KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_LEFT_ON or
            KeyEvent.META_ALT_ON or KeyEvent.META_META_RIGHT_ON
        val right = KeyEvent.META_CTRL_RIGHT_ON or KeyEvent.META_SHIFT_ON or
            KeyEvent.META_ALT_RIGHT_ON or KeyEvent.META_META_ON
        assertEquals(KeyModifiers.normalize(left), KeyModifiers.normalize(right))
        assertEquals(
            listOf(KeyModifiers.CTRL, KeyModifiers.ALT, KeyModifiers.SHIFT, KeyModifiers.META),
            KeyModifiers.parts(left)
        )
        assertEquals(0, KeyModifiers.normalize(KeyEvent.META_CAPS_LOCK_ON or KeyEvent.META_NUM_LOCK_ON))

        assertTrue(KeyModifiers.isModifierKey(KeyEvent.KEYCODE_CTRL_LEFT))
        assertTrue(KeyModifiers.isModifierKey(KeyEvent.KEYCODE_SHIFT_RIGHT))
        assertFalse(KeyModifiers.isModifierKey(KeyEvent.KEYCODE_A))
        assertFalse(KeyModifiers.isModifierKey(KeyEvent.KEYCODE_ENTER))
    }

    @Test fun bindingMatchingAndCollisionRules() {
        val ctrlA = KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl, false)
        assertTrue(ctrlA.matches(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_LEFT_ON, false))
        assertTrue("keyCode is authoritative when scanCode differs", ctrlA.matches(KeyEvent.KEYCODE_A, 31, ctrl, false))
        assertFalse(ctrlA.matches(KeyEvent.KEYCODE_A, 30, 0, false))
        assertFalse(ctrlA.matches(KeyEvent.KEYCODE_A, 30, ctrl, true))
        assertFalse(ctrlA.matches(KeyEvent.KEYCODE_B, 30, ctrl, false))

        val scanOnly = KeyBinding(0, 200, 0, false)
        assertTrue(scanOnly.matches(0, 200, 0, false))
        assertTrue(scanOnly.matches(KeyEvent.KEYCODE_UNKNOWN, 200, 0, false))
        assertFalse(scanOnly.matches(0, 201, 0, false))

        assertTrue(ctrlA.collidesWith(KeyBinding(KeyEvent.KEYCODE_A, 99, ctrl, false)))
        assertFalse(ctrlA.collidesWith(KeyBinding(KeyEvent.KEYCODE_A, 30, 0, false)))
        assertFalse(ctrlA.collidesWith(KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl, true)))
        assertTrue(scanOnly.collidesWith(KeyBinding(KeyEvent.KEYCODE_A, 200, 0, false)))
        assertTrue(scanOnly.collidesWith(KeyBinding(0, 200, 0, false)))

        assertTrue(KeyBinding(KeyEvent.KEYCODE_A).isLegacyCompatible)
        assertTrue(KeyBinding(KeyEvent.KEYCODE_A, scanCode = 30).isLegacyCompatible)
        assertFalse(KeyBinding(KeyEvent.KEYCODE_A, metaState = ctrl).isLegacyCompatible)
        assertFalse(KeyBinding(KeyEvent.KEYCODE_A, longPress = true).isLegacyCompatible)
        assertFalse(scanOnly.isLegacyCompatible)
    }

    // ---------------------------------------------------------------- storage / legacy

    @Test fun storePrefersEncodedBindingFallsBackToLegacyIntAndMirrorsSimpleKeys() {
        val prefs = TouchpadTestPrefs()
        assertTrue(KeyRecorderStore.readOverrides(prefs).isEmpty())

        // Old Settings candidate picker stored a plain Int keyCode; it must be honoured.
        prefs.edit().putInt(KeyRecorderSlot.CONFIRM.legacyPrefKey, KeyEvent.KEYCODE_SPACE).apply()
        assertEquals(
            KeyBinding(KeyEvent.KEYCODE_SPACE),
            KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.CONFIRM]
        )

        // Simple binding is mirrored into the legacy Int so current dispatch keeps working.
        KeyRecorderStore.writeOverride(prefs, KeyRecorderSlot.SOFT_LEFT, KeyBinding(KeyEvent.KEYCODE_MENU, 139))
        assertEquals(KeyEvent.KEYCODE_MENU, prefs.getInt(KeyRecorderSlot.SOFT_LEFT.legacyPrefKey, 0))
        assertNotNull(prefs.getString(KeyRecorderSlot.SOFT_LEFT.bindingPrefKey, null))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139), KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.SOFT_LEFT])

        // Modifier/long-press/scan-only bindings need the encoded String and must NOT leave a
        // misleading keyCode-only legacy mirror behind.
        val combo = KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl or shift, false)
        KeyRecorderStore.writeOverride(prefs, KeyRecorderSlot.CONFIRM, combo)
        assertEquals(0, prefs.getInt(KeyRecorderSlot.CONFIRM.legacyPrefKey, 0))
        assertEquals(combo, KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.CONFIRM])

        val scanOnly = KeyBinding(0, 200)
        KeyRecorderStore.writeOverride(prefs, KeyRecorderSlot.UP, scanOnly)
        assertEquals(0, prefs.getInt(KeyRecorderSlot.UP.legacyPrefKey, 0))
        assertEquals(scanOnly, KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.UP])

        // Encoded value wins over a stale legacy Int; malformed encoded value falls back.
        prefs.edit()
            .putInt(KeyRecorderSlot.CONFIRM.legacyPrefKey, KeyEvent.KEYCODE_ENTER)
            .apply()
        assertEquals(combo, KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.CONFIRM])
        prefs.edit().putString(KeyRecorderSlot.CONFIRM.bindingPrefKey, "broken").apply()
        assertEquals(
            KeyBinding(KeyEvent.KEYCODE_ENTER),
            KeyRecorderStore.readOverrides(prefs)[KeyRecorderSlot.CONFIRM]
        )
    }

    @Test fun saveOverridesReplacesWholeDraftAndResetPresetClearsEveryKey() {
        val prefs = TouchpadTestPrefs()
        val a = KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl)
        val b = KeyBinding(KeyEvent.KEYCODE_B, 48, 0, longPress = true)
        KeyRecorderStore.saveOverrides(
            prefs,
            mapOf(KeyRecorderSlot.CONFIRM to a, KeyRecorderSlot.SOFT_LEFT to KeyBinding(KeyEvent.KEYCODE_MENU))
        )
        assertEquals(2, KeyRecorderStore.readOverrides(prefs).size)
        assertEquals(KeyEvent.KEYCODE_MENU, prefs.getInt(KeyRecorderSlot.SOFT_LEFT.legacyPrefKey, 0))

        // Saving a new map removes absent overrides (and their legacy mirrors).
        KeyRecorderStore.saveOverrides(prefs, mapOf(KeyRecorderSlot.UP to b))
        val after = KeyRecorderStore.readOverrides(prefs)
        assertEquals(setOf(KeyRecorderSlot.UP), after.keys)
        assertEquals(b, after[KeyRecorderSlot.UP])
        assertEquals(0, prefs.getInt(KeyRecorderSlot.SOFT_LEFT.legacyPrefKey, 0))
        assertNull(prefs.getString(KeyRecorderSlot.CONFIRM.bindingPrefKey, null))

        KeyRecorderStore.resetPreset(prefs)
        assertTrue(KeyRecorderStore.readOverrides(prefs).isEmpty())
        for (slot in KeyRecorderSlot.values()) {
            assertEquals(0, prefs.getInt(slot.legacyPrefKey, 0))
            assertNull(prefs.getString(slot.bindingPrefKey, null))
        }
    }

    @Test fun newPreferenceKeysAreSevenDistinctFullBindings() {
        assertEquals(7, KeyRecorderStore.PREF_KEYS.size)
        assertEquals(7, KeyRecorderStore.PREF_KEYS.toSet().size)
        assertTrue(KeyRecorderStore.PREF_KEYS.all { it.startsWith(KEY_RECORDER_BINDING_PREFIX) })
        assertEquals(7, KeyRecorderSlot.ORDER.size)
        for (slot in KeyRecorderSlot.ORDER) {
            assertEquals(slot, KeyRecorderSlot.fromRowId(slot.rowId))
            assertEquals(slot, KeyRecorderSlot.fromBindingPrefKey(slot.bindingPrefKey))
            // Wiring note: these seven new keys must be added to BackupCatalog/Backup. They may also
            // be appended to DeviceInputConfig.ALL_KEYS once the backup tests cover them.
        }
        assertNull(KeyRecorderSlot.fromRowId("nope"))
    }

    // ---------------------------------------------------------------- presets / DeviceProfiles

    @Test fun defaultsCoverAllSixPresetsAndMatchDeviceInputPolicy() {
        assertEquals(6, DevicePreset.values().size)
        for (preset in DevicePreset.values()) {
            val mapping = KeyRecorderDefaults.forPreset(preset)
            assertEquals(preset, mapping.preset)
            assertEquals(KeyRecorderSlot.values().toSet(), mapping.slotDefaults.keys)
            for (slot in KeyRecorderSlot.values()) {
                assertEquals(KeyBinding(slot.defaultKeyCode), mapping.slotDefaults[slot])
            }
            if (preset == DevicePreset.GARAHO_FLIP) {
                assertFalse(mapping.remapActive)
                assertTrue(mapping.builtIns.isEmpty())
            } else {
                assertTrue(mapping.remapActive)
                assertTrue(mapping.builtIns.isNotEmpty())
            }
            assertEquals(preset != DevicePreset.GARAHO_FLIP, KeyRecorderDefaults.remapActive(preset))
        }
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.SOFT_LEFT))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.SOFT_RIGHT))
        assertEquals(GarahoKey.OK, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.CONFIRM))
        assertEquals(GarahoKey.DPAD_UP, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.UP))
        assertEquals(GarahoKey.DPAD_DOWN, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.DOWN))
        assertEquals(GarahoKey.DPAD_LEFT, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.LEFT))
        assertEquals(GarahoKey.DPAD_RIGHT, KeyRecorderDefaults.logicalKeyFor(KeyRecorderSlot.RIGHT))
    }

    @Test fun builtInDefaultsMirrorTheRealNonGarahoPolicyForEveryPreset() {
        for (preset in DevicePreset.values()) {
            if (preset == DevicePreset.GARAHO_FLIP) continue
            for (singleKeyNav in listOf(false, true)) {
                for (layout in listOf(DeviceInputConfig.LAYOUT_IJKL, DeviceInputConfig.LAYOUT_WASD)) {
                    val prefs = TouchpadTestPrefs()
                    prefs.edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
                    val config = DeviceInputConfig(prefs)
                    config.singleKeyNav = singleKeyNav
                    config.navLayout = layout
                    val mapping = KeyRecorderDefaults.forPreset(preset, singleKeyNav, layout)
                    for (built in mapping.builtIns) {
                        assertEquals(
                            "policy mismatch ${preset.id} / ${built.binding}",
                            built.logicalKey,
                            DeviceInputPolicy.map(built.binding.keyCode, built.binding.metaState, config)
                        )
                    }
                    // Slot defaults handled by DeviceInputPolicy: softkey substitutes `*` / `#`.
                    assertEquals(
                        GarahoKey.SOFT_LEFT_BOTTOM,
                        DeviceInputPolicy.map(KeyEvent.KEYCODE_STAR, 0, config)
                    )
                    assertEquals(
                        GarahoKey.SOFT_RIGHT_BOTTOM,
                        DeviceInputPolicy.map(KeyEvent.KEYCODE_POUND, 0, config)
                    )
                }
            }
        }
        // The GARAHO flip preset is deliberately inert for the whole policy.
        val garahoPrefs = TouchpadTestPrefs()
        garahoPrefs.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.GARAHO_FLIP.id).apply()
        val garaho = DeviceInputConfig(garahoPrefs)
        garaho.singleKeyNav = true
        assertNull(DeviceInputPolicy.map(KeyEvent.KEYCODE_STAR, 0, garaho))
        assertNull(DeviceInputPolicy.map(KeyEvent.KEYCODE_TAB, 0, garaho))
        assertNull(DeviceInputPolicy.map(KeyEvent.KEYCODE_I, 0, garaho))
    }

    @Test fun builtInDefaultsCoverTabBackspaceAltSymAndSingleKeyNavLetters() {
        val mapping = KeyRecorderDefaults.forPreset(DevicePreset.QWERTY_PLAIN)
        fun has(keyCode: Int, meta: Int, target: GarahoKey): Boolean =
            mapping.builtIns.any { it.slot == null && it.binding.keyCode == keyCode &&
                it.binding.metaState == meta && it.logicalKey == target }
        assertTrue(has(KeyEvent.KEYCODE_TAB, 0, GarahoKey.DPAD_DOWN))
        assertTrue(has(KeyEvent.KEYCODE_TAB, shift, GarahoKey.DPAD_UP))
        assertTrue(has(KeyEvent.KEYCODE_DEL, 0, GarahoKey.BACK))
        for (meta in listOf(alt, KeyEvent.META_SYM_ON)) {
            assertTrue(has(KeyEvent.KEYCODE_I, meta, GarahoKey.DPAD_UP))
            assertTrue(has(KeyEvent.KEYCODE_W, meta, GarahoKey.DPAD_UP))
            assertTrue(has(KeyEvent.KEYCODE_K, meta, GarahoKey.DPAD_DOWN))
            assertTrue(has(KeyEvent.KEYCODE_S, meta, GarahoKey.DPAD_DOWN))
            assertTrue(has(KeyEvent.KEYCODE_J, meta, GarahoKey.DPAD_LEFT))
            assertTrue(has(KeyEvent.KEYCODE_A, meta, GarahoKey.DPAD_LEFT))
            assertTrue(has(KeyEvent.KEYCODE_L, meta, GarahoKey.DPAD_RIGHT))
            assertTrue(has(KeyEvent.KEYCODE_D, meta, GarahoKey.DPAD_RIGHT))
        }
        val ijklNav = KeyRecorderDefaults.forPreset(DevicePreset.TOUCH_T9, singleKeyNav = true)
        assertTrue(ijklNav.builtIns.any { it.binding == KeyBinding(KeyEvent.KEYCODE_I) && it.logicalKey == GarahoKey.DPAD_UP })
        assertFalse(ijklNav.builtIns.any { it.binding == KeyBinding(KeyEvent.KEYCODE_W) })
        val wasdNav = KeyRecorderDefaults.forPreset(
            DevicePreset.TOUCH_T9, singleKeyNav = true, navLayout = DeviceInputConfig.LAYOUT_WASD
        )
        assertTrue(wasdNav.builtIns.any { it.binding == KeyBinding(KeyEvent.KEYCODE_W) && it.logicalKey == GarahoKey.DPAD_UP })
        assertFalse(wasdNav.builtIns.any { it.binding == KeyBinding(KeyEvent.KEYCODE_I) })
    }

    // ---------------------------------------------------------------- capture

    @Test fun captureRecordsRealKeyCodeScanCodeAndMetaState() {
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(100L)
        assertEquals(KeyRecorderPhase.CAPTURE, m.phase)

        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_MENU, 139, 0, 110L))
        assertEquals(KeyEvent.KEYCODE_MENU, m.live?.keyCode)
        assertEquals(139, m.live?.scanCode)
        assertFalse(m.live?.longPress == true)
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_MENU, 0, 150L))
        assertEquals(KeyRecorderPhase.EDIT, m.phase)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139, 0, false), m.binding)
        assertTrue(m.isCustom)
        assertEquals(KeyRecorderNoticeKind.CAPTURED, m.notice.kind)
        assertNull(m.live)

        // Every explicitly listed recordable key is accepted with its scanCode.
        val recordable = listOf(
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_POUND, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET
        )
        // Free the two softkey default keys and the confirm slot so `*` / `#` / etc. do not
        // collide with another slot's preset default while this loop records each key.
        val target = model(
            slot = KeyRecorderSlot.CONFIRM,
            overrides = mapOf(
                KeyRecorderSlot.SOFT_LEFT to KeyBinding(KeyEvent.KEYCODE_F1),
                KeyRecorderSlot.SOFT_RIGHT to KeyBinding(KeyEvent.KEYCODE_F2)
            )
        )
        for (keyCode in recordable) {
            target.startCapture(0L)
            assertEquals(CaptureOutcome.PENDING, target.onKeyDown(keyCode, keyCode + 100, 0, 10L))
            assertEquals(CaptureOutcome.ACCEPTED, target.onKeyUp(keyCode, 0, 50L))
            assertEquals(keyCode, target.binding.keyCode)
            assertEquals(keyCode + 100, target.binding.scanCode)
        }
    }

    @Test fun scanOnlyOemKeyIsRecordedButZeroIdentityIsRejected() {
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(0L)
        assertEquals(CaptureOutcome.REJECTED, m.onKeyDown(KeyEvent.KEYCODE_UNKNOWN, 0, 0, 10L))
        assertEquals(KeyRecorderNoticeKind.REJECTED_RESERVED, m.notice.kind)
        assertEquals(KeyRecorderPhase.CAPTURE, m.phase)

        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_UNKNOWN, 200, 0, 20L))
        assertEquals(KeyBinding(0, 200), m.live)
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_UNKNOWN, 0, 60L))
        assertEquals(KeyBinding(0, 200, 0, false), m.binding)
        assertFalse(m.binding.isLegacyCompatible)
    }

    @Test fun reservedControlKeysAreRejectedAndDoNotChangeTheDraft() {
        val reserved = listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_POWER
        )
        for (keyCode in reserved) {
            val m = model(slot = KeyRecorderSlot.CONFIRM)
            m.startCapture(0L)
            assertEquals("should reject $keyCode", CaptureOutcome.REJECTED, m.onKeyDown(keyCode, 0, 0, 10L))
            assertEquals(KeyRecorderPhase.CAPTURE, m.phase)
            assertEquals(KeyRecorderNoticeKind.REJECTED_RESERVED, m.notice.kind)
            assertTrue(m.draftOverrides.isEmpty())
            assertFalse(m.hasChanges)
            // A valid key still works after a rejection in the same capture session.
            assertEquals(CaptureOutcome.ACCEPTED, m.tap(KeyEvent.KEYCODE_MENU, 139, 0, 100L, 120L))
            assertEquals(KeyEvent.KEYCODE_MENU, m.binding.keyCode)
        }
    }

    @Test fun modifierOnlyPressesAreIgnoredAndCombosCaptureNormalizedMeta() {
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(0L)

        assertEquals(
            CaptureOutcome.MODIFIER_ONLY,
            m.onKeyDown(KeyEvent.KEYCODE_CTRL_LEFT, 0, KeyEvent.META_CTRL_LEFT_ON, 10L)
        )
        assertEquals(ctrl, m.liveModifiers)
        assertNull("modifier alone never becomes the live binding", m.live)
        assertTrue(m.draftOverrides.isEmpty())
        assertEquals(CaptureOutcome.IGNORED, m.onKeyUp(KeyEvent.KEYCODE_CTRL_LEFT, 0, 20L))
        assertEquals(0, m.liveModifiers)

        // Even if the platform reports metaState == 0 on the non-modifier event, the held
        // canonical modifier is OR-ed in from the modifier press.
        assertEquals(CaptureOutcome.MODIFIER_ONLY, m.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0, 30L))
        assertEquals(shift, m.liveModifiers)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_A, 30, 0, 40L))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_A, 30, shift, false), m.live)
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_A, 0, 80L))
        assertEquals(shift, m.binding.normalizedMeta)

        // Real Android metaState (side bits included) → canonical Ctrl + Shift.
        m.startCapture(100L)
        assertEquals(
            CaptureOutcome.MODIFIER_ONLY,
            m.onKeyDown(KeyEvent.KEYCODE_CTRL_LEFT, 0, KeyEvent.META_CTRL_LEFT_ON, 110L)
        )
        assertEquals(
            CaptureOutcome.PENDING,
            m.onKeyDown(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON, 120L)
        )
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_A, 0, 150L))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl or shift, false), m.binding)
        assertTrue(m.binding.matches(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_RIGHT_ON or KeyEvent.META_SHIFT_ON, false))
    }

    @Test fun longPressResolvesOnceOnHoldTimeoutOrLateRelease() {
        // Hold timer path.
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(1000L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_A, 30, 0, 1000L))
        assertEquals(CaptureOutcome.IGNORED, m.onHold(1500L))
        assertEquals(KeyRecorderPhase.CAPTURE, m.phase)
        assertEquals(CaptureOutcome.ACCEPTED, m.onHold(1600L))
        assertEquals(KeyRecorderPhase.EDIT, m.phase)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_A, 30, 0, true), m.binding)
        // Trailing release and further repeats are harmless and never double-commit.
        assertEquals(CaptureOutcome.IGNORED, m.onKeyUp(KeyEvent.KEYCODE_A, 0, 1700L))
        assertEquals(CaptureOutcome.IGNORED, m.onHold(2000L))

        // Late release without a timer tick still becomes a long press exactly at the threshold.
        m.startCapture(3000L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_B, 48, 0, 3000L))
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_B, 0, 3000L + KeyRecorderModel.LONG_PRESS_MS))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_B, 48, 0, true), m.binding)

        // Just below the threshold is a short press.
        m.startCapture(5000L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_C, 46, 0, 5000L))
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_C, 0, 5000L + KeyRecorderModel.LONG_PRESS_MS - 1))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_C, 46, 0, false), m.binding)
    }

    @Test fun longPressCombinationWithModifierKeepsBoth() {
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(0L)
        assertEquals(CaptureOutcome.MODIFIER_ONLY, m.onKeyDown(KeyEvent.KEYCODE_CTRL_LEFT, 0, ctrl, 10L))
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_MENU, 139, ctrl, 20L))
        assertEquals(CaptureOutcome.ACCEPTED, m.onHold(20L + KeyRecorderModel.LONG_PRESS_MS))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139, ctrl, true), m.binding)
    }

    @Test fun abortCaptureAndBackDiscardPendingWithoutChangingDraft() {
        val m = model(slot = KeyRecorderSlot.CONFIRM)
        m.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_MENU, 139, 0, 10L))
        m.abortCapture()
        assertEquals(KeyRecorderPhase.EDIT, m.phase)
        assertNull(m.live)
        assertFalse(m.hasChanges)
        assertEquals(KeyRecorderNoticeKind.CAPTURE_ABORTED, m.notice.kind)
        assertFalse("capture abort must not close the dialog", m.back())
        assertTrue(m.isClosed)
        assertFalse(m.saved)

        // Back inside capture stays open in edit phase.
        val m2 = model(slot = KeyRecorderSlot.CONFIRM)
        m2.startCapture(0L)
        assertTrue(m2.back())
        assertEquals(KeyRecorderPhase.EDIT, m2.phase)
        assertFalse(m2.isClosed)
        assertEquals(KeyRecorderNoticeKind.CAPTURE_ABORTED, m2.notice.kind)
        assertFalse(m2.back())
        assertTrue(m2.isClosed)
    }

    // ---------------------------------------------------------------- conflicts

    @Test fun otherSlotDefaultAndOverrideConflictsAreDetectedAndNotCommitted() {
        // STAR is the preset default of the soft-left slot → recording it for confirm conflicts.
        val m = model(slot = KeyRecorderSlot.CONFIRM, preset = DevicePreset.TOUCH_T9)
        m.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_STAR, 17, 0, 10L))
        assertEquals(CaptureOutcome.CONFLICT, m.onKeyUp(KeyEvent.KEYCODE_STAR, 0, 50L))
        assertEquals(KeyRecorderPhase.CAPTURE, m.phase)
        assertEquals(KeyRecorderNoticeKind.CONFLICT_OTHER_SLOT, m.notice.kind)
        assertEquals(KeyRecorderSlot.SOFT_LEFT, m.notice.otherSlot)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_STAR, 17, 0, false), m.live)
        assertFalse(m.hasChanges)
        assertFalse(m.isCustom)
        assertEquals(KeyRecorderNoticeKind.NONE, KeyRecorderNotice().kind)

        // Same capture session: pressing another key recovers without reopening the dialog.
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_MENU, 139, 0, 100L))
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_MENU, 0, 140L))
        assertEquals(KeyRecorderPhase.EDIT, m.phase)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139, 0, false), m.binding)

        // An explicit override on another slot also conflicts (legacy/recorded both feed overrides).
        val overrides = mapOf(
            KeyRecorderSlot.UP to KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl),
            KeyRecorderSlot.SOFT_LEFT to KeyBinding(KeyEvent.KEYCODE_MENU, 139)
        )
        val m2 = model(slot = KeyRecorderSlot.CONFIRM, overrides = overrides)
        assertEquals(KeyRecorderConflictKind.OTHER_SLOT, m2.conflictFor(KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl))?.kind)
        assertEquals(KeyRecorderSlot.UP, m2.conflictFor(KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl))?.otherSlot)
        assertNull("different modifier is a different combination", m2.conflictFor(KeyBinding(KeyEvent.KEYCODE_A, 30, 0)))
        assertNull("different long-press flavour does not conflict with a short binding",
            m2.conflictFor(KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl, longPress = true)))
        assertEquals(KeyRecorderSlot.SOFT_LEFT, m2.conflictFor(KeyBinding(KeyEvent.KEYCODE_MENU, 999))?.otherSlot)

        // End-to-end through capture: conflict then recover.
        m2.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, m2.onKeyDown(KeyEvent.KEYCODE_A, 30, ctrl, 10L))
        assertEquals(CaptureOutcome.CONFLICT, m2.onKeyUp(KeyEvent.KEYCODE_A, ctrl, 50L))
        assertEquals(KeyRecorderPhase.CAPTURE, m2.phase)
        assertTrue(m2.draftOverrides[KeyRecorderSlot.CONFIRM] == null)
        assertEquals(CaptureOutcome.ACCEPTED, m2.tap(KeyEvent.KEYCODE_ESCAPE, 1, 0, 100L, 140L))
        assertEquals(KeyEvent.KEYCODE_ESCAPE, m2.binding.keyCode)
    }

    @Test fun scanCodeCollisionsCountAsTheSamePhysicalKey() {
        val overrides = mapOf(KeyRecorderSlot.UP to KeyBinding(0, 200))
        val m = model(slot = KeyRecorderSlot.CONFIRM, overrides = overrides)
        assertEquals(KeyRecorderSlot.UP, m.conflictFor(KeyBinding(0, 200, 0, false))?.otherSlot)
        assertNull(m.conflictFor(KeyBinding(0, 201, 0, false)))
        // keyCode and scanCode identifying the same physical key collide too.
        val keyed = mapOf(KeyRecorderSlot.UP to KeyBinding(KeyEvent.KEYCODE_A, 30))
        assertEquals(KeyRecorderSlot.UP, model(slot = KeyRecorderSlot.CONFIRM, overrides = keyed)
            .conflictFor(KeyBinding(KeyEvent.KEYCODE_A, 99))?.otherSlot)
    }

    @Test fun recordingTheCurrentBindingIsANoOpRatherThanAConflict() {
        // Soft-left default is STAR; recording STAR again must not create a custom override.
        val m = model(slot = KeyRecorderSlot.SOFT_LEFT)
        m.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, m.onKeyDown(KeyEvent.KEYCODE_STAR, 17, 0, 10L))
        assertEquals(CaptureOutcome.ACCEPTED, m.onKeyUp(KeyEvent.KEYCODE_STAR, 0, 50L))
        assertEquals(KeyRecorderPhase.EDIT, m.phase)
        assertEquals(KeyRecorderNoticeKind.SAME_AS_CURRENT, m.notice.kind)
        assertFalse(m.isCustom)
        assertFalse(m.hasChanges)
        assertTrue(m.draftOverrides.isEmpty())
        assertEquals(KeyBinding(KeyEvent.KEYCODE_STAR), m.binding)

        // Same custom combination again → SAME_AS_CURRENT, draft stays exactly as before.
        val existing = mapOf(KeyRecorderSlot.CONFIRM to KeyBinding(KeyEvent.KEYCODE_MENU, 139, 0, true))
        val m2 = model(slot = KeyRecorderSlot.CONFIRM, overrides = existing)
        m2.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, m2.onKeyDown(KeyEvent.KEYCODE_MENU, 139, 0, 10L))
        assertEquals(CaptureOutcome.ACCEPTED, m2.onHold(10L + KeyRecorderModel.LONG_PRESS_MS))
        assertEquals(KeyRecorderNoticeKind.SAME_AS_CURRENT, m2.notice.kind)
        assertEquals(existing, m2.draftOverrides)
        assertFalse(m2.hasChanges)
    }

    @Test fun singleKeyNavConflictsOnlyForBareShortPressesOnTheActiveLayout() {
        val ijkl = model(slot = KeyRecorderSlot.CONFIRM, singleKeyNav = true)
        assertEquals(KeyRecorderConflictKind.SINGLE_KEY_NAV, ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_I))?.kind)
        assertEquals('I', ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_I))?.navLetter)
        assertEquals('L', ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_L))?.navLetter)
        assertNull("W is not an IJKL navigation key", ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_W)))
        assertNull("modifier combo is not consumed by single-key navigation", ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_I, metaState = ctrl)))
        assertNull("long press is not consumed by single-key navigation", ijkl.conflictFor(KeyBinding(KeyEvent.KEYCODE_I, longPress = true)))

        val wasd = model(slot = KeyRecorderSlot.CONFIRM, singleKeyNav = true, navLayout = DeviceInputConfig.LAYOUT_WASD)
        assertEquals('W', wasd.conflictFor(KeyBinding(KeyEvent.KEYCODE_W))?.navLetter)
        assertEquals('A', wasd.conflictFor(KeyBinding(KeyEvent.KEYCODE_A))?.navLetter)
        assertNull(wasd.conflictFor(KeyBinding(KeyEvent.KEYCODE_I)))

        val off = model(slot = KeyRecorderSlot.CONFIRM, singleKeyNav = false)
        assertNull(off.conflictFor(KeyBinding(KeyEvent.KEYCODE_I)))
        assertNull(off.conflictFor(KeyBinding(KeyEvent.KEYCODE_W)))

        // End-to-end: a bare I is a conflict; Ctrl+I is accepted.
        ijkl.startCapture(0L)
        assertEquals(CaptureOutcome.PENDING, ijkl.onKeyDown(KeyEvent.KEYCODE_I, 23, 0, 10L))
        assertEquals(CaptureOutcome.CONFLICT, ijkl.onKeyUp(KeyEvent.KEYCODE_I, 0, 50L))
        assertEquals(KeyRecorderPhase.CAPTURE, ijkl.phase)
        assertEquals(KeyRecorderNoticeKind.CONFLICT_SINGLE_KEY_NAV, ijkl.notice.kind)
        assertEquals('I', ijkl.notice.navLetter)
        assertFalse(ijkl.hasChanges)
        assertEquals(CaptureOutcome.ACCEPTED, ijkl.tap(KeyEvent.KEYCODE_I, 23, ctrl, 100L, 150L))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_I, 23, ctrl, false), ijkl.binding)
    }

    // ---------------------------------------------------------------- actions / lifecycle

    @Test fun actionListNavigationWrapsAndRunsEveryAction() {
        assertEquals(
            listOf(
                KeyRecorderAction.RECORD, KeyRecorderAction.CLEAR,
                KeyRecorderAction.RESET_PRESET, KeyRecorderAction.SAVE, KeyRecorderAction.CANCEL
            ),
            KeyRecorderModel.ACTIONS
        )
        val m = model(slot = KeyRecorderSlot.SOFT_LEFT)
        assertEquals(0, m.selectedIndex)
        m.moveSelection(-1)
        assertEquals(4, m.selectedIndex)
        m.moveSelection(1)
        assertEquals(0, m.selectedIndex)
        m.moveSelection(1)
        assertEquals(1, m.selectedIndex)
        assertTrue(m.selectAction(KeyRecorderAction.RECORD))
        assertEquals(0, m.selectedIndex)
        assertTrue(m.selectAction(KeyRecorderAction.SAVE))
        assertEquals(3, m.selectedIndex)
        assertTrue(m.selectAction(KeyRecorderAction.CANCEL))
        assertEquals(4, m.selectedIndex) // moving selection around never runs the action
        assertTrue(m.selectAction(KeyRecorderAction.RECORD))

        assertEquals(KeyRecorderAction.RECORD, m.activateSelected(500L))
        assertEquals(KeyRecorderPhase.CAPTURE, m.phase)
        assertTrue(m.actions.isEmpty())
        assertNull("actions are not runnable while capturing", m.activateSelected(600L))
        m.abortCapture()

        assertTrue(m.selectAction(KeyRecorderAction.CANCEL))
        assertEquals(KeyRecorderAction.CANCEL, m.activateSelected(700L))
        assertTrue(m.isClosed)
        assertFalse(m.saved)
        assertNull(m.activateSelected(800L))
    }

    @Test fun clearResetSaveAndCancelAreStagedAndOnlySaveClosesSaved() {
        val initial = mapOf(
            KeyRecorderSlot.SOFT_LEFT to KeyBinding(KeyEvent.KEYCODE_MENU, 139),
            KeyRecorderSlot.UP to KeyBinding(KeyEvent.KEYCODE_A, 30, shift)
        )
        val m = model(slot = KeyRecorderSlot.SOFT_LEFT, overrides = initial)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139), m.binding)
        assertTrue(m.isCustom)
        assertFalse(m.hasChanges)

        m.selectAction(KeyRecorderAction.CLEAR)
        assertEquals(KeyRecorderAction.CLEAR, m.activateSelected(100L))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_STAR), m.binding)
        assertFalse(m.isCustom)
        assertEquals(KeyRecorderNoticeKind.CLEARED_SLOT, m.notice.kind)
        assertTrue(m.hasChanges)
        assertTrue(m.draftOverrides.containsKey(KeyRecorderSlot.UP))
        assertEquals(KeyRecorderPhase.EDIT, m.phase)

        // Clearing again: nothing to clear.
        assertEquals(KeyRecorderAction.CLEAR, m.activateSelected(110L))
        assertEquals(KeyRecorderNoticeKind.NOTHING_TO_CLEAR, m.notice.kind)
        assertFalse(m.isCustom)

        // Reset preset clears every staged override, not just the edited slot.
        m.selectAction(KeyRecorderAction.RESET_PRESET)
        assertEquals(KeyRecorderAction.RESET_PRESET, m.activateSelected(120L))
        assertTrue(m.draftOverrides.isEmpty())
        assertEquals(KeyRecorderNoticeKind.RESET_PRESET, m.notice.kind)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_STAR), m.binding)

        m.selectAction(KeyRecorderAction.SAVE)
        assertEquals(KeyRecorderAction.SAVE, m.activateSelected(130L))
        assertEquals(KeyRecorderPhase.CLOSED, m.phase)
        assertTrue(m.saved)
        assertTrue(m.isClosed)

        // Cancel path never sets saved.
        val cancelled = model(slot = KeyRecorderSlot.CONFIRM)
        cancelled.startCapture(0L)
        assertEquals(CaptureOutcome.ACCEPTED, cancelled.tap(KeyEvent.KEYCODE_MENU, 139, 0, 10L, 40L))
        assertTrue(cancelled.hasChanges)
        cancelled.selectAction(KeyRecorderAction.CANCEL)
        assertEquals(KeyRecorderAction.CANCEL, cancelled.activateSelected(50L))
        assertTrue(cancelled.isClosed)
        assertFalse(cancelled.saved)
        // The draft is still inspectable for tests/tools but a closed model can no longer change.
        assertTrue(cancelled.draftOverrides.containsKey(KeyRecorderSlot.CONFIRM))
        assertFalse(cancelled.back())
    }

    @Test fun capturedDraftPersistsThroughTheStoreAndReopensAsCurrent() {
        val prefs = TouchpadTestPrefs()
        val m = KeyRecorderModel(
            slot = KeyRecorderSlot.CONFIRM,
            initialOverrides = KeyRecorderStore.readOverrides(prefs),
            preset = DevicePreset.TOUCH_T9
        )
        m.startCapture(0L)
        assertEquals(CaptureOutcome.MODIFIER_ONLY, m.onKeyDown(KeyEvent.KEYCODE_CTRL_LEFT, 0, ctrl, 10L))
        assertEquals(CaptureOutcome.ACCEPTED, m.tap(KeyEvent.KEYCODE_MENU, 139, ctrl, 20L, 80L))
        m.selectAction(KeyRecorderAction.SAVE)
        m.activateSelected(90L)
        KeyRecorderStore.saveOverrides(prefs, m.draftOverrides)

        val reopened = KeyRecorderModel(
            slot = KeyRecorderSlot.CONFIRM,
            initialOverrides = KeyRecorderStore.readOverrides(prefs),
            preset = DevicePreset.TOUCH_T9
        )
        assertEquals(KeyBinding(KeyEvent.KEYCODE_MENU, 139, ctrl, false), reopened.binding)
        assertTrue(reopened.isCustom)
        assertFalse(reopened.hasChanges)
        assertEquals(0, prefs.getInt(KeyRecorderSlot.CONFIRM.legacyPrefKey, 0))
    }

    // ---------------------------------------------------------------- dispatch helpers

    @Test fun dispatchHelpersResolveOverridesInSlotOrder() {
        val overrides = mapOf(
            KeyRecorderSlot.CONFIRM to KeyBinding(KeyEvent.KEYCODE_A, 30, ctrl),
            KeyRecorderSlot.UP to KeyBinding(0, 200),
            KeyRecorderSlot.SOFT_LEFT to KeyBinding(KeyEvent.KEYCODE_B, 48, 0, true)
        )
        assertEquals(
            KeyRecorderSlot.CONFIRM,
            KeyRecorderDispatch.resolveOverride(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_LEFT_ON, false, overrides)
        )
        assertNull(KeyRecorderDispatch.resolveOverride(KeyEvent.KEYCODE_A, 30, 0, false, overrides))
        assertNull(KeyRecorderDispatch.resolveOverride(KeyEvent.KEYCODE_A, 30, ctrl, true, overrides))
        assertEquals(KeyRecorderSlot.UP, KeyRecorderDispatch.resolveOverride(0, 200, 0, false, overrides))
        assertEquals(KeyRecorderSlot.SOFT_LEFT, KeyRecorderDispatch.resolveOverride(KeyEvent.KEYCODE_B, 48, 0, true, overrides))
        assertNull(KeyRecorderDispatch.resolveOverride(KeyEvent.KEYCODE_B, 48, 0, false, overrides))
        assertTrue(KeyRecorderDispatch.hasLongPressBinding(KeyEvent.KEYCODE_B, 48, 0, overrides))
        assertFalse(KeyRecorderDispatch.hasLongPressBinding(KeyEvent.KEYCODE_A, 30, ctrl, overrides))
        assertEquals(GarahoKey.OK, KeyRecorderDispatch.logicalKeyFor(KeyRecorderSlot.CONFIRM))
        assertEquals(GarahoKey.DPAD_RIGHT, KeyRecorderDispatch.logicalKeyFor(KeyRecorderSlot.RIGHT))
    }

    private companion object {
        const val KEYCODE_X = 52 // KeyEvent.KEYCODE_X (API constant, kept as a literal for a stable codec test)
    }
}
