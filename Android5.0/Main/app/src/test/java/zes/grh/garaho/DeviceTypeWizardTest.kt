package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Source + resource contracts for the setup wizard's 6-value phone-type classification.
 *
 * The pure policy matrix lives in core/input/DeviceTypeTest; this test pins the wizard wiring:
 *  - the keys step reads DeviceType/DeviceCapabilities and renders rows from the single
 *    DeviceTypePolicy.visibility matrix;
 *  - picking a type auto-applies it and rebuilds the page; CUSTOM only stores the category;
 *  - every conditional row is guarded by the matching visibility flag;
 *  - the old raw preset picker and all previous wizard capabilities stay reachable (CUSTOM);
 *  - the 13 new copy keys exist in all 14 locales with no English / Simplified leaks.
 */
class DeviceTypeWizardTest {
    private fun locate(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain), File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"), File(dir, "Main/app/$relativeToMain")
            )) if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun src(relativeToMain: String): String = locate(relativeToMain).readText()

    private val dialogPath = "src/main/java/zes/grh/garaho/SetupWizardDialog.kt"
    private val modelPath = "src/main/java/zes/grh/garaho/SetupWizardModel.kt"
    private val typePath = "src/main/java/zes/grh/core/input/DeviceType.kt"
    private val resRoot: File by lazy { locate("src/main/res/values/garaho_device_type.xml").parentFile!!.parentFile!! }

    private fun parse(file: File): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val out = linkedMapOf<String, String>()
        for (i in 0 until root.childNodes.length) {
            val n = root.childNodes.item(i)
            if (n.nodeName == "string") {
                out[n.attributes.getNamedItem("name").nodeValue] = n.textContent.orEmpty()
            }
        }
        return out
    }

    private val expectedKeys = linkedSetOf(
        "device_type_title", "device_type_summary", "device_type_custom_summary",
        "device_type_garaho_flip", "device_type_keypad_t9_soft", "device_type_keypad_t9_no_soft",
        "device_type_qwerty_dpad", "device_type_qwerty_no_dpad", "device_type_custom",
        "device_type_section_qwerty", "device_type_section_touch",
        "device_type_touchpad", "device_type_touch_gestures"
    )

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr",
        "values-ru", "values-vi", "values-mn", "values-ug"
    )

    // ------------------------------------------------------------ wizard wiring

    @Test fun keysStepUsesTheSingleDeviceTypePolicyApi() {
        val s = src(dialogPath)
        for (token in listOf(
            "DeviceTypePolicy.read(prefs)",
            "DeviceCapabilities.detect(activity)",
            "DeviceTypePolicy.visibility(type, caps)",
            "DeviceTypePolicy.apply(prefs, chosen, DeviceCapabilities.detect(activity))",
            "DeviceTypePolicy.migrate(prefs)",
            "DeviceType.values().toList()",
            "openDeviceTypePicker()",
            "if (vis.legacyPresetRow)",
            "if (vis.softkeyRows)",
            "if (vis.qwertyRows)",
            "if (vis.singleKeyNavRow)",
            "if (vis.touchpadRow)",
            "if (vis.touchGestureRow)"
        )) assertTrue("missing device-type wiring: $token", s.contains(token))

        // The old eight-category prototype must be gone from the wizard source.
        assertFalse("old PhoneCategory enum leaked", s.contains("PhoneCategory"))
        assertFalse("old phone_category key leaked", s.contains("phone_category"))

        // Selecting a type must apply the policy before rebuilding the page, and resync the
        // cached SoftkeyConfig.mode used by the softkey layout row.
        val applyBlock = s.substringAfter("DeviceTypePolicy.apply(prefs, chosen, DeviceCapabilities.detect(activity))")
            .substringBefore(").show()")
        assertTrue("apply is followed by softkey sync", applyBlock.contains("softkeyConfig.mode = SoftkeyMode.fromId("))
        assertTrue("apply is followed by barrier + chrome", applyBlock.contains("dialog.keyController.barrier()") && applyBlock.contains("dialog.applyChrome()"))
        assertTrue("apply is followed by rebuildStep", applyBlock.contains("rebuildStep()"))

        // Migration happens once the dialog shows (covers existing installs).
        val showBlock = s.substringAfter("fun show()")
        assertTrue("migration runs when the wizard opens", showBlock.contains("DeviceTypePolicy.migrate(prefs)"))
    }

    @Test fun conditionalRowsAreGuardedAndKeepOriginalCapabilitiesForCustom() {
        val s = src(dialogPath)
        val keys = s.substringAfter("private fun keysRows(): List<RowSpec> {")
            .substringBefore("private fun gridRows()")

        // Guards are in the keys step, before each conditional row group.
        for ((guard, row) in listOf(
            "if (vis.legacyPresetRow)" to "R.string.device_input_preset",
            "if (vis.softkeyRows)" to "R.string.wiz2_softkey_layout",
            "if (vis.qwertyRows)" to "R.string.qwerty_drawer_search",
            "if (vis.singleKeyNavRow)" to "R.string.device_input_single_key_nav",
            "if (vis.touchpadRow)" to "R.string.device_type_touchpad",
            "if (vis.touchGestureRow)" to "R.string.device_type_touch_gestures"
        )) {
            val g = keys.indexOf(guard)
            val r = keys.indexOf(row)
            assertTrue("missing guard $guard", g >= 0)
            assertTrue("missing row $row", r >= 0)
            assertTrue("$row must come after $guard", r > g)
        }
        // OEM profile block and guided learning stay tied to the softkey rows.
        assertTrue(keys.contains("OemProfile.values()"))
        assertTrue(keys.contains("openGuidedKeyLearning()"))
        assertTrue(keys.contains("openKeyTester()"))
        assertTrue(keys.contains("R.string.wiz2_key_learning"))
        assertTrue(keys.contains("R.string.gui_s_431"))
        assertTrue("guided learning dialog still opens", s.contains("KeyLearningDialog("))
        assertTrue("key tester dialog still opens", s.contains("KeyTesterDialog("))

        // CUSTOM unlocks the legacy six-preset picker (kept for expert users + old tests).
        for (token in listOf(
            "WizardFlowPolicy.devicePresets()", "DeviceInputConfig(prefs).preset",
            "preset.labelRes", "R.string.device_input_preset", "OptionPickerPopup("
        )) assertTrue("legacy preset capability lost: $token", s.contains(token))

        // New QWERTY/touch rows use the real prefs/APIs, not fake switches.
        for (token in listOf(
            "DrawerTypeSearchPolicy.setEnabled(prefs", "DrawerTypeSearchPolicy.isEnabled(prefs)",
            "QwertyShortcutStore(prefs).enabled", "store.enabled = !store.enabled",
            "TouchpadDpadSettings.setEnabled(prefs", "TouchpadDpadSettings.isEnabled(prefs)",
            "HomeGesturePolicy.KEY_TOUCH_GESTURES", "HomeGesturePolicy.touchGesturesEnabled(prefs)",
            "deviceInput.singleKeyNav = !deviceInput.singleKeyNav",
            "R.string.qwerty_drawer_search", "R.string.qwerty_enable",
            "R.string.device_input_single_key_nav", "R.string.device_input_nav_layout",
            "R.string.device_input_layout_ijkl", "R.string.device_input_layout_wasd",
            "R.string.qwerty_value_on", "R.string.qwerty_value_off"
        )) assertTrue("missing real option wiring: $token", s.contains(token))
    }

    @Test fun flowModelOffersTheSixDeviceTypesAndAllOriginalStepsStayIntact() {
        assertEquals(6, WizardFlowPolicy.deviceTypes().size)
        assertEquals(
            listOf("garaho_flip", "keypad_t9_soft", "keypad_t9_no_soft", "qwerty_dpad", "qwerty_no_dpad", "custom"),
            WizardFlowPolicy.deviceTypes().map { it.id }
        )
        assertEquals(zes.grh.core.input.DeviceType.GARAHO_FLIP, WizardFlowPolicy.defaultDeviceType)
        assertEquals(6, WizardFlowPolicy.devicePresets().size)
        assertEquals(8, WizardPhase.STEPS.size)
        assertEquals(9, WizardPhase.STAGE_COUNT)
        val m = src(modelPath)
        assertTrue("wizard model exposes DeviceType", m.contains("import zes.grh.core.input.DeviceType"))
        assertTrue(m.contains("fun deviceTypes(): List<DeviceType>"))
        assertTrue(m.contains("val defaultDeviceType: DeviceType"))
    }

    @Test fun allRStringReferencesInTheDialogExistInDefaultValues() {
        val allValues = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .filter { it.name == "values" }
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }!!.toList() }
            .flatMap { parse(it).keys }
            .toSet()
        val refs = Regex("""R\.string\.([A-Za-z0-9_]+)""").findAll(src(dialogPath)).map { it.groupValues[1] }.toSet()
        for (k in refs) assertTrue("R.string.$k does not exist in default values", k in allValues)
        // The new keys referenced from the dialog are present.
        for (k in listOf(
            "device_type_title", "device_type_summary", "device_type_custom_summary",
            "device_type_section_qwerty", "device_type_section_touch",
            "device_type_touchpad", "device_type_touch_gestures"
        )) assertTrue("dialog must reference $k", k in refs)
    }

    // ------------------------------------------------------------ localization

    @Test fun fourteenLocaleDeviceTypeFilesHaveExactKeyParity() {
        val baseFile = File(resRoot, "values/garaho_device_type.xml")
        assertTrue(baseFile.isFile)
        val base = parse(baseFile)
        assertEquals("new copy inventory is exact", expectedKeys, base.keys)
        val files = resRoot.listFiles { f -> f.isDirectory && File(f, "garaho_device_type.xml").isFile }!!
        assertEquals("all 14 locales declare the device-type copy", 14, files.size)
        assertEquals(14, locales.size)

        val fmt = Regex("""%(?:\d+\$)?[sdfxXeEgGcbo]""")
        for (loc in locales) {
            val f = File(resRoot, "$loc/garaho_device_type.xml")
            assertTrue("$loc missing garaho_device_type.xml", f.isFile)
            val map = parse(f)
            assertEquals("$loc key parity", base.keys, map.keys)
            for ((k, v) in map) {
                assertTrue("$loc/$k must not be blank", v.isNotBlank())
                assertEquals("$loc/$k placeholder parity", fmt.findAll(base[k].orEmpty()).map { it.value }.toList(), fmt.findAll(v).map { it.value }.toList())
            }
        }
        // Every DeviceType label resolves in the new file.
        for (t in zes.grh.core.input.DeviceType.values()) {
            assertTrue("${t.name} label key ${t.labelKey} missing from values/garaho_device_type.xml", t.labelKey in base)
        }
    }

    @Test fun everyNewCopyKeyIsUsedAndCjkLocalesHaveNoEnglishLeaks() {
        val sources = src(dialogPath) + "\n" + src(typePath)
        val base = parse(File(resRoot, "values/garaho_device_type.xml"))
        for (k in base.keys) assertTrue("$k exists but is never used by wizard/device type source", sources.contains(k))

        val asciiWord = Regex("[A-Za-z]{3,}")
        for (loc in listOf("values-ko", "values-ja", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parse(File(resRoot, "$loc/garaho_device_type.xml"))
            for ((k, v) in map) {
                val en = base[k].orEmpty()
                if (v.isNotEmpty() && v == en && asciiWord.containsMatchIn(v)) {
                    error("$loc/$k is a verbatim English leak: '$v'")
                }
            }
        }
    }

    @Test fun traditionalChineseDeviceTypeCopyHasNoSimplifiedOnlyGlyphs() {
        val simplified = "设关开备显隐选图标体圆键动页边间宽长时锁闹钟历气乐电蓝红绿语简韩译连网扫导转储权许单双调缩读顺检项组块层阴浅顶竖栏盘软触弹线细认确还这们将对产变质实风拟态缓阶迟随渐盖颜码输径录库状诊断验结败错详帮说议频声馈贴纸发为书买乱云亚亲亿仅从仓仪价众优伙会伟传伤伦伪佣侠侣侥侦侧侨侬俩俭债倾偿储催傲傻兑党兰兴养兽内冈册写军农冲决况冻净凄准凉减凑凤凭凯凳击函凿划刘则刚创删刹刽剂削剑剥剧劝办务励劳势勋匮区医华协卖卢厂厅压厕厢厦厩县叶团园围国圣场坛坝坞坟垄垒垦垫垮堕墙墟墩"
        for (loc in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parse(File(resRoot, "$loc/garaho_device_type.xml"))
            for ((k, v) in map) {
                val bad = v.filter { it in simplified }
                assertTrue("$loc/$k has Simplified-only glyphs: $bad", bad.isEmpty())
            }
        }
    }
}
