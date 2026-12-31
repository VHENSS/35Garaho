package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.ui.launcher.LockScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-JVM coverage for [LockScreenEditorModel]: the complete row / key contract, wrapping
 * navigation, toggle / choice / number edit rules, offset snapping, "date follows the clock",
 * part & all reset scoping, exact Cancel rollback capture/restore, save decisions, format
 * presets and formatting helpers.
 *
 * Uses an in-memory SharedPreferences and never creates an Android View.
 */
class LockScreenEditorModelTest {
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

    private fun row(id: String): LockScreenEditorModel.Row =
        LockScreenEditorModel.rowById(id) ?: error("missing row $id")

    private fun assertDefault(name: String, expected: Any, actual: Any?) =
        assertEquals("default $name", expected, actual)

    // ---------------------------------------------------------------- complete key / row contract

    @Test
    fun rowModelIsCompleteUniqueAndOrdered() {
        val model = LockScreenEditorModel
        assertEquals(47, model.ROW_COUNT)
        assertEquals(model.ROW_COUNT, model.ROWS.size)
        assertEquals("row ids must be unique", model.ROW_COUNT, model.ROWS.map { it.id }.toSet().size)
        assertEquals("row keys must be unique", model.ROWS.mapNotNull { it.key }.size, model.ROWS.mapNotNull { it.key }.toSet().size)

        assertEquals(
            listOf("lock", "wall", "mask", "text", "clock", "formats", "elements", "bars"),
            model.SECTION_ORDER
        )
        assertEquals(model.SECTION_ORDER, model.ROWS.map { it.section }.distinct())

        // Sections are contiguous blocks in the declared order.
        val observed = ArrayList<String>()
        for (r in model.ROWS) {
            if (observed.isEmpty() || observed.last() != r.section) {
                if (r.section in observed) error("section ${r.section} is not contiguous")
                observed.add(r.section)
            }
        }
        assertEquals(model.SECTION_ORDER, observed)

        var lastStart = -1
        for (section in model.SECTION_ORDER) {
            val first = model.firstRowOf(section)
            assertTrue("$section has rows", first >= 0)
            assertTrue("section starts increase", first > lastStart)
            lastStart = first
            assertTrue(model.ROWS[first].section == section)
            assertEquals(1, model.ROWS.count { it.id == model.ROWS[first].id })
        }
        assertEquals(0, model.firstRowOf(model.SEC_LOCK))

        // Every row reached by walking +1 from 0, every row reached by walking -1 from 0.
        val forward = (0 until model.ROW_COUNT).map { model.moveSelection(0, it, model.ROW_COUNT) }.toSet()
        val backward = (0 until model.ROW_COUNT).map { model.moveSelection(0, -it, model.ROW_COUNT) }.toSet()
        assertEquals((0 until model.ROW_COUNT).toSet(), forward)
        assertEquals((0 until model.ROW_COUNT).toSet(), backward)
    }

    @Test
    fun everyEditableKeyIsRepresentedByExactlyOneRow() {
        val model = LockScreenEditorModel
        assertEquals(38, model.EDITABLE_KEYS.size)
        assertEquals(model.EDITABLE_KEYS.toSet(), model.DEFAULTS.keys.toSet())
        assertEquals(model.EDITABLE_KEYS.toSet(), model.ROWS.mapNotNull { it.key }.toSet())
        assertFalse("no new pref keys may be invented", model.EDITABLE_KEYS.any { it.startsWith("lockscreen.editor") })
        assertFalse(model.EDITABLE_KEYS.any { it.startsWith("lockScreenEditor.") })

        val expected = setOf(
            "lockscreen.enabled", "garaho.lock.mode", "garaho.lock.flipGuard",
            "lockscreen.customWall",
            "lock.maskEnabled", "lock.maskOpacity", "lock.maskColor",
            "lockscreen.fontFamily", "lockscreen.fontWeight", "lockscreen.textColor",
            "lockscreen.clockStyle", "lockscreen.dateVisible", "lockscreen.dateFollow",
            "lockscreen.dateAbove", "lockscreen.dateAlign", "lockscreen.height",
            "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat",
            "lockscreen.snap", "lockscreen.hintVisible",
            "lockscreen.showStatus", "lockscreen.showNav"
        )
        for (key in expected) assertTrue("missing base key $key", key in model.EDITABLE_KEYS)
        for (part in listOf("time", "date", "hint")) for (field in listOf("scale", "dx", "dy", "align", "line")) {
            val key = "lockscreen.part.$part.$field"
            assertTrue("missing part key $key", key in model.EDITABLE_KEYS)
            assertEquals(key, model.partKey(part, field))
            assertEquals(LockScreen.partKey(part, field), model.partKey(part, field))
            assertTrue("row for $key", model.ROWS.any { it.key == key })
        }
    }

