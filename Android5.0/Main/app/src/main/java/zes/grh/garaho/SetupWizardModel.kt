package zes.grh.garaho

import zes.grh.core.input.DevicePreset
import zes.grh.core.input.DeviceType

/**
 * Quiet MD2 setup-wizard design tokens.
 *
 * These are the only numbers the wizard's view layer may use for type and rhythm. Keeping them
 * in a pure-Kotlin object makes the "quiet flagship" brief testable without an Android runtime:
 *
 *  - 2dp progress hairline, filled with the live UiAccent
 *  - 24sp / 600 hero title, -0.02em tracking, 1.22 line height, neutral #141619 / #F1F3F5
 *  - 13.5sp muted lead copy, 1.4 line height, 8dp under the hero
 *  - 15sp borderless rows, 12.5sp secondary lines, 13sp right values, 12sp section labels
 *  - 48dp minimum row, 16dp keyline, 8dp-inset 10dp-radius tonal focus + 2.5dp accent bar
 *  - one 42dp / 8dp-radius accent CTA at the bottom, muted text actions beside it
 *
 * No counters, no numbered circles, no row hairlines and no cards: the surface stays the page.
 */
object SetupWizardDesign {
    const val HERO_SP = 24f
    const val LEAD_SP = 13.5f
    const val ROW_SP = 15f
    const val DETAIL_SP = 12.5f
    const val VALUE_SP = 13f
    const val SECTION_SP = 12f
    const val ACTION_SP = 14f
    const val DEMO_SP = 20f

    const val HERO_TRACKING = -0.02f
    const val SECTION_TRACKING = 0.02f
    const val HERO_LINE_MULT = 1.22f
    const val LEAD_LINE_MULT = 1.4f
    const val ROW_LINE_MULT = 1.26f
    const val DETAIL_LINE_MULT = 1.32f

    const val PROGRESS_HEIGHT_DP = 2
    const val KEYLINE_DP = 16
    const val FOCUS_INSET_DP = 8
    const val FOCUS_RADIUS_DP = 10f
    const val INDICATOR_WIDTH_DP = 2.5f
    const val INDICATOR_HEIGHT_DP = 22
    const val ROW_MIN_HEIGHT_DP = 48
    const val CTA_HEIGHT_DP = 42
    const val CTA_RADIUS_DP = 8f
    const val HEADER_TOP_DP = 24

    /** Page title neutral ink, independent of the user's accent colour. */
    const val HERO_INK_LIGHT = 0xFF141619.toInt()
    const val HERO_INK_DARK = 0xFFF1F3F5.toInt()

    fun heroInk(darkSurface: Boolean): Int = if (darkSurface) HERO_INK_DARK else HERO_INK_LIGHT

    /** 8% accent ink wash: 28 alpha on a light surface, 36 on a dark one (same as Settings rows). */
    fun focusFillAlpha(darkSurface: Boolean): Int = if (darkSurface) 36 else 28
}

/**
 * The nine wizard stages: the one-off start-mode screen plus the eight guided steps that were
 * already part of the original first-run flow. String keys are resource names resolved through
 * the activity, so the pure model never touches Android resources.
 */
enum class WizardPhase(
    val titleKey: String,
    val leadKey: String,
    val ctaKey: String
) {
    MODE("wiz2_title_mode", "wiz2_lead_mode", "wiz2_continue"),
    LANGUAGE("z_language", "wiz2_lead_language", "gui_s_428"),
    KEYS("wiz2_title_keys", "wiz2_lead_keys", "gui_s_428"),
    HOME_GRID("wiz2_title_home", "wiz2_lead_home", "gui_s_428"),
    TILE_STYLE("wiz2_title_tiles", "wiz2_lead_tiles", "gui_s_428"),
    LAUNCHER("wiz2_title_launcher", "gui_s_436", "gui_s_428"),
    PERMISSIONS("wiz2_title_permissions", "gui_s_412", "gui_s_428"),
    DEMO("wiz2_title_demo", "wiz2_lead_demo", "gui_s_428"),
    READY("wiz2_title_ready", "wiz2_lead_ready", "wiz2_start");

    val isStep: Boolean get() = this != MODE
    val isLastStep: Boolean get() = this == READY

    /** On-screen Back action: hidden on the start-mode screen, present for every step. */
    val showsBack: Boolean get() = this != MODE

    /** Quiet Skip action: available everywhere except the final "Start" screen. */
    val showsSkip: Boolean get() = this != READY

    companion object {
        /** Ordered guided steps (the original 8-step flow, counter-free). */
        val STEPS: List<WizardPhase> = listOf(
            LANGUAGE, KEYS, HOME_GRID, TILE_STYLE, LAUNCHER, PERMISSIONS, DEMO, READY
        )

        /** 1 start-mode stage + 8 guided steps; stage indexes are 0..8. */
        const val STAGE_COUNT = 9

        fun forStep(index: Int): WizardPhase = STEPS.getOrElse(index) { READY }
    }
}

