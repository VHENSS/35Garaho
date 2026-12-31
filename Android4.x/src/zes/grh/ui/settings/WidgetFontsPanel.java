package zes.grh.ui.settings;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;
import zes.grh.widget.WidgetFonts;

/**
 * Per-part typography picker for calendar, weather, alarm and music. Every role has
 * its own preference, while the clock keeps its richer per-block editor.
 */
public final class WidgetFontsPanel {
    private WidgetFontsPanel() {}

    /** Convenience entry point for SettingsPanel. */
    public static void showWidgetFonts(Home h) {
        show(h);
    }

    public static void show(final Home h) {
        final Panel panel = new Panel(h, h.getString(R.string.widget_fonts_title));
        panel.note(h.getString(R.string.widget_fonts_intro));
        panel.note(h.getString(R.string.widget_fonts_clock_note));
        for (Map.Entry<String, List<String>> entry : WidgetFonts.parts.entrySet()) {
            final String widget = entry.getKey();
            List<String> parts = entry.getValue();
            panel.section(h.getString(widgetName(widget)));
            for (int i = 0; i < parts.size(); i++) {
                final String part = parts.get(i);
                int option = WidgetFonts.option(h.p, widget, part);
                panel.row(
                    h.getString(partName(widget, part)) + "    \u00b7    " + optionLabel(h, option),
                    0, true,
                    new Runnable() {
                        @Override
                        public void run() {
                            pick(h, widget, part);
                        }
                    }
                );
            }
        }
        panel.row(h.getString(R.string.widget_fonts_reset), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                SharedPreferences.Editor e = h.p.edit();
                List<String> allKeys = WidgetFonts.allKeys();
                for (int i = 0; i < allKeys.size(); i++) {
                    e.remove(allKeys.get(i));
                }
                Compat.applyPrefs(e);
                h.prepare();
                h.board.invalidate();
                panel.dismiss();
                h.getWindow().getDecorView().post(new Runnable() {
                    @Override
                    public void run() {
                        show(h);
                    }
                });
            }
        });
        panel.show();
    }

    private static void pick(final Home h, final String widget, final String part) {
        final SharedPreferences p = h.p;
        int current = WidgetFonts.option(p, widget, part);
        final Panel panel = new Panel(
            h, h.getString(R.string.widget_fonts_pick, h.getString(partName(widget, part)))
        );
        panel.note(h.getString(R.string.widget_fonts_intro));
        ArrayList<Integer> options = new ArrayList<Integer>(6);
        options.add(Integer.valueOf(WidgetFonts.GLOBAL));
        options.add(Integer.valueOf(WidgetFonts.BUNDLED));
        options.add(Integer.valueOf(WidgetFonts.SANS));
        options.add(Integer.valueOf(WidgetFonts.SERIF));
        options.add(Integer.valueOf(WidgetFonts.MONO));
        if (FontManager.imported != null || current == WidgetFonts.IMPORTED) {
            options.add(Integer.valueOf(WidgetFonts.IMPORTED));
        }
        for (int i = 0; i < options.size(); i++) {
            final int option = options.get(i).intValue();
            String label = (option == current ? "\u2713    " : "") + optionLabel(h, option);
            panel.row(label, 0, false, new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt(WidgetFonts.key(widget, part), option));
                    h.prepare();
                    h.board.invalidate();
                    panel.dismiss();
                    h.getWindow().getDecorView().post(new Runnable() {
                        @Override
                        public void run() {
                            pick(h, widget, part);
                        }
                    });
                }
            });
        }
        panel.row(h.getString(R.string.widget_fonts_reset), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Compat.applyPrefs(p.edit().remove(WidgetFonts.key(widget, part)));
                h.prepare();
                h.board.invalidate();
                panel.dismiss();
                h.getWindow().getDecorView().post(new Runnable() {
                    @Override
                    public void run() {
                        show(h);
                    }
                });
            }
        });
        panel.show();
    }

    private static String optionLabel(Home h, int option) {
        int res;
        switch (option) {
            case WidgetFonts.BUNDLED: res = R.string.widget_fonts_builtin; break;
            case WidgetFonts.SANS: res = R.string.widget_fonts_sans; break;
            case WidgetFonts.SERIF: res = R.string.widget_fonts_serif; break;
            case WidgetFonts.MONO: res = R.string.widget_fonts_mono; break;
            case WidgetFonts.IMPORTED:
                res = (FontManager.imported != null)
                    ? R.string.widget_fonts_imported
                    : R.string.widget_fonts_imported_missing;
                break;
            default: res = R.string.widget_fonts_follow; break;
        }
        return h.getString(res);
    }

    private static int widgetName(String widget) {
        if ("calendar".equals(widget)) return R.string.widget_fonts_calendar;
        if ("weather".equals(widget)) return R.string.widget_fonts_weather;
        if ("alarm".equals(widget)) return R.string.widget_fonts_alarm;
        return R.string.widget_fonts_music;
    }

    private static int partName(String widget, String part) {
        String key = widget + "." + part;
        if ("calendar.title".equals(key)) return R.string.widget_fonts_cal_title;
        if ("calendar.weekday".equals(key)) return R.string.widget_fonts_cal_weekday;
        if ("calendar.day".equals(key)) return R.string.widget_fonts_cal_day;
        if ("calendar.agenda".equals(key)) return R.string.widget_fonts_cal_agenda;
        if ("weather.value".equals(key)) return R.string.widget_fonts_wx_value;
        if ("weather.city".equals(key)) return R.string.widget_fonts_wx_city;
        if ("weather.status".equals(key)) return R.string.widget_fonts_wx_status;
        if ("weather.details".equals(key)) return R.string.widget_fonts_wx_details;
        if ("alarm.time".equals(key)) return R.string.widget_fonts_alarm_time;
        if ("alarm.weekday".equals(key)) return R.string.widget_fonts_alarm_weekday;
        if ("alarm.countdown".equals(key)) return R.string.widget_fonts_alarm_countdown;
        return R.string.widget_fonts_music_caption;
    }
}