    @Test
    fun legacyRendererAndBackupKeysArePreserved() {
        val model = LockScreenEditorModel
        // Every key LockScreen itself exposes as layout / mask / font key is editable.
        assertTrue(model.EDITABLE_KEYS.containsAll(LockScreen.allLayoutKeys()))
        for (key in listOf(
            LockScreen.SNAP_KEY, LockScreen.TIME_FORMAT_KEY, LockScreen.DATE_FORMAT_KEY,
            LockScreen.HINT_FORMAT_KEY, LockScreen.HINT_VISIBLE_KEY, LockScreen.MASK_ENABLED_KEY,
            LockScreen.MASK_OPACITY_KEY, LockScreen.MASK_COLOR_KEY, LockScreen.FONT_FAMILY_KEY,
            LockScreen.FONT_WEIGHT_KEY, LockScreen.TEXT_COLOR_KEY, LockScreen.SNAP_KEY
        )) assertTrue("missing renderer key $key", key in model.EDITABLE_KEYS)

        assertEquals(LockScreen.SNAP_KEY, model.KEY_SNAP)
        assertEquals(LockScreen.MASK_ENABLED_KEY, model.KEY_MASK_ENABLED)
        assertEquals(LockScreen.MASK_OPACITY_KEY, model.KEY_MASK_OPACITY)
        assertEquals(LockScreen.MASK_COLOR_KEY, model.KEY_MASK_COLOR)
        assertEquals(LockScreen.FONT_FAMILY_KEY, model.KEY_FONT_FAMILY)
        assertEquals(LockScreen.FONT_WEIGHT_KEY, model.KEY_FONT_WEIGHT)
        assertEquals(LockScreen.TEXT_COLOR_KEY, model.KEY_TEXT_COLOR)
        assertEquals(LockScreen.HINT_VISIBLE_KEY, model.KEY_HINT_VISIBLE)

        // Original in-editor reset set is a subset of the new reset, and the dead legacy key is
        // still cleared like the original reset did.
        val originalReset = listOf(
            "lockscreen.enabled", "lockscreen.clockStyle", "lockscreen.dateVisible",
            "lockscreen.dateAbove", "lockscreen.dateAlign", "lockscreen.height",
            "lockscreen.unlockMode", "lockscreen.showStatus", "lockscreen.showNav"
        ) + LockScreen.allLayoutKeys()
        assertTrue(model.RESET_KEYS.containsAll(originalReset))
        assertTrue(model.KEY_LEGACY_UNLOCK_MODE in model.RESET_KEYS)
        assertEquals(model.RESET_KEYS.toSet(), model.SNAPSHOT_KEYS.toSet())

        // Keys intentionally not owned by this appearance editor stay untouched.
        assertFalse("garaho.lock.customKeyCode" in model.EDITABLE_KEYS)
        assertFalse("garaho.lock.customKeyCode" in model.RESET_KEYS)
        assertFalse("garaho.lock.customKeyCode" in model.SNAPSHOT_KEYS)
        assertFalse("font" in model.EDITABLE_KEYS)
        assertFalse("visual.theme" in model.EDITABLE_KEYS)
    }

