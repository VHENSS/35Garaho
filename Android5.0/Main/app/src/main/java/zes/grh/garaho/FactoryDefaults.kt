package zes.grh.garaho

import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.grid.MovePlacementMode
import zes.grh.core.grid.ShortcutBadgeStyle
import zes.grh.core.theme.ThemePolarity

/**
 * Pure compile-time native built-in default constants for 35Garaho.
 *
 * Every subsystem reads these constants directly as its [android.content.SharedPreferences]
 * fallback value on a fresh install or after a factory reset — ZERO bundled `.vhlbackup`
 * files and ZERO runtime post-install merge/seed writes.
 *
 * Explicit product overrides:
 *  - Home Screen Polarity = [ThemePolarity.LIGHT_GREY] (`3`, `#5F686D`)
 *  - App Drawer Backdrop = Follow Theme (`0` -> matches `LIGHT_GREY`)
 *  - App UI Polarity = [ThemePolarity.LIGHT] (`1`, flat MD2 `#FFFFFF`)
 *  - Status Bar Icon Mode = [StatusBarIconPolicy.AUTO] (`0`, Follow System)
 *  - Focus Frame = `1dp` thickness, `50%` opacity (synchronized Home <-> Drawer)
 *  - Numeric Shortcut Badge Style = [ShortcutBadgeStyle.TRANSLUCENT_GREY] (`1`)
 *  - Tile Move Mode = [MovePlacementMode.DISPLACE] (`1`, 位移/顺移模式)
 *  - Home / App-Open / App-Return animation targets = Native Animation; open = Center Zoom-In
 *    (`居中放大`), close = Center Zoom-Out (`居中缩小`).
 *  - Shared main-panel (Settings main, Control Center, Weather Detail, Music Control,
 *    Notifications, SetupWizard, Drawer search, Home panel return) open/close styles = Bottom
 *    Slide-In / Bottom Slide-Out (`底部滑入` / `底部滑出`) — a symmetric VERTICAL pair.
 *    Settings sub-pages and sub-dialogs stay strictly 0ms (`PanelMotion.applyInstant`).
 *    Normal app launches keep the separate App Open/Return styles (Native Center Zoom); the
 *    calendar detail keeps that App mapping too.
 */
object FactoryDefaults {
    // --- 1. Corner Radii ---
    const val HOME_TILE_RADIUS_DP = 0
    const val ICON_CORNER_PCT = 30
    const val WINDOW_CORNER_DP = 12
    const val SCREEN_CORNER_ENABLED = false
    const val SCREEN_CORNER_RADIUS_DP = 12
    const val DRAWER_FOLLOW_HOME_CORNER = true
    const val DRAWER_TILE_CORNER_DP = 12
    const val MUSIC_COVER_RADIUS_PCT = 0

    // --- 2. Margins & 3. Spacing ---
    const val MARGIN_TOP_DP = 0
    const val MARGIN_BOTTOM_DP = 9
    const val MARGIN_LEFT_DP = 10
    const val MARGIN_RIGHT_DP = 10
    const val GAP_LINKED = true
    const val GAP_X_DP = 10
    const val GAP_Y_DP = 10
    const val APP_INSET = 0
    const val LABEL_GAP = 14
    const val DRAWER_GAP_X = 14
    const val DRAWER_GAP_Y = 14

    // --- 4. Weather Widget Layout (compact 1x1 Sun + Temp) ---
    const val WX_ICON_VISIBLE = true
    const val WX_ICON_DX = 0
    const val WX_ICON_DY = 0
    const val WX_ICON_SCALE = 185
    const val WX_VALUE_VISIBLE = true
    const val WX_VALUE_DX = 0
    const val WX_VALUE_DY = 13
    const val WX_VALUE_SCALE = 55
    const val WX_CITY_VISIBLE = false
    const val WX_CITY_DX = 52
    const val WX_CITY_DY = -13
    const val WX_CITY_SCALE = 200
    const val WX_STATUS_VISIBLE = false
    const val WX_STATUS_DX = 68
    const val WX_STATUS_DY = -26
    const val WX_STATUS_SCALE = 200
    const val WX_DETAILS_VISIBLE = false
    const val WX_FORECAST_VISIBLE = false

    // --- 5. Focus Animation & Focus Frame ---
    val FOCUS_STYLE: Int = FocusVisualStyle.FILL_AND_BORDER.id     // 7
    const val FOCUS_COLOR = 0                                      // Follow theme accent
    const val FOCUS_STROKE_DP = 1                                  // Updated factory default: 1dp
    const val FOCUS_OPACITY = 50                                   // Updated factory default: 50%
    const val FOCUS_RADIUS_DP = -1                                 // Follow tile corner
    const val FOCUS_SCALE_PCT = 105
    const val FOCUS_SHADOW = true
    val FOCUS_ANIM: Int = FocusMoveAnim.GLIDE.id                   // 2
    const val FOCUS_ANIM_MS = 120
    const val NUM_BADGES = false
    val BADGE_STYLE: Int = ShortcutBadgeStyle.TRANSLUCENT_GREY.id  // 1 (Translucent Grey)
    val MOVE_MODE: Int = MovePlacementMode.DISPLACE.id             // 1 (Displace / shift)

