package zes.grh.core.anim

import android.content.SharedPreferences
import zes.grh.garaho.DrawerAnimStyle
import zes.grh.garaho.DrawerPrefs

/**
 * Pure-JVM editing model for the physical-keypad MotionDialog.
 *
 * Every [MotionRowId] is a 1:1 replacement for one control from the original motion editor:
 * toggles, the curve preset, the two duration sliders, radius, both mask icon switches,
 * mask icon size, mask duration, mask color, the open/close style pickers, follow mode,
 * both tile-fade switches, the non-Home app open/close styles, drawer dimming, the
 * drawer open/close styles, the mask exit transition style/duration/read-only route,
 * unlock entrance style, the reset action and the four master switches (`openEnabled`,
 * `closeEnabled`, `unlock`, `editEnabled`) plus `allOff`. Selection wrap-around,
 * left/right stepping, long-press acceleration, exact numeric entry, visibility/enabled
 * linkage and the opened-state snapshot all live here so they can be verified by plain
 * JUnit tests without Android UI classes.
 */

internal const val MOTION_ALL_OFF_KEY = "motion.allOff"

internal const val MOTION_STYLE_COUNT = 6
internal const val MOTION_PRESET_COUNT = 9
internal const val MOTION_FOLLOW_MODE_COUNT = 2
internal const val MOTION_ENTRANCE_COUNT = 3
internal const val MOTION_NONHOME_OPTION_COUNT = 5
internal const val MOTION_DRAWER_STYLE_COUNT = 4
internal const val MOTION_MASK_EXIT_STYLE_COUNT = 6
internal const val MOTION_ENGINE_MODE_COUNT = NativeMotionPolicy.MODE_COUNT

internal val MOTION_DURATION_RANGE = 100..2000
internal val MOTION_RADIUS_RANGE = 0..48
internal val MOTION_MASK_ICON_RANGE = 32..128
internal val MOTION_MASK_DURATION_RANGE = 0..1000
internal val MOTION_MASK_EXIT_DURATION_RANGE = MaskExitPolicy.MIN_DURATION..MaskExitPolicy.MAX_DURATION

internal enum class MotionRowId {
    ALL_OFF,
    OPEN_ENABLED,
    CLOSE_ENABLED,
    OPEN_ENGINE_MODE,
    CLOSE_ENGINE_MODE,
    UNLOCK_ENABLED,
    EDIT_ENABLED,
    CUSTOM_CURVE,
    CURVE_PRESET,
    OPEN_DURATION,
    CLOSE_DURATION,
    RADIUS,
    KEEP_CONSTANT_RADIUS,
    MASK_ICON_SIZE,
    DRAWER_MASK_ICON_SIZE,
    SHOW_ICON_OPEN,
    SHOW_ICON_CLOSE,
    MASK_DURATION,
    MASK_COLOR,
    MASK_EXIT_STYLE,
    MASK_EXIT_DURATION,
    MASK_EXIT_STATUS,
    OPEN_STYLE,
    OPEN_TILE_FADE,
    CLOSE_STYLE,
    FOLLOW_MODE,
    CLOSE_TILE_FADE,
    NONHOME_OPEN,
    NONHOME_CLOSE,
    DRAWER_DIM,
    DRAWER_OPEN_STYLE,
    DRAWER_CLOSE_STYLE,
    ENTRANCE_STYLE,
    RESET
}

internal enum class MotionRowKind { TOGGLE, CHOICE, NUMBER, COLOR, ACTION, STATUS }

internal enum class MotionActivation { NONE, CHANGED, EDIT_NUMBER, PICK_COLOR, CONFIRM_RESET }

/** One row of the current single-column list, already resolved through the linkage rules. */
internal data class MotionRow(val id: MotionRowId, val enabled: Boolean) {
    val kind: MotionRowKind get() = motionRowKind(id)
}

