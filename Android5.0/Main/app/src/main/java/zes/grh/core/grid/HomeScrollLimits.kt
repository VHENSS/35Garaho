package zes.grh.core.grid

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * Pure viewport + scroll-limit maths for the continuous Home grid flow (vertical and
 * horizontal). Kept free of Android types so the Bug 5 pixel budget is unit-testable.
 *
 * Why this exists
 * ---------------
 * [Layout.rows] / [Layout.cols] describe the configured grid extent (and the edit range).
 * They are NOT how many rows/columns fit on screen: in square flow (the default) cells
 * are sized from the screen width, so a 3x5 grid on a 480x854 device has 140px cells at
 * a 155px pitch and only four whole rows fit between the 54px status inset and the
 * bottom bar. D-pad look-ahead used `layout.rows` as the viewport row count, so
 * `maxTop = bottomRow - rows` collapsed to 0 for a full 3x5 grid and the board never
 * scrolled; a 3x5 default layout whose 3x2 clock makes it six rows tall scrolled
 * exactly one row and left the last row 56-70px clipped behind the bottom bar.
 *
 * [visibleRows] is the measured count of whole rows the viewport can actually show.
 * Passing it (instead of `layout.rows`) to [FocusNavigator.computeScrollRowFor] and
 * using it for `maxTop` makes D-pad / numeric focus scroll agree with the real pixel
 * viewport. The edge helpers size an optional extra margin so the focus frame (scale
 * up to 115%, stroke up to 8dp, shadow) plus breathing room never ends up under the
 * bottom bar or past the right screen edge.
 */
object HomeScrollLimits {
    /** Minimum breathing gap between the focus ring / lowest tile and the bottom bar. */
    const val BOTTOM_BREATHING_DP = 4f
    /** Minimum breathing gap between the focus ring / rightmost tile and the right edge. */
    const val RIGHT_BREATHING_DP = 4f

    /**
     * Whole rows the vertical flow viewport can show from its top edge, after the
     * bottom margin + bar inset. Capped by [Layout.rows] so a short 3x3 grid keeps its
     * 9-key numeric zone instead of being promoted to a 3x4 one.
     *
     * Geometry for 3x5 on KYF42 (480x854, 240dpi): startY=54, bottom=96+13.5=109.5,
     * gy=15, dy=155 → floor((854-54-109.5+15)/155) = 4.
     */
    fun visibleRows(geo: Geometry): Int {
        if (!geo.layout.vertical || geo.horizontal) return geo.layout.rows
        if (geo.dy <= 0f) return 1
        val usable = geo.height - geo.startY - geo.bottom + geo.gy
        val fit = floor(usable / geo.dy + 1e-4f).toInt()
        return fit.coerceIn(1, geo.layout.rows.coerceAtLeast(1))
    }

    /** Whole columns the horizontal flow viewport can show (mirror of [visibleRows]). */
    fun visibleCols(geo: Geometry): Int =
        if (geo.horizontal) geo.visibleCols.coerceAtLeast(1) else geo.layout.cols

    /** Largest top-row index whose row is fully visible when scrolled to it. */
    fun maxTopRow(geo: Geometry, visibleRows: Int = visibleRows(geo)): Int =
        max(0, geo.layout.bottomRow - visibleRows.coerceAtLeast(1))

    /** Largest left-column index whose column is fully visible when scrolled to it. */
    fun maxLeftColumn(geo: Geometry, visibleCols: Int = visibleCols(geo)): Int =
        max(0, geo.layout.end - visibleCols.coerceAtLeast(1))

    /** Tallest tile in the lowest occupied row (the tile the bottom focus ring belongs to). */
    fun bottomEdgeTileExtentPx(geo: Geometry): Float {
        val bottomRow = geo.layout.bottomRow
        if (bottomRow <= 0) return geo.uy
        return geo.layout.spans.filter { it.y + it.h == bottomRow }
            .maxOfOrNull { it.h * geo.dy - geo.gy } ?: geo.uy
    }

    /** Widest tile in the rightmost occupied column (horizontal flow's last focus ring). */
    fun rightEdgeTileExtentPx(geo: Geometry): Float {
        val end = geo.layout.end
        if (end <= 0) return geo.ux
        return geo.layout.spans.filter { it.x + it.w == end }
            .maxOfOrNull { it.w * geo.dx - geo.gx } ?: geo.ux
    }

    /**
     * How far the focus frame can extend outside the tile at rest. Mirrors
     * [FocusFrameRenderer.resolveStrokePx], its scale resolution and translucent shadow
     * stroke. The configured scale is only applied at rest for SLIGHT_SCALE /
     * ELEVATION_SHADOW styles, so [scalesAtRest] carries that distinction.
     */
    fun focusRingOutsetPx(
        tileExtentPx: Float,
        focusStrokeDp: Int,
        focusScalePercent: Int,
        focusShadow: Boolean,
        scalesAtRest: Boolean,
        density: Float
    ): Int {
        val stroke = max(1f, focusStrokeDp.coerceIn(1, 8) * density)
        val scaled = if (scalesAtRest) {
            tileExtentPx * ((focusScalePercent.coerceIn(100, 115) - 100) / 100f) * 0.5f
        } else 0f
        val shadow = if (focusShadow) stroke * 1.8f * 0.5f else 0f
        return ceil(max(scaled + stroke * 0.5f, shadow)).toInt().coerceAtLeast(0)
    }

