package zes.grh.core.anim

import android.content.SharedPreferences
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator

/**
 * Small, reusable motion helpers. Every helper checks the single `motion.allOff`
 * master switch first, so older per-feature switches keep their values while a slow
 * device can make feedback and transitions instantaneous everywhere.
 */
object Fx {
    const val ALL_OFF = "motion.allOff"
    private val ease = DecelerateInterpolator(1.8f)
    private val pressEase = DecelerateInterpolator()

    fun enabled(prefs: SharedPreferences?): Boolean = prefs?.getBoolean(ALL_OFF, false) != true

    /**
     * Subtle touch-down compression for rows, chips, buttons and switches. The listener
     * always returns false so the view's own click, long-press, ripple and scrolling are
     * untouched. When all animations are off the scale is reset immediately.
     */
    fun press(view: View, prefs: SharedPreferences?, scale: Float = .97f) {
        view.setOnTouchListener { v, e ->
            if (!enabled(prefs)) {
                v.animate().cancel(); v.scaleX = 1f; v.scaleY = 1f
                return@setOnTouchListener false
            }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate().scaleX(scale).scaleY(scale).setDuration(80L).setInterpolator(pressEase).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(130L).setInterpolator(pressEase).start()
                }
            }
            false
        }
    }

    /** Gentle fade/scale for a sheet or panel root. Skipped entirely when allOff is on. */
    fun enter(view: View, prefs: SharedPreferences?, fromScale: Float = .985f,
              duration: Long = 180L, translationY: Float = 0f) {
        if (!enabled(prefs)) {
            view.animate().cancel(); view.alpha = 1f; view.scaleX = 1f; view.scaleY = 1f
            view.translationY = 0f
            return
        }
        view.animate().cancel()
        view.alpha = 0f
        view.scaleX = fromScale; view.scaleY = fromScale
        if (translationY != 0f) view.translationY = translationY
        view.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
            .setDuration(duration).setInterpolator(ease).start()
    }

    /** Cancel any press animations in a subtree and restore their resting scale. */
    fun cancelAll(root: View) {
        root.animate().cancel()
        root.scaleX = 1f; root.scaleY = 1f
        if (root is ViewGroup) for (i in 0 until root.childCount) cancelAll(root.getChildAt(i))
    }
}
