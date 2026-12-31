package zes.grh.core.grid

import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONObject

/** Eight physical-key focus visual styles. */
enum class FocusVisualStyle(val id: Int) {
    SOLID_FILL(0),
    TRANSLUCENT_FILL(1),
    SINGLE_BORDER(2),
    DOUBLE_BORDER(3),
    BRIGHTNESS_SHIFT(4),
    SLIGHT_SCALE(5),
    ELEVATION_SHADOW(6),
    FILL_AND_BORDER(7);

    companion object {
        fun fromId(id: Int): FocusVisualStyle = values().firstOrNull { it.id == id } ?: FILL_AND_BORDER
    }
}

/** Six independent focus-highlight transition animation styles. */
enum class FocusMoveAnim(val id: Int) {
    NONE(0),
    FADE(1),
    GLIDE(2),
    SPRING_GLIDE(3),
    SCALE_SWITCH(4),
    GLIDE_AND_SCALE(5);

    companion object {
        fun fromId(id: Int): FocusMoveAnim = values().firstOrNull { it.id == id } ?: GLIDE
    }
}

/** Six layered tile appearance presets. */
enum class TileLayerPreset(val id: Int) {
    FULL_TILE(0),               // bg=100%, fg=100%, icon+label
    TRANSLUCENT_TILE(1),        // bg=55%, fg=100%
    TRANSPARENT_BACKGROUND(2),  // bg=0% (zero fill/border/shadow/relief/glass), fg=100%
    ICON_ONLY(3),               // bg=0%, labels hidden
    LABEL_ONLY(4),              // bg=0%, icons hidden
    WIDGET_FOREGROUND_ONLY(5);  // bg=0%, crisp widget foreground + text shadow

    companion object {
        fun fromId(id: Int): TileLayerPreset = values().firstOrNull { it.id == id } ?: FULL_TILE
    }
}

/** Where to show the focused app name when Focus Info Reveal is enabled. */
enum class FocusRevealPlacement(val id: Int) {
    INSIDE_TILE(0),
    BELOW_TILE(1),
    ABOVE_SOFTKEY(2);

    companion object {
        fun fromId(id: Int): FocusRevealPlacement = values().firstOrNull { it.id == id } ?: ABOVE_SOFTKEY
    }
}

/** 4 selectable numeric shortcut badge visual styles (applied on Home & Drawer Grid, never Drawer List). */
enum class ShortcutBadgeStyle(val id: Int) {
    /** 0: Calm, clean Light Blue badge (`浅蓝色`) with proportional focus darkening. */
    BLUE(0),
    /** 1: Translucent grey fill with crisp white numeral (built-in factory default). */
    TRANSLUCENT_GREY(1),
    /** 2: Opaque solid black fill with crisp white numeral. */
    SOLID_BLACK(2),
    /** 3: Opaque solid orange fill with crisp high-contrast white numeral (WCAG AA >= 4.5:1). */
    SOLID_ORANGE(3);

    /**
     * Zero-allocation background ARGB color for [onDraw].
     * When [focused] is true, darkens proportionally while preserving hue and high contrast
     * (never washes out to pale grey/white).
     */
    fun fillColor(badgeAlpha: Int, accentBlue: Int = DEFAULT_BLUE, focused: Boolean = false): Int {
        val a = badgeAlpha.coerceIn(30, 255)
        return when (this) {
            BLUE -> {
                val baseRgb = if (focused) darkenRgb(accentBlue, 0.34f) else (accentBlue and 0x00FFFFFF)
                val effA = if (focused) ((a * 290) / 255).coerceIn(170, 255) else a
                (effA shl 24) or baseRgb
            }
            TRANSLUCENT_GREY -> {
                if (focused) {
                    val effA = ((a * 228) / 255).coerceIn(120, 244)
                    (effA shl 24) or 0x002B323A
                } else {
                    val effA = ((a * 172) / 255).coerceIn(52, 204)
                    (effA shl 24) or 0x0058626E
                }
            }
            SOLID_BLACK -> if (focused) 0xFF07080A.toInt() else 0xFF1F232A.toInt()
            SOLID_ORANGE -> if (focused) 0xFFA63610.toInt() else 0xFFE05A2B.toInt()
        }
    }

    /** Zero-allocation numeral text ARGB color for [onDraw]. */
    fun textColor(badgeAlpha: Int, focused: Boolean = false): Int = when {
        focused -> Color.WHITE
        this == SOLID_BLACK || this == SOLID_ORANGE -> Color.WHITE
        else -> (badgeAlpha.coerceIn(210, 255) shl 24) or 0x00FFFFFF
    }

