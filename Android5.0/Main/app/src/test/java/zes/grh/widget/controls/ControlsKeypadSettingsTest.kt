package zes.grh.widget.controls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.garaho.FactoryDefaults
import java.io.File

/**
 * Contract + pure-logic coverage for the keypad-first Controls settings editor (W4).
 *
 * The old `Controls.settings()` was a touch `Panel` (SeekBar radius slider, SwitchCompat
 * toggles, 3 separate layout rows, permission rows and an AlertDialog reset). This suite locks
 * the full-screen `KeypadDialog` rewrite: fixed focus-row order, D-pad wrap, 0..50 radius clamping,
 * ROW/GRID/COMPACT cycling, the at-least-one-button guard + legacy toast, the preserved
 * `Reset.Group.MEDIA` confirmation, the unchanged preference keys and the dialog/softkey wiring.
 * It also checks that every string the editor references already exists in all 14 locales
 * (no locale XML was changed for this screen).
 */
class ControlsKeypadSettingsTest {

    // ------------------------------------------------------------------ source access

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

    private val controlsSource: String
        get() = locate("src/main/java/zes/grh/widget/controls/Controls.kt").readText()

    private val resRoot: File
        get() = locate("src/main/res/values/controls.xml").parentFile!!.parentFile!!

    private val locales = listOf(
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ug", "values-mn", "values-ja", "values-ko", "values-de", "values-es",
        "values-fr", "values-ru", "values-vi"
    )

    private fun block(source: String, start: String, end: String): String {
        val from = source.indexOf(start)
        assertTrue("missing contract anchor: $start", from >= 0)
        val to = source.indexOf(end, from + start.length)
        assertTrue("missing contract anchor after $start: $end", to > from)
        return source.substring(from, to)
    }

