package zes.grh.core.anim;

import android.graphics.Bitmap;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.animation.Interpolator;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;

/**
 * Zero-allocation Layer A (independent solid-color transition surface) + Layer B (independent
 * icon & tile motion) renderer, plus unlock tile entrance transforms.
 * All frame geometry is delegated cleanly to {@link MotionStrategies}.
 */
public final class MotionScene {
    private static final RectF ENTER_LAYER_RECT = new RectF();

    private final RectF tile = new RectF();
    private final RectF iconBox = new RectF();
    private final RectF shadowFrame = new RectF();
    private final RectF iconFrame = new RectF();
    private final Path clipPath = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrimPaint = new Paint();
    private final Camera camera = new Camera();
    private final Matrix perspective = new Matrix();

    public final MotionContext ctx = new MotionContext();
    public final MotionFrame frame = new MotionFrame();
    private Bitmap icon = null;
    private Bitmap tileSnapshot = null;

    public int surface = 0xfff8f9fa;
    public int tileSurface = 0xfff8f9fa;
    public int accent = 0xff5482b8;
    public float fromRadius = 0f;

    public MotionScene() {
        strokePaint.setStyle(Paint.Style.STROKE);
        // Fixed shader, scaled to the current density by the canvas, including miniature previews.
        topEdgePaint.setShader(new LinearGradient(
            0f, -1f, 0f, 0f, 0x00000000, 0x26000000, Shader.TileMode.CLAMP
        ));
    }

    public boolean hasSource() {
        return !tile.isEmpty();
    }

