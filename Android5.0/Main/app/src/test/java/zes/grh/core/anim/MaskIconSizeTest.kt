package zes.grh.core.anim

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import zes.grh.garaho.SettingsModel
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupArchive
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.ui.launcher.BackupParts

class MaskIconSizeTest {
    private val home = SettingsRepository.HOME_MASK_ICON
    private val drawer = SettingsRepository.DRAWER_MASK_ICON

    @Test fun inheritedSizeBecomesIndependentOnFirstEditInEitherOrder() {
        for (drawerFirst in listOf(true, false)) {
            val prefs = MotionDialogMemoryPrefs()
            assertEquals(64, MotionSpec(prefs).maskIconSizeFor(true))
            prefs.values[home] = 76
            val before = MotionSpec(prefs)
            assertEquals(76, before.maskIconSizeFor(true))
            assertEquals(76, before.maskIconSizeFor(false))
            SettingsRepository.setMaskIconSize(prefs, drawerFirst, 10)
            val after = MotionSpec(prefs)
            assertEquals(32, after.maskIconSizeFor(drawerFirst))
            assertEquals(76, after.maskIconSizeFor(!drawerFirst))
            SettingsRepository.setMaskIconSize(prefs, !drawerFirst, 999)
            assertEquals(128, MotionSpec(prefs).maskIconSizeFor(!drawerFirst))
            assertEquals(32, MotionSpec(prefs).maskIconSizeFor(drawerFirst))
        }
    }

    @Test fun detailedEditorRetainsIndependentValuesAndSharedMaskTiming() {
        val prefs = MotionDialogMemoryPrefs()
        val model = MotionListModel(MotionValues(maskIconSizeDp = 80, maskDurationMs = 300))
        assertTrue(model.select(MotionRowId.DRAWER_MASK_ICON_SIZE))
        assertTrue(model.adjust(1))
        assertEquals(82, model.values.drawerMaskIconSizeDp)
        assertEquals(80, model.values.maskIconSizeDp)
        assertTrue(model.setNumber(MotionRowId.DRAWER_MASK_ICON_SIZE, 45))
        assertFalse(model.setNumber(MotionRowId.DRAWER_MASK_ICON_SIZE, 129))
        persistMotionValues(MotionSpec(prefs), prefs, model.values)
        val spec = MotionSpec(prefs)
        assertEquals(80, spec.maskIconSizeFor(false))
        assertEquals(45, spec.maskIconSizeFor(true))
        assertEquals(300, spec.maskDurationMs)
        val rows = SettingsModel.page("motion")!!.nodes.map { it.id }
        val header = rows.indexOf("sec_global_mask")
        assertTrue(header > rows.indexOf("nonhome_close_anim"))
        assertEquals(listOf("home_mask_icon_size", "drawer_mask_icon_size", "mask_exit_style",
            "mask_exit_duration", "mask_exit_status"), rows.subList(header + 1, header + 6))
    }

    @Test fun oldAndNewArchivesRestoreBothSlotsWithoutChangingUnrelatedOptions() {
        val prefs = MotionDialogMemoryPrefs()
        prefs.values[home] = 52
        val selected = BackupCatalog.leaves.filterValues { home in it.keys }.keys
        assertTrue(selected.isNotEmpty())
        assertEquals(52, BackupCatalog.collectDesktop(prefs, selected)[drawer])
        prefs.values[drawer] = 90
        val saved = BackupCatalog.collectDesktop(prefs, selected)
        val groups = BackupArchive.payloadJson(Backup.fieldsJson(saved), saved.keys).second
        val data = Backup.decodeFields(groups.getJSONObject("motion"))
        assertEquals(52, data[home])
        assertEquals(90, data[drawer])
        val oldFields = JSONObject().put(home, 41)
        val oldData = Backup.decodeFields(oldFields)
        Backup.expandLegacyMotion(oldFields)
        assertEquals(41, oldFields.getInt(drawer))
        assertEquals(oldData, Backup.decodeFields(oldFields))
        assertEquals(41, BackupParts.merge(prefs, oldData, selected, JSONObject())[drawer])
        assertEquals(41, Backup.decode(Backup.encode(mapOf("tiles" to "[]", home to 41)))[drawer])
        assertFalse(Backup.decodeFields(JSONObject().put("motion.maskDurationMs", 300)).containsKey(drawer))
    }
}
