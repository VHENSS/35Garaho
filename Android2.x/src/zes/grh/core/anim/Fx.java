package zes.grh.core.anim;

import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import java.util.WeakHashMap;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.Compat;

/**
 * Small, reusable motion helpers. Every helper checks the single {@code motion.allOff}
 * master switch first, so older per-feature switches keep their values while a slow
 * device can make feedback and transitions instantaneous everywhere.
 */
public final class Fx {
    public static final String ALL_OFF = "motion.allOff";

    private static final Interpolator EASE = new DecelerateInterpolator(1.8f);
    private static final Interpolator PRESS_EASE = new DecelerateInterpolator();
    private static final WeakHashMap<View, ViewAnimState> STATES = new WeakHashMap<View, ViewAnimState>();

    private static final class ViewAnimState {
        AnimDriver pressAnim;
        AnimDriver enterAnim;
        float scale = 1f;
    }

    private Fx() {}

    private static ViewAnimState stateFor(View v) {
        ViewAnimState s = STATES.get(v);
        if (s == null) {
            s = new ViewAnimState();
            STATES.put(v, s);
        }
        return s;
    }

    public static boolean enabled(SharedPreferences prefs) {
        return prefs == null || !prefs.getBoolean(ALL_OFF, false);
    }

    /**
     * Subtle touch-down compression with default 0.97f scale.
     */
    public static void press(View view, SharedPreferences prefs) {
        press(view, prefs, 0.97f);
    }

    /**
     * Subtle touch-down compression for rows, chips, buttons and switches. The listener
     * always returns false so the view's own click, long-press, ripple and scrolling are
     * untouched. When all animations are off the scale is reset immediately.
     */
    public static void press(final View view, final SharedPreferences prefs, final float scale) {
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(final View v, MotionEvent e) {
                final ViewAnimState st = stateFor(v);
                if (!enabled(prefs)) {
                    if (st.pressAnim != null) {
                        st.pressAnim.cancel();
                        st.pressAnim = null;
                    }
                    st.scale = 1f;
                    Compat.setViewScale(v, 1f, 1f);
                    return false;
                }
                int action = Compat.getActionMasked(e);
                if (action == MotionEvent.ACTION_DOWN) {
                    if (st.pressAnim != null) {
                        st.pressAnim.cancel();
                        st.pressAnim = null;
                    }
                    final AnimDriver anim = AnimDriver.ofFloat(st.scale, scale)
                        .setDuration(80L)
                        .setInterpolator(PRESS_EASE)
                        .setUpdateListener(new AnimDriver.UpdateListener() {
                            @Override
                            public void onUpdate(float value, float fraction) {
                                st.scale = value;
                                Compat.setViewScale(v, value, value);
                            }
                        })
                        .setEndListener(new AnimDriver.EndListener() {
                            @Override
                            public void onEnd(boolean cancelled) {
                                st.pressAnim = null;
                                if (!cancelled) {
                                    st.scale = scale;
                                    Compat.setViewScale(v, scale, scale);
                                }
                            }
                        });
                    st.pressAnim = anim;
                    anim.start();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (st.pressAnim != null) {
                        st.pressAnim.cancel();
                        st.pressAnim = null;
                    }
                    final AnimDriver anim = AnimDriver.ofFloat(st.scale, 1f)
                        .setDuration(130L)
                        .setInterpolator(PRESS_EASE)
                        .setUpdateListener(new AnimDriver.UpdateListener() {
                            @Override
                            public void onUpdate(float value, float fraction) {
                                st.scale = value;
                                Compat.setViewScale(v, value, value);
                            }
                        })
                        .setEndListener(new AnimDriver.EndListener() {
                            @Override
                            public void onEnd(boolean cancelled) {
                                st.pressAnim = null;
                                if (!cancelled) {
                                    st.scale = 1f;
                                    Compat.setViewScale(v, 1f, 1f);
                                }
                            }
                        });
                    st.pressAnim = anim;
                    anim.start();
                }
                return false;
            }
        });
    }

    /** Gentle fade/scale for a sheet or panel root (defaults: 0.985f, 180ms, 0px). */
    public static void enter(View view, SharedPreferences prefs) {
        enter(view, prefs, 0.985f, 180L, 0f);
    }

    /** Gentle fade/scale for a sheet or panel root (defaults: 180ms, 0px). */
    public static void enter(View view, SharedPreferences prefs, float fromScale) {
        enter(view, prefs, fromScale, 180L, 0f);
    }

    /** Gentle fade/scale for a sheet or panel root (default translationY: 0px). */
    public static void enter(View view, SharedPreferences prefs, float fromScale, long duration) {
        enter(view, prefs, fromScale, duration, 0f);
    }

    /** Gentle fade/scale for a sheet or panel root. Skipped entirely when allOff is on. */
    public static void enter(
        final View view,
        SharedPreferences prefs,
        final float fromScale,
        long duration,
        final float translationY
    ) {
        final ViewAnimState st = stateFor(view);
        if (st.enterAnim != null) {
            st.enterAnim.cancel();
            st.enterAnim = null;
        }
        if (!enabled(prefs)) {
            st.scale = 1f;
            Compat.setViewAlpha(view, 1f);
            Compat.setViewScale(view, 1f, 1f);
            Compat.setViewTranslation(view, 0f, 0f);
            return;
        }
        st.scale = fromScale;
        Compat.setViewAlpha(view, 0f);
        Compat.setViewScale(view, fromScale, fromScale);
        if (translationY != 0f) {
            Compat.setViewTranslation(view, 0f, translationY);
        }
        final AnimDriver anim = AnimDriver.ofFloat(0f, 1f)
            .setDuration(duration)
            .setInterpolator(EASE)
            .setUpdateListener(new AnimDriver.UpdateListener() {
                @Override
                public void onUpdate(float value, float fraction) {
                    float s = fromScale + (1f - fromScale) * value;
                    st.scale = s;
                    Compat.setViewAlpha(view, value);
                    Compat.setViewScale(view, s, s);
                    if (translationY != 0f) {
                        Compat.setViewTranslation(view, 0f, translationY * (1f - value));
                    }
                }
            })
            .setEndListener(new AnimDriver.EndListener() {
                @Override
                public void onEnd(boolean cancelled) {
                    st.enterAnim = null;
                    if (!cancelled) {
                        st.scale = 1f;
                        Compat.setViewAlpha(view, 1f);
                        Compat.setViewScale(view, 1f, 1f);
                        if (translationY != 0f) {
                            Compat.setViewTranslation(view, 0f, 0f);
                        }
                    }
                }
            });
        st.enterAnim = anim;
        anim.start();
    }

    /** Cancel any press or enter animations in a subtree and restore their resting scale. */
    public static void cancelAll(View root) {
        if (root == null) return;
        ViewAnimState st = STATES.get(root);
        if (st != null) {
            if (st.pressAnim != null) {
                st.pressAnim.cancel();
                st.pressAnim = null;
            }
            if (st.enterAnim != null) {
                st.enterAnim.cancel();
                st.enterAnim = null;
            }
            st.scale = 1f;
        }
        Compat.setViewScale(root, 1f, 1f);
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                cancelAll(vg.getChildAt(i));
            }
        }
    }
}
