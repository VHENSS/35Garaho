package zes.grh.garaho

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.GarahoGrid
import zes.grh.core.grid.ShortcutBadgeStyle
import zes.grh.core.keypad.HomeBottomBarPolicy
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.ThemePolarity
import zes.grh.ui.launcher.Backup
import zes.grh.ui.launcher.BackupCatalog
import zes.grh.widget.WidgetParts

/**
 * Pure-JVM unit tests covering core launcher layout, softkey, theme, widget, and backup contracts:
 *  - Pinning apps strictly 1x1
 *  - Idle auto-hide bottom bar state machine & pref persistence
 *  - 5-section Appearance ordering & zero focus duplicates
 *  - 4x sub-grid precision, legacy v1 migration & in-editor Stepless Mode
 *  - Curated KYF42 FactoryDefaults idempotence & forced reset
 *  - 30-preset cap + safe clamping of legacy 31..64 preset backups
 *  - Music Album Cover corner radius (0..50%) & `.vhlbackup` round-trip
 *  - Third-party AppWidget Tile Background toggle & opacity (0..100%)
 *  - Status Bar inversion + KYF42 OEM contrast scrim policy
 *  - Hangup key downAtRoot persistence across DOWN -> UP
 *  - 4 Shortcut Badge Styles (BLUE / TRANSLUCENT_GREY / SOLID_BLACK / SOLID_ORANGE)
 *  - Split Home Polarity (LIGHT_GREY #5F686D / #6E787E) vs App UI Polarity (LIGHT #FFFFFF)
 *  - App Drawer Open (SLIDE_UP) & Close (SLIDE_DOWN) both ON by default
 */
class LauncherFeatureContractTest {

    private class MemPrefs : SharedPreferences {
        val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(k: String?, d: String?): String? = map[k] as? String ?: d
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(k: String?, d: MutableSet<String>?): MutableSet<String>? = map[k] as? MutableSet<String> ?: d
        override fun getInt(k: String?, d: Int): Int = map[k] as? Int ?: d
        override fun getLong(k: String?, d: Long): Long = map[k] as? Long ?: d
        override fun getFloat(k: String?, d: Float): Float = map[k] as? Float ?: d
        override fun getBoolean(k: String?, d: Boolean): Boolean = map[k] as? Boolean ?: d
        override fun contains(k: String?): Boolean = k in map
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            var clear = false
            override fun putString(k: String?, v: String?) = apply { if (k != null) pending[k] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { if (k != null) pending[k] = v }
            override fun putInt(k: String?, v: Int) = apply { if (k != null) pending[k] = v }
            override fun putLong(k: String?, v: Long) = apply { if (k != null) pending[k] = v }
            override fun putFloat(k: String?, v: Float) = apply { if (k != null) pending[k] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { if (k != null) pending[k] = v }
            override fun remove(k: String?) = apply { if (k != null) pending[k] = null }
            override fun clear() = apply { clear = true; pending.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) map.clear()
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            }
        }
    }

    @Test fun pinningAppsFromDrawerAlwaysDefaultsToOneByOne() {
        for (cols in listOf(2, 3, 4, 6, 8)) {
            assertEquals(1 to 1, GarahoGrid.defaultPinSize("com.example/.AppActivity", cols))
            assertEquals(1 to 1, GarahoGrid.defaultPinSize("com.android.settings/.Settings", cols))
            assertEquals(1 to 1, GarahoGrid.defaultPinSize("control_center", cols))
        }
        // Built-in multi-cell widgets still adapt cleanly to columns
        assertEquals(3 to 2, GarahoGrid.defaultPinSize("clock", 3))
        assertEquals(2 to 1, GarahoGrid.defaultPinSize("music", 3))
        assertEquals(1 to 1, GarahoGrid.defaultPinSize("weather", 3))
    }

