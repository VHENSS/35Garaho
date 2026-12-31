package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contracts for flat MD2 visual chrome across menus, backup/preset dialogs,
 * Setup Wizard, Key Learning, Key Recorder, and Icon Grid Picker:
 *  - ContextMenuDialog selected-state API + Sub-grid choosers with real trailing Md2RadioView;
 *  - Backup / Presets flat chrome (no counters, no `▸` focus glyphs, no bordered preview);
 *  - SetupWizard transparent roots under Follow-Home without losing the window fallback;
 *  - KeyLearning no hairline/counter; KeyRecorder flat binding block;
 *  - IconGridPicker no counter/underline chrome while live search remains intact.
 */
class VisualChromeRegressionTest {
    private fun src(path: String): String = File("src/main/java/zes/grh/$path").readText()

    private val contextMenu by lazy { src("garaho/ContextMenuDialog.kt") }
    private val subgrid by lazy { src("garaho/KeypadSubGridEditorDialog.kt") }
    private val backupDialogs by lazy { src("ui/settings/BackupKeypadDialogs.kt") }
    private val preset by lazy { src("ui/settings/PresetKeypadDialog.kt") }
    private val localBackup by lazy { src("ui/settings/LocalBackupDialogs.kt") }
    private val backupPanel by lazy { src("ui/settings/BackupPanel.kt") }
    private val wizard by lazy { src("garaho/SetupWizardDialog.kt") }
    private val learning by lazy { src("core/keypad/KeyLearningDialog.kt") }
    private val recorder by lazy { src("garaho/KeyRecorderDialog.kt") }
    private val grid by lazy { src("core/theme/KeypadIconGridPicker.kt") }

    @Test fun contextMenuHasSelectedStateAndSubgridChoosersUseRadios() {
        assertTrue("MenuItem carries selected state", contextMenu.contains("val selected: Boolean? = null"))
        assertTrue("choice API accepts an optional per-row text locale",
            contextMenu.contains("fun addChoice(") && contextMenu.contains("textLocale: Locale? = null"))
        assertTrue("trailing Md2RadioView drawn for choice rows", contextMenu.contains("Md2RadioView(activity).apply {"))
        assertTrue("radio mirrors the selected flag", contextMenu.contains("selectedState = items[i].selected == true"))
        assertTrue("plain choice rows may wrap; locale-pinned language rows stay single-line at 320dp",
            contextMenu.contains("maxLines = if (items[i].textLocale != null) 1 else 2"))
        assertFalse("no check-mark text prefix in ContextMenu", contextMenu.contains("✓"))
        // Sub-grid choosers no longer prefix labels; all 6 option sites use addChoice.
        assertFalse("no ✓ prefixes remain in Sub-grid choosers", subgrid.contains("✓"))
        assertTrue("all Sub-grid chooser options use addChoice", Regex("addChoice\\(").findAll(subgrid).count() >= 6)
    }

    @Test fun contextMenuConfirmHeadingIsNeutralAndOnlyTheConfirmActionIsAccented() {
        val showConfirm = contextMenu.substringAfter("private fun showConfirm(").substringBefore("private fun syncBtns(")
        assertTrue("confirm heading uses neutral ink", showConfirm.contains("setTextColor(effectInk)"))
        assertFalse("no red #EF4444 confirm heading/action remains", contextMenu.contains("0xFFEF4444"))
        assertTrue("confirm label uses accent ink when not focused", contextMenu.contains("accentInk"))
        assertTrue("confirm focus remains an MD2 row focus", contextMenu.contains("DialogFocus.applyRow(yes, chosen == 1, focusPalette, corner, d)"))
        assertFalse("danger palette removed from the confirm dialog", contextMenu.contains("dangerPalette"))
    }

