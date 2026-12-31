package zes.grh.core.systembars

/**
 * Pure decision for Home's top layout clearance (`board.statusBarTopInsetPx` / Drawer top
 * padding) across Android API tiers. Extracted from Home so the cold-start / hidden-bar
 * matrix is unit-testable on the JVM.
 *
 * The two states that must never be conflated:
 *  - **intentionally hidden / fullscreen bar** → top inset 0 (no phantom gap);
 *  - **visible bar whose first WindowInsets dispatch has not arrived yet** → fall back to the
 *    real `status_bar_height` dimen, not 0 (the grid must keep its clearance under the bar).
 *
 * API differences:
 *  - API 21–29 (`WindowInsetsCompat` derives status-bar visibility from the top inset): a zero
 *    top inset cannot distinguish "hidden" from "not delivered yet". Only an explicit hide
 *    request ([hideRequested]) yields 0 in that case; otherwise the dimen fallback is used.
 *    A non-zero measured top is always the real inset.
 *  - API 30+: `WindowInsets.isVisible(statusBars())` is authoritative, so a hidden bar is 0
 *    even with no hide preference, while a visible bar with a still-zero top falls back.
 *  - In every tier, a **measured visible** bar beats [hideRequested]: KYF31's ROM keeps the
 *    bar drawn even when the "hide status bar" preference is on, and the grid must still
 *    clear the real 54 px.
 */
object StatusBarLayoutInsetPolicy {

    /**
     * @param sdkInt `Build.VERSION.SDK_INT` (tier switch at 30)
     * @param insetsMeasured true once `getRootWindowInsets()` returns a non-null value
     * @param statusBarsVisible `WindowInsetsCompat.isVisible(Type.statusBars())`
     * @param measuredTopPx `getInsets(Type.statusBars()).top` (0 when unknown/hidden)
     * @param hideRequested the user's explicit "hide status bar" preference (`status`)
     * @param systemBarHeightPx real `status_bar_height` dimen (or last measured inset) fallback
     */
    fun resolve(
        sdkInt: Int,
        insetsMeasured: Boolean,
        statusBarsVisible: Boolean,
        measuredTopPx: Int,
        hideRequested: Boolean,
        systemBarHeightPx: Int
    ): Int {
        val fallback = if (systemBarHeightPx > 0) systemBarHeightPx else 0
        if (!insetsMeasured) {
            // Cold start: an explicit hide request is the only signal of intentional
            // fullscreen; a visible bar that simply has not reported its inset yet keeps the
            // real dimen fallback so content never slides under the bar.
            return if (hideRequested) 0 else fallback
        }
        if (sdkInt >= 30) {
            if (!statusBarsVisible) return 0
            return if (measuredTopPx > 0) measuredTopPx else fallback
        }
        // API < 30: a non-zero top is a real measured inset (the bar is drawn).
        if (measuredTopPx > 0) return measuredTopPx
        // Zero top is ambiguous on legacy insets ("hidden" vs "not delivered yet"): trust the
        // explicit hide request, otherwise keep the fallback.
        return if (hideRequested) 0 else fallback
    }
}
