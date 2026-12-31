package zes.grh.ui.launcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.input.DrawerTypeSearchPolicy
import zes.grh.core.input.QwertyQuickAction
import zes.grh.core.input.QwertyShortcutModel
import zes.grh.core.input.QwertyShortcutStore
import zes.grh.core.input.QwertyShortcutTarget
import zes.grh.core.input.TouchpadDpadConfig
import zes.grh.core.input.TouchpadDpadSettings
import zes.grh.core.input.TouchpadScope
import zes.grh.core.input.TouchpadSensitivity
import zes.grh.core.keypad.TestMemoryPrefs

/**
 * `.vhlbackup` ownership/round-trip contracts for the touchpad and QWERTY input modules:
 *  - `input.touchpad.*` (5 keys), `qwerty.enabled`, `qwerty.thresholdMs`,
 *    `qwerty.binding.A–Z/0–9` (36) and `device.drawerTypeSearch` are portable, owned by
 *    exactly one catalog leaf, collected with safe defaults, and survive both codecs;
 *  - invalid enum / threshold values are rejected before restore;
 *  - `DeviceTypePolicy` auto-config for QWERTY families actually flips the live policies.
 */
class TouchpadQwertyBackupTest {
    private val catalogKeys: List<String> =
        BackupCatalog.leaves.values.flatMap { it.keys }

    private fun assertPortableAndOwnedOnce(key: String) {
        assertTrue("$key must be portable", Backup.portable(key))
        assertTrue("$key must be listed by allPortableKeys", key in Backup.allPortableKeys())
        assertEquals("$key must have exactly one catalog owner", 1, catalogKeys.count { it == key })
    }

    @Test fun catalogAndPortableWhitelistStayInSyncAfterTask51() {
        val unowned = Backup.allPortableKeys() - catalogKeys.toSet()
        assertTrue("portable keys missing a catalog owner: $unowned", unowned.isEmpty())
        val nonPrivate = catalogKeys.filterNot { it.startsWith(BackupCatalog.WP) }
        assertTrue("catalog keys must be portable: ${nonPrivate.filterNot { Backup.portable(it) }}",
            nonPrivate.all { Backup.portable(it) })
    }

    // ---------------------------------------------------------------------------------
    // Touchpad five keys
    // ---------------------------------------------------------------------------------

    @Test fun touchpadKeysArePortableOwnedOnceAndDefaultToOptIn() {
        assertEquals(
            listOf(
                "input.touchpad.enabled", "input.touchpad.scope", "input.touchpad.sensitivity",
                "input.touchpad.invertVertical", "input.touchpad.invertHorizontal"
            ),
            TouchpadDpadSettings.ALL_KEYS
        )
        for (key in TouchpadDpadSettings.ALL_KEYS) assertPortableAndOwnedOnce(key)

        assertEquals(false, BackupCatalog.defaultValue("input.touchpad.enabled"))
        assertEquals("HOME_ONLY", BackupCatalog.defaultValue("input.touchpad.scope"))
        assertEquals("MEDIUM", BackupCatalog.defaultValue("input.touchpad.sensitivity"))
        assertEquals(false, BackupCatalog.defaultValue("input.touchpad.invertVertical"))
        assertEquals(false, BackupCatalog.defaultValue("input.touchpad.invertHorizontal"))

        val fresh = BackupCatalog.collectDesktop(TestMemoryPrefs(), BackupCatalog.allIds)
        for (key in TouchpadDpadSettings.ALL_KEYS) assertTrue("fresh collect missing $key", key in fresh)
        assertEquals(false, fresh["input.touchpad.enabled"])
        assertEquals("HOME_ONLY", fresh["input.touchpad.scope"])
        assertEquals("MEDIUM", fresh["input.touchpad.sensitivity"])

        // The decoded default archive equals the collected defaults (keys and values).
        val decoded = Backup.decodeFields(Backup.fieldsJson(fresh), false)
        assertEquals(fresh.keys, decoded.keys)
        for (key in TouchpadDpadSettings.ALL_KEYS) assertEquals(key, fresh[key], decoded[key])
    }

