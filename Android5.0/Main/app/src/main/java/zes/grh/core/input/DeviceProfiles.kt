package zes.grh.core.input

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.KeyEvent
import zes.grh.core.keypad.GarahoKey

/**
 * Six device operation presets for the multi-device input layer.
 *
 * The first preset ([GARAHO_FLIP]) is the calibrated Japanese flip-phone (KYF42) four-softkey
 * layout. On that preset the new input layer is completely inert: no remap, no extra key path
 * and no long-press change is ever applied, so existing scanCode softkeys / OEM native bar
 * behaviour stays byte-for-byte identical.
 */
enum class DevicePreset(val id: String, val labelRes: String) {
    /** Japanese flip phone with four physical softkeys (KYF42 default, zero regression). */
    GARAHO_FLIP("garaho_flip", "device_input_preset_garaho"),
    /** Touchscreen 9-key phone without softkeys. */
    TOUCH_T9("touch_t9", "device_input_preset_touch_t9"),
    /** Non-touch 9-key phone without softkeys. */
    KEYPAD_T9("keypad_t9", "device_input_preset_keypad_t9"),
    /** Full QWERTY keyboard with a real D-pad. */
    QWERTY_DPAD("qwerty_dpad", "device_input_preset_qwerty_dpad"),
    /** Full QWERTY keyboard without a D-pad, with a capacitive/optical touchpad. */
    QWERTY_TOUCHPAD("qwerty_touchpad", "device_input_preset_qwerty_touchpad"),
    /** Full QWERTY keyboard without a D-pad and without a touchpad. */
    QWERTY_PLAIN("qwerty_plain", "device_input_preset_qwerty_plain");

    /** True only for the calibrated Garaho four-softkey mode (all new mappings are bypassed). */
    val isGaraho: Boolean get() = this == GARAHO_FLIP
    /** Softkey-substitute defaults (`*` = lower-left, `#` = lower-right) apply to other presets. */
    val usesSoftkeySubstitutes: Boolean get() = this != GARAHO_FLIP

    companion object {
        val DEFAULT: DevicePreset = GARAHO_FLIP

        fun fromId(raw: String?): DevicePreset = values().firstOrNull { it.id == raw } ?: DEFAULT
    }
}

/** Hardware capabilities consumed by the pure preset detector. */
data class DeviceHardware(
    val manufacturer: String = "",
    val model: String = "",
    val hasTouchscreen: Boolean = false,
    val hasQwertyKeyboard: Boolean = false,
    val hasDpad: Boolean = false,
    val hasTouchpad: Boolean = false
)

/**
 * First-run "smart default" detection.
 *
 * A KYOCERA / KYF device always selects the GARAHO flip preset (so existing KYF42 installs keep
 * the exact four-softkey mapping). Other devices are classified from their keyboard / navigation
 * capabilities and fall back to the closest 9-key preset.
 */
object DevicePresetDetector {
    fun detect(hw: DeviceHardware): DevicePreset {
        val name = (hw.manufacturer + " " + hw.model).lowercase()
        if (name.contains("kyocera") || name.contains("kyf")) return DevicePreset.GARAHO_FLIP
        if (hw.hasQwertyKeyboard) {
            return when {
                hw.hasDpad -> DevicePreset.QWERTY_DPAD
                hw.hasTouchpad -> DevicePreset.QWERTY_TOUCHPAD
                else -> DevicePreset.QWERTY_PLAIN
            }
        }
        return if (hw.hasTouchscreen) DevicePreset.TOUCH_T9 else DevicePreset.KEYPAD_T9
    }

    /** Reads Android's configuration / package-manager capabilities and applies [detect]. */
    fun detectFor(context: Context): DevicePreset {
        val cfg = context.resources.configuration
        val touch = runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        }.getOrDefault(false) || cfg.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH
        val qwerty = cfg.keyboard == Configuration.KEYBOARD_QWERTY
        val dpad = cfg.navigation == Configuration.NAVIGATION_DPAD
        val touchpad = cfg.navigation == Configuration.NAVIGATION_TRACKBALL ||
            cfg.navigation == Configuration.NAVIGATION_WHEEL
        return detect(
            DeviceHardware(
                manufacturer = Build.MANUFACTURER ?: "",
                model = Build.MODEL ?: "",
                hasTouchscreen = touch,
                hasQwertyKeyboard = qwerty,
                hasDpad = dpad,
                hasTouchpad = touchpad && !dpad
            )
        )
    }
}