    /** Zero-allocation subtle border ring ARGB color for [onDraw]. */
    fun ringColor(badgeAlpha: Int, focused: Boolean = false): Int = when (this) {
        TRANSLUCENT_GREY -> if (focused) 0x88FFFFFF.toInt() else 0x55FFFFFF
        SOLID_BLACK -> if (focused) 0x80FFFFFF.toInt() else 0x44FFFFFF
        SOLID_ORANGE -> if (focused) 0x88FFFFFF.toInt() else 0x44FFFFFF
        BLUE -> {
            val ra = if (focused) 140 else (badgeAlpha * 95 / 255).coerceIn(48, 125)
            (ra shl 24) or 0x00FFFFFF
        }
    }

    companion object {
        /** Calm sky/light blue (`浅蓝色`) replacing the overly saturated royal blue. */
        const val DEFAULT_BLUE: Int = 0xFF549AE0.toInt()
        val DEFAULT: ShortcutBadgeStyle = TRANSLUCENT_GREY

        fun fromId(id: Int): ShortcutBadgeStyle = values().firstOrNull { it.id == id } ?: DEFAULT

        /** Zero-allocation proportional RGB darkening helper (preserves hue). */
        internal fun darkenRgb(argb: Int, factor: Float): Int {
            val keep = (1f - factor.coerceIn(0f, 0.85f))
            val r = (((argb shr 16) and 0xFF) * keep).toInt().coerceIn(0, 255)
            val g = (((argb shr 8) and 0xFF) * keep).toInt().coerceIn(0, 255)
            val b = ((argb and 0xFF) * keep).toInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }
    }
}

/** Per-tile background/foreground override stored cleanly in JSON. */
data class PerTileLayerOverride(
    val bgOpacity: Int? = null,      // 0..100
    val bgColor: Int? = null,        // 0 = theme
    val fgOpacity: Int? = null,      // 0..100
    val hideIcon: Boolean? = null,
    val hideLabel: Boolean? = null
)

/**
 * Persistent configuration for three-layer tile rendering, focus visuals/animations,
 * numeric badges, and granular UI animation switches.
 */
class FocusAndLayerConfig(private val prefs: SharedPreferences) {
    // --- Layer 1 & 2: Independent Background & Foreground ---
    var bgOpacity: Int = prefs.getInt(KEY_BG_OPACITY, 100).coerceIn(0, 100)
    var fgOpacity: Int = prefs.getInt(KEY_FG_OPACITY, 100).coerceIn(0, 100)
    var textShadow: Boolean = prefs.getBoolean(KEY_TEXT_SHADOW, false)
    var textStroke: Boolean = prefs.getBoolean(KEY_TEXT_STROKE, false)
    var iconShadow: Boolean = prefs.getBoolean(KEY_ICON_SHADOW, false)
    var hideIconsGlobal: Boolean = prefs.getBoolean(KEY_HIDE_ICONS, false)

    // --- Layer 3: Focus Visuals & Gliding Animation ---
    var focusStyle: FocusVisualStyle = FocusVisualStyle.fromId(prefs.getInt(KEY_FOCUS_STYLE, FocusVisualStyle.FILL_AND_BORDER.id))
    /** 0 = follow accent color. */
    var focusColor: Int = prefs.getInt(KEY_FOCUS_COLOR, 0)
    var focusStrokeDp: Int = prefs.getInt(KEY_FOCUS_STROKE_DP, DEFAULT_FOCUS_STROKE_DP).coerceIn(1, 8)
    var focusOpacity: Int = prefs.getInt(KEY_FOCUS_OPACITY, DEFAULT_FOCUS_OPACITY).coerceIn(10, 100)
    /** -1 = follow tile corner radius. */
    var focusRadiusDp: Int = prefs.getInt(KEY_FOCUS_RADIUS_DP, -1).coerceIn(-1, 32)
    var focusScalePercent: Int = prefs.getInt(KEY_FOCUS_SCALE, DEFAULT_FOCUS_SCALE_PCT).coerceIn(100, 115)
    var focusShadow: Boolean = prefs.getBoolean(KEY_FOCUS_SHADOW, true)
    /** 0 = auto contrast ink. */
    var focusTextColor: Int = prefs.getInt(KEY_FOCUS_TEXT_COLOR, 0)

    var focusMoveAnim: FocusMoveAnim = FocusMoveAnim.fromId(prefs.getInt(KEY_FOCUS_ANIM, FocusMoveAnim.GLIDE.id))
    var focusAnimDurationMs: Int = prefs.getInt(KEY_FOCUS_ANIM_MS, 120).coerceIn(50, 500)

