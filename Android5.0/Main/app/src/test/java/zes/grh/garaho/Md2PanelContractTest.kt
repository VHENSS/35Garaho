package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source contracts for the restrained-MD2 small-screen redesign of the four dedicated panels
 * (Control Center, Music Control, Weather Detail) plus the factual scope boundary for
 * Notifications: the list is SystemUI/Kyocera UI, not an in-app screen.
 */
class Md2PanelContractTest {
    private fun src(relative: String) = File("src/main/java/zes/grh/$relative").readText()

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

    // ── Control Center ──────────────────────────────────────────────────────────

    @Test fun controlCenterIsASingleColumnToggleListWithFullWidthDpadSliders() {
        val s = src("garaho/ControlCenterScreen.kt")
        val code = codeOnly(s)
        assertTrue("grid layout policy", s.contains("ControlCenterGridPolicy"))
        assertTrue("single-column list builder", s.contains("gridCell(") && s.contains("ControlCenterGridPolicy.COLUMNS"))
        assertTrue("slider rows", s.contains("sliderRow(") && s.contains("Md2SlimBar(activity)"))
        assertTrue("flat pure-white rows; focus is a slim accent bar", s.contains("itemFocusBars") &&
            s.contains("root?.background = null") && s.contains("focusBar()"))
        assertFalse("no tonal block fills in the pure list", s.contains("Md2PanelStyle.focusTone") ||
            s.contains("Md2PanelStyle.neutralTone") || s.contains("Md2PanelStyle.activeTone"))
        assertTrue("no overscroll bounce", s.contains("overScrollMode = View.OVER_SCROLL_NEVER"))
        assertTrue("tabular percent/state values", s.contains("UiTypography.TABULAR_FEATURES"))
        assertTrue("22sp shared page title", s.contains("textSize = UiTypography.PAGE_TITLE_SP"))
        assertTrue("18dp optical left keyline", s.contains("setPadding(dp(18), dp(10), dp(16), dp(4))"))
        assertTrue("compact 48dp list rows", s.contains("minimumHeight = dp(48)"))
        assertTrue("monochrome vectors for all 12 legacy icons",
            s.contains("ic_cc_") && s.contains("ImageView") && s.contains("iconRes("))
        assertTrue("full-width settings links", s.contains("R.string.gui_s_059") && s.contains("R.string.gui_s_052"))
        assertTrue("native focus stripped", s.contains("DialogFocus.stripNativeFocus") && s.contains("DialogFocus.blockDescendantFocus"))
        assertFalse("no row divider lines", code.contains("dividerBefore") || code.contains("dividerColor("))
        assertFalse("no accent-filled adjust banner", code.contains("adjustBanner"))
        assertFalse("no legacy 1D row list state", code.contains("rowViews"))
        assertFalse("no rounded-card drawables in the screen", code.contains("GradientDrawable"))
        assertFalse("no raw textSize literals", Regex("""(?<![.\w])textSize\s*=\s*\d""").containsMatchIn(code))
        // All 12 Control Center keys still map to a real drawable.
        for (key in ControlCenterGridPolicy.ITEM_KEYS) {
            assertTrue("missing ic_cc_$key", File("src/main/res/drawable/ic_cc_$key.xml").isFile)
        }
    }

    @Test fun controlCenterHasNoTutorialFooterOrPageJump() {
        val s = src("garaho/ControlCenterScreen.kt")
        assertFalse("tutorial footer removed", s.contains("buildShortcutFooter"))
        assertFalse("no shortcut/hint block in the pure list", s.contains("ControlCenterShortcutPolicy.showHints"))
        assertFalse("no forced bottom page jump on last row", s.contains("selectedIndex == ControlCenterGridPolicy.ITEM_COUNT - 1 &&"))
        assertTrue("no overscroll bounce", s.contains("overScrollMode = View.OVER_SCROLL_NEVER"))
        assertTrue("scroll still targets the focused row", s.contains("scrollToSelected()"))
        // The old preference row may remain in Settings for compatibility, but CC no longer draws it.
        val settings = src("garaho/GarahoSettingsScreen.kt")
        assertTrue(settings.contains("cc_shortcut_hints"))
    }

