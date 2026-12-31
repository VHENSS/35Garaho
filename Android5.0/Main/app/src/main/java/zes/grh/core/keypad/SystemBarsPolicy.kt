package zes.grh.core.keypad

/**
 * Pure Top-Status-Bar / Bottom-Nav-Bar visibility policy shared by tests and window chrome.
 *
 * Root-cause fix for the reported "can't find status-bar toggle":
 *  - the legacy preference `status` exists and its default is false (status bar VISIBLE),
 *    but the only toggle lived in the legacy SettingsPanel and was absent from the new
 *    12-key Garaho Settings. It is now exposed in `3 桌面布局` as an explicit independent
 *    "Hide top system status bar" row (default OFF).
 *  - APP_CUSTOM bottom-nav hiding must never imply hiding the top status bar. Hiding
 *    the OEM navigation bar sets only navigation-bar flags; fullscreen/status-hide flags
 *    are added exclusively when `hideStatusBar` is true.
 */
internal object SystemBarsPolicy {
    const val ENGINE_APP_CUSTOM = 0
    const val ENGINE_OEM_NATIVE = 1

    data class Plan(
        val hideStatus: Boolean,
        val hideNav: Boolean,
        /** Legacy (`< API 30`) hide flags. */
        val legacyFullscreen: Boolean,
        val legacyLayoutFullscreen: Boolean,
        val legacyHideNavigation: Boolean,
        val legacyLayoutHideNavigation: Boolean,
        val legacyImmersiveSticky: Boolean,
        /** Modern WindowInsetsController hide calls. */
        val hideStatusBars: Boolean,
        val hideNavigationBars: Boolean
    )

    fun dialogPlan(
        engineId: Int,
        autoHideSystemNavInCustom: Boolean,
        hideStatusBar: Boolean
    ): Plan {
        val appCustom = engineId == ENGINE_APP_CUSTOM
        val hideNav = appCustom && autoHideSystemNavInCustom
        val hideStatus = hideStatusBar
        return Plan(
            hideStatus = hideStatus,
            hideNav = hideNav,
            legacyFullscreen = hideStatus,
            // Both layout flags apply only to their own bar. In particular, hiding the
            // bottom nav bar never makes the top status bar layout/hide as fullscreen.
            legacyLayoutFullscreen = hideStatus,
            legacyHideNavigation = hideNav,
            legacyLayoutHideNavigation = hideNav,
            legacyImmersiveSticky = hideStatus || hideNav,
            hideStatusBars = hideStatus,
            hideNavigationBars = hideNav
        )
    }

    /** Home-window policy: `status` = hide top bar; `nav`/autoHide = hide bottom system nav. */
    fun homePlan(
        hideStatusBar: Boolean,
        hideNavBar: Boolean,
        oemNative: Boolean
    ): Plan {
        val hideStatus = hideStatusBar
        val hideNav = !oemNative && hideNavBar
        return Plan(
            hideStatus = hideStatus,
            hideNav = hideNav,
            legacyFullscreen = hideStatus,
            legacyLayoutFullscreen = hideStatus,
            legacyHideNavigation = hideNav,
            legacyLayoutHideNavigation = hideNav,
            legacyImmersiveSticky = hideStatus || hideNav,
            hideStatusBars = hideStatus,
            hideNavigationBars = hideNav
        )
    }
}
