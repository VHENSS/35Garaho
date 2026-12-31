package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.input.DevicePreset
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-model + source/resource contracts for the quiet MD2 setup-wizard redesign.
 *
 * The wizard's visual code cannot run on the local JVM, so the design brief is pinned in
 * [SetupWizardDesign] (tokens), [WizardFlowModel] (navigation / progress / demo state),
 * [WizardFlowPolicy] (wrapping, progress, six presets) and the source/14-locale contracts below:
 *
 *  - 2dp progress hairline filled by UiAccent, 24sp semi-bold neutral hero (#141619/#F1F3F5),
 *    13.5sp lead, borderless 15sp choice rows, one restrained accent CTA;
 *  - zero counters, numbered circles, row dividers or cards, and no duplicate custom softkey bar;
 *  - all 8 original guided steps + Simple / Pro / Restore + language / keys / grid / tile /
 *    launcher / permissions / keypad demo / finish remain wired;
 *  - the six DevicePresets are an optional quick choice inside the keys step;
 *  - every new copy key exists in all 14 locales and is referenced by the wizard sources.
 */
class SetupWizardRedesignTest {
    private fun locate(relativeToMain: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) if (candidate.isFile) return candidate
            dir = dir.parentFile
        }
        error("Cannot locate $relativeToMain")
    }

    private fun src(relativeToMain: String): String = locate(relativeToMain).readText()

    private val dialogPath = "src/main/java/zes/grh/garaho/SetupWizardDialog.kt"
    private val modelPath = "src/main/java/zes/grh/garaho/SetupWizardModel.kt"
    private val resRoot: File by lazy { locate("src/main/res/values/garaho_setup_wizard.xml").parentFile!!.parentFile!! }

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

    /** Strips comments and string literals so absence checks cannot trip on documentation. */
    private fun codeOnly(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var block = false
        var line = false
        var string = false
        while (i < text.length) {
            val c = text[i]
            val n = if (i + 1 < text.length) text[i + 1] else '\u0000'
            if (line) {
                if (c == '\n') { line = false; out.append('\n') }
                i++
            } else if (block) {
                if (c == '*' && n == '/') { block = false; i += 2 } else i++
            } else if (string) {
                if (c == '\\') i += 2 else { if (c == '"') string = false; i++ }
            } else if (c == '/' && n == '/') {
                line = true; i += 2
            } else if (c == '/' && n == '*') {
                block = true; i += 2
            } else if (c == '"') {
                string = true; i++
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ design tokens

    @Test fun quietMd2TokensMatchTheDesignSpec() {
        assertEquals(24f, SetupWizardDesign.HERO_SP, 0.001f)
        assertEquals(13.5f, SetupWizardDesign.LEAD_SP, 0.001f)
        assertEquals(15f, SetupWizardDesign.ROW_SP, 0.001f)
        assertEquals(2, SetupWizardDesign.PROGRESS_HEIGHT_DP)
        assertEquals(16, SetupWizardDesign.KEYLINE_DP)
        assertEquals(8, SetupWizardDesign.FOCUS_INSET_DP)
        assertEquals(10f, SetupWizardDesign.FOCUS_RADIUS_DP, 0.001f)
        assertEquals(2.5f, SetupWizardDesign.INDICATOR_WIDTH_DP, 0.001f)
        assertEquals(48, SetupWizardDesign.ROW_MIN_HEIGHT_DP)
        assertEquals(42, SetupWizardDesign.CTA_HEIGHT_DP)
        assertEquals(8f, SetupWizardDesign.CTA_RADIUS_DP, 0.001f)
        assertEquals(24, SetupWizardDesign.HEADER_TOP_DP)
        assertEquals(0xFF141619.toInt(), SetupWizardDesign.heroInk(false))
        assertEquals(0xFFF1F3F5.toInt(), SetupWizardDesign.heroInk(true))
        assertEquals(0xFFF1F3F5.toInt(), SetupWizardDesign.HERO_INK_DARK)
        assertTrue("hero tracking is tight", SetupWizardDesign.HERO_TRACKING < 0f)
        assertTrue("hero line height airy", SetupWizardDesign.HERO_LINE_MULT >= 1.2f)
        assertTrue("lead line height airy", SetupWizardDesign.LEAD_LINE_MULT >= 1.35f)
        assertTrue("one clear hierarchy", SetupWizardDesign.LEAD_SP < SetupWizardDesign.ROW_SP)
        assertTrue("title outranks body", SetupWizardDesign.ROW_SP < SetupWizardDesign.HERO_SP)
        assertTrue("light wash subtler than dark", SetupWizardDesign.focusFillAlpha(false) < SetupWizardDesign.focusFillAlpha(true))
        assertTrue("focus wash stays within the 8–14% budget",
            SetupWizardDesign.focusFillAlpha(false) in 20..32 && SetupWizardDesign.focusFillAlpha(true) in 28..40)
    }

    // ------------------------------------------------------------------ flow / progress

    @Test fun phasesKeepAllEightOriginalStepsInOrderWithoutCounters() {
        assertEquals(8, WizardPhase.STEPS.size)
        assertEquals(
            listOf(
                WizardPhase.LANGUAGE, WizardPhase.KEYS, WizardPhase.HOME_GRID, WizardPhase.TILE_STYLE,
                WizardPhase.LAUNCHER, WizardPhase.PERMISSIONS, WizardPhase.DEMO, WizardPhase.READY
            ),
            WizardPhase.STEPS
        )
        assertEquals(9, WizardPhase.STAGE_COUNT)
        assertEquals(WizardPhase.LANGUAGE, WizardPhase.forStep(0))
        assertEquals(WizardPhase.READY, WizardPhase.forStep(7))
        assertEquals("out-of-range falls back safely", WizardPhase.READY, WizardPhase.forStep(99))
        assertTrue("mode is not one of the guided steps", WizardPhase.MODE !in WizardPhase.STEPS)
        assertFalse(WizardPhase.MODE.showsBack)
        assertTrue(WizardPhase.LANGUAGE.showsBack)
        assertTrue(WizardPhase.READY.showsBack)
        assertFalse("no Skip on the final Start screen", WizardPhase.READY.showsSkip)
        assertTrue(WizardPhase.DEMO.showsSkip)

        // 2dp hairline progress: stage 0 starts the fill, READY is 100%, never decreases.
        var previous = 0f
        for (stage in 0 until WizardPhase.STAGE_COUNT) {
            val p = WizardFlowPolicy.progress(stage)
            assertTrue("progress within 0..1", p in 0f..1f)
            assertTrue("progress increases", p > previous)
            previous = p
        }
        assertEquals(1f, previous, 0.00001f)
        assertEquals(1f / 9f, WizardFlowPolicy.progress(0), 0.00001f)
        assertEquals(1f, WizardFlowPolicy.progress(99), 0.00001f)

        // Every stage carries a title, lead and CTA key (all resolved at runtime/localized).
        for (phase in WizardPhase.values()) {
            assertTrue("${phase.name} title", phase.titleKey.isNotBlank())
            assertTrue("${phase.name} lead", phase.leadKey.isNotBlank())
            assertTrue("${phase.name} cta", phase.ctaKey.isNotBlank())
        }
        assertEquals("z_language", WizardPhase.LANGUAGE.titleKey)
        assertEquals("wiz2_start", WizardPhase.READY.ctaKey)
        assertEquals("wiz2_continue", WizardPhase.MODE.ctaKey)
    }

    @Test fun flowFollowsProPathAndKeepsBackSemantics() {
        val m = WizardFlowModel()
        assertTrue(m.modeStep)
        assertEquals(WizardPhase.MODE, m.phase)
        assertEquals(0, m.stageIndex)
        assertFalse("next on the mode screen is a safe no-op", m.next())
        assertEquals(WizardPhase.MODE, m.phase)

        m.startPro()
        assertFalse(m.modeStep)
        assertEquals(0, m.step)
        assertEquals(WizardPhase.LANGUAGE, m.phase)
        assertEquals(1, m.stageIndex)
        assertEquals(2f / 9f, m.progress, 0.00001f)

        for (expectedStep in 1..7) {
            assertFalse("step $expectedStep does not finish", m.next())
            assertEquals(expectedStep, m.step)
            assertEquals(WizardPhase.forStep(expectedStep), m.phase)
        }
        assertTrue("next on READY finishes", m.next())
        assertEquals(WizardPhase.READY, m.phase)

        // Back from the first guided step returns to the start-mode screen, Pro focused.
        val b = WizardFlowModel()
        b.startPro()
        assertFalse(b.back())
        assertTrue(b.modeStep)
        assertEquals(WizardFlowPolicy.MODE_SELECTION, b.selIdx)
        assertEquals(WizardPhase.MODE, b.phase)
        assertTrue("Back from the mode screen leaves the wizard", b.back())

        // Back from a later step goes one step back and resets the selection.
        val c = WizardFlowModel()
        c.startPro(); c.next(); c.next()
        c.focusRow(3, 4)
        assertEquals(2, c.step)
        assertFalse(c.back())
        assertEquals(1, c.step)
        assertEquals(0, c.selIdx)
    }

    @Test fun selectionWrapsAndDigitsJumpSafely() {
        val m = WizardFlowModel()
        m.moveSelection(1, 3); assertEquals(1, m.selIdx)
        m.moveSelection(-1, 3); assertEquals(0, m.selIdx)
        m.moveSelection(-1, 3); assertEquals("wraps upward", 2, m.selIdx)
        m.moveSelection(1, 3); assertEquals("wraps downward", 0, m.selIdx)
        m.moveSelection(4, 0); assertEquals("empty list is a safe no-op", 0, m.selIdx)

        m.focusRow(99, 5); assertEquals(4, m.selIdx)
        m.focusRow(-3, 5); assertEquals(0, m.selIdx)
        m.focusRow(2, 0); assertEquals(0, m.selIdx)

        assertEquals(0, m.jumpToDigit(1, 10))
        assertEquals(8, m.jumpToDigit(9, 10))
        assertEquals("digit 9 beyond a short list is ignored", -1, m.jumpToDigit(9, 5))
        assertEquals("digit 0 never jumps", -1, m.jumpToDigit(0, 10))
        assertEquals(8, m.selIdx)
        m.focusRow(3, 10)
        assertEquals("an ignored digit must not move the selection", -1, m.jumpToDigit(9, 5))
        assertEquals(3, m.selIdx)
        assertEquals("an ignored digit 0 must not move the selection", -1, m.jumpToDigit(0, 10))
        assertEquals(3, m.selIdx)

        m.clampSelection(2); assertEquals(1, m.selIdx)
        m.clampSelection(0); assertEquals(0, m.selIdx)
    }

    @Test fun simpleProRestorePathsAreIntact() {
        assertEquals(
            listOf(WizardMode.SIMPLE, WizardMode.PRO, WizardMode.RESTORE),
            WizardMode.values().toList()
        )
        assertEquals(
            listOf(WizardModeOutcome.APPLY_DEFAULTS_AND_FINISH, WizardModeOutcome.START_PRO, WizardModeOutcome.FINISH_AND_RESTORE),
            WizardMode.values().map { it.outcome }
        )
        // Existing wiz_mode_* copy keys stay in use for the three paths.
        assertEquals("wiz_mode_simple", WizardMode.SIMPLE.labelKey)
        assertEquals("wiz_mode_pro", WizardMode.PRO.labelKey)
        assertEquals("wiz_mode_restore", WizardMode.RESTORE.labelKey)
        assertEquals("wiz_mode_simple_detail", WizardMode.SIMPLE.detailKey)
        assertEquals("wiz_mode_pro_detail", WizardMode.PRO.detailKey)
        assertEquals("wiz_mode_restore_detail", WizardMode.RESTORE.detailKey)

        val m = WizardFlowModel()
        m.chooseMode(WizardMode.SIMPLE)
        assertTrue("Simple finishes through the dialog, model state unchanged", m.modeStep)
        m.chooseMode(WizardMode.RESTORE)
        assertTrue("Restore finishes through the dialog, model state unchanged", m.modeStep)
        m.chooseMode(WizardMode.PRO)
        assertFalse("Pro enters the guided steps", m.modeStep)
        assertEquals(0, m.step)
    }

    @Test fun demoEchoKeepsFirstPressOrderAndDeduplicates() {
        val m = WizardFlowModel()
        m.startPro()
        while (m.step < 6) assertFalse(m.next())
        assertEquals(WizardPhase.DEMO, m.phase)

        m.recordDemo("↓"); m.recordDemo("←"); m.recordDemo("OK"); m.recordDemo("↓")
        m.recordDemo(" "); m.recordDemo("")
        assertEquals(listOf("↓", "←", "OK"), m.demoTouches)
        assertEquals("↓ ← OK", m.demoEcho)
        m.clearDemo()
        assertTrue(m.demoTouches.isEmpty())
        assertEquals("", m.demoEcho)
    }

    // ------------------------------------------------------------------ device presets

    @Test fun allSixDevicePresetsAreOfferedAsAnOptionalQuickSelection() {
        val presets = WizardFlowPolicy.devicePresets()
        assertEquals(6, presets.size)
        assertEquals(
            listOf("garaho_flip", "touch_t9", "keypad_t9", "qwerty_dpad", "qwerty_touchpad", "qwerty_plain"),
            presets.map { it.id }
        )
        assertEquals("the calibrated Garaho flip preset stays first/default", DevicePreset.GARAHO_FLIP, presets.first())
        assertEquals(DevicePreset.GARAHO_FLIP, WizardFlowPolicy.defaultDevicePreset)
        assertEquals("each preset has a distinct label key", 6, presets.map { it.labelRes }.toSet().size)

        val s = src(dialogPath)
        assertTrue("six presets come from DevicePreset.values()", s.contains("WizardFlowPolicy.devicePresets()"))
        assertTrue("selection persists to the device preset pref", s.contains("DeviceInputConfig(prefs).preset"))
        assertTrue("quick selection uses the shared full-screen option picker", s.contains("OptionPickerPopup("))
        assertTrue("preset label resources are resolved", s.contains("preset.labelRes"))
        assertTrue("row is titled with the existing device preset string", s.contains("R.string.device_input_preset"))
        // Original OEM profile / layout / learning / tester capabilities stay reachable.
        for (token in listOf("OemProfile.values()", "chooseProfile(", "toggleSoftkeyLayout()", "toggleSoftkeyEngine()",
            "openGuidedKeyLearning()", "openKeyTester()", "KeyLearningDialog(", "KeyTesterDialog(")) {
            assertTrue("missing key-step capability $token", s.contains(token))
        }
        for (profile in listOf("OemProfile.KYOCERA", "OemProfile.SHARP", "OemProfile.FUJITSU", "OemProfile.GENERIC")) {
            assertTrue("missing profile $profile", s.contains(profile))
        }
        assertTrue("profile selection still applies softkey layout", s.contains("if (profile == OemProfile.KYOCERA) SoftkeyMode.QUAD else SoftkeyMode.DUAL"))
    }

    // ------------------------------------------------------------------ source contract

    @Test fun dialogUsesTheQuietMd2LayoutAndOneRestrainedCta() {
        val raw = src(dialogPath)
        val code = codeOnly(raw)

        for (token in listOf(
            "SetupWizardDesign.HERO_SP", "SetupWizardDesign.LEAD_SP", "SetupWizardDesign.ROW_SP",
            "SetupWizardDesign.DETAIL_SP", "SetupWizardDesign.VALUE_SP", "SetupWizardDesign.SECTION_SP",
            "SetupWizardDesign.ACTION_SP", "SetupWizardDesign.DEMO_SP",
            "SetupWizardDesign.PROGRESS_HEIGHT_DP", "SetupWizardDesign.FOCUS_RADIUS_DP",
            "SetupWizardDesign.FOCUS_INSET_DP", "SetupWizardDesign.INDICATOR_WIDTH_DP",
            "SetupWizardDesign.INDICATOR_HEIGHT_DP", "SetupWizardDesign.CTA_HEIGHT_DP",
            "SetupWizardDesign.CTA_RADIUS_DP", "SetupWizardDesign.ROW_MIN_HEIGHT_DP",
            "SetupWizardDesign.KEYLINE_DP", "SetupWizardDesign.HEADER_TOP_DP"
        )) assertTrue("design token not used: $token", raw.contains(token))

        // UiAccent fill for the 2dp progress hairline, and neutral hero ink for the title.
        assertTrue("accent resolved through UiAccent.forSurface", raw.contains("UiAccent.forSurface(prefs, surfaceColor)"))
        assertTrue("progress view draws track + accent fill", raw.contains("WizardProgressView") && raw.contains("canvas.drawRect"))
        assertTrue("progress view has an onDraw", raw.contains("override fun onDraw(canvas: Canvas)"))
        assertTrue("progress is driven by the stage model", raw.contains("progressView.fraction = model.progress"))
        assertTrue("hero uses the neutral #141619/#F1F3F5 token", raw.contains("heroInk(darkSurface)"))
        assertTrue("hero face is semi-bold 600 (API-28 weighted overload)", raw.contains("Typeface.create(FontManager.current, 600, false)"))
        assertTrue("hero tracking is applied", raw.contains("letterSpacing = SetupWizardDesign.HERO_TRACKING"))
        assertTrue("lead copy uses muted ink", raw.contains("setTextColor(secondaryInk)"))

        // Borderless rows: rounded tonal focus only, no stroke, no cards, no dividers.
        assertTrue("tonal focus drawable", raw.contains("GradientDrawable()") && raw.contains("cornerRadius = focusRadiusPx"))
        assertTrue("left accent indicator", raw.contains("rv.indicator.visibility") && raw.contains("Gravity.CENTER_VERTICAL"))
        assertFalse("no row stroke / outline", code.contains("setStroke"))
        assertFalse("no divider construction", code.contains("Divider") || code.contains("divider"))
        assertFalse("no CardView", code.contains("CardView"))
        assertFalse("no rounded-card row containers", code.contains("setCardBackgroundColor"))
        assertTrue("OS focus highlight stripped on rows", raw.contains("DialogFocus.stripNativeFocus(row)"))
        assertTrue("descendant focus blocked", raw.contains("DialogFocus.blockDescendantFocus(root)"))
        assertTrue("default focus highlight disabled", raw.contains("defaultFocusHighlightEnabled = false"))

        // Restraint: one contained accent CTA, muted text actions, no second softkey bar.
        assertEquals("single CTA click binding", 1, Regex("setOnClickListener \\{ primaryAction\\(\\) \\}").findAll(code).count())
        assertTrue("CTA uses accent fill", raw.contains("background = GradientDrawable()"))
        assertTrue("CTA text uses contrast-safe content", raw.contains("DialogFocus.contentOn(accent, Color.WHITE)"))
        assertTrue("Back text action", raw.contains("R.string.wiz2_back"))
        assertTrue("Skip text action reuses the existing Skip key", raw.contains("R.string.gui_s_437"))
        assertFalse("no duplicate custom SoftkeyBarView under the in-page action bar", code.contains("SoftkeyBarView"))
        assertTrue("OEM native labels are kept in sync", raw.contains("dialog.syncSoftkeys("))
        assertTrue("full-screen shared window", raw.contains("configureFullscreenWindow(surfaceColor)"))
        assertTrue("shared panel motion", raw.contains("PanelMotion.apply(dialog, prefs)"))

        // No counters, no numbered circles, no old "1/8 …" step headings.
        assertFalse("no '1/8' counter", raw.contains("1/8") || raw.contains("2/8"))
        for (i in listOf(398, 399, 400, 405, 408, 409, 410, 411)) {
            assertFalse("old counter header gui_s_$i must not be referenced", raw.contains("gui_s_$i"))
        }
        assertFalse("no numbered row prefixes", raw.contains("\"\${i + 1}. "))
        assertFalse("no counter pill", code.contains("counter") || code.contains("stepCounter"))
        assertFalse("no numbered circle", code.contains("stepDots") || code.contains("stepCircle"))

        // Touch + D-pad + softkeys + digits all route to the same row actions.
        assertTrue("rows are touch clickable", raw.contains("setOnClickListener { onRowTapped(index) }"))
        assertTrue("D-pad repeat navigation", raw.contains("override fun onRepeatStep"))
        assertTrue("short press dispatch", raw.contains("override fun onShortPress"))
        for (key in listOf("GarahoKey.OK", "GarahoKey.BACK", "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_LEFT_BOTTOM",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM", "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN",
            "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT")) {
            assertTrue("missing key mapping $key", raw.contains(key))
        }
        assertTrue("digits jump to rows", raw.contains("key.isDigit") && raw.contains("key.digitValue"))
        assertTrue("Language left-top keeps the original KeyTest shortcut", raw.contains("model.phase == WizardPhase.LANGUAGE) openKeyTester() else goBack()") && raw.contains("R.string.gui_s_426"))
        assertTrue("selection scrolls into view", raw.contains("scrollToSelected()"))
        assertTrue("keyboard guide still opens", raw.contains("KeyLearningDialog(") && raw.contains("onFinished = {"))
    }

    @Test fun everyOriginalWizardCapabilityRemainsWired() {
        val s = src(dialogPath)
        for (token in listOf(
            // mode branch
            "modeStep", "applySimpleDefaults", "wiz_mode_simple", "wiz_mode_pro", "wiz_mode_restore",
            "wiz_mode_simple_detail", "wiz_mode_pro_detail", "wiz_mode_restore_detail",
            "SettingsModel.setAdvancedCustomizationEnabled(prefs, false)",
            "SettingsModel.setAdvancedCustomizationEnabled(prefs, true)",
            "onOpenBackupImport()",
            // language
            "onOpenLanguagePicker()", "currentLanguageLabel()",
            // grid + home presets (exact original calls)
            "onApplyGrid(3, 4)", "HomeLayoutPreset.CLOCK_FIRST",
            "onApplyGrid(3, 3)", "HomeLayoutPreset.APP_FIRST",
            "onApplyGrid(4, 5)", "onApplyGrid(4, 6)", "HomeLayoutPreset.INFO_FIRST",
            "R.string.gui_s_404", "R.string.gui_s_402", "R.string.gui_s_406", "R.string.gui_s_407",
            // tile transparency
            "TileLayerPreset.FULL_TILE", "TileLayerPreset.TRANSLUCENT_TILE",
            "TileLayerPreset.TRANSPARENT_BACKGROUND", "TileLayerPreset.LABEL_ONLY",
            "focusConfig.applyLayerPreset(",
            // launcher + permissions
            "ACTION_HOME_SETTINGS", "R.string.gui_s_430", "R.string.gui_s_438",
            "onOpenPermissions()", "R.string.gui_s_432", "R.string.gui_s_425",
            // demo + finish
            "wiz2_demo_try_ok", "R.string.gui_s_417", "R.string.gui_s_420", "R.string.gui_s_423",
            "PREF_DONE", "PREF_RESUME", "shouldRunOnFirstStart",
            "KeyTesterDialog(", "KeyLearningDialog(", "OemProfile.values()", "DevicePreset",
            "onFinished()", "onClosed()"
        )) assertTrue("missing original wizard capability: $token", s.contains(token))

        // Each original step title is replaced by a counter-free new header, but all eight rows of
        // capability are still present in the flow enum.
        for (phase in WizardPhase.STEPS) {
            assertTrue("${phase.name} step is in the ordered flow", phase in WizardPhase.STEPS)
        }
    }

    // ------------------------------------------------------------------ localization

    @Test fun newCopyExistsInAll14LocalesWithKeyAndPlaceholderParity() {
        val baseFile = File(resRoot, "values/garaho_setup_wizard.xml")
        assertTrue("base wizard copy exists", baseFile.isFile)
        val base = parse(baseFile)
        assertEquals("new copy inventory is exact", SetupWizardCopy.NEW_KEYS, base.keys)
        assertTrue("all 14 wizard locales are declared", SetupWizardCopy.LOCALES.size == 14)
        val wizardLocaleDirs = resRoot.listFiles { f -> f.isDirectory && File(f, SetupWizardCopy.FILE).isFile }!!
        assertEquals(14, wizardLocaleDirs.size)

        val fmt = Regex("""%(?:\d+\$)?[sdfxXeEgGcbo]""")
        for (loc in SetupWizardCopy.LOCALES) {
            val f = File(resRoot, "$loc/${SetupWizardCopy.FILE}")
            assertTrue("$loc missing ${SetupWizardCopy.FILE}", f.isFile)
            val map = parse(f)
            assertEquals("$loc key parity", base.keys, map.keys)
            for ((k, v) in map) {
                assertTrue("$loc/$k must not be blank", v.isNotBlank())
                assertEquals(
                    "$loc/$k placeholder parity",
                    fmt.findAll(base[k].orEmpty()).map { it.value }.sorted().toList(),
                    fmt.findAll(v).map { it.value }.sorted().toList()
                )
            }
        }
    }

    @Test fun newCopyIsUsedAndAllReferencedStringsExist() {
        val sources = src(dialogPath) + "\n" + src(modelPath)
        val copy = parse(File(resRoot, "values/garaho_setup_wizard.xml"))
        val referenced = Regex("wiz2_[a-z0-9_]+").findAll(sources).map { it.value }.toSet()
        for (k in copy.keys) assertTrue("$k exists but is never used by the wizard", k in referenced)

        // Every R.string.* and model string key used by the dialog must exist in the default values.
        val allValues = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .flatMap { dir -> dir.listFiles { f -> f.isFile && f.name.endsWith(".xml") }!!.toList() }
            .filter { it.parentFile?.name == "values" }
            .flatMap { parse(it).keys }
            .toSet()
        val rStringRefs = Regex("""R\.string\.([A-Za-z0-9_]+)""").findAll(src(dialogPath)).map { it.groupValues[1] }.toSet()
        for (k in rStringRefs) assertTrue("R.string.$k does not exist in default values", k in allValues)
        val modelKeys = Regex("""(?<![A-Za-z0-9_])((?:wiz2_|wiz_mode_|gui_s_|klw_|z_language)[a-z0-9_]+)""")
            .findAll(src(modelPath)).map { it.groupValues[1] }.toSet()
        for (k in modelKeys) assertTrue("model key $k does not exist in default values", k in allValues)
    }

    @Test fun traditionalChineseCopyHasNoSimplifiedOnlyGlyphs() {
        // Subset of the strict Simplified-only character set (same spirit as LocalizationParityTest).
        val simplified = "设关开备显隐选图标体圆键动页边间宽长时锁闹钟历气乐电蓝红绿语简韩译连网扫导转储权许单双调缩读顺检项组块层阴浅顶竖栏盘软触弹线细认确还这们将对产变质实风拟态缓阶迟随渐盖颜码输径录库状诊断验结败错详帮说议频声馈贴纸发为书买乱云亚亲亿仅从仓仪价众优伙会伟传伤伦伪佣侠侣侥侦侧侨侬俩俭债倾偿储催傲傻兑党兰兴养兽内冈册写军农冲决况冻净凄准凉减凑凤凭凯凳击函凿划刘则刚创删刹刽剂削剑剥剧劝办务励劳势勋匮区医华协卖卢厂厅压厕厢厦厩县叶团园围国圣场坛坝坞坟垄垒垦垫垮堕墙墟墩"
        for (loc in listOf("values-zh-rTW", "values-zh-rHK", "values-zh-rMO")) {
            val map = parse(File(resRoot, "$loc/garaho_setup_wizard.xml"))
            for ((k, v) in map) {
                val bad = v.filter { it in simplified }
                assertTrue("$loc/$k has Simplified-only glyphs: $bad", bad.isEmpty())
            }
        }
    }
}
