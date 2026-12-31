package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.theme.FontManager
import zes.grh.widget.WidgetFonts
import java.io.File
import java.nio.file.Files

/**
 * Pure-JVM coverage for [FontEditorModel]: six global weights (Thin..Black) while the
 * clock keeps its 0..4 order, family availability (bundled/system/imported), all 12
 * per-component roles, full 0..lastIndex navigation, persistence keys and reset rules.
 *
 * Uses an in-memory SharedPreferences and a temporary directory, so no Android runtime,
 * view or Typeface is created here.
 */
class FontEditorModelTest {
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

    private fun tempDir(): File = Files.createTempDirectory("font-editor-test").toFile()

    // ---------------------------------------------------------------- preference keys

    @Test fun preferenceKeysMatchTheLegacyFontContract() {
        assertEquals("font", FontEditorModel.KEY_FAMILY)
        assertEquals(0, FontEditorModel.FAMILY_BUNDLED)
        assertEquals(1, FontEditorModel.FAMILY_SYSTEM)
        assertEquals(2, FontEditorModel.FAMILY_CUSTOM)
        assertEquals("font.weight", FontEditorModel.KEY_WEIGHT)
        assertEquals("font", FontEditorModel.CUSTOM_FONT_FILE)
        assertEquals(0, FontEditorModel.DEFAULT_FAMILY)
        assertEquals(2, FontEditorModel.DEFAULT_WEIGHT)
        assertEquals(6, FontEditorModel.WEIGHT_COUNT)
        assertEquals(6, FontEditorModel.ROLE_OPTION_COUNT)
    }

    // ---------------------------------------------------------------- six global weights

    @Test fun fontManagerWeightTableHasSixFacesIncludingBlack() {
        val gw = FontManager.GlobalWeights
        assertEquals(6, gw.COUNT)
        assertEquals(2, gw.DEFAULT)
        assertEquals(5, gw.CLOCK_COUNT)
        assertEquals(
            listOf(
                "VHENSSans-Thin.ttf",
                "VHENSSans-Light.ttf",
                "VHENSSans-Regular.ttf",
                "VHENSSans-Medium.ttf",
                "VHENSSans-Bold.ttf",
                "VHENSSans-Black.ttf"
            ),
            gw.files
        )
        assertEquals("VHENSSans-Black.ttf", gw.fileFor(5))
        assertEquals("VHENSSans-Thin.ttf", gw.fileFor(-7))
        assertEquals("VHENSSans-Black.ttf", gw.fileFor(99))
        // Clock order stays 0..4 (Thin..Bold); the global Black face is index 5 only.
        assertEquals(0, gw.clockIndex(-3))
        assertEquals(4, gw.clockIndex(5))
        assertEquals(4, gw.clockIndex(99))
        assertEquals(FontEditorModel.weightFiles(), gw.files)
        assertEquals(gw.files, (0 until FontEditorModel.WEIGHT_COUNT).map { FontEditorModel.weightFile(it) })
    }

    @Test fun weightDefaultsClampPersistAndCycleThroughAllSix() {
        val p = MemoryPrefs()
        assertEquals(2, FontEditorModel.readWeight(p))
        assertFalse(p.contains("font.weight"))

        assertEquals(0, FontEditorModel.writeWeight(p, -9))
        assertEquals(0, p.getInt("font.weight", -1))
        assertEquals(5, FontEditorModel.writeWeight(p, 99))
        assertEquals(5, p.getInt("font.weight", -1))
        assertEquals(3, FontEditorModel.writeWeight(p, 3))
        assertEquals(3, FontEditorModel.readWeight(p))

        // Corrupt stored values are clamped on read rather than crashing the dialog.
        p.edit().putInt("font.weight", 42).apply()
        assertEquals(5, FontEditorModel.readWeight(p))
        p.edit().putInt("font.weight", -42).apply()
        assertEquals(0, FontEditorModel.readWeight(p))

        assertEquals(0, FontEditorModel.stepWeight(5, 1))
        assertEquals(5, FontEditorModel.stepWeight(0, -1))
        assertEquals(3, FontEditorModel.stepWeight(2, 1))
        assertEquals(1, FontEditorModel.stepWeight(2, -1))
        assertEquals(2, FontEditorModel.stepWeight(5, 3))
        // Six consecutive right steps visit every weight once and return to the start.
        val seen = LinkedHashSet<Int>()
        var w = 2
        repeat(6) { w = FontEditorModel.stepWeight(w, 1); seen.add(w) }
        assertEquals((0..5).toSet(), seen)
        assertEquals(2, w)
    }

