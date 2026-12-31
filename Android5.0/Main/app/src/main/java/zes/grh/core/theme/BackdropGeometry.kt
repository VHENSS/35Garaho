package zes.grh.core.theme

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure crop/downsample arithmetic shared by the wallpaper backdrop and the blur pipeline.
 *
 * The first KYF31 attempt assumed the 54 px top band had to be painted by a full-window
 * window background. The actual defect is the framework `fitsSystemWindows` content inset
 * (see `Home.clearSystemWindowFits`): once content starts at y=0, Board is 480x758 on both
 * Home and Drawer. These helpers keep the centre-crop and the <=180 px StackBlur downsample
 * identical between Settings/ControlCenter and the App Drawer so their blur quality cannot
 * drift apart.
 */
internal object BackdropGeometry {
    /**
     * Source rect (l,t,r,b) that fills a dstW x dstH viewport without distortion (CENTER_CROP).
     */
    fun centerCropSource(srcW: Int, srcH: Int, dstW: Int, dstH: Int): FloatArray {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) return floatArrayOf(0f, 0f, 0f, 0f)
        val scale = max(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        val cropW = dstW / scale
        val cropH = dstH / scale
        val left = (srcW - cropW) * 0.5f
        val top = (srcH - cropH) * 0.5f
        return floatArrayOf(left, top, left + cropW, top + cropH)
    }

    /**
     * Shared blur downsample (Internal UI + App Drawer): longest side <= maxSide, aspect
     * preserved, each side at least 32 px. Used by `BackdropBlurCache`.
     */
    fun downsampleSize(viewportW: Int, viewportH: Int, maxSide: Int): IntArray {
        if (viewportW <= 0 || viewportH <= 0 || maxSide <= 0) return intArrayOf(32, 32)
        val scale = min(1f, maxSide.toFloat() / max(viewportW, viewportH))
        val w = (viewportW * scale).roundToInt().coerceIn(32, maxSide)
        val h = (viewportH * scale).roundToInt().coerceIn(32, maxSide)
        return intArrayOf(w, h)
    }
}
