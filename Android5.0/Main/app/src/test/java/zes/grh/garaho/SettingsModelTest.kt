package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusRevealPlacement
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.grid.LargeGridNumericMode
import zes.grh.core.grid.MovePlacementMode
import zes.grh.core.keypad.KeyAction
import zes.grh.core.keypad.OemProfile
import zes.grh.core.keypad.SoftkeyDisplayStyle
import zes.grh.core.keypad.SoftkeyMode

/**
 * Pure-JVM regression tests for the 12-key / 12-category Settings tree:
 * key order, unique ids, legacy preservation, F1-F3 removal, header skipping,
 * 0..lastIndex traversal, digit direct-select, page stack metadata and the
 * preference readers/writers with their clamps/mirrors.
 */
class SettingsModelTest {

    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? =
            (map[k] as? Set<String>)?.toMutableSet() ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    private val dataRowIds: Set<String>
        get() = (SettingsModel.allDataNodes().filter { it.kind == SettingsModel.Kind.ROW }).map { it.id }.toSet()

    private val allStaticPageRowIds: Set<String>
        get() = SettingsModel.ALL_PAGES.flatMap { it.nodes }.filter { it.kind == SettingsModel.Kind.ROW }.map { it.id }.toSet()

    // -----------------------------------------------------------------------------
    // 12-key top level
    // -----------------------------------------------------------------------------

    @Test fun eightRootKeysAreInRequiredOrder() {
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8"), SettingsModel.ROOT_KEYS)
        assertEquals(
            listOf(
                "appearance", "motion", "layout", "drawer", "widgets",
                "notifications_controls", "keys", "system_backup"
            ),
            SettingsModel.ROOTS.map { it.pageId }
        )
        assertEquals(8, SettingsModel.ROOTS.size)
        assertEquals(8, SettingsModel.CATEGORY_COUNT)
        val rootRowIds = SettingsModel.ROOTS.map { it.rootRowId }
        assertEquals(rootRowIds.size, rootRowIds.toSet().size)
        assertEquals(rootRowIds, SettingsModel.ROOT_PAGE.nodes.map { it.id })
        assertTrue(SettingsModel.ROOT_PAGE.nodes.all { it.kind == SettingsModel.Kind.ROW })
        for (entry in SettingsModel.ROOTS) {
            val page = SettingsModel.page(entry.pageId)
            assertNotNull("missing page ${entry.pageId}", page)
            assertEquals(entry.titleRes, page!!.titleRes)
            assertTrue("page ${entry.pageId} must not be the legacy root id", !entry.pageId.startsWith("cat_"))
        }
        for (i in SettingsModel.ROOTS.indices) {
            assertEquals(SettingsModel.ROOTS[i].key, SettingsModel.rootKeyForRowId(SettingsModel.ROOTS[i].rootRowId))
            assertEquals(SettingsModel.ROOTS[i], SettingsModel.rootEntryForRowId(SettingsModel.ROOTS[i].rootRowId))
        }
    }

    @Test fun rootDigitsMapToTheEightCategories() {
        assertEquals(
            listOf(0, 1, 2, 3, 4, 5, 6, 7),
            listOf('1', '2', '3', '4', '5', '6', '7', '8').map { SettingsModel.rootIndexForKey(it) }
        )
        assertEquals("appearance", SettingsModel.rootPageForKey('1'))
        assertEquals("motion", SettingsModel.rootPageForKey('2'))
        assertEquals("layout", SettingsModel.rootPageForKey('3'))
        assertEquals("drawer", SettingsModel.rootPageForKey('4'))
        assertEquals("widgets", SettingsModel.rootPageForKey('5'))
        assertEquals("notifications_controls", SettingsModel.rootPageForKey('6'))
        assertEquals("keys", SettingsModel.rootPageForKey('7'))
        assertEquals("system_backup", SettingsModel.rootPageForKey('8'))
        // 9, 0, `*`, `#` are not top-level categories in the 8-entry Settings root.
        assertNull(SettingsModel.rootPageForKey('9'))
        assertNull(SettingsModel.rootPageForKey('0'))
        assertNull(SettingsModel.rootPageForKey('*'))
        assertNull(SettingsModel.rootPageForKey('#'))
        assertNull(SettingsModel.rootPageForKey('a'))
        assertEquals(-1, SettingsModel.rootIndexForKey('a'))
        assertEquals(-1, SettingsModel.rootIndexForKey("12"))
        assertEquals(-1, SettingsModel.rootIndexForKey(""))
        assertEquals("system_backup", SettingsModel.starJumpPage())
        assertEquals("favorites", SettingsModel.poundJumpPage())
        // Category index for breadcrumb pagination (0..7), sub-pages inherit their parent.
        for (i in SettingsModel.ROOTS.indices) assertEquals(i, SettingsModel.categoryIndexOfPage(SettingsModel.ROOTS[i].pageId))
        // The legacy * / # two-layer pages are hidden (not registered as navigable pages).
        assertEquals(-1, SettingsModel.categoryIndexOfPage("twolayer_g1"))
        assertEquals(-1, SettingsModel.categoryIndexOfPage("twolayer_g2"))
        assertEquals(0, SettingsModel.categoryIndexOfPage("icons_fonts"))
        assertEquals(-1, SettingsModel.categoryIndexOfPage("no_such_page"))
    }

    // -----------------------------------------------------------------------------
    // Ids: unique, legacy preserved, F1-F3 removed, new required rows present
    // -----------------------------------------------------------------------------

    @Test fun allStaticPageNodeIdsAreUnique() {
        val allNodeIds = SettingsModel.ALL_PAGES.flatMap { it.nodes }.map { it.id }
        assertEquals("duplicate node ids: " + allNodeIds.groupBy { it }.filter { it.value.size > 1 }.keys,
            allNodeIds.size, allNodeIds.toSet().size)
        assertTrue(allNodeIds.isNotEmpty())
        // The 109-row baseline itself is complete and unique.
        assertEquals(109, SettingsModel.LEGACY_IDS.size)
        assertEquals(109, SettingsModel.LEGACY_IDS.toSet().size)
    }

    @Test fun everyLegacyLeafRowIsPreservedAndReachable() {
        assertEquals(92, SettingsModel.LEGACY_LEAF_IDS.size)
        assertEquals(92, SettingsModel.LEGACY_LEAF_IDS.toSet().size)
        val ids = allStaticPageRowIds
        for (id in SettingsModel.LEGACY_LEAF_IDS) assertTrue("legacy row lost: $id", id in ids)
        // The legacy leaf set is exactly the 109 baseline minus old root rows and removed rows.
        assertEquals(
            SettingsModel.LEGACY_IDS.filter { it !in SettingsModel.LEGACY_ROOT_IDS && it !in SettingsModel.REMOVED_IDS }.toSet(),
            SettingsModel.LEGACY_LEAF_IDS.toSet()
        )
    }

    @Test fun onlyAuthorisedF1F3RowsAreRemoved() {
        assertEquals(
            setOf("key_learn_f1", "key_f1_act", "key_f2_act", "key_f3_act", "key_f_strip"),
            SettingsModel.REMOVED_IDS
        )
        val ids = allStaticPageRowIds
        for (id in SettingsModel.REMOVED_IDS) assertFalse("removed row still present: $id", id in ids)
        // The five re-homed key-learning rows survive (guided + 4 soft keys + Clear is new).
        for (id in listOf("key_learn_guided", "key_learn_lt", "key_learn_rt", "key_learn_l", "key_learn_r", "key_learn_clear", "key_tester"))
            assertTrue(id, id in ids)
        // No other legacy id was removed.
        val legacyPresent = SettingsModel.LEGACY_IDS.count { it in ids || it in SettingsModel.LEGACY_ROOT_IDS || it in SettingsModel.REMOVED_IDS }
        assertEquals(109, legacyPresent)
    }

