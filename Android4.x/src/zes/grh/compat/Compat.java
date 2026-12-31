package zes.grh.compat;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ComponentCallbacks;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.method.ArrowKeyMovementMethod;
import android.text.method.TransformationMethod;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckedTextView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Shared Legacy Android Framework compatibility shim (Android 2.x / 4.x builds, API 8–19).
 *
 * <p>Framework members introduced after API 4/10 are reached through reflection with safe
 * fallbacks so the shared pure-Java sources run cleanly across older Dalvik runtimes without
 * direct references to unavailable APIs.</p>
 */
public final class Compat {
    public static final int TIER_API = 4;
    public static final boolean LOW_RAM = true;
    public static final int MAX_ICON_PX = 48;
    public static final int MAX_BLUR_SCALE = 6;
    public static final boolean HAS_CALENDAR_CONTRACT = false;
    public static final boolean HAS_WALLPAPER_MANAGER = false;
    public static final boolean HAS_MULTITOUCH = false;
    public static final boolean HAS_DRAG_AND_DROP = false;
    public static final boolean HAS_OVERRIDE_TRANSITION = false;

    /**
     * Locale.ROOT is API 9 / Java 6; an empty-language, empty-country Locale is the same
     * root locale value on every Dalvik version. Used for case folding and formatting.
     */
    public static final Locale ROOT = new Locale("", "");

    private static volatile boolean screenOffFlag = false;

    /*
     * Framework accessors introduced after API 10 are reached only through reflection: the
     * lookups return null on older Dalvik, which then takes the API<=10 fallback. No method
     * descriptor above the tier is ever emitted into the dex.
     */
    private static final Method VIEW_POST_ON_ANIMATION = lookupMethod(View.class, "postOnAnimation", Runnable.class);
    private static final Method VIEW_POST_INVALIDATE_ON_ANIMATION = lookupMethod(View.class, "postInvalidateOnAnimation");
    private static final Method VIEW_SET_IMPORTANT_FOR_ACCESSIBILITY = lookupMethod(View.class, "setImportantForAccessibility", int.class);
    private static final Method VIEW_GENERATE_VIEW_ID = lookupMethod(View.class, "generateViewId");
    private static final Method ACTIVITY_IS_DESTROYED = lookupMethod(Activity.class, "isDestroyed");
    private static final Method KEYGUARD_IS_KEYGUARD_LOCKED = lookupMethod(KeyguardManager.class, "isKeyguardLocked");
    private static final Method CONTEXT_CREATE_CONFIGURATION_CONTEXT = lookupMethod(Context.class,
            "createConfigurationContext", Configuration.class);
    private static final Method ACTIVITY_START_ACTIVITY_OPTIONS = lookupMethod(Activity.class,
            "startActivity", Intent.class, Bundle.class);
    private static final Method ACTIVITY_OPTIONS_MAKE_CUSTOM_ANIMATION = lookupStaticMethod(
            "android.app.ActivityOptions", "makeCustomAnimation", Context.class, int.class, int.class);
    private static final Method ACTIVITY_OPTIONS_TO_BUNDLE = lookupStaticMethod(
            "android.app.ActivityOptions", "toBundle");
    private static final Method PAINT_GET_TEXT_LOCALE = lookupMethod(Paint.class, "getTextLocale");
    private static final Method PAINT_SET_TEXT_LOCALE = lookupMethod(Paint.class, "setTextLocale", Locale.class);
    private static final Method SEEKBAR_GET_THUMB = lookupMethod(SeekBar.class, "getThumb");
    private static final Method CHECKED_TEXT_VIEW_GET_CHECK_MARK = lookupMethod(CheckedTextView.class, "getCheckMarkDrawable");
    private static final Method SPINNER_SET_POPUP_BACKGROUND = lookupMethod(Spinner.class,
            "setPopupBackgroundDrawable", Drawable.class);
    private static final Method SPINNER_SET_DROP_DOWN_WIDTH = lookupMethod(Spinner.class, "setDropDownWidth", int.class);
    private static final Method SCROLL_VIEW_SET_OVER_SCROLL_MODE = lookupMethod(ScrollView.class,
            "setOverScrollMode", int.class);
    private static final Method INTENT_MAKE_MAIN_SELECTOR = lookupMethod(Intent.class,
            "makeMainSelectorActivity", String.class, String.class);
    private static final Method TEXT_VIEW_SET_COMPOUND_DRAWABLES_RELATIVE = lookupMethod(TextView.class,
            "setCompoundDrawablesRelative", Drawable.class, Drawable.class, Drawable.class, Drawable.class);
    private static final Method MARGIN_LAYOUT_PARAMS_SET_MARGIN_START = lookupMethod(ViewGroup.MarginLayoutParams.class,
            "setMarginStart", int.class);
    private static final Method INTENT_SET_SOURCE_BOUNDS = lookupMethod(Intent.class,
            "setSourceBounds", Rect.class);
    private static final Field CONFIG_UI_MODE = lookupField(Configuration.class, "uiMode");

