package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regression for Bug 3 (F-03L API 27, Neumorphism): Home → App Drawer → BACK used to leave
 * every Home tile without its embossed shadow.
 *
 * Root cause: `Visuals` caches pre-rendered Neumorphism `Relief` (and Glass rim) stamps by
 * exact tile size AND corner family. The App Drawer borrows that shared cache with drawer
 * cell sizes and drawer-corner-baked stamps (`prepareDrawerMaterial()` →
 * `home.visuals.prepare(width, height, sizes, cornerPx)`). `Home.prepare()` deliberately
 * skips `visuals.prepare()` while `isDrawerOpen()`, but Android dispatches
 * `View.onDetachedFromWindow()` BEFORE `ViewGroup` clears the removed child's `mParent`, so
 * the old `if (!home.isFinishing) home.prepare()` inside `onDetachedFromWindow` was a no-op:
 * `garahoDrawer?.parent != null` was still true. Back / softkey closes never call `prepare()`
 * again (Hangup only worked because `performGlobalHomeReturn()` does), so the drawer stamp
 * family stayed in the cache. Home's plain `visuals.tile(c, r, pressed, ...)` calls pass
 * `cornerRadiusPx = null` and `Relief.fits()` rejects every drawer-baked stamp → no shadow.
 *
 * The fix restores after `removeView()` returns (parent cleared) and posts a fallback for
 * external detaches, gated by [DrawerMaterialRestorePolicy].
 */
class DrawerMaterialRestoreTest {

    @Test fun restoreGateRequiresDetachedLiveHome() {
        // Only Neumorphism (1) and Glass (2) draw pre-built relief / glass-rim stamp families;
        // Flat (0), Modern (4) and legacy Dynamic (3 -> normalized FLAT) never match a Relief.
        assertTrue("Neumorphism uses prepared stamps", DrawerMaterialRestorePolicy.usesPreparedStamps(1))
        assertTrue("Glass uses prepared stamps", DrawerMaterialRestorePolicy.usesPreparedStamps(2))
        assertFalse("Flat has no stamps", DrawerMaterialRestorePolicy.usesPreparedStamps(0))
        assertFalse("Modern has no stamps", DrawerMaterialRestorePolicy.usesPreparedStamps(4))
        assertFalse("legacy Dynamic normalizes to Flat", DrawerMaterialRestorePolicy.usesPreparedStamps(3))
        assertFalse("unknown theme normalizes to Flat", DrawerMaterialRestorePolicy.usesPreparedStamps(99))

        // While attached (or inside onDetachedFromWindow before ViewGroup clears mParent) the
        // drawer still owns the shared Visuals stamp family: Home.prepare() must stay a no-op.
        assertFalse("attached drawer", DrawerMaterialRestorePolicy.shouldRestore(false, false, true, 1))
        assertFalse("onDetachedFromWindow while still parented", DrawerMaterialRestorePolicy.shouldRestore(false, false, true, 1))

        // After removeView() returns (parent == null) — and on the posted fallback turn — the
        // desktop is allowed to rebuild its own relief family again (Neumorphism / Glass).
        assertTrue("Neumorphism detached, live Home", DrawerMaterialRestorePolicy.shouldRestore(false, false, false, 1))
        assertTrue("Glass detached, live Home", DrawerMaterialRestorePolicy.shouldRestore(false, false, false, 2))
        assertTrue("posted fallback after coordinator clears its reference", DrawerMaterialRestorePolicy.shouldRestore(false, false, false, 1))

        // Flat/Modern skip the restore so Hangup does not trigger an async backdrop rebind.
        assertFalse("Flat skips restore", DrawerMaterialRestorePolicy.shouldRestore(false, false, false, 0))
        assertFalse("Modern skips restore to avoid wallpaper flash", DrawerMaterialRestorePolicy.shouldRestore(false, false, false, 4))

        // A finishing/destroyed Home must never touch its Views; a re-opened drawer reclaims
        // the cache and the posted fallback must not overwrite the new drawer's stamps.
        assertFalse("finishing Home", DrawerMaterialRestorePolicy.shouldRestore(true, false, false, 1))
        assertFalse("destroyed Home", DrawerMaterialRestorePolicy.shouldRestore(false, true, false, 1))
        assertFalse("finishing + destroyed", DrawerMaterialRestorePolicy.shouldRestore(true, true, false, 1))
        assertFalse("another drawer attached before posted turn", DrawerMaterialRestorePolicy.shouldRestore(false, false, true, 1))
    }