    @Test fun oldRootRowsAreMappedToTwelveCategoriesAndNotDuplicated() {
        assertEquals(12, SettingsModel.LEGACY_ROOT_IDS.size)
        assertEquals(SettingsModel.LEGACY_ROOT_IDS, SettingsModel.LEGACY_ROOT_MAPPING.keys)
        val ids = SettingsModel.ALL_PAGES.flatMap { it.nodes }.map { it.id }.toSet()
        for ((oldRoot, targetPage) in SettingsModel.LEGACY_ROOT_MAPPING) {
            assertFalse("old root id must be gone: $oldRoot", oldRoot in ids)
            val target = SettingsModel.page(targetPage)
            assertNotNull("mapped page missing: $targetPage", target)
            assertTrue("mapped page must be a real category or Favorites: $targetPage",
                targetPage == SettingsModel.FAVORITES_PAGE_ID || SettingsModel.ROOTS.any { it.pageId == targetPage })
        }
        val targets = SettingsModel.LEGACY_ROOT_MAPPING.values.toSet()
        // 10-root layout: 8 mapped categories are roots; fonts and favorites are non-root shortcuts.
        assertEquals(SettingsModel.ROOTS.map { it.pageId }.toSet() - setOf("wallpaper_corners", "drawer_backdrop") + "favorites", targets)
        assertEquals("appearance", SettingsModel.LEGACY_ROOT_MAPPING["cat_theme"])
        assertEquals("system_backup", SettingsModel.LEGACY_ROOT_MAPPING["cat_sys"])
        assertEquals("widgets", SettingsModel.LEGACY_ROOT_MAPPING["cat_widgets"])
        assertEquals("notifications_controls", SettingsModel.LEGACY_ROOT_MAPPING["cat_lock"])
        assertTrue(SettingsModel.page("icons_fonts")!!.parent == "appearance")
        for (root in SettingsModel.LEGACY_ROOT_IDS) assertTrue(root in SettingsModel.LEGACY_ROOT_MAPPING)
    }

    @Test fun allRequiredNewRowsExist() {
        val ids = dataRowIds
        for (id in SettingsModel.REQUIRED_NEW_IDS) assertTrue("required new row missing: $id", id in ids)
        assertEquals(SettingsModel.REQUIRED_NEW_IDS.size, SettingsModel.REQUIRED_NEW_IDS.toSet().size)
        // The hidden * / # two-layer rows must not be present anywhere in the Settings tree.
        assertFalse("key_two_layer_g1" in ids)
        assertFalse("key_two_layer_g2" in ids)
        assertFalse("key_two_layer_timeout" in ids)
        assertEquals(0, (0..9).count { "key_g1_$it" in ids } + (0..9).count { "key_g2_$it" in ids })
        assertFalse("sec_keys_twolayer" in ids)
    }

    @Test fun legacyTwoLayerPagesAreHiddenAndNotRegistered() {
        assertNull("twolayer_g1 must be hidden", SettingsModel.page("twolayer_g1"))
        assertNull("twolayer_g2 must be hidden", SettingsModel.page("twolayer_g2"))
        val keysPageIds = SettingsModel.page("keys")!!.nodes.map { it.id }
        assertFalse("key_two_layer_g1" in keysPageIds)
        assertFalse("key_two_layer_g2" in keysPageIds)
        assertFalse("key_two_layer_timeout" in keysPageIds)
        assertFalse("twolayer_g1" in SettingsModel.dataPages.map { it.id })
        assertFalse("twolayer_g2" in SettingsModel.dataPages.map { it.id })
    }

    // -----------------------------------------------------------------------------
    // Header skipping / traversal
    // -----------------------------------------------------------------------------

    @Test fun sectionHeadersAreNeverFocusableAndEveryPageHasRows() {
        for (page in SettingsModel.dataPages) {
            val kinds = SettingsModel.kindsOf(page.nodes)
            val rows = SettingsModel.focusableIndices(kinds)
            assertTrue("${page.id} has no rows", rows.isNotEmpty())
            assertTrue("${page.id} header is focusable", rows.all { kinds[it] == SettingsModel.Kind.ROW })
            assertEquals(rows.size, SettingsModel.focusableCount(kinds))
            assertEquals(rows.first(), SettingsModel.firstFocusable(kinds))
            assertEquals(rows.last(), SettingsModel.lastFocusable(kinds))
            // Category pages have section headers; the flat two-layer slot lists do not need any.
            val headers = page.nodes.filter { it.kind == SettingsModel.Kind.HEADER }
            if (!page.id.startsWith("twolayer_")) {
                assertTrue("${page.id} should have section headers", headers.isNotEmpty())
            }
            assertTrue(headers.all { !it.titleRes.isNullOrBlank() })
            assertEquals("${page.id} title", page.titleRes.isNotBlank(), true)
        }
    }

    @Test fun focusTraversalWrapsOverZeroToLastIndexSkippingHeaders() {
        for (page in SettingsModel.dataPages) {
            val kinds = SettingsModel.kindsOf(page.nodes)
            val rows = SettingsModel.focusableIndices(kinds)
            val first = SettingsModel.firstFocusable(kinds)
            val last = SettingsModel.lastFocusable(kinds)
            // Full downward cycle visits every row exactly once in order, never a header.
            var cur = first
            val visited = mutableListOf(cur)
            repeat(rows.size - 1) {
                cur = SettingsModel.moveFocus(kinds, cur, 1)
                visited.add(cur)
            }
            assertEquals("${page.id} downward traversal", rows, visited)
            assertTrue("${page.id} landed on a header", visited.all { kinds[it] == SettingsModel.Kind.ROW })
            // Wraps last -> first and first -> last.
            assertEquals("${page.id} wrap down", first, SettingsModel.moveFocus(kinds, last, 1))
            assertEquals("${page.id} wrap up", last, SettingsModel.moveFocus(kinds, first, -1))
            // Upward cycle also visits every row once.
            cur = first
            val up = mutableListOf(cur)
            repeat(rows.size - 1) { cur = SettingsModel.moveFocus(kinds, cur, -1); up.add(cur) }
            assertEquals("${page.id} upward traversal", listOf(rows.first()) + rows.drop(1).reversed(), up)
            // A caller handing in a header (should not happen) recovers to a real row.
            val headerIndex = kinds.indexOf(SettingsModel.Kind.HEADER)
            assertTrue(SettingsModel.moveFocus(kinds, headerIndex, 1) in rows)
            assertTrue(SettingsModel.moveFocus(kinds, headerIndex, -1) in rows)
        }
        // Empty page is safe.
        assertEquals(-1, SettingsModel.moveFocus(emptyList(), 0, 1))
        assertEquals(-1, SettingsModel.firstFocusable(emptyList()))
    }

    @Test fun aPageWithNoRowsNeverMovesFocus() {
        val onlyHeaders = listOf(SettingsModel.Kind.HEADER, SettingsModel.Kind.HEADER)
        assertEquals(-1, SettingsModel.moveFocus(onlyHeaders, 0, 1))
        assertEquals(-1, SettingsModel.firstFocusable(onlyHeaders))
        assertEquals(-1, SettingsModel.digitSelect(onlyHeaders, 0, 1))
        assertEquals(-1, SettingsModel.focusablePosition(onlyHeaders, 0))
        assertEquals("", SettingsModel.rowDigitBadge(onlyHeaders, 0))
    }

    @Test fun sectionHeaderIndexFindsTheNearestHeaderAboveEachRow() {
        for (page in SettingsModel.dataPages) {
            val kinds = SettingsModel.kindsOf(page.nodes)
            val rows = SettingsModel.focusableIndices(kinds)
            for (row in rows) {
                val h = SettingsModel.sectionHeaderIndex(kinds, row)
                val firstHeader = kinds.indexOf(SettingsModel.Kind.HEADER)
                if (firstHeader < 0 || row < firstHeader) {
                    // Rows above the first header (e.g. appearance's one-tap Standard Mode row) have none.
                    assertEquals(-1, h)
                    continue
                }
                assertTrue("${page.id} row $row has no header", h >= 0)
                assertTrue(h < row)
                assertEquals(SettingsModel.Kind.HEADER, kinds[h])
                // No closer header in between.
                for (i in h + 1 until row) assertEquals(SettingsModel.Kind.ROW, kinds[i])
            }
            assertEquals(-1, SettingsModel.sectionHeaderIndex(kinds, 0))
        }
        // appearance now leads with its material section header (Standard preset row was removed).
        val appearance = SettingsModel.kindsOf(SettingsModel.page("appearance")!!.nodes)
        assertEquals(SettingsModel.Kind.HEADER, appearance[0])
        assertEquals(SettingsModel.Kind.ROW, appearance[1])
        assertEquals(-1, SettingsModel.sectionHeaderIndex(appearance, 0))
        assertEquals(0, SettingsModel.sectionHeaderIndex(appearance, 1))
    }

