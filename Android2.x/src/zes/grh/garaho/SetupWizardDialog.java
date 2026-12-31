package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.grid.FocusAndLayerConfig;
import zes.grh.core.grid.GarahoGrid;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.KeyTesterDialog;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ 8-Step Keypad First-Run Setup Wizard.
 *
 * <p>Lifecycle invariants:</p>
 * <ul>
 *   <li><b>One wizard at a time.</b> {@code GarahoHomeCoordinator.onResume()} re-posts
 *       {@code openSetupWizard()} whenever {@link #shouldRun(SharedPreferences)} is true.
 *       Launching System Settings or the permission screen from inside the wizard pauses the
 *       Home activity; on return that onResume used to stack a second wizard on top of the
 *       old one. Finishing the top dialog then revealed the stale dialog at an earlier step
 *       (the "8/8 -> 5/8 loop") and left key focus divided. A process-wide active-instance
 *       guard in {@link #show()} makes re-entrant calls a no-op, so the dialog that was
 *       already on screen simply resumes at the same step.</li>
 *   <li><b>Finish is committed synchronously before dismissal.</b> {@code PREF_DONE} is
 *       written with {@link Compat#apply(SharedPreferences.Editor)} (a synchronous
 *       {@code commit()}), the dialog is dismissed, and only then are callbacks notified.
 *       The completed state therefore survives {@code am force-stop} and no later
 *       {@code onResume()} can reopen the wizard.</li>
 *   <li><b>No phantom OK.</b> OK activates the focused choice on its own ACTION_UP only when
 *       a matching ACTION_DOWN was observed; stray/long-press repeats and opening key-ups
 *       cannot skip a step. D-pad Up/Down wrap through the choices, OK activates, Back goes
 *       back one step (or finishes at the first step), the left soft key skips/finishes and
 *       the right soft key advances (Finish/Done on the last step).</li>
 * </ul>
 */
public final class SetupWizardDialog {
    public static final String PREF_DONE = "garaho.wizard.completed";

    /** The single live wizard instance (main thread only); guards re-entrant onResume. */
    private static SetupWizardDialog activeInstance;

    public static boolean shouldRun(SharedPreferences prefs) { return !prefs.getBoolean(PREF_DONE, false); }

    /** True while a wizard dialog is on screen (for tests/diagnostics). */
    public static boolean isShowing() { return activeInstance != null; }

    public interface Callbacks {
        void onApplyGrid(int cols, int rows, int preset);
        void onOpenPermissions();
        void onOpenBackupImport();
        void onFinished();
    }

    private static final class Choice {
        final String label; final Runnable action;
        Choice(String l, Runnable a) { label = l; action = a; }
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final GarahoKey.KeyConfig keyConfig;
    private final FocusAndLayerConfig focusConfig;
    private final int surfaceColor, inkColor, accentColor;
    private final Callbacks cb;

    private int step = 0, selIdx = 0;
    /** True between OK ACTION_DOWN and its matching ACTION_UP (fresh-press gating). */
    private boolean okDown = false;
    /** Set once finish() has committed PREF_DONE; suppresses duplicate finish/callback runs. */
    private boolean finished = false;
    private final List<Choice> choices = new ArrayList<Choice>();
    private final List<TextView> rows = new ArrayList<TextView>();
    private TextView titleTv, descTv;
    private LinearLayout listBox;
    private SoftkeyBarView soft;
    private Dialog dlg;

    public SetupWizardDialog(Activity activity, SharedPreferences prefs, GarahoKey.KeyConfig keyConfig,
                             FocusAndLayerConfig focusConfig, int surfaceColor, int inkColor, int accentColor,
                             Callbacks cb) {
        this.activity = activity; this.prefs = prefs; this.keyConfig = keyConfig; this.focusConfig = focusConfig;
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor; this.cb = cb;
    }

    public void show() {
        // Root-cause fix: never stack a second wizard over the one already on screen.
        // Re-entrant onResume (after System Settings / permissions / backup picker) calls
        // openSetupWizard() again while PREF_DONE is still unset; the existing dialog (and
        // its current step) simply stays in front.
        SetupWizardDialog current = activeInstance;
        if (current != null && current.dlg != null && current.dlg.isShowing()) return;
        activeInstance = this;
        try {
            showInternal();
        } catch (RuntimeException e) {
            if (activeInstance == this) activeInstance = null;
            throw e;
        }
    }

    private void showInternal() {
        float d = activity.getResources().getDisplayMetrics().density;
        int p10 = Math.round(10 * d);
        dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (handleKey(event)) return true;
                return super.dispatchKeyEvent(event);
            }
        };
        // Back is handled explicitly (step back / finish); no outside dismissal path may
        // drop the dialog without committing PREF_DONE.
        dlg.setCancelable(false);
        dlg.setCanceledOnTouchOutside(false);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        titleTv = new TextView(activity); titleTv.setTextSize(15f); titleTv.setTextColor(accentColor);
        titleTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        titleTv.setPadding(p10, p10, p10, Math.round(4 * d));
        descTv = new TextView(activity); descTv.setTextSize(12f); descTv.setTextColor(ColorMath.setAlpha(inkColor, 195));
        descTv.setTypeface(FontManager.current); descTv.setPadding(p10, 0, p10, p10);
        root.addView(titleTv); root.addView(descTv);
        listBox = new LinearLayout(activity); listBox.setOrientation(LinearLayout.VERTICAL); listBox.setPadding(p10, 0, p10, p10);
        ScrollView sv = new ScrollView(activity); sv.addView(listBox, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        soft = new SoftkeyBarView(activity, prefs); soft.applyTheme(surfaceColor, inkColor, accentColor);
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        dlg.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                if (activeInstance == SetupWizardDialog.this) activeInstance = null;
            }
        });
        rebuild();
        dlg.show();
    }

    /**
     * Central key routing for the wizard. Returns true when the event is consumed.
     * D-pad Up/Down move the highlight (wrapping), OK activates the focused choice on UP
     * (only after a fresh UP observed), Back steps back / finishes at step 1, the left soft
     * key skips (finishes) and the right soft key advances or finishes on the last step.
     */
    private boolean handleKey(KeyEvent event) {
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        if (finished) return true;               // swallow keys while the finished dialog dismisses
        GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
        // Local safe fallback for the wizard: the Clear key (28), which Legacy does not bind
        // globally (so text fields keep their editing key), acts as Back here. There is no
        // text input inside the wizard.
        if (key == GarahoKey.UNKNOWN && event.getKeyCode() == KeyEvent.KEYCODE_CLEAR) key = GarahoKey.BACK;
        if (key == GarahoKey.UNKNOWN) return false;
        int repeat = event.getRepeatCount();
        if (action == KeyEvent.ACTION_DOWN) {
            if (key == GarahoKey.DPAD_UP) {
                if (!choices.isEmpty()) { selIdx = (selIdx - 1 + choices.size()) % choices.size(); syncHighlight(); }
                return true;
            }
            if (key == GarahoKey.DPAD_DOWN) {
                if (!choices.isEmpty()) { selIdx = (selIdx + 1) % choices.size(); syncHighlight(); }
                return true;
            }
            if (key == GarahoKey.OK) {
                if (repeat == 0) okDown = true;      // activate on the matching ACTION_UP
                return true;
            }
            if (repeat != 0) return true;             // no repeated step/back/skip actions
            if (key == GarahoKey.SOFT_LEFT_BOTTOM) { finish(); return true; }   // Skip
            if (key == GarahoKey.SOFT_RIGHT_BOTTOM) { next(); return true; }    // Next / Done
            if (key == GarahoKey.BACK) { back(); return true; }
            return false;
        }
        // ACTION_UP
        if (key == GarahoKey.OK) {
            boolean activate = okDown;
            okDown = false;
            if (activate && !finished) activateSelection();
            return true;
        }
        // Consume the matching UP of every key the wizard owns so no default handler runs.
        if (key == GarahoKey.DPAD_UP || key == GarahoKey.DPAD_DOWN
                || key == GarahoKey.SOFT_LEFT_BOTTOM || key == GarahoKey.SOFT_RIGHT_BOTTOM
                || key == GarahoKey.BACK) {
            return true;
        }
        return false;
    }

    private void activateSelection() {
        if (selIdx < 0 || selIdx >= choices.size()) return;
        Choice c = choices.get(selIdx);
        if (c != null && c.action != null) c.action.run();
    }

    private void next() {
        if (finished) return;
        if (step < 7) { step++; selIdx = 0; rebuild(); }
        else finish();
    }

    private void back() {
        if (finished) return;
        if (step > 0) { step--; selIdx = 0; rebuild(); }
        else finish();
    }

    /**
     * Deterministically finish: commit PREF_DONE synchronously BEFORE dismissing so any
     * onResume/re-entry sees the completed flag, release the active guard, dismiss only this
     * dialog, then notify the host exactly once.
     */
    private void finish() {
        if (finished) return;
        finished = true;
        okDown = false;
        Compat.apply(prefs.edit().putBoolean(PREF_DONE, true));
        if (activeInstance == this) activeInstance = null;
        if (dlg != null) {
            try { dlg.dismiss(); } catch (Throwable ignored) {}
        }
        if (cb != null) cb.onFinished();
    }

    private String s(int id) { return activity.getString(id); }

    private String profileLabel(GarahoKey.OemProfile profile) {
        if (profile == GarahoKey.OemProfile.KYOCERA) return s(R.string.wizard_profile_kyocera);
        if (profile == GarahoKey.OemProfile.SHARP) return s(R.string.wizard_profile_sharp);
        if (profile == GarahoKey.OemProfile.FUJITSU) return s(R.string.wizard_profile_fujitsu);
        return s(R.string.wizard_profile_generic);
    }

    private static final int[] TITLE_IDS = new int[] {
        R.string.wizard_title_welcome, R.string.wizard_title_keys, R.string.wizard_title_grid,
        R.string.wizard_title_tiles, R.string.wizard_title_launcher, R.string.wizard_title_permissions,
        R.string.wizard_title_guide, R.string.wizard_title_complete
    };
    private static final int[] DESC_IDS = new int[] {
        R.string.wizard_desc_welcome, R.string.wizard_desc_keys, R.string.wizard_desc_grid,
        R.string.wizard_desc_tiles, R.string.wizard_desc_launcher, R.string.wizard_desc_permissions,
        R.string.wizard_desc_guide, R.string.wizard_desc_complete
    };

    private void rebuild() {
        choices.clear();
        titleTv.setText(s(TITLE_IDS[step]));
        if (step == 1) {
            descTv.setText(activity.getString(R.string.wizard_desc_keys, profileLabel(keyConfig.profile)));
        } else {
            descTv.setText(s(DESC_IDS[step]));
        }

        if (step == 0) {
            choices.add(new Choice(s(R.string.wizard_choice_continue), new Runnable() { @Override public void run() { next(); } }));
        } else if (step == 1) {
            choices.add(new Choice(profileLabel(GarahoKey.OemProfile.KYOCERA), new Runnable() { @Override public void run() {
                keyConfig.profile = GarahoKey.OemProfile.KYOCERA; keyConfig.save();
                Compat.apply(prefs.edit().putInt("softkey.mode", SoftkeyBarView.MODE_QUAD)); next();
            }}));
            choices.add(new Choice(profileLabel(GarahoKey.OemProfile.SHARP), new Runnable() { @Override public void run() {
                keyConfig.profile = GarahoKey.OemProfile.SHARP; keyConfig.save();
                Compat.apply(prefs.edit().putInt("softkey.mode", SoftkeyBarView.MODE_DUAL)); next();
            }}));
            choices.add(new Choice(profileLabel(GarahoKey.OemProfile.FUJITSU), new Runnable() { @Override public void run() {
                keyConfig.profile = GarahoKey.OemProfile.FUJITSU; keyConfig.save();
                Compat.apply(prefs.edit().putInt("softkey.mode", SoftkeyBarView.MODE_DUAL)); next();
            }}));
            choices.add(new Choice(profileLabel(GarahoKey.OemProfile.GENERIC), new Runnable() { @Override public void run() {
                keyConfig.profile = GarahoKey.OemProfile.GENERIC; keyConfig.save(); next();
            }}));
            choices.add(new Choice(s(R.string.wizard_choice_key_tester), new Runnable() { @Override public void run() {
                new KeyTesterDialog(activity, keyConfig, surfaceColor, inkColor, accentColor, null, null).show();
            }}));
        } else if (step == 2) {
            choices.add(new Choice(s(R.string.wizard_grid_classic), new Runnable() { @Override public void run() { cb.onApplyGrid(3, 4, GarahoGrid.PRESET_CLOCK_FIRST); next(); } }));
            choices.add(new Choice(s(R.string.wizard_grid_large), new Runnable() { @Override public void run() { cb.onApplyGrid(3, 3, GarahoGrid.PRESET_APP_FIRST); next(); } }));
            choices.add(new Choice(s(R.string.wizard_grid_compact), new Runnable() { @Override public void run() { cb.onApplyGrid(4, 5, GarahoGrid.PRESET_INFO_FIRST); next(); } }));
        } else if (step == 3) {
            choices.add(new Choice(s(R.string.wizard_tile_solid), new Runnable() { @Override public void run() { focusConfig.applyLayerPreset(0); next(); } }));
            choices.add(new Choice(s(R.string.wizard_tile_translucent), new Runnable() { @Override public void run() { focusConfig.applyLayerPreset(1); next(); } }));
            choices.add(new Choice(s(R.string.wizard_tile_transparent), new Runnable() { @Override public void run() { focusConfig.applyLayerPreset(2); next(); } }));
        } else if (step == 4) {
            choices.add(new Choice(s(R.string.wizard_choice_open_settings), new Runnable() { @Override public void run() {
                try { activity.startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored) {}
            }}));
            choices.add(new Choice(s(R.string.wizard_choice_next_step), new Runnable() { @Override public void run() { next(); } }));
        } else if (step == 5) {
            choices.add(new Choice(s(R.string.wizard_choice_permissions), new Runnable() { @Override public void run() { cb.onOpenPermissions(); } }));
            choices.add(new Choice(s(R.string.wizard_choice_next_step), new Runnable() { @Override public void run() { next(); } }));
        } else if (step == 6) {
            choices.add(new Choice(s(R.string.wizard_choice_got_it), new Runnable() { @Override public void run() { next(); } }));
        } else {
            choices.add(new Choice(s(R.string.wizard_choice_finish), new Runnable() { @Override public void run() { finish(); } }));
            choices.add(new Choice(s(R.string.wizard_choice_import), new Runnable() { @Override public void run() { finish(); cb.onOpenBackupImport(); } }));
        }

        float d = activity.getResources().getDisplayMetrics().density;
        int p8 = Math.round(8 * d);
        listBox.removeAllViews();
        rows.clear();
        for (int i = 0; i < choices.size(); i++) {
            final int idx = i;
            TextView tv = new TextView(activity);
            tv.setText((i + 1) + ". " + choices.get(i).label);
            tv.setTextSize(13.5f); tv.setTextColor(inkColor); tv.setTypeface(FontManager.current);
            tv.setPadding(p8, p8, p8, p8);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selIdx = idx; choices.get(idx).action.run(); }
            });
            rows.add(tv);
            listBox.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        syncHighlight();
    }

    private void syncHighlight() {
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setBackgroundColor(i == selIdx ? ColorMath.setAlpha(accentColor, 60) : ColorMath.setAlpha(inkColor, 12));
        }
        soft.setLabels(SoftkeyBarView.SCENE_SETTINGS, "",
                s(R.string.wizard_soft_skip), s(R.string.wizard_soft_select), "",
                step < 7 ? s(R.string.wizard_soft_next) : s(R.string.wizard_soft_done));
    }
}
