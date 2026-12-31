package zes.grh.core.grid;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import zes.grh.compat.LitePair;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.ScrollDriver;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.MotionSpec;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Desktop;
import zes.grh.ui.launcher.Home;

public class Board extends View {
    private static final class Cell {
        final Span span;
        final RectF bounds;

        Cell(Span span, RectF bounds) {
            this.span = span;
            this.bounds = bounds;
        }
    }

    private static final class TileFx implements Runnable {
        final int kind;
        final long start;
        final RectF from;
        final Runnable onDone;

        TileFx(int kind, long start, RectF from, Runnable onDone) {
            this.kind = kind;
            this.start = start;
            this.from = from;
            this.onDone = onDone;
        }

        @Override
        public void run() {
            if (onDone != null) onDone.run();
        }
    }

    private static final Comparator<Span> SPAN_BY_X = new Comparator<Span>() {
        @Override
        public int compare(Span a, Span b) {
            return a.x < b.x ? -1 : (a.x > b.x ? 1 : 0);
        }
    };

    private final Home home;
    private final Desktop model;
    private final float density;
    private final ScrollDriver scroller;
    private final int slop;

    private final RectF rect = new RectF();
    private final RectF ghost = new RectF();
    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Cell> drawn = new ArrayList<Cell>();
    private final RectF target = new RectF();
    private final RectF tmpRect = new RectF();

    private Geometry g = null;
    private final BoardViewport viewport = new BoardViewport();
    private long origin = 0L;
    private long originY = 0L;
    private long scrollX0 = 0L;
    private long scrollY0 = 0L;
    private boolean returning = false;
    private int candidateX = 0;
    private int candidateY = 0;
    private boolean candidateValid = false;
    private boolean homeSaved = false;
    private int candidateCol = Integer.MIN_VALUE;
    private int candidateRow = Integer.MIN_VALUE;
    public boolean choosingHome = false;
    private boolean prevChoosingHome = false;

    private float downX = 0f;
    private float downY = 0f;
    private float px = 0f;
    private float py = 0f;
    private String selection = null;
    private boolean resizing = false;
    private boolean entered = false;
    private int choice = 0;
    private final RectF resizeRect = new RectF();
    private final RectF returningRect = new RectF();
    private final RectF handle = new RectF();
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint legend = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Tile.Size> allowed = Collections.emptyList();
    private String sizeText = "";
    private boolean moved = false;
    private float pressValue = 0f;
    private String pressId = null;
    private AnimDriver pressAnimator = null;
    private float pressTarget = 0f;

    // --- add / remove / resize tile motion ---------------------------------------------
    private final HashMap<String, TileFx> tileFx = new HashMap<String, TileFx>();
    private final Interpolator fxEase = new DecelerateInterpolator(1.6f);
    private final Interpolator pressEase = new DecelerateInterpolator(1.9f);

    // --- edge rubber-band bounce (board.bounce 0..100, default 60) ----------------------
    // Only the tile content is transformed; the background, page dots and any view
    // layered above the board (drawer/settings/dialogs) stay fixed.
    private float bounceX = 0f;
    private float bounceY = 0f;
    private int bounceStrength = 0;
    private AnimDriver bounceAnimator = null;
    private float bounceFromX = 0f;
    private float bounceFromY = 0f;
    private final Interpolator bounceEase = new OvershootInterpolator(1.18f);

    // --- layout-edit motion (drag yield preview, resize preview, settle) ----------------
    // The switch is read in rebuild() and at every ACTION_DOWN so a toggle in settings is
    // honoured by the next gesture; when it is off none of the paths below run.
    private boolean editEnabled = true;
    private final EditPoses poses = new EditPoses();
    private final EditPreviewPlanner previewPlanner = new EditPreviewPlanner();
    private final EditBox planBox = new EditBox();
    private final EditBox spanBox = new EditBox();
    private final RectF poseFrom = new RectF();
    private final EditRectAnimation targetView = new EditRectAnimation();
    private final RectF landingLayer = new RectF();
    private boolean previewPrimed = false;
    private boolean previewSyncScheduled = false;

    // --- 35Garaho Focus Engine, 3-Layer Config, Numeric Badges & Keypad Move/Resize ---
    public final FocusAndLayerConfig layerConfig;
    public final FocusNavigator focusNavigator = new FocusNavigator();
    public int extraBottomInsetPx = 0;
    private final Paint focusFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF focusRect = new RectF();
    private final RectF sbRect = new RectF();
    private String keypadMoveId = null;
    private String keypadResizeId = null;

    public boolean isSelectionState() { return focusNavigator.targetType != FocusNavigator.TARGET_NONE; }
    public boolean isStatusBarFocused() { return focusNavigator.targetType == FocusNavigator.TARGET_STATUS_BAR; }
    public String getFocusedTileId() { return focusNavigator.focusedTileId; }
    public boolean isKeypadMoving() { return keypadMoveId != null; }
    public boolean isKeypadResizing() { return keypadResizeId != null; }

    public void handleDpadFocus(zes.grh.core.keypad.GarahoKey dir) {
        if (g == null) return;
        focusNavigator.move(dir, g.layout.spans, 0, g.layout.rows, layerConfig.wrapRowEdges);
        invalidate();
    }

    public void exitSelectionState() {
        focusNavigator.clear();
        keypadMoveId = null;
        keypadResizeId = null;
        invalidate();
    }

    public Span resolveNumericTile(zes.grh.core.keypad.GarahoKey key) {
        if (g == null) return null;
        return FocusNavigator.resolveNumericTile(key, g.layout.spans, g.layout.cols, g.layout.rows, 0, layerConfig.largeGridNumericMode);
    }

    public void beginKeypadMove(String id) {
        if (home.isLocked()) return;
        home.model.recordUndoSnapshot();
        keypadMoveId = id;
        keypadResizeId = null;
        invalidate();
    }

    public void stepKeypadMove(int dx, int dy) {
        if (keypadMoveId == null || g == null) return;
        for (int i = 0; i < home.model.tiles.size(); i++) {
            Tile t = home.model.tiles.get(i);
            if (t.id.equals(keypadMoveId)) {
                int cols = g.layout.cols;
                t.col = Math.max(0, Math.min(cols - t.w, (t.col < 0 ? 0 : t.col) + dx));
                t.row = Math.max(0, (t.row < 0 ? 0 : t.row) + dy);
                home.model.reflow();
                rebuild();
                invalidate();
                return;
            }
        }
    }

    public void commitKeypadMove() {
        if (keypadMoveId == null) return;
        keypadMoveId = null;
        home.model.save();
        rebuild();
        invalidate();
    }

    public void cancelKeypadMove() {
        if (keypadMoveId == null) return;
        keypadMoveId = null;
        home.model.undoLastLayoutChange();
        rebuild();
        invalidate();
    }

    public void beginKeypadResize(String id) {
        if (home.isLocked()) return;
        home.model.recordUndoSnapshot();
        keypadResizeId = id;
        keypadMoveId = null;
        invalidate();
    }

    public void stepKeypadResize(int dw, int dh) {
        if (keypadResizeId == null || g == null) return;
        for (int i = 0; i < home.model.tiles.size(); i++) {
            Tile t = home.model.tiles.get(i);
            if (t.id.equals(keypadResizeId)) {
                t.w = Math.max(1, Math.min(g.layout.cols, t.w + dw));
                t.h = Math.max(1, Math.min(g.layout.rows, t.h + dh));
                home.model.reflow();
                rebuild();
                invalidate();
                return;
            }
        }
    }

    public void commitKeypadResize() {
        if (keypadResizeId == null) return;
        keypadResizeId = null;
        home.model.save();
        rebuild();
        invalidate();
    }

    public void cancelKeypadResize() {
        if (keypadResizeId == null) return;
        keypadResizeId = null;
        home.model.undoLastLayoutChange();
        rebuild();
        invalidate();
    }
    // Cache of the last planned preview: kind 1 = drag (plannedA/B are dropX/dropY),
    // kind 2 = resize (plannedW/H + plannedA/B are the candidate size and cell x/y).
    private int plannedKind = 0;
    private String plannedId = null;
    private int plannedA = 0;
    private int plannedB = 0;
    private int plannedW = 0;
    private int plannedH = 0;
    private boolean settleRunning = false;
    private final HashMap<String, RectF> settleFrom = new HashMap<String, RectF>();
    private float appInsetPx = 0f;

    // Resize preview: resizeGoal is the exact snapped target, resizeRect is what is drawn.
    private final RectF resizeGoal = new RectF();
    private final RectF resizeFrom = new RectF();
    private final RectF resizeTo = new RectF();
    private long resizeStart = 0L;
    private int resizeDur = 1;
    private Interpolator resizeCurve = null;
    private boolean resizeAnimating = false;
    private boolean resizePrimed = false;

    private boolean holding = false;
    private Cell active = null;
    private VelocityTracker velocity = null;
    private boolean pageDots = false;
    private boolean spacePaged = false;
    private boolean wasScrolling = false;
    private int dropX = 0;
    private int dropY = 0;