    // Focus Info Reveal (default OFF)
    var focusInfoReveal: Boolean = prefs.getBoolean(KEY_FOCUS_REVEAL, false)
    var focusRevealPlacement: FocusRevealPlacement = FocusRevealPlacement.fromId(
        prefs.getInt(KEY_FOCUS_REVEAL_PLACE, FocusRevealPlacement.ABOVE_SOFTKEY.id)
    )

    // --- Numeric Shortcut Badges & Action Mode ---
    var showNumericBadges: Boolean = prefs.getBoolean(KEY_NUM_BADGES, false)
    var badgeStyle: ShortcutBadgeStyle = ShortcutBadgeStyle.fromId(prefs.getInt(KEY_NUM_BADGE_STYLE, ShortcutBadgeStyle.DEFAULT.id))
    var badgeTopRight: Boolean = prefs.getBoolean(KEY_NUM_BADGE_RIGHT, false)
    var badgeSizeSp: Int = prefs.getInt(KEY_NUM_BADGE_SP, 10).coerceIn(8, 16)
    var badgeOpacity: Int = prefs.getInt(KEY_NUM_BADGE_ALPHA, 82).coerceIn(20, 100)
    /** true = Direct Launch; false = Move Focus Only. */
    var numericDirectLaunch: Boolean = prefs.getBoolean(KEY_NUM_DIRECT_LAUNCH, true)
    /** true = Any covered cell launches multi-cell tile; false = Top-left cell only. */
    var numericMultiCellAny: Boolean = prefs.getBoolean(KEY_NUM_MULTI_ANY, true)
    var largeGridNumericMode: LargeGridNumericMode = LargeGridNumericMode.fromId(
        prefs.getInt(KEY_NUM_LARGE_MODE, LargeGridNumericMode.FIRST_12_CELLS.id)
    )
    /** When true in Home Selection State, numeric keys act as Name/Pinyin/Kana quick pick instead of positional. */
    var homeNumericNamePick: Boolean = prefs.getBoolean(KEY_NUM_HOME_NAME_PICK, false)

    // --- Navigation & Low-Performance Mode ---
    var wrapRowEdges: Boolean = prefs.getBoolean(KEY_WRAP_EDGES, false)
    var lowPerfMode: Boolean = prefs.getBoolean(KEY_LOW_PERF, false)
    var movePlacementMode: MovePlacementMode = MovePlacementMode.fromId(
        prefs.getInt(KEY_MOVE_MODE, zes.grh.garaho.FactoryDefaults.MOVE_MODE)
    )

    // Granular UI animation switches
    var animFocusMove: Boolean = prefs.getBoolean(KEY_ANIM_FOCUS, true)
    var animMenuSelect: Boolean = prefs.getBoolean(KEY_ANIM_MENU, true)
    var animOkPress: Boolean = prefs.getBoolean(KEY_ANIM_OK, true)
    var animSoftkeyFeedback: Boolean = prefs.getBoolean(KEY_ANIM_SOFTKEY, true)
    var animVerticalScroll: Boolean = prefs.getBoolean(KEY_ANIM_SCROLL, true)
    /** Subtle overscroll / edge bounce for vertical lists (independent from scroll animation). */
    var animScrollBounce: Boolean = prefs.getBoolean(KEY_ANIM_SCROLL_BOUNCE, true)

    val perTileOverrides = linkedMapOf<String, PerTileLayerOverride>()

    init {
        loadPerTileOverrides()
    }

    private fun loadPerTileOverrides() {
        perTileOverrides.clear()
        runCatching {
            val root = JSONObject(prefs.getString(KEY_TILE_OVERRIDES, "{}") ?: "{}")
            val it = root.keys()
            while (it.hasNext()) {
                val id = it.next()
                val o = root.optJSONObject(id) ?: continue
                perTileOverrides[id] = PerTileLayerOverride(
                    bgOpacity = if (o.has("bgOpacity")) o.optInt("bgOpacity").coerceIn(0, 100) else null,
                    bgColor = if (o.has("bgColor")) o.optInt("bgColor") else null,
                    fgOpacity = if (o.has("fgOpacity")) o.optInt("fgOpacity").coerceIn(0, 100) else null,
                    hideIcon = if (o.has("hideIcon")) o.optBoolean("hideIcon") else null,
                    hideLabel = if (o.has("hideLabel")) o.optBoolean("hideLabel") else null
                )
            }
        }
    }

