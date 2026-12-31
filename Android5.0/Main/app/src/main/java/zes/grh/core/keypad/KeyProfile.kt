package zes.grh.core.keypad

import android.content.SharedPreferences
import android.os.Build
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Neutral hardware keymap profiles for Japanese Garaho flip phones and generic Android keypads. */
enum class OemProfile(val id: String) {
    KYOCERA("kyocera"),
    SHARP("sharp"),
    FUJITSU("fujitsu"),
    GENERIC("generic");

    companion object {
        fun fromId(raw: String?): OemProfile =
            values().firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: GENERIC

        /** Auto-selects the closest neutral profile from device manufacturer/model metadata. */
        fun detect(): OemProfile {
            val mfr = (Build.MANUFACTURER ?: "").lowercase(Locale.US)
            val model = (Build.MODEL ?: "").lowercase(Locale.US)
            val combined = "$mfr $model"
            return when {
                "kyocera" in combined || "kyf" in combined || "ky-" in combined -> KYOCERA
                "sharp" in combined || "sh-" in combined || "shf" in combined || "a205sh" in combined -> SHARP
                "fujitsu" in combined || "fcnt" in combined || "f-" in combined -> FUJITSU
                else -> GENERIC
            }
        }
    }
}

/** Logical keypad inputs normalized across device keymaps. */
enum class GarahoKey {
    DPAD_UP,
    DPAD_DOWN,
    DPAD_LEFT,
    DPAD_RIGHT,
    OK,
    BACK,
    HOME,
    SOFT_LEFT_TOP,
    SOFT_LEFT_BOTTOM,
    SOFT_RIGHT_TOP,
    SOFT_RIGHT_BOTTOM,
    F1,
    F2,
    F3,
    MAIL,
    BROWSER,
    CAMERA,
    TV,
    SIDE_1,
    SIDE_2,
    DIGIT_0,
    DIGIT_1,
    DIGIT_2,
    DIGIT_3,
    DIGIT_4,
    DIGIT_5,
    DIGIT_6,
    DIGIT_7,
    DIGIT_8,
    DIGIT_9,
    STAR,
    POUND,
    UNKNOWN;

    val isDpad: Boolean
        get() = this == DPAD_UP || this == DPAD_DOWN || this == DPAD_LEFT || this == DPAD_RIGHT

    val isDigit: Boolean
        get() = ordinal in DIGIT_0.ordinal..DIGIT_9.ordinal

    val digitValue: Int
        get() = if (isDigit) ordinal - DIGIT_0.ordinal else -1

    val isDialChar: Boolean
        get() = isDigit || this == STAR || this == POUND

    val dialChar: Char
        get() = when (this) {
            DIGIT_0 -> '0'
            DIGIT_1 -> '1'
            DIGIT_2 -> '2'
            DIGIT_3 -> '3'
            DIGIT_4 -> '4'
            DIGIT_5 -> '5'
            DIGIT_6 -> '6'
            DIGIT_7 -> '7'
            DIGIT_8 -> '8'
            DIGIT_9 -> '9'
            STAR -> '*'
            POUND -> '#'
            else -> '\u0000'
        }

    /** Positional cell index in a 3x4 keypad grid (0..11), or -1 if not a grid key. */
    val grid3x4Index: Int
        get() = when (this) {
            DIGIT_1 -> 0
            DIGIT_2 -> 1
            DIGIT_3 -> 2
            DIGIT_4 -> 3
            DIGIT_5 -> 4
            DIGIT_6 -> 5
            DIGIT_7 -> 6
            DIGIT_8 -> 7
            DIGIT_9 -> 8
            STAR -> 9
            DIGIT_0 -> 10
            POUND -> 11
            else -> -1
        }

    companion object {
        fun fromName(raw: String?): GarahoKey =
            values().firstOrNull { it.name == raw } ?: UNKNOWN

        fun digitKey(d: Int): GarahoKey = when (d) {
            0 -> DIGIT_0
            1 -> DIGIT_1
            2 -> DIGIT_2
            3 -> DIGIT_3
            4 -> DIGIT_4
            5 -> DIGIT_5
            6 -> DIGIT_6
            7 -> DIGIT_7
            8 -> DIGIT_8
            9 -> DIGIT_9
            else -> UNKNOWN
        }
    }
}

/** A learned physical-key pair. A zero keyCode or scanCode means "not recorded". */
data class KeyBinding(val keyCode: Int = 0, val scanCode: Int = 0) {
    val isEmpty: Boolean get() = keyCode <= 0 && scanCode <= 0
}

/**
 * The five physical-key learning slots in guided order:
 * Left-Top → Right-Top → Left-Bottom → Right-Bottom → Clear/Back.
 *
 * Slots LT/RT/LB/RB map to the existing [GarahoKey.SOFT_*] logical keys.
 * Slot C (Clear/Back) maps to [GarahoKey.BACK]; the hardware KEYCODE_BACK is
 * always kept as a safe fallback and can never be redirected to another slot.
 */
enum class LearningSlot(val logical: GarahoKey, val slotCode: String) {
    LEFT_TOP(GarahoKey.SOFT_LEFT_TOP, "LT"),
    RIGHT_TOP(GarahoKey.SOFT_RIGHT_TOP, "RT"),
    LEFT_BOTTOM(GarahoKey.SOFT_LEFT_BOTTOM, "LB"),
    RIGHT_BOTTOM(GarahoKey.SOFT_RIGHT_BOTTOM, "RB"),
    CLEAR(GarahoKey.BACK, "C");

    /** 1-based position in the guided LT → RT → LB → RB → Clear flow. */
    val stepNumber: Int get() = ordinal + 1

