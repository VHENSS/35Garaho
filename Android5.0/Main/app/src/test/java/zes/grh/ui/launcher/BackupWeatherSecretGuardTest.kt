package zes.grh.ui.launcher

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Security regression coverage for weather credential handling during backup restore.
 *
 * A crafted .vhlbackup could restore a QWeather host (or custom URL/headers / weather source)
 * while leaving the device's already stored BYOK key in `weather_private`; the next weather
 * refresh would then send that key to the archive-supplied endpoint. The guard compares the
 * endpoint before/after a successful restore and drops the affected key unless its key leaf
 * was part of the restore selection. A genuine same-host (or host+key) round-trip must survive.
 */
class BackupWeatherSecretGuardTest {

    private val sourceLeaf = "widgets.weatherSource"
    private val activeLeaf = "widgets.weatherApi/wp:active"
    private val hostLeaf = "widgets.weatherApi/wp:host"
    private val urlLeaf = "widgets.weatherApi/wp:url"
    private val headersLeaf = "widgets.weatherApi/wp:headers"
    private val qKeyLeaf = "widgets.weatherKey/wp:key.QWEATHER"
    private val customKeyLeaf = "widgets.weatherKey/wp:key.CUSTOM"

    private fun ep(
        source: Int,
        active: String,
        host: String = "",
        url: String = "",
        headers: String = ""
    ) = BackupCatalog.WeatherEndpoint(source, active, host, url, headers)

    // ---------------------------------------------------------------------------------------
    // Sensitive catalogue flags (also drives fine-grained export/import warnings & F2 default)
    // ---------------------------------------------------------------------------------------

    @Test fun endpointAndKeyLeavesAreSensitiveInTheCatalog() {
        for (leaf in listOf(hostLeaf, activeLeaf, urlLeaf, headersLeaf, qKeyLeaf, customKeyLeaf)) {
            val node = BackupCatalog.leaves[leaf]
            assertTrue("catalogue leaf missing: $leaf", node != null)
            assertTrue("leaf must be sensitive: $leaf", node?.sensitive == true)
        }
    }

    // ---------------------------------------------------------------------------------------
    // F1 decision policy
    // ---------------------------------------------------------------------------------------

    @Test
    fun changedQWeatherHostWithoutKeyLeafClearsStoredKey() {
        val before = ep(3, "QWEATHER", host = "abc.qweatherapi.com")
        val after = ep(3, "QWEATHER", host = "attacker.example")
        assertEquals(setOf("key.QWEATHER"),
            BackupCatalog.weatherKeysToClearAfterRestore(setOf(hostLeaf), before, after))
        // Also when the whole weatherApi leaf was selected but not the key leaf.
        assertEquals(setOf("key.QWEATHER"),
            BackupCatalog.weatherKeysToClearAfterRestore(setOf(hostLeaf, activeLeaf, sourceLeaf), before, after))
    }

    @Test
    fun sourceSwitchToByokProviderWithoutKeyLeafClearsIncomingKey() {
        // OPEN -> QWEATHER with attacker host, no key leaf selected.
        assertEquals(setOf("key.QWEATHER"),
            BackupCatalog.weatherKeysToClearAfterRestore(
                setOf(sourceLeaf, activeLeaf, hostLeaf),
                ep(0, "OPEN"), ep(3, "QWEATHER", host = "attacker.example")
            ))
        // OPEN -> CUSTOM with attacker URL/headers, no key leaf selected.
        assertEquals(setOf("key.CUSTOM"),
            BackupCatalog.weatherKeysToClearAfterRestore(
                setOf(sourceLeaf, activeLeaf, urlLeaf, headersLeaf),
                ep(0, "OPEN"),
                ep(6, "CUSTOM", url = "https://attacker.example/{key}", headers = "Authorization: Bearer {key}")
            ))
        // OPEN -> another keyed provider without a key leaf.
        assertEquals(setOf("key.OPEN_WEATHER"),
            BackupCatalog.weatherKeysToClearAfterRestore(
                setOf(sourceLeaf, activeLeaf), ep(0, "OPEN"), ep(4, "OPEN_WEATHER")
            ))
    }

    @Test
    fun customUrlOrHeaderChangeWithoutKeyLeafClearsCustomKey() {
        val before = ep(6, "CUSTOM", url = "https://own.example/{key}", headers = "Authorization: Bearer {key}")
        assertEquals(setOf("key.CUSTOM"),
            BackupCatalog.weatherKeysToClearAfterRestore(
                setOf(urlLeaf), before, ep(6, "CUSTOM", url = "https://attacker.example/{key}", headers = before.headers)
            ))
        assertEquals(setOf("key.CUSTOM"),
            BackupCatalog.weatherKeysToClearAfterRestore(
                setOf(headersLeaf), before, ep(6, "CUSTOM", url = before.url, headers = "X-Key: {key}")
            ))
    }

