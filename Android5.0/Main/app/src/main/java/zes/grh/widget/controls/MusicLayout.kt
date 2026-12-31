package zes.grh.widget.controls

import kotlin.math.max
import kotlin.math.min

/** Legacy music-layout preferences. Kept only so old backups and prefs stay readable. */
const val MUSIC_LAYOUT_KEY = "controls.musicLayout"

/** Per-size layout preferences from the old transport-button widget. */
const val MUSIC_LAYOUT_4X2_KEY = "controls.musicLayout.4x2"
const val MUSIC_LAYOUT_4X4_KEY = "controls.musicLayout.4x4"

fun musicLayoutKey(expanded: Boolean): String = if (expanded) MUSIC_LAYOUT_4X4_KEY else MUSIC_LAYOUT_4X2_KEY

/**
 * Android-free geometry for the button-free Home music tile.
 *
 * The widget has exactly one interaction: the whole tile opens the Music Control page
 * ([OPEN]). The classic/split transport hit zones are gone with the previous/play/next
 * drawings; the legacy preference keys above no longer alter this widget.
 *
 * Two arrangements cover every supported span:
 *  - [Kind.STRIP] for wide tiles (2×1, 3×1, 4×1, 4×2 …): a crisp square album cover scaled
 *    to the inner height sits at the left, with two vertically centred text lines to its right.
 *  - [Kind.STACK] for square/portrait tiles (1×1, 2×2, 3×3, 4×4 …): the square cover is
 *    centred above the two centred text lines.
 *
 * [frame] is the single source of truth for the renderer and the JVM geometry tests: every
 * cover and text box it returns lies inside the widget (for any positive size).
 */
object MusicLayout {
    /** The whole tile is a single tap target: open the Music Control page. */
    const val OPEN = -1

    /** Tiles at least this wide relative to their height use the horizontal strip. */
    const val WIDE_RATIO = 1.35f

    enum class Kind { STRIP, STACK }

    /**
     * Pixel geometry for one music tile. The title/artist vertical centres account for the
     * single-line text heights; when [hasArtist] is false the title is centred in the same
     * two-line text block so the cover never jumps between songs with and without an artist.
     */
    data class Frame(
        val kind: Kind,
        val coverCx: Float,
        val coverCy: Float,
        val coverSide: Float,
        val textLeft: Float,
        val textRight: Float,
        val titleCenterY: Float,
        val titleSize: Float,
        val artistCenterY: Float,
        val artistSize: Float,
        val titleCentered: Boolean,
        val blockCenterY: Float,
        val textTop: Float,
        val textBottom: Float,
        val contentTop: Float,
        val contentBottom: Float
    ) {
        val coverLeft: Float get() = coverCx - coverSide * .5f
        val coverTop: Float get() = coverCy - coverSide * .5f
        val coverRight: Float get() = coverCx + coverSide * .5f
        val coverBottom: Float get() = coverCy + coverSide * .5f
        val textWidth: Float get() = textRight - textLeft
    }

    private val EMPTY = Frame(
        kind = Kind.STACK,
        coverCx = 0f, coverCy = 0f, coverSide = 0f,
        textLeft = 0f, textRight = 0f,
        titleCenterY = 0f, titleSize = 0f,
        artistCenterY = 0f, artistSize = 0f,
        titleCentered = true, blockCenterY = 0f,
        textTop = 0f, textBottom = 0f,
        contentTop = 0f, contentBottom = 0f
    )

    private const val PAD = 0.085f
    private const val LINE = 1.15f
    private const val STRIP_GAP = 0.075f
    private const val STRIP_TITLE = 0.215f
    private const val STRIP_ARTIST = 0.140f
    private const val STRIP_LINE_GAP = 0.045f
    private const val STACK_PAD = 0.080f
    private const val STACK_TITLE = 0.118f
    private const val STACK_ARTIST = 0.082f
    private const val STACK_LINE_GAP = 0.024f
    private const val STACK_COVER_GAP = 0.060f

    fun kind(w: Float, h: Float): Kind = if (w >= h * WIDE_RATIO) Kind.STRIP else Kind.STACK

    /** The whole tile opens the Music Control page; no transport zone exists any more. */
    @Suppress("UNUSED_PARAMETER")
    fun hit(x: Float, y: Float): Int = OPEN

    fun frame(w: Float, h: Float, hasArtist: Boolean = true, textSizePct: Float = 90f): Frame {
        if (w <= 0f || h <= 0f) return EMPTY
        val base = if (kind(w, h) == Kind.STRIP) strip(w, h, hasArtist) else stack(w, h, hasArtist)
        val pct = textSizePct.coerceIn(30f, 150f)
        return if (pct == 100f) base else applyTextSize(base, w, h, hasArtist, pct / 100f)
    }

