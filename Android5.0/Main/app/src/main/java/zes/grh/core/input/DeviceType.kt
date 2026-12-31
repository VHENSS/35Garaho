package zes.grh.core.input

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.garaho.HomeGesturePolicy

/**
 * The six phone-type families of the conditional setup-wizard classification.
 *
 * Six phone-type families cover the supported hardware categories, consolidating the
 * legacy TOUCH_T9, QWERTY_TOUCHPAD, and QWERTY_PLAIN categories into the families below.
 * [fromId] still parses older eight-category wire ids so upgrades preserve the saved choice.
 *
 * Capability flags are *family* capabilities ("this type may/does have …"). Hardware that
 * varies within a family (a touchscreen KEYPAD_T9_NO_SOFT such as the Qin F22, or a
 * QWERTY_NO_DPAD with/without a touchpad) is resolved at runtime by [DeviceCapabilities].
 *
 * Preset mapping (kept compatible with the six existing [DevicePreset]s):
 *  - GARAHO_FLIP → GARAHO_FLIP; KEYPAD_T9_SOFT → KEYPAD_T9;
 *  - KEYPAD_T9_NO_SOFT → TOUCH_T9 when a touchscreen is present, else KEYPAD_T9;
 *  - QWERTY_DPAD → QWERTY_DPAD;
 *  - QWERTY_NO_DPAD → QWERTY_TOUCHPAD when a touchpad is present, else QWERTY_PLAIN;
 *  - CUSTOM → null: no preset/remap/input preference is ever rewritten.
 *
 * The type is persisted under `device.phoneCategory` (legacy key name kept for compatibility).
 */
