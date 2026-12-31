package zes.grh.core.anim

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.garaho.DrawerAnimStyle
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyLabels
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.DialogFocusPalette
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.core.theme.Material
import zes.grh.core.theme.ThemePolarity
import zes.grh.ui.launcher.Home
import zes.grh.ui.settings.DialogCorners
import zes.grh.ui.settings.Reset
import zes.grh.ui.settings.SettingsHistory
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motion editor rebuilt as a 100% physical-keypad single-column list.
 *
 * The header shows the title plus the current row position; the list contains the 24
 * persisted controls from the original editor plus the non-Home app open/close styles,
 * the drawer open/close styles and the mask-exit style/duration/read-only route rows
 * (every toggle, picker, numeric range and the reset action), and the bottom softkey bar
 * is synchronized through [KeypadDialog] for both
 * the app-drawn and OEM-native softkey engines. Up/down wraps across every visible row
 * (including long-press repeat), left/right steps or cycles values, OK edits/toggles, and
 * Back restores the snapshot captured when the dialog opened. The embedded demo surface,
 * its two value timelines, the replay button and the whole custom drawing path are gone;
 * values are persisted through [MotionSpec] and the exact same SharedPreferences keys so
 * `.vhlbackup` round-trips are unaffected.
 */
internal class MotionDialog(private val a: Activity, private val prefs: SharedPreferences) {
    private val density = a.resources.displayMetrics.density
    private val theme = Material(prefs, density, a)
    private val sysNight = (a.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    // Use the same InternalBackdropPolicy tokens as Settings so Follow-Home mode gets
    // matching ink, transparent root/header, and translucent softkeys over the shared backdrop.
    private val uiTokens = InternalBackdropPolicy.resolveTokens(prefs, sysNight)
    private val surface = uiTokens.surface
    private val ink = uiTokens.ink
    private val dark = uiTokens.dark
    private val followBackdrop = uiTokens.followHome
    private val accent = uiTokens.accent
    private val tileSurface = ColorUtils.compositeColors(theme.face, theme.base) or 0xff000000.toInt()

    // Calm flat MD2 tonal row focus (matches GarahoSettingsScreen; zero thick pill outline).
    // Follow-Home paints over the real desktop backdrop: use translucent accent washes and
    // the Follow-mode ink tokens (virtual reference surface is for contrast only, never drawn).
    private val focusPalette = if (followBackdrop) DialogFocusPalette(
        surface = surface,
        fill = uiTokens.focusFill,
        border = Color.TRANSPARENT,
        content = ink,
        indicator = accent,
        unfocusedContent = ink,
        dark = dark
    ) else DialogFocus.palette(surface, accent, ink, dark)
    private val focusCornerPx = DialogCorners.radiusPx(prefs, density)
    private val valueCornerPx = min(focusCornerPx, dp(12).toFloat())
    private val bodyInk = if (followBackdrop) ink else DialogFocus.contentOn(surface, ink)
    private val md2RowFocus = if (followBackdrop) DialogFocusPalette(
        surface = surface,
        fill = uiTokens.focusFill,
        border = Color.TRANSPARENT,
        content = bodyInk,
        indicator = accent,
        unfocusedContent = bodyInk,
        dark = dark
    ) else DialogFocusPalette(
        surface = surface,
        fill = DialogFocus.blend(surface, accent, if (dark) 0.16f else 0.11f),
        border = Color.TRANSPARENT,
        content = bodyInk,
        indicator = accent,
        unfocusedContent = bodyInk,
        dark = dark
    )
    private val muted = if (followBackdrop) uiTokens.secondaryInk else DialogFocus.ensureContrast(
        DialogFocus.blend(surface, ink, 0.68f), surface, DialogFocus.MIN_TEXT_CONTRAST
    )
    private val dimmed = if (followBackdrop) uiTokens.mutedInk else DialogFocus.ensureContrast(
        DialogFocus.blend(surface, ink, 0.48f), surface, DialogFocus.MIN_TEXT_CONTRAST
    )
    private val dividerColor = if (followBackdrop) uiTokens.divider
    else if (dark) 0xFF2C2C2C.toInt() else 0xFFE0E0E0.toInt()
    private val errorColor = DialogFocus.ensureContrast(
        0xFFEF4444.toInt(), surface, DialogFocus.MIN_TEXT_CONTRAST
    )

    private val spec = MotionSpec(prefs)
    private val openedSpec = MotionSpec(prefs)
    private val openedValues = currentMotionValues(prefs)
    private val model = MotionListModel(openedValues)

    private val dialog = KeypadDialog(a, KeyConfig(prefs), prefs)

    private val styleDescs by lazy { a.getString(R.string.motion_style_descs).split('|') }
    private val presetLabels by lazy {
        a.getString(R.string.motion_presets).split(',').take(MOTION_PRESET_COUNT)
    }
    private val openStyleLabels by lazy {
        a.getString(R.string.motion_opens).split(',').take(MOTION_STYLE_COUNT)
    }
    private val closeStyleLabels by lazy {
        a.getString(R.string.motion_closes).split(',').take(MOTION_STYLE_COUNT)
    }
    private val entranceLabels by lazy {
        a.getString(R.string.motion_unlocks).split(',').take(MOTION_ENTRANCE_COUNT)
    }

    private enum class Screen { LIST, NUMBER, RESET }

    private var screen = Screen.LIST
    private var numberRow: MotionRowId? = null
    private var numberEntry: MotionNumberEntry? = null
    private var resetChoice = 0
    private var recorded = false

    // The legacy SettingsPanel still calls show(host); the same keypad editor is opened over it.
    private var legacyHost: LinearLayout? = null

    private lateinit var root: LinearLayout
    private lateinit var titleTv: TextView
    private lateinit var listScroll: ScrollView
    private lateinit var listBox: LinearLayout
    private lateinit var numberPanel: LinearLayout
    private lateinit var numberValueTv: TextView
    private lateinit var numberRangeTv: TextView
    private lateinit var numberHintTv: TextView
    private lateinit var numberErrorTv: TextView
    private lateinit var resetPanel: LinearLayout
    private lateinit var resetPromptTv: TextView
    private lateinit var resetHintTv: TextView
    private lateinit var resetCancelTv: TextView
    private lateinit var resetConfirmTv: TextView
    private lateinit var softBar: SoftkeyBarView

    private val rowViews = LinkedHashMap<MotionRowId, LinearLayout>()
    private val indicatorViews = LinkedHashMap<MotionRowId, View>()
    private val titleViews = LinkedHashMap<MotionRowId, TextView>()
    private val valueViews = LinkedHashMap<MotionRowId, TextView>()

    private val dividerBefore = setOf(
        MotionRowId.CUSTOM_CURVE,
        MotionRowId.MASK_ICON_SIZE,
        MotionRowId.MASK_EXIT_STYLE,
        MotionRowId.OPEN_STYLE,
        MotionRowId.CLOSE_STYLE,
        MotionRowId.NONHOME_OPEN,
        MotionRowId.DRAWER_DIM,
        MotionRowId.ENTRANCE_STYLE,
        MotionRowId.RESET
    )

    init {
        dialog.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (screen) {
                Screen.LIST -> onListRepeat(key, repeatCount)
                Screen.NUMBER -> onNumberRepeat(key, repeatCount)
                Screen.RESET -> onResetRepeat(key)
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (screen) {
                Screen.LIST -> onListShort(key)
                Screen.NUMBER -> onNumberShort(key)
                Screen.RESET -> onResetShort(key)
            }
        }
    }

    private fun dp(n: Int) = (density * n).roundToInt()

    fun show(host: LinearLayout? = null) {
        legacyHost = host
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setWindowAnimations(0)
        buildUi()
        dialog.setContentView(root)
        dialog.configureFullscreenWindow(surface)
        dialog.bindSoftkeyBar(softBar)
        dialog.setOnDismissListener { dialog.keyController.barrier() }
        dialog.onFocusGained = {
            syncSoftkeys()
            if (::listBox.isInitialized && screen == Screen.LIST) updateHighlight()
        }
        // Hang-up / End-Call returns home; treat it like Back so an open editor is rolled back.
        dialog.returnHomeAction = { cancelAndClose() }
        switchTo(Screen.LIST)
        (a as? Home)?.showDialogKeepingBars(dialog) ?: dialog.show()
    }

    fun dismiss() = dialog.dismiss()

    // ------------------------------------------------------------------ UI construction

    private fun buildUi() {
        root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else surface)
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }

