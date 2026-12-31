package zes.grh.ui.settings

import android.content.Context
import android.text.TextUtils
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
import zes.grh.ui.launcher.BackupArchive
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.BackupLocalStore
import zes.grh.ui.launcher.Home
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keypad-first "Backup & presets" hub. The local list is always visible at the top,
 * even when no presets exist: create an app-private `.vhlbackup`, pick a saved backup
 * for details/restore/export/delete, then the SAF fine-grained export/import and the
 * local layout/appearance presets below. D-pad Up/Down wraps, OK activates, Back closes.
 */
internal class BackupHubDialog(private val host: Home) {
    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)

    private enum class Kind { CREATE, ENTRY, IMPORT, EXPORT, PRESETS }

    private class RowView(
        val root: LinearLayout,
        val title: TextView,
        val detail: TextView?,
        val arrow: TextView?,
        val kind: Kind,
        val entry: BackupLocalStore.Entry? = null
    )

    private var index = 0
    private var entries: List<BackupLocalStore.Entry> = emptyList()
    private var loaded = false
    private var busy = false
    private var feedback: String? = null
    private lateinit var root: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var softBar: SoftkeyBarView
    private val rows = ArrayList<RowView>()

    private val dialog = object : KeypadDialog(host, keyConfig, host.p) {
        override fun onBackPressed() {
            if (!busy && isShowing) dismiss()
        }
    }

    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (busy) return true
                return when (key) {
                    GarahoKey.DPAD_UP -> { move(-1); true }
                    GarahoKey.DPAD_DOWN -> { move(1); true }
                    else -> false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                if (busy) return true
                return when (key) {
                    GarahoKey.OK -> { activate(); true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { dialog.dismiss(); true }
                    GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
                    GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> true
                    else -> false
                }
            }

            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        dialog.onFocusGained = { scrollToSelected(false) }
        buildUi()
        rebuildContent()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.window?.setWindowAnimations(0)
        PanelMotion.applyInstant(dialog)
        dialog.bindSoftkeyBar(softBar)
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                center = host.getString(R.string.gui_s_023),
                rightBottom = host.getString(R.string.z_back)
            )
        )
        refreshFocus()
        host.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollToSelected(false) }
        loadEntries()
    }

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
        titleView = style.title(host.getString(R.string.backup_center), 22f)
        header.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        stack = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(8), style.dp(2), style.dp(8), style.dp(20))
            DialogFocus.blockDescendantFocus(this)
        }
        scrollView = ScrollView(host).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(stack, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(host, host.p).apply { applyTheme(style.surface, style.ink, style.accent) }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun section(textRes: Int) = style.section(host.getString(textRes)).apply {
        setPadding(style.dp(8), style.dp(18), style.dp(8), style.dp(4))
    }

    private fun caption(text: CharSequence) = style.body(text, 12.5f, style.secondary).apply {
        setLineSpacing(0f, 1.16f)
        setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(8))
        setFontFeatureSettings("tnum")
    }

    private fun rebuildContent() {
        stack.removeAllViews()
        rows.clear()

        stack.addView(section(R.string.backup_local_section), LinearLayout.LayoutParams(-1, -2))
        addActionRow(Kind.CREATE, R.string.backup_local_create, R.string.backup_local_create_hint)
        feedback?.let { message ->
            stack.addView(
                style.body(message, 12.5f, style.secondary).apply {
                    setLineSpacing(0f, 1.16f)
                    setPadding(style.dp(8), style.dp(2), style.dp(8), style.dp(6))
                    setFontFeatureSettings("tnum")
                },
                LinearLayout.LayoutParams(-1, -2)
            )
        }

        stack.addView(section(R.string.backup_local_saved), LinearLayout.LayoutParams(-1, -2))
        when {
            !loaded -> stack.addView(caption(host.getString(R.string.backup_local_loading)), LinearLayout.LayoutParams(-1, -2))
            entries.isEmpty() -> stack.addView(caption(host.getString(R.string.backup_local_empty)), LinearLayout.LayoutParams(-1, -2))
            else -> entries.forEach { addEntryRow(it) }
        }

        stack.addView(section(R.string.backup_local_section_io), LinearLayout.LayoutParams(-1, -2))
        addActionRow(Kind.IMPORT, R.string.backup_local_import)
        addActionRow(Kind.EXPORT, R.string.backup_export_entry)

        stack.addView(section(R.string.backup_local_section_presets), LinearLayout.LayoutParams(-1, -2))
        addActionRow(Kind.PRESETS, R.string.backup_presets_title)
    }

    private fun rowTitle(text: CharSequence, danger: Boolean = false, tnum: Boolean = false) = TextView(host).apply {
        this.text = text
        textSize = 15f
        typeface = style.typeface(true)
        setTextColor(if (danger) style.dangerText else style.ink)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (tnum) setFontFeatureSettings("tnum")
    }

    private fun rowDetail(text: CharSequence) = TextView(host).apply {
        this.text = text
        textSize = 12.5f
        typeface = style.typeface(false)
        setTextColor(style.secondary)
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        setLineSpacing(0f, 1.16f)
        setPadding(0, style.dp(2), 0, 0)
        setFontFeatureSettings("tnum")
    }

    private fun addActionRow(kind: Kind, titleRes: Int, hintRes: Int? = null) {
        val title = rowTitle(host.getString(titleRes))
        val detail = hintRes?.let { rowDetail(host.getString(it)) }
        addRow(kind, null, title, detail)
    }

    private fun addEntryRow(entry: BackupLocalStore.Entry) {
        val titleText = if (entry.valid) entry.timeLabel else host.getString(R.string.backup_local_invalid)
        val detailText = if (entry.valid) {
            host.getString(R.string.backup_local_meta, localBackupSize(host, entry.sizeBytes), entry.leafIds.size) +
                " · " + localBackupCategorySummary(host, entry.leafIds)
        } else host.getString(R.string.backup_local_invalid_hint)
        addRow(Kind.ENTRY, entry, rowTitle(titleText, danger = !entry.valid, tnum = true), rowDetail(detailText))
    }

    private fun addRow(kind: Kind, entry: BackupLocalStore.Entry?, title: TextView, detail: TextView?) {
        val arrow = TextView(host).apply {
            text = "›"
            textSize = 18f
            typeface = style.typeface()
            gravity = Gravity.CENTER
            setTextColor(style.secondary)
            setPadding(style.dp(4), 0, style.dp(2), 0)
        }
        val column = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, LinearLayout.LayoutParams(-1, -2))
            if (detail != null) addView(detail, LinearLayout.LayoutParams(-1, -2))
        }
        val rowRoot = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(52)
            setPadding(style.dp(8), style.dp(9), style.dp(6), style.dp(9))
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        rowRoot.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(arrow, LinearLayout.LayoutParams(style.dp(22), -2))
        stack.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = style.dp(1) })
        rows += RowView(rowRoot, title, detail, arrow, kind, entry)
    }

    private fun rowKey(row: RowView): String = row.kind.ordinal.toString() + ":" + (row.entry?.id ?: "")

    private fun refreshFocus() {
        for (i in rows.indices) {
            val row = rows[i]
            val focused = i == index
            zes.grh.garaho.Md2RowFocus.apply(row.root, focused, style.surface, style.accent, style.density)
        }
    }

    private fun move(delta: Int) {
        if (rows.isEmpty() || busy) return
        index = ((index + delta) % rows.size + rows.size) % rows.size
        refreshFocus()
        scrollToSelected(true)
    }

    private fun activate() {
        val row = rows.getOrNull(index) ?: return
        when (row.kind) {
            Kind.CREATE -> createLocalBackup()
            Kind.ENTRY -> row.entry?.let { entry ->
                LocalBackupActionsDialog(
                    host, entry,
                    onRestore = { performRestore(it) },
                    onDeleted = { afterDelete(it) }
                ).show()
            }
            Kind.IMPORT -> if (host.locked) host.toast(R.string.z_locked) else backupStartImportPicker(host)
            Kind.EXPORT -> backupStartExportSelection(host)
            Kind.PRESETS -> showPresets(host)
        }
    }

    private fun loadEntries() {
        host.scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { BackupLocalStore.list(host) }.getOrDefault(emptyList())
            }
            if (!dialog.isShowing) return@launch
            entries = list
            loaded = true
            val previous = rows.getOrNull(index)?.let(::rowKey)
            rebuildContent()
            index = rows.indexOfFirst { rowKey(it) == previous }.takeIf { it >= 0 }
                ?: index.coerceIn(0, maxOf(0, rows.lastIndex))
            refreshFocus()
            scrollToSelected(false)
        }
    }

    private fun createLocalBackup() {
        if (busy) return
        busy = true
        feedback = host.getString(R.string.backup_local_creating)
        val previous = rows.getOrNull(index)?.let(::rowKey)
        rebuildContent()
        index = rows.indexOfFirst { rowKey(it) == previous }.takeIf { it >= 0 }
            ?: index.coerceIn(0, maxOf(0, rows.lastIndex))
        refreshFocus()
        scrollToSelected(false)
        host.scope.launch {
            val privatePrefs = host.getSharedPreferences("weather_private", Context.MODE_PRIVATE)
            val result = withContext(Dispatchers.IO) { BackupLocalStore.create(host, host.p, privatePrefs) }
            if (!dialog.isShowing) return@launch
            busy = false
            if (result.ok) {
                entries = withContext(Dispatchers.IO) {
                    runCatching { BackupLocalStore.list(host) }.getOrDefault(entries)
                }
                loaded = true
                val created = result.entry
                feedback = host.getString(
                    R.string.backup_local_created,
                    created?.timeLabel ?: result.timeLabel,
                    localBackupCategorySummary(host, created?.leafIds.orEmpty()),
                    created?.leafIds?.size ?: 0
                )
                rebuildContent()
                index = rows.indexOfFirst { it.entry?.id == created?.id }.takeIf { it >= 0 } ?: 0
            } else {
                feedback = host.getString(R.string.backup_local_create_failed)
                rebuildContent()
            }
            refreshFocus()
            scrollToSelected(true)
        }
    }

    private fun performRestore(entry: BackupLocalStore.Entry) {
        if (busy) return
        if (host.locked) { host.toast(R.string.z_locked); return }
        busy = true
        feedback = host.getString(R.string.backup_local_restoring)
        rebuildContent()
        index = index.coerceIn(0, maxOf(0, rows.lastIndex))
        refreshFocus()
        scrollToSelected(false)
        val previousLanguage = host.p.getString("lang", "").orEmpty()
        host.scope.launch {
            val privatePrefs = host.getSharedPreferences("weather_private", Context.MODE_PRIVATE)
            val selected = entry.leafIds.toSet()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val weatherBefore = BackupCatalog.readWeatherEndpoint(host.p, privatePrefs)
                    val restored = BackupArchive.restoreLocal(entry.file, host.p, privatePrefs, selected, host.filesDir)
                    // F1: never pair an existing BYOK key with a host/source just changed by the archive.
                    BackupCatalog.clearUnbackedWeatherKeys(host.p, privatePrefs, selected, weatherBefore)
                    restored
                }
            }
            if (!dialog.isShowing) return@launch
            val restored = result.getOrNull()
            busy = false
            if (restored == null) {
                feedback = host.getString(R.string.backup_restore_failed)
                rebuildContent()
                index = index.coerceIn(0, maxOf(0, rows.lastIndex))
                refreshFocus()
                scrollToSelected(false)
                return@launch
            }
            dialog.dismiss()
            refreshAfterRestore(host)
            runCatching { zes.grh.core.systembars.OrientationPolicyHelper.apply(host, host.p) }
            val groups = groupTitles(host, restored.leaves)
            var message = host.getString(R.string.backup_local_restored_summary, restored.fields, restored.files, groups)
            if (restored.systemFailed) message += "\n\n" + host.getString(R.string.backup_restore_system_failed)
            showBackupResult(host, R.string.backup_restore_success, message) {
                val current = host.p.getString("lang", "").orEmpty()
                if (current != previousLanguage) host.language(current) else host.recreate()
            }
        }
    }

    private fun afterDelete(entry: BackupLocalStore.Entry) {
        val oldRow = rows.indexOfFirst { it.entry?.id == entry.id }.takeIf { it >= 0 } ?: index
        feedback = host.getString(R.string.backup_local_deleted)
        host.scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { BackupLocalStore.list(host) }.getOrDefault(emptyList())
            }
            if (!dialog.isShowing) return@launch
            entries = list
            loaded = true
            rebuildContent()
            index = oldRow.coerceIn(0, maxOf(0, rows.lastIndex))
            refreshFocus()
            scrollToSelected(false)
        }
    }

    private fun topInStack(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== stack) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToSelected(smooth: Boolean) {
        val target = rows.getOrNull(index)?.root ?: return
        if (!::scrollView.isInitialized) return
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

/**
 * Keypad-first category selection for both backup export and restore.
 *
 *  - The whole [BackupCatalog] hierarchy is kept: group -> composite section -> leaf.
 *  - D-pad Up/Down walks the visible rows with wrap and long-press repeat; Left collapses or
 *    moves to the parent; Right expands (and steps into the first child when already open);
 *    OK toggles the focused leaf or the whole subtree; the four physical softkeys select all,
 *    invert, clear and confirm.
 *  - Confirming never acts immediately: a second, explicit confirmation screen shows the
 *    selected count + overwrite/sensitive notes, and only then calls [onConfirm]. Restore
 *    defaults its focus to Cancel; export defaults to the export action.
 *  - Every leaf, section and group can be selected independently; a partial branch shows
 *    "–" and OK selects all of it, matching the old tri-state checkbox behaviour.
 */
internal class BackupSelectDialog(
    private val host: Home,
    private val mode: Mode,
    private val heading: String,
    private val hint: String,
    available: Set<String>,
    initial: Set<String>,
    private val showSensitiveNote: Boolean,
    private val showSystemNote: Boolean,
    private val confirmLabel: Int,
    private val onConfirm: (Set<String>) -> Unit
) {
    enum class Mode { EXPORT, RESTORE }

    private enum class Screen { SELECT, CONFIRM }

    private class SelectRowView(
        val node: BackupChoiceTree.Node,
        val root: LinearLayout,
        val box: zes.grh.garaho.Md2CheckboxView,
        val title: TextView,
        val arrow: TextView
    )

    private class ConfirmRowView(val root: LinearLayout, val title: TextView)

    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)
    private val tree = BackupChoiceTree.build(available, BackupCatalog.groups)
    private val state = BackupSelectionState(available, tree, initial)

    private var screen = Screen.SELECT
    private var confirmIndex = 0
    private var confirmed = false
    private lateinit var root: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var selectBox: LinearLayout
    private lateinit var listBox: LinearLayout
    private lateinit var confirmBox: LinearLayout
    private lateinit var softBar: SoftkeyBarView
    private val rowViews = LinkedHashMap<String, SelectRowView>()
    private val confirmRows = ArrayList<ConfirmRowView>()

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
        screen = Screen.SELECT
        selectBox.visibility = View.VISIBLE
        confirmBox.visibility = View.GONE
        rebuildSelectRows()
        refreshSelection()
        refreshFocus()
        updateHeader()
        syncSoftkeys()
        host.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollToSelected(false) }
    }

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
        statusView = style.status("")
        val titleRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
            addView(statusView, LinearLayout.LayoutParams(-2, -2))
        }
        header.addView(titleRow, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        stack = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        selectBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(20))
            DialogFocus.blockDescendantFocus(this)
        }
        selectBox.addView(
            style.body(hint, 11.5f, style.secondary).apply {
                setPadding(style.dp(10), style.dp(4), style.dp(10), style.dp(4))
                setLineSpacing(0f, 1.12f)
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        if (showSensitiveNote) {
            selectBox.addView(
                style.note(host.getString(R.string.backup_sensitive), style.accentText),
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        if (showSystemNote) {
            selectBox.addView(
                style.note(host.getString(R.string.backup_system_wall_note)),
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        listBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, style.dp(5), 0, 0)
            DialogFocus.blockDescendantFocus(this)
        }
        selectBox.addView(listBox, LinearLayout.LayoutParams(-1, -2))

        confirmBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(16), style.dp(8), style.dp(16), style.dp(20))
            visibility = View.GONE
            DialogFocus.blockDescendantFocus(this)
        }
        stack.addView(selectBox, LinearLayout.LayoutParams(-1, -2))
        stack.addView(confirmBox, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(host).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(stack, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(host, host.p).apply { applyTheme(style.surface, style.ink, style.accent) }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    // ---------------------------------------------------------------- row construction

    private fun rebuildSelectRows() {
        listBox.removeAllViews()
        rowViews.clear()
        for (node in state.visible) {
            val row = makeSelectRow(node)
            rowViews[node.key] = row
            listBox.addView(row.root, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(2) })
        }
    }

    private fun makeSelectRow(node: BackupChoiceTree.Node): SelectRowView {
        val box = zes.grh.garaho.Md2CheckboxView(host).apply {
            applyColors(style.accentText, style.ink)
        }
        val title = TextView(host).apply {
            text = selectTitle(node)
            textSize = if (node.expandable) 14.2f else 13.2f
            typeface = style.typeface(node.expandable)
            setTextColor(if (node.sensitive) style.accentText else style.ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(style.dp(4), 0, style.dp(6), 0)
            setLineSpacing(0f, 1.05f)
        }
        val arrow = TextView(host).apply {
            textSize = 13f
            typeface = style.typeface()
            gravity = Gravity.CENTER
            setTextColor(style.secondary)
            setPadding(style.dp(2), 0, style.dp(2), 0)
        }
        val indent = style.dp(18 + node.depth * 12)
        val rowRoot = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(44)
            setPadding(indent, style.dp(7), style.dp(6), style.dp(7))
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        rowRoot.addView(box, LinearLayout.LayoutParams(style.dp(22), style.dp(22)).apply { marginEnd = style.dp(6) })
        rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(arrow, LinearLayout.LayoutParams(style.dp(16), -2))
        return SelectRowView(node, rowRoot, box, title, arrow)
    }

    private fun selectTitle(node: BackupChoiceTree.Node): String {
        val base = BackupChoiceLabels.title(host, node)
        return if (node.sensitive) base + "  ·  " + host.getString(R.string.backup_sensitive_short) else base
    }

    private fun rebuildConfirmRows() {
        confirmBox.removeAllViews()
        confirmRows.clear()
        confirmBox.addView(
            style.body(
                host.getString(if (mode == Mode.RESTORE) R.string.backup_restore_hint else R.string.backup_export_hint),
                12.5f,
                style.ink
            ).apply { setPadding(0, 0, 0, style.dp(6)) },
            LinearLayout.LayoutParams(-1, -2)
        )
        confirmBox.addView(
            style.body(
                host.getString(R.string.backup_selected_count, state.selectedCount, state.available.size),
                12.5f,
                style.accentText
            ).apply {
                typeface = style.typeface(true)
                setPadding(0, 0, 0, style.dp(4))
            },
            LinearLayout.LayoutParams(-1, -2)
        )
        if (showSensitiveNote) {
            confirmBox.addView(
                style.note(host.getString(R.string.backup_sensitive), style.accentText).apply { setPadding(0, style.dp(2), 0, style.dp(3)) },
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        if (showSystemNote) {
            confirmBox.addView(
                style.note(host.getString(R.string.backup_system_wall_note)).apply { setPadding(0, style.dp(2), 0, style.dp(3)) },
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        val labels = intArrayOf(R.string.z_cancel, confirmLabel)
        for (i in labels.indices) {
            val title = TextView(host).apply {
                text = host.getString(labels[i])
                textSize = 14.5f
                typeface = style.typeface(i == 1)
                setTextColor(style.ink)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(style.dp(4), 0, style.dp(4), 0)
            }
            val rowRoot = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = style.dp(50)
                setPadding(style.dp(8), style.dp(8), style.dp(8), style.dp(8))
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            confirmRows += ConfirmRowView(rowRoot, title)
            confirmBox.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = style.dp(3) })
        }
    }

    // ---------------------------------------------------------------- state rendering

    private fun refreshFocus() {
        val currentKey = state.current?.key
        for ((key, row) in rowViews) {
            val focused = key == currentKey
            Md2RowFocus.apply(row.root, focused, style.surface, style.accent, style.density)
            row.box.applyColors(style.accentText, style.ink)
            row.title.setTextColor(
                when {
                    row.node.sensitive -> style.accentText
                    else -> style.ink
                }
            )
            row.arrow.setTextColor(style.secondary)
        }
    }

    private fun refreshSelection() {
        for ((key, row) in rowViews) {
            val node = row.node
            when (state.state(node)) {
                BackupChoiceTree.TriState.ALL -> {
                    row.box.checked = true
                    row.box.indeterminate = false
                }
                BackupChoiceTree.TriState.PARTIAL -> {
                    row.box.checked = false
                    row.box.indeterminate = true
                }
                BackupChoiceTree.TriState.NONE -> {
                    row.box.checked = false
                    row.box.indeterminate = false
                }
            }
            row.arrow.text = if (!node.expandable) "" else if (state.isExpanded(node)) "−" else "+"
            row.arrow.contentDescription = when {
                !node.expandable -> null
                state.isExpanded(node) -> host.getString(R.string.backup_collapse)
                else -> host.getString(R.string.backup_expand)
            }
            row.title.text = selectTitle(node)
        }
    }

    private fun refreshConfirmFocus() {
        for (i in confirmRows.indices) {
            val row = confirmRows[i]
            val focused = i == confirmIndex
            Md2RowFocus.apply(row.root, focused, style.surface, style.accent, style.density)
            row.title.setTextColor(style.ink)
        }
    }

    private fun updateHeader() {
        if (!::titleView.isInitialized) return
        titleView.text = if (screen == Screen.SELECT) heading else host.getString(confirmLabel)
        statusView.text = host.getString(R.string.backup_selected_count, state.selectedCount, state.available.size)
    }

    private fun syncSoftkeys() {
        if (!::softBar.isInitialized) return
        val labels = if (screen == Screen.SELECT) {
            SoftkeyLabels(
                leftTop = host.getString(R.string.backup_all),
                leftBottom = host.getString(R.string.backup_invert),
                center = host.getString(R.string.gui_s_023),
                rightTop = host.getString(R.string.backup_clear),
                rightBottom = host.getString(confirmLabel)
            )
        } else {
            SoftkeyLabels(
                leftBottom = host.getString(R.string.z_back),
                center = host.getString(R.string.gui_s_023),
                rightBottom = host.getString(R.string.z_cancel)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }

    // ---------------------------------------------------------------- key handling

    private fun handleRepeat(key: GarahoKey): Boolean = when (screen) {
        Screen.SELECT -> when (key) {
            GarahoKey.DPAD_UP -> {
                moveFocus(-1); true
            }
            GarahoKey.DPAD_DOWN -> {
                moveFocus(1); true
            }
            else -> false
        }
        Screen.CONFIRM -> when (key) {
            GarahoKey.DPAD_UP -> {
                moveConfirm(-1); true
            }
            GarahoKey.DPAD_DOWN -> {
                moveConfirm(1); true
            }
            else -> false
        }
    }

    private fun handleShort(key: GarahoKey): Boolean = when (screen) {
        Screen.SELECT -> when (key) {
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN -> true
            GarahoKey.DPAD_LEFT -> {
                expandOrCollapse { state.collapseLeft() }; true
            }
            GarahoKey.DPAD_RIGHT -> {
                expandOrCollapse { state.expandRight() }; true
            }
            GarahoKey.OK -> {
                state.toggle()
                refreshSelection()
                refreshFocus()
                updateHeader()
                true
            }
            GarahoKey.SOFT_LEFT_TOP -> {
                state.selectAll()
                refreshSelection(); updateHeader(); true
            }
            GarahoKey.SOFT_LEFT_BOTTOM -> {
                state.invert()
                refreshSelection(); updateHeader(); true
            }
            GarahoKey.SOFT_RIGHT_TOP -> {
                state.clear()
                refreshSelection(); updateHeader(); true
            }
            GarahoKey.SOFT_RIGHT_BOTTOM -> {
                attemptConfirm(); true
            }
            GarahoKey.BACK -> {
                dialog.dismiss(); true
            }
            else -> false
        }
        Screen.CONFIRM -> when (key) {
            GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> {
                moveConfirm(-1); true
            }
            GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> {
                moveConfirm(1); true
            }
            GarahoKey.OK -> {
                activateConfirm(); true
            }
            GarahoKey.BACK, GarahoKey.SOFT_LEFT_BOTTOM -> {
                switchTo(Screen.SELECT); true
            }
            GarahoKey.SOFT_RIGHT_BOTTOM -> {
                dialog.dismiss(); true
            }
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
            else -> false
        }
    }

    private fun moveFocus(delta: Int) {
        if (state.move(delta)) {
            refreshFocus()
            scrollToSelected(true)
        }
    }

    private fun moveConfirm(delta: Int) {
        if (confirmRows.isEmpty()) return
        confirmIndex = ((confirmIndex + delta) % confirmRows.size + confirmRows.size) % confirmRows.size
        refreshConfirmFocus()
        scrollToSelected(true)
    }

    private fun expandOrCollapse(action: () -> Boolean) {
        val before = state.visible.map { it.key }
        if (!action()) return
        val after = state.visible.map { it.key }
        if (before != after) {
            rebuildSelectRows()
            refreshSelection()
        } else {
            // Right on an expanded branch steps into its first child; glyphs are unchanged.
            refreshSelection()
        }
        refreshFocus()
        scrollToSelected(true)
    }

    private fun attemptConfirm() {
        if (state.selectedCount == 0) {
            host.toast(R.string.backup_none_selected)
            return
        }
        switchTo(Screen.CONFIRM)
    }

    private fun activateConfirm() {
        if (confirmed) return
        if (confirmIndex != 1) {
            switchTo(Screen.SELECT)
            return
        }
        val chosen = state.chosen().filterTo(LinkedHashSet()) { it in state.available }
        if (chosen.isEmpty()) {
            host.toast(R.string.backup_none_selected)
            switchTo(Screen.SELECT)
            return
        }
        confirmed = true
        dialog.dismiss()
        onConfirm(chosen)
    }

    private fun switchTo(next: Screen) {
        if (screen == next) return
        screen = next
        val select = next == Screen.SELECT
        selectBox.visibility = if (select) View.VISIBLE else View.GONE
        confirmBox.visibility = if (select) View.GONE else View.VISIBLE
        if (!select) {
            // Safer default for a destructive restore: Cancel holds the initial focus.
            confirmIndex = if (mode == Mode.RESTORE) 0 else 1
            rebuildConfirmRows()
            refreshConfirmFocus()
        } else {
            refreshSelection()
            refreshFocus()
        }
        updateHeader()
        syncSoftkeys()
        dialog.keyController.barrier()
        scrollView.post {
            scrollView.scrollTo(0, 0)
            scrollToSelected(false)
        }
    }

    private fun handleBack() {
        if (!dialog.isShowing) return
        if (screen == Screen.CONFIRM) switchTo(Screen.SELECT) else dialog.dismiss()
    }

    // ---------------------------------------------------------------- scrolling

    private fun topInStack(view: View): Int {
        var total = 0
        var current: View? = view
        while (current != null && current !== stack) {
            total += current.top
            current = current.parent as? View
        }
        return total
    }

    private fun scrollToSelected(smooth: Boolean) {
        val target: View = if (screen == Screen.SELECT) {
            rowViews[state.current?.key]?.root
        } else {
            confirmRows.getOrNull(confirmIndex)?.root
        } ?: return
        if (!::scrollView.isInitialized) return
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

/**
 * Full-screen keypad acknowledgment screen for export / restore results and failures.
 *
 * Replaces the old touch result dialog + toast boxes: the title is the localized outcome,
 * the body carries the legacy summary / error text, and OK (hardware key, center softkey or
 * the single focused row) acknowledges. Back also acknowledges; the global hang-up key
 * closes the screen without invoking [onAcknowledged] (so it can never trigger a recreate).
 */
internal class BackupResultDialog(
    private val host: Home,
    private val heading: String,
    private val message: String? = null,
    private val onAcknowledged: (() -> Unit)? = null
) {
    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)
    private var acknowledged = false
    private lateinit var root: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var okRow: LinearLayout
    private lateinit var okTitle: TextView
    private lateinit var softBar: SoftkeyBarView

    private val dialog = object : KeypadDialog(host, keyConfig, host.p) {
        override fun onBackPressed() {
            acknowledge()
        }
    }

    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.repeatableKeys = emptySet()
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK, GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_LEFT_BOTTOM -> {
                    acknowledge(); true
                }
                GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
                GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> true
                else -> false
            }

            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.window?.setWindowAnimations(0)
        PanelMotion.applyInstant(dialog)
        dialog.bindSoftkeyBar(softBar)
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                center = host.getString(R.string.gui_s_023),
                rightBottom = host.getString(R.string.z_done)
            )
        )
        host.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollView.scrollTo(0, 0) }
    }

    private fun buildUi() {
        root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(style.surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val header = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(14), style.dp(12), style.dp(14), style.dp(8))
        }
        header.addView(style.title(heading, 22f), LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        stack = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(14), style.dp(12), style.dp(14), style.dp(18))
            DialogFocus.blockDescendantFocus(this)
        }
        if (!message.isNullOrBlank()) {
            stack.addView(
                style.body(message, 13f, style.ink).apply {
                    setLineSpacing(0f, 1.2f)
                    setPadding(style.dp(4), 0, style.dp(4), style.dp(12))
                },
                LinearLayout.LayoutParams(-1, -2)
            )
        }
        okTitle = TextView(host).apply {
            text = host.getString(R.string.gui_s_023)
            textSize = 15f
            typeface = style.typeface(true)
            setTextColor(style.ink)
            setPadding(style.dp(4), 0, style.dp(4), 0)
        }
        okRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(52)
            setPadding(style.dp(8), style.dp(8), style.dp(8), style.dp(8))
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        okRow.addView(okTitle, LinearLayout.LayoutParams(0, -2, 1f))
        Md2RowFocus.apply(okRow, true, style.surface, style.accent, style.density)
        stack.addView(okRow, LinearLayout.LayoutParams(-1, -2))

        scrollView = ScrollView(host).apply {
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(stack, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(host, host.p).apply { applyTheme(style.surface, style.ink, style.accent) }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun acknowledge() {
        if (acknowledged) return
        acknowledged = true
        dialog.dismiss()
        val ack = onAcknowledged ?: return
        host.window.decorView.post { ack() }
    }
}

/** Shows a keypad acknowledgment screen when the activity is still alive. */
internal fun showBackupResult(
    host: Home,
    titleRes: Int,
    message: String? = null,
    onAcknowledged: (() -> Unit)? = null
) {
    if (host.isFinishing || host.isDestroyed) return
    BackupResultDialog(host, host.getString(titleRes), message, onAcknowledged).show()
}

/**
 * Legacy label rendering for tree rows: resource title for catalogue leaves, the previous
 * field-name translations for composite clock / padding / opacity fields, and the old
 * `name · suffix` composition for collapsible sections. Kept in the UI layer because it needs
 * string resources while [BackupChoiceTree] stays a pure-JVM model.
 */
internal object BackupChoiceLabels {
    fun title(host: Home, node: BackupChoiceTree.Node): String {
        if (node.kind == BackupChoiceTree.Kind.LEAF) {
            node.rawTitle?.let { return it }
            node.fieldKey?.let { return fieldName(host, it) }
            return host.getString(node.titleRes)
        }
        val base = host.getString(node.titleRes)
        val suffix = node.sectionSuffix
        return if (suffix.isNullOrBlank()) base else "$base · $suffix"
    }

    fun fieldName(host: Home, key: String): String {
        val caption = when (key.substringAfterLast('.')) {
            "pattern" -> R.string.widget_clock_pattern
            "size" -> R.string.widget_clock_size
            "weight" -> R.string.widget_clock_weight
            "align" -> R.string.widget_clock_align
            "spacing" -> R.string.widget_clock_space
            "opacity" -> R.string.widget_clock_opacity
            "accent" -> R.string.widget_clock_accent
            "visible" -> R.string.widget_clock_visible
            "family" -> R.string.widget_clock_family
            "direction" -> R.string.widget_clock_direction
            "language" -> R.string.widget_clock_language
            "width" -> R.string.widget_clock_width
            "yearSide" -> R.string.widget_clock_year_side
            "leading" -> R.string.widget_clock_leading
            "literal" -> R.string.widget_clock_literal
            "metric" -> R.string.clock_metrics_kind
            "metricDisplay" -> R.string.clock_metrics_display
            "ringWidth" -> R.string.clock_metrics_ring_width
            "x", "fineX" -> R.string.widget_clock_x
            "y", "fineY" -> R.string.widget_clock_y
            "top" -> R.string.z_top
            "bottom" -> R.string.z_bottom
            "left" -> R.string.z_left
            "right" -> R.string.z_right
            "dx" -> R.string.cal_offset_x
            "dy" -> R.string.cal_offset_y
            "icon" -> R.string.v_size
            "label" -> R.string.v_label
            "showTitle" -> R.string.ctrl_music_text
            "wall" -> R.string.v_flat
            "dynamicWall" -> R.string.v_dynamic
            "darkMode" -> R.string.v_dark_mode
            "wallDim" -> R.string.v_wall_dim
            "enabled" -> R.string.lock_screen_title
            else -> 0
        }
        val field = key.removePrefix("wp:").removePrefix("widgets.").removePrefix("lockscreen.")
        return if (caption == 0) field.replace(".", " › ") else host.getString(caption) + "  ·  " + field
    }
}