enum class DeviceType(
    /** Stable wire id persisted in `device.phoneCategory`. */
    val id: String,
    /** Localized label resource name in `garaho_device_type.xml` (all 14 locales). */
    val labelKey: String,
    /** Family may have a touchscreen (exact presence comes from [DeviceCapabilities]). */
    val hasTouch: Boolean,
    /** True for the calibrated Japanese four-softkey flip phone. */
    val hasSoftkeys: Boolean,
    /** Full QWERTY keyboard family. */
    val hasQwerty: Boolean,
    /** Physical D-pad family (GARAHO / 9-key / QWERTY_DPAD). */
    val hasDpad: Boolean,
    /** Family may carry a capacitive/optical touchpad (exact presence from [DeviceCapabilities]). */
    val hasTouchpad: Boolean,
    /** Garaho / KYOCERA OEM profile relevant. */
    val hasGarahoOem: Boolean
) {
    /** Japanese flip phone with four physical softkeys (KYF42 / GRATINA and similar). */
    GARAHO_FLIP(
        "garaho_flip", "device_type_garaho_flip",
        hasTouch = false, hasSoftkeys = true, hasQwerty = false, hasDpad = true, hasTouchpad = false, hasGarahoOem = true
    ),

    /** 9-key phone with left/right softkeys (softkey- and touch-related rows only). */
    KEYPAD_T9_SOFT(
        "keypad_t9_soft", "device_type_keypad_t9_soft",
        hasTouch = true, hasSoftkeys = true, hasQwerty = false, hasDpad = true, hasTouchpad = false, hasGarahoOem = false
    ),

    /** 9-key phone without left/right softkeys (touchscreen Qin F22 or non-touch). */
    KEYPAD_T9_NO_SOFT(
        "keypad_t9_no_soft", "device_type_keypad_t9_no_soft",
        hasTouch = true, hasSoftkeys = false, hasQwerty = false, hasDpad = true, hasTouchpad = false, hasGarahoOem = false
    ),

    /** Full QWERTY keyboard with a D-pad (may include a touchpad). */
    QWERTY_DPAD(
        "qwerty_dpad", "device_type_qwerty_dpad",
        hasTouch = true, hasSoftkeys = false, hasQwerty = true, hasDpad = true, hasTouchpad = true, hasGarahoOem = false
    ),

    /** Full QWERTY keyboard without a D-pad (with or without a touchpad). */
    QWERTY_NO_DPAD(
        "qwerty_no_dpad", "device_type_qwerty_no_dpad",
        hasTouch = true, hasSoftkeys = false, hasQwerty = true, hasDpad = false, hasTouchpad = true, hasGarahoOem = false
    ),

    /**
     * Pure custom (SHOW_ALL): every row/section is unlocked and selecting it writes ONLY the
     * category. No preset, remap, touchpad, single-key-nav or other option is ever modified.
     */
    CUSTOM(
        "custom", "device_type_custom",
        hasTouch = true, hasSoftkeys = true, hasQwerty = true, hasDpad = true, hasTouchpad = true, hasGarahoOem = true
    );

    /** The calibrated Garaho flip-phone mode. */
    val isGaraho: Boolean get() = this == GARAHO_FLIP

    /** Pure custom escape hatch: unlock every row without touching any setting. */
    val isCustom: Boolean get() = this == CUSTOM

    companion object {
        /** Existing installs without a stored type behave like the calibrated flip phone. */
        val DEFAULT: DeviceType = GARAHO_FLIP

        /** The five physical types (picker order) before the [CUSTOM] escape hatch. */
        val HARDWARE: List<DeviceType> = values().filter { !it.isCustom }

        /**
         * Parses both the new six canonical ids and the legacy eight-category ids:
         *  - `touch_t9` → KEYPAD_T9_NO_SOFT
         *  - `qwerty_touchpad`, `qwerty_plain` → QWERTY_NO_DPAD
         *  - `keypad_t9_no_soft`, `keypad_t9_soft`, `garaho_flip`, `qwerty_dpad`, `custom` are
         *    already canonical.
         * Returns null for an unknown/blank id.
         */
        fun fromId(raw: String?): DeviceType? {
            if (raw == null) return null
            values().firstOrNull { it.id == raw }?.let { return it }
            return when (raw) {
                "touch_t9" -> KEYPAD_T9_NO_SOFT
                "qwerty_touchpad", "qwerty_plain" -> QWERTY_NO_DPAD
                else -> null
            }
        }

        /** True when [raw] is one of the retired eight-category ids that [fromId] maps. */
        fun isLegacyId(raw: String?): Boolean = when (raw) {
            "touch_t9", "qwerty_touchpad", "qwerty_plain" -> true
            else -> false
        }

        /**
         * Migration rule for installs that predate `device.phoneCategory`: derive the family
         * from the existing [DevicePreset] without changing that preset.
         *
         * The preset's documented meanings drive the merge: TOUCH_T9 → KEYPAD_T9_NO_SOFT,
         * QWERTY_TOUCHPAD / QWERTY_PLAIN → QWERTY_NO_DPAD. An explicit stored category (including
         * KEYPAD_T9_SOFT and CUSTOM) always wins.
         */
        fun fromPreset(preset: DevicePreset): DeviceType = when (preset) {
            DevicePreset.GARAHO_FLIP -> GARAHO_FLIP
            DevicePreset.TOUCH_T9 -> KEYPAD_T9_NO_SOFT
            DevicePreset.KEYPAD_T9 -> KEYPAD_T9_NO_SOFT
            DevicePreset.QWERTY_DPAD -> QWERTY_DPAD
            DevicePreset.QWERTY_TOUCHPAD -> QWERTY_NO_DPAD
            DevicePreset.QWERTY_PLAIN -> QWERTY_NO_DPAD
        }
    }
}

/**
 * Runtime hardware capabilities that vary inside one [DeviceType] family:
 * touchscreen presence (Qin F22 vs non-touch 9-key) and touchpad presence (QWERTY_NO_DPAD /
 * QWERTY_DPAD variants). Pure data so the policy stays JVM-testable.
 */
