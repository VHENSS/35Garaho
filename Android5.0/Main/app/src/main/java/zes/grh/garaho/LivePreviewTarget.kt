package zes.grh.garaho

import android.content.SharedPreferences
import zes.grh.core.grid.FocusAndLayerConfig

/** Logical parameter group shown in a single Hide-UI Live Full-Screen Preview session. */
enum class LivePreviewGroup {
    HOME_GRID,
    TILE_LAYER,
    DRAWER
}

/**
 * Type-safe, explicit target identifier for every Live Preview layout/appearance parameter.
 *
 * Every Settings row maps deterministically via [fromRowId] to its exact [LivePreviewTarget]
 * (NEVER a positional index and NEVER defaulting silently to [HOME_COLS]).
 */
enum class LivePreviewTarget(
    val group: LivePreviewGroup,
    val min: Int,
    val max: Int,
    val step: Int,
    val unit: String
) {
    // --- Group 1: Desktop Grid, Spacing, Margins & Corners ---
    HOME_COLS(LivePreviewGroup.HOME_GRID, 1, 8, 1, ""),
    HOME_ROWS(LivePreviewGroup.HOME_GRID, 1, 8, 1, ""),
    HOME_GAP(LivePreviewGroup.HOME_GRID, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1, "dp"),
    HOME_GAP_X(LivePreviewGroup.HOME_GRID, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1, "dp"),
    HOME_GAP_Y(LivePreviewGroup.HOME_GRID, SettingsModel.GAP_MIN, SettingsModel.GAP_MAX, 1, "dp"),
    HOME_MARGIN_ALL(LivePreviewGroup.HOME_GRID, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1, "dp"),
    HOME_MARGIN_LEFT(LivePreviewGroup.HOME_GRID, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1, "dp"),
    HOME_MARGIN_RIGHT(LivePreviewGroup.HOME_GRID, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1, "dp"),
    HOME_MARGIN_TOP(LivePreviewGroup.HOME_GRID, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1, "dp"),
    HOME_MARGIN_BOTTOM(LivePreviewGroup.HOME_GRID, SettingsModel.MARGIN_MIN, SettingsModel.MARGIN_MAX, 1, "dp"),
    HOME_TILE_RADIUS(LivePreviewGroup.HOME_GRID, 0, 28, 1, "dp"),
    HOME_SCREEN_CORNER_RADIUS(LivePreviewGroup.HOME_GRID, SettingsModel.SCREEN_CORNER_MIN, SettingsModel.SCREEN_CORNER_MAX, 1, "dp"),

    // --- Group 2: Tile Opacity & Focus Appearance ---
    BG_OPACITY(LivePreviewGroup.TILE_LAYER, 0, 100, 5, "%"),
    FG_OPACITY(LivePreviewGroup.TILE_LAYER, 10, 100, 5, "%"),
    FOCUS_WIDTH(LivePreviewGroup.TILE_LAYER, 1, 8, 1, "dp"),
    FOCUS_OPACITY(LivePreviewGroup.TILE_LAYER, 10, 100, 5, "%"),
    FOCUS_RADIUS(LivePreviewGroup.TILE_LAYER, -1, 32, 1, "dp"),
    FOCUS_SCALE(LivePreviewGroup.TILE_LAYER, 100, 115, 1, "%"),
    FOCUS_DURATION(LivePreviewGroup.TILE_LAYER, 50, 500, 10, "ms"),

    // --- Group 3: App Drawer Layout, Icon Size, Corner & Backdrop ---
    DRAWER_ICON_SIZE(LivePreviewGroup.DRAWER, DrawerPrefs.MIN_ICON_SIZE_PCT, DrawerPrefs.MAX_ICON_SIZE_PCT, 5, "%"),
    DRAWER_COLS(LivePreviewGroup.DRAWER, 2, 6, 1, ""),
    DRAWER_ROWS(LivePreviewGroup.DRAWER, 3, 8, 1, ""),
    DRAWER_TILE_CORNER(LivePreviewGroup.DRAWER, 0, 32, 1, "dp"),
    DRAWER_BACKDROP_OPACITY(
        LivePreviewGroup.DRAWER,
        SettingsModel.DRAWER_BACKDROP_OPACITY_MIN,
        SettingsModel.DRAWER_BACKDROP_OPACITY_MAX,
        SettingsModel.DRAWER_BACKDROP_OPACITY_STEP,
        "%"
    ),
    DRAWER_BACKDROP_BLUR_RADIUS(
        LivePreviewGroup.DRAWER,
        SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MIN,
        SettingsModel.DRAWER_BACKDROP_BLUR_RADIUS_MAX,
        1,
        "dp"
    );

    companion object {
        /** Explicit Settings row-id -> [LivePreviewTarget] routing table (never positional). */
        private val ROW_ID_MAP: Map<String, LivePreviewTarget> = mapOf(
            // Home Grid & Corners
            "grid_preset" to HOME_COLS,
            "grid_cols" to HOME_COLS,
            "grid_rows" to HOME_ROWS,
            "grid_aspect" to HOME_ROWS,
            "grid_gap" to HOME_GAP,
            "gap_linked" to HOME_GAP,
            "gap_x" to HOME_GAP_X,
            "gap_y" to HOME_GAP_Y,
            "grid_margin" to HOME_MARGIN_ALL,
            "margin_left" to HOME_MARGIN_LEFT,
            "margin_right" to HOME_MARGIN_RIGHT,
            "margin_top" to HOME_MARGIN_TOP,
            "margin_bottom" to HOME_MARGIN_BOTTOM,
            "grid_radius" to HOME_TILE_RADIUS,
            "screen_corner_enabled" to HOME_SCREEN_CORNER_RADIUS,
            "screen_corner_radius" to HOME_SCREEN_CORNER_RADIUS,

            // Tile Layer & Focus
            "layer_preset" to BG_OPACITY,
            "bg_opacity" to BG_OPACITY,
            "fg_opacity" to FG_OPACITY,
            "text_shadow" to BG_OPACITY,
            "text_stroke" to BG_OPACITY,
            "icon_shadow" to BG_OPACITY,
            "hide_icons" to BG_OPACITY,
            "focus_style" to FOCUS_WIDTH,
            "focus_width" to FOCUS_WIDTH,
            "focus_opacity" to FOCUS_OPACITY,
            "focus_radius" to FOCUS_RADIUS,
            "focus_scale" to FOCUS_SCALE,
            "focus_shadow" to FOCUS_WIDTH,
            "focus_anim" to FOCUS_DURATION,
            "focus_ms" to FOCUS_DURATION,

            // App Drawer
            "drawer_icon_size" to DRAWER_ICON_SIZE,
            "drawer_cols" to DRAWER_COLS,
            "drawer_rows" to DRAWER_ROWS,
            "drawer_follow_home_corner" to DRAWER_TILE_CORNER,
            "drawer_tile_corner" to DRAWER_TILE_CORNER,
            "drawer_backdrop_opacity" to DRAWER_BACKDROP_OPACITY,
            "drawer_backdrop_blur_radius" to DRAWER_BACKDROP_BLUR_RADIUS,
            "drawer_backdrop_color_mode" to DRAWER_BACKDROP_OPACITY
        )

        /** Resolves any Settings row id into its exact [LivePreviewTarget], or `null` if not live-previewable. */
        fun fromRowId(rowId: String): LivePreviewTarget? = ROW_ID_MAP[rowId]

        /** All preference keys touched by each [LivePreviewGroup] for lossless pre-session snapshotting. */
        fun snapshotKeysFor(group: LivePreviewGroup): List<String> = when (group) {
            LivePreviewGroup.HOME_GRID -> listOf(
                "cols", "rows",
                SettingsModel.KEY_GAP_X, SettingsModel.KEY_GAP_Y, SettingsModel.KEY_GAP_LINKED,
                "marginLeft", "left", "marginRight", "right",
                "marginTop", "top", "marginBottom", "bottom",
                "visual.radius",
                SettingsModel.KEY_SCREEN_CORNER_ENABLED, SettingsModel.KEY_SCREEN_CORNER_RADIUS
            )
            LivePreviewGroup.TILE_LAYER -> listOf(
                FocusAndLayerConfig.KEY_BG_OPACITY,
                FocusAndLayerConfig.KEY_FG_OPACITY,
                FocusAndLayerConfig.KEY_FOCUS_STROKE_DP,
                FocusAndLayerConfig.KEY_FOCUS_OPACITY,
                FocusAndLayerConfig.KEY_FOCUS_RADIUS_DP,
                FocusAndLayerConfig.KEY_FOCUS_SCALE,
                FocusAndLayerConfig.KEY_FOCUS_ANIM_MS
            )
            LivePreviewGroup.DRAWER -> listOf(
                DrawerPrefs.KEY_ICON_SIZE_PCT,
                DrawerPrefs.KEY_COLS, "drawer.cols",
                DrawerPrefs.KEY_ROWS, "drawer.rows",
                DrawerPrefs.KEY_FOLLOW_HOME_CORNER,
                DrawerPrefs.KEY_TILE_CORNER,
                SettingsModel.KEY_DRAWER_BACKDROP_OPACITY,
                SettingsModel.KEY_DRAWER_BACKDROP_BLUR_RADIUS
            )
        }
    }
}