    fun effectiveBgOpacity(tileId: String): Int =
        (perTileOverrides[tileId]?.bgOpacity ?: bgOpacity).coerceIn(0, 100)

    fun effectiveFgOpacity(tileId: String): Int =
        (perTileOverrides[tileId]?.fgOpacity ?: fgOpacity).coerceIn(0, 100)

    fun effectiveBgColor(tileId: String): Int? =
        perTileOverrides[tileId]?.bgColor?.takeIf { it != 0 }

    fun setTileOverride(tileId: String, override: PerTileLayerOverride?) {
        if (override == null) perTileOverrides.remove(tileId) else perTileOverrides[tileId] = override
        save()
    }

    fun applyLayerPreset(preset: TileLayerPreset) {
        when (preset) {
            TileLayerPreset.FULL_TILE -> {
                bgOpacity = 100; fgOpacity = 100; hideIconsGlobal = false
                prefs.edit().putBoolean("labels", true).apply()
            }
            TileLayerPreset.TRANSLUCENT_TILE -> {
                bgOpacity = 55; fgOpacity = 100; hideIconsGlobal = false
                prefs.edit().putBoolean("labels", true).apply()
            }
            TileLayerPreset.TRANSPARENT_BACKGROUND -> {
                bgOpacity = 0; fgOpacity = 100; textShadow = true; iconShadow = true; hideIconsGlobal = false
                prefs.edit().putBoolean("labels", true).apply()
            }
            TileLayerPreset.ICON_ONLY -> {
                bgOpacity = 0; fgOpacity = 100; iconShadow = true; hideIconsGlobal = false
                prefs.edit().putBoolean("labels", false).apply()
            }
            TileLayerPreset.LABEL_ONLY -> {
                bgOpacity = 0; fgOpacity = 100; textShadow = true; hideIconsGlobal = true
                prefs.edit().putBoolean("labels", true).apply()
            }
            TileLayerPreset.WIDGET_FOREGROUND_ONLY -> {
                bgOpacity = 0; fgOpacity = 100; textShadow = true; textStroke = false; iconShadow = true
            }
        }
        save()
    }

    fun save() {
        val ovJson = JSONObject()
        for ((id, ov) in perTileOverrides) {
            val o = JSONObject()
            ov.bgOpacity?.let { o.put("bgOpacity", it) }
            ov.bgColor?.let { o.put("bgColor", it) }
            ov.fgOpacity?.let { o.put("fgOpacity", it) }
            ov.hideIcon?.let { o.put("hideIcon", it) }
            ov.hideLabel?.let { o.put("hideLabel", it) }
            ovJson.put(id, o)
        }
        prefs.edit()
            .putInt(KEY_BG_OPACITY, bgOpacity.coerceIn(0, 100))
            .putInt(KEY_FG_OPACITY, fgOpacity.coerceIn(0, 100))
            .putBoolean(KEY_TEXT_SHADOW, textShadow)
            .putBoolean(KEY_TEXT_STROKE, textStroke)
            .putBoolean(KEY_ICON_SHADOW, iconShadow)
            .putBoolean(KEY_HIDE_ICONS, hideIconsGlobal)
            .putInt(KEY_FOCUS_STYLE, focusStyle.id)
            .putInt(KEY_FOCUS_COLOR, focusColor)
            .putInt(KEY_FOCUS_STROKE_DP, focusStrokeDp.coerceIn(1, 8))
            .putInt(KEY_FOCUS_OPACITY, focusOpacity.coerceIn(10, 100))
            .putInt(KEY_FOCUS_RADIUS_DP, focusRadiusDp.coerceIn(-1, 32))
            .putInt(KEY_FOCUS_SCALE, focusScalePercent.coerceIn(100, 115))
            .putBoolean(KEY_FOCUS_SHADOW, focusShadow)
            .putInt(KEY_FOCUS_TEXT_COLOR, focusTextColor)
            .putInt(KEY_FOCUS_ANIM, focusMoveAnim.id)
            .putInt(KEY_FOCUS_ANIM_MS, focusAnimDurationMs.coerceIn(50, 500))
            .putBoolean(KEY_FOCUS_REVEAL, focusInfoReveal)
            .putInt(KEY_FOCUS_REVEAL_PLACE, focusRevealPlacement.id)
            .putBoolean(KEY_NUM_BADGES, showNumericBadges)
            .putInt(KEY_NUM_BADGE_STYLE, badgeStyle.id)
            .putBoolean(KEY_NUM_BADGE_RIGHT, badgeTopRight)
            .putInt(KEY_NUM_BADGE_SP, badgeSizeSp.coerceIn(8, 16))
            .putInt(KEY_NUM_BADGE_ALPHA, badgeOpacity.coerceIn(20, 100))
            .putBoolean(KEY_NUM_DIRECT_LAUNCH, numericDirectLaunch)
            .putBoolean(KEY_NUM_MULTI_ANY, numericMultiCellAny)
            .putInt(KEY_NUM_LARGE_MODE, largeGridNumericMode.id)
            .putBoolean(KEY_NUM_HOME_NAME_PICK, homeNumericNamePick)
            .putBoolean(KEY_WRAP_EDGES, wrapRowEdges)
            .putBoolean(KEY_LOW_PERF, lowPerfMode)
            .putInt(KEY_MOVE_MODE, movePlacementMode.id)
            .putBoolean(KEY_ANIM_FOCUS, animFocusMove)
            .putBoolean(KEY_ANIM_MENU, animMenuSelect)
            .putBoolean(KEY_ANIM_OK, animOkPress)
            .putBoolean(KEY_ANIM_SOFTKEY, animSoftkeyFeedback)
            .putBoolean(KEY_ANIM_SCROLL, animVerticalScroll)
            .putBoolean(KEY_ANIM_SCROLL_BOUNCE, animScrollBounce)
            .putString(KEY_TILE_OVERRIDES, ovJson.toString())
            .apply()
    }

