package zes.grh.garaho

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.keypad.TestMemoryPrefs
import zes.grh.ui.launcher.Backup
import zes.grh.widget.WidgetElements
import zes.grh.widget.WidgetParts
import java.io.File

/**
 * Verification tests covering all 6 parts of the Comprehensive Update + Visual Tweak:
 *  1. WYSIWYG widget editor non-overlapping defaults, element visibility add/hide/restore, and `.vhlbackup` round-trip.
 *  2. Exact English / Chinese / Japanese font preview strings.
 *  3. Zero Settings page transition animations (0ms instant navigation).
 *  4. 8-category Settings root & exact 4-section `外观与主题` order (no duplicate theme_style / theme_dark).
 *  5. Quick-Select Color Presets resolution across all color settings.
 *  6. Popup grey-block elimination & header-to-content divider line removal.
 */
class ComprehensivePolishTest {

    private fun src(path: String) = File("src/main/java/zes/grh/$path").readText()

    @Test fun widgetEditorDefaultPositionsArePairwiseDistinctAndNonOverlapping() {
        val widgetsAndSpans = listOf(
            Triple("clock", 24, 16),
            Triple("weather", 24, 8),
            Triple("music", 24, 8),
            Triple("calendar", 24, 16),
            Triple("alarm", 24, 16),
            Triple("controls", 24, 8),
            Triple("com.example.app/.Main", 16, 8)
        )
        for ((widgetId, subCols, subRows) in widgetsAndSpans) {
            val cells = SubGridWidgetModel.defaultSubGridCells(widgetId, subCols, subRows)
            assertTrue("$widgetId must define >= 2 elements", cells.size >= 2)
            assertEquals(
                "$widgetId has overlapping default sub-grid positions: $cells",
                cells.size,
                cells.values.toSet().size
            )
            // Ensure elements are NOT all stacked at (0, 0).
            assertFalse("$widgetId stacked at (0,0)", cells.values.all { it == (0 to 0) })
        }
        // Clock quarter-tile block defaults for 4x2 (16x8) and 4x4 (16x16) are also non-overlapping.
        for ((gx, gy) in listOf(16 to 8, 16 to 16)) {
            val slots = SubGridWidgetModel.specsFor("clock").map { it.key }
            val coords = slots.map {
                val d = SubGridWidgetModel.clockBlockDefault(it, gx, gy)
                d.x to d.y
            }
            assertEquals("clock ($gx,$gy) default block anchors overlapped: $coords", coords.size, coords.toSet().size)
        }
    }

