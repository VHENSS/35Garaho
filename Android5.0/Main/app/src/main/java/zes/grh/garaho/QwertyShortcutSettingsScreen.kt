package zes.grh.garaho

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.input.DrawerTypeSearchPolicy
import zes.grh.core.input.QwertyKey
import zes.grh.core.input.QwertyQuickAction
import zes.grh.core.input.QwertyShortcutModel
import zes.grh.core.input.QwertyShortcutStore
import zes.grh.core.input.QwertyShortcutTarget
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.keypad.SoftkeySlotPolicy
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import java.text.Collator
import kotlin.math.roundToInt

/**
 * Full-screen, MD2, 100% physical-keypad management page for the QWERTY long-press Home
 * shortcuts and the Drawer direct type-to-search switch.
 *
 * Entry point for the coordinator (new file only — no existing screen is edited):
 * ```
 * QwertyShortcutSettingsScreen(home, keyConfig).show()
 * ```
 * The page persists directly through [QwertyShortcutStore] / [DrawerTypeSearchPolicy]; there is
 * no draft state to roll back (every toggle and binding is effective immediately).
 *
 * Navigation: D-pad Up/Down moves through the single list; Left/Right toggles switches, cycles
 * the 400/500/650 ms threshold and changes values; OK edits/activates; Back returns one level
 * (and closes from the main list). The key picker is a 6×6 A–Z / 0–9 grid with 2-D D-pad
 * navigation. Touch taps run the same actions. No transition animation is used.
 */
