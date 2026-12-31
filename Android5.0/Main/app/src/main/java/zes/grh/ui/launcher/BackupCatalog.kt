package zes.grh.ui.launcher

import zes.grh.R
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.SettingsRepository
import zes.grh.core.theme.BackdropScrimPolicy
import zes.grh.core.theme.TextColorPolicy
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DevicePreset
import zes.grh.core.input.DeviceType
import zes.grh.garaho.FactoryDefaults
import zes.grh.garaho.PanelMotion
import zes.grh.widget.controls.ControlsLayout
import zes.grh.widget.WidgetSpacing
import zes.grh.widget.WidgetFonts
import zes.grh.widget.WidgetParts
import zes.grh.ui.settings.WidgetTune

/** Files that a ZIP backup may carry outside JSON. */
internal enum class BackupAsset { WALL, DYNAMIC_WALL, SYSTEM_WALL, LOCK_WALL, ICONS, FONT }

internal data class BackupLeaf(
    val id: String,
    val title: Int,
    val keys: List<String>,
    val assets: Set<BackupAsset> = emptySet(),
    val sensitive: Boolean = false,
    val section: String? = null
)

internal data class BackupGroup(
    val id: String,
    val title: Int,
    val leaves: List<BackupLeaf>
)

/**
 * One authoritative, fine-grained catalogue for export, selective import, archive
 * manifests and the selection tree. Weather-private values use the "wp:" prefix;
 * every other key belongs to the "desktop" SharedPreferences.
 */
internal object BackupCatalog {
    const val WP = "wp:"
    /** 1×1 weather parts that are OFF by default (see WeatherOneByOne / WidgetParts.defaultVisible). */
    private val WEATHER_OPTIONAL_VISIBLE: Set<String> = setOf(
        "widgets.part.weather.city.visible", "widgets.part.weather.status.visible",
        "widgets.part.weather.details.visible", "widgets.part.weather.forecast.visible"
    )
    private val widgetPaddingKeys: List<String> = WidgetSpacing.IDS.flatMap { id ->
        WidgetSpacing.EDGES.map { WidgetSpacing.key(id, it) } + WidgetSpacing.followKey(id)
    }
    private val widgetStudioKeys: List<String> = WidgetTargets.WIDGETS.flatMap { id ->
        listOf(WidgetTargets.key(id), WidgetTune.scaleKey(id), WidgetTune.dxKey(id), WidgetTune.dyKey(id))
    }
    private val widgetFontKeys: List<String> = WidgetFonts.allKeys()
    private val widgetPartKeys: List<String> = WidgetParts.allKeys() + listOf(
        "widgets.part.snap", "garaho.subgrid.ver", "garaho.subgrid.stepless"
    )
    private val lockscreenKeys: List<String> = listOf(
        "lockscreen.enabled", "lockscreen.clockStyle", "lockscreen.dateVisible", "lockscreen.dateAbove",
        "lockscreen.dateAlign", "lockscreen.height", "lockscreen.unlockMode",
        "lockscreen.showStatus", "lockscreen.showNav", "lockscreen.snap", "lockscreen.hintVisible",
        "lockscreen.dateFollow", "lockscreen.customWall",
        "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat",
        "lock.maskEnabled", "lock.maskOpacity", "lock.maskColor",
        "lockscreen.fontFamily", "lockscreen.fontWeight", "lockscreen.textColor"
    ) + listOf("time", "date", "hint").flatMap { part ->
        listOf("scale", "line", "align", "dx", "dy").map { "lockscreen.part.$part.$it" }
    }

    private fun leaf(id: String, title: Int, vararg keys: String, assets: Set<BackupAsset> = emptySet(), sensitive: Boolean = false) =
        BackupLeaf(id, title, keys.toList(), assets, sensitive)

