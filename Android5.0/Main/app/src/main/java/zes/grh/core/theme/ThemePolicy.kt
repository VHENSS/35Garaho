package zes.grh.core.theme

import zes.grh.R
import zes.grh.core.grid.FocusVisualStyle

/**
 * Four first-class material styles stored in `visual.theme`: 0 Flat, 1 Neumorphism,
 * 2 Glass, 4 Modern. Legacy Dynamic (3) is excluded and normalised to Flat.
 *
 * Dynamic Color was removed from the product. Legacy prefs / .vhlbackup values 3 (old
 * dynamic) and 4 (removed experimental theme) are normalised to Flat by
 * [ThemePolicy.normalizeTheme] so they never crash and never resurrect a missing renderer.
 * Numeric indices 0/1/2 remain part of the on-disk/backup contract; Neumorphism keeps its
 * embossed relief and Glass keeps its own frosted blur/shadow rim (never relief stamps).
 */
enum class ThemeMaterial(
    val index: Int,
    val labelRes: Int,
    val usesNeumorphicRelief: Boolean,
    val usesGlass: Boolean
) {
    FLAT(0, R.string.v_flat, false, false),
    NEUMORPHISM(1, R.string.v_neo, true, false),
    GLASS(2, R.string.v_glass, false, true),
    MODERN(4, R.string.v_modern, false, false);

    companion object {
        fun fromIndex(index: Int): ThemeMaterial =
            values().firstOrNull { it.index == index } ?: FLAT
    }
}

/**
 * Pure-JVM material policy shared by [Material], [Visuals] and the drawer renderer.
 * Keeping the index -> style mapping in one place makes the "Neumorphism vs Glass"
 * contract testable without Android.
 */
object ThemePolicy {
    const val FLAT = 0
    const val NEUMORPHISM = 1
    const val GLASS = 2
    /** New standalone transparent-tile + system-wallpaper theme (never aliases Flat). */
    const val MODERN = 4

    /** Legacy stored value for the removed Dynamic Color material. Read-only compatibility. */
    const val LEGACY_DYNAMIC = 3

    /** Each supported index exactly once, in visual-editor choice order. */
    val orderedThemes: List<Int> = listOf(FLAT, NEUMORPHISM, GLASS, MODERN)

    /**
     * Any legacy/unrecognised value (old dynamic 3, removed experimental 4, negative,
     * out-of-range) falls back safely to Flat.
     */
    fun normalizeTheme(raw: Int): Int = when (raw) {
        FLAT, NEUMORPHISM, GLASS, MODERN -> raw
        else -> FLAT
    }

    /**
     * Intermediate builds exposed a one-tap "Standard Mode" preset (`visual.standardMode=true`)
     * that left `visual.theme` at Flat. Map that preset to the first-class Modern theme once,
     * preserving its already-written transparent/wallpaper/shadow state and never touching
     * Flat for fresh or normal Flat users. Returns true when a legacy flag was migrated.
     */
    fun migrateLegacyStandardMode(prefs: android.content.SharedPreferences): Boolean {
        var migrated = false
        if (prefs.getBoolean("visual.standardMode", false)) {
            prefs.edit().putInt("visual.theme", MODERN)
                .remove("visual.standardMode")
                .putBoolean("visual.modernMigrated", true)
                .putBoolean("visual.legacyMacroRecovered", true).apply()
            migrated = true
        }
        // One-time recovery for a device that clicked the old destructive one-click macro:
        // theme stayed Flat while tile opacity became 0 with the exact macro footprint
        // (system wall + 20% dim + both shadows + strong focus). Restore Flat's real defaults.
        if (!prefs.getBoolean("visual.legacyMacroRecovered", false)) {
            val e = prefs.edit().putBoolean("visual.legacyMacroRecovered", true)
            val looksLikeOldMacro = normalizeTheme(prefs.getInt("visual.theme", 0)) == FLAT &&
                prefs.getInt("tile.bgOpacity", 100) == 0 &&
                prefs.getInt("visual.wall", 0) == 1 &&
                prefs.getInt("visual.wallDim", 0) == 20 &&
                prefs.getBoolean("tile.textShadow", false) &&
                prefs.getBoolean("tile.iconShadow", false)
            if (looksLikeOldMacro && !migrated) {
                e.putInt("tile.bgOpacity", 100).putInt("tile.fgOpacity", 100)
                    .putBoolean("tile.textShadow", false).putBoolean("tile.iconShadow", false)
                    .putInt("focus.opacity", 88).putInt("focus.strokeDp", 3)
                    .putInt("focus.style", FocusVisualStyle.FILL_AND_BORDER.id)
                    .putInt("visual.wall", 0).putInt("visual.dynamicWall", 0)
                    .putInt("visual.wallDim", 0).putBoolean("visual.iconShadow", false)
                    .remove("visual.wallUri").remove("visual.dynamicWallUri")
            }
            e.apply()
        }
        return migrated
    }

