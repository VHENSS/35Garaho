package zes.grh.core.systembars

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SystemBarsPolicy

/**
 * Single source of truth for 35Garaho's window system-bar chrome.
 *
 * Every Activity / Dialog window applies its status- and navigation-bar appearance through
 * [apply]: `WindowCompat.setDecorFitsSystemWindows`, `FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS`
 * (+ clearing the legacy translucent flags), `WindowInsetsControllerCompat`
 * (`isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars`, show/hide) and, on
 * API 23–29, the legacy `SYSTEM_UI_FLAG_LIGHT_STATUS_BAR` / `SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR`
 * flags. The four status-bar styles (true immersive / shadow / pseudo-immersive / custom +
 * follow-desktop) still resolve through [zes.grh.garaho.StatusBarIconPolicy] and
 * [zes.grh.garaho.OemStatusBarPolicy]; this helper only applies their resolved result so the
 * KYF42 white-icon fallback, the native [zes.grh.garaho.StatusBarShadowView] gradient and
 * "never draw a custom status bar" semantics stay untouched.
 *
 * Safety contract: a real system bar is hidden only when the caller's resolved user preference
 * sets [Spec.hideStatusBars] / [Spec.hideNavigationBars]. No path here fabricates a status bar
 * or replaces the system icons.
 */
internal object SystemBarsHelper {

    /**
     * Fully resolved chrome for one window. Pure data so the legacy flag math and dialog
     * plan mapping can be unit-tested without an Android runtime.
     *
     * `null` polarity/color means "leave the existing value untouched" (used by dialog
     * pre-show chrome for plain AlertDialogs that are not KeypadDialogs).
     */
    data class Spec(
        /** true = request dark glyphs via LIGHT_STATUS_BAR; false = light glyphs; null = preserve. */
        val lightStatusIcons: Boolean? = null,
        val lightNavigationIcons: Boolean? = lightStatusIcons,
        val statusBarColor: Int? = null,
        val navigationBarColor: Int? = null,
        val hideStatusBars: Boolean = false,
        val hideNavigationBars: Boolean = false,
        val decorFitsSystemWindows: Boolean = false,
        /** Legacy (`< API 30`) edge-to-edge layout flags; Home always lays out under both bars. */
        val legacyLayoutFullscreen: Boolean = true,
        val legacyLayoutHideNavigation: Boolean = true,
        val legacyImmersiveSticky: Boolean = hideStatusBars || hideNavigationBars,
        val legacyFullscreen: Boolean = hideStatusBars,
        val legacyHideNavigation: Boolean = hideNavigationBars,
        /**
         * KeypadDialog compatibility: `FLAG_FULLSCREEN` mirrored the explicit hide-status
         * preference on its window. null = leave the window flag untouched.
         */
        val windowFullscreenFlag: Boolean? = null,
        val cutoutShortEdges: Boolean = false,
        val excludeHiddenBarsFromFitInsets: Boolean = false
    )

    /** Per-dialog appearance resolved by [zes.grh.core.keypad.KeypadDialog.applyChrome]. */
    data class DialogAppearance(
        val lightStatusIcons: Boolean? = null,
        val lightNavigationIcons: Boolean? = lightStatusIcons,
        val statusBarColor: Int? = null,
        val navigationBarColor: Int? = null
    )

    /** Home / in-app lock page / standby screen: the window always lays out edge-to-edge. */
    fun edgeToEdgeSpec(
        lightIcons: Boolean,
        statusBarColor: Int,
        navigationBarColor: Int,
        hideStatusBars: Boolean = false,
        hideNavigationBars: Boolean = false,
        cutoutShortEdges: Boolean = true,
        excludeHiddenBarsFromFitInsets: Boolean = true
    ): Spec = Spec(
        lightStatusIcons = lightIcons,
        lightNavigationIcons = lightIcons,
        statusBarColor = statusBarColor,
        navigationBarColor = navigationBarColor,
        hideStatusBars = hideStatusBars,
        hideNavigationBars = hideNavigationBars,
        decorFitsSystemWindows = false,
        legacyLayoutFullscreen = true,
        legacyLayoutHideNavigation = true,
        legacyImmersiveSticky = hideStatusBars || hideNavigationBars,
        legacyFullscreen = hideStatusBars,
        legacyHideNavigation = hideNavigationBars,
        cutoutShortEdges = cutoutShortEdges,
        excludeHiddenBarsFromFitInsets = excludeHiddenBarsFromFitInsets
    )

