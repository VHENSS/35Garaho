package zes.grh.core.input

import android.content.SharedPreferences
import android.view.KeyEvent

/**
 * Physical keys that can carry a long-press shortcut: the 26 letters A–Z and the ten digits 0–9.
 * `label` is both the human-readable key cap and the stable preference suffix (`qwerty.binding.A`,
 * `qwerty.binding.0`). Numeric keypad keycodes map onto the same digit entries.
 */
enum class QwertyKey(val label: String) {
    A("A"), B("B"), C("C"), D("D"), E("E"), F("F"), G("G"), H("H"), I("I"),
    J("J"), K("K"), L("L"), M("M"), N("N"), O("O"), P("P"), Q("Q"), R("R"),
    S("S"), T("T"), U("U"), V("V"), W("W"), X("X"), Y("Y"), Z("Z"),
    NUM_0("0"), NUM_1("1"), NUM_2("2"), NUM_3("3"), NUM_4("4"),
    NUM_5("5"), NUM_6("6"), NUM_7("7"), NUM_8("8"), NUM_9("9");

    companion object {
        val ALL: List<QwertyKey> = values().toList()
        val LETTERS: List<QwertyKey> = ALL.filter { it.ordinal < 26 }
        val DIGITS: List<QwertyKey> = ALL.filter { it.ordinal >= 26 }

        /**
         * Maps an Android keycode to a bindable Qwerty key. Android's public constants are
         * contiguous for A–Z, 0–9 and the numeric keypad; both letter and numpad digits land on
         * the same digit entry so a shortcut works whichever keyboard produced it.
         */
        fun fromKeyCode(keyCode: Int): QwertyKey? = when {
            keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z ->
                ALL[keyCode - KeyEvent.KEYCODE_A]
            keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 ->
                ALL[26 + keyCode - KeyEvent.KEYCODE_0]
            keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 ->
                ALL[26 + keyCode - KeyEvent.KEYCODE_NUMPAD_0]
            else -> null
        }

        fun fromLabel(label: Char): QwertyKey? {
            val upper = label.uppercaseChar()
            return ALL.firstOrNull { it.label[0] == upper }
        }
    }
}

/**
 * Built-in actions available as a long-press shortcut target. The [id] is the stable wire value
 * stored under `qwerty.binding.<key>` as `action:<id>`; [labelRes] resolves the localized label in
 * the 14-language `garaho_qwerty.xml` resource file.
 */
enum class QwertyQuickAction(val id: String, val labelRes: String) {
    CONTROL_CENTER("control_center", "qwerty_action_control_center"),
    NOTIFICATIONS("notifications", "qwerty_action_notifications"),
    SETTINGS("settings", "qwerty_action_settings"),
    WIFI("wifi", "qwerty_action_wifi"),
    BLUETOOTH("bluetooth", "qwerty_action_bluetooth"),
    FLASHLIGHT("flashlight", "qwerty_action_flashlight"),
    MUTE("mute", "qwerty_action_mute"),
    LOCK_SCREEN("lock_screen", "qwerty_action_lock_screen"),
    DRAWER("drawer", "qwerty_action_drawer"),
    SEARCH("search", "qwerty_action_search");

    companion object {
        /** Case-insensitive parse of the wire id or the enum name; unknown values return null. */
        fun fromWire(raw: String?): QwertyQuickAction? {
            val value = raw?.trim()?.lowercase() ?: return null
            if (value.isEmpty()) return null
            return values().firstOrNull { it.id == value || it.name.lowercase() == value }
        }
    }
}

/** A shortcut target: an installed app component (`pkg/cls`) or one of the built-in actions. */
sealed class QwertyShortcutTarget {
    /** [component] is `ComponentName.flattenToString()`; [label] is a cached display name. */
    data class App(val component: String, val label: String = "") : QwertyShortcutTarget()
    data class Action(val action: QwertyQuickAction) : QwertyShortcutTarget()
}

/** One key → target binding (unique per key). */
data class QwertyShortcut(val key: QwertyKey, val target: QwertyShortcutTarget)

