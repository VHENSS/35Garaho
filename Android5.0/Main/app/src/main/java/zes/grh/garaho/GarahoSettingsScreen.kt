package zes.grh.garaho

import zes.grh.core.anim.AppTransitionMode
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.SettingsRepository
import zes.grh.core.anim.MOTION_MASK_ICON_RANGE
import zes.grh.core.anim.NativeOpenStyle
import zes.grh.core.anim.NativeReturnStyle

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.anim.MaskColorPicker
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusRevealPlacement
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.grid.HomeLayoutPreset
import zes.grh.core.grid.LargeGridNumericMode
import zes.grh.core.grid.MovePlacementMode
import zes.grh.core.grid.ScrollAxisPolicy
import zes.grh.core.grid.TileLayerPreset
import zes.grh.core.anim.NonHomeAppAnim
import zes.grh.core.anim.NonHomeAppAnimConfig
import zes.grh.core.anim.MaskExitStyle
import zes.grh.core.anim.MaskExitPolicy
import zes.grh.core.anim.MaskExitController
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DevicePreset
import zes.grh.core.input.KeyRecorderDefaults
import zes.grh.core.input.KeyRecorderSlot
import zes.grh.core.input.KeyRecorderStore
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.input.DrawerTypeSearchPolicy
import zes.grh.core.input.QwertyShortcutStore
import zes.grh.core.input.TouchpadDpadConfig
import zes.grh.core.input.TouchpadDpadSettings
import zes.grh.core.input.TouchpadScope
import zes.grh.core.input.TouchpadSensitivity
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyAction
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeyTesterDialog
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemProfile
import zes.grh.core.keypad.OemSoftkeyBackend
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyDisplayStyle
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.Languages
import zes.grh.core.Localization
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.BackdropScrimPolicy
import zes.grh.core.theme.TextColorPickerScreen
import zes.grh.core.theme.TextColorPolicy
import zes.grh.core.theme.TextColorTarget
import zes.grh.core.theme.ThemePolicy
import zes.grh.core.theme.ThemeStateGuard
import zes.grh.core.theme.UiAccent
import zes.grh.ui.settings.DialogCorners
import java.util.Locale
import kotlin.math.roundToInt

/** Home.onActivityResult(611) imports a custom wallpaper URI chosen by [theme_wall]. */
private const val WALLPAPER_PICK_REQUEST = 611

/**
 * Full-Screen Single-Column Hierarchical Keypad Settings for 35Garaho.
 *
 * 12-key / 12-category overhaul:
 *  1 外观与主题 · 2 桌面布局 · 3 磁贴与小组件 · 4 应用抽屉 · 5 图标与字体 ·
 *  6 按键与底栏 · 7 动效与视觉 · 8 控制中心与锁屏 · 9 系统与权限 ·
 *  0 备份与恢复 · * 帮助与关于 · # 常用设置
 *
 * The tree itself (pages, section headers, row ids, legacy baseline, enum label keys and
 * all focus/digit traversal helpers) lives in [SettingsModel] so it is covered by pure JVM
 * tests. This file only supplies row content (titles, value providers, actions).
 *
 * UX contract:
 *  - section headers are non-focusable; Up/Down wrap over 0..lastIndex and skip them;
 *  - 1..9 direct-select the matching row on the current page (badge = (pos % 9) + 1);
 *  - at root 1..9 / 0 / * / # jump straight into the 12 categories; on sub-pages `*` opens
 *    Help & About and `#` opens Favorites;
 *  - page stack restores the exact parent row (by row id) on Back;
 *  - page header = breadcrumb + category position (n/12) + focus position (n/total);
 *  - right-side status pill: ‹ 开 › / ‹ 值 › / 值 › / › / read-only value;
 *  - auto-scroll keeps the focused row (and its section header when possible) above
 *    the bottom softkey bar; long-press OK pins/unpins the current row.
 */
