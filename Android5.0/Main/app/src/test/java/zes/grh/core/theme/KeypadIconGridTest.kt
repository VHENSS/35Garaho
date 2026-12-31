package zes.grh.core.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure-JVM model and source contract for the 3-column × 4-row real-icon pack picker.
 *
 * The old picker was a single-column list of icon names.  These tests pin the new grid:
 * a 12-slot page system, clamped 2D D-pad movement that crosses pages vertically, page
 * jumps from the top softkeys, large-pack reachability, and the source-level wiring of
 * real icons (`IconPack.drawable` → bitmap thumbnail), auto-scroll, fallback badges,
 * full-screen chrome, OK/Back handling and the 14-locale string reuse.
 */
class KeypadIconGridTest {

    private val gridSrc: String get() = themeFile("src/main/java/zes/grh/core/theme/KeypadIconGridPicker.kt").readText()
    private val modelSrc: String get() = themeFile("src/main/java/zes/grh/core/theme/IconGridModel.kt").readText()
    private val iconSrc: String get() = themeFile("src/main/java/zes/grh/core/theme/KeypadIconEditor.kt").readText()

    // ---------------------------------------------------------------- geometry

    @Test fun gridIsThreeColumnsByFourRowsWithTwelveSlotPages() {
        assertEquals(3, IconGridModel.COLUMNS)
        assertEquals(4, IconGridModel.ROWS)
        assertEquals(12, IconGridModel.PAGE_SIZE)
        assertEquals(IconGridModel.COLUMNS * IconGridModel.ROWS, IconGridModel.PAGE_SIZE)

        assertEquals(0, IconGridModel.pageCount(0))
        assertEquals(1, IconGridModel.pageCount(1))
        assertEquals(1, IconGridModel.pageCount(12))
        assertEquals(2, IconGridModel.pageCount(13))
        assertEquals(2, IconGridModel.pageCount(24))
        assertEquals(3, IconGridModel.pageCount(25))
        assertEquals(9, IconGridModel.pageCount(100))
    }

    @Test fun pageRangesCoverEveryIconExactlyOnce() {
        val total = 26
        val seen = ArrayList<Int>()
        for (page in 0 until IconGridModel.pageCount(total)) {
            val range = IconGridModel.pageRange(page, total)
            for (i in range) seen += i
            assertEquals(IconGridModel.cellCount(page, total), range.count())
        }
        assertEquals((0 until total).toList(), seen)
        assertEquals(0..11, IconGridModel.pageRange(0, total))
        assertEquals(12..23, IconGridModel.pageRange(1, total))
        assertEquals(24..25, IconGridModel.pageRange(2, total))
        assertEquals(24..25, IconGridModel.pageRange(99, total)) // out-of-range page clamps to the last
        assertEquals(0..11, IconGridModel.pageRange(-4, total))
        assertTrue(IconGridModel.pageRange(0, 0).isEmpty())
        assertEquals(0, IconGridModel.pageCount(0))
    }

    @Test fun pageOfAndStartClampOutOfRangeInputs() {
        assertEquals(0, IconGridModel.pageOf(-5, 30))
        assertEquals(0, IconGridModel.pageOf(0, 30))
        assertEquals(0, IconGridModel.pageOf(11, 30))
        assertEquals(1, IconGridModel.pageOf(12, 30))
        assertEquals(2, IconGridModel.pageOf(29, 30))
        assertEquals(2, IconGridModel.pageOf(999, 30))
        assertEquals(0, IconGridModel.pageOf(3, 0))
        assertEquals(0, IconGridModel.startOfPage(-4, 30))
        assertEquals(12, IconGridModel.startOfPage(1, 30))
        assertEquals(24, IconGridModel.startOfPage(99, 30))
        assertEquals(0, IconGridModel.startOfPage(0, 0))
    }

    // ---------------------------------------------------------------- D-pad 2D

    @Test fun leftRightMovesInsideTheRowAndClampsAtTheColumns() {
        val total = 24
        assertEquals(1, IconGridModel.move(0, 1, 0, total))
        assertEquals(2, IconGridModel.move(1, 1, 0, total))
        assertEquals(2, IconGridModel.move(2, 1, 0, total))  // right edge clamps
        assertEquals(3, IconGridModel.move(4, -1, 0, total))
        assertEquals(3, IconGridModel.move(3, -1, 0, total))  // left edge clamps
        assertEquals(11, IconGridModel.move(10, 1, 0, total))
        assertEquals(11, IconGridModel.move(11, 1, 0, total)) // does not wrap to next row
        assertEquals(9, IconGridModel.move(10, -1, 0, total))
        assertEquals(9, IconGridModel.move(9, -1, 0, total)) // does not wrap to previous row
        assertEquals(0, IconGridModel.move(0, -1, 0, total))
    }