/** All persisted values the editor exposes: the 24 pre-change items plus 2 non-Home app styles. */
internal data class MotionValues(
    val allOff: Boolean = false,
    val openEnabled: Boolean = true,
    val closeEnabled: Boolean = true,
    val openEngineMode: Int = NativeMotionPolicy.MODE_MASK,
    val closeEngineMode: Int = NativeMotionPolicy.MODE_MASK,
    val unlocked: Boolean = true,
    val editEnabled: Boolean = true,
    val customCurve: Boolean = false,
    val preset: Int = 2,
    val duration: Int = 350,
    val closeDuration: Int = 350,
    val radius: Int = 22,
    val keepConstantCornerRadius: Boolean = false,
    val maskIconSizeDp: Int = SettingsRepository.DEFAULT_MASK_ICON_DP,
    val drawerMaskIconSizeDp: Int = maskIconSizeDp,
    val showIconOnOpenMask: Boolean = true,
    val showIconOnCloseMask: Boolean = true,
    val maskDurationMs: Int = 220,
    val maskColor: Int = 0,
    val maskExitStyle: Int = 0,
    val maskExitDurationMs: Int = 220,
    val openStyle: Int = 5,
    val openTileFade: Boolean = true,
    val closeStyle: Int = 5,
    val followMode: Int = 0,
    val closeTileFade: Boolean = true,
    val drawerDimEnabled: Boolean = false,
    val entrance: Int = 0,
    val nonHomeOpen: Int = 0,
    val nonHomeClose: Int = 1,
    val drawerOpenStyle: Int = 0,
    val drawerCloseStyle: Int = 1
) {
    /** Writes this snapshot into [spec] without touching SharedPreferences. */
    fun writeTo(spec: MotionSpec) {
        spec.openEnabled = openEnabled
        spec.closeEnabled = closeEnabled
        spec.openEngineMode = AppTransitionMode.fromId(openEngineMode)
        spec.closeEngineMode = AppTransitionMode.fromId(closeEngineMode)
        spec.unlocked = unlocked
        spec.editEnabled = editEnabled
        spec.customCurve = customCurve
        spec.duration = duration.coerceIn(MOTION_DURATION_RANGE)
        spec.closeDuration = closeDuration.coerceIn(MOTION_DURATION_RANGE)
        spec.radius = radius.coerceIn(MOTION_RADIUS_RANGE)
        spec.keepConstantCornerRadius = keepConstantCornerRadius
        spec.maskIconSizeDp = maskIconSizeDp.coerceIn(MOTION_MASK_ICON_RANGE)
        spec.drawerMaskIconSizeDp = drawerMaskIconSizeDp.coerceIn(MOTION_MASK_ICON_RANGE)
        spec.showIconOnOpenMask = showIconOnOpenMask
        spec.showIconOnCloseMask = showIconOnCloseMask
        spec.maskDurationMs = maskDurationMs.coerceIn(MOTION_MASK_DURATION_RANGE)
        spec.transitionMaskColor = maskColor
        spec.openStyle = MotionStyle.fromId(openStyle)
        spec.openTileFade = openTileFade
        spec.closeStyle = MotionStyle.fromId(closeStyle)
        spec.followMode = followMode.coerceIn(0, MOTION_FOLLOW_MODE_COUNT - 1)
        spec.closeTileFade = closeTileFade
        spec.nonHomeOpen = nonHomeOpen.coerceIn(0, MOTION_NONHOME_OPTION_COUNT - 1)
        spec.nonHomeClose = nonHomeClose.coerceIn(0, MOTION_NONHOME_OPTION_COUNT - 1)
        spec.drawerDimEnabled = drawerDimEnabled
        spec.entrance = entrance.coerceIn(0, MOTION_ENTRANCE_COUNT - 1)
        // Curve points always come from the selected preset (the freeform curve editor is gone).
        spec.usePreset(preset.coerceIn(0, MOTION_PRESET_COUNT - 1))
    }

    companion object {
        /**
         * Builds a snapshot from MotionSpec. Pass [prefs] to also load the drawer styles and
         * mask-exit keys (these are not MotionSpec fields); without it their defaults are used.
         */
        fun fromSpec(spec: MotionSpec, allOff: Boolean, prefs: SharedPreferences? = null): MotionValues {
            val base = MotionValues(
                allOff = allOff,
                openEnabled = spec.openEnabled,
                closeEnabled = spec.closeEnabled,
                openEngineMode = spec.openEngineMode.id,
                closeEngineMode = spec.closeEngineMode.id,
                unlocked = spec.unlocked,
                editEnabled = spec.editEnabled,
                customCurve = spec.customCurve,
                preset = spec.preset,
                duration = spec.duration,
                closeDuration = spec.closeDuration,
                radius = spec.radius,
                keepConstantCornerRadius = spec.keepConstantCornerRadius,
                maskIconSizeDp = spec.maskIconSizeDp,
                drawerMaskIconSizeDp = spec.drawerMaskIconSizeDp,
                showIconOnOpenMask = spec.showIconOnOpenMask,
                showIconOnCloseMask = spec.showIconOnCloseMask,
                maskDurationMs = spec.maskDurationMs,
                maskColor = spec.transitionMaskColor,
                openStyle = spec.opening,
                openTileFade = spec.openTileFade,
                closeStyle = spec.closing,
                followMode = spec.followMode,
                closeTileFade = spec.closeTileFade,
                nonHomeOpen = spec.nonHomeOpen,
                nonHomeClose = spec.nonHomeClose,
                drawerDimEnabled = spec.drawerDimEnabled,
                entrance = spec.entrance
            )
            if (prefs == null) return base
            return base.copy(
                maskExitStyle = MaskExitPolicy.style(prefs).id,
                maskExitDurationMs = MaskExitPolicy.duration(prefs),
                drawerOpenStyle = DrawerPrefs.openStyle(prefs).id,
                drawerCloseStyle = DrawerPrefs.closeStyle(prefs).id
            )
        }
    }
}

