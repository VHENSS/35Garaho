package zes.grh.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SharedPreferences codec tests for the touchpad → D-pad settings: default OFF, five persisted
 * keys, enum wire parsing, corrupt-value fallback, partial enable toggle and clear().
 */
class TouchpadDpadSettingsTest {
    @Test fun defaultReadIsOptInAndUsesSafeDefaults() {
        val cfg = TouchpadDpadSettings.read(TouchpadTestPrefs())
        assertEquals(TouchpadDpadConfig(), cfg)
        assertFalse(cfg.enabled)
        assertEquals(TouchpadScope.HOME_ONLY, cfg.scope)
        assertEquals(TouchpadSensitivity.MEDIUM, cfg.sensitivity)
        assertFalse(TouchpadDpadSettings.isEnabled(TouchpadTestPrefs()))
    }

    @Test fun allKeysContractMatchesThePersistedSurface() {
        assertEquals(
            listOf(
                "input.touchpad.enabled",
                "input.touchpad.scope",
                "input.touchpad.sensitivity",
                "input.touchpad.invertVertical",
                "input.touchpad.invertHorizontal"
            ),
            TouchpadDpadSettings.ALL_KEYS
        )
        assertEquals(5, TouchpadDpadSettings.ALL_KEYS.toSet().size)
        assertEquals(5, TouchpadDpadSettings.ALL_KEYS.size)
    }

    @Test fun writeThenReadRoundTripsAllPersistedFields() {
        val prefs = TouchpadTestPrefs()
        val written = TouchpadDpadConfig(
            enabled = true,
            scope = TouchpadScope.GLOBAL,
            sensitivity = TouchpadSensitivity.HIGH,
            invertVertical = true,
            invertHorizontal = true
        )
        TouchpadDpadSettings.write(prefs, written)

        assertEquals(
            TouchpadDpadConfig(
                enabled = true,
                scope = TouchpadScope.GLOBAL,
                sensitivity = TouchpadSensitivity.HIGH,
                invertVertical = true,
                invertHorizontal = true
            ),
            TouchpadDpadSettings.read(prefs)
        )
        assertEquals(true, prefs.map[TouchpadDpadSettings.KEY_ENABLED])
        assertEquals("GLOBAL", prefs.map[TouchpadDpadSettings.KEY_SCOPE])
        assertEquals("HIGH", prefs.map[TouchpadDpadSettings.KEY_SENSITIVITY])
        assertEquals(true, prefs.map[TouchpadDpadSettings.KEY_INVERT_VERTICAL])
        assertEquals(true, prefs.map[TouchpadDpadSettings.KEY_INVERT_HORIZONTAL])
        assertEquals(TouchpadDpadSettings.ALL_KEYS.toSet(), prefs.map.keys)
        assertTrue(TouchpadDpadSettings.isEnabled(prefs))
    }

    @Test fun everyScopeAndSensitivityValueRoundTrips() {
        for (scope in TouchpadScope.values()) {
            for (sensitivity in TouchpadSensitivity.values()) {
                val prefs = TouchpadTestPrefs()
                val cfg = TouchpadDpadConfig(
                    enabled = true,
                    scope = scope,
                    sensitivity = sensitivity,
                    invertVertical = sensitivity == TouchpadSensitivity.LOW,
                    invertHorizontal = scope == TouchpadScope.GLOBAL
                )
                TouchpadDpadSettings.write(prefs, cfg)
                assertEquals(cfg, TouchpadDpadSettings.read(prefs))
            }
        }
    }

