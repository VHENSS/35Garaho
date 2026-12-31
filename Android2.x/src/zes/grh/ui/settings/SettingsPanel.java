package zes.grh.ui.settings;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.LanguageText;
import zes.grh.core.Languages;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.MotionDialog;
import zes.grh.core.grid.Tile;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;

/** Single-column grouped card layout for every launcher setting. */
public final class SettingsPanel {
    private static final String CHECK = "\u2713    ";
    private static final String PLUS = "\uff0b   ";

    private interface BoolAction {
        void run(boolean value);
    }

    private interface SizeApply {
        void apply(int cols, int rows);
    }

    private final Home h;
    private final SharedPreferences p;

    public SettingsPanel(Home h) {
        this.h = h;
        this.p = h.p;
    }

    private String str(int id) {
        return h.getString(id);
    }

    public void main() {
        boolean landscape = h.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
            && Compat.screenWidthDp(h.getResources().getConfiguration()) >= 700;
        if (landscape) masterDetail(); else legacyMain();
    }

    /** Tablet landscape: left options rail with a persistent selection, right sub-page. */
    private void masterDetail() {
        new MasterDetail().build();
    }

    /** State for the master/detail navigation rail. */
    private final class MasterDetail {
        final Panel panel;
        final ArrayList<String> navIds = new ArrayList<String>();
        final ArrayList<TextView> navViews = new ArrayList<TextView>();
        final HashMap<String, Runnable> navBuild = new HashMap<String, Runnable>();
        final ArrayList<String> navStack = new ArrayList<String>();
        final GradientDrawable selectedBg;
        String currentNav;

        MasterDetail() {
            panel = new Panel(h, str(R.string.z_settings));
            selectedBg = new GradientDrawable();
            selectedBg.setColor((h.getAccent() & 0xffffff) | 0x33000000);
            selectedBg.setCornerRadius((float) panel.dp(12));
        }

        private void select(String id) {
            for (int i = 0; i < navIds.size(); i++) {
                Compat.setBackground(navViews.get(i), id.equals(navIds.get(i)) ? selectedBg : null);
            }
        }

        private void group(int id) {
            TextView g = new TextView(h);
            g.setText(h.getString(id));
            g.setTextSize(13.5f);
            g.setTextColor(h.getAccent());
            g.setTypeface(FontManager.current, Typeface.BOLD);
            setLetterSpacing(g, 0.025f);
            g.setPadding(panel.dp(14), panel.dp(14), panel.dp(14), panel.dp(6));
            panel.column().addView(g, -1, -2);
        }

        private void lockInline() {
            panel.clearColumn(1);
            panel.useColumn(1);
            LockScreenSettings.inline(panel, h, new Runnable() {
                @Override
                public void run() {
                    lockInline();
                }
            });
        }

        private void presetsInline() {
            panel.clearColumn(1);
            panel.useColumn(1);
            Presets.presetsBody(panel, h, new Runnable() {
                @Override
                public void run() {
                    presetsInline();
                }
            });
        }

        private void resetInline() {
            panel.clearColumn(1);
            panel.useColumn(1);
            Reset.resetBody(panel, h, new Runnable() {
                @Override
                public void run() {
                    resetInline();
                }
            });
        }

        private void clockInline() {
            panel.clearColumn(1);
            panel.useColumn(1);
            ClockPage.clockBody(panel, h, new Runnable() {
                @Override
                public void run() {
                    clockInline();
                }
            });
        }

        private void weatherInline() {
            panel.clearColumn(1);
            panel.useColumn(1);
            panel.section(str(R.string.wx_location_source_title));
            panel.note(h.weather.statusSummary());
            panel.row(str(R.string.wx_configure_now), R.drawable.weather_partly, false, new Runnable() {
                @Override
                public void run() {
                    h.weather.settings(new Runnable() {
                        @Override
                        public void run() {
                            weatherInline();
                        }
                    });
                }
            });
            if (h.weather.isConfigured()) {
                panel.row(str(R.string.wx_refresh_now), R.drawable.ic_reset, false, new Runnable() {
                    @Override
                    public void run() {
                        h.weather.refreshNow();
                        weatherInline();
                    }
                });
            }
            panel.row(str(R.string.wx_layout_appearance), R.drawable.ic_widgets, false, new Runnable() {
                @Override
                public void run() {
                    editWidgetLayout(h, "weather");
                }
            });
        }

