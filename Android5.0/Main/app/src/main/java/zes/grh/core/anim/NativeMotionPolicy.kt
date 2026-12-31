package zes.grh.core.anim

import android.content.SharedPreferences
import zes.grh.garaho.FactoryDefaults

/**
 * Selectable app-transition engine mode (Stable):
 *   - [MASK] (`0`): Built-in launcher mask/overlay animation engine (default, 100% preserved).
 *   - [NATIVE] (`1`): 100% pure Android system-level window transition animations driven directly
 *     by Android's WindowManagerService (zero launcher overlay, zero mask, zero `anim_none` override).
 *
 * Open and Close modes are configured independently so users can freely mix combinations
 * (e.g., Native Open + Mask Close, Mask Open + Native Close, Both Native, or Both Mask).
 */
enum class AppTransitionMode(val id: Int) {
    MASK(0),
    NATIVE(1);

    companion object {
        val DEFAULT: AppTransitionMode = AppTransitionMode.fromId(FactoryDefaults.MOTION_OPEN_ENGINE_MODE)

        fun fromId(id: Int): AppTransitionMode =
            if (id == NATIVE.id) NATIVE else MASK
    }
}

/**
 * Pure policy helper deciding whether Open / Close transitions use the launcher's Mask engine
 * or system window transitions. Home observes these preferences while attached.
 */
object NativeMotionPolicy {
    /** Legacy Preview key safely accepted on import/migration (never exposed in UI). */
    const val LEGACY_ENGINE_KEY = "motion.engineMode"
    const val OPEN_PREF_KEY = "motion.openEngineMode"
    const val CLOSE_PREF_KEY = "motion.closeEngineMode"
    const val MODE_MASK = 0
    const val MODE_NATIVE = 1
    const val MODE_COUNT = 2
    const val LOW_PERF_KEY = "perf.lowSpecMode"

    // Single source of truth for the built-in animation defaults.
    const val DEFAULT_OPEN_ENGINE_MODE = FactoryDefaults.MOTION_OPEN_ENGINE_MODE
    const val DEFAULT_CLOSE_ENGINE_MODE = FactoryDefaults.MOTION_CLOSE_ENGINE_MODE

    /** Activity theme variant required so Android WindowManagerService runs native transitions cleanly. */
    enum class HomeThemeKind {
        /** Both Open & Close use Mask (or animations disabled): keep `HomeTheme` (`anim_none`). */
        MASK_BOTH,
        /** Close uses pure system native animations: use `HomeThemeNativeAnim` (zero `anim_none` override). */
        NATIVE_CLOSE,
        /** Open uses pure system native animations while Close stays Mask: use `HomeThemeNativeOpen`. */
        NATIVE_OPEN_ONLY
    }

    /** Safe fallback mapper: legacy preview values (`1` / `2`) map cleanly to NATIVE; unknowns fall back to MASK. */
    fun fromPersistedId(raw: Int): AppTransitionMode = when (raw) {
        MODE_NATIVE, 2 -> AppTransitionMode.NATIVE
        else -> AppTransitionMode.MASK
    }

    const val OPEN_STYLE = "motion.nativeOpenStyle"
    const val RETURN_STYLE = "motion.nativeReturnStyle"
    val engineKeys = setOf(LEGACY_ENGINE_KEY, OPEN_PREF_KEY, CLOSE_PREF_KEY)

    // A few old exports encoded the enum as text. Never call getInt on a String value.
    fun persisted(raw: Any?): AppTransitionMode = when (raw) {
        is Int -> fromPersistedId(raw)
        is String -> when (raw.trim().uppercase()) {
            "1", "2", "NATIVE" -> AppTransitionMode.NATIVE
            else -> AppTransitionMode.MASK
        }
        // No stored value at all (fresh install / missing backup field) = built-in Native default.
        null -> AppTransitionMode.fromId(DEFAULT_OPEN_ENGINE_MODE)
        else -> AppTransitionMode.MASK
    }

    private fun read(prefs: SharedPreferences, side: String): AppTransitionMode {
        val fallback = AppTransitionMode.fromId(
            if (side == OPEN_PREF_KEY) DEFAULT_OPEN_ENGINE_MODE else DEFAULT_CLOSE_ENGINE_MODE
        )
        val key = if (prefs.contains(side)) side else LEGACY_ENGINE_KEY
        if (!prefs.contains(key)) return fallback
        return try {
            fromPersistedId(prefs.getInt(key, fallback.id))
        } catch (_: ClassCastException) {
            persisted(prefs.all[key])
        }
    }

    fun readOpen(prefs: SharedPreferences) = read(prefs, OPEN_PREF_KEY)
    fun readClose(prefs: SharedPreferences) = read(prefs, CLOSE_PREF_KEY)

    /** Master switches: factory default ON so the built-in Native transitions are active. */
    fun isOpenEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean("motion.openEnabled", FactoryDefaults.MOTION_OPEN_ENABLED)

    fun isCloseEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean("motion.closeEnabled", FactoryDefaults.MOTION_CLOSE_ENABLED)

