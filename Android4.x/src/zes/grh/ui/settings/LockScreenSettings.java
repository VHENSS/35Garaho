package zes.grh.ui.settings;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashMap;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.anim.MaskColorPicker;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.launcher.LockScreen;

/**
 * Settings for the optional in-launcher lock page, with a large live editor preview:
 * tap an element to select it, drag it to move it (magnetic snap), and tune scale,
 * line spacing, alignment, visibility and SimpleDateFormat patterns.
 */
public final class LockScreenSettings {
    private static final String[] PART_RESET_FIELDS = new String[]{
        LockScreen.FIELD_SCALE, LockScreen.FIELD_DX, LockScreen.FIELD_DY,
        LockScreen.FIELD_ALIGN, LockScreen.FIELD_LINE
    };
    private static final String[] BASE_RESET_KEYS = new String[]{
        "lockscreen.enabled", "lockscreen.clockStyle", "lockscreen.dateVisible",
        "lockscreen.dateAbove", "lockscreen.dateAlign", "lockscreen.height",
        "lockscreen.unlockMode", "lockscreen.showStatus", "lockscreen.showNav"
    };

    private LockScreenSettings() {}

    public static void show(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.lock_screen_title));
        buildBody(panel, h, true, null);
        panel.show();
    }

    /** Same editor rendered inline in a parent Panel's right column. */
    public static void inline(Panel panel, Home h, Runnable rebuild) {
        buildBody(panel, h, false, rebuild);
    }

    private static void buildBody(final Panel panel, final Home h, final boolean standalone, final Runnable rebuild) {
        final SharedPreferences p = h.p;
        if (standalone) panel.useColumn(0);

        final LockScreen[] previewRef = new LockScreen[1];
        final HashMap<String, TextView> offsetLabels = new HashMap<String, TextView>();

        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                if (previewRef[0] != null) previewRef[0].invalidate();
                h.refreshLockScreen();
            }
        };

        final Runnable updateOffsets = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < LockScreen.PARTS.size(); i++) {
                    String part = LockScreen.PARTS.get(i);
                    TextView tv = offsetLabels.get(part);
                    if (tv != null) {
                        tv.setText(h.getString(
                            R.string.lock_screen_part_offset,
                            p.getInt(LockScreen.partKey(part, LockScreen.FIELD_DX), 0),
                            p.getInt(LockScreen.partKey(part, LockScreen.FIELD_DY), 0)
                        ));
                    }
                }
            }
        };

        panel.section(h.getString(R.string.lock_screen_preview));
        final RoundedClipFrameLayout frame = new RoundedClipFrameLayout(h, p, panel.d);
        final LockScreen previewView = new LockScreen(h, true);
        previewView.editMode = true;
        previewView.selectedPart = "time";
        previewView.onPartMoved = new LockScreen.PartMovedListener() {
            @Override
            public void onPartMoved(String part, int dx, int dy) {
                updateOffsets.run();
                if (previewRef[0] != null) previewRef[0].invalidate();
                h.refreshLockScreen();
            }
        };
        previewRef[0] = previewView;
        frame.addView(previewView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, panel.dp(300)
        );
        lp.setMargins(panel.dp(6), panel.dp(10), panel.dp(6), panel.dp(8));
        panel.column().addView(frame, lp);

        // Same aspect ratio as the real display, so dragging in the preview matches
        // the actual lock page in both landscape and portrait.
        frame.post(new Runnable() {
            @Override
            public void run() {
                int parentW = (frame.getParent() instanceof View)
                    ? ((View) frame.getParent()).getWidth()
                    : frame.getWidth();
                if (parentW > 0) {
                    DisplayMetrics dm = h.getResources().getDisplayMetrics();
                    float ratio = (float) dm.heightPixels / Math.max(1, dm.widthPixels);
                    // On wide screens leave usable side margins: swiping there scrolls
                    // the settings page while the preview itself is drag-to-move.
                    int targetW = Math.max(panel.dp(220), Math.min(parentW - panel.dp(8), panel.dp(620)));
                    int targetH = Compat.clamp((int) (targetW * ratio), panel.dp(220), panel.dp(720));
                    ViewGroup.LayoutParams rawLp = frame.getLayoutParams();
                    if (rawLp instanceof LinearLayout.LayoutParams) {
                        LinearLayout.LayoutParams lp2 = (LinearLayout.LayoutParams) rawLp;
                        lp2.width = targetW;
                        lp2.height = targetH;
                        lp2.gravity = Gravity.CENTER_HORIZONTAL;
                        frame.setLayoutParams(lp2);
                        frame.requestLayout();
                    }
                }
            }
        });

        panel.note(h.getString(R.string.lock_screen_edit_hint));
        panel.toggle(R.string.lock_screen_snap, LockScreen.SNAP_KEY, true, new Runnable() {
            @Override
            public void run() {
                if (previewRef[0] != null) previewRef[0].invalidate();
            }
        });

        addBoldLabel(panel, h, R.string.lock_screen_quick_align);
        final int[] hAlignIds = new int[]{R.string.lock_screen_align_h_left, R.string.lock_screen_align_h_center, R.string.lock_screen_align_h_right};
        final int[] vAlignIds = new int[]{R.string.lock_screen_align_v_top, R.string.lock_screen_align_v_center, R.string.lock_screen_align_v_bottom};
        for (int axis = 0; axis < 2; axis++) {
            LinearLayout alignRow = new LinearLayout(h);
            alignRow.setOrientation(LinearLayout.HORIZONTAL);
            final int[] ids = axis == 0 ? hAlignIds : vAlignIds;
            for (int i = 0; i < 3; i++) {
                TextView btn = new TextView(h);
                btn.setText(h.getString(ids[i]));
                btn.setTextSize(12.5f);
                btn.setTextColor(h.getInk());
                btn.setTypeface(FontManager.current);
                btn.setGravity(Gravity.CENTER);
                btn.setPadding(panel.dp(2), panel.dp(9), panel.dp(2), panel.dp(9));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(ColorMath.setAlphaComponent(h.getAccent(), 26));
                bg.setCornerRadius(panel.dp(10));
                btn.setBackgroundDrawable(bg);
                final int edge = i;
                final int ax = axis;
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String part = previewView.selectedPart == null ? "time" : previewView.selectedPart;
                        if (previewView.alignPart(part, ax, edge)) {
                            updateOffsets.run();
                            refresh.run();
                        }
                    }
                });
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                blp.setMargins(panel.dp(2), panel.dp(2), panel.dp(2), panel.dp(2));
                alignRow.addView(btn, blp);
            }
            panel.column().addView(alignRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        panel.note(h.getString(R.string.lock_screen_quick_align_hint));

        panel.toggle(R.string.lock_screen_enable, "lockscreen.enabled", false, new Runnable() {
            @Override
            public void run() {
                refresh.run();
                if (p.getBoolean("lockscreen.enabled", false)) {
                    // Enabling locks immediately; showLockScreen closes the settings stack.
                    h.board.post(new Runnable() {
                        @Override
                        public void run() {
                            if (h.p.getBoolean("lockscreen.enabled", false)) h.showLockScreen();
                        }
                    });
                } else {
                    h.hideLockScreen();
                }
            }
        });
        panel.note(h.getString(R.string.lock_screen_enable_hint));
        panel.row(h.getString(R.string.lock_screen_lock_now), R.drawable.ic_lock, false, new Runnable() {
            @Override
            public void run() {
                h.showLockScreen();
            }
        });

        panel.section(h.getString(R.string.lock_screen_wall_custom));
        panel.toggle(R.string.lock_screen_wall_custom, "lockscreen.customWall", false, refresh);
        if (p.getBoolean("lockscreen.customWall", false)) {
            panel.row(h.getString(R.string.lock_screen_wall_choose), R.drawable.ic_theme, false, new Runnable() {
                @Override
                public void run() {
                    h.chooseLockWallpaper();
                }
            });
        }
        panel.note(h.getString(R.string.lock_screen_wall_hint));

        panel.section(h.getString(R.string.lock_screen_mask_section));
        panel.toggle(R.string.lock_screen_mask_enabled, LockScreen.MASK_ENABLED_KEY, true, refresh);
        panel.slider(h.getString(R.string.lock_screen_mask_opacity), LockScreen.MASK_OPACITY_KEY,
            LockScreen.DEFAULT_MASK_OPACITY, 0, 100, "%", refresh);
        panel.row(h.getString(R.string.lock_screen_mask_color), R.drawable.ic_theme, false, new Runnable() {
            @Override
            public void run() {
                MaskColorPicker.show(h, p, p.getInt(LockScreen.MASK_COLOR_KEY, LockScreen.DEFAULT_MASK_COLOR), h.getInk(),
                    new MaskColorPicker.OnColorCommitListener() {
                        @Override
                        public void onCommit(int storedColor) {
                            Compat.applyPrefs(p.edit().putInt(LockScreen.MASK_COLOR_KEY, storedColor));
                            refresh.run();
                        }
                    });
            }
        });
        panel.note(h.getString(R.string.lock_screen_mask_color_hint));

        panel.section(h.getString(R.string.lock_screen_text_section));
        addBoldLabel(panel, h, R.string.lock_screen_font_family);
        final TextView[] famRows = new TextView[6];
        final int[] famIds = new int[]{R.string.lock_screen_font_follow, R.string.lock_screen_font_vhenssans,
            R.string.lock_screen_font_sans, R.string.lock_screen_font_serif,
            R.string.lock_screen_font_mono, R.string.lock_screen_font_imported};
        final Runnable paintFam = new Runnable() {
            @Override
            public void run() {
                paintChoices(h, famRows, famIds, Compat.clamp(p.getInt(LockScreen.FONT_FAMILY_KEY, 0), 0, 5));
            }
        };
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            famRows[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt(LockScreen.FONT_FAMILY_KEY, idx));
                    paintFam.run();
                    refresh.run();
                }
            });
        }
        paintFam.run();
        addBoldLabel(panel, h, R.string.lock_screen_font_weight);
        final TextView[] wRows = new TextView[5];
        final int[] wIds = new int[]{R.string.lock_screen_weight_thin, R.string.lock_screen_weight_light,
            R.string.lock_screen_weight_regular, R.string.lock_screen_weight_medium, R.string.lock_screen_weight_bold};
        final Runnable paintWeight = new Runnable() {
            @Override
            public void run() {
                paintChoices(h, wRows, wIds, Compat.clamp(p.getInt(LockScreen.FONT_WEIGHT_KEY, 2), 0, 4));
            }
        };
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            wRows[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt(LockScreen.FONT_WEIGHT_KEY, idx));
                    paintWeight.run();
                    refresh.run();
                }
            });
        }
        paintWeight.run();
        addBoldLabel(panel, h, R.string.lock_screen_text_color);
        panel.row(h.getString(R.string.lock_screen_text_color_pick), R.drawable.ic_theme, false, new Runnable() {
            @Override
            public void run() {
                MaskColorPicker.show(h, p, p.getInt(LockScreen.TEXT_COLOR_KEY, 0), h.getInk(),
                    new MaskColorPicker.OnColorCommitListener() {
                        @Override
                        public void onCommit(int storedColor) {
                            Compat.applyPrefs(p.edit().putInt(LockScreen.TEXT_COLOR_KEY, storedColor));
                            refresh.run();
                        }
                    });
            }
        });
        panel.row(h.getString(R.string.lock_screen_text_color_follow), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Compat.applyPrefs(p.edit().putInt(LockScreen.TEXT_COLOR_KEY, LockScreen.FOLLOW_THEME_TEXT));
                refresh.run();
            }
        });
        panel.note(h.getString(R.string.lock_screen_text_color_hint));

        if (standalone) panel.useColumn(1);
        panel.section(h.getString(R.string.lock_screen_clock_section));
        addBoldLabel(panel, h, R.string.lock_screen_clock_style);
        final TextView[] styleRows = new TextView[2];
        final int[] styleIds = new int[]{
            R.string.lock_screen_style_horizontal, R.string.lock_screen_style_vertical
        };
        final Runnable paintStyle = new Runnable() {
            @Override
            public void run() {
                paintChoices(h, styleRows, styleIds, p.getInt("lockscreen.clockStyle", 0));
            }
        };
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            styleRows[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt("lockscreen.clockStyle", idx));
                    paintStyle.run();
                    refresh.run();
                }
            });
        }
        paintStyle.run();

        panel.toggle(R.string.lock_screen_date_visible, "lockscreen.dateVisible", true, refresh);
        panel.toggle(R.string.lock_screen_date_follow, "lockscreen.dateFollow", true, refresh);
        addBoldLabel(panel, h, R.string.lock_screen_date_position);
        final TextView[] posRows = new TextView[2];
        final int[] posIds = new int[]{
            R.string.lock_screen_date_above, R.string.lock_screen_date_below
        };
        final Runnable paintPos = new Runnable() {
            @Override
            public void run() {
                paintChoices(h, posRows, posIds, p.getBoolean("lockscreen.dateAbove", true) ? 0 : 1);
            }
        };
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            posRows[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putBoolean("lockscreen.dateAbove", idx == 0));
                    paintPos.run();
                    refresh.run();
                }
            });
        }
        paintPos.run();

        addBoldLabel(panel, h, R.string.lock_screen_date_align);
        final TextView[] alignRows = new TextView[3];
        final int[] alignIds = new int[]{
            R.string.lock_screen_align_left, R.string.lock_screen_align_center, R.string.lock_screen_align_right
        };
        final Runnable paintAlign = new Runnable() {
            @Override
            public void run() {
                paintChoices(h, alignRows, alignIds, p.getInt("lockscreen.dateAlign", 0));
            }
        };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            alignRows[i] = panel.row("", 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt("lockscreen.dateAlign", idx));
                    paintAlign.run();
                    refresh.run();
                }
            });
        }
        paintAlign.run();

        panel.slider(h.getString(R.string.lock_screen_height), "lockscreen.height", 320, 180, 640, " dp", refresh);
        panel.note(h.getString(R.string.lock_screen_height_hint));

        panel.section(h.getString(R.string.lock_screen_formats_section));
        panel.note(h.getString(R.string.lock_screen_formats_note));
        addFormatField(panel, h, p, R.string.lock_screen_time_format, LockScreen.TIME_FORMAT_KEY,
            R.string.lock_screen_time_format_hint, refresh);
        addFormatField(panel, h, p, R.string.lock_screen_date_format, LockScreen.DATE_FORMAT_KEY,
            R.string.lock_screen_date_format_hint, refresh);
        addFormatField(panel, h, p, R.string.lock_screen_hint_format, LockScreen.HINT_FORMAT_KEY,
            R.string.lock_screen_hint_format_hint, refresh);

        panel.section(h.getString(R.string.lock_screen_edit_section));
        panel.note(h.getString(R.string.lock_screen_edit_controls_hint));
        for (int idx = 0; idx < LockScreen.PARTS.size(); idx++) {
            final String part = LockScreen.PARTS.get(idx);
            int nameId;
            if ("time".equals(part)) nameId = R.string.lock_screen_part_time;
            else if ("date".equals(part)) nameId = R.string.lock_screen_part_date;
            else nameId = R.string.lock_screen_part_hint;
            addBoldLabel(panel, h, nameId);
            if ("hint".equals(part)) {
                panel.toggle(R.string.lock_screen_show_hint, LockScreen.HINT_VISIBLE_KEY, true, refresh);
            }
            TextView offset = panel.text(h.getString(
                R.string.lock_screen_part_offset,
                p.getInt(LockScreen.partKey(part, LockScreen.FIELD_DX), 0),
                p.getInt(LockScreen.partKey(part, LockScreen.FIELD_DY), 0)
            ), 13f);
            Compat.setViewAlpha(offset, 0.70f);
            offset.setPadding(panel.dp(12), panel.dp(2), panel.dp(12), panel.dp(2));
            offsetLabels.put(part, offset);

            panel.slider(
                h.getString(R.string.lock_screen_part_scale),
                LockScreen.partKey(part, LockScreen.FIELD_SCALE), 100, 50, 200, "%", refresh
            );
            panel.slider(
                h.getString(R.string.lock_screen_part_line),
                LockScreen.partKey(part, LockScreen.FIELD_LINE), 100, 50, 200, "%", refresh
            );

            addBoldLabel(panel, h, R.string.lock_screen_part_align);
            final TextView[] aRows = new TextView[4];
            final int[] aIds = new int[]{
                R.string.lock_screen_part_align_follow, R.string.lock_screen_part_align_left,
                R.string.lock_screen_part_align_center, R.string.lock_screen_part_align_right
            };
            final Runnable paintPartAlign = new Runnable() {
                @Override
                public void run() {
                    paintChoices(h, aRows, aIds, p.getInt(LockScreen.partKey(part, LockScreen.FIELD_ALIGN), 0));
                }
            };
            for (int i = 0; i < 4; i++) {
                final int aIdx = i;
                aRows[i] = panel.row("", 0, false, new Runnable() {
                    @Override
                    public void run() {
                        Compat.applyPrefs(p.edit().putInt(LockScreen.partKey(part, LockScreen.FIELD_ALIGN), aIdx));
                        paintPartAlign.run();
                        refresh.run();
                    }
                });
            }
            paintPartAlign.run();

            panel.row(h.getString(R.string.lock_screen_part_reset), R.drawable.ic_reset, false, new Runnable() {
                @Override
                public void run() {
                    SharedPreferences.Editor e = p.edit();
                    for (int f = 0; f < PART_RESET_FIELDS.length; f++) {
                        e.remove(LockScreen.partKey(part, PART_RESET_FIELDS[f]));
                    }
                    Compat.applyPrefs(e);
                    h.toast(R.string.lock_screen_part_reset_done);
                    if (standalone) panel.saveAndDismiss();
                    else if (rebuild != null) rebuild.run();
                    h.board.post(new Runnable() {
                        @Override
                        public void run() {
                            LockScreenSettings.show(h);
                        }
                    });
                }
            });
        }

        if (standalone) panel.useColumn(0);
        panel.section(h.getString(R.string.lock_screen_unlock_section));
        addBoldLabel(panel, h, R.string.lock_screen_unlock_swipe);
        panel.note(h.getString(R.string.lock_screen_unlock_hint));

        panel.section(h.getString(R.string.lock_screen_bars_section));
        panel.toggle(R.string.lock_screen_show_status, "lockscreen.showStatus", false, new Runnable() {
            @Override
            public void run() {
                if (h.isLockShowing()) h.applyLockBars();
                refresh.run();
            }
        });
        panel.toggle(R.string.lock_screen_show_nav, "lockscreen.showNav", false, new Runnable() {
            @Override
            public void run() {
                if (h.isLockShowing()) h.applyLockBars();
                refresh.run();
            }
        });
        panel.note(h.getString(R.string.lock_screen_bars_hint));

        panel.section(h.getString(R.string.settings_section_reset));
        panel.row(h.getString(R.string.lock_screen_reset), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                SharedPreferences.Editor e = p.edit();
                for (int i = 0; i < BASE_RESET_KEYS.length; i++) {
                    e.remove(BASE_RESET_KEYS[i]);
                }
                List<String> layoutKeys = LockScreen.allLayoutKeys();
                for (int i = 0; i < layoutKeys.size(); i++) {
                    e.remove(layoutKeys.get(i));
                }
                Compat.applyPrefs(e);
                if (h.isLockShowing()) h.hideLockScreen();
                h.toast(R.string.lock_screen_reset_done);
                if (standalone) panel.saveAndDismiss();
                else if (rebuild != null) rebuild.run();
                h.board.post(new Runnable() {
                    @Override
                    public void run() {
                        LockScreenSettings.show(h);
                    }
                });
            }
        });
        updateOffsets.run();
    }

    private static TextView addBoldLabel(Panel panel, Home h, int id) {
        TextView tv = panel.text(h.getString(id), 15f);
        tv.setTypeface(FontManager.current, Typeface.BOLD);
        Compat.setViewAlpha(tv, 0.92f);
        tv.setPadding(panel.dp(12), panel.dp(12), panel.dp(12), panel.dp(4));
        return tv;
    }

    private static void addFormatField(
        Panel panel,
        Home h,
        final SharedPreferences p,
        int labelId,
        final String key,
        int hintId,
        final Runnable refresh
    ) {
        int ink = h.visuals.getInk();
        int accent = h.visuals.getAccent();
        LinearLayout wrap = new LinearLayout(h);
        wrap.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(h);
        title.setText(h.getString(labelId));
        title.setTextSize(15f);
        title.setTextColor(ink);
        title.setTypeface(FontManager.current, Typeface.BOLD);
        title.setPadding(panel.dp(12), panel.dp(10), panel.dp(12), panel.dp(4));
        wrap.addView(title, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        EditText edit = new EditText(h);
        String raw = p.getString(key, "");
        String current = raw != null ? raw : "";
        edit.setText(current);
        edit.setSelection(current.length());
        edit.setHint(h.getString(hintId));
        edit.setTypeface(FontManager.current);
        edit.setTextSize(14.5f);
        edit.setTextColor(ink);
        edit.setHintTextColor(ColorMath.setAlphaComponent(ink, 118));
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edit.setSingleLine(false);
        edit.setMinLines(1);
        edit.setMaxLines(3);
        edit.setGravity(Gravity.TOP | Gravity.LEFT);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(ColorMath.setAlphaComponent(accent, 18));
        bg.setCornerRadius((float) panel.dp(10));
        bg.setStroke(panel.dp(1), ColorMath.setAlphaComponent(ink, 34));
        Compat.setBackground(edit, bg);
        edit.setPadding(panel.dp(10), panel.dp(8), panel.dp(10), panel.dp(8));
        edit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                String value = s != null ? s.toString() : "";
                String stored = p.getString(key, "");
                if (!value.equals(stored != null ? stored : "")) {
                    Compat.applyPrefs(p.edit().putString(key, value));
                    refresh.run();
                }
            }
        });
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        editLp.setMargins(panel.dp(10), 0, panel.dp(10), panel.dp(4));
        wrap.addView(edit, editLp);
        panel.column().addView(wrap, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
    }

    private static void paintChoices(Home h, TextView[] rows, int[] ids, int current) {
        for (int i = 0; i < ids.length; i++) {
            if (rows[i] != null) {
                rows[i].setText((i == current ? "\u2713    " : "") + h.getString(ids[i]));
            }
        }
    }

    /**
     * API 14-19 rounded-corner container replacing API 21 ViewOutlineProvider + clipToOutline.
     * Pre-allocates Path and RectF so dispatchDraw allocates zero objects.
     */
    private static final class RoundedClipFrameLayout extends FrameLayout {
        private final SharedPreferences prefs;
        private final float density;
        private final Path clipPath = new Path();
        private final RectF clipRect = new RectF();
        private int lastW = -1;
        private int lastH = -1;
        private float lastR = -1f;

        RoundedClipFrameLayout(Home h, SharedPreferences prefs, float density) {
            super(h);
            this.prefs = prefs;
            this.density = density;
            if (Build.VERSION.SDK_INT < 18) {
                Compat.setLayerTypeSoftware(this);
            }
        }

        private void syncPath(int w, int h) {
            float r = Math.min(DialogCorners.radiusPx(prefs, density), h * 0.5f);
            if (w == lastW && h == lastH && r == lastR) return;
            lastW = w;
            lastH = h;
            lastR = r;
            clipPath.rewind();
            if (w > 0 && h > 0) {
                clipRect.set(0f, 0f, (float) w, (float) h);
                clipPath.addRoundRect(clipRect, r, r, Path.Direction.CW);
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            syncPath(w, h);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                super.dispatchDraw(canvas);
                return;
            }
            syncPath(w, h);
            if (lastR <= 0f) {
                super.dispatchDraw(canvas);
                return;
            }
            int save = canvas.save();
            canvas.clipPath(clipPath);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
        }
    }
}
