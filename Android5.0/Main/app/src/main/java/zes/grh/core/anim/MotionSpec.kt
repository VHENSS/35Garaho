package zes.grh.core.anim

import android.content.SharedPreferences
import zes.grh.garaho.FactoryDefaults
import android.view.animation.Interpolator
import androidx.core.view.animation.PathInterpolatorCompat
import kotlin.math.roundToInt

/**
 * Persisted animation configuration.
 * Coordinates are persisted in thousandths so JSON imports never alter numeric types.
 * Open and close styles are completely independent (`openStyle` × `closeStyle` = 36 combinations)
 * and migrate smoothly from legacy numeric preferences, removed presets, or older backup archives.
 */
internal class MotionSpec(prefs: SharedPreferences) {
    private fun SharedPreferences.value(key: String, default: Int, max: Int) =
        getInt("motion.$key", default).coerceIn(0, max)

    var duration = prefs.value("duration", BASE_DURATION_MS, 2000).coerceAtLeast(100)
    /** Independent Close / Return-to-Home duration (ms); inherits [duration] when upgrading from older prefs. */
    var closeDuration = SettingsRepository.closeDuration(prefs, duration)
    var radius = prefs.value("radius", 22, 48)

    var openStyle: MotionStyle = run {
        MotionStyle.fromNameOrNull(prefs.getString("motion.openStyle", null))
            ?: if (prefs.contains("motion.open")) {
                MotionStyle.fromLegacyOpen(prefs.getInt("motion.open", 5))
            } else {
                MotionStyle.DEFAULT
            }
    }

    var closeStyle: MotionStyle = run {
        MotionStyle.fromNameOrNull(prefs.getString("motion.closeStyle", null))
            ?: if (prefs.contains("motion.close") || prefs.contains("motion.follow")) {
                MotionStyle.fromLegacyClose(
                    prefs.getInt("motion.close", 0),
                    prefs.getBoolean("motion.follow", true)
                )
            } else {
                MotionStyle.DEFAULT
            }
    }

    /** Per-transition override used by the drawer / non-home smart return routing. */
    var forceCloseStyle: MotionStyle? = null
    val effectiveCloseStyle: MotionStyle get() = forceCloseStyle ?: closeStyle

    /** Convenience index accessors mapped directly to [MotionStyle.id]. */
    var opening: Int
        get() = openStyle.id
        set(value) { openStyle = MotionStyle.fromId(value) }

    var closing: Int
        get() = closeStyle.id
        set(value) { closeStyle = MotionStyle.fromId(value) }

    var followMode = prefs.value("followMode", FOLLOW_SMART, FOLLOW_FORCE)
    var unlocked = prefs.getBoolean("motion.unlock", FactoryDefaults.MOTION_UNLOCK_ENABLED)

    // Independent master switches (portable backup keys; keep stable).
    var openEnabled = NativeMotionPolicy.isOpenEnabled(prefs)
    var closeEnabled = NativeMotionPolicy.isCloseEnabled(prefs)
    /** Independent Open / Close engine modes: NATIVE (factory default) vs MASK (legacy mask engine). */
    var openEngineMode: AppTransitionMode = NativeMotionPolicy.readOpen(prefs)
    var closeEngineMode: AppTransitionMode = NativeMotionPolicy.readClose(prefs)
    /** Non-Home-tile app open/close styles (see [NonHomeAppAnim]; 0=SLIDE_UP … 4=NONE). */
    var nonHomeOpen: Int = prefs.getInt("motion.nonHomeOpen", NonHomeAppAnimConfig.DEFAULT_OPEN)
        .takeIf { it in 0..4 } ?: NonHomeAppAnimConfig.DEFAULT_OPEN
    var nonHomeClose: Int = prefs.getInt("motion.nonHomeClose", NonHomeAppAnimConfig.DEFAULT_CLOSE)
        .takeIf { it in 0..4 } ?: NonHomeAppAnimConfig.DEFAULT_CLOSE