/** Possible reasons a candidate binding is not acceptable without user action. */
enum class QwertyConflict {
    /** The key already has a different binding; "same key can only have one binding". */
    KEY_ALREADY_BOUND,
    /** The key is reserved for the optional single-key D-pad navigation layout. */
    RESERVED_FOR_SINGLE_KEY_NAV,
    /** An app component could not be parsed as a `pkg/cls` component. */
    INVALID_TARGET
}

/** Outcome of [QwertyShortcutStore.bind]. */
data class QwertyBindResult(
    val applied: Boolean,
    /** The binding that was overwritten (null when the key was free). */
    val replaced: QwertyShortcutTarget? = null,
    val conflicts: Set<QwertyConflict> = emptySet()
)

/**
 * String codec for the binding value stored in SharedPreferences.
 *
 *  - `app:<pkg>/<cls>` or `app:<pkg>/<cls>|<label>` for an app (the label is display-only);
 *  - `action:<id>` for a built-in action;
 *  - the decoder also tolerates a bare action id or bare component (early builds/hand edits).
 *
 * Corrupt or unknown values decode to null so a stale preference can never crash Home or leak a
 * raw enum name into the UI.
 */
object QwertyShortcutCodec {
    const val ACTION_PREFIX = "action:"
    const val APP_PREFIX = "app:"
    const val LABEL_SEPARATOR = "|"

    fun isValidComponent(component: String): Boolean {
        val c = component.trim()
        if (c.length !in 3..300) return false
        if (c.count { it == '/' } != 1) return false
        val (pkg, cls) = c.split('/', limit = 2)
        if (pkg.isEmpty() || cls.isEmpty()) return false
        if (c.any { it.isWhitespace() || it == '|' || it == '\n' }) return false
        return true
    }

    fun encode(target: QwertyShortcutTarget): String = when (target) {
        is QwertyShortcutTarget.Action -> ACTION_PREFIX + target.action.id
        is QwertyShortcutTarget.App -> {
            val component = target.component.trim()
            val label = target.label.replace('|', ' ').replace('\n', ' ').trim()
            APP_PREFIX + component + if (label.isNotEmpty()) LABEL_SEPARATOR + label else ""
        }
    }

    fun decode(raw: String?): QwertyShortcutTarget? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (text.startsWith(ACTION_PREFIX, ignoreCase = true)) {
            return QwertyQuickAction.fromWire(text.substring(ACTION_PREFIX.length))
                ?.let { QwertyShortcutTarget.Action(it) }
        }
        if (text.startsWith(APP_PREFIX, ignoreCase = true)) {
            val body = text.substring(APP_PREFIX.length)
            val sep = body.indexOf(LABEL_SEPARATOR)
            val component = (if (sep >= 0) body.substring(0, sep) else body).trim()
            val label = if (sep >= 0) body.substring(sep + 1).trim() else ""
            if (!isValidComponent(component)) return null
            return QwertyShortcutTarget.App(component, label)
        }
        // Tolerant rewrites: bare action id ("settings") or bare component ("pkg/cls").
        QwertyQuickAction.fromWire(text)?.let { return QwertyShortcutTarget.Action(it) }
        if (isValidComponent(text)) return QwertyShortcutTarget.App(text)
        return null
    }
}

/**
 * Pure model for the QWERTY long-press Home shortcuts.
 *
 * Storage contract (all keys start with `qwerty.`, off by default so a non-QWERTY device is
 * untouched until the user enables it):
 *  - `qwerty.enabled` Boolean, default false;
 *  - `qwerty.thresholdMs` Int, one of [THRESHOLDS_MS] (400 / 500 / 650, default 500);
 *  - `qwerty.binding.<A–Z|0–9>` String, one per bound key, encoded by [QwertyShortcutCodec].
 *
 * One key can only ever hold one binding because the persisted storage is keyed by the key
 * itself. [conflictsFor] reports the "already bound" conflict so a management UI can decide to
 * replace or keep it; [QwertyShortcutStore.bind] defaults to replace and [QwertyBindResult.replaced]
 * lets callers undo/announce the overwrite.
 */
object QwertyShortcutModel {
    val THRESHOLDS_MS: List<Int> = listOf(400, 500, 650)
    const val DEFAULT_THRESHOLD_MS = 500

