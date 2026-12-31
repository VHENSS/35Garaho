package zes.grh.core.systembars

import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.garaho.SettingsModel
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies screen orientation lock across all 6 DeviceType profiles, BackupCatalog,
 * and Activities, plus 14-locale parity for orientation and related settings string keys.
 */
class OrientationPolicyHelperTest {

    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(k: String?, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String?, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? MutableSet<String>) ?: d
        override fun getInt(k: String?, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String?, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String?, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String?, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String?): Boolean = k in map
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = linkedSetOf<String>()
            override fun putString(k: String?, v: String?) = apply { if (k != null) pending[k] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) pending[k] = v }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) pending[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) pending[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) pending[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) pending[k] = v }
            override fun remove(k: String?) = apply { if (k != null) removals.add(k) }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { removals.forEach { map.remove(it) }; map.putAll(pending) }
        }
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    @Test
    fun prefPersistenceStepAndActivityOrientationMappingAreExact() {
        val prefs = MemoryPrefs()
        // Absent key (fresh install / old backup without a value) -> factory default PORTRAIT.
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.DEFAULT)
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.read(prefs))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, OrientationPolicyHelper.activityOrientationFor(OrientationPolicyHelper.AUTO))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, OrientationPolicyHelper.activityOrientationFor(OrientationPolicyHelper.PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, OrientationPolicyHelper.activityOrientationFor(OrientationPolicyHelper.LANDSCAPE))

        // Cycle over the three modes from the fresh default: PORTRAIT -> LANDSCAPE -> AUTO -> PORTRAIT.
        assertEquals(OrientationPolicyHelper.LANDSCAPE, OrientationPolicyHelper.next(prefs, 1))
        assertEquals(OrientationPolicyHelper.LANDSCAPE, OrientationPolicyHelper.read(prefs))
        assertEquals(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.next(prefs, 1))
        assertEquals(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.read(prefs))
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.next(prefs, 1))
        assertEquals(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.next(prefs, -1))

        // Corrupt persisted value safely falls back to the new factory default (PORTRAIT).
        prefs.edit().putInt(OrientationPolicyHelper.KEY_ORIENTATION, 99).apply()
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.read(prefs))
    }

    @Test
    fun absentKeyIsPortraitAndExplicitAutoAndLandscapeArePreserved() {
        val prefs = MemoryPrefs()
        assertFalse("fresh prefs must not contain the orientation key", prefs.contains(OrientationPolicyHelper.KEY_ORIENTATION))
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.read(prefs))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            OrientationPolicyHelper.activityOrientationFor(OrientationPolicyHelper.read(prefs)))

        // An explicitly saved AUTO (0) must survive read/apply and stay unspecified — never be
        // rewritten to the new default PORTRAIT.
        prefs.edit().putInt(OrientationPolicyHelper.KEY_ORIENTATION, OrientationPolicyHelper.AUTO).apply()
        assertEquals(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.read(prefs))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            OrientationPolicyHelper.activityOrientationFor(OrientationPolicyHelper.read(prefs)))
        // Explicit LANDSCAPE is likewise preserved.
        prefs.edit().putInt(OrientationPolicyHelper.KEY_ORIENTATION, OrientationPolicyHelper.LANDSCAPE).apply()
        assertEquals(OrientationPolicyHelper.LANDSCAPE, OrientationPolicyHelper.read(prefs))

        // All three modes remain selectable via write()/next(); the default only changes absence.
        for (mode in listOf(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.LANDSCAPE)) {
            assertEquals(mode, OrientationPolicyHelper.write(prefs, mode))
            assertEquals(mode, OrientationPolicyHelper.read(prefs))
        }
        prefs.edit().clear().apply()
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.read(prefs))
    }

    @Test
    fun explicitOrientationSurvivesBackupAndCatalogDefaultIsPortrait() {
        // BackupCatalog.defaultValue() must delegate to OrientationPolicyHelper.DEFAULT so the
        // restored/imported default follows the new factory default (no literal 0 elsewhere).
        assertEquals(OrientationPolicyHelper.PORTRAIT, BackupCatalog.defaultValue(OrientationPolicyHelper.KEY_ORIENTATION))

        // Explicit values (including 0 = AUTO and 2 = LANDSCAPE) must round-trip through .vhlbackup
        // unchanged; restore must not coerce them to the new default.
        for (mode in listOf(OrientationPolicyHelper.AUTO, OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.LANDSCAPE)) {
            val restored = Backup.decode(
                Backup.encode(mapOf(OrientationPolicyHelper.KEY_ORIENTATION to mode, "tiles" to "[]"))
            )
            assertEquals("explicit orientation $mode must survive .vhlbackup", mode, restored[OrientationPolicyHelper.KEY_ORIENTATION])
        }
        // An old backup that omitted the value does not invent one on decode; a restore keeps
        // whatever the device has (fresh device -> absent -> PORTRAIT by read()).
        val absent = Backup.decode(Backup.encode(mapOf("tiles" to "[]")))
        assertFalse(absent.containsKey(OrientationPolicyHelper.KEY_ORIENTATION))
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.read(MemoryPrefs()))
    }

    @Test
    fun orientationRowIsVisibleAcrossAllSixDeviceProfilesAndBackedUp() {
        val prefs = MemoryPrefs()
        for (type in DeviceType.values()) {
            DeviceTypePolicy.apply(prefs, type)
            assertTrue(
                "ui_screen_orientation must stay visible for DeviceType.$type",
                SettingsModel.isExpertRowVisible(prefs, "ui_screen_orientation")
            )
        }
        val allCatalogKeys = BackupCatalog.desktopFields(BackupCatalog.allIds)
        assertTrue(OrientationPolicyHelper.KEY_ORIENTATION in allCatalogKeys)

        val homeSrc = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        assertTrue(homeSrc.contains("OrientationPolicyHelper.apply(this, p)"))
        val blackSrc = File("src/main/java/zes/grh/garaho/BlackScreenActivity.kt").readText()
        assertTrue(blackSrc.contains("OrientationPolicyHelper.apply("))
    }

    @Test
    fun allFourteenLocalesCarryBackdropAndOrientationKeysAndCleanLanguageTitle() {
        val resRoot = File("src/main/res")
        val localeDirs = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .filter { File(it, "garaho_settings_v2.xml").isFile }
        assertEquals("expected all 14 locale directories", 14, localeDirs.size)

        val requiredSettingsKeys = listOf(
            "settings_v2_ui_backdrop_mode",
            "settings_v2_backdrop_mode_solid",
            "settings_v2_backdrop_mode_follow_home",
            "settings_v2_ui_backdrop_blur",
            "settings_v2_ui_backdrop_text_color",
            "settings_v2_backdrop_text_black",
            "settings_v2_backdrop_text_white",
            "settings_v2_screen_orientation",
            "settings_v2_orientation_auto",
            "settings_v2_orientation_portrait",
            "settings_v2_orientation_landscape"
        )
        val requiredUiKeys = listOf(
            "icon_pack_search_hint",
            "icon_pack_search_empty",
            "icon_pack_search_clear"
        )

        fun readStrings(file: File): Map<String, String> {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.documentElement.childNodes
            val out = linkedMapOf<String, String>()
            for (i in 0 until nodes.length) {
                val n = nodes.item(i)
                if (n.nodeName == "string") {
                    out[n.attributes.getNamedItem("name").nodeValue] = n.textContent
                }
            }
            return out
        }

        for (dir in localeDirs) {
            val s2 = readStrings(File(dir, "garaho_settings_v2.xml"))
            for (k in requiredSettingsKeys) {
                assertTrue("${dir.name}/garaho_settings_v2.xml missing $k", !s2[k].isNullOrBlank())
            }
            assertFalse("${dir.name} must not keep retired settings_v2_sys_diagnostics", "settings_v2_sys_diagnostics" in s2)
            assertFalse("${dir.name} must not keep retired settings_v2_option_picker_popup", "settings_v2_option_picker_popup" in s2)

            val ui = readStrings(File(dir, "garaho_ui_strings.xml"))
            val combined = s2 + ui
            for (k in requiredUiKeys) {
                assertTrue("${dir.name} missing $k", !combined[k].isNullOrBlank())
            }
            val langTitle = ui["gui_s_183"].orEmpty()
            assertFalse("${dir.name} gui_s_183 must not include '14'", langTitle.contains("14"))
        }
    }

    @Test
    fun api36LargeScreensIgnoreRequestedOrientationWhilePhonesAndTarget35StayUnchanged() {
        // Android 16 (API 36) + target 36: large screens (smallest width >= 600dp) ignore it.
        assertTrue(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 600, 36))
        assertTrue(OrientationPolicyHelper.isRequestedOrientationIgnored(37, 840, 36))
        assertTrue(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 600, 37))
        // Phones (and widths just under the threshold) keep the current behaviour.
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 599, 36))
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 411, 36))
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 320, 36))
        // Before API 36, and while targetSdk is still 35, the request is still honoured.
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(35, 600, 36))
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(36, 600, 35))
        assertFalse(OrientationPolicyHelper.isRequestedOrientationIgnored(34, 800, 34))
        assertEquals(600, OrientationPolicyHelper.LARGE_SCREEN_SW_DP)
    }

    @Test
    fun applyModeSkipsTheNoOpApi36LargeScreenRequestAndKeepsTheCrashGuard() {
        val src = File("src/main/java/zes/grh/core/systembars/OrientationPolicyHelper.kt").readText()
        assertTrue("applyMode must consult the API 36 large-screen policy",
            src.contains("isRequestedOrientationIgnored("))
        assertTrue(src.contains("smallestScreenWidthDp"))
        assertTrue(src.contains("targetSdkVersion"))
        assertTrue("the API 26 IllegalStateException guard must stay", src.contains("runCatching"))
        assertTrue(src.contains("activity.requestedOrientation = target"))
    }
}
