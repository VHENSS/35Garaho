package zes.grh.ui.launcher;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.HorizontalScrollView;
import android.widget.RemoteViews;
import android.widget.ScrollView;
import android.widget.TextView;
import zes.grh.R;
import zes.grh.compat.Compat;
import zes.grh.core.grid.Board;

/**
 * Interactive AppWidgetHostView. Normal taps, scrolling and button clicks inside the
 * widget reach the widget itself; a long-press (without moving) hands the gesture to
 * the Board so the tile can be dragged, resized, reconfigured or removed like any tile.
 */
public class BoardWidgetView extends AppWidgetHostView {
    /** Pixel size last committed with updateAppWidgetSize; used to defer re-renders. */
    public int appliedW = 0;
    public int appliedH = 0;
    public float appliedRadius = -1f;
    public String tileId = null;
    public int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    private final int slop;
    private final int[] boardLoc = new int[2];
    private final Path roundPath = new Path();
    private final RectF roundRect = new RectF();
    private int lastClipW = -1;
    private int lastClipH = -1;
    private float lastClipR = -1f;

    private float downX = 0f;
    private float downY = 0f;
    private boolean longPending = false;
    private boolean dragging = false;
    private boolean forwardEdit = false;
    private boolean scrollingBoard = false;
    private float cornerRadiusPx = 0f;
    private Board board = null;
    private Home home = null;

    private final Runnable longPress = new Runnable() {
        @Override
        public void run() {
            longPending = false;
            Home h = home;
            if (h == null || h.isLocked()) return;
            Board b = board;
            String id = tileId;
            if (b == null || id == null) return;
            dragging = true;
            scrollingBoard = false;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            b.getLocationOnScreen(boardLoc);
            b.beginExternalDrag(id, downX - boardLoc[0], downY - boardLoc[1]);
        }
    };

    public BoardWidgetView(Context context) {
        super(context);
        this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(false);
        setClipChildren(true);
        setClipToPadding(true);
    }

    /** Bind the launcher surfaces once the view is attached. */
    public void attach(Home home, Board board) {
        this.home = home;
        this.board = board;
    }

    @Override
    public void setAppWidget(int appWidgetId, AppWidgetProviderInfo info) {
        this.widgetId = appWidgetId;
        super.setAppWidget(appWidgetId, info);
        // Strip legacy API-14 default widget padding so widgets align cleanly with the tile grid.
        setPadding(0, 0, 0, 0);
    }

    @Override
    public void updateAppWidget(RemoteViews remoteViews) {
        super.updateAppWidget(remoteViews);
        refreshChildLayout();
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        super.addView(child, index, params);
        refreshChildLayout();
    }