    /**
     * Reflows the text block for an actual font-size change (not Canvas.scale(scale)):
     * title/artist heights, centres and the ellipsis box all use the new glyph sizes.
     * The cover is never scaled, the block keeps its anchor where possible, and a large
     * setting is clamped to the room actually available in the tile so it can never spill out.
     */
    private fun applyTextSize(base: Frame, w: Float, h: Float, hasArtist: Boolean, factor: Float): Frame {
        val baseTitleH = base.titleSize * LINE
        val baseArtistH = base.artistSize * LINE
        val baseGap = if (hasArtist) max(0f, base.artistCenterY - base.titleCenterY - (baseTitleH + baseArtistH) * .5f) else 0f
        val baseBlockH = if (hasArtist) baseTitleH + baseGap + baseArtistH else baseTitleH
        if (baseBlockH <= 0f) return base
        val topLimit = if (base.kind == Kind.STRIP) h * PAD else base.textTop
        val bottomLimit = if (base.kind == Kind.STRIP) h - h * PAD else h
        val maxBlockH = max(0f, bottomLimit - topLimit)
        val f = min(factor, if (maxBlockH > 0f) (maxBlockH / baseBlockH).coerceAtLeast(0.01f) else factor)
        val blockH = baseBlockH * f
        val top = (base.blockCenterY - blockH * .5f).coerceIn(topLimit, max(topLimit, bottomLimit - blockH))
        val bottom = top + blockH
        val center = top + blockH * .5f
        val titleH = baseTitleH * f
        val artistH = baseArtistH * f
        val gap = baseGap * f
        val titleCenter = if (hasArtist) top + titleH * .5f else center
        val artistCenter = if (hasArtist) top + titleH + gap + artistH * .5f else center
        return base.copy(
            titleCenterY = titleCenter,
            titleSize = base.titleSize * f,
            artistCenterY = artistCenter,
            artistSize = base.artistSize * f,
            blockCenterY = center,
            textTop = top,
            textBottom = bottom,
            contentTop = if (base.kind == Kind.STRIP) min(topLimit, top) else base.contentTop,
            contentBottom = if (base.kind == Kind.STRIP) max(bottomLimit, bottom) else bottom
        )
    }

    private fun strip(w: Float, h: Float, hasArtist: Boolean): Frame {
        val pad = h * PAD
        val side = max(1f, h - pad * 2f)
        val left = min(pad + side + h * STRIP_GAP, w - pad - 1f).coerceAtLeast(pad)
        val right = max(left + 1f, w - pad)
        val textW = right - left
        val title = max(1f, min(h * STRIP_TITLE, textW * 0.34f))
        val artist = max(1f, min(h * STRIP_ARTIST, textW * 0.26f))
        val lineGap = h * STRIP_LINE_GAP
        val titleH = title * LINE
        val artistH = artist * LINE
        val blockH = titleH + lineGap + artistH
        val blockTop = (h - blockH) * .5f
        val blockCenter = blockTop + blockH * .5f
        return Frame(
            kind = Kind.STRIP,
            coverCx = pad + side * .5f,
            coverCy = h * .5f,
            coverSide = side,
            textLeft = left,
            textRight = right,
            titleCenterY = if (hasArtist) blockTop + titleH * .5f else blockCenter,
            titleSize = title,
            artistCenterY = blockTop + titleH + lineGap + artistH * .5f,
            artistSize = artist,
            titleCentered = false,
            blockCenterY = blockCenter,
            textTop = blockTop,
            textBottom = blockTop + blockH,
            contentTop = min(pad, blockTop),
            contentBottom = max(h - pad, blockTop + blockH)
        )
    }

    private fun stack(w: Float, h: Float, hasArtist: Boolean): Frame {
        val s = min(w, h)
        val pad = s * STACK_PAD
        val innerW = max(1f, w - pad * 2f)
        val title = max(1f, s * STACK_TITLE)
        val artist = max(1f, s * STACK_ARTIST)
        val lineGap = s * STACK_LINE_GAP
        val titleH = title * LINE
        val artistH = artist * LINE
        val textH = titleH + lineGap + artistH
        val coverGap = s * STACK_COVER_GAP
        val availableCover = h - pad * 2f - coverGap - textH
        val side = min(innerW, availableCover).coerceAtLeast(min(innerW, s * 0.25f))
        val blockH = side + coverGap + textH
        val top = max(0f, (h - blockH) * .5f)
        val textTop = top + side + coverGap
        val blockCenter = textTop + textH * .5f
        return Frame(
            kind = Kind.STACK,
            coverCx = w * .5f,
            coverCy = top + side * .5f,
            coverSide = side,
            textLeft = pad,
            textRight = w - pad,
            titleCenterY = if (hasArtist) textTop + titleH * .5f else blockCenter,
            titleSize = title,
            artistCenterY = textTop + titleH + lineGap + artistH * .5f,
            artistSize = artist,
            titleCentered = true,
            blockCenterY = blockCenter,
            textTop = textTop,
            textBottom = textTop + textH,
            contentTop = top,
            contentBottom = top + blockH
        )
    }
}
