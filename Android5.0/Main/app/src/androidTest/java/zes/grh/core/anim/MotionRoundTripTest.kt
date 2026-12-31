package zes.grh.core.anim

import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import zes.grh.ui.launcher.Home

/** Opt in on an unlocked test device with animations enabled using -e exerciseExternal true.
 * Opens the system settings activity without modifying it or replacing the default launcher.
 */
@RunWith(AndroidJUnit4::class)
class MotionRoundTripTest {
    private val runner = InstrumentationRegistry.getInstrumentation()

    private fun awaitStage(home: Home, stage: Stage, ready: () -> Boolean = { true }) {
        val deadline = SystemClock.uptimeMillis() + 10000
        do {
            var reached = false
            runner.runOnMainSync {
                reached = ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(home) == stage && ready()
            }
            if (reached) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        var reason = ""
        runner.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            val current = monitor.getLifecycleStageOf(home)
            val names = monitor.getActivitiesInStage(Stage.RESUMED).map { "${it.javaClass.simpleName}#${it.taskId}" }
            reason = "Home#${home.taskId} $current, resumed=$names, focus=${home.hasWindowFocus()}, " +
                "return=${home.motion.hasReturn}, transition=${home.motion.isTransitioning}"
        }
        fail("Timed out awaiting $stage ($reason)")
    }

    @Test fun allPresetsSurviveExternalActivityAndExplicitHome() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("exerciseExternal") == "true")
        val context = runner.targetContext
        // Both entries must use the same caller and HOME category. On API 21 an app
        // launch and the shell's HOME launch can live in two different tasks.
        fun launchHome() {
            val cmd = "am start -W -a ${Intent.ACTION_MAIN} -c ${Intent.CATEGORY_HOME} -n ${context.packageName}/${Home::class.java.name}"
            val result = ParcelFileDescriptor.AutoCloseInputStream(runner.uiAutomation.executeShellCommand(cmd))
                .bufferedReader().use { it.readText() }
            assertFalse(result, result.contains("Error:"))
        }
        launchHome()
        lateinit var home: Home
        runner.runOnMainSync {
            home = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<Home>().single()
        }
        val before = home.p.all
        val keys = listOf(Fx.ALL_OFF, "motion.openEnabled", "motion.closeEnabled",
            "motion.openStyle", "motion.closeStyle", "motion.duration", "motion.closeDuration", "motion.maskDurationMs",
            "motion.customCurve", SettingsRepository.SHOW_ICON_OPEN)
        val motion = home.motion
        var openingFrames = 0
        var closingFrames = 0
        var returning = false
        val frames = ViewTreeObserver.OnDrawListener {
            if (home.hasWindowFocus() && motion.isTransitioning) {
                if (returning) closingFrames++ else if (motion.isOpening) openingFrames++
            }
        }
        try {
            awaitStage(home, Stage.RESUMED) {
                home.hasWindowFocus() && home.board.width > 0 && home.model.layout.spans.isNotEmpty()
            }
            runner.runOnMainSync { home.board.viewTreeObserver.addOnDrawListener(frames) }
            val full = InstrumentationRegistry.getArguments().getString("fullMotion") == "true"
            val offsets = if (full) MotionStyle.ordered.indices else 3..3
            for (offset in offsets) for (open in MotionStyle.ordered) {
                val close = MotionStyle.fromId((open.id + offset) % MotionStyle.ordered.size)
                val alternate = (open.id + offset / 2) % 2 == 0
                var count = 0
                runner.runOnMainSync {
                    home.p.edit().putBoolean(Fx.ALL_OFF, false).putBoolean("motion.openEnabled", true)
                        .putBoolean("motion.closeEnabled", true).putString("motion.openStyle", open.name)
                        .putString("motion.closeStyle", close.name).putBoolean("motion.customCurve", alternate)
                        .putInt("motion.duration", if (alternate) 540 else 760)
                        .putInt("motion.maskDurationMs", intArrayOf(0, 220, 1000)[(open.id + offset) % 3])
                        .putBoolean(SettingsRepository.SHOW_ICON_OPEN, (open.id + offset / 4) % 2 != 0).apply()
                    val board = home.board
                    val span = home.model.layout.spans.first { item ->
                        val r = board.visibleRect(item.tile.id)
                        r != null && r.centerX() in 0f..board.width.toFloat() && r.centerY() in 0f..board.height.toFloat()
                    }
                    val id = span.tile.id
                    val rect = requireNotNull(board.visibleRect(id))
                    count = (board.parent as ViewGroup).childCount
                    returning = false
                    openingFrames = 0
                    closingFrames = 0
                    home.launchIntentAnimated(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), rect, id)
                    assertTrue(motion.isOpening)
                }
                awaitStage(home, Stage.STOPPED)
                runner.runOnMainSync { returning = true }
                launchHome()
                awaitStage(home, Stage.RESUMED) { home.hasWindowFocus() && !motion.hasReturn && !motion.isTransitioning }
                runner.runOnMainSync {
                    assertEquals(count, (home.board.parent as ViewGroup).childCount)
                    assertEquals(View.VISIBLE, home.board.visibility)
                    assertEquals(1f, home.board.alpha, 0f)
                }
                runner.sendStatus(0, Bundle().apply {
                    putString("stream", "\n$open ($openingFrames) → $close ($closingFrames)\n")
                })
                assertTrue("no visible opening frames $open", openingFrames > 1)
                assertTrue("no visible return frames $close", closingFrames > 1)
            }
        } finally {
            runner.runOnMainSync {
                val tree = home.board.viewTreeObserver
                if (tree.isAlive) tree.removeOnDrawListener(frames)
                val edit = home.p.edit()
                for (key in keys) when (val value = before[key]) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    null -> edit.remove(key)
                }
                edit.apply()
                home.finish()
            }
        }
    }
}