    @Test fun backCloseRestoresAfterRemoveViewAndBeforeCallback() {
        val src = drawerSource()

        // onDetachedFromWindow is too early: ViewGroup.mParent is cleared after it returns.
        // The old synchronous home.prepare() must be gone; a posted fallback remains for
        // external detaches that bypass closeNow()/completeClose().
        val detach = slice(src, "override fun onDetachedFromWindow()", "override fun onSizeChanged(")
        assertTrue("detach posts the restore for external detaches",
            detach.contains("if (!home.isFinishing) home.window.decorView.post { restoreHomeMaterialAfterDetach() }"))
        assertFalse("no synchronous home.prepare() inside onDetachedFromWindow",
            detach.contains("if (!home.isFinishing) runCatching { home.prepare() }"))

        // Back key / softkey Back → handleShortPress → onClose() → closeGarahoDrawer() →
        // closeAnimated() → completeClose(): removeView() has cleared our parent by the time
        // completeClose() continues, so the desktop stamps are restored before the coordinator
        // finish callback re-syncs softkeys/visibility.
        val complete = slice(src, "private fun completeClose()", "private fun restoreHomeMaterialAfterDetach()")
        val rm = complete.indexOf("removeView(this)")
        val restore = complete.indexOf("restoreHomeMaterialAfterDetach()")
        val finish = complete.indexOf("finish?.invoke()")
        assertTrue("completeClose: removeView → restore → finish callback",
            rm >= 0 && restore > rm && finish > restore)

        // Hangup / Home / app-return force-close path.
        val now = slice(src, "fun closeNow()", "private fun completeClose()")
        val nowRemove = now.indexOf("removeView(this)")
        val nowRestore = now.indexOf("restoreHomeMaterialAfterDetach()")
        assertTrue("closeNow restores right after removeView", nowRemove >= 0 && nowRestore > nowRemove)

        // Both close animation modes funnel through completeClose().
        val animated = slice(src, "fun closeAnimated(", "fun cancelCloseForReopen()")
        assertTrue("animated close ends in completeClose()", animated.contains("withEndAction { completeClose() }"))
        assertTrue("instant close calls completeClose() directly", animated.contains("completeClose()"))

        // The helper is the single guarded call into Home.prepare().
        val helper = slice(src, "private fun restoreHomeMaterialAfterDetach()", "override fun onAttachedToWindow()")
        assertTrue("helper consults the pure restore gate with the live material theme",
            helper.contains("DrawerMaterialRestorePolicy.shouldRestore(home.isFinishing, home.isDestroyed, home.isDrawerOpen(), theme)"))
        assertTrue("helper reads the live visual.theme pref for the gate",
            helper.contains("val theme = home.p.getInt(\"visual.theme\", 0)"))
        assertTrue("helper re-runs Home.prepare()", helper.contains("runCatching { home.prepare() }"))
    }

