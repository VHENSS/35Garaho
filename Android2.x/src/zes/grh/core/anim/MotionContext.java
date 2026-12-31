package zes.grh.core.anim;

import android.graphics.RectF;

/** Shared immutable geometry context for one frame (reused without allocation). */
public final class MotionContext {
    public float width = 0f;
    public float height = 0f;
    public float dp = 1f;
    public float tileRadius = 0f;
    public float userRadius = 0f;
    public boolean hasSourceTile = false;
    public final RectF tileRect = new RectF();
    public final RectF iconRect = new RectF();
    public boolean iconAvailable = false;
    public boolean tileSnapshotAvailable = false;
    public boolean openTileFade = true;
    public boolean closeTileFade = true;
    public boolean overlayIcon = true;
    public boolean closeOverlayIcon = true;
    public boolean customCurve = false;
    public boolean keepConstantCornerRadius = false;
    /** User-configured mask icon size in pixels (dp x density, clamped by MotionSpec). */
    public float maskIconPx = 0f;
    /** True when Layer A transition surface mask is enabled for the active direction (open/close). */
    public boolean maskActive = true;
}
