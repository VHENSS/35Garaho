package zes.grh.ui.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.ui.launcher.Home;

/** Only settings owned by the selected group can change. Files and secrets are separate. */
public final class Reset {
    public enum Group {
        SHADOW(R.string.reset_shadow),
        THEME(R.string.z_theme),
        GRID(R.string.reset_grid),
        LAYOUT(R.string.z_layout),
        DRAWER(R.string.z_drawer),
        ICONS(R.string.z_icons),
        CLOCK(R.string.z_customclock),
        CALENDAR(R.string.z_calendar),
        ALARM(R.string.z_alarm),
        MEDIA(R.string.ctrl_settings),
        MOTION(R.string.z_motion),
        FONT(R.string.z_font),
        LANGUAGE(R.string.z_language),
        BARS(R.string.z_bars),
        WEATHER(R.string.z_weather),
        GESTURE(R.string.z_gestures),
        LOCKSCREEN(R.string.lock_screen_title),
        ALL(R.string.reset_all);

        public final int title;

        Group(int title) {
            this.title = title;
        }
    }

    private static final Set<String> SHADOW_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "visual.shadow", "visual.gloss", "visual.soft", "visual.angle", "visual.press", "visual.offset"
    )));

    private static final Set<String> ICON_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "visual.pack", "visual.uniform", "visual.shape", "visual.zoom", "visual.tint", "visual.corner",
        "visual.labels", "visual.iconScale", "visual.labelSp",
        "visual.iconShadow", "visual.iconShadowIntensity", "visual.iconShadowOffset",
        "visual.iconShadowSoft", "visual.iconShadowAngle",
        "tile.2x1.icon", "tile.2x1.label", "tile.2x1.gap", "tile.2x1.pad",
        "tile.4x2.icon", "tile.4x2.label", "tile.4x2.gap", "tile.4x2.pad"
    )));

    private static final Set<String> GRID_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "cols", "rows", "left", "top", "right", "bottom", "gapX", "gapY", "gapLinked",
        "appInset", "labelGap", "dots", "paged", "stretch",
        "drawercols", "drawerRows", "drawerGapX", "drawerGapY",
        "board.autoCompact", "board.bounce", "menu.horizontal",
        "board.infinite", "board.customHome", "board.homeX", "board.homeY"
    )));

    private static final Set<String> LAYOUT_EXTRA_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "tiles", "tilesAll", "removedAll", "all", "hideSettings"
    )));

    private static final Set<String> CALENDAR_EXTRA_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
        "widgets.agenda", "widgets.monday", "widgets.holidays"
    )));

    private Reset() {}

    public static boolean matches(Group g, String k) {
        if (g == null || k == null) return false;
        switch (g) {
            case SHADOW:
                return SHADOW_KEYS.contains(k);
            case THEME:
                return (k.startsWith("visual.") && !ICON_KEYS.contains(k))
                    || k.startsWith("dialog.")
                    || "dialog.cornersDisabled".equals(k)
                    || "tile.opacity".equals(k);
            case ICONS:
                return ICON_KEYS.contains(k) || k.startsWith("tile.layout.");
            case GRID:
                return GRID_KEYS.contains(k)
                    || k.startsWith("widgets.padding.")
                    || k.startsWith("widget.open.")
                    || k.startsWith("widgets.tune.")
                    || k.startsWith("widgets.font.")
                    || k.startsWith("widgets.part.");
            case LAYOUT:
                return GRID_KEYS.contains(k)
                    || k.startsWith("widgets.padding.")
                    || k.startsWith("widget.open.")
                    || k.startsWith("widgets.tune.")
                    || k.startsWith("widgets.font.")
                    || k.startsWith("widgets.part.")
                    || LAYOUT_EXTRA_KEYS.contains(k);
            case DRAWER:
                return k.startsWith("drawer") || "homeShortcuts".equals(k);
            case CLOCK:
                return k.startsWith("widgets.clock.") || "widgets.magnetic".equals(k);
            case CALENDAR:
                return k.startsWith("widgets.calendar.") || CALENDAR_EXTRA_KEYS.contains(k);
            case ALARM:
                return k.startsWith("widgets.alarm.");
            case MEDIA:
                return "controls.coverRadius".equals(k)
                    || "controls.buttons".equals(k)
                    || "controls.controlsLayout".equals(k)
                    || "controls.showTitle".equals(k)
                    || "controls.showArtist".equals(k)
                    || "controls.showAlbum".equals(k)
                    || "controls.musicLayout".equals(k)
                    || k.startsWith("controls.musicLayout.");
            case MOTION:
                // Clears every motion.* key (including motion.duration=350, motion.closeDuration=350,
                // FLIPPING_TILE_PRO open/close style, showIconOnOpenMask, showIconOnCloseMask,
                // maskIconSizeDp, maskDurationMs, maskColor, curves, and drawerAnimation).
                return k.startsWith("motion.") || "drawerAnimation".equals(k);
            case FONT:
                return "font".equals(k);
            case LANGUAGE:
                return "lang".equals(k);
            case BARS:
                return "status".equals(k) || "nav".equals(k) || "ui.screenOrientation".equals(k);
            case WEATHER:
                return k.startsWith("weather.");
            case GESTURE:
                return k.startsWith("gesture.");
            case LOCKSCREEN:
                return k.startsWith("lockscreen.") || k.startsWith("lock.");
            case ALL: {
                Group[] all = Group.values();
                for (int i = 0; i < all.length; i++) {
                    if (all[i] != Group.ALL && matches(all[i], k)) return true;
                }
                return false;
            }
            default:
                return false;
        }
    }

    public static void ask(Activity a, int title, Runnable yes) {
        ask(a, title, R.string.reset_question, yes);
    }

    public static void ask(Activity a, int title, int detail, final Runnable yes) {
        AlertDialog dialog = new AlertDialog.Builder(a)
            .setTitle(title)
            .setMessage(detail)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.reset_default, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (yes != null) yes.run();
                }
            })
            .create();
        CompatDialogChrome.show(dialog);
    }

    public static void confirm(Activity activity, final Group group, final Runnable close) {
        if (!(activity instanceof Home)) return;
        final Home h = (Home) activity;
        boolean locked = h.p.getBoolean("locked", false);
        if (locked && (group == Group.GRID || group == Group.LAYOUT || group == Group.DRAWER || group == Group.ALL)) {
            h.toast(R.string.z_locked);
            return;
        }
        int detail;
        if (group == Group.ALL) {
            detail = R.string.reset_warning;
        } else if (group == Group.LAYOUT) {
            detail = R.string.reset_layout_warn;
        } else if (group == Group.SHADOW) {
            detail = R.string.reset_light_warn;
        } else if (group == Group.DRAWER) {
            detail = R.string.reset_drawer_warn;
        } else {
            detail = R.string.reset_question;
        }
        ask(h, group.title, detail, new Runnable() {
            @Override
            public void run() {
                SharedPreferences.Editor editor = h.p.edit();
                for (String k : h.p.getAll().keySet()) {
                    if (matches(group, k)) {
                        editor.remove(k);
                    }
                }
                Compat.applyPrefs(editor);
                if (close != null) close.run();
                if (group == Group.LANGUAGE || group == Group.ALL) {
                    h.language("");
                } else if (group == Group.SHADOW || group == Group.THEME || group == Group.ICONS) {
                    h.visuals.reload();
                    h.prepare();
                    h.changed();
                } else {
                    Compat.recreateActivity(h);
                }
            }
        });
    }

    public static void menu(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.reset_default));
        panel.noDraft();
        resetBody(panel, h, new Runnable() {
            @Override
            public void run() {}
        });
        panel.show();
    }

    /** Reset group list reusable inline in the settings right column. */
    public static void resetBody(Panel panel, final Home h, final Runnable rebuild) {
        Group[] groups = Group.values();
        for (int i = 0; i < groups.length; i++) {
            final Group group = groups[i];
            if (group == Group.ALL) {
                panel.note(h.getString(R.string.reset_warning));
            }
            panel.row(h.getString(group.title), R.drawable.ic_reset, false, new Runnable() {
                @Override
                public void run() {
                    confirm(h, group, new Runnable() {
                        @Override
                        public void run() {
                            if (rebuild != null) rebuild.run();
                        }
                    });
                }
            });
        }
    }
}
