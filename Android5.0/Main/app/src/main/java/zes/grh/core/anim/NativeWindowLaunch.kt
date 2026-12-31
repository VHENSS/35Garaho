package zes.grh.core.anim

import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.View

/** WindowManager owns the target window throughout. No bitmap, surface or overlay is created. */
internal object NativeWindowLaunch {
    data class Area(val x: Int, val y: Int, val width: Int, val height: Int)
    data class Origin(val area: Area, val reveal: Boolean)

    // All inputs are decor-local pixels. Invalid or off-screen icons use a centered origin.
    fun origin(style: NativeOpenStyle, sdk: Int, w: Int, h: Int, icon: Area?): Origin? {
        if (style == NativeOpenStyle.SYSTEM || style == NativeOpenStyle.SLIDE || w < 2 || h < 2) return null
        val effective = style.supported(sdk)
        val center = Area(w / 3, h / 3, w - 2 * (w / 3), h - 2 * (h / 3))
        if (effective == NativeOpenStyle.CENTER) return Origin(center, false)
        if (effective == NativeOpenStyle.BOTTOM) {
            val height = (h / 12).coerceAtLeast(2)
            return if (sdk >= 23) Origin(Area(0, h - height, w, height), true)
                else Origin(center.copy(y = h - center.height), false)
        }
        if (icon == null) return Origin(center, false)
        val left = icon.x.coerceIn(0, w)
        val top = icon.y.coerceIn(0, h)
        val width = (icon.x + icon.width).coerceAtMost(w) - left
        val height = (icon.y + icon.height).coerceAtMost(h) - top
        if (width < 2 || height < 2) return Origin(center, false)
        return Origin(Area(left, top, width, height), effective == NativeOpenStyle.REVEAL)
    }

    fun options(decor: View, screenIcon: Rect?, style: NativeOpenStyle): Bundle? {
        if (!decor.isAttachedToWindow || style == NativeOpenStyle.SYSTEM) return null
        if (style == NativeOpenStyle.SLIDE) {
            // Request a rigid window translation, distinct from a clipping or scaling origin.
            return runCatching {
                ActivityOptions.makeCustomAnimation(decor.context, zes.grh.R.anim.panel_bottom_enter,
                    zes.grh.R.anim.anim_stay_260).toBundle()
            }.getOrNull()
        }
        val icon = screenIcon?.let {
            val offset = IntArray(2)
            decor.getLocationOnScreen(offset)
            Area(it.left - offset[0], it.top - offset[1], it.width(), it.height())
        }
        val origin = origin(style, Build.VERSION.SDK_INT, decor.width, decor.height, icon) ?: return null
        val (x, y, w, h) = origin.area
        return try {
            val options = if (Build.VERSION.SDK_INT >= 23 && origin.reveal) {
                ActivityOptions.makeClipRevealAnimation(decor, x, y, w, h)
            } else {
                ActivityOptions.makeScaleUpAnimation(decor, x, y, w, h)
            }
            options.toBundle()
        } catch (_: RuntimeException) {
            null // Some OEM implementations decline options. Keep the system default.
        }
    }
}