    @Test fun wireParsingIsCaseInsensitiveAndAcceptsShortOrNumericAliases() {
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadScope.fromWire(null))
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadScope.fromWire("home_only"))
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadScope.fromWire("HOME"))
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadScope.fromWire("0"))
        assertEquals(TouchpadScope.HOME_AND_DRAWER, TouchpadScope.fromWire("home_and_drawer"))
        assertEquals(TouchpadScope.HOME_AND_DRAWER, TouchpadScope.fromWire("home_drawer"))
        assertEquals(TouchpadScope.HOME_AND_DRAWER, TouchpadScope.fromWire("1"))
        assertEquals(TouchpadScope.GLOBAL, TouchpadScope.fromWire("global"))
        assertEquals(TouchpadScope.GLOBAL, TouchpadScope.fromWire("2"))
        assertEquals(TouchpadScope.HOME_ONLY, TouchpadScope.fromWire("bogus"))

        assertEquals(TouchpadSensitivity.MEDIUM, TouchpadSensitivity.fromWire(null))
        assertEquals(TouchpadSensitivity.LOW, TouchpadSensitivity.fromWire("low"))
        assertEquals(TouchpadSensitivity.LOW, TouchpadSensitivity.fromWire("0"))
        assertEquals(TouchpadSensitivity.MEDIUM, TouchpadSensitivity.fromWire("MEDIUM"))
        assertEquals(TouchpadSensitivity.MEDIUM, TouchpadSensitivity.fromWire("1"))
        assertEquals(TouchpadSensitivity.HIGH, TouchpadSensitivity.fromWire("high"))
        assertEquals(TouchpadSensitivity.HIGH, TouchpadSensitivity.fromWire("2"))
        assertEquals(TouchpadSensitivity.MEDIUM, TouchpadSensitivity.fromWire("bogus"))
    }

    @Test fun lowercaseWireValuesFromOlderBuildsStillParse() {
        val prefs = TouchpadTestPrefs()
        prefs.edit()
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, true)
            .putString(TouchpadDpadSettings.KEY_SCOPE, "home_drawer")
            .putString(TouchpadDpadSettings.KEY_SENSITIVITY, "low")
            .apply()

        val cfg = TouchpadDpadSettings.read(prefs)
        assertTrue(cfg.enabled)
        assertEquals(TouchpadScope.HOME_AND_DRAWER, cfg.scope)
        assertEquals(TouchpadSensitivity.LOW, cfg.sensitivity)
    }

    @Test fun unknownOrWrongTypedValuesFallBackToSafeDefaults() {
        val prefs = TouchpadTestPrefs()
        prefs.edit()
            .putBoolean(TouchpadDpadSettings.KEY_ENABLED, true)
            .putString(TouchpadDpadSettings.KEY_SCOPE, "somewhere_else")
            .putInt(TouchpadDpadSettings.KEY_SENSITIVITY, 42)
            .putString(TouchpadDpadSettings.KEY_INVERT_VERTICAL, "yes")
            .putInt(TouchpadDpadSettings.KEY_INVERT_HORIZONTAL, 1)
            .apply()

        val cfg = TouchpadDpadSettings.read(prefs)
        assertTrue("valid enabled flag is kept", cfg.enabled)
        assertEquals("unknown scope falls back to HOME_ONLY", TouchpadScope.HOME_ONLY, cfg.scope)
        assertEquals("wrong-typed sensitivity falls back to MEDIUM", TouchpadSensitivity.MEDIUM, cfg.sensitivity)
        assertFalse(cfg.invertVertical)
        assertFalse(cfg.invertHorizontal)
    }

    @Test fun setEnabledTouchesOnlyTheMasterSwitch() {
        val prefs = TouchpadTestPrefs()
        val base = TouchpadDpadConfig(
            enabled = true,
            scope = TouchpadScope.HOME_AND_DRAWER,
            sensitivity = TouchpadSensitivity.LOW,
            invertVertical = true,
            invertHorizontal = true
        )
        TouchpadDpadSettings.write(prefs, base)

        TouchpadDpadSettings.setEnabled(prefs, false)
        assertFalse(TouchpadDpadSettings.isEnabled(prefs))
        assertEquals(TouchpadScope.HOME_AND_DRAWER, TouchpadDpadSettings.read(prefs).scope)
        assertEquals(TouchpadSensitivity.LOW, TouchpadDpadSettings.read(prefs).sensitivity)
        assertTrue(TouchpadDpadSettings.read(prefs).invertVertical)
        assertTrue(TouchpadDpadSettings.read(prefs).invertHorizontal)

        TouchpadDpadSettings.setEnabled(prefs, true)
        assertTrue(TouchpadDpadSettings.read(prefs).enabled)
    }

    @Test fun writeDoesNotPersistPolicyTuningAndDoesNotTouchForeignKeys() {
        val prefs = TouchpadTestPrefs()
        prefs.edit().putInt("key.debounceMs", 35).apply()
        val tuned = TouchpadDpadConfig(
            enabled = true,
            stepThreshold = 0.25f,
            axisLockRatio = 1.5f,
            cooldownMs = 5L,
            gestureTimeoutMs = 50L
        )
        TouchpadDpadSettings.write(prefs, tuned)

        val read = TouchpadDpadSettings.read(prefs)
        assertEquals(1.0f, read.stepThreshold, 0f)
        assertEquals(1.25f, read.axisLockRatio, 0f)
        assertEquals(90L, read.cooldownMs)
        assertEquals(200L, read.gestureTimeoutMs)
        assertEquals(35, prefs.getInt("key.debounceMs", -1))
        assertEquals(6, prefs.map.size) // 5 owned + 1 foreign
    }

    @Test fun clearRemovesOnlyOwnKeysAndRestoresDefaults() {
        val prefs = TouchpadTestPrefs()
        prefs.edit().putString("visual.theme", "2").apply()
        TouchpadDpadSettings.write(
            prefs,
            TouchpadDpadConfig(enabled = true, scope = TouchpadScope.GLOBAL, sensitivity = TouchpadSensitivity.HIGH)
        )
        TouchpadDpadSettings.clear(prefs)

        assertEquals(TouchpadDpadConfig(), TouchpadDpadSettings.read(prefs))
        for (key in TouchpadDpadSettings.ALL_KEYS) assertFalse(prefs.contains(key))
        assertEquals("2", prefs.getString("visual.theme", null))
    }

    @Test fun persistedConfigDrivesThePureProcessorEndToEnd() {
        val prefs = TouchpadTestPrefs()
        val disabled = TouchpadDpadSettings.read(prefs)
        assertNull(
            "default-OFF prefs must not produce steps",
            TouchpadDpadProcessor(disabled).feed(1f, 0f, TouchpadSource.TOUCHPAD, 1_000L)
        )

        TouchpadDpadSettings.write(
            prefs,
            TouchpadDpadConfig(enabled = true, sensitivity = TouchpadSensitivity.HIGH, invertVertical = true)
        )
        val enabled = TouchpadDpadSettings.read(prefs)
        assertTrue(enabled.enabled)
        assertEquals(TouchpadSensitivity.HIGH, enabled.sensitivity)

        val p = TouchpadDpadProcessor(enabled)
        val step = p.feed(0f, -0.5f, TouchpadSource.TOUCHPAD, 1_000L)!!
        assertEquals("HIGH threshold 0.5 + invertVertical", TouchpadDirection.DOWN, step.direction)
        assertEquals(TouchpadSource.TOUCHPAD, step.source)
    }
}
