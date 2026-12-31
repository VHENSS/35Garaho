package zes.grh.garaho

import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.theme.BackdropScrimPolicy
import zes.grh.core.theme.TextColorPolicy
import zes.grh.core.theme.ThemeStateGuard
import zes.grh.core.theme.ThemePolicy
import zes.grh.core.theme.UiAccent

import android.content.SharedPreferences
import zes.grh.core.input.DeviceCapabilities
import zes.grh.core.input.DeviceType
import zes.grh.core.input.DeviceTypePolicy
import zes.grh.core.keypad.KeyAction

/**
 * Pure-JVM structural model of the 12-key / 12-category Garaho Settings tree.
 *
 * The screen builds its rows **from** [rootPage], [dataPages] and [favoritesPage] so the
 * tree declared here is the single source of truth for:
 *  - the 12 top-level key bindings (1..9, 0, *, #) and their order,
 *  - every page's section headers (non-focusable) and row ids,
 *  - the legacy 109-row baseline and the 5 explicitly removed F1-F3 rows,
 *  - all focus traversal / digit direct-select / header skipping helpers,
 *  - enum label resource keys (14-language `garaho_settings_v2.xml`), and
 *  - the small set of preference readers/writers that are unit-tested on the JVM.
 *
 * Nothing in the tree/navigation half touches Android at runtime; the preference
 * helpers only use the [SharedPreferences] interface and are covered by JVM tests
 * with an in-memory implementation (same pattern as the other Garaho tests).
 */
object SettingsModel {
    const val ROOT_PAGE_ID = "root"
    const val FAVORITES_PAGE_ID = "favorites"
    const val FAV_EMPTY_ID = "fav_empty"

    const val CATEGORY_COUNT = 8

    enum class Kind { HEADER, ROW }

    data class Node(val id: String, val kind: Kind, val titleRes: String? = null)
    data class PageDef(
        val id: String,
        val titleRes: String,
        val nodes: List<Node>,
        val parent: String? = null,
        /** True for the dynamic # Favorites page (its rows mirror pinned rows from other pages). */
        val dynamicFavorites: Boolean = false
    )

    data class RootEntry(val key: String, val rootRowId: String, val pageId: String, val titleRes: String)

    private fun h(id: String, titleRes: String) = Node(id, Kind.HEADER, titleRes)
    private fun r(id: String) = Node(id, Kind.ROW)

    // ---------------------------------------------------------------------------------
    // 8 concise top-level categories in intuitive 5-area progression (1..8):
    //   Area 1 Appearance & Surface: 1 Appearance, 2 Motion
    //   Area 2 Home & Drawer:        3 Home Layout, 4 App Drawer
    //   Area 3 Widgets & Features:   5 Home Widgets, 6 Notifications & Controls
    //   Area 4 Device, Keys & Input: 7 Keys & Softkey Bar
    //   Area 5 System & Backup:      8 System & Backup (Interface Language at index 0)
    // ---------------------------------------------------------------------------------
    val ROOTS: List<RootEntry> = listOf(
        RootEntry("1", "root_appearance", "appearance", "settings_v2_cat_appearance"),
        RootEntry("2", "root_motion", "motion", "settings_v2_cat_motion"),
        RootEntry("3", "root_layout", "layout", "settings_v2_cat_layout"),
        RootEntry("4", "root_drawer", "drawer", "settings_v2_cat_drawer"),
        RootEntry("5", "root_widgets", "widgets", "settings_v2_cat_widgets"),
        RootEntry("6", "root_notifications_controls", "notifications_controls", "settings_v2_cat_notifications_controls"),
        RootEntry("7", "root_keys", "keys", "settings_v2_cat_keys"),
        RootEntry("8", "root_system_backup", "system_backup", "settings_v2_cat_system_backup")
    )

    /** Keys in the exact visual order (1..8). */
    val ROOT_KEYS: List<String> = ROOTS.map { it.key }

    val ROOT_PAGE: PageDef = PageDef(
        id = ROOT_PAGE_ID,
        titleRes = "settings_v2_root_title",
        nodes = ROOTS.map { Node(it.rootRowId, Kind.ROW, it.titleRes) }
    )

    // ---------------------------------------------------------------------------------
    // 8 top-level pages + child pages (font sizes, favorites); two-layer slots are hidden
    // ---------------------------------------------------------------------------------

    /**
     * 1 外观与主题 — strictly 5 sections in canonical order:
     *   (1) Top: Theme Material, Home Polarity, App UI Polarity & Wallpaper
     *   (2) 图标与轮廓 (Icons & Shape — moved ABOVE 圆角与配色)
     *   (3) 圆角与配色 (Corner Radius & Colors)
     *   (4) 字体与阴影 (Font & Shadows)
     *   (5) Bottom: 焦点外观与动画效果 (Focus Appearance & Animation — moved from Widgets, zero duplicates)
     */
    private val appearance: PageDef = PageDef(
        "appearance", "settings_v2_cat_appearance",
        listOf(
            h("sec_appearance_top", "settings_v2_sec_appearance_top"),
            r("theme_style"), r("theme_dark"), r("app_theme_dark"),
            // Place wallpaper controls immediately after material/polarity, followed by
            // Home text, internal-panel backdrop, and screen orientation.
            r("theme_wall"), r("theme_wall_color"),
            r("theme_wall_dim"), r("theme_backdrop_tone"), r("theme_wall_blur"), r("theme_wall_blur_radius"),
            r("theme_wall_reset"), r("theme_wall_system_picker"), r("theme_restore_current"), r("open_theme"),
            r("home_text_color"),
            r("ui_backdrop_mode"), r("ui_backdrop_blur"), r("ui_backdrop_text_color"),
            r("ui_screen_orientation"),
            h("sec_appearance_icons", "settings_v2_sec_appearance_icons"),
            r("icon_pack"), r("icon_uniform"), r("icon_shape"), r("icon_corner"), r("open_icons"),
            h("sec_appearance_corners_colors", "settings_v2_sec_appearance_corners_colors"),
            r("theme_accent"), r("status_bar_icon_mode"), r("status_bar_style"), r("status_bar_custom_color"), r("grid_radius"),
            r("screen_corner_enabled"), r("screen_corner_radius"), r("window_radius"),
            h("sec_appearance_font_shadow", "settings_v2_sec_font_shadow"),
            r("open_fonts"), r("open_font_sizes"), r("text_shadow"), r("text_stroke"), r("icon_shadow"),
            h("sec_appearance_focus", "settings_v2_sec_appearance_focus"),
            r("focus_style"), r("focus_color"), r("focus_width"), r("focus_opacity"), r("focus_radius"),
            r("focus_scale"), r("focus_shadow"), r("focus_text_color"),
            r("focus_anim"), r("focus_ms"), r("focus_reveal"), r("focus_reveal_pos")
        )
    )

    /** 3 桌面布局 */
    private val layout: PageDef = PageDef(
        "layout", "settings_v2_cat_layout",
        listOf(
            h("sec_layout_grid", "settings_v2_sec_layout_grid"),
            r("grid_preset"), r("grid_cols"), r("grid_rows"), r("grid_aspect"),
            r("home_scroll_direction"),
            h("sec_layout_spacing", "settings_v2_sec_layout_spacing"),
            r("grid_gap"), r("gap_linked"), r("gap_x"), r("gap_y"),
            r("grid_margin"), r("margin_left"), r("margin_right"), r("margin_top"), r("status_bar_hide"),
            r("margin_bottom"),
            h("sec_layout_behavior", "settings_v2_sec_layout_behavior"),
            r("board_bounce"), r("grid_stretch"), r("grid_lock"),
            h("sec_layout_presets", "settings_v2_sec_layout_presets"),
            r("home_preset_clock"), r("home_preset_app"), r("home_preset_info"), r("home_preset_minimal")
        )
    )

    /** 4 桌面小组件 — built-in widget editors, tile layers and navigation rules (focus look/anim live in Appearance). */
    private val widgets: PageDef = PageDef(
        "widgets", "settings_v2_cat_widgets",
        listOf(
            h("sec_tiles_layer", "settings_v2_sec_tiles_layer"),
            r("layer_preset"), r("bg_opacity"), r("fg_opacity"), r("hide_icons"), r("show_labels"),
            h("sec_tiles_focus_nav", "settings_v2_sec_tiles_focus_nav"),
            r("boundary_wrap"), r("move_mode"),
            h("sec_tiles_widgets", "settings_v2_sec_tiles_widgets"),
            r("music_cover_radius"), r("open_clock"), r("open_cal"), r("open_wx"), r("open_alarm")
        )
    )

    /** 5 应用抽屉 — layout, corner radius, integrated backdrop settings, sort, extra. */
    private val drawer: PageDef = PageDef(
        "drawer", "settings_v2_cat_drawer",
        listOf(
            h("sec_drawer_layout", "settings_v2_sec_drawer_layout"),
            r("drawer_mode"), r("drawer_icon_size"), r("drawer_cols"), r("drawer_rows"),
            r("drawer_scroll_direction"),
            h("sec_drawer_corners", "settings_v2_sec_drawer_corners"),
            r("drawer_follow_home_corner"), r("drawer_tile_corner"),
            h("sec_drawer_backdrop", "settings_v2_sec_drawer_backdrop"),
            r("drawer_text_color"), r("drawer_backdrop_opacity"), r("drawer_backdrop_blur"),
            r("drawer_backdrop_blur_radius"), r("drawer_backdrop_color_mode"),
            r("drawer_backdrop_custom_color"),
            h("sec_drawer_sort", "settings_v2_sec_drawer_sort"),
            r("drawer_sort"), r("drawer_cn_mode"), r("drawer_jp_mode"), r("drawer_digits"),
            h("sec_drawer_extra", "settings_v2_sec_drawer_extra"),
            r("drawer_show_badges"), r("drawer_hide_hint"), r("drawer_hidden_apps")
        )
    )