    @Test fun upDownKeepsTheColumnAndCrossesPageBoundaries() {
        val total = 24
        assertEquals(3, IconGridModel.move(0, 0, 1, total))
        assertEquals(5, IconGridModel.move(2, 0, 1, total))
        assertEquals(0, IconGridModel.move(0, 0, -1, total))   // top row clamps
        assertEquals(2, IconGridModel.move(2, 0, -1, total))
        assertEquals(12, IconGridModel.move(9, 0, 1, total))   // bottom row -> next page
        assertEquals(14, IconGridModel.move(11, 0, 1, total))
        assertEquals(9, IconGridModel.move(12, 0, -1, total))  // top row -> previous page
        assertEquals(11, IconGridModel.move(14, 0, -1, total))
        assertEquals(23, IconGridModel.move(20, 0, 1, total)) // full last row keeps the column
        assertEquals(21, IconGridModel.move(21, 0, 1, total)) // bottom row clamps
        assertEquals(18, IconGridModel.move(21, 0, -1, total))
    }

    @Test fun movesClampAtTheLastRealIconOfAnIncompleteFinalPage() {
        val total = 14
        assertEquals(13, IconGridModel.move(12, 1, 0, total))
        assertEquals(13, IconGridModel.move(13, 1, 0, total))
        assertEquals(13, IconGridModel.move(13, 0, 1, total))
        assertEquals(10, IconGridModel.move(13, 0, -1, total))
        assertEquals(12, IconGridModel.move(12, -1, 0, total))
        // slot 2 of the last page does not exist (page has only 2 real cells): the vertical
        // step from row 3 lands on the last real icon rather than outside the catalog.
        assertEquals(13, IconGridModel.move(11, 0, 1, total))
        assertEquals(13, IconGridModel.move(13, 0, 0, total))
        assertEquals(0, IconGridModel.move(3, 0, 0, 0))
        assertEquals(1, IconGridModel.move(-99, 1, 0, 5))
        assertEquals(4, IconGridModel.move(99, 0, 0, 5))
    }

    @Test fun everyIconOfALargePackIsReachableWithTheDpad() {
        for (total in listOf(1, 7, 12, 13, 14, 26, 101, 250)) {
            val seen = LinkedHashSet<Int>()
            val queue = ArrayDeque<Int>()
            queue.add(0)
            seen.add(0)
            while (queue.isNotEmpty()) {
                val at = queue.removeFirst()
                for (step in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                    val next = IconGridModel.move(at, step.first, step.second, total)
                    if (next in 0 until total && seen.add(next)) queue.add(next)
                }
            }
            assertEquals("total=$total", total, seen.size)
            assertEquals("total=$total", (0 until total).toSet(), seen)
        }
        // A pure Down walk visits the whole first column and stops on its last icon; a
        // pure Up walk returns to the first icon.
        var at = 0
        val column = ArrayList<Int>()
        column += at
        while (true) {
            val next = IconGridModel.move(at, 0, 1, 101)
            if (next == at) break
            at = next
            column += at
        }
        assertEquals(34, column.size)
        assertEquals(99, column.last())
        var back = at
        while (true) {
            val prev = IconGridModel.move(back, 0, -1, 101)
            if (prev == back) break
            back = prev
        }
        assertEquals(0, back)
    }

    // ---------------------------------------------------------------- page jumps

    @Test fun pageStepKeepsTheSlotAndClampsAtTheEnds() {
        assertEquals(12, IconGridModel.pageStep(0, 1, 30))
        assertEquals(22, IconGridModel.pageStep(10, 1, 30))
        assertEquals(24, IconGridModel.pageStep(24, 1, 30)) // last page clamps
        assertEquals(10, IconGridModel.pageStep(22, -1, 30))
        assertEquals(1, IconGridModel.pageStep(1, -1, 30))
        // incomplete last page: slot 10 on page 1 (22) has no cell on page 2 -> last icon 29
        assertEquals(29, IconGridModel.pageStep(22, 1, 30))
        assertEquals(5, IconGridModel.pageStep(5, -5, 30))
        assertEquals(0, IconGridModel.pageStep(5, 0, 0))
        assertTrue(IconGridModel.isFirstPage(0, 30))
        assertTrue(IconGridModel.isLastPage(29, 30))
        assertFalse(IconGridModel.isLastPage(0, 30))
    }

