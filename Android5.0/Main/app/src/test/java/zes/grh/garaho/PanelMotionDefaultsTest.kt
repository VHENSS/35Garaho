package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.R
import zes.grh.core.anim.MotionDialogMemoryPrefs
import zes.grh.core.anim.MotionDialogTestFiles
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.NativeOpenStyle
import zes.grh.core.anim.NativeReturnStyle
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog

/**
 * Contract for the main-panel factory defaults + the black-bottom-strip fix.
 *
 *  - Fresh installs (key absent) use the symmetric Bottom Slide-In / Bottom Slide-Out
 *    (PanelMotion.Style.VERTICAL) pair for BOTH main panel styles.
 *  - Existing saved prefs and `.vhlbackup` archives keep their stored ids (legacy CENTER etc.).
 *  - Settings sub-pages/sub-dialogs stay strictly 0ms (`PanelMotion.applyInstant`) and App
 *    Open / Return defaults are untouched.
 *  - Full-screen OEM_NATIVE dialogs match their window navigation-bar veil to the panel
 *    surface (`PanelNavBackdrop`) so no black strip can travel with an animating panel.
 */
class PanelMotionDefaultsTest {

    private val panel = PanelMotion
    private val vertical = PanelMotion.Style.VERTICAL
    private val center = PanelMotion.Style.CENTER

    @Test
    fun freshFactoryDefaultsAreSymmetricBottomSlidePair() {
        assertEquals("Bottom Slide-In = VERTICAL id", 0, vertical.id)
        assertEquals("Bottom Slide-Out = VERTICAL id", 0, vertical.id)
        assertEquals(vertical.id, FactoryDefaults.PANEL_OPEN_STYLE)
        assertEquals(vertical.id, FactoryDefaults.PANEL_CLOSE_STYLE)
        assertEquals(vertical, panel.defaultFor(panel.OPEN))
        assertEquals(vertical, panel.defaultFor(panel.CLOSE))
        // Symmetric pair: the open default and the close default are the same style family.
        assertEquals(panel.defaultFor(panel.OPEN), panel.defaultFor(panel.CLOSE))
        // Unknown-id fallback is the new factory pair, not the retired CENTER default.
        assertEquals(vertical, panel.DEFAULT)

        // Panel open/close option labels are now symmetric, distinct pairs per style.
        assertEquals(R.string.panel_slide_in, PanelMotion.Style.VERTICAL.enterLabel)
        assertEquals(R.string.panel_slide_out, PanelMotion.Style.VERTICAL.exitLabel)
        assertEquals(R.string.panel_zoom_in, PanelMotion.Style.CENTER.enterLabel)
        assertEquals(R.string.panel_zoom_out, PanelMotion.Style.CENTER.exitLabel)
        assertEquals(R.string.panel_side_in, PanelMotion.Style.SIDE.enterLabel)
        assertEquals(R.string.panel_side_out, PanelMotion.Style.SIDE.exitLabel)
        assertEquals(R.string.panel_fade_in, PanelMotion.Style.FADE.enterLabel)
        assertEquals(R.string.panel_fade_out, PanelMotion.Style.FADE.exitLabel)
        for (style in listOf(vertical, center, PanelMotion.Style.SIDE, PanelMotion.Style.FADE)) {
            assertNotEquals("${style.name} must not reuse one label for open & close", style.enterLabel, style.exitLabel)
        }
        // App open / return defaults are NOT part of this change.
        assertEquals(3, FactoryDefaults.NATIVE_OPEN_STYLE)
        assertEquals(2, FactoryDefaults.NATIVE_RETURN_STYLE)
        assertEquals(1, FactoryDefaults.MOTION_OPEN_ENGINE_MODE)
        assertEquals(1, FactoryDefaults.MOTION_CLOSE_ENGINE_MODE)
    }

