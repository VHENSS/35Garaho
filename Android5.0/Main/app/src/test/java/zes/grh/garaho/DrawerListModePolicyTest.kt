package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.GarahoKey
import java.io.File

/**
 * Pure-JVM contract for the clean App Drawer List Mode: numeric/symbol dial keys
 * (0–9, *, #) are inert, the list never draws shortcut badges or numeric-search hints,
 * and Grid Mode's positional numeric quick-launch stays intact.
 */
class DrawerListModePolicyTest {

    @Test fun listModeIgnoresEveryDigitStarAndPound() {
        val dial = listOf(
            GarahoKey.DIGIT_0, GarahoKey.DIGIT_1, GarahoKey.DIGIT_2, GarahoKey.DIGIT_3,
            GarahoKey.DIGIT_4, GarahoKey.DIGIT_5, GarahoKey.DIGIT_6, GarahoKey.DIGIT_7,
            GarahoKey.DIGIT_8, GarahoKey.DIGIT_9, GarahoKey.STAR, GarahoKey.POUND
        )
        assertEquals(12, dial.size)
        for (k in dial) assertTrue("List Mode must ignore ${k.name}", DrawerKeyPolicy.listIgnores(k))
        assertEquals("exactly the 0–9, * and # keys are ignored in List Mode",
            dial.toSet(), GarahoKey.values().filter { DrawerKeyPolicy.listIgnores(it) }.toSet())

        // Navigation, OK, softkeys, Back and Home/Hangup are not dial shortcut keys.
        for (k in listOf(
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT,
            GarahoKey.OK, GarahoKey.BACK, GarahoKey.HOME,
            GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_LEFT_BOTTOM,
            GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM
        )) assertFalse("List Mode must keep ${k.name}", DrawerKeyPolicy.listIgnores(k))
    }