internal fun motionRowKind(id: MotionRowId): MotionRowKind = when (id) {
    MotionRowId.ALL_OFF,
    MotionRowId.OPEN_ENABLED,
    MotionRowId.CLOSE_ENABLED,
    MotionRowId.UNLOCK_ENABLED,
    MotionRowId.EDIT_ENABLED,
    MotionRowId.CUSTOM_CURVE,
    MotionRowId.KEEP_CONSTANT_RADIUS,
    MotionRowId.SHOW_ICON_OPEN,
    MotionRowId.SHOW_ICON_CLOSE,
    MotionRowId.OPEN_TILE_FADE,
    MotionRowId.CLOSE_TILE_FADE,
    MotionRowId.DRAWER_DIM -> MotionRowKind.TOGGLE

    MotionRowId.OPEN_ENGINE_MODE,
    MotionRowId.CLOSE_ENGINE_MODE,
    MotionRowId.CURVE_PRESET,
    MotionRowId.OPEN_STYLE,
    MotionRowId.CLOSE_STYLE,
    MotionRowId.FOLLOW_MODE,
    MotionRowId.ENTRANCE_STYLE,
    MotionRowId.NONHOME_OPEN,
    MotionRowId.NONHOME_CLOSE,
    MotionRowId.DRAWER_OPEN_STYLE,
    MotionRowId.DRAWER_CLOSE_STYLE,
    MotionRowId.MASK_EXIT_STYLE -> MotionRowKind.CHOICE

    MotionRowId.OPEN_DURATION,
    MotionRowId.CLOSE_DURATION,
    MotionRowId.RADIUS,
    MotionRowId.MASK_ICON_SIZE,
    MotionRowId.DRAWER_MASK_ICON_SIZE,
    MotionRowId.MASK_DURATION,
    MotionRowId.MASK_EXIT_DURATION -> MotionRowKind.NUMBER

    MotionRowId.MASK_COLOR -> MotionRowKind.COLOR
    MotionRowId.RESET -> MotionRowKind.ACTION
    MotionRowId.MASK_EXIT_STATUS -> MotionRowKind.STATUS
}

internal fun motionNumberRange(id: MotionRowId): IntRange? = when (id) {
    MotionRowId.OPEN_DURATION, MotionRowId.CLOSE_DURATION -> MOTION_DURATION_RANGE
    MotionRowId.RADIUS -> MOTION_RADIUS_RANGE
    MotionRowId.MASK_ICON_SIZE, MotionRowId.DRAWER_MASK_ICON_SIZE -> MOTION_MASK_ICON_RANGE
    MotionRowId.MASK_DURATION -> MOTION_MASK_DURATION_RANGE
    MotionRowId.MASK_EXIT_DURATION -> MOTION_MASK_EXIT_DURATION_RANGE
    else -> null
}

