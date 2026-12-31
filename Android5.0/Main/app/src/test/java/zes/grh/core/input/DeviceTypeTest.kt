package zes.grh.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.keypad.TestMemoryPrefs
import zes.grh.garaho.HomeGesturePolicy

/**
 * Pure-JVM contract for the six-value [DeviceType] classification:
 *  - exactly six DeviceTypes, legacy 8-id → 6-id migration, preset inference;
 *  - capability/feature matrix + capability-driven visibility (touch / touchpad);
 *  - auto-apply matrix for every non-CUSTOM type (`DeviceTypePolicy.autoConfig/apply`);
 *  - CUSTOM = SHOW_ALL and writes ONLY the category (non-destructive);
 *  - Settings row/section mapping API ([DeviceTypePolicy.isSettingsRowVisible] etc.).
 */
class DeviceTypeTest {

    private val ids = listOf(
        "garaho_flip", "keypad_t9_soft", "keypad_t9_no_soft",
        "qwerty_dpad", "qwerty_no_dpad", "custom"
    )

    private fun type(id: String) = DeviceType.fromId(id)!!
    private val touch = DeviceCapabilities(touchscreen = true)
    private val touchpad = DeviceCapabilities(touchpad = true)

    // ------------------------------------------------------------ inventory

    @Test fun exactlySixDeviceTypesInPickerOrder() {
        assertEquals(ids, DeviceType.values().map { it.id })
        assertEquals(6, DeviceType.values().size)
        assertEquals(6, DeviceType.values().map { it.labelKey }.toSet().size)
        assertEquals(PhoneCategoryLegacy.values().size, 8)
        assertEquals(5, DeviceType.HARDWARE.size)
        assertFalse(DeviceType.CUSTOM in DeviceType.HARDWARE)
        assertEquals(DeviceType.CUSTOM, DeviceType.values().last())
        assertEquals(DeviceType.GARAHO_FLIP, DeviceType.DEFAULT)
        for (t in DeviceType.values()) assertTrue("${t.name} label", t.labelKey.startsWith("device_type_"))
        assertTrue(DeviceType.GARAHO_FLIP.isGaraho)
        assertFalse(DeviceType.KEYPAD_T9_NO_SOFT.isGaraho)
        assertTrue(DeviceType.CUSTOM.isCustom)
        assertFalse(DeviceType.QWERTY_NO_DPAD.isCustom)
    }

    /** Documents the eight retired wire ids that [DeviceType.fromId] must keep understanding. */
    private enum class PhoneCategoryLegacy(val id: String) {
        GARAHO_FLIP("garaho_flip"), TOUCH_T9("touch_t9"), KEYPAD_T9_NO_SOFT("keypad_t9_no_soft"),
        KEYPAD_T9_SOFT("keypad_t9_soft"), QWERTY_DPAD("qwerty_dpad"),
        QWERTY_TOUCHPAD("qwerty_touchpad"), QWERTY_PLAIN("qwerty_plain"), CUSTOM("custom")
    }

