package zes.grh.garaho

import zes.grh.R
import zes.grh.core.Localization

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.core.anim.Fx
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusFrameRenderer
import zes.grh.core.grid.FocusMoveAnim
import zes.grh.core.grid.FocusNavigator
import zes.grh.core.grid.ScrollAxisPolicy
import zes.grh.core.grid.ShortcutBadgeStyle
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.BackdropBlurCache
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.core.theme.Material
import zes.grh.core.theme.ThemePolicy
import zes.grh.core.theme.readableOn
import zes.grh.ui.launcher.App
import zes.grh.ui.launcher.Home
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Single source of truth for App Drawer & Shortcut Indicator preferences shared by
 * [GarahoDrawerView], [GarahoSettingsScreen], [Backup], and pure-JVM unit tests.
 */
object DrawerPrefs {
    const val KEY_MODE = "garaho.drawer.mode"          // 0 = Grid, 1 = List
    const val KEY_LEGACY_LIST = "drawer.listMode"      // legacy boolean mirror
    const val KEY_COLS = "garaho.drawer.cols"
    const val KEY_ROWS = "garaho.drawer.rows"
    const val KEY_SORT = "garaho.drawer.sort"          // 0 = Reading, 1 = Free
    const val KEY_CN_MODE = "garaho.sort.cnMode"
    const val KEY_JP_MODE = "garaho.sort.jpMode"
    const val KEY_DIGITS_TOP = "garaho.sort.digitsTop"
    const val KEY_ICON_SIZE_PCT = "garaho.drawer.iconSizePct"
    const val MIN_ICON_SIZE_PCT = 40
    const val MAX_ICON_SIZE_PCT = 130
    const val DEFAULT_ICON_SIZE_PCT = 100
    /** Independent App Drawer open/close transition switches (both default on). */
    const val KEY_OPEN_ANIM = "garaho.drawer.openAnim"
    const val KEY_CLOSE_ANIM = "garaho.drawer.closeAnim"
    const val KEY_OPEN_STYLE = "garaho.drawer.openStyle"
    const val KEY_CLOSE_STYLE = "garaho.drawer.closeStyle"
    const val DEFAULT_OPEN_ANIM = true
    const val DEFAULT_CLOSE_ANIM = true
    /** When true the top header hint bar is hidden (header height becomes 0). */
    const val KEY_HIDE_TOP_HINT = "garaho.drawer.hideTopHint"
    // Custom drawer backdrop (all optional; defaults preserve the themed backdrop).
    const val KEY_BACKDROP_OPACITY = "garaho.drawer.backdropOpacity"
    const val KEY_BACKDROP_BLUR = "garaho.drawer.backdropBlur"
    const val KEY_BACKDROP_BLUR_RADIUS = "garaho.drawer.backdropBlurRadius"
    const val KEY_BACKDROP_COLOR_MODE = "garaho.drawer.backdropColorMode"
    const val KEY_BACKDROP_CUSTOM_COLOR = "garaho.drawer.backdropCustomColor"
    const val DEFAULT_BACKDROP_OPACITY = 100
    const val DEFAULT_BACKDROP_BLUR = false
    const val DEFAULT_BACKDROP_BLUR_RADIUS = 15
    const val DEFAULT_BACKDROP_COLOR_MODE = 0
    val DEFAULT_BACKDROP_CUSTOM_COLOR: Int = 0xFF1A1D24.toInt()

    fun isListMode(p: SharedPreferences): Boolean =
        if (p.contains(KEY_MODE)) p.getInt(KEY_MODE, 0) == 1
        else p.getBoolean(KEY_LEGACY_LIST, false)

    fun setListMode(p: SharedPreferences, listMode: Boolean) {
        p.edit()
            .putInt(KEY_MODE, if (listMode) 1 else 0)
            .putBoolean(KEY_LEGACY_LIST, listMode)
            .apply()
    }

    fun cols(p: SharedPreferences): Int =
        (if (p.contains(KEY_COLS)) p.getInt(KEY_COLS, 3) else p.getInt("drawer.cols", 3)).coerceIn(1, 8)

    fun setCols(p: SharedPreferences, value: Int) {
        val c = value.coerceIn(1, 8)
        p.edit().putInt(KEY_COLS, c).putInt("drawer.cols", c).apply()
    }

    fun rows(p: SharedPreferences): Int =
        (if (p.contains(KEY_ROWS)) p.getInt(KEY_ROWS, 4) else p.getInt("drawer.rows", 4)).coerceIn(1, 8)

    fun setRows(p: SharedPreferences, value: Int) {
        val r = value.coerceIn(1, 8)
        p.edit().putInt(KEY_ROWS, r).putInt("drawer.rows", r).apply()
    }

    fun sortMode(p: SharedPreferences): Int {
        val raw = if (p.contains(KEY_SORT)) p.getInt(KEY_SORT, 0) else p.getInt("drawerMode", 0)
        return if (raw == 1) 1 else 0
    }

    fun setSortMode(p: SharedPreferences, mode: Int) {
        val m = if (mode == 1) 1 else 0
        p.edit().putInt(KEY_SORT, m).putInt("drawerMode", m).apply()
    }

    fun cnKanaMode(p: SharedPreferences): Int =
        if (p.contains(KEY_CN_MODE)) p.getInt(KEY_CN_MODE, 0) else p.getInt("drawer.cnKanaMode", 0)

    fun jpSortMode(p: SharedPreferences): Int =
        if (p.contains(KEY_JP_MODE)) p.getInt(KEY_JP_MODE, 0) else p.getInt("drawer.jpSortMode", 0)

    fun digitsTop(p: SharedPreferences): Boolean =
        if (p.contains(KEY_DIGITS_TOP)) p.getBoolean(KEY_DIGITS_TOP, true) else p.getBoolean("drawer.symbolsTop", false)

    fun iconSizePct(p: SharedPreferences): Int =
        p.getInt(KEY_ICON_SIZE_PCT, DEFAULT_ICON_SIZE_PCT).coerceIn(MIN_ICON_SIZE_PCT, MAX_ICON_SIZE_PCT)

    fun setIconSizePct(p: SharedPreferences, pct: Int) {
        p.edit().putInt(KEY_ICON_SIZE_PCT, pct.coerceIn(MIN_ICON_SIZE_PCT, MAX_ICON_SIZE_PCT)).apply()
    }

    fun showShortcutIndicators(p: SharedPreferences): Boolean =
        p.getBoolean(FocusAndLayerConfig.KEY_NUM_BADGES, false)

    fun setShowShortcutIndicators(p: SharedPreferences, show: Boolean) {
        p.edit().putBoolean(FocusAndLayerConfig.KEY_NUM_BADGES, show).apply()
    }

    fun openAnimEnabled(p: SharedPreferences): Boolean = p.getBoolean(KEY_OPEN_ANIM, DEFAULT_OPEN_ANIM)

    fun setOpenAnimEnabled(p: SharedPreferences, value: Boolean) {
        p.edit().putBoolean(KEY_OPEN_ANIM, value).apply()
    }

    fun closeAnimEnabled(p: SharedPreferences): Boolean = p.getBoolean(KEY_CLOSE_ANIM, DEFAULT_CLOSE_ANIM)

    fun setCloseAnimEnabled(p: SharedPreferences, value: Boolean) {
        p.edit().putBoolean(KEY_CLOSE_ANIM, value).apply()
    }

    fun openStyle(p: SharedPreferences): DrawerAnimStyle =
        DrawerAnimStyle.fromId(p.getInt(KEY_OPEN_STYLE, DrawerAnimStyle.SLIDE_UP.id))

    fun closeStyle(p: SharedPreferences): DrawerAnimStyle =
        DrawerAnimStyle.fromIdClose(p.getInt(KEY_CLOSE_STYLE, DrawerAnimStyle.SLIDE_DOWN.id))

    fun setOpenStyle(p: SharedPreferences, style: DrawerAnimStyle) {
        p.edit().putInt(KEY_OPEN_STYLE, style.id).apply()
    }

    fun setCloseStyle(p: SharedPreferences, style: DrawerAnimStyle) {
        p.edit().putInt(KEY_CLOSE_STYLE, style.id).apply()
    }

    /**
     * Effective open/close animation decision: the per-drawer switch must be on, the global
     * `motion.allOff` master switch must be off, and low-spec mode keeps the drawer instant.
     * Kept pure so the precedence is covered by JVM tests.
     */
    fun shouldAnimateOpen(p: SharedPreferences): Boolean =
        openAnimEnabled(p) && Fx.enabled(p) && !p.getBoolean(FocusAndLayerConfig.KEY_LOW_PERF, false)

    fun shouldAnimateClose(p: SharedPreferences): Boolean =
        closeAnimEnabled(p) && Fx.enabled(p) && !p.getBoolean(FocusAndLayerConfig.KEY_LOW_PERF, false)

    fun hideTopHint(p: SharedPreferences): Boolean = p.getBoolean(KEY_HIDE_TOP_HINT, FactoryDefaults.DRAWER_HIDE_TOP_HINT)

    fun setHideTopHint(p: SharedPreferences, hide: Boolean) {
        p.edit().putBoolean(KEY_HIDE_TOP_HINT, hide).apply()
    }

    // Alias names used by the settings screen; same stored key and semantics.
    fun hideTopHintEnabled(p: SharedPreferences): Boolean = hideTopHint(p)

    fun setHideTopHintEnabled(p: SharedPreferences, hide: Boolean) = setHideTopHint(p, hide)

    // ---------- Custom drawer backdrop ----------

    fun backdropOpacity(p: SharedPreferences): Int =
        p.getInt(KEY_BACKDROP_OPACITY, DEFAULT_BACKDROP_OPACITY).coerceIn(0, 100)

    fun setBackdropOpacity(p: SharedPreferences, value: Int) {
        p.edit().putInt(KEY_BACKDROP_OPACITY, value.coerceIn(0, 100)).apply()
    }

    fun backdropBlur(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_BACKDROP_BLUR, DEFAULT_BACKDROP_BLUR)

    fun setBackdropBlur(p: SharedPreferences, value: Boolean) {
        p.edit().putBoolean(KEY_BACKDROP_BLUR, value).apply()
    }

    fun backdropBlurRadius(p: SharedPreferences): Int =
        p.getInt(KEY_BACKDROP_BLUR_RADIUS, DEFAULT_BACKDROP_BLUR_RADIUS).coerceIn(1, 25)

    fun setBackdropBlurRadius(p: SharedPreferences, value: Int) {
        p.edit().putInt(KEY_BACKDROP_BLUR_RADIUS, value.coerceIn(1, 25)).apply()
    }

    /** 0 = Follow theme, 1 = Light preset, 2 = Dark preset, 3 = Custom ARGB. */
    fun backdropColorMode(p: SharedPreferences): Int =
        p.getInt(KEY_BACKDROP_COLOR_MODE, DEFAULT_BACKDROP_COLOR_MODE).coerceIn(0, 3)

    fun setBackdropColorMode(p: SharedPreferences, value: Int) {
        p.edit().putInt(KEY_BACKDROP_COLOR_MODE, value.coerceIn(0, 3)).apply()
    }

    fun backdropCustomColor(p: SharedPreferences): Int =
        p.getInt(KEY_BACKDROP_CUSTOM_COLOR, DEFAULT_BACKDROP_CUSTOM_COLOR)

    fun setBackdropCustomColor(p: SharedPreferences, value: Int) {
        p.edit().putInt(KEY_BACKDROP_CUSTOM_COLOR, value).apply()
    }

    // ---------- Drawer tile corner radius (Follow Home / independent) ----------
    const val KEY_FOLLOW_HOME_CORNER = "drawer.followHomeCornerRadius"
    const val KEY_TILE_CORNER = "drawer.tileCornerRadius"
    const val DEFAULT_FOLLOW_HOME_CORNER = true
    const val DEFAULT_TILE_CORNER_DP = 12
    const val MIN_TILE_CORNER_DP = 0
    const val MAX_TILE_CORNER_DP = 32

    /** True = drawer corners track Home's live `visual.radius`; false = independent drawer radius. */
    fun followHomeCornerRadius(p: SharedPreferences): Boolean =
        runCatching { p.getBoolean(KEY_FOLLOW_HOME_CORNER, DEFAULT_FOLLOW_HOME_CORNER) }
            .getOrDefault(DEFAULT_FOLLOW_HOME_CORNER)

    fun setFollowHomeCornerRadius(p: SharedPreferences, value: Boolean) {
        p.edit().putBoolean(KEY_FOLLOW_HOME_CORNER, value).apply()
    }

    /** Independent drawer tile corner radius in dp, always clamped to 0..32. */
    fun drawerTileCornerRadius(p: SharedPreferences): Int =
        runCatching { p.getInt(KEY_TILE_CORNER, DEFAULT_TILE_CORNER_DP) }
            .getOrDefault(DEFAULT_TILE_CORNER_DP)
            .coerceIn(MIN_TILE_CORNER_DP, MAX_TILE_CORNER_DP)

    fun setDrawerTileCornerRadius(p: SharedPreferences, value: Int) {
        p.edit().putInt(KEY_TILE_CORNER, value.coerceIn(MIN_TILE_CORNER_DP, MAX_TILE_CORNER_DP)).apply()
    }
}

/**
 * Pure-JVM decisions for the App Drawer focus glide, smooth scroll and edge bounce.
 * Kept outside the Android View so gating, clamping and retargeting are fast to test.
 */
object DrawerMotionPolicy {
    const val SCROLL_DURATION_MS = 180L
    const val BOUNCE_DURATION_MS = 200L
    const val FOCUS_DURATION_MIN_MS = 50
    const val FOCUS_DURATION_MAX_MS = 500
    const val BOUNCE_MIN_DP = 4f
    const val BOUNCE_MAX_DP = 12f

    /** Focus glide needs per-drawer motion on, not all-off, not low-spec and a non-NONE style. */
    fun focusGlideEnabled(
        allOff: Boolean,
        lowPerf: Boolean,
        animFocusMove: Boolean,
        moveStyleId: Int
    ): Boolean = !allOff && !lowPerf && animFocusMove && moveStyleId != 0

    fun focusDurationMs(requested: Int): Int =
        requested.coerceIn(FOCUS_DURATION_MIN_MS, FOCUS_DURATION_MAX_MS)

    fun scrollEnabled(allOff: Boolean, lowPerf: Boolean, animVerticalScroll: Boolean): Boolean =
        !allOff && !lowPerf && animVerticalScroll

    fun bounceEnabled(
        allOff: Boolean,
        lowPerf: Boolean,
        animVerticalScroll: Boolean,
        animScrollBounce: Boolean
    ): Boolean = !allOff && !lowPerf && animVerticalScroll && animScrollBounce

    /** 0 disables bounce; otherwise a light 4–12 dp amplitude scaled by `board.bounce` (0..100). */
    fun bounceAmplitudeDp(strength: Int): Float {
        val s = strength.coerceIn(0, 100)
        if (s <= 0) return 0f
        return BOUNCE_MIN_DP + (BOUNCE_MAX_DP - BOUNCE_MIN_DP) * s / 100f
    }

