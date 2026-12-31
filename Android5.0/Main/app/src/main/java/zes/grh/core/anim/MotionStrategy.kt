package zes.grh.core.anim

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pre-allocated per-frame evaluation output populated by [OpenMotionStrategy] and
 * [CloseMotionStrategy]. Reused across frames so rendering allocates zero objects.
 */
internal class MotionFrame {
    // Layer 0: Wallpaper micro-scale (used by zoom-through styles).
    var wallpaperScale = 1f

    // Layer 1: Desktop tile grid transform (used only by styles that specify grid linkage).
    var gridActive = false
    var gridScale = 1f
    var gridAlpha = 1f
    var gridPivotX = 0.5f
    var gridPivotY = 0.5f

    // Layer 1 (source tile visibility / icon reveal coordination).
    var hideSourceTile = false
    var sourceTileAlpha = 1f
    var sourceTileIconAlpha = 1f

    // Layer A/B: Animated overlay card geometry, corners, elevation, 3D turn & icon.
    val card = RectF()
    var cornerRadius = 0f
    var cardAlpha = 1f
    var shadowStrength = 0f
    /** Smooth alpha (0..1) for the VERTICAL_SLIDE top-edge shadow; strictly 0 at screen top (y <= 0). */
    var topEdgeShadowAlpha = 0f
    /** Smooth alpha (0..1) for the card edge hairline; strictly 0 when flush with full-screen edges. */
    var hairlineAlpha = 0f
    /** Backdrop separation scrim (0..0.28) drawn under the moving page sheet (CENTER_SCALE / VERTICAL_SLIDE). */
    var backdropScrim = 0f
    /** Page-sheet presets drive their own alpha; the mask envelope must not fade the sheet early. */
    var driveMaskAlpha = false

    // 3D rotation parameters for overlay card (0 = flat, 1 = card-center Y axis).
    var rotateMode = ROTATE_NONE
    var rotateYDeg = 0f
    var cameraDistFactor = 12f

    // Layer B icon parameters (drawn strictly ABOVE Layer A transition surface in Z-order).
    var showIcon = false
    var iconAlpha = 0f
    var iconCenterX = 0f
    var iconCenterY = 0f
    var iconSize = 0f
    var showingTileFront = false

    // Compact rounded tile badge behind moving icon ONLY when Layer A transition mask is OFF.
    var drawIconBadge = false
    var iconBadgeAlpha = 0f
    var iconBadgeSize = 0f
    var iconBadgeRadius = 0f

    // Real visual tile snapshot carried home on tile-following Close transitions (zero-allocation).
    var showTileSnapshot = false
    var tileSnapshotAlpha = 0f
    val tileSnapshotRect = RectF()
    var tileSnapshotRadius = 0f
    var tileSnapshotInCard = false

    // When true, Layer A blends with min(cardAlpha, maskEnvelope) so self-fading exits never double-dim.
    var useMinMaskAlpha = false

    fun reset() {
        wallpaperScale = 1f
        gridActive = false
        gridScale = 1f
        gridAlpha = 1f
        gridPivotX = 0.5f
        gridPivotY = 0.5f
        hideSourceTile = false
        sourceTileAlpha = 1f
        sourceTileIconAlpha = 1f
        card.setEmpty()
        cornerRadius = 0f
        cardAlpha = 0f
        shadowStrength = 0f
        topEdgeShadowAlpha = 0f
        hairlineAlpha = 0f
        backdropScrim = 0f
        driveMaskAlpha = false
        rotateMode = ROTATE_NONE
        rotateYDeg = 0f
        cameraDistFactor = 12f
        showIcon = false
        iconAlpha = 0f
        iconCenterX = 0f
        iconCenterY = 0f
        iconSize = 0f
        showingTileFront = false
        drawIconBadge = false
        iconBadgeAlpha = 0f
        iconBadgeSize = 0f
        iconBadgeRadius = 0f
        showTileSnapshot = false
        tileSnapshotAlpha = 0f
        tileSnapshotRect.setEmpty()
        tileSnapshotRadius = 0f
        tileSnapshotInCard = false
        useMinMaskAlpha = false
    }

    companion object {
        const val ROTATE_NONE = 0
        const val ROTATE_CARD_CENTER = 1
    }
}

/** Shared immutable geometry context for one frame (reused without allocation). */
internal class MotionContext {
    var width = 0f
    var height = 0f
    var dp = 1f
    var tileRadius = 0f
    var userRadius = 0f
    var hasSourceTile = false
    val tileRect = RectF()
    val iconRect = RectF()
    var iconAvailable = false
    var tileSnapshotAvailable = false
    var openTileFade = true
    var closeTileFade = true
    var overlayIcon = true
    var closeOverlayIcon = true
    var customCurve = false
    var keepConstantCornerRadius = false
    /** User-configured mask icon size in pixels (dp × density, clamped by MotionSpec). */
    var maskIconPx = 0f
    /** True when Layer A transition surface mask is enabled for the active direction (open/close). */
    var maskActive = true
}

internal interface OpenMotionStrategy {
    val style: MotionStyle
    fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame)
}

internal interface CloseMotionStrategy {
    val style: MotionStyle
    fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame)
}

internal object MotionStrategies {
    fun openFor(style: MotionStyle): OpenMotionStrategy = when (style) {
        MotionStyle.TRADITIONAL -> TraditionalOpen
        MotionStyle.MODERN -> ModernOpen
        MotionStyle.CENTER_SCALE -> CenterScaleOpen
        MotionStyle.VERTICAL_SLIDE -> VerticalSlideOpen
        MotionStyle.FLIPPING_TILE -> flippingOpen
        MotionStyle.FLIPPING_TILE_PRO -> flippingProOpen
    }

