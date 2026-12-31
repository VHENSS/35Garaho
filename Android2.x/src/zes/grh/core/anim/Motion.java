package zes.grh.core.anim;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import java.util.ArrayList;
import org.json.JSONObject;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CubicBezier;
import zes.grh.core.grid.Board;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;

/**
 * Strictly decoupled transition engine:
 *   - Layer 0: Wallpaper micro-scale (used by zoom-through & fluid depth styles).
 *   - Layer 1: Desktop tile grid (grid transforms only where specified by active style).
 *   - Layer A (maskLayer + maskAnimator): Independent solid-color Transition Mask layer
 *     controlled by motion.openMaskEnabled / motion.closeMaskEnabled, stepless
 *     motion.maskDurationMs (0-1000 ms), and motion.maskColor. Never attached and draws ZERO
 *     pixels when the active mask toggle is OFF.
 *   - Layer B (motionLayer + motionAnimator): Independent Tile / Icon Motion layer
 *     supporting 6x6 independent Open/Close styles, independent 100-2000 ms Open/Close durations,
 *     0-48 dp window corner radius (plus constant-corner toggle), and cubic Bezier curves.
 *     Runs 100% independently and visibly whether the Transition Mask is ON or OFF.
 *
 * Launching smoothly hands off to the target app window at t = 0.85f via native cross-fade
 * (R.anim.app_enter_fade_in + R.anim.launcher_exit_hold), with zero onDraw() allocations.
 */
public final class Motion {
    public interface LaunchCallback {
        void launch(Bundle options);
    }

    public interface ReturnCallback {
        void onComplete(boolean keepPage);
    }

    private interface FrameCallback {
        void onFrame(float fraction);
    }

    private enum State { IDLE, OPENING, LAUNCHED, RETURNING }

    private static final float LAUNCH_HANDOFF_FRACTION = 0.85f;
    private static final long OVERLAY_FALLBACK_MS = 900L;
    private static final long OVERLAY_FADEOUT_MS = 180L;

    public final Activity activity;
    public final SharedPreferences prefs;
    public final FrameLayout root;
    public final View board;

    private final float dp;
    private final MotionScene scene = new MotionScene();
    private final RectF anchor = new RectF();
    private final RectF rootRect = new RectF();
    private final RectF rootIconRect = new RectF();
    private final RectF liveIconRect = new RectF();
    private final RectF drawerLocalRect = new RectF();
    private final RectF tmpLayerRect = new RectF();
    private final int[] rootLoc = new int[2];
    private final int[] sourceLoc = new int[2];
    private final ArrayList<View> zoomedViews = new ArrayList<View>(2);
    private final Interpolator fadeEase = new DecelerateInterpolator(1.6f);
    private final Interpolator maskEase = new DecelerateInterpolator(1.5f);
    private final Interpolator maskCloseEase = CubicBezier.create(0.50f, 0.0f, 0.72f, 1.0f);
    private final Interpolator linearEase = new LinearInterpolator();

    private MotionSpec spec;
    private Interpolator openCurve;
    private Interpolator closeCurve;
    private Interpolator unlockCurve;
    private float themeRadius = 0f;

    // Two strictly independent animators: Layer B (motionAnimator) and Layer A (maskAnimator).
    private AnimDriver motionAnimator = null;
    private AnimDriver maskAnimator = null;
    private AnimDriver fadeAnimator = null;
    private Compat.LayoutChangeListener pendingLayout = null;
    private Runnable pendingReturnStart = null;
    private ViewTreeObserver.OnPreDrawListener pendingPreDraw = null;

    private State state = State.IDLE;
    private boolean active = false;
    private boolean blocked = false;
    private boolean waitingForReturn = false;
    private final LockUnlockGuard lockGuard = new LockUnlockGuard();
    private float entrance = 1f;
    private boolean entranceContinuous = false;
    private boolean lockScrubbing = false;
    private int seed = 0;

    // Independent Layer B state (driven SOLELY by motionAnimator).
    private boolean opening = false;
    private float rawT = 0f;
    private float easedP = 0f;
    private boolean sourceOnBoard = true;

    // Independent Layer A state (driven SOLELY by maskAnimator).
    private float maskAlpha = 0f;
    /** Atomic draw gate: cleared to false + View.GONE BEFORE resetting frame state (zero 1-frame end flash). */
    private boolean overlayDrawing = false;

    // Parallel completion tracking for Return-to-Home (max(motionDuration, maskDuration)).
    private boolean returnMotionDone = true;
    private boolean returnMaskDone = true;
    private boolean returnKeepPage = false;
    private ReturnCallback returnAfterCallback = null;

    // Layer 0 (wallpaper) & Layer 1 (desktop grid) state written synchronously from MotionFrame.
    private float wallpaperScale = 1f;
    private boolean desktopLayerActive = false;
    private float desktopLayerScale = 1f;
    private float desktopLayerAlpha = 1f;
    private float desktopLayerPx = 0.5f;
    private float desktopLayerPy = 0.5f;

    // Source tile coordination.
    private String activeTileId = null;
    private float activeTileAlpha = 1f;
    private float activeIconAlpha = 1f;

    // Return tracking & icon/tile snapshot preservation.
    private MotionDialog panel = null;
    private String returnId = null;
    private String returnPackage = null;
    private boolean returnFromDrawer = false;
    private Bitmap lastIcon = null;
    private Bitmap lastTileSnapshot = null;
    private String snapshotId = null;
    private boolean wentBackground = false;
    private long stoppedAt = 0L;
    private boolean submitted = false;
    private boolean unlockReceiverRegistered = false;

    /** Layer A: Independent Transition Mask Surface View (below motionLayer). Never attached when OFF. */
    private final View maskLayer;

    /** Layer B: Independent Tile / Window Motion View (strictly above maskLayer). */
    private final View motionLayer;

    private final Runnable fallback = new Runnable() {
        @Override
        public void run() {
            if (active) {
                if ((motionLayer.getParent() == root || maskLayer.getParent() == root) && state == State.LAUNCHED) {
                    startOverlayFadeOut();
                } else {
                    stopAllAnimations();
                }
            }
        }
    };

