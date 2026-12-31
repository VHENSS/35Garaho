import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;

import zes.grh.core.anim.PanelMotionPolicy;
import zes.grh.core.theme.TextColorPolicy;
import zes.grh.core.theme.ThemePolicy;

/**
 * Plain-JVM regression checks for Modern theme, Home/Drawer text colour, panel motion,
 * and layout/softkey contracts. No Android runtime needed; runs through
 * tests/run_policy_tests.sh with -Dproject.root=<project root>.
 */
public final class ThemeMotionPolicyTest {
    private static int passed = 0;
    private static String root = ".";

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError("FAILED: " + name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static String read(String relative) {
        File file = new File(root, relative);
        StringBuilder sb = new StringBuilder();
        Reader in = null;
        try {
            in = new InputStreamReader(new FileInputStream(file), "UTF-8");
            char[] buf = new char[4096];
            int n;
            while ((n = in.read(buf)) > 0) sb.append(buf, 0, n);
        } catch (IOException e) {
            throw new AssertionError("cannot read " + relative + ": " + e);
        } finally {
            try { if (in != null) in.close(); } catch (IOException ignored) {}
        }
        return sb.toString();
    }

    private static void checkSource(String relative, String needle, String name) {
        check(read(relative).indexOf(needle) >= 0, name);
    }

    private static void checkNoSource(String relative, String needle, String name) {
        check(read(relative).indexOf(needle) < 0, name);
    }

    public static void main(String[] args) {
        String configured = System.getProperty("project.root", ".");
        root = configured;
        if (args.length > 0) root = args[0];

        // ---- ThemePolicy: Flat 0, Neo 1, Glass 2, legacy Dynamic 3, Modern 4 ----
        check(ThemePolicy.FLAT == 0 && ThemePolicy.NEUMORPHISM == 1 && ThemePolicy.GLASS == 2
                && ThemePolicy.DYNAMIC == 3 && ThemePolicy.MODERN == 4, "material ids intact (Dynamic kept, Modern=4)");
        check(ThemePolicy.normalizeTheme(0) == 0 && ThemePolicy.normalizeTheme(4) == 4, "normalize keeps 0..4");
        check(ThemePolicy.normalizeTheme(-1) == 0 && ThemePolicy.normalizeTheme(9) == 0, "unknown theme falls back to Flat");
        check(ThemePolicy.isModern(4) && !ThemePolicy.isModern(0), "isModern only for 4");
        check(ThemePolicy.isFlat(0) && ThemePolicy.isFlat(4) && ThemePolicy.isFlat(3), "Flat/Modern/legacy Dynamic are flat");
        check(!ThemePolicy.isFlat(1) && !ThemePolicy.isFlat(2), "Neo/Glass are not flat");
        check(ThemePolicy.isNeumorphic(1) && ThemePolicy.isGlass(2) && ThemePolicy.isDynamic(3), "material predicates");
        check(ThemePolicy.CHOICE_ORDER.length == 5, "five editor choices");
        check(ThemePolicy.choiceIndex(4) == 3, "Modern is the 4th editor choice");
        check(ThemePolicy.themeAtChoice(3) == 4, "editor choice 3 maps to Modern");
        check(ThemePolicy.themeAtChoice(4) == 3, "legacy Dynamic remains reachable last");
        check(ThemePolicy.themeAtChoice(99) == 0 && ThemePolicy.themeAtChoice(-1) == 0, "choice index clamps to Flat");
        check(ThemePolicy.defaultWallSource(4) == 1, "Modern defaults to system wallpaper");
        check(ThemePolicy.defaultWallSource(0) == 0 && ThemePolicy.defaultWallSource(1) == 0, "other themes default solid");
        check(ThemePolicy.defaultTileAlpha(4) == 0, "Modern defaults to 0% tile background");
        check(ThemePolicy.defaultTileAlpha(0) == 100, "Flat keeps 100% tile background");
        check(ThemePolicy.usesCleanFocusRing(4) && !ThemePolicy.usesCleanFocusRing(0), "Modern uses clean focus ring");
        check(ThemePolicy.normalizeWallSource(-5) == 0 && ThemePolicy.normalizeWallSource(2) == 2, "wall source normalized");

        // ---- TextColorPolicy: Home text colour ----
        check(TextColorPolicy.KEY_HOME_MODE.equals("visual.textMode"), "home mode key");
        check(TextColorPolicy.KEY_HOME_R.equals("visual.textR")
                && TextColorPolicy.KEY_HOME_G.equals("visual.textG")
                && TextColorPolicy.KEY_HOME_B.equals("visual.textB"), "home RGB keys");
        check(TextColorPolicy.KEY_DRAWER_FOLLOW.equals("drawer.textFollow"), "drawer follow key");
        check(TextColorPolicy.KEY_DRAWER_R.equals("drawer.textR")
                && TextColorPolicy.KEY_DRAWER_G.equals("drawer.textG")
                && TextColorPolicy.KEY_DRAWER_B.equals("drawer.textB"), "drawer RGB keys");
        check(TextColorPolicy.DEFAULT_R == 0x15 && TextColorPolicy.DEFAULT_G == 0x17
                && TextColorPolicy.DEFAULT_B == 0x1A, "custom RGB starts on legacy flat ink");
        check(TextColorPolicy.DEFAULT_DRAWER_FOLLOW, "drawer follows Home by default");
        check(TextColorPolicy.normalizeMode(0) == 0 && TextColorPolicy.normalizeMode(1) == 1
                && TextColorPolicy.normalizeMode(7) == 0, "text mode normalized");
        check(TextColorPolicy.channel(-1) == 0 && TextColorPolicy.channel(300) == 255
                && TextColorPolicy.channel(128) == 128, "RGB channel clamp 0..255");
        check(TextColorPolicy.rgb(0x15, 0x17, 0x1A) == 0xFF15171A, "RGB composes opaque ARGB");
        check(TextColorPolicy.rgb(300, -2, 0x80) == 0xFFFF0080, "RGB channels are clamped before composing");
        check(TextColorPolicy.red(0xFF123456) == 0x12 && TextColorPolicy.green(0xFF123456) == 0x34
                && TextColorPolicy.blue(0xFF123456) == 0x56, "channel extraction");
        check("#15171A".equals(TextColorPolicy.hex(0xFF15171A)), "hex swatch #15171A");
        check("#FFFFFF".equals(TextColorPolicy.hex(0xFFFFFFFF)) && "#000000".equals(TextColorPolicy.hex(0xFF000000)),
                "hex swatch white/black");
        check("#0A0B0C".equals(TextColorPolicy.hex(0xFF0A0B0C)), "hex swatch pads short channels");
        final int ink = 0xFF22282F;
        check(TextColorPolicy.resolveHome(0, 255, 0, 0, ink) == ink, "home default -> theme ink");
        check(TextColorPolicy.resolveHome(1, 255, 0, 0, ink) == 0xFFFF0000, "home custom -> RGB");
        check(TextColorPolicy.resolveHome(1, 0x12, 0x34, 0x56, ink) == 0xFF123456, "home custom composites opaque");
        // Drawer follows Home or is independent.
        check(TextColorPolicy.resolveDrawer(true, 1, 2, 3, 1, 0xAA, 0xBB, 0xCC, ink, ink) == 0xFFAABBCC,
                "drawer follow uses custom Home RGB");
        check(TextColorPolicy.resolveDrawer(true, 1, 2, 3, 0, 0xAA, 0xBB, 0xCC, ink, 0xFF010203) == 0xFF010203,
                "drawer follow keeps own theme ink when Home is default");
        check(TextColorPolicy.resolveDrawer(false, 0x10, 0x20, 0x30, 1, 0xAA, 0xBB, 0xCC, ink, ink) == 0xFF102030,
                "drawer independent uses drawer RGB even when Home custom");
        check(TextColorPolicy.resolveDrawer(false, 1, 2, 3, 0, 0, 0, 0, ink, ink) == 0xFF010203,
                "drawer independent ignores Home default");
        check(TextColorPolicy.drawerIndependent(false) && !TextColorPolicy.drawerIndependent(true),
                "drawerIndependent flag");
        // Modern Auto ink is luminance-aware: light wallpaper -> dark ink, dark -> light ink.
        check(TextColorPolicy.isLightWallpaper(0.80d) && !TextColorPolicy.isLightWallpaper(0.20d),
                "wallpaper luminance threshold: 0.8 light, 0.2 dark");
        check(TextColorPolicy.isLightWallpaper(0.50d), "luminance 0.50 counts as light (>= threshold)");
        check(TextColorPolicy.modernInk(true) == 0xFF15171A, "light wallpaper -> dark ink #15171A");
        check(TextColorPolicy.modernInk(false) == 0xFFF3F5F8, "dark wallpaper -> light ink #F3F5F8");
        check(TextColorPolicy.MODERN_DARK_INK == 0xFF15171A && TextColorPolicy.MODERN_LIGHT_INK == 0xFFF3F5F8,
                "Modern ink constants");

        // ---- PanelMotionPolicy: symmetric bottom slide defaults, 0 ms for subpages ----
        check(PanelMotionPolicy.KEY_OPEN_STYLE.equals("motion.panelOpenStyle"), "panel open style key");
        check(PanelMotionPolicy.KEY_CLOSE_STYLE.equals("motion.panelCloseStyle"), "panel close style key");
        check(PanelMotionPolicy.KEY_DURATION.equals("motion.panelDuration"), "panel duration key");
        check(PanelMotionPolicy.DEFAULT_OPEN_STYLE == PanelMotionPolicy.STYLE_SLIDE, "default open = bottom slide");
        check(PanelMotionPolicy.DEFAULT_CLOSE_STYLE == PanelMotionPolicy.STYLE_SLIDE, "default close = bottom slide");
        check(PanelMotionPolicy.symmetricDefault(), "default motion is symmetric");
        check(PanelMotionPolicy.DEFAULT_DURATION == 220, "default duration 220 ms");
        check(PanelMotionPolicy.openStyle(-1) == 1 && PanelMotionPolicy.openStyle(9) == 1, "invalid open style -> slide");
        check(PanelMotionPolicy.closeStyle(-1) == 1 && PanelMotionPolicy.closeStyle(9) == 1, "invalid close style -> slide");
        check(PanelMotionPolicy.openStyle(0) == 0 && PanelMotionPolicy.closeStyle(0) == 0, "explicit instant is honored");
        check(PanelMotionPolicy.openStyle(2) == 2 && PanelMotionPolicy.closeStyle(2) == 2, "fade style is honored");
        check(PanelMotionPolicy.duration(0) == 220 && PanelMotionPolicy.duration(-5) == 220, "absent/zero duration -> default");
        check(PanelMotionPolicy.duration(1) == PanelMotionPolicy.MIN_DURATION, "small duration clamps to min 80");
        check(PanelMotionPolicy.duration(99999) == PanelMotionPolicy.MAX_DURATION, "large duration clamps to max 500");
        check(PanelMotionPolicy.duration(300) == 300, "duration in range kept");
        check(!PanelMotionPolicy.animated(0), "instant is not animated");
        check(PanelMotionPolicy.animated(1) && PanelMotionPolicy.animated(2), "slide/fade are animated");

        // ---- Source contracts: API 8 View-level animation only (no android.animation) ----
        String panelMotion = read("src/zes/grh/core/anim/PanelMotion.java");
        check(panelMotion.indexOf("TranslateAnimation") >= 0 && panelMotion.indexOf("AlphaAnimation") >= 0,
                "PanelMotion uses framework View animations");
        check(panelMotion.indexOf("android.animation") < 0 && panelMotion.indexOf("ObjectAnimator") < 0
                && panelMotion.indexOf("ValueAnimator") < 0, "PanelMotion has no post-API-10 animator references");
        check(panelMotion.indexOf("Fx.enabled(prefs)") >= 0, "PanelMotion honours motion.allOff via Fx.enabled");
        checkSource("src/zes/grh/core/anim/PanelMotion.java", "isExiting", "PanelMotion exposes isExiting guard");
        checkSource("src/zes/grh/core/anim/PanelMotion.java", "content.clearAnimation()", "PanelMotion clears View animation state");

        // Control Center: body slides, softkey bar stays outside the animated body.
        String cc = read("src/zes/grh/garaho/ControlCenterScreen.java");
        check(cc.indexOf("PanelMotion.enter(motionBody[0], prefs)") >= 0, "ControlCenter slides in");
        check(cc.indexOf("PanelMotion.exit(body, prefs") >= 0, "ControlCenter slides out");
        check(cc.indexOf("motion.addView(title)") >= 0 && cc.indexOf("motion.addView(statusTv)") >= 0,
                "ControlCenter title/status inside sliding body");
        check(cc.indexOf("root.addView(motion") >= 0 && cc.indexOf("root.addView(soft") > cc.indexOf("root.addView(motion"),
                "ControlCenter softkey bar added after body (fixed)");
        checkNoSource("src/zes/grh/garaho/ControlCenterScreen.java", "\"[\" + keys[i]", "ControlCenter bracket ASCII badge removed");

        // Music control: body slides, softkey bar fixed.
        String music = read("src/zes/grh/garaho/MusicControlScreen.java");
        check(music.indexOf("PanelMotion.enter(motionBody[0], prefs)") >= 0, "MusicControl slides in");
        check(music.indexOf("PanelMotion.exit(body, prefs") >= 0, "MusicControl slides out");
        check(music.indexOf("motion.addView(head)") >= 0 && music.indexOf("motion.addView(center") >= 0,
                "MusicControl header/centre inside sliding body");
        check(music.indexOf("root.addView(motion") >= 0 && music.indexOf("root.addView(soft") > music.indexOf("root.addView(motion"),
                "MusicControl softkey bar fixed");
        checkNoSource("src/zes/grh/garaho/MusicControlScreen.java", "\u2191\u2193", "MusicControl arrow ASCII hint removed");
        checkNoSource("src/zes/grh/garaho/MusicControlScreen.java", "\u2190\u2192", "MusicControl arrow ASCII hint removed (2)");

        // Weather detail: ScrollView body slides; softkey bar fixed.
        String detail = read("src/zes/grh/garaho/DetailPages.java");
        check(detail.indexOf("PanelMotion.enter(motionBody[0], prefs)") >= 0, "WeatherDetail slides in");
        check(detail.indexOf("PanelMotion.exit(body, prefs") >= 0, "WeatherDetail slides out");
        check(detail.indexOf("motionBody[0] = sv") >= 0, "WeatherDetail slides the scroll body only");

        // Settings internal subpages/pickers: Panel nested -> 0 ms; VisualEditor sheets instant.
        String panel = read("src/zes/grh/ui/settings/Panel.java");
        check(panel.indexOf("hasVisibleParentPanel()") >= 0, "Panel detects nested sub-pages/pickers");
        check(panel.indexOf("boolean nested = hasVisibleParentPanel();") >= 0
                && panel.indexOf("&& !hasVisibleParentPanel();") >= 0,
                "Panel disables enter animation for nested sub-pages/pickers (both open paths)");
        check(panel.indexOf("slideAsMain") >= 0 && panel.indexOf("PanelMotion.enter(scroll, home.p)") >= 0,
                "Settings root Panel slides in symmetrically");
        check(panel.indexOf("PanelMotion.exit(scroll, home.p") >= 0, "Settings root Panel slides out symmetrically");
        check(panel.indexOf("Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL") >= 0,
                "Settings root Panel window is bottom-anchored for a true bottom slide");
        check(panel.indexOf("private void finishDismiss()") >= 0, "Panel defers real dismiss until slide-out ends");
        String ve = read("src/zes/grh/core/theme/VisualEditor.java");
        checkNoSource("src/zes/grh/core/theme/VisualEditor.java", "Fx.enter(outer, prefs, .985f, 170L)",
                "VisualEditor settings sheets are 0 ms instant");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "R.string.dsh_v_modern", "VisualEditor offers Modern");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "textColorEditor", "VisualEditor has RGB text colour editor");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "panelMotionEditor", "VisualEditor has panel motion section");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "dsh_panel_slide", "VisualEditor exposes bottom slide style");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "R.string.dsh_red", "VisualEditor exposes R slider");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "R.string.dsh_green", "VisualEditor exposes G slider");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "R.string.dsh_blue", "VisualEditor exposes B slider");
        checkSource("src/zes/grh/core/theme/VisualEditor.java", "TextColorPolicy.hex", "VisualEditor shows live #RRGGBB");

        // Theme / text colour wiring.
        checkSource("src/zes/grh/core/theme/Material.java", "ThemePolicy.isModern", "Material supports Modern");
        checkSource("src/zes/grh/core/theme/Material.java", "this.modern ? 0 : 100", "Modern defaults tile alpha to 0");
        checkSource("src/zes/grh/core/theme/Material.java", "homeTextAutoShadow", "Material exposes auto label shadow");
        checkSource("src/zes/grh/core/theme/Material.java", "ModernWallpaperTone.isLight(context)",
                "Modern Auto ink is wallpaper-luminance aware");
        checkSource("src/zes/grh/core/theme/Material.java", "this.modernWallLight",
                "Material exposes Modern wallpaper luminance result");
        checkSource("src/zes/grh/core/theme/ModernWallpaperTone.java", "Compat.getWallpaperDrawable(context)",
                "wallpaper tone samples the live wallpaper via API1 Context.getWallpaper");
        checkSource("src/zes/grh/core/theme/ModernWallpaperTone.java", "Bitmap.createBitmap(SAMPLE, SAMPLE",
                "wallpaper tone uses a tiny downsampled 16x16 bitmap");
        checkSource("src/zes/grh/core/theme/ModernWallpaperTone.java", "ColorMath.calculateLuminance(p)",
                "wallpaper tone measures relative luminance");
        checkSource("src/zes/grh/core/theme/Visuals.java", "ModernWallpaperTone.invalidate()",
                "wallpaper change invalidates the cached Modern luminance");
        checkSource("src/zes/grh/core/theme/Material.java", "drawerAutoInk",
                "Modern drawer Auto ink resolves against the drawer sheet");
        checkSource("src/zes/grh/core/theme/Material.java", "modernSurface",
                "Modern dialogs/drawer sheet matches resolved ink polarity");
        checkSource("src/zes/grh/core/theme/Visuals.java", "material.modern ? material.modernSurface",
                "Visuals.getSurface returns the Modern polarity-matched sheet");
        checkSource("src/zes/grh/core/theme/Material.java", "TextColorPolicy.resolveHome", "Material resolves Home text colour");
        checkSource("src/zes/grh/core/theme/Material.java", "TextColorPolicy.resolveDrawer", "Material resolves Drawer text colour");
        checkSource("src/zes/grh/core/theme/Visuals.java", "public int getTextInk()", "Visuals exposes text ink");
        checkSource("src/zes/grh/core/theme/Visuals.java", "public int getDrawerTextInk()", "Visuals exposes drawer text ink");
        checkSource("src/zes/grh/ui/launcher/Home.java", "caption.setColor(getTextInk())", "Home labels use text ink");
        checkSource("src/zes/grh/ui/launcher/Home.java", "visuals.getTextAutoShadow()",
                "Home uses the resolved Auto label shadow (5.0 textAutoShadow parity)");
        checkSource("src/zes/grh/core/theme/Visuals.java", "public boolean getTextAutoShadow()",
                "Visuals exposes the resolved Auto label shadow");
        checkSource("src/zes/grh/core/theme/Visuals.java", "autoTextShadow = autoShadowForInk(ink);",
                "Auto ink resolution keeps its label shadow in sync");
        checkSource("src/zes/grh/core/theme/Visuals.java",
                "ModernWallpaperTone.invalidate();\n        autoInkValid = false;",
                "scheduleColors invalidates the sampled tone and Auto ink cache");
        checkSource("src/zes/grh/ui/launcher/Home.java", "public int getDrawerTextInk()", "Home exposes drawer text ink");
        checkSource("src/zes/grh/ui/launcher/Home.java", "controls.draw(id, c, w, h, s.h == 4, getTextInk()",
                "Home widget text uses the Home text ink (music/controls)");
        checkSource("src/zes/grh/ui/launcher/Home.java", "weather.draw(c, w, h, getTextInk()",
                "Home widget text uses the Home text ink (weather)");
        checkSource("src/zes/grh/ui/launcher/Home.java", "widgets.draw(id, c, w, h, s.w, s.h, getTextInk()",
                "Home widget text uses the Home text ink (widgets)");
        checkSource("src/zes/grh/garaho/GarahoDrawerView.java", "home.getDrawerTextInk()", "GarahoDrawer uses drawer text ink");
        checkSource("src/zes/grh/ui/drawer/Drawer.java", "home.getDrawerTextInk()", "Legacy Drawer uses drawer text ink");
        checkSource("src/zes/grh/core/grid/Board.java", "home.visuals.isModern()", "Board knows the Modern material");
        checkSource("src/zes/grh/core/grid/Board.java", "focusStroke.setColor(accentColor)", "Modern clean single accent focus ring");

        // Default alignment: LIGHT_GREY/Flat, 位移, PORTRAIT.
        String orientation = read("src/zes/grh/core/OrientationPolicy.java");
        check(orientation.indexOf("public static final int DEFAULT = PORTRAIT;") >= 0, "default orientation = PORTRAIT");
        String focus = read("src/zes/grh/core/grid/FocusAndLayerConfig.java");
        check(focus.indexOf("getInt(\"nav.moveMode\", MOVE_DISPLACE)") >= 0, "default tile move = 位移 (MOVE_DISPLACE)");
        String material = read("src/zes/grh/core/theme/Material.java");
        check(material.indexOf("ThemePolicy.normalizeTheme(p.getInt(\"visual.theme\", 0))") >= 0,
                "default theme = Flat (LIGHT_GREY #DDDDDD base)");
        check(material.indexOf("flatBases[0]") >= 0, "Flat default base is flatBases[0]");

        // Low-RAM / API 8-safe downsampled blur: Legacy Glass path already downsamples and caps
        // the blur bitmap; Modern (transparent tiles) needs no blur pass.
        String backdrop = read("src/zes/grh/core/theme/Backdrop.java");
        check(backdrop.indexOf("Compat.LOW_RAM ? 256 : 520") >= 0 && backdrop.indexOf("FastBlur.apply") >= 0,
                "Backdrop blur is downsampled and low-RAM capped (256 vs 520)");
        check(backdrop.indexOf("Compat.MAX_BLUR_SCALE") >= 0, "Backdrop caps blur scale");
        check(material.indexOf("p.getBoolean(\"visual.blur\", !Compat.LOW_RAM)") >= 0,
                "Glass blur is opt-in on low-RAM devices");

        // ---- 3x4 default grid fits the board width: Geometry non-stretch square cells ----
        checkSource("src/zes/grh/core/grid/Geometry.java",
                "this.ux = stretch ? cw : Math.min(cw, ch);",
                "Geometry non-stretch cells use min(cw,ch) so width cannot be clipped");
        checkNoSource("src/zes/grh/core/grid/Geometry.java",
                "((layout.paged || layout.infinite) ? Math.min(cw, ch) : ch)",
                "old non-stretch ch-only width path removed");
        int[][] grids = new int[][] { {3, 4}, {3, 5}, {3, 6}, {4, 4}, {4, 5}, {4, 6} };
        for (int g = 0; g < grids.length; g++) {
            int cols = grids[g][0], rows = grids[g][1];
            float aw = 480f - 9f - 9f;          // default left/right margin
            float ah = 800f - 9f - 90f;         // top/bottom + reserved softkey bar
            float gx = 10f, gy = 10f;
            float cw = (aw - (cols - 1) * gx) / cols;
            float ch = (ah - (rows - 1) * gy) / rows;
            float ux = Math.min(cw, ch);        // fixed Geometry rule (non-stretch)
            float uy = ux;
            float totalW = cols * ux + (cols - 1) * gx;
            float totalH = rows * uy + (rows - 1) * gy;
            check(totalW <= aw + 0.01f, cols + "x" + rows + " grid fits width (no right column clipping)");
            check(totalH <= ah + 0.01f, cols + "x" + rows + " grid fits height");
            check(Math.abs(ux - uy) < 0.001f, cols + "x" + rows + " cells stay square");
        }
        // Regression witness: the old ch-only rule overflowed the 3x4 default on 480px width.
        {
            float aw = 480f - 18f, ah = 800f - 99f;
            float cw = (aw - 20f) / 3f, ch = (ah - 30f) / 4f;
            check(3f * ch + 20f > aw, "old 3x4 ch-only width would overflow 480px");
            check(3f * Math.min(cw, ch) + 20f <= aw + 0.01f, "fixed 3x4 min(cw,ch) width fits 480px");
        }

        // Hangup smooth scroll-to-home + 3x5 bottom-row clearance (existing Board/Coordinator paths).
        checkSource("src/zes/grh/core/grid/Board.java", "scroller.startScroll(0, 0, 1000000, 0, 380)",
                "Board.first(animate) smooth 380 ms scroll-to-home");
        checkSource("src/zes/grh/ui/launcher/Home.java", "board.first();",
                "Hangup/HOME reset uses the smooth Board.first() return");
        checkSource("src/zes/grh/core/grid/Board.java", "float mb = prefDp(\"bottom\", 6) + extraBottomInsetPx;",
                "3x5 bottom row reserves the softkey bar height in Geometry");
        checkSource("src/zes/grh/garaho/GarahoHomeCoordinator.java", "home.board.extraBottomInsetPx = reserved;",
                "Coordinator feeds reserved softkey height into Board");
        checkSource("src/zes/grh/garaho/GarahoHomeCoordinator.java", "softkeyBar.reservedHeightPx()",
                "Reserved height comes from the actual fixed softkey bar");

        // HOME_DEFAULT left-top opens notifications and left-bottom opens the edit menu,
        // matching the softkey bar labels.
        checkSource("src/zes/grh/garaho/GarahoHomeCoordinator.java",
                "if (key == GarahoKey.SOFT_LEFT_TOP) { expandNotifications(); return true; }",
                "HOME_DEFAULT left-top opens the notification panel");
        checkSource("src/zes/grh/garaho/GarahoHomeCoordinator.java",
                "if (key == GarahoKey.SOFT_LEFT_BOTTOM) { openDesktopEditMenu(); return true; }",
                "HOME_DEFAULT left-bottom opens the desktop edit menu");
        check(read("src/zes/grh/core/keypad/SoftkeyBarView.java")
                        .indexOf("ja ? \"通知\" : (zh ? \"通知\" : \"Notify\")") >= 0,
                "HOME_DEFAULT left-top label is Notify");

        // 14-locale new strings parity (21 keys in each dsh_theme.xml).
        String[] locales = new String[] { "values", "values-ja", "values-ko", "values-zh-rCN", "values-zh-rTW",
                "values-zh-rHK", "values-zh-rMO", "values-de", "values-es", "values-fr", "values-ru",
                "values-vi", "values-mn", "values-ug" };
        String[] keys = new String[] { "dsh_v_modern", "dsh_text_color", "dsh_text_theme_default", "dsh_text_custom",
                "dsh_red", "dsh_green", "dsh_blue", "dsh_text_presets", "dsh_drawer_text", "dsh_follow_home",
                "dsh_independent", "dsh_modern_hint", "dsh_panel_motion", "dsh_panel_open_style",
                "dsh_panel_close_style", "dsh_panel_instant", "dsh_panel_slide", "dsh_panel_fade",
                "dsh_panel_duration", "dsh_panel_motion_hint", "dsh_text_hint" };
        for (int l = 0; l < locales.length; l++) {
            String xml = read("res/" + locales[l] + "/dsh_theme.xml");
            boolean all = true;
            for (int k = 0; k < keys.length; k++) {
                if (xml.indexOf("name=\"" + keys[k] + "\"") < 0) all = false;
            }
            check(all, "dsh_theme.xml 21 keys in " + locales[l]);
        }

        System.out.println("ThemeMotionPolicyTest: " + passed + " passed");
    }
}