    @Test fun touchpadSettingsRoundTripThroughBothBackupCodecs() {
        val prefs = TestMemoryPrefs()
        TouchpadDpadSettings.write(
            prefs,
            TouchpadDpadConfig(
                enabled = true, scope = TouchpadScope.GLOBAL,
                sensitivity = TouchpadSensitivity.HIGH,
                invertVertical = true, invertHorizontal = true
            )
        )
        val desktop = BackupCatalog.collectDesktop(prefs, BackupCatalog.allIds)
        assertEquals(true, desktop["input.touchpad.enabled"])
        assertEquals("GLOBAL", desktop["input.touchpad.scope"])
        assertEquals("HIGH", desktop["input.touchpad.sensitivity"])
        assertEquals(true, desktop["input.touchpad.invertVertical"])
        assertEquals(true, desktop["input.touchpad.invertHorizontal"])

        val fields = Backup.decodeFields(Backup.fieldsJson(desktop), false)
        for (key in TouchpadDpadSettings.ALL_KEYS) assertEquals(key, desktop[key], fields[key])
        val legacy = Backup.decode(Backup.encode(desktop + ("tiles" to "[]")))
        for (key in TouchpadDpadSettings.ALL_KEYS) assertEquals(key, desktop[key], legacy[key])
    }

    // ---------------------------------------------------------------------------------
    // QWERTY: enabled + threshold + 36 bindings + drawer type-to-search
    // ---------------------------------------------------------------------------------

    @Test fun qwertyKeysArePortableOwnedOnceAndDefaultOff() {
        assertEquals(38, QwertyShortcutModel.ALL_KEYS.size)
        assertEquals(36, QwertyShortcutModel.ALL_KEYS.count { it.startsWith("qwerty.binding.") })
        for (key in QwertyShortcutModel.ALL_KEYS) assertPortableAndOwnedOnce(key)
        assertPortableAndOwnedOnce(DrawerTypeSearchPolicy.KEY_ENABLED)

        assertEquals(false, BackupCatalog.defaultValue("qwerty.enabled"))
        assertEquals(500, BackupCatalog.defaultValue("qwerty.thresholdMs"))
        assertEquals(false, BackupCatalog.defaultValue("device.drawerTypeSearch"))
        for (key in QwertyShortcutModel.ALL_KEYS.filter { it.startsWith("qwerty.binding.") }) {
            assertEquals("default $key", "", BackupCatalog.defaultValue(key))
        }

        val fresh = BackupCatalog.collectDesktop(TestMemoryPrefs(), BackupCatalog.allIds)
        for (key in QwertyShortcutModel.ALL_KEYS) assertTrue("fresh collect missing $key", key in fresh)
        assertTrue("fresh collect missing ${DrawerTypeSearchPolicy.KEY_ENABLED}",
            DrawerTypeSearchPolicy.KEY_ENABLED in fresh)
        assertEquals(false, fresh["qwerty.enabled"])
        assertEquals(500, fresh["qwerty.thresholdMs"])
        assertEquals(false, fresh["device.drawerTypeSearch"])
        assertEquals("", fresh["qwerty.binding.A"])

        val decoded = Backup.decodeFields(Backup.fieldsJson(fresh), false)
        assertEquals(fresh.keys, decoded.keys)
        for (key in QwertyShortcutModel.ALL_KEYS) assertEquals(key, fresh[key], decoded[key])
        assertEquals(false, decoded["device.drawerTypeSearch"])
    }

    @Test fun qwertyBindingsAndDrawerSearchRoundTripThroughBothBackupCodecs() {
        val prefs = TestMemoryPrefs()
        val store = QwertyShortcutStore(prefs)
        store.enabled = true
        store.thresholdMs = 650
        assertTrue(store.bind(zes.grh.core.input.QwertyKey.A, QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS)).applied)
        assertTrue(store.bind(
            zes.grh.core.input.QwertyKey.NUM_0,
            QwertyShortcutTarget.App("com.example/.MainActivity", "Example")
        ).applied)
        DrawerTypeSearchPolicy.setEnabled(prefs, true)

        val desktop = BackupCatalog.collectDesktop(prefs, BackupCatalog.allIds)
        assertEquals(true, desktop["qwerty.enabled"])
        assertEquals(650, desktop["qwerty.thresholdMs"])
        assertEquals("action:settings", desktop["qwerty.binding.A"])
        assertEquals("app:com.example/.MainActivity|Example", desktop["qwerty.binding.0"])
        assertEquals(true, desktop["device.drawerTypeSearch"])

        val fields = Backup.decodeFields(Backup.fieldsJson(desktop), false)
        for (key in listOf(
            "qwerty.enabled", "qwerty.thresholdMs", "qwerty.binding.A", "qwerty.binding.0",
            "device.drawerTypeSearch"
        )) assertEquals(key, desktop[key], fields[key])

        val legacy = Backup.decode(Backup.encode(desktop + ("tiles" to "[]")))
        for (key in listOf(
            "qwerty.enabled", "qwerty.thresholdMs", "qwerty.binding.A", "qwerty.binding.0",
            "device.drawerTypeSearch"
        )) assertEquals(key, desktop[key], legacy[key])

