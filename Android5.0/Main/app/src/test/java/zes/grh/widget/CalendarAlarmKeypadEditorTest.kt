package zes.grh.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.Languages
import zes.grh.core.keypad.TestMemoryPrefs
import zes.grh.widget.alarm.AlarmAction
import zes.grh.widget.alarm.AlarmEditorModel
import zes.grh.widget.alarm.AlarmLayout
import zes.grh.widget.alarm.AlarmRow
import zes.grh.widget.alarm.AlarmStyle
import zes.grh.widget.calendar.CalendarAction
import zes.grh.widget.calendar.CalendarEditorModel
import zes.grh.widget.calendar.CalendarRow
import zes.grh.widget.calendar.CalendarStyle
import java.io.File
import java.util.Locale

/**
 * Source contracts + pure-JVM behaviour for the keypad-first Calendar / Alarm widget editors.
 *
 * The source half pins down the user requirement: no touch-only Dialog/SwitchCompat/SeekBar UI
 * remains, the editors are real KeypadDialogs with a single scrollable row column, D-pad row
 * navigation, context softkeys, DialogFocus highlighting and the global hang-up cancel path.
 * It also proves every string token, preference key and legacy rule from the old touch dialogs
 * is still present. The model half tests row traversal, wrap-around, all legacy agenda/list
 * rules, numeric clamps, holiday parsing/validation, the calendar language key, per-size alarm
 * layouts, and that drafts only reach the original prefs keys on an explicit Save.
 */
class CalendarAlarmKeypadEditorTest {
    // ---------------------------------------------------------------- locating sources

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

    private val calendarSettingsFile: File
        get() = locate("src/main/java/zes/grh/widget/calendar/CalendarSettings.kt")
    private val calendarModelFile: File
        get() = locate("src/main/java/zes/grh/widget/calendar/CalendarEditorModel.kt")
    private val calendarHolidayFile: File
        get() = locate("src/main/java/zes/grh/widget/calendar/CalendarHolidayDialog.kt")
    private val alarmSettingsFile: File
        get() = locate("src/main/java/zes/grh/widget/alarm/AlarmSettings.kt")
    private val alarmModelFile: File
        get() = locate("src/main/java/zes/grh/widget/alarm/AlarmEditorModel.kt")
    private val calendarLayoutFile: File
        get() = locate("src/main/java/zes/grh/widget/calendar/CalendarLayout.kt")
    private val alarmLayoutFile: File
        get() = locate("src/main/java/zes/grh/widget/AlarmLayout.kt")
    private val sharedMathFile: File
        get() = locate("src/main/java/zes/grh/widget/KeypadWidgetEditorModel.kt")
    private val numberDialogFile: File
        get() = locate("src/main/java/zes/grh/widget/WidgetKeypadNumberDialog.kt")

    private val calendarSettings: String get() = calendarSettingsFile.readText()
    private val calendarModel: String get() = calendarModelFile.readText()
    private val calendarHoliday: String get() = calendarHolidayFile.readText()
    private val alarmSettings: String get() = alarmSettingsFile.readText()
    private val alarmModel: String get() = alarmModelFile.readText()
    private val numberDialog: String get() = numberDialogFile.readText()
    private val calendarAll: String get() = calendarSettings + calendarHoliday + calendarModel
    private val alarmAll: String get() = alarmSettings + alarmModel

