package zes.grh.garaho

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.RectEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.view.OneShotPreDrawListener
import zes.grh.core.anim.MotionScene
import zes.grh.core.anim.MotionSpec
import zes.grh.core.anim.MotionStyle
import zes.grh.core.anim.NativeMotionPolicy
import zes.grh.core.anim.NativeOpenStyle
import zes.grh.core.anim.NativeWindowLaunch
import zes.grh.core.anim.NonHomeAppAnim
import zes.grh.core.anim.NonHomeAppAnimConfig
import zes.grh.core.keypad.KeypadDialog
import zes.grh.ui.launcher.Home
import kotlin.math.roundToInt

/**
 * One instance per widget page. A Dialog never pauses Home, so don't arm an app return.
 *
 * [mainPanel] marks the widget detail pages that the product treats as **main panels**
 * (Weather Detail and Music Control). On their default (no origin-anchored App style, no
 * launcher Mask motion) route they follow the shared `motion.panelOpenStyle` /
 * `motion.panelCloseStyle` pair, so a fresh install opens them with Bottom Slide-In and
 * closes with Bottom Slide-Out — the same pair as Settings main / Control Center. Normal
 * app launches are untouched (they still read the App Open/Return styles), and the calendar
 * detail keeps the App Open/Return mapping.
 */
