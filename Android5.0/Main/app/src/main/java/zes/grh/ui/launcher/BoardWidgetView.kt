package zes.grh.ui.launcher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Outline
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.AdapterViewAnimator
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import zes.grh.R
import kotlin.math.abs
import kotlin.math.min

/**
 * AppWidgetHost that inflates [BoardWidgetView] instances, so every hosted widget
 * stays registered in the host's view map and keeps receiving AppWidget updates
 * (clock ticks, refreshed content) for as long as its tile exists.
 *
 * Views are always built with [viewContext]: Android 5.x `createView` ignores its context
 * argument and passes the host's Activity, whose AppCompat inflater would turn RemoteViews'
 * ImageView/TextView into AppCompat subclasses that RemoteViews refuses to drive.
 */
class BoardWidgetHost(context: Context, hostId: Int, private val viewContext: () -> Context) :
    AppWidgetHost(context, hostId) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        info: AppWidgetProviderInfo?
    ): AppWidgetHostView = BoardWidgetView(viewContext())
}

/**
 * Interactive AppWidgetHostView. Normal taps, scrolling and button clicks inside the
 * widget reach the widget itself; a long-press (without moving) hands the gesture to
 * the Board so the tile can be dragged, resized, reconfigured or removed like any tile.
 */
class BoardWidgetView(context: Context) : AppWidgetHostView(context) {
    /** Pixel size last committed with [updateAppWidgetSize]; used to defer re-renders. */
    var appliedW = 0
    var appliedH = 0
    var appliedRadius = -1f
    var tileId: String? = null
    var widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    /** True while keypad D-pad focus has entered this third-party AppWidget. */
    var keypadFocusActive: Boolean = false
        private set

    fun enterKeypadFocus(): Boolean {
        keypadFocusActive = true
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        isFocusable = true
        isFocusableInTouchMode = false
        val first = findFirstClickableChild(this)
        if (first != null) {
            first.isFocusable = true
            first.requestFocus()
        } else {
            requestFocus()
        }
        invalidate()
        return true
    }

    fun exitKeypadFocus() {
        keypadFocusActive = false
        clearFocus()
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        isFocusable = false
        invalidate()
    }

