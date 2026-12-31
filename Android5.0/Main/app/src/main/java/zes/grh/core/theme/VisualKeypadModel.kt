package zes.grh.core.theme

/**
 * Pure-JVM navigation and value policy shared by the keypad-first Theme and Icon editors.
 *
 * The legacy [VisualEditor] was a touch sheet based on `SeekBar`, `SwitchCompat`, `GridView`
 * and `Spinner`.  The replacement screens keep every persisted `visual.*` / `dialog.*` key
 * and its original range, but expose them through a single vertical keypad list:
 *
 *  - D-pad Up / Down moves the focus (wrap-around, long-press repeat, auto-scroll);
 *  - D-pad Left / Right steps the focused number/choice (clamped at the range ends);
 *  - OK opens the exact-number editor, choice picker, colour picker or an action;
 *  - Back / the right-bottom softkey closes the screen.
 *
 * Everything in this object is Android-free so the stepping, wrap-around, Neumorphism
 * finish mapping and the original numeric ranges can be verified by plain JUnit tests.
 */
internal object VisualKeypadModel {

    // ------------------------------------------------------------------ generic D-pad

    /** Wraps [index] by [delta] inside `0 until count` (e.g. list focus and choice cycles). */
    fun moveSelection(index: Int, delta: Int, count: Int): Int {
        if (count <= 0) return 0
        return ((index + delta) % count + count) % count
    }

    /** Clamped step for a numeric value; the editor never lets a parameter leave its range. */
    fun step(value: Int, delta: Int, min: Int, max: Int): Int =
        (value + delta).coerceIn(min, max)

    /**
     * Held D-pad Left / Right acceleration.  The first presses move one unit, after five
     * repeats five units and after twelve repeats ten units, so long lists/values stay
     * reachable on a 240 dp slider without forcing hundreds of presses.
     */
    fun repeatMultiplier(repeatCount: Int): Int = when {
        repeatCount > 12 -> 10
        repeatCount > 5 -> 5
        else -> 1
    }

    /** One repeat-aware step (used by both the main list and the numeric sub-page). */
    fun repeatStep(
        value: Int,
        direction: Int,
        min: Int,
        max: Int,
        repeatCount: Int,
        unit: Int = 1
    ): Int = step(value, direction * unit * repeatMultiplier(repeatCount), min, max)

    // ------------------------------------------------------------------ theme material

    /** Shared order with the new Settings screen: Flat, Neumorphism, Glass, Modern. */
    val themeOrder: List<Int> = ThemePolicy.orderedThemes

    fun themeIndex(theme: Int): Int =
        themeOrder.indexOf(ThemePolicy.normalizeTheme(theme)).let { if (it < 0) 0 else it }

    fun themeAt(index: Int): Int = themeOrder[moveSelection(index, 0, themeOrder.size)]

    /** Left/Right cycle through the four first-class materials (never legacy Dynamic). */
    fun nextTheme(current: Int, delta: Int): Int = themeAt(themeIndex(current) + delta)

    /** Neumorphism forces a solid backdrop in [Material]; the wallpaper block is hidden. */
    fun hasWallpaper(theme: Int): Boolean = ThemePolicy.normalizeTheme(theme) != ThemePolicy.NEUMORPHISM

    /** Flat and Modern use the flat surface block (base/face/alpha); Dynamic is gone. */
    fun usesSurface(theme: Int): Boolean =
        ThemePolicy.normalizeTheme(theme).let { it == ThemePolicy.FLAT || it == ThemePolicy.MODERN }

    fun usesNeo(theme: Int): Boolean = ThemePolicy.normalizeTheme(theme) == ThemePolicy.NEUMORPHISM

    fun usesGlass(theme: Int): Boolean = ThemePolicy.normalizeTheme(theme) == ThemePolicy.GLASS

    /** Modern defaults to fully transparent tiles; Flat's original default is opaque 100%. */
    fun defaultTileAlpha(theme: Int): Int = if (ThemePolicy.normalizeTheme(theme) == ThemePolicy.MODERN) 0 else 100

    // ------------------------------------------------------------------ wallpaper

