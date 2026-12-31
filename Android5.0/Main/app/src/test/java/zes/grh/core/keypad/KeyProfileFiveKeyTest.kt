package zes.grh.core.keypad

import android.view.KeyEvent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Five-slot key learning + retired F1–F3 shortcut coverage for [KeyConfig].
 * Focus: keyCode+scanCode pairs, scan priority, conflict clearing, Back/Clear safety,
 * JSON round-trip with the explicit slot map, legacy f1Short JSON/prefs compatibility and
 * the protected KYOCERA F1–F4 → four-softkey mapping.
 */
class KeyProfileFiveKeyTest {

    private fun config(profile: OemProfile = OemProfile.KYOCERA, prefs: TestMemoryPrefs = TestMemoryPrefs()): KeyConfig =
        KeyConfig(prefs).apply { this.profile = profile }

    // ---- Protected hardware mapping ----------------------------------------------------

    @Test fun kyoceraQuadScansWinAgainstConflictingKeyCodes() {
        val cfg = config()
        val keys = listOf(GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP,
            GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM)
        for ((i, key) in keys.withIndex()) {
            assertEquals(key, cfg.resolveKey(KeyEvent.KEYCODE_F4, 59 + i))
            assertEquals(key, cfg.resolveDefaultKey(KeyEvent.KEYCODE_F1, 59 + i))
        }
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK, 62))
    }

    @Test fun kyoceraF1ToF4SoftkeyMappingAndF4StayProtected() {
        val cfg = config(OemProfile.KYOCERA)
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F2, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F3, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4, 62))
        // KEYCODE_F4 is the right-bottom softkey on KYOCERA — never SIDE_1 / UNKNOWN.
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_F4, 0))
        // Vendor key codes 131..134 still map to the four softkeys.
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(131, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(132, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(133, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(134, 62))
        // scanCode fallback when Android reports KEYCODE_UNKNOWN (0).
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 60))
        assertEquals(GarahoKey.SOFT_LEFT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 61))
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 62))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))
        assertEquals(GarahoKey.OK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 28))

        // Other profile health: F4 still resolves to the right-bottom softkey instead of SIDE_1.
        for (profile in listOf(OemProfile.SHARP, OemProfile.FUJITSU, OemProfile.GENERIC)) {
            val c = config(profile)
            assertEquals("$profile F4", GarahoKey.SOFT_RIGHT_BOTTOM, c.resolveKey(KeyEvent.KEYCODE_F4, 62))
            assertEquals("$profile F4 (scan 0)", GarahoKey.SOFT_RIGHT_BOTTOM, c.resolveKey(KeyEvent.KEYCODE_F4))
        }
    }

    @Test fun f1ToF3EnumsStillResolveAsPhysicalCustomKeysButExecuteNothing() {
        val cfg = config(OemProfile.KYOCERA)
        assertEquals(GarahoKey.F1, cfg.resolveKey(KeyEvent.KEYCODE_APP_SWITCH, 63))
        assertEquals(GarahoKey.F2, cfg.resolveKey(KeyEvent.KEYCODE_F11, 64))
        assertEquals(GarahoKey.F3, cfg.resolveKey(KeyEvent.KEYCODE_F12, 65))
        // Even when F1–F3 come from the profile (never a softkey), no standalone action remains.
        for (key in listOf(GarahoKey.F1, GarahoKey.F2, GarahoKey.F3)) {
            assertEquals("$key short", KeyAction.NONE, cfg.actionForKey(key, longPress = false))
            assertEquals("$key long", KeyAction.NONE, cfg.actionForKey(key, longPress = true))
        }
    }

    // ---- Learning semantics ------------------------------------------------------------

    @Test fun learnStoresBothKeyCodeAndScanCodeAndRelearnReplacesOldPair() {
        val cfg = config()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, KeyEvent.KEYCODE_F2, 60)
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.learnedKeyCodes[132])
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.learnedScanCodes[60])
        assertEquals(KeyBinding(132, 60), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(132, 60))
        // keyCode-only events (e.g. adb input keyevent) and scan-only OEM events both resolve.
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(132, 0))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 60))

        // Re-learning the same logical key replaces the whole old learned pair.
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, KeyEvent.KEYCODE_F1, 59)
        assertNull(cfg.learnedKeyCodes[132])
        assertNull(cfg.learnedScanCodes[60])
        assertEquals(KeyBinding(131, 59), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))

        // scanCode-only learning (OEM key reported with keyCode 0) is supported too.
        cfg.learn(GarahoKey.SOFT_RIGHT_TOP, 0, 61)
        assertEquals(KeyBinding(0, 61), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertFalse(cfg.learnedKeyCodes.containsValue(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(0, 61))
    }

    @Test fun learnedScanCodeTakesPriorityOverLearnedKeyCode() {
        val cfg = config()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 0, 60) // scan-only
        cfg.learn(GarahoKey.SOFT_RIGHT_TOP, 132, 0) // keyCode-only
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(132, 60)) // scan wins
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(132, 0))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(0, 60))
    }

    @Test fun learningOccupiedKeyClearsThePreviousSlotCompletely() {
        val cfg = config()
        // LT learns F2 first; RT's default owner warning is model-level, core mapping is learned now.
        assertTrue(cfg.learn(GarahoKey.SOFT_LEFT_TOP, KeyEvent.KEYCODE_F2, 60).isEmpty())
        val cleared = cfg.learn(GarahoKey.SOFT_RIGHT_TOP, KeyEvent.KEYCODE_F2, 60)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_TOP), cleared)
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertNull(cfg.learnedKeyCodes[132]?.takeIf { it == GarahoKey.SOFT_LEFT_TOP })
        assertFalse(cfg.learnedKeyCodes.containsKey(132) && cfg.learnedKeyCodes[132] == GarahoKey.SOFT_LEFT_TOP)
        assertEquals(KeyBinding(132, 60), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(132, 60))
        // LT falls back to its profile preset again.
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))

        // Conflict by keyCode alone also removes the old slot's scanCode entry.
        val byKeyCode = config()
        byKeyCode.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        val clearedByCode = byKeyCode.learn(GarahoKey.SOFT_RIGHT_TOP, 200, 0)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_TOP), clearedByCode)
        assertNull(byKeyCode.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertFalse(byKeyCode.learnedScanCodes.containsKey(201))
        assertEquals(KeyBinding(200, 0), byKeyCode.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))

        // Conflict by scanCode alone clears the old slot's keyCode entry.
        val byScan = config()
        byScan.learn(GarahoKey.SOFT_LEFT_BOTTOM, 210, 211)
        val clearedByScan = byScan.learn(GarahoKey.SOFT_RIGHT_BOTTOM, 0, 211)
        assertEquals(listOf(GarahoKey.SOFT_LEFT_BOTTOM), clearedByScan)
        assertNull(byScan.learnedBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
        assertFalse(byScan.learnedKeyCodes.containsKey(210))
        assertEquals(KeyBinding(0, 211), byScan.learnedBindingFor(GarahoKey.SOFT_RIGHT_BOTTOM))

        // Two different owners can be released in one learning action.
        val twoOwners = config()
        twoOwners.learn(GarahoKey.SOFT_LEFT_TOP, 300, 301)
        twoOwners.learn(GarahoKey.SOFT_RIGHT_TOP, 302, 303)
        val clearedBoth = twoOwners.learn(GarahoKey.SOFT_LEFT_BOTTOM, 300, 303)
        assertEquals(
            setOf(GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP),
            clearedBoth.toSet()
        )
        assertNull(twoOwners.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertNull(twoOwners.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(KeyBinding(300, 303), twoOwners.learnedBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
    }

    @Test fun clearLearnedAndResetLearnedBindingsRestoreProfilePresets() {
        val cfg = config()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        cfg.learn(GarahoKey.SOFT_RIGHT_TOP, 202, 203)
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_DEL, 0)

        cfg.clearLearned(GarahoKey.SOFT_LEFT_TOP)
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertFalse(cfg.learnedKeyCodes.containsKey(200))
        assertFalse(cfg.learnedScanCodes.containsKey(201))
        assertEquals(KeyBinding(202, 203), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(KeyBinding(67, 0), cfg.learnedBindingFor(GarahoKey.BACK))
        // Cleared slot uses the untouched KYOCERA preset again.
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))

        cfg.resetLearnedBindings()
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertNull(cfg.learnedBindingFor(GarahoKey.BACK))
        assertNull(cfg.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.UNKNOWN, cfg.resolveKey(KeyEvent.KEYCODE_DEL))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(KeyEvent.KEYCODE_F1, 59))
        assertEquals(OemProfile.KYOCERA, cfg.profile) // resetting learned pairs does not reset the profile choice
    }

    @Test fun backIsAlwaysSafeAndClearDefaultsToBackWhileDelNeedsLearning() {
        val cfg = config()
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK, 59))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_CLEAR)) // KEYCODE_CLEAR (28) default fallback
        // KEYCODE_DEL must stay UNKNOWN until it is explicitly learned (protects text editing).
        assertEquals(GarahoKey.UNKNOWN, cfg.resolveKey(KeyEvent.KEYCODE_DEL))
        assertEquals(GarahoKey.UNKNOWN, cfg.resolveKey(KeyEvent.KEYCODE_DEL, 0))

        // Hardware Back/Clear can never be redirected onto a softkey slot.
        assertTrue(cfg.learn(GarahoKey.SOFT_LEFT_TOP, KeyEvent.KEYCODE_BACK, 0).isEmpty())
        assertTrue(cfg.learn(GarahoKey.SOFT_LEFT_TOP, KeyEvent.KEYCODE_CLEAR, 0).isEmpty())
        assertTrue(cfg.learn(GarahoKey.SOFT_LEFT_TOP, 0, 355).isEmpty())
        assertNull(cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_CLEAR))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))

        // Learning the Clear slot with DEL makes DEL effective as BACK without touching the safe fallback.
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_DEL, 0)
        assertEquals(KeyBinding(67, 0), cfg.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_DEL))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))
        cfg.clearLearned(GarahoKey.BACK)
        assertEquals(GarahoKey.UNKNOWN, cfg.resolveKey(KeyEvent.KEYCODE_DEL))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))

        // Learning the Clear slot with KEYCODE_CLEAR/CLEAR scan records the pair and still resolves BACK.
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_CLEAR, 0)
        assertEquals(KeyBinding(28, 0), cfg.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_CLEAR))
    }

    // ---- Portable JSON ---------------------------------------------------------------

    @Test fun fiveSlotBindingsRoundTripWithSlotMapAndAllSettings() {
        val cfg = config()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        cfg.learn(GarahoKey.SOFT_RIGHT_TOP, 202, 203)
        cfg.learn(GarahoKey.SOFT_LEFT_BOTTOM, 204, 205)
        cfg.learn(GarahoKey.SOFT_RIGHT_BOTTOM, 206, 207)
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_DEL, 0)
        cfg.debounceMs = 55
        cfg.longPressMs = 600
        cfg.mailKeyAction = KeyAction.SEARCH
        cfg.setTwoLayerAction(2, 4, KeyAction.WEATHER)

        val exported = cfg.exportJson()
        val root = JSONObject(exported)
        assertTrue(root.getString("format").startsWith("35garaho-keymap"))
        // Legacy F1–F3 action fields are not exported anywhere.
        for (legacy in listOf(
            "f1Short", "f1Long", "f2Short", "f2Long", "f3Short", "f3Long", "showF1F3StripInDefault"
        )) {
            assertFalse("$legacy must not be exported", exported.contains(legacy))
        }

        // Explicit 5-slot view (LT/RT/LB/RB/C with C → BACK) and learned maps are both present.
        val slotMap = root.getJSONObject("slotMap")
        assertEquals("SOFT_LEFT_TOP", slotMap.getString("LT"))
        assertEquals("SOFT_RIGHT_TOP", slotMap.getString("RT"))
        assertEquals("SOFT_LEFT_BOTTOM", slotMap.getString("LB"))
        assertEquals("SOFT_RIGHT_BOTTOM", slotMap.getString("RB"))
        assertEquals("BACK", slotMap.getString("C"))
        val slots = root.getJSONObject("slots")
        assertEquals(5, slots.length())
        assertSlot(slots, "LT", "SOFT_LEFT_TOP", 200, 201)
        assertSlot(slots, "RT", "SOFT_RIGHT_TOP", 202, 203)
        assertSlot(slots, "LB", "SOFT_LEFT_BOTTOM", 204, 205)
        assertSlot(slots, "RB", "SOFT_RIGHT_BOTTOM", 206, 207)
        assertSlot(slots, "C", "BACK", 67, 0)
        assertEquals("SOFT_LEFT_TOP", root.getJSONObject("learnedKeyCodes").getString("200"))
        assertEquals("SOFT_LEFT_TOP", root.getJSONObject("learnedScanCodes").getString("201"))
        assertEquals("BACK", root.getJSONObject("learnedKeyCodes").getString("67"))

        val cfg2 = KeyConfig(TestMemoryPrefs()).apply { profile = OemProfile.GENERIC }
        assertTrue(cfg2.importJson(exported))
        assertEquals(OemProfile.KYOCERA, cfg2.profile)
        assertEquals(KeyBinding(200, 201), cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(202, 203), cfg2.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(KeyBinding(204, 205), cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
        assertEquals(KeyBinding(206, 207), cfg2.learnedBindingFor(GarahoKey.SOFT_RIGHT_BOTTOM))
        assertEquals(KeyBinding(67, 0), cfg2.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg2.resolveKey(200, 201))
        assertEquals(GarahoKey.BACK, cfg2.resolveKey(KeyEvent.KEYCODE_DEL))
        // F4 mapping survives the import untouched.
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg2.resolveKey(KeyEvent.KEYCODE_F4, 62))
        assertEquals(55, cfg2.debounceMs)
        assertEquals(600, cfg2.longPressMs)
        assertEquals(KeyAction.SEARCH, cfg2.mailKeyAction)
        assertEquals(KeyAction.WEATHER, cfg2.twoLayerAction(2, 4))
    }

    @Test fun exportListsAllFiveSlotsEvenWhenNothingIsLearned() {
        val root = JSONObject(config().exportJson())
        val slots = root.getJSONObject("slots")
        assertEquals(5, slots.length())
        for (code in listOf("LT", "RT", "LB", "RB", "C")) {
            val entry = slots.getJSONObject(code)
            assertTrue(entry.has("logical"))
            assertEquals(0, entry.getInt("keyCode"))
            assertEquals(0, entry.getInt("scanCode"))
        }
        assertEquals(0, root.getJSONObject("learnedKeyCodes").length())
        assertEquals(0, root.getJSONObject("learnedScanCodes").length())
    }

    @Test fun importFallsBackToSlotViewWhenLearnedMapsAreAbsent() {
        val cfg = config()
        cfg.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        cfg.learn(GarahoKey.BACK, KeyEvent.KEYCODE_DEL, 0)
        val root = JSONObject(cfg.exportJson())
        root.remove("learnedKeyCodes")
        root.remove("learnedScanCodes")
        val cfg2 = KeyConfig(TestMemoryPrefs())
        assertTrue(cfg2.importJson(root.toString()))
        assertEquals(KeyBinding(200, 201), cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(67, 0), cfg2.learnedBindingFor(GarahoKey.BACK))
        assertEquals(GarahoKey.BACK, cfg2.resolveKey(KeyEvent.KEYCODE_DEL))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg2.resolveKey(200, 201))
    }

    @Test fun legacyF1ShortJsonAndPrefsAreSafelyIgnored() {
        val legacyPrefs = TestMemoryPrefs().apply {
            map["key.profile"] = "kyocera"
            map["key.f1.short"] = KeyAction.CONTROL_CENTER
            map["key.f1.long"] = KeyAction.OPEN_SETTINGS
            map["key.f2.short"] = KeyAction.MUSIC_CONTROL
            map["key.f2.long"] = KeyAction.NOTIFICATIONS
            map["key.f3.short"] = KeyAction.CAMERA
            map["key.f3.long"] = KeyAction.DESKTOP_EDIT
            map["key.f1f3Strip"] = true
            map["key.learned.kc"] = "{\"200\":\"SOFT_LEFT_TOP\"}"
            map["key.learned.sc"] = "{\"201\":\"SOFT_LEFT_TOP\"}"
        }
        val cfg = KeyConfig(legacyPrefs) // must not throw on old prefs
        assertEquals(OemProfile.KYOCERA, cfg.profile)
        assertEquals(KeyBinding(200, 201), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyAction.NONE, cfg.actionForKey(GarahoKey.F1, longPress = false))
        assertEquals(KeyAction.NONE, cfg.actionForKey(GarahoKey.F1, longPress = true))
        assertEquals(KeyAction.NONE, cfg.actionForKey(GarahoKey.F2, longPress = false))
        assertEquals(KeyAction.NONE, cfg.actionForKey(GarahoKey.F3, longPress = true))
        // Next save purges the retired F1–F3 prefs; the legacy values are never consulted.
        cfg.save()
        for (legacy in listOf(
            "key.f1.short", "key.f1.long", "key.f2.short", "key.f2.long",
            "key.f3.short", "key.f3.long", "key.f1f3Strip"
        )) {
            assertFalse("$legacy should be purged on save", legacyPrefs.map.containsKey(legacy))
        }

        val oldJson = """
            {
              "format": "35garaho-keymap-v1",
              "profile": "kyocera",
              "learnedKeyCodes": {"200": "SOFT_LEFT_TOP"},
              "learnedScanCodes": {"201": "SOFT_LEFT_TOP"},
              "f1Short": "action:music",
              "f1Long": "action:settings",
              "f2Short": "action:camera",
              "f2Long": "action:edit",
              "f3Short": "action:weather",
              "f3Long": "action:mail",
              "showF1F3StripInDefault": true,
              "debounceMs": 50
            }
        """.trimIndent()
        val cfg2 = KeyConfig(TestMemoryPrefs())
        assertTrue(cfg2.importJson(oldJson))
        assertEquals(KeyBinding(200, 201), cfg2.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(50, cfg2.debounceMs)
        for (key in listOf(GarahoKey.F1, GarahoKey.F2, GarahoKey.F3)) {
            assertEquals(KeyAction.NONE, cfg2.actionForKey(key, longPress = false))
            assertEquals(KeyAction.NONE, cfg2.actionForKey(key, longPress = true))
        }
        assertEquals(GarahoKey.SOFT_RIGHT_BOTTOM, cfg2.resolveKey(KeyEvent.KEYCODE_F4, 62))
        val reExport = cfg2.exportJson()
        for (legacy in listOf("f1Short", "f2Short", "f3Short", "showF1F3StripInDefault")) {
            assertFalse("$legacy must not reappear after import", reExport.contains(legacy))
        }
    }

    @Test fun malformedPrefsAndNonKeymapJsonFailSafely() {
        val badPrefs = TestMemoryPrefs().apply {
            map["key.learned.kc"] = "not-json"
            map["key.learned.sc"] = "{broken"
        }
        val cfg = KeyConfig(badPrefs)
        assertTrue(cfg.learnedKeyCodes.isEmpty())
        assertTrue(cfg.learnedScanCodes.isEmpty())

        val target = config()
        target.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        assertFalse(target.importJson("not json"))
        assertFalse(target.importJson("{\"format\":\"something-else\"}"))
        assertEquals(KeyBinding(200, 201), target.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
    }

    @Test fun importSanitizesDuplicateOwnersAndReservedBackRedirects() {
        val raw = JSONObject().apply {
            put("format", "35garaho-keymap-v1")
            put("profile", "kyocera")
            put("learnedKeyCodes", JSONObject().apply {
                put("131", "SOFT_LEFT_TOP")
                put("200", "SOFT_LEFT_TOP") // duplicate owner for LT
                put("201", "SOFT_RIGHT_TOP")
                put("4", "SOFT_LEFT_TOP") // hardware Back must never be redirected
            })
            put("learnedScanCodes", JSONObject().apply {
                put("59", "SOFT_LEFT_TOP")
                put("60", "SOFT_RIGHT_TOP")
                put("61", "SOFT_RIGHT_TOP") // duplicate owner for RT
                put("355", "SOFT_RIGHT_TOP") // hardware Clear must never be redirected
            })
            put("f1Short", "action:music")
        }.toString()
        val cfg = KeyConfig(TestMemoryPrefs())
        assertTrue(cfg.importJson(raw))
        // Per-map duplicates are collapsed (lowest code wins) so each logical key owns one pair.
        assertEquals(KeyBinding(131, 59), cfg.learnedBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(201, 60), cfg.learnedBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertFalse(cfg.learnedKeyCodes.containsKey(200))
        assertFalse(cfg.learnedScanCodes.containsKey(61))
        assertFalse(cfg.learnedKeyCodes.containsKey(KeyEvent.KEYCODE_BACK))
        assertFalse(cfg.learnedScanCodes.containsKey(355))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_BACK))
        assertEquals(GarahoKey.BACK, cfg.resolveKey(KeyEvent.KEYCODE_UNKNOWN, 355))
        assertEquals(GarahoKey.SOFT_LEFT_TOP, cfg.resolveKey(131, 59))
        assertEquals(GarahoKey.SOFT_RIGHT_TOP, cfg.resolveKey(201, 60))
        // No logical key is owned twice in either learned map.
        assertEquals(cfg.learnedKeyCodes.size, cfg.learnedKeyCodes.values.toSet().size)
        assertEquals(cfg.learnedScanCodes.size, cfg.learnedScanCodes.values.toSet().size)
    }

    @Test fun defaultBindingForShowsProfilePresetForDisplay() {
        val kyocera = config(OemProfile.KYOCERA)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), kyocera.defaultBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F2, 60), kyocera.defaultBindingFor(GarahoKey.SOFT_RIGHT_TOP))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F3, 61), kyocera.defaultBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F4, 62), kyocera.defaultBindingFor(GarahoKey.SOFT_RIGHT_BOTTOM))
        assertEquals(KeyBinding(KeyEvent.KEYCODE_BACK, 355), kyocera.defaultBindingFor(GarahoKey.BACK))
        // Learned overrides do not change the preset display helper.
        kyocera.learn(GarahoKey.SOFT_LEFT_TOP, 200, 201)
        assertEquals(KeyBinding(KeyEvent.KEYCODE_F1, 59), kyocera.defaultBindingFor(GarahoKey.SOFT_LEFT_TOP))
        // Generic has no direct left-top keyCode; the Linux scan fallback is shown instead.
        val generic = config(OemProfile.GENERIC)
        assertEquals(KeyBinding(0, 59), generic.defaultBindingFor(GarahoKey.SOFT_LEFT_TOP))
        assertNotNull(generic.defaultBindingFor(GarahoKey.SOFT_LEFT_BOTTOM))
    }

    private fun assertSlot(slots: JSONObject, code: String, logical: String, keyCode: Int, scanCode: Int) {
        val e = slots.getJSONObject(code)
        assertEquals(logical, e.getString("logical"))
        assertEquals(keyCode, e.getInt("keyCode"))
        assertEquals(scanCode, e.getInt("scanCode"))
    }
}