data class DeviceCapabilities(
    val touchscreen: Boolean = false,
    val touchpad: Boolean = false
) {
    companion object {
        val NONE = DeviceCapabilities()

        /**
         * Best-effort hint when only a preset is available: TOUCH_T9 implies a touchscreen,
         * QWERTY_TOUCHPAD and QWERTY_DPAD imply a touchpad.
         */
        fun fromPreset(preset: DevicePreset): DeviceCapabilities = when (preset) {
            DevicePreset.TOUCH_T9 -> DeviceCapabilities(touchscreen = true)
            DevicePreset.QWERTY_TOUCHPAD -> DeviceCapabilities(touchpad = true)
            DevicePreset.QWERTY_DPAD -> DeviceCapabilities(touchpad = true)
            else -> NONE
        }

        /** Hint from the currently stored preset (never writes). */
        fun fromPrefs(prefs: SharedPreferences): DeviceCapabilities =
            fromPreset(DeviceInputConfig(prefs).preset)

        /**
         * Detects the variable hardware capabilities: touchscreen from PackageManager /
         * Configuration, touchpad from a trackball/wheel navigation configuration. Does NOT
         * classify the device type — the wizard user chooses the type explicitly.
         */
        fun detect(context: Context): DeviceCapabilities {
            val pm = context.packageManager
            val cfg = context.resources.configuration
            val touch = runCatching { pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) }
                .getOrDefault(false) || cfg.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH
            val nav = cfg.navigation
            val touchpad = nav == Configuration.NAVIGATION_TRACKBALL || nav == Configuration.NAVIGATION_WHEEL
            return DeviceCapabilities(touchscreen = touch, touchpad = touchpad)
        }
    }
}

/**
 * Feature identifiers of the conditional visibility matrix. They describe *capabilities/settings
 * groups* shared by the wizard's keys step and the Settings screens; the wizard uses a smaller
 * [DeviceTypeVisibility], while Settings can filter any row/section via [DeviceTypePolicy].
 */
enum class DeviceFeature {
    /** The phone-type picker itself. */
    DEVICE_TYPE,
    /** Raw six-value DevicePreset picker — unlocked only for CUSTOM. */
    LEGACY_PRESET,
    /** Physical softkey layout/engine and guided five-key learning. */
    SOFTKEYS,
    /** Garaho / KYOCERA OEM profile rows. */
    GARAHO_OEM,
    /** On-screen bottom bar ("touch bar") mode and styling. */
    TOUCH_BAR,
    /** Home touch gestures. */
    TOUCH_GESTURES,
    /** QWERTY long-press Home shortcuts. */
    QWERTY_SHORTCUTS,
    /** App Drawer direct type-to-search. */
    TYPE_TO_SEARCH,
    /** Horizontal infinite scroll for Home and the App Drawer. */
    HORIZONTAL_SCROLL,
    /** Touchpad → D-pad processing. */
    TOUCHPAD,
    /** Single-key IJKL/WASD D-pad navigation. */
    SINGLE_KEY_NAV,
    /** Non-Garaho device remap rows (softkeys, confirm, directions, reset). */
    DEVICE_REMAP,
    /** T9 `*` / `#` softkey-substitute hints. */
    T9_STAR_HASH,
    /** Guided five-key learning rows. */
    KEY_LEARNING,
    /** Key tester (always available). */
    KEY_TESTER,
    /** ENTER / TAB / BACKSPACE-ESC / Alt+IJKL keyboard navigation paths. */
    KEYBOARD_NAV,
    /** Long-press ENTER/OK → Quick Home menu. */
    LONG_PRESS_ENTER
}

/**
 * Conditional row visibility for the wizard's keys step. Every value is derived from the single
 * [DeviceTypePolicy.isFeatureVisible] matrix (no duplicated logic in the dialog).
 */
data class DeviceTypeVisibility(
    val softkeyRows: Boolean,
    val qwertyRows: Boolean,
    val singleKeyNavRow: Boolean,
    val touchpadRow: Boolean,
    val touchGestureRow: Boolean,
    val touchBarRow: Boolean,
    val legacyPresetRow: Boolean,
    val keyTesterRow: Boolean = true,
    val continueRow: Boolean = true
)

/**
 * Declarative snapshot of everything [DeviceTypePolicy.apply] writes for a non-CUSTOM type.
 *
 * Nine settings plus `device.phoneCategory`. Making this a pure data class keeps the
 * auto-apply contract reviewable and testable.
 */
data class DeviceTypeAutoConfig(
    val preset: DevicePreset,
    val singleKeyNav: Boolean,
    val navLayout: String,
    val longPressOkMenu: Boolean,
    val drawerTypeSearch: Boolean,
    val qwertyLongPress: Boolean,
    val touchpadEnabled: Boolean,
    val touchGestures: Boolean,
    val softkeyMode: SoftkeyMode
)

