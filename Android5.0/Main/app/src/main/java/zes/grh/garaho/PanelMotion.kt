package zes.grh.garaho

import android.app.ActivityOptions
import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import zes.grh.R
import zes.grh.core.anim.Fx
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.NativeOpenStyle
import zes.grh.core.anim.NativeReturnStyle

/**
 * Shared open/close styles for the top-level panel screens: Settings main, Control Center,
 * Weather Detail and Music Control (via DetailTransitions' main-panel route), notifications,
 * SetupWizard, Drawer search and Home's panel return window animation.
 *
 * Normal app launches and the calendar detail use the separate App Open/Return styles through
 * [widgetStyle] / [applyWidget]. Weather Detail and Music Control also keep an explicit
 * origin-anchored App open style (icon/reveal/bottom) and the launcher Mask motion on their
 * existing route; only their default route takes this panel pair.
 */
internal object PanelMotion {
    const val OPEN = "motion.panelOpenStyle"
    const val CLOSE = "motion.panelCloseStyle"

    /**
     * The pair of WindowManager animations used by the top-level panel screens (Settings main,
     * Control Center, Weather Detail, Music Control, notifications, SetupWizard, Drawer search,
     * Home panel return).
     *
     * [enterLabel]/[exitLabel] are the user-facing option labels of the independent
     * "面板打开样式 / 面板关闭样式" rows. They are a symmetric pair per style (slide-in /
     * slide-out, zoom-in / zoom-out, ...) and are intentionally separate from the Native
     * open/return labels in `native_window.xml`, which still drive the Home/desktop targets.
     */
    enum class Style(val id: Int, val enterLabel: Int, val exitLabel: Int = enterLabel) {
        VERTICAL(0, R.string.panel_slide_in, R.string.panel_slide_out),
        CENTER(1, R.string.panel_zoom_in, R.string.panel_zoom_out),
        SIDE(2, R.string.panel_side_in, R.string.panel_side_out),
        FADE(3, R.string.panel_fade_in, R.string.panel_fade_out),
        NONE(4, R.string.settings_v2_nonhome_none),
        SYSTEM(5, R.string.native_system)
    }

    /** Fallback for an unknown persisted id: the factory Bottom Slide-In / Bottom Slide-Out pair. */
    val DEFAULT = Style.VERTICAL

    fun defaultFor(key: String): Style {
        val id = if (key == OPEN) FactoryDefaults.PANEL_OPEN_STYLE else FactoryDefaults.PANEL_CLOSE_STYLE
        return Style.entries.firstOrNull { it.id == id } ?: DEFAULT
    }
    fun selection(p: SharedPreferences, key: String): Style {
        val fallback = defaultFor(key)
        return Style.entries.getOrNull(p.getInt(key, fallback.id)) ?: fallback
    }

    fun effective(p: SharedPreferences, key: String): Style =
        if (!Fx.enabled(p) || NativeMotionPolicy.isLowPerf(p)) Style.NONE else selection(p, key)

    fun apply(dialog: Dialog, p: SharedPreferences, instantEntry: Boolean = false) {
        set(dialog, if (instantEntry) Style.NONE else effective(p, OPEN), effective(p, CLOSE))
    }

    /**
     * Enter/exit pair for the **main-panel detail route** (Weather Detail, Music Control).
     *
     * It reads the same panel styles as [apply], but keeps the existing per-direction switches
     * ("开启软件动画" / "返回桌面动画" = `motion.openEnabled` / `motion.closeEnabled`) plus the
     * global all-off / low-perf overrides: absent switches default ON, so a fresh install gets
     * the factory Bottom Slide-In / Bottom Slide-Out pair. Explicitly disabling one direction
     * still yields the 0ms NONE for that direction (saved prefs honoured).
     *
     * A direction explicitly switched to the launcher Mask engine keeps NONE here: the mask
     * animation is drawn by DetailTransitions itself, exactly as before.
     */
    fun detailPair(p: SharedPreferences): Pair<Style, Style> {
        val enter = if (NativeMotionPolicy.isNativeOpen(p) && MusicAnimationPolicy.openPrefEnabled(p))
            effective(p, OPEN) else Style.NONE
        val exit = if (NativeMotionPolicy.isNativeClose(p) && MusicAnimationPolicy.closePrefEnabled(p))
            effective(p, CLOSE) else Style.NONE
        return Pair(enter, exit)
    }

    /** Applies an explicit enter/exit style pair (used by the main-panel detail route). */
    fun applyPair(dialog: Dialog, enter: Style, exit: Style) {
        set(dialog, enter, exit)
    }

