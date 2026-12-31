package zes.grh.garaho

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import zes.grh.R
import zes.grh.core.grid.FocusAndLayerConfig
import zes.grh.core.grid.FocusTarget
import zes.grh.core.grid.HomeLayoutPreset
import zes.grh.core.grid.PerTileLayerOverride
import zes.grh.core.grid.Span
import zes.grh.core.grid.Tile
import zes.grh.core.input.DeviceInputConfig
import zes.grh.core.input.DeviceInputLayer
import zes.grh.core.input.DevicePresetDetector
import zes.grh.core.input.DrawerTypeSearchPolicy
import zes.grh.core.input.QwertyLongPressController
import zes.grh.core.input.QwertyLongPressEvent
import zes.grh.core.input.QwertyQuickAction
import zes.grh.core.input.QwertyScene
import zes.grh.core.input.QwertyShortcutStore
import zes.grh.core.input.QwertyShortcutTarget
import zes.grh.core.input.TextInputFocus
import zes.grh.core.input.TouchpadStep
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.keypad.HardwareKeyController
import zes.grh.core.keypad.KeyAction
import zes.grh.core.keypad.KeyConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.core.keypad.OemSoftkeyBridge
import zes.grh.core.keypad.SoftkeyBarEngine
import zes.grh.core.keypad.SoftkeyBarView
import zes.grh.core.keypad.SoftkeyConfig
import zes.grh.core.keypad.SoftkeyMode
import zes.grh.core.keypad.SoftkeyScene
import zes.grh.core.keypad.SoftkeySlot
import zes.grh.core.keypad.SoftkeySlotPolicy
import zes.grh.core.theme.DialogFocus
import zes.grh.core.theme.FontManager
import zes.grh.ui.launcher.App
import zes.grh.ui.launcher.BoardWidgetView
import zes.grh.ui.launcher.Home
import zes.grh.ui.launcher.LockScreen
import zes.grh.ui.settings.Reset
import zes.grh.ui.settings.SettingsHistory
import zes.grh.ui.settings.showBackupCenter
import zes.grh.ui.settings.showPresets
import zes.grh.widget.WidgetParts

/**
 * Central Physical-Keypad & Garaho UX Coordinator for [Home] (Main Android 5.0+ target).
 *
 * Orchestrates:
 * - Anti-bleedthrough [HardwareKeyController] with strict lifecycle/transition [barrier]
 * - Dynamic bottom [SoftkeyBarView] anchored in Home.root (reserving exact board inset so tiles never jump)
 * - Home Default State vs. Home Selection State vs. Status Bar Focus vs. Tile Move/Resize vs. Two-Layer * / #
 * - Full-screen Garaho Drawer, Settings, Control Center, Music Control, Calendar/Weather Detail,
 *   Live Full-Screen Preview, 8x8 Sub-Grid Keypad Editor, 16-item Vertical Context Menu,
 *   Hidden Apps Manager, Permissions & Diagnostics, and 8-Step First-Run Setup Wizard.
 * - 3rd-party AppWidget D-pad focus pass-through (OK enters widget, Back exits).
 */