    // Independent Transition Surface Mask (Layer A) settings — strictly decoupled from Tile/Icon Motion (Layer B).
    // Fresh-install defaults: ON for both open & close so FLIPPING_TILE visibly shows mask + icon out of the box.
    var openMaskEnabled = SettingsRepository.maskEnabled(prefs, true)
    var closeMaskEnabled = SettingsRepository.maskEnabled(prefs, false)
    var showIconOnOpenMask = SettingsRepository.showIconOnOpenMask(prefs)
    var showIconOnCloseMask = SettingsRepository.showIconOnCloseMask(prefs)
    var maskDurationMs: Int = prefs.value("maskDurationMs", DEFAULT_MASK_DURATION_MS, MAX_MASK_DURATION_MS)
    /** Rendered size of the icon on the transition mask, in dp (32..128, default 64). */
    var maskIconSizeDp: Int = SettingsRepository.maskIconSize(prefs, drawer = false)
    var drawerMaskIconSizeDp: Int = SettingsRepository.maskIconSize(prefs, drawer = true)
    fun maskIconSizeFor(drawer: Boolean): Int = if (drawer) drawerMaskIconSizeDp else maskIconSizeDp
    /** Explicit ARGB Transition Mask color, or [FOLLOW_THEME_COLOR] (0) to follow the active launcher theme. */
    var transitionMaskColor: Int = prefs.getInt("motion.maskColor", FOLLOW_THEME_COLOR)

    /** When true, window corner radius stays constant at [radius] all the way to full screen (no collapse to 0). */
    var keepConstantCornerRadius: Boolean = prefs.getBoolean("motion.keepConstantCornerRadius", false)

    /**
     * When true, applies a smooth home-screen dark background dim scrim synchronized with App Drawer
     * open/close transitions. Preference key kept stable (`motion.drawerLayeredAnimEnabled`) for backup compatibility.
     */
    var drawerDimEnabled: Boolean = prefs.getBoolean("motion.drawerLayeredAnimEnabled", false)
    var drawerLayeredAnimEnabled: Boolean
        get() = drawerDimEnabled
        set(value) { drawerDimEnabled = value }

    val anyMaskEnabled: Boolean get() = openMaskEnabled || closeMaskEnabled

    // Backward-compatible aliases kept synced with openMaskEnabled / closeMaskEnabled.
    var maskEnabled: Boolean
        get() = openMaskEnabled || closeMaskEnabled
        set(value) {
            openMaskEnabled = value
            closeMaskEnabled = value
        }
    var overlay: Boolean
        get() = openMaskEnabled
        set(value) { openMaskEnabled = value }
    var closeOverlay: Boolean
        get() = closeMaskEnabled
        set(value) { closeMaskEnabled = value }

    // Independent per-tile icon fade switches (applicable on icon-following styles).
    var openTileFade = prefs.getBoolean("motion.openTileFade", true)
    var closeTileFade = prefs.getBoolean("motion.closeTileFade", true)

    // When true, the user's cubic Bézier curve from the visual editor overrides each style's
    // built-in default easing curve. When false, each style plays with its signature curve.
    var customCurve = prefs.getBoolean("motion.customCurve", false)

    // Drag/resize and layout edit transitions read this switch on the desktop grid.
    var editEnabled = prefs.getBoolean("motion.editEnabled", true)
    var entrance = prefs.value("entrance", 0, 2)

    // Storage id 5 was historically used for a custom freeform curve. Map any imported custom curve
    // onto the nearest keypad-friendly preset so no Bezier curve editor is needed.
    var preset = run {
        val rawId = prefs.value("preset", 2, presets.size)
        val mapped = when (rawId) {
            5 -> closestPreset(
                prefs.value("p0", presets[2][0], 1000),
                prefs.value("p1", presets[2][1], 1300),
                prefs.value("p2", presets[2][2], 1000),
                prefs.value("p3", presets[2][3], 1300)
            )
            in 6..presets.size -> rawId - 1
            else -> rawId
        }
        mapped.coerceIn(0, presets.lastIndex)
    }
    val points = FloatArray(4) { i ->
        val def = presets[preset]
        def[i] / 1000f
    }

