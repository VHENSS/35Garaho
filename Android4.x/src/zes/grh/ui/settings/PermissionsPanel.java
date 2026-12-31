package zes.grh.ui.settings;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.anim.Fx;
import zes.grh.core.grid.Tile;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;

/**
 * Transparent Permissions & Access Status screen (pure Java 6/7, API 4+ safe).
 * Matches this tier's exact AndroidManifest.xml with zero added permissions, live grant status,
 * Default Launcher status, and read-only AppWidget host diagnostics.
 */
public final class PermissionsPanel {
    public static final int REQUEST_CODE_PERM = 504;
    private static final boolean HAS_READ_STORAGE = false;

    private static final int TONE_POSITIVE = 0;
    private static final int TONE_WARNING = 1;
    private static final int TONE_NEUTRAL = 2;

    private static final ArrayList<WeakReference<Runnable>> activeRefreshers =
        new ArrayList<WeakReference<Runnable>>();

    private PermissionsPanel() {}

    private static void registerRefresher(Runnable refresher) {
        pruneRefreshers();
        activeRefreshers.add(new WeakReference<Runnable>(refresher));
    }

    private static void pruneRefreshers() {
        Iterator<WeakReference<Runnable>> it = activeRefreshers.iterator();
        while (it.hasNext()) {
            if (it.next().get() == null) it.remove();
        }
    }

    /** Re-query live statuses for any currently open Permissions view. */
    public static void refreshVisible() {
        pruneRefreshers();
        for (int i = 0; i < activeRefreshers.size(); i++) {
            Runnable r = activeRefreshers.get(i).get();
            if (r != null) r.run();
        }
    }