    fun select(prefs: SharedPreferences, open: Boolean, mode: AppTransitionMode) {
        // Selecting a mode explicitly also enables that direction. The global switch wins.
        prefs.edit().putInt(if (open) OPEN_PREF_KEY else CLOSE_PREF_KEY, mode.id)
            .putBoolean(if (open) "motion.openEnabled" else "motion.closeEnabled", true)
            .apply()
    }

    internal fun openStyle(prefs: SharedPreferences) =
        NativeOpenStyle.fromId(prefs.getInt(OPEN_STYLE, FactoryDefaults.NATIVE_OPEN_STYLE))

    internal fun returnStyle(prefs: SharedPreferences) =
        NativeReturnStyle.fromId(prefs.getInt(RETURN_STYLE, FactoryDefaults.NATIVE_RETURN_STYLE))

    fun useHomeWallpaper(prefs: SharedPreferences): Boolean {
        val kind = resolveHomeTheme(prefs)
        return kind == HomeThemeKind.NATIVE_CLOSE && returnStyle(prefs) != NativeReturnStyle.TASK
    }

    fun isNativeOpen(prefs: SharedPreferences): Boolean =
        readOpen(prefs) == AppTransitionMode.NATIVE

    fun isNativeClose(prefs: SharedPreferences): Boolean =
        readClose(prefs) == AppTransitionMode.NATIVE

    fun isLowPerf(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(LOW_PERF_KEY, false)

    fun shouldUseNativeOpen(
        prefs: SharedPreferences,
        openEnabled: Boolean,
        allOff: Boolean,
        lowPerf: Boolean = isLowPerf(prefs)
    ): Boolean = isNativeOpen(prefs) && openEnabled && !allOff && !lowPerf

    fun shouldUseNativeClose(
        prefs: SharedPreferences,
        closeEnabled: Boolean,
        allOff: Boolean,
        lowPerf: Boolean = isLowPerf(prefs)
    ): Boolean = isNativeClose(prefs) && closeEnabled && !allOff && !lowPerf

    /**
     * Resolves the window animation style for Home.
     * The same mapping updates the live window when a setting changes.
     */
    fun resolveHomeTheme(prefs: SharedPreferences): HomeThemeKind {
        val allOff = prefs.getBoolean(Fx.ALL_OFF, false)
        val lowPerf = isLowPerf(prefs)
        val openOn = isOpenEnabled(prefs)
        val closeOn = isCloseEnabled(prefs)
        return resolveHomeTheme(
            openMode = readOpen(prefs),
            closeMode = readClose(prefs),
            openEnabled = openOn,
            closeEnabled = closeOn,
            allOff = allOff,
            lowPerf = lowPerf
        )
    }

    fun resolveHomeTheme(
        openMode: AppTransitionMode,
        closeMode: AppTransitionMode,
        openEnabled: Boolean,
        closeEnabled: Boolean,
        allOff: Boolean,
        lowPerf: Boolean
    ): HomeThemeKind {
        if (allOff || lowPerf) return HomeThemeKind.MASK_BOTH
        val nativeClose = closeEnabled && closeMode == AppTransitionMode.NATIVE
        val nativeOpen = openEnabled && openMode == AppTransitionMode.NATIVE
        return when {
            nativeClose -> HomeThemeKind.NATIVE_CLOSE
            nativeOpen -> HomeThemeKind.NATIVE_OPEN_ONLY
            else -> HomeThemeKind.MASK_BOTH
        }
    }
}

/**
 * Stored IDs are stable across OS upgrades and backup imports.
 * Display order is defined by [options] (System Default first) and must never change IDs.
 */
internal enum class NativeOpenStyle(val id: Int, val title: Int) {
    ICON(0, zes.grh.R.string.native_icon_scale),
    REVEAL(1, zes.grh.R.string.native_icon_reveal),
    BOTTOM(2, zes.grh.R.string.native_bottom),
    CENTER(3, zes.grh.R.string.native_center),
    SYSTEM(4, zes.grh.R.string.native_system),
    SLIDE(5, zes.grh.R.string.native_bottom_slide);

    fun supported(sdk: Int): NativeOpenStyle =
        if (sdk < 23 && this == REVEAL) ICON else this

    companion object {
        fun fromId(id: Int) = entries.getOrNull(id) ?: ICON

        /**
         * UI option order only: System Default is always index 0, followed by the remaining
         * supported styles. Persisted values still use the stable [id] above, never this index.
         */
        fun options(sdk: Int): List<NativeOpenStyle> {
            val eligible = entries.filter { it == SYSTEM || it.supported(sdk) == it }
            return eligible.filter { it == SYSTEM } + eligible.filter { it != SYSTEM }
        }
    }
}

internal enum class NativeReturnStyle(val id: Int, val title: Int) {
    HOME(0, zes.grh.R.string.native_home_return),
    TASK(1, zes.grh.R.string.native_task_return),
    CENTER(2, zes.grh.R.string.native_center_return);

    companion object {
        fun fromId(id: Int) = entries.getOrNull(id) ?: HOME
    }
}