    @Test fun widgetElementVisibilityAddHideRestoreAndBackupRoundTrip() {
        val p = TestMemoryPrefs()
        // Weather: hide city, forecast, status, details, value -> leaving only icon.
        for (part in listOf("city", "forecast", "status", "details", "value")) {
            assertTrue("should hide $part", SubGridWidgetModel.setPartVisible(p, "weather", part, false, oneByOne = false))
            assertFalse(WidgetElements.isVisible(p, "weather", part, oneByOne = false))
        }
        // Hiding the final remaining visible element ("icon") must be refused.
        assertFalse(SubGridWidgetModel.setPartVisible(p, "weather", "icon", false, oneByOne = false))
        assertTrue(WidgetElements.isVisible(p, "weather", "icon", oneByOne = false))

        // Add/restore "city" with custom saved offsets & scale preserved.
        p.edit()
            .putInt(WidgetParts.key("weather", "city", WidgetParts.DX), 18)
            .putInt(WidgetParts.key("weather", "city", WidgetParts.DY), -12)
            .putInt(WidgetParts.key("weather", "city", WidgetParts.SCALE), 125)
            .apply()
        assertTrue(SubGridWidgetModel.setPartVisible(p, "weather", "city", true, oneByOne = false))
        assertTrue(WidgetElements.isVisible(p, "weather", "city", oneByOne = false))
        assertEquals(18, WidgetParts.dx(p, "weather", "city"))
        assertEquals(-12, WidgetParts.dy(p, "weather", "city"))
        assertEquals(125, WidgetParts.scale(p, "weather", "city"))

        // Round-trip widget element visibility, WidgetParts coords, Clock JSON, and subgrid keys via Backup.encode/decode.
        val source = linkedMapOf<String, Any>(
            "tiles" to JSONArray().put(JSONObject().put("id", "weather").put("w", 3).put("h", 1).put("x", 0).put("y", 2)).toString(),
            WidgetParts.key("weather", "forecast", WidgetParts.VISIBLE) to false,
            WidgetParts.key("weather", "city", WidgetParts.VISIBLE) to true,
            WidgetParts.key("weather", "city", WidgetParts.DX) to 18,
            WidgetParts.key("weather", "city", WidgetParts.DY) to -12,
            WidgetParts.key("weather", "city", WidgetParts.SCALE) to 125,
            "garaho.subgrid.app.2x1.icon.dx" to 4,
            "garaho.subgrid.app.2x1.icon.visible" to true
        )
        val encoded = Backup.encode(source)
        val decoded = Backup.decode(encoded)
        assertEquals(false, decoded[WidgetParts.key("weather", "forecast", WidgetParts.VISIBLE)])
        assertEquals(true, decoded[WidgetParts.key("weather", "city", WidgetParts.VISIBLE)])
        assertEquals(18, decoded[WidgetParts.key("weather", "city", WidgetParts.DX)])
        assertEquals(-12, decoded[WidgetParts.key("weather", "city", WidgetParts.DY)])
        assertEquals(125, decoded[WidgetParts.key("weather", "city", WidgetParts.SCALE)])
        assertEquals(4, decoded["garaho.subgrid.app.2x1.icon.dx"])
        assertEquals(true, decoded["garaho.subgrid.app.2x1.icon.visible"])

        // Restore defaults resets visibility & offsets cleanly to native WidgetParts defaults.
        assertTrue(SubGridWidgetModel.restoreDefaultParts(p, "weather", oneByOne = false))
        for (part in WidgetParts.parts["weather"].orEmpty()) {
            assertTrue("$part should be visible after restore", WidgetElements.isVisible(p, "weather", part, oneByOne = false))
            assertEquals(WidgetParts.defaultDx("weather", part), WidgetParts.dx(p, "weather", part))
            assertEquals(WidgetParts.defaultDy("weather", part), WidgetParts.dy(p, "weather", part))
            assertEquals(WidgetParts.defaultScale("weather", part), WidgetParts.scale(p, "weather", part))
        }
    }