internal class GarahoHomeCoordinator(
    private val home: Home,
    private val root: FrameLayout
) : HardwareKeyController.Listener {

    val keyConfig = KeyConfig(home.p)
    val deviceInputConfig = DeviceInputConfig(home.p)
    val softkeyConfig = SoftkeyConfig(home.p)
    val focusConfig: FocusAndLayerConfig get() = home.board.layerConfig
    val keyController = HardwareKeyController(keyConfig)
    val softkeyBar = SoftkeyBarView(home, home.p)

    private var garahoDrawer: GarahoDrawerView? = null
    /** Re-entrant onResume (e.g. after dismissing an OEM alert) must not stack two wizards. */
    private var setupWizardShowing = false
    private var livePreview: LivePreviewOverlay? = null
    private var previewBaseTilesSnapshot: String? = null
    private var focusedWidgetView: BoardWidgetView? = null
    private val idleHideHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var idleBarHidden = false
    private var lastOemBarHidden = false
    private val idleHideRunnable = Runnable { applyIdleHideBottomBar() }

    // QWERTY long-press Home shortcuts: live preference store + pure long-press state
    // machine + one Main-Looper tick timer (no polling while idle; nothing runs when OFF).
    private val qwertyStore = QwertyShortcutStore(home.p)
    private val qwertyPress = QwertyLongPressController()
    private val qwertyHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val qwertyTick = Runnable { onQwertyTick() }
    /** Last torch state requested through a QWERTY quick action (best effort, reset on failure). */
    private var qwertyTorchOn = false

    fun attachToHome() {
        keyController.listener = this
        // First-run smart default: KYOCERA/KYF → GARAHO four-softkey preset (zero regression),
        // other hardware → closest 9-key / QWERTY preset. A stored user choice always wins.
        DeviceInputConfig.ensureDetected(home.p, DevicePresetDetector.detectFor(home))
        // Non-GARAHO extra mappings (remaps, softkey substitutes, TAB, Backspace, Alt/Sym and
        // optional single-key D-pad). Inert on GARAHO; suspended while a text field is focused.
        keyController.deviceInput = DeviceInputLayer(deviceInputConfig) {
            TextInputFocus.isEditing(home.currentFocus)
        }
        // Keep double-press disabled on Home/Drawer/Settings OK to avoid input latency.
        keyController.doublePressKeys = emptySet()
        keyController.repeatableKeys = setOf(
            GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN, GarahoKey.DPAD_LEFT, GarahoKey.DPAD_RIGHT
        )

        softkeyBar.hostWindow = home.window
        softkeyBar.config = softkeyConfig
        softkeyBar.onSlotClick = { slot -> onSoftkeySlotTapped(slot) }
        softkeyBar.onNavInsetChanged = { syncThemeAndInsets() }
        softkeyBar.keyCues = softkeyKeyCues()
        OemSoftkeyBridge.probe(home, home.window)
        // First run: if the OEM native softkey bar is actually usable on this window, adopt it
        // by default (auto-detected); otherwise stay on the app-drawn custom bar. A stored
        // user choice (any value) always wins over this auto default.
        if (!home.p.contains(SoftkeyConfig.KEY_ENGINE)) {
            val native = OemSoftkeyBridge.isSupported(home, home.window)
            softkeyConfig.engine = OemSoftkeyBridge.defaultEngine(native)
            home.p.edit().putInt(SoftkeyConfig.KEY_ENGINE, softkeyConfig.engine.id).apply()
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        )
        root.addView(softkeyBar, lp)
        softkeyBar.requestApplyInsets()
        syncThemeAndInsets()
        syncSoftkeys()
    }

    fun syncThemeAndInsets() {
        softkeyConfig.reload()
        if (!softkeyConfig.autoHideWhenIdle && idleBarHidden) {
            idleBarHidden = false
            idleHideHandler.removeCallbacks(idleHideRunnable)
            val effNow = OemSoftkeyBridge.effectiveEngine(home, softkeyConfig, home.window)
            if (effNow == SoftkeyBarEngine.OEM_NATIVE) {
                OemSoftkeyBridge.showSystemGuide(home, home.window)
            }
        }
        softkeyBar.hostWindow = home.window
        softkeyBar.config = softkeyConfig
        softkeyBar.applyTheme(home.visuals.surface, home.ink, home.accent)
        softkeyBar.keyCues = softkeyKeyCues()
        val topInset = home.statusBarLayoutInsetPx()
        var changed = false
        if (home.board.statusBarTopInsetPx != topInset) {
            home.board.statusBarTopInsetPx = topInset
            changed = true
        }
        changed = syncBottomReservedInset() || changed
        if (changed) home.board.rebuild()
        home.bars()
        softkeyBar.requestLayout()
        syncSoftkeys()
    }

    /**
     * Keeps Home's reserved bottom inset exactly in sync with the bar: clamped MD2 height
     * + navigation-bar inset, 0 while the OEM native bar handles it, and 0 while Home's
     * touch gestures suppress the app-drawn bar. Returns true when the inset changed.
     */
    private fun syncBottomReservedInset(): Boolean {
        val eff = OemSoftkeyBridge.effectiveEngine(home, softkeyConfig, home.window)
        val reservedPx = if (eff == SoftkeyBarEngine.OEM_NATIVE) {
            OemSoftkeyBridge.systemNavBarHeightPx(home)
        } else {
            softkeyBar.reservedHeightPx()
        }
        if (home.board.extraBottomInsetPx == reservedPx) return false
        home.board.extraBottomInsetPx = reservedPx
        return true
    }

    /** 11sp non-touch key cues for slots whose physical key was remapped via 5-key learning. */
    private fun softkeyKeyCues(): Array<String> {
        val cues = Array(5) { "" }
        fun cue(logical: GarahoKey): String {
            val binding = keyConfig.learnedBindingFor(logical) ?: return ""
            if (binding.isEmpty) return ""
            val code = if (binding.keyCode > 0) {
                android.view.KeyEvent.keyCodeToString(binding.keyCode).removePrefix("KEYCODE_")
            } else {
                "SC${binding.scanCode}"
            }
            return code.take(8)
        }
        cues[0] = cue(GarahoKey.SOFT_LEFT_TOP)
        cues[1] = cue(GarahoKey.SOFT_LEFT_BOTTOM)
        cues[3] = cue(GarahoKey.SOFT_RIGHT_TOP)
        cues[4] = cue(GarahoKey.SOFT_RIGHT_BOTTOM)
        return cues
    }

    /**
     * Touch click on a softkey slot. Uses the exact same logical key as the physical softkey
     * and the same [onShortPress] action dispatcher, so every scene (selection, status-bar
     * focus, tile move/resize, two-layer prompts) behaves identically for touch and keypad.
     */
    fun onSoftkeySlotTapped(slot: SoftkeySlot) {
        if (isGarahoDrawerOpen() || livePreview?.isActive == true || GlobalHomeNavigator.hasOpenScreens()) return
        if (keyController.twoLayerGroup != 0) keyController.exitTwoLayer(notify = true)
        onShortPress(SoftkeySlotPolicy.logicalKey(slot))
        syncSoftkeys()
        home.board.invalidate()
    }

    /** True while a Home-owned overlay (preview, drawer, modal or setup wizard) covers the desk. */
    fun isHomeOverlayActive(): Boolean =
        livePreview?.isActive == true || isGarahoDrawerOpen() || GlobalHomeNavigator.hasOpenScreens() ||
            setupWizardShowing

    fun onWindowFocusChanged(hasFocus: Boolean) {
        cancelQwertyPending()
        if (!hasFocus) return
        keyController.barrier()
        syncThemeAndInsets()
        syncSoftkeys()
    }

    fun onResume() {
        cancelQwertyPending()
        keyController.barrier()
        idleBarHidden = false
        syncThemeAndInsets()
        home.board.invalidate()
        scheduleIdleBottomBarHide()
        // Launch 8-step keypad wizard once on very first run
        if (SetupWizardDialog.shouldRunOnFirstStart(home.p)) {
            home.board.post { openSetupWizard() }
        }
    }

    fun onPause() {
        cancelQwertyPending()
        idleHideHandler.removeCallbacks(idleHideRunnable)
        home.board.cancelReturnToTopAnimation()
        keyController.barrier()
        exitWidgetFocus()
    }

    fun onDestroy() {
        cancelQwertyPending()
        idleHideHandler.removeCallbacks(idleHideRunnable)
        home.board.cancelReturnToTopAnimation()
    }

    private fun idleBarSnapshot(): zes.grh.core.keypad.IdleBottomBarPolicy.Snapshot {
        val b = home.board
        return zes.grh.core.keypad.IdleBottomBarPolicy.Snapshot(
            featureEnabled = softkeyConfig.autoHideWhenIdle,
            drawerOpen = isGarahoDrawerOpen() || home.isDrawerOpen(),
            dialogOpen = GlobalHomeNavigator.hasOpenScreens(),
            editingOrMoving = b.isEditing || b.isKeypadMoving || b.isKeypadResizing ||
                keyController.twoLayerGroup != 0 || focusedWidgetView?.keypadFocusActive == true,
            livePreview = livePreview?.isActive == true,
            windowFocused = !home.isFinishing && !home.isDestroyed,
            lockShowing = home.isLockShowing()
        )
    }

    private fun restoreIdleHiddenBottomBar() {
        if (!idleBarHidden) return
        idleBarHidden = false
        val eff = OemSoftkeyBridge.effectiveEngine(home, softkeyConfig, home.window)
        if (eff == SoftkeyBarEngine.OEM_NATIVE) {
            lastOemBarHidden = isHomeBottomBarHidden()
            home.bars()
            OemSoftkeyBridge.showSystemGuide(home, home.window)
        }
    }

    fun onUserActivity() {
        idleHideHandler.removeCallbacks(idleHideRunnable)
        if (idleBarHidden) {
            restoreIdleHiddenBottomBar()
            syncSoftkeys()
        }
        scheduleIdleBottomBarHide()
    }

    private fun scheduleIdleBottomBarHide() {
        idleHideHandler.removeCallbacks(idleHideRunnable)
        if (idleBarSnapshot().eligible) {
            idleHideHandler.postDelayed(idleHideRunnable, zes.grh.core.keypad.IdleBottomBarPolicy.IDLE_DELAY_MS)
        }
    }

    private fun applyIdleHideBottomBar() {
        if (softkeyConfig.mode == SoftkeyMode.HIDDEN || !idleBarSnapshot().eligible) return
        idleBarHidden = true
        val eff = OemSoftkeyBridge.effectiveEngine(home, softkeyConfig, home.window)
        if (eff == SoftkeyBarEngine.OEM_NATIVE) {
            lastOemBarHidden = true
            OemSoftkeyBridge.hideSystemGuide(home, home.window)
            home.bars()
        } else if (!softkeyBar.suppressedByHomeGestures) {
            // Keep INVISIBLE (not GONE) and preserve board inset so Home tiles never jump.
            softkeyBar.visibility = View.INVISIBLE
        }
    }

    private fun currentHomeScene(): SoftkeyScene {
        val b = home.board
        return when {
            keyController.twoLayerGroup == 1 -> SoftkeyScene.TWO_LAYER_GROUP1
            keyController.twoLayerGroup == 2 -> SoftkeyScene.TWO_LAYER_GROUP2
            focusedWidgetView?.keypadFocusActive == true -> SoftkeyScene.EDITOR
            b.isKeypadMoving -> SoftkeyScene.TILE_MOVE
            b.isKeypadResizing -> SoftkeyScene.TILE_RESIZE
            b.isStatusBarFocused -> SoftkeyScene.HOME_STATUS_BAR
            b.isSelectionState -> SoftkeyScene.HOME_SELECTED
            else -> SoftkeyScene.HOME_DEFAULT
        }
    }

    /** True when Home's bottom softkey bar (custom or OEM native) should currently be hidden. */
    fun isHomeBottomBarHidden(): Boolean = zes.grh.core.keypad.IdleBottomBarPolicy.isHomeBarHidden(
        mode = softkeyConfig.mode,
        hideInDefaultState = softkeyConfig.hideInDefaultState,
        scene = currentHomeScene(),
        idleBarHidden = idleBarHidden,
        overlayOrLockActive = home.isLockShowing() || isGarahoDrawerOpen() || home.isDrawerOpen() ||
            livePreview?.isActive == true || GlobalHomeNavigator.hasOpenScreens() || setupWizardShowing
    )

    /** Active App Drawer backdrop colour & light-surface flag for Home's immersive status bar. */
    fun activeDrawerStatusSurface(): Pair<Int, Boolean>? =
        if (isGarahoDrawerOpen()) garahoDrawer?.resolvedStatusBarBackdrop() else null

    fun onTransitionBarrier() {
        keyController.barrier()
    }

    /**
     * Hardware hang-up / HOME-intent reset for the Garaho layer. Runs after
     * [GlobalHomeNavigator] has dismissed every registered modal (topmost first):
     *  - cancel (rollback) keypad tile Move / Resize;
     *  - leave Home selection, status-bar focus and two-layer * / # shortcuts;
     *  - cancel Hide-UI Live Preview with its full rollback (no partial settings);
     *  - close the Garaho app drawer without touching background music playback;
     *  - scroll to the top default state, reset numeric zone memory and re-sync bars;
     *  - apply fresh-press barriers immediately and again after the focus handoff.
     */
    fun resetForGlobalHome() {
        cancelQwertyPending()
        keyController.exitTwoLayer(notify = true)
        keyController.barrier()
        exitWidgetFocus()
        val b = home.board
        val wasGlidingToTop = b.isReturnToTopAnimating
        if (b.isKeypadMoving) b.cancelKeypadMove()
        if (b.isKeypadResizing) b.cancelKeypadResize()
        b.zoneColOffset = 0
        b.zoneRowOffset = 0
        // Clear selection/focus state BEFORE starting the return-to-top glide so no focus
        // tracker can issue a competing scrollTo(0) snap mid-animation.
        b.exitSelectionState()
        livePreview?.let { lp -> if (lp.isActive) lp.finish(commit = false, returnToCaller = false) }
        livePreview = null
        val drawer = garahoDrawer
        if (drawer != null) {
            // Hardware Hang-up / HOME-intent return must be immediate (no wait for a close
            // transition): remove the drawer synchronously, then reset the Home surface.
            drawer.closeNow()
            garahoDrawer = null
            keyController.barrier()
            home.ensureDesktopVisible()
        }
        // Settle desktop visibility & insets BEFORE launching the smooth scroll animator so a
        // layout inset rebuild never cancels the glide on frame 0.
        home.ensureDesktopVisible()
        syncThemeAndInsets()
        if (wasGlidingToTop) {
            // Second Hangup press while already gliding: snap immediately to 0 (never lock).
            b.finishReturnToTopImmediately { syncSoftkeys() }
        } else {
            // Smooth axis-aware return to top/start (180–340ms Cubic Ease-Out; instant when
            // distance == 0 or system ANIMATOR_DURATION_SCALE == 0).
            b.smoothScrollToTopForHangup { syncSoftkeys() }
        }
        syncSoftkeys()
        keyController.barrier()
    }

    /** Second fresh-press barrier after Home regains focus from a dismissed modal window. */
    fun barrierAfterHomeReturn() {
        cancelQwertyPending()
        if (livePreview?.isActive == true) return
        keyController.barrier()
        keyController.exitTwoLayer(notify = true)
        syncSoftkeys()
    }

    fun isGarahoDrawerOpen(): Boolean = garahoDrawer != null && garahoDrawer?.parent != null

    /** True while the Hide-UI Live Preview overlay (in-root, not a dialog) is active. */
    fun isLivePreviewActive(): Boolean = livePreview?.isActive == true

    /** Active `*` / `#` two-layer shortcut group (0 = none). Read-only snapshot for Hangup. */
    fun twoLayerGroup(): Int = keyController.twoLayerGroup

    /**
     * Non-visual bookkeeping for the Hangup-at-settled-root no-op path: cancel a pending QWERTY
     * long-press, re-arm the fresh-press barrier and the post-return top-action guard. Unlike
     * [resetForGlobalHome] this performs no layout, window-flag, inset, scroll or drawing work.
     */
    fun onHangupAtSettledRoot() {
        cancelQwertyPending()
        keyController.barrier()
        guardHangupTop()
    }

    /** The attached Garaho App Drawer view, used for return-transition mask/zoom bounds. */
    fun currentGarahoDrawerView(): View? = garahoDrawer?.takeIf { it.parent != null }

    /** Snap an in-flight Garaho drawer enter animation before an app launch measures the drawer. */
    fun settleGarahoDrawerOpen() {
        garahoDrawer?.takeIf { it.parent != null }?.settleOpenImmediately()
    }

    /** Reload installed apps into the currently attached Garaho drawer after Home list changes. */
    fun reloadGarahoDrawer() {
        garahoDrawer?.takeIf { it.parent != null }?.reloadApps()
    }

    /**
     * Detach the Garaho drawer synchronously for HOME / lock-screen handoffs that already cover
     * the desk with another surface. No exit animation; music playback is never touched.
     */
    fun dismissGarahoDrawerNow() {
        val drawer = garahoDrawer ?: return
        drawer.closeNow()
        garahoDrawer = null
        keyController.barrier()
        home.ensureDesktopVisible()
        syncSoftkeys()
    }

    private var hangupTopGuardUntil: Long = 0L

    /** Fresh-press / post-navigation guard: a Hangup right after arriving/returning never locks. */
    fun guardHangupTop(durationMs: Long = 380L) {
        hangupTopGuardUntil = android.os.SystemClock.uptimeMillis() + durationMs
    }

    /** Home physical Call/Dial key: only on the uncovered Home screen (not drawer/modal). */
    fun launchCallKey(): Boolean {
        if (isGarahoDrawerOpen() || GlobalHomeNavigator.hasOpenScreens()) return false
        if (livePreview?.isActive == true) return false
        if (CallLogLauncher.action(home.p) == CallKeyAction.OFF) return false
        return home.launchCallKeyAction()
    }

    /**
     * Snapshot predicate for Branch B: Home must ALREADY be at Default State, top (scrollY<=2,
     * idle), uncovered by any dialog/drawer/detail/music/preview/two-layer/selection/move/resize,
     * focused, and outside the post-navigation fresh-press guard. Never called after a reset.
     */
    fun isAtHomeTopReady(nowMs: Long = android.os.SystemClock.uptimeMillis()): Boolean {
        if (nowMs < hangupTopGuardUntil) return false
        if (home.isFinishing || home.isDestroyed || !home.hasWindowFocus()) return false
        if (isGarahoDrawerOpen() || home.isDrawerOpen()) return false
        if (GlobalHomeNavigator.hasOpenScreens()) return false
        if (livePreview?.isActive == true) return false
        val b = home.board
        if (b.isEditing || b.isSelectionState || b.isKeypadMoving || b.isKeypadResizing) return false
        if (keyController.twoLayerGroup != 0) return false
        if (b.isScrolledDown() || !b.isScrollIdle()) return false
        return true
    }

    fun closeGarahoDrawer() {
        val d = garahoDrawer ?: return
        if (d.isClosing) return
        // Normal close honours the independent Drawer Close Animation switch and respects
        // allOff/low-performance mode internally. Keep the reference non-null until the
        // transition really removes the view so the drawer still swallows keys during the
        // animation (prevents bleed-through to Home underneath).
        d.closeAnimated {
            garahoDrawer = null
            keyController.barrier()
            home.ensureDesktopVisible()
            syncSoftkeys()
            home.bars()
        }
    }

    private fun exitWidgetFocus() {
        focusedWidgetView?.exitKeypadFocus()
        focusedWidgetView = null
    }

    /** Primary physical-key entry point called from Home.dispatchKeyEvent. */
    fun dispatchKeyEvent(event: KeyEvent, lockScreen: LockScreen?): Boolean {
        // 1. Active Lock Screen has absolute priority (with wake/flip-open anti-accidental-unlock guard)
        if (lockScreen != null) {
            return lockScreen.handleKeypadEvent(event, keyConfig)
        }
        // 2. Active 3rd-party AppWidget D-pad focus pass-through (OK entered widget; Back exits)
        focusedWidgetView?.let { wv ->
            if (wv.keypadFocusActive) {
                val handled = wv.handleKeypadEvent(event)
                if (!wv.keypadFocusActive) {
                    focusedWidgetView = null
                    keyController.barrier()
                    syncSoftkeys()
                }
                return handled
            } else {
                focusedWidgetView = null
            }
        }
        // 3. Route ALL remaining events (including LivePreviewOverlay, Drawer, Home) through
        //    anti-bleedthrough HardwareKeyController so fresh-press gating always holds.
        // `*` / `#` two-layer shortcuts: settings entries and the app-menu bind entry are hidden,
        // and the built-in factory default is OFF. No UI switch is exposed.
        keyController.twoLayerEnabled = FactoryDefaults.TWO_LAYER_SHORTCUTS_ENABLED &&
            livePreview?.isActive != true && !isGarahoDrawerOpen() &&
            home.board.isSelectionState && !home.board.isKeypadMoving && !home.board.isKeypadResizing

        // 3a. App Drawer direct type-to-search ("即打即搜"): a raw printable A–Z / 0–9 key
        //     (Ctrl/Alt/Meta/Sym and single-key-nav letters excluded by the policy) opens the
        //     prefilled full-screen search page before HardwareKeyController could read it as a
        //     dialer digit or navigation key. GARAHO defaults OFF via DrawerTypeSearchPolicy.
        if (isGarahoDrawerOpen() && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            !TextInputFocus.isEditing(home.currentFocus)
        ) {
            val seed = DrawerTypeSearchPolicy.openingChar(home.p, event.keyCode, event.metaState)
            if (seed != null) {
                cancelQwertyPending()
                garahoDrawer?.openTypeToSearch(seed.toString())
                keyController.barrier()
                return true
            }
        }
        // 3b. QWERTY long-press Home shortcuts pre-pass (bound A–Z / 0–9, Home only, no text
        //     focus, enabled only). GARAHO is OFF by default -> the machine returns None and the
        //     regular key controller sees exactly the same event as before.
        if (dispatchQwertyLongPress(event)) return true
        // 4. Route ALL remaining events (including LivePreviewOverlay, Drawer, Home) through
        //    anti-bleedthrough HardwareKeyController so fresh-press gating always holds.
        return keyController.dispatch(event)
    }

    // ---------- QWERTY long-press shortcut & App Drawer type-to-search helpers ----------

    /** Scene of the QWERTY long-press machine; only [QwertyScene.HOME] may arm a shortcut. */
    private fun qwertyScene(): QwertyScene = when {
        isGarahoDrawerOpen() -> QwertyScene.DRAWER
        livePreview?.isActive == true || setupWizardShowing ||
            focusedWidgetView?.keypadFocusActive == true ||
            GlobalHomeNavigator.hasOpenScreens() -> QwertyScene.OTHER
        else -> QwertyScene.HOME
    }

    /** True while a 3rd-party AppWidget owns D-pad focus (Home touchpad steps must stand aside). */
    fun isWidgetKeypadFocusActive(): Boolean = focusedWidgetView?.keypadFocusActive == true

    /**
     * Drops the pending long-press timer and forgets any in-flight press. Called from Home
     * touch input (slide), Home pause / window focus, and every screen-opening entry point so
     * a dialog, drawer or activity can never inherit a half-armed shortcut (or a stale fired
     * state waiting for an ACTION_UP that the other window received).
     */
    fun cancelQwertyPending() {
        qwertyHandler.removeCallbacks(qwertyTick)
        qwertyPress.reset()
    }

    /**
     * Raw-key pre-pass for the QWERTY long-press Home shortcuts. Runs BEFORE [keyController]
     * so a bound letter/digit is consumed for the whole press (it never leaks to the board,
     * the dialer, a two-layer group or the drawer). The pure controller suspends itself for
     * text fields, non-HOME scenes and disabled prefs, so GARAHO (default OFF) is unchanged.
     *
     * @return true when the event was consumed and must not reach [keyController].
     */
    private fun dispatchQwertyLongPress(event: KeyEvent): Boolean {
        qwertyPress.sync(qwertyStore, qwertyScene(), TextInputFocus.isEditing(home.currentFocus))
        when (val result = qwertyPress.onKeyEvent(event, SystemClock.uptimeMillis())) {
            is QwertyLongPressEvent.Pending -> {
                armQwertyTick(result.deadlineMs)
                return true
            }
            is QwertyLongPressEvent.Fired -> {
                qwertyHandler.removeCallbacks(qwertyTick)
                executeQwertyShortcut(result.target)
                return true
            }
            is QwertyLongPressEvent.Cancelled, is QwertyLongPressEvent.Suppressed -> {
                qwertyHandler.removeCallbacks(qwertyTick)
                return true
            }
            QwertyLongPressEvent.None -> {
                // Any unrelated key / repeat / UP while a press is still pending is a slide:
                // cancel the pending shortcut (its trailing UP stays suppressed by the machine).
                if (qwertyPress.isPending) cancelQwertyPending()
                return false
            }
        }
    }

    /** Posts the single pending-deadline tick; a slightly early handler tick re-arms itself. */
    private fun armQwertyTick(deadlineMs: Long) {
        qwertyHandler.removeCallbacks(qwertyTick)
        qwertyHandler.postDelayed(qwertyTick, (deadlineMs - SystemClock.uptimeMillis()).coerceAtLeast(0L))
    }

    private fun onQwertyTick() {
        when (val result = qwertyPress.onTick(SystemClock.uptimeMillis())) {
            is QwertyLongPressEvent.Fired -> executeQwertyShortcut(result.target)
            is QwertyLongPressEvent.Cancelled -> Unit
            else -> {
                val deadline = qwertyPress.pendingDeadlineMs
                if (qwertyPress.isPending && deadline != null) armQwertyTick(deadline)
            }
        }
    }

    /** Executes one fired shortcut target: installed app component or built-in quick action. */
    private fun executeQwertyShortcut(target: QwertyShortcutTarget) {
        when (target) {
            is QwertyShortcutTarget.App -> launchQwertyApp(target)
            is QwertyShortcutTarget.Action -> runQwertyQuickAction(target.action)
        }
    }

    private fun launchQwertyApp(target: QwertyShortcutTarget.App) {
        val installed = home.model.installed[target.component]
        if (installed != null) {
            home.launch(installed)
            return
        }
        val cn = ComponentName.unflattenFromString(target.component) ?: return
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(cn)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { home.startActivity(intent) }.onFailure {
            val fallback = home.packageManager.getLaunchIntentForPackage(cn.packageName)
            if (fallback != null) runCatching { home.startActivity(fallback) }
                .onFailure { Toast.makeText(home, R.string.z_failed, Toast.LENGTH_SHORT).show() }
            else Toast.makeText(home, R.string.z_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun runQwertyQuickAction(action: QwertyQuickAction) {
        when (action) {
            QwertyQuickAction.CONTROL_CENTER -> openControlCenter()
            QwertyQuickAction.NOTIFICATIONS -> expandSystemNotifications()
            QwertyQuickAction.SETTINGS -> openGarahoSettings()
            QwertyQuickAction.DRAWER -> openGarahoDrawer()
            QwertyQuickAction.SEARCH -> openGarahoDrawer(startInListSearch = true)
            QwertyQuickAction.LOCK_SCREEN -> {
                home.showLockScreen()
                cancelQwertyPending()
            }
            QwertyQuickAction.WIFI -> launchQwertySettings(
                Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)
            )
            QwertyQuickAction.BLUETOOTH -> launchQwertySettings(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            QwertyQuickAction.MUTE -> toggleQwertyMute()
            QwertyQuickAction.FLASHLIGHT -> toggleQwertyTorch()
        }
    }

    private fun launchQwertySettings(vararg intents: Intent) {
        for (intent in intents) {
            if (runCatching { home.startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(home, R.string.z_failed, Toast.LENGTH_SHORT).show()
    }

    /** Mute toggle through AudioManager; falls back to the system Sound settings when denied. */
    private fun toggleQwertyMute() {
        val am = home.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager ?: return
        val ok = runCatching {
            val silent = am.ringerMode == AudioManager.RINGER_MODE_SILENT
            am.ringerMode = if (silent) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_SILENT
            true
        }.getOrDefault(false)
        if (!ok) launchQwertySettings(Intent(Settings.ACTION_SOUND_SETTINGS))
    }

    /** Flashlight toggle through CameraManager (API 23+); no-ops when the device has no flash. */
    private fun toggleQwertyTorch() {
        if (android.os.Build.VERSION.SDK_INT < 23) return
        val cm = home.getSystemService(CameraManager::class.java) ?: return
        runCatching {
            val ids = cm.cameraIdList
            val id = ids.firstOrNull { cid ->
                val ch = cm.getCameraCharacteristics(cid)
                ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids.firstOrNull { cid ->
                cm.getCameraCharacteristics(cid).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            qwertyTorchOn = !qwertyTorchOn
            cm.setTorchMode(id, qwertyTorchOn)
        }.onFailure {
            qwertyTorchOn = false
            Toast.makeText(home, R.string.z_failed, Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Safe touchpad → D-pad route. Reuses [onRepeatStep] with a positive repeat ordinal so the
     * first step can NEVER hit the Home default-state Left/Right quick-action branch
     * (`repeatCount == 0`), while drawer, keypad move/resize, live preview and selection focus
     * keep the exact same handling as a physical D-pad step.
     */
    fun onTouchpadStep(step: TouchpadStep): Boolean {
        val key = step.key
        if (!key.isDpad) return false
        return onRepeatStep(key, maxOf(1, step.repeat))
    }

    // ---------- HardwareKeyController.Listener ----------

    override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
        livePreview?.let { lp ->
            if (lp.isActive) return lp.handleRepeatStep(key, repeatCount)
        }
        if (isGarahoDrawerOpen()) {
            return garahoDrawer?.handleKeyStep(key) == true
        }
        val b = home.board
        val interruptedGlide = b.isReturnToTopAnimating
        if (interruptedGlide) {
            // User interrupted smooth return-to-top with D-pad: stop immediately at current
            // scroll offset and hand control back without firing default Left/Right shortcuts.
            b.cancelReturnToTopAnimation()
        }
        if (b.isKeypadMoving) {
            val dx = when (key) { GarahoKey.DPAD_LEFT -> -1; GarahoKey.DPAD_RIGHT -> 1; else -> 0 }
            val dy = when (key) { GarahoKey.DPAD_UP -> -1; GarahoKey.DPAD_DOWN -> 1; else -> 0 }
            if (dx != 0 || dy != 0) b.stepKeypadMove(dx, dy)
            return true
        }
        if (b.isKeypadResizing) {
            val dw = when (key) { GarahoKey.DPAD_LEFT -> -1; GarahoKey.DPAD_RIGHT -> 1; else -> 0 }
            val dh = when (key) { GarahoKey.DPAD_UP -> -1; GarahoKey.DPAD_DOWN -> 1; else -> 0 }
            if (dw != 0 || dh != 0) b.stepKeypadResize(dw, dh)
            return true
        }
        // Home Default State: Left/Right run configurable quick actions on first press; Up/Down enter Selection State
        if (!interruptedGlide && !b.isSelectionState && repeatCount == 0) {
            if (key == GarahoKey.DPAD_LEFT && keyConfig.defaultLeftAction != KeyAction.NONE) {
                executeAction(keyConfig.defaultLeftAction)
                return true
            }
            if (key == GarahoKey.DPAD_RIGHT && keyConfig.defaultRightAction != KeyAction.NONE) {
                executeAction(keyConfig.defaultRightAction)
                return true
            }
        }
        b.handleDpadFocus(key)
        syncSoftkeys()
        return true
    }

    override fun onShortPress(key: GarahoKey): Boolean {
        livePreview?.let { lp ->
            if (lp.isActive) return lp.handleShortPress(key)
        }
        if (isGarahoDrawerOpen()) {
            val handled = garahoDrawer?.handleShortPress(key) == true
            syncSoftkeys()
            return handled
        }
        val b = home.board

        // Fast Keypad Tile Move Mode
        if (b.isKeypadMoving) {
            when (key) {
                GarahoKey.OK -> { b.commitKeypadMove(); keyController.barrier(); syncSoftkeys(); return true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> { b.cancelKeypadMove(); keyController.barrier(); syncSoftkeys(); return true }
                GarahoKey.SOFT_RIGHT_TOP -> { b.cancelKeypadMove(); keyController.barrier(); syncSoftkeys(); return true }
                GarahoKey.SOFT_LEFT_BOTTOM -> { openMoveModeOptions(); return true }
                GarahoKey.SOFT_LEFT_TOP -> {
                    val fid = b.focusedTileId
                    b.commitKeypadMove()
                    if (fid != null) b.beginKeypadResize(fid)
                    syncSoftkeys(); return true
                }
                else -> {
                    if (key.grid3x4Index >= 0) {
                        b.jumpKeypadMoveByNumeric(key)
                        return true
                    }
                    return false
                }
            }
        }

        // Fast Keypad Tile Resize Mode
        if (b.isKeypadResizing) {
            when (key) {
                GarahoKey.OK -> { b.commitKeypadResize(); keyController.barrier(); syncSoftkeys(); return true }
                GarahoKey.SOFT_LEFT_BOTTOM, GarahoKey.SOFT_LEFT_TOP -> {
                    val fid = b.focusedTileId
                    b.commitKeypadResize()
                    if (fid != null) b.beginKeypadMove(fid)
                    syncSoftkeys(); return true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM, GarahoKey.SOFT_RIGHT_TOP -> {
                    b.cancelKeypadResize(); keyController.barrier(); syncSoftkeys(); return true
                }
                else -> return true
            }
        }

        // Dedicated OEM keys (standalone F1-F3 shortcuts were retired).
        if (handleDedicatedKey(key, longPress = false)) return true

        // Status Bar Focus State (KYF42 style)
        if (b.isStatusBarFocused) {
            when (key) {
                GarahoKey.OK -> {
                    if (keyConfig.statusBarSwap) openControlCenter() else expandSystemNotifications()
                    return true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    b.exitSelectionState(); syncSoftkeys(); return true
                }
                GarahoKey.SOFT_LEFT_BOTTOM -> { openControlCenter(); return true }
                GarahoKey.SOFT_LEFT_TOP -> { openGarahoSettings(); return true }
                GarahoKey.SOFT_RIGHT_TOP -> { openGarahoDrawer(); return true }
                else -> return false
            }
        }

        // Home Default State (no tile focused) — 100% aligned with SoftkeyScene.HOME_DEFAULT labels:
        // LT=Notify | LB=Edit | C=Apps | RT=Control | RB=Settings
        if (!b.isSelectionState) {
            // Numeric / * / # in Default State -> ACTION_DIAL prefill.
            if (key.isDialChar) {
                openDialerPrefill(key.dialChar)
                return true
            }
            when (key) {
                GarahoKey.OK -> { openGarahoDrawer(); return true }
                GarahoKey.BACK -> {
                    if (b.isScrolledDown()) b.scrollToTop(animated = true)
                    return true
                }
                GarahoKey.SOFT_LEFT_TOP -> { expandSystemNotifications(); return true }
                GarahoKey.SOFT_LEFT_BOTTOM -> { openDesktopEditMenu(); return true }
                GarahoKey.SOFT_RIGHT_TOP -> { openControlCenter(); return true }
                GarahoKey.SOFT_RIGHT_BOTTOM -> { openGarahoSettings(); return true }
                GarahoKey.HOME -> { b.scrollToTop(animated = true); return true }
                else -> return false
            }
        }

        // Home Selection State (tile focused) — 100% aligned with SoftkeyScene.HOME_SELECTED labels:
        // LT=Move | LB=Menu | C=Open | RT=Edit | RB=Back
        if (key.grid3x4Index >= 0) {
            val sp = b.resolveNumericTile(key)
            if (sp != null) {
                b.focusTileById(sp.tile.id, animate = true)
                if (focusConfig.numericDirectLaunch) {
                    activateTile(sp)
                }
                syncSoftkeys()
            } else if (home.model.layout.cols * home.model.layout.rows > 12) {
                b.cycleLargeGridZone()
            }
            return true
        }
        when (key) {
            GarahoKey.OK -> {
                val fid = b.focusedTileId
                val sp = home.model.layout.spans.firstOrNull { it.tile.id == fid }
                if (sp != null) activateTile(sp) else openGarahoDrawer()
                return true
            }
            GarahoKey.BACK, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                b.exitSelectionState()
                syncSoftkeys()
                return true
            }
            GarahoKey.HOME -> {
                b.exitSelectionState()
                b.scrollToTop(animated = true)
                syncSoftkeys()
                return true
            }
            GarahoKey.SOFT_LEFT_BOTTOM -> {
                val fid = b.focusedTileId
                val sp = home.model.layout.spans.firstOrNull { it.tile.id == fid }
                if (sp != null) openTileContextMenu(sp, fromDrawer = false) else openDesktopEditMenu()
                return true
            }
            GarahoKey.SOFT_LEFT_TOP -> {
                val fid = b.focusedTileId
                if (fid != null && !home.locked) {
                    b.beginKeypadMove(fid)
                    syncSoftkeys()
                }
                return true
            }
            GarahoKey.SOFT_RIGHT_TOP -> {
                openDesktopEditMenu()
                return true
            }
            else -> return false
        }
    }

    override fun onLongPress(key: GarahoKey): Boolean {
        if (livePreview?.isActive == true) return true
        if (isGarahoDrawerOpen()) {
            return garahoDrawer?.handleLongPress(key) == true
        }
        val b = home.board
        if (handleDedicatedKey(key, longPress = true)) return true

        if (b.isStatusBarFocused && key == GarahoKey.OK) {
            if (keyConfig.statusBarSwap) expandSystemNotifications() else openControlCenter()
            return true
        }
        // Non-GARAHO presets: long-press OK / Enter opens the Quick Home context menu instead
        // of jumping straight into Settings (tile context menu in selection state stays as-is).
        if (key == GarahoKey.OK && deviceInputConfig.preset.usesSoftkeySubstitutes &&
            deviceInputConfig.longPressOkMenu && !b.isStatusBarFocused &&
            !b.isSelectionState && !b.isKeypadMoving && !b.isKeypadResizing
        ) {
            openQuickHomeMenu()
            return true
        }
        if (!b.isSelectionState) {
            when (key) {
                GarahoKey.OK -> { openGarahoSettings(); return true }
                GarahoKey.SOFT_LEFT_BOTTOM -> { openGarahoSettings(); return true }
                GarahoKey.SOFT_RIGHT_BOTTOM -> { openControlCenter(); return true }
                else -> return false
            }
        } else {
            when (key) {
                GarahoKey.OK -> {
                    val fid = b.focusedTileId
                    val sp = home.model.layout.spans.firstOrNull { it.tile.id == fid }
                    if (sp != null) openTileContextMenu(sp, fromDrawer = false)
                    return true
                }
                GarahoKey.BACK -> {
                    b.exitSelectionState(); b.scrollToTop(animated = true); syncSoftkeys(); return true
                }
                else -> return false
            }
        }
    }

    override fun onTwoLayerChanged(group: Int) {
        syncSoftkeys()
    }

    override fun onTwoLayerDigit(group: Int, digit: Int): Boolean {
        val action = if (group == 1) keyConfig.group1.getOrNull(digit) else keyConfig.group2.getOrNull(digit)
        syncSoftkeys()
        if (!action.isNullOrEmpty() && action != KeyAction.NONE) {
            executeAction(action)
            return true
        }
        Toast.makeText(
            home,
            home.getString(R.string.gui_d_slot_unbound, if (group == 1) "*" else "#", digit),
            Toast.LENGTH_SHORT
        ).show()
        return true
    }

    // ---------- Actions & Screens ----------

    private fun handleDedicatedKey(key: GarahoKey, longPress: Boolean): Boolean {
        val action = when (key) {
            GarahoKey.MAIL -> keyConfig.mailKeyAction
            GarahoKey.BROWSER -> keyConfig.browserKeyAction
            GarahoKey.CAMERA -> keyConfig.cameraKeyAction
            GarahoKey.TV -> keyConfig.tvKeyAction
            GarahoKey.SIDE_1 -> keyConfig.side1KeyAction
            GarahoKey.SIDE_2 -> keyConfig.side2KeyAction
            else -> return false
        }
        if (action.isEmpty() || action == KeyAction.NONE) return false
        executeAction(action)
        return true
    }

    fun executeAction(action: String) {
        cancelQwertyPending()
        keyController.barrier()
        if (action.startsWith(KeyAction.APP_PREFIX)) {
            val id = action.removePrefix(KeyAction.APP_PREFIX)
            home.model.installed[id]?.let { home.launch(it) }
            return
        }
        when (action) {
            KeyAction.OPEN_DRAWER -> openGarahoDrawer()
            KeyAction.OPEN_SETTINGS -> openGarahoSettings()
            KeyAction.CONTROL_CENTER -> openControlCenter()
            KeyAction.MUSIC_CONTROL -> openMusicControlScreen()
            KeyAction.NOTIFICATIONS -> expandSystemNotifications()
            KeyAction.DESKTOP_EDIT -> openDesktopEditMenu()
            KeyAction.LOCK_SCREEN -> home.showLockScreen()
            KeyAction.WEATHER -> openWeatherDetail()
            KeyAction.CAMERA -> runCatching { home.startActivity(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
            KeyAction.MAIL -> runCatching { home.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)) }
                .onFailure { runCatching { home.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)) } }
            KeyAction.CONTACTS -> runCatching { home.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)) }
            KeyAction.CALL_LOG -> runCatching { home.startActivity(Intent(Intent.ACTION_VIEW, android.provider.CallLog.Calls.CONTENT_URI)) }
            KeyAction.SEARCH -> { openGarahoDrawer(startInListSearch = true) }
        }
    }

    private fun openDialerPrefill(ch: Char) {
        keyController.barrier()
        runCatching {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(ch.toString())))
            home.startActivity(intent)
        }.onFailure {
            runCatching { home.startActivity(Intent(Intent.ACTION_DIAL)) }
        }
    }

    fun expandSystemNotifications() {
        cancelQwertyPending()
        keyController.barrier()
        NotificationPanelLauncher.open(home, home.p) {
            Toast.makeText(
                home,
                home.getString(R.string.gui_s_130),
                Toast.LENGTH_SHORT
            ).show()
            openControlCenter()
        }
    }

    fun activateTile(span: Span) {
        val id = span.tile.id
        keyController.barrier()
        if (id.startsWith("widget/")) {
            val wv = home.widgetViews[id]
            if (wv != null && wv.visibility == View.VISIBLE) {
                focusedWidgetView = wv
                wv.enterKeypadFocus()
                syncSoftkeys()
            } else {
                openTileContextMenu(span, fromDrawer = false)
            }
            return
        }
        val rect = home.board.visibleRect(id) ?: RectF()
        when (id) {
            "drawer" -> openGarahoDrawer()
            "settings" -> openGarahoSettings()
            "control_center" -> openControlCenter()
            "music" -> openMusicControlScreen(rect)
            "calendar" -> openCalendarDetail(rect)
            "weather" -> openWeatherDetail(rect)
            "controls" -> openControlCenter()
            "clock", "alarm" -> home.tap(span, rect, 0.5f, 0.5f)
            else -> home.model.installed[id]?.let { home.launch(it, rect, source = span) }
        }
    }

    fun openGarahoDrawer(startInListSearch: Boolean = false) {
        cancelQwertyPending()
        home.board.cancelReturnToTopAnimation()
        if (isGarahoDrawerOpen()) {
            // Rapid re-open during a close transition: cancel exit and restore transforms.
            garahoDrawer?.cancelCloseForReopen()
            return
        }
        keyController.barrier()
        val drawer = GarahoDrawerView(
            home = home,
            keyConfig = keyConfig,
            onClose = { closeGarahoDrawer() },
            onOpenApp = { app, rect, iconRect ->
                keyController.barrier()
                home.launch(app, rect, sourceView = garahoDrawer ?: home.board, sourceIconRect = iconRect)
            },
            onOpenAppMenu = { app ->
                openAppContextMenu(app, fromDrawer = true, tile = home.model.tiles.firstOrNull { it.id == app.id })
            }
        )
        if (startInListSearch && !drawer.listMode) drawer.toggleListMode()
        garahoDrawer = drawer
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        drawer.reloadApps()
        wireDrawerSoftkeyBar(drawer)
        syncSoftkeys()
        home.bars()
    }

    /**
     * The drawer owns its own [SoftkeyBarView]; wire its labelled slots to the same logical
     * key dispatcher as the physical softkeys. Dialogs elsewhere remain keypad-driven and keep
     * their historical pass-through when no slot listener is bound.
     */
    private fun wireDrawerSoftkeyBar(drawer: View) {
        val bar = findSoftkeyBar(drawer) ?: return
        bar.onSlotClick = { slot -> onDrawerSoftkeySlotTapped(slot) }
    }

    private fun findSoftkeyBar(view: View): SoftkeyBarView? {
        if (view is SoftkeyBarView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findSoftkeyBar(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /** Touch click on the App Drawer's bottom bar → same handler the matching physical key uses. */
    fun onDrawerSoftkeySlotTapped(slot: SoftkeySlot) {
        val drawer = garahoDrawer ?: return
        if (!isGarahoDrawerOpen() || drawer.isClosing) return
        drawer.handleShortPress(SoftkeySlotPolicy.logicalKey(slot))
        syncSoftkeys()
        home.board.invalidate()
    }

    /** Material Design 2 surfaces governed independently by App UI Polarity + Internal UI Backdrop. */
    private fun internalUiTokens(): zes.grh.core.theme.InternalBackdropPolicy.Tokens {
        val sysNight = (home.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return zes.grh.core.theme.InternalBackdropPolicy.resolveTokens(home.p, sysNight)
    }
    private fun md2Surface(): Int = internalUiTokens().surface
    private fun md2Ink(): Int = internalUiTokens().ink
    private fun md2Accent(): Int = internalUiTokens().accent

    fun openControlCenter() {
        cancelQwertyPending()
        home.board.cancelReturnToTopAnimation()
        keyController.barrier()
        ControlCenterScreen(
            activity = home,
            keyConfig = keyConfig,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onDismissCallback = { keyController.barrier(); syncSoftkeys() }
        ).show()
    }

    fun openMusicControlScreen(originRect: RectF? = home.board.visibleRect("music")) {
        cancelQwertyPending()
        keyController.barrier()
        MusicControlScreen(
            activity = home,
            keyConfig = keyConfig,
            playback = home.controls.playbackRef,
            originRect = originRect,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onDismissCallback = { keyController.barrier(); syncSoftkeys() }
        ).show()
    }

    fun openCalendarDetail(originRect: RectF? = null) {
        cancelQwertyPending()
        keyController.barrier()
        DetailPages.showCalendarDetail(
            activity = home,
            keyConfig = keyConfig,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onOpenSystemCalendar = {
                runCatching { home.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)) }
            },
            originRect = originRect
        )
    }

    fun openWeatherDetail(originRect: RectF? = null) {
        cancelQwertyPending()
        keyController.barrier()
        DetailPages.showWeatherDetail(
            activity = home,
            keyConfig = keyConfig,
            weather = home.weather,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onConfigure = { home.weather.settings() },
            originRect = originRect
        )
    }

    fun openHiddenAppsManager() {
        cancelQwertyPending()
        keyController.barrier()
        HiddenAppsDialog(
            activity = home,
            keyConfig = keyConfig,
            allApps = home.model.installed.values.sortedBy { it.name },
            hiddenIds = home.model.hidden,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onCommit = { updatedHidden ->
                home.model.setHiddenApps(updatedHidden)
                home.refresh()
                garahoDrawer?.reloadApps()
            }
        ).show()
    }

    fun openPermissionsScreen() {
        cancelQwertyPending()
        keyController.barrier()
        GarahoPermissionsScreen(
            activity = home,
            keyConfig = keyConfig,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent()
        ) {
            val total = home.model.tiles.count { it.id.startsWith("widget/") }
            val active = home.widgetViews.size
            "$active/$total"
        }.show()
    }

    fun openSetupWizard() {
        cancelQwertyPending()
        if (setupWizardShowing) return
        setupWizardShowing = true
        keyController.barrier()
        SetupWizardDialog(
            activity = home,
            prefs = home.p,
            keyConfig = keyConfig,
            softkeyConfig = softkeyConfig,
            focusConfig = focusConfig,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            onOpenLanguagePicker = { openLanguageDialog() },
            onApplyGrid = { c, r ->
                home.p.edit().putInt("cols", c).putInt("rows", r).apply()
                home.model.adaptSizesForColumns(c)
                home.refresh()
            },
            onApplyHomePreset = { preset ->
                home.model.applyHomePreset(preset)
                home.refresh()
            },
            onOpenPermissions = { openPermissionsScreen() },
            onOpenBackupImport = { showBackupCenter(home) },
            onFinished = { keyController.barrier(); syncThemeAndInsets(); home.refresh() },
            onClosed = { setupWizardShowing = false }
        ).show()
    }

    fun openGarahoSettings() {
        cancelQwertyPending()
        home.board.cancelReturnToTopAnimation()
        keyController.barrier()
        SettingsHistory.recordCurrent(home)
        GarahoSettingsScreen(
            activity = home,
            prefs = home.p,
            keyConfig = keyConfig,
            softkeyConfig = softkeyConfig,
            focusConfig = focusConfig,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            callbacks = object : GarahoSettingsScreen.Callbacks {
                override fun onSettingsChanged() {
                    // Theme/wall/shadow changes must rebuild the live Material + Activity
                    // window (FLAG_SHOW_WALLPAPER + transparent background) immediately;
                    // previously only prefs changed and Home kept the old canvas until restart.
                    home.visuals.update()
                    syncThemeAndInsets()
                    home.refresh()
                    home.board.invalidate()
                    garahoDrawer?.reloadApps()
                }
                override fun onApplyHomePreset(preset: HomeLayoutPreset) {
                    home.model.applyHomePreset(preset)
                    home.refresh()
                }
                override fun onApplyGridColsRows(cols: Int, rows: Int) {
                    home.p.edit().putInt("cols", cols).putInt("rows", rows).apply()
                    home.model.adaptSizesForColumns(cols)
                    home.refresh()
                }
                override fun onApplyPreviewGridColsRows(cols: Int, rows: Int) {
                    home.p.edit().putInt("cols", cols).putInt("rows", rows).apply()
                    val baseSnap = previewBaseTilesSnapshot
                    if (baseSnap != null) {
                        home.model.adaptSizesFromSnapshot(baseSnap, cols)
                    } else {
                        home.model.adaptSizesForColumns(cols)
                    }
                    home.refresh()
                }
                override fun onLaunchLivePreview(
                    isDrawer: Boolean,
                    params: List<LivePreviewOverlay.PreviewParam>,
                    initialTarget: LivePreviewTarget,
                    onRollbackSession: (() -> Unit)?,
                    onFinished: (committed: Boolean) -> Unit
                ) {
                    val openedDrawerForPreview = isDrawer && !isGarahoDrawerOpen()
                    if (openedDrawerForPreview) openGarahoDrawer()
                    val preTilesSnap = if (!isDrawer) home.model.snapshotTilesJson() else null
                    previewBaseTilesSnapshot = preTilesSnap
                    val rollbackAll: () -> Unit = {
                        onRollbackSession?.invoke()
                        if (preTilesSnap != null) {
                            home.model.restoreTilesJson(preTilesSnap)
                        }
                        home.visuals.update()
                        syncThemeAndInsets()
                        home.refresh()
                        home.board.invalidate()
                        garahoDrawer?.reloadApps()
                    }
                    val ov = LivePreviewOverlay(
                        activity = home,
                        container = root,
                        items = params,
                        initialTarget = initialTarget,
                        accentColor = home.accent,
                        onRollbackSession = rollbackAll
                    ) { committed, returnToCaller ->
                        livePreview = null
                        previewBaseTilesSnapshot = null
                        if (openedDrawerForPreview) {
                            garahoDrawer?.closeNow()
                            garahoDrawer = null
                            home.ensureDesktopVisible()
                        }
                        keyController.barrier()
                        home.visuals.update()
                        syncThemeAndInsets()
                        home.refresh()
                        garahoDrawer?.reloadApps()
                        if (returnToCaller) {
                            onFinished(committed)
                        }
                    }
                    livePreview = ov
                    ov.start()
                    syncSoftkeys()
                }
                override fun onOpenThemeEditor() = home.visuals.themeSettings()
                override fun onOpenIconEditor() = home.visuals.iconSettings()
                override fun onOpenFontEditor() = FontEditorDialog(home, keyConfig).show()
                override fun onOpenKeyLearning(start: GarahoKey?) {
                    keyController.barrier()
                    zes.grh.core.keypad.KeyLearningDialog(
                        activity = home,
                        keyConfig = keyConfig,
                        surfaceColor = home.visuals.surface,
                        inkColor = home.ink,
                        accentColor = md2Accent(),
                        startKey = start,
                        onFinished = {
                            keyController.barrier()
                            syncSoftkeys()
                            home.refresh()
                        }
                    ).show()
                }
                override fun onIconCacheAction(rebuild: Boolean) {
                    home.visuals.clearIcons()
                    if (rebuild) {
                        home.visuals.prewarmIcons(home.model.installed.values.map { it.component })
                    }
                    home.refresh()
                    home.board.invalidate()
                }
                override fun onOpenMotionEditor() = home.motion.settings()
                override fun onOpenClockEditor() = home.widgets.editClock(2, 2)
                override fun onOpenCalendarSettings() = home.widgets.calendarSettings()
                override fun onOpenWeatherSettings() = home.weather.settings()
                override fun onOpenAlarmSettings() = home.widgets.alarmSettings()
                override fun onOpenControlCenter() = openControlCenter()
                override fun onOpenLockScreenSettings() = zes.grh.ui.settings.LockScreenSettings.show(home)
                override fun onOpenSetupWizard() = openSetupWizard()
                override fun onOpenBackupPanel() = showBackupCenter(home)
                override fun onOpenPresetsPanel() = showPresets(home)
                override fun onOpenPermissionsScreen() = openPermissionsScreen()
                override fun onOpenHiddenApps() = openHiddenAppsManager()
                override fun onOpenLanguagePicker() = openLanguageDialog()
                override fun onOpenGuide() = zes.grh.ui.settings.showGuide(home)
                override fun onOpenAbout() = zes.grh.ui.settings.showAbout(home)
                override fun onUndoSettings(): Boolean = SettingsHistory.restoreLatest(home)
                override fun onResetAllSettings() {
                    home.p.edit().clear().apply()
                    keyConfig.resetDefaults()
                    syncThemeAndInsets()
                    home.recreate()
                }
                override fun onDismissed() {
                    keyController.barrier()
                    syncThemeAndInsets()
                }
            }
        ).show()
    }

    private fun openLanguageDialog() {
        // Highlight the active choice: Follow System (row 0) only when no explicit locale is
        // stored; otherwise the saved explicit locale (legacy tags map to their canonical row).
        // The four Chinese choices are universal native endonyms (identical in all 14 locales);
        // only the Follow System row is localized per UI locale. Each explicit option pins its
        // own BCP-47 text locale so native glyphs render even under English/Japanese UI.
        val activeIndex = zes.grh.core.Languages.languagePickerIndex(home.p.getString("lang", "").orEmpty())
        val choices = zes.grh.core.Localization.localizedLanguageChoices(home)
        val menu = ContextMenuDialog(home, keyConfig, home.getString(R.string.gui_s_089), null,
            md2Surface(), md2Ink(), md2Accent())
        menu.addChoice(home.getString(R.string.gui_s_095), activeIndex == 0) { home.language("") }
        choices.forEachIndexed { i, choice ->
            menu.addChoice(
                choice.label,
                activeIndex == i + 1,
                zes.grh.core.Localization.choiceTextLocale(choice.tag)
            ) { home.language(choice.tag) }
        }
        menu.show()
    }

    // ---------- Context Menus ----------

    fun openTileContextMenu(span: Span, fromDrawer: Boolean) {
        home.board.cancelReturnToTopAnimation()
        val id = span.tile.id
        val app = home.model.installed[id]
        if (app != null) {
            openAppContextMenu(app, fromDrawer, span.tile)
            return
        }
        keyController.barrier()
        val label = home.displayLabelForTile(id)
        val menu = ContextMenuDialog(home, keyConfig, label, null, md2Surface(), md2Ink(), md2Accent(), animatePanel = true) {
            keyController.barrier(); syncSoftkeys()
        }
        if (id.startsWith("widget/")) {
            menu.add(home.getString(R.string.gui_s_094)) { activateTile(span) }
            if (!home.locked) {
                menu.add(home.getString(R.string.gui_s_101)) { home.board.beginKeypadMove(id); syncSoftkeys() }
                menu.add(home.getString(R.string.gui_s_126)) { home.board.beginKeypadResize(id); syncSoftkeys() }
            }
            val bgCfg = WidgetBgPrefs.get(home.p, id)
            val bgHint = if (bgCfg.enabled) "${bgCfg.opacity}%" else home.getString(R.string.gui_s_110)
            menu.add("${home.getString(R.string.gui_s_131)} ($bgHint)") {
                openWidgetBgDialog(id)
            }
            menu.add(home.getString(R.string.gui_s_121)) { home.refresh() }
            if (runCatching {
                    val wid = id.substringAfter('/').toIntOrNull()
                    wid != null && android.appwidget.AppWidgetManager.getInstance(home).getAppWidgetInfo(wid)?.configure != null
                }.getOrDefault(false)) {
                menu.add(home.getString(R.string.gui_s_091)) { home.configureHostedWidget(span.tile) }
            }
            if (!home.locked) {
                menu.add(home.getString(R.string.gui_s_122), destructive = true,
                    confirmPrompt = home.getString(R.string.gui_s_124)) {
                    home.removeTileAnimated(span.tile)
                }
            }
        } else {
            menu.add(home.getString(R.string.gui_s_113)) { activateTile(span) }
            if (!home.locked) {
                menu.add(home.getString(R.string.gui_s_102)) { home.board.beginKeypadMove(id); syncSoftkeys() }
                menu.add(home.getString(R.string.gui_d_resize_dim, span.w, span.h)) {
                    home.board.beginKeypadResize(id); syncSoftkeys()
                }
            }
            if (id in WidgetParts.parts || id == "clock") {
                menu.add(home.getString(R.string.gui_s_127)) {
                    openKeypadSubGridEditor(span)
                }
            }
            if (id == "music") {
                val curR = home.p.getInt("controls.coverRadius", FactoryDefaults.MUSIC_COVER_RADIUS_PCT).coerceIn(0, 50)
                menu.add("${home.getString(R.string.settings_v2_music_cover_radius)} ($curR%)") {
                    openMusicCoverRadiusDialog()
                }
            }
            menu.add(home.getString(R.string.gui_s_133)) {
                openPerTileLayerMenu(id)
            }
            if (id == "weather") menu.add(home.getString(R.string.gui_s_090)) { home.weather.settings() }
            if (id == "clock") menu.add(home.getString(R.string.gui_s_084)) { home.widgets.editClock(span.w, span.h) }
            if (!home.locked) {
                menu.add(home.getString(R.string.gui_s_123), destructive = true,
                    confirmPrompt = home.getString(R.string.gui_d_remove_confirm, label)) {
                    home.removeTileAnimated(span.tile)
                }
            }
        }
        menu.show()
    }

    private fun openAppContextMenu(app: App, fromDrawer: Boolean, tile: Tile?) {
        keyController.barrier()
        val menu = ContextMenuDialog(home, keyConfig, app.name, null, md2Surface(), md2Ink(), md2Accent(), animatePanel = true) {
            keyController.barrier(); syncSoftkeys()
        }
        menu.add(home.getString(R.string.gui_s_115)) { home.launch(app) }
        if (fromDrawer) {
            menu.add(home.getString(R.string.gui_s_118)) { home.pin(app.id) }
            menu.add(home.getString(R.string.gui_s_104)) { garahoDrawer?.startFreeMoveSelected() }
        } else if (tile != null && !home.locked) {
            menu.add(home.getString(R.string.gui_s_103)) { home.board.beginKeypadMove(tile.id); syncSoftkeys() }
            menu.add(home.getString(R.string.gui_d_resize_tile_dim, tile.w, tile.h)) {
                home.board.beginKeypadResize(tile.id); syncSoftkeys()
            }
            if (tile.w != tile.h || tile.w > 1) {
                menu.add(home.getString(R.string.gui_s_128)) {
                    val sp = home.model.layout.spans.firstOrNull { it.tile.id == tile.id }
                    if (sp != null) openKeypadSubGridEditor(sp)
                }
            }
            menu.add(home.getString(R.string.gui_s_132)) { openPerTileLayerMenu(tile.id) }
            menu.add(home.getString(R.string.gui_s_107)) {
                home.model.recordUndoSnapshot()
                home.board.beginKeypadMove(tile.id); home.board.moveKeypadTileToTop(); home.board.commitKeypadMove()
            }
            menu.add(home.getString(R.string.gui_s_105)) {
                home.model.recordUndoSnapshot()
                home.board.beginKeypadMove(tile.id); home.board.moveKeypadTileToBottom(); home.board.commitKeypadMove()
            }
        }
        menu.add(home.getString(R.string.gui_s_093)) { home.visuals.editIcon(app.component) }
        menu.add(home.getString(R.string.gui_s_085)) {
            runCatching { home.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.component.packageName}"))) }
        }
        if (!fromDrawer && tile != null && !home.locked) {
            menu.add(home.getString(R.string.gui_s_138)) {
                home.removeTileAnimated(tile)
            }
        }
        if (!home.locked) {
            menu.add(home.getString(R.string.gui_s_097), destructive = true,
                confirmPrompt = home.getString(R.string.gui_s_098)) {
                home.model.hideApp(app.id)
                home.refresh()
                garahoDrawer?.reloadApps()
            }
        }
        menu.add(home.getString(R.string.gui_s_137), destructive = true,
            confirmPrompt = home.getString(R.string.gui_d_uninstall_confirm, app.name)) {
            runCatching { home.startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null))) }
        }
        menu.show()
    }


    /**
     * Full-screen MD2 editor for a widget tile's background.
     *
     * The old floating 90%-wide rounded dialog is replaced by the shared Settings page family:
     * flat surface, 22sp neutral title at the 16dp keyline, full-width tonal-focus rows, a
     * bound SoftkeyBar and an instant page transition. All live-preview and key behaviour is
     * unchanged: WidgetBgPrefs is written and the board invalidated on every step, ↑↓ switch
     * rows, ←→ toggle the switch or step opacity (10 after repeatCount > 2), OK toggles row 0
     * or commits/closes row 1, and Back / the right softkeys dismiss.
     */
    private fun openWidgetBgDialog(widgetId: String) {
        val d = home.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()
        val surface = md2Surface()
        val ink = md2Ink()
        val accent = md2Accent()
        val accentText = FullscreenDialogChrome.accentText(accent, surface)
        val initial = WidgetBgPrefs.get(home.p, widgetId)
        var enabled = initial.enabled
        var opacity = initial.opacity
        var sel = 0

        val dlg = KeypadDialog(home, keyConfig, home.p)
        val root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surface)
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(
            FullscreenDialogChrome.title(home, home.getString(R.string.gui_s_131), ink) { dp(it) },
            LinearLayout.LayoutParams(-1, -2)
        )
        val content = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        val rows = ArrayList<LinearLayout>()
        val valViews = ArrayList<TextView>()

        fun render() {
            if (valViews.size < 2) return
            valViews[0].text = if (enabled) home.getString(R.string.gui_s_111) else home.getString(R.string.gui_s_110)
            valViews[1].text = "$opacity%"
            for (i in rows.indices) {
                val focused = i == sel
                FullscreenDialogChrome.applyFlatRowFocus(rows[i], focused, surface, accent)
                rows[i].alpha = if (i == 1 && !enabled) 0.45f else 1f
                valViews[i].setTextColor(if (focused) accentText else ColorUtils.setAlphaComponent(ink, 185))
            }
        }

        content.addView(TextView(home).apply {
            text = home.getString(R.string.gui_s_413)
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            setTextColor(ColorUtils.setAlphaComponent(ink, 175))
            setLineSpacing(0f, 1.15f)
            setPadding(dp(16), dp(4), dp(16), dp(12))
        }, LinearLayout.LayoutParams(-1, -2))
        val labels = listOf(
            home.getString(R.string.settings_v2_widget_bg_enable),
            home.getString(R.string.settings_v2_widget_bg_opacity)
        )
        for (i in labels.indices) {
            val r = LinearLayout(home).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    sel = i
                    render()
                }
                DialogFocus.stripNativeFocus(this)
            }
            val lt = TextView(home).apply {
                text = labels[i]
                textSize = UiTypography.ROW_SP
                typeface = FontManager.current
                setTextColor(ink)
            }
            val vt = TextView(home).apply {
                textSize = UiTypography.VALUE_SP
                gravity = Gravity.END
                fontFeatureSettings = UiTypography.TABULAR_FEATURES
            }
            r.addView(lt, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(vt, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
            rows.add(r)
            valViews.add(vt)
            content.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        val scroll = ScrollView(home).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fun applyLive() {
            WidgetBgPrefs.set(home.p, widgetId, WidgetBgPrefs.Config(enabled, opacity))
            home.board.invalidate()
            render()
        }
        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean = when (key) {
                GarahoKey.DPAD_UP, GarahoKey.DPAD_DOWN -> { sel = if (sel == 0) 1 else 0; render(); true }
                GarahoKey.DPAD_LEFT -> {
                    if (sel == 0) enabled = !enabled else opacity = (opacity - if (repeatCount > 2) 10 else 5).coerceIn(0, 100)
                    applyLive(); true
                }
                GarahoKey.DPAD_RIGHT -> {
                    if (sel == 0) enabled = !enabled else opacity = (opacity + if (repeatCount > 2) 10 else 5).coerceIn(0, 100)
                    applyLive(); true
                }
                else -> false
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> {
                    if (sel == 0) { enabled = !enabled; applyLive() } else dlg.dismiss()
                    true
                }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    dlg.dismiss(); true
                }
                else -> false
            }
        }

        val soft = SoftkeyBarView(home, home.p).apply {
            applyTheme(surface, ink, accent)
        }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        render()
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surface)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyBarView.defaultLabels(home, SoftkeyScene.MENU))
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        dlg.setOnDismissListener { keyController.barrier(); syncSoftkeys() }
        PanelMotion.applyInstant(dlg)
        dlg.show()
    }

    /**
     * Full-screen MD2 editor for the album-cover corner radius (0..50%).
     *
     * Replaces the old floating rounded dialog with the same Settings page family and an
     * instant page entry. The live preview and every key are unchanged: ←→ step by 2 (5 after
     * repeatCount > 3), OK keeps the live value, and Back / the right softkeys / hang-up
     * restore the pre-open [initial] value before closing.
     */
    private fun openMusicCoverRadiusDialog() {
        val d = home.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()
        val surface = md2Surface()
        val ink = md2Ink()
        val accent = md2Accent()
        val accentText = FullscreenDialogChrome.accentText(accent, surface)
        val initial = home.p.getInt("controls.coverRadius", FactoryDefaults.MUSIC_COVER_RADIUS_PCT).coerceIn(0, 50)
        var cur = initial
        val dlg = KeypadDialog(home, keyConfig, home.p)
        val root = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surface)
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(
            FullscreenDialogChrome.title(home, home.getString(R.string.settings_v2_music_cover_radius), ink) { dp(it) },
            LinearLayout.LayoutParams(-1, -2)
        )
        val content = LinearLayout(home).apply {
            orientation = LinearLayout.VERTICAL
            DialogFocus.blockDescendantFocus(this)
        }
        val valueTv = TextView(home).apply {
            text = "$cur%"
            textSize = UiTypography.DISPLAY_SP
            fontFeatureSettings = UiTypography.TABULAR_FEATURES
            setTextColor(accentText)
            typeface = UiTypography.headingFace()
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(18), dp(16), dp(10))
            setTextIsSelectable(false)
        }
        content.addView(valueTv, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(home).apply {
            text = home.getString(R.string.gui_s_139)
            textSize = UiTypography.HINT_SP
            typeface = FontManager.current
            setTextColor(ColorUtils.setAlphaComponent(ink, 175))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setPadding(dp(16), dp(4), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(home).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(-1, -2))
            DialogFocus.blockDescendantFocus(this)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        fun applyLive(v: Int) {
            cur = v.coerceIn(0, 50)
            valueTv.text = "$cur%"
            home.p.edit().putInt("controls.coverRadius", cur).apply()
            home.board.invalidate()
        }
        dlg.returnHomeAction = {
            home.p.edit().putInt("controls.coverRadius", initial).apply()
            home.board.invalidate()
            dlg.dismiss()
        }
        dlg.keyController.listener = object : HardwareKeyController.Listener {
            override fun onRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
                val step = if (repeatCount > 3) 5 else 2
                return when (key) {
                    GarahoKey.DPAD_LEFT -> { applyLive(cur - step); true }
                    GarahoKey.DPAD_RIGHT -> { applyLive(cur + step); true }
                    else -> false
                }
            }

            override fun onShortPress(key: GarahoKey): Boolean = when (key) {
                GarahoKey.OK -> { dlg.dismiss(); true }
                GarahoKey.BACK, GarahoKey.SOFT_RIGHT_TOP, GarahoKey.SOFT_RIGHT_BOTTOM -> {
                    home.p.edit().putInt("controls.coverRadius", initial).apply()
                    home.board.invalidate()
                    dlg.dismiss(); true
                }
                else -> false
            }
        }

        val soft = SoftkeyBarView(home, home.p).apply { applyTheme(surface, ink, accent) }
        root.addView(soft, LinearLayout.LayoutParams(-1, -2))
        dlg.setContentView(root)
        dlg.configureFullscreenWindow(surface)
        dlg.bindSoftkeyBar(soft)
        dlg.syncSoftkeys(SoftkeyScene.MENU, SoftkeyBarView.defaultLabels(home, SoftkeyScene.MENU))
        FullscreenDialogChrome.bindSoftkeyTaps(dlg, soft)
        dlg.setOnDismissListener { keyController.barrier(); syncSoftkeys() }
        PanelMotion.applyInstant(dlg)
        dlg.show()
    }

    private fun openPerTileLayerMenu(tileId: String) {
        val cur = focusConfig.perTileOverrides[tileId] ?: PerTileLayerOverride()
        val menu = ContextMenuDialog(home, keyConfig, home.getString(R.string.gui_s_117), null,
            md2Surface(), md2Ink(), md2Accent(), animatePanel = true)
        menu.add(home.getString(R.string.gui_s_120)) {
            focusConfig.setTileOverride(tileId, cur.copy(bgOpacity = 0)); home.board.invalidate()
        }
        menu.add(home.getString(R.string.gui_s_096)) {
            focusConfig.setTileOverride(tileId, cur.copy(bgOpacity = 50)); home.board.invalidate()
        }
        menu.add(home.getString(R.string.gui_s_112)) {
            focusConfig.setTileOverride(tileId, cur.copy(bgOpacity = 100)); home.board.invalidate()
        }
        menu.add(home.getString(R.string.gui_s_134)) {
            focusConfig.setTileOverride(tileId, cur.copy(hideIcon = !(cur.hideIcon ?: false))); home.board.invalidate()
        }
        menu.add(home.getString(R.string.gui_s_135)) {
            focusConfig.setTileOverride(tileId, cur.copy(hideLabel = !(cur.hideLabel ?: false))); home.board.invalidate()
        }
        menu.add(home.getString(R.string.gui_s_125)) {
            focusConfig.setTileOverride(tileId, null); home.board.invalidate()
        }
        menu.show()
    }

    fun openKeypadSubGridEditor(span: Span) {
        val id = span.tile.id
        KeypadSubGridEditorDialog(
            activity = home,
            prefs = home.p,
            keyConfig = keyConfig,
            tileId = id,
            tileTitle = home.displayLabelForTile(id),
            tileSpanW = span.w,
            tileSpanH = span.h,
            surfaceColor = md2Surface(),
            inkColor = md2Ink(),
            accentColor = md2Accent(),
            home = home,
            tileSpan = span,
            onChanged = {
                home.refresh()
                home.board.invalidate()
            }
        ).show()
    }

    private fun openMoveModeOptions() {
        val b = home.board
        val menu = ContextMenuDialog(home, keyConfig, home.getString(R.string.gui_s_100), null,
            md2Surface(), md2Ink(), md2Accent(), animatePanel = true)
        menu.add(home.getString(R.string.gui_s_119)) { b.commitKeypadMove(); syncSoftkeys() }
        menu.add(home.getString(R.string.gui_s_108)) { b.moveKeypadTileToTop() }
        menu.add(home.getString(R.string.gui_s_106)) { b.moveKeypadTileToBottom() }
        menu.add(home.getString(R.string.gui_s_129)) {
            val fid = b.focusedTileId; b.commitKeypadMove(); if (fid != null) b.beginKeypadResize(fid); syncSoftkeys()
        }
        menu.add(home.getString(R.string.gui_s_088)) { b.cancelKeypadMove(); syncSoftkeys() }
        menu.show()
    }

    fun openDesktopEditMenu() {
        cancelQwertyPending()
        home.board.cancelReturnToTopAnimation()
        keyController.barrier()
        val menu = ContextMenuDialog(home, keyConfig, home.getString(R.string.gui_s_092), null,
            md2Surface(), md2Ink(), md2Accent(), animatePanel = true) { keyController.barrier(); syncSoftkeys() }
        menu.add(home.getString(R.string.gui_s_116)) { openGarahoDrawer() }
        menu.add(home.getString(R.string.gui_s_081)) { home.pin("control_center") }
        menu.add(home.getString(R.string.gui_s_080)) { home.pin("clock") }
        menu.add(home.getString(R.string.gui_s_079)) { home.pin("calendar") }
        menu.add(home.getString(R.string.gui_s_083)) { home.pin("weather") }
        menu.add(home.getString(R.string.gui_s_082)) { home.pin("music") }
        menu.add(home.getString(R.string.gui_s_078)) { home.pin("alarm") }
        menu.add(home.getString(R.string.gui_s_077)) { home.pickAppWidget() }
        menu.add(home.getString(R.string.gui_s_136)) {
            if (home.model.undoLastLayoutChange()) {
                home.refresh()
                Toast.makeText(home, home.getString(R.string.gui_s_099), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(home, home.getString(R.string.gui_s_109), Toast.LENGTH_SHORT).show()
            }
        }
        menu.add(home.getString(R.string.gui_s_114)) { openGarahoSettings() }
        menu.show(desktopPanel = true)
    }

    /**
     * Quick Home menu returned by a long-press on empty space. Every row uses existing
     * 14-language strings so no new locale keys are introduced.
     */
    fun openQuickHomeMenu() {
        cancelQwertyPending()
        home.board.cancelReturnToTopAnimation()
        keyController.barrier()
        val menu = ContextMenuDialog(
            home, keyConfig, home.getString(R.string.gui_s_246), null,
            md2Surface(), md2Ink(), md2Accent(), animatePanel = true
        ) { keyController.barrier(); syncSoftkeys() }
        menu.add(home.getString(R.string.gui_s_092)) { openDesktopEditMenu() }
        menu.add(home.getString(R.string.gui_s_077)) { home.pickAppWidget() }
        menu.add(home.getString(R.string.settings_v2_sec_wallpaper)) { launchQuickWallpaperPicker() }
        menu.add(home.getString(R.string.gui_s_035)) { openGarahoSettings() }
        menu.add(home.getString(R.string.z_gestures)) { openHomeGestureMenu() }
        if (home.model.layout.infinite) {
            menu.add(home.getString(R.string.board_infinite)) { home.spaceMenu() }
        }
        menu.show(desktopPanel = true)
    }

    /** Cycles each Home touch-gesture switch in place; labels refresh immediately on re-open. */
    private fun openHomeGestureMenu() {
        keyController.barrier()
        val on = home.getString(R.string.gui_s_111)
        val off = home.getString(R.string.gui_s_110)
        fun state(value: Boolean) = if (value) on else off
        val menu = ContextMenuDialog(
            home, keyConfig, home.getString(R.string.z_gestures), null,
            md2Surface(), md2Ink(), md2Accent(), animatePanel = true
        ) { keyController.barrier(); syncSoftkeys() }
        menu.add(home.getString(R.string.z_swipe_drawer) + ": " +
            state(HomeGesturePolicy.swipeUpEnabled(home.p))) {
            val next = !home.p.getBoolean(HomeGesturePolicy.KEY_SWIPE_DRAWER, true)
            home.p.edit().putBoolean(HomeGesturePolicy.KEY_SWIPE_DRAWER, next).apply()
            openHomeGestureMenu()
        }
        menu.add("↓ " + downTargetLabel(HomeGesturePolicy.swipeDownAction(home.p))) {
            HomeGesturePolicy.cycleSwipeDownTarget(home.p)
            openHomeGestureMenu()
        }
        menu.add(home.getString(R.string.gui_s_264) + ": " +
            state(HomeGesturePolicy.longPressQuickMenuEnabled(home.p))) {
            val next = !home.p.getBoolean(HomeGesturePolicy.KEY_LONG_PRESS_MENU, true)
            home.p.edit().putBoolean(HomeGesturePolicy.KEY_LONG_PRESS_MENU, next).apply()
            openHomeGestureMenu()
        }
        menu.add(home.getString(R.string.gui_s_216) + ": " +
            doubleTapLabel(HomeGesturePolicy.doubleTapAction(home.p))) {
            HomeGesturePolicy.cycleDoubleTapAction(home.p)
            openHomeGestureMenu()
        }
        menu.add(home.getString(R.string.gui_s_245) + ": " +
            state(home.p.getBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, false))) {
            val next = !home.p.getBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, false)
            home.p.edit().putBoolean(HomeGesturePolicy.KEY_HIDE_BAR_ON_HOME, next).apply()
            syncSoftkeys()
            openHomeGestureMenu()
        }
        menu.show(desktopPanel = true)
    }

    private fun downTargetLabel(action: HomeGesturePolicy.DownAction): String = when (action) {
        HomeGesturePolicy.DownAction.CONTROL_CENTER -> home.getString(R.string.gui_s_009)
        HomeGesturePolicy.DownAction.NOTIFICATIONS -> home.getString(R.string.gui_s_021)
        HomeGesturePolicy.DownAction.SETTINGS -> home.getString(R.string.gui_s_035)
        HomeGesturePolicy.DownAction.OFF -> home.getString(R.string.gui_s_110)
    }

    private fun doubleTapLabel(action: HomeGesturePolicy.DoubleTapAction): String = when (action) {
        HomeGesturePolicy.DoubleTapAction.NONE -> home.getString(R.string.gui_s_110)
        HomeGesturePolicy.DoubleTapAction.LOCK -> home.getString(R.string.lock_screen_title)
        HomeGesturePolicy.DoubleTapAction.SETTINGS -> home.getString(R.string.gui_s_035)
    }

    /** Wallpaper SAF picker; Home.onActivityResult(611) → visuals.result already applies it. */
    private fun launchQuickWallpaperPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        runCatching { home.startActivityForResult(intent, 611) }.onFailure {
            Toast.makeText(home, R.string.z_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- Softkey Bar Synchronization ----------

    fun syncSoftkeys() {
        // The lock page handles its own unlock keys; hide the Home softkey bar while locked.
        if (home.isLockShowing()) {
            idleHideHandler.removeCallbacks(idleHideRunnable)
            idleBarHidden = false
        }
        if (home.isLockShowing()) {
            softkeyBar.visibility = View.GONE
            return
        }
        // Live Preview owns the bottom softkey bar even when previewing over the App Drawer.
        if (livePreview?.isActive == true) {
            idleHideHandler.removeCallbacks(idleHideRunnable)
            restoreIdleHiddenBottomBar()
            softkeyBar.hostWindow = home.window
            softkeyBar.config = softkeyConfig
            softkeyBar.suppressedByHomeGestures = false
            softkeyBar.keyCues = softkeyKeyCues()
            softkeyBar.updateScene(SoftkeyScene.PREVIEW, SoftkeyBarView.defaultLabels(home, SoftkeyScene.PREVIEW, keyConfig))
            softkeyBar.bringToFront()
            syncBottomReservedInset()
            return
        }
        if (isGarahoDrawerOpen()) {
            idleHideHandler.removeCallbacks(idleHideRunnable)
            idleBarHidden = false
            softkeyBar.visibility = View.GONE
            garahoDrawer?.syncChrome()
            return
        }
        val scene = currentHomeScene()
        val touchDevice = home.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        softkeyBar.suppressedByHomeGestures = HomeGesturePolicy.shouldHideBarOnHome(home.p, touchDevice)
        softkeyBar.hostWindow = home.window
        softkeyBar.config = softkeyConfig
        softkeyBar.keyCues = softkeyKeyCues()
        if (idleBarHidden && !idleBarSnapshot().eligible) {
            restoreIdleHiddenBottomBar()
        }
        val eff = OemSoftkeyBridge.effectiveEngine(home, softkeyConfig, home.window)
        val oemHiddenNow = eff == SoftkeyBarEngine.OEM_NATIVE && isHomeBottomBarHidden()
        if (oemHiddenNow != lastOemBarHidden) {
            lastOemBarHidden = oemHiddenNow
            home.bars()
        }
        if (!idleBarHidden) {
            softkeyBar.updateScene(scene, SoftkeyBarView.defaultLabels(home, scene, keyConfig))
        }
        syncBottomReservedInset()
        scheduleIdleBottomBarHide()
    }
}