    public final ArrayList<LitePair<Integer, Integer>> sizes = new ArrayList<LitePair<Integer, Integer>>();

    // Reused so the auto-scroll branch in onDraw can ask for a preview re-plan without
    // allocating (the actual preview layout is computed outside onDraw).
    private final Runnable previewSync = new Runnable() {
        @Override
        public void run() {
            previewSyncScheduled = false;
            syncDragPreview();
        }
    };

    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            holding = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            Cell cell = active;
            entered = true;
            if (cell == null) {
                selection = null;
                if (model.layout.infinite) home.spaceMenu();
                else home.settings();
            } else if (!home.isLocked()) {
                select(cell);
                if (!cell.span.tile.isApp()) home.toast(R.string.z_editmode);
            } else {
                home.toast(R.string.z_locked);
            }
            invalidate();
        }
    };

    public Board(Home home) {
        super(home);
        this.home = home;
        this.model = home.model;
        this.layerConfig = new FocusAndLayerConfig(home.p);
        this.density = getResources().getDisplayMetrics().density;
        this.scroller = new ScrollDriver(getContext());
        this.slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        this.border.setStrokeWidth(density * 2f);
        this.border.setStyle(Paint.Style.STROKE);
        this.legend.setTextSize(14f * density);
        this.legend.setTextAlign(Paint.Align.CENTER);
        this.focusFill.setStyle(Paint.Style.FILL);
        this.focusStroke.setStyle(Paint.Style.STROKE);
        this.focusOuter.setStyle(Paint.Style.STROKE);
        this.badgeBg.setStyle(Paint.Style.FILL);
        this.badgeTxt.setTextAlign(Paint.Align.CENTER);
        this.badgeTxt.setTextSize(10f * density);
    }

    private long offset() {
        return viewport.x();
    }

    private long offsetY() {
        return viewport.y();
    }

    private long fxDuration() {
        return 260L;
    }

    private boolean allOff() {
        return home.p.getBoolean(Fx.ALL_OFF, false);
    }

    private void postAnimInvalidate() {
        invalidateNextFrame();
    }

    public boolean isChoosingHome() {
        return choosingHome;
    }

    public void setChoosingHome(boolean value) {
        if (choosingHome == value && prevChoosingHome == value) return;
        choosingHome = value;
        syncChoosingHome();
        invalidate();
    }

    private void syncChoosingHome() {
        if (prevChoosingHome == choosingHome) return;
        prevChoosingHome = choosingHome;
        finishEdit();
        cancelGesture();
        clearPress();
        clearBounce();
        if (choosingHome) {
            homeSaved = false;
            scroller.forceFinished(true);
        } else if (!homeSaved && spacePaged) {
            snap(0f, 0f);
        }
    }

    /** New tile falls in from above with a soft fade. */
    public void animateArrival(String id) {
        if (allOff()) return;
        tileFx.put(id, new TileFx(0, SystemClock.uptimeMillis(), null, null));
        invalidate();
    }

    /** Tile rises and fades out, then onDone commits the removal. */
    public void animateRemoval(String id, Runnable onDone) {
        if (allOff()) {
            if (onDone != null) onDone.run();
            return;
        }
        tileFx.put(id, new TileFx(1, SystemClock.uptimeMillis(), null, onDone));
        invalidate();
    }

    /** Resize morphs from the previous on-screen rectangle to the new cell bounds. */
    public void animateResize(String id, RectF from) {
        if (allOff() || from == null || from.isEmpty()) return;
        tileFx.put(id, new TileFx(2, SystemClock.uptimeMillis(), new RectF(from), null));
        invalidate();
    }

    public boolean isEditing() {
        return selection != null;
    }

    /** Widget host views start a board drag here after their own long-press. */
    public void beginExternalDrag(String id, float x, float y) {
        if (home.isLocked()) return;
        Cell cell = findCell(id);
        if (cell == null) return;
        cancelGesture();
        editEnabled = home.p.getBoolean("motion.editEnabled", true) && !allOff();
        select(cell);
        px = x;
        py = y;
        downX = x;
        downY = y;
        origin = offset();
        originY = offsetY();
        active = cell;
        holding = true;
        moved = false;
        entered = true;
        resizing = false;
        clearBounce();
        readBounceStrength();
        if (velocity != null) velocity.recycle();
        velocity = VelocityTracker.obtain();
        startPress(id);
        invalidate();
    }

    private Cell findCell(String id) {
        if (id == null) return null;
        for (int i = 0; i < drawn.size(); i++) {
            Cell c = drawn.get(i);
            if (id.equals(c.span.tile.id)) return c;
        }
        return null;
    }

    public boolean finishEdit() {
        if (selection == null) return false;
        selection = null;
        handle.setEmpty();
        cancelGesture();
        cancelEditMotion();
        settleFrom.clear();
        clearPress();
        invalidate();
        return true;
    }

    private void select(Cell cell) {
        Span s = cell.span;
        selection = s.tile.id;
        List<Tile.Size> rawSizes = s.tile.sizes();
        ArrayList<Tile.Size> filtered = new ArrayList<Tile.Size>(rawSizes.size());
        for (int i = 0; i < rawSizes.size(); i++) {
            Tile.Size sz = rawSizes.get(i);
            if (model.layout.infinite
                    || (sz.h <= model.layout.rows && (!model.layout.paged || sz.w <= model.layout.cols))) {
                filtered.add(sz);
            }
        }
        allowed = filtered;
        int found = 0;
        for (int i = 0; i < allowed.size(); i++) {
            Tile.Size sz = allowed.get(i);
            if (sz.w == s.w && sz.h == s.h) {
                found = i;
                break;
            }
        }
        choice = found;
        sizeText = s.w + " \u00d7 " + s.h;
        invalidate();
    }

    private void resize(Cell cell, Geometry geo) {
        if (allowed.isEmpty()) return;
        float w = cell.span.w + (px - downX) / geo.dx;
        float h = cell.span.h + (py - downY) / geo.dy;
        float best = Float.MAX_VALUE;
        for (int i = 0; i < allowed.size(); i++) {
            Tile.Size sz = allowed.get(i);
            float d = (sz.w - w) * (sz.w - w) + (sz.h - h) * (sz.h - h);
            if (d < best) {
                choice = i;
                best = d;
            }
        }
        Tile.Size chosen = allowed.get(choice);
        int cw = chosen.w;
        int ch = chosen.h;
        sizeText = cw + " \u00d7 " + ch;
        int x;
        if (geo.layout.infinite) {
            x = Math.min(cell.span.x, Layout.MAX_SPACE_CELL + 1 - cw);
        } else if (geo.layout.paged) {
            x = (cell.span.x / geo.layout.cols) * geo.layout.cols
                    + Math.min(cell.span.x % geo.layout.cols, geo.layout.cols - cw);
        } else {
            x = cell.span.x;
        }
        int y = Math.min(cell.span.y, geo.layout.infinite ? Layout.MAX_SPACE_CELL + 1 - ch : geo.layout.rows - ch);
        float left = geo.layout.infinite ? EditMotion.localX(geo, x, offset()) : geo.x(x) - (float) offset();
        float top = EditMotion.localY(geo, y, offsetY());
        resizeGoal.set(left, top, left + cw * geo.dx - geo.gx, top + ch * geo.dy - geo.gy);
        if (!geo.stretch && cw == ch) {
            float diff = resizeGoal.width() - resizeGoal.height();
            resizeGoal.inset(Math.max(0f, diff) / 2f, Math.max(0f, -diff) / 2f);
        }
        if (!editEnabled) {
            resizeAnimating = false;
            resizeRect.set(resizeGoal);
            resizeTo.set(resizeGoal);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!resizePrimed) {
            // First call of this resize gesture: start exactly from the snapped candidate.
            resizePrimed = true;
            resizeAnimating = false;
            resizeRect.set(resizeGoal);
            resizeFrom.set(resizeGoal);
            resizeTo.set(resizeGoal);
        } else {
            advanceResize(now);
            if (!resizeGoal.equals(resizeTo)) {
                resizeFrom.set(resizeRect);
                resizeTo.set(resizeGoal);
                resizeStart = now;
                resizeDur = previewDuration();
                resizeCurve = motionCurve();
                resizeAnimating = true;
            }
        }
        planResizePreview(geo, cell, cw, ch, now);
    }

    private void handleFor(RectF r) {
        if (allowed.size() > 1) {
            float d = density;
            float x = Compat.clamp(r.right, 14f * d, Math.max(14f * d, getWidth() - 14f * d));
            float y = Compat.clamp(r.bottom, 14f * d, Math.max(14f * d, getHeight() - 14f * d));
            handle.set(x - 22f * d, y - 22f * d, x + 22f * d, y + 22f * d);
        } else {
            handle.setEmpty();
        }
    }

    private void outline(Canvas c, RectF r) {
        float d = density;
        float radius = Math.min(home.visuals.getRadius(), Math.min(r.width(), r.height()) / 2f);
        int accentColor = home.visuals.getAccent();
        int inkColor = home.visuals.getInk();
        int color = ColorMath.calculateContrast(accentColor, home.visuals.getSurface()) > 2.0 ? accentColor : inkColor;
        border.setColor(color);
        c.drawRoundRect(r, radius, radius, border);
        handleFor(r);
        if (allowed.size() > 1) {
            float x = handle.centerX();
            float y = handle.centerY();
            guide.setColor(color);
            c.drawCircle(x, y, 13f * d, guide);
            border.setColor(ColorMath.calculateLuminance(color) > 0.5 ? Color.BLACK : Color.WHITE);
            c.drawLine(x - 6f * d, y + 3f * d, x + 3f * d, y - 6f * d, border);
            c.drawLine(x - d, y + 6f * d, x + 6f * d, y - d, border);
        }
        if (resizing) {
            float x = r.centerX();
            float y = r.centerY();
            guide.setColor(0xdf19212d);
            Compat.drawRoundRect(c, tmpRect, x - 32f * d, y - 15f * d, x + 32f * d, y + 15f * d, 15f * d, 15f * d, guide);
            legend.setColor(Color.WHITE);
            c.drawText(sizeText, x, y + 5f * d, legend);
        }
    }

    public int getPageCount() {
        return g != null ? g.pages : 1;
    }

    public int getPosition() {
        return (int) Compat.clamp(offset(), (long) Integer.MIN_VALUE, (long) Integer.MAX_VALUE);
    }

    public int getPositionY() {
        return (int) Compat.clamp(offsetY(), (long) Integer.MIN_VALUE, (long) Integer.MAX_VALUE);
    }

    public RectF visibleRect(String id) {
        Cell cell = findCell(id);
        if (cell == null) return null;
        RectF out = new RectF();
        if (poses.isActive() && poses.sample(id, poses.fraction(SystemClock.uptimeMillis()), out)) {
            out.offset(viewport.shiftX(), viewport.shiftY());
        } else {
            out.set(cell.bounds);
            out.offset(viewport.shiftX(), viewport.shiftY());
        }
        return out;
    }

    /** Grid cell pitch in px (cell + one gap); 0f before the board is measured. */
    public float cellPitch() {
        Geometry geo = g;
        if (geo == null) return 0f;
        return Math.min(geo.dx, geo.dy);
    }

    /**
     * Writes the tile's current on-screen rectangle into out, its draw alpha into
     * fx[0] and the active tile fx kind into fx[1] (0 none, 1 add/remove fade,
     * 2 resize morph). Includes content poses, the drag ghost and the resize preview.
     * Returns false when the tile is not part of the current layout. Allocates nothing;
     * callers must supply the rect and array.
     */
    public boolean tileScreenRect(String id, RectF out, float[] fx) {
        fx[0] = 1f;
        fx[1] = 0f;
        Cell cell = findCell(id);
        if (cell == null) return false;
        long now = SystemClock.uptimeMillis();
        Cell item = active;
        if (holding && moved && item != null && !resizing && item.span.tile.id.equals(id)) {
            out.set(ghost);
            return true;
        }
        if (resizing && item != null && item.span.tile.id.equals(id)) {
            out.set(resizeRect);
            return true;
        }
        boolean posed = poses.isActive() && poses.sample(id, poses.fraction(now), out);
        if (!posed) out.set(cell.bounds);
        out.offset(viewport.shiftX(), viewport.shiftY());
        int w = getWidth();
        int h = getHeight();
        if (out.right < 0f || out.left > w || out.bottom < 0f || out.top > h) {
            fx[0] = 0f;
            fx[1] = 1f;
            return true;
        }
        TileFx fx0 = tileFx.get(id);
        if (fx0 != null) {
            float p = Compat.clamp((float) (now - fx0.start) / (float) fxDuration(), 0f, 1f);
            float t = fxEase.getInterpolation(p);
            if (fx0.kind == 0) {
                fx[0] = t;
                fx[1] = 1f;
                out.offset(0f, -out.height() * 0.9f * (1f - t));
            } else if (fx0.kind == 1) {
                fx[0] = 1f - t;
                fx[1] = 1f;
                out.offset(0f, -out.height() * 0.9f * t);
            } else {
                fx[1] = 2f;
                RectF f = fx0.from;
                if (f != null && !f.isEmpty() && out.width() > 0f && out.height() > 0f) {
                    float cx = out.centerX();
                    float cy = out.centerY();
                    float sx = f.width() / Math.max(out.width(), 0.01f);
                    float sy = f.height() / Math.max(out.height(), 0.01f);
                    float k = 1f - t;
                    float dx = (f.centerX() - cx) * k;
                    float dy2 = (f.centerY() - cy) * k;
                    float scx = 1f + (sx - 1f) * k;
                    float scy = 1f + (sy - 1f) * k;
                    float l = cx + dx + (out.left - cx) * scx;
                    float tp = cy + dy2 + (out.top - cy) * scy;
                    float r = cx + dx + (out.right - cx) * scx;
                    float b = cy + dy2 + (out.bottom - cy) * scy;
                    out.set(l, tp, r, b);
                }
            }
        }
        if (bounceX != 0f || bounceY != 0f) {
            // Host views sit in a sibling layer. Apply the board's exact pivot transform.
            float sx = bounceScaleX();
            float sy = bounceScaleY();
            float x = bounceX > 0f ? 0f : (float) w;
            float y = bounceY > 0f ? 0f : (float) h;
            out.set(
                x + (out.left + bounceX - x) * sx,
                y + (out.top + bounceY - y) * sy,
                x + (out.right + bounceX - x) * sx,
                y + (out.bottom + bounceY - y) * sy
            );
            fx[1] = 2f;
        }
        return true;
    }

    public boolean hasTile(String id) {
        return findCell(id) != null;
    }

    /**
     * Jump synchronously to the desktop page containing id so Force-Follow return
     * immediately has exact on-screen tile coordinates on frame 0 without scroller lag.
     */
    public boolean jumpTo(String id) {
        Cell cell = findCell(id);
        Geometry geo = g;
        if (cell == null || geo == null) return false;
        int w = getWidth();
        int h = getHeight();
        float cx = cell.bounds.centerX() + viewport.shiftX();
        float cy = cell.bounds.centerY() + viewport.shiftY();
        if (cx >= 0f && cx <= (float) w && cy >= 0f && cy <= (float) h) return true;
        clearBounce();
        cancelEditMotion();
        scroller.abortAnimation();
        if (geo.layout.infinite) {
            Span span = cell.span;
            long x = Math.round(geo.startX + span.x * (double) geo.dx + (span.w * geo.dx - geo.gx - w) * 0.5);
            long y = Math.round(geo.startY + span.y * (double) geo.dy + (span.h * geo.dy - geo.gy - h) * 0.5);
            if (spacePaged && !choosingHome) {
                x = viewport.page(x, x, viewport.homeX(), (double) geo.dx * geo.layout.cols, 0f, 1f);
                y = viewport.page(y, y, viewport.homeY(), (double) geo.dy * geo.layout.rows, 0f, 1f);
            }
            moveTo(Compat.clamp(x, viewport.minX(), viewport.maxX()),
                    Compat.clamp(y, viewport.minY(), viewport.maxY()));
        } else {
            long x = geo.layout.paged
                    ? (cell.span.x / geo.layout.cols) * (long) w
                    : Math.round(cell.bounds.centerX() - w / 2f);
            moveTo(Compat.clamp(x, viewport.minX(), viewport.maxX()), 0L);
        }
        invalidate();
        return true;
    }

    public void goTo(String id) {
        Cell cell = findCell(id);
        Geometry geo = g;
        if (cell == null || geo == null) return;
        int w = getWidth();
        int h = getHeight();
        if (cell.bounds.left + viewport.shiftX() >= 0f && cell.bounds.right + viewport.shiftX() <= w
                && cell.bounds.top + viewport.shiftY() >= 0f && cell.bounds.bottom + viewport.shiftY() <= h) {
            return;
        }
        clearBounce();
        cancelEditMotion();
        scroller.abortAnimation();
        if (geo.layout.infinite) {
            Span span = cell.span;
            long x = Math.round(geo.startX + span.x * (double) geo.dx + (span.w * geo.dx - geo.gx - w) * 0.5);
            long y = Math.round(geo.startY + span.y * (double) geo.dy + (span.h * geo.dy - geo.gy - h) * 0.5);
            moveTo(x, y);
            if (spacePaged && !choosingHome) snap(0f, 0f);
        } else {
            long x = geo.layout.paged
                    ? (cell.span.x / geo.layout.cols) * (long) w
                    : (long) (cell.bounds.centerX() - w / 2f);
            moveTo(x, 0L);
        }
        invalidate();
    }

    private void moveTo(long x, long y) {
        viewport.move(x, y);
        // Recompute cached boxes only after travelling several screens. A live
        // drag uses a single origin until it commits so poses stay continuous.
        if (!viewport.needsRebase() || poses.isActive()) return;
        Geometry geo = g;
        if (geo == null) return;
        viewport.rebase();
        for (int i = 0; i < drawn.size(); i++) {
            Cell cell = drawn.get(i);
            spanBox.setSpan(cell.span, geo, geo.stretch, appInsetPx, viewport.baseX(), viewport.baseY());
            cell.bounds.set(spanBox.left, spanBox.top, spanBox.right, spanBox.bottom);
        }
    }

    private void configureViewport(Geometry geo, boolean reset) {
        viewport.configure(geo, model.p.getBoolean("board.customHome", false),
                model.number("board.homeX", 0), model.number("board.homeY", 0), reset);
        candidateCol = Integer.MIN_VALUE;
        candidateRow = Integer.MIN_VALUE;
    }

    /** Return the exact snapped rectangle used by setSpaceHome. No allocation while panning. */
    public boolean spaceHomeBounds(RectF out) {
        Geometry geo = g;
        if (geo == null || !geo.layout.infinite) {
            out.setEmpty();
            return false;
        }
        Layout l = geo.layout;
        int col = viewport.column(0f, l.cols);
        int row = viewport.row(0f, l.rows);
        if (col != candidateCol || row != candidateRow) {
            candidateCol = col;
            candidateRow = row;
            candidateX = col;
            candidateY = row;
            candidateValid = l.validHome(col, row);
            if (!candidateValid) {
                float best = Float.POSITIVE_INFINITY;
                for (int y = row - 2; y <= row + 2; y++) {
                    for (int x = col - 2; x <= col + 2; x++) {
                        if (viewport.pixel(x, geo.dx) < viewport.minX() || viewport.pixel(y, geo.dy) < viewport.minY()) {
                            continue;
                        }
                        float dx = (x - col) * geo.dx;
                        float dy = (y - row) * geo.dy;
                        float d = dx * dx + dy * dy;
                        if (d < best && l.validHome(x, y)) {
                            candidateValid = true;
                            candidateX = x;
                            candidateY = y;
                            best = d;
                        }
                    }
                }
            }
        }
        float x = EditMotion.localX(geo, candidateX, offset());
        float y = EditMotion.localY(geo, candidateY, offsetY());
        out.set(x, y, x + l.cols * geo.dx - geo.gx, y + l.rows * geo.dy - geo.gy);
        return candidateValid;
    }

    public boolean setSpaceHome() {
        Geometry geo = g;
        if (geo == null) return false;
        scroller.forceFinished(true);
        if (!spaceHomeBounds(rect)) return false;
        homeSaved = true;
        Compat.applyPrefs(model.p.edit()
                .putBoolean("board.customHome", true)
                .putInt("board.homeX", candidateX)
                .putInt("board.homeY", candidateY));
        configureViewport(geo, false);
        first(true);
        return true;
    }

    public void resetSpaceHome() {
        Geometry geo = g;
        if (geo == null) return;
        scroller.forceFinished(true);
        Compat.applyPrefs(model.p.edit()
                .remove("board.customHome")
                .remove("board.homeX")
                .remove("board.homeY"));
        configureViewport(geo, false);
        first(true);
    }

    public void first() {
        first(true);
    }

    /**
     * True when the viewport is exactly at its configured home offset. Used by the
     * HOME-intent no-op fast path so a settled desktop is not re-scrolled/re-prepared.
     */
    public boolean isAtHomeOrigin() {
        return g != null && offset() == viewport.homeX() && offsetY() == viewport.homeY();
    }

    /** Home is expressed in cells. A normalised scroller keeps long trips within Int limits. */
    public void first(boolean animate) {
        clearBounce();
        cancelEditMotion();
        scroller.forceFinished(true);
        if (!animate || (offset() == viewport.homeX() && offsetY() == viewport.homeY()) || allOff()) {
            moveTo(viewport.homeX(), viewport.homeY());
            invalidate();
            return;
        }
        returning = true;
        scrollX0 = offset();
        scrollY0 = offsetY();
        scroller.startScroll(0, 0, 1000000, 0, 380);
        postAnimInvalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        rebuild();
    }

    private float prefDp(String key, int def) {
        return model.number(key, def) * density;
    }

    public void rebuild() {
        int w = getWidth();
        int h = getHeight();
        if (w < 2 || h < 2) return;
        cancelGesture();
        cancelEditMotion();
        scroller.abortAnimation();
        clearBounce();
        readBounceStrength();
        editEnabled = home.p.getBoolean("motion.editEnabled", true) && !allOff();
        Layout l = model.layout;
        float ml = prefDp("left", 6);
        float mr = prefDp("right", 6);
        float mt = prefDp("top", 6);
        float mb = prefDp("bottom", 6) + extraBottomInsetPx;
        float sx = Math.min(1f, w * 0.84f / Math.max(1f, ml + mr));
        float sy = Math.min(1f, h * 0.84f / Math.max(1f, mt + mb));
        Geometry geo = new Geometry(w, h, l, model.p.getBoolean("stretch", false),
                ml * sx, mt * sy, mr * sx, mb * sy, prefDp("gapX", 6), prefDp("gapY", 6));
        Geometry old = g;
        long homeX = viewport.homeX();
        long homeY = viewport.homeY();
        boolean wasPaged = spacePaged;
        spacePaged = l.infinite && home.p.getBoolean("paged", false);
        boolean reset = old == null || old.layout.infinite != l.infinite || old.layout.paged != l.paged
                || (l.infinite && (old.width != w || old.height != h || old.dx != geo.dx || old.dy != geo.dy));
        configureViewport(geo, reset);
        if (!reset && old != null && l.paged) {
            viewport.move(Math.round((double) offset() / old.width) * (long) w, 0L);
        } else if (l.infinite && (homeX != viewport.homeX() || homeY != viewport.homeY())) {
            viewport.move(viewport.homeX(), viewport.homeY());
        } else if (!wasPaged && spacePaged) {
            viewport.move(
                viewport.page(offset(), offset(), viewport.homeX(), (double) geo.dx * l.cols, 0f, 0f),
                viewport.page(offsetY(), offsetY(), viewport.homeY(), (double) geo.dy * l.rows, 0f, 0f)
            );
        }
        viewport.rebase();
        g = geo;
        pageDots = model.p.getBoolean("dots", true);
        sizes.clear();
        drawn.clear();
        appInsetPx = prefDp("appInset", 0);
        ArrayList<Span> sorted = new ArrayList<Span>(l.spans);
        Collections.sort(sorted, SPAN_BY_X);
        for (int i = 0; i < sorted.size(); i++) {
            Span s = sorted.get(i);
            spanBox.setSpan(s, geo, geo.stretch, appInsetPx, viewport.baseX(), viewport.baseY());
            RectF r = new RectF(spanBox.left, spanBox.top, spanBox.right, spanBox.bottom);
            drawn.add(new Cell(s, r));
            LitePair<Integer, Integer> size = LitePair.create(
                Integer.valueOf(Math.round(r.width())),
                Integer.valueOf(Math.round(r.height()))
            );
            if (!sizes.contains(size)) sizes.add(size);
        }
        if (selection != null) {
            Cell cell = findCell(selection);
            if (cell == null || home.isLocked()) finishEdit();
            else select(cell);
        }
        home.prepare();
        invalidate();
    }

    @Override
    public void computeScroll() {
        if (allOff()) {
            scroller.forceFinished(true);
            return;
        }
        if (!scroller.computeScrollOffset()) return;
        if (returning) {
            double remaining = 1.0 - scroller.getCurrX() / 1000000.0;
            moveTo(
                viewport.homeX() + Math.round((scrollX0 - viewport.homeX()) * remaining),
                viewport.homeY() + Math.round((scrollY0 - viewport.homeY()) * remaining)
            );
        } else {
            moveTo(scrollX0 + scroller.getCurrX(), scrollY0 + scroller.getCurrY());
        }
        postAnimInvalidate();
    }

    private int scrollDelta(long n) {
        return (int) Compat.clamp(n, -500000000L, 500000000L);
    }

    private void snap(float v) {
        snap(v, 0f);
    }

    private void snap(float v, float vy) {
        Geometry geo = g;
        if (geo == null) return;
        boolean paged = geo.layout.paged || (spacePaged && !choosingHome);
        float threshold = 470f * density;
        returning = false;
        scroller.forceFinished(true);
        scrollX0 = offset();
        scrollY0 = offsetY();
        int w = getWidth();
        if (paged) {
            long toX;
            if (geo.layout.paged) {
                int signV = v > 0f ? 1 : (v < 0f ? -1 : 0);
                int page = Math.abs(v) > threshold
                        ? Math.round((float) origin / w) - signV
                        : Math.round((float) offset() / w);
                toX = page * (long) w;
            } else {
                toX = viewport.page(offset(), origin, viewport.homeX(), (double) geo.dx * geo.layout.cols, v, threshold);
            }
            long toY = geo.layout.paged
                    ? 0L
                    : viewport.page(offsetY(), originY, viewport.homeY(), (double) geo.dy * geo.layout.rows, vy, threshold);
            long x = Compat.clamp(toX, viewport.minX(), viewport.maxX());
            long y = Compat.clamp(toY, viewport.minY(), viewport.maxY());
            if (allOff()) {
                moveTo(x, y);
                invalidate();
                return;
            }
            scroller.startScroll(0, 0, scrollDelta(x - offset()), scrollDelta(y - offsetY()), 260);
        } else if (!allOff() && !choosingHome && (v != 0f || vy != 0f)) {
            scroller.fling(
                0, 0, -(int) v, -(int) vy,
                scrollDelta(viewport.minX() - offset()),
                scrollDelta(viewport.maxX() - offset()),
                scrollDelta(viewport.minY() - offsetY()),
                scrollDelta(viewport.maxY() - offsetY()),
                0, 0
            );
        }
        postAnimInvalidate();
    }

    private void updateDrop(Geometry geo, Cell item) {
        ghost.set(item.bounds);
        ghost.offsetTo(px - ghost.width() / 2f, py - ghost.height() / 2f);
        float insetX = (item.span.w * geo.dx - geo.gx - ghost.width()) * 0.5f;
        float insetY = (item.span.h * geo.dy - geo.gy - ghost.height()) * 0.5f;
        target.set(ghost);
        if (geo.layout.infinite) {
            dropX = viewport.column(ghost.left - insetX - geo.startX, item.span.w);
            dropY = viewport.row(ghost.top - insetY - geo.startY, item.span.h);
            target.offsetTo(EditMotion.localX(geo, dropX, offset()) + insetX,
                    EditMotion.localY(geo, dropY, offsetY()) + insetY);
        } else {
            int col = Compat.clamp(geo.col(ghost.left + (float) offset() - insetX), 0, 20000);
            dropX = geo.layout.paged
                    ? (col / geo.layout.cols) * geo.layout.cols + Math.min(col % geo.layout.cols, geo.layout.cols - item.span.w)
                    : col;
            dropY = Compat.clamp(Math.round((ghost.top - insetY - geo.startY) / geo.dy), 0, geo.layout.rows - item.span.h);
            target.offsetTo(geo.x(dropX) + viewport.shiftX() + insetX, geo.startY + dropY * geo.dy + insetY);
        }
    }

    // --- edit-motion helpers -------------------------------------------------------------

    private int motionDuration() {
        try {
            return new MotionSpec(home.p).duration;
        } catch (Throwable ignored) {
            return EditTiming.FALLBACK;
        }
    }

    private Interpolator motionCurve() {
        try {
            return new MotionSpec(home.p).interpolator();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int previewDuration() { return EditTiming.preview(motionDuration()); }
    private int targetDuration() { return EditTiming.target(motionDuration()); }
    private int settleDuration() { return EditTiming.settle(motionDuration()); }

    /** Ends every transient edit animation; committed geometry is already final. */
    private void cancelEditMotion() {
        removeCallbacks(previewSync);
        previewSyncScheduled = false;
        poses.clear();
        settleRunning = false;
        resizeAnimating = false;
        resizeCurve = null;
        targetView.cancel();
        previewPrimed = false;
        plannedKind = 0;
        plannedId = null;
    }

    /** Recomputes the selected tile's handle from the committed bounds (after an interrupt). */
    private void refreshSelectionHandle() {
        String id = selection;
        if (id == null) {
            handle.setEmpty();
            return;
        }
        Cell cell = findCell(id);
        if (cell == null) {
            handle.setEmpty();
            return;
        }
        rect.set(cell.bounds);
        rect.offset(viewport.shiftX(), viewport.shiftY());
        if (rect.right > 0f && rect.left < getWidth() && rect.bottom > 0f && rect.top < getHeight()) {
            handleFor(rect);
        } else {
            handle.setEmpty();
        }
    }

    private void schedulePreviewSync() {
        if (previewSyncScheduled) return;
        previewSyncScheduled = true;
        Compat.postOnAnimation(this, previewSync);
    }

    /**
     * Called from ACTION_MOVE and from the auto-scroll runnable (never onDraw). Recomputes
     * the drop slot, animates the target highlight and re-targets the yield preview only
     * when the slot actually changed. Layout.arrange runs on a private preview Layout.
     */
    private void syncDragPreview() {
        Geometry geo = g;
        Cell item = active;
        if (geo == null || item == null) return;
        if (!editEnabled || home.isLocked() || !holding || !moved || resizing) return;
        updateDrop(geo, item);
        long now = SystemClock.uptimeMillis();
        if (!previewPrimed) {
            targetView.snap(target);
            previewPrimed = true;
            plannedKind = 0;
        }
        String id = item.span.tile.id;
        if (plannedKind == 1 && id.equals(plannedId) && plannedA == dropX && plannedB == dropY) return;
        if (!previewPlanner.plan(geo, model.visible(), id, dropX, dropY)) return;
        Interpolator curve = motionCurve();
        if (!targetView.value.equals(target)) {
            targetView.moveTo(now, targetDuration(), curve, target);
        }
        retargetPoses(geo, item, now, previewDuration(), curve);
        plannedKind = 1;
        plannedId = id;
        plannedA = dropX;
        plannedB = dropY;
        invalidate();
    }

    /** Re-plans the resize preview when the snapped candidate size changes. */
    private void planResizePreview(Geometry geo, Cell cell, int cw, int ch, long now) {
        String id = cell.span.tile.id;
        if (plannedKind == 2 && id.equals(plannedId) && plannedW == cw && plannedH == ch
                && plannedA == cell.span.x && plannedB == cell.span.y) {
            return;
        }
        if (!previewPlanner.plan(geo, model.visible(), id, cell.span.x, cell.span.y, cw, ch)) return;
        retargetPoses(geo, cell, now, previewDuration(), motionCurve());
        plannedKind = 2;
        plannedId = id;
        plannedW = cw;
        plannedH = ch;
        plannedA = cell.span.x;
        plannedB = cell.span.y;
        invalidate();
    }

    /** Eases every non-dragged tile from its current displayed box to the planned boxes. */
    private void retargetPoses(Geometry geo, Cell item, long now, int durationMs, Interpolator curve) {
        float t0 = poses.fraction(now);
        for (int i = 0; i < drawn.size(); i++) {
            Cell c = drawn.get(i);
            if (c == item) continue;
            String id = c.span.tile.id;
            if (!(poses.isActive() && poses.sample(id, t0, poseFrom))) {
                poseFrom.set(c.bounds);
            }
            if (previewPlanner.box(id, geo, geo.stretch, appInsetPx, planBox, viewport.baseX(), viewport.baseY())) {
                poses.put(id, poseFrom, planBox);
            } else {
                poses.put(id, poseFrom, poseFrom);
            }
        }
        poses.start(now, durationMs, curve);
    }

    private void advanceResize(long now) {
        if (!resizeAnimating) return;
        float linear = Compat.clamp((float) (now - resizeStart) / (float) resizeDur, 0f, 1f);
        if (linear >= 1f) {
            resizeRect.set(resizeTo);
            resizeAnimating = false;
            return;
        }
        float t = resizeCurve != null ? resizeCurve.getInterpolation(linear) : linear;
        RectF f = resizeFrom;
        RectF to = resizeTo;
        resizeRect.set(
            f.left + (to.left - f.left) * t,
            f.top + (to.top - f.top) * t,
            f.right + (to.right - f.right) * t,
            f.bottom + (to.bottom - f.bottom) * t
        );
    }

    /** Saves each tile's on-screen rectangle before a commit so settle can start from it. */
    private void captureScreen(Cell item, RectF activeScreen, long now) {
        settleFrom.clear();
        float t = poses.fraction(now);
        for (int i = 0; i < drawn.size(); i++) {
            Cell c = drawn.get(i);
            if (c == item) continue;
            String id = c.span.tile.id;
            RectF r = new RectF();
            if (poses.isActive() && poses.sample(id, t, r)) {
                r.offset(viewport.shiftX(), viewport.shiftY());
            } else {
                r.set(c.bounds);
                r.offset(viewport.shiftX(), viewport.shiftY());
            }
            settleFrom.put(id, r);
        }
        settleFrom.put(item.span.tile.id, new RectF(activeScreen));
    }

    /**
     * Starts the post-drop settle. From-rectangles were captured in view coordinates
     * under the old scroll offset; they are shifted into content coordinates for the new
     * offset so the first animated frame is pixel-identical to the last preview frame.
     */
    private void startSettle(long now, int durationMs, Interpolator curve) {
        float newOffset = -viewport.shiftX();
        float newOffsetY = -viewport.shiftY();
        poses.clear();
        settleRunning = true;
        previewPrimed = false;
        plannedKind = 0;
        targetView.cancel();
        resizeAnimating = false;
        for (int i = 0; i < drawn.size(); i++) {
            Cell c = drawn.get(i);
            String id = c.span.tile.id;
            RectF f = settleFrom.get(id);
            if (f != null) {
                poses.put(
                    id,
                    f.left + newOffset, f.top + newOffsetY, f.right + newOffset, f.bottom + newOffsetY,
                    c.bounds.left, c.bounds.top, c.bounds.right, c.bounds.bottom
                );
            } else {
                poses.put(
                    id,
                    c.bounds.left, c.bounds.top, c.bounds.right, c.bounds.bottom,
                    c.bounds.left, c.bounds.top, c.bounds.right, c.bounds.bottom
                );
            }
        }
        settleFrom.clear();
        poses.start(now, durationMs, curve);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        syncChoosingHome();
        Geometry geo = g;
        if (geo == null) return;
        int w = getWidth();
        int h = getHeight();
        int wallLayer = home.motion.applyWallpaperScale(canvas, (float) w, (float) h);
        home.background(canvas);
        if (wallLayer >= 0) canvas.restoreToCount(wallLayer);
        int returnLayer = home.motion.applyDesktopReturn(canvas, (float) w, (float) h);
        Cell item = active;
        boolean dragging = holding && moved && item != null && !resizing;
        if (dragging) {
            float edge = 40f * density;
            int speedX = px < edge ? -10 : (px > w - edge ? 10 : 0);
            int speedY = !geo.layout.infinite ? 0 : (py < edge ? -10 : (py > h - edge ? 10 : 0));
            if (speedX != 0 || speedY != 0) {
                int extra;
                if (geo.layout.infinite) extra = 0;
                else if (geo.layout.paged) extra = w;
                else extra = Math.max(w / 2, (int) geo.dx);
                long before = offset();
                long beforeY = offsetY();
                viewport.move(offset() + Math.round(speedX * density),
                        offsetY() + Math.round(speedY * density), (long) extra);
                long delta = offset() - before;
                long deltaY = offsetY() - beforeY;
                if (delta != 0L || deltaY != 0L) {
                    if (editEnabled && previewPrimed) {
                        targetView.shift(-(float) delta, -(float) deltaY);
                        schedulePreviewSync();
                    }
                    postAnimInvalidate();
                }
            }
        }
        int bounceLayer = -1;
        if (bounceX != 0f || bounceY != 0f) {
            bounceLayer = canvas.save();
            canvas.scale(bounceScaleX(), bounceScaleY(),
                    bounceX > 0f ? 0f : (float) w,
                    bounceY > 0f ? 0f : (float) h);
            canvas.translate(bounceX, bounceY);
        }
        long now = SystemClock.uptimeMillis();
        float poseT = poses.fraction(now);
        float cull = 48f * density + Math.max(Math.abs(bounceX), Math.abs(bounceY));
        boolean showLabels = home.visuals.getLabels();
        for (int i = 0; i < drawn.size(); i++) {
            Cell cell = drawn.get(i);
            if (cell == item && (dragging || resizing)) continue;
            boolean posed = poses.isActive() && poses.sample(cell.span.tile.id, poseT, rect);
            if (!posed) rect.set(cell.bounds);
            rect.offset(viewport.shiftX(), viewport.shiftY());
            if (rect.right < -cull || rect.left > w + cull || rect.bottom < -cull || rect.top > h + cull) {
                // A fast pan can take an animated removal off screen before its callback.
                TileFx hidden = tileFx.get(cell.span.tile.id);
                if (hidden != null && now - hidden.start >= fxDuration()) {
                    tileFx.remove(cell.span.tile.id);
                    if (hidden.onDone != null) post(hidden);
                }
                continue;
            }
            float press = cell.span.tile.id.equals(pressId) ? pressValue : 0f;
            TileFx fx = tileFx.get(cell.span.tile.id);
            if (fx == null) {
                home.paintTile(canvas, cell.span, rect, cell == item && !moved, showLabels, press, false);
            } else {
                float p = Compat.clamp((float) (now - fx.start) / (float) fxDuration(), 0f, 1f);
                float t = fxEase.getInterpolation(p);
                if (fx.kind == 0) {
                    float dy = -rect.height() * 0.9f * (1f - t);
                    int l = Compat.saveLayerAlpha(
                        canvas, tmpRect,
                        rect.left - 16f * density, rect.top - rect.height() * 0.95f - 16f * density,
                        rect.right + 16f * density, rect.bottom + 16f * density,
                        (int) (t * 255f)
                    );
                    canvas.translate(0f, dy);
                    home.paintTile(canvas, cell.span, rect, false);
                    canvas.restoreToCount(l);
                    if (p >= 1f) tileFx.remove(cell.span.tile.id);
                } else if (fx.kind == 1) {
                    if (p >= 1f) {
                        tileFx.remove(cell.span.tile.id);
                        post(fx);
                        continue;
                    }
                    float dy = -rect.height() * 0.9f * t;
                    int l = Compat.saveLayerAlpha(
                        canvas, tmpRect,
                        rect.left - 16f * density, rect.top - rect.height() * 0.95f - 16f * density,
                        rect.right + 16f * density, rect.bottom + 16f * density,
                        (int) ((1f - t) * 255f)
                    );
                    canvas.translate(0f, dy);
                    home.paintTile(canvas, cell.span, rect, false);
                    canvas.restoreToCount(l);
                } else {
                    RectF f = fx.from != null ? fx.from : rect;
                    float cx = rect.centerX();
                    float cy = rect.centerY();
                    float sx = f.width() / Math.max(rect.width(), 0.01f);
                    float sy = f.height() / Math.max(rect.height(), 0.01f);
                    float k = 1f - t;
                    float dx = (f.centerX() - cx) * k;
                    float dy2 = (f.centerY() - cy) * k;
                    canvas.save();
                    canvas.translate(cx + dx, cy + dy2);
                    canvas.scale(1f + (sx - 1f) * k, 1f + (sy - 1f) * k);
                    canvas.translate(-cx, -cy);
                    home.paintTile(canvas, cell.span, rect, false);
                    canvas.restore();
                    if (p >= 1f) tileFx.remove(cell.span.tile.id);
                }
            }
        }
        if (!tileFx.isEmpty()) postAnimInvalidate();
        int accentColor = home.visuals.getAccent();
        float visualsRadius = home.visuals.getRadius();
        if (dragging) {
            updateDrop(geo, item);
            if (editEnabled && !home.isLocked() && previewPrimed) {
                targetView.update(now);
            } else {
                targetView.snap(target);
            }
            guide.setColor(accentColor);
            guide.setAlpha(95);
            RectF tr = targetView.value;
            float dropRadius = Math.min(visualsRadius, Math.min(tr.width(), tr.height()) * 0.5f);
            canvas.drawRoundRect(tr, dropRadius, dropRadius, guide);
            if (editEnabled && !home.isLocked() && previewPrimed
                    && (dropX != item.span.x || dropY != item.span.y)) {
                // Landing preview: a translucent copy of the dragged tile at the highlighted
                // target slot, so the user can see exactly where it will settle while the
                // other tiles yield to their preview positions.
                float margin = Math.max(48f * density, Math.min(tr.width(), tr.height()) * 0.4f);
                landingLayer.set(tr.left - margin, tr.top - margin, tr.right + margin, tr.bottom + margin);
                int layer = Compat.saveLayerAlpha(canvas, tmpRect,
                        landingLayer.left, landingLayer.top, landingLayer.right, landingLayer.bottom, 120);
                home.paintTile(canvas, item.span, tr, false);
                canvas.restoreToCount(layer);
                border.setColor(accentColor);
                canvas.drawRoundRect(tr, dropRadius, dropRadius, border);
            }
            home.paintTile(canvas, item.span, ghost, true);
        }
        if (resizing && item != null) {
            advanceResize(now);
            guide.setColor(accentColor);
            guide.setAlpha(68);
            canvas.drawRoundRect(resizeRect, visualsRadius, visualsRadius, guide);
            outline(canvas, resizeRect);
        } else if (selection != null && !dragging) {
            Cell selected = findCell(selection);
            if (selected != null) {
                boolean posed = poses.isActive() && poses.sample(selected.span.tile.id, poseT, target);
                if (!posed) target.set(selected.bounds);
                target.offset(viewport.shiftX(), viewport.shiftY());
                if (target.right > 0f && target.left < w && target.bottom > 0f && target.top < h) {
                    outline(canvas, target);
                } else {
                    handle.setEmpty();
                }
            }
        }
        if (bounceLayer >= 0) canvas.restoreToCount(bounceLayer);
        if (returnLayer >= 0) canvas.restoreToCount(returnLayer);
        drawGarahoFocusAndBadges(canvas, geo, accentColor, visualsRadius);
        if (geo.layout.paged && pageDots && geo.pages > 1) {
            int current = Compat.clamp(Math.round((float) offset() / w), 0, geo.pages - 1);
            int count = Math.min(11, geo.pages);
            int start = Compat.clamp(current - 5, 0, geo.pages - count);
            for (int p = 0; p < count; p++) {
                guide.setColor(p + start == current ? accentColor : 0x66808791);
                canvas.drawCircle(
                    w / 2f + (p - (count - 1) / 2f) * 11f * density,
                    h - 11f * density,
                    p + start == current ? 3f * density : 2f * density,
                    guide
                );
            }
        }
        if (settleRunning && poses.done(now)) {
            // Settled: the drawn cells now sit exactly at the pose targets. Drop the pose
            // map so a later touch/rebuild never sees stale transient state.
            poses.clear();
            settleRunning = false;
            previewPrimed = false;
            plannedKind = 0;
            targetView.cancel();
        }
        if ((poses.isActive() && !poses.done(now)) || resizeAnimating || targetView.isActive()) {
            postAnimInvalidate();
        }
        home.syncAppWidgets();
    }

    /** Any redraw may move tile content; host widget views follow on the next sync. */
    @Override
    public void invalidate() {
        if (home != null) home.widgetsDirty = true;
        super.invalidate();
    }

    @Override
    public void postInvalidate() {
        if (home != null) home.widgetsDirty = true;
        super.postInvalidate();
    }

    /**
     * Marks hosted widgets dirty and schedules a redraw for the next animation frame.
     * View.postInvalidateOnAnimation is API 16, so it is reached through Compat.
     */
    public void invalidateNextFrame() {
        if (home != null) home.widgetsDirty = true;
        Compat.postInvalidateOnAnimation(this);
    }

    // --- edge bounce helpers ------------------------------------------------------------

    private void readBounceStrength() {
        bounceStrength = allOff() ? 0 : Compat.clamp(home.model.number("board.bounce", 60), 0, 100);
    }

    private float bounceLimitY() {
        return density * bounceStrength * 1.5f;
    }

    private float bounceLimitX() {
        return density * bounceStrength * 0.65f;
    }

    private float rubberBand(float raw, float limit) {
        if (raw <= 0f || limit <= 0f) return 0f;
        return (float) (limit * (1.0 - Math.exp(-raw / limit)));
    }

    private float bounceScaleX() {
        float limit = bounceLimitX();
        return limit <= 0f ? 1f : 1f + 0.04f * bounceStrength / 100f * Math.min(Math.abs(bounceX) / limit, 1.35f);
    }

    private float bounceScaleY() {
        float limit = bounceLimitY();
        return limit <= 0f ? 1f : 1f + 0.06f * bounceStrength / 100f * Math.min(Math.abs(bounceY) / limit, 1.35f);
    }

    /** Per-axis signed pull. Normal mode always leaves Y untouched. */
    private float pull(long over, float limit) {
        float raw = (float) over;
        float sign = raw > 0f ? 1f : (raw < 0f ? -1f : 0f);
        return rubberBand(Math.max(0f, Math.abs(raw) - slop), limit) * sign;
    }

    private void startBounceReturn() {
        if (bounceAnimator != null) bounceAnimator.cancel();
        if (allOff()) {
            clearBounce();
            return;
        }
        if (bounceX == 0f && bounceY == 0f) {
            bounceAnimator = null;
            return;
        }
        bounceFromX = bounceX;
        bounceFromY = bounceY;
        final AnimDriver anim = AnimDriver.ofFloat(1f, 0f)
                .setDuration(320L)
                .setInterpolator(bounceEase);
        anim.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float fraction) {
                bounceX = bounceFromX * value;
                bounceY = bounceFromY * value;
                invalidate();
            }
        });
        anim.setEndListener(new AnimDriver.EndListener() {
            @Override
            public void onEnd(boolean cancelled) {
                if (bounceAnimator == anim) {
                    bounceAnimator = null;
                    bounceFromX = 0f;
                    bounceFromY = 0f;
                    bounceX = 0f;
                    bounceY = 0f;
                    invalidate();
                }
            }
        });
        bounceAnimator = anim;
        anim.start();
    }

    private void clearBounce() {
        if (bounceAnimator != null) {
            bounceAnimator.cancel();
            bounceAnimator = null;
        }
        bounceFromX = 0f;
        bounceFromY = 0f;
        bounceX = 0f;
        bounceY = 0f;
    }

    private void clearPress() {
        if (pressAnimator != null) {
            pressAnimator.cancel();
            pressAnimator = null;
        }
        pressId = null;
        pressValue = 0f;
        pressTarget = 0f;
    }

    private void animatePress(float targetVal, long duration) {
        if (allOff()) {
            clearPress();
            return;
        }
        if (pressAnimator != null) pressAnimator.cancel();
        pressTarget = targetVal;
        final AnimDriver anim = AnimDriver.ofFloat(pressValue, targetVal)
                .setDuration(duration)
                .setInterpolator(pressEase);
        anim.setUpdateListener(new AnimDriver.UpdateListener() {
            @Override
            public void onUpdate(float value, float fraction) {
                pressValue = Compat.clamp(value, 0f, 1f);
                invalidate();
            }
        });
        anim.setEndListener(new AnimDriver.EndListener() {
            @Override
            public void onEnd(boolean cancelled) {
                if (pressAnimator == anim) {
                    pressAnimator = null;
                    if (pressTarget == 0f) {
                        pressId = null;
                        pressValue = 0f;
                        invalidate();
                    }
                }
            }
        });
        pressAnimator = anim;
        anim.start();
    }

    private void startPress(String id) {
        if (allOff()) return;
        pressId = id;
        animatePress(1f, 95L);
    }

    private void releasePress() {
        if (pressId != null) animatePress(0f, 115L);
    }

    private void cancelGesture() {
        removeCallbacks(hold);
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        active = null;
        holding = false;
        moved = false;
        resizing = false;
        entered = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        clearBounce();
        clearPress();
        cancelGesture();
        cancelEditMotion();
        settleFrom.clear();
        super.onDetachedFromWindow();
    }

    /** Global all-off switch: stop every board animator and restore resting geometry now. */
    public void stopMotionAnimations() {
        clearBounce();
        clearPress();
        cancelEditMotion();
        scroller.abortAnimation();
        settleFrom.clear();
        invalidate();
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private boolean verticalSwipeAllowed(float dy) {
        return home.p.getBoolean(dy < 0f ? "gesture.swipeDrawer" : "gesture.swipeSettings", true);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        syncChoosingHome();
        Geometry geo = g;
        if (geo == null) return false;
        px = e.getX();
        py = e.getY();
        float dx = px - downX;
        float dy = py - downY;
        switch (Compat.getActionMasked(e)) {
            case MotionEvent.ACTION_DOWN: {
                // A touch during the non-interactive settle finishes it immediately, so the
                // committed layout (and its handle) is what the new gesture hit-tests.
                cancelEditMotion();
                clearPress();
                if (selection != null) refreshSelectionHandle();
                else handle.setEmpty();
                cancelGesture();
                editEnabled = home.p.getBoolean("motion.editEnabled", true) && !allOff();
                wasScrolling = !scroller.isFinished();
                scroller.forceFinished(true);
                clearBounce();
                readBounceStrength();
                downX = px;
                downY = py;
                origin = offset();
                originY = offsetY();
                active = null;
                if (!choosingHome) {
                    float bx = px - viewport.shiftX();
                    float by = py - viewport.shiftY();
                    for (int i = 0; i < drawn.size(); i++) {
                        Cell c = drawn.get(i);
                        if (c.bounds.contains(bx, by)) {
                            active = c;
                            break;
                        }
                    }
                }
                String selected = selection;
                if (selected != null && handle.contains(px, py) && allowed.size() > 1 && !home.isLocked()) {
                    active = findCell(selected);
                    if (active != null) {
                        resizing = true;
                        holding = true;
                        resizePrimed = false;
                        resize(active, geo);
                    }
                } else if (selected != null && active != null && !home.isLocked()) {
                    holding = true;
                } else if (!choosingHome) {
                    postDelayed(hold, (long) ViewConfiguration.getLongPressTimeout());
                }
                Cell pressedCell = active;
                if (pressedCell != null && !resizing) {
                    startPress(pressedCell.span.tile.id);
                }
                velocity = VelocityTracker.obtain();
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved = true;
                    removeCallbacks(hold);
                    clearPress();
                }
                if (resizing && active != null) {
                    resize(active, geo);
                }
                if (!holding && !resizing && moved) {
                    if (geo.layout.infinite || Math.abs(dx) > Math.abs(dy)) {
                        long raw = origin - Math.round((double) dx);
                        long rawY = geo.layout.infinite ? originY - Math.round((double) dy) : 0L;
                        moveTo(raw, rawY);
                        // Keep the chooser's frame and live board precisely aligned.
                        bounceX = choosingHome ? 0f : pull(offset() - raw, bounceLimitX());
                        bounceY = (!choosingHome && geo.layout.infinite) ? pull(offsetY() - rawY, bounceLimitY()) : 0f;
                    } else {
                        bounceX = 0f;
                        bounceY = 0f;
                    }
                } else if (holding && moved && !resizing && active != null && editEnabled && !home.isLocked()) {
                    syncDragPreview();
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                if (velocity != null) {
                    velocity.addMovement(e);
                    velocity.computeCurrentVelocity(1000);
                }
                Cell cell = active;
                boolean settling = false;
                if (choosingHome) {
                    // No-op in space home chooser mode
                } else if (resizing && cell != null) {
                    resize(cell, geo);
                    Tile.Size sz = allowed.get(choice);
                    Tile t = cell.span.tile;
                    if (editEnabled) {
                        long now = SystemClock.uptimeMillis();
                        Interpolator curve = motionCurve();
                        captureScreen(cell, resizeRect, now);
                        t.w = sz.w;
                        t.h = sz.h;
                        model.place(t, cell.span.x, cell.span.y);
                        rebuild();
                        goTo(t.id);
                        startSettle(now, settleDuration(), curve);
                        settling = true;
                    } else {
                        t.w = sz.w;
                        t.h = sz.h;
                        model.place(t, cell.span.x, cell.span.y);
                        rebuild();
                        goTo(t.id);
                    }
                } else if (holding && cell != null && entered && !moved
                        && cell.span.tile.isApp() && !cell.span.tile.id.startsWith("widget/")) {
                    App app = model.installed.get(cell.span.tile.id);
                    if (app != null) {
                        home.appActions(app, false, home.anchorForTile(cell.span.tile.id), null, null);
                    }
                } else if (holding && cell != null && entered && !moved
                        && (!cell.span.tile.isApp() || cell.span.tile.id.startsWith("widget/"))) {
                    Tile tile = cell.span.tile;
                    finishEdit();
                    home.options(tile, false, home.anchorForTile(tile.id));
                } else if (holding && home.isLocked()) {
                    // Locked
                } else if (holding && cell != null && moved) {
                    select(cell);
                    updateDrop(geo, cell);
                    if (editEnabled) {
                        long now = SystemClock.uptimeMillis();
                        Interpolator curve = motionCurve();
                        captureScreen(cell, ghost, now);
                        model.place(cell.span.tile, dropX, dropY);
                        rebuild();
                        snap(0f, 0f);
                        startSettle(now, settleDuration(), curve);
                        settling = true;
                    } else {
                        model.place(cell.span.tile, dropX, dropY);
                        rebuild();
                        snap(0f, 0f);
                    }
                } else if (holding && cell != null && !entered) {
                    if (cell.span.tile.id.equals(selection)) {
                        finishEdit();
                        home.options(cell.span.tile, false, home.anchorForTile(cell.span.tile.id));
                    } else {
                        select(cell);
                    }
                } else if (holding) {
                    // Empty-space hold completed
                } else if (geo.layout.infinite && (moved || wasScrolling)) {
                    float vx = Math.abs(dx) > slop && velocity != null ? velocity.getXVelocity() : 0f;
                    float vy = Math.abs(dy) > slop && velocity != null ? velocity.getYVelocity() : 0f;
                    snap(vx, vy);
                } else if (moved && Math.abs(dy) > Math.max(Math.abs(dx), 38f * density)) {
                    // The up/down desktop swipe switches are independent. When the
                    // matching switch is off the gesture is just an ordinary snap and
                    // never opens the drawer or settings.
                    if (verticalSwipeAllowed(dy)) {
                        snap(0f, 0f);
                        if (dy < 0f) home.drawer();
                        else home.settings();
                    } else {
                        snap(velocity != null ? velocity.getXVelocity() : 0f, 0f);
                        // With the settings gesture switched off, a downward pull
                        // falls through to the system notification shade instead.
                        if (dy > 0f) home.notificationShade();
                    }
                } else if (moved && downX > getWidth() - 24f * density && dx < -38f * density) {
                    moveTo(origin, 0L);
                    home.drawer();
                } else if (moved || wasScrolling) {
                    snap(velocity != null ? velocity.getXVelocity() : 0f, 0f);
                } else if (selection != null) {
                    finishEdit();
                } else if (cell != null) {
                    performClick();
                    rect.set(cell.bounds);
                    rect.offset(viewport.shiftX(), viewport.shiftY());
                    home.tap(cell.span, rect, (px - rect.left) / rect.width(), (py - rect.top) / rect.height());
                }
                startBounceReturn();
                releasePress();
                cancelGesture();
                if (!settling) cancelEditMotion();
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                startBounceReturn();
                releasePress();
                cancelGesture();
                cancelEditMotion();
                snap(0f, 0f);
                break;
            }
        }
        if (velocity != null) velocity.addMovement(e);
        invalidate();
        return true;
    }

    /** Zero-allocation Garaho focus highlight, KYF42 status bar bar-focus, and numeric corner badges. */
    private void drawGarahoFocusAndBadges(Canvas c, Geometry geo, int accentColor, float tileRadius) {
        if (geo == null) return;
        boolean modern = home.visuals.isModern();
        int fColor = (!modern && layerConfig.focusColor != 0) ? layerConfig.focusColor : accentColor;
        // Numeric corner badges in Selection State
        if (isSelectionState() && layerConfig.showNumericBadges && keypadMoveId == null && keypadResizeId == null) {
            badgeBg.setColor(zes.grh.compat.ColorMath.setAlpha(0xFF0F172A, 175));
            badgeTxt.setColor(0xFFFFFFFF);
            for (int i = 0; i < drawn.size(); i++) {
                Cell cell = drawn.get(i);
                String b = FocusNavigator.badgeForCell(cell.span.x, cell.span.y, geo.layout.cols, geo.layout.rows);
                if (b == null) continue;
                float bx = cell.bounds.left + viewport.shiftX() + 3f * density;
                float by = cell.bounds.top + viewport.shiftY() + 3f * density;
                float sz = 14f * density;
                focusRect.set(bx, by, bx + sz, by + sz);
                c.drawRoundRect(focusRect, 3f * density, 3f * density, badgeBg);
                c.drawText(b, focusRect.centerX(), focusRect.centerY() - (badgeTxt.ascent() + badgeTxt.descent()) * 0.5f, badgeTxt);
            }
        }
        // KYF42-style top Status Bar full-width focus highlight (blue + white dual stroke)
        if (isStatusBarFocused()) {
            float barH = Math.max(22f * density, 24f * density);
            sbRect.set(2f * density, 2f * density, getWidth() - 2f * density, barH);
            focusFill.setColor(zes.grh.compat.ColorMath.setAlpha(0xFF2563EB, 72));
            c.drawRoundRect(sbRect, 4f * density, 4f * density, focusFill);
            focusOuter.setColor(0xFFFFFFFF);
            focusOuter.setStrokeWidth(3f * density);
            c.drawRoundRect(sbRect, 4f * density, 4f * density, focusOuter);
            focusStroke.setColor(0xFF2563EB);
            focusStroke.setStrokeWidth(1.8f * density);
            c.drawRoundRect(sbRect, 4f * density, 4f * density, focusStroke);
            return;
        }
        String fid = getFocusedTileId();
        if (fid == null) return;
        Cell fc = findCell(fid);
        if (fc == null) return;
        focusRect.set(fc.bounds);
        focusRect.offset(viewport.shiftX(), viewport.shiftY());
        float rad = Math.min(tileRadius, Math.min(focusRect.width(), focusRect.height()) * 0.5f);
        float sw = layerConfig.focusStrokeDp * density;
        int op = Math.max(25, Math.min(255, layerConfig.focusOpacity * 255 / 100));
        if (keypadMoveId != null || keypadResizeId != null) {
            focusStroke.setColor(0xFFFACC15);
            focusStroke.setStrokeWidth(sw + 1f * density);
            c.drawRoundRect(focusRect, rad, rad, focusStroke);
            return;
        }
        if (modern) {
            // Modern: one clean accent stroke, no translucent fill and no outer halo. Move/
            // resize keeps its yellow guide above so edits remain unmistakable.
            focusStroke.setColor(accentColor);
            focusStroke.setStrokeWidth(Math.max(2f * density, sw));
            c.drawRoundRect(focusRect, rad, rad, focusStroke);
            return;
        }
        if (layerConfig.focusStyle == FocusAndLayerConfig.STYLE_SOLID_FILL
                || layerConfig.focusStyle == FocusAndLayerConfig.STYLE_TRANSLUCENT_FILL
                || layerConfig.focusStyle == FocusAndLayerConfig.STYLE_FILL_AND_BORDER) {
            focusFill.setColor(zes.grh.compat.ColorMath.setAlpha(fColor, Math.min(95, op / 2)));
            c.drawRoundRect(focusRect, rad, rad, focusFill);
        }
        if (layerConfig.focusStyle == FocusAndLayerConfig.STYLE_DOUBLE_BORDER) {
            focusOuter.setColor(0xFFFFFFFF);
            focusOuter.setStrokeWidth(sw + 1.5f * density);
            c.drawRoundRect(focusRect, rad, rad, focusOuter);
        }
        focusStroke.setColor(zes.grh.compat.ColorMath.setAlpha(fColor, op));
        focusStroke.setStrokeWidth(sw);
        c.drawRoundRect(focusRect, rad, rad, focusStroke);
    }
}
