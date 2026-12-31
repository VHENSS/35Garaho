package zes.grh.widget.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.Tile
import kotlin.math.abs
import kotlin.math.min

/**
 * Pure geometry/hit-testing checks for the button-free Home music tile.
 *
 * The tile has exactly one tap target (the whole tile opens the Music Control page), and
 * only two arrangements: a wide strip (cover left, two text lines right) and a stack
 * (cover above the two centred text lines). Every supported size must stay inside its tile.
 */
class MusicLayoutTest {
    private val wideSizes = listOf(
        720f to 360f, 1080f to 360f, 1440f to 360f, 1440f to 720f,
        1080f to 720f, 600f to 400f // 2×1, 3×1, 4×1, 4×2, 3×2, just above the strip ratio
    )
    private val squareSizes = listOf(
        360f to 360f, 720f to 720f, 1080f to 1080f, 1440f to 1440f,
        360f to 720f, 720f to 1080f, 360f to 1080f, 360f to 1440f
    )
    private val allSizes = wideSizes + squareSizes

    private fun assertInside(f: MusicLayout.Frame, w: Float, h: Float) {
        assertTrue("cover side positive for $w×$h", f.coverSide > 0f)
        assertTrue("cover left inside $w×$h: ${f.coverLeft}", f.coverLeft >= -0.01f)
        assertTrue("cover top inside $w×$h: ${f.coverTop}", f.coverTop >= -0.01f)
        assertTrue("cover right inside $w×$h: ${f.coverRight}", f.coverRight <= w + 0.01f)
        assertTrue("cover bottom inside $w×$h: ${f.coverBottom}", f.coverBottom <= h + 0.01f)
        assertTrue("text region inside $w×$h", f.textLeft >= 0f && f.textRight <= w + 0.01f)
        assertTrue("text region has width for $w×$h", f.textWidth > 0f)
        assertTrue("title size for $w×$h", f.titleSize > 0f)
        assertTrue("artist size for $w×$h", f.artistSize > 0f)
        assertTrue("title centre inside $w×$h", f.titleCenterY in -0.01f..(h + 0.01f))
        assertTrue("artist centre inside $w×$h", f.artistCenterY in -0.01f..(h + 0.01f))
        assertTrue("content inside $w×$h", f.contentTop >= -0.01f && f.contentBottom <= h + 0.01f)
    }

    @Test fun wholeTileIsOneTapTargetAndThereAreNoTransportZones() {
        for ((w, h) in allSizes) {
            for (x in listOf(0f, .01f, .2f, .5f, .8f, .99f, 1f)) {
                for (y in listOf(0f, .01f, .2f, .5f, .8f, .99f, 1f)) {
                    assertEquals("$w×$h at $x,$y must open", MusicLayout.OPEN, MusicLayout.hit(x, y))
                }
            }
        }
        // Only the single OPEN result remains; the old transport-zone constants are gone.
        assertEquals(-1, MusicLayout.OPEN)
    }

    @Test fun wideTilesUseLeftSquareCoverAndVerticallyCentredTextBlock() {
        for ((w, h) in wideSizes) {
            val f = MusicLayout.frame(w, h, hasArtist = true)
            assertEquals("$w×$h strip kind", MusicLayout.Kind.STRIP, f.kind)
            assertFalse("$w×$h strip is not centred", f.titleCentered)
            assertInside(f, w, h)
            // Square cover scaled to the inner height (pad = 8.5% of the tile height per side).
            assertEquals("$w×$h cover is square", f.coverSide, f.coverBottom - f.coverTop, 0.01f)
            assertEquals("$w×$h cover fills inner height", h * .83f, f.coverSide, h * .01f)
            assertTrue("$w×$h cover hugs the left edge", f.coverLeft <= w * .12f)
            assertTrue("$w×$h cover is the leftmost element", f.coverLeft < f.textLeft)
            assertTrue("$w×$h text starts after the cover", f.textLeft >= f.coverRight)
            assertTrue("$w×$h text is right of the cover", f.textWidth > w * .08f)
            // The two-line block is vertically centred in the tile.
            assertEquals("$w×$h two-line block centred", h * .5f,
                (f.textTop + f.textBottom) * .5f, h * .02f)
            assertTrue("$w×$h title above artist", f.titleCenterY < f.artistCenterY)
            assertTrue("$w×$h title is the larger line", f.titleSize > f.artistSize)
            assertEquals("$w×$h content vertically centred", h, f.contentTop + f.contentBottom, h * .02f)
        }
    }

    @Test fun squareTilesStackCoverAboveCentredText() {
        for ((w, h) in squareSizes) {
            val f = MusicLayout.frame(w, h, hasArtist = true)
            assertEquals("$w×$h stack kind", MusicLayout.Kind.STACK, f.kind)
            assertTrue("$w×$h stack title centred", f.titleCentered)
            assertInside(f, w, h)
            assertEquals("$w×$h cover centred horizontally", w * .5f, f.coverCx, .01f)
            assertEquals("$w×$h text block centred horizontally", w * .5f,
                (f.textLeft + f.textRight) * .5f, .01f)
            assertTrue("$w×$h cover ends above the title", f.coverBottom <= f.titleCenterY)
            assertTrue("$w×$h title above artist", f.titleCenterY < f.artistCenterY)
            assertTrue("$w×$h cover is square", abs(f.coverBottom - f.coverTop - f.coverSide) < .01f)
            assertTrue("$w×$h cover is not tiny", f.coverSide >= min(w, h) * .25f)
            assertEquals("$w×$h content vertically centred", h, f.contentTop + f.contentBottom, h * .02f)
            assertTrue("$w×$h title is the larger line", f.titleSize > f.artistSize)
        }
    }

