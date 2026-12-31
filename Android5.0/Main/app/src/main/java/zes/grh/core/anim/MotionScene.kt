package zes.grh.core.anim

import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.animation.Interpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Zero-allocation Layer A (independent solid-color transition surface) + Layer B (independent
 * icon & tile motion) renderer, plus unlock tile entrance transforms.
 * All frame geometry is delegated cleanly to [MotionStrategies].
 */
internal class MotionScene {
    private val tile = RectF()
    private val iconBox = RectF()
    private val shadowFrame = RectF()
    private val iconFrame = RectF()
    private val clipPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val topEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint()
    private val camera = Camera()
    private val perspective = Matrix()
    // Fixed shader, scaled to the current density by the canvas, including miniature previews.
    init {
        topEdgePaint.shader = LinearGradient(
            0f, -1f, 0f, 0f, 0x00000000, 0x26000000, Shader.TileMode.CLAMP
        )
    }

    val ctx = MotionContext()
    val frame = MotionFrame()
    private var icon: Bitmap? = null
    private var tileSnapshot: Bitmap? = null

    var surface = 0xfff8f9fa.toInt()
    var tileSurface = 0xfff8f9fa.toInt()
    var accent = 0xff5482b8.toInt()
    var fromRadius = 0f
    var useDrawerMaskIcon = false

    val hasSource get() = !tile.isEmpty

