package zes.grh.garaho

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import zes.grh.core.keypad.GarahoKey
import zes.grh.core.theme.FontManager
import kotlin.math.roundToInt

/**
 * Hide-UI Live Full-Screen Preview Controller.
 * Temporarily hides settings/dialogs to reveal the real live Home or Drawer:
 * - Always opens directly focused on the explicit [initialTarget] clicked in Settings
 * - Left / Right adjust ONLY the active parameter (accelerating on repeat)
 * - Up / Down (or LT "切项") cycle sibling parameters in the same group
 * - Numeric keys type exact value directly (e.g. "7", "2" -> 72)
 * - OK ("保存") commits all group changes and returns to Settings
 * - RB ("取消") / Back reverts all changes atomically and returns to Settings
 * - RT ("重置") resets modified parameters in-place without leaving preview
 * - LB ("隐藏浮标") / * toggles top parameter badge visibility
 * - Blocks dialing, app launches, long-presses, and normal navigation while active
 */
class LivePreviewOverlay(
    private val activity: Activity,
    private val container: ViewGroup,
    private val items: List<PreviewParam>,
    private val initialTarget: LivePreviewTarget,
    private val accentColor: Int,
    private val onRollbackSession: (() -> Unit)? = null,
    private val onFinished: (committed: Boolean, returnToCaller: Boolean) -> Unit
) {
    data class PreviewParam(
        val target: LivePreviewTarget,
        val label: String,
        val unit: String,
        val min: Int,
        val max: Int,
        val step: Int = 1,
        val get: () -> Int,
        val set: (Int) -> Unit
    )

    private val d = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * d).roundToInt()

    private val session = LivePreviewSession(items, initialTarget, onRollbackSession)
    private var showBadge = true
    private var overlayView: FrameLayout? = null
    private var badgeTv: TextView? = null

    val isActive: Boolean get() = overlayView != null
    val activeTarget: LivePreviewTarget? get() = session.activeTarget

    fun start() {
        if (items.isEmpty() || overlayView != null) return
        val host = FrameLayout(activity)
        val badge = TextView(activity).apply {
            textSize = 12f
            typeface = Typeface.create(FontManager.current ?: Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(ColorUtils.setAlphaComponent(0xFF0F172A.toInt(), 205))
                setStroke(dp(1), ColorUtils.setAlphaComponent(accentColor, 220))
            }
        }
        // Top-docked translucent parameter bar: safely below the status bar, far away from
        // the bottom OEM/custom softkey bar. Never covers or clips the live Home preview.
        val prefs = activity.getSharedPreferences("desktop", Activity.MODE_PRIVATE)
        val statusInset = if (prefs.getBoolean("status", false)) 0 else runCatching {
            zes.grh.core.keypad.OemSoftkeyBridge.systemStatusBarHeightPx(activity)
        }.getOrDefault(0)
        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = statusInset + dp(8)
            leftMargin = dp(10); rightMargin = dp(10)
        }
        badge.maxWidth = (activity.resources.displayMetrics.widthPixels - dp(20)).coerceAtLeast(dp(80))
        badge.maxLines = 2
        badge.ellipsize = android.text.TextUtils.TruncateAt.END
        host.addView(badge, lp)
        container.addView(host, ViewGroup.LayoutParams(-1, -1))
        overlayView = host
        badgeTv = badge
        refreshBadge()
    }

    fun handleRepeatStep(key: GarahoKey, repeatCount: Int): Boolean {
        if (!isActive) return false
        when (key) {
            GarahoKey.DPAD_LEFT -> {
                session.stepActive(-1, repeatCount)
                refreshBadge()
                return true
            }
            GarahoKey.DPAD_RIGHT -> {
                session.stepActive(1, repeatCount)
                refreshBadge()
                return true
            }
            GarahoKey.DPAD_UP -> {
                session.switchTarget(-1)
                refreshBadge()
                return true
            }
            GarahoKey.DPAD_DOWN -> {
                session.switchTarget(1)
                refreshBadge()
                return true
            }
            else -> return true
        }
    }

    fun handleShortPress(key: GarahoKey): Boolean {
        if (!isActive) return false
        return when {
            key == GarahoKey.OK -> {
                finish(commit = true)
                true
            }
            // Explicit Cancel softkey (RB): ALWAYS cancel and roll back immediately.
            key == GarahoKey.SOFT_RIGHT_BOTTOM -> {
                finish(commit = false)
                true
            }
            key == GarahoKey.BACK -> {
                if (session.backspaceDigit()) {
                    refreshBadge()
                } else {
                    finish(commit = false)
                }
                true
            }
            // RT ("重置"): reset modified values in-place back to pre-session state without exiting.
            key == GarahoKey.SOFT_RIGHT_TOP -> {
                session.resetAll()
                refreshBadge()
                true
            }
            // LT ("切项"): cycle to next sibling parameter in the group.
            key == GarahoKey.SOFT_LEFT_TOP -> {
                session.switchTarget(1)
                refreshBadge()
                true
            }
            // LB ("隐藏浮标") / *: toggle top parameter badge visibility.
            key == GarahoKey.STAR || key == GarahoKey.SOFT_LEFT_BOTTOM -> {
                showBadge = !showBadge
                badgeTv?.visibility = if (showBadge) View.VISIBLE else View.GONE
                true
            }
            key.isDigit -> {
                session.appendDigit(key.digitValue)
                refreshBadge()
                true
            }
            else -> true // Block all dialing/launching while previewing!
        }
    }

    fun finish(commit: Boolean, returnToCaller: Boolean = true) {
        if (overlayView == null) return
        session.finish(commit)
        overlayView?.let { container.removeView(it) }
        overlayView = null
        badgeTv = null
        onFinished(commit, returnToCaller)
    }

    private fun refreshBadge() {
        val item = session.activeParam ?: return
        // Concise: parameter name : live value only (no verbose hints / group spam).
        badgeTv?.text = "${item.label}: ${item.get()}${item.unit}"
    }
}