    companion object {
        val ALL: List<LearningSlot> = values().toList()

        /** Portable slot-code → logical-key name mapping ("C" is the Clear/Back slot). */
        val SLOT_MAP: Map<String, String> = ALL.associate { it.slotCode to it.logical.name }

        fun fromLogical(logical: GarahoKey): LearningSlot? = values().firstOrNull { it.logical == logical }

        fun fromSlotCode(code: String?): LearningSlot? =
            values().firstOrNull { it.slotCode.equals(code, ignoreCase = true) }

        /** `null` starts the full flow at LT; BACK starts at the Clear slot. */
        fun startIndexFor(startKey: GarahoKey?): Int =
            if (startKey == null) 0 else (fromLogical(startKey)?.ordinal ?: 0)
    }
}

/** Immutable snapshot of learned keyCode/scanCode maps (used for draft/staging and import). */
data class LearnedSnapshot(
    val keyCodes: Map<Int, GarahoKey> = emptyMap(),
    val scanCodes: Map<Int, GarahoKey> = emptyMap()
)

/**
 * Pure rules for writing the learned keyCode/scanCode → logical-key maps.
 *
 * Invariants maintained for the five learning slots:
 * - one logical key never owns two learned entries in the same map;
 * - learning a keyCode/scanCode that was already owned by another logical key clears that
 *   other logical key's whole binding first (no silent double assignment);
 * - the hardware Back/Clear keys always resolve to BACK and can never be redirected.
 */
internal object KeyLearningRules {
    /** Physical key codes of the safe Back/Clear fallback that may only resolve to BACK. */
    private val RESERVED_KEY_CODES = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CLEAR)
    /** Linux KEY_CLEAR scanCode. */
    private const val RESERVED_CLEAR_SCAN_CODE = 355

    /**
     * Applies one learned binding to the supplied maps and returns the logical keys whose
     * old bindings were removed because the new keyCode/scanCode was already occupied.
     */
    fun apply(
        keyCodes: MutableMap<Int, GarahoKey>,
        scanCodes: MutableMap<Int, GarahoKey>,
        logical: GarahoKey,
        keyCode: Int,
        scanCode: Int
    ): List<GarahoKey> {
        if (logical == GarahoKey.UNKNOWN) return emptyList()
        val kc = if (keyCode > 0) keyCode else 0
        val sc = if (scanCode > 0) scanCode else 0
        if (kc == 0 && sc == 0) return emptyList()
        // Hardware Back/Clear always remains a safe fallback and is never redirected elsewhere.
        if (logical != GarahoKey.BACK &&
            (kc in RESERVED_KEY_CODES || sc == RESERVED_CLEAR_SCAN_CODE)
        ) return emptyList()

        val cleared = linkedSetOf<GarahoKey>()
        if (kc > 0) keyCodes.forEach { (code, owner) -> if (code == kc && owner != logical) cleared.add(owner) }
        if (sc > 0) scanCodes.forEach { (code, owner) -> if (code == sc && owner != logical) cleared.add(owner) }

        // Replace the logical key's previous learned pair (at most one pair per logical key).
        keyCodes.entries.removeAll { it.value == logical }
        scanCodes.entries.removeAll { it.value == logical }
        // Release every other logical key that was using the new keyCode/scanCode.
        if (cleared.isNotEmpty()) {
            keyCodes.entries.removeAll { it.value in cleared }
            scanCodes.entries.removeAll { it.value in cleared }
        }
        if (kc > 0) keyCodes[kc] = logical
        if (sc > 0) scanCodes[sc] = logical
        return cleared.toList()
    }

    /** Drops invalid, reserved and duplicate entries so every logical key owns at most one pair. */
    fun sanitize(keyCodes: MutableMap<Int, GarahoKey>, scanCodes: MutableMap<Int, GarahoKey>) {
        keyCodes.entries.removeAll { (code, logical) ->
            code <= 0 || logical == GarahoKey.UNKNOWN ||
                (code in RESERVED_KEY_CODES && logical != GarahoKey.BACK)
        }
        scanCodes.entries.removeAll { (code, logical) ->
            code <= 0 || logical == GarahoKey.UNKNOWN ||
                (code == RESERVED_CLEAR_SCAN_CODE && logical != GarahoKey.BACK)
        }
        dedupeLogicalOwners(keyCodes)
        dedupeLogicalOwners(scanCodes)
    }

    private fun dedupeLogicalOwners(map: MutableMap<Int, GarahoKey>) {
        val seen = hashSetOf<GarahoKey>()
        val duplicateCodes = ArrayList<Int>()
        for (code in map.keys.sorted()) {
            val logical = map[code] ?: continue
            if (!seen.add(logical)) duplicateCodes.add(code)
        }
        for (code in duplicateCodes) map.remove(code)
    }
}

/** Stable string action identifiers persisted in SharedPreferences and .vhlbackup archives. */
object KeyAction {
    const val NONE = ""
    const val OPEN_DRAWER = "action:drawer"
    const val OPEN_SETTINGS = "action:settings"
    const val CONTROL_CENTER = "action:control_center"
    const val MUSIC_CONTROL = "action:music"
    const val NOTIFICATIONS = "action:notifications"
    const val DESKTOP_EDIT = "action:edit"
    const val MOVE_TILE = "action:move"
    const val RESIZE_TILE = "action:resize"
    const val TOGGLE_DRAWER_MODE = "action:drawer_mode"
    const val CONTACTS = "action:contacts"
    const val CALL_LOG = "action:call_log"
    const val MAIL = "action:mail"
    const val CAMERA = "action:camera"
    const val WEATHER = "action:weather"
    const val LOCK_SCREEN = "action:lock"
    const val SEARCH = "action:search"
    const val APP_PREFIX = "app:"

    val builtInChoices = listOf(
        NONE,
        OPEN_DRAWER,
        OPEN_SETTINGS,
        CONTROL_CENTER,
        MUSIC_CONTROL,
        NOTIFICATIONS,
        DESKTOP_EDIT,
        CONTACTS,
        CALL_LOG,
        MAIL,
        CAMERA,
        WEATHER,
        LOCK_SCREEN,
        SEARCH
    )

    fun appAction(componentFlatten: String): String = APP_PREFIX + componentFlatten
}

