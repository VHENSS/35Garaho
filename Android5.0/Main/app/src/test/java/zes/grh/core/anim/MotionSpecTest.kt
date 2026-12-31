package zes.grh.core.anim

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSpecTest {
    /** In-memory SharedPreferences so the persisted switch contract is testable on the JVM. */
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

            private fun set(key: String, value: Any?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?) = set(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String): SharedPreferences.Editor {
                pending.remove(key)
                removed.add(key)
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                pending.clear()
                removed.clear()
                cleared = true
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                for ((key, value) in pending) if (value == null) values.remove(key) else values[key] = value
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    /** Legacy preference layout before the 6-style strategy names existed. */
    private fun legacy(): MemoryPrefs = MemoryPrefs().apply {
        values["motion.duration"] = 420
        values["motion.radius"] = 18
        values["motion.open"] = 3       // legacy anchor zoom -> TRADITIONAL
        values["motion.close"] = 0      // legacy slide down -> VERTICAL_SLIDE when follow=false
        values["motion.follow"] = false
        values["motion.unlock"] = true
        values["motion.entrance"] = 2
        values["motion.preset"] = 6
        values["motion.p0"] = 100
        values["motion.p1"] = 200
        values["motion.p2"] = 800
        values["motion.p3"] = 900
    }

    @Test fun legacyPreferencesMigrateSmoothlyToPureSemanticStyles() {
        val spec = MotionSpec(legacy())
        assertTrue("fresh default open ON (Native Animation)", spec.openEnabled)
        assertTrue("fresh default close ON (Native Animation)", spec.closeEnabled)
        assertTrue(spec.editEnabled)
        assertEquals(420, spec.duration)
        assertEquals(18, spec.radius)
        assertEquals(MotionStyle.TRADITIONAL, spec.openStyle)
        assertEquals(MotionStyle.VERTICAL_SLIDE, spec.closeStyle)
        assertFalse(spec.closeFollowsIcon)
        assertTrue(spec.unlocked)
        assertEquals(2, spec.entrance)
        assertEquals(5, spec.preset)
        // Preset 5 points are resolved directly from the preset table (no freeform Bezier editor).
        assertEquals(MotionSpec.presets[5][0] / 1000f, spec.points[0], 0.0001f)
        assertEquals(MotionSpec.presets[5][3] / 1000f, spec.points[3], 0.0001f)
        // Legacy custom curve storage id 5 maps cleanly onto the closest keypad-friendly preset.
        val customLegacy = legacy().apply {
            values["motion.preset"] = 5
            values["motion.p0"] = 10
            values["motion.p1"] = 10
            values["motion.p2"] = 990
            values["motion.p3"] = 990
        }
        assertEquals(0, MotionSpec(customLegacy).preset)

        // Legacy close with follow=true maps to MODERN icon-following.
        val followPrefs = legacy().apply { values["motion.follow"] = true }
        assertEquals(MotionStyle.MODERN, MotionSpec(followPrefs).closeStyle)
        assertTrue(MotionSpec(followPrefs).closeFollowsIcon)

        // Legacy close=1 with follow=false maps to CENTER_SCALE.
        val shrinkPrefs = legacy().apply { values["motion.close"] = 1 }
        assertEquals(MotionStyle.CENTER_SCALE, MotionSpec(shrinkPrefs).closeStyle)

        // Legacy open=0..5 map cleanly onto semantic styles.
        assertEquals(MotionStyle.CENTER_SCALE, MotionStyle.fromLegacyOpen(0))
        assertEquals(MotionStyle.VERTICAL_SLIDE, MotionStyle.fromLegacyOpen(1))
        assertEquals(MotionStyle.MODERN, MotionStyle.fromLegacyOpen(2))
        assertEquals(MotionStyle.TRADITIONAL, MotionStyle.fromLegacyOpen(3))
        assertEquals(MotionStyle.MODERN, MotionStyle.fromLegacyOpen(4))
        assertEquals(MotionStyle.FLIPPING_TILE, MotionStyle.fromLegacyOpen(5))

        // Removed presets migrate safely: FLYING_TILES -> FLIPPING_TILE_PRO, TRADITIONAL_PRO -> TRADITIONAL, MODERN_PRO -> MODERN.
        assertEquals(MotionStyle.FLIPPING_TILE_PRO, MotionStyle.fromNameOrNull("FLYING_TILES"))
        assertEquals(MotionStyle.TRADITIONAL, MotionStyle.fromNameOrNull("TRADITIONAL_PRO"))
        assertEquals(MotionStyle.MODERN, MotionStyle.fromNameOrNull("MODERN_PRO"))
        val removedFlying = MemoryPrefs().apply {
            values["motion.openStyle"] = "FLYING_TILES"
            values["motion.closeStyle"] = "FLYING_TILES"
        }
        assertEquals(MotionStyle.FLIPPING_TILE_PRO, MotionSpec(removedFlying).openStyle)
        assertEquals(MotionStyle.FLIPPING_TILE_PRO, MotionSpec(removedFlying).closeStyle)
        val removedPro = MemoryPrefs().apply {
            values["motion.openStyle"] = "TRADITIONAL_PRO"
            values["motion.closeStyle"] = "MODERN_PRO"
        }
        assertEquals(MotionStyle.TRADITIONAL, MotionSpec(removedPro).openStyle)
        assertEquals(MotionStyle.MODERN, MotionSpec(removedPro).closeStyle)
    }

    @Test fun maskIconSizeClampsToValidRangeWithDefault64() {
        val big = MemoryPrefs(); big.values["motion.maskIconSizeDp"] = 400
        assertEquals(128, MotionSpec(big).maskIconSizeDp)
        val small = MemoryPrefs(); small.values["motion.maskIconSizeDp"] = 4
        assertEquals(32, MotionSpec(small).maskIconSizeDp)
        assertEquals(64, MotionSpec(MemoryPrefs()).maskIconSizeDp)
    }

    @Test fun allThirtySixOpenCloseStyleMixesRoundTripIndependently() {
        val prefs = MemoryPrefs()
        assertEquals(6, MotionStyle.ordered.size)
        for (open in MotionStyle.ordered) for (close in MotionStyle.ordered) {
            val spec = MotionSpec(prefs)
            spec.openStyle = open
            spec.closeStyle = close
            spec.save(prefs)

            assertEquals(open.name, prefs.values["motion.openStyle"])
            assertEquals(close.name, prefs.values["motion.closeStyle"])

            val reloaded = MotionSpec(prefs)
            assertEquals(open, reloaded.openStyle)
            assertEquals(close, reloaded.closeStyle)
            assertEquals(close.followsIcon, reloaded.closeFollowsIcon)
        }
    }

    @Test fun switchesAndCustomCurveRoundTripIndependently() {
        for (open in listOf(true, false)) for (close in listOf(true, false))
            for (edit in listOf(true, false)) for (custom in listOf(false, true)) {
                val prefs = MemoryPrefs()
                val spec = MotionSpec(prefs)
                spec.openEnabled = open
                spec.closeEnabled = close
                spec.editEnabled = edit
                spec.customCurve = custom
                spec.openStyle = MotionStyle.TRADITIONAL
                spec.closeStyle = MotionStyle.MODERN
                spec.save(prefs)

                val reloaded = MotionSpec(prefs)
                assertEquals(open, reloaded.openEnabled)
                assertEquals(close, reloaded.closeEnabled)
                assertEquals(edit, reloaded.editEnabled)
                assertEquals(custom, reloaded.customCurve)
                assertEquals(MotionStyle.TRADITIONAL, reloaded.openStyle)
                assertEquals(MotionStyle.MODERN, reloaded.closeStyle)
            }
    }

    @Test fun savingDefaultsWritesFreshInstallFlippingTileWithMasksOn() {
        val prefs = MemoryPrefs()
        MotionSpec(prefs).save(prefs)
        assertEquals(true, prefs.values["motion.openEnabled"])
        assertEquals(true, prefs.values["motion.closeEnabled"])
        assertEquals(1, prefs.values["motion.openEngineMode"])
        assertEquals(1, prefs.values["motion.closeEngineMode"])
        assertEquals("FLIPPING_TILE_PRO", prefs.values["motion.openStyle"])
        assertEquals("FLIPPING_TILE_PRO", prefs.values["motion.closeStyle"])
        assertEquals(true, prefs.values["motion.openMaskEnabled"])
        assertEquals(true, prefs.values["motion.closeMaskEnabled"])
        assertEquals(true, prefs.values["motion.maskEnabled"])
        assertEquals(220, prefs.values["motion.maskDurationMs"])
        assertEquals(0, prefs.values["motion.maskColor"])
        assertEquals(false, prefs.values["motion.keepConstantCornerRadius"])
        assertEquals(false, prefs.values["motion.drawerLayeredAnimEnabled"])
        assertEquals(true, prefs.values["motion.overlay"])
        assertEquals(true, prefs.values["motion.overlayIcon"])
        assertEquals(true, prefs.values["motion.closeOverlay"])
        assertEquals(true, prefs.values["motion.closeOverlayIcon"])
        assertEquals(true, prefs.values["motion.openTileFade"])
        assertEquals(true, prefs.values["motion.closeTileFade"])
        assertEquals(false, prefs.values["motion.customCurve"])
        assertEquals(true, prefs.values["motion.editEnabled"])
        assertEquals(350, prefs.values["motion.duration"])
        assertEquals(350, prefs.values["motion.closeDuration"])
        assertEquals(22, prefs.values["motion.radius"])
        assertEquals(0, prefs.values["motion.followMode"])
        assertEquals(false, prefs.values["motion.unlock"])
    }

    @Test fun steplessMaskDurationAndLegacyMaskMigrationRoundTripCleanly() {
        // Legacy prefs without motion.openMaskEnabled / closeMaskEnabled migrate cleanly from overlay/closeOverlay.
        val legacyOpenOff = MemoryPrefs().apply { values["motion.overlay"] = false }
        assertTrue(MotionSpec(legacyOpenOff).openMaskEnabled)
        assertTrue(MotionSpec(legacyOpenOff).closeMaskEnabled)
        val legacyCloseOff = MemoryPrefs().apply { values["motion.closeOverlay"] = false }
        assertTrue(MotionSpec(legacyCloseOff).openMaskEnabled)
        assertTrue(MotionSpec(legacyCloseOff).closeMaskEnabled)

        val prefs = MemoryPrefs()
        for (openM in listOf(false, true)) for (closeM in listOf(false, true))
            for (constR in listOf(false, true)) for (layered in listOf(false, true)) {
                val spec = MotionSpec(prefs)
                spec.openMaskEnabled = openM
                spec.closeMaskEnabled = closeM
                spec.keepConstantCornerRadius = constR
                spec.drawerLayeredAnimEnabled = layered
                spec.maskDurationMs = 235
                spec.transitionMaskColor = 0xFF1C1F24.toInt()
                spec.save(prefs)
                val restored = MotionSpec(prefs)
                assertEquals(openM, prefs.values["motion.openMaskEnabled"])
            assertTrue(restored.openMaskEnabled)
                assertEquals(closeM, prefs.values["motion.closeMaskEnabled"])
            assertTrue(restored.closeMaskEnabled)
                assertEquals(constR, restored.keepConstantCornerRadius)
                assertEquals(layered, restored.drawerLayeredAnimEnabled)
                assertEquals(235, restored.maskDurationMs)
                assertEquals(0xFF1C1F24.toInt(), restored.transitionMaskColor)
            }

        // Hex color parser/formatter validation (with and without #, plus ARGB and invalid rejection).
        assertEquals(0xFFF7F8FA.toInt(), MaskColorPicker.parseHex("#F7F8FA"))
        assertEquals(0xFF121417.toInt(), MaskColorPicker.parseHex("121417"))
        assertEquals(0x805482B8.toInt(), MaskColorPicker.parseHex("#805482B8"))
        assertEquals(null, MaskColorPicker.parseHex("#ZZZZZZ"))
        assertEquals(null, MaskColorPicker.parseHex("#123"))
        assertEquals("#F7F8FA", MaskColorPicker.formatHex(0xFFF7F8FA.toInt()))
        assertEquals("#805482B8", MaskColorPicker.formatHex(0x805482B8.toInt()))
    }

    @Test fun durationScalingPreservesEachStyleTempoAcrossRange() {
        val prefs = MemoryPrefs()
        val spec = MotionSpec(prefs)
        assertEquals(350, spec.duration)
        assertEquals(350, spec.closeDuration)
        assertEquals(470L, spec.openDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(470L, spec.closeDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(470L, spec.openDurationMs(MotionStyle.VERTICAL_SLIDE))
        assertEquals(470L, spec.closeDurationMs(MotionStyle.VERTICAL_SLIDE))
        // CENTER_SCALE Close uses the exact same responsive ease-out curve as CENTER_SCALE Open.
        val openCurvePts = FloatArray(4)
        val closeCurvePts = FloatArray(4)
        MotionStyle.CENTER_SCALE.copyCurve(true, openCurvePts)
        MotionStyle.CENTER_SCALE.copyCurve(false, closeCurvePts)
        for (i in openCurvePts.indices) assertEquals(openCurvePts[i], closeCurvePts[i], 0f)
        for (style in MotionStyle.ordered) {
            assertEquals(style.defaultOpenMs.toLong(), spec.openDurationMs(style))
            assertEquals(style.defaultCloseMs.toLong(), spec.closeDurationMs(style))
        }
        // Open and Close durations scale completely independently.
        spec.duration = 700 // 2x slower open (2 * 350), close stays 1x (350)
        assertEquals(MotionStyle.CENTER_SCALE.defaultOpenMs * 2L, spec.openDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(MotionStyle.CENTER_SCALE.defaultCloseMs.toLong(), spec.closeDurationMs(MotionStyle.CENTER_SCALE))
        spec.closeDuration = 175 // 0.5x faster close (175 / 350), open stays 2x
        assertEquals(MotionStyle.CENTER_SCALE.defaultOpenMs * 2L, spec.openDurationMs(MotionStyle.CENTER_SCALE))
        assertEquals(MotionStyle.CENTER_SCALE.defaultCloseMs / 2L, spec.closeDurationMs(MotionStyle.CENTER_SCALE))

        // Legacy preference upgrade: when motion.closeDuration is absent, safely inherit motion.duration.
        val legacyPrefs = MemoryPrefs().apply { values["motion.duration"] = 525 }
        val legacySpec = MotionSpec(legacyPrefs)
        assertEquals(525, legacySpec.duration)
        assertEquals(525, legacySpec.closeDuration)
        assertEquals(MotionStyle.CENTER_SCALE.defaultCloseMs * 3L / 2L, legacySpec.closeDurationMs(MotionStyle.CENTER_SCALE))
    }

    @Test fun everyStyleKeepsCustomTimingAndCurveAcrossReloads() {
        val prefs = MemoryPrefs()
        val spec = MotionSpec(prefs)
        val chosenPreset = 6
        val controls = MotionSpec.presets[chosenPreset]
        spec.usePreset(chosenPreset)
        spec.customCurve = true
        for (style in MotionStyle.ordered) for (ms in listOf(100, 467, 2000)) {
            spec.openStyle = style
            spec.closeStyle = style
            spec.duration = ms
            spec.save(prefs)
            assertEquals(style.name, prefs.values["motion.openStyle"])
            assertEquals(style.name, prefs.values["motion.closeStyle"])
            val restored = MotionSpec(prefs)
            assertEquals(style, restored.openStyle)
            assertEquals(style, restored.closeStyle)
            assertEquals(ms, restored.duration)
            assertTrue(restored.customCurve)
            assertEquals(chosenPreset, restored.preset)
            for (i in controls.indices) {
                assertEquals(controls[i], prefs.values["motion.p$i"])
                assertEquals(controls[i] / 1000f, restored.points[i], 0.0001f)
            }
        }
    }

    @Test fun previewNeverRevivesADisabledAnimation() {
        assertEquals(MotionPreview.OPEN, MotionPreview.resolve(MotionPreview.OPEN, true, true, true))
        assertEquals(MotionPreview.CLOSE, MotionPreview.resolve(MotionPreview.CLOSE, true, true, true))
        assertEquals(MotionPreview.UNLOCK, MotionPreview.resolve(MotionPreview.UNLOCK, true, true, true))

        assertEquals(MotionPreview.CLOSE, MotionPreview.resolve(MotionPreview.OPEN, false, true, true))
        assertEquals(MotionPreview.OPEN, MotionPreview.resolve(MotionPreview.CLOSE, true, false, true))
        assertEquals(MotionPreview.UNLOCK, MotionPreview.resolve(MotionPreview.UNLOCK, false, false, true))
        assertEquals(MotionPreview.UNLOCK, MotionPreview.resolve(MotionPreview.OPEN, false, false, true))
        assertEquals(MotionPreview.OPEN, MotionPreview.resolve(MotionPreview.UNLOCK, true, true, false))
        assertEquals(MotionPreview.CLOSE, MotionPreview.resolve(MotionPreview.CLOSE, false, true, false))

        assertEquals(MotionPreview.OPEN, MotionPreview.resolve(MotionPreview.NONE, true, false, false))
        assertEquals(MotionPreview.NONE, MotionPreview.resolve(MotionPreview.OPEN, false, false, false))
        assertEquals(MotionPreview.NONE, MotionPreview.resolve(MotionPreview.CLOSE, false, false, false))
        assertEquals(MotionPreview.NONE, MotionPreview.resolve(MotionPreview.UNLOCK, false, false, false))
    }

    @Test fun masksStayActiveAndTheTwoIconChoicesApplyIndependently() {
        for (mask in listOf(false, true)) for (icons in listOf(false, true)) {
            val prefs = MemoryPrefs()
            for (key in listOf("overlay", "closeOverlay", "openMaskEnabled", "closeMaskEnabled",
                "overlayIcon", "closeOverlayIcon", "maskEnabled")) prefs.values["motion.$key"] = mask
            val spec = MotionSpec(prefs)
            assertTrue(spec.openMaskEnabled && spec.closeMaskEnabled)
            assertTrue(spec.showIconOnOpenMask && spec.showIconOnCloseMask)
            spec.showIconOnOpenMask = icons
            spec.showIconOnCloseMask = !icons
            spec.save(prefs)
            val restored = MotionSpec(prefs)
            assertTrue(restored.openMaskEnabled && restored.closeMaskEnabled)
            assertEquals(icons, restored.showIconOnOpenMask)
            assertEquals(!icons, restored.showIconOnCloseMask)
            assertEquals(icons, prefs.values["motion.showIconOnOpenMask"])
            assertEquals(!icons, prefs.values["motion.showIconOnCloseMask"])
            assertEquals(icons, prefs.values["motion.showIconOnMask"])
        }
        // Legacy single key migrates to both directions.
        val legacy = MemoryPrefs()
        legacy.values["motion.showIconOnMask"] = false
        val legacySpec = MotionSpec(legacy)
        assertTrue(!legacySpec.showIconOnOpenMask && !legacySpec.showIconOnCloseMask)
        for (mode in listOf(MotionSpec.FOLLOW_SMART, MotionSpec.FOLLOW_FORCE)) {
            val prefs = MemoryPrefs()
            val spec = MotionSpec(prefs)
            spec.followMode = mode
            spec.save(prefs)
            assertEquals(mode, MotionSpec(prefs).followMode)
        }
        for (openFade in listOf(false, true)) for (closeFade in listOf(false, true)) {
            val prefs = MemoryPrefs()
            val spec = MotionSpec(prefs)
            spec.openTileFade = openFade
            spec.closeTileFade = closeFade
            spec.save(prefs)
            val restored = MotionSpec(prefs)
            assertEquals(openFade, restored.openTileFade)
            assertEquals(closeFade, restored.closeTileFade)
        }
    }
}