/**
 * Live SharedPreferences view of the device-preset / remap settings.
 *
 * Every getter reads the preference store directly so a change made in Settings takes effect for
 * the very next key event (no stale in-memory snapshot). Defaults are chosen so that an install
 * that never visits Settings behaves exactly like before: preset = GARAHO_FLIP, remaps unset,
 * single-key navigation off, long-press OK menu on.
 */
class DeviceInputConfig(private val prefs: SharedPreferences) {
    var preset: DevicePreset
        get() = DevicePreset.fromId(prefs.getString(KEY_PRESET, null))
        set(value) { prefs.edit().putString(KEY_PRESET, value.id).apply() }

    val isGarahoPreset: Boolean get() = preset == DevicePreset.GARAHO_FLIP

    var softLeftKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_SOFT_LEFT, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_SOFT_LEFT, value.coerceAtLeast(0)).apply() }

    var softRightKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_SOFT_RIGHT, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_SOFT_RIGHT, value.coerceAtLeast(0)).apply() }

    var confirmKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_CONFIRM, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_CONFIRM, value.coerceAtLeast(0)).apply() }

    var upKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_UP, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_UP, value.coerceAtLeast(0)).apply() }

    var downKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_DOWN, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_DOWN, value.coerceAtLeast(0)).apply() }

    var leftKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_LEFT, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_LEFT, value.coerceAtLeast(0)).apply() }

    var rightKeyCode: Int
        get() = prefs.getInt(KEY_REMAP_RIGHT, 0)
        set(value) { prefs.edit().putInt(KEY_REMAP_RIGHT, value.coerceAtLeast(0)).apply() }

    /** Long-press OK / Enter opens the Home quick (context) menu on non-GARAHO presets. */
    var longPressOkMenu: Boolean
        get() = prefs.getBoolean(KEY_LONG_OK_MENU, true)
        set(value) { prefs.edit().putBoolean(KEY_LONG_OK_MENU, value).apply() }

    /** Optional single-key D-pad navigation (plain IJKL / WASD). Off by default. */
    var singleKeyNav: Boolean
        get() = prefs.getBoolean(KEY_SINGLE_KEY_NAV, false)
        set(value) { prefs.edit().putBoolean(KEY_SINGLE_KEY_NAV, value).apply() }

    /** `ijkl` (default) or `wasd`. Used by single-key navigation. */
    var navLayout: String
        get() = if (prefs.getString(KEY_NAV_LAYOUT, LAYOUT_IJKL) == LAYOUT_WASD) LAYOUT_WASD else LAYOUT_IJKL
        set(value) {
            prefs.edit().putString(KEY_NAV_LAYOUT, if (value == LAYOUT_WASD) LAYOUT_WASD else LAYOUT_IJKL).apply()
        }

    /**
     * Recorded full key bindings for the seven remap slots (the press-any-key recorder's
     * encoded Strings, or legacy Int keyCodes). Read live from prefs so a recording takes
     * effect on the very next key event; this is the additive decode hook for [DeviceInputLayer].
     */
    fun remapOverrides(): Map<KeyRecorderSlot, KeyBinding> = KeyRecorderStore.readOverrides(prefs)

    /** Effective physical keyCode for the lower-left softkey action (`*` unless remapped). */
    fun effectiveSoftLeftKeyCode(): Int = softLeftKeyCode.takeIf { it > 0 } ?: KeyEvent.KEYCODE_STAR

    /** Effective physical keyCode for the lower-right softkey action (`#` unless remapped). */
    fun effectiveSoftRightKeyCode(): Int = softRightKeyCode.takeIf { it > 0 } ?: KeyEvent.KEYCODE_POUND

    /**
     * Restores every remap / extra-input option to its preset default; keeps the preset.
     * Also clears the seven recorded full-binding Strings (`device.remap.binding.*`).
     */
    fun resetMappings() {
        prefs.edit()
            .putInt(KEY_REMAP_SOFT_LEFT, 0)
            .putInt(KEY_REMAP_SOFT_RIGHT, 0)
            .putInt(KEY_REMAP_CONFIRM, 0)
            .putInt(KEY_REMAP_UP, 0)
            .putInt(KEY_REMAP_DOWN, 0)
            .putInt(KEY_REMAP_LEFT, 0)
            .putInt(KEY_REMAP_RIGHT, 0)
            .putBoolean(KEY_LONG_OK_MENU, true)
            .putBoolean(KEY_SINGLE_KEY_NAV, false)
            .putString(KEY_NAV_LAYOUT, LAYOUT_IJKL)
            .apply()
        KeyRecorderStore.resetPreset(prefs)
    }

    companion object {
        const val KEY_PRESET = "device.preset"
        const val KEY_REMAP_SOFT_LEFT = "device.remap.softLeft"
        const val KEY_REMAP_SOFT_RIGHT = "device.remap.softRight"
        const val KEY_REMAP_CONFIRM = "device.remap.confirm"
        const val KEY_REMAP_UP = "device.remap.up"
        const val KEY_REMAP_DOWN = "device.remap.down"
        const val KEY_REMAP_LEFT = "device.remap.left"
        const val KEY_REMAP_RIGHT = "device.remap.right"
        const val KEY_LONG_OK_MENU = "device.longPressOkMenu"
        const val KEY_SINGLE_KEY_NAV = "device.singleKeyNav"
        const val KEY_NAV_LAYOUT = "device.navLayout"

        const val LAYOUT_IJKL = "ijkl"
        const val LAYOUT_WASD = "wasd"

        val ALL_KEYS: List<String> = listOf(
            KEY_PRESET, KEY_REMAP_SOFT_LEFT, KEY_REMAP_SOFT_RIGHT, KEY_REMAP_CONFIRM,
            KEY_REMAP_UP, KEY_REMAP_DOWN, KEY_REMAP_LEFT, KEY_REMAP_RIGHT,
            KEY_LONG_OK_MENU, KEY_SINGLE_KEY_NAV, KEY_NAV_LAYOUT
        ) + KeyRecorderStore.PREF_KEYS

        /** Persists the detected preset only on first run; an explicit user choice always wins. */
        fun ensureDetected(prefs: SharedPreferences, detected: DevicePreset): DevicePreset {
            if (!prefs.contains(KEY_PRESET)) {
                prefs.edit().putString(KEY_PRESET, detected.id).apply()
                return detected
            }
            return DevicePreset.fromId(prefs.getString(KEY_PRESET, null))
        }
    }
}