    /** Strips comments and string literals so absence checks cannot trip on documentation. */
    private fun codeOnly(text: String): String {
        var t = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("(?m)//.*$"), "")
        t = t.replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
        return t
    }

    // ---------------------------------------------------------------- source contracts

    @Test
    fun calendarSettingsIsFullScreenKeypadDialogWithDpadRowNavigation() {
        val code = codeOnly(calendarSettings)
        for (token in listOf(
            "KeypadDialog(a, keyConfig, prefs)",
            "configureFullscreenWindow(paper)",
            "bindSoftkeyBar(soft)",
            "SoftkeyBarView(a, prefs)",
            "syncSoftkeys(",
            "SoftkeyScene.EDITOR",
            "SoftkeyLabels(",
            "returnHomeAction = { cancelAndClose() }",
            "dialog.setOnDismissListener { dismissed = true }",
            "object : HardwareKeyController.Listener",
            "override fun onRepeatStep(key: GarahoKey, repeatCount: Int)",
            "override fun onShortPress(key: GarahoKey)",
            "GarahoKey.DPAD_UP ->",
            "GarahoKey.DPAD_DOWN ->",
            "GarahoKey.DPAD_LEFT ->",
            "GarahoKey.DPAD_RIGHT ->",
            "GarahoKey.OK ->",
            "GarahoKey.BACK ->",
            "GarahoKey.SOFT_LEFT_TOP ->",
            "GarahoKey.SOFT_LEFT_BOTTOM ->",
            "GarahoKey.SOFT_RIGHT_BOTTOM ->",
            "DialogFocus.applyRow(rowViews[i], focused, palette",
            "DialogFocus.stripNativeFocus(this)",
            "DialogFocus.palette(paper, accent, ink)",
            "ScrollView(a)",
            "smoothScrollTo(0,",
            "setOnClickListener { onRowTapped(row) }"
        )) {
            assertTrue("CalendarSettings missing keypad token: $token", code.contains(token))
        }
        // Single column, no touch-only focus traps: Spinner / SeekBar / SwitchCompat / raw
        // Dialog / EditText / NumberEdit must not survive in the main editor (the one text field
        // lives in CalendarHolidayDialog as a keypad-reachable sub-page).
        for (banned in listOf(
            "SwitchCompat", "SeekBar", "Spinner", "ListView", "NumberEdit", "EditText",
            "android.app.Dialog", "AlertDialog"
        )) {
            assertFalse("CalendarSettings still contains touch-only $banned", code.contains(banned))
        }
    }

    @Test
    fun alarmSettingsIsFullScreenKeypadDialogWithDpadRowNavigation() {
        val code = codeOnly(alarmSettings)
        for (token in listOf(
            "KeypadDialog(a, keyConfig, prefs)",
            "configureFullscreenWindow(paper)",
            "bindSoftkeyBar(soft)",
            "SoftkeyBarView(a, prefs)",
            "syncSoftkeys(",
            "SoftkeyScene.EDITOR",
            "SoftkeyLabels(",
            "returnHomeAction = { cancelAndClose() }",
            "dialog.setOnDismissListener { dismissed = true }",
            "object : HardwareKeyController.Listener",
            "override fun onRepeatStep(key: GarahoKey, repeatCount: Int)",
            "override fun onShortPress(key: GarahoKey)",
            "GarahoKey.DPAD_UP ->",
            "GarahoKey.DPAD_DOWN ->",
            "GarahoKey.DPAD_LEFT ->",
            "GarahoKey.DPAD_RIGHT ->",
            "GarahoKey.OK ->",
            "GarahoKey.BACK ->",
            "GarahoKey.SOFT_LEFT_TOP ->",
            "GarahoKey.SOFT_LEFT_BOTTOM ->",
            "GarahoKey.SOFT_RIGHT_BOTTOM ->",
            "DialogFocus.applyRow(rowViews[i], focused, palette",
            "DialogFocus.stripNativeFocus(this)",
            "DialogFocus.palette(paper, accent, ink)",
            "ScrollView(a)",
            "smoothScrollTo(0,",
            "setOnClickListener { onRowTapped(row) }"
        )) {
            assertTrue("AlarmSettings missing keypad token: $token", code.contains(token))
        }
        for (banned in listOf(
            "SwitchCompat", "SeekBar", "Spinner", "ListView", "NumberEdit", "EditText",
            "android.app.Dialog", "AlertDialog"
        )) {
            assertFalse("AlarmSettings still contains touch-only $banned", code.contains(banned))
        }
    }

    @Test
    fun holidayTextEntryIsAKeypadReachableFullScreenSubPage() {
        val holiday = codeOnly(calendarHoliday)
        for (token in listOf(
            "KeypadDialog(activity, keyConfig, style.prefs)",
            "rawKeyInterceptor",
            "KeyEvent.KEYCODE_BACK",
            "GarahoKey.BACK",
            "GarahoKey.OK",
            "GarahoKey.SOFT_LEFT_TOP",
            "GarahoKey.SOFT_RIGHT_BOTTOM",
            "InputFilter.LengthFilter(4096)",
            "CalendarEditorModel.holidayError",
            "SoftkeyBarView(activity, style.prefs)",
            "configureFullscreenWindow(style.surface)",
            "bindSoftkeyBar(soft)",
            "SoftkeyLabels(",
            "EditText(activity)"
        )) {
            assertTrue("CalendarHolidayDialog missing token: $token", holiday.contains(token))
        }
        assertTrue("Holidays row must open the keypad text sub-page",
            calendarSettings.contains("CalendarAction.HOLIDAYS -> openHolidayDialog()"))
        assertTrue(calendarSettings.contains("CalendarHolidayDialog("))
        // The text field is confined to the sub-page; the main list leaves no EditText focus trap.
        assertFalse(codeOnly(calendarSettings).contains("EditText"))
        assertFalse(codeOnly(alarmSettings).contains("EditText"))
    }

    @Test
    fun numericEntrySubPageCoversBothHardwareAndTouchPaths() {
        val code = codeOnly(numberDialog)
        for (token in listOf(
            "KeypadDialog(activity, keyConfig, style.prefs)",
            "object : HardwareKeyController.Listener",
            "override fun onRepeatStep(key: GarahoKey, repeatCount: Int)",
            "override fun onShortPress(key: GarahoKey)",
            "GarahoKey.DPAD_LEFT ->",
            "GarahoKey.DPAD_RIGHT ->",
            "GarahoKey.DPAD_UP ->",
            "GarahoKey.DPAD_DOWN ->",
            "GarahoKey.OK ->",
            "GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM ->",
            "GarahoKey.SOFT_LEFT_TOP ->",
            "GarahoKey.SOFT_RIGHT_TOP ->",
            "GarahoKey.STAR ->",
            "key.isDigit",
            "ce_number_range_fmt",
            "ce_number_hint",
            "ce_number_error",
            "ce_number_typing",
            "ClockDialogButtons.confirmRow(",
            "ClockDialogButtons.secondary(",
            "KeypadWidgetEditorMath.repeatMultiplier(repeatCount)",
            "configureFullscreenWindow(style.surface)",
            "bindSoftkeyBar(soft)",
            "syncSoftkeys(",
            "SoftkeyScene.EDITOR",
            "SoftkeyLabels("
        )) {
            assertTrue("WidgetKeypadNumberDialog missing token: $token", code.contains(token))
        }
        // Touch users can step ±1 and ±10 and confirm/cancel; the old slider's exact numeric
        // entry is preserved by digit typing + OK.
        for (label in listOf("\"−10\"", "\"−1\"", "\"+1\"", "\"+10\"")) {
            assertTrue("numeric touch step missing: $label", numberDialog.contains(label))
        }
        assertTrue("Calendar numeric rows must use the touch-friendly keypad number sub-page",
            codeOnly(calendarSettings).contains("WidgetKeypadNumberDialog("))
        assertFalse("Calendar must not use the touch-free clock number dialog",
            codeOnly(calendarSettings).contains("ClockNumberDialog"))
    }

    @Test
    fun everyOriginalCalendarStringTokenIsStillUsed() {
        val oldTokens = listOf(
            "cal_align", "cal_aligns", "cal_all_off", "cal_dates", "cal_edge", "cal_edges",
            "cal_events", "cal_heading", "cal_list", "cal_list_hint", "cal_month",
            "cal_offset_x", "cal_offset_y", "cal_preview", "cal_size", "cal_wide_agenda",
            "cal_wide_calendar", "cal_wide_hint", "cal_wide_mode", "cal_year", "reset_default",
            "widget_agenda", "widget_calendar", "widget_holiday_error", "widget_holiday_help",
            "widget_holidays", "widget_monday", "widget_save", "widget_sunday", "widget_week",
            "z_cancel"
        )
        for (token in oldTokens) {
            assertTrue("original Calendar string token lost: $token",
                calendarAll.contains("R.string.$token"))
        }
        // Calendar language was reached from the old Widget Layout Editor; the keypad Calendar
        // Settings editor now exposes the same existing strings + pref key too.
        for (token in listOf("calendar_language", "calendar_language_follow")) {
            assertTrue("Calendar language token lost: $token", calendarAll.contains("R.string.$token"))
        }
        for (token in listOf("ce_soft_edit", "ce_soft_save", "ce_soft_cancel", "ce_on", "ce_off")) {
            assertTrue("shared keypad chrome token missing: $token", calendarAll.contains("R.string.$token"))
        }
    }

    @Test
    fun everyOriginalAlarmStringTokenIsStillUsed() {
        val oldTokens = listOf(
            "alarm_accent", "alarm_countdown", "alarm_style", "alarm_style_hint",
            "alarm_style_reset", "alarm_weekday", "widget_layout", "widget_layout_grid",
            "widget_layout_hint", "widget_layout_minimal", "widget_layout_stack",
            "widget_save", "z_cancel"
        )
        for (token in oldTokens) {
            assertTrue("original Alarm string token lost: $token",
                alarmAll.contains("R.string.$token"))
        }
        for (token in listOf("ce_soft_edit", "ce_soft_save", "ce_soft_cancel", "ce_on", "ce_off")) {
            assertTrue("shared keypad chrome token missing: $token", alarmAll.contains("R.string.$token"))
        }
    }

    @Test
    fun allOriginalPreferenceKeysAndSaveCancelResetSemanticsArePresent() {
        // Calendar reads/writes the same keys through the untouched CalendarStyle + literals.
        for (token in listOf(
            "CalendarStyle.read(prefs)", "model.design.save(editor)",
            "putBoolean(\"widgets.monday\", model.monday)",
            "putBoolean(\"widgets.agenda\", model.sync)",
            "putString(\"widgets.holidays\", model.normalizedHolidays())",
            "Languages.CALENDAR_KEY", "model.languageTag",
            "SettingsHistory.recordCurrent(it)", "Reset.matches(Reset.Group.CALENDAR, key)",
            "dialog.dismiss()\n        onSaved?.invoke()"
        )) {
            assertTrue("Calendar save/reset token missing: $token", calendarSettings.contains(token))
        }
        assertTrue("Calendar must expose all original style keys via unchanged CalendarStyle",
            calendarLayoutFile.readText().contains("widgets.calendar.wideMode"))
        for (key in listOf(
            "widgets.calendar.month", "widgets.calendar.year", "widgets.calendar.list",
            "widgets.calendar.size", "widgets.calendar.edge", "widgets.calendar.align",
            "widgets.calendar.x", "widgets.calendar.y"
        )) {
            assertTrue("CalendarStyle pref key lost: $key",
                calendarLayoutFile.readText().contains(key))
        }
        // Calendar cancel is dismiss-only: a single prefs.edit() in the whole file (inside save).
        val calCode = codeOnly(calendarSettings)
        assertEquals("Calendar should write prefs only from Save", 1, Regex("prefs\\.edit\\(\\)").findAll(calCode).count())
        assertTrue("Calendar returnHomeAction must use the cancel path",
            calCode.contains("returnHomeAction = { cancelAndClose() }"))

        // Alarm: same three switch keys, AlarmStyle.reset + per-size AlarmLayout storage.
        for (key in listOf(
            "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent"
        )) {
            assertTrue("Alarm switch pref key lost: $key", alarmSettings.contains(key))
        }
        for (token in listOf(
            "AlarmStyle.WEEKDAY", "AlarmStyle.COUNTDOWN", "AlarmStyle.ACCENT",
            "AlarmStyle.weekday(prefs)", "AlarmStyle.countdown(prefs)", "AlarmStyle.accent(prefs)",
            "AlarmLayout.mode(prefs, it)", "AlarmLayout.remember(editor, model.layouts)",
            "AlarmStyle.reset(prefs.edit())", "WidgetSizes.current(prefs, \"alarm\")",
            "SettingsHistory.recordCurrent(it)", "dialog.dismiss()\n        onSaved()"
        )) {
            assertTrue("Alarm save/reset token missing: $token", alarmSettings.contains(token))
        }
        assertTrue("Alarm per-size layout keys live in AlarmLayout",
            alarmLayoutFile.readText().contains("PREFIX + size.key"))
        assertTrue("Alarm returnHomeAction must use the cancel path",
            codeOnly(alarmSettings).contains("returnHomeAction = { cancelAndClose() }"))
    }

    @Test
    fun keypadEditorModelsRemainNoAndroidPureFiles() {
        for (file in listOf(calendarModelFile, alarmModelFile, sharedMathFile)) {
            val text = file.readText()
            assertFalse("${file.name} must not import Android", text.contains("import android."))
            assertFalse("${file.name} must not use R.", text.contains("R.string."))
        }
        // The edits are draft-only in the models: no SharedPreferences type is imported there.
        assertFalse(codeOnly(calendarModel).contains("SharedPreferences"))
        assertFalse(codeOnly(alarmModel).contains("SharedPreferences"))
    }

    // ---------------------------------------------------------------- Calendar model

    private fun calendar(
        sync: Boolean = false,
        monday: Boolean = false,
        holidays: String = "",
        style: CalendarStyle = CalendarStyle(),
        language: String = "",
        preview: Int = 0
    ) = CalendarEditorModel(style, monday, sync, holidays, language, preview)

    @Test
    fun calendarRowsWrapAndExposeEveryOriginalSetting() {
        val model = calendar()
        assertEquals(
            listOf(
                CalendarRow.YEAR, CalendarRow.MONTH, CalendarRow.EDGE, CalendarRow.ALIGN,
                CalendarRow.SIZE, CalendarRow.OFFSET_X, CalendarRow.OFFSET_Y, CalendarRow.AGENDA,
                CalendarRow.WIDE_MODE, CalendarRow.WEEK_START, CalendarRow.HOLIDAYS,
                CalendarRow.PREVIEW_SIZE, CalendarRow.CAL_LANGUAGE, CalendarRow.RESET,
                CalendarRow.SAVE, CalendarRow.CANCEL
            ),
            model.rows()
        )
        // Without system events the event-list row is hidden, exactly like the old dialog.
        assertFalse(model.rows().contains(CalendarRow.LIST))
        assertEquals(CalendarRow.YEAR, model.currentRow())

        // Up at the first row wraps to the last row; Down at the last row wraps to the first.
        model.move(-1)
        assertEquals(CalendarRow.CANCEL, model.currentRow())
        model.move(1)
        assertEquals(CalendarRow.YEAR, model.currentRow())

        val visited = mutableSetOf<CalendarRow>()
        repeat(model.rows().size) {
            visited += model.currentRow()
            model.move(1)
        }
        assertEquals(model.rows().toSet(), visited)
        assertEquals(CalendarRow.YEAR, model.currentRow())
        assertEquals(0, model.selectedIndex())

        // Touch taps select a row without moving the list.
        assertTrue(model.select(CalendarRow.HOLIDAYS))
        assertEquals(CalendarRow.HOLIDAYS, model.currentRow())
        assertEquals(CalendarAction.HOLIDAYS, model.actionForCurrent())
    }

    @Test
    fun calendarAgendaAndWideModeRulesMirrorTheLegacyDialog() {
        // Stale draft: list=true + agenda-only without system events is normalised on open.
        val stale = calendar(
            sync = false,
            style = CalendarStyle(month = true, year = true, list = true, wideMode = CalendarStyle.WIDE_AGENDA_ONLY)
        )
        assertFalse(stale.sync)
        assertFalse(stale.design.list)
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, stale.design.wideMode)

        // Turning system events on brings the list along; turning it off removes both.
        assertTrue(stale.select(CalendarRow.AGENDA))
        assertTrue(stale.toggle(CalendarRow.AGENDA))
        assertTrue(stale.sync)
        assertTrue(stale.design.list)
        assertTrue(stale.rows().contains(CalendarRow.LIST))
        assertTrue(stale.toggle(CalendarRow.AGENDA))
        assertFalse(stale.sync)
        assertFalse(stale.design.list)
        assertFalse(stale.rows().contains(CalendarRow.LIST))

        // 4×2 Agenda-only turns system events + the list on and switches the preview to 4×2.
        val model = calendar(sync = false)
        assertTrue(model.select(CalendarRow.WIDE_MODE))
        assertTrue(model.choose(CalendarRow.WIDE_MODE, 1))
        assertEquals(CalendarStyle.WIDE_AGENDA_ONLY, model.design.wideMode)
        assertTrue(model.sync)
        assertTrue(model.design.list)
        assertEquals(CalendarEditorModel.PREVIEW_4X2, model.previewSize)
        assertEquals(4, model.previewCols())
        assertEquals(2, model.previewRows())

        // Hiding the list falls 4×2 content back to calendar-only but keeps system events on.
        assertTrue(model.select(CalendarRow.LIST))
        assertTrue(model.toggle(CalendarRow.LIST))
        assertFalse(model.design.list)
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, model.design.wideMode)
        assertTrue(model.sync)

        // Switching content to Agenda again and back to Calendar-only never clears events/list.
        assertTrue(model.select(CalendarRow.WIDE_MODE))
        assertTrue(model.choose(CalendarRow.WIDE_MODE, 1))
        assertTrue(model.sync)
        assertTrue(model.design.list)
        assertTrue(model.choose(CalendarRow.WIDE_MODE, 0))
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, model.design.wideMode)
        assertTrue(model.sync)
        assertTrue(model.design.list)

        // Turning system events off clears the list and forces calendar-only, exactly as before.
        assertTrue(model.select(CalendarRow.AGENDA))
        assertTrue(model.toggle(CalendarRow.AGENDA))
        assertFalse(model.sync)
        assertFalse(model.design.list)
        assertFalse(model.rows().contains(CalendarRow.LIST))
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, model.design.wideMode)
    }

    @Test
    fun calendarChoicesAndNumericsCycleStepAndClamp() {
        val model = calendar(style = CalendarStyle(align = 0))
        // Position: Top -> Bottom -> Left -> Right -> Top ...
        assertTrue(model.select(CalendarRow.EDGE))
        assertEquals(0, model.design.edge)
        model.adjust(1)
        assertEquals(1, model.design.edge)
        model.adjust(1)
        model.adjust(1)
        assertEquals(3, model.design.edge)
        model.adjust(1)
        assertEquals(0, model.design.edge)
        model.adjust(-1)
        assertEquals(3, model.design.edge)

        // Alignment: Left -> Center -> Right -> Left.
        model.select(CalendarRow.ALIGN)
        model.adjust(1)
        assertEquals(1, model.design.align)
        model.adjust(1)
        assertEquals(2, model.design.align)
        model.adjust(1)
        assertEquals(0, model.design.align)

        // Week start and title switches toggle.
        model.select(CalendarRow.WEEK_START)
        assertTrue(model.adjust(1))
        assertTrue(model.monday)
        assertTrue(model.adjust(1))
        assertFalse(model.monday)
        model.select(CalendarRow.YEAR)
        assertTrue(model.adjust(1))
        assertTrue(model.design.year)
        assertTrue(model.hasTitle())
        model.select(CalendarRow.MONTH)
        assertTrue(model.toggle(CalendarRow.MONTH))
        assertTrue(model.design.month)

        // Numeric rows step by 1 and clamp to the old slider ranges.
        model.select(CalendarRow.SIZE)
        assertTrue(model.adjust(1))
        assertEquals(101, model.design.size)
        assertEquals(50..200, model.numericRange(CalendarRow.SIZE))
        assertEquals(-100..100, model.numericRange(CalendarRow.OFFSET_X))
        assertNull(model.numericRange(CalendarRow.YEAR))
        assertTrue(model.setNumeric(CalendarRow.SIZE, 999))
        assertEquals(200, model.design.size)
        assertFalse(model.adjust(1)) // already clamped at 200
        assertTrue(model.setNumeric(CalendarRow.SIZE, 1))
        assertEquals(50, model.design.size)
        model.select(CalendarRow.OFFSET_X)
        assertTrue(model.adjust(-1))
        assertEquals(-1, model.design.x)
        assertTrue(model.setNumeric(CalendarRow.OFFSET_X, -999))
        assertEquals(-100, model.design.x)
        model.select(CalendarRow.OFFSET_Y)
        assertTrue(model.adjust(1))
        assertEquals(1, model.design.y)
        assertTrue(model.setNumeric(CalendarRow.OFFSET_Y, 500))
        assertEquals(100, model.design.y)

        // D-pad hold repeats accelerate exactly like the Clock Editor family.
        model.select(CalendarRow.SIZE)
        model.setNumeric(CalendarRow.SIZE, 100)
        assertTrue(model.adjust(1, repeatCount = 16))
        assertEquals(110, model.design.size)
        assertTrue(model.adjust(-1, repeatCount = 8))
        assertEquals(105, model.design.size)

        // Rows without an adjustable value are handled but do not mutate the draft.
        model.select(CalendarRow.RESET)
        assertFalse(model.adjust(1))
        model.select(CalendarRow.SAVE)
        assertFalse(model.adjust(1))
        assertFalse(model.toggle(CalendarRow.SAVE))
    }

    @Test
    fun calendarPreviewSizeCyclesThroughTheOriginalThreePresets() {
        val model = calendar()
        assertEquals(CalendarStyle.WIDE_CALENDAR_ONLY, model.design.wideMode)
        assertTrue(model.select(CalendarRow.PREVIEW_SIZE))
        assertEquals(0, model.choiceIndex(CalendarRow.PREVIEW_SIZE))
        model.adjust(1)
        assertEquals(1, model.previewSize)
        assertEquals(4, model.previewCols())
        assertEquals(2, model.previewRows())
        model.adjust(1)
        assertEquals(2, model.previewSize)
        assertEquals(2, model.previewCols())
        assertEquals(2, model.previewRows())
        model.adjust(1)
        assertEquals(0, model.previewSize)
        assertEquals(4, model.previewCols())
        assertEquals(4, model.previewRows())

        assertEquals(4, CalendarEditorModel.previewCols(CalendarEditorModel.PREVIEW_4X4))
        assertEquals(4, CalendarEditorModel.previewRows(CalendarEditorModel.PREVIEW_4X4))
        assertEquals(4, CalendarEditorModel.previewCols(CalendarEditorModel.PREVIEW_4X2))
        assertEquals(2, CalendarEditorModel.previewRows(CalendarEditorModel.PREVIEW_4X2))
        assertEquals(2, CalendarEditorModel.previewCols(CalendarEditorModel.PREVIEW_2X2))
        assertEquals(2, CalendarEditorModel.previewRows(CalendarEditorModel.PREVIEW_2X2))
    }

    @Test
    fun calendarHolidayTokensValidationAndNormalisationMatchTheLegacyRules() {
        assertEquals(
            listOf("01-01", "2026-12-25", "01-02", "12-31"),
            CalendarEditorModel.splitHolidays("01-01, 2026-12-25\n01-02、12-31, ,")
        )
        assertTrue(CalendarEditorModel.isValidHoliday("01-01"))
        assertTrue(CalendarEditorModel.isValidHoliday("2026-12-25"))
        assertFalse(CalendarEditorModel.isValidHoliday("2026-13-01"))
        assertFalse(CalendarEditorModel.isValidHoliday("2026-02-30"))
        assertFalse(CalendarEditorModel.isValidHoliday("1-1"))
        assertFalse(CalendarEditorModel.isValidHoliday("abc"))
        assertEquals("2026-13-01", CalendarEditorModel.holidayError("01-01 2026-13-01 bad"))
        assertNull(CalendarEditorModel.holidayError("01-01 2026-12-25"))
        assertEquals("01-01 2026-12-25", CalendarEditorModel.normalizeHolidays("01-01, 01-01  2026-12-25"))

        val model = calendar(holidays = "01-01, 01-01 2026-12-25")
        assertEquals(listOf("01-01", "01-01", "2026-12-25"), model.holidayTokens())
        assertEquals(setOf("01-01", "2026-12-25"), model.holidayPreviewSet())
        assertEquals("01-01 2026-12-25", model.normalizedHolidays())
        assertNull(model.holidayError())
        assertTrue(model.setHolidays("2026-13-01"))
        assertEquals("2026-13-01", model.holidayError())
        assertTrue(model.setHolidays(""))
        assertNull(model.holidayError())
        assertEquals("", model.normalizedHolidays())
    }

    @Test
    fun calendarLanguageRowUsesTheExistingKeyAndFollowAppChoice() {
        assertEquals(Languages.CALENDAR_KEY, "widgets.calendar.lang")
        val model = calendar(language = "", preview = 0)
        assertEquals(Languages.tags.size + 1, model.choiceCount(CalendarRow.CAL_LANGUAGE))
        assertEquals(0, model.languageIndex())
        assertTrue(model.choose(CalendarRow.CAL_LANGUAGE, 1))
        assertEquals(Languages.tags[0], model.languageTag)
        assertEquals(1, model.languageIndex())
        assertEquals("zh", model.previewLocale(Locale.US).language)
        assertTrue(model.choose(CalendarRow.CAL_LANGUAGE, 0))
        assertEquals("", model.languageTag)
        assertEquals(0, model.languageIndex())
        assertEquals(Locale.US, model.previewLocale(Locale.US))
        assertFalse(model.choose(CalendarRow.CAL_LANGUAGE, 0))
        // An unknown stored tag falls back to "follow app language" for the choice index.
        assertEquals(0, calendar(language = "not-a-tag").languageIndex())
    }

    @Test
    fun calendarDraftTouchesNoPrefsUntilSaveAndThenWritesTheOriginalKeys() {
        val prefs = TestMemoryPrefs()
        prefs.edit()
            .putBoolean("widgets.calendar.month", false)
            .putBoolean("widgets.calendar.year", false)
            .putBoolean("widgets.calendar.list", false)
            .putInt("widgets.calendar.size", 100)
            .putInt("widgets.calendar.edge", 0)
            .putInt("widgets.calendar.align", 1)
            .putInt("widgets.calendar.x", 0)
            .putInt("widgets.calendar.y", 0)
            .putInt("widgets.calendar.wideMode", 0)
            .putBoolean("widgets.monday", false)
            .putBoolean("widgets.agenda", false)
            .putString("widgets.holidays", "01-01")
            .putString(Languages.CALENDAR_KEY, "")
            .apply()

        val model = CalendarEditorModel(
            CalendarStyle.read(prefs),
            prefs.getBoolean("widgets.monday", false),
            prefs.getBoolean("widgets.agenda", false),
            prefs.getString("widgets.holidays", "").orEmpty(),
            prefs.getString(Languages.CALENDAR_KEY, "").orEmpty()
        )

        // Make the draft differ on every field the old dialog edited.
        model.select(CalendarRow.YEAR); model.toggle(CalendarRow.YEAR)
        model.select(CalendarRow.MONTH); model.toggle(CalendarRow.MONTH)
        model.select(CalendarRow.EDGE); model.adjust(1)
        model.select(CalendarRow.ALIGN); model.adjust(1)
        model.select(CalendarRow.SIZE); model.setNumeric(CalendarRow.SIZE, 140)
        model.select(CalendarRow.OFFSET_X); model.setNumeric(CalendarRow.OFFSET_X, -20)
        model.select(CalendarRow.OFFSET_Y); model.setNumeric(CalendarRow.OFFSET_Y, 15)
        model.select(CalendarRow.AGENDA); model.toggle(CalendarRow.AGENDA)
        model.select(CalendarRow.WIDE_MODE); model.choose(CalendarRow.WIDE_MODE, 1)
        model.select(CalendarRow.WEEK_START); model.adjust(1)
        model.setHolidays("01-01, 01-01 2026-12-25")
        model.select(CalendarRow.CAL_LANGUAGE); model.choose(CalendarRow.CAL_LANGUAGE, 1)

        // Draft only: a Cancel/Back/hang-up at this point must leave every pref untouched.
        assertFalse(prefs.getBoolean("widgets.calendar.month", false))
        assertFalse(prefs.getBoolean("widgets.calendar.year", false))
        assertFalse(prefs.getBoolean("widgets.calendar.list", false))
        assertEquals(100, prefs.getInt("widgets.calendar.size", 0))
        assertEquals(0, prefs.getInt("widgets.calendar.edge", 0))
        assertEquals(1, prefs.getInt("widgets.calendar.align", 1))
        assertEquals(0, prefs.getInt("widgets.calendar.x", 0))
        assertEquals(0, prefs.getInt("widgets.calendar.y", 0))
        assertEquals(0, prefs.getInt("widgets.calendar.wideMode", 0))
        assertFalse(prefs.getBoolean("widgets.monday", false))
        assertFalse(prefs.getBoolean("widgets.agenda", false))
        assertEquals("01-01", prefs.getString("widgets.holidays", null))
        assertEquals("", prefs.getString(Languages.CALENDAR_KEY, null))

        // The exact Save payload built in CalendarSettings.saveAndClose.
        val editor = prefs.edit()
        model.design.save(editor)
            .putBoolean("widgets.monday", model.monday)
            .putBoolean("widgets.agenda", model.sync)
            .putString("widgets.holidays", model.normalizedHolidays())
            .putString(Languages.CALENDAR_KEY, model.languageTag)
            .apply()

        assertTrue(prefs.getBoolean("widgets.calendar.month", false))
        assertTrue(prefs.getBoolean("widgets.calendar.year", false))
        assertTrue(prefs.getBoolean("widgets.calendar.list", false))
        assertEquals(140, prefs.getInt("widgets.calendar.size", 0))
        assertEquals(1, prefs.getInt("widgets.calendar.edge", 0))
        assertEquals(2, prefs.getInt("widgets.calendar.align", 0))
        assertEquals(-20, prefs.getInt("widgets.calendar.x", 0))
        assertEquals(15, prefs.getInt("widgets.calendar.y", 0))
        assertEquals(CalendarStyle.WIDE_AGENDA_ONLY, prefs.getInt("widgets.calendar.wideMode", 0))
        assertTrue(prefs.getBoolean("widgets.monday", false))
        assertTrue(prefs.getBoolean("widgets.agenda", false))
        assertEquals("01-01 2026-12-25", prefs.getString("widgets.holidays", null))
        assertEquals(Languages.tags[0], prefs.getString(Languages.CALENDAR_KEY, null))

        // The persisted style reads back identically through the untouched CalendarStyle codec.
        val roundTrip = CalendarStyle.read(prefs)
        assertEquals(model.design, roundTrip)
    }

    // ---------------------------------------------------------------- Alarm model

    private fun alarm(
        size: WidgetSize = WidgetSize.X4X2,
        layouts: Map<WidgetSize, WidgetLayoutMode> = emptyMap(),
        weekday: Boolean = true,
        countdown: Boolean = true,
        accent: Boolean = true
    ) = AlarmEditorModel(size, layouts, weekday, countdown, accent)

    @Test
    fun alarmRowsWrapAndExposeAllSwitchesSizePresetsAndLayouts() {
        val model = alarm()
        assertEquals(
            listOf(
                AlarmRow.SIZE, AlarmRow.LAYOUT, AlarmRow.WEEKDAY, AlarmRow.COUNTDOWN,
                AlarmRow.ACCENT, AlarmRow.RESET, AlarmRow.SAVE, AlarmRow.CANCEL
            ),
            model.rows()
        )
        assertEquals(AlarmRow.SIZE, model.currentRow())
        model.move(-1)
        assertEquals(AlarmRow.CANCEL, model.currentRow())
        model.move(1)
        assertEquals(AlarmRow.SIZE, model.currentRow())
        val visited = mutableSetOf<AlarmRow>()
        repeat(model.rows().size) {
            visited += model.currentRow()
            model.move(1)
        }
        assertEquals(model.rows().toSet(), visited)
        assertEquals(AlarmRow.SIZE, model.currentRow())
        assertTrue(model.select(AlarmRow.ACCENT))
        assertEquals(AlarmAction.TOGGLE, model.actionForCurrent())
    }

    @Test
    fun alarmLayoutsAreRememberedPerSizeExactlyLikeTheLegacyDialog() {
        val model = alarm(
            size = WidgetSize.X4X2,
            layouts = mapOf(WidgetSize.X2X2 to WidgetLayoutMode.MINIMAL)
        )
        assertEquals(WidgetLayoutMode.GRID, model.currentLayout()) // X4X2 not in the map -> default
        assertEquals(WidgetLayoutMode.MINIMAL, model.layouts[WidgetSize.X2X2])
        assertEquals(WidgetLayoutMode.GRID, model.layouts[WidgetSize.X4X4])

        // Editing 4×2's layout must not touch another size's preset.
        assertTrue(model.select(AlarmRow.LAYOUT))
        assertTrue(model.adjust(1))
        assertEquals(WidgetLayoutMode.STACK, model.currentLayout())
        assertEquals(WidgetLayoutMode.STACK, model.layouts[WidgetSize.X4X2])
        assertEquals(WidgetLayoutMode.MINIMAL, model.layouts[WidgetSize.X2X2])
        assertEquals(WidgetLayoutMode.GRID, model.layouts[WidgetSize.X4X4])

        // Switching the selected size switches which preset is previewed/edited.
        assertTrue(model.select(AlarmRow.SIZE))
        assertTrue(model.adjust(1))
        assertEquals(WidgetSize.X4X4, model.activeSize)
        assertEquals(WidgetLayoutMode.GRID, model.currentLayout())
        assertTrue(model.select(AlarmRow.LAYOUT))
        assertTrue(model.choose(AlarmRow.LAYOUT, 2))
        assertEquals(WidgetLayoutMode.MINIMAL, model.layouts[WidgetSize.X4X4])

        assertTrue(model.select(AlarmRow.SIZE))
        assertTrue(model.choose(AlarmRow.SIZE, 0))
        assertEquals(WidgetSize.X2X2, model.activeSize)
        assertEquals(WidgetLayoutMode.MINIMAL, model.currentLayout())

        // Size choice index/order matches WidgetSize.values(): 2×2, 4×2, 4×4.
        assertEquals(0, model.choiceIndex(AlarmRow.SIZE))
        assertTrue(model.choose(AlarmRow.SIZE, 1))
        assertEquals(WidgetSize.X4X2, model.activeSize)
        assertEquals(WidgetLayoutMode.STACK, model.currentLayout())
        assertTrue(model.choose(AlarmRow.SIZE, 2))
        assertEquals(WidgetSize.X4X4, model.activeSize)
        assertEquals(WidgetLayoutMode.MINIMAL, model.currentLayout())
    }

    @Test
    fun alarmSizeAndLayoutChoicesCycleWrapAndKeepTheirIndex() {
        val model = alarm(size = WidgetSize.X4X2)
        assertEquals(3, model.choiceCount(AlarmRow.SIZE))
        assertEquals(1, model.choiceIndex(AlarmRow.SIZE))
        assertEquals(3, model.choiceCount(AlarmRow.LAYOUT))
        assertEquals(0, model.choiceIndex(AlarmRow.LAYOUT))

        // Left/Right on size cycles 4×2 -> 4×4 -> 2×2 -> 4×2 ...
        assertTrue(model.select(AlarmRow.SIZE))
        model.adjust(1)
        assertEquals(WidgetSize.X4X4, model.activeSize)
        model.adjust(1)
        assertEquals(WidgetSize.X2X2, model.activeSize)
        model.adjust(1)
        assertEquals(WidgetSize.X4X2, model.activeSize)
        model.adjust(-1)
        assertEquals(WidgetSize.X2X2, model.activeSize)

        // Left/Right on layout cycles Grid -> Stack -> Minimal -> Grid ...
        assertTrue(model.select(AlarmRow.LAYOUT))
        model.adjust(1)
        assertEquals(WidgetLayoutMode.STACK, model.currentLayout())
        model.adjust(1)
        assertEquals(WidgetLayoutMode.MINIMAL, model.currentLayout())
        model.adjust(1)
        assertEquals(WidgetLayoutMode.GRID, model.currentLayout())
        model.adjust(-1)
        assertEquals(WidgetLayoutMode.MINIMAL, model.currentLayout())
    }

    @Test
    fun alarmSwitchesAreGlobalDraftOnlyAndRepeatDoesNotFlipThem() {
        val model = alarm(weekday = true, countdown = true, accent = true)
        // Holding Left/Right on a switch must not rapid-toggle it: only the fresh press flips.
        assertTrue(model.select(AlarmRow.WEEKDAY))
        assertFalse(model.adjust(1, repeatCount = 3))
        assertTrue(model.weekday)
        assertTrue(model.adjust(1, repeatCount = 0))
        assertFalse(model.weekday)
        assertTrue(model.adjust(-1, repeatCount = 0))
        assertTrue(model.weekday)

        assertTrue(model.select(AlarmRow.COUNTDOWN))
        assertTrue(model.toggle(AlarmRow.COUNTDOWN))
        assertFalse(model.countdown)
        assertTrue(model.select(AlarmRow.ACCENT))
        assertTrue(model.toggle(AlarmRow.ACCENT))
        assertFalse(model.accent)

        // Changing the size/layout never changes the three global switches.
        assertTrue(model.weekday)
        assertFalse(model.countdown)
        assertFalse(model.accent)
        assertFalse(model.toggle(AlarmRow.SIZE))
        assertFalse(model.toggle(AlarmRow.LAYOUT))
        assertFalse(model.toggle(AlarmRow.RESET))
        assertFalse(model.toggle(AlarmRow.SAVE))
        assertFalse(model.toggle(AlarmRow.CANCEL))
        assertTrue(model.select(AlarmRow.RESET))
        assertFalse(model.adjust(1))
        assertTrue(model.select(AlarmRow.SAVE))
        assertFalse(model.adjust(1))
        assertTrue(model.select(AlarmRow.CANCEL))
        assertFalse(model.adjust(1))
    }

    @Test
    fun alarmDraftWritesOnlyOriginalPrefsKeysOnSaveAndResetClearsThem() {
        val prefs = TestMemoryPrefs()
        prefs.edit()
            .putBoolean(AlarmStyle.WEEKDAY, true)
            .putBoolean(AlarmStyle.COUNTDOWN, true)
            .putBoolean(AlarmStyle.ACCENT, true)
            .putString(AlarmLayout.key(WidgetSize.X2X2), "minimal")
            .putString(AlarmLayout.LEGACY, "stack")
            .apply()
        assertEquals("widgets.alarm.layout", AlarmLayout.LEGACY)
        assertEquals("widgets.alarm.layout.2x2", AlarmLayout.key(WidgetSize.X2X2))

        val layouts = WidgetSize.values().associateWith { AlarmLayout.mode(prefs, it) }
        val model = AlarmEditorModel(
            WidgetSize.X4X2,
            layouts,
            AlarmStyle.weekday(prefs),
            AlarmStyle.countdown(prefs),
            AlarmStyle.accent(prefs)
        )
        // Legacy single-layout fallback is still read for a size without its own key.
        assertEquals(WidgetLayoutMode.STACK, model.currentLayout())

        model.select(AlarmRow.LAYOUT); model.choose(AlarmRow.LAYOUT, 2) // 4×2 -> Minimal
        model.select(AlarmRow.SIZE); model.choose(AlarmRow.SIZE, 2)  // 4×4
        model.select(AlarmRow.LAYOUT); model.choose(AlarmRow.LAYOUT, 1) // 4×4 -> Stack
        model.select(AlarmRow.WEEKDAY); model.toggle(AlarmRow.WEEKDAY)
        model.select(AlarmRow.COUNTDOWN); model.toggle(AlarmRow.COUNTDOWN)
        model.select(AlarmRow.ACCENT); model.toggle(AlarmRow.ACCENT)

        // Draft only until Save.
        assertTrue(prefs.getBoolean(AlarmStyle.WEEKDAY, true))
        assertTrue(prefs.getBoolean(AlarmStyle.COUNTDOWN, true))
        assertTrue(prefs.getBoolean(AlarmStyle.ACCENT, true))
        assertNull(prefs.getString(AlarmLayout.key(WidgetSize.X4X4), null))
        assertEquals("stack", prefs.getString(AlarmLayout.LEGACY, null))

        // The exact Save payload built in AlarmSettings.saveAndClose.
        val editor = prefs.edit()
            .putBoolean(AlarmStyle.WEEKDAY, model.weekday)
            .putBoolean(AlarmStyle.COUNTDOWN, model.countdown)
            .putBoolean(AlarmStyle.ACCENT, model.accent)
        AlarmLayout.remember(editor, model.layouts)
        editor.apply()

        assertFalse(prefs.getBoolean(AlarmStyle.WEEKDAY, true))
        assertFalse(prefs.getBoolean(AlarmStyle.COUNTDOWN, true))
        assertFalse(prefs.getBoolean(AlarmStyle.ACCENT, true))
        assertEquals("minimal", prefs.getString("widgets.alarm.layout.2x2", null))
        assertEquals("minimal", prefs.getString("widgets.alarm.layout.4x2", null))
        assertEquals("stack", prefs.getString("widgets.alarm.layout.4x4", null))
        assertFalse("legacy fallback key is removed by the save", prefs.contains(AlarmLayout.LEGACY))
        for (size in WidgetSize.values()) assertTrue(prefs.contains(AlarmLayout.key(size)))

        // AlarmStyle.reset clears the three switches and every per-size layout (old reset).
        AlarmStyle.reset(prefs.edit()).apply()
        assertFalse(prefs.contains(AlarmStyle.WEEKDAY))
        assertFalse(prefs.contains(AlarmStyle.COUNTDOWN))
        assertFalse(prefs.contains(AlarmStyle.ACCENT))
        for (size in WidgetSize.values()) assertFalse(prefs.contains(AlarmLayout.key(size)))
        assertFalse(prefs.contains(AlarmLayout.LEGACY))
        assertEquals(WidgetLayoutMode.GRID, AlarmLayout.mode(prefs, WidgetSize.X4X4))
    }

    // ---------------------------------------------------------------- shared keypad math

    @Test
    fun repeatMultiplierAndWrapMatchTheClockEditorFamily() {
        assertEquals(
            listOf(1, 1, 2, 2, 5, 5, 10),
            listOf(0, 2, 3, 7, 8, 15, 16).map { KeypadWidgetEditorMath.repeatMultiplier(it) }
        )
        assertEquals(2, KeypadWidgetEditorMath.wrap(-1, 3))
        assertEquals(0, KeypadWidgetEditorMath.wrap(3, 3))
        assertEquals(1, KeypadWidgetEditorMath.wrap(4, 3))
        assertEquals(0, KeypadWidgetEditorMath.wrap(0, 0))
    }
}
