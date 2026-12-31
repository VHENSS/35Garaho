package zes.grh.compat;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import zes.grh.ui.settings.DialogCorners;

/**
 * One shared cure for the Android 1.x–4.x dialog window bug: Holo/Classic dialog
 * surfaces are opaque, so the pixels outside a rounded window background are
 * composited as solid black corners.  Every dialog calls this after setContentView
 * and/or after show, so its window is translucent, its decor and platform panel
 * frames are transparent, and only one themed rounded (or square) card remains.
 *
 * All calls used here exist since API 1; the only newer detail is window format
 * selection exposed through {@link Window#setFormat(int)}.
 */
public final class CompatDialogChrome {
    private CompatDialogChrome() {}

    /** Makes the window translucent, clears legacy frames and re-applies the AlertDialog card. */
    public static void applyWindowFix(Dialog dialog) {
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        try { window.setFormat(PixelFormat.TRANSLUCENT); } catch (Throwable ignored) {}
        try {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        } catch (Throwable ignored) {}
        try { preserveDim(window); } catch (Throwable ignored) {}
        // Never touch getDecorView() or findViewById() before Dialog.show() finishes onCreate():
        // on Android 1.x-4.x, installing PhoneWindow decor early makes AlertDialog.onCreate()
        // crash with "requestFeature() must be called before adding content".
        if (!dialog.isShowing()) return;
        try {
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setBackgroundDrawable(null);
                decor.setPadding(0, 0, 0, 0);
            }
        } catch (Throwable ignored) {}
        try { styleAlertDialog(dialog); } catch (Throwable ignored) {}
    }

    /** Convenience: fix before the window is added and again after its decor exists. */
    public static void show(Dialog dialog) {
        if (dialog == null) return;
        applyWindowFix(dialog);
        dialog.show();
        applyWindowFix(dialog);
    }

    private static void preserveDim(Window window) {
        WindowManager.LayoutParams lp = window.getAttributes();
        if (lp != null && lp.dimAmount > 0f) {
            lp.flags |= WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            window.setAttributes(lp);
        }
    }

    /**
     * Platform AlertDialogs use their own 9-patch frame panels.  Replace their
     * backgrounds/padding with one clean card; plain custom dialogs already draw
     * their own rounded root and are not touched here because the ids do not exist.
     */
    private static void styleAlertDialog(Dialog dialog) {
        Context context = dialog.getContext();
        if (context == null) return;
        Resources res = context.getResources();
        int parentId = res.getIdentifier("parentPanel", "id", "android");
        if (parentId == 0) return;
        View parent = dialog.findViewById(parentId);
        if (parent == null) return;
        int[] ids = new int[] {
            res.getIdentifier("topPanel", "id", "android"),
            res.getIdentifier("contentPanel", "id", "android"),
            res.getIdentifier("customPanel", "id", "android"),
            res.getIdentifier("buttonPanel", "id", "android")
        };
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == 0) continue;
            View child = dialog.findViewById(ids[i]);
            if (child == null) continue;
            child.setBackgroundDrawable(null);
            child.setPadding(0, 0, 0, 0);
        }
        parent.setBackgroundDrawable(null);
        parent.setPadding(0, 0, 0, 0);
        SharedPreferences prefs = context.getSharedPreferences("desktop", Context.MODE_PRIVATE);
        float density = res.getDisplayMetrics().density;
        GradientDrawable card = new GradientDrawable();
        card.setColor(DialogCorners.surfaceColor(context));
        card.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        parent.setBackgroundDrawable(card);
        if (parent instanceof ViewGroup) {
            int padH = Math.max(1, Math.round(18f * density));
            int padV = Math.max(1, Math.round(12f * density));
            parent.setPadding(padH, padV, padH, padV);
            ((ViewGroup) parent).setClipToPadding(false);
        }
        parent.requestLayout();
    }
}
