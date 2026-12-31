package zes.grh.core.input

import android.content.SharedPreferences
import android.view.KeyEvent
import zes.grh.core.keypad.GarahoKey

/**
 * Pure-JVM binding + state machine for the arbitrary physical-key recorder.
 *
 * A [KeyBinding] records the *real* hardware event that was seen:
 *  - `keyCode` and `scanCode` (both are stored so OEM keys reported as KEYCODE_UNKNOWN with a
 *    custom scanCode still round-trip),
 *  - the normalized modifier state (Ctrl / Alt / Shift / Meta / Sym / Fn, side-agnostic),
 *  - whether it is a short-press or a long-press (hold >= [KeyRecorderModel.LONG_PRESS_MS]).
 *
 * Bindings are encoded to a compact, forward-compatible String for SharedPreferences
 * (`KeyRecorderStore`), while the legacy `device.remap.*` Int keyCodes stay readable/writable
 * for the existing Settings rows and `DeviceInputPolicy`.
 *
 * The recorder only edits the seven existing `device_remap_*` slots:
 * soft-left, soft-right, confirm, up, down, left, right. Nothing is written until the model
 * is saved; Cancel and window dismissal discard the staged draft.
 */
data class KeyBinding(
    val keyCode: Int = 0,
    val scanCode: Int = 0,
    val metaState: Int = 0,
    val longPress: Boolean = false
) {
    /** Side-agnostic modifier mask (Ctrl/Alt/Shift/Meta/Sym/Fn only). */
    val normalizedMeta: Int get() = KeyModifiers.normalize(metaState)
    val isScanOnly: Boolean get() = keyCode <= 0 && scanCode > 0

    /**
     * True when this binding can also be represented by the legacy keyCode-only Int preference.
     * Modifier combinations, long presses and scan-only OEM keys need the encoded String and
     * must not be mirrored into `device.remap.*` (that would silently mis-apply them).
     */
    val isLegacyCompatible: Boolean
        get() = keyCode > 0 && normalizedMeta == 0 && !longPress

    /**
     * Does a real hardware event satisfy this binding? Modifier state and short/long press must
     * match exactly. A real keyCode is authoritative; `KEYCODE_UNKNOWN` (0) falls back to the
     * recorded scanCode so custom OEM keys can be bound.
     */
    fun matches(keyCode: Int, scanCode: Int, metaState: Int, longPress: Boolean = false): Boolean {
        if (this.longPress != longPress) return false
        if (normalizedMeta != KeyModifiers.normalize(metaState)) return false
        return if (this.keyCode > 0) this.keyCode == keyCode
        else this.scanCode > 0 && this.scanCode == scanCode
    }

    /**
     * Two bindings describe the same physical combination (used for conflict detection).
     * The same keyCode with a different scanCode is still the same key, and a shared scanCode
     * collides even when one side only recorded a scan-only OEM key.
     */
    fun collidesWith(other: KeyBinding): Boolean {
        if (longPress != other.longPress) return false
        if (normalizedMeta != other.normalizedMeta) return false
        if (keyCode > 0 && other.keyCode > 0 && keyCode == other.keyCode) return true
        return scanCode > 0 && other.scanCode > 0 && scanCode == other.scanCode
    }
}

/** Canonical, side-agnostic representation of the KeyEvent modifier bits we record. */
object KeyModifiers {
    const val SHIFT: Int = KeyEvent.META_SHIFT_ON
    const val CTRL: Int = KeyEvent.META_CTRL_ON
    const val ALT: Int = KeyEvent.META_ALT_ON
    const val META: Int = KeyEvent.META_META_ON
    const val SYM: Int = KeyEvent.META_SYM_ON
    const val FUNCTION: Int = KeyEvent.META_FUNCTION_ON

    /** Display order used by the dialog badge: Ctrl + Alt + Shift + Meta + Sym + Fn. */
    val ORDER: List<Int> = listOf(CTRL, ALT, SHIFT, META, SYM, FUNCTION)

    private const val SHIFT_ANY =
        KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON
    private const val CTRL_ANY =
        KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON
    private const val ALT_ANY =
        KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON
    private const val META_ANY =
        KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or KeyEvent.META_META_RIGHT_ON

    /** Left/right modifier events are ignored while capturing; only the next real key is bound. */
    private val MODIFIER_KEY_CODES: Set<Int> = setOf(
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
        KeyEvent.KEYCODE_SYM, KeyEvent.KEYCODE_FUNCTION
    )

    /** Collapses left/right bits and lock states into the canonical six-modifier mask. */
    fun normalize(metaState: Int): Int {
        var out = 0
        if (metaState and SHIFT_ANY != 0) out = out or SHIFT
        if (metaState and CTRL_ANY != 0) out = out or CTRL
        if (metaState and ALT_ANY != 0) out = out or ALT
        if (metaState and META_ANY != 0) out = out or META
        if (metaState and SYM != 0) out = out or SYM
        if (metaState and FUNCTION != 0) out = out or FUNCTION
        return out
    }

