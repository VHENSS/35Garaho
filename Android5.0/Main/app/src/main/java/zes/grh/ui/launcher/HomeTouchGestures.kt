package zes.grh.ui.launcher

import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import zes.grh.garaho.GarahoHomeCoordinator
import zes.grh.garaho.HomeGesturePolicy
import kotlin.math.abs

/**
 * Home empty-space touch gestures layered ABOVE the Board's own touch handling.
 *
 * - Swipe up   → app drawer       (existing `gesture.swipeDrawer` switch)
 * - Swipe down → Control Center / notifications / settings / off (`gesture.swipeDownTarget`,
 *                 legacy `gesture.swipeSettings` fallback preserved)
 * - Long-press empty space → Quick Home menu (Edit / Add Widget / Wallpaper / Settings)
 * - Double-tap empty space → off / lock / settings (opt-in)
 *
 * Tiles are never claimed: a touch that starts on a tile passes straight through to the Board
 * (drag, long-press, selection). The bar itself is excluded as well. For ordinary layouts the
 * Board sees the whole gesture and only a completed vertical swipe is cancelled + dispatched;
 * in horizontally paged infinite space (`infinite && paged`) a clearly vertical drag cancels
 * the Board pan early and snaps back, so horizontal paging can never steal a vertical gesture.
 * The legacy free 2D "infinite space" keeps its documented panning behaviour untouched.
 */