    /** Settings sub-pages and sub-dialogs open/close directly with no transition animation. */
    fun applyInstant(dialog: Dialog) {
        set(dialog, Style.NONE, Style.NONE)
    }

    /** Dialog windows can't take an ActivityOptions bundle. WindowManager applies the pair. */
    private fun set(dialog: Dialog, enter: Style, exit: Style) {
        val win = dialog.window ?: return
        if (enter == Style.NONE && exit == Style.NONE) {
            win.setWindowAnimations(0)
            return
        }
        val styles = dialog.context.resources.obtainTypedArray(R.array.panel_window_styles)
        try {
            win.setWindowAnimations(styles.getResourceId(enter.id * Style.entries.size + exit.id, 0))
        } finally {
            styles.recycle()
        }
    }

    // Widget pages use the application direction switches, never the panel preferences.
    fun widgetStyle(p: SharedPreferences, opening: Boolean): Style {
        if (!Fx.enabled(p) || NativeMotionPolicy.isLowPerf(p)) return Style.NONE
        if (opening) {
            if (!NativeMotionPolicy.isNativeOpen(p) || !NativeMotionPolicy.isOpenEnabled(p)) return Style.NONE
            return when (NativeMotionPolicy.openStyle(p)) {
                NativeOpenStyle.SYSTEM -> Style.SYSTEM
                NativeOpenStyle.SLIDE -> Style.VERTICAL
                NativeOpenStyle.CENTER, NativeOpenStyle.ICON, NativeOpenStyle.REVEAL, NativeOpenStyle.BOTTOM -> Style.CENTER
            }
        }
        if (!NativeMotionPolicy.isNativeClose(p) || !NativeMotionPolicy.isCloseEnabled(p)) return Style.NONE
        return when (NativeMotionPolicy.returnStyle(p)) {
            NativeReturnStyle.HOME -> Style.VERTICAL
            NativeReturnStyle.TASK -> Style.SIDE
            NativeReturnStyle.CENTER -> Style.CENTER
        }
    }

    fun applyWidget(dialog: Dialog, p: SharedPreferences, anchored: Boolean) {
        val enter = if (anchored) Style.NONE else widgetStyle(p, true)
        set(dialog, enter, widgetStyle(p, false))
    }

    fun notificationOptions(context: Context, style: Style): android.os.Bundle? {
        val res = when (style) {
            Style.VERTICAL -> R.anim.panel_bottom_enter
            Style.CENTER -> R.anim.panel_center_enter
            Style.SIDE -> android.R.anim.slide_in_left
            Style.FADE -> android.R.anim.fade_in
            Style.NONE, Style.SYSTEM -> return null
        }
        return ActivityOptions.makeCustomAnimation(context, res, R.anim.anim_stay_260).toBundle()
    }

    fun notificationReturn(style: Style, system: Int): Int = when (style) {
        Style.VERTICAL -> R.style.PanelReturnVertical
        Style.CENTER -> R.style.PanelReturnCenter
        Style.SIDE -> R.style.PanelReturnSide
        Style.FADE -> R.style.PanelReturnFade
        Style.NONE -> R.style.PanelReturnNone
        Style.SYSTEM -> system
    }
}

/**
 * Dialog-window navigation-bar veil policy for full-screen panels (pure JVM, unit-testable).
 *
 * ## Why this exists
 * Every full-screen [zes.grh.core.keypad.KeypadDialog] is a dialog window that spans the whole
 * 480x854 display (`mFrame=[0,0][480,854]`) while its content is fitted above the OEM softkey
 * bar (0..758 on F-03L/KYF42/KYF31). Because `FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS` is set,
 * Android's DecorView adds its own navigation-bar `ColorView` to the dialog window and paints
 * it with `Window.navigationBarColor`. `SystemBarsHelper.dialogSpec` requests
 * `Color.BLACK` there whenever the OEM native bar owns the bottom strip, so the dialog
 * window itself carries a 96px black strip at its bottom edge. At rest the static system
 * `NavigationBar` window is drawn on top of it (so it is hidden), but a PanelMotion window
 * animation (bottom slide-in/out, center zoom, ...) transforms the whole dialog window —
 * including its own black navigation-bar veil — while the system bar window stays put. That
 * is the solid black block that travels with (or scales with) the light panel and then
 * "snaps" back under the OEM bar when the animation ends. Follow-Home mode shows the same
 * black veil underneath the blurred backdrop.
 *
 * ## Fix (animation-aware veil)
 * A permanently transparent veil is not usable on F-03L because its OEM softkey guide draws
 * WHITE labels over the app window's nav area: at rest the bar must stay dark/readable. A
 * permanently surface-coloured veil was tried and also rejected (F-03L labels became white on
 * a light bar). So [zes.grh.core.keypad.KeypadDialog] toggles the veil: while a PanelMotion
 * window animation is running the window's nav ColorView is transparent (the launcher behind
 * shows through — no black slab travels/scales with the panel); ~400 ms after the animation it
 * is restored to opaque black, which is hidden under the OEM bar on KYF42/KYF31 and gives
 * F-03L its familiar black bar + white labels. Instant (0 ms) dialogs never toggle it.
 */
