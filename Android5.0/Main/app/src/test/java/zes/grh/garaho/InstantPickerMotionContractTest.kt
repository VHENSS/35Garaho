package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.core.anim.MotionDialogMemoryPrefs
import zes.grh.core.anim.MotionDialogTestFiles
import java.io.File

/**
 * Contract for the F-03L Language Picker / Settings child-dialog pop-up regression.
 *
 *  - Only the top-level Home entry panels (Settings root, Control Center root, and Weather /
 *    Music via the main-panel detail route; first-run SetupWizard remains a top-level
 *    onboarding panel) may resolve the Bottom Slide-In / Bottom Slide-Out panel pair.
 *  - EVERY internal picker / Settings sub-dialog — including the Language picker, which is a
 *    ContextMenuDialog — must resolve 0ms `PanelMotion.applyInstant` (never the panel pair).
 *  - Full-screen animated dialogs clip their DecorView above the bottom OEM softkey strip
 *    while the nav veil is transparent, so F-03L's transparent white-label OEM bar cannot
 *    become a blank white strip / disappear during a slide.
 */
class InstantPickerMotionContractTest {
    private val sourceRoot: File by lazy {
        MotionDialogTestFiles.file("src/main/java/zes/grh/garaho/GarahoHomeCoordinator.kt").parentFile!!.parentFile!!
    }
    private fun src(rel: String): String = File(sourceRoot, rel).readText()
    private fun ktFiles(): List<File> = sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun topLevelHomeEntryPanelsStillDefaultToBottomSlidePair() {
        val fresh = MotionDialogMemoryPrefs()
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.defaultFor(PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.defaultFor(PanelMotion.CLOSE))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(fresh, PanelMotion.OPEN))
        assertEquals(PanelMotion.Style.VERTICAL, PanelMotion.effective(fresh, PanelMotion.CLOSE))
        // Weather + Music detail main-panel route keeps the same bottom pair.
        assertEquals(PanelMotion.Style.VERTICAL to PanelMotion.Style.VERTICAL, PanelMotion.detailPair(fresh))
        assertTrue(DetailTransitions.usesPanelPair(mainPanel = true, anchored = false, custom = false))

