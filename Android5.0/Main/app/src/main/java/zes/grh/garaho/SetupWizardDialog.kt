package zes.grh.garaho

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.Languages
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.HomeLayoutPreset
import zes.grh.core.grid.TileLayerPreset
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DevicePreset
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.input.DrawerTypeSearchPolicy
import zes.grh.core.input.QwertyShortcutStore
import zes.grh.core.input.TouchpadDpadSettings
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeyLearningDialog
import zes.grh.core.keypad.KeyTesterDialog
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemProfile
import zes.grh.core.keypad.OemSoftkeyBackend
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.core.theme.UiAccent
import kotlin.math.roundToInt

/**
 * Quiet, flagship-grade MD2 first-run setup wizard (320dp / KYF42 first).
 *
 * The page is a single flat surface in the shared App-UI polarity:
 *  - a full-bleed 2dp progress hairline filled by the live [UiAccent] accent;
 *  - a 24sp / 600 neutral hero title (#141619 light, #F1F3F5 dark) and a 13.5sp muted lead;
 *  - borderless, 48dp-minimum choice rows (15sp label + 12.5sp detail) with a quiet inset
 *    tonal focus wash (10dp radius, 8dp inset) and a 2.5dp accent indicator;
 *  - a restrained bottom action strip: neutral Back / Skip text buttons and ONE accent CTA.
 *
 * No counters, numbered circles, divider lines or cards are used. All 8 original guided steps
 * are preserved: language, device/OEM keys & softkeys, grid + home layout, tile transparency,
 * default home, permissions, interactive keypad demo and finish; the initial Simple / Pro /
 * Restore branch is unchanged. The six [DevicePreset]s are offered as an optional quick picker
 * inside the device step, while the original OEM profile / layout / guided learning / key
 * tester rows stay reachable through D-pad, hardware softkeys, touch and digit shortcuts.
 *
 * Physical keys: D-pad Up/Down (with hold-repeat) move focus, OK / Enter activates the focused
 * row, 1..9 jump to a row, Back goes back (mode screen → finish), left softkey is Back, lower
 * left is Skip, right softkeys run the primary action. Touch taps rows and the bottom actions.
 * The in-page action strip replaces the old custom SoftkeyBarView; OEM-native labels are still
 * pushed through [KeypadDialog.syncSoftkeys], so KYF42's physical softkeys keep matching labels.
 */