/**
 * Persistent hardware keymap, OEM preset, timing tuning and two-layer shortcut config.
 *
 * Standalone F1/F2/F3 shortcut actions were retired: the [GarahoKey.F1]/[GarahoKey.F2]/[GarahoKey.F3]
 * enum values and their physical-key resolution remain, but [actionForKey] always returns
 * [KeyAction.NONE] for them. Legacy f1Short/f1Long/f2Short/f2Long/f3Short/f3Long/
 * showF1F3StripInDefault JSON/prefs fields are ignored and never written again.
 *
 * Five-key learning stores a keyCode + scanCode pair per slot (LT/RT/LB/RB → SOFT_*, C → BACK).
 */
class KeyConfig(private val prefs: SharedPreferences) {
    var profile: OemProfile = OemProfile.fromId(
        prefs.getString(KEY_PROFILE, null) ?: OemProfile.detect().id
    )
    init {
        // Existing installs created before KYF42 detection defaulted to GENERIC and persisted
        // it (F4 then resolved to SIDE_1 with no action). Migrate once on KYF42 so the four
        // physical softkeys map correctly; users can still switch profile explicitly later.
        if (!prefs.getBoolean("key.profile.kyf42Migrated", false)) {
            if (OemProfile.detect() == OemProfile.KYOCERA && profile == OemProfile.GENERIC) {
                profile = OemProfile.KYOCERA
                prefs.edit().putString(KEY_PROFILE, profile.id)
                    .putBoolean("key.profile.kyf42Migrated", true).apply()
            } else {
                prefs.edit().putBoolean("key.profile.kyf42Migrated", true).apply()
            }
        }
    }

    // Learned overrides: keyCode -> GarahoKey and scanCode -> GarahoKey
    val learnedKeyCodes = linkedMapOf<Int, GarahoKey>()
    val learnedScanCodes = linkedMapOf<Int, GarahoKey>()

    // Timing & feedback parameters
    var debounceMs: Int = prefs.getInt(KEY_DEBOUNCE, 35).coerceIn(0, 200)
    var longPressMs: Int = prefs.getInt(KEY_LONG_PRESS, 480).coerceIn(220, 1500)
    var doublePressMs: Int = prefs.getInt(KEY_DOUBLE_PRESS, 280).coerceIn(150, 600)
    var repeatInitialMs: Int = prefs.getInt(KEY_REPEAT_INIT, 380).coerceIn(150, 900)
    var repeatIntervalMs: Int = prefs.getInt(KEY_REPEAT_RATE, 110).coerceIn(45, 350)
    var repeatAccel: Boolean = prefs.getBoolean(KEY_REPEAT_ACCEL, true)
    var keySound: Boolean = prefs.getBoolean(KEY_SOUND, false)
    var keyVibrate: Boolean = prefs.getBoolean(KEY_VIBRATE, false)
    var twoLayerTimeoutMs: Int = prefs.getInt(KEY_TWO_LAYER_TIMEOUT, 3000).coerceIn(1000, 10000)

    // Home Default State Left/Right quick actions
    var defaultLeftAction: String = prefs.getString(KEY_DEFAULT_LEFT, KeyAction.MAIL) ?: KeyAction.MAIL
    var defaultRightAction: String = prefs.getString(KEY_DEFAULT_RIGHT, KeyAction.CAMERA) ?: KeyAction.CAMERA

    // Status bar short/long swap: false => Short=Notifications, Long=Control Center; true => swapped
    var statusBarSwap: Boolean = prefs.getBoolean(KEY_STATUS_SWAP, false)

    // Dedicated OEM key remapping (empty = let system handle)
    var mailKeyAction: String = prefs.getString(KEY_MAIL_ACTION, KeyAction.NONE) ?: KeyAction.NONE
    var browserKeyAction: String = prefs.getString(KEY_BROWSER_ACTION, KeyAction.NONE) ?: KeyAction.NONE
    var cameraKeyAction: String = prefs.getString(KEY_CAMERA_ACTION, KeyAction.NONE) ?: KeyAction.NONE
    var tvKeyAction: String = prefs.getString(KEY_TV_ACTION, KeyAction.NONE) ?: KeyAction.NONE
    var side1KeyAction: String = prefs.getString(KEY_SIDE1_ACTION, KeyAction.NONE) ?: KeyAction.NONE
    var side2KeyAction: String = prefs.getString(KEY_SIDE2_ACTION, KeyAction.NONE) ?: KeyAction.NONE

    // Two-layer extended shortcuts: Group 1 (* long + 0..9), Group 2 (# long + 0..9)
    val group1 = Array(10) { i -> prefs.getString("key.g1.$i", KeyAction.NONE) ?: KeyAction.NONE }
    val group2 = Array(10) { i -> prefs.getString("key.g2.$i", KeyAction.NONE) ?: KeyAction.NONE }

    init {
        loadLearned()
    }

    private fun loadLearned() {
        learnedKeyCodes.clear()
        learnedScanCodes.clear()
        runCatching {
            parseLearnedMap(JSONObject(prefs.getString(KEY_LEARNED_KC, "{}") ?: "{}"), learnedKeyCodes)
        }
        runCatching {
            parseLearnedMap(JSONObject(prefs.getString(KEY_LEARNED_SC, "{}") ?: "{}"), learnedScanCodes)
        }
        KeyLearningRules.sanitize(learnedKeyCodes, learnedScanCodes)
    }

    private fun parseLearnedMap(obj: JSONObject, into: MutableMap<Int, GarahoKey>) {
        val it = obj.keys()
        while (it.hasNext()) {
            val k = it.next()
            val code = k.toIntOrNull() ?: continue
            val gk = GarahoKey.fromName(obj.optString(k))
            if (gk != GarahoKey.UNKNOWN) into[code] = gk
        }
    }