        // Top-level roots plus opt-in panel entry points (Home long-press/desktop menus and
        // Drawer Search) are the only files allowed to resolve the animated panel pair.
        val nonInstant = ktFiles().filter { it.readText().contains("PanelMotion.apply(") }
            .map { it.relativeTo(sourceRoot).path.replace(File.separatorChar, '/') }.toSet()
        assertEquals(
            "only top-level roots and explicit opt-in panel entry points may use the animated pair; " +
                "all Settings pickers/sub-dialogs must still use applyInstant",
            setOf(
                "garaho/GarahoSettingsScreen.kt", "garaho/ControlCenterScreen.kt",
                "garaho/SetupWizardDialog.kt",
                // Home long-press app/tile + desktop-edit menus opt in per call site.
                "garaho/ContextMenuDialog.kt",
                // Drawer Search follows the drawer and the shared panel motion.
                "garaho/DrawerSearchScreen.kt"
            ),
            nonInstant
        )
        // Weather/Music top-level main-panel route still uses the shared pair.
        val transitions = src("garaho/DetailTransitions.kt")
        assertTrue(transitions.contains("PanelMotion.detailPair(prefs)"))
        assertTrue(transitions.contains("PanelMotion.applyPair(dialog, enter, exit)"))
    }

    @Test fun languagePickerIsInstantContextMenuNotASlideSheet() {
        val coordinator = src("garaho/GarahoHomeCoordinator.kt")
        val start = coordinator.indexOf("private fun openLanguageDialog()")
        assertTrue("Language picker entry missing", start >= 0)
        val block = coordinator.substring(start, coordinator.indexOf("\n    }", start) + 6)
        assertTrue("Language picker must use the shared keypad choice list", block.contains("ContextMenuDialog("))
        assertTrue("Language picker seeds the active explicit locale", block.contains("activeIndex"))
        assertFalse("Language picker must not wire any animated panel helper itself",
            block.contains("PanelMotion.apply("))
        assertFalse("Language picker must not opt into the animated ContextMenuDialog",
            block.contains("animatePanel = true"))

        val menu = src("garaho/ContextMenuDialog.kt")
        assertTrue("ContextMenuDialog defaults to 0ms instant and only animates when its caller opts in",
            menu.contains("private val animatePanel: Boolean = false") &&
                menu.contains(
                    "if (animatePanel) PanelMotion.apply(dialog, prefs) else PanelMotion.applyInstant(dialog)"
                ))
        assertFalse("ContextMenuDialog must not apply the animated pair unconditionally",
            menu.contains("\n        PanelMotion.apply(dialog, prefs)"))
    }

    @Test fun everyInternalDialogFileUsesInstantOrAnInstantPrimitive() {
        // Files that are the animation engine/base/helper, not a concrete child dialog.
        val infrastructure = setOf(
            "core/keypad/KeypadDialog.kt", // KeypadDialog base (applies policy per call-site)
            "garaho/GlobalHomeNavigator.kt", // only mentions Dialog in helper signatures
            "garaho/FullscreenDialogChrome.kt", // binding helper, no dialog window
            "ui/settings/Panel.kt", // legacy Home-only space menu; not reachable from Settings
            "core/anim/MotionDialog.kt" // sets windowAnimations(0) directly (0ms)
        )
        val topLevel = setOf(
            "garaho/GarahoSettingsScreen.kt", "garaho/ControlCenterScreen.kt", "garaho/SetupWizardDialog.kt"
        )
        // Drawer Search follows the shared panel open/close styles.
        val animatedInternal = setOf("garaho/DrawerSearchScreen.kt")
        val ctor = Regex("\\b(?:KeypadDialog|Dialog)\\s*\\(|AlertDialog\\.Builder\\s*\\(|AlertDialog\\s*\\(")
        val violations = ArrayList<String>()
        var internal = 0
        for (file in ktFiles()) {
            val s = file.readText()
            if (!ctor.containsMatchIn(s)) continue
            val rel = file.relativeTo(sourceRoot).path.replace(File.separatorChar, '/')
            if (rel in infrastructure || rel in topLevel) continue
            internal++
            val instant = s.contains("PanelMotion.applyInstant(") ||
                s.contains("ContextMenuDialog(") || s.contains("OptionPickerPopup(") ||
                s.contains("setWindowAnimations(0)") ||
                (rel in animatedInternal && s.contains("PanelMotion.apply(this, home.p)"))
            if (!instant) violations += rel
        }
        assertTrue("audit should cover the whole Settings child-dialog tree (found only $internal)", internal >= 15)
        assertEquals("internal dialogs/pickers lacking a 0ms instant policy: $violations", emptyList<String>(), violations)
    }

    @Test fun drawerSearchUsesPanelMotionWhileNumberEditAndHomeHelperStayInstant() {
        val search = src("garaho/DrawerSearchScreen.kt")
        assertTrue("Drawer Search follows the shared panel open/close styles",
            search.contains("PanelMotion.apply(this, home.p)"))
        assertFalse("Drawer Search must no longer hard-code 0ms instant motion",
            search.contains("PanelMotion.applyInstant(this)"))

        val number = src("ui/settings/NumberEdit.kt")
        assertTrue("numeric editor is a Settings child dialog and must be 0ms",
            number.contains("PanelMotion.applyInstant(next)"))
        val numShow = number.indexOf("next.show()")
        val numInstant = number.indexOf("PanelMotion.applyInstant(next)")
        assertTrue("applyInstant must run before AlertDialog.show()", numInstant in 0 until numShow)

        val home = src("ui/launcher/Home.kt")
        val helper = home.indexOf("fun showDialogKeepingBars(")
        assertTrue(helper >= 0)
        val helperBlock = home.substring(helper, home.indexOf("\n    fun bars()", helper))
        assertTrue("all dialogs routed through Home.showDialogKeepingBars are internal/sub dialogs -> 0ms",
            helperBlock.contains("PanelMotion.applyInstant(dialog)"))
        val helperInstant = helperBlock.indexOf("PanelMotion.applyInstant(dialog)")
        val helperShow = helperBlock.indexOf("performShow()")
        assertTrue("helper instant policy must precede performShow()", helperInstant in 0 until helperShow)
    }

    @Test fun animatedDialogsClipAboveTheOemSoftkeyStrip() {
        // View-slide fallback is scoped to the two proven platform cases only.
        assertTrue(PanelNavBackdrop.usesViewSlideFallback("FUJITSU", "F-03L", 27))
        assertTrue(PanelNavBackdrop.usesViewSlideFallback("KYOCERA", "KYF31", 22))
        assertTrue(PanelNavBackdrop.usesViewSlideFallback("Any", "Any", 21))
        assertFalse(PanelNavBackdrop.usesViewSlideFallback("KYOCERA", "KYF42", 29))
        assertFalse(PanelNavBackdrop.usesViewSlideFallback("KYOCERA", "KYF31", 23))
        // Pure geometry: F-03L 480x854 with a 96 px softkey bar -> clip at y=758.
        assertEquals(758, PanelNavBackdrop.animationClipBottom(854, 96))
        assertNull("zero nav strip -> no clip", PanelNavBackdrop.animationClipBottom(854, 0))
        assertNull("no display -> no clip", PanelNavBackdrop.animationClipBottom(0, 96))
        assertNull("nav >= display -> no clip", PanelNavBackdrop.animationClipBottom(854, 854))
        assertNull("invalid nav -> no clip", PanelNavBackdrop.animationClipBottom(854, -1))

        val dialog = src("core/keypad/KeypadDialog.kt")
        assertTrue("animated dialogs install a clip above the OEM softkey strip",
            dialog.contains("w.decorView.clipBounds = Rect(0, 0, width, top)"))
        assertTrue("clip restored after the animation", dialog.contains("window?.decorView?.clipBounds = null"))
        val showStart = dialog.indexOf("override fun show()")
        val showEnd = dialog.indexOf("override fun dismiss()", showStart)
        val show = dialog.substring(showStart, showEnd)
        val preClip = show.indexOf("applyAnimationNavClip()")
        val superShow = show.indexOf("super.show()")
        assertTrue("clip must be installed BEFORE super.show()", preClip in 0 until superShow)
        assertTrue("show() must only clip while a window animation is configured",
            show.contains("willAnimate") && show.contains("windowAnimations != 0"))
        val dismiss = dialog.substring(showEnd, dialog.indexOf("fun configureFullscreenWindow", showEnd))
        assertTrue("dismiss() clips the exit animation too", dismiss.contains("applyAnimationNavClip()"))
        assertTrue("dismiss() distinguishes animated vs instant close", dismiss.contains("val animated = window?.attributes?.windowAnimations != 0"))
        // 0ms dialogs must remain unclipped and keep their resting black veil.
        val keypad = src("core/keypad/KeypadDialog.kt")
        assertNotNull(keypad)
        assertTrue(keypad.contains("window?.navigationBarColor = Color.BLACK"))
    }
}
