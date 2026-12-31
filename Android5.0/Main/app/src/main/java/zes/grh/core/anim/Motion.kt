package zes.grh.core.anim
import zes.grh.garaho.FactoryDefaults

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.core.app.ActivityOptionsCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.animation.PathInterpolatorCompat
import org.json.JSONObject
import zes.grh.R
import zes.grh.core.grid.Board
import zes.grh.core.systembars.ProtectedSystemBroadcastReceiver
import zes.grh.core.theme.Material
import zes.grh.ui.launcher.Home
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Strictly decoupled transition engine (API 21–35):
 *   - Layer 0: Wallpaper micro-scale (used by zoom-through & fluid depth styles).
 *   - Layer 1: Desktop tile grid (grid transforms only where specified by active style).
 *   - Layer A ([maskLayer] + [maskAnimator]): Completely independent solid-color Transition Mask
 *     layer controlled SOLELY by `motion.openMaskEnabled` / `motion.closeMaskEnabled`, stepless
 *     `motion.maskDurationMs` (0–1000 ms), and `motion.maskColor`. Never attached and draws ZERO
 *     pixels when the active mask toggle is OFF.
 *   - Layer B ([motionLayer] + [motionAnimator]): Completely independent Tile / Icon Motion layer
 *     supporting 8×8 independent Open/Close styles, `100–2000 ms` duration, `0–48 dp` window corner
 *     radius (plus constant-corner toggle), and cubic Bézier curves. Runs 100% independently and
 *     visibly whether the Transition Mask is ON or OFF.
 *
 * Launching smoothly hands off to the target app window at `t = 0.85f` via native cross-fade
 * (`R.anim.app_enter_fade_in` + `R.anim.launcher_exit_hold`), with zero `onDraw()` allocations.
 */
class Motion(val activity: Activity, val prefs: SharedPreferences, val root: FrameLayout, val board: View) {
    private enum class State { IDLE, OPENING, LAUNCHED, RETURNING }

    private val dp = activity.resources.displayMetrics.density
    private val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val lock = activity.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val scene = MotionScene()
    private val anchor = RectF()
    private val rootRect = RectF()
    private val rootIconRect = RectF()
    private val liveIconRect = RectF()
    private val drawerLocalRect = RectF()
    private val rootLoc = IntArray(2)
    private val sourceLoc = IntArray(2)
    private val zoomedViews = ArrayList<View>(2)
    private val fadeEase = DecelerateInterpolator(1.6f)
    private val maskEase = DecelerateInterpolator(1.5f)
    private val maskCloseEase: Interpolator = PathInterpolatorCompat.create(0.50f, 0.0f, 0.72f, 1.0f)

    private var spec = MotionSpec(prefs)
    private var openCurve: Interpolator = spec.openCurveFor()
    private var closeCurve: Interpolator = spec.closeCurveFor()
    private var unlockCurve: Interpolator = spec.interpolator()
    private var themeRadius = 0f

    // Two strictly independent animators: Layer B (motionAnimator) and Layer A (maskAnimator).
    private var motionAnimator: ValueAnimator? = null
    private var maskAnimator: ValueAnimator? = null
    private var fadeAnimator: ValueAnimator? = null
    private var pendingLayout: View.OnLayoutChangeListener? = null
    private var pendingReturnStart: Runnable? = null
    private var pendingPreDraw: ViewTreeObserver.OnPreDrawListener? = null

    private var state = State.IDLE
    private var active = false
    private var blocked = false
    private var waitingForReturn = false
    /**
     * Set by Home.launch when the target app has no Home tile: the dedicated non-home
     * close/return animation handles the reveal, so the tile-zoom return must be skipped.
     */
    var suppressNextReturn: Boolean = false
    private val lockGuard = LockUnlockGuard()
    private var entrance = 1f
    private var entranceContinuous = false
    private var lockScrubbing = false
    private var seed = 0

    // Independent Layer B state (driven SOLELY by motionAnimator).
    private var opening = false
    private var rawT = 0f
    private var easedP = 0f
    private var sourceOnBoard = true

    // Independent Layer A state (driven SOLELY by maskAnimator).
    private var maskAlpha = 0f
    /** Atomic draw gate: cleared to false + View.GONE BEFORE resetting frame state (zero 1-frame end flash). */
    private var overlayDrawing = false

    // Parallel completion tracking for Return-to-Home (`max(motionDuration, maskDuration)`).
    private var returnMotionDone = true
    private var returnMaskDone = true
    private var returnKeepPage = false
    private var returnAfterCallback: ((Boolean) -> Unit)? = null

    // Layer 0 (wallpaper) & Layer 1 (desktop grid) state written synchronously from MotionFrame.
    private var wallpaperScale = 1f
    private var desktopLayerActive = false
    private var desktopLayerScale = 1f
    private var desktopLayerAlpha = 1f
    private var desktopLayerPx = 0.5f
    private var desktopLayerPy = 0.5f

    // Source tile coordination.
    private var activeTileId: String? = null
    private var activeTileAlpha = 1f
    private var activeIconAlpha = 1f

    // Return tracking & icon/tile snapshot preservation.
    private var panel: MotionDialog? = null
    private var returnId: String? = null
    private var returnPackage: String? = null
    private var returnFromDrawer = false
    private var lastIcon: Bitmap? = null
    private var lastTileSnapshot: Bitmap? = null
    private var snapshotId: String? = null
    internal fun tileAlpha(id: String): Float = if (activeTileId == id) activeTileAlpha else 1f
    private var wentBackground = false
    private var stoppedAt = 0L
    private var submitted = false

    val isOpening get() = state == State.OPENING
    val isReturning get() = state == State.RETURNING
    val isTransitioning: Boolean
        get() = state == State.OPENING ||
            (state == State.RETURNING && !returnMotionDone && !(spec.effectiveCloseStyle == MotionStyle.MODERN && rawT >= 0.72f))
    val hasReturn get() = (waitingForReturn || wentBackground || state == State.RETURNING) &&
        !lockGuard.isLockSuppressionArmed && !off() &&
        !NativeMotionPolicy.isNativeClose(prefs) &&
        NativeMotionPolicy.isCloseEnabled(prefs)
    fun tileIconAlpha(id: String): Float = if (activeTileId == id && !off()) activeIconAlpha else 1f
    private fun off() = prefs.getBoolean(Fx.ALL_OFF, false)

    // Read all settings once per transition in configure(). A multi-key preference
    // edit must not rebuild the curves per key or mutate an in-flight transition.
    private fun refreshSpec() {
        spec = MotionSpec(prefs)
        openCurve = spec.openCurveFor()
        closeCurve = spec.closeCurveFor()
        unlockCurve = spec.interpolator()
    }