    /**
     * Learn one physical key for a logical key. Both keyCode and scanCode are stored when
     * present (scanCode > 0 takes priority in [resolveKey]); a re-learn replaces the logical
     * key's previous learned pair and clears any other logical key that owned the new codes.
     * Returns the logical keys that were cleared due to a conflict.
     */
    fun learn(logical: GarahoKey, keyCode: Int, scanCode: Int): List<GarahoKey> {
        val cleared = KeyLearningRules.apply(learnedKeyCodes, learnedScanCodes, logical, keyCode, scanCode)
        save()
        return cleared
    }

    /** Remove the learned keyCode/scanCode pair for one logical key (profile preset applies again). */
    fun clearLearned(logical: GarahoKey) {
        learnedKeyCodes.entries.removeAll { it.value == logical }
        learnedScanCodes.entries.removeAll { it.value == logical }
        save()
    }

    /** Remove all learned overrides, restoring every key to its profile preset. */
    fun resetLearnedBindings() {
        learnedKeyCodes.clear()
        learnedScanCodes.clear()
        save()
    }

    /** The learned keyCode + scanCode pair for a logical key, or null when using the profile preset. */
    fun learnedBindingFor(logical: GarahoKey): KeyBinding? {
        val keyCode = learnedKeyCodes.entries.firstOrNull { it.value == logical }?.key ?: 0
        val scanCode = learnedScanCodes.entries.firstOrNull { it.value == logical }?.key ?: 0
        return if (keyCode > 0 || scanCode > 0) KeyBinding(keyCode, scanCode) else null
    }

    /** Copy of the current learned maps (used for staged/draft learning). */
    fun learnedSnapshot(): LearnedSnapshot = LearnedSnapshot(
        LinkedHashMap(learnedKeyCodes),
        LinkedHashMap(learnedScanCodes)
    )

    /** Replace the learned maps with [snapshot] and persist (staged learning commits through this). */
    fun applyLearnedSnapshot(snapshot: LearnedSnapshot) {
        learnedKeyCodes.clear()
        learnedKeyCodes.putAll(snapshot.keyCodes)
        learnedScanCodes.clear()
        learnedScanCodes.putAll(snapshot.scanCodes)
        KeyLearningRules.sanitize(learnedKeyCodes, learnedScanCodes)
        save()
    }

    /**
     * Representative preset binding for a slot, used only for display. A slot may have more
     * than one preset alias (e.g. MENU and SOFT_LEFT); the main hardware key is returned.
     */
    fun defaultBindingFor(logical: GarahoKey): KeyBinding? {
        val candidates: List<KeyBinding> = when (logical) {
            GarahoKey.SOFT_LEFT_TOP -> listOf(
                KeyBinding(KeyEvent.KEYCODE_F1, 59),
                KeyBinding(KeyEvent.KEYCODE_NOTIFICATION, 0),
                KeyBinding(KeyEvent.KEYCODE_INFO, 0),
                KeyBinding(0, 59)
            )
            GarahoKey.SOFT_RIGHT_TOP -> listOf(
                KeyBinding(KeyEvent.KEYCODE_F2, 60),
                KeyBinding(KeyEvent.KEYCODE_BOOKMARK, 0),
                KeyBinding(0, 60)
            )
            GarahoKey.SOFT_LEFT_BOTTOM -> listOf(
                KeyBinding(KeyEvent.KEYCODE_F3, 61),
                KeyBinding(KeyEvent.KEYCODE_MENU, 0),
                KeyBinding(KeyEvent.KEYCODE_SOFT_LEFT, 0),
                KeyBinding(0, 61)
            )
            GarahoKey.SOFT_RIGHT_BOTTOM -> listOf(
                KeyBinding(KeyEvent.KEYCODE_F4, 62),
                KeyBinding(KeyEvent.KEYCODE_SOFT_RIGHT, 0),
                KeyBinding(0, 62)
            )
            GarahoKey.BACK -> listOf(
                KeyBinding(KeyEvent.KEYCODE_BACK, 355),
                KeyBinding(KeyEvent.KEYCODE_CLEAR, 0)
            )
            else -> emptyList()
        }
        return candidates.firstOrNull { !it.isEmpty && resolveDefaultKey(it.keyCode, it.scanCode) == logical }
    }

    fun resolveKey(keyCode: Int, scanCode: Int = 0): GarahoKey {
        // Hardware Back is an unconditional safe fallback and is never redirected by learning.
        if (keyCode == KeyEvent.KEYCODE_BACK) return GarahoKey.BACK
        // Learned scanCode takes priority over learned keyCode (OEM keys may share keyCode 0).
        if (scanCode > 0) learnedScanCodes[scanCode]?.let { return it }
        // KYF42 sometimes reports a shared or mismatched keyCode for the four softkeys.
        if (profile == OemProfile.KYOCERA && scanCode in 59..62) return resolveDefaultKey(keyCode, scanCode)
        if (keyCode > 0) learnedKeyCodes[keyCode]?.let { return it }
        return resolveDefaultKey(keyCode, scanCode)
    }

