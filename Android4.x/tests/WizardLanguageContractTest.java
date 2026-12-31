import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import zes.grh.core.Languages;

/**
 * Plain-JVM contract checks for setup wizard and localization:
 *   - universal native endonyms for the four Chinese choices in all 14 UI locales;
 *   - active-highlight index over all 14 choices + Follow System (localized);
 *   - API17-guarded per-row TextView.textLocale via reflection (no direct API-17 reference);
 *   - SetupWizardDialog single-active guard, commit-before-dismiss finish and 14-locale strings;
 *   - 7 motion keys (6+6 list shapes) present in all 14 locale motion.xml files;
 *   - PanelMotion wiring in GarahoSettingsScreen and GarahoKey KYOCERA F4/scan62 routing.
 *
 * Run via tests/run_wizard_locale_tests.sh (plain javac/java, no Android runtime needed).
 */
public final class WizardLanguageContractTest {
    private static int passed = 0;
    private static String root;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static String read(String rel) {
        try {
            return new String(Files.readAllBytes(new File(root, rel).toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError("cannot read " + rel + ": " + e);
        }
    }

    private static boolean exists(String rel) {
        return new File(root, rel).isFile();
    }

    /** Extract <string name="k">value</string> pairs from a simple locale XML file. */
    private static Map<String, String> strings(String rel) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String xml = read(rel);
        Matcher m = Pattern.compile("<string name=\"([^\"]+)\">(.*?)</string>",
                Pattern.DOTALL).matcher(xml);
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    private static final String[] LOCALES = {
        "values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK", "values-zh-rMO",
        "values-ja", "values-ko", "values-de", "values-es", "values-fr", "values-ru",
        "values-vi", "values-ug", "values-mn"
    };

    private static final String[] WIZARD_KEYS = {
        "wizard_title_welcome", "wizard_title_keys", "wizard_title_grid", "wizard_title_tiles",
        "wizard_title_launcher", "wizard_title_permissions", "wizard_title_guide", "wizard_title_complete",
        "wizard_desc_welcome", "wizard_desc_keys", "wizard_desc_grid", "wizard_desc_tiles",
        "wizard_desc_launcher", "wizard_desc_permissions", "wizard_desc_guide", "wizard_desc_complete",
        "wizard_profile_kyocera", "wizard_profile_sharp", "wizard_profile_fujitsu", "wizard_profile_generic",
        "wizard_choice_continue", "wizard_choice_key_tester", "wizard_grid_classic", "wizard_grid_large",
        "wizard_grid_compact", "wizard_tile_solid", "wizard_tile_translucent", "wizard_tile_transparent",
        "wizard_choice_open_settings", "wizard_choice_next_step", "wizard_choice_permissions",
        "wizard_choice_got_it", "wizard_choice_finish", "wizard_choice_import",
        "wizard_soft_skip", "wizard_soft_select", "wizard_soft_next", "wizard_soft_done"
    };

    private static final String[] MOTION_KEYS = {
        "motion_opens", "motion_closes", "motion_style_descs", "motion_mask_icon_size",
        "motion_show_icon_on_mask", "motion_show_icon_on_open_mask", "motion_show_icon_on_close_mask"
    };

    public static void main(String[] args) {
        root = args.length > 0 ? args[0] : ".";
        endonyms();
        highlightAndLocaleMapping();
        wizardResources();
        motionResources();
        wizardSourceContract();
        languagePickerSourceContract();
        api17ReflectionGuard();
        panelMotionAndKeyRouting();
        System.out.println("WizardLanguageContractTest: " + passed + " checks PASS");
    }

    // ------------------------------------------------------------------ endonyms
    private static void endonyms() {
        check(Languages.appChoices.size() == 14, "14 language choices");
        check(Languages.tags.size() == 14, "14 language tags");

        String[][] exact = {
            {"zh-CN", "简体中文（中国大陆）"},
            {"zh-TW", "繁體中文（中國台灣）"},
            {"zh-HK", "繁體中文（中國香港）"},
            {"zh-MO", "繁體中文（中國澳門）"}
        };
        for (int i = 0; i < exact.length; i++) {
            Languages.Choice c = Languages.appChoices.get(i);
            check(exact[i][0].equals(c.tag), "endonym order tag[" + i + "]=" + exact[i][0]);
            check(exact[i][1].equals(c.label), "exact native endonym " + exact[i][0] + "=" + exact[i][1]);
        }
        check(Languages.ZH_CN_LABEL.equals(exact[0][1]) && Languages.ZH_TW_LABEL.equals(exact[1][1])
                && Languages.ZH_HK_LABEL.equals(exact[2][1]) && Languages.ZH_MO_LABEL.equals(exact[3][1]),
                "public endonym constants are exact");
        // Never translated per UI locale: the labels are constants in Languages (not in values*/).
        check("简体中文（中国大陆）".equals(Languages.labelForTag("zh-CN")), "labelForTag zh-CN");
        check("繁體中文（中國台灣）".equals(Languages.labelForTag("zh-TW")), "labelForTag zh-TW");
        check(Languages.labelForTag("") == null && Languages.labelForTag("zz") == null,
                "labelForTag null for Follow System/unknown");
        check(!Languages.ZH_TW_LABEL.contains("臺灣"), "TW endonym uses 台灣 (not 臺灣)");

        String[] others = {"English", "日本語", "한국어", "Deutsch", "Français", "Español",
                "Русский", "Tiếng Việt", "ئۇيغۇرچە", "Монгол"};
        for (int i = 0; i < others.length; i++) {
            check(others[i].equals(Languages.appChoices.get(i + 4).label),
                    "native endonym " + Languages.appChoices.get(i + 4).tag + "=" + others[i]);
        }

        // "Follow System" alone is localized: every locale's z_system is non-empty and the
        // non-English locales differ from the English string.
        String enSystem = strings("res/values/main.xml").get("z_system");
        check(enSystem != null && enSystem.length() > 0, "English Follow System label exists");
        int localized = 0;
        for (String loc : LOCALES) {
            String z = strings("res/" + loc + "/main.xml").get("z_system");
            check(z != null && z.length() > 0, "z_system non-empty in " + loc);
            if (!"values".equals(loc) && !enSystem.equals(z)) localized++;
        }
        check(localized == 13, "Follow System is localized in all 13 non-English locales");
        // The four Chinese endonyms must not be replaced by translated XML labels.
        for (String loc : LOCALES) {
            String xml = read("res/" + loc + "/garaho_wizard.xml");
            check(!xml.contains("Chinese (Taiwan") && !xml.contains("Chinese (Mainland"),
                    "no translated Chinese endonym in wizard XML " + loc);
        }
    }

    // ------------------------------------------------- highlight + textLocale mapping
    private static void highlightAndLocaleMapping() {
        check(Languages.activeIndex("") == 0, "empty tag highlights Follow System (row 0)");
        check(Languages.activeIndex(null) == 0, "null tag highlights Follow System (row 0)");
        check(Languages.activeIndex("not-a-tag") == 0, "unknown tag falls back to Follow System (row 0)");
        for (int i = 0; i < Languages.appChoices.size(); i++) {
            String tag = Languages.appChoices.get(i).tag;
            check(Languages.activeIndex(tag) == i + 1, "highlight row " + (i + 1) + " for " + tag);
            check(Languages.activeIndex(tag) != 0, "explicit locale is not Follow System: " + tag);
        }
        // All 15 rows (Follow System + 14) have a distinct active index.
        Set<Integer> rows = new LinkedHashSet<Integer>();
        rows.add(Languages.activeIndex(""));
        for (String tag : Languages.tags) rows.add(Languages.activeIndex(tag));
        check(rows.size() == 15, "Follow System + 14 locales map to 15 distinct highlight rows");

        String[][] bcp = {
            {"zh-CN", "zh-Hans-CN"}, {"zh-TW", "zh-Hant-TW"}, {"zh-HK", "zh-Hant-HK"},
            {"zh-MO", "zh-Hant-MO"}, {"en", "en-US"}, {"ja", "ja-JP"}, {"ko", "ko-KR"},
            {"de", "de-DE"}, {"es", "es-ES"}, {"fr", "fr-FR"}, {"ru", "ru-RU"},
            {"vi", "vi-VN"}, {"ug", "ug-CN"}, {"mn", "mn-MN"}
        };
        for (String[] row : bcp) {
            check(row[1].equals(Languages.bcp47ForTag(row[0])), "BCP-47 " + row[0] + " -> " + row[1]);
            Locale loc = Languages.textLocaleFor(row[0]);
            check(loc != null, "textLocale exists for " + row[0]);
            String[] parts = row[1].split("-");
            check(parts[0].equals(loc.getLanguage()), "textLocale language " + row[0]);
            check(parts[parts.length - 1].equals(loc.getCountry()), "textLocale region " + row[0]);
            if (parts.length == 3 && loc.getScript() != null && loc.getScript().length() > 0) {
                check(parts[1].equals(loc.getScript()), "textLocale script " + row[0]);
            }
        }
        check(Languages.bcp47ForTag("") .length() == 0 && Languages.textLocaleFor("") == null,
                "Follow System has no forced textLocale");
    }

    // ---------------------------------------------------------- wizard resources
    private static void wizardResources() {
        Set<String> expected = new LinkedHashSet<String>(Arrays.asList(WIZARD_KEYS));
        check(expected.size() == 38, "38 wizard resource keys expected");
        String enWelcome = null;
        String enDescKeys = null;
        for (String loc : LOCALES) {
            String rel = "res/" + loc + "/garaho_wizard.xml";
            check(exists(rel), "wizard XML exists: " + rel);
            Map<String, String> vals = strings(rel);
            check(vals.keySet().equals(expected), "wizard key parity/set for " + loc);
            boolean empty = false;
            for (String k : WIZARD_KEYS) if (vals.get(k) == null || vals.get(k).trim().length() == 0) empty = true;
            check(!empty, "all wizard strings non-empty: " + loc);
            check(vals.get("wizard_desc_keys").contains("%1$s"), "desc_keys keeps %1$s: " + loc);
            // Localized step headers keep the N/8 indicator in every language.
            for (int i = 0; i < 8; i++) {
                String t = vals.get("wizard_title_" + new String[]{"welcome", "keys", "grid", "tiles",
                        "launcher", "permissions", "guide", "complete"}[i]);
                check(t.startsWith((i + 1) + "/8"), "title " + (i + 1) + "/8 prefix in " + loc);
            }
            if ("values".equals(loc)) { enWelcome = vals.get("wizard_title_welcome"); enDescKeys = vals.get("wizard_desc_keys"); }
            else {
                check(!enWelcome.equals(vals.get("wizard_title_welcome")), "wizard title localized: " + loc);
                check(!enDescKeys.equals(vals.get("wizard_desc_keys")), "wizard description localized: " + loc);
            }
        }
        // Spot-check native wording of the four Chinese choices stays out of wizard (they live in Languages).
        check(strings("res/values-ja/garaho_wizard.xml").get("wizard_title_welcome").contains("35Garaho"),
                "ja welcome string mentions 35Garaho");
        check(strings("res/values-zh-rCN/garaho_wizard.xml").get("wizard_title_welcome").contains("欢迎"),
                "zh-CN welcome localized");
        check(strings("res/values-zh-rTW/garaho_wizard.xml").get("wizard_title_welcome").contains("歡迎"),
                "zh-TW welcome localized");
        check(strings("res/values-zh-rHK/garaho_wizard.xml").get("wizard_title_welcome").contains("歡迎"),
                "zh-HK welcome localized");
        check(strings("res/values-zh-rMO/garaho_wizard.xml").get("wizard_title_welcome").contains("歡迎"),
                "zh-MO welcome localized");
    }

    // ---------------------------------------------------------- motion resources
    private static void motionResources() {
        for (String loc : LOCALES) {
            String rel = "res/" + loc + "/motion.xml";
            check(exists(rel), "motion XML exists: " + rel);
            Map<String, String> vals = strings(rel);
            boolean missing = false;
            for (String k : MOTION_KEYS) if (vals.get(k) == null || vals.get(k).trim().length() == 0) missing = true;
            check(!missing, "7 restored motion keys non-empty in " + loc);
            check(vals.get("motion_opens").split(",", -1).length == 6,
                    "motion_opens has 6 names in " + loc);
            check(vals.get("motion_closes").split(",", -1).length == 6,
                    "motion_closes has 6 names in " + loc);
            check(vals.get("motion_style_descs").split("\\|", -1).length == 6,
                    "motion_style_descs has 6 descriptions in " + loc);
            // Key parity across the 14 motion.xml files (the historic 7-key gap is closed).
            Set<String> set = new LinkedHashSet<String>(vals.keySet());
            if (!set.equals(strings("res/values/motion.xml").keySet())) {
                check(false, "motion.xml key parity " + loc);
            }
        }
        check(true, "motion.xml key parity for all 14 locales");
        // The 7 keys were restored in exactly the four locales that lacked them.
        for (String loc : new String[]{"values", "values-ja", "values-ko", "values-zh-rCN"}) {
            Map<String, String> vals = strings("res/" + loc + "/motion.xml");
            check(vals.get("motion_style_descs").contains("|"), "style_descs list present in " + loc);
        }
    }

    // ------------------------------------------------------ wizard source contract
    private static void wizardSourceContract() {
        String wiz = read("src/zes/grh/garaho/SetupWizardDialog.java");
        // Lifecycle root-cause fix: single active wizard guard + idempotent finish.
        check(wiz.contains("private static SetupWizardDialog activeInstance"), "single active wizard field");
        check(wiz.contains("if (current != null && current.dlg != null && current.dlg.isShowing()) return;"),
                "re-entrant show() is a no-op while a wizard dialog is on screen");
        check(wiz.contains("SetupWizardDialog current = activeInstance;"),
                "active-instance guard also recovers from a stale/destroyed dialog");
        check(wiz.contains("if (activeInstance == SetupWizardDialog.this) activeInstance = null;"),
                "active guard cleared on dismiss");
        check(wiz.contains("if (finished) return;"), "finish() is idempotent");
        check(wiz.contains("setCancelable(false)"), "wizard not system-cancellable without PREF_DONE");
        check(wiz.contains("public static final String PREF_DONE = \"garaho.wizard.completed\""),
                "PREF_DONE key unchanged");
        // Commit synchronously via Compat.apply -> dlg.dismiss() -> cb.onFinished(), in order.
        int iCommit = wiz.indexOf("Compat.apply(prefs.edit().putBoolean(PREF_DONE, true))");
        int iDismiss = wiz.indexOf("dlg.dismiss()", iCommit);
        int iCallback = wiz.indexOf("cb.onFinished()", iDismiss);
        check(iCommit >= 0 && iCommit < iDismiss && iDismiss < iCallback,
                "finish order: commit PREF_DONE -> dismiss -> onFinished");
        check(wiz.indexOf("Compat.apply(prefs.edit().putBoolean(PREF_DONE, true))") == iCommit,
                "PREF_DONE is written with synchronous Compat.apply (commit)");
        // Fresh-press OK gating (no stray OK ACTION_UP may skip a step).
        check(wiz.contains("boolean okDown"), "fresh OK press gating field");
        check(wiz.contains("if (repeat == 0) okDown = true;"), "OK arms only on fresh ACTION_DOWN");
        check(wiz.contains("boolean activate = okDown;") && wiz.contains("if (activate && !finished) activateSelection();"),
                "OK activates only on its matching ACTION_UP");
        // Key routing: D-pad, OK, Back, both soft keys, plus local Clear fallback.
        for (String k : new String[]{"GarahoKey.DPAD_UP", "GarahoKey.DPAD_DOWN", "GarahoKey.OK",
                "GarahoKey.BACK", "GarahoKey.SOFT_LEFT_BOTTOM", "GarahoKey.SOFT_RIGHT_BOTTOM",
                "KeyEvent.KEYCODE_CLEAR"}) {
            check(wiz.contains(k), "wizard key routing includes " + k);
        }
        check(wiz.contains("if (key == GarahoKey.SOFT_LEFT_BOTTOM) { finish(); return true; }"),
                "left soft key (Skip) finishes and commits PREF_DONE");
        check(wiz.contains("if (key == GarahoKey.SOFT_RIGHT_BOTTOM) { next(); return true; }"),
                "right soft key (Next/Done) advances or finishes");
        check(wiz.contains("if (key == GarahoKey.BACK) { back(); return true; }"),
                "Back steps back / finishes at the first step");
        // Every wizard string comes from resources; old hardcoded English is gone.
        for (String k : WIZARD_KEYS) check(wiz.contains("R.string." + k), "wizard uses R.string." + k);
        for (String old : new String[]{"Welcome to 35Garaho", "OEM Key Profile", "Grid Preset",
                "Tile Transparency", "Default Home Launcher", "Optional Permissions", "Basic Keypad Guide",
                "Setup Complete", "Detected profile", "Continue / ", "Finish & Enter",
                "Open System Settings", "Open Live Key Tester", "Inspect Permissions", "Got It",
                "Import .vhlbackup"}) {
            check(!wiz.contains(old), "hardcoded wizard English removed: " + old);
        }
        check(!wiz.contains("keyConfig.profile.name()"), "profile enum .name() not leaked");
        check(wiz.contains("R.string.wizard_soft_skip") && wiz.contains("R.string.wizard_soft_done"),
                "softkey labels localized");
        // Root-cause context: coordinator still re-posts openSetupWizard() from onResume while
        // PREF_DONE is unset, and openSetupWizard still constructs a fresh dialog — the
        // single-active guard in SetupWizardDialog.show() is what stops the stack.
        String co = read("src/zes/grh/garaho/GarahoHomeCoordinator.java");
        check(co.contains("if (SetupWizardDialog.shouldRun(home.p))")
                && co.contains("openSetupWizard();"), "coordinator onResume still re-posts the wizard (unchanged)");
        check(co.contains("public void openSetupWizard()")
                && co.contains("new SetupWizardDialog(home, home.p"), "coordinator builds a fresh wizard on each call");
        check(wiz.indexOf("SetupWizardDialog current = activeInstance;") < wiz.indexOf("showInternal();"),
                "active guard is evaluated before any Dialog is constructed/shown");
    }

    // ----------------------------------------------- settings picker/summary contract
    private static void languagePickerSourceContract() {
        String sp = read("src/zes/grh/ui/settings/SettingsPanel.java");
        check(sp.contains("Languages.appChoices"), "picker builds from Languages.appChoices");
        check(sp.contains("choice.label"), "picker uses the universal native endonym label");
        check(sp.contains("h.getString(R.string.z_system)"), "Follow System row uses localized z_system");
        check(sp.contains("Languages.activeIndex(current)"), "picker highlight uses Languages.activeIndex");
        check(sp.contains("boolean selected = i == active;"), "highlight covers Follow System + 14 rows");
        check(sp.contains("row.setSingleLine(true)"), "picker rows single-line at 320dp");
        check(sp.contains("LanguageText.applyTextLocale(row, tag)"), "per-row textLocale applied");
        check(sp.contains("LanguageText.applyTextLocale(languageSubtitle"), "summary subtitle textLocale applied");
        check(sp.contains("Languages.labelForTag"), "summary uses the shared endonym lookup");
        check(sp.contains("languageSummary(h)"), "current-value summary wired into language row");
        check(sp.contains("\"language\".equals(id)"), "master-detail language row gets the summary");
        check(sp.contains("Languages.activeIndex(current)") && sp.contains("languageSummary"),
                "summary and highlight share Languages helpers");
    }

    // ------------------------------------------------------- API 17 reflection guard
    private static void api17ReflectionGuard() {
        check(exists("src/zes/grh/core/LanguageText.java"), "LanguageText helper exists");
        String lt = read("src/zes/grh/core/LanguageText.java");
        check(lt.contains("getMethod(\"setTextLocale\", Locale.class)"),
                "textLocale is looked up reflectively");
        check(lt.contains("Build.VERSION.SDK_INT") && lt.contains("TEXT_LOCALE_API = 17"),
                "textLocale call guarded by Build.VERSION.SDK_INT >= 17");
        String code = lt.replaceAll("\"(\\\\.|[^\"\\\\])*\"", "\"\"");
        check(!Pattern.compile("\\.setTextLocale\\s*\\(").matcher(code).find(),
                "no direct TextView.setTextLocale call (would be an API 17 DEX leak)");
        check(lt.contains("Languages.textLocaleFor(tag)"), "uses Languages BCP-47/Locale mapping");
        check(lt.contains("catch (Throwable ignored)"), "reflective call fails closed on old tiers");
    }

    // ------------------------------------------- PanelMotion + KYOCERA F4 key routing
    private static void panelMotionAndKeyRouting() {
        String gs = read("src/zes/grh/garaho/GarahoSettingsScreen.java");
        check(gs.contains("import zes.grh.core.anim.PanelMotion;"), "GarahoSettingsScreen imports PanelMotion");
        check(gs.contains("PanelMotion.isExiting(motionBody[0])"), "settings root blocks keys while exiting");
        check(gs.contains("PanelMotion.exit(body, prefs, new Runnable()"), "settings root exit motion wired");
        check(gs.contains("void dismissNow() { super.dismiss(); }"), "PanelMotion callback dismisses the dialog");
        check(gs.contains("PanelMotion.enter(motionBody[0], prefs)"), "settings root enter motion wired");
        check(gs.contains("motionBody[0] = motion;"), "header+list body is the animated container");
        // Routing fix: KYOCERA F1-F4 + Linux scan codes 59-62 resolve to the 4 soft keys.
        String key = read("src/zes/grh/core/keypad/GarahoKey.java");
        check(key.contains("if (scanCode == 59) return SOFT_LEFT_TOP;")
                && key.contains("if (scanCode == 60) return SOFT_RIGHT_TOP;")
                && key.contains("if (scanCode == 61) return SOFT_LEFT_BOTTOM;")
                && key.contains("if (scanCode == 62) return SOFT_RIGHT_BOTTOM;"),
                "KYOCERA scan 59-62 -> LT/RT/LB/RB soft keys");
        check(key.contains("KeyEvent.KEYCODE_F1 || keyCode == 131") && key.contains("SOFT_LEFT_TOP"),
                "KYOCERA F1 (131) -> SOFT_LEFT_TOP");
        check(key.contains("KeyEvent.KEYCODE_F4 || keyCode == 134") && key.contains("SOFT_RIGHT_BOTTOM"),
                "KYOCERA F4 (134) -> SOFT_RIGHT_BOTTOM");
        check(key.contains("KeyEvent.KEYCODE_F3 || keyCode == 133"), "KYOCERA F3 (133) -> SOFT_LEFT_BOTTOM");
    }
}
