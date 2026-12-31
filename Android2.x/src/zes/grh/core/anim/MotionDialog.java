package zes.grh.core.anim;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.Locale;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.compat.CubicBezier;
import zes.grh.core.theme.FontManager;
import zes.grh.core.theme.Material;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.DialogCorners;
import zes.grh.ui.settings.NumberEdit;
import zes.grh.ui.settings.Reset;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.ui.settings.StyledSpinner;

public final class MotionDialog {
    private interface IntGetter { int get(); }
    private interface IntSetter { void set(int value); }
    private interface IntDescriber { String describe(int value); }
    private interface BoolSetter { void set(boolean checked); }

    private static final class Choice {
        final Spinner style;
        final Button preview;
        final TextView desc;

        Choice(Spinner style, Button preview, TextView desc) {
            this.style = style;
            this.preview = preview;
            this.desc = desc;
        }
    }

    private final Activity a;
    private final SharedPreferences prefs;
    private final float density;
    private final MotionSpec spec;
    private final Material theme;
    private final int accent;
    private final boolean dark;
    private final int ink;
    private final int secondary;
    private final int line;
    private final int graphSurface;
    private final int tileSurface;
    private final int previewBackdrop;
    private final int handle;
    private final String[] styleDescs;

    private Dialog dialog = null;
    private Interpolator openCurve;
    private Interpolator closeCurve;
    private Interpolator unlockCurve;
    private int mode = MotionPreview.OPEN;
    private boolean allOff;
    private float fraction = 0f;
    private float previewMaskEnvelope = 0f;

    private final Preview miniature;
    private final Spinner presets;
    private CheckBox customCurveSwitch = null;

    // Layer B independent preview animator (Tile / Icon Motion).
    private AnimDriver previewAnimator = null;
    private final Interpolator linearEase = new LinearInterpolator();

    // Layer A independent preview animator (Transition Mask Surface; decoupled duration 0..1000 ms).
    private AnimDriver maskPreviewAnimator = null;
    private final Interpolator maskEase = new DecelerateInterpolator(1.5f);
    private final Interpolator maskCloseEase = CubicBezier.create(0.50f, 0f, 0.72f, 1f);

    private boolean inline = false;
    private boolean recorded = false;
    private final MotionSpec openedSpec;
    private final boolean openedAllOff;

    public MotionDialog(Activity a, SharedPreferences prefs) {
        this.a = a;
        this.prefs = prefs;
        this.density = a.getResources().getDisplayMetrics().density;
        this.spec = new MotionSpec(prefs);
        this.theme = new Material(prefs, density, a);
        this.accent = theme.accent;
        this.dark = ColorMath.calculateLuminance(theme.ink) > 0.45;
        this.ink = theme.ink;
        this.secondary = ColorMath.setAlphaComponent(ink, 118);
        this.line = ColorMath.setAlphaComponent(ink, 28);
        this.graphSurface = dark ? 0xff21242a : 0xfff3f5f8;
        this.tileSurface = ColorMath.compositeColors(theme.face, theme.base) | 0xff000000;
        this.previewBackdrop = dark ? 0xff13161b : 0xffdde3ea;
        this.handle = (ColorMath.calculateContrast(accent, graphSurface) < 1.8) ? ink : accent;
        this.openCurve = spec.openCurveFor();
        this.closeCurve = spec.closeCurveFor();
        this.unlockCurve = spec.interpolator();
        this.allOff = prefs.getBoolean(Fx.ALL_OFF, false);
        this.openedSpec = new MotionSpec(prefs);
        this.openedAllOff = this.allOff;
        this.styleDescs = a.getString(R.string.motion_style_descs).split("\\|");
        this.presets = new Spinner(a);
        this.miniature = new Preview();
    }

    private Dialog getDialog() {
        if (dialog == null) {
            dialog = new Dialog(
                a,
                dark ? android.R.style.Theme_Holo_Dialog_NoActionBar
                    : android.R.style.Theme_Holo_Light_Dialog_NoActionBar
            );
        }
        return dialog;
    }

    private int dp(int n) {
        return Math.round(density * n);
    }