    /** True whenever the chosen return style performs icon-following to the source tile. */
    val closeFollowsIcon: Boolean get() = closeStyle.followsIcon

    /** Effective open duration (ms), preserving each style's native tempo scaled by user open duration. */
    fun openDurationMs(style: MotionStyle = openStyle): Long {
        val scale = duration.toFloat() / BASE_DURATION_MS.toFloat()
        return (style.defaultOpenMs * scale).roundToInt().coerceIn(80, 3600).toLong()
    }

    /** Effective close duration (ms), preserving each style's native tempo scaled by user close duration. */
    fun closeDurationMs(style: MotionStyle = effectiveCloseStyle): Long {
        val scale = closeDuration.toFloat() / BASE_DURATION_MS.toFloat()
        return (style.defaultCloseMs * scale).roundToInt().coerceIn(80, 3600).toLong()
    }

    /** User-edited cubic Bézier curve (also used by unlock entrance and whenever [customCurve] is ON). */
    fun interpolator(): Interpolator {
        val y1 = points[1].coerceIn(0f, 1.3f)
        val y2 = points[3].coerceIn(0f, 1.3f)
        val x1 = points[0].coerceIn(if (y1 == 0f) 0f else 0.005f, 0.995f)
        val x2 = points[2].coerceIn(0.005f, if (y2 == 1f) 1f else 0.995f)
        return runCatching { PathInterpolatorCompat.create(x1, y1, x2, y2) }
            .getOrElse { PathInterpolatorCompat.create(0.22f, 0.74f, 0.18f, 1.0f) }
    }

    /** Bounded cubic Bézier for closing transitions (preserves user rhythm without reverse bounce). */
    fun closingInterpolator(): Interpolator {
        val y1 = points[1].coerceIn(0f, 1f)
        val y2 = points[3].coerceIn(0f, 1f)
        val x1 = points[0].coerceIn(if (y1 == 0f) 0f else 0.005f, 0.995f)
        val x2 = points[2].coerceIn(0.005f, if (y2 == 1f) 1f else 0.995f)
        return runCatching { PathInterpolatorCompat.create(x1, y1, x2, y2) }
            .getOrElse { PathInterpolatorCompat.create(0.22f, 0.74f, 0.18f, 1.0f) }
    }

    /** Active open easing curve for [style]: user curve if [customCurve] is ON, else style default. */
    fun openCurveFor(style: MotionStyle = openStyle): Interpolator =
        if (customCurve) interpolator() else style.defaultOpenInterpolator()

    /** Active close easing curve for [style]: bounded user curve if [customCurve] is ON, else style default. */
    fun closeCurveFor(style: MotionStyle = effectiveCloseStyle): Interpolator =
        if (customCurve) closingInterpolator() else style.defaultCloseInterpolator()

    fun usePreset(index: Int) {
        preset = index.coerceIn(0, presets.lastIndex)
        val definition = presets[preset]
        for (i in points.indices) points[i] = definition[i] / 1000f
    }