    /** 6 按键与底栏 */
    private val keys: PageDef = PageDef(
        "keys", "settings_v2_cat_keys",
        listOf(
            h("sec_keys_softkey", "settings_v2_sec_keys_softkey"),
            r("softkey_bar_engine"), r("softkey_oem_status"), r("softkey_auto_hide_nav"), r("softkey_mode"),
            r("softkey_style"), r("softkey_height"), r("softkey_bg_opacity"), r("softkey_font_size"),
            r("softkey_bg_color"), r("softkey_bold_center"), r("softkey_divider"), r("softkey_hide_def"),
            r("softkey_auto_hide_idle"),
            h("sec_keys_mapping", "settings_v2_sec_keys_mapping"),
            r("oem_profile"), r("sb_swap"), r("key_default_left"), r("key_default_right"),
            r("call_key_action"), r("hangup_top_mode"),
            // Multi-device input layer: 6 operation presets, remaps, single-key navigation.
            h("sec_keys_device", "device_input_section"),
            r("device_type"), r("device_preset"),
            r("device_remap_soft_left"), r("device_remap_soft_right"), r("device_remap_confirm"),
            r("device_remap_up"), r("device_remap_down"), r("device_remap_left"), r("device_remap_right"),
            r("device_long_ok_menu"), r("device_single_key_nav"), r("device_nav_layout"), r("device_reset"),
            h("sec_keys_learn", "settings_v2_sec_keys_learn"),
            r("key_learn_guided"), r("key_learn_lt"), r("key_learn_rt"), r("key_learn_l"), r("key_learn_r"),
            r("key_learn_clear"), r("key_tester"), r("key_export"), r("key_import"), r("key_reset"),
            h("sec_keys_timing", "settings_v2_sec_keys_timing"),
            r("key_long_ms"), r("key_debounce"), r("key_double_ms"), r("key_repeat_init"),
            r("key_repeat_rate"), r("key_repeat_accel"), r("key_sound"), r("key_vibrate"),
            h("sec_keys_numeric", "settings_v2_sec_keys_numeric"),
            r("num_badges"), r("num_badge_style"), r("keys_shortcut_badges"), r("num_direct"), r("num_over12"),
            r("num_badge_pos"), r("num_badge_size"), r("num_badge_alpha"), r("num_multi_any"),
            r("num_home_name_pick"),
            // Full keyboard & touchpad: touchpad → D-pad, QWERTY long-press management and
            // App Drawer direct type-to-search. Hidden for GARAHO / 9-key phones (CUSTOM sees all).
            h("sec_keys_touchpad", "touchpad_section_title"),
            r("touchpad_enabled"), r("touchpad_scope"), r("touchpad_sensitivity"),
            r("touchpad_invert_vertical"), r("touchpad_invert_horizontal"),
            r("qwerty_shortcuts"), r("drawer_type_search")
        )
    )

    /** 6 通知与控制 — notification panel, control center, lock screen. */
    private val notificationsControls: PageDef = PageDef(
        "notifications_controls", "settings_v2_cat_notifications_controls",
        listOf(
            h("sec_notification_panel", "settings_v2_sec_notification_panel"),
            r("notif_panel"), r("notif_panel_status"),
            h("sec_cc_center", "settings_v2_sec_cc"),
            r("open_cc"), r("cc_shortcut_hints"),
            h("sec_cc_lock", "settings_v2_sec_lock"),
            r("lock_enable"), r("lock_mode"), r("lock_flip"), r("open_lock_style")
        )
    )

    /** 9 动效与流畅度 */
    private val motion: PageDef = PageDef(
        "motion", "settings_v2_cat_motion",
        listOf(
            h("sec_motion_master", "settings_v2_sec_motion_master"),
            r("open_motion"), r("motion_open_engine_mode"), r("motion_close_engine_mode"),
            r("native_open_style"), r("native_return_style"),
            r("low_perf"), r("master_no_anim"),
            h("sec_motion_panels", "panel_motion_section"),
            r("panel_open_style"), r("panel_close_style"),
            h("sec_motion_drawer", "drawer_anim_section"),
            r("drawer_open_anim"), r("drawer_close_anim"),
            r("drawer_open_style"), r("drawer_close_style"),
            h("sec_other_app_motion", "settings_v2_sec_other_app_motion"),
            r("nonhome_open_anim"), r("nonhome_close_anim"),
            h("sec_global_mask", "settings_v2_sec_global_mask"),
            r("home_mask_icon_size"), r("drawer_mask_icon_size"),
            r("mask_exit_style"), r("mask_exit_duration"), r("mask_exit_status"),
            h("sec_motion_granular", "settings_v2_sec_motion_granular"),
            r("anim_focus"), r("anim_menu"), r("anim_ok"), r("anim_softkey"), r("anim_scroll"),
            r("scroll_bounce")
        )
    )

    /**
     * 8 系统与备份 — Interface Language at index 0, single merged Permissions & System Diagnostics,
     * Backup & Restore, Setup Wizard, cache, reset, guide, about. Obsolete `option_picker_popup`
     * and duplicate `sys_diagnostics` are retired from the UI.
     */
    private val systemBackup: PageDef = PageDef(
        "system_backup", "settings_v2_cat_system_backup",
        listOf(
            h("sec_system_home", "settings_v2_sec_system_home"),
            r("open_lang"),
            r("sys_default_home"), r("open_perms"),
            r("hangup_top_auth"), r("open_hidden"), r("open_wizard"),
            r("advanced_customization"),
            h("sec_backup_data", "settings_v2_sec_backup_data"),
            r("open_backup"), r("open_presets"),
            h("sec_system_cache", "settings_v2_sec_system_cache"),
            r("icon_cache_clear"), r("icon_cache_rebuild"),
            h("sec_backup_reset", "settings_v2_sec_backup_reset"),
            r("undo_settings"), r("reset_all"),
            h("sec_help_guide", "settings_v2_sec_help_guide"),
            r("open_guide"), r("help_weather_credit"),
            h("sec_help_about", "settings_v2_sec_help_about"),
            r("open_about")
        )
    )

    /** Child: per-slot font sizes & presets, opened from 1 外观与主题 via `open_font_sizes`. */
    private val iconsFonts: PageDef = PageDef(
        "icons_fonts", "settings_v2_cat_icons_fonts",
        listOf(
            h("sec_fonts_presets", "settings_v2_sec_fonts_presets"),
            r("font_preset_standard"), r("font_preset_compact"), r("font_preset_large"),
            h("sec_fonts_sizes", "settings_v2_sec_fonts_sizes"),
            r("font.tile"), r("font.drawer"), r("font.softkey"), r("font.menu"), r("font.settings"),
            r("font.badge"), r("font.reveal"), r("font.search"), r("font.detail")
        ),
        parent = "appearance"
    )

    /**
     * Static data pages in display order (root and favorites are stored separately).
     * The legacy * / # two-layer slot sub-pages are intentionally not registered: their
     * Settings entries, sub-pages and app-menu bind entry are hidden and the feature is
     * factory-OFF. Existing group1/group2 prefs remain data-only for .vhlbackup compat.
     */
    val dataPages: List<PageDef> = listOf(
        appearance, motion, layout, drawer, widgets,
        notificationsControls, keys, systemBackup, iconsFonts
    )

    /** # 常用设置 — dynamic rows, with `fav_empty` used when nothing is pinned. */
    val FAVORITES_PAGE: PageDef = PageDef(
        id = FAVORITES_PAGE_ID,
        titleRes = "settings_v2_cat_favorites",
        nodes = listOf(r(FAV_EMPTY_ID)),
        dynamicFavorites = true
    )

    val ALL_PAGES: List<PageDef> = listOf(ROOT_PAGE) + dataPages + listOf(FAVORITES_PAGE)

    private val pageIndex: Map<String, PageDef> = ALL_PAGES.associateBy { it.id }

    fun page(id: String): PageDef? = pageIndex[id]

    /** Pages whose rows can be pinned to # Favorites: all data categories + two-layer sub-pages. */
    val leafPages: List<PageDef> = dataPages

    // ---------------------------------------------------------------------------------
    // Device-type conditional filtering (shared by SettingsScreen and JVM tests)
    // ---------------------------------------------------------------------------------

    /**
     * Visual-only node filter used by the Settings screen:
     *  - ROW nodes are kept only when [rowVisible] returns true;
     *  - a HEADER is kept only when at least one following ROW (before the next HEADER) is
     *    visible, so there is never an orphan header or an empty section group;
     *  - the order of all surviving nodes is unchanged.
     *
     * Focus traversal / digit badges / section-header lookups all run on the already-filtered
     * node list, so their indexes adjust automatically — no caller renumbering is required.
     */
    fun filterVisibleNodes(nodes: List<Node>, rowVisible: (Node) -> Boolean): List<Node> {
        val out = ArrayList<Node>(nodes.size)
        for (i in nodes.indices) {
            val n = nodes[i]
            if (n.kind == Kind.HEADER) {
                var hasVisibleRow = false
                var j = i + 1
                while (j < nodes.size && nodes[j].kind != Kind.HEADER) {
                    if (rowVisible(nodes[j])) { hasVisibleRow = true; break }
                    j++
                }
                if (hasVisibleRow) out += n
            } else if (rowVisible(n)) {
                out += n
            }
        }
        return out
    }

    /**
     * The Settings keys-page filter: combines the Simple/Pro expert-row rule with the single
     * [DeviceTypePolicy] row-visibility matrix. Hidden rows disappear and their empty section
     * headers are dropped; CUSTOM shows every row (SHOW_ALL) without changing any setting.
     */
    fun visibleNodesForDeviceType(
        nodes: List<Node>,
        type: DeviceType,
        caps: DeviceCapabilities = DeviceCapabilities.NONE,
        expertVisible: (String) -> Boolean = { true }
    ): List<Node> = filterVisibleNodes(nodes) { node ->
        expertVisible(node.id) && DeviceTypePolicy.isSettingsRowVisible(node.id, type, caps)
    }