    /** Canonical modifier bits present in [metaState], in badge order. */
    fun parts(metaState: Int): List<Int> {
        val m = normalize(metaState)
        return ORDER.filter { m and it != 0 }
    }

    fun isModifierKey(keyCode: Int): Boolean = keyCode in MODIFIER_KEY_CODES

    /** The canonical modifier bit contributed by a pure modifier keyCode (0 for other keys). */
    fun bitForKey(keyCode: Int): Int = when (keyCode) {
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> SHIFT
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> ALT
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> CTRL
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> META
        KeyEvent.KEYCODE_SYM -> SYM
        KeyEvent.KEYCODE_FUNCTION -> FUNCTION
        else -> 0
    }

    /**
     * Bare keyboard letters that the optional single-key D-pad navigation consumes for the
     * chosen layout (`ijkl` default, or `wasd`). Used only for conflict detection.
     */
    fun singleKeyNavLetter(keyCode: Int, navLayout: String): Char? {
        val wasd = navLayout == DeviceInputConfig.LAYOUT_WASD
        return when (keyCode) {
            KeyEvent.KEYCODE_I -> if (wasd) null else 'I'
            KeyEvent.KEYCODE_J -> if (wasd) null else 'J'
            KeyEvent.KEYCODE_K -> if (wasd) null else 'K'
            KeyEvent.KEYCODE_L -> if (wasd) null else 'L'
            KeyEvent.KEYCODE_W -> if (wasd) 'W' else null
            KeyEvent.KEYCODE_A -> if (wasd) 'A' else null
            KeyEvent.KEYCODE_S -> if (wasd) 'S' else null
            KeyEvent.KEYCODE_D -> if (wasd) 'D' else null
            else -> null
        }
    }
}

/**
 * String codec for [KeyBinding] in SharedPreferences.
 *
 * Format: `v1:kc=<keyCode>:sc=<scanCode>:meta=<normalizedMeta>:lp=<0|1>`
 * Decoding is deliberately tolerant: unknown fields are ignored, missing numeric fields
 * default to 0, and a legacy plain integer keyCode (e.g. `"66"`) decodes to
 * `KeyBinding(keyCode = 66)`. Anything that cannot identify a key returns null.
 */
object KeyBindingCodec {
    const val VERSION_PREFIX = "v1:"
    const val MAX_KEY_CODE = 0xFFFF
    const val MAX_SCAN_CODE = 0xFFFF

    fun encode(binding: KeyBinding): String =
        VERSION_PREFIX +
            "kc=" + binding.keyCode.coerceIn(0, MAX_KEY_CODE) +
            ":sc=" + binding.scanCode.coerceIn(0, MAX_SCAN_CODE) +
            ":meta=" + binding.normalizedMeta +
            ":lp=" + if (binding.longPress) "1" else "0"

    fun decode(raw: String?): KeyBinding? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        text.toIntOrNull()?.let { legacy ->
            return if (legacy > 0 && legacy <= MAX_KEY_CODE) KeyBinding(legacy) else null
        }
        if (!text.startsWith(VERSION_PREFIX)) return null
        var keyCode = -1
        var scanCode = 0
        var meta = 0
        var longPress = false
        for (field in text.substring(VERSION_PREFIX.length).split(':')) {
            val eq = field.indexOf('=')
            if (eq <= 0) continue
            val key = field.substring(0, eq).trim()
            val value = field.substring(eq + 1).trim()
            when (key) {
                "kc" -> value.toIntOrNull()?.let { keyCode = it }
                "sc" -> value.toIntOrNull()?.let { scanCode = it }
                "meta" -> value.toIntOrNull()?.let { meta = it }
                "lp" -> longPress = value == "1" || value.equals("true", ignoreCase = true)
            }
        }
        if (keyCode < 0 || scanCode < 0) return null
        if (keyCode == 0 && scanCode == 0) return null
        if (keyCode > MAX_KEY_CODE || scanCode > MAX_SCAN_CODE) return null
        return KeyBinding(keyCode, scanCode, KeyModifiers.normalize(meta), longPress)
    }
}