    @Test
    fun absentKeysUseBottomPairAndExistingSavedPrefsAreStillHonoured() {
        val fresh = MotionDialogMemoryPrefs()
        assertEquals(vertical, panel.selection(fresh, panel.OPEN))
        assertEquals(vertical, panel.selection(fresh, panel.CLOSE))
        assertEquals(vertical, panel.effective(fresh, panel.OPEN))
        assertEquals(vertical, panel.effective(fresh, panel.CLOSE))
        // Widget pages are on the independent App Open/Return path (still Center zoom).
        assertEquals(center, panel.widgetStyle(fresh, opening = true))
        assertEquals(center, panel.widgetStyle(fresh, opening = false))

        // Legacy saved prefs (old factory CENTER / any other stored id) are read back verbatim.
        val saved = MotionDialogMemoryPrefs()
        saved.edit().putInt(panel.OPEN, center.id).putInt(panel.CLOSE, center.id).apply()
        assertEquals(center, panel.selection(saved, panel.OPEN))
        assertEquals(center, panel.selection(saved, panel.CLOSE))
        // Pairs are independent: storing only OPEN leaves CLOSE on the fresh default.
        val halfSaved = MotionDialogMemoryPrefs()
        halfSaved.edit().putInt(panel.OPEN, center.id).apply()
        assertEquals(center, panel.selection(halfSaved, panel.OPEN))
        assertEquals(vertical, panel.selection(halfSaved, panel.CLOSE))

        // Every stable enum id round-trips through prefs for both keys.
        for (style in PanelMotion.Style.entries) {
            val p = MotionDialogMemoryPrefs()
            p.edit().putInt(panel.OPEN, style.id).putInt(panel.CLOSE, style.id).apply()
            assertEquals(style, panel.selection(p, panel.OPEN))
            assertEquals(style, panel.selection(p, panel.CLOSE))
        }

        // Out-of-range persisted ids fall back to the new default (no crash).
        val junk = MotionDialogMemoryPrefs()
        junk.edit().putInt(panel.OPEN, 99).putInt(panel.CLOSE, -3).apply()
        assertEquals(vertical, panel.selection(junk, panel.OPEN))
        assertEquals(vertical, panel.selection(junk, panel.CLOSE))

        // Global motion switches still force NONE without rewriting the stored choice.
        val allOff = MotionDialogMemoryPrefs()
        allOff.edit().putInt(panel.OPEN, center.id).putBoolean("motion.allOff", true).apply()
        assertEquals(PanelMotion.Style.NONE, panel.effective(allOff, panel.OPEN))
        assertEquals(center, panel.selection(allOff, panel.OPEN))
    }

    @Test
    fun backupCatalogDefaultsAreBottomPairAndLegacyArchivesRoundTrip() {
        assertEquals(vertical.id, BackupCatalog.defaultValue(panel.OPEN))
        assertEquals(vertical.id, BackupCatalog.defaultValue(panel.CLOSE))

        val leafIds = BackupCatalog.groups.first { it.id == "motion" }.leaves.map { it.id }.toSet()
        val defaults = BackupCatalog.collectDesktop(MotionDialogMemoryPrefs(), leafIds)
        assertEquals(vertical.id, defaults[panel.OPEN])
        assertEquals(vertical.id, defaults[panel.CLOSE])

        // A legacy .vhlbackup that still carries CENTER/SIDE must survive unchanged.
        val archive = Backup.encode(mapOf(
            "tiles" to "[]",
            panel.OPEN to center.id,
            panel.CLOSE to PanelMotion.Style.SIDE.id
        ))
        val decoded = Backup.decode(archive)
        assertEquals(center.id, decoded[panel.OPEN])
        assertEquals(PanelMotion.Style.SIDE.id, decoded[panel.CLOSE])

        val imported = MotionDialogMemoryPrefs()
        Backup.applySelected(imported, decoded, BackupCatalog.desktopFields(leafIds))
        assertEquals(center, panel.selection(imported, panel.OPEN))
        assertEquals(PanelMotion.Style.SIDE, panel.selection(imported, panel.CLOSE))

        // A fresh default export/import yields the symmetric bottom pair.
        val importedDefault = MotionDialogMemoryPrefs()
        Backup.applySelected(importedDefault, Backup.decode(Backup.encode(defaults + ("tiles" to "[]"))),
            BackupCatalog.desktopFields(leafIds))
        assertEquals(vertical, panel.selection(importedDefault, panel.OPEN))
        assertEquals(vertical, panel.selection(importedDefault, panel.CLOSE))
    }

