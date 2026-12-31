package zes.grh.garaho

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.ui.settings.DialogCorners
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Keypad-native Vertical List Context Menu.
 * - Always a clean vertical list (NEVER grid/radial)
 * - Header displays item icon + full name
 * - Up/Down step, Left/Right page scroll, OK execute, Back close, 1..9 direct select
 * - Built-in anti-bleedthrough guard: ignores unmatched ACTION_UP from the long-OK that opened the menu
 * - Destructive actions support inline keypad confirmation dialog
 */
class ContextMenuDialog(
    private val activity: Activity,
    private val keyConfig: KeyConfig,
    private val title: String,
    private val icon: Drawable?,
    private val surfaceColor: Int,
    private val inkColor: Int,
    private val accentColor: Int,
    /** Home long-press / desktop menus opt in to the shared panel open/close animation;
     *  Settings and choice pickers keep 0ms instant transitions (default false). */
    private val animatePanel: Boolean = false,
    private val onDismissCallback: (() -> Unit)? = null
) {
    data class MenuItem(
        val label: String,
        val destructive: Boolean = false,
        val confirmPrompt: String? = null,
        /** `null` = plain action row; `true`/`false` = single-choice row with a trailing radio. */
        val selected: Boolean? = null,
        val action: () -> Unit,
        /**
         * Exact shaping locale for this row's label. Language options set it to their own
         * BCP-47 locale so native endonyms (e.g. `繁體中文（中國香港）`) render with their
         * native Han glyphs even while the UI language is English or Japanese. `null` keeps
         * the dialog's UI text locale.
         */
        val textLocale: Locale? = null
    )

    private val items = mutableListOf<MenuItem>()
    private val rows = mutableListOf<TextView>()
    private val rowRoots = mutableListOf<LinearLayout>()
    private val rowIndicators = mutableListOf<View>()
    private val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
    // Full-screen menus follow the shared Follow-Home backdrop edge-to-edge (transparent
    // root/header with follow-home ink tokens); solid mode keeps the caller's App-UI colours.
    private val followBackdrop: Boolean = InternalBackdropPolicy.isFollowHome(prefs)
    private val uiTokens = InternalBackdropPolicy.resolveTokens(
        prefs,
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    )
    private val effectSurface = if (followBackdrop) uiTokens.surface else surfaceColor
    private val effectInk = if (followBackdrop) uiTokens.ink else inkColor
    private val effectAccent = if (followBackdrop) uiTokens.accent else accentColor
    private val dangerInk = DialogFocus.ensureContrast(0xFFDC2626.toInt(), effectSurface, DialogFocus.MIN_TEXT_CONTRAST)
    private val accentInk = DialogFocus.ensureContrast(effectAccent, effectSurface, DialogFocus.MIN_TEXT_CONTRAST)
    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()
    private val dark = DialogFocus.isDarkSurface(effectSurface)
    private val focusPalette = DialogFocus.palette(effectSurface, effectAccent, effectInk, dark)

    /** Focus corners follow the shared Window Corner Radius, clamped to the row height (no pill mismatch). */
    private fun focusCorner(): Float =
        minOf(DialogCorners.radiusPx(prefs, d), dp(36) * 0.5f)

    private var selectedIndex = 0
    private lateinit var scrollView: ScrollView
    private lateinit var listBox: LinearLayout

    fun add(label: String, destructive: Boolean = false, confirmPrompt: String? = null, action: () -> Unit): ContextMenuDialog {
        items.add(MenuItem(label, destructive, confirmPrompt, null, action))
        return this
    }

    /**
     * Adds a single-choice row. A right-aligned [Md2RadioView] marks the current option; the
     * label itself stays plain (the old check-mark text prefixes are gone).
     *
     * [textLocale] is optional and only pins the row's [TextView.textLocale] (default
     * `null`): language options pass their exact locale so universal native endonyms shape
     * correctly under any UI locale. Rows with a pinned locale also stay single-line at 320dp.
     */
    fun addChoice(
        label: String,
        selected: Boolean,
        textLocale: Locale? = null,
        action: () -> Unit
    ): ContextMenuDialog {
        items.add(
            MenuItem(
                label, destructive = false, confirmPrompt = null, selected = selected,
                action = action, textLocale = textLocale
            )
        )
        return this
    }

    private val dialog = KeypadDialog(activity, keyConfig).apply {
        keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                when (key) {
                    GarahoKey.DPAD_UP -> { moveSelection(-1); return true }
                    GarahoKey.DPAD_DOWN -> { moveSelection(1); return true }
                    GarahoKey.DPAD_LEFT -> { moveSelection(-5); return true }
                    GarahoKey.DPAD_RIGHT -> { moveSelection(5); return true }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { triggerSelected(); return true }
                    GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> { dismiss(); return true }
                    else -> {
                        if (key.isDigit && key.digitValue in 1..9) {
                            val idx = key.digitValue - 1
                            if (idx in items.indices) {
                                selectedIndex = idx
                                updateHighlight()
                                triggerSelected()
                                return true
                            }
                        }
                        return false
                    }
                }
            }
        }
    }

    private fun moveSelection(delta: Int) {
        if (items.isEmpty()) return
        selectedIndex = (selectedIndex + delta).coerceIn(0, items.lastIndex)
        updateHighlight()
    }

    private fun updateHighlight() {
        for (i in rowRoots.indices) {
            val active = i == selectedIndex
            val destructive = items[i].destructive
            val tone = if (destructive) 0xFFDC2626.toInt() else effectAccent
            val row = rowRoots[i]
            row.background = if (active) GradientDrawable().apply {
                setColor(ColorUtils.setAlphaComponent(tone, if (dark) 41 else 31))
                cornerRadius = 0f
            } else null
            row.isActivated = false
            row.isSelected = false
            row.isPressed = false
            val indicator = rowIndicators[i]
            // Active rows use the tonal wash (plus radio on choice lists); no left accent rail.
            indicator.visibility = View.GONE
            indicator.setBackgroundColor(tone)
            rows[i].setTextColor(if (destructive) dangerInk else effectInk)
        }
        val cur = rowRoots.getOrNull(selectedIndex) ?: return
        fun applyScroll() {
            val top = cur.top
            val bottom = cur.bottom
            val sy = scrollView.scrollY
            val vh = scrollView.height
            if (vh <= 0) return
            var target = sy
            if (top < sy) target = top
            else if (bottom > sy + vh) target = bottom - vh
            if (target != sy) scrollView.scrollTo(0, target)
        }
        // Layout is already established for keypad events; scroll immediately so the
        // selected row is never left half-cut waiting for a posted runnable.
        if (scrollView.height > 0) applyScroll() else scrollView.post { applyScroll() }
    }

    private fun triggerSelected() {
        val item = items.getOrNull(selectedIndex) ?: return
        if (item.confirmPrompt != null) {
            showConfirm(item.label, item.confirmPrompt) {
                dialog.dismiss()
                item.action()
            }
        } else {
            dialog.dismiss()
            item.action()
        }
    }

    private fun showConfirm(heading: String, message: String, onYes: () -> Unit) {
        val okTxt = activity.getString(zes.grh.R.string.gui_dlg_confirm)
        val noTxt = activity.getString(zes.grh.R.string.gui_dlg_cancel)
        var chosen = 0 // 0 = Cancel (safe default), 1 = Confirm
        lateinit var btnNo: TextView
        lateinit var btnYes: TextView

        val confirmDlg = KeypadDialog(activity, keyConfig)
        confirmDlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                when (key) {
                    GarahoKey.DPAD_UP, GarahoKey.DPAD_LEFT -> { chosen = 0; syncBtns(btnNo, btnYes, chosen); return true }
                    GarahoKey.DPAD_DOWN, GarahoKey.DPAD_RIGHT -> { chosen = 1; syncBtns(btnNo, btnYes, chosen); return true }
                    else -> return false
                }
            }
            override fun onShortPress(key: GarahoKey): Boolean {
                when (key) {
                    GarahoKey.OK -> { confirmDlg.dismiss(); if (chosen == 1) onYes(); return true }
                    GarahoKey.DIGIT_1, GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { confirmDlg.dismiss(); return true }
                    GarahoKey.DIGIT_2 -> { confirmDlg.dismiss(); onYes(); return true }
                    else -> return false
                }
            }
        }
        confirmDlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val rootWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)
            setPadding(dp(16), dp(24), dp(16), dp(16))
            gravity = Gravity.CENTER_VERTICAL
        }
        box.addView(TextView(activity).apply {
            text = heading
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(effectInk)
            setPadding(0, 0, 0, dp(8))
        })
        box.addView(TextView(activity).apply {
            text = message
            textSize = UiTypography.ROW_SP
            typeface = FontManager.current
            setTextColor(effectInk)
            setLineSpacing(0f, 1.1f)
            setPadding(0, 0, 0, dp(18))
        })
        btnNo = TextView(activity).apply {
            text = "1. $noTxt"
            textSize = UiTypography.BUTTON_SP
            typeface = FontManager.current
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { confirmDlg.dismiss() }
            DialogFocus.stripNativeFocus(this)
        }
        btnYes = TextView(activity).apply {
            text = "2. $okTxt"
            textSize = UiTypography.BUTTON_SP
            typeface = FontManager.current
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { confirmDlg.dismiss(); onYes() }
            DialogFocus.stripNativeFocus(this)
        }
        box.addView(btnNo, LinearLayout.LayoutParams(-1, -2))
        box.addView(btnYes, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        syncBtns(btnNo, btnYes, chosen)
        rootWrap.addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
        val soft = SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)).apply {
            applyTheme(effectSurface, effectInk, effectAccent)
        }
        rootWrap.addView(soft, LinearLayout.LayoutParams(-1, -2))
        confirmDlg.setContentView(rootWrap)
        confirmDlg.configureFullscreenWindow(effectSurface)
        confirmDlg.bindSoftkeyBar(soft)
        confirmDlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MENU))
        confirmDlg.show()
    }

    private fun syncBtns(no: TextView, yes: TextView, chosen: Int) {
        val corner = focusCorner()
        DialogFocus.applyRow(no, chosen == 0, focusPalette, corner, d)
        DialogFocus.applyRow(yes, chosen == 1, focusPalette, corner, d)
        no.setTextColor(if (chosen == 0) focusPalette.content else effectInk)
        yes.setTextColor(if (chosen == 1) focusPalette.content else accentInk)
    }

    fun show(desktopPanel: Boolean = false) {
        if (items.isEmpty()) return
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)
        }

        // Unified MD2 surface: flat App Bar (no tinted block, no header divider) + same canvas + bottom bar.
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            setBackgroundColor(if (followBackdrop) Color.TRANSPARENT else effectSurface)
        }
        if (icon != null) {
            val iv = ImageView(activity).apply { setImageDrawable(icon) }
            header.addView(iv, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) })
        }
        val titleTv = TextView(activity).apply {
            text = title
            textSize = UiTypography.PAGE_TITLE_SP
            typeface = UiTypography.headingFace()
            setTextColor(effectInk)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        header.addView(titleTv, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        // Vertical list: 52dp rows, 16dp keylines, no row hairlines, flat tonal focus.
        listBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(8))
            DialogFocus.blockDescendantFocus(this)
        }
        rows.clear(); rowRoots.clear(); rowIndicators.clear()
        for (i in items.indices) {
            val rowRoot = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                // Text aligns directly to the 16dp horizontal keyline (no left indicator rail).
                setPadding(dp(16), 0, dp(16), 0)
                setOnClickListener {
                    selectedIndex = i
                    updateHighlight()
                    triggerSelected()
                }
                DialogFocus.stripNativeFocus(this)
                if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
            }
            val indicator = View(activity).apply {
                visibility = View.GONE
                setBackgroundColor(if (items[i].destructive) 0xFFDC2626.toInt() else effectAccent)
            }
            rowRoot.addView(indicator, LinearLayout.LayoutParams(dp(3), dp(24)).apply {
                leftMargin = dp(6); rightMargin = dp(7)
            })
            val tv = TextView(activity).apply {
                text = items[i].label
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
                setLineSpacing(0f, 1.05f)
                minimumHeight = dp(52)
                // Locale-pinned language options are short native endonyms and must stay on
                // one line at 320dp; generic menu rows may still wrap to two lines.
                maxLines = if (items[i].textLocale != null) 1 else 2
                ellipsize = TextUtils.TruncateAt.END
            }
            items[i].textLocale?.let { tv.textLocale = it }
            rowRoot.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
            if (items[i].selected != null) {
                val radio = Md2RadioView(activity).apply {
                    applyColors(effectAccent, effectInk)
                    selectedState = items[i].selected == true
                }
                rowRoot.addView(radio, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(10) })
            }
            rows.add(tv); rowRoots.add(rowRoot); rowIndicators.add(indicator)
            listBox.addView(rowRoot, LinearLayout.LayoutParams(-1, -2))
        }
        scrollView = ScrollView(activity).apply {
            isFillViewport = false
            addView(listBox, ViewGroup.LayoutParams(-1, -2))
            clipToPadding = false
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scrollView, LinearLayout.LayoutParams(-1, 0, 1f))

        // Bottom Softkey Bar
        val soft = SoftkeyBarView(activity, activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)).apply {
            applyTheme(effectSurface, effectInk, effectAccent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))

        dialog.setContentView(root)
        dialog.setOnDismissListener { onDismissCallback?.invoke() }
        dialog.configureFullscreenWindow(effectSurface)
        dialog.bindSoftkeyBar(soft)
        // Exact bottom inset = active softkey bar/navigation height + 16dp breathing room.
        // A positive fallback (64dp) protects against an OEM returning a zero nav-bar
        // dimension before the window is attached, which previously left the last row cut.
        val barPx = runCatching {
            val sc = SoftkeyConfig(prefs)
            val eff = OemSoftkeyBridge.effectiveEngine(activity, sc, dialog.window)
            if (eff == SoftkeyBarEngine.OEM_NATIVE) OemSoftkeyBridge.systemNavBarHeightPx(activity)
            else soft.reservedHeightPx()
        }.getOrNull()?.takeIf { it > 0 } ?: dp(64)
        listBox.setPadding(0, dp(4), 0, barPx + dp(16))
        scrollView.clipToPadding = false
        dialog.syncSoftkeys(SoftkeyScene.MENU, SoftkeyBarView.defaultLabels(activity, SoftkeyScene.MENU))
        // Seed focus/highlight on the active single-choice row (addChoice(selected = true)) so
        // reopening a picker lands on the saved choice instead of always the first row
        // (e.g. the language picker must highlight the explicit locale, not Follow System).
        items.indexOfFirst { it.selected == true }.takeIf { it >= 0 }?.let { selectedIndex = it }
        updateHighlight()
        // Home long-press and desktop-edit menus opt in to the shared PanelMotion open/close
        // styles; Settings and choice pickers keep 0ms instant transitions (animatePanel=false).
        if (animatePanel) PanelMotion.apply(dialog, prefs) else PanelMotion.applyInstant(dialog)
        dialog.show()
        // KeypadDialog.onStart pins the whole dialog tree to the UI text locale during show();
        // re-assert the per-row locales afterwards so native endonyms keep their own glyphs.
        applyRowTextLocales()
    }

    /**
     * Applies each row's optional [MenuItem.textLocale]. Called after [dialog] has started, so
     * it wins over the window-wide UI locale pin from `KeypadDialog.onStart`.
     */
    private fun applyRowTextLocales() {
        for (i in rows.indices) {
            val locale = items.getOrNull(i)?.textLocale ?: continue
            if (rows[i].textLocale != locale) rows[i].textLocale = locale
        }
    }
}
