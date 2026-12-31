package zes.grh.core.theme

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import zes.grh.R
import zes.grh.core.Localization
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.garaho.ColorPresets
import zes.grh.garaho.DrawerPrefs
import zes.grh.garaho.OptionPickerPopup
import zes.grh.garaho.UiTypography

/** Which surface's text colour the shared picker edits. */
internal enum class TextColorTarget { HOME, DRAWER }

/**
 * One shared, keypad-first Home / Drawer text-colour picker.
 *
 * Reuses the existing restrained-MD2 [KeypadVisualEditorScreen] scaffold — single-column
 * [KeypadVisualRowList] rows, [Md2RowSlider] RGB tracks, tabular (tnum) values, unified
 * [zes.grh.core.keypad.SoftkeyBarView] and 0ms [zes.grh.garaho.PanelMotion.applyInstant].
 * No cards or borders are added: the only stage is the borderless [TextColorPreviewView].
 *
 * Rows: Follow Home (Drawer only), Auto, Light, Dark, Presets, Custom RGB. In Custom the
 * three primary R/G/B rows expose 0..255 sliders with D-pad Left/Right ±1 / ±5 / ±15
 * repeat acceleration and OK exact entry ([KeypadVisualNumberDialog]); a tnum `#RRGGBB` row
 * and the live preview swatch mirror the value. Every accepted change is persisted
 * immediately so Home repaints live; Back keeps the current value (same convention as the
 * existing keypad editors).
 */