    @Test fun digitSelectUsesBlocksOfNineAndSkipsHeaders() {
        val page = SettingsModel.page("layout")!!
        val kinds = SettingsModel.kindsOf(page.nodes)
        val rows = SettingsModel.focusableIndices(kinds)
        assertTrue("layout needs >= 18 rows for block test", rows.size >= 18)

        // From the first row (block 0) digit 1..9 map to the first nine focusable rows.
        for (digit in 1..9) {
            val target = SettingsModel.digitSelect(kinds, rows[0], digit)
            assertEquals(rows[digit - 1], target)
            assertEquals(SettingsModel.Kind.ROW, kinds[target])
        }
        // From a later block (pos 9 = block 1) numbering restarts: digit 1 -> row 9, digit 9 -> row 17.
        assertEquals(rows[9], SettingsModel.digitSelect(kinds, rows[9], 1))
        assertEquals(rows[17], SettingsModel.digitSelect(kinds, rows[9], 9))
        assertEquals(rows[13], SettingsModel.digitSelect(kinds, rows[11], 5))
        // Last partial block: pos 18 -> block 2, only 3 rows remain (18,19,20): digits 1..3 valid, 4+ invalid.
        val lastBlock = rows.size - (rows.size % 9)
        if (rows.size > lastBlock) {
            assertEquals(rows[lastBlock], SettingsModel.digitSelect(kinds, rows[lastBlock], 1))
            val overflowing = SettingsModel.digitSelect(kinds, rows[lastBlock], 9)
            if (lastBlock + 8 >= rows.size) assertEquals(-1, overflowing)
            assertTrue(overflowing == -1 || overflowing in rows)
        }
        // Never maps out of bounds / never a header for any digit 0..12 anywhere on the page.
        for (from in rows) {
            for (digit in 0..12) {
                val t = SettingsModel.digitSelect(kinds, from, digit)
                if (digit !in 1..9) assertEquals(-1, t)
                if (t != -1) assertTrue("digit $digit from $from mapped to header", kinds[t] == SettingsModel.Kind.ROW)
            }
        }
        // A header index behaves like the first block (defensive recovery, no crash).
        assertEquals(rows[0], SettingsModel.digitSelect(kinds, 0, 1))
        // Out-of-range gives -1 so the screen consumes the key without moving focus.
        assertEquals(-1, SettingsModel.digitSelect(kinds, rows.last(), 9))
    }

    @Test fun digitBadgesMatchDigitSelectTargets() {
        for (page in SettingsModel.dataPages) {
            val kinds = SettingsModel.kindsOf(page.nodes)
            for (node in SettingsModel.focusableIndices(kinds)) {
                val badge = SettingsModel.rowDigitBadge(kinds, node).toInt()
                assertEquals(badge, (SettingsModel.focusablePosition(kinds, node) % 9) + 1)
                assertEquals(node, SettingsModel.digitSelect(kinds, node, badge))
                assertEquals(node, SettingsModel.nodeAtFocusablePos(kinds, SettingsModel.focusablePosition(kinds, node)))
            }
        }
        assertEquals(-1, SettingsModel.nodeAtFocusablePos(SettingsModel.kindsOf(SettingsModel.page("layout")!!.nodes), 9999))
    }

    @Test fun favoritesPageIsDynamicWithEmptyFallback() {
        assertTrue(SettingsModel.FAVORITES_PAGE.dynamicFavorites)
        assertEquals(listOf(SettingsModel.FAV_EMPTY_ID), SettingsModel.FAVORITES_PAGE.nodes.map { it.id })
        assertFalse(SettingsModel.dataPages.any { it.id == SettingsModel.FAVORITES_PAGE_ID })
        assertTrue(SettingsModel.leafPages.none { it.id == SettingsModel.FAVORITES_PAGE_ID })
        val ids = SettingsModel.allPinnableNodes().map { it.id }
        assertTrue("fav_empty must not be pinnable content", SettingsModel.FAV_EMPTY_ID !in ids)
        assertEquals(ids.size, ids.toSet().size)
        // All data rows except the root rows are candidates for the favorites mirror.
        assertTrue(SettingsModel.allPinnableNodes().isNotEmpty())
    }

    @Test fun allPagesLookupIncludesRootDataAndFavorites() {
        assertEquals(1 + SettingsModel.dataPages.size + 1, SettingsModel.ALL_PAGES.size)
        assertEquals(SettingsModel.ROOT_PAGE_ID, SettingsModel.ALL_PAGES.first().id)
        assertEquals(SettingsModel.FAVORITES_PAGE_ID, SettingsModel.ALL_PAGES.last().id)
        assertNull(SettingsModel.page("does_not_exist"))
        for (p in SettingsModel.ALL_PAGES) assertNotNull(SettingsModel.page(p.id))
    }

    // -----------------------------------------------------------------------------
    // Enum / KeyAction label keys
    // -----------------------------------------------------------------------------

    @Test fun enumLabelKeyListsCoverEveryEnumValue() {
        assertEquals(FocusVisualStyle.values().size, SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS.size)
        assertEquals(FocusMoveAnim.values().size, SettingsModel.FOCUS_MOVE_ANIM_LABEL_KEYS.size)
        assertEquals(FocusRevealPlacement.values().size, SettingsModel.FOCUS_REVEAL_PLACEMENT_LABEL_KEYS.size)
        assertEquals(LargeGridNumericMode.values().size, SettingsModel.LARGE_GRID_NUMERIC_MODE_LABEL_KEYS.size)
        assertEquals(MovePlacementMode.values().size, SettingsModel.MOVE_PLACEMENT_MODE_LABEL_KEYS.size)
        assertEquals(OemProfile.values().size, SettingsModel.OEM_PROFILE_LABEL_KEYS.size)
        assertEquals(SoftkeyMode.values().size, SettingsModel.SOFTKEY_MODE_LABEL_KEYS.size)
        assertEquals(SoftkeyDisplayStyle.values().size, SettingsModel.SOFTKEY_DISPLAY_STYLE_LABEL_KEYS.size)
        assertEquals(4, SettingsModel.THEME_LABEL_KEYS.size)
        assertEquals(4, SettingsModel.DARK_MODE_LABEL_KEYS.size)
        assertEquals(4, SettingsModel.SHORTCUT_BADGE_STYLE_LABEL_KEYS.size)
        assertEquals(3, SettingsModel.WALL_SOURCE_LABEL_KEYS.size)
        val all = SettingsModel.ALL_LABEL_KEYS
        assertEquals("label keys must be unique", all.size, all.toSet().size)
        assertTrue(all.all { it.startsWith("settings_v2_") })
        val pairs = listOf(
            SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS to FocusVisualStyle.values().map { it.name },
            SettingsModel.FOCUS_MOVE_ANIM_LABEL_KEYS to FocusMoveAnim.values().map { it.name },
            SettingsModel.FOCUS_REVEAL_PLACEMENT_LABEL_KEYS to FocusRevealPlacement.values().map { it.name },
            SettingsModel.LARGE_GRID_NUMERIC_MODE_LABEL_KEYS to LargeGridNumericMode.values().map { it.name },
            SettingsModel.MOVE_PLACEMENT_MODE_LABEL_KEYS to MovePlacementMode.values().map { it.name },
            SettingsModel.OEM_PROFILE_LABEL_KEYS to OemProfile.values().map { it.name },
            SettingsModel.SOFTKEY_MODE_LABEL_KEYS to SoftkeyMode.values().map { it.name },
            SettingsModel.SOFTKEY_DISPLAY_STYLE_LABEL_KEYS to SoftkeyDisplayStyle.values().map { it.name }
        )
        for ((keys, raws) in pairs) {
            assertEquals(raws.size, keys.size)
            // No label key equals a raw enum name (would leak the identifier).
            for (raw in raws) assertFalse("raw enum name used as resource key: $raw", keys.any { it == raw })
        }
        for (i in SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS.indices)
            assertEquals(SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS[i], SettingsModel.enumLabelKey(SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS, i))
        assertEquals(SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS.last(), SettingsModel.enumLabelKey(SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS, 999))
    }

    @Test fun keyActionLabelsCoverEveryBuiltInAction() {
        assertEquals(14, KeyAction.builtInChoices.size)
        assertEquals(KeyAction.builtInChoices.toSet(), SettingsModel.KEY_ACTION_LABEL_KEYS.keys)
        assertEquals(KeyAction.builtInChoices.size, SettingsModel.KEY_ACTION_LABEL_KEYS.values.toSet().size)
        for (action in KeyAction.builtInChoices) assertEquals(SettingsModel.KEY_ACTION_LABEL_KEYS[action], SettingsModel.keyActionLabelKey(action))
        assertEquals(SettingsModel.KEY_ACTION_APP_KEY, SettingsModel.keyActionLabelKey(KeyAction.appAction("com.example/.Main")))
        assertEquals(SettingsModel.KEY_ACTION_CUSTOM_KEY, SettingsModel.keyActionLabelKey("something-unknown"))
        assertEquals("app:com.example/.Main", KeyAction.appAction("com.example/.Main"))
    }

