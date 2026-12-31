package zes.grh.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * App-private local `.vhlbackup` storage (zero storage permissions).
 *
 * - All managed backups live in `filesDir/backups/`; creation writes to a hidden temp file in
 *   the same directory and atomically renames it before re-reading/validating it through
 *   [BackupArchive.inspectLocal] (same manifest / Zip-Slip / Zip-Bomb checks as SAF imports).
 * - Legacy app-private `.vhlbackup` files left directly in `filesDir/` or in the app-specific
 *   `getExternalFilesDir("backups")` (also zero-permission) are surfaced by copying them into the
 *   managed directory once, so an old file can never become invisible.
 * - Pure [File]/[SharedPreferences] entry points (`listIn`, `createIn`) are JVM-testable without
 *   an Android Context.
 */
internal object BackupLocalStore {
    const val DIR_NAME = "backups"
    const val PREFIX = "35Garaho-"
    const val TIME_PATTERN = "yyyy-MM-dd HH:mm"
    private const val ISO_PATTERN = "yyyy-MM-dd'T'HH:mm:ss'Z'"

    /**
     * Leaves deliberately excluded from one-press local app-private backups:
     *  - the optional system-wallpaper leaf (reading it needs platform permissions and it is
     *    not app-owned data), and
     *  - every catalog leaf flagged `sensitive` (BYOK API keys, custom URL/headers and the
     *    QWeather host/active endpoint fields). Local backups are created with a single OK and
     *    can later be exported to cloud storage without a per-leaf confirmation, so sensitive
     *    weather secrets must not be disclosed by default.
     */
    val defaultSelection: Set<String> = BackupCatalog.allIds.filterNot { id ->
        val leaf = BackupCatalog.leaves[id]
        leaf?.sensitive == true || leaf?.assets?.contains(BackupAsset.SYSTEM_WALL) == true
    }.toSet()

    data class Entry(
        val file: File,
        val exportedAt: Long,
        val timeLabel: String,
        val sizeBytes: Long,
        val leafIds: List<String>,
        val groupIds: List<String>,
        val fileCount: Int,
        val appVersion: String?,
        val legacy: Boolean,
        val valid: Boolean,
        val error: String? = null
    ) {
        val id: String get() = file.name
    }

    data class CreateResult(
        val entry: Entry?,
        val timeLabel: String,
        val leafIds: List<String>,
        val groupIds: List<String>,
        val fields: Int,
        val files: Int,
        val systemSkipped: Boolean,
        val error: Throwable? = null
    ) {
        val ok: Boolean get() = entry != null
    }

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME)

    fun list(context: Context): List<Entry> {
        val base = context.filesDir
        val managed = dir(context)
        // Surface legacy app-private archives once by copying them into the managed directory.
        for (legacy in legacyCandidates(context)) {
            val target = File(managed, legacy.name)
            if (target.exists()) continue
            runCatching {
                managed.mkdirs()
                legacy.inputStream().use { input -> target.outputStream().use { out -> input.copyTo(out) } }
                legacy.delete()
            }.onFailure { target.delete() }
        }
        return listIn(managed)
    }

    /** Pure enumeration: reads each managed archive's manifest through the shared validator. */
    fun listIn(dir: File): List<Entry> {
        val files = dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(BackupArchive.EXTENSION) && !it.name.startsWith(".") }
        return files.map { inspect(it) }
            .sortedWith(compareByDescending<Entry> { it.exportedAt }.thenByDescending { it.timeLabel })
    }

    /** Read one local archive safely. Any corrupt/Zip-Slip/Zip-Bomb archive becomes `valid=false`. */
    fun inspect(file: File): Entry {
        val fallbackTime = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        return try {
            val preview = BackupArchive.inspectLocal(file)
            val leaves = BackupCatalog.groups.flatMap { g -> g.leaves }.map { it.id }
                .filter { it in preview.leaves }
            require(leaves.isNotEmpty()) { "Empty local backup" }
            val exported = parseIso(preview.exportedAt)
            val at = exported ?: fallbackTime
            val groups = BackupCatalog.groups.filter { g -> g.leaves.any { it.id in preview.leaves } }.map { it.id }
            Entry(
                file = file,
                exportedAt = at,
                timeLabel = formatTime(at),
                sizeBytes = file.length(),
                leafIds = leaves,
                groupIds = groups,
                fileCount = preview.fileCount,
                appVersion = preview.appVersion,
                legacy = preview.legacy,
                valid = true
            )
        } catch (t: Throwable) {
            Entry(
                file = file,
                exportedAt = fallbackTime,
                timeLabel = formatTime(fallbackTime),
                sizeBytes = file.length().coerceAtLeast(0),
                leafIds = emptyList(),
                groupIds = emptyList(),
                fileCount = 0,
                appVersion = null,
                legacy = false,
                valid = false,
                error = t.message ?: t.javaClass.simpleName
            )
        }
    }

    /** Create a local full (minus system wallpaper) backup in the app-private directory. */
    fun create(context: Context, prefs: SharedPreferences, privatePrefs: SharedPreferences): CreateResult =
        createIn(dir(context), prefs, privatePrefs, context.filesDir)

    /** Pure creation core with injectable directories for JVM tests. */
    fun createIn(
        dir: File, prefs: SharedPreferences, privatePrefs: SharedPreferences, filesDir: File
    ): CreateResult {
        val now = System.currentTimeMillis()
        val label = formatTime(now)
        val target = uniqueFile(dir, now)
        val temp = File(dir, ".${target.name}.tmp")
        return try {
            check(dir.isDirectory || dir.mkdirs()) { "Cannot create backup directory" }
            FileOutputStream(temp).use { out ->
                BackupArchive.exportLocal(prefs, privatePrefs, defaultSelection, out, filesDir)
            }
            if (temp.exists()) {
                check(target.delete() || !target.exists())
                check(temp.renameTo(target)) { "Cannot finalize backup file" }
            }
            val entry = inspect(target)
            check(entry.valid) { entry.error ?: "Created archive failed validation" }
            CreateResult(entry, entry.timeLabel, entry.leafIds, entry.groupIds,
                entry.leafIds.size, entry.fileCount, false)
        } catch (t: Throwable) {
            temp.delete()
            target.delete()
            CreateResult(null, label, emptyList(), emptyList(), 0, 0, false, t)
        }
    }

    fun delete(entry: Entry): Boolean = runCatching { entry.file.delete() }.getOrDefault(false)

    private fun uniqueFile(dir: File, now: Long): File {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))
        var candidate = File(dir, "$PREFIX$stamp${BackupArchive.EXTENSION}")
        var n = 2
        while (candidate.exists()) {
            candidate = File(dir, "$PREFIX$stamp-$n${BackupArchive.EXTENSION}")
            n++
        }
        return candidate
    }

    private fun legacyCandidates(context: Context): List<File> {
        val out = ArrayList<File>()
        context.filesDir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(BackupArchive.EXTENSION) && !it.name.startsWith(".") }
            .forEach { out += it }
        runCatching { context.getExternalFilesDir(DIR_NAME) }.getOrNull()
            ?.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(BackupArchive.EXTENSION) && !it.name.startsWith(".") }
            .forEach { out += it }
        return out.filter { it.name.isNotBlank() }
    }

    fun formatTime(at: Long): String =
        SimpleDateFormat(TIME_PATTERN, Locale.US).format(Date(at))

    private fun parseIso(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val f = SimpleDateFormat(ISO_PATTERN, Locale.US)
            f.timeZone = TimeZone.getTimeZone("UTC")
            f.parse(value)?.time
        }.getOrNull()
    }
}