    // ---------------------------------------------------------------------------------
    // Legacy 109-row baseline (frozen before the refactor)
    // ---------------------------------------------------------------------------------
    val LEGACY_IDS: List<String> = listOf(
        "cat_grid", "cat_layer", "cat_focus", "cat_keys", "cat_drawer", "cat_theme", "cat_motion",
        "cat_widgets", "cat_lock", "cat_backup", "cat_sys", "cat_fav", "fav_empty",
        "grid_preset", "grid_cols", "grid_rows", "grid_gap", "grid_margin", "grid_radius",
        "grid_stretch", "grid_lock", "home_preset_clock", "home_preset_app", "home_preset_info",
        "home_preset_minimal", "layer_preset", "bg_opacity", "fg_opacity", "text_shadow", "text_stroke",
        "icon_shadow", "hide_icons", "show_labels", "focus_style", "focus_color", "focus_width",
        "focus_anim", "focus_ms", "focus_reveal", "focus_reveal_pos", "boundary_wrap", "num_badges",
        "num_direct", "num_over12", "move_mode", "sb_swap", "softkey_bar_engine", "softkey_oem_status",
        "softkey_auto_hide_nav", "oem_profile", "softkey_mode", "softkey_hide_def",
        "keys_shortcut_badges", "key_tester", "key_learn_lt", "key_learn_l", "key_learn_rt",
        "key_learn_r", "key_learn_f1", "key_f1_act", "key_f2_act", "key_f3_act", "key_f_strip",
        "key_long_ms", "key_debounce", "key_export", "key_import", "key_reset", "drawer_mode",
        "drawer_icon_size", "drawer_show_badges", "drawer_cols", "drawer_rows", "drawer_sort",
        "drawer_cn_mode", "drawer_jp_mode", "drawer_digits", "open_theme", "open_icons", "open_fonts",
        "font_preset_compact", "font_preset_large", "open_motion", "low_perf", "master_no_anim",
        "anim_focus", "anim_menu", "anim_ok", "anim_softkey", "anim_scroll", "open_cc", "open_clock",
        "open_cal", "open_wx", "open_alarm", "lock_enable", "lock_mode", "lock_flip",
        "open_lock_style", "open_wizard", "open_backup", "open_presets", "undo_settings", "reset_all",
        "open_perms", "open_hidden", "open_lang", "open_guide", "open_about"
    )

    /** Old root page rows: their page content moved to the 12 categories (mapping recorded below). */
    val LEGACY_ROOT_IDS: Set<String> = setOf(
        "cat_grid", "cat_layer", "cat_focus", "cat_keys", "cat_drawer", "cat_theme", "cat_motion",
        "cat_widgets", "cat_lock", "cat_backup", "cat_sys", "cat_fav"
    )

    val LEGACY_ROOT_MAPPING: Map<String, String> = linkedMapOf(
        "cat_grid" to "layout",
        "cat_layer" to "widgets",
        "cat_focus" to "widgets",
        "cat_keys" to "keys",
        "cat_drawer" to "drawer",
        "cat_theme" to "appearance",
        "cat_motion" to "motion",
        "cat_widgets" to "widgets",
        "cat_lock" to "notifications_controls",
        "cat_backup" to "system_backup",
        "cat_sys" to "system_backup",
        "cat_fav" to "favorites"
    )

    /** The only rows the task authorises removing (F1-F3 shortcut configuration). */
    val REMOVED_IDS: Set<String> = linkedSetOf(
        "key_learn_f1", "key_f1_act", "key_f2_act", "key_f3_act", "key_f_strip"
    )

    /** Every old non-root row that must stay reachable (109 - 12 root rows - 5 removed = 92). */
    val LEGACY_LEAF_IDS: List<String> = LEGACY_IDS.filter { it !in LEGACY_ROOT_IDS && it !in REMOVED_IDS }

    /** New rows required by the 8-category Settings structure (must all exist in the tree). */
    val REQUIRED_NEW_IDS: List<String> = listOf(
        "root_appearance", "root_motion", "root_layout", "root_widgets", "root_drawer",
        "root_keys", "root_notifications_controls", "root_system_backup",
        "status_bar_icon_mode", "open_font_sizes", "drawer_follow_home_corner", "drawer_tile_corner",
        "advanced_customization", "icon_cache_clear", "icon_cache_rebuild",
        "ui_backdrop_mode", "ui_backdrop_blur", "ui_backdrop_text_color", "ui_screen_orientation",
        "cc_shortcut_hints",
        "theme_style", "theme_dark", "app_theme_dark", "theme_accent", "theme_wall", "theme_wall_color", "theme_wall_dim", "window_radius",
        "softkey_auto_hide_idle", "num_badge_style", "music_cover_radius",
        "icon_pack", "icon_uniform", "icon_shape", "icon_corner",
        "screen_corner_enabled", "screen_corner_radius",
        "theme_wall_blur", "theme_wall_blur_radius", "theme_wall_reset",
        "theme_wall_system_picker", "theme_restore_current", "grid_aspect",
        "home_scroll_direction", "drawer_scroll_direction",
        "drawer_backdrop_opacity", "drawer_backdrop_blur", "drawer_backdrop_blur_radius",
        "drawer_backdrop_color_mode", "drawer_backdrop_custom_color",
        "panel_open_style", "panel_close_style", "nonhome_open_anim", "nonhome_close_anim",
        "drawer_open_style", "drawer_close_style",
        "home_mask_icon_size", "drawer_mask_icon_size", "mask_exit_style", "mask_exit_duration", "mask_exit_status",
        "hangup_top_mode", "hangup_top_auth",
        "call_key_action",
        "notif_panel", "notif_panel_status",
        "gap_linked", "gap_x", "gap_y", "margin_left", "margin_right", "margin_top", "margin_bottom",
        "status_bar_hide",
        "board_bounce", "focus_opacity", "focus_radius", "focus_scale", "focus_shadow",
        "focus_text_color", "drawer_hidden_apps", "drawer_open_anim", "drawer_close_anim",
        "drawer_hide_hint", "scroll_bounce",
        "font_preset_standard", "softkey_style", "softkey_height", "softkey_bg_opacity",
        "softkey_font_size", "softkey_bg_color", "softkey_bold_center", "softkey_divider",
        "key_learn_guided", "key_learn_clear", "key_double_ms", "key_repeat_init", "key_repeat_rate",
        "key_repeat_accel", "key_sound", "key_vibrate", "key_default_left", "key_default_right",
        "num_badge_pos", "num_badge_size", "num_badge_alpha", "num_multi_any", "num_home_name_pick",
        "sys_default_home", "help_weather_credit", "device_type",
        "touchpad_enabled", "touchpad_scope", "touchpad_sensitivity", "touchpad_invert_vertical",
        "touchpad_invert_horizontal", "qwerty_shortcuts", "drawer_type_search",
        "home_text_color", "theme_backdrop_tone", "drawer_text_color"
    )

