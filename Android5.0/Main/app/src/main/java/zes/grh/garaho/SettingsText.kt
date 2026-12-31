package zes.grh.garaho

import android.content.Context
import android.content.SharedPreferences
import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusRevealPlacement
import zes.grh.core.grid.FocusVisualStyle
import zes.grh.core.grid.LargeGridNumericMode
import zes.grh.core.grid.MovePlacementMode
import zes.grh.core.keypad.KeyAction
import zes.grh.core.keypad.OemProfile
import zes.grh.core.keypad.SoftkeyDisplayStyle
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.theme.BackdropScrimPolicy
import zes.grh.core.theme.TextColorPolicy

/**
 * 14-language text resolution for the Settings overhaul.
 *
 * All enum labels, theme/dark/wall labels, two-layer shortcut actions and the window
 * radius formatting are resolved through `garaho_settings_v2.xml` (plus the shared
 * `garaho_drawer.xml` keys owned by theme-dev). No enum ever prints `.name` and no
 * English identifier leaks into the UI: the model owns the ordered label-key lists
 * and [SettingsModel.ALL_LABEL_KEYS] is validated by the resource parity test.
 */
internal object SettingsText {
    /** Resolve a string resource by name; falls back to the key so a missing resource is visible. */
    fun get(ctx: Context, key: String): String {
        val res = ctx.resources
        val id = res.getIdentifier(key, "string", ctx.packageName)
        return if (id != 0) res.getString(id) else key
    }

    fun get(ctx: Context, key: String, vararg args: Any): String {
        val res = ctx.resources
        val id = res.getIdentifier(key, "string", ctx.packageName)
        return if (id != 0) res.getString(id, *args) else key
    }

