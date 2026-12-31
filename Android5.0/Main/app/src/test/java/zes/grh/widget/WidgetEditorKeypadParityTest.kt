package zes.grh.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.TestMemoryPrefs
import zes.grh.garaho.FactoryDefaults
import zes.grh.garaho.SubGridWidgetModel
import zes.grh.ui.launcher.WidgetTargets
import zes.grh.ui.settings.WidgetEditorKind
import zes.grh.ui.settings.WidgetEditorRoute
import zes.grh.ui.settings.WidgetTune
import java.io.File

/**
 * W1 contract: every built-in widget Edit action must open a Garaho keypad-first full-screen
 * editor (the shared 8x8/fine sub-grid editor for calendar/weather/alarm/music/controls, the
 * ClockEditor for clock). The shared keypad editor must keep every capability the retired
 * touch editor had — per-element tools for every widget,
 * calendar language, content/settings links, app tap-target chooser, whole-widget transform,
 * inner padding, tile size, resets — plus the music caption text size and cover radius.
 */
class WidgetEditorKeypadParityTest {

    // ------------------------------------------------------------------ source access

    private fun file(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate
            }
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun source(relativeToMain: String): String = file(relativeToMain).readText()

    private fun exists(relativeToMain: String): Boolean = runCatching { file(relativeToMain) }.isSuccess

    private val home: String get() = source("src/main/java/zes/grh/ui/launcher/Home.kt")
    private val route: String get() = source("src/main/java/zes/grh/ui/settings/WidgetEditorRoute.kt")
    private val keypad: String get() = source("src/main/java/zes/grh/garaho/KeypadSubGridEditorDialog.kt")
    private val coordinator: String get() = source("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt")

    /** The `openToolsMenu` body, so assertions cannot accidentally match the rest of the editor. */
    private fun toolsMenu(): String {
        val src = keypad
        val start = src.indexOf("private fun openToolsMenu()")
        val end = src.indexOf("private fun refreshUi()", start)
        assertTrue("openToolsMenu block not found", start >= 0 && end > start)
        return src.substring(start, end)
    }

    // ------------------------------------------------------------------ pure routing logic

    @Test fun routingPolicySendsEveryBuiltInWidgetToAKeypadFirstEditor() {
        assertEquals(WidgetEditorKind.CLOCK, WidgetEditorRoute.kindFor("clock"))
        for (id in listOf("calendar", "weather", "alarm", "music", "controls")) {
            assertEquals("$id must open the shared keypad sub-grid editor",
                WidgetEditorKind.KEYPAD_SUBGRID, WidgetEditorRoute.kindFor(id))
        }
        assertEquals("built-ins are exactly clock plus WidgetParts.parts",
            setOf("clock") + WidgetParts.parts.keys, WidgetTargets.WIDGETS.toSet())
        for (id in WidgetTargets.WIDGETS) assertTrue("$id is built-in", WidgetEditorRoute.isBuiltIn(id))
        for (id in listOf("drawer", "settings", "control_center", "widget/8", "com.example/.Main", "")) {
            assertEquals(WidgetEditorKind.NONE, WidgetEditorRoute.kindFor(id))
            assertFalse(WidgetEditorRoute.isBuiltIn(id))
        }
        assertFalse("the routing policy has no per-widget special case",
            route.contains("\"music\"") || route.contains("\"weather\""))
    }

    @Test fun wholeWidgetTunePaddingAndTargetKeysStayInTheirExistingFamilies() {
        val p = TestMemoryPrefs()
        assertEquals("@none", WidgetTargets.NONE)
        assertEquals("widget.open.calendar", WidgetTargets.key("calendar"))
        for (id in WidgetTargets.WIDGETS) {
            assertEquals("widgets.tune.$id.scale", WidgetTune.scaleKey(id))
            assertEquals("widgets.tune.$id.dx", WidgetTune.dxKey(id))
            assertEquals("widgets.tune.$id.dy", WidgetTune.dyKey(id))
            assertEquals(100, WidgetTune.scale(p, id))
            assertEquals(0, WidgetTune.dx(p, id))
            assertEquals(0, WidgetTune.dy(p, id))
            assertEquals(listOf(0, 0, 0, 0), WidgetSpacing.resolve(p, id).toList())
        }
        p.edit().putInt(WidgetTune.scaleKey("weather"), 999)
            .putInt(WidgetTune.dxKey("weather"), -999)
            .putInt(WidgetTune.dyKey("weather"), 999).apply()
        assertEquals(WidgetTune.SCALE_MAX, WidgetTune.scale(p, "weather"))
        assertEquals(WidgetTune.OFFSET_MIN, WidgetTune.dx(p, "weather"))
        assertEquals(WidgetTune.OFFSET_MAX, WidgetTune.dy(p, "weather"))
        p.edit().putInt(WidgetSpacing.key("weather", "left"), 12)
            .putInt(WidgetSpacing.key("weather", "top"), 4).apply()
        assertEquals(listOf(12, 4, 0, 0), WidgetSpacing.resolve(p, "weather").toList())
        p.edit().putString(WidgetSpacing.followKey("calendar"), "weather").apply()
        assertEquals("follow uses the source widget's margins live",
            listOf(12, 4, 0, 0), WidgetSpacing.resolve(p, "calendar").toList())
    }

