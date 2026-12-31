package zes.grh.ui.settings;

import zes.grh.compat.Compat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import zes.grh.R;
import zes.grh.core.grid.Tile;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.launcher.WidgetTargets;

/**
 * Compatibility name for the old appearance menu. The actual editing UI is now the unified
 * WidgetLayoutEditor (opened directly by each widget's long-press Edit action); this file
 * keeps the shared tap-target chooser and the legacy forwarding entry.
 */
public final class WidgetStudio {
    private WidgetStudio() {}

    /** Single compatibility entry: the full editor, never a second nested appearance menu. */
    public static void show(Home h, Tile t) {
        if ("clock".equals(t.id)) {
            h.widgets.editClock(t.w, t.h);
        } else {
            WidgetLayoutEditor.show(h, t);
        }
    }

    public static void chooseTarget(Home h, String id) {
        chooseTarget(h, id, null);
    }

    /** Automatic recommendation, No action, then every installed app (sorted by name). */
    public static void chooseTarget(final Home h, final String id, final Runnable onPicked) {
        Panel panel = new Panel(h, h.getString(R.string.widget_studio_chooser_title, h.getString(h.title(id))));
        panel.note(h.getString(R.string.widget_studio_chooser_hint));
        String raw = WidgetTargets.stored(h.p, id);
        panel.row(((raw.length() == 0) ? "\u2713    " : "") + WidgetTargets.autoSummary(h, id), R.drawable.ic_grid, true,
            new Runnable() {
                @Override
                public void run() {
                    pick(h, id, "", onPicked);
                }
            });
        panel.row((WidgetTargets.NONE.equals(raw) ? "\u2713    " : "")
            + h.getString(R.string.widget_studio_open_none), R.drawable.ic_close, true,
            new Runnable() {
                @Override
                public void run() {
                    pick(h, id, WidgetTargets.NONE, onPicked);
                }
            });
        panel.section(h.getString(R.string.widget_studio_installed_apps));
        ArrayList<App> apps = new ArrayList<App>(h.model.installed.values());
        Collections.sort(apps, new Comparator<App>() {
            @Override
            public int compare(App a, App b) {
                return a.name.toLowerCase(Compat.ROOT).compareTo(b.name.toLowerCase(Compat.ROOT));
            }
        });
        if (apps.isEmpty()) {
            panel.note(h.getString(R.string.widget_studio_no_apps));
        }
        for (int i = 0; i < apps.size(); i++) {
            App app = apps.get(i);
            final String value = app.component.flattenToString();
            panel.row((value.equals(raw) ? "\u2713    " : "") + app.name, R.drawable.ic_link, true,
                new Runnable() {
                    @Override
                    public void run() {
                        pick(h, id, value, onPicked);
                    }
                });
        }
        panel.show();
    }

    private static void pick(Home h, String id, String value, Runnable onPicked) {
        WidgetTargets.set(h.p, id, value);
        h.prepare();
        h.changed();
        h.board.invalidate();
        if (onPicked != null) onPicked.run();
    }
}