internal class HomeTouchGestures(
    private val home: Home,
    private val coordinator: GarahoHomeCoordinator,
    private val cancelChildTouch: (MotionEvent) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = home.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(home).scaledTouchSlop.toFloat()
    private val longPressDelayMs = (ViewConfiguration.getLongPressTimeout().toLong() - 70L).coerceAtLeast(260L)
    private val swipeMinPx = 38f * density
    private val doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val doubleTapSlop = 48f * density

    private var tracking = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var moved = false
    private var swallowed = false
    private var infinitePaged = false
    private var horizontalHome = false

    private var hasPendingTap = false
    private var pendingTapUpAt = 0L
    private var pendingTapX = 0f
    private var pendingTapY = 0f

    private var emptyRect = RectF()

    private val longPress = Runnable { fireLongPress() }
    private val clearPendingTap = Runnable { hasPendingTap = false }

    /** Called from Home.dispatchTouchEvent before super. Returns true when the event is consumed. */
    fun onTouch(event: MotionEvent): Boolean {
        if (swallowed) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                resetGesture()
            }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && tracking) {
            // A second finger cancels the candidate gesture; the Board keeps its own handling.
            resetGesture()
            return false
        }
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP -> onUp(event)
            MotionEvent.ACTION_CANCEL -> { resetGesture(); false }
            else -> false
        }
    }

    private fun onDown(event: MotionEvent): Boolean {
        resetGesture()
        if (!canStart()) return false
        if (event.pointerCount > 1) return false
        if (!isEmptyAt(event.x, event.y)) return false
        if (!HomeGesturePolicy.touchGesturesEnabled(home.p)) return false

        tracking = true
        downX = event.x
        downY = event.y
        downTime = SystemClock.uptimeMillis()
        moved = false
        swallowed = false
        infinitePaged = home.model.layout.infinite && home.p.getBoolean("paged", false)
        // 无限向右 Home: a vertical-dominant drag must still open Drawer / Control Center,
        // so claim it early exactly like the existing infinite-paged override.
        horizontalHome = home.model.layout.horizontalFlow

        if (hasPendingTap) {
            val far = abs(event.x - pendingTapX) > doubleTapSlop || abs(event.y - pendingTapY) > doubleTapSlop
            if (far || SystemClock.uptimeMillis() - pendingTapUpAt > doubleTapTimeoutMs) clearPendingTapNow()
        }
        if (HomeGesturePolicy.longPressQuickMenuEnabled(home.p)) {
            handler.postDelayed(longPress, longPressDelayMs)
        }
        // Let the Board receive ACTION_DOWN so its own tracking stays consistent; we only
        // intercept once a gesture is recognised (or cancel the child on long-press).
        return false
    }

    private fun onMove(event: MotionEvent): Boolean {
        if (!tracking) return false
        val dx = event.x - downX
        val dy = event.y - downY
        if (!moved && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
            moved = true
            handler.removeCallbacks(longPress)
        }
        if (!moved) return false

        // Horizontal-infinite (paged or fixed-rows rightward) mode: a clearly vertical drag
        // wins over the Board's horizontal pan and is dispatched without a conflict.
        if ((infinitePaged || horizontalHome) && HomeGesturePolicy.allowsVerticalSwipeOverride(infinite = true, paged = true) &&
            abs(dy) > swipeMinPx && abs(dy) > abs(dx)
        ) {
            val intent = HomeGesturePolicy.resolveSwipe(home.p, dx, dy, swipeMinPx)
            if (intent != null) {
                swallowed = true
                handler.removeCallbacks(longPress)
                cancelChildren(event)
                performSwipe(intent)
                return true
            }
        }
        return false
    }

    private fun onUp(event: MotionEvent): Boolean {
        if (!tracking) return false
        handler.removeCallbacks(longPress)
        val dx = event.x - downX
        val dy = event.y - downY
        val wasMoved = moved

        if (wasMoved && HomeGesturePolicy.resolveSwipe(home.p, dx, dy, swipeMinPx) != null) {
            val legacyInfinite = home.model.layout.infinite && !home.p.getBoolean("paged", false)
            if (!legacyInfinite) {
                // The Board saw the whole gesture but has not committed a swipe action yet.
                cancelChildren(event)
                performSwipe(HomeGesturePolicy.resolveSwipe(home.p, dx, dy, swipeMinPx)!!)
                resetGesture()
                return true
            }
        }

        if (!wasMoved && event.actionMasked == MotionEvent.ACTION_UP) {
            val action = HomeGesturePolicy.doubleTapAction(home.p)
            val now = SystemClock.uptimeMillis()
            if (action != HomeGesturePolicy.DoubleTapAction.NONE && now - downTime < longPressDelayMs) {
                if (hasPendingTap && now - pendingTapUpAt <= doubleTapTimeoutMs &&
                    abs(event.x - pendingTapX) <= doubleTapSlop &&
                    abs(event.y - pendingTapY) <= doubleTapSlop
                ) {
                    clearPendingTapNow()
                    cancelChildren(event)
                    performDoubleTap(action)
                    resetGesture()
                    return true
                }
                hasPendingTap = true
                pendingTapUpAt = now
                pendingTapX = event.x
                pendingTapY = event.y
                handler.removeCallbacks(clearPendingTap)
                handler.postDelayed(clearPendingTap, doubleTapTimeoutMs + 40L)
            }
        }
        resetGesture()
        return false
    }

    private fun fireLongPress() {
        if (!tracking || moved) return
        if (!HomeGesturePolicy.longPressQuickMenuEnabled(home.p)) return
        if (!canStart() || !isEmptyAt(downX, downY)) return
        swallowed = true
        clearPendingTapNow()
        home.board.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, downX, downY, 0)
        cancelChildTouch(cancel)
        cancel.recycle()
        coordinator.openQuickHomeMenu()
    }

    private fun performSwipe(intent: HomeGesturePolicy.SwipeIntent) {
        when (intent) {
            HomeGesturePolicy.SwipeIntent.DRAWER -> coordinator.openGarahoDrawer()
            HomeGesturePolicy.SwipeIntent.DOWN -> when (HomeGesturePolicy.swipeDownAction(home.p)) {
                HomeGesturePolicy.DownAction.CONTROL_CENTER -> coordinator.openControlCenter()
                HomeGesturePolicy.DownAction.NOTIFICATIONS -> coordinator.expandSystemNotifications()
                HomeGesturePolicy.DownAction.SETTINGS -> coordinator.openGarahoSettings()
                HomeGesturePolicy.DownAction.OFF -> Unit
            }
            HomeGesturePolicy.SwipeIntent.CONSUME_ONLY -> Unit
        }
        coordinator.syncSoftkeys()
    }

    private fun performDoubleTap(action: HomeGesturePolicy.DoubleTapAction) {
        when (action) {
            HomeGesturePolicy.DoubleTapAction.LOCK -> home.showLockScreen()
            HomeGesturePolicy.DoubleTapAction.SETTINGS -> coordinator.openGarahoSettings()
            HomeGesturePolicy.DoubleTapAction.NONE -> Unit
        }
        coordinator.syncSoftkeys()
    }

    private fun cancelChildren(source: MotionEvent) {
        val cancel = MotionEvent.obtain(source)
        cancel.action = MotionEvent.ACTION_CANCEL
        cancelChildTouch(cancel)
        cancel.recycle()
    }

    /** Home empty space only: tiles, status-bar strip and the visible softkey bar are excluded. */
    private fun isEmptyAt(x: Float, y: Float): Boolean {
        val b = home.board
        if (b.width <= 0 || b.height <= 0) return false
        if (y < b.statusBarTopInsetPx) return false
        val bar = coordinator.softkeyBar
        if (bar.visibility == View.VISIBLE && bar.height > 0 && y >= bar.top) return false
        val spans = home.model.layout.spans
        for (span in spans) {
            val r = b.visibleRect(span.tile.id) ?: continue
            emptyRect.set(r)
            if (emptyRect.contains(x, y)) return false
        }
        return true
    }

    private fun canStart(): Boolean {
        if (home.isFinishing || home.isDestroyed) return false
        val b = home.board
        if (b.isEditing || b.isSelectionState || b.isKeypadMoving || b.isKeypadResizing) return false
        if (home.isDrawerOpen() || coordinator.isGarahoDrawerOpen()) return false
        if (coordinator.isHomeOverlayActive()) return false
        if (home.isLockShowing()) return false
        if (home.motion.isTransitioning) return false
        if (coordinator.keyController.twoLayerGroup != 0) return false
        return true
    }

    private fun clearPendingTapNow() {
        hasPendingTap = false
        handler.removeCallbacks(clearPendingTap)
    }

    private fun resetGesture() {
        handler.removeCallbacks(longPress)
        tracking = false
        moved = false
        swallowed = false
        infinitePaged = false
        horizontalHome = false
    }

    /** Called from Home.onPause/onDestroy: drops pending timers and clears any pending tap state. */
    fun cancel() {
        handler.removeCallbacks(longPress)
        handler.removeCallbacks(clearPendingTap)
        resetGesture()
        hasPendingTap = false
    }
}