    private void refreshChildLayout() {
        int w = getWidth();
        if (w <= 0) {
            ViewGroup.LayoutParams lp = getLayoutParams();
            w = lp != null ? lp.width : 0;
        }
        int h = getHeight();
        if (h <= 0) {
            ViewGroup.LayoutParams lp = getLayoutParams();
            h = lp != null ? lp.height : 0;
        }
        if (w > 0 && h > 0) {
            measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            );
            layout(getLeft(), getTop(), getLeft() + w, getTop() + h);
            invalidate();
        }
        post(new Runnable() {
            @Override
            public void run() {
                requestLayout();
                invalidate();
            }
        });
    }

    /** Clip the hosted widget cleanly to the launcher's tile corner radius via pre-allocated Path. */
    public void applyCornerRadius(float radiusPx) {
        float clamped = radiusPx < 0f ? 0f : radiusPx;
        if (Math.abs(clamped - appliedRadius) < 0.5f) return;
        appliedRadius = clamped;
        cornerRadiusPx = clamped;
        lastClipW = -1;
        invalidate();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (cornerRadiusPx > 0.5f) {
            int w = getWidth();
            int h = getHeight();
            if (w > 0 && h > 0) {
                float r = Math.min(cornerRadiusPx, Math.min(w, h) * 0.5f);
                if (w != lastClipW || h != lastClipH || Math.abs(r - lastClipR) > 0.25f) {
                    roundPath.rewind();
                    roundRect.set(0f, 0f, (float) w, (float) h);
                    roundPath.addRoundRect(roundRect, r, r, Path.Direction.CW);
                    lastClipW = w;
                    lastClipH = h;
                    lastClipR = r;
                }
                int sc = canvas.save();
                try {
                    canvas.clipPath(roundPath);
                } catch (UnsupportedOperationException ignored) {
                    // Some API 14-17 hardware-accelerated surfaces do not support clipPath.
                }
                super.dispatchDraw(canvas);
                canvas.restoreToCount(sc);
                return;
            }
        }
        super.dispatchDraw(canvas);
    }

    @Override
    protected View getErrorView() {
        TextView tv = new TextView(getContext());
        tv.setText(R.string.widget_host_failed);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        int ink = home != null ? home.getInk() : 0xff555555;
        tv.setTextColor(ink);
        int pad = (int) (8f * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);
        return tv;
    }

    private void forwardToBoard(MotionEvent ev) {
        Board b = board;
        if (b == null) return;
        b.getLocationOnScreen(boardLoc);
        MotionEvent mapped = MotionEvent.obtain(ev);
        try {
            mapped.setLocation(ev.getRawX() - boardLoc[0], ev.getRawY() - boardLoc[1]);
            b.onTouchEvent(mapped);
        } finally {
            mapped.recycle();
        }
    }

    private void forwardSyntheticDown(MotionEvent ev) {
        Board b = board;
        if (b == null) return;
        b.getLocationOnScreen(boardLoc);
        MotionEvent down = MotionEvent.obtain(
            ev.getDownTime(), ev.getDownTime(), MotionEvent.ACTION_DOWN,
            downX - boardLoc[0], downY - boardLoc[1], 0
        );
        try {
            b.onTouchEvent(down);
        } finally {
            down.recycle();
        }
    }

    /** True when any visible descendant under (x, y) can scroll horizontally in direction. */
    private boolean canChildScrollHorizontally(View view, float x, float y, int direction) {
        if (view != this) {
            if (view instanceof HorizontalScrollView) return true;
            if (Compat.canScrollHorizontally(view, direction)) return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            float sx = x + vg.getScrollX();
            float sy = y + vg.getScrollY();
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View child = vg.getChildAt(i);
                if (child.getVisibility() != VISIBLE) continue;
                float tx = Compat.getViewTranslationX(child);
                float ty = Compat.getViewTranslationY(child);
                if (sx >= child.getLeft() + tx && sx < child.getRight() + tx
                    && sy >= child.getTop() + ty && sy < child.getBottom() + ty
                    && canChildScrollHorizontally(child, sx - child.getLeft() - tx, sy - child.getTop() - ty, direction)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True when any visible descendant under (x, y) is a vertically scrollable widget container. */
    private boolean hasVerticalScrollableChild(View view, float x, float y, int direction) {
        if (view != this) {
            if (view instanceof AbsListView || view instanceof ScrollView || Compat.isAdapterViewAnimator(view)) {
                return true;
            }
            if (Compat.canScrollVertically(view, direction)) {
                return true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            float sx = x + vg.getScrollX();
            float sy = y + vg.getScrollY();
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View child = vg.getChildAt(i);
                if (child.getVisibility() != VISIBLE) continue;
                float tx = Compat.getViewTranslationX(child);
                float ty = Compat.getViewTranslationY(child);
                if (sx >= child.getLeft() + tx && sx < child.getRight() + tx
                    && sy >= child.getTop() + ty && sy < child.getBottom() + ty
                    && hasVerticalScrollableChild(child, sx - child.getLeft() - tx, sy - child.getTop() - ty, direction)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(longPress);
        longPending = false;
        dragging = false;
        forwardEdit = false;
        scrollingBoard = false;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        Board b = board;
        int action = Compat.getActionMasked(ev);
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getRawX();
            downY = ev.getRawY();
            dragging = false;
            scrollingBoard = false;
            forwardEdit = b != null && b.isEditing();
            if (forwardEdit) {
                removeCallbacks(longPress);
                longPending = false;
                return true;
            }
            longPending = true;
            removeCallbacks(longPress);
            postDelayed(longPress, (long) ViewConfiguration.getLongPressTimeout());
            return false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (dragging || forwardEdit || scrollingBoard) return true;
            float dx = ev.getRawX() - downX;
            float dy = ev.getRawY() - downY;
            if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                removeCallbacks(longPress);
                longPending = false;
                // Let horizontal desktop page swipes (and 2D pans in Infinite Space when no
                // scrollable list/stack sits under the finger) glide smoothly over clickable widgets.
                boolean horizSwipe = Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.15f
                    && !canChildScrollHorizontally(this, ev.getX(), ev.getY(), dx > 0f ? -1 : 1);
                boolean infiniteSpace = home != null && home.model != null && home.model.layout != null
                    && home.model.layout.infinite;
                boolean spaceVertSwipe = infiniteSpace
                    && Math.abs(dy) > slop && Math.abs(dy) >= Math.abs(dx)
                    && !hasVerticalScrollableChild(this, ev.getX(), ev.getY(), dy > 0f ? -1 : 1);
                if (horizSwipe || spaceVertSwipe) {
                    scrollingBoard = true;
                    forwardSyntheticDown(ev);
                    forwardToBoard(ev);
                    return true;
                }
            }
            return false;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(longPress);
            longPending = false;
            if (dragging || scrollingBoard) {
                // ViewGroup.dispatchTouchEvent does not deliver the intercepting ACTION_UP to
                // this.onTouchEvent when transitioning from child target to self. Forward it
                // directly so Board cleanly finishes the long-press or scroll snap.
                forwardToBoard(ev);
                dragging = false;
                scrollingBoard = false;
                return true;
            }
            return forwardEdit;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = Compat.getActionMasked(ev);
        if (dragging || forwardEdit || scrollingBoard) {
            forwardToBoard(ev);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                forwardEdit = false;
                scrollingBoard = false;
            }
            return true;
        }
        // No widget child consumed ACTION_DOWN: cancel our pending long-press so touch falls
        // cleanly through to Board without a stray duplicate long-press firing mid-scroll.
        if (action == MotionEvent.ACTION_DOWN) {
            removeCallbacks(longPress);
            longPending = false;
        }
        return super.onTouchEvent(ev);
    }
}
