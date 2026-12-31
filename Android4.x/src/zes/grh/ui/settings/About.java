package zes.grh.ui.settings;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import zes.grh.BuildConfig;
import zes.grh.R;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;

/** About page, permission notes and the third-party licences browser. */
public final class About {
    private About() {}

    private static void heading(Panel panel, int id) {
        TextView view = panel.text(panel.home.getString(id), 16f);
        view.setTypeface(FontManager.current, Typeface.BOLD);
        view.setPadding(panel.dp(10), panel.dp(22), panel.dp(10), panel.dp(5));
    }

    private static void link(final Panel panel, String title, final String url) {
        panel.row(title, R.drawable.ic_link, false, new Runnable() {
            @Override
            public void run() {
                panel.home.launchIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            }
        });
    }

    public static void showAbout(Home h) {
        Panel panel = new Panel(h, h.getString(R.string.z_about));
        panel.noDraft();
        aboutBody(panel, h);
        panel.show();
    }

    /** About content reusable inline in the settings right column. */
    public static void aboutBody(final Panel panel, final Home h) {
        final int[] permissionIds = new int[]{
            R.string.about_calendar, R.string.about_location, R.string.about_private,
            R.string.about_music, R.string.about_controls, R.string.about_files
        };

        Drawable mark = Compat.getDrawable(h, R.drawable.ic_launcher);
        if (mark != null) {
            mark = mark.mutate();
            mark.setBounds(0, 0, panel.dp(54), panel.dp(54));
        }
        TextView brand = panel.text(
            "35Garaho\n" + BuildConfig.VERSION_NAME + "  \u00b7  " + BuildConfig.VERSION_CODE, 18f
        );
        Compat.setCompoundDrawablesStart(brand, mark, null, null, null);
        brand.setCompoundDrawablePadding(panel.dp(14));
        panel.text(h.getString(R.string.about_tag), 18f);
        panel.text(h.getString(R.string.about_intro), 15f);
        panel.note(h.getString(R.string.about_free));
        panel.setting(h.getString(R.string.perm_title), PermissionsPanel.summary(h), R.drawable.ic_lock, false, new Runnable() {
            @Override
            public void run() {
                PermissionsPanel.show(h);
            }
        });
        heading(panel, R.string.about_weather);
        link(panel, "Open-Meteo", "https://open-meteo.com/");
        panel.note(h.getString(R.string.about_attribution));
        panel.note(h.getString(R.string.about_weather_disclaimer));
        link(panel, "CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/");
        link(panel, h.getString(R.string.wx_jma), "https://www.jma.go.jp/");
        link(panel, h.getString(R.string.about_terms), "https://www.jma.go.jp/jma/kishou/info/coment.html");
        panel.note(h.getString(R.string.about_private));

        heading(panel, R.string.about_project);
        String repository = BuildConfig.REPOSITORY_URL;
        if (repository == null || trim(repository).length() == 0) {
            panel.row(h.getString(R.string.about_repo), R.drawable.ic_link, false, new Runnable() {
                @Override
                public void run() {
                    h.toast(R.string.about_unpublished);
                }
            });
            panel.note(h.getString(R.string.about_unpublished));
        } else {
            link(panel, h.getString(R.string.about_repo), repository);
        }
        panel.text(h.getString(R.string.about_license), 16f);
        panel.note(h.getString(R.string.about_status));
        panel.note(h.getString(R.string.about_font));
        panel.row(h.getString(R.string.about_third), R.drawable.ic_about, false, new Runnable() {
            @Override
            public void run() {
                showComponents(h);
            }
        });
        panel.note(h.getString(R.string.about_icons));
        panel.note(h.getString(R.string.about_independent));
    }