    /**
     * Maps [SystemBarsPolicy.Plan] (the shared top/bottom bar visibility policy) to a window
     * [Spec]. `decorFitsSystemWindows` stays true for `OEM_NATIVE` because the OEM bottom bar
     * is a real system component the dialog must fit above; `APP_CUSTOM` hides only the
     * navigation bar it replaces and never the top status bar unless the user hid it.
     */
    fun dialogSpec(
        plan: SystemBarsPolicy.Plan,
        oemNative: Boolean,
        appearance: DialogAppearance = DialogAppearance(),
        windowFullscreenFlag: Boolean? = null
    ): Spec = Spec(
        lightStatusIcons = appearance.lightStatusIcons,
        lightNavigationIcons = appearance.lightNavigationIcons,
        statusBarColor = appearance.statusBarColor,
        navigationBarColor = if (oemNative && !plan.hideNav) Color.BLACK else appearance.navigationBarColor,
        hideStatusBars = plan.hideStatusBars,
        hideNavigationBars = plan.hideNavigationBars,
        decorFitsSystemWindows = if (oemNative) true else !plan.hideNav && !plan.hideStatus,
        legacyLayoutFullscreen = plan.legacyLayoutFullscreen,
        legacyLayoutHideNavigation = plan.legacyLayoutHideNavigation,
        legacyImmersiveSticky = plan.legacyImmersiveSticky,
        legacyFullscreen = plan.legacyFullscreen,
        legacyHideNavigation = plan.legacyHideNavigation,
        windowFullscreenFlag = windowFullscreenFlag,
        cutoutShortEdges = false,
        excludeHiddenBarsFromFitInsets = false
    )

