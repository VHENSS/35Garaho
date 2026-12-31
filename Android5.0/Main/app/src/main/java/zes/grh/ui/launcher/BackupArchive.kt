package zes.grh.ui.launcher

import android.app.WallpaperManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.BuildConfig
import zes.grh.core.icon.sampled
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Streaming, selective `.vhlbackup` archive. JSON stays small; wallpapers, custom
 * icons and the optional imported font are copied as binary entries. Nothing is
 * base64 encoded, and no entry is expanded without a hard size limit.
 */
internal object BackupArchive {
    const val EXTENSION = ".vhlbackup"
    private const val FORMAT = "zes.grh.backup"
    private const val VERSION = 2
    private const val JSON_LIMIT = 8 * 1024 * 1024
    private const val MANIFEST_LIMIT = 1024 * 1024
    private const val TOTAL_LIMIT = 128L * 1024 * 1024
    private const val IMAGE_LIMIT = 48L * 1024 * 1024
    private const val FONT_LIMIT = 32L * 1024 * 1024
    private const val ICON_LIMIT = 8L * 1024 * 1024
    private const val ENTRY_LIMIT = 512
    private val iconName = Regex("""[0-9a-f]{64}\.png""")

    data class ExportResult(
        val leafIds: List<String>, val modules: List<String>, val fields: Int, val files: Int,
        val systemSkipped: Boolean
    )

    data class Preview(
        val legacy: Boolean, val leaves: Set<String>, val exportedAt: String?, val appVersion: String?,
        val modules: List<String>, val fileCount: Int, val choices:Set<String> = leaves,
        val migrationNotes: List<String> = emptyList()
    )

    data class RestoreResult(
        val legacy: Boolean, val leaves: List<String>, val fields: Int, val files: Int, val systemFailed: Boolean
    )

    private data class AssetFile(val asset: BackupAsset, val entry: String, val file: File)
    private data class Staged(val asset: BackupAsset, val entry: String, val file: File)
    private data class Scan(
        val manifest: JSONObject, val layout: JSONObject, val settings: JSONObject,
        val names: Set<String>, val staged: List<Staged>
    )