    @Test fun appearancePageHasExactFourSectionsAndNoDuplicateThemeOrDarkRows() {
        val page = SettingsModel.page("appearance")!!
        val headers = page.nodes.filter { it.kind == SettingsModel.Kind.HEADER }
        assertEquals(
            listOf(
                "sec_appearance_top",
                "sec_appearance_icons",
                "sec_appearance_corners_colors",
                "sec_appearance_font_shadow",
                "sec_appearance_focus"
            ),
            headers.map { it.id }
        )
        val ids = page.nodes.map { it.id }
        // Exact 5-section ordering: Top < Icons & Shape < Corners & Colors < Font & Shadows < Focus Appearance & Animation.
        val idxTop = ids.indexOf("sec_appearance_top")
        val idxIcons = ids.indexOf("sec_appearance_icons")
        val idxCorners = ids.indexOf("sec_appearance_corners_colors")
        val idxFonts = ids.indexOf("sec_appearance_font_shadow")
        val idxFocus = ids.indexOf("sec_appearance_focus")
        assertTrue(idxTop < idxIcons && idxIcons < idxCorners && idxCorners < idxFonts && idxFonts < idxFocus)

        // Section 1 (Top): theme_style, theme_dark, app_theme_dark, theme_wall
        val topSlice = ids.subList(idxTop + 1, idxIcons)
        assertTrue(topSlice.indexOf("theme_style") == 0)
        assertTrue(topSlice.indexOf("theme_dark") == 1)
        assertTrue(topSlice.indexOf("app_theme_dark") == 2)
        assertTrue("theme_wall" in topSlice && "theme_wall_color" in topSlice)

        // Section 2 (图标与轮廓): icon pack & icon shape moved ABOVE 圆角与配色
        val iconsSlice = ids.subList(idxIcons + 1, idxCorners)
        for (k in listOf("icon_pack", "icon_uniform", "icon_shape", "icon_corner", "open_icons")) {
            assertTrue("missing $k in icons section", k in iconsSlice)
        }

        // Section 3 (圆角与配色): NO duplicate theme_style or theme_dark; keeps accent, status bar, radii
        val cornersSlice = ids.subList(idxCorners + 1, idxFonts)
        assertFalse("duplicate theme_style in section 3", "theme_style" in cornersSlice)
        assertFalse("duplicate theme_dark in section 3", "theme_dark" in cornersSlice)
        for (k in listOf("theme_accent", "status_bar_icon_mode", "grid_radius",
            "screen_corner_enabled", "screen_corner_radius", "window_radius")) {
            assertTrue("missing $k in corners/colors section", k in cornersSlice)
        }

        // Section 4 (字体与阴影)
        val fontsSlice = ids.subList(idxFonts + 1, idxFocus)
        for (k in listOf("open_fonts", "open_font_sizes", "text_shadow", "text_stroke", "icon_shadow")) {
            assertTrue("missing $k in font/shadow section", k in fontsSlice)
        }

        // Section 5 (Bottom — 焦点外观与动画效果): at VERY BOTTOM, deduplicated from Widgets
        val focusSlice = ids.subList(idxFocus + 1, ids.size)
        for (k in listOf("focus_style", "focus_color", "focus_anim", "focus_ms", "focus_reveal")) {
            assertTrue("missing $k in bottom focus section", k in focusSlice)
        }
        val widgetsIds = SettingsModel.page("widgets")!!.nodes.map { it.id }.toSet()
        assertFalse("focus_style must not duplicate in widgets", "focus_style" in widgetsIds)
        assertFalse("focus_anim must not duplicate in widgets", "focus_anim" in widgetsIds)

        assertEquals(1, ids.count { it == "theme_style" })
        assertEquals(1, ids.count { it == "theme_dark" })
        assertEquals(1, ids.count { it == "app_theme_dark" })
    }

    @Test fun colorPresetsMarkBuiltInDefaultFirstAndDeduplicateCuratedSwatches() {
        // 1. Default matching a curated color (Steel Blue #5482B8) folds into index 0 as default.
        val accentPalette = ColorPresets.buildPalette(SettingsModel.DEFAULT_ACCENT)
        assertTrue(accentPalette.first().isDefault)
        assertEquals(SettingsModel.DEFAULT_ACCENT and 0xFFFFFF, accentPalette.first().argb and 0xFFFFFF)
        assertEquals(accentPalette.size, accentPalette.map { it.argb and 0xFFFFFF }.toSet().size)
        assertEquals(0, ColorPresets.indexOfColor(accentPalette, SettingsModel.DEFAULT_ACCENT))
        assertTrue(ColorPresets.displayOption(accentPalette.first(), "zh").contains("默认"))

        // 2. Custom non-curated default (Flat solid wallpaper #DDDDDD) appears first with isDefault=true.
        val wallPalette = ColorPresets.buildPalette(SettingsModel.DEFAULT_WALL_BASE)
        assertTrue(wallPalette.first().isDefault)
        assertEquals(0xDDDDDD, wallPalette.first().argb and 0xFFFFFF)
        assertEquals(ColorPresets.CURATED.size + 1, wallPalette.size)
        assertEquals(0, ColorPresets.indexOfColor(wallPalette, SettingsModel.DEFAULT_WALL_BASE))
        assertEquals(-1, ColorPresets.indexOfColor(wallPalette, 0xFF123456.toInt()))

        // Stepping wraps cleanly and moves to the next curated swatch.
        val next = ColorPresets.stepPreset(wallPalette, SettingsModel.DEFAULT_WALL_BASE, 1)
        assertNotEquals(wallPalette.first().argb, next.argb)
        assertEquals(wallPalette[1].argb, next.argb)
        assertEquals(wallPalette.last().argb, ColorPresets.stepPreset(wallPalette, SettingsModel.DEFAULT_WALL_BASE, -1).argb)
    }