    // --- post-API-10 view / window helpers (all reflective) --------------------------------
    private static final Method VIEW_SET_ALPHA = lookupMethod(View.class, "setAlpha", float.class);
    private static final Method VIEW_GET_ALPHA = lookupMethod(View.class, "getAlpha");
    private static final Method VIEW_SET_SCALE_X = lookupMethod(View.class, "setScaleX", float.class);
    private static final Method VIEW_SET_SCALE_Y = lookupMethod(View.class, "setScaleY", float.class);
    private static final Method VIEW_GET_SCALE_X = lookupMethod(View.class, "getScaleX");
    private static final Method VIEW_SET_PIVOT_X = lookupMethod(View.class, "setPivotX", float.class);
    private static final Method VIEW_SET_PIVOT_Y = lookupMethod(View.class, "setPivotY", float.class);
    private static final Method VIEW_SET_TRANSLATION_X = lookupMethod(View.class, "setTranslationX", float.class);
    private static final Method VIEW_SET_TRANSLATION_Y = lookupMethod(View.class, "setTranslationY", float.class);
    private static final Method VIEW_GET_TRANSLATION_X = lookupMethod(View.class, "getTranslationX");
    private static final Method VIEW_GET_TRANSLATION_Y = lookupMethod(View.class, "getTranslationY");
    private static final Method VIEW_SET_ROTATION_Y = lookupMethod(View.class, "setRotationY", float.class);
    private static final Method VIEW_GET_MATRIX = lookupMethod(View.class, "getMatrix");
    private static final Method VIEW_SET_LAYER_TYPE = lookupMethod(View.class, "setLayerType", int.class, Paint.class);
    private static final Method DRAWABLE_GET_ALPHA = lookupMethod(Drawable.class, "getAlpha");
    private static final Method VIEW_SET_SYSTEM_UI_VISIBILITY = lookupMethod(View.class, "setSystemUiVisibility", int.class);
    private static final Method VIEW_GET_SYSTEM_UI_VISIBILITY = lookupMethod(View.class, "getSystemUiVisibility");
    private static final Method VIEW_SET_FITS_SYSTEM_WINDOWS = lookupMethod(View.class, "setFitsSystemWindows", boolean.class);
    private static final Method VIEW_CAN_SCROLL_HORIZONTALLY = lookupMethod(View.class, "canScrollHorizontally", int.class);
    private static final Method VIEW_CAN_SCROLL_VERTICALLY = lookupMethod(View.class, "canScrollVertically", int.class);
    private static final Method CANVAS_IS_HARDWARE_ACCELERATED = lookupMethod(Canvas.class, "isHardwareAccelerated");
    private static final Method CAMERA_SET_LOCATION = lookupMethod(Camera.class, "setLocation",
            float.class, float.class, float.class);
    private static final Method TEXT_VIEW_SET_ALL_CAPS = lookupMethod(TextView.class, "setAllCaps", boolean.class);
    private static final Method TEXT_VIEW_SET_TEXT_IS_SELECTABLE = lookupMethod(TextView.class,
            "setTextIsSelectable", boolean.class);
    private static final Method WINDOW_SET_DIM_AMOUNT = lookupMethod(Window.class, "setDimAmount", float.class);
    private static final Method ACTIVITY_RECREATE = lookupMethod(Activity.class, "recreate");
    private static final Method CONTEXT_REGISTER_COMPONENT_CALLBACKS = lookupMethod(Context.class,
            "registerComponentCallbacks", ComponentCallbacks.class);
    private static final Method CONTEXT_UNREGISTER_COMPONENT_CALLBACKS = lookupMethod(Context.class,
            "unregisterComponentCallbacks", ComponentCallbacks.class);
    private static final Field CONFIG_SCREEN_WIDTH_DP = lookupField(Configuration.class, "screenWidthDp");
    private static final Field CONFIG_SCREEN_HEIGHT_DP = lookupField(Configuration.class, "screenHeightDp");
    private static final Class<?> ATTACH_LISTENER_CLASS = lookupClass("android.view.View$OnAttachStateChangeListener");
    private static final Method VIEW_ADD_ATTACH_LISTENER = ATTACH_LISTENER_CLASS == null ? null
            : lookupMethod(View.class, "addOnAttachStateChangeListener", ATTACH_LISTENER_CLASS);
    private static final Method VIEW_REMOVE_ATTACH_LISTENER = ATTACH_LISTENER_CLASS == null ? null
            : lookupMethod(View.class, "removeOnAttachStateChangeListener", ATTACH_LISTENER_CLASS);
    private static final Class<?> ADAPTER_VIEW_ANIMATOR = lookupClass("android.widget.AdapterViewAnimator");

    private static final Object VIEW_ID_LOCK = new Object();
    private static int sNextGeneratedId = 1;

    private static final Object LISTENER_LOCK = new Object();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    // API<=10 stores that stand in for the missing View transform properties.
    private static final WeakHashMap<View, Float> VIEW_ALPHA_FALLBACK = new WeakHashMap<View, Float>();
    private static final WeakHashMap<View, Integer> BG_BASE_ALPHA = new WeakHashMap<View, Integer>();
    private static final WeakHashMap<View, float[]> VIEW_SCALE_FALLBACK = new WeakHashMap<View, float[]>();
    private static final WeakHashMap<View, float[]> VIEW_TRANSLATION_FALLBACK = new WeakHashMap<View, float[]>();

    private static final WeakHashMap<View, HashMap<LayoutChangeListener, LayoutWatcher>> LAYOUT_WATCHERS =
            new WeakHashMap<View, HashMap<LayoutChangeListener, LayoutWatcher>>();
    private static final WeakHashMap<View, HashMap<AttachStateListener, Object>> ATTACH_PROXIES =
            new WeakHashMap<View, HashMap<AttachStateListener, Object>>();
    private static final WeakHashMap<View, ArrayList<AttachStateListener>> ATTACH_POLL_LISTS =
            new WeakHashMap<View, ArrayList<AttachStateListener>>();
    private static final WeakHashMap<View, AttachPoller> ATTACH_POLLERS =
            new WeakHashMap<View, AttachPoller>();