    /**
     * Pure `< API 30` `systemUiVisibility` builder. `existingFlags` only matters when a
     * polarity is unspecified (`null`), in which case the current light-bar flags are kept —
     * the old OemSoftkeyBridge dialog path carried them across its visibility rewrite.
     */
    @Suppress("DEPRECATION")
    fun legacyFlags(sdkInt: Int, spec: Spec, existingFlags: Int = 0): Int {
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        if (spec.legacyLayoutFullscreen) flags = flags or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (spec.legacyLayoutHideNavigation) flags = flags or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (spec.legacyImmersiveSticky) flags = flags or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        if (spec.legacyFullscreen) flags = flags or View.SYSTEM_UI_FLAG_FULLSCREEN
        if (spec.legacyHideNavigation) flags = flags or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        if (sdkInt >= 23) {
            val light = spec.lightStatusIcons ?: ((existingFlags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0)
            flags = if (light) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
        if (sdkInt >= 26) {
            val light = spec.lightNavigationIcons ?: ((existingFlags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) != 0)
            flags = if (light) flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            else flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
        }
        return flags
    }

    /** Applies [spec] through the official platform/AndroidX system-bar APIs. */
    fun apply(window: Window, spec: Spec) {
        val sdk = Build.VERSION.SDK_INT
        WindowCompat.setDecorFitsSystemWindows(window, spec.decorFitsSystemWindows)

        @Suppress("DEPRECATION")
        run {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
            )
            spec.windowFullscreenFlag?.let { fullscreen ->
                if (fullscreen) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            }
            // Android 15+ (targetSdk 35): the status/navigation bar is transparent and
            // Window.setStatusBarColor/setNavigationBarColor are no-ops. These calls remain for
            // API < 35; on API 35+ a non-transparent PSEUDO/CUSTOM bar colour must be painted
            // by the app itself.
            spec.statusBarColor?.let { if (window.statusBarColor != it) window.statusBarColor = it }
            spec.navigationBarColor?.let { if (window.navigationBarColor != it) window.navigationBarColor = it }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            run {
                if (window.isStatusBarContrastEnforced) window.isStatusBarContrastEnforced = false
                if (window.isNavigationBarContrastEnforced) window.isNavigationBarContrastEnforced = false
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            if (lp != null) {
                var changed = false
                if (spec.cutoutShortEdges &&
                    lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                ) {
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    changed = true
                }
                if (Build.VERSION.SDK_INT >= 30 && spec.excludeHiddenBarsFromFitInsets) {
                    val types = resolveFitInsetsTypes(
                        currentTypes = lp.fitInsetsTypes,
                        statusType = WindowInsets.Type.statusBars(),
                        navType = WindowInsets.Type.navigationBars(),
                        hideStatusBars = spec.hideStatusBars,
                        hideNavigationBars = spec.hideNavigationBars
                    )
                    if (lp.fitInsetsTypes != types) {
                        lp.fitInsetsTypes = types
                        changed = true
                    }
                }
                if (changed) window.attributes = lp
            }
        }

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        spec.lightStatusIcons?.let {
            if (controller.isAppearanceLightStatusBars != it) controller.isAppearanceLightStatusBars = it
        }
        spec.lightNavigationIcons?.let {
            if (controller.isAppearanceLightNavigationBars != it) controller.isAppearanceLightNavigationBars = it
        }

        if (sdk >= 30) {
            syncVisibility(window, spec.hideStatusBars, spec.hideNavigationBars)
        } else {
            val decor = window.decorView
            @Suppress("DEPRECATION")
            val existing = decor.systemUiVisibility
            @Suppress("DEPRECATION")
            val flags = legacyFlags(sdk, spec, existing)
            @Suppress("DEPRECATION")
            if (existing != flags) decor.systemUiVisibility = flags
        }
        // KYF42 SystemUI updates icon appearance reliably only after a fresh insets pass.
        runCatching { window.decorView.requestApplyInsets() }
    }

    /**
     * Re-asserts only the visibility half of [apply] on API 30+ without touching colors,
     * appearance flags or insets (used by Home's memoized no-relayout path).
     */
    fun syncVisibility(window: Window, hideStatusBars: Boolean, hideNavigationBars: Boolean) {
        if (Build.VERSION.SDK_INT < 30) return
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hideStatusBars) controller.hide(WindowInsetsCompat.Type.statusBars())
        else controller.show(WindowInsetsCompat.Type.statusBars())
        if (hideNavigationBars) controller.hide(WindowInsetsCompat.Type.navigationBars())
        else controller.show(WindowInsetsCompat.Type.navigationBars())
    }

    /**
     * Applies the shared dialog window chrome: resolves the APP_CUSTOM / OEM_NATIVE softkey
     * engine plan, keeps the OEM system softkey guide in sync, and routes all window flags
     * through [apply]. Existing OemSoftkeyBridge callers can use this entry point directly.
     */
    fun applyDialogWindowChrome(
        context: Context,
        window: Window?,
        softkeyConfig: SoftkeyConfig,
        hideStatusBar: Boolean = false,
        appearance: DialogAppearance = DialogAppearance(),
        windowFullscreenFlag: Boolean? = null
    ) {
        if (window == null) return
        val effective = OemSoftkeyBridge.effectiveEngine(context, softkeyConfig, window)
        val oemNative = effective == SoftkeyBarEngine.OEM_NATIVE
        val plan = SystemBarsPolicy.dialogPlan(
            effective.id,
            softkeyConfig.autoHideSystemNavInCustom,
            hideStatusBar
        )
        if (oemNative) OemSoftkeyBridge.showSystemGuide(context, window)
        else if (plan.hideNav) OemSoftkeyBridge.hideSystemGuide(context, window)
        apply(window, dialogSpec(plan, oemNative, appearance, windowFullscreenFlag))
    }

    /** System status-bar height in px; shared by Home's board inset, dialogs and the shadow view. */
    fun statusBarHeightPx(context: Context): Int {
        val res = context.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }

    /** System navigation-bar height in px; shared by Home's bottom inset and dialog bottom padding. */
    fun navigationBarHeightPx(context: Context): Int {
        val res = context.resources
        val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) res.getDimensionPixelSize(id) else 0
    }

    /**
     * Pure API 30+ `LayoutParams.fitInsetsTypes` bitmask resolver. Clears bits for hidden bars
     * and restores them when a bar is toggled back to visible so `fitInsetsTypes` never stays stuck.
     */
    internal fun resolveFitInsetsTypes(
        currentTypes: Int,
        statusType: Int,
        navType: Int,
        hideStatusBars: Boolean,
        hideNavigationBars: Boolean
    ): Int {
        var types = currentTypes
        types = if (hideStatusBars) types and statusType.inv() else types or statusType
        types = if (hideNavigationBars) types and navType.inv() else types or navType
        return types
    }

    /**
     * Top content inset for a full-screen dialog that draws under the real status bar.
     * When `decorFitsSystemWindows` is true (always for `OEM_NATIVE`, and for `APP_CUSTOM` when
     * neither bar is hidden), Android's DecorView already fits content below the status bar;
     * adding manual padding there would double-pad the header.
     */
    fun dialogStatusBarTopInsetPx(
        context: Context,
        statusHidden: Boolean,
        oemNative: Boolean,
        decorFitsSystemWindows: Boolean = oemNative
    ): Int = if (statusHidden || oemNative || decorFitsSystemWindows) 0 else statusBarHeightPx(context)
}