    fun focusVisualStyle(ctx: Context, value: FocusVisualStyle): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.FOCUS_VISUAL_STYLE_LABEL_KEYS, value.ordinal))

    fun focusMoveAnim(ctx: Context, value: FocusMoveAnim): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.FOCUS_MOVE_ANIM_LABEL_KEYS, value.ordinal))

    fun focusRevealPlacement(ctx: Context, value: FocusRevealPlacement): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.FOCUS_REVEAL_PLACEMENT_LABEL_KEYS, value.ordinal))

    fun largeGridNumericMode(ctx: Context, value: LargeGridNumericMode): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.LARGE_GRID_NUMERIC_MODE_LABEL_KEYS, value.ordinal))

    fun movePlacementMode(ctx: Context, value: MovePlacementMode): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.MOVE_PLACEMENT_MODE_LABEL_KEYS, value.ordinal))

    fun oemProfile(ctx: Context, value: OemProfile): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.OEM_PROFILE_LABEL_KEYS, value.ordinal))

    fun softkeyMode(ctx: Context, value: SoftkeyMode): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.SOFTKEY_MODE_LABEL_KEYS, value.ordinal))

    fun softkeyDisplayStyle(ctx: Context, value: SoftkeyDisplayStyle): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.SOFTKEY_DISPLAY_STYLE_LABEL_KEYS, value.ordinal))

    fun themeLabel(ctx: Context, value: Int): String {
        val idx = when (value) { 0 -> 0; 1 -> 1; 2 -> 2; 4 -> 3; else -> 0 }
        return get(ctx, SettingsModel.THEME_LABEL_KEYS[idx])
    }

    fun darkModeLabel(ctx: Context, value: Int): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.DARK_MODE_LABEL_KEYS, value))

    fun shortcutBadgeStyle(ctx: Context, value: zes.grh.core.grid.ShortcutBadgeStyle): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.SHORTCUT_BADGE_STYLE_LABEL_KEYS, value.ordinal))

    fun wallSourceLabel(ctx: Context, value: Int): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.WALL_SOURCE_LABEL_KEYS, value))

    fun drawerBackdropColorMode(ctx: Context, value: Int): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.DRAWER_BACKDROP_COLOR_MODE_LABEL_KEYS, value))

    /** Localized mode label for the Home or Drawer text-colour Settings row / picker. */
    fun textColorModeLabel(ctx: Context, drawer: Boolean, mode: Int): String =
        get(ctx, if (drawer) TextColorPolicy.drawerModeLabelKey(mode)
        else TextColorPolicy.homeModeLabelKey(mode))

    fun backdropToneLabel(ctx: Context, mode: Int): String =
        get(ctx, BackdropScrimPolicy.modeLabelKey(mode))

    /**
     * Compact row value: mode label; for PRESET/CUSTOM append the resolved preset name
     * (when the ARGB matches a curated preset) or the uppercase `#RRGGBB`.
     */
    private fun textColorDetail(ctx: Context, homeMode: Int, value: Int): String = when (homeMode) {
        TextColorPolicy.MODE_PRESET -> {
            val opaque = TextColorPolicy.opaque(value)
            val preset = ColorPresets.CURATED.firstOrNull {
                (it.argb and 0xFFFFFF) == (opaque and 0xFFFFFF)
            }
            val hex = TextColorPolicy.formatHex(opaque)
            if (preset != null) ColorPresets.label(ctx, preset.id) + " · " + hex else hex
        }
        TextColorPolicy.MODE_CUSTOM -> TextColorPolicy.formatHex(value)
        else -> ""
    }

    fun homeTextColorSummary(ctx: Context, prefs: SharedPreferences): String {
        val mode = TextColorPolicy.homeMode(prefs)
        val base = get(ctx, TextColorPolicy.homeModeLabelKey(mode))
        val detail = textColorDetail(ctx, mode, TextColorPolicy.homeValue(prefs))
        return if (detail.isEmpty()) base else base + " · " + detail
    }

    fun drawerTextColorSummary(ctx: Context, prefs: SharedPreferences): String {
        val mode = TextColorPolicy.drawerMode(prefs)
        val base = get(ctx, TextColorPolicy.drawerModeLabelKey(mode))
        if (mode == TextColorPolicy.DRAWER_MODE_FOLLOW_HOME) return base
        val detail = textColorDetail(
            ctx, TextColorPolicy.drawerModeToHomeMode(mode), TextColorPolicy.drawerValue(prefs)
        )
        return if (detail.isEmpty()) base else base + " · " + detail
    }

    fun gridAspect(ctx: Context, value: Int): String =
        get(ctx, SettingsModel.enumLabelKey(SettingsModel.GRID_ASPECT_LABEL_KEYS, value))

    /**
     * Localized label for a `KeyAction` string. Built-ins use the 14-language table;
     * `app:<component>` shortcuts resolve the installed app's display label with a
     * localized "App shortcut" fallback; anything unknown is a localized "Custom".
     */
    fun keyActionLabel(ctx: Context, action: String): String {
        SettingsModel.KEY_ACTION_LABEL_KEYS[action]?.let { return get(ctx, it) }
        if (action.startsWith(KeyAction.APP_PREFIX)) {
            val component = action.removePrefix(KeyAction.APP_PREFIX)
            val pkg = component.substringBefore('/').ifBlank { component }
            val appLabel = runCatching {
                val info = ctx.packageManager.getApplicationInfo(pkg, 0)
                ctx.packageManager.getApplicationLabel(info).toString()
            }.getOrNull()
            if (!appLabel.isNullOrBlank()) return get(ctx, SettingsModel.KEY_ACTION_APP_KEY) + " · " + appLabel
            val tail = component.substringAfterLast('/').substringAfterLast('.').ifBlank { pkg }
            return get(ctx, SettingsModel.KEY_ACTION_APP_KEY) + " · " + tail
        }
        return get(ctx, SettingsModel.KEY_ACTION_CUSTOM_KEY)
    }

    /** `0dp（直角）` / `20 dp` formatted window corner radius. */
    fun windowRadius(ctx: Context, dp: Int): String =
        if (dp <= 0) get(ctx, "settings_v2_window_radius_zero")
        else get(ctx, "settings_v2_window_radius_value", dp)

    fun slotRowTitle(ctx: Context, prefix: String, digit: Int): String =
        get(ctx, "settings_v2_slot_row", prefix, digit)
}
