package zes.grh.ui.launcher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-level guards for the two KYF31 backdrop fixes that cannot be exercised from a plain
 * JVM test:
 *
 *  1. The 54 px #DDDDDD band was a framework `fitsSystemWindows` content inset, NOT a window
 *     background problem. Home clears fitsSystemWindows on every ancestor up to DecorView and
 *     re-dispatches insets, so Board/Drawer become 480x758 at y=0 (KYF42 parity) without
 *     touching tile geometry.
 *  2. A live-system-wallpaper (source 1) Home uses a transparent window. Home.background()
 *     explicitly CLEARs the full clip before drawing the translucent tint/tiles, otherwise
 *     previous-frame pixels remain (Modern theme ghosting).
 */
class HomeBackdropContractTest {
    @Test fun homeClearsFrameworkFitsSystemWindowsAndRedispatchesInsets() {
        val src = read("zes/grh/ui/launcher/Home.kt")
        assertTrue("textLocale pin then fits fix run right after setContentView(root)",
            src.contains("setContentView(root)\n") &&
                src.contains("Localization.applyTextLocale(root)\n        clearSystemWindowFits()"))
        assertTrue("walk starts at root.parent", src.contains("var p: ViewParent? = root.parent"))
        assertTrue("walk stops before DecorView", src.contains("while (p is View && p !== decor)"))
        assertTrue("ancestors stop consuming fits", src.contains("v.fitsSystemWindows = false"))
        assertTrue("inset padding already applied by API 22 is cleared",
            src.contains("v.setPadding(v.paddingLeft, 0, v.paddingRight, v.paddingBottom)"))
        assertTrue("insets are re-dispatched after the walk", src.contains("decor.requestApplyInsets()"))
        assertTrue("re-asserted on resume", src.contains("super.onResume()\n        // Re-assert the API 21–29 framework fits fix"))
        assertTrue("re-asserted on focus", src.contains("clearSystemWindowFits()\n        // Keyguard dismiss can return focus"))
        assertTrue("source1-only wallpaper flag policy is untouched",
            src.contains("visuals.updateWindow()") && src.contains("setContentView(root)"))
        assertTrue("status-bar shadow is anchored at the window top (DecorView)",
            src.contains("val host=(window.decorView as? ViewGroup)") &&
                src.contains("Gravity.TOP"))
    }

    @Test fun homeBackgroundClearsItsFullClipForTransparentSystemWallpaper() {
        val home = read("zes/grh/ui/launcher/Home.kt")
        val board = read("zes/grh/core/grid/Board.kt")
        val lock = read("zes/grh/ui/launcher/LockScreen.kt")
        val drawer = read("zes/grh/garaho/GarahoDrawerView.kt")
        val visuals = read("zes/grh/core/theme/Visuals.kt")
        assertTrue("Visuals exposes the source-1 clearing predicate",
            visuals.contains("val clearsSystemWallpaperFrame: Boolean") &&
                visuals.contains("material.source == HomeWindowSurfacePolicy.SOURCE_SYSTEM_WALLPAPER"))
        assertTrue("Home.background clears the full clip for source 1",
            home.contains("if (visuals.clearsSystemWallpaperFrame)") &&
                home.contains("c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)"))
        val bgStart = home.indexOf("fun background(c:Canvas, scrimInk:Int = textInk)")
        val clearAt = home.indexOf("PorterDuff.Mode.CLEAR", bgStart)
        val visualBg = home.indexOf("visuals.background(c, scrimInk)", bgStart)
        assertTrue("CLEAR precedes visuals.background() in the same frame",
            bgStart > 0 && clearAt > bgStart && visualBg > clearAt)
        assertTrue("Board still paints through Home.background", board.contains("home.background(canvas)"))
        // The lock page resolves its own follow-theme ink against the raw lock backdrop/mask
        // (LockScreenInkPolicy) and passes that to Home.background, so scrim polarity matches
        // the text that is actually drawn.
        assertTrue("LockScreen passes its resolved lock ink for scrim polarity",
            lock.contains("home.background(c, textInk)") &&
                lock.contains("LockScreenInkPolicy.chooseInk"))
        assertTrue("Drawer passes its resolved label ink for scrim polarity",
            drawer.contains("home.visuals.background(c, labelInk)"))
    }

    private fun read(rel: String): String = File(mainJavaDir(), rel).readText()

    private fun mainJavaDir(): File = File(appRoot(), "src/main/java")

    private fun appRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res").isDirectory) return dir
            if (File(dir, "app/src/main/res").isDirectory) return File(dir, "app")
            dir = dir.parentFile
        }
        error("Cannot locate Main/app from ${System.getProperty("user.dir")}")
    }
}