    @Test fun controlCenterHandlesGridNavigationSlidersAndNumericDirectJump() {
        val s = src("garaho/ControlCenterScreen.kt")
        assertTrue(s.contains("ControlCenterGridPolicy.moveVertical(selectedIndex, -1)"))
        assertTrue(s.contains("ControlCenterGridPolicy.moveVertical(selectedIndex, 1)"))
        assertTrue(s.contains("ControlCenterGridPolicy.rowMate(index)"))
        assertTrue(s.contains("ControlCenterGridPolicy.digitIndex(key.grid3x4Index)"))
        assertTrue("slider direct adjust uses clamp helpers",
            s.contains("ControlCenterGridPolicy.nextBrightness(") && s.contains("ControlCenterGridPolicy.nextVolume("))
        assertTrue("percent readout uses policy rounding", s.contains("ControlCenterGridPolicy.percent("))
        assertTrue("OK enters cancellable slider fine-adjust",
            s.contains("beginAdjust(ControlCenterGridPolicy.BRIGHTNESS)") && s.contains("private fun cancelAdjust()"))
        assertTrue("long OK opens system settings", s.contains("override fun onLongPress(key: GarahoKey)"))
        assertTrue("numeric direct jump activates the matching cell",
            s.contains("val idx = ControlCenterGridPolicy.digitIndex(key.grid3x4Index)"))
        assertTrue("softkeys preserved", s.contains("SoftkeyScene.CONTROL_CENTER") &&
            s.contains("openSystemSettingsFor(ControlCenterGridPolicy.SOUND_SETTINGS)"))
    }

    // ── Music Control ───────────────────────────────────────────────────────────

    @Test fun musicControlIsStrictlyZeroScrollAndFitsOneViewport() {
        val s = src("garaho/MusicControlScreen.kt")
        val code = codeOnly(s)
        assertFalse("no ScrollView at all", code.contains("ScrollView"))
        assertFalse("no horizontal scrolling", code.contains("HorizontalScrollView"))
        assertTrue("cover derives from the height-budget policy", s.contains("MusicControlLayoutPolicy.coverDp(screenHdp)"))
        assertTrue("flexible spacer absorbs the remaining height",
            s.contains("body.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))"))
        assertTrue("cover is clipped to the user's corner radius",
            s.contains("SettingsModel.musicCoverRadius(prefs)") && s.contains("clipToOutline = true"))
        assertTrue("title uses the 22sp page scale", s.contains("textSize = UiTypography.PAGE_TITLE_SP"))
        assertTrue("header uses the shared bold face", s.contains("UiTypography.headingFace()"))
        assertTrue("cover and title use shared panel tokens", s.contains("Md2PanelStyle.neutralTone") &&
            s.contains("Md2PanelStyle.focusTone"))
        assertFalse("no raw textSize literals", Regex("""(?<![.\w])textSize\s*=\s*\d""").containsMatchIn(code))
    }

    @Test fun musicControlHasSlimTabularProgressAndOneTransportRow() {
        val s = src("garaho/MusicControlScreen.kt")
        assertTrue("hand-drawn slim progress track", s.contains("progressBar: Md2SlimBar") && s.contains("Md2SlimBar(activity)"))
        assertTrue("tabular timestamps and volume",
            s.contains("elapsedTv") && s.contains("durationTv") && s.contains("UiTypography.TABULAR_FEATURES"))
        for (icon in listOf("ic_previous", "ic_play", "ic_pause", "ic_next")) {
            assertTrue("missing transport icon $icon", s.contains("R.drawable.$icon"))
        }
        assertTrue("transport is a single horizontal row",
            s.contains("val transport = LinearLayout(activity)") && s.contains("transport.addView(prevSlot") &&
                s.contains("transport.addView(playSlot") && s.contains("transport.addView(nextSlot"))
        assertTrue("center play plate carries the strong accent focus tone",
            s.contains("playSlot") && s.contains("focusTone(surfaceColor, accentColor, strong = true)"))
        assertTrue("keypad mapping preserved", s.contains("GarahoKey.DPAD_LEFT -> { skipPrevious()") &&
            s.contains("GarahoKey.OK -> { togglePlayPause()") && s.contains("GarahoKey.DPAD_RIGHT -> { skipNext()"))
        assertTrue("seek/volume mapping preserved", s.contains("GarahoKey.DPAD_UP -> { stepVolume(1)") &&
            s.contains("override fun onLongPress(key: GarahoKey)"))
        assertTrue("softkeys preserved", s.contains("SoftkeyScene.MUSIC") &&
            s.contains("SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MUSIC)"))
        assertTrue("secondary softkey actions kept", s.contains("openPlayer()") && s.contains("openOptionsMenu()"))
    }

    // ── Weather Detail ──────────────────────────────────────────────────────────

