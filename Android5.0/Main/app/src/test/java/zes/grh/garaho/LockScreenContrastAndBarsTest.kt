package zes.grh.garaho

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Lock-screen auto-contrast ink and lock-mode system-bar visibility guard. */
class LockScreenContrastAndBarsTest {
    @Test fun lockFollowThemeUsesActualBackdropAndAutoContrastPolicy() {
        val lock = File("src/main/java/zes/grh/ui/launcher/LockScreen.kt").readText()
        assertTrue("lock page computes follow ink from the rendered backdrop",
            lock.contains("lockFollowInk(wall, preview)") &&
                lock.contains("LockScreenInkPolicy.chooseInk") &&
                lock.contains("home.visuals.sampledBackdropColor()") &&
                lock.contains("home.visuals.backgroundScrimForInk(ink)"))
        assertTrue("lock background scrim uses the resolved lock ink",
            lock.contains("home.background(c, textInk)"))
        val visuals = File("src/main/java/zes/grh/core/theme/Visuals.kt").readText()
        assertTrue(visuals.contains("fun sampledBackdropColor(): Int?"))
        assertTrue(visuals.contains("fun backgroundScrimForInk(scrimInk: Int): Int"))
        val home = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        assertTrue("resolved lock ink is published for the status-bar polarity",
            lock.contains("var currentBarInk: Int?") &&
                lock.contains("post { home.applyLockBars() }"))
        assertTrue("lock status shadow follows the resolved lock ink",
            home.contains("val lockInk = lockScreen?.currentBarInk ?: ink") &&
                home.contains("statusBarShadow?.setActive(showStatus && actualLight && lockLightSurface)"))
    }

    @Test fun homeBarsCannotOverrideLockBarContract() {
        val home = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        val bars = Regex("fun bars\\(\\) \\{[\\s\\S]{0,900}?\\n    }").find(home)?.value
            ?: error("bars() not found")
        assertTrue("bars() delegates to applyLockBars while lock is showing",
            bars.contains("if (lockScreen != null)") && bars.contains("applyLockBars()"))
        assertTrue("home bars still apply when lock is gone",
            bars.contains("applyBarsTo(window, force = true)"))
        val coordinator = File("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").readText()
        assertTrue("coordinator still calls home.bars() (the guard is the contract)",
            coordinator.contains("home.bars()"))
    }
}