internal class TextColorPickerScreen(
    activity: Activity,
    prefs: SharedPreferences,
    keyConfig: KeyConfig,
    private val target: TextColorTarget,
    surfaceColor: Int,
    inkColor: Int,
    accentColor: Int,
    private val onChanged: () -> Unit = {},
    private val onClosed: () -> Unit = {}
) : KeypadVisualEditorScreen(activity, keyConfig, prefs, surfaceColor, inkColor, accentColor) {

    private var preview: TextColorPreviewView? = null
    private var closed = false

    private val isDrawer: Boolean get() = target == TextColorTarget.DRAWER

    init {
        // The base scaffold installs only a key-controller barrier here; chain our close
        // notification so every dismissal path (Back, softkey, external dismiss) refreshes
        // the Settings row exactly once.
        dialog.setOnDismissListener {
            dialog.keyController.barrier()
            if (!closed) {
                closed = true
                onClosed()
            }
        }
    }

    /** Curated text presets reuse the app-wide palette; Light/Dark already cover pure W/B. */
    private val presets: List<ColorPresets.Preset> by lazy {
        ColorPresets.CURATED.filter { it.id != "pure_white" && it.id != "pure_black" }
    }

    private companion object {
        const val CHECK = "✓"
        /** Representative wallpaper tone for the borderless preview stage only. */
        const val WALLPAPER_PREVIEW_BG = 0xFF3A424C.toInt()
    }

    // ---- mode / value helpers ---------------------------------------------------------

    private fun currentTargetMode(): Int =
        if (isDrawer) TextColorPolicy.drawerMode(prefs) else TextColorPolicy.homeMode(prefs)

    private fun currentTargetValue(): Int =
        if (isDrawer) TextColorPolicy.drawerValue(prefs) else TextColorPolicy.homeValue(prefs)

    /** Home mode represented by the current target selection (`-1` = Drawer FOLLOW_HOME). */
    private fun ownHomeMode(): Int = when {
        !isDrawer -> TextColorPolicy.homeMode(prefs)
        TextColorPolicy.drawerMode(prefs) == TextColorPolicy.DRAWER_MODE_FOLLOW_HOME -> -1
        else -> TextColorPolicy.drawerModeToHomeMode(TextColorPolicy.drawerMode(prefs))
    }

    private fun drawerBlurActive(): Boolean {
        val h = home ?: return false
        return DrawerPrefs.backdropBlur(prefs) && !h.board.layerConfig.lowPerfMode
    }

    private fun previewWallpaperActive(): Boolean {
        val h = home ?: return false
        if (!h.visuals.hasWallpaperBackdrop) return false
        if (!isDrawer) return true
        return TextColorPolicy.drawerWallpaperVisible(
            hasWallpaper = true,
            opacity = DrawerPrefs.backdropOpacity(prefs),
            colorMode = DrawerPrefs.backdropColorMode(prefs),
            blurActive = drawerBlurActive()
        )
    }

    private fun autoFallbackInk(): Int = home?.ink ?: ink

    private fun currentResolved(): TextColorPolicy.Resolved {
        val wallpaperActive = previewWallpaperActive()
        val fallback = autoFallbackInk()
        return if (isDrawer) {
            TextColorPolicy.resolveDrawerFromPrefs(prefs, wallpaperActive, fallback)
        } else {
            TextColorPolicy.resolveHomeFromPrefs(prefs, wallpaperActive, fallback)
        }
    }

    /** Exact colour the Custom RGB rows edit (stored value in CUSTOM, else resolved ink). */
    private fun editingColor(): Int {
        val ownCustom = if (isDrawer) currentTargetMode() == TextColorPolicy.DRAWER_MODE_CUSTOM
        else currentTargetMode() == TextColorPolicy.MODE_CUSTOM
        return if (ownCustom) TextColorPolicy.opaque(currentTargetValue())
        else currentResolved().color
    }

    // ---- mutations ----------------------------------------------------------------------

    private fun selectMode(mode: Int) {
        if (isDrawer) TextColorPolicy.setDrawerMode(prefs, mode)
        else TextColorPolicy.setHomeMode(prefs, mode)
        onChanged()
        refresh()
    }

    private fun selectPreset(preset: ColorPresets.Preset) {
        if (isDrawer) {
            TextColorPolicy.setDrawerMode(prefs, TextColorPolicy.DRAWER_MODE_PRESET)
            TextColorPolicy.setDrawerValue(prefs, preset.argb)
        } else {
            TextColorPolicy.setHomeMode(prefs, TextColorPolicy.MODE_PRESET)
            TextColorPolicy.setHomeValue(prefs, preset.argb)
        }
        onChanged()
        refresh()
    }

    private fun stepPreset(dir: Int) {
        val current = currentResolved().color
        val next = ColorPresets.stepPreset(presets, current, dir)
        selectPreset(next)
    }

    /** Enter Custom RGB, seeding the channels from the colour currently shown. */
    private fun selectCustom() {
        val alreadyCustom = if (isDrawer) {
            currentTargetMode() == TextColorPolicy.DRAWER_MODE_CUSTOM
        } else {
            currentTargetMode() == TextColorPolicy.MODE_CUSTOM
        }
        if (!alreadyCustom) {
            val seed = currentResolved().color
            if (isDrawer) {
                TextColorPolicy.setDrawerValue(prefs, seed)
                TextColorPolicy.setDrawerMode(prefs, TextColorPolicy.DRAWER_MODE_CUSTOM)
            } else {
                TextColorPolicy.setHomeValue(prefs, seed)
                TextColorPolicy.setHomeMode(prefs, TextColorPolicy.MODE_CUSTOM)
            }
            onChanged()
        }
        refresh()
    }

    private fun channelValue(color: Int, channel: Int): Int = when (channel) {
        0 -> TextColorPolicy.red(color)
        1 -> TextColorPolicy.green(color)
        else -> TextColorPolicy.blue(color)
    }

    private fun setCustomChannel(channel: Int, value: Int) {
        val base = editingColor()
        val r = if (channel == 0) value else TextColorPolicy.red(base)
        val g = if (channel == 1) value else TextColorPolicy.green(base)
        val b = if (channel == 2) value else TextColorPolicy.blue(base)
        val argb = TextColorPolicy.combineRgb(r, g, b)
        if (isDrawer) {
            TextColorPolicy.setDrawerMode(prefs, TextColorPolicy.DRAWER_MODE_CUSTOM)
            TextColorPolicy.setDrawerValue(prefs, argb)
        } else {
            TextColorPolicy.setHomeMode(prefs, TextColorPolicy.MODE_CUSTOM)
            TextColorPolicy.setHomeValue(prefs, argb)
        }
        onChanged()
        refresh()
    }

    private fun resetToDefault() {
        if (isDrawer) TextColorPolicy.resetDrawer(prefs) else TextColorPolicy.resetHome(prefs)
        onChanged()
        refresh()
    }

    private fun closeAndNotify() {
        dismiss()
    }

    // ---- rows -----------------------------------------------------------------------------

    private fun modeRow(
        id: String,
        titleRes: Int,
        actualMode: Int,
        selected: Boolean,
        detail: String = ""
    ): KeypadVisualRowList.Row = KeypadVisualRowList.Row(
        id = id,
        title = activity.getString(titleRes),
        value = if (selected) CHECK else "",
        detail = detail,
        onOk = { selectMode(actualMode) }
    )

    private fun presetRowValue(): String {
        val own = ownHomeMode()
        if (own != TextColorPolicy.MODE_PRESET) return ""
        val value = TextColorPolicy.opaque(currentTargetValue())
        val preset = presets.firstOrNull { (it.argb and 0xFFFFFF) == (value and 0xFFFFFF) }
        val hex = TextColorPolicy.formatHex(value)
        return if (preset != null) ColorPresets.label(activity, preset.id) + " · " + hex else hex
    }

    private fun rgbRow(channel: Int, titleRes: Int): KeypadVisualRowList.Row {
        val current = channelValue(editingColor(), channel)
        return KeypadVisualRowList.Row(
            id = "rgb:$channel",
            title = activity.getString(titleRes),
            value = current.toString(),
            sliderFraction = TextColorPolicy.channelFraction(current),
            onStep = { direction, repeatCount ->
                val base = editingColor()
                val before = channelValue(base, channel)
                val next = TextColorPolicy.stepChannel(before, direction, repeatCount)
                if (next != before) setCustomChannel(channel, next)
            },
            onOk = {
                KeypadVisualNumberDialog(
                    activity = activity,
                    keyConfig = keyConfig,
                    prefs = prefs,
                    style = style,
                    title = activity.getString(titleRes),
                    initial = channelValue(editingColor(), channel),
                    min = TextColorPolicy.CHANNEL_MIN,
                    max = TextColorPolicy.CHANNEL_MAX,
                    unit = "",
                    step = 1
                ) { value -> setCustomChannel(channel, value) }.show()
            }
        )
    }

    override fun pageTitle(): String = activity.getString(
        if (isDrawer) R.string.settings_v2_drawer_text_color else R.string.settings_v2_home_text_color
    )

    override fun pageSoftkeys(): SoftkeyLabels = SoftkeyLabels(
        leftTop = activity.getString(R.string.gui_s_030),
        center = activity.getString(R.string.garaho_font_editor_key_select),
        rightBottom = activity.getString(R.string.garaho_font_editor_key_back)
    )

    override fun pageRows(): List<KeypadVisualRowList.Row> {
        val out = ArrayList<KeypadVisualRowList.Row>()
        val targetMode = currentTargetMode()
        val own = ownHomeMode()

        if (isDrawer) {
            out += modeRow(
                "mode:follow_home",
                R.string.settings_v2_text_color_follow_home,
                TextColorPolicy.DRAWER_MODE_FOLLOW_HOME,
                targetMode == TextColorPolicy.DRAWER_MODE_FOLLOW_HOME
            )
        }
        out += modeRow(
            "mode:auto", R.string.settings_v2_text_color_auto,
            if (isDrawer) TextColorPolicy.DRAWER_MODE_AUTO else TextColorPolicy.MODE_AUTO,
            own == TextColorPolicy.MODE_AUTO
        )
        out += modeRow(
            "mode:light", R.string.settings_v2_text_color_light,
            if (isDrawer) TextColorPolicy.DRAWER_MODE_LIGHT else TextColorPolicy.MODE_LIGHT,
            own == TextColorPolicy.MODE_LIGHT
        )
        out += modeRow(
            "mode:dark", R.string.settings_v2_text_color_dark,
            if (isDrawer) TextColorPolicy.DRAWER_MODE_DARK else TextColorPolicy.MODE_DARK,
            own == TextColorPolicy.MODE_DARK
        )
        out += KeypadVisualRowList.Row(
            id = "presets",
            title = activity.getString(R.string.settings_v2_text_color_presets),
            value = presetRowValue(),
            swatch = if (own == TextColorPolicy.MODE_PRESET) editingColor() else null,
            chevron = true,
            onStep = { direction, _ -> stepPreset(direction) },
            onOk = { openPresetPicker() }
        )
        out += KeypadVisualRowList.Row(
            id = "custom",
            title = activity.getString(R.string.settings_v2_text_color_custom),
            value = if (own == TextColorPolicy.MODE_CUSTOM) TextColorPolicy.formatHex(editingColor()) else "",
            swatch = if (own == TextColorPolicy.MODE_CUSTOM) editingColor() else null,
            chevron = true,
            onOk = { selectCustom() }
        )

        val customOwn = if (isDrawer) targetMode == TextColorPolicy.DRAWER_MODE_CUSTOM
        else targetMode == TextColorPolicy.MODE_CUSTOM
        if (customOwn) {
            out += KeypadVisualRowList.Row(
                id = "section:rgb",
                title = activity.getString(R.string.settings_v2_text_color_rgb),
                section = true
            )
            out += rgbRow(0, R.string.settings_v2_text_color_r)
            out += rgbRow(1, R.string.settings_v2_text_color_g)
            out += rgbRow(2, R.string.settings_v2_text_color_b)
            out += KeypadVisualRowList.Row(
                id = "hex",
                title = activity.getString(R.string.settings_v2_text_color_hex),
                value = TextColorPolicy.formatHex(editingColor())
            )
        }
        return out
    }

    override fun buildAboveList(): View? {
        val view = TextColorPreviewView(activity)
        preview = view
        return view
    }

    override fun aboveListHeightDp(): Int = 84

    override fun onAfterRefresh() {
        preview?.bind(
            stageBackground = previewBackground(),
            ink = currentResolved().color,
            hex = TextColorPolicy.formatHex(currentResolved().color),
            sample = activity.getString(R.string.settings_v2_text_color_preview_sample),
            uiInk = style.ink,
            autoShadow = currentResolved().autoOverWallpaper
        )
    }

    private fun previewBackground(): Int {
        val h = home ?: return style.surface
        val v = h.visuals
        return when {
            isDrawer && previewWallpaperActive() -> WALLPAPER_PREVIEW_BG
            isDrawer -> v.surface
            v.hasWallpaperBackdrop -> WALLPAPER_PREVIEW_BG
            else -> v.flatBackground
        }
    }

    private fun openPresetPicker() {
        val list = presets
        val current = currentResolved().color
        val initial = list.indexOfFirst { (it.argb and 0xFFFFFF) == (current and 0xFFFFFF) }
            .let { if (it < 0) 0 else it }
        OptionPickerPopup(
            activity = activity,
            keyConfig = keyConfig,
            prefs = prefs,
            title = activity.getString(R.string.settings_v2_text_color_presets),
            options = list.map { ColorPresets.displayOption(activity, it) },
            initialIndex = initial,
            surfaceColor = surface,
            inkColor = ink,
            accentColor = accent,
            swatchColors = list.map { it.argb }.toIntArray(),
            onDismiss = {
                dialog.keyController.barrier()
                refresh()
            }
        ) { index ->
            list.getOrNull(index)?.let { selectPreset(it) }
        }.show()
    }

    override fun handleSoftkey(key: GarahoKey): Boolean = when (key) {
        GarahoKey.SOFT_LEFT_TOP -> {
            resetToDefault()
            true
        }
        GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            closeAndNotify()
            true
        }
        else -> false
    }

    override fun handleBack() {
        closeAndNotify()
    }

}