internal class QwertyShortcutSettingsScreen(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val prefs: SharedPreferences =
        activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
) {
    private enum class Screen { MAIN, KEY_PICKER, TARGET_PICKER, APP_PICKER }
    private enum class MainKind { ENABLE, THRESHOLD, DRAWER_SEARCH, BINDING, ADD }

    private data class MainRow(val kind: MainKind, val key: QwertyKey? = null)

    private sealed class TargetOption {
        data class Quick(val action: QwertyQuickAction) : TargetOption()
        object ChooseApp : TargetOption()
        object Clear : TargetOption()
    }

    private data class AppChoice(val component: String, val label: String)

    private val store = QwertyShortcutStore(prefs)
    private val density = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).roundToInt()

    private val sysNight = (activity.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val tokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val surface = tokens.surface
    private val ink = tokens.ink
    private val accent = tokens.accent
    private val dark = tokens.dark
    private val followHome = tokens.followHome
    private val focusPalette = DialogFocus.palette(surface, accent, ink, dark)
    private val secondary = DialogFocus.ensureContrast(
        ColorUtils.setAlphaComponent(ink, 190), surface, 4.5
    )
    private val dim = DialogFocus.ensureContrast(
        ColorUtils.setAlphaComponent(ink, 140), surface, 4.5
    )
    private val rowCorner = minOf(DialogCorners.radiusPx(prefs, density), dp(14).toFloat())
    private val keyCorner = minOf(DialogCorners.radiusPx(prefs, density), dp(8).toFloat())

    // ---- transient state -----------------------------------------------------------------
    private var screen = Screen.MAIN
    private var mainRows: List<MainRow> = emptyList()
    private val mainViews = ArrayList<LinearLayout>()
    private var mainIndex = 0
    private var notice: String? = null

    private var keyGridIndex = 0
    private val keyViews = ArrayList<TextView>()

    private var pendingKey: QwertyKey? = null
    private var targetIndex = 0
    private val targetViews = ArrayList<LinearLayout>()
    private var targetOptions: List<TargetOption> = emptyList()
    private var targetBackScreen = Screen.MAIN

    private var appIndex = 0
    private var appViews = ArrayList<LinearLayout>()
    private var apps: List<AppChoice> = emptyList()
    private var appsLoaded = false

    // ---- views ---------------------------------------------------------------------------
    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var hintView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView
    private var built = false

    private val dialog = object : KeypadDialog(activity, keyConfig, prefs) {
        override fun onBackPressed() {
            handleBack()
        }
    }

    init {
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = handleRepeat(key, repeatCount)
            override fun onShortPress(key: GarahoKey): Boolean = handleShortPress(key)
            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.onFocusGained = {
            dialog.keyController.barrier()
            refreshAll()
        }
        dialog.setOnDismissListener { dialog.keyController.barrier() }
    }

    /** Shows the page. Safe to call on a fresh instance; calling twice while open is a no-op. */
    fun show() {
        if (dialog.isShowing) return
        if (!built) {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
            buildUi()
            built = true
        }
        screen = Screen.MAIN
        mainIndex = 0
        notice = null
        dialog.configureFullscreenWindow(surface)
        dialog.bindSoftkeyBar(softBar)
        // Render after the bar is bound so the initial labels reach both APP_CUSTOM and the
        // OEM_NATIVE bridge; renderMain() also syncs the softkeys for the current screen.
        renderMain()
        PanelMotion.applyInstant(dialog)
        if (activity is Home) activity.showDialogKeepingBars(dialog) else dialog.show()
        dialog.keyController.barrier()
    }

    fun dismiss() {
        if (dialog.isShowing) dialog.dismiss()
    }

    // ======================================================================================
    //  Views
    // ======================================================================================

    private fun buildUi() {
        root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followHome) Color.TRANSPARENT else surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        root.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            addView(TextView(activity).apply {
                titleView = this
                UiTypography.stylePageTitle(this, ink)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(activity).apply {
                hintView = this
                textSize = UiTypography.HINT_SP
                typeface = FontManager.current
                setTextColor(secondary)
                setPadding(0, dp(5), 0, 0)
                setLineSpacing(0f, 1.12f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(-1, -2))

        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(18))
            DialogFocus.blockDescendantFocus(this)
        }
        scrollView = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            addView(listBox, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surface, ink, accent)
            onSlotClick = { slot -> handleShortPress(SoftkeySlotPolicy.logicalKey(slot)) }
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun sectionLabel(text: String): TextView = TextView(activity).apply {
        this.text = text
        UiTypography.styleSection(this, accent)
        setPadding(dp(12), dp(12), dp(12), dp(4))
    }

    private fun noteLabel(text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = UiTypography.HINT_SP
        typeface = FontManager.current
        setTextColor(dim)
        setPadding(dp(12), dp(2), dp(12), dp(8))
        setLineSpacing(0f, 1.1f)
    }

    /** A single full-width focusable row: title (left, weight 1) + value (right). */
    private fun actionRow(
        title: String,
        value: String,
        focused: Boolean,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            minimumHeight = dp(48)
        }
        val titleView = TextView(activity).apply {
            text = title
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val valueView = TextView(activity).apply {
            text = value
            textSize = UiTypography.VALUE_SP
            typeface = FontManager.current
            gravity = Gravity.END
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, 0, 0)
            maxWidth = dp(150)
        }
        row.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(valueView, LinearLayout.LayoutParams(-2, -2))
        if (onClick != null) {
            row.isClickable = true
            row.setOnClickListener { onClick() }
        }
        DialogFocus.applyRow(row, focused, focusPalette, rowCorner, density)
        titleView.setTextColor(if (focused) focusPalette.content else ink)
        valueView.setTextColor(if (focused) focusPalette.content else secondary)
        DialogFocus.stripNativeFocus(row)
        return row
    }

    private fun addListRow(view: View) {
        listBox.addView(view, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(0, 0, 0, dp(2))
        })
    }

    private fun applyListFocus(views: List<LinearLayout>, focusedIndex: Int) {
        for (i in views.indices) {
            val focused = i == focusedIndex
            val row = views[i]
            DialogFocus.applyRow(row, focused, focusPalette, rowCorner, density)
            val title = row.getChildAt(0) as? TextView
            val value = row.getChildAt(1) as? TextView
            title?.setTextColor(if (focused) focusPalette.content else ink)
            value?.setTextColor(if (focused) focusPalette.content else secondary)
        }
    }

    private fun ensureVisible(view: View?) {
        if (view == null) return
        scrollView.post {
            // Key-grid cells are grandchildren of listBox, so accumulate offsets up to listBox
            // instead of trusting view.top (which is relative to the immediate parent only).
            var top = 0
            var node: View? = view
            while (node != null && node !== listBox) {
                top += node.top
                node = node.parent as? View
            }
            if (node == null) return@post
            val bottom = top + view.height
            val viewport = scrollView.height
            if (viewport <= 0) return@post
            if (top < scrollView.scrollY) {
                scrollView.scrollTo(0, (top - dp(6)).coerceAtLeast(0))
            } else if (bottom > scrollView.scrollY + viewport) {
                scrollView.scrollTo(0, bottom - viewport + dp(6))
            }
        }
    }

    // ======================================================================================
    //  Header / softkeys
    // ======================================================================================

    private fun updateHeader() {
        when (screen) {
            Screen.MAIN -> {
                titleView.text = activity.getString(R.string.qwerty_title)
                hintView.text = notice ?: activity.getString(R.string.qwerty_subtitle)
            }
            Screen.KEY_PICKER -> {
                titleView.text = activity.getString(R.string.qwerty_key_picker_title)
                val focused = QwertyKey.ALL.getOrNull(keyGridIndex)
                val base = activity.getString(R.string.qwerty_key_picker_hint)
                hintView.text = if (focused != null && isReserved(focused)) {
                    base + "\n" + activity.getString(R.string.qwerty_key_reserved)
                } else base
            }
            Screen.TARGET_PICKER -> {
                titleView.text = activity.getString(R.string.qwerty_target_title)
                val key = pendingKey
                val existing = key?.let { store.targetFor(it) }
                hintView.text = if (key != null && existing != null) {
                    activity.getString(R.string.qwerty_key_replace_hint, key.label, targetLabel(existing))
                } else activity.getString(R.string.qwerty_target_hint)
            }
            Screen.APP_PICKER -> {
                titleView.text = activity.getString(R.string.qwerty_app_picker_title)
                hintView.text = activity.getString(R.string.qwerty_app_picker_hint)
            }
        }
    }

    private fun syncSoftkeys() {
        val labels = if (screen == Screen.MAIN) {
            SoftkeyLabels(
                leftBottom = activity.getString(R.string.qwerty_soft_close),
                center = activity.getString(R.string.qwerty_soft_select)
            )
        } else {
            SoftkeyLabels(
                leftBottom = activity.getString(R.string.qwerty_soft_back),
                center = activity.getString(R.string.qwerty_soft_select),
                rightBottom = activity.getString(R.string.qwerty_soft_cancel)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }

    private fun refreshAll() {
        when (screen) {
            Screen.MAIN -> renderMain(keepFocus = true)
            Screen.KEY_PICKER -> { renderKeyPicker(); }
            Screen.TARGET_PICKER -> renderTargetPicker()
            Screen.APP_PICKER -> renderAppPicker()
        }
    }

    // ======================================================================================
    //  Main list
    // ======================================================================================

    private fun renderMain(keepFocus: Boolean = true) {
        screen = Screen.MAIN
        if (!keepFocus) mainIndex = 0
        listBox.removeAllViews()
        mainViews.clear()
        val rows = ArrayList<MainRow>()
        val bindings = store.bindings()

        fun addRow(kind: MainKind, key: QwertyKey? = null) {
            val index = rows.size
            rows.add(MainRow(kind, key))
            val view = buildMainRow(index, kind, key)
            mainViews.add(view)
            addListRow(view)
        }

        listBox.addView(sectionLabel(activity.getString(R.string.qwerty_section_general)))
        addRow(MainKind.ENABLE)
        addRow(MainKind.THRESHOLD)
        addRow(MainKind.DRAWER_SEARCH)
        listBox.addView(noteLabel(activity.getString(R.string.qwerty_drawer_search_note)))

        listBox.addView(sectionLabel(activity.getString(R.string.qwerty_section_bindings)))
        if (bindings.isEmpty()) {
            listBox.addView(noteLabel(activity.getString(R.string.qwerty_no_bindings)))
        }
        for (key in bindings.keys) addRow(MainKind.BINDING, key)
        addRow(MainKind.ADD)
        listBox.addView(noteLabel(activity.getString(R.string.qwerty_main_note)))

        mainRows = rows
        mainIndex = mainIndex.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        applyListFocus(mainViews, mainIndex)
        updateHeader()
        syncSoftkeys()
        ensureVisible(mainViews.getOrNull(mainIndex))
    }

    private fun mainRowTitle(row: MainRow, bindings: Map<QwertyKey, QwertyShortcutTarget>): String =
        when (row.kind) {
            MainKind.ENABLE -> activity.getString(R.string.qwerty_enable)
            MainKind.THRESHOLD -> activity.getString(R.string.qwerty_threshold)
            MainKind.DRAWER_SEARCH -> activity.getString(R.string.qwerty_drawer_search)
            MainKind.ADD -> activity.getString(R.string.qwerty_add_binding)
            MainKind.BINDING -> {
                val key = row.key ?: QwertyKey.A
                val target = bindings[key]
                if (target == null) key.label
                else activity.getString(R.string.qwerty_binding_value, key.label, targetLabel(target))
            }
        }

    private fun mainRowValue(row: MainRow, bindings: Map<QwertyKey, QwertyShortcutTarget>): String =
        when (row.kind) {
            MainKind.ENABLE ->
                activity.getString(if (store.enabled) R.string.qwerty_value_on else R.string.qwerty_value_off)
            MainKind.THRESHOLD -> activity.getString(R.string.qwerty_value_ms, store.thresholdMs)
            MainKind.DRAWER_SEARCH -> {
                val enabled = DrawerTypeSearchPolicy.isEnabled(prefs)
                val explicit = DrawerTypeSearchPolicy.explicitEnabled(prefs)
                when {
                    explicit == null -> activity.getString(
                        if (enabled) R.string.qwerty_value_on_default else R.string.qwerty_value_off_default
                    )
                    enabled -> activity.getString(R.string.qwerty_value_on)
                    else -> activity.getString(R.string.qwerty_value_off)
                }
            }
            MainKind.BINDING, MainKind.ADD -> "›"
        }

    private fun buildMainRow(index: Int, kind: MainKind, key: QwertyKey?): LinearLayout {
        val bindings = store.bindings()
        val row = MainRow(kind, key)
        return actionRow(mainRowTitle(row, bindings), mainRowValue(row, bindings), index == mainIndex) {
            mainIndex = index
            applyListFocus(mainViews, mainIndex)
            ensureVisible(mainViews.getOrNull(mainIndex))
            activateMain()
        }
    }

    private fun refreshMainValues() {
        val bindings = store.bindings()
        for (i in mainViews.indices) {
            val row = mainRows.getOrNull(i) ?: continue
            val view = mainViews[i]
            (view.getChildAt(0) as? TextView)?.text = mainRowTitle(row, bindings)
            (view.getChildAt(1) as? TextView)?.text = mainRowValue(row, bindings)
        }
        updateHeader()
    }

    private fun isReserved(key: QwertyKey): Boolean {
        val cfg = zes.grh.core.input.DeviceInputConfig(prefs)
        if (cfg.isGarahoPreset || !cfg.singleKeyNav) return false
        return QwertyShortcutModel.reservedForSingleKeyNav(key, true, cfg.navLayout)
    }

    /** Explicit 14-language mapping for [QwertyQuickAction.labelRes] (no raw enum names). */
    private fun actionLabel(action: QwertyQuickAction): String = when (action) {
        QwertyQuickAction.CONTROL_CENTER -> activity.getString(R.string.qwerty_action_control_center)
        QwertyQuickAction.NOTIFICATIONS -> activity.getString(R.string.qwerty_action_notifications)
        QwertyQuickAction.SETTINGS -> activity.getString(R.string.qwerty_action_settings)
        QwertyQuickAction.WIFI -> activity.getString(R.string.qwerty_action_wifi)
        QwertyQuickAction.BLUETOOTH -> activity.getString(R.string.qwerty_action_bluetooth)
        QwertyQuickAction.FLASHLIGHT -> activity.getString(R.string.qwerty_action_flashlight)
        QwertyQuickAction.MUTE -> activity.getString(R.string.qwerty_action_mute)
        QwertyQuickAction.LOCK_SCREEN -> activity.getString(R.string.qwerty_action_lock_screen)
        QwertyQuickAction.DRAWER -> activity.getString(R.string.qwerty_action_drawer)
        QwertyQuickAction.SEARCH -> activity.getString(R.string.qwerty_action_search)
    }

    private fun targetLabel(target: QwertyShortcutTarget): String = when (target) {
        is QwertyShortcutTarget.Action -> actionLabel(target.action)
        is QwertyShortcutTarget.App -> target.label.ifBlank {
            target.component.substringAfterLast('/').ifBlank { target.component }
        }
    }

    private fun activateMain() {
        val row = mainRows.getOrNull(mainIndex) ?: return
        notice = null
        when (row.kind) {
            MainKind.ENABLE -> {
                store.enabled = !store.enabled
                refreshMainValues()
            }
            MainKind.THRESHOLD -> {
                store.thresholdMs = QwertyShortcutModel.nextThreshold(store.thresholdMs)
                refreshMainValues()
            }
            MainKind.DRAWER_SEARCH -> {
                DrawerTypeSearchPolicy.setEnabled(prefs, !DrawerTypeSearchPolicy.isEnabled(prefs))
                refreshMainValues()
            }
            MainKind.ADD -> {
                pendingKey = null
                keyGridIndex = 0
                screen = Screen.KEY_PICKER
                renderKeyPicker()
            }
            MainKind.BINDING -> {
                val key = row.key ?: return
                pendingKey = key
                targetIndex = currentTargetIndex(key)
                targetBackScreen = Screen.MAIN
                screen = Screen.TARGET_PICKER
                renderTargetPicker()
            }
        }
    }

    private fun adjustMain(direction: Int) {
        val row = mainRows.getOrNull(mainIndex) ?: return
        when (row.kind) {
            MainKind.ENABLE -> { store.enabled = !store.enabled; refreshMainValues() }
            MainKind.THRESHOLD -> {
                store.thresholdMs = QwertyShortcutModel.nextThreshold(store.thresholdMs, direction)
                refreshMainValues()
            }
            MainKind.DRAWER_SEARCH -> {
                DrawerTypeSearchPolicy.setEnabled(prefs, !DrawerTypeSearchPolicy.isEnabled(prefs))
                refreshMainValues()
            }
            else -> Unit
        }
    }

    private fun moveMain(delta: Int) {
        val n = mainRows.size
        if (n == 0) return
        mainIndex = ((mainIndex + delta) % n + n) % n
        applyListFocus(mainViews, mainIndex)
        ensureVisible(mainViews.getOrNull(mainIndex))
    }

    // ======================================================================================
    //  Key picker (6 × 6 A–Z / 0–9 grid)
    // ======================================================================================

    private fun renderKeyPicker() {
        screen = Screen.KEY_PICKER
        listBox.removeAllViews()
        keyViews.clear()
        keyGridIndex = keyGridIndex.coerceIn(0, QwertyKey.ALL.lastIndex)
        listBox.addView(noteLabel(activity.getString(R.string.qwerty_key_picker_hint)))
        val bindings = store.bindings()
        for (gridRow in 0 until 6) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (col in 0 until 6) {
                val index = gridRow * 6 + col
                val key = QwertyKey.ALL[index]
                val bound = bindings.containsKey(key)
                val tv = TextView(activity).apply {
                    text = key.label
                    textSize = 16f
                    typeface = FontManager.current
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(12))
                    if (bound) {
                        // Neutral bound-state dot (no Unicode marker); the label stays plain.
                        val dot = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(if (isReserved(key)) dim else secondary)
                            setSize(dp(5), dp(5))
                        }
                        dot.setBounds(0, 0, dp(5), dp(5))
                        setCompoundDrawables(null, null, null, dot)
                        compoundDrawablePadding = dp(2)
                    }
                    isClickable = true
                    setOnClickListener { keyGridIndex = index; selectKeyAt(gridRow * 6 + col) }
                }
                DialogFocus.stripNativeFocus(tv)
                keyViews.add(tv)
                row.addView(tv, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
            listBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                setMargins(dp(6), 0, dp(6), 0)
            })
        }
        applyKeyFocus()
        updateHeader()
        syncSoftkeys()
        ensureVisible(keyViews.getOrNull(keyGridIndex))
    }

    private fun applyKeyFocus() {
        for (i in keyViews.indices) {
            val tv = keyViews[i]
            val focused = i == keyGridIndex
            val key = QwertyKey.ALL[i]
            DialogFocus.applyRow(tv, focused, focusPalette, keyCorner, density)
            tv.setTextColor(
                when {
                    focused -> focusPalette.content
                    isReserved(key) -> dim
                    else -> ink
                }
            )
        }
    }

    private fun moveKeyGrid(dx: Int, dy: Int) {
        val n = QwertyKey.ALL.size
        keyGridIndex = ((keyGridIndex + dx + dy * 6) % n + n) % n
        applyKeyFocus()
        updateHeader()
        ensureVisible(keyViews.getOrNull(keyGridIndex))
    }

    private fun selectKeyAt(index: Int) {
        val key = QwertyKey.ALL.getOrNull(index) ?: return
        if (isReserved(key)) {
            updateHeader()
            return
        }
        pendingKey = key
        targetIndex = currentTargetIndex(key)
        targetBackScreen = Screen.KEY_PICKER
        screen = Screen.TARGET_PICKER
        renderTargetPicker()
    }

    // ======================================================================================
    //  Target picker (actions + choose app + remove)
    // ======================================================================================

    private fun currentTargetIndex(key: QwertyKey): Int {
        val options = buildTargetOptions(key)
        val current = store.targetFor(key) ?: return 0
        return options.indexOfFirst { option ->
            when (option) {
                is TargetOption.Quick ->
                    current is QwertyShortcutTarget.Action && current.action == option.action
                TargetOption.ChooseApp -> current is QwertyShortcutTarget.App
                TargetOption.Clear -> false
            }
        }.coerceAtLeast(0)
    }

    private fun buildTargetOptions(key: QwertyKey?): List<TargetOption> {
        val out = ArrayList<TargetOption>()
        for (action in QwertyQuickAction.values()) out.add(TargetOption.Quick(action))
        out.add(TargetOption.ChooseApp)
        if (key != null && store.targetFor(key) != null) out.add(TargetOption.Clear)
        return out
    }

    private fun renderTargetPicker() {
        screen = Screen.TARGET_PICKER
        listBox.removeAllViews()
        targetViews.clear()
        val key = pendingKey ?: run { screen = Screen.MAIN; renderMain(); return }
        val options = buildTargetOptions(key)
        targetOptions = options
        targetIndex = targetIndex.coerceIn(0, options.lastIndex)
        val current = store.targetFor(key)

        listBox.addView(sectionLabel(activity.getString(R.string.qwerty_section_actions)))
        for (i in options.indices) {
            val option = options[i]
            if (option is TargetOption.ChooseApp) {
                listBox.addView(sectionLabel(activity.getString(R.string.qwerty_section_apps)))
            }
            val title = when (option) {
                is TargetOption.Quick -> actionLabel(option.action)
                TargetOption.ChooseApp -> activity.getString(R.string.qwerty_action_pick_app)
                TargetOption.Clear -> activity.getString(R.string.qwerty_action_clear)
            }
            val marked = when (option) {
                is TargetOption.Quick -> current is QwertyShortcutTarget.Action &&
                    current.action == option.action
                TargetOption.ChooseApp -> current is QwertyShortcutTarget.App
                TargetOption.Clear -> false
            }
            val view = actionRow(title, "", i == targetIndex) {
                targetIndex = i
                applyListFocus(targetViews, targetIndex)
                ensureVisible(targetViews.getOrNull(targetIndex))
                activateTarget()
            }
            // Applied target uses a real radio indicator rather than a text tick prefix.
            val radio = Md2RadioView(activity).apply {
                applyColors(accent, ink)
                selectedState = marked
            }
            view.addView(radio, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(6) })
            targetViews.add(view)
            addListRow(view)
        }
        applyListFocus(targetViews, targetIndex)
        updateHeader()
        syncSoftkeys()
        ensureVisible(targetViews.getOrNull(targetIndex))
    }

    private fun activateTarget() {
        val key = pendingKey ?: return
        val option = targetOptions.getOrNull(targetIndex) ?: return
        when (option) {
            is TargetOption.Quick -> {
                val result = store.bind(key, QwertyShortcutTarget.Action(option.action))
                finishBinding(key, result)
            }
            TargetOption.ChooseApp -> {
                loadApps()
                appIndex = indexOfBoundApp(store.targetFor(key))
                screen = Screen.APP_PICKER
                renderAppPicker()
            }
            TargetOption.Clear -> {
                store.clear(key)
                finishBinding(key, null)
            }
        }
    }

    // ======================================================================================
    //  App picker
    // ======================================================================================

    private fun loadApps() {
        if (appsLoaded) return
        val pm = activity.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        val collator = Collator.getInstance()
        apps = resolved.asSequence()
            .filter { it.activityInfo != null && it.activityInfo.packageName != activity.packageName }
            .map {
                AppChoice(
                    component = it.activityInfo.packageName + "/" + it.activityInfo.name,
                    label = runCatching { it.loadLabel(pm).toString() }.getOrDefault(it.activityInfo.name)
                )
            }
            .distinctBy { it.component }
            .sortedWith(Comparator { a, b -> collator.compare(a.label, b.label) })
            .toList()
        appsLoaded = true
    }

    private fun indexOfBoundApp(target: QwertyShortcutTarget?): Int {
        val app = target as? QwertyShortcutTarget.App ?: return 0
        return apps.indexOfFirst { it.component == app.component }.coerceAtLeast(0)
    }

    private fun renderAppPicker() {
        screen = Screen.APP_PICKER
        listBox.removeAllViews()
        appViews.clear()
        appIndex = appIndex.coerceIn(0, (apps.size - 1).coerceAtLeast(0))
        if (apps.isEmpty()) {
            listBox.addView(noteLabel(activity.getString(R.string.qwerty_app_picker_empty)))
        } else {
            listBox.addView(sectionLabel(activity.getString(R.string.qwerty_section_apps)))
            for (i in apps.indices) {
                val app = apps[i]
                val view = actionRow(app.label, "", i == appIndex) {
                    appIndex = i
                    applyListFocus(appViews, appIndex)
                    ensureVisible(appViews.getOrNull(appIndex))
                    selectAppAt(i)
                }
                appViews.add(view)
                addListRow(view)
            }
        }
        applyListFocus(appViews, appIndex)
        updateHeader()
        syncSoftkeys()
        ensureVisible(appViews.getOrNull(appIndex))
    }

    private fun selectAppAt(index: Int) {
        val key = pendingKey ?: return
        val app = apps.getOrNull(index) ?: return
        val result = store.bind(key, QwertyShortcutTarget.App(app.component, app.label))
        finishBinding(key, result)
    }

    // ======================================================================================
    //  Navigation / key handling
    // ======================================================================================

    /** Returns to the main list focusing the row of [key] (new or edited binding). */
    private fun finishBinding(key: QwertyKey, result: zes.grh.core.input.QwertyBindResult?) {
        pendingKey = null
        notice = null
        if (result != null && !result.applied) {
            notice = when {
                zes.grh.core.input.QwertyConflict.RESERVED_FOR_SINGLE_KEY_NAV in result.conflicts ->
                    activity.getString(R.string.qwerty_key_reserved)
                else -> null
            }
        }
        screen = Screen.MAIN
        val bindings = store.bindings()
        val bindingIndex = bindings.keys.indexOfFirst { it == key }
        // After a successful add/edit focus the binding row; after a removal focus "Add binding".
        mainIndex = if (bindingIndex >= 0) 3 + bindingIndex else 3 + bindings.size
        renderMain()
    }

    private fun handleBack() {
        when (screen) {
            Screen.MAIN -> dialog.dismiss()
            Screen.KEY_PICKER -> {
                pendingKey = null
                screen = Screen.MAIN
                renderMain()
            }
            Screen.TARGET_PICKER -> {
                if (targetBackScreen == Screen.KEY_PICKER) {
                    val key = pendingKey
                    screen = Screen.KEY_PICKER
                    keyGridIndex = if (key != null) QwertyKey.ALL.indexOf(key) else 0
                    renderKeyPicker()
                } else {
                    pendingKey = null
                    screen = Screen.MAIN
                    renderMain()
                }
            }
            Screen.APP_PICKER -> {
                screen = Screen.TARGET_PICKER
                val options = buildTargetOptions(pendingKey)
                targetOptions = options
                targetIndex = options.indexOfFirst { it is TargetOption.ChooseApp }.coerceAtLeast(0)
                renderTargetPicker()
            }
        }
    }

    private fun handleShortPress(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK -> { handleOk(); true }
        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_LEFT_BOTTOM -> { handleBack(); true }
        GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> { handleBack(); true }
        else -> false
    }

    private fun handleOk() {
        when (screen) {
            Screen.MAIN -> activateMain()
            Screen.KEY_PICKER -> selectKeyAt(keyGridIndex)
            Screen.TARGET_PICKER -> activateTarget()
            Screen.APP_PICKER -> selectAppAt(appIndex)
        }
    }

    private fun handleRepeat(key: GarahoKey, repeatCount: Int): Boolean {
        when (screen) {
            Screen.MAIN -> when (key) {
                GarahoKey.DPAD_UP -> moveMain(-1)
                GarahoKey.DPAD_DOWN -> moveMain(1)
                GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT -> {
                    val direction = if (key == GarahoKey.DPAD_LEFT) -1 else 1
                    val kind = mainRows.getOrNull(mainIndex)?.kind
                    // Switches toggle once per physical press; only the numeric threshold cycles
                    // on auto-repeat.
                    if (repeatCount == 0 || kind == MainKind.THRESHOLD) adjustMain(direction)
                }
                else -> return false
            }
            Screen.KEY_PICKER -> when (key) {
                GarahoKey.DPAD_UP -> moveKeyGrid(0, -1)
                GarahoKey.DPAD_DOWN -> moveKeyGrid(0, 1)
                GarahoKey.DPAD_LEFT -> moveKeyGrid(-1, 0)
                GarahoKey.DPAD_RIGHT -> moveKeyGrid(1, 0)
                else -> return false
            }
            Screen.TARGET_PICKER -> when (key) {
                GarahoKey.DPAD_UP -> moveTarget(-1)
                GarahoKey.DPAD_DOWN -> moveTarget(1)
                GarahoKey.DPAD_LEFT -> moveTarget(-1)
                GarahoKey.DPAD_RIGHT -> moveTarget(1)
                else -> return false
            }
            Screen.APP_PICKER -> when (key) {
                GarahoKey.DPAD_UP -> moveApp(-1)
                GarahoKey.DPAD_DOWN -> moveApp(1)
                GarahoKey.DPAD_LEFT -> moveApp(-5)
                GarahoKey.DPAD_RIGHT -> moveApp(5)
                else -> return false
            }
        }
        return true
    }

    private fun moveTarget(delta: Int) {
        val n = targetOptions.size
        if (n == 0) return
        targetIndex = ((targetIndex + delta) % n + n) % n
        applyListFocus(targetViews, targetIndex)
        updateHeader()
        ensureVisible(targetViews.getOrNull(targetIndex))
    }

    private fun moveApp(delta: Int) {
        val n = apps.size
        if (n == 0) return
        appIndex = ((appIndex + delta) % n + n) % n
        applyListFocus(appViews, appIndex)
        ensureVisible(appViews.getOrNull(appIndex))
    }
}