    @Test fun everyWidgetPartHasAKeypadElementEntry() {
        for ((widget, parts) in WidgetParts.parts) {
            val specs = SubGridWidgetModel.specsFor(widget)
            assertEquals("$widget element catalog must cover every editable part",
                parts.toSet(), specs.map { it.key }.toSet())
            assertEquals(parts.size, specs.size)
        }
        assertEquals("the keypad editor catalog also covers clock and all five parts widgets",
            WidgetParts.parts.keys + "clock", SubGridWidgetModel.catalog.keys)
        assertEquals(6, WidgetTargets.WIDGETS.size)
    }

    // ------------------------------------------------------------------ routing source contracts

    @Test fun liveKeypadMenuRoutesBuiltInsAndRetiredHomeTouchHooksAreGone() {
        val src = home
        // The old touch options/edit menus were removed from Home; the live route is the
        // coordinator's keypad context menu (Board long-press → openTileContextMenu).
        for (dead in listOf(
            "fun appActions(", "fun options(", "fun editTileOpacity(", "fun chooseTileSize(",
            "fun anchorForTile(", "fun shortcuts(", "WidgetLayoutEditor.show", "AppTileEditor("
        )) {
            assertFalse("Home still contains retired touch hook: $dead", src.contains(dead))
        }
        assertTrue("the keypad tile menu offers the sub-grid editor for WidgetParts and clock",
            coordinator.contains("if (id in WidgetParts.parts || id == \"clock\")"))
        assertTrue(coordinator.contains("openKeypadSubGridEditor(span)"))
        assertTrue("the clock keeps its dedicated block editor from the live menu",
            coordinator.contains("home.widgets.editClock(span.w, span.h)"))
        assertTrue("hosted AppWidgets configure through the live keypad entry",
            coordinator.contains("home.configureHostedWidget(span.tile)"))
        assertTrue("live widget routing is reached from Board long-press",
            coordinator.contains("openTileContextMenu(span, fromDrawer = false)"))
    }

    @Test fun legacyTouchWidgetEditorFilesAreGoneAndLiveHelpersRemain() {
        for (path in listOf(
            "src/main/java/zes/grh/ui/settings/WidgetLayoutEditor.kt",
            "src/main/java/zes/grh/ui/settings/WidgetStudio.kt",
            "src/main/java/zes/grh/ui/settings/WidgetPartPanel.kt",
            "src/main/java/zes/grh/ui/settings/WidgetFontsPanel.kt",
            "src/main/java/zes/grh/ui/settings/WidgetPadding.kt",
            "src/main/java/zes/grh/ui/settings/SettingsPanel.kt",
            "src/main/java/zes/grh/ui/settings/AppTileEditor.kt",
            "src/main/java/zes/grh/ui/settings/StyledSpinner.kt",
            "src/main/java/zes/grh/ui/drawer/Drawer.kt"
        )) {
            assertFalse("legacy touch-only file must be deleted: $path", exists(path))
        }
        val labels = source("src/main/java/zes/grh/ui/settings/WidgetPartLabels.kt")
        assertTrue("live widgetPartLabel extracted to its own file",
            labels.contains("internal fun widgetPartLabel(h: Home, widget: String, part: String): String"))
        assertTrue("keypad editor still imports the shared part label helper",
            keypad.contains("import zes.grh.ui.settings.widgetPartLabel"))
        assertTrue("keypad editor still calls the extracted helper", keypad.contains("widgetPartLabel(home, tileId, key)"))
        val tune = source("src/main/java/zes/grh/ui/settings/WidgetTune.kt")
        assertTrue("live WidgetTune extracted to its own file", tune.contains("internal object WidgetTune"))
        assertTrue("keypad editor still uses WidgetTune", keypad.contains("WidgetTune.scale(prefs, tileId)"))
        assertTrue("the keypad tile menu offers the sub-grid editor for WidgetParts and clock",
            coordinator.contains("if (id in WidgetParts.parts || id == \"clock\")"))
        assertTrue(coordinator.contains("openKeypadSubGridEditor(span)"))
        assertTrue(coordinator.contains("fun openKeypadSubGridEditor(span: Span)"))
        assertTrue(coordinator.contains("KeypadSubGridEditorDialog("))
    }