    private static boolean isGrantedRuntime(Home h, String perm) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            Method m = Context.class.getMethod("checkSelfPermission", String.class);
            Object r = m.invoke(h, perm);
            return (r instanceof Integer) && ((Integer) r).intValue() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean canWriteSettings(Home h) {
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            Method m = Settings.System.class.getMethod("canWrite", Context.class);
            Object r = m.invoke(null, h);
            return Boolean.TRUE.equals(r);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isDefaultHome(Home h) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo resolved = h.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            return resolved != null && resolved.activityInfo != null
                && h.getPackageName().equals(resolved.activityInfo.packageName);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Brief live summary subtitle for Settings / About entry rows. */
    public static String summary(Home h) {
        int total = HAS_READ_STORAGE ? 5 : 4;
        int granted = 0;
        if (isGrantedRuntime(h, "android.permission.READ_CALENDAR")) granted++;
        if (isGrantedRuntime(h, "android.permission.ACCESS_COARSE_LOCATION")) granted++;
        if (canWriteSettings(h)) granted++;
        if (HAS_READ_STORAGE && isGrantedRuntime(h, "android.permission.READ_EXTERNAL_STORAGE")) granted++;
        if (isGrantedRuntime(h, "android.permission.WRITE_EXTERNAL_STORAGE")) granted++;
        if (granted == total) {
            return h.getString(R.string.perm_summary_all_granted, Integer.valueOf(total));
        }
        return h.getString(R.string.perm_summary_counts, Integer.valueOf(granted), Integer.valueOf(total));
    }

    private static boolean tryStart(Home h, Intent intent) {
        try {
            h.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void openAppInfo(Home h) {
        if (Build.VERSION.SDK_INT >= 9) {
            Intent details = new Intent("android.settings.APPLICATION_DETAILS_SETTINGS",
                Uri.fromParts("package", h.getPackageName(), null));
            if (tryStart(h, details)) return;
        }
        if (tryStart(h, new Intent(Settings.ACTION_APPLICATION_SETTINGS))) return;
        if (tryStart(h, new Intent("android.settings.MANAGE_APPLICATIONS_SETTINGS"))) return;
        h.toast(R.string.z_unavailable);
    }

    private static void openHomeSettings(Home h) {
        if (Build.VERSION.SDK_INT >= 21 && tryStart(h, new Intent("android.settings.HOME_SETTINGS"))) {
            return;
        }
        Intent homeChooser = new Intent(Intent.ACTION_MAIN);
        homeChooser.addCategory(Intent.CATEGORY_HOME);
        if (tryStart(h, homeChooser)) return;
        openAppInfo(h);
    }

    private static void openWriteSettings(Home h) {
        if (Build.VERSION.SDK_INT >= 23) {
            Intent intent = new Intent("android.settings.action.MANAGE_WRITE_SETTINGS",
                Uri.parse("package:" + h.getPackageName()));
            if (tryStart(h, intent)) return;
        }
        openAppInfo(h);
    }

    private static void requestOrOpenRuntime(Home h, String perm) {
        if (Build.VERSION.SDK_INT >= 23 && !isGrantedRuntime(h, perm)) {
            try {
                Method m = h.getClass().getMethod("requestPermissions", String[].class, int.class);
                m.invoke(h, new String[]{ perm }, Integer.valueOf(REQUEST_CODE_PERM));
                return;
            } catch (Throwable ignored) {
            }
        }
        openAppInfo(h);
    }

    private static void applyBadge(Panel panel, TextView badge, String label, int tone) {
        badge.setText(label);
        int color;
        if (tone == TONE_POSITIVE) {
            color = panel.accent;
        } else if (tone == TONE_WARNING) {
            color = panel.light ? 0xffb85d00 : 0xffffb74d;
        } else {
            color = ColorMath.setAlphaComponent(panel.ink, 190);
        }
        badge.setTextColor(color);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius((float) panel.dp(10));
        bg.setColor(ColorMath.setAlphaComponent(color, tone == TONE_NEUTRAL ? 20 : 30));
        Compat.setBackground(badge, bg);
    }

    private static TextView[] addStatusRow(Panel panel, String title, String desc, final Runnable click) {
        Home h = panel.home;
        LinearLayout holder = new LinearLayout(h);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(panel.dp(12), panel.dp(10), panel.dp(12), panel.dp(10));

        LinearLayout top = new LinearLayout(h);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(h);
        titleView.setText(title);
        titleView.setTextSize(15f);
        titleView.setTextColor(panel.ink);
        titleView.setTypeface(FontManager.current, Typeface.BOLD);
        titleView.setLineSpacing(0f, 1.12f);

        TextView badgeView = new TextView(h);
        badgeView.setTextSize(12f);
        badgeView.setTypeface(FontManager.current, Typeface.BOLD);
        badgeView.setPadding(panel.dp(8), panel.dp(3), panel.dp(8), panel.dp(3));
        badgeView.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.setMargins(0, 0, panel.dp(8), 0);
        top.addView(titleView, titleLp);
        top.addView(badgeView, new LinearLayout.LayoutParams(-2, -2));

        TextView descView = new TextView(h);
        descView.setText(desc);
        descView.setTextSize(13f);
        descView.setTextColor(ColorMath.setAlphaComponent(panel.ink, 195));
        descView.setTypeface(FontManager.current);
        descView.setLineSpacing(0f, 1.2f);
        descView.setPadding(0, panel.dp(4), 0, 0);

        holder.addView(top, -1, -2);
        holder.addView(descView, -1, -2);

        if (click != null) {
            holder.setClickable(true);
            holder.setFocusable(true);
            GradientDrawable pressed = new GradientDrawable();
            pressed.setCornerRadius((float) panel.dp(12));
            pressed.setColor(ColorMath.setAlphaComponent(panel.accent, 28));
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{ android.R.attr.state_pressed }, pressed);
            Compat.setBackground(holder, states);
            holder.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
            Fx.press(holder, h.p, 0.98f);
        }
        panel.column().addView(holder, -1, -2);
        return new TextView[]{ badgeView, descView };
    }

    private static int parseWidgetId(String tileId) {
        int slash = tileId.indexOf('/');
        if (slash < 0 || slash + 1 >= tileId.length()) return -1;
        try {
            return Integer.parseInt(tileId.substring(slash + 1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /** Standalone dialog entry point (portrait Settings & About). */
    public static void show(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.perm_title));
        panel.noDraft();
        buildBody(panel, h);
        panel.show();
    }

    /** Reusable body for both standalone dialog and landscape Settings master-detail column. */
    public static void buildBody(final Panel panel, final Home h) {
        final ArrayList<Runnable> updaters = new ArrayList<Runnable>();

        // --- Top Section: System Status & Widget Diagnostics ---
        panel.section(h.getString(R.string.perm_section_system));

        final TextView[] homeRow = addStatusRow(
            panel,
            h.getString(R.string.perm_default_home),
            h.getString(R.string.perm_default_home_desc),
            new Runnable() {
                @Override
                public void run() {
                    openHomeSettings(h);
                }
            }
        );
        updaters.add(new Runnable() {
            @Override
            public void run() {
                boolean isDef = isDefaultHome(h);
                applyBadge(
                    panel,
                    homeRow[0],
                    h.getString(isDef ? R.string.perm_status_default_yes : R.string.perm_status_default_no),
                    isDef ? TONE_POSITIVE : TONE_WARNING
                );
            }
        });

        final TextView[] widgetRow = addStatusRow(
            panel,
            h.getString(R.string.perm_widget_diag),
            "",
            null
        );
        updaters.add(new Runnable() {
            @Override
            public void run() {
                AppWidgetManager mgr = AppWidgetManager.getInstance(h);
                int total = 0;
                int active = 0;
                int invalid = 0;
                List<Tile> tiles = h.model.tiles;
                for (int i = 0; i < tiles.size(); i++) {
                    Tile tile = tiles.get(i);
                    if (tile == null || tile.id == null || !tile.id.startsWith("widget/")) continue;
                    total++;
                    int wid = parseWidgetId(tile.id);
                    AppWidgetProviderInfo info = null;
                    if (wid >= 0) {
                        try {
                            info = mgr.getAppWidgetInfo(wid);
                        } catch (Throwable ignored) {
                            info = null;
                        }
                    }
                    if (info != null) active++;
                    else invalid++;
                }
                String counts = h.getString(R.string.perm_widget_diag_counts,
                    Integer.valueOf(total), Integer.valueOf(active), Integer.valueOf(invalid));
                String err = h.lastWidgetError;
                String errLine = (err != null && err.trim().length() > 0)
                    ? h.getString(R.string.perm_widget_diag_last_err, err)
                    : h.getString(R.string.perm_widget_diag_no_err);
                widgetRow[1].setText(h.getString(R.string.perm_widget_diag_note) + "\n" + counts + "\n" + errLine);
                int tone = (invalid > 0 || (err != null && err.trim().length() > 0))
                    ? TONE_WARNING : (total > 0 ? TONE_POSITIVE : TONE_NEUTRAL);
                applyBadge(panel, widgetRow[0], active + " / " + total, tone);
            }
        });

        panel.setting(
            h.getString(R.string.perm_open_app_info),
            h.getString(R.string.perm_open_app_info_desc),
            R.drawable.ic_settings,
            false,
            new Runnable() {
                @Override
                public void run() {
                    openAppInfo(h);
                }
            }
        );

        // --- Section A: Optional & Special Permissions ---
        panel.section(h.getString(R.string.perm_section_optional));

        addRuntimePermRow(panel, h, updaters, R.string.perm_name_calendar, R.string.perm_desc_calendar,
            "android.permission.READ_CALENDAR");
        addRuntimePermRow(panel, h, updaters, R.string.perm_name_location, R.string.perm_desc_location,
            "android.permission.ACCESS_COARSE_LOCATION");

        final TextView[] writeRow = addStatusRow(
            panel,
            h.getString(R.string.perm_name_write_settings),
            h.getString(R.string.perm_desc_write_settings),
            new Runnable() {
                @Override
                public void run() {
                    openWriteSettings(h);
                }
            }
        );
        updaters.add(new Runnable() {
            @Override
            public void run() {
                if (Build.VERSION.SDK_INT >= 23) {
                    boolean ok = canWriteSettings(h);
                    applyBadge(
                        panel,
                        writeRow[0],
                        h.getString(ok ? R.string.perm_status_granted : R.string.perm_status_denied),
                        ok ? TONE_POSITIVE : TONE_WARNING
                    );
                } else {
                    applyBadge(panel, writeRow[0], h.getString(R.string.perm_status_install_time), TONE_NEUTRAL);
                }
            }
        });

        if (HAS_READ_STORAGE) {
            addRuntimePermRow(panel, h, updaters, R.string.perm_name_storage_read, R.string.perm_desc_storage_read,
                "android.permission.READ_EXTERNAL_STORAGE");
        }
        addRuntimePermRow(panel, h, updaters, R.string.perm_name_storage_write, R.string.perm_desc_storage_write,
            "android.permission.WRITE_EXTERNAL_STORAGE");

        // --- Section B: Normal & Auto-Granted Permissions ---
        panel.section(h.getString(R.string.perm_section_normal));
        int[][] normalRows = new int[][]{
            { R.string.perm_name_internet, R.string.perm_desc_internet },
            { R.string.perm_name_audio, R.string.perm_desc_audio },
            { R.string.perm_name_wallpaper, R.string.perm_desc_wallpaper },
            { R.string.perm_name_status_bar, R.string.perm_desc_status_bar },
            { R.string.perm_name_alarm, R.string.perm_desc_alarm }
        };
        for (int i = 0; i < normalRows.length; i++) {
            TextView[] row = addStatusRow(panel, h.getString(normalRows[i][0]), h.getString(normalRows[i][1]), null);
            applyBadge(panel, row[0], h.getString(R.string.perm_status_auto), TONE_NEUTRAL);
        }

        // --- Section C: Privacy Pledge ---
        panel.section(h.getString(R.string.perm_section_privacy));
        panel.note(h.getString(R.string.perm_privacy_pledge));

        Runnable refreshAll = new Runnable() {
            @Override
            public void run() {
                if (panel.isShowing() && !Compat.isActivityGone(h)) {
                    for (int i = 0; i < updaters.size(); i++) updaters.get(i).run();
                }
            }
        };
        panel.column().setTag(refreshAll);
        registerRefresher(refreshAll);
        for (int i = 0; i < updaters.size(); i++) updaters.get(i).run();
    }

    private static void addRuntimePermRow(
        final Panel panel,
        final Home h,
        ArrayList<Runnable> updaters,
        int nameRes,
        int descRes,
        final String perm
    ) {
        final TextView[] row = addStatusRow(
            panel,
            h.getString(nameRes),
            h.getString(descRes),
            new Runnable() {
                @Override
                public void run() {
                    requestOrOpenRuntime(h, perm);
                }
            }
        );
        updaters.add(new Runnable() {
            @Override
            public void run() {
                if (Build.VERSION.SDK_INT >= 23) {
                    boolean ok = isGrantedRuntime(h, perm);
                    applyBadge(
                        panel,
                        row[0],
                        h.getString(ok ? R.string.perm_status_granted : R.string.perm_status_denied),
                        ok ? TONE_POSITIVE : TONE_WARNING
                    );
                } else {
                    applyBadge(panel, row[0], h.getString(R.string.perm_status_install_time), TONE_NEUTRAL);
                }
            }
        });
    }
}
