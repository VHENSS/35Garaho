package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contract for the three formerly touch-only paths in task 27:
 *
 *  1. `GarahoDrawerView.openFullTextSearchDialog` is now the full-screen keypad search page
 *     (`DrawerSearchScreen`), no longer a touch AlertDialog or a Weather text-entry subpage;
 *  2. `Home.openInAppWidgetPicker` is a keypad `ContextMenuDialog` provider list that keeps
 *     the existing allocate → bind/configure → add-tile flow and the orphan-ID cleanup;
 *  3. `KeypadColorEditor.openChannelNumericDialog` is the shared keypad numeric page for R/G/B/A.
 *
 * Every replacement builds on `KeypadDialog` (hang-up/Home-return registration + physical key
 * routing), so none of these paths needs an IME or a touchscreen.
 */
class KeypadMiscContractTest {

    // ------------------------------------------------------------------ helpers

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

    /** Slice from [from] up to the next declaration marker [to]. Fails loudly if absent. */
    private fun slice(src: String, from: String, to: String): String {
        val start = src.indexOf(from)
        assertTrue("missing source marker: $from", start >= 0)
        val end = src.indexOf(to, start + from.length)
        assertTrue("missing end marker '$to' after '$from'", end > start)
        return src.substring(start, end)
    }

    private val drawer: String get() = source("src/main/java/zes/grh/garaho/GarahoDrawerView.kt")
    private val home: String get() = source("src/main/java/zes/grh/ui/launcher/Home.kt")
    private val colorEditor: String get() = source("src/main/java/zes/grh/garaho/KeypadColorEditor.kt")
    private val weatherDialogs: String get() = source("src/main/java/zes/grh/widget/weather/WeatherKeypadDialogs.kt")
    private val contextMenu: String get() = source("src/main/java/zes/grh/garaho/ContextMenuDialog.kt")
    private val numberDialog: String get() = source("src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt")
    private val keypadDialog: String get() = source("src/main/java/zes/grh/core/keypad/KeypadDialog.kt")

    // ------------------------------------------------------------------ 1. drawer search

    @Test fun drawerSearchIsNowAFullScreenFlatKeypadPage() {
        assertFalse("drawer no longer imports the touch AlertDialog",
            drawer.contains("android.app.AlertDialog"))
        assertFalse("drawer no longer creates an EditText search field", drawer.contains("EditText"))
        assertFalse("the old plain-dialog hang-up workaround is no longer needed",
            drawer.contains("wirePlainDialog"))
        assertFalse("the old Weather text-entry subpage is no longer used by search",
            drawer.contains("WeatherTextDialog"))

        val body = slice(drawer, "private fun openFullTextSearchDialog()", "private fun ensureSelectedVisible()")
        assertTrue("opens the new full-screen search page", body.contains("DrawerSearchScreen("))
        assertTrue("starts from the current query", body.contains("initialQuery = fullTextQuery"))
        assertTrue("applies the trimmed query", body.contains("fullTextQuery = DrawerSearchPolicy.normalize(rawQuery)"))
        assertTrue("re-filters from the first entry after applying", body.contains("applyFilter(resetPos = true)"))
        assertTrue("the search page is shown", body.contains(").show()"))
        assertTrue("mirrors the page's T9-aware results into the drawer",
            body.contains("visibleEntries = ordered"))
        assertFalse("no Android AlertDialog builder remains in this path", body.contains("AlertDialog"))
        assertFalse("no Android EditText remains in this path", body.contains("EditText"))
    }