    @Test fun weatherDetailHasCompactHeroTwoColumnMetricsAndVerticalForecast() {
        val s = src("garaho/DetailPages.kt")
        assertTrue("hero temp uses the 46sp policy token", s.contains("WeatherDetailPolicy.HERO_TEMP_SP"))
        assertTrue("hero is tabular", s.contains("WeatherDetailPolicy.HERO_TEMP_SP") &&
            s.contains("fontFeatureSettings = UiTypography.TABULAR_FEATURES"))
        assertTrue("2-column metric grid comes from the policy",
            s.contains("WeatherDetailPolicy.metrics(") && s.contains("WeatherDetailPolicy.metricRows("))
        assertTrue("daily forecast loop", s.contains("for (day in report.days)"))
        assertTrue("vertical forecast rows with separate low/high tabular columns",
            s.contains("WeatherDetailPolicy.dayLabel(") && s.contains("day.low?.let") && s.contains("day.high?.let"))
        assertTrue("daily precipitation/wind values come from the policy and may be omitted",
            s.contains("WeatherDetailPolicy.dayMetricsText(day, windUnit)") &&
                s.contains("WeatherDetailPolicy.dayMetricsDescription("))
        assertTrue("missing precipitation/wind are never fabricated with defaults",
            !s.contains("precipProbability ?: 0") && !s.contains("windSpeed ?: 0") &&
                !s.contains("precipProbability ?: 0%") && !s.contains("windSpeed ?: 0"))
        assertTrue("daily enhanced values use tabular figures",
            s.contains("text = dayExtras") && s.contains("fontFeatureSettings = UiTypography.TABULAR_FEATURES"))
        assertTrue("no horizontal scroll carousel", !s.contains("HorizontalScrollView") && !s.contains("horizontalScroll"))
        assertTrue("weather icon table covers Sky ordinals", s.contains("WEATHER_ICON_RES") && s.contains("weatherIcon("))
        assertTrue("localized labels reused",
            listOf("wx_feels", "wx_humid", "wx_precip", "wx_wind", "wx_wind_unit", "wx_detail",
                "wx_unavailable", "detail_today").all { s.contains("R.string.$it") })
        assertTrue("attribution preserved (JMA verbatim credit + Open-Meteo)",
            s.contains("Source.JMA -> R.string.garaho_wx_jma_attribution") &&
                s.contains("Source.OPEN -> R.string.wx_open") &&
                s.contains("R.string.garaho_wx_jma_verbatim"))
        assertTrue("up/down scroll only", s.contains("GarahoKey.DPAD_UP -> { scroll.smoothScrollBy") &&
            s.contains("GarahoKey.DPAD_DOWN -> { scroll.smoothScrollBy"))
        assertTrue("existing softkey contract kept", s.contains("R.string.gui_s_061") && s.contains("R.string.gui_s_066") &&
            s.contains("R.string.gui_s_004"))
        val weatherPart = s.substring(s.indexOf("fun showWeatherDetail("))
        assertFalse("weather detail introduces no raw textSize literal",
            Regex("""(?<![.\w])textSize\s*=\s*\d""").containsMatchIn(codeOnly(weatherPart)))
        assertTrue("weather detail uses the shared 2-column metric cell radius",
            s.contains("Md2PanelStyle.fill(Md2PanelStyle.neutralTone(surfaceColor), tileCorner)"))
    }

    // ── Notifications: external system panel (no in-app list exists by design) ──

    @Test fun notificationPanelIsExternalSystemUiAndNotAnInAppList() {
        val launcher = src("garaho/NotificationPanelLauncher.kt")
        // The file is a launcher only: no in-app notification list, rows, dialog or adapter.
        for (ui in listOf("ListView", "RecyclerView", "KeypadDialog", "ArrayAdapter", "setContentView",
            "LinearLayout", "NotificationListenerService")) {
            assertFalse("NotificationPanelLauncher must stay a launcher, found $ui", launcher.contains(ui))
        }
        assertTrue("both backends preserved", launcher.contains("MODE_ANDROID_NATIVE") && launcher.contains("MODE_KYOCERA_OEM"))
        assertTrue("ordered fallback preserved", launcher.contains("attemptOrder(mode(prefs), kyocera)"))
        assertTrue("Kyocera eligibility check preserved", launcher.contains("fun kyoceraAvailable(context: Context)"))
        assertTrue("panel open motion preserved", launcher.contains("PanelMotion.effective(prefs, PanelMotion.OPEN)"))
        assertTrue("caller fallback preserved", launcher.contains("fun open(context: Context, prefs: SharedPreferences, onFallback: (() -> Unit)? = null)"))

        // No ordinary notification content is read, so there is no data an in-app MD2 list could show.
        val playback = src("widget/controls/Playback.kt")
        assertTrue(playback.contains("class MediaAccess : NotificationListenerService()"))
        assertFalse("MediaAccess must not read notification text", playback.contains("getActiveNotifications"))
        assertFalse("MediaAccess must not override onNotificationPosted", playback.contains("onNotificationPosted"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("notification types stay filtered out",
            manifest.contains("android.service.notification.disabled_filter_types"))
    }
}