        // Unified flat MD2 title header (matches GarahoSettingsScreen typography & spacing).
        titleTv = TextView(a).apply {
            textSize = 20f
            typeface = FontManager.current
            setTextColor(bodyInk)
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else surface)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), dp(10), dp(16), dp(8))
        }
        root.addView(titleTv, LinearLayout.LayoutParams(-1, -2))

        listBox = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(28))
            clipToPadding = false
            DialogFocus.blockDescendantFocus(this)
        }
        listScroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(listBox, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(listScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        numberPanel = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(18), dp(20), dp(18))
            visibility = View.GONE
        }
        numberValueTv = TextView(a).apply {
            textSize = 44f
            typeface = FontManager.current
            setTypeface(FontManager.current, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minimumHeight = dp(72)
        }
        DialogFocus.applyRow(numberValueTv, true, focusPalette, valueCornerPx, density)
        numberRangeTv = TextView(a).apply {
            textSize = 13f
            typeface = FontManager.current
            setTextColor(muted)
            gravity = Gravity.CENTER
        }
        numberHintTv = TextView(a).apply {
            textSize = 11.5f
            typeface = FontManager.current
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(18), dp(4), dp(2))
            setLineSpacing(0f, 1.08f)
        }
        numberErrorTv = TextView(a).apply {
            textSize = 12.5f
            typeface = FontManager.current
            setTextColor(errorColor)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), 0)
            visibility = View.GONE
        }
        numberPanel.addView(numberValueTv, LinearLayout.LayoutParams(-1, -2))
        numberPanel.addView(numberRangeTv, LinearLayout.LayoutParams(-1, -2))
        numberPanel.addView(numberHintTv, LinearLayout.LayoutParams(-1, -2))
        numberPanel.addView(numberErrorTv, LinearLayout.LayoutParams(-1, -2))
        root.addView(numberPanel, LinearLayout.LayoutParams(-1, 0, 1f))

        resetPanel = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(18))
            visibility = View.GONE
        }
        resetPromptTv = TextView(a).apply {
            textSize = 16f
            typeface = FontManager.current
            setTypeface(FontManager.current, Typeface.BOLD)
            setTextColor(bodyInk)
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        resetHintTv = TextView(a).apply {
            textSize = 12f
            typeface = FontManager.current
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(4), dp(14))
            setLineSpacing(0f, 1.08f)
        }
        resetCancelTv = resetOption("1. " + a.getString(R.string.z_cancel))
        resetCancelTv.setOnClickListener {
            resetChoice = 0
            styleResetOptions()
            switchTo(Screen.LIST)
        }
        resetConfirmTv = resetOption("2. " + a.getString(R.string.reset_default))
        resetConfirmTv.setOnClickListener {
            resetChoice = 1
            styleResetOptions()
            performReset()
        }
        resetPanel.addView(resetPromptTv, LinearLayout.LayoutParams(-1, -2))
        resetPanel.addView(resetHintTv, LinearLayout.LayoutParams(-1, -2))
        resetPanel.addView(resetCancelTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        resetPanel.addView(resetConfirmTv, LinearLayout.LayoutParams(-1, -2))
        root.addView(resetPanel, LinearLayout.LayoutParams(-1, 0, 1f))

        softBar = SoftkeyBarView(a, prefs).apply {
            applyTheme(surface, ink, accent)
            translucentBackdrop = followBackdrop
        }
        root.addView(softBar, LinearLayout.LayoutParams(-1, -2))
    }

    private fun resetOption(label: String) = TextView(a).apply {
        text = label
        textSize = 15f
        typeface = FontManager.current
        setTextColor(bodyInk)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        minimumHeight = dp(48)
        isClickable = true
        DialogFocus.stripNativeFocus(this)
    }

    // ------------------------------------------------------------------ rendering

    private fun rebuildList() {
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        rowViews.clear()
        indicatorViews.clear()
        titleViews.clear()
        valueViews.clear()

        for (row in model.rows) {
            if (row.id in dividerBefore && listBox.childCount > 0) {
                listBox.addView(
                    View(a).apply { setBackgroundColor(dividerColor) },
                    LinearLayout.LayoutParams(-1, dp(1).coerceAtLeast(1)).apply {
                        leftMargin = dp(16)
                        rightMargin = dp(16)
                        topMargin = dp(4)
                        bottomMargin = dp(4)
                    }
                )
            }
            val indicator = View(a).apply {
                setBackgroundColor(Color.TRANSPARENT)
            }
            val title = TextView(a).apply {
                textSize = 15f
                typeface = FontManager.current
                setTextColor(bodyInk)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                text = a.getString(motionRowTitleRes(row.id))
            }
            val value = TextView(a).apply {
                textSize = 14f
                typeface = FontManager.current
                setTextColor(muted)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), 0, 0, 0)
                gravity = Gravity.END
                maxWidth = dp(160)
            }
            val rowView = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), dp(16), dp(11))
                minimumHeight = dp(48)
                setOnClickListener { onRowClicked(row.id) }
                DialogFocus.stripNativeFocus(this)
            }
            rowView.addView(indicator, LinearLayout.LayoutParams(dp(3), dp(24)).apply {
                rightMargin = dp(13)
            })
            rowView.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            rowView.addView(value, LinearLayout.LayoutParams(-2, -2))
            rowViews[row.id] = rowView
            indicatorViews[row.id] = indicator
            titleViews[row.id] = title
            valueViews[row.id] = value
            listBox.addView(rowView, LinearLayout.LayoutParams(-1, -2))

            noteAfter(row.id)?.let { note ->
                listBox.addView(
                    TextView(a).apply {
                        text = note
                        textSize = 12f
                        typeface = FontManager.current
                        setTextColor(muted)
                        setPadding(dp(16), 0, dp(16), dp(8))
                        setLineSpacing(0f, 1.08f)
                    },
                    LinearLayout.LayoutParams(-1, -2)
                )
            }
        }
        updateHighlight()
    }

    private fun updateHighlight() {
        val selected = model.selectedId
        for (row in model.rows) {
            val rowView = rowViews[row.id] ?: continue
            val focused = row.id == selected
            DialogFocus.applyRow(rowView, focused, md2RowFocus, 0f, density)
            // Shared DialogFocus wash only; no separate left accent rail.
            indicatorViews[row.id]?.setBackgroundColor(Color.TRANSPARENT)
            titleViews[row.id]?.apply {
                setTextColor(
                    when {
                        focused -> bodyInk
                        row.enabled -> bodyInk
                        else -> muted
                    }
                )
                setTypeface(FontManager.current, if (focused) Typeface.BOLD else Typeface.NORMAL)
            }
            valueViews[row.id]?.apply {
                text = valueOf(row.id)
                setTextColor(
                    when {
                        focused -> accent
                        row.enabled -> muted
                        else -> dimmed
                    }
                )
            }
        }
    }

    private fun scrollToSelected(smooth: Boolean) {
        if (screen != Screen.LIST) return
        val target = rowViews[model.selectedId] ?: return
        listScroll.post {
            if (screen != Screen.LIST) return@post
            val viewport = listScroll.height
            if (viewport <= 0) return@post
            val top = target.top
            val bottom = target.bottom
            val current = listScroll.scrollY
            val dest = when {
                top < current -> (top - dp(8)).coerceAtLeast(0)
                bottom > current + viewport - dp(20) -> (bottom - viewport + dp(28)).coerceAtLeast(0)
                else -> -1
            }
            if (dest >= 0) {
                if (smooth) listScroll.smoothScrollTo(0, dest) else listScroll.scrollTo(0, dest)
            }
        }
    }

    // ------------------------------------------------------------------ value / hint text

    private fun titleOf(id: MotionRowId): String = a.getString(motionRowTitleRes(id))

    private fun onOff(value: Boolean): String =
        a.getString(if (value) R.string.garaho_motion_on else R.string.garaho_motion_off)

    private fun unitOf(id: MotionRowId): String = when (id) {
        MotionRowId.RADIUS, MotionRowId.MASK_ICON_SIZE, MotionRowId.DRAWER_MASK_ICON_SIZE -> "dp"
        else -> "ms"
    }

    private fun styleDescription(index: Int): String = styleDescs.getOrElse(index) { "" }.trim()

    private fun maskColorValue(): String {
        val stored = model.values.maskColor
        val resolved = if (stored == MotionSpec.FOLLOW_THEME_COLOR) tileSurface else stored
        val hex = MaskColorPicker.formatHex(resolved)
        return if (stored == MotionSpec.FOLLOW_THEME_COLOR) {
            a.getString(R.string.motion_color_follow_theme) + " (" + hex + ")"
        } else {
            hex
        }
    }

    private fun valueOf(id: MotionRowId): String {
        val v = model.values
        return when (id) {
            MotionRowId.ALL_OFF -> onOff(v.allOff)
            MotionRowId.OPEN_ENABLED -> onOff(v.openEnabled)
            MotionRowId.CLOSE_ENABLED -> onOff(v.closeEnabled)
            MotionRowId.OPEN_ENGINE_MODE -> a.getString(
                if (v.openEngineMode == NativeMotionPolicy.MODE_NATIVE) R.string.garaho_motion_engine_native
                else R.string.garaho_motion_engine_mask
            )
            MotionRowId.CLOSE_ENGINE_MODE -> a.getString(
                if (v.closeEngineMode == NativeMotionPolicy.MODE_NATIVE) R.string.garaho_motion_engine_native
                else R.string.garaho_motion_engine_mask
            )
            MotionRowId.UNLOCK_ENABLED -> onOff(v.unlocked)
            MotionRowId.EDIT_ENABLED -> onOff(v.editEnabled)
            MotionRowId.CUSTOM_CURVE -> onOff(v.customCurve)
            MotionRowId.CURVE_PRESET -> presetLabels.getOrElse(v.preset) { "" }
            MotionRowId.OPEN_DURATION -> a.getString(R.string.garaho_motion_unit_ms, v.duration)
            MotionRowId.CLOSE_DURATION -> a.getString(R.string.garaho_motion_unit_ms, v.closeDuration)
            MotionRowId.RADIUS -> a.getString(R.string.garaho_motion_unit_dp, v.radius)
            MotionRowId.KEEP_CONSTANT_RADIUS -> onOff(v.keepConstantCornerRadius)
            MotionRowId.MASK_ICON_SIZE -> a.getString(R.string.garaho_motion_unit_dp, v.maskIconSizeDp)
            MotionRowId.DRAWER_MASK_ICON_SIZE -> a.getString(R.string.garaho_motion_unit_dp, v.drawerMaskIconSizeDp)
            MotionRowId.SHOW_ICON_OPEN -> onOff(v.showIconOnOpenMask)
            MotionRowId.SHOW_ICON_CLOSE -> onOff(v.showIconOnCloseMask)
            MotionRowId.MASK_DURATION -> a.getString(R.string.garaho_motion_unit_ms, v.maskDurationMs)
            MotionRowId.MASK_COLOR -> maskColorValue()
            MotionRowId.MASK_EXIT_STYLE -> maskExitStyleLabel(v.maskExitStyle)
            MotionRowId.MASK_EXIT_DURATION -> a.getString(R.string.garaho_motion_unit_ms, v.maskExitDurationMs)
            MotionRowId.MASK_EXIT_STATUS -> maskExitStatusLabel()
            MotionRowId.OPEN_STYLE -> openStyleLabels.getOrElse(v.openStyle) { "" }
            MotionRowId.OPEN_TILE_FADE -> onOff(v.openTileFade)
            MotionRowId.CLOSE_STYLE -> closeStyleLabels.getOrElse(v.closeStyle) { "" }
            MotionRowId.FOLLOW_MODE -> a.getString(
                if (v.followMode == MotionSpec.FOLLOW_FORCE) R.string.garaho_motion_follow_force
                else R.string.garaho_motion_follow_smart
            )
            MotionRowId.CLOSE_TILE_FADE -> onOff(v.closeTileFade)
            MotionRowId.NONHOME_OPEN -> nonHomeLabel(v.nonHomeOpen)
            MotionRowId.NONHOME_CLOSE -> nonHomeLabel(v.nonHomeClose)
            MotionRowId.DRAWER_DIM -> onOff(v.drawerDimEnabled)
            MotionRowId.DRAWER_OPEN_STYLE -> drawerStyleLabel(v.drawerOpenStyle)
            MotionRowId.DRAWER_CLOSE_STYLE -> drawerStyleLabel(v.drawerCloseStyle)
            MotionRowId.ENTRANCE_STYLE -> entranceLabels.getOrElse(v.entrance) { "" }
            MotionRowId.RESET -> ""
        }
    }

    /** Shared 5-option label set; open/close rows feed their own option order through the model. */
    private fun nonHomeLabel(id: Int): String = a.getString(
        when (NonHomeAppAnim.fromId(id)) {
            NonHomeAppAnim.SLIDE_UP -> R.string.garaho_motion_nonhome_slide_up
            NonHomeAppAnim.SLIDE_DOWN -> R.string.garaho_motion_nonhome_slide_down
            NonHomeAppAnim.FADE -> R.string.garaho_motion_nonhome_fade
            NonHomeAppAnim.SCALE -> R.string.garaho_motion_nonhome_scale
            NonHomeAppAnim.NONE -> R.string.garaho_motion_nonhome_none
        }
    )

    /** Drawer style labels are shared by the open/close rows; their orders live in the model. */
    private fun drawerStyleLabel(id: Int): String = a.getString(
        when (DrawerAnimStyle.fromId(id)) {
            DrawerAnimStyle.SLIDE_UP -> R.string.garaho_motion_drawer_style_slide_up
            DrawerAnimStyle.SLIDE_DOWN -> R.string.garaho_motion_drawer_style_slide_down
            DrawerAnimStyle.CENTER_SCALE -> R.string.garaho_motion_drawer_style_center_scale
            DrawerAnimStyle.FADE -> R.string.garaho_motion_drawer_style_fade
        }
    )

    private fun maskExitStyleLabel(id: Int): String = a.getString(
        when (MaskExitStyle.fromId(id)) {
            MaskExitStyle.NONE -> R.string.garaho_motion_mask_exit_none
            MaskExitStyle.FADE_OUT -> R.string.garaho_motion_mask_exit_fade_out
            MaskExitStyle.SLIDE_FADE_TOP -> R.string.garaho_motion_mask_exit_slide_top
            MaskExitStyle.SLIDE_FADE_BOTTOM -> R.string.garaho_motion_mask_exit_slide_bottom
            MaskExitStyle.SLIDE_FADE_LEFT -> R.string.garaho_motion_mask_exit_slide_left
            MaskExitStyle.SLIDE_FADE_RIGHT -> R.string.garaho_motion_mask_exit_slide_right
        }
    )

    /** Read-only route readout: system overlay (granted), animation fallback, or instant. */
    private fun maskExitStatusLabel(): String {
        val route = MaskExitPolicy.route(prefs, MaskExitController.overlayGranted(a))
        return a.getString(
            when (route) {
                MaskExitPolicy.Route.OVERLAY -> R.string.garaho_motion_mask_exit_status_overlay
                MaskExitPolicy.Route.FALLBACK_ANIMATION -> R.string.garaho_motion_mask_exit_status_fallback
                MaskExitPolicy.Route.INSTANT -> R.string.garaho_motion_mask_exit_status_instant
            }
        )
    }

    private fun noteAfter(id: MotionRowId): String? {
        val text = when (id) {
            MotionRowId.ALL_OFF -> a.getString(R.string.motion_all_off_hint)
            MotionRowId.CLOSE_ENGINE_MODE ->
                if (model.values.openEngineMode == NativeMotionPolicy.MODE_NATIVE ||
                    model.values.closeEngineMode == NativeMotionPolicy.MODE_NATIVE) {
                    a.getString(R.string.garaho_motion_engine_native_hint)
                } else null
            MotionRowId.EDIT_ENABLED -> a.getString(R.string.motion_edit_hint)
            MotionRowId.CURVE_PRESET -> a.getString(R.string.motion_timing_hint)
            MotionRowId.KEEP_CONSTANT_RADIUS -> a.getString(R.string.motion_keep_constant_radius_hint)
            MotionRowId.MASK_COLOR -> a.getString(R.string.motion_overlay_hint)
            MotionRowId.OPEN_STYLE -> styleDescription(model.values.openStyle)
            MotionRowId.CLOSE_STYLE -> styleDescription(model.values.closeStyle)
            MotionRowId.DRAWER_DIM -> a.getString(R.string.motion_drawer_layered_hint)
            else -> null
        }
        return text?.takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------------ screens and softkeys

    private fun switchTo(next: Screen) {
        screen = next
        listScroll.visibility = if (next == Screen.LIST) View.VISIBLE else View.GONE
        numberPanel.visibility = if (next == Screen.NUMBER) View.VISIBLE else View.GONE
        resetPanel.visibility = if (next == Screen.RESET) View.VISIBLE else View.GONE

        when (next) {
            Screen.LIST -> {
                titleTv.text = a.getString(R.string.motion_settings)
                rebuildList()
            }
            Screen.NUMBER -> {
                titleTv.text = titleOf(numberRow ?: MotionRowId.OPEN_DURATION)
                updateNumberPanel()
            }
            Screen.RESET -> {
                titleTv.text = a.getString(R.string.reset_default)
                updateResetPanel()
            }
        }
        syncSoftkeys()
        if (next == Screen.LIST) scrollToSelected(smooth = false)
    }

    private fun syncSoftkeys() {
        val labels = if (screen == Screen.LIST) {
            SoftkeyLabels(
                leftTop = "",
                leftBottom = "",
                center = a.getString(R.string.garaho_motion_edit),
                rightTop = a.getString(R.string.motion_save),
                rightBottom = a.getString(R.string.z_cancel)
            )
        } else {
            SoftkeyLabels(
                leftTop = "",
                leftBottom = "",
                center = a.getString(R.string.garaho_motion_apply),
                rightTop = "",
                rightBottom = a.getString(R.string.z_cancel)
            )
        }
        dialog.syncSoftkeys(SoftkeyScene.SETTINGS, labels)
    }

    // ------------------------------------------------------------------ list mode input

    private fun onListRepeat(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
        GarahoKey.DPAD_UP -> {
            if (model.move(-1)) moveSelectionUi(repeatCount)
            true
        }
        GarahoKey.DPAD_DOWN -> {
            if (model.move(1)) moveSelectionUi(repeatCount)
            true
        }
        GarahoKey.DPAD_LEFT -> {
            adjustCurrent(-1, repeatCount)
            true
        }
        GarahoKey.DPAD_RIGHT -> {
            adjustCurrent(1, repeatCount)
            true
        }
        else -> false
    }

    private fun onListShort(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK -> {
            handleActivation(model.activate())
            true
        }
        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            cancelAndClose()
            true
        }
        GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> {
            saveAndClose()
            true
        }
        else -> false
    }

    private fun moveSelectionUi(repeatCount: Int) {
        updateHighlight()
        scrollToSelected(smooth = repeatCount == 0)
    }

    private fun adjustCurrent(direction: Int, repeatCount: Int) {
        if (model.adjust(direction, repeatCount)) commitChangedValues()
    }

    private fun onRowClicked(id: MotionRowId) {
        if (screen != Screen.LIST) return
        if (!model.select(id)) return
        updateHighlight()
        handleActivation(model.activate())
    }

    private fun handleActivation(action: MotionActivation) {
        when (action) {
            MotionActivation.NONE -> Unit
            MotionActivation.CHANGED -> commitChangedValues()
            MotionActivation.EDIT_NUMBER -> openNumberEditor()
            MotionActivation.PICK_COLOR -> pickMaskColor()
            MotionActivation.CONFIRM_RESET -> openResetConfirm()
        }
    }

    private fun commitChangedValues() {
        persistInline()
        rebuildList()
        scrollToSelected(smooth = false)
    }

    // ------------------------------------------------------------------ persistence

    private fun persistInline() {
        if (!recorded) {
            if (a is Home && a.p === prefs) SettingsHistory.recordCurrent(a)
            recorded = true
        }
        val wasAllOff = prefs.getBoolean(MOTION_ALL_OFF_KEY, false)
        persistMotionValues(spec, prefs, model.values)
        if (wasAllOff != model.values.allOff && a is Home && a.p === prefs) a.allOffChanged()
    }

    private fun saveAndClose() {
        persistInline()
        dialog.dismiss()
    }

    private fun restoreOpened() {
        val wasAllOff = prefs.getBoolean(MOTION_ALL_OFF_KEY, false)
        restoreMotionSnapshot(openedSpec, prefs, openedValues)
        if (wasAllOff != openedValues.allOff && a is Home && a.p === prefs) a.allOffChanged()
    }

    private fun cancelAndClose() {
        restoreOpened()
        dialog.dismiss()
    }

    // ------------------------------------------------------------------ exact numeric input

    private fun openNumberEditor() {
        val id = model.selectedId
        val range = motionNumberRange(id) ?: return
        numberRow = id
        numberEntry = MotionNumberEntry(range, motionNumberValue(model.values, id), motionNumberStep(id, 0))
        numberErrorTv.visibility = View.GONE
        numberErrorTv.text = ""
        switchTo(Screen.NUMBER)
    }

    private fun updateNumberPanel() {
        val entry = numberEntry ?: return
        numberValueTv.text = entry.text.ifEmpty { "—" }
        numberRangeTv.text = a.getString(
            R.string.garaho_motion_number_range,
            entry.range.first,
            entry.range.last
        ) + "  " + unitOf(numberRow ?: MotionRowId.OPEN_DURATION)
        numberHintTv.text = a.getString(R.string.garaho_motion_number_hint)
    }

    private fun clearNumberError() {
        if (numberErrorTv.visibility != View.GONE) numberErrorTv.visibility = View.GONE
    }

    private fun onNumberRepeat(key: GarahoKey, repeatCount: Int): Boolean {
        val id = numberRow ?: return false
        val entry = numberEntry ?: return false
        val step = motionNumberStep(id, repeatCount)
        return when (key) {
            GarahoKey.DPAD_UP, GarahoKey.DPAD_RIGHT -> {
                entry.bump(1, step)
                clearNumberError()
                updateNumberPanel()
                true
            }
            GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT -> {
                entry.bump(-1, step)
                clearNumberError()
                updateNumberPanel()
                true
            }
            else -> false
        }
    }

    private fun onNumberShort(key: GarahoKey): Boolean = when {
        key == GarahoKey.OK || key == GarahoKey.SOFT_LEFT_TOP || key == GarahoKey.SOFT_RIGHT_TOP -> {
            applyNumberEntry()
            true
        }
        key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM -> {
            closeNumberEditor()
            true
        }
        key.isDigit -> {
            numberEntry?.digit(key.digitValue)
            clearNumberError()
            updateNumberPanel()
            true
        }
        key == GarahoKey.STAR -> {
            numberEntry?.clear()
            clearNumberError()
            updateNumberPanel()
            true
        }
        key == GarahoKey.POUND -> {
            numberEntry?.delete()
            clearNumberError()
            updateNumberPanel()
            true
        }
        else -> false
    }

    private fun applyNumberEntry() {
        val id = numberRow ?: return
        val entry = numberEntry ?: return
        val value = entry.parsed
        if (value == null) {
            numberErrorTv.text = a.getString(
                R.string.garaho_motion_number_invalid,
                entry.range.first,
                entry.range.last
            )
            numberErrorTv.visibility = View.VISIBLE
            return
        }
        val changed = model.setNumber(id, value)
        numberRow = null
        numberEntry = null
        if (changed) persistInline()
        switchTo(Screen.LIST)
    }

    private fun closeNumberEditor() {
        numberRow = null
        numberEntry = null
        switchTo(Screen.LIST)
    }

    // ------------------------------------------------------------------ color picker

    private fun pickMaskColor() {
        MaskColorPicker.show(a, prefs, model.values.maskColor, tileSurface) { chosen ->
            if (model.setMaskColor(chosen)) {
                persistInline()
                if (screen == Screen.LIST) {
                    rebuildList()
                    scrollToSelected(smooth = false)
                }
            }
        }
    }

    // ------------------------------------------------------------------ reset confirmation

    private fun openResetConfirm() {
        resetChoice = 0
        switchTo(Screen.RESET)
    }

    private fun updateResetPanel() {
        resetPromptTv.text = a.getString(R.string.garaho_motion_reset_confirm)
        resetHintTv.text = a.getString(R.string.garaho_motion_reset_hint)
        styleResetOptions()
    }

    private fun styleResetOptions() {
        fun style(view: TextView, selected: Boolean) {
            DialogFocus.applyRow(view, selected, md2RowFocus, 0f, density)
            view.setTypeface(FontManager.current, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
        style(resetCancelTv, resetChoice == 0)
        style(resetConfirmTv, resetChoice == 1)
    }

    private fun setResetChoice(value: Int) {
        val next = value.coerceIn(0, 1)
        if (next == resetChoice) return
        resetChoice = next
        styleResetOptions()
    }

    private fun onResetRepeat(key: GarahoKey): Boolean = when (key) {
        GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> {
            setResetChoice(0)
            true
        }
        GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> {
            setResetChoice(1)
            true
        }
        else -> false
    }

    private fun onResetShort(key: GarahoKey): Boolean = when (key) {
        GarahoKey.OK, GarahoKey.SOFT_LEFT_TOP, GarahoKey.SOFT_RIGHT_TOP -> {
            if (resetChoice == 1) performReset() else switchTo(Screen.LIST)
            true
        }
        GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
            switchTo(Screen.LIST)
            true
        }
        GarahoKey.DIGIT_1 -> {
            setResetChoice(0)
            true
        }
        GarahoKey.DIGIT_2 -> {
            setResetChoice(1)
            true
        }
        else -> false
    }

    /** Mirrors Reset.confirm(Group.MOTION) without a touch-only AlertDialog in the middle. */
    private fun performReset() {
        val home = a as? Home
        if (home == null) {
            switchTo(Screen.LIST)
            return
        }
        val editor = home.p.edit()
        for (key in home.p.all.keys) if (Reset.matches(Reset.Group.MOTION, key)) editor.remove(key)
        editor.apply()
        dialog.dismiss()
        home.recreate()
    }
}