/**
 * Pure mapping policy for the extra input paths that only exist on non-GARAHO presets.
 *
 * Legacy keyCode-only policy. Recorded press-any-key bindings (metaState/scanCode/longPress)
 * are resolved by [DeviceInputLayer] BEFORE this policy; anything without a recorded match
 * falls through here unchanged.
 *
 * Returns the logical [GarahoKey] that should be processed instead of the raw resolved key, or
 * null when the legacy path should handle the event untouched. Precedence:
 *   1. explicit remaps from Settings (softkeys, confirm, four directions)
 *   2. BACKSPACE → Back (outside text fields; the text-focus guard is enforced by the caller)
 *   3. TAB → Down, Shift+TAB → Up
 *   4. Alt/Sym + IJKL (or WASD) → D-pad
 *   5. optional single-key navigation (chosen layout only)
 *
 * GARAHO_FLIP returns null for every key, guaranteeing zero change for KYF42.
 */
object DeviceInputPolicy {
    private const val ALT_MASK = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON
    private const val SYM_MASK = KeyEvent.META_SYM_ON
    private const val SHIFT_MASK = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON
    private const val CTRL_MASK = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON
    private const val META_MASK = KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or KeyEvent.META_META_RIGHT_ON

    fun map(keyCode: Int, metaState: Int, config: DeviceInputConfig): GarahoKey? {
        if (config.preset.isGaraho) return null
        val alt = metaState and (ALT_MASK or SYM_MASK) != 0
        val shift = metaState and SHIFT_MASK != 0
        val ctrl = metaState and CTRL_MASK != 0
        val meta = metaState and META_MASK != 0

        // 1. Explicit remaps (Settings → Device preset → custom remapping).
        if (!ctrl && !meta) {
            if (keyCode == config.effectiveSoftLeftKeyCode()) return GarahoKey.SOFT_LEFT_BOTTOM
            if (keyCode == config.effectiveSoftRightKeyCode()) return GarahoKey.SOFT_RIGHT_BOTTOM
            if (config.confirmKeyCode > 0 && keyCode == config.confirmKeyCode) return GarahoKey.OK
            if (config.upKeyCode > 0 && keyCode == config.upKeyCode) return GarahoKey.DPAD_UP
            if (config.downKeyCode > 0 && keyCode == config.downKeyCode) return GarahoKey.DPAD_DOWN
            if (config.leftKeyCode > 0 && keyCode == config.leftKeyCode) return GarahoKey.DPAD_LEFT
            if (config.rightKeyCode > 0 && keyCode == config.rightKeyCode) return GarahoKey.DPAD_RIGHT
        }

        // 2. BACKSPACE as Back when no text field is focused (the layer enforces the guard).
        if (keyCode == KeyEvent.KEYCODE_DEL && !ctrl && !meta) return GarahoKey.BACK

        // 3. TAB / Shift+TAB list cycling.
        if (keyCode == KeyEvent.KEYCODE_TAB && !ctrl && !alt && !meta) {
            return if (shift) GarahoKey.DPAD_UP else GarahoKey.DPAD_DOWN
        }

        // 4. Alt / Sym + IJKL (or WASD) → D-pad. Both layouts are accepted under a modifier.
        if (alt && !ctrl && !meta) {
            letterToDpad(keyCode)?.let { return it }
        }

        // 5. Optional single-key navigation — only the chosen layout, never while typing.
        if (config.singleKeyNav && !alt && !shift && !ctrl && !meta) {
            val wasd = config.navLayout == DeviceInputConfig.LAYOUT_WASD
            val up = if (wasd) KeyEvent.KEYCODE_W else KeyEvent.KEYCODE_I
            val down = if (wasd) KeyEvent.KEYCODE_S else KeyEvent.KEYCODE_K
            val left = if (wasd) KeyEvent.KEYCODE_A else KeyEvent.KEYCODE_J
            val right = if (wasd) KeyEvent.KEYCODE_D else KeyEvent.KEYCODE_L
            when (keyCode) {
                up -> return GarahoKey.DPAD_UP
                down -> return GarahoKey.DPAD_DOWN
                left -> return GarahoKey.DPAD_LEFT
                right -> return GarahoKey.DPAD_RIGHT
            }
        }
        return null
    }

