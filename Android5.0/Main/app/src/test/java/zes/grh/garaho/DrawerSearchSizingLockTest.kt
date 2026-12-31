package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression for Bug 2 (KYF31 API 22, Hidden Status Bar ON and OFF):
 * App Drawer → Drawer Search → exit Search → Drawer icons/tiles briefly enlarge and snap back.
 *
 * The Drawer derives every grid cell / icon size from the live DrawerCanvas height
 * (`gridCellHeight()` → `ch` → `iconAreaH` → `DrawerSizePolicy.gridIconPx`). While the
 * full-screen Search dialog comes and goes, the host window can dispatch a transiently taller
 * content viewport (status-bar / OEM-nav-bar / inset frame not applied for a pass). On KYF31
 * that inflated the canvas by 54–150 px for a frame, so `ch` and every icon grew ~11–20 %
 * before the real viewport came back and snapped the sizes down.
 *
 * Fix: [DrawerSizingLockPolicy] snapshots the settled canvas viewport when Search opens and
 * clamps any transiently taller viewport to it until the host window has focus again and the
 * viewport has settled. `applyInsetPadding()` also stays frozen until then, so a stale
 * bottom padding cannot flip the canvas for a frame.
 */
class DrawerSearchSizingLockTest {

    // ------------------------------------------------------------------ pure sizing policy

    @Test fun lockCapturesSettledViewportAndNeverInflatesOnTransientTallerFrames() {
        val lock = DrawerSizingLockPolicy.lock(704)
        assertTrue(lock.locked)
        assertEquals(704, lock.baselinePx)

        // Settled state: unchanged.
        assertEquals(704, DrawerSizingLockPolicy.viewport(lock, 704))
        // Exit/search transient inset frame (e.g. +54 status inset lost, +96 nav bar lost):
        // clamped to the settled baseline — never inflated.
        assertEquals(704, DrawerSizingLockPolicy.viewport(lock, 758))
        assertEquals(704, DrawerSizingLockPolicy.viewport(lock, 800))
        assertEquals(704, DrawerSizingLockPolicy.viewport(lock, 854))
        // A transient 0/not-yet-laid-out viewport keeps the baseline too.
        assertEquals(704, DrawerSizingLockPolicy.viewport(lock, 0))
    }

    @Test fun smallerViewportIsRealAndKeptSoTheSearchBannerStateIsCorrectAfterExit() {
        val lock = DrawerSizingLockPolicy.lock(704)
        // Typing in Search makes the drawer's full-text banner visible: the canvas really
        // shrinks by the banner height. That must be honoured, not pinned to 704.
        assertEquals(672, DrawerSizingLockPolicy.viewport(lock, 672))
        assertEquals(630, DrawerSizingLockPolicy.viewport(lock, 630))
    }

    @Test fun persistentBannerShrinkLowersTheBaselineOnlyAfterConfirmingAcrossFrames() {
        val lock = DrawerSizingLockPolicy.lock(704)
        // First observation of the smaller (banner) viewport only starts confirmation.
        val pending = DrawerSizingLockPolicy.observe(lock, 672, 1_000L)
        assertEquals(672, pending.candidatePx)
        assertEquals(704, pending.baselinePx)
        assertEquals(672, DrawerSizingLockPolicy.viewport(pending, 672))
        // Same value again before the confirmation window: still pending.
        val pending2 = DrawerSizingLockPolicy.observe(pending, 672, 1_020L)
        assertEquals(704, pending2.baselinePx)
        // Confirmed after >= SETTLE_CONFIRM_MS: the banner layout is the new baseline, so a
        // transient exit frame at 800 clamps to 672 (not back to the pre-banner 704).
        val confirmed = DrawerSizingLockPolicy.observe(pending2, 672, 1_040L)
        assertEquals(672, confirmed.baselinePx)
        assertEquals(672, DrawerSizingLockPolicy.viewport(confirmed, 800))

        // A one-frame shrink (e.g. stale inset padding during the exit frame) must NOT pin
        // the drawer small: once the real 704 viewport returns, the candidate is discarded.
        val shrink = DrawerSizingLockPolicy.observe(lock, 608, 2_000L)
        val notConfirmed = DrawerSizingLockPolicy.observe(shrink, 608, 2_020L)
        val discarded = DrawerSizingLockPolicy.observe(notConfirmed, 704, 2_030L)
        assertEquals(704, discarded.baselinePx)
        assertEquals(0, discarded.candidatePx)
    }

