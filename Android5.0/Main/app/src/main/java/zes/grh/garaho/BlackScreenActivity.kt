package zes.grh.garaho

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import zes.grh.core.systembars.SystemBarsHelper

/**
 * Pure-black standby screen for the Home-top Hangup action (no extra permission).
 * Window brightness is dimmed to 0.01f, system bars are hidden and FLAG_KEEP_SCREEN_ON is
 * intentionally NOT set so the device still follows the normal system sleep timeout.
 * Any physical key (and a touch) dismisses; the waking key's DOWN is consumed here and Home
 * applies a fresh-press barrier so its UP/repeat can never trigger an unintended action.
 */
class BlackScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        zes.grh.core.systembars.OrientationPolicyHelper.apply(
            this,
            getSharedPreferences("desktop", MODE_PRIVATE)
        )
        val black = View(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(black, FrameLayout.LayoutParams(-1, -1))
        })
        runCatching {
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
            window.attributes = window.attributes.apply { screenBrightness = 0.01f }
            SystemBarsHelper.apply(window, SystemBarsHelper.edgeToEdgeSpec(
                lightIcons = false,
                statusBarColor = Color.BLACK,
                navigationBarColor = Color.BLACK,
                hideStatusBars = true,
                hideNavigationBars = true,
                cutoutShortEdges = false,
                excludeHiddenBarsFromFitInsets = false
            ))
        }
    }

    private fun wake() {
        if (isFinishing || isDestroyed) return
        // Consume this waking gesture on Home too: the barrier stops the key UP / repeat
        // from activating a launcher item after the black screen closes.
        getSharedPreferences("desktop", MODE_PRIVATE).edit()
            .putLong("garaho.blackscreen.wakeAt", SystemClock.uptimeMillis()).apply()
        setResult(RESULT_OK)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) wake()
        return true
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) wake()
        return true
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() = wake()

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        wake()
    }
}