    @Test fun weightIsOnlyAdvertisedForTheBundledFamily() {
        assertTrue(FontEditorModel.weightAppliesTo(FontEditorModel.FAMILY_BUNDLED))
        assertFalse(FontEditorModel.weightAppliesTo(FontEditorModel.FAMILY_SYSTEM))
        assertFalse(FontEditorModel.weightAppliesTo(FontEditorModel.FAMILY_CUSTOM))
    }

    // ---------------------------------------------------------------- family availability

    @Test fun familyOptionsFollowImportedFileAvailability() {
        assertEquals(listOf(0, 1), FontEditorModel.familyOptions(customAvailable = false))
        assertEquals(listOf(0, 1, 2), FontEditorModel.familyOptions(customAvailable = true))
    }

    @Test fun readFamilyClampsAndFallsBackToSystemWhenImportedFileIsMissing() {
        val p = MemoryPrefs()
        assertEquals(0, FontEditorModel.readFamily(p, customAvailable = false))

        p.edit().putInt("font", 1).apply()
        assertEquals(1, FontEditorModel.readFamily(p, customAvailable = false))

        p.edit().putInt("font", 2).apply()
        assertEquals(2, FontEditorModel.readFamily(p, customAvailable = true))
        // A stored custom mode without a file behaves like the system fallback FontManager applies.
        assertEquals(1, FontEditorModel.readFamily(p, customAvailable = false))

        p.edit().putInt("font", 99).apply()
        assertEquals(0, FontEditorModel.readFamily(p, customAvailable = true))
        p.edit().putInt("font", -5).apply()
        assertEquals(0, FontEditorModel.readFamily(p, customAvailable = true))
    }

    @Test fun stepFamilyCyclesOnlyThroughAvailableFamilies() {
        assertEquals(1, FontEditorModel.stepFamily(0, 1, customAvailable = false))
        // With only bundled + system available, either direction toggles between the two.
        assertEquals(1, FontEditorModel.stepFamily(0, -1, customAvailable = false))
        assertEquals(0, FontEditorModel.stepFamily(1, -1, customAvailable = false))
        assertEquals(0, FontEditorModel.stepFamily(0, 8, customAvailable = false))
        assertEquals(0, FontEditorModel.stepFamily(1, 1, customAvailable = false))

        assertEquals(1, FontEditorModel.stepFamily(0, 1, customAvailable = true))
        assertEquals(2, FontEditorModel.stepFamily(1, 1, customAvailable = true))
        assertEquals(0, FontEditorModel.stepFamily(2, 1, customAvailable = true))
        assertEquals(2, FontEditorModel.stepFamily(0, -1, customAvailable = true))
        // Stored custom mode while the file disappeared starts from the system fallback.
        assertEquals(0, FontEditorModel.stepFamily(2, 1, customAvailable = false))
        assertEquals(0, FontEditorModel.stepFamily(2, -1, customAvailable = false))
    }

    @Test fun writeFamilyCannotSelectAnUnavailableImportedFont() {
        val p = MemoryPrefs()
        assertEquals(1, FontEditorModel.writeFamily(p, 2, customAvailable = false))
        assertEquals(1, p.getInt("font", -1))
        assertEquals(2, FontEditorModel.writeFamily(p, 2, customAvailable = true))
        assertEquals(2, p.getInt("font", -1))
        assertEquals(0, FontEditorModel.writeFamily(p, -9, customAvailable = true))
        assertEquals(2, FontEditorModel.writeFamily(p, 77, customAvailable = true))
    }

    @Test fun familyOptionIndexMapsTheEffectiveFamily() {
        assertEquals(0, FontEditorModel.familyOptionIndex(0, false))
        assertEquals(1, FontEditorModel.familyOptionIndex(1, false))
        assertEquals(1, FontEditorModel.familyOptionIndex(2, false))
        assertEquals(2, FontEditorModel.familyOptionIndex(2, true))
    }

