package zes.grh.ui.settings

import android.content.SharedPreferences
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import zes.grh.core.theme.DynamicColors

/**
 * One independent Window / Dialog Corner Radius shared by every modal surface.
 *
 * The user-facing setting is [RADIUS_KEY] (`dialog.corner`), measured in dp:
 *  0..[MAX_DP]  (0 = completely sharp square corners; default [DEFAULT_DP]).
 * It is deliberately separate from the tile corner radius (`visual.radius` /
 * `visual.dynamicRadius`) and the custom icon corner radius (`visual.corner`).
 *
 * Backward compatibility: older builds offered a three-way "follow" mode via
 * [MODE_KEY]. That selector was removed so there is exactly one independent
 * radius control. If an old preference/backup still has mode 1 (follow tile)
 * or 2 (follow icon) and has not been migrated yet, its effective value is
 * derived once from the old source and clamped to the new 0..32 range. Every
 * new write stores [MODE_INDEPENDENT] so the old mode can no longer fight the
 * independent value.
 */
internal object DialogCorners {
    /** Legacy migration key only: 0 = independent, 1 = follow tile, 2 = follow icon. */
    const val MODE_KEY = "dialog.cornerMode"
    const val RADIUS_KEY = "dialog.corner"

    const val MODE_INDEPENDENT = 0
    const val MODE_TILE = 1
    const val MODE_ICON = 2
    const val DEFAULT_MODE = MODE_INDEPENDENT

    /** Sensible compact Garaho default; 0 makes every window perfectly square. */
    const val DEFAULT_DP = 12
    const val MIN_DP = 0
    const val MAX_DP = 32

    /** Kept as the public upper cap for older call sites/tests; no effect can exceed [MAX_DP]. */
    const val MAX_EFFECTIVE_DP = MAX_DP

    private const val MAX_TILE_DP = 240
    private const val MAX_ICON_DP = 50
    private const val DEFAULT_ICON_CORNER = zes.grh.garaho.FactoryDefaults.ICON_CORNER_PCT

    /** Legacy mode stored in prefs (0 for every fresh install/new write). Invalid values mean 0. */
    fun mode(prefs: SharedPreferences): Int =
        prefs.getInt(MODE_KEY, DEFAULT_MODE).takeIf { it in MODE_INDEPENDENT..MODE_ICON } ?: DEFAULT_MODE

    /** Resolved outer window corner in dp for the current prefs, always clamped to 0..32. */
    fun radiusDp(prefs: SharedPreferences): Int {
        val legacyMode = prefs.getInt(MODE_KEY, MODE_INDEPENDENT)
        val raw = when (legacyMode) {
            MODE_TILE -> prefs.getInt(tileRadiusKey(prefs.getInt("visual.theme", 0)), 0)
            MODE_ICON -> prefs.getInt("visual.corner", DEFAULT_ICON_CORNER)
            else -> prefs.getInt(RADIUS_KEY, DEFAULT_DP)
        }
        return raw.coerceIn(MIN_DP, MAX_DP)
    }

    /** Resolved outer window corner in pixels for the current prefs. */
    fun radiusPx(prefs: SharedPreferences, density: Float): Float = radiusDp(prefs) * density

    /** Writes the single independent radius and clears the old follow-mode selector. */
    fun setRadiusDp(prefs: SharedPreferences, dp: Int): Int {
        val value = dp.coerceIn(MIN_DP, MAX_DP)
        prefs.edit()
            .putInt(RADIUS_KEY, value)
            .putInt(MODE_KEY, MODE_INDEPENDENT)
            .apply()
        return value
    }

    /** Which `visual.*` key currently backs the tile corner: dynamic themes have their own. */
    fun tileRadiusKey(theme: Int): String =
        if (theme.coerceIn(0, DynamicColors.THEME) == DynamicColors.THEME) "visual.dynamicRadius"
        else "visual.radius"

    /**
     * Pure legacy resolver shared by tests and migration. Every source is clamped
     * to its historical range first, then the independent window cap 0..32 dp wins.
     */
    fun resolveDp(mode: Int, independentDp: Int, tileDp: Int, iconCorner: Int): Int {
        val chosen = when (mode) {
            MODE_TILE -> tileDp.coerceIn(0, MAX_TILE_DP)
            MODE_ICON -> iconCorner.coerceIn(0, MAX_ICON_DP)
            else -> independentDp.coerceIn(MIN_DP, MAX_DP)
        }
        return chosen.coerceIn(0, MAX_DP)
    }

    /** Shared outer background for windows and floating cards (0dp = square, no extra corners). */
    fun roundedBackground(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx.coerceAtLeast(0f)
    }

    // ------------------------------------------------------------------------------------
    // Global Screen Corner Radius (new MD2 model): default OFF => every outer window edge is
    // square. ON applies the chosen curvature via one reusable ViewOutlineProvider at the
    // root container. Independent from the legacy floating dialog radius above.
    // ------------------------------------------------------------------------------------
    const val SCREEN_ENABLED_KEY = "screenCornerEnabled"
    const val SCREEN_RADIUS_KEY = "screenCornerRadius"
    const val SCREEN_RADIUS_MIN = 0
    const val SCREEN_RADIUS_MAX = 28
    const val SCREEN_RADIUS_DEFAULT = 12

    fun screenCornerEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(SCREEN_ENABLED_KEY, false)

    fun setScreenCornerEnabled(prefs: SharedPreferences, enabled: Boolean): Boolean {
        prefs.edit().putBoolean(SCREEN_ENABLED_KEY, enabled).apply()
        return enabled
    }

    fun screenCornerRadiusDp(prefs: SharedPreferences): Int =
        prefs.getInt(SCREEN_RADIUS_KEY, SCREEN_RADIUS_DEFAULT).coerceIn(SCREEN_RADIUS_MIN, SCREEN_RADIUS_MAX)

    fun setScreenCornerRadiusDp(prefs: SharedPreferences, dp: Int): Int {
        val v = dp.coerceIn(SCREEN_RADIUS_MIN, SCREEN_RADIUS_MAX)
        prefs.edit().putInt(SCREEN_RADIUS_KEY, v).apply()
        return v
    }

    /** Effective global screen radius: 0 when OFF, or when low-spec clipping is bypassed. */
    fun screenCornerRadiusPx(prefs: SharedPreferences, density: Float): Float {
        if (!screenCornerEnabled(prefs)) return 0f
        if (prefs.getBoolean("perf.lowSpecMode", false)) return 0f
        return screenCornerRadiusDp(prefs) * density
    }

    /** Reusable single ViewOutlineProvider applied to the root container of each screen. */
    class ScreenCornerOutlineProvider : ViewOutlineProvider() {
        var radiusPx: Float = 0f
        override fun getOutline(view: View, outline: Outline) {
            val r = radiusPx.coerceAtMost(minOf(view.width, view.height) * 0.5f).coerceAtLeast(0f)
            if (r > 0f) outline.setRoundRect(0, 0, view.width, view.height, r)
            else outline.setRect(0, 0, view.width, view.height)
        }
    }

    /** Apply the global screen corner to a root container, sharing one provider instance. */
    fun applyScreenCorner(root: View, provider: ScreenCornerOutlineProvider, prefs: SharedPreferences, density: Float) {
        val r = screenCornerRadiusPx(prefs, density)
        if (r > 0f) {
            provider.radiusPx = r
            root.outlineProvider = provider
            root.clipToOutline = true
        } else {
            root.clipToOutline = false
            root.outlineProvider = null
        }
        root.invalidate()
    }
}