    /** Profile preset / standard Android mapping / Linux scanCode fallback (ignores learned maps). */
    fun resolveDefaultKey(keyCode: Int, scanCode: Int = 0): GarahoKey {
        // Profile-specific overrides for Garaho softkeys, custom keys and OEM dedicated keys
        when (profile) {
            OemProfile.KYOCERA -> {
                // Calibrated on real KYF42 (/system/usr/keylayout/matrix_keypad.kl & gpio-keys.kl):
                //   scan 59 / KEYCODE_F1  -> Left-Top softkey  (SK1)
                //   scan 60 / KEYCODE_F2  -> Right-Top softkey (SK2)
                //   scan 61 / KEYCODE_F3  -> Left-Bottom softkey (SK3)
                //   scan 62 / KEYCODE_F4  -> Right-Bottom softkey (SK4)
                //   scan 63 / APP_SWITCH  -> Custom Key I  (F1)
                //   scan 64 / KEYCODE_F11 -> Custom Key II (F2)
                //   scan 65 / KEYCODE_F12 -> Custom Key III (F3)
                if (scanCode > 0) {
                    when (scanCode) {
                        59 -> return GarahoKey.SOFT_LEFT_TOP
                        60 -> return GarahoKey.SOFT_RIGHT_TOP
                        61 -> return GarahoKey.SOFT_LEFT_BOTTOM
                        62 -> return GarahoKey.SOFT_RIGHT_BOTTOM
                        63 -> return GarahoKey.F1
                        64 -> return GarahoKey.F2
                        65 -> return GarahoKey.F3
                        254 -> return GarahoKey.CAMERA
                    }
                }
                when (keyCode) {
                    KeyEvent.KEYCODE_F1, 131 -> return GarahoKey.SOFT_LEFT_TOP
                    KeyEvent.KEYCODE_F2, 132 -> return GarahoKey.SOFT_RIGHT_TOP
                    KeyEvent.KEYCODE_F3, 133 -> return GarahoKey.SOFT_LEFT_BOTTOM
                    KeyEvent.KEYCODE_F4, 134 -> return GarahoKey.SOFT_RIGHT_BOTTOM
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT -> return GarahoKey.SOFT_LEFT_BOTTOM
                    KeyEvent.KEYCODE_NOTIFICATION, KeyEvent.KEYCODE_INFO -> return GarahoKey.SOFT_LEFT_TOP
                    KeyEvent.KEYCODE_SOFT_RIGHT -> return GarahoKey.SOFT_RIGHT_BOTTOM
                    KeyEvent.KEYCODE_BOOKMARK -> return GarahoKey.SOFT_RIGHT_TOP
                    KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_F5 -> return GarahoKey.F1
                    KeyEvent.KEYCODE_F11, 141, KeyEvent.KEYCODE_F6 -> return GarahoKey.F2
                    KeyEvent.KEYCODE_F12, 142, KeyEvent.KEYCODE_F7 -> return GarahoKey.F3
                    KeyEvent.KEYCODE_ENVELOPE -> return GarahoKey.MAIL
                    KeyEvent.KEYCODE_EXPLORER -> return GarahoKey.BROWSER
                    KeyEvent.KEYCODE_CAMERA -> return GarahoKey.CAMERA
                    KeyEvent.KEYCODE_TV -> return GarahoKey.TV
                }
            }
            OemProfile.SHARP -> when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT -> return GarahoKey.SOFT_LEFT_BOTTOM
                KeyEvent.KEYCODE_SOFT_RIGHT -> return GarahoKey.SOFT_RIGHT_BOTTOM
                KeyEvent.KEYCODE_NOTIFICATION, KeyEvent.KEYCODE_INFO -> return GarahoKey.SOFT_LEFT_TOP
                KeyEvent.KEYCODE_BOOKMARK -> return GarahoKey.SOFT_RIGHT_TOP
                KeyEvent.KEYCODE_F1, 131, KeyEvent.KEYCODE_PROG_RED -> return GarahoKey.F1
                KeyEvent.KEYCODE_F2, 132, KeyEvent.KEYCODE_PROG_GREEN -> return GarahoKey.F2
                KeyEvent.KEYCODE_F3, 133, KeyEvent.KEYCODE_PROG_YELLOW -> return GarahoKey.F3
                KeyEvent.KEYCODE_F4, 134 -> return GarahoKey.SOFT_RIGHT_BOTTOM
                KeyEvent.KEYCODE_F11, 141 -> return GarahoKey.F2
                KeyEvent.KEYCODE_F12, 142 -> return GarahoKey.F3
                KeyEvent.KEYCODE_ENVELOPE -> return GarahoKey.MAIL
                KeyEvent.KEYCODE_EXPLORER -> return GarahoKey.BROWSER
                KeyEvent.KEYCODE_CAMERA -> return GarahoKey.CAMERA
                KeyEvent.KEYCODE_TV -> return GarahoKey.TV
            }
            OemProfile.FUJITSU -> when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT -> return GarahoKey.SOFT_LEFT_BOTTOM
                KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent.KEYCODE_BOOKMARK -> return GarahoKey.SOFT_RIGHT_BOTTOM
                KeyEvent.KEYCODE_NOTIFICATION, KeyEvent.KEYCODE_INFO -> return GarahoKey.SOFT_LEFT_TOP
                KeyEvent.KEYCODE_F1, 131 -> return GarahoKey.F1
                KeyEvent.KEYCODE_F2, 132 -> return GarahoKey.F2
                KeyEvent.KEYCODE_F3, 133 -> return GarahoKey.F3
                KeyEvent.KEYCODE_F4, 134 -> return GarahoKey.SOFT_RIGHT_BOTTOM
                KeyEvent.KEYCODE_F11, 141 -> return GarahoKey.F2
                KeyEvent.KEYCODE_F12, 142 -> return GarahoKey.F3
                KeyEvent.KEYCODE_ENVELOPE -> return GarahoKey.MAIL
                KeyEvent.KEYCODE_EXPLORER -> return GarahoKey.BROWSER
                KeyEvent.KEYCODE_CAMERA -> return GarahoKey.CAMERA
                KeyEvent.KEYCODE_TV -> return GarahoKey.TV
            }
            OemProfile.GENERIC -> when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT -> return GarahoKey.SOFT_LEFT_BOTTOM
                KeyEvent.KEYCODE_SOFT_RIGHT -> return GarahoKey.SOFT_RIGHT_BOTTOM
                KeyEvent.KEYCODE_F1 -> return GarahoKey.F1
                KeyEvent.KEYCODE_F2 -> return GarahoKey.F2
                KeyEvent.KEYCODE_F3 -> return GarahoKey.F3
                KeyEvent.KEYCODE_F4 -> return GarahoKey.SOFT_RIGHT_BOTTOM
            }
        }

        // Standard Android keypad codes
        val std = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> GarahoKey.DPAD_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> GarahoKey.DPAD_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> GarahoKey.DPAD_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> GarahoKey.DPAD_RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> GarahoKey.OK
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> GarahoKey.BACK
            KeyEvent.KEYCODE_CLEAR -> GarahoKey.BACK
            KeyEvent.KEYCODE_HOME -> GarahoKey.HOME
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> GarahoKey.DIGIT_0
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> GarahoKey.DIGIT_1
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> GarahoKey.DIGIT_2
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> GarahoKey.DIGIT_3
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> GarahoKey.DIGIT_4
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> GarahoKey.DIGIT_5
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> GarahoKey.DIGIT_6
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> GarahoKey.DIGIT_7
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> GarahoKey.DIGIT_8
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> GarahoKey.DIGIT_9
            KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> GarahoKey.STAR
            KeyEvent.KEYCODE_POUND -> GarahoKey.POUND
            KeyEvent.KEYCODE_ENVELOPE -> GarahoKey.MAIL
            KeyEvent.KEYCODE_EXPLORER -> GarahoKey.BROWSER
            KeyEvent.KEYCODE_CAMERA -> GarahoKey.CAMERA
            KeyEvent.KEYCODE_TV -> GarahoKey.TV
            KeyEvent.KEYCODE_F4 -> GarahoKey.SIDE_1
            KeyEvent.KEYCODE_F5 -> GarahoKey.SIDE_2
            else -> GarahoKey.UNKNOWN
        }
        if (std != GarahoKey.UNKNOWN) return std

        // Universal Linux scanCode fallback when Android maps an OEM key to KEYCODE_UNKNOWN (0) or vendor code
        if (scanCode > 0) {
            return resolveScanCodeFallback(scanCode)
        }
        return GarahoKey.UNKNOWN
    }

    private fun resolveScanCodeFallback(scanCode: Int): GarahoKey = when (scanCode) {
        59 -> GarahoKey.SOFT_LEFT_TOP
        60 -> GarahoKey.SOFT_RIGHT_TOP
        61 -> GarahoKey.SOFT_LEFT_BOTTOM
        62 -> GarahoKey.SOFT_RIGHT_BOTTOM
        63 -> GarahoKey.F1
        64 -> GarahoKey.F2
        65 -> GarahoKey.F3
        139, 229 -> GarahoKey.SOFT_LEFT_BOTTOM
        230 -> GarahoKey.SOFT_RIGHT_BOTTOM
        103 -> GarahoKey.DPAD_UP
        108 -> GarahoKey.DPAD_DOWN
        105 -> GarahoKey.DPAD_LEFT
        106 -> GarahoKey.DPAD_RIGHT
        28, 352, 353 -> GarahoKey.OK
        1, 158, 355 -> GarahoKey.BACK
        512 -> GarahoKey.DIGIT_0
        513 -> GarahoKey.DIGIT_1
        514 -> GarahoKey.DIGIT_2
        515 -> GarahoKey.DIGIT_3
        516 -> GarahoKey.DIGIT_4
        517 -> GarahoKey.DIGIT_5
        518 -> GarahoKey.DIGIT_6
        519 -> GarahoKey.DIGIT_7
        520 -> GarahoKey.DIGIT_8
        521 -> GarahoKey.DIGIT_9
        522 -> GarahoKey.STAR
        523 -> GarahoKey.POUND
        212, 254 -> GarahoKey.CAMERA
        else -> GarahoKey.UNKNOWN
    }

    /**
     * Action for a non-learning dedicated key. GarahoKey.F1/F2/F3 are kept only so physical
     * custom keys still resolve; their standalone shortcut actions were retired and do nothing.
     */
    fun actionForKey(key: GarahoKey, longPress: Boolean): String = when (key) {
        GarahoKey.F1, GarahoKey.F2, GarahoKey.F3 -> KeyAction.NONE
        GarahoKey.MAIL -> if (!longPress) mailKeyAction else KeyAction.NONE
        GarahoKey.BROWSER -> if (!longPress) browserKeyAction else KeyAction.NONE
        GarahoKey.CAMERA -> if (!longPress) cameraKeyAction else KeyAction.NONE
        GarahoKey.TV -> if (!longPress) tvKeyAction else KeyAction.NONE
        GarahoKey.SIDE_1 -> if (!longPress) side1KeyAction else KeyAction.NONE
        GarahoKey.SIDE_2 -> if (!longPress) side2KeyAction else KeyAction.NONE
        else -> KeyAction.NONE
    }

    fun twoLayerAction(group: Int, digit: Int): String {
        if (digit !in 0..9) return KeyAction.NONE
        return if (group == 1) group1[digit] else if (group == 2) group2[digit] else KeyAction.NONE
    }

    fun setTwoLayerAction(group: Int, digit: Int, action: String) {
        if (digit !in 0..9) return
        if (group == 1) group1[digit] = action else if (group == 2) group2[digit] = action
        save()
    }

    fun save() {
        KeyLearningRules.sanitize(learnedKeyCodes, learnedScanCodes)
        val kcJson = JSONObject()
        for ((k, v) in learnedKeyCodes) kcJson.put(k.toString(), v.name)
        val scJson = JSONObject()
        for ((k, v) in learnedScanCodes) scJson.put(k.toString(), v.name)
        val ed = prefs.edit()
            .putString(KEY_PROFILE, profile.id)
            .putString(KEY_LEARNED_KC, kcJson.toString())
            .putString(KEY_LEARNED_SC, scJson.toString())
            .putInt(KEY_DEBOUNCE, debounceMs.coerceIn(0, 200))
            .putInt(KEY_LONG_PRESS, longPressMs.coerceIn(220, 1500))
            .putInt(KEY_DOUBLE_PRESS, doublePressMs.coerceIn(150, 600))
            .putInt(KEY_REPEAT_INIT, repeatInitialMs.coerceIn(150, 900))
            .putInt(KEY_REPEAT_RATE, repeatIntervalMs.coerceIn(45, 350))
            .putBoolean(KEY_REPEAT_ACCEL, repeatAccel)
            .putBoolean(KEY_SOUND, keySound)
            .putBoolean(KEY_VIBRATE, keyVibrate)
            .putInt(KEY_TWO_LAYER_TIMEOUT, twoLayerTimeoutMs.coerceIn(1000, 10000))
            .putString(KEY_DEFAULT_LEFT, defaultLeftAction)
            .putString(KEY_DEFAULT_RIGHT, defaultRightAction)
            .putBoolean(KEY_STATUS_SWAP, statusBarSwap)
            .putString(KEY_MAIL_ACTION, mailKeyAction)
            .putString(KEY_BROWSER_ACTION, browserKeyAction)
            .putString(KEY_CAMERA_ACTION, cameraKeyAction)
            .putString(KEY_TV_ACTION, tvKeyAction)
            .putString(KEY_SIDE1_ACTION, side1KeyAction)
            .putString(KEY_SIDE2_ACTION, side2KeyAction)
        for (i in 0..9) {
            ed.putString("key.g1.$i", group1[i])
            ed.putString("key.g2.$i", group2[i])
        }
        // Retired F1–F3 standalone shortcut prefs are purged on the next save (old values are ignored).
        for (legacy in LEGACY_PREF_KEYS) ed.remove(legacy)
        ed.apply()
    }

    fun resetDefaults() {
        profile = OemProfile.detect()
        learnedKeyCodes.clear()
        learnedScanCodes.clear()
        debounceMs = 35
        longPressMs = 480
        doublePressMs = 280
        repeatInitialMs = 380
        repeatIntervalMs = 110
        repeatAccel = true
        keySound = false
        keyVibrate = false
        twoLayerTimeoutMs = 3000
        defaultLeftAction = KeyAction.MAIL
        defaultRightAction = KeyAction.CAMERA
        statusBarSwap = false
        mailKeyAction = KeyAction.NONE
        browserKeyAction = KeyAction.NONE
        cameraKeyAction = KeyAction.NONE
        tvKeyAction = KeyAction.NONE
        side1KeyAction = KeyAction.NONE
        side2KeyAction = KeyAction.NONE
        for (i in 0..9) {
            group1[i] = KeyAction.NONE
            group2[i] = KeyAction.NONE
        }
        save()
    }

    /**
     * Portable JSON export storing device metadata, all timing/shortcut settings and the
     * five learned slot bindings (keyCode + scanCode in both map and explicit slot form).
     * Retired F1–F3 shortcut fields are intentionally absent.
     */
    fun exportJson(): String {
        val root = JSONObject()
        root.put("format", "35garaho-keymap-v2")
        root.put("manufacturer", Build.MANUFACTURER ?: "")
        root.put("model", Build.MODEL ?: "")
        root.put("profile", profile.id)
        val kc = JSONObject()
        for ((k, v) in learnedKeyCodes) kc.put(k.toString(), v.name)
        val sc = JSONObject()
        for ((k, v) in learnedScanCodes) sc.put(k.toString(), v.name)
        root.put("learnedKeyCodes", kc)
        root.put("learnedScanCodes", sc)

        // Self-describing 5-slot view: LT/RT/LB/RB → SOFT_*, C → BACK.
        val slotMap = JSONObject()
        for (slot in LearningSlot.ALL) slotMap.put(slot.slotCode, slot.logical.name)
        root.put("slotMap", slotMap)
        val slots = JSONObject()
        for (slot in LearningSlot.ALL) {
            val binding = learnedBindingFor(slot.logical)
            val entry = JSONObject()
            entry.put("logical", slot.logical.name)
            entry.put("keyCode", binding?.keyCode ?: 0)
            entry.put("scanCode", binding?.scanCode ?: 0)
            slots.put(slot.slotCode, entry)
        }
        root.put("slots", slots)

        root.put("debounceMs", debounceMs)
        root.put("longPressMs", longPressMs)
        root.put("doublePressMs", doublePressMs)
        root.put("repeatInitialMs", repeatInitialMs)
        root.put("repeatIntervalMs", repeatIntervalMs)
        root.put("repeatAccel", repeatAccel)
        root.put("keySound", keySound)
        root.put("keyVibrate", keyVibrate)
        root.put("twoLayerTimeoutMs", twoLayerTimeoutMs)
        root.put("defaultLeftAction", defaultLeftAction)
        root.put("defaultRightAction", defaultRightAction)
        root.put("statusBarSwap", statusBarSwap)
        root.put("mailKeyAction", mailKeyAction)
        root.put("browserKeyAction", browserKeyAction)
        root.put("cameraKeyAction", cameraKeyAction)
        root.put("tvKeyAction", tvKeyAction)
        root.put("side1KeyAction", side1KeyAction)
        root.put("side2KeyAction", side2KeyAction)
        val g1 = JSONArray(); val g2 = JSONArray()
        for (i in 0..9) { g1.put(group1[i]); g2.put(group2[i]) }
        root.put("group1", g1)
        root.put("group2", g2)
        return root.toString(2)
    }

    /**
     * Imports a keymap JSON written by this app. Both `v1` archives (without the slots view)
     * and `v2` archives are accepted; legacy f1Short/f1Long/f2Short/f2Long/f3Short/f3Long/
     * showF1F3StripInDefault fields are safely ignored. Back/Clear redirection and duplicate
     * owners are sanitised before the maps are applied.
     */
    fun importJson(raw: String): Boolean = runCatching {
        val root = JSONObject(raw)
        if (!root.optString("format").startsWith("35garaho-keymap")) return false

        val newKeyCodes = linkedMapOf<Int, GarahoKey>()
        val newScanCodes = linkedMapOf<Int, GarahoKey>()
        root.optJSONObject("learnedKeyCodes")?.let { parseLearnedMap(it, newKeyCodes) }
        root.optJSONObject("learnedScanCodes")?.let { parseLearnedMap(it, newScanCodes) }
        if (newKeyCodes.isEmpty() && newScanCodes.isEmpty()) {
            root.optJSONObject("slots")?.let { importSlots(it, newKeyCodes, newScanCodes) }
        }
        KeyLearningRules.sanitize(newKeyCodes, newScanCodes)

        // Parse into locals first so an invalid document never leaves half-applied state.
        val newProfile = OemProfile.fromId(root.optString("profile", profile.id))
        val newDebounce = root.optInt("debounceMs", debounceMs).coerceIn(0, 200)
        val newLongPress = root.optInt("longPressMs", longPressMs).coerceIn(220, 1500)
        val newDoublePress = root.optInt("doublePressMs", doublePressMs).coerceIn(150, 600)
        val newRepeatInitial = root.optInt("repeatInitialMs", repeatInitialMs).coerceIn(150, 900)
        val newRepeatInterval = root.optInt("repeatIntervalMs", repeatIntervalMs).coerceIn(45, 350)
        val newRepeatAccel = root.optBoolean("repeatAccel", repeatAccel)
        val newKeySound = root.optBoolean("keySound", keySound)
        val newKeyVibrate = root.optBoolean("keyVibrate", keyVibrate)
        val newTwoLayerTimeout = root.optInt("twoLayerTimeoutMs", twoLayerTimeoutMs).coerceIn(1000, 10000)
        val newDefaultLeft = root.optString("defaultLeftAction", defaultLeftAction)
        val newDefaultRight = root.optString("defaultRightAction", defaultRightAction)
        val newStatusBarSwap = root.optBoolean("statusBarSwap", statusBarSwap)
        val newMail = root.optString("mailKeyAction", mailKeyAction)
        val newBrowser = root.optString("browserKeyAction", browserKeyAction)
        val newCamera = root.optString("cameraKeyAction", cameraKeyAction)
        val newTv = root.optString("tvKeyAction", tvKeyAction)
        val newSide1 = root.optString("side1KeyAction", side1KeyAction)
        val newSide2 = root.optString("side2KeyAction", side2KeyAction)
        val newGroup1 = group1.copyOf()
        val newGroup2 = group2.copyOf()
        root.optJSONArray("group1")?.let { a ->
            for (i in 0 until minOf(10, a.length())) newGroup1[i] = a.optString(i, KeyAction.NONE)
        }
        root.optJSONArray("group2")?.let { a ->
            for (i in 0 until minOf(10, a.length())) newGroup2[i] = a.optString(i, KeyAction.NONE)
        }

        profile = newProfile
        learnedKeyCodes.clear(); learnedKeyCodes.putAll(newKeyCodes)
        learnedScanCodes.clear(); learnedScanCodes.putAll(newScanCodes)
        debounceMs = newDebounce
        longPressMs = newLongPress
        doublePressMs = newDoublePress
        repeatInitialMs = newRepeatInitial
        repeatIntervalMs = newRepeatInterval
        repeatAccel = newRepeatAccel
        keySound = newKeySound
        keyVibrate = newKeyVibrate
        twoLayerTimeoutMs = newTwoLayerTimeout
        defaultLeftAction = newDefaultLeft
        defaultRightAction = newDefaultRight
        statusBarSwap = newStatusBarSwap
        mailKeyAction = newMail
        browserKeyAction = newBrowser
        cameraKeyAction = newCamera
        tvKeyAction = newTv
        side1KeyAction = newSide1
        side2KeyAction = newSide2
        for (i in 0..9) {
            group1[i] = newGroup1[i]
            group2[i] = newGroup2[i]
        }
        save()
        true
    }.getOrDefault(false)

    /** Parses the self-describing `slots` object (fallback when learned maps are absent). */
    private fun importSlots(
        slots: JSONObject,
        keyCodes: MutableMap<Int, GarahoKey>,
        scanCodes: MutableMap<Int, GarahoKey>
    ) {
        for (slot in LearningSlot.ALL) {
            val entry = slots.optJSONObject(slot.slotCode) ?: continue
            val logical = GarahoKey.fromName(entry.optString("logical", slot.logical.name))
            if (logical == GarahoKey.UNKNOWN) continue
            val kc = entry.optInt("keyCode", 0)
            val sc = entry.optInt("scanCode", 0)
            if (kc > 0 || sc > 0) KeyLearningRules.apply(keyCodes, scanCodes, logical, kc, sc)
        }
    }

    companion object {
        const val KEY_PROFILE = "key.profile"
        const val KEY_LEARNED_KC = "key.learned.kc"
        const val KEY_LEARNED_SC = "key.learned.sc"
        const val KEY_DEBOUNCE = "key.debounceMs"
        const val KEY_LONG_PRESS = "key.longPressMs"
        const val KEY_DOUBLE_PRESS = "key.doublePressMs"
        const val KEY_REPEAT_INIT = "key.repeatInitialMs"
        const val KEY_REPEAT_RATE = "key.repeatIntervalMs"
        const val KEY_REPEAT_ACCEL = "key.repeatAccel"
        const val KEY_SOUND = "key.sound"
        const val KEY_VIBRATE = "key.vibrate"
        const val KEY_TWO_LAYER_TIMEOUT = "key.twoLayerTimeoutMs"
        const val KEY_DEFAULT_LEFT = "key.defaultLeft"
        const val KEY_DEFAULT_RIGHT = "key.defaultRight"
        const val KEY_STATUS_SWAP = "key.statusBarSwap"
        const val KEY_MAIL_ACTION = "key.oem.mail"
        const val KEY_BROWSER_ACTION = "key.oem.browser"
        const val KEY_CAMERA_ACTION = "key.oem.camera"
        const val KEY_TV_ACTION = "key.oem.tv"
        const val KEY_SIDE1_ACTION = "key.oem.side1"
        const val KEY_SIDE2_ACTION = "key.oem.side2"

        /**
         * Retired standalone F1–F3 shortcut preference keys. They are never read again; the
         * literals are kept only so the next save can purge stale values from old installs.
         */
        private val LEGACY_PREF_KEYS = listOf(
            "key.f1.short", "key.f1.long",
            "key.f2.short", "key.f2.long",
            "key.f3.short", "key.f3.long",
            "key.f1f3Strip"
        )
    }
}