    fun closeFor(style: MotionStyle): CloseMotionStrategy = when (style) {
        MotionStyle.TRADITIONAL -> TraditionalClose
        MotionStyle.MODERN -> ModernClose
        MotionStyle.CENTER_SCALE -> CenterScaleClose
        MotionStyle.VERTICAL_SLIDE -> VerticalSlideClose
        MotionStyle.FLIPPING_TILE -> flippingClose
        MotionStyle.FLIPPING_TILE_PRO -> flippingProClose
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun smooth(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /** Smooth top-edge clearance factor: strictly 0f at y <= 0 (status bar flush), ramping over [spanDp]. */
    private fun topEdgeClearance(topPx: Float, dp: Float, spanDp: Float = 28f): Float {
        if (topPx <= 0.5f) return 0f
        return smooth((topPx / (spanDp * dp).coerceAtLeast(1f)).coerceIn(0f, 1f))
    }

    /** Time-based final landing handoff (solid 1.0 through t = 0.88, smooth 12% melt onto resting tile). */
    private fun landingHandoff(t: Float): Float =
        (1f - smooth(((t - 0.88f) / 0.12f).coerceIn(0f, 1f))).coerceIn(0f, 1f)

    private fun tileIconSize(ctx: MotionContext): Float {
        val fallback = min(ctx.width, ctx.height) * 0.16f
        return if (ctx.hasSourceTile && !ctx.iconRect.isEmpty) {
            min(ctx.iconRect.width(), ctx.iconRect.height()).coerceAtLeast(1f)
        } else fallback
    }

    private fun splashIconSize(ctx: MotionContext, cardW: Float, cardH: Float): Float {
        val maxCard = min(cardW, cardH).coerceAtLeast(1f) * 0.64f
        return min(min(ctx.width, ctx.height) * 0.24f, maxCard).coerceAtLeast(1f)
    }

    /** Page-sheet icon size: user maskIconSizeDp, clamped to 65% of the current sheet. */
    private fun pageMaskIcon(ctx: MotionContext, card: RectF): Float {
        val target = ctx.maskIconPx.coerceAtLeast(1f)
        val clamp = min(card.width(), card.height()).coerceAtLeast(0f) * 0.65f
        return min(target, clamp).coerceAtLeast(1f)
    }

    private fun setCenteredCard(w: Float, h: Float, scale: Float, dst: RectF) {
        val s = scale.coerceAtLeast(0.01f)
        val hw = w * 0.5f * s
        val hh = h * 0.5f * s
        dst.set(w * 0.5f - hw, h * 0.5f - hh, w * 0.5f + hw, h * 0.5f + hh)
    }

    private fun setMorphCard(ctx: MotionContext, p: Float, dst: RectF) {
        if (p == 1f) { dst.set(0f, 0f, ctx.width, ctx.height); return }
        if (p == 0f) { dst.set(ctx.tileRect); return }
        val clamped = p.coerceIn(0f, 1.05f)
        dst.set(
            lerp(ctx.tileRect.left, 0f, clamped),
            lerp(ctx.tileRect.top, 0f, clamped),
            lerp(ctx.tileRect.right, ctx.width, clamped),
            lerp(ctx.tileRect.bottom, ctx.height, clamped)
        )
    }

    /** Strictly user-driven open corner radius (honors 0dp sharp corners and keepConstantCornerRadius). */
    private fun openWindowRadius(ctx: MotionContext, u: Float, holdUntil: Float = 0.60f): Float {
        val base = if (ctx.hasSourceTile) {
            lerp(ctx.tileRadius, ctx.userRadius, smooth((u / 0.35f).coerceIn(0f, 1f)))
        } else {
            ctx.userRadius
        }
        if (ctx.keepConstantCornerRadius) return base.coerceAtLeast(0f)
        val tail = (1f - holdUntil).coerceAtLeast(0.10f)
        val settle = 1f - smooth(((u - holdUntil) / tail).coerceIn(0f, 1f))
        return (base * settle).coerceAtLeast(0f)
    }

    /** Strictly user-driven close corner radius (honors 0dp sharp corners and keepConstantCornerRadius). */
    private fun closeWindowRadius(ctx: MotionContext, t: Float, popSpan: Float = 0.22f): Float {
        val remT = (1f - t).coerceIn(0f, 1f)
        val base = if (ctx.hasSourceTile) {
            lerp(ctx.tileRadius, ctx.userRadius, smooth((remT / 0.35f).coerceIn(0f, 1f)))
        } else {
            ctx.userRadius
        }
        if (ctx.keepConstantCornerRadius) return base.coerceAtLeast(0f)
        val leavingFull = smooth((t / popSpan.coerceAtLeast(0.08f)).coerceIn(0f, 1f))
        return (base * leavingFull).coerceAtLeast(0f)
    }

    private fun openFlatWindowRadius(ctx: MotionContext, u: Float, holdUntil: Float = 0.65f): Float {
        if (ctx.keepConstantCornerRadius) return ctx.userRadius.coerceAtLeast(0f)
        val tail = (1f - holdUntil).coerceAtLeast(0.10f)
        return (ctx.userRadius * (1f - smooth(((u - holdUntil) / tail).coerceIn(0f, 1f)))).coerceAtLeast(0f)
    }

    private fun closeFlatWindowRadius(ctx: MotionContext, t: Float, popSpan: Float = 0.28f): Float {
        if (ctx.keepConstantCornerRadius) return ctx.userRadius.coerceAtLeast(0f)
        return (ctx.userRadius * smooth((t / popSpan.coerceAtLeast(0.08f)).coerceIn(0f, 1f))).coerceAtLeast(0f)
    }

    /** Configure subtle compact rounded tile badge behind moving icon when Layer A mask is OFF. */
    private fun attachMaskOffIconBadge(ctx: MotionContext, out: MotionFrame, alpha: Float, size: Float) {
        if (ctx.maskActive || alpha <= 0.005f || size <= 1f) return
        val clamped = min(size, min(ctx.width, ctx.height) * 0.42f)
        out.drawIconBadge = true
        out.iconBadgeAlpha = alpha.coerceIn(0f, 1f)
        out.iconBadgeSize = clamped
        val r = if (ctx.userRadius > 0.5f) min(ctx.userRadius, clamped * 0.36f) else min(ctx.tileRadius, clamped * 0.36f)
        out.iconBadgeRadius = r.coerceAtLeast(0f)
    }

    /** Compute the real tile's zoomed screen rect in 1:1 lockstep with a desktop grid scale around `(pivotX, pivotY)`. */
    private fun setZoomedTileRect(ctx: MotionContext, pivotX: Float, pivotY: Float, gridScale: Float, dst: RectF) {
        dst.set(
            pivotX + (ctx.tileRect.left - pivotX) * gridScale,
            pivotY + (ctx.tileRect.top - pivotY) * gridScale,
            pivotX + (ctx.tileRect.right - pivotX) * gridScale,
            pivotY + (ctx.tileRect.bottom - pivotY) * gridScale
        )
    }

    // =========================================================================
    // 1. TRADITIONAL — Icon-following + deep spatial push-through zoom
    // =========================================================================
    private object TraditionalOpen : OpenMotionStrategy {
        override val style = MotionStyle.TRADITIONAL
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1.06f)
            val u = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            out.wallpaperScale = 1f + 0.08f * u
            out.gridActive = true
            out.gridScale = 1f + 0.48f * p.coerceAtLeast(0f)
            out.gridAlpha = (1f - smooth(((t - 0.25f) / 0.70f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            out.gridPivotX = if (ctx.hasSourceTile) (ctx.tileRect.centerX() / ctx.width).coerceIn(0f, 1f) else 0.5f
            out.gridPivotY = if (ctx.hasSourceTile) (ctx.tileRect.centerY() / ctx.height).coerceIn(0f, 1f) else 0.5f

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true
                out.sourceTileAlpha = 0f
                setMorphCard(ctx, p, out.card)
                out.cornerRadius = openWindowRadius(ctx, u, 0.52f)
                out.cardAlpha = 1f
            } else {
                setCenteredCard(ctx.width, ctx.height, 0.24f + 0.76f * p, out.card)
                out.cornerRadius = openWindowRadius(ctx, u, 0.52f)
                out.cardAlpha = smooth((t / 0.22f).coerceIn(0f, 1f))
            }
            val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
            out.shadowStrength = 0.14f * 4f * u * (1f - u) * topClear
            out.hairlineAlpha = topClear * smooth(((1f - u) / 0.12f).coerceIn(0f, 1f)) * smooth((u / 0.08f).coerceIn(0f, 1f))

            val wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive)
            if (wantIcon) {
                val baseIcon = tileIconSize(ctx)
                val grow = if (ctx.hasSourceTile && ctx.tileRect.width() > 1f) {
                    (out.card.width() / ctx.tileRect.width()).coerceIn(1f, 3.0f)
                } else 1f + 1.2f * u
                val iconFade = if (ctx.openTileFade) 1f - smooth(((t - 0.72f) / 0.28f).coerceIn(0f, 1f)) else 1f
                out.showIcon = iconFade > 0.005f
                out.iconAlpha = iconFade * out.cardAlpha
                out.iconSize = min(baseIcon * grow, min(out.card.width(), out.card.height()) * 0.68f)
                val ix0 = if (ctx.hasSourceTile && !ctx.iconRect.isEmpty) ctx.iconRect.centerX() else out.card.centerX()
                val iy0 = if (ctx.hasSourceTile && !ctx.iconRect.isEmpty) ctx.iconRect.centerY() else out.card.centerY()
                val moveT = lerp(t, u, 0.55f)
                out.iconCenterX = lerp(ix0, out.card.centerX(), smooth(moveT))
                out.iconCenterY = lerp(iy0, out.card.centerY(), smooth(moveT))
            }
        }
    }

    private object TraditionalClose : CloseMotionStrategy {
        override val style = MotionStyle.TRADITIONAL
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val rem = 1f - p
            val t = rawT.coerceIn(0f, 1f)
            val wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive)
            val handoff = landingHandoff(t)

            if (ctx.hasSourceTile) {
                val anchorX = ctx.tileRect.centerX()
                val anchorY = ctx.tileRect.centerY()
                val gridScale = 1f + 0.48f * rem
                out.wallpaperScale = 1f + 0.08f * rem
                out.gridActive = true
                out.gridScale = gridScale
                out.gridAlpha = smooth((t / 0.68f).coerceIn(0f, 1f))
                out.gridPivotX = (anchorX / ctx.width).coerceIn(0f, 1f)
                out.gridPivotY = (anchorY / ctx.height).coerceIn(0f, 1f)

                setMorphCard(ctx, rem, out.card)
                out.cornerRadius = closeWindowRadius(ctx, t, 0.24f)
                val winDissolve = if (ctx.tileSnapshotAvailable) {
                    (1f - smooth(((t - 0.16f) / 0.36f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
                } else handoff
                out.cardAlpha = winDissolve
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.shadowStrength = 0.14f * 4f * t * (1f - t) * winDissolve * topClear
                out.hairlineAlpha = winDissolve * topClear * smooth((t / 0.10f).coerceIn(0f, 1f))

                if (ctx.tileSnapshotAvailable) {
                    // Carry the complete enlarged visual tile in 1:1 lockstep with desktop grid zoom back to 1.0x.
                    out.hideSourceTile = t < 0.94f
                    out.sourceTileAlpha = if (t < 0.94f) 0f else 1f
                    out.sourceTileIconAlpha = 1f
                    val snapIn = if (ctx.maskActive) smooth(((t - 0.22f) / 0.26f).coerceIn(0f, 1f)) else 1f
                    setZoomedTileRect(ctx, anchorX, anchorY, gridScale, out.tileSnapshotRect)
                    out.tileSnapshotRadius = (ctx.tileRadius * gridScale).coerceAtLeast(0f)
                    out.tileSnapshotInCard = false
                    out.showTileSnapshot = snapIn > 0.005f
                    out.tileSnapshotAlpha = snapIn
                    if (wantIcon && winDissolve > 0.02f) {
                        val iconFade = winDissolve * (1f - snapIn)
                        out.showIcon = iconFade > 0.005f
                        out.iconAlpha = iconFade
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                        out.iconCenterX = out.card.centerX()
                        out.iconCenterY = out.card.centerY()
                    }
                } else if (wantIcon) {
                    out.hideSourceTile = t < 0.88f
                    out.sourceTileAlpha = if (t < 0.88f) 0f else 1f
                    out.sourceTileIconAlpha = 1f
                    val reveal = when {
                        !ctx.closeTileFade -> 1f
                        ctx.maskActive -> smooth((t / 0.14f).coerceIn(0f, 1f))
                        else -> lerp(0.35f, 1f, smooth((t / 0.14f).coerceIn(0f, 1f)))
                    }
                    out.showIcon = reveal * handoff > 0.005f
                    out.iconAlpha = reveal * handoff
                    val destSize = tileIconSize(ctx)
                    val startSize = min(destSize * 1.85f, min(ctx.width, ctx.height) * 0.42f)
                    val moveT = lerp(t, p, 0.55f)
                    out.iconSize = lerp(startSize, destSize, smooth(moveT))
                    out.iconCenterX = lerp(out.card.centerX(), ctx.iconRect.centerX(), smooth(moveT))
                    out.iconCenterY = lerp(out.card.centerY(), ctx.iconRect.centerY(), smooth(moveT))
                } else {
                    out.hideSourceTile = t < 0.42f
                    out.sourceTileAlpha = if (t < 0.42f) 0f else 1f
                    out.sourceTileIconAlpha = if (!ctx.closeTileFade) 1f else smooth(((t - 0.42f) / 0.46f).coerceIn(0f, 1f))
                }
            } else {
                out.wallpaperScale = 1f + 0.06f * rem
                out.gridActive = true
                out.gridScale = 1f + 0.22f * rem
                out.gridAlpha = smooth((t / 0.68f).coerceIn(0f, 1f))
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.18f, p), out.card)
                out.cornerRadius = closeWindowRadius(ctx, t, 0.28f)
                out.cardAlpha = 1f - smooth(((t - 0.52f) / 0.48f).coerceIn(0f, 1f))
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.shadowStrength = 0.14f * 4f * t * (1f - t) * out.cardAlpha * topClear
                out.hairlineAlpha = out.cardAlpha * topClear * smooth((t / 0.10f).coerceIn(0f, 1f))
                if (wantIcon) {
                    out.showIcon = out.cardAlpha > 0.005f
                    out.iconAlpha = out.cardAlpha
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                }
            }
        }
    }

