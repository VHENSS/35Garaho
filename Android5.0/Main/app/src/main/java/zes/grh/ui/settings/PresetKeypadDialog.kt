package zes.grh.ui.settings

import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.R
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.garaho.Md2RowFocus
import zes.grh.garaho.PanelMotion
import zes.grh.ui.launcher.Home
import java.util.Date

/**
 * Keypad-first replacement for the old touch Presets panel (`showPresets`).
 *
 * Screens:
 *  - LIST: "Save current as preset" + every saved preset (name + date/time). D-pad Up/Down
 *    wraps, OK opens; the left-bottom softkey also jumps to save; right softkey / Back closes.
 *  - ACTIONS: Apply or Delete the chosen preset (OK activates, Back returns to the list).
 *  - CONFIRM_DELETE: destructive confirmation ("Delete preset ...?"), focus defaults to Cancel.
 *  - NAME: full physical-keypad name entry using [PresetNameEntry] (T9 phone keypad, D-pad
 *    character picker / caret, mode cycling, clear/delete); OK validates + saves.
 *
 * The persisted `local_presets` JSON, 60-character cap, 30-preset limit, `Presets.apply`
 * semantics and the `SettingsHistory.recordCurrent` snapshot-after-save behavior are unchanged.
 */
internal class PresetKeypadDialog(private val host: Home) {
    private enum class Screen { LIST, ACTIONS, CONFIRM_DELETE, NAME }