    // ---------------------------------------------------------------------------------
    // Enum / value label resource keys (all live in 14-language garaho_settings_v2.xml)
    // ---------------------------------------------------------------------------------
    val FOCUS_VISUAL_STYLE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_fvs_solid_fill",
        "settings_v2_fvs_translucent_fill",
        "settings_v2_fvs_single_border",
        "settings_v2_fvs_double_border",
        "settings_v2_fvs_brightness_shift",
        "settings_v2_fvs_slight_scale",
        "settings_v2_fvs_elevation_shadow",
        "settings_v2_fvs_fill_and_border"
    )

    val FOCUS_MOVE_ANIM_LABEL_KEYS: List<String> = listOf(
        "settings_v2_fma_none",
        "settings_v2_fma_fade",
        "settings_v2_fma_glide",
        "settings_v2_fma_spring_glide",
        "settings_v2_fma_scale_switch",
        "settings_v2_fma_glide_and_scale"
    )

    val FOCUS_REVEAL_PLACEMENT_LABEL_KEYS: List<String> = listOf(
        "settings_v2_frp_inside_tile",
        "settings_v2_frp_below_tile",
        "settings_v2_frp_above_softkey"
    )

    val LARGE_GRID_NUMERIC_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_lgn_first_12_cells",
        "settings_v2_lgn_paged_3x4_zone",
        "settings_v2_lgn_fixed_bindings"
    )

    val MOVE_PLACEMENT_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_mpm_swap",
        "settings_v2_mpm_displace",
        "settings_v2_mpm_empty_only"
    )

    val OEM_PROFILE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_oem_kyocera",
        "settings_v2_oem_sharp",
        "settings_v2_oem_fujitsu",
        "settings_v2_oem_generic"
    )

    val SOFTKEY_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_smm_dual",
        "settings_v2_smm_quad",
        "settings_v2_smm_hidden"
    )

    val SOFTKEY_DISPLAY_STYLE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_sds_text_only",
        "settings_v2_sds_icon_only",
        "settings_v2_sds_icon_and_text"
    )

    val THEME_LABEL_KEYS: List<String> = listOf(
        "settings_v2_theme_flat",
        "settings_v2_theme_neo",
        "settings_v2_theme_glass",
        "settings_v2_theme_modern"
    )

    val DARK_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_dark_system",
        "settings_v2_dark_light",
        "settings_v2_dark_dark",
        "settings_v2_dark_light_grey"
    )

    val SHORTCUT_BADGE_STYLE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_badge_style_blue",
        "settings_v2_badge_style_grey",
        "settings_v2_badge_style_black",
        "settings_v2_badge_style_orange"
    )

    val WALL_SOURCE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_wall_solid",
        "settings_v2_wall_system",
        "settings_v2_wall_image"
    )
    val STATUS_BAR_ICON_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_status_auto", "settings_v2_status_dark", "settings_v2_status_light"
    )

    val ICON_SHAPE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_icon_shape_circle",
        "settings_v2_icon_shape_square",
        "settings_v2_icon_shape_squircle",
        "settings_v2_icon_shape_continuous",
        "settings_v2_icon_shape_custom"
    )


    /** App drawer backdrop colour mode: 0 follow theme / 1 light preset / 2 dark preset / 3 custom. */
    val DRAWER_BACKDROP_COLOR_MODE_LABEL_KEYS: List<String> = listOf(
        "settings_v2_bdm_follow",
        "settings_v2_bdm_light",
        "settings_v2_bdm_dark",
        "settings_v2_bdm_custom"
    )

    /** Grid aspect mode: 0 square 1:1 (default) / 1 fit viewport (legacy full-bleed). */
    val GRID_ASPECT_LABEL_KEYS: List<String> = listOf(
        "settings_v2_aspect_square",
        "settings_v2_aspect_fit"
    )

    /** KeyAction built-in string ids -> localized label keys. */
    val KEY_ACTION_LABEL_KEYS: Map<String, String> = linkedMapOf(
        KeyAction.NONE to "settings_v2_ka_none",
        KeyAction.OPEN_DRAWER to "settings_v2_ka_open_drawer",
        KeyAction.OPEN_SETTINGS to "settings_v2_ka_open_settings",
        KeyAction.CONTROL_CENTER to "settings_v2_ka_control_center",
        KeyAction.MUSIC_CONTROL to "settings_v2_ka_music_control",
        KeyAction.NOTIFICATIONS to "settings_v2_ka_notifications",
        KeyAction.DESKTOP_EDIT to "settings_v2_ka_desktop_edit",
        KeyAction.CONTACTS to "settings_v2_ka_contacts",
        KeyAction.CALL_LOG to "settings_v2_ka_call_log",
        KeyAction.MAIL to "settings_v2_ka_mail",
        KeyAction.CAMERA to "settings_v2_ka_camera",
        KeyAction.WEATHER to "settings_v2_ka_weather",
        KeyAction.LOCK_SCREEN to "settings_v2_ka_lock_screen",
        KeyAction.SEARCH to "settings_v2_ka_search"
    )

    const val KEY_ACTION_APP_KEY = "settings_v2_ka_app"
    const val KEY_ACTION_CUSTOM_KEY = "settings_v2_ka_custom"

    fun keyActionLabelKey(action: String): String = when {
        action in KEY_ACTION_LABEL_KEYS -> KEY_ACTION_LABEL_KEYS.getValue(action)
        action.startsWith(KeyAction.APP_PREFIX) -> KEY_ACTION_APP_KEY
        else -> KEY_ACTION_CUSTOM_KEY
    }

    fun enumLabelKey(keys: List<String>, ordinal: Int): String =
        keys.getOrElse(ordinal) { keys.lastOrNull() ?: "settings_v2_custom" }

    /**
     * Labels for the full keyboard & touchpad rows. They live in the separate 14-language
     * `garaho_touchpad.xml`, which is why they are kept out of [ALL_LABEL_KEYS] (whose keys
     * are all `settings_v2_*`); the touchpad wiring test guards their 14-locale parity.
     */
    val TOUCHPAD_SCOPE_LABEL_KEYS: List<String> = listOf(
        "touchpad_scope_home",
        "touchpad_scope_home_drawer",
        "touchpad_scope_global"
    )

    val TOUCHPAD_SENSITIVITY_LABEL_KEYS: List<String> = listOf(
        "touchpad_sensitivity_low",
        "touchpad_sensitivity_medium",
        "touchpad_sensitivity_high"
    )

    /** All resource keys the model itself contributes; used by the 14-language parity tests. */
    val ALL_LABEL_KEYS: List<String>
        get() = FOCUS_VISUAL_STYLE_LABEL_KEYS + FOCUS_MOVE_ANIM_LABEL_KEYS +
            FOCUS_REVEAL_PLACEMENT_LABEL_KEYS + LARGE_GRID_NUMERIC_MODE_LABEL_KEYS +
            MOVE_PLACEMENT_MODE_LABEL_KEYS + OEM_PROFILE_LABEL_KEYS + SOFTKEY_MODE_LABEL_KEYS +
            SOFTKEY_DISPLAY_STYLE_LABEL_KEYS + THEME_LABEL_KEYS + DARK_MODE_LABEL_KEYS +
            SHORTCUT_BADGE_STYLE_LABEL_KEYS +
            WALL_SOURCE_LABEL_KEYS + STATUS_BAR_ICON_MODE_LABEL_KEYS + ICON_SHAPE_LABEL_KEYS +
            DRAWER_BACKDROP_COLOR_MODE_LABEL_KEYS + GRID_ASPECT_LABEL_KEYS +
            KEY_ACTION_LABEL_KEYS.values + KEY_ACTION_APP_KEY + KEY_ACTION_CUSTOM_KEY +
            TextColorPolicy.HOME_MODE_LABEL_KEYS + TextColorPolicy.DRAWER_ONLY_LABEL_KEYS +
            BackdropScrimPolicy.MODE_LABEL_KEYS

    // ---------------------------------------------------------------------------------
    // Navigation helpers (pure; shared by the screen and the JVM tests)
    // ---------------------------------------------------------------------------------
    fun isFocusable(kind: Kind): Boolean = kind == Kind.ROW

    fun kindsOf(nodes: List<Node>): List<Kind> = nodes.map { it.kind }

    fun focusableIndices(kinds: List<Kind>): List<Int> =
        kinds.indices.filter { kinds[it] == Kind.ROW }

    fun focusableCount(kinds: List<Kind>): Int = kinds.count { it == Kind.ROW }

    fun firstFocusable(kinds: List<Kind>): Int = kinds.indexOfFirst { it == Kind.ROW }

    fun lastFocusable(kinds: List<Kind>): Int = kinds.indexOfLast { it == Kind.ROW }

    /** Ordinal of [nodeIndex] among focusable rows, or -1 when it is a section header. */
    fun focusablePosition(kinds: List<Kind>, nodeIndex: Int): Int {
        if (nodeIndex !in kinds.indices || kinds[nodeIndex] != Kind.ROW) return -1
        var pos = 0
        for (i in 0 until nodeIndex) if (kinds[i] == Kind.ROW) pos++
        return pos
    }

    /** Node index of the [pos]-th focusable row, or -1 when out of range. */
    fun nodeAtFocusablePos(kinds: List<Kind>, pos: Int): Int {
        if (pos < 0) return -1
        var seen = 0
        for (i in kinds.indices) {
            if (kinds[i] == Kind.ROW) {
                if (seen == pos) return i
                seen++
            }
        }
        return -1
    }

    /**
     * Move focus by [dir] (+1 down / -1 up), **wrapping** around the ends so the complete
     * 0..lastIndex range is traversable without ever stopping on a section header.
     * Returns -1 only when the page has no focusable rows.
     */
    fun moveFocus(kinds: List<Kind>, fromNode: Int, dir: Int): Int {
        val rows = focusableIndices(kinds)
        if (rows.isEmpty()) return -1
        val pos = rows.indexOf(fromNode)
        if (pos < 0) return if (dir >= 0) rows.first() else rows.last()
        val size = rows.size
        return rows[((pos + dir) % size + size) % size]
    }

    /**
     * 1..9 direct select within the current page. Numbering restarts every 9 focusable rows:
     * badge = (focusablePosition % 9) + 1. Headers are skipped and out-of-range digits return -1.
     * Returns the node index of the target row, or -1 when nothing should happen.
     */
    fun digitSelect(kinds: List<Kind>, fromNode: Int, digit: Int): Int {
        if (digit !in 1..9) return -1
        val rows = focusableIndices(kinds)
        if (rows.isEmpty()) return -1
        val pos = rows.indexOf(fromNode).let { if (it < 0) 0 else it }
        val targetPos = (pos / 9) * 9 + (digit - 1)
        return if (targetPos in rows.indices) rows[targetPos] else -1
    }

    /** Index of the nearest section header above [nodeIndex], or -1 when the page has none above. */
    fun sectionHeaderIndex(kinds: List<Kind>, nodeIndex: Int): Int {
        for (i in minOf(nodeIndex, kinds.size) - 1 downTo 0) {
            if (kinds[i] == Kind.HEADER) return i
        }
        return -1
    }

    /** Badge shown next to the row at [nodeIndex]: its 1..9 direct-select digit. */
    fun rowDigitBadge(kinds: List<Kind>, nodeIndex: Int): String {
        val pos = focusablePosition(kinds, nodeIndex)
        return if (pos < 0) "" else ((pos % 9) + 1).toString()
    }

    /** Root digit key ('1'..'8') -> index in [ROOTS], or -1. */
    fun rootIndexForKey(key: Char): Int = when (key) {
        in '1'..'8' -> key - '1'
        else -> -1
    }

    fun rootIndexForKey(key: String): Int = if (key.length == 1) rootIndexForKey(key[0]) else -1

    /** Target page id for a root shortcut key, or null when the key is not a root key. */
    fun rootPageForKey(key: Char): String? = rootIndexForKey(key).let { if (it >= 0) ROOTS[it].pageId else null }

    fun rootKeyForRowId(rootRowId: String): String? = ROOTS.firstOrNull { it.rootRowId == rootRowId }?.key

    fun rootEntryForRowId(rootRowId: String): RootEntry? = ROOTS.firstOrNull { it.rootRowId == rootRowId }

    /** Page id opened by `*` (Help & About) / `#` (Favorites) from any non-root page. */
    /** `*` jumps to System & Backup; `#` opens Favorites (both are non-root shortcuts). */
    fun starJumpPage(): String = "system_backup"
    fun poundJumpPage(): String = FAVORITES_PAGE_ID

    /** Root category index (0..11) for a page id, following the parent chain for sub-pages. */
    fun categoryIndexOfPage(pageId: String): Int {
        var id: String? = pageId
        val seen = hashSetOf<String>()
        while (id != null && seen.add(id)) {
            val idx = ROOTS.indexOfFirst { it.pageId == id }
            if (idx >= 0) return idx
            id = page(id)?.parent
        }
        return -1
    }

    /** All row-bearing pages the Favorites mirror draws from, in canonical order. */
    fun allPinnableNodes(): List<Node> = leafPages.flatMap { p -> p.nodes.filter { it.kind == Kind.ROW } }

    fun allDataNodes(): List<Node> = ROOT_PAGE.nodes + dataPages.flatMap { it.nodes }

    // ---------------------------------------------------------------------------------
    // SharedPreferences readers / writers exercised by the screen (JVM-testable)
    // ---------------------------------------------------------------------------------

    // --- Appearance: material theme / dark mode / accent / wallpaper / window radius ---
    const val KEY_THEME = "visual.theme"
    const val KEY_DARK_MODE = "visual.darkMode"
    const val KEY_APP_DARK_MODE = "visual.appDarkMode"
    /** App-UI accent (MD2 `UiAccent` palette); independent from the Home/Drawer tile accent. */
    const val KEY_ACCENT = "ui.accent"
    /** Paired dark-surface App-UI accent mirror (MD2 dual Light/Dark presets, `UiAccent`). */
    const val KEY_ACCENT_DARK = "ui.accentDark"
    /**
     * Legacy shared accent key, now owned exclusively by the Home / App Drawer / Focus Frame
     * tile accent (`Material.accent`). Its historical default is [DEFAULT_VISUAL_ACCENT].
     */
    const val KEY_VISUAL_ACCENT = "visual.accent"
    /** Legacy MD2 dark mirror from before the accent split; kept for backup compatibility only. */
    const val KEY_VISUAL_ACCENT_DARK = "visual.accentDark"
    const val DEFAULT_VISUAL_ACCENT: Int = FactoryDefaults.ACCENT_COLOR
    const val KEY_WALL = "visual.wall"
    const val KEY_WALL_BASE = "visual.base"
    const val DEFAULT_WALL_BASE: Int = 0xFFDDDDDD.toInt()
    const val KEY_ICON_PACK = "visual.pack"
    const val KEY_ICON_UNIFORM = "visual.uniform"
    const val KEY_ICON_SHAPE = "visual.shape"
    const val KEY_ICON_CORNER = "visual.corner"
    const val ICON_SHAPE_MIN = 0
    const val ICON_SHAPE_MAX = 4
    const val ICON_CORNER_MIN = 0
    const val ICON_CORNER_MAX = 50
    const val ICON_CORNER_DEFAULT = 30
    const val KEY_DYNAMIC_WALL = "visual.dynamicWall"
    const val KEY_DARK_DYNAMIC_MODE = "visual.dynamicMode"
    const val KEY_WALL_DIM = "visual.wallDim"
    const val KEY_BLUR = "visual.blur"
    const val KEY_BLUR_RADIUS = "visual.blurRadius"
    const val KEY_STATUS_BAR_HIDE = "status"
    const val KEY_STATUS_BAR_ICON_MODE = "statusBarIconMode"
    /** Legacy opt-in opaque page-colour compatibility bar (only for OEM white-only status icons). */
    const val KEY_PSEUDO_IMMERSIVE_BAR = "statusBarPseudoImmersive"
    /** Legacy soft OEM-style gradient shadow behind light native status-bar glyphs. */
    const val KEY_STATUS_BAR_SHADOW = "statusBarShadow"
    /** Freely selectable status-bar style: 0 true immersive, 1 shadow, 2 pseudo, 3 custom colour. */
    const val KEY_STATUS_BAR_STYLE = "statusBarStyle"
    const val KEY_STATUS_BAR_FOLLOW_DESKTOP = "statusBarFollowDesktop"
    const val KEY_STATUS_BAR_CUSTOM_COLOR = "statusBarCustomColor"
    const val STATUS_BAR_IMMERSIVE = 0
    const val STATUS_BAR_SHADOW = 1
    const val STATUS_BAR_PSEUDO = 2
    const val STATUS_BAR_CUSTOM = 3
    const val STATUS_BAR_STYLE_DEFAULT = STATUS_BAR_SHADOW
    const val STATUS_BAR_COLOR_DEFAULT = 0xFF1A73E8.toInt()
    const val KEY_ADVANCED_CUSTOMIZATION = "advancedCustomizationEnabled"
    const val KEY_OPTION_PICKER_POPUP = "optionPickerPopupEnabled"
    const val STATUS_MIN = 0
    const val STATUS_MAX = 2
    const val STATUS_DEFAULT = 0
    val EXPERT_ROW_IDS: Set<String> = setOf(
        "mask_exit_duration", "focus_ms", "key_long_ms", "key_debounce", "key_double_ms",
        "key_repeat_init", "key_repeat_rate", "key_repeat_accel"
    )

    const val THEME_MIN = 0
    const val THEME_MAX = 4
    /** Actual selectable theme ids in display order; legacy DYNAMIC (3) is never selectable. */
    val THEME_VALUES: List<Int> = listOf(0, 1, 2, 4)
    const val DARK_MIN = 0
    const val DARK_MAX = 3
    const val DARK_HOME_DEFAULT = zes.grh.core.theme.ThemePolarity.DEFAULT_HOME_POLARITY
    const val DARK_APP_DEFAULT = zes.grh.core.theme.ThemePolarity.DEFAULT_APP_UI_POLARITY
    const val KEY_MUSIC_COVER_RADIUS = "controls.coverRadius"
    const val MUSIC_COVER_RADIUS_MIN = 0
    const val MUSIC_COVER_RADIUS_MAX = 50
    const val MUSIC_COVER_RADIUS_DEFAULT = 0
    const val WALL_MIN = 0
    const val WALL_MAX = 2
    const val WALL_DEFAULT = 0
    const val WALL_DIM_MIN = 0
    const val WALL_DIM_MAX = 100
    const val WALL_DIM_STEP = 5
    const val BLUR_RADIUS_MIN = 0
    const val BLUR_RADIUS_MAX = 64
    const val BLUR_RADIUS_DEFAULT = 18

    /**
     * MD2 App-UI accent presets: eight dual Light/Dark pairs owned by `core/theme/UiAccent`.
     * [ACCENT_PALETTE] mirrors the Light members, [ACCENT_DARK_PALETTE] the Dark members used
     * on dark surfaces. These edit `ui.accent` / `ui.accentDark`; the Home/Drawer tile accent
     * (`visual.accent`, `Material.accents`) is a separate legacy palette and is never touched.
     */
    val ACCENT_PALETTE: IntArray = UiAccent.lightColors
    val ACCENT_DARK_PALETTE: IntArray = UiAccent.darkColors
    val ACCENT_NAME_KEYS: List<String> = UiAccent.nameKeys
    const val DEFAULT_ACCENT: Int = UiAccent.DEFAULT_LIGHT
    const val DEFAULT_ACCENT_DARK: Int = UiAccent.DEFAULT_DARK

    fun statusBarIconMode(p: SharedPreferences): Int = StatusBarIconPolicy.mode(p)

    fun setStatusBarIconMode(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(STATUS_MIN, STATUS_MAX)
        p.edit().putInt(KEY_STATUS_BAR_ICON_MODE, v).apply()
        return v
    }

    fun nextStatusBarIconMode(p: SharedPreferences, dir: Int): Int {
        val n = STATUS_MAX - STATUS_MIN + 1
        return setStatusBarIconMode(p, STATUS_MIN + (((statusBarIconMode(p) - STATUS_MIN) + dir) % n + n) % n)
    }

    /** Explicit saved style; absent -> migrate the earlier pseudo/shadow flags. */
    fun statusBarStyle(p: SharedPreferences): Int {
        val raw = if (p.contains(KEY_STATUS_BAR_STYLE)) p.getInt(KEY_STATUS_BAR_STYLE, STATUS_BAR_STYLE_DEFAULT)
        else when {
            p.getBoolean(KEY_PSEUDO_IMMERSIVE_BAR, false) -> STATUS_BAR_PSEUDO
            p.getBoolean(KEY_STATUS_BAR_SHADOW, true) -> STATUS_BAR_SHADOW
            else -> STATUS_BAR_IMMERSIVE
        }
        return raw.coerceIn(STATUS_BAR_IMMERSIVE, STATUS_BAR_CUSTOM)
    }

    fun setStatusBarStyle(p: SharedPreferences, style: Int): Int {
        val v = style.coerceIn(STATUS_BAR_IMMERSIVE, STATUS_BAR_CUSTOM)
        p.edit().putInt(KEY_STATUS_BAR_STYLE, v)
            .putBoolean(KEY_PSEUDO_IMMERSIVE_BAR, v == STATUS_BAR_PSEUDO)
            .putBoolean(KEY_STATUS_BAR_SHADOW, v != STATUS_BAR_IMMERSIVE)
            .apply()
        return v
    }

    fun nextStatusBarStyle(p: SharedPreferences, dir: Int): Int {
        val n = STATUS_BAR_CUSTOM + 1
        return setStatusBarStyle(p, ((statusBarStyle(p) + dir) % n + n) % n)
    }

    fun statusBarFollowDesktop(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_STATUS_BAR_FOLLOW_DESKTOP, true)

    fun setStatusBarFollowDesktop(p: SharedPreferences, follow: Boolean): Boolean {
        p.edit().putBoolean(KEY_STATUS_BAR_FOLLOW_DESKTOP, follow).apply()
        return follow
    }

    fun statusBarCustomColor(p: SharedPreferences): Int =
        p.getInt(KEY_STATUS_BAR_CUSTOM_COLOR, STATUS_BAR_COLOR_DEFAULT)

    fun setStatusBarCustomColor(p: SharedPreferences, color: Int): Int {
        p.edit().putInt(KEY_STATUS_BAR_CUSTOM_COLOR, color or 0xFF000000.toInt()).apply()
        return color
    }

    // Compatibility shims for earlier call sites/tests: derived from the single style value.
    fun pseudoImmersiveEnabled(p: SharedPreferences): Boolean = statusBarStyle(p) == STATUS_BAR_PSEUDO
    fun statusBarShadowEnabled(p: SharedPreferences): Boolean = statusBarStyle(p) != STATUS_BAR_IMMERSIVE
    fun setPseudoImmersive(p: SharedPreferences, enabled: Boolean): Boolean {
        if (enabled) setStatusBarStyle(p, STATUS_BAR_PSEUDO)
        else if (statusBarStyle(p) == STATUS_BAR_PSEUDO) setStatusBarStyle(p, STATUS_BAR_SHADOW)
        return enabled
    }
    fun setStatusBarShadow(p: SharedPreferences, enabled: Boolean): Boolean {
        if (enabled) { if (statusBarStyle(p) == STATUS_BAR_IMMERSIVE) setStatusBarStyle(p, STATUS_BAR_SHADOW) }
        else if (statusBarStyle(p) == STATUS_BAR_SHADOW) setStatusBarStyle(p, STATUS_BAR_IMMERSIVE)
        return enabled
    }

    fun advancedCustomizationEnabled(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_ADVANCED_CUSTOMIZATION, false)

    fun setAdvancedCustomizationEnabled(p: SharedPreferences, enabled: Boolean): Boolean {
        p.edit().putBoolean(KEY_ADVANCED_CUSTOMIZATION, enabled).apply()
        return enabled
    }

    fun optionPickerPopupEnabled(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_OPTION_PICKER_POPUP, true)

    fun setOptionPickerPopupEnabled(p: SharedPreferences, enabled: Boolean): Boolean {
        p.edit().putBoolean(KEY_OPTION_PICKER_POPUP, enabled).apply()
        return enabled
    }

    /** Simple Default hides millisecond-level expert rows; Custom Pro reveals all. */
    fun isExpertRowVisible(p: SharedPreferences, id: String): Boolean {
        if (id == "ui_backdrop_blur" || id == "ui_backdrop_text_color") {
            return zes.grh.core.theme.InternalBackdropPolicy.isFollowHome(p) ||
                DeviceTypePolicy.read(p).isCustom
        }
        return id !in EXPERT_ROW_IDS || advancedCustomizationEnabled(p)
    }

    fun theme(p: SharedPreferences): Int {
        ThemePolicy.migrateLegacyStandardMode(p)
        // Only 0/1/2/4 are valid; legacy Dynamic 3 and unknown values fall back to Flat.
        return ThemePolicy.normalizeTheme(p.getInt(KEY_THEME, 0))
    }

    fun setTheme(p: SharedPreferences, value: Int): Int {
        val v = if (value in THEME_VALUES) value else 0
        p.edit().putInt(KEY_THEME, v).apply()
        return v
    }

    fun nextTheme(p: SharedPreferences, dir: Int): Int {
        val cur = theme(p)
        val idx = THEME_VALUES.indexOf(cur).let { if (it < 0) 0 else it }
        val next = THEME_VALUES[((idx + dir) % THEME_VALUES.size + THEME_VALUES.size) % THEME_VALUES.size]
        setTheme(p, next)
        runCatching { ThemeStateGuard.switchTheme(p, FocusAndLayerConfig(p), cur, next) }
        return next
    }

    fun darkMode(p: SharedPreferences): Int = p.getInt(KEY_DARK_MODE, DARK_HOME_DEFAULT).coerceIn(DARK_MIN, DARK_MAX)

    fun setDarkMode(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(DARK_MIN, DARK_MAX)
        p.edit().putInt(KEY_DARK_MODE, v).apply()
        return v
    }

    fun nextDarkMode(p: SharedPreferences, dir: Int): Int {
        val n = DARK_MAX - DARK_MIN + 1
        return setDarkMode(p, DARK_MIN + (((darkMode(p) - DARK_MIN) + dir) % n + n) % n)
    }

    /** Independent App UI polarity (`visual.appDarkMode`, default Light = 1) for Settings/Dialogs/Editors. */
    fun appDarkMode(p: SharedPreferences): Int = p.getInt(KEY_APP_DARK_MODE, DARK_APP_DEFAULT).coerceIn(DARK_MIN, DARK_MAX)

    fun setAppDarkMode(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(DARK_MIN, DARK_MAX)
        p.edit().putInt(KEY_APP_DARK_MODE, v).apply()
        return v
    }

    fun nextAppDarkMode(p: SharedPreferences, dir: Int): Int {
        val n = DARK_MAX - DARK_MIN + 1
        return setAppDarkMode(p, DARK_MIN + (((appDarkMode(p) - DARK_MIN) + dir) % n + n) % n)
    }

    fun musicCoverRadius(p: SharedPreferences): Int =
        p.getInt(KEY_MUSIC_COVER_RADIUS, MUSIC_COVER_RADIUS_DEFAULT)
            .coerceIn(MUSIC_COVER_RADIUS_MIN, MUSIC_COVER_RADIUS_MAX)

    fun setMusicCoverRadius(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(MUSIC_COVER_RADIUS_MIN, MUSIC_COVER_RADIUS_MAX)
        p.edit().putInt(KEY_MUSIC_COVER_RADIUS, v).apply()
        return v
    }

    fun accent(p: SharedPreferences): Int = UiAccent.light(p)

    fun setAccent(p: SharedPreferences, color: Int): Int {
        return UiAccent.setAccent(p, color)
    }

    fun accentPaletteIndex(color: Int): Int =
        ACCENT_PALETTE.indexOfFirst { (it and 0xFFFFFF) == (color and 0xFFFFFF) }

    /** Selected preset index (0..7), or -1 when the stored Light accent is a custom colour. */
    fun accentPresetIndex(p: SharedPreferences): Int = UiAccent.selectedPreset(p)

    /** Localized preset name key for the current selection (`settings_v2_custom` when custom). */
    fun accentNameKey(p: SharedPreferences): String = UiAccent.nameKey(p)

    /** Stored/authored Dark member for the current selection (paired Light/Dark preset or derived). */
    fun accentDark(p: SharedPreferences): Int = UiAccent.effective(p, dark = true)

    /** Effective accent for an explicit polarity: Light value in light UI, Dark value in dark UI. */
    fun accentFor(p: SharedPreferences, dark: Boolean): Int = UiAccent.effective(p, dark)

    fun nextAccent(p: SharedPreferences, dir: Int): Int {
        return UiAccent.next(p, dir)
    }

    fun accentHex(color: Int): String = String.format(java.util.Locale.ROOT, "#%06X", color and 0xFFFFFF)

    /**
     * Home / App Drawer / Focus Frame tile accent (`visual.accent`), independent from the
     * App-UI accent above. Defaults to the historical Steel Blue `#5482B8`.
     */
    fun visualAccent(p: SharedPreferences): Int =
        p.getInt(KEY_VISUAL_ACCENT, DEFAULT_VISUAL_ACCENT) or 0xFF000000.toInt()

    fun wallSource(p: SharedPreferences): Int = p.getInt(KEY_WALL, WALL_DEFAULT).coerceIn(WALL_MIN, WALL_MAX)

    fun wallBaseColor(p: SharedPreferences): Int = p.getInt(KEY_WALL_BASE, DEFAULT_WALL_BASE) or 0xFF000000.toInt()

    fun setWallBaseColor(p: SharedPreferences, color: Int): Int {
        val c = color or 0xFF000000.toInt()
        p.edit().putInt(KEY_WALL_BASE, c).apply()
        return c
    }

    fun iconPack(p: SharedPreferences): String = p.getString(KEY_ICON_PACK, "").orEmpty()

    fun setIconPack(p: SharedPreferences, pkg: String) {
        p.edit().putString(KEY_ICON_PACK, pkg).apply()
    }

    fun iconUniform(p: SharedPreferences): Boolean = p.getBoolean(KEY_ICON_UNIFORM, false)

    fun setIconUniform(p: SharedPreferences, enabled: Boolean): Boolean {
        p.edit().putBoolean(KEY_ICON_UNIFORM, enabled).apply()
        return enabled
    }

    fun iconShape(p: SharedPreferences): Int = p.getInt(KEY_ICON_SHAPE, 0).coerceIn(ICON_SHAPE_MIN, ICON_SHAPE_MAX)

    fun setIconShape(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(ICON_SHAPE_MIN, ICON_SHAPE_MAX)
        p.edit().putInt(KEY_ICON_SHAPE, v).apply()
        return v
    }

    fun nextIconShape(p: SharedPreferences, dir: Int): Int {
        val n = ICON_SHAPE_MAX - ICON_SHAPE_MIN + 1
        return setIconShape(p, ICON_SHAPE_MIN + (((iconShape(p) - ICON_SHAPE_MIN) + dir) % n + n) % n)
    }

    fun iconCorner(p: SharedPreferences): Int = p.getInt(KEY_ICON_CORNER, ICON_CORNER_DEFAULT).coerceIn(ICON_CORNER_MIN, ICON_CORNER_MAX)

    fun setIconCorner(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(ICON_CORNER_MIN, ICON_CORNER_MAX)
        p.edit().putInt(KEY_ICON_CORNER, v).apply()
        return v
    }

    /** Writes `visual.wall` and its dynamic-theme mirror `visual.dynamicWall` together. */
    fun setWallSource(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(WALL_MIN, WALL_MAX)
        p.edit().putInt(KEY_WALL, v).putInt(KEY_DYNAMIC_WALL, v).apply()
        return v
    }

    fun nextWallSource(p: SharedPreferences, dir: Int): Int {
        val n = WALL_MAX - WALL_MIN + 1
        return setWallSource(p, WALL_MIN + (((wallSource(p) - WALL_MIN) + dir) % n + n) % n)
    }

    fun wallDim(p: SharedPreferences): Int = p.getInt(KEY_WALL_DIM, 0).coerceIn(WALL_DIM_MIN, WALL_DIM_MAX)

    fun setWallDim(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(WALL_DIM_MIN, WALL_DIM_MAX)
        p.edit().putInt(KEY_WALL_DIM, v).apply()
        return v
    }

    /** Restore the "system current wallpaper" wallpaper source on both the normal and dynamic keys. */
    fun resetWallpaperToSystem(p: SharedPreferences) {
        // Explicit "restore system wallpaper" action always selects source 1 (not Flat's default 0).
        p.edit().putInt(KEY_WALL, 1).putInt(KEY_DYNAMIC_WALL, 1).apply()
    }

    fun wallBlur(p: SharedPreferences): Boolean = p.getBoolean(KEY_BLUR, true)

    fun setWallBlur(p: SharedPreferences, value: Boolean): Boolean {
        p.edit().putBoolean(KEY_BLUR, value).apply()
        return value
    }

    fun wallBlurRadius(p: SharedPreferences): Int =
        p.getInt(KEY_BLUR_RADIUS, BLUR_RADIUS_DEFAULT).coerceIn(BLUR_RADIUS_MIN, BLUR_RADIUS_MAX)

    fun setWallBlurRadius(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(BLUR_RADIUS_MIN, BLUR_RADIUS_MAX)
        p.edit().putInt(KEY_BLUR_RADIUS, v).apply()
        return v
    }

    /** `status` pref: true hides the top system status bar (legacy `status` key, default shown). */
    fun statusBarHidden(p: SharedPreferences): Boolean = p.getBoolean(KEY_STATUS_BAR_HIDE, false)

    fun setStatusBarHidden(p: SharedPreferences, hidden: Boolean): Boolean {
        p.edit().putBoolean(KEY_STATUS_BAR_HIDE, hidden).apply()
        return hidden
    }

    // --- Window corner radius (independent `dialog.corner`, 0..32 dp, legacy mode compat) ---
    const val KEY_WINDOW_RADIUS = "dialog.corner"
    const val KEY_WINDOW_RADIUS_MODE = "dialog.cornerMode"
    const val WINDOW_RADIUS_MIN = 0
    const val WINDOW_RADIUS_MAX = 32
    const val WINDOW_RADIUS_MODE_INDEPENDENT = 0
    const val WINDOW_RADIUS_MODE_TILE = 1
    const val WINDOW_RADIUS_MODE_ICON = 2

    /** Independent radius value only (`dialog.corner`), clamped strictly to 0..32 dp. */
    fun windowRadius(p: SharedPreferences, defaultDp: Int): Int =
        p.getInt(KEY_WINDOW_RADIUS, defaultDp).coerceIn(WINDOW_RADIUS_MIN, WINDOW_RADIUS_MAX)

    /**
     * Effective radius for display: legacy `dialog.cornerMode` 1/2 (follow tile / follow icon)
     * still resolves once so the row never shows a stale value until the next write.
     */
    fun effectiveWindowRadius(p: SharedPreferences, defaultDp: Int): Int {
        val raw = when (p.getInt(KEY_WINDOW_RADIUS_MODE, WINDOW_RADIUS_MODE_INDEPENDENT)) {
            WINDOW_RADIUS_MODE_TILE -> p.getInt("visual.radius", FactoryDefaults.HOME_TILE_RADIUS_DP)
            WINDOW_RADIUS_MODE_ICON -> p.getInt("visual.corner", FactoryDefaults.ICON_CORNER_PCT)
            else -> p.getInt(KEY_WINDOW_RADIUS, defaultDp)
        }
        return raw.coerceIn(WINDOW_RADIUS_MIN, WINDOW_RADIUS_MAX)
    }

    /**
     * Writes the independent window corner radius AND `dialog.cornerMode = 0` so any legacy
     * follow-mode value can no longer fight the explicit choice. Tile radius is never touched.
     */
    fun setWindowRadius(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(WINDOW_RADIUS_MIN, WINDOW_RADIUS_MAX)
        p.edit()
            .putInt(KEY_WINDOW_RADIUS, v)
            .putInt(KEY_WINDOW_RADIUS_MODE, WINDOW_RADIUS_MODE_INDEPENDENT)
            .apply()
        return v
    }

    // --- Control Center keypad shortcut reference (default ON) ---
    const val KEY_CC_SHORTCUT_HINTS = ControlCenterShortcutPolicy.KEY_SHOW_HINTS

    fun ccShortcutHints(p: SharedPreferences): Boolean = ControlCenterShortcutPolicy.showHints(p)

    fun setCcShortcutHints(p: SharedPreferences, enabled: Boolean): Boolean =
        ControlCenterShortcutPolicy.setShowHints(p, enabled)

    // --- Global Screen Corner Radius (MD2): default OFF = square; ON = 0..28dp curvature ---
    const val KEY_SCREEN_CORNER_ENABLED = "screenCornerEnabled"
    const val KEY_SCREEN_CORNER_RADIUS = "screenCornerRadius"
    const val SCREEN_CORNER_MIN = 0
    const val SCREEN_CORNER_MAX = 28
    const val SCREEN_CORNER_DEFAULT = 12

    fun screenCornerEnabled(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_SCREEN_CORNER_ENABLED, false)

    fun setScreenCornerEnabled(p: SharedPreferences, enabled: Boolean): Boolean {
        p.edit().putBoolean(KEY_SCREEN_CORNER_ENABLED, enabled).apply()
        return enabled
    }

    fun screenCornerRadius(p: SharedPreferences): Int =
        p.getInt(KEY_SCREEN_CORNER_RADIUS, SCREEN_CORNER_DEFAULT).coerceIn(SCREEN_CORNER_MIN, SCREEN_CORNER_MAX)

    fun setScreenCornerRadius(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(SCREEN_CORNER_MIN, SCREEN_CORNER_MAX)
        p.edit().putInt(KEY_SCREEN_CORNER_RADIUS, v).apply()
        return v
    }

    // --- Desktop layout: four independent margins mirroring the legacy four keys ---
    enum class MarginSide(val newKey: String, val legacyKey: String, val defaultDp: Int) {
        LEFT("marginLeft", "left", FactoryDefaults.MARGIN_LEFT_DP),
        RIGHT("marginRight", "right", FactoryDefaults.MARGIN_RIGHT_DP),
        TOP("marginTop", "top", FactoryDefaults.MARGIN_TOP_DP),
        BOTTOM("marginBottom", "bottom", FactoryDefaults.MARGIN_BOTTOM_DP)
    }

    const val MARGIN_MIN = 0
    const val MARGIN_MAX = 48
    const val MARGIN_DEFAULT = FactoryDefaults.MARGIN_LEFT_DP

    fun margin(p: SharedPreferences, side: MarginSide): Int =
        p.getInt(side.newKey, p.getInt(side.legacyKey, side.defaultDp)).coerceIn(MARGIN_MIN, MARGIN_MAX)

    fun margins(p: SharedPreferences): IntArray = intArrayOf(
        margin(p, MarginSide.LEFT), margin(p, MarginSide.RIGHT),
        margin(p, MarginSide.TOP), margin(p, MarginSide.BOTTOM)
    )

    fun marginsEqual(p: SharedPreferences): Boolean = margins(p).toSet().size == 1

    /** Writes both `marginX` (new / real) and the legacy `left|right|top|bottom` mirror. */
    fun setMargin(p: SharedPreferences, side: MarginSide, value: Int): Int {
        val v = value.coerceIn(MARGIN_MIN, MARGIN_MAX)
        p.edit().putInt(side.newKey, v).putInt(side.legacyKey, v).apply()
        return v
    }

    fun setAllMargins(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(MARGIN_MIN, MARGIN_MAX)
        val e = p.edit()
        for (s in MarginSide.values()) e.putInt(s.newKey, v).putInt(s.legacyKey, v)
        e.apply()
        return v
    }

    /** Restore each edge to its factory default (top 0 / left 10 / right 10 / bottom 9). */
    fun setDefaultMargins(p: SharedPreferences) {
        for (s in MarginSide.values()) setMargin(p, s, s.defaultDp)
    }

    // --- Desktop layout: gapX / gapY with the gapLinked toggle ---
    const val KEY_GAP_X = "gapX"
    const val KEY_GAP_Y = "gapY"
    const val KEY_GAP_LINKED = "gapLinked"
    const val GAP_MIN = 0
    const val GAP_MAX = 40
    const val GAP_DEFAULT = FactoryDefaults.GAP_X_DP

    fun gapX(p: SharedPreferences): Int = p.getInt(KEY_GAP_X, GAP_DEFAULT).coerceIn(GAP_MIN, GAP_MAX)
    fun gapY(p: SharedPreferences): Int = p.getInt(KEY_GAP_Y, GAP_DEFAULT).coerceIn(GAP_MIN, GAP_MAX)
    fun gapsEqual(p: SharedPreferences): Boolean = gapX(p) == gapY(p)
    fun gapLinked(p: SharedPreferences): Boolean = p.getBoolean(KEY_GAP_LINKED, true)

    fun setGapsLinked(p: SharedPreferences, linked: Boolean): Boolean {
        val e = p.edit().putBoolean(KEY_GAP_LINKED, linked)
        if (linked) e.putInt(KEY_GAP_Y, gapX(p))
        e.apply()
        return linked
    }

    fun setGapX(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(GAP_MIN, GAP_MAX)
        val e = p.edit().putInt(KEY_GAP_X, v)
        if (gapLinked(p)) e.putInt(KEY_GAP_Y, v)
        e.apply()
        return v
    }

    fun setGapY(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(GAP_MIN, GAP_MAX)
        val e = p.edit().putInt(KEY_GAP_Y, v)
        if (gapLinked(p)) e.putInt(KEY_GAP_X, v)
        e.apply()
        return v
    }

    /** Legacy `grid_gap` row: sets both gaps at once. */
    fun setBothGaps(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(GAP_MIN, GAP_MAX)
        p.edit().putInt(KEY_GAP_X, v).putInt(KEY_GAP_Y, v).apply()
        return v
    }

    // --- Font size presets (standard / compact / large) + the nine size slots ---
    enum class FontPreset { STANDARD, COMPACT, LARGE }

    val FONT_KEYS: List<String> = listOf(
        "font.tile", "font.drawer", "font.softkey", "font.menu", "font.settings",
        "font.badge", "font.reveal", "font.search", "font.detail"
    )
    val FONT_DEFAULTS: IntArray = intArrayOf(10, 16, 14, 16, 16, 12, 15, 16, 15)
    val FONT_COMPACT: IntArray = intArrayOf(10, 11, 11, 12, 12, 9, 11, 12, 11)
    val FONT_LARGE: IntArray = intArrayOf(15, 16, 14, 16, 16, 12, 15, 16, 15)
    const val FONT_SIZE_MIN = 8
    const val FONT_SIZE_MAX = 28

    fun fontPresetValues(preset: FontPreset): IntArray = when (preset) {
        FontPreset.STANDARD -> FONT_DEFAULTS
        FontPreset.COMPACT -> FONT_COMPACT
        FontPreset.LARGE -> FONT_LARGE
    }

    fun fontSize(p: SharedPreferences, index: Int): Int =
        p.getInt(FONT_KEYS[index], FONT_DEFAULTS[index]).coerceIn(FONT_SIZE_MIN, FONT_SIZE_MAX)

    fun setFontSize(p: SharedPreferences, index: Int, value: Int): Int {
        val v = value.coerceIn(FONT_SIZE_MIN, FONT_SIZE_MAX)
        p.edit().putInt(FONT_KEYS[index], v).apply()
        return v
    }

    fun applyFontPreset(p: SharedPreferences, preset: FontPreset) {
        val values = fontPresetValues(preset)
        val e = p.edit()
        for (i in FONT_KEYS.indices) e.putInt(FONT_KEYS[i], values[i].coerceIn(FONT_SIZE_MIN, FONT_SIZE_MAX))
        e.apply()
    }

    // --- Desktop layout: grid aspect mode (0 = square 1:1, 1 = fit/legacy full viewport) ---
    const val KEY_GRID_ASPECT = "garaho.grid.aspectMode"
    const val GRID_ASPECT_MIN = 0
    const val GRID_ASPECT_MAX = 1
    const val GRID_ASPECT_DEFAULT = 0

    fun gridAspect(p: SharedPreferences): Int =
        p.getInt(KEY_GRID_ASPECT, GRID_ASPECT_DEFAULT).coerceIn(GRID_ASPECT_MIN, GRID_ASPECT_MAX)

    fun setGridAspect(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(GRID_ASPECT_MIN, GRID_ASPECT_MAX)
        p.edit().putInt(KEY_GRID_ASPECT, v).apply()
        return v
    }

    fun nextGridAspect(p: SharedPreferences, dir: Int): Int {
        val n = GRID_ASPECT_MAX - GRID_ASPECT_MIN + 1
        return setGridAspect(p, GRID_ASPECT_MIN + (((gridAspect(p) - GRID_ASPECT_MIN) + dir) % n + n) % n)
    }

    // --- Notification panel backend (0 = Android native shade, 1 = Kyocera OEM notification list) ---
    const val KEY_NOTIF_PANEL = "garaho.notif.panel"
    const val NOTIF_MODE_ANDROID_NATIVE = 0
    const val NOTIF_MODE_KYOCERA_OEM = 1
    const val NOTIF_MODE_DEFAULT = NOTIF_MODE_ANDROID_NATIVE

    /** Unknown/legacy values safely fall back to the Android native shade. */
    fun notifPanelMode(p: SharedPreferences): Int =
        if (p.getInt(KEY_NOTIF_PANEL, NOTIF_MODE_DEFAULT) == NOTIF_MODE_KYOCERA_OEM) NOTIF_MODE_KYOCERA_OEM
        else NOTIF_MODE_ANDROID_NATIVE

    fun setNotifPanelMode(p: SharedPreferences, mode: Int): Int {
        val v = if (mode == NOTIF_MODE_KYOCERA_OEM) NOTIF_MODE_KYOCERA_OEM else NOTIF_MODE_ANDROID_NATIVE
        p.edit().putInt(KEY_NOTIF_PANEL, v).apply()
        return v
    }

    /** Mirrors NotificationPanelLauncher.nextMode: dir < 0 → native, dir >= 0 → Kyocera OEM. */
    fun nextNotifPanelMode(p: SharedPreferences, dir: Int): Int =
        setNotifPanelMode(p, if (dir < 0) NOTIF_MODE_ANDROID_NATIVE else NOTIF_MODE_KYOCERA_OEM)

    fun toggleNotifPanelMode(p: SharedPreferences): Int =
        setNotifPanelMode(p, if (notifPanelMode(p) == NOTIF_MODE_KYOCERA_OEM) NOTIF_MODE_ANDROID_NATIVE else NOTIF_MODE_KYOCERA_OEM)

    // --- App Drawer backdrop (opacity / blur / colour mode / custom colour) ---
    const val KEY_DRAWER_BACKDROP_OPACITY = "garaho.drawer.backdropOpacity"
    const val KEY_DRAWER_BACKDROP_BLUR = "garaho.drawer.backdropBlur"
    const val KEY_DRAWER_BACKDROP_BLUR_RADIUS = "garaho.drawer.backdropBlurRadius"
    const val KEY_DRAWER_BACKDROP_COLOR_MODE = "garaho.drawer.backdropColorMode"
    const val KEY_DRAWER_BACKDROP_CUSTOM_COLOR = "garaho.drawer.backdropCustomColor"
    const val DRAWER_BACKDROP_OPACITY_MIN = 0
    const val DRAWER_BACKDROP_OPACITY_MAX = 100
    const val DRAWER_BACKDROP_OPACITY_DEFAULT = 100
    const val DRAWER_BACKDROP_OPACITY_STEP = 5
    const val DRAWER_BACKDROP_BLUR_DEFAULT = false
    const val DRAWER_BACKDROP_BLUR_RADIUS_MIN = 1
    const val DRAWER_BACKDROP_BLUR_RADIUS_MAX = 25
    const val DRAWER_BACKDROP_BLUR_RADIUS_DEFAULT = 15
    const val DRAWER_BACKDROP_COLOR_MODE_MIN = 0
    const val DRAWER_BACKDROP_COLOR_MODE_MAX = 3
    const val DRAWER_BACKDROP_COLOR_MODE_DEFAULT = 0
    const val DRAWER_BACKDROP_COLOR_FOLLOW = 0
    const val DRAWER_BACKDROP_COLOR_LIGHT = 1
    const val DRAWER_BACKDROP_COLOR_DARK = 2
    const val DRAWER_BACKDROP_COLOR_CUSTOM = 3
    const val DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT = 0xFF1A1D24.toInt()

    fun drawerBackdropOpacity(p: SharedPreferences): Int =
        p.getInt(KEY_DRAWER_BACKDROP_OPACITY, DRAWER_BACKDROP_OPACITY_DEFAULT)
            .coerceIn(DRAWER_BACKDROP_OPACITY_MIN, DRAWER_BACKDROP_OPACITY_MAX)

    fun setDrawerBackdropOpacity(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(DRAWER_BACKDROP_OPACITY_MIN, DRAWER_BACKDROP_OPACITY_MAX)
        p.edit().putInt(KEY_DRAWER_BACKDROP_OPACITY, v).apply()
        return v
    }

    fun drawerBackdropBlur(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_DRAWER_BACKDROP_BLUR, DRAWER_BACKDROP_BLUR_DEFAULT)

    fun setDrawerBackdropBlur(p: SharedPreferences, value: Boolean): Boolean {
        p.edit().putBoolean(KEY_DRAWER_BACKDROP_BLUR, value).apply()
        return value
    }

    fun drawerBackdropBlurRadius(p: SharedPreferences): Int =
        p.getInt(KEY_DRAWER_BACKDROP_BLUR_RADIUS, DRAWER_BACKDROP_BLUR_RADIUS_DEFAULT)
            .coerceIn(DRAWER_BACKDROP_BLUR_RADIUS_MIN, DRAWER_BACKDROP_BLUR_RADIUS_MAX)

    fun setDrawerBackdropBlurRadius(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(DRAWER_BACKDROP_BLUR_RADIUS_MIN, DRAWER_BACKDROP_BLUR_RADIUS_MAX)
        p.edit().putInt(KEY_DRAWER_BACKDROP_BLUR_RADIUS, v).apply()
        return v
    }

    fun drawerBackdropColorMode(p: SharedPreferences): Int =
        p.getInt(KEY_DRAWER_BACKDROP_COLOR_MODE, DRAWER_BACKDROP_COLOR_MODE_DEFAULT)
            .coerceIn(DRAWER_BACKDROP_COLOR_MODE_MIN, DRAWER_BACKDROP_COLOR_MODE_MAX)

    fun setDrawerBackdropColorMode(p: SharedPreferences, value: Int): Int {
        val v = value.coerceIn(DRAWER_BACKDROP_COLOR_MODE_MIN, DRAWER_BACKDROP_COLOR_MODE_MAX)
        p.edit().putInt(KEY_DRAWER_BACKDROP_COLOR_MODE, v).apply()
        return v
    }

    fun nextDrawerBackdropColorMode(p: SharedPreferences, dir: Int): Int {
        val n = DRAWER_BACKDROP_COLOR_MODE_MAX - DRAWER_BACKDROP_COLOR_MODE_MIN + 1
        val cur = drawerBackdropColorMode(p)
        return setDrawerBackdropColorMode(p, DRAWER_BACKDROP_COLOR_MODE_MIN + (((cur - DRAWER_BACKDROP_COLOR_MODE_MIN) + dir) % n + n) % n)
    }

    fun drawerBackdropCustomColor(p: SharedPreferences): Int =
        p.getInt(KEY_DRAWER_BACKDROP_CUSTOM_COLOR, DRAWER_BACKDROP_CUSTOM_COLOR_DEFAULT)

    fun setDrawerBackdropCustomColor(p: SharedPreferences, color: Int): Int {
        val c = color or 0xFF000000.toInt()
        p.edit().putInt(KEY_DRAWER_BACKDROP_CUSTOM_COLOR, c).apply()
        return c
    }

    /** Generic integer step helper used by every numeric row in the screen. */
    fun step(current: Int, dir: Int, min: Int, max: Int, amount: Int = 1): Int =
        (current + dir * amount).coerceIn(min, max)
}
