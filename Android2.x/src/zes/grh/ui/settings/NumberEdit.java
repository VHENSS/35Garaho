package zes.grh.ui.settings;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.theme.FontManager;

/**
 * Double-tap a slider's numeric readout to open a small keyboard dialog. No EditText
 * is added to the settings row itself; the text field is created only inside the dialog.
 *
 * {@code scale} maps the stored integer slider value to the printed number (for example a
 * 0.0-45.0% clock padding slider stores 0-450 with scale 10).
 */
public final class NumberEdit {
    public interface IntSupplier {
        int get();
    }

    public interface IntConsumer {
        void accept(int value);
    }

    private NumberEdit() {}

    public static void attach(
        TextView view,
        Context activity,
        String title,
        String unit,
        int low,
        int high,
        IntSupplier current,
        int ink,
        int accent,
        IntConsumer onValue
    ) {
        attach(view, activity, title, unit, low, high, 1, 0, current, ink, accent, onValue);
    }

    public static void attach(
        TextView view,
        final Context activity,
        final String title,
        final String unit,
        final int low,
        final int high,
        final int scale,
        final int decimals,
        final IntSupplier current,
        final int ink,
        final int accent,
        final IntConsumer onValue
    ) {
        final float density = activity.getResources().getDisplayMetrics().density;
        final String safeUnit = unit != null ? unit : "";
        final AlertDialog[] dialogRef = new AlertDialog[1];

        final Runnable openDialog = new Runnable() {
            @Override
            public void run() {
                if (dialogRef[0] != null && dialogRef[0].isShowing()) return;

                final EditText input = new EditText(activity);
                input.setTypeface(FontManager.current);
                input.setTextColor(ink);
                input.setHintTextColor(ColorMath.setAlphaComponent(ink, 120));
                input.setInputType(
                    InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_FLAG_DECIMAL
                        | InputType.TYPE_NUMBER_FLAG_SIGNED
                );
                input.setSingleLine();
                input.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(16) });
                String trimmedUnit = safeUnit.trim();
                input.setHint(trimmedUnit.length() > 0 ? trimmedUnit : null);
                input.setText(formatValue(current.get(), scale, decimals));
                input.selectAll();
                input.setImeOptions(EditorInfo.IME_ACTION_DONE);

                LinearLayout body = new LinearLayout(activity);
                body.setOrientation(LinearLayout.VERTICAL);
                body.setPadding(dp(24, density), dp(6, density), dp(24, density), 0);
                body.addView(input, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ));

                TextView rangeHint = new TextView(activity);
                rangeHint.setText(activity.getString(
                    R.string.number_edit_range,
                    shownValue(low, scale, decimals, safeUnit),
                    shownValue(high, scale, decimals, safeUnit)
                ));
                rangeHint.setTextSize(12f);
                rangeHint.setTextColor(ColorMath.setAlphaComponent(ink, 155));
                rangeHint.setTypeface(FontManager.current);
                rangeHint.setPadding(0, dp(8, density), 0, 0);
                body.addView(rangeHint, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ));

                final AlertDialog next = new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setView(body)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, null)
                    .create();

                final Runnable submit = new Runnable() {
                    @Override
                    public void run() {
                        CharSequence rawText = input.getText();
                        Integer raw = parseValue(rawText != null ? rawText.toString() : "", low, high, scale);
                        if (raw == null) {
                            input.setError(activity.getString(
                                R.string.number_edit_error,
                                shownValue(low, scale, decimals, safeUnit),
                                shownValue(high, scale, decimals, safeUnit)
                            ));
                            return;
                        }
                        if (onValue != null) {
                            onValue.accept(raw.intValue());
                        }
                        next.dismiss();
                    }
                };

                // AlertDialog.setOnShowListener is API 8; wire the buttons after show() instead.
                final Runnable wireButtons = new Runnable() {
                    @Override
                    public void run() {
                        Button ok = next.getButton(AlertDialog.BUTTON_POSITIVE);
                        if (ok != null) {
                            ok.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    submit.run();
                                }
                            });
                        }
                    }
                };

                input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                    @Override
                    public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_DONE) {
                            submit.run();
                            return true;
                        }
                        return false;
                    }
                });

                dialogRef[0] = next;
                CompatDialogChrome.show(next);
                Compat.afterShown(next, wireButtons);
                Window w = next.getWindow();
                if (w != null) {
                    w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                }
                input.requestFocus();
                input.selectAll();
            }
        };

        final GestureDetector detector = new GestureDetector(activity, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                openDialog.run();
                return true;
            }
        });

        view.setClickable(true);
        view.setFocusable(true);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {}
        });
        view.setContentDescription(
            title + ", " + shownValue(current.get(), scale, decimals, safeUnit)
                + ". " + activity.getString(R.string.number_edit_hint)
        );
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                boolean handled = detector.onTouchEvent(event);
                int action = Compat.getActionMasked(event);
                if (action == MotionEvent.ACTION_UP) {
                    v.performClick();
                }
                return handled || action == MotionEvent.ACTION_UP;
            }
        });
    }

    private static int dp(int n, float density) {
        return (int) (n * density + 0.5f);
    }

    private static String formatValue(int raw, int scale, int decimals) {
        if (decimals == 0 || scale == 1) {
            return Integer.toString(raw);
        }
        return String.format(Locale.US, "%." + decimals + "f", Double.valueOf((double) raw / (double) scale));
    }

    private static String shownValue(int raw, int scale, int decimals, String unit) {
        return formatValue(raw, scale, decimals) + unit;
    }

    private static Integer parseValue(String text, int low, int high, int scale) {
        if (text == null) return null;
        String clean = text.trim().replace(',', '.');
        if (clean.length() == 0) return null;
        double value;
        try {
            value = Double.parseDouble(clean);
        } catch (NumberFormatException e) {
            return null;
        }
        if (Double.isNaN(value) || Double.isInfinite(value)) return null;
        double scaled = value * scale;
        long rawLong = Math.round(scaled);
        if (rawLong < (long) low || rawLong > (long) high) return null;
        if (scale == 1 && Math.abs(value - (double) rawLong) > 1e-6) return null;
        return Integer.valueOf((int) rawLong);
    }
}
