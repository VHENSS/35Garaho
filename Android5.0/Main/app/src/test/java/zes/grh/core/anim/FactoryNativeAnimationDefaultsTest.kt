package zes.grh.core.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import zes.grh.garaho.FactoryDefaults
import zes.grh.garaho.PanelMotion
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog

/**
 * Regressions for the new built-in animation defaults:
 *  - all five targets (Home, Settings, Control Center, Notifications, Edit) = Native Animation
 *    with Center Zoom-In on open and Center Zoom-Out on close;
 *  - `从中心放大` renamed to `居中放大` (zh-TW `置中放大`), all 14 locales consistent;
 *  - `系统默认` is index 0 in 原生打开样式 while persisted enum IDs remain unchanged;
 *  - the defaults and existing non-default saved IDs survive a .vhlbackup round trip.
 */
class FactoryNativeAnimationDefaultsTest {

    private val mainRoot: File = MotionDialogTestFiles.file("src/main/AndroidManifest.xml").parentFile!!
    private val resRoot = File(mainRoot, "res")
    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-mn", "values-ug"
    )

    private fun nativeStrings(locale: String): Map<String, String> {
        val file = File(resRoot, "$locale/native_window.xml")
        assertTrue("missing $file", file.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val out = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            out[el.getAttribute("name")] = el.textContent
        }
        return out
    }

    private fun motionLeafIds(): Set<String> =
        BackupCatalog.groups.first { it.id == "motion" }.leaves.map { it.id }.toSet()

    @Test
    fun allFiveTargetsDefaultToNativeCenterZoom() {
        // Native code factory constants (no bundled .vhlbackup).
        assertTrue(FactoryDefaults.MOTION_OPEN_ENABLED)
        assertTrue(FactoryDefaults.MOTION_CLOSE_ENABLED)
        assertEquals(NativeMotionPolicy.MODE_NATIVE, FactoryDefaults.MOTION_OPEN_ENGINE_MODE)
        assertEquals(NativeMotionPolicy.MODE_NATIVE, FactoryDefaults.MOTION_CLOSE_ENGINE_MODE)
        assertEquals(NativeOpenStyle.CENTER.id, FactoryDefaults.NATIVE_OPEN_STYLE)
        assertEquals(NativeReturnStyle.CENTER.id, FactoryDefaults.NATIVE_RETURN_STYLE)
        // Shared main-panel pair = Bottom Slide-In / Bottom Slide-Out (symmetric VERTICAL).
        assertEquals(PanelMotion.Style.VERTICAL.id, FactoryDefaults.PANEL_OPEN_STYLE)
        assertEquals(PanelMotion.Style.VERTICAL.id, FactoryDefaults.PANEL_CLOSE_STYLE)

        val prefs = MotionDialogMemoryPrefs()
        // Home / desktop animation target.
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readOpen(prefs))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readClose(prefs))
        assertTrue(NativeMotionPolicy.isOpenEnabled(prefs))
        assertTrue(NativeMotionPolicy.isCloseEnabled(prefs))
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(prefs))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(prefs))
        assertEquals(NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE, NativeMotionPolicy.resolveHomeTheme(prefs))
        assertTrue(NativeMotionPolicy.shouldUseNativeOpen(prefs, NativeMotionPolicy.isOpenEnabled(prefs), allOff = false))
        assertTrue(NativeMotionPolicy.shouldUseNativeClose(prefs, NativeMotionPolicy.isCloseEnabled(prefs), allOff = false))

        val spec = MotionSpec(prefs)
        assertTrue(spec.openEnabled)
        assertTrue(spec.closeEnabled)
        assertEquals(AppTransitionMode.NATIVE, spec.openEngineMode)
        assertEquals(AppTransitionMode.NATIVE, spec.closeEngineMode)

        // Top-level panel screens (Settings main, Control Center, Notifications, SetupWizard,
        // Drawer search, Home panel return) share PanelMotion: fresh installs get the symmetric
        // Bottom Slide-In -> Bottom Slide-Out pair.
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.defaultFor(PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.defaultFor(PanelMotion.CLOSE))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(prefs, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(prefs, PanelMotion.CLOSE))
        assertEquals(PanelMotion.defaultFor(PanelMotion.OPEN), PanelMotion.defaultFor(PanelMotion.CLOSE))
        // Widget pages still follow the untouched App Open / Return styles (Center).
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.widgetStyle(prefs, opening = true))
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.widgetStyle(prefs, opening = false))

        // No bundled backup file: defaults live only in compiled Kotlin constants.
        val assets = File(mainRoot, "assets")
        val bundled = assets.walkTopDown().filter { it.isFile && it.extension == "vhlbackup" }.toList()
        assertTrue("bundled .vhlbackup defaults are forbidden", bundled.isEmpty())
    }

    @Test
    fun unlockEntranceAnimationDefaultsOff() {
        assertFalse(FactoryDefaults.MOTION_UNLOCK_ENABLED)
        val prefs = MotionDialogMemoryPrefs()
        assertFalse(MotionSpec(prefs).unlocked)
        assertEquals(false, BackupCatalog.defaultValue("motion.unlock"))
        // Explicit opt-in still persists and survives the normal MotionSpec save/load path.
        prefs.edit().putBoolean("motion.unlock", true).apply()
        assertTrue(MotionSpec(prefs).unlocked)
    }

    @Test
    fun centerZoomLabelRenamedAcrossAll14Locales() {
        for (loc in locales) {
            val map = nativeStrings(loc)
            assertTrue("$loc missing native_center", !map["native_center"].isNullOrBlank())
            assertTrue("$loc missing native_center_return", !map["native_center_return"].isNullOrBlank())
        }
        val cn = nativeStrings("values-zh-rCN")
        assertEquals("居中放大", cn["native_center"])
        assertEquals("居中缩小", cn["native_center_return"])
        for (tw in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = nativeStrings(tw)
            assertEquals("$tw open label", "置中放大", map["native_center"])
            assertEquals("$tw close label", "置中縮小", map["native_center_return"])
        }
        // Search raw resources for the retired label; it must not remain in any UI resource.
        val retired = resRoot.walkTopDown().filter { it.isFile && it.extension == "xml" }.mapNotNull { f ->
            if (f.readText(Charsets.UTF_8).contains("从中心放大")) f.name else null
        }.toList()
        assertTrue("retired label still present: $retired", retired.isEmpty())
    }

    @Test
    fun systemDefaultIsFirstInNativeOpenOptionsWithoutChangingStableIds() {
        // Stable persisted IDs (enum declaration order is the storage contract).
        assertEquals(0, NativeOpenStyle.ICON.id)
        assertEquals(1, NativeOpenStyle.REVEAL.id)
        assertEquals(2, NativeOpenStyle.BOTTOM.id)
        assertEquals(3, NativeOpenStyle.CENTER.id)
        assertEquals(4, NativeOpenStyle.SYSTEM.id)
        assertEquals(5, NativeOpenStyle.SLIDE.id)
        for (style in NativeOpenStyle.entries) assertEquals(style, NativeOpenStyle.fromId(style.id))

        for (sdk in 21..37) {
            val options = NativeOpenStyle.options(sdk)
            assertEquals("SDK $sdk must list 系统默认 first", NativeOpenStyle.SYSTEM, options.first())
            assertEquals(options.size, options.distinct().size)
            assertEquals(sdk >= 23, NativeOpenStyle.REVEAL in options)
            for (style in options) {
                val selectedIndex = options.indexOf(style)
                // UI saves options[index].id, never the raw list index.
                assertEquals(style.id, options[selectedIndex].id)
                assertEquals(style, NativeOpenStyle.fromId(options[selectedIndex].id))
            }
        }
        val values = NativeOpenStyle.options(29)
        assertEquals(NativeOpenStyle.SYSTEM.id, values[0].id)
        assertEquals(NativeOpenStyle.CENTER.id, values[values.indexOf(NativeOpenStyle.CENTER)].id)

        // Existing saved preference IDs are read back unchanged after the list reorder.
        for (style in NativeOpenStyle.entries) {
            val p = MotionDialogMemoryPrefs()
            p.edit().putInt(NativeMotionPolicy.OPEN_STYLE, style.id).apply()
            assertEquals(style, NativeMotionPolicy.openStyle(p))
        }
        val fresh = MotionDialogMemoryPrefs()
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(fresh))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(fresh))
    }

    @Test
    fun newDefaultsAndStableIdsSurviveVhlbackupRoundTrip() {
        val selected = motionLeafIds()
        val defaults = BackupCatalog.collectDesktop(MotionDialogMemoryPrefs(), selected)
        val expected = mapOf<String, Any>(
            NativeMotionPolicy.OPEN_PREF_KEY to NativeMotionPolicy.MODE_NATIVE,
            NativeMotionPolicy.CLOSE_PREF_KEY to NativeMotionPolicy.MODE_NATIVE,
            "motion.openEnabled" to true,
            "motion.closeEnabled" to true,
            NativeMotionPolicy.OPEN_STYLE to NativeOpenStyle.CENTER.id,
            NativeMotionPolicy.RETURN_STYLE to NativeReturnStyle.CENTER.id,
            PanelMotion.OPEN to PanelMotion.Style.VERTICAL.id,
            PanelMotion.CLOSE to PanelMotion.Style.VERTICAL.id
        )
        for ((k, v) in expected) assertEquals("fresh default export $k", v, defaults[k])

        val archive = Backup.encode(defaults + ("tiles" to "[]"))
        val decoded = Backup.decode(archive)
        for (k in expected.keys) assertEquals("archive roundtrip $k", expected[k], decoded[k])

        val imported = MotionDialogMemoryPrefs()
        Backup.applySelected(imported, decoded, BackupCatalog.desktopFields(selected))
        val importedSpec = MotionSpec(imported)
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readOpen(imported))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readClose(imported))
        assertTrue(importedSpec.openEnabled)
        assertTrue(importedSpec.closeEnabled)
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(imported))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(imported))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.selection(imported, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.selection(imported, PanelMotion.CLOSE))

        // A deliberately non-default archive (legacy CENTER open + SIDE close) keeps its stable
        // enum IDs through reorder + import, i.e. existing saved prefs are honoured.
        val custom = MotionDialogMemoryPrefs()
        custom.edit()
            .putInt(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .putInt(NativeMotionPolicy.CLOSE_PREF_KEY, NativeMotionPolicy.MODE_NATIVE)
            .putBoolean("motion.openEnabled", false)
            .putBoolean("motion.closeEnabled", true)
            .putInt(NativeMotionPolicy.OPEN_STYLE, NativeOpenStyle.SYSTEM.id)
            .putInt(NativeMotionPolicy.RETURN_STYLE, NativeReturnStyle.TASK.id)
            .putInt(PanelMotion.OPEN, PanelMotion.Style.CENTER.id)
            .putInt(PanelMotion.CLOSE, PanelMotion.Style.SIDE.id)
            .apply()
        val customExport = BackupCatalog.collectDesktop(custom, selected)
        val customDecoded = Backup.decode(Backup.encode(customExport + ("tiles" to "[]")))
        assertEquals(NativeOpenStyle.SYSTEM.id, customDecoded[NativeMotionPolicy.OPEN_STYLE])
        assertEquals(NativeReturnStyle.TASK.id, customDecoded[NativeMotionPolicy.RETURN_STYLE])
        assertEquals(PanelMotion.Style.CENTER.id, customDecoded[PanelMotion.OPEN])
        assertEquals(PanelMotion.Style.SIDE.id, customDecoded[PanelMotion.CLOSE])
        val customImported = MotionDialogMemoryPrefs()
        Backup.applySelected(customImported, customDecoded, BackupCatalog.desktopFields(selected))
        assertEquals(AppTransitionMode.MASK, NativeMotionPolicy.readOpen(customImported))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readClose(customImported))
        assertFalse(NativeMotionPolicy.isOpenEnabled(customImported))
        assertEquals(NativeOpenStyle.SYSTEM, NativeMotionPolicy.openStyle(customImported))
        assertEquals(NativeReturnStyle.TASK, NativeMotionPolicy.returnStyle(customImported))
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.selection(customImported, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.SIDE, PanelMotion.selection(customImported, PanelMotion.CLOSE))
        assertNotNull(customDecoded[NativeMotionPolicy.OPEN_PREF_KEY])
    }
}