    @Test
    fun panelNavBackdropIsAnimationAwareOpaqueWithTransparentTransitions() {
        val light = 0xFFFFFFFF.toInt()
        val dark = 0xFF121212.toInt()
        // Full-screen OEM_NATIVE dialogs: resting nav veil is opaque black (readable F-03L
        // white OEM labels; hidden under KYF42/KYF31 bars). KeypadDialog temporarily makes it
        // transparent only while a PanelMotion window animation is running.
        for (surface in listOf(light, dark, 0xFFF2F5F8.toInt(), 0xFF14181F.toInt(), 0)) {
            assertEquals(android.graphics.Color.BLACK, PanelNavBackdrop.colorFor(true, true, surface))
        }
        val dialogSrc = MotionDialogTestFiles.file("src/main/java/zes/grh/core/keypad/KeypadDialog.kt").readText()
        assertTrue("animation toggles nav veil transparent", dialogSrc.contains("navAnimating = fullscreenWindow && w.attributes.windowAnimations != 0"))
        assertTrue("nav veil restored to black after animation", dialogSrc.contains("window?.navigationBarColor = Color.BLACK"))
        assertTrue("dismiss hides nav veil during exit animation", dialogSrc.contains("window?.navigationBarColor = Color.TRANSPARENT"))
        // APP_CUSTOM hides the nav bar; floating dialogs keep shared chrome untouched.
        assertNull(PanelNavBackdrop.colorFor(true, false, light))
        assertNull(PanelNavBackdrop.colorFor(false, true, light))
        assertNull(PanelNavBackdrop.colorFor(false, false, light))
    }

    @Test
    fun keypadDialogOverridesInWindowNavVeilWithTransparentPolicy() {
        val src = MotionDialogTestFiles.file("src/main/java/zes/grh/core/keypad/KeypadDialog.kt").readText()
        val chromeAt = src.indexOf("SystemBarsHelper.applyDialogWindowChrome(")
        val policyAt = src.indexOf("PanelNavBackdrop.colorFor(fullscreenWindow, oemNative, windowBgColor)")
        val applyAt = src.indexOf("win.navigationBarColor = target")
        assertTrue("KeypadDialog must still apply the shared dialog chrome", chromeAt > 0)
        assertTrue("KeypadDialog must resolve the menu-bar veil via PanelNavBackdrop", policyAt > 0)
        assertTrue("KeypadDialog must write the surface-matched navigationBarColor", applyAt > 0)
        assertTrue("the surface override must run AFTER applyDialogWindowChrome", policyAt > chromeAt)
        assertTrue("the surface override must write window.navigationBarColor", applyAt > policyAt)
        // OEM_NATIVE is detected via the shared effective engine, not assumed.
        assertTrue(src.contains("OemSoftkeyBridge.effectiveEngine(hostActivity, sc, win) == SoftkeyBarEngine.OEM_NATIVE"))
        // APP_CUSTOM keeps hiding the system nav; we did not touch the shared dialogSpec chrome.
        assertTrue(src.contains("SystemBarsHelper.DialogAppearance("))
    }