internal class SetupWizardDialog(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val keyConfig: KeyConfig,
    private val softkeyConfig: SoftkeyConfig,
    private val focusConfig: FocusAndLayerConfig,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val onOpenLanguagePicker: () -> Unit,
    private val onApplyGrid: (Int, Int) -> Unit,
    private val onApplyHomePreset: (HomeLayoutPreset) -> Unit,
    private val onOpenPermissions: () -> Unit,
    private val onOpenBackupImport: () -> Unit,
    private val onFinished: () -> Unit,
    private val onClosed: () -> Unit = {}
) {
    companion object {
        const val PREF_DONE = "garaho.wizard.completed"
        /** Transient: remembers that the Language step was open across the locale-recreate. */
        const val PREF_RESUME = "garaho.wizard.resume"

        fun shouldRunOnFirstStart(prefs: SharedPreferences): Boolean = !prefs.getBoolean(PREF_DONE, false)
    }

    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()

    private val model = WizardFlowModel()

    private val darkSurface = DialogFocus.isDarkSurface(surfaceColor)
    private val followHome: Boolean = InternalBackdropPolicy.isFollowHome(prefs)
    /**
     * Opaque token surface in Solid mode; transparent under Follow-Home so the window backdrop
     * shows through. The Window keeps `surfaceColor` as its first-frame fallback (contrast-safe
     * against the chosen ink) so there is no white-on-white flash before the backdrop resolves.
     */
    private val pageBackground: Int = if (followHome) Color.TRANSPARENT else surfaceColor
    /** The 2% accent: the same dual-polarity UiAccent the rest of the MD2 App UI uses. */
    private val accent: Int = runCatching { UiAccent.forSurface(prefs, surfaceColor) }.getOrDefault(accentColor)
    private val accentText = DialogFocus.ensureContrast(accent, surfaceColor, 4.5)
    private val heroColor = DialogFocus.ensureContrast(SetupWizardDesign.heroInk(darkSurface), surfaceColor, 4.5)
    private val secondaryInk = DialogFocus.ensureContrast(ColorUtils.setAlphaComponent(inkColor, 190), surfaceColor, 4.5)
    private val strongerInk = DialogFocus.ensureContrast(ColorUtils.setAlphaComponent(inkColor, 225), surfaceColor, 4.5)
    private val focusFill = ColorUtils.setAlphaComponent(accent, SetupWizardDesign.focusFillAlpha(darkSurface))
    private val focusRadiusPx = SetupWizardDesign.FOCUS_RADIUS_DP * d
    private val indicatorWidthPx = maxOf(1, (SetupWizardDesign.INDICATOR_WIDTH_DP * d).roundToInt())

    private class RowSpec(
        val title: String,
        val detail: String = "",
        val value: String = "",
        val section: String? = null,
        val topGapDp: Int = 0,
        val activate: () -> Unit
    )

    private class RowViews(
        val row: LinearLayout,
        val indicator: View,
        val title: TextView,
        val detail: TextView?,
        val value: TextView?
    )

    private lateinit var titleTv: TextView
    private lateinit var leadTv: TextView
    private lateinit var demoBox: LinearLayout
    private lateinit var demoEcho: TextView
    private lateinit var progressView: WizardProgressView
    private lateinit var scroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var backBtn: TextView
    private lateinit var skipBtn: TextView
    private lateinit var ctaBtn: TextView
    private lateinit var actionBar: LinearLayout

    private val rowViews = ArrayList<RowViews>()
    private val rowActions = ArrayList<() -> Unit>()

    private val dialog: KeypadDialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.repeatableKeys = setOf(
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT
        )
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                val demo = model.phase == WizardPhase.DEMO
                return when (key) {
                    GarahoKey.DPAD_UP -> {
                        if (demo) recordDemo("↑")
                        move(-1)
                        true
                    }
                    GarahoKey.DPAD_DOWN -> {
                        if (demo) recordDemo("↓")
                        move(1)
                        true
                    }
                    GarahoKey.DPAD_LEFT -> {
                        if (demo) { recordDemo("←"); true } else false
                    }
                    GarahoKey.DPAD_RIGHT -> {
                        if (demo) { recordDemo("→"); true } else false
                    }
                    else -> false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (key.isDigit) {
                    val idx = model.jumpToDigit(key.digitValue, rowViews.size)
                    if (idx >= 0) {
                        updateHighlight()
                        activateRow(idx)
                        return true
                    }
                }
                return when (key) {
                    GarahoKey.OK -> { activateRow(model.selIdx); true }
                    GarahoKey.BACK -> { goBack(); true }
                    GarahoKey.SOFT_LEFT_TOP -> {
                        // Preserve the original Language-step shortcut: left-top opens the
                        // live key tester there; every other step maps left-top to Back.
                        if (model.phase == WizardPhase.LANGUAGE) openKeyTester() else goBack()
                        true
                    }
                    GarahoKey.SOFT_LEFT_BOTTOM -> {
                        if (model.phase.showsSkip) { skipSetup(); true } else false
                    }
                    GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> { primaryAction(); true }
                    else -> false
                }
            }
        }
    }

    // ---- Copy helpers (new wizard copy uses the 14-locale garaho_setup_wizard.xml) ----

    private fun str(key: String): String {
        val id = activity.resources.getIdentifier(key, "string", activity.packageName)
        return if (id != 0) activity.getString(id) else key
    }

    private fun currentLanguageLabel(): String {
        val tag = Languages.canonicalTag(prefs.getString("lang", "").orEmpty())
        Languages.appChoices.firstOrNull { it.tag == tag }
            ?.let { return zes.grh.core.Localization.languageChoiceLabel(activity, it) }
        @Suppress("DEPRECATION")
        val locale = if (Build.VERSION.SDK_INT >= 24) activity.resources.configuration.locales[0]
        else activity.resources.configuration.locale
        val name = locale.getDisplayLanguage(locale).takeIf { it.isNotBlank() } ?: "English"
        return name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    private fun softkeyModeLabel(): String = activity.getString(
        when (softkeyConfig.mode) {
            SoftkeyMode.QUAD -> R.string.klw_mode_quad
            SoftkeyMode.DUAL -> R.string.klw_mode_dual
            SoftkeyMode.HIDDEN -> R.string.klw_mode_hidden
        }
    )

    private fun profileLabel(profile: OemProfile): String = when (profile) {
        OemProfile.KYOCERA -> "KYOCERA (GRATINA / KYF42)"
        OemProfile.SHARP -> "SHARP (AQUOS Keitai)"
        OemProfile.FUJITSU -> "FUJITSU / FCNT (Arrows Keitai)"
        OemProfile.GENERIC -> "GENERIC Android Keypad"
    }

    private fun profileDetail(profile: OemProfile): String = activity.getString(
        when (profile) {
            OemProfile.KYOCERA -> R.string.gui_s_435
            OemProfile.SHARP -> R.string.gui_s_418
            OemProfile.FUJITSU -> R.string.klw_fujitsu_detail
            OemProfile.GENERIC -> R.string.gui_s_422
        }
    )

    // ---- Navigation ----

    private fun move(delta: Int) {
        if (rowViews.isEmpty()) return
        model.moveSelection(delta, rowViews.size)
        updateHighlight()
    }

    private fun activateRow(index: Int) {
        rowActions.getOrNull(index)?.invoke()
    }

    private fun onRowTapped(index: Int) {
        if (index !in rowViews.indices) return
        if (model.selIdx != index) {
            model.focusRow(index, rowViews.size)
            updateHighlight()
        }
        activateRow(index)
    }

    /** Bottom CTA: confirm the focused choice on choice steps, otherwise advance / start. */
    private fun primaryAction() {
        dialog.keyController.barrier()
        if (model.modeStep) {
            activateRow(model.selIdx)
            return
        }
        when (model.phase) {
            WizardPhase.HOME_GRID, WizardPhase.TILE_STYLE -> activateRow(model.selIdx)
            WizardPhase.READY -> finishWizard()
            else -> nextStep()
        }
    }

    private fun nextStep() {
        dialog.keyController.barrier()
        if (model.next()) finishWizard() else rebuildStep()
    }

    private fun goBack() {
        dialog.keyController.barrier()
        if (model.back()) finishWizard() else rebuildStep()
    }

    private fun skipSetup() {
        dialog.keyController.barrier()
        finishWizard()
    }

    private fun applySimpleDefaults() {
        // DEFAULT_SIMPLE: apply clean out-of-the-box Garaho defaults immediately and hide
        // expert micro-tuning; no destructive one-click macro, fully reversible later.
        SettingsModel.setAdvancedCustomizationEnabled(prefs, false)
        // Keep KYF42 / OEM keypad compatibility even though Simple skips the key-profile step:
        // auto-select the neutral OEM profile detected from the device (KYOCERA on KYF42, etc.).
        val detectedProfile = OemProfile.detect()
        keyConfig.profile = detectedProfile
        keyConfig.save()
        if (detectedProfile != OemProfile.GENERIC) {
            softkeyConfig.mode = SoftkeyMode.QUAD
            softkeyConfig.save()
        }
        onApplyGrid(3, 4)
        onApplyHomePreset(HomeLayoutPreset.CLOCK_FIRST)
        finishWizard()
    }

    private fun activateMode(mode: WizardMode) {
        when (mode.outcome) {
            WizardModeOutcome.APPLY_DEFAULTS_AND_FINISH -> applySimpleDefaults()
            WizardModeOutcome.START_PRO -> {
                SettingsModel.setAdvancedCustomizationEnabled(prefs, true)
                dialog.keyController.barrier()
                model.startPro()
                rebuildStep()
            }
            WizardModeOutcome.FINISH_AND_RESTORE -> {
                finishWizard()
                onOpenBackupImport()
            }
        }
    }

    private fun finishWizard() {
        prefs.edit().putBoolean(PREF_DONE, true).remove(PREF_RESUME).apply()
        dialog.dismiss()
        onFinished()
    }

    // ---- Keys-step actions (all original capabilities preserved) ----

    private fun onOffLabel(on: Boolean): String =
        activity.getString(if (on) R.string.qwerty_value_on else R.string.qwerty_value_off)

    private fun navLayoutLabel(): String = activity.getString(
        if (DeviceInputConfig(prefs).navLayout == DeviceInputConfig.LAYOUT_WASD) {
            R.string.device_input_layout_wasd
        } else {
            R.string.device_input_layout_ijkl
        }
    )

    /**
     * 手机类型 / device-type picker: the conditional classification driving keys-step rows.
     * A hardware type auto-applies its necessary settings; CUSTOM only stores the category and
     * leaves every existing setting untouched.
     */
    private fun openDeviceTypePicker() {
        dialog.keyController.barrier()
        val types = DeviceType.values().toList()
        val current = DeviceTypePolicy.read(prefs)
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.device_type_title),
            options = types.map { str(it.labelKey) },
            initialIndex = types.indexOf(current).coerceAtLeast(0),
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = {
                dialog.keyController.barrier()
                dialog.applyChrome()
                rebuildStep()
            },
            onSelect = { index ->
                val chosen = types.getOrElse(index) { DeviceType.DEFAULT }
                // Runtime touchscreen/touchpad capabilities decide the preset (TOUCH_T9,
                // QWERTY_TOUCHPAD vs QWERTY_PLAIN) and whether touch paths switch on.
                DeviceTypePolicy.apply(prefs, chosen, DeviceCapabilities.detect(activity))
                // The wizard's SoftkeyConfig caches `mode`; re-read the auto-applied pref so
                // the layout row and chrome never show a stale value after a type change.
                softkeyConfig.mode = SoftkeyMode.fromId(
                    prefs.getInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.QUAD.id)
                )
                dialog.keyController.barrier()
                dialog.applyChrome()
                rebuildStep()
            }
        ).show()
    }

    private fun toggleDrawerTypeSearch() {
        DrawerTypeSearchPolicy.setEnabled(prefs, !DrawerTypeSearchPolicy.isEnabled(prefs))
        rebuildStep()
    }

    private fun toggleQwertyShortcuts() {
        val store = QwertyShortcutStore(prefs)
        store.enabled = !store.enabled
        rebuildStep()
    }

    private fun toggleSingleKeyNav() {
        val deviceInput = DeviceInputConfig(prefs)
        deviceInput.singleKeyNav = !deviceInput.singleKeyNav
        rebuildStep()
    }

    private fun cycleNavLayout() {
        val deviceInput = DeviceInputConfig(prefs)
        deviceInput.navLayout = if (deviceInput.navLayout == DeviceInputConfig.LAYOUT_WASD) {
            DeviceInputConfig.LAYOUT_IJKL
        } else {
            DeviceInputConfig.LAYOUT_WASD
        }
        rebuildStep()
    }

    private fun toggleTouchpad() {
        TouchpadDpadSettings.setEnabled(prefs, !TouchpadDpadSettings.isEnabled(prefs))
        rebuildStep()
    }

    private fun toggleTouchGestures() {
        prefs.edit()
            .putBoolean(HomeGesturePolicy.KEY_TOUCH_GESTURES, !HomeGesturePolicy.touchGesturesEnabled(prefs))
            .apply()
        rebuildStep()
    }

    private fun openDevicePresetPicker() {
        dialog.keyController.barrier()
        val presets = WizardFlowPolicy.devicePresets()
        val current = DeviceInputConfig(prefs).preset
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.device_input_preset),
            options = presets.map { str(it.labelRes) },
            initialIndex = presets.indexOf(current).coerceAtLeast(0),
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = {
                dialog.keyController.barrier()
                dialog.applyChrome()
                rebuildStep()
            },
            onSelect = { index ->
                DeviceInputConfig(prefs).preset =
                    presets.getOrElse(index) { WizardFlowPolicy.defaultDevicePreset }
                dialog.keyController.barrier()
                dialog.applyChrome()
                // Dialog.dismiss() runs its listener synchronously on the main thread, so the
                // picker's onDismiss may already have rebuilt with the old value: rebuild again.
                rebuildStep()
            }
        ).show()
    }

    private fun toggleSoftkeyLayout() {
        softkeyConfig.mode = if (softkeyConfig.mode == SoftkeyMode.QUAD) SoftkeyMode.DUAL else SoftkeyMode.QUAD
        softkeyConfig.save()
        dialog.applyChrome()
        rebuildStep()
    }

    private fun toggleSoftkeyEngine() {
        val backend = OemSoftkeyBridge.detectedBackend(activity, dialog.window)
        if (softkeyConfig.engine == SoftkeyBarEngine.APP_CUSTOM) {
            if (backend != OemSoftkeyBackend.NONE) {
                softkeyConfig.engine = SoftkeyBarEngine.OEM_NATIVE
                softkeyConfig.save()
            } else {
                Toast.makeText(activity, activity.getString(R.string.softkey_oem_unsupported), Toast.LENGTH_SHORT).show()
            }
        } else {
            softkeyConfig.engine = SoftkeyBarEngine.APP_CUSTOM
            softkeyConfig.save()
        }
        dialog.applyChrome()
        rebuildStep()
    }

    private fun chooseProfile(profile: OemProfile) {
        keyConfig.profile = profile
        keyConfig.save()
        softkeyConfig.mode = if (profile == OemProfile.KYOCERA) SoftkeyMode.QUAD else SoftkeyMode.DUAL
        softkeyConfig.save()
        dialog.keyController.barrier()
        dialog.applyChrome()
        rebuildStep()
    }

    /** Opens the unified five-key learning flow and returns to the continue row on close. */
    private fun openGuidedKeyLearning() {
        dialog.keyController.barrier()
        KeyLearningDialog(
            activity = activity,
            keyConfig = keyConfig,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            startKey = null,
            onFinished = {
                dialog.keyController.barrier()
                dialog.applyChrome()
                rebuildStep()
                if (model.phase == WizardPhase.KEYS && rowViews.isNotEmpty()) {
                    model.focusRow(rowViews.lastIndex, rowViews.size)
                    updateHighlight()
                }
            }
        ).show()
    }

    private fun openKeyTester() {
        dialog.keyController.barrier()
        KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor).show()
    }

    private fun openHomeSettings() {
        runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure {
                Toast.makeText(activity, activity.getString(R.string.gui_s_415), Toast.LENGTH_SHORT).show()
            }
    }

    private fun recordDemo(token: String) {
        model.recordDemo(token)
        updateDemoEcho()
    }

    // ---- Row models ----

    private fun modeRows(): List<RowSpec> = WizardMode.values().map { mode ->
        val labelRes = when (mode) {
            WizardMode.SIMPLE -> R.string.wiz_mode_simple
            WizardMode.PRO -> R.string.wiz_mode_pro
            WizardMode.RESTORE -> R.string.wiz_mode_restore
        }
        val detailRes = when (mode) {
            WizardMode.SIMPLE -> R.string.wiz_mode_simple_detail
            WizardMode.PRO -> R.string.wiz_mode_pro_detail
            WizardMode.RESTORE -> R.string.wiz_mode_restore_detail
        }
        RowSpec(activity.getString(labelRes), activity.getString(detailRes)) { activateMode(mode) }
    }

    private fun languageRows(): List<RowSpec> = listOf(
        RowSpec(
            activity.getString(R.string.wiz2_language_keep),
            value = currentLanguageLabel()
        ) { nextStep() },
        RowSpec(activity.getString(R.string.wiz2_language_change)) {
            // Changing the locale recreates the Activity and with it this dialog; leave a
            // one-shot marker so the new wizard instance resumes right here instead of
            // dropping the user back on the welcome screen.
            prefs.edit().putBoolean(PREF_RESUME, true).apply()
            dialog.keyController.barrier()
            onOpenLanguagePicker()
        }
    )

    private fun keysRows(): List<RowSpec> {
        val backend = OemSoftkeyBridge.detectedBackend(activity, dialog.window)
        val engine = if (softkeyConfig.engine == SoftkeyBarEngine.OEM_NATIVE && backend != OemSoftkeyBackend.NONE) {
            activity.getString(R.string.softkey_engine_oem)
        } else {
            activity.getString(R.string.softkey_engine_custom)
        }
        val backendInfo = if (backend != OemSoftkeyBackend.NONE) {
            activity.getString(R.string.softkey_oem_detected, backend.label)
        } else {
            activity.getString(R.string.gui_s_429)
        }
        val preset = DeviceInputConfig(prefs).preset
        val type = DeviceTypePolicy.read(prefs)
        val caps = DeviceCapabilities.detect(activity)
        val vis = DeviceTypePolicy.visibility(type, caps)
        val rows = ArrayList<RowSpec>()

        // Conditional phone type first: it decides which of the rows below are relevant.
        rows += RowSpec(
            activity.getString(R.string.device_type_title),
            detail = activity.getString(
                if (type.isCustom) R.string.device_type_custom_summary else R.string.device_type_summary
            ),
            value = str(type.labelKey),
            section = activity.getString(R.string.wiz2_section_device)
        ) { openDeviceTypePicker() }

        // CUSTOM unlocks the raw preset row too, so expert users can pick any of the six.
        if (vis.legacyPresetRow) {
            rows += RowSpec(
                activity.getString(R.string.device_input_preset),
                detail = str(preset.labelRes)
            ) { openDevicePresetPicker() }
        }

        // Softkey layout, guided 5-key learning, softkey engine and OEM profiles only make
        // sense for a phone that actually has softkeys.
        if (vis.softkeyRows) {
            rows += RowSpec(
                activity.getString(R.string.wiz2_softkey_layout),
                detail = softkeyModeLabel(),
                section = activity.getString(R.string.wiz2_section_keys)
            ) { toggleSoftkeyLayout() }
            rows += RowSpec(
                activity.getString(R.string.wiz2_key_learning),
                detail = activity.getString(R.string.wiz2_key_learning_detail)
            ) { openGuidedKeyLearning() }
        }
        rows += RowSpec(activity.getString(R.string.gui_s_431)) { openKeyTester() }
        if (vis.softkeyRows) {
            rows += RowSpec(title = engine, detail = backendInfo) { toggleSoftkeyEngine() }
            val profileSection = activity.getString(R.string.wiz2_section_profile)
            OemProfile.values().forEachIndexed { i, profile ->
                rows += RowSpec(
                    profileLabel(profile),
                    detail = profileDetail(profile),
                    value = if (profile == keyConfig.profile) activity.getString(R.string.gui_s_149) else "",
                    section = if (i == 0) profileSection else null
                ) { chooseProfile(profile) }
            }
        }

        // QWERTY-only rows: hidden for flip phones and 9-key types.
        if (vis.qwertyRows) {
            val qwertySection = activity.getString(R.string.device_type_section_qwerty)
            rows += RowSpec(
                activity.getString(R.string.qwerty_drawer_search),
                value = onOffLabel(DrawerTypeSearchPolicy.isEnabled(prefs)),
                section = qwertySection
            ) { toggleDrawerTypeSearch() }
            rows += RowSpec(
                activity.getString(R.string.qwerty_enable),
                value = onOffLabel(QwertyShortcutStore(prefs).enabled)
            ) { toggleQwertyShortcuts() }
            // Single-key navigation exists only on the no-D-pad QWERTY family.
            if (vis.singleKeyNavRow) {
                rows += RowSpec(
                    activity.getString(R.string.device_input_single_key_nav),
                    value = onOffLabel(DeviceInputConfig(prefs).singleKeyNav)
                ) { toggleSingleKeyNav() }
                rows += RowSpec(
                    activity.getString(R.string.device_input_nav_layout),
                    value = navLayoutLabel()
                ) { cycleNavLayout() }
            }
        }

        // Touchpad → D-pad switch: shown for both QWERTY families (auto-on when detected).
        if (vis.touchpadRow) {
            rows += RowSpec(
                activity.getString(R.string.device_type_touchpad),
                value = onOffLabel(TouchpadDpadSettings.isEnabled(prefs))
            ) { toggleTouchpad() }
        }

        // Home touch gestures: QWERTY families always, T9 families only with a touchscreen.
        if (vis.touchGestureRow) {
            rows += RowSpec(
                activity.getString(R.string.device_type_touch_gestures),
                value = onOffLabel(HomeGesturePolicy.touchGesturesEnabled(prefs)),
                section = activity.getString(R.string.device_type_section_touch)
            ) { toggleTouchGestures() }
        }

        rows += RowSpec(
            title = activity.getString(R.string.wiz2_continue_home),
            topGapDp = 12
        ) { nextStep() }
        return rows
    }

    private fun gridRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.gui_s_404)) {
            onApplyGrid(3, 4); onApplyHomePreset(HomeLayoutPreset.CLOCK_FIRST); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_402)) {
            onApplyGrid(3, 3); onApplyHomePreset(HomeLayoutPreset.APP_FIRST); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_406)) {
            onApplyGrid(4, 5); onApplyHomePreset(HomeLayoutPreset.INFO_FIRST); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_407)) {
            onApplyGrid(4, 6); onApplyHomePreset(HomeLayoutPreset.INFO_FIRST); nextStep()
        }
    )

    private fun tileRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.gui_s_421)) {
            focusConfig.applyLayerPreset(TileLayerPreset.FULL_TILE); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_440)) {
            focusConfig.applyLayerPreset(TileLayerPreset.TRANSLUCENT_TILE); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_434)) {
            focusConfig.applyLayerPreset(TileLayerPreset.TRANSPARENT_BACKGROUND); nextStep()
        },
        RowSpec(activity.getString(R.string.gui_s_427)) {
            focusConfig.applyLayerPreset(TileLayerPreset.LABEL_ONLY); nextStep()
        }
    )

    private fun launcherRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.gui_s_430)) { openHomeSettings() },
        RowSpec(activity.getString(R.string.gui_s_438)) { nextStep() }
    )

    private fun permissionRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.gui_s_432)) {
            dialog.keyController.barrier()
            onOpenPermissions()
        },
        RowSpec(activity.getString(R.string.gui_s_425)) { nextStep() }
    )

    private fun demoRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.wiz2_demo_try_ok)) { recordDemo("OK") },
        RowSpec(activity.getString(R.string.gui_s_417)) { nextStep() }
    )

    private fun readyRows(): List<RowSpec> = listOf(
        RowSpec(activity.getString(R.string.gui_s_420)) { finishWizard() },
        RowSpec(activity.getString(R.string.gui_s_423)) {
            finishWizard()
            onOpenBackupImport()
        }
    )

    // ---- Rendering ----

    private fun rebuildStep() {
        val phase = model.phase
        titleTv.text = str(phase.titleKey)
        leadTv.text = str(phase.leadKey)
        progressView.fraction = model.progress

        backBtn.visibility = if (phase.showsBack) View.VISIBLE else View.GONE
        skipBtn.visibility = if (phase.showsSkip) View.VISIBLE else View.GONE
        ctaBtn.text = str(phase.ctaKey)

        val specs = when (phase) {
            WizardPhase.MODE -> modeRows()
            WizardPhase.LANGUAGE -> languageRows()
            WizardPhase.KEYS -> keysRows()
            WizardPhase.HOME_GRID -> gridRows()
            WizardPhase.TILE_STYLE -> tileRows()
            WizardPhase.LAUNCHER -> launcherRows()
            WizardPhase.PERMISSIONS -> permissionRows()
            WizardPhase.DEMO -> demoRows()
            WizardPhase.READY -> readyRows()
        }
        renderRows(specs)
        model.clampSelection(rowViews.size)
        updateDemoEcho()
        updateHighlight()
    }

    private fun renderRows(specs: List<RowSpec>) {
        listBox.removeAllViews()
        rowViews.clear()
        rowActions.clear()
        specs.forEach { spec ->
            spec.section?.let { section ->
                listBox.addView(sectionView(section), LinearLayout.LayoutParams(-1, -2))
            }
            val rv = buildRow(spec, rowViews.size)
            rowViews.add(rv)
            rowActions.add(spec.activate)
            listBox.addView(rv.row, LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = dp(SetupWizardDesign.FOCUS_INSET_DP)
                rightMargin = dp(SetupWizardDesign.FOCUS_INSET_DP)
                topMargin = dp(1 + spec.topGapDp)
                bottomMargin = dp(1)
            })
        }
    }

    private fun sectionView(text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = SetupWizardDesign.SECTION_SP
        typeface = semiboldFace()
        letterSpacing = SetupWizardDesign.SECTION_TRACKING
        setTextColor(accentText)
        setPadding(
            dp(SetupWizardDesign.KEYLINE_DP), dp(20),
            dp(SetupWizardDesign.KEYLINE_DP), dp(6)
        )
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
        isClickable = false
        setBackgroundColor(Color.TRANSPARENT)
    }

    private fun buildRow(spec: RowSpec, index: Int): RowViews {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(SetupWizardDesign.ROW_MIN_HEIGHT_DP)
            setPadding(0, dp(6), dp(10), dp(6))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { onRowTapped(index) }
        }
        val indicator = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = indicatorWidthPx / 2f
            }
            visibility = View.INVISIBLE
            isFocusable = false
            isClickable = false
        }
        row.addView(indicator, LinearLayout.LayoutParams(
            indicatorWidthPx, dp(SetupWizardDesign.INDICATOR_HEIGHT_DP)
        ).apply {
            leftMargin = dp(4)
            rightMargin = dp(2)
            gravity = Gravity.CENTER_VERTICAL
        })

        val textCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(activity).apply {
            text = spec.title
            textSize = SetupWizardDesign.ROW_SP
            typeface = FontManager.current
            setTextColor(inkColor)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, SetupWizardDesign.ROW_LINE_MULT)
            isFocusable = false
            isClickable = false
        }
        textCol.addView(title, LinearLayout.LayoutParams(-1, -2))
        val detail = if (spec.detail.isNotEmpty()) {
            TextView(activity).apply {
                text = spec.detail
                textSize = SetupWizardDesign.DETAIL_SP
                typeface = FontManager.current
                setTextColor(secondaryInk)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(0f, SetupWizardDesign.DETAIL_LINE_MULT)
                setPadding(0, dp(2), 0, 0)
                isFocusable = false
                isClickable = false
            }.also { textCol.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        } else null
        row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })

        val value = if (spec.value.isNotEmpty()) {
            TextView(activity).apply {
                text = spec.value
                textSize = SetupWizardDesign.VALUE_SP
                typeface = FontManager.current
                setTextColor(secondaryInk)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(6), 0, 0, 0)
                isFocusable = false
                isClickable = false
            }.also { row.addView(it, LinearLayout.LayoutParams(-2, -2)) }
        } else null

        // Strip the native OS focus highlight AFTER setOnClickListener so no stray block can
        // appear behind the app's quiet tonal focus wash on any keypad device.
        DialogFocus.stripNativeFocus(row)
        if (Build.VERSION.SDK_INT >= 26) row.defaultFocusHighlightEnabled = false
        DialogFocus.blockDescendantFocus(row)

        return RowViews(row, indicator, title, detail, value)
    }

    private fun updateHighlight() {
        for (i in rowViews.indices) {
            val rv = rowViews[i]
            val focused = i == model.selIdx
            rv.row.background = if (focused) {
                GradientDrawable().apply {
                    setColor(focusFill)
                    cornerRadius = focusRadiusPx
                }
            } else null
            rv.indicator.visibility = if (focused) View.VISIBLE else View.INVISIBLE
            rv.title.setTextColor(inkColor)
            rv.detail?.setTextColor(if (focused) strongerInk else secondaryInk)
            rv.value?.setTextColor(if (focused) accentText else secondaryInk)
            rv.row.isActivated = false
            rv.row.isSelected = false
            rv.row.isPressed = false
        }
        updateSoftkeys()
        scrollToSelected()
    }

    private fun updateDemoEcho() {
        val show = model.phase == WizardPhase.DEMO
        demoBox.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val echoed = model.demoEcho
        demoEcho.text = echoed.ifEmpty { activity.getString(R.string.wiz2_demo_waiting) }
        demoEcho.setTextColor(if (echoed.isEmpty()) secondaryInk else inkColor)
    }

    private fun updateSoftkeys() {
        val phase = model.phase
        val cta = str(phase.ctaKey)
        if (::actionBar.isInitialized) {
            val native = OemSoftkeyBridge.effectiveEngine(
                activity, SoftkeyConfig(prefs), dialog.window
            ) == SoftkeyBarEngine.OEM_NATIVE
            actionBar.visibility = if (native) View.GONE else View.VISIBLE
        }
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftTop = when {
                    phase == WizardPhase.LANGUAGE -> activity.getString(R.string.gui_s_426)
                    phase.showsBack -> activity.getString(R.string.wiz2_back)
                    else -> ""
                },
                leftBottom = if (phase.showsSkip) activity.getString(R.string.gui_s_437) else "",
                center = activity.getString(R.string.gui_s_034),
                rightTop = cta,
                rightBottom = cta
            )
        )
    }

    private fun scrollToSelected() {
        if (!::scroll.isInitialized) return
        val row = rowViews.getOrNull(model.selIdx)?.row ?: return
        val apply = {
            if (scroll.height > 0 && row.height > 0) {
                val sy = scroll.scrollY
                val vh = scroll.height
                val top = row.top
                val bottom = row.bottom
                if (top - dp(8) < sy) {
                    scroll.scrollTo(0, (top - dp(8)).coerceAtLeast(0))
                } else if (bottom + dp(8) > sy + vh) {
                    scroll.scrollTo(0, bottom + dp(8) - vh)
                }
            }
        }
        if (scroll.height > 0 && row.height > 0) apply() else scroll.post { apply() }
    }

    // ---- Type ----

    private fun semiboldFace(): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(FontManager.current, 600, false)
        else Typeface.create(FontManager.current, Typeface.BOLD)

    private fun mediumFace(): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(FontManager.current, 500, false)
        else FontManager.current

    // ---- View construction ----

    private fun actionText(res: Int, onClick: () -> Unit): TextView = TextView(activity).apply {
        text = activity.getString(res)
        textSize = SetupWizardDesign.ACTION_SP
        typeface = mediumFace()
        setTextColor(secondaryInk)
        gravity = Gravity.CENTER
        minimumHeight = dp(40)
        minWidth = dp(40)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        isFocusable = false
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun buildActionBar(): LinearLayout {
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(12), dp(12))
            setBackgroundColor(pageBackground)
        }
        backBtn = actionText(R.string.wiz2_back) { goBack() }
        skipBtn = actionText(R.string.gui_s_437) { skipSetup() }
        bar.addView(backBtn, LinearLayout.LayoutParams(-2, -2))
        bar.addView(skipBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(2) })
        bar.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))

        ctaBtn = TextView(activity).apply {
            textSize = SetupWizardDesign.ACTION_SP
            typeface = mediumFace()
            setTextColor(DialogFocus.contentOn(accent, Color.WHITE))
            gravity = Gravity.CENTER
            minimumHeight = dp(SetupWizardDesign.CTA_HEIGHT_DP)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            maxLines = 2
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = SetupWizardDesign.CTA_RADIUS_DP * d
            }
            isFocusable = false
            isClickable = true
            setOnClickListener { primaryAction() }
        }
        bar.addView(ctaBtn, LinearLayout.LayoutParams(-2, -2))
        return bar
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)

        // Return from the Language picker's Activity recreation: go straight back to the
        // Language step (Pro path) instead of showing the welcome mode screen again.
        if (prefs.getBoolean(PREF_RESUME, false)) {
            prefs.edit().remove(PREF_RESUME).apply()
            model.startPro()
        }
        // Migration for installs that predate `device.phoneCategory`: infer and persist the
        // category from the existing preset without changing that preset.
        DeviceTypePolicy.migrate(prefs)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
        }

        progressView = WizardProgressView(activity).apply {
            trackColor = ColorUtils.setAlphaComponent(inkColor, 26)
            fillColor = accent
            fraction = model.progress
            isFocusable = false
            isClickable = false
        }
        root.addView(progressView, LinearLayout.LayoutParams(-1, dp(SetupWizardDesign.PROGRESS_HEIGHT_DP)))

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(SetupWizardDesign.KEYLINE_DP), dp(SetupWizardDesign.HEADER_TOP_DP),
                dp(SetupWizardDesign.KEYLINE_DP), dp(10)
            )
        }
        titleTv = TextView(activity).apply {
            textSize = SetupWizardDesign.HERO_SP
            typeface = semiboldFace()
            letterSpacing = SetupWizardDesign.HERO_TRACKING
            setLineSpacing(0f, SetupWizardDesign.HERO_LINE_MULT)
            setTextColor(heroColor)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            isClickable = false
        }
        leadTv = TextView(activity).apply {
            textSize = SetupWizardDesign.LEAD_SP
            typeface = FontManager.current
            setLineSpacing(0f, SetupWizardDesign.LEAD_LINE_MULT)
            setTextColor(secondaryInk)
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = false
            isClickable = false
        }
        header.addView(titleTv, LinearLayout.LayoutParams(-1, -2))
        header.addView(leadTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        // Quiet live echo for the interactive keypad demo (only visible on that step).
        demoBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val demoCaption = TextView(activity).apply {
            text = activity.getString(R.string.wiz2_demo_pressed)
            textSize = SetupWizardDesign.SECTION_SP
            typeface = semiboldFace()
            letterSpacing = SetupWizardDesign.SECTION_TRACKING
            setTextColor(accentText)
            isFocusable = false
            isClickable = false
        }
        demoEcho = TextView(activity).apply {
            textSize = SetupWizardDesign.DEMO_SP
            typeface = mediumFace()
            setLineSpacing(0f, 1.2f)
            setTextColor(inkColor)
            setPadding(0, dp(4), 0, 0)
            isFocusable = false
            isClickable = false
        }
        demoBox.addView(demoCaption, LinearLayout.LayoutParams(-1, -2))
        demoBox.addView(demoEcho, LinearLayout.LayoutParams(-1, -2))
        header.addView(demoBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(12))
            setBackgroundColor(pageBackground)
        }
        scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(pageBackground)
            clipToPadding = false
            addView(listBox, ViewGroup.LayoutParams(-1, -2))
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        actionBar = buildActionBar()
        root.addView(actionBar, LinearLayout.LayoutParams(-1, -2))

        DialogFocus.blockDescendantFocus(root)
        DialogFocus.blockDescendantFocus(scroll)
        DialogFocus.blockDescendantFocus(listBox)

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.onFocusGained = { updateSoftkeys() }
        dialog.setOnDismissListener {
            prefs.edit().remove(PREF_RESUME).apply()
            onClosed()
        }
        rebuildStep()
        PanelMotion.apply(dialog, prefs)
        dialog.show()
        // The decor/root hierarchy is attached only after show(); re-apply so the native
        // status-bar shadow overlay can attach to the real window on the first frame.
        dialog.window?.decorView?.post { dialog.applyChrome() }
        dialog.window?.decorView?.let { decor ->
            if (Build.VERSION.SDK_INT >= 26) decor.defaultFocusHighlightEnabled = false
        }
        scroll.post { scrollToSelected() }
    }

    /**
     * Full-bleed 2dp progress hairline: neutral track + UiAccent fill drawn at the stage
     * fraction. A plain View keeps the chrome quiet (no card, no counter, no step dots).
     */
    private class WizardProgressView(context: Context) : View(context) {
        var fraction: Float = 0f
            set(value) {
                field = value.coerceIn(0f, 1f)
                invalidate()
            }
        var trackColor: Int = Color.TRANSPARENT
        var fillColor: Int = Color.TRANSPARENT
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val h = height.toFloat()
            if (h <= 0f || width <= 0) return
            paint.color = trackColor
            canvas.drawRect(0f, 0f, width.toFloat(), h, paint)
            val fillW = width.toFloat() * fraction
            if (fillW > 0f) {
                paint.color = fillColor
                canvas.drawRect(0f, 0f, fillW, h, paint)
            }
        }
    }
}