    const val KEY_ENABLED = "qwerty.enabled"
    const val KEY_THRESHOLD_MS = "qwerty.thresholdMs"
    const val KEY_BINDING_PREFIX = "qwerty.binding."
    const val PREFS_PREFIX = "qwerty."

    /** Every preference key this module may write; useful for backup whitelists/tests. */
    val ALL_KEYS: List<String> = listOf(KEY_ENABLED, KEY_THRESHOLD_MS) +
        QwertyKey.ALL.map { bindingKey(it) }

    private const val ALT_MASK = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON
    private const val SYM_MASK = KeyEvent.META_SYM_ON
    private const val CTRL_MASK = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON
    private const val META_MASK = KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON or KeyEvent.META_META_RIGHT_ON

    /** Modifier mask that disqualifies a QWERTY shortcut (Shift is allowed: it is still A–Z). */
    val BLOCKED_META_MASK: Int = ALT_MASK or SYM_MASK or CTRL_MASK or META_MASK

    fun bindingKey(key: QwertyKey): String = KEY_BINDING_PREFIX + key.label

    fun isShortcutPrefKey(prefKey: String): Boolean = prefKey.startsWith(PREFS_PREFIX)

    fun thresholdIndex(ms: Int): Int = THRESHOLDS_MS.indexOf(ms).let { if (it >= 0) it else 1 }

    fun sanitizeThreshold(ms: Int): Int = THRESHOLDS_MS[thresholdIndex(ms)]

    /** Cycles through 400 → 500 → 650 (wraps both directions). */
    fun nextThreshold(currentMs: Int, delta: Int = 1): Int {
        val n = THRESHOLDS_MS.size
        return THRESHOLDS_MS[((thresholdIndex(currentMs) + delta) % n + n) % n]
    }

    fun isModifierFree(metaState: Int): Boolean = metaState and BLOCKED_META_MASK == 0

    /** A–Z/0–9 key with no Ctrl/Alt/Meta/Sym modifier, or null for every other event. */
    fun shortcutKeyFor(keyCode: Int, metaState: Int): QwertyKey? =
        if (isModifierFree(metaState)) QwertyKey.fromKeyCode(keyCode) else null

    /** Single-key D-pad letters reserved under the optional navigation layout. */
    fun reservedForSingleKeyNav(key: QwertyKey, singleKeyNav: Boolean, navLayout: String): Boolean {
        if (!singleKeyNav) return false
        val wasd = navLayout == DeviceInputConfig.LAYOUT_WASD
        return if (wasd) key in WASD_KEYS else key in IJKL_KEYS
    }

    private val IJKL_KEYS = setOf(QwertyKey.I, QwertyKey.J, QwertyKey.K, QwertyKey.L)
    private val WASD_KEYS = setOf(QwertyKey.W, QwertyKey.A, QwertyKey.S, QwertyKey.D)

    /**
     * Conflict set for proposing [key] → [target]. A key that is already bound yields
     * [QwertyConflict.KEY_ALREADY_BOUND] (the caller may then choose replace); a key reserved by
     * single-key navigation is rejected so the two input layers never fight over one press.
     */
    fun conflictsFor(
        key: QwertyKey,
        target: QwertyShortcutTarget,
        bindings: Map<QwertyKey, QwertyShortcutTarget>,
        singleKeyNav: Boolean = false,
        navLayout: String = DeviceInputConfig.LAYOUT_IJKL
    ): Set<QwertyConflict> {
        val out = LinkedHashSet<QwertyConflict>()
        if (bindings.containsKey(key)) out += QwertyConflict.KEY_ALREADY_BOUND
        if (target is QwertyShortcutTarget.App && !QwertyShortcutCodec.isValidComponent(target.component)) {
            out += QwertyConflict.INVALID_TARGET
        }
        if (reservedForSingleKeyNav(key, singleKeyNav, navLayout)) {
            out += QwertyConflict.RESERVED_FOR_SINGLE_KEY_NAV
        }
        return out
    }
}

/**
 * SharedPreferences view of the shortcut table. Every read hits the preference store directly so
 * a change made by the management page takes effect on the very next key press (no stale cache).
 */