    @Test
    fun settingsSubPagesStayStrictlyInstantAndMainPanelsUsePanelMotion() {
        val motion = MotionDialogTestFiles.file("src/main/java/zes/grh/garaho/PanelMotion.kt").readText()
        assertTrue(motion.contains("fun applyInstant(dialog: Dialog) {"))
        val instantBody = motion.substringAfter("fun applyInstant(dialog: Dialog) {").substringBefore("\n    }")
        assertTrue("applyInstant must be a strict 0ms NONE/NONE pair",
            instantBody.contains("set(dialog, Style.NONE, Style.NONE)"))
        assertTrue(instantBody.contains("win.setWindowAnimations(0)") || motion.contains("win.setWindowAnimations(0)"))

        // Settings main uses the animated top-level pair; sub-pages/sub-dialogs remain instant.
        val settings = MotionDialogTestFiles.file(
            "src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt").readText()
        assertTrue(settings.contains("PanelMotion.apply(dialog, prefs)"))
        assertTrue("Settings sub-dialogs must still use applyInstant",
            Regex("PanelMotion\\.applyInstant\\(dialog\\)").findAll(settings).count() >= 2)
        assertTrue("Settings panel style rows rebuild instantly (no slide on the picker itself)",
            settings.contains("PanelMotion.applyInstant(dialog)"))

        // Control Center (the other direct top-level panel) keeps the shared pair too.
        val cc = MotionDialogTestFiles.file("src/main/java/zes/grh/garaho/ControlCenterScreen.kt").readText()
        assertTrue("Control Center must keep the top-level panel pair", cc.contains("PanelMotion.apply(dialog, prefs)"))
        // Weather Detail + Music Control are MAIN PANELS: their default route in DetailTransitions
        // takes the shared panel pair, so fresh installs slide them bottom-in / bottom-out.
        val music = MotionDialogTestFiles.file("src/main/java/zes/grh/garaho/MusicControlScreen.kt").readText()
        assertTrue("Music Control must opt into the main-panel route",
            music.contains("DetailTransitions(activity, dialog, prefs, \"music\", originRect, mainPanel = true)"))
        val pages = MotionDialogTestFiles.file("src/main/java/zes/grh/garaho/DetailPages.kt").readText()
        assertTrue("Weather Detail must opt into the main-panel route",
            pages.contains("DetailTransitions(activity, dlg, prefs, \"weather\", originRect, mainPanel = true)"))
        // The calendar detail keeps the App Open/Return mapping (no mainPanel flag).
        assertTrue("calendar detail keeps the App Open/Return route",
            pages.contains("DetailTransitions(activity, dlg, prefs, \"calendar\", originRect)"))
        val transitions = MotionDialogTestFiles.file(
            "src/main/java/zes/grh/garaho/DetailTransitions.kt").readText()
        assertTrue("main panels take the shared panel pair on the default route",
            transitions.contains("if (usesPanelPair(mainPanel, anchored, custom)) {") &&
                transitions.contains("val (enter, exit) = PanelMotion.detailPair(prefs)") &&
                transitions.contains("PanelMotion.applyPair(dialog, enter, exit)"))
        assertTrue("origin-anchored App styles and Mask motion keep the old widget route",
            transitions.contains("PanelMotion.applyWidget(dialog, prefs, anchored)"))
    }