/** The seven existing Settings remap rows, in their fixed Settings order. */
enum class KeyRecorderSlot(
    val rowId: String,
    /** Existing localized `device_input_remap_*` label resource name (used by the dialog title). */
    val titleRes: String,
    /** Existing Int keyCode preference owned by the pre-wiring Settings row. */
    val legacyPrefKey: String,
    private val bindingSuffix: String,
    /** The preset default keyCode (same fallbacks the existing Settings row displays). */
    val defaultKeyCode: Int
) {
    SOFT_LEFT(
        "device_remap_soft_left", "device_input_remap_left",
        DeviceInputConfig.KEY_REMAP_SOFT_LEFT, "softLeft", KeyEvent.KEYCODE_STAR
    ),
    SOFT_RIGHT(
        "device_remap_soft_right", "device_input_remap_right",
        DeviceInputConfig.KEY_REMAP_SOFT_RIGHT, "softRight", KeyEvent.KEYCODE_POUND
    ),
    CONFIRM(
        "device_remap_confirm", "device_input_remap_confirm",
        DeviceInputConfig.KEY_REMAP_CONFIRM, "confirm", KeyEvent.KEYCODE_DPAD_CENTER
    ),
    UP(
        "device_remap_up", "device_input_remap_up",
        DeviceInputConfig.KEY_REMAP_UP, "up", KeyEvent.KEYCODE_DPAD_UP
    ),
    DOWN(
        "device_remap_down", "device_input_remap_down",
        DeviceInputConfig.KEY_REMAP_DOWN, "down", KeyEvent.KEYCODE_DPAD_DOWN
    ),
    LEFT(
        "device_remap_left", "device_input_remap_left_key",
        DeviceInputConfig.KEY_REMAP_LEFT, "left", KeyEvent.KEYCODE_DPAD_LEFT
    ),
    RIGHT(
        "device_remap_right", "device_input_remap_right_key",
        DeviceInputConfig.KEY_REMAP_RIGHT, "right", KeyEvent.KEYCODE_DPAD_RIGHT
    );

    /** New full-binding String preference. Add these keys to BackupCatalog/Backup when wiring. */
    val bindingPrefKey: String get() = KEY_RECORDER_BINDING_PREFIX + bindingSuffix

    companion object {
        val ORDER: List<KeyRecorderSlot> = values().toList()
        fun fromRowId(rowId: String): KeyRecorderSlot? = values().firstOrNull { it.rowId == rowId }
        fun fromBindingPrefKey(key: String): KeyRecorderSlot? =
            values().firstOrNull { it.bindingPrefKey == key }
    }
}

const val KEY_RECORDER_BINDING_PREFIX: String = "device.remap.binding."

/**
 * Persistent representation of the recorder draft.
 *
 *  - A custom binding is stored as an encoded String under `device.remap.binding.<suffix>`.
 *  - The legacy `device.remap.*` Int keyCode is kept as a mirror ONLY for plain bindings
 *    (no modifier, short press, real keyCode) so the current keyCode-only dispatch layer and
 *    the existing Settings labels keep working before the dispatch migration.
 *  - Reading prefers the encoded binding and falls back to the legacy Int (so remaps chosen
 *    by the existing candidate picker are recognised and preserved).
 */
object KeyRecorderStore {
    /** All new SharedPreferences keys that the backup catalogue needs to include. */
    val PREF_KEYS: List<String> = KeyRecorderSlot.values().map { it.bindingPrefKey }

    fun readOverrides(prefs: SharedPreferences): Map<KeyRecorderSlot, KeyBinding> {
        val out = LinkedHashMap<KeyRecorderSlot, KeyBinding>()
        for (slot in KeyRecorderSlot.values()) {
            val custom = KeyBindingCodec.decode(prefs.getString(slot.bindingPrefKey, null))
            if (custom != null) {
                out[slot] = custom
                continue
            }
            val legacy = prefs.getInt(slot.legacyPrefKey, 0)
            if (legacy > 0) out[slot] = KeyBinding(legacy)
        }
        return out
    }

    fun readOverride(prefs: SharedPreferences, slot: KeyRecorderSlot): KeyBinding? =
        readOverrides(prefs)[slot]

    /**
     * Writes every slot from [overrides] in one commit: slots absent from the map are cleared
     * back to the preset default (both the String and the legacy Int mirror).
     */
    fun saveOverrides(prefs: SharedPreferences, overrides: Map<KeyRecorderSlot, KeyBinding>) {
        val editor = prefs.edit()
        for (slot in KeyRecorderSlot.values()) {
            val binding = overrides[slot]
            if (binding == null) {
                editor.remove(slot.bindingPrefKey)
                editor.putInt(slot.legacyPrefKey, 0)
            } else {
                editor.putString(slot.bindingPrefKey, KeyBindingCodec.encode(binding))
                editor.putInt(slot.legacyPrefKey, legacyMirrorKeyCode(binding))
            }
        }
        editor.apply()
    }

    fun writeOverride(prefs: SharedPreferences, slot: KeyRecorderSlot, binding: KeyBinding?) {
        val next = readOverrides(prefs).toMutableMap()
        if (binding == null) next.remove(slot) else next[slot] = binding
        saveOverrides(prefs, next)
    }

