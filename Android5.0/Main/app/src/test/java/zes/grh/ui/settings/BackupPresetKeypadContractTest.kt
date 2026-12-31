package zes.grh.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source / resource contract for the keypad-first Backup Center and Presets screens.
 *
 * Locks in what the user asked for:
 *  - `showBackupCenter(home)` and `showPresets(home)` open full-screen KeypadDialog screens
 *    only; no legacy touch Panel / CheckBox / EditText / touch result dialog is reachable;
 *  - the existing preferences formats, `.vhlbackup` schema, SAF picker requests
 *    (412/413), selective restore, error handling, legacy/migration notes remain intact;
 *  - the complete backup category tree and all preset actions (list/apply/save/delete/name)
 *    are reachable with D-pad + OK + four physical softkeys;
 *  - every reused string exists in all 14 locales (no locale XML was modified).
 */
class BackupPresetKeypadContractTest {

    private fun src(name: String): String =
        KeypadBackupTestFiles.file("src/main/java/zes/grh/ui/settings/$name").readText()

    private val panel by lazy { src("BackupPanel.kt") }
    private val backupModel by lazy { src("BackupKeypadModel.kt") }
    private val backupDialogs by lazy { src("BackupKeypadDialogs.kt") }
    private val presets by lazy { src("Presets.kt") }
    private val presetModel by lazy { src("PresetKeypadModel.kt") }
    private val presetDialog by lazy { src("PresetKeypadDialog.kt") }
    private val style by lazy { src("KeypadListStyle.kt") }
    private val localDialog by lazy { src("LocalBackupDialogs.kt") }

    private val rewrittenSources by lazy {
        listOf(panel, backupModel, backupDialogs, presets, presetModel, presetDialog, style, localDialog)
    }

