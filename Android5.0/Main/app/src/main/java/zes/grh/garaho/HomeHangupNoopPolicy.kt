package zes.grh.garaho

/**
 * Pure decision for the Hangup-at-settled-Home-root fast path (Bug 1).
 *
 * When the Home root is already in its default, top, uncovered state, a hardware hang-up has
 * nothing to unwind. Running the generic global-home reset in that situation is what made the
 * Modern-theme wallpaper visibly stutter: it re-applied the window bar/inset flags
 * (`SystemBarsHelper.apply` -> `updateViewLayout`/`requestApplyInsets`), called
 * `Visuals.prepare(...)` again (wallpaper/stamp rebind), and invoked the zero-distance
 * `smoothScrollToTopForHangup()` animator path (`moveTo` + `invalidate` of the whole board).
 * [State.isCleanRoot] lets Home skip all of it and leave only non-visual fresh-press barriers.
 *
 * Also used after the in-root App Drawer was dismissed synchronously: if closing the drawer
 * left Home at the clean top root, the rest of the reset is equally unnecessary.
 *
 * Every field is a plain snapshot of state read *before* the return is performed; the policy is
 * pure and JVM-testable (no Android types).
 */
object HomeHangupNoopPolicy {

    data class State(
        val boardReady: Boolean = true,
        val finishing: Boolean = false,
        /** Home's own `homeResetPending` flag (a deferred resume reset is still owed). */
        val homeResetPending: Boolean = false,
        /** Legacy inline settings dialog that the reset dismisses directly. */
        val hiddenSettingsOpen: Boolean = false,
        /** The in-root space picker overlay. */
        val spacePickerOpen: Boolean = false,
        val drawerOpen: Boolean = false,
        /** Any dialog/modal currently registered with [GlobalHomeNavigator]. */
        val globalScreensOpen: Boolean = false,
        /** App-launch opening transition still in flight. */
        val motionOpening: Boolean = false,
        /** App-return motion still running (the reset must settle it). */
        val motionReturning: Boolean = false,
        val livePreviewActive: Boolean = false,
        val widgetFocusActive: Boolean = false,
        /** 0 = no `*` / `#` two-layer shortcut group active. */
        val twoLayerGroup: Int = 0,
        val editing: Boolean = false,
        val selectionState: Boolean = false,
        val keypadMoving: Boolean = false,
        val keypadResizing: Boolean = false,
        /** Any scroll away from the top/start origin (vertical, horizontal or 2D). */
        val scrolledDown: Boolean = false,
        /** True when both the fling scroller and the Hangup return-to-top glide are at rest. */
        val scrollIdle: Boolean = true,
        /**
         * Modals dismissed by the current [GlobalHomeNavigator.returnToHomeRoot] call. A
         * dismissed dialog may have left state to unwind, so the no-op branch is only taken
         * when the return did not have to close anything.
         */
        val dismissedByThisReturn: Int = 0
    ) {
        val isCleanRoot: Boolean
            get() = boardReady && !finishing && !homeResetPending && !hiddenSettingsOpen &&
                !spacePickerOpen && !drawerOpen && !globalScreensOpen && !motionOpening &&
                !motionReturning && !livePreviewActive && !widgetFocusActive &&
                twoLayerGroup == 0 && !editing && !selectionState && !keypadMoving &&
                !keypadResizing && !scrolledDown && scrollIdle && dismissedByThisReturn == 0
    }

    fun isCleanRoot(state: State): Boolean = state.isCleanRoot

    /** Same check after the in-root App Drawer was closed synchronously by this return. */
    fun isCleanRootAfterDrawerDismiss(state: State): Boolean =
        state.copy(drawerOpen = false).isCleanRoot
}