/** Base step for a tap; held D-pad steps accelerate with the controller's repeat count. */
internal fun motionNumberStep(id: MotionRowId, repeatCount: Int = 0): Int = when (id) {
    MotionRowId.OPEN_DURATION, MotionRowId.CLOSE_DURATION, MotionRowId.MASK_DURATION -> when {
        repeatCount >= 18 -> 100
        repeatCount >= 8 -> 50
        else -> 10
    }
    MotionRowId.RADIUS -> if (repeatCount >= 12) 4 else 1
    MotionRowId.MASK_ICON_SIZE, MotionRowId.DRAWER_MASK_ICON_SIZE -> when {
        repeatCount >= 12 -> 8
        repeatCount >= 5 -> 4
        else -> 2
    }
    // The mask-exit duration keeps the documented fixed 20 ms step (MaskExitPolicy.STEP_DURATION).
    MotionRowId.MASK_EXIT_DURATION -> MaskExitPolicy.STEP_DURATION
    else -> 1
}

internal fun motionNumberValue(values: MotionValues, id: MotionRowId): Int = when (id) {
    MotionRowId.OPEN_DURATION -> values.duration
    MotionRowId.CLOSE_DURATION -> values.closeDuration
    MotionRowId.RADIUS -> values.radius
    MotionRowId.MASK_ICON_SIZE -> values.maskIconSizeDp
    MotionRowId.DRAWER_MASK_ICON_SIZE -> values.drawerMaskIconSizeDp
    MotionRowId.MASK_DURATION -> values.maskDurationMs
    MotionRowId.MASK_EXIT_DURATION -> values.maskExitDurationMs
    else -> 0
}

/** Option order used by the two drawer style rows (open and close orders differ). */
internal fun motionDrawerOptions(id: MotionRowId): List<DrawerAnimStyle>? = when (id) {
    MotionRowId.DRAWER_OPEN_STYLE -> DrawerAnimStyle.openOptions
    MotionRowId.DRAWER_CLOSE_STYLE -> DrawerAnimStyle.closeOptions
    else -> null
}

/** Option order used by the mask-exit transition style row (0..5). */
internal fun motionMaskExitOptions(): List<MaskExitStyle> = MaskExitStyle.options

/** Option order used by the two non-Home app style rows (open and close orders differ). */
internal fun motionNonHomeOptions(id: MotionRowId): List<NonHomeAppAnim>? = when (id) {
    MotionRowId.NONHOME_OPEN -> NonHomeAppAnim.openOptions
    MotionRowId.NONHOME_CLOSE -> NonHomeAppAnim.closeOptions
    else -> null
}

/**
 * Visibility and enabled state mirror the original dialog's `sync()` linkage:
 * allOff disables the non-master form rows; open/close sections follow their master
 * switches; mask rows only appear while at least one transition is enabled; the tile-fade
 * switches, follow mode and mask icon size only appear/enable when their prerequisites are met.
 * Disabled rows stay visible (greyed) so every visible row is still reachable with the D-pad.
 */
