package zes.grh.garaho

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contracts for restrained MD2 dialog surfaces:
 *  - Key Tester: neutral MD2 page title, flat info block (no 2dp outlined card), instant motion,
 *    Follow-Home aware background, localized labels/slots instead of hardcoded English;
 *  - Clock confirm/cancel buttons (and CalendarHoliday / WidgetKeypadNumber callers): borderless
 *    MD2 text actions, accent confirm + muted cancel, no tinted 2dp-outlined pill;
 *  - Calendar Detail: no 2dp outlined day focus, no 1dp today stroke, no bordered agenda
 *    card, neutral month title, follow-home transparent root/softkey backdrop.
 */
class Md2DialogContractTest {
    private fun src(path: String): String = File("src/main/java/zes/grh/$path").readText()
    private fun res(locale: String, name: String): File = File("src/main/res/$locale/$name")

    private val keyTester: String by lazy { src("core/keypad/KeyTesterDialog.kt") }
    private val clockDialogs: String by lazy { src("widget/clock/ClockEditorDialogs.kt") }
    private val holidayDialog: String by lazy { src("widget/calendar/CalendarHolidayDialog.kt") }
    private val numberDialog: String by lazy { src("widget/WidgetKeypadNumberDialog.kt") }
    private val detailPages: String by lazy { src("garaho/DetailPages.kt") }

    private val locales = listOf(
        "values", "values-de", "values-es", "values-fr", "values-ja", "values-ko",
        "values-mn", "values-ru", "values-ug", "values-vi",
        "values-zh-rCN", "values-zh-rHK", "values-zh-rMO", "values-zh-rTW"
    )

    @Test fun keyTesterUsesNeutralFlatChromeAndLocalizedLabels() {
        val s = keyTester
        // Accent title and the 2dp outlined info card are gone.
        assertFalse("Key Tester must not use the accent heading colour", s.contains("headingColor"))
        assertFalse("Key Tester must not use the outlined focus/card drawable", s.contains("DialogFocus.focusDrawable("))
        assertFalse("Key Tester info block must be flat", s.contains("background = DialogFocus") || s.contains("setStroke"))
        // Neutral 22sp page title + flat surface + shared instant motion + Follow-Home backdrop.
        assertTrue(s.contains("UiTypography.stylePageTitle(this, surfaceContent)"))
        assertTrue(s.contains("PanelMotion.applyInstant(dialog)"))
        assertTrue(s.contains("InternalBackdropPolicy.isFollowHome(prefs)"))
        assertTrue(s.contains("translucentBackdrop = followHome"))
        // Hardcoded English diagnostics are now resource-driven.
        for (literal in listOf(
            "\"Profile: ", "\"OEM Bar: ", "\"Key: ", "\"State: ", "\"Slot: ", "\"Action: ",
            "\"Custom Key I\"", "\"Custom Key II\"", "\"Custom Key III\"", "\"SK1 (Left-Top)\"",
            "\"CSK (Center OK)\"", "\"BACK / CLEAR\""
        )) {
            assertFalse("Key Tester still hardcodes $literal", s.contains(literal))
        }
        for (key in listOf(
            "kt_meta_profile", "kt_meta_oem_bar", "kt_hint_key", "kt_hint_keycode",
            "kt_hint_scancode", "kt_hint_state", "kt_hint_held", "kt_hint_repeat",
            "kt_hint_slot", "kt_hint_action", "kt_custom_key_1", "kt_custom_key_2",
            "kt_custom_key_3", "kl_slot_lt", "kl_slot_rt", "kl_slot_lb", "kl_slot_rb",
            "kl_slot_clear", "ce_soft_ok", "settings_v2_oem_kyocera"
        )) {
            assertTrue("Key Tester missing localized resource $key", s.contains("R.string.$key"))
        }
    }