    /** IJKL or WASD letter → D-pad direction (used under Alt/Sym). */
    fun letterToDpad(keyCode: Int): GarahoKey? = when (keyCode) {
        KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_W -> GarahoKey.DPAD_UP
        KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_S -> GarahoKey.DPAD_DOWN
        KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_A -> GarahoKey.DPAD_LEFT
        KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_D -> GarahoKey.DPAD_RIGHT
        else -> null
    }
}

/**
 * Thin Android-facing adapter around [DeviceInputPolicy]: owns the live config + the text-focus
 * suspension callback. A `true` from [textInputFocused] disables every new mapping for that event
 * while leaving the existing GARAHO key dispatch untouched.
 *
 * Recorded press-any-key bindings ([KeyRecorderStore] / [KeyRecorderDispatch]) are matched
 * before the legacy keyCode-only policy so combos (`Ctrl+A`), scanCode-only OEM keys and
 * long-press bindings can be expressed. On the GARAHO flip preset the whole layer stays inert.
 */
class DeviceInputLayer(
    private val config: DeviceInputConfig,
    private val textInputFocused: () -> Boolean = { false }
) {
    /**
     * Short-press mapping for a hardware event. Recorded bindings need an exact normalized
     * metaState match (and are selected before the legacy policy); when nothing is recorded
     * the original [DeviceInputPolicy] result is returned unchanged.
     */
    fun map(keyCode: Int, metaState: Int, scanCode: Int = 0): GarahoKey? {
        if (textInputFocused()) return null
        if (!config.preset.isGaraho) {
            val overrides = config.remapOverrides()
            if (overrides.isNotEmpty()) {
                KeyRecorderDispatch.resolveOverride(
                    keyCode = keyCode,
                    scanCode = scanCode,
                    metaState = metaState,
                    longPress = false,
                    overrides = overrides
                )?.let { return KeyRecorderDispatch.logicalKeyFor(it) }
            }
        }
        return DeviceInputPolicy.map(keyCode, metaState, config)
    }

    /**
     * Recorded long-press target for a fresh DOWN, or null when the event is not a recorded
     * long-press binding. The controller schedules its long-press timer on this signal and
     * only fires the target after the hold threshold (short press/release stays unaffected).
     */
    fun mapLongPress(keyCode: Int, metaState: Int, scanCode: Int = 0): GarahoKey? {
        if (textInputFocused()) return null
        if (config.preset.isGaraho) return null
        val overrides = config.remapOverrides()
        if (overrides.isEmpty()) return null
        val slot = KeyRecorderDispatch.resolveOverride(
            keyCode = keyCode,
            scanCode = scanCode,
            metaState = metaState,
            longPress = true,
            overrides = overrides
        ) ?: return null
        return KeyRecorderDispatch.logicalKeyFor(slot)
    }
}