    // ---------------------------------------------------------------- 12 per-component roles

    @Test fun rolesCoverAllTwelveWidgetFontRolesInStableOrder() {
        assertEquals(12, FontEditorModel.roles.size)
        assertEquals(12, FontEditorModel.roleKeys.size)
        val expected = listOf(
            "widgets.font.calendar.title",
            "widgets.font.calendar.weekday",
            "widgets.font.calendar.day",
            "widgets.font.calendar.agenda",
            "widgets.font.weather.value",
            "widgets.font.weather.city",
            "widgets.font.weather.status",
            "widgets.font.weather.details",
            "widgets.font.alarm.time",
            "widgets.font.alarm.weekday",
            "widgets.font.alarm.countdown",
            "widgets.font.music.caption"
        )
        assertEquals(expected, FontEditorModel.roleKeys)
        assertEquals(expected, WidgetFonts.allKeys())
        assertEquals(expected, FontEditorModel.allRoleOptionKeys())
        assertTrue(FontEditorModel.roles.all { it.key.startsWith("widgets.font.") })
    }

    @Test fun perComponentOptionsDefaultClampPersistAndCycle() {
        val p = MemoryPrefs()
        for (role in FontEditorModel.roles) {
            assertEquals(WidgetFonts.GLOBAL, FontEditorModel.roleOption(p, role))
            assertFalse(p.contains(role.key))
        }

        val calendarTitle = FontEditorModel.roles[0]
        assertEquals(0, WidgetFonts.GLOBAL)
        assertEquals(1, WidgetFonts.BUNDLED)
        assertEquals(2, WidgetFonts.SANS)
        assertEquals(3, WidgetFonts.SERIF)
        assertEquals(4, WidgetFonts.MONO)
        assertEquals(5, WidgetFonts.IMPORTED)
        assertEquals(5, FontEditorModel.writeRoleOption(p, calendarTitle, 5))
        assertEquals(5, p.getInt("widgets.font.calendar.title", -1))
        assertEquals(5, FontEditorModel.roleOption(p, calendarTitle))
        assertEquals(5, FontEditorModel.roleOption(p, "calendar", "title"))

        assertEquals(0, FontEditorModel.writeRoleOption(p, calendarTitle, -4))
        assertEquals(0, p.getInt("widgets.font.calendar.title", -1))
        assertEquals(5, FontEditorModel.writeRoleOption(p, calendarTitle, 99))

        p.edit().putInt("widgets.font.calendar.title", 123).apply()
        assertEquals(5, FontEditorModel.roleOption(p, calendarTitle))
        p.edit().putInt("widgets.font.calendar.title", -123).apply()
        assertEquals(0, FontEditorModel.roleOption(p, calendarTitle))

        assertEquals(0, FontEditorModel.stepRoleOption(5, 1))
        assertEquals(5, FontEditorModel.stepRoleOption(0, -1))
        assertEquals(4, FontEditorModel.stepRoleOption(3, 1))
        assertEquals(2, FontEditorModel.stepRoleOption(3, -1))

        // Every role gets its own independent key.
        for ((i, role) in FontEditorModel.roles.withIndex()) {
            FontEditorModel.writeRoleOption(p, role, (i % 6))
            assertEquals(i % 6, p.getInt(role.key, -1))
        }
        assertEquals(2, FontEditorModel.roles.count { FontEditorModel.roleOption(p, it) == 0 })
        val music = FontEditorModel.roles.last()
        assertEquals("widgets.font.music.caption", music.key)
        assertEquals(5, FontEditorModel.roleOption(p, music))
        assertEquals(0, FontEditorModel.roleOption(p, FontEditorModel.roles[6]))
    }

