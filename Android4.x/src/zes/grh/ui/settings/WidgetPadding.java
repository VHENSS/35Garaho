package zes.grh.ui.settings;

import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.ui.launcher.Home;
import zes.grh.widget.WidgetSpacing;

/** Shared padding editor: four independent edges per widget or one-tap live follow. */
public final class WidgetPadding {
    private WidgetPadding() {}

    public static void show(Home h) {
        showWidgetPadding(h);
    }

    public static void showWidgetPadding(final Home h) {
        Panel panel = new Panel(h, h.getString(R.string.widget_padding_title));
        panel.note(h.getString(R.string.widget_padding_hint));
        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            final String id = WidgetSpacing.IDS.get(i);
            String rawFollow = h.p.getString(WidgetSpacing.followKey(id), "");
            String follow = (rawFollow != null && WidgetSpacing.IDS.contains(rawFollow) && !rawFollow.equals(id))
                ? rawFollow : "";
            String suffix = (follow.trim().length() == 0)
                ? ""
                : ("  \u00b7  " + h.getString(R.string.widget_padding_follow, h.getString(h.title(follow))));
            panel.row(h.getString(h.title(id)) + suffix, R.drawable.ic_grid, true, new Runnable() {
                @Override
                public void run() {
                    editWidgetPadding(h, id);
                }
            });
        }
        panel.show();
    }

    private static void editWidgetPadding(final Home h, final String id) {
        final Panel panel = new Panel(
            h, h.getString(h.title(id)) + "  \u00b7  " + h.getString(R.string.widget_padding_title)
        );
        panel.note(h.getString(R.string.widget_padding_hint));
        String rawFollow = h.p.getString(WidgetSpacing.followKey(id), "");
        String follow = (rawFollow != null && WidgetSpacing.IDS.contains(rawFollow) && !rawFollow.equals(id))
            ? rawFollow : "";

        panel.row(
            ((follow.length() == 0) ? "\u2713  " : "") + h.getString(R.string.widget_padding_independent),
            R.drawable.ic_reset,
            false,
            new Runnable() {
                @Override
                public void run() {
                    choose(h, id, "", panel);
                }
            }
        );

        for (int i = 0; i < WidgetSpacing.IDS.size(); i++) {
            final String other = WidgetSpacing.IDS.get(i);
            if (!other.equals(id)) {
                panel.row(
                    (other.equals(follow) ? "\u2713  " : "")
                        + h.getString(R.string.widget_padding_follow, h.getString(h.title(other))),
                    0,
                    false,
                    new Runnable() {
                        @Override
                        public void run() {
                            choose(h, id, other, panel);
                        }
                    }
                );
            }
        }

        if ((follow.length() == 0)) {
            panel.section(h.getString(R.string.widget_padding_title));
            int[] labels = new int[]{ R.string.z_left, R.string.z_top, R.string.z_right, R.string.z_bottom };
            for (int index = 0; index < WidgetSpacing.EDGES.size(); index++) {
                String edge = WidgetSpacing.EDGES.get(index);
                panel.slider(
                    h.getString(labels[index]),
                    WidgetSpacing.key(id, edge),
                    0, 0, 80, " dp",
                    new Runnable() {
                        @Override
                        public void run() {
                            h.applyWidgetPadding();
                        }
                    }
                );
            }
        } else {
            panel.note(h.getString(R.string.widget_padding_following, h.getString(h.title(follow))));
        }
        panel.show();
    }

    private static void choose(final Home h, final String id, String source, Panel panel) {
        Compat.applyPrefs(h.p.edit().putString(WidgetSpacing.followKey(id), source));
        h.applyWidgetPadding();
        panel.dismiss();
        h.getWindow().getDecorView().post(new Runnable() {
            @Override
            public void run() {
                editWidgetPadding(h, id);
            }
        });
    }
}