    const val WALL_SOLID = 0
    const val WALL_SYSTEM = 1
    const val WALL_IMAGE = 2
    val wallOrder: List<Int> = listOf(WALL_SOLID, WALL_SYSTEM, WALL_IMAGE)

    fun wallIndex(source: Int): Int = wallOrder.indexOf(source.coerceIn(WALL_SOLID, WALL_IMAGE)).let { if (it < 0) 0 else it }

    fun nextWallSource(current: Int, delta: Int): Int = wallOrder[moveSelection(wallIndex(current), delta, wallOrder.size)]

    /**
     * Selecting the "custom image" source is only safe when the app-private copy already
     * exists; otherwise the legacy flow opens the SAF picker and only persists `wall=2`
     * after the import succeeds (see `VisualEditor.result`).
     */
    fun needsWallpaperPicker(source: Int, imageExists: Boolean): Boolean =
        source == WALL_IMAGE && !imageExists

    /** Neumorphism always renders a solid backdrop even if an old `visual.wall=2` is stored. */
    fun effectiveWallSource(theme: Int, stored: Int): Int =
        if (hasWallpaper(theme)) stored.coerceIn(WALL_SOLID, WALL_IMAGE) else WALL_SOLID

    fun wallDimVisible(theme: Int, stored: Int): Boolean = effectiveWallSource(theme, stored) != WALL_SOLID

    /** The glass blur controls only apply to the Glass material (and only while blur is on). */
    fun blurRadiusVisible(theme: Int, blurEnabled: Boolean): Boolean = usesGlass(theme) && blurEnabled

    // ------------------------------------------------------------------ Neumorphism finish

    /**
     * Legacy Neumorphism editor order: 0 Soft white, 1 Light gray, 2 Dark gray, 3 White,
     * 4 Black, 5 Custom.  It maps to the persisted `visual.neo` 0..9 umbrella index:
     * 0/1/2 = white-family bases, 3..5 = white A/B/C, 6..8 = black A/B/C, 9 = custom base.
     */
    const val NEO_FINISH_COUNT = 6

    fun neoFinishIndex(neo: Int): Int = when (val n = neo.coerceIn(0, 9)) {
        in 0..2 -> n
        in 3..5 -> 3
        in 6..8 -> 4
        else -> 5
    }

    fun neoFromFinish(index: Int): Int {
        val i = index.coerceIn(0, NEO_FINISH_COUNT - 1)
        return if (i >= 3) (i - 2) * 3 else i
    }

    fun neoShowsVariant(neo: Int): Boolean = neo in 3..8

    fun neoVariant(neo: Int): Int = when (neo) {
        in 3..5 -> neo - 3
        in 6..8 -> neo - 6
        else -> 0
    }

    fun neoWithVariant(neo: Int, variant: Int): Int {
        val v = variant.coerceIn(0, 2)
        return when (neo) {
            in 3..5 -> 3 + v
            in 6..8 -> 6 + v
            else -> neo
        }
    }

    fun neoCustomBase(neo: Int): Boolean = neo == 9

    /** Custom base palette of the legacy Neumorphism editor (five preset choices). */
    val neoBasePalette: List<Int> = listOf(
        rgb(0xE4E7EC), rgb(0xC8CDD4), rgb(0x2B2E33), rgb(0xDCE8E6), rgb(0xEADDD8)
    )

    /** Original flat "Tile color" quick choices; "Custom color" opens the keypad colour editor. */
    val flatFacePalette: List<Int> = listOf(rgb(0xFAFAFA), rgb(0xD1D5DB), rgb(0x30343A))

    /** Original "Desktop color" quick choices. */
    val flatBasePalette: List<Int> = flatBases

    // ------------------------------------------------------------------ icon shape

    const val ICON_SHAPE_COUNT = 5

    fun stepIconShape(current: Int, delta: Int): Int =
        moveSelection(current.coerceIn(0, ICON_SHAPE_COUNT - 1), delta, ICON_SHAPE_COUNT)

    /** Custom corner radius only applies to the "Custom corners" shape. */
    fun iconCornerVisible(uniform: Boolean, shape: Int): Boolean = uniform && shape == 4