    // ------------------------------------------------------------------ keypad tools parity

    @Test fun keypadToolsMenuReachesCalendarLanguageContentLinksAndOpenAppChooser() {
        val tools = toolsMenu()
        assertTrue("calendar language row exists", tools.contains("R.string.calendar_language"))
        assertTrue(tools.contains("openCalendarLanguagePicker()"))
        assertTrue("language picker uses the shared Languages list + key",
            keypad.contains("Languages.appChoices") && keypad.contains("Languages.CALENDAR_KEY"))
        assertTrue(keypad.contains("R.string.calendar_language_follow"))
        assertTrue("language picker is the keypad OptionPickerPopup",
            keypad.contains("private fun openCalendarLanguagePicker()") && keypad.contains("OptionPickerPopup("))

        assertTrue("calendar settings link", tools.contains("home.widgets.calendarSettings()"))
        assertTrue("alarm settings link", tools.contains("home.widgets.alarmSettings()"))
        assertTrue("music/controls settings link", tools.contains("home.controls.settings()"))
        assertTrue("weather settings link", tools.contains("home.weather.settings()"))
        assertTrue("clock advanced editor link", tools.contains("home.widgets.editClock(tileSpanW, tileSpanH)"))

        assertTrue("open-app target row exists", tools.contains("R.string.widget_studio_open_app"))
        assertTrue(tools.contains("openOpenAppChooser()"))
        assertTrue(keypad.contains("private fun openOpenAppChooser()"))
        assertTrue(keypad.contains("WidgetTargets.stored(prefs, tileId)"))
        assertTrue(keypad.contains("WidgetTargets.autoSummary(h, tileId)"))
        assertTrue(keypad.contains("WidgetTargets.NONE"))
        assertTrue(keypad.contains("WidgetTargets.set(prefs, tileId, value)"))
        assertTrue(keypad.contains("R.string.widget_studio_chooser_title"))
        assertTrue(keypad.contains("R.string.widget_studio_open_none"))
        assertTrue(keypad.contains("R.string.widget_studio_no_apps"))
        assertTrue("chooser lists installed apps", keypad.contains("h.model.installed.values"))
        assertFalse("the touch target chooser panel is not used", keypad.contains("WidgetStudio.chooseTarget"))
    }

    @Test fun keypadToolsMenuCoversWholeWidgetTunePaddingTileSizeAndResets() {
        val tools = toolsMenu()
        assertTrue(tools.contains("openWholeWidgetTuneMenu()"))
        assertTrue(tools.contains("openWidgetPaddingMenu()"))
        assertTrue(tools.contains("openTileSizeMenu()"))
        assertTrue(tools.contains("R.string.wle_whole"))
        assertTrue(tools.contains("R.string.widget_padding_title"))
        assertTrue(tools.contains("R.string.widget_studio_size"))
        assertTrue(tools.contains("resetCurrentElement()"))
        assertTrue(tools.contains("resetWidgetLayout()"))
        assertTrue(tools.contains("R.string.widget_parts_reset"))
        assertTrue(tools.contains("R.string.wle_reset_layout"))

        assertTrue(keypad.contains("WidgetTune.scale(prefs, tileId)"))
        assertTrue(keypad.contains("WidgetTune.dx(prefs, tileId)"))
        assertTrue(keypad.contains("WidgetTune.dy(prefs, tileId)"))
        assertTrue(keypad.contains("WidgetTune.scaleKey(tileId)"))
        assertTrue(keypad.contains("WidgetTune.dxKey(tileId)"))
        assertTrue(keypad.contains("WidgetTune.dyKey(tileId)"))
        assertTrue(keypad.contains("WidgetTune.SCALE_MIN, WidgetTune.SCALE_MAX"))
        assertTrue(keypad.contains("WidgetTune.OFFSET_MIN, WidgetTune.OFFSET_MAX"))
        assertTrue(keypad.contains("h.applyWidgetTune()"))

        assertTrue(keypad.contains("WidgetSpacing.followKey(tileId)"))
        assertTrue(keypad.contains("WidgetSpacing.IDS"))
        assertTrue(keypad.contains("WidgetSpacing.EDGES"))
        assertTrue(keypad.contains("WidgetSpacing.key(tileId, edge)"))
        assertTrue(keypad.contains("WidgetSpacing.MAX_DP"))
        assertTrue(keypad.contains("R.string.widget_padding_independent"))
        assertTrue(keypad.contains("R.string.widget_padding_follow,"))
        assertTrue(keypad.contains("h.applyWidgetPadding()"))

        assertTrue(keypad.contains("for ((w, hh) in tile.sizes())"))
        assertTrue(keypad.contains("h.applyTileSize(tile, w, hh)"))
        assertTrue(keypad.contains("h.garaho.openKeypadSubGridEditor(nextSpan)"))
        assertTrue(keypad.contains("h.locked") && keypad.contains("R.string.z_locked"))

        assertTrue("numeric editing is a keypad dialog", keypad.contains("private fun openKeypadIntegerEditor("))
        assertTrue(keypad.contains("R.string.settings_v2_num_dialog_hint"))
        assertTrue(keypad.contains("GarahoKey.POUND -> { toggleSign(); true }"))
        assertFalse("no touch SeekBar in the keypad editor", keypad.contains("SeekBar("))
        assertFalse("no touch Spinner in the keypad editor", keypad.contains("Spinner("))
        assertFalse("no touch padding panel from the keypad editor", keypad.contains("showWidgetPadding("))
        assertFalse("no old touch editor reference from the keypad editor", keypad.contains("WidgetLayoutEditor"))
    }