    private static Method lookupMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method lookupStaticMethod(String ownerName, String name, Class<?>... params) {
        try {
            return Class.forName(ownerName).getMethod(name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field lookupField(Class<?> owner, String name) {
        try {
            return owner.getField(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Class<?> lookupClass(String name) {
        try {
            return Class.forName(name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void apply(SharedPreferences.Editor editor) {
        if (editor != null) editor.commit();
    }

    private Compat() {}

    // ---------------------------------------------------------------------------------------
    // Generic device state
    // ---------------------------------------------------------------------------------------

    public static void notifyScreenOff(boolean off) {
        screenOffFlag = off;
    }

    /**
     * API&lt;=4 has no PowerManager.isScreenOn (API 7). Screen state is tracked from the
     * ACTION_SCREEN_OFF / ACTION_SCREEN_ON / ACTION_USER_PRESENT broadcasts instead; the
     * keyguard lock flag (inKeyguardRestrictedInputMode, API 1) covers the lockscreen.
     */
    public static boolean isScreenOn(Context ctx) {
        return !screenOffFlag;
    }

    @SuppressWarnings("deprecation")
    public static boolean isKeyguardLocked(Context ctx) {
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null) return false;
            if (KEYGUARD_IS_KEYGUARD_LOCKED != null) {
                Object locked = KEYGUARD_IS_KEYGUARD_LOCKED.invoke(km);
                if (locked instanceof Boolean) return ((Boolean) locked).booleanValue();
            }
            return km.inKeyguardRestrictedInputMode();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * System night-mode detection. Configuration.uiMode is API 8, so it is read reflectively;
     * Android 1.6 has no system night mode concept and always reports light.
     */
    public static boolean isSystemNight(Context ctx) {
        if (CONFIG_UI_MODE == null) return false;
        try {
            Configuration cfg = null;
            if (ctx != null && ctx.getResources() != null) {
                cfg = ctx.getResources().getConfiguration();
            }
            if (cfg == null) cfg = Resources.getSystem().getConfiguration();
            if (cfg == null) return false;
            int ui = CONFIG_UI_MODE.getInt(cfg);
            return (ui & 0x30) == 0x20; // UI_MODE_NIGHT_MASK / UI_MODE_NIGHT_YES
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    public static void setBackground(View v, Drawable d) {
        if (v == null) return;
        v.setBackgroundDrawable(d);
        BG_BASE_ALPHA.remove(v);
    }

    public static void postOnAnimation(View v, Runnable r) {
        if (v == null || r == null) return;
        if (VIEW_POST_ON_ANIMATION != null) {
            try {
                VIEW_POST_ON_ANIMATION.invoke(v, r);
                return;
            } catch (Throwable ignored) {}
        }
        v.postDelayed(r, 16L);
    }

    public static void postInvalidateOnAnimation(View v) {
        if (v == null) return;
        if (VIEW_POST_INVALIDATE_ON_ANIMATION != null) {
            try {
                VIEW_POST_INVALIDATE_ON_ANIMATION.invoke(v);
                return;
            } catch (Throwable ignored) {}
        }
        v.postInvalidate();
    }

    public static void applyPrefs(SharedPreferences.Editor editor) {
        // SharedPreferences.Editor.apply() is API 9; commit() is API 1 and is synchronous.
        if (editor != null) editor.commit();
    }

    public static Bundle makeCustomAnimBundle(Context ctx, int enterAnim, int exitAnim) {
        if (ACTIVITY_OPTIONS_MAKE_CUSTOM_ANIMATION != null && ACTIVITY_OPTIONS_TO_BUNDLE != null) {
            try {
                Object options = ACTIVITY_OPTIONS_MAKE_CUSTOM_ANIMATION.invoke(
                        null, ctx, Integer.valueOf(enterAnim), Integer.valueOf(exitAnim));
                if (options != null) {
                    return (Bundle) ACTIVITY_OPTIONS_TO_BUNDLE.invoke(options);
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static void startActivityCompat(Activity a, Intent intent, Bundle options) {
        if (a == null || intent == null) return;
        if (options != null && ACTIVITY_START_ACTIVITY_OPTIONS != null) {
            try {
                ACTIVITY_START_ACTIVITY_OPTIONS.invoke(a, intent, options);
                return;
            } catch (Throwable ignored) {}
        }
        a.startActivity(intent);
    }

    /**
     * Intent.setSourceBounds is API 7. The bounds are an animation hint only; on older
     * platforms the launch simply proceeds without them.
     */
    public static void setSourceBounds(Intent intent, Rect bounds) {
        if (intent == null || bounds == null || INTENT_SET_SOURCE_BOUNDS == null) return;
        try {
            INTENT_SET_SOURCE_BOUNDS.invoke(intent, bounds);
        } catch (Throwable ignored) {}
    }

    /**
     * AlertDialog.setOnShowListener is API 8. On API&lt;=4 the button listeners are wired
     * right after show() has installed the dialog window; posting defers them one main-loop
     * turn so the buttons and their text are fully laid out first.
     */
    public static void afterShown(final AlertDialog dialog, final Runnable action) {
        if (dialog == null || action == null) return;
        MAIN_HANDLER.post(new Runnable() {
            @Override
            public void run() {
                try {
                    action.run();
                } catch (Throwable ignored) {}
            }
        });
    }

    /** java.io.IOException(String, Throwable) is API 9 / Java 6; initCause is API 1. */
    public static IOException ioException(String message, Throwable cause) {
        IOException error = new IOException(message);
        if (cause != null) {
            try {
                error.initCause(cause);
            } catch (Throwable ignored) {}
        }
        return error;
    }

    public static int getActionMasked(MotionEvent e) {
        if (e == null) return 0;
        return e.getAction() & MotionEvent.ACTION_MASK;
    }

    public static int getActionIndex(MotionEvent e) {
        // API<=4 is single-touch only; there is no pointer index to report.
        return 0;
    }

    // ---------------------------------------------------------------------------------------
    // Drawables, tint, spacing
    // ---------------------------------------------------------------------------------------

    @SuppressWarnings("deprecation")
    public static Drawable getDrawable(Context ctx, int resId) {
        if (resId == 0) return null;
        try {
            return ctx.getResources().getDrawable(resId);
        } catch (Throwable t) {
            return null;
        }
    }

    public static Drawable tintedDrawable(Context ctx, int resId, int color) {
        Drawable d = getDrawable(ctx, resId);
        if (d == null) return null;
        d = d.mutate();
        d.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return d;
    }

    public static void setTint(Drawable d, int color) {
        if (d != null) d.setColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    /**
     * ImageView/ImageButton.setColorFilter(int) is API 8; the two-argument form is API 1.
     */
    public static void setImageTint(ImageView view, int color) {
        if (view == null) return;
        view.setColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    /**
     * ScrollView.setOverScrollMode and View.OVER_SCROLL_IF_CONTENT_SCROLLS are API 9.
     * API&lt;=4 has no edge glow to configure, so the call is a no-op there and stays
     * reflective on newer platforms.
     */
    public static void setOverScrollIfContent(ScrollView view) {
        if (view == null || SCROLL_VIEW_SET_OVER_SCROLL_MODE == null) return;
        try {
            SCROLL_VIEW_SET_OVER_SCROLL_MODE.invoke(view, Integer.valueOf(2)); // OVER_SCROLL_IF_CONTENT_SCROLLS
        } catch (Throwable ignored) {}
    }

    public static void tintSeekBar(SeekBar bar, int color) {
        if (bar == null) return;
        Drawable prog = bar.getProgressDrawable();
        if (prog != null) prog.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
        Drawable thumb = getSeekBarThumb(bar);
        if (thumb != null) thumb.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    private static Drawable getSeekBarThumb(SeekBar bar) {
        if (SEEKBAR_GET_THUMB != null) {
            try {
                return (Drawable) SEEKBAR_GET_THUMB.invoke(bar);
            } catch (Throwable ignored) {}
        }
        // API 14-15: the public getter is API 16; read the field it exposes on newer platforms.
        try {
            Field f = Class.forName("android.widget.AbsSeekBar").getDeclaredField("mThumb");
            f.setAccessible(true);
            return (Drawable) f.get(bar);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void setCompoundDrawablesStart(TextView tv, Drawable start, Drawable top, Drawable end, Drawable bottom) {
        if (tv == null) return;
        if (TEXT_VIEW_SET_COMPOUND_DRAWABLES_RELATIVE != null) {
            try {
                TEXT_VIEW_SET_COMPOUND_DRAWABLES_RELATIVE.invoke(tv, start, top, end, bottom);
                return;
            } catch (Throwable ignored) {}
        }
        tv.setCompoundDrawables(start, top, end, bottom);
    }

    public static void setMarginStart(ViewGroup.MarginLayoutParams lp, int startPx) {
        if (lp == null) return;
        if (MARGIN_LAYOUT_PARAMS_SET_MARGIN_START != null) {
            try {
                MARGIN_LAYOUT_PARAMS_SET_MARGIN_START.invoke(lp, Integer.valueOf(startPx));
                return;
            } catch (Throwable ignored) {}
        }
        lp.leftMargin = startPx;
    }

    public static void setPaddingStart(View v, int start, int top, int end, int bottom) {
        v.setPadding(start, top, end, bottom);
    }

    public static Drawable createSelectableBg(int normalColor, int pressedColor, float radiusPx) {
        StateListDrawable sld = new StateListDrawable();
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(pressedColor);
        pressed.setCornerRadius(radiusPx);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalColor);
        normal.setCornerRadius(radiusPx);
        sld.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sld.addState(new int[]{android.R.attr.state_focused}, pressed);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    public static boolean isLaidOut(View v) {
        return v != null && v.getWidth() > 0 && v.getHeight() > 0;
    }

    public static boolean isAttached(View v) {
        return v != null && v.getWindowToken() != null;
    }

    // ---------------------------------------------------------------------------------------
    // View transforms (API 11+ via reflection; API<=10 graceful fallback)
    // ---------------------------------------------------------------------------------------

    /** True when the platform exposes View alpha/scale/translation transforms (API 11+). */
    public static boolean supportsViewTransforms() {
        return VIEW_SET_ALPHA != null && VIEW_SET_TRANSLATION_X != null;
    }

    public static void setViewAlpha(View v, float a) {
        if (v == null) return;
        if (VIEW_SET_ALPHA != null) {
            try {
                VIEW_SET_ALPHA.invoke(v, Float.valueOf(a));
                return;
            } catch (Throwable ignored) {}
        }
        // API<=10 fallback: fade the background drawable (covers scrims/surfaces); child
        // content stays opaque. Remember the value so getViewAlpha() stays coherent.
        try {
            if (a < 0f) a = 0f;
            if (a > 1f) a = 1f;
            VIEW_ALPHA_FALLBACK.put(v, Float.valueOf(a));
            Drawable bg = v.getBackground();
            if (bg != null) {
                Integer base = BG_BASE_ALPHA.get(v);
                if (base == null) {
                    base = Integer.valueOf(drawableAlpha(bg));
                    BG_BASE_ALPHA.put(v, base);
                }
                bg.setAlpha(Math.round(base.intValue() * a));
            }
        } catch (Throwable ignored) {}
    }

    private static int drawableAlpha(Drawable d) {
        if (d == null) return 255;
        if (DRAWABLE_GET_ALPHA != null) {
            try {
                Object r = DRAWABLE_GET_ALPHA.invoke(d);
                if (r instanceof Integer) return ((Integer) r).intValue();
            } catch (Throwable ignored) {}
        }
        return 255;
    }

    public static float getViewAlpha(View v) {
        if (v == null) return 1f;
        if (VIEW_GET_ALPHA != null) {
            try {
                Object r = VIEW_GET_ALPHA.invoke(v);
                if (r instanceof Float) return ((Float) r).floatValue();
            } catch (Throwable ignored) {}
        }
        Float f = VIEW_ALPHA_FALLBACK.get(v);
        return f != null ? f.floatValue() : 1f;
    }

    public static void setViewScale(View v, float sx, float sy) {
        if (v == null) return;
        if (VIEW_SET_SCALE_X != null && VIEW_SET_SCALE_Y != null) {
            try {
                VIEW_SET_SCALE_X.invoke(v, Float.valueOf(sx));
                VIEW_SET_SCALE_Y.invoke(v, Float.valueOf(sy));
                return;
            } catch (Throwable ignored) {}
        }
        VIEW_SCALE_FALLBACK.put(v, new float[]{sx, sy});
    }

    public static float getViewScaleX(View v) {
        if (v == null) return 1f;
        if (VIEW_GET_SCALE_X != null) {
            try {
                Object r = VIEW_GET_SCALE_X.invoke(v);
                if (r instanceof Float) return ((Float) r).floatValue();
            } catch (Throwable ignored) {}
        }
        float[] s = VIEW_SCALE_FALLBACK.get(v);
        return s != null ? s[0] : 1f;
    }

    public static void setViewPivot(View v, float px, float py) {
        if (v == null) return;
        if (VIEW_SET_PIVOT_X != null && VIEW_SET_PIVOT_Y != null) {
            try {
                VIEW_SET_PIVOT_X.invoke(v, Float.valueOf(px));
                VIEW_SET_PIVOT_Y.invoke(v, Float.valueOf(py));
            } catch (Throwable ignored) {}
        }
    }

    public static void setViewTranslation(View v, float tx, float ty) {
        if (v == null) return;
        if (VIEW_SET_TRANSLATION_X != null && VIEW_SET_TRANSLATION_Y != null) {
            try {
                VIEW_SET_TRANSLATION_X.invoke(v, Float.valueOf(tx));
                VIEW_SET_TRANSLATION_Y.invoke(v, Float.valueOf(ty));
                return;
            } catch (Throwable ignored) {}
        }
        VIEW_TRANSLATION_FALLBACK.put(v, new float[]{tx, ty});
    }

    public static float getViewTranslationX(View v) {
        if (v == null) return 0f;
        if (VIEW_GET_TRANSLATION_X != null) {
            try {
                Object r = VIEW_GET_TRANSLATION_X.invoke(v);
                if (r instanceof Float) return ((Float) r).floatValue();
            } catch (Throwable ignored) {}
        }
        float[] t = VIEW_TRANSLATION_FALLBACK.get(v);
        return t != null ? t[0] : 0f;
    }

    public static float getViewTranslationY(View v) {
        if (v == null) return 0f;
        if (VIEW_GET_TRANSLATION_Y != null) {
            try {
                Object r = VIEW_GET_TRANSLATION_Y.invoke(v);
                if (r instanceof Float) return ((Float) r).floatValue();
            } catch (Throwable ignored) {}
        }
        float[] t = VIEW_TRANSLATION_FALLBACK.get(v);
        return t != null ? t[1] : 0f;
    }

    /** View.setLayerType(LAYER_TYPE_SOFTWARE, null) is API 11; no-op on API<=10. */
    public static void setLayerTypeSoftware(View v) {
        if (v == null || VIEW_SET_LAYER_TYPE == null) return;
        try {
            VIEW_SET_LAYER_TYPE.invoke(v, Integer.valueOf(1), null);
        } catch (Throwable ignored) {}
    }

    public static void setViewRotationY(View v, float deg) {
        if (v == null) return;
        if (VIEW_SET_ROTATION_Y != null) {
            try {
                VIEW_SET_ROTATION_Y.invoke(v, Float.valueOf(deg));
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Position a view using translation when available (API 11+), otherwise apply layout
     * margins. Used for hosted widget tiles and the drawer index bubble, which must stay
     * correctly positioned on Froyo/Gingerbread where View translation does not exist.
     */
    public static void setViewPositionCompat(View v, float x, float y) {
        if (v == null) return;
        if (supportsViewTransforms()) {
            setViewTranslation(v, x, y);
            return;
        }
        int mx = Math.round(x);
        int my = Math.round(y);
        boolean moved = false;
        try {
            ViewGroup.LayoutParams raw = v.getLayoutParams();
            if (raw instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
                if (lp.leftMargin != mx || lp.topMargin != my) {
                    lp.leftMargin = mx;
                    lp.topMargin = my;
                    moved = true;
                }
            } else if (raw instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                if (lp.leftMargin != mx || lp.topMargin != my) {
                    lp.leftMargin = mx;
                    lp.topMargin = my;
                    moved = true;
                }
            }
        } catch (Throwable ignored) {}
        VIEW_TRANSLATION_FALLBACK.put(v, new float[]{x, y});
        if (moved) {
            try {
                v.requestLayout();
            } catch (Throwable ignored) {}
        }
    }

    /** Copy the platform-computed View matrix (API 11+); identity on API<=10. */
    public static boolean getViewMatrix(View v, Matrix out) {
        if (v == null || out == null) return false;
        if (VIEW_GET_MATRIX != null) {
            try {
                Object m = VIEW_GET_MATRIX.invoke(v);
                if (m instanceof Matrix) {
                    out.set((Matrix) m);
                    return true;
                }
            } catch (Throwable ignored) {}
        }
        out.reset();
        return false;
    }

    /** Manual API<=10 replacement for MotionEvent.transform(Matrix) (primary pointer). */
    public static void transformMotionEvent(MotionEvent e, Matrix m) {
        if (e == null || m == null) return;
        try {
            float[] p = new float[]{e.getX(), e.getY()};
            m.mapPoints(p);
            e.setLocation(p[0], p[1]);
        } catch (Throwable ignored) {}
    }

    public static boolean isHardwareAccelerated(Canvas c) {
        if (c == null || CANVAS_IS_HARDWARE_ACCELERATED == null) return false;
        try {
            Object r = CANVAS_IS_HARDWARE_ACCELERATED.invoke(c);
            return r instanceof Boolean && ((Boolean) r).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setCameraLocation(Camera camera, float x, float y, float z) {
        if (camera == null || CAMERA_SET_LOCATION == null) return;
        try {
            CAMERA_SET_LOCATION.invoke(camera, Float.valueOf(x), Float.valueOf(y), Float.valueOf(z));
        } catch (Throwable ignored) {}
    }

    // ---------------------------------------------------------------------------------------
    // Text / window / misc framework helpers
    // ---------------------------------------------------------------------------------------

    public static void setAllCaps(TextView tv, boolean allCaps) {
        if (tv == null) return;
        if (TEXT_VIEW_SET_ALL_CAPS != null) {
            try {
                TEXT_VIEW_SET_ALL_CAPS.invoke(tv, Boolean.valueOf(allCaps));
                return;
            } catch (Throwable ignored) {}
        }
        try {
            if (allCaps) tv.setTransformationMethod(new UpperCaseTransformationMethod());
            else tv.setTransformationMethod(null);
        } catch (Throwable ignored) {}
    }

    private static final class UpperCaseTransformationMethod implements TransformationMethod {
        @Override
        public CharSequence getTransformation(CharSequence source, View view) {
            if (source == null) return null;
            return new SpannableString(source.toString().toUpperCase(Locale.getDefault()));
        }

        @Override
        public void onFocusChanged(View view, CharSequence sourceText, boolean focused, int direction,
                                   Rect previouslyFocusedRect) {}
    }

    public static void setTextIsSelectable(TextView tv, boolean selectable) {
        if (tv == null) return;
        if (TEXT_VIEW_SET_TEXT_IS_SELECTABLE != null) {
            try {
                TEXT_VIEW_SET_TEXT_IS_SELECTABLE.invoke(tv, Boolean.valueOf(selectable));
                return;
            } catch (Throwable ignored) {}
        }
        // Mirror AOSP TextView.setTextIsSelectable() using API 1 primitives.
        try {
            tv.setFocusableInTouchMode(selectable);
            tv.setFocusable(selectable);
            tv.setClickable(selectable);
            tv.setLongClickable(selectable);
            tv.setMovementMethod(selectable ? ArrowKeyMovementMethod.getInstance() : null);
            if (selectable) tv.setText(tv.getText(), TextView.BufferType.SPANNABLE);
        } catch (Throwable ignored) {}
    }

    public static void setFitsSystemWindows(View v, boolean fits) {
        if (v == null) return;
        if (VIEW_SET_FITS_SYSTEM_WINDOWS != null) {
            try {
                VIEW_SET_FITS_SYSTEM_WINDOWS.invoke(v, Boolean.valueOf(fits));
            } catch (Throwable ignored) {}
        }
    }

    public static boolean canScrollHorizontally(View v, int direction) {
        if (v == null || VIEW_CAN_SCROLL_HORIZONTALLY == null) return false;
        try {
            Object r = VIEW_CAN_SCROLL_HORIZONTALLY.invoke(v, Integer.valueOf(direction));
            return r instanceof Boolean && ((Boolean) r).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean canScrollVertically(View v, int direction) {
        if (v == null || VIEW_CAN_SCROLL_VERTICALLY == null) return false;
        try {
            Object r = VIEW_CAN_SCROLL_VERTICALLY.invoke(v, Integer.valueOf(direction));
            return r instanceof Boolean && ((Boolean) r).booleanValue();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isAdapterViewAnimator(View v) {
        if (v == null || ADAPTER_VIEW_ANIMATOR == null) return false;
        try {
            return ADAPTER_VIEW_ANIMATOR.isInstance(v);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** android.widget.Space is API 14; a plain View with the caller's LayoutParams is equivalent. */
    public static View space(Context ctx) {
        return new View(ctx);
    }

    public static int screenWidthDp(Configuration cfg) {
        if (cfg != null && CONFIG_SCREEN_WIDTH_DP != null) {
            try {
                int v = CONFIG_SCREEN_WIDTH_DP.getInt(cfg);
                if (v > 0) return v;
            } catch (Throwable ignored) {}
        }
        return displayDp(true);
    }

    public static int screenHeightDp(Configuration cfg) {
        if (cfg != null && CONFIG_SCREEN_HEIGHT_DP != null) {
            try {
                int v = CONFIG_SCREEN_HEIGHT_DP.getInt(cfg);
                if (v > 0) return v;
            } catch (Throwable ignored) {}
        }
        return displayDp(false);
    }

    private static int displayDp(boolean width) {
        try {
            DisplayMetrics dm = Resources.getSystem().getDisplayMetrics();
            float density = dm.density > 0f ? dm.density : 1f;
            return Math.round((width ? dm.widthPixels : dm.heightPixels) / density);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static void setDimAmount(Window w, float amount) {
        if (w == null) return;
        if (WINDOW_SET_DIM_AMOUNT != null) {
            try {
                WINDOW_SET_DIM_AMOUNT.invoke(w, Float.valueOf(amount));
                return;
            } catch (Throwable ignored) {}
        }
        try {
            WindowManager.LayoutParams lp = w.getAttributes();
            if (lp == null) return;
            lp.dimAmount = amount;
            if (amount > 0f) lp.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            else lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            w.setAttributes(lp);
        } catch (Throwable ignored) {}
    }

    public static void registerComponentCallbacks(Context ctx, ComponentCallbacks cb) {
        if (ctx == null || cb == null || CONTEXT_REGISTER_COMPONENT_CALLBACKS == null) return;
        try {
            CONTEXT_REGISTER_COMPONENT_CALLBACKS.invoke(ctx, cb);
        } catch (Throwable ignored) {}
    }

    public static void unregisterComponentCallbacks(Context ctx, ComponentCallbacks cb) {
        if (ctx == null || cb == null || CONTEXT_UNREGISTER_COMPONENT_CALLBACKS == null) return;
        try {
            CONTEXT_UNREGISTER_COMPONENT_CALLBACKS.invoke(ctx, cb);
        } catch (Throwable ignored) {}
    }

    public static void applySystemBars(Window w, boolean hideStatus, boolean hideNav) {
        if (w == null) return;
        if (hideStatus) {
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
        if (Build.VERSION.SDK_INT < 11) return; // window flags are all API 8-10 has
        int flags = 0;
        if (Build.VERSION.SDK_INT >= 16) {
            flags |= 0x00000100; // SYSTEM_UI_FLAG_LAYOUT_STABLE
            if (hideStatus) flags |= 0x00000004 | 0x00000400; // FULLSCREEN | LAYOUT_FULLSCREEN
            if (hideNav) flags |= 0x00000002 | 0x00000200; // HIDE_NAVIGATION | LAYOUT_HIDE_NAVIGATION
        } else if (hideNav) {
            flags |= 0x00000001; // SYSTEM_UI_FLAG_LOW_PROFILE
        }
        if (Build.VERSION.SDK_INT >= 19 && (hideStatus || hideNav)) {
            flags |= 0x00001000; // SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        View decor = w.getDecorView();
        if (decor != null && getSystemUiVisibility(decor) != flags) {
            setSystemUiVisibility(decor, flags);
        }
    }

    /** Full legacy system-bar path used by the main Home window (API 11+; window flag on 8-10). */
    public static void applyLegacySystemBars(Window w, boolean hideStatus, boolean hideNav, boolean lightBars) {
        if (w == null) return;
        if (Build.VERSION.SDK_INT < 11) {
            try {
                WindowManager.LayoutParams lp = w.getAttributes();
                if (lp != null) {
                    if (hideStatus) lp.flags |= WindowManager.LayoutParams.FLAG_FULLSCREEN;
                    else lp.flags &= ~WindowManager.LayoutParams.FLAG_FULLSCREEN;
                    w.setAttributes(lp);
                }
            } catch (Throwable ignored) {}
            return;
        }
        int flags = 0;
        if (Build.VERSION.SDK_INT >= 16) {
            flags |= 0x00000100 | 0x00000400 | 0x00000200;
        }
        if (hideStatus || hideNav) flags |= 0x00001000;
        if (hideStatus) flags |= 0x00000004;
        if (hideNav) flags |= 0x00000002;
        if (Build.VERSION.SDK_INT >= 23 && lightBars) flags |= 0x00002000;
        if (Build.VERSION.SDK_INT >= 26 && lightBars) flags |= 0x00000010;
        View decor = w.getDecorView();
        if (decor != null && getSystemUiVisibility(decor) != flags) {
            setSystemUiVisibility(decor, flags);
        }
    }

    /** Dialog-window legacy bar path (API 11+; window flag on 8-10). */
    public static void applyDialogSystemBars(Window w, boolean hideStatus, boolean hideNav) {
        if (w == null) return;
        if (Build.VERSION.SDK_INT < 11) {
            try {
                WindowManager.LayoutParams lp = w.getAttributes();
                if (lp != null) {
                    if (hideStatus) lp.flags |= WindowManager.LayoutParams.FLAG_FULLSCREEN;
                    w.setAttributes(lp);
                }
            } catch (Throwable ignored) {}
            return;
        }
        int flags = 0x00001000;
        if (hideStatus) flags |= 0x00000004;
        if (hideNav) flags |= 0x00000002;
        View decor = w.getDecorView();
        if (decor != null) setSystemUiVisibility(decor, flags);
    }

    public static int getSystemUiVisibility(View v) {
        if (v == null || VIEW_GET_SYSTEM_UI_VISIBILITY == null) return 0;
        try {
            Object r = VIEW_GET_SYSTEM_UI_VISIBILITY.invoke(v);
            return r instanceof Integer ? ((Integer) r).intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static void setSystemUiVisibility(View v, int flags) {
        if (v == null || VIEW_SET_SYSTEM_UI_VISIBILITY == null) return;
        try {
            VIEW_SET_SYSTEM_UI_VISIBILITY.invoke(v, Integer.valueOf(flags));
        } catch (Throwable ignored) {}
    }

    public static void drawRoundRect(Canvas c, RectF tmp, float l, float t, float r, float b, float rx, float ry, Paint p) {
        tmp.set(l, t, r, b);
        c.drawRoundRect(tmp, rx, ry, p);
    }

    @SuppressWarnings("deprecation")
    public static int saveLayerAlpha(Canvas c, RectF tmp, float l, float t, float r, float b, int alpha) {
        tmp.set(l, t, r, b);
        return c.saveLayerAlpha(tmp, alpha, Canvas.ALL_SAVE_FLAG);
    }

    @SuppressWarnings("deprecation")
    public static Drawable getWallpaperDrawable(Context ctx) {
        // Context.getWallpaper() is API 1; WallpaperManager (API 5) is never referenced.
        if (ctx == null) return null;
        try {
            return ctx.getWallpaper();
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("deprecation")
    public static String getNextAlarmText(Context ctx) {
        try {
            String s = Settings.System.getString(ctx.getContentResolver(), Settings.System.NEXT_ALARM_FORMATTED);
            return s == null ? "" : s.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    public static File backupDir(Context ctx) {
        File dir = null;
        try {
            if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) {
                dir = new File(Environment.getExternalStorageDirectory(), "35Garaho");
            }
        } catch (Throwable ignored) {}
        if (dir == null) dir = new File(ctx.getFilesDir(), "backups");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static void recreateActivity(Activity a) {
        if (a == null) return;
        if (ACTIVITY_RECREATE != null) {
            try {
                ACTIVITY_RECREATE.invoke(a);
                return;
            } catch (Throwable ignored) {}
        }
        // API<=4 fallback: relaunch the same intent after finishing (Activity.recreate is API 11).
        try {
            Intent i = a.getIntent();
            a.finish();
            if (i != null) {
                a.startActivity(i);
            }
        } catch (Throwable ignored) {}
    }

    public static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static long clamp(long v, long lo, long hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static java.util.Set<String> getStringSet(SharedPreferences prefs, String key) {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        if (prefs == null || key == null) return out;
        try {
            String raw = prefs.getString(key, null);
            if (raw != null && raw.length() > 0 && raw.charAt(0) == '[') {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    String item = arr.optString(i, null);
                    if (item != null) out.add(item);
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void putStringSet(SharedPreferences.Editor editor, String key, java.util.Set<String> values) {
        if (editor == null || key == null) return;
        org.json.JSONArray arr = new org.json.JSONArray();
        if (values != null) {
            for (String s : values) {
                if (s != null) arr.put(s);
            }
        }
        editor.putString(key, arr.toString());
    }

    // ---------------------------------------------------------------------------------------
    // Locale
    // ---------------------------------------------------------------------------------------

    public static Locale parseLocaleTag(String tag) {
        if (tag == null || (tag.trim().length() == 0)) return Locale.getDefault();
        String[] parts = tag.trim().replace('_', '-').split("-");
        if (parts.length == 1) return new Locale(parts[0]);
        if (parts.length == 2) return new Locale(parts[0], parts[1]);
        return new Locale(parts[0], parts[1], parts[2]);
    }

    @SuppressWarnings("deprecation")
    public static void applyLocale(Context ctx, String tag) {
        Locale loc = (tag == null || (tag.length() == 0)) ? Locale.getDefault() : parseLocaleTag(tag);
        Locale.setDefault(loc);
        Resources res = ctx.getResources();
        Configuration cfg = new Configuration(res.getConfiguration());
        cfg.locale = loc;
        res.updateConfiguration(cfg, res.getDisplayMetrics());
    }

    @SuppressWarnings("deprecation")
    public static Context wrapLocaleContext(Context base, String tag) {
        if (tag == null || (tag.length() == 0)) return base;
        Locale loc = parseLocaleTag(tag);
        Locale.setDefault(loc);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.locale = loc;
        if (CONTEXT_CREATE_CONFIGURATION_CONTEXT != null) {
            try {
                Context wrapped = (Context) CONTEXT_CREATE_CONFIGURATION_CONTEXT.invoke(base, cfg);
                if (wrapped != null) return wrapped;
            } catch (Throwable ignored) {}
        }
        base.getResources().updateConfiguration(cfg, base.getResources().getDisplayMetrics());
        return base;
    }

    public static boolean isDestroyed(Activity a) {
        if (a == null) return false;
        if (ACTIVITY_IS_DESTROYED != null) {
            try {
                Object destroyed = ACTIVITY_IS_DESTROYED.invoke(a);
                if (destroyed instanceof Boolean) return ((Boolean) destroyed).booleanValue();
            } catch (Throwable ignored) {}
        }
        return a.isFinishing();
    }

    public static boolean isActivityGone(Activity a) {
        return a == null || a.isFinishing() || isDestroyed(a);
    }

    public static int generateViewId() {
        if (VIEW_GENERATE_VIEW_ID != null) {
            try {
                Object id = VIEW_GENERATE_VIEW_ID.invoke(null);
                if (id instanceof Integer) return ((Integer) id).intValue();
            } catch (Throwable ignored) {}
        }
        synchronized (VIEW_ID_LOCK) {
            int result = sNextGeneratedId;
            sNextGeneratedId = (result >= 0x00FFFFFF) ? 1 : result + 1;
            return result;
        }
    }

    public static void setImportantForAccessibility(View v, int mode) {
        if (v == null || VIEW_SET_IMPORTANT_FOR_ACCESSIBILITY == null) return;
        try {
            VIEW_SET_IMPORTANT_FOR_ACCESSIBILITY.invoke(v, Integer.valueOf(mode));
        } catch (Throwable ignored) {}
    }

    public static boolean syncTextLocale(Paint paint, Locale locale) {
        if (paint == null || locale == null || PAINT_GET_TEXT_LOCALE == null || PAINT_SET_TEXT_LOCALE == null) {
            return false;
        }
        try {
            if (locale.equals(PAINT_GET_TEXT_LOCALE.invoke(paint))) return true;
            PAINT_SET_TEXT_LOCALE.invoke(paint, locale);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Drawable getCheckMarkDrawable(CheckedTextView view) {
        if (view == null) return null;
        if (CHECKED_TEXT_VIEW_GET_CHECK_MARK != null) {
            try {
                return (Drawable) CHECKED_TEXT_VIEW_GET_CHECK_MARK.invoke(view);
            } catch (Throwable ignored) {}
        }
        // API 14-15: the getter is API 16; read the backing field that it exposes later.
        try {
            Field f = CheckedTextView.class.getDeclaredField("mCheckMarkDrawable");
            f.setAccessible(true);
            return (Drawable) f.get(view);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void setSpinnerPopupBackground(Spinner spinner, Drawable background) {
        if (spinner == null) return;
        if (SPINNER_SET_POPUP_BACKGROUND != null) {
            try {
                SPINNER_SET_POPUP_BACKGROUND.invoke(spinner, background);
                return;
            } catch (Throwable ignored) {}
        }
        // API 14-15: style the popup through Spinner's hidden ListPopupWindow field.
        try {
            Field f = Spinner.class.getDeclaredField("mPopup");
            f.setAccessible(true);
            Object popup = f.get(spinner);
            if (popup != null) {
                popup.getClass().getMethod("setBackgroundDrawable", Drawable.class).invoke(popup, background);
            }
        } catch (Throwable ignored) {}
    }

    public static void setSpinnerDropDownWidth(Spinner spinner, int width) {
        if (spinner == null) return;
        if (SPINNER_SET_DROP_DOWN_WIDTH != null) {
            try {
                SPINNER_SET_DROP_DOWN_WIDTH.invoke(spinner, Integer.valueOf(width));
                return;
            } catch (Throwable ignored) {}
        }
        try {
            Field f = Spinner.class.getDeclaredField("mDropDownWidth");
            f.setAccessible(true);
            f.setInt(spinner, width);
        } catch (Throwable ignored) {}
    }

    public static Intent makeMainSelectorActivity(String action, String category) {
        if (INTENT_MAKE_MAIN_SELECTOR != null) {
            try {
                return (Intent) INTENT_MAKE_MAIN_SELECTOR.invoke(null, action, category);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static Typeface typefaceForWeight(Typeface base, int weightIndex) {
        return Typeface.create(base, weightIndex >= 4 ? Typeface.BOLD : Typeface.NORMAL);
    }

    // ---------------------------------------------------------------------------------------
    // Layout / attach state listeners (API 11/12 types replaced with API<=10 primitives).
    // ---------------------------------------------------------------------------------------

    public interface LayoutChangeListener {
        void onLayoutChange(View v, int left, int top, int right, int bottom,
                            int oldLeft, int oldTop, int oldRight, int oldBottom);
    }

    public interface AttachStateListener {
        void onAttachedToWindow(View v);

        void onDetachedFromWindow(View v);
    }

    private static final class LayoutWatcher implements ViewTreeObserver.OnGlobalLayoutListener {
        final View view;
        final LayoutChangeListener listener;
        int lastW;
        int lastH;

        LayoutWatcher(View view, LayoutChangeListener listener, int w, int h) {
            this.view = view;
            this.listener = listener;
            this.lastW = w;
            this.lastH = h;
        }

        @Override
        public void onGlobalLayout() {
            int w = view.getWidth();
            int h = view.getHeight();
            if (w == lastW && h == lastH) return;
            int ow = lastW;
            int oh = lastH;
            lastW = w;
            lastH = h;
            listener.onLayoutChange(view, 0, 0, w, h, 0, 0, ow, oh);
        }
    }

    /**
     * API 11+ OnLayoutChangeListener replacement using the API 1 ViewTreeObserver global
     * layout callback. Fires whenever the view's size changes.
     */
    public static void addOnLayoutChangeListener(View v, LayoutChangeListener l) {
        if (v == null || l == null) return;
        synchronized (LISTENER_LOCK) {
            HashMap<LayoutChangeListener, LayoutWatcher> map = LAYOUT_WATCHERS.get(v);
            if (map == null) {
                map = new HashMap<LayoutChangeListener, LayoutWatcher>();
                LAYOUT_WATCHERS.put(v, map);
            }
            LayoutWatcher old = map.get(l);
            if (old != null) {
                try {
                    v.getViewTreeObserver().removeGlobalOnLayoutListener(old);
                } catch (Throwable ignored) {}
            }
            LayoutWatcher watcher = new LayoutWatcher(v, l, v.getWidth(), v.getHeight());
            map.put(l, watcher);
            try {
                v.getViewTreeObserver().addOnGlobalLayoutListener(watcher);
            } catch (Throwable ignored) {}
        }
    }

    public static void removeOnLayoutChangeListener(View v, LayoutChangeListener l) {
        if (v == null || l == null) return;
        LayoutWatcher watcher;
        synchronized (LISTENER_LOCK) {
            HashMap<LayoutChangeListener, LayoutWatcher> map = LAYOUT_WATCHERS.get(v);
            watcher = map != null ? map.remove(l) : null;
            if (map != null && map.isEmpty()) LAYOUT_WATCHERS.remove(v);
        }
        if (watcher != null) {
            try {
                ViewTreeObserver vto = v.getViewTreeObserver();
                if (vto != null && vto.isAlive()) vto.removeGlobalOnLayoutListener(watcher);
            } catch (Throwable ignored) {}
        }
    }

    /**
     * API 12 OnAttachStateChangeListener replacement. On API 12+ a dynamic Proxy implements the
     * framework interface; on API 8-11 a main-looper poll watches getWindowToken().
     */
    public static void addOnAttachStateChangeListener(final View v, final AttachStateListener l) {
        if (v == null || l == null) return;
        if (VIEW_ADD_ATTACH_LISTENER != null && ATTACH_LISTENER_CLASS != null) {
            try {
                InvocationHandler handler = new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        String name = method.getName();
                        if ("onViewAttachedToWindow".equals(name)) {
                            l.onAttachedToWindow(v);
                            return null;
                        }
                        if ("onViewDetachedFromWindow".equals(name)) {
                            l.onDetachedFromWindow(v);
                            return null;
                        }
                        if ("equals".equals(name)) {
                            return Boolean.valueOf(args != null && args.length > 0 && proxy == args[0]);
                        }
                        if ("hashCode".equals(name)) return Integer.valueOf(System.identityHashCode(proxy));
                        if ("toString".equals(name)) return "CompatAttachStateListener";
                        return null;
                    }
                };
                Object proxy = Proxy.newProxyInstance(ATTACH_LISTENER_CLASS.getClassLoader(),
                        new Class<?>[]{ATTACH_LISTENER_CLASS}, handler);
                VIEW_ADD_ATTACH_LISTENER.invoke(v, proxy);
                synchronized (LISTENER_LOCK) {
                    HashMap<AttachStateListener, Object> map = ATTACH_PROXIES.get(v);
                    if (map == null) {
                        map = new HashMap<AttachStateListener, Object>();
                        ATTACH_PROXIES.put(v, map);
                    }
                    map.put(l, proxy);
                }
                return;
            } catch (Throwable ignored) {}
        }
        synchronized (LISTENER_LOCK) {
            ArrayList<AttachStateListener> list = ATTACH_POLL_LISTS.get(v);
            if (list == null) {
                list = new ArrayList<AttachStateListener>();
                ATTACH_POLL_LISTS.put(v, list);
            }
            if (!list.contains(l)) list.add(l);
            AttachPoller poller = ATTACH_POLLERS.get(v);
            if (poller == null) {
                poller = new AttachPoller(v);
                ATTACH_POLLERS.put(v, poller);
                MAIN_HANDLER.postDelayed(poller, 200L);
            }
        }
    }

    public static void removeOnAttachStateChangeListener(View v, AttachStateListener l) {
        if (v == null || l == null) return;
        if (VIEW_REMOVE_ATTACH_LISTENER != null) {
            Object proxy;
            synchronized (LISTENER_LOCK) {
                HashMap<AttachStateListener, Object> map = ATTACH_PROXIES.get(v);
                proxy = map != null ? map.remove(l) : null;
                if (map != null && map.isEmpty()) ATTACH_PROXIES.remove(v);
            }
            if (proxy != null) {
                try {
                    VIEW_REMOVE_ATTACH_LISTENER.invoke(v, proxy);
                } catch (Throwable ignored) {}
            }
            return;
        }
        synchronized (LISTENER_LOCK) {
            ArrayList<AttachStateListener> list = ATTACH_POLL_LISTS.get(v);
            if (list != null) {
                list.remove(l);
                if (list.isEmpty()) {
                    ATTACH_POLL_LISTS.remove(v);
                    ATTACH_POLLERS.remove(v);
                }
            }
        }
    }

    private static final class AttachPoller implements Runnable {
        final View view;
        boolean attached;

        AttachPoller(View v) {
            this.view = v;
            this.attached = v.getWindowToken() != null;
        }

        @Override
        public void run() {
            boolean now = view.getWindowToken() != null;
            if (now != attached) {
                attached = now;
                ArrayList<AttachStateListener> copy;
                synchronized (LISTENER_LOCK) {
                    ArrayList<AttachStateListener> list = ATTACH_POLL_LISTS.get(view);
                    copy = list == null ? null : new ArrayList<AttachStateListener>(list);
                }
                if (copy != null) {
                    for (int i = 0; i < copy.size(); i++) {
                        AttachStateListener l = copy.get(i);
                        try {
                            if (now) l.onAttachedToWindow(view);
                            else l.onDetachedFromWindow(view);
                        } catch (Throwable ignored) {}
                    }
                }
                if (!now) {
                    // Detached: stop polling (the host screen is gone for good).
                    synchronized (LISTENER_LOCK) {
                        ATTACH_POLLERS.remove(view);
                    }
                    return;
                }
            }
            boolean keep;
            synchronized (LISTENER_LOCK) {
                ArrayList<AttachStateListener> list = ATTACH_POLL_LISTS.get(view);
                keep = list != null && !list.isEmpty() && ATTACH_POLLERS.get(view) == this;
            }
            if (keep) MAIN_HANDLER.postDelayed(this, 250L);
        }
    }
}