    @Test
    fun weatherAndMusicFollowTheSharedPanelPairOnTheDefaultRoute() {
        // Route selection: only main-panel detail pages without an origin-anchored App style or
        // launcher Mask motion take the shared panel pair. Calendar / app launches never do.
        assertTrue(DetailTransitions.usesPanelPair(mainPanel = true, anchored = false, custom = false))
        assertTrue("Weather/Music default route", DetailTransitions.usesPanelPair(true, false, false))
        assertFalse("calendar detail stays on App Open/Return styles",
            DetailTransitions.usesPanelPair(mainPanel = false, anchored = false, custom = false))
        assertFalse("explicit origin-anchored App open style (icon/reveal/bottom) still wins",
            DetailTransitions.usesPanelPair(mainPanel = true, anchored = true, custom = false))
        assertFalse("launcher Mask motion still wins",
            DetailTransitions.usesPanelPair(mainPanel = true, anchored = false, custom = true))

        val fresh = MotionDialogMemoryPrefs()
        // Fresh/absent keys -> Bottom Slide-In on open and Bottom Slide-Out on close.
        assertEquals(PanelMotion.Style.VERTICAL to PanelMotion.Style.VERTICAL, PanelMotion.detailPair(fresh))

        // Existing saved panel prefs (e.g. legacy CENTER/SIDE) are honoured for these panels.
        val saved = MotionDialogMemoryPrefs()
        saved.edit().putInt(PanelMotion.OPEN, PanelMotion.Style.CENTER.id)
            .putInt(PanelMotion.CLOSE, PanelMotion.Style.SIDE.id).apply()
        assertEquals(PanelMotion.Style.CENTER to PanelMotion.Style.SIDE, PanelMotion.detailPair(saved))

        // App Opening / Return defaults for normal app tiles are untouched (Native + Center zoom).
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(fresh))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(fresh))
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.widgetStyle(fresh, opening = true))
        assertEquals(PanelMotion.Style.CENTER, PanelMotion.widgetStyle(fresh, opening = false))

        // Explicit App Open / Return settings keep working for normal app tiles (and for the
        // calendar detail), while the main-panel route still reads the panel prefs.
        val appSlides = MotionDialogMemoryPrefs()
        appSlides.edit()
            .putInt(NativeMotionPolicy.OPEN_STYLE, NativeOpenStyle.SLIDE.id)
            .putInt(NativeMotionPolicy.RETURN_STYLE, NativeReturnStyle.HOME.id)
            .apply()
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.widgetStyle(appSlides, opening = true))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.widgetStyle(appSlides, opening = false))
        // The main-panel route is independent of App Open/Return: fresh panel prefs stay vertical.
        assertEquals(PanelMotion.Style.VERTICAL to PanelMotion.Style.VERTICAL, PanelMotion.detailPair(appSlides))

        // The existing per-direction switches (motion.openEnabled / motion.closeEnabled) are
        // still honoured for these detail pages; absent keys default ON -> factory slide pair.
        val openOff = MotionDialogMemoryPrefs()
        openOff.edit().putBoolean("motion.openEnabled", false).apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.VERTICAL, PanelMotion.detailPair(openOff))
        val closeOff = MotionDialogMemoryPrefs()
        closeOff.edit().putBoolean("motion.closeEnabled", false).apply()
        assertEquals(PanelMotion.Style.VERTICAL to PanelMotion.Style.NONE, PanelMotion.detailPair(closeOff))
        val bothOff = MotionDialogMemoryPrefs()
        bothOff.edit().putBoolean("motion.openEnabled", false).putBoolean("motion.closeEnabled", false).apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.NONE, PanelMotion.detailPair(bothOff))

        // A direction explicitly set to the launcher Mask engine keeps NONE in the window pair
        // (the mask animation is drawn by DetailTransitions itself); the native direction still
        // uses the panel style.
        val maskOpen = MotionDialogMemoryPrefs()
        maskOpen.edit().putInt(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.MODE_MASK).apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.VERTICAL, PanelMotion.detailPair(maskOpen))
        val maskClose = MotionDialogMemoryPrefs()
        maskClose.edit().putInt(NativeMotionPolicy.CLOSE_PREF_KEY, NativeMotionPolicy.MODE_MASK).apply()
        assertEquals(PanelMotion.Style.VERTICAL to PanelMotion.Style.NONE, PanelMotion.detailPair(maskClose))
        val fullMask = MotionDialogMemoryPrefs()
        fullMask.edit()
            .putInt(NativeMotionPolicy.OPEN_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .putInt(NativeMotionPolicy.CLOSE_PREF_KEY, NativeMotionPolicy.MODE_MASK)
            .apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.NONE, PanelMotion.detailPair(fullMask))

        // Global all-off / low-perf still collapses the panel route to the 0ms NONE pair.
        val off = MotionDialogMemoryPrefs()
        off.edit().putBoolean("motion.allOff", true).apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.NONE, PanelMotion.detailPair(off))
        val lowPerf = MotionDialogMemoryPrefs()
        lowPerf.edit().putBoolean("perf.lowSpecMode", true).apply()
        assertEquals(PanelMotion.Style.NONE to PanelMotion.Style.NONE, PanelMotion.detailPair(lowPerf))
    }

    @Test
    fun panelStyleLabelsExistInAll14LocalesAndRemainSymmetric() {
        val required = listOf(
            "panel_slide_in", "panel_slide_out", "panel_zoom_in", "panel_zoom_out",
            "panel_fade_in", "panel_fade_out", "panel_side_in", "panel_side_out"
        )
        for (locale in MotionDialogTestFiles.localeDirs) {
            val map = MotionDialogTestFiles.stringResources(
                MotionDialogTestFiles.file("src/main/res/$locale/native_window.xml"))
            for (key in required) {
                assertTrue("$locale native_window.xml missing $key", !map[key].isNullOrBlank())
            }
            for (style in listOf("slide", "zoom", "fade", "side")) {
                assertNotEquals("$locale $style open/close must be a symmetric but distinct pair",
                    map["panel_${style}_in"], map["panel_${style}_out"])
            }
            // The Native launch/return labels still exist for Home/App targets.
            for (key in listOf("native_bottom_slide", "native_home_return", "native_center", "native_center_return")) {
                assertTrue("$locale missing $key", !map[key].isNullOrBlank())
            }
        }
        val cn = MotionDialogTestFiles.stringResources(
            MotionDialogTestFiles.file("src/main/res/values-zh-rCN/native_window.xml"))
        assertEquals("底部滑入", cn["panel_slide_in"])
        assertEquals("底部滑出", cn["panel_slide_out"])
    }

    @Test
    fun appDrawnSoftkeyBarMatchesThePanelSurfaceInEveryMainPanel() {
        // Every full-screen main panel themes its app-drawn SoftkeyBarView with the same surface /
        // ink / accent as the panel itself (so APP_CUSTOM mode can never show a foreign dark bar).
        for (file in listOf(
            "src/main/java/zes/grh/garaho/ControlCenterScreen.kt",
            "src/main/java/zes/grh/garaho/MusicControlScreen.kt",
            "src/main/java/zes/grh/garaho/DetailPages.kt",
            "src/main/java/zes/grh/garaho/GarahoSettingsScreen.kt"
        )) {
            val src = MotionDialogTestFiles.file(file).readText()
            assertTrue("$file must theme its SoftkeyBarView with the panel surface",
                src.contains("applyTheme(surfaceColor, inkColor, accentColor)"))
        }
        val bar = MotionDialogTestFiles.file("src/main/java/zes/grh/core/keypad/SoftkeyBarView.kt").readText()
        // Follow-theme surface is the default unless the user explicitly picked a custom bar colour.
        assertTrue(bar.contains("val baseBg = if (config.bgColor != 0) config.bgColor else themeSurface"))
        // Follow-Home panels keep the bar transparent so the blurred backdrop flows through it.
        assertTrue(bar.contains("if (!translucentBackdrop)"))
        val dialog = MotionDialogTestFiles.file("src/main/java/zes/grh/core/keypad/KeypadDialog.kt").readText()
        assertTrue("dialog binds the bar's follow-home translucency from the shared chrome",
            dialog.contains("bar.translucentBackdrop = followBackdrop"))
    }

    @Test
    fun existingPanelMotionBehaviorForAnimationTargetsIsUntouched() {
        val p = MotionDialogMemoryPrefs()
        // The App-level switches keep their own semantics: legacy CENTER stored values still work.
        p.edit()
            .putInt(NativeMotionPolicy.OPEN_STYLE, 5) // SLIDE
            .putInt(NativeMotionPolicy.RETURN_STYLE, 2) // CENTER
            .apply()
        // Widget pages read only the app open/return styles, never the panel prefs.
        assertEquals(PanelMotion.Style.VERTICAL, panel.widgetStyle(p, opening = true))
        assertEquals(PanelMotion.Style.CENTER, panel.widgetStyle(p, opening = false))
    }
}
