package zes.grh.core.anim;

import android.graphics.RectF;
import zes.grh.compat.Compat;

/**
 * All 6 Open and 6 Close motion evaluation strategies.
 * Strictly zero per-frame allocations.
 */
public final class MotionStrategies {
    private static final OpenMotionStrategy TRADITIONAL_OPEN = new TraditionalOpen();
    private static final CloseMotionStrategy TRADITIONAL_CLOSE = new TraditionalClose();
    private static final OpenMotionStrategy MODERN_OPEN = new ModernOpen();
    private static final CloseMotionStrategy MODERN_CLOSE = new ModernClose();
    private static final OpenMotionStrategy CENTER_SCALE_OPEN = new CenterScaleOpen();
    private static final CloseMotionStrategy CENTER_SCALE_CLOSE = new CenterScaleClose();
    private static final OpenMotionStrategy VERTICAL_SLIDE_OPEN = new VerticalSlideOpen();
    private static final CloseMotionStrategy VERTICAL_SLIDE_CLOSE = new VerticalSlideClose();
    private static final OpenMotionStrategy FLIPPING_OPEN = new FlippingTileOpen(MotionStyle.FLIPPING_TILE);
    private static final CloseMotionStrategy FLIPPING_CLOSE = new FlippingTileClose(MotionStyle.FLIPPING_TILE);
    private static final OpenMotionStrategy FLIPPING_PRO_OPEN = new FlippingTileOpen(MotionStyle.FLIPPING_TILE_PRO);
    private static final CloseMotionStrategy FLIPPING_PRO_CLOSE = new FlippingTileClose(MotionStyle.FLIPPING_TILE_PRO);

    private MotionStrategies() {}

    public static OpenMotionStrategy openFor(MotionStyle style) {
        switch (style) {
            case TRADITIONAL: return TRADITIONAL_OPEN;
            case MODERN: return MODERN_OPEN;
            case CENTER_SCALE: return CENTER_SCALE_OPEN;
            case VERTICAL_SLIDE: return VERTICAL_SLIDE_OPEN;
            case FLIPPING_TILE: return FLIPPING_OPEN;
            case FLIPPING_TILE_PRO:
            default: return FLIPPING_PRO_OPEN;
        }
    }

