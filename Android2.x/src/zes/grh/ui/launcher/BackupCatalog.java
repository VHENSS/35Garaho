package zes.grh.ui.launcher;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.anim.MotionStyle;
import zes.grh.core.anim.SettingsRepository;
import zes.grh.ui.settings.WidgetTune;
import zes.grh.widget.WidgetFonts;
import zes.grh.widget.WidgetParts;
import zes.grh.widget.WidgetSpacing;
import zes.grh.widget.controls.ControlsLayout;

/**
 * One authoritative, fine-grained catalogue for export, selective import, archive
 * manifests and the selection tree. Weather-private values use the "wp:" prefix;
 * every other key belongs to the "desktop" SharedPreferences.
 */
public final class BackupCatalog {
    public static final String WP = "wp:";

    public static final List<BackupGroup> groups;
    public static final Map<String, BackupLeaf> leaves;
    public static final Set<String> allIds;

    private static final Set<String> TRUE_DEFAULTS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "widgets.magnetic", "dots", "homeShortcuts", "status", "nav", "visual.labels",
        "board.autoCompact",
        "motion.unlock", "motion.follow", "motion.openEnabled", "motion.closeEnabled",
        SettingsRepository.SHOW_ICON_OPEN, SettingsRepository.SHOW_ICON_CLOSE,
        SettingsRepository.SHOW_ICON_LEGACY,
        "motion.openMaskEnabled", "motion.closeMaskEnabled", "motion.maskEnabled", "motion.overlay", "motion.closeOverlay",
        "motion.overlayIcon", "motion.closeOverlayIcon", "motion.openTileFade", "motion.closeTileFade", "motion.editEnabled",
        "widgets.alarm.weekday", "widgets.alarm.countdown", "widgets.alarm.accent", "controls.showTitle", "gapLinked",
        "gesture.swipeDrawer", "gesture.swipeSettings", "drawer.showLabels", "drawer.textFollow"
    )));

    private static final Set<String> FALSE_DEFAULTS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "board.autoCompact", "board.infinite", "board.customHome", "visual.uniform", "paged", "stretch", "all", "locked", "hideSettings", "visual.tint",
        "widgets.calendar.month", "widgets.calendar.year", "widgets.calendar.list", "widgets.agenda",
        "widgets.monday", "controls.showArtist", "controls.showAlbum", "visual.iconShadow", "motion.allOff",
        "motion.keepConstantCornerRadius", "motion.drawerLayeredAnimEnabled",
        "motion.customCurve", "menu.horizontal", "dialog.cornersDisabled"
    )));

    static {
        List<String> widgetPaddingKeys = new ArrayList<String>();
        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            String id = WidgetSpacing.IDS.get(i);
            for (int e = 0; e < WidgetSpacing.EDGES.size(); e++) {
                widgetPaddingKeys.add(WidgetSpacing.key(id, WidgetSpacing.EDGES.get(e)));
            }
            widgetPaddingKeys.add(WidgetSpacing.followKey(id));
        }

        List<String> widgetStudioKeys = new ArrayList<String>();
        for (int i = 0; i < WidgetTargets.WIDGETS.size(); i++) {
            String id = WidgetTargets.WIDGETS.get(i);
            widgetStudioKeys.add(WidgetTargets.key(id));
            widgetStudioKeys.add(WidgetTune.scaleKey(id));
            widgetStudioKeys.add(WidgetTune.dxKey(id));
            widgetStudioKeys.add(WidgetTune.dyKey(id));
        }

        List<String> widgetFontKeys = WidgetFonts.allKeys();

        List<String> widgetPartKeys = new ArrayList<String>(WidgetParts.allKeys());
        widgetPartKeys.add("widgets.part.snap");

        List<String> lockscreenKeys = new ArrayList<String>(Arrays.asList(
            "lockscreen.enabled", "lockscreen.clockStyle", "lockscreen.dateVisible", "lockscreen.dateAbove",
            "lockscreen.dateAlign", "lockscreen.height", "lockscreen.unlockMode",
            "lockscreen.showStatus", "lockscreen.showNav", "lockscreen.snap", "lockscreen.hintVisible",
            "lockscreen.dateFollow", "lockscreen.customWall",
            "lockscreen.timeFormat", "lockscreen.dateFormat", "lockscreen.hintFormat",
            "lock.maskEnabled", "lock.maskOpacity", "lock.maskColor",
            "lockscreen.fontFamily", "lockscreen.fontWeight", "lockscreen.textColor"
        ));
        String[] lockParts = new String[]{"time", "date", "hint"};
        String[] lockFields = new String[]{"scale", "line", "align", "dx", "dy"};
        for (int i = 0; i < lockParts.length; i++) {
            for (int j = 0; j < lockFields.length; j++) {
                lockscreenKeys.add("lockscreen.part." + lockParts[i] + "." + lockFields[j]);
            }
        }

        ArrayList<BackupGroup> rawGroups = new ArrayList<BackupGroup>(9);

        // 1. layout
        rawGroups.add(new BackupGroup("layout", R.string.backup_group_layout, Arrays.asList(
            leaf("tiles", R.string.backup_layout_drawer, "tiles"),
            leaf("tilesAll", R.string.backup_layout_tiled, "tilesAll"),
            leaf("cols", R.string.z_cols, "cols"),
            leaf("rows", R.string.z_rows, "rows"),
            leaf("infinite", R.string.board_mode, "board.infinite"),
            leaf("customHome", R.string.board_custom_home, "board.customHome"),
            leaf("homeX", R.string.board_home_x, "board.homeX"),
            leaf("homeY", R.string.board_home_y, "board.homeY"),
            leaf("paged", R.string.z_scroll, "paged"),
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
            leaf("presets", R.string.backup_presets, "local_presets")
        )));

        // 2. margins
        rawGroups.add(new BackupGroup("margins", R.string.backup_group_margins, Arrays.asList(
            leaf("top", R.string.z_top, "top"),
            leaf("bottom", R.string.z_bottom, "bottom"),
            leaf("left", R.string.z_left, "left"),
            leaf("right", R.string.z_right, "right"),
            leaf("gapLinked", R.string.z_gap_link, "gapLinked"),
            leaf("gapX", R.string.z_horizontal, "gapX"),
            leaf("gapY", R.string.z_vertical, "gapY"),
            leaf("appInset", R.string.z_appInset, "appInset"),
            leaf("labelGap", R.string.z_labelGap, "labelGap")
        )));

        // 3. theme
        rawGroups.add(new BackupGroup("theme", R.string.backup_group_theme, Arrays.asList(
            leaf("theme", R.string.v_theme, "visual.theme"),
            leaf("accent", R.string.v_accent, "visual.accent"),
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
            leaf("dialogCornersDisabled", R.string.dialog_corners_disable, "dialog.cornersDisabled"),
            leaf("tileOpacity", R.string.z_tile_opacity, "tile.opacity"),
            leaf("darkMode", R.string.v_dark_mode, "visual.darkMode", "visual.wallDim"),
            leaf("textColor", R.string.dsh_text_color,
                "visual.textMode", "visual.textR", "visual.textG", "visual.textB"),
            leaf("drawerText", R.string.dsh_drawer_text,
                "drawer.textFollow", "drawer.textR", "drawer.textG", "drawer.textB")
        )));

        // 4. wallpaper
        rawGroups.add(new BackupGroup("wallpaper", R.string.backup_group_wallpaper, Arrays.asList(
            leaf("solid", R.string.backup_wall_solid, "visual.base"),
            leaf("source", R.string.backup_wall_source, "visual.wall", "visual.dynamicWall"),
            assetLeaf("image", R.string.backup_wall_image, BackupAsset.WALL),
            assetLeaf("dynamicImage", R.string.v_dynamic, BackupAsset.DYNAMIC_WALL),
            assetLeaf("lockImage", R.string.lock_screen_wall_custom, BackupAsset.LOCK_WALL),
            assetLeaf("system", R.string.backup_wall_system, BackupAsset.SYSTEM_WALL)
        )));

        // 5. icons
        rawGroups.add(new BackupGroup("icons", R.string.backup_group_icons, Arrays.asList(
            leaf("pack", R.string.v_pack, "visual.pack"),
            assetLeaf("customIcons", R.string.backup_custom_icons, BackupAsset.ICONS),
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
        )));

        // 6. widgets
        rawGroups.add(new BackupGroup("widgets", R.string.backup_group_widgets, Arrays.asList(
            leaf("clock2", R.string.backup_clock_2x2, "widgets.clock.2x2"),
            leaf("clock2w", R.string.backup_clock_4x2, "widgets.clock.4x2"),
            leaf("clock4", R.string.backup_clock_4x4, "widgets.clock.4x4"),
            leaf("clockPadding", R.string.backup_clock_padding,
                "widgets.clock.padding.2x2", "widgets.clock.padding.4x2", "widgets.clock.padding.4x4"),
            leaf("magnetic", R.string.z_magnetic, "widgets.magnetic"),
            leaf("weatherSource", R.string.wx_source, "weather.source"),
            leaf("weatherInterval", R.string.wx_refresh, "weather.interval"),
            leaf("weatherLocation", R.string.wx_location,
                "wp:name", "wp:lat", "wp:lon", "wp:zone", "wp:region"),
            leaf("weatherApi", R.string.backup_weather_api,
                "wp:active", "wp:host", "wp:contact", "wp:url", "wp:headers",
                "wp:field.temp", "wp:field.condition", "wp:field.high", "wp:field.low", "wp:field.humidity"),
            sensitiveLeaf("weatherKey", R.string.backup_weather_byok,
                "wp:key.QWEATHER", "wp:key.OPEN_WEATHER", "wp:key.SENIVERSE", "wp:key.CUSTOM"),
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
            leaf("controlsLayout", R.string.ctrl_level_layout, "controls.controlsLayout"),
            leaf("controlsButtons", R.string.ctrl_level_buttons, "controls.buttons"),
            leaf("musicText", R.string.ctrl_music_text,
                "controls.showTitle", "controls.showArtist", "controls.showAlbum"),
            listLeaf("widgetPadding", R.string.widget_padding_title, widgetPaddingKeys),
            leaf("weatherLayout", R.string.backup_weather_layout,
                "weather.layout", "weather.layout.2x2", "weather.layout.4x2", "weather.layout.4x4"),
            leaf("alarmLayout", R.string.backup_alarm_layout,
                "widgets.alarm.layout", "widgets.alarm.layout.2x2", "widgets.alarm.layout.4x2", "widgets.alarm.layout.4x4"),
            listLeaf("widgetStudio", R.string.widget_studio_title, widgetStudioKeys),
            listLeaf("widgetFonts", R.string.widget_fonts_title, widgetFontKeys),
            listLeaf("widgetParts", R.string.widget_parts_title, widgetPartKeys)
        )));

        // 7. system
        rawGroups.add(new BackupGroup("system", R.string.backup_group_system, Arrays.asList(
            leaf("status", R.string.z_status, "status"),
            leaf("nav", R.string.z_nav, "nav"),
            leaf("font", R.string.z_font, "font"),
            assetLeaf("fontFile", R.string.backup_font_file, BackupAsset.FONT),
            leaf("lang", R.string.z_language, "lang"),
            leaf("orientation", R.string.dsh_backup_orientation, "ui.screenOrientation")
        )));

        // 8. lockscreen
        rawGroups.add(new BackupGroup("lockscreen", R.string.lock_screen_title, Collections.singletonList(
            listLeaf("lockscreen", R.string.lock_screen_title, lockscreenKeys)
        )));

        // 9. motion
        rawGroups.add(new BackupGroup("motion", R.string.backup_group_motion, Arrays.asList(
            leaf("editEnabled", R.string.backup_motion_edit_enabled, "motion.editEnabled"),
            leaf("showIconOnMask", R.string.motion_show_icon_on_open_mask,
                SettingsRepository.SHOW_ICON_OPEN,
                SettingsRepository.SHOW_ICON_CLOSE,
                "motion.maskIconSizeDp"),
            leaf("maskDurationMs", R.string.motion_mask_duration, "motion.maskDurationMs"),
            leaf("maskColor", R.string.motion_mask_color, "motion.maskColor"),
            leaf("keepConstantCornerRadius", R.string.motion_keep_constant_radius, "motion.keepConstantCornerRadius"),
            leaf("drawerLayeredAnimEnabled", R.string.motion_drawer_layered, "motion.drawerLayeredAnimEnabled"),
            leaf("openEnabled", R.string.backup_motion_open_enabled, "motion.openEnabled"),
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
            leaf("allOff", R.string.motion_all_off, "motion.allOff"),
            leaf("panelMotion", R.string.dsh_panel_motion,
                "motion.panelOpenStyle", "motion.panelCloseStyle", "motion.panelDuration")
        )));

        // Group prefixes make every tree leaf id unique even when two groups share a short name.
        ArrayList<BackupGroup> expandedGroups = new ArrayList<BackupGroup>(rawGroups.size());
        LinkedHashMap<String, BackupLeaf> leafMap = new LinkedHashMap<String, BackupLeaf>();
        HashMap<String, Integer> keyCounts = new HashMap<String, Integer>();
        int totalLeaves = 0;

        for (int g = 0; g < rawGroups.size(); g++) {
            BackupGroup group = rawGroups.get(g);
            ArrayList<BackupLeaf> expanded = new ArrayList<BackupLeaf>();
            for (int l = 0; l < group.leaves.size(); l++) {
                BackupLeaf leaf = group.leaves.get(l);
                String parent = group.id + "." + leaf.id;
                if (leaf.keys.size() <= 1) {
                    BackupLeaf item = leaf.withId(parent);
                    expanded.add(item);
                    leafMap.put(item.id, item);
                    totalLeaves++;
                    if (item.keys.size() == 1) {
                        String k = item.keys.get(0);
                        Integer prev = keyCounts.get(k);
                        keyCounts.put(k, Integer.valueOf((prev != null ? prev.intValue() : 0) + 1));
                    }
                } else {
                    for (int ki = 0; ki < leaf.keys.size(); ki++) {
                        String key = leaf.keys.get(ki);
                        // The archive stores field names, so old v2 files remain readable.
                        String section;
                        if (leaf.keys.size() > 20) {
                            int lastDot = key.lastIndexOf('.');
                            section = parent + "/" + (lastDot >= 0 ? key.substring(0, lastDot) : key);
                        } else {
                            section = parent;
                        }
                        // A BYOK endpoint/provider change is as sensitive as the key itself,
                        // so restoring it shows the sensitive-item confirmation warning.
                        boolean sens = leaf.sensitive || "wp:headers".equals(key) || "wp:url".equals(key)
                            || "wp:host".equals(key) || "wp:active".equals(key);
                        BackupLeaf item = leaf.withSingleKey(parent + "/" + key, key, section, sens);
                        expanded.add(item);
                        leafMap.put(item.id, item);
                        totalLeaves++;
                        Integer prev = keyCounts.get(key);
                        keyCounts.put(key, Integer.valueOf((prev != null ? prev.intValue() : 0) + 1));
                    }
                }
            }
            expandedGroups.add(new BackupGroup(group.id, group.title, expanded));
        }

        for (Map.Entry<String, Integer> entry : keyCounts.entrySet()) {
            if (entry.getValue().intValue() > 1) {
                throw new IllegalArgumentException("Duplicate backup field ownership: " + entry.getKey());
            }
        }
        if (leafMap.size() != totalLeaves) {
            throw new IllegalArgumentException("Duplicate backup leaf id");
        }

        groups = Collections.unmodifiableList(expandedGroups);
        leaves = Collections.unmodifiableMap(leafMap);
        allIds = Collections.unmodifiableSet(new LinkedHashSet<String>(leafMap.keySet()));
    }

    private BackupCatalog() {}

    private static BackupLeaf leaf(String id, int title, String... keys) {
        return new BackupLeaf(id, title, Arrays.asList(keys), Collections.<BackupAsset>emptySet(), false, null);
    }

    private static BackupLeaf listLeaf(String id, int title, List<String> keys) {
        return new BackupLeaf(id, title, new ArrayList<String>(keys), Collections.<BackupAsset>emptySet(), false, null);
    }

    private static BackupLeaf sensitiveLeaf(String id, int title, String... keys) {
        return new BackupLeaf(id, title, Arrays.asList(keys), Collections.<BackupAsset>emptySet(), true, null);
    }

    private static BackupLeaf assetLeaf(String id, int title, BackupAsset asset) {
        return new BackupLeaf(id, title, Collections.<String>emptyList(), Collections.singleton(asset), false, null);
    }

    public static Set<String> desktopFields(Set<String> ids) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        for (String id : ids) {
            BackupLeaf leaf = leaves.get(id);
            if (leaf == null) continue;
            for (int i = 0; i < leaf.keys.size(); i++) {
                String k = leaf.keys.get(i);
                if (!k.startsWith(WP)) out.add(k);
            }
        }
        return out;
    }

    public static Set<String> privateFields(Set<String> ids) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        for (String id : ids) {
            BackupLeaf leaf = leaves.get(id);
            if (leaf == null) continue;
            for (int i = 0; i < leaf.keys.size(); i++) {
                String k = leaf.keys.get(i);
                if (k.startsWith(WP)) out.add(k.substring(WP.length()));
            }
        }
        return out;
    }

    public static Set<BackupAsset> assets(Set<String> ids) {
        LinkedHashSet<BackupAsset> out = new LinkedHashSet<BackupAsset>();
        for (String id : ids) {
            BackupLeaf leaf = leaves.get(id);
            if (leaf != null) out.addAll(leaf.assets);
        }
        return out;
    }

    /**
     * Effective values for fields that have not been written yet. Composite layout
     * values and clock block arrays are deliberately only exported when stored.
     */
    public static Object defaultValue(String key) {
        if ("widgets.calendar.lang".equals(key)) return "";
        if (key.startsWith("tile.layout.")) return "";
        if (key.startsWith("tile.2x1.") || key.startsWith("tile.4x2.")) return Integer.valueOf(100);
        if (key.startsWith("widgets.padding.")) {
            return key.endsWith(".follow") ? "" : Integer.valueOf(0);
        }
        if (key.startsWith("widget.open.")) return "";
        if (key.startsWith("widgets.tune.")) {
            return Integer.valueOf(key.endsWith(".scale") ? 100 : 0);
        }
        if (key.startsWith("widgets.font.")) return Integer.valueOf(0);
        if ("widgets.part.snap".equals(key)) return Boolean.TRUE;
        if ("widgets.part.calendar.weekday.visible".equals(key)) return Boolean.FALSE;
        if (key.startsWith("widgets.part.")) {
            if (key.endsWith("." + WidgetParts.VISIBLE)) return Boolean.TRUE;
            if (key.endsWith("." + WidgetParts.SCALE) || key.endsWith("." + WidgetParts.LINE)) {
                return Integer.valueOf(100);
            }
            return Integer.valueOf(0);
        }
        if (key.startsWith("lockscreen.part.")) {
            if (key.endsWith(".scale") || key.endsWith(".line")) return Integer.valueOf(100);
            return Integer.valueOf(0);
        }
        if (key.startsWith("lock.")) {
            if ("lock.maskEnabled".equals(key)) return Boolean.TRUE;
            if ("lock.maskOpacity".equals(key)) return Integer.valueOf(30);
            if ("lock.maskColor".equals(key)) return Integer.valueOf(0xFF000000);
            return Integer.valueOf(0);
        }
        if (key.startsWith("lockscreen.")) {
            if ("lockscreen.fontFamily".equals(key) || "lockscreen.fontWeight".equals(key)
                || "lockscreen.textColor".equals(key)) {
                return Integer.valueOf(0);
            }
            if ("lockscreen.enabled".equals(key) || "lockscreen.showStatus".equals(key)
                || "lockscreen.showNav".equals(key) || "lockscreen.customWall".equals(key)) {
                return Boolean.FALSE;
            }
            if ("lockscreen.dateVisible".equals(key) || "lockscreen.dateAbove".equals(key)
                || "lockscreen.snap".equals(key) || "lockscreen.hintVisible".equals(key)
                || "lockscreen.dateFollow".equals(key)) {
                return Boolean.TRUE;
            }
            if ("lockscreen.height".equals(key)) return Integer.valueOf(320);
            if ("lockscreen.timeFormat".equals(key) || "lockscreen.dateFormat".equals(key)
                || "lockscreen.hintFormat".equals(key)) {
                return "";
            }
            return Integer.valueOf(0);
        }
        return fixedDefault(key);
    }

    private static Object fixedDefault(String key) {
        // Full-screen glass blur is opt-in on the low-RAM 16MB tier (see Material/VisualEditor).
        if ("visual.blur".equals(key)) return Boolean.valueOf(!Compat.LOW_RAM);
        if (TRUE_DEFAULTS.contains(key)) return Boolean.TRUE;
        if (FALSE_DEFAULTS.contains(key)) return Boolean.FALSE;
        if ("cols".equals(key)) return Integer.valueOf(12);
        if ("rows".equals(key)) return Integer.valueOf(8);
        if ("drawercols".equals(key)) return Integer.valueOf(6);
        if ("drawerRows".equals(key)) return Integer.valueOf(3);
        if ("board.bounce".equals(key)) return Integer.valueOf(60);
        if ("board.homeX".equals(key) || "board.homeY".equals(key)) return Integer.valueOf(0);
        if ("drawerMode".equals(key) || "drawerAnimation".equals(key) || "font".equals(key)
            || "weather.source".equals(key) || "controls.coverRadius".equals(key)) {
            return Integer.valueOf(0);
        }
        if ("drawerGapX".equals(key) || "drawerGapY".equals(key)) return Integer.valueOf(14);
        if ("top".equals(key) || "bottom".equals(key) || "left".equals(key) || "right".equals(key)) {
            return Integer.valueOf(50);
        }
        if ("gapX".equals(key) || "gapY".equals(key)) return Integer.valueOf(15);
        if ("motion.maskIconSizeDp".equals(key)) return Integer.valueOf(64);
        if ("appInset".equals(key)) return Integer.valueOf(0);
        if ("labelGap".equals(key)) return Integer.valueOf(14);
        if ("readings".equals(key)) return "{}";
        if ("local_presets".equals(key)) return "[]";
        if ("drawerOrder".equals(key)) return "[]";
        if ("lang".equals(key) || "visual.pack".equals(key) || "widgets.holidays".equals(key)) return "";
        if ("visual.offset".equals(key)) return Integer.valueOf(6);
        if ("visual.alpha".equals(key)) return Integer.valueOf(100);
        if ("visual.theme".equals(key) || "visual.neo".equals(key) || "visual.radius".equals(key)) {
            return Integer.valueOf(0);
        }
        if ("visual.soft".equals(key)) return Integer.valueOf(10);
        if ("visual.angle".equals(key)) return Integer.valueOf(315);
        if ("visual.press".equals(key)) return Integer.valueOf(80);
        if ("visual.frost".equals(key)) return Integer.valueOf(53);
        if ("visual.gloss".equals(key) || "visual.shadow".equals(key)
            || "visual.dynamicAlpha".equals(key) || "widgets.calendar.size".equals(key)) {
            return Integer.valueOf(100);
        }
        if ("visual.blurRadius".equals(key)) return Integer.valueOf(18);
        if ("visual.saturation".equals(key)) return Integer.valueOf(65);
        if ("visual.iconShadowIntensity".equals(key)) return Integer.valueOf(100);
        if ("visual.iconShadowOffset".equals(key)) return Integer.valueOf(3);
        if ("visual.iconShadowSoft".equals(key)) return Integer.valueOf(6);
        if ("visual.iconShadowAngle".equals(key)) return Integer.valueOf(315);
        if ("dialog.cornerMode".equals(key)) return Integer.valueOf(0);
        if ("dialog.corner".equals(key)) return Integer.valueOf(20);
        if ("tile.opacity".equals(key)) return "{}";
        if ("controls.musicLayout".equals(key) || "controls.musicLayout.4x2".equals(key)
            || "controls.musicLayout.4x4".equals(key)) {
            return Integer.valueOf(0);
        }
        if ("controls.controlsLayout".equals(key)) return Integer.valueOf(0);
        if ("controls.buttons".equals(key)) return ControlsLayout.DEFAULT_BUTTONS;
        if ("weather.layout".equals(key) || "weather.layout.2x2".equals(key)
            || "weather.layout.4x2".equals(key) || "weather.layout.4x4".equals(key)
            || "widgets.alarm.layout".equals(key) || "widgets.alarm.layout.2x2".equals(key)
            || "widgets.alarm.layout.4x2".equals(key) || "widgets.alarm.layout.4x4".equals(key)) {
            return "grid";
        }
        if ("visual.iconScale".equals(key)) return Integer.valueOf(39);
        if ("visual.labelSp".equals(key)) return Integer.valueOf(15);
        if ("visual.corner".equals(key)) return Integer.valueOf(24);
        if ("visual.zoom".equals(key)) return Integer.valueOf(100);
        if ("visual.shape".equals(key)) return Integer.valueOf(0);
        if ("visual.dynamicMode".equals(key) || "visual.dynamicPalette".equals(key)
            || "visual.dynamicRadius".equals(key)) {
            return Integer.valueOf(0);
        }
        if ("visual.darkMode".equals(key) || "visual.wallDim".equals(key)) return Integer.valueOf(0);
        if ("widgets.calendar.edge".equals(key) || "widgets.calendar.x".equals(key)
            || "widgets.calendar.y".equals(key) || "widgets.calendar.wideMode".equals(key)
            || "motion.entrance".equals(key)) {
            return Integer.valueOf(0);
        }
        if ("widgets.calendar.align".equals(key)) return Integer.valueOf(1);
        if ("motion.openStyle".equals(key) || "motion.closeStyle".equals(key)) {
            return MotionStyle.DEFAULT.name();
        }
        if ("motion.open".equals(key) || "motion.close".equals(key)) {
            return Integer.valueOf(MotionStyle.DEFAULT.id);
        }
        if ("motion.followMode".equals(key)) return Integer.valueOf(0);
        if ("motion.duration".equals(key) || "motion.closeDuration".equals(key)) return Integer.valueOf(350);
        if ("motion.maskDurationMs".equals(key)) return Integer.valueOf(220);
        if ("motion.maskColor".equals(key)) return Integer.valueOf(0);
        if ("motion.radius".equals(key)) return Integer.valueOf(22);
        if ("motion.preset".equals(key)) return Integer.valueOf(2);
        if ("motion.p0".equals(key)) return Integer.valueOf(220);
        if ("motion.p1".equals(key)) return Integer.valueOf(740);
        if ("motion.p2".equals(key)) return Integer.valueOf(180);
        if ("motion.p3".equals(key)) return Integer.valueOf(1000);
        if ("weather.interval".equals(key)) return Integer.valueOf(60);
        if ("visual.wall".equals(key) || "visual.dynamicWall".equals(key)) return Integer.valueOf(0);
        if ("visual.base".equals(key)) return Integer.valueOf(0xFFDDDDDD);
        if ("visual.face".equals(key)) return Integer.valueOf(0xFFFAFAFA);
        if ("visual.accent".equals(key) || "visual.dynamicSeed".equals(key) || "visual.dynamicAccent".equals(key)) {
            return Integer.valueOf(0xFF5482B8);
        }
        if ("visual.neoBase".equals(key)) return Integer.valueOf(0xFFE4E7EC);
        if ("visual.dynamicBase".equals(key)) return Integer.valueOf(0xFFDFE6F0);
        if ("visual.dynamicFace".equals(key)) return Integer.valueOf(0xFFF6F9FE);
        // Default portrait orientation, Home/Drawer text RGB, and panel motion.
        if ("ui.screenOrientation".equals(key)) return Integer.valueOf(1);
        if ("visual.textMode".equals(key)) return Integer.valueOf(0);
        if ("visual.textR".equals(key) || "drawer.textR".equals(key)) return Integer.valueOf(21);
        if ("visual.textG".equals(key) || "drawer.textG".equals(key)) return Integer.valueOf(23);
        if ("visual.textB".equals(key) || "drawer.textB".equals(key)) return Integer.valueOf(26);
        if ("motion.panelOpenStyle".equals(key) || "motion.panelCloseStyle".equals(key)) {
            return Integer.valueOf(1);
        }
        if ("motion.panelDuration".equals(key)) return Integer.valueOf(220);
        return null;
    }

    /** Build a JSON value map for selected leaves from the current prefs. */
    public static Map<String, Object> collectDesktop(SharedPreferences prefs, Set<String> ids) {
        LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
        Map<String, ?> snapshot = prefs.getAll();
        int theme = 0;
        Object themeValue = snapshot.get("visual.theme");
        if (themeValue instanceof Integer) theme = ((Integer) themeValue).intValue();
        ArrayList<String> sorted = new ArrayList<String>(desktopFields(ids));
        Collections.sort(sorted);
        for (int i = 0; i < sorted.size(); i++) {
            String key = sorted.get(i);
            Object value;
            if ("hidden".equals(key) || "removedAll".equals(key)) {
                if (!prefs.contains(key)) continue;
                value = Compat.getStringSet(prefs, key);
            } else {
                value = snapshot.get(key);
                if (value == null) value = defaultValue(key);
                // Modern (theme 4) has context-dependent effective defaults: the active
                // system wallpaper and 0% tile opacity. Export those effective values so
                // restoring a default Modern setup does not flip it to solid/100%.
                if (theme == 4 && !snapshot.containsKey(key)) {
                    if ("visual.wall".equals(key)) value = Integer.valueOf(1);
                    if ("visual.alpha".equals(key)) value = Integer.valueOf(0);
                }
                if (value == null) continue;
            }
            out.put(key, value);
        }
        return out;
    }

    public static Map<String, String> collectPrivate(SharedPreferences prefs, Set<String> ids) {
        LinkedHashMap<String, String> out = new LinkedHashMap<String, String>();
        ArrayList<String> sorted = new ArrayList<String>(privateFields(ids));
        Collections.sort(sorted);
        for (int i = 0; i < sorted.size(); i++) {
            String key = sorted.get(i);
            String value = prefs.getString(key, null);
            if (value == null) continue;
            out.put(key, value);
        }
        return out;
    }
}
