package zes.grh.core.icon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Two-tier AppIconCache: signature keys, bounded LRU, targeted disk invalidation, corrupt safety. */
class AppIconCacheTest {
    private val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Test fun cacheKeysDifferAcrossPackShapeTintCustomVersionAndResolution() {
        val base = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=circle|tint=0", 0, 0, 100, 128)
        val pack = AppIconCache.memoryKey("pkg/.Main", "pack=B|shape=circle|tint=0", 0, 0, 100, 128)
        val shape = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=square|tint=0", 0, 0, 100, 128)
        val tint = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=circle|tint=1", 0, 0, 100, 128)
        val custom = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=circle|tint=0", 0, 0, 101, 128)
        val bucket = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=circle|tint=0", 0, 0, 100, 160)
        val gen = AppIconCache.memoryKey("pkg/.Main", "pack=A|shape=circle|tint=0", 1, 0, 100, 128)
        val component = AppIconCache.memoryKey("pkg/.Other", "pack=A|shape=circle|tint=0", 0, 0, 100, 128)
        val all = setOf(base, pack, shape, tint, custom, bucket, gen, component)
        assertEquals("every signature axis must yield a distinct key", 8, all.size)
    }

    @Test fun boundedLruEvictsLeastRecentlyUsedAndHonorsByteBudget() {
        val lru = AppIconCache.BoundedLru<String, ByteArray>(100) { it.size }
        lru.put("a", ByteArray(40))
        lru.put("b", ByteArray(40))
        assertEquals(80, lru.sizeBytes)
        assertNotNull(lru.get("a")) // touch a so b is least-recently-used
        lru.put("c", ByteArray(40))
        assertNull("b should have been evicted", lru.get("b"))
        assertNotNull(lru.get("a"))
        assertNotNull(lru.get("c"))
        assertTrue(lru.sizeBytes <= 100)
        lru.trimTo(40)
        assertTrue(lru.sizeBytes <= 40)
        lru.removeIf { it == "c" }
        assertNull(lru.get("c"))
    }

    @Test fun trimToHalfAndClearOnlyAffectMemoryBudgetNotIdentity() {
        val lru = AppIconCache.BoundedLru<String, ByteArray>(200) { it.size }
        for (i in 0 until 5) lru.put("k$i", ByteArray(40))
        assertEquals(200, lru.sizeBytes)
        lru.trimTo(100)
        assertEquals("evict whole entries until under budget", 80, lru.sizeBytes)
        lru.clear()
        assertEquals(0, lru.sizeBytes)
        assertEquals(0, lru.size)
    }

    @Test fun singlePackageInvalidationLeavesOtherPackagesOnDisk() {
        val dir = File(System.getProperty("java.io.tmpdir"), "garaho-icon-cache-${System.nanoTime()}").apply { mkdirs() }
        try {
            val a1 = AppIconCache.diskFile(dir, "com.a/.Main", "com.a", "sigA1")
            val a2 = AppIconCache.diskFile(dir, "com.a/.Settings", "com.a", "sigA2")
            val b1 = AppIconCache.diskFile(dir, "com.b/.Main", "com.b", "sigB1")
            for (f in listOf(a1, a2, b1)) f.writeBytes(pngMagic + ByteArray(12))
            assertTrue(a1.name != b1.name)
            assertEquals(2, AppIconCache.deletePackageDisk(dir, "com.a"))
            assertFalse(a1.exists())
            assertFalse(a2.exists())
            assertTrue("unrelated package must stay cached", b1.exists())
            assertEquals(1, AppIconCache.deletePackageDisk(dir, "com.b"))
            assertFalse(b1.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun fullDiskInvalidationRemovesAllStaleStyleFiles() {
        val dir = File(System.getProperty("java.io.tmpdir"), "garaho-icon-cache-full-${System.nanoTime()}").apply { mkdirs() }
        try {
            val f1 = AppIconCache.diskFile(dir, "com.a/.Main", "com.a", "pack1/shape1")
            val f2 = AppIconCache.diskFile(dir, "com.a/.Main", "com.a", "pack2/shape2")
            f1.writeBytes(pngMagic)
            f2.writeBytes(pngMagic)
            AppIconCache.clearDisk(dir)
            assertFalse(f1.exists())
            assertFalse(f2.exists())
            assertTrue(dir.isDirectory)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun corruptAndMissingDiskEntriesAreDetectedSafely() {
        val dir = File(System.getProperty("java.io.tmpdir"), "garaho-icon-cache-corrupt-${System.nanoTime()}").apply { mkdirs() }
        try {
            val missing = File(dir, "missing.png")
            assertFalse(AppIconCache.isReadablePng(missing))
            val short = File(dir, "short.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50)) }
            assertFalse(AppIconCache.isReadablePng(short))
            val junk = File(dir, "junk.png").apply { writeBytes(ByteArray(64) { 7 }) }
            assertFalse(AppIconCache.isReadablePng(junk))
            val validHeader = File(dir, "ok.png").apply { writeBytes(pngMagic + ByteArray(8)) }
            assertTrue(AppIconCache.isReadablePng(validHeader))
            // readDisk must return null (not throw) for a corrupt file and remove it.
            val readCorrupt = runCatching { AppIconCache.readDisk(junk) }
            assertTrue(readCorrupt.isSuccess)
            assertNull(readCorrupt.getOrNull())
            assertFalse("corrupt file should be deleted for a later clean miss", junk.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun invalidateComponentMemoryAffectsOnlyMatchingPrefix() {
        // Pure LRU equivalent of the process-wide memory tier's prefix invalidation.
        val lru = AppIconCache.BoundedLru<String, ByteArray>(1000) { it.size }
        lru.put("com.a/.Main|g0", ByteArray(10))
        lru.put("com.a/.Settings|g0", ByteArray(10))
        lru.put("com.ab/.Main|g0", ByteArray(10))
        assertEquals(2, lru.removeIf { it.startsWith("com.a/") })
        assertNull(lru.get("com.a/.Main|g0"))
        assertNotNull("similar package prefix must not be invalidated", lru.get("com.ab/.Main|g0"))
    }
}
