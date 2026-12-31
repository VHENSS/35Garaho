package zes.grh.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.keypad.TestMemoryPrefs

/**
 * `.vhlbackup` ownership of the conditional phone-type key (`device.phoneCategory`):
 * portable, owned by exactly one catalog leaf, defaulting to the calibrated GARAHO flip type,
 * and round-tripping through the JSON/legacy codecs.
 */
class DeviceTypeBackupTest {
    private val key = DeviceTypePolicy.KEY_CATEGORY

    @Test fun devicePhoneCategoryIsPortableAndOwnedExactlyOnce() {
        assertEquals("device.phoneCategory", key)
        assertTrue("$key must be portable", Backup.portable(key))
        assertTrue("$key must be listed by allPortableKeys", key in Backup.allPortableKeys())
        val catalogKeys = BackupCatalog.leaves.values.flatMap { it.keys }
        assertEquals("$key must have exactly one catalog owner", 1, catalogKeys.count { it == key })
        val unowned = Backup.allPortableKeys() - catalogKeys.toSet()
        assertTrue("portable keys missing a catalog owner: $unowned", unowned.isEmpty())
    }

    @Test fun freshInstallDefaultIsGarahoFlipAndCollectEmitsIt() {
        assertEquals(DeviceType.DEFAULT.id, BackupCatalog.defaultValue(key))
        assertEquals("garaho_flip", BackupCatalog.defaultValue(key))
        val fresh = BackupCatalog.collectDesktop(TestMemoryPrefs(), BackupCatalog.allIds)
        assertTrue("fresh collect missing $key", key in fresh)
        assertEquals("garaho_flip", fresh[key])
    }

    @Test fun storedTypeSurvivesCatalogCollectAndBackupRoundTrip() {
        val prefs = TestMemoryPrefs()
        prefs.edit()
            .putString(key, DeviceType.QWERTY_NO_DPAD.id)
            .putString("device.preset", "qwerty_plain")
            .apply()
        val collected = BackupCatalog.collectDesktop(prefs, BackupCatalog.allIds)
        assertEquals("qwerty_no_dpad", collected[key])

        val values = mapOf(key to "qwerty_no_dpad", "device.preset" to "qwerty_plain")
        val decoded = Backup.decodeFields(Backup.fieldsJson(values), false)
        assertEquals("qwerty_no_dpad", decoded[key])
        val legacy = Backup.decode(Backup.encode(values + ("tiles" to "[]")))
        assertEquals("qwerty_no_dpad", legacy[key])
        // Restoring the collected field back into fresh prefs yields the same stored type.
        val restored = TestMemoryPrefs()
        restored.edit().putString(key, collected[key] as String).apply()
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceTypePolicy.read(restored))
    }

    @Test fun aLegacyEightValueIdInAnArchiveIsStillAcceptedByThePolicy() {
        // Old backups may carry e.g. "qwerty_touchpad"; DeviceTypePolicy maps it to QWERTY_NO_DPAD.
        val restored = TestMemoryPrefs()
        restored.edit().putString(key, "qwerty_touchpad").apply()
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceTypePolicy.read(restored))
        // Migration rewrites it to the canonical six-value id while keeping the preset.
        restored.edit().putString("device.preset", "qwerty_touchpad").apply()
        assertEquals(DeviceType.QWERTY_NO_DPAD, DeviceTypePolicy.migrate(restored))
        assertEquals("qwerty_no_dpad", restored.getString(key, null))
        assertEquals("qwerty_touchpad", restored.getString("device.preset", null))
    }
}