    // ---------------------------------------------------------------- fallback

    @Test fun fallbackInitialIsAStableLetterOrDigitBadge() {
        assertEquals("C", IconGridModel.fallbackInitial("chrome"))
        assertEquals("M", IconGridModel.fallbackInitial("  maps"))
        assertEquals("9", IconGridModel.fallbackInitial("9gag"))
        assertEquals("?", IconGridModel.fallbackInitial(""))
        assertEquals("?", IconGridModel.fallbackInitial("   "))
        assertEquals("P", IconGridModel.fallbackInitial("_private"))
        assertEquals("A", IconGridModel.fallbackInitial("--arc"))
        assertEquals("-", IconGridModel.fallbackInitial("--"))
    }

    // ---------------------------------------------------------------- source contract

    @Test fun pickerUsesRealPackIconsWithFallbackAndLazyPaging() {
        val src = gridSrc
        // Real icons come from the same IconPack path the legacy touch GridView used.
        assertTrue(src.contains("IconPack.open(activity, packPackage, true)"))
        assertTrue(src.contains("pack.drawable(iconName)"))
        assertTrue(src.contains("Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)"))
        assertTrue(src.contains("drawable.setBounds(0, 0, sizePx, sizePx)"))
        assertTrue(src.contains("drawable.draw(Canvas(bitmap))"))
        assertTrue(src.contains("setImageBitmap(bitmap)"))
        assertTrue(src.contains("ImageView.ScaleType.FIT_CENTER"))
        assertTrue(src.contains("IconGridModel.fallbackInitial("))
        assertTrue(src.contains("R.string.v_failed")) // missing icon: toast, do not apply
        assertTrue(src.contains("R.string.v_no_items"))
        assertTrue(src.contains("R.string.v_loading"))
        assertTrue(src.contains("R.string.v_from_pack"))
        // Lazy page loading off the main thread with a stale-response token.
        assertTrue(src.contains("withContext(Dispatchers.IO)"))
        assertTrue(src.contains("loadToken"))
        assertTrue(src.contains("pageBitmaps"))
        assertTrue(src.contains("bindPageImages()"))
        // 3×4 page rendering: exactly ROWS rows × COLUMNS weighted cells.
        assertTrue(src.contains("for (rowIndex in 0 until IconGridModel.ROWS)"))
        assertTrue(src.contains("for (column in 0 until IconGridModel.COLUMNS)"))
        assertTrue(src.contains("IconGridModel.pageRange(page, names.size)"))
        assertTrue(src.contains("LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)"))
        // Names are a small subtitle, and the focused name is shown above the grid.
        assertTrue(src.contains("focusedNameView.text = focusedName"))
        assertTrue(src.contains("textSize = 10.5f"))
        assertTrue(src.contains("maxLines = 2"))
        assertTrue(src.contains("ellipsize = TextUtils.TruncateAt.END"))
        // Visible focus uses restrained MD2 tonal tint + thin accent border (zero heavy legacy fill).
        assertTrue(src.contains("val selectedFill = ColorUtils.setAlphaComponent(resolvedAccent"))
        assertTrue(src.contains("holder.label.setTextColor(if (selected) resolvedInk else secondaryInk)"))
        assertTrue(src.contains("updateHighlight()"))
        // Real-time off-UI-thread keyword search with debounced filtering and empty state.
        assertTrue(src.contains("IconSearchIndex.buildEntry("))
        assertTrue(src.contains("IconSearchIndex.filter("))
        assertTrue(src.contains("R.string.icon_pack_search_hint"))
        assertTrue(src.contains("R.string.icon_pack_search_empty"))
    }