    fun source(rect: RectF, iconRect: RectF, bitmap: Bitmap?, w: Float, h: Float) {
        if (w <= 0f || h <= 0f || rect.isEmpty) {
            clearSource()
            return
        }
        tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h)
        val glyph = if (iconRect.isEmpty) rect else iconRect
        iconBox.set(glyph.left / w, glyph.top / h, glyph.right / w, glyph.bottom / h)
        icon = bitmap?.takeUnless { it.isRecycled }
    }

    /** Refresh destination bounds on resume (e.g. after scrolling or orientation change). */
    fun updateDestination(rect: RectF, iconRect: RectF?, w: Float, h: Float, radius: Float) {
        if (w <= 0f || h <= 0f || rect.isEmpty) {
            tile.setEmpty()
            return
        }
        if (iconRect != null && !iconRect.isEmpty) {
            tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h)
            iconBox.set(iconRect.left / w, iconRect.top / h, iconRect.right / w, iconRect.bottom / h)
        } else {
            val oldW = tile.width()
            val oldH = tile.height()
            if (oldW > 0f && oldH > 0f && !iconBox.isEmpty) {
                val relL = (iconBox.left - tile.left) / oldW
                val relT = (iconBox.top - tile.top) / oldH
                val relR = (iconBox.right - tile.left) / oldW
                val relB = (iconBox.bottom - tile.top) / oldH
                tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h)
                iconBox.set(
                    tile.left + tile.width() * relL,
                    tile.top + tile.height() * relT,
                    tile.left + tile.width() * relR,
                    tile.top + tile.height() * relB
                )
            } else {
                tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h)
                iconBox.set(tile)
            }
        }
        fromRadius = min(radius, min(rect.width(), rect.height()) * 0.5f)
    }

    /** Clear tile/icon geometry bounds while keeping the icon bitmap intact. */
    fun clearBounds() {
        tile.setEmpty()
        iconBox.setEmpty()
    }

    fun clearSource() {
        tile.setEmpty()
        iconBox.setEmpty()
        icon = null
        tileSnapshot = null
    }

    fun release() {
        icon = null
        tileSnapshot = null
    }

    fun setIcon(bitmap: Bitmap?) {
        icon = bitmap?.takeUnless { it.isRecycled }
    }

    fun setTileSnapshot(bitmap: Bitmap?) {
        tileSnapshot = bitmap?.takeUnless { it.isRecycled }
    }

    fun tileCx(width: Int) = (if (tile.isEmpty) 0.5f else tile.centerX()) * width
    fun tileCy(height: Int) = (if (tile.isEmpty) 0.5f else tile.centerY()) * height

    /** Populate [frame] from the active open/close strategy without allocating. */
    fun evaluate(
        w: Float,
        h: Float,
        dp: Float,
        spec: MotionSpec,
        opening: Boolean,
        rawT: Float,
        easedP: Float,
        preview: Boolean = false
    ): MotionFrame {
        ctx.width = w
        ctx.height = h
        ctx.dp = dp
        ctx.tileRadius = fromRadius
        ctx.userRadius = spec.radius * dp
        ctx.maskIconPx = spec.maskIconSizeFor(useDrawerMaskIcon) * dp
        ctx.hasSourceTile = !tile.isEmpty
        if (ctx.hasSourceTile) {
            ctx.tileRect.set(tile.left * w, tile.top * h, tile.right * w, tile.bottom * h)
            if (iconBox.isEmpty) ctx.iconRect.set(ctx.tileRect)
            else ctx.iconRect.set(iconBox.left * w, iconBox.top * h, iconBox.right * w, iconBox.bottom * h)
        } else {
            ctx.tileRect.setEmpty()
            ctx.iconRect.setEmpty()
        }
        val image = icon?.takeUnless { it.isRecycled }
        ctx.iconAvailable = image != null || preview
        ctx.tileSnapshotAvailable = !preview && tileSnapshot?.takeUnless { it.isRecycled } != null
        ctx.openTileFade = spec.openTileFade
        ctx.closeTileFade = spec.closeTileFade
        ctx.overlayIcon = spec.showIconOnOpenMask
        ctx.closeOverlayIcon = spec.showIconOnCloseMask
        ctx.customCurve = spec.customCurve
        ctx.keepConstantCornerRadius = spec.keepConstantCornerRadius
        ctx.maskActive = if (opening) spec.openMaskEnabled else spec.closeMaskEnabled

        if (opening) {
            MotionStrategies.openFor(spec.openStyle).evaluate(rawT, easedP, ctx, frame)
        } else {
            MotionStrategies.closeFor(spec.effectiveCloseStyle).evaluate(rawT, easedP, ctx, frame)
        }
        // A snapshot includes its own glyph. Suppress only the floating foreground,
        // never the real card returning to the grid.
        if (ctx.maskActive && !(if (opening) spec.showIconOnOpenMask else spec.showIconOnCloseMask)) {
            frame.showIcon = false
            frame.iconAlpha = 0f
        }
        // maskIconSizeDp: on the expanded mask surface, tile-following styles adopt the
        // user size smoothly from the tile's native bounds at contact (zero snap/pop).
        if (!frame.driveMaskAlpha && frame.showIcon && frame.iconSize > 0.5f && ctx.maskIconPx > 0f &&
            frame.card.width() > 0.5f && frame.card.height() > 0.5f) {
            val target = min(ctx.maskIconPx, min(frame.card.width(), frame.card.height()) * 0.65f)
                .coerceAtLeast(1f)
            val coverage = (if (opening) easedP else (1f - easedP)).coerceIn(0f, 1f)
            frame.iconSize += (target - frame.iconSize) * coverage
        }
        return frame
    }


    /** Apply pre-allocated 3D Camera perspective around card center Y axis. */
    private fun applyCardPerspective(c: Canvas, f: MotionFrame, w: Float) {
        if (f.rotateMode == MotionFrame.ROTATE_NONE || abs(f.rotateYDeg) <= 0.05f) return
        val camZ = (f.cameraDistFactor * w / 72f).coerceAtLeast(14f)
        camera.setLocation(0f, 0f, -camZ)
        camera.save()
        camera.rotateY(f.rotateYDeg)
        camera.getMatrix(perspective)
        camera.restore()
        val pivotX = f.card.centerX()
        val pivotY = f.card.centerY()
        c.translate(pivotX, pivotY)
        c.concat(perspective)
        c.translate(-pivotX, -pivotY)
    }

    /**
     * Layer A — Strictly Independent Transition Mask Surface Layer.
     * Renders ONLY the solid-color app window fill / transition curtain in the user-configured
     * [surface] color (or active theme surface), shaped to the animated card geometry and corners
     * (honoring [MotionSpec.keepConstantCornerRadius]), modulated solely by [maskEnvelope] (`0..1`)
     * from the independent `maskAnimator`.
     * Draws ZERO pixels when `maskEnvelope <= 0.002f` (or when the open/close mask toggle is OFF).
     */
    fun drawMaskSurface(
        c: Canvas,
        w: Float,
        h: Float,
        dp: Float,
        spec: MotionSpec,
        opening: Boolean,
        rawT: Float,
        easedP: Float = rawT,
        maskEnvelope: Float = 0f,
        preview: Boolean = false
    ) {
        if (w <= 0f || h <= 0f) return
        val f = evaluate(w, h, dp, spec, opening, rawT, easedP, preview)

        // Page-sheet presets (CENTER_SCALE / VERTICAL_SLIDE) drive their own solid alpha;
        // the fast mask envelope must never melt them early (this was the real-device bug).
        val effectiveAlpha = if (f.driveMaskAlpha) f.cardAlpha.coerceIn(0f, 1f)
        else (if (f.useMinMaskAlpha) min(f.cardAlpha, maskEnvelope)
            else f.cardAlpha * maskEnvelope).coerceIn(0f, 1f)
        if (maskEnvelope <= 0.002f && !f.driveMaskAlpha) return
        if (effectiveAlpha <= 0.004f) return

        // A longer mask animation must not resurrect an opaque card or scrim on the final frame.
        if (!opening && rawT >= 1f) return

        // Backdrop separation scrim under the moving page sheet (above the desktop grid).
        if (f.backdropScrim > 0.004f) {
            scrimPaint.color = Color.BLACK
            val scrimEnv = if (f.driveMaskAlpha) 1f else maskEnvelope
            scrimPaint.alpha = (f.backdropScrim * scrimEnv * 255f).toInt().coerceIn(0, 72)
            c.drawRect(0f, 0f, w, h, scrimPaint)
            scrimPaint.alpha = 255
        }

        // During FLIPPING_TILE's tile-front face half, Layer B draws the physical tile itself;
        // Layer A draws the solid-color app transition curtain on the app-window half.
        if (f.showingTileFront) return

        if (f.card.isEmpty || f.cardAlpha <= 0.004f) return
        if (f.rotateMode != MotionFrame.ROTATE_NONE && abs(f.rotateYDeg) >= 89.2f) return
        val rectToDraw = f.card
        val cornerToDraw = f.cornerRadius

        val saved = c.save()
        applyCardPerspective(c, f, w)

        val maxCorner = min(rectToDraw.width(), rectToDraw.height()).coerceAtLeast(0f) * 0.5f
        val round = cornerToDraw.coerceIn(0f, maxCorner)

        // Subtle card outer elevation shadow (tight around mask surface; never bleeds above y = 0).
        if (f.shadowStrength > 0.004f) {
            val shadowAlpha = (f.shadowStrength * effectiveAlpha * 160f).toInt().coerceIn(0, 32)
            if (shadowAlpha > 0) {
                val spread = (4f + 6f * f.shadowStrength * 4f) * dp
                val dy = (2f + 4f * f.shadowStrength * 4f) * dp
                iconFrame.set(
                    rectToDraw.left - spread, max(0f, rectToDraw.top + dy - spread * 0.40f),
                    rectToDraw.right + spread, rectToDraw.bottom + dy + spread
                )
                paint.color = Color.BLACK
                paint.alpha = shadowAlpha
                c.drawRoundRect(iconFrame, round + spread * 0.40f, round + spread * 0.40f, paint)
            }
        }

        // Top-edge soft elevation shadow for VERTICAL_SLIDE mask surface (ramps smoothly from 0 at y = 0).
        if (f.topEdgeShadowAlpha > 0.004f && rectToDraw.top > 0.5f) {
            val band = min(max(6f, 12f * dp), rectToDraw.top)
            val edgeAlpha = (effectiveAlpha * f.topEdgeShadowAlpha * 255f).toInt().coerceIn(0, 255)
            if (edgeAlpha > 0 && band > 0.5f) {
                topEdgePaint.alpha = edgeAlpha
                val ts = c.save()
                c.translate(0f, rectToDraw.top)
                c.scale(1f, band)
                val inset = min(round * 0.45f, rectToDraw.width() * 0.25f)
                c.drawRect(rectToDraw.left + inset, -1f, rectToDraw.right - inset, 0f, topEdgePaint)
                c.restoreToCount(ts)
            }
        }

        // Solid-color Transition Mask fill (honors custom ARGB alpha if user entered #AARRGGBB).
        val colorAlpha = (Color.alpha(surface) / 255f).coerceIn(0f, 1f)
        paint.color = surface
        paint.alpha = (effectiveAlpha * colorAlpha * 255f).toInt().coerceIn(0, 255)
        if (round > 0.5f) c.drawRoundRect(rectToDraw, round, round, paint)
        else c.drawRect(rectToDraw, paint)

        // Subtle crisp edge hairline on floating mask card (smoothly faded to 0 at full screen).
        if (f.hairlineAlpha > 0.004f) {
            val lightSurface = ColorUtils.calculateLuminance(surface or 0xFF000000.toInt()) > 0.5
            strokePaint.color = if (lightSurface) Color.BLACK else Color.WHITE
            strokePaint.strokeWidth = max(1f, dp)
            val lineAlpha = ((if (lightSurface) 24f else 34f) * effectiveAlpha * f.hairlineAlpha).toInt().coerceIn(0, 38)
            if (lineAlpha > 0) {
                strokePaint.alpha = lineAlpha
                if (round > 0.5f) c.drawRoundRect(rectToDraw, round, round, strokePaint)
                else c.drawRect(rectToDraw, strokePaint)
            }
        }

        paint.alpha = 255
        c.restoreToCount(saved)
    }

    /**
     * Layer B — Strictly Independent Tile / Icon Motion Layer.
     * Driven EXCLUSIVELY by `motionAnimator`. Renders ZERO solid-color app window mask / curtain
     * and ZERO dark backdrop scrim — always visibly animates icons, real-tile snapshots, and
     * flipping tile fronts even after the window surface dissolves or when mask is OFF.
     */
    fun drawMotion(
        c: Canvas,
        w: Float,
        h: Float,
        dp: Float,
        spec: MotionSpec,
        opening: Boolean,
        rawT: Float,
        easedP: Float = rawT,
        preview: Boolean = false
    ) {
        if (w <= 0f || h <= 0f) return
        val f = evaluate(w, h, dp, spec, opening, rawT, easedP, preview)

        if (f.rotateMode != MotionFrame.ROTATE_NONE && abs(f.rotateYDeg) >= 89.2f) {
            paint.alpha = 255
            return
        }

        val image = icon?.takeUnless { it.isRecycled }
        val snap = tileSnapshot?.takeUnless { it.isRecycled }
        val drawIcon = f.showIcon && f.iconAlpha > 0.005f && f.iconSize > 0.5f && (image != null || preview)
        val drawSnapshot = f.showTileSnapshot && f.tileSnapshotAlpha > 0.005f && snap != null &&
            ((f.tileSnapshotInCard && !f.card.isEmpty) || (!f.tileSnapshotInCard && !f.tileSnapshotRect.isEmpty))
        val drawTileFront = f.showingTileFront && !f.card.isEmpty && f.cardAlpha > 0.004f && !(drawSnapshot && f.tileSnapshotInCard)
        val drawBadge = !drawTileFront && !drawSnapshot && f.drawIconBadge && f.iconBadgeAlpha > 0.005f && f.iconBadgeSize > 1f
        if (!drawIcon && !drawTileFront && !drawBadge && !drawSnapshot) {
            paint.alpha = 255
            return
        }

        val saved = c.save()
        applyCardPerspective(c, f, w)

        // FLIPPING_TILE physical tile front face fallback when no real tile snapshot is present.
        if (drawTileFront) {
            val maxCorner = min(f.card.width(), f.card.height()).coerceAtLeast(0f) * 0.5f
            val round = f.cornerRadius.coerceIn(0f, maxCorner)
            paint.color = tileSurface
            paint.alpha = (f.cardAlpha * 255f).toInt().coerceIn(0, 255)
            if (round > 0.5f) c.drawRoundRect(f.card, round, round, paint)
            else c.drawRect(f.card, paint)
        }

        // Real visual tile snapshot carried home on tile-following Close transitions (zero allocations).
        val snapBitmap = if (drawSnapshot) snap else null
        if (snapBitmap != null) {
            val dst = if (f.tileSnapshotInCard) f.card else f.tileSnapshotRect
            val maxCorner = min(dst.width(), dst.height()).coerceAtLeast(0f) * 0.5f
            val round = (if (f.tileSnapshotInCard) f.cornerRadius else f.tileSnapshotRadius).coerceIn(0f, maxCorner)
            val snapSave = c.save()
            if (round > 0.5f) {
                clipPath.rewind()
                clipPath.addRoundRect(dst, round, round, Path.Direction.CW)
                c.clipPath(clipPath)
            } else {
                c.clipRect(dst)
            }
            paint.alpha = (f.tileSnapshotAlpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            c.drawBitmap(snapBitmap, null, dst, paint)
            c.restoreToCount(snapSave)
        }

        // Compact rounded tile badge behind moving icon when Layer A full-screen transition mask is OFF.
        if (drawBadge) {
            val halfB = f.iconBadgeSize * 0.5f
            shadowFrame.set(
                f.iconCenterX - halfB, f.iconCenterY - halfB,
                f.iconCenterX + halfB, f.iconCenterY + halfB
            )
            val roundB = f.iconBadgeRadius.coerceIn(0f, halfB)
            val a = f.iconBadgeAlpha.coerceIn(0f, 1f)
            // Soft compact elevation shadow tightly around icon badge.
            val spread = 5f * dp
            iconFrame.set(
                shadowFrame.left - spread, shadowFrame.top + 2f * dp - spread * 0.35f,
                shadowFrame.right + spread, shadowFrame.bottom + 3f * dp + spread
            )
            paint.color = Color.BLACK
            paint.alpha = (a * 28f).toInt().coerceIn(0, 32)
            c.drawRoundRect(iconFrame, roundB + spread * 0.35f, roundB + spread * 0.35f, paint)
            // Subtle tile-toned compact backing.
            paint.color = tileSurface
            paint.alpha = (a * 238f).toInt().coerceIn(0, 240)
            if (roundB > 0.5f) c.drawRoundRect(shadowFrame, roundB, roundB, paint)
            else c.drawRect(shadowFrame, paint)
        }

        // Animated app icon — strictly ABOVE Layer A Transition Mask in Z-order.
        if (drawIcon) {
            val half = f.iconSize * 0.5f
            iconFrame.set(
                f.iconCenterX - half, f.iconCenterY - half,
                f.iconCenterX + half, f.iconCenterY + half
            )
            paint.alpha = (f.iconAlpha.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
            if (preview && image == null) {
                paint.color = accent
                c.drawCircle(f.iconCenterX, f.iconCenterY, half * 0.94f, paint)
            } else if (image != null) {
                c.drawBitmap(image, null, iconFrame, paint)
            }
        }

        paint.alpha = 255
        c.restoreToCount(saved)
    }

    /** Composite helper for preview & tests: Layer A (Transition Mask Surface) below Layer B (Icon/Tile Motion). */
    fun draw(
        c: Canvas,
        w: Float,
        h: Float,
        dp: Float,
        spec: MotionSpec,
        opening: Boolean,
        rawT: Float,
        easedP: Float = rawT,
        preview: Boolean = false,
        maskEnvelope: Float = 0f
    ) {
        val maskOn = if (opening) spec.openMaskEnabled else spec.closeMaskEnabled
        if (maskOn && maskEnvelope > 0.002f) {
            drawMaskSurface(c, w, h, dp, spec, opening, rawT, easedP, maskEnvelope, preview)
        }
        drawMotion(c, w, h, dp, spec, opening, rawT, easedP, preview)
    }
}

private fun smoothStep(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/**
 * Unlock entrance tile transform (Random Drop, Edge Converge, Left-to-Right Wave).
 * Call after Canvas.save and restore to that count after painting the tile.
 */
internal fun enterTile(
    c: Canvas,
    bounds: RectF,
    hash: Int,
    col: Int,
    seed: Int,
    w: Float,
    h: Float,
    style: Int,
    progress: Float,
    curve: Interpolator,
    continuous: Boolean = false
) {
    if (progress >= 1f || w <= 0f || h <= 0f) return
    val x = bounds.centerX()
    val y = bounds.centerY()
    val nx = (x / w - 0.5f) * 2f
    val ny = (y / h - 0.5f) * 2f
    val distance = max(abs(nx), abs(ny))
    val mix = ((hash xor seed) * -1640531527)
    val random = ((mix xor (mix ushr 16)) and 1023) / 1023f
    val delay = when (style) {
        0 -> random * (if (continuous) 0.24f else 0.34f)
        1 -> distance.coerceAtMost(1f) * (if (continuous) 0.18f else 0.22f)
        else -> ((bounds.left.coerceIn(0f, w) / w) * (if (continuous) 0.24f else 0.32f) + min(100, col) * 0.0001f)
    }
    if (continuous) {
        val scaledDelay = delay * 0.72f
        val stagger = ((progress - scaledDelay) / (1f - scaledDelay)).coerceIn(0f, 1f)
        val base = smoothStep(progress)
        val p = base * 0.20f + curve.getInterpolation(stagger) * 0.80f
        val remaining = 1f - p
        val size = when (style) {
            0 -> {
                c.translate(0f, bounds.height() * 0.15f * remaining)
                (1f - 0.10f * remaining).coerceAtLeast(0.01f)
            }
            1 -> {
                val spread = (0.09f + 0.09f * distance.coerceAtMost(1f)) * remaining
                c.translate(nx * w * spread, ny * h * spread + bounds.height() * 0.05f * remaining)
                (1f - (if (distance > 0.34f) 0.11f else 0.08f) * remaining).coerceAtLeast(0.01f)
            }
            else -> {
                val shift = min(bounds.width() * 0.20f, w * 0.06f) * remaining
                c.translate(-shift, bounds.height() * 0.07f * remaining)
                (1f - 0.06f * remaining).coerceAtLeast(0.01f)
            }
        }
        c.scale(size, size, x, y)
        val opacity = (0.48f + 0.52f * smoothStep((progress * 0.25f + stagger * 0.75f) * 1.18f)).coerceIn(0f, 1f)
        if (opacity < 0.995f) {
            val margin = 0.16f * min(bounds.width(), bounds.height())
            c.saveLayerAlpha(
                bounds.left - margin, bounds.top - margin, bounds.right + margin,
                bounds.bottom + margin, (opacity * 255f).toInt()
            )
        }
        return
    }
    val t = ((progress - delay) / (1f - delay)).coerceIn(0f, 1f)
    if (t <= 0f) {
        c.clipRect(0f, 0f, 0f, 0f)
        return
    }
    if (t >= 1f) return
    val p = curve.getInterpolation(t)
    val remaining = 1f - p
    val size = when (style) {
        0 -> {
            c.translate(0f, -bounds.height() * 0.22f * remaining)
            (1f - 0.15f * remaining).coerceAtLeast(0.01f)
        }
        1 -> {
            val spread = (0.14f + 0.16f * distance.coerceAtMost(1f)) * remaining
            c.translate(nx * w * spread, ny * h * spread)
            (1f - (if (distance > 0.34f) 0.18f else 0.13f) * remaining).coerceAtLeast(0.01f)
        }
        else -> {
            val shift = min(bounds.width() * 0.30f, w * 0.09f) * remaining
            c.translate(-shift, 0f)
            (1f - 0.10f * remaining).coerceAtLeast(0.01f)
        }
    }
    c.scale(size, size, x, y)
    val opacity = smoothStep(t * 1.55f).coerceIn(0f, 1f)
    if (opacity < 0.995f) {
        val margin = 0.16f * min(bounds.width(), bounds.height())
        c.saveLayerAlpha(
            bounds.left - margin, bounds.top - margin, bounds.right + margin,
            bounds.bottom + margin, (opacity * 255f).toInt()
        )
    }
}