    @Test fun unlockedPolicyIsPassThroughAndZeroViewportCannotLock() {
        assertEquals(800, DrawerSizingLockPolicy.viewport(DrawerSizingLockPolicy.Snapshot(), 800))
        assertEquals(0, DrawerSizingLockPolicy.viewport(DrawerSizingLockPolicy.Snapshot(), -5))

        val noLock = DrawerSizingLockPolicy.lock(0)
        assertFalse(noLock.locked)
        assertEquals(800, DrawerSizingLockPolicy.viewport(noLock, 800))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(noLock, 800, 10_000L))
    }

    @Test fun releaseRequiresExplicitDialogDismissalThenAStableSettledViewport() {
        val lock = DrawerSizingLockPolicy.lock(704)
        // Regression for the live after-fix failure: the 16 ms poll can run BEFORE the dialog's
        // focus loss lands, so a "focused + viewport == baseline" check released the lock while
        // Search was still opening. Without an explicit dismissal the policy must NEVER release,
        // even at the baseline, even after arbitrary time, even focused.
        assertFalse(DrawerSizingLockPolicy.shouldRelease(lock, 704, 1_000L))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(lock, 800, 1_000L))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(lock, 704, 100_000L))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(lock, 800, 100_000L))

        val dismissed = DrawerSizingLockPolicy.onDismissed(lock, 2_000L)
        assertEquals(2_000L, dismissed.dismissedAtMs)
        // A second dismissal report must not move the deadline.
        assertEquals(dismissed, DrawerSizingLockPolicy.onDismissed(dismissed, 9_000L))

        // The hold must pass before stability is even measured: an early "settled" frame does
        // not start the stable clock (the close animation / focus / inset pass may still run).
        val early = DrawerSizingLockPolicy.observe(dismissed, 704, 2_100L)
        assertEquals(0L, early.stableSinceMs)
        assertFalse(DrawerSizingLockPolicy.shouldRelease(early, 704, 2_100L))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(dismissed, 704, 2_000L + DrawerSizingLockPolicy.SETTLE_HOLD_MS - 1L))

        // Still inside the hold an inflated exit frame is observed (clamped, never stable).
        val afterInflated = DrawerSizingLockPolicy.observe(early, 800, 2_200L)
        assertEquals(0L, afterInflated.stableSinceMs)
        assertFalse(DrawerSizingLockPolicy.shouldRelease(afterInflated, 800, 2_300L))
        assertEquals(704, DrawerSizingLockPolicy.viewport(afterInflated, 800))

        // After the hold the settle frame starts the stable clock; the lock still holds for the
        // confirm window.
        val settle = DrawerSizingLockPolicy.observe(afterInflated, 704, 2_400L)
        assertEquals(2_400L, settle.stableSinceMs)
        assertFalse(DrawerSizingLockPolicy.shouldRelease(settle, 704, 2_450L))
        assertFalse(DrawerSizingLockPolicy.shouldRelease(settle, 704, 2_500L))
        assertTrue(DrawerSizingLockPolicy.shouldRelease(settle, 704, 2_400L + DrawerSizingLockPolicy.STABLE_CONFIRM_MS))
        // A banner-shrunk settled viewport (672 <= baseline) is stable too.
        val settleBanner = DrawerSizingLockPolicy.observe(afterInflated, 672, 2_400L)
        assertTrue(DrawerSizingLockPolicy.shouldRelease(settleBanner, 672, 2_400L + DrawerSizingLockPolicy.STABLE_CONFIRM_MS))
        // One more inflated blip resets the stable clock.
        val blip = DrawerSizingLockPolicy.observe(settle, 800, 2_480L)
        assertEquals(0L, blip.stableSinceMs)
        assertFalse(DrawerSizingLockPolicy.shouldRelease(blip, 800, 2_560L))

        // Grace expiry is the safety valve for a genuinely new, larger viewport (rotation).
        assertTrue(DrawerSizingLockPolicy.shouldRelease(dismissed, 854, 2_000L + DrawerSizingLockPolicy.RELEASE_GRACE_MS))
        // ...but still never before dismissal.
        assertFalse(DrawerSizingLockPolicy.shouldRelease(lock, 854, 2_000L + DrawerSizingLockPolicy.RELEASE_GRACE_MS))
    }

    @Test fun searchEnterExitSequenceNeverInflatesTileSizesInEitherStatusBarMode() {
        // The policy is deliberately independent of the `status` ("Hidden Status Bar") pref:
        // the KYF31 inset frame can be transient for both states (ROM keeps the bar drawn even
        // when hidden), so the same settled viewport must win in both.
        for (hideStatusBar in listOf(false, true)) {
            var snapshot = DrawerSizingLockPolicy.lock(704)
            val used = ArrayList<Int>()

            // Enter Search: transient expanded viewport arrives while the dialog takes focus.
            used += DrawerSizingLockPolicy.viewport(snapshot, 800)
            assertEquals("hidden=$hideStatusBar enter frame", 704, used.last())

            // Query typed → banner visible → real smaller viewport (legitimate).
            used += DrawerSizingLockPolicy.viewport(snapshot, 672)
            assertEquals("hidden=$hideStatusBar banner viewport", 672, used.last())
            // The persistent banner shrink lowers the lock baseline after confirmation.
            snapshot = DrawerSizingLockPolicy.observe(snapshot, 672, 2_000L)
            snapshot = DrawerSizingLockPolicy.observe(snapshot, 672, 2_060L)
            assertEquals("hidden=$hideStatusBar banner baseline", 672, snapshot.baselinePx)

            // The dialog is still open: no focus blip / elapsed time may release the lock.
            assertFalse(DrawerSizingLockPolicy.shouldRelease(snapshot, 672, 2_500L))
            assertFalse(DrawerSizingLockPolicy.shouldRelease(snapshot, 704, 2_500L))

            // Exit: DrawerSearchScreen.dismiss() reports dismissal, then the close transition
            // delivers the inflated inset frame first (still clamped to the banner baseline).
            snapshot = DrawerSizingLockPolicy.onDismissed(snapshot, 3_000L)
            used += DrawerSizingLockPolicy.viewport(snapshot, 800)
            assertEquals("hidden=$hideStatusBar exit frame", 672, used.last())
            snapshot = DrawerSizingLockPolicy.observe(snapshot, 800, 3_200L)
            assertEquals(0L, snapshot.stableSinceMs)
            assertFalse(DrawerSizingLockPolicy.shouldRelease(snapshot, 800, 3_300L))
            assertFalse(DrawerSizingLockPolicy.shouldRelease(snapshot, 672, 3_300L))

            // After the hold the settled final viewport (same 672) starts the stable clock;
            // release only after the confirm window. Nothing changes on screen until then.
            used += DrawerSizingLockPolicy.viewport(snapshot, 672)
            snapshot = DrawerSizingLockPolicy.observe(snapshot, 672, 3_400L)
            assertEquals("hidden=$hideStatusBar settled viewport", 672, used.last())
            assertFalse(DrawerSizingLockPolicy.shouldRelease(snapshot, 672, 3_450L))
            assertTrue(DrawerSizingLockPolicy.shouldRelease(
                snapshot, 672, 3_400L + DrawerSizingLockPolicy.STABLE_CONFIRM_MS))
            snapshot = DrawerSizingLockPolicy.release()
            assertFalse(snapshot.locked)

            // No step after the lock was taken ever exceeds the settled/banner viewport.
            assertEquals(704, used.maxOrNull())
        }
    }

    // ------------------------------------------------------------------ source contract

    private fun source(relativeToMain: String): String {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (true) {
            for (candidate in listOf(
                File(dir, relativeToMain),
                File(dir, "app/$relativeToMain"),
                File(dir, "Main/$relativeToMain"),
                File(dir, "Main/app/$relativeToMain")
            )) {
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile ?: break
        }
        error("Cannot locate $relativeToMain from ${System.getProperty("user.dir")}")
    }

    private fun slice(src: String, from: String, to: String): String {
        val start = src.indexOf(from)
        assertTrue("missing source marker: $from", start >= 0)
        val end = src.indexOf(to, start + from.length)
        assertTrue("missing end marker '$to' after '$from'", end > start)
        return src.substring(start, end)
    }

    private val drawer: String get() = source("src/main/java/zes/grh/garaho/GarahoDrawerView.kt")
    private val screen: String get() = source("src/main/java/zes/grh/garaho/DrawerSearchScreen.kt")

    @Test fun drawerSizesEveryCellAndIconFromTheLockedSizingHeight() {
        val canvasStart = drawer.indexOf("private inner class DrawerCanvas")
        assertTrue("missing DrawerCanvas", canvasStart >= 0)
        val canvas = drawer.substring(canvasStart)
        assertTrue("canvas exposes the locked sizing height",
            canvas.contains("private fun sizingHeight(): Int {") &&
                canvas.contains("DrawerSizingLockPolicy.observe(sizingLock, height, SystemClock.uptimeMillis())") &&
                canvas.contains("return DrawerSizingLockPolicy.viewport(sizingLock, height)"))
        assertTrue("grid cell height uses the locked viewport, not raw layout height",
            canvas.contains("private fun gridCellHeight(): Float = (sizingHeight() - dp(6).toFloat() * (gridRows + 1)) / gridRows"))
        assertTrue("visible list rows use the locked viewport",
            canvas.contains("return max(1, sizingHeight() / rowH)"))
        assertFalse("gridCellHeight no longer derives from raw height",
            canvas.contains("gridCellHeight(): Float = (height -"))

        // Culling / empty state / focus guard must share the same viewport so a transient
        // taller canvas can neither paint oversized cells nor skip drawing the real ones.
        val guards = Regex("""sizingHeight\(\) <= 0|cellRect\.top >= sizingHeight\(\)|sizingHeight\(\) \* 0\.45f""")
        assertTrue("all canvas viewport checks use sizingHeight()", guards.findAll(canvas).count() >= 7)
        assertFalse("no raw cellRect cull against transient height remains",
            canvas.contains("cellRect.top >= height)"))

        // Shared Visuals relief / glass stamps are baked for the same locked cell size.
        val material = slice(drawer, "private fun prepareDrawerMaterial()", "// ---------- Open / close transitions")
        assertTrue("material stamp cell height uses the locked viewport",
            material.contains("canvasView.sizingViewportHeightPx() - pad * (gridRows + 1)"))
    }

    @Test fun searchOpenLocksBeforeDialogShowAndExitFreezesInsetPadding() {
        val open = slice(drawer, "private fun openFullTextSearchDialog()", "private fun ensureSelectedVisible()")
        val lockAt = open.indexOf("lockSizingForSearch()")
        val showAt = open.indexOf("DrawerSearchScreen(")
        assertTrue("search entry calls lockSizingForSearch()", lockAt >= 0)
        assertTrue("lock is taken before the dialog window is created/shown", showAt > lockAt)
        assertTrue("the page still ends with .show()", open.trimEnd().endsWith(").show()\n    }"))

        val inset = slice(drawer, "private fun applyInsetPadding()", "private fun lockSizingForSearch()")
        assertTrue("inset padding is frozen while the search sizing lock is active",
            inset.contains("if (sizingLock.locked) return"))
        assertTrue("the lock early-return comes before reading anything from the transient frame",
            inset.indexOf("if (sizingLock.locked) return") < inset.indexOf("statusBarLayoutInsetPx()"))

        val helpers = slice(drawer, "private fun lockSizingForSearch()", "fun syncChrome()")
        assertTrue("lock snapshots canvasView.height (settled pre-search viewport)",
            helpers.contains("sizingLock = DrawerSizingLockPolicy.lock(canvasView.height)"))
        assertTrue("release asks the policy", helpers.contains("DrawerSizingLockPolicy.shouldRelease(sizingLock, canvasView.height, now)"))
        assertTrue("release re-applies real insets after the lock is dropped",
            helpers.indexOf("sizingLock = DrawerSizingLockPolicy.release()") < helpers.indexOf("applyInsetPadding()"))
        assertFalse("release no longer depends on a focus blip (the bug that released the lock during Search)",
            helpers.contains("hasWindowFocus()"))

        val dismissed = slice(drawer, "private fun onSearchDialogDismissed()", "fun syncChrome()")
        assertTrue("only the dialog's dismissal report arms the post-dismiss settle window",
            dismissed.contains("DrawerSizingLockPolicy.onDismissed(sizingLock, SystemClock.uptimeMillis())"))
        assertTrue("dismissal restarts the settle poll", dismissed.contains("post(sizingLockPoll)"))
        assertTrue("search entry wires the dismissal callback to the drawer",
            open.contains("onDismissed = { onSearchDialogDismissed() }"))
        assertTrue("the page receives the explicit dismissal hook",
            screen.contains("private val onDismissed: () -> Unit = {}"))
        assertTrue("dismiss() reports the dismissal exactly once",
            screen.contains("if (!dismissedNotified) {") && screen.contains("runCatching { onDismissed() }"))

        assertTrue("window focus return still restarts the poll",
            drawer.contains("override fun onWindowFocusChanged(hasFocus: Boolean)") &&
                drawer.contains("if (hasFocus && sizingLock.locked)"))
        assertTrue("the poll cleans up on detach",
            slice(drawer, "override fun onDetachedFromWindow()", "override fun onSizeChanged(")
                .contains("removeCallbacks(sizingLockPoll)"))
    }

    @Test fun searchPageOnlyTouchesItsOwnDialogWindowAndResyncsHostInsetsOnDismiss() {
        // Entering/exiting Search must not rewrite the underlying Drawer/Home window flags.
        assertFalse("search page never adds flags to the host window",
            screen.contains("home.window.addFlags") || screen.contains("home.window?.addFlags"))
        assertFalse("search page never clears host window flags",
            screen.contains("home.window.clearFlags") || screen.contains("home.window?.clearFlags"))
        assertFalse("search page never rewrites host systemUiVisibility",
            screen.contains("home.window.decorView.systemUiVisibility =") ||
                screen.contains("home.window.decorView.setSystemUiVisibility"))
        assertFalse("search page never calls Home's bar re-apply", screen.contains("home.bars(") || screen.contains("applyBarsTo("))

        // All chrome goes through the page's own dialog window.
        assertTrue("status inset/soft-input/fullscreen chrome stays on this dialog window",
            screen.contains("window?.setSoftInputMode(") &&
                screen.contains("configureFullscreenWindow(surface)") &&
                screen.contains("PanelMotion.apply(this, home.p)"))

        val dismiss = slice(screen, "override fun dismiss()", "// ------------------------------------------------------------------ model")
        assertTrue("dismiss posts a host inset re-sync after the dialog window is gone",
            dismiss.contains("super.dismiss()") && dismiss.contains("decor.post { decor.requestApplyInsets() }"))
        assertTrue("the re-sync targets the host decor, not the dialog window",
            dismiss.indexOf("home.window?.decorView") >= 0)
        assertTrue("IME is still hidden before dismiss on the close path",
            screen.contains("imm?.hideSoftInputFromWindow(input.windowToken, 0)") && screen.contains("dismiss()"))
        assertTrue("dismissal callback is notified before the host inset re-sync posts",
            dismiss.indexOf("runCatching { onDismissed() }") < dismiss.indexOf("decor.post { decor.requestApplyInsets() }"))
    }
}