    /** Labels (and their size row) are hidden while "Hide app names" is on. */
    fun labelSizeVisible(labels: Boolean): Boolean = labels

    // ------------------------------------------------------------------ numeric specs

    /**
     * One persisted numeric setting from the old Theme / Icon sheets.  The [key] is the
     * suffix of `visual.<key>` (except `dialog.corner`), and [default] mirrors the legacy
     * `parameter(...)` default exactly.
     */
    enum class Num(
        val key: String,
        val min: Int,
        val max: Int,
        val default: Int,
        val unit: String,
        val step: Int = 1
    ) {
        TILE_RADIUS("radius", 0, 240, 0, " dp"),
        DIALOG_CORNER("dialog.corner", 0, 32, 12, " dp"),
        WALL_DIM("wallDim", 0, 100, 0, "%"),
        TILE_ALPHA("alpha", 0, 100, 100, "%"),
        NEO_SHADOW("shadow", 0, 200, 100, "%"),
        NEO_GLOSS("gloss", 0, 200, 100, "%"),
        NEO_OFFSET("offset", 0, 24, 6, " dp"),
        NEO_SOFT("soft", 0, 36, 10, " dp"),
        NEO_ANGLE("angle", 0, 360, 315, "°"),
        NEO_PRESS("press", 0, 100, 80, "%"),
        GLASS_FROST("frost", 0, 100, 53, "%"),
        GLASS_BLUR_RADIUS("blurRadius", 0, 64, 18, " dp"),
        GLASS_SATURATION("saturation", 0, 160, 65, "%"),
        ICON_SCALE("iconScale", 12, 100, 39, "%"),
        ICON_LABEL_SP("labelSp", 7, 36, 15, " sp"),
        ICON_ZOOM("zoom", 50, 140, 100, "%"),
        ICON_CORNER("corner", 0, 50, 30, "%"),
        ICON_SHADOW_INTENSITY("iconShadowIntensity", 0, 200, 100, "%"),
        ICON_SHADOW_OFFSET("iconShadowOffset", 0, 24, 3, " dp"),
        ICON_SHADOW_SOFT("iconShadowSoft", 0, 36, 6, " dp"),
        ICON_SHADOW_ANGLE("iconShadowAngle", 0, 360, 315, "°");

        /** SharedPreferences key; the dialog corner lives outside the `visual.` namespace. */
        val prefKey: String get() = if (key == "dialog.corner") key else "visual.$key"

        fun clamp(value: Int): Int = value.coerceIn(min, max)

        fun format(value: Int): String = "$value$unit"

        fun repeatStep(current: Int, direction: Int, repeatCount: Int): Int =
            VisualKeypadModel.repeatStep(current, direction, min, max, repeatCount, step)
    }

    // ------------------------------------------------------------------ tile layouts

    /**
     * The old Icon screen linked "2×1 / 4×2 / 1×2 / 2×4" rectangular tile layouts to the
     * touch drag editor.  The keypad replacement edits the most important per-layout
     * fields of the same `tile.layout.<size>` JSON (RectTileSpec) numerically.
     */
    val tileLayoutKeys: List<String> = listOf("2x1", "4x2", "1x2", "2x4")

    enum class TileNum(val field: String, val min: Int, val max: Int, val unit: String) {
        ICON_SIZE("iconSize", 15, 120, ""),
        ICON_OPACITY("iconOpacity", 0, 100, "%"),
        LABEL_SIZE("labelSize", 8, 60, ""),
        LABEL_OPACITY("labelOpacity", 0, 100, "%"),
        MAX_LINES("labelMaxLines", 1, 6, "");

        fun clamp(value: Int): Int = value.coerceIn(min, max)

        fun format(value: Int): String = "$value$unit"
    }

    enum class TileChoice(val field: String, val count: Int) {
        SHOW_ICON("iconVisible", 2),
        SHOW_LABEL("labelVisible", 2),
        LABEL_DIRECTION("labelDir", 2),
        LABEL_ALIGN("labelAlign", 3),
        LABEL_WEIGHT("labelWeight", 5)
    }

    const val TILE_FINE_MIN = -100
    const val TILE_FINE_MAX = 100
}