internal fun motionRows(values: MotionValues): List<MotionRow> {
    val on = !values.allOff
    val openSection = on && values.openEnabled
    val closeSection = on && values.closeEnabled
    val openMask = openSection && values.openEngineMode == NativeMotionPolicy.MODE_MASK
    val closeMask = closeSection && values.closeEngineMode == NativeMotionPolicy.MODE_MASK
    val maskTransition = openMask || closeMask
    val openFollows = openMask && MotionStyle.fromId(values.openStyle).followsIcon
    val closeFollows = closeMask && MotionStyle.fromId(values.closeStyle).followsIcon
    val maskIcons = (openMask && values.showIconOnOpenMask) || (closeMask && values.showIconOnCloseMask)
    val out = ArrayList<MotionRow>(MotionRowId.values().size)
    fun add(id: MotionRowId, visible: Boolean = true, enabled: Boolean = on) {
        if (visible) out.add(MotionRow(id, enabled))
    }

    add(MotionRowId.ALL_OFF, enabled = true)
    add(MotionRowId.OPEN_ENABLED, enabled = true)
    add(MotionRowId.CLOSE_ENABLED, enabled = true)
    add(MotionRowId.OPEN_ENGINE_MODE, enabled = on)
    add(MotionRowId.CLOSE_ENGINE_MODE, enabled = on)
    add(MotionRowId.UNLOCK_ENABLED, enabled = true)
    add(MotionRowId.EDIT_ENABLED, enabled = true)
    add(MotionRowId.CUSTOM_CURVE)
    add(MotionRowId.CURVE_PRESET)
    add(MotionRowId.OPEN_DURATION)
    add(MotionRowId.CLOSE_DURATION)
    add(MotionRowId.RADIUS)
    add(MotionRowId.KEEP_CONSTANT_RADIUS)
    add(MotionRowId.MASK_ICON_SIZE, visible = maskTransition, enabled = maskTransition && maskIcons)
    add(MotionRowId.DRAWER_MASK_ICON_SIZE, visible = maskTransition, enabled = maskTransition && maskIcons)
    add(MotionRowId.SHOW_ICON_OPEN, visible = maskTransition, enabled = openMask)
    add(MotionRowId.SHOW_ICON_CLOSE, visible = maskTransition, enabled = closeMask)
    add(MotionRowId.MASK_DURATION, visible = maskTransition, enabled = maskTransition)
    add(MotionRowId.MASK_COLOR, visible = maskTransition, enabled = maskTransition)
    add(MotionRowId.MASK_EXIT_STYLE, visible = maskTransition, enabled = maskTransition)
    add(MotionRowId.MASK_EXIT_DURATION, visible = maskTransition, enabled = maskTransition)
    add(MotionRowId.MASK_EXIT_STATUS, visible = maskTransition, enabled = maskTransition)
    add(MotionRowId.OPEN_STYLE, visible = openMask, enabled = openMask)
    add(MotionRowId.OPEN_TILE_FADE, visible = openFollows, enabled = openFollows)
    add(MotionRowId.CLOSE_STYLE, visible = closeMask, enabled = closeMask)
    add(MotionRowId.FOLLOW_MODE, visible = closeFollows, enabled = closeFollows)
    add(MotionRowId.CLOSE_TILE_FADE, visible = closeFollows, enabled = closeFollows)
    // Non-Home app animations follow their respective open/close Mask mode switches.
    add(MotionRowId.NONHOME_OPEN, visible = openMask, enabled = openMask)
    add(MotionRowId.NONHOME_CLOSE, visible = closeMask, enabled = closeMask)
    add(MotionRowId.DRAWER_DIM)
    add(MotionRowId.DRAWER_OPEN_STYLE)
    add(MotionRowId.DRAWER_CLOSE_STYLE)
    add(MotionRowId.ENTRANCE_STYLE, enabled = on && values.unlocked)
    add(MotionRowId.RESET)
    return out
}

/**
 * Single-column selection and edit state. Navigation visits every visible row in order and
 * wraps at both ends; disabled rows are still selectable (their edits are rejected) so the
 * D-pad can never get stuck or skip a visible row.
 */
internal class MotionListModel(val opened: MotionValues) {
    var values: MotionValues = opened
        private set

    var selectedIndex: Int = 0
        private set

    var selectedId: MotionRowId = MotionRowId.ALL_OFF
        private set

    val rows: List<MotionRow> get() = motionRows(values)
    val currentRow: MotionRow? get() = rows.getOrNull(selectedIndex)

    init {
        reconcileSelection(MotionRowId.ALL_OFF)
    }

    private fun reconcileSelection(preferred: MotionRowId) {
        val list = rows
        if (list.isEmpty()) {
            selectedIndex = 0
            return
        }
        val byId = list.indexOfFirst { it.id == preferred }
        selectedIndex = if (byId >= 0) byId else selectedIndex.coerceIn(0, list.lastIndex)
        selectedId = list[selectedIndex].id
    }

    /** Selects a visible row by identity. Returns false when the row is not visible. */
    fun select(id: MotionRowId): Boolean {
        val index = rows.indexOfFirst { it.id == id }
        if (index < 0) return false
        selectedIndex = index
        selectedId = id
        return true
    }

    /** Moves the cursor by [delta], wrapping from last to first and first to last. */
    fun move(delta: Int): Boolean {
        val count = rows.size
        if (count == 0 || delta == 0) return false
        selectedIndex = ((selectedIndex + delta) % count + count) % count
        selectedId = rows[selectedIndex].id
        return true
    }