/**
 * SINGLE POLICY API for the conditional "phone type" classification.
 *
 * It owns:
 *  1. persistence + migration (`device.phoneCategory`, legacy 8-id rewrite, preset inference);
 *  2. the feature/visibility matrix ([isFeatureVisible], [visibleFeatures], [visibility]) that
 *     the wizard AND the Settings screens share;
 *  3. the auto-apply matrix ([autoConfig], [apply]) — CUSTOM writes ONLY the category;
 *  4. a Settings row-id → [DeviceFeature] map ([isSettingsRowVisible], [SETTINGS_SECTIONS]) so
 *     the Settings screen can hide rows/sections without re-implementing any condition.
 *
 * Remap key codes (`device.remap.*`), key profile, softkey engine and unrelated preferences are
 * never modified.
 */
object DeviceTypePolicy {
    /** The one preference key owned by the classification itself (original name kept). */
    const val KEY_CATEGORY = "device.phoneCategory"

    /** Every preference key this policy may write for a non-CUSTOM type (backup checklist). */
    val ALL_KEYS: List<String> = listOf(
        KEY_CATEGORY,
        DeviceInputConfig.KEY_PRESET,
        DeviceInputConfig.KEY_SINGLE_KEY_NAV,
        DeviceInputConfig.KEY_NAV_LAYOUT,
        DeviceInputConfig.KEY_LONG_OK_MENU,
        DrawerTypeSearchPolicy.KEY_ENABLED,
        QwertyShortcutModel.KEY_ENABLED,
        TouchpadDpadSettings.KEY_ENABLED,
        HomeGesturePolicy.KEY_TOUCH_GESTURES,
        SoftkeyConfig.KEY_MODE
    )

    /** The nine keys auto-applied for a non-CUSTOM type (in addition to [KEY_CATEGORY]). */
    val AUTO_APPLIED_KEYS: List<String> = ALL_KEYS - KEY_CATEGORY

    /** The category stored on disk, or null when missing/corrupt. Understands legacy ids. */
    fun stored(prefs: SharedPreferences): DeviceType? {
        val raw = runCatching { prefs.getString(KEY_CATEGORY, null) }.getOrNull() ?: return null
        return DeviceType.fromId(raw)
    }

    /** Stored type (legacy ids mapped), else inferred from the current preset. Never writes. */
    fun read(prefs: SharedPreferences): DeviceType =
        stored(prefs) ?: DeviceType.fromPreset(DeviceInputConfig(prefs).preset)

    /**
     * Migrates a pre-classification install (or a legacy 8-id choice):
     *  - valid stored legacy id → rewrite `device.phoneCategory` to the new 6-value canonical id;
     *  - no stored id → infer from the existing preset and persist it;
     *  - explicit canonical id → untouched.
     * Never applies an auto-config and never changes the preset.
     */
    fun migrate(prefs: SharedPreferences): DeviceType {
        val raw = runCatching { prefs.getString(KEY_CATEGORY, null) }.getOrNull()
        val mapped = DeviceType.fromId(raw)
        if (mapped != null) {
            if (raw != mapped.id) prefs.edit().putString(KEY_CATEGORY, mapped.id).apply()
            return mapped
        }
        val inferred = DeviceType.fromPreset(DeviceInputConfig(prefs).preset)
        prefs.edit().putString(KEY_CATEGORY, inferred.id).apply()
        return inferred
    }

    // ------------------------------------------------------------ feature / visibility matrix

