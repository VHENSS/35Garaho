package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import org.junit.Test
import java.io.File

/** Contract for the post-tablet keypad fixes: long-press menus, editor/menu motion, music links. */
class KeypadMotionAndMenuTest {
    private fun source(relativeToMain: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private val board get() = source("src/main/java/zes/grh/core/grid/Board.kt")
    private val contextMenu get() = source("src/main/java/zes/grh/garaho/ContextMenuDialog.kt")
    private val subgrid get() = source("src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt")
    private val coordinator get() = source("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt")

    @Test fun touchLongPressOnDesktopUsesKeypadContextMenuNotTheTabletPanel() {
        // Both app and widget touch long-press branches now share the keypad Menu logic.
        assertTrue(board.contains("home.garaho.openTileContextMenu(cell.span, fromDrawer = false)"))
        assertFalse("Board must not open the old tablet Panel via appActions",
            board.contains("home.appActions("))
        assertFalse("Board must not open the old tablet Panel via options()",
            board.contains("home.options("))
        // Hosted third-party widgets also moved off the old Panel options entry.
        assertTrue(coordinator.contains("home.configureHostedWidget(span.tile)"))
        assertFalse("coordinator must not route the long-press option to the old Panel",
            coordinator.contains("home.options(span.tile)"))
        // Wave-2 cleanup: the dead Home touch menus are gone and the legacy drawer/editor files
        // are deleted; their live replacement is the coordinator + GarahoDrawerView path.
        val homeSrc = source("src/main/java/zes/grh/ui/launcher/Home.kt")
        for (dead in listOf(
            "fun appActions(", "fun options(", "fun editTileOpacity(", "fun chooseTileSize(",
            "fun anchorForTile(", "fun shortcuts("
        )) {
            assertFalse("Home still contains retired touch hook: $dead", homeSrc.contains(dead))
        }
        for (deleted in listOf(
            "src/main/java/zes/grh/ui/settings/AppTileEditor.kt",
            "src/main/java/zes/grh/ui/settings/StyledSpinner.kt",
            "src/main/java/zes/grh/ui/drawer/Drawer.kt"
        )) {
            assertFalse("legacy file must be deleted: $deleted",
                runCatching { source(deleted) }.isSuccess)
        }
        assertTrue("live drawer glue delegates to the coordinator",
            homeSrc.contains("fun isDrawerOpen():Boolean = garaho.isGarahoDrawerOpen()") &&
                homeSrc.contains("fun currentDrawerView():View? = garaho.currentGarahoDrawerView()") &&
                homeSrc.contains("fun settleOpenDrawer() { garaho.settleGarahoDrawerOpen() }") &&
                homeSrc.contains("garaho.dismissGarahoDrawerNow()"))
    }

    @Test fun drawerAppMenuAndDesktopMenuBothUseAnimatedKeypadContextDialog() {
        val drawer = source("src/main/java/zes/grh/garaho/GarahoDrawerView.kt")
        assertTrue("drawer long-press opens the coordinator keypad app menu",
            drawer.contains("onOpenAppMenu") && coordinator.contains("openAppContextMenu(app, fromDrawer = true"))
        assertTrue("ContextMenuDialog opts into the shared panel pair only when the caller asks",
            contextMenu.contains("private val animatePanel: Boolean = false") &&
                contextMenu.contains(
                    "if (animatePanel) PanelMotion.apply(dialog, prefs) else PanelMotion.applyInstant(dialog)"
                ))
        assertTrue("Home long-press app / tile and desktop-edit menus opt into the panel animation",
            coordinator.contains("animatePanel = true"))
        val langStart = coordinator.indexOf("private fun openLanguageDialog()")
        assertTrue("Language picker entry missing", langStart >= 0)
        val langBlock = coordinator.substring(langStart, coordinator.indexOf("\n    }", langStart) + 6)
        assertFalse("Language picker keeps the default 0ms instant ContextMenuDialog",
            langBlock.contains("animatePanel = true"))
        assertFalse("no desktop-only animation gate remains",
            contextMenu.contains("if (desktopPanel) PanelMotion.apply"))
    }

    @Test fun menuAndEveryWidgetEditorFollowTheManualPanelOpenCloseStyles() {
        // PanelMotion.effective = NONE when the user picks なし / turns Fx or low-perf on:
        // the same manual settings labelled for 設定・コントロール・通知・編集 now drive these too.
        val showStart = subgrid.indexOf("    fun show() {")
        val showEnd = subgrid.indexOf("    private class RecordedAnchor", showStart)
        assertTrue(showStart >= 0 && showEnd > showStart)
        val showBody = subgrid.substring(showStart, showEnd)
        assertTrue(showBody.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse("the editor show() must not blank its window animation after applying PanelMotion",
            showBody.contains("setWindowAnimations(0)"))
        for (path in listOf(
            "src/main/java/zes/grh/widget/clock/ClockEditor.kt",
            "src/main/java/zes/grh/widget/calendar/CalendarSettings.kt",
            "src/main/java/zes/grh/widget/alarm/AlarmSettings.kt",
            "src/main/java/zes/grh/widget/weather/WeatherEditor.kt",
            "src/main/java/zes/grh/widget/controls/Controls.kt"
        )) {
            val src = source(path)
            // Immediate entry (applyInstant) and the manual open/close pair (PanelMotion.apply) are
            // both accepted; the shared PanelMotion transition must be wired in every editor.
            assertTrue("$path must use the manual PanelMotion styles",
                src.contains("PanelMotion.applyInstant(dialog)") || src.contains("PanelMotion.apply(dialog, prefs)"))
        }
        val panelMotion = source("src/main/java/zes/grh/garaho/PanelMotion.kt")
        assertTrue(panelMotion.contains("effective(p, OPEN)"))
        assertTrue(panelMotion.contains("effective(p, CLOSE)"))
        val settings = source("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        assertTrue(settings.contains("panelChoice(\"panel_open_style\""))
        assertTrue(settings.contains("panelChoice(\"panel_close_style\""))
    }

    @Test fun musicToolsMenuNoLongerOpensTheBrightnessVolumeControlsSettings() {
        val start = subgrid.indexOf("private fun openToolsMenu()")
        val end = subgrid.indexOf("private fun refreshUi()", start)
        assertTrue(start >= 0 && end > start)
        val tools = subgrid.substring(start, end)
        assertFalse("music must not be paired with controls settings any more",
            tools.contains("\"music\", \"controls\" -> menu.add(activity.getString(R.string.ctrl_settings))"))
        assertTrue("the controls widget keeps its own content-settings link",
            tools.contains("\"controls\" -> menu.add(activity.getString(R.string.ctrl_settings))"))
    }

    @Test fun nativeOemBottomBarIsAutoEnabledByDefaultOnlyWhenDetectedAndNoChoiceStored() {
        assertEquals(SoftkeyBarEngine.OEM_NATIVE, OemSoftkeyBridge.defaultEngine(supported = true))
        assertEquals(SoftkeyBarEngine.APP_CUSTOM, OemSoftkeyBridge.defaultEngine(supported = false))
        assertTrue("first run adopts detected native bar", coordinator.contains("if (!home.p.contains(SoftkeyConfig.KEY_ENGINE))"))
        assertTrue(coordinator.contains("OemSoftkeyBridge.defaultEngine(native)"))
        assertTrue(coordinator.contains("home.p.edit().putInt(SoftkeyConfig.KEY_ENGINE, softkeyConfig.engine.id).apply()"))
    }

    @Test fun settingsControlCenterNotificationAndDesktopMenusUseTheManualPanelAnimationSetting() {
        val settings = source("src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt")
        val cc = source("src/main/java/zes/grh/garaho/ControlCenterScreen.kt")
        val notif = source("src/main/java/zes/grh/garaho/NotificationPanelLauncher.kt")
        val home = source("src/main/java/zes/grh/ui/launcher/Home.kt")
        assertTrue(settings.contains("PanelMotion.applyInstant("))
        assertTrue(cc.contains("PanelMotion.apply(dialog, prefs)"))
        assertTrue("notification open follows panel open style", notif.contains("PanelMotion.effective(prefs, PanelMotion.OPEN)"))
        assertTrue("Home's window return follows panel close style", home.contains("PanelMotion.notificationReturn("))
        assertTrue("manual open/close style rows exist", settings.contains("panelChoice(\"panel_open_style\"") && settings.contains("panelChoice(\"panel_close_style\""))
    }
}
