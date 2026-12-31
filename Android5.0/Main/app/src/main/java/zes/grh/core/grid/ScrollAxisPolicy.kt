package zes.grh.core.grid

import android.content.SharedPreferences

/**
 * Pure policy for the two independent infinite-scroll axes ("无限向右"):
 *  - Home:   `桌面滚动方向` (default = infinite downward)
 *  - Drawer: `应用抽屉滚动方向` (default = infinite downward)
 *
 * The toggles are deliberately independent: switching one never changes the other, and
 * both default to the long-standing vertical behaviour (KYF42 zero regression). The
 * preference keys live here so Board, Desktop, the App Drawer, Settings and the backup
 * catalogue all reference one source of truth.
 */
object ScrollAxisPolicy {
    const val KEY_HOME_HORIZONTAL = "home.scrollHorizontal"
    const val KEY_DRAWER_HORIZONTAL = "drawer.scrollHorizontal"
    const val DEFAULT_HORIZONTAL = false

    enum class Axis { VERTICAL, HORIZONTAL }

    fun homeHorizontal(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_HOME_HORIZONTAL, DEFAULT_HORIZONTAL)

    fun drawerHorizontal(p: SharedPreferences): Boolean =
        p.getBoolean(KEY_DRAWER_HORIZONTAL, DEFAULT_HORIZONTAL)

    fun homeAxis(p: SharedPreferences): Axis = if (homeHorizontal(p)) Axis.HORIZONTAL else Axis.VERTICAL

    fun drawerAxis(p: SharedPreferences): Axis = if (drawerHorizontal(p)) Axis.HORIZONTAL else Axis.VERTICAL

    fun setHomeHorizontal(p: SharedPreferences, horizontal: Boolean): Boolean {
        p.edit().putBoolean(KEY_HOME_HORIZONTAL, horizontal).apply()
        return horizontal
    }

    fun setDrawerHorizontal(p: SharedPreferences, horizontal: Boolean): Boolean {
        p.edit().putBoolean(KEY_DRAWER_HORIZONTAL, horizontal).apply()
        return horizontal
    }

    fun toggleHomeHorizontal(p: SharedPreferences): Boolean = setHomeHorizontal(p, !homeHorizontal(p))

    fun toggleDrawerHorizontal(p: SharedPreferences): Boolean = setDrawerHorizontal(p, !drawerHorizontal(p))

    /** The home layout flows on the horizontal axis only when the toggle is on. */
    fun isHorizontal(layout: Layout): Boolean = layout.vertical && layout.horizontal

    /** Home/Drawer labels for the current direction; callers resolve the string resources. */
    fun directionIsRight(horizontal: Boolean): Boolean = horizontal

    /** Rows stay fixed when scrolling right; the same row count seeds both layout engines. */
    fun homeFixedRows(rows: Int): Int = rows.coerceIn(GarahoGrid.MIN_GRID, GarahoGrid.MAX_GRID)

    /**
     * Row count used by the horizontal App Drawer grid. The drawer's existing `drawerRows`
     * setting keeps its meaning (rows visible), so switching to horizontal only changes the
     * flow axis (columns grow to the right forever) and never the configured row count.
     */
    fun drawerFixedRows(rows: Int): Int = rows.coerceAtLeast(1)
}
