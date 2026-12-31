package zes.grh.core.theme

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.garaho.FactoryDefaults
import zes.grh.garaho.SettingsModel
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM contract for the MD2 App-UI accent palette after decoupling it from the Home /
 * App Drawer tile accent:
 *  - 8 Pixel-style Light/Dark presets, MD2 Cobalt Blue default (#1A73E8 / #8AB4F8), stored in
 *    its own `ui.accent` / `ui.accentDark` pair.
 *  - Home / Drawer / Focus Frame keep the legacy `visual.accent` (historical Steel Blue
 *    #5482B8 default); UiAccent never reads or writes it.
 *  - Old archives without `ui.accent` migrate the legacy shared accent once on decode; new
 *    archives keep both accents independent.
 *  - 14-locale names and the Settings / Backup wiring.
 */
class UiAccentTest {
    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? Set<String>)?.toMutableSet() ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    private val light = intArrayOf(
        0xFF1A73E8.toInt(), 0xFF2D3136.toInt(), 0xFF007B83.toInt(), 0xFF1E8E3E.toInt(),
        0xFF3F51B5.toInt(), 0xFF9C3D86.toInt(), 0xFFB05A3B.toInt(), 0xFF7B46B8.toInt()
    )
    private val dark = intArrayOf(
        0xFF8AB4F8.toInt(), 0xFFD2D6DC.toInt(), 0xFF78D9EC.toInt(), 0xFF81C995.toInt(),
        0xFF9FA8DA.toInt(), 0xFFE1A1D1.toInt(), 0xFFE6A98F.toInt(), 0xFFC5A3ED.toInt()
    )

    @Test fun eightPresetsMatchTheBriefWithCobaltBlueDefault() {
        assertEquals(8, UiAccent.PRESETS.size)
        assertEquals(light.toList(), UiAccent.lightColors.toList())
        assertEquals(dark.toList(), UiAccent.darkColors.toList())
        for (i in UiAccent.PRESETS.indices) {
            val p = UiAccent.PRESETS[i]
            assertEquals(light[i], p.light)
            assertEquals(dark[i], p.dark)
            assertEquals(0xFF, p.light ushr 24)
            assertEquals(0xFF, p.dark ushr 24)
            assertTrue(p.id.isNotBlank())
            assertTrue(p.nameKey.startsWith("accent_preset_"))
            assertTrue("dark member should be brighter than light member", DialogFocus.luminance(p.dark) > DialogFocus.luminance(p.light))
            assertTrue("dark member readable on #121212", DialogFocus.contrastRatio(p.dark, 0xFF121212.toInt()) >= 4.5)
        }
        assertEquals(8, UiAccent.PRESETS.map { it.id }.toSet().size)
        assertEquals(8, UiAccent.nameKeys.toSet().size)
        assertEquals(listOf("cobalt", "graphite", "turquoise", "forest", "dusk_indigo", "mist_orchid", "warm_terracotta", "quiet_violet"), UiAccent.PRESETS.map { it.id })
        assertEquals("cobalt", UiAccent.PRESETS[0].id)
        assertEquals(0xFF1A73E8.toInt(), UiAccent.DEFAULT_LIGHT)
        assertEquals(0xFF8AB4F8.toInt(), UiAccent.DEFAULT_DARK)
        assertEquals(UiAccent.DEFAULT_LIGHT, UiAccent.PRESETS[0].light)
        assertEquals(UiAccent.DEFAULT_DARK, UiAccent.PRESETS[0].dark)
        // FactoryDefaults carries the split defaults: Cobalt for App UI, Steel Blue for tiles.
        assertEquals(UiAccent.DEFAULT_LIGHT, FactoryDefaults.UI_ACCENT_LIGHT)
        assertEquals(UiAccent.DEFAULT_DARK, FactoryDefaults.UI_ACCENT_DARK)
        assertEquals(0xFF5482B8.toInt(), FactoryDefaults.ACCENT_COLOR)
    }

    @Test fun freshPrefsUseCobaltForBothPolaritiesAndWriteUiKeysOnly() {
        val p = MemoryPrefs()
        assertEquals(0xFF1A73E8.toInt(), UiAccent.light(p))
        assertEquals(0xFF8AB4F8.toInt(), UiAccent.storedDark(p))
        assertEquals(0, UiAccent.selectedPreset(p))
        assertEquals("accent_preset_cobalt", UiAccent.nameKey(p))
        assertEquals(0xFF1A73E8.toInt(), UiAccent.effective(p, dark = false))
        assertEquals(0xFF8AB4F8.toInt(), UiAccent.effective(p, dark = true))
        assertEquals(0xFF1A73E8.toInt(), UiAccent.effectiveForSurface(p, 0xFFFFFFFF.toInt()))
        assertEquals(0xFF8AB4F8.toInt(), UiAccent.effectiveForSurface(p, 0xFF121212.toInt()))
        assertEquals(0xFF1A73E8.toInt(), UiAccent.forSurface(p, 0xFFFFFFFF.toInt()))
        assertEquals(0xFF8AB4F8.toInt(), UiAccent.forSurface(p, 0xFF121212.toInt()))
        // Nothing is written just by reading.
        assertFalse(p.contains("ui.accent"))
        assertFalse(p.contains("ui.accentDark"))
        assertFalse("UiAccent must never touch the tile accent keys", p.contains("visual.accent") || p.contains("visual.accentDark"))
    }

    @Test fun selectingEachPresetPersistsItsAuthoredLightAndDarkPairInUiKeys() {
        for (i in UiAccent.PRESETS.indices) {
            val p = MemoryPrefs()
            assertEquals(light[i], UiAccent.setPreset(p, i))
            assertEquals(light[i], p.getInt("ui.accent", 0))
            assertEquals(dark[i], p.getInt("ui.accentDark", 0))
            assertEquals(i, UiAccent.selectedPreset(p))
            assertEquals(UiAccent.PRESETS[i].nameKey, UiAccent.nameKey(p))
            assertEquals(light[i], UiAccent.effective(p, false))
            assertEquals(dark[i], UiAccent.effective(p, true))
            assertEquals(light[i], UiAccent.effectiveForSurface(p, 0xFFFFFFFF.toInt()))
            assertEquals(dark[i], UiAccent.effectiveForSurface(p, 0xFF121212.toInt()))
            assertFalse("UI presets must not write visual.accent", p.contains("visual.accent"))
            assertFalse("UI presets must not write visual.accentDark", p.contains("visual.accentDark"))
            // forSurface keeps the authored Light value whenever it already meets 4.5:1; the
            // darker Forest Light is contrast-guarded instead of rendered unreadable on white.
            val safeLight = UiAccent.forSurface(p, 0xFFFFFFFF.toInt())
            assertTrue(DialogFocus.contrastRatio(safeLight, 0xFFFFFFFF.toInt()) >= 4.5)
            if (DialogFocus.contrastRatio(light[i], 0xFFFFFFFF.toInt()) >= 4.5) assertEquals(light[i], safeLight)
            assertEquals(dark[i], UiAccent.forSurface(p, 0xFF121212.toInt()))
        }
    }

    @Test fun nextCyclesAllEightPresetsAndWrapsBothDirections() {
        val p = MemoryPrefs()
        assertEquals(light[1], UiAccent.next(p, 1))
        assertEquals(dark[1], p.getInt("ui.accentDark", 0))
        for (expected in 2..7) assertEquals(light[expected], UiAccent.next(p, 1))
        assertEquals(light[0], UiAccent.next(p, 1))
        assertEquals(dark[0], p.getInt("ui.accentDark", 0))
        assertEquals(light[7], UiAccent.next(p, -1))
        assertEquals(dark[7], p.getInt("ui.accentDark", 0))
        // Custom colours step onto an end preset instead of leaving the pair unset.
        val q = MemoryPrefs()
        UiAccent.setAccent(q, 0xFF123456.toInt())
        assertEquals(-1, UiAccent.selectedPreset(q))
        assertEquals(light[0], UiAccent.next(q, 1))
        assertEquals(dark[0], UiAccent.effective(q, true))
        UiAccent.setAccent(q, 0xFF123456.toInt())
        assertEquals(light[7], UiAccent.next(q, -1))
        assertEquals(dark[7], q.getInt("ui.accentDark", 0))
        assertFalse(q.contains("visual.accent"))
    }

    @Test fun customAccentPersistsUiKeysAndDerivesReadableDarkTwin() {
        val p = MemoryPrefs()
        assertEquals(0xFF123456.toInt(), UiAccent.setAccent(p, 0x123456))
        assertEquals(0xFF123456.toInt(), p.getInt("ui.accent", 0))
        assertEquals(-1, UiAccent.selectedPreset(p))
        assertEquals("settings_v2_custom", UiAccent.nameKey(p))
        assertEquals(0xFF123456.toInt(), UiAccent.effective(p, false))
        val derived = UiAccent.effective(p, true)
        assertEquals(UiAccent.darkFor(0xFF123456.toInt()), derived)
        assertEquals(derived, p.getInt("ui.accentDark", 0))
        assertNotEquals(0xFF123456.toInt(), derived)
        assertTrue("derived dark accent readable on #121212", DialogFocus.contrastRatio(derived, 0xFF121212.toInt()) >= 4.5)
        assertTrue("derived dark accent brighter than light twin", DialogFocus.luminance(derived) > DialogFocus.luminance(0xFF123456.toInt()))
        assertTrue(DialogFocus.contrastRatio(UiAccent.forSurface(p, 0xFFFFFFFF.toInt()), 0xFFFFFFFF.toInt()) >= 4.5)
        assertFalse(p.contains("visual.accent") || p.contains("visual.accentDark"))
    }

    @Test fun legacySharedAccentKeysAreNeverReadOrWrittenByUiAccent() {
        // Before the split `visual.accent` was shared by the App UI and Home. It is now the
        // tile accent only; UiAccent must ignore it and default to Cobalt.
        val legacy = MemoryPrefs()
        legacy.edit().putInt("visual.accent", 0xFF123456.toInt())
            .putInt("visual.accentDark", 0xFF654321.toInt()).apply()
        assertEquals(UiAccent.DEFAULT_LIGHT, UiAccent.light(legacy))
        assertEquals(UiAccent.DEFAULT_DARK, UiAccent.storedDark(legacy))
        assertEquals(0, UiAccent.selectedPreset(legacy))
        assertEquals("accent_preset_cobalt", UiAccent.nameKey(legacy))
        assertEquals(UiAccent.DEFAULT_LIGHT, UiAccent.effective(legacy, false))
        assertEquals(UiAccent.DEFAULT_DARK, UiAccent.effective(legacy, true))
        assertEquals(UiAccent.DEFAULT_LIGHT, UiAccent.forSurface(legacy, 0xFFFFFFFF.toInt()))
        // Selecting a UI preset leaves the tile accent pair exactly as it was.
        UiAccent.setPreset(legacy, 2)
        assertEquals(0xFF123456.toInt(), legacy.getInt("visual.accent", 0))
        assertEquals(0xFF654321.toInt(), legacy.getInt("visual.accentDark", 0))
        assertEquals(UiAccent.PRESETS[2].light, UiAccent.light(legacy))
    }

    @Test fun presetLightWinsOverAStaleStoredDarkMirror() {
        val p = MemoryPrefs()
        UiAccent.setPreset(p, 3) // Forest #1E8E3E / #81C995
        p.edit().putInt("ui.accentDark", 0xFF123456.toInt()).apply()
        assertEquals(0xFF81C995.toInt(), UiAccent.effective(p, true))
        assertEquals(0xFF81C995.toInt(), UiAccent.forSurface(p, 0xFF121212.toInt()))
    }

    @Test fun presetPreservingSetAccentAndContrastGuardOnLightSurface() {
        val p = MemoryPrefs()
        assertEquals(0xFF1A73E8.toInt(), UiAccent.setAccent(p, 0xFF1A73E8.toInt()))
        assertEquals(0xFF8AB4F8.toInt(), p.getInt("ui.accentDark", 0))
        assertEquals(0, UiAccent.selectedPreset(p))
        // Forest Light is 4.21:1 on white: forSurface enforces the 4.5:1 UI guard instead of
        // rendering an unreadable accent, while the authored palette value remains untouched.
        val forest = UiAccent.PRESETS[3]
        assertEquals(0xFF1A73E8.toInt(), UiAccent.effective(p, false))
        UiAccent.setPreset(p, 3)
        assertEquals(0xFF1E8E3E.toInt(), UiAccent.effective(p, false))
        val safe = UiAccent.forSurface(p, 0xFFFFFFFF.toInt())
        assertTrue(DialogFocus.contrastRatio(safe, 0xFFFFFFFF.toInt()) >= 4.5)
        assertEquals(forest.dark, UiAccent.forSurface(p, 0xFF121212.toInt()))
        assertEquals(UiAccent.PRESETS[3].light, UiAccent.effective(p, false))
    }

    @Test fun homeTileAccentStaysOnVisualKeyWithHistoricalSteelBlueDefault() {
        val p = MemoryPrefs()
        assertEquals("historical Home accent default", 0xFF5482B8.toInt(), SettingsModel.visualAccent(p))
        assertEquals(0xFF5482B8.toInt(), SettingsModel.DEFAULT_VISUAL_ACCENT)
        assertEquals("visual.accent", SettingsModel.KEY_VISUAL_ACCENT)
        assertEquals("visual.accentDark", SettingsModel.KEY_VISUAL_ACCENT_DARK)
        // Changing the App-UI accent never changes the Home/Drawer accent.
        UiAccent.setPreset(p, 1)
        assertFalse(p.contains("visual.accent"))
        assertEquals(0xFF5482B8.toInt(), SettingsModel.visualAccent(p))
        // Changing the Home/Drawer accent never changes the App-UI accent.
        p.edit().putInt("visual.accent", 0xFF123456.toInt()).apply()
        assertEquals(0xFF123456.toInt(), SettingsModel.visualAccent(p))
        assertEquals(UiAccent.PRESETS[1].light, UiAccent.light(p))
        assertEquals(UiAccent.PRESETS[1].dark, UiAccent.effective(p, true))
        assertNotEquals(SettingsModel.visualAccent(p), UiAccent.light(p))
    }

    // ---------------------------------------------------------------------------------
    // Source / resource wiring contracts (disk-based, like the other pure-JVM suites)
    // ---------------------------------------------------------------------------------

    private val appDir: File by lazy {
        generateSequence(File("").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "src/main/res").isDirectory }
            ?: error("Could not locate the app module from ${File("").absolutePath}")
    }
    private val resDir: File get() = File(appDir, "src/main/res")
    private val srcDir: File get() = File(appDir, "src/main/java")

    private fun source(rel: String): String = File(srcDir, rel).readText()

    @Test fun materialUsesLegacyTilePaletteAndVisualAccentOnly() {
        val src = source("zes/grh/core/theme/Material.kt")
        assertTrue(src.contains("internal val accents = intArrayOf("))
        assertTrue("legacy tile palette must remain recoverable", src.contains("rgb(0xC85A5A)"))
        assertTrue("Steel Blue must be in the tile palette", src.contains("rgb(0x5482B8)"))
        assertTrue(
            "Home/Drawer tile accent must read visual.accent with the old Steel Blue default",
            src.contains("p.getInt(\"visual.accent\", FactoryDefaults.ACCENT_COLOR)")
        )
        assertTrue("old readability lift must remain for dark/Light-Grey surfaces", src.contains("readableOn(chosen, composed, ink)"))
        assertFalse("Home accent must not resolve through UiAccent", src.contains("UiAccent.effective") || src.contains("UiAccent.light"))
        assertFalse("Home accent must not resolve through UiAccent.lightColors", src.contains("UiAccent.lightColors"))
        assertFalse("tile accent must not read ui.accent", src.contains("getInt(\"ui.accent\""))
        assertFalse("dead MD2 Cobalt default must not remain as Home default", src.contains("DEFAULT_LIGHT"))
    }

    @Test fun themeEditorTileAccentUsesVisualAccentReader() {
        // The keypad VisualEditor/KeypadThemeEditor edits the Home tile accent through
        // `visual.accent`; after the split it must read the same key via visualAccent().
        val src = source("zes/grh/core/theme/KeypadThemeEditor.kt")
        assertTrue(src.contains("val current = SettingsModel.visualAccent(prefs)"))
        assertTrue(src.contains("val accent = SettingsModel.visualAccent(prefs)"))
    }

    @Test fun settingsPickerAndRowUseTheNamedUiPresetCatalog() {
        val src = source("zes/grh/garaho/GarahoSettingsScreen.kt")
        assertTrue(src.contains("UiAccent.PRESETS.map { s(it.nameKey) }"))
        assertTrue(src.contains("UiAccent.setPreset(prefs, chosen)"))
        assertTrue(src.contains("UiAccent.setAccent(prefs, chosen)"))
        assertTrue(src.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        val policySrc = source("zes/grh/core/theme/InternalBackdropPolicy.kt")
        assertTrue(policySrc.contains("UiAccent.forSurface(prefs,"))
        assertTrue(src.contains("SettingsModel.accentNameKey(prefs)"))
        // Cancel path writes nothing: the preset branch is inside the onSelect lambda only.
        assertTrue(src.contains("private fun openAccentPicker()"))
        assertTrue(src.contains("private fun openCustomAccentPicker()"))
    }

    @Test fun modelAndBackupsCarryIndependentUiAccentKeys() {
        val model = source("zes/grh/garaho/SettingsModel.kt")
        assertTrue(model.contains("val ACCENT_PALETTE: IntArray = UiAccent.lightColors"))
        assertTrue(model.contains("val ACCENT_DARK_PALETTE: IntArray = UiAccent.darkColors"))
        assertTrue(model.contains("const val KEY_ACCENT = \"ui.accent\""))
        assertTrue(model.contains("const val KEY_ACCENT_DARK = \"ui.accentDark\""))
        assertTrue(model.contains("const val KEY_VISUAL_ACCENT = \"visual.accent\""))
        assertTrue(model.contains("const val KEY_VISUAL_ACCENT_DARK = \"visual.accentDark\""))
        assertTrue(model.contains("const val DEFAULT_ACCENT: Int = UiAccent.DEFAULT_LIGHT"))
        assertTrue(model.contains("const val DEFAULT_VISUAL_ACCENT: Int = FactoryDefaults.ACCENT_COLOR"))
        assertTrue(model.contains("fun visualAccent(p: SharedPreferences): Int"))
        assertEquals(0xFF5482B8.toInt(), FactoryDefaults.ACCENT_COLOR)
        assertEquals(UiAccent.DEFAULT_LIGHT, FactoryDefaults.UI_ACCENT_LIGHT)
        assertEquals(UiAccent.DEFAULT_DARK, FactoryDefaults.UI_ACCENT_DARK)

        val backup = source("zes/grh/ui/launcher/Backup.kt")
        assertTrue("ui.accent must be whitelisted", backup.contains("\"ui.accent\"") && backup.contains("\"ui.accentDark\""))
        assertTrue("legacy visual.accent must stay decodable", backup.contains("\"visual.accent\", \"visual.accentDark\""))
        assertTrue(
            "old archives without ui.accent must migrate the legacy accent on decode",
            backup.contains("if (\"ui.accent\" !in output && \"visual.accent\" in output)")
        )
        val catalog = source("zes/grh/ui/launcher/BackupCatalog.kt")
        assertTrue(catalog.contains("leaf(\"accent\", R.string.v_accent, \"visual.accent\")"))
        assertTrue(catalog.contains("leaf(\"accentDark\", R.string.backup_accent_dark, \"visual.accentDark\")"))
        assertTrue(catalog.contains("leaf(\"uiAccent\", R.string.settings_v2_theme_accent, \"ui.accent\")"))
        assertTrue(catalog.contains("leaf(\"uiAccentDark\", R.string.backup_accent_dark, \"ui.accentDark\")"))
        assertTrue(catalog.contains("\"visual.accent\" -> zes.grh.garaho.FactoryDefaults.ACCENT_COLOR"))
        assertTrue(catalog.contains("\"ui.accent\" -> zes.grh.core.theme.UiAccent.DEFAULT_LIGHT"))
        assertTrue(catalog.contains("\"ui.accentDark\" -> zes.grh.core.theme.UiAccent.DEFAULT_DARK"))
        val archive = source("zes/grh/ui/launcher/BackupArchive.kt")
        assertTrue(
            "a legacy archive restore must mirror the selected old accent into the UI slot once",
            archive.contains("if (!flat.has(\"ui.accent\") && rawMerged.containsKey(\"visual.accent\"))")
        )
    }

    @Test fun catalogOwnsBothAccentFamiliesIndependentlyAndCarriesSplitDefaults() {
        assertEquals(setOf("visual.accent"), BackupCatalog.desktopFields(setOf("theme.accent")))
        assertEquals(setOf("visual.accentDark"), BackupCatalog.desktopFields(setOf("theme.accentDark")))
        assertEquals(setOf("ui.accent"), BackupCatalog.desktopFields(setOf("theme.uiAccent")))
        assertEquals(setOf("ui.accentDark"), BackupCatalog.desktopFields(setOf("theme.uiAccentDark")))

        val fresh = BackupCatalog.collectDesktop(MemoryPrefs(), BackupCatalog.allIds)
        assertEquals("Home/Drawer tile accent default is the old Steel Blue", 0xFF5482B8.toInt(), fresh["visual.accent"])
        assertEquals("App-UI accent default is Cobalt Light", UiAccent.DEFAULT_LIGHT, fresh["ui.accent"])
        assertEquals("App-UI accent default is Cobalt Dark", UiAccent.DEFAULT_DARK, fresh["ui.accentDark"])
        assertFalse("retired pre-split dark mirror must not be invented", fresh.containsKey("visual.accentDark"))
        assertEquals(0xFF5482B8.toInt(), BackupCatalog.defaultValue("visual.accent"))
        assertEquals(UiAccent.DEFAULT_LIGHT, BackupCatalog.defaultValue("ui.accent"))
        assertEquals(UiAccent.DEFAULT_DARK, BackupCatalog.defaultValue("ui.accentDark"))
        assertNull("visual.accentDark is legacy-only", BackupCatalog.defaultValue("visual.accentDark"))
    }

    @Test fun backupRoundTripsTheUiAccentPairAndKeepsTileAccentSeparate() {
        val ui = UiAccent.PRESETS[5] // Mist Orchid #9C3D86 / #E1A1D1
        val decoded = Backup.decodeFields(Backup.fieldsJson(mapOf(
            "ui.accent" to ui.light,
            "ui.accentDark" to ui.dark,
            "visual.accent" to 0xFF5482B8.toInt()
        )), false)
        assertEquals(ui.light, decoded["ui.accent"])
        assertEquals(ui.dark, decoded["ui.accentDark"])
        assertEquals(0xFF5482B8.toInt(), decoded["visual.accent"])

        // Full v1 encode/decode round-trip as well (needs the required layout array).
        val restored = Backup.decode(Backup.encode(mapOf(
            "tiles" to "[]",
            "ui.accent" to ui.light,
            "ui.accentDark" to ui.dark,
            "visual.accent" to 0xFF123456.toInt()
        )))
        assertEquals(ui.light, restored["ui.accent"])
        assertEquals(ui.dark, restored["ui.accentDark"])
        assertEquals("tile accent stays separate in a new archive", 0xFF123456.toInt(), restored["visual.accent"])
    }

    @Test fun oldArchivesWithoutUiAccentMigrateTheLegacyAccentOnce() {
        // Old archive: only the shared `visual.accent` pair exists. Decoding mirrors it into
        // the new App-UI slot so restoring an old backup keeps the user's chosen accent.
        val old = Backup.decodeFields(Backup.fieldsJson(mapOf(
            "visual.accent" to 0xFF5482B8.toInt(),
            "visual.accentDark" to 0xFF9AB9DD.toInt()
        )), false)
        assertEquals(0xFF5482B8.toInt(), old["ui.accent"])
        assertEquals(0xFF9AB9DD.toInt(), old["ui.accentDark"])
        assertEquals(0xFF5482B8.toInt(), old["visual.accent"])
        assertEquals(0xFF9AB9DD.toInt(), old["visual.accentDark"])

        // Without a legacy dark mirror, only the Light value migrates; storedDark derives.
        val lightOnly = Backup.decodeFields(Backup.fieldsJson(mapOf("visual.accent" to 0xFF1E8E3E.toInt())), false)
        assertEquals(0xFF1E8E3E.toInt(), lightOnly["ui.accent"])
        assertFalse("no dark mirror was present to migrate", lightOnly.containsKey("ui.accentDark"))

        // A new archive carrying its own `ui.accent` is never overwritten by the tile accent.
        val modern = Backup.decodeFields(Backup.fieldsJson(mapOf(
            "visual.accent" to 0xFF5482B8.toInt(),
            "ui.accent" to UiAccent.DEFAULT_LIGHT,
            "ui.accentDark" to UiAccent.DEFAULT_DARK
        )), false)
        assertEquals(UiAccent.DEFAULT_LIGHT, modern["ui.accent"])
        assertEquals(UiAccent.DEFAULT_DARK, modern["ui.accentDark"])
        assertEquals(0xFF5482B8.toInt(), modern["visual.accent"])

        // Same migration through the full old archive path (encode validates via decode).
        val oldRestored = Backup.decode(Backup.encode(mapOf(
            "tiles" to "[]",
            "visual.accent" to 0xFF2E7D32.toInt()
        )))
        assertEquals(0xFF2E7D32.toInt(), oldRestored["ui.accent"])
        assertEquals(0xFF2E7D32.toInt(), oldRestored["visual.accent"])
    }

    @Test fun all14LocalesDefineEveryAccentName() {
        val locales = listOf("values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
            "values-vi", "values-mn", "values-ug")
        val keys = UiAccent.nameKeys + "backup_accent_dark"
        for (loc in locales) {
            val file = File(resDir, "$loc/garaho_accent.xml")
            assertTrue("missing ${file.path}", file.isFile)
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            val map = linkedMapOf<String, String>()
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                val name = el.attributes?.getNamedItem("name")?.nodeValue ?: continue
                map[name] = el.textContent
            }
            assertEquals("$loc accent key set", keys.toSet(), map.keys)
            for ((k, v) in map) assertTrue("$loc/$k must not be blank", v.isNotBlank())
        }
    }
}