    private val allLocales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de", "values-es",
        "values-fr", "values-ru", "values-vi"
    )

    // ------------------------------------------------------------------ entry points / flow

    @Test
    fun backupEntryOpensOnlyTheKeypadHubAndKeepsTheFlowContract() {
        val entry = panel.substringAfter("fun showBackupCenter(h: Home)").substringBefore("\n}")
        assertTrue(entry.contains("BackupHubDialog(h).show()"))
        assertFalse("showBackupCenter must not create a touch panel", entry.contains("Panel"))
        assertFalse(entry.contains("showPresets("))

        assertFalse("legacy touch backup-hub body is gone", panel.contains("backupCenterBody"))

        // Public entry points / SAF request codes Home.onActivityResult depends on.
        assertTrue(panel.contains("fun showBackupCenter(h: Home)"))
        assertTrue(panel.contains("fun onBackupPickerResult(h: Home, request: Int, uri: Uri?)"))
        assertTrue(panel.contains("internal const val BACKUP_EXPORT_REQUEST = 412"))
        assertTrue(panel.contains("internal const val BACKUP_IMPORT_REQUEST = 413"))
        assertTrue(panel.contains("internal fun backupStartExportSelection(h: Home)"))
        assertTrue(panel.contains("internal fun backupStartImportPicker(h: Home)"))

        // SAF file pickers: same actions, categories, MIME types, title and internal leaf state.
        assertTrue(panel.contains("Intent.ACTION_CREATE_DOCUMENT"))
        assertTrue(panel.contains("Intent.ACTION_OPEN_DOCUMENT"))
        assertTrue(panel.contains("Intent.CATEGORY_OPENABLE"))
        assertTrue(panel.contains("\"application/zip\""))
        assertTrue(panel.contains("Intent.EXTRA_TITLE"))
        assertTrue(panel.contains("Intent.EXTRA_MIME_TYPES"))
        assertTrue(panel.contains("BackupArchive.EXTENSION"))
        assertTrue(panel.contains("SimpleDateFormat(\"yyyyMMdd-HHmm\", Locale.US)"))
        assertTrue(panel.contains("BackupFlow.exportLeaves"))
        assertTrue(panel.contains("h.startActivityForResult(intent, BACKUP_EXPORT_REQUEST)"))
        assertTrue(panel.contains("h.startActivityForResult(intent, BACKUP_IMPORT_REQUEST)"))

        // Existing schema / whitelist APIs are reused, never reimplemented.
        for (anchor in listOf(
            "BackupParts.choices(BackupCatalog.allIds, h.p.all)",
            "BackupArchive.export(h, h.p, privatePrefs, chosen, it)",
            "BackupArchive.inspect(h, uri)",
            "BackupArchive.restore(h, h.p, privatePrefs, uri, chosen)",
            "h.getSharedPreferences(\"weather_private\", Context.MODE_PRIVATE)",
            "BackupCatalog.groups",
            "BackupCatalog.leaves"
        )) assertTrue("missing existing backup API use: $anchor", panel.contains(anchor))

        // Selective export/import preview and legacy/migration notes are still surfaced.
        for (anchor in listOf(
            "preview.legacy", "preview.migrationNotes", "preview.choices", "preview.leaves",
            "[35Garaho Auto-Migration Preview]",
            "backup_export_summary", "backup_export_system_skipped", "backup_export_success",
            "backup_export_failed", "backup_restore_summary", "backup_restore_legacy",
            "backup_restore_system_failed", "backup_restore_success", "backup_restore_failed",
            "backup_import_invalid", "backup_none_selected", "backup_no_modules",
            "systemSkipped", "systemFailed", "restored.legacy"
        )) assertTrue("missing result/legacy handling: $anchor", panel.contains(anchor))

        // Restore refreshes exactly like Home.afterRestore and only recreates on acknowledgment.
        for (anchor in listOf(
            "refreshAfterRestore(h)", "h.visuals.reload()", "h.loadFont()", "h.bars()",
            "h.reload()", "h.weather.start()", "h.controls.start()", "h.prepare()",
            "h.board.postInvalidateOnAnimation()", "previousLanguage", "h.language(current)",
            "h.recreate()"
        )) assertTrue("missing restore refresh behavior: $anchor", panel.contains(anchor))
        assertFalse("the legacy always-on result dialog must not be called", panel.contains("afterRestore("))
    }

    @Test
    fun backupHubAndTreeAreFullScreenKeypadDialogsWithAllKeys() {
        for (anchor in listOf(
            "internal class BackupHubDialog(private val host: Home)",
            "internal class BackupSelectDialog(",
            "internal class BackupResultDialog(",
            "internal fun showBackupResult(",
            "enum class Mode { EXPORT, RESTORE }",
            "BackupChoiceTree.build(available, BackupCatalog.groups)",
            "BackupSelectionState(available, tree, initial)",
            "BackupChoiceLabels.title(host, node)",
            "fun fieldName(host: Home, key: String)"
        )) assertTrue("missing dialog/model anchor: $anchor", backupDialogs.contains(anchor))

        // One full-screen KeypadDialog surface + SoftkeyBarView per screen, shared style/corners.
        assertEquals(3, Regex("object : KeypadDialog\\(host, keyConfig, host.p\\)").findAll(backupDialogs).count())
        assertTrue(backupDialogs.contains("SoftkeyBarView(host, host.p)"))
        assertTrue(backupDialogs.contains("dialog.bindSoftkeyBar(softBar)"))
        assertTrue(backupDialogs.contains("dialog.configureFullscreenWindow(style.surface)"))
        assertTrue(backupDialogs.contains("host.showDialogKeepingBars(dialog)"))
        assertTrue(backupDialogs.contains("dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)"))
        assertTrue(backupDialogs.contains("HardwareKeyController.Listener"))
        assertTrue(backupDialogs.contains("override fun onRepeatStep"))
        assertTrue(backupDialogs.contains("override fun onShortPress"))
        assertTrue(backupDialogs.contains("override fun onBackPressed"))
        assertTrue(backupDialogs.contains("dialog.keyController.barrier()"))
        assertTrue(backupDialogs.contains("dialog.keyController.repeatableKeys"))
        assertTrue(backupDialogs.contains("DialogFocus.blockDescendantFocus("))
        assertTrue("MD2 tonal row focus must replace the legacy pill", backupDialogs.contains("Md2RowFocus.apply("))
        assertFalse("legacy pill outline must be gone from backup dialogs", backupDialogs.contains("DialogFocus.applyRow("))
        assertTrue(backupDialogs.contains("scrollToSelected("))
        assertTrue(backupDialogs.contains("FOCUS_BLOCK_DESCENDANTS"))

        val sharedStyle = style
        assertTrue(sharedStyle.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(sharedStyle.contains("Md2RowFocus.apply(row, focused, surface, accent, density)"))
        assertTrue(sharedStyle.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(sharedStyle.contains("DialogCorners.radiusPx(home.p, density)"))
        assertTrue(sharedStyle.contains("InternalBackdropPolicy.resolveTokens(home.p, sysNight)"))
        assertTrue(sharedStyle.contains("DialogFocus.ensureContrast("))

        // Every physical route: D-pad, OK, Back, and the four softkeys.
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_LEFT_BOTTOM",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) assertTrue("missing key route: $key", backupDialogs.contains(key))

        // Tree operations wired: wrap move, expand/collapse, toggle, select all/invert/clear.
        for (anchor in listOf(
            "state.move(delta)", "state.toggle()", "state.expandRight()", "state.collapseLeft()",
            "state.selectAll()", "state.invert()", "state.clear()", "state.chosen()",
            "state.selectedCount"
        )) {
            assertTrue("missing selection operation: $anchor", backupDialogs.contains(anchor))
        }

        // Quick actions + confirm are mapped to the four softkeys.
        assertTrue(backupDialogs.contains("leftTop = host.getString(R.string.backup_all)"))
        assertTrue(backupDialogs.contains("leftBottom = host.getString(R.string.backup_invert)"))
        assertTrue(backupDialogs.contains("rightTop = host.getString(R.string.backup_clear)"))
        assertTrue(backupDialogs.contains("rightBottom = host.getString(confirmLabel)"))
        assertTrue(backupDialogs.contains("leftBottom = host.getString(R.string.z_back)"))
        assertTrue(backupDialogs.contains("rightBottom = host.getString(R.string.z_cancel)"))

        // Explicit confirmation screen; restore defaults to the safe Cancel option, export to Export.
        assertTrue(backupDialogs.contains("confirmIndex = if (mode == Mode.RESTORE) 0 else 1"))
        assertTrue(backupDialogs.contains("private fun attemptConfirm()"))
        assertTrue(backupDialogs.contains("switchTo(Screen.CONFIRM)"))
        assertTrue(backupDialogs.contains("if (confirmIndex != 1)"))
        assertTrue(backupDialogs.contains("dialog.dismiss()"))
        assertTrue(backupDialogs.contains("onConfirm(chosen)"))
        assertTrue(backupDialogs.contains("R.string.backup_none_selected"))
        assertTrue(backupDialogs.contains("host.toast(R.string.backup_none_selected)"))

        // Vector tri-state MD2 checkbox + flat +/- expand affordance, plus notes and summary strings.
        assertTrue("missing vector Md2CheckboxView", backupDialogs.contains("Md2CheckboxView("))
        for (glyph in listOf("\"+\"", "\"−\"")) {
            assertTrue("missing flat expand glyph $glyph", backupDialogs.contains(glyph))
        }
        for (glyph in listOf("\"▸\"", "\"▾\"")) {
            assertFalse("focus/expand arrow glyph must be gone: $glyph", backupDialogs.contains(glyph))
        }
        for (banned in listOf("\"✓\"", "\"○\"")) {
            assertFalse("fake Unicode checkbox glyph must be gone: $banned", backupDialogs.contains(banned))
        }
        for (key in listOf(
            "backup_center", "backup_export_entry", "backup_presets_title", "backup_select_title",
            "backup_restore_select_title", "backup_export_hint", "backup_restore_hint",
            "backup_sensitive", "backup_sensitive_short", "backup_system_wall_note",
            "backup_expand", "backup_collapse", "backup_export_confirm", "backup_restore_confirm",
            "backup_export_success", "backup_export_failed", "backup_import_invalid",
            "backup_restore_success", "backup_restore_failed", "backup_none_selected",
            "gui_s_023", "z_done", "z_cancel", "z_back", "z_unavailable", "z_locked",
            // Local backup list / actions / details / restore-confirm additions.
            "backup_local_section", "backup_local_create", "backup_local_create_hint",
            "backup_local_saved", "backup_local_empty", "backup_local_loading",
            "backup_local_section_io", "backup_local_import", "backup_local_section_presets",
            "backup_local_created", "backup_local_creating", "backup_local_create_failed",
            "backup_local_meta", "backup_local_invalid", "backup_local_invalid_hint",
            "backup_local_details", "backup_local_included", "backup_local_restore",
            "backup_local_restore_confirm", "backup_local_restore_warning", "backup_local_restore_do",
            "backup_local_export", "backup_local_delete", "backup_local_delete_confirm",
            "backup_local_delete_warning", "backup_local_deleted", "backup_local_delete_failed",
            "backup_local_restored_summary", "backup_local_files_count",
            "backup_local_restoring"
        )) {
            assertTrue("missing backup string reference $key",
                backupDialogs.contains("R.string.$key") || panel.contains("R.string.$key") ||
                    localDialog.contains("R.string.$key"))
        }

        // Local list must not be gated behind presets: the real manifest metadata path and the
        // safe app-private store are wired into the hub, and every row action exists.
        for (anchor in listOf(
            "BackupLocalStore.list(host)", "BackupLocalStore.create(host, host.p, privatePrefs)",
            "BackupArchive.restoreLocal(", "localBackupStartExport(host, entry.file)",
            "LocalBackupDetailsDialog(host, entry).show()", "LocalBackupActionsDialog(",
            "Md2RowFocus.apply(", "PanelMotion.applyInstant(dialog)"
        )) {
            assertTrue("missing local backup wiring: $anchor",
                backupDialogs.contains(anchor) || localDialog.contains(anchor) || panel.contains(anchor))
        }
        for (anchor in listOf(
            "internal class LocalBackupDetailsDialog(", "internal class LocalBackupActionsDialog(",
            "internal fun localBackupStartExport(", "BACKUP_LOCAL_EXPORT_REQUEST = 414",
            "backup_local_restore_confirm", "backup_local_delete_confirm", "backup_local_included"
        )) {
            assertTrue("missing local backup action surface: $anchor",
                localDialog.contains(anchor) || panel.contains(anchor) || backupDialogs.contains(anchor))
        }
        assertFalse("no legacy divider call may remain in backup dialogs", backupDialogs.contains("style.divider()"))
        assertFalse("no legacy divider call may remain in presets", presetDialog.contains("style.divider()"))

        // Keypad acknowledgment replaces the old touch result dialog.
        assertTrue(backupDialogs.contains("private fun acknowledge()"))
        assertTrue(backupDialogs.contains("onAcknowledged"))
        assertTrue(backupDialogs.contains("host.window.decorView.post { ack() }"))
        assertTrue(backupDialogs.contains("if (host.isFinishing || host.isDestroyed) return"))

        // Level metadata for the tree rows mirrors the legacy labels (sensitive leaves + field names).
        assertTrue(backupDialogs.contains("backup_sensitive_short"))
        for (field in listOf("widget_clock_pattern", "widget_clock_year_side", "clock_metrics_ring_width",
            "cal_offset_x", "v_dark_mode", "lock_screen_title")) {
            assertTrue("legacy field caption missing: $field", backupDialogs.contains(field))
        }
    }

    @Test
    fun presetsEntryIsKeypadFirstAndStorageSchemaIsUntouched() {
        val entry = presets.substringAfter("fun showPresets(h: Home)").substringBefore("\n}")
        assertTrue(entry.contains("PresetKeypadDialog(h).show()"))
        assertFalse("showPresets must not create a touch panel", entry.contains("Panel"))

        assertFalse("legacy touch preset body is gone", presets.contains("presetsBody"))

        // The whole persisted Presets API and JSON schema remain source-identical in shape.
        for (anchor in listOf(
            "internal object Presets",
            "data class Preset(val name: String, val time: Long, val values: JSONObject)",
            "fun read(p: SharedPreferences): List<Preset>",
            "fun save(p: SharedPreferences, name: String): Boolean",
            "fun delete(p: SharedPreferences, index: Int): Boolean",
            "fun apply(p: SharedPreferences, preset: Preset): Boolean",
            "private val groups = setOf(\"layout\", \"margins\", \"theme\", \"icons\", \"wallpaper\")",
            "private val excluded = setOf(\"local_presets\", \"readings\")",
            "\"local_presets\"",
            "\"name\"", "\"time\"", "\"values\"",
            "take(60)", "Backup.PRESET_LIMIT", "Backup.validatePresets(raw)",
            "Backup.decodeFields(values, false)", "Backup.fieldsJson(source)",
            "BackupCatalog.defaultValue(key)", "JSONObject().put(\"name\", clean)",
            ".put(\"time\", System.currentTimeMillis()).put(\"values\", snapshot(p))"
        )) assertTrue("missing preset storage contract: $anchor", presets.contains(anchor))
    }

    @Test
    fun presetScreenWiresListApplySaveDeleteAndKeypadNameEntry() {
        for (anchor in listOf(
            "internal class PresetKeypadDialog(private val host: Home)",
            "enum class Screen { LIST, ACTIONS, CONFIRM_DELETE, NAME }",
            "PresetNameEntry(host.getString(R.string.backup_preset_default_name, count + 1))",
            "PresetNameRules.issue(cleaned)",
            "nameEntry = PresetNameEntry(",
            "PresetNavModel.wrap(",
            "PresetNavModel.rowAfterSave(presets.size)",
            "PresetNavModel.rowAfterDelete(presetIndex, presets.size)",
            "SettingsHistory.recordCurrent(host)",
            "Presets.save(host.p, cleaned)",
            "Presets.read(host.p)",
            "Presets.apply(host.p, preset)",
            "Presets.delete(host.p, presetIndex)",
            "host.toast(R.string.backup_preset_applied)",
            "host.toast(R.string.backup_preset_saved)",
            "host.toast(R.string.z_failed)",
            "host.recreate()",
            "dialog.dismiss()",
            "confirmIndex = 0",
            "if (confirmIndex != 1)",
            "backup_preset_confirm_delete",
            "backup_preset_name_empty"
        )) assertTrue("missing preset behavior: $anchor", presetDialog.contains(anchor))

        // Same full-screen KeypadDialog + softkey + DialogFocus language as the backup screens.
        assertTrue(presetDialog.contains("object : KeypadDialog(host, keyConfig, host.p)"))
        assertTrue(presetDialog.contains("SoftkeyBarView(host, host.p)"))
        assertTrue(presetDialog.contains("dialog.bindSoftkeyBar(softBar)"))
        assertTrue(presetDialog.contains("dialog.configureFullscreenWindow(style.surface)"))
        assertTrue(presetDialog.contains("host.showDialogKeepingBars(dialog)"))
        assertTrue(presetDialog.contains("dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)"))
        assertTrue(presetDialog.contains("HardwareKeyController.Listener"))
        assertTrue(presetDialog.contains("override fun onRepeatStep"))
        assertTrue(presetDialog.contains("override fun onShortPress"))
        assertTrue(presetDialog.contains("override fun onBackPressed"))
        assertTrue(presetDialog.contains("dialog.keyController.barrier()"))
        assertTrue(presetDialog.contains("dialog.keyController.repeatableKeys"))
        assertTrue(presetDialog.contains("DialogFocus.blockDescendantFocus("))
        assertTrue("MD2 tonal row focus must replace the legacy pill", presetDialog.contains("Md2RowFocus.apply("))
        assertFalse("legacy pill outline must be gone from presets", presetDialog.contains("DialogFocus.applyRow("))
        assertTrue(presetDialog.contains("FOCUS_BLOCK_DESCENDANTS"))
        assertTrue(presetDialog.contains("scrollToSelected("))

        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_LEFT_BOTTOM",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM",
            "GarahoKey.STAR", "GarahoKey.POUND", "key.isDigit"
        )) assertTrue("missing preset key route: $key", presetDialog.contains(key))

        // Name entry has a full physical-keypad path: mode cycle, digits, caret, clear/delete.
        for (anchor in listOf(
            "entry.modeLabel", "entry.cursorLeft()", "entry.cursorRight()", "entry.step(-1)",
            "entry.step(1)", "entry.digit(key.digitValue)", "entry.delete()", "entry.clear()",
            "entry.cycleMode()", "entry.preview()", "entry.submit()"
        )) assertTrue("missing keypad text-entry route: $anchor", presetDialog.contains(anchor))

        // Mode label is shown in the softkey bar and the entry screen has apply/cancel hints.
        assertTrue(presetDialog.contains("leftTop = nameEntry?.modeLabel.orEmpty()"))
        for (key in listOf(
            "widget_clock_remove", "ce_soft_clear", "ce_soft_apply", "ce_soft_cancel",
            "garaho_motion_number_hint", "backup_preset_name", "backup_preset_save",
            "backup_preset_delete", "backup_preset_empty", "backup_preset_range",
            "backup_preset_apply_hint", "backup_preset_default_name",
            "backup_preset_saved", "backup_preset_applied", "backup_preset_confirm_delete",
            "backup_preset_name_empty", "v_apply", "gui_s_023", "z_done", "z_back", "z_cancel"
        )) assertTrue("missing preset string reference $key", presetDialog.contains("R.string.$key"))

        // Delete confirmation's first row is Cancel; focus starts there and Delete is index 1.
        val cancelRow = presetDialog.indexOf("addFocusRow(host.getString(R.string.z_cancel), null, null)")
        val deleteRow = presetDialog.indexOf("addFocusRow(host.getString(R.string.backup_preset_delete), null, null)")
        assertTrue("cancel row must exist", cancelRow >= 0)
        assertTrue("delete row must exist", deleteRow > cancelRow)

        // Apply must not record SettingsHistory; save records exactly once (legacy behavior).
        assertEquals(1, Regex("SettingsHistory\\.recordCurrent\\(host\\)").findAll(presetDialog).count())

        // The pure model reuses the tested phone-keypad text state machine (no IME/EditText).
        assertTrue(presetModel.contains("WeatherKeypadTextModel(PresetNameRules.clean(initial), maxLength)"))
        assertTrue(presetModel.contains("fun clean(raw: String): String = raw.trim().take(MAX_LENGTH)"))
        assertTrue(presetModel.contains("fun issue(raw: String): PresetNameIssue?"))
        assertTrue(presetModel.contains("fun rowAfterDelete(deletedIndex: Int, remaining: Int): Int"))
        assertTrue(presetModel.contains("fun rowAfterSave(newCount: Int): Int"))
        assertFalse("pure models must stay Android-free", backupModel.contains("import android."))
        assertFalse("pure models must stay Android-free", presetModel.contains("import android."))
    }

    @Test
    fun noLegacyTouchUiOrPlaceholderTextRemainsInTheRewrittenFlow() {
        for (source in rewrittenSources) {
            for (token in listOf(
                "AlertDialog", "AppCompatCheckBox", "CheckBox", "EditText", "InputFilter",
                "RippleDrawableCompat", "BackupTreeDialog", "setOnClickListener", "Panel(",
                "Toast.makeText", "TODO", "FIXME", "Spinner", "SeekBar", "ValueAnimator"
            )) {
                assertFalse("legacy/forbidden token '$token' remains in rewritten flow", source.contains(token))
            }
            assertFalse("hard-coded CJK copy in $source", Regex("[\\u4e00-\\u9fff]").containsMatchIn(source))
        }
        // No raw enum `.name` leaks in the backup tree text (the preset data class legitimately
        // exposes `preset.name`, so that file is checked by its localized resource labels).
        assertFalse(Regex("\\.name\\b").containsMatchIn(backupDialogs))
        assertFalse(Regex("\\.name\\b").containsMatchIn(backupModel))
    }

    // ------------------------------------------------------------------ resources

    @Test
    fun everyReferencedStringExistsInAllFourteenLocales() {
        val refs = linkedSetOf<String>()
        for (source in rewrittenSources) {
            Regex("R\\.string\\.([A-Za-z0-9_]+)").findAll(source).forEach { refs += it.groupValues[1] }
        }
        assertTrue("expected a substantial reused string set, got ${refs.size}", refs.size > 70)

        val missingByLocale = linkedMapOf<String, List<String>>()
        for (locale in allLocales) {
            val dir = KeypadBackupTestFiles.file("src/main/res/$locale/backup.xml").parentFile!!
            val names = HashSet<String>()
            dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { f ->
                Regex("<string name=\"([^\"]+)\"").findAll(f.readText()).forEach { names += it.groupValues[1] }
            }
            val missing = refs.filter { it !in names }.sorted()
            if (missing.isNotEmpty()) missingByLocale[locale] = missing
        }
        assertEquals("every reused string must exist in all 14 locales (no locale edits)", emptyMap<String, List<String>>(), missingByLocale)
    }

    @Test
    fun reusedBackupSummaryFormatsArePassedTheMatchingArgumentCounts() {
        // Format specifiers in the existing backup.xml strings still match our call sites.
        val xml = KeypadBackupTestFiles.file("src/main/res/values/backup.xml").readText()
        fun formats(name: String): List<String> =
            Regex("<string name=\"$name\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.get(1)
                ?.let { value -> Regex("%\\d+\\$[a-zA-Z]").findAll(value).map { it.value }.sorted().toList() }
                ?: emptyList()
        assertEquals(listOf("%1\$d", "%2\$d"), formats("backup_selected_count"))
        assertEquals(listOf("%1\$d", "%2\$d", "%3\$s"), formats("backup_export_summary"))
        assertEquals(listOf("%1\$d", "%2\$d", "%3\$s"), formats("backup_restore_summary"))
        assertEquals(listOf("%1\$d"), formats("backup_preset_default_name"))
        assertEquals(listOf("%1\$s"), formats("backup_preset_confirm_delete"))

        assertTrue(backupDialogs.contains("host.getString(R.string.backup_selected_count, state.selectedCount, state.available.size)"))
        assertTrue(panel.contains("h.getString(R.string.backup_export_summary, exported.fields, exported.files, groups)"))
        assertTrue(panel.contains("h.getString(R.string.backup_restore_summary, restored.fields, restored.files, groups)"))
        assertTrue(presetDialog.contains("host.getString(R.string.backup_preset_default_name, count + 1)"))
        assertTrue(presetDialog.contains("host.getString(R.string.backup_preset_confirm_delete, preset.name)"))
    }
}

/** Locates sources/resources whether Gradle starts tests from Main/app, Main or the workspace. */
private object KeypadBackupTestFiles {
    fun file(relativeToMain: String): File {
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