    private class FocusRow(
        val root: LinearLayout,
        val title: TextView,
        val subtitle: TextView?,
        val trailing: TextView?
    )

    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)

    private var screen = Screen.LIST
    private var presets: List<Presets.Preset> = emptyList()
    private var listIndex = 0
    private var actionIndex = 0
    private var actionPresetIndex = -1
    private var confirmIndex = 0
    private var nameEntry: PresetNameEntry? = null
    private var nameError = ""

    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var contentBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView
    private var namePreviewView: TextView? = null
    private var nameStatusView: TextView? = null
    private var nameErrorView: TextView? = null
    private val focusRows = ArrayList<FocusRow>()

    private val dialog = object : KeypadDialog(host, keyConfig, host.p) {
        override fun onBackPressed() {
            handleBack()
        }
    }

    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = handleRepeat(key)
            override fun onShortPress(key: GarahoKey): Boolean = handleShort(key)
            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.onFocusGained = { scrollToSelected(false) }
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.window?.setWindowAnimations(0)
        PanelMotion.applyInstant(dialog)
        dialog.bindSoftkeyBar(softBar)
        screen = Screen.LIST
        presets = Presets.read(host.p)
        listIndex = 0
        actionPresetIndex = -1
        nameEntry = null
        nameError = ""
        buildContent()
        refreshFocus()
        updateHeader()
        syncSoftkeys()
        host.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollToSelected(false) }
    }

    // ---------------------------------------------------------------- view construction

    private fun buildUi() {
        root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val header = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(12), style.dp(16), style.dp(8))
        }
        titleView = style.title("", 22f)
        header.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        contentBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(20))
            DialogFocus.blockDescendantFocus(this)
        }
        scrollView = ScrollView(host).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(contentBox, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(host, host.p).apply { applyTheme(style.surface, style.ink, style.accent) }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun buildContent() {
        contentBox.removeAllViews()
        focusRows.clear()
        namePreviewView = null
        nameStatusView = null
        nameErrorView = null
        when (screen) {
            Screen.LIST -> buildListContent()
            Screen.ACTIONS -> buildActionsContent()
            Screen.CONFIRM_DELETE -> buildConfirmContent()
            Screen.NAME -> buildNameContent()
        }
    }

    private fun buildListContent() {
        contentBox.addView(
            style.note(host.getString(R.string.backup_preset_range), style.secondary).apply {
                setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(6))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        addFocusRow(
            title = host.getString(R.string.backup_preset_save),
            subtitle = null,
            trailing = "›"
        )
        if (presets.isEmpty()) {
            contentBox.addView(
                style.note(host.getString(R.string.backup_preset_empty), style.secondary).apply {
                    setPadding(style.dp(22), style.dp(6), style.dp(10), style.dp(6))
                },
                LinearLayout.LayoutParams(-1, -2)
            )
        } else {
            presets.forEachIndexed { index, preset ->
                addFocusRow(
                    title = preset.name,
                    subtitle = stamp(preset.time),
                    trailing = "▶"
                )
            }
        }
        contentBox.addView(
            style.note(host.getString(R.string.backup_preset_apply_hint), style.secondary).apply {
                setPadding(style.dp(10), style.dp(10), style.dp(10), style.dp(4))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
    }

    private fun buildActionsContent() {
        val preset = presets.getOrNull(actionPresetIndex)
        if (preset == null) {
            screen = Screen.LIST
            buildListContent()
            return
        }
        contentBox.addView(
            style.note(preset.name, style.secondary).apply {
                setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(2))
                textSize = 13.5f
                setTextColor(style.ink)
                typeface = style.typeface(true)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        contentBox.addView(
            style.note(stamp(preset.time), style.secondary).apply {
                setPadding(style.dp(10), 0, style.dp(10), style.dp(6))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        contentBox.addView(
            style.note(host.getString(R.string.backup_preset_range), style.dim).apply {
                setPadding(style.dp(10), style.dp(4), style.dp(10), style.dp(8))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        addFocusRow(host.getString(R.string.v_apply), null, "›")
        addFocusRow(host.getString(R.string.backup_preset_delete), null, "›")
    }

    private fun buildConfirmContent() {
        val preset = presets.getOrNull(actionPresetIndex)
        if (preset == null) {
            screen = Screen.LIST
            buildListContent()
            return
        }
        contentBox.addView(
            style.body(host.getString(R.string.backup_preset_confirm_delete, preset.name), 14f, style.ink).apply {
                setPadding(style.dp(10), style.dp(10), style.dp(10), style.dp(12))
                setLineSpacing(0f, 1.15f)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        addFocusRow(host.getString(R.string.z_cancel), null, null)
        addFocusRow(host.getString(R.string.backup_preset_delete), null, null)
    }

    private fun buildNameContent() {
        val entry = nameEntry ?: return
        contentBox.addView(
            style.section(host.getString(R.string.backup_preset_name)),
            LinearLayout.LayoutParams(-1, -2)
        )
        val preview = TextView(host).apply {
            text = entry.preview()
            textSize = 18f
            typeface = style.typeface(true)
            setTextColor(style.ink)
            minHeight = style.dp(30)
            setLineSpacing(0f, 1.1f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, style.dp(6), 0, style.dp(6))
        }
        namePreviewView = preview
        contentBox.addView(
            preview,
            LinearLayout.LayoutParams(-1, -2).apply {
                leftMargin = style.dp(2)
                rightMargin = style.dp(2)
            }
        )
        val nameStatus = TextView(host).apply {
            textSize = 11.5f
            typeface = style.typeface()
            setTextColor(style.secondary)
            setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(2))
        }
        nameStatusView = nameStatus
        contentBox.addView(nameStatus, LinearLayout.LayoutParams(-1, -2))
        val errorView = TextView(host).apply {
            textSize = 12.5f
            typeface = style.typeface(true)
            setTextColor(style.dangerText)
            setPadding(style.dp(10), style.dp(2), style.dp(10), style.dp(2))
            minHeight = style.dp(20)
        }
        nameErrorView = errorView
        contentBox.addView(errorView, LinearLayout.LayoutParams(-1, -2))
        contentBox.addView(
            style.note(host.getString(R.string.garaho_motion_number_hint), style.secondary).apply {
                setPadding(style.dp(10), style.dp(6), style.dp(10), style.dp(6))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        contentBox.addView(
            style.note(host.getString(R.string.backup_preset_range), style.dim).apply {
                setPadding(style.dp(10), style.dp(4), style.dp(10), style.dp(4))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        refreshNameViews()
    }

    private fun addFocusRow(title: String, subtitle: String?, trailing: String?): FocusRow {
        val titleView = TextView(host).apply {
            text = title
            textSize = 14.5f
            typeface = style.typeface(true)
            setTextColor(style.ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val subtitleView = subtitle?.let { value ->
            TextView(host).apply {
                text = value
                textSize = 11.5f
                typeface = style.typeface()
                setTextColor(style.secondary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, style.dp(2), 0, 0)
            }
        }
        val trailingView = trailing?.let { value ->
            TextView(host).apply {
                text = value
                textSize = 16f
                typeface = style.typeface()
                gravity = Gravity.CENTER
                setTextColor(style.secondary)
                setPadding(style.dp(6), 0, style.dp(2), 0)
            }
        }
        val textColumn = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(4), 0, style.dp(4), 0)
        }
        textColumn.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        if (subtitleView != null) textColumn.addView(subtitleView, LinearLayout.LayoutParams(-1, -2))
        val rowRoot = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = if (subtitleView == null) style.dp(50) else style.dp(58)
            setPadding(style.dp(6), style.dp(7), style.dp(6), style.dp(7))
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        rowRoot.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailingView != null) rowRoot.addView(trailingView, LinearLayout.LayoutParams(-2, -2))
        val row = FocusRow(rowRoot, titleView, subtitleView, trailingView)
        focusRows += row
        contentBox.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(2) })
        return row
    }

    private fun stamp(time: Long): String =
        DateFormat.getMediumDateFormat(host).format(Date(time)) + "  " +
            DateFormat.getTimeFormat(host).format(Date(time))

    // ---------------------------------------------------------------- rendering

    private fun activeIndex(): Int = when (screen) {
        Screen.LIST -> listIndex
        Screen.ACTIONS -> actionIndex
        Screen.CONFIRM_DELETE -> confirmIndex
        Screen.NAME -> -1
    }

    private fun refreshFocus() {
        val active = activeIndex()
        for (i in focusRows.indices) {
            val row = focusRows[i]
            val focused = i == active
            Md2RowFocus.apply(row.root, focused, style.surface, style.accent, style.density)
            row.title.setTextColor(style.ink)
            row.subtitle?.setTextColor(style.secondary)
            row.trailing?.setTextColor(style.secondary)
        }
    }

    private fun updateHeader() {
        if (!::titleView.isInitialized) return
        when (screen) {
            Screen.LIST -> titleView.text = host.getString(R.string.backup_presets_title)
            Screen.ACTIONS ->
                titleView.text = presets.getOrNull(actionPresetIndex)?.name ?: host.getString(R.string.backup_presets_title)
            Screen.CONFIRM_DELETE -> titleView.text = host.getString(R.string.backup_preset_delete)
            Screen.NAME -> titleView.text = host.getString(R.string.backup_preset_save)
        }
    }

    private fun syncSoftkeys() {
        if (!::softBar.isInitialized) return
        val labels = when (screen) {
            Screen.LIST -> SoftkeyLabels(
                leftBottom = host.getString(R.string.backup_preset_save),
                center = host.getString(R.string.gui_s_023),
                rightBottom = host.getString(R.string.z_done)
            )
            Screen.ACTIONS, Screen.CONFIRM_DELETE -> SoftkeyLabels(
                leftBottom = host.getString(R.string.z_back),
                center = host.getString(R.string.gui_s_023),
                rightBottom = host.getString(R.string.z_cancel)
            )
            Screen.NAME -> SoftkeyLabels(
                leftTop = nameEntry?.modeLabel.orEmpty(),
                leftBottom = host.getString(R.string.widget_clock_remove),
                center = host.getString(R.string.ce_soft_apply),
                rightTop = host.getString(R.string.ce_soft_clear),
                rightBottom = host.getString(R.string.ce_soft_cancel)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }

    private fun refreshNameViews() {
        val entry = nameEntry ?: return
        namePreviewView?.text = entry.preview()
        nameStatusView?.text = entry.modeLabel
        nameErrorView?.text = nameError
        updateHeader()
        syncSoftkeys()
    }

    // ---------------------------------------------------------------- navigation

    private fun switchTo(next: Screen) {
        if (screen == next) return
        screen = next
        if (next == Screen.CONFIRM_DELETE) confirmIndex = 0
        dialog.keyController.repeatableKeys = if (next == Screen.NAME) {
            setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT)
        } else {
            setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        }
        buildContent()
        refreshFocus()
        updateHeader()
        syncSoftkeys()
        dialog.keyController.barrier()
        scrollView.post {
            scrollView.scrollTo(0, 0)
            scrollToSelected(false)
        }
    }

    private fun moveFocus(delta: Int) {
        if (focusRows.isEmpty() || activeIndex() < 0) return
        val next = PresetNavModel.wrap(activeIndex(), delta, focusRows.size)
        when (screen) {
            Screen.LIST -> listIndex = next
            Screen.ACTIONS -> actionIndex = next
            Screen.CONFIRM_DELETE -> confirmIndex = next
            Screen.NAME -> return
        }
        refreshFocus()
        updateHeader()
        scrollToSelected(true)
    }

    private fun openNameEntry() {
        val count = presets.size
        nameEntry = PresetNameEntry(host.getString(R.string.backup_preset_default_name, count + 1))
        nameError = ""
        switchTo(Screen.NAME)
    }

    private fun cancelName() {
        nameEntry = null
        nameError = ""
        switchTo(Screen.LIST)
    }

    private fun submitName() {
        val entry = nameEntry ?: return
        val cleaned = entry.submit()
        if (PresetNameRules.issue(cleaned) == PresetNameIssue.EMPTY) {
            nameError = host.getString(R.string.backup_preset_name_empty)
            refreshNameViews()
            return
        }
        if (!Presets.save(host.p, cleaned)) {
            nameError = host.getString(R.string.z_failed)
            refreshNameViews()
            return
        }
        SettingsHistory.recordCurrent(host)
        host.toast(R.string.backup_preset_saved)
        presets = Presets.read(host.p)
        listIndex = PresetNavModel.rowAfterSave(presets.size)
        nameEntry = null
        nameError = ""
        switchTo(Screen.LIST)
    }

    private fun openActions(presetIndex: Int) {
        if (presetIndex !in presets.indices) return
        actionPresetIndex = presetIndex
        actionIndex = 0
        switchTo(Screen.ACTIONS)
    }

    private fun backToList() {
        presets = Presets.read(host.p)
        listIndex = listIndex.coerceIn(0, presets.size)
        actionPresetIndex = -1
        if (screen == Screen.LIST) {
            buildContent()
            refreshFocus()
            updateHeader()
            syncSoftkeys()
        } else {
            switchTo(Screen.LIST)
        }
    }

    private fun activateListRow() {
        if (listIndex == PresetNavModel.ROW_SAVE) openNameEntry()
        else openActions(listIndex - 1)
    }

    private fun activateAction() {
        val preset = presets.getOrNull(actionPresetIndex) ?: return
        if (actionIndex == 0) {
            if (Presets.apply(host.p, preset)) {
                host.toast(R.string.backup_preset_applied)
                dialog.dismiss()
                host.recreate()
            } else {
                host.toast(R.string.z_failed)
            }
        } else {
            confirmIndex = 0
            switchTo(Screen.CONFIRM_DELETE)
        }
    }

    private fun activateConfirmDelete() {
        if (confirmIndex != 1) {
            switchTo(Screen.ACTIONS)
            return
        }
        val presetIndex = actionPresetIndex
        if (presetIndex !in presets.indices) {
            switchTo(Screen.LIST)
            return
        }
        if (!Presets.delete(host.p, presetIndex)) {
            host.toast(R.string.z_failed)
            switchTo(Screen.ACTIONS)
            return
        }
        presets = Presets.read(host.p)
        listIndex = PresetNavModel.rowAfterDelete(presetIndex, presets.size)
        actionPresetIndex = -1
        switchTo(Screen.LIST)
    }

    private fun handleBack() {
        if (!dialog.isShowing) return
        when (screen) {
            Screen.LIST -> dialog.dismiss()
            Screen.ACTIONS -> backToList()
            Screen.CONFIRM_DELETE -> switchTo(Screen.ACTIONS)
            Screen.NAME -> cancelName()
        }
    }

    private fun handleRepeat(key: GarahoKey): Boolean = when (screen) {
        Screen.NAME -> handleNameRepeat(key)
        else -> when (key) {
            GarahoKey.DPAD_UP -> {
                moveFocus(-1); true
            }
            GarahoKey.DPAD_DOWN -> {
                moveFocus(1); true
            }
            else -> false
        }
    }

    private fun handleNameRepeat(key: GarahoKey): Boolean {
        val entry = nameEntry ?: return false
        val handled = when (key) {
            GarahoKey.DPAD_LEFT -> entry.cursorLeft()
            GarahoKey.DPAD_RIGHT -> entry.cursorRight()
            GarahoKey.DPAD_UP -> entry.step(-1)
            GarahoKey.DPAD_DOWN -> entry.step(1)
            else -> false
        }
        if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT ||
            key == GarahoKey.DPAD_UP || key == GarahoKey.DPAD_DOWN
        ) {
            if (handled) nameError = ""
            refreshNameViews()
            return true
        }
        return false
    }

    private fun handleNameShort(key: GarahoKey): Boolean {
        val entry = nameEntry ?: return false
        when (key) {
            GarahoKey.OK -> submitName()
            GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> cancelName()
            GarahoKey.SOFT_LEFT_TOP -> {
                entry.cycleMode(); nameError = ""; refreshNameViews()
            }
            GarahoKey.SOFT_LEFT_BOTTOM -> {
                entry.delete(); nameError = ""; refreshNameViews()
            }
            GarahoKey.SOFT_RIGHT_TOP, GarahoKey.STAR -> {
                entry.clear(); nameError = ""; refreshNameViews()
            }
            GarahoKey.POUND -> {
                entry.delete(); nameError = ""; refreshNameViews()
            }
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT -> return true
            else -> {
                if (key.isDigit) {
                    entry.digit(key.digitValue)
                    nameError = ""
                    refreshNameViews()
                } else return false
            }
        }
        return true
    }

    private fun handleShort(key: GarahoKey): Boolean = when (screen) {
        Screen.LIST -> when (key) {
            GarahoKey.OK -> {
                activateListRow(); true
            }
            GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                dialog.dismiss(); true
            }
            GarahoKey.SOFT_LEFT_BOTTOM -> {
                openNameEntry(); true
            }
            GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP, GarahoKey.STAR, GarahoKey.POUND -> true
            else -> false
        }
        Screen.ACTIONS -> when (key) {
            GarahoKey.OK -> {
                activateAction(); true
            }
            GarahoKey.DPAD_LEFT -> {
                moveFocus(-1); true
            }
            GarahoKey.DPAD_RIGHT -> {
                moveFocus(1); true
            }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM -> {
                backToList(); true
            }
            GarahoKey.SOFT_RIGHT_BOTTOM -> {
                dialog.dismiss(); true
            }
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
            else -> false
        }
        Screen.CONFIRM_DELETE -> when (key) {
            GarahoKey.OK -> {
                activateConfirmDelete(); true
            }
            GarahoKey.DPAD_LEFT -> {
                moveFocus(-1); true
            }
            GarahoKey.DPAD_RIGHT -> {
                moveFocus(1); true
            }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM -> {
                switchTo(Screen.ACTIONS); true
            }
            GarahoKey.SOFT_RIGHT_BOTTOM -> {
                dialog.dismiss(); true
            }
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
            else -> false
        }
        Screen.NAME -> handleNameShort(key)
    }

    // ---------------------------------------------------------------- scrolling

    private fun topInStack(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== contentBox) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToSelected(smooth: Boolean) {
        if (!::scrollView.isInitialized) return
        val target: View? = if (screen == Screen.NAME) null else focusRows.getOrNull(activeIndex())?.root
        if (target == null) {
            if (screen == Screen.NAME) scrollView.post { scrollView.scrollTo(0, 0) }
            return
        }
        scrollView.post {
            if (!::scrollView.isInitialized || target.parent == null) return@post
            val viewport = scrollView.height
            if (viewport <= 0) return@post
            val top = topInStack(target)
            val bottom = top + target.height
            val current = scrollView.scrollY
            val destination = when {
                top < current + style.dp(2) -> (top - style.dp(4)).coerceAtLeast(0)
                bottom > current + viewport - style.dp(2) -> (bottom - viewport + style.dp(6)).coerceAtLeast(0)
                else -> -1
            }
            if (destination >= 0) {
                if (smooth) scrollView.smoothScrollTo(0, destination) else scrollView.scrollTo(0, destination)
            }
        }
    }
}