    /**
     * The single conditional-visibility matrix. Pure; depends only on the type and the runtime
     * touch/touchpad capabilities.
     *
     * Summary (CUSTOM sees everything; GARAHO sees softkeys/learning/OEM/tester only):
     *  - GARAHO_FLIP: SOFTKEYS, KEY_LEARNING, GARAHO_OEM, KEY_TESTER, DEVICE_TYPE. Hidden:
     *    touch gestures/touch bar, all QWERTY paths, touchpad, single-key nav, non-Garaho remap,
     *    T9 * / # hints.
     *  - KEYPAD_T9_SOFT: softkey + touch related (softkeys, learning, touch bar, touch gestures
     *    when a touchscreen exists, remap, T9 * / #, keyboard nav, long-press Enter), tester.
     *  - KEYPAD_T9_NO_SOFT: remap, bottom (touch) bar, touch gestures when touchscreen exists,
     *    T9 * / # hints, keyboard nav, long-press Enter, tester. No softkeys/learning/OEM.
     *  - QWERTY_DPAD: touchpad, horizontal scroll, QWERTY shortcuts, type-to-search, remap,
     *    touch bar/gestures, keyboard nav, long-press Enter, tester. Hidden: Garaho OEM,
     *    T9 * / #, single-key nav, softkeys/learning.
     *  - QWERTY_NO_DPAD: same as QWERTY_DPAD plus single-key nav; touchpad row always visible
     *    (auto-enabled when a touchpad exists, prominently toggleable otherwise).
     *  - CUSTOM: every feature visible.
     */
    fun isFeatureVisible(
        type: DeviceType,
        feature: DeviceFeature,
        caps: DeviceCapabilities = DeviceCapabilities.NONE
    ): Boolean {
        if (type.isCustom) return true
        return when (feature) {
            DeviceFeature.DEVICE_TYPE, DeviceFeature.KEY_TESTER -> true
            DeviceFeature.LEGACY_PRESET -> false
            DeviceFeature.SOFTKEYS, DeviceFeature.KEY_LEARNING ->
                type == DeviceType.GARAHO_FLIP || type == DeviceType.KEYPAD_T9_SOFT
            DeviceFeature.GARAHO_OEM -> type == DeviceType.GARAHO_FLIP
            DeviceFeature.TOUCH_BAR -> type != DeviceType.GARAHO_FLIP
            DeviceFeature.TOUCH_GESTURES ->
                type == DeviceType.QWERTY_DPAD || type == DeviceType.QWERTY_NO_DPAD ||
                    ((type == DeviceType.KEYPAD_T9_SOFT || type == DeviceType.KEYPAD_T9_NO_SOFT) && caps.touchscreen)
            DeviceFeature.QWERTY_SHORTCUTS, DeviceFeature.TYPE_TO_SEARCH,
            DeviceFeature.HORIZONTAL_SCROLL, DeviceFeature.TOUCHPAD -> type.hasQwerty
            DeviceFeature.SINGLE_KEY_NAV -> type == DeviceType.QWERTY_NO_DPAD
            DeviceFeature.DEVICE_REMAP -> type != DeviceType.GARAHO_FLIP
            DeviceFeature.T9_STAR_HASH ->
                type == DeviceType.KEYPAD_T9_SOFT || type == DeviceType.KEYPAD_T9_NO_SOFT
            DeviceFeature.KEYBOARD_NAV, DeviceFeature.LONG_PRESS_ENTER -> type != DeviceType.GARAHO_FLIP
        }
    }

    /** Every feature visible for [type], in enum order. CUSTOM returns all of them. */
    fun visibleFeatures(type: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE): Set<DeviceFeature> =
        DeviceFeature.values().filterTo(LinkedHashSet()) { isFeatureVisible(type, it, caps) }

    /** Keys-step row visibility, derived from the single feature matrix. */
    fun visibility(type: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE): DeviceTypeVisibility =
        DeviceTypeVisibility(
            softkeyRows = isFeatureVisible(type, DeviceFeature.SOFTKEYS, caps),
            qwertyRows = isFeatureVisible(type, DeviceFeature.QWERTY_SHORTCUTS, caps),
            singleKeyNavRow = isFeatureVisible(type, DeviceFeature.SINGLE_KEY_NAV, caps),
            touchpadRow = isFeatureVisible(type, DeviceFeature.TOUCHPAD, caps),
            touchGestureRow = isFeatureVisible(type, DeviceFeature.TOUCH_GESTURES, caps),
            touchBarRow = isFeatureVisible(type, DeviceFeature.TOUCH_BAR, caps),
            legacyPresetRow = isFeatureVisible(type, DeviceFeature.LEGACY_PRESET, caps)
        )

    // ------------------------------------------------------------ auto-apply matrix

