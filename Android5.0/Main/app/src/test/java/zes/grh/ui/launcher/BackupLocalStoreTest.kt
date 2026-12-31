package zes.grh.ui.launcher

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM coverage for the app-private Backup & Presets flow:
 * create -> archive immediately enumerated with real manifest metadata -> selective restore
 * reverts changed settings -> delete removes the entry -> corrupt/Zip-Slip files are isolated.
 */
class BackupLocalStoreTest {
    private val tempDirs = ArrayList<File>()

    private class MemoryPrefs : SharedPreferences {
        val values = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removed = linkedSetOf<String>()
            private var cleared = false
            private fun set(key: String, value: Any?): SharedPreferences.Editor { pending[key] = value; return this }
            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor { pending.remove(key); removed.add(key); return this }
            override fun clear(): SharedPreferences.Editor { pending.clear(); removed.clear(); cleared = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private fun tempDir(tag: String): File =
        Files.createTempDirectory("vhl-$tag-").toFile().also { tempDirs += it }

    @After fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    private fun seed(prefs: MemoryPrefs, privatePrefs: MemoryPrefs) {
        prefs.edit()
            .putInt("visual.theme", 2)
            .putInt("visual.darkMode", 2)
            .putInt("visual.appDarkMode", 1)
            .putInt("ui.backdropMode", 1)
            .putInt("ui.backdropBlur", 80)
            .putInt("ui.backdropTextColor", 1)
            .putInt("ui.screenOrientation", 1)
            .putInt("edit.moveMode", 1)
            .putStringSet("hidden", mutableSetOf("com.example.one/.Main", "com.example.two/.Main"))
            .putInt("cols", 4)
            .putInt("rows", 6)
            // Explicitly enabled weather part must survive; the other 1×1 optional parts
            // have runtime default OFF and must not be turned ON by a backup round-trip.
            .putBoolean("widgets.part.weather.city.visible", true)
            .commit()
        privatePrefs.edit().putString("key.QWEATHER", "secret-qweather-test-key").commit()
    }

    @Test fun createWritesValidArchiveImmediatelyListedWithRealManifestMetadata() {
        val root = tempDir("create")
        val backupDir = File(root, "backups")
        val filesDir = File(root, "files").apply { mkdirs() }
        val prefs = MemoryPrefs(); val privatePrefs = MemoryPrefs()
        seed(prefs, privatePrefs)

        val result = BackupLocalStore.createIn(backupDir, prefs, privatePrefs, filesDir)
        assertTrue(result.ok)
        val entry = requireNotNull(result.entry)
        assertTrue(entry.valid)
        assertTrue("archive must be in the exact managed backup dir", entry.file.parentFile == backupDir)
        assertTrue(entry.file.name.startsWith(BackupLocalStore.PREFIX))
        assertTrue(entry.file.name.endsWith(BackupArchive.EXTENSION))
        assertTrue(entry.sizeBytes > 0)
        assertTrue(entry.timeLabel.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
        assertTrue(entry.fileCount >= 0)
        assertFalse("absent status pref must default to visible status bar", BackupCatalog.defaultValue("status") as Boolean)

        // The metadata comes from the real manifest/leaf catalog, not a fabricated count.
        assertTrue("hidden leaf missing", entry.leafIds.contains("layout.hidden"))
        assertTrue(entry.leafIds.contains("theme.uiBackdrop/ui.backdropMode"))
        assertTrue(entry.leafIds.contains("theme.uiBackdrop/ui.backdropBlur"))
        assertTrue(entry.leafIds.contains("theme.uiBackdrop/ui.backdropTextColor"))
        assertTrue(entry.leafIds.contains("theme.screenOrientation"))
        assertTrue(entry.leafIds.contains("tilefocus.navigation/edit.moveMode"))
        assertTrue(entry.leafIds.size > 100)
        assertTrue(entry.groupIds.contains("layout"))
        assertTrue(entry.groupIds.contains("theme"))
        assertTrue("system-wallpaper leaf must not be part of a permission-free local backup",
            entry.leafIds.none { it.startsWith("wallpaper.system") })

        val listed = BackupLocalStore.listIn(backupDir)
        assertEquals(1, listed.size)
        assertEquals(entry.file.name, listed[0].file.name)
        assertEquals(entry.leafIds, listed[0].leafIds)
        assertEquals(entry.sizeBytes, listed[0].sizeBytes)
        assertEquals(entry.timeLabel, listed[0].timeLabel)

        // No partial temp files remain in the user-visible list.
        assertTrue(backupDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test fun defaultLocalBackupExcludesSensitiveWeatherAndEndpointLeaves() {
        // F2: one-press local backups are app-private now, but can later be exported to any
        // SAF destination; BYOK keys / custom auth headers must not be included by default.
        val sensitiveLeaves = BackupCatalog.allIds.filter { BackupCatalog.leaves[it]?.sensitive == true }
        assertTrue("catalogue must flag the weather secrets", sensitiveLeaves.isNotEmpty())
        assertTrue("default local selection must contain no sensitive leaf",
            BackupLocalStore.defaultSelection.none { BackupCatalog.leaves[it]?.sensitive == true })
        for (leaf in listOf(
            "widgets.weatherApi/wp:host", "widgets.weatherApi/wp:active",
            "widgets.weatherApi/wp:url", "widgets.weatherApi/wp:headers",
            "widgets.weatherKey/wp:key.QWEATHER", "widgets.weatherKey/wp:key.CUSTOM"
        )) {
            assertTrue("$leaf must be sensitive", BackupCatalog.leaves[leaf]?.sensitive == true)
        }
        assertTrue("non-sensitive weather source remains in a local backup",
            "widgets.weatherSource" in BackupLocalStore.defaultSelection)
        assertTrue("non-sensitive weather location remains in a local backup",
            "widgets.weatherLocation/wp:name" in BackupLocalStore.defaultSelection)
        assertTrue("system wallpaper is still excluded", "wallpaper.system" !in BackupLocalStore.defaultSelection)

        val root = tempDir("sensitive-excluded")
        val backupDir = File(root, "backups")
        val filesDir = File(root, "files").apply { mkdirs() }
        val prefs = MemoryPrefs(); val privatePrefs = MemoryPrefs()
        seed(prefs, privatePrefs)
        privatePrefs.edit()
            .putString("host", "devapi.qweather.com")
            .putString("active", "QWEATHER")
            .putString("headers", "Authorization: Bearer secret-header")
            .commit()

        val entry = requireNotNull(BackupLocalStore.createIn(backupDir, prefs, privatePrefs, filesDir).entry)
        assertTrue(entry.valid)
        assertTrue(entry.leafIds.none { BackupCatalog.leaves[it]?.sensitive == true })
        assertTrue("host leaf excluded from local backup", "widgets.weatherApi/wp:host" !in entry.leafIds)
        assertTrue("key leaf excluded from local backup", "widgets.weatherKey/wp:key.QWEATHER" !in entry.leafIds)

        // Prove the BYOK key, custom Authorization header and endpoint host are not in the ZIP.
        val zip = ZipFile(entry.file)
        val settings = try {
            JSONObject(zip.getInputStream(zip.getEntry("settings.json")).use { it.readBytes().toString(Charsets.UTF_8) })
        } finally { zip.close() }
        val weatherPrivate = settings.optJSONObject("weatherPrivate") ?: JSONObject()
        assertFalse("BYOK key must not be exported", weatherPrivate.has("key.QWEATHER"))
        assertFalse("custom Authorization header must not be exported", weatherPrivate.has("headers"))
        assertFalse("QWeather host must not be exported", weatherPrivate.has("host"))
        assertFalse("weather active endpoint must not be exported", weatherPrivate.has("active"))
        assertFalse("raw archive text must not contain the secret",
            entry.file.readBytes().toString(Charsets.ISO_8859_1).contains("secret-qweather-test-key"))
    }

    @Test fun restoreLocalRevertsThemeLayoutHiddenBackdropOrientationAndMoveMode() {
        val root = tempDir("restore")
        val backupDir = File(root, "backups")
        val filesDir = File(root, "files").apply { mkdirs() }
        val prefs = MemoryPrefs(); val privatePrefs = MemoryPrefs()
        seed(prefs, privatePrefs)
        val created = BackupLocalStore.createIn(backupDir, prefs, privatePrefs, filesDir)
        val entry = requireNotNull(created.entry)
        assertTrue(created.ok)

        // Change every family the new restore flow is expected to bring back.
        prefs.edit()
            .putInt("visual.theme", 0)
            .putInt("visual.darkMode", 0)
            .putInt("ui.backdropMode", 0)
            .putInt("ui.backdropBlur", 0)
            .putInt("ui.backdropTextColor", 0)
            .putInt("ui.screenOrientation", 2)
            .putInt("edit.moveMode", 0)
            .putBoolean("status", true) // simulate the old bad default / user-changed value
            .putBoolean("widgets.part.weather.status.visible", true) // simulate the old bad default
            .putBoolean("widgets.part.weather.details.visible", true)
            .putBoolean("widgets.part.weather.forecast.visible", true)
            .putStringSet("hidden", mutableSetOf("changed.app/.Only"))
            .putInt("cols", 8)
            .putInt("rows", 8)
            .commit()
        privatePrefs.edit().putString("key.QWEATHER", "changed-key").commit()

        val selected = entry.leafIds.toSet()
        val restored = BackupArchive.restoreLocal(entry.file, prefs, privatePrefs, selected, filesDir)
        assertFalse(restored.legacy)
        assertTrue(restored.fields > 0)

        assertEquals("restored theme", 2, prefs.getInt("visual.theme", -1))
        assertEquals("restored home polarity", 2, prefs.getInt("visual.darkMode", -1))
        assertEquals("restored app UI polarity", 1, prefs.getInt("visual.appDarkMode", -1))
        assertEquals("restored backdrop mode", 1, prefs.getInt("ui.backdropMode", -1))
        assertEquals("restored backdrop blur", 80, prefs.getInt("ui.backdropBlur", -1))
        assertEquals("restored backdrop text polarity", 1, prefs.getInt("ui.backdropTextColor", -1))
        assertEquals("restored orientation", 1, prefs.getInt("ui.screenOrientation", -1))
        assertEquals("restored tile placement mode", 1, prefs.getInt("edit.moveMode", -1))
        assertFalse("restored status bar preference must match the archived visible default", prefs.getBoolean("status", true))
        assertTrue("explicit weather part visibility must survive", prefs.getBoolean("widgets.part.weather.city.visible", false))
        assertFalse("1x1 weather optional part must stay hidden by default", prefs.getBoolean("widgets.part.weather.status.visible", false))
        assertFalse("1x1 weather optional part must stay hidden by default", prefs.getBoolean("widgets.part.weather.details.visible", false))
        assertFalse("1x1 weather optional part must stay hidden by default", prefs.getBoolean("widgets.part.weather.forecast.visible", false))
        assertEquals(mutableSetOf("com.example.one/.Main", "com.example.two/.Main"),
            prefs.getStringSet("hidden", mutableSetOf<String>()))
        assertEquals("restored layout cols", 4, prefs.getInt("cols", -1))
        assertEquals("restored layout rows", 6, prefs.getInt("rows", -1))
        // F2: a default local backup excludes sensitive BYOK leaves, so restore must leave the
        // current key untouched instead of bringing the archived secret back.
        assertEquals("local restore must not re-introduce an unselected BYOK key",
            "changed-key", privatePrefs.getString("key.QWEATHER", null))
    }

    @Test fun deleteRemovesEntryFromEnumeration() {
        val root = tempDir("delete")
        val backupDir = File(root, "backups")
        val filesDir = File(root, "files").apply { mkdirs() }
        val prefs = MemoryPrefs(); val privatePrefs = MemoryPrefs()
        seed(prefs, privatePrefs)
        val entry = requireNotNull(BackupLocalStore.createIn(backupDir, prefs, privatePrefs, filesDir).entry)
        assertTrue(entry.file.exists())
        assertTrue(BackupLocalStore.delete(entry))
        assertFalse(entry.file.exists())
        assertTrue(BackupLocalStore.listIn(backupDir).isEmpty())
    }

    @Test fun corruptAndZipSlipArchivesAreRejectedSafelyWithoutTouchingPrefsOrFiles() {
        val root = tempDir("corrupt")
        val backupDir = File(root, "backups").apply { mkdirs() }
        val filesDir = File(root, "files").apply { mkdirs() }
        val prefs = MemoryPrefs(); val privatePrefs = MemoryPrefs()
        seed(prefs, privatePrefs)

        val broken = File(backupDir, "broken.vhlbackup").apply { writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04, 1, 2, 3)) }
        val slip = File(backupDir, "slip.vhlbackup")
        ZipOutputStream(FileOutputStream(slip)).use { zip ->
            zip.putNextEntry(ZipEntry("../escape.vhlbackup-test"))
            zip.write("escaped".toByteArray())
            zip.closeEntry()
        }

        val listed = BackupLocalStore.listIn(backupDir)
        assertEquals(2, listed.size)
        assertTrue(listed.all { !it.valid })
        assertTrue(listed.any { it.file == broken })
        assertTrue(listed.any { it.file == slip })
        assertFalse("zip-slip payload must never be written", File(root.parentFile, "escape.vhlbackup-test").exists())
        assertFalse(File(backupDir, "escape.vhlbackup-test").exists())

        // The full restore rejects both bad archives without changing any preference.
        val before = prefs.getAll().toMap()
        for (bad in listOf(broken, slip)) {
            val failed = runCatching {
                BackupArchive.restoreLocal(bad, prefs, privatePrefs, setOf("layout.hidden"), filesDir)
            }.isFailure
            assertTrue("corrupt archive must be rejected: ${bad.name}", failed)
        }
        assertEquals(before, prefs.getAll().toMap())
        assertFalse(File(root, "escape.vhlbackup-test").exists())
    }
}
