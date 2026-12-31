package zes.grh.ui.launcher

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DevicePreset
import zes.grh.core.input.KeyBinding
import zes.grh.core.input.KeyBindingCodec
import zes.grh.core.input.KeyRecorderStore

/**
 * .vhlbackup ownership / defaults for the multi-device input prefs and the new Home gesture
 * prefs. Keeps the "every portable key has exactly one catalogue owner" invariant from
 * BackupPrefsTest intact and verifies JSON round-trip + fresh-install defaults.
 */
class DeviceInputBackupTest {
    private val deviceKeys = DeviceInputConfig.ALL_KEYS

    private val gestureKeys = listOf(
        "gesture.homeTouch", "gesture.swipeDrawer", "gesture.swipeDownTarget",
        "gesture.swipeSettings", "gesture.longPressMenu", "gesture.doubleTap",
        "gesture.hideBarOnHomeTouch"
    )

    private val remapKeys = listOf(
        "device.remap.softLeft", "device.remap.softRight", "device.remap.confirm",
        "device.remap.up", "device.remap.down", "device.remap.left", "device.remap.right"
    )

    /** Press-any-key recorder full bindings: String values, "" = preset default. */
    private val bindingKeys = KeyRecorderStore.PREF_KEYS
    private val comboBinding = KeyBindingCodec.encode(
        KeyBinding(KeyEvent.KEYCODE_A, 30, KeyEvent.META_CTRL_ON)
    )
    private val longBinding = KeyBindingCodec.encode(
        KeyBinding(KeyEvent.KEYCODE_MENU, 139, 0, longPress = true)
    )

    @Test fun everyDeviceAndGestureKeyIsPortableAndOwnedExactlyOnce() {
        val catalogKeys = BackupCatalog.leaves.values.flatMap { it.keys }
        for (key in deviceKeys + gestureKeys + bindingKeys) {
            assertTrue("$key must be portable", Backup.portable(key))
            assertTrue("$key must be in allPortableKeys", key in Backup.allPortableKeys())
            assertEquals("$key must have exactly one catalog owner", 1, catalogKeys.count { it == key })
        }
        // The seven recorded-binding keys are part of DeviceInputConfig.ALL_KEYS and are plain
        // String fields in the backup codec.
        assertEquals(7, bindingKeys.size)
        assertTrue(deviceKeys.containsAll(bindingKeys))
        for (key in bindingKeys) assertTrue("$key must be in Backup text fields", Backup.portable(key))
        // No portable key is left without a catalog owner (mirrors BackupPrefsTest).
        val unowned = Backup.allPortableKeys() - catalogKeys.toSet()
        assertTrue("portable keys missing a catalog owner: $unowned", unowned.isEmpty())
    }

    @Test fun freshInstallDefaultsMatchTheLiveInputPolicy() {
        assertEquals(DevicePreset.GARAHO_FLIP.id, BackupCatalog.defaultValue("device.preset"))
        assertEquals(DeviceInputConfig.LAYOUT_IJKL, BackupCatalog.defaultValue("device.navLayout"))
        assertEquals(true, BackupCatalog.defaultValue("device.longPressOkMenu"))
        assertEquals(false, BackupCatalog.defaultValue("device.singleKeyNav"))
        for (k in remapKeys) assertEquals("$k default", 0, BackupCatalog.defaultValue(k))
        for (k in bindingKeys) assertEquals("$k default", "", BackupCatalog.defaultValue(k))

        // HomeGesturePolicy defaults.
        assertEquals(true, BackupCatalog.defaultValue("gesture.homeTouch"))
        assertEquals(true, BackupCatalog.defaultValue("gesture.swipeDrawer"))
        assertEquals(true, BackupCatalog.defaultValue("gesture.swipeSettings"))
        assertEquals("cc", BackupCatalog.defaultValue("gesture.swipeDownTarget"))
        assertEquals(true, BackupCatalog.defaultValue("gesture.longPressMenu"))
        assertEquals("none", BackupCatalog.defaultValue("gesture.doubleTap"))
        assertEquals(false, BackupCatalog.defaultValue("gesture.hideBarOnHomeTouch"))

        // Fresh-install collect must emit all of them.
        val fresh = BackupCatalog.collectDesktop(zes.grh.core.keypad.TestMemoryPrefs(), BackupCatalog.allIds)
        for (k in deviceKeys + gestureKeys) assertTrue("fresh collect missing $k", k in fresh)
        for (k in bindingKeys) assertEquals("fresh collect default $k", "", fresh[k])
    }

    @Test fun deviceAndGestureValuesRoundTripThroughBackupCodec() {
        val values: Map<String, Any> = mapOf(
            "device.preset" to DevicePreset.QWERTY_TOUCHPAD.id,
            "device.remap.softLeft" to 71,
            "device.remap.softRight" to 72,
            "device.remap.confirm" to 62,
            "device.remap.up" to 51,
            "device.remap.down" to 47,
            "device.remap.left" to 29,
            "device.remap.right" to 32,
            "device.longPressOkMenu" to false,
            "device.singleKeyNav" to true,
            "device.navLayout" to DeviceInputConfig.LAYOUT_WASD,
            "device.remap.binding.confirm" to comboBinding,
            "device.remap.binding.softLeft" to longBinding,
            "gesture.homeTouch" to false,
            "gesture.swipeDrawer" to false,
            "gesture.swipeDownTarget" to "notifications",
            "gesture.swipeSettings" to false,
            "gesture.longPressMenu" to false,
            "gesture.doubleTap" to "lock",
            "gesture.hideBarOnHomeTouch" to true
        )
        val json = Backup.fieldsJson(values)
        val decoded = Backup.decodeFields(json, false)
        for ((k, v) in values) assertEquals(k, v, decoded[k])
        // Legacy v1 map encoder carries the same values (it requires a layout list).
        val legacy = Backup.decode(Backup.encode(values + ("tiles" to "[]")))
        for ((k, v) in values) assertEquals(k, v, legacy[k])
    }

    @Test fun gestureAndDevicePrefsSurviveCatalogCollect() {
        val prefs = zes.grh.core.keypad.TestMemoryPrefs()
        prefs.edit()
            .putString("device.preset", DevicePreset.KEYPAD_T9.id)
            .putInt("device.remap.confirm", 62)
            .putBoolean("device.singleKeyNav", true)
            .putString("device.navLayout", "wasd")
            .putString("device.remap.binding.confirm", comboBinding)
            .putString("device.remap.binding.softLeft", longBinding)
            .putBoolean("gesture.homeTouch", false)
            .putString("gesture.swipeDownTarget", "settings")
            .putBoolean("gesture.hideBarOnHomeTouch", true)
            .apply()
        val collected = BackupCatalog.collectDesktop(prefs, BackupCatalog.allIds)
        assertEquals("keypad_t9", collected["device.preset"])
        assertEquals(62, collected["device.remap.confirm"])
        assertEquals(true, collected["device.singleKeyNav"])
        assertEquals("wasd", collected["device.navLayout"])
        assertEquals(comboBinding, collected["device.remap.binding.confirm"])
        assertEquals(longBinding, collected["device.remap.binding.softLeft"])
        assertEquals(false, collected["gesture.homeTouch"])
        assertEquals("settings", collected["gesture.swipeDownTarget"])
        assertEquals(true, collected["gesture.hideBarOnHomeTouch"])
    }
}