/** Initial three-path entry: clean defaults, full custom Pro, or restore from backup. */
enum class WizardMode(val labelKey: String, val detailKey: String) {
    SIMPLE("wiz_mode_simple", "wiz_mode_simple_detail"),
    PRO("wiz_mode_pro", "wiz_mode_pro_detail"),
    RESTORE("wiz_mode_restore", "wiz_mode_restore_detail");

    val outcome: WizardModeOutcome
        get() = when (this) {
            SIMPLE -> WizardModeOutcome.APPLY_DEFAULTS_AND_FINISH
            PRO -> WizardModeOutcome.START_PRO
            RESTORE -> WizardModeOutcome.FINISH_AND_RESTORE
        }

    companion object {
        /** 1-based digit rows map to this order; out-of-range clamps to the safe default. */
        fun at(index: Int): WizardMode = values().getOrElse(index) { SIMPLE }
    }
}

enum class WizardModeOutcome { APPLY_DEFAULTS_AND_FINISH, START_PRO, FINISH_AND_RESTORE }

/**
 * Pure navigation / progress state for the setup wizard.
 *
 * The UI owns view creation; this model owns only the things that must never break under
 * D-pad, softkey, digits or touch: stage order, progress, selection wrapping, the Simple / Pro /
 * Restore branches, Back semantics and the interactive keypad-demo echo order.
 */
class WizardFlowModel {
    var modeStep: Boolean = true
        private set
    var step: Int = 0
        private set
    var selIdx: Int = 0
        private set

    private val demo = linkedSetOf<String>()

    val phase: WizardPhase
        get() = if (modeStep) WizardPhase.MODE else WizardPhase.forStep(step)

    /** 0 = start-mode screen, 1..8 = LANGUAGE..READY. Drives the 2dp progress hairline. */
    val stageIndex: Int
        get() = if (modeStep) 0 else step + 1

    val progress: Float
        get() = WizardFlowPolicy.progress(stageIndex)

    val demoTouches: List<String>
        get() = demo.toList()

    fun focusRow(index: Int, count: Int) {
        if (count > 0) selIdx = index.coerceIn(0, count - 1)
    }

    /** Up/Down wrap through the current list; an empty list is a safe no-op. */
    fun moveSelection(delta: Int, count: Int) {
        if (count > 0) selIdx = WizardFlowPolicy.wrap(selIdx + delta, count)
    }

    /** 1..9 jump to that row (and activate it). Returns the row index or -1. */
    fun jumpToDigit(digit: Int, count: Int): Int {
        val idx = WizardFlowPolicy.digitIndex(digit, count)
        if (idx >= 0) selIdx = idx
        return idx
    }