    @Test fun backupAndPresetChromeIsFlatWithoutArrowsCountersOrPreviewCards() {
        for ((name, s) in listOf(
            "backup dialogs" to backupDialogs, "preset dialog" to preset,
            "local backup dialogs" to localBackup, "backup panel" to backupPanel
        )) {
            assertFalse("$name still contains a ▸ focus glyph", s.contains("▸"))
            assertFalse("$name still contains a ▾ arrow", s.contains("▾"))
        }
        assertFalse("backup tree row count counter removed", backupDialogs.contains("row.count"))
        assertFalse("backup result check marker removed", backupDialogs.contains("okMarker"))
        assertTrue("backup select still uses real tri-state checkbox", backupDialogs.contains("Md2CheckboxView("))
        assertTrue("expand affordance is a flat +/- glyph", backupDialogs.contains("\"+\"") && backupDialogs.contains("\"−\""))
        assertTrue("backup select keeps header selected sum", backupDialogs.contains("R.string.backup_selected_count"))

        assertFalse("preset counters removed", preset.contains("statusView"))
        assertFalse("preset focus marker removed", preset.contains("marker"))
        assertFalse("preset preview border/card removed", preset.contains("cardFill") || preset.contains("cardBorder") || preset.contains("GradientDrawable"))
        assertTrue("preset keeps MD2 row focus", preset.contains("Md2RowFocus.apply("))
        assertTrue("local backup keeps MD2 row focus", localBackup.contains("Md2RowFocus.apply("))
        assertFalse("local backup detail count badges removed", localBackup.contains("countView") || localBackup.contains("backup_local_item_count"))
    }

    @Test fun setupWizardIsTransparentUnderFollowHomeButKeepsContrastFallbackAndOemDedup() {
        assertTrue(wizard.contains("private val followHome: Boolean = InternalBackdropPolicy.isFollowHome(prefs)"))
        assertTrue(wizard.contains("private val pageBackground: Int = if (followHome) Color.TRANSPARENT else surfaceColor"))
        assertTrue("root/list/scroll/action bar use the transparent-capable background",
            Regex("setBackgroundColor\\(pageBackground\\)").findAll(wizard).count() >= 4)
        assertFalse("no opaque surfaceColor child remains", wizard.contains("setBackgroundColor(surfaceColor)"))
        assertTrue("window keeps the contrast-safe token fallback for the first frame",
            wizard.contains("dialog.configureFullscreenWindow(surfaceColor)"))
        assertTrue("first-frame status-bar shadow handoff preserved",
            wizard.contains("dialog.window?.decorView?.post { dialog.applyChrome() }"))
        assertTrue("OEM native softkey dedup preserved",
            wizard.contains("actionBar.visibility = if (native) View.GONE else View.VISIBLE"))
        assertTrue(wizard.contains("OemSoftkeyBridge.effectiveEngine("))
    }

    @Test fun keyLearningRemovesHairlineAndCounterBadge() {
        assertFalse("divider token gone from KeyLearning", learning.contains("tokens.divider"))
        assertFalse("no hairline remains in KeyLearning", learning.contains("hairline"))
        assertFalse("no numeric step counter remains", learning.contains("stepNumber}") || learning.contains("/5 ·"))
        assertTrue("slot label stays as the header context", learning.contains("stepView.text = slotLabel(model.slot)"))
        assertTrue("tonal status strip stays", learning.contains("Md2RowFocus.drawable("))
    }

    @Test fun keyRecorderBindingBlockIsFlatBorderlessTypography() {
        assertFalse("tinted binding-card fill removed", recorder.contains("badgeFill"))
        val block = recorder.substringAfter("bindingBox = LinearLayout(activity)").substringBefore("val captionRow")
        assertFalse("binding block has no background drawable", block.contains("background =") || block.contains("GradientDrawable"))
        assertFalse("binding block has no rounded corner", block.contains("cornerRadius"))
        assertTrue("binding block aligns to the 16dp keyline", recorder.contains("setPadding(0, dp(8), 0, dp(12))"))
        assertTrue("binding block keeps its breathing room/tap target", recorder.contains("minimumHeight = dp(96)"))
        assertTrue("focus row action still uses a tonal MD2 row", recorder.contains("GradientDrawable().apply {"))
    }

    @Test fun iconGridRemovesCounterAndUnderlineChromeWhileKeepingLiveSearch() {
        assertFalse("position counter removed", grid.contains("garaho_font_editor_position"))
        assertFalse("page counter removed", grid.contains("pageBadgeView"))
        assertFalse("header status counter removed", grid.contains("statusView"))
        assertFalse("search underline removed", grid.contains("searchUnderline"))
        assertTrue("focused icon name remains", grid.contains("focusedNameView.text = focusedName"))
        assertTrue("loading text reuses the name line", grid.contains("focusedNameView.text = activity.getString(R.string.v_loading)"))
        assertTrue("live query hook kept", grid.contains("onQueryChanged(") && grid.contains("IconSearchIndex.filter("))
        assertTrue("clear button visibility update kept", grid.contains("searchClearBtn.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE"))
    }
}
