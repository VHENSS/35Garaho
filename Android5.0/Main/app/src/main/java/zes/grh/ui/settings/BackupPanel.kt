package zes.grh.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import zes.grh.R
import zes.grh.ui.launcher.BackupArchive
import zes.grh.ui.launcher.BackupAsset
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.BackupParts
import zes.grh.ui.launcher.Home
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal const val BACKUP_EXPORT_REQUEST = 412
internal const val BACKUP_IMPORT_REQUEST = 413
internal const val BACKUP_LOCAL_EXPORT_REQUEST = 414

/** Selection kept between the category picker and the SAF destination picker result. */
private object BackupFlow {
    var exportLeaves: Set<String>? = null
    var localExportFile: File? = null
}

/**
 * Backup & preset center. Keypad-first replacement for the old touch `Panel` hub:
 * [BackupHubDialog] is a full-screen [KeypadDialog] and only opens keypad-first sub-screens.
 * The entry signature is unchanged so the coordinator needs no edits.
 */
fun showBackupCenter(h: Home) {
    BackupHubDialog(h).show()
}

/** Loads the available export categories on a worker thread, then opens the tree picker. */
internal fun backupStartExportSelection(h: Home) {
    h.scope.launch {
        val available = withContext(Dispatchers.IO) {
            runCatching { BackupParts.choices(BackupCatalog.allIds, h.p.all) }.getOrNull()
        }
        if (available == null || available.isEmpty()) {
            showBackupResult(h, R.string.backup_export_failed)
            return@launch
        }
        if (h.isFinishing || h.isDestroyed) return@launch
        BackupSelectDialog(
            host = h,
            mode = BackupSelectDialog.Mode.EXPORT,
            heading = h.getString(R.string.backup_select_title),
            hint = h.getString(R.string.backup_export_hint),
            available = available,
            initial = available,
            showSensitiveNote = true,
            showSystemNote = true,
            confirmLabel = R.string.backup_export_confirm,
            onConfirm = { chosen -> launchExportPicker(h, chosen) }
        ).show()
    }
}

/** Starts the SAF destination picker after the keypad confirmation screen accepts. */
private fun launchExportPicker(h: Home, chosen: Set<String>) {
    BackupFlow.exportLeaves = chosen
    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "application/zip"
        putExtra(
            Intent.EXTRA_TITLE,
            "35Garaho-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + BackupArchive.EXTENSION
        )
    }
    runCatching { h.startActivityForResult(intent, BACKUP_EXPORT_REQUEST) }
        .onFailure {
            BackupFlow.exportLeaves = null
            showBackupResult(h, R.string.z_unavailable)
        }
}

/** Starts the SAF source picker for restore (the archive itself is inspected afterwards). */
internal fun backupStartImportPicker(h: Home) {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/octet-stream", "application/json", "text/plain"))
    }
    runCatching { h.startActivityForResult(intent, BACKUP_IMPORT_REQUEST) }
        .onFailure { showBackupResult(h, R.string.z_unavailable) }
}

/**
 * Copies one app-private local archive to a user-chosen SAF destination. Zero storage
 * permissions: only the system document picker grant is used, and the source file is never
 * moved or exposed by a FileProvider.
 */
internal fun localBackupStartExport(h: Home, file: File) {
    if (!file.isFile) {
        showBackupResult(h, R.string.backup_export_failed)
        return
    }
    BackupFlow.localExportFile = file
    val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "application/zip"
        putExtra(Intent.EXTRA_TITLE, file.name)
    }
    runCatching { h.startActivityForResult(intent, BACKUP_LOCAL_EXPORT_REQUEST) }
        .onFailure {
            BackupFlow.localExportFile = null
            showBackupResult(h, R.string.z_unavailable)
        }
}

/** Called from Home.onActivityResult for the SAF pickers launched above. */
fun onBackupPickerResult(h: Home, request: Int, uri: Uri?) {
    if (uri == null) {
        if (request == BACKUP_EXPORT_REQUEST) BackupFlow.exportLeaves = null
        if (request == BACKUP_LOCAL_EXPORT_REQUEST) BackupFlow.localExportFile = null
        return
    }
    when (request) {
        BACKUP_EXPORT_REQUEST -> exportTo(h, uri)
        BACKUP_IMPORT_REQUEST -> inspectAndSelect(h, uri)
        BACKUP_LOCAL_EXPORT_REQUEST -> exportLocalTo(h, uri)
    }
}

private fun exportLocalTo(h: Home, uri: Uri) {
    val source = BackupFlow.localExportFile
    BackupFlow.localExportFile = null
    if (source == null || !source.isFile) {
        showBackupResult(h, R.string.backup_export_failed)
        return
    }
    h.scope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val out = h.contentResolver.openOutputStream(uri) ?: error("Cannot write backup")
                out.use { target -> source.inputStream().use { input -> input.copyTo(target, 32768) } }
                true
            }.getOrDefault(false)
        }
        if (h.isFinishing || h.isDestroyed) return@launch
        showBackupResult(h, if (ok) R.string.backup_export_success else R.string.backup_export_failed,
            if (ok) source.name else null)
    }
}