internal class DetailTransitions(
    private val activity: Activity,
    private val dialog: KeypadDialog,
    private val prefs: SharedPreferences,
    private val tileId: String,
    origin: RectF?,
    private val mainPanel: Boolean = false
) {
    private val tile = origin?.takeUnless { it.isEmpty }?.let { RectF(it) }
    private lateinit var root: View
    private var running: Animator? = null
    private var closing = false
    private var pending: OneShotPreDrawListener? = null

    companion object {
        /** Launcher-rendered routes only. Native window animations are configured separately. */
        fun willAnimateOpen(prefs: SharedPreferences, originRect: RectF?): Boolean =
            !NativeMotionPolicy.isNativeOpen(prefs) && MusicAnimationPolicy.shouldAnimateOpen(prefs) &&
                (originRect != null || NonHomeAppAnimConfig.readOpen(prefs) != NonHomeAppAnim.NONE)

        fun willAnimateClose(prefs: SharedPreferences, originRect: RectF?): Boolean =
            !NativeMotionPolicy.isNativeClose(prefs) && MusicAnimationPolicy.shouldAnimateClose(prefs) &&
                (originRect != null || NonHomeAppAnimConfig.readClose(prefs) != NonHomeAppAnim.NONE)

        fun needsOrigin(style: NativeOpenStyle, hasTile: Boolean): Boolean =
            style == NativeOpenStyle.BOTTOM ||
                (hasTile && (style == NativeOpenStyle.ICON || style == NativeOpenStyle.REVEAL))

        /** A scaled full-size view starts at x = pivotX * (1 - scaleX). */
        fun pivot(start: Int, extent: Int, full: Int): Float =
            if (extent >= full) full * .5f else start * full.toFloat() / (full - extent)

        /**
         * Main-panel detail pages (Weather, Music Control) take the shared panel pair unless an
         * explicit App-level route applies: an origin-anchored App open style (icon / reveal /
         * bottom) or the launcher Mask motion. Normal app launches and the calendar detail are
         * never on the panel route.
         */
        fun usesPanelPair(mainPanel: Boolean, anchored: Boolean, custom: Boolean): Boolean =
            mainPanel && !anchored && !custom
    }

    fun show(content: View) {
        root = content
        val style = NativeMotionPolicy.openStyle(prefs)
        val anchored = PanelMotion.widgetStyle(prefs, true) != PanelMotion.Style.NONE &&
            needsOrigin(style, tile != null)
        val custom = willAnimateOpen(prefs, tile)
        // Main panels (Weather Detail / Music Control) use the shared panel pair (factory
        // Bottom Slide-In / Bottom Slide-Out) on their default route. Origin-anchored App
        // styles and the launcher Mask motion keep the existing App-style / mask route.
        if (usesPanelPair(mainPanel, anchored, custom)) {
            val (enter, exit) = PanelMotion.detailPair(prefs)
            PanelMotion.applyPair(dialog, enter, exit)
        } else PanelMotion.applyWidget(dialog, prefs, anchored)
        if (anchored || custom || willAnimateClose(prefs, tile)) {
            // Keep the actual Home visible through the moving content, including on API 21.
            dialog.window?.apply {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setFormat(PixelFormat.TRANSLUCENT)
            }
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    cancelEntry()
                }
            })
        }
        if (anchored || custom) {
            pending = OneShotPreDrawListener.add(root) {
                pending = null
                if (ready()) {
                    if (anchored) startNativeEntry(style) else startLauncherMotion(opening = true)
                }
            }
        }
        dialog.show()
    }

    private fun ready() = dialog.isShowing && root.isAttachedToWindow && root.width > 1 &&
        root.height > 1 && !activity.isFinishing && !activity.isDestroyed

    private fun cancelEntry() {
        pending?.removeListener()
        pending = null
        running?.cancel()
    }

    fun close() {
        if (closing) return
        closing = true
        cancelEntry()
        if (!ready() || !willAnimateClose(prefs, tile)) {
            dialog.dismiss() // Native exits belong to WindowManager, including mixed modes.
            return
        }
        startLauncherMotion(opening = false)
    }

    /** Board-local coordinates to the actual dialog content, accounting for OEM status insets. */
    private fun localTile(): RectF? {
        val source = tile ?: return null
        val board = (activity as? Home)?.board ?: return RectF(source)
        val offset = IntArray(2)
        board.getLocationOnScreen(offset)
        val x = offset[0]
        val y = offset[1]
        root.getLocationOnScreen(offset)
        return RectF(source).apply { this.offset((x - offset[0]).toFloat(), (y - offset[1]).toFloat()) }
    }

    /** Dialog windows have no ActivityOptions. Use the same pixel origin for the real content. */
    private fun startNativeEntry(style: NativeOpenStyle) {
        val area = localTile()?.let {
            NativeWindowLaunch.Area(it.left.roundToInt(), it.top.roundToInt(),
                it.width().roundToInt(), it.height().roundToInt())
        }
        val w = root.width
        val h = root.height
        val origin = NativeWindowLaunch.origin(style, Build.VERSION.SDK_INT, w, h, area) ?: return
        val (x, y, width, height) = origin.area
        val animation = if (origin.reveal) {
            val start = Rect(x, y, x + width, y + height)
            root.clipBounds = start
            ObjectAnimator.ofObject(root, "clipBounds", RectEvaluator(Rect()), start, Rect(0, 0, w, h))
        } else {
            root.pivotX = pivot(x, width, w)
            root.pivotY = pivot(y, height, h)
            root.scaleX = width.toFloat() / w
            root.scaleY = height.toFloat() / h
            AnimatorSet().apply {
                playTogether(ObjectAnimator.ofFloat(root, View.SCALE_X, 1f),
                    ObjectAnimator.ofFloat(root, View.SCALE_Y, 1f))
            }
        }
        animation.duration = 260L
        animation.interpolator = DecelerateInterpolator()
        runAnimation(animation, opening = true)
    }

    private fun startLauncherMotion(opening: Boolean) {
        val source = localTile()
        val host = dialog.window?.decorView as? ViewGroup
        if (source == null || host == null) {
            startNonHomeMotion(opening)
            return
        }
        val spec = MotionSpec(prefs)
        val home = activity as? Home
        val style = if (opening) spec.openStyle else spec.effectiveCloseStyle
        val scene = MotionScene().apply {
            tileSurface = home?.visuals?.surface ?: surface
            surface = spec.transitionMaskColor.takeIf { it != MotionSpec.FOLLOW_THEME_COLOR } ?: tileSurface
            fromRadius = home?.visuals?.radius ?: 0f
            this.source(source, source, null, root.width.toFloat(), root.height.toFloat())
            if (style.followsIcon && home != null && tile != null) {
                setTileSnapshot(home.renderTileSnapshot(tileId, tile))
            }
        }
        val duration = if (opening) spec.openDurationMs() else (spec.closeDurationMs() * .82f).toLong().coerceAtLeast(80L)
        val layer = WidgetMask(activity, scene, spec, opening, duration)
        val offset = IntArray(2)
        root.getLocationInWindow(offset)
        layer.layout(offset[0], offset[1], offset[0] + root.width, offset[1] + root.height)
        host.overlay.add(layer)
        root.alpha = if (opening) 0f else 1f
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedFraction
                layer.progress = t
                // Same launch handoff point as Motion.open. Crossfade only the detail content.
                root.alpha = if (opening) ((t - .85f) / .15f).coerceIn(0f, 1f)
                    else (1f - t / .15f).coerceIn(0f, 1f)
                layer.alpha = 1f - root.alpha
                layer.invalidate()
            }
        }
        runAnimation(animator, opening) {
            host.overlay.remove(layer)
            scene.release()
        }
    }

    /** No visible tile, for example a key shortcut. Respect the non-Home style in mask mode. */
    private fun startNonHomeMotion(opening: Boolean) {
        val style = if (opening) NonHomeAppAnimConfig.readOpen(prefs) else NonHomeAppAnimConfig.readClose(prefs)
        val from = if (opening) 0f else 1f
        val to = 1f - from
        root.alpha = from
        val set = AnimatorSet()
        val fade = ObjectAnimator.ofFloat(root, View.ALPHA, from, to)
        when (style) {
            NonHomeAppAnim.SLIDE_UP, NonHomeAppAnim.SLIDE_DOWN -> {
                val distance = root.height * .16f * if ((style == NonHomeAppAnim.SLIDE_UP) == opening) 1f else -1f
                set.playTogether(fade, ObjectAnimator.ofFloat(root, View.TRANSLATION_Y, distance * to, distance * from))
            }
            NonHomeAppAnim.SCALE -> {
                val a = .86f + .14f * from
                val b = .86f + .14f * to
                set.playTogether(fade, ObjectAnimator.ofFloat(root, View.SCALE_X, a, b),
                    ObjectAnimator.ofFloat(root, View.SCALE_Y, a, b))
            }
            NonHomeAppAnim.FADE, NonHomeAppAnim.NONE -> set.play(fade)
        }
        set.duration = if (opening) 220L else 160L
        runAnimation(set, opening)
    }

    private fun runAnimation(animation: Animator, opening: Boolean, cleanup: () -> Unit = {}) {
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        running = animation
        animation.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) { cancelled = true }
            override fun onAnimationEnd(animation: Animator) {
                running = null
                cleanup()
                if (!root.isAttachedToWindow || !dialog.isShowing) return
                if (!opening && !cancelled) {
                    dialog.dismiss()
                    return
                }
                root.clipBounds = null
                root.scaleX = 1f
                root.scaleY = 1f
                root.translationY = 0f
                root.alpha = 1f
                root.pivotX = root.width * .5f
                root.pivotY = root.height * .5f
                dialog.refreshWindowCorners()
            }
        })
        animation.start()
    }

    /** Allocated exclusively for the mask direction. No launcher workspace transformations. */
    private class WidgetMask(
        activity: Activity,
        private val scene: MotionScene,
        private val spec: MotionSpec,
        private val opening: Boolean,
        private val motionDuration: Long
    ) : View(activity) {
        private val dp = resources.displayMetrics.density
        private val curve = if (opening) spec.openCurveFor() else spec.closeCurveFor()
        private val maskCurve = if (opening) DecelerateInterpolator(1.5f) else PathInterpolator(.50f, 0f, .72f, 1f)
        private val sheet = when (if (opening) spec.openStyle else spec.effectiveCloseStyle) {
            MotionStyle.CENTER_SCALE, MotionStyle.VERTICAL_SLIDE -> true
            else -> false
        }
        var progress = 0f

        override fun onDraw(canvas: Canvas) {
            val elapsed = if (spec.maskDurationMs == 0) 1f else
                (progress * motionDuration / spec.maskDurationMs).coerceIn(0f, 1f)
            val mask = if (sheet) 1f else if (opening) maskCurve.getInterpolation(elapsed)
                else 1f - maskCurve.getInterpolation(elapsed)
            val eased = curve.getInterpolation(progress)
            scene.draw(canvas, width.toFloat(), height.toFloat(), dp, spec, opening, progress,
                if (opening) eased else eased.coerceIn(0f, 1f), maskEnvelope = mask)
        }
    }
}