    @Test fun gridModeKeepsItsPositional3x4NumericLaunch() {
        assertEquals(0, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_1, 0, 3, 4))
        assertEquals(8, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_9, 0, 3, 4))
        assertEquals(9, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.STAR, 0, 3, 4))
        assertEquals(10, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_0, 0, 3, 4))
        assertEquals(11, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.POUND, 0, 3, 4))
        // Scrolled pages keep the same 3-column positional mapping.
        assertEquals(6, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_1, 2, 3, 4))
        assertEquals(17, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.POUND, 2, 3, 4))
        // 3x3 grid only maps 1..9; * 0 # are rejected there.
        assertEquals(8, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_9, 0, 3, 3))
        for (k in listOf(GarahoKey.STAR, GarahoKey.DIGIT_0, GarahoKey.POUND)) {
            assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(k, 0, 3, 3))
        }
        // Page cap = cols * rows (bounded by the 12-key 3x4 pad).
        assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_9, 0, 4, 2))
        assertEquals(7, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_8, 0, 4, 2))
        assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_2, 0, 1, 1))
        assertEquals(0, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DIGIT_1, 0, 1, 1))
        // Non-keypad keys are not numeric shortcuts.
        assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.OK, 0, 3, 4))
        assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.DPAD_UP, 0, 3, 4))
        assertEquals(-1, DrawerKeyPolicy.gridLaunchIndex(GarahoKey.SOFT_LEFT_TOP, 0, 3, 4))
    }

    @Test fun listSearchBannerShowsOnlyForTheRetainedFullTextQuery() {
        assertTrue(DrawerChromePolicy.searchBannerVisible(listMode = true, query = "camera"))
        assertTrue(DrawerChromePolicy.searchBannerVisible(listMode = true, query = " 相机 "))
        assertFalse("digits alone never open a banner any more",
            DrawerChromePolicy.searchBannerVisible(listMode = true, query = ""))
        assertFalse(DrawerChromePolicy.searchBannerVisible(listMode = true, query = "   "))
        assertTrue("grid mode also shows search banner when query is active",
            DrawerChromePolicy.searchBannerVisible(listMode = false, query = "camera"))
        assertFalse(DrawerChromePolicy.searchBannerVisible(listMode = false, query = ""))
        assertEquals(DrawerKeyPolicy.TopRightAction.OPEN_SEARCH, DrawerKeyPolicy.topRightAction(listMode = false, query = ""))
        assertEquals(DrawerKeyPolicy.TopRightAction.OPEN_SEARCH, DrawerKeyPolicy.topRightAction(listMode = true, query = ""))
        assertEquals(DrawerKeyPolicy.TopRightAction.CLEAR_SEARCH, DrawerKeyPolicy.topRightAction(listMode = false, query = "cam"))
        assertEquals(DrawerKeyPolicy.TopRightAction.CLEAR_SEARCH, DrawerKeyPolicy.topRightAction(listMode = true, query = "cam"))
    }

    @Test fun listModeHasNoShortcutBadgesHintsOrNumericSearch() {
        val src = drawerSource()
        val listStart = src.indexOf("private fun drawList(c: Canvas)")
        val gridStart = src.indexOf("private fun drawGrid(c: Canvas)")
        assertTrue("drawList must exist before drawGrid", listStart > 0 && gridStart > listStart)
        val listBody = src.substring(listStart, gridStart)
        val gridBody = src.substring(gridStart)

        // List body: clean icon + label only — no badge draw, no badge space, no group label.
        assertFalse("list mode must not call drawShortcutBadge", listBody.contains("drawShortcutBadge"))
        assertFalse("list mode must not reserve badge geometry", listBody.contains("badgeRect"))
        assertFalse("list mode must not mention any badge", listBody.contains("badge", ignoreCase = true))
        assertFalse("list mode must not mention any hint", listBody.contains("hint", ignoreCase = true))
        assertFalse("list mode must not read the grid badge toggle", listBody.contains("showShortcutIndicators"))
        assertFalse("list mode must not draw numeric group labels", listBody.contains("e.group"))
        assertFalse("list mode must not call the grid positional mapper", listBody.contains("grid3x4Index"))

        // Grid body keeps its numeric/badge shortcuts untouched.
        assertTrue("grid badge draw must stay", gridBody.contains("drawShortcutBadge(c, badge, badgeRect, focused)"))
        assertTrue("grid badge stays gated by the shortcut toggle", gridBody.contains("if (showShortcutIndicators)"))
        assertTrue("grid keeps FocusNavigator badge labels",
            gridBody.contains("FocusNavigator.badgeLabelForCell("))

        // The numeric-search plumbing is gone from the whole drawer.
        assertFalse("no fast-search digits state", src.contains("searchDigits"))
        assertFalse("no search language state", src.contains("searchLang"))
        assertFalse("no T9/Pinyin/Kana matcher call", src.contains("numericMatchScore"))
        assertFalse("no search language cycling", src.contains("cycleSearchLang"))
        assertFalse("no 'Quick' fast-search banner text", src.contains("速搜"))
        assertFalse("no numeric-search softkey scene", src.contains("DRAWER_SEARCH"))
        assertFalse("no digit value consumption", src.contains("digitValue"))
        assertFalse("no direct isDigit shortcut handling", src.contains("key.isDigit"))
        assertFalse("no list badge inset helper call", src.contains("DrawerChromePolicy.listIconLeft"))
        assertFalse("list icon starts at the clean inset without badge math",
            src.contains("val rowLeft = cellRect.left"))

        // Only the retained full-text query drives the list search banner.
        assertTrue(src.contains("DrawerChromePolicy.searchBannerVisible(listMode, fullTextQuery)"))
        assertFalse(src.contains("searchBannerVisible(listMode, searchDigits"))
        // List softkeys always use the clean list scene (never the * / # hint scene).
        assertTrue(src.contains("val scene = if (listMode) SoftkeyScene.DRAWER_LIST else SoftkeyScene.DRAWER_GRID"))
    }

    @Test fun listModeKeyHandlingGuardsDigitsBeforeAnyGridLaunch() {
        val src = drawerSource()
        val shortStart = src.indexOf("fun handleShortPress(key: GarahoKey): Boolean")
        val longStart = src.indexOf("fun handleLongPress(key: GarahoKey): Boolean")
        assertTrue("handleShortPress must exist before handleLongPress", shortStart > 0 && longStart > shortStart)
        val shortBody = src.substring(shortStart, longStart)
        val longBody = src.substring(longStart, src.indexOf("private fun openFullTextSearchDialog", longStart))
        assertFalse("dead Grid Mode index menu must be removed", src.contains("openIndexJumpMenu"))
        assertTrue("Grid & List TOP_RIGHT unified through DrawerKeyPolicy.topRightAction",
            shortBody.contains("DrawerKeyPolicy.topRightAction(listMode, fullTextQuery)"))

        val ignoreCall = shortBody.indexOf("DrawerKeyPolicy.listIgnores(key)")
        val gridCall = shortBody.indexOf("DrawerKeyPolicy.gridLaunchIndex(")
        assertTrue("list ignore policy is wired into handleShortPress", ignoreCall > 0)
        assertTrue("grid numeric launch policy is wired into handleShortPress", gridCall > ignoreCall)
        assertTrue("ignored list keys are consumed before any action",
            shortBody.contains("if (DrawerKeyPolicy.listIgnores(key)) return true"))
        assertTrue("long-press path ignores numeric/symbol keys in list mode",
            longBody.contains("listMode && DrawerKeyPolicy.listIgnores(key)"))

        val listBranch = shortBody.substring(ignoreCall, gridCall)
        assertFalse("list branch must not append search digits", listBranch.contains("searchDigits"))
        assertFalse("list branch must not launch anything", listBranch.contains("onOpenApp("))
        assertFalse("list branch must not open any dialog", listBranch.contains("Dialog"))
        assertFalse("list branch must not cycle search language", listBranch.contains("cycleSearchLang"))
        assertFalse("list branch must not toggle list mode", listBranch.contains("toggleListMode"))
    }

    private fun drawerSource(): String =
        File(appRoot(), "src/main/java/zes/grh/garaho/GarahoDrawerView.kt").readText()

    private fun appRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res").isDirectory) return dir
            if (File(dir, "app/src/main/res").isDirectory) return File(dir, "app")
            dir = dir.parentFile
        }
        error("Cannot locate Main/app from ${System.getProperty("user.dir")}")
    }
}
