package zes.grh.core.keypad

import android.app.Activity
import android.app.Dialog
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import androidx.core.graphics.ColorUtils
import zes.grh.core.Localization
import zes.grh.core.systembars.SystemBarsHelper
import zes.grh.core.theme.BackdropBlurCache
import zes.grh.core.theme.InternalBackdropPolicy
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DeviceInputLayer
import zes.grh.core.input.TextInputFocus
import zes.grh.core.input.TouchpadDpadProcessor
import zes.grh.core.input.TouchpadDpadSettings
import zes.grh.core.input.TouchpadDirection
import zes.grh.core.input.TouchpadMotionAdapter
import zes.grh.core.input.TouchpadScene
import zes.grh.core.input.TouchpadStep
import zes.grh.garaho.GlobalHomeNavigator
import zes.grh.garaho.PanelNavBackdrop
import zes.grh.ui.settings.DialogCorners

/**
 * Unified physical-keypad Dialog base used across all 35Garaho dialogs, menus, editors, and screens.
 *
 * Guarantees:
 * 1. Routes every hardware key event through a dedicated [HardwareKeyController] with strict
 *    fresh-press gating (`repeatCount == 0` AND `downTime >= barrierAtMs`), preventing any
 *    long-press `ACTION_UP` or residual auto-repeat bleedthrough from parent screens.
 * 2. Synchronizes Dual-Mode Bottom Softkey Bar (`APP_CUSTOM` single-layer with auto-hidden system
 *    navigation bar vs. `OEM_NATIVE` direct label push via [OemSoftkeyBridge]) on [onStart],
 *    [onWindowFocusChanged], and live label changes.
 */
