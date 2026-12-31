package zes.grh.garaho

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import androidx.core.os.ConfigurationCompat
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.Languages
import zes.grh.core.grid.Span
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.ui.launcher.Home
import zes.grh.ui.launcher.WidgetTargets
import zes.grh.ui.settings.widgetPartLabel
import zes.grh.ui.settings.WidgetTune
import zes.grh.widget.weather.WeatherLayout
import zes.grh.widget.WidgetElements
import zes.grh.widget.WidgetParts
import zes.grh.widget.WidgetSizes
import zes.grh.widget.WidgetSpacing
import zes.grh.widget.clock.Block
import zes.grh.widget.clock.Clock
import zes.grh.widget.weather.Day
import zes.grh.widget.weather.Report
import zes.grh.widget.weather.Sky
import zes.grh.widget.weather.WeatherRenderer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Real-Time WYSIWYG Keypad Sub-Grid Widget & Tile Layout Editor.
 *
 * - Renders actual live widget graphics, icons, and formatted text directly on the sub-grid
 *   canvas (real live Clock digits/date/weekday/battery using user's font/weight/color/shadow;
 *   real or rich sample Weather vector icon + temperature + city + status + details + forecast;
 *   real Music/Calendar/Alarm/Controls/App tiles via [Home.paintTile]) — ZERO stacked placeholder
 *   boxes and ZERO object allocations inside `onDraw()`.
 * - Subtle sub-grid overlay + crisp selection outline around ONLY the active/grabbed element.
 * - Non-overlapping default element positions across the sub-grid ([SubGridWidgetModel]).
 * - Dedicated full-screen keypad-operable MD2 **添加 / 隐藏元素** sub-page (reachable via
 *   `SOFT_LEFT_TOP` "元素" AND `SOFT_LEFT_BOTTOM` "工具" -> "添加 / 隐藏元素") with ON/OFF
 *   toggles, >= 1 visible element safeguard, **恢复默认元素**, and full persistence in
 *   `SharedPreferences` + `.vhlbackup`.
 */