    /**
     * Left/right step or wrap on the selected row. Toggles flip, choices wrap, numbers
     * step (and clamp); disabled rows and non-adjustable actions return false.
     */
    fun adjust(direction: Int, repeatCount: Int = 0): Boolean {
        if (direction == 0) return false
        val row = currentRow ?: return false
        if (!row.enabled) return false
        return change(row.id, if (direction > 0) 1 else -1, repeatCount)
    }

    /** OK on the selected row: toggles/cycles it, or asks the UI to open a sub-editor. */
    fun activate(): MotionActivation {
        val row = currentRow ?: return MotionActivation.NONE
        if (!row.enabled) return MotionActivation.NONE
        return when (row.kind) {
            MotionRowKind.TOGGLE, MotionRowKind.CHOICE ->
                if (change(row.id, 1, 0)) MotionActivation.CHANGED else MotionActivation.NONE
            MotionRowKind.NUMBER -> MotionActivation.EDIT_NUMBER
            MotionRowKind.COLOR -> MotionActivation.PICK_COLOR
            MotionRowKind.ACTION -> MotionActivation.CONFIRM_RESET
            MotionRowKind.STATUS -> MotionActivation.NONE
        }
    }

    /** Applies an exact numeric value to [id]; out-of-range or non-number rows are rejected. */
    fun setNumber(id: MotionRowId, value: Int): Boolean {
        val range = motionNumberRange(id) ?: return false
        if (value !in range) return false
        val next = when (id) {
            MotionRowId.OPEN_DURATION -> values.copy(duration = value)
            MotionRowId.CLOSE_DURATION -> values.copy(closeDuration = value)
            MotionRowId.RADIUS -> values.copy(radius = value)
            MotionRowId.MASK_ICON_SIZE -> values.copy(maskIconSizeDp = value)
            MotionRowId.DRAWER_MASK_ICON_SIZE -> values.copy(drawerMaskIconSizeDp = value)
            MotionRowId.MASK_DURATION -> values.copy(maskDurationMs = value)
            MotionRowId.MASK_EXIT_DURATION -> values.copy(maskExitDurationMs = value)
            else -> return false
        }
        if (next == values) return false
        values = next
        reconcileSelection(selectedId)
        return true
    }

    /** Applies a picked ARGB color (0 means follow theme) to the mask color row. */
    fun setMaskColor(color: Int): Boolean {
        if (color == values.maskColor) return false
        values = values.copy(maskColor = color)
        reconcileSelection(selectedId)
        return true
    }

    /** Discards every edit and returns the opened snapshot. */
    fun rollback(): MotionValues {
        values = opened
        reconcileSelection(selectedId)
        return values
    }

