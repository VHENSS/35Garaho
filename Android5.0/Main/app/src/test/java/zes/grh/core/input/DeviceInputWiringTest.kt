package zes.grh.core.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-contract wiring audit: the model is only useful if the Home coordinator, every
 * KeypadDialog and the Settings "按键与底栏" page actually reference it, and if the gesture prefs
 * are in the backup catalogue. Locks the real hooks tested by DeviceInputDispatchTest/Backup.
 */
class DeviceInputWiringTest {
    private val javaDir: File by lazy {
        listOf(File("app/src/main/java"), File("src/main/java")).first { it.isDirectory }
    }

    private fun src(rel: String): String = File(javaDir, rel).readText()

    @Test fun homeCoordinatorWiresPresetDetectionLayerAndLongPressQuickMenu() {
        val s = src("zes/grh/garaho/GarahoHomeCoordinator.kt")
        assertTrue(s.contains("DeviceInputConfig.ensureDetected(home.p, DevicePresetDetector.detectFor(home))"))
        assertTrue(s.contains("keyController.deviceInput = DeviceInputLayer(deviceInputConfig)"))
        assertTrue(s.contains("TextInputFocus.isEditing(home.currentFocus)"))
        assertTrue(s.contains("deviceInputConfig.preset.usesSoftkeySubstitutes"))
        assertTrue(s.contains("deviceInputConfig.longPressOkMenu"))
        assertTrue(s.contains("openQuickHomeMenu()"))
        // The 5-key learning dialog now receives the MD2 accent (Cobalt), not home.accent.
        val block = s.substringAfter("override fun onOpenKeyLearning(start: GarahoKey?)")
            .substringBefore("override fun onIconCacheAction")
        assertTrue(block.contains("accentColor = md2Accent()"))
        assertFalse(block.contains("accentColor = home.accent"))
    }

    @Test fun everyKeypadDialogGetsTheDeviceLayerWithTheTextFocusGuard() {
        val s = src("zes/grh/core/keypad/KeypadDialog.kt")
        assertTrue(s.contains("deviceInput = DeviceInputLayer(DeviceInputConfig(prefs))"))
        assertTrue(s.contains("TextInputFocus.isEditing(this@KeypadDialog.window?.currentFocus)"))
    }

    @Test fun settingsKeysPageExposesPresetRemapAndSingleKeyNavigationRows() {
        val model = src("zes/grh/garaho/SettingsModel.kt")
        val screen = src("zes/grh/garaho/GarahoSettingsScreen.kt")
        val expected = listOf(
            "sec_keys_device", "device_preset",
            "device_remap_soft_left", "device_remap_soft_right", "device_remap_confirm",
            "device_remap_up", "device_remap_down", "device_remap_left", "device_remap_right",
            "device_long_ok_menu", "device_single_key_nav", "device_nav_layout", "device_reset"
        )
        for (id in expected) assertTrue("SettingsModel missing $id", model.contains("\"$id\""))
        for (id in expected.drop(1)) assertTrue("SettingsScreen missing builder for $id", screen.contains("\"$id\""))
        assertTrue(screen.contains("DeviceInputConfig(prefs)"))
        assertTrue(screen.contains("deviceInput.resetMappings()"))
        assertTrue(screen.contains("DevicePreset.values()"))
        // The seven remap rows now open the arbitrary press-any-key recorder (no fixed picker).
        assertFalse("old keyCode candidate list must be gone", screen.contains("DeviceInputChoices"))
        assertFalse("old remapRow helper must be gone", screen.contains("fun remapRow("))
        assertTrue(screen.contains("fun recorderRow(rowId: String, title: String, slot: KeyRecorderSlot)"))
        assertTrue(screen.contains("KeyRecorderDialog("))
        assertTrue(screen.contains("slot = slot,"))
        for (slot in listOf("SOFT_LEFT", "SOFT_RIGHT", "CONFIRM", "UP", "DOWN", "LEFT", "RIGHT")) {
            assertTrue(screen.contains("KeyRecorderSlot.$slot"))
        }
        assertTrue(screen.contains("KeyRecorderStore.readOverride(prefs, slot)"))
        assertTrue(screen.contains("KeyRecorderDefaults.slotDefault(slot)"))
        assertTrue(screen.contains("KeyRecorderText.bindingLabel(activity, binding)"))
        assertTrue(screen.contains("dialog.keyController.barrier()"))
        assertTrue(screen.contains("refreshValuesOnly()"))
        assertTrue(screen.contains("KeyRecorderStore.resetPreset(prefs)"))
        // The keys page holds the new block between the mapping and learning sections.
        val keysIdx = model.indexOf("private val keys: PageDef")
        val blockIdx = model.indexOf("sec_keys_device", keysIdx)
        assertTrue(blockIdx > keysIdx)
        assertTrue(model.indexOf("sec_keys_learn", blockIdx) > blockIdx)
    }

    @Test fun recorderBindingsAreWiredIntoTheInputLayerAndController() {
        val profiles = src("zes/grh/core/input/DeviceProfiles.kt")
        assertTrue(profiles.contains("fun remapOverrides(): Map<KeyRecorderSlot, KeyBinding>"))
        assertTrue(profiles.contains("fun map(keyCode: Int, metaState: Int, scanCode: Int = 0): GarahoKey?"))
        assertTrue(profiles.contains("fun mapLongPress(keyCode: Int, metaState: Int, scanCode: Int = 0): GarahoKey?"))
        assertTrue(profiles.contains("KeyRecorderDispatch.resolveOverride("))
        assertTrue(profiles.contains("+ KeyRecorderStore.PREF_KEYS"))
        assertTrue(profiles.contains("KeyRecorderStore.resetPreset(prefs)"))

        val controller = src("zes/grh/core/keypad/HardwareKeyController.kt")
        assertTrue(controller.contains("layer.map(keyCode, metaState, scanCode)"))
        assertTrue(controller.contains("layer.mapLongPress(keyCode, metaState, scanCode)"))
        assertTrue(controller.contains("longLogicalOverride: GarahoKey? = null"))
        assertTrue(controller.contains("val recordedLong = longLogicalOverride"))
        assertTrue(controller.contains("recordedLong != null"))
    }

    @Test fun gestureAndDevicePrefsAreInTheBackupCatalogueAndCodec() {
        val catalog = src("zes/grh/ui/launcher/BackupCatalog.kt")
        val backup = src("zes/grh/ui/launcher/Backup.kt")
        for (k in DeviceInputConfig.ALL_KEYS) {
            assertTrue("BackupCatalog missing $k", catalog.contains("\"$k\""))
            assertTrue("Backup missing $k", backup.contains("\"$k\""))
        }
        for (k in listOf("gesture.homeTouch", "gesture.swipeDownTarget", "gesture.longPressMenu",
            "gesture.doubleTap", "gesture.hideBarOnHomeTouch")) {
            assertTrue("BackupCatalog missing $k", catalog.contains("\"$k\""))
            assertTrue("Backup missing $k", backup.contains("\"$k\""))
        }
    }

    @Test fun settingsResourcesForNewRowsAreNotInTheSettingsV2File() {
        // Kept in a dedicated 14-language file; SettingsResourcesTest scans only settings_v2_*.
        val base = File(javaDir.parentFile, "res/values/garaho_device_input.xml")
        assertTrue(base.isFile)
        val text = base.readText()
        assertTrue(text.contains("device_input_section"))
        assertTrue(text.contains("device_input_preset_qwerty_plain"))
        assertTrue(text.contains("device_input_key_default"))
    }
}