object PanelNavBackdrop {
    /**
     * Bottom edge (px) used to clip animated full-screen dialog DecorViews so their sliding /
     * zooming content can never paint over the bottom OEM softkey strip while the in-window
     * nav veil is transparent. Returns null when there is no usable nav strip (e.g. app-drawn
     * softkeys or a zero navigation-bar height), in which case no clip is applied.
     *
     * F-03L's OEM softkey guide is a transparent overlay with WHITE labels. Without this
     * clip, PanelMotion's window translation moved the white sheet's content into the bottom
     * 96 px while the nav veil was transparent -> the bar looked like a blank white strip
     * and the labels vanished until the 400 ms veil restore snapped a black strip in.
     * Clipping the animating dialog to [0, displayHeight - navHeight) exposes the previous
     * window's steady dark bar (or Home's) underneath; OEM labels stay drawn on top. 0ms
     * dialogs do not animate, are not clipped, and keep the resting black veil.
     */
    /**
     * View-level slide fallback gate.
     *
     * - F-03L: its OEM softkey overlay is transparent + white labels, so a window-transform
     *   animation would drag white panel content through the 96 px nav zone (white strip).
     * - API 21–22 (proven on KYF31): with a correctly pre-attached
     *   `windowAnimations` style (wanim=0x7f0f00cf, PanelVerticalToVertical) and all global
     *   scales 1.0, WindowManager runs the *exit* animation but never starts the *enter*
     *   animation (`mAnimating=false` throughout; exit 210 ms frames observed, enter is a
     *   single-frame jump). This is a platform-level enter-animation skip for the dialog
     *   window; use the same deterministic content-root slide fallback there.
     *
     * All other devices/APIs keep the native PanelMotion windowAnimations unchanged.
     */
    fun usesViewSlideFallback(manufacturer: String?, model: String?, sdkInt: Int): Boolean {
        val m = (manufacturer ?: "").uppercase()
        val md = (model ?: "").uppercase().replace("_", "-")
        val f03l = m.contains("FUJITSU") && md.startsWith("F-03L")
        return f03l || (sdkInt == 21 || sdkInt == 22)
    }

    /** Backward-compatible name used by the F-03L/API21-22 view-slide contract tests. */
    fun usesFixedSoftkeyGuard(manufacturer: String?, model: String?): Boolean {
        val m = (manufacturer ?: "").uppercase()
        val md = (model ?: "").uppercase().replace("_", "-")
        return m.contains("FUJITSU") && md.startsWith("F-03L")
    }

    /** Actual content bottom in window coordinates. Note: on F-03L resource
     * displayMetrics.heightPixels is already 758 (the app viewport excludes the 96 px OEM
     * softkey strip) while the dialog DecorView/window remains 854 px tall. Clipping to
     * displayMetrics.heightPixels (758) hides the moving content in 758..854. */
    fun animationClipTop(contentHeightPx: Int): Int? = contentHeightPx.takeIf { it > 0 }

    fun animationClipBottom(displayHeightPx: Int, navigationBarHeightPx: Int): Int? {
        if (displayHeightPx <= 0 || navigationBarHeightPx <= 0 || navigationBarHeightPx >= displayHeightPx) return null
        return displayHeightPx - navigationBarHeightPx
    }
    /**
     * @return the window navigation-bar colour to apply, or `null` to leave the shared
     *         SystemBarsHelper chrome untouched.
     */
    fun colorFor(fullscreenWindow: Boolean, oemNativeActive: Boolean, surfaceColor: Int): Int? {
        if (!fullscreenWindow || !oemNativeActive) return null
        // Resting colour. Black is hidden under the opaque OEM bar on KYF42/KYF31 and is the
        // only readable backing for F-03L's white OEM softkey labels. KeypadDialog makes this
        // transparent only while a window animation is in flight (see KDoc above).
        return android.graphics.Color.BLACK
    }
}
