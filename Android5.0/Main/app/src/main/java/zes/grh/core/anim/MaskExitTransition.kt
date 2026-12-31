package zes.grh.core.anim

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator

/**
 * Configurable "mask exit" reveal for the app-launch mask on KYF42.
 * Path A: a non-focusable, non-touchable system overlay (needs "display over other apps")
 * dissolves or slide-feathers away over the real app window.
 * Path B: without that permission, ActivityOptions custom animations give the same family
 * of fade / directional slide transitions without any system overlay.
 * Global all-off, low-performance mode and disabled masks always skip the transition.
 */
enum class MaskExitStyle(val id: Int) {
    NONE(0), FADE_OUT(1), SLIDE_FADE_TOP(2), SLIDE_FADE_BOTTOM(3),
    SLIDE_FADE_LEFT(4), SLIDE_FADE_RIGHT(5);

    companion object {
        fun fromId(id: Int): MaskExitStyle = values().firstOrNull { it.id == id } ?: NONE
        val options: List<MaskExitStyle> = values().toList()
    }
}

internal object MaskExitPolicy {
    const val KEY_STYLE = "motion.maskExitStyle"
    const val KEY_DURATION = "motion.maskExitDuration"
    const val DEFAULT_STYLE = 0 // NONE (opt-in)
    const val DEFAULT_DURATION = 220
    const val MIN_DURATION = 80
    const val MAX_DURATION = 800
    const val STEP_DURATION = 20
    const val HARD_FAILSAFE_MS = 2000L

    enum class Route { OVERLAY, FALLBACK_ANIMATION, INSTANT }

    fun style(prefs: SharedPreferences): MaskExitStyle =
        MaskExitStyle.fromId(prefs.getInt(KEY_STYLE, DEFAULT_STYLE).let {
            if (it in 0..5) it else DEFAULT_STYLE
        })

    fun duration(prefs: SharedPreferences): Int =
        prefs.getInt(KEY_DURATION, DEFAULT_DURATION).coerceIn(MIN_DURATION, MAX_DURATION)

    fun setStyle(prefs: SharedPreferences, style: MaskExitStyle) {
        prefs.edit().putInt(KEY_STYLE, style.id).apply()
    }

    fun setDuration(prefs: SharedPreferences, ms: Int) {
        prefs.edit().putInt(KEY_DURATION, ms.coerceIn(MIN_DURATION, MAX_DURATION)).apply()
    }

    /** Mask disabled (open + close both off), global all-off, or low-performance → no transition. */
    fun shouldAnimate(prefs: SharedPreferences): Boolean {
        if (NativeMotionPolicy.isNativeOpen(prefs)) return false
        if (prefs.getBoolean("motion.allOff", false) || prefs.getBoolean("perf.lowSpecMode", false)) return false
        if (style(prefs) == MaskExitStyle.NONE) return false
        if (duration(prefs) <= 0) return false
        // Read the user-facing switches directly (the launcher may force masks for its own
        // visual pipeline; the optional reveal transition must still be skippable).
        val openMask = when {
            prefs.contains("motion.openMaskEnabled") -> prefs.getBoolean("motion.openMaskEnabled", true)
            prefs.contains("motion.maskEnabled") -> prefs.getBoolean("motion.maskEnabled", true)
            else -> prefs.getBoolean("motion.overlay", true)
        }
        val closeMask = when {
            prefs.contains("motion.closeMaskEnabled") -> prefs.getBoolean("motion.closeMaskEnabled", false)
            prefs.contains("motion.maskEnabled") -> prefs.getBoolean("motion.maskEnabled", true)
            else -> prefs.getBoolean("motion.closeOverlay", false)
        }
        val maskOn = openMask || closeMask
        return maskOn
    }

    fun route(prefs: SharedPreferences, overlayGranted: Boolean): Route = when {
        !shouldAnimate(prefs) -> Route.INSTANT
        overlayGranted -> Route.OVERLAY
        else -> Route.FALLBACK_ANIMATION
    }

    fun exitAnimRes(style: MaskExitStyle): Int = when (style) {
        MaskExitStyle.NONE, MaskExitStyle.FADE_OUT -> zes.grh.R.anim.mask_fade_out
        MaskExitStyle.SLIDE_FADE_TOP -> zes.grh.R.anim.mask_slide_up_out
        MaskExitStyle.SLIDE_FADE_BOTTOM -> zes.grh.R.anim.mask_slide_down_out
        MaskExitStyle.SLIDE_FADE_LEFT -> zes.grh.R.anim.mask_slide_left_out
        MaskExitStyle.SLIDE_FADE_RIGHT -> zes.grh.R.anim.mask_slide_right_out
    }
}

internal object MaskExitController {
    private val main = Handler(Looper.getMainLooper())
    private var overlay: View? = null
    private var owner: WindowManager? = null
    private var failsafe: Runnable? = null
    private var endRunnable: Runnable? = null