    public static CloseMotionStrategy closeFor(MotionStyle style) {
        switch (style) {
            case TRADITIONAL: return TRADITIONAL_CLOSE;
            case MODERN: return MODERN_CLOSE;
            case CENTER_SCALE: return CENTER_SCALE_CLOSE;
            case VERTICAL_SLIDE: return VERTICAL_SLIDE_CLOSE;
            case FLIPPING_TILE: return FLIPPING_CLOSE;
            case FLIPPING_TILE_PRO:
            default: return FLIPPING_PRO_CLOSE;
        }
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smooth(float t) {
        float c = Compat.clamp(t, 0f, 1f);
        return c * c * (3f - 2f * c);
    }

    /** Smooth top-edge clearance factor: strictly 0f at y <= 0 (status bar flush), ramping over spanDp. */
    private static float topEdgeClearance(float topPx, float dp, float spanDp) {
        if (topPx <= 0.5f) return 0f;
        float denom = Math.max(spanDp * dp, 1f);
        return smooth(Compat.clamp(topPx / denom, 0f, 1f));
    }

    /** Time-based final landing handoff (solid 1.0 through t = 0.88, smooth 12% melt onto resting tile). */
    private static float landingHandoff(float t) {
        return Compat.clamp(1f - smooth(Compat.clamp((t - 0.88f) / 0.12f, 0f, 1f)), 0f, 1f);
    }

    private static float tileIconSize(MotionContext ctx) {
        float fallback = Math.min(ctx.width, ctx.height) * 0.16f;
        if (ctx.hasSourceTile && !ctx.iconRect.isEmpty()) {
            return Math.max(Math.min(ctx.iconRect.width(), ctx.iconRect.height()), 1f);
        }
        return fallback;
    }

    private static float splashIconSize(MotionContext ctx, float cardW, float cardH) {
        float maxCard = Math.max(Math.min(cardW, cardH), 1f) * 0.64f;
        return Math.max(Math.min(Math.min(ctx.width, ctx.height) * 0.24f, maxCard), 1f);
    }

    /** Page-sheet icon size: user maskIconSizeDp, clamped to 65% of the current sheet. */
    private static float pageMaskIcon(MotionContext ctx, RectF card) {
        float target = Math.max(ctx.maskIconPx, 1f);
        float clamp = Math.max(Math.min(card.width(), card.height()), 0f) * 0.65f;
        return Math.max(Math.min(target, clamp), 1f);
    }

    private static void setCenteredCard(float w, float h, float scale, RectF dst) {
        float s = Math.max(scale, 0.01f);
        float hw = w * 0.5f * s;
        float hh = h * 0.5f * s;
        dst.set(w * 0.5f - hw, h * 0.5f - hh, w * 0.5f + hw, h * 0.5f + hh);
    }

    private static void setMorphCard(MotionContext ctx, float p, RectF dst) {
        if (p == 1f) {
            dst.set(0f, 0f, ctx.width, ctx.height);
            return;
        }
        if (p == 0f) {
            dst.set(ctx.tileRect);
            return;
        }
        float clamped = Compat.clamp(p, 0f, 1.05f);
        dst.set(
            lerp(ctx.tileRect.left, 0f, clamped),
            lerp(ctx.tileRect.top, 0f, clamped),
            lerp(ctx.tileRect.right, ctx.width, clamped),
            lerp(ctx.tileRect.bottom, ctx.height, clamped)
        );
    }

    /** Strictly user-driven open corner radius (honors 0dp sharp corners and keepConstantCornerRadius). */
    private static float openWindowRadius(MotionContext ctx, float u, float holdUntil) {
        float base = ctx.hasSourceTile
            ? lerp(ctx.tileRadius, ctx.userRadius, smooth(Compat.clamp(u / 0.35f, 0f, 1f)))
            : ctx.userRadius;
        if (ctx.keepConstantCornerRadius) return Math.max(base, 0f);
        float tail = Math.max(1f - holdUntil, 0.10f);
        float settle = 1f - smooth(Compat.clamp((u - holdUntil) / tail, 0f, 1f));
        return Math.max(base * settle, 0f);
    }

    /** Strictly user-driven close corner radius (honors 0dp sharp corners and keepConstantCornerRadius). */
    private static float closeWindowRadius(MotionContext ctx, float t, float popSpan) {
        float remT = Compat.clamp(1f - t, 0f, 1f);
        float base = ctx.hasSourceTile
            ? lerp(ctx.tileRadius, ctx.userRadius, smooth(Compat.clamp(remT / 0.35f, 0f, 1f)))
            : ctx.userRadius;
        if (ctx.keepConstantCornerRadius) return Math.max(base, 0f);
        float leavingFull = smooth(Compat.clamp(t / Math.max(popSpan, 0.08f), 0f, 1f));
        return Math.max(base * leavingFull, 0f);
    }

    /** Configure subtle compact rounded tile badge behind moving icon when Layer A mask is OFF. */
    private static void attachMaskOffIconBadge(MotionContext ctx, MotionFrame out, float alpha, float size) {
        if (ctx.maskActive || alpha <= 0.005f || size <= 1f) return;
        float clamped = Math.min(size, Math.min(ctx.width, ctx.height) * 0.42f);
        out.drawIconBadge = true;
        out.iconBadgeAlpha = Compat.clamp(alpha, 0f, 1f);
        out.iconBadgeSize = clamped;
        float r = (ctx.userRadius > 0.5f)
            ? Math.min(ctx.userRadius, clamped * 0.36f)
            : Math.min(ctx.tileRadius, clamped * 0.36f);
        out.iconBadgeRadius = Math.max(r, 0f);
    }

    /** Compute the real tile's zoomed screen rect in 1:1 lockstep with a desktop grid scale around (pivotX, pivotY). */
    private static void setZoomedTileRect(
        MotionContext ctx,
        float pivotX,
        float pivotY,
        float gridScale,
        RectF dst
    ) {
        dst.set(
            pivotX + (ctx.tileRect.left - pivotX) * gridScale,
            pivotY + (ctx.tileRect.top - pivotY) * gridScale,
            pivotX + (ctx.tileRect.right - pivotX) * gridScale,
            pivotY + (ctx.tileRect.bottom - pivotY) * gridScale
        );
    }

    // =========================================================================
    // 1. TRADITIONAL — Icon-following + deep spatial push-through zoom
    // =========================================================================
    private static final class TraditionalOpen implements OpenMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.TRADITIONAL;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1.06f);
            float u = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            out.wallpaperScale = 1f + 0.08f * u;
            out.gridActive = true;
            out.gridScale = 1f + 0.48f * Math.max(p, 0f);
            out.gridAlpha = Compat.clamp(1f - smooth(Compat.clamp((t - 0.25f) / 0.70f, 0f, 1f)), 0f, 1f);
            out.gridPivotX = ctx.hasSourceTile ? Compat.clamp(ctx.tileRect.centerX() / ctx.width, 0f, 1f) : 0.5f;
            out.gridPivotY = ctx.hasSourceTile ? Compat.clamp(ctx.tileRect.centerY() / ctx.height, 0f, 1f) : 0.5f;

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true;
                out.sourceTileAlpha = 0f;
                setMorphCard(ctx, p, out.card);
                out.cornerRadius = openWindowRadius(ctx, u, 0.52f);
                out.cardAlpha = 1f;
            } else {
                setCenteredCard(ctx.width, ctx.height, 0.24f + 0.76f * p, out.card);
                out.cornerRadius = openWindowRadius(ctx, u, 0.52f);
                out.cardAlpha = smooth(Compat.clamp(t / 0.22f, 0f, 1f));
            }
            float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
            out.shadowStrength = 0.14f * 4f * u * (1f - u) * topClear;
            out.hairlineAlpha = topClear
                * smooth(Compat.clamp((1f - u) / 0.12f, 0f, 1f))
                * smooth(Compat.clamp(u / 0.08f, 0f, 1f));

            boolean wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive);
            if (wantIcon) {
                float baseIcon = tileIconSize(ctx);
                float grow = (ctx.hasSourceTile && ctx.tileRect.width() > 1f)
                    ? Compat.clamp(out.card.width() / ctx.tileRect.width(), 1f, 3.0f)
                    : (1f + 1.2f * u);
                float iconFade = ctx.openTileFade
                    ? (1f - smooth(Compat.clamp((t - 0.72f) / 0.28f, 0f, 1f)))
                    : 1f;
                out.showIcon = iconFade > 0.005f;
                out.iconAlpha = iconFade * out.cardAlpha;
                out.iconSize = Math.min(baseIcon * grow, Math.min(out.card.width(), out.card.height()) * 0.68f);
                float ix0 = (ctx.hasSourceTile && !ctx.iconRect.isEmpty()) ? ctx.iconRect.centerX() : out.card.centerX();
                float iy0 = (ctx.hasSourceTile && !ctx.iconRect.isEmpty()) ? ctx.iconRect.centerY() : out.card.centerY();
                float moveT = lerp(t, u, 0.55f);
                out.iconCenterX = lerp(ix0, out.card.centerX(), smooth(moveT));
                out.iconCenterY = lerp(iy0, out.card.centerY(), smooth(moveT));
            }
        }
    }

    private static final class TraditionalClose implements CloseMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.TRADITIONAL;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float rem = 1f - p;
            float t = Compat.clamp(rawT, 0f, 1f);
            boolean wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive);
            float handoff = landingHandoff(t);

            if (ctx.hasSourceTile) {
                float anchorX = ctx.tileRect.centerX();
                float anchorY = ctx.tileRect.centerY();
                float gridScale = 1f + 0.48f * rem;
                out.wallpaperScale = 1f + 0.08f * rem;
                out.gridActive = true;
                out.gridScale = gridScale;
                out.gridAlpha = smooth(Compat.clamp(t / 0.68f, 0f, 1f));
                out.gridPivotX = Compat.clamp(anchorX / ctx.width, 0f, 1f);
                out.gridPivotY = Compat.clamp(anchorY / ctx.height, 0f, 1f);

                setMorphCard(ctx, rem, out.card);
                out.cornerRadius = closeWindowRadius(ctx, t, 0.24f);
                float winDissolve = ctx.tileSnapshotAvailable
                    ? Compat.clamp(1f - smooth(Compat.clamp((t - 0.16f) / 0.36f, 0f, 1f)), 0f, 1f)
                    : handoff;
                out.cardAlpha = winDissolve;
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.shadowStrength = 0.14f * 4f * t * (1f - t) * winDissolve * topClear;
                out.hairlineAlpha = winDissolve * topClear * smooth(Compat.clamp(t / 0.10f, 0f, 1f));

                if (ctx.tileSnapshotAvailable) {
                    // Carry the complete enlarged visual tile in 1:1 lockstep with desktop grid zoom back to 1.0x.
                    out.hideSourceTile = t < 0.94f;
                    out.sourceTileAlpha = (t < 0.94f) ? 0f : 1f;
                    out.sourceTileIconAlpha = 1f;
                    float snapIn = ctx.maskActive
                        ? smooth(Compat.clamp((t - 0.22f) / 0.26f, 0f, 1f))
                        : 1f;
                    setZoomedTileRect(ctx, anchorX, anchorY, gridScale, out.tileSnapshotRect);
                    out.tileSnapshotRadius = Math.max(ctx.tileRadius * gridScale, 0f);
                    out.tileSnapshotInCard = false;
                    out.showTileSnapshot = snapIn > 0.005f;
                    out.tileSnapshotAlpha = snapIn;
                    if (wantIcon && winDissolve > 0.02f) {
                        float iconFade = winDissolve * (1f - snapIn);
                        out.showIcon = iconFade > 0.005f;
                        out.iconAlpha = iconFade;
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                        out.iconCenterX = out.card.centerX();
                        out.iconCenterY = out.card.centerY();
                    }
                } else if (wantIcon) {
                    out.hideSourceTile = t < 0.88f;
                    out.sourceTileAlpha = (t < 0.88f) ? 0f : 1f;
                    out.sourceTileIconAlpha = 1f;
                    float reveal;
                    if (!ctx.closeTileFade) {
                        reveal = 1f;
                    } else if (ctx.maskActive) {
                        reveal = smooth(Compat.clamp(t / 0.14f, 0f, 1f));
                    } else {
                        reveal = lerp(0.35f, 1f, smooth(Compat.clamp(t / 0.14f, 0f, 1f)));
                    }
                    out.showIcon = reveal * handoff > 0.005f;
                    out.iconAlpha = reveal * handoff;
                    float destSize = tileIconSize(ctx);
                    float startSize = Math.min(destSize * 1.85f, Math.min(ctx.width, ctx.height) * 0.42f);
                    float moveT = lerp(t, p, 0.55f);
                    out.iconSize = lerp(startSize, destSize, smooth(moveT));
                    out.iconCenterX = lerp(out.card.centerX(), ctx.iconRect.centerX(), smooth(moveT));
                    out.iconCenterY = lerp(out.card.centerY(), ctx.iconRect.centerY(), smooth(moveT));
                } else {
                    out.hideSourceTile = t < 0.42f;
                    out.sourceTileAlpha = (t < 0.42f) ? 0f : 1f;
                    out.sourceTileIconAlpha = !ctx.closeTileFade
                        ? 1f
                        : smooth(Compat.clamp((t - 0.42f) / 0.46f, 0f, 1f));
                }
            } else {
                out.wallpaperScale = 1f + 0.06f * rem;
                out.gridActive = true;
                out.gridScale = 1f + 0.22f * rem;
                out.gridAlpha = smooth(Compat.clamp(t / 0.68f, 0f, 1f));
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.18f, p), out.card);
                out.cornerRadius = closeWindowRadius(ctx, t, 0.28f);
                out.cardAlpha = 1f - smooth(Compat.clamp((t - 0.52f) / 0.48f, 0f, 1f));
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.shadowStrength = 0.14f * 4f * t * (1f - t) * out.cardAlpha * topClear;
                out.hairlineAlpha = out.cardAlpha * topClear * smooth(Compat.clamp(t / 0.10f, 0f, 1f));
                if (wantIcon) {
                    out.showIcon = out.cardAlpha > 0.005f;
                    out.iconAlpha = out.cardAlpha;
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                }
            }
        }
    }

    // =========================================================================
    // 2. MODERN — Icon-following + dynamic rounded spring card
    // =========================================================================
    private static final class ModernOpen implements OpenMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.MODERN;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1.06f);
            float u = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            out.gridActive = true;
            out.gridScale = 1f - 0.06f * u;
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true;
                out.sourceTileAlpha = 0f;
                setMorphCard(ctx, p, out.card);
                out.cornerRadius = openWindowRadius(ctx, u, 0.65f);
                out.cardAlpha = 1f;
            } else {
                setCenteredCard(ctx.width, ctx.height, 0.22f + 0.78f * p, out.card);
                out.cornerRadius = openWindowRadius(ctx, u, 0.65f);
                out.cardAlpha = smooth(Compat.clamp(t / 0.20f, 0f, 1f));
            }
            float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
            out.shadowStrength = 0.18f * 4f * u * (1f - u) * topClear;
            out.hairlineAlpha = topClear
                * smooth(Compat.clamp((1f - u) / 0.12f, 0f, 1f))
                * smooth(Compat.clamp(u / 0.08f, 0f, 1f));

            boolean wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive);
            float ix0 = (ctx.hasSourceTile && !ctx.iconRect.isEmpty()) ? ctx.iconRect.centerX() : out.card.centerX();
            float iy0 = (ctx.hasSourceTile && !ctx.iconRect.isEmpty()) ? ctx.iconRect.centerY() : out.card.centerY();
            float moveT = lerp(t, u, 0.50f);
            float icx = lerp(ix0, out.card.centerX(), smooth(moveT));
            float icy = lerp(iy0, out.card.centerY(), smooth(moveT));
            float baseIcon = tileIconSize(ctx);
            float endFade = 1f - smooth(Compat.clamp((t - 0.74f) / 0.26f, 0f, 1f));

            if (wantIcon) {
                float iconFade = ctx.openTileFade ? endFade : 1f;
                float targetIcon = (ctx.maskActive && ctx.openTileFade)
                    ? Math.min(baseIcon * 1.35f, Math.min(out.card.width(), out.card.height()) * 0.68f)
                    : Math.max(baseIcon * 2.10f, splashIconSize(ctx, ctx.width, ctx.height));
                out.showIcon = iconFade > 0.005f;
                out.iconAlpha = iconFade * out.cardAlpha;
                out.iconSize = lerp(baseIcon, targetIcon, smooth(moveT));
                out.iconCenterX = icx;
                out.iconCenterY = icy;
                if (!ctx.maskActive) {
                    attachMaskOffIconBadge(ctx, out, iconFade * out.cardAlpha, out.iconSize * 1.32f);
                }
            } else if (!ctx.maskActive && ctx.hasSourceTile) {
                // Built-in widget with no icon bitmap: still visibly glide compact rounded badge when Mask is OFF.
                out.iconCenterX = icx;
                out.iconCenterY = icy;
                attachMaskOffIconBadge(
                    ctx, out, endFade,
                    lerp(Math.min(ctx.tileRect.width(), ctx.tileRect.height()),
                        Math.min(ctx.width, ctx.height) * 0.34f, smooth(moveT))
                );
            }
        }
    }

    private static final class ModernClose implements CloseMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.MODERN;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float rem = 1f - p;
            float t = Compat.clamp(rawT, 0f, 1f);
            boolean wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive);
            float handoff = landingHandoff(t);

            out.gridActive = true;
            out.gridScale = 1f - 0.06f * (1f - smooth(Compat.clamp(t / 0.85f, 0f, 1f)));
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;

            if (ctx.hasSourceTile) {
                float tW = ctx.tileRect.width();
                float tH = ctx.tileRect.height();
                float sizeP = (float) Math.pow(rem, 0.88);
                float curW = lerp(tW, ctx.width, sizeP);
                float curH = lerp(tH, ctx.height, sizeP);
                float arcLift = -Math.min(ctx.width, ctx.height) * 0.016f * 4f * t * (1f - t);
                float cx = lerp(ctx.tileRect.centerX(), ctx.width * 0.5f, rem);
                float cy = lerp(ctx.tileRect.centerY(), ctx.height * 0.5f, rem) + arcLift;
                out.card.set(cx - curW * 0.5f, cy - curH * 0.5f, cx + curW * 0.5f, cy + curH * 0.5f);
                out.cornerRadius = closeWindowRadius(ctx, t, 0.20f);
                out.cardAlpha = handoff;
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.shadowStrength = 0.18f * 4f * t * (1f - t) * handoff * topClear;
                out.hairlineAlpha = handoff * topClear * smooth(Compat.clamp(t / 0.10f, 0f, 1f));

                float moveT = lerp(t, p, 0.50f);
                float icx = lerp(ctx.width * 0.5f, ctx.iconRect.centerX(), smooth(moveT));
                float icy = lerp(ctx.height * 0.5f, ctx.iconRect.centerY(), smooth(moveT)) + arcLift;
                float destSize = tileIconSize(ctx);

                if (ctx.tileSnapshotAvailable) {
                    // Morph window surface smoothly into the real complete tile snapshot over t in [0.25, 0.72].
                    out.hideSourceTile = t < 0.94f;
                    out.sourceTileAlpha = (t < 0.94f) ? 0f : 1f;
                    out.sourceTileIconAlpha = 1f;
                    float snapIn = ctx.maskActive
                        ? smooth(Compat.clamp((t - 0.25f) / 0.47f, 0f, 1f))
                        : lerp(0.45f, 1f, smooth(Compat.clamp(t / 0.14f, 0f, 1f)));
                    out.showTileSnapshot = snapIn > 0.005f;
                    out.tileSnapshotAlpha = snapIn;
                    out.tileSnapshotInCard = true;
                    out.cardAlpha = ctx.maskActive
                        ? (1f - smooth(Compat.clamp((t - 0.55f) / 0.35f, 0f, 1f)))
                        : 0f;
                    if (wantIcon && ctx.maskActive && snapIn < 0.96f) {
                        float iconFade = (1f - snapIn) * out.cardAlpha;
                        out.showIcon = iconFade > 0.005f;
                        out.iconAlpha = iconFade;
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                        out.iconCenterX = out.card.centerX();
                        out.iconCenterY = out.card.centerY();
                    }
                } else if (wantIcon) {
                    out.hideSourceTile = t < 0.88f;
                    out.sourceTileAlpha = (t < 0.88f) ? 0f : 1f;
                    out.sourceTileIconAlpha = 1f;
                    float reveal;
                    if (!ctx.closeTileFade) {
                        reveal = 1f;
                    } else if (ctx.maskActive) {
                        reveal = smooth(Compat.clamp(t / 0.14f, 0f, 1f));
                    } else {
                        reveal = lerp(0.35f, 1f, smooth(Compat.clamp(t / 0.14f, 0f, 1f)));
                    }
                    out.showIcon = reveal * handoff > 0.005f;
                    out.iconAlpha = reveal * handoff;
                    float startSize = ctx.maskActive
                        ? Math.min(destSize * 1.40f, Math.min(out.card.width(), out.card.height()) * 0.68f)
                        : Math.max(destSize * 2.10f, splashIconSize(ctx, ctx.width, ctx.height));
                    out.iconSize = lerp(startSize, destSize, smooth(moveT));
                    if (ctx.maskActive) {
                        float travel = smooth(Compat.clamp(1f - t / 0.88f, 0f, 1f));
                        out.iconCenterX = lerp(ctx.iconRect.centerX(), out.card.centerX(), travel);
                        out.iconCenterY = lerp(ctx.iconRect.centerY(), out.card.centerY(), travel);
                    } else {
                        out.iconCenterX = icx;
                        out.iconCenterY = icy;
                        attachMaskOffIconBadge(ctx, out, reveal * handoff, out.iconSize * 1.32f);
                    }
                } else if (!ctx.maskActive) {
                    out.hideSourceTile = t < 0.88f;
                    out.sourceTileAlpha = (t < 0.88f) ? 0f : 1f;
                    out.iconCenterX = icx;
                    out.iconCenterY = icy;
                    attachMaskOffIconBadge(
                        ctx, out, handoff,
                        lerp(Math.min(ctx.width, ctx.height) * 0.34f, Math.min(tW, tH), smooth(moveT))
                    );
                } else {
                    out.hideSourceTile = t < 0.38f;
                    out.sourceTileAlpha = (t < 0.38f) ? 0f : 1f;
                    out.sourceTileIconAlpha = !ctx.closeTileFade
                        ? 1f
                        : smooth(Compat.clamp((t - 0.38f) / 0.48f, 0f, 1f));
                }
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.16f, p), out.card);
                out.cornerRadius = closeWindowRadius(ctx, t, 0.28f);
                out.cardAlpha = 1f - smooth(Compat.clamp((t - 0.55f) / 0.45f, 0f, 1f));
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.shadowStrength = 0.16f * 4f * t * (1f - t) * out.cardAlpha * topClear;
                out.hairlineAlpha = out.cardAlpha * topClear * smooth(Compat.clamp(t / 0.10f, 0f, 1f));
                if (wantIcon) {
                    out.showIcon = out.cardAlpha > 0.005f;
                    out.iconAlpha = out.cardAlpha;
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                    if (!ctx.maskActive) {
                        attachMaskOffIconBadge(ctx, out, out.cardAlpha, out.iconSize * 1.30f);
                    }
                }
            }
        }
    }

    // =========================================================================
    // 3. CENTER_SCALE — Screen-center expand (open) / 100%->70% simultaneous shrink & fade (close)
    // =========================================================================
    private static final class CenterScaleOpen implements OpenMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.CENTER_SCALE;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float u = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            // Gentle centered desktop recede (1.0 -> 0.94); strictly full brightness.
            out.gridActive = true;
            out.gridScale = 1f - 0.06f * u;
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;

            // Crisp center bloom: 0.22 -> 1.0 around exact (W/2, H/2).
            float scale = lerp(0.22f, 1.0f, u);
            setCenteredCard(ctx.width, ctx.height, scale, out.card);
            out.cornerRadius = ctx.keepConstantCornerRadius
                ? Math.max(ctx.userRadius, 0f)
                : ctx.userRadius * 3.2f * u * (1f - u);
            float envelope = smooth(Compat.clamp(t / 0.30f, 0f, 1f));
            float topClear = topEdgeClearance(out.card.top, ctx.dp, 28f);
            float endRamp = smooth(Compat.clamp((1f - t) / 0.12f, 0f, 1f));
            out.cardAlpha = envelope;
            out.backdropScrim = 0.28f * envelope * (1f - u) * endRamp;
            out.shadowStrength = 0.22f * (1f - u) * envelope * topClear * endRamp;
            out.hairlineAlpha = envelope * topClear * endRamp;
            out.driveMaskAlpha = true;
            boolean wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive);
            if (wantIcon) {
                out.showIcon = envelope > 0.005f;
                out.iconAlpha = envelope;
                out.iconSize = pageMaskIcon(ctx, out.card) * (0.85f + 0.15f * u);
                out.iconCenterX = out.card.centerX();
                out.iconCenterY = out.card.centerY();
            }
        }
    }

    private static final class CenterScaleClose implements CloseMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.CENTER_SCALE;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            // Subtle synchronous desktop depth recovery (0.94 -> 1.0), strictly full brightness.
            out.gridActive = true;
            out.gridScale = 0.94f + 0.06f * p;
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;
            out.useMinMaskAlpha = true;

            // Simultaneous shrink (1.0 -> 0.70 around exact screen center) and continuous fade (1.0 -> 0.0)
            // with NO solid-opacity hold plateau; completely vanishes the exact moment it reaches 70%.
            float scale = 1.0f - 0.30f * p;
            float pageAlpha = Compat.clamp(1.0f - p, 0f, 1f);
            setCenteredCard(ctx.width, ctx.height, scale, out.card);

            // Flush at t = 0 (0f unless keepConstantCornerRadius), easing smoothly toward userRadius.
            float targetRadius = Math.max(ctx.userRadius, 0f);
            out.cornerRadius = ctx.keepConstantCornerRadius ? targetRadius : targetRadius * p;

            // Preserve status-bar zero-flash guarantee: strictly 0f at t = 0, gently modulated by detachment & pageAlpha.
            float startRamp = smooth(Compat.clamp(t / 0.12f, 0f, 1f));
            float topClear = topEdgeClearance(out.card.top, ctx.dp, 28f);
            out.cardAlpha = pageAlpha;
            out.backdropScrim = 0.28f * pageAlpha * startRamp;
            out.shadowStrength = 0.22f * pageAlpha * p * topClear * startRamp;
            out.hairlineAlpha = pageAlpha * topClear * startRamp;
            out.driveMaskAlpha = true;

            boolean wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive);
            if (wantIcon) {
                out.showIcon = pageAlpha > 0.005f;
                out.iconAlpha = pageAlpha;
                out.iconSize = pageMaskIcon(ctx, out.card) * scale;
                out.iconCenterX = out.card.centerX();
                out.iconCenterY = out.card.centerY();
            }
        }
    }

    // =========================================================================
    // 4. VERTICAL_SLIDE — Fly in up (open) / Slide out down (close), desktop static
    // =========================================================================
    private static final class VerticalSlideOpen implements OpenMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.VERTICAL_SLIDE;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float u = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            // Full-height upward entry: sheet rises from fully below
            // the bottom edge to fill the screen; desktop stays completely stationary.
            float dy = ctx.height * (1f - u);
            out.card.set(0f, dy, ctx.width, dy + ctx.height);
            out.cornerRadius = ctx.keepConstantCornerRadius
                ? Math.max(ctx.userRadius, 0f)
                : ctx.userRadius * 4f * u * (1f - u);
            float envelope = Math.min(1f, u * 9f);
            float topClear = topEdgeClearance(dy, ctx.dp, 36f);
            float endRamp = smooth(Compat.clamp((1f - t) / 0.12f, 0f, 1f));
            out.cardAlpha = envelope;
            out.backdropScrim = 0.28f * envelope * (1f - u) * endRamp;
            out.topEdgeShadowAlpha = envelope * topClear * endRamp;
            out.hairlineAlpha = envelope * topClear * endRamp;
            out.shadowStrength = 0.10f * (1f - u) * envelope * topClear * endRamp;
            out.driveMaskAlpha = true;
            boolean wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive);
            if (wantIcon) {
                out.showIcon = envelope > 0.005f;
                out.iconAlpha = envelope;
                out.iconSize = pageMaskIcon(ctx, out.card);
                out.iconCenterX = out.card.centerX();
                out.iconCenterY = out.card.centerY();
            }
        }
    }

    private static final class VerticalSlideClose implements CloseMotionStrategy {
        @Override
        public MotionStyle getStyle() {
            return MotionStyle.VERTICAL_SLIDE;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);

            // Desktop stays completely stationary (gridActive = false, scale = 1.0, alpha = 1.0).
            out.useMinMaskAlpha = true;
            // Continuous downward sweep 0 -> +H; solid through the core slide (t <= 0.55),
            // time-linear fade across the final 45% matching VERTICAL_SLIDE Open's crisp tempo.
            float alpha = (t <= 0.55f)
                ? 1f
                : Compat.clamp(1f - smooth(Compat.clamp((t - 0.55f) / 0.45f, 0f, 1f)), 0f, 1f);
            float dy = ctx.height * p;
            out.card.set(0f, dy, ctx.width, dy + ctx.height);
            out.cornerRadius = ctx.keepConstantCornerRadius
                ? Math.max(ctx.userRadius, 0f)
                : ctx.userRadius * 2.6f * p * (1f - p);
            // Ramp top-edge shadow, hairline, and scrim smoothly from 0 as sheet leaves status bar (y = 0).
            float startRamp = smooth(Compat.clamp(t / 0.12f, 0f, 1f));
            float topClear = topEdgeClearance(dy, ctx.dp, 36f);
            out.cardAlpha = alpha;
            out.topEdgeShadowAlpha = alpha * topClear * startRamp;
            out.hairlineAlpha = alpha * topClear * startRamp;
            out.backdropScrim = 0.28f * alpha * startRamp;
            out.driveMaskAlpha = true;
            boolean wantIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive);
            if (wantIcon) {
                out.showIcon = alpha > 0.005f;
                out.iconAlpha = alpha;
                out.iconSize = pageMaskIcon(ctx, out.card);
                out.iconCenterX = out.card.centerX();
                out.iconCenterY = out.card.centerY();
            }
        }
    }

    // =========================================================================
    // 5. FLIPPING_TILE & 6. FLIPPING_TILE_PRO — Icon-following + strict 90° anti-mirror 3D card flip
    // =========================================================================
    private static final class FlippingTileOpen implements OpenMotionStrategy {
        private final MotionStyle style;
        private final boolean pro;

        FlippingTileOpen(MotionStyle style) {
            this.style = style;
            this.pro = (style == MotionStyle.FLIPPING_TILE_PRO);
        }

        @Override
        public MotionStyle getStyle() {
            return style;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float t = Compat.clamp(rawT, 0f, 1f);
            // The direct variant changes face at half eased progress. The regular one
            // mixes in elapsed time so its first face stays visible for longer.
            float flipP = pro ? p : lerp(t, p, 0.30f);

            out.gridActive = true;
            out.gridScale = 1f - 0.06f * p;
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;

            if (ctx.hasSourceTile) {
                out.hideSourceTile = true;
                out.sourceTileAlpha = 0f;
                setMorphCard(ctx, p, out.card);
                out.cornerRadius = openWindowRadius(ctx, p, 0.65f);
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(0.24f, 1f, p), out.card);
                out.cornerRadius = openWindowRadius(ctx, p, 0.65f);
            }
            float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
            out.cardAlpha = 1f;
            out.shadowStrength = 0.20f * 4f * flipP * (1f - flipP) * topClear;
            out.hairlineAlpha = topClear
                * smooth(Compat.clamp((1f - flipP) / 0.10f, 0f, 1f))
                * smooth(Compat.clamp(flipP / 0.08f, 0f, 1f));
            out.rotateMode = MotionFrame.ROTATE_CARD_CENTER;
            out.cameraDistFactor = 12f;

            // Strict 90-degree anti-mirror swap at flipP = 0.50:
            //   First half  [0.0, 0.5): 0 deg -> +90 deg (Physical Tile Front Face, never mirrored)
            //   Second half [0.5, 1.0]: -90 deg -> 0 deg (App Window Face: Layer A Mask + Layer B Icon above)
            if (flipP < 0.5f) {
                out.showingTileFront = true;
                out.rotateYDeg = (flipP / 0.5f) * 90f;
                if (ctx.iconAvailable) {
                    float baseIcon = tileIconSize(ctx);
                    float grow = (ctx.hasSourceTile && ctx.tileRect.width() > 1f)
                        ? Compat.clamp(out.card.width() / ctx.tileRect.width(), 1f, 2.2f)
                        : 1f;
                    out.showIcon = true;
                    out.iconAlpha = 1f;
                    out.iconSize = Math.min(baseIcon * grow, Math.min(out.card.width(), out.card.height()) * 0.68f);
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                }
            } else {
                out.showingTileFront = false;
                float backP = Compat.clamp((flipP - 0.5f) / 0.5f, 0f, 1f);
                out.rotateYDeg = -90f + backP * 90f;
                boolean wantIcon = ctx.iconAvailable && (ctx.overlayIcon || !ctx.maskActive);
                if (wantIcon) {
                    float backIconAlpha;
                    if (!ctx.openTileFade) {
                        backIconAlpha = 1f;
                    } else if (ctx.maskActive && pro) {
                        backIconAlpha = 1f - smooth(Compat.clamp((backP - 0.55f) / 0.45f, 0f, 1f));
                    } else if (ctx.maskActive) {
                        backIconAlpha = 1f - smooth(Compat.clamp((backP - 0.58f) / 0.42f, 0f, 1f));
                    } else {
                        backIconAlpha = 1f - smooth(Compat.clamp((backP - 0.72f) / 0.28f, 0f, 1f));
                    }
                    out.showIcon = backIconAlpha > 0.005f;
                    out.iconAlpha = backIconAlpha;
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                    if (!ctx.maskActive) {
                        attachMaskOffIconBadge(ctx, out, backIconAlpha, out.iconSize * 1.32f);
                    }
                } else if (!ctx.maskActive) {
                    float a = 1f - smooth(Compat.clamp((backP - 0.72f) / 0.28f, 0f, 1f));
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                    attachMaskOffIconBadge(
                        ctx, out, a,
                        splashIconSize(ctx, out.card.width(), out.card.height()) * 1.25f
                    );
                }
            }
        }
    }

    private static final class FlippingTileClose implements CloseMotionStrategy {
        private final MotionStyle style;
        private final boolean pro;

        FlippingTileClose(MotionStyle style) {
            this.style = style;
            this.pro = (style == MotionStyle.FLIPPING_TILE_PRO);
        }

        @Override
        public MotionStyle getStyle() {
            return style;
        }

        @Override
        public void evaluate(float rawT, float easedP, MotionContext ctx, MotionFrame out) {
            out.reset();
            float p = Compat.clamp(easedP, 0f, 1f);
            float rem = 1f - p;
            float t = Compat.clamp(rawT, 0f, 1f);
            // Drive BOTH geometry and 3D rotation from the poised ease-in-out S-curve p:
            // frame t = 0.0 starts strictly at full screen (0,0,W,H) and rotationY = 0 deg with zero velocity spike.
            float flipP = p;
            float handoff = landingHandoff(t);

            out.gridActive = true;
            out.gridScale = 0.94f + 0.06f * p;
            out.gridAlpha = 1f;
            out.gridPivotX = 0.5f;
            out.gridPivotY = 0.5f;

            out.rotateMode = MotionFrame.ROTATE_CARD_CENTER;
            out.cameraDistFactor = pro ? 12f : 14f;

            boolean wantBackIcon = ctx.iconAvailable && (ctx.closeOverlayIcon || !ctx.maskActive);

            if (ctx.hasSourceTile) {
                setMorphCard(ctx, rem, out.card);
                out.cornerRadius = closeWindowRadius(ctx, p, pro ? 0.22f : 0.28f);
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.cardAlpha = ctx.tileSnapshotAvailable ? 1f : handoff;
                out.shadowStrength = 0.20f * 4f * flipP * (1f - flipP) * handoff * topClear;
                out.hairlineAlpha = handoff * topClear * smooth(Compat.clamp(flipP / 0.10f, 0f, 1f));

                out.hideSourceTile = t < 0.94f;
                out.sourceTileAlpha = (t < 0.94f) ? 0f : 1f;
                out.sourceTileIconAlpha = 1f;

                // Strict reverse 90-degree anti-mirror flip driven by poised S-curve:
                //   First half  [0.0, 0.5): 0 deg -> -90 deg (App Window Face: Layer A Mask + Layer B Icon)
                //   Second half [0.5, 1.0]: +90 deg -> 0 deg (Real Complete Tile Front Face flips into slot)
                if (flipP < 0.5f) {
                    out.showingTileFront = false;
                    out.rotateYDeg = -(flipP / 0.5f) * 90f;
                    if (wantBackIcon) {
                        out.showIcon = true;
                        out.iconAlpha = 1f;
                        out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                        out.iconCenterX = out.card.centerX();
                        out.iconCenterY = out.card.centerY();
                        if (!ctx.maskActive) {
                            attachMaskOffIconBadge(ctx, out, 1f, out.iconSize * 1.32f);
                        }
                    } else if (!ctx.maskActive) {
                        out.iconCenterX = out.card.centerX();
                        out.iconCenterY = out.card.centerY();
                        attachMaskOffIconBadge(
                            ctx, out, 1f,
                            splashIconSize(ctx, out.card.width(), out.card.height()) * 1.25f
                        );
                    }
                } else {
                    out.showingTileFront = true;
                    float backP = Compat.clamp((flipP - 0.5f) / 0.5f, 0f, 1f);
                    out.rotateYDeg = 90f * (1f - backP);
                    if (ctx.tileSnapshotAvailable) {
                        out.showTileSnapshot = true;
                        out.tileSnapshotAlpha = 1f;
                        out.tileSnapshotInCard = true;
                    } else if (ctx.iconAvailable) {
                        float destSize = tileIconSize(ctx);
                        float startSize = Math.min(
                            destSize * (pro ? 1.24f : 1.35f),
                            Math.min(out.card.width(), out.card.height()) * 0.68f
                        );
                        out.showIcon = handoff > 0.005f;
                        out.iconAlpha = handoff;
                        out.iconSize = lerp(startSize, destSize, pro ? backP : smooth(backP));
                        float travel = pro ? smooth((rem - 0.12f) / 0.38f) : (1f - smooth(backP));
                        out.iconCenterX = lerp(ctx.iconRect.centerX(), out.card.centerX(), travel);
                        out.iconCenterY = lerp(ctx.iconRect.centerY(), out.card.centerY(), travel);
                    }
                }
            } else {
                setCenteredCard(ctx.width, ctx.height, lerp(1f, 0.20f, p), out.card);
                out.cornerRadius = closeWindowRadius(ctx, p, 0.28f);
                out.cardAlpha = pro
                    ? (1f - smooth((t - 0.60f) / 0.40f))
                    : (1f - smooth(Compat.clamp((t - 0.55f) / 0.45f, 0f, 1f)));
                float topClear = topEdgeClearance(out.card.top, ctx.dp, 24f);
                out.shadowStrength = 0.18f * 4f * flipP * (1f - flipP) * out.cardAlpha * topClear;
                out.hairlineAlpha = out.cardAlpha * topClear * smooth(Compat.clamp(flipP / 0.10f, 0f, 1f));
                if (flipP < 0.5f) {
                    out.showingTileFront = false;
                    out.rotateYDeg = -(flipP / 0.5f) * 90f;
                } else {
                    out.showingTileFront = true;
                    out.rotateYDeg = 90f * (1f - ((flipP - 0.5f) / 0.5f));
                }
                if (wantBackIcon) {
                    out.showIcon = out.cardAlpha > 0.005f;
                    out.iconAlpha = out.cardAlpha;
                    out.iconSize = splashIconSize(ctx, out.card.width(), out.card.height());
                    out.iconCenterX = out.card.centerX();
                    out.iconCenterY = out.card.centerY();
                    if (!ctx.maskActive && !out.showingTileFront) {
                        attachMaskOffIconBadge(ctx, out, out.cardAlpha, out.iconSize * 1.30f);
                    }
                }
            }
        }
    }
}
