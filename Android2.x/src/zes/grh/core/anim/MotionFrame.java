package zes.grh.core.anim;

import android.graphics.RectF;

/**
 * Pre-allocated per-frame evaluation output populated by {@link OpenMotionStrategy} and
 * {@link CloseMotionStrategy}. Reused across frames so rendering allocates zero objects.
 */
public final class MotionFrame {
    public static final int ROTATE_NONE = 0;
    public static final int ROTATE_CARD_CENTER = 1;

    // Layer 0: Wallpaper micro-scale (used by zoom-through styles).
    public float wallpaperScale = 1f;

    // Layer 1: Desktop tile grid transform (used only by styles that specify grid linkage).
    public boolean gridActive = false;
    public float gridScale = 1f;
    public float gridAlpha = 1f;
    public float gridPivotX = 0.5f;
    public float gridPivotY = 0.5f;

    // Layer 1 (source tile visibility / icon reveal coordination).
    public boolean hideSourceTile = false;
    public float sourceTileAlpha = 1f;
    public float sourceTileIconAlpha = 1f;

    // Layer A/B: Animated overlay card geometry, corners, elevation, 3D turn & icon.
    public final RectF card = new RectF();
    public float cornerRadius = 0f;
    public float cardAlpha = 1f;
    public float shadowStrength = 0f;
    /** Smooth alpha (0..1) for the VERTICAL_SLIDE top-edge shadow; strictly 0 at screen top (y <= 0). */
    public float topEdgeShadowAlpha = 0f;
    /** Smooth alpha (0..1) for the card edge hairline; strictly 0 when flush with full-screen edges. */
    public float hairlineAlpha = 0f;
    /** Backdrop separation scrim (0..0.28) drawn under the moving page sheet (CENTER_SCALE / VERTICAL_SLIDE). */
    public float backdropScrim = 0f;
    /** Page-sheet presets drive their own alpha; the mask envelope must not fade the sheet early. */
    public boolean driveMaskAlpha = false;

    // 3D rotation parameters for overlay card (0 = flat, 1 = card-center Y axis).
    public int rotateMode = ROTATE_NONE;
    public float rotateYDeg = 0f;
    public float cameraDistFactor = 12f;

    // Layer B icon parameters (drawn strictly ABOVE Layer A transition surface in Z-order).
    public boolean showIcon = false;
    public float iconAlpha = 0f;
    public float iconCenterX = 0f;
    public float iconCenterY = 0f;
    public float iconSize = 0f;
    public boolean showingTileFront = false;

    // Compact rounded tile badge behind moving icon ONLY when Layer A transition mask is OFF.
    public boolean drawIconBadge = false;
    public float iconBadgeAlpha = 0f;
    public float iconBadgeSize = 0f;
    public float iconBadgeRadius = 0f;

    // Real visual tile snapshot carried home on tile-following Close transitions (zero-allocation).
    public boolean showTileSnapshot = false;
    public float tileSnapshotAlpha = 0f;
    public final RectF tileSnapshotRect = new RectF();
    public float tileSnapshotRadius = 0f;
    public boolean tileSnapshotInCard = false;

    // When true, Layer A blends with min(cardAlpha, maskEnvelope) so self-fading exits never double-dim.
    public boolean useMinMaskAlpha = false;

    public void reset() {
        wallpaperScale = 1f;
        gridActive = false;
        gridScale = 1f;
        gridAlpha = 1f;
        gridPivotX = 0.5f;
        gridPivotY = 0.5f;
        hideSourceTile = false;
        sourceTileAlpha = 1f;
        sourceTileIconAlpha = 1f;
        card.setEmpty();
        cornerRadius = 0f;
        cardAlpha = 0f;
        shadowStrength = 0f;
        topEdgeShadowAlpha = 0f;
        hairlineAlpha = 0f;
        backdropScrim = 0f;
        driveMaskAlpha = false;
        rotateMode = ROTATE_NONE;
        rotateYDeg = 0f;
        cameraDistFactor = 12f;
        showIcon = false;
        iconAlpha = 0f;
        iconCenterX = 0f;
        iconCenterY = 0f;
        iconSize = 0f;
        showingTileFront = false;
        drawIconBadge = false;
        iconBadgeAlpha = 0f;
        iconBadgeSize = 0f;
        iconBadgeRadius = 0f;
        showTileSnapshot = false;
        tileSnapshotAlpha = 0f;
        tileSnapshotRect.setEmpty();
        tileSnapshotRadius = 0f;
        tileSnapshotInCard = false;
        useMinMaskAlpha = false;
    }
}