    private fun nowText(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun assetFor(name: String): BackupAsset? = when {
        name == "wallpaper/wall.png" -> BackupAsset.WALL
        name == "wallpaper/dynamic-wall.png" -> BackupAsset.DYNAMIC_WALL
        name == "wallpaper/lock-wall.png" -> BackupAsset.LOCK_WALL
        name == "wallpaper/system.png" -> BackupAsset.SYSTEM_WALL
        name == "font/font.ttf" -> BackupAsset.FONT
        name.startsWith("icons/") && iconName.matches(name.removePrefix("icons/")) -> BackupAsset.ICONS
        else -> null
    }

    private fun isZip(context: Context, uri: Uri): Boolean {
        val input = context.contentResolver.openInputStream(uri) ?: error("Cannot open backup")
        input.use { return isZipHead(it) }
    }

    private fun isZipFile(file: File): Boolean = file.inputStream().use { isZipHead(it) }

    private fun isZipHead(input: InputStream): Boolean {
        val head = ByteArray(2)
        return input.read(head) == 2 && head[0].toInt() == 0x50 && head[1].toInt() == 0x4b
    }

    /** Fields and private keys actually carried by an archive. */
    private fun actualLeaves(flat: JSONObject, private: Map<String, String>, names: Set<String>): Set<String> {
        val result = linkedSetOf<String>()
        for (leaf in BackupCatalog.leaves.values) {
            val hasField = leaf.keys.any { key ->
                if (key.startsWith(BackupCatalog.WP)) private.containsKey(key.removePrefix(BackupCatalog.WP))
                else flat.has(key)
            }
            val hasFile = leaf.assets.any { asset -> names.any { assetFor(it) == asset } }
            if (hasField || hasFile) result += leaf.id
        }
        return result
    }

    private fun orderLeaves(ids: Set<String>): List<String> =
        BackupCatalog.groups.flatMap { it.leaves }.map { it.id }.filter { it in ids }

    private fun modulesFor(leafIds: Set<String>): List<String> =
        BackupCatalog.groups.filter { group -> group.leaves.any { it.id in leafIds } }.map { it.id }

    private fun withLegacyCloseDuration(data: Map<String, Any>): Map<String, Any> {
        if ("motion.duration" !in data || "motion.closeDuration" in data) return data
        val openMs = (data["motion.duration"] as? Int)?.coerceIn(100, 2000) ?: return data
        return data + ("motion.closeDuration" to openMs)
    }

    fun inspect(context: Context, uri: Uri): Preview {
        if (!isZip(context, uri)) {
            val data = withLegacyCloseDuration(
                context.contentResolver.openInputStream(uri)?.use { Backup.read(it) }
                    ?: error("Cannot open backup")
            )
            return legacyPreview(data)
        }
        val scan = context.contentResolver.openInputStream(uri)?.use { scan(it, null, emptySet()) }
            ?: error("Cannot open backup")
        return previewFromScan(scan)
    }

    /**
     * Pure File variant used by the app-private local backup store. It shares the same
     * manifest/schema/zip-bomb/zip-slip validation as [inspect] without a ContentResolver.
     */
    fun inspectLocal(file: File): Preview {
        if (!isZipFile(file)) {
            val data = withLegacyCloseDuration(file.inputStream().use { Backup.read(it) })
            return legacyPreview(data)
        }
        val scan = file.inputStream().use { scan(it, null, emptySet()) }
        return previewFromScan(scan)
    }

    private fun legacyPreview(data: Map<String, Any>): Preview {
        val names = mutableSetOf<String>()
        val flat = JSONObject()
        for ((k, v) in data) flat.put(k, Backup.jsonValue(k, v))
        val leaves = actualLeaves(flat, emptyMap(), names)
        return Preview(true, leaves, null, null, listOf("layout"), 0, BackupParts.choices(leaves,data))
    }

    private fun previewFromScan(scan: Scan): Preview {
        val flat = flatten(scan)
        val decoded=Backup.decodeFields(flat, false)
        val patches=BackupParts.read(scan.settings,flat)
        val private = parsePrivate(scan.settings)
        val names = scan.names
        val leaves = actualLeaves(flat, private, names) + patches.keys().asSequence().toList()
        val fileCount = names.count { assetFor(it) != null }
        val migration = zes.grh.garaho.BackupMigration.migrate(decoded)
        return Preview(
            false, leaves, scan.manifest.optString("exportedAt").takeIf { it.isNotBlank() },
            scan.manifest.optString("appVersion").takeIf { it.isNotBlank() },
            scan.manifest.optJSONArray("modules")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }
                ?: modulesFor(leaves), fileCount, BackupParts.choices(leaves,decoded,patches),
            migrationNotes = migration.notes
        )
    }

