package zes.grh.core.anim

import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import zes.grh.ui.launcher.Home
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MotionStabilityTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    private fun collect(v: View, result: MutableList<View>) {
        result.add(v)
        if (v is ViewGroup && v !is Spinner) for (i in 0 until v.childCount) collect(v.getChildAt(i), result)
    }

    @Test fun switchStylesAndFlagsRepeatedlyAndVerifyOverlayLifecycle() {
        val context = runner.targetContext
        val prefs = context.getSharedPreferences("test.motion.stress", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val home = runner.startActivitySync(
            Intent(context, Home::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as Home
        val original = home.p.all
        val touched = listOf("motion.drawerLayeredAnimEnabled", "drawerAnimation", "motion.entrance", "motion.unlock", Fx.ALL_OFF, "motion.openEnabled",
            "motion.closeEnabled", "motion.closeStyle", "motion.maskDurationMs", "motion.duration", "motion.closeDuration",
            SettingsRepository.SHOW_ICON_OPEN)
        lateinit var root: FrameLayout
        lateinit var host: LinearLayout
        lateinit var scroll: ScrollView
        lateinit var target: View
        lateinit var motion: Motion
        try {
            runner.runOnMainSync {
                root = FrameLayout(home)
                host = LinearLayout(home).apply { orientation = LinearLayout.VERTICAL }
                scroll = ScrollView(home).apply { addView(host) }
                target = View(home)
                root.addView(target, -1, -1)
                root.addView(scroll, -1, -1)
                home.findViewById<ViewGroup>(android.R.id.content).addView(root, -1, -1)
                motion = Motion(home, prefs, root, target)
                motion.resume()
            }
            runner.waitForIdleSync()
            repeat(3) { pass ->
                runner.runOnMainSync {
                    host.removeAllViews()
                    MotionDialog(home, prefs).show(host)
                }
                runner.waitForIdleSync()
                val nodes = mutableListOf<View>()
                runner.runOnMainSync { collect(host, nodes) }
                val switches = nodes.filterIsInstance<CheckBox>()
                val styles = nodes.filterIsInstance<Spinner>()
                val sliders = nodes.filterIsInstance<SeekBar>()
                assertEquals(12,switches.size)
                if (pass == 0) {
                    val graph = nodes.single { it.javaClass.simpleName == "CurveView" }
                    runner.runOnMainSync {
                        val pad = (16 * graph.resources.displayMetrics.density + .5f).toInt()
                        val down = SystemClock.uptimeMillis()
                        fun touch(action: Int, x: Float, y: Float) {
                            val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                                pad + x * (graph.width - 2 * pad), graph.height - pad - y / 1.3f * (graph.height - 2 * pad), 0)
                            try { assertTrue(graph.dispatchTouchEvent(e)) } finally { e.recycle() }
                        }
                        // Begin on the actual default style handle, then move it through both extremes.
                        touch(MotionEvent.ACTION_DOWN, .24f, .82f)
                        for (i in 0..16) touch(MotionEvent.ACTION_MOVE, i / 16f, i / 16f * 1.3f)
                        touch(MotionEvent.ACTION_UP, .38f, .64f)
                    }
                    runner.waitForIdleSync()
                    val edited = MotionSpec(prefs)
                    assertTrue(edited.customCurve)
                    assertEquals(.38f, edited.points[0], .002f)
                    assertEquals(.64f, edited.points[1], .002f)
                    assertEquals(.30f, edited.points[2], .002f)
                    assertEquals(1f, edited.points[3], .002f)
                }
                val iconOpenToggle = switches.single { it.text == home.getString(zes.grh.R.string.motion_show_icon_on_open_mask) }
                val iconCloseToggle = switches.single { it.text == home.getString(zes.grh.R.string.motion_show_icon_on_close_mask) }
                assertTrue(switches.none { it.text == home.getString(zes.grh.R.string.motion_open_mask_enabled) ||
                    it.text == home.getString(zes.grh.R.string.motion_close_mask_enabled) })
                runner.runOnMainSync {
                    iconOpenToggle.performClick()
                    assertEquals(iconOpenToggle.isChecked,prefs.getBoolean(SettingsRepository.SHOW_ICON_OPEN,true))
                    iconOpenToggle.performClick()
                    iconCloseToggle.performClick()
                    assertEquals(iconCloseToggle.isChecked,prefs.getBoolean(SettingsRepository.SHOW_ICON_CLOSE,true))
                    iconCloseToggle.performClick()
                }
                assertEquals(5, styles.size)
                assertTrue("stepless 0..1000ms mask duration slider present", sliders.any { it.max == 1000 })
                for (i in 0 until 10) {
                    runner.runOnMainSync {
                        switches.forEach { box -> box.performClick(); box.performClick() }
                        for (s in styles) if (s.isEnabled) s.setSelection((pass + i) % s.count)
                        scroll.fullScroll(if (i % 2 == 0) View.FOCUS_DOWN else View.FOCUS_UP)
                    }
                    runner.waitForIdleSync()
                }
                assertTrue(prefs.contains("motion.openEnabled"))
                assertTrue(prefs.getBoolean("motion.closeEnabled", false))
                assertTrue(prefs.getBoolean("motion.openMaskEnabled", false))
                assertTrue(prefs.getBoolean("motion.closeMaskEnabled", false))
                assertEquals(MotionStyle.fromId((pass + 9) % MotionStyle.ordered.size).name, prefs.getString("motion.openStyle", null))
                assertEquals(MotionStyle.fromId((pass + 9) % MotionStyle.ordered.size).name, prefs.getString("motion.closeStyle", null))
            }
            val frame = RectF(20f, 20f, 160f, 160f)
            val icon = RectF(42f, 42f, 118f, 118f)
            val count = root.childCount
            assertTrue(root.width > 0)
            prefs.edit().putBoolean(Fx.ALL_OFF, false).apply()

            // Every preset must retain both layers despite stale per-direction mask flags.
            for (openMask in listOf(false, true)) for (flags in 0..3) for (openStyle in MotionStyle.ordered) {
                val closeStyle = MotionStyle.fromId((openStyle.id + 2) % MotionStyle.ordered.size)
                val latch = CountDownLatch(1)
                val openOn = flags and 1 != 0
                val closeOn = flags and 2 != 0
                var calls = 0
                runner.runOnMainSync {
                    prefs.edit().putBoolean("motion.openEnabled", openOn)
                        .putBoolean("motion.closeEnabled", closeOn)
                        .putBoolean("motion.openMaskEnabled", openMask)
                        .putBoolean("motion.closeMaskEnabled", !openMask)
                        .putInt("motion.maskDurationMs", if (openStyle == MotionStyle.TRADITIONAL) 0 else 140)
                        .putInt("motion.maskColor", 0xFF1C1F24.toInt())
                        .putBoolean("motion.keepConstantCornerRadius", openMask)
                        .putInt("motion.duration", 110)
                        .putString("motion.openStyle", openStyle.name)
                        .putString("motion.closeStyle", closeStyle.name).apply()
                    motion.open(frame, icon, "tile") { calls++; latch.countDown() }
                    if (!openOn) {
                        assertEquals(1, calls)
                        assertEquals("no overlay/mask when openEnabled=false", count, root.childCount)
                    } else {
                        assertTrue("motion active openMask=$openMask style=$openStyle", motion.isOpening)
                        val expectedLayers = count + 2
                        assertEquals("strict layer separation openMask=$openMask style=$openStyle", expectedLayers, root.childCount)
                        if (openStyle == MotionStyle.CENTER_SCALE || openStyle == MotionStyle.VERTICAL_SLIDE) {
                            assertTrue("never scales desktop up", target.scaleX <= 1.001f)
                            assertEquals("never scales root", 1f, root.scaleX, .001f)
                        }
                        motion.open(frame, icon, "tile") { calls++ }
                    }
                }
                assertTrue("openMask=$openMask style=$openStyle flags=$flags", latch.await(3, TimeUnit.SECONDS))
                runner.runOnMainSync {
                    assertEquals(1, calls)
                    assertEquals(closeOn, motion.hasReturn)
                    motion.pause()
                    motion.stop()
                    assertEquals("all overlay layers detached on stop", count, root.childCount)
                    motion.resume()
                    motion.stopAllAnimations()
                    assertFalse(motion.isOpening)
                    assertEquals(count, root.childCount)
                    assertEquals(1f, target.scaleX, .001f)
                    assertEquals(1f, target.alpha, .001f)
                    assertEquals(1f, root.scaleX, .001f)
                    assertEquals(0f, root.translationY, .001f)
                }
            }

            // Long maskDurationMs (950 ms) NEVER stalls launching the app.
            val fastLatch = CountDownLatch(1)
            val startNs = System.nanoTime()
            runner.runOnMainSync {
                prefs.edit().putBoolean("motion.openEnabled", true)
                    .putBoolean("motion.closeEnabled", true)
                    .putBoolean("motion.openMaskEnabled", true)
                    .putBoolean("motion.closeMaskEnabled", true)
                    .putInt("motion.maskDurationMs", 950)
                    .putInt("motion.duration", 120)
                    .putString("motion.openStyle", MotionStyle.CENTER_SCALE.name)
                    .putString("motion.closeStyle", MotionStyle.CENTER_SCALE.name).apply()
                motion.open(frame, icon, "tile") { fastLatch.countDown() }
            }
            assertTrue("launch not blocked by long maskDurationMs", fastLatch.await(600, TimeUnit.MILLISECONDS))
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            assertTrue("launch triggered promptly (${elapsedMs}ms < 550ms) despite 950ms mask", elapsedMs < 550L)

            // Independent parallel close completion when maskDurationMs > closeDurationMs.
            val returnDone = CountDownLatch(1)
            runner.runOnMainSync {
                prefs.edit().putInt("motion.maskDurationMs", 220).putInt("motion.duration", 110).putInt("motion.closeDuration", 110).apply()
                motion.pause()
                motion.stop()
                motion.resume { returnDone.countDown() }
            }
            assertTrue("independent parallel close completes cleanly", returnDone.await(2, TimeUnit.SECONDS))
            runner.runOnMainSync {
                assertEquals("both maskLayer & motionLayer detached after parallel close", count, root.childCount)
            }

            // Regression test: MODERN close plays smoothly, keeps hasReturn==true during RETURNING
            // (immune to trailing HOME onNewIntent), and cleans up all layers cleanly!
            for (closeMask in listOf(true, false)) {
                val mOpen = CountDownLatch(1)
                val mClose = CountDownLatch(1)
                var hasReturnMidClose = false
                runner.runOnMainSync {
                    prefs.edit().putBoolean("motion.openEnabled", true)
                        .putBoolean("motion.closeEnabled", true)
                        .putBoolean("motion.openMaskEnabled", closeMask)
                        .putBoolean("motion.closeMaskEnabled", closeMask)
                        .putInt("motion.maskDurationMs", 160)
                        .putInt("motion.duration", 140)
                        .putString("motion.openStyle", MotionStyle.MODERN.name)
                        .putString("motion.closeStyle", MotionStyle.MODERN.name).apply()
                    motion.open(frame, icon, "tile") { mOpen.countDown() }
                }
                assertTrue("MODERN open completes closeMask=$closeMask", mOpen.await(3, TimeUnit.SECONDS))
                runner.runOnMainSync {
                    motion.pause()
                    motion.stop()
                    motion.resume { mClose.countDown() }
                    hasReturnMidClose = motion.hasReturn
                    val expectedLayers = count + 2
                    assertEquals("MODERN close attaches strict layers closeMask=$closeMask", expectedLayers, root.childCount)
                }
                assertTrue("hasReturn stays true during RETURNING (trailing HOME safe)", hasReturnMidClose)
                assertTrue("MODERN close completes closeMask=$closeMask", mClose.await(3, TimeUnit.SECONDS))
                runner.runOnMainSync {
                    assertEquals("MODERN close cleans up all layers closeMask=$closeMask", count, root.childCount)
                }
            }

            // Anti-truncation & anti-black-screen test: CENTER_SCALE / VERTICAL_SLIDE Close MUST keep
            // maskLayer attached for the full closeDurationMs even when maskDurationMs = 0!
            for (style in listOf(MotionStyle.CENTER_SCALE,MotionStyle.VERTICAL_SLIDE)) for (ms in listOf(0, 1000)) {
                val done=CountDownLatch(1)
                runner.runOnMainSync {
                    prefs.edit().putBoolean("motion.openEnabled",false)
                        .putBoolean("motion.closeEnabled",true)
                        .putString("motion.closeStyle",style.name).putInt("motion.maskDurationMs",ms)
                        .putInt("motion.duration",260).apply()
                    motion.open(RectF(),RectF()) {}
                    motion.pause()
                    motion.stop()
                    motion.resume { done.countDown() }
                    assertTrue(motion.isTransitioning)
                    assertTrue(motion.hasReturn)
                    assertEquals("page sheet keeps maskLayer+motionLayer attached ($style $ms)", count + 2, root.childCount)
                    root.requestLayout()
                }
                Thread.sleep(100)
                runner.runOnMainSync {
                    if (motion.isReturning) {
                        assertEquals("maskLayer NOT prematurely detached mid-close ($style $ms)", count + 2, root.childCount)
                    }
                }
                assertTrue("no anchor $style $ms",done.await(3, TimeUnit.SECONDS))
                runner.runOnMainSync { assertEquals(count,root.childCount) }
            }
            for (dimOn in listOf(false, true)) {
                runner.runOnMainSync {
                    home.p.edit().putBoolean("motion.drawerLayeredAnimEnabled", dimOn).apply()
                    home.drawer()
                }
                runner.waitForIdleSync()
                Thread.sleep(380)
                runner.runOnMainSync {
                    assertTrue("drawer opened dimOn=$dimOn", home.isDrawerOpen())
                    home.dismissDrawerForReturn()
                    assertFalse("drawer dismissed for return dimOn=$dimOn", home.isDrawerOpen())
                    assertEquals("board restored VISIBLE dimOn=$dimOn", View.VISIBLE, home.board.visibility)
                    assertEquals("board alpha restored dimOn=$dimOn", 1f, home.board.alpha, 0.001f)
                    assertEquals("board scaleX restored dimOn=$dimOn", 1f, home.board.scaleX, 0.001f)
                    assertEquals("board scaleY restored dimOn=$dimOn", 1f, home.board.scaleY, 0.001f)
                }
            }
            // Close before the posted drawer opening callback can run, including all-off.
            for (style in 0..3) {
                var countBefore = 0
                runner.runOnMainSync {
                    val parent = home.board.parent as ViewGroup
                    countBefore = parent.childCount
                    home.p.edit().putBoolean(Fx.ALL_OFF, style % 2 == 0).putInt("drawerAnimation", style)
                        .putBoolean("motion.drawerLayeredAnimEnabled", true).apply()
                    home.drawer()
                    home.dismissDrawerForReturn()
                }
                runner.waitForIdleSync()
                runner.runOnMainSync {
                    assertEquals(countBefore, (home.board.parent as ViewGroup).childCount)
                    assertEquals(View.VISIBLE, home.board.visibility)
                }
            }
            verifyLiveTileHandoff(home)
            verifyDrawerPersistenceAndIconFollow(home)
            for (style in 0..2) {
                runner.runOnMainSync {
                    home.p.edit().putBoolean("motion.unlock", true).putInt("motion.entrance", style).apply()
                    home.motion.scrubLockEntrance(.6f)
                    home.motion.cancelLockEntrance()
                    home.motion.scrubLockEntrance(.8f)
                    home.motion.commitLockUnlock()
                }
                SystemClock.sleep(420)
                runner.runOnMainSync {
                    assertEquals(View.VISIBLE, home.board.visibility)
                    assertEquals(1f, home.board.alpha, 0f)
                    assertFalse(home.motion.isTransitioning)
                }
            }
        } finally {
            runner.runOnMainSync {
                val edit = home.p.edit()
                for (key in touched) when (val value = original[key]) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is String -> edit.putString(key, value)
                    null -> edit.remove(key)
                }
                edit.apply()
                motion.destroy()
                (root.parent as? ViewGroup)?.removeView(root)
                home.finish()
            }
            prefs.edit().clear().commit()
        }
    }
    // The board draws its own tiles. Check the real slot while the top layer detaches,
    // alongside the scene tests using synthetic bitmaps.
    private fun verifyLiveTileHandoff(home: Home) {
        for (style in MotionStyle.ordered.filter { it.followsIcon }) {
            val done = CountDownLatch(1)
            var restoredAtDetach = false
            runner.runOnMainSync {
                val board = home.board
                val parent = board.parent as ViewGroup
                val span = home.model.layout.spans.first { item ->
                    val r = board.visibleRect(item.tile.id)
                    r != null && r.left >= 0f && r.top >= 0f && r.right <= board.width && r.bottom <= board.height
                }
                val id = span.tile.id
                val bounds = requireNotNull(board.visibleRect(id))
                val snap = requireNotNull(home.renderTileSnapshot(id, bounds))
                assertTrue(snap.width in 2..768 && snap.height in 2..768)
                val motion = home.motion
                home.p.edit().putBoolean(Fx.ALL_OFF, false)
                    .putBoolean("motion.openEnabled", false).putBoolean("motion.closeEnabled", true)
                    .putString("motion.closeStyle", style.name).putBoolean(SettingsRepository.SHOW_ICON_OPEN, false)
                    .putInt("motion.maskDurationMs", if (style.id % 2 == 0) 0 else 400)
                    .putInt("motion.duration", 220).apply()
                val count = parent.childCount
                motion.open(bounds, bounds, id) {}
                motion.pause()
                motion.stop()
                motion.resume { done.countDown() }
                assertEquals("two layers $style", count + 2, parent.childCount)
                assertEquals("snapshot owns slot $style", 0f, motion.tileAlpha(id), 0f)
                parent.getChildAt(count + 1).addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = Unit
                    override fun onViewDetachedFromWindow(v: View) {
                        restoredAtDetach = motion.tileAlpha(id) == 1f && motion.tileIconAlpha(id) == 1f &&
                            board.visibility == View.VISIBLE && board.alpha == 1f && board.hasTile(id)
                        v.removeOnAttachStateChangeListener(this)
                    }
                })
                parent.requestLayout()
            }
            assertTrue("live return $style", done.await(3, TimeUnit.SECONDS))
            assertTrue("restored before detach $style", restoredAtDetach)
        }
    }

    private fun verifyDrawerPersistenceAndIconFollow(home: Home) {
        runner.runOnMainSync {
            home.p.edit().putBoolean(Fx.ALL_OFF, false)
                .putBoolean("motion.openEnabled", true)
                .putBoolean("motion.closeEnabled", true)
                .putString("motion.openStyle", MotionStyle.FLIPPING_TILE_PRO.name)
                .putString("motion.closeStyle", MotionStyle.FLIPPING_TILE_PRO.name)
                .putInt("motion.duration", 140)
                .putInt("motion.closeDuration", 140)
                .putBoolean("motion.drawerLayeredAnimEnabled", true).apply()
            home.drawer()
        }
        runner.waitForIdleSync()
        SystemClock.sleep(360)

        var targetId = ""
        var targetPkg = ""
        val rect = RectF()
        var pageView: View? = null
        runner.runOnMainSync {
            assertTrue("drawer opened", home.isDrawerOpen())
            val firstApp = home.model.installed.values.firstOrNull { it.id !in home.model.hidden }
            if (firstApp != null) {
                val resolved = home.resolveDrawerReturnTarget(null, null, firstApp.id, firstApp.component.packageName, rect)
                if (resolved != null) {
                    targetId = resolved.tileId
                    targetPkg = firstApp.component.packageName
                    pageView = resolved.pageView
                }
            }
        }
        if (targetId.isEmpty() || pageView == null) {
            runner.runOnMainSync { home.dismissDrawerForReturn() }
            return
        }

        // 1. Launching from App Drawer MUST keep the Drawer open, then Back return stays in Drawer with icon-following!
        val openDone = CountDownLatch(1)
        val backDone = CountDownLatch(1)
        var drawerTileRestoredBeforeDetach = false
        runner.runOnMainSync {
            val motion = home.motion
            motion.open(rect, rect, targetId, pageView!!, null, targetPkg) { openDone.countDown() }
            assertTrue("drawer stays open during app launch", home.isDrawerOpen())
        }
        assertTrue("drawer app launch completes", openDone.await(3, TimeUnit.SECONDS))
        runner.runOnMainSync {
            assertTrue("drawer still open after launch handoff", home.isDrawerOpen())
            val motion = home.motion
            val parent = home.board.parent as ViewGroup
            motion.pause()
            motion.stop()
            val count = parent.childCount
            motion.resume(blocked = false, returningToHome = false) { backDone.countDown() }
            assertTrue("Back return keeps App Drawer open", home.isDrawerOpen())
            assertEquals("drawer close attaches overlay layers", count + 2, parent.childCount)
            assertEquals("drawer icon-following hides resting Drawer tile", 0f, motion.tileAlpha(targetId), 0f)
            parent.getChildAt(count + 1).addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    drawerTileRestoredBeforeDetach = motion.tileAlpha(targetId) == 1f &&
                        motion.tileIconAlpha(targetId) == 1f &&
                        home.isDrawerOpen()
                    v.removeOnAttachStateChangeListener(this)
                }
            })
            parent.requestLayout()
        }
        assertTrue("Back return to Drawer completes", backDone.await(3, TimeUnit.SECONDS))
        assertTrue("Drawer tile restored before overlay detach", drawerTileRestoredBeforeDetach)

        // 2. Back return when returning app is absent from current Drawer page falls back cleanly to CENTER_SCALE over Drawer.
        val fallbackDone = CountDownLatch(1)
        runner.runOnMainSync {
            val motion = home.motion
            motion.rememberLaunched("com.absent.app/.Main", "com.absent.app", fromDrawer = true)
            motion.pause()
            motion.stop()
            motion.resume(blocked = false, returningToHome = false) { fallbackDone.countDown() }
            assertTrue("absent-item Back return still keeps Drawer open", home.isDrawerOpen())
            (home.board.parent as ViewGroup).requestLayout()
        }
        assertTrue("absent-item Drawer fallback completes", fallbackDone.await(3, TimeUnit.SECONDS))
        runner.runOnMainSync { assertTrue("Drawer remains open after fallback", home.isDrawerOpen()) }

        // 3. Home return (returningToHome = true) deterministically closes the Drawer and restores bright Desktop.
        val homeDone = CountDownLatch(1)
        runner.runOnMainSync {
            val motion = home.motion
            motion.rememberLaunched(targetId, targetPkg, fromDrawer = true)
            motion.pause()
            motion.stop()
            motion.resume(blocked = false, returningToHome = true) { homeDone.countDown() }
            assertFalse("Home return closes App Drawer", home.isDrawerOpen())
            assertEquals("Home return restores bright board", View.VISIBLE, home.board.visibility)
            (home.board.parent as ViewGroup).requestLayout()
        }
        assertTrue("Home return completes cleanly", homeDone.await(3, TimeUnit.SECONDS))
        runner.runOnMainSync {
            assertFalse("Drawer stays closed after Home return", home.isDrawerOpen())
            assertEquals(View.VISIBLE, home.board.visibility)
            assertEquals(1f, home.board.alpha, 0.001f)
        }
    }
}