    /**
     * Out-and-back edge bounce: 0 -> peak during the first 35% (ease-out), then settle to 0
     * (ease-in). [from] lets a repeated edge press continue from the current offset.
     */
    fun bounceOffset(from: Float, peak: Float, progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        if (p >= 1f) return 0f
        return if (p < 0.35f) {
            val q = p / 0.35f
            from + (peak - from) * (1f - (1f - q) * (1f - q))
        } else {
            val q = (p - 0.35f) / 0.65f
            peak * (1f - q * q)
        }
    }
}

/**
 * Minimal interruptible scalar tween. [retarget] captures the *current* interpolated value
 * so rapid D-pad input starts from mid-flight instead of queueing or snapping.
 */
class RetargetableTween(initial: Float = 0f) {
    var value: Float = initial
        private set
    private var from: Float = initial
    private var to: Float = initial
    private var startMs: Long = 0L
    var isActive: Boolean = false
        private set

    /** Jump straight to [target] and stop any tween (used for reset/search and instant modes). */
    fun snap(target: Float) {
        value = target
        from = target
        to = target
        startMs = 0L
        isActive = false
    }

    /** @return true when a timed tween is now running toward [target]. */
    fun retarget(target: Float, nowMs: Long, enabled: Boolean): Boolean {
        if (!enabled) {
            snap(target)
            return false
        }
        from = value
        to = target
        startMs = nowMs
        isActive = true
        return true
    }

    fun sample(nowMs: Long, durationMs: Long, ease: (Float) -> Float): Float {
        if (!isActive) return value
        val p = if (durationMs <= 0L) 1f else ((nowMs - startMs).toFloat() / durationMs).coerceIn(0f, 1f)
        value = if (p >= 1f) to else from + (to - from) * ease(p)
        if (p >= 1f) {
            value = to
            isActive = false
        }
        return value
    }
}

/** Pure visibility rules for the optional top hint header and the full-text search banner. */
object DrawerChromePolicy {
    /** Header is fully collapsed (GONE -> 0 height) when hidden. */
    fun headerVisible(hideTopHint: Boolean): Boolean = !hideTopHint

    /**
     * Full-text search banner stays independent of the top hint header and displays in BOTH
     * Grid Mode and List Mode whenever a search query is active.
     */
    fun searchBannerVisible(listMode: Boolean, query: String): Boolean =
        query.isNotBlank()
}

/**
 * Pure-JVM shortcut policy for the App Drawer.
 *
 * List Mode is navigation-only: the numeric/symbol dial keys (0–9, *, #) are consumed with
 * no effect (no numeric search, no language cycle, no text dialog, no item activation).
 * Grid Mode keeps its positional 3×4 numeric quick-launch untouched.
 * Both Grid Mode and List Mode bind the Top-Right softkey (`TOP_RIGHT`) identically to Search.
 */
object DrawerKeyPolicy {
    enum class TopRightAction { OPEN_SEARCH, CLEAR_SEARCH }

    /** Unified TOP_RIGHT softkey action for both Grid Mode and List Mode. */
    fun topRightAction(listMode: Boolean, query: String): TopRightAction =
        if (query.isNotBlank()) TopRightAction.CLEAR_SEARCH else TopRightAction.OPEN_SEARCH

    /** True when [key] is a numeric/symbol shortcut key that List Mode must not act on. */
    fun listIgnores(key: GarahoKey): Boolean = key.isDialChar

    /**
     * Grid Mode positional numeric quick-launch index into the visible drawer entries, or
     * -1 when [key] is not a 3×4 keypad key or falls outside the current page. Grid only.
     */
    fun gridLaunchIndex(key: GarahoKey, topRowIndex: Int, gridCols: Int, gridRows: Int): Int {
        val idx = key.grid3x4Index
        if (idx < 0) return -1
        val pageCap = gridCols * gridRows
        if (gridCols == 3 && gridRows == 3 && idx >= 9) return -1
        if (idx >= min(12, pageCap)) return -1
        return topRowIndex * gridCols + idx
    }

    /**
     * Horizontal grid numeric quick-launch: fixed rows scroll right, so the visible 3×4 pad
     * is mapped left-to-right from the current left column (1 2 3 / 4 5 6 / 7 8 9 / * 0 #).
     * Returns the absolute entry index or -1 when the key is outside the pad.
     */
    fun horizontalGridLaunchIndex(key: GarahoKey, leftColumn: Int, gridCols: Int, gridRows: Int): Int {
        val idx = key.grid3x4Index
        if (idx < 0) return -1
        if (gridCols != 3 || gridRows < 4) return -1
        val relCol = idx % 3
        val relRow = idx / 3
        if (relRow >= gridRows) return -1
        return (leftColumn.coerceAtLeast(0) + relCol) * gridRows + relRow
    }
}

/**
 * Pure-JVM corner-radius resolution for the App Drawer tile surface (dp, 0..32).
 *
 * Follow ON reads Home's live `visual.radius` pref on every call and never writes it;
 * Follow OFF uses the independent `drawer.tileCornerRadius`. Values are clamped to the
 * drawer's 0..32 range and nothing is cached, so toggling Follow or editing either value
 * is visible on the very next draw.
 */
object DrawerCornerPolicy {
    const val HOME_RADIUS_KEY = "visual.radius"
    const val DEFAULT_HOME_RADIUS_DP = FactoryDefaults.HOME_TILE_RADIUS_DP
    const val MIN_DP = DrawerPrefs.MIN_TILE_CORNER_DP
    const val MAX_DP = DrawerPrefs.MAX_TILE_CORNER_DP

    fun resolveDp(p: SharedPreferences): Int {
        if (DrawerPrefs.followHomeCornerRadius(p)) {
            val homeDp = runCatching { p.getInt(HOME_RADIUS_KEY, DEFAULT_HOME_RADIUS_DP) }
                .getOrDefault(DEFAULT_HOME_RADIUS_DP)
            return homeDp.coerceIn(MIN_DP, MAX_DP)
        }
        return DrawerPrefs.drawerTileCornerRadius(p)
    }

    fun resolvePx(p: SharedPreferences, density: Float): Float = resolveDp(p) * density
}

/**
 * Pure gate for handing the shared Visuals material cache back to the desktop once the App
 * Drawer is gone.
 *
 * The drawer borrows the same relief / glass-rim cache with its own cell sizes and
 * drawer-corner-baked stamps, so [Home.prepare] deliberately skips its shared re-prepare
 * while [Home.isDrawerOpen]. That predicate is still true inside
 * `GarahoDrawerView.onDetachedFromWindow`: Android dispatches the detach before ViewGroup
 * clears the removed child's parent. Restoring only after the drawer is truly detached stops
 * the drawer stamp family from surviving a Back / softkey close (under Neumorphism no Home
 * tile then matches a Relief, so every tile shadow disappears).
 */
object DrawerMaterialRestorePolicy {
    /**
     * Only Neumorphism embossed reliefs and Glass shadow rims are pre-built stamp families that
     * the drawer takes over. Flat and Modern carry no stamps, so re-preparing them after a
     * drawer Hangup would trigger an unnecessary async wallpaper/backdrop rebind and flash.
     */
    fun usesPreparedStamps(theme: Int): Boolean {
        val normalized = ThemePolicy.normalizeTheme(theme)
        return normalized == ThemePolicy.NEUMORPHISM || normalized == ThemePolicy.GLASS
    }

    /** Restore only once the drawer is really gone, Home can draw and the material uses stamps. */
    fun shouldRestore(isFinishing: Boolean, isDestroyed: Boolean, drawerOpen: Boolean, theme: Int): Boolean =
        !isFinishing && !isDestroyed && !drawerOpen && usesPreparedStamps(theme)
}

/**
 * Pure size mapping for the 40–130% icon-size slider. Both modes scale linearly across the
 * whole range; grid 100% reserves headroom so 130% still fits inside the cell without clipping.
 */
object DrawerSizePolicy {
    const val MIN_PCT = 40
    const val MAX_PCT = 130
    const val DEFAULT_PCT = 100
    /** 100% uses maxFit / 1.30 so the 130% end reaches maxFit exactly. */
    const val GRID_100_PERCENT_OF_MAX = 1f / 1.30f

    fun listIconPx(basePx: Float, pct: Int, minPx: Float, maxPx: Float): Float =
        (basePx * pct.coerceIn(MIN_PCT, MAX_PCT) / 100f).coerceIn(minPx, maxPx)

    fun gridIconPx(maxFitPx: Float, pct: Int, minPx: Float): Float =
        (maxFitPx * GRID_100_PERCENT_OF_MAX * pct.coerceIn(MIN_PCT, MAX_PCT) / 100f)
            .coerceIn(minPx, maxFitPx)

    fun listRowHeightPx(iconPx: Float, minRowPx: Float, spacingPx: Float): Float =
        max(minRowPx, iconPx + spacingPx)
}

/**
 * Vertical placement of the App Drawer grid label block below the icon.
 *
 * Centers the label block in the vertical space between the icon's bottom edge and the
 * tile's bottom edge so gap(icon -> label) == gap(label -> tile bottom). Both gaps use
 * actual icon geometry and text line height so icon size, font size, and 1-line/2-line
 * labels stay balanced.
 */
internal object DrawerGridLabelPolicy {
    fun blockHeight(lineHeight: Float, lineCount: Int): Float =
        lineHeight * lineCount.coerceIn(1, 2)

    fun gap(cellBottom: Float, iconBottom: Float, lineHeight: Float, lineCount: Int): Float {
        val available = (cellBottom - iconBottom).coerceAtLeast(0f)
        return ((available - blockHeight(lineHeight, lineCount)) * 0.5f).coerceAtLeast(0f)
    }

    fun blockTop(cellBottom: Float, iconBottom: Float, lineHeight: Float, lineCount: Int): Float =
        iconBottom + gap(cellBottom, iconBottom, lineHeight, lineCount)
}

/**
 * Pure state machine that keeps App Drawer tile / icon sizing on a settled viewport while the
 * full-screen Drawer Search page comes and goes.
 *
 * Root cause it guards against: Drawer grid cells are derived from the live `DrawerCanvas`
 * height (`gridCellHeight()`), so the icon size is `min(cell width, cell height - label band)`.
 * While Search opens/closes, the host window can be re-laid out with a transiently *taller*
 * content viewport (status-bar / OEM-nav-bar / IME inset frame not yet applied — on KYF31 API
 * 22 this is up to +54–150 px). `ch` then grows, every tile and icon is re-measured larger for
 * a frame, and the layout snaps back to the real viewport when the inset frame settles.
 *
 * The layout pass itself is allowed to happen — only the *sizing viewport* is frozen:
 *
 *  - [lock] snapshots the settled canvas viewport when Search opens;
 *  - [viewport] clamps a transiently *larger* actual viewport back to that baseline while the
 *    lock is active. A *smaller* viewport is real (e.g. the search banner takes a row) and is
 *    passed through; once it has persisted across frames, [observe] lowers the baseline to it
 *    so the filtered/banner layout is the new reference and the transient exit frame cannot
 *    inflate back to the pre-banner size;
 *  - the lock is never released while the dialog is open: [onDismissed] (called from
 *    DrawerSearchScreen.dismiss) arms a post-dismiss hold, and only then does [shouldRelease]
 *    accept a non-inflated viewport that persisted for [STABLE_CONFIRM_MS]; [RELEASE_GRACE_MS]
 *    after dismissal is the safety valve for a genuinely new viewport (rotation, etc.).
 */
object DrawerSizingLockPolicy {
    /**
     * Hold after the Search dialog reports dismissal before stability is even measured: covers
     * the 210 ms close window animation, the focus return and the host's inset/layout pass.
     */
    const val SETTLE_HOLD_MS = 350L
    /** After the hold, a non-inflated viewport must persist this long before the lock drops. */
    const val STABLE_CONFIRM_MS = 150L
    /** Hard safety from dismissal: even a still-inflated viewport is accepted after this. */
    const val RELEASE_GRACE_MS = 1000L
    /** A smaller viewport must persist this long before it lowers the baseline (banner state). */
    const val SETTLE_CONFIRM_MS = 40L

    data class Snapshot(
        val locked: Boolean = false,
        val baselinePx: Int = 0,
        /** 0 until the Search dialog reports dismissal ([onDismissed]); never releases before. */
        val dismissedAtMs: Long = 0L,
        /** First post-dismiss timestamp at which the viewport was NOT inflated; 0 = none yet. */
        val stableSinceMs: Long = 0L,
        /** Smaller viewport under confirmation (set by [observe]); 0 when none is pending. */
        val candidatePx: Int = 0,
        val candidateAtMs: Long = 0L
    )

    /** Capture the settled canvas viewport when Search opens. Non-positive = no usable lock. */
    fun lock(settledViewportPx: Int): Snapshot =
        if (settledViewportPx > 0) Snapshot(locked = true, baselinePx = settledViewportPx)
        else Snapshot()

    /** Viewport height for all tile / row / icon size math while a lock is active. */
    fun viewport(snapshot: Snapshot, actualViewportPx: Int): Int {
        if (!snapshot.locked) return actualViewportPx.coerceAtLeast(0)
        if (actualViewportPx <= 0) return snapshot.baselinePx
        return min(actualViewportPx, snapshot.baselinePx)
    }

    /**
     * Feeds a measured viewport to the lock:
     *  - a smaller viewport is accepted immediately by [viewport] but only becomes the new
     *    baseline after the same value has been seen for [SETTLE_CONFIRM_MS] (the search
     *    banner shrinking the canvas is persistent; a one-frame inset shrink is not);
     *  - after dismissal, a NON-inflated viewport starts the [stableSinceMs] confirmation
     *    window; an inflated frame resets it to 0.
     */
    fun observe(snapshot: Snapshot, actualViewportPx: Int, nowMs: Long): Snapshot {
        if (!snapshot.locked) return snapshot
        var next = snapshot
        if (actualViewportPx <= 0 || actualViewportPx >= next.baselinePx) {
            if (next.candidatePx != 0 || next.candidateAtMs != 0L)
                next = next.copy(candidatePx = 0, candidateAtMs = 0L)
        } else if (actualViewportPx != next.candidatePx) {
            next = next.copy(candidatePx = actualViewportPx, candidateAtMs = nowMs)
        } else if (nowMs - next.candidateAtMs >= SETTLE_CONFIRM_MS) {
            next = next.copy(baselinePx = actualViewportPx, candidatePx = 0, candidateAtMs = 0L)
        }
        if (next.dismissedAtMs > 0L && nowMs >= next.dismissedAtMs + SETTLE_HOLD_MS) {
            next = if (actualViewportPx <= 0 || actualViewportPx > next.baselinePx)
                next.copy(stableSinceMs = 0L)
            else if (next.stableSinceMs == 0L) next.copy(stableSinceMs = nowMs)
            else next
        }
        return next
    }