    @Test fun artistlessTitleSitsCentredInTheSameTextBlock() {
        for ((w, h) in listOf(1080f to 360f, 1080f to 1080f, 360f to 360f, 360f to 720f)) {
            val withArtist = MusicLayout.frame(w, h, hasArtist = true)
            val idle = MusicLayout.frame(w, h, hasArtist = false)
            assertEquals("$w×$h cover unchanged without artist", withArtist.coverSide, idle.coverSide, .001f)
            assertEquals("$w×$h cover centre unchanged", withArtist.coverCy, idle.coverCy, .001f)
            assertEquals("$w×$h block unchanged", withArtist.blockCenterY, idle.blockCenterY, .001f)
            assertEquals("$w×$h idle title centred in the block", idle.blockCenterY, idle.titleCenterY, .01f)
            assertTrue("$w×$h title moves to the block centre", withArtist.titleCenterY != idle.titleCenterY)
            assertInside(idle, w, h)
        }
    }

    @Test fun everySizeSupportedByTheMusicTileProducesAnInsideFrame() {
        for ((cw, ch) in Tile("music").sizes()) {
            val w = cw * 120f
            val h = ch * 120f
            val f = MusicLayout.frame(w, h, hasArtist = true)
            assertInside(f, w, h)
            assertEquals("$cw×$ch cover square", f.coverSide, f.coverBottom - f.coverTop, 0.01f)
            assertEquals("$cw×$ch kind", if (w >= h * MusicLayout.WIDE_RATIO) MusicLayout.Kind.STRIP
                else MusicLayout.Kind.STACK, f.kind)
        }
    }

    @Test fun degenerateSizesDoNotCrashOrEscape() {
        for ((w, h) in listOf(1f to 1f, 2f to 1f, 1f to 2f, 0f to 0f, 0f to 100f, 100f to 0f)) {
            val f = MusicLayout.frame(w, h)
            assertTrue("$w×$h non-negative cover", f.coverSide >= 0f && f.titleSize >= 0f)
            assertTrue("$w×$h non-negative text", f.textLeft >= 0f && f.textRight >= 0f)
        }
    }

    @Test fun legacyLayoutPreferenceNamesRemainReadableForOldBackups() {
        assertEquals("controls.musicLayout", MUSIC_LAYOUT_KEY)
        assertEquals("controls.musicLayout.4x2", MUSIC_LAYOUT_4X2_KEY)
        assertEquals("controls.musicLayout.4x4", MUSIC_LAYOUT_4X4_KEY)
        assertEquals(MUSIC_LAYOUT_4X2_KEY, musicLayoutKey(false))
        assertEquals(MUSIC_LAYOUT_4X4_KEY, musicLayoutKey(true))
    }
    @Test fun captionTextSizeAdjustsActualGlyphSizeAndReflowsWithoutScalingCover() {
        for ((w, h) in listOf(1080f to 360f, 720f to 720f, 360f to 360f, 360f to 720f)) {
            val base = MusicLayout.frame(w, h, hasArtist = true)
            val small = MusicLayout.frame(w, h, hasArtist = true, textSizePct = 60f)
            val large = MusicLayout.frame(w, h, hasArtist = true, textSizePct = 140f)
            // "Text size" changes title/artist Paint sizes + layout; the cover is not Canvas-scaled.
            assertEquals("$w×$h cover side unchanged", base.coverSide, small.coverSide, .001f)
            assertEquals("$w×$h cover left unchanged", base.coverCx, small.coverCx, .001f)
            assertEquals("$w×$h cover top unchanged", base.coverCy, small.coverCy, .001f)
            assertEquals("$w×$h large cover side unchanged", base.coverSide, large.coverSide, .001f)
            assertTrue("$w×$h smaller title", small.titleSize < base.titleSize)
            assertTrue("$w×$h larger title", large.titleSize > base.titleSize)
            assertTrue("$w×$h smaller artist", small.artistSize < base.artistSize)
            assertTrue("$w×$h larger artist", large.artistSize > base.artistSize)
            assertTrue("$w×$h smaller text block", small.textBottom - small.textTop < base.textBottom - base.textTop)
            assertTrue("$w×$h larger text block", large.textBottom - large.textTop > base.textBottom - base.textTop)
            assertTrue("$w×$h small title above artist", small.titleCenterY < small.artistCenterY)
            assertTrue("$w×$h large title above artist", large.titleCenterY < large.artistCenterY)
            assertInside(small, w, h)
            assertInside(large, w, h)
        }
    }

    @Test fun oversizedCaptionTextIsClampedInsideEverySupportedTile() {
        for ((cw, ch) in Tile("music").sizes()) {
            val w = cw * 120f
            val h = ch * 120f
            for (pct in listOf(30f, 50f, 75f, 100f, 125f, 150f)) {
                val f = MusicLayout.frame(w, h, hasArtist = true, textSizePct = pct)
                assertInside(f, w, h)
                assertTrue("$cw×$ch@$pct title above artist", f.titleCenterY < f.artistCenterY)
                assertTrue("$cw×$ch@$pct cover remains square", abs((f.coverBottom - f.coverTop) - f.coverSide) < .01f)
                assertTrue("$cw×$ch@$pct text block inside", f.textTop >= -0.01f && f.textBottom <= h + 0.01f)
            }
        }
    }

    @Test fun captionTextSizeKeepsArtistlessTitleCentredInBlock() {
        for ((w, h) in listOf(1080f to 360f, 720f to 720f)) {
            for (pct in listOf(60f, 100f, 140f)) {
                val f = MusicLayout.frame(w, h, hasArtist = false, textSizePct = pct)
                assertEquals("$w×$h@$pct title centred in block", f.blockCenterY, f.titleCenterY, .01f)
                assertInside(f, w, h)
            }
        }
    }

}