    /** Clears every remap override for the current preset (the `device_reset` row should call this). */
    fun resetPreset(prefs: SharedPreferences) = saveOverrides(prefs, emptyMap())

    /** keyCode mirrored into `device.remap.*`; 0 when the binding needs the richer String codec. */
    fun legacyMirrorKeyCode(binding: KeyBinding?): Int =
        if (binding != null && binding.isLegacyCompatible) binding.keyCode else 0
}

/** A default mapping contributed by DeviceProfiles' non-GARAHO input policy. */
data class PresetDefaultBinding(
    /** Non-null when this is one of the seven remap slots' own preset defaults. */
    val slot: KeyRecorderSlot?,
    val binding: KeyBinding,
    val logicalKey: GarahoKey
)

/** Complete reusable default mapping for one of the six DeviceProfiles presets. */
data class PresetRemapMapping(
    val preset: DevicePreset,
    /** DeviceInputPolicy ignores remaps on GARAHO_FLIP (all other five presets use them). */
    val remapActive: Boolean,
    val slotDefaults: Map<KeyRecorderSlot, KeyBinding>,
    /**
     * Built-in physical→logical shortcuts of DeviceInputPolicy for non-GARAHO presets:
     * TAB / Shift+TAB, Backspace→Back, Alt|Sym + IJKL/WASD, and optional single-key navigation.
     */
    val builtIns: List<PresetDefaultBinding>
)

/**
 * Reusable mirror of `DeviceProfiles.kt`'s six preset defaults. It does not change any policy;
 * it lets the recorder show what "reset to preset defaults" means and gives future wiring a
 * single source for slot→logical targets.
 */
object KeyRecorderDefaults {
    fun slotDefault(slot: KeyRecorderSlot): KeyBinding = KeyBinding(slot.defaultKeyCode)

    fun slotDefaults(): Map<KeyRecorderSlot, KeyBinding> {
        val out = LinkedHashMap<KeyRecorderSlot, KeyBinding>()
        for (slot in KeyRecorderSlot.values()) out[slot] = slotDefault(slot)
        return out
    }

    /** The logical key a remap slot overrides. */
    fun logicalKeyFor(slot: KeyRecorderSlot): GarahoKey = when (slot) {
        KeyRecorderSlot.SOFT_LEFT -> GarahoKey.SOFT_LEFT_BOTTOM
        KeyRecorderSlot.SOFT_RIGHT -> GarahoKey.SOFT_RIGHT_BOTTOM
        KeyRecorderSlot.CONFIRM -> GarahoKey.OK
        KeyRecorderSlot.UP -> GarahoKey.DPAD_UP
        KeyRecorderSlot.DOWN -> GarahoKey.DPAD_DOWN
        KeyRecorderSlot.LEFT -> GarahoKey.DPAD_LEFT
        KeyRecorderSlot.RIGHT -> GarahoKey.DPAD_RIGHT
    }

    fun remapActive(preset: DevicePreset): Boolean = preset != DevicePreset.GARAHO_FLIP

