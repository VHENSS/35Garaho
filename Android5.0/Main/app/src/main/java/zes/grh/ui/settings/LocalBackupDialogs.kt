package zes.grh.ui.settings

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
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.BackupLocalStore
import zes.grh.ui.launcher.Home
import java.util.Locale

/** Human-readable local archive size (app-private bytes; no storage permission involved). */
internal fun localBackupSize(host: Home, bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * Concise, truthful category summary derived from the archive's real manifest leaf ids.
 * Uses the Settings category labels (short) + the Hidden apps label, never a fabricated count.
 */
internal fun localBackupCategorySummary(host: Home, leafIds: Collection<String>): String {
    val ids = leafIds.toSet()
    val out = ArrayList<String>()
    if (ids.any { it.startsWith("layout.") || it.startsWith("tilefocus.") || it.startsWith("margins.") }) {
        out += host.getString(R.string.settings_v2_cat_layout)
    }
    if (ids.any { it.startsWith("theme.") || it.startsWith("icons.") || it.startsWith("wallpaper.") }) {
        out += host.getString(R.string.settings_v2_cat_appearance)
    }
    if (ids.any { it.startsWith("keyconfig.") || it.startsWith("softkey.") || it.startsWith("deviceinput.") }) {
        out += host.getString(R.string.settings_v2_cat_keys)
    }
    if ("layout.hidden" in ids) out += host.getString(R.string.z_hidden)
    if (ids.any { it.startsWith("widgets.") }) out += host.getString(R.string.settings_v2_cat_widgets)
    return out.distinct().joinToString(" · ")
}

/** Real per-category counts from the catalogue, for the details screen. */
internal fun localBackupGroupCounts(leafIds: Collection<String>): List<Pair<Int, Int>> {
    val ids = leafIds.toSet()
    return BackupCatalog.groups.mapNotNull { group ->
        val count = group.leaves.count { it.id in ids }
        if (count > 0) group.title to count else null
    }
}

/** Scrollable list of the actual categories + real item counts inside one local archive. */
internal class LocalBackupDetailsDialog(
    private val host: Home,
    private val entry: BackupLocalStore.Entry
) {
    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)
    private lateinit var root: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var softBar: SoftkeyBarView

    private val dialog = object : KeypadDialog(host, keyConfig, host.p) {
        override fun onBackPressed() { if (isShowing) dismiss() }
    }

    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = scroll(key)
            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK, GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_LEFT_BOTTOM -> {
                    dialog.dismiss(); true
                }
                GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN -> scroll(key)
                GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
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
            SoftkeyLabels(center = host.getString(R.string.z_done), rightBottom = host.getString(R.string.z_back))
        )
        host.showDialogKeepingBars(dialog)
        dialog.keyController.barrier()
        scrollView.post { scrollView.scrollTo(0, 0) }
    }

    private fun scroll(key: GarahoKey): Boolean {
        if (!::scrollView.isInitialized) return true
        val dy = style.dp(68)
        when (key) {
            GarahoKey.DPAD_UP -> scrollView.smoothScrollBy(0, -dy)
            GarahoKey.DPAD_DOWN -> scrollView.smoothScrollBy(0, dy)
            else -> return false
        }
        return true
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
        header.addView(style.title(host.getString(R.string.backup_local_details), 22f), LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        stack = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(22))
            DialogFocus.blockDescendantFocus(this)
        }
        val stamp = style.title(entry.timeLabel, 18f).apply {
            setFontFeatureSettings("tnum")
            setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(2))
        }
        stack.addView(stamp, LinearLayout.LayoutParams(-1, -2))
        val meta = style.body(
            host.getString(R.string.backup_local_meta, localBackupSize(host, entry.sizeBytes), entry.leafIds.size) +
                " · " + host.getString(R.string.backup_local_files_count, entry.fileCount),
            12.5f, style.secondary
        ).apply {
            setPadding(style.dp(8), 0, style.dp(8), style.dp(8))
            setFontFeatureSettings("tnum")
        }
        stack.addView(meta, LinearLayout.LayoutParams(-1, -2))

        stack.addView(style.section(host.getString(R.string.backup_local_included)).apply {
            setPadding(style.dp(8), style.dp(18), style.dp(8), style.dp(4))
        }, LinearLayout.LayoutParams(-1, -2))

        if (!entry.valid) {
            stack.addView(style.body(host.getString(R.string.backup_local_invalid_hint), 13f, style.secondary).apply {
                setPadding(style.dp(8), style.dp(6), style.dp(8), style.dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            for ((titleRes, _) in localBackupGroupCounts(entry.leafIds)) {
                val row = LinearLayout(host).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(style.dp(8), style.dp(8), style.dp(8), style.dp(8))
                }
                val title = TextView(host).apply {
                    text = host.getString(titleRes)
                    textSize = 14.5f
                    typeface = style.typeface(false)
                    setTextColor(style.ink)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
                stack.addView(row, LinearLayout.LayoutParams(-1, -2))
            }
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
}

/**
 * Clean MD2 action sheet for one local backup: restore (with confirmation), details, SAF export
 * and delete (with confirmation). Invalid/corrupt archives expose only Delete.
 */
internal class LocalBackupActionsDialog(
    private val host: Home,
    private val entry: BackupLocalStore.Entry,
    private val onRestore: (BackupLocalStore.Entry) -> Unit,
    private val onDeleted: (BackupLocalStore.Entry) -> Unit
) {
    private enum class Screen { ACTIONS, CONFIRM_RESTORE, CONFIRM_DELETE }
    private enum class Action { RESTORE, DETAILS, EXPORT, DELETE, CANCEL, CONFIRM_RESTORE, CONFIRM_DELETE }

    private class RowView(
        val root: LinearLayout,
        val title: TextView,
        val action: Action
    )

    private val style = KeypadListStyle(host)
    private val keyConfig = KeyConfig(host.p)
    private var screen = Screen.ACTIONS
    private var index = 0
    private lateinit var root: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var stack: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var summaryView: TextView
    private lateinit var softBar: SoftkeyBarView
    private val rows = ArrayList<RowView>()

    private val dialog = object : KeypadDialog(host, keyConfig, host.p) {
        override fun onBackPressed() { handleBack() }
    }

    fun show() {
        if (dialog.isShowing) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCanceledOnTouchOutside(false)
        dialog.keyController.repeatableKeys = setOf(GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN)
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = repeatMove(key)
            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { activate(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { handleBack(); true }
                GarahoKey.DPAD_UP -> { move(-1); true }
                GarahoKey.DPAD_DOWN -> { move(1); true }
                GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
                GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> true
                else -> false
            }
            override fun onLongPress(key: GarahoKey): Boolean = false
            override fun onDoublePress(key: GarahoKey): Boolean = false
        }
        buildUi()
        rebuildContent()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(style.surface)
        dialog.window?.setWindowAnimations(0)
        PanelMotion.applyInstant(dialog)
        dialog.bindSoftkeyBar(softBar)
        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(center = host.getString(R.string.gui_s_023), rightBottom = host.getString(R.string.z_back))
        )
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
        summaryView = style.body("", 12.5f, style.secondary).apply {
            setLineSpacing(0f, 1.16f)
            setPadding(0, style.dp(4), 0, 0)
            setFontFeatureSettings("tnum")
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleView, LinearLayout.LayoutParams(-1, -2))
        header.addView(summaryView, LinearLayout.LayoutParams(-1, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        stack = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(style.dp(8), style.dp(6), style.dp(8), style.dp(20))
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

    private fun rebuildContent() {
        stack.removeAllViews()
        rows.clear()
        index = 0
        when (screen) {
            Screen.ACTIONS -> buildActions()
            Screen.CONFIRM_RESTORE -> buildRestoreConfirm()
            Screen.CONFIRM_DELETE -> buildDeleteConfirm()
        }
        refreshFocus()
        scrollView.post { scrollToSelected(false) }
    }

    private fun buildActions() {
        if (entry.valid) {
            titleView.text = entry.timeLabel
            titleView.setFontFeatureSettings("tnum")
            summaryView.text = host.getString(R.string.backup_local_meta_categories,
                localBackupSize(host, entry.sizeBytes), entry.leafIds.size,
                localBackupCategorySummary(host, entry.leafIds))
            // New local backups omit sensitive leaves (BackupLocalStore.defaultSelection). Legacy
            // archives may still contain BYOK keys / custom headers: warn before export/restore.
            if (entry.leafIds.any { BackupCatalog.leaves[it]?.sensitive == true }) {
                addCaption(host.getString(R.string.backup_sensitive), accent = true)
            }
            addAction(Action.RESTORE, host.getString(R.string.backup_local_restore))
            addAction(Action.DETAILS, host.getString(R.string.backup_local_details))
            addAction(Action.EXPORT, host.getString(R.string.backup_local_export))
            addAction(Action.DELETE, host.getString(R.string.backup_local_delete), danger = true)
        } else {
            titleView.text = host.getString(R.string.backup_local_invalid)
            summaryView.text = host.getString(R.string.backup_local_invalid_meta,
                host.getString(R.string.backup_local_invalid_hint), entry.timeLabel)
            addAction(Action.DELETE, host.getString(R.string.backup_local_delete), danger = true)
        }
    }

    private fun buildRestoreConfirm() {
        titleView.text = host.getString(R.string.backup_local_restore_confirm)
        summaryView.text = host.getString(R.string.backup_local_confirm_meta,
            entry.timeLabel, localBackupSize(host, entry.sizeBytes), entry.leafIds.size)
        addCaption(host.getString(R.string.backup_local_restore_warning))
        addCaption(localBackupCategorySummary(host, entry.leafIds), accent = true)
        addAction(Action.CANCEL, host.getString(R.string.z_cancel))
        addAction(Action.RESTORE, host.getString(R.string.backup_local_restore_do), accent = true)
    }

    private fun buildDeleteConfirm() {
        titleView.text = host.getString(R.string.backup_local_delete_confirm)
        summaryView.text = host.getString(R.string.backup_local_delete_meta,
            entry.timeLabel, localBackupSize(host, entry.sizeBytes))
        addCaption(host.getString(R.string.backup_local_delete_warning))
        addAction(Action.CANCEL, host.getString(R.string.z_cancel))
        addAction(Action.CONFIRM_DELETE, host.getString(R.string.backup_local_delete), danger = true)
    }

    private fun addCaption(text: String, accent: Boolean = false) {
        stack.addView(style.body(text, 13f, if (accent) style.accentText else style.ink).apply {
            setLineSpacing(0f, 1.18f)
            setPadding(style.dp(8), style.dp(4), style.dp(8), style.dp(10))
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun addAction(action: Action, label: String, danger: Boolean = false, accent: Boolean = false) {
        val title = TextView(host).apply {
            text = label
            textSize = 15f
            typeface = style.typeface(true)
            setTextColor(if (danger) style.dangerText else if (accent) style.accentText else style.ink)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(style.dp(4), 0, style.dp(4), 0)
        }
        val arrow = TextView(host).apply {
            text = "›"
            textSize = 18f
            typeface = style.typeface()
            gravity = Gravity.CENTER
            setTextColor(style.secondary)
            setPadding(style.dp(4), 0, style.dp(2), 0)
        }
        val rowRoot = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(52)
            setPadding(style.dp(8), style.dp(8), style.dp(6), style.dp(8))
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        rowRoot.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        rowRoot.addView(arrow, LinearLayout.LayoutParams(style.dp(22), -2))
        stack.addView(rowRoot, LinearLayout.LayoutParams(-1, -2).apply { topMargin = style.dp(1) })
        rows += RowView(rowRoot, title, action)
    }

    private fun refreshFocus() {
        for (i in rows.indices) {
            val row = rows[i]
            val focused = i == index
            Md2RowFocus.apply(row.root, focused, style.surface, style.accent, style.density)
        }
    }

    private fun repeatMove(key: GarahoKey): Boolean {
        return when (key) {
            GarahoKey.DPAD_UP -> { move(-1); true }
            GarahoKey.DPAD_DOWN -> { move(1); true }
            else -> false
        }
    }

    private fun move(delta: Int) {
        if (rows.isEmpty()) return
        index = ((index + delta) % rows.size + rows.size) % rows.size
        refreshFocus()
        scrollToSelected(true)
    }

    private fun activate() {
        val action = rows.getOrNull(index)?.action ?: return
        when (screen) {
            Screen.ACTIONS -> when (action) {
                Action.RESTORE -> { screen = Screen.CONFIRM_RESTORE; rebuildContent() }
                Action.DETAILS -> { dialog.dismiss(); LocalBackupDetailsDialog(host, entry).show() }
                Action.EXPORT -> { dialog.dismiss(); localBackupStartExport(host, entry.file) }
                Action.DELETE -> { screen = Screen.CONFIRM_DELETE; rebuildContent() }
                else -> Unit
            }
            Screen.CONFIRM_RESTORE -> {
                if (action == Action.RESTORE) {
                    dialog.dismiss()
                    onRestore(entry)
                } else { screen = Screen.ACTIONS; rebuildContent() }
            }
            Screen.CONFIRM_DELETE -> {
                if (action == Action.CONFIRM_DELETE) {
                    val ok = BackupLocalStore.delete(entry)
                    dialog.dismiss()
                    if (ok) onDeleted(entry)
                    else showBackupResult(host, R.string.backup_local_delete_failed)
                } else { screen = Screen.ACTIONS; rebuildContent() }
            }
        }
    }

    private fun handleBack() {
        if (screen != Screen.ACTIONS) {
            screen = Screen.ACTIONS
            rebuildContent()
        } else if (dialog.isShowing) dialog.dismiss()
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