    private val rawGroups: List<BackupGroup> = listOf(
        BackupGroup("layout", R.string.backup_group_layout, listOf(
            leaf("tiles", R.string.backup_layout_drawer, "tiles"),
            leaf("tilesAll", R.string.backup_layout_tiled, "tilesAll"),
            leaf("cols", R.string.z_cols, "cols"),
            leaf("rows", R.string.z_rows, "rows"),
            leaf("infinite", R.string.board_mode, "board.infinite"),
            leaf("customHome", R.string.board_custom_home, "board.customHome"),
            leaf("homeX", R.string.board_home_x, "board.homeX"),
            leaf("homeY", R.string.board_home_y, "board.homeY"),
            leaf("paged", R.string.z_scroll, "paged"),
            // 无限向右 axis toggles (ScrollAxisPolicy): default vertical/downward.
            leaf("homeScrollHorizontal", R.string.scroll_axis_home_direction, "home.scrollHorizontal"),
            leaf("drawerScrollHorizontal", R.string.scroll_axis_drawer_direction, "drawer.scrollHorizontal"),
            leaf("dots", R.string.z_dots, "dots"),
            leaf("stretch", R.string.z_stretch, "stretch"),
            leaf("autoCompact", R.string.z_auto_fill, "board.autoCompact"),
            leaf("bounce", R.string.z_bounce, "board.bounce"),
            leaf("menuHorizontal", R.string.menu_horizontal, "menu.horizontal"),
            leaf("all", R.string.z_tiled, "all"),
            leaf("hidden", R.string.z_hidden, "hidden"),
            leaf("removed", R.string.backup_removed, "removedAll"),
            leaf("drawerMode", R.string.backup_drawer_mode, "drawerMode"),
            leaf("drawerOrder", R.string.backup_drawer_order, "drawerOrder"),
            leaf("drawercols", R.string.z_drawercols, "drawercols"),
            leaf("drawerRows", R.string.z_drawer_rows, "drawerRows"),
            leaf("drawerGapX", R.string.backup_drawer_gap_x, "drawerGapX"),
            leaf("drawerGapY", R.string.backup_drawer_gap_y, "drawerGapY"),
            leaf("drawerLabels", R.string.z_drawer_labels, "drawer.showLabels"),
            leaf("readings", R.string.backup_readings, "readings"),
            leaf("locked", R.string.z_lock, "locked"),
            leaf("hideSettings", R.string.z_hide_entry, "hideSettings"),
            leaf("homeShortcuts", R.string.z_home_shortcuts, "homeShortcuts"),
            leaf("swipeDrawer", R.string.z_swipe_drawer, "gesture.swipeDrawer"),
            leaf("swipeSettings", R.string.z_swipe_settings, "gesture.swipeSettings"),
            // Home touch-gesture layer (HomeGesturePolicy) — defaults are declared in BackupCatalog.
            leaf("gestureTouch", R.string.z_gestures, "gesture.homeTouch"),
            leaf("gestureDownTarget", R.string.z_swipe_settings, "gesture.swipeDownTarget"),
            leaf("gestureLongPress", R.string.z_gestures, "gesture.longPressMenu"),
            leaf("gestureDoubleTap", R.string.z_gestures, "gesture.doubleTap"),
            leaf("gestureHideBar", R.string.z_swipe_drawer, "gesture.hideBarOnHomeTouch"),
            leaf("presets", R.string.backup_presets, "local_presets")
        )),
        BackupGroup("margins", R.string.backup_group_margins, listOf(
            leaf("top", R.string.z_top, "top"),
            leaf("bottom", R.string.z_bottom, "bottom"),
            leaf("left", R.string.z_left, "left"),
            leaf("right", R.string.z_right, "right"),
            leaf("marginTop", R.string.z_top, "marginTop"),
            leaf("marginBottom", R.string.z_bottom, "marginBottom"),
            leaf("marginLeft", R.string.z_left, "marginLeft"),
            leaf("marginRight", R.string.z_right, "marginRight"),
            leaf("gapLinked", R.string.z_gap_link, "gapLinked"),
            leaf("gapX", R.string.z_horizontal, "gapX"),
            leaf("gapY", R.string.z_vertical, "gapY"),
            leaf("appInset", R.string.z_appInset, "appInset"),
            leaf("labelGap", R.string.z_labelGap, "labelGap")
        )),
        BackupGroup("theme", R.string.backup_group_theme, listOf(
            leaf("theme", R.string.v_theme, "visual.theme"),
            leaf("accent", R.string.v_accent, "visual.accent"),
            // Legacy MD2 dark twin of the pre-split shared accent; carried only when present.
            leaf("accentDark", R.string.backup_accent_dark, "visual.accentDark"),
            leaf("uiAccent", R.string.settings_v2_theme_accent, "ui.accent"),
            leaf("uiAccentDark", R.string.backup_accent_dark, "ui.accentDark"),
            leaf("flatFace", R.string.v_face, "visual.face"),
            leaf("flatAlpha", R.string.v_opacity, "visual.alpha"),
            leaf("neo", R.string.v_neo_base, "visual.neo"),
            leaf("neoBase", R.string.v_base, "visual.neoBase"),
            leaf("shadow", R.string.neo_shadow, "visual.shadow"),
            leaf("gloss", R.string.neo_gloss, "visual.gloss"),
            leaf("offset", R.string.v_depth, "visual.offset"),
            leaf("soft", R.string.v_soft, "visual.soft"),
            leaf("angle", R.string.v_angle, "visual.angle"),
            leaf("press", R.string.v_press, "visual.press"),
            leaf("blur", R.string.v_blur, "visual.blur"),
            leaf("blurRadius", R.string.v_blur_radius, "visual.blurRadius"),
            leaf("frost", R.string.v_frost, "visual.frost"),
            leaf("saturation", R.string.v_saturation, "visual.saturation"),
            leaf("radius", R.string.v_corner, "visual.radius"),
            leaf("dynamicMode", R.string.backup_dynamic_mode, "visual.dynamicMode"),
            leaf("dynamicPalette", R.string.backup_dynamic_palette, "visual.dynamicPalette"),
            leaf("dynamicSeed", R.string.backup_dynamic_seed, "visual.dynamicSeed"),
            leaf("dynamicBase", R.string.backup_dynamic_base, "visual.dynamicBase"),
            leaf("dynamicFace", R.string.backup_dynamic_face, "visual.dynamicFace"),
            leaf("dynamicAccent", R.string.backup_dynamic_accent, "visual.dynamicAccent"),
            leaf("dynamicAlpha", R.string.backup_dynamic_alpha, "visual.dynamicAlpha"),
            leaf("dynamicRadius", R.string.backup_dynamic_radius, "visual.dynamicRadius"),
            leaf("dialogCornerMode", R.string.dialog_radius_heading, "dialog.cornerMode"),
            leaf("dialogCorner", R.string.dialog_radius_slider, "dialog.corner"),
            leaf("screenCorner", R.string.settings_v2_screen_corner_enabled, "screenCornerEnabled", "screenCornerRadius"),
            leaf("tileOpacity", R.string.z_tile_opacity, "tile.opacity"),
            leaf("darkMode", R.string.v_dark_mode, "visual.darkMode", "visual.appDarkMode", "visual.wallDim"),
            leaf("homeTextColor", R.string.settings_v2_home_text_color,
                TextColorPolicy.KEY_HOME_MODE, TextColorPolicy.KEY_HOME_VALUE),
            leaf("backdropTone", R.string.settings_v2_theme_backdrop_tone,
                BackdropScrimPolicy.KEY_TONE),
            leaf("uiBackdrop", R.string.settings_v2_ui_backdrop_mode,
                zes.grh.core.theme.InternalBackdropPolicy.KEY_MODE,
                zes.grh.core.theme.InternalBackdropPolicy.KEY_BLUR,
                zes.grh.core.theme.InternalBackdropPolicy.KEY_TEXT_COLOR),
            leaf("screenOrientation", R.string.settings_v2_screen_orientation,
                zes.grh.core.systembars.OrientationPolicyHelper.KEY_ORIENTATION)
        )),
        BackupGroup("wallpaper", R.string.backup_group_wallpaper, listOf(
            leaf("solid", R.string.backup_wall_solid, "visual.base"),
            leaf("source", R.string.backup_wall_source, "visual.wall", "visual.dynamicWall",
                "visual.wallUri", "visual.dynamicWallUri"),
            leaf("image", R.string.backup_wall_image, assets = setOf(BackupAsset.WALL)),
            leaf("dynamicImage", R.string.v_dynamic, assets = setOf(BackupAsset.DYNAMIC_WALL)),
            leaf("lockImage", R.string.lock_screen_wall_custom, assets = setOf(BackupAsset.LOCK_WALL)),
            leaf("system", R.string.backup_wall_system, assets = setOf(BackupAsset.SYSTEM_WALL))
        )),
        BackupGroup("icons", R.string.backup_group_icons, listOf(
            leaf("pack", R.string.v_pack, "visual.pack"),
            leaf("customIcons", R.string.backup_custom_icons, assets = setOf(BackupAsset.ICONS)),
            leaf("uniform", R.string.v_uniform, "visual.uniform"),
            leaf("shape", R.string.v_shape, "visual.shape"),
            leaf("corner", R.string.v_radius, "visual.corner"),
            leaf("zoom", R.string.v_zoom, "visual.zoom"),
            leaf("tint", R.string.v_tint, "visual.tint"),
            leaf("iconScale", R.string.v_size, "visual.iconScale"),
            leaf("labels", R.string.v_hide, "visual.labels"),
            leaf("labelSp", R.string.v_label, "visual.labelSp"),
            leaf("iconShadow", R.string.v_icon_shadow, "visual.iconShadow"),
            leaf("iconShadowIntensity", R.string.neo_shadow, "visual.iconShadowIntensity"),
            leaf("iconShadowOffset", R.string.v_depth, "visual.iconShadowOffset"),
            leaf("iconShadowSoft", R.string.v_soft, "visual.iconShadowSoft"),
            leaf("iconShadowAngle", R.string.v_angle, "visual.iconShadowAngle"),
            leaf("tile2x1", R.string.z_tile_2x1, "tile.2x1.icon", "tile.2x1.label", "tile.2x1.gap", "tile.2x1.pad"),
            leaf("tile4x2", R.string.z_tile_4x2, "tile.4x2.icon", "tile.4x2.label", "tile.4x2.gap", "tile.4x2.pad"),
            leaf("tileLayout2x1", R.string.tile_layout_2x1, "tile.layout.2x1"),
            leaf("tileLayout4x2", R.string.tile_layout_4x2, "tile.layout.4x2"),
            leaf("tileLayout1x2", R.string.tile_layout_1x2, "tile.layout.1x2"),
            leaf("tileLayout2x4", R.string.tile_layout_2x4, "tile.layout.2x4")
        )),
        BackupGroup("widgets", R.string.backup_group_widgets, listOf(
            leaf("clock2", R.string.backup_clock_2x2, "widgets.clock.2x2"),
            leaf("clock2w", R.string.backup_clock_4x2, "widgets.clock.4x2"),
            leaf("clock4", R.string.backup_clock_4x4, "widgets.clock.4x4"),
            leaf("clockPadding", R.string.backup_clock_padding, "widgets.clock.padding.2x2", "widgets.clock.padding.4x2", "widgets.clock.padding.4x4"),
            leaf("magnetic", R.string.z_magnetic, "widgets.magnetic"),
            leaf("weatherSource", R.string.wx_source, "weather.source"),
            leaf("weatherInterval", R.string.wx_refresh, "weather.interval"),
            leaf("weatherLocation", R.string.wx_location, "wp:name", "wp:lat", "wp:lon", "wp:zone", "wp:region", "wp:country"),
            leaf("weatherApi", R.string.backup_weather_api,
                "wp:active", "wp:host", "wp:contact", "wp:url", "wp:headers",
                "wp:field.temp", "wp:field.condition", "wp:field.high", "wp:field.low", "wp:field.humidity",
                "wp:field.precipProbability", "wp:field.windSpeed"),
            leaf("weatherKey", R.string.backup_weather_byok,
                "wp:key.QWEATHER", "wp:key.OPEN_WEATHER", "wp:key.SENIVERSE", "wp:key.CUSTOM", sensitive = true),
            leaf("calendarYear", R.string.cal_year, "widgets.calendar.year"),
            leaf("calendarMonth", R.string.cal_month, "widgets.calendar.month"),
            leaf("calendarWideMode", R.string.cal_wide_mode, "widgets.calendar.wideMode"),
            leaf("calendarAgenda", R.string.widget_agenda, "widgets.agenda"),
            leaf("calendarList", R.string.cal_list, "widgets.calendar.list"),
            leaf("calendarMonday", R.string.widget_week, "widgets.monday"),
            leaf("calendarHolidays", R.string.widget_holidays, "widgets.holidays"),
            leaf("calendarLanguage", R.string.calendar_language, "widgets.calendar.lang"),
            leaf("calendarSize", R.string.cal_size, "widgets.calendar.size"),
            leaf("calendarEdge", R.string.cal_edge, "widgets.calendar.edge"),
            leaf("calendarAlign", R.string.cal_align, "widgets.calendar.align"),
            leaf("calendarX", R.string.cal_offset_x, "widgets.calendar.x"),
            leaf("calendarY", R.string.cal_offset_y, "widgets.calendar.y"),
            leaf("alarmWeekday", R.string.backup_alarm_weekday, "widgets.alarm.weekday"),
            leaf("alarmCountdown", R.string.backup_alarm_countdown, "widgets.alarm.countdown"),
            leaf("alarmAccent", R.string.backup_alarm_accent, "widgets.alarm.accent"),
            leaf("albumCorner", R.string.ctrl_album_radius, "controls.coverRadius"),
            leaf("musicLayout4x2", R.string.backup_music_layout_4x2, "controls.musicLayout.4x2"),
            leaf("musicLayout4x4", R.string.backup_music_layout_4x4, "controls.musicLayout.4x4"),
            leaf("musicLayoutLegacy", R.string.backup_music_layout_4x4, "controls.musicLayout"),
            leaf("controlsLayout", R.string.ctrl_level_layout, "controls.controlsLayout"),
            leaf("controlsButtons", R.string.ctrl_level_buttons, "controls.buttons"),
            leaf("musicText", R.string.ctrl_music_text, "controls.showTitle", "controls.showArtist", "controls.showAlbum"),
            leaf("widgetPadding", R.string.widget_padding_title, *widgetPaddingKeys.toTypedArray()),
            leaf("weatherLayout", R.string.backup_weather_layout,
                "weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4"),
            leaf("alarmLayout", R.string.backup_alarm_layout,
                "widgets.alarm.layout", "widgets.alarm.layout.2x2", "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4"),
            leaf("widgetStudio", R.string.widget_studio_title, *widgetStudioKeys.toTypedArray()),
            leaf("widgetFonts", R.string.widget_fonts_title, *widgetFontKeys.toTypedArray()),
            leaf("widgetParts", R.string.widget_parts_title, *widgetPartKeys.toTypedArray())
        )),
        BackupGroup("system", R.string.backup_group_system, listOf(
            leaf("status", R.string.z_status, "status"),
            leaf("nav", R.string.z_nav, "nav"),
            leaf("notifPanel", R.string.backup_group_system,
                zes.grh.garaho.NotificationPanelLauncher.PREFS_KEY),
            leaf("font", R.string.z_font, "font"),
            leaf("fontFile", R.string.backup_font_file, assets = setOf(BackupAsset.FONT)),
            leaf("lang", R.string.z_language, "lang")
        )),
        BackupGroup("lockscreen", R.string.lock_screen_title, listOf(
            leaf("lockscreen", R.string.lock_screen_title, *lockscreenKeys.toTypedArray())
        )),
        BackupGroup("motion", R.string.backup_group_motion, listOf(
            leaf("editEnabled", R.string.backup_motion_edit_enabled, "motion.editEnabled"),
            leaf("showIconOnMask", R.string.motion_show_icon_on_open_mask,
                zes.grh.core.anim.SettingsRepository.SHOW_ICON_OPEN,
                zes.grh.core.anim.SettingsRepository.SHOW_ICON_CLOSE,
                zes.grh.core.anim.SettingsRepository.SHOW_ICON_LEGACY,
                SettingsRepository.HOME_MASK_ICON, SettingsRepository.DRAWER_MASK_ICON),
            leaf("maskSwitches", R.string.motion_mask_enabled, "motion.maskEnabled",
                "motion.openMaskEnabled", "motion.closeMaskEnabled"),
            leaf("overlaySwitches", R.string.motion_overlay, "motion.overlay", "motion.overlayIcon",
                "motion.closeOverlay", "motion.closeOverlayIcon"),
            leaf("legacyMotion", R.string.z_motion, "motion.open", "motion.close", "motion.follow"),
            leaf("nonHomeAnim", R.string.garaho_motion_nonhome_open,
                "motion.nonHomeOpen", "motion.nonHomeClose"),
            leaf("maskDurationMs", R.string.motion_mask_duration, "motion.maskDurationMs"),
            leaf("maskExit", R.string.motion_mask_enabled, "motion.maskExitStyle", "motion.maskExitDuration"),
            leaf("maskColor", R.string.motion_mask_color, "motion.maskColor"),
            leaf("keepConstantCornerRadius", R.string.motion_keep_constant_radius, "motion.keepConstantCornerRadius"),
            leaf("drawerLayeredAnimEnabled", R.string.motion_drawer_layered, "motion.drawerLayeredAnimEnabled"),
            leaf("openEnabled", R.string.backup_motion_open_enabled, "motion.openEnabled"),
            leaf("openEngine", R.string.garaho_motion_open_engine_mode, NativeMotionPolicy.OPEN_PREF_KEY),
            leaf("closeEngine", R.string.garaho_motion_close_engine_mode, NativeMotionPolicy.CLOSE_PREF_KEY),
            leaf("panelOpen", R.string.panel_open_style, PanelMotion.OPEN),
            leaf("panelClose", R.string.panel_close_style, PanelMotion.CLOSE),
            leaf("nativeOpenStyle", R.string.native_open_style, NativeMotionPolicy.OPEN_STYLE),
            leaf("nativeReturnStyle", R.string.native_return_style, NativeMotionPolicy.RETURN_STYLE),
            leaf("openStyle", R.string.backup_motion_open_style, "motion.openStyle"),
            leaf("openTileFade", R.string.motion_open_tile_fade, "motion.openTileFade"),
            leaf("closeEnabled", R.string.backup_motion_close_enabled, "motion.closeEnabled"),
            leaf("closeStyle", R.string.backup_motion_close_style, "motion.closeStyle"),
            leaf("followMode", R.string.motion_follow_mode, "motion.followMode"),
            leaf("closeTileFade", R.string.motion_close_tile_fade, "motion.closeTileFade"),
            leaf("unlock", R.string.motion_unlock, "motion.unlock"),
            leaf("entrance", R.string.backup_motion_unlock_style, "motion.entrance"),
            leaf("duration", R.string.motion_duration, "motion.duration"),
            leaf("closeDuration", R.string.motion_close_duration, "motion.closeDuration"),
            leaf("radius", R.string.motion_radius, "motion.radius"),
            leaf("customCurve", R.string.backup_motion_custom_curve, "motion.customCurve"),
            leaf("preset", R.string.backup_motion_preset, "motion.preset"),
            leaf("p0", R.string.backup_motion_p0, "motion.p0"),
            leaf("p1", R.string.backup_motion_p1, "motion.p1"),
            leaf("p2", R.string.backup_motion_p2, "motion.p2"),
            leaf("p3", R.string.backup_motion_p3, "motion.p3"),
            leaf("drawer", R.string.z_drawerMotion, "drawerAnimation"),
            leaf("allOff", R.string.motion_all_off, "motion.allOff")
        )),
        BackupGroup("garaho", R.string.backup_group_system, listOf(
            leaf("garaho_grid", R.string.backup_group_layout, "vertical", "garaho.grid.moveMode",
                "garaho.grid.aspectMode"),
            leaf("garaho_keys", R.string.z_home_shortcuts, "garaho.key.configJson", "garaho.key.fstrip", "garaho.key.twoLayer"),
            leaf("garaho_softkeys", R.string.backup_group_system, "garaho.softkey.hideDefault"),
            leaf("garaho_focus", R.string.backup_group_layout, "garaho.focus.style", "garaho.focus.anim",
                "garaho.focus.animMs", "garaho.focus.strokeDp", "garaho.focus.colorFollow", "garaho.focus.customColor",
                "garaho.focus.reveal", "garaho.focus.revealPos", "garaho.focus.wrap", "garaho.focus.numBadges",
                "garaho.focus.numDirect", "garaho.focus.numOver12", "garaho.focus.sbSwap"),
            leaf("garaho_layers", R.string.backup_group_theme, "garaho.layer.bgOpacity", "garaho.layer.fgOpacity",
                "garaho.layer.textShadow", "garaho.layer.textStroke", "garaho.layer.iconShadow",
                "garaho.layer.hideIcons", "garaho.layer.perTileOverrides"),
            leaf("garaho_drawer", R.string.backup_drawer_mode, "garaho.drawer.mode", "garaho.drawer.cols",
                "garaho.drawer.rows", "garaho.drawer.iconSizePct", "garaho.drawer.sort",
                "garaho.sort.cnMode", "garaho.sort.jpMode", "garaho.sort.digitsTop",
                "garaho.drawer.openAnim", "garaho.drawer.closeAnim", "garaho.drawer.hideTopHint",
                "garaho.drawer.openStyle", "garaho.drawer.closeStyle",
                "drawer.searchLang"),
            leaf("garaho_drawer_legacy", R.string.backup_drawer_mode, "drawer.listMode", "drawer.cols",
                "drawer.rows", "drawer.cnKanaMode", "drawer.jpSortMode", "drawer.symbolsTop",
                "drawer.mode", "drawer.sort"),
            leaf("garaho_drawer_backdrop", R.string.backup_group_theme,
                "garaho.drawer.backdropOpacity", "garaho.drawer.backdropBlur",
                "garaho.drawer.backdropBlurRadius", "garaho.drawer.backdropColorMode",
                "garaho.drawer.backdropCustomColor"),
            leaf("garaho_drawer_text", R.string.settings_v2_drawer_text_color,
                TextColorPolicy.KEY_DRAWER_MODE, TextColorPolicy.KEY_DRAWER_VALUE),
            leaf("garaho_fonts", R.string.z_font, "font.tile", "font.drawer", "font.softkey", "font.menu",
                "font.settings", "font.badge", "font.reveal", "font.search", "font.detail", "font.weight"),
            leaf("garaho_lock", R.string.lock_screen_title, "garaho.lock.mode", "garaho.lock.flipGuard",
                "garaho.lock.customKeyCode"),
            leaf("garaho_hangup", R.string.settings_v2_hangup_top_mode, "garaho.hangup.topMode"),
            leaf("uxPreferences", R.string.settings_v2_advanced_customization, "advancedCustomizationEnabled", "optionPickerPopupEnabled", "statusBarIconMode", "drawer.followHomeCornerRadius", "drawer.tileCornerRadius"),
            leaf("ccShortcuts", R.string.settings_v2_cc_shortcut_hints, "controlCenter.showShortcutHints"),
            leaf("garaho_callkey", R.string.settings_v2_call_key_action, "garaho.callKey.action"),
            leaf("garaho_perf", R.string.backup_group_motion, "garaho.perf.low", "garaho.anim.masterOff",
                "garaho.anim.focus", "garaho.anim.menu", "garaho.anim.ok", "garaho.anim.softkey", "garaho.anim.scroll"),
            leaf("garaho_favs", R.string.backup_presets, "garaho.settings.favorites", "garaho.wizard.completed")
        )),
        // Real KeyConfig preferences (5-key learning, hardware keymap, timing, actions, two-layer).
        BackupGroup("keyconfig", R.string.z_home_shortcuts, listOf(
            leaf("profile", R.string.z_home_shortcuts, "key.profile"),
            leaf("learned", R.string.z_home_shortcuts, "key.learned.kc", "key.learned.sc"),
            leaf("timing", R.string.z_home_shortcuts, "key.debounceMs", "key.longPressMs", "key.doublePressMs",
                "key.repeatInitialMs", "key.repeatIntervalMs", "key.repeatAccel", "key.twoLayerTimeoutMs"),
            leaf("feedback", R.string.z_home_shortcuts, "key.sound", "key.vibrate", "key.statusBarSwap"),
            leaf("defaultActions", R.string.z_home_shortcuts, "key.defaultLeft", "key.defaultRight"),
            leaf("oemActions", R.string.z_home_shortcuts, "key.oem.mail", "key.oem.browser", "key.oem.camera",
                "key.oem.tv", "key.oem.side1", "key.oem.side2"),
            leaf("twoLayer", R.string.z_home_shortcuts,
                *(0..9).flatMap { listOf("key.g1.$it", "key.g2.$it") }.toTypedArray()),
            leaf("legacyF1", R.string.z_home_shortcuts, "key.f1.short", "key.f1.long", "key.f2.short",
                "key.f2.long", "key.f3.short", "key.f3.long", "key.f1f3Strip")
        )),
        // Multi-device input presets & custom key remaps (core/input/DeviceProfiles.kt).
        BackupGroup("deviceinput", R.string.device_input_backup_title, listOf(
            leaf("deviceType", R.string.device_type_title, "device.phoneCategory"),
            leaf("preset", R.string.device_input_preset, "device.preset"),
            leaf("remapSoftLeft", R.string.device_input_remap_left, "device.remap.softLeft"),
            leaf("remapSoftRight", R.string.device_input_remap_right, "device.remap.softRight"),
            leaf("remapConfirm", R.string.device_input_remap_confirm, "device.remap.confirm"),
            leaf("remapUp", R.string.device_input_remap_up, "device.remap.up"),
            leaf("remapDown", R.string.device_input_remap_down, "device.remap.down"),
            leaf("remapLeft", R.string.device_input_remap_left_key, "device.remap.left"),
            leaf("remapRight", R.string.device_input_remap_right_key, "device.remap.right"),
            // Recorded press-any-key bindings (encoded Strings; "" = preset default). Seven
            // single-key leaves keep catalogue/restore granularity and the one-key-per-leaf rule.
            leaf("remapRecordedSoftLeft", R.string.device_input_remap_left, "device.remap.binding.softLeft"),
            leaf("remapRecordedSoftRight", R.string.device_input_remap_right, "device.remap.binding.softRight"),
            leaf("remapRecordedConfirm", R.string.device_input_remap_confirm, "device.remap.binding.confirm"),
            leaf("remapRecordedUp", R.string.device_input_remap_up, "device.remap.binding.up"),
            leaf("remapRecordedDown", R.string.device_input_remap_down, "device.remap.binding.down"),
            leaf("remapRecordedLeft", R.string.device_input_remap_left_key, "device.remap.binding.left"),
            leaf("remapRecordedRight", R.string.device_input_remap_right_key, "device.remap.binding.right"),
            leaf("longOkMenu", R.string.device_input_long_ok_menu, "device.longPressOkMenu"),
            leaf("singleKeyNav", R.string.device_input_single_key_nav, "device.singleKeyNav"),
            leaf("navLayout", R.string.device_input_nav_layout, "device.navLayout")
        )),
        // Full keyboard & touchpad: QWERTY long-press Home shortcuts, App Drawer direct
        // type-to-search and touchpad → D-pad (`qwerty.*`, `device.drawerTypeSearch`,
        // `input.touchpad.*`). All 38 qwerty.* keys are owned here exactly once.
        BackupGroup("qwertytouchpad", R.string.touchpad_section_title, listOf(
            leaf("qwertyEnabled", R.string.qwerty_enable, "qwerty.enabled"),
            leaf("qwertyThresholdMs", R.string.qwerty_threshold, "qwerty.thresholdMs"),
            leaf("qwertyBindings", R.string.qwerty_section_bindings,
                *(('A'..'Z') + ('0'..'9')).map { "qwerty.binding.$it" }.toTypedArray()),
            leaf("drawerTypeSearch", R.string.qwerty_drawer_search, "device.drawerTypeSearch"),
            leaf("touchpadEnabled", R.string.touchpad_enabled_title, "input.touchpad.enabled"),
            leaf("touchpadScope", R.string.touchpad_scope_title, "input.touchpad.scope"),
            leaf("touchpadSensitivity", R.string.touchpad_sensitivity_title, "input.touchpad.sensitivity"),
            leaf("touchpadInvertVertical", R.string.touchpad_invert_vertical_title, "input.touchpad.invertVertical"),
            leaf("touchpadInvertHorizontal", R.string.touchpad_invert_horizontal_title, "input.touchpad.invertHorizontal")
        )),
        // Real FocusAndLayerConfig preferences: tile layers, focus visuals, numeric badges, navigation,
        // low-spec/edit modes and granular animation switches.
        BackupGroup("tilefocus", R.string.backup_group_layout, listOf(
            leaf("tileLayer", R.string.backup_group_theme, "tile.bgOpacity", "tile.fgOpacity",
                "tile.textShadow", "tile.textStroke", "tile.iconShadow", "tile.hideIcons",
                "tile.layerOverrides", "tile.widgetBg", "labels"),
            leaf("focusVisual", R.string.backup_group_layout, "focus.style", "focus.color", "focus.strokeDp",
                "focus.opacity", "focus.radiusDp", "focus.scalePct", "focus.shadow", "focus.textColor",
                "focus.anim", "focus.animMs", "focus.infoReveal", "focus.infoRevealPlace"),
            leaf("numBadges", R.string.backup_group_layout, "num.badges", "num.badgeStyle", "num.badgeRight", "num.badgeSp",
                "num.badgeAlpha", "num.directLaunch", "num.multiCellAny", "num.largeMode", "num.homeNamePick"),
            leaf("navigation", R.string.backup_group_layout, "nav.wrapRowEdges", "perf.lowSpecMode", "edit.moveMode"),
            leaf("animSwitches", R.string.backup_group_layout, "anim.focusMove", "anim.menuSelect", "anim.okPress",
                "anim.softkeyFeedback", "anim.verticalScroll", "anim.scrollBounce")
        )),
        // Real SoftkeyConfig preferences (engine, layout, sizes, colour, divider, auto-hide).
        BackupGroup("softkey", R.string.backup_group_system, listOf(
            leaf("softkeyBar", R.string.backup_group_system, "softkey.engine", "softkey.autoHideSysNav",
                "softkey.mode", "softkey.style", "softkey.heightDp", "softkey.bgColor", "softkey.bgOpacity",
                "softkey.fontSp", "softkey.boldCenter", "softkey.dividerW", "softkey.hideInDefault",
                "softkey.autoHideIdle")
        )),
        BackupGroup("musicanim", R.string.backup_group_motion, listOf(
            leaf("musicAnim", R.string.backup_group_motion, "garaho.music.openAnim", "garaho.music.closeAnim")
        ))
    )

