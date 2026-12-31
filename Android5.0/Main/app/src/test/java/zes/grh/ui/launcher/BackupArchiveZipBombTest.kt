package zes.grh.ui.launcher

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Security regression coverage for untrusted `.vhlbackup` ZIP archive handling.
 *
 * Uses only `java.util.zip` + a temp directory: no Android framework, no network. All limits
 * are the real production limits from `BackupArchive` (8 MiB per icon, 1 MiB manifest,
 * 512 entries, 128 MiB cumulative); an archive that exceeds any of them must be rejected
 * during `inspectLocal`, before any restore (and therefore before any preference/file write).
 */
class BackupArchiveZipBombTest {
    private val tempDirs = ArrayList<File>()

    @After fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    private fun tempDir(tag: String): File =
        Files.createTempDirectory("vhl-zipsec-$tag-").toFile().also { tempDirs += it }

    private fun zip(root: File, name: String, build: (ZipOutputStream) -> Unit): File {
        val file = File(root, name)
        ZipOutputStream(BufferedOutputStream(FileOutputStream(file))).use { z -> build(z); z.finish() }
        return file
    }

    private fun writeZeros(z: ZipOutputStream, bytes: Long, chunk: ByteArray) {
        var left = bytes
        while (left > 0) {
            val n = minOf(left, chunk.size.toLong()).toInt()
            z.write(chunk, 0, n)
            left -= n
        }
    }

    private fun iconName(index: Int): String =
        "icons/" + index.toString(16).padStart(64, '0') + ".png"

    private fun inspectFailure(file: File): Throwable? =
        runCatching { BackupArchive.inspectLocal(file) }.exceptionOrNull()

    @Test fun oversizedJsonEntryIsRejectedBeforeParsing() {
        val root = tempDir("oversized-json")
        val chunk = ByteArray(64 * 1024) { '{'.code.toByte() }
        val file = zip(root, "oversized-manifest.vhlbackup") { z ->
            z.putNextEntry(ZipEntry("manifest.json"))
            writeZeros(z, 1024L * 1024 + 8, chunk)
            z.closeEntry()
        }
        val error = inspectFailure(file)
        assertTrue("an oversized manifest must be rejected", error != null)
        assertTrue("expected the JSON entry cap, got: ${error?.message}",
            error?.message.orEmpty().contains("JSON entry is too large"))
    }

    @Test fun extremeCompressionRatioCannotBypassTheIconCap() {
        val root = tempDir("ratio")
        val chunk = ByteArray(64 * 1024)
        // 8 MiB icon limit + 1 byte, compressed from zeros -> tiny file with a huge ratio.
        val file = zip(root, "ratio.vhlbackup") { z ->
            z.putNextEntry(ZipEntry(iconName(0)))
            writeZeros(z, 8L * 1024 * 1024 + 1, chunk)
            z.closeEntry()
        }
        assertTrue("fixture must be a high-ratio bomb (compressed ${file.length()} bytes)",
            file.length() < 128 * 1024)
        val error = inspectFailure(file)
        assertTrue("a highly compressible oversized entry must be rejected", error != null)
        assertTrue("expected the decompressed size cap, got: ${error?.message}",
            error?.message.orEmpty().contains("Archive entry is too large"))
    }

    @Test fun cumulativeDecompressedBytesAreCappedAt128MiB() {
        val root = tempDir("cumulative")
        val chunk = ByteArray(64 * 1024)
        // 16 x 8 MiB = exactly 128 MiB, then one tiny 17th entry. The archive must be rejected
        // before that 17th byte is accepted. (No staging files are written by inspectLocal.)
        val file = zip(root, "cumulative.vhlbackup") { z ->
            for (i in 0 until 16) {
                z.putNextEntry(ZipEntry(iconName(i)))
                writeZeros(z, 8L * 1024 * 1024, chunk)
                z.closeEntry()
            }
            z.putNextEntry(ZipEntry(iconName(16)))
            z.write(0)
            z.closeEntry()
        }
        val error = inspectFailure(file)
        assertTrue("an archive over the cumulative 128 MiB cap must be rejected", error != null)
        assertTrue("expected the cumulative/entry cap, got: ${error?.message}",
            error?.message.orEmpty().contains("Archive entry is too large") ||
                error?.message.orEmpty().contains("entry is too large"))
    }

    @Test fun tooManyArchiveEntriesAreRejected() {
        val root = tempDir("entry-count")
        val file = zip(root, "entries.vhlbackup") { z ->
            for (i in 0..512) { // 513 entries > ENTRY_LIMIT 512
                z.putNextEntry(ZipEntry("junk/$i"))
                z.write(0)
                z.closeEntry()
            }
        }
        val error = inspectFailure(file)
        assertTrue("a 513-entry archive must be rejected", error != null)
        assertTrue("expected the entry-count cap, got: ${error?.message}",
            error?.message.orEmpty().contains("Too many archive entries"))
    }

    @Test fun zipSlipNamesAreRejectedAndNeverWritten() {
        val root = tempDir("slip")
        val parent = root.parentFile!!
        val unsafeNames = listOf(
            "../escape.vhlbackup-test",
            "../../outside.vhlbackup-test",
            "/absolute.vhlbackup-test",
            "icons\\..\\evil.png",
            "..hidden/child",
            "ok/../../escape2.vhlbackup-test"
        )
        for ((i, name) in unsafeNames.withIndex()) {
            val file = zip(root, "slip-$i.vhlbackup") { z ->
                z.putNextEntry(ZipEntry(name))
                z.write("slip".toByteArray())
                z.closeEntry()
            }
            val error = inspectFailure(file)
            assertTrue("unsafe entry '$name' must be rejected", error != null)
            assertTrue("expected the unsafe-name check for '$name', got: ${error?.message}",
                error?.message.orEmpty().contains("Unsafe archive entry"))
        }
        assertFalse("traversal must never create a file next to the backup dir",
            File(parent, "escape.vhlbackup-test").exists())
        assertFalse("traversal must never create an outside file",
            File(parent, "outside.vhlbackup-test").exists())
        assertFalse("absolute path must never be written",
            File("/absolute.vhlbackup-test").exists())
        assertFalse("no escaped file may exist inside the temp dir",
            File(root, "escape2.vhlbackup-test").exists())
    }
}