    // -----------------------------------------------------------------------------
    // Preference readers / writers + boundaries
    // -----------------------------------------------------------------------------

    @Test fun themeDarkAccentAndWallReadersClampAndCycle() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.theme(p))
        assertEquals(3, SettingsModel.darkMode(p))
        assertEquals(1, SettingsModel.appDarkMode(p))
        assertEquals(SettingsModel.DEFAULT_ACCENT, SettingsModel.accent(p))
        assertEquals(0, SettingsModel.wallSource(p)) // Flat original solid default (Modern opts into wallpaper)
        assertEquals(0, SettingsModel.wallDim(p))

        // Four first-class themes: Flat(0) -> Neumorphism(1) -> Glass(2) -> Modern(4) -> Flat.
        assertEquals(4, SettingsModel.THEME_MAX)
        assertEquals(0, SettingsModel.setTheme(p, 99))
        assertEquals(0, SettingsModel.theme(p))
        assertEquals(0, SettingsModel.setTheme(p, -3))
        assertEquals(0, SettingsModel.setTheme(p, 3))
        p.edit().putInt(SettingsModel.KEY_THEME, 4).apply()
        assertEquals("new Modern theme 4 must read as Modern", 4, SettingsModel.theme(p))
        p.edit().putInt(SettingsModel.KEY_THEME, 3).apply()
        assertEquals("removed Dynamic theme 3 must read as Flat", 0, SettingsModel.theme(p))
        assertEquals(1, SettingsModel.nextTheme(p, 1))
        assertEquals(2, SettingsModel.nextTheme(p, 1))
        assertEquals(4, SettingsModel.nextTheme(p, 1))
        assertEquals(0, SettingsModel.nextTheme(p, 1))
        assertEquals(4, SettingsModel.nextTheme(p, -1))
        // nextTheme can never produce the removed Dynamic 3 again.
        for (i in 0 until 12) assertTrue(SettingsModel.nextTheme(p, 1) in listOf(0, 1, 2, 4))
        // Theme label table exposes 4 choices only (no Dynamic).
        assertEquals(4, SettingsModel.THEME_LABEL_KEYS.size)
        assertFalse("settings_v2_theme_dynamic" in SettingsModel.THEME_LABEL_KEYS)
        assertTrue(SettingsModel.THEME_LABEL_KEYS.all { it != "settings_v2_theme_dynamic" })

        assertEquals(3, SettingsModel.setDarkMode(p, 5))
        assertEquals(3, SettingsModel.darkMode(p))
        assertEquals(0, SettingsModel.setDarkMode(p, -1))
        assertEquals(1, SettingsModel.nextDarkMode(p, 1))
        assertEquals(2, SettingsModel.nextDarkMode(p, 1))
        assertEquals(3, SettingsModel.nextDarkMode(p, 1))
        assertEquals(0, SettingsModel.nextDarkMode(p, 1))

        // MD2 App-UI dual-polarity presets: 8 Light/Dark pairs, Cobalt Blue first
        // (Light #1A73E8 / Dark #8AB4F8), stored in ui.accent / ui.accentDark.
        assertEquals("palette mirrors UiAccent light members",
            zes.grh.core.theme.UiAccent.lightColors.toList(), SettingsModel.ACCENT_PALETTE.toList())
        assertEquals(8, SettingsModel.ACCENT_PALETTE.size)
        assertEquals(
            listOf(0xFF1A73E8, 0xFF2D3136, 0xFF007B83, 0xFF1E8E3E, 0xFF3F51B5, 0xFF9C3D86, 0xFFB05A3B, 0xFF7B46B8)
                .map { it.toInt() },
            SettingsModel.ACCENT_PALETTE.toList()
        )
        assertEquals(
            listOf(0xFF8AB4F8, 0xFFD2D6DC, 0xFF78D9EC, 0xFF81C995, 0xFF9FA8DA, 0xFFE1A1D1, 0xFFE6A98F, 0xFFC5A3ED)
                .map { it.toInt() },
            SettingsModel.ACCENT_DARK_PALETTE.toList()
        )
        assertEquals(8, SettingsModel.ACCENT_NAME_KEYS.size)
        assertEquals(zes.grh.core.theme.UiAccent.DEFAULT_LIGHT, SettingsModel.DEFAULT_ACCENT)
        assertEquals(0xFF1A73E8.toInt(), SettingsModel.DEFAULT_ACCENT)
        assertEquals(0xFF8AB4F8.toInt(), SettingsModel.DEFAULT_ACCENT_DARK)
        assertEquals(0, SettingsModel.accentPaletteIndex(SettingsModel.DEFAULT_ACCENT))
        assertEquals(-1, SettingsModel.accentPaletteIndex(0xFF010203.toInt()))
        assertEquals(0, SettingsModel.accentPresetIndex(p))
        assertEquals("accent_preset_cobalt", SettingsModel.accentNameKey(p))
        assertEquals(0xFF8AB4F8.toInt(), SettingsModel.accentDark(p))
        assertEquals(0xFF1A73E8.toInt(), SettingsModel.accentFor(p, dark = false))
        assertEquals(0xFF8AB4F8.toInt(), SettingsModel.accentFor(p, dark = true))
        val first = SettingsModel.nextAccent(p, 1)
        assertEquals(SettingsModel.ACCENT_PALETTE[1], first)
        assertEquals(SettingsModel.ACCENT_DARK_PALETTE[1], SettingsModel.accentDark(p))
        assertEquals("accent_preset_graphite", SettingsModel.accentNameKey(p))
        val wrapped = SettingsModel.nextAccent(p, 1)
        assertEquals(SettingsModel.ACCENT_PALETTE[2], wrapped)
        assertEquals(SettingsModel.ACCENT_PALETTE[5], SettingsModel.nextAccent(p, 3))
        assertEquals("#1A73E8", SettingsModel.accentHex(SettingsModel.DEFAULT_ACCENT))
        assertEquals(0xFF123456.toInt(), SettingsModel.setAccent(p, 0x123456))
        assertEquals(0xFF123456.toInt(), SettingsModel.accent(p))
        assertEquals(-1, SettingsModel.accentPresetIndex(p))
        assertEquals("settings_v2_custom", SettingsModel.accentNameKey(p))
        assertTrue(SettingsModel.accentDark(p) != 0xFF123456.toInt())
        assertTrue(SettingsModel.accentDark(p) != 0)
        // Legacy custom colours still round-trip; the paired dark value persists alongside.
        assertEquals(0xFF123456.toInt(), p.getInt(SettingsModel.KEY_ACCENT, 0))
        assertEquals(SettingsModel.accentDark(p), p.getInt(SettingsModel.KEY_ACCENT_DARK, 0))
        // The Home/Drawer tile accent (visual.accent) is a separate legacy key: editing the
        // App-UI palette never writes it and the UI defaults never inherit Cobalt.
        assertFalse("App-UI accent must not touch visual.accent", p.contains(SettingsModel.KEY_VISUAL_ACCENT))
        assertEquals(0xFF5482B8.toInt(), SettingsModel.DEFAULT_VISUAL_ACCENT)
        assertEquals(0xFF5482B8.toInt(), SettingsModel.visualAccent(p))
        p.edit().putInt(SettingsModel.KEY_VISUAL_ACCENT, 0xFF234567.toInt()).apply()
        assertEquals(0xFF234567.toInt(), SettingsModel.visualAccent(p))
        assertEquals("UI accent stays independent from visual.accent",
            0xFF123456.toInt(), SettingsModel.accent(p))
        assertEquals("ui.accent is the canonical App-UI key", "ui.accent", SettingsModel.KEY_ACCENT)
        assertEquals("ui.accentDark", SettingsModel.KEY_ACCENT_DARK)
    }

    @Test fun wallSourceStaysInRangeAndWritesBothKeys() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.wallSource(p))
        assertEquals(0, SettingsModel.setWallSource(p, -5))
        assertEquals(0, SettingsModel.wallSource(p))
        assertEquals(0, p.getInt("visual.wall", -1))
        assertEquals(0, p.getInt("visual.dynamicWall", -1))
        assertEquals(2, SettingsModel.setWallSource(p, 99))
        assertEquals(2, p.getInt("visual.wall", -1))
        assertEquals(2, p.getInt("visual.dynamicWall", -1))
        assertEquals(0, SettingsModel.nextWallSource(p, 1))
        assertEquals(1, SettingsModel.nextWallSource(p, 1))
        assertEquals(2, SettingsModel.nextWallSource(p, 1))
        SettingsModel.resetWallpaperToSystem(p)
        assertEquals(1, p.getInt("visual.wall", -1))
        assertEquals(1, p.getInt("visual.dynamicWall", -1))
        assertEquals(1, SettingsModel.wallSource(p))
        // Dynamic theme was removed: the legacy dynamic-wall key is no longer consulted; visual.wall wins.
        p.edit().putInt("visual.theme", 3).putInt("visual.wall", 0).putInt("visual.dynamicWall", 2).apply()
        assertEquals(0, SettingsModel.theme(p))
        assertEquals(0, SettingsModel.wallSource(p))
        assertEquals(1, SettingsModel.setWallSource(p, 1))
        assertEquals(1, p.getInt("visual.wall", -1))
        assertEquals(1, p.getInt("visual.dynamicWall", -1))
    }

    @Test fun wallDimBlurAndStatusBarPrefsClamp() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.wallDim(p))
        assertEquals(100, SettingsModel.setWallDim(p, 999))
        assertEquals(0, SettingsModel.setWallDim(p, -1))
        assertEquals(20, SettingsModel.setWallDim(p, 20))
        assertEquals(20, SettingsModel.wallDim(p))
        p.edit().putInt(SettingsModel.KEY_WALL_DIM, 500).apply()
        assertEquals(100, SettingsModel.wallDim(p))

        assertTrue("visual.blur defaults true", SettingsModel.wallBlur(p))
        assertFalse(SettingsModel.setWallBlur(p, false))
        assertFalse(SettingsModel.wallBlur(p))
        assertEquals(18, SettingsModel.wallBlurRadius(p))
        assertEquals(64, SettingsModel.setWallBlurRadius(p, 999))
        assertEquals(0, SettingsModel.setWallBlurRadius(p, -9))
        assertEquals(32, SettingsModel.setWallBlurRadius(p, 32))
        p.edit().putInt(SettingsModel.KEY_BLUR_RADIUS, 300).apply()
        assertEquals(64, SettingsModel.wallBlurRadius(p))

        assertFalse("status bar shown by default", SettingsModel.statusBarHidden(p))
        assertTrue(SettingsModel.setStatusBarHidden(p, true))
        assertTrue(p.getBoolean("status", false))
        assertTrue(SettingsModel.statusBarHidden(p))
        // Distinct from statusBarSwap (key.statusBarSwap).
        assertFalse(p.getBoolean("key.statusBarSwap", false))
        assertFalse(SettingsModel.statusBarHidden(MemoryPrefs()))
    }

    @Test fun windowRadiusClampsStrictlyTo32AndWritesLegacyIndependentMode() {
        val p = MemoryPrefs()
        assertEquals(12, SettingsModel.windowRadius(p, 12))
        assertEquals(12, SettingsModel.effectiveWindowRadius(p, 12))
        assertEquals(32, SettingsModel.setWindowRadius(p, 99))
        assertEquals(32, p.getInt("dialog.corner", -1))
        assertEquals(0, p.getInt("dialog.cornerMode", -1))
        assertEquals(0, SettingsModel.setWindowRadius(p, -4))
        assertEquals(0, p.getInt("dialog.corner", -1))
        assertEquals(0, p.getInt("dialog.cornerMode", -1))
        assertEquals(20, SettingsModel.setWindowRadius(p, 20))

        // Legacy mode 1 (follow tile) / 2 (follow icon) resolve once and clamp 0..32.
        val legacy = MemoryPrefs()
        legacy.edit().putInt("dialog.cornerMode", 1).putInt("visual.radius", 18).apply()
        assertEquals(18, SettingsModel.effectiveWindowRadius(legacy, 12))
        legacy.edit().putInt("visual.radius", 200).apply()
        assertEquals(32, SettingsModel.effectiveWindowRadius(legacy, 12))
        legacy.edit().putInt("dialog.cornerMode", 2).putInt("visual.corner", 9).apply()
        assertEquals(9, SettingsModel.effectiveWindowRadius(legacy, 12))
        legacy.edit().putInt("dialog.cornerMode", 2).putInt("visual.corner", 80).apply()
        assertEquals(32, SettingsModel.effectiveWindowRadius(legacy, 12))
        // Writing the new row always flips the legacy mode to independent.
        assertEquals(14, SettingsModel.setWindowRadius(legacy, 14))
        assertEquals(0, legacy.getInt("dialog.cornerMode", -1))
        assertEquals(14, SettingsModel.effectiveWindowRadius(legacy, 12))
    }

    @Test fun windowRadiusIsIndependentFromTileRadius() {
        val p = MemoryPrefs()
        p.edit().putInt("visual.radius", 8).apply()
        assertEquals(8, p.getInt("visual.radius", -1))
        // Setting window radius must not touch visual.radius (grid_radius / 磁贴圆角).
        SettingsModel.setWindowRadius(p, 27)
        assertEquals(8, p.getInt("visual.radius", -1))
        assertEquals(27, p.getInt("dialog.corner", -1))
        // Setting tile radius must not touch dialog.corner.
        p.edit().putInt("visual.radius", 4).apply()
        assertEquals(27, SettingsModel.windowRadius(p, 12))
        assertEquals(4, p.getInt("visual.radius", -1))
        assertEquals("dialog.corner" to "dialog.cornerMode",
            SettingsModel.KEY_WINDOW_RADIUS to SettingsModel.KEY_WINDOW_RADIUS_MODE)
        assertEquals(0, SettingsModel.WINDOW_RADIUS_MIN)
        assertEquals(32, SettingsModel.WINDOW_RADIUS_MAX)
        assertTrue(SettingsModel.WINDOW_RADIUS_MAX < 200)
    }

    @Test fun marginsAreIndependentAndMirrorLegacyKeys() {
        val p = MemoryPrefs()
        assertEquals(10, SettingsModel.margin(p, SettingsModel.MarginSide.LEFT))
        assertEquals(10, SettingsModel.margin(p, SettingsModel.MarginSide.RIGHT))
        assertEquals(0, SettingsModel.margin(p, SettingsModel.MarginSide.TOP))
        assertEquals(9, SettingsModel.margin(p, SettingsModel.MarginSide.BOTTOM))
        assertFalse(SettingsModel.marginsEqual(p))
        assertEquals(30, SettingsModel.setMargin(p, SettingsModel.MarginSide.LEFT, 30))
        assertEquals(30, p.getInt("marginLeft", -1))
        assertEquals(30, p.getInt("left", -1))
        assertEquals(10, SettingsModel.margin(p, SettingsModel.MarginSide.RIGHT))
        assertEquals(0, SettingsModel.margin(p, SettingsModel.MarginSide.TOP))
        assertEquals(9, SettingsModel.margin(p, SettingsModel.MarginSide.BOTTOM))
        assertFalse(SettingsModel.marginsEqual(p))
        // Each side writes both its margin* key and its legacy left/right/top/bottom mirror.
        SettingsModel.setMargin(p, SettingsModel.MarginSide.RIGHT, 12)
        SettingsModel.setMargin(p, SettingsModel.MarginSide.TOP, 18)
        SettingsModel.setMargin(p, SettingsModel.MarginSide.BOTTOM, 24)
        assertEquals(listOf(30, 12, 18, 24), SettingsModel.margins(p).toList())
        assertEquals(listOf(30, 12, 18, 24), listOf("left", "right", "top", "bottom").map { p.getInt(it, -1) })
        // Clamp 0..48.
        assertEquals(48, SettingsModel.setMargin(p, SettingsModel.MarginSide.LEFT, 500))
        assertEquals(0, SettingsModel.setMargin(p, SettingsModel.MarginSide.LEFT, -8))
        // Lost new key falls back to legacy old key (Board reads marginLeft ?? left).
        val legacyOnly = MemoryPrefs()
        legacyOnly.edit().putInt("left", 22).putInt("right", 4).putInt("top", 7).putInt("bottom", 9).apply()
        assertEquals(22, SettingsModel.margin(legacyOnly, SettingsModel.MarginSide.LEFT))
        assertEquals(4, SettingsModel.margin(legacyOnly, SettingsModel.MarginSide.RIGHT))
        assertEquals(7, SettingsModel.margin(legacyOnly, SettingsModel.MarginSide.TOP))
        assertEquals(9, SettingsModel.margin(legacyOnly, SettingsModel.MarginSide.BOTTOM))
        // setAllMargins writes all four sides + legacy mirrors; grid_margin uses it.
        SettingsModel.setAllMargins(legacyOnly, 10)
        assertEquals(listOf(10, 10, 10, 10), SettingsModel.margins(legacyOnly).toList())
        assertEquals(listOf(10, 10, 10, 10), listOf("left", "right", "top", "bottom").map { legacyOnly.getInt(it, -1) })
    }

    @Test fun gapsSupportIndependentValuesAndTheLinkedToggle() {
        val p = MemoryPrefs()
        assertTrue("gapLinked defaults true", SettingsModel.gapLinked(p))
        assertEquals(10, SettingsModel.gapX(p))
        assertEquals(10, SettingsModel.gapY(p))
        assertTrue(SettingsModel.gapsEqual(p))
        SettingsModel.setMargin(p, SettingsModel.MarginSide.LEFT, 30)
        SettingsModel.setDefaultMargins(p)
        assertEquals(listOf(10, 10, 0, 9), SettingsModel.margins(p).toList())
        assertEquals(listOf(10, 10, 0, 9), listOf("left", "right", "top", "bottom").map { p.getInt(it, -1) })
        assertEquals(12, SettingsModel.setGapX(p, 12))
        assertEquals(12, SettingsModel.gapX(p))
        assertEquals("linked gapX also writes gapY", 12, SettingsModel.gapY(p))
        assertEquals(20, SettingsModel.setGapY(p, 20))
        assertEquals("linked gapY also writes gapX", 20, SettingsModel.gapX(p))
        assertFalse(SettingsModel.setGapsLinked(p, false))
        assertFalse(SettingsModel.gapLinked(p))
        SettingsModel.setGapX(p, 5)
        assertEquals(5, SettingsModel.gapX(p))
        assertEquals(20, SettingsModel.gapY(p))
        SettingsModel.setGapY(p, 9)
        assertEquals(5, SettingsModel.gapX(p))
        assertEquals(9, SettingsModel.gapY(p))
        // Re-linking syncs vertical to horizontal (legacy SettingsPanel behaviour).
        assertTrue(SettingsModel.setGapsLinked(p, true))
        assertEquals(5, SettingsModel.gapX(p))
        assertEquals(5, SettingsModel.gapY(p))
        // grid_gap legacy row writes both, clamped 0..40.
        assertEquals(40, SettingsModel.setBothGaps(p, 99))
        assertEquals(40, SettingsModel.gapX(p))
        assertEquals(40, SettingsModel.gapY(p))
        assertEquals(0, SettingsModel.setBothGaps(p, -1))
        assertEquals(0, SettingsModel.gapX(p))
        assertEquals(0, SettingsModel.gapY(p))
        assertEquals(25, SettingsModel.step(SettingsModel.gapX(p), 1, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 25))
        assertEquals(40, SettingsModel.GAP_MAX)
        assertEquals(0, SettingsModel.GAP_MIN)
    }

    @Test fun fontPresetsAndNineSizesClamp() {
        val p = MemoryPrefs()
        assertEquals(9, SettingsModel.FONT_KEYS.size)
        assertEquals(9, SettingsModel.FONT_DEFAULTS.size)
        assertEquals(9, SettingsModel.FONT_COMPACT.size)
        assertEquals(9, SettingsModel.FONT_LARGE.size)
        assertEquals(9, SettingsModel.FONT_KEYS.toSet().size)
        for (i in 0 until 9) assertEquals(SettingsModel.FONT_DEFAULTS[i], SettingsModel.fontSize(p, i))
        SettingsModel.applyFontPreset(p, SettingsModel.FontPreset.COMPACT)
        for (i in 0 until 9) assertEquals(SettingsModel.FONT_COMPACT[i], SettingsModel.fontSize(p, i))
        SettingsModel.applyFontPreset(p, SettingsModel.FontPreset.LARGE)
        for (i in 0 until 9) assertEquals(SettingsModel.FONT_LARGE[i], SettingsModel.fontSize(p, i))
        SettingsModel.applyFontPreset(p, SettingsModel.FontPreset.STANDARD)
        for (i in 0 until 9) assertEquals("standard preset must restore defaults", SettingsModel.FONT_DEFAULTS[i], SettingsModel.fontSize(p, i))
        assertEquals(28, SettingsModel.setFontSize(p, 0, 999))
        assertEquals(8, SettingsModel.setFontSize(p, 0, -3))
        assertEquals(14, SettingsModel.setFontSize(p, 0, 14))
        p.edit().putInt("font.settings", 900).apply()
        assertEquals(28, SettingsModel.fontSize(p, 4))
        assertTrue(SettingsModel.FONT_DEFAULTS.contentEquals(SettingsModel.fontPresetValues(SettingsModel.FontPreset.STANDARD)))
        assertFalse(SettingsModel.FONT_COMPACT.contentEquals(SettingsModel.FONT_LARGE))
    }

    // -----------------------------------------------------------------------------
    // Standard Mode preset + cross-cutting invariants
    // -----------------------------------------------------------------------------

    @Test fun modernThemeAppearanceDefaultsAreReversibleAndNoStandardRowExists() {
        val p = MemoryPrefs()
        p.edit().putInt("visual.theme", 2).putInt("visual.radius", 9)
            .putInt("tile.bgOpacity", 73).putInt("visual.wall", 0).apply()
        val next = SettingsModel.nextTheme(p, 1) // Glass -> Modern
        assertEquals(4, next)
        assertEquals(4, SettingsModel.theme(p))
        assertEquals(0, p.getInt("tile.bgOpacity", 100))
        assertEquals(100, p.getInt("tile.fgOpacity", 0))
        assertFalse("Modern must NOT force text shadow", p.getBoolean("tile.textShadow", false))
        assertFalse("Modern must NOT force icon shadow", p.getBoolean("tile.iconShadow", false))
        assertFalse(p.getBoolean("tile.textStroke", true))
        assertEquals(FocusVisualStyle.FILL_AND_BORDER.id, p.getInt("focus.style", 0))
        assertTrue(p.getInt("focus.strokeDp", 0) >= 3)
        assertEquals(100, p.getInt("focus.opacity", 0))
        assertTrue(p.getBoolean("focus.shadow", false))
        assertEquals("system wallpaper", 1, p.getInt("visual.wall", -1))
        assertEquals("dynamic mirror", 1, p.getInt("visual.dynamicWall", -1))
        assertEquals(20, p.getInt("visual.wallDim", -1))
        assertEquals("unrelated visual setting preserved", 9, p.getInt("visual.radius", -1))
        // Returning to the previous theme restores its exact Glass snapshot (73% tile, solid wall).
        assertEquals(2, SettingsModel.nextTheme(p, -1))
        assertEquals(73, p.getInt("tile.bgOpacity", 100))
        assertEquals(0, p.getInt("visual.wall", -1))
        val reloaded = FocusAndLayerConfig(p)
        assertEquals(73, reloaded.bgOpacity)
        // No Standard Mode one-click row/string remains in appearance.
        assertEquals(SettingsModel.Kind.HEADER, SettingsModel.page("appearance")!!.nodes.first().kind)
        assertFalse("theme_preset_standard" in dataRowIds)
        assertEquals("theme_style", SettingsModel.page("appearance")!!.nodes.first { it.kind == SettingsModel.Kind.ROW }.id)
    }

    @Test fun modernThemeKeepsExistingLargerFocusStroke() {
        val p = MemoryPrefs()
        p.edit().putInt("visual.theme", 2).putInt("focus.strokeDp", 6).apply()
        assertEquals(4, SettingsModel.nextTheme(p, 1))
        assertEquals("existing larger stroke is kept", 6, p.getInt("focus.strokeDp", 0))
    }

    @Test fun newSettingsRowIdsMatchTheTaskList() {
        // Task-mandated new appearance / layout / tile / drawer / motion rows.
        val ids = dataRowIds
        for (id in listOf(
            "theme_style", "theme_dark", "theme_accent", "theme_wall",
            "theme_wall_dim", "theme_wall_blur", "theme_wall_blur_radius", "theme_wall_reset",
            "theme_wall_system_picker", "window_radius", "gap_linked", "gap_x", "gap_y",
            "margin_left", "margin_right", "margin_top", "margin_bottom", "status_bar_hide",
            "board_bounce", "focus_opacity", "focus_radius", "focus_scale", "focus_shadow",
            "focus_text_color", "drawer_hidden_apps", "drawer_hide_hint", "drawer_open_anim",
            "drawer_close_anim", "scroll_bounce", "key_learn_guided", "key_learn_clear",
            "sys_default_home", "open_perms", "help_weather_credit", "window_radius",
            "ui_backdrop_mode", "ui_backdrop_blur", "ui_backdrop_text_color", "ui_screen_orientation",
            "grid_aspect", "drawer_backdrop_opacity", "drawer_backdrop_blur",
            "drawer_backdrop_blur_radius", "drawer_backdrop_color_mode",
            "drawer_backdrop_custom_color", "panel_open_style", "panel_close_style",
            "notif_panel", "notif_panel_status"
        )) assertTrue("missing $id", id in ids)
        assertFalse("duplicate sys_diagnostics merged into open_perms", "sys_diagnostics" in ids)
        assertFalse("obsolete option_picker_popup hidden from Settings UI", "option_picker_popup" in ids)
        // Interface Language sits at index 0 (first focusable row) of system_backup.
        val sysFirstRow = SettingsModel.page("system_backup")!!.nodes.first { it.kind == SettingsModel.Kind.ROW }
        assertEquals("open_lang", sysFirstRow.id)
        // Status-bar hide lives in the layout page, near the Top Margin row.
        val layoutIds = SettingsModel.page("layout")!!.nodes.map { it.id }
        val top = layoutIds.indexOf("margin_top")
        val hide = layoutIds.indexOf("status_bar_hide")
        assertTrue("status_bar_hide must sit next to margin_top", top >= 0 && hide == top + 1)
        // Wallpaper, corners, and icons are now unpacked inside 1 外观与主题.
        val appearanceIds = SettingsModel.page("appearance")!!.nodes.map { it.id }
        for (id in listOf("theme_style", "theme_dark", "theme_wall", "theme_wall_color",
            "theme_wall_dim", "theme_wall_blur", "theme_wall_blur_radius",
            "theme_wall_reset", "theme_wall_system_picker",
            "theme_accent", "status_bar_icon_mode", "grid_radius",
            "screen_corner_enabled", "screen_corner_radius", "window_radius",
            "icon_pack", "icon_uniform", "icon_shape", "icon_corner", "open_icons",
            "open_fonts", "open_font_sizes", "text_shadow", "text_stroke", "icon_shadow"))
            assertTrue(id, id in appearanceIds)
        assertFalse("window_radius" in layoutIds)
        assertFalse("grid_radius" in layoutIds)
        // Motion page: anim_scroll kept and scroll_bounce added; shared panel styles precede drawer animation rows.
        val motionIds = SettingsModel.page("motion")!!.nodes.map { it.id }
        assertTrue("anim_scroll" in motionIds && "scroll_bounce" in motionIds)
        assertTrue(motionIds.indexOf("scroll_bounce") > motionIds.indexOf("anim_scroll"))
        for (id in listOf("panel_open_style", "panel_close_style"))
            assertTrue(id, motionIds.indexOf(id) in 1 until motionIds.indexOf("drawer_open_anim"))
        // Drawer backdrop rows are now integrated directly inside 5 应用抽屉.
        val drawerIds = SettingsModel.page("drawer")!!.nodes.map { it.id }
        for (id in listOf("drawer_backdrop_opacity", "drawer_backdrop_blur", "drawer_backdrop_blur_radius",
            "drawer_backdrop_color_mode", "drawer_backdrop_custom_color")) assertTrue(id, id in drawerIds)
        assertTrue("sec_drawer_backdrop" in drawerIds)
        assertNull(SettingsModel.page("wallpaper_corners"))
        assertNull(SettingsModel.page("drawer_backdrop"))
        // Grid aspect sits in the layout grid section right after grid_rows.
        assertTrue(layoutIds.indexOf("grid_aspect") == layoutIds.indexOf("grid_rows") + 1)
        // Notification rows now live in 8 通知与控制, followed by the Control Center entry.
        val notifIds = SettingsModel.page("notifications_controls")!!.nodes.map { it.id }
        assertTrue("notif_panel" in notifIds && "notif_panel_status" in notifIds && "open_cc" in notifIds)
        assertFalse("notif_panel" in SettingsModel.page("keys")!!.nodes.map { it.id })
    }

    @Test fun gridAspectDefaultsToSquareAndCyclesZeroOne() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.GRID_ASPECT_DEFAULT)
        assertEquals(0, SettingsModel.gridAspect(p))
        assertEquals(1, SettingsModel.GRID_ASPECT_MAX)
        assertEquals(0, SettingsModel.GRID_ASPECT_MIN)
        assertEquals(1, SettingsModel.setGridAspect(p, 99))
        assertEquals(1, p.getInt("garaho.grid.aspectMode", -1))
        assertEquals(1, SettingsModel.gridAspect(p))
        assertEquals(0, SettingsModel.setGridAspect(p, -5))
        assertEquals(0, p.getInt("garaho.grid.aspectMode", -1))
        assertEquals(1, SettingsModel.nextGridAspect(p, 1))
        assertEquals(0, SettingsModel.nextGridAspect(p, 1))
        assertEquals(1, SettingsModel.nextGridAspect(p, -1))
        // Label table covers both modes.
        assertEquals(2, SettingsModel.GRID_ASPECT_LABEL_KEYS.size)
        assertTrue(SettingsModel.ALL_LABEL_KEYS.containsAll(SettingsModel.GRID_ASPECT_LABEL_KEYS))
        // Same key Board/GarahoGrid/Backup read.
        assertEquals("garaho.grid.aspectMode", SettingsModel.KEY_GRID_ASPECT)
    }

    @Test fun panelStylesIndependentAndMusicUsesAppSwitches() {
        val p = MemoryPrefs()
        // New factories: both panel directions default to Bottom Slide (VERTICAL); app
        // open/return Native Center defaults are separate and unchanged.
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(p, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(p, PanelMotion.CLOSE))
        // Explicit visual choices stay independent.
        p.edit().putInt(PanelMotion.OPEN, PanelMotion.Style.VERTICAL.id)
            .putInt(PanelMotion.CLOSE, PanelMotion.Style.CENTER.id)
            .putBoolean("garaho.music.openAnim", true)
            .putBoolean("motion.closeEnabled", false).apply()
        assertTrue(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertFalse(MusicAnimationPolicy.shouldAnimateClose(p))
        p.edit().putBoolean("motion.openEnabled", false).apply()
        assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.effective(p, PanelMotion.CLOSE))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(p, PanelMotion.OPEN))
        for (key in listOf("motion.allOff", "perf.lowSpecMode")) {
            p.edit().putBoolean(key, true).apply()
            assertEquals(PanelMotion.Style.NONE, PanelMotion.effective(p, PanelMotion.OPEN))
            assertEquals(PanelMotion.Style.NONE, PanelMotion.effective(p, PanelMotion.CLOSE))
            assertFalse(MusicAnimationPolicy.shouldAnimateOpen(p))
            p.edit().putBoolean(key, false).apply()
        }
    }

    @Test fun drawerBackdropDefaultsClampsAndColorModeCycles() {
        val p = MemoryPrefs()
        assertEquals(100, SettingsModel.drawerBackdropOpacity(p))
        assertEquals(0, SettingsModel.DRAWER_BACKDROP_OPACITY_MIN)
        assertEquals(100, SettingsModel.DRAWER_BACKDROP_OPACITY_MAX)
        assertEquals(100, SettingsModel.setDrawerBackdropOpacity(p, 999))
        assertEquals(0, SettingsModel.setDrawerBackdropOpacity(p, -1))
        assertEquals(40, SettingsModel.setDrawerBackdropOpacity(p, 40))
        assertEquals(40, p.getInt("garaho.drawer.backdropOpacity", -1))

        assertFalse(SettingsModel.drawerBackdropBlur(p))
        assertTrue(SettingsModel.setDrawerBackdropBlur(p, true))
        assertTrue(SettingsModel.drawerBackdropBlur(p))
        assertTrue(p.getBoolean("garaho.drawer.backdropBlur", false))

        assertEquals(15, SettingsModel.drawerBackdropBlurRadius(p))
        assertEquals(1, SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MIN)
        assertEquals(25, SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MAX)
        assertEquals(25, SettingsModel.setDrawerBackdropBlurRadius(p, 999))
        assertEquals(1, SettingsModel.setDrawerBackdropBlurRadius(p, 0))
        assertEquals(12, SettingsModel.setDrawerBackdropBlurRadius(p, 12))
        assertEquals(12, p.getInt("garaho.drawer.backdropBlurRadius", -1))

        assertEquals(0, SettingsModel.drawerBackdropColorMode(p))
        assertEquals(1, SettingsModel.nextDrawerBackdropColorMode(p, 1))
        assertEquals(2, SettingsModel.nextDrawerBackdropColorMode(p, 1))
        assertEquals(3, SettingsModel.nextDrawerBackdropColorMode(p, 1))
        assertEquals(0, SettingsModel.nextDrawerBackdropColorMode(p, 1))
        assertEquals(3, SettingsModel.nextDrawerBackdropColorMode(p, -1))
        assertEquals(3, p.getInt("garaho.drawer.backdropColorMode", -1))
        assertEquals(3, SettingsModel.setDrawerBackdropColorMode(p, 99))
        assertEquals(3, p.getInt("garaho.drawer.backdropColorMode", -1))
        assertEquals(0, SettingsModel.setDrawerBackdropColorMode(p, -1))
        assertEquals(0, p.getInt("garaho.drawer.backdropColorMode", -1))
        assertEquals(3, SettingsModel.setDrawerBackdropColorMode(p, 3))
        assertEquals(4, SettingsModel.DRAWER_BACKDROP_COLOR_MODE_LABEL_KEYS.size)
        assertTrue(SettingsModel.ALL_LABEL_KEYS.containsAll(SettingsModel.DRAWER_BACKDROP_COLOR_MODE_LABEL_KEYS))

        assertEquals(SettingsModel.DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT, SettingsModel.drawerBackdropCustomColor(p))
        assertEquals(0xFF123456.toInt(), SettingsModel.setDrawerBackdropCustomColor(p, 0x123456))
        assertEquals(0xFF123456.toInt(), SettingsModel.drawerBackdropCustomColor(p))
        assertEquals(0xFF123456.toInt(), p.getInt("garaho.drawer.backdropCustomColor", -1))
        // Opacity step helper stays inside the 0..100 range at both ends.
        assertEquals(0, SettingsModel.step(SettingsModel.drawerBackdropOpacity(MemoryPrefs()), -30, 0, 100, 5))
        assertEquals(100, SettingsModel.step(92, 30, 0, 100, 5))
        // Cross-module contract: same stored keys / defaults as DrawerPrefs (theme-dev).
        assertEquals(DrawerPrefs.KEY_BACKDROP_OPACITY, SettingsModel.KEY_DRAWER_BACKDROP_OPACITY)
        assertEquals(DrawerPrefs.KEY_BACKDROP_BLUR, SettingsModel.KEY_DRAWER_BACKDROP_BLUR)
        assertEquals(DrawerPrefs.KEY_BACKDROP_BLUR_RADIUS, SettingsModel.KEY_DRAWER_BACKDROP_BLUR_RADIUS)
        assertEquals(DrawerPrefs.KEY_BACKDROP_COLOR_MODE, SettingsModel.KEY_DRAWER_BACKDROP_COLOR_MODE)
        assertEquals(DrawerPrefs.KEY_BACKDROP_CUSTOM_COLOR, SettingsModel.KEY_DRAWER_BACKDROP_CUSTOM_COLOR)
        assertEquals(DrawerPrefs.DEFAULT_BACKDROP_OPACITY, SettingsModel.DRAWER_BACKDROP_OPACITY_DEFAULT)
        assertEquals(DrawerPrefs.DEFAULT_BACKDROP_BLUR, SettingsModel.DRAWER_BACKDROP_BLUR_DEFAULT)
        assertEquals(DrawerPrefs.DEFAULT_BACKDROP_BLUR_RADIUS, SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_DEFAULT)
        assertEquals(DrawerPrefs.DEFAULT_BACKDROP_COLOR_MODE, SettingsModel.DRAWER_BACKDROP_COLOR_MODE_DEFAULT)
        assertEquals(DrawerPrefs.DEFAULT_BACKDROP_CUSTOM_COLOR, SettingsModel.DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT)
        assertEquals(0xFF1A1D24.toInt(), SettingsModel.DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT)
        // Reading through the teammate getters yields the same values written by the settings rows.
        val shared = MemoryPrefs()
        SettingsModel.setDrawerBackdropOpacity(shared, 77)
        SettingsModel.setDrawerBackdropBlur(shared, true)
        SettingsModel.setDrawerBackdropBlurRadius(shared, 13)
        SettingsModel.setDrawerBackdropColorMode(shared, 3)
        SettingsModel.setDrawerBackdropCustomColor(shared, 0xFF336699.toInt())
        assertEquals(77, DrawerPrefs.backdropOpacity(shared))
        assertTrue(DrawerPrefs.backdropBlur(shared))
        assertEquals(13, DrawerPrefs.backdropBlurRadius(shared))
        assertEquals(3, DrawerPrefs.backdropColorMode(shared))
        assertEquals(0xFF336699.toInt(), DrawerPrefs.backdropCustomColor(shared))
    }

    @Test fun notifPanelDefaultsToNativeAndUnknownValuesFallBackSafely() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.notifPanelMode(p))
        assertEquals(0, SettingsModel.NOTIF_MODE_ANDROID_NATIVE)
        assertEquals(1, SettingsModel.NOTIF_MODE_KYOCERA_OEM)
        assertEquals("garaho.notif.panel", SettingsModel.KEY_NOTIF_PANEL)
        assertEquals(NotificationPanelLauncher.PREFS_KEY, SettingsModel.KEY_NOTIF_PANEL)
        assertEquals(NotificationPanelLauncher.MODE_ANDROID_NATIVE, SettingsModel.NOTIF_MODE_ANDROID_NATIVE)
        assertEquals(NotificationPanelLauncher.MODE_KYOCERA_OEM, SettingsModel.NOTIF_MODE_KYOCERA_OEM)
        // Unknown / legacy raw values safely fall back to the Android native shade.
        p.edit().putInt("garaho.notif.panel", 7).apply()
        assertEquals(0, SettingsModel.notifPanelMode(p))
        assertEquals(0, NotificationPanelLauncher.mode(p))
        p.edit().putInt("garaho.notif.panel", -3).apply()
        assertEquals(0, SettingsModel.notifPanelMode(p))
        // Any non-OEM value is normalized to native and never persisted as an unknown mode.
        assertEquals(0, SettingsModel.setNotifPanelMode(p, 99))
        assertEquals(0, SettingsModel.notifPanelMode(p))
        assertEquals(0, p.getInt("garaho.notif.panel", -1))
        assertEquals(1, SettingsModel.setNotifPanelMode(p, 1))
        assertEquals(1, SettingsModel.notifPanelMode(p))
        assertEquals(1, NotificationPanelLauncher.mode(p))
        assertEquals(0, SettingsModel.setNotifPanelMode(p, 0))
        // nextMode mirrors NotificationPanelLauncher.nextMode: dir<0 → native, else Kyocera.
        assertEquals(1, SettingsModel.nextNotifPanelMode(p, 1))
        assertEquals(1, NotificationPanelLauncher.mode(p))
        assertEquals(1, SettingsModel.nextNotifPanelMode(p, 1))
        assertEquals(0, SettingsModel.nextNotifPanelMode(p, -1))
        assertEquals(0, NotificationPanelLauncher.mode(p))
        assertEquals(1, NotificationPanelLauncher.nextMode(p, 0))
        assertEquals(1, SettingsModel.notifPanelMode(p))
        assertEquals(0, NotificationPanelLauncher.nextMode(p, -1))
        assertEquals(0, SettingsModel.notifPanelMode(p))
        // OK toggles: native -> OEM -> native.
        assertEquals(1, SettingsModel.toggleNotifPanelMode(p))
        assertEquals(1, SettingsModel.notifPanelMode(p))
        assertEquals(0, SettingsModel.toggleNotifPanelMode(p))
        assertEquals(0, SettingsModel.notifPanelMode(p))
        // Pure eligibility logic used by the read-only availability row.
        assertTrue(NotificationPanelLauncher.isLaunchable(exported = true, requiredPermission = null, permissionGranted = false))
        assertTrue(NotificationPanelLauncher.isLaunchable(exported = true, requiredPermission = "", permissionGranted = false))
        assertTrue(NotificationPanelLauncher.isLaunchable(exported = true, requiredPermission = "perm", permissionGranted = true))
        assertFalse(NotificationPanelLauncher.isLaunchable(exported = false, requiredPermission = null, permissionGranted = true))
        assertFalse(NotificationPanelLauncher.isLaunchable(exported = true, requiredPermission = "perm", permissionGranted = false))
        assertEquals(listOf(1, 0), NotificationPanelLauncher.attemptOrder(1, kyoceraLaunchable = true))
        assertEquals(listOf(0), NotificationPanelLauncher.attemptOrder(1, kyoceraLaunchable = false))
        assertEquals(listOf(0), NotificationPanelLauncher.attemptOrder(0, kyoceraLaunchable = true))
        assertEquals(0, NotificationPanelLauncher.normalizeMode(42))
    }
}