    @Test fun clockDialogButtonsAreBorderlessMd2TextActions() {
        val start = clockDialogs.indexOf("internal object ClockDialogButtons")
        assertTrue("ClockDialogButtons object missing", start >= 0)
        val buttons = clockDialogs.substring(start)
        assertTrue("confirmRow entry kept", buttons.contains("fun confirmRow("))
        assertTrue("primary text action kept", buttons.contains("fun primary("))
        assertTrue("secondary text action kept", buttons.contains("fun secondary("))
        assertTrue("confirm label uses accent text colour", buttons.contains("setTextColor(style.valueText())"))
        assertTrue("cancel label uses muted neutral text colour", buttons.contains("setTextColor(style.secondaryText())"))
        assertTrue("borderless actions keep a 44dp touch target", buttons.contains("minimumHeight = style.dp(44)"))
        assertFalse("buttons must not use a gradient/outline drawable", buttons.contains("GradientDrawable"))
        assertFalse("buttons must not stroke a 2dp capsule", buttons.contains("setStroke"))
        assertFalse("buttons must not reuse the old outlined focus drawable", buttons.contains("focusDrawable"))
        assertFalse("old borderPx token removed", clockDialogs.contains("2f * density"))
        assertFalse("old outlined focus drawable removed from clock dialogs", clockDialogs.contains("DialogFocus.focusDrawable"))
        // All three call sites still route confirmations through the shared text actions.
        assertTrue(clockDialogs.contains("ClockDialogButtons.confirmRow("))
        assertTrue(holidayDialog.contains("ClockDialogButtons.confirmRow("))
        assertTrue(numberDialog.contains("ClockDialogButtons.confirmRow("))
        assertTrue("numeric steppers keep the borderless secondary action", numberDialog.contains("ClockDialogButtons.secondary("))
    }

    @Test fun calendarDetailIsFlatAndFollowHomeAwareWithoutTouchingWeather() {
        val weatherStart = detailPages.indexOf("fun showWeatherDetail(")
        assertTrue("Weather detail must still exist after the calendar detail", weatherStart > 0)
        val calendar = detailPages.substring(0, weatherStart)
        // The selected day is a no-stroke tonal fill; today is accent-weight ink with no stroke.
        assertTrue("selected day uses a tonal fill", calendar.contains("selectedFill"))
        assertTrue("selected day derives a contrast-safe ink", calendar.contains("DialogFocus.contentOn(selectedFill, inkColor)"))
        assertTrue("today is accent text without an outline", calendar.contains("tv.setTextColor(DialogFocus.ensureContrast(accentColor, surfaceColor, 4.5))"))
        assertFalse("calendar detail must not use the 2dp outlined focus drawable", calendar.contains("focusDrawable"))
        assertFalse("calendar detail must not stroke day cells or cards", calendar.contains("setStroke"))
        // Month header is neutral ink; the agenda card/event boxes are flat.
        assertTrue(calendar.contains("setTextColor(inkColor)"))
        assertFalse("accent month title removed", calendar.contains("textSize = 15f; gravity = Gravity.CENTER; setTextColor(accentColor)"))
        assertTrue("calendar detail resolves Follow-Home", calendar.contains("InternalBackdropPolicy.isFollowHome(prefs)"))
        assertTrue("calendar root is transparent under Follow-Home", calendar.contains("setBackgroundColor(pageBackground)"))
        assertTrue("calendar softkey bar becomes translucent under Follow-Home", calendar.contains("translucentBackdrop = followBackdrop"))
        val weather = detailPages.substring(weatherStart)
        assertTrue(weather.contains("val followBackdrop = zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(prefs)"))
    }

    @Test fun keyTesterLabelsExistInAllFourteenLocalesWithMatchingPlaceholders() {
        val keys = listOf(
            "kt_meta_profile" to 1, "kt_meta_oem_bar" to 1, "kt_hint_key" to 1,
            "kt_hint_keycode" to 1, "kt_hint_scancode" to 1, "kt_hint_state" to 1,
            "kt_hint_held" to 1, "kt_hint_repeat" to 1, "kt_hint_slot" to 2,
            "kt_hint_action" to 1, "kt_custom_key_1" to 0, "kt_custom_key_2" to 0,
            "kt_custom_key_3" to 0
        )
        val placeholder = Regex("""%(?:\d+\$)?[sdf]""")
        for (locale in locales) {
            val xml = res(locale, "garaho_key_learning.xml").readText()
            for ((key, expected) in keys) {
                val match = Regex("""<string name="$key">(.*?)</string>""").find(xml)
                assertTrue("$locale/garaho_key_learning.xml missing $key", match != null)
                val value = match!!.groupValues[1]
                assertTrue("$locale/$key must not be empty", value.isNotBlank())
                assertTrue(
                    "$locale/$key placeholder count",
                    placeholder.findAll(value).count() == expected
                )
            }
        }
    }
}