    fun save(prefs: SharedPreferences) {
        val edit = prefs.edit()
            .putInt("motion.duration", duration.coerceIn(100, 2000))
            .putInt("motion.closeDuration", closeDuration.coerceIn(100, 2000))
            .putInt("motion.radius", radius)
            .putString("motion.openStyle", openStyle.name)
            .putString("motion.closeStyle", closeStyle.name)
            .putInt("motion.open", openStyle.id)
            .putInt("motion.close", closeStyle.id)
            .putBoolean("motion.follow", closeStyle.followsIcon)
            .putInt("motion.followMode", followMode)
            .putBoolean("motion.unlock", unlocked)
            .putBoolean("motion.openEnabled", openEnabled)
            .putBoolean("motion.closeEnabled", closeEnabled)
            .putInt(NativeMotionPolicy.OPEN_PREF_KEY, openEngineMode.id)
            .putInt(NativeMotionPolicy.CLOSE_PREF_KEY, closeEngineMode.id)
            .putInt("motion.nonHomeOpen", nonHomeOpen.coerceIn(0, 4))
            .putInt("motion.nonHomeClose", nonHomeClose.coerceIn(0, 4))
            .putInt("motion.maskDurationMs", maskDurationMs.coerceIn(0, MAX_MASK_DURATION_MS))
            .putInt("motion.maskColor", transitionMaskColor)
            .putBoolean("motion.keepConstantCornerRadius", keepConstantCornerRadius)
            .putBoolean("motion.drawerLayeredAnimEnabled", drawerDimEnabled)
            .putBoolean("motion.openTileFade", openTileFade)
            .putBoolean("motion.closeTileFade", closeTileFade)
            .putBoolean("motion.customCurve", customCurve)
            .putBoolean("motion.editEnabled", editEnabled)
            .putInt("motion.entrance", entrance)
            .putInt("motion.preset", when (preset) {
                presets.size -> 5
                in 5 until presets.size -> preset + 1
                else -> preset
            })
        for (i in points.indices) edit.putInt("motion.p$i", (points[i] * 1000).roundToInt())
        SettingsRepository.writeMaskOptions(edit, this)
        edit.apply()
    }

    companion object {
        const val BASE_DURATION_MS = 350
        const val DEFAULT_MASK_DURATION_MS = 220
        const val MAX_MASK_DURATION_MS = 1000
        /** Sentinel value (0) meaning Transition Mask color follows the active launcher theme surface. */
        const val FOLLOW_THEME_COLOR = 0
        /** 0 = Smart current-page follow (fall back to center shrink off-page); 1 = Force turn to tile's desktop page. */
        const val FOLLOW_SMART = 0
        const val FOLLOW_FORCE = 1

        val presets = arrayOf(
            intArrayOf(0, 0, 1000, 1000),
            intArrayOf(200, 850, 250, 1000),
            intArrayOf(220, 740, 180, 1000),
            intArrayOf(200, 1120, 320, 1000),
            intArrayOf(400, 0, 1000, 1000),
            intArrayOf(240, 1160, 260, 1000),
            intArrayOf(120, 820, 160, 1000),
            intArrayOf(300, 620, 220, 1000),
            intArrayOf(580, 60, 140, 1000)
        )

        /** Maps any imported custom cubic Bezier points (thousandths) to the closest named preset. */
        fun closestPreset(p0: Int, p1: Int, p2: Int, p3: Int): Int {
            var best = 2
            var bestDist = Long.MAX_VALUE
            for (i in presets.indices) {
                val c = presets[i]
                val d0 = (p0 - c[0]).toLong()
                val d1 = (p1 - c[1]).toLong()
                val d2 = (p2 - c[2]).toLong()
                val d3 = (p3 - c[3]).toLong()
                val dist = d0 * d0 + d1 * d1 + d2 * d2 + d3 * d3
                if (dist < bestDist) {
                    bestDist = dist
                    best = i
                }
            }
            return best
        }
    }
}

/** Resolves which preview animation should run when one or more animation switches are off. */
internal object MotionPreview {
    const val OPEN = 0
    const val CLOSE = 1
    const val UNLOCK = 2
    const val NONE = -1

    fun resolve(preferred: Int, open: Boolean, close: Boolean, unlock: Boolean): Int {
        fun available(mode: Int) = when (mode) {
            OPEN -> open
            CLOSE -> close
            UNLOCK -> unlock
            else -> false
        }
        if (available(preferred)) return preferred
        return when {
            open -> OPEN
            close -> CLOSE
            unlock -> UNLOCK
            else -> NONE
        }
    }
}
