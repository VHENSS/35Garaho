package zes.grh.garaho

import zes.grh.R

import android.app.Activity
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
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
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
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
import zes.grh.widget.WidgetKeypadNumberDialog
import zes.grh.widget.clock.ClockDialogStyle
import kotlin.math.roundToInt

/**
 * Keypad-Native Color Editor with Quick-Select Default & MD2 Presets + RGB + Alpha + Hex.
 *
 * Used globally across ALL color settings in 35Garaho (Accent, Solid Wallpaper, Drawer Backdrop,
 * Focus Color, Softkey Color, Motion Mask, Lock Screen, Clock Block, Visual Editor):
 * - Row 0: Quick-Select Preset Palette (`默认配色预设`) — Left/Right steps curated presets live,
 *   OK opens an instant MD2 Preset Picker Popup (Default clearly marked at top) for 1–2 press pick
 * - Compact visual preset swatch strip synced live with the current selection
 * - Full custom R / G / B / (optional Alpha) sliders, keypad Hex editor, Follow Theme, Reset Default, Recent Colors
 * - Unified flat MD2 surface (no header divider, stripped native focus so zero grey blocks)
 */
class KeypadColorEditor(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val keyConfig: KeyConfig,
    private val title: String,
    private val initialColor: Int,
    private val defaultColor: Int,
    private val allowAlpha: Boolean = false,
    private val allowFollowTheme: Boolean = true,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    private val onCommit: (Int) -> Unit
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private val dark = DialogFocus.isDarkSurface(surfaceColor)
    private val sysNight = (activity.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    /**
     * The global Follow-Home backdrop is only present when the caller really passed the
     * resolved Follow-Home token surface (e.g. MaskColorPicker passes its own dark surface).
     */
    private val followBackdrop = InternalBackdropPolicy.isFollowHome(prefs) &&
        surfaceColor == InternalBackdropPolicy.resolveTokens(prefs, sysNight).surface
    private val pageBackground: Int = if (followBackdrop) Color.TRANSPARENT else surfaceColor
    private val accentText = DialogFocus.ensureContrast(accentColor, surfaceColor, 4.5)
    private val secondaryInk = ColorUtils.setAlphaComponent(inkColor, 185)
    private val lang get() = activity.resources.configuration.locale.language

    private val presets: List<ColorPresets.Preset> = ColorPresets.buildPalette(defaultColor)

    private var r = Color.red(if (initialColor == 0) defaultColor else initialColor)
    private var g = Color.green(if (initialColor == 0) defaultColor else initialColor)
    private var b = Color.blue(if (initialColor == 0) defaultColor else initialColor)
    private var a = if (allowAlpha) Color.alpha(if (initialColor == 0) defaultColor else initialColor) else 255
    private var followTheme = allowFollowTheme && initialColor == 0

    private val recentColors = loadRecent(prefs).toMutableList()
    private var selectedRow = 0

    private val rowViews = mutableListOf<LinearLayout>()
    private val rowTitles = mutableListOf<TextView>()
    private val rowValues = mutableListOf<TextView>()
    private val rowBars = mutableListOf<Md2SlimBar?>()
    private val presetChips = mutableListOf<View>()
    private lateinit var beforeSwatch: View
    private lateinit var afterSwatch: View
    private lateinit var summaryTv: TextView
    private lateinit var scroll: ScrollView

    private fun currentColor(): Int = if (followTheme) 0 else Color.argb(a, r, g, b)

    private fun displayColor(): Int = if (followTheme) defaultColor else Color.argb(a, r, g, b)

    // Row indices:
    // 0 = Quick-Select Preset Palette (`默认配色预设`)
    // 1 = R, 2 = G, 3 = B, [4 = A]
    // next = Hex input, [next = Follow Theme], next = Reset Default, next.. = Recent Colors
    private val rgbStart = 1
    private val rgbCount get() = if (allowAlpha) 4 else 3
    private val hexRow get() = rgbStart + rgbCount
    private val followRow get() = if (allowFollowTheme) hexRow + 1 else -1
    private val resetRow get() = if (allowFollowTheme) hexRow + 2 else hexRow + 1
    private val recentStart get() = resetRow + 1

    private fun rowCount(): Int = recentStart + recentColors.size

    private val dialog = KeypadDialog(activity, keyConfig, prefs).apply {
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                val step = when {
                    repeatCount > 12 -> 15
                    repeatCount > 5 -> 5
                    else -> 1
                }
                when (key) {
                    GarahoKey.DPAD_UP -> { selectedRow = (selectedRow - 1 + rowCount()) % rowCount(); refreshUi(); return true }
                    GarahoKey.DPAD_DOWN -> { selectedRow = (selectedRow + 1) % rowCount(); refreshUi(); return true }
                    GarahoKey.DPAD_LEFT -> { adjustSelected(if (selectedRow == 0) -1 else -step); return true }
                    GarahoKey.DPAD_RIGHT -> { adjustSelected(if (selectedRow == 0) 1 else step); return true }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { activateSelectedRow(); return true }
                    GarahoKey.SOFT_RIGHT_TOP -> { commitAndClose(); return true }
                    GarahoKey.SOFT_LEFT_TOP -> { applyColor(defaultColor, preserveAlpha = !allowAlpha); return true }
                    GarahoKey.SOFT_LEFT_BOTTOM -> { openPresetPickerPopup(); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { dismiss(); return true }
                    else -> return false
                }
            }
        }
    }

    private fun applyColor(argb: Int, preserveAlpha: Boolean = true) {
        followTheme = false
        r = Color.red(argb)
        g = Color.green(argb)
        b = Color.blue(argb)
        if (allowAlpha && !preserveAlpha) a = Color.alpha(argb)
        refreshUi()
    }

    private fun adjustSelected(delta: Int) {
        val alphaIdx = if (allowAlpha) rgbStart + 3 else -1
        when (selectedRow) {
            0 -> {
                val next = ColorPresets.stepPreset(presets, displayColor(), if (delta >= 0) 1 else -1)
                applyColor(next.argb, preserveAlpha = true)
            }
            rgbStart -> { followTheme = false; r = (r + delta).coerceIn(0, 255); refreshUi() }
            rgbStart + 1 -> { followTheme = false; g = (g + delta).coerceIn(0, 255); refreshUi() }
            rgbStart + 2 -> { followTheme = false; b = (b + delta).coerceIn(0, 255); refreshUi() }
            alphaIdx -> { followTheme = false; a = (a + delta).coerceIn(0, 255); refreshUi() }
            followRow -> { followTheme = !followTheme; refreshUi() }
        }
    }

    private fun activateSelectedRow() {
        when {
            selectedRow == 0 -> openPresetPickerPopup()
            selectedRow in rgbStart until (rgbStart + rgbCount) -> openChannelNumericDialog(selectedRow - rgbStart)
            selectedRow == hexRow -> openKeypadHexEditor()
            selectedRow == followRow -> {
                followTheme = !followTheme
                refreshUi()
            }
            selectedRow == resetRow -> {
                followTheme = false
                r = Color.red(defaultColor); g = Color.green(defaultColor)
                b = Color.blue(defaultColor); a = if (allowAlpha) Color.alpha(defaultColor) else 255
                refreshUi()
            }
            selectedRow >= recentStart -> {
                val c = recentColors.getOrNull(selectedRow - recentStart) ?: return
                applyColor(c, preserveAlpha = !allowAlpha)
            }
        }
    }

    /** Instant 1–2 press MD2 preset picker showing every quick-select color + Default tag. */
    private fun openPresetPickerPopup() {
        val options = presets.map { p -> ColorPresets.displayOption(activity, p) }
        val swatches = presets.map { it.argb }.toIntArray()
        val curIdx = ColorPresets.indexOfColor(presets, displayColor()).coerceAtLeast(0)
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            title = activity.getString(R.string.gui_s_329),
            options = options,
            initialIndex = curIdx,
            surfaceColor = surfaceColor,
            inkColor = inkColor,
            accentColor = accentColor,
            swatchColors = swatches,
            onSelect = { idx ->
                presets.getOrNull(idx)?.let { applyColor(it.argb, preserveAlpha = true) }
            },
            onDismiss = {
                dialog.keyController.barrier()
                refreshUi()
            }
        ).show()
    }

    private fun openChannelNumericDialog(ch: Int) {
        // The old channel editor was a numeric text field that only IME/touch could fill.
        // Reuse the keypad numeric sub-page (L/R ±1, U/D ±10 with accelerated hold, digits
        // type an exact value, OK applies, Back cancels) shared with the Calendar editor.
        val channel = ColorChannel.fromIndex(ch) ?: return
        val current = ColorChannelValues(r, g, b, a)
        val style = ClockDialogStyle(activity, prefs, surfaceColor, inkColor, accentColor, dark)
        WidgetKeypadNumberDialog(
            style = style,
            keyConfig = keyConfig,
            title = channel.title,
            initial = ColorChannelInput.displayValue(channel, current),
            range = channel.range,
            step = 1,
            format = { value -> ColorChannelInput.format(channel, value) },
            onCommit = { value ->
                val updated = ColorChannelInput.updated(
                    channel, value, ColorChannelValues(r, g, b, a)
                )
                followTheme = false
                r = updated.r
                g = updated.g
                b = updated.b
                a = updated.a
                refreshUi()
            }
        ).show()
    }

    /** Physical-key Hex editor supporting 0-9 direct input AND A-F D-pad selection + R,G,B parsing. */
    private fun openKeypadHexEditor() {
        val hexDigits = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F')
        val initialHex = if (allowAlpha) String.format("%02X%02X%02X%02X", a, r, g, b) else String.format("%02X%02X%02X", r, g, b)
        val chars = initialHex.toCharArray()
        var pos = 0
        lateinit var hexCells: List<TextView>
        val hexDlg = KeypadDialog(activity, keyConfig, prefs)
        hexDlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                when (key) {
                    GarahoKey.DPAD_LEFT -> { pos = (pos - 1).coerceAtLeast(0); renderHex(hexCells, chars, pos); return true }
                    GarahoKey.DPAD_RIGHT -> { pos = (pos + 1).coerceAtMost(chars.lastIndex); renderHex(hexCells, chars, pos); return true }
                    GarahoKey.DPAD_UP -> {
                        val idx = (hexDigits.indexOf(chars[pos]) + 1) % hexDigits.size
                        chars[pos] = hexDigits[idx]; renderHex(hexCells, chars, pos); return true
                    }
                    GarahoKey.DPAD_DOWN -> {
                        val idx = (hexDigits.indexOf(chars[pos]) - 1 + hexDigits.size) % hexDigits.size
                        chars[pos] = hexDigits[idx]; renderHex(hexCells, chars, pos); return true
                    }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                when {
                    key == GarahoKey.OK || key == GarahoKey.SOFT_RIGHT_TOP -> {
                        val parsed = parseColorString("#" + String(chars))
                        if (parsed != null) {
                            followTheme = false
                            r = Color.red(parsed); g = Color.green(parsed); b = Color.blue(parsed)
                            if (allowAlpha) a = Color.alpha(parsed)
                            refreshUi()
                        }
                        hexDlg.dismiss()
                        return true
                    }
                    key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM -> { hexDlg.dismiss(); return true }
                    key.isDigit -> {
                        chars[pos] = ('0'.code + key.digitValue).toChar()
                        if (pos < chars.lastIndex) pos++
                        renderHex(hexCells, chars, pos)
                        return true
                    }
                    else -> return false
                }
            }
        }
        hexDlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            setPadding(dp(16), dp(24), dp(16), dp(16))
            gravity = Gravity.CENTER
        }
        box.addView(TextView(activity).apply {
            text = activity.getString(R.string.gui_s_333)
            textSize = 13f; setTextColor(secondaryInk); typeface = FontManager.current
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(14))
        })
        // Real per-character selection cells: a tonal MD2 cell replaces the old ASCII
        // bracket cursor. Each cell is its own TextView so the cursor/changed glyph is clear.
        val hexRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            DialogFocus.blockDescendantFocus(this)
        }
        hexRow.addView(TextView(activity).apply {
            text = "#"
            textSize = 22f; typeface = Typeface.MONOSPACE; setTextColor(secondaryInk)
            gravity = Gravity.CENTER; setPadding(dp(2), 0, dp(6), 0)
        })
        val cells = ArrayList<TextView>(chars.size)
        for (i in chars.indices) {
            val cell = TextView(activity).apply {
                textSize = 22f
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                minWidth = dp(28)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                DialogFocus.stripNativeFocus(this)
            }
            cells.add(cell)
            hexRow.addView(cell, LinearLayout.LayoutParams(-2, -2).apply {
                if (i > 0) marginStart = dp(2)
            })
        }
        hexCells = cells
        renderHex(hexCells, chars, pos)
        box.addView(hexRow, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(activity).apply {
            text = activity.getString(R.string.gui_s_335)
            textSize = 12f; setTextColor(secondaryInk)
            gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
        })
        hexDlg.setContentView(box)
        hexDlg.configureFullscreenWindow(surfaceColor)
        PanelMotion.applyInstant(hexDlg)
        hexDlg.show()
    }

    private fun renderHex(cells: List<TextView>, chars: CharArray, pos: Int) {
        for (i in cells.indices) {
            val cell = cells[i]
            cell.text = chars.getOrElse(i) { ' ' }.toString()
            cell.setTextColor(if (i == pos) accentText else inkColor)
            cell.background = if (i == pos) GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(accentColor, if (dark) 54 else 34))
                cornerRadius = dp(6).toFloat()
            } else null
        }
    }

    private fun commitAndClose() {
        val result = currentColor()
        if (result != 0) recordRecent(prefs, result)
        dialog.dismiss()
        onCommit(result)
    }

    private fun refreshUi() {
        val shown = displayColor()
        val hex = if (allowAlpha) String.format("#%02X%02X%02X%02X", a, r, g, b) else String.format("#%02X%02X%02X", r, g, b)
        (afterSwatch.background as? GradientDrawable)?.setColor(shown)
        val matchedPresetIdx = if (followTheme) -1 else ColorPresets.indexOfColor(presets, shown)
        val presetSummary = if (matchedPresetIdx >= 0) {
            ColorPresets.label(activity, presets[matchedPresetIdx].id) +
                if (presets[matchedPresetIdx].isDefault && presets[matchedPresetIdx].id != "default") activity.getString(R.string.gui_s_328) else ""
        } else {
            activity.getString(R.string.gui_s_330)
        }
        summaryTv.text = if (followTheme) activity.getString(R.string.gui_d_follow_theme_hex, hex)
        else "$presetSummary  ·  RGB($r,$g,$b)  $hex" + if (allowAlpha) "  A:${a * 100 / 255}%" else ""

        // Update visual preset chip highlight
        val borderUnselected = ColorUtils.setAlphaComponent(inkColor, 70)
        for (i in presetChips.indices) {
            val selectedChip = i == matchedPresetIdx
            (presetChips[i].background as? GradientDrawable)?.apply {
                setStroke(
                    if (selectedChip) dp(2).coerceAtLeast(2) else dp(1).coerceAtLeast(1),
                    if (selectedChip) accentText else borderUnselected
                )
            }
        }

        val rows = buildRowEntries(hex, presetSummary)
        val tonalFill = ColorUtils.setAlphaComponent(accentColor, if (dark) 36 else 28)
        for (i in rowViews.indices) {
            val row = rowViews[i]
            val active = i == selectedRow
            val (lbl, valTxt) = rows.getOrElse(i) { "" to "" }
            rowTitles[i].text = lbl
            rowValues[i].text = valTxt
            row.isActivated = false
            row.isSelected = false
            row.isPressed = false
            row.background = if (active) GradientDrawable().apply { setColor(tonalFill) } else ColorDrawable(Color.TRANSPARENT)
            rowTitles[i].setTextColor(inkColor)
            rowValues[i].setTextColor(if (active) accentText else secondaryInk)
            rowBars.getOrNull(i)?.let { bar ->
                val channel = i - rgbStart
                if (channel in 0 until rgbCount) {
                    val value = when (channel) {
                        0 -> r
                        1 -> g
                        2 -> b
                        else -> a
                    }
                    bar.visibility = View.VISIBLE
                    bar.fraction = value / 255f
                    bar.trackColor = ColorUtils.setAlphaComponent(inkColor, 40)
                    bar.fillColor = if (active) accentText else accentColor
                } else {
                    bar.visibility = View.GONE
                }
            }
        }
        val cur = rowViews.getOrNull(selectedRow) ?: return
        scroll.post {
            val vh = scroll.height
            if (vh <= 0) return@post
            if (cur.top < scroll.scrollY) scroll.scrollTo(0, cur.top)
            else if (cur.bottom + dp(12) > scroll.scrollY + vh) scroll.scrollTo(0, (cur.bottom + dp(12) - vh).coerceAtLeast(0))
        }
    }

    private fun buildRowEntries(hex: String, presetSummary: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        out.add(activity.getString(R.string.gui_s_329) to presetSummary)
        out.add("R" to "$r")
        out.add("G" to "$g")
        out.add("B" to "$b")
        if (allowAlpha) out.add("A" to "${a * 100 / 255}%")
        out.add(activity.getString(R.string.gui_s_334) to hex)
        if (allowFollowTheme) {
            out.add(activity.getString(R.string.gui_s_332) to if (followTheme) activity.getString(R.string.gui_s_054) else activity.getString(R.string.gui_s_053))
        }
        val defHex = String.format("#%06X", defaultColor and 0xFFFFFF)
        out.add(activity.getString(R.string.gui_s_338) to defHex)
        for ((idx, c) in recentColors.withIndex()) {
            val rh = String.format("#%02X%02X%02X", Color.red(c), Color.green(c), Color.blue(c))
            out.add("${activity.getString(R.string.gui_s_337)} ${idx + 1}" to rh)
        }
        return out
    }

    fun show() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        // Flat MD2 header — separated from content purely by vertical whitespace (no header divider).
        root.addView(TextView(activity).apply {
            text = title
            textSize = 20f
            typeface = FontManager.current
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(14), dp(16), dp(8))
        })

        // Before / After swatches
        val swatchRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(2), dp(16), dp(6))
        }
        beforeSwatch = View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(if (initialColor == 0) defaultColor else initialColor)
                setStroke(dp(1).coerceAtLeast(1), ColorUtils.setAlphaComponent(inkColor, 70))
            }
        }
        afterSwatch = View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(displayColor())
                setStroke(dp(1).coerceAtLeast(1), ColorUtils.setAlphaComponent(inkColor, 70))
            }
        }
        swatchRow.addView(beforeSwatch, LinearLayout.LayoutParams(0, dp(28), 1f).apply { rightMargin = dp(8) })
        swatchRow.addView(afterSwatch, LinearLayout.LayoutParams(0, dp(28), 1f))
        root.addView(swatchRow)

        // Compact quick-select color swatch strip (tappable + synced with row 0 presets)
        val chipStrip = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(4))
            DialogFocus.blockDescendantFocus(this)
        }
        presetChips.clear()
        for (i in presets.indices) {
            val p = presets[i]
            val chip = View(activity).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(p.argb)
                    setStroke(dp(1).coerceAtLeast(1), ColorUtils.setAlphaComponent(inkColor, 70))
                }
                setOnClickListener { applyColor(p.argb, preserveAlpha = true) }
                DialogFocus.stripNativeFocus(this)
            }
            presetChips.add(chip)
            chipStrip.addView(chip, LinearLayout.LayoutParams(0, dp(18), 1f).apply {
                if (i > 0) leftMargin = dp(3)
            })
        }
        root.addView(chipStrip)

        summaryTv = TextView(activity).apply {
            textSize = 12f
            typeface = FontManager.current
            setTextColor(secondaryInk)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(2), dp(16), dp(8))
        }
        root.addView(summaryTv)

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            DialogFocus.blockDescendantFocus(this)
        }
        rowViews.clear(); rowTitles.clear(); rowValues.clear(); rowBars.clear()
        val total = rowCount()
        for (i in 0 until total) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(48)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = ColorDrawable(Color.TRANSPARENT)
                setOnClickListener {
                    selectedRow = i
                    refreshUi()
                    activateSelectedRow()
                }
                DialogFocus.stripNativeFocus(this)
                if (Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            val topLine = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            // Recent-colour rows carry a real swatch instead of the old square glyph prefix.
            if (i >= recentStart) {
                recentColors.getOrNull(i - recentStart)?.let { color ->
                    val swatch = View(activity).apply {
                        background = GradientDrawable().apply {
                            cornerRadius = dp(4).toFloat()
                            setColor(color)
                            setStroke(dp(1).coerceAtLeast(1), ColorUtils.setAlphaComponent(inkColor, 70))
                        }
                        DialogFocus.stripNativeFocus(this)
                    }
                    topLine.addView(swatch, LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                        marginEnd = dp(8)
                    })
                }
            }
            val titleTv = TextView(activity).apply {
                textSize = 14f
                typeface = if (i in rgbStart until (rgbStart + rgbCount)) Typeface.MONOSPACE else FontManager.current
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                DialogFocus.stripNativeFocus(this)
            }
            val valTv = TextView(activity).apply {
                textSize = 13.5f
                typeface = FontManager.current
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), 0, 0, 0)
                DialogFocus.stripNativeFocus(this)
            }
            topLine.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
            topLine.addView(valTv, LinearLayout.LayoutParams(-2, -2))
            row.addView(topLine, LinearLayout.LayoutParams(-1, -2))
            // R/G/B/(A) rows get a real slim MD2 slider instead of the old text block bar.
            val channelRow = i in rgbStart until (rgbStart + rgbCount)
            val bar: Md2SlimBar? = if (channelRow) {
                Md2SlimBar(activity).apply {
                    trackColor = ColorUtils.setAlphaComponent(inkColor, 40)
                    fillColor = accentColor
                }.also { b ->
                    row.addView(b, LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(6) })
                }
            } else null
            rowViews.add(row); rowTitles.add(titleTv); rowValues.add(valTv); rowBars.add(bar)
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
            translucentBackdrop = followBackdrop
            applyTheme(surfaceColor, inkColor, accentColor)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surfaceColor)
        dialog.bindSoftkeyBar(soft)
        val barPx = runCatching {
            val sc = SoftkeyConfig(prefs)
            val eff = OemSoftkeyBridge.effectiveEngine(activity, sc, dialog.window)
            if (eff == SoftkeyBarEngine.OEM_NATIVE) OemSoftkeyBridge.systemNavBarHeightPx(activity)
            else soft.reservedHeightPx()
        }.getOrNull()?.takeIf { it > 0 } ?: dp(64)
        list.setPadding(0, dp(2), 0, barPx + dp(16))

        dialog.syncSoftkeys(
            SoftkeyScene.SETTINGS,
            SoftkeyLabels(
                leftTop = activity.getString(R.string.gui_s_331),
                leftBottom = activity.getString(R.string.gui_s_336),
                center = activity.getString(R.string.gui_s_034),
                rightTop = activity.getString(R.string.gui_s_032),
                rightBottom = activity.getString(R.string.gui_s_006)
            )
        )
        refreshUi()
        PanelMotion.applyInstant(dialog)
        dialog.show()
    }

    companion object {
        private const val KEY_RECENT = "color.recent"

        /** Parses #RRGGBB, #AARRGGBB, or R,G,B strings cleanly. */
        fun parseColorString(raw: String): Int? {
            val s = raw.trim()
            if (s.startsWith("#")) {
                return runCatching { Color.parseColor(s) }.getOrNull()
            }
            val parts = s.split(",").map { it.trim().toIntOrNull() }
            if (parts.size == 3 && parts.all { it != null && it in 0..255 }) {
                return Color.rgb(parts[0]!!, parts[1]!!, parts[2]!!)
            }
            return null
        }

        fun loadRecent(prefs: SharedPreferences): List<Int> {
            val arr = runCatching { JSONArray(prefs.getString(KEY_RECENT, "[]") ?: "[]") }.getOrNull() ?: return emptyList()
            return List(arr.length()) { arr.optInt(it) }.filter { it != 0 }.take(6)
        }

        fun recordRecent(prefs: SharedPreferences, color: Int) {
            val list = loadRecent(prefs).filter { it != color }.toMutableList()
            list.add(0, color)
            val arr = JSONArray()
            list.take(6).forEach { arr.put(it) }
            prefs.edit().putString(KEY_RECENT, arr.toString()).apply()
        }
    }
}