    // =========================================================================
    // 2. MODERN — Icon-following + dynamic rounded spring card
    // =========================================================================
    private object ModernOpen : OpenMotionStrategy {
        override val style = MotionStyle.MODERN
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1.06f)
            val u = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            out.gridActive = true
            out.gridScale = 1f - 0.06f * u
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true
                out.sourceTileAlpha = 0f
                setMorphCard(ctx, p, out.card)
                out.cornerRadius = openWindowRadius(ctx, u, 0.65f)
                out.cardAlpha = 1f
            } else {
                setCenteredCard(ctx.width, ctx.height, 0.22f + 0.78f * p, out.card)
                out.cornerRadius = openWindowRadius(ctx, u, 0.65f)
                out.cardAlpha = smooth((t / 0.20f).coerceIn(0f, 1f))
            }
            val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
            out.shadowStrength = 0.18f * 4f * u * (1f - u) * topClear
            out.hairlineAlpha = topClear * smooth(((1f - u) / 0.12f).coerceIn(0f, 1f)) * smooth((u / 0.08f).coerceIn(0f, 1f))

            val wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive)
            val ix0 = if (ctx.hasSourceTile && !ctx.iconRect.isEmpty) ctx.iconRect.centerX() else out.card.centerX()
            val iy0 = if (ctx.hasSourceTile && !ctx.iconRect.isEmpty) ctx.iconRect.centerY() else out.card.centerY()
            val moveT = lerp(t, u, 0.50f)
            val icx = lerp(ix0, out.card.centerX(), smooth(moveT))
            val icy = lerp(iy0, out.card.centerY(), smooth(moveT))
            val baseIcon = tileIconSize(ctx)
            val endFade = 1f - smooth(((t - 0.74f) / 0.26f).coerceIn(0f, 1f))

            if (wantIcon) {
                val iconFade = if (ctx.openTileFade) endFade else 1f
                val targetIcon = if (ctx.maskActive && ctx.openTileFade) {
                    min(baseIcon * 1.35f, min(out.card.width(), out.card.height()) * 0.68f)
                } else {
                    max(baseIcon * 2.10f, splashIconSize(ctx, ctx.width, ctx.height))
                }
                out.showIcon = iconFade > 0.005f
                out.iconAlpha = iconFade * out.cardAlpha
                out.iconSize = lerp(baseIcon, targetIcon, smooth(moveT))
                out.iconCenterX = icx
                out.iconCenterY = icy
                if (!ctx.maskActive) {
                    attachMaskOffIconBadge(ctx, out, iconFade * out.cardAlpha, out.iconSize * 1.32f)
                }
            } else if (!ctx.maskActive && ctx.hasSourceTile) {
                // Built-in widget with no icon bitmap: still visibly glide compact rounded badge when Mask is OFF.
                out.iconCenterX = icx
                out.iconCenterY = icy
                attachMaskOffIconBadge(ctx, out, endFade, lerp(min(ctx.tileRect.width(), ctx.tileRect.height()), min(ctx.width, ctx.height) * 0.34f, smooth(moveT)))
            }
        }
    }

    private object ModernClose : CloseMotionStrategy {
        override val style = MotionStyle.MODERN
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val rem = 1f - p
            val t = rawT.coerceIn(0f, 1f)
            val wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive)
            val handoff = landingHandoff(t)

            out.gridActive = true
            out.gridScale = 1f - 0.06f * (1f - smooth((t / 0.85f).coerceIn(0f, 1f)))
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f

            if (ctx.hasSourceTile) {
                val tW = ctx.tileRect.width()
                val tH = ctx.tileRect.height()
                val sizeP = rem.pow(0.88f)
                val curW = lerp(tW, ctx.width, sizeP)
                val curH = lerp(tH, ctx.height, sizeP)
                val arcLift = -min(ctx.width, ctx.height) * 0.016f * 4f * t * (1f - t)
                val cx = lerp(ctx.tileRect.centerX(), ctx.width * 0.5f, rem)
                val cy = lerp(ctx.tileRect.centerY(), ctx.height * 0.5f, rem) + arcLift
                out.card.set(cx - curW * 0.5f, cy - curH * 0.5f, cx + curW * 0.5f, cy + curH * 0.5f)
                out.cornerRadius = closeWindowRadius(ctx, t, 0.20f)
                out.cardAlpha = handoff
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.shadowStrength = 0.18f * 4f * t * (1f - t) * handoff * topClear
                out.hairlineAlpha = handoff * topClear * smooth((t / 0.10f).coerceIn(0f, 1f))

                val moveT = lerp(t, p, 0.50f)
                val icx = lerp(ctx.width * 0.5f, ctx.iconRect.centerX(), smooth(moveT))
                val icy = lerp(ctx.height * 0.5f, ctx.iconRect.centerY(), smooth(moveT)) + arcLift
                val destSize = tileIconSize(ctx)

                if (ctx.tileSnapshotAvailable) {
                    // Morph window surface smoothly into the real complete tile snapshot over t in [0.25, 0.72].
                    out.hideSourceTile = t < 0.94f
                    out.sourceTileAlpha = if (t < 0.94f) 0f else 1f
                    out.sourceTileIconAlpha = 1f
                    val snapIn = if (ctx.maskActive) smooth(((t - 0.25f) / 0.47f).coerceIn(0f, 1f)) else lerp(0.45f, 1f, smooth((t / 0.14f).coerceIn(0f, 1f)))
                    out.showTileSnapshot = snapIn > 0.005f
                    out.tileSnapshotAlpha = snapIn
                    out.tileSnapshotInCard = true
                    out.cardAlpha = if (ctx.maskActive) (1f - smooth(((t - 0.55f) / 0.35f).coerceIn(0f, 1f))) else 0f
                    if (wantIcon && ctx.maskActive && snapIn < 0.96f) {
                        val iconFade = (1f - snapIn) * out.cardAlpha
                        out.showIcon = iconFade > 0.005f
                        out.iconAlpha = iconFade
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                        out.iconCenterX = out.card.centerX()
                        out.iconCenterY = out.card.centerY()
                    }
                } else if (wantIcon) {
                    out.hideSourceTile = t < 0.88f
                    out.sourceTileAlpha = if (t < 0.88f) 0f else 1f
                    out.sourceTileIconAlpha = 1f
                    val reveal = when {
                        !ctx.closeTileFade -> 1f
                        ctx.maskActive -> smooth((t / 0.14f).coerceIn(0f, 1f))
                        else -> lerp(0.35f, 1f, smooth((t / 0.14f).coerceIn(0f, 1f)))
                    }
                    out.showIcon = reveal * handoff > 0.005f
                    out.iconAlpha = reveal * handoff
                    val startSize = if (ctx.maskActive) {
                        min(destSize * 1.40f, min(out.card.width(), out.card.height()) * 0.68f)
                    } else {
                        max(destSize * 2.10f, splashIconSize(ctx, ctx.width, ctx.height))
                    }
                    out.iconSize = lerp(startSize, destSize, smooth(moveT))
                    if (ctx.maskActive) {
                        val travel = smooth((1f - t / 0.88f).coerceIn(0f, 1f))
                        out.iconCenterX = lerp(ctx.iconRect.centerX(), out.card.centerX(), travel)
                        out.iconCenterY = lerp(ctx.iconRect.centerY(), out.card.centerY(), travel)
                    } else {
                        out.iconCenterX = icx
                        out.iconCenterY = icy
                        attachMaskOffIconBadge(ctx, out, reveal * handoff, out.iconSize * 1.32f)
                    }
                } else if (!ctx.maskActive) {
                    out.hideSourceTile = t < 0.88f
                    out.sourceTileAlpha = if (t < 0.88f) 0f else 1f
                    out.iconCenterX = icx
                    out.iconCenterY = icy
                    attachMaskOffIconBadge(ctx, out, handoff, lerp(min(ctx.width, ctx.height) * 0.34f, min(tW, tH), smooth(moveT)))
                } else {
                    out.hideSourceTile = t < 0.38f
                    out.sourceTileAlpha = if (t < 0.38f) 0f else 1f
                    out.sourceTileIconAlpha = if (!ctx.closeTileFade) 1f else smooth(((t - 0.38f) / 0.48f).coerceIn(0f, 1f))
                }
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.16f, p), out.card)
                out.cornerRadius = closeWindowRadius(ctx, t, 0.28f)
                out.cardAlpha = 1f - smooth(((t - 0.55f) / 0.45f).coerceIn(0f, 1f))
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.shadowStrength = 0.16f * 4f * t * (1f - t) * out.cardAlpha * topClear
                out.hairlineAlpha = out.cardAlpha * topClear * smooth((t / 0.10f).coerceIn(0f, 1f))
                if (wantIcon) {
                    out.showIcon = out.cardAlpha > 0.005f
                    out.iconAlpha = out.cardAlpha
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                    if (!ctx.maskActive) attachMaskOffIconBadge(ctx, out, out.cardAlpha, out.iconSize * 1.30f)
                }
            }
        }
    }

    // =========================================================================
    // 3. CENTER_SCALE — Screen-center expand (open) / 100%->70% simultaneous shrink & fade (close)
    // =========================================================================
    private object CenterScaleOpen : OpenMotionStrategy {
        override val style = MotionStyle.CENTER_SCALE
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val u = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            // Gentle centered desktop recede (1.0 -> 0.94); strictly full brightness.
            out.gridActive = true
            out.gridScale = 1f - 0.06f * u
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f

            // Crisp center bloom: 0.22 -> 1.0 around exact (W/2, H/2).
            val scale = lerp(0.22f, 1.0f, u)
            setCenteredCard(ctx.width, ctx.height, scale, out.card)
            out.cornerRadius = if (ctx.keepConstantCornerRadius) ctx.userRadius.coerceAtLeast(0f)
            else ctx.userRadius * 3.2f * u * (1f - u)
            val envelope = smooth((t / 0.30f).coerceIn(0f, 1f))
            val topClear = topEdgeClearance(out.card.top, ctx.dp, 28f)
            val endRamp = smooth(((1f - t) / 0.12f).coerceIn(0f, 1f))
            out.cardAlpha = envelope
            out.backdropScrim = 0.28f * envelope * (1f - u) * endRamp
            out.shadowStrength = 0.22f * (1f - u) * envelope * topClear * endRamp
            out.hairlineAlpha = envelope * topClear * endRamp
            out.driveMaskAlpha = true
            val wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive)
            if (wantIcon) {
                out.showIcon = envelope > 0.005f
                out.iconAlpha = envelope
                out.iconSize = pageMaskIcon(ctx, out.card) * (0.85f + 0.15f * u)
                out.iconCenterX = out.card.centerX()
                out.iconCenterY = out.card.centerY()
            }
        }
    }

    private object CenterScaleClose : CloseMotionStrategy {
        override val style = MotionStyle.CENTER_SCALE
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            // Subtle synchronous desktop depth recovery (0.94 -> 1.0), strictly full brightness.
            out.gridActive = true
            out.gridScale = 0.94f + 0.06f * p
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f
            out.useMinMaskAlpha = true

            // Simultaneous shrink (1.0 -> 0.70 around exact screen center) and continuous fade (1.0 -> 0.0)
            // with NO solid-opacity hold plateau; completely vanishes the exact moment it reaches 70%.
            val scale = 1.0f - 0.30f * p
            val pageAlpha = (1.0f - p).coerceIn(0f, 1f)
            setCenteredCard(ctx.width, ctx.height, scale, out.card)

            // Flush at t = 0 (0f unless keepConstantCornerRadius), easing smoothly toward userRadius.
            val targetRadius = ctx.userRadius.coerceAtLeast(0f)
            out.cornerRadius = if (ctx.keepConstantCornerRadius) targetRadius else targetRadius * p

            // Preserve status-bar zero-flash guarantee: strictly 0f at t = 0, gently modulated by detachment & pageAlpha.
            val startRamp = smooth((t / 0.12f).coerceIn(0f, 1f))
            val topClear = topEdgeClearance(out.card.top, ctx.dp, 28f)
            out.cardAlpha = pageAlpha
            out.backdropScrim = 0.28f * pageAlpha * startRamp
            out.shadowStrength = 0.22f * pageAlpha * p * topClear * startRamp
            out.hairlineAlpha = pageAlpha * topClear * startRamp
            out.driveMaskAlpha = true

            val wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive)
            if (wantIcon) {
                out.showIcon = pageAlpha > 0.005f
                out.iconAlpha = pageAlpha
                out.iconSize = pageMaskIcon(ctx, out.card) * scale
                out.iconCenterX = out.card.centerX()
                out.iconCenterY = out.card.centerY()
            }
        }
    }

    // =========================================================================
    // 4. VERTICAL_SLIDE — Fly in up (open) / Slide out down (close), desktop static
    // =========================================================================
    private object VerticalSlideOpen : OpenMotionStrategy {
        override val style = MotionStyle.VERTICAL_SLIDE
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val u = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            // Archived-proven full-height upward entry: sheet rises from fully below
            // the bottom edge to fill the screen; desktop stays completely stationary.
            val dy = ctx.height * (1f - u)
            out.card.set(0f, dy, ctx.width, dy + ctx.height)
            out.cornerRadius = if (ctx.keepConstantCornerRadius) ctx.userRadius.coerceAtLeast(0f)
            else ctx.userRadius * 4f * u * (1f - u)
            val envelope = min(1f, u * 9f)
            val topClear = topEdgeClearance(dy, ctx.dp, 36f)
            val endRamp = smooth(((1f - t) / 0.12f).coerceIn(0f, 1f))
            out.cardAlpha = envelope
            out.backdropScrim = 0.28f * envelope * (1f - u) * endRamp
            out.topEdgeShadowAlpha = envelope * topClear * endRamp
            out.hairlineAlpha = envelope * topClear * endRamp
            out.shadowStrength = 0.10f * (1f - u) * envelope * topClear * endRamp
            out.driveMaskAlpha = true
            val wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive)
            if (wantIcon) {
                out.showIcon = envelope > 0.005f
                out.iconAlpha = envelope
                out.iconSize = pageMaskIcon(ctx, out.card)
                out.iconCenterX = out.card.centerX()
                out.iconCenterY = out.card.centerY()
            }
        }
    }

    private object VerticalSlideClose : CloseMotionStrategy {
        override val style = MotionStyle.VERTICAL_SLIDE
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)

            // Desktop stays completely stationary (gridActive = false, scale = 1.0, alpha = 1.0).
            out.useMinMaskAlpha = true
            // Continuous downward sweep 0 -> +H; solid through the core slide (t <= 0.55),
            // time-linear fade across the final 45% matching VERTICAL_SLIDE Open's crisp tempo.
            val alpha = if (t <= 0.55f) 1f else (1f - smooth(((t - 0.55f) / 0.45f).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            val dy = ctx.height * p
            out.card.set(0f, dy, ctx.width, dy + ctx.height)
            out.cornerRadius = if (ctx.keepConstantCornerRadius) ctx.userRadius.coerceAtLeast(0f)
            else ctx.userRadius * 2.6f * p * (1f - p)
            // Ramp top-edge shadow, hairline, and scrim smoothly from 0 as sheet leaves status bar (y = 0).
            val startRamp = smooth((t / 0.12f).coerceIn(0f, 1f))
            val topClear = topEdgeClearance(dy, ctx.dp, 36f)
            out.cardAlpha = alpha
            out.topEdgeShadowAlpha = alpha * topClear * startRamp
            out.hairlineAlpha = alpha * topClear * startRamp
            out.backdropScrim = 0.28f * alpha * startRamp
            out.driveMaskAlpha = true
            val wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive)
            if (wantIcon) {
                out.showIcon = alpha > 0.005f
                out.iconAlpha = alpha
                out.iconSize = pageMaskIcon(ctx, out.card)
                out.iconCenterX = out.card.centerX()
                out.iconCenterY = out.card.centerY()
            }
        }
    }

    // =========================================================================
    // 5. FLIPPING_TILE & 6. FLIPPING_TILE_PRO — Icon-following + strict 90° anti-mirror 3D card flip
    // =========================================================================
    private val flippingOpen = FlippingTileOpen(MotionStyle.FLIPPING_TILE)
    private val flippingClose = FlippingTileClose(MotionStyle.FLIPPING_TILE)
    private val flippingProOpen = FlippingTileOpen(MotionStyle.FLIPPING_TILE_PRO)
    private val flippingProClose = FlippingTileClose(MotionStyle.FLIPPING_TILE_PRO)

    private class FlippingTileOpen(override val style: MotionStyle) : OpenMotionStrategy {
        private val pro = style == MotionStyle.FLIPPING_TILE_PRO
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val t = rawT.coerceIn(0f, 1f)
            // The direct variant changes face at half eased progress. The regular one
            // mixes in elapsed time so its first face stays visible for longer.
            val flipP = if (pro) p else lerp(t, p, 0.30f)

            out.gridActive = true
            out.gridScale = 1f - 0.06f * p
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true
                out.sourceTileAlpha = 0f
                setMorphCard(ctx, p, out.card)
                out.cornerRadius = openWindowRadius(ctx, p, 0.65f)
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(0.24f, 1f, p), out.card)
                out.cornerRadius = openWindowRadius(ctx, p, 0.65f)
            }
            val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
            out.cardAlpha = 1f
            out.shadowStrength = 0.20f * 4f * flipP * (1f - flipP) * topClear
            out.hairlineAlpha = topClear * smooth(((1f - flipP) / 0.10f).coerceIn(0f, 1f)) * smooth((flipP / 0.08f).coerceIn(0f, 1f))
            out.rotateMode = MotionFrame.ROTATE_CARD_CENTER
            out.cameraDistFactor = 12f

            // Strict 90° anti-mirror swap at flipP = 0.50:
            //   First half  [0.0, 0.5): 0° -> +90° (Physical Tile Front Face, never mirrored)
            //   Second half [0.5, 1.0]: -90° -> 0° (App Window Face: Layer A Mask + Layer B Icon above)
            if (flipP < 0.5f) {
                out.showingTileFront = true
                out.rotateYDeg = (flipP / 0.5f) * 90f
                if (ctx.iconAvailable) {
                    val baseIcon = tileIconSize(ctx)
                    val grow = if (ctx.hasSourceTile && ctx.tileRect.width() > 1f) {
                        (out.card.width() / ctx.tileRect.width()).coerceIn(1f, 2.2f)
                    } else 1f
                    out.showIcon = true
                    out.iconAlpha = 1f
                    out.iconSize = min(baseIcon * grow, min(out.card.width(), out.card.height()) * 0.68f)
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                }
            } else {
                out.showingTileFront = false
                val backP = ((flipP - 0.5f) / 0.5f).coerceIn(0f, 1f)
                out.rotateYDeg = -90f + backP * 90f
                val wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive)
                if (wantIcon) {
                    val backIconAlpha = when {
                        !ctx.openTileFade -> 1f
                        ctx.maskActive && pro -> 1f - smooth(((backP - 0.55f) / 0.45f).coerceIn(0f, 1f))
                            ctx.maskActive -> 1f - smooth(((backP - 0.58f) / 0.42f).coerceIn(0f, 1f))
                        else -> 1f - smooth(((backP - 0.72f) / 0.28f).coerceIn(0f, 1f))
                    }
                    out.showIcon = backIconAlpha > 0.005f
                    out.iconAlpha = backIconAlpha
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                    if (!ctx.maskActive) attachMaskOffIconBadge(ctx, out, backIconAlpha, out.iconSize * 1.32f)
                } else if (!ctx.maskActive) {
                    val a = 1f - smooth(((backP - 0.72f) / 0.28f).coerceIn(0f, 1f))
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                    attachMaskOffIconBadge(ctx, out, a, splashIconSize(ctx, out.card.width(), out.card.height()) * 1.25f)
                }
            }
        }
    }

    private class FlippingTileClose(override val style: MotionStyle) : CloseMotionStrategy {
        private val pro = style == MotionStyle.FLIPPING_TILE_PRO
        override fun evaluate(rawT: Float, easedP: Float, ctx: MotionContext, out: MotionFrame) {
            out.reset()
            val p = easedP.coerceIn(0f, 1f)
            val rem = 1f - p
            val t = rawT.coerceIn(0f, 1f)
            // Drive BOTH geometry and 3D rotation from the poised ease-in-out S-curve `p`:
            // frame t = 0.0 starts strictly at full screen (0,0,W,H) and rotationY = 0° with zero velocity spike!
            val flipP = p
            val handoff = landingHandoff(t)

            out.gridActive = true
            out.gridScale = 0.94f + 0.06f * p
            out.gridAlpha = 1f
            out.gridPivotX = 0.5f
            out.gridPivotY = 0.5f

            out.rotateMode = MotionFrame.ROTATE_CARD_CENTER
            out.cameraDistFactor = if (pro) 12f else 14f

            val wantBackIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive)

            if (ctx.hasSourceTile) {
                setMorphCard(ctx, rem, out.card)
                out.cornerRadius = closeWindowRadius(ctx, p, if (pro) 0.22f else 0.28f)
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.cardAlpha = if (ctx.tileSnapshotAvailable) 1f else handoff
                out.shadowStrength = 0.20f * 4f * flipP * (1f - flipP) * handoff * topClear
                out.hairlineAlpha = handoff * topClear * smooth((flipP / 0.10f).coerceIn(0f, 1f))

                out.hideSourceTile = t < 0.94f
                out.sourceTileAlpha = if (t < 0.94f) 0f else 1f
                out.sourceTileIconAlpha = 1f

                // Strict reverse 90° anti-mirror flip driven by poised S-curve:
                //   First half  [0.0, 0.5): 0° -> -90° (App Window Face: Layer A Mask + Layer B Icon)
                //   Second half [0.5, 1.0]: +90° -> 0° (Real Complete Tile Front Face flips into slot!)
                if (flipP < 0.5f) {
                    out.showingTileFront = false
                    out.rotateYDeg = -(flipP / 0.5f) * 90f
                    if (wantBackIcon) {
                        out.showIcon = true
                        out.iconAlpha = 1f
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                        out.iconCenterX = out.card.centerX()
                        out.iconCenterY = out.card.centerY()
                        if (!ctx.maskActive) attachMaskOffIconBadge(ctx, out, 1f, out.iconSize * 1.32f)
                    } else if (!ctx.maskActive) {
                        out.iconCenterX = out.card.centerX()
                        out.iconCenterY = out.card.centerY()
                        attachMaskOffIconBadge(ctx, out, 1f, splashIconSize(ctx, out.card.width(), out.card.height()) * 1.25f)
                    }
                } else {
                    out.showingTileFront = true
                    val backP = ((flipP - 0.5f) / 0.5f).coerceIn(0f, 1f)
                    out.rotateYDeg = 90f * (1f - backP)
                    if (ctx.tileSnapshotAvailable) {
                        out.showTileSnapshot = true
                        out.tileSnapshotAlpha = 1f
                        out.tileSnapshotInCard = true
                    } else if (ctx.iconAvailable) {
                        val destSize = tileIconSize(ctx)
                        val startSize = min(destSize * (if (pro) 1.24f else 1.35f), min(out.card.width(), out.card.height()) * 0.68f)
                        out.showIcon = handoff > 0.005f
                        out.iconAlpha = handoff
                        out.iconSize = lerp(startSize, destSize, if (pro) backP else smooth(backP))
                        val travel = if (pro) smooth((rem - .12f) / .38f) else 1f - smooth(backP)
                        out.iconCenterX = lerp(ctx.iconRect.centerX(), out.card.centerX(), travel)
                        out.iconCenterY = lerp(ctx.iconRect.centerY(), out.card.centerY(), travel)
                    }
                }
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.20f, p), out.card)
                out.cornerRadius = closeWindowRadius(ctx, p, 0.28f)
                out.cardAlpha = if (pro) 1f - smooth((t - .60f) / .40f)
                    else 1f - smooth(((t - 0.55f) / 0.45f).coerceIn(0f, 1f))
                val topClear = topEdgeClearance(out.card.top, ctx.dp, 24f)
                out.shadowStrength = 0.18f * 4f * flipP * (1f - flipP) * out.cardAlpha * topClear
                out.hairlineAlpha = out.cardAlpha * topClear * smooth((flipP / 0.10f).coerceIn(0f, 1f))
                if (flipP < 0.5f) {
                    out.showingTileFront = false
                    out.rotateYDeg = -(flipP / 0.5f) * 90f
                } else {
                    out.showingTileFront = true
                    out.rotateYDeg = 90f * (1f - ((flipP - 0.5f) / 0.5f))
                }
                if (wantBackIcon) {
                    out.showIcon = out.cardAlpha > 0.005f
                    out.iconAlpha = out.cardAlpha
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height())
                    out.iconCenterX = out.card.centerX()
                    out.iconCenterY = out.card.centerY()
                    if (!ctx.maskActive && !out.showingTileFront) {
                        attachMaskOffIconBadge(ctx, out, out.cardAlpha, out.iconSize * 1.30f)
                    }
                }
            }
        }
    }
}