/**
 * Legacy fixed keyCode candidates retained for backwards compatibility (label lookups and the
 * pre-recorder tests). Settings now opens [zes.grh.garaho.KeyRecorderDialog] and stores full
 * [KeyBinding]s through [KeyRecorderStore]; these lists no longer build the remap rows.
 */
object DeviceInputChoices {
    /** 0 means "use the preset default". */
    val softkey: List<Int> = listOf(
        0,
        KeyEvent.KEYCODE_STAR,
        KeyEvent.KEYCODE_POUND,
        KeyEvent.KEYCODE_MENU,
        KeyEvent.KEYCODE_DEL,
        KeyEvent.KEYCODE_TAB,
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_LEFT_BRACKET,
        KeyEvent.KEYCODE_RIGHT_BRACKET
    )

    val confirm: List<Int> = listOf(
        0,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_MENU,
        KeyEvent.KEYCODE_TAB,
        KeyEvent.KEYCODE_STAR,
        KeyEvent.KEYCODE_POUND
    )

    fun direction(key: GarahoKey): List<Int> = when (key) {
        GarahoKey.DPAD_UP -> listOf(0, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_W)
        GarahoKey.DPAD_DOWN -> listOf(0, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_S)
        GarahoKey.DPAD_LEFT -> listOf(0, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_J, KeyEvent.KEYCODE_A)
        GarahoKey.DPAD_RIGHT -> listOf(0, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_D)
        else -> listOf(0)
    }

    /** Resource key suffix for a picker option label. */
    fun labelKey(keyCode: Int): String = when (keyCode) {
        0 -> "device_input_key_default"
        KeyEvent.KEYCODE_STAR -> "device_input_key_star"
        KeyEvent.KEYCODE_POUND -> "device_input_key_pound"
        KeyEvent.KEYCODE_ENTER -> "device_input_key_enter"
        KeyEvent.KEYCODE_DPAD_CENTER -> "device_input_key_dpad_center"
        KeyEvent.KEYCODE_MENU -> "device_input_key_menu"
        KeyEvent.KEYCODE_DEL -> "device_input_key_backspace"
        KeyEvent.KEYCODE_TAB -> "device_input_key_tab"
        KeyEvent.KEYCODE_SPACE -> "device_input_key_space"
        KeyEvent.KEYCODE_LEFT_BRACKET -> "device_input_key_left_bracket"
        KeyEvent.KEYCODE_RIGHT_BRACKET -> "device_input_key_right_bracket"
        KeyEvent.KEYCODE_DPAD_UP -> "device_input_key_dpad_up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "device_input_key_dpad_down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "device_input_key_dpad_left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "device_input_key_dpad_right"
        KeyEvent.KEYCODE_I -> "device_input_key_i"
        KeyEvent.KEYCODE_J -> "device_input_key_j"
        KeyEvent.KEYCODE_K -> "device_input_key_k"
        KeyEvent.KEYCODE_L -> "device_input_key_l"
        KeyEvent.KEYCODE_W -> "device_input_key_w"
        KeyEvent.KEYCODE_A -> "device_input_key_a"
        KeyEvent.KEYCODE_S -> "device_input_key_s"
        KeyEvent.KEYCODE_D -> "device_input_key_d"
        else -> "device_input_key_default"
    }
}