    /** Group prefixes make every tree leaf id unique even when two groups share a short name. */
    val groups: List<BackupGroup> = rawGroups.map { group ->
        group.copy(leaves = group.leaves.flatMap { leaf ->
            val parent = group.id + "." + leaf.id
            if (leaf.keys.size <= 1) listOf(leaf.copy(id = parent))
            else leaf.keys.map { key ->
                // The archive stores field names, so old v2 files remain readable.
                val section = if (leaf.keys.size > 20) parent + "/" + key.substringBeforeLast('.') else parent
                leaf.copy(id = "$parent/$key", keys = listOf(key), section = section,
                    sensitive = leaf.sensitive || key == "wp:headers" || key == "wp:url" ||
                        key == "wp:host" || key == "wp:active")
            }
        })
    }
    val leaves: Map<String, BackupLeaf> = groups.flatMap { it.leaves }.associateBy { it.id }
    val allIds: Set<String> = leaves.keys

    init {
        val duplicated = groups.flatMap { it.leaves }.flatMap { it.keys }.groupingBy { it }.eachCount().filterValues { it > 1 }
        require(duplicated.isEmpty()) { "Duplicate backup field ownership: $duplicated" }
        require(leaves.size == groups.sumOf { it.leaves.size }) { "Duplicate backup leaf id" }
    }