    /** Convert layout.json + settings.json groups into one validated flat desktop object. */
    private fun flatten(scan: Scan): JSONObject {
        val flat = JSONObject()
        val layout = scan.layout
        val lFmt = layout.optString("format")
        require((lFmt == "zes.grh.layout" || lFmt == "zes.tab.layout") && layout.optInt("version") == 1)
        val keys = layout.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "format" || k == "version") continue
            require(!flat.has(k)) { "Duplicate field $k" }
            flat.put(k, layout.get(k))
        }
        val groups = scan.settings.optJSONObject("groups") ?: JSONObject()
        val gkeys = groups.keys()
        while (gkeys.hasNext()) {
            val group = groups.getJSONObject(gkeys.next())
            val fkeys = group.keys()
            while (fkeys.hasNext()) {
                val k = fkeys.next()
                require(!flat.has(k)) { "Duplicate field $k" }
                flat.put(k, group.get(k))
            }
        }
        // Partial exports from this revision deliberately omit unselected fields.
        // Offer the historical default only for older motion archives; the user
        // still has to select this leaf before it can overwrite a local choice.
        val legacyIconKey = zes.grh.core.anim.SettingsRepository.SHOW_ICON_LEGACY
        val openKey = zes.grh.core.anim.SettingsRepository.SHOW_ICON_OPEN
        val closeKey = zes.grh.core.anim.SettingsRepository.SHOW_ICON_CLOSE
        if (!scan.settings.has("motionSchema") && flat.keys().asSequence().any { it.startsWith("motion.") }) {
            if (!flat.has(openKey)) flat.put(openKey, true)
            if (!flat.has(closeKey)) flat.put(closeKey, true)
            if (!flat.has(legacyIconKey)) flat.put(legacyIconKey, true)
            if (!flat.has("motion.maskIconSizeDp")) flat.put("motion.maskIconSizeDp", 64)
        }
        // Older backups (motionSchema < 3) stored only a single motion.duration; inherit it into motion.closeDuration.
        if (scan.settings.optInt("motionSchema", 0) < 3 && flat.has("motion.duration") && !flat.has("motion.closeDuration")) {
            flat.put(
                "motion.closeDuration",
                flat.optInt("motion.duration", zes.grh.core.anim.MotionSpec.BASE_DURATION_MS).coerceIn(100, 2000)
            )
        }
        Backup.expandLegacyMotion(flat)
        return flat
    }

    private fun parsePrivate(settings: JSONObject): Map<String, String> {
        val obj = settings.optJSONObject("weatherPrivate") ?: return emptyMap()
        val allowed = BackupCatalog.leaves.values.flatMap { it.keys }
            .filter { it.startsWith(BackupCatalog.WP) }.map { it.removePrefix(BackupCatalog.WP) }.toSet()
        val out = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            require(k in allowed && k.length <= 96)
            val v = obj.get(k)
            require(v is String && v.length <= 32768)
            out[k] = v
        }
        return out
    }

    private fun scan(input: InputStream, staging: File?, selectedAssets: Set<BackupAsset>): Scan {
        val names = linkedSetOf<String>()
        val staged = ArrayList<Staged>()
        var manifest: String? = null
        var layout: String? = null
        var settings: String? = null
        input.use {
            ZipInputStream(BufferedInputStream(it)).use { zip ->
                var count = 0
                var total = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    
                    require(++count <= ENTRY_LIMIT) { "Too many archive entries" }
                    val name = entry.name
                    require(name.length in 1..160 && !name.startsWith("/") && !name.contains('\\') && !name.contains("..")) { "Unsafe archive entry" }
                    require(names.add(name)) { "Duplicate archive entry" }
                    when (name) {
                        "manifest.json" -> manifest = readText(zip, minOf(MANIFEST_LIMIT.toLong(),TOTAL_LIMIT-total).toInt()) { total += it }
                        "layout.json" -> layout = readText(zip, minOf(JSON_LIMIT.toLong(),TOTAL_LIMIT-total).toInt()) { total += it }
                        "settings.json" -> settings = readText(zip, minOf(JSON_LIMIT.toLong(),TOTAL_LIMIT-total).toInt()) { total += it }
                        else -> {
                            val asset = assetFor(name)
                            val limit = when (asset) {
                                BackupAsset.FONT -> FONT_LIMIT
                                BackupAsset.ICONS -> ICON_LIMIT
                                null -> if (entry.isDirectory) 0L else ICON_LIMIT
                                else -> IMAGE_LIMIT
                            }
                            val budget = minOf(limit, TOTAL_LIMIT - total)
                            require(entry.size <= budget)
                            if (asset != null && staging != null && asset in selectedAssets) {
                                val out = File(staging, name.replace('/', '_'))
                                total += copyLimited(zip, out, budget)
                                staged += Staged(asset, name, out)
                            } else {
                                // closeEntry() silently inflates skipped data without a size bound.
                                total += copyLimited(zip, null, budget)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
        val m = JSONObject(manifest ?: error("Missing manifest"))
        val mFmt = m.optString("format")
        require((mFmt == FORMAT || mFmt == "zes.tab.backup") && m.optInt("version") == VERSION) { "Unsupported backup version" }
        val l = JSONObject(layout ?: "{}")
        val s = JSONObject(settings ?: "{}")
        val sFmt = s.optString("format")
        require((sFmt == "zes.grh.settings" || sFmt == "zes.tab.settings") && s.optInt("version") == 1)
        return Scan(m, l, s, names, staged)
    }

    private fun readText(zip: ZipInputStream, limit: Int, count:(Int)->Unit): String {
        val bytes = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            require(bytes.size() + n <= limit) { "JSON entry is too large" }
            count(n)
            bytes.write(buf, 0, n)
        }
        return bytes.toString("UTF-8")
    }

    private fun copyLimited(zip: InputStream, target: File?, limit: Long): Long {
        var total = 0L
        target?.outputStream().use { out ->
            val buf = ByteArray(32768)
            while (true) {
                val n = zip.read(buf)
                if (n < 0) break
                total += n
                require(total <= limit) { "Archive entry is too large" }
                out?.write(buf, 0, n)
            }
        }
        return total
    }

    /** Extract an image through the platform bounds pass; keeps decode memory small. */
    private fun validImage(file: File): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        file.inputStream().use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth !in 1..30000 || opts.outHeight !in 1..30000) return false
        val small = sampled(32) { file.inputStream() } ?: return false
        small.recycle()
        return true
    }

    private fun validFont(file: File): Boolean {
        if (file.length() !in 4..FONT_LIMIT) return false
        return runCatching {
            require(java.io.DataInputStream(file.inputStream()).use { it.readInt() } in setOf(0x10000, 0x4f54544f, 0x74727565))
            android.graphics.Typeface.createFromFile(file)
            true
        }.getOrDefault(false)
    }

    /** Only a system wallpaper selected by the active theme is eligible for export. */
    private fun usesSystemWallpaper(prefs: SharedPreferences): Boolean {
        val theme = prefs.getInt("visual.theme", 0)
        if (theme == 1) return false
        val key = if (theme == 3) "visual.dynamicWall" else "visual.wall"
        return prefs.getInt(key, 0) == 1
    }

    // Older platforms gate access at runtime. Never request privileged storage permissions.
    @android.annotation.SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readSystemWallpaper(context: Context, target: File): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) return false
        val manager = WallpaperManager.getInstance(context)
        if (manager.wallpaperInfo != null) return false // Live wallpapers have no reusable static original.
        if (Build.VERSION.SDK_INT >= 24) {
            val fd = runCatching { manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            if (fd != null) {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use {
                    copyLimited(it,target,IMAGE_LIMIT)
                }
                if (validImage(target)) return true
                target.delete()
            }
        }
        if (Build.VERSION.SDK_INT >= 24) return false
        // Last-resort public drawable for older devices where the file descriptor is hidden.
        val drawable = manager.drawable ?: return false
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0 || w.toLong() * h > minOf(2_000_000L,Runtime.getRuntime().maxMemory()/32)) return false
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(Canvas(bitmap))
        val ok = target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        ok && validImage(target)
    }.getOrDefault(false)

    /**
     * Split the validated flat desktop object into the two `.vhlbackup` v2 documents:
     * the `layout.json` object and the `groups` object of `settings.json`. Kept free of
     * Android APIs so the archive grouping can be verified by pure JVM tests.
     */
    internal fun payloadJson(json: JSONObject, selectedFields: Set<String>): Pair<JSONObject, JSONObject> {
        val layoutJson = JSONObject().put("format", "zes.grh.layout").put("version", 1)
        val groups = JSONObject()
        for (group in BackupCatalog.groups) {
            val groupKeys = BackupCatalog.desktopFields(group.leaves.map { it.id }.toSet())
            val target = if (group.id == "layout") layoutJson else JSONObject()
            var count = 0
            for (k in selectedFields) {
                if (k in groupKeys && json.has(k)) { target.put(k, json.get(k)); count++ }
            }
            if (group.id != "layout" && count > 0) groups.put(group.id, target)
        }
        return layoutJson to groups
    }

    fun export(
        context: Context, prefs: SharedPreferences, privatePrefs: SharedPreferences,
        selected: Set<String>, output: OutputStream
    ): ExportResult = exportCore(
        prefs, privatePrefs, selected, output, context.filesDir,
        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    ) { temp -> readSystemWallpaper(context, temp) }

    /**
     * Pure File/OutputStream variant for app-private local backups. Asset files are read from
     * [filesDir] (same layout as the live app); the system wallpaper is never read here (local
     * backup creation excludes the optional "system" leaf, so no special permission is needed).
     */
    fun exportLocal(
        prefs: SharedPreferences, privatePrefs: SharedPreferences,
        selected: Set<String>, output: OutputStream, filesDir: File,
        appVersion: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    ): ExportResult = exportCore(prefs, privatePrefs, selected, output, filesDir, appVersion) { false }

    private fun exportCore(
        prefs: SharedPreferences, privatePrefs: SharedPreferences,
        selected: Set<String>, output: OutputStream, filesDir: File, appVersion: String,
        systemWallpaper: (File) -> Boolean
    ): ExportResult {
        val selectedIds = BackupParts.owners(selected)
        require(selectedIds.isNotEmpty()) { "No backup items selected" }
        val desktop = BackupCatalog.collectDesktop(prefs, selectedIds).toMutableMap()
        val patches=BackupParts.export(selected,desktop)
        val json = Backup.fieldsJson(desktop)
        Backup.decodeFields(json, false) // validates effective defaults too
        val privateData = BackupCatalog.collectPrivate(privatePrefs, selectedIds)
        val assets = BackupCatalog.assets(selectedIds)
        val entries = ArrayList<AssetFile>()
        var systemSkipped = false
        var systemTemp: File? = null
        try {
            if (BackupAsset.WALL in assets) {
                val file = File(filesDir, "wall.png")
                if (file.isFile) entries += AssetFile(BackupAsset.WALL, "wallpaper/wall.png", file)
            }
            if (BackupAsset.LOCK_WALL in assets) {
                val file = File(filesDir, "lock-wall.png")
                if (file.isFile) entries += AssetFile(BackupAsset.LOCK_WALL,"wallpaper/lock-wall.png",file)
            }
            if (BackupAsset.DYNAMIC_WALL in assets) {
                val file = File(filesDir, "dynamic-wall.png")
                if (file.isFile) entries += AssetFile(BackupAsset.DYNAMIC_WALL, "wallpaper/dynamic-wall.png", file)
            }
            if (BackupAsset.SYSTEM_WALL in assets) {
                if (usesSystemWallpaper(prefs)) {
                    val temp = File.createTempFile("vhl-system-", ".png", filesDir)
                    systemTemp = temp
                    if (systemWallpaper(temp)) {
                        entries += AssetFile(BackupAsset.SYSTEM_WALL, "wallpaper/system.png", temp)
                    } else systemSkipped = true
                }
            }
            if (BackupAsset.ICONS in assets) {
                val dir = File(filesDir, "icons")
                dir.listFiles().orEmpty().filter { it.isFile && iconName.matches(it.name) }
                    .sortedBy { it.name }.forEach { entries += AssetFile(BackupAsset.ICONS, "icons/${it.name}", it) }
            }
            if (BackupAsset.FONT in assets) {
                val font = File(filesDir, "font")
                if (font.isFile) entries += AssetFile(BackupAsset.FONT, "font/font.ttf", font)
            }

            val includedLeaves = BackupCatalog.leaves.values.filter { leaf ->
                patches.has(leaf.id) ||
                leaf.keys.any { key ->
                    if (key.startsWith(BackupCatalog.WP)) privateData.containsKey(key.removePrefix(BackupCatalog.WP))
                    else json.has(key)
                } || leaf.assets.any { asset -> entries.any { it.asset == asset } }
            }.map { it.id }.toSet()
            val orderedLeaves = orderLeaves(includedLeaves)
            val modules = modulesFor(includedLeaves)
            val assetNames = entries.map { it.entry }
            val manifest = JSONObject()
                .put("format", FORMAT).put("version", VERSION)
                .put("exportedAt", nowText())
                .put("app", "35Garaho")
                .put("appVersion", appVersion)
                .put("modules", JSONArray(modules))
                .put("leaves", JSONArray(orderedLeaves))
                .put("files", JSONArray(assetNames))
                .put("systemWallpaperIncluded", entries.any { it.asset == BackupAsset.SYSTEM_WALL })
                .put("systemWallpaperSkipped", systemSkipped)

            val selectedFields = BackupCatalog.desktopFields(selectedIds)
            val (layoutJson, groups) = payloadJson(json, selectedFields)
            val settingsJson = JSONObject().put("format", "zes.grh.settings").put("version", 1)
                .put("motionSchema", 3)
            .put("groups", groups)
            if (patches.length()>0) settingsJson.put("parts",patches)
            if (privateData.isNotEmpty()) {
                val obj = JSONObject()
                for ((k, v) in privateData) obj.put(k, v)
                settingsJson.put("weatherPrivate", obj)
            }

            require(entries.size + 3 <= ENTRY_LIMIT)
            var total = entries.sumOf { item ->
                val limit = when(item.asset) {
                    BackupAsset.ICONS -> ICON_LIMIT
                    BackupAsset.FONT -> FONT_LIMIT
                    else -> IMAGE_LIMIT
                }
                item.file.length().also { require(it in 1..limit) }
            }
            require(total <= TOTAL_LIMIT)
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                fun putJson(name: String, obj: JSONObject) {
                    zip.putNextEntry(ZipEntry(name))
                    val bytes = obj.toString().toByteArray(Charsets.UTF_8)
                    require(bytes.size <= if(name == "manifest.json") MANIFEST_LIMIT else JSON_LIMIT)
                    total += bytes.size
                    require(total <= TOTAL_LIMIT)
                    zip.write(bytes)
                    zip.closeEntry()
                }
                putJson("manifest.json", manifest)
                putJson("layout.json", layoutJson)
                putJson("settings.json", settingsJson)
                for (entry in entries) {
                    zip.putNextEntry(ZipEntry(entry.entry))
                    entry.file.inputStream().use { it.copyTo(zip, 32768) }
                    zip.closeEntry()
                }
            }
            val fieldCount = selectedFields.count { json.has(it) } + privateData.size + patches.keys().asSequence().sumOf { patches.getJSONObject(it).length() }
            return ExportResult(orderedLeaves, modules, fieldCount, entries.size, systemSkipped)
        } finally {
            systemTemp?.delete()
        }
    }

    fun installLockImage(context:Context, uri:Uri) {
        val tmp = File.createTempFile("lock-", ".image", context.filesDir)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { copyLimited(it,tmp,IMAGE_LIMIT) }
            require(validImage(tmp))
            check(tmp.renameTo(File(context.filesDir,"lock-wall.png")))
        } finally { tmp.delete() }
    }

    @Synchronized
    fun restore(
        context: Context, prefs: SharedPreferences, privatePrefs: SharedPreferences,
        uri: Uri, selected: Set<String>
    ): RestoreResult {
        val selectedIds = BackupParts.owners(selected)
        require(selectedIds.isNotEmpty()) { "No backup items selected" }
        if (!isZip(context, uri)) return restoreLegacy(context, prefs, uri, selected)

        val staging = File(context.filesDir, "vhl-restore-${System.nanoTime()}").apply { mkdirs() }
        try {
            val scan = context.contentResolver.openInputStream(uri)?.use {
                scan(it, staging, BackupCatalog.assets(selectedIds))
            } ?: error("Cannot open backup")
            return restoreFromScan(
                scan, prefs, privatePrefs, selected, selectedIds, staging, context.filesDir,
                { context.getSharedPreferences("weather_cache", Context.MODE_PRIVATE).edit().clear().apply() },
                { file -> file.inputStream().use { WallpaperManager.getInstance(context).setStream(it) } }
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    /**
     * Restores an app-private `.vhlbackup` file without a ContentResolver. Uses the same scan,
     * merge, commit and rollback path as [restore] (system wallpaper is not applied here).
     */
    @Synchronized
    fun restoreLocal(
        file: File, prefs: SharedPreferences, privatePrefs: SharedPreferences,
        selected: Set<String>, filesDir: File
    ): RestoreResult {
        val selectedIds = BackupParts.owners(selected)
        require(selectedIds.isNotEmpty()) { "No backup items selected" }
        if (!isZipFile(file)) return restoreLegacyFile(file, prefs, selected)

        val staging = File(filesDir, "vhl-local-restore-${System.nanoTime()}").apply { mkdirs() }
        try {
            val scan = file.inputStream().use { scan(it, staging, BackupCatalog.assets(selectedIds)) }
            return restoreFromScan(
                scan, prefs, privatePrefs, selected, selectedIds, staging, filesDir,
                {}, null
            )
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun restoreFromScan(
        scan: Scan, prefs: SharedPreferences, privatePrefs: SharedPreferences,
        selected: Set<String>, selectedIds: Set<String>, staging: File, filesDir: File,
        clearWeatherCache: () -> Unit, setSystemWallpaper: ((File) -> Unit)?
    ): RestoreResult {
        val flat = flatten(scan)
            val decoded = Backup.decodeFields(flat, false)
            val private = parsePrivate(scan.settings)
            val patches=BackupParts.read(scan.settings,flat)
            val chosenPrivate = BackupCatalog.privateFields(selectedIds)
            val rawMerged = BackupParts.merge(prefs,decoded,selected,patches).toMutableMap()
            // Legacy accent migration: backups written before the App-UI accent split carry
            // only `visual.accent`. When that legacy accent is part of this restore, mirror
            // it once into the independent App-UI slot (`ui.accent` / `ui.accentDark`).
            // Archives that already have `ui.accent` keep the two accents strictly separate.
            if (!flat.has("ui.accent") && rawMerged.containsKey("visual.accent")) {
                decoded["ui.accent"]?.let { rawMerged["ui.accent"] = it }
                decoded["ui.accentDark"]?.let { rawMerged["ui.accentDark"] = it }
            }
            val isTabletSource = scan.manifest.optString("format") == "zes.tab.backup" ||
                (rawMerged["paged"] as? Boolean) == true || (rawMerged["board.infinite"] as? Boolean) == true ||
                ((rawMerged["cols"] as? Int) ?: 0) > 8
            val desktopData = if (isTabletSource) {
                zes.grh.garaho.BackupMigration.migrate(rawMerged).migratedPrefs
            } else rawMerged
            val privateData = private.filterKeys { it in chosenPrivate }
            val staged = scan.staged

            // Validate every selected binary before changing any preference.
            for (item in staged) {
                when (item.asset) {
                    BackupAsset.FONT -> require(validFont(item.file)) { "Invalid font file" }
                    BackupAsset.ICONS -> require(iconName.matches(item.entry.removePrefix("icons/"))) { "Invalid icon file name" }
                    else -> Unit
                }
                if (item.asset != BackupAsset.FONT) require(validImage(item.file)) { "Invalid image file" }
            }

            var files = 0
            var systemFailed = false
            val replacements = staged.mapNotNull { item ->
                val path = when (item.asset) {
                    BackupAsset.WALL -> "wall.png"
                    BackupAsset.DYNAMIC_WALL -> "dynamic-wall.png"
                    BackupAsset.LOCK_WALL -> "lock-wall.png"
                    BackupAsset.ICONS -> item.entry
                    BackupAsset.FONT -> "font"
                    BackupAsset.SYSTEM_WALL -> return@mapNotNull null
                }
                item.file to File(filesDir, path)
            }
            val desktopBefore = prefs.all
            val privateBefore = privatePrefs.all
            val keys = desktopData.keys
            val secrets = privateData.keys
            // Commit only after all entries have passed validation. Keep every old file
            // on the same filesystem until both preference stores have been committed.
            installBatch(staging, replacements) {
                try {
                    check(commitFields(prefs,desktopData,keys))
                    check(commitFields(privatePrefs,privateData,secrets))
                } catch (e: Throwable) {
                    commitFields(privatePrefs,privateBefore,secrets)
                    commitFields(prefs,desktopBefore,keys)
                    throw e
                }
            }
            files = replacements.size
            if (privateData.isNotEmpty() || keys.any { it.startsWith("weather.") }) {
                clearWeatherCache()
            }
            // WallpaperManager is external and cannot participate in the file transaction.
            staged.firstOrNull { it.asset == BackupAsset.SYSTEM_WALL }?.let { item ->
                systemFailed = runCatching {
                    requireNotNull(setSystemWallpaper) { "System wallpaper is not supported for local restore" }
                    setSystemWallpaper(item.file)
                }.isFailure
                if (!systemFailed) files++
            }

            val carried = actualLeaves(flat, private, scan.names) + patches.keys().asSequence().toList()
            val restoredLeaves = orderLeaves(carried.intersect(selectedIds))
            val fieldCount = desktopData.size + privateData.size
            return RestoreResult(false, restoredLeaves, fieldCount, files, systemFailed)
    }

    private fun restoreLegacy(
        context: Context, prefs: SharedPreferences, uri: Uri, selected: Set<String>
    ): RestoreResult {
        val data = withLegacyCloseDuration(
            context.contentResolver.openInputStream(uri)?.use { Backup.read(it) }
                ?: error("Cannot open backup")
        )
        return restoreLegacyData(data, prefs, selected)
    }

    private fun restoreLegacyFile(file: File, prefs: SharedPreferences, selected: Set<String>): RestoreResult {
        val data = withLegacyCloseDuration(file.inputStream().use { Backup.read(it) })
        return restoreLegacyData(data, prefs, selected)
    }

    private fun restoreLegacyData(data: Map<String, Any>, prefs: SharedPreferences, selected: Set<String>): RestoreResult {
        val selectedIds=BackupParts.owners(selected)
        val filtered=BackupParts.merge(prefs,data,selected,JSONObject())
        check(commitFields(prefs,filtered,filtered.keys))
        val flat = JSONObject()
        for ((k, v) in data) flat.put(k, Backup.jsonValue(k, v))
        val leaves = orderLeaves(actualLeaves(flat, emptyMap(), emptySet()).intersect(selectedIds))
        return RestoreResult(true, leaves, filtered.size, 0, false)
    }

    private fun commitFields(prefs:SharedPreferences, data:Map<String,*>, keys:Set<String>):Boolean {
        if (keys.isEmpty()) return true
        val edit = prefs.edit()
        for (key in keys) when(val value = data[key]) {
            null -> edit.remove(key)
            is Int -> edit.putInt(key,value)
            is Boolean -> edit.putBoolean(key,value)
            is String -> edit.putString(key,value)
            is Set<*> -> edit.putStringSet(key,value.filterIsInstance<String>().toSet())
            else -> error("Invalid preference type")
        }
        return edit.commit()
    }

    internal fun installBatch(stage:File, replacements:List<Pair<File,File>>, commit:()->Unit) {
        val undo = ArrayList<Pair<File,File?>>()
        try {
            for ((source,target) in replacements) {
                val parent = requireNotNull(target.parentFile)
                check(parent.isDirectory || parent.mkdirs())
                val old = if(target.exists()) {
                    check(target.isFile)
                    File(stage, "old-${undo.size}").also { check(target.renameTo(it)) }
                } else null
                undo.add(target to old)
                check(source.renameTo(target))
            }
            commit()
        } catch (failure:Throwable) {
            for ((target,old) in undo.asReversed()) {
                runCatching {
                    if (old == null) target.delete() else check(old.renameTo(target))
                }.onFailure { failure.addSuppressed(it) }
            }
            throw failure
        }
    }
}