private fun exportTo(h: Home, uri: Uri) {
    val chosen = BackupFlow.exportLeaves
    BackupFlow.exportLeaves = null
    if (chosen.isNullOrEmpty()) {
        showBackupResult(h, R.string.backup_none_selected)
        return
    }
    h.scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val privatePrefs = h.getSharedPreferences("weather_private", Context.MODE_PRIVATE)
                val stream = h.contentResolver.openOutputStream(uri) ?: error("Cannot open destination")
                stream.use { BackupArchive.export(h, h.p, privatePrefs, chosen, it) }
            }
        }
        val exported = result.getOrNull()
        if (exported == null) {
            showBackupResult(h, R.string.backup_export_failed)
            return@launch
        }
        val groups = groupTitles(h, exported.leafIds)
        var message = h.getString(R.string.backup_export_summary, exported.fields, exported.files, groups)
        if (exported.systemSkipped) message += "\n\n" + h.getString(R.string.backup_export_system_skipped)
        showBackupResult(h, R.string.backup_export_success, message)
    }
}

private fun inspectAndSelect(h: Home, uri: Uri) {
    h.scope.launch {
        val attempt = withContext(Dispatchers.IO) { runCatching { BackupArchive.inspect(h, uri) } }
        val preview = attempt.getOrNull()
        if (preview == null || preview.leaves.isEmpty() || preview.choices.isEmpty()) {
            showBackupResult(h, R.string.backup_import_invalid)
            return@launch
        }
        var hint = h.getString(R.string.backup_restore_hint)
        if (preview.legacy) hint += "\n" + h.getString(R.string.backup_legacy_note)
        if (preview.migrationNotes.isNotEmpty()) {
            hint += "\n\n[35Garaho Auto-Migration Preview]\n• " + preview.migrationNotes.joinToString("\n• ")
        }
        if (h.isFinishing || h.isDestroyed) return@launch
        BackupSelectDialog(
            host = h,
            mode = BackupSelectDialog.Mode.RESTORE,
            heading = h.getString(R.string.backup_restore_select_title),
            hint = hint,
            available = preview.choices,
            initial = preview.choices,
            showSensitiveNote = preview.leaves.any { BackupCatalog.leaves[it]?.sensitive == true },
            showSystemNote = preview.leaves.any { BackupAsset.SYSTEM_WALL in BackupCatalog.leaves[it]?.assets.orEmpty() },
            confirmLabel = R.string.backup_restore_confirm,
            onConfirm = { chosen -> restoreSelected(h, uri, chosen) }
        ).show()
    }
}

private fun restoreSelected(h: Home, uri: Uri, chosen: Set<String>) {
    val previousLanguage = h.p.getString("lang", "").orEmpty()
    h.scope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val privatePrefs = h.getSharedPreferences("weather_private", Context.MODE_PRIVATE)
                val weatherBefore = BackupCatalog.readWeatherEndpoint(h.p, privatePrefs)
                val restored = BackupArchive.restore(h, h.p, privatePrefs, uri, chosen)
                // F1: never pair an existing BYOK key with a host/source just changed by the archive.
                BackupCatalog.clearUnbackedWeatherKeys(h.p, privatePrefs, chosen, weatherBefore)
                restored
            }
        }
        val restored = result.getOrNull()
        if (restored == null) {
            showBackupResult(h, R.string.backup_restore_failed)
            return@launch
        }
        if (h.isFinishing || h.isDestroyed) return@launch
        // Same desktop refresh sequence as Home.afterRestore, but the result is shown in our
        // keypad acknowledgment screen instead of the legacy result dialog.
        refreshAfterRestore(h)
        val groups = groupTitles(h, restored.leaves)
        var message = h.getString(R.string.backup_restore_summary, restored.fields, restored.files, groups)
        if (restored.legacy) message += "\n\n" + h.getString(R.string.backup_restore_legacy)
        if (restored.systemFailed) message += "\n\n" + h.getString(R.string.backup_restore_system_failed)
        showBackupResult(h, R.string.backup_restore_success, message) {
            val current = h.p.getString("lang", "").orEmpty()
            if (current != previousLanguage) h.language(current) else h.recreate()
        }
    }
}

/**
 * Mirrors Home.afterRestore's refresh sequence so the restored settings are live before the
 * acknowledgment screen appears. Kept here (not in Home) because the legacy method also owns
 * the old result dialog box this screen replaces.
 */
internal fun refreshAfterRestore(h: Home) {
    h.visuals.reload()
    h.loadFont()
    h.bars()
    h.reload()
    h.weather.start()
    h.controls.start()
    h.prepare()
    h.board.postInvalidateOnAnimation()
}

internal fun groupTitles(h: Home, leafIds: Collection<String>): String {
    val ids = leafIds.toSet()
    val titles = BackupCatalog.groups.filter { group -> group.leaves.any { it.id in ids } }
        .map { h.getString(it.title) }
    return if (titles.isEmpty()) h.getString(R.string.backup_no_modules) else titles.joinToString(" · ")
}
