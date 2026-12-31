package zes.grh.widget.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contract for the keypad-first Weather editor rewrite.
 *
 * Guards the original touch-form capability inventory (6 sources, JMA area picker, city
 * search/coords, one-shot location, host/key/URL/headers/JSONPath, size/layout presets,
 * element visibility, refresh interval, test preview, clear and save/cancel), the
 * KeypadDialog/D-pad/softkey wiring, DialogFocus contrast hooks, the touchscreen fallback
 * paths and the draft isolation contract.
 */
class WeatherKeypadEditorContractTest {
    private fun locate(relativeToMain: String): File {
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

    private val sourceDir: File
        get() = locate("src/main/java/zes/grh/widget/weather/WeatherEditor.kt").parentFile!!

    private val resValues: File
        get() = locate("src/main/res/values/weather.xml").parentFile!!

    private val editor: String get() = File(sourceDir, "WeatherEditor.kt").readText()
    private val dialogs: String get() = File(sourceDir, "WeatherKeypadDialogs.kt").readText()
    private val model: String get() = File(sourceDir, "WeatherKeypadModel.kt").readText()
    private val preview: String get() = File(sourceDir, "WeatherPreviewView.kt").readText()

    /**
     * Single-pass comment/string stripper. A comment-first regex would cut `https://` inside a
     * string literal and unbalance the following quote, which swallowed real code in the first
     * draft of this test.
     */
    private fun codeOnly(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' -> {
                    i++
                    while (i < text.length) {
                        when {
                            text[i] == '\\' -> i += 2
                            text[i] == '"' -> {
                                i++
                                break
                            }
                            else -> i++
                        }
                    }
                    out.append("\"\"")
                }
                c == '\'' -> {
                    i++
                    while (i < text.length) {
                        when {
                            text[i] == '\\' -> i += 2
                            text[i] == '\'' -> {
                                i++
                                break
                            }
                            else -> i++
                        }
                    }
                    out.append("''")
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                    i += 2
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun androidStrings(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        return Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .associate { it.groupValues[1] to it.groupValues[2].trim() }
    }

    private fun allDefaultStrings(): Map<String, String> {
        val out = linkedMapOf<String, String>()
        resValues.listFiles { f -> f.isFile && f.name.endsWith(".xml") }
            .orEmpty().sortedBy { it.name }.forEach { out.putAll(androidStrings(it)) }
        return out
    }

    private fun referencedStrings(): Set<String> =
        Regex("R\\.string\\.([A-Za-z0-9_]+)")
            .findAll(editor + dialogs + model + preview)
            .map { it.groupValues[1] }
            .toSet()

    @Test
    fun everyReferencedStringExistsInDefaultResources() {
        val defined = allDefaultStrings()
        val missing = referencedStrings().filter { it !in defined }
        assertTrue("Missing default strings: $missing", missing.isEmpty())
        // No raw enum labels are shown: provider/condition/interval/mapping text all come from arrays.
        assertTrue(editor.contains("activity.resources.getStringArray(R.array.wx_sources)"))
        assertTrue(editor.contains("activity.resources.getStringArray(R.array.wx_skies)"))
        assertTrue(editor.contains("activity.resources.getStringArray(R.array.wx_intervals)"))
        assertTrue(editor.contains("activity.resources.getStringArray(R.array.wx_fields)"))
        assertTrue(editor.contains("sources[source.ordinal]"))
        assertTrue(editor.contains("conditions.toList()"))
        assertTrue(editor.contains("frequencies.toList()"))
        assertTrue(editor.contains("mappings.getOrElse(row.mappingIndex)"))
    }

    @Test
    fun fullLegacyCapabilityInventoryIsStillPresent() {
        val required = listOf(
            // Header/status
            "wx_title", "wx_cached",
            // Provider and location
            "wx_source", "wx_location", "wx_area", "wx_choose_area", "wx_choose", "wx_location_hint",
            "wx_find", "wx_gps", "wx_gps_note", "wx_info", "wx_jma_auto",
            "wx_resolving", "wx_located", "wx_reverse_fallback", "wx_here",
            // Provider fields
            "wx_host", "wx_url", "wx_headers", "wx_key", "wx_secret", "wx_mapping", "wx_open",
            // Refresh / preview / clear / save
            "wx_refresh", "wx_preview", "wx_now", "wx_missing", "wx_fail", "wx_bad", "wx_forecast_only",
            "wx_feels", "wx_humid", "wx_clear", "wx_clear_confirm", "wx_save", "z_cancel", "gui_s_023",
            // Layout and per-size presets
            "widget_layout", "widget_layout_hint", "widget_layout_grid", "widget_layout_stack",
            "widget_layout_minimal", "widget_studio_size", "wx_layout_appearance",
            // Weather elements
            "we_elements_title", "we_elements_hint", "we_hide_element", "we_add_element",
            "we_restore_defaults", "we_toast_element_hidden", "we_toast_element_restored",
            "we_toast_defaults_restored", "we_toast_defaults_unchanged", "we_toast_last_visible",
            "we_elements_all_present",
            // Mandatory JMA-only route + verbatim relay + attribution for Japan locations.
            "garaho_wx_jma_title", "garaho_wx_jma_blocked", "garaho_wx_jma_switch",
            "garaho_wx_jma_change_location", "garaho_wx_jma_japan_only",
            "garaho_wx_jma_attribution", "garaho_wx_jma_verbatim",
            // Per-element labels shared with the layout editor
            "widget_parts_icon", "widget_fonts_wx_value", "widget_fonts_wx_city",
            "widget_fonts_wx_status", "widget_fonts_wx_details", "widget_parts_forecast",
            "widget_parts_title"
        )
        val refs = referencedStrings()
        val missing = required.filter { it !in refs }
        assertTrue("Lost legacy capability strings: $missing", missing.isEmpty())
        for (method in listOf(
            "openSourcePicker", "areas", "search", "locate", "editText", "openSizePicker",
            "openLayoutPicker", "openIntervalPicker", "hideWeatherElement", "addWeatherElement",
            "restoreWeatherElements", "confirmClear", "test", "save", "onPermissionResult", "stopLocation"
        )) {
            assertTrue("missing $method()", editor.contains("fun $method("))
        }
        assertTrue(editor.contains("client.regions(initial.language)"))
        assertTrue(editor.contains("client.cities(text, initial.language)"))
        assertTrue(editor.contains("client.fetch(query, manual = true)"))
        assertTrue(editor.contains("JmaAreas.resolve(lat, lon"))
        assertTrue(editor.contains("Geocoder(activity"))
        assertTrue(editor.contains("requestPermissions(activity, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 503)"))
    }

    @Test
    fun keypadDialogAndSoftkeysDriveTheWholeEditor() {
        assertTrue(editor.contains("private val keyConfig = KeyConfig(prefs)"))
        assertTrue(editor.contains("private val dialog = KeypadDialog(activity, keyConfig, prefs)"))
        assertTrue(editor.contains("HardwareKeyController.Listener"))
        assertTrue(editor.contains("override fun onRepeatStep(key: GarahoKey, repeatCount: Int)"))
        assertTrue(editor.contains("override fun onShortPress(key: GarahoKey)"))
        assertTrue(editor.contains("override fun onLongPress(key: GarahoKey)"))
        assertTrue(editor.contains("GarahoKey.DPAD_UP"))
        assertTrue(editor.contains("GarahoKey.DPAD_DOWN"))
        assertTrue(editor.contains("GarahoKey.DPAD_LEFT"))
        assertTrue(editor.contains("GarahoKey.DPAD_RIGHT"))
        assertTrue(editor.contains("GarahoKey.BACK"))
        assertTrue(editor.contains("GarahoKey.SOFT_LEFT_TOP"))
        assertTrue(editor.contains("GarahoKey.SOFT_LEFT_BOTTOM"))
        assertTrue(editor.contains("GarahoKey.SOFT_RIGHT_TOP"))
        assertTrue(editor.contains("GarahoKey.SOFT_RIGHT_BOTTOM"))
        assertTrue(editor.contains("GarahoKey.OK"))
        assertTrue(editor.contains("dialog.returnHomeAction = { cancelAndClose() }"))
        assertTrue(editor.contains("dialog.setOnDismissListener { handleDismiss() }"))
        assertTrue(editor.contains("dialog.configureFullscreenWindow(background)"))
        assertTrue(editor.contains("dialog.bindSoftkeyBar(softBar)"))
        assertTrue(editor.contains("dialog.syncSoftkeys("))
        assertTrue(editor.contains("SoftkeyScene.EDITOR"))
        assertTrue(editor.contains("SoftkeyBarView(activity, prefs)"))
        assertTrue(editor.contains("SoftkeyLabels("))
        assertTrue(editor.contains("str(R.string.wx_save)"))
        assertTrue(editor.contains("R.string.ce_soft_collapse"))
        assertTrue(editor.contains("R.string.ce_soft_expand"))
        assertTrue(editor.contains("R.string.ce_soft_menu"))
        assertTrue(editor.contains("R.string.ce_soft_cancel"))
        assertTrue(editor.contains("R.string.garaho_font_editor_hint"))
        // The base KeypadDialog owns hang-up; do not re-introduce the old plain-dialog wiring.
        assertFalse(editor.contains("AlertDialog"))
        assertFalse(editor.contains("wirePlainDialog"))
        assertFalse(editor.contains("GlobalHomeNavigator"))
        // Touch rows are selectable and activate exactly like OK.
        assertTrue(editor.contains("setOnClickListener { onRowTapped(i) }"))
        assertTrue(editor.contains("private fun onRowTapped(index: Int)"))
        assertTrue(editor.contains("activateSelected()"))
    }

    @Test
    fun noTouchOnlyControlsOrFocusTrapsInTheMainEditor() {
        val editorCode = codeOnly(editor)
        val dialogCode = codeOnly(dialogs)
        for (code in listOf(editorCode, dialogCode)) {
            for (forbidden in listOf("Spinner", "SeekBar", "ListView", "AutoCompleteTextView", "AlertDialog", "setNegativeButton", "setPositiveButton")) {
                assertFalse("$forbidden still present", code.contains(forbidden))
            }
        }
        assertFalse("no inline EditText focus trap in the row list", editorCode.contains("EditText"))
        assertTrue("the dedicated text subpage owns the sole EditText", dialogs.contains("EditText(activity)"))
        assertTrue(dialogs.contains("doAfterTextChanged"))
        assertTrue(dialogs.contains("SOFT_INPUT_STATE_ALWAYS_HIDDEN"))
        assertTrue(editor.contains("DialogFocus.stripNativeFocus(container)"))
        assertTrue(editor.contains("DialogFocus.stripNativeFocus(header)"))
        assertTrue(editor.contains("DialogFocus.blockDescendantFocus(root)"))
        assertTrue(dialogs.contains("DialogFocus.blockDescendantFocus(root)"))
        assertTrue(dialogs.contains("DialogFocus.stripNativeFocus(tv)"))
        assertTrue(editorCode.contains("rowViews") && editorCode.contains("DialogFocus.applyRow"))
    }

    @Test
    fun textSubpageReachesEveryComplexFieldAndKeepsTouchEntry() {
        assertTrue(dialogs.contains("internal class WeatherTextDialog"))
        assertTrue(dialogs.contains("private val model = WeatherKeypadTextModel(initial, maxLength)"))
        assertTrue(dialogs.contains("model.updateFromText(editable?.toString().orEmpty()"))
        assertTrue(dialogs.contains("InputFilter.LengthFilter(maxLength)"))
        assertTrue(dialogs.contains("R.string.garaho_motion_number_hint"))
        assertTrue(dialogs.contains("R.string.ce_soft_apply"))
        assertTrue(dialogs.contains("R.string.ce_soft_clear"))
        assertTrue(dialogs.contains("R.string.widget_clock_remove"))
        assertTrue(dialogs.contains("SOFT_LEFT_TOP ->"))
        assertTrue(dialogs.contains("SOFT_LEFT_BOTTOM ->"))
        assertTrue(dialogs.contains("SOFT_RIGHT_TOP ->"))
        assertTrue(dialogs.contains("GarahoKey.STAR ->"))
        assertTrue(dialogs.contains("GarahoKey.POUND ->"))
        // Every editable field routes into the same keypad text subpage.
        for (row in listOf(
            "WeatherEditorRow.CITY", "WeatherEditorRow.HOST", "WeatherEditorRow.URL",
            "WeatherEditorRow.HEADERS", "WeatherEditorRow.KEY", "WeatherEditorRow.FIELD_TEMP",
            "WeatherEditorRow.FIELD_DESC", "WeatherEditorRow.FIELD_HIGH",
            "WeatherEditorRow.FIELD_LOW", "WeatherEditorRow.FIELD_HUMID",
            "WeatherEditorRow.FIELD_PRECIP", "WeatherEditorRow.FIELD_WIND"
        )) {
            assertTrue("text subpage unreachable for $row", editor.contains(row))
        }
        assertTrue(editor.contains("fun editText(row: WeatherEditorRow)"))
        assertTrue(editor.contains("WeatherTextDialog("))
        assertTrue(editor.contains("multiLine = row == WeatherEditorRow.HEADERS"))
        assertTrue(editor.contains("password = row == WeatherEditorRow.KEY"))
        assertTrue(editor.contains("maxLength = if (row == WeatherEditorRow.HEADERS) 4096 else 2048"))
        assertTrue(editor.contains("applyText(row, applied)"))
        assertTrue(editor.contains("private fun applyText(row: WeatherEditorRow, value: String)"))
        // Long values still get the original limits and unique per-field setters.
        assertTrue(editor.contains("WeatherEditorRow.FIELD_TEMP, WeatherEditorRow.FIELD_DESC"))
        assertTrue(editor.contains("mappings.getOrElse(row.mappingIndex)"))
        assertTrue(editor.contains("paths[index] = value"))
    }

    @Test
    fun draftIsolationAndSaveCancelSemanticsMatchTheOldForm() {
        val editorCode = codeOnly(editor)
        assertTrue(editor.contains("private val layoutPresets: MutableMap<WidgetSize, WidgetLayoutMode> = initialLayouts.toMutableMap()"))
        assertTrue(editor.contains("WidgetSize.values().forEach { if (!layoutPresets.containsKey(it)) layoutPresets[it] = WidgetLayoutMode.GRID }"))
        assertTrue(editor.contains("private fun currentLayout()"))
        assertTrue(editor.contains("onSave(request, interval, preview?.takeIf { it.first == request }?.second, layoutPresets.toMap())"))
        assertTrue(editor.contains("SettingsHistory.recordCurrent"))
        assertTrue(editor.contains("onClear()"))
        assertTrue(editor.contains("fun close()"))
        assertTrue(editor.contains("private fun handleDismiss()"))
        assertTrue(editor.contains("scope.cancel()"))
        assertTrue(editor.contains("action?.cancel()"))
        assertTrue(editor.contains("if (dismissed) return"))
        // Draft fields never touch SharedPreferences directly; only the shared element helper does.
        assertFalse(editorCode.contains("prefs.edit()"))
        assertFalse(editorCode.contains("credentials.edit()"))
        assertFalse(dialogs.contains("prefs.edit()"))
        assertFalse(editorCode.contains(".edit()"))
        // Per-provider key memory and the exact pref key names preserved.
        assertTrue(editor.contains("Weather.privateString(credentials, \"key.\" + it.name)"))
        assertTrue(editor.contains("keys[source] = keyText"))
        assertTrue(editor.contains("keyText = keys[next] ?: \"\""))
        // Preview only applies to the saved request when it belongs to that request.
        assertTrue(editor.contains("preview?.takeIf { it.first == request }?.second"))
        assertTrue(editor.contains("layoutPreview.show(activeSize, currentLayout())"))
        assertTrue(editor.contains("layoutPresets[activeSize] = mode"))
        // Weather elements keep their immediate-apply, shared-prefs contract.
        assertTrue(editor.contains("WidgetElements.weatherOneByOne(prefs)"))
        assertTrue(editor.contains("WidgetElements.visibleParts(prefs, \"weather\", oneByOne)"))
        assertTrue(editor.contains("WidgetElements.hiddenParts(prefs, \"weather\", oneByOne)"))
        assertTrue(editor.contains("WidgetElements.setVisible(prefs, \"weather\", part, false, oneByOne)"))
        assertTrue(editor.contains("WidgetElements.setVisible(prefs, \"weather\", part, true, oneByOne)"))
        assertTrue(editor.contains("WidgetElements.restoreDefaults(prefs, \"weather\", oneByOne)"))
        assertTrue(editor.contains("private fun afterWeatherElementsChanged()"))
        assertTrue(editor.contains("layoutPreview.invalidate()"))
        assertTrue(editor.contains("(activity as? zes.grh.ui.launcher.Home)?.changed()"))
        // The async work keeps the old cancellation/HTTP error contract.
        assertTrue(editor.contains("withContext(Dispatchers.IO) { fetch() }"))
        assertTrue(editor.contains("catch (cancel: CancellationException)"))
        assertTrue(editor.contains("throw cancel"))
        assertTrue(editor.contains("exception is HttpStatus"))
        assertTrue(editor.contains("exception is IOException"))
    }

    @Test
    fun closeHangupPermissionAndLocationHooksRemainAvailable() {
        assertTrue(editor.contains("fun show()"))
        assertTrue(editor.contains("fun close()"))
        assertTrue(editor.contains("fun stopLocation()"))
        assertTrue(editor.contains("fun onPermissionResult()"))
        assertTrue(editor.contains("awaitingPermission = true"))
        assertTrue(editor.contains("if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION))"))
        assertTrue(editor.contains("locationTimeout = scope.launch"))
        assertTrue(editor.contains("delay(20_000)"))
        assertTrue(editor.contains("private val manager get() = activity.getSystemService(Context.LOCATION_SERVICE) as? LocationManager"))
        assertTrue(editor.contains("LocationListener"))
        assertTrue(editor.contains("reverse(lat, lon)"))
        assertTrue(editor.contains("private fun placeName(address: Address)"))
        assertTrue(editor.contains("placeName(it)"))
        assertTrue(editor.contains("onLocationChanged(location: Location)"))
        // KeypadDialog owns the GlobalHomeNavigator dismisser; the editor just returns home safely.
        assertTrue(editor.contains("dialog.returnHomeAction = { cancelAndClose() }"))
    }

    @Test
    fun dialogFocusHighContrastWiringCoversRowsMenusAndButtons() {
        assertTrue(dialogs.contains("val palette: DialogFocusPalette = DialogFocus.palette(surface, accent, ink)"))
        assertTrue(dialogs.contains("DialogFocus.ensureContrast(accent, surface, 4.5)"))
        assertTrue(dialogs.contains("DialogFocus.ensureContrast(DialogFocus.blend(ink, surface, 0.30f), surface, 4.0)"))
        assertTrue(dialogs.contains("DialogFocus.contentOn("))
        assertTrue(dialogs.contains("DialogFocus.applyRow(tv, focused, style.palette"))
        assertTrue(editor.contains("DialogFocus.applyRow("))
        assertTrue(editor.contains("focusPalette"))
        assertTrue(dialogs.contains("DialogFocus.focusDrawable(style.palette"))
        assertTrue(dialogs.contains("DialogFocus.ensureContrast(style.ink, style.secondaryButtonBg, 3.0)"))
        assertTrue(editor.contains("DialogFocus.stripNativeFocus(container)"))
        assertTrue(editor.contains("DialogFocus.stripNativeFocus(header)"))
        assertTrue(editor.contains("DialogFocus.blockDescendantFocus(root)"))
        assertTrue(dialogs.contains("DialogFocus.stripNativeFocus(tv)"))
        assertTrue(dialogs.contains("DialogFocus.blockDescendantFocus(root)"))
        assertTrue(dialogs.contains("DialogFocus.blend(surface, ink, if (palette.dark) 0.16f else 0.06f)"))
        // Rows use the weighted corner radius (capped at half the row height) from DialogCorners.
        assertTrue(dialogs.contains("DialogCorners.radiusPx(prefs, density)"))
        assertTrue(editor.contains("DialogCorners.radiusPx(prefs, density)"))
    }

    @Test
    fun noTodoFixmeEmptyCallbacksOrRawEnumLabelsInNewSources() {
        val files = listOf(
            File(sourceDir, "WeatherEditor.kt"),
            File(sourceDir, "WeatherKeypadDialogs.kt"),
            File(sourceDir, "WeatherKeypadModel.kt"),
            File(sourceDir, "WeatherPreviewView.kt")
        )
        for (file in files) {
            val raw = file.readText()
            val code = codeOnly(raw)
            assertFalse("TODO in ${file.name}", raw.contains("TODO"))
            assertFalse("FIXME in ${file.name}", raw.contains("FIXME"))
            assertFalse("empty callback in ${file.name}", Regex("\\{\\s*\\}").containsMatchIn(code))
            // Enum .name is allowed only for the backup-stable `key.<SOURCE>` preference names,
            // never for a user-visible label.
            for (fn in listOf("rowLabel(", "rowValue(", "layoutLabel(")) {
                val body = code.substringAfter("private fun $fn", "")
                    .substringBefore("\n\n")
                assertFalse("enum .name leaked into $fn in ${file.name}", body.contains(".name"))
            }
            assertFalse("provider enum label leak in ${file.name}", Regex("\\bsource\\.name\\b").containsMatchIn(code))
            assertFalse("sky enum label leak in ${file.name}", Regex("\\bsky\\.name\\b").containsMatchIn(code))
        }
        // Provider labels must come from wx_sources, never hard-coded English literals.
        val editorCode = codeOnly(editor)
        for (literal in listOf("Open-Meteo", "QWeather", "OpenWeatherMap", "Seniverse", "Custom JSON", "JMA · Japan")) {
            assertFalse("hard-coded provider label $literal", editorCode.contains(literal))
        }
    }

    @Test
    fun previewViewSupportsWeightedPaneAndShowsTestedReport() {
        assertTrue(preview.contains("fun showReport(report: Report?)"))
        assertTrue(preview.contains("MeasureSpec.EXACTLY"))
        assertTrue(preview.contains("usableH / aspect"))
        assertTrue(editor.contains("layoutPreview.showReport(report)"))
        assertTrue(editor.contains("layoutPreview.show(activeSize, currentLayout())"))
    }

    @Test
    fun weatherSettingsAndSubDialogsEnterWithoutTransitionAnimation() {
        // Settings sub-pages and sub-dialogs open/close directly: the weather editor and both
        // weather sub-dialogs must use the instant PanelMotion path, never the animated one.
        val editorCode = codeOnly(editor)
        assertTrue(editor.contains("PanelMotion.applyInstant(dialog)"))
        assertFalse(editorCode.contains("PanelMotion.apply(dialog"))
        val dialogCount = Regex("KeypadDialog\\(").findAll(codeOnly(dialogs)).count()
        assertEquals(2, dialogCount)
        assertEquals(dialogCount, Regex("PanelMotion\\.applyInstant\\(").findAll(dialogs).count())
        assertFalse("animated PanelMotion.apply remains in weather sub-dialogs",
            dialogs.contains("PanelMotion.apply(dialog"))
    }
}