open class KeypadDialog(
    private val hostActivity: Activity,
    keyConfig: KeyConfig,
    private val prefs: SharedPreferences = hostActivity.getSharedPreferences("desktop", Activity.MODE_PRIVATE),
    themeResId: Int = android.R.style.Theme_Black_NoTitleBar_Fullscreen
) : Dialog(hostActivity, themeResId) {

    val keyController = HardwareKeyController(keyConfig).apply {
        // Non-GARAHO presets: softkey substitutes / remaps / TAB cycling / Backspace→Back /
        // modifier- or single-key D-pad. Suspended while an EditText in this dialog has focus.
        // On the GARAHO preset the layer is a no-op (zero change for KYF42).
        deviceInput = DeviceInputLayer(DeviceInputConfig(prefs)) {
            TextInputFocus.isEditing(this@KeypadDialog.window?.currentFocus)
        }
        // Default: no double-press latency on OK unless explicitly opted in (e.g. 8x8 Editor)
        doublePressKeys = emptySet()
        repeatableKeys = setOf(
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT
        )
        // Only enable long-press where explicitly requested by a screen (e.g. Control Center / Music)
        longPressableKeys = emptySet()
    }

    private var boundSoftkeyBar: SoftkeyBarView? = null
    private var lastScene: SoftkeyScene = SoftkeyScene.MENU
    private var lastLabels: SoftkeyLabels = SoftkeyLabels()
    var onFocusGained: (() -> Unit)? = null
    var rawKeyInterceptor: ((KeyEvent) -> Boolean)? = null
    /**
     * Action used when the global hang-up key asks every open dialog to return home.
     * Screens with uncommitted edits override this with their cancel/rollback path;
     * ordinary menus and pickers can keep the default dismiss action.
     */
    var returnHomeAction: (() -> Unit)? = null
    private var contentRoot: View? = null
    private var windowBgColor: Int = Color.TRANSPARENT
    private var windowCornersConfigured: Boolean = false
    private var fullscreenWindow: Boolean = false
    /** When true (default for full-screen internal screens), inherits the unified Follow-Home backdrop. */
    var followInternalBackdrop: Boolean = true
    /**
     * Optional Follow-Home backdrop override. The App Drawer Search page mirrors the exact
     * drawer backdrop (opacity / colour / blur / follow-theme) through this drawable so the
     * page does not switch to a differently-tinted surface over the open drawer. Ignored in
     * Solid mode and when null.
     */
    var customFollowBackdrop: Drawable? = null
    private var backdropGeneration: Int = 0
    private var originalRootBgColor: Int? = null
    private var originalRootPaddingTop: Int = -1
    private var appliedStatusInset: Int = Int.MIN_VALUE
    private var statusBarShadow: zes.grh.garaho.StatusBarShadowView? = null
    /**
     * Touchpad → D-pad processor for this dialog window. Only active when the touchpad scope is
     * [zes.grh.core.input.TouchpadScope.GLOBAL] (scene [TouchpadScene.GARAHO_DIALOG]); the Home
     * window owns HOME / HOME_AND_DRAWER.
     */
    private val touchpadDpad = TouchpadDpadProcessor(TouchpadDpadSettings.read(prefs))
    /** One reusable outline provider for the root container (outer window edge). */
    private val screenCornerOutline = DialogCorners.ScreenCornerOutlineProvider()
    private val cornerListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == DialogCorners.RADIUS_KEY || key == DialogCorners.MODE_KEY ||
            key == DialogCorners.SCREEN_ENABLED_KEY || key == DialogCorners.SCREEN_RADIUS_KEY ||
            key == "perf.lowSpecMode") refreshWindowCorners()
        if (key == InternalBackdropPolicy.KEY_MODE ||
            key == InternalBackdropPolicy.KEY_BLUR ||
            key == InternalBackdropPolicy.KEY_TEXT_COLOR) {
            refreshWindowCorners()
            applyChrome()
        }
        if (key == "status" || key == "statusBarIconMode" ||
            key == zes.grh.garaho.SettingsModel.KEY_STATUS_BAR_STYLE ||
            key == zes.grh.garaho.SettingsModel.KEY_STATUS_BAR_FOLLOW_DESKTOP ||
            key == zes.grh.garaho.SettingsModel.KEY_STATUS_BAR_CUSTOM_COLOR ||
            key == zes.grh.garaho.SettingsModel.KEY_PSEUDO_IMMERSIVE_BAR ||
            key == zes.grh.garaho.SettingsModel.KEY_STATUS_BAR_SHADOW) applyChrome()
    }

    init {
        keyController.barrier()
    }

    fun bindSoftkeyBar(bar: SoftkeyBarView) {
        boundSoftkeyBar = bar
        bar.hostWindow = window
        if (bar.onSlotClick == null) {
            bar.onSlotClick = { slot ->
                val listener = keyController.listener
                if (listener != null && listener.onShortPress(SoftkeySlotPolicy.logicalKey(slot))) {
                    bar.pulse(slot.barIndex)
                }
            }
        }
    }

    fun syncSoftkeys(scene: SoftkeyScene, labels: SoftkeyLabels) {
        lastScene = scene
        lastLabels = labels
        val bar = boundSoftkeyBar
        if (bar != null) {
            bar.hostWindow = window
            bar.reloadConfig()
            bar.updateScene(scene, labels)
        } else {
            val sc = SoftkeyConfig(prefs)
            if (OemSoftkeyBridge.effectiveEngine(hostActivity, sc, window) == SoftkeyBarEngine.OEM_NATIVE) {
                OemSoftkeyBridge.pushLabels(hostActivity, window, scene, labels)
            }
        }
    }

    /** True while a PanelMotion window animation is in flight (transparent nav veil). */
    private var navAnimating = false
    /** True while the DecorView clip (content ends above the OEM softkey strip) is installed. */
    private var navClipApplied = false

    private fun animationClipTop(): Int? =
        PanelNavBackdrop.animationClipTop(hostActivity.resources.displayMetrics.heightPixels)

    /**
     * During a PanelMotion window animation the dialog window is transformed as a whole. On
     * F-03L the OEM softkey bar is a transparent overlay (white labels), so without clipping
     * the moving white content paints into the bottom 96 px while the nav veil is transparent
     * — a blank white strip that snaps back to black when the veil is restored. Clip the
     * DecorView to the content area for the animation only; the steady dark bar of the window
     * underneath stays visible with the OEM labels on top.
     */
    private fun applyAnimationNavClip() {
        val w = window ?: return
        val top = animationClipTop() ?: return
        val dm = hostActivity.resources.displayMetrics
        val width = w.decorView.width.takeIf { it > 0 } ?: dm.widthPixels
        runCatching {
            w.decorView.clipBounds = Rect(0, 0, width, top)
            navClipApplied = true
        }
    }

    private fun clearAnimationNavClip() {
        if (!navClipApplied) return
        runCatching { window?.decorView?.clipBounds = null }
        navClipApplied = false
    }

    private val navVeilRestore = Runnable {
        navAnimating = false
        clearAnimationNavClip()
        if (fullscreenWindow && isShowing) window?.navigationBarColor = Color.BLACK
    }

    /**
     * F-03L (API27, transparent OEM softkey bar with white labels) bottom-slide animation.
     *
     * A PanelMotion *window* animation moves the whole dialog surface — including the white
     * sheet content — through the 96 px bottom softkey area while the app nav veil is
     * transparent. On F-03L this briefly erases/whitens the bar (clipBounds on DecorView is
     * not honoured through a window animation; a PopupWindow over the strip is itself clamped
     * below the system NavigationBar window). Instead, on F-03L only, keep the dialog window
     * at rest with its opaque black nav veil and animate `contentRoot.translationY` inside
     * its normal clipped content frame (0..758). The softkey strip is never touched, so the
     * OEM bar/labels stay 100% continuous for every open/close frame — no white strip, no
     * black slab. Other devices keep the exact PanelMotion window styles.
     */
    private var viewSlideAnimating = false
    private var viewSlideExiting = false
    private fun f03lViewSlide(): Boolean = fullscreenWindow &&
        PanelNavBackdrop.usesViewSlideFallback(
            android.os.Build.MANUFACTURER, android.os.Build.MODEL, android.os.Build.VERSION.SDK_INT
        )
    private val viewSlideHeight: Float
        get() = hostActivity.resources.displayMetrics.heightPixels.toFloat()

    override fun show() {
        val pre = window
        val f03lView = fullscreenWindow && pre != null &&
            pre.attributes.windowAnimations != 0 && f03lViewSlide()
        if (f03lView) {
            // No window transform on F-03L: show at rest, slide the content inside the
            // clipped 0..758 content frame, keep the nav strip black and steady.
            pre.setWindowAnimations(0)
            viewSlideAnimating = true
            viewSlideExiting = false
            contentRoot?.translationY = viewSlideHeight
        }
        val willAnimate = fullscreenWindow && pre != null && pre.attributes.windowAnimations != 0
        if (willAnimate) {
            // Install the clip/veil BEFORE the window is added so even the first animation
            // frame cannot paint the white sheet over the softkey strip.
            navAnimating = true
            pre?.navigationBarColor = Color.TRANSPARENT
            applyAnimationNavClip()
        }
        super.show()
        val w = window ?: return
        if (f03lView) {
            w.navigationBarColor = Color.BLACK
            contentRoot?.let { root ->
                root.animate().cancel()
                root.animate()
                    .translationY(0f)
                    .setDuration(240L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                    .start()
            }
            return
        }
        w.decorView.removeCallbacks(navVeilRestore)
        navAnimating = fullscreenWindow && w.attributes.windowAnimations != 0
        if (navAnimating) {
            w.navigationBarColor = Color.TRANSPARENT
            applyAnimationNavClip()
            w.decorView.postDelayed(navVeilRestore, 400L)
        } else {
            clearAnimationNavClip()
            if (fullscreenWindow) w.navigationBarColor = Color.BLACK
        }
    }

    override fun dismiss() {
        if (fullscreenWindow && viewSlideAnimating && !viewSlideExiting) {
            val root = contentRoot
            val w = window
            if (root != null && w != null && isShowing) {
                viewSlideExiting = true
                w.decorView.removeCallbacks(navVeilRestore)
                navAnimating = false
                clearAnimationNavClip()
                w.navigationBarColor = Color.BLACK
                root.animate().cancel()
                root.animate()
                    .translationY(viewSlideHeight)
                    .setDuration(200L)
                    .setInterpolator(android.view.animation.AccelerateInterpolator(1.3f))
                    .withEndAction {
                        viewSlideExiting = false
                        viewSlideAnimating = false
                        root.translationY = 0f
                        super.dismiss()
                    }
                    .start()
                return
            }
        }
        // Other devices: the exit window animation also carries the dialog window's nav
        // ColorView. Hide it for the whole slide/zoom-out (no black block travels with the
        // closing panel); the clip keeps the moving content above the softkey strip.
        if (fullscreenWindow) {
            val animated = window?.attributes?.windowAnimations != 0
            window?.decorView?.removeCallbacks(navVeilRestore)
            if (animated) {
                navAnimating = true
                window?.navigationBarColor = Color.TRANSPARENT
                applyAnimationNavClip()
            } else {
                navAnimating = false
                clearAnimationNavClip()
            }
        }
        super.dismiss()
    }

    fun configureFullscreenWindow(bgColor: Int = Color.TRANSPARENT) {
        fullscreenWindow = true
        windowBgColor = bgColor
        // Fresh-install SetupWizard / first-run full-screen dialogs can be shown while F-03L's
        // idle lock is still up (Home is visible but unfocused). Without this standard flag the
        // dialog window never gains focus (StatusBar holds it) and all D-pad/OK input is lost.
        // Non-secure only; a secure keyguard still prompts for credentials.
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        originalRootBgColor = if (bgColor != Color.TRANSPARENT) bgColor else null
        windowCornersConfigured = bgColor != Color.TRANSPARENT
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        refreshWindowCorners()
        applyStatusBarInset()
        syncOemStatusBarOverlays()
    }

    /**
     * Native status-bar shadow for the transparent immersive mode: a soft top gradient behind
     * light system glyphs. The real system status bar stays visible; pseudo-immersive mode uses
     * the native opaque status-bar colour instead and therefore needs no overlay.
     */
    private fun syncOemStatusBarOverlays() {
        val rootView = contentRoot ?: return
        val host = rootView.parent as? android.view.ViewGroup ?: return
        val statusHidden = prefs.getBoolean("status", false)
        val followBackdrop = fullscreenWindow && followInternalBackdrop && InternalBackdropPolicy.isFollowHome(prefs)
        val followTextBlack = InternalBackdropPolicy.isTextBlack(prefs)
        val effectiveSurface = zes.grh.garaho.OemStatusBarPolicy.dialogEffectiveSurface(
            prefs, followBackdrop, followTextBlack, windowBgColor
        )
        val lightSurface = when {
            zes.grh.garaho.OemStatusBarPolicy.customMode(prefs) ->
                zes.grh.garaho.OemStatusBarPolicy.autoDarkIcons(effectiveSurface)
            followBackdrop -> followTextBlack
            else -> ColorUtils.calculateLuminance(windowBgColor) > 0.5
        }
        val requestedDark = zes.grh.garaho.StatusBarIconPolicy.darkIcons(prefs, lightSurface)
        val oem = OemSoftkeyBridge.hasOemLockedWhiteStatusIcons(hostActivity, window)
        val pseudo = zes.grh.garaho.OemStatusBarPolicy.pseudoEnabled(prefs)
        val shadowEnabled = zes.grh.garaho.OemStatusBarPolicy.shadowEnabled(prefs)
        val wantShadow = fullscreenWindow && !statusHidden && (shadowEnabled || pseudo) &&
            ColorUtils.calculateLuminance(effectiveSurface) > 0.5 &&
            zes.grh.garaho.OemStatusBarPolicy.nativeShadowNeeded(oem, requestedDark, effectiveSurface)
        val shadowHost = (window?.decorView as? android.view.ViewGroup) ?: host
        val shadow = statusBarShadow ?: if (wantShadow) {
            zes.grh.garaho.StatusBarShadowView(hostActivity).also { v ->
                shadowHost.addView(v, android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.TOP))
                statusBarShadow = v
            }
        } else null
        if (wantShadow && shadow != null) {
            shadow.setActive(true)
            // A freshly shown dialog may attach its content after the overlay was created;
            // keep the gradient above the content on every re-apply.
            shadow.bringToFront()
        } else shadow?.setActive(false)
    }

    /**
     * Applies the shared rounded window background to a wrapped/floating KeypadDialog too.
     * The window background is made transparent and the content root draws the rounded fill
     * itself, so 0..32 dp is respected without square decor corners or black corner artifacts.
     */
    fun applyFloatingWindowCorners(bgColor: Int = windowBgColor) {
        fullscreenWindow = false
        windowBgColor = bgColor
        windowCornersConfigured = bgColor != Color.TRANSPARENT
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        refreshWindowCorners()
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        contentRoot = view
        // Apply immediately: some dialogs never call show() through a path that re-walks the
        // tree after dynamic rows are added, and new TextViews still inherit the process default.
        Localization.applyTextLocale(view)
    }

    /**
     * Re-applies the shared independent Window / Dialog Corner Radius (0..32 dp) to the
     * full-screen content root. 0 dp produces true square corners with no clipping;
     * larger radii use a rounded outline + real clip so child surfaces never bleed out.
     */
    fun refreshWindowCorners() {
        if (!windowCornersConfigured) return
        val root = contentRoot
            ?: (window?.decorView?.findViewById<View>(android.R.id.content) as? ViewGroup)?.getChildAt(0)
            ?: return
        if (originalRootBgColor == null) {
            originalRootBgColor = (root.background as? ColorDrawable)?.color ?: windowBgColor
        }
        val density = hostActivity.resources.displayMetrics.density
        // Outer screen edges follow the global Screen Corner Radius (default OFF => square).
        // Floating popups keep the legacy independent dialog corner radius.
        val radius = if (fullscreenWindow) {
            DialogCorners.screenCornerRadiusPx(prefs, density)
        } else {
            DialogCorners.radiusPx(prefs, density)
        }
        if (fullscreenWindow && followInternalBackdrop && InternalBackdropPolicy.isFollowHome(prefs)) {
            customFollowBackdrop?.let { custom ->
                root.background = custom
                if (radius > 0f) {
                    screenCornerOutline.radiusPx = radius
                    root.outlineProvider = screenCornerOutline
                    root.clipToOutline = true
                } else {
                    root.clipToOutline = false
                    root.outlineProvider = null
                }
                boundSoftkeyBar?.let { bar ->
                    bar.translucentBackdrop = true
                    bar.invalidate()
                }
                root.invalidate()
                window?.decorView?.invalidate()
                return
            }
            val dm = hostActivity.resources.displayMetrics
            val vw = root.width.takeIf { it > 0 } ?: dm.widthPixels
            val vh = root.height.takeIf { it > 0 } ?: dm.heightPixels
            val gen = ++backdropGeneration
            val immediate = BackdropBlurCache.resolve(hostActivity, prefs, vw, vh) { ready ->
                if (gen == backdropGeneration && isShowing) {
                    BackdropBlurCache.applyToWindow(hostActivity, window, root, ready, radius)
                }
            }
            BackdropBlurCache.applyToWindow(hostActivity, window, root, immediate, radius)
            if (radius > 0f) {
                screenCornerOutline.radiusPx = radius
                root.outlineProvider = screenCornerOutline
                root.clipToOutline = true
            } else {
                root.clipToOutline = false
                root.outlineProvider = null
            }
            boundSoftkeyBar?.let { bar ->
                bar.translucentBackdrop = true
                bar.invalidate()
            }
            root.invalidate()
            window?.decorView?.invalidate()
            return
        }
        window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        boundSoftkeyBar?.let { bar ->
            if (bar.translucentBackdrop) {
                bar.translucentBackdrop = false
                bar.invalidate()
            }
        }
        root.background = DialogCorners.roundedBackground(originalRootBgColor ?: windowBgColor, radius)
        if (radius > 0f) {
            screenCornerOutline.radiusPx = radius
            root.outlineProvider = screenCornerOutline
            root.clipToOutline = true
        } else {
            root.clipToOutline = false
            root.outlineProvider = null
        }
        // Full-screen dialogs paint the same rounded surface behind their content root.
        // Previously the Window background stayed transparent, so any strip outside the
        // content bounds (e.g. the 33px gap above the OEM softkey bar) exposed the dimmed
        // Home window as a grey band. Matching the Window backdrop closes that gap on all
        // screens while keeping the rounded outer corners when the user enables them.
        if (fullscreenWindow) {
            window?.setBackgroundDrawable(
                DialogCorners.roundedBackground(originalRootBgColor ?: windowBgColor, radius)
            )
        }
        root.invalidate()
        window?.decorView?.invalidate()
    }

    /**
     * Full-screen dialogs draw under the transparent system status bar when it is visible
     * (hideStatusBar == false). Pad the content root by the real status-bar height so the
     * Settings header / first row can never sit underneath the top system bar. Toggling the
     * explicit "Hide top system status bar" preference re-runs this immediately.
     */
    private fun applyStatusBarInset() {
        if (!fullscreenWindow) return
        val root = contentRoot ?: return
        if (originalRootPaddingTop < 0) originalRootPaddingTop = root.paddingTop
        val hidden = prefs.getBoolean("status", false)
        val sc = SoftkeyConfig(prefs)
        val eff = OemSoftkeyBridge.effectiveEngine(hostActivity, sc, window)
        val oemNative = eff == SoftkeyBarEngine.OEM_NATIVE
        val plan = SystemBarsPolicy.dialogPlan(eff.id, sc.autoHideSystemNavInCustom, hidden)
        val decorFits = SystemBarsHelper.dialogSpec(plan, oemNative).decorFitsSystemWindows
        // Whenever decorFitsSystemWindows is true (OEM_NATIVE, or APP_CUSTOM with both bars
        // visible), Android's DecorView already positions content below the visible status bar;
        // adding manual statusBarHeight padding there would double-pad the header.
        val inset = SystemBarsHelper.dialogStatusBarTopInsetPx(
            hostActivity,
            statusHidden = hidden,
            oemNative = oemNative,
            decorFitsSystemWindows = decorFits
        )
        if (appliedStatusInset != inset) {
            root.setPadding(root.paddingLeft, originalRootPaddingTop + inset, root.paddingRight, root.paddingBottom)
            appliedStatusInset = inset
        }
    }

    fun applyChrome() {
        val sc = SoftkeyConfig(prefs)
        val hideStatus = prefs.getBoolean("status", false)
        val followBackdrop = fullscreenWindow && followInternalBackdrop && InternalBackdropPolicy.isFollowHome(prefs)
        val customNonFollow = zes.grh.garaho.OemStatusBarPolicy.customMode(prefs)
        val lightSurface = when {
            customNonFollow ->
                zes.grh.garaho.OemStatusBarPolicy.autoDarkIcons(zes.grh.garaho.OemStatusBarPolicy.customColor(prefs))
            followBackdrop -> InternalBackdropPolicy.isTextBlack(prefs)
            else -> ColorUtils.calculateLuminance(windowBgColor) > 0.5
        }
        val darkIcons = zes.grh.garaho.StatusBarIconPolicy.darkIcons(prefs, lightSurface)
        window?.let { win ->
            runCatching {
                val oemLockedWhite = OemSoftkeyBridge.hasOemLockedWhiteStatusIcons(hostActivity, win)
                val statusBarColor = when {
                    !fullscreenWindow || hideStatus -> null
                    customNonFollow -> zes.grh.garaho.StatusBarIconPolicy.statusBarColor(
                        prefs = prefs,
                        autoLightSurface = lightSurface,
                        oemLockedWhiteIcons = oemLockedWhite,
                        isDialogSurface = true,
                        surfaceColor = windowBgColor
                    )
                    followBackdrop -> Color.TRANSPARENT
                    else -> zes.grh.garaho.StatusBarIconPolicy.statusBarColor(
                        prefs = prefs,
                        autoLightSurface = lightSurface,
                        oemLockedWhiteIcons = oemLockedWhite,
                        isDialogSurface = true,
                        surfaceColor = windowBgColor
                    )
                }
                SystemBarsHelper.applyDialogWindowChrome(
                    context = hostActivity,
                    window = win,
                    softkeyConfig = sc,
                    hideStatusBar = hideStatus,
                    appearance = SystemBarsHelper.DialogAppearance(
                        lightStatusIcons = darkIcons,
                        lightNavigationIcons = darkIcons,
                        statusBarColor = statusBarColor
                    ),
                    windowFullscreenFlag = hideStatus
                )
                // Match the dialog window's OWN navigation-bar veil (DecorView ColorView) to the
                // panel surface. SystemBarsHelper requests BLACK here for OEM_NATIVE, and that
                // in-window black strip is what travels/scales with a PanelMotion window
                // animation before snapping under the static OEM bar. See PanelNavBackdrop.
                val oemNative = OemSoftkeyBridge.effectiveEngine(hostActivity, sc, win) == SoftkeyBarEngine.OEM_NATIVE
                if (fullscreenWindow && navAnimating) applyAnimationNavClip()
                val navTarget = if (fullscreenWindow && oemNative && navAnimating) Color.TRANSPARENT
                    else PanelNavBackdrop.colorFor(fullscreenWindow, oemNative, windowBgColor)
                navTarget?.let { target ->
                    if (win.navigationBarColor != target) win.navigationBarColor = target
                }
            }
        }
        applyStatusBarInset()
        syncOemStatusBarOverlays()
        boundSoftkeyBar?.let { bar ->
            bar.hostWindow = window
            bar.translucentBackdrop = followBackdrop
            bar.reloadConfig()
            bar.updateScene(lastScene, lastLabels)
        }
    }

    override fun onStart() {
        super.onStart()
        // Dialogs build views programmatically: pin the exact BCP-47 text locale over the whole
        // window tree so regional Han glyph fallback matches the chosen Chinese variant.
        Localization.applyTextLocale(window?.decorView)
        GlobalHomeNavigator.registerDismisser(this) {
            (returnHomeAction ?: { dismiss() }).invoke()
        }
        prefs.registerOnSharedPreferenceChangeListener(cornerListener)
        refreshWindowCorners()
        keyController.barrier()
        applyChrome()
    }

    override fun onStop() {
        GlobalHomeNavigator.unregisterDismisser(this)
        runCatching { prefs.unregisterOnSharedPreferenceChangeListener(cornerListener) }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            keyController.barrier()
            applyChrome()
            onFocusGained?.invoke()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Global hang-up / end-call returns to the Home root from EVERY KeypadDialog
        // (settings & subpages, context menus, pickers, editors, music, control center...).
        // It runs before screen-specific interceptors so uncommitted edits are cancelled.
        if (GlobalHomeNavigator.handleHangupKey(event)) return true
        rawKeyInterceptor?.let { if (it(event)) return true }
        if (event.action == KeyEvent.ACTION_DOWN || event.action == KeyEvent.ACTION_UP) {
            if (keyController.dispatch(event)) return true
            // Safety net: never let stray OK/Softkey UP events trigger Android's default View click
            val kc = event.keyCode
            if (event.action == KeyEvent.ACTION_UP &&
                (kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Global touchpad → D-pad for Garaho dialogs. Dialogs are separate windows, so the Home
     * window's generic-motion overrides never see these events; [TouchpadScope.GLOBAL] is
     * honoured here with scene [TouchpadScene.GARAHO_DIALOG]. A step is replayed as a synthetic
     * D-pad DOWN/UP pair through [keyController], so each screen's existing D-pad handling
     * (focus movement, choice rows, editors) runs unchanged. HOME_ONLY / HOME_AND_DRAWER return
     * false and the event goes to the normal View hierarchy untouched.
     */
    private fun handleTouchpadMotion(event: MotionEvent, generic: Boolean): Boolean {
        val cfg = TouchpadDpadSettings.read(prefs)
        if (cfg != touchpadDpad.config) touchpadDpad.config = cfg
        if (!cfg.allows(TouchpadScene.GARAHO_DIALOG)) return false
        val result = if (generic) TouchpadMotionAdapter.onGenericMotion(event, touchpadDpad)
            else TouchpadMotionAdapter.onTrackballEvent(event, touchpadDpad)
        result.step?.let { dispatchTouchpadStep(it) }
        return result.consumed
    }

    private fun dispatchTouchpadStep(step: TouchpadStep) {
        val keyCode = KeypadDialogSyntheticDispatcher.keyCodeFor(step.direction)
        val now = android.os.SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
        KeypadDialogSyntheticDispatcher.dispatchPair(
            down = down,
            up = up,
            handleHangup = { GlobalHomeNavigator.handleHangupKey(it) },
            rawInterceptor = rawKeyInterceptor,
            keyControllerDispatch = { keyController.dispatch(it) }
        )
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (handleTouchpadMotion(event, generic = true)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchTrackballEvent(event: MotionEvent): Boolean {
        if (handleTouchpadMotion(event, generic = false)) return true
        return super.dispatchTrackballEvent(event)
    }
}

/**
 * Pure, JVM-testable synthetic key routing for GLOBAL touchpad navigation inside [KeypadDialog].
 *
 * Guarantees synthetic D-pad DOWN/UP pairs respect the exact same interception order as physical
 * key presses: `handleHangup` -> `rawInterceptor` (e.g. KeyRecorder, KeyLearning, DrawerSearch) ->
 * `keyControllerDispatch`. If `down` is consumed by `rawInterceptor`, `up` is also routed through
 * `rawInterceptor` so stateful interceptors always see balanced DOWN/UP pairs.
 */
internal object KeypadDialogSyntheticDispatcher {
    fun keyCodeFor(direction: TouchpadDirection): Int = when (direction) {
        TouchpadDirection.UP -> KeyEvent.KEYCODE_DPAD_UP
        TouchpadDirection.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        TouchpadDirection.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        TouchpadDirection.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
    }

    fun <E> dispatchSingle(
        event: E,
        handleHangup: (E) -> Boolean = { false },
        rawInterceptor: ((E) -> Boolean)? = null,
        keyControllerDispatch: (E) -> Boolean
    ): Boolean {
        if (handleHangup(event)) return true
        if (rawInterceptor != null && rawInterceptor(event)) return true
        return keyControllerDispatch(event)
    }

    fun <E> dispatchPair(
        down: E,
        up: E,
        handleHangup: (E) -> Boolean = { false },
        rawInterceptor: ((E) -> Boolean)? = null,
        keyControllerDispatch: (E) -> Boolean
    ): Boolean {
        val downHandled = dispatchSingle(down, handleHangup, rawInterceptor, keyControllerDispatch)
        if (!downHandled) return false
        dispatchSingle(up, handleHangup, rawInterceptor, keyControllerDispatch)
        return true
    }
}
