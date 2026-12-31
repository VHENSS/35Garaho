package zes.grh.core.icon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileInputStream

/**
 * Process-wide two-tier app icon cache shared by Home, App Drawer (grid + list) and search.
 *
 * Tier 1 — bounded in-memory LRU keyed by component + complete rendering signature
 *          (icon pack, uniform shape, tint mode, corner/zoom/adapt, resolution bucket,
 *          custom-icon version, invalidation generation and per-component version).
 *          Icons are decoded/rendered pre-scaled (48–160 px), so 150+ icons remain resident
 *          comfortably inside a cap of 1/8 heap (3–18 MB) on low-RAM Garaho devices.
 * Tier 2 — app-private `cacheDir/icon_cache/` PNG files keyed by component hash +
 *          package lastUpdateTime + style hash. Never part of backups or user storage.
 *
 * Synchronous memory hits keep drawer opening and paging blank-frame-free. Disk reads are
 * validated by PNG signature and automatically delete corrupt/truncated entries.
 */
internal object AppIconCache {
    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    internal class BoundedLru<K, V>(
        private val maxBytes: Int,
        private val sizeOf: (V) -> Int
    ) {
        private val map = LinkedHashMap<K, V>(16, 0.75f, true)
        var sizeBytes: Int = 0
            private set
        val size: Int get() = map.size

        fun get(key: K): V? = map[key]

        fun put(key: K, value: V): V? {
            val old = map.put(key, value)
            if (old != null) sizeBytes -= sizeOf(old)
            sizeBytes += sizeOf(value)
            trimTo(maxBytes)
            return old
        }

        fun remove(key: K): V? {
            val old = map.remove(key) ?: return null
            sizeBytes = (sizeBytes - sizeOf(old)).coerceAtLeast(0)
            return old
        }

        fun removeIf(predicate: (K) -> Boolean): Int {
            val doomed = map.keys.filter(predicate)
            for (k in doomed) remove(k)
            return doomed.size
        }

        fun clear() {
            map.clear()
            sizeBytes = 0
        }

        /** Evicts least-recently-used entries until the byte budget is met. */
        fun trimTo(targetBytes: Int) {
            val it = map.entries.iterator()
            while (sizeBytes > targetBytes && it.hasNext()) {
                val e = it.next()
                sizeBytes -= sizeOf(e.value)
                it.remove()
            }
            if (sizeBytes < 0) sizeBytes = 0
        }

        fun keysSnapshot(): List<K> = map.keys.toList()
    }

    private var memory: BoundedLru<String, Bitmap>? = null
    private var budgetBytes: Int = 8 shl 20

    private fun memory(context: Context? = null): BoundedLru<String, Bitmap> {
        memory?.let { return it }
        val maxHeap = Runtime.getRuntime().maxMemory()
        val budget = (maxHeap / 8).coerceIn(3L shl 20, 18L shl 20).toInt()
        budgetBytes = budget
        val created = BoundedLru<String, Bitmap>(budget) { bitmap: Bitmap ->
            if (bitmap.isRecycled) 0
            else runCatching { bitmap.allocationByteCount }.getOrDefault(bitmap.byteCount)
        }
        return created.also { memory = it }
    }

    /** Explicit initializer (kept idempotent for tests / cold-start tests). */
    fun init(context: Context) {
        memory(context)
    }

    /** Complete signature-aware memory key. Each axis is separated and escaped by a stable prefix. */
    fun memoryKey(
        componentKey: String,
        styleKey: String,
        generation: Int,
        componentVersion: Long,
        customIconVersion: Long,
        resolutionBucket: Int
    ): String = "$componentKey|g$generation|v$componentVersion|c$customIconVersion|r$resolutionBucket|$styleKey"

    fun getMemory(key: String): Bitmap? {
        val b = memory?.get(key) ?: return null
        if (b.isRecycled) {
            memory?.remove(key)
            return null
        }
        return b
    }

    fun putMemory(key: String, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        memory()?.put(key, bitmap)
    }

    /** Removes only memory entries belonging to one component (targeted package invalidation). */
    fun invalidateComponentMemory(componentKey: String): Int =
        memory()?.removeIf { it.startsWith("$componentKey|") } ?: 0

    fun clearMemory() {
        memory?.clear()
    }

    /** Running-low trim: shrink RAM to half the budget; disk stays intact. */
    fun trimToHalf() {
        memory?.trimTo(budgetBytes / 2)
    }

    fun ramSizeBytes(): Int = memory?.sizeBytes ?: 0
    fun ramEntryCount(): Int = memory?.size ?: 0

    fun diskDir(context: Context): File = File(context.cacheDir, "icon_cache").apply { mkdirs() }

    /** File name embeds stable package + component hashes for targeted package invalidation. */
    fun diskFile(dir: File, componentKey: String, packageName: String, signature: String): File =
        File(
            dir,
            keyId(packageName).take(16) + "_" + keyId(componentKey).take(8) + "_" +
                keyId(signature) + ".png"
        )

    fun isReadablePng(file: File): Boolean {
        if (!file.isFile || file.length() < PNG_MAGIC.size.toLong()) return false
        val head = ByteArray(PNG_MAGIC.size)
        val read = runCatching { FileInputStream(file).use { it.read(head) } }.getOrDefault(-1)
        if (read != PNG_MAGIC.size || !head.contentEquals(PNG_MAGIC)) return false
        return true
    }

    /** Validated disk read; corrupt/truncated/non-PNG files are deleted and reported as a miss. */
    fun readDisk(file: File): Bitmap? {
        if (!file.isFile) return null
        if (!isReadablePng(file)) {
            runCatching { file.delete() }
            return null
        }
        val decoded = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        if (decoded == null || decoded.width <= 0 || decoded.height <= 0) {
            runCatching { file.delete() }
            return null
        }
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        return decoded
    }

    fun writeDisk(file: File, bitmap: Bitmap): Boolean = runCatching {
        file.parentFile?.mkdirs()
        writeBitmap(file, bitmap)
        true
    }.getOrDefault(false)

    /** Deletes every cached render belonging to one package (all its activities/styles). */
    fun deletePackageDisk(dir: File, packageName: String): Int {
        val prefix = keyId(packageName).take(16) + "_"
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith(prefix) && f.delete()) removed++
        }
        return removed
    }

    /** Full style invalidation: drop stale disk files as well as the RAM tier. */
    fun clearDisk(dir: File) {
        dir.listFiles()?.forEach { f -> if (f.isFile) f.delete() }
    }
}