/**
 * Pure-JVM SharedPreferences key snapshot that restores exact pre-session values
 * (including absent keys) on Cancel so no untouched or asymmetric preference is ever corrupted.
 */
class LivePreviewPrefsSnapshot private constructor(
    private val keys: List<String>,
    private val captured: Map<String, Any?>
) {
    fun restore(prefs: SharedPreferences) {
        val e = prefs.edit()
        for (k in keys) {
            val v = captured[k]
            when (v) {
                null -> e.remove(k)
                is Int -> e.putInt(k, v)
                is Boolean -> e.putBoolean(k, v)
                is String -> e.putString(k, v)
                is Float -> e.putFloat(k, v)
                is Long -> e.putLong(k, v)
            }
        }
        e.apply()
    }

    companion object {
        fun capture(prefs: SharedPreferences, keys: List<String>): LivePreviewPrefsSnapshot {
            val all = prefs.all
            val map = LinkedHashMap<String, Any?>(keys.size)
            for (k in keys) {
                map[k] = if (all.containsKey(k)) all[k] else null
            }
            return LivePreviewPrefsSnapshot(keys.toList(), map)
        }
    }
}

/**
 * Pure-JVM controller driving [LivePreviewOverlay] state, target routing, bounded stepping,
 * digit entry, live reset, and lossless selective/transactional rollback on Cancel.
 */
