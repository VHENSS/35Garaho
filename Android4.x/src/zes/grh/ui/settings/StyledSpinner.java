package zes.grh.ui.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.CheckedTextView;
import android.widget.Spinner;
import android.widget.TextView;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/**
 * Keeps Spinner dropdowns on the same paper/ink/accent palette as the dialog.
 * Without this, platform dialog themes paint the selected row with a contrasting
 * default accent and leave a square white popup on our rounded sheet.
 */
public final class StyledSpinner {
    private StyledSpinner() {}

    public static void configure(final Spinner view, Context context, int ink, int surface) {
        float density = context.getResources().getDisplayMetrics().density;
        SharedPreferences prefs = context.getSharedPreferences("desktop", Context.MODE_PRIVATE);
        GradientDrawable popupBg = new GradientDrawable();
        popupBg.setColor(surface);
        popupBg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        popupBg.setStroke(Math.max(1, (int) (density + 0.5f)), ColorMath.setAlphaComponent(ink, 26));
        Compat.setSpinnerPopupBackground(view, popupBg);
        view.post(new Runnable() {
            @Override
            public void run() {
                if (view.getWidth() > 0) {
                    Compat.setSpinnerDropDownWidth(view, view.getWidth());
                }
            }
        });
    }

    public static TextView dropDown(
        TextView view,
        int position,
        Spinner spinner,
        int ink,
        int surface,
        int accent,
        Typeface typeface
    ) {
        float density = spinner.getResources().getDisplayMetrics().density;
        view.setTypeface(typeface);
        view.setTextColor(ink);
        view.setTextSize(15f);
        view.setGravity(Gravity.CENTER_VERTICAL);
        int padH = (int) (18f * density);
        view.setPadding(padH, 0, padH, 0);
        view.setMinHeight((int) (48f * density));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(position == spinner.getSelectedItemPosition()
            ? ColorMath.setAlphaComponent(accent, 46)
            : surface);
        bg.setCornerRadius(10f * density);
        Compat.setBackground(view, bg);
        if (view instanceof CheckedTextView) {
            Drawable checkMark = Compat.getCheckMarkDrawable((CheckedTextView) view);
            if (checkMark != null) {
                Compat.setTint(checkMark.mutate(), accent);
            }
        }
        return view;
    }
}
