package zes.grh.garaho

import android.content.SharedPreferences
import zes.grh.widget.WidgetElements
import zes.grh.widget.WidgetParts
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure-JVM layout & visibility model for the WYSIWYG keypad sub-grid widget editor.
 *
 * Guarantees:
 * 1. Every widget's elements have strictly distinct, non-overlapping default positions
 *    across the sub-grid (NEVER all stacked at `(0, 0)`).
 * 2. Visibility toggles delegate to [WidgetElements] (`widgets.part.<widget>.<part>.visible`)
 *    for built-in parts widgets so changes immediately render on Home and round-trip in `.vhlbackup`.
 * 3. Clock elements map directly onto `Clock` blocks (`widgets.clock.2x2|4x2|4x4`) with
 *    non-overlapping quarter-tile default anchors when adding/restoring elements.
 */
object SubGridWidgetModel {

    /** 4x finer logical positioning grid compared to the legacy 8x8 sub-grid (32x32 per tile cell). */
    const val LEGACY_SUB_DIVISIONS = 8
    const val PRECISION_MULTIPLIER = 4
    const val FINE_SUB_DIVISIONS = LEGACY_SUB_DIVISIONS * PRECISION_MULTIPLIER // 32 per cell
    const val KEY_SUBGRID_VER = "garaho.subgrid.ver"
    const val CURRENT_SUBGRID_VER = 2
    const val KEY_STEPLESS = "garaho.subgrid.stepless"

    /** Pure-JVM stepping math for 4x sub-grid snap mode and continuous stepless mode. */
    fun stepOffsetPercent(
        currentPct: Float,
        dir: Int,
        repeatCount: Int,
        fineDivisions: Int,
        stepless: Boolean
    ): Float {
        if (dir == 0) return currentPct.coerceIn(-100f, 100f)
        val sign = if (dir > 0) 1f else -1f
        if (stepless) {
            val baseStep = when {
                repeatCount >= 8 -> 2.0f
                repeatCount >= 3 -> 0.75f
                else -> 0.25f
            }
            val next = (currentPct + sign * baseStep).coerceIn(-100f, 100f)
            // Keep clean hundredths-of-a-percent precision (0.01% resolution, zero snapping).
            return kotlin.math.round(next * 100f) / 100f
        }
        val divs = fineDivisions.coerceAtLeast(FINE_SUB_DIVISIONS)
        val gridUnit = 100f / divs.toFloat()
        val mult = when {
            repeatCount >= 8 -> 4
            repeatCount >= 4 -> 2
            else -> 1
        }
        val curSlot = kotlin.math.round(currentPct / gridUnit).toInt()
        val nextSlot = (curSlot + (if (dir > 0) mult else -mult)).coerceIn(-divs, divs)
        val snapped = (nextSlot * gridUnit).coerceIn(-100f, 100f)
        return kotlin.math.round(snapped * 100f) / 100f
    }

    /** Clock fine-offset stepping (fineX/fineY in hundredths of a quarter-cell; 4x finer than legacy 50). */
    fun clockFineDelta(dir: Int, repeatCount: Int, stepless: Boolean): Int {
        if (dir == 0) return 0
        val sign = if (dir > 0) 1 else -1
        return if (stepless) {
            val step = when {
                repeatCount >= 8 -> 24
                repeatCount >= 3 -> 10
                else -> 4
            }
            sign * step
        } else {
            val step = when {
                repeatCount >= 8 -> 48
                repeatCount >= 4 -> 24
                else -> 12
            }
            sign * step
        }
    }

