package zes.grh.core.anim;

import android.content.SharedPreferences;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.TranslateAnimation;
import java.util.WeakHashMap;
import zes.grh.compat.Compat;

/**
 * API 8-safe View-level motion for the four top-level main panels: Control Center, the
 * Settings root screen, the Weather detail page and Music control.
 *
 * <p>Only the content view <em>above</em> the softkey bar is animated with a
 * {@link TranslateAnimation} / {@link AlphaAnimation}; the softkey bar is a sibling that
 * never moves, so there is no black block or white strip behind it, and the window keeps
 * its opaque theme surface throughout. Everything here is API 1 framework View animation
 * code, so no post-API-10 animator framework is referenced.</p>
 *
 * <p>Symmetric defaults come from {@link PanelMotionPolicy}: bottom slide-in and slide-out
 * at 220 ms. {@code motion.allOff} makes both directions instant. The exit callback runs
 * exactly once; repeated dismiss requests while an exit is running are ignored by the
 * caller through {@link #isExiting(View)}.</p>
 */
public final class PanelMotion {
    private static final WeakHashMap<View, Boolean> EXITING = new WeakHashMap<View, Boolean>();

    private PanelMotion() {}

    public static int openStyle(SharedPreferences p) {
        return PanelMotionPolicy.openStyle(p.getInt(PanelMotionPolicy.KEY_OPEN_STYLE,
                PanelMotionPolicy.DEFAULT_OPEN_STYLE));
    }

    public static int closeStyle(SharedPreferences p) {
        return PanelMotionPolicy.closeStyle(p.getInt(PanelMotionPolicy.KEY_CLOSE_STYLE,
                PanelMotionPolicy.DEFAULT_CLOSE_STYLE));
    }

    public static int duration(SharedPreferences p) {
        return PanelMotionPolicy.duration(p.getInt(PanelMotionPolicy.KEY_DURATION,
                PanelMotionPolicy.DEFAULT_DURATION));
    }

    public static boolean isExiting(View content) {
        return content != null && Boolean.TRUE.equals(EXITING.get(content));
    }

    private static int heightOf(View content) {
        int h = content.getHeight();
        if (h > 0) return h;
        h = content.getMeasuredHeight();
        if (h > 0) return h;
        DisplayMetrics dm = content.getResources().getDisplayMetrics();
        return dm != null && dm.heightPixels > 0 ? dm.heightPixels : 480;
    }

    /**
     * Slide/fade a top-level panel body into place after the dialog has been shown. Safe to
     * call once per {@code show()}; respects {@code motion.allOff} and the open style.
     */
    public static void enter(final View content, final SharedPreferences prefs) {
        if (content == null) return;
        EXITING.remove(content);
        content.clearAnimation();
        Compat.setViewAlpha(content, 1f);
        Compat.setViewTranslation(content, 0f, 0f);
        if (!Fx.enabled(prefs)) return;
        final int style = openStyle(prefs);
        final int ms = duration(prefs);
        if (style == PanelMotionPolicy.STYLE_INSTANT) return;
        // Wait one layout pass so the content height is known before translating from it.
        content.post(new Runnable() {
            @Override
            public void run() {
                if (isExiting(content)) return;
                Animation anim;
                if (style == PanelMotionPolicy.STYLE_FADE) {
                    anim = new AlphaAnimation(0f, 1f);
                } else {
                    anim = new TranslateAnimation(0f, 0f, heightOf(content), 0f);
                }
                anim.setDuration(ms);
                anim.setInterpolator(style == PanelMotionPolicy.STYLE_FADE
                        ? new LinearInterpolator() : new DecelerateInterpolator(1.6f));
                anim.setFillBefore(true);
                anim.setFillAfter(false);
                anim.setAnimationListener(new Animation.AnimationListener() {
                    @Override public void onAnimationStart(Animation a) {}
                    @Override public void onAnimationRepeat(Animation a) {}
                    @Override public void onAnimationEnd(Animation a) {
                        content.clearAnimation();
                        Compat.setViewAlpha(content, 1f);
                        Compat.setViewTranslation(content, 0f, 0f);
                    }
                });
                content.startAnimation(anim);
            }
        });
    }

    /**
     * Start the exit motion for a top-level panel body.
     *
     * @return true when an animation was started (the caller must <em>not</em> dismiss yet;
     *         {@code after} runs on the UI thread when the animation ends and should call
     *         the dialog's real dismiss). false when there is nothing to animate, in which
     *         case the caller should dismiss immediately.
     */
    public static boolean exit(final View content, final SharedPreferences prefs, final Runnable after) {
        if (content == null) return false;
        if (isExiting(content)) return true;
        content.clearAnimation();
        Compat.setViewAlpha(content, 1f);
        Compat.setViewTranslation(content, 0f, 0f);
        if (!Fx.enabled(prefs)) return false;
        final int style = closeStyle(prefs);
        if (style == PanelMotionPolicy.STYLE_INSTANT) return false;
        final int ms = duration(prefs);
        EXITING.put(content, Boolean.TRUE);
        Animation anim;
        if (style == PanelMotionPolicy.STYLE_FADE) {
            anim = new AlphaAnimation(1f, 0f);
        } else {
            anim = new TranslateAnimation(0f, 0f, 0f, heightOf(content));
        }
        anim.setDuration(ms);
        anim.setInterpolator(style == PanelMotionPolicy.STYLE_FADE
                ? new LinearInterpolator() : new DecelerateInterpolator(1.8f));
        anim.setFillAfter(true);
        anim.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation a) {}
            @Override public void onAnimationRepeat(Animation a) {}
            @Override public void onAnimationEnd(Animation a) {
                content.clearAnimation();
                Compat.setViewAlpha(content, 1f);
                Compat.setViewTranslation(content, 0f, 0f);
                EXITING.remove(content);
                if (after != null) after.run();
            }
        });
        content.startAnimation(anim);
        return true;
    }
}