    companion object {
        const val DEFAULT_FOCUS_STROKE_DP = 1
        const val DEFAULT_FOCUS_OPACITY = 50
        const val DEFAULT_FOCUS_SCALE_PCT = 105
        const val KEY_BG_OPACITY = "tile.bgOpacity"
        const val KEY_FG_OPACITY = "tile.fgOpacity"
        const val KEY_TEXT_SHADOW = "tile.textShadow"
        const val KEY_TEXT_STROKE = "tile.textStroke"
        const val KEY_ICON_SHADOW = "tile.iconShadow"
        const val KEY_HIDE_ICONS = "tile.hideIcons"
        const val KEY_TILE_OVERRIDES = "tile.layerOverrides"
        const val KEY_FOCUS_STYLE = "focus.style"
        const val KEY_FOCUS_COLOR = "focus.color"
        const val KEY_FOCUS_STROKE_DP = "focus.strokeDp"
        const val KEY_FOCUS_OPACITY = "focus.opacity"
        const val KEY_FOCUS_RADIUS_DP = "focus.radiusDp"
        const val KEY_FOCUS_SCALE = "focus.scalePct"
        const val KEY_FOCUS_SHADOW = "focus.shadow"
        const val KEY_FOCUS_TEXT_COLOR = "focus.textColor"
        const val KEY_FOCUS_ANIM = "focus.anim"
        const val KEY_FOCUS_ANIM_MS = "focus.animMs"
        const val KEY_FOCUS_REVEAL = "focus.infoReveal"
        const val KEY_FOCUS_REVEAL_PLACE = "focus.infoRevealPlace"
        const val KEY_NUM_BADGES = "num.badges"
        const val KEY_NUM_BADGE_STYLE = "num.badgeStyle"
        const val KEY_NUM_BADGE_RIGHT = "num.badgeRight"
        const val KEY_NUM_BADGE_SP = "num.badgeSp"
        const val KEY_NUM_BADGE_ALPHA = "num.badgeAlpha"
        const val KEY_NUM_DIRECT_LAUNCH = "num.directLaunch"
        const val KEY_NUM_MULTI_ANY = "num.multiCellAny"
        const val KEY_NUM_LARGE_MODE = "num.largeMode"
        const val KEY_NUM_HOME_NAME_PICK = "num.homeNamePick"
        const val KEY_WRAP_EDGES = "nav.wrapRowEdges"
        const val KEY_LOW_PERF = "perf.lowSpecMode"
        const val KEY_MOVE_MODE = "edit.moveMode"
        const val KEY_ANIM_FOCUS = "anim.focusMove"
        const val KEY_ANIM_MENU = "anim.menuSelect"
        const val KEY_ANIM_OK = "anim.okPress"
        const val KEY_ANIM_SOFTKEY = "anim.softkeyFeedback"
        const val KEY_ANIM_SCROLL = "anim.verticalScroll"
        const val KEY_ANIM_SCROLL_BOUNCE = "anim.scrollBounce"
        /** Classic KYF42-inspired blue-white dual-stroke highlight reference colors. */
        const val STATUS_BAR_OUTER_BLUE = 0xFF2563EB.toInt()
        const val STATUS_BAR_INNER_WHITE = Color.WHITE
    }
}