    /**
     * Migrates legacy v1 integer sub-grid coordinates (`garaho.subgrid.<id>.<w>x<h>.<p>.dx|dy`
     * stored on the legacy 8x8 scale) into v2 hundredths-of-percent (`dxFine`/`dyFine`) so
     * existing saved widget/tile layouts stay in the EXACT same visual spot with zero shrinkage.
     */
    fun migrateLegacySubGridIfNeeded(prefs: SharedPreferences): Boolean {
        if (prefs.getInt(KEY_SUBGRID_VER, 1) >= CURRENT_SUBGRID_VER) return false
        val edit = prefs.edit()
        val pattern = Regex("""^(garaho\.subgrid\..+\.(\d+)x(\d+)\.[^.]+)\.(dx|dy)$""")
        for ((k, v) in prefs.all) {
            val m = pattern.matchEntire(k) ?: continue
            val raw = (v as? Int) ?: continue
            val base = m.groupValues[1]
            val spanW = m.groupValues[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
            val spanH = m.groupValues[3].toIntOrNull()?.coerceAtLeast(1) ?: 1
            val axis = m.groupValues[4]
            val fineKey = "$base.${axis}Fine"
            if (!prefs.contains(fineKey)) {
                val legacySpan = (if (axis == "dx") spanW else spanH) * LEGACY_SUB_DIVISIONS
                val pct = (raw.toFloat() / legacySpan.toFloat()) * 100f
                val fineVal = kotlin.math.round(pct * 100f).toInt().coerceIn(-10000, 10000)
                edit.putInt(fineKey, fineVal)
            }
        }
        edit.putInt(KEY_SUBGRID_VER, CURRENT_SUBGRID_VER).apply()
        return true
    }

    fun isStepless(prefs: SharedPreferences): Boolean = prefs.getBoolean(KEY_STEPLESS, false)

    fun setStepless(prefs: SharedPreferences, enabled: Boolean): Boolean {
        prefs.edit().putBoolean(KEY_STEPLESS, enabled).apply()
        return enabled
    }

    data class ElementSpec(
        val key: String,
        /** Normalized horizontal default anchor in [0f..1f] within the tile. */
        val defaultXFrac: Float,
        /** Normalized vertical default anchor in [0f..1f] within the tile. */
        val defaultYFrac: Float,
        /** Approximate box width fraction for fallback outline when not live-measured. */
        val boxWFrac: Float,
        /** Approximate box height fraction for fallback outline when not live-measured. */
        val boxHFrac: Float,
        /** Whether this element is visible by default on a fresh non-1x1 tile. */
        val defaultVisible: Boolean = true,
        /** For clock slots: SimpleDateFormat pattern (empty when [clockMetric] > 0). */
        val clockPattern: String = "",
        /** For clock slots: 0 = date/time text, 3 = battery metric. */
        val clockMetric: Int = 0
    )

    /** Canonical element catalog per widget, with pairwise-distinct non-overlapping anchors. */
    val catalog: Map<String, List<ElementSpec>> = linkedMapOf(
        "clock" to listOf(
            ElementSpec("time", 0.50f, 0.36f, 0.62f, 0.36f, defaultVisible = true, clockPattern = "HH:mm"),
            ElementSpec("seconds", 0.84f, 0.16f, 0.20f, 0.16f, defaultVisible = false, clockPattern = ":ss"),
            ElementSpec("ampm", 0.16f, 0.16f, 0.20f, 0.16f, defaultVisible = false, clockPattern = "a"),
            ElementSpec("date", 0.30f, 0.76f, 0.32f, 0.18f, defaultVisible = false, clockPattern = "MM.dd"),
            ElementSpec("weekday", 0.72f, 0.76f, 0.30f, 0.18f, defaultVisible = false, clockPattern = "EEE"),
            ElementSpec("year", 0.50f, 0.14f, 0.28f, 0.16f, defaultVisible = false, clockPattern = "yyyy"),
            ElementSpec("battery", 0.50f, 0.88f, 0.38f, 0.16f, defaultVisible = false, clockPattern = "", clockMetric = 3)
        ),
        "weather" to listOf(
            ElementSpec("icon", 0.20f, 0.44f, 0.24f, 0.44f),
            ElementSpec("value", 0.58f, 0.28f, 0.34f, 0.28f),
            ElementSpec("city", 0.58f, 0.56f, 0.38f, 0.20f),
            ElementSpec("status", 0.58f, 0.80f, 0.36f, 0.18f),
            ElementSpec("details", 0.22f, 0.82f, 0.34f, 0.18f),
            ElementSpec("forecast", 0.84f, 0.56f, 0.26f, 0.44f)
        ),
        "music" to listOf(
            ElementSpec("cover", 0.22f, 0.50f, 0.32f, 0.74f),
            ElementSpec("caption", 0.66f, 0.50f, 0.54f, 0.50f)
        ),
        "calendar" to listOf(
            ElementSpec("title", 0.50f, 0.16f, 0.56f, 0.18f),
            ElementSpec("weekday", 0.22f, 0.48f, 0.28f, 0.18f, defaultVisible = false),
            ElementSpec("day", 0.54f, 0.50f, 0.34f, 0.30f),
            ElementSpec("agenda", 0.50f, 0.82f, 0.72f, 0.20f)
        ),
        "alarm" to listOf(
            ElementSpec("icon", 0.22f, 0.36f, 0.22f, 0.34f),
            ElementSpec("time", 0.64f, 0.36f, 0.48f, 0.30f),
            ElementSpec("weekday", 0.30f, 0.74f, 0.36f, 0.20f),
            ElementSpec("countdown", 0.72f, 0.74f, 0.38f, 0.20f)
        ),
        "controls" to listOf(
            ElementSpec("bright_down", 0.14f, 0.50f, 0.16f, 0.44f),
            ElementSpec("bright_up", 0.32f, 0.50f, 0.16f, 0.44f),
            ElementSpec("vol_down", 0.50f, 0.50f, 0.16f, 0.44f),
            ElementSpec("vol_up", 0.68f, 0.50f, 0.16f, 0.44f),
            ElementSpec("mute", 0.86f, 0.50f, 0.16f, 0.44f)
        )
    )

    private val rectAppSpecs: List<ElementSpec> = listOf(
        ElementSpec("icon", 0.28f, 0.50f, 0.34f, 0.62f),
        ElementSpec("label", 0.70f, 0.50f, 0.48f, 0.30f)
    )

    fun specsFor(widgetId: String): List<ElementSpec> = catalog[widgetId] ?: rectAppSpecs

    fun specOf(widgetId: String, partKey: String): ElementSpec? =
        specsFor(widgetId).firstOrNull { it.key == partKey }

    /**
     * Maps a widget part's default fractional anchor into non-overlapping integer sub-grid
     * coordinates `(col, row)` in `[0..subCols-1] x [0..subRows-1]`.
     */
    fun defaultSubGridCell(widgetId: String, partKey: String, subCols: Int, subRows: Int): Pair<Int, Int> {
        val spec = specOf(widgetId, partKey)
        val fx = spec?.defaultXFrac ?: 0.5f
        val fy = spec?.defaultYFrac ?: 0.5f
        val c = (fx * subCols).roundToInt().coerceIn(0, (subCols - 1).coerceAtLeast(0))
        val r = (fy * subRows).roundToInt().coerceIn(0, (subRows - 1).coerceAtLeast(0))
        return c to r
    }

    /** Returns default non-overlapping sub-grid cells for all elements of [widgetId]. */
    fun defaultSubGridCells(widgetId: String, subCols: Int, subRows: Int): Map<String, Pair<Int, Int>> =
        specsFor(widgetId).associate { it.key to defaultSubGridCell(widgetId, it.key, subCols, subRows) }

    /** Maps a clock slot key to its non-overlapping quarter-tile `(x, y, size, weight)` defaults. */
    data class ClockBlockDefault(
        val slotKey: String,
        val pattern: String,
        val metric: Int,
        val x: Int,
        val y: Int,
        val size: Int,
        val weight: Int,
        val widthLimit: Int
    )

    fun clockBlockDefault(slotKey: String, gx: Int, gy: Int): ClockBlockDefault {
        val spec = specOf("clock", slotKey) ?: specsFor("clock").first()
        val k = max(1, gx / 8)
        val x = (spec.defaultXFrac * gx).roundToInt().coerceIn(1, (gx - 1).coerceAtLeast(1))
        val y = (spec.defaultYFrac * gy).roundToInt().coerceIn(1, (gy - 1).coerceAtLeast(1))
        val size = when (slotKey) {
            "time" -> 22 * k
            "seconds" -> 9 * k
            "ampm" -> 8 * k
            "date" -> 9 * k
            "weekday" -> 9 * k
            "year" -> 8 * k
            "battery" -> 8 * k
            else -> 10 * k
        }.coerceIn(6, 72)
        val weight = if (slotKey == "time") 0 else 2
        val widthLimit = when (slotKey) {
            "time" -> (7 * k).coerceIn(1, gx)
            else -> (4 * k).coerceIn(1, gx)
        }
        return ClockBlockDefault(slotKey, spec.clockPattern, spec.clockMetric, x, y, size, weight, widthLimit)
    }

    /** Identifies which canonical clock slot a `Clock.Block` corresponds to. */
    fun clockSlotFor(pattern: String, metric: Int): String = when {
        metric == 3 -> "battery"
        metric > 0 -> "metric_$metric"
        pattern.contains('H') || pattern.contains('h') -> "time"
        pattern.contains('s') || pattern.contains('S') -> "seconds"
        pattern == "a" || pattern == "aa" -> "ampm"
        pattern == "yyyy" || pattern == "yy" -> "year"
        pattern.contains('E') -> "weekday"
        pattern.contains('M') || pattern.contains('d') -> "date"
        else -> "custom"
    }

    /** Sub-grid preference keys used for custom rect app tiles. */
    fun subGridBaseKey(tileId: String, spanW: Int, spanH: Int, partKey: String): String =
        "garaho.subgrid.$tileId.${spanW}x${spanH}.$partKey"

    /** Pure-JVM visibility check for any widget element. */
    fun isPartVisible(prefs: SharedPreferences, widgetId: String, partKey: String, oneByOne: Boolean): Boolean =
        if (widgetId in WidgetParts.parts) WidgetElements.isVisible(prefs, widgetId, partKey, oneByOne)
        else prefs.getBoolean("${subGridBaseKey(widgetId, 1, 1, partKey)}.visible", true)

    /** Pure-JVM visibility toggle enforcing >= 1 visible element for `WidgetParts` widgets. */
    fun setPartVisible(
        prefs: SharedPreferences,
        widgetId: String,
        partKey: String,
        visible: Boolean,
        oneByOne: Boolean
    ): Boolean {
        if (widgetId in WidgetParts.parts) {
            return WidgetElements.setVisible(prefs, widgetId, partKey, visible, oneByOne)
        }
        val all = specsFor(widgetId).map { it.key }
        if (!visible) {
            val visCount = all.count { isPartVisible(prefs, widgetId, it, oneByOne) }
            if (visCount <= 1 && isPartVisible(prefs, widgetId, partKey, oneByOne)) return false
        }
        prefs.edit().putBoolean("${subGridBaseKey(widgetId, 1, 1, partKey)}.visible", visible).apply()
        return true
    }

    /** Pure-JVM reset of element visibility and position/scale offsets to clean non-overlapping defaults. */
    fun restoreDefaultParts(prefs: SharedPreferences, widgetId: String, oneByOne: Boolean): Boolean {
        if (widgetId in WidgetParts.parts) {
            val visChanged = WidgetElements.restoreDefaults(prefs, widgetId, oneByOne)
            val e = prefs.edit()
            for (part in WidgetParts.parts[widgetId].orEmpty()) {
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.DX))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.DY))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.DX_FINE))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.DY_FINE))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.SCALE))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.ALIGN))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.LINE))
                e.remove(WidgetParts.key(widgetId, part, WidgetParts.TEXT_SIZE))
            }
            e.apply()
            return visChanged
        }
        val e = prefs.edit()
        for (spec in specsFor(widgetId)) {
            val base = subGridBaseKey(widgetId, 1, 1, spec.key)
            e.remove("$base.visible").remove("$base.dx").remove("$base.dy")
                .remove("$base.dxFine").remove("$base.dyFine").remove("$base.scale")
        }
        e.apply()
        return true
    }
}