    private final BroadcastReceiver unlock = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            long now = SystemClock.uptimeMillis();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                // API<=4 has no PowerManager.isScreenOn; broadcast state drives Compat.isScreenOn.
                Compat.notifyScreenOff(true);
                boolean recentlyStoppedWithoutLaunch = !active && !waitingForReturn
                        && stoppedAt > 0L && (now - stoppedAt) >= 0L && (now - stoppedAt) <= 2000L;
                if (lockGuard.onScreenOff(active || recentlyStoppedWithoutLaunch)) {
                    waitingForReturn = false;
                    wentBackground = false;
                    stoppedAt = 0L;
                    returnId = null;
                    returnPackage = null;
                    returnFromDrawer = false;
                }
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                // Screen is interactive again; the keyguard check covers the lockscreen itself.
                Compat.notifyScreenOff(false);
            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                Compat.notifyScreenOff(false);
                boolean unlockEnabled = !off() && prefs.getBoolean("motion.unlock", true);
                boolean playNow = lockGuard.onUserPresent(
                        now,
                        active,
                        blocked,
                        state == State.IDLE,
                        unlockEnabled
                );
                if (active) {
                    waitingForReturn = false;
                    wentBackground = false;
                    stoppedAt = 0L;
                    returnId = null;
                    returnPackage = null;
                    returnFromDrawer = false;
                }
                if (playNow) playEntrance(false, 0f);
            }
        }
    };

    public Motion(Activity activity, SharedPreferences prefs, FrameLayout root, View board) {
        this.activity = activity;
        this.prefs = prefs;
        this.root = root;
        this.board = board;
        this.dp = activity.getResources().getDisplayMetrics().density;
        this.spec = new MotionSpec(prefs);
        this.openCurve = spec.openCurveFor();
        this.closeCurve = spec.closeCurveFor();
        this.unlockCurve = spec.interpolator();

        this.maskLayer = new View(activity) {
            @Override
            protected void onDraw(Canvas canvas) {
                if (!overlayDrawing) return;
                scene.drawMaskSurface(canvas, (float) getWidth(), (float) getHeight(), dp, spec,
                        opening, rawT, easedP, maskAlpha);
            }
        };
        Compat.setFitsSystemWindows(this.maskLayer, false);
        this.maskLayer.setClickable(false);
        Compat.setImportantForAccessibility(this.maskLayer, View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        this.motionLayer = new View(activity) {
            @Override
            protected void onDraw(Canvas canvas) {
                if (!overlayDrawing) return;
                scene.drawMotion(canvas, (float) getWidth(), (float) getHeight(), dp, spec,
                        opening, rawT, easedP);
            }
        };
        Compat.setFitsSystemWindows(this.motionLayer, false);
        this.motionLayer.setClickable(true);
        Compat.setImportantForAccessibility(this.motionLayer, View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            activity.registerReceiver(unlock, filter);
            unlockReceiverRegistered = true;
        } catch (Throwable ignored) {}
    }

    private boolean isActivityGone() {
        return Compat.isActivityGone(activity);
    }

    private Home asHome() {
        return (activity instanceof Home) ? (Home) activity : null;
    }

    public boolean isOpening() {
        return state == State.OPENING;
    }

    public boolean isReturning() {
        return state == State.RETURNING;
    }

    public boolean isTransitioning() {
        return state == State.OPENING
                || (state == State.RETURNING && !returnMotionDone
                && !(spec.effectiveCloseStyle() == MotionStyle.MODERN && rawT >= 0.72f));
    }

    public boolean hasReturn() {
        return (waitingForReturn || wentBackground || state == State.RETURNING)
                && !lockGuard.isLockSuppressionArmed()
                && !off()
                && prefs.getBoolean("motion.closeEnabled", true);
    }

    public float tileAlpha(String id) {
        return (activeTileId != null && activeTileId.equals(id)) ? activeTileAlpha : 1f;
    }

    public float tileIconAlpha(String id) {
        return (activeTileId != null && activeTileId.equals(id) && !off()) ? activeIconAlpha : 1f;
    }

    private boolean off() {
        return prefs.getBoolean(Fx.ALL_OFF, false);
    }

    // Read all settings once per transition in configure(). A multi-key preference
    // edit must not rebuild the curves per key or mutate an in-flight transition.
    private void refreshSpec() {
        spec = new MotionSpec(prefs);
        openCurve = spec.openCurveFor();
        closeCurve = spec.closeCurveFor();
        unlockCurve = spec.interpolator();
    }

    /** Layer 0: subtle wallpaper scale (used by zoom-through & fluid depth styles). */
    public int applyWallpaperScale(Canvas c, float w, float h) {
        if (off() || wallpaperScale <= 1.0005f || w <= 0f || h <= 0f) return -1;
        int save = c.save();
        c.scale(wallpaperScale, wallpaperScale, w * 0.5f, h * 0.5f);
        return save;
    }

    /**
     * Layer 1: transform ONLY the desktop tile layer (called in Board.onDraw AFTER background/wallpaper)
     * so grid scaling never tears the wallpaper off screen edges. Allocates nothing.
     */
    public int applyDesktopReturn(Canvas c, float w, float h) {
        if (!desktopLayerActive || off() || w <= 0f || h <= 0f) return -1;
        int save;
        if (desktopLayerAlpha < 0.995f) {
            save = Compat.saveLayerAlpha(c, tmpLayerRect, 0f, 0f, w, h,
                    Compat.clamp(Math.round(desktopLayerAlpha * 255f), 0, 255));
        } else {
            save = c.save();
        }
        if (desktopLayerScale != 1f) {
            c.scale(desktopLayerScale, desktopLayerScale, w * desktopLayerPx, h * desktopLayerPy);
        }
        return save;
    }

    /** Compute the exact visual color of desktop tile modules (honoring theme, dark mode and per-tile opacity). */
    private int resolveTileSurface(Material theme, String tileId) {
        int face = theme.face;
        if (tileId != null) {
            try {
                String raw = prefs.getString("tile.opacity", "{}");
                JSONObject obj = new JSONObject(raw != null ? raw : "{}");
                if (obj.has(tileId)) {
                    int customAlpha = obj.optInt(tileId, -1);
                    if (customAlpha >= 0 && customAlpha <= 100) {
                        face = ColorMath.setAlphaComponent(face, customAlpha * 255 / 100);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return ColorMath.compositeColors(face, theme.base) | 0xff000000;
    }

    private void configure(String tileId) {
        refreshSpec();
        Material theme = new Material(prefs, dp, activity);
        int tileColor = resolveTileSurface(theme, tileId);
        scene.tileSurface = tileColor;
        scene.surface = spec.transitionMaskColor != MotionSpec.FOLLOW_THEME_COLOR
                ? spec.transitionMaskColor
                : tileColor;
        scene.accent = theme.accent;
        themeRadius = theme.radius;
        scene.fromRadius = themeRadius;
    }

    private Bundle noTransitionBundle() {
        return Compat.makeCustomAnimBundle(activity, 0, 0);
    }

    private Bundle crossFadeBundle() {
        return Compat.makeCustomAnimBundle(activity, R.anim.app_enter_fade_in, R.anim.launcher_exit_hold);
    }

    private boolean isOverlayChild(View child) {
        return child == motionLayer || child == maskLayer;
    }

    private void collectWidgetOverlayLayers() {
        resetSourceViews();
        int count = root.getChildCount();
        for (int i = 0; i < count; i++) {
            View child = root.getChildAt(i);
            if (child != board && !isOverlayChild(child) && child instanceof FrameLayout && !child.isClickable()) {
                zoomedViews.add(child);
            }
        }
    }

    private void collectZoomTargets(View source) {
        resetSourceViews();
        View top = source;
        while (top != null && top.getParent() != root) {
            ViewParent p = top.getParent();
            top = (p instanceof View) ? (View) p : null;
        }
        View primary = top != null ? top : board;
        zoomedViews.add(primary);
        if (primary == board) {
            int count = root.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = root.getChildAt(i);
                if (child != board && !isOverlayChild(child) && child instanceof FrameLayout && !child.isClickable()) {
                    zoomedViews.add(child);
                }
            }
        }
    }

    /** Apply evaluated MotionFrame outputs synchronously to Layer 0 & Layer 1 without allocating. */
    private void applyFrameToDesktop(MotionFrame f, String tileId) {
        wallpaperScale = f.wallpaperScale;

        if (f.gridActive) {
            if (sourceOnBoard) {
                desktopLayerActive = true;
                desktopLayerScale = Math.max(f.gridScale, 0.5f);
                desktopLayerAlpha = Compat.clamp(f.gridAlpha, 0f, 1f);
                desktopLayerPx = Compat.clamp(f.gridPivotX, 0f, 1f);
                desktopLayerPy = Compat.clamp(f.gridPivotY, 0f, 1f);
                for (int i = 0; i < zoomedViews.size(); i++) {
                    View v = zoomedViews.get(i);
                    if (v == board) continue;
                    Compat.setViewPivot(v, v.getWidth() * desktopLayerPx, v.getHeight() * desktopLayerPy);
                    Compat.setViewScale(v, desktopLayerScale, desktopLayerScale);
                    Compat.setViewAlpha(v, desktopLayerAlpha);
                }
            } else {
                // Launching from App Drawer: keep Drawer fully opaque so raw window background
                // never leaks through as an unintended dark veil when transition mask is OFF.
                desktopLayerActive = false;
                float s = Math.max(f.gridScale, 0.5f);
                float px = Compat.clamp(f.gridPivotX, 0f, 1f);
                float py = Compat.clamp(f.gridPivotY, 0f, 1f);
                for (int i = 0; i < zoomedViews.size(); i++) {
                    View v = zoomedViews.get(i);
                    Compat.setViewPivot(v, v.getWidth() * px, v.getHeight() * py);
                    Compat.setViewScale(v, s, s);
                    Compat.setViewAlpha(v, 1f);
                }
            }
        } else if (desktopLayerActive) {
            resetDesktopLayer();
            resetSourceViews();
        }

        Home home = asHome();
        if (tileId != null) {
            activeTileId = tileId;
            activeTileAlpha = f.hideSourceTile ? 0f : f.sourceTileAlpha;
            activeIconAlpha = f.sourceTileIconAlpha;
            if (sourceOnBoard && home != null) home.setHostedMotionAlpha(tileId, activeTileAlpha);
        }
        board.invalidate();
        if (!sourceOnBoard && home != null) home.redrawDrawer(true);
    }

    private void resetDesktopLayer() {
        boolean was = desktopLayerActive || wallpaperScale != 1f;
        wallpaperScale = 1f;
        desktopLayerActive = false;
        desktopLayerScale = 1f;
        desktopLayerAlpha = 1f;
        desktopLayerPx = 0.5f;
        desktopLayerPy = 0.5f;
        if (was) board.invalidate();
    }

    /** Convert src in source local coordinates into root overlay coordinates. */
    private void toRootRect(View source, RectF src, RectF dst) {
        dst.set(src);
        if (src.isEmpty() || source == root) return;
        if (Compat.isAttached(source) && Compat.isAttached(root)) {
            root.getLocationInWindow(rootLoc);
            source.getLocationInWindow(sourceLoc);
            dst.offset((float) (sourceLoc[0] - rootLoc[0]), (float) (sourceLoc[1] - rootLoc[1]));
        }
    }

    private void resetSourceViews() {
        for (int i = 0; i < zoomedViews.size(); i++) {
            View v = zoomedViews.get(i);
            Compat.setViewScale(v, 1f, 1f);
            Compat.setViewTranslation(v, 0f, 0f);
            Compat.setViewRotationY(v, 0f);
            Compat.setViewAlpha(v, 1f);
            if (v.getWidth() > 0 && v.getHeight() > 0) {
                Compat.setViewPivot(v, v.getWidth() * 0.5f, v.getHeight() * 0.5f);
            }
        }
        zoomedViews.clear();
    }

    private void resetActiveTile() {
        boolean had = activeTileId != null || activeTileAlpha != 1f || activeIconAlpha != 1f;
        Home home = asHome();
        if (activeTileId != null && home != null) {
            home.setHostedMotionAlpha(activeTileId, 1f);
        }
        activeTileId = null;
        activeTileAlpha = 1f;
        activeIconAlpha = 1f;
        if (had) {
            board.invalidate();
            if (home != null) home.redrawDrawer(true);
        }
    }

    private void replaceTileSnapshot(Bitmap next, String id) {
        Bitmap safe = (next != null && !next.isRecycled()) ? next : null;
        lastTileSnapshot = safe;
        scene.setTileSnapshot(safe);
        // A submitted hardware frame can still reference the old bitmap. Release ownership
        // without recycling memory that the render thread may still be using.
        snapshotId = (safe == null) ? null : id;
    }

    private void recycleTileSnapshot() {
        replaceTileSnapshot(null, null);
    }

    public void onWindowReady() {
        if (pendingPreDraw != null) root.invalidate();
    }

    private void cancelPendingReturnStart() {
        if (pendingLayout != null) {
            Compat.removeOnLayoutChangeListener(root, pendingLayout);
            pendingLayout = null;
        }
        ViewTreeObserver.OnPreDrawListener preDraw = pendingPreDraw;
        if (preDraw != null) {
            pendingPreDraw = null;
            ViewTreeObserver vto = root.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                vto.removeOnPreDrawListener(preDraw);
            }
        }
        Runnable pending = pendingReturnStart;
        if (pending != null) {
            pendingReturnStart = null;
            motionLayer.removeCallbacks(pending);
            root.removeCallbacks(pending);
        }
    }

    private void attachMaskLayer() {
        cancelFadeOut();
        overlayDrawing = true;
        maskLayer.setClickable(false);
        maskLayer.setVisibility(View.VISIBLE);
        Compat.setViewAlpha(maskLayer, 1f);
        if (maskLayer.getParent() == null) {
            root.addView(maskLayer, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        root.bringChildToFront(maskLayer);
        if (motionLayer.getParent() == root) root.bringChildToFront(motionLayer);
    }

    private void detachMaskLayer() {
        maskLayer.setVisibility(View.GONE);
        Compat.setViewAlpha(maskLayer, 1f);
        maskAlpha = 0f;
        if (maskLayer.getParent() == root) root.removeView(maskLayer);
    }

    private void attachMotionLayer() {
        cancelFadeOut();
        overlayDrawing = true;
        motionLayer.setClickable(true);
        motionLayer.setVisibility(View.VISIBLE);
        Compat.setViewAlpha(motionLayer, 1f);
        if (motionLayer.getParent() == null) {
            root.addView(motionLayer, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        root.bringChildToFront(motionLayer);
    }

    private void detachMotionLayer() {
        motionLayer.setVisibility(View.GONE);
        Compat.setViewAlpha(motionLayer, 1f);
        motionLayer.setClickable(true);
        if (motionLayer.getParent() == root) root.removeView(motionLayer);
    }

    private void cancelMaskAnimator() {
        AnimDriver old = maskAnimator;
        maskAnimator = null;
        if (old != null) old.cancel();
    }

    private void cancelMotionAnimator() {
        AnimDriver old = motionAnimator;
        motionAnimator = null;
        if (old != null) old.cancel();
    }

    private void cancelFadeOut() {
        AnimDriver old = fadeAnimator;
        fadeAnimator = null;
        if (old != null) old.cancel();
    }

    /** Start Layer A independent Mask animation (0..1000 ms, safe at 0 ms). */
    private void startMaskAnimation(float fromAlpha, float toAlpha, int durationMs, final Runnable onEnd) {
        cancelMaskAnimator();
        long safeMs = (long) Compat.clamp(durationMs, 0, MotionSpec.MAX_MASK_DURATION_MS);
        final float targetAlpha = Compat.clamp(toAlpha, 0f, 1f);
        if (safeMs == 0L) {
            maskAlpha = targetAlpha;
            if (maskAlpha > 0.002f) {
                attachMaskLayer();
                maskLayer.invalidate();
            } else {
                detachMaskLayer();
            }
            if (onEnd != null) onEnd.run();
            return;
        }
        maskAlpha = Compat.clamp(fromAlpha, 0f, 1f);
        attachMaskLayer();
        maskLayer.invalidate();
        final AnimDriver anim = AnimDriver.ofFloat(maskAlpha, targetAlpha)
                .setDuration(safeMs)
                .setInterpolator(toAlpha < fromAlpha ? maskCloseEase : maskEase);
        anim.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float fraction) {
                maskAlpha = Compat.clamp(value, 0f, 1f);
                maskLayer.invalidate();
            }
        });
        anim.setEndListener(new AnimDriver.EndListener() {
            @Override
            public void onEnd(boolean cancelled) {
                if (maskAnimator == anim) {
                    maskAnimator = null;
                    if (!cancelled) {
                        maskAlpha = targetAlpha;
                        if (maskAlpha <= 0.002f) detachMaskLayer();
                        else maskLayer.invalidate();
                        if (onEnd != null) onEnd.run();
                    }
                }
            }
        });
        maskAnimator = anim;
        anim.start();
    }

    /** Smoothly dissolve overlay layers if an app launch stalls or opens a translucent dialog. */
    private void startOverlayFadeOut() {
        cancelFadeOut();
        cancelMaskAnimator();
        if (motionLayer.getParent() != root && maskLayer.getParent() != root) return;
        final float startMotionA = Compat.getViewAlpha(motionLayer);
        final float startMaskA = Compat.getViewAlpha(maskLayer);
        final AnimDriver fade = AnimDriver.ofFloat(1f, 0f)
                .setDuration(OVERLAY_FADEOUT_MS)
                .setInterpolator(fadeEase);
        fade.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float fraction) {
                float k = Compat.clamp(value, 0f, 1f);
                if (motionLayer.getParent() == root) Compat.setViewAlpha(motionLayer, startMotionA * k);
                if (maskLayer.getParent() == root) Compat.setViewAlpha(maskLayer, startMaskA * k);
                if (activeTileId != null) {
                    float restore = Compat.clamp(1f - k, 0f, 1f);
                    if (activeTileAlpha < 1f) activeTileAlpha = restore;
                    if (activeIconAlpha < 1f) activeIconAlpha = restore;
                    board.invalidate();
                    if (!sourceOnBoard) {
                        Home home = asHome();
                        if (home != null) home.redrawDrawer(true);
                    }
                }
            }
        });
        fade.setEndListener(new AnimDriver.EndListener() {
            @Override
            public void onEnd(boolean cancelled) {
                if (fadeAnimator == fade) {
                    fadeAnimator = null;
                    if (!cancelled && state == State.LAUNCHED) {
                        resetDesktopLayer();
                        resetSourceViews();
                        resetActiveTile();
                        detachMotionLayer();
                        detachMaskLayer();
                        state = State.IDLE;
                        Home home = asHome();
                        if (home != null) home.ensureDesktopVisible();
                    }
                }
            }
        });
        fadeAnimator = fade;
        fade.start();
    }

    /** Start Layer B independent Motion animation (AnimDriver). */
    private void animateMotion(long durationMs, final FrameCallback frame, final Runnable complete) {
        cancelMotionAnimator();
        final AnimDriver next = AnimDriver.ofFloat(0f, 1f)
                .setDuration(Math.max(durationMs, 60L))
                .setInterpolator(linearEase);
        next.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float fraction) {
                if (frame != null) frame.onFrame(fraction);
            }
        });
        next.setEndListener(new AnimDriver.EndListener() {
            @Override
            public void onEnd(boolean cancelled) {
                if (motionAnimator == next) {
                    motionAnimator = null;
                    if (!cancelled && complete != null) complete.run();
                }
            }
        });
        motionAnimator = next;
        next.start();
    }

    private void clear() {
        overlayDrawing = false;
        root.removeCallbacks(fallback);
        cancelPendingReturnStart();
        cancelMotionAnimator();
        cancelMaskAnimator();
        cancelFadeOut();
        resetActiveTile();
        resetDesktopLayer();
        resetSourceViews();
        detachMotionLayer();
        detachMaskLayer();
        state = State.IDLE;
        opening = false;
        rawT = 0f;
        easedP = 0f;
        spec.forceCloseStyle = null;
        submitted = false;
        returnMotionDone = true;
        returnMaskDone = true;
        returnAfterCallback = null;
        lockScrubbing = false;
        entranceContinuous = false;
        if (entrance < 1f) {
            entrance = 1f;
            board.invalidate();
            Home home = asHome();
            if (home != null) home.redrawDrawer(true);
        }
    }

    /** Cancel only an uncommitted opening request. Never re-launch after Home, Back or lock. */
    public boolean cancelOpening() {
        if (state != State.OPENING || submitted) return false;
        stopAllAnimations();
        return true;
    }

    /** Remember an app launched without tile bounds (e.g. gesture/shortcut) so return can still animate. */
    public void rememberLaunched(String tileId, String packageName, boolean fromDrawer) {
        lockGuard.onAppLaunched();
        if (off() || !prefs.getBoolean("motion.closeEnabled", true)) return;
        waitingForReturn = true;
        returnId = tileId;
        returnPackage = packageName;
        returnFromDrawer = fromDrawer;
        anchor.setEmpty();
        scene.clearSource();
        recycleTileSnapshot();
        lastIcon = null;
    }

    public void open(
        RectF rect,
        RectF iconRect,
        final String tileId,
        View source,
        Bitmap icon,
        final String packageName,
        final LaunchCallback launch
    ) {
        if (state == State.OPENING || !active || isActivityGone()) return;
        clear();
        lockGuard.onAppLaunched();
        waitingForReturn = false;
        wentBackground = false;
        returnId = null;
        returnPackage = null;
        returnFromDrawer = false;
        configure(tileId);

        final View srcView = (source != null) ? source : board;
        boolean allOff = off();
        final float w = (float) root.getWidth();
        final float h = (float) root.getHeight();
        final boolean fromDrawer = srcView != board;
        Home home = asHome();
        // Keep the App Drawer logically open (preserving page, sort mode, and search) so Back
        // returns directly to the Drawer; settle any in-progress open animation before measuring.
        if (fromDrawer && home != null) home.settleOpenDrawer();
        toRootRect(srcView, rect, rootRect);
        toRootRect(srcView, (iconRect == null || iconRect.isEmpty()) ? rect : iconRect, rootIconRect);
        boolean validBounds = w > 0f && h > 0f && !rootRect.isEmpty();
        boolean playOpen = !allOff && validBounds && spec.openEnabled;
        final boolean trackReturn = !allOff && spec.closeEnabled;
        Bitmap safeIcon = (icon != null && !icon.isRecycled()) ? icon : null;
        lastIcon = trackReturn ? safeIcon : null;

        if (validBounds && (playOpen || trackReturn)) {
            anchor.set(rootRect.left / w, rootRect.top / h, rootRect.right / w, rootRect.bottom / h);
            scene.source(rootRect, rootIconRect, safeIcon, w, h);
            scene.fromRadius = Math.min(themeRadius, Math.min(rootRect.width(), rootRect.height()) * 0.5f);
            if (trackReturn && spec.effectiveCloseStyle().followsIcon && tileId != null && !rect.isEmpty()) {
                Bitmap snap = null;
                if (home != null) {
                    snap = fromDrawer
                            ? home.renderDrawerTileSnapshotById(tileId, rect)
                            : home.renderTileSnapshot(tileId, rect);
                }
                replaceTileSnapshot(snap, tileId);
            } else {
                recycleTileSnapshot();
            }
        } else {
            anchor.setEmpty();
            scene.clearSource();
            recycleTileSnapshot();
        }

        // Open-app animation disabled (or global all-off): zero overlay, zero mask, instant launch.
        if (!playOpen) {
            submitted = true;
            state = State.LAUNCHED;
            waitingForReturn = trackReturn;
            returnId = trackReturn ? tileId : null;
            returnPackage = trackReturn ? packageName : null;
            returnFromDrawer = trackReturn && fromDrawer;
            if (launch != null) launch.launch(noTransitionBundle());
            return;
        }

        // --- Strictly Decoupled Dual-Animator Opening Pipeline ---
        opening = true;
        rawT = 0f;
        easedP = 0f;
        state = State.OPENING;
        submitted = false;
        sourceOnBoard = (srcView == board);
        if (sourceOnBoard) {
            collectWidgetOverlayLayers();
        } else {
            collectZoomTargets(srcView);
        }

        // Layer A (Independent Transition Surface Mask): ONLY started when spec.openMaskEnabled == true!
        // Page-sheet styles drive their own alpha on motionAnimator without redundant maskAnimator invalidates.
        boolean pageSheetOpen = spec.openStyle == MotionStyle.CENTER_SCALE
                || spec.openStyle == MotionStyle.VERTICAL_SLIDE;
        if (spec.openMaskEnabled) {
            if (pageSheetOpen) {
                cancelMaskAnimator();
                maskAlpha = 1f;
                attachMaskLayer();
                maskLayer.invalidate();
            } else {
                startMaskAnimation(0f, 1f, spec.maskDurationMs, null);
            }
        } else {
            detachMaskLayer();
        }

        // Layer B (Independent Tile / Icon Motion): strictly above maskLayer on motionAnimator.
        attachMotionLayer();
        MotionFrame f0 = scene.evaluate(w, h, dp, spec, true, 0f, 0f);
        applyFrameToDesktop(f0, tileId);
        motionLayer.invalidate();
        if (maskLayer.getParent() == root) maskLayer.invalidate();

        final Runnable submitLaunchOnce = new Runnable() {
            @Override
            public void run() {
                if (submitted || !active || isActivityGone()) return;
                submitted = true;
                waitingForReturn = trackReturn;
                returnId = trackReturn ? tileId : null;
                returnPackage = trackReturn ? packageName : null;
                returnFromDrawer = trackReturn && fromDrawer;
                if (launch != null) launch.launch(crossFadeBundle());
            }
        };

        final Interpolator activeOpenCurve = openCurve;
        animateMotion(spec.openDurationMs(), new FrameCallback() {
            @Override
            public void onFrame(float t) {
                rawT = t;
                easedP = activeOpenCurve.getInterpolation(t);
                MotionFrame f = scene.evaluate(w, h, dp, spec, true, rawT, easedP);
                applyFrameToDesktop(f, tileId);
                motionLayer.invalidate();
                if (maskLayer.getParent() == root) maskLayer.invalidate();
                // Seamless cross-fade handoff near completion tail (0.85f) — never stalled by maskDurationMs!
                if (!submitted && t >= LAUNCH_HANDOFF_FRACTION) {
                    submitLaunchOnce.run();
                }
            }
        }, new Runnable() {
            @Override
            public void run() {
                if (!active || isActivityGone()) {
                    if (!submitted) stopAllAnimations();
                    return;
                }
                rawT = 1f;
                easedP = 1f;
                MotionFrame fEnd = scene.evaluate(w, h, dp, spec, true, 1f, 1f);
                applyFrameToDesktop(fEnd, tileId);
                motionLayer.invalidate();
                if (maskLayer.getParent() == root) maskLayer.invalidate();
                submitLaunchOnce.run();
                state = State.LAUNCHED;
                root.postDelayed(fallback, OVERLAY_FALLBACK_MS);
            }
        });
    }

    private Bitmap resolveReturnIcon(Home home, String targetId, String closingPkg, String savedPkg) {
        if (home != null && home.isWidgetTileId(targetId)) return null;
        if (home != null && targetId != null) {
            Bitmap live = home.iconForTile(targetId);
            if (live != null && !live.isRecycled()) return live;
        }
        if (home != null) {
            Bitmap byPkg = home.iconForPackage(closingPkg != null ? closingPkg : savedPkg);
            if (byPkg != null && !byPkg.isRecycled()) return byPkg;
        }
        return (lastIcon != null && !lastIcon.isRecycled()) ? lastIcon : null;
    }

    private void maybeFinishReturn() {
        if (state != State.RETURNING || !returnMotionDone || !returnMaskDone) return;
        ReturnCallback cb = returnAfterCallback;
        boolean keep = returnKeepPage;
        clear();
        scene.release();
        lastIcon = null;
        recycleTileSnapshot();
        if (cb != null) cb.onComplete(keep);
        Home home = asHome();
        if (home != null) home.ensureDesktopVisible();
    }

    private void returnHome(
        final String savedReturnId,
        final String savedReturnPkg,
        final boolean fromDrawer,
        final boolean returningToHome,
        final long lookbackMs,
        final ReturnCallback afterReturn
    ) {
        Home home = asHome();
        Board boardView = (board instanceof Board) ? (Board) board : null;
        if (returningToHome && home != null && home.isDrawerOpen()) {
            home.dismissDrawerForReturn();
        }
        if (home != null) home.ensureDesktopVisible();

        final float w = (float) root.getWidth();
        final float h = (float) root.getHeight();
        if (w <= 0f || h <= 0f) {
            // A recreated root may have no dimensions yet. A missing anchor is never a
            // reason to skip the two global transitions.
            clear();
            state = State.RETURNING;
            returnMotionDone = false;
            final Compat.LayoutChangeListener ready = new Compat.LayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int oldL, int oldT, int oldR, int oldB) {
                    if (pendingLayout != this || r <= l || b <= t) return;
                    Compat.removeOnLayoutChangeListener(root, this);
                    pendingLayout = null;
                    if (active && state == State.RETURNING) {
                        returnHome(savedReturnId, savedReturnPkg, fromDrawer, returningToHome, lookbackMs, afterReturn);
                    }
                }
            };
            pendingLayout = ready;
            Compat.addOnLayoutChangeListener(root, ready);
            root.requestLayout();
            return;
        }

        boolean drawerOpen = home != null && home.isDrawerOpen();
        AppReturnTracker.AppIdentity detected = AppReturnTracker.detectClosingApp(
                activity, activity.getPackageName(), lookbackMs);
        String detectedPkg = detected != null ? detected.packageName : null;
        String detectedCls = detected != null ? detected.className : null;
        Home.DrawerReturnTarget drawerTarget = null;
        if (drawerOpen) {
            drawerLocalRect.setEmpty();
            drawerTarget = home.resolveDrawerReturnTarget(
                    detectedPkg, detectedCls, savedReturnId, savedReturnPkg, drawerLocalRect);
        }
        String targetId;
        if (drawerOpen) {
            targetId = drawerTarget != null ? drawerTarget.tileId : savedReturnId;
        } else if (home != null) {
            targetId = home.resolveReturnTile(detectedPkg, detectedCls, savedReturnId, savedReturnPkg);
        } else {
            targetId = savedReturnId;
        }

        configure(targetId);

        // Smart return routing:
        // - Returning via Back into the open App Drawer: follow the live Drawer icon if visible on
        //   the active Drawer page; fall back to CENTER_SCALE when an icon-following style is chosen
        //   but the icon is off-page, filtered out, or uninstalled.
        // - Returning via Home onto the Desktop: apps with no matching Desktop tile close via CENTER_SCALE.
        boolean onHomeTile = !drawerOpen && targetId != null && boardView != null && boardView.hasTile(targetId);
        boolean forceCenterClose;
        if (drawerOpen) {
            forceCenterClose = spec.closeStyle.followsIcon && drawerTarget == null;
        } else {
            forceCenterClose = (fromDrawer && !onHomeTile) || (detected != null && targetId == null);
        }
        if (forceCenterClose) {
            spec.forceCloseStyle = MotionStyle.CENTER_SCALE;
            closeCurve = spec.closeCurveFor();
        }

        RectF followDesktopTile = null;
        Home.DrawerReturnTarget followDrawerTarget = null;
        boolean followLegacyAnchor = false;
        boolean keepPage = false;

        if (spec.effectiveCloseStyle().followsIcon && !forceCenterClose) {
            if (drawerOpen) {
                if (drawerTarget != null) {
                    followDrawerTarget = drawerTarget;
                }
            } else if (targetId != null && boardView != null && boardView.hasTile(targetId)) {
                float bw = (float) board.getWidth();
                float bh = (float) board.getHeight();
                RectF cur = boardView.visibleRect(targetId);
                boolean onCurrentPage = cur != null
                        && cur.centerX() >= 0f && cur.centerX() <= bw
                        && cur.centerY() >= 0f && cur.centerY() <= bh;
                if (onCurrentPage) {
                    followDesktopTile = cur;
                    keepPage = true;
                } else if (spec.followMode == MotionSpec.FOLLOW_FORCE && boardView.jumpTo(targetId)) {
                    RectF jumped = boardView.visibleRect(targetId);
                    if (jumped != null
                            && jumped.centerX() >= 0f && jumped.centerX() <= bw
                            && jumped.centerY() >= 0f && jumped.centerY() <= bh) {
                        followDesktopTile = jumped;
                        keepPage = true;
                    }
                }
            } else if (targetId != null && boardView == null && !anchor.isEmpty()) {
                followLegacyAnchor = true;
            }
        }

        Bitmap returnIcon = resolveReturnIcon(home, targetId, detectedPkg, savedReturnPkg);
        boolean followLiveTile = (followDesktopTile != null && targetId != null) || followDrawerTarget != null;
        String liveTileId = followDrawerTarget != null ? followDrawerTarget.tileId : targetId;
        if (followDrawerTarget != null && home != null) {
            toRootRect(followDrawerTarget.pageView, drawerLocalRect, rootRect);
            home.iconRectForDrawer(followDrawerTarget.span, drawerLocalRect, followDrawerTarget.showLabels, liveIconRect);
            toRootRect(followDrawerTarget.pageView, liveIconRect, rootIconRect);
            scene.updateDestination(rootRect, rootIconRect, w, h, themeRadius);
            scene.setIcon(returnIcon);
            // Capture fresh Drawer tile snapshot RIGHT BEFORE hiding the resting Drawer tile.
            Bitmap freshSnap = home.renderDrawerTileSnapshot(
                    followDrawerTarget.span, drawerLocalRect, followDrawerTarget.showLabels);
            if (freshSnap != null) {
                replaceTileSnapshot(freshSnap, followDrawerTarget.tileId);
            } else if (followDrawerTarget.tileId.equals(snapshotId)) {
                scene.setTileSnapshot(lastTileSnapshot);
            } else {
                recycleTileSnapshot();
            }
        } else if (followDesktopTile != null && targetId != null) {
            toRootRect(board, followDesktopTile, rootRect);
            RectF exactIcon = null;
            if (home != null) {
                home.iconRectFor(targetId, followDesktopTile, liveIconRect);
                toRootRect(board, liveIconRect, rootIconRect);
                exactIcon = rootIconRect;
            }
            scene.updateDestination(rootRect, exactIcon, w, h, themeRadius);
            scene.setIcon(returnIcon);
            // Capture fresh real-tile visual snapshot RIGHT BEFORE hiding the resting tile on Board.
            Bitmap freshSnap = home != null ? home.renderTileSnapshot(targetId, followDesktopTile) : null;
            if (freshSnap != null) {
                replaceTileSnapshot(freshSnap, targetId);
            } else if (targetId.equals(snapshotId)) {
                scene.setTileSnapshot(lastTileSnapshot);
            } else {
                recycleTileSnapshot();
            }
        } else if (followLegacyAnchor) {
            scene.setIcon(returnIcon);
            scene.setTileSnapshot(null);
        } else {
            scene.clearBounds();
            scene.setIcon(returnIcon);
            scene.setTileSnapshot(null);
        }

        cancelMotionAnimator();
        cancelMaskAnimator();
        cancelFadeOut();
        resetSourceViews();
        resetDesktopLayer();
        resetActiveTile();
        cancelPendingReturnStart();

        sourceOnBoard = !drawerOpen;
        if (sourceOnBoard) {
            collectWidgetOverlayLayers();
        } else {
            View drawerRoot = null;
            if (followDrawerTarget != null) drawerRoot = followDrawerTarget.pageView;
            else if (home != null) drawerRoot = home.currentDrawerView();
            collectZoomTargets(drawerRoot != null ? drawerRoot : root);
        }

        // Synchronously paint Frame 0 for both Layer A (if closeMaskEnabled) and Layer B.
        opening = false;
        rawT = 0f;
        easedP = 0f;
        state = State.RETURNING;
        submitted = false;
        returnMotionDone = false;
        boolean closeMaskEnabled = spec.closeMaskEnabled;
        // Page-sheet styles (CENTER_SCALE / VERTICAL_SLIDE) drive their own full-timeline alpha;
        // never run a shorter maskAnimator that detaches maskLayer mid-flight.
        boolean pageSheetClose = spec.effectiveCloseStyle() == MotionStyle.CENTER_SCALE
                || spec.effectiveCloseStyle() == MotionStyle.VERTICAL_SLIDE;
        final boolean runCloseMaskTimer = closeMaskEnabled && !pageSheetClose;
        returnMaskDone = !runCloseMaskTimer;
        returnKeepPage = keepPage;
        returnAfterCallback = afterReturn;

        if (closeMaskEnabled) {
            maskAlpha = 1f;
            attachMaskLayer();
            maskLayer.invalidate();
        } else {
            detachMaskLayer();
        }

        attachMotionLayer();
        final String trackedTile = (followLiveTile && liveTileId != null
                && liveTileId.equals(snapshotId) && lastTileSnapshot != null) ? liveTileId : null;
        MotionFrame f0 = scene.evaluate(w, h, dp, spec, false, 0f, 0f);
        applyFrameToDesktop(f0, trackedTile);
        motionLayer.invalidate();
        if (maskLayer.getParent() == root) maskLayer.invalidate();

        final Interpolator activeCloseCurve = closeCurve;
        final int activeMaskDuration = spec.maskDurationMs;
        final Runnable startAnim = new Runnable() {
            @Override
            public void run() {
                if (pendingReturnStart != this) return;
                pendingReturnStart = null;
                if (state != State.RETURNING || motionAnimator != null || !active || isActivityGone()) return;
                if (!motionLayer.isShown() || motionLayer.getWindowVisibility() != View.VISIBLE
                        || !root.hasWindowFocus()) {
                    awaitVisibleFrame(this);
                    return;
                }
                startReturnAnimations();
            }

            private void startReturnAnimations() {
                if (state != State.RETURNING || motionAnimator != null) return;

                // Layer A (Independent Transition Surface Mask Animator): fades 1f -> 0f over maskDurationMs
                // for tile-following styles. Page-sheet styles keep maskLayer alive until motionAnimator finishes.
                if (runCloseMaskTimer) {
                    startMaskAnimation(1f, 0f, activeMaskDuration, new Runnable() {
                        @Override
                        public void run() {
                            returnMaskDone = true;
                            maybeFinishReturn();
                        }
                    });
                }

                // Layer B (Independent Icon / Tile Motion Animator): glides over closeDurationMs.
                animateMotion(spec.closeDurationMs(), new FrameCallback() {
                    @Override
                    public void onFrame(float t) {
                        rawT = t;
                        easedP = Compat.clamp(activeCloseCurve.getInterpolation(t), 0f, 1f);
                        if (spec.effectiveCloseStyle() == MotionStyle.MODERN && t >= 0.72f && motionLayer.isClickable()) {
                            motionLayer.setClickable(false);
                        }
                        MotionFrame f = scene.evaluate(w, h, dp, spec, false, rawT, easedP);
                        applyFrameToDesktop(f, trackedTile);
                        motionLayer.invalidate();
                        if (maskLayer.getParent() == root) maskLayer.invalidate();
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        // Atomic zero-flash completion: restore resting tile & hide overlay BEFORE resetting state!
                        if (returnMaskDone) overlayDrawing = false;
                        returnMotionDone = true;
                        resetActiveTile();
                        resetDesktopLayer();
                        resetSourceViews();
                        detachMotionLayer();
                        if (returnMaskDone) detachMaskLayer();
                        rawT = 1f;
                        easedP = 1f;
                        maskLayer.setClickable(false);
                        if (!returnMaskDone && maskLayer.getParent() == root) maskLayer.invalidate();
                        maybeFinishReturn();
                    }
                });
            }
        };
        awaitVisibleFrame(startAnim);
    }

    private void awaitVisibleFrame(final Runnable startAnim) {
        pendingReturnStart = startAnim;
        ViewTreeObserver vto = root.getViewTreeObserver();
        if (vto != null && vto.isAlive()) {
            ViewTreeObserver.OnPreDrawListener preDraw = new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (pendingPreDraw != this) return true;
                    if (!root.isShown() || root.getWindowVisibility() != View.VISIBLE
                            || !Compat.isLaidOut(motionLayer)
                            || !motionLayer.isShown() || !root.hasWindowFocus()) {
                        return true;
                    }
                    pendingPreDraw = null;
                    ViewTreeObserver cur = root.getViewTreeObserver();
                    if (cur != null && cur.isAlive()) cur.removeOnPreDrawListener(this);
                    if (pendingReturnStart == startAnim && state == State.RETURNING) {
                        Compat.postOnAnimation(motionLayer, startAnim);
                    }
                    return true;
                }
            };
            pendingPreDraw = preDraw;
            vto.addOnPreDrawListener(preDraw);
            root.invalidate();
        } else {
            Compat.postOnAnimation(motionLayer, startAnim);
        }
    }

    public void resume() {
        resume(false, false, null);
    }

    public void resume(boolean blocked, boolean returningToHome, ReturnCallback afterReturn) {
        this.blocked = blocked;
        if (active) return;
        active = true;
        root.removeCallbacks(fallback);

        boolean wasWaiting = waitingForReturn;
        boolean wasBackground = wentBackground;
        String savedReturnId = returnId;
        String savedReturnPkg = returnPackage;
        boolean savedFromDrawer = returnFromDrawer;
        long lookback = stoppedAt > 0L ? (SystemClock.uptimeMillis() - stoppedAt) + 15000L : 120000L;
        waitingForReturn = false;
        wentBackground = false;
        stoppedAt = 0L;
        returnId = null;
        returnPackage = null;
        returnFromDrawer = false;

        boolean screenOn = Compat.isScreenOn(activity);
        boolean keyguardLocked = Compat.isKeyguardLocked(activity);
        LockUnlockGuard.ResumeDecision decision = lockGuard.onResume(
                SystemClock.uptimeMillis(),
                blocked,
                off(),
                screenOn,
                keyguardLocked,
                prefs.getBoolean("motion.unlock", true),
                wasWaiting,
                returningToHome
        );

        boolean allowed = !blocked && !off() && screenOn && !keyguardLocked;
        boolean unlockNow = allowed && decision.playUnlockEntrance;
        boolean returnNow = allowed && !decision.suppressClose && (wasWaiting || wasBackground)
                && !unlockNow && prefs.getBoolean("motion.closeEnabled", true);

        Home home = asHome();
        if (unlockNow) {
            clear();
            scene.release();
            lastIcon = null;
            recycleTileSnapshot();
            if (returningToHome && home != null) home.dismissDrawerForReturn();
            if (afterReturn != null) afterReturn.onComplete(false);
            if (home != null) home.ensureDesktopVisible();
            playEntrance(false, 0f);
        } else if (returnNow) {
            returnHome(savedReturnId, savedReturnPkg, savedFromDrawer, returningToHome, lookback, afterReturn);
        } else {
            clear();
            scene.release();
            lastIcon = null;
            recycleTileSnapshot();
            if (returningToHome && home != null) home.dismissDrawerForReturn();
            if (afterReturn != null) afterReturn.onComplete(false);
            if (home != null) home.ensureDesktopVisible();
        }
    }

    public void pause() {
        active = false;
        root.removeCallbacks(fallback);
        cancelPendingReturnStart();
        if (state == State.OPENING && !submitted) {
            stopAllAnimations();
            return;
        }
        // Once launch is submitted (t >= 0.85f or LAUNCHED), hold overlay steady under the
        // cross-fading app window until onStop() confirms foreground handoff.
        if (submitted && (state == State.OPENING || state == State.LAUNCHED)) return;
        clear();
    }

    /** Called from Home.onStop once the launcher window is completely obscured by the launched app. */
    public void stop() {
        overlayDrawing = false;
        root.removeCallbacks(fallback);
        cancelPendingReturnStart();
        if (state == State.OPENING && !submitted) {
            stopAllAnimations();
            return;
        }
        if (lockGuard.shouldSkipBackgroundArm(Compat.isScreenOn(activity), Compat.isKeyguardLocked(activity))) {
            waitingForReturn = false;
            wentBackground = false;
            stoppedAt = 0L;
            returnId = null;
            returnPackage = null;
            returnFromDrawer = false;
        } else {
            wentBackground = true;
            stoppedAt = SystemClock.uptimeMillis();
        }
        cancelMotionAnimator();
        cancelMaskAnimator();
        cancelFadeOut();
        resetActiveTile();
        resetDesktopLayer();
        resetSourceViews();
        detachMotionLayer();
        detachMaskLayer();
        state = State.IDLE;
        opening = false;
        rawT = 0f;
        easedP = 0f;
        spec.forceCloseStyle = null;
        returnMotionDone = true;
        returnMaskDone = true;
        returnAfterCallback = null;
        if (!waitingForReturn) {
            scene.release();
            lastIcon = null;
            recycleTileSnapshot();
        }
    }

    private void playEntrance(boolean continuous, float startProgress) {
        if (off() || !prefs.getBoolean("motion.unlock", true) || waitingForReturn || state != State.IDLE) return;
        boolean keepSeed = continuous && lockScrubbing;
        int preservedSeed = seed;
        clear();
        scene.release();
        configure(null);
        seed = keepSeed ? preservedSeed : (int) System.nanoTime();
        final float from = Compat.clamp(startProgress, 0f, 0.92f);
        entranceContinuous = continuous;
        entrance = from;
        board.invalidate();
        final Home home = asHome();
        if (home != null) home.redrawDrawer(true);
        float factor = continuous ? 1.48f * (1f - from * 0.55f) : 1.45f;
        long unlockMs = Compat.clamp((long) Math.round(spec.duration * factor), 180L, 2400L);
        animateMotion(unlockMs, new FrameCallback() {
            @Override
            public void onFrame(float t) {
                entrance = from + (1f - from) * t;
                board.invalidate();
                if (home != null) home.redrawDrawer(true);
            }
        }, new Runnable() {
            @Override
            public void run() {
                entrance = 1f;
                entranceContinuous = false;
                lockScrubbing = false;
                board.invalidate();
                if (home != null) home.redrawDrawer(true);
            }
        });
    }

    public void scrubLockEntrance(float dragFraction) {
        if (off() || !prefs.getBoolean("motion.unlock", true) || waitingForReturn || state != State.IDLE) return;
        if (!lockScrubbing) {
            configure(null);
            seed = (int) System.nanoTime();
            lockScrubbing = true;
            entranceContinuous = true;
        }
        entrance = Compat.clamp(dragFraction, 0f, 1f) * 0.28f;
        board.invalidate();
    }

    public void cancelLockEntrance() {
        if (!lockScrubbing) return;
        lockScrubbing = false;
        entranceContinuous = false;
        entrance = 1f;
        board.invalidate();
    }

    public void commitLockUnlock() {
        blocked = false;
        float start = lockScrubbing ? entrance : 0f;
        playEntrance(true, start);
    }

    public void playUnlockEntrance() {
        playUnlockEntrance(false);
    }

    public void playUnlockEntrance(boolean continuous) {
        blocked = false;
        playEntrance(continuous, 0f);
    }

    /** Per-tile Canvas transform: handles source-tile hiding and unlock entrance waves. */
    public void transform(Canvas c, RectF rect, String id, int col) {
        if (off()) return;
        if (activeTileId != null && activeTileId.equals(id)) {
            if (activeTileAlpha <= 0.005f) {
                c.clipRect(0f, 0f, 0f, 0f);
                return;
            }
            if (activeTileAlpha < 0.995f) {
                float margin = 0.20f * Math.min(rect.width(), rect.height());
                Compat.saveLayerAlpha(
                        c, tmpLayerRect,
                        rect.left - margin, rect.top - margin,
                        rect.right + margin, rect.bottom + margin,
                        Compat.clamp((int) (activeTileAlpha * 255f), 0, 255)
                );
            }
        }
        if (entrance >= 1f) return;
        MotionScene.enterTile(
                c, rect, id.hashCode(), col, seed, (float) board.getWidth(),
                (float) board.getHeight(), spec.entrance, entrance, unlockCurve, entranceContinuous
        );
    }

    public void settings() {
        if (panel != null) panel.dismiss();
        panel = new MotionDialog(activity, prefs);
        panel.show();
    }

    public void closeSettings() {
        if (panel != null) {
            panel.dismiss();
            panel = null;
        }
    }

    public void stopAllAnimations() {
        waitingForReturn = false;
        wentBackground = false;
        stoppedAt = 0L;
        returnId = null;
        returnPackage = null;
        returnFromDrawer = false;
        lockGuard.reset();
        anchor.setEmpty();
        clear();
        scene.release();
        lastIcon = null;
        recycleTileSnapshot();
        Home home = asHome();
        if (home != null) home.ensureDesktopVisible();
    }

    public void destroy() {
        waitingForReturn = false;
        wentBackground = false;
        stoppedAt = 0L;
        returnId = null;
        returnPackage = null;
        returnFromDrawer = false;
        lockGuard.reset();
        active = false;
        clear();
        scene.release();
        lastIcon = null;
        recycleTileSnapshot();
        if (panel != null) {
            panel.dismiss();
            panel = null;
        }
        if (unlockReceiverRegistered) {
            unlockReceiverRegistered = false;
            try {
                activity.unregisterReceiver(unlock);
            } catch (Throwable ignored) {}
        }
    }
}