    @Test fun sharedReliefFamilyIsWhyBackCloseLostTheShadows() {
        val home = read("zes/grh/ui/launcher/Home.kt")
        val coordinator = read("zes/grh/garaho/GarahoHomeCoordinator.kt")
        val drawer = drawerSource()
        val visuals = read("zes/grh/core/theme/Visuals.kt")
        val material = read("zes/grh/core/theme/Material.kt")

        // Home.prepare() only re-prepares the shared cache when no drawer owns it.
        assertTrue("Home.prepare guards the shared visuals.prepare on !isDrawerOpen()",
            home.contains("if(!isDrawerOpen()) visuals.prepare(board.width,board.height,board.sizes)"))
        assertTrue("Home.isDrawerOpen delegates to the coordinator",
            home.contains("fun isDrawerOpen():Boolean = garaho.isGarahoDrawerOpen()"))
        assertTrue("coordinator counts a drawer as open while its parent is still non-null",
            coordinator.contains("garahoDrawer != null && garahoDrawer?.parent != null"))

        // The drawer borrows that same cache with a drawer-corner family.
        assertTrue("drawer prepares drawer-sized, corner-baked stamps in the shared cache",
            drawer.contains("home.visuals.prepare(width, height, sizes, cornerPx)"))
        assertTrue("drawer tracks the prepared corner family", drawer.contains("preparedCornerPx = cornerPx"))
        assertTrue("Home's plain tile draws never pass a corner override",
            !home.contains("cornerRadiusPx") && home.contains("visuals.tile(c,r,pressed"))

        // Relief.fits rejects drawer-baked stamps for plain (null-corner) Home tile calls.
        assertTrue("Relief.fits: plain calls only accept the material-radius (null) family",
            material.contains("return if (cornerRadiusPx == null) this.cornerRadiusPx < 0f"))
        assertTrue("Relief.fits: corner-baked stamps only match that exact override",
            material.contains("else this.cornerRadiusPx >= 0f && abs(this.cornerRadiusPx - cornerRadiusPx) <= 0.01f"))

        // Visuals.prepare stores whichever family was requested last in the single shared list.
        assertTrue("the shared reliefs cache is overwritten by the last prepare()",
            visuals.contains("reliefs = stamps") && visuals.contains("preparedCorner = corner"))

        // Neumorphism tile shadows ARE the Relief stamp: a matching stamp returns before the
        // flat fill, and there is no Paint-shadow / hardware-layer fallback that could mask a
        // missing stamp match.
        val tile = slice(visuals, "fun tile(c: Canvas", "fun icon(component: ComponentName)")
        val reliefLoop = tile.indexOf("for (asset in reliefs)")
        val stampDraw = tile.indexOf("asset.draw(c, rect, pressed, dest, stamp)", reliefLoop)
        val afterReliefs = tile.indexOf("if (m.glass)", reliefLoop)
        val returnAfterMatch = tile.indexOf("return", stampDraw)
        assertTrue("tile draws matching Relief stamps", reliefLoop >= 0 && stampDraw > reliefLoop)
        assertTrue("a matched Relief returns before the flat fill; no match means no shadow",
            afterReliefs > reliefLoop && returnAfterMatch in (stampDraw + 1) until afterReliefs)
        assertFalse("Neumorphism shadows do not fall back to a software setShadowLayer",
            visuals.contains("setShadowLayer"))
        assertFalse("Relief stamps do not depend on a hardware layer", material.contains("setLayerType"))
    }

    @Test fun onlyHomeAndDrawerTouchTheSharedStampFamilySoOtherOverlayDismissalsStaySafe() {
        // Settings / Control Center / Weather / Music / dialog screens never call
        // Visuals.prepare(); they therefore cannot replace the Home Relief / glass-rim family.
        // Only the drawer borrows the cache (and now restores it on every detach), while the
        // guarded Home.prepare() path owns it otherwise. This covers the "Back / Hangup /
        // softkey from Settings/CC/Weather/Music keeps the shadows" half of the acceptance.
        val root = File(appRoot(), "src/main/java")
        val callers = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { f -> f.readLines().asSequence().map { f.name to it.trimStart() } }
            .filter { (_, line) ->
                !line.startsWith("//") && !line.startsWith("*") && line.contains("visuals.prepare(")
            }
            .map { it.first }
            .toSet()
        assertEquals(
            "only Home.prepare() and GarahoDrawerView.prepareDrawerMaterial() rebuild the shared stamp family",
            setOf("Home.kt", "GarahoDrawerView.kt"),
            callers
        )
    }

    private fun drawerSource(): String =
        read("zes/grh/garaho/GarahoDrawerView.kt")

    private fun read(rel: String): String = File(mainJavaDir(), rel).readText()

    private fun slice(src: String, from: String, to: String): String {
        val start = src.indexOf(from)
        assertTrue("missing marker: $from", start >= 0)
        val end = src.indexOf(to, start + from.length)
        assertTrue("missing end marker '$to' after '$from'", end > start)
        return src.substring(start, end)
    }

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