        // Restoring the decoded archive into fresh prefs reproduces the live policies.
        val restored = TestMemoryPrefs()
        for ((k, v) in fields) {
            when (v) {
                is Boolean -> restored.edit().putBoolean(k, v).apply()
                is Int -> restored.edit().putInt(k, v).apply()
                is String -> restored.edit().putString(k, v).apply()
            }
        }
        val restoredStore = QwertyShortcutStore(restored)
        assertTrue(restoredStore.enabled)
        assertEquals(650, restoredStore.thresholdMs)
        assertEquals(QwertyShortcutTarget.Action(QwertyQuickAction.SETTINGS),
            restoredStore.targetFor(zes.grh.core.input.QwertyKey.A))
        assertEquals("com.example/.MainActivity",
            (restoredStore.targetFor(zes.grh.core.input.QwertyKey.NUM_0) as QwertyShortcutTarget.App).component)
        assertTrue(DrawerTypeSearchPolicy.isEnabled(restored))
    }

    @Test fun corruptTouchpadAndQwertyValuesAreRejectedBeforeRestore() {
        for (bad in listOf(399, 450, 651, 999, -1)) {
            assertTrue("threshold $bad should be rejected", runCatching {
                Backup.decodeFields(JSONObject().put("qwerty.thresholdMs", bad))
            }.isFailure)
        }
        for (bad in listOf("HOME", "home_only", "EVERYWHERE")) {
            assertTrue("scope $bad should be rejected", runCatching {
                Backup.decodeFields(JSONObject().put("input.touchpad.scope", bad))
            }.isFailure)
        }
        for (bad in listOf("low", "ULTRA", "fast")) {
            assertTrue("sensitivity $bad should be rejected", runCatching {
                Backup.decodeFields(JSONObject().put("input.touchpad.sensitivity", bad))
            }.isFailure)
        }
    }

    // ---------------------------------------------------------------------------------
    // DeviceTypePolicy auto-config actually reaches the new policies
    // ---------------------------------------------------------------------------------

    @Test fun qwertyDeviceTypeAutoConfigTurnsTheNewPoliciesOn() {
        val p = TestMemoryPrefs()
        DeviceTypePolicy.apply(p, DeviceType.QWERTY_DPAD, DeviceCapabilities(touchscreen = true, touchpad = true))
        assertTrue("qwerty.enabled", QwertyShortcutStore(p).enabled)
        assertTrue("drawer type-to-search", DrawerTypeSearchPolicy.isEnabled(p))
        assertTrue("touchpad enabled", TouchpadDpadSettings.isEnabled(p))
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadDpadSettings.read(p).scope)
        assertEquals(TouchpadSensitivity.MEDIUM, TouchpadDpadSettings.read(p).sensitivity)

        // QWERTY_NO_DPAD without a touchpad: shortcuts + type-to-search ON, touchpad stays OFF.
        val noPad = TestMemoryPrefs()
        DeviceTypePolicy.apply(noPad, DeviceType.QWERTY_NO_DPAD, DeviceCapabilities(touchscreen = true, touchpad = false))
        assertTrue(QwertyShortcutStore(noPad).enabled)
        assertTrue(DrawerTypeSearchPolicy.isEnabled(noPad))
        assertFalse(TouchpadDpadSettings.isEnabled(noPad))
        assertFalse("single-key-nav stays OFF by default", zes.grh.core.input.DeviceInputConfig(noPad).singleKeyNav)

        // GARAHO (default, zero regression): all three new paths OFF / preset default OFF.
        val garaho = TestMemoryPrefs()
        DeviceTypePolicy.apply(garaho, DeviceType.GARAHO_FLIP, DeviceCapabilities.NONE)
        assertFalse(QwertyShortcutStore(garaho).enabled)
        assertFalse(DrawerTypeSearchPolicy.isEnabled(garaho))
        assertFalse(TouchpadDpadSettings.isEnabled(garaho))
        assertEquals("GARAHO auto-config writes type-to-search OFF explicitly",
            false, garaho.getBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, true))

        // CUSTOM only changes the category: it never forces the new policies on.
        val custom = TestMemoryPrefs()
        custom.edit().putBoolean(TouchpadDpadSettings.KEY_ENABLED, true).apply()
        DeviceTypePolicy.apply(custom, DeviceType.CUSTOM)
        assertTrue("CUSTOM must not rewrite touchpad", TouchpadDpadSettings.isEnabled(custom))
        assertFalse(QwertyShortcutStore(custom).enabled)
        assertFalse(custom.contains(DrawerTypeSearchPolicy.KEY_ENABLED))
    }
}