    /**
     * Extra edge margin (px) needed so `ringOutsetPx + breathing` fits inside the edge.
     * Returns 0 when the configured margin already provides that clearance, so default
     * layouts keep byte-identical geometry.
     */
    fun edgeClearanceExtraPx(
        existingEdgePx: Float,
        ringOutsetPx: Int,
        breathingDp: Float,
        density: Float
    ): Int {
        val required = ringOutsetPx + breathingDp * density
        return ceil(max(0f, required - existingEdgePx.coerceAtLeast(0f))).toInt()
    }

    /**
     * Extra bottom margin (px) to add before the final geometry so the lowest tile's
     * focus ring + breathing room clears the bottom bar even when the user's
     * marginBottom is 0 or the focus ring is at its largest (115% scale, 8dp stroke).
     * Returns 0 for the default config, keeping existing geometry byte-identical.
     */
    fun bottomScrollExtraPx(
        geo: Geometry,
        barInsetPx: Int,
        focusStrokeDp: Int,
        focusScalePercent: Int,
        focusShadow: Boolean,
        focusStyle: FocusVisualStyle,
        density: Float
    ): Int {
        if (!geo.layout.vertical) return 0
        val scalesAtRest = focusStyle == FocusVisualStyle.SLIGHT_SCALE ||
            focusStyle == FocusVisualStyle.ELEVATION_SHADOW
        val ring = focusRingOutsetPx(
            bottomEdgeTileExtentPx(geo), focusStrokeDp, focusScalePercent,
            focusShadow, scalesAtRest, density
        )
        val marginBottomPx = (geo.bottom - barInsetPx).coerceAtLeast(0f)
        return edgeClearanceExtraPx(marginBottomPx, ring, BOTTOM_BREATHING_DP, density)
    }

    /** Extra right margin (px) for the horizontal flow's rightmost-column focus ring. */
    fun rightScrollExtraPx(
        geo: Geometry,
        focusStrokeDp: Int,
        focusScalePercent: Int,
        focusShadow: Boolean,
        focusStyle: FocusVisualStyle,
        density: Float
    ): Int {
        if (!geo.horizontal) return 0
        val scalesAtRest = focusStyle == FocusVisualStyle.SLIGHT_SCALE ||
            focusStyle == FocusVisualStyle.ELEVATION_SHADOW
        val ring = focusRingOutsetPx(
            rightEdgeTileExtentPx(geo), focusStrokeDp, focusScalePercent,
            focusShadow, scalesAtRest, density
        )
        return edgeClearanceExtraPx(geo.right, ring, RIGHT_BREATHING_DP, density)
    }

    /**
     * Bottom bar inset that should actually be subtracted from the Board's own height.
     *
     * The coordinator reserves `extraBottomInsetPx` for the bottom bar. On most devices the
     * Board draws all the way to the DecorView bottom, so the reserved pixels are needed —
     * but an API22 device where `fitsSystemWindows` already trims the content window above
     * the system navigation bar (KYF31: DecorView 854, Board 758, OEM nav bar at 758..854)
     * receives the same 96px system-nav value from the coordinator. Subtracting it again
     * would shrink the usable grid by 96px and leave the last row floating above the bar.
     *
     * The reservation is treated as an already-excluded system nav bar only when:
     *  - it is positive and exactly equals the framework `navigation_bar_height` dimen,
     *  - the Board's on-screen bottom stops short of the window/DecorView bottom,
     *  - no app-drawn SoftkeyBarView is visible in the Board's own parent (APP_CUSTOM).
     * Everything else (F-03L / KYF42 854-high Board, APP_CUSTOM's own bar) keeps the value.
     */
    fun effectiveBottomBarInsetPx(
        requestedInsetPx: Int,
        systemNavHeightPx: Int,
        boardBottomOnScreenPx: Int,
        windowHeightPx: Int,
        appDrawnBarVisible: Boolean
    ): Int {
        if (requestedInsetPx <= 0) return 0
        if (appDrawnBarVisible) return requestedInsetPx
        val isSystemNavReservation = systemNavHeightPx > 0 && requestedInsetPx == systemNavHeightPx
        val contentAlreadyEndsAboveBar =
            boardBottomOnScreenPx > 0 && windowHeightPx > 0 && boardBottomOnScreenPx < windowHeightPx
        return if (isSystemNavReservation && contentAlreadyEndsAboveBar) 0 else requestedInsetPx
    }

    /**
     * Final viewport bottom limit with the baked-in clearance (same formula as
     * [Geometry.verticalLimit]; exposed here so tests can assert the pixel budget
     * without an Android View). [geo.bottom] must already include any extra clearance.
     */
    fun verticalScrollLimit(geo: Geometry, extraRows: Int = 0): Int {
        val totalRows = max(geo.layout.rows, geo.layout.bottomRow + extraRows)
        return max(0, ceil(geo.startY + totalRows * geo.dy - geo.gy + geo.bottom - geo.height).toInt())
    }

    /** Mirror of [verticalScrollLimit] for the horizontal flow. */
    fun horizontalScrollLimit(geo: Geometry, extraCols: Int = 0): Int {
        val totalCols = max(geo.layout.cols, geo.layout.end + extraCols)
        return max(0, ceil(geo.startX + totalCols * geo.dx - geo.gx + geo.right - geo.width).toInt())
    }
}