/** Localized row titles for all 26 editor rows (the only title source used by the list). */
internal fun motionRowTitleRes(id: MotionRowId): Int = when (id) {
    MotionRowId.ALL_OFF -> R.string.motion_all_off
    MotionRowId.OPEN_ENABLED -> R.string.motion_open_enabled
    MotionRowId.CLOSE_ENABLED -> R.string.motion_close_enabled
    MotionRowId.OPEN_ENGINE_MODE -> R.string.garaho_motion_open_engine_mode
    MotionRowId.CLOSE_ENGINE_MODE -> R.string.garaho_motion_close_engine_mode
    MotionRowId.UNLOCK_ENABLED -> R.string.motion_unlock
    MotionRowId.EDIT_ENABLED -> R.string.backup_motion_edit_enabled
    MotionRowId.CUSTOM_CURVE -> R.string.motion_custom_curve
    MotionRowId.CURVE_PRESET -> R.string.motion_curve
    MotionRowId.OPEN_DURATION -> R.string.motion_duration
    MotionRowId.CLOSE_DURATION -> R.string.motion_close_duration
    MotionRowId.RADIUS -> R.string.motion_radius
    MotionRowId.KEEP_CONSTANT_RADIUS -> R.string.motion_keep_constant_radius
    MotionRowId.MASK_ICON_SIZE -> R.string.settings_v2_home_mask_icon_size
    MotionRowId.DRAWER_MASK_ICON_SIZE -> R.string.settings_v2_drawer_mask_icon_size
    MotionRowId.SHOW_ICON_OPEN -> R.string.motion_show_icon_on_open_mask
    MotionRowId.SHOW_ICON_CLOSE -> R.string.motion_show_icon_on_close_mask
    MotionRowId.MASK_DURATION -> R.string.motion_mask_duration
    MotionRowId.MASK_COLOR -> R.string.motion_mask_color
    MotionRowId.MASK_EXIT_STYLE -> R.string.garaho_motion_mask_exit_style
    MotionRowId.MASK_EXIT_DURATION -> R.string.garaho_motion_mask_exit_duration
    MotionRowId.MASK_EXIT_STATUS -> R.string.garaho_motion_mask_exit_status
    MotionRowId.OPEN_STYLE -> R.string.motion_open
    MotionRowId.OPEN_TILE_FADE -> R.string.motion_open_tile_fade
    MotionRowId.CLOSE_STYLE -> R.string.motion_close
    MotionRowId.FOLLOW_MODE -> R.string.motion_follow_mode
    MotionRowId.CLOSE_TILE_FADE -> R.string.motion_close_tile_fade
    MotionRowId.NONHOME_OPEN -> R.string.garaho_motion_nonhome_open
    MotionRowId.NONHOME_CLOSE -> R.string.garaho_motion_nonhome_close
    MotionRowId.DRAWER_DIM -> R.string.motion_drawer_layered
    MotionRowId.DRAWER_OPEN_STYLE -> R.string.garaho_motion_drawer_open_style
    MotionRowId.DRAWER_CLOSE_STYLE -> R.string.garaho_motion_drawer_close_style
    MotionRowId.ENTRANCE_STYLE -> R.string.garaho_motion_entrance
    MotionRowId.RESET -> R.string.reset_default
}