    @Test fun legacyEightIdsMergeIntoTheSixTypes() {
        // Canonical ids stay intact.
        for (id in ids) assertEquals(id, DeviceType.fromId(id)!!.id)

        // Retired ids map onto the merged families.
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceType.fromId("touch_t9"))
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceType.fromId("qwerty_touchpad"))
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceType.fromId("qwerty_plain"))
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceType.fromId("keypad_t9_no_soft"))
        assertEquals(DeviceType.KEYPAD_T9_SOFT, DeviceType.fromId("keypad_t9_soft"))
        assertEquals(DeviceType.GARAHO_FLIP, DeviceType.fromId("garaho_flip"))
        assertEquals(DeviceType.QWERTY_DPAD, DeviceType.fromId("qwerty_dpad"))
        assertEquals(DeviceType.CUSTOM, DeviceType.fromId("custom"))

        assertTrue(DeviceType.isLegacyId("touch_t9"))
        assertTrue(DeviceType.isLegacyId("qwerty_touchpad"))
        assertTrue(DeviceType.isLegacyId("qwerty_plain"))
        assertFalse(DeviceType.isLegacyId("qwerty_no_dpad"))
        assertFalse(DeviceType.isLegacyId("garaho_flip"))
        assertNull(DeviceType.fromId("nope"))
        assertNull(DeviceType.fromId(null))
        assertNull(DeviceType.fromId(""))

        // Every retired id maps to a valid 6-type family.
        for (old in PhoneCategoryLegacy.values()) assertNotNull("legacy ${old.id}", DeviceType.fromId(old.id))
    }

    @Test fun capabilityFlagsDescribeEachFamily() {
        fun flags(t: DeviceType) = listOf(
            t.hasSoftkeys, t.hasTouch, t.hasQwerty, t.hasDpad, t.hasTouchpad, t.hasGarahoOem
        )
        //                  soft    touch  qwerty  dpad   touchpad g.om
        assertEquals(listOf(true,  false, false,  true,  false, true),  flags(DeviceType.GARAHO_FLIP))
        assertEquals(listOf(true,  true,  false,  true,  false, false), flags(DeviceType.KEYPAD_T9_SOFT))
        assertEquals(listOf(false, true,  false,  true,  false, false), flags(DeviceType.KEYPAD_T9_NO_SOFT))
        assertEquals(listOf(false, true,  true,   true,  true,  false), flags(DeviceType.QWERTY_DPAD))
        assertEquals(listOf(false, true,  true,   false, true,  false), flags(DeviceType.QWERTY_NO_DPAD))
        assertEquals(listOf(true,  true,  true,   true,  true,  true),  flags(DeviceType.CUSTOM))
    }

    @Test fun presetMappingCoversAllSixPresetsAndNeverChangesDevicePresetEnum() {
        assertEquals(6, DevicePreset.values().size)
        assertEquals(DeviceType.GARAHO_FLIP, DeviceType.fromPreset(DevicePreset.GARAHO_FLIP))
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceType.fromPreset(DevicePreset.TOUCH_T9))
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceType.fromPreset(DevicePreset.KEYPAD_T9))
        assertEquals(DeviceType.QWERTY_DPAD, DeviceType.fromPreset(DevicePreset.QWERTY_DPAD))
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceType.fromPreset(DevicePreset.QWERTY_TOUCHPAD))
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceType.fromPreset(DevicePreset.QWERTY_PLAIN))
        // Every existing preset maps to one of the five hardware families.
        for (p in DevicePreset.values()) {
            val t = DeviceType.fromPreset(p)
            assertTrue("$p → $t", t in DeviceType.HARDWARE)
        }
    }

    @Test fun runtimeCapabilityHintsComeFromPresetOrDetection() {
        assertEquals(touch, DeviceCapabilities.fromPreset(DevicePreset.TOUCH_T9))
        assertEquals(touchpad, DeviceCapabilities.fromPreset(DevicePreset.QWERTY_TOUCHPAD))
        assertEquals("QWERTY_DPAD family includes a touchpad", touchpad, DeviceCapabilities.fromPreset(DevicePreset.QWERTY_DPAD))
        assertEquals(DeviceCapabilities.NONE, DeviceCapabilities.fromPreset(DevicePreset.GARAHO_FLIP))
        assertEquals(DeviceCapabilities.NONE, DeviceCapabilities.fromPreset(DevicePreset.KEYPAD_T9))
        assertEquals(DeviceCapabilities.NONE, DeviceCapabilities.fromPreset(DevicePreset.QWERTY_PLAIN))

        val p = TestMemoryPrefs()
        p.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_TOUCHPAD.id).apply()
        assertEquals(touchpad, DeviceCapabilities.fromPrefs(p))
    }

    // ------------------------------------------------------------ persistence / migration

    @Test fun readInfersFromPresetWithoutWritingAndMigratePersists() {
        for (preset in DevicePreset.values()) {
            val p = TestMemoryPrefs()
            p.edit().putString(DeviceInputConfig.KEY_PRESET, preset.id).apply()
            val before = HashMap(p.map)
            assertEquals(DeviceType.fromPreset(preset), DeviceTypePolicy.read(p))
            assertEquals("read must not mutate prefs", before, p.map)
            assertFalse(p.contains(DeviceTypePolicy.KEY_CATEGORY))
        }
        assertEquals(DeviceType.GARAHO_FLIP, DeviceTypePolicy.read(TestMemoryPrefs()))

        val p = TestMemoryPrefs()
        p.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.TOUCH_T9.id).apply()
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceTypePolicy.migrate(p))
        assertEquals("keypad_t9_no_soft", p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        assertEquals("preset unchanged", DevicePreset.TOUCH_T9, DeviceInputConfig(p).preset)

        val q = TestMemoryPrefs()
        q.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_TOUCHPAD.id).apply()
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceTypePolicy.migrate(q))
        assertEquals("qwerty_no_dpad", q.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        assertEquals("preset unchanged", DevicePreset.QWERTY_TOUCHPAD, DeviceInputConfig(q).preset)
    }

    @Test fun migrateRewritesLegacyIdsToCanonicalSixIds() {
        for ((oldId, expected) in listOf(
            "touch_t9" to DeviceType.KEYPAD_T9_NO_SOFT,
            "qwerty_touchpad" to DeviceType.QWERTY_NO_DPAD,
            "qwerty_plain" to DeviceType.QWERTY_NO_DPAD
        )) {
            val p = TestMemoryPrefs()
            p.edit()
                .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.KEYPAD_T9.id)
                .putString(DeviceTypePolicy.KEY_CATEGORY, oldId)
                .apply()
            assertEquals(expected, DeviceTypePolicy.read(p))
            assertEquals(expected, DeviceTypePolicy.migrate(p))
            assertEquals("$oldId → canonical", expected.id, p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
            assertTrue("legacy id is rewritten", !DeviceType.isLegacyId(p.getString(DeviceTypePolicy.KEY_CATEGORY, null)))
            assertEquals("preset remains untouched", DevicePreset.KEYPAD_T9, DeviceInputConfig(p).preset)
        }
    }

    @Test fun explicitStoredTypeWinsAndInvalidValuesAreReplacedByInference() {
        // KEYPAD_T9_SOFT and KEYPAD_T9_NO_SOFT share DevicePreset.KEYPAD_T9: the stored type
        // must disambiguate and survive read/migrate.
        val p = TestMemoryPrefs()
        p.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.KEYPAD_T9.id)
            .putString(DeviceTypePolicy.KEY_CATEGORY, DeviceType.KEYPAD_T9_SOFT.id)
            .apply()
        assertEquals(DeviceType.KEYPAD_T9_SOFT, DeviceTypePolicy.read(p))
        assertEquals(DeviceType.KEYPAD_T9_SOFT, DeviceTypePolicy.migrate(p))

        val custom = TestMemoryPrefs()
        custom.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_DPAD.id)
            .putString(DeviceTypePolicy.KEY_CATEGORY, DeviceType.CUSTOM.id)
            .apply()
        assertEquals(DeviceType.CUSTOM, DeviceTypePolicy.migrate(custom))
        assertEquals("custom", custom.getString(DeviceTypePolicy.KEY_CATEGORY, null))

        val bogus = TestMemoryPrefs()
        bogus.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.TOUCH_T9.id)
            .putString(DeviceTypePolicy.KEY_CATEGORY, "bogus")
            .apply()
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceTypePolicy.read(bogus))
        assertEquals(DeviceType.KEYPAD_T9_NO_SOFT, DeviceTypePolicy.migrate(bogus))
        assertEquals("keypad_t9_no_soft", bogus.getString(DeviceTypePolicy.KEY_CATEGORY, null))
    }

    // ------------------------------------------------------------ feature / visibility matrix

    @Test fun featureVisibilityMatrixMatchesTaxonomy() {
        val all = DeviceFeature.values().toSet()
        fun visible(t: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE) =
            DeviceTypePolicy.visibleFeatures(t, caps)

        assertEquals(
            setOf(
                DeviceFeature.DEVICE_TYPE, DeviceFeature.SOFTKEYS, DeviceFeature.GARAHO_OEM,
                DeviceFeature.KEY_LEARNING, DeviceFeature.KEY_TESTER
            ),
            visible(DeviceType.GARAHO_FLIP)
        )
        // GARAHO hides touch gestures/touch bar/QWERTY/touchpad/single-key/non-Garaho remap.
        for (f in listOf(
            DeviceFeature.TOUCH_GESTURES, DeviceFeature.TOUCH_BAR, DeviceFeature.QWERTY_SHORTCUTS,
            DeviceFeature.TYPE_TO_SEARCH, DeviceFeature.HORIZONTAL_SCROLL, DeviceFeature.TOUCHPAD,
            DeviceFeature.SINGLE_KEY_NAV, DeviceFeature.DEVICE_REMAP, DeviceFeature.T9_STAR_HASH,
            DeviceFeature.KEYBOARD_NAV, DeviceFeature.LONG_PRESS_ENTER, DeviceFeature.LEGACY_PRESET
        )) assertFalse("GARAHO hides $f", DeviceTypePolicy.isFeatureVisible(DeviceType.GARAHO_FLIP, f))

        // KEYPAD_T9_SOFT: softkey + touch related only.
        val t9Soft = visible(DeviceType.KEYPAD_T9_SOFT)
        for (f in listOf(
            DeviceFeature.SOFTKEYS, DeviceFeature.KEY_LEARNING, DeviceFeature.TOUCH_BAR,
            DeviceFeature.DEVICE_REMAP, DeviceFeature.T9_STAR_HASH, DeviceFeature.KEYBOARD_NAV,
            DeviceFeature.LONG_PRESS_ENTER, DeviceFeature.KEY_TESTER
        )) assertTrue("T9_SOFT shows $f", f in t9Soft)
        for (f in listOf(
            DeviceFeature.QWERTY_SHORTCUTS, DeviceFeature.TYPE_TO_SEARCH,
            DeviceFeature.HORIZONTAL_SCROLL, DeviceFeature.TOUCHPAD, DeviceFeature.SINGLE_KEY_NAV,
            DeviceFeature.GARAHO_OEM
        )) assertFalse("T9_SOFT hides $f", f in t9Soft)
        assertFalse("no touchscreen → no touch gestures", DeviceFeature.TOUCH_GESTURES in t9Soft)
        assertTrue("touchscreen → touch gestures", DeviceFeature.TOUCH_GESTURES in visible(DeviceType.KEYPAD_T9_SOFT, touch))

        // KEYPAD_T9_NO_SOFT: remap / bottom bar / (touch-gated) gestures, no softkeys.
        val t9NoSoft = visible(DeviceType.KEYPAD_T9_NO_SOFT)
        for (f in listOf(
            DeviceFeature.DEVICE_REMAP, DeviceFeature.TOUCH_BAR, DeviceFeature.T9_STAR_HASH,
            DeviceFeature.KEYBOARD_NAV, DeviceFeature.LONG_PRESS_ENTER, DeviceFeature.KEY_TESTER
        )) assertTrue("T9_NO_SOFT shows $f", f in t9NoSoft)
        assertFalse(DeviceFeature.SOFTKEYS in t9NoSoft)
        assertFalse(DeviceFeature.KEY_LEARNING in t9NoSoft)
        assertFalse(DeviceFeature.GARAHO_OEM in t9NoSoft)
        assertFalse(DeviceFeature.TOUCH_GESTURES in t9NoSoft)
        assertTrue(DeviceFeature.TOUCH_GESTURES in visible(DeviceType.KEYPAD_T9_NO_SOFT, touch))

        // QWERTY_DPAD: keeps touchpad/horizontal/QWERTY/remap/touch; hides OEM, T9 * / #, single-key.
        val dpad = visible(DeviceType.QWERTY_DPAD)
        for (f in listOf(
            DeviceFeature.QWERTY_SHORTCUTS, DeviceFeature.TYPE_TO_SEARCH,
            DeviceFeature.HORIZONTAL_SCROLL, DeviceFeature.TOUCHPAD, DeviceFeature.DEVICE_REMAP,
            DeviceFeature.TOUCH_BAR, DeviceFeature.TOUCH_GESTURES, DeviceFeature.KEYBOARD_NAV,
            DeviceFeature.LONG_PRESS_ENTER, DeviceFeature.KEY_TESTER
        )) assertTrue("QWERTY_DPAD shows $f", f in dpad)
        for (f in listOf(
            DeviceFeature.GARAHO_OEM, DeviceFeature.T9_STAR_HASH, DeviceFeature.SINGLE_KEY_NAV,
            DeviceFeature.SOFTKEYS, DeviceFeature.KEY_LEARNING, DeviceFeature.LEGACY_PRESET
        )) assertFalse("QWERTY_DPAD hides $f", f in dpad)

        // QWERTY_NO_DPAD = QWERTY_DPAD + single-key navigation.
        val noDpad = visible(DeviceType.QWERTY_NO_DPAD)
        assertTrue(DeviceFeature.SINGLE_KEY_NAV in noDpad)
        assertTrue(DeviceFeature.TOUCHPAD in noDpad)
        assertFalse(DeviceFeature.GARAHO_OEM in noDpad)
        assertFalse(DeviceFeature.T9_STAR_HASH in noDpad)
        assertFalse(DeviceFeature.SOFTKEYS in noDpad)

        // CUSTOM = SHOW_ALL.
        assertEquals(all, visible(DeviceType.CUSTOM))
        for (f in DeviceFeature.values()) assertTrue(DeviceTypePolicy.isFeatureVisible(DeviceType.CUSTOM, f))
    }

    @Test fun wizardVisibilityFollowsTheFeatureMatrixAndTouchCapability() {
        fun v(t: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE) =
            DeviceTypePolicy.visibility(t, caps).let {
                listOf(
                    it.softkeyRows, it.qwertyRows, it.singleKeyNavRow, it.touchpadRow,
                    it.touchGestureRow, it.touchBarRow, it.legacyPresetRow, it.keyTesterRow, it.continueRow
                )
            }
        //                   softkey qwerty single touchpad gesture touchbar legacy tester cont
        assertEquals(listOf(true,  false, false, false, false, false, false, true, true), v(DeviceType.GARAHO_FLIP))
        assertEquals(listOf(true,  false, false, false, false, true,  false, true, true), v(DeviceType.KEYPAD_T9_SOFT))
        assertEquals(listOf(true,  false, false, false, true,  true,  false, true, true), v(DeviceType.KEYPAD_T9_SOFT, touch))
        assertEquals(listOf(false, false, false, false, false, true,  false, true, true), v(DeviceType.KEYPAD_T9_NO_SOFT))
        assertEquals(listOf(false, false, false, false, true,  true,  false, true, true), v(DeviceType.KEYPAD_T9_NO_SOFT, touch))
        assertEquals(listOf(false, true,  false, true,  true,  true,  false, true, true), v(DeviceType.QWERTY_DPAD))
        assertEquals(listOf(false, true,  true,  true,  true,  true,  false, true, true), v(DeviceType.QWERTY_NO_DPAD))
        assertEquals(listOf(true,  true,  true,  true,  true,  true,  true,  true, true), v(DeviceType.CUSTOM))
    }

    // ------------------------------------------------------------ auto-apply matrix

    @Test fun autoConfigMatrixForEveryNonCustomType() {
        assertNull(DeviceTypePolicy.autoConfig(DeviceType.CUSTOM))
        assertEquals(9, DeviceTypePolicy.AUTO_APPLIED_KEYS.size)
        assertEquals(10, DeviceTypePolicy.ALL_KEYS.size)
        assertEquals(
            DeviceTypePolicy.ALL_KEYS.toSet(),
            (DeviceTypePolicy.AUTO_APPLIED_KEYS + DeviceTypePolicy.KEY_CATEGORY).toSet()
        )
        assertEquals("device.phoneCategory", DeviceTypePolicy.KEY_CATEGORY)

        val g = DeviceTypePolicy.autoConfig(DeviceType.GARAHO_FLIP)!!
        assertEquals(DevicePreset.GARAHO_FLIP, g.preset)
        assertFalse(g.singleKeyNav); assertEquals(DeviceInputConfig.LAYOUT_IJKL, g.navLayout)
        assertFalse(g.longPressOkMenu); assertFalse(g.drawerTypeSearch); assertFalse(g.qwertyLongPress)
        assertFalse(g.touchpadEnabled); assertFalse(g.touchGestures); assertEquals(SoftkeyMode.QUAD, g.softkeyMode)

        val soft = DeviceTypePolicy.autoConfig(DeviceType.KEYPAD_T9_SOFT, touch)!!
        assertEquals(DevicePreset.KEYPAD_T9, soft.preset); assertTrue(soft.touchGestures)
        assertEquals(SoftkeyMode.DUAL, soft.softkeyMode); assertTrue(soft.longPressOkMenu)
        assertFalse(soft.singleKeyNav); assertFalse(soft.drawerTypeSearch); assertFalse(soft.qwertyLongPress)
        assertFalse(soft.touchpadEnabled)
        assertFalse("touch gestures gated by touchscreen", DeviceTypePolicy.autoConfig(DeviceType.KEYPAD_T9_SOFT)!!.touchGestures)

        val noSoftTouch = DeviceTypePolicy.autoConfig(DeviceType.KEYPAD_T9_NO_SOFT, touch)!!
        assertEquals("touchscreen 9-key → TOUCH_T9 preset", DevicePreset.TOUCH_T9, noSoftTouch.preset)
        assertTrue(noSoftTouch.touchGestures); assertEquals(SoftkeyMode.DUAL, noSoftTouch.softkeyMode)
        assertFalse(noSoftTouch.singleKeyNav); assertFalse(noSoftTouch.qwertyLongPress)
        val noSoftPlain = DeviceTypePolicy.autoConfig(DeviceType.KEYPAD_T9_NO_SOFT)!!
        assertEquals(DevicePreset.KEYPAD_T9, noSoftPlain.preset); assertFalse(noSoftPlain.touchGestures)

        val dpad = DeviceTypePolicy.autoConfig(DeviceType.QWERTY_DPAD)!!
        assertEquals(DevicePreset.QWERTY_DPAD, dpad.preset); assertTrue(dpad.touchpadEnabled)
        assertTrue(dpad.drawerTypeSearch); assertTrue(dpad.qwertyLongPress); assertTrue(dpad.touchGestures)
        assertTrue(dpad.longPressOkMenu); assertFalse(dpad.singleKeyNav); assertEquals(SoftkeyMode.DUAL, dpad.softkeyMode)

        val noDpadTouchpad = DeviceTypePolicy.autoConfig(DeviceType.QWERTY_NO_DPAD, touchpad)!!
        assertEquals(DevicePreset.QWERTY_TOUCHPAD, noDpadTouchpad.preset); assertTrue(noDpadTouchpad.touchpadEnabled)
        val noDpadPlain = DeviceTypePolicy.autoConfig(DeviceType.QWERTY_NO_DPAD)!!
        assertEquals(DevicePreset.QWERTY_PLAIN, noDpadPlain.preset); assertFalse(noDpadPlain.touchpadEnabled)
        for (cfg in listOf(noDpadTouchpad, noDpadPlain)) {
            assertTrue(cfg.drawerTypeSearch); assertTrue(cfg.qwertyLongPress); assertTrue(cfg.touchGestures)
            assertTrue(cfg.longPressOkMenu); assertFalse(cfg.singleKeyNav); assertEquals(SoftkeyMode.DUAL, cfg.softkeyMode)
        }
    }

    @Test fun applyQwertyDpadTurnsAllQwertyPathsOnAndSingleKeyOff() {
        val p = TestMemoryPrefs()
        val device = DeviceInputConfig(p)
        device.preset = DevicePreset.QWERTY_PLAIN
        device.singleKeyNav = true
        device.navLayout = DeviceInputConfig.LAYOUT_WASD
        device.longPressOkMenu = false
        DrawerTypeSearchPolicy.setEnabled(p, false)
        QwertyShortcutStore(p).enabled = false
        TouchpadDpadSettings.setEnabled(p, false)
        p.edit()
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, false)
            .putInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.QUAD.id)
            .apply()

        DeviceTypePolicy.apply(p, DeviceType.QWERTY_DPAD)
        assertEquals("qwerty_dpad", p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        assertEquals(DevicePreset.QWERTY_DPAD, device.preset)
        assertFalse("single-key nav is hidden/off for D-pad QWERTY", device.singleKeyNav)
        assertEquals(DeviceInputConfig.LAYOUT_IJKL, device.navLayout)
        assertTrue("long-press Enter quick menu on", device.longPressOkMenu)
        assertTrue("type-to-search on", DrawerTypeSearchPolicy.isEnabled(p))
        assertTrue("QWERTY long-press shortcuts on", QwertyShortcutStore(p).enabled)
        assertTrue("touchpad kept on for QWERTY_DPAD (includes touchpad)", TouchpadDpadSettings.isEnabled(p))
        assertTrue("touch gestures on for QWERTY", HomeGesturePolicy.touchGesturesEnabled(p))
        assertEquals(SoftkeyMode.DUAL.id, p.getInt(SoftkeyConfig.KEY_MODE, -1))
    }

    @Test fun applyQwertyNoDpadAutoEnablesTouchpadOnlyWhenCapabilityExists() {
        val withPack = TestMemoryPrefs()
        QwertyShortcutStore(withPack).enabled = false
        DrawerTypeSearchPolicy.setEnabled(withPack, false)
        withPack.edit()
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, false)
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, false)
            .apply()
        DeviceTypePolicy.apply(withPack, DeviceType.QWERTY_NO_DPAD, touchpad)
        assertEquals(DevicePreset.QWERTY_TOUCHPAD, DeviceInputConfig(withPack).preset)
        assertTrue("detected touchpad auto-on", TouchpadDpadSettings.isEnabled(withPack))
        assertTrue("type-to-search on", DrawerTypeSearchPolicy.isEnabled(withPack))
        assertTrue("QWERTY long-press on", QwertyShortcutStore(withPack).enabled)
        assertTrue("touch gestures on", HomeGesturePolicy.touchGesturesEnabled(withPack))
        assertTrue("long-press Enter on", DeviceInputConfig(withPack).longPressOkMenu)
        assertFalse("single-key nav defaults off", DeviceInputConfig(withPack).singleKeyNav)
        assertEquals(SoftkeyMode.DUAL.id, withPack.getInt(SoftkeyConfig.KEY_MODE, -1))

        val withoutPack = TestMemoryPrefs()
        withoutPack.edit().putBoolean(TouchpadDpadSettings.KEY_ENABLED, true).apply()
        DeviceTypePolicy.apply(withoutPack, DeviceType.QWERTY_NO_DPAD, DeviceCapabilities.NONE)
        assertEquals(DevicePreset.QWERTY_PLAIN, DeviceInputConfig(withoutPack).preset)
        assertFalse("no touchpad capability → touchpad off but row remains visible", TouchpadDpadSettings.isEnabled(withoutPack))
        assertTrue("touch gestures still on for QWERTY_NO_DPAD", HomeGesturePolicy.touchGesturesEnabled(withoutPack))
        assertTrue(DeviceTypePolicy.visibility(DeviceType.QWERTY_NO_DPAD).touchpadRow)
    }

    @Test fun applyTouchNineKeyAutoConfigFollowsTouchCapability() {
        val touch9 = TestMemoryPrefs()
        touch9.edit()
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, false)
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, true)
            .putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, true)
            .putBoolean(QwertyShortcutModel.KEY_ENABLED, true)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .apply()
        DeviceTypePolicy.apply(touch9, DeviceType.KEYPAD_T9_NO_SOFT, touch)
        assertEquals(DevicePreset.TOUCH_T9, DeviceInputConfig(touch9).preset)
        assertTrue("touchscreen → gestures on", HomeGesturePolicy.touchGesturesEnabled(touch9))
        assertFalse(TouchpadDpadSettings.isEnabled(touch9))
        assertFalse(DrawerTypeSearchPolicy.isEnabled(touch9))
        assertFalse(QwertyShortcutStore(touch9).enabled)
        assertFalse(DeviceInputConfig(touch9).singleKeyNav)
        assertTrue(DeviceInputConfig(touch9).longPressOkMenu)
        assertEquals(SoftkeyMode.DUAL.id, touch9.getInt(SoftkeyConfig.KEY_MODE, -1))

        val plain9 = TestMemoryPrefs()
        plain9.edit().putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, true).apply()
        DeviceTypePolicy.apply(plain9, DeviceType.KEYPAD_T9_NO_SOFT, DeviceCapabilities.NONE)
        assertEquals(DevicePreset.KEYPAD_T9, DeviceInputConfig(plain9).preset)
        assertFalse("non-touch 9-key → no touch gestures", HomeGesturePolicy.touchGesturesEnabled(plain9))
        assertEquals(SoftkeyMode.DUAL.id, plain9.getInt(SoftkeyConfig.KEY_MODE, -1))

        val soft9 = TestMemoryPrefs()
        DeviceTypePolicy.apply(soft9, DeviceType.KEYPAD_T9_SOFT, touch)
        assertEquals(DevicePreset.KEYPAD_T9, DeviceInputConfig(soft9).preset)
        assertTrue(HomeGesturePolicy.touchGesturesEnabled(soft9))
        assertEquals(SoftkeyMode.DUAL.id, soft9.getInt(SoftkeyConfig.KEY_MODE, -1))
    }

    @Test fun applyGarahoKeepsFlipDefaultsAndTurnsExtraPathsOff() {
        val p = TestMemoryPrefs()
        p.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_TOUCHPAD.id)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putBoolean(DeviceInputConfig.KEY_LONG_OK_MENU, true)
            .putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, true)
            .putBoolean(QwertyShortcutModel.KEY_ENABLED, true)
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, true)
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, true)
            .putInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.DUAL.id)
            .apply()
        DeviceTypePolicy.apply(p, DeviceType.GARAHO_FLIP, touchpad)
        assertEquals(DevicePreset.GARAHO_FLIP, DeviceInputConfig(p).preset)
        assertFalse(DeviceInputConfig(p).singleKeyNav)
        assertFalse("long-press OK shortcut off for GARAHO", DeviceInputConfig(p).longPressOkMenu)
        assertFalse(TouchpadDpadSettings.isEnabled(p))
        assertFalse(QwertyShortcutStore(p).enabled)
        assertFalse(DrawerTypeSearchPolicy.isEnabled(p))
        assertFalse(HomeGesturePolicy.touchGesturesEnabled(p))
        assertEquals("four softkeys → QUAD layout", SoftkeyMode.QUAD.id, p.getInt(SoftkeyConfig.KEY_MODE, -1))
    }

    @Test fun applyLeavesRemapsAndUnrelatedPreferencesUntouched() {
        val p = TestMemoryPrefs()
        p.edit()
            .putInt(DeviceInputConfig.KEY_REMAP_SOFT_LEFT, 123)
            .putInt(DeviceInputConfig.KEY_REMAP_SOFT_RIGHT, 456)
            .putInt(DeviceInputConfig.KEY_REMAP_CONFIRM, 789)
            .putInt(DeviceInputConfig.KEY_REMAP_UP, 11)
            .putInt(DeviceInputConfig.KEY_REMAP_DOWN, 12)
            .putInt(DeviceInputConfig.KEY_REMAP_LEFT, 13)
            .putInt(DeviceInputConfig.KEY_REMAP_RIGHT, 14)
            .putString("unrelated.pref", "keep me")
            .putInt("visual.theme", 3)
            .apply()
        DeviceTypePolicy.apply(p, DeviceType.KEYPAD_T9_SOFT)
        assertEquals(123, p.getInt(DeviceInputConfig.KEY_REMAP_SOFT_LEFT, -1))
        assertEquals(456, p.getInt(DeviceInputConfig.KEY_REMAP_SOFT_RIGHT, -1))
        assertEquals(789, p.getInt(DeviceInputConfig.KEY_REMAP_CONFIRM, -1))
        assertEquals(11, p.getInt(DeviceInputConfig.KEY_REMAP_UP, -1))
        assertEquals(12, p.getInt(DeviceInputConfig.KEY_REMAP_DOWN, -1))
        assertEquals(13, p.getInt(DeviceInputConfig.KEY_REMAP_LEFT, -1))
        assertEquals(14, p.getInt(DeviceInputConfig.KEY_REMAP_RIGHT, -1))
        assertEquals("keep me", p.getString("unrelated.pref", null))
        assertEquals(3, p.getInt("visual.theme", -1))
        assertEquals(DevicePreset.KEYPAD_T9, DeviceInputConfig(p).preset)
    }

    @Test fun nonCustomApplyOnEmptyPrefsWritesExactlyThePolicyKeys() {
        for (t in DeviceType.HARDWARE) {
            val p = TestMemoryPrefs()
            DeviceTypePolicy.apply(p, t, DeviceCapabilities.NONE)
            assertEquals("${t.name} writes the documented key set", DeviceTypePolicy.ALL_KEYS.toSet(), p.map.keys.toSet())
            assertEquals(t.id, p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        }
    }

    @Test fun applyDefaultsToPresetCapabilityHintWhenCapsAreOmitted() {
        val touch9 = TestMemoryPrefs()
        touch9.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.TOUCH_T9.id).apply()
        DeviceTypePolicy.apply(touch9, DeviceType.KEYPAD_T9_NO_SOFT)
        assertEquals(DevicePreset.TOUCH_T9, DeviceInputConfig(touch9).preset)
        assertTrue("hint from TOUCH_T9 preset is a touchscreen", HomeGesturePolicy.touchGesturesEnabled(touch9))

        val touchpadQ = TestMemoryPrefs()
        touchpadQ.edit().putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_TOUCHPAD.id).apply()
        DeviceTypePolicy.apply(touchpadQ, DeviceType.QWERTY_NO_DPAD)
        assertEquals(DevicePreset.QWERTY_TOUCHPAD, DeviceInputConfig(touchpadQ).preset)
        assertTrue(TouchpadDpadSettings.isEnabled(touchpadQ))
    }

    // ------------------------------------------------------------ CUSTOM = SHOW_ALL, no writes

    @Test fun customWritesOnlyTheCategoryAndPreservesEveryExistingSetting() {
        val p = TestMemoryPrefs()
        p.edit()
            .putString(DeviceInputConfig.KEY_PRESET, DevicePreset.QWERTY_DPAD.id)
            .putInt(DeviceInputConfig.KEY_REMAP_SOFT_LEFT, 21)
            .putInt(DeviceInputConfig.KEY_REMAP_SOFT_RIGHT, 22)
            .putInt(DeviceInputConfig.KEY_REMAP_CONFIRM, 23)
            .putInt(DeviceInputConfig.KEY_REMAP_UP, 24)
            .putInt(DeviceInputConfig.KEY_REMAP_DOWN, 25)
            .putInt(DeviceInputConfig.KEY_REMAP_LEFT, 26)
            .putInt(DeviceInputConfig.KEY_REMAP_RIGHT, 27)
            .putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, true)
            .putString(DeviceInputConfig.KEY_NAV_LAYOUT, DeviceInputConfig.LAYOUT_WASD)
            .putBoolean(DeviceInputConfig.KEY_LONG_OK_MENU, false)
            .putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, false)
            .putBoolean(QwertyShortcutModel.KEY_ENABLED, false)
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, true)
            .putString(TouchpadDpadSettings.KEY_SCOPE, TouchpadScope.HOME_AND_DRAWER.name)
            .putString(TouchpadDpadSettings.KEY_SENSITIVITY, TouchpadSensitivity.HIGH.name)
            .putBoolean(TouchpadDpadSettings.KEY_INVERT_VERTICAL, true)
            .putBoolean(TouchpadDpadSettings.KEY_INVERT_HORIZONTAL, true)
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, false)
            .putInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.HIDDEN.id)
            .putString("gesture.swipeDownTarget", "settings")
            .putString("unrelated.pref", "keep me")
            .apply()
        val before = HashMap(p.map)

        DeviceTypePolicy.apply(p, DeviceType.CUSTOM)

        assertEquals("custom", p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        val afterWithoutCategory = HashMap(p.map).apply { remove(DeviceTypePolicy.KEY_CATEGORY) }
        assertEquals("CUSTOM must not add, remove or change any other preference", before, afterWithoutCategory)
        assertEquals(DevicePreset.QWERTY_DPAD, DeviceInputConfig(p).preset)
        assertTrue(DeviceInputConfig(p).singleKeyNav)
        assertEquals(DeviceInputConfig.LAYOUT_WASD, DeviceInputConfig(p).navLayout)
        assertFalse(DeviceInputConfig(p).longPressOkMenu)
        assertFalse(DrawerTypeSearchPolicy.isEnabled(p))
        assertFalse(QwertyShortcutStore(p).enabled)
        assertTrue(TouchpadDpadSettings.isEnabled(p))
        assertEquals(TouchpadScope.HOME_AND_DRAWER, TouchpadDpadSettings.read(p).scope)
        assertFalse(HomeGesturePolicy.touchGesturesEnabled(p))
        assertEquals(SoftkeyMode.HIDDEN.id, p.getInt(SoftkeyConfig.KEY_MODE, -1))
        assertEquals("keep me", p.getString("unrelated.pref", null))
    }

    @Test fun customApplyOnEmptyPrefsWritesOnlyTheCategoryKey() {
        val p = TestMemoryPrefs()
        DeviceTypePolicy.apply(p, DeviceType.CUSTOM)
        assertEquals(setOf(DeviceTypePolicy.KEY_CATEGORY), p.map.keys.toSet())
        assertEquals("custom", p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
    }

    @Test fun switchingToCustomFromAHardwareTypeKeepsThatTypesAppliedSettings() {
        val p = TestMemoryPrefs()
        DeviceTypePolicy.apply(p, DeviceType.QWERTY_NO_DPAD, touchpad)
        val before = HashMap(p.map).apply { remove(DeviceTypePolicy.KEY_CATEGORY) }
        DeviceTypePolicy.apply(p, DeviceType.CUSTOM)
        assertEquals("custom", p.getString(DeviceTypePolicy.KEY_CATEGORY, null))
        val after = HashMap(p.map).apply { remove(DeviceTypePolicy.KEY_CATEGORY) }
        assertEquals("CUSTOM keeps the previously applied configuration", before, after)
        assertEquals(DevicePreset.QWERTY_TOUCHPAD, DeviceInputConfig(p).preset)
        assertTrue(TouchpadDpadSettings.isEnabled(p))
    }

    // ------------------------------------------------------------ Settings reuse API

    @Test fun settingsRowVisibilityFollowsTheTypeMatrix() {
        fun row(id: String, t: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE) =
            DeviceTypePolicy.isSettingsRowVisible(id, t, caps)

        // GARAHO: keep Garaho OEM, softkey layout, learning, tester; hide non-Garaho remap,
        // touch-bar styling, QWERTY, touchpad, single-key, horizontal scroll, raw preset.
        assertTrue(row("oem_profile", DeviceType.GARAHO_FLIP))
        assertTrue(row("softkey_mode", DeviceType.GARAHO_FLIP))
        assertTrue(row("softkey_hide_def", DeviceType.GARAHO_FLIP))
        assertTrue(row("softkey_auto_hide_idle", DeviceType.GARAHO_FLIP))
        assertTrue(row("key_learn_guided", DeviceType.GARAHO_FLIP))
        assertTrue(row("key_learn_lt", DeviceType.GARAHO_FLIP))
        assertTrue(row("key_tester", DeviceType.GARAHO_FLIP))
        for (hidden in listOf(
            "softkey_style", "softkey_bar_engine", "softkey_oem_status", "softkey_height",
            "device_remap_soft_left", "device_remap_soft_right", "device_remap_confirm",
            "device_remap_up", "device_remap_down", "device_remap_left", "device_remap_right",
            "device_reset", "device_long_ok_menu", "device_single_key_nav", "device_nav_layout",
            "home_scroll_direction", "drawer_scroll_direction", "device_preset"
        )) assertFalse("GARAHO hides $hidden", row(hidden, DeviceType.GARAHO_FLIP))
        assertTrue("device_type row always visible", row("device_type", DeviceType.GARAHO_FLIP))
        assertTrue("unknown rows stay visible", row("theme_style", DeviceType.GARAHO_FLIP))

        // KEYPAD_T9_SOFT: softkey + touch related rows; no remap? — remap/softkey present,
        // no QWERTY, no touchpad, no single-key, no horizontal scroll, no Garaho OEM.
        assertTrue(row("softkey_style", DeviceType.KEYPAD_T9_SOFT))
        assertTrue(row("softkey_mode", DeviceType.KEYPAD_T9_SOFT))
        assertTrue(row("device_remap_soft_left", DeviceType.KEYPAD_T9_SOFT))
        assertTrue(row("key_learn_guided", DeviceType.KEYPAD_T9_SOFT))
        assertFalse(row("oem_profile", DeviceType.KEYPAD_T9_SOFT))
        assertFalse(row("device_single_key_nav", DeviceType.KEYPAD_T9_SOFT))
        assertFalse(row("home_scroll_direction", DeviceType.KEYPAD_T9_SOFT))

        // KEYPAD_T9_NO_SOFT: remap / bottom bar / keyboard nav; no softkey learning or OEM.
        assertTrue(row("device_remap_confirm", DeviceType.KEYPAD_T9_NO_SOFT))
        assertTrue(row("device_long_ok_menu", DeviceType.KEYPAD_T9_NO_SOFT))
        assertTrue(row("softkey_style", DeviceType.KEYPAD_T9_NO_SOFT))
        assertTrue(row("softkey_mode", DeviceType.KEYPAD_T9_NO_SOFT))
        assertFalse(row("key_learn_guided", DeviceType.KEYPAD_T9_NO_SOFT))
        assertFalse(row("oem_profile", DeviceType.KEYPAD_T9_NO_SOFT))
        assertFalse(row("device_single_key_nav", DeviceType.KEYPAD_T9_NO_SOFT))
        assertFalse(row("home_scroll_direction", DeviceType.KEYPAD_T9_NO_SOFT))

        // QWERTY_DPAD: remap, bar, horizontal scroll; NO single-key nav, OEM, learning.
        assertTrue(row("device_remap_soft_left", DeviceType.QWERTY_DPAD))
        assertTrue(row("device_long_ok_menu", DeviceType.QWERTY_DPAD))
        assertTrue(row("softkey_bar_engine", DeviceType.QWERTY_DPAD))
        assertTrue(row("home_scroll_direction", DeviceType.QWERTY_DPAD))
        assertTrue(row("drawer_scroll_direction", DeviceType.QWERTY_DPAD))
        assertFalse(row("device_single_key_nav", DeviceType.QWERTY_DPAD))
        assertFalse(row("device_nav_layout", DeviceType.QWERTY_DPAD))
        assertFalse(row("oem_profile", DeviceType.QWERTY_DPAD))
        assertFalse(row("key_learn_guided", DeviceType.QWERTY_DPAD))
        assertFalse(row("device_preset", DeviceType.QWERTY_DPAD))

        // QWERTY_NO_DPAD: QWERTY_DPAD + single-key nav rows.
        assertTrue(row("device_single_key_nav", DeviceType.QWERTY_NO_DPAD))
        assertTrue(row("device_nav_layout", DeviceType.QWERTY_NO_DPAD))
        assertTrue(row("home_scroll_direction", DeviceType.QWERTY_NO_DPAD))
        assertTrue(row("device_remap_soft_right", DeviceType.QWERTY_NO_DPAD))
        assertFalse(row("oem_profile", DeviceType.QWERTY_NO_DPAD))

        // CUSTOM: SHOW_ALL — every mapped row is visible.
        for (id in DeviceTypePolicy.SETTINGS_ROW_FEATURES.keys) assertTrue("CUSTOM shows $id", row(id, DeviceType.CUSTOM))
    }

    @Test fun settingsSectionsHideOnlyWhenEveryRowDisappears() {
        assertTrue(DeviceTypePolicy.isSettingsSectionVisible("sec_keys_softkey", DeviceType.GARAHO_FLIP))
        assertTrue("softkey_mode keeps the section for GARAHO",
            DeviceTypePolicy.isSettingsRowVisible("softkey_mode", DeviceType.GARAHO_FLIP))
        assertTrue(DeviceTypePolicy.isSettingsSectionVisible("sec_keys_device", DeviceType.GARAHO_FLIP))
        assertTrue("device_type keeps sec_keys_device reachable",
            DeviceTypePolicy.isSettingsRowVisible("device_type", DeviceType.GARAHO_FLIP))
        assertTrue(DeviceTypePolicy.isSettingsSectionVisible("sec_keys_learn", DeviceType.GARAHO_FLIP))
        assertTrue(DeviceTypePolicy.isSettingsSectionVisible("sec_keys_learn", DeviceType.QWERTY_DPAD))
        assertTrue(DeviceTypePolicy.isSettingsSectionVisible("sec_keys_device", DeviceType.QWERTY_DPAD))
        assertTrue("unknown section stays visible", DeviceTypePolicy.isSettingsSectionVisible("sec_layout_grid", DeviceType.GARAHO_FLIP))

        // A synthetic section whose only row is a hidden remap row must disappear for GARAHO.
        val onlyRemap = DeviceTypePolicy.SETTINGS_ROW_FEATURES["device_remap_confirm"]!!
        assertEquals(setOf(DeviceFeature.DEVICE_REMAP), onlyRemap)

        // hiddenSettingsRowIds mirrors row visibility.
        val hiddenGaraho = DeviceTypePolicy.hiddenSettingsRowIds(DeviceType.GARAHO_FLIP)
        assertTrue("device_remap_confirm" in hiddenGaraho)
        assertTrue("device_single_key_nav" in hiddenGaraho)
        assertTrue("softkey_style" in hiddenGaraho)
        assertTrue("oem_profile" !in hiddenGaraho)
        assertTrue("softkey_mode" !in hiddenGaraho)
        assertTrue("device_type" !in hiddenGaraho)
        assertTrue("CUSTOM hides nothing", DeviceTypePolicy.hiddenSettingsRowIds(DeviceType.CUSTOM).isEmpty())
    }

    @Test fun settingsFeatureMappingStaysInternallyConsistent() {
        // Every mapped row resolves to a real feature and every section row id is a known
        // SettingsModel-ish id or the documented new device_type row.
        assertTrue(DeviceTypePolicy.SETTINGS_ROW_FEATURES.isNotEmpty())
        for ((row, features) in DeviceTypePolicy.SETTINGS_ROW_FEATURES) {
            assertTrue("$row must map to at least one feature", features.isNotEmpty())
            for (f in features) assertNotNull(f)
            assertTrue("$row must be visible for CUSTOM", DeviceTypePolicy.isSettingsRowVisible(row, DeviceType.CUSTOM))
        }
        for ((section, rows) in DeviceTypePolicy.SETTINGS_SECTIONS) {
            assertTrue("$section has rows", rows.isNotEmpty())
            for (row in rows) {
                assertTrue("$section contains an unmapped row $row", row in DeviceTypePolicy.SETTINGS_ROW_FEATURES || row in listOf("sb_swap", "key_default_left", "key_default_right", "call_key_action", "hangup_top_mode", "key_export", "key_import", "key_reset"))
            }
        }
    }
}
