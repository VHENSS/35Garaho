package zes.grh.core.theme

/**
 * Pure layout policy for the App Drawer's top/bottom inset reservation.
 *
 * On Android 5.1 (KYF31) the Drawer is laid out inside the app's content window which ends
 * above the OEM navigation bar (0..758 of an 854px display).  The OEM softkey bar therefore
 * does not overlap the Drawer and reserving the 96px nav inset as Drawer paddingBottom creates
 * a dead 96px band below the last row in BOTH Grid and List modes. On F-03L/KYF42 the Drawer
 * spans the full window (0..854) and DOES need that 96px bottom reservation.  Decide from the
 * real laid-out geometry, not from the API level or the nav-bar-height constant alone.
 */
object DrawerInsetPolicy {
    const val GRID = "grid"
    const val LIST = "list"

    /**
     * @param drawerBottomPx bottom edge of the Drawer view in window/screen coordinates.
     * @param decorBottomPx bottom edge of the DecorView (full window height).
     * @param oemNativeActive true when the OEM system/navigation softkey bar owns the bottom area.
     * @param systemNavBarHeightPx measured nav-bar inset height (e.g. 96px @1.5x).
     * @return bottom padding px for the Drawer; zero when the Drawer's own laid-out bounds already
     *         stop above the OEM nav bar (KYF31 content window), or when an app-drawn softkey bar
     *         is a child that reserves its own height.
     */
    fun bottomPaddingPx(
        drawerBottomPx: Int,
        decorBottomPx: Int,
        oemNativeActive: Boolean,
        systemNavBarHeightPx: Int
    ): Int {
        if (!oemNativeActive) return 0
        if (drawerBottomPx <= 0 || decorBottomPx <= 0) return 0
        // If the drawer reaches the physical bottom, the OEM bar overlays it -> reserve inset.
        // If it already ends above the bar (content window height), reserving again is a double count.
        return if (drawerBottomPx >= decorBottomPx) systemNavBarHeightPx.coerceAtLeast(0) else 0
    }

    /** Top padding is always the measured status-bar inset (visible bar); independent of grid/list. */
    fun topPaddingPx(statusBarInsetPx: Int): Int = statusBarInsetPx.coerceAtLeast(0)

    /** Same policy for both Grid and List modes (the defect was identical in both). */
    fun bottomPaddingForMode(mode: String, drawerBottomPx: Int, decorBottomPx: Int,
                             oemNativeActive: Boolean, systemNavBarHeightPx: Int): Int =
        bottomPaddingPx(drawerBottomPx, decorBottomPx, oemNativeActive, systemNavBarHeightPx)
}
