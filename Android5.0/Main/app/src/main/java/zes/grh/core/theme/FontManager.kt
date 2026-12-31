package zes.grh.core.theme

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.view.*
import android.widget.TextView
import java.io.File

object FontManager {
    @Volatile var current: Typeface = Typeface.SANS_SERIF
        private set
    @Volatile var original: Typeface? = null
        private set
    @Volatile var imported: Typeface? = null
        private set
    @Volatile var bundled = false
        private set

    /**
     * Android-free description of the six bundled VHENSSans global weights.
     *
     * Global order: 0 Thin, 1 Light, 2 Regular, 3 Medium, 4 Bold, 5 Black.
     * The clock keeps its historical five-choice order (Thin..Bold) via [bundledFor],
     * so index 5 (Black) is reachable only through the global `font.weight` key.
     */
    object GlobalWeights {
        const val COUNT = 6
        const val DEFAULT = 2
        const val CLOCK_COUNT = 5
        val files: List<String> = listOf(
            "VHENSSans-Thin.ttf",
            "VHENSSans-Light.ttf",
            "VHENSSans-Regular.ttf",
            "VHENSSans-Medium.ttf",
            "VHENSSans-Bold.ttf",
            "VHENSSans-Black.ttf"
        )

        fun clamp(index: Int): Int = index.coerceIn(0, COUNT - 1)

        fun fileFor(index: Int): String = files[clamp(index)]

        /** Clock face index: always 0..4, never reaching the Black face. */
        fun clockIndex(index: Int): Int = index.coerceIn(0, CLOCK_COUNT - 1)
    }

    private val bundledWeights = Array<Typeface?>(GlobalWeights.COUNT) { null }
    private val weightFiles = GlobalWeights.files

    /**
     * Loads the font set and selects [current] for the global [mode] and six-step [weight].
     * Backward compatible: the two-argument call keeps the historical Regular weight.
     *   0 bundled VHENSSans (weight-aware, falls back to the original/regular face)
     *   1 system default sans (weight ignored)
     *   2 imported TTF/OTF (falls back to system sans when the file is absent)
     */
    fun load(context: Context, mode: Int, weight: Int = GlobalWeights.DEFAULT) {
        val fonts = context.assets.list("fonts").orEmpty()
            .filter { it.substringAfterLast('.').lowercase() in listOf("ttf", "otf") }
        // Prefer the complete bundled VHENSSans family; fall back to any original font.
        original = (if ("VHENSSans-Regular.ttf" in fonts) "VHENSSans-Regular.ttf" else fonts.sorted().firstOrNull())
            ?.let { runCatching { Typeface.createFromAsset(context.assets, "fonts/$it") }.getOrNull() }
        for (i in 0 until GlobalWeights.COUNT) {
            bundledWeights[i] = if (weightFiles[i] in fonts)
                runCatching { Typeface.createFromAsset(context.assets, "fonts/${weightFiles[i]}") }.getOrNull()
            else null
        }
        bundled = original != null
        imported = File(context.filesDir, "font").takeIf { it.isFile }
            ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
        current = typefaceFor(mode, weight)
    }

    /**
     * Face that [load] selects for [mode] and [weight] using the fonts currently cached,
     * without changing [current]. Used by the font editor for an instant live preview while
     * Home.loadFont() finishes its background reload.
     */
    fun typefaceFor(mode: Int, weight: Int = GlobalWeights.DEFAULT): Typeface = when (mode) {
        2 -> imported
        1 -> Typeface.SANS_SERIF
        else -> bundledWeights.getOrNull(GlobalWeights.clamp(weight)) ?: original
    } ?: Typeface.SANS_SERIF

    /** Actual VHENSSans face for the clock's Thin..Bold order; null when unavailable. */
    fun bundledFor(weightIndex: Int): Typeface? =
        bundledWeights.getOrNull(GlobalWeights.clockIndex(weightIndex))

    fun install(c: Context, uri: Uri) {
        val file = File(c.filesDir, "font.tmp")
        try {
            c.contentResolver.openInputStream(uri)!!.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buffer); if (n < 0) break
                        total += n; require(total <= 32 * 1024 * 1024); out.write(buffer, 0, n)
                    }
                }
            }
            val header = java.io.DataInputStream(file.inputStream()).use { it.readInt() }
            require(header == 0x10000 || header == 0x4f54544f || header == 0x74727565)
            Typeface.createFromFile(file)
            check(file.renameTo(File(c.filesDir, "font")))
        } finally { file.delete() }
    }

    fun bind(v: View) {
        if (v is TextView) v.typeface = Typeface.create(current, v.typeface?.style ?: Typeface.NORMAL)
        if (v is ViewGroup) for (i in 0 until v.childCount) bind(v.getChildAt(i))
    }
}