    fun forPreset(
        preset: DevicePreset,
        singleKeyNav: Boolean = false,
        navLayout: String = DeviceInputConfig.LAYOUT_IJKL
    ): PresetRemapMapping {
        val slots = slotDefaults()
        if (!remapActive(preset)) {
            return PresetRemapMapping(preset, remapActive = false, slotDefaults = slots, builtIns = emptyList())
        }
        val built = ArrayList<PresetDefaultBinding>()
        // DeviceInputPolicy step 3: TAB cycles lists, Shift+TAB reverses.
        built += PresetDefaultBinding(null, KeyBinding(KeyEvent.KEYCODE_TAB), GarahoKey.DPAD_DOWN)
        built += PresetDefaultBinding(
            null, KeyBinding(KeyEvent.KEYCODE_TAB, metaState = KeyEvent.META_SHIFT_ON), GarahoKey.DPAD_UP
        )
        // Step 2: Backspace acts as Back outside text fields (guard lives in the caller).
        built += PresetDefaultBinding(null, KeyBinding(KeyEvent.KEYCODE_DEL), GarahoKey.BACK)
        // Step 4: Alt (or Sym) + IJKL / WASD → D-pad, both layouts accepted under a modifier.
        val modifierTargets = listOf(
            KeyEvent.KEYCODE_I to GarahoKey.DPAD_UP,
            KeyEvent.KEYCODE_W to GarahoKey.DPAD_UP,
            KeyEvent.KEYCODE_K to GarahoKey.DPAD_DOWN,
            KeyEvent.KEYCODE_S to GarahoKey.DPAD_DOWN,
            KeyEvent.KEYCODE_J to GarahoKey.DPAD_LEFT,
            KeyEvent.KEYCODE_A to GarahoKey.DPAD_LEFT,
            KeyEvent.KEYCODE_L to GarahoKey.DPAD_RIGHT,
            KeyEvent.KEYCODE_D to GarahoKey.DPAD_RIGHT
        )
        for ((keyCode, target) in modifierTargets) {
            built += PresetDefaultBinding(
                null, KeyBinding(keyCode, metaState = KeyEvent.META_ALT_ON), target
            )
            built += PresetDefaultBinding(
                null, KeyBinding(keyCode, metaState = KeyEvent.META_SYM_ON), target
            )
        }
        // Step 5: optional single-key navigation, chosen layout only.
        if (singleKeyNav) {
            val wasd = navLayout == DeviceInputConfig.LAYOUT_WASD
            val pairs = if (wasd) listOf(
                KeyEvent.KEYCODE_W to GarahoKey.DPAD_UP,
                KeyEvent.KEYCODE_S to GarahoKey.DPAD_DOWN,
                KeyEvent.KEYCODE_A to GarahoKey.DPAD_LEFT,
                KeyEvent.KEYCODE_D to GarahoKey.DPAD_RIGHT
            ) else listOf(
                KeyEvent.KEYCODE_I to GarahoKey.DPAD_UP,
                KeyEvent.KEYCODE_K to GarahoKey.DPAD_DOWN,
                KeyEvent.KEYCODE_J to GarahoKey.DPAD_LEFT,
                KeyEvent.KEYCODE_L to GarahoKey.DPAD_RIGHT
            )
            for ((keyCode, target) in pairs) {
                built += PresetDefaultBinding(null, KeyBinding(keyCode), target)
            }
        }
        return PresetRemapMapping(preset, remapActive = true, slotDefaults = slots, builtIns = built)
    }
}

/** Helpers for the future dispatch-layer wiring (not called by the dialog). */
object KeyRecorderDispatch {
    fun logicalKeyFor(slot: KeyRecorderSlot): GarahoKey = KeyRecorderDefaults.logicalKeyFor(slot)

    /**
     * First recorded override matching a real hardware event (slot order = Settings row order).
     * Returns null when no recorded binding applies and the legacy policy should run.
     */
    fun resolveOverride(
        keyCode: Int,
        scanCode: Int,
        metaState: Int,
        longPress: Boolean,
        overrides: Map<KeyRecorderSlot, KeyBinding>
    ): KeyRecorderSlot? = KeyRecorderSlot.values().firstOrNull { slot ->
        overrides[slot]?.matches(keyCode, scanCode, metaState, longPress) == true
    }

    /** True when the event matches a recorded long-press binding (controller scheduling hook). */
    fun hasLongPressBinding(
        keyCode: Int,
        scanCode: Int,
        metaState: Int,
        overrides: Map<KeyRecorderSlot, KeyBinding>
    ): Boolean = KeyRecorderSlot.values().any { slot ->
        val binding = overrides[slot] ?: return@any false
        binding.longPress && binding.matches(keyCode, scanCode, metaState, longPress = true)
    }
}

enum class KeyRecorderPhase { EDIT, CAPTURE, CLOSED }

enum class KeyRecorderAction { RECORD, CLEAR, RESET_PRESET, SAVE, CANCEL }

enum class KeyRecorderNoticeKind {
    NONE,
    CAPTURED,
    SAME_AS_CURRENT,
    REJECTED_RESERVED,
    CONFLICT_OTHER_SLOT,
    CONFLICT_SINGLE_KEY_NAV,
    CAPTURE_ABORTED,
    CLEARED_SLOT,
    NOTHING_TO_CLEAR,
    RESET_PRESET
}

/** Structured, locale-neutral notice rendered by the dialog (no hardcoded UI text here). */
data class KeyRecorderNotice(
    val kind: KeyRecorderNoticeKind = KeyRecorderNoticeKind.NONE,
    val binding: KeyBinding? = null,
    val otherSlot: KeyRecorderSlot? = null,
    val navLetter: Char? = null
)

enum class KeyRecorderConflictKind { OTHER_SLOT, SINGLE_KEY_NAV }

data class KeyRecorderConflict(
    val kind: KeyRecorderConflictKind,
    val otherSlot: KeyRecorderSlot? = null,
    val navLetter: Char? = null
)

enum class CaptureOutcome {
    /** Event did not belong to the capture flow (or was a stray release). */
    IGNORED,
    /** Only modifier keys are held; kept in the live badge, waiting for the real key. */
    MODIFIER_ONLY,
    /** A non-modifier key is down; the binding resolves on release or hold timeout. */
    PENDING,
    /** The key is reserved for the recorder controls (D-pad / OK / Back / Home / Power). */
    REJECTED,
    /** The key is already owned by another slot or single-key navigation. */
    CONFLICT,
    /** Binding committed to the draft, or noted as identical to the current binding. */
    ACCEPTED
}