        private void nav(String id, int label, Runnable build) {
            navBuild.put(id, build);
            final String navId = id;
            final TextView v = new TextView(h);
            String navLabel = h.getString(label);
            if ("language".equals(id)) {
                // Current-value summary: native endonym (or localized Follow system), pinned
                // to its own text locale so the endonym glyphs render natively.
                navLabel = navLabel + "  ·  " + languageSummary(h);
            }
            v.setText(navLabel);
            if ("language".equals(id)) LanguageText.applyTextLocale(v, h.p.getString("lang", ""));
            v.setTextSize(16f);
            v.setTextColor(panel.ink);
            v.setTypeface(FontManager.current);
            v.setGravity(Gravity.CENTER_VERTICAL);
            v.setMinHeight(panel.dp(52));
            v.setPadding(panel.dp(14), panel.dp(10), panel.dp(14), panel.dp(10));
            v.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (currentNav != null && !currentNav.equals(navId)) {
                        navStack.add(currentNav);
                        if (navStack.size() > 12) navStack.remove(0);
                    }
                    currentNav = navId;
                    select(navId);
                    panel.clearColumn(1);
                    panel.useColumn(1);
                    Runnable builder = navBuild.get(navId);
                    if (builder != null) builder.run();
                }
            });
            Fx.press(v, h.p, 0.97f);
            panel.column().addView(v, -1, -2);
            navIds.add(navId);
            navViews.add(v);
        }

        private boolean handleBack() {
            if (navStack.isEmpty()) return false;
            String prev = navStack.remove(navStack.size() - 1);
            currentNav = prev;
            select(prev);
            panel.clearColumn(1);
            panel.useColumn(1);
            Runnable builder = navBuild.get(prev);
            if (builder != null) builder.run();
            return true;
        }

        void build() {
            panel.noDraft();
            panel.useIndependentColumns();
            panel.setColumnWeights(1f, 3f);
            panel.useColumn(0);

            panel.onBack = new Panel.BackHandler() {
                @Override
                public boolean onBack() {
                    return handleBack();
                }
            };

            group(R.string.settings_section_appearance);
            nav("theme", R.string.z_theme, new Runnable() {
                @Override
                public void run() {
                    h.visuals.themeSettings(panel.column());
                }
            });
            nav("icons", R.string.z_icons, new Runnable() {
                @Override
                public void run() {
                    h.visuals.iconSettings(panel.column());
                }
            });
            nav("font", R.string.z_font, new Runnable() {
                @Override
                public void run() {
                    fontsBody(panel);
                }
            });
            nav("motion", R.string.z_motion, new Runnable() {
                @Override
                public void run() {
                    motionInline(panel);
                }
            });
            nav("lockscreen", R.string.lock_screen_title, new Runnable() {
                @Override
                public void run() {
                    lockInline();
                }
            });
            nav("behaviour", R.string.settings_section_behaviour, new Runnable() {
                @Override
                public void run() {
                    behaviourBody(panel);
                }
            });

            group(R.string.z_workspace);
            nav("layout", R.string.z_layout, new Runnable() {
                @Override
                public void run() {
                    if (h.isLocked()) panel.note(str(R.string.z_locked));
                    else layoutBody(panel, true);
                }
            });
            nav("presets", R.string.backup_presets_title, new Runnable() {
                @Override
                public void run() {
                    presetsInline();
                }
            });
            nav("clock", R.string.z_customclock, new Runnable() {
                @Override
                public void run() {
                    clockInline();
                }
            });
            nav("weather", R.string.wx_location_source_title, new Runnable() {
                @Override
                public void run() {
                    weatherInline();
                }
            });
            nav("widgets", R.string.z_widgets, new Runnable() {
                @Override
                public void run() {
                    widgetsBody(panel);
                }
            });

            group(R.string.settings_section_system);
            nav("language", R.string.z_language, new Runnable() {
                @Override
                public void run() {
                    languagesBody(panel);
                }
            });
            nav("bars", R.string.z_bars, new Runnable() {
                @Override
                public void run() {
                    systemBarsBody(panel);
                }
            });
            nav("default", R.string.z_default, new Runnable() {
                @Override
                public void run() {
                    panel.section(h.getString(R.string.z_default));
                    panel.row(h.getString(R.string.z_default), R.drawable.ic_home, new Runnable() {
                        @Override
                        public void run() {
                            h.launchIntent(new Intent(Settings.ACTION_HOME_SETTINGS));
                        }
                    });
                }
            });
            nav("permissions", R.string.perm_title, new Runnable() {
                @Override
                public void run() {
                    PermissionsPanel.buildBody(panel, h);
                }
            });
            nav("backup", R.string.backup_center, new Runnable() {
                @Override
                public void run() {
                    panel.clearColumn(1);
                    panel.useColumn(1);
                    BackupPanel.backupCenterBody(panel, h);
                }
            });
            nav("reset", R.string.reset_default, new Runnable() {
                @Override
                public void run() {
                    resetInline();
                    panel.row(h.getString(R.string.restore_previous), R.drawable.ic_reset, false, new Runnable() {
                        @Override
                        public void run() {
                            if (SettingsHistory.restoreLatest(h)) {
                                panel.dismiss();
                                h.board.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        Compat.recreateActivity(h);
                                    }
                                });
                            } else {
                                h.toast(R.string.restore_previous_none);
                            }
                        }
                    });
                }
            });

            group(R.string.settings_section_help);
            nav("guide", R.string.z_guide, new Runnable() {
                @Override
                public void run() {
                    panel.clearColumn(1);
                    panel.useColumn(1);
                    Guide.guideBody(panel, h, R.string.z_guide, R.string.guide_lead,
                        R.array.guide_titles, R.array.guide_bodies);
                }
            });
            nav("overview", R.string.z_overview, new Runnable() {
                @Override
                public void run() {
                    panel.clearColumn(1);
                    panel.useColumn(1);
                    Guide.guideBody(panel, h, R.string.z_overview, R.string.overview_lead,
                        R.array.overview_titles, R.array.overview_bodies);
                }
            });
            nav("about", R.string.z_about, new Runnable() {
                @Override
                public void run() {
                    panel.clearColumn(1);
                    panel.useColumn(1);
                    About.aboutBody(panel, h);
                }
            });

            // Default sub-page: Icons & labels.
            currentNav = "icons";
            select("icons");
            panel.clearColumn(1);
            panel.useColumn(1);
            h.visuals.iconSettings(panel.column());
            panel.show();
        }
    }

    private void legacyMain() {
        final Panel panel = new Panel(h, str(R.string.z_settings));
        panel.noDraft();
        panel.sections(new Runnable() {
            @Override
            public void run() {
                panel.section(str(R.string.settings_section_appearance));
                panel.setting(str(R.string.z_theme), str(R.string.settings_sub_theme), R.drawable.ic_theme, new Runnable() {
                    @Override
                    public void run() {
                        h.visuals.themeSettings();
                    }
                });
                panel.setting(str(R.string.z_icons), str(R.string.settings_sub_icons), R.drawable.ic_icons, new Runnable() {
                    @Override
                    public void run() {
                        h.visuals.iconSettings();
                    }
                });
                panel.setting(str(R.string.z_font), str(R.string.settings_sub_font), R.drawable.ic_type, new Runnable() {
                    @Override
                    public void run() {
                        fonts(h);
                    }
                });
                panel.setting(str(R.string.z_motion), str(R.string.settings_sub_motion), R.drawable.ic_curve, new Runnable() {
                    @Override
                    public void run() {
                        h.motion.settings();
                    }
                });
                panel.setting(str(R.string.lock_screen_title), str(R.string.lock_screen_subtitle), R.drawable.ic_lock, new Runnable() {
                    @Override
                    public void run() {
                        LockScreenSettings.show(h);
                    }
                });
                final TextView languageTitle = panel.setting(str(R.string.z_language), languageSummary(h), R.drawable.ic_language, new Runnable() {
                    @Override
                    public void run() {
                        languages(h);
                    }
                });
                // The current-value summary is an endonym; pin its textLocale (API 17+ safe
                // reflective call) so it renders in the option's native Han variant.
                TextView languageSubtitle = settingSubtitle(languageTitle);
                if (languageSubtitle != null) LanguageText.applyTextLocale(languageSubtitle, h.p.getString("lang", ""));

                panel.section(str(R.string.z_workspace));
                panel.setting(
                    str(R.string.z_layout),
                    h.getString(R.string.settings_sub_layout, p.getInt("cols", 12), p.getInt("rows", 8)),
                    R.drawable.ic_grid,
                    new Runnable() {
                        @Override
                        public void run() {
                            if (h.isLocked()) h.toast(R.string.z_locked);
                            else layout(h);
                        }
                    }
                );
                panel.setting(str(R.string.backup_presets_title), str(R.string.settings_sub_presets), R.drawable.ic_grid, new Runnable() {
                    @Override
                    public void run() {
                        Presets.showPresets(h);
                    }
                });
                panel.setting(str(R.string.wx_location_source_title), h.weather.statusSummary(), R.drawable.weather_partly, new Runnable() {
                    @Override
                    public void run() {
                        h.weather.settings();
                    }
                });
                panel.setting(str(R.string.z_widgets), str(R.string.settings_sub_widgets), R.drawable.ic_widgets, new Runnable() {
                    @Override
                    public void run() {
                        widgets(h);
                    }
                });

                panel.section(str(R.string.settings_section_help));
                panel.setting(str(R.string.z_guide), str(R.string.settings_sub_guide), R.drawable.ic_about, new Runnable() {
                    @Override
                    public void run() {
                        Guide.showGuide(h);
                    }
                });
                panel.setting(str(R.string.z_overview), str(R.string.settings_sub_overview), R.drawable.ic_about, new Runnable() {
                    @Override
                    public void run() {
                        Guide.showOverview(h);
                    }
                });
                panel.setting(str(R.string.z_about), str(R.string.settings_sub_about), R.drawable.ic_about, new Runnable() {
                    @Override
                    public void run() {
                        About.showAbout(h);
                    }
                });
                panel.note(str(R.string.settings_note_help));
            }
        }, new Runnable() {
            @Override
            public void run() {
                panel.section(str(R.string.settings_section_behaviour));
                final CheckBox all = panel.toggle(R.string.z_tiled, "all", new Runnable() {
                    @Override
                    public void run() {
                        h.model.load(new ArrayList<App>(h.model.installed.values()));
                        h.board.first();
                        h.board.rebuild();
                    }
                });
                all.setEnabled(!h.isLocked());
                panel.toggle(R.string.z_lock, "locked", new Runnable() {
                    @Override
                    public void run() {
                        all.setEnabled(!h.isLocked());
                        h.board.finishEdit();
                    }
                });
                panel.toggle(R.string.z_hide_entry, "hideSettings", new Runnable() {
                    @Override
                    public void run() {
                        h.refresh();
                    }
                });
                panel.note(str(R.string.settings_note_behaviour));
                panel.note(str(R.string.z_hidden_hint));
                panel.toggle(R.string.menu_horizontal, "menu.horizontal", false, null);
                panel.note(str(R.string.menu_horizontal_hint));
                panel.setting(str(R.string.z_drawerMotion), str(R.string.settings_sub_drawer_motion), new Runnable() {
                    @Override
                    public void run() {
                        drawerMotion(h);
                    }
                });
                panel.toggle(R.string.z_drawer_labels, "drawer.showLabels", true);
                panel.setting(str(R.string.z_hidden), str(R.string.settings_sub_hidden), new Runnable() {
                    @Override
                    public void run() {
                        hidden(h);
                    }
                });
                panel.toggle(R.string.z_home_shortcuts, "homeShortcuts", true);
                boardGestureSettings(panel);

                panel.section(str(R.string.settings_section_system));
                panel.setting(str(R.string.z_bars), str(R.string.settings_sub_bars), R.drawable.ic_show, new Runnable() {
                    @Override
                    public void run() {
                        systemBars(h);
                    }
                });
                panel.setting(str(R.string.z_default), str(R.string.settings_sub_default), R.drawable.ic_home, new Runnable() {
                    @Override
                    public void run() {
                        h.launchIntent(new Intent(Settings.ACTION_HOME_SETTINGS));
                    }
                });
                panel.setting(str(R.string.perm_title), PermissionsPanel.summary(h), R.drawable.ic_lock, new Runnable() {
                    @Override
                    public void run() {
                        PermissionsPanel.show(h);
                    }
                });
                panel.setting(str(R.string.backup_center), str(R.string.settings_sub_backup), R.drawable.ic_export, new Runnable() {
                    @Override
                    public void run() {
                        BackupPanel.showBackupCenter(h);
                    }
                });
                panel.setting(str(R.string.reset_default), str(R.string.settings_sub_reset), R.drawable.ic_reset, new Runnable() {
                    @Override
                    public void run() {
                        Reset.menu(h);
                    }
                });
                panel.row(str(R.string.restore_previous), R.drawable.ic_reset, false, new Runnable() {
                    @Override
                    public void run() {
                        if (SettingsHistory.restoreLatest(h)) {
                            panel.dismiss();
                            h.board.post(new Runnable() {
                                @Override
                                public void run() {
                                    Compat.recreateActivity(h);
                                }
                            });
                        } else {
                            h.toast(R.string.restore_previous_none);
                        }
                    }
                });
            }
        });
        panel.endGroup();
        if (!p.getBoolean("board.infinite", false)) panel.note(str(R.string.z_hint));
        panel.show();
    }

    private static void motionInline(Panel panel) {
        new MotionDialog(panel.home, panel.home.p).show(panel.column());
    }

    private static void behaviourBody(final Panel panel) {
        final Home h = panel.home;
        panel.section(h.getString(R.string.settings_section_behaviour));
        final CheckBox all = panel.toggle(R.string.z_tiled, "all", new Runnable() {
            @Override
            public void run() {
                h.model.load(new ArrayList<App>(h.model.installed.values()));
                h.board.first();
                h.board.rebuild();
            }
        });
        all.setEnabled(!h.isLocked());
        panel.toggle(R.string.z_lock, "locked", new Runnable() {
            @Override
            public void run() {
                all.setEnabled(!h.isLocked());
                h.board.finishEdit();
            }
        });
        panel.toggle(R.string.z_hide_entry, "hideSettings", new Runnable() {
            @Override
            public void run() {
                h.refresh();
            }
        });
        panel.note(h.getString(R.string.settings_note_behaviour));
        panel.note(h.getString(R.string.z_hidden_hint));
        panel.toggle(R.string.menu_horizontal, "menu.horizontal", false, null);
        panel.note(h.getString(R.string.menu_horizontal_hint));
        drawerMotionBody(panel);
        panel.toggle(R.string.z_drawer_labels, "drawer.showLabels", true);
        hiddenBody(panel);
        panel.toggle(R.string.z_home_shortcuts, "homeShortcuts", true);
        boardGestureSettings(panel);
    }

    private static void drawerMotionBody(final Panel panel) {
        final Home h = panel.home;
        final SharedPreferences p = h.p;
        panel.section(h.getString(R.string.z_drawerMotion));
        panel.note(h.getString(R.string.settings_drawer_anim_hint));
        final int current = p.getInt("drawerAnimation", 0);
        final int[] labels = new int[]{
            R.string.z_fromDrawer, R.string.z_middle, R.string.z_rise_bottom, R.string.z_zoom_tile
        };
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            panel.row((current == i ? CHECK : "") + h.getString(labels[i]), new Runnable() {
                @Override
                public void run() {
                    Compat.applyPrefs(p.edit().putInt("drawerAnimation", index));
                }
            });
        }
        panel.section(h.getString(R.string.settings_section_reset));
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.DRAWER, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
    }

    private static void drawerMotion(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_drawerMotion));
        drawerMotionBody(panel);
        panel.show();
    }

    private static Tile findTile(Home h, String id) {
        List<Tile> tiles = h.model.tiles;
        for (int i = 0; i < tiles.size(); i++) {
            Tile tile = tiles.get(i);
            if (tile.id != null && tile.id.equals(id)) return tile;
        }
        return null;
    }

    private static void editWidgetLayout(Home h, String id) {
        Tile tile = findTile(h, id);
        if (tile == null) tile = new Tile(id);
        WidgetLayoutEditor.show(h, tile);
    }

    private static void widgetsBody(final Panel panel) {
        final Home h = panel.home;
        panel.section(h.getString(R.string.z_design));
        panel.note(h.getString(R.string.settings_widgets_hint));
        panel.row(h.getString(R.string.z_calendar), R.drawable.ic_calendar, new Runnable() {
            @Override
            public void run() {
                editWidgetLayout(h, "calendar");
            }
        });
        panel.row(h.getString(R.string.alarm_style), R.drawable.ic_alarm, new Runnable() {
            @Override
            public void run() {
                editWidgetLayout(h, "alarm");
            }
        });
        panel.row(h.getString(R.string.wx_location_source_title) + "  \u00b7  " + h.weather.statusSummary(), R.drawable.weather_partly, false, new Runnable() {
            @Override
            public void run() {
                h.weather.settings();
            }
        });
        panel.row(h.getString(R.string.z_weather), R.drawable.weather_partly, new Runnable() {
            @Override
            public void run() {
                editWidgetLayout(h, "weather");
            }
        });
        panel.row(h.getString(R.string.ctrl_settings), R.drawable.ic_music, new Runnable() {
            @Override
            public void run() {
                editWidgetLayout(h, "music");
            }
        });
        panel.section(h.getString(R.string.z_pin));
        panel.note(h.getString(R.string.settings_pin_hint));
        panel.row(h.getString(R.string.widget_host_add), R.drawable.ic_grid, false, new Runnable() {
            @Override
            public void run() {
                h.pickAppWidget();
            }
        });
        panel.note(h.getString(R.string.widget_host_experimental));
        String[] ids = new String[]{
            "music", "controls", "clock", "calendar", "alarm", "weather", "drawer", "settings"
        };
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            final Tile tile = findTile(h, id);
            String side = tile == null ? PLUS : CHECK;
            panel.row(side + h.getString(h.title(id)), new Runnable() {
                @Override
                public void run() {
                    if (tile == null) h.pin(id); else h.options(tile);
                }
            });
        }
    }

    private static void widgets(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_widgets));
        panel.noDraft();
        widgetsBody(panel);
        panel.show();
    }

    private static String fontMark(SharedPreferences p, int mode) {
        return p.getInt("font", 0) == mode ? CHECK : "";
    }

    private static void fontsBody(final Panel panel) {
        final Home h = panel.home;
        final SharedPreferences p = h.p;
        panel.section(h.getString(R.string.settings_font_choose));
        panel.row(fontMark(p, 0) + h.getString(R.string.z_builtin), new Runnable() {
            @Override
            public void run() {
                h.font(0);
            }
        });
        if (!FontManager.bundled) panel.note(h.getString(R.string.z_missing));
        panel.row(fontMark(p, 1) + h.getString(R.string.z_system), new Runnable() {
            @Override
            public void run() {
                h.font(1);
            }
        });
        if (new File(h.getFilesDir(), "font").isFile()) {
            panel.row(fontMark(p, 2) + h.getString(R.string.z_fontfile), new Runnable() {
                @Override
                public void run() {
                    h.font(2);
                }
            });
        }
        panel.section(h.getString(R.string.settings_font_custom));
        panel.row(h.getString(R.string.z_fontfile), R.drawable.ic_import, new Runnable() {
            @Override
            public void run() {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.setType("*/*");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    h.startActivityForResult(intent, 401);
                } catch (Throwable t) {
                    h.toast(R.string.z_unavailable);
                }
            }
        });
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.FONT, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
    }

    private static void fonts(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_font));
        fontsBody(panel);
        panel.show();
    }

    /**
     * Current-value summary for the language setting: the explicit native endonym, or the
     * localized "Follow system" label when the stored tag is empty/unknown. Mirrors the
     * picker highlight via Languages.activeIndex so the summary and the check mark agree.
     */
    private static String languageSummary(Home h) {
        String label = Languages.labelForTag(h.p.getString("lang", ""));
        return label != null ? label : h.getString(R.string.z_system);
    }

    /** Subtitle TextView of a Panel.setting(...) row (second TextView in its text column). */
    private static TextView settingSubtitle(TextView titleView) {
        if (titleView == null) return null;
        android.view.ViewParent parent = titleView.getParent();
        if (!(parent instanceof ViewGroup)) return null;
        ViewGroup group = (ViewGroup) parent;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView && child != titleView) return (TextView) child;
        }
        return null;
    }

    private static void languagesBody(final Panel panel) {
        final Home h = panel.home;
        final SharedPreferences p = h.p;
        panel.noDraft();
        panel.section(h.getString(R.string.z_language));
        panel.note(h.getString(R.string.settings_language_hint));
        ArrayList<String[]> choices = new ArrayList<String[]>();
        choices.add(new String[]{ "", h.getString(R.string.z_system) });
        for (int i = 0; i < Languages.appChoices.size(); i++) {
            Languages.Choice choice = Languages.appChoices.get(i);
            choices.add(new String[]{ choice.tag, choice.label });
        }
        String current = p.getString("lang", "");
        if (current == null) current = "";
        // 0 = Follow system (localized), 1..14 = Languages.appChoices order (native endonyms,
        // never translated). Every explicit locale and Follow system can be highlighted;
        // empty/unknown values fall back to Follow system.
        int active = Languages.activeIndex(current);
        for (int i = 0; i < choices.size(); i++) {
            final String tag = choices.get(i)[0];
            boolean selected = i == active;
            TextView row = panel.row(choices.get(i)[1] + (selected ? "    \u2713" : ""), new Runnable() {
                @Override
                public void run() {
                    h.language(tag);
                }
            });
            // Single line at 320dp; per-row textLocale keeps each endonym in its own Han
            // variant even while the UI locale differs (API 17+; no-op on API 14-16).
            // Follow system keeps the UI locale and must stay localized (R.string.z_system).
            row.setSingleLine(true);
            if (tag.length() > 0) LanguageText.applyTextLocale(row, tag);
        }
        panel.section(h.getString(R.string.settings_section_reset));
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.LANGUAGE, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
    }

    private static void languages(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_language));
        languagesBody(panel);
        panel.show();
    }

    private static void systemBarsBody(final Panel panel) {
        final Home h = panel.home;
        panel.section(h.getString(R.string.z_bars));
        panel.note(h.getString(R.string.settings_bars_hint));
        final CheckBox status = panel.toggle(R.string.z_status, "status", true, new Runnable() {
            @Override
            public void run() {
                h.bars();
            }
        });
        final CheckBox nav = panel.toggle(R.string.z_nav, "nav", true, new Runnable() {
            @Override
            public void run() {
                h.bars();
            }
        });
        panel.row(h.getString(R.string.z_both), R.drawable.ic_hide, new Runnable() {
            @Override
            public void run() {
                status.setChecked(true);
                nav.setChecked(true);
                h.bars();
            }
        });
        panel.section(h.getString(R.string.settings_section_reset));
        panel.row(h.getString(R.string.reset_default), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.BARS, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
    }

    private static void systemBars(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_bars));
        systemBarsBody(panel);
        panel.show();
    }

    private static void boardGestureSettings(final Panel panel) {
        final Home h = panel.home;
        if (h.p.getBoolean("board.infinite", false)) {
            panel.note(h.getString(R.string.board_space_gestures));
            return;
        }
        panel.toggle(R.string.z_swipe_drawer, "gesture.swipeDrawer", true, new Runnable() {
            @Override
            public void run() {
                h.board.invalidate();
            }
        });
        panel.toggle(R.string.z_swipe_settings, "gesture.swipeSettings", true, new Runnable() {
            @Override
            public void run() {
                h.board.invalidate();
            }
        });
        panel.note(h.getString(R.string.settings_note_apps));
    }

    private static int addMode(final Panel panel, final RadioGroup modes, int label) {
        final Home h = panel.home;
        final int accent = panel.accent;
        final int ink = panel.ink;
        final RadioButton option = new RadioButton(h);
        option.setId(Compat.generateViewId());
        option.setText(label);
        option.setTextSize(16f);
        option.setTypeface(FontManager.current);
        option.setTextColor(ink);
        option.setMinHeight(panel.dp(54));
        ColorStateList tint = new ColorStateList(
            new int[][]{ new int[]{ android.R.attr.state_checked }, new int[]{} },
            new int[]{ accent, ColorMath.setAlphaComponent(ink, 130) }
        );
        setButtonTint(option, tint);
        modes.addView(option, new RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return option.getId();
    }

    private static void layoutBody(final Panel panel, final boolean inline) {
        final Home h = panel.home;
        final SharedPreferences p = h.p;
        final int accent = panel.accent;
        final int ink = panel.ink;

        panel.section(h.getString(R.string.board_mode));
        final RadioGroup modes = new RadioGroup(h);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        final int regular = addMode(panel, modes, R.string.board_regular);
        final int infinite = addMode(panel, modes, R.string.board_infinite);
        LinearLayout.LayoutParams modesLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        modesLp.setMargins(panel.dp(8), 0, panel.dp(8), 0);
        panel.column().addView(modes, modesLp);
        final TextView modeHint = panel.note("");
        final TextView chooseHome = panel.row(h.getString(R.string.board_choose_space_home), R.drawable.ic_grid, false, new Runnable() {
            @Override
            public void run() {
                // Commit the compact sheet before leaving it. Dismissing a draft rolls back its mode.
                panel.saveAndDismiss();
                Panel.closeAll();
                h.chooseSpaceHome();
            }
        });
        final TextView resetHome = panel.row(h.getString(R.string.board_reset_space_home), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.ask(h, R.string.board_reset_space_home, R.string.board_reset_space_confirm, new Runnable() {
                    @Override
                    public void run() {
                        if (!panel.isShowing() || h.isFinishing()) return;
                        if (Compat.isDestroyed(h)) return;
                        // A compact sheet already records the original values when it commits.
                        if (inline) SettingsHistory.recordCurrent(h);
                        panel.saveAndDismiss();
                        h.board.resetSpaceHome();
                        h.toast(R.string.board_space_home_reset);
                    }
                });
            }
        });

        panel.section(h.getString(R.string.settings_section_grid_scroll));
        panel.toggle(R.string.z_scroll, "paged", new Runnable() {
            @Override
            public void run() {
                h.refresh();
            }
        });
        final CheckBox dots = panel.toggle(R.string.z_dots, "dots", true, new Runnable() {
            @Override
            public void run() {
                h.refresh();
            }
        });
        panel.toggle(R.string.z_stretch, "stretch", new Runnable() {
            @Override
            public void run() {
                h.refresh();
            }
        });
        panel.note(h.getString(R.string.z_square));

        panel.section(h.getString(R.string.settings_section_grid_size));
        panel.note(h.getString(R.string.settings_grid_hint));
        panel.text(h.getString(R.string.z_cols) + "  \u00d7  " + h.getString(R.string.z_rows)
            + "     \u00b7     1 \u00d7 1 \u2013 16 \u00d7 16");
        final SizeApply[] applySize = new SizeApply[1];
        final NumberWheelSlider colsWheel = new NumberWheelSlider(
            h,
            h.getString(R.string.z_cols),
            Compat.clamp(p.getInt("cols", 12), 1, 16),
            1, 16, accent, ink,
            new NumberWheelSlider.OnValueChangeListener() {
                @Override
                public void onChange(int v) {
                    applySize[0].apply(v, p.getInt("rows", 8));
                }
            }
        );
        final NumberWheelSlider rowsWheel = new NumberWheelSlider(
            h,
            h.getString(R.string.z_rows),
            Compat.clamp(p.getInt("rows", 8), 1, 16),
            1, 16, accent, ink,
            new NumberWheelSlider.OnValueChangeListener() {
                @Override
                public void onChange(int v) {
                    applySize[0].apply(p.getInt("cols", 12), v);
                }
            }
        );
        applySize[0] = new SizeApply() {
            @Override
            public void apply(int c, int r) {
                int cc = Compat.clamp(c, 1, 16);
                int rr = Compat.clamp(r, 1, 16);
                Compat.applyPrefs(p.edit().putInt("cols", cc).putInt("rows", rr));
                h.refresh();
                colsWheel.setValue(cc);
                rowsWheel.setValue(rr);
            }
        };
        LinearLayout sliders = new LinearLayout(h);
        sliders.setOrientation(LinearLayout.HORIZONTAL);
        sliders.setGravity(Gravity.CENTER);
        sliders.addView(colsWheel, new LinearLayout.LayoutParams(0, panel.dp(200), 1f));
        sliders.addView(rowsWheel, new LinearLayout.LayoutParams(0, panel.dp(200), 1f));
        LinearLayout.LayoutParams slidersLp = new LinearLayout.LayoutParams(-1, -2);
        slidersLp.setMargins(panel.dp(4), panel.dp(2), panel.dp(4), panel.dp(4));
        panel.column().addView(sliders, slidersLp);
        int[][] sizePresets = new int[][]{
            { 6, 4 }, { 6, 5 }, { 8, 6 }, { 12, 8 }, { 5, 5 },
            { 6, 6 }, { 8, 8 }, { 9, 9 }, { 10, 10 }
        };
        for (int chunkStart = 0; chunkStart < sizePresets.length; chunkStart += 5) {
            int chunkEnd = Math.min(chunkStart + 5, sizePresets.length);
            LinearLayout line = new LinearLayout(h);
            for (int i = chunkStart; i < chunkEnd; i++) {
                final int x = sizePresets[i][0];
                final int y = sizePresets[i][1];
                TextView preset = new TextView(h);
                preset.setText(x + " \u00d7 " + y);
                preset.setTextColor(accent);
                preset.setTypeface(FontManager.current);
                preset.setGravity(Gravity.CENTER);
                preset.setMinHeight(panel.dp(42));
                GradientDrawable presetBg = new GradientDrawable();
                presetBg.setColor(ColorMath.setAlphaComponent(accent, 24));
                presetBg.setCornerRadius((float) panel.dp(11));
                Compat.setBackground(preset, presetBg);
                preset.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        applySize[0].apply(x, y);
                    }
                });
                LinearLayout.LayoutParams presetLp = new LinearLayout.LayoutParams(0, panel.dp(42), 1f);
                presetLp.setMargins(panel.dp(3), panel.dp(3), panel.dp(3), panel.dp(3));
                line.addView(preset, presetLp);
            }
            for (int i = chunkEnd - chunkStart; i < 5; i++) {
                line.addView(Compat.space(h), new LinearLayout.LayoutParams(0, panel.dp(42), 1f));
            }
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1, -2);
            lineLp.setMargins(panel.dp(5), panel.dp(1), panel.dp(5), panel.dp(1));
            panel.column().addView(line, lineLp);
        }

        panel.section(h.getString(R.string.settings_section_spacing));
        // "Auto-fill after removal" is hidden while the pack animation is being fixed;
        // the runtime is guarded by AutoCompact.RUNTIME_ENABLED (false).
        final BoolAction syncMode = new BoolAction() {
            @Override
            public void run(boolean space) {
                modeHint.setText(space ? R.string.board_space_hint : R.string.board_regular_hint);
                chooseHome.setVisibility(space ? View.VISIBLE : View.GONE);
                resetHome.setVisibility(
                    (space && p.getBoolean("board.customHome", false)) ? View.VISIBLE : View.GONE
                );
                int normal = space ? View.GONE : View.VISIBLE;
                dots.setVisibility(normal);
            }
        };
        final boolean initialSpace = p.getBoolean("board.infinite", false);
        modes.check(initialSpace ? infinite : regular);
        syncMode.run(initialSpace);
        modes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId != regular && checkedId != infinite) return;
                boolean space = checkedId == infinite;
                if (space == p.getBoolean("board.infinite", false)) return;
                if (inline) SettingsHistory.recordCurrent(h);
                Compat.applyPrefs(p.edit().putBoolean("board.infinite", space));
                syncMode.run(space);
                h.refresh();
                h.board.first(false);
            }
        });
        panel.slider(h.getString(R.string.z_bounce), "board.bounce", 60, 0, 100, "%", new Runnable() {
            @Override
            public void run() {
                h.board.invalidate();
            }
        });
        panel.note(h.getString(R.string.settings_spacing_hint));
        panel.slider(h.getString(R.string.z_appInset), "appInset", 0, 0, 40, " dp", new Runnable() {
            @Override
            public void run() {
                h.board.rebuild();
            }
        });
        panel.slider(h.getString(R.string.z_labelGap), "labelGap", 14, 0, 40, " dp", new Runnable() {
            @Override
            public void run() {
                h.prepare();
                h.board.invalidate();
            }
        });

        panel.section(h.getString(R.string.settings_section_drawer_grid));
        panel.slider(h.getString(R.string.z_drawercols), "drawercols", 6, 1, 16);
        panel.slider(h.getString(R.string.z_drawer_rows), "drawerRows", 3, 1, 8);
        panel.slider(h.getString(R.string.z_horizontal), "drawerGapX", 14, 0, 40, " dp");
        panel.slider(h.getString(R.string.z_vertical), "drawerGapY", 14, 0, 40, " dp");

        panel.section(h.getString(R.string.settings_section_desktop_spacing));
        String[] sideKeys = new String[]{ "left", "right", "top", "bottom" };
        int[] sideLabels = new int[]{ R.string.z_left, R.string.z_right, R.string.z_top, R.string.z_bottom };
        for (int i = 0; i < sideKeys.length; i++) {
            final String key = sideKeys[i];
            panel.slider(h.getString(sideLabels[i]), key, 50, 0, 120, " dp", new Runnable() {
                @Override
                public void run() {
                    h.board.rebuild();
                }
            });
        }
        panel.toggle(R.string.z_gap_link, "gapLinked", true, new Runnable() {
            @Override
            public void run() {
                if (p.getBoolean("gapLinked", true)) {
                    int v = p.getInt("gapX", 15);
                    Compat.applyPrefs(p.edit().putInt("gapY", v));
                    panel.setSlider("gapY", v);
                }
                h.board.rebuild();
            }
        });
        panel.slider(h.getString(R.string.z_horizontal), "gapX", 15, 0, 40, " dp", new Runnable() {
            @Override
            public void run() {
                h.board.rebuild();
            }
        });
        panel.slider(h.getString(R.string.z_vertical), "gapY", 15, 0, 40, " dp", new Runnable() {
            @Override
            public void run() {
                h.board.rebuild();
            }
        });
        panel.linkSliders("gapX", "gapY", "gapLinked");

        panel.section(h.getString(R.string.settings_section_reset));
        panel.row(h.getString(R.string.reset_grid), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.GRID, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
        panel.row(h.getString(R.string.reset_board), R.drawable.ic_reset, false, new Runnable() {
            @Override
            public void run() {
                Reset.confirm(h, Reset.Group.LAYOUT, new Runnable() {
                    @Override
                    public void run() {
                        panel.saveAndDismiss();
                    }
                });
            }
        });
    }

    private static void layout(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_layout));
        layoutBody(panel, false);
        panel.show();
    }

    private static void hiddenBody(final Panel panel) {
        final Home h = panel.home;
        panel.noDraft();
        panel.section(h.getString(R.string.z_hidden));
        panel.note(h.getString(R.string.settings_hidden_hint));
        if (h.model.hidden.isEmpty()) panel.note(h.getString(R.string.z_empty));
        ArrayList<String> ids = new ArrayList<String>(h.model.hidden);
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            final App app = h.model.installed.get(id);
            TextView nameView = panel.text(app != null ? app.name : id);
            nameView.setTypeface(FontManager.current, Typeface.BOLD);
            nameView.setTextSize(16f);
            panel.row(h.getString(R.string.z_restore), R.drawable.ic_show, new Runnable() {
                @Override
                public void run() {
                    h.model.hidden.remove(id);
                    h.refresh();
                    hidden(h);
                }
            });
            if (app != null) {
                panel.row(h.getString(R.string.z_launch), R.drawable.ic_link, new Runnable() {
                    @Override
                    public void run() {
                        h.launch(app);
                    }
                });
            }
        }
    }

    private static void hidden(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_hidden));
        hiddenBody(panel);
        panel.show();
    }

    private static void setLetterSpacing(TextView view, float spacing) {
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                TextView.class.getMethod("setLetterSpacing", float.class)
                    .invoke(view, Float.valueOf(spacing));
            } catch (Throwable ignored) {}
        }
    }

    private static void setButtonTint(RadioButton option, ColorStateList tint) {
        try {
            RadioButton.class.getMethod("setButtonTintList", ColorStateList.class)
                .invoke(option, tint);
        } catch (Throwable ignored) {}
    }

}