    @Test fun drawerSearchStillUsesTheOriginalNameReadingAndPackageMatch() {
        val filter = slice(drawer, "private fun applyFilter(resetPos: Boolean)", "fun syncChrome()")
        assertTrue("filter delegates to the tested query policy",
            filter.contains("DrawerSearchPolicy.matches(fullTextQuery, e.app.name, e.reading, e.app.component.packageName)"))
        assertTrue("blank query keeps the full list", filter.contains("fullTextQuery.isNotBlank()"))
        assertTrue("search still resets to the first row/cell",
            filter.contains("if (resetPos || selectedIndex >= visibleEntries.size)"))
        assertTrue("the top-right softkey still opens the search page",
            drawer.contains("DrawerKeyPolicy.TopRightAction.OPEN_SEARCH -> openFullTextSearchDialog()"))
        assertTrue("the top-right softkey still clears an active search",
            drawer.contains("DrawerKeyPolicy.TopRightAction.CLEAR_SEARCH"))
        assertTrue("Back still clears an active query before closing the drawer",
            drawer.contains("if (fullTextQuery.isNotEmpty()) {"))
    }

    @Test fun sharedKeypadTextEntryPageIsFullyOperableWithoutTouch() {
        val start = weatherDialogs.indexOf("internal class WeatherTextDialog(")
        assertTrue("WeatherTextDialog must exist for reuse", start >= 0)
        val body = weatherDialogs.substring(start)

        assertTrue("builds on the shared KeypadDialog", body.contains("KeypadDialog(activity, keyConfig, style.prefs)"))
        assertTrue("physical-key text state machine", body.contains("WeatherKeypadTextModel(initial, maxLength)"))
        for (key in listOf("DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "OK", "BACK", "STAR", "POUND")) {
            assertTrue("text page handles $key", body.contains("GarahoKey.$key"))
        }
        assertTrue("digits are handled by the keypad state machine", body.contains("if (key.isDigit)"))
        assertTrue("abc/ABC/123/#+= mode switching stays reachable", body.contains("GarahoKey.SOFT_LEFT_TOP"))
        assertTrue("delete stays reachable", body.contains("GarahoKey.SOFT_LEFT_BOTTOM"))
        assertTrue("clear stays reachable", body.contains("GarahoKey.SOFT_RIGHT_TOP"))
        assertTrue("no accidental IME focus trap on open", body.contains("longPressableKeys = emptySet()"))

        // OK commits + applies; Back/right-bottom cancels without applying.
        val submit = slice(body, "private fun submit()", "private fun labelButton")
        assertTrue("submit dismisses before applying", submit.indexOf("dialog.dismiss()") < submit.indexOf("onApply(value)"))
        val back = body.substring(
            body.indexOf("GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {"),
            body.indexOf("GarahoKey.SOFT_LEFT_TOP", body.indexOf("GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {"))
        )
        assertTrue("Back dismisses the text page", back.contains("dialog.dismiss()"))
        assertFalse("Back must not apply the query", back.contains("onApply"))
        assertFalse("hang-up uses KeypadDialog's default dismiss (no apply)",
            body.contains("returnHomeAction"))

        // The state machine's phone-keypad multi-tap + character picker are present.
        val model = source("src/main/java/zes/grh/widget/weather/WeatherKeypadModel.kt")
        assertTrue(model.contains("fun tapDigit(digit: Int): Boolean"))
        assertTrue(model.contains("fun commitPending(): Boolean"))
        assertTrue(model.contains("fun step(delta: Int): Boolean"))
        assertTrue("digits multi-tap abc/ABC/123/#+=", model.contains("enum class TextMode"))
    }

    // ------------------------------------------------------------------ 2. widget provider picker

    @Test fun widgetProviderPickerUsesKeypadContextMenuInsteadOfTouchPanel() {
        val body = slice(home, "private fun openInAppWidgetPicker(appWidgetId:Int)", "private fun initialWidgetOptions(")
        assertFalse("no touch Panel picker remains", body.contains("Panel("))
        assertFalse("no touch Panel row helpers remain", body.contains("panel."))
        assertTrue("provider list is the shared keypad vertical menu", body.contains("ContextMenuDialog("))
        assertTrue("builder for the shared keypad menu", body.contains("KeyConfig(p)"))
        assertTrue("existing picker title string", body.contains("getString(R.string.widget_host_add)"))
        assertTrue("themed from the live Home visuals", body.contains("visuals.surface,ink,accent"))
        assertTrue("dismiss cleanup is retained", body.contains("onDismissCallback = {"))
        assertTrue("provider rows are added as picker entries", body.contains("menu.add(WidgetProviderPickerModel.rowTitle(appLabel,widgetLabel,cw,ch)) {"))
        assertTrue("the picker is shown", body.contains("menu.show()"))
        assertFalse("no AlertDialog was substituted", body.contains("AlertDialog"))
        assertFalse("no EditText was substituted", body.contains("EditText"))
    }

    @Test fun widgetProviderDiscoveryCategoryDedupeSortAndEmptyCleanupAreRetained() {
        val body = slice(home, "private fun openInAppWidgetPicker(appWidgetId:Int)", "private fun initialWidgetOptions(")
        assertTrue("profile providers are still enumerated", body.contains("getInstalledProvidersForProfile(prof)"))
        assertTrue("installedProviders remains the fallback", body.contains("mgr.installedProviders"))
        assertTrue("HOME_SCREEN category filter stays", body.contains("WIDGET_CATEGORY_HOME_SCREEN"))
        assertTrue("profile+provider de-duplication stays",
            body.contains("WidgetProviderPickerModel.dedupeKey(it.profile.toString(),it.provider.flattenToString())"))
        assertTrue("app label + widget label ordering stays", body.contains("sortedWith(compareBy<AppWidgetProviderInfo>("))
        assertTrue("row size comes from the existing widgetCells helper", body.contains("widgetCells(info)"))

        val empty = slice(body, "if(providers.isEmpty())", "// Keypad-first provider list")
        assertTrue("empty provider list clears the in-memory pending id", empty.contains("pendingWidgetIdMem=0"))
        assertTrue("empty provider list clears pendingWidgetId", empty.contains("p.edit().remove(\"pendingWidgetId\").commit()"))
        assertTrue("empty provider list frees the allocated id", empty.contains("host.deleteAppWidgetId(appWidgetId)"))
        assertTrue("empty provider list still reports failure", empty.contains("R.string.widget_host_failed"))
    }

    @Test fun widgetProviderSelectionKeepsAllocateBindConfigureAndAddTileFlow() {
        val pick = slice(home, "fun pickAppWidget()", "/** Themed in-app widget picker")
        assertTrue("editing ends first", pick.contains("board.finishEdit()"))
        assertTrue("still allocates an AppWidget id", pick.contains("host.allocateAppWidgetId()"))
        assertTrue("still remembers the pending id", pick.contains("pendingWidgetIdMem=id"))
        assertTrue("still persists pendingWidgetId", pick.contains("p.edit().putInt(\"pendingWidgetId\",id).commit()"))
        assertTrue("still opens the in-app picker", pick.contains("openInAppWidgetPicker(id)"))

        val body = slice(home, "private fun openInAppWidgetPicker(appWidgetId:Int)", "private fun initialWidgetOptions(")
        val action = slice(body, "menu.add(WidgetProviderPickerModel.rowTitle(appLabel,widgetLabel,cw,ch)) {", "menu.show()")
        assertTrue("a pick is recorded before binding", action.contains("picked=true"))
        assertTrue("pending state is claimed by the pick", action.contains("pendingWidgetIdMem=0"))
        assertTrue("pendingWidgetId is cleared on pick", action.contains("p.edit().remove(\"pendingWidgetId\").commit()"))
        val pickAt = action.indexOf("picked=true")
        val bindAt = action.indexOf("bindOrRequestWidget(appWidgetId,info)")
        assertTrue("selection still launches the existing bind/configure/add-tile flow", bindAt > pickAt)
        assertTrue("pending cleared before binding",
            action.indexOf("p.edit().remove(\"pendingWidgetId\").commit()") in pickAt until bindAt)
        assertTrue("binding still uses the allocated id and selected AppWidgetProviderInfo",
            action.contains("bindOrRequestWidget(appWidgetId,info)"))
    }

    @Test fun widgetProviderBackOrHangupFreesTheUnpickedIdWithoutRacingTheBind() {
        val body = slice(home, "private fun openInAppWidgetPicker(appWidgetId:Int)", "private fun initialWidgetOptions(")
        val callback = slice(body, "onDismissCallback = {", "for(info in providers)")
        assertTrue("dismiss cleanup is deferred past the selection action",
            callback.contains("Handler(Looper.getMainLooper()).post {"))
        assertTrue("cleanup uses the tested guard",
            callback.contains("WidgetProviderPickerModel.shouldAbandonPendingWidget("))
        assertTrue("guard receives picked, allocated id and both pending sources",
            callback.contains("picked,appWidgetId,pendingWidgetIdMem,p.getInt(\"pendingWidgetId\",0)"))
        assertTrue("unpicked id is freed", callback.contains("host.deleteAppWidgetId(appWidgetId)"))
        assertTrue("unpicked id clears pendingWidgetId",
            callback.contains("p.edit().remove(\"pendingWidgetId\").commit()"))
        assertTrue("cleanup cannot run before the deferred guard",
            callback.indexOf("Handler(Looper.getMainLooper()).post {") <
                callback.indexOf("host.deleteAppWidgetId(appWidgetId)"))
        assertFalse("cleanup never dismisses a selected flow", callback.contains("bindOrRequestWidget("))
    }

    @Test fun sharedContextMenuIsAFullScreenKeypadListWithDismissCallback() {
        assertTrue("ContextMenuDialog is a KeypadDialog", contextMenu.contains("KeypadDialog(activity, keyConfig)"))
        assertTrue("full-screen list", contextMenu.contains("configureFullscreenWindow(effectSurface)"))
        assertTrue("scrollable provider rows", contextMenu.contains("ScrollView(activity)"))
        for (key in listOf("DPAD_UP", "DPAD_DOWN", "OK", "BACK")) {
            assertTrue("ContextMenuDialog handles $key", contextMenu.contains("GarahoKey.$key"))
        }
        assertTrue("1..9 direct provider pick", contextMenu.contains("if (key.isDigit && key.digitValue in 1..9)"))
        assertTrue("D-pad hold repeat is handled", contextMenu.contains("onRepeatStep(key: GarahoKey, repeatCount: Int)"))
        assertTrue("dismiss callback fires after the menu closes",
            contextMenu.contains("dialog.setOnDismissListener { onDismissCallback?.invoke() }"))
        assertTrue("action runs after dialog dismissal, not before",
            contextMenu.contains("dialog.dismiss()\n            item.action()"))
    }

    // ------------------------------------------------------------------ 3. colour channel numeric entry

    @Test fun colorChannelUsesSharedKeypadNumberDialogInsteadOfTouchAlertDialog() {
        assertFalse("no touch AlertDialog remains in KeypadColorEditor", colorEditor.contains("AlertDialog"))
        assertFalse("no EditText remains in KeypadColorEditor", colorEditor.contains("EditText"))
        assertFalse("no numeric InputType remains in KeypadColorEditor", colorEditor.contains("InputType"))
        assertFalse("no plain-dialog hang-up workaround remains", colorEditor.contains("wirePlainDialog"))

        val body = slice(colorEditor, "private fun openChannelNumericDialog(ch: Int)", "private fun openKeypadHexEditor()")
        assertTrue("invalid channel index is ignored safely", body.contains("val channel = ColorChannel.fromIndex(ch) ?: return"))
        assertTrue("current RGBA is snapshotted for display", body.contains("val current = ColorChannelValues(r, g, b, a)"))
        assertTrue("uses the shared dialog style",
            body.contains("ClockDialogStyle(activity, prefs, surfaceColor, inkColor, accentColor, dark)"))
        assertTrue("uses the existing keypad numeric dialog", body.contains("WidgetKeypadNumberDialog("))
        assertTrue("passes the shared key config", body.contains("keyConfig = keyConfig"))
        assertTrue("title is derived from the channel", body.contains("title = channel.title"))
        assertTrue("initial value is the displayed channel value",
            body.contains("initial = ColorChannelInput.displayValue(channel, current)"))
        assertTrue("range is the channel range (0..255 / 0..100)", body.contains("range = channel.range"))
        assertTrue("step is 1", body.contains("step = 1"))
        assertTrue("format adds % only for alpha", body.contains("format = { value -> ColorChannelInput.format(channel, value) }"))
        assertTrue("commit goes through the tested channel updater", body.contains("ColorChannelInput.updated("))
        assertTrue("commit leaves follow-theme", body.contains("followTheme = false"))
        assertTrue("all committed channels are written back",
            body.contains("r = updated.r") && body.contains("g = updated.g") &&
                body.contains("b = updated.b") && body.contains("a = updated.a"))
        assertTrue("UI is refreshed after commit", body.contains("refreshUi()"))
        assertTrue("the numeric page is shown", body.contains(").show()"))
    }

    @Test fun colorRowsAndHexEditorRemainReachableAfterTheNumericPort() {
        assertTrue("rgb rows still open the numeric page",
            colorEditor.contains("selectedRow in rgbStart until (rgbStart + rgbCount) -> openChannelNumericDialog(selectedRow - rgbStart)"))
        assertTrue("hex editor remains a keypad dialog", colorEditor.contains("openKeypadHexEditor()"))
        assertTrue("hex editor still builds on KeypadDialog",
            slice(colorEditor, "private fun openKeypadHexEditor()", "private fun renderHex(")
                .contains("KeypadDialog(activity, keyConfig, prefs)"))
        assertTrue("rows still adjust by D-pad", colorEditor.contains("GarahoKey.DPAD_LEFT"))
        assertTrue("softkey apply/cancel stays", colorEditor.contains("GarahoKey.SOFT_RIGHT_TOP"))
    }

    @Test fun sharedNumberDialogIsFullyOperableWithoutTouch() {
        assertTrue("WidgetKeypadNumberDialog is a KeypadDialog",
            numberDialog.contains("KeypadDialog(activity, keyConfig, style.prefs)"))
        for (key in listOf("DPAD_LEFT", "DPAD_RIGHT", "DPAD_UP", "DPAD_DOWN", "OK", "BACK")) {
            assertTrue("number page handles $key", numberDialog.contains("GarahoKey.$key"))
        }
        assertTrue("digits type exact values", numberDialog.contains("if (key.isDigit)"))
        assertTrue("range clamping is built in", numberDialog.contains("coerceIn(range.first, range.last)"))
        assertTrue("OK submits the value", numberDialog.contains("submit()"))
        assertTrue("commit reaches the caller", numberDialog.contains("onCommit(value)"))
        assertTrue("Back cancels without committing", numberDialog.contains("private fun back()"))
        assertTrue("softkey step buttons exist",
            numberDialog.contains("GarahoKey.SOFT_LEFT_TOP") && numberDialog.contains("GarahoKey.SOFT_RIGHT_TOP"))
    }

    // ------------------------------------------------------------------ shared keypad lifecycle

    @Test fun allThreeReplacementDialogsInheritKeypadDialogHangupAndKeyRouting() {
        assertTrue("KeypadDialog registers with the global home navigator",
            keypadDialog.contains("GlobalHomeNavigator.registerDismisser(this)"))
        assertTrue("hang-up/Home-return disposes every open keypad dialog",
            keypadDialog.contains("GlobalHomeNavigator.handleHangupKey(event)"))
        assertTrue("unregisters when stopped", keypadDialog.contains("GlobalHomeNavigator.unregisterDismisser(this)"))
        assertTrue("WeatherTextDialog is a KeypadDialog", weatherDialogs.contains("KeypadDialog(activity, keyConfig, style.prefs)"))
        assertTrue("ContextMenuDialog is a KeypadDialog", contextMenu.contains("KeypadDialog(activity, keyConfig)"))
        assertTrue("WidgetKeypadNumberDialog is a KeypadDialog",
            numberDialog.contains("KeypadDialog(activity, keyConfig, style.prefs)"))
        assertFalse("no touch-only AlertDialog remains in the two rewritten files",
            drawer.contains("AlertDialog") || colorEditor.contains("AlertDialog"))
    }
}