    private static void showComponents(final Home h) {
        final Panel panel = new Panel(h, h.getString(R.string.about_third), true);
        panel.note(h.getString(R.string.about_dependencies));
        panel.show();
        AsyncPool.ioToMain(new AsyncPool.Producer<String[]>() {
            @Override
            public String[] run() {
                String modules = readAsset(h, "licenses/modules.txt");
                String license = readAsset(h, "licenses/Apache-2.0.txt");
                String unicode = readAsset(h, "readings/LICENSE.txt");
                String notice = readAsset(h, "readings/NOTICE.txt");
                String weather = readAsset(h, "licenses/WEATHER-SOURCES.txt");
                if (modules == null || license == null || unicode == null
                    || notice == null || weather == null) return null;
                return new String[]{ modules, license, unicode, notice, weather };
            }
        }, new AsyncPool.Consumer<String[]>() {
            @Override
            public void accept(String[] data) {
                if (data == null || !panel.isShowing()) return;
                final String modules = data[0];
                final String license = data[1];
                final String unicode = data[2];
                final String notice = data[3];
                final String weather = data[4];

                panel.row("Apache License 2.0", R.drawable.ic_about, false, new Runnable() {
                    @Override
                    public void run() {
                        showLicense(
                            h, "Apache License 2.0", license,
                            "Apache License 2.0", "https://www.apache.org/licenses/LICENSE-2.0"
                        );
                    }
                });
                panel.row("Unicode Unihan 18.0 \u00b7 Unicode License v3", R.drawable.ic_language, false, new Runnable() {
                    @Override
                    public void run() {
                        showLicense(
                            h, "Unicode License v3", unicode,
                            "Unicode", "https://www.unicode.org/license.txt"
                        );
                    }
                });
                panel.row("Unicode readings NOTICE", R.drawable.ic_language, false, new Runnable() {
                    @Override
                    public void run() {
                        showLicense(
                            h, "Unicode readings NOTICE", notice,
                            "Unicode", "https://www.unicode.org/license.txt"
                        );
                    }
                });
                panel.row(h.getString(R.string.about_weather) + " \u00b7 licences", R.drawable.ic_about, false, new Runnable() {
                    @Override
                    public void run() {
                        showLicense(
                            h, h.getString(R.string.about_weather) + " \u00b7 licences", weather,
                            "Open-Meteo", "https://open-meteo.com/"
                        );
                    }
                });

                LinkedHashMap<String, ArrayList<String>> groups = new LinkedHashMap<String, ArrayList<String>>();
                String[] lines = lines(modules);
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i];
                    if (trim(line).length() == 0) continue;
                    String family = family(line);
                    ArrayList<String> libraries = groups.get(family);
                    if (libraries == null) {
                        libraries = new ArrayList<String>();
                        groups.put(family, libraries);
                    }
                    libraries.add(line);
                }
                for (Map.Entry<String, ArrayList<String>> entry : groups.entrySet()) {
                    String family = entry.getKey();
                    List<String> libraries = entry.getValue();
                    TextView familyView = panel.text(family, 18f);
                    familyView.setTypeface(FontManager.current, Typeface.BOLD);
                    StringBuilder joined = new StringBuilder();
                    for (int i = 0; i < libraries.size(); i++) {
                        if (i > 0) joined.append('\n');
                        String library = libraries.get(i);
                        int colon = library.lastIndexOf(':');
                        if (colon < 0) {
                            joined.append(library);
                        } else {
                            joined.append(library.substring(0, colon))
                                .append("   ")
                                .append(library.substring(colon + 1));
                        }
                    }
                    TextView libraryView = panel.text(joined.toString(), 15f);
                    libraryView.setLineSpacing((float) panel.dp(5), 1f);
                }
            }
        });
    }

    private static void showLicense(
        Home h,
        String title,
        String content,
        String linkTitle,
        String linkUrl
    ) {
        Panel panel = new Panel(h, title, true);
        TextView text = panel.text(content, 16.5f);
        Compat.setTextIsSelectable(text, true);
        text.setLineSpacing((float) panel.dp(4), 1f);
        link(panel, linkTitle, linkUrl);
        panel.show();
    }

    private static String family(String line) {
        if (line.startsWith("androidx.")) return "AndroidX";
        if (line.startsWith("org.jetbrains.kotlinx:")) return "Kotlin Coroutines";
        if (line.startsWith("org.jetbrains.kotlin:")) return "Kotlin";
        if (line.startsWith("org.jetbrains:")) return "JetBrains Annotations";
        if (line.startsWith("com.android.tools:desugar_jdk_libs")) {
            return "Google desugar_jdk_libs \u00b7 GPL-2.0-with-classpath-exception";
        }
        return "Android platform & bundled assets (no third-party runtime libraries)";
    }

    /** Kotlin lineSequence(): split on CRLF, LF or CR while preserving order. */
    private static String[] lines(String value) {
        ArrayList<String> result = new ArrayList<String>();
        int start = 0;
        int length = value.length();
        for (int i = 0; i < length; i++) {
            char c = value.charAt(i);
            if (c == '\n' || c == '\r') {
                result.add(value.substring(start, i));
                if (c == '\r' && i + 1 < length && value.charAt(i + 1) == '\n') i++;
                start = i + 1;
            }
        }
        result.add(value.substring(start));
        return result.toArray(new String[result.size()]);
    }

    private static String readAsset(Home h, String file) {
        InputStream in = null;
        try {
            in = h.getAssets().open(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), "UTF-8");
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {}
            }
        }
    }

    /** Kotlin-style trim: Character.isWhitespace OR Character.isSpaceChar. */
    private static String trim(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isKotlinWhitespace(value.charAt(start))) start++;
        while (end > start && isKotlinWhitespace(value.charAt(end - 1))) end--;
        return value.substring(start, end);
    }

    private static boolean isKotlinWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
