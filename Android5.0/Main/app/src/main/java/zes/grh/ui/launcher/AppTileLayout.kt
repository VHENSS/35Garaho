package zes.grh.ui.launcher

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import org.json.JSONObject
import zes.grh.core.theme.Visuals
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fully customizable per-size layout specification for rectangular software app tiles
 * (`2×1`, `4×2`, `1×2`, `2×4`). Uses the same integer grid + hundredth fine-offset model
 * as the clock editor (`16×8` for horizontal tiles, `8×16` for vertical tiles).
 */
class RectTileSpec(
    val key: String,
    val cols: Int,
    val rows: Int,
    val gx: Int,
    val gy: Int,
    var iconVisible: Boolean,
    var iconX: Int,
    var iconY: Int,
    var iconFineX: Int,
    var iconFineY: Int,
    var iconSize: Int,
    var iconOpacity: Int,
    var labelVisible: Boolean,
    var labelX: Int,
    var labelY: Int,
    var labelFineX: Int,
    var labelFineY: Int,
    var labelDir: Int,
    var labelAlign: Int,
    var labelWeight: Int,
    var labelSize: Int,
    var labelWidth: Int,
    var labelMaxLines: Int,
    var labelLeading: Int,
    var labelOpacity: Int
) {
    fun copy(): RectTileSpec = RectTileSpec(
        key, cols, rows, gx, gy,
        iconVisible, iconX, iconY, iconFineX, iconFineY, iconSize, iconOpacity,
        labelVisible, labelX, labelY, labelFineX, labelFineY, labelDir, labelAlign,
        labelWeight, labelSize, labelWidth, labelMaxLines, labelLeading, labelOpacity
    )

    fun resetToDefault() {
        val d = defaultFor(key)
        iconVisible = d.iconVisible
        iconX = d.iconX; iconY = d.iconY
        iconFineX = d.iconFineX; iconFineY = d.iconFineY
        iconSize = d.iconSize; iconOpacity = d.iconOpacity
        labelVisible = d.labelVisible
        labelX = d.labelX; labelY = d.labelY
        labelFineX = d.labelFineX; labelFineY = d.labelFineY
        labelDir = d.labelDir; labelAlign = d.labelAlign
        labelWeight = d.labelWeight; labelSize = d.labelSize
        labelWidth = d.labelWidth; labelMaxLines = d.labelMaxLines
        labelLeading = d.labelLeading; labelOpacity = d.labelOpacity
    }

    fun toJsonString(): String = JSONObject()
        .put("iv", iconVisible)
        .put("ix", iconX.coerceIn(0, gx))
        .put("iy", iconY.coerceIn(0, gy))
        .put("ifx", iconFineX.coerceIn(-100, 100))
        .put("ify", iconFineY.coerceIn(-100, 100))
        .put("is", iconSize.coerceIn(15, 120))
        .put("io", iconOpacity.coerceIn(0, 100))
        .put("lv", labelVisible)
        .put("lx", labelX.coerceIn(0, gx))
        .put("ly", labelY.coerceIn(0, gy))
        .put("lfx", labelFineX.coerceIn(-100, 100))
        .put("lfy", labelFineY.coerceIn(-100, 100))
        .put("ld", labelDir.coerceIn(0, 1))
        .put("la", labelAlign.coerceIn(0, 2))
        .put("lw", labelWeight.coerceIn(0, 4))
        .put("ls", labelSize.coerceIn(8, 60))
        .put("lwl", labelWidth.coerceIn(1, max(gx, gy)))
        .put("lml", labelMaxLines.coerceIn(1, 6))
        .put("ll", labelLeading.coerceIn(60, 220))
        .put("lo", labelOpacity.coerceIn(0, 100))
        .toString()

    fun save(prefs: SharedPreferences) {
        prefs.edit().putString(prefKey(key), toJsonString()).apply()
    }

    companion object {
        val SIZES = listOf("2x1", "4x2", "1x2", "2x4")
        val LABELS = listOf("2 × 1", "4 × 2", "1 × 2", "2 × 4")

        fun prefKey(sizeKey: String) = "tile.layout.$sizeKey"

        fun sizeKeyFor(w: Int, h: Int): String? = when {
            w == 2 && h == 1 -> "2x1"
            w == 4 && h == 2 -> "4x2"
            w == 1 && h == 2 -> "1x2"
            w == 2 && h == 4 -> "2x4"
            else -> null
        }

        fun defaultFor(sizeKey: String): RectTileSpec = when (sizeKey) {
            "2x1" -> RectTileSpec(
                key = "2x1", cols = 2, rows = 1, gx = 16, gy = 8,
                iconVisible = true, iconX = 3, iconY = 4, iconFineX = 0, iconFineY = 0, iconSize = 56, iconOpacity = 100,
                labelVisible = true, labelX = 6, labelY = 4, labelFineX = 0, labelFineY = 0,
                labelDir = 0, labelAlign = 0, labelWeight = 2, labelSize = 27, labelWidth = 9, labelMaxLines = 1, labelLeading = 115, labelOpacity = 100
            )
            "4x2" -> RectTileSpec(
                key = "4x2", cols = 4, rows = 2, gx = 16, gy = 8,
                iconVisible = true, iconX = 3, iconY = 4, iconFineX = 0, iconFineY = 0, iconSize = 52, iconOpacity = 100,
                labelVisible = true, labelX = 6, labelY = 4, labelFineX = 0, labelFineY = 0,
                labelDir = 0, labelAlign = 0, labelWeight = 2, labelSize = 22, labelWidth = 9, labelMaxLines = 2, labelLeading = 118, labelOpacity = 100
            )
            "1x2" -> RectTileSpec(
                key = "1x2", cols = 1, rows = 2, gx = 8, gy = 16,
                iconVisible = true, iconX = 4, iconY = 3, iconFineX = 0, iconFineY = 0, iconSize = 62, iconOpacity = 100,
                labelVisible = true, labelX = 4, labelY = 10, labelFineX = 0, labelFineY = 0,
                labelDir = 1, labelAlign = 1, labelWeight = 2, labelSize = 24, labelWidth = 9, labelMaxLines = 6, labelLeading = 116, labelOpacity = 100
            )
            else -> RectTileSpec(
                key = "2x4", cols = 2, rows = 4, gx = 8, gy = 16,
                iconVisible = true, iconX = 4, iconY = 4, iconFineX = 0, iconFineY = 0, iconSize = 52, iconOpacity = 100,
                labelVisible = true, labelX = 4, labelY = 10, labelFineX = 0, labelFineY = 0,
                labelDir = 1, labelAlign = 1, labelWeight = 2, labelSize = 20, labelWidth = 9, labelMaxLines = 6, labelLeading = 118, labelOpacity = 100
            )
        }

        fun load(prefs: SharedPreferences, sizeKey: String): RectTileSpec {
            val base = defaultFor(sizeKey)
            val raw = prefs.getString(prefKey(sizeKey), null) ?: return base
            return parse(sizeKey, raw) ?: base
        }

        fun parse(sizeKey: String, raw: String): RectTileSpec? = runCatching {
            val base = defaultFor(sizeKey)
            if (raw.isBlank()) return base
            val o = JSONObject(raw)
            val maxSpan = max(base.gx, base.gy)
            RectTileSpec(
                key = base.key, cols = base.cols, rows = base.rows, gx = base.gx, gy = base.gy,
                iconVisible = o.optBoolean("iv", base.iconVisible),
                iconX = o.optInt("ix", base.iconX).coerceIn(0, base.gx),
                iconY = o.optInt("iy", base.iconY).coerceIn(0, base.gy),
                iconFineX = o.optInt("ifx", base.iconFineX).coerceIn(-100, 100),
                iconFineY = o.optInt("ify", base.iconFineY).coerceIn(-100, 100),
                iconSize = o.optInt("is", base.iconSize).coerceIn(15, 120),
                iconOpacity = o.optInt("io", base.iconOpacity).coerceIn(0, 100),
                labelVisible = o.optBoolean("lv", base.labelVisible),
                labelX = o.optInt("lx", base.labelX).coerceIn(0, base.gx),
                labelY = o.optInt("ly", base.labelY).coerceIn(0, base.gy),
                labelFineX = o.optInt("lfx", base.labelFineX).coerceIn(-100, 100),
                labelFineY = o.optInt("lfy", base.labelFineY).coerceIn(-100, 100),
                labelDir = o.optInt("ld", base.labelDir).coerceIn(0, 1),
                labelAlign = o.optInt("la", base.labelAlign).coerceIn(0, 2),
                labelWeight = o.optInt("lw", base.labelWeight).coerceIn(0, 4),
                labelSize = o.optInt("ls", base.labelSize).coerceIn(8, 60),
                labelWidth = o.optInt("lwl", base.labelWidth).coerceIn(1, maxSpan),
                labelMaxLines = o.optInt("lml", base.labelMaxLines).coerceIn(1, 6),
                labelLeading = o.optInt("ll", base.labelLeading).coerceIn(60, 220),
                labelOpacity = o.optInt("lo", base.labelOpacity).coerceIn(0, 100)
            )
        }.getOrNull()

        /** Strict validation used by Backup decode before accepting imported JSON. */
        fun validateJson(sizeKey: String, raw: String) {
            require(raw.length <= 2048)
            if (raw.isEmpty()) return
            val o = JSONObject(raw)
            val d = defaultFor(sizeKey)
            val maxSpan = max(d.gx, d.gy)
            fun bool(k: String) { if (o.has(k)) require(o.get(k) is Boolean) }
            fun num(k: String, r: IntRange) {
                if (o.has(k)) {
                    val v = o.get(k)
                    require(v is Int && v in r)
                }
            }
            bool("iv"); bool("lv")
            num("ix", 0..d.gx); num("iy", 0..d.gy)
            num("ifx", -100..100); num("ify", -100..100)
            num("is", 15..120); num("io", 0..100)
            num("lx", 0..d.gx); num("ly", 0..d.gy)
            num("lfx", -100..100); num("lfy", -100..100)
            num("ld", 0..1); num("la", 0..2); num("lw", 0..4)
            num("ls", 8..60); num("lwl", 1..maxSpan); num("lml", 1..6)
            num("ll", 60..220); num("lo", 0..100)
        }
    }
}