    @Test
    fun defaultsMatchTheRendererAndBackupDefaults() {
        val d = LockScreenEditorModel.DEFAULTS
        assertDefault("enabled", false, d[LockScreenEditorModel.KEY_ENABLED])
        assertDefault("unlock mode", 0, d[LockScreenEditorModel.KEY_UNLOCK_METHOD])
        assertDefault("flip guard", true, d[LockScreenEditorModel.KEY_FLIP_GUARD])
        assertDefault("customWall", false, d[LockScreenEditorModel.KEY_CUSTOM_WALL])
        assertDefault("maskEnabled", true, d[LockScreenEditorModel.KEY_MASK_ENABLED])
        assertDefault("maskOpacity", 30, d[LockScreenEditorModel.KEY_MASK_OPACITY])
        assertDefault("maskColor", 0xFF000000.toInt(), d[LockScreenEditorModel.KEY_MASK_COLOR])
        assertDefault("fontFamily", 0, d[LockScreenEditorModel.KEY_FONT_FAMILY])
        assertDefault("fontWeight", 2, d[LockScreenEditorModel.KEY_FONT_WEIGHT])
        assertDefault("textColor", LockScreen.FOLLOW_THEME_TEXT, d[LockScreenEditorModel.KEY_TEXT_COLOR])
        assertDefault("clockStyle", 0, d[LockScreenEditorModel.KEY_CLOCK_STYLE])
        assertDefault("dateVisible", true, d[LockScreenEditorModel.KEY_DATE_VISIBLE])
        assertDefault("dateFollow", true, d[LockScreenEditorModel.KEY_DATE_FOLLOW])
        assertDefault("dateAbove", true, d[LockScreenEditorModel.KEY_DATE_ABOVE])
        assertDefault("dateAlign", 0, d[LockScreenEditorModel.KEY_DATE_ALIGN])
        assertDefault("height", 320, d[LockScreenEditorModel.KEY_HEIGHT])
        assertDefault("timeFormat", "", d[LockScreenEditorModel.KEY_TIME_FORMAT])
        assertDefault("dateFormat", "", d[LockScreenEditorModel.KEY_DATE_FORMAT])
        assertDefault("hintFormat", "", d[LockScreenEditorModel.KEY_HINT_FORMAT])
        assertDefault("snap", true, d[LockScreenEditorModel.KEY_SNAP])
        assertDefault("hintVisible", true, d[LockScreenEditorModel.KEY_HINT_VISIBLE])
        assertDefault("showStatus", false, d[LockScreenEditorModel.KEY_SHOW_STATUS])
        assertDefault("showNav", false, d[LockScreenEditorModel.KEY_SHOW_NAV])
        for (part in listOf("time", "date", "hint")) {
            assertDefault("$part scale", 100, d[LockScreenEditorModel.partKey(part, "scale")])
            assertDefault("$part dx", 0, d[LockScreenEditorModel.partKey(part, "dx")])
            assertDefault("$part dy", 0, d[LockScreenEditorModel.partKey(part, "dy")])
            assertDefault("$part align", 0, d[LockScreenEditorModel.partKey(part, "align")])
            assertDefault("$part line", 100, d[LockScreenEditorModel.partKey(part, "line")])
        }

        // Empty prefs read the defaults through the typed helpers.
        val prefs = MemoryPrefs()
        assertFalse(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))
        assertTrue(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_DATE_FOLLOW))
        assertEquals(320, LockScreenEditorModel.readInt(prefs, LockScreenEditorModel.KEY_HEIGHT))
        assertEquals("", LockScreenEditorModel.readText(prefs, LockScreenEditorModel.KEY_TIME_FORMAT))
        assertEquals(100, LockScreenEditorModel.readNumeric(prefs, row("part:time:scale")))
    }

    @Test
    fun eachRowKindHasAProperHandlerSurface() {
        val kinds = LockScreenEditorModel.ROWS.groupBy { it.kind }
        for ((kind, list) in kinds) {
            assertTrue("empty kind $kind", list.isNotEmpty())
            when (kind) {
                LockScreenEditorModel.RowKind.NUMBER -> list.forEach {
                    assertNotNull("number row ${it.id} needs a spec", LockScreenEditorModel.numericSpec(it))
                    assertNotNull("number row ${it.id} needs a key", it.key)
                }
                LockScreenEditorModel.RowKind.CHOICE -> list.forEach {
                    assertTrue("choice row ${it.id} needs options", LockScreenEditorModel.choiceCount(it) >= 2)
                    assertNotNull("choice row ${it.id} needs a key", it.key)
                }
                LockScreenEditorModel.RowKind.TOGGLE -> list.forEach { assertNotNull(it.key) }
                LockScreenEditorModel.RowKind.COLOR -> list.forEach { assertNotNull(it.key) }
                LockScreenEditorModel.RowKind.FORMAT -> list.forEach { assertNotNull(it.key) }
                LockScreenEditorModel.RowKind.QUICK_ALIGN,
                LockScreenEditorModel.RowKind.RESET_PART -> list.forEach { assertNotNull(it.part) }
                else -> Unit
            }
        }
        assertNull(LockScreenEditorModel.numericSpec(row("enabled")))
        assertNull(LockScreenEditorModel.numericSpec(row("time_format")))
        assertEquals(listOf("mask_opacity", "height"), LockScreenEditorModel.ROWS.filter {
            it.kind == LockScreenEditorModel.RowKind.NUMBER && it.part == null
        }.map { it.id })
    }

    // ---------------------------------------------------------------- navigation / toggles / choices

    @Test
    fun navigationWrapsAtBothEnds() {
        val n = LockScreenEditorModel.ROW_COUNT
        assertEquals(n - 1, LockScreenEditorModel.moveSelection(0, -1, n))
        assertEquals(0, LockScreenEditorModel.moveSelection(n - 1, 1, n))
        assertEquals(1, LockScreenEditorModel.moveSelection(0, 1, n))
        assertEquals(n - 2, LockScreenEditorModel.moveSelection(n - 1, -1, n))
        assertEquals(0, LockScreenEditorModel.wrap(0, 0))
        assertEquals(2, LockScreenEditorModel.wrap(-1, 3))
        assertEquals(5, LockScreenEditorModel.moveSelection(5, 0, n))
    }

    @Test
    fun toggleRowsFlipOncePerPressAndIgnoreHoldRepeat() {
        val prefs = MemoryPrefs()
        val enabled = row("enabled")
        assertTrue(LockScreenEditorModel.adjust(prefs, enabled, 1, 0))
        assertTrue(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))
        // A held D-pad repeat must not flicker the switch back and forth.
        assertTrue(LockScreenEditorModel.adjust(prefs, enabled, 1, 1))
        assertTrue("repeat is ignored for toggles", LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))
        assertTrue(LockScreenEditorModel.adjust(prefs, enabled, 1, 0))
        assertFalse(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))

        assertTrue(LockScreenEditorModel.toggle(prefs, row("mask_enabled")))
        assertFalse(prefs.getBoolean(LockScreenEditorModel.KEY_MASK_ENABLED, true))
        assertTrue(LockScreenEditorModel.toggle(prefs, row("enabled")))
        assertTrue(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))
    }

    @Test
    fun choiceRowsCycleWrapAndUseExistingRepresentations() {
        val prefs = MemoryPrefs()
        val unlock = row("unlock_method")
        assertEquals(4, LockScreenEditorModel.choiceCount(unlock))
        for (expected in listOf(1, 2, 3, 0)) {
            LockScreenEditorModel.adjust(prefs, unlock, 1, 0)
            assertEquals(expected, prefs.getInt(LockScreenEditorModel.KEY_UNLOCK_METHOD, -1))
        }
        LockScreenEditorModel.adjust(prefs, unlock, -1, 0)
        assertEquals(3, prefs.getInt(LockScreenEditorModel.KEY_UNLOCK_METHOD, -1))
        LockScreenEditorModel.writeChoice(prefs, unlock, 99)
        assertEquals(3, prefs.getInt(LockScreenEditorModel.KEY_UNLOCK_METHOD, -1))
        LockScreenEditorModel.writeChoice(prefs, unlock, -5)
        assertEquals(0, prefs.getInt(LockScreenEditorModel.KEY_UNLOCK_METHOD, -1))

        // dateAbove is a boolean pref read as Above=0 / Below=1.
        val above = row("date_above")
        assertEquals(0, LockScreenEditorModel.choiceValue(prefs, above))
        LockScreenEditorModel.adjust(prefs, above, 1, 0)
        assertFalse(prefs.getBoolean(LockScreenEditorModel.KEY_DATE_ABOVE, true))
        assertEquals(1, LockScreenEditorModel.choiceValue(prefs, above))
        LockScreenEditorModel.adjust(prefs, above, 1, 0)
        assertTrue(prefs.getBoolean(LockScreenEditorModel.KEY_DATE_ABOVE, true))

        // font weight default 2, wrap both ways.
        val weight = row("font_weight")
        assertEquals(2, LockScreenEditorModel.choiceValue(prefs, weight))
        LockScreenEditorModel.adjust(prefs, weight, 1, 0)
        assertEquals(3, LockScreenEditorModel.choiceValue(prefs, weight))
        LockScreenEditorModel.adjust(prefs, weight, 1, 0)
        assertEquals(4, LockScreenEditorModel.choiceValue(prefs, weight))
        LockScreenEditorModel.adjust(prefs, weight, 1, 0)
        assertEquals(0, LockScreenEditorModel.choiceValue(prefs, weight))
        LockScreenEditorModel.adjust(prefs, weight, -1, 0)
        assertEquals(4, LockScreenEditorModel.choiceValue(prefs, weight))

        // Out-of-range stored values are clamped when read.
        prefs.edit().putInt(LockScreenEditorModel.KEY_FONT_WEIGHT, 99).apply()
        assertEquals(4, LockScreenEditorModel.choiceValue(prefs, weight))

        // Choice rows ignore hold repeats, too.
        val style = row("clock_style")
        LockScreenEditorModel.adjust(prefs, style, 1, 0)
        assertEquals(1, LockScreenEditorModel.choiceValue(prefs, style))
        LockScreenEditorModel.adjust(prefs, style, 1, 4)
        assertEquals(1, LockScreenEditorModel.choiceValue(prefs, style))

        // Part alignment has 4 options, date alignment 3, font family 6.
        assertEquals(4, LockScreenEditorModel.choiceCount(row("part:hint:align")))
        assertEquals(3, LockScreenEditorModel.choiceCount(row("date_align")))
        assertEquals(6, LockScreenEditorModel.choiceCount(row("font_family")))
        assertEquals(2, LockScreenEditorModel.choiceCount(row("clock_style")))
        val hintAlign = row("part:hint:align")
        LockScreenEditorModel.adjust(prefs, hintAlign, -1, 0)
        assertEquals(3, prefs.getInt(LockScreenEditorModel.partKey("hint", "align"), -1))
        assertEquals(3, LockScreenEditorModel.choiceValue(prefs, hintAlign))
    }

    // ---------------------------------------------------------------- numeric + snap + date follow

    @Test
    fun numericRowsClampAndAccelerate() {
        val prefs = MemoryPrefs()
        val height = row("height")
        val heightSpec = LockScreenEditorModel.numericSpec(height)!!
        assertEquals(180..640, heightSpec.range)
        assertEquals(320, heightSpec.defaultValue)
        assertEquals(10, heightSpec.step)
        assertEquals(" dp", heightSpec.unit)
        LockScreenEditorModel.adjust(prefs, height, 1, 0)
        assertEquals(330, LockScreenEditorModel.readNumeric(prefs, height))
        LockScreenEditorModel.adjust(prefs, height, -1, 0)
        assertEquals(320, LockScreenEditorModel.readNumeric(prefs, height))
        // Repeat acceleration: 4x at repeatCount 6, 10x at repeatCount 12.
        LockScreenEditorModel.adjust(prefs, height, 1, 6)
        assertEquals(360, LockScreenEditorModel.readNumeric(prefs, height))
        LockScreenEditorModel.adjust(prefs, height, 1, 12)
        assertEquals(460, LockScreenEditorModel.readNumeric(prefs, height))
        prefs.edit().putInt(LockScreenEditorModel.KEY_HEIGHT, 640).apply()
        LockScreenEditorModel.adjust(prefs, height, 1, 0)
        assertEquals(640, LockScreenEditorModel.readNumeric(prefs, height))
        prefs.edit().putInt(LockScreenEditorModel.KEY_HEIGHT, 180).apply()
        LockScreenEditorModel.adjust(prefs, height, -1, 0)
        assertEquals(180, LockScreenEditorModel.readNumeric(prefs, height))

        val opacity = row("mask_opacity")
        assertEquals(1, LockScreenEditorModel.numericSpec(opacity)!!.step)
        assertEquals(30, LockScreenEditorModel.readNumeric(prefs, opacity))
        LockScreenEditorModel.adjust(prefs, opacity, 1, 0)
        assertEquals(31, LockScreenEditorModel.readNumeric(prefs, opacity))
        LockScreenEditorModel.adjust(prefs, opacity, 1, 6)
        assertEquals(35, LockScreenEditorModel.readNumeric(prefs, opacity))
        prefs.edit().putInt(LockScreenEditorModel.KEY_MASK_OPACITY, 100).apply()
        LockScreenEditorModel.adjust(prefs, opacity, 1, 0)
        assertEquals(100, LockScreenEditorModel.readNumeric(prefs, opacity))

        val scale = row("part:time:scale")
        val line = row("part:date:line")
        assertEquals(100, LockScreenEditorModel.readNumeric(prefs, scale))
        LockScreenEditorModel.adjust(prefs, scale, 1, 0)
        assertEquals(105, prefs.getInt(LockScreenEditorModel.partKey("time", "scale"), -1))
        LockScreenEditorModel.adjust(prefs, line, -1, 0)
        assertEquals(95, prefs.getInt(LockScreenEditorModel.partKey("date", "line"), -1))
        prefs.edit().putInt(LockScreenEditorModel.partKey("time", "scale"), 200).apply()
        LockScreenEditorModel.adjust(prefs, scale, 1, 0)
        assertEquals(200, LockScreenEditorModel.readNumeric(prefs, scale))

        // Exact numeric writes clamp into the valid range and never re-quantise.
        LockScreenEditorModel.writeNumericValue(prefs, scale, 999)
        assertEquals(200, LockScreenEditorModel.readNumeric(prefs, scale))
        LockScreenEditorModel.writeNumericValue(prefs, height, 333)
        assertEquals(333, LockScreenEditorModel.readNumeric(prefs, height))
    }

    @Test
    fun offsetNudgesHonourMagneticSnapAndExactEntryStaysExact() {
        val prefs = MemoryPrefs()
        val dx = row("part:time:dx")
        val dy = row("part:time:dy")
        // snap defaults ON: D-pad nudges use the renderer's 1/32-screen grid (~31‰).
        assertEquals(0, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dx, 1, 0)
        assertEquals(31, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dx, 1, 0)
        assertEquals(63, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dx, -1, 0)
        assertEquals(31, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dy, -1, 0)
        assertEquals(-31, LockScreenEditorModel.readNumeric(prefs, dy))
        assertEquals(31, LockScreenEditorModel.snapOffset(20))
        assertEquals(0, LockScreenEditorModel.snapOffset(0))
        assertEquals(-31, LockScreenEditorModel.snapOffset(-20))
        assertEquals(600, LockScreenEditorModel.snapOffset(999))

        // snap OFF: raw 10‰ steps; repeated holds accelerate (4x at repeatCount 6).
        prefs.edit()
            .putBoolean(LockScreenEditorModel.KEY_SNAP, false)
            .putInt(LockScreenEditorModel.partKey("time", "dx"), 0)
            .apply()
        LockScreenEditorModel.adjust(prefs, dx, 1, 0)
        assertEquals(10, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dx, 1, 0)
        assertEquals(20, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.adjust(prefs, dx, 1, 6)
        assertEquals(60, LockScreenEditorModel.readNumeric(prefs, dx))
        prefs.edit().putInt(LockScreenEditorModel.partKey("time", "dx"), 600).apply()
        LockScreenEditorModel.adjust(prefs, dx, 1, 0)
        assertEquals(600, LockScreenEditorModel.readNumeric(prefs, dx))

        // Exact numeric entry always writes the exact value, even with snapping ON.
        prefs.edit().putBoolean(LockScreenEditorModel.KEY_SNAP, true).apply()
        LockScreenEditorModel.writeNumericValue(prefs, dx, 20)
        assertEquals(20, LockScreenEditorModel.readNumeric(prefs, dx))
        LockScreenEditorModel.writeNumericValue(prefs, dx, 9999)
        assertEquals(600, LockScreenEditorModel.readNumeric(prefs, dx))
    }

    @Test
    fun timeOffsetsCarryTheDateWhenDateFollowIsOn() {
        val prefs = MemoryPrefs()
        val timeDx = row("part:time:dx")
        val dateDx = row("part:date:dx")
        // Default dateFollow = true.
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 100)
        assertEquals(100, prefs.getInt(LockScreenEditorModel.partKey("time", "dx"), -1))
        assertEquals(100, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 140)
        assertEquals(140, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))

        // A deliberate date offset then keeps its relative offset when time moves again.
        LockScreenEditorModel.writeNumericValue(prefs, dateDx, 10)
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 150)
        assertEquals(20, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))

        // D-pad nudge on time also follows.
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 0)
        LockScreenEditorModel.writeNumericValue(prefs, dateDx, 0)
        LockScreenEditorModel.adjust(prefs, timeDx, 1, 0)
        assertEquals(31, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))

        // Both are clamped at +600: follow must never overflow the date past the limit.
        prefs.edit()
            .putInt(LockScreenEditorModel.partKey("time", "dx"), 590)
            .putInt(LockScreenEditorModel.partKey("date", "dx"), 590)
            .apply()
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 600)
        assertEquals(600, prefs.getInt(LockScreenEditorModel.partKey("time", "dx"), -1))
        assertEquals(600, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))

        // dateFollow OFF: independent offsets.
        prefs.edit()
            .putBoolean(LockScreenEditorModel.KEY_DATE_FOLLOW, false)
            .putInt(LockScreenEditorModel.partKey("time", "dx"), 0)
            .putInt(LockScreenEditorModel.partKey("date", "dx"), 55)
            .apply()
        LockScreenEditorModel.writeNumericValue(prefs, timeDx, 60)
        assertEquals(60, prefs.getInt(LockScreenEditorModel.partKey("time", "dx"), -1))
        assertEquals(55, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))

        // Vertical offsets follow the same rule; scale/line never follow.
        prefs.edit()
            .putBoolean(LockScreenEditorModel.KEY_DATE_FOLLOW, true)
            .putInt(LockScreenEditorModel.partKey("time", "dy"), 0)
            .putInt(LockScreenEditorModel.partKey("date", "dy"), 0)
            .apply()
        LockScreenEditorModel.adjust(prefs, row("part:time:dy"), 1, 0)
        assertEquals(31, prefs.getInt(LockScreenEditorModel.partKey("date", "dy"), -1))
        LockScreenEditorModel.writeNumericValue(prefs, row("part:time:scale"), 150)
        assertEquals(100, prefs.getInt(LockScreenEditorModel.partKey("date", "scale"), 100))
        assertEquals(100, prefs.getInt(LockScreenEditorModel.partKey("date", "line"), 100))
        assertFalse(prefs.contains(LockScreenEditorModel.partKey("date", "scale")))
        assertFalse(prefs.contains(LockScreenEditorModel.partKey("date", "line")))
    }

    // ---------------------------------------------------------------- reset / rollback / save

    @Test
    fun resetPartTouchesOnlyThatElementsLayoutKeys() {
        val prefs = MemoryPrefs()
        prefs.edit()
            .putInt(LockScreenEditorModel.partKey("time", "dx"), 50)
            .putInt(LockScreenEditorModel.partKey("time", "dy"), 60)
            .putInt(LockScreenEditorModel.partKey("time", "scale"), 150)
            .putInt(LockScreenEditorModel.partKey("time", "line"), 130)
            .putInt(LockScreenEditorModel.partKey("time", "align"), 2)
            .putInt(LockScreenEditorModel.partKey("date", "dx"), 70)
            .putInt(LockScreenEditorModel.partKey("hint", "scale"), 80)
            .putInt(LockScreenEditorModel.KEY_HEIGHT, 400)
            .apply()
        val beforeDate = prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), 0)
        val beforeHint = prefs.getInt(LockScreenEditorModel.partKey("hint", "scale"), 0)

        LockScreenEditorModel.resetPart(prefs, "time")
        for (field in listOf("scale", "dx", "dy", "align", "line")) {
            assertFalse(
                "time $field should be removed",
                prefs.contains(LockScreenEditorModel.partKey("time", field))
            )
        }
        assertEquals(beforeDate, prefs.getInt(LockScreenEditorModel.partKey("date", "dx"), -1))
        assertEquals(beforeHint, prefs.getInt(LockScreenEditorModel.partKey("hint", "scale"), -1))
        assertEquals(400, prefs.getInt(LockScreenEditorModel.KEY_HEIGHT, -1))
        assertEquals(100, LockScreenEditorModel.readNumeric(prefs, row("part:time:scale")))
    }

    @Test
    fun resetAllClearsTheWholeDraftSurfaceButNothingElse() {
        val prefs = MemoryPrefs()
        for ((key, value) in LockScreenEditorModel.DEFAULTS) {
            when (value) {
                is Boolean -> prefs.edit().putBoolean(key, !value).apply()
                is Int -> prefs.edit().putInt(key, value + 7).apply()
                is String -> prefs.edit().putString(key, "custom").apply()
            }
        }
        prefs.edit()
            .putInt(LockScreenEditorModel.KEY_LEGACY_UNLOCK_MODE, 1)
            .putInt("garaho.lock.customKeyCode", 82)
            .putString("font", "2")
            .putInt("visual.theme", 1)
            .putString("unrelated.key", "keep")
            .apply()

        LockScreenEditorModel.resetAll(prefs)
        for (key in LockScreenEditorModel.RESET_KEYS) {
            assertFalse("$key should be cleared", prefs.contains(key))
        }
        assertEquals(82, prefs.getInt("garaho.lock.customKeyCode", -1))
        assertEquals("2", prefs.getString("font", null))
        assertEquals(1, prefs.getInt("visual.theme", -1))
        assertEquals("keep", prefs.getString("unrelated.key", null))
        // Every editable key now reads its renderer default again.
        assertFalse(LockScreenEditorModel.readBool(prefs, LockScreenEditorModel.KEY_ENABLED))
        assertEquals(320, LockScreenEditorModel.readInt(prefs, LockScreenEditorModel.KEY_HEIGHT))
        assertEquals(30, LockScreenEditorModel.readInt(prefs, LockScreenEditorModel.KEY_MASK_OPACITY))
    }

    @Test
    fun captureAndRestoreRollBackEveryKeyAndItsAbsenceExactly() {
        val prefs = MemoryPrefs()
        prefs.edit()
            .putBoolean(LockScreenEditorModel.KEY_ENABLED, true)
            .putInt(LockScreenEditorModel.KEY_HEIGHT, 410)
            .putInt(LockScreenEditorModel.partKey("time", "dx"), 44)
            .putString(LockScreenEditorModel.KEY_TIME_FORMAT, "HH:mm:ss")
            .putInt(LockScreenEditorModel.KEY_LEGACY_UNLOCK_MODE, 1)
            .putInt("garaho.lock.customKeyCode", 82)
            .putString("unrelated.key", "original")
            .apply()

        val snapshot = LockScreenEditorModel.capture(prefs)
        assertTrue(snapshot.containsKey(LockScreenEditorModel.KEY_ENABLED))
        assertTrue(snapshot.containsKey(LockScreenEditorModel.KEY_LEGACY_UNLOCK_MODE))
        assertFalse("unrelated prefs are not part of the lock snapshot", snapshot.containsKey("unrelated.key"))
        assertFalse(snapshot.containsKey(LockScreenEditorModel.KEY_MASK_OPACITY))

        // Make a broad draft that adds absent keys, removes present keys and changes values.
        LockScreenEditorModel.toggle(prefs, row("enabled"))
        LockScreenEditorModel.writeNumericValue(prefs, row("height"), 620)
        LockScreenEditorModel.writeNumericValue(prefs, row("part:date:dx"), 77)
        LockScreenEditorModel.writeText(prefs, LockScreenEditorModel.KEY_DATE_FORMAT, "yyyy.MM.dd")
        LockScreenEditorModel.writeInt(prefs, LockScreenEditorModel.KEY_MASK_OPACITY, 80)
        LockScreenEditorModel.writeBool(prefs, LockScreenEditorModel.KEY_SHOW_STATUS, true)
        prefs.edit().remove(LockScreenEditorModel.KEY_TIME_FORMAT).remove(LockScreenEditorModel.KEY_LEGACY_UNLOCK_MODE).apply()
        prefs.edit().putString("unrelated.key", "changed-during-draft").putInt("garaho.lock.customKeyCode", 99).apply()

        LockScreenEditorModel.restore(prefs, snapshot)
        assertEquals(true, prefs.getBoolean(LockScreenEditorModel.KEY_ENABLED, false))
        assertEquals(410, prefs.getInt(LockScreenEditorModel.KEY_HEIGHT, -1))
        assertEquals(44, prefs.getInt(LockScreenEditorModel.partKey("time", "dx"), -1))
        assertEquals("HH:mm:ss", prefs.getString(LockScreenEditorModel.KEY_TIME_FORMAT, null))
        assertEquals(1, prefs.getInt(LockScreenEditorModel.KEY_LEGACY_UNLOCK_MODE, -1))
        assertFalse("absent mask opacity must stay absent", prefs.contains(LockScreenEditorModel.KEY_MASK_OPACITY))
        assertFalse("absent date format must stay absent", prefs.contains(LockScreenEditorModel.KEY_DATE_FORMAT))
        assertFalse("absent date dx must stay absent", prefs.contains(LockScreenEditorModel.partKey("date", "dx")))
        assertFalse("absent showStatus must stay absent", prefs.contains(LockScreenEditorModel.KEY_SHOW_STATUS))
        // Unrelated data changed concurrently must survive the lock rollback.
        assertEquals("changed-during-draft", prefs.getString("unrelated.key", null))
        assertEquals(99, prefs.getInt("garaho.lock.customKeyCode", -1))

        // A snapshot taken from empty prefs restores "all absent".
        val fresh = MemoryPrefs()
        val emptySnapshot = LockScreenEditorModel.capture(fresh)
        assertTrue(emptySnapshot.isEmpty())
        LockScreenEditorModel.writeInt(fresh, LockScreenEditorModel.KEY_HEIGHT, 500)
        LockScreenEditorModel.toggle(fresh, row("enabled"))
        LockScreenEditorModel.restore(fresh, emptySnapshot)
        assertTrue("all edited keys removed again", fresh.values.isEmpty())
    }

    @Test
    fun newlyEnabledDrivesTheAutomaticLockOnSave() {
        val prefs = MemoryPrefs()
        val snapshot = LockScreenEditorModel.capture(prefs)
        assertFalse(LockScreenEditorModel.newlyEnabled(snapshot, prefs))
        LockScreenEditorModel.toggle(prefs, row("enabled"))
        assertTrue(LockScreenEditorModel.newlyEnabled(snapshot, prefs))
        LockScreenEditorModel.toggle(prefs, row("enabled"))
        assertFalse("edit then revert keeps the old state", LockScreenEditorModel.newlyEnabled(snapshot, prefs))

        // Already enabled before opening: Save must not force the lock page again.
        val alreadyOn = MemoryPrefs()
        alreadyOn.edit().putBoolean(LockScreenEditorModel.KEY_ENABLED, true).apply()
        val onSnapshot = LockScreenEditorModel.capture(alreadyOn)
        LockScreenEditorModel.toggle(alreadyOn, row("enabled"))
        LockScreenEditorModel.toggle(alreadyOn, row("enabled"))
        assertFalse(LockScreenEditorModel.newlyEnabled(onSnapshot, alreadyOn))
        // Reset removes the key; a following Save is not "newly enabled".
        LockScreenEditorModel.resetAll(alreadyOn)
        assertFalse(LockScreenEditorModel.newlyEnabled(onSnapshot, alreadyOn))
    }

    // ---------------------------------------------------------------- presets / helpers

    @Test
    fun formatPresetsAreValidAndMenuIndexMatchesTheCurrentValue() {
        val model = LockScreenEditorModel
        for (key in listOf(model.KEY_TIME_FORMAT, model.KEY_DATE_FORMAT)) {
            val presets = model.formatPresets(key)
            assertTrue("$key needs presets", presets.size >= 4)
            for (pattern in presets) {
                val rendered = runCatching { SimpleDateFormat(pattern, Locale.US).format(Date(0L)) }.getOrNull()
                assertNotNull("invalid preset $pattern for $key", rendered)
                assertTrue(rendered!!.isNotEmpty())
            }
        }
        val hintPresets = model.formatPresets(model.KEY_HINT_FORMAT)
        assertTrue(hintPresets.isNotEmpty())
        assertTrue(hintPresets.any { it.contains("%d") || it.contains("{p}") })
        assertTrue(model.formatPresets("nope").isEmpty())

        assertEquals(0, model.formatMenuInitial("", model.TIME_FORMAT_PRESETS))
        assertEquals(1, model.formatMenuInitial("HH:mm", model.TIME_FORMAT_PRESETS))
        assertEquals(2, model.formatMenuInitial("HH:mm:ss", model.TIME_FORMAT_PRESETS))
        assertEquals(3, model.formatMenuInitial("hh:mm a", model.TIME_FORMAT_PRESETS))
        assertEquals(
            model.TIME_FORMAT_PRESETS.size + 1,
            model.formatMenuInitial("'Today' HH:mm", model.TIME_FORMAT_PRESETS)
        )
        assertEquals(0, model.formatMenuInitial("", model.DATE_FORMAT_PRESETS))
        assertEquals(
            model.DATE_FORMAT_PRESETS.size + 1,
            model.formatMenuInitial("dd/MM/yyyy", model.DATE_FORMAT_PRESETS)
        )
    }

    @Test
    fun formattingHelpersAreStable() {
        val model = LockScreenEditorModel
        assertEquals("#FF0000", model.formatHex(0xFFFF0000.toInt(), includeAlpha = true))
        assertEquals("#80FF0000", model.formatHex(0x80FF0000.toInt(), includeAlpha = true))
        assertEquals("#FF0000", model.formatHex(0x80FF0000.toInt(), includeAlpha = false))
        assertEquals("#000000", model.formatHex(0xFF000000.toInt(), includeAlpha = false))
        assertEquals("+31‰", model.formatOffset(31))
        assertEquals("-31‰", model.formatOffset(-31))
        assertEquals("0‰", model.formatOffset(0))

        assertEquals(0 to 0, model.quickAlignTarget(0))
        assertEquals(0 to 1, model.quickAlignTarget(1))
        assertEquals(0 to 2, model.quickAlignTarget(2))
        assertEquals(1 to 0, model.quickAlignTarget(3))
        assertEquals(1 to 1, model.quickAlignTarget(4))
        assertEquals(1 to 2, model.quickAlignTarget(5))
        assertNull(model.quickAlignTarget(-1))
        assertNull(model.quickAlignTarget(6))
        assertEquals(6, model.QUICK_ALIGN_COUNT)

        assertEquals(1, model.repeatMultiplier(0))
        assertEquals(1, model.repeatMultiplier(5))
        assertEquals(4, model.repeatMultiplier(6))
        assertEquals(4, model.repeatMultiplier(11))
        assertEquals(10, model.repeatMultiplier(12))
        assertEquals(10, model.repeatMultiplier(40))
    }
}
