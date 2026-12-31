package zes.grh.core.input

import android.content.SharedPreferences

/**
 * SharedPreferences codec for the touchpad → D-pad settings.
 *
 * Default is **OFF**: until the user enables it, [TouchpadDpadSettings.read] returns a config
 * whose [TouchpadDpadConfig.enabled] is false and [TouchpadDpadProcessor.feed] returns null.
 *
 * Only the five user-facing fields are persisted. Policy tuning constants
 * ([TouchpadDpadConfig.stepThreshold], [TouchpadDpadConfig.axisLockRatio],
 * [TouchpadDpadConfig.cooldownMs], [TouchpadDpadConfig.gestureTimeoutMs]) keep their defaults;
 * code may override them programmatically on the returned config.
 *
 * All keys are additive `input.touchpad.*` preferences and use plain Boolean / String values, so
 * they can be exported by `BackupCatalog` without a custom codec. Unknown or corrupt values
 * (including wrong preference types) fall back to safe defaults: OFF, HOME_ONLY, MEDIUM, no
 * inversion.
 *
 * Usage:
 * ```
 * val cfg = TouchpadDpadSettings.read(prefs)            // screen creation / reload
 * touchpadDpad.config = cfg
 * TouchpadDpadSettings.write(prefs, cfg.copy(enabled = true))
 * ```
 */
object TouchpadDpadSettings {
    /** Master opt-in, default false. */
    const val KEY_ENABLED = "input.touchpad.enabled"

    /** [TouchpadScope] wire name: `HOME_ONLY` / `HOME_AND_DRAWER` / `GLOBAL` (default HOME_ONLY). */
    const val KEY_SCOPE = "input.touchpad.scope"

    /** [TouchpadSensitivity] wire name: `LOW` / `MEDIUM` / `HIGH` (default MEDIUM). */
    const val KEY_SENSITIVITY = "input.touchpad.sensitivity"

    /** Natural-scroll style vertical reversal, default false (finger up → UP). */
    const val KEY_INVERT_VERTICAL = "input.touchpad.invertVertical"

    /** Natural-scroll style horizontal reversal, default false (finger right → RIGHT). */
    const val KEY_INVERT_HORIZONTAL = "input.touchpad.invertHorizontal"

    /** All keys owned by this codec; convenient for Settings reset and BackupCatalog allow-lists. */
    val ALL_KEYS: List<String> = listOf(
        KEY_ENABLED,
        KEY_SCOPE,
        KEY_SENSITIVITY,
        KEY_INVERT_VERTICAL,
        KEY_INVERT_HORIZONTAL
    )

    /** Cheap enabled check for hot paths (default false). */
    fun isEnabled(prefs: SharedPreferences): Boolean = readBool(prefs, KEY_ENABLED, false)

    /** Writes just the master switch, leaving the other persisted fields untouched. */
    fun setEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Reads the complete config. Never throws; invalid values fall back to safe defaults. */
    fun read(prefs: SharedPreferences): TouchpadDpadConfig = TouchpadDpadConfig(
        enabled = readBool(prefs, KEY_ENABLED, false),
        scope = TouchpadScope.fromWire(readString(prefs, KEY_SCOPE)),
        sensitivity = TouchpadSensitivity.fromWire(readString(prefs, KEY_SENSITIVITY)),
        invertVertical = readBool(prefs, KEY_INVERT_VERTICAL, false),
        invertHorizontal = readBool(prefs, KEY_INVERT_HORIZONTAL, false)
    )

    /**
     * Persists the five user-facing fields. Policy tuning constants in [config] are not written
     * (they keep their compiled defaults on the next [read]).
     */
    fun write(prefs: SharedPreferences, config: TouchpadDpadConfig) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_SCOPE, config.scope.name)
            .putString(KEY_SENSITIVITY, config.sensitivity.name)
            .putBoolean(KEY_INVERT_VERTICAL, config.invertVertical)
            .putBoolean(KEY_INVERT_HORIZONTAL, config.invertHorizontal)
            .apply()
    }

    /** Removes all five keys, restoring the default (disabled) configuration. */
    fun clear(prefs: SharedPreferences) {
        val e = prefs.edit()
        ALL_KEYS.forEach { e.remove(it) }
        e.apply()
    }

    private fun readBool(prefs: SharedPreferences, key: String, default: Boolean): Boolean =
        runCatching { prefs.getBoolean(key, default) }.getOrDefault(default)

    private fun readString(prefs: SharedPreferences, key: String): String? =
        runCatching { prefs.getString(key, null) }.getOrNull()
}