    /** Keep the selection legal after a row list is rebuilt. */
    fun clampSelection(count: Int) {
        selIdx = selIdx.coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    /** "Custom Pro" unlocks expert tuning and enters the first guided step. */
    fun startPro() {
        modeStep = false
        step = 0
        selIdx = 0
    }

    /**
     * Advances one guided step. Returns true when the flow was already on READY, i.e. the
     * caller should finish the wizard.
     */
    fun next(): Boolean {
        if (modeStep) return false
        if (step >= WizardPhase.STEPS.lastIndex) return true
        step++
        selIdx = 0
        return false
    }

    /**
     * Back from a step returns to the previous step; Back from the first guided step returns to
     * the start-mode screen with "Custom Pro" focused; Back on the start-mode screen leaves the
     * wizard (returns true, which the original wizard also treated as finish).
     */
    fun back(): Boolean {
        if (modeStep) return true
        if (step == 0) {
            modeStep = true
            selIdx = WizardFlowPolicy.MODE_SELECTION
            return false
        }
        step--
        selIdx = 0
        return false
    }

    /** Pressing a start-mode row. Only Pro changes state; Simple/Restore finish via [WizardMode]. */
    fun chooseMode(mode: WizardMode) {
        if (mode.outcome == WizardModeOutcome.START_PRO) startPro()
    }

    // ---- Interactive keypad demo (step 6) ----
    fun recordDemo(token: String) {
        if (token.isNotBlank()) demo.add(token)
    }

    fun clearDemo() {
        demo.clear()
    }

    /** D-pad arrows recorded in the demo, in first-press order (↑ ↓ ← →), then OK. */
    val demoEcho: String
        get() = demo.joinToString(" ")
}

/** Pure policy helpers for the wizard: wrapping, digit jumps, progress and copy inventory. */
object WizardFlowPolicy {
    /** "Custom Pro" row on the start-mode screen, restored by Back from step 1. */
    const val MODE_SELECTION = 1

    fun wrap(index: Int, count: Int): Int =
        if (count <= 0) 0 else ((index % count) + count) % count

    fun digitIndex(digit: Int, count: Int): Int =
        if (digit in 1..9 && digit - 1 < count) digit - 1 else -1

    /** Stage 0 (mode) starts the hairline at 1/9; READY is a full bar. */
    fun progress(stageIndex: Int): Float {
        val stage = stageIndex.coerceIn(0, WizardPhase.STAGE_COUNT - 1)
        return (stage + 1).toFloat() / WizardPhase.STAGE_COUNT
    }

    /** All six device presets, in picker order. The first one is the calibrated GARAHO flip default. */
    fun devicePresets(): List<DevicePreset> = DevicePreset.values().toList()

    val defaultDevicePreset: DevicePreset get() = DevicePreset.DEFAULT

    /**
     * The six conditional device types offered by the keys step, in picker order: the five
     * hardware families followed by the pure-custom escape hatch.
     */
    fun deviceTypes(): List<DeviceType> = DeviceType.values().toList()

    val defaultDeviceType: DeviceType get() = DeviceType.DEFAULT
}

/**
 * Every string key introduced by the quiet-wizard redesign (all 14 locales, `garaho_setup_wizard.xml`).
 * Existing `wiz_mode_*`, `gui_s_*`, `klw_*`, `softkey_*`, `device_input_*` and `z_language` keys are
 * reused unchanged; only the new hero/lead/action copy lives here.
 */
object SetupWizardCopy {
    const val FILE = "garaho_setup_wizard.xml"

    val NEW_KEYS: Set<String> = linkedSetOf(
        "wiz2_title_mode", "wiz2_lead_mode",
        "wiz2_title_keys", "wiz2_lead_keys",
        "wiz2_title_home", "wiz2_lead_home",
        "wiz2_title_tiles", "wiz2_lead_tiles",
        "wiz2_title_launcher", "wiz2_title_permissions",
        "wiz2_title_demo", "wiz2_lead_demo",
        "wiz2_title_ready", "wiz2_lead_ready",
        "wiz2_lead_language",
        "wiz2_back", "wiz2_continue", "wiz2_start",
        "wiz2_section_device", "wiz2_section_keys", "wiz2_section_profile",
        "wiz2_softkey_layout", "wiz2_key_learning", "wiz2_key_learning_detail",
        "wiz2_continue_home",
        "wiz2_language_keep", "wiz2_language_change",
        "wiz2_demo_pressed", "wiz2_demo_waiting", "wiz2_demo_try_ok"
    )

    /** Locale directories that must all carry the new copy (the 14 shipped locales). */
    val LOCALES: List<String> = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr",
        "values-ru", "values-vi", "values-mn", "values-ug"
    )
}