    fun desktopFields(ids: Set<String>): Set<String> {
        val fields = ids.flatMap { leaves[it]?.keys.orEmpty() }
            .filterNot { it.startsWith(WP) }.toMutableSet()
        // The legacy Home mask size is the fallback for the independent Drawer mask size.
        // Fine-grained leaves split them, but selecting/exporting the Home key must carry
        // the inherited Drawer value too (MaskIconSizeTest / old archive compatibility).
        if (SettingsRepository.HOME_MASK_ICON in fields) fields.add(SettingsRepository.DRAWER_MASK_ICON)
        return fields
    }

    fun privateFields(ids: Set<String>): Set<String> =
        ids.flatMap { leaves[it]?.keys.orEmpty() }.filter { it.startsWith(WP) }.map { it.removePrefix(WP) }.toSet()

    fun assets(ids: Set<String>): Set<BackupAsset> = ids.flatMap { leaves[it]?.assets.orEmpty() }.toSet()

    /**
     * Effective values for fields that have not been written yet. Composite layout
     * values and clock block arrays are deliberately only exported when stored.
     */
    fun defaultValue(key: String): Any? {
        if (key == "widgets.calendar.lang") return ""
        if (key.startsWith("tile.layout.")) return ""
        if (key.startsWith("tile.2x1.") || key.startsWith("tile.4x2.")) return 100
        if (key.startsWith("widgets.padding.")) return if (key.endsWith(".follow")) "" else 0
        if (key.startsWith("widget.open.")) return ""
        if (key.startsWith("widgets.tune.")) return if (key.endsWith(".scale")) 100 else 0
        if (key.startsWith("widgets.font.")) return 0
        if (key == "widgets.part.snap") return true
        if (key == "widgets.part.calendar.weekday.visible") return false
        // WeatherOneByOne: a 1×1 weather tile starts as icon + value only; city/status/
        // details/forecast appear only when the user explicitly enables them. A blanket
        // `true` default here made every exported backup reveal all four parts on restore.
        if (key in WEATHER_OPTIONAL_VISIBLE) return false
        if (key.startsWith("widgets.part.")) return when {
            key.endsWith(".${WidgetParts.VISIBLE}") -> true
            key.endsWith(".${WidgetParts.SCALE}") || key.endsWith(".${WidgetParts.LINE}") -> 100
            key.endsWith(".${WidgetParts.TEXT_SIZE}") -> WidgetParts.TEXT_SIZE_DEFAULT
            else -> 0
        }
        if (key.startsWith("lockscreen.part.")) return when {
            key.endsWith(".scale") || key.endsWith(".line") -> 100
            else -> 0
        }
        if (key.startsWith("lock.")) return when (key) {
            "lock.maskEnabled" -> true
            "lock.maskOpacity" -> 30
            "lock.maskColor" -> 0xFF000000.toInt()
            else -> 0
        }
        if (key.startsWith("device.remap.binding.")) return ""
        if (key.startsWith("device.remap.")) return 0
        if (key.startsWith("lockscreen.")) return when (key) {
            "lockscreen.fontFamily", "lockscreen.fontWeight", "lockscreen.textColor" -> 0
            "lockscreen.enabled", "lockscreen.showStatus", "lockscreen.showNav", "lockscreen.customWall" -> false
            "lockscreen.dateVisible", "lockscreen.dateAbove", "lockscreen.snap", "lockscreen.hintVisible",
            "lockscreen.dateFollow" -> true
            "lockscreen.height" -> 320
            "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat" -> ""
            else -> 0
        }
        if (key.startsWith("key.g1.") || key.startsWith("key.g2.")) return ""
        // QWERTY long-press shortcuts + touchpad → D-pad defaults (all opt-in / GARAHO-safe).
        if (key.startsWith("qwerty.binding.")) return ""
        if (key == "qwerty.enabled" || key == "input.touchpad.enabled" ||
            key == "input.touchpad.invertVertical" || key == "input.touchpad.invertHorizontal" ||
            key == "device.drawerTypeSearch") return false
        if (key == "qwerty.thresholdMs") return 500
        if (key == "input.touchpad.scope") return "HOME_ONLY"
        if (key == "input.touchpad.sensitivity") return "MEDIUM"
        return fixedDefault(key)
    }
    private fun fixedDefault(key: String): Any? = when (key) {
            "widgets.magnetic", "dots", "homeShortcuts", "nav", "visual.labels", "visual.blur",
            "motion.follow",
            zes.grh.core.anim.SettingsRepository.SHOW_ICON_OPEN, zes.grh.core.anim.SettingsRepository.SHOW_ICON_CLOSE,
            zes.grh.core.anim.SettingsRepository.SHOW_ICON_LEGACY,
            "motion.openMaskEnabled", "motion.closeMaskEnabled", "motion.maskEnabled", "motion.overlay", "motion.closeOverlay",
            "motion.overlayIcon", "motion.closeOverlayIcon", "motion.openTileFade", "motion.closeTileFade", "motion.editEnabled",
            "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent", "controls.showTitle", "gapLinked",
            "gesture.swipeDrawer", "gesture.swipeSettings", "drawer.showLabels",
            "labels", "num.directLaunch", "num.multiCellAny", "focus.shadow",
            "anim.focusMove", "anim.menuSelect", "anim.okPress", "anim.softkeyFeedback",
            "anim.verticalScroll", "anim.scrollBounce",
            "key.repeatAccel", "softkey.boldCenter", "softkey.autoHideSysNav",
            "garaho.drawer.openAnim", "garaho.drawer.closeAnim", "garaho.drawer.hideTopHint",
            "stretch",
            "gesture.homeTouch", "gesture.longPressMenu", "device.longPressOkMenu",
            "optionPickerPopupEnabled", "controlCenter.showShortcutHints",
            "motion.openEnabled", "motion.closeEnabled" -> true
            "board.autoCompact", "board.infinite", "board.customHome", "visual.uniform", "paged", "all", "locked", "hideSettings", "visual.tint",
            "home.scrollHorizontal", "drawer.scrollHorizontal",
            "widgets.calendar.month", "widgets.calendar.year", "widgets.calendar.list", "widgets.agenda",
            "widgets.monday", "controls.showArtist", "controls.showAlbum", "visual.iconShadow", "motion.allOff",
            "motion.unlock",
            "advancedCustomizationEnabled", "screenCornerEnabled",
            "garaho.music.openAnim", "garaho.music.closeAnim",
            "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
            "motion.customCurve", "menu.horizontal",
            "tile.textShadow", "tile.textStroke", "tile.iconShadow", "tile.hideIcons",
            "focus.infoReveal", "num.badges", "num.badgeRight", "num.homeNamePick", "nav.wrapRowEdges", "perf.lowSpecMode",
            // Home/KeypadDialog read getBoolean("status", false): the previous true default
            // injected a hidden status bar into every restorable backup when the pref was absent.
            "status",
            "key.sound", "key.vibrate", "key.statusBarSwap", "softkey.hideInDefault", "softkey.autoHideIdle",
            "garaho.drawer.backdropBlur", "garaho.subgrid.stepless",
            "gesture.hideBarOnHomeTouch", "device.singleKeyNav" -> false
        "gesture.swipeDownTarget", "gesture.doubleTap", "device.preset", "device.navLayout",
        "device.phoneCategory" -> when (key) {
            "gesture.swipeDownTarget" -> "cc"
            "gesture.doubleTap" -> "none"
            "device.preset" -> DevicePreset.DEFAULT.id
            "device.phoneCategory" -> DeviceType.DEFAULT.id
            else -> DeviceInputConfig.LAYOUT_IJKL
        }
        "cols" -> zes.grh.garaho.FactoryDefaults.HOME_COLS
        "rows" -> zes.grh.garaho.FactoryDefaults.HOME_ROWS
        "drawercols" -> zes.grh.garaho.FactoryDefaults.DRAWER_COLS
        "drawerRows" -> zes.grh.garaho.FactoryDefaults.DRAWER_ROWS
        "board.bounce" -> 60
        "board.homeX", "board.homeY" -> 0
        "drawerMode", "drawerAnimation", "font", "weather.source" -> 0
        "controls.coverRadius" -> zes.grh.garaho.FactoryDefaults.MUSIC_COVER_RADIUS_PCT
        "drawerGapX", "drawerGapY" -> zes.grh.garaho.FactoryDefaults.DRAWER_GAP_X
        "top" -> zes.grh.garaho.FactoryDefaults.MARGIN_TOP_DP
        "bottom" -> zes.grh.garaho.FactoryDefaults.MARGIN_BOTTOM_DP
        "left", "right" -> zes.grh.garaho.FactoryDefaults.MARGIN_LEFT_DP
        "gapX", "gapY" -> zes.grh.garaho.FactoryDefaults.GAP_X_DP
        SettingsRepository.HOME_MASK_ICON, SettingsRepository.DRAWER_MASK_ICON -> SettingsRepository.DEFAULT_MASK_ICON_DP
        "appInset" -> 0
        "labelGap" -> 14
        "readings" -> "{}"
        "local_presets" -> "[]"
        "drawerOrder" -> "[]"
        "lang", "visual.pack", "widgets.holidays" -> ""
        "visual.theme", "visual.neo", "visual.alpha", "visual.radius", "visual.offset" -> when (key) {
            "visual.offset" -> 6
            "visual.alpha" -> 100
            else -> 0
        }
        "visual.soft" -> 10
        "visual.angle" -> 315
        "visual.press", "visual.frost" -> when (key) {
            "visual.press" -> 80
            "visual.frost" -> 53
            else -> 0
        }
        "visual.gloss", "visual.shadow", "visual.dynamicAlpha", "widgets.calendar.size" -> 100
        "visual.blurRadius" -> 18
        "visual.saturation" -> 65
        "visual.iconShadowIntensity" -> 100
        "visual.iconShadowOffset" -> 3
        "visual.iconShadowSoft" -> 6
        "visual.iconShadowAngle" -> 315
        "dialog.cornerMode" -> 0
        "dialog.corner" -> 12
        "tile.opacity" -> "{}"
        "controls.musicLayout", "controls.musicLayout.4x2", "controls.musicLayout.4x4" -> 0
        "controls.controlsLayout" -> 0
        "controls.buttons" -> ControlsLayout.DEFAULT_BUTTONS
        "weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4",
            "widgets.alarm.layout", "widgets.alarm.layout.2x2", "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4" -> "grid"
        "visual.iconScale" -> 39
        "visual.labelSp" -> 15
        "visual.corner" -> zes.grh.garaho.FactoryDefaults.ICON_CORNER_PCT
        "visual.zoom" -> 100
        "visual.shape" -> 0
        "visual.dynamicMode", "visual.dynamicPalette", "visual.dynamicRadius" -> 0
        "visual.darkMode" -> zes.grh.garaho.FactoryDefaults.HOME_POLARITY
        "visual.appDarkMode" -> zes.grh.garaho.FactoryDefaults.APP_UI_POLARITY
        "visual.wallDim" -> 0
        "visual.textColorMode" -> TextColorPolicy.HOME_DEFAULT_MODE
        "visual.textColorValue" -> TextColorPolicy.DEFAULT_VALUE
        "visual.backdropTone" -> BackdropScrimPolicy.DEFAULT_MODE
        "garaho.drawer.textColorMode" -> TextColorPolicy.DRAWER_DEFAULT_MODE
        "garaho.drawer.textColorValue" -> TextColorPolicy.DEFAULT_VALUE
        "num.badgeStyle" -> zes.grh.garaho.FactoryDefaults.BADGE_STYLE
        "tile.widgetBg" -> "{}"
        "garaho.subgrid.ver" -> 2
        "widgets.calendar.edge", "widgets.calendar.x", "widgets.calendar.y", "widgets.calendar.wideMode", "motion.entrance" -> 0
        "widgets.calendar.align" -> 1
        "motion.openStyle", "motion.closeStyle" -> zes.grh.core.anim.MotionStyle.DEFAULT.name
        "motion.open", "motion.close" -> zes.grh.core.anim.MotionStyle.DEFAULT.id
        "motion.followMode" -> 0
        "motion.duration", "motion.closeDuration" -> 350
        "motion.maskDurationMs" -> 220
        "motion.maskColor" -> 0
        "motion.radius" -> 22
        "motion.preset" -> 2
        "motion.p0" -> 220
        "motion.p1" -> 740
        "motion.p2" -> 180
        "motion.p3" -> 1000
        PanelMotion.OPEN -> PanelMotion.defaultFor(PanelMotion.OPEN).id
        PanelMotion.CLOSE -> PanelMotion.defaultFor(PanelMotion.CLOSE).id
        NativeMotionPolicy.OPEN_STYLE -> FactoryDefaults.NATIVE_OPEN_STYLE
        NativeMotionPolicy.RETURN_STYLE -> FactoryDefaults.NATIVE_RETURN_STYLE
        "motion.nonHomeOpen" -> 0
        "motion.nonHomeClose" -> 1
        "motion.maskExitStyle" -> 0
        "motion.maskExitDuration" -> 220
        NativeMotionPolicy.OPEN_PREF_KEY -> FactoryDefaults.MOTION_OPEN_ENGINE_MODE
        NativeMotionPolicy.CLOSE_PREF_KEY -> FactoryDefaults.MOTION_CLOSE_ENGINE_MODE
        "screenCornerRadius" -> 12
        "advancedCustomizationEnabled" -> false
        "statusBarIconMode" -> 0
        "drawer.followHomeCornerRadius" -> true
        "drawer.tileCornerRadius" -> 12
        "garaho.drawer.openStyle" -> 0
        "garaho.drawer.closeStyle" -> 1
        "garaho.hangup.topMode" -> 0
        "garaho.callKey.action" -> 0
        "weather.interval" -> 60
        // Current default source is 1 = system wallpaper (in-app custom image is 2).
        "visual.wall", "visual.dynamicWall" -> 0
        "visual.wallUri", "visual.dynamicWallUri" -> ""
        "visual.base" -> 0xFFDDDDDD.toInt()
        "visual.face" -> 0xFFFAFAFA.toInt()
        // Home/Drawer/Focus Frame tile accent keeps the historical Steel Blue default; the
        // independent MD2 App-UI accent pair defaults to Cobalt (ui.accent / ui.accentDark).
        // `visual.accentDark` is a retired pre-split mirror: carried only when actually stored.
        "visual.accent" -> zes.grh.garaho.FactoryDefaults.ACCENT_COLOR
        "ui.accent" -> zes.grh.core.theme.UiAccent.DEFAULT_LIGHT
        "ui.accentDark" -> zes.grh.core.theme.UiAccent.DEFAULT_DARK
        zes.grh.core.theme.InternalBackdropPolicy.KEY_MODE -> zes.grh.core.theme.InternalBackdropPolicy.DEFAULT_MODE
        zes.grh.core.theme.InternalBackdropPolicy.KEY_BLUR -> zes.grh.core.theme.InternalBackdropPolicy.DEFAULT_BLUR
        zes.grh.core.theme.InternalBackdropPolicy.KEY_TEXT_COLOR -> zes.grh.core.theme.InternalBackdropPolicy.DEFAULT_TEXT_COLOR
        zes.grh.core.systembars.OrientationPolicyHelper.KEY_ORIENTATION -> zes.grh.core.systembars.OrientationPolicyHelper.DEFAULT
        "visual.dynamicSeed", "visual.dynamicAccent" -> 0xFF5482B8.toInt()
        "visual.neoBase" -> 0xFFE4E7EC.toInt()
        "visual.dynamicBase" -> 0xFFDFE6F0.toInt()
        "visual.dynamicFace" -> 0xFFF6F9FE.toInt()
        // Real FocusAndLayerConfig defaults.
        "tile.bgOpacity", "tile.fgOpacity" -> 100
        "tile.layerOverrides" -> "{}"
        "focus.style" -> 7
        "focus.color", "focus.textColor", "focus.infoRevealPlace" -> when (key) {
            "focus.infoRevealPlace" -> 2
            else -> 0
        }
        "focus.strokeDp" -> zes.grh.garaho.FactoryDefaults.FOCUS_STROKE_DP
        "focus.opacity" -> zes.grh.garaho.FactoryDefaults.FOCUS_OPACITY
        "focus.radiusDp" -> zes.grh.garaho.FactoryDefaults.FOCUS_RADIUS_DP
        "focus.scalePct" -> zes.grh.garaho.FactoryDefaults.FOCUS_SCALE_PCT
        "focus.anim" -> zes.grh.garaho.FactoryDefaults.FOCUS_ANIM
        "focus.animMs" -> zes.grh.garaho.FactoryDefaults.FOCUS_ANIM_MS
        "num.badgeSp" -> 10
        "num.badgeAlpha" -> 82
        "num.largeMode" -> 0
        "edit.moveMode" -> zes.grh.garaho.FactoryDefaults.MOVE_MODE
        // Real KeyConfig defaults.
        "key.profile" -> zes.grh.core.keypad.OemProfile.detect().id
        "key.learned.kc", "key.learned.sc" -> "{}"
        "key.debounceMs" -> 35
        "key.longPressMs" -> 480
        "key.doublePressMs" -> 280
        "key.repeatInitialMs" -> 380
        "key.repeatIntervalMs" -> 110
        "key.twoLayerTimeoutMs" -> 3000
        "key.defaultLeft" -> zes.grh.core.keypad.KeyAction.MAIL
        "key.defaultRight" -> zes.grh.core.keypad.KeyAction.CAMERA
        "key.oem.mail", "key.oem.browser", "key.oem.camera", "key.oem.tv",
            "key.oem.side1", "key.oem.side2" -> ""
        // Real SoftkeyConfig defaults.
        "softkey.engine" -> 0
        "softkey.mode" -> 1
        "softkey.style", "softkey.bgColor" -> 0
        "softkey.heightDp" -> 42
        "softkey.bgOpacity" -> 92
        "softkey.fontSp" -> 12
        "softkey.dividerW" -> 1
        "font.weight" -> 2
        // Drawer search language and independent four-edge margins.
        "drawer.searchLang" -> 0
        "garaho.grid.aspectMode" -> 0
        "garaho.drawer.backdropOpacity" -> 100
        "garaho.drawer.backdropBlurRadius" -> 15
        "garaho.drawer.backdropColorMode" -> 0
        "garaho.drawer.backdropCustomColor" -> 0xFF1A1E24.toInt()
        "garaho.notif.panel" -> 0
        "marginLeft", "marginRight" -> zes.grh.garaho.FactoryDefaults.MARGIN_LEFT_DP
        "marginTop" -> zes.grh.garaho.FactoryDefaults.MARGIN_TOP_DP
        "marginBottom" -> zes.grh.garaho.FactoryDefaults.MARGIN_BOTTOM_DP
        else -> null
    }