    /**
     * The complete auto-apply matrix, or null for CUSTOM (nothing is touched).
     *
     *  - `preset`: family preset; KEYPAD_T9_NO_SOFT picks TOUCH_T9 on a touchscreen, otherwise
     *    KEYPAD_T9; QWERTY_NO_DPAD picks QWERTY_TOUCHPAD only when a touchpad is present.
     *  - `singleKeyNav` / `navLayout`: always OFF / IJKL for non-CUSTOM (opt-in; QWERTY_DPAD hides
     *    the row entirely).
     *  - `longPressOkMenu`: OFF for GARAHO (legacy flow untouched), ON for every non-Garaho type.
     *  - `drawerTypeSearch` / `qwertyLongPress`: ON only for QWERTY families.
     *  - `touchpadEnabled`: ON for QWERTY_DPAD (includes touchpad) and for QWERTY_NO_DPAD only
     *    when a touchpad capability was detected.
     *  - `touchGestures`: ON for QWERTY families, and for T9 families only with a touchscreen.
     *  - `softkeyMode`: QUAD for the four-softkey flip phone; DUAL (two-slot / touch bar) for
     *    every other non-CUSTOM type.
     */
    fun autoConfig(
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.NONE
    ): DeviceTypeAutoConfig? = when (type) {
        DeviceType.CUSTOM -> null
        DeviceType.GARAHO_FLIP -> DeviceTypeAutoConfig(
            preset = DevicePreset.GARAHO_FLIP,
            singleKeyNav = false, navLayout = DeviceInputConfig.LAYOUT_IJKL, longPressOkMenu = false,
            drawerTypeSearch = false, qwertyLongPress = false, touchpadEnabled = false,
            touchGestures = false, softkeyMode = SoftkeyMode.QUAD
        )
        DeviceType.KEYPAD_T9_SOFT -> DeviceTypeAutoConfig(
            preset = DevicePreset.KEYPAD_T9,
            singleKeyNav = false, navLayout = DeviceInputConfig.LAYOUT_IJKL, longPressOkMenu = true,
            drawerTypeSearch = false, qwertyLongPress = false, touchpadEnabled = false,
            touchGestures = caps.touchscreen, softkeyMode = SoftkeyMode.DUAL
        )
        DeviceType.KEYPAD_T9_NO_SOFT -> DeviceTypeAutoConfig(
            preset = if (caps.touchscreen) DevicePreset.TOUCH_T9 else DevicePreset.KEYPAD_T9,
            singleKeyNav = false, navLayout = DeviceInputConfig.LAYOUT_IJKL, longPressOkMenu = true,
            drawerTypeSearch = false, qwertyLongPress = false, touchpadEnabled = false,
            touchGestures = caps.touchscreen, softkeyMode = SoftkeyMode.DUAL
        )
        DeviceType.QWERTY_DPAD -> DeviceTypeAutoConfig(
            preset = DevicePreset.QWERTY_DPAD,
            singleKeyNav = false, navLayout = DeviceInputConfig.LAYOUT_IJKL, longPressOkMenu = true,
            drawerTypeSearch = true, qwertyLongPress = true, touchpadEnabled = true,
            touchGestures = true, softkeyMode = SoftkeyMode.DUAL
        )
        DeviceType.QWERTY_NO_DPAD -> DeviceTypeAutoConfig(
            preset = if (caps.touchpad) DevicePreset.QWERTY_TOUCHPAD else DevicePreset.QWERTY_PLAIN,
            singleKeyNav = false, navLayout = DeviceInputConfig.LAYOUT_IJKL, longPressOkMenu = true,
            drawerTypeSearch = true, qwertyLongPress = true, touchpadEnabled = caps.touchpad,
            touchGestures = true, softkeyMode = SoftkeyMode.DUAL
        )
    }