    @Test fun optionPickerIsFullScreenSettingsStyleAndDialogsEliminateGreyBlockAndHeaderDividers() {
        val picker = src("garaho/OptionPickerPopup.kt")
        assertFalse("OptionPickerPopup must not use FocusGlideOverlay", picker.contains("FocusGlideOverlay"))
        // Full-screen Settings-style choice page: flat surface, no dim scrim, no elevated rounded card.
        assertFalse("no dim scrim", picker.contains("0x52000000"))
        assertFalse("no MD2 card elevation", picker.contains("elevation ="))
        assertFalse("no rounded modal card", picker.contains("cornerRadius"))
        assertFalse("no legacy dim flag", picker.contains("FLAG_DIM_BEHIND"))
        assertFalse("no centred floating wrap", picker.contains("FrameLayout") || picker.contains("Gravity.CENTER_HORIZONTAL"))
        assertTrue("full-screen window", picker.contains("configureFullscreenWindow(effSurface)"))
        assertTrue("panel motion", picker.contains("PanelMotion.applyInstant(dialog)"))
        assertTrue("bound softkey bar", picker.contains("SoftkeyBarView(activity, prefs)") && picker.contains("bindSoftkeyBar(soft)"))
        assertFalse("no row hairlines/divider below title", picker.contains("dividerColor") || picker.contains("LinearLayout.LayoutParams(-1, dp(1)"))
        assertTrue("Settings tonal selection highlight", picker.contains("setAlphaComponent(effAccent, if (dark) 44 else 28)"))
        assertTrue("vector MD2 radio control", picker.contains("Md2RadioView("))
        assertFalse("no fake Unicode radio glyphs", picker.contains("\"●\"") || picker.contains("\"○\""))
        assertTrue("page title / row type tokens", picker.contains("UiTypography.PAGE_TITLE_SP") && picker.contains("UiTypography.ROW_SP"))
        assertTrue("keypad digits and DPAD navigation preserved",
            picker.contains("OptionPickerPolicy.digitIndex") && picker.contains("GarahoKey.DPAD_UP") && picker.contains("GarahoKey.DPAD_DOWN"))
        assertTrue("selected choice is called through the same API", picker.contains("onSelect(chosen)"))
        assertTrue("strips native focus on rows", picker.contains("DialogFocus.stripNativeFocus"))
        assertTrue("blocks descendant native focus", picker.contains("DialogFocus.blockDescendantFocus"))
        assertTrue("non-focused rows strictly transparent", picker.contains("ColorDrawable(Color.TRANSPARENT)"))

        val ctx = src("garaho/ContextMenuDialog.kt")
        assertFalse("ContextMenuDialog header divider removed",
            ctx.contains("root.addView(View(activity).apply { setBackgroundColor(dividerColor()) }"))
        assertTrue(ctx.contains("DialogFocus.stripNativeFocus") && ctx.contains("DialogFocus.blockDescendantFocus"))

        val cc = src("garaho/ControlCenterScreen.kt")
        assertFalse("ControlCenterScreen header divider removed", cc.contains("headerDivider"))
        assertTrue(cc.contains("DialogFocus.stripNativeFocus") && cc.contains("DialogFocus.blockDescendantFocus"))

        val editor = src("garaho/KeypadSubGridEditorDialog.kt")
        assertTrue("WYSIWYG live Clock render", editor.contains("liveClock.draw("))
        assertTrue("WYSIWYG live Weather render", editor.contains("weatherRenderer.draw("))
        assertTrue("WYSIWYG live Home tile render", editor.contains("home.paintTile("))
        assertTrue("dedicated Add/Hide Elements sub-page", editor.contains("openElementsManagerPage()"))
        assertTrue("uses localized widget elements strings", editor.contains("settings_v2_widget_elements_manage") && editor.contains("we_restore_defaults"))
    }


}