    /** Layer 0: subtle wallpaper scale (used by zoom-through & fluid depth styles). */
    internal fun applyWallpaperScale(c: Canvas, w: Float, h: Float): Int {
        if (off() || wallpaperScale <= 1.0005f || w <= 0f || h <= 0f) return -1
        val save = c.save()
        c.scale(wallpaperScale, wallpaperScale, w * 0.5f, h * 0.5f)
        return save
    }

    /**
     * Layer 1: transform ONLY the desktop tile layer (called in Board.onDraw AFTER background/wallpaper)
     * so grid scaling never tears the wallpaper off screen edges. Allocates nothing.
     */
    internal fun applyDesktopReturn(c: Canvas, w: Float, h: Float): Int {
        if (!desktopLayerActive || off() || w <= 0f || h <= 0f) return -1
        val save = if (desktopLayerAlpha < 0.995f) {
            c.saveLayerAlpha(0f, 0f, w, h, (desktopLayerAlpha * 255f).roundToInt().coerceIn(0, 255))
        } else {
            c.save()
        }
        if (desktopLayerScale != 1f) {
            c.scale(desktopLayerScale, desktopLayerScale, w * desktopLayerPx, h * desktopLayerPy)
        }
        return save
    }

    /** Layer A: Independent Transition Mask Surface View (below [motionLayer]). Never attached when OFF. */
    private val maskLayer = object : View(activity) {
        init {
            fitsSystemWindows = false
            isClickable = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            if (!overlayDrawing) return
            scene.drawMaskSurface(canvas, width.toFloat(), height.toFloat(), dp, spec, opening, rawT, easedP, maskAlpha)
        }
    }

    /** Layer B: Independent Tile / Window Motion View (strictly above [maskLayer]). */
    private val motionLayer = object : View(activity) {
        init {
            fitsSystemWindows = false
            isClickable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            if (!overlayDrawing) return
            scene.drawMotion(canvas, width.toFloat(), height.toFloat(), dp, spec, opening, rawT, easedP)
        }
    }

    private val fallback = Runnable {
        if (active) {
            if ((motionLayer.parent === root || maskLayer.parent === root) && state == State.LAUNCHED) {
                startOverlayFadeOut()
            } else {
                stopAllAnimations()
            }
        }
    }

    private val unlock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.uptimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    val recentlyStoppedWithoutLaunch = !active && !waitingForReturn &&
                        stoppedAt > 0L && (now - stoppedAt) in 0L..2000L
                    if (lockGuard.onScreenOff(active || recentlyStoppedWithoutLaunch)) {
                        waitingForReturn = false
                        wentBackground = false
                        stoppedAt = 0L
                        returnId = null
                        returnPackage = null
                        returnFromDrawer = false
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    val unlockEnabled = !off() && prefs.getBoolean("motion.unlock", FactoryDefaults.MOTION_UNLOCK_ENABLED)
                    val playNow = lockGuard.onUserPresent(
                        nowMs = now,
                        launcherActive = active,
                        blocked = blocked,
                        idle = state == State.IDLE,
                        unlockAnimEnabled = unlockEnabled
                    )
                    if (active) {
                        waitingForReturn = false
                        wentBackground = false
                        stoppedAt = 0L
                        returnId = null
                        returnPackage = null
                        returnFromDrawer = false
                    }
                    if (playNow) playEntrance()
                    // F-03L's idle keyguard keeps Home "resumed" (no new onResume), so this
                    // broadcast is the unlock hook that re-asserts the window surface.
                    (activity as? Home)?.reassertSurfaceAfterUnlock()
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        // Both actions are protected system broadcasts; the shared helper picks EXPORTED on
        // API < 33 (AndroidX NOT_EXPORTED's app-signature permission blocks SystemUI there,
        // observed on F-03L) and NOT_EXPORTED on API 33+.
        ProtectedSystemBroadcastReceiver.register(activity, unlock, filter)
    }

    /** Compute the exact visual color of desktop tile modules (honoring theme, dark mode and per-tile opacity). */
    private fun resolveTileSurface(theme: Material, tileId: String?): Int {
        var face = theme.face
        if (tileId != null) {
            val customAlpha = runCatching {
                val obj = JSONObject(prefs.getString("tile.opacity", "{}") ?: "{}")
                if (obj.has(tileId)) obj.optInt(tileId, -1).takeIf { it in 0..100 } else null
            }.getOrNull()
            if (customAlpha != null) {
                face = ColorUtils.setAlphaComponent(face, customAlpha * 255 / 100)
            }
        }
        return ColorUtils.compositeColors(face, theme.base) or 0xff000000.toInt()
    }

    private fun configure(tileId: String? = null) {
        refreshSpec()
        val theme = Material(prefs, dp, activity)
        val tileColor = resolveTileSurface(theme, tileId)
        scene.tileSurface = tileColor
        scene.surface = if (spec.transitionMaskColor != MotionSpec.FOLLOW_THEME_COLOR) {
            spec.transitionMaskColor
        } else {
            tileColor
        }
        scene.accent = theme.accent
        themeRadius = theme.radius
        scene.fromRadius = themeRadius
    }

    private fun noTransitionBundle(): Bundle? =
        runCatching { ActivityOptionsCompat.makeCustomAnimation(activity, 0, 0).toBundle() }.getOrNull()

    private fun crossFadeBundle(): Bundle? =
        runCatching {
            ActivityOptionsCompat.makeCustomAnimation(
                activity, R.anim.app_enter_fade_in, R.anim.launcher_exit_hold
            ).toBundle()
        }.getOrNull()

    private fun isOverlayChild(child: View) = child === motionLayer || child === maskLayer