internal class KeypadSubGridEditorDialog(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val keyConfig: KeyConfig,
    private val tileId: String,
    private val tileTitle: String,
    private val tileSpanW: Int,
    private val tileSpanH: Int,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val home: Home? = null,
    private val tileSpan: Span? = null,
    private val onChanged: () -> Unit
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private val dark = DialogFocus.isDarkSurface(surfaceColor)
    private val accentText = DialogFocus.ensureContrast(accentColor, surfaceColor, 4.5)
    private val secondaryInk = ColorUtils.setAlphaComponent(inkColor, 185)
    private val sysNight = (activity.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    /** Follow-Home only when the caller passed the resolved Follow-Home token surface. */
    private val followHome = InternalBackdropPolicy.isFollowHome(prefs) &&
        surfaceColor == InternalBackdropPolicy.resolveTokens(prefs, sysNight).surface
    private val pageBackground: Int = if (followHome) Color.TRANSPARENT else surfaceColor

    // Visual reference guides remain 8x8 per cell (uncluttered), while logical positioning
    // snaps to 4x finer precision (32x32 per cell) — or continuous Stepless Mode (0.25%).
    val subCols = (tileSpanW * SubGridWidgetModel.LEGACY_SUB_DIVISIONS).coerceAtLeast(8)
    val subRows = (tileSpanH * SubGridWidgetModel.LEGACY_SUB_DIVISIONS).coerceAtLeast(8)
    val fineSubCols = (tileSpanW * SubGridWidgetModel.FINE_SUB_DIVISIONS).coerceAtLeast(SubGridWidgetModel.FINE_SUB_DIVISIONS)
    val fineSubRows = (tileSpanH * SubGridWidgetModel.FINE_SUB_DIVISIONS).coerceAtLeast(SubGridWidgetModel.FINE_SUB_DIVISIONS)
    private var steplessMode = SubGridWidgetModel.isStepless(prefs)
    private val isClock = tileId == "clock"
    private val isWeather = tileId == "weather"
    private val isWidgetParts = tileId in WidgetParts.parts
    /** One of the six built-in components, including the clock (whole-widget tools apply to all). */
    private val isBuiltIn = tileId in WidgetTargets.WIDGETS
    /** True when this built-in tile is on the Home board and can therefore be resized there. */
    private val hasTileOnBoard: Boolean
        get() = home?.model?.layout?.spans?.any { it.tile.id == tileId } == true
    private val oneByOne = isWeather && tileSpanW == 1 && tileSpanH == 1

    private val locale: Locale = ConfigurationCompat.getLocales(activity.resources.configuration)[0] ?: Locale.getDefault()

    // Live Clock renderer backed directly by prefs (`widgets.clock.2x2|4x2|4x4`)
    private val liveClock: Clock? = if (isClock) {
        val cw = if (tileSpanW <= 2) 2 else 4
        val ch = if (tileSpanW <= 2 || tileSpanH == 2) 2 else 4
        Clock(cw, ch, locale, activity).apply {
            load(prefs)
            tick(System.currentTimeMillis(), true)
        }
    } else null

    // Live Weather renderer (uses real cached report or rich sample report when unconfigured)
    private val weatherRenderer: WeatherRenderer? = if (isWeather) {
        WeatherRenderer(activity).apply {
            val size = WidgetSizes.current(prefs, "weather")
            layout = WeatherLayout.mode(prefs, size)
            val real = home?.weather?.currentReport()
            val sample = real ?: buildSampleWeatherReport()
            update(sample, 0)
        }
    } else null

    private fun buildSampleWeatherReport(): Report = Report(
        city = activity.getString(R.string.gui_s_379),
        temp = 22,
        sky = Sky.PARTLY,
        high = 26,
        low = 17,
        humidity = 54,
        feels = 21,
        days = listOf(
            Day("2026-05-01", Sky.SUN, 26, 17),
            Day("2026-05-02", Sky.PARTLY, 24, 16),
            Day("2026-05-03", Sky.RAIN, 20, 14),
            Day("2026-05-04", Sky.CLOUD, 23, 15)
        ),
        description = activity.getString(R.string.gui_s_372)
    )

    data class ElementEntry(
        val key: String,
        val label: String,
        var visible: Boolean,
        /** For clock: index inside [liveClock].blocks, or -1 if not yet materialized. */
        var clockBlockIndex: Int = -1
    )

    private val entries = mutableListOf<ElementEntry>()
    private var selectedIndex = 0
    private var grabbed = false
    private var resizing = false

    private lateinit var canvasView: SubGridCanvasView
    private lateinit var statusTv: TextView

    private val dialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.doublePressKeys = setOf(GarahoKey.OK)
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                if (resizing) {
                    val delta = if (steplessMode) {
                        when { repeatCount >= 6 -> 4; repeatCount >= 3 -> 2; else -> 1 }
                    } else {
                        if (repeatCount > 6) 10 else 5
                    }
                    when (key) {
                        GarahoKey.DPAD_UP, GarahoKey.DPAD_RIGHT -> { adjustScale(delta); return true }
                        GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT -> { adjustScale(-delta); return true }
                        else -> return false
                    }
                }
                if (grabbed) {
                    when (key) {
                        GarahoKey.DPAD_LEFT -> { nudgeSelected(-1, 0, repeatCount); return true }
                        GarahoKey.DPAD_RIGHT -> { nudgeSelected(1, 0, repeatCount); return true }
                        GarahoKey.DPAD_UP -> { nudgeSelected(0, -1, repeatCount); return true }
                        GarahoKey.DPAD_DOWN -> { nudgeSelected(0, 1, repeatCount); return true }
                        else -> return false
                    }
                }
                when (key) {
                    GarahoKey.DPAD_LEFT, GarahoKey.DPAD_UP -> { selectVisibleElement(-1); return true }
                    GarahoKey.DPAD_RIGHT, GarahoKey.DPAD_DOWN -> { selectVisibleElement(1); return true }
                    else -> return false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> {
                        if (resizing) resizing = false else grabbed = !grabbed
                        refreshUi()
                        return true
                    }
                    GarahoKey.POUND -> {
                        toggleSteplessMode()
                        return true
                    }
                    GarahoKey.SOFT_LEFT_TOP -> { openElementsManagerPage(); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM -> { openToolsMenu(); return true }
                    GarahoKey.SOFT_RIGHT_TOP -> {
                        resizing = !resizing
                        if (resizing) grabbed = false
                        refreshUi()
                        return true
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                        if (grabbed || resizing) {
                            grabbed = false; resizing = false; refreshUi()
                        } else {
                            dismiss()
                        }
                        return true
                    }
                    else -> {
                        if (key.isDigit && key.digitValue in 1..9) {
                            val vis = visibleIndices()
                            val target = vis.getOrNull(key.digitValue - 1)
                            if (target != null) {
                                selectedIndex = target
                                refreshUi()
                                return true
                            }
                        }
                        return false
                    }
                }
            }

            override fun onDoublePress(key: GarahoKey): Boolean {
                if (key == GarahoKey.OK) {
                    resizing = !resizing
                    if (resizing) grabbed = false
                    refreshUi()
                    return true
                }
                return false
            }
        }
    }

    private fun localizedElementLabel(key: String): String {
        if (isClock) {
            return when (key) {
                "time" -> activity.getString(R.string.we_element_time)
                "seconds" -> activity.getString(R.string.we_element_seconds)
                "ampm" -> activity.getString(R.string.we_element_ampm)
                "date" -> activity.getString(R.string.we_element_date)
                "weekday" -> activity.getString(R.string.we_element_weekday)
                "year" -> activity.getString(R.string.we_element_year)
                "battery" -> activity.getString(R.string.clock_metrics_battery)
                else -> activity.getString(R.string.we_element_custom)
            }
        }
        if (home != null && isWidgetParts) {
            return widgetPartLabel(home, tileId, key)
        }
        return when (key) {
            "icon" -> activity.getString(R.string.gui_s_362)
            "label" -> activity.getString(R.string.gui_s_364)
            "value" -> activity.getString(R.string.gui_s_382)
            "city" -> activity.getString(R.string.gui_s_348)
            "status" -> activity.getString(R.string.gui_s_349)
            "details" -> activity.getString(R.string.gui_s_353)
            "forecast" -> activity.getString(R.string.gui_s_360)
            "cover" -> activity.getString(R.string.gui_s_351)
            "caption" -> activity.getString(R.string.gui_s_383)
            else -> key
        }
    }

    private fun reloadEntries() {
        entries.clear()
        val specs = SubGridWidgetModel.specsFor(tileId)
        if (isClock && liveClock != null) {
            val matchedBlockIndices = HashSet<Int>()
            for (spec in specs) {
                val bIdx = liveClock.blocks.indexOfFirst { b ->
                    SubGridWidgetModel.clockSlotFor(b.pattern, b.metric) == spec.key
                }
                if (bIdx >= 0) matchedBlockIndices.add(bIdx)
                val vis = if (bIdx >= 0) liveClock.blocks[bIdx].visible else false
                entries.add(ElementEntry(spec.key, localizedElementLabel(spec.key), vis, bIdx))
            }
            // Include any additional user-defined custom blocks so nothing is hidden from editing.
            for (i in liveClock.blocks.indices) {
                if (i in matchedBlockIndices) continue
                val b = liveClock.blocks[i]
                val lbl = b.pattern.ifBlank { localizedElementLabel("custom") }
                entries.add(ElementEntry("custom_$i", lbl, b.visible, i))
            }
        } else {
            for (spec in specs) {
                val vis = SubGridWidgetModel.isPartVisible(prefs, tileId, spec.key, oneByOne)
                entries.add(ElementEntry(spec.key, localizedElementLabel(spec.key), vis))
            }
        }
        val visList = visibleIndices()
        if (selectedIndex !in entries.indices || entries.getOrNull(selectedIndex)?.visible != true) {
            selectedIndex = visList.firstOrNull() ?: 0
        }
    }

    private fun visibleIndices(): List<Int> = entries.indices.filter { entries[it].visible }

    private fun selectVisibleElement(dir: Int) {
        val vis = visibleIndices()
        if (vis.isEmpty()) return
        val pos = vis.indexOf(selectedIndex)
        val nextPos = if (pos < 0) 0 else (pos + dir + vis.size) % vis.size
        selectedIndex = vis[nextPos]
        refreshUi()
    }

    private fun currentEntry(): ElementEntry? = entries.getOrNull(selectedIndex)

    private fun toggleSteplessMode() {
        steplessMode = SubGridWidgetModel.setStepless(prefs, !steplessMode)
        val msg = activity.getString(
            if (steplessMode) R.string.settings_v2_subgrid_stepless
            else R.string.settings_v2_subgrid_snap4x
        )
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
        refreshUi()
    }

    private fun nudgeSelected(dxDir: Int, dyDir: Int, repeatCount: Int = 0) {
        val entry = currentEntry() ?: return
        if (!entry.visible) return
        if (isClock && liveClock != null) {
            val b = liveClock.blocks.getOrNull(entry.clockBlockIndex) ?: return
            // 4x finer quarter-tile step (12/100 cell) or continuous stepless step (4/100 cell).
            val deltaX = SubGridWidgetModel.clockFineDelta(dxDir, repeatCount, steplessMode)
            val deltaY = SubGridWidgetModel.clockFineDelta(dyDir, repeatCount, steplessMode)
            val totalX = b.x * 100 + b.fineX + deltaX
            val totalY = b.y * 100 + b.fineY + deltaY
            val clampedX = totalX.coerceIn(0, liveClock.gx * 100)
            val clampedY = totalY.coerceIn(0, liveClock.gy * 100)
            b.x = (clampedX / 100).coerceIn(0, liveClock.gx)
            b.fineX = (clampedX - b.x * 100).coerceIn(-100, 100)
            b.y = (clampedY / 100).coerceIn(0, liveClock.gy)
            b.fineY = (clampedY - b.y * 100).coerceIn(-100, 100)
            liveClock.save(prefs)
            liveClock.tick(System.currentTimeMillis(), true)
        } else if (isWidgetParts) {
            val curDx = WidgetParts.dxPercent(prefs, tileId, entry.key)
            val curDy = WidgetParts.dyPercent(prefs, tileId, entry.key)
            val nextDx = SubGridWidgetModel.stepOffsetPercent(curDx, dxDir, repeatCount, fineSubCols, steplessMode)
            val nextDy = SubGridWidgetModel.stepOffsetPercent(curDy, dyDir, repeatCount, fineSubRows, steplessMode)
            WidgetParts.setOffsetPercent(prefs, tileId, entry.key, nextDx, nextDy)
        } else {
            val base = SubGridWidgetModel.subGridBaseKey(tileId, tileSpanW, tileSpanH, entry.key)
            val curDxPct = if (prefs.contains("$base.dxFine")) prefs.getInt("$base.dxFine", 0) / 100f
                else (prefs.getInt("$base.dx", 0).toFloat() / subCols.toFloat()) * 100f
            val curDyPct = if (prefs.contains("$base.dyFine")) prefs.getInt("$base.dyFine", 0) / 100f
                else (prefs.getInt("$base.dy", 0).toFloat() / subRows.toFloat()) * 100f
            val nextDxPct = SubGridWidgetModel.stepOffsetPercent(curDxPct, dxDir, repeatCount, fineSubCols, steplessMode)
            val nextDyPct = SubGridWidgetModel.stepOffsetPercent(curDyPct, dyDir, repeatCount, fineSubRows, steplessMode)
            prefs.edit()
                .putInt("$base.dxFine", (nextDxPct * 100f).roundToInt().coerceIn(-10000, 10000))
                .putInt("$base.dyFine", (nextDyPct * 100f).roundToInt().coerceIn(-10000, 10000))
                .putInt("$base.dx", ((nextDxPct / 100f) * subCols).roundToInt().coerceIn(-subCols, subCols))
                .putInt("$base.dy", ((nextDyPct / 100f) * subRows).roundToInt().coerceIn(-subRows, subRows))
                .apply()
        }
        onChanged()
        refreshUi()
    }

    private fun adjustScale(deltaPct: Int) {
        val entry = currentEntry() ?: return
        if (!entry.visible) return
        if (isClock && liveClock != null) {
            val b = liveClock.blocks.getOrNull(entry.clockBlockIndex) ?: return
            val step = if (steplessMode) { if (deltaPct >= 0) 1 else -1 } else { if (deltaPct >= 0) 2 else -2 }
            b.size = (b.size + step).coerceIn(4, 80)
            liveClock.save(prefs)
            liveClock.tick(System.currentTimeMillis(), true)
        } else if (isWidgetParts) {
            val cur = WidgetParts.scale(prefs, tileId, entry.key)
            prefs.edit()
                .putInt(WidgetParts.key(tileId, entry.key, WidgetParts.SCALE), (cur + deltaPct).coerceIn(50, 200))
                .apply()
        } else {
            val base = SubGridWidgetModel.subGridBaseKey(tileId, tileSpanW, tileSpanH, entry.key)
            val cur = prefs.getInt("$base.scale", 100)
            prefs.edit().putInt("$base.scale", (cur + deltaPct).coerceIn(40, 200)).apply()
        }
        onChanged()
        refreshUi()
    }

    private fun alignSelected(centerX: Boolean, centerY: Boolean) {
        val entry = currentEntry() ?: return
        if (isClock && liveClock != null) {
            val b = liveClock.blocks.getOrNull(entry.clockBlockIndex) ?: return
            if (centerX) { b.x = liveClock.gx / 2; b.fineX = 0 }
            if (centerY) { b.y = liveClock.gy / 2; b.fineY = 0 }
            liveClock.save(prefs)
            liveClock.tick(System.currentTimeMillis(), true)
        } else if (isWidgetParts) {
            val curDx = if (centerX) 0f else WidgetParts.dxPercent(prefs, tileId, entry.key)
            val curDy = if (centerY) 0f else WidgetParts.dyPercent(prefs, tileId, entry.key)
            WidgetParts.setOffsetPercent(prefs, tileId, entry.key, curDx, curDy)
        } else {
            val base = SubGridWidgetModel.subGridBaseKey(tileId, tileSpanW, tileSpanH, entry.key)
            val e = prefs.edit()
            if (centerX) { e.putInt("$base.dx", 0); e.putInt("$base.dxFine", 0) }
            if (centerY) { e.putInt("$base.dy", 0); e.putInt("$base.dyFine", 0) }
            e.apply()
        }
        onChanged()
        refreshUi()
    }

    private fun toggleElementVisibility(entryIndex: Int): Boolean {
        val entry = entries.getOrNull(entryIndex) ?: return false
        val targetVis = !entry.visible
        if (isClock && liveClock != null) {
            if (!targetVis) {
                val visibleCount = liveClock.blocks.count { it.visible }
                if (visibleCount <= 1 && entry.clockBlockIndex >= 0 && liveClock.blocks[entry.clockBlockIndex].visible) {
                    Toast.makeText(activity, R.string.we_toast_last_visible, Toast.LENGTH_SHORT).show()
                    return false
                }
                if (entry.clockBlockIndex >= 0) {
                    liveClock.blocks[entry.clockBlockIndex].visible = false
                }
            } else {
                if (entry.clockBlockIndex >= 0) {
                    liveClock.blocks[entry.clockBlockIndex].visible = true
                } else {
                    val def = SubGridWidgetModel.clockBlockDefault(entry.key, liveClock.gx, liveClock.gy)
                    val blk = Block(
                        pattern = def.pattern, x = def.x, y = def.y, size = def.size,
                        weight = def.weight, align = 1, widthLimit = def.widthLimit,
                        visible = true, metric = def.metric
                    )
                    liveClock.blocks.add(blk)
                    entry.clockBlockIndex = liveClock.blocks.lastIndex
                }
            }
            liveClock.save(prefs)
            liveClock.tick(System.currentTimeMillis(), true)
            reloadEntries()
            if (targetVis) {
                val newIdx = entries.indexOfFirst { it.key == entry.key }
                if (newIdx >= 0) selectedIndex = newIdx
            }
            onChanged()
            refreshUi()
            return true
        } else {
            val changed = SubGridWidgetModel.setPartVisible(prefs, tileId, entry.key, targetVis, oneByOne)
            if (!changed && !targetVis) {
                Toast.makeText(activity, R.string.we_toast_last_visible, Toast.LENGTH_SHORT).show()
                return false
            }
            reloadEntries()
            if (targetVis) {
                val newIdx = entries.indexOfFirst { it.key == entry.key }
                if (newIdx >= 0) selectedIndex = newIdx
            }
            onChanged()
            refreshUi()
            return true
        }
    }

    private fun restoreDefaultElements() {
        if (isClock && liveClock != null) {
            liveClock.reset()
            liveClock.save(prefs)
            liveClock.tick(System.currentTimeMillis(), true)
        } else {
            SubGridWidgetModel.restoreDefaultParts(prefs, tileId, oneByOne)
        }
        grabbed = false
        resizing = false
        reloadEntries()
        onChanged()
        refreshUi()
        Toast.makeText(activity, R.string.we_toast_defaults_restored, Toast.LENGTH_SHORT).show()
    }

    /**
     * Dedicated Full-Screen Keypad-Operable MD2 "添加 / 隐藏元素" Sub-Page.
     * Lists every supported element for this widget with ON/OFF visibility toggles,
     * preserves position/style on hide, enforces >= 1 visible, and includes "恢复默认元素".
     */
    private fun openElementsManagerPage() {
        reloadEntries()
        val mgrDialog = KeypadDialog(activity, keyConfig, prefs)
        val totalRows = entries.size + 1 // elements + "恢复默认元素" at bottom
        var focusIdx = selectedIndex.coerceIn(0, (totalRows - 1).coerceAtLeast(0))
        val rowViews = mutableListOf<LinearLayout>()
        val titleViews = mutableListOf<TextView>()
        val stateViews = mutableListOf<TextView>()
        lateinit var scroll: ScrollView

        fun refreshManager() {
            val tonalFill = ColorUtils.setAlphaComponent(accentColor, if (dark) 36 else 28)
            for (i in rowViews.indices) {
                val active = i == focusIdx
                val row = rowViews[i]
                row.isActivated = false; row.isSelected = false; row.isPressed = false
                row.background = if (active) GradientDrawable().apply { setColor(tonalFill) } else ColorDrawable(Color.TRANSPARENT)
                if (i < entries.size) {
                    val e = entries[i]
                    titleViews[i].text = e.label
                    titleViews[i].setTextColor(inkColor)
                    stateViews[i].text = if (e.visible) activity.getString(R.string.gui_s_371) else activity.getString(R.string.gui_s_370)
                    stateViews[i].setTextColor(if (e.visible) accentText else secondaryInk)
                } else {
                    titleViews[i].text = activity.getString(R.string.we_restore_defaults)
                    titleViews[i].setTextColor(accentText)
                    stateViews[i].text = ""
                }
            }
            val cur = rowViews.getOrNull(focusIdx) ?: return
            scroll.post {
                val vh = scroll.height
                if (vh <= 0) return@post
                if (cur.top < scroll.scrollY) scroll.scrollTo(0, cur.top)
                else if (cur.bottom + dp(12) > scroll.scrollY + vh) scroll.scrollTo(0, (cur.bottom + dp(12) - vh).coerceAtLeast(0))
            }
        }

        fun resetRows() {
            restoreDefaultElements()
            // A custom clock can have additional blocks. Do not leave stale menu rows.
            if (totalRows == entries.size + 1) refreshManager() else mgrDialog.dismiss()
        }

        fun activateRow(idx: Int) {
            if (idx < entries.size) {
                toggleElementVisibility(idx)
                refreshManager()
            } else {
                resetRows()
            }
        }

        mgrDialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { focusIdx = (focusIdx - 1 + totalRows) % totalRows; refreshManager(); true }
                GarahoKey.DPAD_DOWN -> { focusIdx = (focusIdx + 1) % totalRows; refreshManager(); true }
                GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT -> {
                    if (focusIdx < entries.size) activateRow(focusIdx)
                    true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { activateRow(focusIdx); true }
                GarahoKey.SOFT_LEFT_BOTTOM -> { resetRows(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { mgrDialog.dismiss(); true }
                else -> {
                    if (key.isDigit && key.digitValue in 1..9 && key.digitValue - 1 < totalRows) {
                        focusIdx = key.digitValue - 1
                        activateRow(focusIdx)
                        true
                    } else false
                }
            }
        }

        mgrDialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat MD2 header (no header-to-content divider line)
        root.addView(TextView(activity).apply {
            text = "${activity.getString(R.string.settings_v2_widget_elements_manage)} · $tileTitle"
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(inkColor)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(4))
        })
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.we_elements_hint)
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            setTextColor(secondaryInk)
            setPadding(dp(16), 0, dp(16), dp(6))
        })

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        for (i in 0 until totalRows) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = ColorDrawable(Color.TRANSPARENT)
                setOnClickListener { focusIdx = i; activateRow(i) }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            val tvTitle = TextView(activity).apply {
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                DialogFocus.stripNativeFocus(this)
            }
            val tvState = TextView(activity).apply {
                textSize = UiTypography.VALUE_SP
                typeface = FontManager.current
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, 0, 0)
                DialogFocus.stripNativeFocus(this)
            }
            row.addView(tvTitle, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tvState, LinearLayout.LayoutParams(-2, -2))
            rowViews.add(row); titleViews.add(tvTitle); stateViews.add(tvState)
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        scroll = ScrollView(activity).apply {
            clipToPadding = false
            setBackgroundColor(pageBackground)
            addView(list, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        mgrDialog.setContentView(root)
        mgrDialog.configureFullscreenWindow(surfaceColor)
        mgrDialog.bindSoftkeyBar(soft)
        val barPx = runCatching {
            val sc = SoftkeyConfig(prefs)
            val eff = OemSoftkeyBridge.effectiveEngine(activity, sc, mgrDialog.window)
            if (eff == SoftkeyBarEngine.OEM_NATIVE) OemSoftkeyBridge.systemNavBarHeightPx(activity)
            else soft.reservedHeightPx()
        }.getOrNull()?.takeIf { it > 0 } ?: dp(64)
        list.setPadding(0, dp(2), 0, barPx + dp(16))

        mgrDialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftTop = "",
                leftBottom = activity.getString(R.string.gui_s_376),
                center = activity.getString(R.string.gui_s_041),
                rightTop = "",
                rightBottom = activity.getString(R.string.gui_s_004)
            )
        )
        mgrDialog.setOnDismissListener {
            dialog.keyController.barrier()
            refreshUi()
        }
        PanelMotion.applyInstant(mgrDialog)
        refreshManager()
        mgrDialog.show()
    }

    private fun openPartFontPicker(entry: ElementEntry) {
        val labels = listOf(
            activity.getString(R.string.gui_s_359),
            activity.getString(R.string.gui_s_341),
            "Sans-serif",
            "Serif",
            "Monospace",
            activity.getString(R.string.gui_s_363)
        )
        val cur = if (isClock && liveClock != null) {
            liveClock.blocks.getOrNull(entry.clockBlockIndex)?.family ?: 0
        } else {
            prefs.getInt(zes.grh.widget.WidgetFonts.key(tileId, entry.key), 0).coerceIn(0, 5)
        }
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = "${entry.label} · ${activity.getString(R.string.gui_s_357)}",
            options = labels,
            initialIndex = cur.coerceIn(0, labels.lastIndex),
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = { dialog.keyController.barrier(); refreshUi() },
            onSelect = { idx ->
                if (isClock && liveClock != null) {
                    liveClock.blocks.getOrNull(entry.clockBlockIndex)?.let {
                        it.family = idx
                        liveClock.save(prefs)
                        liveClock.tick(System.currentTimeMillis(), true)
                    }
                } else {
                    prefs.edit().putInt(zes.grh.widget.WidgetFonts.key(tileId, entry.key), idx).apply()
                }
                onChanged()
                refreshUi()
            }
        ).show()
    }

    private fun openPartAlignPicker(entry: ElementEntry) {
        val labels = listOf(
            activity.getString(R.string.gui_s_352),
            activity.getString(R.string.gui_s_366),
            activity.getString(R.string.gui_s_343),
            activity.getString(R.string.gui_s_377)
        )
        val cur = if (isClock && liveClock != null) {
            val a = liveClock.blocks.getOrNull(entry.clockBlockIndex)?.align ?: 1
            (a + 1).coerceIn(1, 3)
        } else {
            WidgetParts.align(prefs, tileId, entry.key)
        }
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = "${entry.label} · ${activity.getString(R.string.gui_s_340)}",
            options = labels,
            initialIndex = cur.coerceIn(0, labels.lastIndex),
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = { dialog.keyController.barrier(); refreshUi() },
            onSelect = { idx ->
                if (isClock && liveClock != null) {
                    liveClock.blocks.getOrNull(entry.clockBlockIndex)?.let {
                        it.align = if (idx == 0) 1 else (idx - 1).coerceIn(0, 2)
                        liveClock.save(prefs)
                        liveClock.tick(System.currentTimeMillis(), true)
                    }
                } else {
                    prefs.edit().putInt(WidgetParts.key(tileId, entry.key, WidgetParts.ALIGN), idx).apply()
                }
                onChanged()
                refreshUi()
            }
        ).show()
    }

    private fun openPartLineSpacingPicker(entry: ElementEntry) {
        val presets = listOf(70, 85, 100, 115, 130, 150, 180)
        val cur = if (isClock && liveClock != null) {
            liveClock.blocks.getOrNull(entry.clockBlockIndex)?.leading ?: 100
        } else {
            WidgetParts.line(prefs, tileId, entry.key)
        }
        val sel = presets.indices.minByOrNull { abs(presets[it] - cur) } ?: 2
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = "${entry.label} · ${activity.getString(R.string.gui_s_367)}",
            options = presets.map { "$it%" },
            initialIndex = sel,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = { dialog.keyController.barrier(); refreshUi() },
            onSelect = { idx ->
                val chosen = presets[idx]
                if (isClock && liveClock != null) {
                    liveClock.blocks.getOrNull(entry.clockBlockIndex)?.let {
                        it.leading = chosen
                        liveClock.save(prefs)
                        liveClock.tick(System.currentTimeMillis(), true)
                    }
                } else {
                    prefs.edit().putInt(WidgetParts.key(tileId, entry.key, WidgetParts.LINE), chosen).apply()
                }
                onChanged()
                refreshUi()
            }
        ).show()
    }

    /**
     * Music caption only: stepless integer text size (30–150%, default 90%), independent of element
     * scale. Keypad-first: type the exact value, or ↑/↓ ±1% (hold accelerates); OK applies,
     * Back cancels. This keeps a long song title inside the tile by allowing any value,
     * not only coarse presets.
     */
    private fun openPartTextSizeEditor(entry: ElementEntry) {
        val initial = WidgetParts.textSize(prefs, tileId, entry.key)
        val min = WidgetParts.TEXT_SIZE_MIN
        val max = WidgetParts.TEXT_SIZE_MAX
        val maxDigits = max.toString().length
        val dlg = KeypadDialog(activity, keyConfig, prefs)
        var buffer = ""
        lateinit var valueTv: TextView
        lateinit var messageTv: TextView

        fun candidate(): Int? = buffer.toIntOrNull()
        fun render() {
            val c = candidate()
            valueTv.text = when {
                buffer.isEmpty() -> "$initial%"
                c != null && c in min..max -> "$c%"
                else -> "$buffer%"
            }
            val invalid = buffer.isNotEmpty() && (c == null || c !in min..max)
            messageTv.text = if (invalid) {
                activity.getString(R.string.settings_v2_num_dialog_invalid, min, max, "%")
            } else {
                activity.getString(R.string.settings_v2_num_dialog_range, min, max, "%")
            }
            messageTv.setTextColor(
                if (invalid) 0xFFFF6B6B.toInt()
                else ColorUtils.setAlphaComponent(inkColor, 170)
            )
        }
        fun applyValue(v: Int) {
            prefs.edit().putInt(WidgetParts.key(tileId, entry.key, WidgetParts.TEXT_SIZE), v.coerceIn(min, max)).apply()
            dlg.dismiss()
            onChanged()
            refreshUi()
        }
        fun adjust(delta: Int) {
            val base = candidate()?.takeIf { it in min..max } ?: initial.coerceIn(min, max)
            buffer = (base + delta).coerceIn(min, max).toString()
            render()
        }
        fun appendDigit(digit: Int) {
            if (buffer.length >= maxDigits) return
            buffer = (buffer + digit).trimStart('0').ifEmpty { "0" }
            render()
        }
        fun backspace() {
            if (buffer.isNotEmpty()) {
                buffer = buffer.dropLast(1)
                render()
            }
        }

        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> { adjust(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1); true }
                GarahoKey.DPAD_DOWN -> { adjust(-(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1)); true }
                GarahoKey.DPAD_LEFT -> { backspace(); true }
                else -> false
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                if (key.isDigit) { appendDigit(key.digitValue); return true }
                return when (key) {
                    GarahoKey.STAR -> { buffer = ""; render(); true }
                    GarahoKey.OK -> {
                        val c = candidate()
                        if (buffer.isEmpty()) { applyValue(initial); true }
                        else if (c != null && c in min..max) { applyValue(c); true }
                        else { render(); true }
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { dlg.dismiss(); true }
                    else -> false
                }
            }
        }

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat Settings-style page header: 22sp title on the shared 16dp keyline.
        root.addView(TextView(activity).apply {
            text = "${entry.label} · ${activity.getString(R.string.widget_parts_text_size)}"
            textSize = UiTypography.PAGE_TITLE_SP
            setTextColor(inkColor)
            typeface = UiTypography.headingFace()
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }, LinearLayout.LayoutParams(-1, -2))
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.settings_v2_num_dialog_current, "$initial%")
            textSize = UiTypography.VALUE_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 200))
            typeface = FontManager.current
            minimumHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }, LinearLayout.LayoutParams(-1, -2))
        valueTv = TextView(activity).apply {
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(accentText)
            typeface = UiTypography.headingFace()
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            setTextIsSelectable(false)
        }
        content.addView(valueTv, LinearLayout.LayoutParams(-1, -2))
        messageTv = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        content.addView(messageTv, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.settings_v2_num_dialog_hint)
            textSize = UiTypography.HINT_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 150))
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        render()
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surfaceColor)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(leftTop = "", leftBottom = "", center = activity.getString(R.string.gui_s_397),
                rightTop = "", rightBottom = activity.getString(R.string.gui_s_007))
        )
        PanelMotion.applyInstant(dlg)
        dlg.setOnDismissListener {
            dialog.keyController.barrier()
            refreshUi()
        }
        dlg.show()
    }

    private fun openMusicCoverRadiusPicker() {
        val presets = listOf(0, 6, 12, 18, 25, 35, 50)
        val cur = prefs.getInt("controls.coverRadius", FactoryDefaults.MUSIC_COVER_RADIUS_PCT).coerceIn(0, 50)
        val sel = presets.indices.minByOrNull { abs(presets[it] - cur) } ?: 2
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.settings_v2_music_cover_radius),
            options = presets.map { if (it == 0) "0% (${activity.getString(R.string.gui_s_381)})" else if (it == 50) "50% (${activity.getString(R.string.gui_s_347)})" else "$it%" },
            initialIndex = sel,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = { dialog.keyController.barrier(); refreshUi() },
            onSelect = { idx ->
                prefs.edit().putInt("controls.coverRadius", presets[idx]).apply()
                onChanged()
                refreshUi()
            }
        ).show()
    }

    private fun calendarLanguageLabel(): String {
        val tag = Languages.canonicalTag(prefs.getString(Languages.CALENDAR_KEY, "").orEmpty())
        if (tag.isEmpty()) return activity.getString(R.string.calendar_language_follow)
        return Languages.appChoices.firstOrNull { it.tag == tag }
            ?.let { zes.grh.core.Localization.languageChoiceLabel(activity, it) } ?: tag
    }

    /**
     * Calendar language override (the old touch editor's spinner): Follow app language plus every
     * [Languages.appChoices] entry. Keypad-first via [OptionPickerPopup] (D-pad / OK / Back with
     * digit shortcuts) and the existing calendar_language* strings; stores [Languages.CALENDAR_KEY].
     */
    private fun openCalendarLanguagePicker() {
        val langTags = listOf("") + Languages.tags
        val labels = listOf(activity.getString(R.string.calendar_language_follow)) +
            Languages.appChoices.map { zes.grh.core.Localization.languageChoiceLabel(activity, it) }
        val current = Languages.canonicalTag(prefs.getString(Languages.CALENDAR_KEY, "").orEmpty())
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.calendar_language),
            options = labels,
            initialIndex = langTags.indexOf(current).coerceAtLeast(0),
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            onDismiss = { dialog.keyController.barrier(); refreshUi() },
            onSelect = { idx ->
                prefs.edit().putString(Languages.CALENDAR_KEY, langTags.getOrElse(idx) { "" }).apply()
                onChanged()
                refreshUi()
            }
        ).show()
    }

    /**
     * Keypad-first tap-target chooser backed by [WidgetTargets]: automatic recommendation,
     * explicit "No action", then every installed app. Rows reuse the existing widget_studio_open_*
     * strings; D-pad/OK/Back and 1–9 shortcuts come from [ContextMenuDialog].
     */
    private fun openOpenAppChooser() {
        val h = home ?: return
        val raw = WidgetTargets.stored(prefs, tileId)
        val chooser = ContextMenuDialog(
            activity, keyConfig,
            activity.getString(R.string.widget_studio_chooser_title, tileTitle),
            null, surfaceColor, inkColor, accentColor
        ) {
            dialog.keyController.barrier()
            refreshUi()
        }
        chooser.addChoice(WidgetTargets.autoSummary(h, tileId), raw.isEmpty()) {
            pickOpenApp(h, "")
        }
        chooser.addChoice(
            activity.getString(R.string.widget_studio_open_none),
            raw == WidgetTargets.NONE
        ) { pickOpenApp(h, WidgetTargets.NONE) }
        val apps = h.model.installed.values.sortedBy { it.name.lowercase() }
        if (apps.isEmpty()) {
            // Informational row only — automatic and "No action" above are still selectable.
            chooser.add(activity.getString(R.string.widget_studio_no_apps)) {}
        } else {
            for (app in apps) {
                val value = app.component.flattenToString()
                chooser.addChoice(app.name, raw == value) {
                    pickOpenApp(h, value)
                }
            }
        }
        chooser.show()
    }

    private fun pickOpenApp(h: Home, value: String) {
        WidgetTargets.set(prefs, tileId, value)
        h.prepare()
        h.changed()
        h.board.invalidate()
        refreshUi()
    }

    /**
     * Whole-widget [WidgetTune] transform (content scale and dp offsets) — the old touch editor's
     * "Whole widget" sliders as exact keypad numeric rows. Values apply live through
     * [Home.applyWidgetTune] and persist to the same WidgetTune prefs keys.
     */
    private fun openWholeWidgetTuneMenu() {
        val h = home ?: return
        val menu = ContextMenuDialog(
            activity, keyConfig, activity.getString(R.string.wle_whole), null,
            surfaceColor, inkColor, accentColor
        ) {
            dialog.keyController.barrier()
            refreshUi()
        }
        menu.add("${activity.getString(R.string.widget_studio_scale)}: ${WidgetTune.scale(prefs, tileId)}%") {
            openKeypadIntegerEditor(
                activity.getString(R.string.widget_studio_scale),
                WidgetTune.scale(prefs, tileId),
                WidgetTune.SCALE_MIN, WidgetTune.SCALE_MAX, "%"
            ) { v ->
                prefs.edit().putInt(WidgetTune.scaleKey(tileId), v).apply()
                h.applyWidgetTune()
            }
        }
        menu.add("${activity.getString(R.string.widget_studio_dx)}: ${WidgetTune.dx(prefs, tileId)} dp") {
            openKeypadIntegerEditor(
                activity.getString(R.string.widget_studio_dx),
                WidgetTune.dx(prefs, tileId),
                WidgetTune.OFFSET_MIN, WidgetTune.OFFSET_MAX, " dp"
            ) { v ->
                prefs.edit().putInt(WidgetTune.dxKey(tileId), v).apply()
                h.applyWidgetTune()
            }
        }
        menu.add("${activity.getString(R.string.widget_studio_dy)}: ${WidgetTune.dy(prefs, tileId)} dp") {
            openKeypadIntegerEditor(
                activity.getString(R.string.widget_studio_dy),
                WidgetTune.dy(prefs, tileId),
                WidgetTune.OFFSET_MIN, WidgetTune.OFFSET_MAX, " dp"
            ) { v ->
                prefs.edit().putInt(WidgetTune.dyKey(tileId), v).apply()
                h.applyWidgetTune()
            }
        }
        menu.show()
    }

    /**
     * Keypad-first exact integer editor used by the whole-widget transform and padding rows.
     * Digits append, ↑/↓ step ±1 (hold accelerates), ← backspace, * clear, # flips the sign,
     * OK applies and Back cancels. Reuses the shared settings_v2_num_dialog_* strings.
     */
    private fun openKeypadIntegerEditor(
        label: String,
        initial: Int,
        min: Int,
        max: Int,
        unit: String,
        onApply: (Int) -> Unit
    ) {
        val maxDigits = maxOf(abs(min), abs(max)).toString().length.coerceAtLeast(1)
        val dlg = KeypadDialog(activity, keyConfig, prefs)
        var buffer = ""
        var negative = false
        lateinit var valueTv: TextView
        lateinit var messageTv: TextView

        fun candidate(): Int? = buffer.toIntOrNull()?.let { if (negative) -it else it }
        fun render() {
            val c = candidate()
            valueTv.text = when {
                buffer.isEmpty() && !negative -> "$initial$unit"
                c != null && c in min..max -> "$c$unit"
                else -> "${if (negative) "-" else ""}$buffer$unit"
            }
            val invalid = buffer.isNotEmpty() && (c == null || c !in min..max)
            messageTv.text = if (invalid) {
                activity.getString(R.string.settings_v2_num_dialog_invalid, min, max, unit)
            } else {
                activity.getString(R.string.settings_v2_num_dialog_range, min, max, unit)
            }
            messageTv.setTextColor(
                if (invalid) 0xFFFF6B6B.toInt()
                else ColorUtils.setAlphaComponent(inkColor, 170)
            )
        }
        fun applyValue(v: Int) {
            onApply(v.coerceIn(min, max))
            dlg.dismiss()
            onChanged()
            refreshUi()
        }
        fun adjust(delta: Int) {
            val base = candidate()?.takeIf { it in min..max } ?: initial.coerceIn(min, max)
            val next = (base + delta).coerceIn(min, max)
            negative = next < 0
            buffer = abs(next).toString()
            render()
        }
        fun appendDigit(digit: Int) {
            if (buffer.length >= maxDigits) return
            buffer = (buffer + digit).trimStart('0').ifEmpty { "0" }
            render()
        }
        fun backspace() {
            if (buffer.isEmpty()) return
            buffer = buffer.dropLast(1)
            if (buffer.isEmpty()) negative = false
            render()
        }
        fun toggleSign() {
            negative = !negative
            render()
        }

        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP -> {
                    adjust(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1); true
                }
                GarahoKey.DPAD_DOWN -> {
                    adjust(-(if (repeatCount >= 6) 5 else if (repeatCount >= 3) 2 else 1)); true
                }
                GarahoKey.DPAD_LEFT -> { backspace(); true }
                else -> false
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                if (key.isDigit) { appendDigit(key.digitValue); return true }
                return when (key) {
                    GarahoKey.STAR -> { buffer = ""; negative = false; render(); true }
                    GarahoKey.POUND -> { toggleSign(); true }
                    GarahoKey.OK -> {
                        val c = candidate()
                        when {
                            buffer.isEmpty() -> { applyValue(initial); true }
                            c != null && c in min..max -> { applyValue(c); true }
                            else -> { render(); true }
                        }
                    }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> {
                        dlg.dismiss(); true
                    }
                    else -> false
                }
            }
        }

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat Settings-style page header: 22sp title on the shared 16dp keyline.
        root.addView(TextView(activity).apply {
            text = label
            textSize = UiTypography.PAGE_TITLE_SP
            setTextColor(inkColor)
            typeface = UiTypography.headingFace()
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(4))
        }, LinearLayout.LayoutParams(-1, -2))
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.settings_v2_num_dialog_current, "$initial$unit")
            textSize = UiTypography.VALUE_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 200))
            typeface = FontManager.current
            minimumHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(6))
        }, LinearLayout.LayoutParams(-1, -2))
        valueTv = TextView(activity).apply {
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(accentText)
            typeface = UiTypography.headingFace()
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(6), dp(16), dp(6))
            setTextIsSelectable(false)
        }
        content.addView(valueTv, LinearLayout.LayoutParams(-1, -2))
        messageTv = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        content.addView(messageTv, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(activity).apply {
            text = activity.getString(R.string.settings_v2_num_dialog_hint)
            textSize = UiTypography.HINT_SP
            setTextColor(ColorUtils.setAlphaComponent(inkColor, 150))
            typeface = FontManager.current
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        render()
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surfaceColor)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(
            SoftkeyScene.MENU,
            SoftkeyLabels(
                leftTop = "", leftBottom = "",
                center = activity.getString(R.string.gui_s_397),
                rightTop = "", rightBottom = activity.getString(R.string.gui_s_007)
            )
        )
        PanelMotion.applyInstant(dlg)
        dlg.setOnDismissListener {
            dialog.keyController.barrier()
            refreshUi()
        }
        dlg.show()
    }

    /**
     * Keypad-first inner padding for the current widget: independent or follow another widget,
     * then the four 0–80 dp edges as exact numeric rows. Mirrors [WidgetSpacing] / the old
     * "Inner padding…" touch panel without a slider or Spinner focus trap.
     */
    private fun openWidgetPaddingMenu() {
        val h = home ?: return
        val menu = ContextMenuDialog(
            activity, keyConfig,
            "$tileTitle · ${activity.getString(R.string.widget_padding_title)}", null,
            surfaceColor, inkColor, accentColor
        ) {
            dialog.keyController.barrier()
            refreshUi()
        }
        val follow = prefs.getString(WidgetSpacing.followKey(tileId), "").orEmpty()
            .takeIf { it in WidgetSpacing.IDS && it != tileId }.orEmpty()
        menu.addChoice(
            activity.getString(R.string.widget_padding_independent),
            follow.isEmpty()
        ) {
            prefs.edit().putString(WidgetSpacing.followKey(tileId), "").apply()
            h.applyWidgetPadding()
            onChanged()
            openWidgetPaddingMenu()
        }
        for (other in WidgetSpacing.IDS) if (other != tileId) {
            menu.addChoice(
                activity.getString(R.string.widget_padding_follow, activity.getString(h.title(other))),
                follow == other
            ) {
                prefs.edit().putString(WidgetSpacing.followKey(tileId), other).apply()
                h.applyWidgetPadding()
                onChanged()
                openWidgetPaddingMenu()
            }
        }
        if (follow.isEmpty()) {
            val edgeLabels = intArrayOf(R.string.z_left, R.string.z_top, R.string.z_right, R.string.z_bottom)
            WidgetSpacing.EDGES.forEachIndexed { index, edge ->
                val cur = prefs.getInt(WidgetSpacing.key(tileId, edge), WidgetSpacing.DEFAULT_DP)
                    .coerceIn(0, WidgetSpacing.MAX_DP)
                menu.add("${activity.getString(edgeLabels[index])}: $cur dp") {
                    openKeypadIntegerEditor(
                        activity.getString(edgeLabels[index]),
                        cur, 0, WidgetSpacing.MAX_DP, " dp"
                    ) { v ->
                        prefs.edit().putInt(WidgetSpacing.key(tileId, edge), v).apply()
                        h.applyWidgetPadding()
                    }
                }
            }
        } else {
            menu.add(
                activity.getString(
                    R.string.widget_padding_following,
                    activity.getString(h.title(follow))
                )
            ) { openWidgetPaddingMenu() }
        }
        menu.show()
    }

    /**
     * Keypad-first tile size chooser for the current built-in tile. Applies the same resize path
     * as the Home options menu, then reopens the editor at the new span so its preview matches.
     */
    private fun openTileSizeMenu() {
        val h = home ?: return
        val onBoard = h.model.layout.spans.firstOrNull { it.tile.id == tileId } ?: return
        val tile = onBoard.tile
        val menu = ContextMenuDialog(
            activity, keyConfig,
            "${activity.getString(R.string.widget_studio_size)} · $tileTitle", null,
            surfaceColor, inkColor, accentColor
        ) {
            dialog.keyController.barrier()
            refreshUi()
        }
        for ((w, hh) in tile.sizes()) {
            val selected = w == tileSpanW && hh == tileSpanH
            menu.addChoice("$w × $hh", selected) {
                if (h.locked) {
                    h.toast(R.string.z_locked)
                } else {
                    dialog.dismiss()
                    h.applyTileSize(tile, w, hh)
                    val nextSpan = h.model.layout.spans.firstOrNull { it.tile.id == tileId }
                    if (nextSpan != null) h.garaho.openKeypadSubGridEditor(nextSpan)
                }
            }
        }
        menu.show()
    }

    /**
     * Resets every per-element override for the selected element (old touch editor's
     * "Reset this element"): visibility, offsets, scale, alignment, line spacing and text size.
     */
    private fun resetCurrentElement() {
        val entry = currentEntry() ?: return
        if (!isWidgetParts) return
        val e = prefs.edit()
        for (field in listOf(
            WidgetParts.VISIBLE, WidgetParts.DX, WidgetParts.DY, WidgetParts.DX_FINE,
            WidgetParts.DY_FINE, WidgetParts.SCALE, WidgetParts.ALIGN, WidgetParts.LINE,
            WidgetParts.TEXT_SIZE
        )) e.remove(WidgetParts.key(tileId, entry.key, field))
        e.apply()
        grabbed = false
        resizing = false
        reloadEntries()
        onChanged()
        refreshUi()
        Toast.makeText(activity, R.string.widget_parts_reset_done, Toast.LENGTH_SHORT).show()
    }

    /** Resets all element overrides plus the whole-widget WidgetTune transform for this widget. */
    private fun resetWidgetLayout() {
        if (!isWidgetParts) return
        SubGridWidgetModel.restoreDefaultParts(prefs, tileId, oneByOne)
        prefs.edit()
            .remove(WidgetTune.scaleKey(tileId))
            .remove(WidgetTune.dxKey(tileId))
            .remove(WidgetTune.dyKey(tileId))
            .apply()
        home?.applyWidgetTune()
        grabbed = false
        resizing = false
        reloadEntries()
        onChanged()
        refreshUi()
        Toast.makeText(activity, R.string.wle_reset_done, Toast.LENGTH_SHORT).show()
    }

    private fun openToolsMenu() {
        val menu = ContextMenuDialog(
            activity, keyConfig, activity.getString(R.string.gui_s_365), null,
            surfaceColor, inkColor, accentColor
        ) {
            dialog.keyController.barrier()
            refreshUi()
        }
        menu.add(activity.getString(R.string.settings_v2_widget_elements_manage)) { openElementsManagerPage() }
        val modeLabel = activity.getString(
            if (steplessMode) R.string.settings_v2_subgrid_stepless else R.string.settings_v2_subgrid_snap4x
        )
        menu.add("${activity.getString(R.string.gui_s_374)}: $modeLabel (#)") { toggleSteplessMode() }
        val curEntry = currentEntry()
        if (curEntry != null && (isWidgetParts || isClock)) {
            menu.add("${curEntry.label} · ${activity.getString(R.string.gui_s_357)}") { openPartFontPicker(curEntry) }
            menu.add("${curEntry.label} · ${activity.getString(R.string.gui_s_356)}") { openPartAlignPicker(curEntry) }
            menu.add("${curEntry.label} · ${activity.getString(R.string.gui_s_368)}") { openPartLineSpacingPicker(curEntry) }
        }
        if (tileId == "music" && curEntry?.key == "caption") {
            val curText = WidgetParts.textSize(prefs, tileId, curEntry.key)
            menu.add("${curEntry.label} · ${activity.getString(R.string.widget_parts_text_size)} ($curText%)") {
                openPartTextSizeEditor(curEntry)
            }
        }
        if (tileId == "music") {
            val curR = prefs.getInt("controls.coverRadius", FactoryDefaults.MUSIC_COVER_RADIUS_PCT).coerceIn(0, 50)
            menu.add("${activity.getString(R.string.settings_v2_music_cover_radius)} ($curR%)") {
                openMusicCoverRadiusPicker()
            }
        }
        if (tileId == "calendar") {
            menu.add(
                "${activity.getString(R.string.calendar_language)}: ${calendarLanguageLabel()}"
            ) { openCalendarLanguagePicker() }
        }
        if (isBuiltIn && home != null) {
            // Content / buttons / switches (the old touch editor's "Content" button).
            when (tileId) {
                "calendar" -> menu.add(activity.getString(R.string.widget_calendar)) {
                    dialog.dismiss()
                    home.widgets.calendarSettings()
                }
                "alarm" -> menu.add(activity.getString(R.string.alarm_style)) {
                    dialog.dismiss()
                    home.widgets.alarmSettings()
                }
                "controls" -> menu.add(activity.getString(R.string.ctrl_settings)) {
                    dialog.dismiss()
                    home.controls.settings()
                }
            }
            menu.add(
                "${activity.getString(R.string.widget_studio_open_app)} · ${WidgetTargets.describe(home, tileId)}"
            ) { openOpenAppChooser() }
            if (hasTileOnBoard) {
                menu.add(
                    "${activity.getString(R.string.widget_studio_size)}  ·  $tileSpanW × $tileSpanH"
                ) { openTileSizeMenu() }
            }
            menu.add(activity.getString(R.string.widget_padding_title)) { openWidgetPaddingMenu() }
            menu.add(activity.getString(R.string.wle_whole)) { openWholeWidgetTuneMenu() }
        }
        menu.add(activity.getString(R.string.gui_s_345)) { alignSelected(centerX = true, centerY = false) }
        menu.add(activity.getString(R.string.gui_s_346)) { alignSelected(centerX = false, centerY = true) }
        menu.add(activity.getString(R.string.gui_s_344)) { alignSelected(centerX = true, centerY = true) }
        menu.add(activity.getString(R.string.gui_s_384)) {
            resizing = !resizing; if (resizing) grabbed = false; refreshUi()
        }
        if (isClock && home != null) {
            menu.add(activity.getString(R.string.gui_s_339)) {
                dialog.dismiss()
                home.widgets.editClock(tileSpanW, tileSpanH)
            }
        }
        if (isWeather && home != null) {
            menu.add(activity.getString(R.string.gui_s_350)) {
                dialog.dismiss()
                home.weather.settings()
            }
            menu.add(activity.getString(R.string.wx_refresh_now)) {
                dialog.dismiss()
                home.weather.refreshNow()
                onChanged()
            }
        }
        if (isWidgetParts && curEntry != null) {
            menu.add(activity.getString(R.string.widget_parts_reset)) { resetCurrentElement() }
            menu.add(activity.getString(R.string.wle_reset_layout)) { resetWidgetLayout() }
        }
        menu.add(activity.getString(R.string.we_restore_defaults)) { restoreDefaultElements() }
        menu.show()
    }

    private fun refreshUi() {
        val cur = currentEntry()
        val visCount = visibleIndices().size
        val precTag = if (steplessMode) {
            activity.getString(R.string.settings_v2_subgrid_stepless)
        } else {
            activity.getString(R.string.settings_v2_subgrid_snap4x)
        }
        val modeTxt = when {
            resizing -> activity.getString(R.string.gui_s_375)
            grabbed -> activity.getString(R.string.gui_s_369)
            else -> activity.getString(R.string.gui_s_378)
        }
        val detail = if (cur != null) {
            val scaleStr = when {
                isClock && liveClock != null -> {
                    val b = liveClock.blocks.getOrNull(cur.clockBlockIndex)
                    if (b != null) String.format(locale, "%d (%.2f, %.2f)", b.size, b.x + b.fineX / 100f, b.y + b.fineY / 100f) else ""
                }
                isWidgetParts -> {
                    val dx = WidgetParts.dxPercent(prefs, tileId, cur.key)
                    val dy = WidgetParts.dyPercent(prefs, tileId, cur.key)
                    val sc = WidgetParts.scale(prefs, tileId, cur.key)
                    val base = String.format(locale, "↔ %.2f%%  ↕ %.2f%% · %d%%", dx, dy, sc)
                    if (tileId == "music" && cur.key == "caption") {
                        base + String.format(locale, " · %s %d%%", activity.getString(R.string.widget_parts_text_size),
                            WidgetParts.textSize(prefs, tileId, cur.key))
                    } else base
                }
                else -> {
                    val base = SubGridWidgetModel.subGridBaseKey(tileId, tileSpanW, tileSpanH, cur.key)
                    val dx = if (prefs.contains("$base.dxFine")) prefs.getInt("$base.dxFine", 0) / 100f else prefs.getInt("$base.dx", 0).toFloat()
                    val dy = if (prefs.contains("$base.dyFine")) prefs.getInt("$base.dyFine", 0) / 100f else prefs.getInt("$base.dy", 0).toFloat()
                    String.format(locale, "↔ %.2f%%  ↕ %.2f%% · %d%%", dx, dy, prefs.getInt("$base.scale", 100))
                }
            }
            "${cur.label} ($visCount/${entries.size})  [$precTag]  $scaleStr\n$modeTxt"
        } else {
            "[$precTag]  $modeTxt"
        }
        statusTv.text = detail
        canvasView.invalidate()
        dialog.syncSoftkeys(
            SoftkeyScene.EDITOR,
            SoftkeyLabels(
                leftTop = activity.getString(R.string.gui_s_358),
                leftBottom = activity.getString(R.string.gui_s_385),
                center = when {
                    resizing -> activity.getString(R.string.gui_s_354)
                    grabbed -> activity.getString(R.string.gui_s_373)
                    else -> activity.getString(R.string.gui_s_361)
                },
                rightTop = if (resizing) activity.getString(R.string.gui_s_355) else activity.getString(R.string.gui_s_380),
                rightBottom = if (grabbed || resizing) activity.getString(R.string.gui_s_342) else activity.getString(R.string.gui_s_004)
            )
        )
    }

    fun show() {
        reloadEntries()
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat MD2 header — no header-to-content divider line.
        root.addView(TextView(activity).apply {
            text = "$tileTitle  (${tileSpanW}×${tileSpanH} · ${fineSubCols}×${fineSubRows})"
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(inkColor)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(12), dp(16), dp(4))
        })
        statusTv = TextView(activity).apply {
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            setTextColor(secondaryInk)
            setPadding(dp(16), 0, dp(16), dp(8))
            setLineSpacing(0f, 1.15f)
        }
        root.addView(statusTv)

        canvasView = SubGridCanvasView()
        root.addView(canvasView, LinearLayout.LayoutParams(-1, 0, 1f))

        val soft = SoftkeyBarView(activity, prefs).apply {
            translucentBackdrop = followHome
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.bindSoftkeyBar(soft)
        refreshUi()
        PanelMotion.applyInstant(dialog)
        dialog.show()
    }

    private class RecordedAnchor {
        var recorded = false
        var cx = 0f
        var cy = 0f
        var pxW = 0f
        var pxH = 0f
    }

    /**
     * Zero-allocation WYSIWYG canvas rendering the actual live widget + subtle sub-grid +
     * crisp selection outline strictly around the active element.
     */
    private inner class SubGridCanvasView : View(activity) {
        private val tileRect = RectF()
        private val clipPath = Path()
        private val selRect = RectF()
        private val badgeRect = RectF()
        private val projection = Matrix()
        private val mapPts = FloatArray(8)
        private val initialInverse = Matrix()
        private val clockProjection = Matrix()
        private val clockBounds = RectF()
        private val source = home?.board?.visibleRect(tileId)?.takeUnless { it.isEmpty }?.apply {
            offsetTo(0f, 0f)
        }
        private val previewContent: ((Canvas, Float, Float) -> Unit)? = when {
            liveClock != null -> { canvas, w, h ->
                @Suppress("DEPRECATION")
                canvas.getMatrix(clockProjection)
                clockProjection.postConcat(initialInverse)
                liveClock.draw(canvas, w, h, home?.ink ?: inkColor, home?.accent ?: accentColor, FontManager.current)
            }
            weatherRenderer != null -> { canvas, w, h ->
                weatherRenderer.draw(canvas, w, h, home?.ink ?: inkColor, home?.accent ?: accentColor,
                    FontManager.current, expanded = tileSpanH == 4, oneByOne = oneByOne)
            }
            else -> null
        }
        private val clockTick = object : Runnable {
            override fun run() {
                if (!isAttachedToWindow || liveClock == null) return
                val now = System.currentTimeMillis()
                liveClock.tick(now, false)
                invalidate()
                postDelayed(this, 1000L - now % 1000L)
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (liveClock != null) post(clockTick)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(clockTick)
            super.onDetachedFromWindow()
        }

        private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val selFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val selShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val selStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val selDashEffect = DashPathEffect(floatArrayOf(6f * d, 4f * d), 0f)
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val badgeTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textLocale = Localization.textLocale(activity)
            textSize = UiTypography.CAPTION_SP * d
            typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        private val fallbackTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textLocale = Localization.textLocale(activity)
            textAlign = Paint.Align.CENTER
            typeface = FontManager.current
        }

        // Pre-allocated anchor slots per part (zero allocation in onDraw!)
        private val anchorSlots = HashMap<String, RecordedAnchor>().apply {
            for (spec in SubGridWidgetModel.specsFor(tileId)) put(spec.key, RecordedAnchor())
        }

        @Suppress("DEPRECATION")
        private val partRecorder = WidgetParts.Recorder { c, widget, part, anchorX, anchorY, w, h, _ ->
            if (widget != tileId) return@Recorder
            val slot = anchorSlots[part] ?: return@Recorder
            if (slot.recorded) return@Recorder
            mapPts[0] = anchorX; mapPts[1] = anchorY
            mapPts[2] = 0f; mapPts[3] = 0f
            mapPts[4] = w; mapPts[5] = 0f
            mapPts[6] = 0f; mapPts[7] = h
            c.getMatrix(projection)
            projection.postConcat(initialInverse)
            projection.mapPoints(mapPts)
            slot.cx = mapPts[0]
            slot.cy = mapPts[1]
            slot.pxW = abs(mapPts[4] - mapPts[2]).coerceAtLeast(1f)
            slot.pxH = abs(mapPts[7] - mapPts[3]).coerceAtLeast(1f)
            slot.recorded = true
        }

        override fun onDraw(c: Canvas) {
            super.onDraw(c)
            if (width <= 0 || height <= 0) return

            // Fit tile aspect ratio cleanly inside the editor viewport (leaving space above softkey bar)
            val padH = dp(16).toFloat()
            val padV = dp(12).toFloat()
            val availW = (width - padH * 2f).coerceAtLeast(40f)
            val availH = (height - padV * 2f).coerceAtLeast(40f)
            val aspect = if (source != null) source.width() / source.height()
                else tileSpanW.toFloat() / tileSpanH.coerceAtLeast(1).toFloat()
            var tw = availW
            var th = tw / aspect
            if (th > availH) { th = availH; tw = th * aspect }
            if (tw < 16f || th < 16f) return
            val left = (width - tw) * 0.5f
            val top = (height - th) * 0.5f
            tileRect.set(left, top, left + tw, top + th)

            // Reset recorded anchors
            for (slot in anchorSlots.values) slot.recorded = false

            // 1. Render actual live tile backdrop + live widget content
            val tileInk = home?.ink ?: inkColor
            val renderRect = source ?: tileRect
            val scale = tw / renderRect.width()
            val tileRadius = min((home?.visuals?.radius ?: dp(8).toFloat()) * scale, min(tw, th) / 2)
            val saveTile = c.save()
            @Suppress("DEPRECATION")
            c.getMatrix(projection)
            if (!projection.invert(initialInverse)) initialInverse.reset()

            // Render once at the actual Home dimensions, including fixed dp padding, corner
            // radius, whole-widget tuning and the configured background alpha, then enlarge.
            val oldRec = WidgetParts.recorder
            WidgetParts.recorder = partRecorder
            val drawState = c.save()
            try {
                if (source != null) {
                    c.translate(left, top)
                    c.scale(scale, scale)
                }
                if (home != null && tileSpan != null) {
                    home.paintTile(c, tileSpan, renderRect, false, ignoreMotion = true, previewContent = previewContent)
                } else {
                    cardBgPaint.color = if (dark) 0xFF1F2229.toInt() else 0xFFF2F4F8.toInt()
                    c.drawRoundRect(renderRect, tileRadius / scale, tileRadius / scale, cardBgPaint)
                    c.translate(renderRect.left, renderRect.top)
                    if (previewContent != null) previewContent.invoke(c, renderRect.width(), renderRect.height())
                    else {
                        fallbackTxtPaint.color = tileInk
                        fallbackTxtPaint.textSize = min(renderRect.width(), renderRect.height()) * 0.18f
                        c.drawText(tileTitle, renderRect.width()/2, renderRect.height()/2, fallbackTxtPaint)
                    }
                }
            } finally {
                c.restoreToCount(drawState)
                WidgetParts.recorder = oldRec
            }
            clipPath.rewind()
            clipPath.addRoundRect(tileRect, tileRadius, tileRadius, Path.Direction.CW)
            c.clipPath(clipPath)

            // 2. Subtle sub-grid overlay (hidden in stepless mode so free-placement feels crisp) + center axes
            if (!steplessMode) {
                val cw = tw / subCols.toFloat()
                val ch = th / subRows.toFloat()
                gridPaint.strokeWidth = max(1f, 0.5f * d)
                gridPaint.color = ColorUtils.setAlphaComponent(tileInk, 28)
                val stepC = if (subCols > 16) 2 else 1
                val stepR = if (subRows > 16) 2 else 1
                var col = stepC
                while (col < subCols) {
                    val x = left + col * cw
                    c.drawLine(x, top, x, top + th, gridPaint)
                    col += stepC
                }
                var row = stepR
                while (row < subRows) {
                    val y = top + row * ch
                    c.drawLine(left, y, left + tw, y, gridPaint)
                    row += stepR
                }
            }
            val isLightGreyTheme = home?.visuals?.lightGrey == true ||
                zes.grh.core.theme.ThemePolarity.homeMode(prefs) == zes.grh.core.theme.ThemePolarity.LIGHT_GREY
            val selBaseColor = if (isLightGreyTheme) 0xFFDCE3E8.toInt() else accentText
            val selGrabColor = if (isLightGreyTheme) 0xFFEEF3F6.toInt() else accentText
            axisPaint.strokeWidth = 1f * d
            axisPaint.color = ColorUtils.setAlphaComponent(selBaseColor, if (isLightGreyTheme) 84 else 76)
            c.drawLine(tileRect.centerX(), top, tileRect.centerX(), top + th, axisPaint)
            c.drawLine(left, tileRect.centerY(), left + tw, tileRect.centerY(), axisPaint)

            // 3. Crisp selection outline strictly around the currently selected element.
            //    In Light Grey theme, uses a crisp Light Grey (`#DCE3E8`) dashed stroke with a
            //    subtle dark-slate under-edge so it never renders brown and stays unmistakably clear.
            val active = currentEntry()
            if (active != null && active.visible) {
                computeSelectionRect(active, selRect)
                val outlineColor = if (grabbed || resizing) selGrabColor else ColorUtils.setAlphaComponent(selBaseColor, if (isLightGreyTheme) 238 else 220)
                selFillPaint.color = ColorUtils.setAlphaComponent(selBaseColor, if (grabbed || resizing) 38 else 22)
                c.drawRoundRect(selRect, dp(4).toFloat(), dp(4).toFloat(), selFillPaint)

                val strokeW = (if (grabbed || resizing) 2.2f else 1.6f) * d
                val effect = if (grabbed || resizing) null else selDashEffect
                if (isLightGreyTheme) {
                    selShadowPaint.color = 0x6620272C
                    selShadowPaint.strokeWidth = strokeW + 1.2f * d
                    selShadowPaint.pathEffect = effect
                    c.drawRoundRect(selRect, dp(4).toFloat(), dp(4).toFloat(), selShadowPaint)
                    selShadowPaint.pathEffect = null
                }
                selStrokePaint.color = outlineColor
                selStrokePaint.strokeWidth = strokeW
                selStrokePaint.pathEffect = effect
                c.drawRoundRect(selRect, dp(4).toFloat(), dp(4).toFloat(), selStrokePaint)
                selStrokePaint.pathEffect = null

                if (grabbed || resizing) {
                    handlePaint.color = outlineColor
                    val hr = 3.2f * d
                    c.drawCircle(selRect.left, selRect.top, hr, handlePaint)
                    c.drawCircle(selRect.right, selRect.top, hr, handlePaint)
                    c.drawCircle(selRect.left, selRect.bottom, hr, handlePaint)
                    c.drawCircle(selRect.right, selRect.bottom, hr, handlePaint)
                }

                // Compact localized element tag near the selection box
                val tag = active.label
                val tagEnd = badgeTxtPaint.breakText(tag, true, (tw - 16f * d).coerceAtLeast(0f), null)
                val tagW = badgeTxtPaint.measureText(tag, 0, tagEnd)
                val padX = 5f * d
                val tagH = 16f * d
                val bx = selRect.left.coerceIn(left + 3f * d, max(left + 3f * d, tileRect.right - tagW - padX * 2f - 3f * d))
                var by = selRect.top - tagH - 3f * d
                if (by < top + 3f * d) by = min(tileRect.bottom - tagH - 3f * d, selRect.bottom + 3f * d)
                badgeRect.set(bx, by, bx + tagW + padX * 2f, by + tagH)
                badgeBgPaint.color = if (isLightGreyTheme) selBaseColor else outlineColor
                c.drawRoundRect(badgeRect, 4f * d, 4f * d, badgeBgPaint)
                badgeTxtPaint.color = if (isLightGreyTheme) 0xFF1F272B.toInt() else DialogFocus.contentOn(outlineColor, Color.WHITE)
                val baseline = badgeRect.centerY() - (badgeTxtPaint.ascent() + badgeTxtPaint.descent()) * 0.5f
                c.drawText(tag, 0, tagEnd, badgeRect.left + padX, baseline, badgeTxtPaint)
            }

            c.restoreToCount(saveTile)

            // Crisp outer tile border
            borderPaint.color = ColorUtils.setAlphaComponent(selBaseColor, if (isLightGreyTheme) 145 else 120)
            borderPaint.strokeWidth = 1.2f * d
            c.drawRoundRect(tileRect, tileRadius, tileRadius, borderPaint)
        }

        private fun computeSelectionRect(entry: ElementEntry, out: RectF) {
            val tw = tileRect.width()
            val th = tileRect.height()
            // 1. Real Clock Block bounds (exact pixel rect of the live time/date/battery block)
            if (isClock && liveClock != null) {
                val b = liveClock.blocks.getOrNull(entry.clockBlockIndex)
                if (b != null && !b.bounds.isEmpty) {
                    val pad = 4f * d
                    clockProjection.mapRect(clockBounds, b.bounds)
                    out.set(
                        (clockBounds.left - pad).coerceIn(tileRect.left + 2f, tileRect.right - 8f),
                        (clockBounds.top - pad).coerceIn(tileRect.top + 2f, tileRect.bottom - 8f),
                        (clockBounds.right + pad).coerceIn(tileRect.left + 8f, tileRect.right - 2f),
                        (clockBounds.bottom + pad).coerceIn(tileRect.top + 8f, tileRect.bottom - 2f)
                    )
                    return
                }
            }
            // 2. Real recorded WidgetParts anchor + current dx/dy/scale
            val spec = SubGridWidgetModel.specOf(tileId, entry.key)
            val bw = (spec?.boxWFrac ?: 0.30f) * tw
            val bh = (spec?.boxHFrac ?: 0.24f) * th
            val slot = anchorSlots[entry.key]
            val scale = if (isWidgetParts) WidgetParts.scale(prefs, tileId, entry.key) / 100f else 1f
            val cx: Float
            val cy: Float
            if (slot != null && slot.recorded) {
                val dx = WidgetParts.dxPercent(prefs, tileId, entry.key) / 100f * slot.pxW
                val dy = WidgetParts.dyPercent(prefs, tileId, entry.key) / 100f * slot.pxH
                cx = slot.cx + dx
                cy = slot.cy + dy
            } else {
                // Non-overlapping fallback anchor from SubGridWidgetModel
                val fx = spec?.defaultXFrac ?: 0.5f
                val fy = spec?.defaultYFrac ?: 0.5f
                val dx = if (isWidgetParts) WidgetParts.dxPercent(prefs, tileId, entry.key) / 100f * tw else 0f
                val dy = if (isWidgetParts) WidgetParts.dyPercent(prefs, tileId, entry.key) / 100f * th else 0f
                cx = tileRect.left + tw * fx + dx
                cy = tileRect.top + th * fy + dy
            }
            val halfW = max(bw * scale * 0.5f, 14f * d).coerceAtMost(tw * 0.48f)
            val halfH = max(bh * scale * 0.5f, 10f * d).coerceAtMost(th * 0.48f)
            out.set(
                (cx - halfW).coerceIn(tileRect.left + 2f, tileRect.right - 12f),
                (cy - halfH).coerceIn(tileRect.top + 2f, tileRect.bottom - 12f),
                (cx + halfW).coerceIn(tileRect.left + 12f, tileRect.right - 2f),
                (cy + halfH).coerceIn(tileRect.top + 12f, tileRect.bottom - 2f)
            )
        }
    }
}
