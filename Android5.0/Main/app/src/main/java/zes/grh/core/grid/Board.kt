package zes.grh.core.grid

import android.graphics.*
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.os.SystemClock
import android.provider.Settings
import android.view.*
import android.view.animation.Interpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.OverScroller
import androidx.core.graphics.ColorUtils
import zes.grh.core.anim.MotionSpec
import zes.grh.core.Localization
import zes.grh.core.anim.Fx
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.theme.FontManager
import zes.grh.ui.launcher.Home
import kotlin.math.*

class Board(private val home:Home): View(home) {
    private val model=home.model
    private val density=resources.displayMetrics.density
    private val scroller=OverScroller(context)
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val rect=RectF()
    private val ghost=RectF()
    private val guide=Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawn=ArrayList<Cell>()
    private val target=RectF()
    private class Cell(val span:Span, val bounds:RectF)
    private var g:Geometry?=null
    private val viewport=BoardViewport()
    private val offset get()=viewport.x
    private val offsetY get()=viewport.y
    private var origin=0L
    private var originY=0L
    private var scrollX0=0L
    private var scrollY0=0L
    private var returning=false
    private var returnToTopAnimator: ValueAnimator? = null
    private var returnToTopCancelled: Boolean = false
    private val linearInterpolator = LinearInterpolator()
    private var candidateX=0
    private var candidateY=0
    private var candidateValid=false
    private var homeSaved=false
    private var candidateCol=Int.MIN_VALUE
    private var candidateRow=Int.MIN_VALUE
    var choosingHome=false
        set(value) {
            if(field==value) return
            field=value
            finishEdit()
            cancelGesture()
            clearPress()
            clearBounce()
            if(value) {
                homeSaved=false
                scroller.forceFinished(true)
            } else if(!homeSaved && spacePaged) {
                snap(0f)
            }
            invalidate()
        }
    private var downX=0f; private var downY=0f
    private var px=0f; private var py=0f
    private var selection:String?=null
    private var resizing=false
    private var entered=false
    private var choice=0
    private val resizeRect=RectF()
    private val returningRect=RectF()
    private val handle=RectF()
    private val border=Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth=density*2;style=Paint.Style.STROKE }
    private val legend=Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize=14*density;textAlign=Paint.Align.CENTER;textLocale=Localization.textLocale(home) }
    private var allowed=emptyList<Pair<Int,Int>>()
    private var sizeText=""
    private var moved=false
    private var pressValue=0f
    private var pressId:String?=null
    private var pressAnimator:ValueAnimator?=null
    private var pressTarget=0f
    // --- add / remove / resize tile motion ---------------------------------------------
    private class TileFx(val kind:Int, val start:Long, val from:RectF?=null, val onDone:(() -> Unit)?=null):Runnable {
        override fun run() { onDone?.invoke() }
    }
    private val tileFx=HashMap<String,TileFx>()
    private val fxEase=DecelerateInterpolator(1.6f)
    private fun fxDuration()=260L

    // --- 35Garaho keypad focus, gliding highlighter, numeric badges & fast move/resize (zero alloc in onDraw) ---
    val focusNavigator = FocusNavigator()
    var layerConfig = FocusAndLayerConfig(home.p)
    var extraBottomInsetPx: Int = 0
    /** [extraBottomInsetPx] after removing a system nav bar that is already outside this view. */
    private var effectiveBottomInsetPx: Int = 0
    var statusBarTopInsetPx: Int = 0
    var zoneColOffset: Int = 0
    var zoneRowOffset: Int = 0

    // Fast keypad move & resize state
    var keypadMoveId: String? = null
        private set
    private var keypadMoveCol: Int = 0
    private var keypadMoveRow: Int = 0
    private var keypadMoveOrigCol: Int = 0
    private var keypadMoveOrigRow: Int = 0
    private var keypadMoveConflict: Boolean = false
    private var moveBackupJson: String? = null

    var keypadResizeId: String? = null
        private set
    private var keypadResizeOrigW: Int = 1
    private var keypadResizeOrigH: Int = 1
    private var keypadResizeW: Int = 1
    private var keypadResizeH: Int = 1

    val isKeypadMoving: Boolean get() = keypadMoveId != null
    val isKeypadResizing: Boolean get() = keypadResizeId != null
    val isSelectionState: Boolean get() = focusNavigator.target != FocusTarget.None
    val isStatusBarFocused: Boolean get() = focusNavigator.target == FocusTarget.StatusBar
    val focusedTileId: String? get() = (focusNavigator.target as? FocusTarget.TileFocus)?.tileId

    // Gliding focus overlay interpolation state (pre-allocated)
    private val focusStartRect = RectF()
    private val focusEndRect = RectF()
    private val focusCurrentRect = RectF()
    private val tmpCellRect = RectF()
    private val statusRect = RectF()
    private var focusAnimStartMs: Long = 0L
    private var focusAnimActive: Boolean = false
    private var focusAlpha: Float = 1f
    private var focusScale: Float = 1f
    private val focusGlideEase = DecelerateInterpolator(1.8f)
    private val focusSpringEase = OvershootInterpolator(1.1f)

    // Pre-allocated paints for focus layer, numeric badges, helper grid & focus info reveal
    private val focusFrameRenderer = FocusFrameRenderer()
    private val focusFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val focusStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val focusOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density * 0.9f)
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textLocale = Localization.textLocale(home) }
    private val gridGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, density) }
    private val revealBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val revealTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textLocale = Localization.textLocale(home) }

    fun reloadGarahoConfig() {
        layerConfig = FocusAndLayerConfig(home.p)
        focusNavigator.wrapRowEdges = layerConfig.wrapRowEdges
        invalidate()
        home.syncDrawerFocusAndTheme()
    }

    fun currentTopRow(): Int {
        val geo = g ?: return 0
        if (geo.horizontal) return 0
        if (geo.dy <= 0f) return 0
        // First row that is FULLY on screen. Rounding down/nearest treated a row that is
        // mostly hidden above the viewport as visible, which let D-pad focus stay clipped.
        return ceil(offsetY.toDouble() / geo.dy).toInt().coerceAtLeast(0)
    }

    /** Leftmost visible column of the horizontal flow (0 for the ordinary vertical layout). */
    fun currentLeftColumn(): Int {
        val geo = g ?: return 0
        if (!geo.horizontal || geo.dx <= 0f) return 0
        return ceil(offset.toDouble() / geo.dx).toInt().coerceAtLeast(0)
    }

    private fun systemNavBarHeightPx(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    /** True when an app-drawn SoftkeyBarView is a visible sibling of the Board (APP_CUSTOM). */
    private fun hasAppDrawnSoftkeyBar(): Boolean {
        val p = parent as? ViewGroup ?: return false
        for (i in 0 until p.childCount) {
            val c = p.getChildAt(i)
            if (c is zes.grh.core.keypad.SoftkeyBarView && c.visibility == View.VISIBLE && c.height > 0) return true
        }
        return false
    }

    /** Bottom bar inset that really overlaps this Board (no double count when the window excludes it). */
    private fun resolveBottomInsetPx(): Int {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        return HomeScrollLimits.effectiveBottomBarInsetPx(
            requestedInsetPx = extraBottomInsetPx,
            systemNavHeightPx = systemNavBarHeightPx(),
            boardBottomOnScreenPx = loc[1] + height,
            windowHeightPx = rootView.height,
            appDrawnBarVisible = hasAppDrawnSoftkeyBar()
        )
    }

    fun isScrolledDown(): Boolean = offsetY > HomeScrollToTopPolicy.SETTLED_EPSILON_PX || offset > HomeScrollToTopPolicy.SETTLED_EPSILON_PX

    /** True while the Hangup smooth return-to-top glide animator is actively running. */
    val isReturnToTopAnimating: Boolean
        get() = returnToTopAnimator?.isRunning == true

    /** True when all board scroll drivers (fling scroller + smooth return-to-top) are at rest. */
    fun isScrollIdle(): Boolean = scroller.isFinished && !isReturnToTopAnimating

    /**
     * Immediately cancels an in-flight smooth return-to-top glide in place (leaving the board
     * at its exact current offset with zero snap-back so user input takes over seamlessly).
     */
    fun cancelReturnToTopAnimation() {
        val anim = returnToTopAnimator ?: return
        returnToTopCancelled = true
        returnToTopAnimator = null
        anim.cancel()
    }

    /**
     * Immediately settles the board at the start/top origin (`0`, or `homeX/homeY` in 2D space),
     * cancelling any in-flight glide or fling without triggering screen-off/lock.
     */
    fun finishReturnToTopImmediately(onSettled: (() -> Unit)? = null) {
        val geo = g
        cancelReturnToTopAnimation()
        returning = false
        clearBounce()
        scroller.forceFinished(true)
        if (geo != null) {
            val (tx, ty) = returnTopTarget(geo)
            moveTo(tx, ty)
        } else {
            moveTo(0L, 0L)
        }
        invalidate()
        onSettled?.invoke()
    }

    private fun returnTopTarget(geo: Geometry): Pair<Long, Long> = when {
        geo.layout.infinite -> viewport.homeX to viewport.homeY
        else -> 0L to 0L
    }

    private fun systemAnimatorDurationScale(): Float = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)

    /**
     * Smoothly glides the Home board from its current vertical (`offsetY`) or horizontal (`offset`)
     * position back to `0` using Cubic Ease-Out (`180ms..340ms` gently scaled by distance).
     *
     * Falls back immediately to `0` when distance is `0`, `allOff()` is active, or system
     * `ANIMATOR_DURATION_SCALE <= 0f`. Acts as the sole scroll driver until settled or interrupted.
     */
    fun smoothScrollToTopForHangup(onSettled: (() -> Unit)? = null) {
        val geo = g ?: run {
            onSettled?.invoke()
            return
        }
        cancelReturnToTopAnimation()
        returning = false
        clearBounce()
        scroller.forceFinished(true)

        val (targetX, targetY) = returnTopTarget(geo)
        val startX = if (geo.horizontal || geo.layout.infinite) offset else 0L
        val startY = if (!geo.horizontal || geo.layout.infinite) offsetY else 0L
        val distance = when {
            geo.layout.infinite -> max(abs(startX - targetX), abs(startY - targetY))
            geo.horizontal -> abs(startX - targetX)
            else -> abs(startY - targetY)
        }
        val viewportExtent = when {
            geo.layout.infinite -> max(width, height).coerceAtLeast(1)
            geo.horizontal -> width.coerceAtLeast(1)
            else -> height.coerceAtLeast(1)
        }
        val durationMs = HomeScrollToTopPolicy.computeDurationMs(
            distancePx = distance,
            viewportExtentPx = viewportExtent,
            animatorDurationScale = systemAnimatorDurationScale(),
            animationsDisabled = allOff()
        )
        if (durationMs <= 0L) {
            moveTo(targetX, targetY)
            invalidate()
            onSettled?.invoke()
            return
        }

        returnToTopCancelled = false
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = linearInterpolator
            addUpdateListener { va ->
                if (returnToTopCancelled || returnToTopAnimator !== va) return@addUpdateListener
                val raw = va.animatedValue as Float
                val nx = if (startX != targetX) HomeScrollToTopPolicy.interpolateBetween(startX, targetX, raw) else targetX
                val ny = if (startY != targetY) HomeScrollToTopPolicy.interpolateBetween(startY, targetY, raw) else targetY
                moveTo(nx, ny)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    returnToTopCancelled = true
                    if (returnToTopAnimator === animation) returnToTopAnimator = null
                }

                override fun onAnimationEnd(animation: Animator) {
                    val cancelled = returnToTopCancelled
                    if (returnToTopAnimator === animation) returnToTopAnimator = null
                    if (!cancelled) {
                        moveTo(targetX, targetY)
                        invalidate()
                        onSettled?.invoke()
                    }
                }
            })
        }
        returnToTopAnimator = anim
        anim.start()
    }

    fun scrollToTop(animated: Boolean = true) {
        if (animated) {
            smoothScrollToTopForHangup()
        } else {
            finishReturnToTopImmediately()
        }
    }

    /** Horizontal look-ahead scroll: snap the given column to the viewport's left edge. */
    fun scrollToColumn(column: Int, animated: Boolean = true) {
        cancelReturnToTopAnimation()
        val geo = g ?: return
        if (!geo.horizontal) { if (column == 0) scrollToRow(0, animated); return }
        val maxCols = if (isKeypadMoving) geo.layout.cols else 0
        val maxX = geo.horizontalLimit(maxCols).toLong()
        // Floor (not round) the row/column top: currentTopRow()/currentLeftColumn() use ceil
        // to mean "first fully visible row/column", so an offset rounded UP past k*pitch
        // would otherwise be misread as row/column k+1 and skip a look-ahead step.
        val targetX = (column.coerceAtLeast(0) * geo.dx.toDouble()).toLong().coerceIn(0L, maxX)
        if (!animated || !layerConfig.animVerticalScroll || allOff() || layerConfig.lowPerfMode || targetX == offset) {
            scroller.forceFinished(true)
            moveTo(targetX, 0L)
            invalidate()
            return
        }
        returning = false
        scroller.forceFinished(true)
        scrollX0 = offset
        scrollY0 = 0L
        scroller.startScroll(0, 0, scrollDelta(targetX - offset), 0, 180)
        postInvalidateOnAnimation()
    }

    fun scrollToRow(row: Int, animated: Boolean = true) {
        cancelReturnToTopAnimation()
        val geo = g ?: return
        val maxRows = if (isKeypadMoving) geo.layout.rows else 0
        val maxY = geo.verticalLimit(maxRows).toLong()
        val targetY = (row.coerceAtLeast(0) * geo.dy.toDouble()).toLong().coerceIn(0L, maxY)
        if (!animated || !layerConfig.animVerticalScroll || allOff() || layerConfig.lowPerfMode || targetY == offsetY) {
            scroller.forceFinished(true)
            moveTo(0L, targetY)
            invalidate()
            return
        }
        returning = false
        scroller.forceFinished(true)
        scrollX0 = 0L
        scrollY0 = offsetY
        scroller.startScroll(0, 0, 0, scrollDelta(targetY - offsetY), 180)
        postInvalidateOnAnimation()
    }

    /** Enter Selection State or step D-pad focus across whole tiles with axis memory & gliding highlight. */
    fun handleDpadFocus(direction: GarahoKey): FocusTarget {
        cancelReturnToTopAnimation()
        val geo = g ?: return focusNavigator.target
        val horizontal = geo.horizontal
        val visibleRows = HomeScrollLimits.visibleRows(geo)
        val visibleCols = HomeScrollLimits.visibleCols(geo)
        val prev = focusNavigator.target
        val wasVisible = prev is FocusTarget.TileFocus
        if (wasVisible) {
            // Capture current interpolated rect so rapid presses interrupt smoothly from mid-flight.
            sampleFocusRect(SystemClock.uptimeMillis(), focusStartRect)
        }
        val next = focusNavigator.move(
            direction = direction,
            spans = geo.layout.spans,
            viewportTopRow = currentTopRow(),
            viewportRows = visibleRows,
            allowStatusBar = true,
            horizontal = horizontal,
            viewportLeftColumn = currentLeftColumn(),
            viewportCols = visibleCols
        )
        if (next is FocusTarget.TileFocus) {
            val sp = geo.layout.spans.firstOrNull { it.tile.id == next.tileId }
            if (sp != null) {
                if (horizontal) {
                    val maxLeft = HomeScrollLimits.maxLeftColumn(geo, visibleCols)
                    val nextCol = focusNavigator.computeScrollColumnFor(sp, currentLeftColumn(), visibleCols, maxLeft)
                    if (nextCol != currentLeftColumn()) scrollToColumn(nextCol, animated = true)
                } else {
                    val maxTop = HomeScrollLimits.maxTopRow(geo, visibleRows)
                    val nextRow = focusNavigator.computeScrollRowFor(sp, currentTopRow(), visibleRows, maxTop)
                    if (nextRow != currentTopRow()) scrollToRow(nextRow, animated = true)
                }
                startFocusAnimation(sp, wasVisible)
            }
        } else {
            focusAnimActive = false
        }
        invalidate()
        return next
    }

    fun focusTileById(tileId: String, animate: Boolean = true) {
        cancelReturnToTopAnimation()
        val geo = g ?: return
        val horizontal = geo.horizontal
        val visibleRows = HomeScrollLimits.visibleRows(geo)
        val visibleCols = HomeScrollLimits.visibleCols(geo)
        val sp = geo.layout.spans.firstOrNull { it.tile.id == tileId } ?: return
        val hadFocus = focusNavigator.target is FocusTarget.TileFocus
        if (hadFocus && animate) sampleFocusRect(SystemClock.uptimeMillis(), focusStartRect)
        focusNavigator.focusTile(sp, resetAnchors = true)
        if (horizontal) {
            val maxLeft = HomeScrollLimits.maxLeftColumn(geo, visibleCols)
            val nextCol = focusNavigator.computeScrollColumnFor(sp, currentLeftColumn(), visibleCols, maxLeft)
            if (nextCol != currentLeftColumn()) scrollToColumn(nextCol, animated = animate)
        } else {
            val maxTop = HomeScrollLimits.maxTopRow(geo, visibleRows)
            val nextRow = focusNavigator.computeScrollRowFor(sp, currentTopRow(), visibleRows, maxTop)
            if (nextRow != currentTopRow()) scrollToRow(nextRow, animated = animate)
        }
        startFocusAnimation(sp, hadFocus && animate)
        invalidate()
    }

    fun exitSelectionState() {
        focusNavigator.clear()
        focusAnimActive = false
        invalidate()
    }

    fun cycleLargeGridZone() {
        val geo = g ?: return
        val c = geo.layout.cols
        val r = geo.layout.rows
        if (c * r <= 12) return
        if (zoneColOffset + 3 < c) {
            zoneColOffset += 3
        } else {
            zoneColOffset = 0
            zoneRowOffset = if (zoneRowOffset + 4 < r) zoneRowOffset + 4 else 0
        }
        invalidate()
    }

    // Resolve the tile targeted by a positional numeric key (1-9, *, 0, #) in Selection State.
    fun resolveNumericTile(key: GarahoKey): Span? {
        val geo = g ?: return null
        val visibleRows = HomeScrollLimits.visibleRows(geo)
        return FocusNavigator.resolveNumericTile(
            key = key,
            spans = geo.layout.spans,
            cols = geo.layout.cols,
            viewportRows = visibleRows,
            viewportTopRow = currentTopRow(),
            multiCellAnyKey = layerConfig.numericMultiCellAny,
            largeMode = layerConfig.largeGridNumericMode,
            zoneColOffset = zoneColOffset,
            zoneRowOffset = zoneRowOffset,
            horizontal = geo.horizontal,
            viewportLeftColumn = currentLeftColumn()
        )
    }

    private fun startFocusAnimation(span: Span, hasFrom: Boolean) {
        val cell = drawn.firstOrNull { it.span.tile.id == span.tile.id } ?: return
        focusEndRect.set(cell.bounds)
        val anim = layerConfig.focusMoveAnim
        val enabled = !allOff() && !layerConfig.lowPerfMode && layerConfig.animFocusMove && anim != FocusMoveAnim.NONE
        if (!enabled || !hasFrom || focusStartRect.isEmpty) {
            focusCurrentRect.set(focusEndRect)
            focusAnimActive = false
            focusAlpha = 1f
            focusScale = 1f
            return
        }
        focusAnimStartMs = SystemClock.uptimeMillis()
        focusAnimActive = true
        postInvalidateOnAnimation()
    }

    private fun sampleFocusRect(now: Long, out: RectF) {
        val id = focusedTileId
        val cell = if (id != null) drawn.firstOrNull { it.span.tile.id == id } else null
        if (cell != null) focusEndRect.set(cell.bounds)
        if (!focusAnimActive) {
            out.set(focusEndRect)
            focusAlpha = 1f
            focusScale = 1f
            return
        }
        val dur = layerConfig.focusAnimDurationMs.coerceIn(50, 500).toFloat()
        val p = ((now - focusAnimStartMs).toFloat() / dur).coerceIn(0f, 1f)
        if (p >= 1f) {
            focusAnimActive = false
            out.set(focusEndRect)
            focusAlpha = 1f
            focusScale = 1f
            return
        }
        when (layerConfig.focusMoveAnim) {
            FocusMoveAnim.FADE -> {
                out.set(focusEndRect)
                focusAlpha = p
                focusScale = 1f
            }
            FocusMoveAnim.SCALE_SWITCH -> {
                out.set(focusEndRect)
                focusAlpha = p
                focusScale = 0.90f + 0.10f * focusGlideEase.getInterpolation(p)
            }
            FocusMoveAnim.SPRING_GLIDE -> {
                val t = focusSpringEase.getInterpolation(p)
                out.set(
                    focusStartRect.left + (focusEndRect.left - focusStartRect.left) * t,
                    focusStartRect.top + (focusEndRect.top - focusStartRect.top) * t,
                    focusStartRect.right + (focusEndRect.right - focusStartRect.right) * t,
                    focusStartRect.bottom + (focusEndRect.bottom - focusStartRect.bottom) * t
                )
                focusAlpha = 1f
                focusScale = 1f
            }
            FocusMoveAnim.GLIDE_AND_SCALE -> {
                val t = focusGlideEase.getInterpolation(p)
                out.set(
                    focusStartRect.left + (focusEndRect.left - focusStartRect.left) * t,
                    focusStartRect.top + (focusEndRect.top - focusStartRect.top) * t,
                    focusStartRect.right + (focusEndRect.right - focusStartRect.right) * t,
                    focusStartRect.bottom + (focusEndRect.bottom - focusStartRect.bottom) * t
                )
                focusAlpha = 1f
                focusScale = 1f + 0.04f * sin(p * PI.toFloat())
            }
            else -> {
                val t = focusGlideEase.getInterpolation(p)
                out.set(
                    focusStartRect.left + (focusEndRect.left - focusStartRect.left) * t,
                    focusStartRect.top + (focusEndRect.top - focusStartRect.top) * t,
                    focusStartRect.right + (focusEndRect.right - focusStartRect.right) * t,
                    focusStartRect.bottom + (focusEndRect.bottom - focusStartRect.bottom) * t
                )
                focusAlpha = 1f
                focusScale = 1f
            }
        }
    }

    // --- Fast Keypad Tile Move ---
    fun beginKeypadMove(tileId: String): Boolean {
        if (home.locked) return false
        val sp = model.layout.spans.firstOrNull { it.tile.id == tileId } ?: return false
        finishEdit()
        cancelKeypadResize()
        val snapArr = org.json.JSONArray()
        model.tiles.forEach { snapArr.put(it.json()) }
        moveBackupJson = snapArr.toString()
        keypadMoveId = tileId
        keypadMoveCol = sp.x
        keypadMoveRow = sp.y
        keypadMoveOrigCol = sp.x
        keypadMoveOrigRow = sp.y
        keypadMoveConflict = false
        focusTileById(tileId, animate = false)
        rebuild()
        return true
    }

    fun stepKeypadMove(dx: Int, dy: Int): Boolean {
        val id = keypadMoveId ?: return false
        val geo = g ?: return false
        val tile = model.tiles.firstOrNull { it.id == id } ?: return false
        val tw = tile.w.coerceIn(1, geo.layout.cols)
        val th = tile.h.coerceIn(1, geo.layout.rows)
        val nextCol = if (geo.horizontal) (keypadMoveCol + dx).coerceAtLeast(0)
            else (keypadMoveCol + dx).coerceIn(0, (geo.layout.cols - tw).coerceAtLeast(0))
        val nextRow = if (geo.horizontal) (keypadMoveRow + dy).coerceIn(0, (geo.layout.rows - th).coerceAtLeast(0))
            else (keypadMoveRow + dy).coerceAtLeast(0)
        return jumpKeypadMove(nextCol, nextRow)
    }

    fun jumpKeypadMove(col: Int, row: Int): Boolean {
        val id = keypadMoveId ?: return false
        val geo = g ?: return false
        val tile = model.tiles.firstOrNull { it.id == id } ?: return false
        val tw = tile.w.coerceIn(1, geo.layout.cols)
        val th = tile.h.coerceIn(1, geo.layout.rows)
        val clampedCol = if (geo.horizontal) col.coerceAtLeast(0)
            else col.coerceIn(0, (geo.layout.cols - tw).coerceAtLeast(0))
        val clampedRow = if (geo.horizontal) row.coerceIn(0, (geo.layout.rows - th).coerceAtLeast(0))
            else row.coerceAtLeast(0)
        // Restore baseline before previewing placement so displaced neighbors slide back when moving past them.
        moveBackupJson?.let { raw ->
            runCatching { Tile.parse(org.json.JSONArray(raw)) }.getOrNull()?.let { restored ->
                model.tiles = restored
            }
        }
        val activeTile = model.tiles.firstOrNull { it.id == id } ?: return false
        val mode = layerConfig.movePlacementMode
        model.layout.arrange(model.visible(), activeTile, clampedCol, clampedRow, placementMode = mode)
        keypadMoveConflict = !model.layout.lastPlacementSucceeded
        if (!keypadMoveConflict) {
            keypadMoveCol = clampedCol
            keypadMoveRow = clampedRow
        }
        rebuild()
        val sp = model.layout.spans.firstOrNull { it.tile.id == id }
        if (sp != null) {
            val vg = g ?: geo
            val visibleRows = HomeScrollLimits.visibleRows(vg)
            val visibleCols = HomeScrollLimits.visibleCols(vg)
            if (geo.horizontal) {
                val maxLeft = HomeScrollLimits.maxLeftColumn(vg, visibleCols)
                val nextCol = focusNavigator.computeScrollColumnFor(sp, currentLeftColumn(), visibleCols, maxLeft)
                if (nextCol != currentLeftColumn()) scrollToColumn(nextCol, animated = true)
            } else {
                val maxTop = HomeScrollLimits.maxTopRow(vg, visibleRows)
                val nextTop = focusNavigator.computeScrollRowFor(sp, currentTopRow(), visibleRows, maxTop)
                if (nextTop != currentTopRow()) scrollToRow(nextTop, animated = true)
            }
        }
        invalidate()
        return !keypadMoveConflict
    }

    fun jumpKeypadMoveByNumeric(key: GarahoKey): Boolean {
        val geo = g ?: return false
        val idx = key.grid3x4Index
        if (idx < 0) return false
        val id = keypadMoveId ?: return false
        val tile = model.tiles.firstOrNull { it.id == id } ?: return false
        if (geo.horizontal) {
            if (geo.layout.cols != 3 || geo.layout.rows < 4) return false
            val targetCol = currentLeftColumn() + idx % 3
            val targetRow = idx / 3
            if (targetRow + tile.h.coerceIn(1, geo.layout.rows) > geo.layout.rows) return false
            return jumpKeypadMove(targetCol, targetRow)
        }
        if (geo.layout.cols != 3) return false
        val targetCol = idx % 3
        val targetRow = currentTopRow() + idx / 3
        if (targetCol + tile.w > geo.layout.cols) return false
        return jumpKeypadMove(targetCol, targetRow)
    }

    fun moveKeypadTileToTop() {
        if (g?.horizontal == true) jumpKeypadMove(0, keypadMoveRow)
        else jumpKeypadMove(keypadMoveCol, 0)
    }
    fun moveKeypadTileToBottom() {
        if (g?.horizontal == true) jumpKeypadMove(model.layout.end, keypadMoveRow)
        else {
            val bottom = model.layout.bottomRow
            jumpKeypadMove(0, bottom)
        }
    }

    fun commitKeypadMove() {
        val id = keypadMoveId ?: return
        if (keypadMoveConflict) {
            cancelKeypadMove()
            return
        }
        model.recordUndoSnapshot()
        model.layout.commit()
        model.save()
        keypadMoveId = null
        moveBackupJson = null
        keypadMoveConflict = false
        rebuild()
        focusTileById(id, animate = false)
    }

    fun cancelKeypadMove() {
        val id = keypadMoveId ?: return
        moveBackupJson?.let { raw ->
            runCatching { Tile.parse(org.json.JSONArray(raw)) }.getOrNull()?.let { restored ->
                model.tiles = restored
            }
        }
        keypadMoveId = null
        moveBackupJson = null
        keypadMoveConflict = false
        model.reflow()
        rebuild()
        focusTileById(id, animate = false)
    }

    // --- Fast Keypad Tile Resize ---
    fun beginKeypadResize(tileId: String): Boolean {
        if (home.locked) return false
        val tile = model.tiles.firstOrNull { it.id == tileId } ?: return false
        if (isKeypadMoving) commitKeypadMove()
        keypadResizeId = tileId
        keypadResizeOrigW = tile.w
        keypadResizeOrigH = tile.h
        keypadResizeW = tile.w
        keypadResizeH = tile.h
        focusTileById(tileId, animate = false)
        invalidate()
        return true
    }

    fun stepKeypadResize(dw: Int, dh: Int): Boolean {
        val id = keypadResizeId ?: return false
        val tile = model.tiles.firstOrNull { it.id == id } ?: return false
        val cols = model.layout.cols
        val horizontal = g?.horizontal == true
        // Horizontal flow keeps rows fixed, so tile height must fit rows while width may
        // grow freely to the right (same size family as the vertical engine).
        val legal = GarahoGrid.legalSizesFor(tile, if (horizontal) GarahoGrid.MAX_GRID else cols)
            .filter { !horizontal || it.second <= model.layout.rows }
            .ifEmpty { listOf(1 to 1) }
        if (legal.isEmpty()) return false
        val next = if (dw != 0) {
            val sameH = legal.filter { it.second == keypadResizeH }.sortedBy { it.first }
            val pool = if (sameH.size > 1) sameH else legal.sortedWith(compareBy({ it.first }, { it.second }))
            val curIdx = pool.indexOfFirst { it.first == keypadResizeW && it.second == keypadResizeH }.coerceAtLeast(0)
            pool[(curIdx + dw).coerceIn(0, pool.lastIndex)]
        } else {
            val sameW = legal.filter { it.first == keypadResizeW }.sortedBy { it.second }
            val pool = if (sameW.size > 1) sameW else legal.sortedWith(compareBy({ it.second }, { it.first }))
            val curIdx = pool.indexOfFirst { it.first == keypadResizeW && it.second == keypadResizeH }.coerceAtLeast(0)
            pool[(curIdx + dh).coerceIn(0, pool.lastIndex)]
        }
        if (next.first == keypadResizeW && next.second == keypadResizeH) return false
        keypadResizeW = next.first
        keypadResizeH = next.second
        tile.w = keypadResizeW
        tile.h = keypadResizeH
        if (horizontal) {
            if (tile.row + tile.h > model.layout.rows) tile.row = (model.layout.rows - tile.h).coerceAtLeast(0)
        } else if (tile.col + tile.w > cols) tile.col = (cols - tile.w).coerceAtLeast(0)
        model.layout.arrange(model.visible(), tile, tile.col, tile.row)
        rebuild()
        return true
    }

    fun commitKeypadResize() {
        val id = keypadResizeId ?: return
        model.recordUndoSnapshot()
        model.layout.commit()
        model.save()
        keypadResizeId = null
        rebuild()
        focusTileById(id, animate = false)
    }

    fun cancelKeypadResize() {
        val id = keypadResizeId ?: return
        val tile = model.tiles.firstOrNull { it.id == id }
        if (tile != null) {
            tile.w = keypadResizeOrigW
            tile.h = keypadResizeOrigH
        }
        keypadResizeId = null
        model.reflow()
        rebuild()
        focusTileById(id, animate = false)
    }

    /** New tile falls in from above with a soft fade (add = 下落). */
    fun animateArrival(id:String) {
        if(allOff()) return
        tileFx[id]=TileFx(0,SystemClock.uptimeMillis())
        invalidate()
    }
    /** Tile rises and fades out, then [onDone] commits the removal (remove = 上升). */
    fun animateRemoval(id:String, onDone:()->Unit) {
        if(allOff()) { onDone();return }
        tileFx[id]=TileFx(1,SystemClock.uptimeMillis(),onDone=onDone)
        invalidate()
    }
    /** Resize morphs from the previous on-screen rectangle to the new cell bounds. */
    fun animateResize(id:String, from:RectF) {
        if(allOff() || from.isEmpty) return
        tileFx[id]=TileFx(2,SystemClock.uptimeMillis(),RectF(from))
        invalidate()
    }
    val isEditing:Boolean get() = selection!=null

    /** Widget host views start a board drag here after their own long-press. */
    fun beginExternalDrag(id:String, x:Float, y:Float) {
        if(home.locked) return
        val cell=drawn.firstOrNull { it.span.tile.id==id } ?: return
        cancelGesture()
        editEnabled=home.p.getBoolean("motion.editEnabled",true) && !allOff()
        select(cell)
        px=x;py=y;downX=x;downY=y;origin=offset;originY=offsetY
        active=cell;holding=true;moved=false;entered=true;resizing=false
        clearBounce();readBounceStrength()
        velocity?.recycle();velocity=VelocityTracker.obtain()
        startPress(id)
        invalidate()
    }
    private fun allOff() = home.p.getBoolean(Fx.ALL_OFF, false)

    // --- edge rubber-band bounce (board.bounce 0..100, default 60) ----------------------
    // Only the tile content is transformed; the background, page dots and any view
    // layered above the board (drawer/settings/dialogs) stay fixed.
    private var bounceX=0f
    private var bounceY=0f
    private var bounceStrength=0
    private var bounceAnimator:ValueAnimator?=null
    private var bounceFromX=0f
    private var bounceFromY=0f
    private val bounceEase=OvershootInterpolator(1.18f)

    // --- layout-edit motion (drag yield preview, resize preview, settle) ----------------
    // The switch is read in rebuild() and at every ACTION_DOWN so a toggle in settings is
    // honoured by the next gesture; when it is off none of the paths below run.
    private var editEnabled=true
    private val poses=EditPoses()
    private val previewPlanner=EditPreviewPlanner()
    private val planBox=EditBox()
    private val spanBox=EditBox()
    private val poseFrom=RectF()
    private val targetView=EditRectAnimation()
    private val landingLayer=RectF()
    private var previewPrimed=false
    private var previewSyncScheduled=false
    // Cache of the last planned preview: kind 1 = drag (plannedA/B are dropX/dropY),
    // kind 2 = resize (plannedW/H + plannedA/B are the candidate size and cell x/y).
    private var plannedKind=0
    private var plannedId:String?=null
    private var plannedA=0
    private var plannedB=0
    private var plannedW=0
    private var plannedH=0
    private var settleRunning=false
    private val settleFrom=HashMap<String,RectF>()
    private var appInsetPx=0f

    // Resize preview: resizeGoal is the exact snapped target, resizeRect is what is drawn.
    private val resizeGoal=RectF()
    private val resizeFrom=RectF()
    private val resizeTo=RectF()
    private var resizeStart=0L
    private var resizeDur=1
    private var resizeCurve:Interpolator?=null
    private var resizeAnimating=false
    private var resizePrimed=false

    // Reused so the auto-scroll branch in onDraw can ask for a preview re-plan without
    // allocating (the actual preview layout is computed outside onDraw).
    private val previewSync=Runnable {
        previewSyncScheduled=false
        syncDragPreview()
    }

    fun finishEdit():Boolean {
        if(selection==null) return false
        selection=null; handle.setEmpty(); cancelGesture(); cancelEditMotion(); settleFrom.clear(); clearPress(); invalidate()
        return true
    }
    private fun select(cell:Cell) {
        val s=cell.span
        selection=s.tile.id
        allowed=s.tile.sizes().filter { model.layout.infinite || it.second<=model.layout.rows && (!model.layout.paged || it.first<=model.layout.cols) }
        choice=allowed.indexOf(s.w to s.h).coerceAtLeast(0)
        sizeText="${s.w} × ${s.h}"
        invalidate()
    }
    private fun resize(cell:Cell,geo:Geometry) {
        if(allowed.isEmpty()) return
        val w=cell.span.w+(px-downX)/geo.dx
        val h=cell.span.h+(py-downY)/geo.dy
        var best=Float.MAX_VALUE
        for(i in allowed.indices) {
            val (cw,ch)=allowed[i]
            val d=(cw-w)*(cw-w)+(ch-h)*(ch-h)
            if(d<best) { choice=i;best=d }
        }
        val (cw,ch)=allowed[choice]
        sizeText="$cw × $ch"
        val x=when {
            geo.layout.infinite -> min(cell.span.x,Layout.MAX_SPACE_CELL+1-cw)
            geo.layout.paged -> cell.span.x/geo.layout.cols*geo.layout.cols+min(cell.span.x%geo.layout.cols,geo.layout.cols-cw)
            else -> cell.span.x
        }
        val y=min(cell.span.y,if(geo.layout.infinite) Layout.MAX_SPACE_CELL+1-ch else geo.layout.rows-ch)
        val left=if(geo.layout.infinite || geo.layout.horizontalFlow) localX(geo,x,offset) else geo.x(x)-offset.toFloat()
        val top=localY(geo,y,offsetY)
        resizeGoal.set(left,top,left+cw*geo.dx-geo.gx,top+ch*geo.dy-geo.gy)
        if(!geo.stretch && cw==ch) {
            val diff=resizeGoal.width()-resizeGoal.height()
            resizeGoal.inset(max(0f,diff)/2,max(0f,-diff)/2)
        }
        if(!editEnabled) {
            resizeAnimating=false
            resizeRect.set(resizeGoal)
            resizeTo.set(resizeGoal)
            return
        }
        val now=SystemClock.uptimeMillis()
        if(!resizePrimed) {
            // First call of this resize gesture: start exactly from the snapped candidate.
            resizePrimed=true
            resizeAnimating=false
            resizeRect.set(resizeGoal)
            resizeFrom.set(resizeGoal)
            resizeTo.set(resizeGoal)
        } else {
            advanceResize(now)
            if(resizeGoal!=resizeTo) {
                resizeFrom.set(resizeRect)
                resizeTo.set(resizeGoal)
                resizeStart=now
                resizeDur=previewDuration()
                resizeCurve=motionCurve()
                resizeAnimating=true
            }
        }
        planResizePreview(geo,cell,cw,ch,now)
    }
    private fun handleFor(r:RectF) {
        if(allowed.size>1) {
            val d=density
            val x=r.right.coerceIn(14*d,max(14*d,width-14*d))
            val y=r.bottom.coerceIn(14*d,max(14*d,height-14*d))
            handle.set(x-22*d,y-22*d,x+22*d,y+22*d)
        } else handle.setEmpty()
    }
    private fun outline(c:Canvas,r:RectF) {
        val d=density
        val radius=min(home.visuals.radius,min(r.width(),r.height())/2)
        val color=if(androidx.core.graphics.ColorUtils.calculateContrast(home.accent,home.visuals.surface)>2) home.accent else home.ink
        border.color=color
        c.drawRoundRect(r,radius,radius,border)
        handleFor(r)
        if(allowed.size>1) {
            val x=handle.centerX()
            val y=handle.centerY()
            guide.color=color
            c.drawCircle(x,y,13*d,guide)
            border.color=if(androidx.core.graphics.ColorUtils.calculateLuminance(color)>.5) Color.BLACK else Color.WHITE
            c.drawLine(x-6*d,y+3*d,x+3*d,y-6*d,border)
            c.drawLine(x-d,y+6*d,x+6*d,y-d,border)
        }
        if(resizing) {
            val x=r.centerX();val y=r.centerY()
            guide.color=0xdf19212d.toInt()
            c.drawRoundRect(x-32*d,y-15*d,x+32*d,y+15*d,15*d,15*d,guide)
            legend.color=Color.WHITE
            c.drawText(sizeText,x,y+5*d,legend)
        }
    }
    private var holding=false
    private var active:Cell?=null
    private var velocity:VelocityTracker?=null
    private var pageDots=false
    private var spacePaged=false
    private var wasScrolling=false
    private var dropX=0; private var dropY=0
    val sizes=ArrayList<Pair<Int,Int>>()
    val pageCount get() = g?.pages ?: 1
    val position get()=offset.coerceIn(Int.MIN_VALUE.toLong(),Int.MAX_VALUE.toLong()).toInt()
    val positionY get()=offsetY.coerceIn(Int.MIN_VALUE.toLong(),Int.MAX_VALUE.toLong()).toInt()
    fun visibleRect(id:String):RectF? {
        val cell=drawn.firstOrNull { it.span.tile.id==id } ?: return null
        val out=RectF()
        if(poses.active && poses.sample(id,poses.fraction(SystemClock.uptimeMillis()),out)) out.offset(viewport.shiftX,viewport.shiftY)
        else { out.set(cell.bounds); out.offset(viewport.shiftX,viewport.shiftY) }
        return out
    }
    /** Grid cell pitch in px (cell + one gap); 0f before the board is measured. */
    fun cellPitch():Float {
        val geo=g ?: return 0f
        return min(geo.dx,geo.dy)
    }
    /**
     * Writes the tile's current on-screen rectangle into [out], its draw alpha into
     * [fx][0] and the active tile fx kind into [fx][1] (0 none, 1 add/remove fade,
     * 2 resize morph). Includes content poses, the drag ghost and the resize preview.
     * Returns false when the tile is not part of the current layout. Allocates nothing;
     * callers must supply the rect and array.
     */
    fun tileScreenRect(id:String,out:RectF,fx:FloatArray):Boolean {
        fx[0]=1f; fx[1]=0f
        val cell=drawn.firstOrNull { it.span.tile.id==id } ?: return false
        val now=SystemClock.uptimeMillis()
        val item=active
        if(holding && moved && item!=null && !resizing && item.span.tile.id==id) {
            out.set(ghost)
            return true
        }
        if(resizing && item!=null && item.span.tile.id==id) {
            out.set(resizeRect)
            return true
        }
        val posed=poses.active && poses.sample(id,poses.fraction(now),out)
        if(!posed) out.set(cell.bounds)
        out.offset(viewport.shiftX,viewport.shiftY)
        if(out.right<0f || out.left>width || out.bottom<0f || out.top>height) {
            fx[0]=0f
            fx[1]=1f
            return true
        }
        val fx0=tileFx[id]
        if(fx0!=null) {
            val p=((now-fx0.start).toFloat()/fxDuration()).coerceIn(0f,1f)
            val t=fxEase.getInterpolation(p)
            when(fx0.kind) {
                0 -> { fx[0]=t; fx[1]=1f; out.offset(0f,-out.height()*.9f*(1f-t)) }
                1 -> { fx[0]=1f-t; fx[1]=1f; out.offset(0f,-out.height()*.9f*t) }
                else -> {
                    fx[1]=2f
                    val f=fx0.from
                    if(f!=null && !f.isEmpty && out.width()>0f && out.height()>0f) {
                        val cx=out.centerX(); val cy=out.centerY()
                        val sx=f.width()/out.width().coerceAtLeast(.01f)
                        val sy=f.height()/out.height().coerceAtLeast(.01f)
                        val k=1f-t
                        val dx=(f.centerX()-cx)*k
                        val dy2=(f.centerY()-cy)*k
                        val scx=1f+(sx-1f)*k
                        val scy=1f+(sy-1f)*k
                        val l=cx+dx+(out.left-cx)*scx
                        val tp=cy+dy2+(out.top-cy)*scy
                        val r=cx+dx+(out.right-cx)*scx
                        val b=cy+dy2+(out.bottom-cy)*scy
                        out.set(l,tp,r,b)
                    }
                }
            }
        }
        if(bounceX!=0f || bounceY!=0f) {
            // Host views sit in a sibling layer. Apply the board's exact pivot transform.
            val sx=bounceScaleX()
            val sy=bounceScaleY()
            val x=if(bounceX>0f) 0f else width.toFloat()
            val y=if(bounceY>0f) 0f else height.toFloat()
            out.set(x+(out.left+bounceX-x)*sx,y+(out.top+bounceY-y)*sy,
                x+(out.right+bounceX-x)*sx,y+(out.bottom+bounceY-y)*sy)
            fx[1]=2f
        }
        return true
    }
    fun hasTile(id:String):Boolean = drawn.any { it.span.tile.id==id }

    /**
     * Jump synchronously to the desktop page containing [id] so Force-Follow return
     * immediately has exact on-screen tile coordinates on frame 0 without scroller lag.
     */
    fun jumpTo(id:String):Boolean {
        val cell=drawn.firstOrNull { it.span.tile.id==id } ?: return false
        val geo=g ?: return false
        val cx=cell.bounds.centerX()+viewport.shiftX
        val cy=cell.bounds.centerY()+viewport.shiftY
        if(cx in 0f..width.toFloat() && cy in 0f..height.toFloat()) return true
        clearBounce()
        cancelEditMotion()
        scroller.abortAnimation()
        if(geo.layout.infinite) {
            val span=cell.span
            var x=(geo.startX+span.x*geo.dx.toDouble()+(span.w*geo.dx-geo.gx-width)*.5).roundToLong()
            var y=(geo.startY+span.y*geo.dy.toDouble()+(span.h*geo.dy-geo.gy-height)*.5).roundToLong()
            if(spacePaged && !choosingHome) {
                x=viewport.page(x,x,viewport.homeX,geo.dx.toDouble()*geo.layout.cols,0f,1f)
                y=viewport.page(y,y,viewport.homeY,geo.dy.toDouble()*geo.layout.rows,0f,1f)
            }
            moveTo(x.coerceIn(viewport.minX,viewport.maxX),y.coerceIn(viewport.minY,viewport.maxY))
        } else if(geo.horizontal) {
            val span=cell.span
            val x=(geo.startX+span.x*geo.dx.toDouble()+(span.w*geo.dx-geo.gx-width)*.5).roundToLong()
            moveTo(x.coerceIn(viewport.minX,viewport.maxX),0L)
        } else {
            val x=if(geo.layout.paged) (cell.span.x/geo.layout.cols)*width.toLong()
                else (cell.bounds.centerX()-width/2f).roundToLong()
            moveTo(x.coerceIn(viewport.minX,viewport.maxX),0L)
        }
        invalidate()
        return true
    }

    fun goTo(id:String) {
        val cell=drawn.firstOrNull { it.span.tile.id==id } ?: return
        val geo=g?:return
        if(cell.bounds.left+viewport.shiftX>=0 && cell.bounds.right+viewport.shiftX<=width &&
            cell.bounds.top+viewport.shiftY>=0 && cell.bounds.bottom+viewport.shiftY<=height) return
        clearBounce()
        cancelEditMotion()
        scroller.abortAnimation()
        if(geo.layout.infinite) {
            val span=cell.span
            val x=(geo.startX+span.x*geo.dx.toDouble()+(span.w*geo.dx-geo.gx-width)*.5).roundToLong()
            val y=(geo.startY+span.y*geo.dy.toDouble()+(span.h*geo.dy-geo.gy-height)*.5).roundToLong()
            moveTo(x,y)
            if(spacePaged && !choosingHome) snap(0f)
        } else if(geo.horizontal) {
            val span=cell.span
            val x=(geo.startX+span.x*geo.dx.toDouble()+(span.w*geo.dx-geo.gx-width)*.5).roundToLong()
            moveTo(x,0L)
        } else {
            moveTo(if(geo.layout.paged) cell.span.x/geo.layout.cols*width.toLong()
                else (cell.bounds.centerX()-width/2).toLong(),0)
        }
        invalidate()
    }

    private fun moveTo(x:Long,y:Long) {
        viewport.move(x,y)
        // Recompute cached boxes only after travelling several screens. A live
        // drag uses a single origin until it commits so poses stay continuous.
        if(!viewport.needsRebase() || poses.active) return
        val geo=g?:return
        viewport.rebase()
        var i=0
        while(i<drawn.size) {
            val cell=drawn[i++]
            spanBox.setSpan(cell.span,geo,geo.stretch,appInsetPx,viewport.baseX,viewport.baseY)
            cell.bounds.set(spanBox.left,spanBox.top,spanBox.right,spanBox.bottom)
        }
    }

    private fun configureViewport(geo:Geometry,reset:Boolean) {
        val extraRows = if (isKeypadMoving) geo.layout.rows else 0
        val extraCols = if (isKeypadMoving) geo.layout.cols else 0
        viewport.configure(geo,model.p.getBoolean("board.customHome",false),
            model.number("board.homeX",0),model.number("board.homeY",0),reset, extraRows, extraCols)
        candidateCol=Int.MIN_VALUE
        candidateRow=Int.MIN_VALUE
    }

    /** Return the exact snapped rectangle used by setSpaceHome. No allocation while panning. */
    fun spaceHomeBounds(out:RectF):Boolean {
        val geo=g
        if(geo==null || !geo.layout.infinite) { out.setEmpty();return false }
        val l=geo.layout
        val col=viewport.column(span=l.cols)
        val row=viewport.row(span=l.rows)
        if(col!=candidateCol || row!=candidateRow) {
            candidateCol=col
            candidateRow=row
            candidateX=col
            candidateY=row
            candidateValid=l.validHome(col,row)
            if(!candidateValid) {
                var best=Float.POSITIVE_INFINITY
                for(y in row-2..row+2) for(x in col-2..col+2) {
                    if(viewport.pixel(x,geo.dx)<viewport.minX || viewport.pixel(y,geo.dy)<viewport.minY) continue
                    val dx=(x-col)*geo.dx
                    val dy=(y-row)*geo.dy
                    val d=dx*dx+dy*dy
                    if(d<best && l.validHome(x,y)) {
                        candidateValid=true
                        candidateX=x
                        candidateY=y
                        best=d
                    }
                }
            }
        }
        val x=localX(geo,candidateX,offset)
        val y=localY(geo,candidateY,offsetY)
        out.set(x,y,x+l.cols*geo.dx-geo.gx,y+l.rows*geo.dy-geo.gy)
        return candidateValid
    }

    fun setSpaceHome():Boolean {
        val geo=g ?: return false
        scroller.forceFinished(true)
        if(!spaceHomeBounds(rect)) return false
        homeSaved=true
        model.p.edit().putBoolean("board.customHome",true).putInt("board.homeX",candidateX)
            .putInt("board.homeY",candidateY).apply()
        configureViewport(geo,false)
        first()
        return true
    }

    fun resetSpaceHome() {
        val geo=g ?: return
        scroller.forceFinished(true)
        model.p.edit().remove("board.customHome").remove("board.homeX").remove("board.homeY").apply()
        configureViewport(geo,false)
        first()
    }

    /** Home is expressed in cells. A normalised scroller keeps long trips within Int limits. */
    fun first(animate:Boolean=true) {
        cancelReturnToTopAnimation();clearBounce();cancelEditMotion()
        scroller.forceFinished(true)
        if(!animate || (offset==viewport.homeX && offsetY==viewport.homeY) || allOff()) {
            moveTo(viewport.homeX,viewport.homeY)
            invalidate()
            return
        }
        returning=true
        scrollX0=offset
        scrollY0=offsetY
        scroller.startScroll(0,0,1_000_000,0,380)
        postInvalidateOnAnimation()
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) { rebuild() }
    fun rebuild() {
        if(width<2 || height<2) return
        cancelReturnToTopAnimation()
        cancelGesture()
        cancelEditMotion()
        scroller.abortAnimation()
        clearBounce()
        readBounceStrength()
        editEnabled=home.p.getBoolean("motion.editEnabled",true) && !allOff()
        val l=model.layout
        fun dp(key:String,default:Int) = model.number(key,default)*density
        // The coordinator reserves the bottom bar height; drop that reservation when the
        // window already ends above the system nav bar (API22/KYF31 Board=758 vs 854).
        effectiveBottomInsetPx = resolveBottomInsetPx()
        val rawML = if (l.vertical) dp("marginLeft", model.number("left", zes.grh.garaho.FactoryDefaults.MARGIN_LEFT_DP)) else dp("left", 50)
        val rawMR = if (l.vertical) dp("marginRight", model.number("right", zes.grh.garaho.FactoryDefaults.MARGIN_RIGHT_DP)) else dp("right", 50)
        val rawMT = if (l.vertical) dp("marginTop", model.number("top", zes.grh.garaho.FactoryDefaults.MARGIN_TOP_DP)) + statusBarTopInsetPx else dp("top", 50)
        val rawMB = if (l.vertical) dp("marginBottom", model.number("bottom", zes.grh.garaho.FactoryDefaults.MARGIN_BOTTOM_DP)) + effectiveBottomInsetPx else dp("bottom", 50)
        val rawGX = if (l.vertical) dp("gapX", zes.grh.garaho.FactoryDefaults.GAP_X_DP) else dp("gapX", 15)
        val rawGY = if (l.vertical) dp("gapY", zes.grh.garaho.FactoryDefaults.GAP_Y_DP) else dp("gapY", 15)
        val stretchFlag = model.p.getBoolean("stretch", l.vertical)
        val aspectMode = model.p.getInt("garaho.grid.aspectMode", 0)
        val squareFlow = l.vertical && aspectMode == 0
        fun makeGeo(extraBottomPx: Int, extraRightPx: Int): Geometry {
            val mb = rawMB + extraBottomPx
            val mr = rawMR + extraRightPx
            return if (l.vertical && l.horizontal) {
                // 无限向右: fixed `rows` (homeRows) fill the viewport height; columns are exact
                // squares flowing right without limit.
                val m = GarahoGrid.computeHorizontalSquareMetrics(
                    width, height, l.rows,
                    rawML.roundToInt(), rawMT.roundToInt(), mr.roundToInt(), mb.roundToInt(),
                    rawGX.roundToInt(), rawGY.roundToInt(), density
                )
                Geometry(width, height, l, stretchFlag,
                    m.marginLeft.toFloat(), m.marginTop.toFloat(), m.marginRight.toFloat(), m.marginBottom.toFloat(),
                    m.gapX.toFloat(), m.gapY.toFloat(), squareCell = true)
            } else if (l.vertical) {
                // SQUARE_1_1 (default): width-driven exact square cells; rows flow downward.
                // FIT_VIEWPORT (1): legacy height-filling/stretching behaviour preserved.
                val m = if (squareFlow) GarahoGrid.computeSquareMetrics(
                    width, height, l.cols,
                    rawML.roundToInt(), rawMT.roundToInt(), mr.roundToInt(), mb.roundToInt(),
                    rawGX.roundToInt(), rawGY.roundToInt(), density
                ) else GarahoGrid.computeMetrics(
                    width, height, l.cols, l.rows,
                    rawML.roundToInt(), rawMT.roundToInt(), mr.roundToInt(), mb.roundToInt(),
                    rawGX.roundToInt(), rawGY.roundToInt(), stretchFlag, density
                )
                Geometry(width, height, l, stretchFlag,
                    m.marginLeft.toFloat(), m.marginTop.toFloat(), m.marginRight.toFloat(), m.marginBottom.toFloat(),
                    m.gapX.toFloat(), m.gapY.toFloat(), squareCell = squareFlow)
            } else {
                val sx=min(1f,width*.84f/max(1f,rawML+rawMR));val sy=min(1f,height*.84f/max(1f,rawMT+rawMB))
                Geometry(width,height,l,stretchFlag,rawML*sx,rawMT*sy,rawMR*sx,rawMB*sy,rawGX,rawGY)
            }
        }
        val baseGeo = makeGeo(0, 0)
        // Bug 5: bake the focus ring + breathing clearance into the bottom/right margin
        // before the final geometry, so BoardViewport.maxY, scrollToRow's clamp and
        // HomeScrollLimits.visibleRows all agree on the same pixel budget. The default
        // config (marginBottom 9dp, 1dp FILL_AND_BORDER ring) already clears the ring, so
        // extra is 0 and geometry is byte-identical unless the user needs the room.
        val extraBottomPx = HomeScrollLimits.bottomScrollExtraPx(
            baseGeo, effectiveBottomInsetPx, layerConfig.focusStrokeDp, layerConfig.focusScalePercent,
            layerConfig.focusShadow, layerConfig.focusStyle, density
        )
        val extraRightPx = HomeScrollLimits.rightScrollExtraPx(
            baseGeo, layerConfig.focusStrokeDp, layerConfig.focusScalePercent,
            layerConfig.focusShadow, layerConfig.focusStyle, density
        )
        val geo = if (extraBottomPx > 0 || extraRightPx > 0) makeGeo(extraBottomPx, extraRightPx) else baseGeo
        val old=g
        val homeX=viewport.homeX
        val homeY=viewport.homeY
        val wasPaged=spacePaged
        spacePaged=l.infinite && home.p.getBoolean("paged",false)
        val reset=old==null || old.layout.infinite!=l.infinite || old.layout.paged!=l.paged ||
            old.layout.vertical!=l.vertical || old.layout.horizontal!=l.horizontal ||
            (l.horizontalFlow && (old.layout.cols!=l.cols || old.layout.rows!=l.rows ||
                old.width!=width || old.height!=height || old.dx!=geo.dx || old.dy!=geo.dy)) ||
            (l.infinite && (old.width!=width || old.height!=height || old.dx!=geo.dx || old.dy!=geo.dy))
        configureViewport(geo,reset)
        if(!reset && l.paged) {
            val prevWidth=old?.width ?: width
            viewport.move((offset.toDouble()/prevWidth).roundToLong()*width,0)
        } else if(l.infinite && (homeX!=viewport.homeX || homeY!=viewport.homeY)) {
            viewport.move(viewport.homeX,viewport.homeY)
        } else if(!wasPaged && spacePaged) {
            viewport.move(viewport.page(offset,offset,viewport.homeX,geo.dx.toDouble()*l.cols,0f,0f),
                viewport.page(offsetY,offsetY,viewport.homeY,geo.dy.toDouble()*l.rows,0f,0f))
        }
        viewport.rebase()
        g=geo
        pageDots=model.p.getBoolean("dots",true)
        sizes.clear(); drawn.clear()
        appInsetPx=dp("appInset",0)
        for(s in l.spans.sortedBy { it.x }) {
            spanBox.setSpan(s,geo,geo.stretch,appInsetPx,viewport.baseX,viewport.baseY)
            val r=RectF(spanBox.left,spanBox.top,spanBox.right,spanBox.bottom)
            drawn.add(Cell(s,r))
            val size=r.width().roundToInt() to r.height().roundToInt()
            if(size !in sizes) sizes.add(size)
        }
        selection?.let { id ->
            val cell=drawn.firstOrNull { it.span.tile.id==id }
            if(cell==null || home.locked) finishEdit() else select(cell)
        }
        home.prepare()
        invalidate()
    }
    override fun computeScroll() {
        if(allOff()) { scroller.forceFinished(true); return }
        if(!scroller.computeScrollOffset()) return
        if(returning) {
            val remaining=1.0-scroller.currX/1_000_000.0
            moveTo(viewport.homeX+((scrollX0-viewport.homeX)*remaining).roundToLong(),
                viewport.homeY+((scrollY0-viewport.homeY)*remaining).roundToLong())
        } else moveTo(scrollX0+scroller.currX,scrollY0+scroller.currY)
        postInvalidateOnAnimation()
    }
    private fun scrollDelta(n:Long)=n.coerceIn(-500_000_000L,500_000_000L).toInt()
    private fun snap(v:Float,vy:Float=0f) {
        val geo=g ?: return
        cancelReturnToTopAnimation()
        val paged=geo.layout.paged || (spacePaged && !choosingHome)
        val threshold=470*density
        returning=false
        scroller.forceFinished(true)
        scrollX0=offset
        scrollY0=offsetY
        if(paged) {
            val toX=if(geo.layout.paged) {
                val page=if(abs(v)>threshold) (origin.toFloat()/width).roundToInt()-v.sign.toInt()
                    else (offset.toFloat()/width).roundToInt()
                page*width.toLong()
            } else viewport.page(offset,origin,viewport.homeX,geo.dx.toDouble()*geo.layout.cols,v,threshold)
            val toY=if(geo.layout.paged) 0L
                else viewport.page(offsetY,originY,viewport.homeY,geo.dy.toDouble()*geo.layout.rows,vy,threshold)
            val x=toX.coerceIn(viewport.minX,viewport.maxX)
            val y=toY.coerceIn(viewport.minY,viewport.maxY)
            if(allOff()) {
                moveTo(x,y)
                invalidate()
                return
            }
            scroller.startScroll(0,0,scrollDelta(x-offset),scrollDelta(y-offsetY),260)
        } else if(!allOff() && !choosingHome && (v!=0f || vy!=0f)) {
            scroller.fling(0,0,-v.toInt(),-vy.toInt(),scrollDelta(viewport.minX-offset),
                scrollDelta(viewport.maxX-offset),scrollDelta(viewport.minY-offsetY),scrollDelta(viewport.maxY-offsetY))
        }
        postInvalidateOnAnimation()
    }
    private fun updateDrop(geo:Geometry,item:Cell) {
        ghost.set(item.bounds); ghost.offsetTo(px-ghost.width()/2,py-ghost.height()/2)
        val insetX=(item.span.w*geo.dx-geo.gx-ghost.width())*.5f
        val insetY=(item.span.h*geo.dy-geo.gy-ghost.height())*.5f
        target.set(ghost)
        if(geo.layout.infinite || geo.layout.horizontalFlow) {
            dropX=viewport.column(ghost.left-insetX-geo.startX,item.span.w)
            dropY=viewport.row(ghost.top-insetY-geo.startY,item.span.h)
            if(geo.layout.horizontalFlow) {
                dropX=dropX.coerceAtLeast(0)
                dropY=dropY.coerceIn(0,(geo.layout.rows-item.span.h).coerceAtLeast(0))
            }
            target.offsetTo(localX(geo,dropX,offset)+insetX,localY(geo,dropY,offsetY)+insetY)
        } else {
            val col=geo.col(ghost.left+offset.toFloat()-insetX).coerceIn(0,20000)
            dropX=if(geo.layout.paged) col/geo.layout.cols*geo.layout.cols+min(col%geo.layout.cols,geo.layout.cols-item.span.w) else col
            dropY=((ghost.top-insetY-geo.startY)/geo.dy).roundToInt().coerceIn(0,geo.layout.rows-item.span.h)
            target.offsetTo(geo.x(dropX)+viewport.shiftX+insetX,geo.startY+dropY*geo.dy+insetY)
        }
    }

    // --- edit-motion helpers -------------------------------------------------------------

    private fun motionDuration():Int = runCatching { MotionSpec(home.p).duration }.getOrDefault(EditTiming.FALLBACK)
    private fun motionCurve():Interpolator? = runCatching { MotionSpec(home.p).interpolator() }.getOrNull()
    private fun previewDuration():Int = EditTiming.preview(motionDuration())
    private fun targetDuration():Int = EditTiming.target(motionDuration())
    private fun settleDuration():Int = EditTiming.settle(motionDuration())

    /** Ends every transient edit animation; committed geometry is already final. */
    private fun cancelEditMotion() {
        removeCallbacks(previewSync)
        previewSyncScheduled=false
        poses.clear()
        settleRunning=false
        resizeAnimating=false
        resizeCurve=null
        targetView.cancel()
        previewPrimed=false
        plannedKind=0
        plannedId=null
    }

    /** Recomputes the selected tile's handle from the committed bounds (after an interrupt). */
    private fun refreshSelectionHandle() {
        val id=selection
        if(id==null) { handle.setEmpty(); return }
        val cell=drawn.firstOrNull { it.span.tile.id==id }
        if(cell==null) { handle.setEmpty(); return }
        rect.set(cell.bounds); rect.offset(viewport.shiftX,viewport.shiftY)
        if(rect.right>0f && rect.left<width && rect.bottom>0f && rect.top<height) handleFor(rect) else handle.setEmpty()
    }

    private fun schedulePreviewSync() {
        if(previewSyncScheduled) return
        previewSyncScheduled=true
        postOnAnimation(previewSync)
    }

    /**
     * Called from ACTION_MOVE and from the auto-scroll runnable (never onDraw). Recomputes
     * the drop slot, animates the target highlight and re-targets the yield preview only
     * when the slot actually changed. Layout.arrange runs on a private preview Layout.
     */
    private fun syncDragPreview() {
        val geo=g?:return
        val item=active?:return
        if(!editEnabled || home.locked || !holding || !moved || resizing) return
        updateDrop(geo,item)
        val now=SystemClock.uptimeMillis()
        if(!previewPrimed) {
            targetView.snap(target)
            previewPrimed=true
            plannedKind=0
        }
        val id=item.span.tile.id
        if(plannedKind==1 && plannedId==id && plannedA==dropX && plannedB==dropY) return
        if(!previewPlanner.plan(geo,model.visible(),id,dropX,dropY)) return
        val curve=motionCurve()
        if(targetView.value!=target) targetView.moveTo(now,targetDuration(),curve,target)
        retargetPoses(geo,item,now,previewDuration(),curve)
        plannedKind=1; plannedId=id; plannedA=dropX; plannedB=dropY
        invalidate()
    }

    /** Re-plans the resize preview when the snapped candidate size changes. */
    private fun planResizePreview(geo:Geometry,cell:Cell,cw:Int,ch:Int,now:Long) {
        val id=cell.span.tile.id
        if(plannedKind==2 && plannedId==id && plannedW==cw && plannedH==ch && plannedA==cell.span.x && plannedB==cell.span.y) return
        if(!previewPlanner.plan(geo,model.visible(),id,cell.span.x,cell.span.y,cw,ch)) return
        retargetPoses(geo,cell,now,previewDuration(),motionCurve())
        plannedKind=2; plannedId=id; plannedW=cw; plannedH=ch; plannedA=cell.span.x; plannedB=cell.span.y
        invalidate()
    }

    /** Eases every non-dragged tile from its current displayed box to the planned boxes. */
    private fun retargetPoses(geo:Geometry,item:Cell,now:Long,durationMs:Int,curve:Interpolator?) {
        val t0=poses.fraction(now)
        var i=0
        while(i<drawn.size) {
            val c=drawn[i++]
            if(c===item) continue
            val id=c.span.tile.id
            if(!(poses.active && poses.sample(id,t0,poseFrom))) poseFrom.set(c.bounds)
            if(previewPlanner.box(id,geo,geo.stretch,appInsetPx,planBox,viewport.baseX,viewport.baseY)) poses.put(id,poseFrom,planBox)
            else poses.put(id,poseFrom,poseFrom)
        }
        poses.start(now,durationMs,curve)
    }

    private fun advanceResize(now:Long) {
        if(!resizeAnimating) return
        val linear=((now-resizeStart).toFloat()/resizeDur).coerceIn(0f,1f)
        if(linear>=1f) { resizeRect.set(resizeTo); resizeAnimating=false; return }
        val t=resizeCurve?.getInterpolation(linear) ?: linear
        val f=resizeFrom; val to=resizeTo
        resizeRect.set(
            f.left+(to.left-f.left)*t,
            f.top+(to.top-f.top)*t,
            f.right+(to.right-f.right)*t,
            f.bottom+(to.bottom-f.bottom)*t
        )
    }

    /** Saves each tile's on-screen rectangle before a commit so settle can start from it. */
    private fun captureScreen(item:Cell,activeScreen:RectF,now:Long) {
        settleFrom.clear()
        val t=poses.fraction(now)
        var i=0
        while(i<drawn.size) {
            val c=drawn[i++]
            if(c===item) continue
            val id=c.span.tile.id
            val r=RectF()
            if(poses.active && poses.sample(id,t,r)) r.offset(viewport.shiftX,viewport.shiftY)
            else { r.set(c.bounds); r.offset(viewport.shiftX,viewport.shiftY) }
            settleFrom[id]=r
        }
        settleFrom[item.span.tile.id]=RectF(activeScreen)
    }

    /**
     * Starts the post-drop settle. From-rectangles were captured in view coordinates
     * under the old scroll offset; they are shifted into content coordinates for the new
     * offset so the first animated frame is pixel-identical to the last preview frame.
     */
    private fun startSettle(now:Long,durationMs:Int,curve:Interpolator?) {
        val newOffset=-viewport.shiftX
        val newOffsetY=-viewport.shiftY
        poses.clear()
        settleRunning=true
        previewPrimed=false
        plannedKind=0
        targetView.cancel()
        resizeAnimating=false
        var i=0
        while(i<drawn.size) {
            val c=drawn[i++]
            val id=c.span.tile.id
            val f=settleFrom[id]
            if(f!=null) poses.put(
                id,
                f.left+newOffset,f.top+newOffsetY,f.right+newOffset,f.bottom+newOffsetY,
                c.bounds.left,c.bounds.top,c.bounds.right,c.bounds.bottom
            )
            else poses.put(
                id,
                c.bounds.left,c.bounds.top,c.bounds.right,c.bounds.bottom,
                c.bounds.left,c.bounds.top,c.bounds.right,c.bounds.bottom
            )
        }
        settleFrom.clear()
        poses.start(now,durationMs,curve)
        invalidate()
    }

    override fun onDraw(canvas:Canvas) {
        val geo=g?:return
        val wallLayer=home.motion.applyWallpaperScale(canvas,width.toFloat(),height.toFloat())
        home.background(canvas)
        if(wallLayer>=0) canvas.restoreToCount(wallLayer)
        val returnLayer=home.motion.applyDesktopReturn(canvas,width.toFloat(),height.toFloat())
        val item=active
        val dragging=holding && moved && item!=null && !resizing
        if(dragging) {
            val edge=40*density
            val speedX=when { px<edge -> -10; px>width-edge -> 10; else -> 0 }
            val speedY=when { !geo.layout.infinite -> 0; py<edge -> -10; py>height-edge -> 10; else -> 0 }
            if(speedX!=0 || speedY!=0) {
                val extra=when {
                    geo.layout.infinite -> 0
                    geo.layout.paged -> width
                    else -> max(width/2,geo.dx.toInt())
                }
                val before=offset
                val beforeY=offsetY
                viewport.move(offset+(speedX*density).roundToInt(),offsetY+(speedY*density).roundToInt(),extra.toLong())
                val delta=offset-before
                val deltaY=offsetY-beforeY
                if(delta!=0L || deltaY!=0L) {
                    if(editEnabled && previewPrimed) {
                        targetView.shift(-delta.toFloat(),-deltaY.toFloat())
                        schedulePreviewSync()
                    }
                    postInvalidateOnAnimation()
                }
            }
        }
        val bounceLayer=if(bounceX!=0f || bounceY!=0f) {
            val layer=canvas.save()
            canvas.scale(bounceScaleX(),bounceScaleY(),if(bounceX>0f) 0f else width.toFloat(),
                if(bounceY>0f) 0f else height.toFloat())
            canvas.translate(bounceX,bounceY)
            layer
        } else -1
        val now=SystemClock.uptimeMillis()
        val poseT=poses.fraction(now)
        val cull=48*density+max(abs(bounceX),abs(bounceY))
        var i=0
        while(i<drawn.size) {
            val cell=drawn[i++]
            if(cell===item && (dragging || resizing)) continue
            val posed=poses.active && poses.sample(cell.span.tile.id,poseT,rect)
            if(!posed) rect.set(cell.bounds)
            rect.offset(viewport.shiftX,viewport.shiftY)
            if(rect.right< -cull || rect.left>width+cull || rect.bottom< -cull || rect.top>height+cull) {
                // A fast pan can take an animated removal off screen before its callback.
                val hidden=tileFx[cell.span.tile.id]
                if(hidden!=null && now-hidden.start>=fxDuration()) {
                    tileFx.remove(cell.span.tile.id)
                    if(hidden.onDone!=null) post(hidden)
                }
                continue
            }
            val press=if(cell.span.tile.id==pressId) pressValue else 0f
            val fx=tileFx[cell.span.tile.id]
            if(fx==null) {
                home.paintTile(canvas,cell.span,rect,cell===item && !moved,press=press)
            } else {
                val p=((now-fx.start).toFloat()/fxDuration()).coerceIn(0f,1f)
                val t=fxEase.getInterpolation(p)
                when(fx.kind) {
                    0 -> {
                        val dy=-rect.height()*.9f*(1f-t)
                        val l=canvas.saveLayerAlpha(
                            rect.left-16f*density,rect.top-rect.height()*.95f-16f*density,
                            rect.right+16f*density,rect.bottom+16f*density,(t*255f).toInt())
                        canvas.translate(0f,dy)
                        home.paintTile(canvas,cell.span,rect,false)
                        canvas.restoreToCount(l)
                        if(p>=1f) tileFx.remove(cell.span.tile.id)
                    }
                    1 -> {
                        if(p>=1f) {
                            tileFx.remove(cell.span.tile.id)
                            post(fx)
                            continue
                        }
                        val dy=-rect.height()*.9f*t
                        val l=canvas.saveLayerAlpha(
                            rect.left-16f*density,rect.top-rect.height()*.95f-16f*density,
                            rect.right+16f*density,rect.bottom+16f*density,((1f-t)*255f).toInt())
                        canvas.translate(0f,dy)
                        home.paintTile(canvas,cell.span,rect,false)
                        canvas.restoreToCount(l)
                    }
                    else -> {
                        val f=fx.from ?: rect
                        val cx=rect.centerX();val cy=rect.centerY()
                        val sx=f.width()/rect.width().coerceAtLeast(.01f)
                        val sy=f.height()/rect.height().coerceAtLeast(.01f)
                        val k=1f-t
                        val dx=(f.centerX()-cx)*k
                        val dy2=(f.centerY()-cy)*k
                        canvas.save()
                        canvas.translate(cx+dx,cy+dy2)
                        canvas.scale(1f+(sx-1f)*k,1f+(sy-1f)*k)
                        canvas.translate(-cx,-cy)
                        home.paintTile(canvas,cell.span,rect,false)
                        canvas.restore()
                        if(p>=1f) tileFx.remove(cell.span.tile.id)
                    }
                }
            }
        }
        if(tileFx.isNotEmpty()) postInvalidateOnAnimation()
        if(dragging) {
            updateDrop(geo,item)
            if(editEnabled && !home.locked && previewPrimed) targetView.update(now) else targetView.snap(target)
            guide.color=home.accent; guide.alpha=95
            val tr=targetView.value
            val dropRadius=min(home.visuals.radius,min(tr.width(),tr.height())*.5f)
            canvas.drawRoundRect(tr,dropRadius,dropRadius,guide)
            if(editEnabled && !home.locked && previewPrimed && (dropX!=item.span.x || dropY!=item.span.y)) {
                // Landing preview: a translucent copy of the dragged tile at the highlighted
                // target slot, so the user can see exactly where it will settle while the
                // other tiles yield to their preview positions.
                // Generous margin so the soft shadow (neumorphic reliefs draw outside the
                // tile rect) is not clipped by the alpha layer.
                val margin=max(48*density,min(tr.width(),tr.height())*.4f)
                landingLayer.set(tr.left-margin,tr.top-margin,tr.right+margin,tr.bottom+margin)
                val layer=canvas.saveLayerAlpha(landingLayer.left,landingLayer.top,landingLayer.right,landingLayer.bottom,120)
                home.paintTile(canvas,item.span,tr,false)
                canvas.restoreToCount(layer)
                border.color=home.accent
                canvas.drawRoundRect(tr,dropRadius,dropRadius,border)
            }
            home.paintTile(canvas,item.span,ghost,true)
        }
        if(resizing && item!=null) {
            advanceResize(now)
            guide.color=home.accent;guide.alpha=68
            canvas.drawRoundRect(resizeRect,home.visuals.radius,home.visuals.radius,guide)
            outline(canvas,resizeRect)
        } else if(selection!=null && !dragging) {
            val selected=drawn.firstOrNull { it.span.tile.id==selection }
            if(selected!=null) {
                val posed=poses.active && poses.sample(selected.span.tile.id,poseT,target)
                if(!posed) target.set(selected.bounds)
                target.offset(viewport.shiftX,viewport.shiftY)
                if(target.right>0f && target.left<width && target.bottom>0f && target.top<height) outline(canvas,target) else handle.setEmpty()
            }
        }
        if(bounceLayer>=0) canvas.restoreToCount(bounceLayer)
        drawGarahoOverlays(canvas, geo, now)
        if(returnLayer>=0) canvas.restoreToCount(returnLayer)
        if(settleRunning && poses.done(now)) {
            poses.clear()
            settleRunning=false
            previewPrimed=false
            plannedKind=0
            targetView.cancel()
        }
        if((poses.active && !poses.done(now)) || resizeAnimating || targetView.active || focusAnimActive) postInvalidateOnAnimation()
        home.syncAppWidgets()
    }

    /** Draws Garaho helper grid, numeric badges, gliding focus layer, status-bar focus, and info reveal (zero allocs). */
    private fun drawGarahoOverlays(canvas: Canvas, geo: Geometry, now: Long) {
        val accent = if (layerConfig.focusColor != 0) layerConfig.focusColor else home.accent
        val topRow = currentTopRow()
        val leftCol = currentLeftColumn()
        val bx0 = viewport.baseX
        val by0 = viewport.baseY

        // 1. Helper grid & translucent original placeholder during Fast Keypad Move / Resize
        if (isKeypadMoving || isKeypadResizing) {
            gridGuidePaint.color = ColorUtils.setAlphaComponent(home.ink, 44)
            val visibleRows = HomeScrollLimits.visibleRows(geo)
            val visRows = if (geo.horizontal) 0 until geo.layout.rows
                else max(0, topRow)..(max(0, topRow) + visibleRows + 1)
            val visCols = if (geo.horizontal) max(0, leftCol)..(max(0, leftCol) + geo.visibleCols + 1)
                else 0 until geo.layout.cols
            for (r in visRows) {
                for (c in visCols) {
                    val l = localX(geo, c, bx0) + viewport.shiftX
                    val t = localY(geo, r, by0) + viewport.shiftY
                    tmpCellRect.set(l, t, l + geo.ux, t + geo.uy)
                    if (tmpCellRect.bottom < 0f || tmpCellRect.top > height ||
                        tmpCellRect.right < 0f || tmpCellRect.left > width) continue
                    val rad = min(home.visuals.radius, min(geo.ux, geo.uy) * 0.25f)
                    canvas.drawRoundRect(tmpCellRect, rad, rad, gridGuidePaint)
                }
            }
            if (isKeypadMoving) {
                val movedCell = drawn.firstOrNull { it.span.tile.id == keypadMoveId }
                if (movedCell != null) {
                    val ol = localX(geo, keypadMoveOrigCol, bx0) + viewport.shiftX
                    val ot = localY(geo, keypadMoveOrigRow, by0) + viewport.shiftY
                    val ow = movedCell.span.w * geo.dx - geo.gx
                    val oh = movedCell.span.h * geo.dy - geo.gy
                    tmpCellRect.set(ol, ot, ol + ow, ot + oh)
                    focusFillPaint.color = ColorUtils.setAlphaComponent(home.ink, 36)
                    val rad = min(home.visuals.radius, min(ow, oh) * 0.3f)
                    canvas.drawRoundRect(tmpCellRect, rad, rad, focusFillPaint)
                }
            }
        }

        // 2. Unified KYF42-style Status Bar Focus Indicator (blue-white dual-stroke border)
        if (isStatusBarFocused) {
            val topPad = max(2f * density, 2f)
            val barH = max(22f * density, statusBarTopInsetPx.toFloat().coerceAtLeast(24f * density))
            statusRect.set(topPad, topPad, width - topPad, barH - topPad)
            focusFillPaint.color = ColorUtils.setAlphaComponent(FocusAndLayerConfig.STATUS_BAR_OUTER_BLUE, 52)
            canvas.drawRoundRect(statusRect, 5f * density, 5f * density, focusFillPaint)
            focusOuterPaint.strokeWidth = 3f * density
            focusOuterPaint.color = FocusAndLayerConfig.STATUS_BAR_OUTER_BLUE
            canvas.drawRoundRect(statusRect, 5f * density, 5f * density, focusOuterPaint)
            statusRect.inset(2f * density, 2f * density)
            focusStrokePaint.strokeWidth = 1.5f * density
            focusStrokePaint.color = FocusAndLayerConfig.STATUS_BAR_INNER_WHITE
            canvas.drawRoundRect(statusRect, 4f * density, 4f * density, focusStrokePaint)
            return
        }

        // 3. Independent Gliding Focus Highlight Layer (shared FocusFrameRenderer with App Drawer)
        val fid = focusedTileId
        val focusedCell = if (fid != null) drawn.firstOrNull { it.span.tile.id == fid } else null
        var hasFocusedFrame = false
        var cx = 0f
        var cy = 0f
        if (focusedCell != null) {
            sampleFocusRect(now, focusCurrentRect)
            tmpCellRect.set(focusCurrentRect)
            tmpCellRect.offset(viewport.shiftX, viewport.shiftY)
            if (tmpCellRect.bottom >= 0f && tmpCellRect.top <= height &&
                tmpCellRect.right >= 0f && tmpCellRect.left <= width) {
                hasFocusedFrame = true
                cx = tmpCellRect.centerX()
                cy = tmpCellRect.centerY()
                focusFrameRenderer.draw(
                    canvas = canvas,
                    baseRect = tmpCellRect,
                    config = layerConfig,
                    themeAccent = home.accent,
                    tileCornerRadiusPx = home.visuals.radius,
                    density = density,
                    animAlpha = focusAlpha,
                    animScale = focusScale,
                    conflict = keypadMoveConflict,
                    forceScale = isKeypadMoving
                )
            }
        }

        // 4. Numeric corner badges drawn AFTER the Focus Highlight layer so the translucent
        //    focus fill NEVER washes out the focused tile's badge; focused badges darken cleanly.
        if (isSelectionState && !isStatusBarFocused && layerConfig.showNumericBadges && !isKeypadMoving && !isKeypadResizing) {
            val visibleRows = HomeScrollLimits.visibleRows(geo)
            val badgeSp = layerConfig.badgeSizeSp * resources.displayMetrics.scaledDensity
            badgeTextPaint.typeface = FontManager.current ?: Typeface.DEFAULT_BOLD
            badgeTextPaint.textSize = badgeSp
            val badgeAlpha = (layerConfig.badgeOpacity * 255 / 100).coerceIn(30, 255)
            val badgeH = badgeSp + 4f * density
            val badgeW = badgeH
            val badgeRad = badgeH * 0.5f
            val bStyle = layerConfig.badgeStyle
            var idx = 0
            while (idx < drawn.size) {
                val cell = drawn[idx++]
                val badge = FocusNavigator.badgeLabelForCell(
                    col = cell.span.x,
                    row = cell.span.y,
                    cols = geo.layout.cols,
                    viewportRows = visibleRows,
                    viewportTopRow = topRow,
                    largeMode = layerConfig.largeGridNumericMode,
                    zoneColOffset = zoneColOffset,
                    zoneRowOffset = zoneRowOffset,
                    horizontal = geo.horizontal,
                    viewportLeftColumn = leftCol
                )
                if (badge.isEmpty()) continue
                statusRect.set(cell.bounds)
                statusRect.offset(viewport.shiftX, viewport.shiftY)
                if (statusRect.bottom < 0f || statusRect.top > height ||
                    statusRect.right < 0f || statusRect.left > width) continue
                val pad = 3f * density
                val bx = if (layerConfig.badgeTopRight) statusRect.right - badgeW - pad else statusRect.left + pad
                val by = statusRect.top + pad
                statusRect.set(bx, by, bx + badgeW, by + badgeH)
                val isFocusedTile = cell.span.tile.id == fid
                badgeBgPaint.color = bStyle.fillColor(badgeAlpha, focused = isFocusedTile)
                canvas.drawRoundRect(statusRect, badgeRad, badgeRad, badgeBgPaint)
                badgeRingPaint.color = bStyle.ringColor(badgeAlpha, focused = isFocusedTile)
                canvas.drawRoundRect(statusRect, badgeRad, badgeRad, badgeRingPaint)
                badgeTextPaint.color = bStyle.textColor(badgeAlpha, focused = isFocusedTile)
                val base = statusRect.centerY() - (badgeTextPaint.ascent() + badgeTextPaint.descent()) * 0.5f
                canvas.drawText(badge, statusRect.centerX(), base, badgeTextPaint)
            }
        }

        if (!hasFocusedFrame || focusedCell == null) return
        val mainColor = FocusFrameRenderer.resolveAccentColor(layerConfig, home.accent, keypadMoveConflict)

        // Resize badge showing W × H cleanly in keypad resize mode
        if (isKeypadResizing) {
            val badgeText = "${keypadResizeW} × ${keypadResizeH}"
            revealTextPaint.typeface = FontManager.current ?: Typeface.DEFAULT_BOLD
            revealTextPaint.textSize = 13f * resources.displayMetrics.scaledDensity
            val tw = revealTextPaint.measureText(badgeText) + 16f * density
            val th = 24f * density
            statusRect.set(cx - tw * 0.5f, cy - th * 0.5f, cx + tw * 0.5f, cy + th * 0.5f)
            revealBgPaint.color = ColorUtils.setAlphaComponent(mainColor, 225)
            canvas.drawRoundRect(statusRect, 6f * density, 6f * density, revealBgPaint)
            revealTextPaint.color = Color.WHITE
            val base = statusRect.centerY() - (revealTextPaint.ascent() + revealTextPaint.descent()) * 0.5f
            canvas.drawText(badgeText, statusRect.centerX(), base, revealTextPaint)
            return
        }

        // 5. Optional Focus Info Reveal (default OFF)
        if (layerConfig.focusInfoReveal && !isKeypadMoving) {
            val label = home.displayLabelForTile(focusedCell.span.tile.id)
            if (label.isNotEmpty()) {
                revealTextPaint.typeface = FontManager.current ?: Typeface.DEFAULT
                revealTextPaint.textSize = 12f * resources.displayMetrics.scaledDensity
                val tw = min(width - 16f * density, revealTextPaint.measureText(label) + 20f * density)
                val th = 22f * density
                val ry = when (layerConfig.focusRevealPlacement) {
                    FocusRevealPlacement.INSIDE_TILE -> tmpCellRect.bottom - th - 4f * density
                    FocusRevealPlacement.BELOW_TILE -> min(height - effectiveBottomInsetPx - th - 4f * density, tmpCellRect.bottom + 3f * density)
                    FocusRevealPlacement.ABOVE_SOFTKEY -> height - effectiveBottomInsetPx - th - 4f * density
                }
                val rx = when (layerConfig.focusRevealPlacement) {
                    FocusRevealPlacement.ABOVE_SOFTKEY -> (width - tw) * 0.5f
                    else -> (cx - tw * 0.5f).coerceIn(4f * density, max(4f * density, width - tw - 4f * density))
                }
                statusRect.set(rx, ry, rx + tw, ry + th)
                revealBgPaint.color = ColorUtils.setAlphaComponent(0xFF111827.toInt(), 216)
                canvas.drawRoundRect(statusRect, 6f * density, 6f * density, revealBgPaint)
                revealTextPaint.color = if (layerConfig.focusTextColor != 0) layerConfig.focusTextColor else Color.WHITE
                val base = statusRect.centerY() - (revealTextPaint.ascent() + revealTextPaint.descent()) * 0.5f
                canvas.drawText(label, statusRect.centerX(), base, revealTextPaint)
            }
        }
    }
    /** Any redraw may move tile content; host widget views follow on the next sync. */
    override fun invalidate() {
        home.widgetsDirty=true
        super.invalidate()
    }
    override fun postInvalidateOnAnimation() {
        home.widgetsDirty=true
        super.postInvalidateOnAnimation()
    }
    private val hold=Runnable {
        holding=true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val cell=active
        entered=true
        if(cell==null) {
            selection=null
            if(model.layout.infinite) home.spaceMenu() else home.settings()
        }
        else if(!home.locked) { select(cell);if(!cell.span.tile.app) home.toast(zes.grh.R.string.z_editmode) }
        else home.toast(zes.grh.R.string.z_locked)
        invalidate()
    }
    // --- edge bounce helpers ------------------------------------------------------------
    private fun readBounceStrength() {
        val enabled = !allOff() && !layerConfig.lowPerfMode && layerConfig.animScrollBounce
        bounceStrength = if(enabled) home.model.number("board.bounce", 60).coerceIn(0, 100) else 0
    }
    private fun bounceLimitY()=density*bounceStrength*1.5f
    private fun bounceLimitX()=density*bounceStrength*.65f
    private fun rubberBand(raw:Float,limit:Float):Float {
        if(raw<=0f || limit<=0f) return 0f
        return limit*(1f-exp(-raw/limit))
    }
    private fun bounceScaleX():Float {
        val limit=bounceLimitX()
        return if(limit<=0f) 1f else 1f+.04f*bounceStrength/100f*(abs(bounceX)/limit).coerceAtMost(1.35f)
    }
    private fun bounceScaleY():Float {
        val limit=bounceLimitY()
        return if(limit<=0f) 1f else 1f+.06f*bounceStrength/100f*(abs(bounceY)/limit).coerceAtMost(1.35f)
    }
    /** Per-axis signed pull. Normal mode always leaves Y untouched. */
    private fun pull(over:Long,limit:Float):Float {
        val raw=over.toFloat()
        return rubberBand(max(0f,abs(raw)-slop),limit)*raw.sign
    }
    private fun startBounceReturn() {
        bounceAnimator?.cancel()
        if(allOff()) { clearBounce(); return }
        if(bounceX==0f && bounceY==0f) { bounceAnimator=null;return }
        bounceFromX=bounceX;bounceFromY=bounceY
        val anim=ValueAnimator.ofFloat(1f,0f)
        anim.duration=320L
        anim.interpolator=bounceEase
        anim.addUpdateListener {
            val p=it.animatedValue as Float
            bounceX=bounceFromX*p;bounceY=bounceFromY*p
            invalidate()
        }
        anim.addListener(object:AnimatorListenerAdapter() {
            override fun onAnimationEnd(a:Animator) {
                if(bounceAnimator===a) {
                    bounceAnimator=null;bounceFromX=0f;bounceFromY=0f;bounceX=0f;bounceY=0f
                    invalidate()
                }
            }
        })
        bounceAnimator=anim
        anim.start()
    }
    private fun clearBounce() {
        bounceAnimator?.cancel()
        bounceAnimator=null
        bounceFromX=0f;bounceFromY=0f;bounceX=0f;bounceY=0f
    }
    private fun clearPress() {
        pressAnimator?.cancel()
        pressAnimator=null
        pressId=null
        pressValue=0f
        pressTarget=0f
    }
    private fun animatePress(target:Float,duration:Long) {
        if(allOff()) { clearPress(); return }
        pressAnimator?.cancel()
        pressTarget=target
        val anim=ValueAnimator.ofFloat(pressValue,target)
        anim.duration=duration
        anim.interpolator=DecelerateInterpolator(1.9f)
        anim.addUpdateListener { pressValue=(it.animatedValue as Float).coerceIn(0f,1f);invalidate() }
        anim.addListener(object:AnimatorListenerAdapter() {
            override fun onAnimationEnd(a:Animator) {
                if(pressAnimator===a) {
                    pressAnimator=null
                    if(pressTarget==0f) { pressId=null;pressValue=0f;invalidate() }
                }
            }
        })
        pressAnimator=anim
        anim.start()
    }
    private fun startPress(id:String) {
        if(allOff()) return
        pressId=id
        animatePress(1f,95L)
    }
    private fun releasePress() {
        if(pressId!=null) animatePress(0f,115L)
    }
    private fun cancelGesture() {
        removeCallbacks(hold); velocity?.recycle(); velocity=null
        active=null; holding=false; moved=false;resizing=false;entered=false
    }
    override fun onDetachedFromWindow() { cancelReturnToTopAnimation();clearBounce();clearPress();cancelGesture(); cancelEditMotion(); settleFrom.clear(); super.onDetachedFromWindow() }
    /** Global all-off switch: stop every board animator and restore resting geometry now. */
    fun stopMotionAnimations() {
        cancelReturnToTopAnimation();clearBounce();clearPress();cancelEditMotion();scroller.abortAnimation();settleFrom.clear()
        invalidate()
    }
    override fun performClick():Boolean { super.performClick(); return true }
    private fun verticalSwipeAllowed(dy:Float) = home.p.getBoolean(if(dy<0) "gesture.swipeDrawer" else "gesture.swipeSettings",true)
    override fun onTouchEvent(e:MotionEvent):Boolean {
        val geo=g ?: return false
        px=e.x; py=e.y
        val dx=px-downX;val dy=py-downY
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A touch during the non-interactive settle finishes it immediately, so the
                // committed layout (and its handle) is what the new gesture hit-tests.
                cancelEditMotion()
                clearPress()
                if(selection!=null) refreshSelectionHandle() else handle.setEmpty()
                cancelGesture()
                editEnabled=home.p.getBoolean("motion.editEnabled",true) && !allOff()
                wasScrolling=!scroller.isFinished || isReturnToTopAnimating
                cancelReturnToTopAnimation()
                scroller.forceFinished(true)
                clearBounce()
                readBounceStrength()
                downX=px; downY=py; origin=offset;originY=offsetY
                active=if(choosingHome) null else drawn.firstOrNull { it.bounds.contains(px-viewport.shiftX,py-viewport.shiftY) }
                val selected=selection
                if(selected!=null && handle.contains(px,py) && allowed.size>1 && !home.locked) {
                    active=drawn.firstOrNull { it.span.tile.id==selected }
                    active?.let { resizing=true;holding=true;resizePrimed=false;resize(it,geo) }
                } else if(selected!=null && active!=null && !home.locked) {
                    holding=true
                } else if(!choosingHome) postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())
                val pressedCell=active
                if(pressedCell!=null && !resizing) {
                    startPress(pressedCell.span.tile.id)
                }
                velocity=VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> {
                if(!moved && (abs(dx)>slop || abs(dy)>slop)) { moved=true;removeCallbacks(hold);clearPress() }
                if(resizing) active?.let { resize(it,geo) }
                if(!holding && !resizing && moved) {
                    // Continuous horizontal flow: only a horizontal-dominant drag pans;
                    // a vertical-dominant drag is left untouched so the Drawer / Control
                    // Center swipe gesture layer can claim it without a scroll conflict.
                    val pan = if(geo.horizontal) abs(dx)>abs(dy)
                        else (geo.layout.infinite || abs(dx)>abs(dy))
                    if(pan) {
                        val raw=origin-dx.roundToLong()
                        val rawY=if(geo.layout.infinite) originY-dy.roundToLong() else 0L
                        moveTo(raw,rawY)
                        // Keep the chooser's frame and live board precisely aligned.
                        bounceX=if(choosingHome) 0f else pull(offset-raw,bounceLimitX())
                        bounceY=if(!choosingHome && geo.layout.infinite) pull(offsetY-rawY,bounceLimitY()) else 0f
                    } else {
                        bounceX=0f
                        bounceY=0f
                    }
                } else if(holding && moved && !resizing && active!=null && editEnabled && !home.locked) syncDragPreview()
            }
            MotionEvent.ACTION_UP -> {
                velocity?.addMovement(e); velocity?.computeCurrentVelocity(1000)
                val cell=active
                var settling=false
                when {
                    choosingHome -> Unit
                    resizing && cell!=null -> {
                        resize(cell,geo)
                        val (w,h)=allowed[choice]
                        val t=cell.span.tile
                        if(editEnabled) {
                            val now=SystemClock.uptimeMillis()
                            val curve=motionCurve()
                            captureScreen(cell,resizeRect,now)
                            t.w=w;t.h=h
                            model.place(t,cell.span.x,cell.span.y)
                            rebuild();goTo(t.id)
                            startSettle(now,settleDuration(),curve)
                            settling=true
                        } else {
                            t.w=w;t.h=h
                            model.place(t,cell.span.x,cell.span.y)
                            rebuild();goTo(t.id)
                        }
                    }
                    holding && cell!=null && entered && !moved && cell.span.tile.app &&
                        !cell.span.tile.id.startsWith("widget/") -> {
                        // Touch long-press uses the same keypad-first context menu as the D-pad path.
                        home.garaho.openTileContextMenu(cell.span, fromDrawer = false)
                    }
                    holding && cell!=null && entered && !moved &&
                        (!cell.span.tile.app || cell.span.tile.id.startsWith("widget/")) -> {
                        finishEdit()
                        home.garaho.openTileContextMenu(cell.span, fromDrawer = false)
                    }
                    holding && home.locked -> Unit
                    holding && cell!=null && moved -> {
                        select(cell)
                        updateDrop(geo,cell)
                        if(editEnabled) {
                            val now=SystemClock.uptimeMillis()
                            val curve=motionCurve()
                            captureScreen(cell,ghost,now)
                            model.place(cell.span.tile,dropX,dropY)
                            rebuild();snap(0f)
                            startSettle(now,settleDuration(),curve)
                            settling=true
                        } else {
                            model.place(cell.span.tile,dropX,dropY)
                            rebuild();snap(0f)
                        }
                    }
                    holding && cell!=null && !entered -> {
                        if(selection==cell.span.tile.id) { finishEdit();home.garaho.openTileContextMenu(cell.span, fromDrawer = false) }
                        else select(cell)
                    }
                    holding -> Unit
                    geo.horizontal && (moved || wasScrolling) && abs(dx)>=abs(dy) -> {
                        val vx=if(abs(dx)>slop) velocity?.xVelocity ?: 0f else 0f
                        snap(vx,0f)
                    }
                    geo.layout.infinite && (moved || wasScrolling) -> {
                        val vx=if(abs(dx)>slop) velocity?.xVelocity ?: 0f else 0f
                        val vy=if(abs(dy)>slop) velocity?.yVelocity ?: 0f else 0f
                        snap(vx,vy)
                    }
                    moved && abs(dy)>max(abs(dx),38*density) -> {
                        // The up/down desktop swipe switches are independent. When the
                        // matching switch is off the gesture is just an ordinary snap and
                        // never opens the drawer or settings.
                        if(verticalSwipeAllowed(dy)) {
                            snap(0f)
                            if (zes.grh.garaho.HomeGesturePolicy.touchGesturesEnabled(home.p)) {
                                // The new gesture layer owns empty-space swipes; a swipe that begins
                                // on a tile must honour the same configured target instead of always
                                // falling back to Settings.
                                if (dy<0) home.drawer()
                                else when (zes.grh.garaho.HomeGesturePolicy.swipeDownAction(home.p)) {
                                    zes.grh.garaho.HomeGesturePolicy.DownAction.CONTROL_CENTER -> home.garaho.openControlCenter()
                                    zes.grh.garaho.HomeGesturePolicy.DownAction.NOTIFICATIONS -> home.notificationShade()
                                    zes.grh.garaho.HomeGesturePolicy.DownAction.SETTINGS -> home.settings()
                                    zes.grh.garaho.HomeGesturePolicy.DownAction.OFF -> Unit
                                }
                            } else if(dy<0) home.drawer() else home.settings()
                        } else {
                            snap(velocity?.xVelocity ?: 0f)
                            // With the settings gesture switched off, a downward pull
                            // falls through to the system notification shade instead.
                            if(dy>0) home.notificationShade()
                        }
                    }
                    moved && !geo.horizontal && downX>width-24*density && dx< -38*density -> { moveTo(origin,0);home.drawer() }
                    moved || wasScrolling -> snap(velocity?.xVelocity ?: 0f)
                    selection!=null -> finishEdit()
                    cell!=null -> {
                        performClick()
                        rect.set(cell.bounds); rect.offset(viewport.shiftX,viewport.shiftY)
                        home.tap(cell.span,rect,(px-rect.left)/rect.width(),(py-rect.top)/rect.height())
                    }
                }
                startBounceReturn()
                releasePress()
                cancelGesture()
                if(!settling) cancelEditMotion()
            }
            MotionEvent.ACTION_CANCEL -> { startBounceReturn();releasePress();cancelGesture();cancelEditMotion();snap(0f) }
        }
        velocity?.addMovement(e)
        invalidate()
        return true
    }
}