    private fun collectWidgetOverlayLayers() {
        resetSourceViews()
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child !== board && !isOverlayChild(child) && child is FrameLayout && !child.isClickable) {
                zoomedViews.add(child)
            }
        }
    }

    private fun collectZoomTargets(source: View) {
        resetSourceViews()
        var top: View? = source
        while (top != null && top.parent !== root) {
            top = top.parent as? View
        }
        val primary = top ?: board
        zoomedViews.add(primary)
        if (primary === board) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child !== board && !isOverlayChild(child) && child is FrameLayout && !child.isClickable) {
                    zoomedViews.add(child)
                }
            }
        }
    }

    /** Apply evaluated [MotionFrame] outputs synchronously to Layer 0 & Layer 1 without allocating. */
    private fun applyFrameToDesktop(f: MotionFrame, tileId: String?) {
        wallpaperScale = f.wallpaperScale

        if (f.gridActive) {
            if (sourceOnBoard) {
                desktopLayerActive = true
                desktopLayerScale = f.gridScale.coerceAtLeast(0.5f)
                desktopLayerAlpha = f.gridAlpha.coerceIn(0f, 1f)
                desktopLayerPx = f.gridPivotX.coerceIn(0f, 1f)
                desktopLayerPy = f.gridPivotY.coerceIn(0f, 1f)
                for (i in 0 until zoomedViews.size) {
                    val v = zoomedViews[i]
                    if (v === board) continue
                    v.pivotX = v.width * desktopLayerPx
                    v.pivotY = v.height * desktopLayerPy
                    v.scaleX = desktopLayerScale
                    v.scaleY = desktopLayerScale
                    v.alpha = desktopLayerAlpha
                }
            } else {
                // Launching from App Drawer: keep Drawer fully opaque so raw window background
                // never leaks through as an unintended dark veil when transition mask is OFF.
                desktopLayerActive = false
                val s = f.gridScale.coerceAtLeast(0.5f)
                for (i in 0 until zoomedViews.size) {
                    val v = zoomedViews[i]
                    v.pivotX = v.width * f.gridPivotX.coerceIn(0f, 1f)
                    v.pivotY = v.height * f.gridPivotY.coerceIn(0f, 1f)
                    v.scaleX = s
                    v.scaleY = s
                    v.alpha = 1f
                }
            }
        } else if (desktopLayerActive) {
            resetDesktopLayer()
            resetSourceViews()
        }

        if (tileId != null) {
            activeTileId = tileId
            activeTileAlpha = if (f.hideSourceTile) 0f else f.sourceTileAlpha
            activeIconAlpha = f.sourceTileIconAlpha
            if (sourceOnBoard) (activity as? Home)?.setHostedMotionAlpha(tileId, activeTileAlpha)
        }
        board.invalidate()
        if (!sourceOnBoard) (activity as? Home)?.redrawDrawer(immediate = true)
    }

    private fun resetDesktopLayer() {
        val was = desktopLayerActive || wallpaperScale != 1f
        wallpaperScale = 1f
        desktopLayerActive = false
        desktopLayerScale = 1f
        desktopLayerAlpha = 1f
        desktopLayerPx = 0.5f
        desktopLayerPy = 0.5f
        if (was) board.invalidate()
    }

    /** Convert [src] in [source] local coordinates into [root] overlay coordinates. */
    private fun toRootRect(source: View, src: RectF, dst: RectF) {
        dst.set(src)
        if (src.isEmpty || source === root) return
        if (source.isAttachedToWindow && root.isAttachedToWindow) {
            root.getLocationInWindow(rootLoc)
            source.getLocationInWindow(sourceLoc)
            dst.offset((sourceLoc[0] - rootLoc[0]).toFloat(), (sourceLoc[1] - rootLoc[1]).toFloat())
        }
    }

    private fun resetSourceViews() {
        for (i in 0 until zoomedViews.size) {
            val v = zoomedViews[i]
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationX = 0f
            v.translationY = 0f
            v.rotationY = 0f
            v.alpha = 1f
            if (v.width > 0 && v.height > 0) {
                v.pivotX = v.width * 0.5f
                v.pivotY = v.height * 0.5f
            }
        }
        zoomedViews.clear()
    }

    private fun resetActiveTile() {
        val had = activeTileId != null || activeTileAlpha != 1f || activeIconAlpha != 1f
        activeTileId?.let { (activity as? Home)?.setHostedMotionAlpha(it, 1f) }
        activeTileId = null
        activeTileAlpha = 1f
        activeIconAlpha = 1f
        if (had) {
            board.invalidate()
            (activity as? Home)?.redrawDrawer(immediate = true)
        }
    }

    private fun replaceTileSnapshot(next: Bitmap?, id: String? = null) {
        val safe = next?.takeUnless { it.isRecycled }
        lastTileSnapshot = safe
        scene.setTileSnapshot(safe)
        // A submitted hardware frame can still reference the old bitmap. Release ownership
        // without recycling memory that the render thread may still be using.
        snapshotId = if (safe == null) null else id
    }

    private fun recycleTileSnapshot() {
        replaceTileSnapshot(null)
    }

    internal fun onWindowReady() {
        if (pendingPreDraw != null) root.invalidate()
    }

    private fun cancelPendingReturnStart() {
        pendingLayout?.let { root.removeOnLayoutChangeListener(it) }
        pendingLayout = null
        val preDraw = pendingPreDraw
        if (preDraw != null) {
            pendingPreDraw = null
            if (root.viewTreeObserver.isAlive) {
                root.viewTreeObserver.removeOnPreDrawListener(preDraw)
            }
        }
        val pending = pendingReturnStart ?: return
        pendingReturnStart = null
        motionLayer.removeCallbacks(pending)
        root.removeCallbacks(pending)
    }

    private fun attachMaskLayer() {
        cancelFadeOut()
        overlayDrawing = true
        maskLayer.isClickable = false
        maskLayer.visibility = View.VISIBLE
        maskLayer.alpha = 1f
        if (maskLayer.parent == null) {
            root.addView(maskLayer, FrameLayout.LayoutParams(-1, -1))
        }
        root.bringChildToFront(maskLayer)
        if (motionLayer.parent === root) root.bringChildToFront(motionLayer)
    }

    private fun detachMaskLayer() {
        maskLayer.visibility = View.GONE
        maskLayer.alpha = 1f
        maskAlpha = 0f
        if (maskLayer.parent === root) root.removeView(maskLayer)
    }

    private fun attachMotionLayer() {
        cancelFadeOut()
        overlayDrawing = true
        motionLayer.isClickable = true
        motionLayer.visibility = View.VISIBLE
        motionLayer.alpha = 1f
        if (motionLayer.parent == null) {
            root.addView(motionLayer, FrameLayout.LayoutParams(-1, -1))
        }
        root.bringChildToFront(motionLayer)
    }

    private fun detachMotionLayer() {
        motionLayer.visibility = View.GONE
        motionLayer.alpha = 1f
        motionLayer.isClickable = true
        if (motionLayer.parent === root) root.removeView(motionLayer)
    }

    private fun cancelMaskAnimator() {
        val old = maskAnimator
        maskAnimator = null
        old?.cancel()
    }

    private fun cancelMotionAnimator() {
        val old = motionAnimator
        motionAnimator = null
        old?.cancel()
    }

    private fun cancelFadeOut() {
        val old = fadeAnimator
        fadeAnimator = null
        old?.cancel()
    }

    /** Start Layer A independent Mask animation (`0..1000 ms`, safe at `0 ms`). */
    private fun startMaskAnimation(fromAlpha: Float, toAlpha: Float, durationMs: Int, onEnd: () -> Unit) {
        cancelMaskAnimator()
        val safeMs = durationMs.coerceIn(0, MotionSpec.MAX_MASK_DURATION_MS).toLong()
        if (safeMs == 0L) {
            maskAlpha = toAlpha.coerceIn(0f, 1f)
            if (maskAlpha > 0.002f) {
                attachMaskLayer()
                maskLayer.invalidate()
            } else {
                detachMaskLayer()
            }
            onEnd()
            return
        }
        maskAlpha = fromAlpha.coerceIn(0f, 1f)
        attachMaskLayer()
        maskLayer.invalidate()
        val anim = ValueAnimator.ofFloat(maskAlpha, toAlpha.coerceIn(0f, 1f))
        maskAnimator = anim
        anim.duration = safeMs
        anim.interpolator = if (toAlpha < fromAlpha) maskCloseEase else maskEase
        anim.addUpdateListener {
            maskAlpha = (it.animatedValue as Float).coerceIn(0f, 1f)
            maskLayer.invalidate()
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animator: Animator) { cancelled = true }
            override fun onAnimationEnd(animator: Animator) {
                if (maskAnimator === animator) {
                    maskAnimator = null
                    if (!cancelled) {
                        maskAlpha = toAlpha.coerceIn(0f, 1f)
                        if (maskAlpha <= 0.002f) detachMaskLayer() else maskLayer.invalidate()
                        onEnd()
                    }
                }
            }
        })
        anim.start()
    }

    /** Smoothly dissolve overlay layers if an app launch stalls or opens a translucent dialog. */
    private fun startOverlayFadeOut() {
        cancelFadeOut()
        cancelMaskAnimator()
        if (motionLayer.parent !== root && maskLayer.parent !== root) return
        val startMotionA = motionLayer.alpha
        val startMaskA = maskLayer.alpha
        val fade = ValueAnimator.ofFloat(1f, 0f)
        fadeAnimator = fade
        fade.duration = OVERLAY_FADEOUT_MS
        fade.interpolator = fadeEase
        fade.addUpdateListener {
            val k = (it.animatedValue as Float).coerceIn(0f, 1f)
            if (motionLayer.parent === root) motionLayer.alpha = startMotionA * k
            if (maskLayer.parent === root) maskLayer.alpha = startMaskA * k
            if (activeTileId != null) {
                val restore = (1f - k).coerceIn(0f, 1f)
                if (activeTileAlpha < 1f) activeTileAlpha = restore
                if (activeIconAlpha < 1f) activeIconAlpha = restore
                board.invalidate()
                if (!sourceOnBoard) (activity as? Home)?.redrawDrawer(immediate = true)
            }
        }
        fade.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animator: Animator) { cancelled = true }
            override fun onAnimationEnd(animator: Animator) {
                if (fadeAnimator === animator) {
                    fadeAnimator = null
                    if (!cancelled && state == State.LAUNCHED) {
                        resetDesktopLayer()
                        resetSourceViews()
                        resetActiveTile()
                        detachMotionLayer()
                        detachMaskLayer()
                        state = State.IDLE
                        (activity as? Home)?.ensureDesktopVisible()
                    }
                }
            }
        })
        fade.start()
    }

    /** Start Layer B independent Motion animation (`ValueAnimator`). */
    private fun animateMotion(durationMs: Long, frame: (Float) -> Unit, complete: () -> Unit) {
        cancelMotionAnimator()
        val next = ValueAnimator.ofFloat(0f, 1f)
        motionAnimator = next
        next.duration = durationMs.coerceAtLeast(60L)
        next.interpolator = LinearInterpolator()
        next.addUpdateListener { frame(it.animatedFraction) }
        next.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animator: Animator) { cancelled = true }
            override fun onAnimationEnd(animator: Animator) {
                if (motionAnimator === animator) {
                    motionAnimator = null
                    if (!cancelled) complete()
                }
            }
        })
        next.start()
    }

    private fun clear() {
        overlayDrawing = false
        root.removeCallbacks(fallback)
        cancelPendingReturnStart()
        cancelMotionAnimator()
        cancelMaskAnimator()
        cancelFadeOut()
        resetActiveTile()
        resetDesktopLayer()
        resetSourceViews()
        detachMotionLayer()
        detachMaskLayer()
        state = State.IDLE
        opening = false
        rawT = 0f
        easedP = 0f
        spec.forceCloseStyle = null
        submitted = false
        returnMotionDone = true
        returnMaskDone = true
        returnAfterCallback = null
        lockScrubbing = false
        entranceContinuous = false
        if (entrance < 1f) {
            entrance = 1f
            board.invalidate()
            (activity as? Home)?.redrawDrawer(immediate = true)
        }
    }

    /** Cancel only an uncommitted opening request. Never re-launch after Home, Back or lock. */
    fun cancelOpening(): Boolean {
        if (state != State.OPENING || submitted) return false
        stopAllAnimations()
        return true
    }

    /** Remember an app launched without tile bounds (e.g. gesture/shortcut) so return can still animate. */
    fun rememberLaunched(tileId: String?, packageName: String? = null, fromDrawer: Boolean = false) {
        lockGuard.onAppLaunched()
        if (off() || NativeMotionPolicy.isNativeClose(prefs) || !NativeMotionPolicy.isCloseEnabled(prefs)) return
        waitingForReturn = true
        returnId = tileId
        returnPackage = packageName
        returnFromDrawer = fromDrawer
        anchor.setEmpty()
        scene.clearSource()
        recycleTileSnapshot()
        lastIcon = null
    }

    fun open(
        rect: RectF,
        iconRect: RectF,
        tileId: String? = null,
        source: View = board,
        icon: Bitmap? = null,
        packageName: String? = null,
        launch: (Bundle?) -> Unit
    ) {
        if (state == State.OPENING || !active || activity.isFinishing || activity.isDestroyed) return
        clear()
        lockGuard.onAppLaunched()
        waitingForReturn = false
        wentBackground = false
        returnId = null
        returnPackage = null
        returnFromDrawer = false
        // Native-to-native launches need no Material, curve, icon snapshot or workspace setup.
        if (NativeMotionPolicy.isNativeOpen(prefs) && NativeMotionPolicy.isNativeClose(prefs)) {
            submitted = true
            state = State.LAUNCHED
            launch(null)
            return
        }
        configure(tileId)

        val allOff = off()
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        val fromDrawer = source !== board
        scene.useDrawerMaskIcon = fromDrawer
        // Keep the App Drawer logically open (preserving page, sort mode, and search) so Back
        // returns directly to the Drawer; settle any in-progress open animation before measuring.
        if (fromDrawer) (activity as? Home)?.settleOpenDrawer()
        toRootRect(source, rect, rootRect)
        toRootRect(source, if (iconRect.isEmpty) rect else iconRect, rootIconRect)
        val validBounds = w > 0f && h > 0f && !rootRect.isEmpty
        val nativeOpen = spec.openEngineMode == AppTransitionMode.NATIVE
        val nativeClose = spec.closeEngineMode == AppTransitionMode.NATIVE
        val playOpen = !allOff && validBounds && spec.openEnabled && !nativeOpen
        val trackReturn = !allOff && spec.closeEnabled && !nativeClose
        val safeIcon = icon?.takeUnless { it.isRecycled }
        lastIcon = if (trackReturn) safeIcon else null

        if (validBounds && (playOpen || trackReturn)) {
            anchor.set(rootRect.left / w, rootRect.top / h, rootRect.right / w, rootRect.bottom / h)
            scene.source(rootRect, rootIconRect, safeIcon, w, h)
            scene.fromRadius = min(themeRadius, min(rootRect.width(), rootRect.height()) * 0.5f)
            if (trackReturn && spec.effectiveCloseStyle.followsIcon && tileId != null && !rect.isEmpty) {
                val snap = if (fromDrawer) {
                    (activity as? Home)?.renderDrawerTileSnapshotById(tileId, rect)
                } else {
                    (activity as? Home)?.renderTileSnapshot(tileId, rect)
                }
                replaceTileSnapshot(snap, tileId)
            } else {
                recycleTileSnapshot()
            }
        } else {
            anchor.setEmpty()
            scene.clearSource()
            recycleTileSnapshot()
        }

        // A hybrid native launch can still need the saved anchor for a later mask return.
        if (nativeOpen) {
            submitted = true
            state = State.LAUNCHED
            waitingForReturn = trackReturn
            returnId = if (trackReturn) tileId else null
            returnPackage = if (trackReturn) packageName else null
            returnFromDrawer = trackReturn && fromDrawer
            launch(null)
            return
        }

        // Open-app animation disabled (or global all-off): zero overlay, zero mask, instant launch.
        if (!playOpen) {
            submitted = true
            state = State.LAUNCHED
            waitingForReturn = trackReturn
            returnId = if (trackReturn) tileId else null
            returnPackage = if (trackReturn) packageName else null
            returnFromDrawer = trackReturn && fromDrawer
            launch(noTransitionBundle())
            runCatching {
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
            return
        }

        // --- Strictly Decoupled Dual-Animator Opening Pipeline ---
        opening = true
        rawT = 0f
        easedP = 0f
        state = State.OPENING
        submitted = false
        sourceOnBoard = source === board
        if (sourceOnBoard) {
            collectWidgetOverlayLayers()
        } else {
            collectZoomTargets(source)
        }

        // Layer A (Independent Transition Surface Mask): ONLY started when spec.openMaskEnabled == true!
        // Page-sheet styles drive their own alpha on motionAnimator without redundant maskAnimator invalidates.
        val pageSheetOpen = spec.openStyle == MotionStyle.CENTER_SCALE || spec.openStyle == MotionStyle.VERTICAL_SLIDE
        if (spec.openMaskEnabled) {
            if (pageSheetOpen) {
                cancelMaskAnimator()
                maskAlpha = 1f
                attachMaskLayer()
                maskLayer.invalidate()
            } else {
                startMaskAnimation(0f, 1f, spec.maskDurationMs) {}
            }
        } else {
            detachMaskLayer()
        }

        // Layer B (Independent Tile / Icon Motion): strictly above maskLayer on motionAnimator.
        attachMotionLayer()
        val f0 = scene.evaluate(w, h, dp, spec, true, 0f, 0f)
        applyFrameToDesktop(f0, tileId)
        motionLayer.invalidate()
        if (maskLayer.parent === root) maskLayer.invalidate()

        fun submitLaunchOnce() {
            if (submitted || !active || activity.isFinishing || activity.isDestroyed) return
            submitted = true
            waitingForReturn = trackReturn
            returnId = if (trackReturn) tileId else null
            returnPackage = if (trackReturn) packageName else null
            returnFromDrawer = trackReturn && fromDrawer
            launch(crossFadeBundle())
            runCatching {
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(R.anim.app_enter_fade_in, R.anim.launcher_exit_hold)
            }
        }

        val activeOpenCurve = openCurve
        animateMotion(spec.openDurationMs(), frame = { t ->
            rawT = t
            easedP = activeOpenCurve.getInterpolation(t)
            val f = scene.evaluate(w, h, dp, spec, true, rawT, easedP)
            applyFrameToDesktop(f, tileId)
            motionLayer.invalidate()
            if (maskLayer.parent === root) maskLayer.invalidate()
            // Seamless cross-fade handoff near completion tail (0.85f) — never stalled by maskDurationMs!
            if (!submitted && t >= LAUNCH_HANDOFF_FRACTION) {
                submitLaunchOnce()
            }
        }) {
            if (!active || activity.isFinishing || activity.isDestroyed) {
                if (!submitted) stopAllAnimations()
                return@animateMotion
            }
            rawT = 1f
            easedP = 1f
            val fEnd = scene.evaluate(w, h, dp, spec, true, 1f, 1f)
            applyFrameToDesktop(fEnd, tileId)
            motionLayer.invalidate()
            if (maskLayer.parent === root) maskLayer.invalidate()
            submitLaunchOnce()
            state = State.LAUNCHED
            root.postDelayed(fallback, OVERLAY_FALLBACK_MS)
        }
    }

    private fun resolveReturnIcon(home: Home?, targetId: String?, closingPkg: String?, savedPkg: String?): Bitmap? {
        if (home?.isWidgetTileId(targetId) == true) return null
        val live = targetId?.let { home?.iconForTile(it)?.takeUnless { b -> b.isRecycled } }
        if (live != null) return live
        val byPkg = home?.iconForPackage(closingPkg ?: savedPkg)?.takeUnless { b -> b.isRecycled }
        if (byPkg != null) return byPkg
        return lastIcon?.takeUnless { it.isRecycled }
    }

    private fun maybeFinishReturn() {
        if (state != State.RETURNING || !returnMotionDone || !returnMaskDone) return
        val cb = returnAfterCallback
        val keep = returnKeepPage
        clear()
        scene.release()
        lastIcon = null
        recycleTileSnapshot()
        cb?.invoke(keep)
        (activity as? Home)?.ensureDesktopVisible()
    }

    private fun returnHome(
        savedReturnId: String?,
        savedReturnPkg: String?,
        fromDrawer: Boolean,
        returningToHome: Boolean,
        lookbackMs: Long,
        afterReturn: ((Boolean) -> Unit)?
    ) {
        val home = activity as? Home
        val boardView = board as? Board
        if (returningToHome && home?.isDrawerOpen() == true) {
            home.dismissDrawerForReturn()
        }
        home?.ensureDesktopVisible()

        val w = root.width.toFloat()
        val h = root.height.toFloat()
        if (w <= 0f || h <= 0f) {
            // A recreated root may have no dimensions yet. A missing anchor is never a
            // reason to skip the two global transitions.
            clear()
            state = State.RETURNING
            returnMotionDone = false
            val ready = object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                    oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                    if (pendingLayout !== this || r <= l || b <= t) return
                    root.removeOnLayoutChangeListener(this)
                    pendingLayout = null
                    if (active && state == State.RETURNING) {
                        returnHome(savedReturnId, savedReturnPkg, fromDrawer, returningToHome, lookbackMs, afterReturn)
                    }
                }
            }
            pendingLayout = ready
            root.addOnLayoutChangeListener(ready)
            root.requestLayout()
            return
        }

        val drawerOpen = home?.isDrawerOpen() == true
        val detected = AppReturnTracker.detectClosingApp(activity, activity.packageName, lookbackMs)
        val drawerTarget = if (drawerOpen) {
            drawerLocalRect.setEmpty()
            home?.resolveDrawerReturnTarget(detected?.first, detected?.second, savedReturnId, savedReturnPkg, drawerLocalRect)
        } else null
        val targetId = when {
            drawerOpen -> drawerTarget?.tileId ?: savedReturnId
            home != null -> home.resolveReturnTile(detected?.first, detected?.second, savedReturnId, savedReturnPkg)
            else -> savedReturnId
        }

        configure(targetId)
        // Back can return to the Drawer while Home dismisses it. Size for the actual destination.
        scene.useDrawerMaskIcon = drawerOpen

        // Smart return routing:
        // - Returning via Back into the open App Drawer: follow the live Drawer icon if visible on
        //   the active Drawer page; fall back to CENTER_SCALE when an icon-following style is chosen
        //   but the icon is off-page, filtered out, or uninstalled.
        // - Returning via Home onto the Desktop: apps with no matching Desktop tile close via CENTER_SCALE.
        val onHomeTile = !drawerOpen && targetId != null && boardView != null && boardView.hasTile(targetId)
        val forceCenterClose = if (drawerOpen) {
            spec.closeStyle.followsIcon && drawerTarget == null
        } else {
            (fromDrawer && !onHomeTile) || (detected != null && targetId == null)
        }
        if (forceCenterClose) {
            spec.forceCloseStyle = MotionStyle.CENTER_SCALE
            closeCurve = spec.closeCurveFor()
        }

        var followDesktopTile: RectF? = null
        var followDrawerTarget: Home.DrawerReturnTarget? = null
        var followLegacyAnchor = false
        var keepPage = false

        if (spec.effectiveCloseStyle.followsIcon && !forceCenterClose) {
            if (drawerOpen) {
                if (drawerTarget != null) {
                    followDrawerTarget = drawerTarget
                }
            } else if (targetId != null && boardView != null && boardView.hasTile(targetId)) {
                val bw = board.width.toFloat()
                val bh = board.height.toFloat()
                val cur = boardView.visibleRect(targetId)
                val onCurrentPage = cur != null && cur.centerX() in 0f..bw && cur.centerY() in 0f..bh
                if (onCurrentPage) {
                    followDesktopTile = cur
                    keepPage = true
                } else if (spec.followMode == MotionSpec.FOLLOW_FORCE && boardView.jumpTo(targetId)) {
                    val jumped = boardView.visibleRect(targetId)
                    if (jumped != null && jumped.centerX() in 0f..bw && jumped.centerY() in 0f..bh) {
                        followDesktopTile = jumped
                        keepPage = true
                    }
                }
            } else if (targetId != null && boardView == null && !anchor.isEmpty) {
                followLegacyAnchor = true
            }
        }

        val returnIcon = resolveReturnIcon(home, targetId, detected?.first, savedReturnPkg)
        val followLiveTile = (followDesktopTile != null && targetId != null) || followDrawerTarget != null
        val liveTileId = followDrawerTarget?.tileId ?: targetId
        if (followDrawerTarget != null && home != null) {
            toRootRect(followDrawerTarget.pageView, drawerLocalRect, rootRect)
            home.iconRectForDrawer(followDrawerTarget.span, drawerLocalRect, followDrawerTarget.showLabels, liveIconRect)
            toRootRect(followDrawerTarget.pageView, liveIconRect, rootIconRect)
            scene.updateDestination(rootRect, rootIconRect, w, h, themeRadius)
            scene.setIcon(returnIcon)
            // Capture fresh Drawer tile snapshot RIGHT BEFORE hiding the resting Drawer tile.
            val freshSnap = home.renderDrawerTileSnapshot(followDrawerTarget.span, drawerLocalRect, followDrawerTarget.showLabels)
            if (freshSnap != null) replaceTileSnapshot(freshSnap, followDrawerTarget.tileId)
            else if (snapshotId == followDrawerTarget.tileId) scene.setTileSnapshot(lastTileSnapshot)
            else recycleTileSnapshot()
        } else if (followDesktopTile != null && targetId != null) {
            toRootRect(board, followDesktopTile, rootRect)
            val exactIcon = if (home != null) {
                home.iconRectFor(targetId, followDesktopTile, liveIconRect)
                toRootRect(board, liveIconRect, rootIconRect)
                rootIconRect
            } else null
            scene.updateDestination(rootRect, exactIcon, w, h, themeRadius)
            scene.setIcon(returnIcon)
            // Capture fresh real-tile visual snapshot RIGHT BEFORE hiding the resting tile on Board.
            val freshSnap = home?.renderTileSnapshot(targetId, followDesktopTile)
            if (freshSnap != null) replaceTileSnapshot(freshSnap, targetId)
            else if (snapshotId == targetId) scene.setTileSnapshot(lastTileSnapshot)
            else recycleTileSnapshot()
        } else if (followLegacyAnchor) {
            scene.setIcon(returnIcon)
            scene.setTileSnapshot(null)
        } else {
            scene.clearBounds()
            scene.setIcon(returnIcon)
            scene.setTileSnapshot(null)
        }

        cancelMotionAnimator()
        cancelMaskAnimator()
        cancelFadeOut()
        resetSourceViews()
        resetDesktopLayer()
        resetActiveTile()
        cancelPendingReturnStart()

        sourceOnBoard = !drawerOpen
        if (sourceOnBoard) {
            collectWidgetOverlayLayers()
        } else {
            collectZoomTargets(followDrawerTarget?.pageView ?: home?.currentDrawerView() ?: root)
        }

        // Synchronously paint Frame 0 for both Layer A (if closeMaskEnabled) and Layer B.
        opening = false
        rawT = 0f
        easedP = 0f
        state = State.RETURNING
        submitted = false
        returnMotionDone = false
        val closeMaskEnabled = spec.closeMaskEnabled
        // Page-sheet styles (CENTER_SCALE / VERTICAL_SLIDE) drive their own full-timeline alpha;
        // never run a shorter maskAnimator that detaches maskLayer mid-flight (the root cause of
        // Close cutting off at 220ms and feeling 2x faster than Open!).
        val pageSheetClose = spec.effectiveCloseStyle == MotionStyle.CENTER_SCALE ||
            spec.effectiveCloseStyle == MotionStyle.VERTICAL_SLIDE
        val runCloseMaskTimer = closeMaskEnabled && !pageSheetClose
        returnMaskDone = !runCloseMaskTimer
        returnKeepPage = keepPage
        returnAfterCallback = afterReturn

        if (closeMaskEnabled) {
            maskAlpha = 1f
            attachMaskLayer()
            maskLayer.invalidate()
        } else {
            detachMaskLayer()
        }

        attachMotionLayer()
        val trackedTile = if (followLiveTile && liveTileId != null && snapshotId == liveTileId && lastTileSnapshot != null) liveTileId else null
        val f0 = scene.evaluate(w, h, dp, spec, false, 0f, 0f)
        applyFrameToDesktop(f0, trackedTile)
        motionLayer.invalidate()
        if (maskLayer.parent === root) maskLayer.invalidate()

        val activeCloseCurve = closeCurve
        val activeMaskDuration = spec.maskDurationMs
        val startAnim = object : Runnable {
            override fun run() {
                if (pendingReturnStart !== this) return
                pendingReturnStart = null
                if (state != State.RETURNING || motionAnimator != null || !active || activity.isFinishing || activity.isDestroyed) return
                if (!motionLayer.isShown || motionLayer.windowVisibility != View.VISIBLE || !root.hasWindowFocus()) {
                    awaitVisibleFrame(this)
                    return
                }
                startReturnAnimations()
            }

            private fun startReturnAnimations() {
                if (state != State.RETURNING || motionAnimator != null) return

                // Layer A (Independent Transition Surface Mask Animator): fades 1f -> 0f over maskDurationMs
                // for tile-following styles. Page-sheet styles keep maskLayer alive until motionAnimator finishes.
                if (runCloseMaskTimer) {
                    startMaskAnimation(1f, 0f, activeMaskDuration) {
                        returnMaskDone = true
                        maybeFinishReturn()
                    }
                }

                // Layer B (Independent Icon / Tile Motion Animator): glides over closeDurationMs.
                // Perceived-speed polish: returns feel slightly brisker (~18% shorter) while
                // the configured preset curve and MotionSpec-reported durations stay intact.
                animateMotion((spec.closeDurationMs() * 0.82f).toLong().coerceAtLeast(80L), frame = { t ->
                    rawT = t
                    easedP = activeCloseCurve.getInterpolation(t).coerceIn(0f, 1f)
                    if (spec.effectiveCloseStyle == MotionStyle.MODERN && t >= 0.72f && motionLayer.isClickable) {
                        motionLayer.isClickable = false
                    }
                    val f = scene.evaluate(w, h, dp, spec, false, rawT, easedP)
                    applyFrameToDesktop(f, trackedTile)
                    motionLayer.invalidate()
                    if (maskLayer.parent === root) maskLayer.invalidate()
                }) {
                    // Atomic zero-flash completion: restore resting tile & hide overlay BEFORE resetting state!
                    if (returnMaskDone) overlayDrawing = false
                    returnMotionDone = true
                    resetActiveTile()
                    resetDesktopLayer()
                    resetSourceViews()
                    detachMotionLayer()
                    if (returnMaskDone) detachMaskLayer()
                    rawT = 1f
                    easedP = 1f
                    maskLayer.isClickable = false
                    if (!returnMaskDone && maskLayer.parent === root) maskLayer.invalidate()
                    maybeFinishReturn()
                }
            }
        }
        awaitVisibleFrame(startAnim)
    }

    private fun awaitVisibleFrame(startAnim: Runnable) {
        pendingReturnStart = startAnim
        val vto = root.viewTreeObserver
        if (vto.isAlive) {
            val preDraw = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (pendingPreDraw !== this) return true
                    if (!root.isShown || root.windowVisibility != View.VISIBLE || !motionLayer.isLaidOut ||
                        !motionLayer.isShown || !root.hasWindowFocus()) return true
                    pendingPreDraw = null
                    val cur = root.viewTreeObserver
                    if (cur.isAlive) cur.removeOnPreDrawListener(this)
                    if (pendingReturnStart === startAnim && state == State.RETURNING) {
                        motionLayer.postOnAnimation(startAnim)
                    }
                    return true
                }
            }
            pendingPreDraw = preDraw
            vto.addOnPreDrawListener(preDraw)
            root.invalidate()
        } else {
            motionLayer.postOnAnimation(startAnim)
        }
    }

    fun resume(
        blocked: Boolean = false,
        returningToHome: Boolean = false,
        afterReturn: ((Boolean) -> Unit)? = null
    ) {
        this.blocked = blocked
        if (active) return
        active = true
        root.removeCallbacks(fallback)

        val wasWaiting = waitingForReturn
        val wasBackground = wentBackground
        val suppressNonHomeReturn = suppressNextReturn
        suppressNextReturn = false
        val savedReturnId = returnId
        val savedReturnPkg = returnPackage
        val savedFromDrawer = returnFromDrawer
        val lookback = if (stoppedAt > 0L) (SystemClock.uptimeMillis() - stoppedAt) + 15_000L else 120_000L
        waitingForReturn = false
        wentBackground = false
        stoppedAt = 0L
        returnId = null
        returnPackage = null
        returnFromDrawer = false

        val decision = lockGuard.onResume(
            nowMs = SystemClock.uptimeMillis(),
            blocked = blocked,
            allOff = off(),
            isInteractive = power.isInteractive,
            isKeyguardLocked = lock.isKeyguardLocked,
            unlockAnimEnabled = prefs.getBoolean("motion.unlock", FactoryDefaults.MOTION_UNLOCK_ENABLED),
            explicitAppLaunchWaiting = wasWaiting,
            returningToHome = returningToHome
        )

        val allowed = !blocked && !off() && power.isInteractive && !lock.isKeyguardLocked
        val unlockNow = allowed && decision.playUnlockEntrance
        val returnNow = allowed && !decision.suppressClose && !suppressNonHomeReturn &&
            !NativeMotionPolicy.isNativeClose(prefs) &&
            (wasWaiting || wasBackground) &&
            !unlockNow && NativeMotionPolicy.isCloseEnabled(prefs)

        when {
            unlockNow -> {
                clear()
                scene.release()
                lastIcon = null
                recycleTileSnapshot()
                if (returningToHome) (activity as? Home)?.dismissDrawerForReturn()
                afterReturn?.invoke(false)
                (activity as? Home)?.ensureDesktopVisible()
                playEntrance()
            }
            returnNow -> {
                returnHome(savedReturnId, savedReturnPkg, savedFromDrawer, returningToHome, lookback, afterReturn)
            }
            else -> {
                clear()
                scene.release()
                lastIcon = null
                recycleTileSnapshot()
                if (returningToHome) (activity as? Home)?.dismissDrawerForReturn()
                afterReturn?.invoke(false)
                (activity as? Home)?.ensureDesktopVisible()
            }
        }
    }

    fun pause() {
        active = false
        root.removeCallbacks(fallback)
        cancelPendingReturnStart()
        if (state == State.OPENING && !submitted) {
            stopAllAnimations()
            return
        }
        // Once launch is submitted (t >= 0.85f or LAUNCHED), hold overlay steady under the
        // cross-fading app window until onStop() confirms foreground handoff.
        if (submitted && (state == State.OPENING || state == State.LAUNCHED)) return
        clear()
    }

    /** Called from Home.onStop once the launcher window is completely obscured by the launched app. */
    fun stop() {
        overlayDrawing = false
        root.removeCallbacks(fallback)
        cancelPendingReturnStart()
        if (state == State.OPENING && !submitted) {
            stopAllAnimations()
            return
        }
        if (lockGuard.shouldSkipBackgroundArm(power.isInteractive, lock.isKeyguardLocked)) {
            waitingForReturn = false
            wentBackground = false
            stoppedAt = 0L
            returnId = null
            returnPackage = null
            returnFromDrawer = false
        } else {
            wentBackground = true
            stoppedAt = SystemClock.uptimeMillis()
        }
        cancelMotionAnimator()
        cancelMaskAnimator()
        cancelFadeOut()
        resetActiveTile()
        resetDesktopLayer()
        resetSourceViews()
        detachMotionLayer()
        detachMaskLayer()
        state = State.IDLE
        opening = false
        rawT = 0f
        easedP = 0f
        spec.forceCloseStyle = null
        returnMotionDone = true
        returnMaskDone = true
        returnAfterCallback = null
        if (!waitingForReturn) {
            scene.release()
            lastIcon = null
            recycleTileSnapshot()
        }
    }

    private fun playEntrance(continuous: Boolean = false, startProgress: Float = 0f) {
        if (off() || !prefs.getBoolean("motion.unlock", FactoryDefaults.MOTION_UNLOCK_ENABLED) || waitingForReturn || state != State.IDLE) return
        val keepSeed = continuous && lockScrubbing
        val preservedSeed = seed
        clear()
        scene.release()
        configure()
        seed = if (keepSeed) preservedSeed else System.nanoTime().toInt()
        val from = startProgress.coerceIn(0f, 0.92f)
        entranceContinuous = continuous
        entrance = from
        board.invalidate()
        (activity as? Home)?.redrawDrawer(immediate = true)
        val factor = if (continuous) 1.48f * (1f - from * 0.55f) else 1.45f
        val unlockMs = (spec.duration * factor).roundToInt().toLong().coerceIn(180L, 2400L)
        animateMotion(unlockMs, frame = { t ->
            entrance = from + (1f - from) * t
            board.invalidate()
            (activity as? Home)?.redrawDrawer(immediate = true)
        }) {
            entrance = 1f
            entranceContinuous = false
            lockScrubbing = false
            board.invalidate()
            (activity as? Home)?.redrawDrawer(immediate = true)
        }
    }

    fun scrubLockEntrance(dragFraction: Float) {
        if (off() || !prefs.getBoolean("motion.unlock", FactoryDefaults.MOTION_UNLOCK_ENABLED) || waitingForReturn || state != State.IDLE) return
        if (!lockScrubbing) {
            configure()
            seed = System.nanoTime().toInt()
            lockScrubbing = true
            entranceContinuous = true
        }
        entrance = (dragFraction.coerceIn(0f, 1f) * 0.28f)
        board.invalidate()
    }

    fun cancelLockEntrance() {
        if (!lockScrubbing) return
        lockScrubbing = false
        entranceContinuous = false
        entrance = 1f
        board.invalidate()
    }

    fun commitLockUnlock() {
        blocked = false
        val start = if (lockScrubbing) entrance else 0f
        playEntrance(continuous = true, startProgress = start)
    }

    fun playUnlockEntrance(continuous: Boolean = false) {
        blocked = false
        playEntrance(continuous)
    }

    /** Per-tile Canvas transform: handles source-tile hiding and unlock entrance waves. */
    fun transform(c: Canvas, rect: RectF, id: String, col: Int) {
        if (off()) return
        if (activeTileId == id) {
            if (activeTileAlpha <= 0.005f) {
                c.clipRect(0f, 0f, 0f, 0f)
                return
            }
            if (activeTileAlpha < 0.995f) {
                val margin = 0.20f * min(rect.width(), rect.height())
                c.saveLayerAlpha(
                    rect.left - margin, rect.top - margin, rect.right + margin,
                    rect.bottom + margin, (activeTileAlpha * 255f).toInt().coerceIn(0, 255)
                )
            }
        }
        if (entrance >= 1f) return
        enterTile(
            c, rect, id.hashCode(), col, seed, board.width.toFloat(),
            board.height.toFloat(), spec.entrance, entrance, unlockCurve, entranceContinuous
        )
    }

    fun settings() {
        panel?.dismiss()
        panel = MotionDialog(activity, prefs).also { it.show() }
    }

    fun closeSettings() {
        panel?.dismiss()
        panel = null
    }

    fun stopAllAnimations() {
        waitingForReturn = false
        wentBackground = false
        stoppedAt = 0L
        returnId = null
        returnPackage = null
        returnFromDrawer = false
        lockGuard.reset()
        anchor.setEmpty()
        clear()
        scene.release()
        lastIcon = null
        recycleTileSnapshot()
        (activity as? Home)?.ensureDesktopVisible()
    }

    fun destroy() {
        waitingForReturn = false
        wentBackground = false
        stoppedAt = 0L
        returnId = null
        returnPackage = null
        returnFromDrawer = false
        lockGuard.reset()
        active = false
        clear()
        scene.release()
        lastIcon = null
        recycleTileSnapshot()
        panel?.dismiss()
        panel = null
        runCatching { activity.unregisterReceiver(unlock) }
    }

    companion object {
        private const val LAUNCH_HANDOFF_FRACTION = 0.85f
        private const val OVERLAY_FALLBACK_MS = 900L
        private const val OVERLAY_FADEOUT_MS = 180L
    }
}
