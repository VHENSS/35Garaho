package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import java.io.File

/**
 * Settings-side contracts for the conditional phone-type classification:
 *  - `device_type` row exists in the keys page (before `device_preset`) and is a 6-option
 *    choice row that applies DeviceTypePolicy and rebuilds the page;
 *  - the single `DeviceTypePolicy` matrix filters keys-page rows through
 *    SettingsModel.visibleNodesForDeviceType, which also drops orphan headers / empty groups;
 *  - focus traversal, digit badges and section lookups stay valid on the filtered list;
 *  - CUSTOM = SHOW_ALL; no row is hidden for it.
 */
class DeviceTypeSettingsTest {
    private fun src(rel: String): String {
        val candidates = listOf(File("app/src/main/java/$rel"), File("src/main/java/$rel"))
        return candidates.first { it.isFile }.readText()
    }

    private val keysNodes get() = SettingsModel.page("keys")!!.nodes
    private val keysRowIds get() = keysNodes.filter { it.kind == SettingsModel.Kind.ROW }.map { it.id }

    @Test fun keysPageOffersDeviceTypeBeforeTheLegacyPresetRow() {
        assertTrue("device_type must be a required new row", "device_type" in SettingsModel.REQUIRED_NEW_IDS)
        val ids = keysRowIds
        assertTrue("device_type row missing from keys page", "device_type" in ids)
        assertTrue("device_preset row kept for CUSTOM", "device_preset" in ids)
        assertTrue("device_type comes before device_preset",
            ids.indexOf("device_type") < ids.indexOf("device_preset"))
        assertTrue("device_type lives in the device section",
            keysNodes.indexOfFirst { it.id == "device_type" } >
                keysNodes.indexOfFirst { it.id == "sec_keys_device" })
        // Every row id is still unique after adding the new row.
        val all = SettingsModel.ALL_PAGES.flatMap { it.nodes }.map { it.id }
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun visibleNodesDropsHiddenRowsAndOrphanHeaders() {
        val nodes = listOf(
            SettingsModel.Node("h1", SettingsModel.Kind.HEADER, "t1"),
            SettingsModel.Node("a", SettingsModel.Kind.ROW),
            SettingsModel.Node("b", SettingsModel.Kind.ROW),
            SettingsModel.Node("h2", SettingsModel.Kind.HEADER, "t2"),
            SettingsModel.Node("c", SettingsModel.Kind.ROW),
            SettingsModel.Node("h3", SettingsModel.Kind.HEADER, "t3"),
            SettingsModel.Node("d", SettingsModel.Kind.ROW)
        )
        val kept = SettingsModel.filterVisibleNodes(nodes) { it.id == "b" || it.id == "d" }
        assertEquals(listOf("h1", "b", "h3", "d"), kept.map { it.id })
        // All rows hidden → every header disappears too (no orphan headers / empty groups).
        assertTrue(SettingsModel.filterVisibleNodes(nodes) { false }.isEmpty())
        // No headers before the first visible row → row survives without a header.
        assertEquals(listOf("b"), SettingsModel.filterVisibleNodes(listOf(
            SettingsModel.Node("b", SettingsModel.Kind.ROW)
        )) { true }.map { it.id })
    }

    private fun filtered(type: DeviceType, caps: DeviceCapabilities = DeviceCapabilities.NONE) =
        SettingsModel.visibleNodesForDeviceType(keysNodes, type, caps) { true }

    private fun filteredPage(pageId: String, type: DeviceType): Set<String> =
        SettingsModel.visibleNodesForDeviceType(SettingsModel.page(pageId)!!.nodes, type) { true }
            .filter { it.kind == SettingsModel.Kind.ROW }.map { it.id }.toSet()

    @Test fun keysPageFilterMatchesTheDeviceTypeMatrixForEveryType() {
        for (type in DeviceType.values()) {
            val kept = filtered(type)
            val keptIds = kept.map { it.id }.toSet()
            // Headers are never left without a visible row in their group.
            for (i in kept.indices) {
                if (kept[i].kind != SettingsModel.Kind.HEADER) continue
                var j = i + 1
                var hasRow = false
                while (j < kept.size && kept[j].kind != SettingsModel.Kind.HEADER) {
                    if (kept[j].kind == SettingsModel.Kind.ROW) { hasRow = true; break }
                    j++
                }
                assertTrue("${type.name}: orphan header ${kept[i].id}", hasRow)
            }
            // Rows: exactly the visible ones (hidden row ids never survive).
            val expectedVisible = keysRowIds.filter { DeviceTypePolicy.isSettingsRowVisible(it, type) }
            assertEquals("${type.name}: keys rows surviving the filter", expectedVisible.toSet(), keptIds - kept.filter { it.kind == SettingsModel.Kind.HEADER }.map { it.id }.toSet())
            // Header order and row order are preserved.
            assertEquals("${type.name}: order stable", keysRowIds.filter { it in expectedVisible }, kept.filter { it.kind == SettingsModel.Kind.ROW }.map { it.id })
        }
    }

    @Test fun qwertyAndGarahoSeeTheExpectedKeysRows() {
        val garaho = filtered(DeviceType.GARAHO_FLIP).map { it.id }.toSet()
        assertTrue("device_type" in garaho)
        assertTrue("GARAHO keeps the softkey layout row", "softkey_mode" in garaho)
        assertTrue("GARAHO keeps OEM profile", "oem_profile" in garaho)
        assertTrue("GARAHO keeps learning", "key_learn_guided" in garaho)
        assertTrue("GARAHO keeps key tester", "key_tester" in garaho)
        for (hidden in listOf(
            "device_preset", "softkey_style", "device_remap_soft_left", "device_remap_confirm",
            "device_single_key_nav", "device_nav_layout", "device_long_ok_menu"
        )) assertFalse("GARAHO hides $hidden", hidden in garaho)
        assertFalse("GARAHO hides home horizontal scroll", "home_scroll_direction" in filteredPage("layout", DeviceType.GARAHO_FLIP))
        assertFalse("GARAHO hides drawer horizontal scroll", "drawer_scroll_direction" in filteredPage("drawer", DeviceType.GARAHO_FLIP))

        val t9Soft = filtered(DeviceType.KEYPAD_T9_SOFT).map { it.id }.toSet()
        assertTrue("KEYPAD_T9_SOFT keeps softkey layout/knowledge rows",
            "softkey_mode" in t9Soft && "softkey_style" in t9Soft && "key_learn_guided" in t9Soft)
        assertTrue("KEYPAD_T9_SOFT keeps remap (softkey related)", "device_remap_soft_left" in t9Soft)
        assertFalse("no OEM profile", "oem_profile" in t9Soft)
        assertFalse("no single-key nav", "device_single_key_nav" in t9Soft)
        assertFalse("no horizontal scroll", "home_scroll_direction" in filteredPage("layout", DeviceType.KEYPAD_T9_SOFT))

        val t9NoSoft = filtered(DeviceType.KEYPAD_T9_NO_SOFT).map { it.id }.toSet()
        assertTrue("T9_NO_SOFT keeps remap", "device_remap_confirm" in t9NoSoft)
        assertTrue("T9_NO_SOFT keeps bottom bar styling", "softkey_style" in t9NoSoft)
        assertTrue("T9_NO_SOFT keeps long-press enter", "device_long_ok_menu" in t9NoSoft)
        assertFalse("T9_NO_SOFT hides softkey learning", "key_learn_guided" in t9NoSoft)
        assertFalse("T9_NO_SOFT hides OEM profile", "oem_profile" in t9NoSoft)

        val dpad = filtered(DeviceType.QWERTY_DPAD).map { it.id }.toSet()
        assertTrue("QWERTY_DPAD keeps home scroll", "home_scroll_direction" in filteredPage("layout", DeviceType.QWERTY_DPAD))
        assertTrue("QWERTY_DPAD keeps drawer scroll", "drawer_scroll_direction" in filteredPage("drawer", DeviceType.QWERTY_DPAD))
        assertTrue("QWERTY_DPAD keeps remap", "device_remap_soft_left" in dpad)
        assertFalse("QWERTY_DPAD hides single-key nav", "device_single_key_nav" in dpad)
        assertFalse("QWERTY_DPAD hides device_preset", "device_preset" in dpad)
        assertFalse("QWERTY_DPAD hides OEM", "oem_profile" in dpad)

        val noDpad = filtered(DeviceType.QWERTY_NO_DPAD).map { it.id }.toSet()
        assertTrue("QWERTY_NO_DPAD shows single-key nav", "device_single_key_nav" in noDpad)
        assertTrue("QWERTY_NO_DPAD shows nav layout", "device_nav_layout" in noDpad)
        assertTrue("QWERTY_NO_DPAD shows scroll", "home_scroll_direction" in filteredPage("layout", DeviceType.QWERTY_NO_DPAD))
    }

    @Test fun customShowsEveryRowAndHeader() {
        val custom = filtered(DeviceType.CUSTOM)
        assertEquals("CUSTOM = SHOW_ALL, no node removed", keysNodes, custom)
        // Sanity: the generic filter would hide rows; CUSTOM is the only type where all rows stay.
        assertTrue(filtered(DeviceType.GARAHO_FLIP).size < keysNodes.size)
        // Every mapped Settings row is visible for CUSTOM.
        for (rowId in DeviceTypePolicy.SETTINGS_ROW_FEATURES.keys) {
            assertTrue("CUSTOM shows $rowId", DeviceTypePolicy.isSettingsRowVisible(rowId, DeviceType.CUSTOM))
        }
    }

    @Test fun focusTraversalAndDigitSelectStayValidOnTheFilteredList() {
        for (type in DeviceType.values()) {
            val kinds = filtered(type).map { it.kind }
            val rows = SettingsModel.focusableIndices(kinds)
            assertTrue("${type.name}: filtered page has rows", rows.isNotEmpty())
            assertTrue("${type.name}: first focusable is a row", SettingsModel.firstFocusable(kinds) in rows)
            assertTrue("${type.name}: last focusable is a row", SettingsModel.lastFocusable(kinds) in rows)
            // Walk down until wrap: every visited index is a row, never a header.
            var cur = SettingsModel.firstFocusable(kinds)
            val visited = ArrayList<Int>()
            repeat(rows.size) {
                visited += cur
                cur = SettingsModel.moveFocus(kinds, cur, 1)
            }
            assertEquals(rows, visited)
            // Digits 1..9 map to a row (or -1) but never a header / never an invalid index.
            for (from in rows) for (d in 1..9) {
                val to = SettingsModel.digitSelect(kinds, from, d)
                if (to != -1) {
                    assertTrue("${type.name}: digit $d → $to", to in rows)
                    assertEquals("${type.name}: digit lands on a row", SettingsModel.Kind.ROW, kinds[to])
                }
            }
            // Every row has a valid section header (or none) on the filtered list.
            for (i in rows) {
                val h = SettingsModel.sectionHeaderIndex(kinds, i)
                if (h >= 0) assertEquals(SettingsModel.Kind.HEADER, kinds[h])
            }
        }
    }

    @Test fun settingsScreenWiresDeviceTypeRowAndSharedVisibilityFilter() {
        val s = src("zes/grh/garaho/GarahoSettingsScreen.kt")
        for (token in listOf(
            "SettingsModel.visibleNodesForDeviceType(",
            "DeviceTypePolicy.read(prefs)",
            "DeviceCapabilities.detect(activity)",
            "add(\"device_type\")",
            "s(\"device_type_title\")",
            "DeviceType.values().toList()",
            "s(it.labelKey)",
            "applyDeviceType(",
            "DeviceTypePolicy.apply(prefs, chosen, DeviceCapabilities.detect(activity))",
            "pendingRestoreId = \"device_type\"",
            "rebuildPage()",
            "choiceLabels = { deviceTypes.map { s(it.labelKey) } }",
            "onChoose = { i -> applyDeviceType(",
            "softkeyConfig.mode = SoftkeyMode.fromId(prefs.getInt(SoftkeyConfig.KEY_MODE, SoftkeyMode.QUAD.id))"
        )) assertTrue("SettingsScreen missing device-type wiring: $token", s.contains(token))
        // The old expert-only filter is replaced by the combined DeviceType-aware filter.
        assertFalse("old expert-only filter must be gone",
            s.contains("node.kind == SettingsModel.Kind.HEADER || SettingsModel.isExpertRowVisible(prefs, node.id)"))
        // The generic choice path opens the shared OptionPickerPopup (which is instant / 0ms).
        assertTrue(s.contains("fun openChoicePicker(row: SettingRow)") && s.contains("OptionPickerPopup("))
        val picker = src("zes/grh/garaho/OptionPickerPopup.kt")
        assertTrue("OptionPickerPopup opens with 0ms PanelMotion.applyInstant", picker.contains("PanelMotion.applyInstant(dialog)"))
    }

    @Test fun settingsModelKeepsItsPureJvmFilteringHelper() {
        // The filter lives in SettingsModel (not the Activity), so it is testable without Android.
        val m = src("zes/grh/garaho/SettingsModel.kt")
        assertTrue(m.contains("fun filterVisibleNodes("))
        assertTrue(m.contains("fun visibleNodesForDeviceType("))
        assertTrue(m.contains("DeviceTypePolicy.isSettingsRowVisible(node.id, type, caps)"))
        assertTrue(m.contains("r(\"device_type\"), r(\"device_preset\")"))
    }
}
