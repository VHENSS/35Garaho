package zes.grh.garaho

import android.content.SharedPreferences

/**
 * Pure-JVM policy for the Home touch-gesture layer and the opt-in "hide the virtual bottom
 * bar on Home while touch gestures are enabled" behaviour.
 *
 * Only Home's empty space is handled by this layer (tiles keep their drag / long-press
 * menus). Every feature has its own switch; all are reachable from the long-press Quick Home
 * menu, and the existing Settings toggles remain honoured:
 *  - `gesture.swipeDrawer`  (existing, default true)  → swipe up opens the app drawer
 *  - `gesture.swipeSettings` (existing, default true) → swipe down gesture switch; when it is
 *    off the legacy fallback (notification shade) is preserved, matching the old Board path
 *  - `gesture.swipeDownTarget` (new, default "cc")    → cc / notifications / settings / off
 *  - `gesture.longPressMenu` (new, default true)      → long-press empty space = Quick Home
 *  - `gesture.doubleTap` (new, default "none")        → none / lock / settings
 *  - `softkey.hideOnHomeTouch` (new, default false)   → hide the app-drawn bar on Home only
 */
object HomeGesturePolicy {
    const val KEY_TOUCH_GESTURES = "gesture.homeTouch"
    const val KEY_SWIPE_DRAWER = "gesture.swipeDrawer"
    const val KEY_SWIPE_DOWN_ENABLED = "gesture.swipeSettings"
    const val KEY_SWIPE_DOWN_TARGET = "gesture.swipeDownTarget"
    const val KEY_LONG_PRESS_MENU = "gesture.longPressMenu"
    const val KEY_DOUBLE_TAP = "gesture.doubleTap"
    const val KEY_HIDE_BAR_ON_HOME = "gesture.hideBarOnHomeTouch"

    const val DOWN_CONTROL_CENTER = "cc"
    const val DOWN_NOTIFICATIONS = "notifications"
    const val DOWN_SETTINGS = "settings"
    const val DOWN_OFF = "off"

    const val DOUBLE_NONE = "none"
    const val DOUBLE_LOCK = "lock"
    const val DOUBLE_SETTINGS = "settings"

    enum class DownAction { CONTROL_CENTER, NOTIFICATIONS, SETTINGS, OFF }
    enum class DoubleTapAction { NONE, LOCK, SETTINGS }
    enum class SwipeIntent { DRAWER, DOWN, CONSUME_ONLY }

    /** Master switch for the new gesture layer (default ON; does not disable the legacy prefs). */
    fun touchGesturesEnabled(p: SharedPreferences): Boolean = p.getBoolean(KEY_TOUCH_GESTURES, true)

    fun swipeUpEnabled(p: SharedPreferences): Boolean =
        touchGesturesEnabled(p) && p.getBoolean(KEY_SWIPE_DRAWER, true)

    /**
     * Effective swipe-down action. The legacy `gesture.swipeSettings=false` path keeps its
     * old behaviour (downward pull opens the notification shade) instead of silently dying.
     */
    fun swipeDownAction(p: SharedPreferences): DownAction {
        if (!touchGesturesEnabled(p)) return DownAction.OFF
        if (!p.getBoolean(KEY_SWIPE_DOWN_ENABLED, true)) return DownAction.NOTIFICATIONS
        return when (p.getString(KEY_SWIPE_DOWN_TARGET, DOWN_CONTROL_CENTER)) {
            DOWN_NOTIFICATIONS -> DownAction.NOTIFICATIONS
            DOWN_SETTINGS -> DownAction.SETTINGS
            DOWN_OFF -> DownAction.OFF
            else -> DownAction.CONTROL_CENTER
        }
    }

    fun longPressQuickMenuEnabled(p: SharedPreferences): Boolean =
        touchGesturesEnabled(p) && p.getBoolean(KEY_LONG_PRESS_MENU, true)

    fun doubleTapAction(p: SharedPreferences): DoubleTapAction {
        if (!touchGesturesEnabled(p)) return DoubleTapAction.NONE
        return when (p.getString(KEY_DOUBLE_TAP, DOUBLE_NONE)) {
            DOUBLE_LOCK -> DoubleTapAction.LOCK
            DOUBLE_SETTINGS -> DoubleTapAction.SETTINGS
            else -> DoubleTapAction.NONE
        }
    }

    /**
     * The bar may only be hidden on Home when a touchscreen exists AND touch gestures are on;
     * dialogs, editors and drawers keep their own controls. Default is opt-in (false).
     */
    fun shouldHideBarOnHome(p: SharedPreferences, touchDevice: Boolean): Boolean =
        touchDevice && touchGesturesEnabled(p) && p.getBoolean(KEY_HIDE_BAR_ON_HOME, false)

    /**
     * Axis-dominant vertical swipes must still win in horizontallly paged / infinite-paged
     * mode. Only the legacy free 2D "infinite space" keeps its documented panning gesture.
     */
    fun allowsVerticalSwipeOverride(infinite: Boolean, paged: Boolean): Boolean =
        !infinite || paged

    /** Resolves which swipe (if any) an empty-area gesture should trigger. */
    fun resolveSwipe(p: SharedPreferences, dx: Float, dy: Float, minDistancePx: Float): SwipeIntent? {
        if (!touchGesturesEnabled(p)) return null
        if (kotlin.math.abs(dy) <= kotlin.math.abs(dx) || kotlin.math.abs(dy) <= minDistancePx) return null
        if (dy < 0f) return if (swipeUpEnabled(p)) SwipeIntent.DRAWER else null
        return when (swipeDownAction(p)) {
            DownAction.CONTROL_CENTER, DownAction.NOTIFICATIONS, DownAction.SETTINGS -> SwipeIntent.DOWN
            DownAction.OFF -> SwipeIntent.CONSUME_ONLY
        }
    }

    /** Cycles the store's swipe-down target (Quick Home gesture menu); legacy switch is re-enabled. */
    fun cycleSwipeDownTarget(p: SharedPreferences): DownAction {
        val next = when (swipeDownAction(p)) {
            DownAction.CONTROL_CENTER -> DownAction.NOTIFICATIONS
            DownAction.NOTIFICATIONS -> DownAction.SETTINGS
            DownAction.SETTINGS -> DownAction.OFF
            DownAction.OFF -> DownAction.CONTROL_CENTER
        }
        p.edit()
            .putBoolean(KEY_SWIPE_DOWN_ENABLED, true)
            .putString(
                KEY_SWIPE_DOWN_TARGET,
                when (next) {
                    DownAction.CONTROL_CENTER -> DOWN_CONTROL_CENTER
                    DownAction.NOTIFICATIONS -> DOWN_NOTIFICATIONS
                    DownAction.SETTINGS -> DOWN_SETTINGS
                    DownAction.OFF -> DOWN_OFF
                }
            )
            .apply()
        return next
    }

    /** Cycles double-tap action: none → lock → settings → none. */
    fun cycleDoubleTapAction(p: SharedPreferences): DoubleTapAction {
        val next = when (doubleTapAction(p)) {
            DoubleTapAction.NONE -> DoubleTapAction.LOCK
            DoubleTapAction.LOCK -> DoubleTapAction.SETTINGS
            DoubleTapAction.SETTINGS -> DoubleTapAction.NONE
        }
        p.edit().putString(
            KEY_DOUBLE_TAP,
            when (next) {
                DoubleTapAction.NONE -> DOUBLE_NONE
                DoubleTapAction.LOCK -> DOUBLE_LOCK
                DoubleTapAction.SETTINGS -> DOUBLE_SETTINGS
            }
        ).apply()
        return next
    }
}