class QwertyShortcutStore(private val prefs: SharedPreferences) {
    /** Master switch; default OFF on every preset until the user opts in. */
    var enabled: Boolean
        get() = prefs.getBoolean(QwertyShortcutModel.KEY_ENABLED, false)
        set(value) { prefs.edit().putBoolean(QwertyShortcutModel.KEY_ENABLED, value).apply() }

    /** Long-press threshold; corrupt/unsupported values fall back to 500 ms. */
    var thresholdMs: Int
        get() = QwertyShortcutModel.sanitizeThreshold(
            prefs.getInt(QwertyShortcutModel.KEY_THRESHOLD_MS, QwertyShortcutModel.DEFAULT_THRESHOLD_MS)
        )
        set(value) {
            prefs.edit().putInt(QwertyShortcutModel.KEY_THRESHOLD_MS, QwertyShortcutModel.sanitizeThreshold(value)).apply()
        }

    /** Every valid binding in A–Z/0–9 order; corrupt entries are skipped, never thrown. */
    fun bindings(): Map<QwertyKey, QwertyShortcutTarget> {
        val out = LinkedHashMap<QwertyKey, QwertyShortcutTarget>()
        for (key in QwertyKey.ALL) {
            val target = QwertyShortcutCodec.decode(prefs.getString(QwertyShortcutModel.bindingKey(key), null))
            if (target != null) out[key] = target
        }
        return out
    }

    fun targetFor(key: QwertyKey): QwertyShortcutTarget? =
        QwertyShortcutCodec.decode(prefs.getString(QwertyShortcutModel.bindingKey(key), null))

    /**
     * Keys currently claimed by the optional single-key D-pad navigation (empty when that
     * layout is off or inert on the GARAHO flip preset). Both the management UI and the
     * long-press controller use this so one letter press can never both navigate and fire.
     */
    fun navReservedKeys(): Set<QwertyKey> {
        val device = DeviceInputConfig(prefs)
        if (device.isGarahoPreset || !device.singleKeyNav) return emptySet()
        return QwertyKey.ALL.filterTo(LinkedHashSet()) {
            QwertyShortcutModel.reservedForSingleKeyNav(it, true, device.navLayout)
        }
    }

    /**
     * Binds [key] → [target]. With [replaceExisting] (the default) an existing binding for the
     * same key is overwritten exactly once and returned in [QwertyBindResult.replaced]; with
     * false the attempt is rejected with [QwertyConflict.KEY_ALREADY_BOUND]. A key reserved by
     * the optional single-key navigation layout or an invalid app component is rejected.
     */
    fun bind(key: QwertyKey, target: QwertyShortcutTarget, replaceExisting: Boolean = true): QwertyBindResult {
        val device = DeviceInputConfig(prefs)
        val current = bindings()
        val conflicts = QwertyShortcutModel.conflictsFor(
            key, target, current,
            singleKeyNav = device.singleKeyNav && !device.isGarahoPreset,
            navLayout = device.navLayout
        ).toMutableSet()
        if (replaceExisting) conflicts.remove(QwertyConflict.KEY_ALREADY_BOUND)
        if (conflicts.isNotEmpty()) return QwertyBindResult(applied = false, conflicts = conflicts)
        val replaced = current[key]
        prefs.edit().putString(QwertyShortcutModel.bindingKey(key), QwertyShortcutCodec.encode(target)).apply()
        return QwertyBindResult(applied = true, replaced = replaced)
    }

    /** Removes one binding and returns the target that was there (null when already free). */
    fun clear(key: QwertyKey): QwertyShortcutTarget? {
        val old = targetFor(key)
        prefs.edit().remove(QwertyShortcutModel.bindingKey(key)).apply()
        return old
    }

    /** Removes every binding but keeps the master switch and the threshold. */
    fun clearAll() {
        val edit = prefs.edit()
        for (key in QwertyKey.ALL) edit.remove(QwertyShortcutModel.bindingKey(key))
        edit.apply()
    }

    /** Restores the factory state for this module: OFF, 500 ms, no bindings. */
    fun resetAll() {
        val edit = prefs.edit()
        for (k in QwertyShortcutModel.ALL_KEYS) edit.remove(k)
        edit.apply()
    }
}