    // --- 6. Icon Size & 7. Text Size ---
    const val HOME_ICON_SCALE_PCT = 39
    const val HOME_LABEL_SP = 15
    const val DRAWER_ICON_SIZE_PCT = 100
    val FONT_SIZES = intArrayOf(10, 16, 14, 16, 16, 12, 15, 16, 15)
    const val FONT_WEIGHT = 2

    // --- 8. Theme Material, 9. Blur, 10. Opacity, 11. Wallpaper & Status Bar ---
    const val THEME_STYLE = 0                                      // FLAT
    const val HOME_POLARITY = ThemePolarity.LIGHT_GREY             // 3
    const val APP_UI_POLARITY = ThemePolarity.LIGHT                // 1
    const val STATUS_BAR_ICON_MODE = StatusBarIconPolicy.AUTO      // 0 (Follow System)
    /**
     * Home / App Drawer / Focus Frame tile accent default: the historical Steel Blue
     * (`#5482B8`, index 5 of the legacy `Material.accents` palette). The MD2 App-UI accent
     * is stored independently in `ui.accent` and defaulted to Cobalt; it must never leak
     * into the Home/Drawer tile accent.
     */
    const val ACCENT_COLOR = 0xFF5482B8.toInt()
    /** MD2 App-UI accent defaults (`ui.accent` / `ui.accentDark`, `core/theme/UiAccent`). */
    const val UI_ACCENT_LIGHT = 0xFF1A73E8.toInt()
    const val UI_ACCENT_DARK = 0xFF8AB4F8.toInt()
    const val WALL_SOURCE = 0                                      // Solid
    const val WALL_BASE_LIGHT = 0xFFDDDDDD.toInt()
    const val WALL_DIM = 0
    const val BLUR_ENABLED = true
    const val BLUR_RADIUS_DP = 18
    const val FROST_PCT = 53
    const val SATURATION_PCT = 65
    const val TILE_BG_OPACITY = 100
    const val TILE_FG_OPACITY = 100

    // --- 12. App Drawer ---
    const val DRAWER_MODE = 0                                      // Grid
    const val DRAWER_COLS = 3
    const val DRAWER_ROWS = 4
    const val DRAWER_HIDE_TOP_HINT = true
    const val DRAWER_OPEN_ANIM = true
    const val DRAWER_CLOSE_ANIM = true
    const val DRAWER_OPEN_STYLE = 0                                // SLIDE_UP
    const val DRAWER_CLOSE_STYLE = 1                               // SLIDE_DOWN
    const val DRAWER_BACKDROP_COLOR_MODE = 0                       // Follow Home theme (LIGHT_GREY)
    const val DRAWER_BACKDROP_OPACITY = 100
    const val DRAWER_BACKDROP_BLUR = false
    const val DRAWER_BACKDROP_BLUR_RADIUS = 15

    // --- 13. Home Grid & Built-In Widgets ---
    const val HOME_COLS = 3
    const val HOME_ROWS = 4
    const val HOME_STRETCH = true
    const val MUSIC_CAPTION_SCALE = 85

    // --- 14. Built-in animation defaults ---
    // Home / desktop engine switches: both directions default ON so the Native engine runs.
    const val MOTION_OPEN_ENABLED = true
    const val MOTION_CLOSE_ENABLED = true
    const val MOTION_OPEN_ENGINE_MODE = 1   // AppTransitionMode.NATIVE.id (原生动画)
    const val MOTION_CLOSE_ENGINE_MODE = 1  // AppTransitionMode.NATIVE.id (原生动画)
    const val NATIVE_OPEN_STYLE = 3         // NativeOpenStyle.CENTER.id (居中放大)
    const val NATIVE_RETURN_STYLE = 2       // NativeReturnStyle.CENTER.id (居中缩小)
    // Shared main-panel screens (Settings main, Control Center, Weather Detail, Music Control,
    // Notifications, SetupWizard, Drawer search, Home panel return): factory default is the
    // symmetric VERTICAL pair Bottom Slide-In -> Bottom Slide-Out. Only absent keys fall back
    // here; saved prefs and `.vhlbackup` values (including legacy CENTER ids) keep working unchanged.
    const val PANEL_OPEN_STYLE = 0          // PanelMotion.Style.VERTICAL.id (底部滑入 / Bottom Slide-In)
    const val PANEL_CLOSE_STYLE = 0         // PanelMotion.Style.VERTICAL.id (底部滑出 / Bottom Slide-Out)

    // --- 15. Hidden legacy shortcut gate ---
    // The * / # two-layer shortcut entry & switch are hidden from Settings/App menu; factory OFF.
    const val TWO_LAYER_SHORTCUTS_ENABLED = false

    // --- 16. Unlock entrance animation ---
    // "解锁进场动画" is factory OFF by default (user can still opt in from MotionDialog).
    const val MOTION_UNLOCK_ENABLED = false
}