/**
 * Pure state machine for one recorder slot.
 *
 * Edit phase: 5 actions [KeyRecorderAction.RECORD, CLEAR, RESET_PRESET, SAVE, CANCEL].
 * Capture phase: [onKeyDown]/[onKeyUp]/[onHold] implement the real-event state machine:
 *  - pure modifier downs update [liveModifiers] and never become a binding,
 *  - a fresh non-modifier down becomes a pending candidate shown immediately in [live],
 *  - release before the threshold commits a short binding; holding past [longPressMs] (or
 *    receiving a repeat after the threshold) commits a long-press binding,
 *  - D-pad / center OK / Back / Home / End-call / Power are rejected and never bound; Enter,
 *    Menu, TAB, Backspace, `*`, `#`, letters and scan-only OEM keys are accepted,
 *  - a conflict (another slot's effective binding, or an enabled single-key-nav letter) is
 *    reported and NOT committed; the phase stays CAPTURE so the user can press another key,
 *  - Back / cancel discards the pending capture without changing the draft.
 *
 * Saving writes nothing by itself: the dialog persists [draftOverrides] via
 * [KeyRecorderStore.saveOverrides], so tests can inspect the draft and simulate a reopen.
 */
class KeyRecorderModel(
    val slot: KeyRecorderSlot,
    initialOverrides: Map<KeyRecorderSlot, KeyBinding> = emptyMap(),
    val preset: DevicePreset = DevicePreset.GARAHO_FLIP,
    val singleKeyNav: Boolean = false,
    val navLayout: String = DeviceInputConfig.LAYOUT_IJKL,
    val longPressMs: Long = LONG_PRESS_MS
) {
    companion object {
        const val LONG_PRESS_MS: Long = 600L
        val ACTIONS: List<KeyRecorderAction> = listOf(
            KeyRecorderAction.RECORD,
            KeyRecorderAction.CLEAR,
            KeyRecorderAction.RESET_PRESET,
            KeyRecorderAction.SAVE,
            KeyRecorderAction.CANCEL
        )
    }

    val initialOverrides: Map<KeyRecorderSlot, KeyBinding> = initialOverrides.toMap()
    var draftOverrides: Map<KeyRecorderSlot, KeyBinding> = this.initialOverrides
        private set
    var phase: KeyRecorderPhase = KeyRecorderPhase.EDIT
        private set
    var selectedIndex: Int = 0
        private set
    var notice: KeyRecorderNotice = KeyRecorderNotice()
        private set
    /** Live badge while capturing: pending short candidate or last rejected/conflicting attempt. */
    var live: KeyBinding? = null
        private set
    /** Currently held modifier bits (live badge, also OR-ed into the pending binding). */
    var liveModifiers: Int = 0
        private set
    var captureStartedAtMs: Long = 0L
        private set
    var saved: Boolean = false
        private set

    private var pendingKeyCode: Int = 0
    private var pendingScanCode: Int = 0
    private var pendingMeta: Int = 0
    private var pendingDownAtMs: Long = -1L

    val actions: List<KeyRecorderAction> get() = if (phase == KeyRecorderPhase.EDIT) ACTIONS else emptyList()
    val isCapturing: Boolean get() = phase == KeyRecorderPhase.CAPTURE
    val isClosed: Boolean get() = phase == KeyRecorderPhase.CLOSED
    val isCustom: Boolean get() = draftOverrides.containsKey(slot)
    val hasChanges: Boolean get() = draftOverrides != initialOverrides
    val remapActive: Boolean get() = KeyRecorderDefaults.remapActive(preset)

    /** Effective binding for the edited slot: staged override, else the preset default. */
    val binding: KeyBinding get() = draftOverrides[slot] ?: KeyRecorderDefaults.slotDefault(slot)

    /** Pending non-modifier candidate, if any (exposed for the dialog's hold timer). */
    val pendingBinding: KeyBinding?
        get() = if (hasPending) KeyBinding(pendingKeyCode, pendingScanCode, pendingMeta, false) else null

    private val hasPending: Boolean
        get() = pendingDownAtMs >= 0L && (pendingKeyCode != 0 || pendingScanCode != 0)

    fun effectiveBindingFor(other: KeyRecorderSlot): KeyBinding =
        draftOverrides[other] ?: KeyRecorderDefaults.slotDefault(other)

    // ---- Edit phase: navigation / actions ------------------------------------------------

    fun moveSelection(delta: Int) {
        if (phase != KeyRecorderPhase.EDIT) return
        val count = ACTIONS.size
        selectedIndex = ((selectedIndex + delta) % count + count) % count
    }

    fun selectAction(action: KeyRecorderAction): Boolean {
        if (phase != KeyRecorderPhase.EDIT) return false
        val index = ACTIONS.indexOf(action)
        if (index < 0) return false
        selectedIndex = index
        return true
    }

    /**
     * Runs the focused action. SAVE/CANCEL close the model; the caller persists
     * [draftOverrides] for SAVE before dismissing. Returns the action that ran.
     */
    fun activateSelected(nowMs: Long): KeyRecorderAction? {
        if (phase != KeyRecorderPhase.EDIT) return null
        val action = ACTIONS.getOrNull(selectedIndex) ?: return null
        when (action) {
            KeyRecorderAction.RECORD -> startCapture(nowMs)
            KeyRecorderAction.CLEAR -> clearSlot()
            KeyRecorderAction.RESET_PRESET -> resetPreset()
            KeyRecorderAction.SAVE -> saveAndClose()
            KeyRecorderAction.CANCEL -> cancelAndClose()
        }
        return action
    }

    /** Clears only this slot's staged override: the preset default applies again. */
    fun clearSlot() {
        if (phase != KeyRecorderPhase.EDIT) return
        live = null
        if (draftOverrides.containsKey(slot)) {
            draftOverrides = draftOverrides - slot
            notice = KeyRecorderNotice(KeyRecorderNoticeKind.CLEARED_SLOT, binding = binding)
        } else {
            notice = KeyRecorderNotice(KeyRecorderNoticeKind.NOTHING_TO_CLEAR, binding = binding)
        }
    }

    /** Stages reset-to-preset-defaults for all seven slots (apply with SAVE). */
    fun resetPreset() {
        if (phase != KeyRecorderPhase.EDIT) return
        live = null
        draftOverrides = emptyMap()
        notice = KeyRecorderNotice(KeyRecorderNoticeKind.RESET_PRESET)
    }

    fun saveAndClose(): Boolean {
        if (phase != KeyRecorderPhase.EDIT) return false
        phase = KeyRecorderPhase.CLOSED
        saved = true
        live = null
        liveModifiers = 0
        clearPending()
        return true
    }

    fun cancelAndClose(): Boolean {
        if (phase == KeyRecorderPhase.CLOSED) return false
        phase = KeyRecorderPhase.CLOSED
        saved = false
        live = null
        liveModifiers = 0
        clearPending()
        return true
    }

    /**
     * Back button: aborts a capture without leaving the dialog (returns true = stay open);
     * in edit phase it cancels/discards and closes the dialog (returns false).
     */
    fun back(): Boolean = when (phase) {
        KeyRecorderPhase.CAPTURE -> {
            abortCapture()
            true
        }
        KeyRecorderPhase.EDIT -> {
            cancelAndClose()
            false
        }
        KeyRecorderPhase.CLOSED -> false
    }

    // ---- Capture phase -------------------------------------------------------------------

    fun startCapture(nowMs: Long) {
        if (phase != KeyRecorderPhase.EDIT) return
        phase = KeyRecorderPhase.CAPTURE
        selectedIndex = ACTIONS.indexOf(KeyRecorderAction.RECORD).coerceAtLeast(0)
        captureStartedAtMs = nowMs
        live = null
        liveModifiers = 0
        notice = KeyRecorderNotice()
        clearPending()
    }

    /** Aborts the current capture and returns to the edit list without touching the draft. */
    fun abortCapture() {
        if (phase != KeyRecorderPhase.CAPTURE) return
        clearPending()
        phase = KeyRecorderPhase.EDIT
        live = null
        liveModifiers = 0
        notice = KeyRecorderNotice(KeyRecorderNoticeKind.CAPTURE_ABORTED)
    }

    /**
     * A fresh (repeatCount == 0) ACTION_DOWN. Modifier-only presses only update the live
     * badge; a non-modifier key becomes the pending candidate. Reserved control keys are
     * rejected immediately.
     */
    fun onKeyDown(keyCode: Int, scanCode: Int, metaState: Int, nowMs: Long): CaptureOutcome {
        if (phase != KeyRecorderPhase.CAPTURE) return CaptureOutcome.IGNORED
        if (KeyModifiers.isModifierKey(keyCode)) {
            liveModifiers = KeyModifiers.normalize(metaState) or KeyModifiers.bitForKey(keyCode)
            notice = KeyRecorderNotice()
            return CaptureOutcome.MODIFIER_ONLY
        }
        val normalized = KeyModifiers.normalize(metaState) or liveModifiers
        if (isReservedKey(keyCode, scanCode)) {
            clearPending()
            live = KeyBinding(keyCode, scanCode, normalized, false)
            notice = KeyRecorderNotice(
                KeyRecorderNoticeKind.REJECTED_RESERVED, binding = live
            )
            return CaptureOutcome.REJECTED
        }
        pendingKeyCode = keyCode
        pendingScanCode = scanCode
        pendingMeta = normalized
        pendingDownAtMs = nowMs
        live = KeyBinding(keyCode, scanCode, normalized, false)
        notice = KeyRecorderNotice()
        return CaptureOutcome.PENDING
    }

    /**
     * ACTION_UP. A matching pending key commits a short press, or a long press when it was
     * held at least [longPressMs]. Modifier releases only refresh [liveModifiers].
     */
    fun onKeyUp(keyCode: Int, metaState: Int, nowMs: Long): CaptureOutcome {
        if (phase != KeyRecorderPhase.CAPTURE) return CaptureOutcome.IGNORED
        if (hasPending) {
            if (keyCode != pendingKeyCode) return CaptureOutcome.IGNORED
            val long = nowMs - pendingDownAtMs >= longPressMs
            return resolvePending(long)
        }
        if (KeyModifiers.isModifierKey(keyCode)) {
            liveModifiers = KeyModifiers.normalize(metaState)
        }
        return CaptureOutcome.IGNORED
    }

    /**
     * Hold timer / auto-repeat hook. Once the pending key has been held for [longPressMs]
     * it resolves as a long-press binding exactly once; earlier calls are ignored.
     */
    fun onHold(nowMs: Long): CaptureOutcome {
        if (phase != KeyRecorderPhase.CAPTURE || !hasPending) return CaptureOutcome.IGNORED
        if (nowMs - pendingDownAtMs < longPressMs) return CaptureOutcome.IGNORED
        return resolvePending(longPress = true)
    }

    /** Two bindings are in conflict when the candidate would steal another slot or nav key. */
    fun conflictFor(candidate: KeyBinding): KeyRecorderConflict? {
        for (other in KeyRecorderSlot.values()) {
            if (other == slot) continue
            if (candidate.collidesWith(effectiveBindingFor(other))) {
                return KeyRecorderConflict(KeyRecorderConflictKind.OTHER_SLOT, otherSlot = other)
            }
        }
        if (singleKeyNav && candidate.normalizedMeta == 0 && !candidate.longPress) {
            val letter = KeyModifiers.singleKeyNavLetter(candidate.keyCode, navLayout)
            if (letter != null) {
                return KeyRecorderConflict(KeyRecorderConflictKind.SINGLE_KEY_NAV, navLetter = letter)
            }
        }
        return null
    }

    private fun resolvePending(longPress: Boolean): CaptureOutcome {
        val candidate = KeyBinding(pendingKeyCode, pendingScanCode, pendingMeta, longPress)
        clearPending()
        // Re-recording the slot's current effective binding is a harmless no-op (not a conflict).
        if (candidate.collidesWith(binding)) {
            phase = KeyRecorderPhase.EDIT
            live = null
            liveModifiers = 0
            notice = KeyRecorderNotice(KeyRecorderNoticeKind.SAME_AS_CURRENT, binding = candidate)
            return CaptureOutcome.ACCEPTED
        }
        val conflict = conflictFor(candidate)
        if (conflict != null) {
            // Stay in capture with the attempted badge so the user can simply press another key.
            live = candidate
            notice = when (conflict.kind) {
                KeyRecorderConflictKind.OTHER_SLOT -> KeyRecorderNotice(
                    KeyRecorderNoticeKind.CONFLICT_OTHER_SLOT,
                    binding = candidate,
                    otherSlot = conflict.otherSlot
                )
                KeyRecorderConflictKind.SINGLE_KEY_NAV -> KeyRecorderNotice(
                    KeyRecorderNoticeKind.CONFLICT_SINGLE_KEY_NAV,
                    binding = candidate,
                    navLetter = conflict.navLetter
                )
            }
            return CaptureOutcome.CONFLICT
        }
        draftOverrides = draftOverrides + (slot to candidate)
        phase = KeyRecorderPhase.EDIT
        live = null
        liveModifiers = 0
        notice = KeyRecorderNotice(KeyRecorderNoticeKind.CAPTURED, binding = candidate)
        return CaptureOutcome.ACCEPTED
    }

    private fun clearPending() {
        pendingKeyCode = 0
        pendingScanCode = 0
        pendingMeta = 0
        pendingDownAtMs = -1L
    }

    private fun isReservedKey(keyCode: Int, scanCode: Int): Boolean {
        if (keyCode <= 0) return scanCode <= 0
        return keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_BACK ||
            keyCode == KeyEvent.KEYCODE_HOME ||
            keyCode == KeyEvent.KEYCODE_ENDCALL ||
            keyCode == KeyEvent.KEYCODE_POWER
    }
}