    @Test fun pickerWiresTwoDimensionalDpadPagingAndAutoScroll() {
        val src = gridSrc
        assertTrue(src.contains("GarahoKey.DPAD_UP ->"))
        assertTrue(src.contains("moveFocus(0, -1)"))
        assertTrue(src.contains("GarahoKey.DPAD_DOWN -> { moveFocus(0, 1); true }"))
        assertTrue(src.contains("GarahoKey.DPAD_LEFT -> { moveFocus(-1, 0); true }"))
        assertTrue(src.contains("GarahoKey.DPAD_RIGHT -> { moveFocus(1, 0); true }"))
        assertTrue(src.contains("IconGridModel.move(focus, dx, dy, names.size)"))
        assertTrue(src.contains("IconGridModel.pageStep(focus, delta, names.size)"))
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_TOP -> { jumpPage(-1); true }"))
        assertTrue(src.contains("GarahoKey.SOFT_RIGHT_TOP -> { jumpPage(1); true }"))
        assertTrue(src.contains("GarahoKey.OK -> { selectCurrent(); true }"))
        assertTrue(src.contains("GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { handleBackAction(); true }"))
        assertTrue(src.contains("GarahoKey.SOFT_LEFT_BOTTOM ->"))
        assertTrue(src.contains("override fun onBackPressed()"))
        assertTrue(src.contains("override fun onRepeatStep"))
        assertTrue(src.contains("override fun onShortPress"))
        // Auto-scroll keeps the focused cell clear of the softkey/OEM bar.
        assertTrue(src.contains("scrollToFocus(true)"))
        assertTrue(src.contains("scrollView.smoothScrollTo(0, destination)"))
        assertTrue(src.contains("scrollView.scrollTo(0, 0)"))
        assertTrue(src.contains("val viewport = scrollView.height - oemGuardPx"))
        assertTrue(src.contains("oemGuardPx"))
        // Page switch resets to the adjacent page with the focus cell still visible.
        assertTrue(src.contains("val pageChanged = targetPage != page"))
        assertTrue(src.contains("loadPage(targetPage)"))
        assertTrue(src.contains("pendingSelect"))
    }

    @Test fun pickerUsesFullScreenChromeSoftkeysPanelMotionAndSoftkeyCancellation() {
        val src = gridSrc
        assertTrue(src.contains("KeypadDialog(activity, keyConfig, prefs)"))
        assertTrue(src.contains("SoftkeyBarView(activity, prefs)"))
        assertTrue(src.contains("applyTheme(resolvedSurface, resolvedInk, resolvedAccent)"))
        assertTrue(src.contains("dialog.configureFullscreenWindow(resolvedSurface)"))
        assertTrue(src.contains("dialog.bindSoftkeyBar(softBar)"))
        assertTrue(src.contains("SoftkeyScene.EDITOR"))
        assertTrue(src.contains("dialog.syncSoftkeys("))
        assertTrue(src.contains("PanelMotion.applyInstant(dialog)"))
        assertTrue(src.contains("home?.showDialogKeepingBars(dialog) ?: dialog.show()"))
        assertTrue(src.contains("dialog.keyController.barrier()"))
        assertTrue(src.contains("dialog.setOnDismissListener"))
        assertTrue(src.contains("dialog.onFocusGained"))
        assertTrue(src.contains("DialogFocus.stripNativeFocus(this)"))
        assertTrue(src.contains("DialogFocus.blockDescendantFocus(this)"))
        for (key in listOf(
            "garaho_font_editor_key_prev", "garaho_font_editor_key_next",
            "garaho_font_editor_key_select", "garaho_font_editor_key_back",
            "icon_pack_search_hint",
            "icon_pack_search_empty", "icon_pack_search_clear"
        )) assertTrue("missing keypad label R.string.$key", src.contains("R.string.$key"))
        // The noisy position/page counters and the search underline chrome were removed.
        assertFalse("position counter removed", src.contains("R.string.garaho_font_editor_position"))
        assertFalse("search underline chrome removed", src.contains("searchUnderline"))
        assertFalse("page badge removed", src.contains("pageBadgeView"))
        assertFalse("header status counter removed", src.contains("statusView"))
        // Full-screen Settings-style typography and InternalBackdropPolicy surface resolution.
        assertTrue(src.contains("UiTypography.PAGE_TITLE_SP"))
        assertTrue(src.contains("UiTypography.headingFace()"))
        assertTrue(src.contains("UiTypography.CAPTION_SP"))
        assertTrue(src.contains("InternalBackdropPolicy.resolveTokens"))
    }

