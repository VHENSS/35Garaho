package zes.grh.core.anim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import zes.grh.ui.launcher.BackupParts
import zes.grh.core.anim.NativeWindowLaunch.Area
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.garaho.FactoryDefaults

class NativeMotionPolicyTest {

    @Test
    fun onlyTwoModesExistAndRealWindowIsCompletelyAbsentFromStable() {
        assertEquals(2, AppTransitionMode.values().size)
        assertEquals(2, NativeMotionPolicy.MODE_COUNT)
        assertEquals(2, MOTION_ENGINE_MODE_COUNT)
        assertEquals(listOf(AppTransitionMode.MASK, AppTransitionMode.NATIVE), AppTransitionMode.values().toList())

        val srcRoot = MotionDialogTestFiles.file("src/main/AndroidManifest.xml").parentFile!!
        val forbidden = listOf(
            "REAL_WINDOW",
            "真实动画",
            "真實動畫",
            "makeThumbnailScaleUpAnimation",
            "RemoteAnimationAdapter",
            "CONTROL_REMOTE_APP_TRANSITION_ANIMATIONS"
        )
        srcRoot.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "xml") }
            .forEach { file ->
                val text = file.readText(Charsets.UTF_8)
                for (token in forbidden) {
                    assertFalse(
                        "${file.name} must not expose hidden/disallowed token: $token",
                        text.contains(token)
                    )
                }
            }
    }

    @Test
    fun defaultsAndLegacyRealWindowFallbackWorkSafely() {
        val prefs = MotionDialogMemoryPrefs()
        // New built-in factory defaults: Native Animation + Center Zoom-In / Center Zoom-Out.
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readOpen(prefs))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readClose(prefs))
        assertTrue(NativeMotionPolicy.isNativeOpen(prefs))
        assertTrue(NativeMotionPolicy.isNativeClose(prefs))
        assertTrue(NativeMotionPolicy.isOpenEnabled(prefs))
        assertTrue(NativeMotionPolicy.isCloseEnabled(prefs))
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(prefs))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(prefs))
        assertEquals(NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE, NativeMotionPolicy.resolveHomeTheme(prefs))
        // Shared main-panel styles default to the symmetric Bottom Slide-In / Bottom Slide-Out
        // pair; App Open / Return above stay Native Center Zoom.
        assertEquals(zes.grh.garaho.PanelMotion.Style.VERTICAL, zes.grh.garaho.PanelMotion.effective(prefs, zes.grh.garaho.PanelMotion.OPEN))
        assertEquals(zes.grh.garaho.PanelMotion.Style.VERTICAL, zes.grh.garaho.PanelMotion.effective(prefs, zes.grh.garaho.PanelMotion.CLOSE))

        // Legacy Preview single key (`motion.engineMode = 1`) migrates safely to NATIVE without crashing.
        prefs.edit().putInt(NativeMotionPolicy.LEGACY_ENGINE_KEY, 1).apply()
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readOpen(prefs))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.readClose(prefs))

        // Legacy or out-of-range persisted values fall back cleanly.
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.fromPersistedId(1))
        assertEquals(AppTransitionMode.NATIVE, NativeMotionPolicy.fromPersistedId(2))
        assertEquals(AppTransitionMode.MASK, NativeMotionPolicy.fromPersistedId(0))
        assertEquals(AppTransitionMode.MASK, NativeMotionPolicy.fromPersistedId(-1))
        assertEquals(AppTransitionMode.MASK, NativeMotionPolicy.fromPersistedId(99))
    }

    @Test
    fun backupAndCatalogAcceptBothCurrentAndLegacyPreviewEngineKeys() {
        for (k in listOf(
            NativeMotionPolicy.OPEN_PREF_KEY,
            NativeMotionPolicy.CLOSE_PREF_KEY
        )) {
            assertTrue(Backup.portable(k))
            assertTrue(k in Backup.allPortableKeys())
            assertEquals(FactoryDefaults.MOTION_OPEN_ENGINE_MODE, BackupCatalog.defaultValue(k))
            assertTrue(
                "motion group must own $k",
                BackupCatalog.groups.first { it.id == "motion" }.leaves.any { k in it.keys }
            )
        }

        assertEquals(FactoryDefaults.NATIVE_OPEN_STYLE, BackupCatalog.defaultValue(NativeMotionPolicy.OPEN_STYLE))
        assertEquals(FactoryDefaults.NATIVE_RETURN_STYLE, BackupCatalog.defaultValue(NativeMotionPolicy.RETURN_STYLE))
        assertEquals(zes.grh.garaho.PanelMotion.Style.VERTICAL.id, BackupCatalog.defaultValue(zes.grh.garaho.PanelMotion.OPEN))
        assertEquals(zes.grh.garaho.PanelMotion.Style.VERTICAL.id, BackupCatalog.defaultValue(zes.grh.garaho.PanelMotion.CLOSE))
        assertEquals(true, BackupCatalog.defaultValue("motion.openEnabled"))
        assertEquals(true, BackupCatalog.defaultValue("motion.closeEnabled"))
        assertTrue(Backup.portable(NativeMotionPolicy.LEGACY_ENGINE_KEY))
        assertFalse(NativeMotionPolicy.LEGACY_ENGINE_KEY in Backup.allPortableKeys())
        // Importing a backup containing legacy `motion.engineMode` or split keys succeeds cleanly.
        val encoded = Backup.encode(mapOf(
            "tiles" to "[]",
            NativeMotionPolicy.OPEN_PREF_KEY to NativeMotionPolicy.MODE_NATIVE,
            NativeMotionPolicy.CLOSE_PREF_KEY to NativeMotionPolicy.MODE_MASK,
            NativeMotionPolicy.LEGACY_ENGINE_KEY to 2
        ))
        val decoded = Backup.decode(encoded)
        assertEquals(1, decoded[NativeMotionPolicy.OPEN_PREF_KEY])
        assertEquals(0, decoded[NativeMotionPolicy.CLOSE_PREF_KEY])
        assertFalse(decoded.containsKey(NativeMotionPolicy.LEGACY_ENGINE_KEY))
    }

    @Test
    fun homeThemeResolutionAndGlobalSwitchesAreExact() {
        // Default Mask -> HomeTheme (MASK_BOTH)
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.MASK_BOTH,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.MASK, AppTransitionMode.MASK,
                openEnabled = true, closeEnabled = true, allOff = false, lowPerf = false
            )
        )
        // Both Native -> HomeThemeNativeAnim (NATIVE_CLOSE covers open + close with zero anim_none)
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.NATIVE, AppTransitionMode.NATIVE,
                openEnabled = true, closeEnabled = true, allOff = false, lowPerf = false
            )
        )
        // Hybrid Open=Mask + Close=Native -> HomeThemeNativeAnim
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.MASK, AppTransitionMode.NATIVE,
                openEnabled = true, closeEnabled = true, allOff = false, lowPerf = false
            )
        )
        // Hybrid Open=Native + Close=Mask -> HomeThemeNativeOpen (suppresses close only)
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.NATIVE_OPEN_ONLY,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.NATIVE, AppTransitionMode.MASK,
                openEnabled = true, closeEnabled = true, allOff = false, lowPerf = false
            )
        )
        // Global allOff or lowPerf ALWAYS suppresses native system transitions back to MASK_BOTH (anim_none).
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.MASK_BOTH,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.NATIVE, AppTransitionMode.NATIVE,
                openEnabled = true, closeEnabled = true, allOff = true, lowPerf = false
            )
        )
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.MASK_BOTH,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.NATIVE, AppTransitionMode.NATIVE,
                openEnabled = true, closeEnabled = true, allOff = false, lowPerf = true
            )
        )
        // Disabled close master switch suppresses native close theme.
        assertEquals(
            NativeMotionPolicy.HomeThemeKind.NATIVE_OPEN_ONLY,
            NativeMotionPolicy.resolveHomeTheme(
                AppTransitionMode.NATIVE, AppTransitionMode.NATIVE,
                openEnabled = true, closeEnabled = false, allOff = false, lowPerf = false
            )
        )
    }

    @Test
    fun motionListModelHidesMaskRowsInNativeModeAndSupportsHybridCombinations() {
        // Both Native -> all mask-only & launcher-fake-style rows hide cleanly; drawer/unlock stay active.
        val bothNative = motionRows(MotionValues(
            openEngineMode = NativeMotionPolicy.MODE_NATIVE,
            closeEngineMode = NativeMotionPolicy.MODE_NATIVE
        ))
        val bothIds = bothNative.map { it.id }.toSet()
        for (hidden in listOf(
            MotionRowId.MASK_ICON_SIZE, MotionRowId.DRAWER_MASK_ICON_SIZE,
            MotionRowId.SHOW_ICON_OPEN, MotionRowId.SHOW_ICON_CLOSE,
            MotionRowId.MASK_DURATION, MotionRowId.MASK_COLOR,
            MotionRowId.MASK_EXIT_STYLE, MotionRowId.MASK_EXIT_DURATION, MotionRowId.MASK_EXIT_STATUS,
            MotionRowId.OPEN_STYLE, MotionRowId.OPEN_TILE_FADE, MotionRowId.NONHOME_OPEN,
            MotionRowId.CLOSE_STYLE, MotionRowId.FOLLOW_MODE, MotionRowId.CLOSE_TILE_FADE, MotionRowId.NONHOME_CLOSE
        )) {
            assertFalse("$hidden must be hidden when both Open & Close use Native mode", hidden in bothIds)
        }
        assertTrue(bothNative.any { it.id == MotionRowId.DRAWER_OPEN_STYLE && it.enabled })
        assertTrue(bothNative.any { it.id == MotionRowId.DRAWER_CLOSE_STYLE && it.enabled })
        assertTrue(bothNative.any { it.id == MotionRowId.OPEN_ENGINE_MODE && it.enabled })
        assertTrue(bothNative.any { it.id == MotionRowId.CLOSE_ENGINE_MODE && it.enabled })

        // Hybrid Open=Native + Close=Mask -> close mask rows remain active, open mask rows hide.
        val hybrid = motionRows(MotionValues(
            openEngineMode = NativeMotionPolicy.MODE_NATIVE,
            closeEngineMode = NativeMotionPolicy.MODE_MASK
        ))
        assertFalse(hybrid.any { it.id == MotionRowId.OPEN_STYLE })
        assertTrue(hybrid.any { it.id == MotionRowId.CLOSE_STYLE && it.enabled })
        assertTrue(hybrid.any { it.id == MotionRowId.MASK_COLOR && it.enabled })
        assertTrue(hybrid.any { it.id == MotionRowId.SHOW_ICON_CLOSE && it.enabled })
        assertTrue(hybrid.any { it.id == MotionRowId.SHOW_ICON_OPEN && !it.enabled })
    }

    @Test
    fun systemWindowsUseOnlyPublicLaunchOptionsAndSkipBothMaskPaths() {
        fun source(name: String) = MotionDialogTestFiles.file("src/main/java/zes/grh/$name.kt").readText()
        val home = source("ui/launcher/Home")
        val launch = home.substringAfter("private fun startNativeIntent").substringBefore("private fun startAppNative")
        assertTrue(launch.contains("if (options == null) startActivity(intent) else startActivity(intent, options)"))
        val windows = source("core/anim/NativeWindowLaunch")
        for (token in listOf("overridePendingTransition", "MaskExitController",
            "makeThumbnail", "addView(", "animate(", "drawBitmap(")) {
            assertFalse(token, (windows + launch).contains(token))
        }
        val slide = windows.substringAfter("if (style == NativeOpenStyle.SLIDE)").substringBefore("val icon =")
        assertTrue(slide.contains("ActivityOptions.makeCustomAnimation("))
        assertTrue(slide.contains("R.anim.panel_bottom_enter"))
        assertFalse(windows.replace(slide, "").contains("makeCustomAnimation("))
        assertTrue(windows.contains("ActivityOptions.makeScaleUpAnimation("))
        assertTrue(windows.contains("Build.VERSION.SDK_INT >= 23 && origin.reveal"))
        assertTrue(windows.contains("ActivityOptions.makeClipRevealAnimation("))
        val motion = source("core/anim/Motion")
        val fast = motion.substringAfter("// Native-to-native").substringBefore("configure(tileId)")
        assertTrue(fast.contains("launch(null)"))
        assertTrue(fast.contains("return"))
        assertFalse(fast.contains("attachMaskLayer"))
        assertTrue(motion.substringAfter("val returnNow =").substringBefore("when {")
            .contains("!NativeMotionPolicy.isNativeClose(prefs)"))
        val prefs = MotionDialogMemoryPrefs()
        NativeMotionPolicy.select(prefs, true, AppTransitionMode.NATIVE)
        prefs.edit().putInt("motion.maskExitStyle", 1).apply()
        assertFalse(MaskExitPolicy.shouldAnimate(prefs))
    }

    @Test fun legacyValuesNormalizeInPreferencesAndBothBackupFormats() {
        val policy = NativeMotionPolicy
        for (raw in listOf(1, 2, -1, 99, "REAL_WINDOW", "1", "invalid")) {
            val expected = policy.persisted(raw).id
            val prefs = MotionDialogMemoryPrefs()
            prefs.values[policy.LEGACY_ENGINE_KEY] = raw
            assertTrue(policy.readOpen(prefs).id in 0..1)
            assertTrue(policy.readClose(prefs).id in 0..1)
            val fields = JSONObject().put(policy.LEGACY_ENGINE_KEY, raw)
            val decoded = Backup.decodeFields(fields)
            val selected = BackupCatalog.leaves.filterValues { leaf ->
                leaf.keys.any { it in policy.engineKeys }
            }.keys
            Backup.expandLegacyMotion(fields)
            assertFalse(fields.has(policy.LEGACY_ENGINE_KEY))
            assertEquals(decoded, Backup.decodeFields(fields))
            prefs.values[policy.OPEN_PREF_KEY] = 1 - expected
            val merged = BackupParts.merge(prefs, decoded, selected, JSONObject())
            assertEquals(expected, merged[policy.OPEN_PREF_KEY])
            assertEquals(expected, merged[policy.CLOSE_PREF_KEY])
            assertEquals(merged, Backup.decode(Backup.encode(mapOf("tiles" to "[]",
                policy.LEGACY_ENGINE_KEY to raw))).filterKeys { it != "tiles" })
        }
    }

    @Test fun styleRoundTripIncludesEffectiveLegacyDefaultsWithoutExportingRetiredKeys() {
        val p = MotionDialogMemoryPrefs()
        val policy = NativeMotionPolicy
        p.values[policy.LEGACY_ENGINE_KEY] = 2
        for (style in NativeOpenStyle.entries) for (back in NativeReturnStyle.entries) {
            p.values[policy.OPEN_STYLE] = style.id
            p.values[policy.RETURN_STYLE] = back.id
            val selected = BackupCatalog.groups.first { it.id == "motion" }.leaves.map { it.id }.toSet()
            val exported = BackupCatalog.collectDesktop(p, selected)
            assertFalse(policy.LEGACY_ENGINE_KEY in exported)
            val groups = zes.grh.ui.launcher.BackupArchive.payloadJson(Backup.fieldsJson(exported), exported.keys).second
            val result = Backup.decodeFields(groups.getJSONObject("motion"))
            assertEquals(1, result[policy.OPEN_PREF_KEY])
            assertEquals(1, result[policy.CLOSE_PREF_KEY])
            assertEquals(style.id, result[policy.OPEN_STYLE])
            assertEquals(back.id, result[policy.RETURN_STYLE])
        }
    }

    @Test fun api21Through37OriginsUseVisibleIconPixelsAndNoOptionsForDefault() {
        val icon = Area(56, 618, 55, 55)
        for (sdk in 21..37) {
            fun origin(style: NativeOpenStyle, area: Area? = icon) =
                NativeWindowLaunch.origin(style, sdk, 480, 854, area)
            assertEquals(icon, origin(NativeOpenStyle.ICON)!!.area)
            assertEquals(null, origin(NativeOpenStyle.SYSTEM))
            assertEquals(null, origin(NativeOpenStyle.SLIDE))
            assertTrue(NativeOpenStyle.SLIDE in NativeOpenStyle.options(sdk))
            assertEquals(sdk >= 23, origin(NativeOpenStyle.REVEAL)!!.reveal)
            assertEquals(sdk >= 23, NativeOpenStyle.REVEAL in NativeOpenStyle.options(sdk))
            val bottom = origin(NativeOpenStyle.BOTTOM)!!
            assertEquals(854, bottom.area.y + bottom.area.height)
            assertEquals(sdk >= 23, bottom.reveal)
            assertEquals(origin(NativeOpenStyle.CENTER), origin(NativeOpenStyle.ICON, null))
            assertEquals(Area(0, 0, 30, 20), origin(NativeOpenStyle.ICON, Area(-10, -10, 40, 30))!!.area)
            assertEquals(origin(NativeOpenStyle.CENTER), origin(NativeOpenStyle.ICON, Area(500, 0, 55, 55)))
        }
    }

    @Test fun panelPairsAreIndependentAndPortableAndWidgetWindowsUseAppStyles() {
        val p = MotionDialogMemoryPrefs()
        val panel = zes.grh.garaho.PanelMotion
        val styles = zes.grh.garaho.PanelMotion.Style.entries
        val xml = MotionDialogTestFiles.file("src/main/res/values/panel_windows.xml").readText()
        val windows = xml.substringAfter("<array").substringBefore("</array>").lines().filter { "@style/" in it }
        assertEquals(styles.size * styles.size, windows.size)
        assertEquals(windows.size, windows.distinct().size)
        val selected = BackupCatalog.groups.first { it.id == "motion" }.leaves.map { it.id }.toSet()
        for (a in styles) for (b in styles) {
            p.edit().putInt(panel.OPEN, a.id).putInt(panel.CLOSE, b.id).apply()
            val data = Backup.decodeFields(Backup.fieldsJson(BackupCatalog.collectDesktop(p, selected)))
            assertEquals(a.id, data[panel.OPEN])
            assertEquals(b.id, data[panel.CLOSE])
        }
        NativeMotionPolicy.select(p, true, AppTransitionMode.NATIVE)
        NativeMotionPolicy.select(p, false, AppTransitionMode.NATIVE)
        p.edit().putInt(NativeMotionPolicy.OPEN_STYLE, NativeOpenStyle.SLIDE.id)
            .putInt(NativeMotionPolicy.RETURN_STYLE, NativeReturnStyle.CENTER.id).apply()
        assertEquals(zes.grh.garaho.PanelMotion.Style.VERTICAL, panel.widgetStyle(p, true))
        assertEquals(zes.grh.garaho.PanelMotion.Style.CENTER, panel.widgetStyle(p, false))
        NativeMotionPolicy.select(p, false, AppTransitionMode.MASK)
        assertEquals(zes.grh.garaho.PanelMotion.Style.NONE, panel.widgetStyle(p, false))
        assertEquals(zes.grh.garaho.PanelMotion.Style.SYSTEM, panel.effective(p, panel.CLOSE))
        p.edit().putBoolean(Fx.ALL_OFF, true).apply()
        assertEquals(zes.grh.garaho.PanelMotion.Style.NONE, panel.widgetStyle(p, true))
    }

    @Test fun nativeSelectionEnablesOnlySelectedDirectionAndRespectsAllOff() {
        val p = MotionDialogMemoryPrefs()
        val policy = NativeMotionPolicy
        policy.select(p, true, AppTransitionMode.NATIVE)
        assertTrue(p.getBoolean("motion.openEnabled", false))
        assertFalse(p.getBoolean("motion.closeEnabled", false))
        policy.select(p, false, AppTransitionMode.NATIVE)
        assertTrue(policy.useHomeWallpaper(p))
        p.values[policy.RETURN_STYLE] = NativeReturnStyle.TASK.id
        assertFalse(policy.useHomeWallpaper(p))
        p.values[policy.RETURN_STYLE] = NativeReturnStyle.HOME.id
        p.values[Fx.ALL_OFF] = true
        assertFalse(policy.useHomeWallpaper(p))
        assertFalse(policy.shouldUseNativeOpen(p, true, true))
        assertFalse(policy.shouldUseNativeClose(p, true, true))
    }
}