    private LinearLayout column() {
        LinearLayout ll = new LinearLayout(a);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    private LinearLayout row() {
        LinearLayout ll = new LinearLayout(a);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    private LinearLayout.LayoutParams equal() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private TextView caption(String s) {
        TextView tv = new TextView(a);
        tv.setText(s);
        tv.setTextColor(ink);
        tv.setTypeface(FontManager.current);
        tv.setTextSize(14f);
        tv.setPadding(dp(5), dp(4), dp(5), dp(4));
        return tv;
    }

    private int resolvedMaskColor() {
        return spec.transitionMaskColor != MotionSpec.FOLLOW_THEME_COLOR
                ? spec.transitionMaskColor : tileSurface;
    }

    private String styleDesc(MotionStyle style) {
        if (style.id >= 0 && style.id < styleDescs.length) {
            return styleDescs[style.id].trim();
        }
        return "";
    }

    private float openFadeSplit() {
        if (mode != MotionPreview.OPEN) return 1f;
        float d = (float) spec.openDurationMs();
        return d / (d + 160f);
    }

    private boolean isPreviewRunning() {
        return previewAnimator != null && previewAnimator.isRunning();
    }

    private boolean isMaskPreviewRunning() {
        return maskPreviewAnimator != null && maskPreviewAnimator.isRunning();
    }

    private void stopPreviewAnimators() {
        if (previewAnimator != null) {
            previewAnimator.cancel();
            previewAnimator = null;
        }
        if (maskPreviewAnimator != null) {
            maskPreviewAnimator.cancel();
            maskPreviewAnimator = null;
        }
    }

    private void startMaskPreview(boolean enabled, float fromEnv, float toEnv) {
        if (maskPreviewAnimator != null) {
            maskPreviewAnimator.cancel();
            maskPreviewAnimator = null;
        }
        if (!enabled || allOff) {
            previewMaskEnvelope = 0f;
            return;
        }
        long ms = (long) Compat.clamp(spec.maskDurationMs, 0, MotionSpec.MAX_MASK_DURATION_MS);
        if (ms == 0L) {
            previewMaskEnvelope = toEnv;
            miniature.invalidate();
            return;
        }
        previewMaskEnvelope = fromEnv;
        final AnimDriver anim = AnimDriver.ofFloat(fromEnv, toEnv)
                .setDuration(ms)
                .setInterpolator(toEnv < fromEnv ? maskCloseEase : maskEase);
        anim.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float frac) {
                previewMaskEnvelope = Compat.clamp(value, 0f, 1f);
                miniature.invalidate();
            }
        });
        maskPreviewAnimator = anim;
        anim.start();
    }

    private void play() {
        play(mode);
    }

    private void play(int phase) {
        mode = MotionPreview.resolve(phase, spec.openEnabled, spec.closeEnabled, spec.unlocked);
        openCurve = spec.openCurveFor();
        closeCurve = spec.closeCurveFor();
        unlockCurve = spec.interpolator();
        stopPreviewAnimators();
        if (allOff || mode == MotionPreview.NONE) {
            fraction = 0f;
            previewMaskEnvelope = 0f;
            miniature.invalidate();
            return;
        }
        long dur;
        if (mode == MotionPreview.UNLOCK) {
            dur = Compat.clamp((long) Math.round(spec.duration * 1.45f), 180L, 2400L);
        } else if (mode == MotionPreview.OPEN) {
            dur = Math.min(spec.openDurationMs() + 160L, 2600L);
        } else {
            dur = spec.closeDurationMs();
        }
        AnimDriver anim = AnimDriver.ofFloat(0f, 1f)
                .setDuration(dur)
                .setInterpolator(linearEase)
                .setUpdateListener(new AnimDriver.UpdateListener() {
                    @Override
                    public void onUpdate(float value, float frac) {
                        fraction = frac;
                        miniature.invalidate();
                    }
                });
        previewAnimator = anim;
        anim.start();
        if (mode == MotionPreview.OPEN) {
            startMaskPreview(spec.openMaskEnabled, 0f, 1f);
        } else if (mode == MotionPreview.CLOSE) {
            startMaskPreview(spec.closeMaskEnabled, 1f, 0f);
        } else {
            previewMaskEnvelope = 0f;
        }
    }

    /** A switch turned off must not leave the miniature looping that disabled transition. */
    private void refreshPreview() {
        if (MotionPreview.resolve(mode, spec.openEnabled, spec.closeEnabled, spec.unlocked) != mode) {
            play();
        }
    }

    private void persistInline() {
        if (!recorded) {
            if (a instanceof Home && ((Home) a).p == prefs) {
                SettingsHistory.recordCurrent((Home) a);
            }
            recorded = true;
        }
        saveChanges();
    }

    private void restoreOpened() {
        openedSpec.save(prefs);
        if (prefs.getBoolean(Fx.ALL_OFF, false) != openedAllOff) {
            Compat.applyPrefs(prefs.edit().putBoolean(Fx.ALL_OFF, openedAllOff));
            if (a instanceof Home && ((Home) a).p == prefs) {
                ((Home) a).allOffChanged();
            }
        }
    }

    private void saveChanges() {
        spec.save(prefs);
        if (prefs.getBoolean(Fx.ALL_OFF, false) != allOff) {
            Compat.applyPrefs(prefs.edit().putBoolean(Fx.ALL_OFF, allOff));
            if (a instanceof Home && ((Home) a).p == prefs) {
                ((Home) a).allOffChanged();
            }
        }
    }

    private void updateCurve() {
        play();
    }

    private Button button(int res, final Runnable action) {
        Button b = new Button(a, null, android.R.attr.borderlessButtonStyle);
        Compat.setAllCaps(b, false);
        b.setTypeface(FontManager.current);
        b.setText(res);
        b.setTextColor(handle);
        b.setMinWidth(dp(52));
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (action != null) action.run();
            }
        });
        Fx.press(b, prefs, 0.94f);
        return b;
    }

    private void spinner(final Spinner view, int res, final IntGetter current, final IntSetter change) {
        spinner(view, a.getString(res).split(","), current, change);
    }

    private void spinner(final Spinner view, final String[] labels, final IntGetter current, final IntSetter change) {
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(a, android.R.layout.simple_spinner_item, labels) {
            @Override
            public View getView(int i, View old, ViewGroup parent) {
                TextView tv = (TextView) super.getView(i, old, parent);
                tv.setTypeface(FontManager.current);
                tv.setTextColor(ink);
                return tv;
            }

            @Override
            public View getDropDownView(int i, View old, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(i, old, parent);
                return StyledSpinner.dropDown(tv, i, view, ink, graphSurface, handle, FontManager.current);
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        view.setAdapter(adapter);
        StyledSpinner.configure(view, a, ink, graphSurface);
        view.setSelection(Compat.clamp(current.get(), 0, Math.max(0, labels.length - 1)), false);
        view.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onNothingSelected(AdapterView<?> v) {}

            @Override
            public void onItemSelected(AdapterView<?> v, View child, int pos, long id) {
                if (!Compat.isAttached(v) || !v.isEnabled() || pos < 0 || pos >= labels.length
                        || pos != v.getSelectedItemPosition() || pos == current.get()) {
                    return;
                }
                change.set(pos);
                persistInline();
            }
        });
    }

    private SeekBar addSlider(
        LinearLayout parent,
        final int res,
        int initial,
        final int low,
        int high,
        final String unit,
        final Integer previewPhase,
        final IntSetter change
    ) {
        final String titlePrefix = a.getString(res);
        final int[] current = new int[]{ initial };
        final TextView label = caption(titlePrefix + "    " + initial + " " + unit);
        parent.addView(label);
        final SeekBar bar = new SeekBar(a);
        bar.setMax(high - low);
        bar.setProgress(Compat.clamp(initial - low, 0, high - low));
        bar.setContentDescription(titlePrefix);
        Compat.tintSeekBar(bar, accent);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean tracking = false;

            @Override
            public void onProgressChanged(SeekBar view, int position, boolean user) {
                int val = position + low;
                current[0] = val;
                label.setText(titlePrefix + "    " + val + " " + unit);
                if (user) {
                    change.set(val);
                    persistInline();
                    if (!tracking) {
                        if (previewPhase != null) play(previewPhase.intValue());
                        else play();
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar view) {
                tracking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar view) {
                tracking = false;
                persistInline();
                if (previewPhase != null) play(previewPhase.intValue());
                else play();
            }
        });
        parent.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        NumberEdit.attach(
            label, a, titlePrefix, unit, low, high,
            new NumberEdit.IntSupplier() {
                @Override
                public int get() {
                    return current[0];
                }
            },
            ink, accent,
            new NumberEdit.IntConsumer() {
                @Override
                public void accept(int value) {
                    bar.setProgress(value - low);
                    current[0] = value;
                    label.setText(titlePrefix + "    " + value + " " + unit);
                    change.set(value);
                    persistInline();
                    if (previewPhase != null) play(previewPhase.intValue());
                    else play();
                }
            }
        );
        return bar;
    }

    private Choice addChoice(
        LinearLayout parent,
        int title,
        int labels,
        IntGetter current,
        final int phase,
        final IntDescriber descOf,
        final IntSetter set
    ) {
        final Spinner select = new Spinner(a);
        select.setContentDescription(a.getString(title));
        final TextView descView = caption(descOf.describe(current.get()));
        descView.setTextSize(12f);
        descView.setTextColor(secondary);
        descView.setPadding(dp(5), 0, dp(5), dp(6));
        spinner(select, labels, current, new IntSetter() {
            @Override
            public void set(int val) {
                set.set(val);
                descView.setText(descOf.describe(val));
                play(phase);
            }
        });
        Button demo = button(R.string.motion_preview, new Runnable() {
            @Override
            public void run() {
                play(phase);
            }
        });
        parent.addView(caption(a.getString(title)));
        LinearLayout r = row();
        r.addView(select, equal());
        r.addView(demo);
        parent.addView(r);
        parent.addView(descView);
        return new Choice(select, demo, descView);
    }

    private CheckBox toggle(int name, boolean enabled, final BoolSetter change) {
        CheckBox cb = new CheckBox(a);
        cb.setTypeface(FontManager.current);
        cb.setText(name);
        cb.setTextColor(ink);
        cb.setChecked(enabled);
        cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                change.set(checked);
                persistInline();
            }
        });
        Fx.press(cb, prefs, 0.985f);
        return cb;
    }

    private LinearLayout.LayoutParams indented() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(22);
        return lp;
    }

    private static void enableTree(View v, boolean enabled) {
        v.setEnabled(enabled);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            int count = vg.getChildCount();
            for (int i = 0; i < count; i++) {
                enableTree(vg.getChildAt(i), enabled);
            }
        }
    }

    public void show() {
        show(null);
    }

    public void show(final LinearLayout host) {
        inline = (host != null);
        final Runnable finishEditor = new Runnable() {
            @Override
            public void run() {
                if (host == null) {
                    if (dialog != null) dialog.dismiss();
                } else {
                    stopPreviewAnimators();
                    host.removeAllViews();
                    new MotionDialog(a, prefs).show(host);
                }
            }
        };

        Configuration cfg = a.getResources().getConfiguration();
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int screenWdp = Compat.screenWidthDp(cfg) > 0 ? Compat.screenWidthDp(cfg) : Math.round(dm.widthPixels / density);
        int screenHdp = Compat.screenHeightDp(cfg) > 0 ? Compat.screenHeightDp(cfg) : Math.round(dm.heightPixels / density);
        boolean wide = screenWdp >= 660 && screenWdp > screenHdp;

        Dialog dlg = null;
        if (host == null) {
            dlg = getDialog();
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        }

        LinearLayout body = column();
        body.setPadding(dp(20), dp(10), dp(20), dp(18));
        GradientDrawable bodyBg = new GradientDrawable();
        bodyBg.setColor(dark ? 0xff171a20 : 0xfffcfcfe);
        bodyBg.setCornerRadius(DialogCorners.radiusPx(prefs, density));
        Compat.setBackground(body, bodyBg);

        LinearLayout headerRow = row();
        TextView titleView = caption(a.getString(R.string.motion_settings));
        titleView.setTextSize(20f);
        titleView.setTypeface(FontManager.current, Typeface.BOLD);
        headerRow.addView(titleView, equal());
        if (!inline) {
            headerRow.addView(button(R.string.z_cancel, new Runnable() {
                @Override
                public void run() {
                    restoreOpened();
                    finishEditor.run();
                }
            }));
            headerRow.addView(button(R.string.motion_save, new Runnable() {
                @Override
                public void run() {
                    persistInline();
                    finishEditor.run();
                }
            }));
        }
        body.addView(headerRow);

        final LinearLayout left = column();
        left.addView(miniature, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] syncUiHolder = new Runnable[1];

        final CheckBox customCurveCheck = toggle(R.string.motion_custom_curve, spec.customCurve, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.customCurve = checked;
                if (syncUiHolder[0] != null) syncUiHolder[0].run();
                updateCurve();
            }
        });
        customCurveSwitch = customCurveCheck;

        CheckBox keepConstantCornerCheck = toggle(R.string.motion_keep_constant_radius, spec.keepConstantCornerRadius, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.keepConstantCornerRadius = checked;
                play();
            }
        });
        TextView keepConstantCornerHint = caption(a.getString(R.string.motion_keep_constant_radius_hint));
        keepConstantCornerHint.setTextSize(12f);
        keepConstantCornerHint.setTextColor(secondary);
        keepConstantCornerHint.setPadding(dp(26), 0, dp(5), dp(6));

        final LinearLayout form = column();
        form.setPadding(wide ? dp(16) : 0, 0, 0, 0);
        form.addView(customCurveCheck);
        form.addView(caption(a.getString(R.string.motion_curve)));
        String[] rawPresets = a.getString(R.string.motion_presets).split(",");
        final int presetCount = Math.min(rawPresets.length, MotionSpec.PRESETS.length);
        String[] presetLabels = new String[presetCount];
        System.arraycopy(rawPresets, 0, presetLabels, 0, presetCount);
        spinner(presets, presetLabels, new IntGetter() {
            @Override
            public int get() {
                return Compat.clamp(spec.preset, 0, Math.max(0, presetCount - 1));
            }
        }, new IntSetter() {
            @Override
            public void set(int idx) {
                spec.usePreset(idx);
                if (!spec.customCurve) {
                    spec.customCurve = true;
                    customCurveCheck.setChecked(true);
                }
                if (syncUiHolder[0] != null) syncUiHolder[0].run();
                updateCurve();
            }
        });
        form.addView(presets, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));

        TextView timingHint = caption(a.getString(R.string.motion_timing_hint));
        timingHint.setTextSize(12f);
        timingHint.setTextColor(secondary);
        form.addView(timingHint);

        addSlider(form, R.string.motion_duration, spec.duration, 100, 2000, "ms",
                Integer.valueOf(MotionPreview.OPEN), new IntSetter() {
                    @Override
                    public void set(int val) {
                        spec.duration = val;
                    }
                });
        addSlider(form, R.string.motion_close_duration, spec.closeDuration, 100, 2000, "ms",
                Integer.valueOf(MotionPreview.CLOSE), new IntSetter() {
                    @Override
                    public void set(int val) {
                        spec.closeDuration = val;
                    }
                });
        addSlider(form, R.string.motion_radius, spec.radius, 0, 48, "dp", null, new IntSetter() {
            @Override
            public void set(int val) {
                spec.radius = val;
            }
        });
        form.addView(keepConstantCornerCheck);
        form.addView(keepConstantCornerHint);

        // --- Layer A: Independent Transition Surface Mask Controls (Floating icon, duration and color) ---
        final LinearLayout maskSection = column();
        final SeekBar maskIconSize = addSlider(maskSection, R.string.motion_mask_icon_size,
                spec.maskIconSizeDp, 32, 128, "dp", null, new IntSetter() {
                    @Override
                    public void set(int val) {
                        spec.maskIconSizeDp = val;
                        play(mode == MotionPreview.CLOSE ? MotionPreview.CLOSE : MotionPreview.OPEN);
                    }
                });
        final Runnable maskIconSizeState = new Runnable() {
            @Override
            public void run() {
                boolean en = spec.showIconOnOpenMask || spec.showIconOnCloseMask;
                maskIconSize.setEnabled(en);
                Compat.setViewAlpha(maskIconSize, en ? 1f : 0.45f);
            }
        };
        final CheckBox iconOnOpenMask = toggle(R.string.motion_show_icon_on_open_mask,
                spec.showIconOnOpenMask, new BoolSetter() {
                    @Override
                    public void set(boolean checked) {
                        spec.showIconOnOpenMask = checked;
                        play(MotionPreview.OPEN);
                        maskIconSizeState.run();
                    }
                });
        final CheckBox iconOnCloseMask = toggle(R.string.motion_show_icon_on_close_mask,
                spec.showIconOnCloseMask, new BoolSetter() {
                    @Override
                    public void set(boolean checked) {
                        spec.showIconOnCloseMask = checked;
                        play(MotionPreview.CLOSE);
                        maskIconSizeState.run();
                    }
                });

        final GradientDrawable maskSwatchBg = new GradientDrawable();
        maskSwatchBg.setShape(GradientDrawable.OVAL);
        maskSwatchBg.setColor(resolvedMaskColor());
        maskSwatchBg.setStroke(Math.max(dp(1), 1), ColorMath.setAlphaComponent(ink, 72));

        final TextView maskColorValueText = caption("");
        maskColorValueText.setTextSize(13f);
        maskColorValueText.setTextColor(secondary);

        final Runnable refreshMaskColorChip = new Runnable() {
            @Override
            public void run() {
                int resolved = resolvedMaskColor();
                maskSwatchBg.setColor(resolved);
                if (spec.transitionMaskColor == MotionSpec.FOLLOW_THEME_COLOR) {
                    maskColorValueText.setText(
                        a.getString(R.string.motion_color_follow_theme)
                            + " (" + MaskColorPicker.formatHex(resolved) + ")"
                    );
                } else {
                    maskColorValueText.setText(MaskColorPicker.formatHex(resolved));
                }
            }
        };
        refreshMaskColorChip.run();

        final LinearLayout maskColorRow = row();
        maskColorRow.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable colorRowBg = new GradientDrawable();
        colorRowBg.setColor(graphSurface);
        colorRowBg.setCornerRadius((float) dp(10));
        Compat.setBackground(maskColorRow, colorRowBg);
        View swatchDot = new View(a);
        Compat.setBackground(swatchDot, maskSwatchBg);
        maskColorRow.addView(swatchDot, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView maskColorTitle = caption(a.getString(R.string.motion_mask_color));
        maskColorTitle.setPadding(dp(10), 0, dp(6), 0);
        maskColorRow.addView(maskColorTitle, equal());
        maskColorRow.addView(maskColorValueText);
        maskColorRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MaskColorPicker.show(a, prefs, spec.transitionMaskColor, tileSurface,
                        new MaskColorPicker.OnColorCommitListener() {
                            @Override
                            public void onCommit(int chosen) {
                                spec.transitionMaskColor = chosen;
                                refreshMaskColorChip.run();
                                persistInline();
                                play(mode == MotionPreview.CLOSE ? MotionPreview.CLOSE : MotionPreview.OPEN);
                            }
                        });
            }
        });
        Fx.press(maskColorRow, prefs, 0.97f);

        final LinearLayout maskControlsBox = column();
        addSlider(maskControlsBox, R.string.motion_mask_duration, spec.maskDurationMs,
                0, MotionSpec.MAX_MASK_DURATION_MS, "ms", null, new IntSetter() {
                    @Override
                    public void set(int val) {
                        spec.maskDurationMs = val;
                    }
                });
        LinearLayout.LayoutParams colorRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        colorRowLp.topMargin = dp(4);
        colorRowLp.bottomMargin = dp(6);
        maskControlsBox.addView(maskColorRow, colorRowLp);

        TextView maskHint = caption(a.getString(R.string.motion_overlay_hint));
        maskHint.setTextSize(12f);
        maskHint.setTextColor(secondary);
        maskSection.addView(iconOnOpenMask);
        maskSection.addView(iconOnCloseMask);
        maskSection.addView(maskControlsBox, indented());
        maskSection.addView(maskHint);
        form.addView(maskSection);

        // --- Layer B: Independent Open-App Style Section (6 independent styles) ---
        final LinearLayout openSection = column();
        final Choice openChoice = addChoice(
            openSection, R.string.motion_open, R.string.motion_opens,
            new IntGetter() {
                @Override
                public int get() {
                    return spec.getOpening();
                }
            },
            MotionPreview.OPEN,
            new IntDescriber() {
                @Override
                public String describe(int id) {
                    return styleDesc(MotionStyle.fromId(id));
                }
            },
            new IntSetter() {
                @Override
                public void set(int id) {
                    spec.setOpening(id);
                    if (syncUiHolder[0] != null) syncUiHolder[0].run();
                }
            }
        );
        final CheckBox openTileFadeSwitch = toggle(R.string.motion_open_tile_fade,
                spec.openTileFade, new BoolSetter() {
                    @Override
                    public void set(boolean checked) {
                        spec.openTileFade = checked;
                        play(MotionPreview.OPEN);
                    }
                });
        openSection.addView(openTileFadeSwitch);

        // --- Layer B: Independent Close / Return-Home Style Section (6 independent styles — 6x6 free mixing) ---
        final LinearLayout closeSection = column();
        final Choice closeChoice = addChoice(
            closeSection, R.string.motion_close, R.string.motion_closes,
            new IntGetter() {
                @Override
                public int get() {
                    return spec.getClosing();
                }
            },
            MotionPreview.CLOSE,
            new IntDescriber() {
                @Override
                public String describe(int id) {
                    return styleDesc(MotionStyle.fromId(id));
                }
            },
            new IntSetter() {
                @Override
                public void set(int id) {
                    spec.setClosing(id);
                    if (syncUiHolder[0] != null) syncUiHolder[0].run();
                }
            }
        );
        final TextView closeFollowModeLabel = caption(a.getString(R.string.motion_follow_mode));
        closeFollowModeLabel.setTextSize(13f);
        closeFollowModeLabel.setTextColor(secondary);
        final Spinner closeFollowMode = new Spinner(a);
        closeFollowMode.setContentDescription(a.getString(R.string.motion_follow_mode));
        spinner(closeFollowMode, R.string.motion_follow_modes, new IntGetter() {
            @Override
            public int get() {
                return spec.followMode;
            }
        }, new IntSetter() {
            @Override
            public void set(int val) {
                spec.followMode = val;
                play(MotionPreview.CLOSE);
            }
        });
        final CheckBox closeTileFadeSwitch = toggle(R.string.motion_close_tile_fade,
                spec.closeTileFade, new BoolSetter() {
                    @Override
                    public void set(boolean checked) {
                        spec.closeTileFade = checked;
                        play(MotionPreview.CLOSE);
                    }
                });
        closeSection.addView(closeFollowModeLabel, indented());
        LinearLayout.LayoutParams followSpinLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        followSpinLp.leftMargin = dp(22);
        closeSection.addView(closeFollowMode, followSpinLp);
        closeSection.addView(closeTileFadeSwitch, indented());

        // --- App Drawer Home-Screen Background Dimming Toggle ---
        final CheckBox drawerLayeredSwitch = toggle(R.string.motion_drawer_layered,
                spec.drawerDimEnabled, new BoolSetter() {
                    @Override
                    public void set(boolean checked) {
                        spec.drawerDimEnabled = checked;
                    }
                });
        TextView drawerLayeredHint = caption(a.getString(R.string.motion_drawer_layered_hint));
        drawerLayeredHint.setTextSize(12f);
        drawerLayeredHint.setTextColor(secondary);
        drawerLayeredHint.setPadding(dp(26), 0, dp(5), dp(6));

        // --- Unlock Entrance Section (3 styles preserved) ---
        final Spinner unlockStyle = new Spinner(a);
        unlockStyle.setContentDescription(a.getString(R.string.motion_unlock));
        spinner(unlockStyle, R.string.motion_unlocks, new IntGetter() {
            @Override
            public int get() {
                return spec.entrance;
            }
        }, new IntSetter() {
            @Override
            public void set(int val) {
                spec.entrance = val;
                play(MotionPreview.UNLOCK);
            }
        });
        final Button unlockPreview = button(R.string.motion_preview, new Runnable() {
            @Override
            public void run() {
                play(MotionPreview.UNLOCK);
            }
        });
        final LinearLayout unlockRow = row();
        unlockRow.addView(unlockStyle, equal());
        unlockRow.addView(unlockPreview);

        form.addView(openSection);
        form.addView(closeSection);
        form.addView(drawerLayeredSwitch);
        form.addView(drawerLayeredHint);
        form.addView(unlockRow);
        form.addView(button(R.string.reset_default, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(a, Reset.Group.MOTION, finishEditor);
            }
        }));

        final Runnable sync = new Runnable() {
            @Override
            public void run() {
                boolean on = !allOff;
                if (form.isEnabled() != on) enableTree(form, on);
                float baseAlpha = on ? 1f : 0.45f;
                Compat.setViewAlpha(left, baseAlpha);
                Compat.setViewAlpha(form, baseAlpha);
                Compat.setViewAlpha(presets, (on && spec.customCurve) ? 1f : 0.60f);

                boolean anyTransition = on && (spec.openEnabled || spec.closeEnabled);
                maskSection.setVisibility(anyTransition ? View.VISIBLE : View.GONE);
                iconOnOpenMask.setEnabled(anyTransition);
                iconOnCloseMask.setEnabled(anyTransition);
                maskIconSizeState.run();
                maskIconSize.setEnabled(maskIconSize.isEnabled() && anyTransition);
                maskControlsBox.setVisibility(anyTransition ? View.VISIBLE : View.GONE);
                enableTree(maskControlsBox, anyTransition);
                maskColorRow.setClickable(anyTransition);

                openSection.setVisibility((on && spec.openEnabled) ? View.VISIBLE : View.GONE);
                closeSection.setVisibility((on && spec.closeEnabled) ? View.VISIBLE : View.GONE);

                openChoice.style.setEnabled(on && spec.openEnabled);
                openChoice.preview.setEnabled(on && spec.openEnabled);
                boolean openFollows = on && spec.openEnabled && spec.openStyle.followsIcon;
                openTileFadeSwitch.setVisibility(openFollows ? View.VISIBLE : View.GONE);
                openTileFadeSwitch.setEnabled(openFollows);

                closeChoice.style.setEnabled(on && spec.closeEnabled);
                closeChoice.preview.setEnabled(on && spec.closeEnabled);
                boolean closeFollows = on && spec.closeEnabled && spec.closeStyle.followsIcon;
                closeFollowModeLabel.setVisibility(closeFollows ? View.VISIBLE : View.GONE);
                closeFollowMode.setVisibility(closeFollows ? View.VISIBLE : View.GONE);
                closeFollowMode.setEnabled(closeFollows);
                closeTileFadeSwitch.setVisibility(closeFollows ? View.VISIBLE : View.GONE);
                closeTileFadeSwitch.setEnabled(closeFollows);

                drawerLayeredSwitch.setEnabled(on);
                unlockStyle.setEnabled(on && spec.unlocked);
                unlockPreview.setEnabled(on && spec.unlocked);
                Compat.setViewAlpha(unlockRow, (on && spec.unlocked) ? 1f : 0.45f);
                miniature.setEnabled(on && (spec.openEnabled || spec.closeEnabled || spec.unlocked));
            }
        };
        syncUiHolder[0] = sync;

        CheckBox openSwitch = toggle(R.string.motion_open_enabled, spec.openEnabled, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.openEnabled = checked;
                sync.run();
                if (checked) play(MotionPreview.OPEN);
                else refreshPreview();
            }
        });
        CheckBox closeSwitch = toggle(R.string.motion_close_enabled, spec.closeEnabled, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.closeEnabled = checked;
                sync.run();
                if (checked) play(MotionPreview.CLOSE);
                else refreshPreview();
            }
        });
        CheckBox unlockSwitch = toggle(R.string.motion_unlock, spec.unlocked, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.unlocked = checked;
                sync.run();
                if (checked) play(MotionPreview.UNLOCK);
                else refreshPreview();
            }
        });
        CheckBox editSwitch = toggle(R.string.backup_motion_edit_enabled, spec.editEnabled, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                spec.editEnabled = checked;
            }
        });
        CheckBox allOffSwitch = toggle(R.string.motion_all_off, allOff, new BoolSetter() {
            @Override
            public void set(boolean checked) {
                allOff = checked;
                if (checked) {
                    stopPreviewAnimators();
                    fraction = 0f;
                    previewMaskEnvelope = 0f;
                    miniature.invalidate();
                }
                sync.run();
                if (!checked) play();
            }
        });

        sync.run();
        body.addView(allOffSwitch, 1, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView allOffHint = caption(a.getString(R.string.motion_all_off_hint));
        allOffHint.setTextSize(12f);
        allOffHint.setTextColor(secondary);
        allOffHint.setPadding(dp(5), 0, dp(5), dp(8));
        body.addView(allOffHint, 2, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        CheckBox[] switches = new CheckBox[]{ openSwitch, closeSwitch, unlockSwitch, editSwitch };
        int perRow = (screenWdp >= 480) ? 4 : 2;
        for (int start = 0; start < switches.length; start += perRow) {
            LinearLayout groupRow = row();
            int end = Math.min(start + perRow, switches.length);
            for (int j = start; j < end; j++) {
                groupRow.addView(switches[j], equal());
            }
            body.addView(groupRow);
        }
        TextView editHint = caption(a.getString(R.string.motion_edit_hint));
        editHint.setTextSize(12f);
        editHint.setTextColor(secondary);
        body.addView(editHint);

        if (host != null) {
            body.addView(left, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(176)));
            body.addView(form, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            Compat.addOnAttachStateChangeListener(body, new Compat.AttachStateListener() {
                @Override
                public void onAttachedToWindow(View v) {
                    updateCurve();
                }

                @Override
                public void onDetachedFromWindow(View v) {
                    stopPreviewAnimators();
                }
            });
            host.addView(body, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return;
        }

        ScrollView scroll = new ScrollView(a);
        scroll.addView(form);
        LinearLayout content = wide ? row() : column();
        if (wide) {
            content.addView(left, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            content.addView(scroll, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        } else {
            content.addView(left, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(176)));
            content.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        body.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        dlg.setContentView(body);
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                stopPreviewAnimators();
            }
        });
        if (a instanceof Home) {
            ((Home) a).showDialogKeepingBars(dlg);
        } else {
            CompatDialogChrome.show(dlg);
        }
        Window w = dlg.getWindow();
        if (w != null) {
            Compat.setDimAmount(w, 0f);
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(
                Math.min(dp(1040), dp(screenWdp - 16)),
                Math.min(dp(800), dp(screenHdp - 52))
            );
        }
        CompatDialogChrome.applyWindowFix(dlg);
        updateCurve();
    }

    public void dismiss() {
        stopPreviewAnimators();
        if (dialog != null) dialog.dismiss();
    }

    private final class Preview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tile = new RectF();
        private final RectF selectedTile = new RectF();
        private final RectF icon = new RectF();
        private final RectF appCard = new RectF();
        private final RectF tmpLayerRect = new RectF();
        private final MotionScene scene = new MotionScene();

        Preview() {
            super(a);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(density);
            border.setColor(line);
            scene.surface = tileSurface;
            scene.tileSurface = tileSurface;
            scene.accent = handle;
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    play();
                }
            });
        }

        private void drawWallpaper(Canvas c, float w, float h, float scale) {
            int saved = c.save();
            if (scale > 1.0005f) c.scale(scale, scale, w * 0.5f, h * 0.5f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(previewBackdrop);
            c.drawRect(0f, 0f, w, h, paint);
            paint.setColor(ColorMath.setAlphaComponent(handle, dark ? 32 : 28));
            c.drawCircle(w * 0.18f, h * 0.25f, Math.min(w, h) * 0.42f, paint);
            c.drawCircle(w * 0.84f, h * 0.78f, Math.min(w, h) * 0.36f, paint);
            c.restoreToCount(saved);
        }

        private void drawCell(Canvas c, RectF r, float step, float round, boolean selected, float iconAlpha) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(tileSurface);
            c.drawRoundRect(r, round, round, paint);
            c.drawRoundRect(r, round, round, border);
            int alphaByte = Math.round(Compat.clamp(iconAlpha, 0f, 1f) * 255f);
            if (alphaByte > 0) {
                paint.setColor(selected ? handle : secondary);
                paint.setAlpha(selected ? alphaByte : Compat.clamp(Math.round(118f * iconAlpha), 0, 255));
                c.drawCircle(r.centerX(), r.centerY(), step * 0.16f, paint);
                paint.setAlpha(255);
            }
        }

        private void drawMockApp(Canvas c, float w, float h, float step) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dark ? 0xff1e232c : 0xfffafbfd);
            c.drawRect(0f, 0f, w, h, paint);
            paint.setColor(ColorMath.setAlphaComponent(handle, 42));
            c.drawRect(0f, 0f, w, step * 0.62f, paint);
            paint.setColor(ColorMath.setAlphaComponent(ink, 28));
            appCard.set(step * 0.35f, step * 0.92f, w - step * 0.35f, step * 1.48f);
            c.drawRoundRect(appCard, step * 0.14f, step * 0.14f, paint);
            appCard.set(step * 0.35f, step * 1.72f, w * 0.68f, step * 2.15f);
            c.drawRoundRect(appCard, step * 0.14f, step * 0.14f, paint);
        }

        @Override
        protected void onDraw(Canvas c) {
            float step = Math.min(getWidth() / 5f, getHeight() / 3f);
            float w = step * 5f;
            float h = step * 3f;
            if (step <= 0f) return;
            int origin = c.save();
            c.translate((getWidth() - w) / 2f, (getHeight() - h) / 2f);
            c.clipRect(0f, 0f, w, h);

            float round = Math.min(step * 0.3f, theme.radius * step / Math.max(1, dp(120)));
            float previewDp = step / 120f;
            boolean maskRunning = isMaskPreviewRunning();
            boolean running = isPreviewRunning();
            boolean openingNow = mode == MotionPreview.OPEN && !allOff && fraction < 1f && running;
            boolean closingMotionNow = mode == MotionPreview.CLOSE && !allOff && running;
            boolean closingMaskNow = mode == MotionPreview.CLOSE && !allOff && spec.closeMaskEnabled && maskRunning;
            float openSplit = openFadeSplit();
            float openT = Compat.clamp(fraction / openSplit, 0f, 1f);
            float openP = openCurve.getInterpolation(openT);
            float closeP = Compat.clamp(closeCurve.getInterpolation(fraction), 0f, 1f);

            selectedTile.set(step, step, step * 2f, step * 2f);
            selectedTile.inset(step * 0.067f, step * 0.067f);
            icon.set(selectedTile);
            icon.inset(step * 0.26f, step * 0.26f);
            scene.surface = resolvedMaskColor();
            scene.source(selectedTile, icon, null, w, h);
            scene.fromRadius = round;

            MotionFrame evalFrame = null;
            if (openingNow && fraction <= openSplit) {
                evalFrame = scene.evaluate(w, h, previewDp, spec, true, openT, openP, true);
            } else if (closingMotionNow) {
                evalFrame = scene.evaluate(w, h, previewDp, spec, false, fraction, closeP, true);
            }

            // Layer 0: Wallpaper.
            drawWallpaper(c, w, h, evalFrame != null ? evalFrame.wallpaperScale : 1f);

            // Layer 1: Desktop tile grid.
            int grid;
            if (evalFrame != null && evalFrame.gridActive && evalFrame.gridAlpha < 0.995f) {
                grid = Compat.saveLayerAlpha(c, tmpLayerRect, 0f, 0f, w, h,
                        Compat.clamp(Math.round(evalFrame.gridAlpha * 255f), 0, 255));
            } else {
                grid = c.save();
            }
            if (evalFrame != null && evalFrame.gridActive && evalFrame.gridScale != 1f) {
                c.scale(evalFrame.gridScale, evalFrame.gridScale,
                        w * evalFrame.gridPivotX, h * evalFrame.gridPivotY);
            }

            for (int i = 0; i < 15; i++) {
                float x = (i % 5) * step;
                float y = (i / 5) * step;
                tile.set(x, y, x + step, y + step);
                tile.inset(step * 0.067f, step * 0.067f);

                if (evalFrame != null && i == 6 && evalFrame.hideSourceTile) continue;
                int saved = c.save();
                if (mode == MotionPreview.UNLOCK && !allOff) {
                    MotionScene.enterTile(c, tile, i, i % 5, 243, w, h, spec.entrance, fraction, unlockCurve);
                }
                float cellIconAlpha = (evalFrame != null && i == 6) ? evalFrame.sourceTileIconAlpha : 1f;
                drawCell(c, tile, step, round, i == 6, cellIconAlpha);
                c.restoreToCount(saved);
            }
            c.restoreToCount(grid);

            // Layer A (Independent Transition Surface Mask) + Layer B (Independent Icon/Tile Motion).
            if (openingNow) {
                if (fraction > openSplit) {
                    float fadeT = Compat.clamp((fraction - openSplit) / (1f - openSplit), 0f, 1f);
                    int appAlpha = Compat.clamp(Math.round(fadeT * fadeT * (3f - 2f * fadeT) * 255f), 0, 255);
                    if (spec.openMaskEnabled) {
                        scene.drawMaskSurface(c, w, h, previewDp, spec, true, 1f, 1f, previewMaskEnvelope, true);
                    }
                    scene.drawMotion(c, w, h, previewDp, spec, true, 1f, 1f, true);
                    if (appAlpha > 0) {
                        int appLayer = Compat.saveLayerAlpha(c, tmpLayerRect, 0f, 0f, w, h, appAlpha);
                        drawMockApp(c, w, h, step);
                        c.restoreToCount(appLayer);
                    }
                } else {
                    if (spec.openMaskEnabled) {
                        scene.drawMaskSurface(c, w, h, previewDp, spec, true, openT, openP, previewMaskEnvelope, true);
                    }
                    scene.drawMotion(c, w, h, previewDp, spec, true, openT, openP, true);
                }
            } else if (closingMotionNow || closingMaskNow) {
                float closeRaw = closingMotionNow ? fraction : 1f;
                float closeEased = closingMotionNow ? closeP : 1f;
                if (spec.closeMaskEnabled) {
                    scene.drawMaskSurface(c, w, h, previewDp, spec, false, closeRaw, closeEased, previewMaskEnvelope, true);
                }
                if (closingMotionNow) {
                    scene.drawMotion(c, w, h, previewDp, spec, false, fraction, closeP, true);
                }
            }
            c.restoreToCount(origin);
        }
    }
}