    @Test fun editorRoutesThePackChoiceIntoTheThumbnailGridAndKeepsTheOldApplyPath() {
        val src = iconSrc
        assertTrue(src.contains("KeypadIconGridPicker("))
        assertTrue(src.contains("packPackage = chosen.first"))
        assertTrue(src.contains("packLabel = chosen.second"))
        assertTrue(src.contains("onPick = { pack, name ->"))
        assertTrue(src.contains("editor.writeAsset { icons.set(component, requireNotNull(pack.drawable(name))) }"))
        assertTrue(src.contains("IconPack.discover(activity)"))
        assertFalse(src.contains("KeypadIconNamePicker"))
        assertFalse(src.contains("rows.moveBy(-10)"))
        assertFalse(src.contains("rows.moveBy(10)"))
        // Selecting the pack from the *settings* row still only sets visual.pack; the grid is
        // only used when choosing a concrete icon.
        assertTrue(src.contains("editor.applyVisual(\"pack\", pkg)"))
        // The picker never opens the old touch GridView/BaseAdapter.
        for (token in listOf("GridView(", "BaseAdapter", "android.widget.GridView")) {
            assertFalse("old touch token remains: $token", src.contains(token) || gridSrc.contains(token))
        }
        assertFalse("KeypadIconEditor itself stays EditText-free", src.contains("EditText("))
    }

    @Test fun newGridSourcesAreHygienicAndStayAndroidFreeInTheModel() {
        assertFalse("model must stay pure JVM", modelSrc.contains("import android."))
        assertFalse("model must stay pure JVM", modelSrc.contains("import androidx."))
        for ((label, src) in listOf("grid" to gridSrc, "model" to modelSrc)) {
            assertFalse("$label leaks raw enum .name", Regex("\\.name\\b").containsMatchIn(src))
            assertFalse("$label hard-codes CJK copy", Regex("[\\u4e00-\\u9fff]").containsMatchIn(src))
            assertFalse("$label has TODO", src.contains("TODO"))
            assertFalse("$label has FIXME", src.contains("FIXME"))
            assertFalse("$label has an empty callback", src.contains("{ }"))
        }
        assertTrue(modelSrc.contains("fun pageCount(total: Int): Int"))
        assertTrue(modelSrc.contains("fun pageOf(index: Int, total: Int): Int"))
        assertTrue(modelSrc.contains("fun pageRange(page: Int, total: Int): IntRange"))
        assertTrue(modelSrc.contains("fun move(index: Int, dx: Int, dy: Int, total: Int): Int"))
        assertTrue(modelSrc.contains("fun pageStep(index: Int, delta: Int, total: Int): Int"))
        assertTrue(modelSrc.contains("fun fallbackInitial(name: String): String"))
        assertTrue(modelSrc.contains("const val COLUMNS = 3"))
        assertTrue(modelSrc.contains("const val ROWS = 4"))
        assertTrue(modelSrc.contains("const val PAGE_SIZE = COLUMNS * ROWS"))
    }

    @Test fun everyGridStringReferenceExistsInAllFourteenLocales() {
        val refs = Regex("R\\.string\\.([A-Za-z0-9_]+)")
            .findAll(gridSrc).map { it.groupValues[1] }.toSet()
        assertTrue("expected reused icon-picker strings, got ${refs.size}", refs.size >= 8)
        val locales = listOf(
            "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
            "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
            "values-vi", "values-mn", "values-ug"
        )
        for (locale in locales) {
            val strings = stringNames(locale)
            val missing = refs - strings
            assertTrue("$locale misses grid strings: $missing", missing.isEmpty())
        }
        // The grid adds no new locale files: it reuses the existing shared string families.
        assertTrue(themeFile("src/main/res/values/garaho_font_editor.xml").isFile)
        assertTrue(themeFile("src/main/res/values/visual.xml").isFile)
    }

    // ---------------------------------------------------------------- helpers

    private fun stringNames(locale: String): Set<String> {
        val dir = themeFile("src/main/res/$locale")
        val out = linkedSetOf<String>()
        dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { f ->
            val doc = runCatching {
                javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
            }.getOrNull() ?: return@forEach
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                nodes.item(i).attributes?.getNamedItem("name")?.nodeValue?.let { out += it }
            }
        }
        return out
    }

    private companion object {
        fun themeFile(relativeToMain: String): File {
            val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
            var dir: File? = start
            while (dir != null) {
                for (candidate in listOf(
                    File(dir, relativeToMain),
                    File(dir, "app/$relativeToMain"),
                    File(dir, "Main/$relativeToMain"),
                    File(dir, "Main/app/$relativeToMain")
                )) {
                    if (candidate.exists()) return candidate
                }
                dir = dir.parentFile
            }
            error("Cannot locate $relativeToMain from $start")
        }
    }
}
