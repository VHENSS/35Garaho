import zes.grh.core.theme.LockScreenInkPolicy;

/** Lock-screen follow-theme ink auto-contrast checks under wallpapers and masks. */
public final class LockScreenInkPolicyTest {
    private static int failed = 0;
    private static int passed = 0;

    private static void check(boolean cond, String what) {
        if (cond) passed++; else { failed++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] args) {
        int darkBase = 0xFF263B4F;
        int lightBase = 0xFFEFF2F4;
        int black30 = 0x4D000000;
        check(LockScreenInkPolicy.chooseInk(darkBase, black30) == LockScreenInkPolicy.LIGHT_INK,
            "default 30% black over dark wallpaper keeps light ink");
        check(LockScreenInkPolicy.chooseInk(lightBase, black30) == LockScreenInkPolicy.DARK_INK,
            "default 30% black over light glass picks dark ink");
        check(LockScreenInkPolicy.chooseInk(darkBase, 0xCCFFFFFF) == LockScreenInkPolicy.DARK_INK,
            "80% white mask over dark wallpaper flips to dark ink");
        check(LockScreenInkPolicy.chooseInk(lightBase, 0xCC000000) == LockScreenInkPolicy.LIGHT_INK,
            "80% black mask over light backdrop flips to light ink");

        check(LockScreenInkPolicy.chooseInkForThemeInk(LockScreenInkPolicy.LIGHT_INK, black30)
                == LockScreenInkPolicy.LIGHT_INK,
            "theme light ink + default mask stays light");
        check(LockScreenInkPolicy.chooseInkForThemeInk(LockScreenInkPolicy.DARK_INK, black30)
                == LockScreenInkPolicy.DARK_INK,
            "theme dark ink + default mask stays dark");
        check(LockScreenInkPolicy.chooseInkForThemeInk(LockScreenInkPolicy.LIGHT_INK, 0xCCFFFFFF)
                == LockScreenInkPolicy.DARK_INK,
            "theme light ink + 80% white mask becomes dark");
        check(LockScreenInkPolicy.chooseInkForThemeInk(LockScreenInkPolicy.DARK_INK, 0xCC000000)
                == LockScreenInkPolicy.LIGHT_INK,
            "theme dark ink + 80% black mask becomes light");

        int mixed = LockScreenInkPolicy.over(0xFFFFFFFF, 0x80000000);
        double lum = LockScreenInkPolicy.luminance(mixed);
        check(lum > 0.2 && lum < 0.3, "half-black over white averages to mid luminance");
        check(LockScreenInkPolicy.averageColor(new int[] { 0xFFFF0000, 0xFF0000FF, 0x00FFFFFF })
                == 0xFF800080, "average skips transparent pixels and rounds halves");
        System.out.println("LockScreenInkPolicyTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