    fun handleKeypadEvent(event: android.view.KeyEvent): Boolean {
        if (!keypadFocusActive) return false
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK || event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) exitKeypadFocus()
            return true
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER)) {
            val focused = findFocus() ?: findFirstClickableChild(this)
            if (focused != null && focused !== this) {
                focused.performClick()
                return true
            }
        }
        return dispatchKeyEvent(event)
    }

    private fun findFirstClickableChild(root: View): View? {
        if (root !== this && root.visibility == View.VISIBLE && (root.isClickable || root.isFocusable)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findFirstClickableChild(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val boardLoc = IntArray(2)
    private var downX = 0f
    private var downY = 0f
    private var longPending = false
    private var dragging = false
    private var forwardEdit = false
    private var scrollingBoard = false
    private var cornerRadiusPx = 0f
    private var board: zes.grh.core.grid.Board? = null
    private var home: Home? = null

    private val roundOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val w = view.width
            val h = view.height
            if (w <= 0 || h <= 0) {
                outline.setEmpty()
                return
            }
            val r = min(cornerRadiusPx, min(w, h) * 0.5f).coerceAtLeast(0f)
            outline.setRoundRect(0, 0, w, h, r)
        }
    }

    init {
        isClickable = false
        clipChildren = true
        clipToPadding = true
    }

    /** Bind the launcher surfaces once the view is attached. */
    fun attach(home: Home, board: zes.grh.core.grid.Board) {
        this.home = home
        this.board = board
    }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        widgetId = appWidgetId
        super.setAppWidget(appWidgetId, info)
        // Strip legacy API-14 default widget padding so widgets align cleanly with the tile grid.
        setPadding(0, 0, 0, 0)
    }

    override fun updateAppWidget(remoteViews: android.widget.RemoteViews?) {
        super.updateAppWidget(remoteViews)
        if (width > 0 && height > 0) {
            post {
                if (width > 0 && height > 0) {
                    measure(
                        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
                    )
                    layout(left, top, right, bottom)
                    requestLayout()
                }
            }
        }
    }

    override fun addView(child: View?, index: Int, params: ViewGroup.LayoutParams?) {
        super.addView(child, index, params)
        if (child != null && width > 0 && height > 0) {
            child.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
            child.layout(0, 0, width, height)
        }
    }

    /** Clip the hosted widget cleanly to the launcher's tile corner radius via GPU outline. */
    fun applyCornerRadius(radiusPx: Float) {
        val clamped = radiusPx.coerceAtLeast(0f)
        if (abs(clamped - appliedRadius) < 0.5f) return
        appliedRadius = clamped
        cornerRadiusPx = clamped
        if (clamped > 0.5f) {
            outlineProvider = roundOutline
            clipToOutline = true
            invalidateOutline()
        } else {
            clipToOutline = false
            outlineProvider = ViewOutlineProvider.BACKGROUND
        }
    }

    override fun getErrorView(): View = TextView(context).apply {
        setText(R.string.widget_host_failed)
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        val ink = home?.ink ?: 0xff555555.toInt()
        setTextColor(ink)
        val pad = (8f * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    private fun forwardToBoard(ev: MotionEvent) {
        val b = board ?: return
        b.getLocationOnScreen(boardLoc)
        val mapped = MotionEvent.obtain(ev)
        try {
            mapped.setLocation(ev.rawX - boardLoc[0], ev.rawY - boardLoc[1])
            b.onTouchEvent(mapped)
        } finally {
            mapped.recycle()
        }
    }

    private fun forwardSyntheticDown(ev: MotionEvent) {
        val b = board ?: return
        b.getLocationOnScreen(boardLoc)
        val down = MotionEvent.obtain(
            ev.downTime, ev.downTime, MotionEvent.ACTION_DOWN,
            downX - boardLoc[0], downY - boardLoc[1], 0
        )
        try {
            b.onTouchEvent(down)
        } finally {
            down.recycle()
        }
    }

    /** True when any visible descendant under (x, y) can scroll horizontally in [direction]. */
    private fun canChildScrollHorizontally(view: View, x: Float, y: Float, direction: Int): Boolean {
        if (view !== this) {
            if (view is HorizontalScrollView || view.canScrollHorizontally(direction)) return true
        }
        if (view is ViewGroup) {
            val sx = x + view.scrollX
            val sy = y + view.scrollY
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i)
                if (child.visibility != VISIBLE) continue
                val tx = child.translationX
                val ty = child.translationY
                if (sx >= child.left + tx && sx < child.right + tx &&
                    sy >= child.top + ty && sy < child.bottom + ty &&
                    canChildScrollHorizontally(child, sx - child.left - tx, sy - child.top - ty, direction)
                ) return true
            }
        }
        return false
    }

    /** True when any visible descendant under (x, y) is a vertically scrollable widget container. */
    private fun hasVerticalScrollableChild(view: View, x: Float, y: Float, direction: Int): Boolean {
        if (view !== this) {
            if (view is AbsListView || view is ScrollView || view is AdapterViewAnimator ||
                view.canScrollVertically(direction)
            ) return true
        }
        if (view is ViewGroup) {
            val sx = x + view.scrollX
            val sy = y + view.scrollY
            for (i in view.childCount - 1 downTo 0) {
                val child = view.getChildAt(i)
                if (child.visibility != VISIBLE) continue
                val tx = child.translationX
                val ty = child.translationY
                if (sx >= child.left + tx && sx < child.right + tx &&
                    sy >= child.top + ty && sy < child.bottom + ty &&
                    hasVerticalScrollableChild(child, sx - child.left - tx, sy - child.top - ty, direction)
                ) return true
            }
        }
        return false
    }

    private val longPress = Runnable {
        longPending = false
        val h = home ?: return@Runnable
        if (h.locked) return@Runnable
        val b = board ?: return@Runnable
        val id = tileId ?: return@Runnable
        dragging = true
        scrollingBoard = false
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        b.getLocationOnScreen(boardLoc)
        b.beginExternalDrag(id, downX - boardLoc[0], downY - boardLoc[1])
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        longPending = false
        dragging = false
        forwardEdit = false
        scrollingBoard = false
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val b = board
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                scrollingBoard = false
                forwardEdit = b?.isEditing == true
                if (forwardEdit) {
                    removeCallbacks(longPress)
                    longPending = false
                    return true
                }
                longPending = true
                removeCallbacks(longPress)
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging || forwardEdit || scrollingBoard) return true
                val dx = ev.rawX - downX
                val dy = ev.rawY - downY
                if (abs(dx) > slop || abs(dy) > slop) {
                    removeCallbacks(longPress)
                    longPending = false
                    // Let horizontal desktop page swipes (and 2D pans in Infinite Space when no
                    // scrollable list/stack sits under the finger) glide smoothly over clickable widgets.
                    val horizSwipe = abs(dx) > slop && abs(dx) > abs(dy) * 1.15f &&
                        !canChildScrollHorizontally(this, ev.x, ev.y, if (dx > 0f) -1 else 1)
                    val spaceVertSwipe = home?.model?.layout?.infinite == true &&
                        abs(dy) > slop && abs(dy) >= abs(dx) &&
                        !hasVerticalScrollableChild(this, ev.x, ev.y, if (dy > 0f) -1 else 1)
                    if (horizSwipe || spaceVertSwipe) {
                        scrollingBoard = true
                        forwardSyntheticDown(ev)
                        forwardToBoard(ev)
                        return true
                    }
                }
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                longPending = false
                if (dragging || scrollingBoard) {
                    // Android ViewGroup.dispatchTouchEvent does not deliver the intercepting
                    // ACTION_UP to this.onTouchEvent when transitioning from child target to self.
                    // Forward it directly so Board cleanly finishes the long-press or scroll snap.
                    forwardToBoard(ev)
                    dragging = false
                    scrollingBoard = false
                    return true
                }
                return forwardEdit
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (dragging || forwardEdit || scrollingBoard) {
            forwardToBoard(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                dragging = false
                forwardEdit = false
                scrollingBoard = false
            }
            return true
        }
        // No widget child consumed ACTION_DOWN: cancel our pending long-press so touch falls
        // cleanly through to Board without a stray duplicate long-press firing mid-scroll.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            removeCallbacks(longPress)
            longPending = false
        }
        return super.onTouchEvent(ev)
    }
}