    /** Build a JSON value map for selected leaves from the current prefs. */
    fun collectDesktop(prefs: android.content.SharedPreferences, ids: Set<String>): Map<String, Any> {
        val out = linkedMapOf<String, Any>()
        val snapshot = prefs.all
        for (key in desktopFields(ids).sorted()) {
            val value = if (key in NativeMotionPolicy.engineKeys) {
                NativeMotionPolicy.persisted(snapshot[key] ?: snapshot[NativeMotionPolicy.LEGACY_ENGINE_KEY]).id
            } else if (key == SettingsRepository.DRAWER_MASK_ICON) {
                snapshot[key] ?: snapshot[SettingsRepository.HOME_MASK_ICON] ?: SettingsRepository.DEFAULT_MASK_ICON_DP
            } else snapshot[key] ?: defaultValue(key) ?: continue
            out[key] = value
        }
        return out
    }

    fun collectPrivate(prefs: android.content.SharedPreferences, ids: Set<String>): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for (key in privateFields(ids).sorted()) {
            val value = prefs.getString(key, null) ?: continue
            out[key] = value
        }
        return out
    }

    // -------------------------------------------------------------------------------------
    // Security guard: restoring an endpoint must never redirect a stored BYOK key
    // -------------------------------------------------------------------------------------

    /** Weather endpoint state (desktop source + weather-private endpoint fields) around a restore. */
    internal data class WeatherEndpoint(
        val source: Int,
        val active: String,
        val host: String,
        val url: String,
        val headers: String
    )

    /** BYOK provider code -> (weather-private key, catalog leaf id). */
    private val WEATHER_KEY_LEAVES: Map<Int, Pair<String, String>> = mapOf(
        3 to ("key.QWEATHER" to "widgets.weatherKey/wp:key.QWEATHER"),
        4 to ("key.OPEN_WEATHER" to "widgets.weatherKey/wp:key.OPEN_WEATHER"),
        5 to ("key.SENIVERSE" to "widgets.weatherKey/wp:key.SENIVERSE"),
        6 to ("key.CUSTOM" to "widgets.weatherKey/wp:key.CUSTOM")
    )

    internal fun readWeatherEndpoint(
        prefs: android.content.SharedPreferences,
        privatePrefs: android.content.SharedPreferences
    ): WeatherEndpoint = WeatherEndpoint(
        source = prefs.getInt("weather.source", 0),
        active = privatePrefs.getString("active", "").orEmpty(),
        host = privatePrefs.getString("host", "").orEmpty(),
        url = privatePrefs.getString("url", "").orEmpty(),
        headers = privatePrefs.getString("headers", "").orEmpty()
    )

    /**
     * F1 (security audit): a restore must never pair an already stored BYOK key with an endpoint
     * the restored archive just redirected. Compare the endpoint before and after a successful
     * restore; if the provider, QWeather host or custom URL/headers changed while the matching
     * key leaf was NOT part of the restore selection, return the private-pref keys to drop.
     *
     * Value-based, so a same-host restore (or one that also selects the key leaf, e.g. a full
     * export / explicit sensitive selection) keeps the legitimate key round-trip intact.
     */
    internal fun weatherKeysToClearAfterRestore(
        selected: Set<String>,
        before: WeatherEndpoint,
        after: WeatherEndpoint
    ): Set<String> {
        val clear = linkedSetOf<String>()
        fun consider(source: Int) {
            val pair = WEATHER_KEY_LEAVES[source] ?: return
            if (pair.second !in selected) clear += pair.first
        }
        if (before.host != after.host) consider(3)                            // QWeather sends its key to q.host
        if (before.url != after.url || before.headers != after.headers) consider(6) // custom endpoint / headers
        if (before.source != after.source) consider(after.source)              // newly selected BYOK provider
        return clear
    }

    /**
     * Apply [weatherKeysToClearAfterRestore] after a successful restore, before the weather
     * widget refreshes. Both production restore entry points call this. Returns the removed
     * private-pref keys so callers/tests can assert the exact outcome.
     */
    internal fun clearUnbackedWeatherKeys(
        prefs: android.content.SharedPreferences,
        privatePrefs: android.content.SharedPreferences,
        selected: Set<String>,
        before: WeatherEndpoint
    ): Set<String> {
        val stale = weatherKeysToClearAfterRestore(selected, before, readWeatherEndpoint(prefs, privatePrefs))
        if (stale.isNotEmpty()) {
            val edit = privatePrefs.edit()
            for (key in stale) edit.remove(key)
            edit.commit()
        }
        return stale
    }
}