    /**
     * The Search dialog reported dismissal ([DrawerSearchScreen.dismiss]). Arms the
     * post-dismiss settle window — before this call [shouldRelease] is always false, so the
     * lock can never be dropped while Search is still open/focused.
     */
    fun onDismissed(snapshot: Snapshot, nowMs: Long): Snapshot =
        if (snapshot.locked && snapshot.dismissedAtMs == 0L) snapshot.copy(dismissedAtMs = nowMs)
        else snapshot

    /**
     * True only after the dialog has reported dismissal AND the host has then shown a
     * non-inflated viewport for [STABLE_CONFIRM_MS] (and at least [SETTLE_HOLD_MS] has passed).
     * [RELEASE_GRACE_MS] after dismissal is the safety valve for a genuinely larger new
     * viewport (e.g. rotation) so the lock cannot pin sizes forever.
     */
    fun shouldRelease(snapshot: Snapshot, actualViewportPx: Int, nowMs: Long): Boolean {
        if (!snapshot.locked || snapshot.dismissedAtMs == 0L) return false
        if (nowMs < snapshot.dismissedAtMs + SETTLE_HOLD_MS) return false
        val stable = actualViewportPx in 1..snapshot.baselinePx &&
            snapshot.stableSinceMs > 0L &&
            nowMs - snapshot.stableSinceMs >= STABLE_CONFIRM_MS
        if (stable) return true
        return nowMs >= snapshot.dismissedAtMs + RELEASE_GRACE_MS
    }

    fun release(): Snapshot = Snapshot()
}

/**
 * Pure-JVM rules for the custom App Drawer backdrop: colour mode, opacity compositing,
 * blur eligibility and contrast-safe foreground selection. The Android View only supplies
 * measured colours and the downscaled Home snapshot; all decisions stay unit-testable.
 */
object DrawerBackdropPolicy {
    const val MODE_FOLLOW_THEME = 0
    const val MODE_LIGHT = 1
    const val MODE_DARK = 2
    const val MODE_CUSTOM = 3

    /** Light/dark presets independent of the active material. */
    val LIGHT_PRESET: Int = 0xFFF3F5F8.toInt()
    val DARK_PRESET: Int = 0xFF15181D.toInt()
    /**
     * Tint alpha laid over the blurred Home snapshot. At backdrop opacity 100 both the
     * blurred snapshot and the chosen colour stay visible, as required.
     */
    const val BLUR_TINT_ALPHA = 140

    fun colorFor(mode: Int, followTheme: Int, custom: Int): Int = when (mode.coerceIn(0, 3)) {
        MODE_LIGHT -> LIGHT_PRESET
        MODE_DARK -> DARK_PRESET
        MODE_CUSTOM -> custom
        else -> followTheme
    }

    /** 0..100 -> 0..255. 0 means the drawer backdrop is fully transparent. */
    fun alphaFor(opacity: Int): Int = opacity.coerceIn(0, 100) * 255 / 100

    /** Blur runs only when requested, low-spec is off and a blurrable backdrop source exists. */
    fun blurActive(requested: Boolean, lowPerf: Boolean, hasBlurSource: Boolean): Boolean =
        requested && !lowPerf && hasBlurSource

    /**
     * Maps the Drawer's 1..25 radius control onto the shared 0..100% StackBlur scale used by
     * Internal UI (4%..100%), so Drawer and Settings obtain the same 180px-downsample quality
     * and can share a BackdropBlurCache entry for the same effective percentage.
     */
    fun blurPercentForRadius(radius: Int): Int =
        4 + (radius.coerceIn(1, 25) - 1) * 96 / 24

    /** Blend [over] over [behind] with a 0..255 alpha (used for contrast estimates). */
    fun composite(behind: Int, over: Int, alpha: Int): Int =
        DialogFocus.blend(behind, over, alpha.coerceIn(0, 255) / 255f)

    /** High-contrast foreground for the final background; handles light and dark alike. */
    fun foregroundInk(background: Int, preferred: Int): Int = DialogFocus.contentOn(background, preferred)

    /** Estimated text background: theme tile face at [faceAlphaPct] over [backdrop]. */
    fun textBackground(face: Int, faceAlphaPct: Int, backdrop: Int): Int =
        DialogFocus.blend(backdrop, face, faceAlphaPct.coerceIn(0, 100) / 100f)

    /**
     * Estimated final backdrop colour for contrast decisions. Blur averages the Home snapshot
     * and lays the chosen tint on top; opacity then composites over the theme base.
     */
    fun estimateBackdrop(
        behind: Int,
        followTheme: Int,
        mode: Int,
        custom: Int,
        opacity: Int,
        blurActive: Boolean,
        snapshotAverage: Int
    ): Int {
        val alpha = alphaFor(opacity)
        if (alpha <= 0) return behind
        val color = colorFor(mode, followTheme, custom)
        val layer = if (blurActive) {
            DialogFocus.blend(snapshotAverage, color, BLUR_TINT_ALPHA / 255f)
        } else color
        return composite(behind, layer, alpha)
    }
}

/**
 * Garaho Portrait App Drawer:
 * - Single vertical continuous scroll (NO horizontal paging, NO icon-color categorization)
 * - Grid Mode (default 3x4, KYF42-inspired, 2-line wrap + marquee, direct positional numeric launch)
 * - List Mode (1 app per row, clean icon + name; no numeric/symbol shortcuts, badges or hints)
 * - Instant softkey toggle between Grid & List, softkey D-pad Index Selector, Reading Sort & Free Sort
 * - Zero object allocation in Canvas onDraw()
 */