    public void source(RectF rect, RectF iconRect, Bitmap bitmap, float w, float h) {
        if (w <= 0f || h <= 0f || rect == null || rect.isEmpty()) {
            clearSource();
            return;
        }
        tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h);
        RectF glyph = (iconRect == null || iconRect.isEmpty()) ? rect : iconRect;
        iconBox.set(glyph.left / w, glyph.top / h, glyph.right / w, glyph.bottom / h);
        icon = (bitmap != null && !bitmap.isRecycled()) ? bitmap : null;
    }

    /** Refresh destination bounds on resume (e.g. after scrolling or orientation change). */
    public void updateDestination(RectF rect, RectF iconRect, float w, float h, float radius) {
        if (w <= 0f || h <= 0f || rect == null || rect.isEmpty()) {
            tile.setEmpty();
            return;
        }
        if (iconRect != null && !iconRect.isEmpty()) {
            tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h);
            iconBox.set(iconRect.left / w, iconRect.top / h, iconRect.right / w, iconRect.bottom / h);
        } else {
            float oldW = tile.width();
            float oldH = tile.height();
            if (oldW > 0f && oldH > 0f && !iconBox.isEmpty()) {
                float relL = (iconBox.left - tile.left) / oldW;
                float relT = (iconBox.top - tile.top) / oldH;
                float relR = (iconBox.right - tile.left) / oldW;
                float relB = (iconBox.bottom - tile.top) / oldH;
                tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h);
                iconBox.set(
                    tile.left + tile.width() * relL,
                    tile.top + tile.height() * relT,
                    tile.left + tile.width() * relR,
                    tile.top + tile.height() * relB
                );
            } else {
                tile.set(rect.left / w, rect.top / h, rect.right / w, rect.bottom / h);
                iconBox.set(tile);
            }
        }
        fromRadius = Math.min(radius, Math.min(rect.width(), rect.height()) * 0.5f);
    }

    /** Clear tile/icon geometry bounds while keeping the icon bitmap intact. */
    public void clearBounds() {
        tile.setEmpty();
        iconBox.setEmpty();
    }

    public void clearSource() {
        tile.setEmpty();
        iconBox.setEmpty();
        icon = null;
        tileSnapshot = null;
    }

    public void release() {
        icon = null;
        tileSnapshot = null;
    }

    public void setIcon(Bitmap bitmap) {
        icon = (bitmap != null && !bitmap.isRecycled()) ? bitmap : null;
    }

    public void setTileSnapshot(Bitmap bitmap) {
        tileSnapshot = (bitmap != null && !bitmap.isRecycled()) ? bitmap : null;
    }

    public float tileCx(int width) {
        return (tile.isEmpty() ? 0.5f : tile.centerX()) * width;
    }

    public float tileCy(int height) {
        return (tile.isEmpty() ? 0.5f : tile.centerY()) * height;
    }

    /** Populate {@link #frame} from the active open/close strategy without allocating (preview=false). */
    public MotionFrame evaluate(
        float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP
    ) {
        return evaluate(w, h, dp, spec, opening, rawT, easedP, false);
    }

    /** Populate {@link #frame} from the active open/close strategy without allocating. */
    public MotionFrame evaluate(
        float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP, boolean preview
    ) {
        ctx.width = w;
        ctx.height = h;
        ctx.dp = dp;
        ctx.tileRadius = fromRadius;
        ctx.userRadius = spec.radius * dp;
        ctx.maskIconPx = spec.maskIconSizeDp * dp;
        ctx.hasSourceTile = !tile.isEmpty();
        if (ctx.hasSourceTile) {
            ctx.tileRect.set(tile.left * w, tile.top * h, tile.right * w, tile.bottom * h);
            if (iconBox.isEmpty()) {
                ctx.iconRect.set(ctx.tileRect);
            } else {
                ctx.iconRect.set(iconBox.left * w, iconBox.top * h, iconBox.right * w, iconBox.bottom * h);
            }
        } else {
            ctx.tileRect.setEmpty();
            ctx.iconRect.setEmpty();
        }
        Bitmap image = (icon != null && !icon.isRecycled()) ? icon : null;
        ctx.iconAvailable = image != null || preview;
        ctx.tileSnapshotAvailable = !preview && tileSnapshot != null && !tileSnapshot.isRecycled();
        ctx.openTileFade = spec.openTileFade;
        ctx.closeTileFade = spec.closeTileFade;
        ctx.overlayIcon = spec.showIconOnOpenMask;
        ctx.closeOverlayIcon = spec.showIconOnCloseMask;
        ctx.customCurve = spec.customCurve;
        ctx.keepConstantCornerRadius = spec.keepConstantCornerRadius;
        ctx.maskActive = opening ? spec.openMaskEnabled : spec.closeMaskEnabled;

        if (opening) {
            MotionStrategies.openFor(spec.openStyle).evaluate(rawT, easedP, ctx, frame);
        } else {
            MotionStrategies.closeFor(spec.effectiveCloseStyle()).evaluate(rawT, easedP, ctx, frame);
        }
        // A snapshot includes its own glyph. Suppress only the floating foreground,
        // never the real card returning to the grid.
        boolean showIconMask = opening ? spec.showIconOnOpenMask : spec.showIconOnCloseMask;
        if (ctx.maskActive && !showIconMask) {
            frame.showIcon = false;
            frame.iconAlpha = 0f;
        }
        // maskIconSizeDp: on the expanded mask surface, tile-following styles adopt the
        // user size smoothly from the tile's native bounds at contact (zero snap/pop).
        if (!frame.driveMaskAlpha && frame.showIcon && frame.iconSize > 0.5f && ctx.maskIconPx > 0f
            && frame.card.width() > 0.5f && frame.card.height() > 0.5f) {
            float target = Math.max(
                Math.min(ctx.maskIconPx, Math.min(frame.card.width(), frame.card.height()) * 0.65f),
                1f
            );
            float coverage = Compat.clamp(opening ? easedP : (1f - easedP), 0f, 1f);
            frame.iconSize += (target - frame.iconSize) * coverage;
        }
        return frame;
    }

    /** Apply pre-allocated 3D Camera perspective around card center Y axis. */
    private void applyCardPerspective(Canvas c, MotionFrame f, float w) {
        if (f.rotateMode == MotionFrame.ROTATE_NONE || Math.abs(f.rotateYDeg) <= 0.05f) return;
        float camZ = Math.max(f.cameraDistFactor * w / 72f, 14f);
        Compat.setCameraLocation(camera, 0f, 0f, -camZ);
        camera.save();
        camera.rotateY(f.rotateYDeg);
        camera.getMatrix(perspective);
        camera.restore();
        float pivotX = f.card.centerX();
        float pivotY = f.card.centerY();
        c.translate(pivotX, pivotY);
        c.concat(perspective);
        c.translate(-pivotX, -pivotY);
    }

    /** Layer A overload with default preview=false. */
    public void drawMaskSurface(
        Canvas c, float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP, float maskEnvelope
    ) {
        drawMaskSurface(c, w, h, dp, spec, opening, rawT, easedP, maskEnvelope, false);
    }

    /**
     * Layer A — Strictly Independent Transition Mask Surface Layer.
     * Renders ONLY the solid-color app window fill / transition curtain in the user-configured
     * {@link #surface} color (or active theme surface), shaped to the animated card geometry and corners
     * (honoring {@link MotionSpec#keepConstantCornerRadius}), modulated solely by {@code maskEnvelope} (0..1)
     * from the independent mask animator.
     * Draws ZERO pixels when {@code maskEnvelope <= 0.002f} (or when the open/close mask toggle is OFF).
     */
    public void drawMaskSurface(
        Canvas c, float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP, float maskEnvelope, boolean preview
    ) {
        if (w <= 0f || h <= 0f) return;
        MotionFrame f = evaluate(w, h, dp, spec, opening, rawT, easedP, preview);

        // Page-sheet presets (CENTER_SCALE / VERTICAL_SLIDE) drive their own solid alpha;
        // the fast mask envelope must never melt them early.
        float effectiveAlpha;
        if (f.driveMaskAlpha) {
            effectiveAlpha = Compat.clamp(f.cardAlpha, 0f, 1f);
        } else if (f.useMinMaskAlpha) {
            effectiveAlpha = Compat.clamp(Math.min(f.cardAlpha, maskEnvelope), 0f, 1f);
        } else {
            effectiveAlpha = Compat.clamp(f.cardAlpha * maskEnvelope, 0f, 1f);
        }
        if (maskEnvelope <= 0.002f && !f.driveMaskAlpha) return;
        if (effectiveAlpha <= 0.004f) return;

        // A longer mask animation must not resurrect an opaque card or scrim on the final frame.
        if (!opening && rawT >= 1f) return;

        // Backdrop separation scrim under the moving page sheet (above the desktop grid).
        if (f.backdropScrim > 0.004f) {
            scrimPaint.setColor(Color.BLACK);
            float scrimEnv = f.driveMaskAlpha ? 1f : maskEnvelope;
            scrimPaint.setAlpha(Compat.clamp((int) (f.backdropScrim * scrimEnv * 255f), 0, 72));
            c.drawRect(0f, 0f, w, h, scrimPaint);
            scrimPaint.setAlpha(255);
        }

        // During FLIPPING_TILE's tile-front face half, Layer B draws the physical tile itself;
        // Layer A draws the solid-color app transition curtain on the app-window half.
        if (f.showingTileFront) return;

        if (f.card.isEmpty() || f.cardAlpha <= 0.004f) return;
        if (f.rotateMode != MotionFrame.ROTATE_NONE && Math.abs(f.rotateYDeg) >= 89.2f) return;
        RectF rectToDraw = f.card;
        float cornerToDraw = f.cornerRadius;

        int saved = c.save();
        applyCardPerspective(c, f, w);

        float maxCorner = Math.max(Math.min(rectToDraw.width(), rectToDraw.height()), 0f) * 0.5f;
        float round = Compat.clamp(cornerToDraw, 0f, maxCorner);

        // Subtle card outer elevation shadow (tight around mask surface; never bleeds above y = 0).
        if (f.shadowStrength > 0.004f) {
            int shadowAlpha = Compat.clamp((int) (f.shadowStrength * effectiveAlpha * 160f), 0, 32);
            if (shadowAlpha > 0) {
                float spread = (4f + 6f * f.shadowStrength * 4f) * dp;
                float dy = (2f + 4f * f.shadowStrength * 4f) * dp;
                iconFrame.set(
                    rectToDraw.left - spread,
                    Math.max(0f, rectToDraw.top + dy - spread * 0.40f),
                    rectToDraw.right + spread,
                    rectToDraw.bottom + dy + spread
                );
                paint.setColor(Color.BLACK);
                paint.setAlpha(shadowAlpha);
                c.drawRoundRect(iconFrame, round + spread * 0.40f, round + spread * 0.40f, paint);
            }
        }

        // Top-edge soft elevation shadow for VERTICAL_SLIDE mask surface (ramps smoothly from 0 at y = 0).
        if (f.topEdgeShadowAlpha > 0.004f && rectToDraw.top > 0.5f) {
            float band = Math.min(Math.max(6f, 12f * dp), rectToDraw.top);
            int edgeAlpha = Compat.clamp((int) (effectiveAlpha * f.topEdgeShadowAlpha * 255f), 0, 255);
            if (edgeAlpha > 0 && band > 0.5f) {
                topEdgePaint.setAlpha(edgeAlpha);
                int ts = c.save();
                c.translate(0f, rectToDraw.top);
                c.scale(1f, band);
                float inset = Math.min(round * 0.45f, rectToDraw.width() * 0.25f);
                c.drawRect(rectToDraw.left + inset, -1f, rectToDraw.right - inset, 0f, topEdgePaint);
                c.restoreToCount(ts);
            }
        }

        // Solid-color Transition Mask fill (honors custom ARGB alpha if user entered #AARRGGBB).
        float colorAlpha = Compat.clamp(Color.alpha(surface) / 255f, 0f, 1f);
        paint.setColor(surface);
        paint.setAlpha(Compat.clamp((int) (effectiveAlpha * colorAlpha * 255f), 0, 255));
        if (round > 0.5f) {
            c.drawRoundRect(rectToDraw, round, round, paint);
        } else {
            c.drawRect(rectToDraw, paint);
        }

        // Subtle crisp edge hairline on floating mask card (smoothly faded to 0 at full screen).
        if (f.hairlineAlpha > 0.004f) {
            boolean lightSurface = ColorMath.calculateLuminance(surface | 0xFF000000) > 0.5;
            strokePaint.setColor(lightSurface ? Color.BLACK : Color.WHITE);
            strokePaint.setStrokeWidth(Math.max(1f, dp));
            int lineAlpha = Compat.clamp(
                (int) ((lightSurface ? 24f : 34f) * effectiveAlpha * f.hairlineAlpha),
                0, 38
            );
            if (lineAlpha > 0) {
                strokePaint.setAlpha(lineAlpha);
                if (round > 0.5f) {
                    c.drawRoundRect(rectToDraw, round, round, strokePaint);
                } else {
                    c.drawRect(rectToDraw, strokePaint);
                }
            }
        }

        paint.setAlpha(255);
        c.restoreToCount(saved);
    }

    /** Layer B overload with default preview=false. */
    public void drawMotion(
        Canvas c, float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP
    ) {
        drawMotion(c, w, h, dp, spec, opening, rawT, easedP, false);
    }

    /**
     * Layer B — Strictly Independent Tile / Icon Motion Layer.
     * Driven EXCLUSIVELY by the motion animator. Renders ZERO solid-color app window mask / curtain
     * and ZERO dark backdrop scrim — always visibly animates icons, real-tile snapshots, and
     * flipping tile fronts even after the window surface dissolves or when mask is OFF.
     */
    public void drawMotion(
        Canvas c, float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP, boolean preview
    ) {
        if (w <= 0f || h <= 0f) return;
        MotionFrame f = evaluate(w, h, dp, spec, opening, rawT, easedP, preview);

        if (f.rotateMode != MotionFrame.ROTATE_NONE && Math.abs(f.rotateYDeg) >= 89.2f) {
            paint.setAlpha(255);
            return;
        }

        Bitmap image = (icon != null && !icon.isRecycled()) ? icon : null;
        Bitmap snap = (tileSnapshot != null && !tileSnapshot.isRecycled()) ? tileSnapshot : null;
        boolean drawIcon = f.showIcon && f.iconAlpha > 0.005f && f.iconSize > 0.5f
            && (image != null || preview);
        boolean drawSnapshot = f.showTileSnapshot && f.tileSnapshotAlpha > 0.005f && snap != null
            && ((f.tileSnapshotInCard && !f.card.isEmpty())
                || (!f.tileSnapshotInCard && !f.tileSnapshotRect.isEmpty()));
        boolean drawTileFront = f.showingTileFront && !f.card.isEmpty() && f.cardAlpha > 0.004f
            && !(drawSnapshot && f.tileSnapshotInCard);
        boolean drawBadge = !drawTileFront && !drawSnapshot && f.drawIconBadge
            && f.iconBadgeAlpha > 0.005f && f.iconBadgeSize > 1f;
        if (!drawIcon && !drawTileFront && !drawBadge && !drawSnapshot) {
            paint.setAlpha(255);
            return;
        }

        int saved = c.save();
        applyCardPerspective(c, f, w);

        // FLIPPING_TILE physical tile front face fallback when no real tile snapshot is present.
        if (drawTileFront) {
            float maxCorner = Math.max(Math.min(f.card.width(), f.card.height()), 0f) * 0.5f;
            float round = Compat.clamp(f.cornerRadius, 0f, maxCorner);
            paint.setColor(tileSurface);
            paint.setAlpha(Compat.clamp((int) (f.cardAlpha * 255f), 0, 255));
            if (round > 0.5f) {
                c.drawRoundRect(f.card, round, round, paint);
            } else {
                c.drawRect(f.card, paint);
            }
        }

        // Real visual tile snapshot carried home on tile-following Close transitions (zero allocations).
        if (drawSnapshot && snap != null) {
            RectF dst = f.tileSnapshotInCard ? f.card : f.tileSnapshotRect;
            float maxCorner = Math.max(Math.min(dst.width(), dst.height()), 0f) * 0.5f;
            float round = Compat.clamp(
                f.tileSnapshotInCard ? f.cornerRadius : f.tileSnapshotRadius,
                0f, maxCorner
            );
            int snapSave = c.save();
            if (round > 0.5f) {
                if (Build.VERSION.SDK_INT >= 18 || !Compat.isHardwareAccelerated(c)) {
                    clipPath.rewind();
                    clipPath.addRoundRect(dst, round, round, Path.Direction.CW);
                    try {
                        c.clipPath(clipPath);
                    } catch (UnsupportedOperationException e) {
                        c.clipRect(dst);
                    }
                } else {
                    c.clipRect(dst);
                }
            } else {
                c.clipRect(dst);
            }
            paint.setAlpha(Compat.clamp((int) (Compat.clamp(f.tileSnapshotAlpha, 0f, 1f) * 255f), 0, 255));
            c.drawBitmap(snap, null, dst, paint);
            c.restoreToCount(snapSave);
        }

        // Compact rounded tile badge behind moving icon when Layer A full-screen transition mask is OFF.
        if (drawBadge) {
            float halfB = f.iconBadgeSize * 0.5f;
            shadowFrame.set(
                f.iconCenterX - halfB, f.iconCenterY - halfB,
                f.iconCenterX + halfB, f.iconCenterY + halfB
            );
            float roundB = Compat.clamp(f.iconBadgeRadius, 0f, halfB);
            float a = Compat.clamp(f.iconBadgeAlpha, 0f, 1f);
            // Soft compact elevation shadow tightly around icon badge.
            float spread = 5f * dp;
            iconFrame.set(
                shadowFrame.left - spread, shadowFrame.top + 2f * dp - spread * 0.35f,
                shadowFrame.right + spread, shadowFrame.bottom + 3f * dp + spread
            );
            paint.setColor(Color.BLACK);
            paint.setAlpha(Compat.clamp((int) (a * 28f), 0, 32));
            c.drawRoundRect(iconFrame, roundB + spread * 0.35f, roundB + spread * 0.35f, paint);
            // Subtle tile-toned compact backing.
            paint.setColor(tileSurface);
            paint.setAlpha(Compat.clamp((int) (a * 238f), 0, 240));
            if (roundB > 0.5f) {
                c.drawRoundRect(shadowFrame, roundB, roundB, paint);
            } else {
                c.drawRect(shadowFrame, paint);
            }
        }

        // Animated app icon — strictly ABOVE Layer A Transition Mask in Z-order.
        if (drawIcon) {
            float half = f.iconSize * 0.5f;
            iconFrame.set(
                f.iconCenterX - half, f.iconCenterY - half,
                f.iconCenterX + half, f.iconCenterY + half
            );
            paint.setAlpha(Compat.clamp((int) (Compat.clamp(f.iconAlpha, 0f, 1f) * 255f), 0, 255));
            if (preview && image == null) {
                paint.setColor(accent);
                c.drawCircle(f.iconCenterX, f.iconCenterY, half * 0.94f, paint);
            } else if (image != null) {
                c.drawBitmap(image, null, iconFrame, paint);
            }
        }

        paint.setAlpha(255);
        c.restoreToCount(saved);
    }

    /** Composite helper for preview & tests: Layer A (Transition Mask Surface) below Layer B (Icon/Tile Motion). */
    public void draw(
        Canvas c, float w, float h, float dp, MotionSpec spec,
        boolean opening, float rawT, float easedP, boolean preview, float maskEnvelope
    ) {
        boolean maskOn = opening ? spec.openMaskEnabled : spec.closeMaskEnabled;
        if (maskOn && maskEnvelope > 0.002f) {
            drawMaskSurface(c, w, h, dp, spec, opening, rawT, easedP, maskEnvelope, preview);
        }
        drawMotion(c, w, h, dp, spec, opening, rawT, easedP, preview);
    }

    private static float smoothStep(float t) {
        float c = Compat.clamp(t, 0f, 1f);
        return c * c * (3f - 2f * c);
    }

    /** Unlock entrance tile transform overload (continuous=false). */
    public static void enterTile(
        Canvas c, RectF bounds, int hash, int col, int seed,
        float w, float h, int style, float progress, Interpolator curve
    ) {
        enterTile(c, bounds, hash, col, seed, w, h, style, progress, curve, false);
    }

    /**
     * Unlock entrance tile transform (Random Drop, Edge Converge, Left-to-Right Wave).
     * Call after Canvas.save and restore to that count after painting the tile.
     */
    public static void enterTile(
        Canvas c, RectF bounds, int hash, int col, int seed,
        float w, float h, int style, float progress, Interpolator curve, boolean continuous
    ) {
        if (progress >= 1f || w <= 0f || h <= 0f) return;
        float x = bounds.centerX();
        float y = bounds.centerY();
        float nx = (x / w - 0.5f) * 2f;
        float ny = (y / h - 0.5f) * 2f;
        float distance = Math.max(Math.abs(nx), Math.abs(ny));
        int mix = (hash ^ seed) * -1640531527;
        float random = ((mix ^ (mix >>> 16)) & 1023) / 1023f;
        float delay;
        if (style == 0) {
            delay = random * (continuous ? 0.24f : 0.34f);
        } else if (style == 1) {
            delay = Math.min(distance, 1f) * (continuous ? 0.18f : 0.22f);
        } else {
            delay = (Compat.clamp(bounds.left, 0f, w) / w) * (continuous ? 0.24f : 0.32f)
                + Math.min(100, col) * 0.0001f;
        }
        if (continuous) {
            float scaledDelay = delay * 0.72f;
            float stagger = Compat.clamp((progress - scaledDelay) / (1f - scaledDelay), 0f, 1f);
            float base = smoothStep(progress);
            float p = base * 0.20f + curve.getInterpolation(stagger) * 0.80f;
            float remaining = 1f - p;
            float size;
            if (style == 0) {
                c.translate(0f, bounds.height() * 0.15f * remaining);
                size = Math.max(1f - 0.10f * remaining, 0.01f);
            } else if (style == 1) {
                float spread = (0.09f + 0.09f * Math.min(distance, 1f)) * remaining;
                c.translate(nx * w * spread, ny * h * spread + bounds.height() * 0.05f * remaining);
                size = Math.max(1f - (distance > 0.34f ? 0.11f : 0.08f) * remaining, 0.01f);
            } else {
                float shift = Math.min(bounds.width() * 0.20f, w * 0.06f) * remaining;
                c.translate(-shift, bounds.height() * 0.07f * remaining);
                size = Math.max(1f - 0.06f * remaining, 0.01f);
            }
            c.scale(size, size, x, y);
            float opacity = Compat.clamp(
                0.48f + 0.52f * smoothStep((progress * 0.25f + stagger * 0.75f) * 1.18f),
                0f, 1f
            );
            if (opacity < 0.995f) {
                float margin = 0.16f * Math.min(bounds.width(), bounds.height());
                Compat.saveLayerAlpha(
                    c, ENTER_LAYER_RECT,
                    bounds.left - margin, bounds.top - margin,
                    bounds.right + margin, bounds.bottom + margin,
                    (int) (opacity * 255f)
                );
            }
            return;
        }
        float t = Compat.clamp((progress - delay) / (1f - delay), 0f, 1f);
        if (t <= 0f) {
            c.clipRect(0f, 0f, 0f, 0f);
            return;
        }
        if (t >= 1f) return;
        float p = curve.getInterpolation(t);
        float remaining = 1f - p;
        float size;
        if (style == 0) {
            c.translate(0f, -bounds.height() * 0.22f * remaining);
            size = Math.max(1f - 0.15f * remaining, 0.01f);
        } else if (style == 1) {
            float spread = (0.14f + 0.16f * Math.min(distance, 1f)) * remaining;
            c.translate(nx * w * spread, ny * h * spread);
            size = Math.max(1f - (distance > 0.34f ? 0.18f : 0.13f) * remaining, 0.01f);
        } else {
            float shift = Math.min(bounds.width() * 0.30f, w * 0.09f) * remaining;
            c.translate(-shift, 0f);
            size = Math.max(1f - 0.10f * remaining, 0.01f);
        }
        c.scale(size, size, x, y);
        float opacity = Compat.clamp(smoothStep(t * 1.55f), 0f, 1f);
        if (opacity < 0.995f) {
            float margin = 0.16f * Math.min(bounds.width(), bounds.height());
            Compat.saveLayerAlpha(
                c, ENTER_LAYER_RECT,
                bounds.left - margin, bounds.top - margin,
                bounds.right + margin, bounds.bottom + margin,
                (int) (opacity * 255f)
            );
        }
    }
}