    private fun codeOnly(text: String): String {
        var t = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("(?m)//.*$"), "")
        t = t.replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
        return t
    }

    // ------------------------------------------------------------------ pure row model

    @Test
    fun focusRowOrderCoversEverySettingAndAllFiveButtons() {
        assertEquals(10, ControlsSettingsModel.ROW_COUNT)
        assertEquals(0, ControlsSettingsModel.ROW_RADIUS)
        assertEquals(1, ControlsSettingsModel.ROW_MEDIA)
        assertEquals(2, ControlsSettingsModel.ROW_BRIGHTNESS)
        assertEquals(3, ControlsSettingsModel.ROW_LAYOUT)
        assertEquals(4, ControlsSettingsModel.ROW_BUTTON_FIRST)
        assertEquals(9, ControlsSettingsModel.ROW_RESET)
        assertEquals(ControlsLayout.COUNT, ControlsSettingsModel.ROW_BUTTON_COUNT)
        assertEquals(5, ControlsSettingsModel.ROW_BUTTON_COUNT)
        for (i in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) {
            val row = ControlsSettingsModel.rowForButton(i)
            assertTrue("button $i row out of range: $row", row in ControlsSettingsModel.ROW_BUTTON_FIRST until ControlsSettingsModel.ROW_RESET)
            assertEquals(i, ControlsSettingsModel.buttonIndex(row))
        }
        assertEquals(-1, ControlsSettingsModel.buttonIndex(ControlsSettingsModel.ROW_RADIUS))
        assertEquals(-1, ControlsSettingsModel.buttonIndex(ControlsSettingsModel.ROW_MEDIA))
        assertEquals(-1, ControlsSettingsModel.buttonIndex(ControlsSettingsModel.ROW_BRIGHTNESS))
        assertEquals(-1, ControlsSettingsModel.buttonIndex(ControlsSettingsModel.ROW_LAYOUT))
        assertEquals(-1, ControlsSettingsModel.buttonIndex(ControlsSettingsModel.ROW_RESET))
        assertEquals(-1, ControlsSettingsModel.rowForButton(-1))
        assertEquals(-1, ControlsSettingsModel.rowForButton(ControlsSettingsModel.ROW_BUTTON_COUNT))
        // Every focusable row is reachable exactly once through rowForButton/buttonIndex or the
        // explicit named rows: 4 non-button rows + 5 button rows + reset.
        val buttonRows = (0 until ControlsSettingsModel.ROW_BUTTON_COUNT).map { ControlsSettingsModel.rowForButton(it) }
        assertEquals(buttonRows.size, buttonRows.distinct().size)
        assertTrue(buttonRows.none { it == ControlsSettingsModel.ROW_RESET })
    }

    @Test
    fun selectionWrapsOverZeroToLastIndexInBothDirections() {
        var row = 0
        val seen = HashSet<Int>()
        repeat(ControlsSettingsModel.ROW_COUNT) {
            assertTrue("row $row visited twice", seen.add(row))
            row = ControlsSettingsModel.moveSelection(row, 1)
        }
        assertEquals("Up from 0 must wrap to the last row", ControlsSettingsModel.ROW_COUNT - 1,
            ControlsSettingsModel.moveSelection(0, -1))
        assertEquals("Down from last must wrap to 0", 0,
            ControlsSettingsModel.moveSelection(ControlsSettingsModel.ROW_COUNT - 1, 1))
        assertEquals(0, row)
        assertEquals(ControlsSettingsModel.ROW_COUNT, seen.size)

        for (index in 0 until ControlsSettingsModel.ROW_COUNT) {
            for (delta in intArrayOf(-1, 1)) {
                val next = ControlsSettingsModel.moveSelection(index, delta)
                assertTrue(next in 0 until ControlsSettingsModel.ROW_COUNT)
                assertEquals("round-trip at $index/$delta", index,
                    ControlsSettingsModel.moveSelection(next, -delta))
            }
        }
        assertEquals(3, ControlsSettingsModel.moveSelection(3, ControlsSettingsModel.ROW_COUNT))
        assertEquals(3, ControlsSettingsModel.moveSelection(3, 0))
        assertEquals(0, ControlsSettingsModel.moveSelection(99, 0, 0))
    }

    @Test
    fun radiusStepsKeepLegacyRangeDefaultAndAcceleration() {
        assertEquals(0, ControlsSettingsModel.RADIUS_DEFAULT)
        assertEquals(FactoryDefaults.MUSIC_COVER_RADIUS_PCT, ControlsSettingsModel.RADIUS_DEFAULT)
        assertEquals(0, ControlsSettingsModel.RADIUS_MIN)
        assertEquals(50, ControlsSettingsModel.RADIUS_MAX)

        assertEquals(0, ControlsSettingsModel.radiusStep(0, -1))
        assertEquals(50, ControlsSettingsModel.radiusStep(50, 1))
        assertEquals(1, ControlsSettingsModel.radiusStep(0, 1))
        assertEquals(49, ControlsSettingsModel.radiusStep(50, -1))
        assertEquals(12, ControlsSettingsModel.radiusStep(10, 1, 2))
        assertEquals(15, ControlsSettingsModel.radiusStep(10, 1, 5))
        assertEquals(20, ControlsSettingsModel.radiusStep(10, 1, 10))
        assertEquals(0, ControlsSettingsModel.radiusStep(10, -1, 10))
        assertEquals(50, ControlsSettingsModel.radiusStep(50, 1, 20))

        for (value in -5..55) {
            for (delta in intArrayOf(-1, 1)) {
                for (repeat in 0..20) {
                    val next = ControlsSettingsModel.radiusStep(value, delta, repeat)
                    assertTrue("radiusStep($value,$delta,$repeat) = $next left 0..50", next in 0..50)
                }
            }
        }
    }

    @Test
    fun layoutCyclesAllThreeValuesBothWays() {
        assertEquals(1, ControlsSettingsModel.layoutStep(ControlsLayout.ROW, 1))
        assertEquals(2, ControlsSettingsModel.layoutStep(ControlsLayout.GRID, 1))
        assertEquals(0, ControlsSettingsModel.layoutStep(ControlsLayout.COMPACT, 1))
        assertEquals(2, ControlsSettingsModel.layoutStep(ControlsLayout.ROW, -1))
        assertEquals(0, ControlsSettingsModel.layoutStep(ControlsLayout.GRID, -1))
        assertEquals(1, ControlsSettingsModel.layoutStep(ControlsLayout.COMPACT, -1))
        // Out-of-range legacy values normalise to ROW before stepping.
        assertEquals(1, ControlsSettingsModel.layoutStep(7, 1))

        // From every layout, repeated Right presses visit exactly all three layouts.
        for (start in 0..2) {
            val seen = HashSet<Int>()
            var at = start
            repeat(3) {
                seen.add(at)
                at = ControlsSettingsModel.layoutStep(at, 1)
            }
            assertEquals(setOf(0, 1, 2), seen)
            assertEquals(start, at)
        }
    }

    @Test
    fun atLeastOneButtonGuardAndBitmaskRoundTrip() {
        val all = ControlsLayout.ALL
        assertEquals(31, all)
        for (i in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) {
            val only = 1 shl i
            assertTrue("single button $i must count as last visible", ControlsSettingsModel.isLastVisible(only, i))
            assertEquals("last visible button $i must stay checked", only,
                ControlsSettingsModel.toggleMask(only, i))
            val off = ControlsSettingsModel.toggleMask(all, i)
            assertEquals(all and (1 shl i).inv(), off)
            assertEquals(all, ControlsSettingsModel.toggleMask(off, i))
        }
        for (mask in 1..ControlsLayout.ALL) {
            for (i in 0 until ControlsSettingsModel.ROW_BUTTON_COUNT) {
                val bit = 1 shl i
                val next = ControlsSettingsModel.toggleMask(mask, i)
                val lastVisible = (mask and bit) != 0 && (mask and bit.inv()) == 0
                assertEquals("guard disagreement for mask=$mask index=$i", lastVisible,
                    ControlsSettingsModel.isLastVisible(mask, i))
                assertTrue("toggle must never produce an empty mask (mask=$mask index=$i)", next != 0)
                if (lastVisible) assertEquals(mask, next)
                else assertEquals(mask xor bit, next)
                // The CSV preference encoding stays the legacy canonical one and round-trips.
                assertEquals(next, ControlsLayout.mask(ControlsLayout.encode(next)))
            }
        }
        // Out-of-range indices are ignored, exactly like the old switch loop.
        assertEquals(all, ControlsSettingsModel.toggleMask(all, -1))
        assertEquals(all, ControlsSettingsModel.toggleMask(all, 5))
        assertFalse(ControlsSettingsModel.isLastVisible(all, -1))
        assertFalse(ControlsSettingsModel.isLastVisible(all, 5))
    }

    @Test
    fun radiusPresetsCoverRangeAndNearestSelectionWorks() {
        val presets = ControlsSettingsModel.RADIUS_PRESETS
        assertTrue(presets.size >= 2)
        assertTrue("0% preset missing", presets.contains(0))
        assertTrue("50% preset missing", presets.contains(50))
        assertEquals("presets must be sorted and unique", presets.toList().distinct().sorted(), presets.toList())
        assertEquals(0, ControlsSettingsModel.nearestRadiusPreset(0))
        assertEquals(presets.lastIndex, ControlsSettingsModel.nearestRadiusPreset(50))
        for (value in 0..50) {
            val index = ControlsSettingsModel.nearestRadiusPreset(value)
            assertTrue(index in presets.indices)
            val chosen = kotlin.math.abs(presets[index] - value)
            for (p in presets) {
                assertTrue("preset $p is closer to $value than chosen ${presets[index]}", kotlin.math.abs(p - value) >= chosen)
            }
        }
        assertEquals("0%", ControlsSettingsModel.radiusText(0))
        assertEquals("50%", ControlsSettingsModel.radiusText(50))
        assertEquals("0%", ControlsSettingsModel.radiusText(-999))
        assertEquals("50%", ControlsSettingsModel.radiusText(999))
        assertEquals("0%", ControlsSettingsModel.presetRadiusText(0))
        assertEquals("50%", ControlsSettingsModel.presetRadiusText(50))
        assertEquals("25%", ControlsSettingsModel.presetRadiusText(25))
    }

    // ------------------------------------------------------------------ keypad editor source contract

    @Test
    fun settingsRebuildsTheStateAndShowsAFullScreenKeypadDialog() {
        val settings = block(controlsSource, "fun settings()", "private inner class SettingsEditor")
        assertTrue(settings.contains("activity.isFinishing || activity.isDestroyed"))
        assertTrue(settings.contains("activity as? Home ?: return"))
        val radiusAt = settings.indexOf("radius()")
        val readAt = settings.indexOf("readControls()")
        val editorAt = settings.indexOf("SettingsEditor(home)")
        assertTrue("settings() must re-read radius() before building the editor", radiusAt in 0 until editorAt)
        assertTrue("settings() must re-read controls state before building the editor", readAt in 0 until editorAt)
        assertTrue("settings() must keep the duplicate-open guard", settings.contains("settingsEditor?.isShowing == true"))

        assertTrue(controlsSource.contains("private inner class SettingsEditor(private val home: Home)"))
        assertTrue(controlsSource.contains("KeypadDialog(activity, keyConfig, prefs)"))
        assertTrue(controlsSource.contains("configureFullscreenWindow(surface)"))
        assertTrue(controlsSource.contains("bindSoftkeyBar(softBar)"))
        assertTrue(controlsSource.contains("home.showDialogKeepingBars(dialog)"))
        assertTrue(controlsSource.contains("setCanceledOnTouchOutside(false)"))
        assertTrue(controlsSource.contains("override fun onBackPressed()"))
        assertTrue(controlsSource.contains("dialog.returnHomeAction = { cancelAndClose() }"))
        assertTrue(controlsSource.contains("syncSoftkeys("))
        assertTrue(controlsSource.contains("SoftkeyScene.SETTINGS"))
        assertTrue(controlsSource.contains("SoftkeyLabels("))
    }

    @Test
    fun dpadSoftkeysAndHangupAreWiredThroughTheKeypadController() {
        for (key in listOf(
            "GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.DPAD_LEFT", "GarahoKey.DPAD_RIGHT",
            "GarahoKey.OK", "GarahoKey.BACK", "GarahoKey.SOFT_LEFT_TOP", "GarahoKey.SOFT_RIGHT_TOP",
            "GarahoKey.SOFT_LEFT_BOTTOM", "GarahoKey.SOFT_RIGHT_BOTTOM"
        )) {
            assertTrue("missing hardware key wiring: $key", controlsSource.contains(key))
        }
        assertTrue(controlsSource.contains("HardwareKeyController.Listener"))
        assertTrue(controlsSource.contains("override fun onRepeatStep(key: GarahoKey, repeatCount: Int)"))
        assertTrue(controlsSource.contains("override fun onShortPress(key: GarahoKey)"))
        assertTrue(controlsSource.contains("dialog.keyController.barrier()"))
        assertTrue(controlsSource.contains("GarahoKey.DPAD_UP -> { moveRow(-1); true }"))
        assertTrue(controlsSource.contains("GarahoKey.DPAD_DOWN -> { moveRow(1); true }"))
        assertTrue(controlsSource.contains("GarahoKey.DPAD_LEFT -> { adjust(-1, repeatCount); true }"))
        assertTrue(controlsSource.contains("GarahoKey.DPAD_RIGHT -> { adjust(1, repeatCount); true }"))
        assertTrue(controlsSource.contains("GarahoKey.OK -> { activateMain(); true }"))
        assertTrue(controlsSource.contains("GarahoKey.BACK -> { cancelAndClose(); true }"))
        assertTrue(controlsSource.contains("GarahoKey.SOFT_RIGHT_BOTTOM -> { saveAndClose(); true }"))
        // The dialog is a KeypadDialog, whose base class already routes the global hang-up key.
        assertTrue(controlsSource.contains("import zes.grh.core.keypad.KeypadDialog"))
        assertTrue(controlsSource.contains("home.showDialogKeepingBars(dialog)"))
    }

    @Test
    fun rowsUseHighContrastDialogFocusAndAutoScroll() {
        assertTrue(controlsSource.contains("DialogFocus.palette(surface, accent, ink, dark)"))
        assertTrue(controlsSource.contains("DialogFocus.applyRow(view.root, focused, focusPalette, focusCorner, d)"))
        assertTrue(controlsSource.contains("DialogFocus.blockDescendantFocus(this)"))
        assertTrue(controlsSource.contains("DialogFocus.stripNativeFocus(this)"))
        assertTrue(controlsSource.contains("private fun scrollToSelected(smooth: Boolean)"))
        assertTrue(controlsSource.contains("scrollView.smoothScrollTo(0, destination)"))
        assertTrue(controlsSource.contains("private fun onFocusReturned()"))
        assertTrue(controlsSource.contains("dialog.onFocusGained = { onFocusReturned() }"))
    }

    @Test
    fun touchOnlyPanelIsGoneWhileOriginalDrawingAndClickLogicStay() {
        assertFalse("old touch Panel must not be used for settings", controlsSource.contains("Panel("))
        assertFalse("old SwitchCompat toggles must be gone", controlsSource.contains("SwitchCompat"))
        assertFalse("old SeekBar radius slider must be gone", controlsSource.contains("SeekBar"))
        assertFalse("old Switch tint state list must be gone", controlsSource.contains("ColorStateList"))
        assertFalse("old Panel popup field must be gone", controlsSource.contains("popup"))
        // Unrelated drawing/click behaviour is untouched.
        for (anchor in listOf(
            "private fun drawMusic(",
            "fun draw(type: String, c: Canvas, w: Float, h: Float, expanded: Boolean, ink: Int, accent: Int, font: Typeface)",
            "fun click(type: String, x: Float, y: Float, expanded: Boolean)",
            "0 -> adjustBrightness(-16)",
            "1 -> adjustBrightness(16)",
            "2 -> changeVolume(AudioManager.ADJUST_LOWER)",
            "3 -> changeVolume(AudioManager.ADJUST_RAISE)",
            "ControlsLayout.hit(x, y, active.size, controlsLayout)",
            "private fun changeVolume(direction: Int)"
        )) {
            assertTrue("original drawing/click anchor was lost: $anchor", controlsSource.contains(anchor))
        }
    }

    @Test
    fun coverRadiusLivePreviewAndDefaultsArePreserved() {
        assertTrue(controlsSource.contains("DEFAULT_COVER_RADIUS = FactoryDefaults.MUSIC_COVER_RADIUS_PCT"))
        assertTrue(controlsSource.contains("const val RADIUS_DEFAULT = FactoryDefaults.MUSIC_COVER_RADIUS_PCT"))
        assertTrue(controlsSource.contains("prefs.getInt(\"controls.coverRadius\", DEFAULT_COVER_RADIUS).coerceIn(0, 50)"))
        assertTrue(controlsSource.contains("prefs.getInt(\"controls.coverRadius\", ControlsSettingsModel.RADIUS_DEFAULT)"))
        assertTrue(controlsSource.contains("prefs.edit().putInt(\"controls.coverRadius\", next).apply()"))
        assertTrue(controlsSource.contains("private fun applyRadius(value: Int)"))
        assertTrue(controlsSource.contains("private fun openRadiusPicker()"))
        assertTrue(controlsSource.contains("R.string.ctrl_album_radius"))
        assertTrue(controlsSource.contains("RADIUS_PRESETS"))
        // The sample and the controls tile are drawn live through the real widget paths.
        assertTrue(controlsSource.contains("private inner class PreviewBoard : View(activity)"))
        assertTrue(controlsSource.contains("artwork(c, coverSide * 0.5f, h * 0.5f, coverSide * 0.94f, ink, coverSide, h)"))
        assertTrue(controlsSource.contains("draw(\"controls\", c, tw, th, false, ink, accent, font)"))
        assertTrue(controlsSource.contains("previewBoard.invalidate()"))
        assertTrue(controlsSource.contains("radius()"))
        assertTrue(controlsSource.contains("invalidate()"))
        // The live-apply order is preserved: field update -> preview -> widget invalidate.
        val applyRadius = block(controlsSource, "private fun applyRadius(value: Int)", "private fun applyLayout(layout: Int)")
        assertTrue(applyRadius.contains("prefs.edit().putInt(\"controls.coverRadius\", next).apply()"))
        assertTrue(applyRadius.contains("radius()"))
        assertTrue(applyRadius.contains("previewBoard.invalidate()"))
        assertTrue(applyRadius.contains("invalidate()"))
    }

    @Test
    fun mediaAndBrightnessRowsKeepStatusAndSystemIntents() {
        for (token in listOf(
            "R.string.ctrl_media", "R.string.ctrl_media_info",
            "R.string.ctrl_brightness", "R.string.ctrl_brightness_info",
            "R.string.ctrl_enabled", "R.string.perm_status_denied"
        )) assertTrue("missing status string $token", controlsSource.contains(token))

        for (token in listOf(
            "Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS",
            "\"android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS\"",
            "Settings.ACTION_SECURITY_SETTINGS",
            "Settings.ACTION_MANAGE_WRITE_SETTINGS",
            "Settings.ACTION_DISPLAY_SETTINGS",
            "Uri.fromParts(\"package\", activity.packageName, null)",
            "if (Build.VERSION.SDK_INT >= 22)",
            "if (Build.VERSION.SDK_INT >= 23)"
        )) assertTrue("missing legacy permission intent token: $token", controlsSource.contains(token))

        assertTrue(controlsSource.contains("private fun openMediaAccess()"))
        assertTrue(controlsSource.contains("private fun openBrightnessAccess()"))
        assertTrue(controlsSource.contains("private fun mediaAccessAllowed()"))
        assertTrue(controlsSource.contains("playback.readable"))
        assertTrue(controlsSource.contains("enabled_notification_listeners"))
        assertTrue(controlsSource.contains("ComponentName(activity, MediaAccess::class.java)"))
        assertTrue(controlsSource.contains("canAdjust()"))
        assertTrue(controlsSource.contains("navigate(Intent(action), Settings.ACTION_SECURITY_SETTINGS)"))
        assertTrue(controlsSource.contains("navigate(target, Settings.ACTION_DISPLAY_SETTINGS)"))
    }

    @Test
    fun layoutAndButtonPrefsAndAtLeastOneGuardArePreserved() {
        for (token in listOf(
            "CONTROLS_BUTTONS_KEY", "CONTROLS_LAYOUT_KEY",
            "ControlsLayout.layoutOf", "ControlsLayout.ordered", "ControlsLayout.encode",
            "ControlsLayout.ROW", "ControlsLayout.GRID", "ControlsLayout.COMPACT",
            "R.string.ctrl_level_layout_row", "R.string.ctrl_level_layout_grid",
            "R.string.ctrl_level_layout_compact", "R.string.ctrl_level_layout_hint",
            "R.string.ctrl_level_buttons_hint",
            "R.string.ctrl_level_bright_down", "R.string.ctrl_level_bright_up",
            "R.string.ctrl_level_volume_down", "R.string.ctrl_level_volume_up",
            "R.string.ctrl_level_mute"
        )) assertTrue("missing layout/button capability token: $token", controlsSource.contains(token))

        assertTrue(controlsSource.contains("prefs.edit().putInt(CONTROLS_LAYOUT_KEY, next).apply()"))
        assertTrue(controlsSource.contains("controlsLayout = next"))
        assertTrue(controlsSource.contains("prefs.edit().putString(CONTROLS_BUTTONS_KEY, ControlsLayout.encode(next)).apply()"))
        assertTrue(controlsSource.contains("buttonMask = next"))
        assertTrue(controlsSource.contains("activeButtons = ControlsLayout.ordered(next)"))
        assertTrue(controlsSource.contains("if (ControlsSettingsModel.isLastVisible(buttonMask, button)) {"))
        assertTrue(controlsSource.contains("Toast.makeText(activity, R.string.ctrl_level_keep_one, Toast.LENGTH_SHORT).show()"))
        assertTrue(controlsSource.contains("private fun toggleButton(button: Int)"))
        assertTrue(controlsSource.contains("private fun applyLayout(layout: Int)"))
        assertTrue(controlsSource.contains("private fun openLayoutPicker()"))
        val applyLayout = block(controlsSource, "private fun applyLayout(layout: Int)", "private fun toggleButton(button: Int)")
        assertTrue(applyLayout.contains("controlsLayout = next"))
        assertTrue(applyLayout.contains("invalidate()"))
        val toggle = block(controlsSource, "private fun toggleButton(button: Int)", "private fun adjust(direction: Int, repeatCount: Int)")
        assertTrue(toggle.contains("activeButtons = ControlsLayout.ordered(next)"))
        assertTrue(toggle.contains("buttonMask = next"))
        assertTrue(toggle.contains("Toast.makeText(activity, R.string.ctrl_level_keep_one, Toast.LENGTH_SHORT).show()"))
        assertTrue(toggle.contains("invalidate()"))
    }

    @Test
    fun draftSaveCancelAndResetGroupMediaConfirmationArePreserved() {
        assertTrue(controlsSource.contains("private fun snapshotDraft()"))
        assertTrue(controlsSource.contains("private fun restoreDraft()"))
        assertTrue(controlsSource.contains("private fun saveAndClose()"))
        assertTrue(controlsSource.contains("SettingsHistory.record(home, openedPrefs)"))
        assertTrue(controlsSource.contains("if (!draftDone) restoreDraft()"))
        assertTrue(controlsSource.contains("R.string.z_save"))
        assertTrue(controlsSource.contains("setOnClickListener { saveAndClose() }"))
        assertTrue(controlsSource.contains("private var draftDone = false"))

        assertTrue(controlsSource.contains("Reset.matches(Reset.Group.MEDIA, key)"))
        assertTrue(controlsSource.contains("for (key in prefs.all.keys) if (Reset.matches(Reset.Group.MEDIA, key)) editor.remove(key)"))
        assertTrue(controlsSource.contains("home.recreate()"))
        assertTrue(controlsSource.contains("private fun performReset()"))
        assertTrue(controlsSource.contains("private fun openResetConfirm()"))
        assertTrue(controlsSource.contains("R.string.reset_question"))
        assertTrue(controlsSource.contains("R.string.reset_default"))
        assertTrue(controlsSource.contains("R.string.z_cancel"))
        assertTrue(controlsSource.contains("message = activity.getString(R.string.reset_question)"))
        assertTrue(controlsSource.contains("if (index == 1) performReset()"))
        assertTrue(controlsSource.contains("draftDone = true"))
        assertTrue(controlsSource.contains("dialog.returnHomeAction = { cancelAndClose() }"))
    }

    @Test
    fun noTodoFixmeEmptyCallbacksOrRawEnumNamesRemain() {
        assertFalse("TODO left in Controls.kt", controlsSource.contains("TODO"))
        assertFalse("FIXME left in Controls.kt", controlsSource.contains("FIXME"))
        val code = codeOnly(controlsSource)
        assertFalse("empty callback in Controls.kt", Regex("\\{\\s*\\}").containsMatchIn(code))
        assertFalse("raw enum .name leak in Controls.kt", Regex("\\.name\\b").containsMatchIn(code))
        assertFalse("raw enum .name() leak in Controls.kt", Regex("\\.name\\(\\)").containsMatchIn(code))
    }

    @Test
    fun everyReferencedStringExistsInAllFourteenLocalesWithoutNewKeys() {
        val referenced = Regex("R\\.string\\.([A-Za-z0-9_]+)")
            .findAll(controlsSource)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue("expected settings strings to be referenced", referenced.contains("ctrl_album_radius"))
        assertTrue(referenced.contains("ctrl_level_keep_one"))
        assertTrue(referenced.contains("ctrl_settings"))
        assertTrue(referenced.contains("reset_question"))

        for (locale in locales) {
            val dir = File(resRoot, locale)
            assertTrue("missing locale dir $dir", dir.isDirectory)
            val defined = HashSet<String>()
            val files = dir.listFiles { f -> f.isFile && f.extension == "xml" } ?: emptyArray()
            for (file in files) {
                Regex("<string name=\"([^\"]+)\"").findAll(file.readText(Charsets.UTF_8))
                    .forEach { defined.add(it.groupValues[1]) }
            }
            for (key in referenced) {
                assertTrue("$locale is missing R.string.$key (no new locale keys were added)", key in defined)
            }
        }
    }
}
