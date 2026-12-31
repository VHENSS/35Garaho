package zes.grh.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contracts for the keypad-first Guide / Overview / About readers.
 *
 * These pin the properties the live Settings entry points depend on:
 *  - showGuide/showAbout keep their signatures and never construct the old touch Panel;
 *  - the readers are full-screen KeypadDialogs with ScrollView stops, D-pad/OK/Back/softkeys,
 *    auto-scroll and the shared high-contrast focus styling;
 *  - every localized guide/about string still has a reader route (no content was dropped);
 *  - About's permissions route reuses the keypad-operated GarahoPermissionsScreen;
 *  - the legacy touch inline bodies (guideBody / aboutBody / PermissionsPanel.show/buildBody)
 *    are gone together with the old SettingsPanel.
 */
class KeypadReaderContractTest {
    private fun src(path: String): String = File("src/main/java/zes/grh/$path").readText()

    /** Extracts the `{ ... }` body of the first function whose header starts with [signature]. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing function signature: $signature", start >= 0)
        val open = source.indexOf('{', start)
        assertTrue("missing opening brace for: $signature", open >= 0)
        var depth = 0
        for (i in open until source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, i + 1)
                }
            }
        }
        error("unterminated function: $signature")
    }

    private val guideSource by lazy { src("ui/settings/KeypadGuideReader.kt") }
    private val aboutSource by lazy { src("ui/settings/KeypadAboutReader.kt") }
    private val supportSource by lazy { src("ui/settings/KeypadReaderSupport.kt") }
    private val modelSource by lazy { src("ui/settings/KeypadReaderModel.kt") }

    // -----------------------------------------------------------------------------------------
    //  Entry points
    // -----------------------------------------------------------------------------------------

    @Test fun showGuideAndShowAboutKeepSignaturesAndNeverOpenTheOldPanel() {
        val guide = src("ui/settings/Guide.kt")
        val about = src("ui/settings/About.kt")

        val showGuide = functionBody(guide, "fun showGuide(h: Home)")
        assertTrue("showGuide must route to the keypad reader", showGuide.contains("KeypadGuideReader(h, overview = false)"))
        assertFalse("showGuide must not build a touch Panel", showGuide.contains("Panel("))
        assertFalse("showGuide must not call the old showManual helper", showGuide.contains("showManual"))
        assertFalse("showGuide must not call the legacy inline body", showGuide.contains("guideBody"))
        assertFalse("the unreachable showOverview helper is gone", guide.contains("fun showOverview("))

        val showAbout = functionBody(about, "fun showAbout(h: Home)")
        assertTrue("showAbout must route to the keypad reader", showAbout.contains("KeypadAboutReader(h)"))
        assertFalse("showAbout must not build a touch Panel", showAbout.contains("Panel("))
        assertFalse("showAbout must not call the old aboutBody", showAbout.contains("aboutBody("))
        assertFalse("showAbout must not open PermissionsPanel.show", showAbout.contains("PermissionsPanel.show("))

        assertFalse("the old shared touch dialog builder must be gone", guide.contains("private fun showManual("))
    }

    @Test fun legacyInlineGuideAndAboutBodiesAreGoneWithTheOldSettingsPanel() {
        val guide = src("ui/settings/Guide.kt")
        val about = src("ui/settings/About.kt")
        assertFalse("legacy guideBody removed", guide.contains("guideBody"))
        assertFalse("legacy chapter card renderer removed", guide.contains("chapterBody"))
        assertFalse("legacy aboutBody removed", about.contains("aboutBody"))
        assertFalse("legacy about dependency page removed", about.contains("showComponents"))
        assertFalse("Guide.kt no longer builds a touch Panel", guide.contains("Panel("))
        assertFalse("About.kt no longer builds a touch Panel", about.contains("Panel("))
    }

    @Test fun legacyPermissionsPanelTouchBodyAndShowEntryAreGone() {
        val perm = src("ui/settings/PermissionsPanel.kt")
        assertFalse("legacy touch body removed", perm.contains("fun buildBody("))
        assertFalse("legacy show entry removed with its last callers", perm.contains("fun show(h: Home)"))
        assertFalse("legacy row helpers removed", perm.contains("addStatusRow("))
        assertFalse("legacy badge helpers removed", perm.contains("applyBadge("))
        assertTrue("permission summary helper kept for the About reader", perm.contains("fun summary(h: Home): String"))
        assertTrue("refreshVisible helper kept for Home", perm.contains("fun refreshVisible()"))
        assertTrue("shared keypad permissions route stays in KeypadReaderSupport",
            supportSource.contains("internal fun showKeypadPermissions(home: Home)"))
        assertTrue("About reader uses the shared keypad permissions route", aboutSource.contains("showKeypadPermissions(home)"))
    }

    // -----------------------------------------------------------------------------------------
    //  Guide / Overview reader
    // -----------------------------------------------------------------------------------------

    @Test fun guideReaderIsAFullScreenKeypadDialogWithScrollViewStopsAndSoftkeys() {
        val s = guideSource
        assertTrue(s.contains("KeypadDialog(home, KeyConfig(home.p), home.p)"))
        assertTrue(s.contains("configureFullscreenWindow(style.surface)"))
        assertTrue(s.contains("ScrollView(home)"))
        assertTrue(s.contains("SoftkeyBarView(home, home.p)"))
        assertTrue(s.contains("bindSoftkeyBar(softBar)"))
        assertTrue(s.contains("syncSoftkeys("))
        assertTrue(s.contains("DialogFocus.blockDescendantFocus(this)"))
        assertTrue(s.contains("DialogFocus.stripNativeFocus(container)"))
        assertTrue(s.contains("home.showDialogKeepingBars(dialog)"))
        assertFalse("guide reader must not touch the old Panel", s.contains("Panel("))
    }

    @Test fun guideReaderHandlesEveryDpadOkBackAndSoftkeyDirection() {
        val s = guideSource
        for (token in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_BOTTOM", "GarahoKey.SOFT_LEFT_TOP",
            "GarahoKey.SOFT_RIGHT_TOP", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) {
            assertTrue("guide reader missing $token", s.contains(token))
        }
        assertTrue("D-pad repeat must move the cursor", s.contains("onRepeatStep"))
        assertTrue("OK must activate the focused stop", s.contains("activateSelected()"))
        assertTrue("chapter toggle must be reachable from OK", s.contains("state.toggleChapter()"))
        assertTrue("chapter switching on Left/Right", s.contains("changeChapter(-1)") && s.contains("changeChapter(1)"))
        assertTrue("Back must dismiss", s.contains("dialog.dismiss()"))
        assertTrue("auto-scroll must keep the focused stop visible", s.contains("scrollToSelected(alignTop = true)"))
        assertTrue("over-tall prose must page inside itself", s.contains("smoothScrollBy("))
    }

    @Test fun guideReaderLoadsAllEightAndSixLocalizedChaptersAndReusesGuideChromeStrings() {
        val s = guideSource
        for (token in listOf(
            "R.array.guide_titles", "R.array.guide_bodies",
            "R.array.overview_titles", "R.array.overview_bodies",
            "getStringArray(titlesRes)", "getStringArray(bodiesRes)"
        )) {
            assertTrue("guide reader missing content source $token", s.contains(token))
        }
        for (token in listOf(
            "R.string.z_guide", "R.string.z_overview", "R.string.guide_lead", "R.string.overview_lead",
            "R.string.guide_footer", "R.string.guide_state_open", "R.string.guide_state_closed",
            "R.string.guide_expand_action", "R.string.guide_collapse_action", "R.string.guide_a11y"
        )) {
            assertTrue("guide reader missing localized string $token", s.contains(token))
        }
        // Redundant tutorial footer was removed; Guide must not reuse the generic editor hint wall.
        assertFalse("Guide must not show the generic tutorial hint wall", s.contains("R.string.garaho_font_editor_hint"))
        // content arrays are consumed dynamically (no hardcoded chapter slice / limit < 8)
        assertTrue(s.contains("GuideSections.chunks(bodies[it])"))
        assertTrue(s.contains("GuideReaderState("))
        assertTrue(s.contains("GuideStop.OtherDocument"))
        assertTrue(s.contains("GuideStop.Footer"))
        assertFalse("guide reader must not truncate the localized chapter arrays", s.contains("take(7)") || s.contains("take(8)"))
    }

    @Test fun guideReaderUsesExistingLocalizedSoftkeyLabelsOnly() {
        val s = guideSource
        for (token in listOf(
            "R.string.garaho_font_editor_key_prev",
            "R.string.garaho_font_editor_key_next",
            "R.string.garaho_font_editor_key_back",
            "R.string.gui_s_023"
        )) {
            assertTrue("guide reader missing softkey label $token", s.contains(token))
        }
        assertTrue("softkey bar synced with scene + labels", s.contains("dialog.syncSoftkeys("))
        assertTrue("softkey bar is bound to the dialog window", s.contains("SoftkeyBarView"))
    }

    // -----------------------------------------------------------------------------------------
    //  About reader
    // -----------------------------------------------------------------------------------------

    @Test fun aboutReaderIsAFullScreenKeypadDialogWithStackBackAndScrollStopFocus() {
        val s = aboutSource
        assertTrue(s.contains("KeypadDialog(home, KeyConfig(home.p), home.p)"))
        assertTrue(s.contains("configureFullscreenWindow(style.surface)"))
        assertTrue(s.contains("ScrollView(home)"))
        assertTrue(s.contains("SoftkeyBarView(home, home.p)"))
        assertTrue(s.contains("bindSoftkeyBar(softBar)"))
        assertTrue(s.contains("home.showDialogKeepingBars(dialog)"))
        assertTrue(s.contains("DialogFocus.blockDescendantFocus(this)"))
        assertTrue(s.contains("DialogFocus.stripNativeFocus(container)"))
        assertFalse("about reader must not touch the old Panel", s.contains("Panel("))
        for (token in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.OK", "GarahoKey.BACK",
            "GarahoKey.SOFT_LEFT_BOTTOM", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) {
            assertTrue("about reader missing $token", s.contains(token))
        }
        assertTrue("about stack must support page push", s.contains("stack += Frame("))
        assertTrue("about Back must pop before closing", s.contains("stack.removeAt(stack.lastIndex)"))
        assertTrue("about rows must be OK-activated", s.contains("activateSelected()"))
        assertTrue("about focus auto-scroll", s.contains("scrollToSelected(alignTop = true)"))
        assertTrue("about paging inside over-tall text", s.contains("smoothScrollBy("))
    }

    @Test fun aboutReaderKeepsEveryAboutStringFromTheLegacyScreenAndReusesIt() {
        val s = aboutSource
        val aboutKeys = listOf(
            "about_tag", "about_intro", "about_free", "about_permission", "about_calendar",
            "about_location", "about_music", "about_controls", "about_files", "about_private",
            "about_weather", "about_terms", "about_repo", "about_unpublished",
            "about_project", "about_license", "about_status", "about_font", "about_third",
            "about_dependencies", "about_icons", "about_independent", "about_weather_disclaimer"
        )
        for (key in aboutKeys) {
            assertTrue("About reader no longer shows/uses R.string.$key", s.contains("R.string.$key"))
        }
        for (token in listOf(
            "R.string.z_about", "R.string.perm_title", "R.string.z_unavailable",
            "R.string.garaho_wx_jma_about", "R.string.garaho_wx_jma_attribution",
            "R.string.garaho_wx_jma_verbatim", "R.string.garaho_wx_jma_source_title"
        )) {
            assertTrue("About reader missing localized string $token", s.contains(token))
        }
        // Licence document titles come from localized string resources, never hardcoded English.
        for (key in listOf(
            "R.string.about_licence_apache_title", "R.string.about_licence_unicode_title",
            "R.string.about_licence_unihan_title", "R.string.about_licence_notice_title",
            "R.string.about_licence_summary_title"
        )) {
            assertTrue("About reader missing localized licence title $key", s.contains(key))
        }
        for (literal in listOf(
            "Apache License 2.0", "Unicode Unihan 18.0 · Unicode License v3",
            "Unicode readings NOTICE", "Third-party licence summary"
        )) {
            assertFalse("About reader must not hardcode licence title: $literal", s.contains(literal))
        }
        assertTrue("version name/code still shown", s.contains("BuildConfig.VERSION_NAME") && s.contains("BuildConfig.VERSION_CODE"))
        assertTrue("app tagline/intro still shown", s.contains("about_tag") && s.contains("about_intro"))
        assertTrue("launcher mark still shown", s.contains("R.mipmap.ic_launcher"))
    }

    @Test fun aboutReaderWiresAllRoutesThroughKeypadOperableCallbacks() {
        val s = aboutSource
        // Permission summary + permission screen reuse
        assertTrue("permission summary reused", s.contains("PermissionsPanel.summary(home)"))
        assertTrue("permissions screen opened via keypad helper", s.contains("showKeypadPermissions(home)"))
        assertTrue("permissions summary refreshed on return", s.contains("onFocusGained") && s.contains("refreshCurrentPage()"))
        // External credits/licences go through ACTION_VIEW, not an invisible/touch-only control
        assertTrue("URL routes use ACTION_VIEW", s.contains("Intent(Intent.ACTION_VIEW") && s.contains("Uri.parse(action.url)"))
        assertTrue("fallback toast for missing browser", s.contains("home.launchIntent("))
        assertTrue("unpublished repository toast preserved", s.contains("home.toast(R.string.about_unpublished)"))
        // Licence documents come from the same bundled assets as before
        for (token in listOf(
            "AboutAssets.APACHE_LICENSE", "AboutAssets.UNICODE_LICENSE", "AboutAssets.UNICODE_NOTICE",
            "AboutAssets.WEATHER_SOURCES", "AboutAssets.LICENSE_SUMMARY", "AboutAssets.MODULES"
        )) {
            assertTrue("About reader missing licence asset route $token", s.contains(token))
        }
        for (token in listOf(
            "AboutLinks.OPEN_METEO", "AboutLinks.CC_BY_4_0", "AboutLinks.JMA",
            "AboutLinks.JMA_TERMS", "AboutLinks.APACHE_2_0", "AboutLinks.UNICODE_LICENSE"
        )) {
            assertTrue("About reader missing link route $token", s.contains(token))
        }
        assertTrue("module grouping preserved", s.contains("AboutModules.groups("))
        assertTrue("module display preserved", s.contains("AboutModules.lines("))
        assertTrue("licence text chunked into readable stops", s.contains("ReaderTextChunks.LICENCE_MAX_CHARS"))
        assertTrue("missing-asset fallback is keypad-readable", s.contains("R.string.z_unavailable"))
    }

    @Test fun aboutReaderShowsPrivacyNotesAndPermissionsEntryFromBothRootAndPrivacyPage() {
        val s = aboutSource
        // privacy page carries all per-permission explanations, including the BYOK note
        assertTrue(s.contains("R.string.about_calendar") && s.contains("R.string.about_location"))
        assertTrue(s.contains("R.string.about_music") && s.contains("R.string.about_controls"))
        assertTrue(s.contains("R.string.about_files") && s.contains("R.string.about_private"))
        // two permission entry stops: root and privacy page both call PermissionsPanel.summary + helper
        val summaryCount = Regex("PermissionsPanel\\.summary\\(home\\)").findAll(s).count()
        assertTrue("expected permission summary on root and privacy pages, got $summaryCount", summaryCount >= 2)
        assertTrue(s.contains("Action.Permissions"))
        assertTrue(s.contains("AboutPages.PRIVACY") && s.contains("AboutPages.WEATHER"))
        assertTrue(s.contains("AboutPages.PROJECT") && s.contains("AboutPages.COMPONENTS"))
    }

    @Test fun permissionsReuseHelperConstructsTheKeypadPermissionsScreenWithSharedPalette() {
        val s = supportSource
        assertTrue(s.contains("GarahoPermissionsScreen("))
        assertTrue(s.contains("activity = home"))
        assertTrue(s.contains("keyConfig = KeyConfig(home.p)"))
        assertTrue(s.contains("surfaceColor = style.surface"))
        assertTrue(s.contains("inkColor = style.ink"))
        assertTrue(s.contains("accentColor = style.accent"))
        assertTrue(s.contains("home.model.tiles.count { it.id.startsWith(\"widget/\") }"))
        assertTrue(s.contains("home.widgetViews.size"))
        assertTrue(s.contains("keypad-operated full-screen"))
        assertFalse("support helper must not build a touch Panel", s.contains("Panel("))
        assertTrue("permissions route is used by the About reader", aboutSource.contains("showKeypadPermissions(home)"))
    }

    // -----------------------------------------------------------------------------------------
    //  Keypad-first hygiene
    // -----------------------------------------------------------------------------------------

    @Test fun readerSourcesContainNoTouchOnlyWidgetsOrOldPanels() {
        val all = listOf(guideSource, aboutSource, supportSource, modelSource)
        for (source in all) {
            assertFalse("old touch Panel reachable in reader source", source.contains("Panel("))
            assertFalse("SeekBar must not appear in a keypad reader", source.contains("SeekBar"))
            assertFalse("EditText must not appear in a keypad reader", source.contains("EditText"))
            assertFalse("CheckBox must not appear in a keypad reader", source.contains("CheckBox"))
            assertFalse("Spinner must not appear in a keypad reader", source.contains("Spinner"))
            assertFalse("GridView must not appear in a keypad reader", source.contains("GridView"))
            assertFalse("AlertDialog must not appear in a keypad reader", source.contains("AlertDialog"))
            assertFalse("touch drag listener must not be required", source.contains("OnTouchListener"))
        }
    }

    @Test fun readerModelStaysPureJvmSoTheNewLogicTestsRunWithoutAndroid() {
        val s = modelSource
        assertFalse("model must not import android.*", s.contains("import android."))
        assertTrue("model must expose the content parser", s.contains("object GuideMarkup"))
        assertTrue("model must expose the readable-stop chunker", s.contains("object GuideSections") && s.contains("object ReaderTextChunks"))
        assertTrue("model must expose the chapter/section state machine", s.contains("class GuideReaderState"))
        assertTrue("model must expose the about routes/assets grouping", s.contains("object AboutLinks") && s.contains("object AboutAssets") && s.contains("object AboutModules"))
        assertFalse("model must not reference UI widgets", s.contains("TextView") || s.contains("ScrollView") || s.contains("KeypadDialog"))
    }

    @Test fun readerUsesScrollAutoVisibilityAndLargeReadableType() {
        for (s in listOf(guideSource, aboutSource)) {
            assertTrue("must compute scroll target from the focused stop", s.contains("view.top - style.dp(4)"))
            assertTrue("must scroll only within content bounds", s.contains("contentView.height - viewport"))
            assertTrue("must call scrollTo on ScrollView", s.contains("scroll.scrollTo(0, target.coerceIn(0, maxScroll))"))
        }
        // Focused prose is rendered at 16sp+ (larger than the old 15sp guide body).
        assertTrue("guide body must be large >= 16sp", guideSource.contains("else -> 16f"))
        assertTrue("guide headings must be >= 17sp", guideSource.contains("GuideBlockKind.HEADING -> 17.5f"))
        assertTrue("about body must be >= 16sp", aboutSource.contains("textSize = 16f"))
        // Both readers use the restrained MD2 row focus (tonal wash + 2.5dp accent bar).
        assertTrue(guideSource.contains("style.applyRowFocus(binding.root, focused)"))
        assertTrue(aboutSource.contains("style.applyRowFocus(binding.root, focused)"))
        assertTrue(supportSource.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(supportSource.contains("Md2RowFocus.apply(view, focused, surface, accent, density)"))
    }

    // -----------------------------------------------------------------------------------------
    //  Restrained MD2 About/Help redesign contract
    // -----------------------------------------------------------------------------------------

    @Test fun readersUseRestrainedFlatMdmChromeWithoutCardsHairlinesOrCounters() {
        for ((name, s) in listOf("guide" to guideSource, "about" to aboutSource)) {
            assertFalse("$name reader must not draw a header hairline", s.contains("style.hairline"))
            assertFalse("$name reader must not use bordered/card backgrounds", s.contains("stopBackground"))
            assertFalse("$name reader must not use card fill/border tokens", s.contains("cardFill") || s.contains("cardBorder"))
            assertFalse("$name reader must not draw an oval chip", s.contains("GradientDrawable.OVAL") || s.contains("chipFill"))
            assertFalse("$name reader must not show numeric counters", s.contains("counterView"))
            assertFalse("$name reader must not set raw window animations", s.contains("setWindowAnimations(0)"))
            assertFalse("$name reader must not use legacy ThemePolarity tokens", s.contains("ThemePolarity"))
            assertTrue("$name reader must resolve the unified backdrop tokens", s.contains("style.pageBackground"))
            assertTrue("$name reader must use the transparent-capable root/header/scroll background", s.contains("setBackgroundColor(style.pageBackground)"))
            assertTrue("$name reader must bind the MD2 softkey bar to the backdrop", s.contains("translucentBackdrop = style.followHome"))
            assertTrue("$name reader must use the shared instant panel motion", s.contains("PanelMotion.applyInstant(dialog)"))
            assertTrue("$name reader must use the shared 22sp page title", s.contains("UiTypography.stylePageTitle(this, style.ink)"))
        }
        // Guide: the expand affordance is a plain state label, no ± pill and no 1 / N counter.
        assertFalse("Guide must not use the old +/- chip glyphs", guideSource.contains("text = if (expanded) \"−\" else \"+\""))
        assertFalse("Guide must not show a numeric page counter", guideSource.contains("/ \$chapterCount"))
        // About: headings are restrained section labels, not an accent 17.5sp headline.
        assertTrue("About headings use UiTypography.styleSection", aboutSource.contains("UiTypography.styleSection(this, style.accentText)"))
        assertFalse("About must not keep the old accent headline size", aboutSource.contains("textSize = 17.5f"))
    }

    @Test fun readerStyleResolvesInternalBackdropPolicyAndFollowHome() {
        val s = supportSource
        assertTrue("reader style resolves unified tokens", s.contains("InternalBackdropPolicy.resolveTokens(prefs, sysNight)"))
        assertTrue("reader style exposes followHome", s.contains("val followHome: Boolean = tokens.followHome"))
        assertTrue("reader style has a transparent follow-home page background", s.contains("if (tokens.followHome) Color.TRANSPARENT else tokens.surface"))
        assertTrue("reader style uses Md2RowFocus", s.contains("Md2RowFocus.apply(view, focused, surface, accent, density)"))
        assertFalse("reader style must not keep the 2dp outlined focus helper", s.contains("stopBackground"))
        assertFalse("reader style must not keep ThemePolarity", s.contains("ThemePolarity"))
        assertFalse("reader style must not build bordered drawables", s.contains("GradientDrawable"))
        assertFalse("reader style must not expose hairline/card/chip tokens", s.contains("val hairline") || s.contains("cardFill") || s.contains("chipFill"))
    }

    @Test fun localisedLicenceTitleStringsExistInAllFourteenLocales() {
        val locales = listOf(
            "values", "values-de", "values-es", "values-fr", "values-ja", "values-ko",
            "values-mn", "values-ru", "values-ug", "values-vi",
            "values-zh-rCN", "values-zh-rHK", "values-zh-rMO", "values-zh-rTW"
        )
        val keys = listOf(
            "about_licence_apache_title", "about_licence_unicode_title",
            "about_licence_unihan_title", "about_licence_notice_title",
            "about_licence_summary_title"
        )
        for (locale in locales) {
            val xml = File("src/main/res/$locale/about.xml").readText()
            for (key in keys) {
                assertTrue("$locale/about.xml missing $key", xml.contains("name=\"$key\""))
            }
        }
    }
}