    private fun change(id: MotionRowId, direction: Int, repeatCount: Int): Boolean {
        val next: MotionValues = when (id) {
            MotionRowId.ALL_OFF -> values.copy(allOff = !values.allOff)
            MotionRowId.OPEN_ENABLED -> values.copy(openEnabled = !values.openEnabled)
            MotionRowId.CLOSE_ENABLED -> values.copy(closeEnabled = !values.closeEnabled)
            MotionRowId.OPEN_ENGINE_MODE -> values.copy(
                openEnabled = true, openEngineMode = wrap(values.openEngineMode + direction, MOTION_ENGINE_MODE_COUNT)
            )
            MotionRowId.CLOSE_ENGINE_MODE -> values.copy(
                closeEnabled = true, closeEngineMode = wrap(values.closeEngineMode + direction, MOTION_ENGINE_MODE_COUNT)
            )
            MotionRowId.UNLOCK_ENABLED -> values.copy(unlocked = !values.unlocked)
            MotionRowId.EDIT_ENABLED -> values.copy(editEnabled = !values.editEnabled)
            MotionRowId.CUSTOM_CURVE -> values.copy(customCurve = !values.customCurve)
            MotionRowId.KEEP_CONSTANT_RADIUS ->
                values.copy(keepConstantCornerRadius = !values.keepConstantCornerRadius)
            MotionRowId.SHOW_ICON_OPEN -> values.copy(showIconOnOpenMask = !values.showIconOnOpenMask)
            MotionRowId.SHOW_ICON_CLOSE -> values.copy(showIconOnCloseMask = !values.showIconOnCloseMask)
            MotionRowId.OPEN_TILE_FADE -> values.copy(openTileFade = !values.openTileFade)
            MotionRowId.CLOSE_TILE_FADE -> values.copy(closeTileFade = !values.closeTileFade)
            MotionRowId.DRAWER_DIM -> values.copy(drawerDimEnabled = !values.drawerDimEnabled)
            MotionRowId.CURVE_PRESET -> values.copy(
                preset = wrap(values.preset + direction, MOTION_PRESET_COUNT),
                // Choosing a preset restores the original dialog's behaviour: it activates the curve override.
                customCurve = true
            )
            MotionRowId.OPEN_STYLE -> values.copy(
                openStyle = wrap(values.openStyle + direction, MOTION_STYLE_COUNT)
            )
            MotionRowId.CLOSE_STYLE -> values.copy(
                closeStyle = wrap(values.closeStyle + direction, MOTION_STYLE_COUNT)
            )
            MotionRowId.FOLLOW_MODE -> values.copy(
                followMode = wrap(values.followMode + direction, MOTION_FOLLOW_MODE_COUNT)
            )
            MotionRowId.ENTRANCE_STYLE -> values.copy(
                entrance = wrap(values.entrance + direction, MOTION_ENTRANCE_COUNT)
            )
            MotionRowId.NONHOME_OPEN -> values.copy(
                nonHomeOpen = cycleNonHome(values.nonHomeOpen, NonHomeAppAnim.openOptions, direction)
            )
            MotionRowId.NONHOME_CLOSE -> values.copy(
                nonHomeClose = cycleNonHome(values.nonHomeClose, NonHomeAppAnim.closeOptions, direction)
            )
            MotionRowId.DRAWER_OPEN_STYLE -> values.copy(
                drawerOpenStyle = cycleId(
                    values.drawerOpenStyle, DrawerAnimStyle.openOptions.map { it.id }, direction
                )
            )
            MotionRowId.DRAWER_CLOSE_STYLE -> values.copy(
                drawerCloseStyle = cycleId(
                    values.drawerCloseStyle, DrawerAnimStyle.closeOptions.map { it.id }, direction
                )
            )
            MotionRowId.MASK_EXIT_STYLE -> values.copy(
                maskExitStyle = cycleId(values.maskExitStyle, MaskExitStyle.options.map { it.id }, direction)
            )
            MotionRowId.OPEN_DURATION, MotionRowId.CLOSE_DURATION, MotionRowId.RADIUS,
            MotionRowId.MASK_ICON_SIZE, MotionRowId.DRAWER_MASK_ICON_SIZE,
            MotionRowId.MASK_DURATION, MotionRowId.MASK_EXIT_DURATION -> {
                val range = motionNumberRange(id) ?: return false
                val current = motionNumberValue(values, id)
                val nextValue = (current + direction * motionNumberStep(id, repeatCount))
                    .coerceIn(range.first, range.last)
                if (nextValue == current) return false
                when (id) {
                    MotionRowId.OPEN_DURATION -> values.copy(duration = nextValue)
                    MotionRowId.CLOSE_DURATION -> values.copy(closeDuration = nextValue)
                    MotionRowId.RADIUS -> values.copy(radius = nextValue)
                    MotionRowId.MASK_ICON_SIZE -> values.copy(maskIconSizeDp = nextValue)
                    MotionRowId.DRAWER_MASK_ICON_SIZE -> values.copy(drawerMaskIconSizeDp = nextValue)
                    MotionRowId.MASK_DURATION -> values.copy(maskDurationMs = nextValue)
                    MotionRowId.MASK_EXIT_DURATION -> values.copy(maskExitDurationMs = nextValue)
                    else -> return false
                }
            }
            MotionRowId.MASK_COLOR, MotionRowId.MASK_EXIT_STATUS, MotionRowId.RESET -> return false
        }
        if (next == values) return false
        values = next
        reconcileSelection(id)
        return true
    }

    private fun wrap(value: Int, count: Int): Int = if (count <= 0) 0 else ((value % count) + count) % count

    private fun cycleId(current: Int, ids: List<Int>, direction: Int): Int {
        if (ids.isEmpty()) return current
        val index = ids.indexOf(current).let { if (it < 0) 0 else it }
        return ids[((index + direction) % ids.size + ids.size) % ids.size]
    }