    fun overlayGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 23) Settings.canDrawOverlays(context) else true

    /** Launch options: fallback custom-animation bundle only when Path B is active. */
    fun launchOptions(activity: Activity, prefs: SharedPreferences, base: android.os.Bundle?): android.os.Bundle? {
        if (MaskExitPolicy.route(prefs, overlayGranted(activity)) != MaskExitPolicy.Route.FALLBACK_ANIMATION)
            return base
        return runCatching {
            android.app.ActivityOptions.makeCustomAnimation(
                activity,
                zes.grh.R.anim.nonhome_fade_in,
                MaskExitPolicy.exitAnimRes(MaskExitPolicy.style(prefs))
            ).toBundle()
        }.getOrDefault(base)
    }

    /** Call immediately after startMainActivity succeeded. Only Path A adds a system overlay. */
    fun afterLaunched(activity: Activity, prefs: SharedPreferences, maskColor: Int) {
        val route = MaskExitPolicy.route(prefs, overlayGranted(activity))
        if (route != MaskExitPolicy.Route.OVERLAY) return
        playOverlay(activity, prefs, maskColor)
    }

    private fun playOverlay(activity: Activity, prefs: SharedPreferences, maskColor: Int) {
        cancel()
        val style = MaskExitPolicy.style(prefs)
        if (style == MaskExitStyle.NONE) return
        val duration = MaskExitPolicy.duration(prefs).toLong()
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        val view = MaskRevealView(activity, maskColor, style)
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        if (runCatching { wm.addView(view, params) }.isFailure) return
        overlay = view; owner = wm

        val cleanup = Runnable { removeOverlay() }
        endRunnable = cleanup
        val start = Runnable {
            if (overlay !== view || !view.isAttachedToWindow) { removeOverlay(); return@Runnable }
            val w = view.width.coerceAtLeast(1).toFloat()
            val h = view.height.coerceAtLeast(1).toFloat()
            val anim = view.animate().setDuration(duration).setInterpolator(AccelerateInterpolator(1.15f))
            when (style) {
                MaskExitStyle.FADE_OUT -> anim.alpha(0f)
                MaskExitStyle.SLIDE_FADE_TOP -> anim.translationY(-h).alpha(0f)
                MaskExitStyle.SLIDE_FADE_BOTTOM -> anim.translationY(h).alpha(0f)
                MaskExitStyle.SLIDE_FADE_LEFT -> anim.translationX(-w).alpha(0f)
                MaskExitStyle.SLIDE_FADE_RIGHT -> anim.translationX(w).alpha(0f)
                MaskExitStyle.NONE -> { removeOverlay(); return@Runnable }
            }
            anim.withEndAction(cleanup).start()
        }
        // Let the target window draw its first frame under the mask, then reveal it.
        main.postDelayed(start, 90L)
        val hard = Runnable { removeOverlay() }
        failsafe = hard
        main.postDelayed(hard, MaskExitPolicy.HARD_FAILSAFE_MS)
    }

    /** Cancel on launcher return / new launch; safe to call at any time. */
    fun cancel() {
        endRunnable?.let { main.removeCallbacks(it) }
        failsafe?.let { main.removeCallbacks(it) }
        endRunnable = null
        failsafe = null
        removeOverlay()
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        val wm = owner
        overlay = null
        owner = null
        v.animate().cancel()
        runCatching { if (v.isAttachedToWindow) wm?.removeViewImmediate(v) }
            .recoverCatching { wm?.removeView(v) }
        failsafe = null
        endRunnable = null
    }
}

/** Full-screen mask surface with a feathered trailing gradient for directional exits. */
private class MaskRevealView(context: Context, private val maskColor: Int, private val style: MaskExitStyle) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val solid = paint
    private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        paint.color = maskColor
        canvas.drawRect(0f, 0f, w, h, paint)
        val feather = 0.16f
        when (style) {
            MaskExitStyle.SLIDE_FADE_TOP -> {
                val y0 = h * (1f - feather)
                gradientPaint.shader = LinearGradient(0f, y0, 0f, h, maskColor, maskColor and 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, y0, w, h, gradientPaint)
            }
            MaskExitStyle.SLIDE_FADE_BOTTOM -> {
                val y1 = h * feather
                gradientPaint.shader = LinearGradient(0f, 0f, 0f, y1, maskColor and 0x00FFFFFF, maskColor, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, y1, gradientPaint)
            }
            MaskExitStyle.SLIDE_FADE_LEFT -> {
                val x0 = w * (1f - feather)
                gradientPaint.shader = LinearGradient(x0, 0f, w, 0f, maskColor, maskColor and 0x00FFFFFF, Shader.TileMode.CLAMP)
                canvas.drawRect(x0, 0f, w, h, gradientPaint)
            }
            MaskExitStyle.SLIDE_FADE_RIGHT -> {
                val x1 = w * feather
                gradientPaint.shader = LinearGradient(0f, 0f, x1, 0f, maskColor and 0x00FFFFFF, maskColor, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, x1, h, gradientPaint)
            }
            else -> Unit
        }
    }
}