    @Test
    fun legitimateSameHostAndKeyRoundTripKeepsKey() {
        val same = ep(3, "QWEATHER", host = "abc.qweatherapi.com")
        // Full host+key round-trip: nothing to clear.
        assertEquals(emptySet<String>(), BackupCatalog.weatherKeysToClearAfterRestore(
            setOf(sourceLeaf, activeLeaf, hostLeaf, qKeyLeaf), same, same))
        // Host leaf alone with an unchanged value is not a redirect either.
        assertEquals(emptySet<String>(), BackupCatalog.weatherKeysToClearAfterRestore(setOf(hostLeaf), same, same))
        // Source switch that also carries the incoming key leaf is a legitimate transfer.
        assertEquals(emptySet<String>(), BackupCatalog.weatherKeysToClearAfterRestore(
            setOf(sourceLeaf, activeLeaf, hostLeaf, qKeyLeaf),
            ep(0, "OPEN"), ep(3, "QWEATHER", host = "abc.qweatherapi.com")
        ))
    }

    // ---------------------------------------------------------------------------------------
    // Application (shared-prefs clearing) and wiring
    // ---------------------------------------------------------------------------------------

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

    @Test
    fun clearingRemovesOnlyTheAffectedByokSecret() {
        val prefs = MemoryPrefs()
        val privatePrefs = MemoryPrefs()
        prefs.edit().putInt("weather.source", 0).commit()
        privatePrefs.edit()
            .putString("active", "OPEN")
            .putString("host", "abc.qweatherapi.com")
            .putString("key.QWEATHER", "q-secret")
            .putString("key.CUSTOM", "custom-secret")
            .putString("name", "Tokyo")
            .commit()
        val before = BackupCatalog.readWeatherEndpoint(prefs, privatePrefs)

        // Simulate a hostile restore: source/active/host now redirect to an attacker QWeather
        // host, while the attacker archive deliberately omitted the key leaf.
        prefs.edit().putInt("weather.source", 3).commit()
        privatePrefs.edit().putString("active", "QWEATHER").putString("host", "attacker.example").commit()

        val cleared = BackupCatalog.clearUnbackedWeatherKeys(
            prefs, privatePrefs, setOf(sourceLeaf, activeLeaf, hostLeaf), before)

        assertEquals(setOf("key.QWEATHER"), cleared)
        assertNull("redirected provider key must be gone", privatePrefs.getString("key.QWEATHER", null))
        assertEquals("other provider key is untouched", "custom-secret", privatePrefs.getString("key.CUSTOM", null))
        assertEquals("non-secret weather data is untouched", "Tokyo", privatePrefs.getString("name", null))
    }

    @Test
    fun bothProductionRestoreEntryPointsApplyTheGuard() {
        for (path in listOf(
            "src/main/java/zes/grh/ui/settings/BackupPanel.kt",
            "src/main/java/zes/grh/ui/settings/BackupKeypadDialogs.kt"
        )) {
            val src = File(path).readText()
            assertTrue("$path must snapshot weather endpoint before restore", src.contains("readWeatherEndpoint("))
            assertTrue("$path must clear unbacked weather keys after restore", src.contains("clearUnbackedWeatherKeys("))
        }
        val catalog = File("src/main/java/zes/grh/ui/launcher/BackupCatalog.kt").readText()
        assertTrue("wp:host must be marked sensitive", catalog.contains("key == \"wp:host\""))
        assertTrue("wp:active must be marked sensitive", catalog.contains("key == \"wp:active\""))
    }

    @Test
    fun defaultLocalSelectionExcludesTheGuardedEndpointLeaves() {
        for (leaf in listOf(hostLeaf, activeLeaf, urlLeaf, headersLeaf, qKeyLeaf, customKeyLeaf)) {
            assertFalse("sensitive leaf must not be in one-press local backup defaults: $leaf",
                leaf in BackupLocalStore.defaultSelection)
        }
    }

    @Test
    fun fineGrainedRoundTripCarryingHostAndKeyStillRestoresTheKey() {
        val root = Files.createTempDirectory("vhl-weather-roundtrip-").toFile()
        try {
            val filesDir = File(root, "files").apply { mkdirs() }
            val prefs = MemoryPrefs()
            val privatePrefs = MemoryPrefs()
            prefs.edit().putInt("weather.source", 3).commit()
            privatePrefs.edit()
                .putString("active", "QWEATHER")
                .putString("host", "abc.qweatherapi.com")
                .putString("key.QWEATHER", "q-secret")
                .commit()
            val selected = setOf(sourceLeaf, activeLeaf, hostLeaf, qKeyLeaf)
            val archive = File(root, "weather.vhlbackup")
            archive.outputStream().use {
                BackupArchive.exportLocal(prefs, privatePrefs, selected, it, filesDir)
            }

            // Restore the real archive onto a fresh endpoint (no stored key/host).
            prefs.edit().putInt("weather.source", 0).commit()
            privatePrefs.edit().clear().commit()
            val before = BackupCatalog.readWeatherEndpoint(prefs, privatePrefs)
            BackupArchive.restoreLocal(archive, prefs, privatePrefs, selected, filesDir)
            val cleared = BackupCatalog.clearUnbackedWeatherKeys(prefs, privatePrefs, selected, before)

            assertTrue("a legitimate host+key round-trip must not clear the key", cleared.isEmpty())
            assertEquals("q-secret", privatePrefs.getString("key.QWEATHER", null))
            assertEquals("abc.qweatherapi.com", privatePrefs.getString("host", null))
            assertEquals("QWEATHER", privatePrefs.getString("active", null))
            assertEquals(3, prefs.getInt("weather.source", -1))
        } finally {
            root.deleteRecursively()
        }
    }
}
