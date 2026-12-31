package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DeviceFeature
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.input.QwertyQuickAction

/**
 * Source-contract + pure-matrix regression for touchpad/QWERTY input wiring:
 *  - Settings rows for touchpad → D-pad, QWERTY shortcut management and Drawer type-to-search
 *    exist, are listed in REQUIRED_NEW_IDS and follow the DeviceType matrix;
 *  - Home dispatchGenericMotionEvent / dispatchTrackballEvent feed the touchpad processor and
 *    route steps through GarahoCoordinator.onTouchpadStep (safe: never the repeat-0 shortcut);
 *  - KeypadDialog honours TouchpadScope.GLOBAL for Garaho dialogs;
 *  - the QWERTY long-press pre-pass runs before keyController.dispatch and has real executors;
 *  - Drawer direct type-to-search pre-pass + prefilled open + ESC exit are wired;
 *  - the 14-language garaho_touchpad.xml parity holds.
 */
class TouchpadQwertyWiringTest {
    private val appDir: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "src/main/res").isDirectory }
        ?: error("Could not locate the app module (src/main/res) from ${File("").absolutePath}")
    private val srcDir = File(appDir, "src/main/java")
    private val resDir = File(appDir, "src/main/res")

    private fun src(rel: String): String = File(srcDir, rel).readText()
    private val settingsModel = src("zes/grh/garaho/SettingsModel.kt")
    private val settingsScreen = src("zes/grh/garaho/GarahoSettingsScreen.kt")
    private val coordinator = src("zes/grh/garaho/GarahoHomeCoordinator.kt")
    private val home = src("zes/grh/ui/launcher/Home.kt")
    private val keypadDialog = src("zes/grh/core/keypad/KeypadDialog.kt")
    private val drawer = src("zes/grh/garaho/GarahoDrawerView.kt")
    private val drawerSearch = src("zes/grh/garaho/DrawerSearchScreen.kt")
    private val deviceType = src("zes/grh/core/input/DeviceType.kt")

    private val newIds = listOf(
        "touchpad_enabled", "touchpad_scope", "touchpad_sensitivity",
        "touchpad_invert_vertical", "touchpad_invert_horizontal",
        "qwerty_shortcuts", "drawer_type_search"
    )

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de",
        "values-es", "values-fr", "values-ru", "values-vi"
    )

    private fun parseStrings(file: File): Map<String, String> {
        assertTrue("missing resource file: $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttribute("name")
            assertFalse("duplicate key $name in $file", out.containsKey(name))
            out[name] = el.textContent
        }
        return out
    }

    // ---------------------------------------------------------------------------------
    // Settings rows + DeviceType visibility
    // ---------------------------------------------------------------------------------

    @Test fun settingsRowsExistOnKeysPageAndAreRequired() {
        val keysPage = SettingsModel.page("keys")!!
        val rowIds = keysPage.nodes.filter { it.kind == SettingsModel.Kind.ROW }.map { it.id }
        for (id in newIds) {
            assertTrue("required new row missing: $id", id in SettingsModel.REQUIRED_NEW_IDS)
            assertTrue("row $id missing from the keys page", id in rowIds)
        }
        assertTrue("touchpad section header missing", "sec_keys_touchpad" in keysPage.nodes.map { it.id })
        assertEquals(
            setOf("sec_keys_touchpad", "touchpad_enabled", "touchpad_scope", "touchpad_sensitivity",
                "touchpad_invert_vertical", "touchpad_invert_horizontal", "qwerty_shortcuts", "drawer_type_search"),
            keysPage.nodes.dropWhile { it.id != "sec_keys_touchpad" }.map { it.id }.toSet()
        )
        // Every new row has a row builder in the settings screen (no dead "id as title" row).
        for (id in newIds) assertTrue("no builder for $id", settingsScreen.contains("\"$id\""))
        assertTrue("touchpad rows must read/write the live codec", settingsScreen.contains("TouchpadDpadSettings.read(prefs)"))
        assertTrue("touchpad rows must persist through the codec", settingsScreen.contains("TouchpadDpadSettings.write(prefs"))
        assertTrue("QWERTY management entry missing", settingsScreen.contains("QwertyShortcutSettingsScreen(activity, keyConfig).show()"))
        assertTrue("Drawer type-to-search toggle missing", settingsScreen.contains("DrawerTypeSearchPolicy.setEnabled(prefs, it)"))
    }

    @Test fun settingsRowFeatureMappingMatchesTheDeviceTypeMatrix() {
        for (id in listOf("touchpad_enabled", "touchpad_scope", "touchpad_sensitivity",
            "touchpad_invert_vertical", "touchpad_invert_horizontal")) {
            assertEquals("$id feature", setOf(DeviceFeature.TOUCHPAD), DeviceTypePolicy.SETTINGS_ROW_FEATURES[id])
        }
        assertEquals(setOf(DeviceFeature.QWERTY_SHORTCUTS), DeviceTypePolicy.SETTINGS_ROW_FEATURES["qwerty_shortcuts"])
        assertEquals(setOf(DeviceFeature.TYPE_TO_SEARCH), DeviceTypePolicy.SETTINGS_ROW_FEATURES["drawer_type_search"])
        assertEquals(
            newIds.toSet(),
            DeviceTypePolicy.SETTINGS_SECTIONS["sec_keys_touchpad"]?.toSet()
        )

        // GARAHO / both 9-key families: the whole section is hidden.
        for (type in listOf(DeviceType.GARAHO_FLIP, DeviceType.KEYPAD_T9_SOFT, DeviceType.KEYPAD_T9_NO_SOFT)) {
            for (id in newIds) assertFalse("$type must hide $id", DeviceTypePolicy.isSettingsRowVisible(id, type))
            assertFalse("$type must hide sec_keys_touchpad",
                DeviceTypePolicy.isSettingsSectionVisible("sec_keys_touchpad", type))
        }
        // QWERTY families and CUSTOM: every row + the section are visible.
        for (type in listOf(DeviceType.QWERTY_DPAD, DeviceType.QWERTY_NO_DPAD, DeviceType.CUSTOM)) {
            for (id in newIds) assertTrue("$type must show $id", DeviceTypePolicy.isSettingsRowVisible(id, type))
            assertTrue("$type must show sec_keys_touchpad",
                DeviceTypePolicy.isSettingsSectionVisible("sec_keys_touchpad", type))
        }
        // The filtered keys page drops the header for GARAHO and keeps it for QWERTY/CUSTOM.
        val keysNodes = SettingsModel.page("keys")!!.nodes
        fun keptIds(type: DeviceType) = SettingsModel.visibleNodesForDeviceType(keysNodes, type) { true }.map { it.id }.toSet()
        val garaho = keptIds(DeviceType.GARAHO_FLIP)
        assertFalse("sec_keys_touchpad" in garaho)
        for (id in newIds) assertFalse(id in garaho)
        for (type in listOf(DeviceType.QWERTY_DPAD, DeviceType.QWERTY_NO_DPAD, DeviceType.CUSTOM)) {
            val kept = keptIds(type)
            assertTrue("sec_keys_touchpad" in kept)
            for (id in newIds) assertTrue("$type filter dropped $id", id in kept)
        }
        // The mapping is declared in the single DeviceTypePolicy matrix, not duplicated in screen code.
        assertTrue(deviceType.contains("\"qwerty_shortcuts\" to setOf(DeviceFeature.QWERTY_SHORTCUTS)"))
        assertTrue(deviceType.contains("\"sec_keys_touchpad\" to listOf("))
    }

    // ---------------------------------------------------------------------------------
    // Touchpad → D-pad wiring
    // ---------------------------------------------------------------------------------

    @Test fun homeDispatchesGenericMotionAndTrackballThroughTheTouchpadProcessor() {
        for (token in listOf(
            "override fun dispatchGenericMotionEvent(event:MotionEvent):Boolean",
            "override fun dispatchTrackballEvent(event:MotionEvent):Boolean",
            "TouchpadDpadSettings.read(p)",
            "if (cfg != touchpadDpad.config) touchpadDpad.config = cfg",
            "TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)",
            "TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)",
            "garaho.onTouchpadStep(step)",
            "garaho.isWidgetKeypadFocusActive()",
            "TouchpadScene.DRAWER",
            "TouchpadScene.HOME",
            "touchpadDpad.onGestureEnd()"
        )) assertTrue("Home touchpad wiring missing: $token", home.contains(token))
        // Scene gate happens before the adapter: no touchpad interception while locked or in widget focus.
        assertTrue(home.contains("!::board.isInitialized || lockScreen != null -> null"))
        // Touch input cancels a pending QWERTY long press ("slide").
        assertTrue(home.contains("ev.actionMasked==MotionEvent.ACTION_DOWN) garaho.cancelQwertyPending()"))
        // The pure policy is the only source filter: no direct SOURCE_TOUCHSCREEN bypass in Home.
        assertFalse(home.contains("SOURCE_TOUCHSCREEN"))
    }

    @Test fun coordinatorTouchpadRouteIsSafeAndScopeMatchesTheProcessor() {
        assertTrue(coordinator.contains("fun onTouchpadStep(step: TouchpadStep): Boolean"))
        assertTrue("must skip non-D-pad steps", coordinator.contains("if (!key.isDpad) return false"))
        assertTrue("must not hit the repeat-0 Left/Right quick-action branch",
            coordinator.contains("return onRepeatStep(key, maxOf(1, step.repeat))"))
        assertFalse("raw step.repeat (0 on first step) must not reach onRepeatStep",
            coordinator.contains("onRepeatStep(key, step.repeat)"))
        // The D-pad step for a touchpad step keeps the drawer / focus / edit routing of onRepeatStep.
        assertTrue(coordinator.contains("override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean"))
    }

    @Test fun keypadDialogHonoursGlobalTouchpadScope() {
        for (token in listOf(
            "override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean",
            "override fun dispatchTrackballEvent(event: MotionEvent): Boolean",
            "TouchpadDpadSettings.read(prefs)",
            "TouchpadScene.GARAHO_DIALOG",
            "TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)",
            "TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)",
            "KeypadDialogSyntheticDispatcher.dispatchPair(",
            "rawInterceptor = rawKeyInterceptor",
            "keyController.dispatch(it)",
            "if (cfg != touchpadDpad.config) touchpadDpad.config = cfg",
            "if (!cfg.allows(TouchpadScene.GARAHO_DIALOG)) return false"
        )) assertTrue("KeypadDialog global touchpad wiring missing: $token", keypadDialog.contains(token))
    }

    // ---------------------------------------------------------------------------------
    // QWERTY long-press pre-pass
    // ---------------------------------------------------------------------------------

    @Test fun qwertyLongPressPrePassRunsBeforeTheKeyController() {
        val prePass = coordinator.indexOf("if (dispatchQwertyLongPress(event)) return true")
        val dispatch = coordinator.indexOf("return keyController.dispatch(event)")
        assertTrue("pre-pass call missing", prePass >= 0)
        assertTrue("keyController dispatch call missing", dispatch >= 0)
        assertTrue("QWERTY pre-pass must run before keyController.dispatch", prePass < dispatch)

        for (token in listOf(
            "QwertyShortcutStore(home.p)",
            "QwertyLongPressController()",
            "qwertyPress.sync(qwertyStore, qwertyScene(), TextInputFocus.isEditing(home.currentFocus))",
            "qwertyPress.onKeyEvent(event, SystemClock.uptimeMillis())",
            "qwertyPress.onTick(SystemClock.uptimeMillis())",
            "qwertyHandler.postDelayed(qwertyTick",
            "is QwertyLongPressEvent.Pending ->",
            "is QwertyLongPressEvent.Fired ->",
            "is QwertyLongPressEvent.Cancelled, is QwertyLongPressEvent.Suppressed ->",
            "fun cancelQwertyPending()",
            "isGarahoDrawerOpen() -> QwertyScene.DRAWER",
            "-> QwertyScene.OTHER",
            "else -> QwertyScene.HOME"
        )) assertTrue("QWERTY wiring missing: $token", coordinator.contains(token))

        // Text focus + non-HOME scenes suspend (the pure controller enforces it; coordinator feeds it).
        assertTrue(coordinator.contains("TextInputFocus.isEditing(home.currentFocus)"))
        // Cancellation hooks: pause, focus, touch, global home, and screen-opening entry points.
        assertTrue("onPause must cancel", coordinator.contains("fun onPause() {\n        cancelQwertyPending()"))
        assertTrue("openGarahoSettings must cancel", coordinator.contains("fun openGarahoSettings() {\n        cancelQwertyPending()"))
        assertTrue("openControlCenter must cancel", coordinator.contains("fun openControlCenter() {\n        cancelQwertyPending()"))
        assertTrue("openGarahoDrawer must cancel", coordinator.contains("fun openGarahoDrawer(startInListSearch: Boolean = false) {\n        cancelQwertyPending()"))
        assertTrue(coordinator.contains("fun resetForGlobalHome() {\n        cancelQwertyPending()"))
    }

    @Test fun everyQuickActionHasARealExecutor() {
        for (action in QwertyQuickAction.values()) {
            assertTrue("no executor branch for $action", coordinator.contains("QwertyQuickAction.${action.name} ->"))
        }
        // App shortcut executor resolves installed apps and falls back to a launcher intent.
        assertTrue(coordinator.contains("home.model.installed[target.component]"))
        assertTrue(coordinator.contains("ComponentName.unflattenFromString(target.component)"))
        // Quick action executors: existing screens + CameraManager torch / AudioManager / Settings intents.
        assertTrue(coordinator.contains("home.showLockScreen()"))
        assertTrue(coordinator.contains("CameraManager::class.java"))
        assertTrue(coordinator.contains("setTorchMode(id, qwertyTorchOn)"))
        assertTrue(coordinator.contains("AudioManager"))
        assertTrue(coordinator.contains("am.ringerMode ="))
        assertTrue(coordinator.contains("Settings.ACTION_WIFI_SETTINGS"))
        assertTrue(coordinator.contains("Settings.ACTION_BLUETOOTH_SETTINGS"))
        for (token in listOf("openControlCenter()", "expandSystemNotifications()", "openGarahoSettings()",
            "openGarahoDrawer()", "openGarahoDrawer(startInListSearch = true)")) {
            assertTrue("missing quick-action target $token", coordinator.contains(token))
        }
    }

    // ---------------------------------------------------------------------------------
    // Drawer direct type-to-search + ESC
    // ---------------------------------------------------------------------------------

    @Test fun drawerTypeToSearchPrePassPrefillsTheSearchPage() {
        assertTrue(coordinator.contains("DrawerTypeSearchPolicy.openingChar(home.p, event.keyCode, event.metaState)"))
        assertTrue(coordinator.contains("garahoDrawer?.openTypeToSearch(seed.toString())"))
        val prePass = coordinator.indexOf("DrawerTypeSearchPolicy.openingChar")
        val dispatch = coordinator.indexOf("return keyController.dispatch(event)")
        assertTrue("Drawer pre-pass must run before keyController.dispatch", prePass in 0 until dispatch)
        assertTrue(drawer.contains("fun openTypeToSearch(seed: String)"))
        assertTrue(drawer.contains("DrawerSearchPolicy.normalize(seed).take(DrawerSearchPolicy.MAX_QUERY_LENGTH)"))
        assertTrue("prefill must reuse the existing full-text search page", drawer.contains("openFullTextSearchDialog()"))
        assertTrue("ESC must exit the Drawer search page", drawerSearch.contains("KeyEvent.KEYCODE_ESCAPE"))
        assertTrue(drawerSearch.contains("close()"))
        // Only fresh downs are considered (repeat must never re-open search); Alt/Sym/Ctrl/Meta
        // exclusion and single-key-nav letters are delegated to the pure policy.
        assertTrue(coordinator.contains("event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0"))
        assertTrue(coordinator.contains("!TextInputFocus.isEditing(home.currentFocus)"))
    }

    // ---------------------------------------------------------------------------------
    // 14-language touchpad strings
    // ---------------------------------------------------------------------------------

    @Test fun fourteenLocalesShipTheSameTouchpadStrings() {
        assertEquals("expected exactly 14 locale directories", 14, locales.size)
        val maps = locales.map { parseStrings(File(resDir, "$it/garaho_touchpad.xml")) }
        val base = maps[0]
        assertEquals(12, base.size)
        for ((k, v) in base) assertTrue("blank English $k", v.isNotBlank())
        for (i in locales.indices) {
            assertEquals("key set mismatch in ${locales[i]}", base.keys, maps[i].keys)
            for ((k, v) in maps[i]) assertTrue("blank translation ${locales[i]}/$k", v.isNotBlank())
        }
        val expectedKeys = setOf(
            "touchpad_section_title", "touchpad_enabled_title", "touchpad_scope_title",
            "touchpad_scope_home", "touchpad_scope_home_drawer", "touchpad_scope_global",
            "touchpad_sensitivity_title", "touchpad_sensitivity_low", "touchpad_sensitivity_medium",
            "touchpad_sensitivity_high", "touchpad_invert_vertical_title", "touchpad_invert_horizontal_title"
        )
        assertEquals(expectedKeys, base.keys)
        // The model's label lists must all resolve in every locale.
        val labels = SettingsModel.TOUCHPAD_SCOPE_LABEL_KEYS + SettingsModel.TOUCHPAD_SENSITIVITY_LABEL_KEYS
        assertEquals(6, labels.size)
        for (locale in locales) {
            val strings = parseStrings(File(resDir, "$locale/garaho_touchpad.xml"))
            for (k in labels) assertTrue("$locale missing $k", k in strings)
        }
        // English values are natural labels, never raw enum identifiers.
        for (k in labels) {
            val v = base.getValue(k)
            assertFalse("raw enum leak $k=$v", v.matches(Regex("^[A-Z0-9_]+$")))
            assertTrue("label should be human text: $k=$v", v.any { it.isLowerCase() })
        }
        // Model + screen reference the touchpad keys through the shared label lists.
        assertTrue(settingsModel.contains("TOUCHPAD_SCOPE_LABEL_KEYS"))
        assertTrue(settingsModel.contains("TOUCHPAD_SENSITIVITY_LABEL_KEYS"))
        assertTrue(settingsScreen.contains("SettingsModel.TOUCHPAD_SCOPE_LABEL_KEYS"))
        assertTrue(settingsScreen.contains("SettingsModel.TOUCHPAD_SENSITIVITY_LABEL_KEYS"))
        // QWERTY entry/toggle labels are reused from the existing 14-locale garaho_qwerty.xml.
        val qwerty = parseStrings(File(resDir, "values/garaho_qwerty.xml"))
        assertTrue("qwerty_title" in qwerty && "qwerty_drawer_search" in qwerty)
        assertTrue(settingsScreen.contains("R.string.qwerty_title"))
        assertTrue(settingsScreen.contains("R.string.qwerty_drawer_search"))
    }
}