    @Test fun resetRoleOptionsClearsExactlyTheTwelveWidgetFontKeys() {
        val p = MemoryPrefs()
        for ((i, role) in FontEditorModel.roles.withIndex()) FontEditorModel.writeRoleOption(p, role, (i % 5) + 1)
        p.edit()
            .putInt("font", 2)
            .putInt("font.weight", 4)
            .putInt("widgets.font.clock.hour", 3)
            .putInt("widgets.font.calendar.extra", 1)
            .putBoolean("unrelated", true)
            .apply()

        assertEquals(12, FontEditorModel.resetRoleOptions(p))
        for (role in FontEditorModel.roles) {
            assertEquals(0, FontEditorModel.roleOption(p, role))
            assertFalse(p.contains(role.key))
        }
        assertEquals(2, p.getInt("font", -1))
        assertEquals(4, p.getInt("font.weight", -1))
        assertEquals(3, p.getInt("widgets.font.clock.hour", -1))
        assertEquals(1, p.getInt("widgets.font.calendar.extra", -1))
        assertTrue(p.getBoolean("unrelated", false))
    }

    // ---------------------------------------------------------------- resets and files

    @Test fun resetCustomFontDeletesTheFileAndReturnsToBundledFamily() {
        val dir = tempDir()
        try {
            val font = File(dir, "font")
            font.writeText("fake-font")
            val p = MemoryPrefs()
            p.edit().putInt("font", 2).putInt("font.weight", 4)
                .putInt("widgets.font.calendar.title", 5).apply()
            assertTrue(FontEditorModel.hasCustomFont(dir))

            assertTrue(FontEditorModel.resetCustomFont(p, dir))
            assertFalse(font.exists())
            assertFalse(FontEditorModel.hasCustomFont(dir))
            assertEquals(0, p.getInt("font", -1))
            // The weight and per-component choices are separate settings and stay intact.
            assertEquals(4, p.getInt("font.weight", -1))
            assertEquals(5, p.getInt("widgets.font.calendar.title", -1))

            // A second reset is clean: nothing to delete, still bundled.
            assertFalse(FontEditorModel.resetCustomFont(p, dir))
            assertEquals(0, p.getInt("font", -1))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun resetCustomFontAlsoWorksWhenNoFileWasEverImported() {
        val dir = tempDir()
        try {
            val p = MemoryPrefs()
            p.edit().putInt("font", 2).apply()
            assertFalse(FontEditorModel.hasCustomFont(dir))
            assertFalse(FontEditorModel.resetCustomFont(p, dir))
            assertEquals(0, p.getInt("font", -1))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun restoreDefaultsClearsOnlyFamilyAndWeightAndKeepsPerComponentFonts() {
        val p = MemoryPrefs()
        p.edit()
            .putInt("font", 2)
            .putInt("font.weight", 5)
            .putInt("widgets.font.calendar.title", 3)
            .putInt("widgets.font.music.caption", 5)
            .putInt("widgets.font.alarm.time", 2)
            .putBoolean("unrelated", true)
            .apply()

        FontEditorModel.restoreDefaults(p)
        assertFalse(p.contains("font"))
        assertFalse(p.contains("font.weight"))
        assertEquals(0, FontEditorModel.readFamily(p, customAvailable = true))
        assertEquals(2, FontEditorModel.readWeight(p))
        // "Restore default fonts" deliberately keeps the per-component handling.
        assertEquals(3, p.getInt("widgets.font.calendar.title", -1))
        assertEquals(5, p.getInt("widgets.font.music.caption", -1))
        assertEquals(2, p.getInt("widgets.font.alarm.time", -1))
        assertTrue(p.getBoolean("unrelated", false))
    }

    // ---------------------------------------------------------------- rows and navigation

    @Test fun mainRowsAreEighteenStableEntriesWithTwelveRoleRows() {
        assertEquals(18, FontEditorModel.ROW_COUNT)
        assertEquals(18, FontEditorModel.rows.size)
        assertEquals(18, FontEditorModel.rows.map { it.id }.toSet().size)
        assertEquals(FontEditorModel.RowKind.FAMILY, FontEditorModel.rows[0].kind)
        assertEquals(FontEditorModel.RowKind.WEIGHT, FontEditorModel.rows[1].kind)
        assertEquals(FontEditorModel.RowKind.IMPORT, FontEditorModel.rows[2].kind)
        assertEquals(FontEditorModel.RowKind.RESET_CUSTOM, FontEditorModel.rows[3].kind)
        assertEquals(FontEditorModel.RowKind.RESTORE_DEFAULTS, FontEditorModel.rows[4].kind)
        assertEquals(FontEditorModel.ROW_FIRST_ROLE, 5)
        for (i in 0 until 12) {
            val row = FontEditorModel.rows[FontEditorModel.ROW_FIRST_ROLE + i]
            assertEquals(FontEditorModel.RowKind.ROLE, row.kind)
            assertEquals(FontEditorModel.roles[i], row.role)
            assertEquals("role:${FontEditorModel.roles[i].widget}.${FontEditorModel.roles[i].part}", row.id)
        }
        assertEquals(FontEditorModel.RowKind.RESET_ROLES, FontEditorModel.rows[FontEditorModel.ROW_RESET_ROLES].kind)
        assertEquals(17, FontEditorModel.ROW_RESET_ROLES)
        assertEquals(12, FontEditorModel.rows.count { it.kind == FontEditorModel.RowKind.ROLE })
    }

    @Test fun moveSelectionReachesEveryRowFromZeroToLastIndexWithWrapAround() {
        val count = FontEditorModel.ROW_COUNT
        // From 0 Up wraps to the last row and Down walks to every index.
        assertEquals(count - 1, FontEditorModel.moveSelection(0, -1, count))
        assertEquals(0, FontEditorModel.moveSelection(count - 1, 1, count))
        assertEquals(5, FontEditorModel.moveSelection(4, 1, count))
        assertEquals(16, FontEditorModel.moveSelection(17, -1, count))
        assertEquals(17, FontEditorModel.moveSelection(16, 1, count))
        assertEquals(0, FontEditorModel.moveSelection(-5, 0, count))
        assertEquals(count - 1, FontEditorModel.moveSelection(999, 0, count))

        val visited = LinkedHashSet<Int>()
        var index = 0
        repeat(count) {
            visited.add(index)
            index = FontEditorModel.moveSelection(index, 1, count)
        }
        assertEquals((0 until count).toSet(), visited)
        assertEquals(0, index)

        var back = 0
        repeat(count) { back = FontEditorModel.moveSelection(back, -1, count) }
        assertEquals(0, back)
        assertEquals(0, FontEditorModel.moveSelection(3, 1, 0))
        assertEquals(count - 1, FontEditorModel.clampSelection(99, count))
        assertEquals(0, FontEditorModel.clampSelection(-9, count))
    }

    @Test fun wrapCoversPositiveAndNegativeDeltas() {
        assertEquals(2, FontEditorModel.wrap(2, 5))
        assertEquals(0, FontEditorModel.wrap(5, 5))
        assertEquals(4, FontEditorModel.wrap(-1, 5))
        assertEquals(3, FontEditorModel.wrap(-7, 5))
        assertEquals(0, FontEditorModel.wrap(3, 0))
    }

    @Test fun defaultsAndPersistenceRoundTripForEveryKey() {
        val p = MemoryPrefs()
        assertEquals(0, FontEditorModel.readFamily(p, customAvailable = true))
        assertEquals(2, FontEditorModel.readWeight(p))
        assertEquals(0, FontEditorModel.roleOption(p, FontEditorModel.roles[5]))

        FontEditorModel.writeFamily(p, 1, customAvailable = true)
        FontEditorModel.writeWeight(p, 4)
        FontEditorModel.writeRoleOption(p, FontEditorModel.roles[3], 3)
        FontEditorModel.writeRoleOption(p, FontEditorModel.roles[7], 5)
        FontEditorModel.writeRoleOption(p, FontEditorModel.roles[11], 4)

        assertEquals(1, FontEditorModel.readFamily(p, customAvailable = true))
        assertEquals(4, FontEditorModel.readWeight(p))
        assertEquals(3, FontEditorModel.roleOption(p, FontEditorModel.roles[3]))
        assertEquals(5, FontEditorModel.roleOption(p, FontEditorModel.roles[7]))
        assertEquals(4, FontEditorModel.roleOption(p, FontEditorModel.roles[11]))
        assertEquals(0, FontEditorModel.roleOption(p, FontEditorModel.roles[8]))
        assertNull(p.getString("font.weight", null))
    }
}
