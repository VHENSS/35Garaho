package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `* / #` two-layer shortcuts are hidden from every UI entry and factory-OFF by default.
 * Legacy pref groups and KeyConfig data stay readable for .vhlbackup compatibility.
 */
class TwoLayerShortcutHiddenTest {
    private fun source(rel: String): String {
        var dir = File("").absoluteFile
        while (!File(dir, "app/src/main/java/zes/grh").isDirectory) {
            dir = dir.parentFile ?: error("Main root not found from ${File("").absolutePath}")
        }
        return File(dir, "app/src/main/java/zes/grh/$rel").readText()
    }

    @Test fun twoLayerShortcutsAreFactoryOffAndAllEntryPointsHidden() {
        assertFalse("two-layer factory switch must be OFF", FactoryDefaults.TWO_LAYER_SHORTCUTS_ENABLED)

        assertNull(SettingsModel.page("twolayer_g1"))
        assertNull(SettingsModel.page("twolayer_g2"))
        val keysIds = SettingsModel.page("keys")!!.nodes.map { it.id }
        assertFalse("key_two_layer_g1" in keysIds)
        assertFalse("key_two_layer_g2" in keysIds)
        assertFalse("key_two_layer_timeout" in keysIds)
        assertFalse("sec_keys_twolayer" in keysIds)
        for (page in SettingsModel.dataPages) {
            assertFalse(page.id.startsWith("twolayer_"))
            assertFalse(page.nodes.any { it.id.startsWith("key_g1_") || it.id.startsWith("key_g2_") })
        }

        val coordinator = source("garaho/GarahoHomeCoordinator.kt")
        assertTrue("runtime must be gated by factory-off constant", coordinator.contains("FactoryDefaults.TWO_LAYER_SHORTCUTS_ENABLED"))
        assertFalse("app context menu bind entry removed", coordinator.contains("gui_s_087"))
        assertFalse("bind-slot dialog removed", coordinator.contains("openBindSlotDialog("))

        val settings = source("garaho/GarahoSettingsScreen.kt")
        assertFalse("two-layer settings row builder removed", settings.contains("key_two_layer_g1"))
        assertFalse("two-layer slot builder removed", settings.contains("key_g1_0"))
        assertFalse("twolayer reset branch removed", settings.contains("\"twolayer_g1\" ->"))
    }
}
