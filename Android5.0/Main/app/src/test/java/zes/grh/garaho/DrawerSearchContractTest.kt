package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contract for the reworked App Drawer full-screen search page (task 38).
 *
 * The page must be a flat full-screen MD2 surface, not the old WeatherTextDialog + drawer
 * banner: 22sp title, 48dp tonal search field with 12dp radius and no accent stroke, 48dp
 * single-column result rows with a 20dp icon and 15sp name with accent highlight, quiet
 * 8% inset focus + 2.5dp left bar, immediate first-result focus, OK launch and Back /
 * Backspace exit. Matching must stay on the drawer's matcher + SearchAndSort's T9 engine.
 */
class DrawerSearchContractTest {

    private fun source(relativeToMain: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: break
        }
        error("Cannot locate $relativeToMain from ${System.getProperty("user.dir")}")
    }

    private fun slice(src: String, from: String, to: String): String {
        val start = src.indexOf(from)
        assertTrue("missing source marker: $from", start >= 0)
        val end = src.indexOf(to, start + from.length)
        assertTrue("missing end marker '$to' after '$from'", end > start)
        return src.substring(start, end)
    }

    private val drawer: String get() = source("src/main/java/zes/grh/garaho/GarahoDrawerView.kt")
    private val screen: String get() = source("src/main/java/zes/grh/garaho/DrawerSearchScreen.kt")
    private val model: String get() = source("src/main/java/zes/grh/garaho/DrawerSearchModel.kt")
    private val typography: String get() = source("src/main/java/zes/grh/garaho/UiTypography.kt")

    // ------------------------------------------------------------------ entry wiring

    @Test fun drawerEntryDelegatesToTheNewScreenAndKeepsTheDrawerInSync() {
        val body = slice(drawer, "private fun openFullTextSearchDialog()", "private fun ensureSelectedVisible()")
        assertTrue("builds the page's entry snapshot from allEntries",
            body.contains("allEntries.map { DrawerSearchEntry(it.app, it.reading) }"))
        assertTrue("opens the new full-screen page", body.contains("DrawerSearchScreen("))
        assertTrue("starts from the drawer's current query", body.contains("initialQuery = fullTextQuery"))
        assertTrue("applies the trimmed query to the existing filter",
            body.contains("fullTextQuery = DrawerSearchPolicy.normalize(rawQuery)"))
        assertTrue("re-filters from the first row on every live query", body.contains("applyFilter(resetPos = true)"))
        assertTrue("mirrors the page's result set (including T9) into the drawer",
            body.contains("visibleEntries = ordered"))
        assertTrue("launches through the existing drawer app-open callback",
            body.contains("onLaunch = { app ->") &&
                body.contains("onOpenApp(app, canvasView.screenRectFor(safe), canvasView.launchIconScreenRect(safe))"))
        assertTrue("shows the page", body.trimEnd().endsWith(").show()\n    }"))
    }

    @Test fun oldWeatherTextDialogAndAlertDialogAreNoLongerUsedByTheDrawer() {
        assertFalse("drawer no longer imports WeatherKeypadStyle", drawer.contains("WeatherKeypadStyle"))
        assertFalse("drawer no longer imports WeatherTextDialog", drawer.contains("WeatherTextDialog"))
        assertFalse("drawer no longer imports AlertDialog", drawer.contains("android.app.AlertDialog"))
        assertFalse("drawer never contains an EditText (the page owns the field)", drawer.contains("EditText"))
    }

    // ------------------------------------------------------------------ flat MD2 surface

    @Test fun pageIsAFullScreenFlatMD2SurfaceWith22spTitle() {
        assertTrue("extends the shared KeypadDialog", screen.contains(") : KeypadDialog(home, keyConfig, home.p)"))
        assertTrue(screen.contains("requestWindowFeature(Window.FEATURE_NO_TITLE)"))
        assertTrue("full-screen window with the page surface as its backdrop",
            screen.contains("configureFullscreenWindow(surface)"))
        assertTrue("Drawer Search opens/closes with the shared panel motion (same rules as Settings)",
            screen.contains("PanelMotion.apply(this, home.p)"))
        assertFalse("Drawer Search no longer hard-codes 0ms instant motion",
            screen.contains("PanelMotion.applyInstant(this)"))
        assertTrue("page follows the unified internal backdrop tokens (Follow-Home by default)",
            screen.contains("InternalBackdropPolicy.resolveTokens(home.p, sysNight)"))
        assertFalse("page no longer paints app-polarity-only colours over a Follow-Home backdrop",
            screen.contains("ThemePolarity.resolveAppUi"))
        assertTrue("Follow-Home search mirrors the drawer's own backdrop + ink",
            screen.contains("customFollowBackdrop = if (followBackdrop) drawerBackdrop else null") &&
                drawer.contains("DrawerBackdropDrawable(this)") &&
                drawer.contains("internal fun drawSearchBackdrop("))
        assertTrue("title is the existing localized Text Search string", screen.contains("R.string.gui_s_075"))
        assertTrue("22sp neutral title at the 16dp keyline via the shared type token",
            screen.contains("UiTypography.stylePageTitle(this, ink)") &&
                screen.contains("setPadding(dp(16), dp(14), dp(16), dp(10))"))
        assertTrue("UiTypography's page title token is 22sp", typography.contains("const val PAGE_TITLE_SP = 22f"))
        assertFalse("no AlertDialog box", screen.contains("AlertDialog"))
        assertFalse("no row divider", screen.contains("setDivider") || screen.contains("Divider("))
        assertFalse("no heavy focus stroke", screen.contains("setStroke"))
    }

    @Test fun searchBarIsTonal48dpWith12dpRadiusAndNoAccentBorder() {
        assertTrue(model.contains("SEARCH_BAR_LIGHT = 0xFFF2F3F5"))
        assertTrue(model.contains("SEARCH_BAR_DARK = 0xFF1E2023"))
        assertTrue(model.contains("SEARCH_BAR_RADIUS_DP = 12"))
        assertTrue(model.contains("SEARCH_BAR_HEIGHT_DP = 48"))
        assertTrue("screen picks the tonal surface by polarity",
            screen.contains("if (dark) DrawerSearchSpec.SEARCH_BAR_DARK else DrawerSearchSpec.SEARCH_BAR_LIGHT"))
        assertTrue("field background is a flat rounded tonal GradientDrawable",
            screen.contains("setColor(tonal)") &&
                screen.contains("cornerRadius = dp(DrawerSearchSpec.SEARCH_BAR_RADIUS_DP).toFloat()"))
        assertTrue("field is 48dp tall and inset on the 16dp keyline",
            screen.contains("dp(DrawerSearchSpec.SEARCH_BAR_HEIGHT_DP)") &&
                screen.contains("leftMargin = dp(DrawerSearchSpec.ROW_KEYLINE_DP)"))
        assertTrue("existing localized hint is reused", screen.contains("R.string.gui_s_076"))
        assertTrue("query/cursor/hint use WCAG-checked colours",
            screen.contains("ensureContrast") && screen.contains("setHintTextColor(hintInk)"))
        assertFalse("no thick accent focus border is drawn around the field", screen.contains("setStroke"))
    }

    // ------------------------------------------------------------------ 48dp rows + highlight

    @Test fun resultsAre48dpSingleColumnRowsWithIcon15spNameAndAccentHighlight() {
        assertTrue("48dp row height", model.contains("ROW_HEIGHT_DP = 48") &&
            screen.contains("dp(DrawerSearchSpec.ROW_HEIGHT_DP)"))
        assertTrue("20dp icon", model.contains("ROW_ICON_DP = 20") &&
            screen.contains("dp(DrawerSearchSpec.ROW_ICON_DP)"))
        assertTrue("15sp name", model.contains("ROW_NAME_SP = 15f") &&
            screen.contains("textSize = DrawerSearchSpec.ROW_NAME_SP"))
        assertTrue("single-column vertical list",
            screen.contains("list = LinearLayout(home)") && screen.contains("orientation = LinearLayout.VERTICAL"))
        assertTrue("16dp keyline + 20dp icon + 12dp gap = 48dp text start",
            model.contains("ROW_KEYLINE_DP = 16") && model.contains("ICON_TEXT_GAP_DP = 12") &&
                screen.contains("leftMargin = dp(DrawerSearchSpec.ICON_TEXT_GAP_DP)"))
        assertTrue("real app icon is loaded from the drawer's icon cache",
            screen.contains("home.visuals.icon(it.component)"))
        assertTrue("matched substrings are painted with the App UI accent",
            screen.contains("ForegroundColorSpan(highlightInk)") &&
                screen.contains("StyleSpan(Typeface.BOLD)") &&
                screen.contains("highlightedName(result.item.name, result.ranges)"))
        assertTrue("accent comes from the follow-aware tokens and is contrast-checked on the real backdrop",
            screen.contains("DialogFocus.ensureContrast(uiTokens.accent, backdropRef, 4.5)"))
        assertTrue("highlight colour is contrast-checked on the focused tonal wash",
            screen.contains("DialogFocus.ensureContrast(accent, focusFill, 4.5)"))
        assertTrue("empty state reuses the existing localized string",
            screen.contains("R.string.gui_s_073") && screen.contains("empty.visibility"))
    }

    // ------------------------------------------------------------------ quiet focus + first result

    @Test fun focusIsAQuietInsetWashWithA2Point5dpLeftBarAndStartsOnTheFirstResult() {
        assertTrue(model.contains("FOCUS_INSET_DP = 8"))
        assertTrue(model.contains("FOCUS_CORNER_DP = 10"))
        assertTrue(model.contains("FOCUS_FILL_FRACTION = 0.08f"))
        assertTrue(model.contains("FOCUS_BAR_DP = 2.5f"))
        assertTrue("focus wash is 8% ink via DialogFocus.blend",
            screen.contains("DialogFocus.blend(surface, ink, DrawerSearchSpec.FOCUS_FILL_FRACTION)"))
        assertTrue("inset rounded wash + left bar are drawn in one quiet drawable",
            screen.contains("class RowFocusDrawable") &&
                screen.contains("canvas.drawRoundRect(washRect, radius, radius, wash)") &&
                screen.contains("canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, bar)"))
        assertTrue("focus is 8dp horizontal inset and 2.5dp wide bar",
            screen.contains("left + dp(DrawerSearchSpec.FOCUS_INSET_DP)") &&
                screen.contains("DrawerSearchSpec.FOCUS_BAR_DP * density"))
        assertTrue("focused row is selected before first paint",
            screen.contains("background.focused = index == selected"))
        assertTrue("every query change lands on the first result",
            screen.contains("selected = if (resetFocus) DrawerSearchFocusPolicy.afterQueryChange(results.size)") &&
                model.contains("fun afterQueryChange(count: Int): Int = first(count)"))
        val initBody = slice(screen, "init {", "private fun buildUi()")
        assertTrue("initial filter/focus runs at construction", initBody.contains("refreshResults(resetFocus = true)"))
        assertTrue("rows are refocused and kept in view on movement",
            screen.contains("private fun syncFocus()") && screen.contains("scrollToSelected()"))
    }

    // ------------------------------------------------------------------ OK / Back / Backspace

    @Test fun okLaunchesWhileBackAndBackspaceExit() {
        assertTrue("OK always launches the focused result",
            screen.contains("GarahoKey.OK -> { launchFocused(); true }"))
        assertTrue("launch dismisses the page, then opens the drawer's app callback",
            screen.contains("close()\n        onLaunch(app)"))
        assertTrue("Back and the right-bottom softkey close the page",
            screen.contains("GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { close(); true }"))
        assertTrue("close uses Dialog.dismiss()", screen.contains("dismiss()"))
        assertTrue("a hardware Backspace (KEYCODE_DEL) also exits",
            screen.contains("rawKeyInterceptor") && screen.contains("KeyEvent.KEYCODE_DEL"))
        assertTrue("the exit interceptor is gated to fresh ACTION_DOWN events",
            screen.contains("event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0") &&
                screen.contains("event.eventTime >= openedAtMs"))
        assertTrue("hang-up / global Home uses the same close path", screen.contains("returnHomeAction = { close() }"))
        assertTrue("the launch callback never fires for an empty result list",
            screen.contains("val result = results.getOrNull(selected) ?: return"))
    }

    // ------------------------------------------------------------------ keypad + touch entry

    @Test fun keypadAndTouchShareOneLiveQueryAndKeepT9MultiTap() {
        assertTrue("shared keypad text state from the model file",
            screen.contains("DrawerSearchTextModel("))
        assertTrue("digit keys type via the multi-tap state",
            screen.contains("if (key.isDigit) { typeDigit(key.digitValue); true }") &&
                screen.contains("model.tapDigit(digit, SystemClock.uptimeMillis())"))
        assertTrue("left-top softkey cycles abc/ABC/123/#+=",
            screen.contains("GarahoKey.SOFT_LEFT_TOP -> { cycleMode(); true }") &&
                screen.contains("model.cycleMode(1)") && screen.contains("leftTop = model.mode.label"))
        assertTrue("up/down move the result focus with repeat",
            screen.contains("GarahoKey.DPAD_UP -> { moveSelection(-1); true }") &&
                screen.contains("GarahoKey.DPAD_DOWN -> { moveSelection(1); true }"))
        assertTrue("left/right move the text cursor",
            screen.contains("GarahoKey.DPAD_LEFT -> { moveCursor(-1); true }") &&
                screen.contains("GarahoKey.DPAD_RIGHT -> { moveCursor(1); true }"))
        assertTrue("delete/clear keep the old keypad bindings",
            screen.contains("GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.POUND -> { deleteChar(); true }") &&
                screen.contains("GarahoKey.SOFT_RIGHT_TOP, GarahoKey.STAR -> { clearQuery(); true }"))
        assertTrue("touch text entry uses an EditText with the same buffer",
            screen.contains("EditText(home)") && screen.contains("addTextChangedListener") &&
                screen.contains("model.updateFromText"))
        assertTrue("IME action and hardware enter route to OK launch",
            screen.contains("IME_ACTION_SEARCH") && screen.contains("launchFocused()"))
        assertTrue("touching a row opens that app",
            screen.contains("setOnClickListener { onRowTapped(index) }") && screen.contains("onRowTapped(index: Int)"))
        assertTrue("touch softkey slots run the same logical-key handler",
            screen.contains("soft.onSlotClick = { slot -> handleLogicalKey(SoftkeySlotPolicy.logicalKey(slot)) }"))
        assertTrue("touch typing is armed without popping the IME on open",
            screen.contains("showSoftInputOnFocus = false") && screen.contains("showSoftInputOnFocus = true") &&
                screen.contains("armTouchIme()"))
        assertTrue("model keeps the standard phone-keypad groups",
            model.contains("WeatherKeypadModel.digitGroup(mode, digit)") &&
                model.contains("WeatherKeypadModel.TextMode.DIGITS"))
    }

    // ------------------------------------------------------------------ matching reuse

    @Test fun matchingReusesTheDrawerMatcherAndSearchAndSortT9Languages() {
        assertTrue("literal matching goes through the existing DrawerSearchPolicy",
            model.contains("DrawerSearchPolicy.matches(query, it.name, it.reading, it.packageName)"))
        assertTrue("T9/Pinyin/Kana runs through SearchAndSort.numericMatchScore",
            model.contains("SearchAndSort.numericMatchScore("))
        assertTrue("numeric queries use the all-language AUTO mode",
            model.contains("mode: SearchLangMode = SearchLangMode.AUTO"))
        assertTrue("highlight ranges are computed by the pure model",
            model.contains("fun highlightRanges(name: String, rawQuery: String)") &&
                screen.contains("highlightedName(result.item.name, result.ranges)"))
        assertTrue("blank queries keep all items, numeric ones are scored and stably sorted",
            model.contains("if (query.isEmpty()) return items.map { DrawerSearchResult(it) }") &&
                model.contains("compareByDescending { it.score }"))
        assertTrue("existing drawer filter is untouched and still literal",
            drawer.contains("DrawerSearchPolicy.matches(fullTextQuery, e.app.name, e.reading, e.app.component.packageName)"))
    }
}