/**
 * Borderless live preview stage for the text-colour picker: a small tonal backdrop (the
 * approximate Home/Drawer surface), a borderless swatch, sample text in the resolved ink
 * and the uppercase `#RRGGBB` in tabular figures. No card, border or divider is drawn.
 */
internal class TextColorPreviewView(context: Context) : View(context) {
    private companion object {
        const val PREVIEW_CORNER_DP = 14f
    }

    private val density = resources.displayMetrics.density
    private val scaled = resources.displayMetrics.scaledDensity
    private val samplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textLocale = Localization.textLocale(context) }
    private val hexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textLocale = Localization.textLocale(context)
        textAlign = Paint.Align.RIGHT
        fontFeatureSettings = UiTypography.TABULAR_FEATURES
    }
    private val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plateauPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plateau = RectF()
    private val swatch = RectF()

    private var stageBackground: Int = 0xFF3A424C.toInt()
    private var inkColor: Int = 0xFFFFFFFF.toInt()
    private var hexText: String = "#FFFFFF"
    private var sampleText: String = ""
    private var uiInk: Int = 0xFFFFFFFF.toInt()
    private var autoShadow: Boolean = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        isClickable = false
    }

    fun bind(
        stageBackground: Int,
        ink: Int,
        hex: String,
        sample: String,
        uiInk: Int,
        autoShadow: Boolean
    ) {
        if (this.stageBackground == stageBackground && this.inkColor == ink && this.hexText == hex &&
            this.sampleText == sample && this.uiInk == uiInk && this.autoShadow == autoShadow
        ) return
        this.stageBackground = stageBackground
        this.inkColor = ink
        this.hexText = hex
        this.sampleText = sample
        this.uiInk = uiInk
        this.autoShadow = autoShadow
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val radius = PREVIEW_CORNER_DP * density
        plateau.set(0f, 0f, w, h)
        plateauPaint.color = stageBackground
        c.drawRoundRect(plateau, radius, radius, plateauPaint)

        val sw = 22f * density
        val x = 14f * density
        swatch.set(x, h * 0.5f - sw * 0.5f, x + sw, h * 0.5f + sw * 0.5f)
        swatchPaint.color = inkColor
        c.drawRoundRect(swatch, 6f * density, 6f * density, swatchPaint)

        val typeface = FontManager.current ?: Typeface.DEFAULT
        samplePaint.typeface = typeface
        samplePaint.textSize = 16f * scaled
        samplePaint.color = inkColor
        samplePaint.textAlign = Paint.Align.LEFT
        if (autoShadow) {
            samplePaint.setShadowLayer(
                TextColorPolicy.AUTO_SHADOW_RADIUS_DP * density, 0f,
                TextColorPolicy.AUTO_SHADOW_DY_DP * density,
                TextColorPolicy.AUTO_SHADOW_COLOR
            )
        } else {
            samplePaint.clearShadowLayer()
        }
        val baseline = h * 0.5f - (samplePaint.ascent() + samplePaint.descent()) * 0.5f
        c.drawText(sampleText, x + sw + 10f * density, baseline, samplePaint)
        samplePaint.clearShadowLayer()

        hexPaint.typeface = typeface
        hexPaint.textSize = 13f * scaled
        hexPaint.color = DialogFocus.contentOn(stageBackground, uiInk)
        c.drawText(hexText, w - 14f * density, baseline, hexPaint)
    }
}