class LivePreviewSession(
    val items: List<LivePreviewOverlay.PreviewParam>,
    initialTarget: LivePreviewTarget,
    private val onRollbackSession: (() -> Unit)? = null
) {
    private val initialValues: IntArray = IntArray(items.size) { items[it].get() }
    private val modifiedOrder = LinkedHashSet<Int>()

    var activeIndex: Int = resolveInitialIndex(items, initialTarget)
        private set

    var numericBuffer: String = ""
        private set

    val activeParam: LivePreviewOverlay.PreviewParam?
        get() = items.getOrNull(activeIndex)

    val activeTarget: LivePreviewTarget?
        get() = activeParam?.target

    val hasModifications: Boolean
        get() = modifiedOrder.isNotEmpty()

    fun stepActive(dir: Int, repeatCount: Int = 0): Int? {
        val item = activeParam ?: return null
        val mult = when {
            repeatCount > 12 -> 5
            repeatCount > 5 -> 2
            else -> 1
        }
        numericBuffer = ""
        val next = (item.get() + dir * item.step * mult).coerceIn(item.min, item.max)
        item.set(next)
        modifiedOrder.add(activeIndex)
        return next
    }

    fun switchTarget(delta: Int): LivePreviewOverlay.PreviewParam? {
        if (items.isEmpty()) return null
        numericBuffer = ""
        activeIndex = ((activeIndex + delta) % items.size + items.size) % items.size
        return items[activeIndex]
    }

    fun appendDigit(digit: Int): Int? {
        val item = activeParam ?: return null
        val cand = (numericBuffer + digit.toString()).take(4)
        val v = cand.toIntOrNull() ?: return null
        numericBuffer = cand
        val clamped = v.coerceIn(item.min, item.max)
        item.set(clamped)
        modifiedOrder.add(activeIndex)
        return clamped
    }

    /** Removes the last typed digit; returns true if a digit was consumed, false if buffer was empty. */
    fun backspaceDigit(): Boolean {
        if (numericBuffer.isEmpty()) return false
        numericBuffer = numericBuffer.dropLast(1)
        val item = activeParam
        if (item != null) {
            val v = numericBuffer.toIntOrNull()
            if (v != null) {
                item.set(v.coerceIn(item.min, item.max))
                modifiedOrder.add(activeIndex)
            }
        }
        return true
    }

    /** Resets all modified values in-place back to their pre-session snapshot without exiting preview. */
    fun resetAll() {
        numericBuffer = ""
        rollbackModified()
    }

    /** Finalizes session: keeps modifications when [commit] is true; atomically reverts when false. */
    fun finish(commit: Boolean) {
        numericBuffer = ""
        if (!commit) {
            rollbackModified()
        }
    }

    private fun rollbackModified() {
        if (onRollbackSession != null) {
            onRollbackSession.invoke()
            modifiedOrder.clear()
            return
        }
        // Only touch parameters that were actually modified (in reverse order), never clobbering
        // untouched sibling parameters like `cols` or asymmetric margins/gaps.
        for (idx in modifiedOrder.toList().asReversed()) {
            val item = items.getOrNull(idx) ?: continue
            item.set(initialValues[idx])
        }
        modifiedOrder.clear()
    }

    companion object {
        fun resolveInitialIndex(
            items: List<LivePreviewOverlay.PreviewParam>,
            requested: LivePreviewTarget
        ): Int {
            if (items.isEmpty()) return 0
            val exact = items.indexOfFirst { it.target == requested }
            return if (exact >= 0) exact else 0
        }
    }
}