internal class GarahoSettingsScreen(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val keyConfig: KeyConfig,
    private val softkeyConfig: SoftkeyConfig,
    private val focusConfig: FocusAndLayerConfig,
    private var surfaceColor: Int,
    private var inkColor: Int,
    private var accentColor: Int,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onSettingsChanged()
        fun onApplyHomePreset(preset: HomeLayoutPreset)
        fun onApplyGridColsRows(cols: Int, rows: Int)
        fun onApplyPreviewGridColsRows(cols: Int, rows: Int) = onApplyGridColsRows(cols, rows)
        fun onLaunchLivePreview(
            isDrawer: Boolean,
            params: List<LivePreviewOverlay.PreviewParam>,
            initialTarget: LivePreviewTarget,
            onRollbackSession: (() -> Unit)? = null,
            onFinished: (committed: Boolean) -> Unit = {}
        )
        fun onOpenThemeEditor()
        fun onOpenIconEditor()
        fun onOpenFontEditor()
        fun onOpenMotionEditor()
        fun onOpenClockEditor()
        fun onOpenCalendarSettings()
        fun onOpenWeatherSettings()
        fun onOpenAlarmSettings()
        fun onOpenControlCenter()
        fun onOpenLockScreenSettings()
        fun onOpenSetupWizard()
        fun onOpenBackupPanel()
        fun onOpenPresetsPanel()
        fun onOpenPermissionsScreen()
        fun onOpenHiddenApps()
        fun onOpenLanguagePicker()
        fun onOpenGuide()
        fun onOpenAbout()
        fun onUndoSettings(): Boolean
        fun onResetAllSettings()
        fun onDismissed()

        /** Opens the shared 5-key learning flow; start = null → full guided LT→RT→LB→RB→Clear. */
        fun onOpenKeyLearning(start: GarahoKey?)
        /** Clear or rebuild the two-tier app icon cache (never touches installed apps). */
        fun onIconCacheAction(rebuild: Boolean)
    }

    private enum class OkAct { STEP, TOGGLE, OPEN, EDIT, NONE }

    private data class SettingRow(
        val id: String,
        val title: String,
        val badge: String? = null,
        val valueProvider: () -> String = { "" },
        /** Optional shaping locale for the right-aligned value (e.g. native language endonym). */
        val valueLocale: (() -> Locale?)? = null,
        val onOk: () -> Unit = {},
        val onStep: ((Int) -> Unit)? = null,
        val livePreviewLauncher: (() -> Unit)? = null,
        val pinnable: Boolean = true,
        val isHeader: Boolean = false,
        val chevron: Boolean = true,
        val note: String? = null,
        val okAct: OkAct = OkAct.OPEN,
        /** Non-null only for discrete enum rows: enables the MD2 single-choice picker popup. */
        val choiceLabels: (() -> List<String>)? = null,
        val choiceIndex: (() -> Int)? = null,
        val onChoose: ((Int) -> Unit)? = null
    )

    private data class MenuPage(val id: String, val rowsBuilder: () -> List<SettingRow>)

    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private fun dpf(n: Float) = (n * d).roundToInt()
    private fun s(key: String): String = SettingsText.get(activity, key)
    private fun sf(key: String, vararg args: Any): String = SettingsText.get(activity, key, *args)

    private val pageStack = ArrayDeque<MenuPage>()
    private val selStack = ArrayDeque<String>()
    private var pendingRestoreId: String? = null
    private var currentRows: List<SettingRow> = emptyList()
    private var kinds: List<SettingsModel.Kind> = emptyList()
    private var selectedIndex = 0
    private var lastFocusedNode = -1
    /** Cached Kyocera notification component detection (invalidated whenever the dialog regains focus). */
    private var notifKyoceraAvailable: Boolean? = null

    private lateinit var headerTv: TextView
    private lateinit var listContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var softkeyBar: SoftkeyBarView
    private var rootContainer: LinearLayout? = null

    private val nodeViews = ArrayList<View?>()
    private val pillViews = ArrayList<TextView?>()
    private val titleViews = ArrayList<TextView?>()
    private val badgeViews = ArrayList<TextView?>()
    private val noteViews = ArrayList<TextView?>()
    private val pillNormalBg = ArrayList<GradientDrawable?>()
    private val badgeNormalBg = ArrayList<GradientDrawable?>()
    private var focusPalette: DialogFocusPalette = DialogFocus.palette(surfaceColor, accentColor, inkColor)
    /** Flat MD2 focus: tonal accent wash row fill, no thick outline (Settings rows only). */
    private var md2RowFocus: DialogFocusPalette = buildMd2RowFocus(surfaceColor, accentColor, inkColor)
    private fun buildMd2RowFocus(surface: Int, accent: Int, ink: Int): DialogFocusPalette {
        val dark = DialogFocus.isDarkSurface(surface)
        return DialogFocusPalette(
            surface = surface,
            fill = ColorUtils.setAlphaComponent(accent, if (dark) 36 else 28),
            border = Color.TRANSPARENT,
            content = ink,
            indicator = accent,
            unfocusedContent = ink,
            dark = dark
        )
    }
    private var followBackdrop: Boolean = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)
    private var secondaryInkColor: Int = ColorUtils.setAlphaComponent(inkColor, 185)
    private var lastPaletteKey: String = ""

    /** Recomputes live MD2 surface/ink/accent from independent App UI Polarity + Internal UI Backdrop. */
    private fun refreshPaletteFromPrefs(): Boolean {
        val sysNight = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val tokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
        val key = "${tokens.surface}:${tokens.ink}:${tokens.accent}:${tokens.followHome}:${tokens.blurPercent}:${tokens.textIsBlack}"
        val changed = key != lastPaletteKey ||
            tokens.surface != surfaceColor || tokens.ink != inkColor || tokens.accent != accentColor || tokens.followHome != followBackdrop
        lastPaletteKey = key
        surfaceColor = tokens.surface
        inkColor = tokens.ink
        accentColor = tokens.accent
        secondaryInkColor = tokens.secondaryInk
        followBackdrop = tokens.followHome
        focusPalette = DialogFocus.palette(surfaceColor, accentColor, inkColor)
        md2RowFocus = buildMd2RowFocus(surfaceColor, accentColor, inkColor)
        val innerBg = if (followBackdrop) Color.TRANSPARENT else surfaceColor
        if (!followBackdrop) rootContainer?.setBackgroundColor(surfaceColor)
        if (::headerTv.isInitialized) {
            headerTv.setBackgroundColor(innerBg)
            headerTv.setTextColor(inkColor)
        }
        if (::scrollView.isInitialized) scrollView.setBackgroundColor(innerBg)
        if (::listContainer.isInitialized) listContainer.setBackgroundColor(innerBg)
        if (::softkeyBar.isInitialized) {
            softkeyBar.translucentBackdrop = followBackdrop
            softkeyBar.applyTheme(surfaceColor, inkColor, accentColor)
        }
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.applyChrome()
        return changed
    }

    private fun favoritesSet(): MutableSet<String> =
        prefs.getStringSet("garaho.settings.favorites", null)?.toMutableSet()
            ?: mutableSetOf("grid_preset", "bg_opacity", "focus_style", "oem_profile", "drawer_mode", "low_perf")

    private fun toggleFavorite(id: String) {
        val set = favoritesSet()
        val added = if (id in set) { set.remove(id); false } else { set.add(id); true }
        prefs.edit().putStringSet("garaho.settings.favorites", set).apply()
        Toast.makeText(
            activity,
            if (added) activity.getString(R.string.gui_s_283)
            else activity.getString(R.string.gui_s_286),
            Toast.LENGTH_SHORT
        ).show()
        if (pageStack.lastOrNull()?.id == SettingsModel.FAVORITES_PAGE_ID) rebuildPage() else refreshValuesOnly()
    }

    private val dialog: KeypadDialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { moveSelection(-1); true }
                GarahoKey.DPAD_DOWN -> { moveSelection(1); true }
                GarahoKey.DPAD_LEFT -> { stepSelection(-1); true }
                GarahoKey.DPAD_RIGHT -> { stepSelection(1); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = handleShortPress(key)

            override fun onLongPress(key: GarahoKey): Boolean = handleLongPress(key)
        }
        // Long-press OK = pin/unpin the focused row; Up/Down repeat stays on the D-pad.
        keyController.longPressableKeys = setOf(GarahoKey.OK)
    }

    // ---------- Navigation ----------

    private fun moveSelection(dir: Int) {
        val next = SettingsModel.moveFocus(kinds, selectedIndex, dir)
        if (next >= 0) {
            selectedIndex = next
            updateHighlight()
        }
    }

    private fun stepSelection(dir: Int) {
        val row = currentRows.getOrNull(selectedIndex) ?: return
        val step = row.onStep ?: return
        step(dir)
        refreshValuesOnly()
    }

    private fun activateSelected() {
        currentRows.getOrNull(selectedIndex)?.onOk?.invoke()
    }

    private fun openChoicePicker(row: SettingRow) {
        val labels = row.choiceLabels?.invoke() ?: return
        if (labels.isEmpty()) return
        OptionPickerPopup(
            activity = activity, keyConfig = keyConfig, prefs = prefs,
            title = row.title, options = labels,
            initialIndex = row.choiceIndex?.invoke()?.coerceIn(0, labels.lastIndex) ?: 0,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor,
            onDismiss = {
                dialog.keyController.barrier()
                updateHighlight()
            }
        ) { chosen ->
            row.onChoose?.invoke(chosen)
            refreshValuesOnly()
        }.show()
    }

    private fun handleLongPress(key: GarahoKey): Boolean {
        if (key == GarahoKey.OK) {
            val row = currentRows.getOrNull(selectedIndex)
            if (row != null && row.pinnable && !row.isHeader) toggleFavorite(row.id)
            return true
        }
        return false
    }

    private fun keyChar(key: GarahoKey): Char? = when (key) {
        GarahoKey.DIGIT_0 -> '0'
        GarahoKey.DIGIT_1 -> '1'
        GarahoKey.DIGIT_2 -> '2'
        GarahoKey.DIGIT_3 -> '3'
        GarahoKey.DIGIT_4 -> '4'
        GarahoKey.DIGIT_5 -> '5'
        GarahoKey.DIGIT_6 -> '6'
        GarahoKey.DIGIT_7 -> '7'
        GarahoKey.DIGIT_8 -> '8'
        GarahoKey.DIGIT_9 -> '9'
        GarahoKey.STAR -> '*'
        GarahoKey.POUND -> '#'
        else -> null
    }

    private fun handleShortPress(key: GarahoKey): Boolean {
        when (key) {
            GarahoKey.OK -> {
                val row = currentRows.getOrNull(selectedIndex)
                when (OptionPickerPolicy.onOk(
                    popupEnabled = SettingsModel.optionPickerPopupEnabled(prefs),
                    isEnumChoice = row?.choiceLabels != null,
                    isToggle = row?.okAct == OkAct.TOGGLE
                )) {
                    OptionPickerPolicy.OkAction.OPEN_PICKER -> if (row != null) openChoicePicker(row)
                    else -> activateSelected()
                }
                return true
            }
            GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { navigateBack(); return true }
            GarahoKey.SOFT_LEFT_BOTTOM -> { openPageOptions(); return true }
            GarahoKey.SOFT_LEFT_TOP -> {
                currentRows.getOrNull(selectedIndex)?.livePreviewLauncher?.invoke()
                return true
            }
            GarahoKey.SOFT_RIGHT_TOP -> {
                val row = currentRows.getOrNull(selectedIndex)
                if (row != null && row.pinnable && !row.isHeader) toggleFavorite(row.id)
                return true
            }
            else -> Unit
        }
        val ch = keyChar(key) ?: return false
        val rootPage = pageStack.lastOrNull()?.id == SettingsModel.ROOT_PAGE_ID
        if (rootPage) {
            // 1..9, 0, *, # jump straight into the matching category.
            val idx = SettingsModel.rootIndexForKey(ch)
            if (idx < 0 && ch == '#') { jumpToCategoryPage(SettingsModel.poundJumpPage()); return true }
            if (idx < 0 && ch == '*') { jumpToCategoryPage(SettingsModel.starJumpPage()); return true }
            if (idx in currentRows.indices) {
                selectedIndex = idx
                updateHighlight()
                currentRows[idx].onOk()
            }
            return true
        }
        // Non-root pages: * opens Help & About, # opens Favorites (never a numeric index).
        if (key == GarahoKey.STAR) { jumpToCategoryPage(SettingsModel.starJumpPage()); return true }
        if (key == GarahoKey.POUND) { jumpToCategoryPage(SettingsModel.poundJumpPage()); return true }
        if (key == GarahoKey.DIGIT_0) return true
        val digit = key.digitValue
        if (digit in 1..9) {
            val target = SettingsModel.digitSelect(kinds, selectedIndex, digit)
            if (target >= 0) {
                selectedIndex = target
                updateHighlight()
                currentRows[target].onOk()
            }
            return true
        }
        return false
    }

    private fun jumpToCategoryPage(pageId: String) {
        if (pageStack.lastOrNull()?.id == pageId) return
        pushPage(pageId)
    }

    private fun pushPage(pageId: String) {
        val page = buildPage(pageId) ?: return
        if (pageStack.isNotEmpty()) selStack.addLast(currentRows.getOrNull(selectedIndex)?.id ?: "")
        pageStack.addLast(page)
        pendingRestoreId = null
        selectedIndex = 0
        // 0ms instant Settings navigation — zero page transition animations.
        rebuildPage()
        runCatching { scrollView.scrollTo(0, 0) }
    }

    private fun navigateBack() {
        if (pageStack.size > 1) {
            pageStack.removeLast()
            pendingRestoreId = selStack.removeLastOrNull()
            selectedIndex = 0
            // 0ms instant Settings back navigation — zero page transition animations.
            rebuildPage()
            runCatching { scrollView.scrollTo(0, 0) }
        } else {
            dialog.dismiss()
        }
    }

    // ---------- Page / row construction ----------

    private fun pageTitle(id: String): String {
        val def = SettingsModel.page(id) ?: return id
        return SettingsText.get(activity, def.titleRes)
    }

    private fun buildPage(pageId: String): MenuPage? {
        val def = SettingsModel.page(pageId) ?: return null
        return if (def.dynamicFavorites) {
            MenuPage(def.id) { buildFavoritesRows() }
        } else {
            MenuPage(def.id) { buildRowsFor(def) }
        }
    }

    private fun buildRowsFor(def: SettingsModel.PageDef): List<SettingRow> {
        val builders = rowBuilders
        // Simple Default hides millisecond-level expert tuning; Custom Pro reveals all.
        // The single DeviceTypePolicy matrix hides unrelated rows and drops any section header
        // left empty (CUSTOM = SHOW_ALL); focus indexes derive from the filtered list.
        val nodes = SettingsModel.visibleNodesForDeviceType(
            def.nodes,
            DeviceTypePolicy.read(prefs),
            DeviceCapabilities.detect(activity)
        ) { id -> SettingsModel.isExpertRowVisible(prefs, id) }
        return nodes.map { node ->
            when (node.kind) {
                SettingsModel.Kind.HEADER -> SettingRow(
                    id = node.id,
                    title = SettingsText.get(activity, node.titleRes ?: node.id),
                    pinnable = false,
                    isHeader = true,
                    chevron = false,
                    okAct = OkAct.NONE
                )
                SettingsModel.Kind.ROW -> builders[node.id]?.invoke()
                    ?: SettingRow(node.id, node.id, pinnable = false, okAct = OkAct.NONE)
            }
        }
    }

    private fun buildFavoritesRows(): List<SettingRow> {
        val favs = favoritesSet()
        val found = allLeafRows().filter { it.pinnable && it.id in favs }
        return if (found.isEmpty()) {
            listOf(
                SettingRow(
                    id = SettingsModel.FAV_EMPTY_ID,
                    title = activity.getString(R.string.gui_s_271),
                    pinnable = false,
                    chevron = false,
                    okAct = OkAct.NONE
                )
            )
        } else found
    }

    private fun allLeafRows(): List<SettingRow> =
        SettingsModel.leafPages.flatMap { def -> buildRowsFor(def).filter { !it.isHeader } }

    private val rowBuilders: Map<String, () -> SettingRow> by lazy { buildRowBuilders() }

    // ---------- Live Preview Launchers ----------

    private var suspendedForPreview = false

    private fun launchLivePreviewFor(target: LivePreviewTarget) {
        val group = target.group
        val snap = LivePreviewPrefsSnapshot.capture(prefs, LivePreviewTarget.snapshotKeysFor(group))
        val params: List<LivePreviewOverlay.PreviewParam>
        val onRollback: () -> Unit
        val isDrawer: Boolean

        when (group) {
            LivePreviewGroup.HOME_GRID -> {
                isDrawer = false
                params = listOf(
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_COLS, activity.getString(R.string.gui_s_200), "", 1, 8, 1,
                        { prefs.getInt("cols", 3).coerceIn(1, 8) },
                        { v ->
                            prefs.edit().putInt("cols", v).apply()
                            callbacks.onApplyPreviewGridColsRows(v, prefs.getInt("rows", 4).coerceIn(1, 8))
                        }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_ROWS, activity.getString(R.string.gui_s_295), "", 1, 8, 1,
                        { prefs.getInt("rows", 4).coerceIn(1, 8) },
                        { v ->
                            prefs.edit().putInt("rows", v).apply()
                            callbacks.onSettingsChanged()
                        }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_GAP, activity.getString(R.string.gui_s_237), "dp",
                        SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1,
                        { SettingsModel.gapX(prefs) },
                        { v -> SettingsModel.setBothGaps(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_GAP_X, s("settings_v2_gap_x"), "dp",
                        SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1,
                        { SettingsModel.gapX(prefs) },
                        { v -> SettingsModel.setGapX(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_GAP_Y, s("settings_v2_gap_y"), "dp",
                        SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1,
                        { SettingsModel.gapY(prefs) },
                        { v -> SettingsModel.setGapY(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_MARGIN_ALL, activity.getString(R.string.gui_s_268), "dp",
                        SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1,
                        { SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT) },
                        { v -> SettingsModel.setAllMargins(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_MARGIN_LEFT, s("settings_v2_margin_left"), "dp",
                        SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1,
                        { SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT) },
                        { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.LEFT, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_MARGIN_RIGHT, s("settings_v2_margin_right"), "dp",
                        SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1,
                        { SettingsModel.margin(prefs, SettingsModel.MarginSide.RIGHT) },
                        { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.RIGHT, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_MARGIN_TOP, s("settings_v2_margin_top"), "dp",
                        SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1,
                        { SettingsModel.margin(prefs, SettingsModel.MarginSide.TOP) },
                        { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.TOP, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_MARGIN_BOTTOM, s("settings_v2_margin_bottom"), "dp",
                        SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1,
                        { SettingsModel.margin(prefs, SettingsModel.MarginSide.BOTTOM) },
                        { v -> SettingsModel.setMargin(prefs, SettingsModel.MarginSide.BOTTOM, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_TILE_RADIUS, activity.getString(R.string.gui_s_206), "dp", 0, 28, 1,
                        { prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 28) },
                        { v -> prefs.edit().putInt("visual.radius", v).apply(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.HOME_SCREEN_CORNER_RADIUS, s("settings_v2_screen_corner_radius"), "dp",
                        SettingsModel.SCREEN_CORNER_MIN, SettingsModel.SCREEN_CORNER_MAX, 1,
                        { SettingsModel.screenCornerRadius(prefs) },
                        { v ->
                            SettingsModel.setScreenCornerEnabled(prefs, v > 0)
                            SettingsModel.setScreenCornerRadius(prefs, v)
                            callbacks.onSettingsChanged()
                        }
                    )
                )
                onRollback = {
                    snap.restore(prefs)
                    callbacks.onSettingsChanged()
                }
            }

            LivePreviewGroup.TILE_LAYER -> {
                isDrawer = false
                params = listOf(
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.BG_OPACITY, activity.getString(R.string.gui_s_191), "%", 0, 100, 5,
                        { focusConfig.bgOpacity },
                        { v -> focusConfig.bgOpacity = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FG_OPACITY, activity.getString(R.string.gui_s_223), "%", 10, 100, 5,
                        { focusConfig.fgOpacity },
                        { v -> focusConfig.fgOpacity = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FOCUS_WIDTH, activity.getString(R.string.gui_s_233), "dp", 1, 8, 1,
                        { focusConfig.focusStrokeDp },
                        { v -> focusConfig.focusStrokeDp = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FOCUS_OPACITY, s("settings_v2_focus_opacity"), "%", 10, 100, 5,
                        { focusConfig.focusOpacity },
                        { v -> focusConfig.focusOpacity = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FOCUS_RADIUS, s("settings_v2_focus_radius"), "dp", -1, 32, 1,
                        { focusConfig.focusRadiusDp },
                        { v -> focusConfig.focusRadiusDp = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FOCUS_SCALE, s("settings_v2_focus_scale"), "%", 100, 115, 1,
                        { focusConfig.focusScalePercent },
                        { v -> focusConfig.focusScalePercent = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.FOCUS_DURATION, activity.getString(R.string.gui_s_230), "ms", 50, 500, 10,
                        { focusConfig.focusAnimDurationMs },
                        { v -> focusConfig.focusAnimDurationMs = v; focusConfig.save(); callbacks.onSettingsChanged() }
                    )
                )
                onRollback = {
                    snap.restore(prefs)
                    focusConfig.bgOpacity = prefs.getInt(FocusAndLayerConfig.KEY_BG_OPACITY, 100).coerceIn(0, 100)
                    focusConfig.fgOpacity = prefs.getInt(FocusAndLayerConfig.KEY_FG_OPACITY, 100).coerceIn(10, 100)
                    focusConfig.focusStrokeDp = prefs.getInt(FocusAndLayerConfig.KEY_FOCUS_STROKE_DP, FocusAndLayerConfig.DEFAULT_FOCUS_STROKE_DP).coerceIn(1, 8)
                    focusConfig.focusOpacity = prefs.getInt(FocusAndLayerConfig.KEY_FOCUS_OPACITY, FocusAndLayerConfig.DEFAULT_FOCUS_OPACITY).coerceIn(10, 100)
                    focusConfig.focusRadiusDp = prefs.getInt(FocusAndLayerConfig.KEY_FOCUS_RADIUS_DP, -1).coerceIn(-1, 32)
                    focusConfig.focusScalePercent = prefs.getInt(FocusAndLayerConfig.KEY_FOCUS_SCALE, FocusAndLayerConfig.DEFAULT_FOCUS_SCALE_PCT).coerceIn(100, 115)
                    focusConfig.focusAnimDurationMs = prefs.getInt(FocusAndLayerConfig.KEY_FOCUS_ANIM_MS, 120).coerceIn(50, 500)
                    callbacks.onSettingsChanged()
                }
            }

            LivePreviewGroup.DRAWER -> {
                isDrawer = true
                params = listOf(
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_ICON_SIZE, activity.getString(R.string.drawer_icon_size), "%",
                        DrawerPrefs.MIN_ICON_SIZE_PCT, DrawerPrefs.MAX_ICON_SIZE_PCT, 5,
                        { DrawerPrefs.iconSizePct(prefs) },
                        { v -> DrawerPrefs.setIconSizePct(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_COLS, activity.getString(R.string.gui_s_217), "", 2, 6, 1,
                        { DrawerPrefs.cols(prefs) },
                        { v -> DrawerPrefs.setCols(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_ROWS, activity.getString(R.string.gui_s_220), "", 3, 8, 1,
                        { DrawerPrefs.rows(prefs) },
                        { v -> DrawerPrefs.setRows(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_TILE_CORNER, s("settings_v2_drawer_tile_corner"), "dp", 0, 32, 1,
                        {
                            if (DrawerPrefs.followHomeCornerRadius(prefs)) {
                                prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 32)
                            } else DrawerPrefs.drawerTileCornerRadius(prefs)
                        },
                        { v ->
                            if (DrawerPrefs.followHomeCornerRadius(prefs)) {
                                DrawerPrefs.setFollowHomeCornerRadius(prefs, false)
                            }
                            DrawerPrefs.setDrawerTileCornerRadius(prefs, v)
                            callbacks.onSettingsChanged()
                        }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_BACKDROP_OPACITY, s("settings_v2_drawer_backdrop_opacity"), "%",
                        SettingsModel.DRAWER_BACKDROP_OPACITY_MIN, SettingsModel.DRAWER_BACKDROP_OPACITY_MAX,
                        SettingsModel.DRAWER_BACKDROP_OPACITY_STEP,
                        { SettingsModel.drawerBackdropOpacity(prefs) },
                        { v -> SettingsModel.setDrawerBackdropOpacity(prefs, v); callbacks.onSettingsChanged() }
                    ),
                    LivePreviewOverlay.PreviewParam(
                        LivePreviewTarget.DRAWER_BACKDROP_BLUR_RADIUS, s("settings_v2_drawer_backdrop_blur_radius"), "dp",
                        SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MIN, SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MAX, 1,
                        { SettingsModel.drawerBackdropBlurRadius(prefs) },
                        { v -> SettingsModel.setDrawerBackdropBlurRadius(prefs, v); callbacks.onSettingsChanged() }
                    )
                )
                onRollback = {
                    snap.restore(prefs)
                    callbacks.onSettingsChanged()
                }
            }
        }

        val restoreRowId = currentRows.getOrNull(selectedIndex)?.id
        suspendedForPreview = true
        dialog.window?.setWindowAnimations(0)
        dialog.dismiss()
        callbacks.onLaunchLivePreview(isDrawer, params, target, onRollback) { committed ->
            resumeAfterPreview(restoreRowId, committed)
        }
    }

    /** Returns immediately (0ms) to the exact Settings page & row after Live Preview saves or cancels. */
    private fun resumeAfterPreview(restoreRowId: String?, committed: Boolean) {
        suspendedForPreview = false
        if (activity.isFinishing || activity.isDestroyed) return
        Toast.makeText(
            activity,
            if (committed) activity.getString(R.string.gui_s_297)
            else activity.getString(R.string.gui_s_197),
            Toast.LENGTH_SHORT
        ).show()
        refreshPaletteFromPrefs()
        pendingRestoreId = restoreRowId
        rebuildPage()
        PanelMotion.applyInstant(dialog)
        dialog.show()
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.applyChrome()
        runCatching { dialog.refreshWindowCorners() }
        runCatching { applyListBottomInset() }
        dialog.keyController.barrier()
        updateHighlight()
    }

    // ---------- Change / toast helpers ----------

    private fun applyChange() {
        callbacks.onSettingsChanged()
        val paletteChanged = refreshPaletteFromPrefs()
        // Status bar icon mode / theme / global screen corner changes must recolor and
        // reshape the Settings window immediately (not only after Back/reopen).
        dialog.applyChrome()
        runCatching { dialog.refreshWindowCorners() }
        runCatching { applyListBottomInset() }
        if (paletteChanged) {
            pendingRestoreId = currentRows.getOrNull(selectedIndex)?.id
            rebuildPage()
        } else {
            refreshValuesOnly()
        }
    }

    private fun toggleDrawerFollowCorner() {
        DrawerPrefs.setFollowHomeCornerRadius(prefs, !DrawerPrefs.followHomeCornerRadius(prefs))
        applyChange()
    }

    /**
     * Applies the chosen phone type from Settings:
     *  - non-CUSTOM: DeviceTypePolicy writes the type's necessary defaults and turns the
     *    unnecessary paths off;
     *  - CUSTOM: only `device.phoneCategory` is written — every existing setting is kept and
     *    every row/section is unlocked (SHOW_ALL);
     *  - row and section visibility is rebuilt from the same policy and focus returns to this
     *    row (no orphan headers / empty groups; focus indexes derive from the filtered list).
     */
    private fun applyDeviceType(chosen: DeviceType) {
        DeviceTypePolicy.apply(prefs, chosen, DeviceCapabilities.detect(activity))
        // SoftkeyConfig caches `mode`; the policy may auto-apply softkey.mode (QUAD/DUAL).
        softkeyConfig.mode = SoftkeyMode.fromId(prefs.getInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.QUAD.id))
        pendingRestoreId = "device_type"
        callbacks.onSettingsChanged()
        refreshPaletteFromPrefs()
        dialog.applyChrome()
        runCatching { dialog.refreshWindowCorners() }
        runCatching { applyListBottomInset() }
        rebuildPage()
        toastApplied()
    }

    private fun onOff(v: Boolean) = if (v) activity.getString(R.string.gui_s_054) else activity.getString(R.string.gui_s_053)
    private fun toastApplied() = Toast.makeText(activity, activity.getString(R.string.gui_s_185), Toast.LENGTH_SHORT).show()

    private fun applyFontPreset(preset: SettingsModel.FontPreset) {
        SettingsModel.applyFontPreset(prefs, preset)
        callbacks.onSettingsChanged()
        rebuildPage()
        toastApplied()
    }

    // ---------- Color / exact-number dialogs ----------

    private fun openWallBaseColorPicker() {
        KeypadColorEditor(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            title = s("settings_v2_theme_wall_color"),
            initialColor = SettingsModel.wallBaseColor(prefs),
            defaultColor = SettingsModel.DEFAULT_WALL_BASE,
            allowAlpha = false, allowFollowTheme = false,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor
        ) { chosen ->
            if (chosen != 0) {
                SettingsModel.setWallBaseColor(prefs, chosen)
                SettingsModel.setWallSource(prefs, 0)
                applyChange()
            }
        }.show()
    }

    private fun openIconPackPicker() {
        val currentPkg = SettingsModel.iconPack(prefs)
        val sysLabel = s("settings_v2_icon_pack_system")
        // Discover icon packs off the UI thread so low-RAM KYF42 stays jank-free.
        val exec = java.util.concurrent.Executors.newSingleThreadExecutor()
        exec.execute {
            val found = runCatching { zes.grh.core.icon.IconPack.discover(activity) }.getOrDefault(emptyList())
            exec.shutdown()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) return@runOnUiThread
                val pkgs = listOf("") + found.map { it.first }
                val labels = listOf(sysLabel) + found.map { it.second }
                val curIdx = pkgs.indexOf(currentPkg).coerceAtLeast(0)
                OptionPickerPopup(
                    activity = activity, keyConfig = keyConfig, prefs = prefs,
                    title = s("settings_v2_icon_pack"),
                    options = labels,
                    initialIndex = curIdx,
                    surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor,
                    onDismiss = {
                        dialog.keyController.barrier()
                        updateHighlight()
                    }
                ) { chosen ->
                    SettingsModel.setIconPack(prefs, pkgs.getOrElse(chosen) { "" })
                    callbacks.onIconCacheAction(false)
                    applyChange()
                }.show()
            }
        }
    }

    private fun accentIsDarkSurface(): Boolean = DialogFocus.isDarkSurface(surfaceColor)

    /** Row value: localized preset name + the accent hex effective on this App UI surface. */
    private fun accentSummary(): String {
        val hex = SettingsModel.accentHex(UiAccent.effective(prefs, accentIsDarkSurface()))
        return "${s(SettingsModel.accentNameKey(prefs))} · $hex"
    }

    /**
     * MD2 accent picker: the eight named Cobalt/Pixel-style presets (with swatches for the
     * active polarity) plus the existing custom RGB picker. Selecting a preset persists its
     * paired Light/Dark accents and applies immediately; cancel writes nothing.
     */
    private fun openAccentPicker() {
        val dark = accentIsDarkSurface()
        val names = UiAccent.PRESETS.map { s(it.nameKey) }
        val options = names + s("settings_v2_custom")
        val customIndex = UiAccent.PRESETS.size
        val current = UiAccent.selectedPreset(prefs)
        val swatches = IntArray(options.size) { i ->
            if (i < UiAccent.PRESETS.size) {
                val preset = UiAccent.PRESETS[i]
                if (dark) preset.dark else preset.light
            } else {
                UiAccent.effective(prefs, dark)
            }
        }
        OptionPickerPopup(
            activity = activity, keyConfig = keyConfig, prefs = prefs,
            title = s("settings_v2_theme_accent"),
            options = options,
            initialIndex = if (current >= 0) current else customIndex,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor,
            swatchColors = swatches,
            onDismiss = {
                dialog.keyController.barrier()
                updateHighlight()
            }
        ) { chosen ->
            if (chosen in UiAccent.PRESETS.indices) {
                UiAccent.setPreset(prefs, chosen)
                applyChange()
            } else {
                openCustomAccentPicker()
            }
        }.show()
    }

    /** Existing custom accent capability, kept as the "Custom" item in the preset picker. */
    private fun openCustomAccentPicker() {
        KeypadColorEditor(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            title = s("settings_v2_theme_accent"),
            initialColor = UiAccent.light(prefs),
            defaultColor = UiAccent.DEFAULT_LIGHT,
            allowAlpha = false, allowFollowTheme = false,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor
        ) { chosen ->
            if (chosen != 0) { UiAccent.setAccent(prefs, chosen); applyChange() }
        }.show()
    }

    private fun openSoftkeyBgPicker() {
        KeypadColorEditor(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            title = s("settings_v2_softkey_bg_color"),
            initialColor = softkeyConfig.bgColor,
            defaultColor = surfaceColor,
            allowAlpha = false, allowFollowTheme = true,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor
        ) { chosen ->
            softkeyConfig.bgColor = chosen
            softkeyConfig.save()
            dialog.applyChrome()
            applyChange()
        }.show()
    }

    private fun openFocusColorPicker(title: String, textColor: Boolean) {
        val initial = if (textColor) focusConfig.focusTextColor else focusConfig.focusColor
        KeypadColorEditor(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            title = title,
            initialColor = initial,
            defaultColor = if (textColor) (if (initial == 0) inkColor else initial) else accentColor,
            allowAlpha = false, allowFollowTheme = true,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor
        ) { chosen ->
            if (textColor) focusConfig.focusTextColor = chosen else focusConfig.focusColor = chosen
            focusConfig.save()
            applyChange()
        }.show()
    }

    private fun openDrawerBackdropColorPicker() {
        KeypadColorEditor(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            title = s("settings_v2_drawer_backdrop_custom_color"),
            initialColor = SettingsModel.drawerBackdropCustomColor(prefs),
            defaultColor = SettingsModel.DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT,
            allowAlpha = false, allowFollowTheme = false,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor
        ) { chosen ->
            SettingsModel.setDrawerBackdropCustomColor(prefs, chosen)
            SettingsModel.setDrawerBackdropColorMode(prefs, SettingsModel.DRAWER_BACKDROP_COLOR_CUSTOM)
            applyChange()
        }.show()
    }

    /**
     * Shared Home / Drawer text-colour picker (same dialog-over-Settings pattern as the
     * KeypadColorEditor pickers above). Every accepted change writes prefs and calls
     * onSettingsChanged so Home repaints live; on close the Settings row refreshes.
     */
    private fun openTextColorPicker(target: TextColorTarget) {
        TextColorPickerScreen(
            activity = activity, prefs = prefs, keyConfig = keyConfig,
            target = target,
            surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor,
            onChanged = { callbacks.onSettingsChanged() },
            onClosed = {
                applyChange()
                dialog.keyController.barrier()
            }
        ).show()
    }

    /**
     * Full-screen MD2 exact integer editor: digits / ↑↓ ±1 / ← backspace / * clear / OK / Back.
     * Pure keypad input (no IME), with the Settings page chrome: 22sp neutral title on the
     * 16dp keyline, a large tabular value, a bound SoftkeyBar and instant page entry. The old
     * key semantics are unchanged: OK applies only a valid value through [onApply]; Back cancels.
     */
    private fun openNumberInput(
        title: String,
        initial: Int,
        min: Int,
        max: Int,
        unit: String,
        note: String? = null,
        format: (Int) -> String,
        onApply: (Int) -> Unit
    ) {
        val dlg = KeypadDialog(activity, keyConfig, prefs)
        val maxDigits = max.toString().length.coerceAtLeast(1)
        val accentText = FullscreenDialogChrome.accentText(accentColor, surfaceColor)
        var buffer = ""
        lateinit var valueTv: TextView
        lateinit var messageTv: TextView

        fun candidate(): Int? = buffer.toIntOrNull()

        fun render() {
            val c = candidate()
            val valueText = when {
                buffer.isEmpty() -> "—"
                c != null && c in min..max -> format(c)
                else -> buffer + unit
            }
            valueTv.text = valueText
            val invalid = buffer.isNotEmpty() && (c == null || c !in min..max)
            messageTv.text = if (invalid) sf("settings_v2_num_dialog_invalid", min, max, unit)
            else sf("settings_v2_num_dialog_range", min, max, unit)
            messageTv.setTextColor(if (invalid) 0xFFFF6B6B.toInt() else ColorUtils.setAlphaComponent(inkColor, 170))
        }

        fun adjust(delta: Int) {
            val base = candidate()?.takeIf { it in min..max } ?: initial.coerceIn(min, max)
            buffer = (base + delta).coerceIn(min, max).toString()
            render()
        }

        fun appendDigit(digit: Int) {
            if (buffer.length >= maxDigits) return
            buffer = (buffer + digit).trimStart('0').ifEmpty { "0" }
            render()
        }

        fun backspace() {
            if (buffer.isNotEmpty()) { buffer = buffer.dropLast(1); render() }
        }

        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { adjust(1); true }
                GarahoKey.DPAD_DOWN -> { adjust(-1); true }
                GarahoKey.DPAD_LEFT -> { backspace(); true }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (key.isDigit) { appendDigit(key.digitValue); return true }
                return when (key) {
                    GarahoKey.STAR -> { buffer = ""; render(); true }
                    GarahoKey.OK -> {
                        val c = candidate()
                        if (c == null || c !in min..max) {
                            render()
                        } else {
                            onApply(c)
                            dlg.dismiss()
                        }
                        true
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { dlg.dismiss(); true }
                    else -> false
                }
            }
        }

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat Settings-style header: 22sp neutral title on the shared 16dp keyline.
        root.addView(
            FullscreenDialogChrome.title(activity, title, inkColor) { dp(it) },
            LinearLayout.LayoutParams(-1, -2)
        )
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        if (!note.isNullOrBlank()) {
            content.addView(TextView(activity).apply {
                text = note
                textSize = UiTypography.VALUE_SP
                setTextColor(ColorUtils.setAlphaComponent(inkColor, 190))
                typeface = FontManager.current
                setLineSpacing(0f, 1.15f)
                setPadding(dp(16), dp(4), dp(16), dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        content.addView(TextView(activity).apply {
            text = sf("settings_v2_num_dialog_current", format(initial))
            textSize = UiTypography.VALUE_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 200))
            typeface = FontManager.current
            minimumHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }, LinearLayout.LayoutParams(-1, -2))
        valueTv = TextView(activity).apply {
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(accentText)
            typeface = UiTypography.headingFace()
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            setTextIsSelectable(false)
        }
        content.addView(valueTv, LinearLayout.LayoutParams(-1, -2))
        messageTv = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        content.addView(messageTv, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(activity).apply {
            text = s("settings_v2_num_dialog_hint")
            textSize = UiTypography.HINT_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 150))
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, prefs).apply {
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        render()
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surfaceColor)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MENU)
        )
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        PanelMotion.applyInstant(dlg)
        dlg.setOnDismissListener {
            dialog.keyController.barrier()
            updateHighlight()
        }
        dlg.show()
    }

    private fun openScreenCornerRadiusDialog() {
        openNumberInput(
            title = s("settings_v2_screen_corner_radius_dialog_title"),
            initial = SettingsModel.screenCornerRadius(prefs),
            min = SettingsModel.SCREEN_CORNER_MIN,
            max = SettingsModel.SCREEN_CORNER_MAX,
            unit = " dp",
            format = { "$it dp" }
        ) { v ->
            SettingsModel.setScreenCornerRadius(prefs, v)
            applyChange()
        }
    }

    private fun openWindowRadiusDialog() {
        val cur = SettingsModel.effectiveWindowRadius(prefs, DialogCorners.DEFAULT_DP)
        openNumberInput(
            title = s("settings_v2_window_dialog_title"),
            initial = cur,
            min = SettingsModel.WINDOW_RADIUS_MIN,
            max = SettingsModel.WINDOW_RADIUS_MAX,
            unit = " dp",
            format = { SettingsText.windowRadius(activity, it) }
        ) { v ->
            SettingsModel.setWindowRadius(prefs, v)
            applyChange()
        }
    }

    private fun openIconSizeDialog() {
        openNumberInput(
            title = activity.getString(R.string.drawer_icon_size),
            initial = DrawerPrefs.iconSizePct(prefs),
            min = DrawerPrefs.MIN_ICON_SIZE_PCT,
            max = DrawerPrefs.MAX_ICON_SIZE_PCT,
            unit = "%",
            note = null,
            format = { "$it%" }
        ) { v ->
            DrawerPrefs.setIconSizePct(prefs, v)
            applyChange()
        }
    }

    // ---------- Row definitions ----------

    private fun cycleKeyAction(current: String, dir: Int): String {
        val choices = KeyAction.builtInChoices
        val i = choices.indexOf(current).let { if (it < 0) 0 else (it + dir + choices.size) % choices.size }
        return choices[i]
    }

    /** ACTION_OPEN_DOCUMENT → Home.onActivityResult(611) imports the chosen image as wallpaper. */
    private fun launchWallpaperPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { activity.startActivityForResult(intent, WALLPAPER_PICK_REQUEST) }
            .onFailure {
                Toast.makeText(activity, s("settings_v2_wall_picker_unavailable"), Toast.LENGTH_SHORT).show()
            }
    }

    /** Select a wallpaper source; choosing "custom image" (2) immediately opens the file picker. */
    private fun chooseWallpaper(next: Int) {
        SettingsModel.setWallSource(prefs, next)
        applyChange()
        if (next == SettingsModel.WALL_MAX) launchWallpaperPicker()
    }

    private fun buildRowBuilders(): Map<String, () -> SettingRow> {
        val m = LinkedHashMap<String, () -> SettingRow>()
        val deviceInput = DeviceInputConfig(prefs)
        val profiles = OemProfile.values().toList()
        val softModes = SoftkeyMode.values().toList()
        val softStyles = SoftkeyDisplayStyle.values().toList()
        val backend = OemSoftkeyBridge.detectedBackend(activity, dialog.window)
        // Every previewable row is routed strictly by its explicit row ID via LivePreviewTarget.fromRowId,
        // never by a shared zero-argument closure or positional index.
        val homePreview: (() -> Unit)? = null
        val layerPreview: (() -> Unit)? = null
        val drawerPreview: (() -> Unit)? = null

        fun add(id: String, build: () -> SettingRow) {
            m[id] = {
                val raw = build()
                val target = LivePreviewTarget.fromRowId(raw.id)
                if (target != null) raw.copy(livePreviewLauncher = { launchLivePreviewFor(target) })
                else raw
            }
        }

        fun toggle(
            id: String, title: String, get: () -> Boolean, set: (Boolean) -> Unit,
            preview: (() -> Unit)? = null, after: () -> Unit = { applyChange() }, pinnable: Boolean = true
        ) {
            add(id) {
                SettingRow(
                    id = id, title = title,
                    valueProvider = { onOff(get()) },
                    onStep = { set(!get()); after() },
                    onOk = { set(!get()); after() },
                    livePreviewLauncher = preview,
                    pinnable = pinnable,
                    okAct = OkAct.TOGGLE
                )
            }
        }

        fun intRow(
            id: String, title: String, get: () -> Int, set: (Int) -> Unit,
            min: Int, max: Int, step: Int = 1, unit: String = "",
            preview: (() -> Unit)? = null, after: () -> Unit = { applyChange() },
            onOk: (() -> Unit)? = null, pinnable: Boolean = true
        ) {
            add(id) {
                val stepBy: (Int) -> Unit = { dir -> set((get() + dir * step).coerceIn(min, max)); after() }
                SettingRow(
                    id = id, title = title,
                    valueProvider = { "${get()}$unit" },
                    onStep = stepBy,
                    onOk = onOk ?: { stepBy(1) },
                    livePreviewLauncher = preview,
                    pinnable = pinnable,
                    okAct = if (onOk == null) OkAct.STEP else OkAct.EDIT
                )
            }
        }

        fun action(id: String, title: String, value: (() -> String)? = null, pinnable: Boolean = true, onOk: () -> Unit) {
            add(id) {
                SettingRow(
                    id = id, title = title,
                    valueProvider = { value?.invoke() ?: "" },
                    onOk = onOk, pinnable = pinnable, okAct = OkAct.OPEN
                )
            }
        }

        fun <T> nextOf(list: List<T>, current: T, dir: Int): T {
            val i = list.indexOf(current).let { if (it < 0) 0 else it }
            return list[((i + dir) % list.size + list.size) % list.size]
        }

        fun rootRow(entry: SettingsModel.RootEntry, summary: () -> String = { "" }) {
            add(entry.rootRowId) {
                SettingRow(
                    id = entry.rootRowId, title = s(entry.titleRes), badge = entry.key,
                    valueProvider = summary,
                    onOk = { pushPage(entry.pageId) },
                    pinnable = false, okAct = OkAct.OPEN
                )
            }
        }

        // ----- Root: 8 concise categories mapped explicitly by pageId (zero positional drift) -----
        fun rootSummary(pageId: String): () -> String = when (pageId) {
            "appearance" -> ({ SettingsText.themeLabel(activity, SettingsModel.theme(prefs)) })
            "motion" -> ({ if (focusConfig.lowPerfMode) activity.getString(R.string.gui_s_266) else activity.getString(R.string.gui_s_303) })
            "layout" -> ({ "${prefs.getInt("cols", 3).coerceIn(1, 8)}×${prefs.getInt("rows", 4).coerceIn(1, 8)}" })
            "drawer" -> ({ if (DrawerPrefs.isListMode(prefs)) activity.getString(R.string.gui_s_072) else activity.getString(R.string.gui_s_241) })
            "widgets" -> ({ "${focusConfig.bgOpacity}%/${focusConfig.fgOpacity}%" })
            "notifications_controls" -> ({
                if (SettingsModel.notifPanelMode(prefs) == NotificationPanelLauncher.MODE_KYOCERA_OEM)
                    activity.getString(R.string.gui_s_255)
                else activity.getString(R.string.gui_s_302)
            })
            "keys" -> ({ SettingsText.oemProfile(activity, keyConfig.profile) })
            "system_backup" -> ({
                if (SettingsModel.advancedCustomizationEnabled(prefs)) activity.getString(R.string.gui_s_209)
                else activity.getString(R.string.gui_s_212)
            })
            else -> ({ "" })
        }
        for (entry in SettingsModel.ROOTS) {
            rootRow(entry, rootSummary(entry.pageId))
        }

        // ----- 1 外观与主题 -----
        add("theme_style") {
            SettingRow("theme_style", s("settings_v2_theme_style"),
                valueProvider = { SettingsText.themeLabel(activity, SettingsModel.theme(prefs)) },
                onStep = { dir -> SettingsModel.nextTheme(prefs, dir); applyChange() },
                onOk = { SettingsModel.nextTheme(prefs, 1); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = {
                    ThemePolicy.orderedThemes.map { SettingsText.themeLabel(activity, it) }
                },
                choiceIndex = { ThemePolicy.orderedThemes.indexOf(SettingsModel.theme(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    val old = SettingsModel.theme(prefs)
                    val nt = ThemePolicy.orderedThemes.getOrElse(i) { ThemePolicy.FLAT }
                    SettingsModel.setTheme(prefs, nt)
                    ThemeStateGuard.switchTheme(prefs, focusConfig, old, nt)
                    applyChange()
                })
        }
        add("theme_dark") {
            SettingRow("theme_dark", s("settings_v2_theme_home_polarity"),
                valueProvider = { SettingsText.darkModeLabel(activity, SettingsModel.darkMode(prefs)) },
                onStep = { dir -> SettingsModel.nextDarkMode(prefs, dir); applyChange() },
                onOk = { SettingsModel.nextDarkMode(prefs, 1); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = {
                    (SettingsModel.DARK_MIN..SettingsModel.DARK_MAX).map { SettingsText.darkModeLabel(activity, it) }
                },
                choiceIndex = { SettingsModel.darkMode(prefs) },
                onChoose = { i -> SettingsModel.setDarkMode(prefs, i); applyChange() })
        }
        add("app_theme_dark") {
            // In Follow-Home background mode the App-UI light/dark value is masked by the
            // desktop backdrop, so changing App-UI polarity switches backdrop mode to solid
            // ("Follow app light/dark") immediately; the backdrop mode row below stays explicit.
            val ensureAppPolarityVisible: () -> Unit = {
                if (zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)) {
                    zes.grh.core.theme.InternalBackdropPolicy.setMode(
                        prefs, zes.grh.core.theme.InternalBackdropPolicy.MODE_SOLID
                    )
                    zes.grh.core.theme.BackdropBlurCache.invalidate()
                    pendingRestoreId = "app_theme_dark"
                }
            }
            SettingRow("app_theme_dark", s("settings_v2_theme_app_polarity"),
                valueProvider = {
                    if (zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs))
                        s("settings_v2_backdrop_mode_follow_home")
                    else SettingsText.darkModeLabel(activity, SettingsModel.appDarkMode(prefs))
                },
                onStep = { dir ->
                    SettingsModel.nextAppDarkMode(prefs, dir)
                    ensureAppPolarityVisible()
                    applyChange()
                },
                onOk = {
                    SettingsModel.nextAppDarkMode(prefs, 1)
                    ensureAppPolarityVisible()
                    applyChange()
                },
                okAct = OkAct.STEP,
                choiceLabels = {
                    (SettingsModel.DARK_MIN..SettingsModel.DARK_MAX).map { SettingsText.darkModeLabel(activity, it) }
                },
                choiceIndex = { SettingsModel.appDarkMode(prefs) },
                onChoose = { i ->
                    SettingsModel.setAppDarkMode(prefs, i)
                    ensureAppPolarityVisible()
                    applyChange()
                })
        }
        add("home_text_color") {
            SettingRow("home_text_color", s("settings_v2_home_text_color"),
                valueProvider = { SettingsText.homeTextColorSummary(activity, prefs) },
                onStep = { dir -> TextColorPolicy.stepHomeQuickMode(prefs, dir); applyChange() },
                onOk = { openTextColorPicker(TextColorTarget.HOME) },
                okAct = OkAct.EDIT)
        }
        add("ui_backdrop_mode") {
            val labels = zes.grh.core.theme.InternalBackdropPolicy.MODE_LABEL_KEYS
            val applyBackdropMode: (Int) -> Unit = { mode ->
                zes.grh.core.theme.InternalBackdropPolicy.setMode(prefs, mode)
                zes.grh.core.theme.BackdropBlurCache.invalidate()
                pendingRestoreId = "ui_backdrop_mode"
                refreshPaletteFromPrefs()
                rebuildPage()
                callbacks.onSettingsChanged()
            }
            SettingRow("ui_backdrop_mode", s("settings_v2_ui_backdrop_mode"),
                valueProvider = { s(labels[zes.grh.core.theme.InternalBackdropPolicy.mode(prefs)]) },
                onStep = { dir ->
                    val next = zes.grh.core.theme.InternalBackdropPolicy.nextMode(prefs, dir)
                    applyBackdropMode(next)
                },
                onOk = {
                    val next = zes.grh.core.theme.InternalBackdropPolicy.nextMode(prefs, 1)
                    applyBackdropMode(next)
                },
                okAct = OkAct.STEP,
                choiceLabels = { labels.map { s(it) } },
                choiceIndex = { zes.grh.core.theme.InternalBackdropPolicy.mode(prefs) },
                onChoose = { i -> applyBackdropMode(i) })
        }
        intRow("ui_backdrop_blur", s("settings_v2_ui_backdrop_blur"),
            { zes.grh.core.theme.InternalBackdropPolicy.blurPercent(prefs) },
            { v ->
                zes.grh.core.theme.InternalBackdropPolicy.setBlurPercent(prefs, v)
                zes.grh.core.theme.BackdropBlurCache.invalidate()
                refreshPaletteFromPrefs()
            },
            zes.grh.core.theme.InternalBackdropPolicy.BLUR_MIN,
            zes.grh.core.theme.InternalBackdropPolicy.BLUR_MAX,
            step = zes.grh.core.theme.InternalBackdropPolicy.BLUR_STEP,
            unit = "%")
        add("ui_backdrop_text_color") {
            val labels = zes.grh.core.theme.InternalBackdropPolicy.TEXT_COLOR_LABEL_KEYS
            val applyTextColor: (Int) -> Unit = { mode ->
                zes.grh.core.theme.InternalBackdropPolicy.setTextColorMode(prefs, mode)
                pendingRestoreId = "ui_backdrop_text_color"
                refreshPaletteFromPrefs()
                rebuildPage()
                callbacks.onSettingsChanged()
            }
            SettingRow("ui_backdrop_text_color", s("settings_v2_ui_backdrop_text_color"),
                valueProvider = { s(labels[zes.grh.core.theme.InternalBackdropPolicy.textColorMode(prefs)]) },
                onStep = { dir ->
                    val next = zes.grh.core.theme.InternalBackdropPolicy.nextTextColorMode(prefs, dir)
                    applyTextColor(next)
                },
                onOk = {
                    val next = zes.grh.core.theme.InternalBackdropPolicy.nextTextColorMode(prefs, 1)
                    applyTextColor(next)
                },
                okAct = OkAct.STEP,
                choiceLabels = { labels.map { s(it) } },
                choiceIndex = { zes.grh.core.theme.InternalBackdropPolicy.textColorMode(prefs) },
                onChoose = { i -> applyTextColor(i) })
        }
        add("ui_screen_orientation") {
            val labels = zes.grh.core.systembars.OrientationPolicyHelper.LABEL_KEYS
            val applyOrientation: (Int) -> Unit = { mode ->
                zes.grh.core.systembars.OrientationPolicyHelper.write(prefs, mode)
                zes.grh.core.systembars.OrientationPolicyHelper.apply(activity, prefs)
                // Prevent a slow display rotation from letting a held D-pad repeat double-step.
                dialog.keyController.barrier()
                zes.grh.core.theme.BackdropBlurCache.invalidate()
                applyChange()
            }
            SettingRow("ui_screen_orientation", s("settings_v2_screen_orientation"),
                valueProvider = { s(zes.grh.core.systembars.OrientationPolicyHelper.labelKeyFor(
                    zes.grh.core.systembars.OrientationPolicyHelper.read(prefs)
                )) },
                onStep = { dir ->
                    val next = zes.grh.core.systembars.OrientationPolicyHelper.next(prefs, dir)
                    applyOrientation(next)
                },
                onOk = {
                    val next = zes.grh.core.systembars.OrientationPolicyHelper.next(prefs, 1)
                    applyOrientation(next)
                },
                okAct = OkAct.STEP,
                choiceLabels = { labels.map { s(it) } },
                choiceIndex = { zes.grh.core.systembars.OrientationPolicyHelper.read(prefs) },
                onChoose = { i -> applyOrientation(i) })
        }
        add("theme_accent") {
            val lightHex = SettingsModel.accentHex(UiAccent.light(prefs))
            val darkHex = SettingsModel.accentHex(UiAccent.effective(prefs, dark = true))
            SettingRow("theme_accent", s("settings_v2_theme_accent"),
                note = "${s("settings_v2_dark_light")} $lightHex · ${s("settings_v2_dark_dark")} $darkHex",
                valueProvider = { accentSummary() },
                onStep = { dir -> SettingsModel.nextAccent(prefs, dir); applyChange() },
                onOk = { openAccentPicker() },
                okAct = OkAct.EDIT)
        }
        add("theme_wall") {
            SettingRow("theme_wall", s("settings_v2_theme_wall"),
                valueProvider = { SettingsText.wallSourceLabel(activity, SettingsModel.wallSource(prefs)) },
                onStep = { dir ->
                    val cur = SettingsModel.wallSource(prefs)
                    chooseWallpaper((cur + dir + 3) % 3)
                },
                onOk = {
                    val cur = SettingsModel.wallSource(prefs)
                    if (cur == SettingsModel.WALL_MAX) launchWallpaperPicker()
                    else chooseWallpaper(cur + 1)
                },
                okAct = OkAct.STEP,
                choiceLabels = {
                    (SettingsModel.WALL_MIN..SettingsModel.WALL_MAX).map { SettingsText.wallSourceLabel(activity, it) }
                },
                choiceIndex = { SettingsModel.wallSource(prefs) },
                onChoose = { i -> chooseWallpaper(i) })
        }
        add("theme_wall_color") {
            SettingRow("theme_wall_color", s("settings_v2_theme_wall_color"),
                valueProvider = { SettingsModel.accentHex(SettingsModel.wallBaseColor(prefs)) },
                onOk = { openWallBaseColorPicker() },
                okAct = OkAct.EDIT)
        }
        add("icon_pack") {
            SettingRow("icon_pack", s("settings_v2_icon_pack"),
                valueProvider = {
                    val pkg = SettingsModel.iconPack(prefs)
                    if (pkg.isEmpty()) s("settings_v2_icon_pack_system") else pkg.substringAfterLast('.')
                },
                onOk = { openIconPackPicker() },
                okAct = OkAct.OPEN)
        }
        toggle("icon_uniform", s("settings_v2_icon_uniform"),
            { SettingsModel.iconUniform(prefs) },
            { SettingsModel.setIconUniform(prefs, it); callbacks.onIconCacheAction(false) })
        add("icon_shape") {
            SettingRow("icon_shape", s("settings_v2_icon_shape"),
                valueProvider = { s(SettingsModel.ICON_SHAPE_LABEL_KEYS[SettingsModel.iconShape(prefs)]) },
                onStep = { dir -> SettingsModel.nextIconShape(prefs, dir); callbacks.onIconCacheAction(false); applyChange() },
                onOk = { SettingsModel.nextIconShape(prefs, 1); callbacks.onIconCacheAction(false); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { SettingsModel.ICON_SHAPE_LABEL_KEYS.map { s(it) } },
                choiceIndex = { SettingsModel.iconShape(prefs) },
                onChoose = { i -> SettingsModel.setIconShape(prefs, i); callbacks.onIconCacheAction(false); applyChange() })
        }
        intRow("icon_corner", s("settings_v2_icon_corner"),
            { SettingsModel.iconCorner(prefs) },
            { SettingsModel.setIconCorner(prefs, it); callbacks.onIconCacheAction(false) },
            SettingsModel.ICON_CORNER_MIN, SettingsModel.ICON_CORNER_MAX, step = 2, unit = "%")
        intRow("theme_wall_dim", s("settings_v2_theme_wall_dim"), { SettingsModel.wallDim(prefs) },
            { SettingsModel.setWallDim(prefs, it) }, 0, 100, step = 5, unit = "%")
        add("theme_backdrop_tone") {
            val labels = BackdropScrimPolicy.MODE_LABEL_KEYS
            SettingRow("theme_backdrop_tone", s("settings_v2_theme_backdrop_tone"),
                valueProvider = { s(labels[BackdropScrimPolicy.tone(prefs)]) },
                onStep = { dir -> BackdropScrimPolicy.nextTone(prefs, dir); applyChange() },
                onOk = { BackdropScrimPolicy.nextTone(prefs, 1); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { labels.map { s(it) } },
                choiceIndex = { BackdropScrimPolicy.tone(prefs) },
                onChoose = { i -> BackdropScrimPolicy.setTone(prefs, i); applyChange() })
        }
        add("theme_wall_blur") {
            SettingRow("theme_wall_blur", s("settings_v2_theme_wall_blur"),
                // Clarify that wallpaper blur only takes effect under the Glass theme.
                note = s("settings_v2_theme_wall_blur_note"),
                valueProvider = { onOff(SettingsModel.wallBlur(prefs)) },
                onStep = { SettingsModel.setWallBlur(prefs, !SettingsModel.wallBlur(prefs)); applyChange() },
                onOk = { SettingsModel.setWallBlur(prefs, !SettingsModel.wallBlur(prefs)); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        intRow("theme_wall_blur_radius", s("settings_v2_theme_wall_blur_radius"),
            { SettingsModel.wallBlurRadius(prefs) },
            { SettingsModel.setWallBlurRadius(prefs, it) },
            SettingsModel.BLUR_RADIUS_MIN, SettingsModel.BLUR_RADIUS_MAX, unit = "dp")
        action("theme_wall_reset", s("settings_v2_theme_wall_reset")) {
            SettingsModel.resetWallpaperToSystem(prefs)
            applyChange()
            toastApplied()
        }
        action("theme_wall_system_picker", s("settings_v2_theme_wall_system_picker")) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                .onFailure {
                    Toast.makeText(activity, s("settings_v2_wall_picker_unavailable"), Toast.LENGTH_SHORT).show()
                }
        }
        action("theme_restore_current", s("settings_v2_theme_restore_current")) {
            ThemeStateGuard.resetThemeToDefaults(prefs, focusConfig, SettingsModel.theme(prefs))
            pendingRestoreId = "theme_restore_current"
            callbacks.onSettingsChanged()
            refreshPaletteFromPrefs()
            dialog.applyChrome()
            runCatching { dialog.refreshWindowCorners() }
            runCatching { applyListBottomInset() }
            rebuildPage()
            toastApplied()
        }
        toggle("screen_corner_enabled", s("settings_v2_screen_corner_enabled"),
            { SettingsModel.screenCornerEnabled(prefs) },
            { SettingsModel.setScreenCornerEnabled(prefs, it) })
        add("screen_corner_radius") {
            SettingRow("screen_corner_radius", s("settings_v2_screen_corner_radius"),
                valueProvider = { "${SettingsModel.screenCornerRadius(prefs)} dp" },
                onStep = { dir ->
                    SettingsModel.setScreenCornerRadius(prefs, SettingsModel.screenCornerRadius(prefs) + dir)
                    applyChange()
                    updateHighlight()
                },
                onOk = { openScreenCornerRadiusDialog() },
                okAct = OkAct.EDIT)
        }
        add("window_radius") {
            SettingRow("window_radius", s("settings_v2_window_radius"),
                valueProvider = {
                    SettingsText.windowRadius(
                        activity,
                        SettingsModel.effectiveWindowRadius(prefs, DialogCorners.DEFAULT_DP)
                    )
                },
                onStep = { dir ->
                    val cur = SettingsModel.effectiveWindowRadius(prefs, DialogCorners.DEFAULT_DP)
                    SettingsModel.setWindowRadius(prefs, cur + dir)
                    applyChange()
                    updateHighlight()
                },
                onOk = { openWindowRadiusDialog() },
                okAct = OkAct.EDIT)
        }
        action("open_theme", activity.getString(R.string.gui_s_311)) {
            callbacks.onOpenThemeEditor()
        }

        // ----- 2 桌面布局 -----
        fun cycleGridPreset(dir: Int) {
            val presets = listOf(3 to 3, 3 to 4, 4 to 5, 4 to 6)
            val cur = prefs.getInt("cols", 3).coerceIn(1, 8) to prefs.getInt("rows", 4).coerceIn(1, 8)
            val idx = presets.indexOf(cur).let { if (it < 0) 1 else (it + dir + presets.size) % presets.size }
            val (c, r) = presets[idx]
            prefs.edit().putInt("cols", c).putInt("rows", r).apply()
            callbacks.onApplyGridColsRows(c, r)
            refreshValuesOnly()
        }
        fun stepCols(dir: Int) {
            val v = SettingsModel.step(prefs.getInt("cols", 3).coerceIn(1, 8), dir, 1, 8)
            prefs.edit().putInt("cols", v).apply()
            callbacks.onApplyGridColsRows(v, prefs.getInt("rows", 4).coerceIn(1, 8))
            refreshValuesOnly()
        }
        fun stepRows(dir: Int) {
            val v = SettingsModel.step(prefs.getInt("rows", 4).coerceIn(1, 8), dir, 1, 8)
            prefs.edit().putInt("rows", v).apply()
            callbacks.onApplyGridColsRows(prefs.getInt("cols", 3).coerceIn(1, 8), v)
            refreshValuesOnly()
        }
        fun stepAllMargins(dir: Int) {
            val base = SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT)
            SettingsModel.setAllMargins(prefs, SettingsModel.step(base, dir, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX))
            applyChange()
        }

        add("grid_preset") {
            SettingRow("grid_preset", activity.getString(R.string.gui_s_242),
                valueProvider = { "${prefs.getInt("cols", 3).coerceIn(1, 8)}×${prefs.getInt("rows", 4).coerceIn(1, 8)}" },
                onStep = { dir -> cycleGridPreset(dir) },
                onOk = { cycleGridPreset(1) },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("grid_cols") {
            SettingRow("grid_cols", activity.getString(R.string.gui_s_201),
                valueProvider = { "${prefs.getInt("cols", 3).coerceIn(1, 8)}" },
                onStep = { dir -> stepCols(dir) },
                onOk = { stepCols(1) },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("grid_rows") {
            SettingRow("grid_rows", activity.getString(R.string.gui_s_296),
                valueProvider = { "${prefs.getInt("rows", 4).coerceIn(1, 8)}" },
                onStep = { dir -> stepRows(dir) },
                onOk = { stepRows(1) },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("grid_aspect") {
            SettingRow("grid_aspect", s("settings_v2_grid_aspect"),
                valueProvider = { SettingsText.gridAspect(activity, SettingsModel.gridAspect(prefs)) },
                onStep = { dir -> SettingsModel.nextGridAspect(prefs, dir); applyChange() },
                onOk = { SettingsModel.nextGridAspect(prefs, 1); applyChange() },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP,
                choiceLabels = { listOf(SettingsText.gridAspect(activity, 0), SettingsText.gridAspect(activity, 1)) },
                choiceIndex = { SettingsModel.gridAspect(prefs) },
                onChoose = { i -> SettingsModel.setGridAspect(prefs, i); applyChange() })
        }
        add("home_scroll_direction") {
            // 桌面滚动方向: left/down = infinite downward (default), right = infinite rightward.
            SettingRow("home_scroll_direction", s("scroll_axis_home_direction"),
                valueProvider = {
                    if (ScrollAxisPolicy.homeHorizontal(prefs)) s("scroll_axis_right") else s("scroll_axis_down")
                },
                onStep = { dir ->
                    ScrollAxisPolicy.setHomeHorizontal(prefs, dir > 0)
                    applyChange()
                },
                onOk = {
                    ScrollAxisPolicy.toggleHomeHorizontal(prefs)
                    applyChange()
                },
                okAct = OkAct.TOGGLE)
        }
        add("grid_gap") {
            SettingRow("grid_gap", activity.getString(R.string.gui_s_313),
                valueProvider = {
                    val gx = SettingsModel.gapX(prefs); val gy = SettingsModel.gapY(prefs)
                    if (gx == gy) "${gx}dp" else "$gx/$gy dp"
                },
                onStep = { dir ->
                    SettingsModel.setBothGaps(prefs, SettingsModel.step(SettingsModel.gapX(prefs), dir, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                onOk = {
                    SettingsModel.setBothGaps(prefs, SettingsModel.step(SettingsModel.gapX(prefs), 1, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("gap_linked") {
            SettingRow("gap_linked", s("settings_v2_gap_linked"),
                valueProvider = { onOff(SettingsModel.gapLinked(prefs)) },
                onStep = { SettingsModel.setGapsLinked(prefs, !SettingsModel.gapLinked(prefs)); applyChange() },
                onOk = { SettingsModel.setGapsLinked(prefs, !SettingsModel.gapLinked(prefs)); applyChange() },
                livePreviewLauncher = homePreview, okAct = OkAct.TOGGLE)
        }
        add("gap_x") {
            SettingRow("gap_x", s("settings_v2_gap_x"),
                valueProvider = { "${SettingsModel.gapX(prefs)}dp" },
                onStep = { dir ->
                    SettingsModel.setGapX(prefs, SettingsModel.step(SettingsModel.gapX(prefs), dir, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                onOk = {
                    SettingsModel.setGapX(prefs, SettingsModel.step(SettingsModel.gapX(prefs), 1, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("gap_y") {
            SettingRow("gap_y", s("settings_v2_gap_y"),
                valueProvider = { "${SettingsModel.gapY(prefs)}dp" },
                onStep = { dir ->
                    SettingsModel.setGapY(prefs, SettingsModel.step(SettingsModel.gapY(prefs), dir, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                onOk = {
                    SettingsModel.setGapY(prefs, SettingsModel.step(SettingsModel.gapY(prefs), 1, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX))
                    applyChange()
                },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        add("grid_margin") {
            SettingRow("grid_margin", activity.getString(R.string.gui_s_279),
                valueProvider = {
                    if (SettingsModel.marginsEqual(prefs)) "${SettingsModel.margin(prefs, SettingsModel.MarginSide.LEFT)}dp"
                    else s("settings_v2_custom")
                },
                onStep = { dir -> stepAllMargins(dir) },
                onOk = { stepAllMargins(1) },
                livePreviewLauncher = homePreview, okAct = OkAct.STEP)
        }
        for (side in SettingsModel.MarginSide.values()) {
            val id = "margin_${side.name.lowercase()}"
            add(id) {
                SettingRow(id, s("settings_v2_margin_${side.name.lowercase()}"),
                    valueProvider = { "${SettingsModel.margin(prefs, side)}dp" },
                    onStep = { dir ->
                        SettingsModel.setMargin(prefs, side, SettingsModel.step(SettingsModel.margin(prefs, side), dir, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX))
                        applyChange()
                    },
                    onOk = {
                        SettingsModel.setMargin(prefs, side, SettingsModel.step(SettingsModel.margin(prefs, side), 1, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX))
                        applyChange()
                    },
                    livePreviewLauncher = homePreview, okAct = OkAct.STEP)
            }
        }
        add("status_bar_hide") {
            SettingRow(
                id = "status_bar_hide",
                title = s("settings_v2_status_bar_hide"),
                valueProvider = { onOff(SettingsModel.statusBarHidden(prefs)) },
                onStep = {
                    SettingsModel.setStatusBarHidden(prefs, !SettingsModel.statusBarHidden(prefs))
                    dialog.applyChrome()
                    applyChange()
                },
                onOk = {
                    SettingsModel.setStatusBarHidden(prefs, !SettingsModel.statusBarHidden(prefs))
                    dialog.applyChrome()
                    applyChange()
                },
                okAct = OkAct.TOGGLE
            )
        }
        intRow("grid_radius", activity.getString(R.string.gui_s_312),
            { prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 28) },
            { prefs.edit().putInt("visual.radius", it).apply() }, 0, 28, unit = "dp", preview = homePreview)
        intRow("board_bounce", s("settings_v2_board_bounce"),
            { prefs.getInt("board.bounce", 60).coerceIn(0, 100) },
            { prefs.edit().putInt("board.bounce", it).apply() }, 0, 100, step = 5, unit = "%")
        toggle("grid_stretch", activity.getString(R.string.gui_s_304),
            { prefs.getBoolean("stretch", FactoryDefaults.HOME_STRETCH) }, { prefs.edit().putBoolean("stretch", it).apply() })
        toggle("grid_lock", activity.getString(R.string.gui_s_262),
            { prefs.getBoolean("locked", false) }, { prefs.edit().putBoolean("locked", it).apply() })
        action("home_preset_clock", activity.getString(R.string.gui_s_187)) {
            callbacks.onApplyHomePreset(HomeLayoutPreset.CLOCK_FIRST); toastApplied()
        }
        action("home_preset_app", activity.getString(R.string.gui_s_186)) {
            callbacks.onApplyHomePreset(HomeLayoutPreset.APP_FIRST); toastApplied()
        }
        action("home_preset_info", activity.getString(R.string.gui_s_188)) {
            callbacks.onApplyHomePreset(HomeLayoutPreset.INFO_FIRST); toastApplied()
        }
        action("home_preset_minimal", activity.getString(R.string.gui_s_189)) {
            callbacks.onApplyHomePreset(HomeLayoutPreset.MINIMAL_TRANSPARENT); toastApplied()
        }

        // ----- 3 磁贴与小组件 -----
        fun cycleLayerPreset(dir: Int) {
            val presets = TileLayerPreset.values()
            val bg = focusConfig.bgOpacity
            val idx = presets.indexOfFirst {
                (it == TileLayerPreset.FULL_TILE && bg == 100) ||
                    (it == TileLayerPreset.TRANSLUCENT_TILE && bg == 55) ||
                    (it == TileLayerPreset.TRANSPARENT_BACKGROUND && bg == 0)
            }.let { if (it < 0) 0 else (it + dir + presets.size) % presets.size }
            focusConfig.applyLayerPreset(presets[idx])
            applyChange()
        }
        add("layer_preset") {
            SettingRow("layer_preset", activity.getString(R.string.gui_s_316),
                valueProvider = { "${focusConfig.bgOpacity}%/${focusConfig.fgOpacity}%" },
                onStep = { dir -> cycleLayerPreset(dir) },
                onOk = { cycleLayerPreset(1) },
                livePreviewLauncher = layerPreview, okAct = OkAct.STEP)
        }
        intRow("bg_opacity", activity.getString(R.string.gui_s_192),
            { focusConfig.bgOpacity }, { focusConfig.bgOpacity = it; focusConfig.save() },
            0, 100, step = 5, unit = "%", preview = layerPreview)
        intRow("fg_opacity", activity.getString(R.string.gui_s_234),
            { focusConfig.fgOpacity }, { focusConfig.fgOpacity = it; focusConfig.save() },
            10, 100, step = 5, unit = "%", preview = layerPreview)
        toggle("text_shadow", activity.getString(R.string.gui_s_309),
            { focusConfig.textShadow }, { focusConfig.textShadow = it; focusConfig.save() }, preview = layerPreview)
        toggle("text_stroke", activity.getString(R.string.gui_s_306),
            { focusConfig.textStroke }, { focusConfig.textStroke = it; focusConfig.save() }, preview = layerPreview)
        toggle("icon_shadow", activity.getString(R.string.gui_s_248),
            { focusConfig.iconShadow }, { focusConfig.iconShadow = it; focusConfig.save() }, preview = layerPreview)
        toggle("hide_icons", activity.getString(R.string.gui_s_244),
            { focusConfig.hideIconsGlobal }, { focusConfig.hideIconsGlobal = it; focusConfig.save() }, preview = layerPreview)
        toggle("show_labels", activity.getString(R.string.gui_s_299),
            { prefs.getBoolean("visual.labels", true) }, { prefs.edit().putBoolean("visual.labels", it).apply() })

        add("focus_style") {
            val styles = FocusVisualStyle.values().toList()
            SettingRow("focus_style", activity.getString(R.string.gui_s_232),
                valueProvider = { SettingsText.focusVisualStyle(activity, focusConfig.focusStyle) },
                onStep = { dir -> focusConfig.focusStyle = nextOf(styles, focusConfig.focusStyle, dir); focusConfig.save(); applyChange() },
                onOk = { focusConfig.focusStyle = nextOf(styles, focusConfig.focusStyle, 1); focusConfig.save(); applyChange() },
                livePreviewLauncher = layerPreview, okAct = OkAct.STEP)
        }
        add("focus_color") {
            val title = activity.getString(R.string.gui_s_225)
            SettingRow("focus_color", title,
                valueProvider = { if (focusConfig.focusColor == 0) activity.getString(R.string.gui_s_310) else MaskColorPicker.formatHex(focusConfig.focusColor) },
                onOk = { openFocusColorPicker(title, textColor = false) },
                okAct = OkAct.EDIT)
        }
        intRow("focus_width", activity.getString(R.string.gui_s_231),
            { focusConfig.focusStrokeDp }, { focusConfig.focusStrokeDp = it; focusConfig.save() },
            1, 8, unit = "dp", preview = layerPreview)
        intRow("focus_opacity", s("settings_v2_focus_opacity"),
            { focusConfig.focusOpacity }, { focusConfig.focusOpacity = it; focusConfig.save() },
            10, 100, step = 5, unit = "%", preview = layerPreview)
        add("focus_radius") {
            SettingRow("focus_radius", s("settings_v2_focus_radius"),
                valueProvider = { if (focusConfig.focusRadiusDp < 0) s("settings_v2_focus_radius_follow") else "${focusConfig.focusRadiusDp}dp" },
                onStep = { dir -> focusConfig.focusRadiusDp = SettingsModel.step(focusConfig.focusRadiusDp, dir, -1, 32); focusConfig.save(); applyChange() },
                onOk = { focusConfig.focusRadiusDp = SettingsModel.step(focusConfig.focusRadiusDp, 1, -1, 32); focusConfig.save(); applyChange() },
                livePreviewLauncher = layerPreview, okAct = OkAct.STEP)
        }
        intRow("focus_scale", s("settings_v2_focus_scale"),
            { focusConfig.focusScalePercent }, { focusConfig.focusScalePercent = it; focusConfig.save() },
            100, 115, unit = "%", preview = layerPreview)
        toggle("focus_shadow", s("settings_v2_focus_shadow"),
            { focusConfig.focusShadow }, { focusConfig.focusShadow = it; focusConfig.save() }, preview = layerPreview)
        add("focus_text_color") {
            val title = s("settings_v2_focus_text_color")
            SettingRow("focus_text_color", title,
                valueProvider = { if (focusConfig.focusTextColor == 0) s("settings_v2_focus_text_color_auto") else MaskColorPicker.formatHex(focusConfig.focusTextColor) },
                onOk = { openFocusColorPicker(title, textColor = true) },
                okAct = OkAct.EDIT)
        }
        add("focus_anim") {
            val anims = FocusMoveAnim.values().toList()
            SettingRow("focus_anim", activity.getString(R.string.gui_s_228),
                valueProvider = { SettingsText.focusMoveAnim(activity, focusConfig.focusMoveAnim) },
                onStep = { dir -> focusConfig.focusMoveAnim = nextOf(anims, focusConfig.focusMoveAnim, dir); focusConfig.save(); applyChange() },
                onOk = { focusConfig.focusMoveAnim = nextOf(anims, focusConfig.focusMoveAnim, 1); focusConfig.save(); applyChange() },
                livePreviewLauncher = layerPreview, okAct = OkAct.STEP)
        }
        intRow("focus_ms", activity.getString(R.string.gui_s_226),
            { focusConfig.focusAnimDurationMs }, { focusConfig.focusAnimDurationMs = it; focusConfig.save() },
            50, 500, step = 10, unit = "ms", preview = layerPreview)
        toggle("focus_reveal", activity.getString(R.string.gui_s_227),
            { focusConfig.focusInfoReveal }, { focusConfig.focusInfoReveal = it; focusConfig.save() })
        add("focus_reveal_pos") {
            val modes = FocusRevealPlacement.values().toList()
            SettingRow("focus_reveal_pos", activity.getString(R.string.gui_s_293),
                valueProvider = { SettingsText.focusRevealPlacement(activity, focusConfig.focusRevealPlacement) },
                onStep = { dir -> focusConfig.focusRevealPlacement = nextOf(modes, focusConfig.focusRevealPlacement, dir); focusConfig.save(); applyChange() },
                onOk = { focusConfig.focusRevealPlacement = nextOf(modes, focusConfig.focusRevealPlacement, 1); focusConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        toggle("boundary_wrap", activity.getString(R.string.gui_s_194),
            { focusConfig.wrapRowEdges }, { focusConfig.wrapRowEdges = it; focusConfig.save() })
        add("move_mode") {
            val modes = MovePlacementMode.values().toList()
            SettingRow("move_mode", activity.getString(R.string.gui_s_314),
                valueProvider = { SettingsText.movePlacementMode(activity, focusConfig.movePlacementMode) },
                onStep = { dir -> focusConfig.movePlacementMode = nextOf(modes, focusConfig.movePlacementMode, dir); focusConfig.save(); applyChange() },
                onOk = { focusConfig.movePlacementMode = nextOf(modes, focusConfig.movePlacementMode, 1); focusConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        action("open_clock", activity.getString(R.string.gui_s_198)) { callbacks.onOpenClockEditor() }
        action("open_cal", activity.getString(R.string.gui_s_196)) { callbacks.onOpenCalendarSettings() }
        action("open_wx", activity.getString(R.string.gui_s_323)) { callbacks.onOpenWeatherSettings() }
        action("open_alarm", activity.getString(R.string.gui_s_182)) { callbacks.onOpenAlarmSettings() }

        // ----- 4 应用抽屉 -----
        add("drawer_mode") {
            SettingRow("drawer_mode", activity.getString(R.string.gui_s_211),
                valueProvider = { if (DrawerPrefs.isListMode(prefs)) activity.getString(R.string.gui_s_072) else activity.getString(R.string.gui_s_241) },
                onStep = { DrawerPrefs.setListMode(prefs, !DrawerPrefs.isListMode(prefs)); applyChange() },
                onOk = { DrawerPrefs.setListMode(prefs, !DrawerPrefs.isListMode(prefs)); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_icon_size") {
            SettingRow("drawer_icon_size", activity.getString(R.string.drawer_icon_size),
                valueProvider = { "${DrawerPrefs.iconSizePct(prefs)}%" },
                onStep = { dir -> DrawerPrefs.setIconSizePct(prefs, DrawerPrefs.iconSizePct(prefs) + dir * 5); applyChange() },
                onOk = { openIconSizeDialog() },
                livePreviewLauncher = drawerPreview, okAct = OkAct.EDIT)
        }
        toggle("drawer_show_badges", activity.getString(R.string.show_shortcut_indicators),
            { focusConfig.showNumericBadges }, { focusConfig.showNumericBadges = it; focusConfig.save() })
        add("drawer_hide_hint") {
            SettingRow("drawer_hide_hint", activity.getString(R.string.drawer_hide_hint),
                // Row title is "Show drawer top hint"; the stored pref is the inverse ("hide").
                valueProvider = { onOff(!DrawerPrefs.hideTopHint(prefs)) },
                onStep = { DrawerPrefs.setHideTopHint(prefs, !DrawerPrefs.hideTopHint(prefs)); applyChange() },
                onOk = { DrawerPrefs.setHideTopHint(prefs, !DrawerPrefs.hideTopHint(prefs)); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        intRow("drawer_cols", activity.getString(R.string.gui_s_218),
            { DrawerPrefs.cols(prefs).coerceIn(2, 6) }, { DrawerPrefs.setCols(prefs, it) }, 2, 6,
            preview = drawerPreview)
        intRow("drawer_rows", activity.getString(R.string.gui_s_219),
            { DrawerPrefs.rows(prefs).coerceIn(3, 8) }, { DrawerPrefs.setRows(prefs, it) }, 3, 8,
            preview = drawerPreview)
        add("drawer_scroll_direction") {
            // 应用抽屉滚动方向: independent from the Home axis toggle.
            SettingRow("drawer_scroll_direction", s("scroll_axis_drawer_direction"),
                valueProvider = {
                    if (ScrollAxisPolicy.drawerHorizontal(prefs)) s("scroll_axis_right") else s("scroll_axis_down")
                },
                onStep = { dir ->
                    ScrollAxisPolicy.setDrawerHorizontal(prefs, dir > 0)
                    applyChange()
                },
                onOk = {
                    ScrollAxisPolicy.toggleDrawerHorizontal(prefs)
                    applyChange()
                },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_sort") {
            SettingRow("drawer_sort", activity.getString(R.string.gui_s_301),
                valueProvider = { if (DrawerPrefs.sortMode(prefs) == 0) activity.getString(R.string.gui_s_285) else activity.getString(R.string.gui_s_235) },
                onStep = { DrawerPrefs.setSortMode(prefs, if (DrawerPrefs.sortMode(prefs) == 0) 1 else 0); applyChange() },
                onOk = { DrawerPrefs.setSortMode(prefs, if (DrawerPrefs.sortMode(prefs) == 0) 1 else 0); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_cn_mode") {
            SettingRow("drawer_cn_mode", activity.getString(R.string.gui_s_195),
                valueProvider = { if (DrawerPrefs.cnKanaMode(prefs) == 0) activity.getString(R.string.gui_s_253) else activity.getString(R.string.gui_s_270) },
                onStep = { prefs.edit().putInt(DrawerPrefs.KEY_CN_MODE, if (DrawerPrefs.cnKanaMode(prefs) == 0) 1 else 0).apply(); applyChange() },
                onOk = { prefs.edit().putInt(DrawerPrefs.KEY_CN_MODE, if (DrawerPrefs.cnKanaMode(prefs) == 0) 1 else 0).apply(); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_jp_mode") {
            SettingRow("drawer_jp_mode", activity.getString(R.string.gui_s_252),
                valueProvider = {
                    when (DrawerPrefs.jpSortMode(prefs)) {
                        1 -> activity.getString(R.string.gui_s_256)
                        2 -> activity.getString(R.string.gui_s_239)
                        else -> activity.getString(R.string.gui_s_240)
                    }
                },
                onStep = { dir -> prefs.edit().putInt(DrawerPrefs.KEY_JP_MODE, (DrawerPrefs.jpSortMode(prefs) + dir + 3) % 3).apply(); applyChange() },
                onOk = { prefs.edit().putInt(DrawerPrefs.KEY_JP_MODE, (DrawerPrefs.jpSortMode(prefs) + 1 + 3) % 3).apply(); applyChange() },
                okAct = OkAct.STEP)
        }
        add("drawer_digits") {
            SettingRow("drawer_digits", activity.getString(R.string.gui_s_214),
                valueProvider = { if (DrawerPrefs.digitsTop(prefs)) activity.getString(R.string.gui_s_315) else activity.getString(R.string.gui_s_193) },
                onStep = { prefs.edit().putBoolean(DrawerPrefs.KEY_DIGITS_TOP, !DrawerPrefs.digitsTop(prefs)).apply(); applyChange() },
                onOk = { prefs.edit().putBoolean(DrawerPrefs.KEY_DIGITS_TOP, !DrawerPrefs.digitsTop(prefs)).apply(); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_hidden_apps") {
            SettingRow("drawer_hidden_apps", s("settings_v2_drawer_hidden_apps"),
                valueProvider = { sf("settings_v2_hidden_count", hiddenAppCount()) },
                onOk = { callbacks.onOpenHiddenApps() },
                okAct = OkAct.OPEN)
        }
        add("drawer_text_color") {
            SettingRow("drawer_text_color", s("settings_v2_drawer_text_color"),
                valueProvider = { SettingsText.drawerTextColorSummary(activity, prefs) },
                onStep = { dir -> TextColorPolicy.stepDrawerQuickMode(prefs, dir); applyChange() },
                onOk = { openTextColorPicker(TextColorTarget.DRAWER) },
                okAct = OkAct.EDIT)
        }
        add("drawer_backdrop_opacity") {
            SettingRow("drawer_backdrop_opacity", s("settings_v2_drawer_backdrop_opacity"),
                valueProvider = { "${SettingsModel.drawerBackdropOpacity(prefs)}%" },
                onStep = { dir ->
                    SettingsModel.setDrawerBackdropOpacity(prefs, SettingsModel.step(
                        SettingsModel.drawerBackdropOpacity(prefs), dir,
                        SettingsModel.DRAWER_BACKDROP_OPACITY_MIN, SettingsModel.DRAWER_BACKDROP_OPACITY_MAX,
                        SettingsModel.DRAWER_BACKDROP_OPACITY_STEP
                    ))
                    applyChange()
                },
                onOk = {
                    openNumberInput(
                        title = s("settings_v2_drawer_backdrop_opacity"),
                        initial = SettingsModel.drawerBackdropOpacity(prefs),
                        min = SettingsModel.DRAWER_BACKDROP_OPACITY_MIN,
                        max = SettingsModel.DRAWER_BACKDROP_OPACITY_MAX,
                        unit = "%",
                        note = null,
                        format = { "$it%" }
                    ) { v -> SettingsModel.setDrawerBackdropOpacity(prefs, v); applyChange() }
                },
                livePreviewLauncher = drawerPreview, okAct = OkAct.EDIT)
        }
        add("drawer_backdrop_blur") {
            SettingRow("drawer_backdrop_blur", s("settings_v2_drawer_backdrop_blur"),
                valueProvider = { onOff(SettingsModel.drawerBackdropBlur(prefs)) },
                onStep = {
                    SettingsModel.setDrawerBackdropBlur(prefs, !SettingsModel.drawerBackdropBlur(prefs))
                    applyChange()
                },
                onOk = {
                    SettingsModel.setDrawerBackdropBlur(prefs, !SettingsModel.drawerBackdropBlur(prefs))
                    applyChange()
                },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_backdrop_blur_radius") {
            SettingRow("drawer_backdrop_blur_radius", s("settings_v2_drawer_backdrop_blur_radius"),
                valueProvider = { "${SettingsModel.drawerBackdropBlurRadius(prefs)}dp" },
                onStep = { dir ->
                    SettingsModel.setDrawerBackdropBlurRadius(prefs, SettingsModel.step(
                        SettingsModel.drawerBackdropBlurRadius(prefs), dir,
                        SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MIN,
                        SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MAX
                    ))
                    applyChange()
                },
                onOk = {
                    openNumberInput(
                        title = s("settings_v2_drawer_backdrop_blur_radius"),
                        initial = SettingsModel.drawerBackdropBlurRadius(prefs),
                        min = SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MIN,
                        max = SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MAX,
                        unit = "dp",
                        note = null,
                        format = { "$it dp" }
                    ) { v -> SettingsModel.setDrawerBackdropBlurRadius(prefs, v); applyChange() }
                },
                livePreviewLauncher = drawerPreview, okAct = OkAct.EDIT)
        }
        add("drawer_backdrop_color_mode") {
            SettingRow("drawer_backdrop_color_mode", s("settings_v2_drawer_backdrop_color_mode"),
                valueProvider = { SettingsText.drawerBackdropColorMode(activity, SettingsModel.drawerBackdropColorMode(prefs)) },
                onStep = { dir -> SettingsModel.nextDrawerBackdropColorMode(prefs, dir); applyChange() },
                onOk = { SettingsModel.nextDrawerBackdropColorMode(prefs, 1); applyChange() },
                livePreviewLauncher = drawerPreview, okAct = OkAct.STEP)
        }
        add("drawer_backdrop_custom_color") {
            SettingRow("drawer_backdrop_custom_color", s("settings_v2_drawer_backdrop_custom_color"),
                valueProvider = { SettingsModel.accentHex(SettingsModel.drawerBackdropCustomColor(prefs)) },
                onOk = { openDrawerBackdropColorPicker() },
                okAct = OkAct.EDIT)
        }

        // ----- 5 图标与字体 -----
        action("open_icons", activity.getString(R.string.gui_s_247)) { callbacks.onOpenIconEditor() }
        action("open_fonts", activity.getString(R.string.gui_s_238)) { callbacks.onOpenFontEditor() }
        action("font_preset_standard", s("settings_v2_font_preset_standard")) { applyFontPreset(SettingsModel.FontPreset.STANDARD) }
        action("font_preset_compact", activity.getString(R.string.gui_s_307)) { applyFontPreset(SettingsModel.FontPreset.COMPACT) }
        action("font_preset_large", activity.getString(R.string.gui_s_308)) { applyFontPreset(SettingsModel.FontPreset.LARGE) }

        fun fontRow(index: Int, title: String) {
            val key = SettingsModel.FONT_KEYS[index]
            add(key) {
                SettingRow(key, title,
                    valueProvider = { "${SettingsModel.fontSize(prefs, index)}sp" },
                    onStep = { dir ->
                        SettingsModel.setFontSize(prefs, index, SettingsModel.step(SettingsModel.fontSize(prefs, index), dir, SettingsModel.FONT_SIZE_MIN, SettingsModel.FONT_SIZE_MAX))
                        applyChange()
                    },
                    onOk = {
                        SettingsModel.setFontSize(prefs, index, SettingsModel.step(SettingsModel.fontSize(prefs, index), 1, SettingsModel.FONT_SIZE_MIN, SettingsModel.FONT_SIZE_MAX))
                        applyChange()
                    },
                    okAct = OkAct.STEP)
            }
        }
        fontRow(0, activity.getString(R.string.gui_s_170))
        fontRow(1, activity.getString(R.string.gui_s_171))
        fontRow(2, activity.getString(R.string.gui_s_172))
        fontRow(3, activity.getString(R.string.gui_s_174))
        fontRow(4, activity.getString(R.string.gui_s_175))
        fontRow(5, activity.getString(R.string.gui_s_176))
        fontRow(6, activity.getString(R.string.gui_s_177))
        fontRow(7, activity.getString(R.string.gui_s_178))
        fontRow(8, activity.getString(R.string.gui_s_179))

        // ----- 6 按键与底栏 -----
        fun toggleBarEngine() {
            if (softkeyConfig.engine == SoftkeyBarEngine.APP_CUSTOM) {
                if (backend != OemSoftkeyBackend.NONE) {
                    softkeyConfig.engine = SoftkeyBarEngine.OEM_NATIVE
                    softkeyConfig.save()
                } else {
                    Toast.makeText(activity, activity.getString(R.string.softkey_oem_unsupported), Toast.LENGTH_SHORT).show()
                    return
                }
            } else {
                softkeyConfig.engine = SoftkeyBarEngine.APP_CUSTOM
                softkeyConfig.save()
            }
            dialog.applyChrome()
            callbacks.onSettingsChanged()
            refreshValuesOnly()
        }
        fun stepSoftkeyMode(dir: Int) {
            softkeyConfig.mode = nextOf(softModes, softkeyConfig.mode, dir)
            softkeyConfig.save()
            dialog.applyChrome()
            applyChange()
        }
        fun stepSoftkeyStyle(dir: Int) {
            softkeyConfig.displayStyle = nextOf(softStyles, softkeyConfig.displayStyle, dir)
            softkeyConfig.save()
            dialog.applyChrome()
            applyChange()
        }
        val softkeyAfter: () -> Unit = { softkeyConfig.save(); dialog.applyChrome(); applyChange() }

        add("softkey_bar_engine") {
            SettingRow("softkey_bar_engine", activity.getString(R.string.softkey_bar_engine),
                valueProvider = {
                    val eff = OemSoftkeyBridge.effectiveEngine(activity, softkeyConfig, dialog.window)
                    if (eff == SoftkeyBarEngine.OEM_NATIVE) activity.getString(R.string.softkey_engine_oem)
                    else activity.getString(R.string.softkey_engine_custom)
                },
                onStep = { _ -> toggleBarEngine() },
                onOk = { toggleBarEngine() },
                okAct = OkAct.TOGGLE)
        }
        add("softkey_oem_status") {
            SettingRow("softkey_oem_status", activity.getString(R.string.gui_s_275),
                valueProvider = {
                    if (backend != OemSoftkeyBackend.NONE) backend.label
                    else activity.getString(R.string.gui_s_321)
                },
                pinnable = false, chevron = false, okAct = OkAct.NONE)
        }
        toggle("softkey_auto_hide_nav", activity.getString(R.string.softkey_auto_hide_sys_nav),
            { softkeyConfig.autoHideSystemNavInCustom },
            { softkeyConfig.autoHideSystemNavInCustom = it; softkeyConfig.save() },
            after = { dialog.applyChrome(); applyChange() })
        add("softkey_mode") {
            SettingRow("softkey_mode", activity.getString(R.string.gui_s_207),
                valueProvider = { SettingsText.softkeyMode(activity, softkeyConfig.mode) },
                onStep = { dir -> stepSoftkeyMode(dir) },
                onOk = { stepSoftkeyMode(1) },
                okAct = OkAct.STEP)
        }
        add("softkey_style") {
            SettingRow("softkey_style", s("settings_v2_softkey_style"),
                valueProvider = { SettingsText.softkeyDisplayStyle(activity, softkeyConfig.displayStyle) },
                onStep = { dir -> stepSoftkeyStyle(dir) },
                onOk = { stepSoftkeyStyle(1) },
                okAct = OkAct.STEP)
        }
        intRow("softkey_height", s("settings_v2_softkey_height"),
            { softkeyConfig.heightDp }, { softkeyConfig.heightDp = it }, 28, 64, unit = "dp",
            after = softkeyAfter)
        intRow("softkey_bg_opacity", s("settings_v2_softkey_bg_opacity"),
            { softkeyConfig.bgOpacity }, { softkeyConfig.bgOpacity = it }, 0, 100, step = 5, unit = "%",
            after = softkeyAfter)
        intRow("softkey_font_size", s("settings_v2_softkey_font_size"),
            { softkeyConfig.fontSizeSp }, { softkeyConfig.fontSizeSp = it }, 9, 18, unit = "sp",
            after = softkeyAfter)
        add("softkey_bg_color") {
            SettingRow("softkey_bg_color", s("settings_v2_softkey_bg_color"),
                valueProvider = { if (softkeyConfig.bgColor == 0) activity.getString(R.string.gui_s_310) else MaskColorPicker.formatHex(softkeyConfig.bgColor) },
                onOk = { openSoftkeyBgPicker() },
                okAct = OkAct.EDIT)
        }
        toggle("softkey_bold_center", s("settings_v2_softkey_bold_center"),
            { softkeyConfig.boldCenter }, { softkeyConfig.boldCenter = it; softkeyConfig.save() },
            after = { dialog.applyChrome(); applyChange() })
        intRow("softkey_divider", s("settings_v2_softkey_divider"),
            { softkeyConfig.dividerWidthDp }, { softkeyConfig.dividerWidthDp = it }, 0, 3, unit = "dp",
            after = softkeyAfter)
        toggle("softkey_hide_def", activity.getString(R.string.gui_s_245),
            { softkeyConfig.hideOnHomeCompletely }, { softkeyConfig.hideOnHomeCompletely = it; softkeyConfig.save() })
        toggle("softkey_auto_hide_idle", s("settings_v2_softkey_auto_hide_idle"),
            { softkeyConfig.hideOnHomeByDefault }, { softkeyConfig.hideOnHomeByDefault = it; softkeyConfig.save() })

        add("oem_profile") {
            SettingRow("oem_profile", activity.getString(R.string.gui_s_274),
                valueProvider = { SettingsText.oemProfile(activity, keyConfig.profile) },
                onStep = { dir -> keyConfig.profile = nextOf(profiles, keyConfig.profile, dir); keyConfig.save(); applyChange() },
                onOk = { keyConfig.profile = nextOf(profiles, keyConfig.profile, 1); keyConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        toggle("sb_swap", activity.getString(R.string.gui_s_305),
            { keyConfig.statusBarSwap }, { keyConfig.statusBarSwap = it; keyConfig.save() })
        add("notif_panel") {
            SettingRow("notif_panel", s("settings_v2_notif_panel"),
                valueProvider = {
                    if (SettingsModel.notifPanelMode(prefs) == SettingsModel.NOTIF_MODE_KYOCERA_OEM)
                        s("settings_v2_notif_kyocera") else s("settings_v2_notif_android")
                },
                onStep = { dir -> NotificationPanelLauncher.nextMode(prefs, dir); refreshValuesOnly() },
                onOk = { SettingsModel.toggleNotifPanelMode(prefs); refreshValuesOnly() },
                okAct = OkAct.TOGGLE,
                choiceLabels = { listOf(s("settings_v2_notif_android"), s("settings_v2_notif_kyocera")) },
                choiceIndex = { SettingsModel.notifPanelMode(prefs) },
                onChoose = { i -> SettingsModel.setNotifPanelMode(prefs, i); refreshValuesOnly() })
        }
        add("notif_panel_status") {
            SettingRow("notif_panel_status", s("settings_v2_notif_panel_status"),
                valueProvider = {
                    if (kyoceraNotifAvailable()) s("settings_v2_notif_available")
                    else s("settings_v2_notif_unavailable")
                },
                pinnable = false, chevron = false, okAct = OkAct.NONE)
        }
        add("key_default_left") {
            SettingRow("key_default_left", s("settings_v2_key_default_left"),
                valueProvider = { SettingsText.keyActionLabel(activity, keyConfig.defaultLeftAction) },
                onStep = { dir -> keyConfig.defaultLeftAction = cycleKeyAction(keyConfig.defaultLeftAction, dir); keyConfig.save(); applyChange() },
                onOk = { keyConfig.defaultLeftAction = cycleKeyAction(keyConfig.defaultLeftAction, 1); keyConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        add("key_default_right") {
            SettingRow("key_default_right", s("settings_v2_key_default_right"),
                valueProvider = { SettingsText.keyActionLabel(activity, keyConfig.defaultRightAction) },
                onStep = { dir -> keyConfig.defaultRightAction = cycleKeyAction(keyConfig.defaultRightAction, dir); keyConfig.save(); applyChange() },
                onOk = { keyConfig.defaultRightAction = cycleKeyAction(keyConfig.defaultRightAction, 1); keyConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        action("key_learn_guided", s("settings_v2_key_learn_guided")) { callbacks.onOpenKeyLearning(null) }
        action("key_learn_lt", activity.getString(R.string.gui_s_258)) { callbacks.onOpenKeyLearning(GarahoKey.SOFT_LEFT_TOP) }
        action("key_learn_rt", activity.getString(R.string.gui_s_260)) { callbacks.onOpenKeyLearning(GarahoKey.SOFT_RIGHT_TOP) }
        action("key_learn_l", activity.getString(R.string.gui_s_257)) { callbacks.onOpenKeyLearning(GarahoKey.SOFT_LEFT_BOTTOM) }
        action("key_learn_r", activity.getString(R.string.gui_s_259)) { callbacks.onOpenKeyLearning(GarahoKey.SOFT_RIGHT_BOTTOM) }
        action("key_learn_clear", s("settings_v2_key_learn_clear")) { callbacks.onOpenKeyLearning(GarahoKey.BACK) }
        action("key_tester", activity.getString(R.string.gui_s_261)) {
            KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor).show()
        }
        action("key_export", activity.getString(R.string.gui_s_222)) {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("35Garaho Keys", keyConfig.exportJson()))
            Toast.makeText(activity, activity.getString(R.string.gui_s_205), Toast.LENGTH_SHORT).show()
        }
        action("key_import", activity.getString(R.string.gui_s_249)) {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val raw = cm?.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString().orEmpty()
            val ok = keyConfig.importJson(raw)
            if (ok) { callbacks.onSettingsChanged(); rebuildPage() }
            Toast.makeText(activity, if (ok) activity.getString(R.string.gui_s_250) else activity.getString(R.string.gui_s_251), Toast.LENGTH_SHORT).show()
        }
        action("key_reset", activity.getString(R.string.gui_s_291)) {
            keyConfig.resetDefaults(); callbacks.onSettingsChanged(); rebuildPage(); toastApplied()
        }

        val keyTimingAfter: () -> Unit = { keyConfig.save(); refreshValuesOnly() }
        intRow("key_long_ms", activity.getString(R.string.gui_s_265),
            { keyConfig.longPressMs }, { keyConfig.longPressMs = it }, 220, 1500, step = 30, unit = "ms",
            after = keyTimingAfter)
        intRow("key_debounce", activity.getString(R.string.gui_s_210),
            { keyConfig.debounceMs }, { keyConfig.debounceMs = it }, 0, 200, step = 5, unit = "ms",
            after = keyTimingAfter)
        intRow("key_double_ms", s("settings_v2_key_double_ms"),
            { keyConfig.doublePressMs }, { keyConfig.doublePressMs = it }, 150, 600, step = 10, unit = "ms",
            after = keyTimingAfter)
        intRow("key_repeat_init", s("settings_v2_key_repeat_init"),
            { keyConfig.repeatInitialMs }, { keyConfig.repeatInitialMs = it }, 150, 900, step = 10, unit = "ms",
            after = keyTimingAfter)
        intRow("key_repeat_rate", s("settings_v2_key_repeat_rate"),
            { keyConfig.repeatIntervalMs }, { keyConfig.repeatIntervalMs = it }, 45, 350, step = 5, unit = "ms",
            after = keyTimingAfter)
        toggle("key_repeat_accel", s("settings_v2_key_repeat_accel"),
            { keyConfig.repeatAccel }, { keyConfig.repeatAccel = it; keyConfig.save() }, after = keyTimingAfter)
        toggle("key_sound", s("settings_v2_key_sound"),
            { keyConfig.keySound }, { keyConfig.keySound = it; keyConfig.save() }, after = keyTimingAfter)
        toggle("key_vibrate", s("settings_v2_key_vibrate"),
            { keyConfig.keyVibrate }, { keyConfig.keyVibrate = it; keyConfig.save() }, after = keyTimingAfter)

        toggle("num_badges", activity.getString(R.string.show_shortcut_indicators),
            { focusConfig.showNumericBadges }, { focusConfig.showNumericBadges = it; focusConfig.save() })
        add("num_badge_style") {
            val badgeStyles = zes.grh.core.grid.ShortcutBadgeStyle.values().toList()
            SettingRow("num_badge_style", s("settings_v2_num_badge_style"),
                valueProvider = { SettingsText.shortcutBadgeStyle(activity, focusConfig.badgeStyle) },
                onStep = { dir ->
                    focusConfig.badgeStyle = nextOf(badgeStyles, focusConfig.badgeStyle, dir)
                    focusConfig.save(); applyChange()
                },
                onOk = {
                    focusConfig.badgeStyle = nextOf(badgeStyles, focusConfig.badgeStyle, 1)
                    focusConfig.save(); applyChange()
                },
                okAct = OkAct.STEP,
                choiceLabels = { badgeStyles.map { SettingsText.shortcutBadgeStyle(activity, it) } },
                choiceIndex = { badgeStyles.indexOf(focusConfig.badgeStyle).coerceAtLeast(0) },
                onChoose = { i ->
                    focusConfig.badgeStyle = badgeStyles.getOrElse(i) { zes.grh.core.grid.ShortcutBadgeStyle.BLUE }
                    focusConfig.save(); applyChange()
                })
        }
        intRow("music_cover_radius", s("settings_v2_music_cover_radius"),
            { SettingsModel.musicCoverRadius(prefs) },
            { SettingsModel.setMusicCoverRadius(prefs, it) },
            SettingsModel.MUSIC_COVER_RADIUS_MIN, SettingsModel.MUSIC_COVER_RADIUS_MAX, step = 2, unit = "%")
        toggle("keys_shortcut_badges", activity.getString(R.string.show_shortcut_indicators),
            { focusConfig.showNumericBadges }, { focusConfig.showNumericBadges = it; focusConfig.save() })
        toggle("num_direct", activity.getString(R.string.gui_s_213),
            { focusConfig.numericDirectLaunch }, { focusConfig.numericDirectLaunch = it; focusConfig.save() })
        add("num_over12") {
            val modes = LargeGridNumericMode.values().toList()
            SettingRow("num_over12", activity.getString(R.string.gui_s_180),
                valueProvider = { SettingsText.largeGridNumericMode(activity, focusConfig.largeGridNumericMode) },
                onStep = { dir -> focusConfig.largeGridNumericMode = nextOf(modes, focusConfig.largeGridNumericMode, dir); focusConfig.save(); applyChange() },
                onOk = { focusConfig.largeGridNumericMode = nextOf(modes, focusConfig.largeGridNumericMode, 1); focusConfig.save(); applyChange() },
                okAct = OkAct.STEP)
        }
        add("num_badge_pos") {
            SettingRow("num_badge_pos", s("settings_v2_num_badge_pos"),
                valueProvider = { if (focusConfig.badgeTopRight) s("settings_v2_pos_top_right") else s("settings_v2_pos_top_left") },
                onStep = { focusConfig.badgeTopRight = !focusConfig.badgeTopRight; focusConfig.save(); applyChange() },
                onOk = { focusConfig.badgeTopRight = !focusConfig.badgeTopRight; focusConfig.save(); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        intRow("num_badge_size", s("settings_v2_num_badge_size"),
            { focusConfig.badgeSizeSp }, { focusConfig.badgeSizeSp = it; focusConfig.save() }, 8, 16, unit = "sp")
        intRow("num_badge_alpha", s("settings_v2_num_badge_alpha"),
            { focusConfig.badgeOpacity }, { focusConfig.badgeOpacity = it; focusConfig.save() }, 20, 100, step = 5, unit = "%")
        toggle("num_multi_any", s("settings_v2_num_multi_any"),
            { focusConfig.numericMultiCellAny }, { focusConfig.numericMultiCellAny = it; focusConfig.save() })
        toggle("num_home_name_pick", s("settings_v2_num_home_name_pick"),
            { focusConfig.homeNumericNamePick }, { focusConfig.homeNumericNamePick = it; focusConfig.save() })

        // ----- Home-top Hangup action (opt-in; default OFF) -----
        val hangupAdmin = android.content.ComponentName(activity, HangupDeviceAdminReceiver::class.java)
        val hangupDpm = androidx.core.content.ContextCompat.getSystemService(activity, android.app.admin.DevicePolicyManager::class.java)
        fun hangupAdminActive(): Boolean =
            hangupDpm != null && runCatching { hangupDpm.isAdminActive(hangupAdmin) }.getOrDefault(false)
        fun hangupAdminIntent(): android.content.Intent =
            android.content.Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, hangupAdmin)
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    activity.getString(R.string.settings_v2_hangup_prompt_msg))
        fun hangupModeLabel(mode: HangupTopMode): String = activity.getString(when (mode) {
            HangupTopMode.OFF -> R.string.settings_v2_hangup_top_off
            HangupTopMode.SYSTEM_LOCK -> R.string.settings_v2_hangup_top_system
            HangupTopMode.BLACK_SCREEN -> R.string.settings_v2_hangup_top_black
            HangupTopMode.BUILTIN_LOCK -> R.string.settings_v2_hangup_top_builtin
        })
        fun toggleHangupAdmin() {
            if (hangupAdminActive()) {
                runCatching { hangupDpm?.removeActiveAdmin(hangupAdmin) }
            } else {
                runCatching { activity.startActivity(hangupAdminIntent()) }
            }
            refreshValuesOnly()
        }
        add("hangup_top_mode") {
            SettingRow("hangup_top_mode", s("settings_v2_hangup_top_mode"),
                valueProvider = { hangupModeLabel(HangupTopActionPolicy.mode(prefs)) },
                onStep = { dir ->
                    val opts = HangupTopMode.options
                    val cur = HangupTopActionPolicy.mode(prefs)
                    val next = opts[((opts.indexOf(cur).let { if (it < 0) 0 else it } + dir) % opts.size + opts.size) % opts.size]
                    HangupTopActionPolicy.setMode(prefs, next); applyChange()
                },
                onOk = {
                    val opts = HangupTopMode.options
                    val cur = HangupTopActionPolicy.mode(prefs)
                    HangupTopActionPolicy.setMode(prefs, opts[(opts.indexOf(cur).coerceAtLeast(0) + 1) % opts.size]); applyChange()
                },
                okAct = OkAct.STEP,
                choiceLabels = { HangupTopMode.options.map { hangupModeLabel(it) } },
                choiceIndex = { HangupTopMode.options.indexOf(HangupTopActionPolicy.mode(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    HangupTopActionPolicy.setMode(prefs, HangupTopMode.options.getOrElse(i) { HangupTopMode.OFF })
                    applyChange()
                })
        }

        // ----- Multi-device input: 6 operation presets + custom key remapping -----
        val devicePresets = DevicePreset.values().toList()
        // Press-any-key recorder rows. Row ids/titles stay byte-for-byte identical to the old
        // candidate-list rows; OK now opens the full-screen KeyRecorderDialog for the slot.
        fun recorderRow(rowId: String, title: String, slot: KeyRecorderSlot) {
            add(rowId) {
                SettingRow(
                    id = rowId,
                    title = title,
                    valueProvider = {
                        val binding = KeyRecorderStore.readOverride(prefs, slot)
                            ?: KeyRecorderDefaults.slotDefault(slot)
                        KeyRecorderText.bindingLabel(activity, binding)
                    },
                    onOk = {
                        KeyRecorderDialog(
                            activity = activity,
                            keyConfig = keyConfig,
                            prefs = prefs,
                            slot = slot,
                            surfaceColor = surfaceColor,
                            inkColor = inkColor,
                            onFinished = {
                                dialog.keyController.barrier()
                                refreshValuesOnly()
                            }
                        ).show()
                    },
                    okAct = OkAct.EDIT
                )
            }
        }

        // ----- Phone type: conditional classification shared with the setup wizard -----
        // The row list of this page is filtered through the same DeviceTypePolicy matrix, so
        // changing the type immediately hides/unhides rows + section headers (CUSTOM = all).
        val deviceTypes = DeviceType.values().toList()
        add("device_type") {
            val step: (Int) -> Unit = { dir ->
                val cur = deviceTypes.indexOf(DeviceTypePolicy.read(prefs)).let { if (it < 0) 0 else it }
                applyDeviceType(deviceTypes[((cur + dir) % deviceTypes.size + deviceTypes.size) % deviceTypes.size])
            }
            SettingRow(
                "device_type", s("device_type_title"),
                valueProvider = { s(DeviceTypePolicy.read(prefs).labelKey) },
                onStep = step,
                onOk = { step(1) },
                okAct = OkAct.STEP,
                choiceLabels = { deviceTypes.map { s(it.labelKey) } },
                choiceIndex = { deviceTypes.indexOf(DeviceTypePolicy.read(prefs)).coerceAtLeast(0) },
                onChoose = { i -> applyDeviceType(deviceTypes.getOrElse(i) { DeviceType.DEFAULT }) }
            )
        }
        add("device_preset") {
            val step: (Int) -> Unit = { dir ->
                val cur = devicePresets.indexOf(deviceInput.preset).let { if (it < 0) 0 else it }
                deviceInput.preset = devicePresets[((cur + dir) % devicePresets.size + devicePresets.size) % devicePresets.size]
                applyChange()
            }
            SettingRow(
                "device_preset", s("device_input_preset"),
                valueProvider = { s(deviceInput.preset.labelRes) },
                onStep = step,
                onOk = { step(1) },
                okAct = OkAct.STEP,
                choiceLabels = { devicePresets.map { s(it.labelRes) } },
                choiceIndex = { devicePresets.indexOf(deviceInput.preset).coerceAtLeast(0) },
                onChoose = { i -> deviceInput.preset = devicePresets.getOrElse(i) { DevicePreset.DEFAULT }; applyChange() }
            )
        }
        recorderRow("device_remap_soft_left", s("device_input_remap_left"), KeyRecorderSlot.SOFT_LEFT)
        recorderRow("device_remap_soft_right", s("device_input_remap_right"), KeyRecorderSlot.SOFT_RIGHT)
        recorderRow("device_remap_confirm", s("device_input_remap_confirm"), KeyRecorderSlot.CONFIRM)
        recorderRow("device_remap_up", s("device_input_remap_up"), KeyRecorderSlot.UP)
        recorderRow("device_remap_down", s("device_input_remap_down"), KeyRecorderSlot.DOWN)
        recorderRow("device_remap_left", s("device_input_remap_left_key"), KeyRecorderSlot.LEFT)
        recorderRow("device_remap_right", s("device_input_remap_right_key"), KeyRecorderSlot.RIGHT)
        toggle("device_long_ok_menu", s("device_input_long_ok_menu"),
            { deviceInput.longPressOkMenu }, { deviceInput.longPressOkMenu = it })
        toggle("device_single_key_nav", s("device_input_single_key_nav"),
            { deviceInput.singleKeyNav }, { deviceInput.singleKeyNav = it })
        add("device_nav_layout") {
            val layouts = listOf(DeviceInputConfig.LAYOUT_IJKL, DeviceInputConfig.LAYOUT_WASD)
            fun layoutLabel(layout: String): String =
                s(if (layout == DeviceInputConfig.LAYOUT_WASD) "device_input_layout_wasd" else "device_input_layout_ijkl")
            val step: (Int) -> Unit = { dir ->
                val cur = layouts.indexOf(deviceInput.navLayout).coerceAtLeast(0)
                deviceInput.navLayout = layouts[((cur + dir) % layouts.size + layouts.size) % layouts.size]
                applyChange()
            }
            SettingRow(
                "device_nav_layout", s("device_input_nav_layout"),
                valueProvider = { layoutLabel(deviceInput.navLayout) },
                onStep = step,
                onOk = { step(1) },
                okAct = OkAct.STEP,
                choiceLabels = { layouts.map { layoutLabel(it) } },
                choiceIndex = { layouts.indexOf(deviceInput.navLayout).coerceAtLeast(0) },
                onChoose = { i -> deviceInput.navLayout = layouts.getOrElse(i) { DeviceInputConfig.LAYOUT_IJKL }; applyChange() }
            )
        }
        action("device_reset", s("device_input_reset")) {
            deviceInput.resetMappings()
            KeyRecorderStore.resetPreset(prefs)
            refreshValuesOnly(); toastApplied()
        }

        fun callKeyLabel(action: CallKeyAction): String = activity.getString(when (action) {
            CallKeyAction.CALL_LOG -> R.string.settings_v2_call_key_call_log
            CallKeyAction.SYSTEM_DIALER -> R.string.settings_v2_call_key_dialer
            CallKeyAction.OFF -> R.string.settings_v2_call_key_off
        })
        add("call_key_action") {
            SettingRow("call_key_action", s("settings_v2_call_key_action"),
                valueProvider = { callKeyLabel(CallLogLauncher.action(prefs)) },
                onStep = { dir ->
                    val opts = CallKeyAction.options
                    val cur = CallLogLauncher.action(prefs)
                    val next = opts[((opts.indexOf(cur).let { if (it < 0) 0 else it } + dir) % opts.size + opts.size) % opts.size]
                    CallLogLauncher.setAction(prefs, next); applyChange()
                },
                onOk = {
                    val opts = CallKeyAction.options
                    val cur = CallLogLauncher.action(prefs)
                    CallLogLauncher.setAction(prefs, opts[(opts.indexOf(cur).coerceAtLeast(0) + 1) % opts.size]); applyChange()
                },
                okAct = OkAct.STEP,
                choiceLabels = { CallKeyAction.options.map { callKeyLabel(it) } },
                choiceIndex = { CallKeyAction.options.indexOf(CallLogLauncher.action(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    CallLogLauncher.setAction(prefs, CallKeyAction.options.getOrElse(i) { CallKeyAction.CALL_LOG })
                    applyChange()
                })
        }

        // ----- 7 动效与视觉 -----
        val animSuspended: () -> Boolean = { prefs.getBoolean("motion.allOff", false) || focusConfig.lowPerfMode }
        fun animValue(enabled: Boolean): String {
            val base = onOff(enabled)
            return if (enabled && animSuspended()) "$base · ${activity.getString(R.string.drawer_anim_all_off)}" else base
        }
        action("open_motion", activity.getString(R.string.gui_s_184)) { callbacks.onOpenMotionEditor() }
        fun motionChoice(id: String, title: Int, labels: List<Int>, index: () -> Int, save: (Int) -> Unit) {
            val names = labels.map { activity.getString(it) }
            fun select(value: Int) {
                save(value)
                refreshValuesOnly()
            }
            fun step(direction: Int) = select((index() + direction + names.size) % names.size)
            add(id) {
                SettingRow(id, activity.getString(title), valueProvider = { names[index()] },
                    onStep = ::step, onOk = { step(1) }, okAct = OkAct.STEP,
                    choiceLabels = { names }, choiceIndex = index, onChoose = ::select)
            }
        }
        val engines = listOf(R.string.garaho_motion_engine_mask, R.string.garaho_motion_engine_native)
        motionChoice("motion_open_engine_mode", R.string.garaho_motion_open_engine_mode, engines,
            { NativeMotionPolicy.readOpen(prefs).id }) {
            NativeMotionPolicy.select(prefs, true, AppTransitionMode.fromId(it))
        }
        motionChoice("motion_close_engine_mode", R.string.garaho_motion_close_engine_mode, engines,
            { NativeMotionPolicy.readClose(prefs).id }) {
            NativeMotionPolicy.select(prefs, false, AppTransitionMode.fromId(it))
        }
        val sdk = android.os.Build.VERSION.SDK_INT
        val opens = NativeOpenStyle.options(sdk)
        motionChoice("native_open_style", R.string.native_open_style, opens.map { it.title },
            { opens.indexOf(NativeMotionPolicy.openStyle(prefs).supported(sdk)) }) {
            prefs.edit().putInt(NativeMotionPolicy.OPEN_STYLE, opens[it].id).apply()
        }
        motionChoice("native_return_style", R.string.native_return_style, NativeReturnStyle.entries.map { it.title },
            { NativeMotionPolicy.returnStyle(prefs).id }) {
            prefs.edit().putInt(NativeMotionPolicy.RETURN_STYLE, it).apply()
        }
        fun panelChoice(id: String, title: Int, key: String, opening: Boolean) {
            motionChoice(id, title, PanelMotion.Style.entries.map { if (opening) it.enterLabel else it.exitLabel },
                { PanelMotion.selection(prefs, key).id }) {
                prefs.edit().putInt(key, it).apply()
                PanelMotion.applyInstant(dialog)
            }
        }
        panelChoice("panel_open_style", R.string.panel_open_style, PanelMotion.OPEN, true)
        panelChoice("panel_close_style", R.string.panel_close_style, PanelMotion.CLOSE, false)
        toggle("low_perf", activity.getString(R.string.gui_s_267),
            { focusConfig.lowPerfMode }, { focusConfig.lowPerfMode = it; focusConfig.save(); PanelMotion.applyInstant(dialog) })
        toggle("master_no_anim", activity.getString(R.string.gui_s_215),
            { prefs.getBoolean("motion.allOff", false) }, {
                prefs.edit().putBoolean("motion.allOff", it).apply()
                PanelMotion.applyInstant(dialog)
            })
        add("drawer_open_anim") {
            SettingRow("drawer_open_anim", activity.getString(R.string.drawer_open_anim),
                valueProvider = {
                    val on = DrawerPrefs.openAnimEnabled(prefs)
                    val base = onOff(on)
                    if (on && !DrawerPrefs.shouldAnimateOpen(prefs)) "$base · ${activity.getString(R.string.drawer_anim_all_off)}" else base
                },
                onStep = { val v = !DrawerPrefs.openAnimEnabled(prefs); DrawerPrefs.setOpenAnimEnabled(prefs, v); applyChange() },
                onOk = { val v = !DrawerPrefs.openAnimEnabled(prefs); DrawerPrefs.setOpenAnimEnabled(prefs, v); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_close_anim") {
            SettingRow("drawer_close_anim", activity.getString(R.string.drawer_close_anim),
                valueProvider = {
                    val on = DrawerPrefs.closeAnimEnabled(prefs)
                    val base = onOff(on)
                    if (on && !DrawerPrefs.shouldAnimateClose(prefs)) "$base · ${activity.getString(R.string.drawer_anim_all_off)}" else base
                },
                onStep = { val v = !DrawerPrefs.closeAnimEnabled(prefs); DrawerPrefs.setCloseAnimEnabled(prefs, v); applyChange() },
                onOk = { val v = !DrawerPrefs.closeAnimEnabled(prefs); DrawerPrefs.setCloseAnimEnabled(prefs, v); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        fun drawerStyleLabel(style: DrawerAnimStyle): String = activity.getString(
            when (style) {
                DrawerAnimStyle.SLIDE_UP -> R.string.settings_v2_drawer_style_slide_up
                DrawerAnimStyle.SLIDE_DOWN -> R.string.settings_v2_drawer_style_slide_down
                DrawerAnimStyle.CENTER_SCALE -> R.string.settings_v2_drawer_style_center
                DrawerAnimStyle.FADE -> R.string.settings_v2_drawer_style_fade
            }
        )
        fun nextDrawerStyle(options: List<DrawerAnimStyle>, cur: DrawerAnimStyle, dir: Int): DrawerAnimStyle =
            options[((options.indexOf(cur).let { if (it < 0) 0 else it } + dir) % options.size + options.size) % options.size]
        add("drawer_open_style") {
            SettingRow("drawer_open_style", s("settings_v2_drawer_open_style"),
                valueProvider = {
                    val label = drawerStyleLabel(DrawerPrefs.openStyle(prefs))
                    if (!DrawerPrefs.shouldAnimateOpen(prefs)) "$label · ${activity.getString(R.string.drawer_anim_all_off)}" else label
                },
                onStep = { dir -> DrawerPrefs.setOpenStyle(prefs, nextDrawerStyle(DrawerAnimStyle.openOptions, DrawerPrefs.openStyle(prefs), dir)); applyChange() },
                onOk = { DrawerPrefs.setOpenStyle(prefs, nextDrawerStyle(DrawerAnimStyle.openOptions, DrawerPrefs.openStyle(prefs), 1)); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { DrawerAnimStyle.openOptions.map { drawerStyleLabel(it) } },
                choiceIndex = { DrawerAnimStyle.openOptions.indexOf(DrawerPrefs.openStyle(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    DrawerPrefs.setOpenStyle(prefs, DrawerAnimStyle.openOptions.getOrElse(i) { DrawerAnimStyle.SLIDE_UP }); applyChange()
                })
        }
        add("drawer_close_style") {
            SettingRow("drawer_close_style", s("settings_v2_drawer_close_style"),
                valueProvider = {
                    val label = drawerStyleLabel(DrawerPrefs.closeStyle(prefs))
                    if (!DrawerPrefs.shouldAnimateClose(prefs)) "$label · ${activity.getString(R.string.drawer_anim_all_off)}" else label
                },
                onStep = { dir -> DrawerPrefs.setCloseStyle(prefs, nextDrawerStyle(DrawerAnimStyle.closeOptions, DrawerPrefs.closeStyle(prefs), dir)); applyChange() },
                onOk = { DrawerPrefs.setCloseStyle(prefs, nextDrawerStyle(DrawerAnimStyle.closeOptions, DrawerPrefs.closeStyle(prefs), 1)); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { DrawerAnimStyle.closeOptions.map { drawerStyleLabel(it) } },
                choiceIndex = { DrawerAnimStyle.closeOptions.indexOf(DrawerPrefs.closeStyle(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    DrawerPrefs.setCloseStyle(prefs, DrawerAnimStyle.closeOptions.getOrElse(i) { DrawerAnimStyle.SLIDE_DOWN }); applyChange()
                })
        }
        fun nonHomeLabel(anim: NonHomeAppAnim): String = activity.getString(
            when (anim) {
                NonHomeAppAnim.SLIDE_UP -> R.string.settings_v2_nonhome_slide_up
                NonHomeAppAnim.SLIDE_DOWN -> R.string.settings_v2_nonhome_slide_down
                NonHomeAppAnim.FADE -> R.string.settings_v2_nonhome_fade
                NonHomeAppAnim.SCALE -> R.string.settings_v2_nonhome_scale
                NonHomeAppAnim.NONE -> R.string.settings_v2_nonhome_none
            }
        )
        fun nextNonHome(options: List<NonHomeAppAnim>, cur: NonHomeAppAnim, dir: Int): NonHomeAppAnim =
            options[((options.indexOf(cur).let { if (it < 0) 0 else it } + dir) % options.size + options.size) % options.size]
        add("nonhome_open_anim") {
            SettingRow("nonhome_open_anim", s("settings_v2_nonhome_open"),
                valueProvider = {
                    val a = NonHomeAppAnimConfig.readOpen(prefs)
                    val label = nonHomeLabel(a)
                    if (a != NonHomeAppAnim.NONE && animSuspended()) "$label · ${activity.getString(R.string.drawer_anim_all_off)}" else label
                },
                onStep = { dir -> NonHomeAppAnimConfig.writeOpen(prefs, nextNonHome(NonHomeAppAnim.openOptions, NonHomeAppAnimConfig.readOpen(prefs), dir)); applyChange() },
                onOk = { NonHomeAppAnimConfig.writeOpen(prefs, nextNonHome(NonHomeAppAnim.openOptions, NonHomeAppAnimConfig.readOpen(prefs), 1)); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { NonHomeAppAnim.openOptions.map { nonHomeLabel(it) } },
                choiceIndex = { NonHomeAppAnim.openOptions.indexOf(NonHomeAppAnimConfig.readOpen(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    NonHomeAppAnimConfig.writeOpen(prefs, NonHomeAppAnim.openOptions.getOrElse(i) { NonHomeAppAnim.SLIDE_UP }); applyChange()
                })
        }
        add("nonhome_close_anim") {
            SettingRow("nonhome_close_anim", s("settings_v2_nonhome_close"),
                valueProvider = {
                    val a = NonHomeAppAnimConfig.readClose(prefs)
                    val label = nonHomeLabel(a)
                    if (a != NonHomeAppAnim.NONE && animSuspended()) "$label · ${activity.getString(R.string.drawer_anim_all_off)}" else label
                },
                onStep = { dir -> NonHomeAppAnimConfig.writeClose(prefs, nextNonHome(NonHomeAppAnim.closeOptions, NonHomeAppAnimConfig.readClose(prefs), dir)); applyChange() },
                onOk = { NonHomeAppAnimConfig.writeClose(prefs, nextNonHome(NonHomeAppAnim.closeOptions, NonHomeAppAnimConfig.readClose(prefs), 1)); applyChange() },
                okAct = OkAct.STEP,
                choiceLabels = { NonHomeAppAnim.closeOptions.map { nonHomeLabel(it) } },
                choiceIndex = { NonHomeAppAnim.closeOptions.indexOf(NonHomeAppAnimConfig.readClose(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    NonHomeAppAnimConfig.writeClose(prefs, NonHomeAppAnim.closeOptions.getOrElse(i) { NonHomeAppAnim.SLIDE_DOWN }); applyChange()
                })
        }
        fun maskIconSizeRow(id: String, title: String, drawer: Boolean) {
            val range = MOTION_MASK_ICON_RANGE
            fun current() = SettingsRepository.maskIconSize(prefs, drawer)
            fun save(dp: Int) = SettingsRepository.setMaskIconSize(prefs, drawer, dp)
            intRow(id, title, ::current, ::save, range.first, range.last, step = 2, unit = "dp",
                onOk = {
                    openNumberInput(title, current(), range.first, range.last, "dp",
                        format = { "${it}dp" }) { save(it); applyChange() }
                })
        }
        maskIconSizeRow("home_mask_icon_size", s("settings_v2_home_mask_icon_size"), drawer = false)
        maskIconSizeRow("drawer_mask_icon_size", s("settings_v2_drawer_mask_icon_size"), drawer = true)
        fun maskExitLabel(style: MaskExitStyle): String = activity.getString(
            when (style) {
                MaskExitStyle.NONE -> R.string.settings_v2_mask_exit_none
                MaskExitStyle.FADE_OUT -> R.string.settings_v2_mask_exit_fade
                MaskExitStyle.SLIDE_FADE_TOP -> R.string.settings_v2_mask_exit_top
                MaskExitStyle.SLIDE_FADE_BOTTOM -> R.string.settings_v2_mask_exit_bottom
                MaskExitStyle.SLIDE_FADE_LEFT -> R.string.settings_v2_mask_exit_left
                MaskExitStyle.SLIDE_FADE_RIGHT -> R.string.settings_v2_mask_exit_right
            }
        )
        add("mask_exit_style") {
            SettingRow("mask_exit_style", s("settings_v2_mask_exit_style"),
                valueProvider = {
                    val label = maskExitLabel(MaskExitPolicy.style(prefs))
                    if (!MaskExitPolicy.shouldAnimate(prefs)) "$label · ${activity.getString(R.string.drawer_anim_all_off)}" else label
                },
                onStep = { dir ->
                    val options = MaskExitStyle.options
                    val cur = MaskExitPolicy.style(prefs)
                    val next = options[((options.indexOf(cur).let { if (it < 0) 0 else it } + dir) % options.size + options.size) % options.size]
                    MaskExitPolicy.setStyle(prefs, next); applyChange()
                },
                onOk = {
                    val options = MaskExitStyle.options
                    val cur = MaskExitPolicy.style(prefs)
                    MaskExitPolicy.setStyle(prefs, options[(options.indexOf(cur).coerceAtLeast(0) + 1) % options.size]); applyChange()
                },
                okAct = OkAct.STEP,
                choiceLabels = { MaskExitStyle.options.map { maskExitLabel(it) } },
                choiceIndex = { MaskExitStyle.options.indexOf(MaskExitPolicy.style(prefs)).coerceAtLeast(0) },
                onChoose = { i ->
                    MaskExitPolicy.setStyle(prefs, MaskExitStyle.options.getOrElse(i) { MaskExitStyle.NONE }); applyChange()
                })
        }
        intRow("mask_exit_duration", s("settings_v2_mask_exit_duration"),
            { MaskExitPolicy.duration(prefs) }, { MaskExitPolicy.setDuration(prefs, it) },
            MaskExitPolicy.MIN_DURATION, MaskExitPolicy.MAX_DURATION,
            step = MaskExitPolicy.STEP_DURATION, unit = "ms")
        add("mask_exit_status") {
            SettingRow("mask_exit_status", s("settings_v2_mask_exit_status"),
                valueProvider = {
                    activity.getString(
                        if (MaskExitController.overlayGranted(activity)) R.string.settings_v2_mask_exit_status_on
                        else R.string.settings_v2_mask_exit_status_off
                    )
                },
                onOk = { callbacks.onOpenPermissionsScreen() },
                okAct = OkAct.EDIT)
        }
        toggle("anim_focus", activity.getString(R.string.gui_s_229),
            { focusConfig.animFocusMove }, { focusConfig.animFocusMove = it; focusConfig.save() })
        toggle("anim_menu", activity.getString(R.string.gui_s_269),
            { focusConfig.animMenuSelect }, { focusConfig.animMenuSelect = it; focusConfig.save() })
        toggle("anim_ok", activity.getString(R.string.gui_s_276),
            { focusConfig.animOkPress }, { focusConfig.animOkPress = it; focusConfig.save() })
        toggle("anim_softkey", activity.getString(R.string.gui_s_300),
            { focusConfig.animSoftkeyFeedback }, { focusConfig.animSoftkeyFeedback = it; focusConfig.save() })
        add("anim_scroll") {
            SettingRow("anim_scroll", s("settings_v2_anim_scroll"),
                valueProvider = { animValue(focusConfig.animVerticalScroll) },
                onStep = { focusConfig.animVerticalScroll = !focusConfig.animVerticalScroll; focusConfig.save(); applyChange() },
                onOk = { focusConfig.animVerticalScroll = !focusConfig.animVerticalScroll; focusConfig.save(); applyChange() },
                okAct = OkAct.TOGGLE)
        }
        add("scroll_bounce") {
            SettingRow("scroll_bounce", s("settings_v2_scroll_bounce"),
                valueProvider = { animValue(focusConfig.animScrollBounce) },
                onStep = { focusConfig.animScrollBounce = !focusConfig.animScrollBounce; focusConfig.save(); applyChange() },
                onOk = { focusConfig.animScrollBounce = !focusConfig.animScrollBounce; focusConfig.save(); applyChange() },
                okAct = OkAct.TOGGLE)
        }

        // ----- 8 控制中心与锁屏 -----
        action("open_cc", activity.getString(R.string.gui_s_277)) {
            dialog.dismiss(); callbacks.onOpenControlCenter()
        }
        toggle("cc_shortcut_hints", s("settings_v2_cc_shortcut_hints"),
            { SettingsModel.ccShortcutHints(prefs) },
            { SettingsModel.setCcShortcutHints(prefs, it) })
        toggle("lock_enable", activity.getString(R.string.gui_s_221),
            { prefs.getBoolean("lockscreen.enabled", false) }, { prefs.edit().putBoolean("lockscreen.enabled", it).apply() })
        add("lock_mode") {
            SettingRow("lock_mode", activity.getString(R.string.gui_s_254),
                valueProvider = {
                    when (prefs.getInt("garaho.lock.mode", 0).coerceIn(0, 3)) {
                        1 -> activity.getString(R.string.gui_s_216)
                        2 -> activity.getString(R.string.gui_s_202)
                        3 -> activity.getString(R.string.gui_s_208)
                        else -> activity.getString(R.string.gui_s_264)
                    }
                },
                onStep = { dir -> prefs.edit().putInt("garaho.lock.mode", (prefs.getInt("garaho.lock.mode", 0).coerceIn(0, 3) + dir + 4) % 4).apply(); applyChange() },
                onOk = { prefs.edit().putInt("garaho.lock.mode", (prefs.getInt("garaho.lock.mode", 0).coerceIn(0, 3) + 1 + 4) % 4).apply(); applyChange() },
                okAct = OkAct.STEP)
        }
        toggle("lock_flip", activity.getString(R.string.gui_s_224),
            { prefs.getBoolean("garaho.lock.flipGuard", true) }, { prefs.edit().putBoolean("garaho.lock.flipGuard", it).apply() })
        action("open_lock_style", activity.getString(R.string.gui_s_263)) { callbacks.onOpenLockScreenSettings() }
        action("open_wizard", activity.getString(R.string.gui_s_284)) {
            dialog.dismiss(); callbacks.onOpenSetupWizard()
        }

        // ----- 9 系统与权限 -----
        add("sys_default_home") {
            SettingRow("sys_default_home", s("settings_v2_sys_default_home"),
                valueProvider = { if (isDefaultHome()) s("settings_v2_default_home_yes") else s("settings_v2_default_home_no") },
                onOk = { callbacks.onOpenPermissionsScreen() },
                okAct = OkAct.OPEN)
        }
        action("open_perms", activity.getString(R.string.gui_s_280)) { callbacks.onOpenPermissionsScreen() }
        add("hangup_top_auth") {
            SettingRow("hangup_top_auth", s("settings_v2_hangup_top_auth"),
                valueProvider = {
                    activity.getString(
                        if (hangupAdminActive()) R.string.gui_s_152
                        else R.string.gui_s_159
                    )
                },
                onOk = { toggleHangupAdmin() },
                okAct = OkAct.TOGGLE)
        }
        action("open_hidden", activity.getString(R.string.gui_s_243),
            value = { sf("settings_v2_hidden_count", hiddenAppCount()) }) { callbacks.onOpenHiddenApps() }
        add("open_lang") {
            SettingRow(
                id = "open_lang",
                title = activity.getString(R.string.gui_s_183),
                valueProvider = { languageSummary() },
                valueLocale = { languageSummaryLocale() },
                onOk = { callbacks.onOpenLanguagePicker() },
                okAct = OkAct.OPEN
            )
        }

        // ----- 0 备份与恢复 -----
        action("open_backup", activity.getString(R.string.gui_s_190)) { callbacks.onOpenBackupPanel() }
        action("open_presets", s("settings_v2_presets_30")) { callbacks.onOpenPresetsPanel() }
        action("undo_settings", activity.getString(R.string.gui_s_318)) {
            val ok = callbacks.onUndoSettings()
            Toast.makeText(activity, if (ok) activity.getString(R.string.gui_s_319) else activity.getString(R.string.gui_s_272), Toast.LENGTH_SHORT).show()
        }
        action("reset_all", activity.getString(R.string.gui_s_287)) {
            ContextMenuDialog(activity, keyConfig, activity.getString(R.string.gui_s_203), null, surfaceColor, inkColor, accentColor)
                .add(activity.getString(R.string.gui_s_007)) {}
                .add(activity.getString(R.string.gui_s_204), destructive = true) {
                    callbacks.onResetAllSettings(); rebuildPage()
                }.show()
        }

        // ----- * 帮助与关于 -----
        action("open_guide", activity.getString(R.string.gui_s_173)) { callbacks.onOpenGuide() }
        action("help_weather_credit", s("settings_v2_help_weather_credit"), value = { "Open-Meteo · JMA" }) { callbacks.onOpenAbout() }
        action("open_about", activity.getString(R.string.gui_s_181)) { callbacks.onOpenAbout() }

        // ----- New 10-category rows / Simple-vs-Pro / option picker / icon cache -----
        add("status_bar_icon_mode") {
            SettingRow("status_bar_icon_mode", s("settings_v2_status_bar_icon_mode"),
                valueProvider = {
                    val i = SettingsModel.statusBarIconMode(prefs)
                    s(SettingsModel.STATUS_BAR_ICON_MODE_LABEL_KEYS[i.coerceIn(0, 2)])
                },
                onStep = { dir -> SettingsModel.nextStatusBarIconMode(prefs, dir); dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged() },
                onOk = { SettingsModel.nextStatusBarIconMode(prefs, 1); dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged() },
                okAct = OkAct.STEP,
                choiceLabels = {
                    SettingsModel.STATUS_BAR_ICON_MODE_LABEL_KEYS.map { s(it) }
                },
                choiceIndex = { SettingsModel.statusBarIconMode(prefs) },
                onChoose = { i ->
                    SettingsModel.setStatusBarIconMode(prefs, i)
                    dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged()
                })
        }
        fun statusBarStyleLabel(i: Int): String = activity.getString(when (i) {
            SettingsModel.STATUS_BAR_IMMERSIVE -> R.string.settings_v2_status_bar_style_immersive
            SettingsModel.STATUS_BAR_SHADOW -> R.string.settings_v2_status_bar_shadow
            SettingsModel.STATUS_BAR_PSEUDO -> R.string.settings_v2_pseudo_immersive_bar
            else -> R.string.settings_v2_status_bar_style_custom
        })
        add("status_bar_style") {
            SettingRow("status_bar_style", s("settings_v2_status_bar_style"),
                valueProvider = { statusBarStyleLabel(SettingsModel.statusBarStyle(prefs)) },
                onStep = { dir -> SettingsModel.nextStatusBarStyle(prefs, dir); dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged() },
                onOk = { SettingsModel.nextStatusBarStyle(prefs, 1); dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged() },
                okAct = OkAct.STEP,
                choiceLabels = { (0..3).map { statusBarStyleLabel(it) } },
                choiceIndex = { SettingsModel.statusBarStyle(prefs) },
                onChoose = { i ->
                    SettingsModel.setStatusBarStyle(prefs, i)
                    dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged()
                })
        }
        add("status_bar_custom_color") {
            SettingRow("status_bar_custom_color", s("settings_v2_status_bar_custom_color"),
                valueProvider = {
                    if (SettingsModel.statusBarFollowDesktop(prefs)) s("settings_v2_status_bar_follow_desktop")
                    else "#%06X".format(SettingsModel.statusBarCustomColor(prefs) and 0xFFFFFF)
                },
                onOk = {
                    val palette = intArrayOf(0xFF1A73E8.toInt(), 0xFF2D3136.toInt(), 0xFF007B83.toInt(),
                        0xFF1E8E3E.toInt(), 0xFF3F51B5.toInt(), 0xFF9C3D86.toInt(), 0xFFB05A3B.toInt(), 0xFF7B46B8.toInt())
                    val labels = listOf(s("settings_v2_status_bar_follow_desktop")) + palette.map { "#%06X".format(it and 0xFFFFFF) }
                    val follow = SettingsModel.statusBarFollowDesktop(prefs)
                    val cur = SettingsModel.statusBarCustomColor(prefs)
                    val initial = if (follow) 0 else (palette.indexOfFirst { (it and 0xFFFFFF) == (cur and 0xFFFFFF) } + 1).coerceAtLeast(1)
                    OptionPickerPopup(
                        activity = activity, keyConfig = keyConfig, prefs = prefs,
                        title = s("settings_v2_status_bar_custom_color"), options = labels,
                        initialIndex = initial, surfaceColor = surfaceColor, inkColor = inkColor, accentColor = accentColor,
                        swatchColors = intArrayOf(0xFF1A73E8.toInt()) + palette,
                        onDismiss = { dialog.keyController.barrier() },
                        onSelect = { idx ->
                            if (idx == 0) SettingsModel.setStatusBarFollowDesktop(prefs, true)
                            else {
                                SettingsModel.setStatusBarFollowDesktop(prefs, false)
                                SettingsModel.setStatusBarCustomColor(prefs, palette[(idx - 1).coerceIn(0, palette.lastIndex)])
                            }
                            SettingsModel.setStatusBarStyle(prefs, SettingsModel.STATUS_BAR_CUSTOM)
                            dialog.applyChrome(); applyChange(); callbacks.onSettingsChanged()
                        }
                    ).show()
                },
                okAct = OkAct.OPEN)
        }
        add("open_font_sizes") {
            SettingRow("open_font_sizes", s("settings_v2_open_font_sizes"),
                valueProvider = { "${prefs.getInt("font.settings", UiTypography.ROW_SP.roundToInt()).coerceIn(8, 28)}sp" },
                onOk = { pushPage("icons_fonts") },
                okAct = OkAct.OPEN)
        }
        add("drawer_follow_home_corner") {
            SettingRow("drawer_follow_home_corner", s("settings_v2_drawer_follow_home_corner"),
                valueProvider = { onOff(DrawerPrefs.followHomeCornerRadius(prefs)) },
                onStep = { _ -> toggleDrawerFollowCorner() },
                onOk = { toggleDrawerFollowCorner() },
                okAct = OkAct.TOGGLE)
        }
        add("drawer_tile_corner") {
            SettingRow("drawer_tile_corner", s("settings_v2_drawer_tile_corner"),
                valueProvider = {
                    if (DrawerPrefs.followHomeCornerRadius(prefs)) {
                        "${prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 32)}dp · ${activity.getString(R.string.gui_s_246)}"
                    } else "${DrawerPrefs.drawerTileCornerRadius(prefs)}dp"
                },
                onStep = { dir ->
                    if (DrawerPrefs.followHomeCornerRadius(prefs)) {
                        DrawerPrefs.setDrawerTileCornerRadius(prefs, prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 32))
                        DrawerPrefs.setFollowHomeCornerRadius(prefs, false)
                    }
                    DrawerPrefs.setDrawerTileCornerRadius(
                        prefs, (DrawerPrefs.drawerTileCornerRadius(prefs) + dir).coerceIn(0, 32)
                    )
                    applyChange()
                },
                onOk = {
                    if (DrawerPrefs.followHomeCornerRadius(prefs)) {
                        DrawerPrefs.setDrawerTileCornerRadius(prefs, prefs.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP).coerceIn(0, 32))
                        DrawerPrefs.setFollowHomeCornerRadius(prefs, false)
                        applyChange()
                    } else openNumberInput(
                        s("settings_v2_drawer_tile_corner"), DrawerPrefs.drawerTileCornerRadius(prefs), 0, 32, "dp",
                        format = { "$it" }
                    ) { v -> DrawerPrefs.setDrawerTileCornerRadius(prefs, v); applyChange() }
                },
                okAct = OkAct.EDIT)
        }
        toggle("advanced_customization", s("settings_v2_advanced_customization"),
            { SettingsModel.advancedCustomizationEnabled(prefs) },
            { SettingsModel.setAdvancedCustomizationEnabled(prefs, it) },
            after = { applyChange(); rebuildPage() })
        action("icon_cache_clear", s("settings_v2_icon_cache_clear")) {
            callbacks.onIconCacheAction(false)
            refreshValuesOnly()
        }
        action("icon_cache_rebuild", s("settings_v2_icon_cache_rebuild")) {
            callbacks.onIconCacheAction(true)
            refreshValuesOnly()
        }

        // ----- Full keyboard & touchpad (QWERTY families / CUSTOM; hidden for GARAHO) -----
        // Every row reads/writes the live preference directly, so a change is effective on the
        // very next touchpad event / key press without reopening Settings.
        fun touchpadCfg(): TouchpadDpadConfig = TouchpadDpadSettings.read(prefs)
        fun updateTouchpad(transform: (TouchpadDpadConfig) -> TouchpadDpadConfig) {
            TouchpadDpadSettings.write(prefs, transform(touchpadCfg()))
        }
        fun touchpadScopeLabel(scope: TouchpadScope): String =
            s(SettingsModel.TOUCHPAD_SCOPE_LABEL_KEYS.getOrElse(scope.ordinal) { SettingsModel.TOUCHPAD_SCOPE_LABEL_KEYS[0] })
        fun touchpadSensitivityLabel(value: TouchpadSensitivity): String =
            s(SettingsModel.TOUCHPAD_SENSITIVITY_LABEL_KEYS.getOrElse(value.ordinal) { SettingsModel.TOUCHPAD_SENSITIVITY_LABEL_KEYS[0] })
        toggle("touchpad_enabled", s("touchpad_enabled_title"),
            { TouchpadDpadSettings.isEnabled(prefs) },
            { TouchpadDpadSettings.setEnabled(prefs, it) })
        add("touchpad_scope") {
            val scopes = TouchpadScope.values().toList()
            val step: (Int) -> Unit = { dir ->
                val cur = scopes.indexOf(touchpadCfg().scope).let { if (it < 0) 0 else it }
                val next = scopes[((cur + dir) % scopes.size + scopes.size) % scopes.size]
                updateTouchpad { it.copy(scope = next) }
                applyChange()
            }
            SettingRow(
                "touchpad_scope", s("touchpad_scope_title"),
                valueProvider = { touchpadScopeLabel(touchpadCfg().scope) },
                onStep = step,
                onOk = { step(1) },
                okAct = OkAct.STEP,
                choiceLabels = { scopes.map { touchpadScopeLabel(it) } },
                choiceIndex = { scopes.indexOf(touchpadCfg().scope).coerceAtLeast(0) },
                onChoose = { i ->
                    updateTouchpad { it.copy(scope = scopes.getOrElse(i) { TouchpadScope.HOME_ONLY }) }
                    applyChange()
                }
            )
        }
        add("touchpad_sensitivity") {
            val values = TouchpadSensitivity.values().toList()
            val step: (Int) -> Unit = { dir ->
                val cur = values.indexOf(touchpadCfg().sensitivity).let { if (it < 0) 0 else it }
                val next = values[((cur + dir) % values.size + values.size) % values.size]
                updateTouchpad { it.copy(sensitivity = next) }
                applyChange()
            }
            SettingRow(
                "touchpad_sensitivity", s("touchpad_sensitivity_title"),
                valueProvider = { touchpadSensitivityLabel(touchpadCfg().sensitivity) },
                onStep = step,
                onOk = { step(1) },
                okAct = OkAct.STEP,
                choiceLabels = { values.map { touchpadSensitivityLabel(it) } },
                choiceIndex = { values.indexOf(touchpadCfg().sensitivity).coerceAtLeast(0) },
                onChoose = { i ->
                    updateTouchpad { it.copy(sensitivity = values.getOrElse(i) { TouchpadSensitivity.MEDIUM }) }
                    applyChange()
                }
            )
        }
        toggle("touchpad_invert_vertical", s("touchpad_invert_vertical_title"),
            { touchpadCfg().invertVertical },
            { v -> updateTouchpad { it.copy(invertVertical = v) } })
        toggle("touchpad_invert_horizontal", s("touchpad_invert_horizontal_title"),
            { touchpadCfg().invertHorizontal },
            { v -> updateTouchpad { it.copy(invertHorizontal = v) } })
        action("qwerty_shortcuts", activity.getString(R.string.qwerty_title),
            value = { onOff(QwertyShortcutStore(prefs).enabled) }) {
            QwertyShortcutSettingsScreen(activity, keyConfig).show()
        }
        toggle("drawer_type_search", activity.getString(R.string.qwerty_drawer_search),
            { DrawerTypeSearchPolicy.isEnabled(prefs) },
            { DrawerTypeSearchPolicy.setEnabled(prefs, it) })

        return m
    }

    private fun hiddenAppCount(): Int = zes.grh.ui.launcher.HiddenAppsStore.count(prefs)

    private fun kyoceraNotifAvailable(): Boolean =
        notifKyoceraAvailable ?: NotificationPanelLauncher.kyoceraAvailable(activity).also { notifKyoceraAvailable = it }

    private fun isDefaultHome(): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        res?.activityInfo?.packageName == activity.packageName
    }.getOrDefault(false)

    // ---------- Page options / group reset ----------

    private fun openPageOptions() {
        val cur = currentRows.getOrNull(selectedIndex)
        val menu = ContextMenuDialog(
            activity = activity,
            keyConfig = keyConfig,
            title = activity.getString(R.string.gui_s_298),
            icon = null,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor
        )
        if (cur?.livePreviewLauncher != null) {
            menu.add(activity.getString(R.string.gui_s_236)) {
                cur.livePreviewLauncher.invoke()
            }
        }
        if (cur != null && cur.pinnable && !cur.isHeader) {
            val isFav = cur.id in favoritesSet()
            menu.add(
                if (isFav) activity.getString(R.string.gui_s_320)
                else activity.getString(R.string.gui_s_282)
            ) {
                toggleFavorite(cur.id)
                if (pageStack.lastOrNull()?.id == SettingsModel.FAVORITES_PAGE_ID) rebuildPage()
            }
        }
        menu.add(activity.getString(R.string.gui_s_317)) {
            val ok = callbacks.onUndoSettings()
            Toast.makeText(
                activity,
                if (ok) activity.getString(R.string.gui_s_294)
                else activity.getString(R.string.gui_s_273),
                Toast.LENGTH_SHORT
            ).show()
            rebuildPage()
        }
        menu.add(activity.getString(R.string.gui_s_290), destructive = true, confirmPrompt = activity.getString(R.string.gui_s_292)) {
            resetCurrentGroup()
            rebuildPage()
        }
        menu.add(activity.getString(R.string.gui_s_288), destructive = true, confirmPrompt = activity.getString(R.string.gui_s_289)) {
            callbacks.onResetAllSettings()
            rebuildPage()
        }
        menu.show()
    }

    private fun resetCurrentGroup() {
        when (pageStack.lastOrNull()?.id) {
            "appearance" -> {
                SettingsModel.setTheme(prefs, 0)
                SettingsModel.setDarkMode(prefs, 0)
                SettingsModel.setAccent(prefs, SettingsModel.DEFAULT_ACCENT)
                SettingsModel.setWallSource(prefs, SettingsModel.WALL_DEFAULT)
                SettingsModel.setWallBaseColor(prefs, SettingsModel.DEFAULT_WALL_BASE)
                SettingsModel.setWallDim(prefs, 0)
                SettingsModel.setWallBlur(prefs, true)
                SettingsModel.setWallBlurRadius(prefs, SettingsModel.BLUR_RADIUS_DEFAULT)
                SettingsModel.setScreenCornerEnabled(prefs, false)
                SettingsModel.setScreenCornerRadius(prefs, SettingsModel.SCREEN_CORNER_DEFAULT)
                SettingsModel.setIconPack(prefs, "")
                SettingsModel.setIconUniform(prefs, false)
                SettingsModel.setIconShape(prefs, 0)
                SettingsModel.setIconCorner(prefs, SettingsModel.ICON_CORNER_DEFAULT)
                // Resetting Appearance must return Flat to its real opaque/styled defaults,
                // even if the old destructive macro or Modern left 0% opacity/system wallpaper.
                val appearanceReset = prefs.edit()
                    .remove("visual.standardMode")
                    .putInt("visual.radius", 8)
                    .putInt("tile.bgOpacity", 100).putInt("tile.fgOpacity", 100)
                    .putBoolean("tile.textShadow", false).putBoolean("tile.iconShadow", false)
                    .putBoolean("tile.textStroke", false)
                    .putInt("visual.wall", 0).putInt("visual.dynamicWall", 0)
                    .putInt("visual.wallDim", 0).putBoolean("visual.iconShadow", false)
                for (k in prefs.all.keys) if (k.startsWith("visual.themeSnapshot.")) appearanceReset.remove(k)
                appearanceReset.apply()
                SettingsModel.setWindowRadius(prefs, DialogCorners.DEFAULT_DP)
            }
            "layout" -> {
                prefs.edit().putInt("cols", 3).putInt("rows", 4)
                    .putInt("visual.radius", 8).putInt("board.bounce", 60)
                    .putBoolean("stretch", false).putBoolean("locked", false)
                    .putBoolean(SettingsModel.KEY_STATUS_BAR_HIDE, false).apply()
                SettingsModel.setBothGaps(prefs, SettingsModel.GAP_DEFAULT)
                SettingsModel.setGapsLinked(prefs, true)
                SettingsModel.setDefaultMargins(prefs)
                SettingsModel.setGridAspect(prefs, SettingsModel.GRID_ASPECT_DEFAULT)
                callbacks.onApplyGridColsRows(3, 4)
            }
            "tiles" -> {
                focusConfig.applyLayerPreset(TileLayerPreset.FULL_TILE)
                focusConfig.focusStyle = FocusVisualStyle.FILL_AND_BORDER
                focusConfig.focusColor = 0
                focusConfig.focusStrokeDp = 3
                focusConfig.focusOpacity = 88
                focusConfig.focusRadiusDp = -1
                focusConfig.focusScalePercent = 104
                focusConfig.focusShadow = true
                focusConfig.focusTextColor = 0
                focusConfig.focusMoveAnim = FocusMoveAnim.GLIDE
                focusConfig.focusAnimDurationMs = 120
                focusConfig.focusInfoReveal = false
                focusConfig.focusRevealPlacement = FocusRevealPlacement.ABOVE_SOFTKEY
                focusConfig.wrapRowEdges = false
                focusConfig.movePlacementMode = MovePlacementMode.DISPLACE
                focusConfig.textShadow = false
                focusConfig.textStroke = false
                focusConfig.iconShadow = false
                focusConfig.hideIconsGlobal = false
                focusConfig.showNumericBadges = true
                focusConfig.badgeTopRight = false
                focusConfig.badgeSizeSp = 10
                focusConfig.badgeOpacity = 82
                focusConfig.numericDirectLaunch = true
                focusConfig.numericMultiCellAny = true
                focusConfig.largeGridNumericMode = LargeGridNumericMode.FIRST_12_CELLS
                focusConfig.homeNumericNamePick = false
                prefs.edit().putBoolean("visual.labels", true).apply()
                focusConfig.save()
            }
            "drawer" -> {
                DrawerPrefs.setListMode(prefs, false)
                DrawerPrefs.setCols(prefs, 3)
                DrawerPrefs.setRows(prefs, 4)
                DrawerPrefs.setSortMode(prefs, 0)
                DrawerPrefs.setIconSizePct(prefs, DrawerPrefs.DEFAULT_ICON_SIZE_PCT)
                prefs.edit()
                    .putInt(DrawerPrefs.KEY_CN_MODE, 0)
                    .putInt(DrawerPrefs.KEY_JP_MODE, 0)
                    .putBoolean(DrawerPrefs.KEY_DIGITS_TOP, true)
                    .apply()
                DrawerPrefs.setHideTopHint(prefs, false)
                SettingsModel.setDrawerBackdropOpacity(prefs, SettingsModel.DRAWER_BACKDROP_OPACITY_DEFAULT)
                SettingsModel.setDrawerBackdropBlur(prefs, SettingsModel.DRAWER_BACKDROP_BLUR_DEFAULT)
                SettingsModel.setDrawerBackdropBlurRadius(prefs, SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_DEFAULT)
                SettingsModel.setDrawerBackdropColorMode(prefs, SettingsModel.DRAWER_BACKDROP_COLOR_MODE_DEFAULT)
                SettingsModel.setDrawerBackdropCustomColor(prefs, SettingsModel.DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT)
            }
            "icons_fonts" -> SettingsModel.applyFontPreset(prefs, SettingsModel.FontPreset.STANDARD)
            "keys" -> {
                keyConfig.resetDefaults()
                softkeyConfig.engine = SoftkeyBarEngine.APP_CUSTOM
                softkeyConfig.autoHideSystemNavInCustom = true
                softkeyConfig.mode = SoftkeyMode.QUAD
                softkeyConfig.displayStyle = SoftkeyDisplayStyle.TEXT_ONLY
                softkeyConfig.heightDp = 42
                softkeyConfig.bgColor = 0
                softkeyConfig.bgOpacity = 92
                softkeyConfig.fontSizeSp = 12
                softkeyConfig.boldCenter = true
                softkeyConfig.dividerWidthDp = 1
                softkeyConfig.hideOnHomeCompletely = false
                softkeyConfig.hideOnHomeByDefault = false
                softkeyConfig.save()
                SettingsModel.setNotifPanelMode(prefs, SettingsModel.NOTIF_MODE_DEFAULT)
                dialog.applyChrome()
            }
            "motion" -> {
                focusConfig.lowPerfMode = false
                prefs.edit().putBoolean("motion.allOff", false).apply()
                focusConfig.animFocusMove = true
                focusConfig.animMenuSelect = true
                focusConfig.animOkPress = true
                focusConfig.animSoftkeyFeedback = true
                focusConfig.animVerticalScroll = true
                focusConfig.animScrollBounce = true
                focusConfig.save()
                DrawerPrefs.setOpenAnimEnabled(prefs, true)
                DrawerPrefs.setCloseAnimEnabled(prefs, true)
                prefs.edit().remove(PanelMotion.OPEN).remove(PanelMotion.CLOSE).apply()
                PanelMotion.applyInstant(dialog)
            }
            "cc_lock" -> prefs.edit()
                .putBoolean("lockscreen.enabled", false)
                .putInt("garaho.lock.mode", 0)
                .putBoolean("garaho.lock.flipGuard", true)
                .apply()
        }
        callbacks.onSettingsChanged()
    }

    // ---------- Rendering ----------

    private fun focusCorner(): Float = DialogCorners.radiusPx(prefs, d)

    /** Subtle accent-tinted chip used for unfocused status pills and number badges. */
    private fun pillNormalFill(): Int =
        DialogFocus.blend(surfaceColor, accentColor, if (focusPalette.dark) 0.26f else 0.14f)

    private fun pillText(item: SettingRow, focused: Boolean): String {
        // MD2 value text is plain and right-aligned: no capsule chips, no "‹ ›" or "›" suffix.
        return runCatching { item.valueProvider() }.getOrDefault("")
    }

    /** Optional per-row shaping locale for the right-aligned value (e.g. native language endonym). */
    private fun pillLocale(item: SettingRow): Locale? =
        runCatching { item.valueLocale?.invoke() }.getOrNull()

    /**
     * Re-applies per-row value locales after `KeypadDialog.onStart` (and initial builds) pinned
     * the tree to the UI text locale. The language summary uses this so an endonym such as
     * `繁體中文（中國香港）` keeps its native glyphs while the UI language is English/Japanese.
     */
    private fun applyValueLocales() {
        for (i in currentRows.indices) {
            val pill = pillViews.getOrNull(i) ?: continue
            val locale = pillLocale(currentRows[i]) ?: continue
            if (pill.textLocale != locale) pill.textLocale = locale
        }
    }

    /** Settings "Language" summary: native endonym for an explicit locale, localized Follow System otherwise. */
    private fun languageSummary(): String =
        Languages.endonymForTag(Localization.appTag(activity)) ?: activity.getString(R.string.gui_s_095)

    /** Exact shaping locale for the language summary; null → Follow System / current UI locale. */
    private fun languageSummaryLocale(): Locale? =
        Localization.choiceTextLocale(Localization.appTag(activity))

    private fun rebuildPage() {
        val page = pageStack.lastOrNull() ?: return
        // Replace the ScrollView itself on every page rebuild. On KYF42, mutating an
        // already-laid-out ScrollView's child list left its render state dimmed (~7.5%
        // translucent veil) after the first push/pop; a fresh ScrollView keeps the
        // MD2 canvas fully opaque (#FFFFFF/#121212) on every page.
        val host = rootContainer
        if (host != null) {
            if (::scrollView.isInitialized) (scrollView.parent as? ViewGroup)?.removeView(scrollView)
            listContainer = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(14))
                DialogFocus.blockDescendantFocus(this)
            }
            scrollView = ScrollView(activity).apply {
                isVerticalScrollBarEnabled = true
                isFillViewport = false
                addView(listContainer, ViewGroup.LayoutParams(-1, -2))
                DialogFocus.blockDescendantFocus(this)
            }
            val insertAt = if (::softkeyBar.isInitialized) host.indexOfChild(softkeyBar).coerceAtLeast(0) else host.childCount
            host.addView(scrollView, insertAt, LinearLayout.LayoutParams(-1, 0, 1f))
            applyListBottomInset()
        }
        currentRows = page.rowsBuilder()
        kinds = currentRows.map { if (it.isHeader) SettingsModel.Kind.HEADER else SettingsModel.Kind.ROW }
        val restoreId = pendingRestoreId
        pendingRestoreId = null
        if (restoreId != null) {
            val idx = currentRows.indexOfFirst { !it.isHeader && it.id == restoreId }
            if (idx >= 0) selectedIndex = idx
        }
        if (selectedIndex !in currentRows.indices || currentRows[selectedIndex].isHeader) {
            selectedIndex = SettingsModel.firstFocusable(kinds).coerceAtLeast(0)
        }
        lastFocusedNode = -1
        nodeViews.clear(); pillViews.clear()
        titleViews.clear(); badgeViews.clear(); noteViews.clear()
        pillNormalBg.clear(); badgeNormalBg.clear()
        listContainer.removeAllViews()
        // Solid MD2 canvas by default; transparent inner containers when following Home backdrop
        // so rootContainer's single BackdropBlurCache drawable flows seamlessly behind all rows.
        val innerBg = if (followBackdrop) Color.TRANSPARENT else surfaceColor
        if (!followBackdrop) rootContainer?.setBackgroundColor(surfaceColor)
        if (::headerTv.isInitialized) headerTv.setBackgroundColor(innerBg)
        scrollView.setBackgroundColor(innerBg)
        listContainer.setBackgroundColor(innerBg)
        if (followBackdrop) runCatching { dialog.refreshWindowCorners() }
        val fontSp = prefs.getInt("font.settings", UiTypography.ROW_SP.roundToInt()).toFloat().coerceIn(10f, 20f)
        val normalFill = pillNormalFill()

        for (i in currentRows.indices) {
            val item = currentRows[i]
            if (item.isHeader) {
                nodeViews.add(null); pillViews.add(null)
                titleViews.add(null); badgeViews.add(null); noteViews.add(null)
                pillNormalBg.add(null); badgeNormalBg.add(null)
                val tv = TextView(activity).apply {
                    text = item.title
                    textSize = UiTypography.SECTION_SP
                    typeface = UiTypography.headingFace()
                    setTextColor(accentColor)
                    letterSpacing = UiTypography.SECTION_TRACKING
                    // No section/row hairlines: 22–26dp of whitespace separates the groups
                    // while keeping the next row fully above the softkey bar.
                    setPadding(dp(16), if (listContainer.childCount == 0) dp(10) else dp(22), dp(16), dp(2))
                    isFocusable = false
                    isClickable = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setBackgroundColor(Color.TRANSPARENT)
                }
                listContainer.addView(tv, LinearLayout.LayoutParams(-1, -2))
                continue
            }

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // MD2 list row: 16dp keylines, 48dp touch target, no numbered boxes/chips.
                setPadding(dp(16), dp(8), dp(16), dp(8))
                minimumHeight = dp(48)
                setOnClickListener {
                    if (selectedIndex != i) {
                        selectedIndex = i
                        updateHighlight()
                    }
                    val chosen = currentRows.getOrNull(i)
                    if (chosen != null && OptionPickerPolicy.onOk(
                            popupEnabled = SettingsModel.optionPickerPopupEnabled(prefs),
                            isEnumChoice = chosen.choiceLabels != null,
                            isToggle = chosen.okAct == OkAct.TOGGLE
                        ) == OptionPickerPolicy.OkAction.OPEN_PICKER
                    ) {
                        openChoicePicker(chosen)
                    } else {
                        item.onOk()
                    }
                }
                // Strip native OS focus & highlight AFTER setOnClickListener so non-touch KYF42
                // never paints a stray grey focus block behind row 0.
                DialogFocus.stripNativeFocus(this)
                if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }

            val titleTv = TextView(activity).apply {
                // Insert an invisible ZWSP break opportunity after hyphens so long compound
                // words (e.g. German at 20sp) wrap cleanly at the hyphen instead of mid-word.
                text = if (item.title.contains('-')) item.title.replace("-", "-\u200B")
                    else item.title
                textSize = fontSp
                // 20sp German: two lines can end in "Softkey-Leis…" once a hyphen break is
                // allowed; three lines keep "Tasten & Softkey-Leiste" complete.
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = FontManager.current
                setTextColor(inkColor)
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    breakStrategy = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY
                    hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NORMAL
                }
            }
            val noteTv: TextView? = item.note?.takeIf { it.isNotBlank() }?.let { note ->
                TextView(activity).apply {
                    text = note
                    textSize = UiTypography.HINT_SP
                    // Allow up to 5 lines so longer localized notes (de/ru/vi/ug/...) fit without clipping.
                    maxLines = 5
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    typeface = FontManager.current
                    setTextColor(secondaryInkColor)
                    setPadding(0, dp(1), 0, 0)
                    setLineSpacing(0f, 1.05f)
                }
            }
            if (noteTv != null) {
                val textCol = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                textCol.addView(titleTv, LinearLayout.LayoutParams(-1, -2))
                textCol.addView(noteTv, LinearLayout.LayoutParams(-1, -2))
                row.addView(textCol, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            } else {
                row.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
            }

            val valTv = TextView(activity).apply {
                textSize = (fontSp - 2.5f).coerceIn(UiTypography.HINT_SP, 14f)
                typeface = FontManager.current
                fontFeatureSettings = UiTypography.TABULAR_FEATURES
                setTextColor(secondaryInkColor)
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = minOf(dp(176), (activity.resources.displayMetrics.widthPixels * 0.45f).toInt())
                setPadding(dp(10), 0, 0, 0)
            }
            pillLocale(item)?.let { valTv.textLocale = it }
            row.addView(valTv, LinearLayout.LayoutParams(-2, -2))

            nodeViews.add(row)
            pillViews.add(valTv)
            titleViews.add(titleTv)
            badgeViews.add(null)
            noteViews.add(noteTv)
            pillNormalBg.add(null)
            badgeNormalBg.add(null)
            listContainer.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(2) })
        }

        updateHeader()
        updateHighlight()
        scrollView.post { applyFocusVisuals() }
    }

    private fun refreshValuesOnly() {
        for (i in currentRows.indices) {
            val pill = pillViews.getOrNull(i) ?: continue
            val text = pillText(currentRows[i], i == selectedIndex)
            pill.text = text
            pill.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
        applyValueLocales()
        updateHeader()
    }

    private fun updateHeader() {
        val page = pageStack.lastOrNull() ?: return
        // Clean single-line MD2 Top App Bar: page title only, no breadcrumb/counter/banner.
        headerTv.text = pageTitle(page.id)
    }

    private fun updateHighlight() {
        for (i in currentRows.indices) {
            val pill = pillViews.getOrNull(i) ?: continue
            val text = pillText(currentRows[i], i == selectedIndex)
            pill.text = text
            pill.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        }
        applyValueLocales()
        applyFocusVisuals()
        updateHeader()
        scrollToSelected()
        val cur = currentRows.getOrNull(selectedIndex)
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftTop = if (cur?.livePreviewLauncher != null) activity.getString(R.string.gui_s_029) else "",
                leftBottom = activity.getString(R.string.gui_s_278),
                center = if (cur?.okAct == OkAct.STEP || cur?.okAct == OkAct.TOGGLE) activity.getString(R.string.gui_s_041) else activity.getString(R.string.gui_s_023),
                rightTop = if (cur?.pinnable == true && !cur.isHeader) activity.getString(R.string.gui_s_281) else "",
                rightBottom = if (pageStack.size > 1) activity.getString(R.string.gui_s_004) else activity.getString(R.string.gui_s_199)
            )
        )
    }

    /**
     * Shared high-contrast focus styling (DialogFocus palette): readable on dark surfaces too.
     * Focus corner follows the shared Window Corner Radius, capped at half the row height.
     */
    private fun applyFocusVisuals() {
        val pal = md2RowFocus
        // Deterministic MD2 focus: only the single active row owns a restrained tonal tint
        // + slim left accent indicator (zero heavy box/pill chrome).
        val focusedFill = Md2RowFocus.drawable(surfaceColor, accentColor, d)
        for (i in currentRows.indices) {
            val v = nodeViews.getOrNull(i) ?: continue
            val focused = i == selectedIndex
            v.background = if (focused) focusedFill else null
            v.isActivated = false
            v.isSelected = false
            v.isPressed = false
            titleViews.getOrNull(i)?.setTextColor(if (focused) pal.content else pal.unfocusedContent)
            noteViews.getOrNull(i)?.setTextColor(
                if (focused) ColorUtils.setAlphaComponent(pal.content, 225)
                else secondaryInkColor
            )
            val valTv = pillViews.getOrNull(i) ?: continue
            valTv.background = null
            valTv.setTextColor(if (focused) accentColor else secondaryInkColor)
        }
    }

    /**
     * Exact bottom inset for the scrolling list: active OEM/custom softkey bar height plus
     * 16dp breathing room. clipToPadding=false lets the list use the full viewport while the
     * content padding guarantees the final row can scroll fully above the bottom bar.
     */
    private fun applyListBottomInset() {
        runCatching {
            val sc = SoftkeyConfig(prefs)
            val eff = OemSoftkeyBridge.effectiveEngine(activity, sc, dialog.window)
            val barPx = if (eff == SoftkeyBarEngine.OEM_NATIVE) {
                OemSoftkeyBridge.systemNavBarHeightPx(activity)
            } else {
                softkeyBar.reservedHeightPx()
            }
            listContainer.setPadding(0, 0, 0, barPx + dp(16))
            scrollView.clipToPadding = false
        }
    }

    /** Scroll the focused row (and its section header when it fits) fully above the softkey bar. */
    private fun scrollToSelected() {
        val index = selectedIndex
        val row = nodeViews.getOrNull(index) ?: return
        val hIndex = SettingsModel.sectionHeaderIndex(kinds, index)
        val header = if (hIndex >= 0) nodeViews.getOrNull(hIndex) else null
        val prev = lastFocusedNode
        lastFocusedNode = index
        val changed = prev < 0 || SettingsModel.sectionHeaderIndex(kinds, prev) != hIndex
        scrollView.post {
            if (row.parent == null) return@post
            val vh = scrollView.height
            if (vh <= 0) return@post
            val top = scrollView.scrollY
            val bottom = top + vh
            var target = top
            if (changed && header != null && header.parent != null && row.bottom - header.top + dp(4) <= vh) {
                target = header.top
            } else if (row.bottom + dp(16) > bottom) {
                // Leave breathing room above the bottom inset so the focused row is never
                // jammed against (or sliced by) the OEM softkey/navigation bar.
                target = row.bottom + dp(16) - vh
            }
            if (row.top - dp(4) < target) target = (row.top - dp(4)).coerceAtLeast(0)
            target = target.coerceAtLeast(0)
            if (target != top) scrollView.smoothScrollTo(0, target)
        }
    }

    fun show() {
        // Resolve live MD2 surface/ink/accent from App UI Polarity + Internal UI Backdrop
        // before building views so both Solid and Follow-Home modes render atomically on frame 1.
        val sysNight = (activity.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val tokens = zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(prefs, sysNight)
        surfaceColor = tokens.surface
        inkColor = tokens.ink
        accentColor = tokens.accent
        secondaryInkColor = tokens.secondaryInk
        followBackdrop = tokens.followHome
        lastPaletteKey = "${tokens.surface}:${tokens.ink}:${tokens.accent}:${tokens.followHome}:${tokens.blurPercent}:${tokens.textIsBlack}"
        focusPalette = DialogFocus.palette(surfaceColor, accentColor, inkColor)
        md2RowFocus = buildMd2RowFocus(surfaceColor, accentColor, inkColor)
        val innerBg = if (followBackdrop) Color.TRANSPARENT else surfaceColor

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(surfaceColor) }
        // Unified MD2 surface: Top App Bar + scroll container + root canvas all share the exact
        // same flat surfaceColor (or transparent over the Follow-Home blurred backdrop), no tinted
        // header block and NO horizontal header-to-content divider line.
        headerTv = TextView(activity).apply {
            textSize = UiTypography.PAGE_TITLE_SP
            setTextColor(inkColor)
            typeface = UiTypography.headingFace()
            setPadding(dp(16), dp(14), dp(16), dp(12))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setBackgroundColor(innerBg)
        }
        root.addView(headerTv, LinearLayout.LayoutParams(-1, -2))
        rootContainer = root

        softkeyBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followBackdrop
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(softkeyBar, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        // The top-level Settings screen keeps the user's Home->Settings panel animation.
        // Only Settings *sub-pages / sub-dialogs* enter/exit instantly (applyInstant).
        PanelMotion.apply(dialog, prefs)
        dialog.bindSoftkeyBar(softkeyBar)
        dialog.setOnDismissListener {
            if (!suspendedForPreview) {
                callbacks.onDismissed()
            }
        }
        dialog.onFocusGained = {
            // Re-probe the Kyocera notification component whenever the dialog regains focus.
            notifKyoceraAvailable = null
            if (refreshPaletteFromPrefs()) rebuildPage() else refreshValuesOnly()
        }
        pageStack.clear()
        selStack.clear()
        pendingRestoreId = null
        selectedIndex = 0
        pageStack.addLast(buildPage(SettingsModel.ROOT_PAGE_ID)!!)
        rebuildPage()
        dialog.show()
        // KeypadDialog.onStart pins the tree to the UI locale during show(); restore per-row
        // value locales (language summary endonym) so its native glyphs win over the UI locale.
        applyValueLocales()
    }
}