class GarahoDrawerView(
    private val home: Home,
    private val keyConfig: KeyConfig,
    private val onClose: () -> Unit,
    private val onOpenApp: (App, RectF, RectF) -> Unit,
    private val onOpenAppMenu: (App) -> Unit
) : LinearLayout(home) {

    private val d = resources.displayMetrics.density
    private val sd = resources.displayMetrics.scaledDensity
    private fun dp(n: Int) = (n * d).roundToInt()

    var listMode: Boolean = DrawerPrefs.isListMode(home.p)
        private set
    /** 无限向右: fixed rows, columns flow to the right (grid and list). */
    var horizontal: Boolean = ScrollAxisPolicy.drawerHorizontal(home.p)
        private set
    /** 0 = Reading Sort, 1 = Free Sort (color sort permanently removed). */
    var sortMode: Int = DrawerPrefs.sortMode(home.p)
        private set
    var gridCols: Int = DrawerPrefs.cols(home.p)
    var gridRows: Int = DrawerPrefs.rows(home.p)
    var iconSizePct: Int = DrawerPrefs.iconSizePct(home.p)
    var showShortcutIndicators: Boolean = DrawerPrefs.showShortcutIndicators(home.p)
    var showLabels: Boolean = home.p.getBoolean("drawer.showLabels", true)

    private var fullTextQuery: String = ""
    private var freeMovingAppId: String? = null

    /**
     * Viewport lock held while the full-screen Drawer Search page is up (and through the
     * window-inset frame when it closes). See [DrawerSizingLockPolicy]: transient taller
     * content viewports must never inflate tile / icon sizes on return from Search.
     */
    private var sizingLock: DrawerSizingLockPolicy.Snapshot = DrawerSizingLockPolicy.Snapshot()
    private val sizingLockPoll = object : Runnable {
        override fun run() {
            if (!sizingLock.locked || !isAttachedToWindow) return
            if (pollSizingLock()) return
            // Fast polling only while the host window is focused again (the settle frame);
            // while Search owns focus a slow heartbeat is enough as a fallback to the
            // onWindowFocusChanged hook.
            postDelayed(this, if (hasWindowFocus()) 16L else 100L)
        }
    }

    private data class Entry(val app: App, val sortKey: String, val group: String, val reading: String)
    private var allEntries: List<Entry> = emptyList()
    private var visibleEntries: List<Entry> = emptyList()
    private var selectedIndex: Int = 0
    private var topRowIndex: Int = 0

    // Theme colours are read from home.visuals on every access. The material can change
    // while this exact instance stays on screen (settings refresh / live preview), so a
    // construction-time copy would freeze the drawer to its opening palette.
    private val surface: Int get() = home.visuals.surface
    private val ink: Int get() = home.ink
    private val accent: Int get() = home.accent

    /** Inset leaving room for relief/glass rim penumbra inside the header/search plates. */
    private val plateInset = dp(4).toFloat()

    /**
     * Corner radius (px) used for the last material preparation. Read live from
     * [DrawerCornerPolicy] on every draw; this only tracks whether the shared Visuals
     * relief / glass-rim stamps must be re-prepared after a radius change.
     */
    private var preparedCornerPx: Float = Float.NaN

    /** Live drawer corner radius in px (Follow Home -> visual.radius, else independent). */
    private fun drawerCornerPx(): Float = DrawerCornerPolicy.resolvePx(home.p, d)

    private var openTransitionPlayed = false
    private var closing = false
    private var pendingCloseFinish: (() -> Unit)? = null
    private val openEase = DecelerateInterpolator(1.7f)
    private val closeEase = DecelerateInterpolator(1.8f)

    // --- Custom backdrop: shared StackBlur bitmap (cache-owned reference) + contrast inks ---
    private var blurredBackdrop: Bitmap? = null
    private var blurredAverage: Int = 0
    private var blurRequestKey: String = ""
    /** Layer-C fallback: pre-drawer Home frame (system wallpaper cannot be read without permission on API29+). */
    private var preDrawerSnapshot: Bitmap? = null
    private var blurRequestSerial: Int = 0
    private var labelInk: Int = home.ink
    private var backdropInk: Int = home.ink
    private var labelAutoShadow: Boolean = false
    private var textBackgroundEstimate: Int = 0
    private var backdropColorEstimate: Int = home.visuals.backdropBase
    private val backdropRect = RectF()
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private companion object {
        const val OPEN_DURATION_MS = 210L
        const val CLOSE_DURATION_MS = 190L
    }

    private val headerTv: TextView
    private val searchBanner: TextView
    private val canvasView: DrawerCanvas
    private val softkeyBar: SoftkeyBarView

    init {
        orientation = VERTICAL
        // Fully themed backdrop: onDraw() paints a live material base + Visuals.background().
        setWillNotDraw(false)
        setBackgroundColor(Color.TRANSPARENT)
        isFocusable = true
        isFocusableInTouchMode = true

        headerTv = TextView(home).apply {
            textSize = 14f
            typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ink)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = MaterialPlateDrawable(plateInset)
        }
        searchBanner = TextView(home).apply {
            textSize = 12f
            typeface = FontManager.current
            setTextColor(searchTextInk())
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = MaterialPlateDrawable(plateInset, accentWash = 30)
            visibility = GONE
        }
        canvasView = DrawerCanvas(home)
        softkeyBar = SoftkeyBarView(home, home.p).apply {
            hostWindow = home.window
            applyTheme(surface, ink, accent)
        }

        addView(headerTv, LayoutParams(-1, -2))
        addView(searchBanner, LayoutParams(-1, -2))
        addView(canvasView, LayoutParams(-1, 0, 1f))
        addView(softkeyBar, LayoutParams(-1, -2))

        // Visuals caches relief/rim stamps by exact tile size. Relayout can change the
        // drawer's cell, plate and search sizes, so re-prepare whenever those change.
        val materialLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            prepareDrawerMaterial()
        }
        headerTv.addOnLayoutChangeListener(materialLayout)
        searchBanner.addOnLayoutChangeListener(materialLayout)
        canvasView.addOnLayoutChangeListener(materialLayout)

        capturePreDrawerSnapshot()
        reloadApps()
    }

    fun reloadApps() {
        val prevListMode = listMode
        val prevHorizontal = horizontal
        listMode = DrawerPrefs.isListMode(home.p)
        horizontal = ScrollAxisPolicy.drawerHorizontal(home.p)
        sortMode = DrawerPrefs.sortMode(home.p)
        gridCols = DrawerPrefs.cols(home.p)
        gridRows = DrawerPrefs.rows(home.p)
        iconSizePct = DrawerPrefs.iconSizePct(home.p)
        showShortcutIndicators = DrawerPrefs.showShortcutIndicators(home.p)
        showLabels = home.p.getBoolean("drawer.showLabels", true)
        if (prevListMode != listMode || prevHorizontal != horizontal) {
            fullTextQuery = ""
            topRowIndex = 0
        }
        val lang = home.p.getString("lang", "").orEmpty().ifEmpty { resources.configuration.locale.language }
        val cnKana = CnKanaMode.fromId(DrawerPrefs.cnKanaMode(home.p))
        val jpSort = JpSortMode.fromId(DrawerPrefs.jpSortMode(home.p))
        val symTop = DrawerPrefs.digitsTop(home.p)
        val customReadings = runCatching { JSONObject(home.p.getString("readings", "{}") ?: "{}") }.getOrNull()

        val avail = home.model.installed.values.filter { it.id !in home.model.hidden }
        val built = avail.map { app ->
            val custom = customReadings?.optString(app.id, "")?.trim().orEmpty()
            val basisReading = custom.ifEmpty { app.key }
            val se = SearchAndSort.buildSortEntry(app.name, basisReading, lang, cnKana, jpSort, symTop)
            Entry(app, se.sortKey, se.group, basisReading)
        }
        allEntries = if (sortMode == 1) {
            val savedOrder = loadFreeOrder()
            val byId = built.associateBy { it.app.id }
            val ordered = mutableListOf<Entry>()
            val seen = hashSetOf<String>()
            for (id in savedOrder) {
                val e = byId[id]
                if (e != null && seen.add(id)) ordered.add(e)
            }
            for (e in built.sortedBy { it.sortKey }) {
                if (seen.add(e.app.id)) ordered.add(e)
            }
            ordered
        } else {
            built.sortedBy { it.sortKey }
        }
        // Pre-warm every drawer entry into the process-wide RAM cache (Home also pre-warms
        // after app-list load). Visible + adjacent-page icons are then synchronous hits and
        // flicker-free; prewarm is non-blocking and deduplicated by IconStore.
        home.visuals.prewarmIcons(allEntries.map { it.app.component })
        applyFilter(resetPos = false)
    }

    private fun loadFreeOrder(): List<String> {
        val raw = home.p.getString("drawerOrder", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return List(arr.length()) { arr.optString(it) }.filter { it.isNotEmpty() }
    }

    private fun saveFreeOrder(ids: List<String>) {
        val arr = JSONArray()
        ids.forEach { arr.put(it) }
        home.p.edit().putString("drawerOrder", arr.toString()).apply()
    }

    private fun applyFilter(resetPos: Boolean) {
        visibleEntries = when {
            fullTextQuery.isNotBlank() -> {
                allEntries.filter { e ->
                    DrawerSearchPolicy.matches(fullTextQuery, e.app.name, e.reading, e.app.component.packageName)
                }
            }
            else -> allEntries
        }
        if (resetPos || selectedIndex >= visibleEntries.size) {
            selectedIndex = 0
            topRowIndex = 0
        }
        syncChrome()
        if (resetPos) canvasView.snapScrollTo(topRowIndex)
        else canvasView.syncScrollTarget(topRowIndex)
        canvasView.invalidate()
    }

    /**
     * Geometry-based top/bottom inset reservation. KYF31's Drawer lives in the content window
     * ending above the OEM nav bar (0..758), so reserving the 96px nav inset again created a
     * full-row dead band in Grid and List; F-03L/KYF42 Drawer spans 0..854 and needs it.
     */
    private fun applyInsetPadding() {
        // While the Drawer Search page owns the window focus the host can dispatch transient
        // inset frames (status-bar / OEM nav bar missing for a pass). Keep the settled
        // Search-open padding — it already is the correct post-exit padding — until the sizing
        // lock releases, otherwise a stale paddingBottom would shrink the canvas for a frame.
        if (sizingLock.locked) return
        softkeyBar.hostWindow = home.window
        softkeyBar.reloadConfig()
        val topInset = home.statusBarLayoutInsetPx()
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val drawerBottom = if (height > 0) loc[1] + height else 0
        val decorBottom = home.window.decorView.height
        val navH = OemSoftkeyBridge.systemNavBarHeightPx(home)
        val botInset = zes.grh.core.theme.DrawerInsetPolicy.bottomPaddingPx(
            drawerBottomPx = drawerBottom,
            decorBottomPx = decorBottom,
            oemNativeActive = softkeyBar.isOemNativeActive(),
            systemNavBarHeightPx = navH
        )
        if (paddingTop != topInset || paddingBottom != botInset) {
            setPadding(0, topInset, 0, botInset)
        }
    }

    /**
     * Freeze the sizing viewport at its settled pre-Search value and start watching for the
     * post-dialog focus/settle frame (see [DrawerSizingLockPolicy]).
     */
    private fun lockSizingForSearch() {
        if (canvasView.height <= 0) return
        sizingLock = DrawerSizingLockPolicy.lock(canvasView.height)
        removeCallbacks(sizingLockPoll)
        postDelayed(sizingLockPoll, 16L)
    }

    /**
     * Polls the lock. It can never release while the Search dialog is open: only
     * [onSearchDialogDismissed] arms the post-dismiss settle window. After dismissal the lock
     * drops once a non-inflated viewport has persisted for [DrawerSizingLockPolicy.STABLE_CONFIRM_MS]
     * (and the [DrawerSizingLockPolicy.SETTLE_HOLD_MS] hold has passed); the grace deadline is
     * the safety valve. On release the real insets are re-applied and the drawer re-laid out.
     */
    private fun pollSizingLock(): Boolean {
        if (!sizingLock.locked) return true
        val now = SystemClock.uptimeMillis()
        sizingLock = DrawerSizingLockPolicy.observe(sizingLock, canvasView.height, now)
        if (!DrawerSizingLockPolicy.shouldRelease(sizingLock, canvasView.height, now)) return false
        sizingLock = DrawerSizingLockPolicy.release()
        applyInsetPadding()
        prepareDrawerMaterial()
        canvasView.requestLayout()
        canvasView.invalidate()
        return true
    }

    /**
     * DrawerSearchScreen.dismiss() reports that the dialog window is gone. This is the ONLY
     * event that arms the post-dismiss settle window: the lock stays frozen through the whole
     * Search session and can never be released by a focus blip while the dialog is opening
     * (the 16 ms poll fires before the dialog's focus loss lands — releasing on focus there
     * was why the earlier lock was gone before the close transition).
     */
    private fun onSearchDialogDismissed() {
        if (!sizingLock.locked) return
        sizingLock = DrawerSizingLockPolicy.onDismissed(sizingLock, SystemClock.uptimeMillis())
        removeCallbacks(sizingLockPoll)
        post(sizingLockPoll)
    }

    fun syncChrome() {
        // Theme may have changed under an existing instance; always re-read home.visuals.
        syncTheme()
        applyInsetPadding()
        val modeTxt = if (listMode) home.getString(R.string.gui_s_072) else home.getString(R.string.gui_d_grid_dim, gridCols, gridRows)
        val sortTxt = if (sortMode == 1) home.getString(R.string.gui_s_071) else home.getString(R.string.gui_s_074)
        val movingHint = if (freeMovingAppId != null) home.getString(R.string.gui_s_069) else ""
        headerTv.text = "${home.getString(R.string.gui_s_070)} ($modeTxt · $sortTxt · ${visibleEntries.size})$movingHint"

        // Optional top hint header: when hidden it is GONE (strictly 0 height, no layout
        // space). The search banner below is independent and still appears for searching.
        val headerVis = if (DrawerChromePolicy.headerVisible(DrawerPrefs.hideTopHint(home.p))) VISIBLE else GONE
        if (headerTv.visibility != headerVis) {
            headerTv.visibility = headerVis
            requestLayout()
        }

        val searching = DrawerChromePolicy.searchBannerVisible(listMode, fullTextQuery)
        if (searching) {
            searchBanner.visibility = VISIBLE
            searchBanner.text = "${home.getString(R.string.gui_s_033)}: $fullTextQuery  (${visibleEntries.size})"
        } else {
            searchBanner.visibility = GONE
        }

        // List Mode never switches to the numeric-search softkey scene: its hints advertise
        // the removed 0–9 / * / # quick search. Full-text search uses the clean list scene.
        val scene = if (listMode) SoftkeyScene.DRAWER_LIST else SoftkeyScene.DRAWER_GRID
        softkeyBar.updateScene(scene, SoftkeyBarView.defaultLabels(home, scene))
    }

    // ---------- Custom backdrop: shared StackBlur bitmap, colour modes, ink ----------

    /** Cheap average ARGB of the shared blurred bitmap (sampled grid), for contrast-safe inks. */
    private fun averageColorOf(bitmap: Bitmap): Int {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return 0
        val stepX = max(1, w / 32)
        val stepY = max(1, h / 32)
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0L
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = bitmap.getPixel(x, y)
                r += (c ushr 16) and 0xFF
                g += (c ushr 8) and 0xFF
                b += c and 0xFF
                n++
                x += stepX
            }
            y += stepY
        }
        val count = n.coerceAtLeast(1)
        return (0xFF shl 24) or (((r / count).toInt() shl 16) or
            ((g / count).toInt() shl 8) or (b / count).toInt())
    }

    /** Captures Home (not this drawer) once, before it is attached, for Layer-C blur fallback. */
    private fun capturePreDrawerSnapshot(): Boolean {
        if (preDrawerSnapshot != null && !preDrawerSnapshot!!.isRecycled) return true
        if (home.isFinishing) return false
        return runCatching {
            val decor = home.window.decorView
            val w = decor.width
            val h = decor.height
            if (w <= 0 || h <= 0) return@runCatching false
            val dw = max(1, w / 7)
            val dh = max(1, h / 7)
            val shot = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
            val cv = Canvas(shot)
            cv.drawColor(home.visuals.backdropBase)
            cv.save()
            cv.scale(dw.toFloat() / w, dh.toFloat() / h)
            decor.draw(cv)
            cv.restore()
            preDrawerSnapshot = shot
            true
        }.getOrDefault(false)
    }

    private fun clearBlurredBackdrop() {
        blurRequestSerial++
        blurRequestKey = ""
        blurredBackdrop = null
        blurredAverage = 0
    }

    /**
     * Asks the shared BackdropBlurCache (180 px center-crop + StackBlur + 2-slot LRU, the same
     * pipeline as Settings/ControlCenter) for the drawer backdrop, using the Drawer's own blur
     * switch and 1..25 radius control mapped onto the shared 0..100% scale. The Drawer only
     * keeps a reference to the cache-owned bitmap (no copy, no recycle). Opacity, colour mode
     * and tint are still applied by [drawDrawerBackdrop].
     */
    private fun requestBlurredBackdrop(force: Boolean = false) {
        val p = home.p
        val wanted = DrawerBackdropPolicy.blurActive(
            requested = DrawerPrefs.backdropBlur(p),
            lowPerf = home.board.layerConfig.lowPerfMode,
            hasBlurSource = home.visuals.hasWallpaperBackdrop
        )
        if (!wanted) {
            if (blurredBackdrop != null || blurRequestKey.isNotEmpty()) {
                clearBlurredBackdrop()
                computeDrawerInks()
                invalidate()
                canvasView.invalidate()
            }
            return
        }
        // The drawer covers the same content viewport as the Board/Settings root; using its
        // laid-out size gives the same 480x758 -> 114x180 downsample bucket as Settings.
        val vw = width
        val vh = height
        if (vw <= 0 || vh <= 0) return
        val pct = DrawerBackdropPolicy.blurPercentForRadius(DrawerPrefs.backdropBlurRadius(p))
        val material = Material(p, d, home)
        val key = "${vw}x${vh}:$pct:${material.source}:${material.dark}:${material.wallDim}:${material.palette != null}"
        if (!force && key == blurRequestKey) return
        blurRequestKey = key
        val serial = ++blurRequestSerial
        val snap = if (material.source == 1) preDrawerSnapshot?.takeUnless { it.isRecycled } else null
        val immediate = BackdropBlurCache.resolveForDrawer(home, material, vw, vh, pct, snap) { ready ->
            if (serial != blurRequestSerial) return@resolveForDrawer
            val bmp = ready.bitmap
            if (bmp != null && !bmp.isRecycled) {
                blurredBackdrop = bmp
                blurredAverage = averageColorOf(bmp)
                computeDrawerInks()
                invalidate()
                canvasView.invalidate()
            } else {
                // Layer A solid fallback / Layer C (OS-restricted live wallpaper): keep the
                // existing themed (no-bitmap) drawer backdrop path.
                blurredBackdrop = null
                blurredAverage = 0
                computeDrawerInks()
                invalidate()
                canvasView.invalidate()
            }
        }
        val bmp = immediate?.bitmap
        if (bmp != null && !bmp.isRecycled) {
            blurredBackdrop = bmp
            blurredAverage = averageColorOf(bmp)
            // Cache-hit path returns synchronously from onSizeChanged; recompute inks now so a
            // reopened drawer cannot keep pre-blur label/search contrast.
            computeDrawerInks()
            invalidate()
            canvasView.invalidate()
        }
    }

    /**
     * Derives contrast-safe inks from the final composed drawer background: custom opacity,
     * colour mode, optional blurred snapshot, and the theme tile face at its alpha.
     */
    private fun computeDrawerInks() {
        val p = home.p
        val opacity = DrawerPrefs.backdropOpacity(p)
        val mode = DrawerPrefs.backdropColorMode(p)
        val custom = DrawerPrefs.backdropCustomColor(p)
        val themeBase = home.visuals.backdropBase
        val blurBmp = blurredBackdrop?.takeUnless { it.isRecycled }
        val blurOn = blurBmp != null && DrawerBackdropPolicy.blurActive(
            requested = DrawerPrefs.backdropBlur(p),
            lowPerf = home.board.layerConfig.lowPerfMode,
            hasBlurSource = true
        )
        val backdropEst = if (opacity <= 0) themeBase
            else DrawerBackdropPolicy.estimateBackdrop(
                behind = themeBase,
                followTheme = themeBase,
                mode = mode,
                custom = custom,
                opacity = opacity,
                blurActive = blurOn,
                snapshotAverage = blurredAverage
            )
        val prevBackdropEst = backdropColorEstimate
        backdropColorEstimate = backdropEst
        val themeRaw = p.getInt("visual.theme", 0)
        val faceAlphaPct = when {
            ThemePolicy.usesGlass(themeRaw) -> p.getInt("visual.frost", 53)
            ThemePolicy.isFlat(themeRaw) -> p.getInt("visual.alpha", 100)
            else -> 100
        }.coerceIn(0, 100)
        val textBg = DrawerBackdropPolicy.textBackground(home.visuals.surface, faceAlphaPct, backdropEst)
        textBackgroundEstimate = textBg
        val wallpaperActive = zes.grh.core.theme.TextColorPolicy.drawerWallpaperVisible(
            hasWallpaper = home.visuals.hasWallpaperBackdrop,
            opacity = opacity,
            colorMode = mode,
            blurActive = blurOn
        )
        val resolved = zes.grh.core.theme.TextColorPolicy.resolveDrawerFromPrefs(
            p,
            wallpaperActive = wallpaperActive,
            autoFallbackInk = DrawerBackdropPolicy.foregroundInk(textBg, ink)
        )
        labelInk = resolved.color
        backdropInk = labelInk
        labelAutoShadow = resolved.autoOverWallpaper
        if (prevBackdropEst != backdropEst && parent != null && !closing) {
            home.bars()
        }
    }

    /** Estimated drawer backdrop colour & light-surface flag for Home's status-bar sync. */
    fun resolvedStatusBarBackdrop(): Pair<Int, Boolean> {
        val bg = backdropColorEstimate
        return bg to (OemStatusBarPolicy.luminance(bg) > 0.5)
    }

    /**
     * Re-reads `home.visuals` and pushes the live material into every drawer chrome
     * element. [syncChrome] runs from the coordinator's `syncSoftkeys()` path (reached by
     * `Home.changed()` after a theme edit), and [reloadApps] ends in [applyFilter] ->
     * [syncChrome], so theme changes immediately refresh an already-created instance.
     */
    fun syncTheme() {
        requestBlurredBackdrop()
        computeDrawerInks()
        headerTv.setTextColor(labelInk)
        searchBanner.setTextColor(searchTextInk())
        softkeyBar.applyTheme(surface, ink, accent)
        prepareDrawerMaterial()
        invalidate()
        canvasView.invalidate()
    }

    private fun searchTextInk(): Int {
        val bg = if (textBackgroundEstimate != 0) textBackgroundEstimate else surface
        val base = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(accent, 30), bg)
        return readableOn(accent, base, labelInk)
    }

    /**
     * Visuals caches pre-rendered relief / glass-rim stamps by exact tile size. The drawer
     * grid and list use their own cell sizes (independent of the desktop spans), so it
     * prepares those sizes for the shared renderer and restores the desktop sizes in
     * [onDetachedFromWindow]. The live resolved drawer corner radius is baked into those
     * stamps (never into Home's prefs), so a Follow/radius change re-prepares on the spot.
     */
    private fun prepareDrawerMaterial() {
        if (width <= 0 || height <= 0) return
        val sizes = ArrayList<Pair<Int, Int>>(4)
        if (listMode) {
            val rowH = canvasView.listRowHeightPx()
            val w = (width - dp(12)).coerceAtLeast(1)
            val h = (rowH - dp(4)).coerceAtLeast(1)
            sizes.add(w to h)
        } else {
            val pad = dp(6).toFloat()
            val cw = ((canvasView.width - pad * (gridCols + 1)) / gridCols).roundToInt()
            // Same locked sizing viewport the canvas draws with: a transient taller inset
            // frame must not bake relief / glass stamps for an oversized cell.
            val ch = ((canvasView.sizingViewportHeightPx() - pad * (gridRows + 1)) / gridRows).roundToInt()
            if (cw > 0 && ch > 0) sizes.add(cw to ch)
        }
        if (headerTv.visibility == VISIBLE) {
            val hw = (headerTv.width - 2 * plateInset).roundToInt()
            val hh = (headerTv.height - 2 * plateInset).roundToInt()
            if (hw > 0 && hh > 0) sizes.add(hw to hh)
        }
        if (searchBanner.visibility == VISIBLE) {
            val sw = (searchBanner.width - 2 * plateInset).roundToInt()
            val sh = (searchBanner.height - 2 * plateInset).roundToInt()
            if (sw > 0 && sh > 0) sizes.add(sw to sh)
        }
        val cornerPx = drawerCornerPx()
        preparedCornerPx = cornerPx
        home.visuals.prepare(width, height, sizes, cornerPx)
    }

    // ---------- Open / close transitions ----------

    /** True while a close transition is running (or waiting for its removal callback). */
    val isClosing: Boolean get() = closing

    /**
     * Plays the drawer enter transition (fade + small upward slide) when
     * [DrawerPrefs.shouldAnimateOpen] allows it. Called once automatically from
     * [onAttachedToWindow], so opening needs no extra coordinator call.
     */
    fun playOpenTransition() {
        if (closing) return
        resetOpenTransition()
        if (!DrawerPrefs.shouldAnimateOpen(home.p)) {
            return
        }
        animate().cancel()
        pivotX = width / 2f
        pivotY = height / 2f
        translationX = 0f
        when (DrawerPrefs.openStyle(home.p)) {
            DrawerAnimStyle.SLIDE_UP -> { alpha = 0f; translationY = dp(24).toFloat(); scaleX = 1f; scaleY = 1f }
            DrawerAnimStyle.SLIDE_DOWN -> { alpha = 0f; translationY = -dp(24).toFloat(); scaleX = 1f; scaleY = 1f }
            DrawerAnimStyle.CENTER_SCALE -> { alpha = 0f; translationY = 0f; scaleX = .86f; scaleY = .86f }
            DrawerAnimStyle.FADE -> { alpha = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f }
        }
        animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(OPEN_DURATION_MS)
            .setInterpolator(openEase)
            .start()
    }

    private fun resetOpenTransition() {
        animate().cancel()
        alpha = 1f
        translationY = 0f
        translationX = 0f
        scaleX = 1f
        scaleY = 1f
    }

    /** Snap any in-flight enter transition to its resting transform before measuring a launch. */
    fun settleOpenImmediately() {
        if (closing) return
        resetOpenTransition()
    }

    /**
     * Plays the drawer exit transition (fade + slide down), then removes this view from
     * its parent and invokes [onFinished] exactly once. Respects
     * [DrawerPrefs.shouldAnimateClose] (per-drawer switch + `motion.allOff` + low-spec), so
     * a disabled close is an immediate detach rather than a fake switch.
     *
     * @return true when a transition is now running; false when removal was immediate.
     */
    fun closeAnimated(onFinished: () -> Unit = {}): Boolean {
        if (closing) {
            // A second close request (repeated key / global Home) snaps to the end.
            completeClose()
            onFinished()
            return false
        }
        closing = true
        pendingCloseFinish = onFinished
        if (!DrawerPrefs.shouldAnimateClose(home.p)) {
            completeClose()
            return false
        }
        animate().cancel()
        pivotX = width / 2f
        pivotY = height / 2f
        translationX = 0f
        scaleX = 1f
        scaleY = 1f
        val anim = animate().alpha(0f)
        when (DrawerPrefs.closeStyle(home.p)) {
            DrawerAnimStyle.SLIDE_DOWN -> anim.translationY(dp(24).toFloat())
            DrawerAnimStyle.SLIDE_UP -> anim.translationY(-dp(24).toFloat())
            DrawerAnimStyle.CENTER_SCALE -> { translationY = 0f; anim.scaleX(.86f).scaleY(.86f) }
            DrawerAnimStyle.FADE -> { translationY = 0f; scaleX = 1f; scaleY = 1f }
        }
        anim
            .setDuration(CLOSE_DURATION_MS)
            .setInterpolator(closeEase)
            .withEndAction { completeClose() }
            .start()
        return true
    }

    /** Mid-close re-open: cancel the exit, restore a clean full-size transform, never stay invisible. */
    fun cancelCloseForReopen(): Boolean {
        if (!closing) return false
        closing = false
        pendingCloseFinish = null
        animate().cancel()
        resetOpenTransition()
        return true
    }

    /**
     * Snap-closes: cancels any running transition and detaches now. When a close callback is
     * pending it is invoked (via [completeClose]); otherwise this simply removes the view,
     * so a coordinator can force-close an open drawer for Global Home without animation.
     */
    fun closeNow() {
        if (closing) {
            completeClose()
            return
        }
        animate().cancel()
        (parent as? ViewGroup)?.removeView(this)
        // removeView() clears our parent before returning, so Home.isDrawerOpen() is false
        // now and its guarded visuals.prepare() restores the desktop's own relief family.
        restoreHomeMaterialAfterDetach()
    }

    private fun completeClose() {
        if (!closing) return
        closing = false
        val finish = pendingCloseFinish
        pendingCloseFinish = null
        animate().cancel()
        (parent as? ViewGroup)?.removeView(this)
        // Same as closeNow(): the parent link is already gone, so restore the desktop stamps
        // before the coordinator's finish callback re-syncs softkeys / visibility.
        restoreHomeMaterialAfterDetach()
        finish?.invoke()
    }

    /**
     * Hands the shared Visuals relief / glass-rim cache back to Home. Must run only after
     * removeView() has cleared our parent (or from a posted main-loop turn), because
     * Home.prepare() skips visuals.prepare() while Home.isDrawerOpen() is true.
     */
    private fun restoreHomeMaterialAfterDetach() {
        val theme = home.p.getInt("visual.theme", 0)
        if (!DrawerMaterialRestorePolicy.shouldRestore(home.isFinishing, home.isDestroyed, home.isDrawerOpen(), theme)) return
        runCatching { home.prepare() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestBlurredBackdrop()
        if (!openTransitionPlayed) {
            openTransitionPlayed = true
            playOpenTransition()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        animate().cancel()
        removeCallbacks(sizingLockPoll)
        sizingLock = DrawerSizingLockPolicy.release()
        if (closing) {
            // Removed externally while a close transition was pending: honour the callback.
            closing = false
            val finish = pendingCloseFinish
            pendingCloseFinish = null
            finish?.invoke()
        }
        // The drawer prepared its own stamp sizes in the shared Visuals cache; put the
        // desktop's tile sizes back. ViewGroup dispatches onDetachedFromWindow BEFORE it
        // clears the removed child's mParent, so Home.isDrawerOpen() is still true here and
        // an immediate home.prepare() would skip its guarded visuals.prepare(). completeClose()
        // and closeNow() restore right after removeView(); this posted pass is the fallback
        // for detaches that bypass both (e.g. a parent removed from underneath us).
        if (!home.isFinishing) home.window.decorView.post { restoreHomeMaterialAfterDetach() }
        // Drop our reference only: the blurred bitmap is cache-owned (never recycled here).
        clearBlurredBackdrop()
        preDrawerSnapshot?.takeUnless { it.isRecycled }?.recycle()
        preDrawerSnapshot = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            prepareDrawerMaterial()
            requestBlurredBackdrop()
            post { applyInsetPadding() }
        }
    }

    /**
     * When the Search dialog is dismissed the host window regains focus before its final
     * inset/layout frame arrives. Arm the release check (and keep polling for the settle
     * frame) so the [sizingLock] is dropped exactly once — after the real viewport is back.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && sizingLock.locked) {
            removeCallbacks(sizingLockPoll)
            post(sizingLockPoll)
        }
    }

    override fun onDraw(c: Canvas) {
        drawDrawerBackdrop(c, width, height)
    }

    /**
     * Paints the exact drawer backdrop (same opacity / colour mode / blur / follow-theme
     * composition as [onDraw]) at an arbitrary viewport. Used by the full-screen Search
     * dialog so its background stays identical to the drawer behind it.
     */
    internal fun drawSearchBackdrop(c: Canvas, viewW: Int, viewH: Int) {
        drawDrawerBackdrop(c, viewW, viewH)
    }

    /** Drawer-resolved label ink for [drawSearchBackdrop] (respects drawer text-colour prefs). */
    internal fun searchBackdropInk(): Int = labelInk

    /** Estimated composed drawer backdrop colour behind text (for contrast-safe search ink). */
    internal fun searchBackdropSurface(): Int = textBackgroundEstimate

    /**
     * True when the drawer backdrop can be mirrored 1:1 on the Search window: Follow-Home
     * mode with an opaque backdrop. Opacity < 100 lets the desktop/tiles show through the
     * drawer; Search keeps the unified Follow-Home backdrop in that case.
     */
    internal fun canMirrorBackdropForSearch(): Boolean =
        InternalBackdropPolicy.isFollowHome(home.p) && DrawerPrefs.backdropOpacity(home.p) >= 100

    /**
     * Draws the customizable drawer backdrop: opacity (0 = fully transparent), a colour
     * mode (follow theme / light preset / dark preset / custom), and - when enabled and not
     * in low-spec mode - the shared BackdropBlurCache StackBlur bitmap with a colour tint.
     * At opacity 100 + blur both the blurred bitmap and the colour remain visible. With
     * opacity 100 and no blur, "follow theme" keeps the full live material backdrop
     * (opaque base + Visuals.background including wallDim), which also keeps Standard Mode
     * readable (Home tile.bgOpacity=0% never affects the drawer).
     */
    private fun drawDrawerBackdrop(c: Canvas, viewW: Int, viewH: Int) {
        val p = home.p
        val opacity = DrawerPrefs.backdropOpacity(p)
        if (opacity <= 0) return
        val alpha = DrawerBackdropPolicy.alphaFor(opacity)
        val mode = DrawerPrefs.backdropColorMode(p)
        val followTheme = home.visuals.backdropBase
        val tint = DrawerBackdropPolicy.colorFor(mode, followTheme, DrawerPrefs.backdropCustomColor(p))
        val blurred = blurredBackdrop?.takeUnless { it.isRecycled }?.takeIf {
            DrawerBackdropPolicy.blurActive(
                requested = DrawerPrefs.backdropBlur(p),
                lowPerf = home.board.layerConfig.lowPerfMode,
                hasBlurSource = true
            )
        }
        if (blurred != null && !blurred.isRecycled) {
            val save = c.saveLayerAlpha(0f, 0f, viewW.toFloat(), viewH.toFloat(), alpha)
            backdropRect.set(0f, 0f, viewW.toFloat(), viewH.toFloat())
            c.drawBitmap(blurred, null, backdropRect, blurPaint)
            // The shared blur bitmap no longer bakes the legacy black wallDim (transparentScrim
            // drawer path); apply the user's tone/depth using this Drawer's resolved ink so
            // Lighten + independent dark drawer text cannot be inverted.
            val mat = Material(p, d, home)
            val scrim = zes.grh.core.theme.BackdropScrimPolicy.scrim(
                tone = mat.backdropTone,
                depthPct = mat.wallDim,
                textInk = labelInk,
                hasWallpaper = true,
                systemWallpaper = mat.source == 1,
                glassBlur = mat.glass && mat.blur,
                darkTheme = mat.dark
            )
            if (scrim != 0) c.drawColor(scrim)
            c.drawColor(ColorUtils.setAlphaComponent(tint, DrawerBackdropPolicy.BLUR_TINT_ALPHA))
            c.restoreToCount(save)
            return
        }
        if (mode == DrawerBackdropPolicy.MODE_FOLLOW_THEME) {
            // Preserve the full live material backdrop (theme base + Visuals.background,
            // including wallDim) and scale the whole layer by the chosen opacity.
            if (alpha >= 255) {
                c.drawColor(followTheme)
                home.visuals.background(c, labelInk)
            } else {
                val save = c.saveLayerAlpha(0f, 0f, viewW.toFloat(), viewH.toFloat(), alpha)
                c.drawColor(followTheme)
                home.visuals.background(c, labelInk)
                c.restoreToCount(save)
            }
        } else {
            c.drawColor(ColorUtils.setAlphaComponent(tint, alpha))
        }
    }

    fun toggleListMode() {
        listMode = !listMode
        fullTextQuery = ""
        topRowIndex = 0
        DrawerPrefs.setListMode(home.p, listMode)
        canvasView.snapScrollTo(0)
        applyFilter(resetPos = false)
        ensureSelectedVisible()
        canvasView.invalidate()
    }

    fun toggleSortMode() {
        sortMode = if (sortMode == 0) 1 else 0
        freeMovingAppId = null
        DrawerPrefs.setSortMode(home.p, sortMode)
        reloadApps()
    }

    fun startFreeMoveSelected() {
        val cur = visibleEntries.getOrNull(selectedIndex) ?: return
        if (sortMode != 1) {
            sortMode = 1
            DrawerPrefs.setSortMode(home.p, 1)
            reloadApps()
            selectedIndex = visibleEntries.indexOfFirst { it.app.id == cur.app.id }.coerceAtLeast(0)
        }
        freeMovingAppId = cur.app.id
        syncChrome()
        canvasView.invalidate()
    }

    fun handleKeyStep(key: GarahoKey): Boolean {
        if (closing) return true
        if (visibleEntries.isEmpty()) return false
        val last = visibleEntries.lastIndex
        val horizontalFlow = horizontal
        val cols = if (listMode) 1 else gridCols
        val pageRows = if (listMode) max(1, canvasView.visibleListRows()) else gridRows
        val next = if (horizontalFlow) {
            when (key) {
                // 无限向右: Up/Down move inside the fixed rows, Left/Right jump between
                // columns by one whole row-count (grid) or one whole column (list).
                GarahoKey.DPAD_UP -> if (selectedIndex % pageRows > 0) selectedIndex - 1 else selectedIndex
                GarahoKey.DPAD_DOWN -> if (selectedIndex % pageRows < pageRows - 1 && selectedIndex < last) selectedIndex + 1 else selectedIndex
                GarahoKey.DPAD_LEFT -> (selectedIndex - pageRows).coerceAtLeast(0)
                GarahoKey.DPAD_RIGHT -> (selectedIndex + pageRows).coerceAtMost(last)
                else -> return false
            }
        } else when (key) {
            GarahoKey.DPAD_UP -> (selectedIndex - cols).coerceAtLeast(0)
            GarahoKey.DPAD_DOWN -> (selectedIndex + cols).coerceAtMost(last)
            GarahoKey.DPAD_LEFT -> if (listMode) (selectedIndex - pageRows).coerceAtLeast(0) else (selectedIndex - 1).coerceAtLeast(0)
            GarahoKey.DPAD_RIGHT -> if (listMode) (selectedIndex + pageRows).coerceAtMost(last) else (selectedIndex + 1).coerceAtMost(last)
            else -> return false
        }
        val vertical = key == GarahoKey.DPAD_UP || key == GarahoKey.DPAD_DOWN
        if (next == selectedIndex && freeMovingAppId == null && vertical && !horizontalFlow) {
            // Already at the top/bottom edge: give a light out-and-back bounce instead of
            // a dead key press. Gated by animVerticalScroll / anim.scrollBounce / allOff.
            canvasView.triggerEdgeBounce(if (key == GarahoKey.DPAD_UP) -1 else 1)
            return true
        }
        if (freeMovingAppId != null && next != selectedIndex) {
            val ids = allEntries.map { it.app.id }.toMutableList()
            val curId = visibleEntries[selectedIndex].app.id
            val targetId = visibleEntries[next].app.id
            val from = ids.indexOf(curId)
            val to = ids.indexOf(targetId)
            if (from >= 0 && to >= 0) {
                ids.removeAt(from)
                ids.add(to, curId)
                saveFreeOrder(ids)
                reloadApps()
                selectedIndex = visibleEntries.indexOfFirst { it.app.id == curId }.coerceAtLeast(0)
                ensureSelectedVisible()
                canvasView.cancelBounce()
                canvasView.invalidate()
                return true
            }
        }
        if (next != selectedIndex) canvasView.cancelBounce()
        selectedIndex = next
        ensureSelectedVisible()
        canvasView.invalidate()
        return true
    }

    fun handleShortPress(key: GarahoKey): Boolean {
        if (closing) return true
        if (freeMovingAppId != null) {
            if (key == GarahoKey.OK || key == GarahoKey.BACK) {
                freeMovingAppId = null
                syncChrome()
                canvasView.invalidate()
                return true
            }
        }
        when (key) {
            GarahoKey.OK -> {
                val e = visibleEntries.getOrNull(selectedIndex) ?: return true
                onOpenApp(e.app, canvasView.screenRectFor(selectedIndex), canvasView.launchIconScreenRect(selectedIndex))
                return true
            }
            GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                if (fullTextQuery.isNotEmpty()) {
                    fullTextQuery = ""
                    applyFilter(resetPos = true)
                    return true
                }
                onClose()
                return true
            }
            GarahoKey.SOFT_LEFT_TOP -> {
                toggleListMode()
                return true
            }
            GarahoKey.SOFT_LEFT_BOTTOM -> {
                toggleSortMode()
                return true
            }
            GarahoKey.SOFT_RIGHT_TOP -> {
                when (DrawerKeyPolicy.topRightAction(listMode, fullTextQuery)) {
                    DrawerKeyPolicy.TopRightAction.CLEAR_SEARCH -> {
                        fullTextQuery = ""
                        applyFilter(resetPos = true)
                    }
                    DrawerKeyPolicy.TopRightAction.OPEN_SEARCH -> openFullTextSearchDialog()
                }
                return true
            }
            else -> {
                if (listMode) {
                    // Clean List Mode: 0–9, * and # are completely inert — no T9 search,
                    // no language cycling, no text dialog and no item activation. Consume
                    // them so they can never leak to the Home screen underneath.
                    if (DrawerKeyPolicy.listIgnores(key)) return true
                } else {
                    // Grid Mode positional numeric quick-launch.
                    val absIdx = if (horizontal) {
                        DrawerKeyPolicy.horizontalGridLaunchIndex(key, topRowIndex, gridCols, gridRows)
                    } else {
                        DrawerKeyPolicy.gridLaunchIndex(key, topRowIndex, gridCols, gridRows)
                    }
                    if (absIdx >= 0) {
                        val target = visibleEntries.getOrNull(absIdx) ?: return true
                        selectedIndex = absIdx
                        canvasView.invalidate()
                        onOpenApp(target.app, canvasView.screenRectFor(absIdx), canvasView.launchIconScreenRect(absIdx))
                        return true
                    }
                }
            }
        }
        return false
    }

    fun handleLongPress(key: GarahoKey): Boolean {
        if (closing) return true
        return when (key) {
            GarahoKey.OK -> {
                val e = visibleEntries.getOrNull(selectedIndex) ?: return true
                onOpenAppMenu(e.app)
                true
            }
            GarahoKey.BACK -> {
                if (fullTextQuery.isNotEmpty()) {
                    fullTextQuery = ""
                    applyFilter(resetPos = true)
                    true
                } else {
                    onClose()
                    true
                }
            }
            // List Mode ignores numeric/symbol keys on their long-press path too.
            else -> listMode && DrawerKeyPolicy.listIgnores(key)
        }
    }

    /**
     * App Drawer direct type-to-search entry ("即打即搜"): seed the full-text query with the
     * first typed character and open the full-screen search page prefilled with it. Called from
     * the coordinator's raw-key pre-pass via
     * [zes.grh.core.input.DrawerTypeSearchPolicy.openingChar].
     */
    fun openTypeToSearch(seed: String) {
        if (closing) return
        val initial = DrawerSearchPolicy.normalize(seed).take(DrawerSearchPolicy.MAX_QUERY_LENGTH)
        fullTextQuery = initial
        if (initial.isNotEmpty()) applyFilter(resetPos = true)
        openFullTextSearchDialog()
    }

    private fun openFullTextSearchDialog() {
        // Full-screen flat MD2 search page: tonal query field, 48dp single-column results,
        // accent matched-substring highlight, quiet inset focus + left bar and immediate
        // first-result focus. It reuses the drawer matcher, SearchAndSort's T9/Pinyin/Kana
        // engine and the shared keypad multi-tap text state. The page reports every live
        // query/result snapshot back so the drawer behind (and the launch zoom source rect)
        // stays exactly in sync, including numeric T9 results that the literal filter alone
        // would not contain.
        // Entering Search can re-lay out the host window with a transiently taller inset
        // frame (status-bar / OEM-nav-bar missing for a pass). Freeze tile/icon sizing on
        // the settled pre-Search viewport before the dialog window is added.
        lockSizingForSearch()
        val entries = allEntries.map { DrawerSearchEntry(it.app, it.reading) }
        val mirrorBackdrop = canMirrorBackdropForSearch()
        DrawerSearchScreen(
            home = home,
            keyConfig = keyConfig,
            entries = entries,
            initialQuery = fullTextQuery,
            onQueryChange = { rawQuery, visibleIds ->
                fullTextQuery = DrawerSearchPolicy.normalize(rawQuery)
                applyFilter(resetPos = true)
                if (fullTextQuery.isNotBlank()) {
                    val byId = allEntries.associateBy { it.app.id }
                    val ordered = visibleIds.mapNotNull { byId[it] }
                    if (ordered.isNotEmpty()) {
                        visibleEntries = ordered
                        selectedIndex = 0
                        topRowIndex = 0
                        canvasView.snapScrollTo(0)
                        canvasView.invalidate()
                        syncChrome()
                    }
                }
            },
            onLaunch = { app ->
                val idx = visibleEntries.indexOfFirst { it.app.id == app.id }
                val safe = if (idx >= 0) idx else 0
                selectedIndex = safe
                topRowIndex = when {
                    horizontal && listMode -> safe / max(1, canvasView.visibleListRows())
                    horizontal -> safe / max(1, gridRows)
                    listMode -> safe
                    else -> safe / max(1, gridCols)
                }
                ensureSelectedVisible()
                canvasView.snapScrollTo(topRowIndex)
                canvasView.invalidate()
                onOpenApp(app, canvasView.screenRectFor(safe), canvasView.launchIconScreenRect(safe))
            },
            // Search dismissal is the ONLY signal that arms the sizing-lock release: the lock
            // must stay frozen through the whole dialog lifetime and the close transition.
            onDismissed = { onSearchDialogDismissed() },
            // Mirror the drawer's own backdrop 1:1 (colour/opacity/blur/theme) and ink
            // so opening Search keeps the background visually continuous.
            drawerBackdrop = if (mirrorBackdrop) DrawerBackdropDrawable(this) else null,
            drawerInk = if (mirrorBackdrop) searchBackdropInk() else null,
            drawerBackdropSurface = if (mirrorBackdrop) searchBackdropSurface() else null
        ).show()
    }

    private fun ensureSelectedVisible() {
        if (horizontal) {
            val perColumn = if (listMode) max(1, canvasView.visibleListRows()) else max(1, gridRows)
            val curCol = selectedIndex / perColumn
            val visCols = if (listMode) 1 else canvasView.visibleGridColumns()
            if (curCol < topRowIndex) topRowIndex = curCol
            else if (curCol >= topRowIndex + visCols) topRowIndex = curCol - visCols + 1
            topRowIndex = topRowIndex.coerceAtLeast(0)
            canvasView.syncScrollTarget(topRowIndex)
            return
        }
        val cols = if (listMode) 1 else gridCols
        val visRows = if (listMode) max(1, canvasView.visibleListRows()) else gridRows
        val curRow = selectedIndex / cols
        if (curRow < topRowIndex) topRowIndex = curRow
        else if (curRow >= topRowIndex + visRows) topRowIndex = curRow - visRows + 1
        topRowIndex = topRowIndex.coerceAtLeast(0)
        canvasView.syncScrollTarget(topRowIndex)
    }

    /**
     * Header/search plate background: paints the same live material tile the desktop uses
     * (neumorphic relief, glass blur + rim, flat/dynamic face), then an optional accent
     * wash. Colours are read on every draw, never frozen.
     */
    private inner class MaterialPlateDrawable(
        private val inset: Float,
        private val accentWash: Int = 0
    ) : Drawable() {
        private val plate = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        override fun draw(canvas: Canvas) {
            val b = bounds
            plate.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
            if (plate.width() <= 0f || plate.height() <= 0f) return
            val cornerPx = drawerCornerPx()
            home.visuals.tile(canvas, plate, false, cornerRadiusPx = cornerPx)
            val radius = min(cornerPx, min(plate.width(), plate.height()) * 0.5f)
            if (accentWash > 0) {
                paint.color = ColorUtils.setAlphaComponent(home.visuals.accent, accentWash)
                canvas.drawRoundRect(plate, radius, radius, paint)
            }

        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Hardware-accelerated Canvas renderer for both Grid and List modes (zero allocations in onDraw). */
    private inner class DrawerCanvas(context: Context) : View(context) {
        private val listPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val scrollCuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val scrollCueTrack = RectF()
        private val scrollCueThumb = RectF()
        private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, d * 0.8f)
        }
        private val badgeTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 10f * sd; textLocale = Localization.textLocale(home) }
        private val labelTp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textLocale = Localization.textLocale(home) }
        private val cellRect = RectF()
        private val iconRect = RectF()
        private val badgeRect = RectF()

        // --- Independent gliding focus highlight layer (pre-allocated; zero alloc in onDraw) ---
        private val focusStartRect = RectF()
        private val focusEndRect = RectF()
        private val focusCurrentRect = RectF()
        private val focusTargetRect = RectF()
        private val glideEase = DecelerateInterpolator(1.8f)
        private val glideFun: (Float) -> Float = glideEase::getInterpolation
        private val springEase = OvershootInterpolator(1.1f)
        private var focusStartRadius = 0f
        private var focusCurrentRadius = 0f
        private var focusEndRadius = 0f
        private var focusTargetRadius = 0f
        private var focusAnimStartMs = 0L
        private var focusAnimActive = false
        private var focusAlpha = 1f
        private var focusScale = 1f
        private var focusInitialized = false

        // --- Smooth vertical scroll + edge bounce ---
        private val scrollTween = RetargetableTween(0f)
        private var scrollTargetRow = 0
        private var bouncePx = 0f
        private var bounceFromPx = 0f
        private var bouncePeakPx = 0f
        private var bounceStartMs = 0L
        private var bounceActive = false

        // --- Axis-aware touch scroll / fling (vertical rows or horizontal columns) ---
        private var dragging = false
        private var dragMoved = false
        private var dragDownX = 0f
        private var dragDownY = 0f
        private var dragStartScroll = 0f
        private var dragTracker: VelocityTracker? = null

        /**
         * Viewport height for all cell / row / icon size math. While the Drawer Search sizing
         * lock is active a transiently taller inset frame is clamped to the settled baseline
         * ([DrawerSizingLockPolicy]); otherwise the real laid-out height. Sizes must never be
         * derived from a partial/inflated viewport frame.
         */
        private fun sizingHeight(): Int {
            // Feed the measured viewport to the lock: a smaller one is honoured immediately
            // but only lowers the baseline after it persisted across frames (search banner),
            // so a one-frame inset shrink can never pin the drawer small.
            sizingLock = DrawerSizingLockPolicy.observe(sizingLock, height, SystemClock.uptimeMillis())
            return DrawerSizingLockPolicy.viewport(sizingLock, height)
        }

        /** Same locked viewport exposed to the outer view's material-stamp preparation. */
        fun sizingViewportHeightPx(): Int = sizingHeight()

        private fun listIconSizePx(): Float =
            DrawerSizePolicy.listIconPx(dp(28).toFloat(), iconSizePct, dp(10).toFloat(), dp(40).toFloat())

        fun listRowHeightPx(): Int =
            DrawerSizePolicy.listRowHeightPx(listIconSizePx(), dp(36).toFloat(), dp(14).toFloat())
                .roundToInt().coerceAtLeast(1)

        fun visibleListRows(): Int {
            val rowH = listRowHeightPx()
            return max(1, sizingHeight() / rowH)
        }

        // ---------- axis-aware grid / list metrics (无限向右) ----------

        /** Horizontal grid cells are squares grown from the fixed visible rows. */
        private fun gridCellHeight(): Float = (sizingHeight() - dp(6).toFloat() * (gridRows + 1)) / gridRows
        private fun gridCellWidth(): Float =
            if (horizontal) gridCellHeight() else (width - dp(6).toFloat() * (gridCols + 1)) / gridCols

        /** Whole grid columns visible on screen in horizontal mode; gridCols vertically. */
        fun visibleGridColumns(): Int {
            if (!horizontal) return gridCols
            val pad = dp(6).toFloat()
            val cw = gridCellWidth()
            if (cw <= 0f) return 1
            return max(1, floor((width - pad) / (cw + pad)).toInt())
        }

        /** Number of plain rows contained in one horizontal List column. */
        private fun listRowsPerColumn(): Int = max(1, visibleListRows())

        /**
         * Local content rect for an entry. [scroll] is either the current interpolated
         * scroll (for drawing) or the destination [topRowIndex] (for the gliding focus
         * target), matching the long-standing vertical behaviour.
         */
        private fun contentRectFor(index: Int, scroll: Float, out: RectF) {
            if (listMode) {
                if (horizontal) {
                    val rowH = listRowHeightPx().toFloat()
                    val per = listRowsPerColumn()
                    val col = index / per
                    val row = index % per
                    val left = dp(6).toFloat() + (col - scroll) * width
                    val top = row * rowH
                    out.set(left, top + dp(2), left + width - dp(6).toFloat(), top + rowH - dp(2))
                } else {
                    val rowH = listRowHeightPx().toFloat()
                    val top = (index - scroll) * rowH
                    out.set(dp(6).toFloat(), top + dp(2), width - dp(6).toFloat(), top + rowH - dp(2))
                }
            } else {
                val pad = dp(6).toFloat()
                val cw = gridCellWidth()
                val ch = gridCellHeight()
                if (horizontal) {
                    val col = index / gridRows
                    val row = index % gridRows
                    val l = pad + (col - scroll) * (cw + pad)
                    val t = pad + row * (ch + pad)
                    out.set(l, t, l + cw, t + ch)
                } else {
                    val row = index / gridCols - scroll
                    val col = index % gridCols
                    val l = pad + col * (cw + pad)
                    val t = pad + row * (ch + pad)
                    out.set(l, t, l + cw, t + ch)
                }
            }
        }

        // ---------- motion gating (per-frame pure policy) ----------

        private fun focusAnimAllowed(): Boolean {
            val cfg = home.board.layerConfig
            return DrawerMotionPolicy.focusGlideEnabled(
                allOff = !Fx.enabled(home.p),
                lowPerf = cfg.lowPerfMode,
                animFocusMove = cfg.animFocusMove,
                moveStyleId = cfg.focusMoveAnim.id
            )
        }

        private fun scrollAnimAllowed(): Boolean {
            val cfg = home.board.layerConfig
            return DrawerMotionPolicy.scrollEnabled(!Fx.enabled(home.p), cfg.lowPerfMode, cfg.animVerticalScroll)
        }

        private fun bounceAnimAllowed(): Boolean {
            val cfg = home.board.layerConfig
            return DrawerMotionPolicy.bounceEnabled(
                allOff = !Fx.enabled(home.p),
                lowPerf = cfg.lowPerfMode,
                animVerticalScroll = cfg.animVerticalScroll,
                animScrollBounce = cfg.animScrollBounce
            )
        }

        // ---------- smooth scroll / bounce entry points (called from the outer view) ----------

        /** Retarget the scroll tween from the current interpolated row; never queues. */
        fun syncScrollTarget(targetRow: Int) {
            if (targetRow == scrollTargetRow) return
            scrollTargetRow = targetRow
            val now = SystemClock.uptimeMillis()
            scrollTween.retarget(targetRow.toFloat(), now, scrollAnimAllowed())
            postInvalidateOnAnimation()
        }

        /** Jump to [targetRow] with no animation (search reset / mode switch). */
        fun snapScrollTo(targetRow: Int) {
            scrollTargetRow = targetRow
            scrollTween.snap(targetRow.toFloat())
            bounceActive = false
            bouncePx = 0f
            postInvalidateOnAnimation()
        }

        fun cancelBounce() {
            if (!bounceActive && bouncePx == 0f) return
            bounceActive = false
            bouncePx = 0f
            invalidate()
        }

        /** Edge press at the first/last item: a light out-and-back bounce of the whole list. */
        fun triggerEdgeBounce(direction: Int) {
            if (!bounceAnimAllowed()) return
            val strength = home.p.getInt("board.bounce", 60).coerceIn(0, 100)
            val ampDp = DrawerMotionPolicy.bounceAmplitudeDp(strength)
            if (ampDp <= 0f) return
            val now = SystemClock.uptimeMillis()
            sampleBounce(now)
            bounceFromPx = bouncePx
            bouncePeakPx = -direction * ampDp * d
            bounceStartMs = now
            bounceActive = true
            postInvalidateOnAnimation()
        }

        private fun sampleBounce(now: Long) {
            if (!bounceActive) return
            val p = ((now - bounceStartMs).toFloat() / DrawerMotionPolicy.BOUNCE_DURATION_MS).coerceIn(0f, 1f)
            bouncePx = DrawerMotionPolicy.bounceOffset(bounceFromPx, bouncePeakPx, p)
            if (p >= 1f) {
                bouncePx = 0f
                bounceActive = false
            }
        }

        private fun sampleAnimations(now: Long) {
            if (scrollTween.isActive) scrollTween.sample(now, DrawerMotionPolicy.SCROLL_DURATION_MS, glideFun)
            sampleBounce(now)
            sampleFocus(now)
        }

        // ---------- focus glide: interpolated rect + corner radius, interruptible ----------

        private fun sampleFocus(now: Long) {
            if (visibleEntries.isEmpty() || selectedIndex !in visibleEntries.indices || width <= 0 || sizingHeight() <= 0) {
                focusInitialized = false
                return
            }
            computeFocusTarget(focusTargetRect)
            focusTargetRadius = focusRadiusFor(focusTargetRect)
            if (!focusInitialized) {
                focusInitialized = true
                focusStartRect.set(focusTargetRect)
                focusEndRect.set(focusTargetRect)
                focusCurrentRect.set(focusTargetRect)
                focusStartRadius = focusTargetRadius
                focusEndRadius = focusTargetRadius
                focusCurrentRadius = focusTargetRadius
                focusAnimActive = false
                focusAlpha = 1f
                focusScale = 1f
                return
            }
            val moved = !sameRect(focusTargetRect, focusEndRect) || abs(focusTargetRadius - focusEndRadius) > 0.01f
            if (moved) {
                // Interrupt: continue from the currently interpolated rect and corner radius.
                focusStartRect.set(focusCurrentRect)
                focusStartRadius = focusCurrentRadius
                focusEndRect.set(focusTargetRect)
                focusEndRadius = focusTargetRadius
                focusAnimStartMs = now
                focusAnimActive = focusAnimAllowed()
                focusAlpha = 1f
                focusScale = 1f
                if (!focusAnimActive) {
                    focusCurrentRect.set(focusEndRect)
                    focusCurrentRadius = focusEndRadius
                    return
                }
            }
            if (!focusAnimActive) {
                focusCurrentRect.set(focusEndRect)
                focusCurrentRadius = focusEndRadius
                focusAlpha = 1f
                focusScale = 1f
                return
            }
            val cfg = home.board.layerConfig
            val dur = DrawerMotionPolicy.focusDurationMs(cfg.focusAnimDurationMs).toFloat()
            val p = ((now - focusAnimStartMs).toFloat() / dur).coerceIn(0f, 1f)
            if (p >= 1f) {
                focusAnimActive = false
                focusCurrentRect.set(focusEndRect)
                focusCurrentRadius = focusEndRadius
                focusAlpha = 1f
                focusScale = 1f
                return
            }
            when (cfg.focusMoveAnim) {
                FocusMoveAnim.FADE -> {
                    focusCurrentRect.set(focusEndRect)
                    focusCurrentRadius = focusEndRadius
                    focusAlpha = p
                    focusScale = 1f
                }
                FocusMoveAnim.SCALE_SWITCH -> {
                    focusCurrentRect.set(focusEndRect)
                    focusCurrentRadius = focusEndRadius
                    focusAlpha = p
                    focusScale = 0.90f + 0.10f * glideFun(p)
                }
                FocusMoveAnim.SPRING_GLIDE -> {
                    morphFocus(springEase.getInterpolation(p))
                    focusAlpha = 1f
                    focusScale = 1f
                }
                FocusMoveAnim.GLIDE_AND_SCALE -> {
                    morphFocus(glideFun(p))
                    focusAlpha = 1f
                    focusScale = 1f + 0.04f * sin(p * PI.toFloat())
                }
                else -> {
                    // GLIDE (and any glide-like style): smooth x/y/w/h + corner radius morph.
                    morphFocus(glideFun(p))
                    focusAlpha = 1f
                    focusScale = 1f
                }
            }
        }

        private fun morphFocus(t: Float) {
            focusCurrentRect.set(
                focusStartRect.left + (focusEndRect.left - focusStartRect.left) * t,
                focusStartRect.top + (focusEndRect.top - focusStartRect.top) * t,
                focusStartRect.right + (focusEndRect.right - focusStartRect.right) * t,
                focusStartRect.bottom + (focusEndRect.bottom - focusStartRect.bottom) * t
            )
            focusCurrentRadius = focusStartRadius + (focusEndRadius - focusStartRadius) * t
        }

        private fun sameRect(a: RectF, b: RectF): Boolean =
            abs(a.left - b.left) < 0.01f && abs(a.top - b.top) < 0.01f &&
                abs(a.right - b.right) < 0.01f && abs(a.bottom - b.bottom) < 0.01f

        /** Logical selection target for the target viewport top row. */
        private fun computeFocusTarget(out: RectF) {
            val idx = selectedIndex.coerceIn(0, visibleEntries.lastIndex)
            // Focus targets the destination (topRowIndex = target row column); for the
            // horizontal flow the same integer is the target left column.
            contentRectFor(idx, topRowIndex.toFloat(), out)
        }

        private val focusFrameRenderer = FocusFrameRenderer()

        /**
         * Focus frame + selection highlight radius: synchronized directly with Home via
         * [FocusFrameRenderer.resolveRadiusPx] (honors explicit `focus.radiusDp` when set,
         * or follows the live drawer corner radius when `-1`).
         */
        private fun focusRadiusFor(r: RectF): Float =
            FocusFrameRenderer.resolveRadiusPx(home.board.layerConfig, if (listMode) 0f else drawerCornerPx(), r.width(), r.height(), d)

        /**
         * Focused label colour resolved against the ACTUAL composited focus overlay via
         * [FocusFrameRenderer.focusedTextColor] — keeps crisp white ink on Light Grey tiles
         * instead of flipping to harsh black.
         */
        private fun focusedContent(): Int {
            val s = if (textBackgroundEstimate != 0) textBackgroundEstimate else home.visuals.surface
            return FocusFrameRenderer.focusedTextColor(
                config = home.board.layerConfig,
                tileSurface = s,
                baseInk = if (labelInk != 0) labelInk else ink,
                themeAccent = home.visuals.accent,
                animAlpha = focusAlpha
            )
        }

        private fun drawFocusHighlight(c: Canvas) {
            if (!focusInitialized) return
            if (focusCurrentRect.width() <= 0f || focusCurrentRect.height() <= 0f) return
            val cfg = home.board.layerConfig
            val cornerPx = if (cfg.focusRadiusDp >= 0) cfg.focusRadiusDp * d else focusCurrentRadius
            focusFrameRenderer.draw(
                canvas = c,
                baseRect = focusCurrentRect,
                config = cfg,
                themeAccent = home.visuals.accent,
                tileCornerRadiusPx = cornerPx,
                density = d,
                animAlpha = focusAlpha,
                animScale = focusScale
            )
        }

        private fun drawShortcutBadge(c: Canvas, text: String, rect: RectF, focused: Boolean) {
            val cfg = home.board.layerConfig
            val style = cfg.badgeStyle
            val alpha = (cfg.badgeOpacity.coerceIn(20, 100) * 255 / 100).coerceIn(30, 255)
            badgeBg.color = style.fillColor(alpha, focused = focused)
            val rad = rect.height() * 0.5f
            c.drawRoundRect(rect, rad, rad, badgeBg)
            badgeRing.color = style.ringColor(alpha, focused = focused)
            c.drawRoundRect(rect, rad, rad, badgeRing)
            badgeTp.color = style.textColor(alpha, focused = focused)
            val base = rect.centerY() - (badgeTp.ascent() + badgeTp.descent()) * 0.5f
            c.drawText(text, rect.centerX(), base, badgeTp)
        }

        fun screenRectFor(index: Int): RectF {
            val out = RectF()
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            contentRectFor(index, scrollTween.value, out)
            out.offset(loc[0].toFloat(), loc[1].toFloat())
            return out
        }

        /**
         * EXACT on-screen rect of the icon painted for [index] (same DrawerSizePolicy math as
         * drawList/drawGrid, including 40–130% icon size, padding and mode). List Mode has
         * no shortcut badge inset any more; both modes share the clean inset.
         * Used as the Frame-0 Zoom source rect so launch animation icons are pixel-identical.
         */
        fun launchIconScreenRect(index: Int): RectF {
            val out = RectF()
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            if (index !in visibleEntries.indices) return screenRectFor(index.coerceAtLeast(0))
            contentRectFor(index, scrollTween.value, cellRect)
            if (listMode) {
                val iconSz = listIconSizePx()
                // List Mode is badge-free: the icon always starts at the clean row inset.
                val x = cellRect.left + dp(8)
                val iy = loc[1] + cellRect.centerY() - iconSz * 0.5f
                out.set(loc[0] + x, iy, loc[0] + x + iconSz, iy + iconSz)
            } else {
                val cw = cellRect.width()
                val ch = cellRect.height()
                val l = cellRect.left
                val t = cellRect.top
                val fontSp = home.p.getInt("font.drawer", 12).coerceIn(9, 20).toFloat()
                labelTp.textSize = fontSp * sd
                val lineH = labelTp.descent() - labelTp.ascent()
                val iconAreaH = (if (showLabels) ch - lineH * 1.9f - dp(6) else ch - dp(8))
                    .coerceAtLeast(dp(16).toFloat())
                val maxFit = min(cw - dp(6), iconAreaH).coerceAtLeast(dp(14).toFloat())
                val iconSz = DrawerSizePolicy.gridIconPx(maxFit, iconSizePct, dp(10).toFloat())
                val ix = l + (cw - iconSz) * 0.5f
                val iy = t + dp(5) + max(0f, (iconAreaH - iconSz) * 0.5f)
                out.set(loc[0] + ix, loc[1] + iy, loc[0] + ix + iconSz, loc[1] + iy + iconSz)
            }
            return out
        }

        // ---------- axis-aware touch scroll / fling ----------

        /** Pixel distance of one scroll step: a grid column/row pitch or a list row/column. */
        private fun scrollPitch(): Float = when {
            listMode && horizontal -> width.toFloat().coerceAtLeast(1f)
            listMode -> listRowHeightPx().toFloat().coerceAtLeast(1f)
            horizontal -> (gridCellWidth() + dp(6)).coerceAtLeast(1f)
            else -> (gridCellHeight() + dp(6)).coerceAtLeast(1f)
        }

        private fun maxScrollIndex(): Float {
            val count = visibleEntries.size
            if (count <= 0) return 0f
            return if (horizontal) {
                val per = if (listMode) listRowsPerColumn() else max(1, gridRows)
                val lastCol = (count - 1) / per
                val vis = if (listMode) 1 else visibleGridColumns()
                max(0, lastCol - vis + 1).toFloat()
            } else if (listMode) {
                max(0, count - visibleListRows()).toFloat()
            } else {
                max(0, (count + gridCols - 1) / gridCols - gridRows).toFloat()
            }
        }

        private fun entryAt(x: Float, y: Float): Int? {
            val scroll = scrollTween.value
            for (i in visibleEntries.indices) {
                contentRectFor(i, scroll, cellRect)
                if (cellRect.contains(x, y)) return i
            }
            return null
        }

        /**
         * Touch scrolling for the Drawer canvas:
         *  - horizontal flow: a horizontal drag scrolls by columns; release flings by
         *    velocity then snaps to a whole column.
         *  - vertical flow: the existing up/down scroll continues to work exactly as a
         *    row-based drag + fling, so vertical touch scrolling is still available.
         * A tap selects the hit entry; tapping the already-selected entry opens it.
         */
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (visibleEntries.isEmpty()) return super.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    scrollTween.snap(scrollTween.value)
                    bounceActive = false
                    bouncePx = 0f
                    dragging = true
                    dragMoved = false
                    dragDownX = event.x
                    dragDownY = event.y
                    dragStartScroll = scrollTween.value
                    dragTracker?.recycle()
                    dragTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging) return false
                    dragTracker?.addMovement(event)
                    val dx = event.x - dragDownX
                    val dy = event.y - dragDownY
                    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                    if (!dragMoved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragMoved = true
                    if (dragMoved) {
                        // Axis-aware: horizontal flow scrolls by columns; vertical mode
                        // keeps its row-based scrolling (including the List columns).
                        val delta = if (horizontal) {
                            if (abs(dx) >= abs(dy)) dx else 0f
                        } else {
                            if (abs(dy) >= abs(dx)) dy else 0f
                        }
                        if (delta != 0f) {
                            val pitch = scrollPitch()
                            val v = (dragStartScroll - delta / pitch).coerceIn(0f, maxScrollIndex())
                            scrollTween.snap(v)
                            topRowIndex = (v + 0.5f).toInt().coerceAtLeast(0)
                            invalidate()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) return false
                    dragging = false
                    dragTracker?.addMovement(event)
                    dragTracker?.computeCurrentVelocity(1000)
                    if (dragMoved) {
                        val pitch = scrollPitch()
                        val velocity = if (horizontal) dragTracker?.xVelocity ?: 0f else dragTracker?.yVelocity ?: 0f
                        val current = scrollTween.value
                        var target = (current + 0.5f).toInt()
                        if (abs(velocity) > 300f) target = (current - velocity * 0.22f / pitch + 0.5f).toInt()
                        target = target.coerceIn(0, maxScrollIndex().toInt())
                        topRowIndex = target
                        scrollTargetRow = target
                        scrollTween.retarget(target.toFloat(), SystemClock.uptimeMillis(), scrollAnimAllowed())
                        postInvalidateOnAnimation()
                    } else {
                        val hit = entryAt(event.x, event.y)
                        if (hit != null) {
                            val wasSelected = hit == selectedIndex
                            selectedIndex = hit
                            ensureSelectedVisible()
                            invalidate()
                            if (wasSelected) {
                                onOpenApp(visibleEntries[hit].app, screenRectFor(hit), launchIconScreenRect(hit))
                            }
                        }
                    }
                    dragTracker?.recycle()
                    dragTracker = null
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return false
                    dragging = false
                    dragTracker?.recycle()
                    dragTracker = null
                    topRowIndex = (scrollTween.value + 0.5f).toInt().coerceIn(0, maxScrollIndex().toInt())
                    scrollTargetRow = topRowIndex
                    scrollTween.retarget(topRowIndex.toFloat(), SystemClock.uptimeMillis(), scrollAnimAllowed())
                    postInvalidateOnAnimation()
                    return true
                }
                else -> return super.onTouchEvent(event)
            }
        }

        override fun onDraw(c: Canvas) {
            if (labelAutoShadow) {
                labelTp.setShadowLayer(
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_RADIUS_DP * d,
                    0f,
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_DY_DP * d,
                    zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_COLOR
                )
            } else {
                labelTp.clearShadowLayer()
            }
            if (width <= 0 || sizingHeight() <= 0) return
            // Follow / radius may change without a layout pass: re-prepare the shared
            // material stamps on the first frame that sees a different resolved radius.
            if (drawerCornerPx() != preparedCornerPx) prepareDrawerMaterial()
            val now = SystemClock.uptimeMillis()
            sampleAnimations(now)
            val tf = FontManager.current ?: Typeface.DEFAULT
            labelTp.typeface = tf
            badgeTp.typeface = tf

            if (visibleEntries.isEmpty()) {
                labelTp.textAlign = Paint.Align.CENTER
                labelTp.textSize = 14f * sd
                labelTp.color = ColorUtils.setAlphaComponent(backdropInk, 160)
                c.drawText(home.getString(R.string.gui_s_073), width * 0.5f, sizingHeight() * 0.45f, labelTp)
                if (scrollTween.isActive || bounceActive) postInvalidateOnAnimation()
                return
            }

            val save = c.save()
            if (bouncePx != 0f) c.translate(0f, bouncePx)
            if (listMode) drawList(c) else drawGrid(c)
            c.restoreToCount(save)
            drawScrollCue(c)
            if (scrollTween.isActive || bounceActive || focusAnimActive) postInvalidateOnAnimation()
        }

        private fun drawList(c: Canvas) {
            val iconSz = listIconSizePx()
            val fontSp = home.p.getInt("font.drawer", 13).coerceIn(9, 24).toFloat()
            labelTp.textAlign = Paint.Align.LEFT
            labelTp.textSize = fontSp * sd
            val scroll = scrollTween.value
            val first: Int
            val last: Int
            if (horizontal) {
                // Plain rectangular rows are grouped in full-height columns that flow right.
                val per = listRowsPerColumn()
                val firstCol = floor(scroll).toInt()
                first = firstCol * per
                last = min(visibleEntries.lastIndex, first + 2 * per - 1)
            } else {
                first = floor(scroll).toInt()
                last = min(visibleEntries.lastIndex, first + visibleListRows() + 1)
            }
            if (first > visibleEntries.lastIndex) return

            // List faces stay flat even when grid tiles use glass rims or relief.
            listPaint.color = home.visuals.surface
            var idx = first
            while (idx <= last) {
                contentRectFor(idx, scroll, cellRect)
                idx++
                if (cellRect.right <= 0f || cellRect.left >= width ||
                    cellRect.bottom <= 0f || cellRect.top >= sizingHeight()) continue
                c.drawRect(cellRect, listPaint)
            }

            // 2) Independent gliding focus highlight.
            drawFocusHighlight(c)

            // 3) Only the icon and label are painted above the highlight — List Mode stays
            //    clean (Grid Mode's shortcut overlay lives in drawGrid below).
            idx = first
            while (idx <= last) {
                val i = idx++
                contentRectFor(i, scroll, cellRect)
                if (cellRect.right <= 0f || cellRect.left >= width ||
                    cellRect.bottom <= 0f || cellRect.top >= sizingHeight()) continue
                val e = visibleEntries[i]
                val focused = i == selectedIndex
                val x = cellRect.left + dp(8)
                val bmp = home.visuals.icon(e.app.component)
                if (bmp != null) {
                    val iy = cellRect.centerY() - iconSz * 0.5f
                    iconRect.set(x, iy, x + iconSz, iy + iconSz)
                    home.visuals.drawIconShadow(c, bmp, iconRect)
                    c.drawBitmap(bmp, null, iconRect, null)
                }
                val textL = x + iconSz + dp(10)
                val maxW = (cellRect.right - textL - dp(10)).coerceAtLeast(1f)
                labelTp.color = if (focused) focusedContent() else labelInk
                val shown = TextUtils.ellipsize(e.app.name, labelTp, maxW, TextUtils.TruncateAt.END).toString()
                val base = cellRect.centerY() - (labelTp.ascent() + labelTp.descent()) * 0.5f
                c.drawText(shown, textL, base, labelTp)
            }
        }

        private fun drawGrid(c: Canvas) {
            val pad = dp(6).toFloat()
            val cw = gridCellWidth()
            val ch = gridCellHeight()
            if (cw <= 0f || ch <= 0f) return
            val cornerPx = drawerCornerPx()
            val fontSp = home.p.getInt("font.drawer", 12).coerceIn(9, 20).toFloat()
            labelTp.textAlign = Paint.Align.CENTER
            labelTp.textSize = fontSp * sd
            val lineH = labelTp.descent() - labelTp.ascent()
            val scroll = scrollTween.value
            val first: Int
            val last: Int
            if (horizontal) {
                // Fixed rows: columns are `gridRows` entries tall and stream to the right.
                val firstCol = floor(scroll).toInt()
                first = firstCol * gridRows
                last = min(visibleEntries.lastIndex,
                    first + (visibleGridColumns() + 1) * gridRows + gridRows - 1)
            } else {
                val firstRow = floor(scroll).toInt()
                first = firstRow * gridCols
                last = min(visibleEntries.lastIndex,
                    first + (gridRows + 1) * gridCols + gridCols - 1)
            }
            if (first > visibleEntries.lastIndex) return

            // 1) Material tiles.
            var idx = first
            while (idx <= last) {
                val i = idx++
                contentRectFor(i, scroll, cellRect)
                if (cellRect.right <= 0f || cellRect.left >= width ||
                    cellRect.bottom <= 0f || cellRect.top >= sizingHeight()) continue
                home.visuals.tile(c, cellRect, false, cornerRadiusPx = cornerPx)
            }

            // 2) Independent gliding focus highlight, under icons and numeric badges.
            drawFocusHighlight(c)

            // 3) Icons, labels and numeric shortcut badges are painted after the highlight.
            idx = first
            while (idx <= last) {
                val i = idx++
                contentRectFor(i, scroll, cellRect)
                if (cellRect.right <= 0f || cellRect.left >= width ||
                    cellRect.bottom <= 0f || cellRect.top >= sizingHeight()) continue
                val e = visibleEntries[i]
                val focused = i == selectedIndex

                val iconAreaH = (if (showLabels) ch - lineH * 1.9f - dp(6) else ch - dp(8)).coerceAtLeast(dp(16).toFloat())
                val maxFit = min(cw - dp(6), iconAreaH).coerceAtLeast(dp(14).toFloat())
                // 100% leaves headroom for 130%; the slider then scales the full 40–130% range.
                val iconSz = DrawerSizePolicy.gridIconPx(maxFit, iconSizePct, dp(10).toFloat())
                val ix = cellRect.centerX() - iconSz * 0.5f
                val iy = cellRect.top + dp(5) + max(0f, (iconAreaH - iconSz) * 0.5f)
                val bmp = home.visuals.icon(e.app.component)
                if (bmp != null) {
                    iconRect.set(ix, iy, ix + iconSz, iy + iconSz)
                    home.visuals.drawIconShadow(c, bmp, iconRect)
                    c.drawBitmap(bmp, null, iconRect, null)
                }
                if (showLabels) {
                    labelTp.color = if (focused) focusedContent() else labelInk
                    val maxW = (cw - dp(6)).coerceAtLeast(1f)
                    val name = e.app.name
                    val oneLine = labelTp.measureText(name) <= maxW
                    // Equal air above/below the label block, derived from the real metrics.
                    val blockTop = DrawerGridLabelPolicy.blockTop(
                        cellRect.bottom, iy + iconSz, lineH, if (oneLine) 1 else 2
                    )
                    val firstBaseline = blockTop - labelTp.ascent()
                    if (oneLine) {
                        c.drawText(name, cellRect.centerX(), firstBaseline, labelTp)
                    } else {
                        // 2-line wrap for compact Garaho grid cells
                        val breakAt = labelTp.breakText(name, true, maxW, null)
                        val line1 = name.substring(0, breakAt)
                        val rest = name.substring(breakAt)
                        val line2 = TextUtils.ellipsize(rest, labelTp, maxW, TextUtils.TruncateAt.END).toString()
                        c.drawText(line1, cellRect.centerX(), firstBaseline, labelTp)
                        c.drawText(line2, cellRect.centerX(), firstBaseline + lineH, labelTp)
                    }
                }

                // Shortcut badge LAST (after drawIcon and label): it can never be occluded.
                // Rounded pill + thin ring keeps it legible over every material.
                if (showShortcutIndicators) {
                    val badge = if (horizontal) {
                        FocusNavigator.badgeLabelForCell(
                            col = i / gridRows,
                            row = i % gridRows,
                            cols = gridCols,
                            viewportRows = gridRows,
                            viewportTopRow = 0,
                            horizontal = true,
                            viewportLeftColumn = topRowIndex
                        )
                    } else {
                        FocusNavigator.badgeLabelForCell(i % gridCols, i / gridCols - topRowIndex, gridCols, gridRows, 0)
                    }
                    if (badge.isNotEmpty()) {
                        val bs = dp(16).toFloat()
                        badgeRect.set(cellRect.left + dp(4), cellRect.top + dp(4), cellRect.left + dp(4) + bs, cellRect.top + dp(4) + bs)
                        drawShortcutBadge(c, badge, badgeRect, focused)
                    }
                }
            }
        }

        /**
         * Thin always-on scroll-position cue for the grid/list Drawer (vertical by default; a
         * horizontal inset for the optional horizontal flow). The 320dp viewport previously gave
         * no hint that rows continued below; a 2dp rail + 4dp thumb now makes the remaining
         * content discoverable without adding a card or stealing row width.
         */
        private fun drawScrollCue(c: Canvas) {
            if (visibleEntries.isEmpty()) return
            val maxScroll = maxScrollIndex()
            if (maxScroll <= 0.01f) return
            val scroll = scrollTween.value.coerceIn(0f, maxScroll)
            val progress = (scroll / maxScroll).coerceIn(0f, 1f)
            val viewportUnits = when {
                horizontal -> if (listMode) 1f else visibleGridColumns().toFloat()
                listMode -> visibleListRows().toFloat()
                else -> gridRows.toFloat()
            }
            val totalUnits = viewportUnits + maxScroll
            val thumbFraction = (viewportUnits / totalUnits).coerceIn(0.18f, 1f)
            val rail = 2f * d
            val thumb = 4f * d
            if (!horizontal) {
                val top = dp(10).toFloat()
                val bottom = (sizingHeight() - dp(10)).toFloat().coerceAtLeast(top + thumb)
                val trackH = (bottom - top).coerceAtLeast(1f)
                val thumbH = (trackH * thumbFraction).coerceAtLeast(dp(22).toFloat()).coerceAtMost(trackH)
                val thumbTop = top + (trackH - thumbH) * progress
                val cx = width - 3.5f * d
                scrollCueTrack.set(cx - rail * 0.5f, top, cx + rail * 0.5f, bottom)
                scrollCueThumb.set(cx - thumb * 0.5f, thumbTop, cx + thumb * 0.5f, thumbTop + thumbH)
            } else {
                val left = dp(10).toFloat()
                val right = width - dp(10).toFloat()
                val trackW = (right - left).coerceAtLeast(1f)
                val thumbW = (trackW * thumbFraction).coerceAtLeast(dp(26).toFloat()).coerceAtMost(trackW)
                val thumbLeft = left + (trackW - thumbW) * progress
                val cy = sizingHeight() - dp(4).toFloat()
                scrollCueTrack.set(left, cy - rail * 0.5f, right, cy + rail * 0.5f)
                scrollCueThumb.set(thumbLeft, cy - thumb * 0.5f, thumbLeft + thumbW, cy + thumb * 0.5f)
            }
            scrollCuePaint.color = ColorUtils.setAlphaComponent(labelInk, 46)
            c.drawRoundRect(scrollCueTrack, rail, rail, scrollCuePaint)
            scrollCuePaint.color = ColorUtils.setAlphaComponent(labelInk, 170)
            c.drawRoundRect(scrollCueThumb, thumb, thumb, scrollCuePaint)
        }
    }
}

/**
 * Search-page window background that repaints the App Drawer's exact backdrop at the dialog
 * viewport. Used only in Follow-Home mode with an opaque drawer backdrop; Solid mode keeps
 * the App-UI light/dark surface and low-opacity/custom transparent drawer modes keep the
 * unified internal Follow-Home backdrop.
 */
internal class DrawerBackdropDrawable(private val drawer: GarahoDrawerView) : Drawable() {
    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.clipRect(0, 0, b.width(), b.height())
        drawer.drawSearchBackdrop(canvas, b.width(), b.height())
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