    /**
     * Persists [type]. Non-CUSTOM types also write their [autoConfig] (necessary input paths on,
     * unnecessary ones off). [DeviceType.CUSTOM] writes ONLY `device.phoneCategory` and leaves
     * every existing setting untouched (SHOW_ALL).
     */
    fun apply(
        prefs: SharedPreferences,
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.fromPrefs(prefs)
    ): DeviceType {
        val e = prefs.edit().putString(KEY_CATEGORY, type.id)
        val cfg = autoConfig(type, caps)
        if (cfg != null) {
            e.putString(DeviceInputConfig.KEY_PRESET, cfg.preset.id)
            e.putBoolean(DeviceInputConfig.KEY_SINGLE_KEY_NAV, cfg.singleKeyNav)
            e.putString(DeviceInputConfig.KEY_NAV_LAYOUT, cfg.navLayout)
            e.putBoolean(DeviceInputConfig.KEY_LONG_OK_MENU, cfg.longPressOkMenu)
            e.putBoolean(DrawerTypeSearchPolicy.KEY_ENABLED, cfg.drawerTypeSearch)
            e.putBoolean(QwertyShortcutModel.KEY_ENABLED, cfg.qwertyLongPress)
            e.putBoolean(TouchpadDpadSettings.KEY_ENABLED, cfg.touchpadEnabled)
            e.putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, cfg.touchGestures)
            e.putInt(SoftkeyConfig.KEY_MODE, cfg.softkeyMode.id)
        }
        e.apply()
        return type
    }

    // ------------------------------------------------------------ Settings wiring API

    /**
     * Existing SettingsModel row ids (`SettingsModel.kt`) whose visibility depends on the device
     * type. A row belongs to one or more [DeviceFeature]s and stays visible when ANY of them is
     * visible. Rows not listed here are always visible.
     *
     * Root can filter Settings rows with [isSettingsRowVisible] and hide a section header with
     * [isSettingsSectionVisible] when all its rows disappeared.
     *
     * Notes:
     *  - `softkey_mode` belongs to SOFTKEYS ∪ TOUCH_BAR: GARAHO keeps its four-softkey layout
     *    row while the rest of the touch-bar styling is hidden.
     *  - `oem_profile` is the Garaho OEM profile row → GARAHO (+CUSTOM) only.
     *  - `device_preset` is the raw 6-preset picker → CUSTOM only (the new `device_type` row
     *    replaces it; for hardware types the preset is applied automatically).
     */
    val SETTINGS_ROW_FEATURES: Map<String, Set<DeviceFeature>> = linkedMapOf(
        // Phone type picker (to be added to Settings keys page; always visible).
        "device_type" to setOf(DeviceFeature.DEVICE_TYPE),
        // Raw preset picker — CUSTOM only.
        "device_preset" to setOf(DeviceFeature.LEGACY_PRESET),
        // Physical softkey learning + tester.
        "key_learn_guided" to setOf(DeviceFeature.KEY_LEARNING),
        "key_learn_lt" to setOf(DeviceFeature.KEY_LEARNING),
        "key_learn_rt" to setOf(DeviceFeature.KEY_LEARNING),
        "key_learn_l" to setOf(DeviceFeature.KEY_LEARNING),
        "key_learn_r" to setOf(DeviceFeature.KEY_LEARNING),
        "key_learn_clear" to setOf(DeviceFeature.KEY_LEARNING),
        "key_tester" to setOf(DeviceFeature.KEY_TESTER),
        // On-screen bottom / touch bar (softkey_mode and Home auto-hide switches are shared with SOFTKEYS for GARAHO).
        "softkey_mode" to setOf(DeviceFeature.TOUCH_BAR, DeviceFeature.SOFTKEYS),
        "softkey_bar_engine" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_oem_status" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_auto_hide_nav" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_style" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_height" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_bg_opacity" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_font_size" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_bg_color" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_bold_center" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_divider" to setOf(DeviceFeature.TOUCH_BAR),
        "softkey_hide_def" to setOf(DeviceFeature.TOUCH_BAR, DeviceFeature.SOFTKEYS),
        "softkey_auto_hide_idle" to setOf(DeviceFeature.TOUCH_BAR, DeviceFeature.SOFTKEYS),
        // Garaho / KYOCERA OEM profile.
        "oem_profile" to setOf(DeviceFeature.GARAHO_OEM),
        // Non-Garaho remap rows.
        "device_remap_soft_left" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_soft_right" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_confirm" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_up" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_down" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_left" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_remap_right" to setOf(DeviceFeature.DEVICE_REMAP),
        "device_reset" to setOf(DeviceFeature.DEVICE_REMAP),
        // Keyboard navigation paths.
        "device_long_ok_menu" to setOf(DeviceFeature.LONG_PRESS_ENTER),
        "device_single_key_nav" to setOf(DeviceFeature.SINGLE_KEY_NAV),
        "device_nav_layout" to setOf(DeviceFeature.SINGLE_KEY_NAV),
        // Horizontal infinite scroll (Home + Drawer).
        "home_scroll_direction" to setOf(DeviceFeature.HORIZONTAL_SCROLL),
        "drawer_scroll_direction" to setOf(DeviceFeature.HORIZONTAL_SCROLL),
        // Full keyboard & touchpad: touchpad → D-pad, QWERTY long-press management, direct
        // type-to-search. Visible for the QWERTY families and CUSTOM; hidden for GARAHO / T9.
        "touchpad_enabled" to setOf(DeviceFeature.TOUCHPAD),
        "touchpad_scope" to setOf(DeviceFeature.TOUCHPAD),
        "touchpad_sensitivity" to setOf(DeviceFeature.TOUCHPAD),
        "touchpad_invert_vertical" to setOf(DeviceFeature.TOUCHPAD),
        "touchpad_invert_horizontal" to setOf(DeviceFeature.TOUCHPAD),
        "qwerty_shortcuts" to setOf(DeviceFeature.QWERTY_SHORTCUTS),
        "drawer_type_search" to setOf(DeviceFeature.TYPE_TO_SEARCH)
    )

    /**
     * Type-sensitive Settings sections → their row ids (in SettingsModel order). A section
     * becomes hidden when every row in it is hidden for the current type.
     *
     * Only sections whose availability changes with the device type are listed; sections not in
     * this map are always shown. `device_type` is included in `sec_keys_device` so that section
     * stays reachable for every type once the picker row is added.
     */
    val SETTINGS_SECTIONS: Map<String, List<String>> = linkedMapOf(
        "sec_keys_softkey" to listOf(
            "softkey_bar_engine", "softkey_oem_status", "softkey_auto_hide_nav", "softkey_mode",
            "softkey_style", "softkey_height", "softkey_bg_opacity", "softkey_font_size",
            "softkey_bg_color", "softkey_bold_center", "softkey_divider", "softkey_hide_def",
            "softkey_auto_hide_idle"
        ),
        "sec_keys_mapping" to listOf(
            "oem_profile", "sb_swap", "key_default_left", "key_default_right",
            "call_key_action", "hangup_top_mode"
        ),
        "sec_keys_device" to listOf(
            "device_type", "device_preset",
            "device_remap_soft_left", "device_remap_soft_right", "device_remap_confirm",
            "device_remap_up", "device_remap_down", "device_remap_left", "device_remap_right",
            "device_long_ok_menu", "device_single_key_nav", "device_nav_layout", "device_reset"
        ),
        "sec_keys_learn" to listOf(
            "key_learn_guided", "key_learn_lt", "key_learn_rt", "key_learn_l", "key_learn_r",
            "key_learn_clear", "key_tester", "key_export", "key_import", "key_reset"
        ),
        // Full keyboard & touchpad section: hidden as a whole for GARAHO / 9-key families,
        // shown for QWERTY families and CUSTOM (all seven rows share the same visibility).
        "sec_keys_touchpad" to listOf(
            "touchpad_enabled", "touchpad_scope", "touchpad_sensitivity",
            "touchpad_invert_vertical", "touchpad_invert_horizontal",
            "qwerty_shortcuts", "drawer_type_search"
        )
    )

    /** True when the Settings row with [rowId] should be shown for [type]. Unknown ids → true. */
    fun isSettingsRowVisible(
        rowId: String,
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.NONE
    ): Boolean {
        val features = SETTINGS_ROW_FEATURES[rowId] ?: return true
        val visible = visibleFeatures(type, caps)
        return features.any { it in visible }
    }

    /** True when a Settings section header has at least one visible row; unknown sections → true. */
    fun isSettingsSectionVisible(
        sectionId: String,
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.NONE
    ): Boolean {
        val rows = SETTINGS_SECTIONS[sectionId] ?: return true
        return rows.any { isSettingsRowVisible(it, type, caps) }
    }

    /** All type-sensitive Settings row ids hidden for [type] (convenience for tests/debug). */
    fun hiddenSettingsRowIds(
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.NONE
    ): Set<String> = SETTINGS_ROW_FEATURES.keys
        .filterTo(LinkedHashSet()) { !isSettingsRowVisible(it, type, caps) }

    /** Feature for a Settings row, or null for always-visible rows. */
    fun settingsFeaturesFor(rowId: String): Set<DeviceFeature> =
        SETTINGS_ROW_FEATURES[rowId] ?: emptySet()
}
