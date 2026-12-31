package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Source/resource contracts for the arbitrary physical-key recorder.
 *
 * Locks: full-screen MD2 chrome with UiAccent + 16dp keyline + 22sp title + PanelMotion
 * applyInstant; real KeyEvent capture at dispatch level before KeyController; capture of
 * keyCode/scanCode/metaState/repeatCount; touch rows + SoftkeyBar taps; staged persistence;
 * and 14-locale string parity for the new `garaho_key_recorder.xml` files.
 */
class KeyRecorderContractTest {
    private val appDir: File by lazy {
        listOf(File("app"), File(".")).map { it.absoluteFile }
            .firstOrNull { File(it, "src/main/java").isDirectory }
            ?: error("Could not locate app module from ${File(".").absolutePath}")
    }
    private val javaDir = File(appDir, "src/main/java")
    private val resDir = File(appDir, "src/main/res")

    private fun src(rel: String): String = File(javaDir, rel).readText()
    private fun dialogSource(): String = src("zes/grh/garaho/KeyRecorderDialog.kt")
    private fun modelSource(): String = src("zes/grh/core/input/KeyRecorderModel.kt")

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de",
        "values-es", "values-fr", "values-ru", "values-vi"
    )

    private fun parseStrings(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            out[el.getAttribute("name")] = el.textContent
        }
        return out
    }

    @Test fun recorderDialogIsAFullscreenMd2PageWithInstantMotion() {
        val s = dialogSource()
        for (token in listOf(
            "class KeyRecorderDialog(",
            "KeypadDialog(activity, keyConfig, prefs)",
            "configureFullscreenWindow(surfaceColor)",
            "PanelMotion.applyInstant(dialog)",
            "dialog.window?.setWindowAnimations(0)",
            "UiAccent.forSurface(prefs, surfaceColor)",
            "FullscreenDialogChrome.title(",
            "FullscreenDialogChrome.bindSoftkeyTaps(dialog, softBar)",
            "dialog.bindSoftkeyBar(softBar)",
            "dialog.syncSoftkeys(SoftkeyScene.EDITOR, labels)",
            "SoftkeyBarView(activity, prefs)",
            "setCanceledOnTouchOutside(false)",
            "returnHomeAction = { cancelAndClose() }"
        )) {
            assertTrue("KeyRecorderDialog missing '$token'", s.contains(token))
        }
        // 16dp keyline and 48dp rows / 24sp live badge.
        assertTrue("must use the 16dp content keyline", s.contains("setPadding(dp(16)"))
        assertTrue("action rows must be at least 48dp tall", s.contains("minimumHeight = dp(48)"))
        assertTrue("live key badge must be prominent", s.contains("textSize = 24f"))
        assertTrue("uses the shared section typography", s.contains("UiTypography.SECTION_SP"))
        // No floating/card dialog leftovers and no animation override.
        assertFalse(s.contains("AlertDialog"))
        assertFalse(s.contains("PanelMotion.apply(dialog"))
    }

    @Test fun captureRunsAtDispatchLevelBeforeTheKeyControllerAndUsesRealEventFields() {
        val s = dialogSource()
        assertTrue("must install the dispatch-level raw interceptor", s.contains("dialog.rawKeyInterceptor = { event -> handleRawKey(event) }"))
        assertTrue("must consume ACTION_DOWN", s.contains("event.action == KeyEvent.ACTION_DOWN"))
        assertTrue("must consume ACTION_UP", s.contains("event.action == KeyEvent.ACTION_UP"))
        assertTrue("must read the real keyCode", s.contains("event.keyCode"))
        assertTrue("must read the real scanCode", s.contains("event.scanCode"))
        assertTrue("must read the real metaState", s.contains("event.metaState"))
        assertTrue("must ignore auto-repeat as a fresh binding", s.contains("event.repeatCount > 0"))
        assertTrue("must track downTime for residual swallowing", s.contains("downTime"))
        assertTrue("must install a KeyEvent capture barrier", s.contains("dialog.keyController.barrier()"))
        assertTrue("Back is handled without dismissing while capturing", s.contains("abortCaptureFromBack()"))
        assertTrue(
            "long-press recording threshold must match the live KeyConfig timing used by the controller",
            s.contains("longPressMs = keyConfig.longPressMs.toLong()")
        )

        // KeypadDialog.dispatchKeyEvent invokes rawKeyInterceptor BEFORE the HardwareKeyController
        // (and before super.dispatchKeyEvent, i.e. before any View/IME handling).
        val base = src("zes/grh/core/keypad/KeypadDialog.kt")
        val rawIdx = base.indexOf("rawKeyInterceptor?.let")
        val ctrlIdx = base.indexOf("keyController.dispatch(event)")
        val superIdx = base.indexOf("super.dispatchKeyEvent(event)")
        assertTrue("rawKeyInterceptor hook missing from KeypadDialog", rawIdx > 0)
        assertTrue("keyController.dispatch missing from KeypadDialog", ctrlIdx > rawIdx)
        assertTrue("super.dispatchKeyEvent must stay after the raw interceptor", superIdx > rawIdx)
        assertTrue("hang-up is still handled by GlobalHomeNavigator before the interceptor",
            base.indexOf("GlobalHomeNavigator.handleHangupKey(event)") in 1 until rawIdx)
    }

    @Test fun touchAndPhysicalKeypadShareTheSameActions() {
        val s = dialogSource()
        assertTrue("rows must be touch-clickable", s.contains("setOnClickListener"))
        assertTrue("softkey bar taps must route through the controller", s.contains("FullscreenDialogChrome.bindSoftkeyTaps(dialog, softBar)"))
        assertTrue("D-pad up/down moves selection", s.contains("GarahoKey.DPAD_UP ->") && s.contains("GarahoKey.DPAD_DOWN ->"))
        assertTrue("OK activates the focused action", s.contains("GarahoKey.OK -> runSelectedAction()"))
        assertTrue("Back cancels edit", s.contains("GarahoKey.BACK -> cancelAndClose()"))
        assertTrue("capture offers a touch cancel row", s.contains("key_recorder_action_abort") && s.contains("abortCapture()"))
        assertTrue("softkey centre records", s.contains("key_recorder_soft_record"))
        assertTrue("softkey right saves", s.contains("saveFromSoftkey()"))
        assertTrue("capture auto-cancels on softkeys", s.contains("GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> abortCapture()"))
        assertTrue("handle system Back", s.contains("override fun onBackPressed()"))
        assertTrue("no uncommitted persistence on dismiss", s.contains("onFinished?.invoke(model.saved)"))
    }

    @Test fun dialogOnlyPersistsOnSaveAndUsesThePureModel() {
        val s = dialogSource()
        assertTrue(s.contains("KeyRecorderModel("))
        assertTrue(s.contains("KeyRecorderStore.readOverrides(prefs)"))
        assertTrue(s.contains("KeyRecorderStore.saveOverrides(prefs, model.draftOverrides)"))
        assertTrue(s.contains("KeyRecorderPhase.CAPTURE"))
        assertTrue(s.contains("KeyRecorderPhase.EDIT"))
        // Cancel / dismiss must never write.
        val saveIdx = s.indexOf("KeyRecorderStore.saveOverrides")
        assertTrue(saveIdx > 0)
        assertFalse("dialog must not write prefs anywhere except the SAVE branch",
            s.split("KeyRecorderStore.saveOverrides").size - 1 > 1)
        // Model stays Android-UI-free: only SharedPreferences + KeyEvent constants.
        val m = modelSource()
        assertFalse(m.contains("android.view.View"))
        assertFalse(m.contains("android.widget"))
        assertFalse(m.contains("android.app.Activity"))
        assertFalse(m.contains("android.graphics"))
    }

    @Test fun modelProvidesEveryRequiredRecordingAndConflictCapability() {
        val m = modelSource()
        for (token in listOf(
            "data class KeyBinding(",
            "val keyCode: Int",
            "val scanCode: Int",
            "val metaState: Int",
            "val longPress: Boolean",
            "object KeyBindingCodec",
            "fun encode(",
            "fun decode(",
            "enum class KeyRecorderSlot",
            "object KeyRecorderStore",
            "PREF_KEYS",
            "KeyRecorderSlot.SOFT_LEFT", "KeyRecorderSlot.SOFT_RIGHT", "KeyRecorderSlot.CONFIRM",
            "KeyRecorderSlot.UP", "KeyRecorderSlot.DOWN", "KeyRecorderSlot.LEFT", "KeyRecorderSlot.RIGHT",
            "remapActive(preset: DevicePreset)",
            "forPreset(",
            "CONFLICT_OTHER_SLOT",
            "CONFLICT_SINGLE_KEY_NAV",
            "REJECTED_RESERVED",
            "SAME_AS_CURRENT",
            "KeyRecorderAction.CLEAR",
            "KeyRecorderAction.RESET_PRESET",
            "KeyRecorderAction.SAVE",
            "KeyRecorderAction.CANCEL",
            "fun onHold(",
            "fun abortCapture(",
            "fun saveAndClose(",
            "fun cancelAndClose(",
            "object KeyRecorderDispatch",
            "fun resolveOverride(",
            "fun hasLongPressBinding("
        )) {
            assertTrue("KeyRecorderModel missing '$token'", m.contains(token))
        }
        // The old candidate picker list is explicitly NOT the model's source of truth.
        assertFalse(m.contains("DeviceInputChoices"))
        // No placeholder markers in the new sources.
        assertFalse(m.contains("TODO") || m.contains("FIXME"))
        assertFalse(dialogSource().contains("TODO") || dialogSource().contains("FIXME"))
    }

    @Test fun newPreferenceKeysAreDocumentedAndDoNotAlterExistingDeviceProfilesKeys() {
        val s = modelSource()
        assertTrue(s.contains("const val KEY_RECORDER_BINDING_PREFIX: String = \"device.remap.binding.\""))
        // The existing legacy Int remap keys are reused through DeviceInputConfig constants.
        for (token in listOf(
            "DeviceInputConfig.KEY_REMAP_SOFT_LEFT", "DeviceInputConfig.KEY_REMAP_SOFT_RIGHT",
            "DeviceInputConfig.KEY_REMAP_CONFIRM", "DeviceInputConfig.KEY_REMAP_UP",
            "DeviceInputConfig.KEY_REMAP_DOWN", "DeviceInputConfig.KEY_REMAP_LEFT",
            "DeviceInputConfig.KEY_REMAP_RIGHT"
        )) {
            assertTrue("slot map must reference $token", s.contains(token))
        }
        // And the model source does not edit DeviceProfiles' policy in place.
        val profiles = src("zes/grh/core/input/DeviceProfiles.kt")
        assertFalse(profiles.contains("KeyRecorderModel"))
        assertFalse(profiles.contains("key_recorder"))
    }

    @Test fun all14LocaleRecorderFilesExistWithParityAndNoEnglishLeaks() {
        val baseFile = File(resDir, "values/garaho_key_recorder.xml")
        assertTrue("missing $baseFile", baseFile.isFile)
        val base = parseStrings(baseFile)
        assertTrue("recorder strings should cover the full page", base.size >= 30)
        val fmt = Regex("""%(?:\d+\$)?[sd]""")
        for (loc in locales) {
            val file = File(resDir, "$loc/garaho_key_recorder.xml")
            assertTrue("missing recorder strings for $loc", file.isFile)
            val map = parseStrings(file)
            assertEquals("key set mismatch for $loc", base.keys, map.keys)
            for ((key, value) in map) assertTrue("blank $loc/$key", value.isNotBlank())
            for ((key, en) in base) {
                val expected = fmt.findAll(en).map { it.value }.sorted().toList()
                val actual = fmt.findAll(map[key] ?: "").map { it.value }.sorted().toList()
                assertEquals("format mismatch $loc/$key", expected, actual)
            }
        }
        // Every key_recorder_* resource referenced by the dialog must exist in base and all locales.
        val used = Regex("""R\.string\.(key_recorder_[a-z0-9_]+)""")
            .findAll(dialogSource()).map { it.groupValues[1] }.toSet()
        assertTrue("dialog should use recorder resources", used.size >= 20)
        for (key in used) {
            assertTrue("missing string resource $key", base.containsKey(key))
            for (loc in locales) {
                assertTrue("locale $loc missing $key", parseStrings(File(resDir, "$loc/garaho_key_recorder.xml")).containsKey(key))
            }
        }
    }

    @Test fun newStringsDoNotLeakVerbatimEnglishIntoAsianLocales() {
        val en = parseStrings(File(resDir, "values/garaho_key_recorder.xml"))
        val asciiWord = Regex("[A-Za-z]{3,}")
        for (loc in listOf("values-ja", "values-ko", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parseStrings(File(resDir, "$loc/garaho_key_recorder.xml"))
            val leaks = map.filter { (k, v) -> v == en[k] && asciiWord.containsMatchIn(v) }.keys
            assertTrue("$loc has verbatim English leaks: $leaks", leaks.isEmpty())
        }
    }
}