    /** Cycles by option index (the close row's display order is not numeric order). */
    private fun cycleNonHome(current: Int, options: List<NonHomeAppAnim>, direction: Int): Int =
        cycleId(current, options.map { it.id }, direction)
}

/**
 * Keypad numeric input buffer used by the exact-value screen.
 * The first digit replaces the initial value; later digits append (max four digits covers all
 * ranges). Left/right or up/down bump by the row's (accelerating) step, `*` clears and `#`
 * deletes. [parsed] is null until the typed text is a complete in-range value.
 */
internal class MotionNumberEntry(val range: IntRange, initial: Int, val step: Int) {
    var text: String = initial.toString()
        private set
    private var fresh = true
    private var lastValid: Int = initial.coerceIn(range.first, range.last)

    val parsed: Int? get() = text.toIntOrNull()?.takeIf { it in range }

    fun digit(d: Int): Boolean {
        if (d !in 0..9) return false
        text = when {
            fresh -> d.toString()
            text.length < MAX_DIGITS -> text + d
            else -> return false
        }
        fresh = false
        text.toIntOrNull()?.takeIf { it in range }?.let { lastValid = it }
        return true
    }

    fun delete(): Boolean {
        if (text.isEmpty()) return false
        text = text.dropLast(1)
        fresh = false
        text.toIntOrNull()?.takeIf { it in range }?.let { lastValid = it }
        return true
    }

    fun clear(): Boolean {
        if (text.isEmpty()) return false
        text = ""
        fresh = false
        return true
    }

    /** Adds [amount] in [direction] around the current numeric text (or last valid value). */
    fun bump(direction: Int, amount: Int = step): Boolean {
        if (direction == 0 || amount <= 0) return false
        val before = text
        val base = text.toIntOrNull()?.coerceIn(range.first, range.last) ?: lastValid
        val next = (base + direction * amount).coerceIn(range.first, range.last)
        text = next.toString()
        lastValid = next
        fresh = false
        return text != before
    }

    private companion object {
        const val MAX_DIGITS = 4
    }
}

/** Loads the complete editor snapshot (MotionSpec + allOff + drawer styles + mask-exit keys). */
internal fun currentMotionValues(prefs: SharedPreferences): MotionValues =
    MotionValues.fromSpec(MotionSpec(prefs), prefs.getBoolean(MOTION_ALL_OFF_KEY, false), prefs)

/**
 * Persists the full motion block plus `motion.allOff`, the two drawer style prefs and the
 * mask-exit style/duration prefs. Key names stay stable so `.vhlbackup` round-trips unchanged.
 */
internal fun persistMotionValues(spec: MotionSpec, prefs: SharedPreferences, values: MotionValues) {
    values.writeTo(spec)
    spec.save(prefs)
    prefs.edit().putBoolean(MOTION_ALL_OFF_KEY, values.allOff).apply()
    writeMotionExtras(prefs, values)
}

/** Writes the prefs that are not fields of MotionSpec (drawer styles + mask-exit transition). */
internal fun writeMotionExtras(prefs: SharedPreferences, values: MotionValues) {
    DrawerPrefs.setOpenStyle(
        prefs, DrawerAnimStyle.fromId(values.drawerOpenStyle.coerceIn(0, MOTION_DRAWER_STYLE_COUNT - 1))
    )
    DrawerPrefs.setCloseStyle(
        prefs, DrawerAnimStyle.fromIdClose(values.drawerCloseStyle.coerceIn(0, MOTION_DRAWER_STYLE_COUNT - 1))
    )
    MaskExitPolicy.setStyle(prefs, MaskExitStyle.fromId(values.maskExitStyle))
    MaskExitPolicy.setDuration(prefs, values.maskExitDurationMs)
}

/** Restores the full opened snapshot (spec, allOff, drawer styles, mask-exit prefs) on cancel. */
internal fun restoreMotionSnapshot(openedSpec: MotionSpec, prefs: SharedPreferences, opened: MotionValues) {
    openedSpec.save(prefs)
    prefs.edit().putBoolean(MOTION_ALL_OFF_KEY, opened.allOff).apply()
    writeMotionExtras(prefs, opened)
}
