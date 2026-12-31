package zes.grh.garaho

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.anim.MaskExitPolicy
import zes.grh.core.anim.MaskExitStyle
import zes.grh.core.anim.AppTransitionMode
import zes.grh.core.anim.MotionSpec
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.NativeOpenStyle
import zes.grh.core.anim.NativeReturnStyle
import zes.grh.core.anim.NonHomeAppAnimConfig
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.ui.settings.DialogCorners

/** Fresh-install UX defaults, Simple/Custom gating, picker routing, status-bar inversion, 10 roots. */
class UxPolishPoliciesTest {
    private class MemoryPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String, d: MutableSet<String>?): MutableSet<String>? = map[k] as? MutableSet<String> ?: d
        override fun getInt(k: String, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String): Boolean = map.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            override fun putString(k: String, v: String?) = apply { pending[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = apply { pending[k] = v?.toMutableSet() }
            override fun putInt(k: String, v: Int) = apply { pending[k] = v }
            override fun putLong(k: String, v: Long) = apply { pending[k] = v }
            override fun putFloat(k: String, v: Float) = apply { pending[k] = v }
            override fun putBoolean(k: String, v: Boolean) = apply { pending[k] = v }
            override fun remove(k: String) = apply { pending[k] = null }
            override fun clear() = apply { pending.clear(); map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v }
        }
    }

    @Test fun freshInstallAnimationDefaultsMatchStrictSpec() {
        val p = MemoryPrefs()
        val focus = FocusAndLayerConfig(p)
        assertTrue("Focus Glide ON", focus.animFocusMove)
        assertTrue("Page / Scroll motion ON", focus.animVerticalScroll)
        assertTrue("Drawer Open ON", DrawerPrefs.openAnimEnabled(p))
        assertTrue(DrawerPrefs.shouldAnimateOpen(p))
        assertEquals(DrawerAnimStyle.SLIDE_UP, DrawerPrefs.openStyle(p))
        assertTrue("Drawer Close ON", DrawerPrefs.closeAnimEnabled(p))
        assertTrue(DrawerPrefs.shouldAnimateClose(p))
        assertEquals(DrawerAnimStyle.SLIDE_DOWN, DrawerPrefs.closeStyle(p))
        val spec = MotionSpec(p)
        // New built-in factories: every target defaults to Native Animation + Center Zoom.
        assertTrue("Home App Open ON (Native)", spec.openEnabled)
        assertTrue("Home App Close ON (Native)", spec.closeEnabled)
        assertEquals(AppTransitionMode.NATIVE, spec.openEngineMode)
        assertEquals(AppTransitionMode.NATIVE, spec.closeEngineMode)
        assertEquals(NativeOpenStyle.CENTER, NativeMotionPolicy.openStyle(p))
        assertEquals(NativeReturnStyle.CENTER, NativeMotionPolicy.returnStyle(p))
        assertEquals(NativeMotionPolicy.HomeThemeKind.NATIVE_CLOSE, NativeMotionPolicy.resolveHomeTheme(p))
        assertFalse("Unlock entrance animation OFF by default", spec.unlocked)
        assertTrue(NativeMotionPolicy.isOpenEnabled(p))
        assertTrue(NativeMotionPolicy.isCloseEnabled(p))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(p, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(p, PanelMotion.CLOSE))
        assertTrue("Non-Home Open ON", NonHomeAppAnimConfig.openEnabled(p))
        assertTrue("Non-Home Close ON", NonHomeAppAnimConfig.closeEnabled(p))
        assertEquals(0, NonHomeAppAnimConfig.DEFAULT_OPEN) // SLIDE_UP style default
        assertEquals(1, NonHomeAppAnimConfig.DEFAULT_CLOSE) // SLIDE_DOWN style default
        assertFalse("Mask Exit bypassed while Native Open is default", MaskExitPolicy.shouldAnimate(p))
        assertEquals(MaskExitStyle.NONE, MaskExitPolicy.style(p))
        assertEquals(MaskExitPolicy.Route.INSTANT, MaskExitPolicy.route(p, true))
        assertTrue("Music open follows ON master", MusicAnimationPolicy.shouldAnimateOpen(p))
        assertTrue("Music close follows ON master", MusicAnimationPolicy.shouldAnimateClose(p))
        assertFalse("Native default bypasses mask DetailTransitions", DetailTransitions.willAnimateOpen(p, originRect = null))
    }

    @Test fun simpleDefaultHidesExpertRowsAndCustomProRevealsAll() {
        val p = MemoryPrefs()
        assertFalse("Simple Default is the default", SettingsModel.advancedCustomizationEnabled(p))
        assertFalse(SettingsModel.isExpertRowVisible(p, "mask_exit_duration"))
        assertFalse(SettingsModel.isExpertRowVisible(p, "focus_ms"))
        assertFalse(SettingsModel.isExpertRowVisible(p, "key_double_ms"))
        assertTrue("non-expert remains visible", SettingsModel.isExpertRowVisible(p, "anim_focus"))
        assertTrue(SettingsModel.isExpertRowVisible(p, "mask_exit_style"))
        SettingsModel.setAdvancedCustomizationEnabled(p, true)
        assertTrue(SettingsModel.advancedCustomizationEnabled(p))
        for (id in SettingsModel.EXPERT_ROW_IDS) assertTrue("Custom Pro reveals $id", SettingsModel.isExpertRowVisible(p, id))
        SettingsModel.setAdvancedCustomizationEnabled(p, false)
        assertFalse(SettingsModel.isExpertRowVisible(p, "mask_exit_duration"))
    }

    @Test fun optionPickerDefaultOnRoutesOkToPickerAndOffCyclesInline() {
        val p = MemoryPrefs()
        assertTrue("default ON", SettingsModel.optionPickerPopupEnabled(p))
        assertEquals(OptionPickerPolicy.OkAction.OPEN_PICKER, OptionPickerPolicy.onOk(true, isEnumChoice = true, isToggle = false))
        assertEquals(OptionPickerPolicy.OkAction.CYCLE_NEXT, OptionPickerPolicy.onOk(false, isEnumChoice = true, isToggle = false))
        assertEquals(OptionPickerPolicy.OkAction.TOGGLE, OptionPickerPolicy.onOk(true, isEnumChoice = false, isToggle = true))
        assertEquals(OptionPickerPolicy.OkAction.ACTIVATE, OptionPickerPolicy.onOk(true, isEnumChoice = false, isToggle = false))
        assertEquals(OptionPickerPolicy.StepAction.STEP, OptionPickerPolicy.onLeftRight(true))
        assertEquals(OptionPickerPolicy.StepAction.IGNORE, OptionPickerPolicy.onLeftRight(false))
        SettingsModel.setOptionPickerPopupEnabled(p, false)
        assertFalse(SettingsModel.optionPickerPopupEnabled(p))
        assertEquals(OptionPickerPolicy.OkAction.CYCLE_NEXT, OptionPickerPolicy.onOk(false, isEnumChoice = true, isToggle = false))
        SettingsModel.setOptionPickerPopupEnabled(p, true)
        assertTrue(SettingsModel.optionPickerPopupEnabled(p))
    }

    @Test fun manualStatusBarIconInversionDefaultsAndModes() {
        val p = MemoryPrefs()
        assertEquals(0, SettingsModel.statusBarIconMode(p))
        val autoLight = true
        val autoDark = false
        assertTrue("AUTO on light surface → dark icons", StatusBarIconPolicy.darkIcons(p, autoLight))
        assertFalse("AUTO on dark surface → light icons", StatusBarIconPolicy.darkIcons(p, autoDark))
        SettingsModel.setStatusBarIconMode(p, StatusBarIconPolicy.DARK_ICONS)
        assertTrue(StatusBarIconPolicy.darkIcons(p, autoDark))
        assertTrue(StatusBarIconPolicy.darkIcons(p, autoLight))
        SettingsModel.setStatusBarIconMode(p, StatusBarIconPolicy.LIGHT_ICONS)
        assertFalse(StatusBarIconPolicy.darkIcons(p, autoLight))
        assertFalse(StatusBarIconPolicy.darkIcons(p, autoDark))
        assertEquals(2, SettingsModel.setStatusBarIconMode(p, 99))
        assertEquals(0, SettingsModel.setStatusBarIconMode(p, -4))
        assertEquals(1, SettingsModel.nextStatusBarIconMode(p, 1))
        // Unknown persisted values fall back safely to AUTO (theme-following).
        p.edit().putInt(SettingsModel.KEY_STATUS_BAR_ICON_MODE, 99).apply()
        assertEquals(StatusBarIconPolicy.AUTO, StatusBarIconPolicy.mode(p))
        assertTrue("unknown → AUTO on light surface", StatusBarIconPolicy.darkIcons(p, true))
        p.edit().putInt(SettingsModel.KEY_STATUS_BAR_ICON_MODE, -7).apply()
        assertEquals(StatusBarIconPolicy.AUTO, StatusBarIconPolicy.mode(p))
        assertFalse("unknown → AUTO on dark surface", StatusBarIconPolicy.darkIcons(p, false))
    }

    @Test fun eightTopLevelCategoriesAreOrderedAndNewRowsExist() {
        assertEquals(8, SettingsModel.ROOTS.size)
        assertEquals(8, SettingsModel.CATEGORY_COUNT)
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8"), SettingsModel.ROOT_KEYS)
        assertEquals(
            listOf("appearance", "motion", "layout", "drawer", "widgets",
                "notifications_controls", "keys", "system_backup"),
            SettingsModel.ROOTS.map { it.pageId }
        )
        assertEquals(8, SettingsModel.ROOT_PAGE.nodes.size)
        for (page in SettingsModel.ROOTS.map { it.pageId }) assertTrue("missing page $page", SettingsModel.page(page) != null)
        val ids = (SettingsModel.dataPages + SettingsModel.FAVORITES_PAGE).flatMap { p -> p.nodes.map { it.id } }.toSet()
        for (id in listOf(
            "status_bar_icon_mode", "open_font_sizes", "drawer_follow_home_corner", "drawer_tile_corner",
            "advanced_customization", "ui_backdrop_mode", "ui_backdrop_blur", "ui_backdrop_text_color",
            "ui_screen_orientation", "icon_cache_clear", "icon_cache_rebuild",
            "theme_wall_color", "icon_pack", "icon_uniform", "icon_shape", "icon_corner"
        )) assertTrue("missing new row $id", id in ids)
        assertFalse("option_picker_popup hidden from Settings UI", "option_picker_popup" in ids)
        for (leaf in SettingsModel.LEGACY_LEAF_IDS) assertTrue("legacy leaf missing $leaf", leaf in ids)
        // `*` and `#` remain shortcuts without being top-level categories.
        assertEquals("system_backup", SettingsModel.starJumpPage())
        assertEquals("favorites", SettingsModel.poundJumpPage())
        assertTrue(SettingsModel.page("icons_fonts")!!.parent == "appearance")
        // * / # two-layer sub-pages are hidden from the Settings tree.
        assertNull(SettingsModel.page("twolayer_g1"))
        assertNull(SettingsModel.page("twolayer_g2"))
    }
    @Test fun globalScreenCornerDefaultsSquareAndPolicyClampsAndBypassesLowSpec() {
        val p = MemoryPrefs()
        assertFalse("default OFF => square screen edges", DialogCorners.screenCornerEnabled(p))
        assertEquals(12, DialogCorners.screenCornerRadiusDp(p))
        assertEquals(0f, DialogCorners.screenCornerRadiusPx(p, 2f), 0f)
        assertFalse(SettingsModel.screenCornerEnabled(p))
        SettingsModel.setScreenCornerEnabled(p, true)
        assertEquals(20, SettingsModel.setScreenCornerRadius(p, 20))
        assertEquals(40f, DialogCorners.screenCornerRadiusPx(p, 2f), 0f)
        assertEquals(28, SettingsModel.setScreenCornerRadius(p, 99))
        assertEquals(28, DialogCorners.screenCornerRadiusDp(p))
        assertEquals(0, SettingsModel.setScreenCornerRadius(p, -7))
        SettingsModel.setScreenCornerRadius(p, 18)
        p.edit().putBoolean("perf.lowSpecMode", true).apply()
        assertEquals("low-spec clipping bypassed", 0f, DialogCorners.screenCornerRadiusPx(p, 2f), 0f)
        p.edit().putBoolean("perf.lowSpecMode", false).apply()
        assertEquals(36f, DialogCorners.screenCornerRadiusPx(p, 2f), 0f)
        SettingsModel.setScreenCornerEnabled(p, false)
        assertEquals(0f, DialogCorners.screenCornerRadiusPx(p, 2f), 0f)
    }

}