    fun materialFor(theme: Int): ThemeMaterial = ThemeMaterial.fromIndex(normalizeTheme(theme))

    fun labelResFor(theme: Int): Int = materialFor(theme).labelRes

    /** True only for Neumorphism (index 1); Glass (index 2) never uses embossed relief. */
    fun usesRelief(theme: Int): Boolean = materialFor(theme).usesNeumorphicRelief

    fun usesGlass(theme: Int): Boolean = materialFor(theme).usesGlass

    /** Flat paints a flat face; Neumorphism and Glass render their own surfaces. */
    fun isFlat(theme: Int): Boolean = materialFor(theme) == ThemeMaterial.FLAT
}

/**
 * Pure-JVM Theme Polarity constants & resolution for split Home Screen vs. App UI polarity.
 *
 * Modes stored in `visual.darkMode` (Home) and `visual.appDarkMode` (Settings/Dialogs/Control Center):
 *  - 0 = FOLLOW_SYSTEM
 *  - 1 = LIGHT (`#FFFFFF` App UI / `#DDDDDD` Home)
 *  - 2 = DARK (`#121212` App UI / `#1C1F24` Home)
 *  - 3 = LIGHT_GREY (ADB-sampled KYF42 OEM system softkey bar `#5F686D` background + lifted `#6E787E` tile surface)
 */
object ThemePolarity {
    const val FOLLOW_SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    const val LIGHT_GREY = 3

    /** Exact RGB/HEX background of Kyocera KYF42 native system softkey bar (ADB-sampled). */
    const val KYF42_SOFTKEY_BAR_BG: Int = 0xFF5F686D.toInt()
    /** Proportionally brighter/lifted tile surface over `#5F686D` (WCAG AA >= 4.5:1 contrast with white ink). */
    const val LIGHT_GREY_TILE_SURFACE: Int = 0xFF6E787E.toInt()
    /** Lifted frosted surface tint for Glass theme under Light Grey polarity. */
    const val LIGHT_GREY_GLASS_TINT: Int = 0xFF778288.toInt()
    /** High-contrast ink on Light Grey surfaces. */
    const val LIGHT_GREY_INK: Int = 0xFFFFFFFF.toInt()
    /** App UI Light Grey surface & elevated card colors when App UI polarity is set to Light Grey. */
    const val LIGHT_GREY_APP_SURFACE: Int = KYF42_SOFTKEY_BAR_BG
    const val LIGHT_GREY_APP_CARD: Int = LIGHT_GREY_TILE_SURFACE

    const val DEFAULT_HOME_POLARITY = LIGHT_GREY
    const val DEFAULT_APP_UI_POLARITY = LIGHT

    fun normalize(raw: Int, fallback: Int): Int =
        if (raw in FOLLOW_SYSTEM..LIGHT_GREY) raw else fallback

    /** Resolves stored polarity mode into one of concrete [LIGHT], [DARK], or [LIGHT_GREY]. */
    fun resolveConcrete(mode: Int, systemNight: Boolean): Int = when (mode) {
        LIGHT -> LIGHT
        DARK -> DARK
        LIGHT_GREY -> LIGHT_GREY
        else -> if (systemNight) DARK else LIGHT
    }

    fun homeMode(prefs: android.content.SharedPreferences): Int =
        normalize(prefs.getInt("visual.darkMode", DEFAULT_HOME_POLARITY), DEFAULT_HOME_POLARITY)

    fun appUiMode(prefs: android.content.SharedPreferences): Int =
        normalize(prefs.getInt("visual.appDarkMode", DEFAULT_APP_UI_POLARITY), DEFAULT_APP_UI_POLARITY)

    fun resolveHome(prefs: android.content.SharedPreferences, systemNight: Boolean): Int =
        resolveConcrete(homeMode(prefs), systemNight)

    fun resolveAppUi(prefs: android.content.SharedPreferences, systemNight: Boolean): Int =
        resolveConcrete(appUiMode(prefs), systemNight)

    /** Resolves unified MD2 App UI `(surface, ink, isDarkStyle)` from `visual.appDarkMode`. */
    fun appUiSurface(concretePolarity: Int): Int = when (concretePolarity) {
        DARK -> 0xFF121212.toInt()
        LIGHT_GREY -> LIGHT_GREY_APP_SURFACE
        else -> 0xFFFFFFFF.toInt()
    }

    fun appUiInk(concretePolarity: Int): Int = when (concretePolarity) {
        DARK -> 0xFFE8EAED.toInt()
        LIGHT_GREY -> LIGHT_GREY_INK
        else -> 0xFF202124.toInt()
    }
}
