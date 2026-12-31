package zes.grh.ui.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import zes.grh.R
import zes.grh.core.grid.Board
import zes.grh.core.theme.FontManager
import zes.grh.ui.settings.SettingsHistory
import kotlin.math.min

/** A scaled, live viewport leaves both selection edges and actions in sight. */
internal class SpacePicker(
    private val home: Home, private val board: Board, private val hosts: View,
    private val finish: () -> Unit
) : FrameLayout(home), ViewTreeObserver.OnPreDrawListener {
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (d * v + .5f).toInt()
    private val frame = RectF()
    private val candidate = RectF()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val inverse = Matrix()
    private var valid: Boolean? = null
    private val grid = "${home.model.layout.cols} × ${home.model.layout.rows}"
    private val hint = TextView(home).apply {
        typeface = FontManager.current
        gravity = Gravity.CENTER
        textSize = 14f
        setTextColor(home.ink)
        setBackgroundColor(home.visuals.surface)
        setPadding(dp(12),dp(6),dp(12),dp(6))
    }
    private fun action(label: Int) = Button(home,null,android.R.attr.borderlessButtonStyle).apply {
        typeface = FontManager.current
        isAllCaps = false
        setText(label)
        setTextColor(home.ink)
    }
    private val confirm = action(R.string.board_set_space_home)
    private val actions = LinearLayout(home).apply {
        setBackgroundColor(home.visuals.surface)
        gravity = Gravity.CENTER
        addView(action(R.string.z_cancel).apply { setOnClickListener { finish() } })
        addView(confirm)
    }
    init {
        setWillNotDraw(false)
        addView(hint,LayoutParams(-1,-2,Gravity.TOP))
        addView(actions,LayoutParams(-1,-2,Gravity.BOTTOM))
        confirm.setOnClickListener {
            if (board.spaceHomeBounds(candidate)) {
                SettingsHistory.recordCurrent(home)
                if (board.setSpaceHome()) {
                    finish()
                    home.toast(R.string.board_space_home_saved)
                }
            } else home.toast(R.string.board_space_home_invalid)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        board.choosingHome = true
        viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onDetachedFromWindow() {
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
        board.choosingHome = false
        board.scaleX = 1f
        board.scaleY = 1f
        board.translationY = 0f
        hosts.scaleX = 1f
        hosts.scaleY = 1f
        hosts.translationY = 0f
        super.onDetachedFromWindow()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed,l,t,r,b)
        val factor = min(.94f,(height - actions.height - hint.height - dp(24)).toFloat() /
            height.coerceAtLeast(1)).coerceAtLeast(.3f)
        board.scaleX = factor
        board.scaleY = factor
        board.translationY = (hint.height - actions.height) * .5f
        hosts.scaleX = factor
        hosts.scaleY = factor
        hosts.translationY = board.translationY
    }

    override fun onPreDraw(): Boolean {
        val ok = board.spaceHomeBounds(candidate)
        board.matrix.mapRect(candidate)
        if (ok != valid) {
            valid = ok
            confirm.isEnabled = ok
            confirm.alpha = if (ok) 1f else .38f
            hint.text = grid + "    " + home.getString(if(ok) R.string.board_space_home_hint else R.string.board_space_home_invalid)
            invalidate()
        }
        if (candidate != frame) { frame.set(candidate); invalidate() }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        stroke.strokeWidth = 4f*d
        stroke.color = Color.WHITE
        canvas.drawRect(frame,stroke)
        stroke.strokeWidth = 2f*d
        stroke.color = if (valid==true) home.accent else 0xffc85a5a.toInt()
        canvas.drawRect(frame,stroke)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (board.matrix.invert(inverse)) {
            val copy = MotionEvent.obtain(event)
            try { copy.transform(inverse); board.dispatchTouchEvent(copy) }
            finally { copy.recycle() }
        }
        return true
    }
}