/**
 * Zero-allocation renderer & bounds measurer shared by the desktop [Home.paintTile]
 * and the visual [zes.grh.ui.settings.AppTileEditor].
 */
internal class RectTilePainter {
    val iconBounds = RectF()
    val labelBounds = RectF()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val lineStarts = IntArray(6)

    /** Tile labels are custom Canvas text; let the caller pin the exact regional text locale. */
    fun setTextLocale(locale: java.util.Locale) {
        if (textPaint.textLocale != locale) textPaint.textLocale = locale
    }
    private val lineEnds = IntArray(6)
    private val lineEllipsis = BooleanArray(6)
    private var lineCount = 0
    private var vertCount = 0
    private var vertEllipsis = false
    private var cachedBase: Typeface? = null
    private val weightFaces = arrayOfNulls<Typeface>(5)

    private fun typefaceFor(base: Typeface, weightIndex: Int): Typeface {
        val wIdx = weightIndex.coerceIn(0, 4)
        if (cachedBase !== base) {
            cachedBase = base
            for (i in weightFaces.indices) weightFaces[i] = null
        }
        weightFaces[wIdx]?.let { return it }
        val built = if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(base, WEIGHT_VALUES[wIdx], false)
        } else {
            Typeface.create(base, if (wIdx >= 3) Typeface.BOLD else Typeface.NORMAL)
        }
        weightFaces[wIdx] = built
        return built
    }

    /** Compute the exact custom icon rectangle for launch/return animation anchoring. */
    fun measureIcon(spec: RectTileSpec, tile: RectF, out: RectF) {
        val ux = tile.width() / spec.gx
        val uy = tile.height() / spec.gy
        val minor = min(tile.width(), tile.height())
        val cx = tile.left + ux * (spec.iconX + spec.iconFineX / 100f)
        val cy = tile.top + uy * (spec.iconY + spec.iconFineY / 100f)
        val side = (minor * spec.iconSize / 100f).coerceIn(1f, minor * 1.2f)
        out.set(cx - side * 0.5f, cy - side * 0.5f, cx + side * 0.5f, cy + side * 0.5f)
    }

    /** Measure both icon and label bounds into [iconBounds] and [labelBounds] without allocations. */
    fun measure(spec: RectTileSpec, tile: RectF, label: String, baseFace: Typeface) {
        measureIcon(spec, tile, iconBounds)
        val ux = tile.width() / spec.gx
        val uy = tile.height() / spec.gy
        val minor = min(tile.width(), tile.height())
        val lx = tile.left + ux * (spec.labelX + spec.labelFineX / 100f)
        val ly = tile.top + uy * (spec.labelY + spec.labelFineY / 100f)
        textPaint.typeface = typefaceFor(baseFace, spec.labelWeight)
        textPaint.textSize = (minor * spec.labelSize / 100f).coerceAtLeast(1f)
        val ascent = textPaint.ascent()
        val descent = textPaint.descent()
        val charH = (descent - ascent).coerceAtLeast(1f)
        val stepY = charH * (spec.labelLeading / 100f)

        lineCount = 0
        vertCount = 0
        vertEllipsis = false

        if (label.isEmpty()) {
            labelBounds.set(lx - charH * 0.5f, ly - charH * 0.5f, lx + charH * 0.5f, ly + charH * 0.5f)
            return
        }

        if (spec.labelDir == 1) {
            // Vertical column of code points.
            val maxH = (spec.labelWidth.coerceIn(1, spec.gy) * uy).coerceAtLeast(charH)
            val totalChars = label.codePointCount(0, label.length)
            val fit = max(1, ((maxH - charH) / stepY.coerceAtLeast(1f)).toInt() + 1)
            vertCount = min(totalChars, fit)
            vertEllipsis = vertCount < totalChars
            var maxW = textPaint.measureText("…")
            var idx = 0
            for (i in 0 until vertCount) {
                val end = idx + Character.charCount(label.codePointAt(idx))
                val cw = textPaint.measureText(label, idx, end)
                if (cw > maxW) maxW = cw
                idx = end
            }
            val totalH = charH + (vertCount - 1) * stepY
            val left = when (spec.labelAlign) {
                0 -> lx
                2 -> lx - maxW
                else -> lx - maxW * 0.5f
            }
            labelBounds.set(left, ly - totalH * 0.5f, left + maxW, ly + totalH * 0.5f)
            return
        }

        // Horizontal (1..6 wrapped lines with ellipsis on last line if overflowing).
        val maxW = (spec.labelWidth.coerceIn(1, spec.gx) * ux).coerceAtLeast(charH)
        val ellW = textPaint.measureText("…")
        val maxLines = spec.labelMaxLines.coerceIn(1, 6)
        var pos = 0
        var widest = 0f
        while (pos < label.length && lineCount < maxLines) {
            while (pos < label.length && label[pos] == ' ' && lineCount > 0) pos++
            if (pos >= label.length) break
            val isLast = lineCount == maxLines - 1
            val taken = textPaint.breakText(label, pos, label.length, true, maxW, null).coerceAtLeast(1)
            var end = (pos + taken).coerceAtMost(label.length)
            if (end < label.length && end > pos && Character.isHighSurrogate(label[end - 1])) end--
            var ell = false
            if (isLast && end < label.length) {
                val room = max(0f, maxW - ellW)
                val shrunk = textPaint.breakText(label, pos, label.length, true, room, null)
                end = (pos + shrunk).coerceAtMost(label.length)
                if (end > pos && Character.isHighSurrogate(label[end - 1])) end--
                ell = true
            }
            lineStarts[lineCount] = pos
            lineEnds[lineCount] = end
            lineEllipsis[lineCount] = ell
            val lw = textPaint.measureText(label, pos, end) + if (ell) ellW else 0f
            if (lw > widest) widest = lw
            lineCount++
            pos = end
        }
        if (lineCount == 0) widest = charH
        val totalH = charH + (max(1, lineCount) - 1) * stepY
        val left = when (spec.labelAlign) {
            0 -> lx
            2 -> lx - widest
            else -> lx - widest * 0.5f
        }
        labelBounds.set(left, ly - totalH * 0.5f, left + widest, ly + totalH * 0.5f)
    }

    /**
     * Render icon and label directly onto [c] with zero allocations.
     *
     * [shadow] applies the subtle Auto-over-wallpaper readability shadow to the label only
     * (paint-only; label measurement/wrapping is unchanged). Default false = existing look.
     */
    fun draw(
        c: Canvas,
        spec: RectTileSpec,
        tile: RectF,
        icon: Bitmap?,
        label: String,
        ink: Int,
        baseFace: Typeface,
        showLabel: Boolean,
        visuals: Visuals? = null,
        tileIconAlpha: Float = 1f,
        shadow: Boolean = false
    ) {
        measure(spec, tile, label, baseFace)

        // 1. Icon
        val combinedIconAlpha = (spec.iconOpacity / 100f) * tileIconAlpha.coerceIn(0f, 1f)
        if (spec.iconVisible && icon != null && !icon.isRecycled && combinedIconAlpha > 0.005f) {
            if (combinedIconAlpha >= 0.995f) {
                visuals?.drawIconShadow(c, icon, iconBounds)
                bitmapPaint.alpha = 255
                c.drawBitmap(icon, null, iconBounds, bitmapPaint)
            } else {
                val pad = max(iconBounds.width(), iconBounds.height()) * 0.25f
                val alphaByte = (combinedIconAlpha * 255f).roundToInt().coerceIn(0, 255)
                val layer = c.saveLayerAlpha(
                    iconBounds.left - pad, iconBounds.top - pad,
                    iconBounds.right + pad, iconBounds.bottom + pad, alphaByte
                )
                visuals?.drawIconShadow(c, icon, iconBounds)
                bitmapPaint.alpha = 255
                c.drawBitmap(icon, null, iconBounds, bitmapPaint)
                c.restoreToCount(layer)
            }
        }

        // 2. Label
        if (!showLabel || !spec.labelVisible || label.isEmpty() || spec.labelOpacity <= 0) {
            textPaint.clearShadowLayer()
            return
        }
        textPaint.color = ink
        textPaint.alpha = (spec.labelOpacity * 255 / 100).coerceIn(0, 255)
        if (shadow) {
            val d = c.density
            textPaint.setShadowLayer(
                zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_RADIUS_DP * d,
                0f,
                zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_DY_DP * d,
                zes.grh.core.theme.TextColorPolicy.AUTO_SHADOW_COLOR
            )
        } else {
            textPaint.clearShadowLayer()
        }
        val ascent = textPaint.ascent()
        val descent = textPaint.descent()
        val charH = (descent - ascent).coerceAtLeast(1f)
        val stepY = charH * (spec.labelLeading / 100f)

        if (spec.labelDir == 1) {
            textPaint.textAlign = Paint.Align.CENTER
            val cx = labelBounds.centerX()
            var y = labelBounds.top - ascent
            var idx = 0
            for (i in 0 until vertCount) {
                val end = idx + Character.charCount(label.codePointAt(idx))
                if (i == vertCount - 1 && vertEllipsis) {
                    c.drawText("…", cx, y, textPaint)
                } else {
                    c.drawText(label, idx, end, cx, y, textPaint)
                }
                idx = end
                y += stepY
            }
            textPaint.clearShadowLayer()
            return
        }

        textPaint.textAlign = when (spec.labelAlign) {
            0 -> Paint.Align.LEFT
            2 -> Paint.Align.RIGHT
            else -> Paint.Align.CENTER
        }
        val ux = tile.width() / spec.gx
        val anchorX = tile.left + ux * (spec.labelX + spec.labelFineX / 100f)
        var y = labelBounds.top - ascent
        for (i in 0 until lineCount) {
            val s = lineStarts[i]
            val e = lineEnds[i]
            if (!lineEllipsis[i]) {
                c.drawText(label, s, e, anchorX, y, textPaint)
            } else {
                val mainW = textPaint.measureText(label, s, e)
                val ellW = textPaint.measureText("…")
                val totalW = mainW + ellW
                val startX = when (spec.labelAlign) {
                    0 -> anchorX
                    2 -> anchorX - totalW
                    else -> anchorX - totalW * 0.5f
                }
                textPaint.textAlign = Paint.Align.LEFT
                if (e > s) c.drawText(label, s, e, startX, y, textPaint)
                c.drawText("…", startX + mainW, y, textPaint)
                textPaint.textAlign = when (spec.labelAlign) {
                    0 -> Paint.Align.LEFT
                    2 -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
            }
            y += stepY
        }
        textPaint.clearShadowLayer()
    }

    companion object {
        private val WEIGHT_VALUES = intArrayOf(200, 300, 400, 500, 700)
    }
}