    @Test fun musicCaptionTextSizeAndCoverRadiusStayInKeypadTools() {
        assertEquals(30, WidgetParts.TEXT_SIZE_MIN)
        assertEquals(150, WidgetParts.TEXT_SIZE_MAX)
        assertEquals(90, WidgetParts.TEXT_SIZE_DEFAULT)
        assertEquals(0, FactoryDefaults.MUSIC_COVER_RADIUS_PCT)

        // The shared reader clamps stepless caption sizes to the practical range.
        val p = TestMemoryPrefs()
        assertEquals(90, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(WidgetParts.key("music", "caption", WidgetParts.TEXT_SIZE), 999).apply()
        assertEquals(150, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(WidgetParts.key("music", "caption", WidgetParts.TEXT_SIZE), 1).apply()
        assertEquals(30, WidgetParts.textSize(p, "music", "caption"))
        assertTrue(WidgetParts.allKeys().contains(WidgetParts.key("music", "caption", WidgetParts.TEXT_SIZE)))

        val src = keypad
        assertTrue(src.contains("private fun openPartTextSizeEditor"))
        assertTrue(src.contains("R.string.settings_v2_num_dialog_hint"))
        assertTrue(src.contains("tileId == \"music\" && curEntry?.key == \"caption\""))
        assertTrue(src.contains("WidgetParts.textSize(prefs, tileId, cur.key)"))
        assertTrue(toolsMenu().contains("R.string.widget_parts_text_size"))
        assertTrue(src.contains("private fun openMusicCoverRadiusPicker()"))
        assertTrue(src.contains("R.string.settings_v2_music_cover_radius"))
        assertTrue(src.contains("prefs.getInt(\"controls.coverRadius\""))
        assertTrue(src.contains("FactoryDefaults.MUSIC_COVER_RADIUS_PCT"))
        assertTrue(toolsMenu().contains("openMusicCoverRadiusPicker()"))
        assertFalse("no coarse caption preset-only picker returns",
            src.contains("val presets = listOf(60, 75, 90, 100, 115, 130, 150)"))
    }

    @Test fun allWidgetsShareEquivalentPerPartTools() {
        val src = keypad
        assertTrue(src.contains("if (curEntry != null && (isWidgetParts || isClock))"))
        assertTrue(src.contains("openPartFontPicker(curEntry)"))
        assertTrue(src.contains("openPartAlignPicker(curEntry)"))
        assertTrue(src.contains("openPartLineSpacingPicker(curEntry)"))
        assertTrue(src.contains("openElementsManagerPage()"))
        assertTrue(src.contains("toggleElementVisibility("))
        assertTrue(src.contains("restoreDefaultElements()"))
        assertTrue(src.contains("nudgeSelected("))
        assertTrue(src.contains("adjustScale("))
        assertTrue("per-part tools persist to the shared WidgetParts keys",
            src.contains("WidgetParts.setOffsetPercent(prefs, tileId, entry.key") &&
                src.contains("WidgetParts.scale(prefs, tileId, entry.key)") &&
                src.contains("WidgetParts.key(tileId, entry.key, WidgetParts.ALIGN)") &&
                src.contains("WidgetParts.key(tileId, entry.key, WidgetParts.LINE)") &&
                src.contains("WidgetParts.key(tileId, entry.key, WidgetParts.TEXT_SIZE)") &&
                src.contains("WidgetParts.key(tileId, entry.key, WidgetParts.SCALE)"))
        assertTrue("visibility uses the shared size-aware WidgetElements rules",
            src.contains("SubGridWidgetModel.setPartVisible(prefs, tileId, entry.key"))
        assertTrue(src.contains("WidgetFonts.key(tileId, entry.key)"))
        assertTrue("all built-ins get the shared whole-widget/target/padding/tile tools",
            src.contains("if (isBuiltIn && home != null)"))
        assertFalse("no per-widget-only tools block remains",
            src.contains("if (tileId == \"weather\" && home != null)"))
    }
}