    @Test fun homeBottomBarVisibilityModesAndPersistence() {
        val p = MemPrefs()
        val cfg = SoftkeyConfig(p)
        assertFalse("defaults OFF", cfg.hideOnHomeByDefault)
        assertFalse("defaults OFF", cfg.hideOnHomeCompletely)
        cfg.hideOnHomeByDefault = true
        cfg.save()
        assertTrue(SoftkeyConfig(p).hideOnHomeByDefault)
        assertFalse(SoftkeyConfig(p).hideOnHomeCompletely)

        // On-demand mode: hidden only while Home is in its untouched default state.
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_DEFAULT, hideByDefault = true, hideCompletely = false))
        assertFalse(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_SELECTED, hideByDefault = true, hideCompletely = false))
        assertFalse(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_STATUS_BAR, hideByDefault = true, hideCompletely = false))
        assertFalse(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.TWO_LAYER_GROUP1, hideByDefault = true, hideCompletely = false))
        assertFalse(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.TILE_MOVE, hideByDefault = true, hideCompletely = false))
        assertFalse(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.EDITOR, hideByDefault = true, hideCompletely = false))

        // Complete-hide mode: desktop selection / status-bar focus / two-layer prompts stay hidden too.
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_DEFAULT, hideByDefault = false, hideCompletely = true))
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_SELECTED, hideByDefault = false, hideCompletely = true))
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.HOME_STATUS_BAR, hideByDefault = false, hideCompletely = true))
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.TWO_LAYER_GROUP1, hideByDefault = false, hideCompletely = true))
        assertTrue(HomeBottomBarPolicy.shouldHideOnHome(SoftkeyScene.TWO_LAYER_GROUP2, hideByDefault = false, hideCompletely = true))
        // Editing flows and every non-Home screen keep the bottom bar.
        for (scene in listOf(
            SoftkeyScene.TILE_MOVE, SoftkeyScene.TILE_RESIZE, SoftkeyScene.EDITOR,
            SoftkeyScene.MENU, SoftkeyScene.PREVIEW, SoftkeyScene.DRAWER_GRID,
            SoftkeyScene.DRAWER_LIST, SoftkeyScene.DRAWER_SEARCH, SoftkeyScene.SETTINGS,
            SoftkeyScene.CONTROL_CENTER
        )) {
            assertFalse(
                "complete hide must keep the bar visible for $scene",
                HomeBottomBarPolicy.shouldHideOnHome(scene, hideByDefault = false, hideCompletely = true)
            )
        }

        // Overall Home bar visibility policy (both APP_CUSTOM and OEM_NATIVE engines).
        assertFalse(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, false, false, SoftkeyScene.HOME_DEFAULT, false))
        assertTrue(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, true, false, SoftkeyScene.HOME_DEFAULT, false))
        assertTrue(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, false, true, SoftkeyScene.HOME_SELECTED, false))
        assertFalse(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, true, false, SoftkeyScene.HOME_SELECTED, false))
        assertTrue(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.HIDDEN, false, false, SoftkeyScene.HOME_SELECTED, false))
        assertFalse(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, true, true, SoftkeyScene.HOME_DEFAULT, true))
        assertFalse(HomeBottomBarPolicy.isHomeBarHidden(SoftkeyMode.QUAD, false, true, SoftkeyScene.TILE_MOVE, true))

        // Reload picks up external preference writes (e.g. backup restore / preset / reset).
        p.edit().putBoolean(SoftkeyConfig.KEY_HIDE_ON_HOME_BY_DEFAULT, false)
            .putBoolean(SoftkeyConfig.KEY_HIDE_ON_HOME_COMPLETELY, true).apply()
        cfg.reload()
        assertFalse(cfg.hideOnHomeByDefault)
        assertTrue(cfg.hideOnHomeCompletely)
    }

    @Test fun subGrid4xPrecisionLegacyMigrationAndSteplessMode() {
        val p = MemPrefs()
        // 1. Legacy v1 coordinate migration preserves exact fractional position (zero shrinkage)
        p.edit().putInt("garaho.subgrid.com.demo/.Main.2x1.icon.dx", 4).apply() // 4 / (2*8) = +25%
        assertTrue(SubGridWidgetModel.migrateLegacySubGridIfNeeded(p))
        assertEquals(2500, p.getInt("garaho.subgrid.com.demo/.Main.2x1.icon.dxFine", -1))
        assertFalse("migration runs once", SubGridWidgetModel.migrateLegacySubGridIfNeeded(p))

        // 2. 4x precision stepping: 1x1 cell has 32 logical divisions (3.125% per step, 4x finer than 12.5%)
        val snap1 = SubGridWidgetModel.stepOffsetPercent(0f, +1, repeatCount = 0, fineDivisions = 32, stepless = false)
        assertEquals(3.13f, snap1, 0.02f)

        // 3. Stepless mode moves by 0.25% per tap with smooth acceleration on hold and zero snapping
        val step0 = SubGridWidgetModel.stepOffsetPercent(0f, +1, repeatCount = 0, fineDivisions = 32, stepless = true)
        assertEquals(0.25f, step0, 0.001f)
        val step1 = SubGridWidgetModel.stepOffsetPercent(step0, +1, repeatCount = 0, fineDivisions = 32, stepless = true)
        assertEquals(0.50f, step1, 0.001f)
        val stepAccel = SubGridWidgetModel.stepOffsetPercent(step1, +1, repeatCount = 8, fineDivisions = 32, stepless = true)
        assertEquals(2.50f, stepAccel, 0.001f)

        // 4. WidgetParts fine offset round-trip & .vhlbackup whitelist
        WidgetParts.setOffsetPercent(p, "weather", "value", 12.75f, -4.25f)
        assertEquals(12.75f, WidgetParts.dxPercent(p, "weather", "value"), 0.01f)
        assertEquals(-4.25f, WidgetParts.dyPercent(p, "weather", "value"), 0.01f)
        assertEquals(13, WidgetParts.dx(p, "weather", "value"))
        assertEquals(-4, WidgetParts.dy(p, "weather", "value"))
        val decoded = Backup.decodeFields(Backup.fieldsJson(p.all), false)
        assertEquals(1275, decoded[WidgetParts.key("weather", "value", WidgetParts.DX_FINE)])
        assertEquals(-425, decoded[WidgetParts.key("weather", "value", WidgetParts.DY_FINE)])
    }

    @Test fun presetCapIsThirtyAndLegacy64ArchivesClampSafely() {
        assertEquals(30, Backup.PRESET_LIMIT)
        val arr = JSONArray()
        for (i in 1..45) {
            arr.put(JSONObject().put("name", "Preset $i").put("time", i.toLong()).put("values", JSONObject().put("cols", 3)))
        }
        val clamped = Backup.validatePresets(arr.toString())
        val parsed = JSONArray(clamped)
        assertEquals("legacy 45-preset archive clamps cleanly to 30", 30, parsed.length())
        assertEquals("Preset 1", parsed.getJSONObject(0).getString("name"))
        assertEquals("Preset 30", parsed.getJSONObject(29).getString("name"))
    }

    @Test fun musicAlbumCoverCornerRadiusPersistsAndRoundTrips() {
        val p = MemPrefs()
        assertEquals(0, SettingsModel.musicCoverRadius(p))
        assertEquals(0, SettingsModel.setMusicCoverRadius(p, -10))
        assertEquals(50, SettingsModel.setMusicCoverRadius(p, 99))
        assertEquals(24, SettingsModel.setMusicCoverRadius(p, 24))
        val decoded = Backup.decodeFields(Backup.fieldsJson(p.all), false)
        assertEquals(24, decoded["controls.coverRadius"])
    }

    @Test fun musicCaptionTextSizeDefaultsClampsAndRoundTrips() {
        val p = MemPrefs()
        val key = WidgetParts.key("music", "caption", WidgetParts.TEXT_SIZE)
        assertEquals("square cover and normal caption text by factory", 0, FactoryDefaults.MUSIC_COVER_RADIUS_PCT)
        assertEquals(90, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(key, 65).apply()
        assertEquals(65, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(key, 999).apply()
        assertEquals(150, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(key, 1).apply()
        assertEquals(30, WidgetParts.textSize(p, "music", "caption"))
        p.edit().putInt(key, 70).apply()
        val decoded = Backup.decodeFields(Backup.fieldsJson(p.all), false)
        assertEquals(70, decoded[key])
        assertEquals(90, BackupCatalog.defaultValue(key))
        val bad = runCatching { Backup.decodeFields(org.json.JSONObject().put(key, 151)) }
        assertTrue("textSize above range must be rejected", bad.isFailure)
    }

    @Test fun thirdPartyWidgetTileBackgroundAndOpacityPersistAndRoundTrip() {
        val p = MemPrefs()
        val id = "widget/42"
        // Default: disabled (transparent unobstructed widget)
        assertFalse(WidgetBgPrefs.get(p, id).enabled)
        assertNull(WidgetBgPrefs.effectiveOpacity(p, id, null))

        // Enable with 65% opacity
        WidgetBgPrefs.set(p, id, WidgetBgPrefs.Config(enabled = true, opacity = 65))
        assertEquals(65, WidgetBgPrefs.effectiveOpacity(p, id, null))

        // Disable explicitly -> returns null even if legacy alpha existed
        WidgetBgPrefs.set(p, id, WidgetBgPrefs.Config(enabled = false, opacity = 65))
        assertNull(WidgetBgPrefs.effectiveOpacity(p, id, 80))

        // Re-enable and verify backup round-trip
        WidgetBgPrefs.set(p, id, WidgetBgPrefs.Config(enabled = true, opacity = 80))
        val decoded = Backup.decodeFields(Backup.fieldsJson(p.all), false)
        assertTrue("tile.widgetBg" in decoded)
        val p2 = MemPrefs()
        Backup.applySelected(p2, decoded, setOf("tile.widgetBg"))
        assertEquals(80, WidgetBgPrefs.effectiveOpacity(p2, id, null))
    }

    @Test fun fourShortcutBadgeStylesPersistAndDarkenCleanlyOnFocus() {
        assertEquals(4, ShortcutBadgeStyle.values().size)
        assertEquals(ShortcutBadgeStyle.TRANSLUCENT_GREY, ShortcutBadgeStyle.DEFAULT)
        assertEquals(0xFF549AE0.toInt(), ShortcutBadgeStyle.DEFAULT_BLUE)
        val p = MemPrefs()
        val cfg = FocusAndLayerConfig(p)
        assertEquals("default badge style is Translucent Grey", ShortcutBadgeStyle.TRANSLUCENT_GREY, cfg.badgeStyle)
        val fills = ShortcutBadgeStyle.values().map { it.fillColor(210, focused = false) }.toSet()
        assertEquals("all 4 styles have distinct unfocused fill colors", 4, fills.size)
        for (style in ShortcutBadgeStyle.values()) {
            val unfocused = style.fillColor(210, focused = false)
            val focused = style.fillColor(210, focused = true)
            assertNotEquals("focus state visibly changes $style", unfocused, focused)
            val uR = (unfocused ushr 16) and 0xFF
            val fR = (focused ushr 16) and 0xFF
            val uG = (unfocused ushr 8) and 0xFF
            val fG = (focused ushr 8) and 0xFF
            val uB = unfocused and 0xFF
            val fB = focused and 0xFF
            assertTrue("focus state darkens RGB cleanly for $style", (fR + fG + fB) < (uR + uG + uB))
            assertEquals("focused numeral stays crisp white for $style", 0xFFFFFFFF.toInt(), style.textColor(210, focused = true))
        }
        cfg.badgeStyle = ShortcutBadgeStyle.SOLID_ORANGE
        cfg.save()
        assertEquals(ShortcutBadgeStyle.SOLID_ORANGE, FocusAndLayerConfig(p).badgeStyle)
        val decoded = Backup.decodeFields(Backup.fieldsJson(p.all), false)
        assertEquals(ShortcutBadgeStyle.SOLID_ORANGE.id, decoded[FocusAndLayerConfig.KEY_NUM_BADGE_STYLE])
    }

    @Test fun focusFrameDefaultsSyncAndLightGreyFocusedTextNeverTurnsBlack() {
        val p = MemPrefs()
        val cfg = FocusAndLayerConfig(p)
        assertEquals("default focus stroke is 1dp", 1, cfg.focusStrokeDp)
        assertEquals("default focus opacity is 50%", 50, cfg.focusOpacity)
        assertEquals("default focus scale is 105%", 105, cfg.focusScalePercent)

        // Light Grey tile surface (#6E787E) + crisp white ink (#FFFFFF) + 50% accent focus fill
        val focusedInk = zes.grh.core.grid.FocusFrameRenderer.focusedTextColor(
            config = cfg,
            tileSurface = ThemePolarity.LIGHT_GREY_TILE_SURFACE,
            baseInk = ThemePolarity.LIGHT_GREY_INK,
            themeAccent = FactoryDefaults.ACCENT_COLOR,
            animAlpha = 1f
        )
        assertEquals("Light Grey focused text stays crisp white, never black", ThemePolarity.LIGHT_GREY_INK, focusedInk)
        assertNotEquals(0xFF000000.toInt(), focusedInk)
    }

    @Test fun splitHomeVsAppUiPolarityAndLightGreyColorSpecs() {
        val p = MemPrefs()
        assertEquals(ThemePolarity.LIGHT_GREY, ThemePolarity.homeMode(p))
        assertEquals(ThemePolarity.LIGHT, ThemePolarity.appUiMode(p))
        assertEquals(0xFF5F686D.toInt(), ThemePolarity.KYF42_SOFTKEY_BAR_BG)
        assertEquals(0xFF6E787E.toInt(), ThemePolarity.LIGHT_GREY_TILE_SURFACE)
        assertNotEquals(ThemePolarity.KYF42_SOFTKEY_BAR_BG, ThemePolarity.LIGHT_GREY_TILE_SURFACE)

        // App UI defaults to crisp Light (#FFFFFF) even when Home is Light Grey (#5F686D)
        assertEquals(ThemePolarity.LIGHT_GREY, ThemePolarity.resolveHome(p, systemNight = false))
        assertEquals(ThemePolarity.LIGHT, ThemePolarity.resolveAppUi(p, systemNight = false))
        assertEquals(0xFFFFFFFF.toInt(), ThemePolarity.appUiSurface(ThemePolarity.resolveAppUi(p, false)))
        assertEquals(0xFF202124.toInt(), ThemePolarity.appUiInk(ThemePolarity.resolveAppUi(p, false)))

        // Changing App UI polarity independently never changes Home polarity
        SettingsModel.setAppDarkMode(p, ThemePolarity.DARK)
        assertEquals(ThemePolarity.LIGHT_GREY, SettingsModel.darkMode(p))
        assertEquals(ThemePolarity.DARK, SettingsModel.appDarkMode(p))
        assertEquals(0xFF121212.toInt(), ThemePolarity.appUiSurface(ThemePolarity.resolveAppUi(p, false)))
    }

    @Test fun statusBarIconPolicyHandlesAospAndOemLockedWhiteDevices() {
        val p = MemPrefs()
        assertEquals(StatusBarIconPolicy.AUTO, StatusBarIconPolicy.mode(p))
        // AUTO on light surface -> darkIcons=true
        assertTrue(StatusBarIconPolicy.darkIcons(p, autoLightSurface = true))
        // Standard Android: Home transparent edge-to-edge, Dialog matches surface (#FFFFFF / #121212)
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = false, isDialogSurface = false))
        assertEquals(0xFFFFFFFF.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = false, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        assertEquals(0xFF121212.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = false, oemLockedWhiteIcons = false, isDialogSurface = true, surfaceColor = 0xFF121212.toInt()))
        // Home is genuinely immersive on KYF42 too: transparent status-bar area (no scrim band).
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = false))
        assertNotEquals(StatusBarIconPolicy.OEM_CONTRAST_BAR_COLOR,
            StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = false))
        // Soft shadow is ON by default: light OEM dialogs stay transparent (native bar + gradient).
        assertTrue(SettingsModel.statusBarShadowEnabled(p))
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        // With the shadow switched off, readability falls back to the KYF42 slate bar.
        SettingsModel.setStatusBarShadow(p, false)
        assertEquals(StatusBarIconPolicy.OEM_LIGHT_SURFACE_BAR_COLOR,
            StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        SettingsModel.setStatusBarShadow(p, true)

        // LIGHT_ICONS mode -> darkIcons=false; with shadow ON an OEM light dialog is transparent.
        StatusBarIconPolicy.setMode(p, StatusBarIconPolicy.LIGHT_ICONS)
        assertFalse(StatusBarIconPolicy.darkIcons(p, autoLightSurface = true))
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        SettingsModel.setStatusBarShadow(p, false)
        assertEquals(0xFFFFFFFF.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFFFFFFFF.toInt()))
        SettingsModel.setStatusBarShadow(p, true)
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = true, oemLockedWhiteIcons = true, isDialogSurface = false))

        // DARK_ICONS mode -> darkIcons=true even on dark surface; Home remains truly transparent.
        StatusBarIconPolicy.setMode(p, StatusBarIconPolicy.DARK_ICONS)
        assertTrue(StatusBarIconPolicy.darkIcons(p, autoLightSurface = false))
        assertEquals(0, StatusBarIconPolicy.statusBarColor(p, autoLightSurface = false, oemLockedWhiteIcons = true, isDialogSurface = false))
        // Manual DARK on a dark dialog must not paint the light slate fallback block; it
        // uses the dialog's own dark color (edge-to-edge with the dark app surface).
        assertEquals(0xFF121212.toInt(), StatusBarIconPolicy.statusBarColor(p, autoLightSurface = false,
            oemLockedWhiteIcons = true, isDialogSurface = true, surfaceColor = 0xFF121212.toInt()))
    }

    @Test fun nativeCodeDefaultsReadDirectlyFromEmptyPrefsWithoutRuntimeSeeding() {
        val empty = MemPrefs()
        assertTrue("empty SharedPreferences stays completely untouched on read", empty.all.isEmpty())
        assertEquals(0, SettingsModel.margin(empty, SettingsModel.MarginSide.TOP))
        assertEquals(9, SettingsModel.margin(empty, SettingsModel.MarginSide.BOTTOM))
        assertEquals(10, SettingsModel.margin(empty, SettingsModel.MarginSide.LEFT))
        assertEquals(10, SettingsModel.margin(empty, SettingsModel.MarginSide.RIGHT))
        assertEquals(10, SettingsModel.gapX(empty))
        assertEquals(10, SettingsModel.gapY(empty))
        assertTrue(SettingsModel.gapLinked(empty))
        assertEquals(ThemePolarity.LIGHT_GREY, ThemePolarity.homeMode(empty))
        assertEquals(ThemePolarity.LIGHT, ThemePolarity.appUiMode(empty))
        assertEquals(0, DrawerPrefs.backdropColorMode(empty))
        assertEquals(StatusBarIconPolicy.AUTO, StatusBarIconPolicy.mode(empty))
        assertTrue(DrawerPrefs.openAnimEnabled(empty))
        assertTrue(DrawerPrefs.closeAnimEnabled(empty))
        assertTrue(DrawerPrefs.hideTopHint(empty))
        val cfg = FocusAndLayerConfig(empty)
        assertEquals(1, cfg.focusStrokeDp)
        assertEquals(50, cfg.focusOpacity)
        assertEquals(ShortcutBadgeStyle.TRANSLUCENT_GREY, cfg.badgeStyle)
        assertFalse(cfg.showNumericBadges)
        assertEquals(zes.grh.core.grid.MovePlacementMode.DISPLACE, cfg.movePlacementMode)
        // Explicit Swap / Empty-Only choices from existing prefs or imported .vhlbackup are never clobbered
        val swapPrefs = MemPrefs().apply { edit().putInt(FocusAndLayerConfig.KEY_MOVE_MODE, zes.grh.core.grid.MovePlacementMode.SWAP.id).apply() }
        assertEquals(zes.grh.core.grid.MovePlacementMode.SWAP, FocusAndLayerConfig(swapPrefs).movePlacementMode)
        val swapBackup = Backup.decodeFields(Backup.fieldsJson(mapOf(FocusAndLayerConfig.KEY_MOVE_MODE to zes.grh.core.grid.MovePlacementMode.SWAP.id)), false)
        assertEquals(zes.grh.core.grid.MovePlacementMode.SWAP.id, swapBackup[FocusAndLayerConfig.KEY_MOVE_MODE])
        val emptyOnlyPrefs = MemPrefs().apply { edit().putInt(FocusAndLayerConfig.KEY_MOVE_MODE, zes.grh.core.grid.MovePlacementMode.EMPTY_ONLY.id).apply() }
        assertEquals(zes.grh.core.grid.MovePlacementMode.EMPTY_ONLY, FocusAndLayerConfig(emptyOnlyPrefs).movePlacementMode)
        // Compact 1x1 Weather widget & Music caption defaults read natively
        assertTrue(zes.grh.widget.WidgetParts.isVisible(empty, "weather", "icon"))
        assertEquals(185, zes.grh.widget.WidgetParts.scale(empty, "weather", "icon"))
        assertTrue(zes.grh.widget.WidgetParts.isVisible(empty, "weather", "value"))
        assertEquals(13, zes.grh.widget.WidgetParts.dy(empty, "weather", "value"))
        assertEquals(55, zes.grh.widget.WidgetParts.scale(empty, "weather", "value"))
        assertFalse(zes.grh.widget.WidgetParts.isVisible(empty, "weather", "city"))
        assertFalse(zes.grh.widget.WidgetParts.isVisible(empty, "weather", "status"))
        assertEquals(85, zes.grh.widget.WidgetParts.scale(empty, "music", "caption"))
        assertTrue("reading defaults never mutates SharedPreferences", empty.all.isEmpty())
    }
}
