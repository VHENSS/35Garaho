package zes.grh.ui.drawer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.TextPaint;
import android.text.TextWatcher;
import zes.grh.compat.LitePair;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.SimplePager;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.MotionSpec;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.settings.Panel;

/** An independent full-screen page in Home. The underlying board keeps its scroll offset. */
public class Drawer extends FrameLayout {
    /** Closing callback used by Home when the sheet is fully dismissed. */
    public interface Callback {
        void onClosed();
    }

    /**
     * Resolved live Drawer icon cell for icon-following Back returns. The Kotlin original
     * returned a Triple; the aliases keep the same first/second/third reading order.
     */
    public static final class Hit {
        public final String tileId;
        public final View pageView;
        public final Span span;
        public final String first;
        public final View second;
        public final Span third;

        public Hit(String tileId, View pageView, Span span) {
            this.tileId = tileId;
            this.pageView = pageView;
            this.span = span;
            this.first = tileId;
            this.second = pageView;
            this.third = span;
        }

        public String getTileId() { return tileId; }
        public View getPageView() { return pageView; }
        public Span getSpan() { return span; }
        public String getFirst() { return tileId; }
        public View getSecond() { return pageView; }
        public Span getThird() { return span; }
    }

    private final Home home;
    private final Runnable closed;
    private final float d;

    private final SimplePager pager;
    private final EditText query;
    private final LinearLayout index;
    private final ArrayList<IndexItemView> indexItems = new ArrayList<IndexItemView>();
    private IndexItemView focusedItem = null;
    private IndexItemView pressedItem = null;
    private IndexBubble indexBubble = null;
    private boolean draggingIndex = false;
    private boolean dragMoved = false;
    private String dragValue = null;
    private String dragStartValue = "";
    private final PageAdapter pages;
    private final TextView count;
    private final TextView empty;
    private int mode;
    private String selectedGroup = "";
    private List<App> all = Collections.emptyList();
    private List<App> results = Collections.emptyList();
    private final HorizontalScrollView filter;
    private final int[] labels;
    private final TextView title;
    private String dragging = null;
    private Span dragSpan = null;
    private float dragX = 0f;
    private float dragY = 0f;
    private final float[] dragPoint = new float[2];
    private int edge = 0;
    private final Runnable turn;
    private final Runnable clearFocus;

    private int cols = 6;
    private int rows = 3;
    private int gapX = 0;
    private int gapY = 0;
    private int side = 1;
    private int inset = 0;
    private final RectF startBox = new RectF();
    private final RectF frame = new RectF();
    private final Path mask = new Path();
    private AnimDriver anim = null;
    private float progress = 0f;
    private boolean closing = false;
    private boolean swipeDownTracking = false;
    private float swipeDownX = 0f;
    private float swipeDownY = 0f;
    private final int drawerStyle;
    private final boolean drawerDim;
    private final RectF origin;
    private final int ink;
    /** Drawer text colour: follows Home's text colour or the independent drawer RGB. */
    private final int textInk;
    private final int highlight;
    private final boolean drawerLabels;
    /** Mirrors the private drawerLabels preference for Home's return-target bookkeeping. */
    public final boolean showLabels;

    private int focusIndex = -1;

    public Drawer(Home home, Runnable closed) {
        super(home);
        this.home = home;
        this.closed = closed;
        this.d = home.getResources().getDisplayMetrics().density;

        this.pager = new SimplePager(home);
        this.query = new EditText(home);
        this.index = new LinearLayout(home);
        this.pages = new PageAdapter();
        this.count = new TextView(home);
        this.empty = new TextView(home);
        this.mode = home.p.getInt("drawerMode", 0) == 1 ? 1 : 0;
        this.filter = new HorizontalScrollView(home);
        this.labels = new int[] { R.string.z_ordered, R.string.z_manual };
        this.title = new TextView(home);
        this.clearFocus = new Runnable() {
            @Override
            public void run() { clearIndexFocus(); }
        };
        this.turn = new Runnable() {
            @Override
            public void run() {
                int max = Math.max(0, pages.getCount() - 1);
                pager.setCurrentItem(Compat.clamp(pager.getCurrentItem() + edge, 0, max), true);
            }
        };

        this.drawerStyle = Compat.clamp(home.p.getInt("drawerAnimation", 0), 0, 3);
        this.drawerDim = home.p.getBoolean("motion.drawerLayeredAnimEnabled", false);
        this.origin = home.board.visibleRect("drawer");
        this.ink = home.getInk();
        this.textInk = home.getDrawerTextInk();
        int accent = home.getAccent();
        this.highlight = ColorMath.calculateContrast(accent, home.visuals.getSurface()) > 2.2 ? accent : ink;
        this.drawerLabels = home.p.getBoolean("drawer.showLabels", true);
        this.showLabels = drawerLabels;

        buildUi();
    }

    /** Alternate closing-callback shape for callers that do not use a Runnable. */
    public Drawer(Home home, final Callback callback) {
        this(home, callback == null ? null : new Runnable() {
            @Override
            public void run() { callback.onClosed(); }
        });
    }

    private int dp(int n) { return Math.round(n * d); }

    private List<String> order() {
        JSONArray json;
        try {
            String raw = home.p.getString("drawerOrder", "[]");
            json = new JSONArray(raw != null ? raw : "[]");
        } catch (Throwable ignored) {
            json = new JSONArray();
        }
        Set<String> ids = home.model.installed.keySet();
        int length = json.length();
        ArrayList<String> list = new ArrayList<String>(length);
        for (int i = 0; i < length; i++) {
            String id = null;
            try { id = json.getString(i); } catch (Throwable ignored) {}
            list.add(id != null && ids.contains(id) ? id : "");
        }
        HashSet<String> known = new HashSet<String>(list);
        for (App app : home.model.installed.values()) {
            if (!known.contains(app.id)) list.add(app.id);
        }
        return list;
    }

    private final class IndexItemView extends View {
        final String value;
        final int position;
        final boolean available;
        final String label;
        boolean chosen = false;
        boolean focused = false;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF round = new RectF();
        private AnimDriver scaleAnim = null;

        IndexItemView(String value, int position, boolean available, String label) {
            super(home);
            this.value = value;
            this.position = position;
            this.available = available;
            this.label = label;
            setClickable(false);
            setFocusable(false);
            setContentDescription(label);
            tp.setTypeface(FontManager.current);
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (chosen || focused) {
                bg.setColor(ColorMath.setAlphaComponent(highlight, focused ? 88 : 46));
                float rr = Math.min(w, h) * 0.5f;
                round.set(0f, 0f, w, h);
                c.drawRoundRect(round, rr, rr, bg);
            }
            tp.setColor(highlight);
            tp.setTextSize(16f * getResources().getDisplayMetrics().scaledDensity * (focused ? 1.06f : 1f));
            float baseline = h * 0.5f - (tp.ascent() + tp.descent()) * 0.5f;
            c.drawText(label, w * 0.5f, baseline, tp);
        }

        /** Squash / springy return driven by the shared AnimDriver instead of API-18 ViewPropertyAnimator. */
        void animateScale(final float target, long duration, Interpolator interpolator) {
            if (scaleAnim != null) {
                scaleAnim.setUpdateListener(null);
                scaleAnim.setEndListener(null);
                scaleAnim.cancel();
                scaleAnim = null;
            }
            final AnimDriver a = AnimDriver.ofFloat(Compat.getViewScaleX(this), target)
                    .setDuration(duration)
                    .setInterpolator(interpolator)
                    .setUpdateListener(new AnimDriver.UpdateListener() {
                        @Override
                        public void onUpdate(float value, float fraction) {
                            Compat.setViewScale(IndexItemView.this, value, value);
                        }
                    });
            scaleAnim = a;
            a.start();
        }
    }

    private final class IndexBubble extends View {
        private String label = "";
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF round = new RectF();

        IndexBubble() {
            super(home);
            setClickable(false);
            setFocusable(false);
            tp.setTypeface(FontManager.current);
            tp.setTextAlign(Paint.Align.LEFT);
            tp.setTextSize(18f * getResources().getDisplayMetrics().scaledDensity);
        }

        void setContent(String label) {
            this.label = label;
            setContentDescription(label);
            requestLayout();
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            float textW = (label.length() == 0) ? 0f : tp.measureText(label);
            float textH = (label.length() == 0) ? 0f : (tp.descent() - tp.ascent());
            float w = textW + dp(14) * 2;
            float h = Math.max((float) dp(24), textH) + dp(8) * 2;
            setMeasuredDimension(
                    resolveSize(Math.round(w), widthSpec),
                    resolveSize(Math.round(h), heightSpec));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            bg.setStyle(Paint.Style.FILL);
            bg.setColor(ColorMath.setAlphaComponent(home.visuals.getSurface(), 252));
            round.set(0f, 0f, w, h);
            c.drawRoundRect(round, r, r, bg);
            bg.setStyle(Paint.Style.STROKE);
            bg.setStrokeWidth(Math.max(1f, 1.5f * d));
            bg.setColor(ColorMath.setAlphaComponent(highlight, 120));
            c.drawRoundRect(round, r, r, bg);
            if (!(label.length() == 0)) {
                tp.setColor(textInk);
                float baseline = h * 0.5f - (tp.ascent() + tp.descent()) * 0.5f;
                c.drawText(label, dp(14), baseline, tp);
            }
        }
    }

    private void modeSheet() {
        clearIndexFocus();
        final Panel panel = new Panel(home, home.getString(R.string.z_order));
        for (int i = 0; i < labels.length; i++) {
            final int next = i;
            panel.row((i == mode ? "\u2713    " : "") + home.getString(labels[i]), new Runnable() {
                @Override
                public void run() {
                    mode = next;
                    Compat.applyPrefs(home.p.edit().putInt("drawerMode", mode));
                    selectedGroup = "";
                    query.setText("");
                    refresh(true);
                }
            });
        }
        panel.note(home.getString(R.string.z_freehint));
        panel.show();
    }

    /**
     * Touch-based reorder tracking (single-finger long-press drag). Replaces the API 11
     * DragEvent/DragShadowBuilder path entirely so Froyo/Gingerbread can reorder the drawer.
     * [x],[y] are pager-local coordinates.
     */
    private void dragMove(float x, float y) {
        if (dragging == null) return;
        dragX = x;
        dragY = y;
        int next;
        if (x < dp(48) && pager.getCurrentItem() > 0) next = -1;
        else if (x > pager.getWidth() - dp(48) && pager.getCurrentItem() + 1 < pages.getCount()) next = 1;
        else next = 0;
        if (next != edge) {
            removeCallbacks(turn);
            edge = next;
            if (edge != 0) postDelayed(turn, 430L);
        }
        for (int i = 0; i < pager.getChildCount(); i++) pager.getChildAt(i).invalidate();
    }

    /** Swap the dragged tile with the grid cell currently under the finger. */
    private void dropDrag(float x, float y) {
        if (dragging == null) return;
        int col = Compat.clamp((int) ((x - inset + gapX / 2f) / (side + gapX)), 0, cols - 1);
        int top = (pager.getHeight() - (rows * side + (rows - 1) * gapY)) / 2;
        int row = Compat.clamp((int) ((y - top + gapY / 2f) / (side + gapY)), 0, rows - 1);
        int target = pager.getCurrentItem() * capacity() + row * cols + col;
        List<String> list = order();
        int from = list.indexOf(dragging);
        if (from >= 0 && target < 4096) {
            while (list.size() <= target) list.add("");
            Collections.swap(list, from, target);
            int end = list.size();
            while (end > 0 && (list.get(end - 1).length() == 0)) end--;
            JSONArray arr = new JSONArray();
            for (int i = 0; i < end; i++) arr.put(list.get(i));
            Compat.applyPrefs(home.p.edit().putString("drawerOrder", arr.toString()));
        }
    }

    /** End a single-touch drag: drop (or discard) then rebuild the grid. */
    private void endTouchDrag(boolean cancelled) {
        if (dragging == null) {
            dragSpan = null;
            return;
        }
        final int page = pager.getCurrentItem();
        if (!cancelled) dropDrag(dragX, dragY);
        removeCallbacks(turn);
        edge = 0;
        dragging = null;
        dragSpan = null;
        post(new Runnable() {
            @Override
            public void run() {
                refresh();
                pager.setCurrentItem(page, false);
            }
        });
    }

    private int capacity() { return rows * cols; }

    @Override
    protected void onDraw(Canvas c) {
        if (home.visuals.isGlass() || home.visuals.isModern()) {
            // Flat-style opaque sheet for glass drawers (and Modern: its drawer text follows the
            // drawer sheet colour, not the wallpaper, so the sheet must not show the wallpaper).
            // Background dimming is controlled strictly by drawerDim.
            c.drawColor(home.visuals.isGlass()
                    ? home.visuals.getFlatBackground() : home.visuals.getSurface());
        } else home.background(c);
    }

    /**
     * When swipe-up-to-open is enabled, the inverse gesture closes the drawer again:
     * a clear downward drag anywhere outside an active long-press edit slides it away.
     */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (Compat.getActionMasked(ev)) {
            case MotionEvent.ACTION_DOWN:
                swipeDownTracking = !closing && !home.model.layout.infinite && home.p.getBoolean("gesture.swipeDrawer", true);
                swipeDownX = ev.getX();
                swipeDownY = ev.getY();
                return false;
            case MotionEvent.ACTION_MOVE:
                if (swipeDownTracking && !closing) {
                    float dy = ev.getY() - swipeDownY;
                    float dx = ev.getX() - swipeDownX;
                    if (dy > dp(36) && dy > Math.abs(dx) * 1.25f) {
                        swipeDownTracking = false;
                        dismiss();
                        return true;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                swipeDownTracking = false;
                break;
            default:
                break;
        }
        return false;
    }

    @Override
    public void draw(Canvas c) {
        if (progress >= 1f) { super.draw(c); return; }
        int saved = c.save();
        float p = Compat.clamp(progress, 0f, 1f);
        float q = 1f - p;
        switch (drawerStyle) {
            case 2: {
                // Rise from the bottom edge.
                c.clipRect(0f, getHeight() * q, (float) getWidth(), (float) getHeight());
                c.translate(0f, getHeight() * q * 0.30f);
                float s = 0.94f + 0.06f * p;
                c.scale(s, s, getWidth() * 0.5f, (float) getHeight());
                break;
            }
            case 3: {
                // Zoom out from the drawer button, with the full drawer as one surface.
                float pivotX = startBox.width() > 0f ? startBox.centerX() : getWidth() * 0.5f;
                float pivotY = startBox.height() > 0f ? startBox.centerY() : getHeight() * 0.5f;
                float s = 0.16f + 0.84f * p;
                c.scale(s, s, pivotX, pivotY);
                break;
            }
            default: {
                frame.set(startBox.left * q, startBox.top * q,
                        getWidth() * p + startBox.right * q, getHeight() * p + startBox.bottom * q);
                float radius = dp(26) * q;
                mask.rewind();
                mask.addRoundRect(frame, radius, radius, Path.Direction.CW);
                c.clipPath(mask);
                float s = drawerStyle == 1 ? 0.78f + 0.22f * p : 0.86f + 0.14f * p;
                c.scale(s, s, startBox.centerX(), startBox.centerY());
                break;
            }
        }
        super.draw(c);
        c.restoreToCount(saved);
    }

    public void show() {
        requestFocus();
        post(new Runnable() {
            @Override
            public void run() {
                // An immediate Home or Back can remove this drawer before its first layout.
                if (closing || !Compat.isAttached(Drawer.this) || getParent() == null) return;
                RectF r = origin;
                if (drawerStyle == 0 || drawerStyle == 3) {
                    if (r != null && r.intersects(0f, 0f, (float) getWidth(), (float) getHeight())) startBox.set(r);
                    else startBox.set(getWidth() * 0.45f, getHeight() * 0.45f, getWidth() * 0.55f, getHeight() * 0.55f);
                } else startBox.set(getWidth() * 0.45f, getHeight() * 0.45f, getWidth() * 0.55f, getHeight() * 0.55f);
                measureGrid();
                if (home.p.getBoolean(Fx.ALL_OFF, false)) {
                    // Global all-off: the drawer appears at its final frame immediately.
                    progress = 1f;
                    Compat.setViewAlpha(Drawer.this, 1f);
                    if (drawerDim) home.setDrawerDim(1f); else home.clearDrawerDim();
                    home.board.setVisibility(INVISIBLE);
                    invalidate();
                    return;
                }
                transition(true);
            }
        });
    }

    private void transition(final boolean open) {
        if (anim != null) {
            anim.setEndListener(null);
            anim.cancel();
        }
        final MotionSpec spec = new MotionSpec(home.p);
        anim = AnimDriver.ofFloat(progress, open ? 1f : 0f)
                .setDuration((long) (spec.duration * (open ? 1f : 0.78f)))
                .setInterpolator(open ? spec.interpolator() : spec.closingInterpolator())
                .setUpdateListener(new AnimDriver.UpdateListener() {
                    @Override
                    public void onUpdate(float value, float fraction) {
                        progress = Compat.clamp(value, 0f, 1f);
                        float rate;
                        switch (drawerStyle) {
                            case 1: rate = 1.6f; break;
                            case 2: rate = 1.35f; break;
                            case 3: rate = 1.7f; break;
                            default: rate = 4f; break;
                        }
                        Compat.setViewAlpha(Drawer.this, Compat.clamp(progress * rate, 0f, 1f));
                        if (drawerDim) home.setDrawerDim(progress); else home.clearDrawerDim();
                        invalidate();
                    }
                })
                .setEndListener(new AnimDriver.EndListener() {
                    @Override
                    public void onEnd(boolean cancelled) {
                        if (cancelled) return;
                        if (!open) {
                            home.clearDrawerDim();
                            if (closed != null) closed.run();
                        } else if (!closing && Compat.isAttached(Drawer.this) && getParent() != null && home.isDrawerOpen()) {
                            if (drawerDim) home.setDrawerDim(1f); else home.clearDrawerDim();
                            home.board.setVisibility(INVISIBLE);
                        }
                    }
                });
        anim.start();
    }

    /** Snap an in-progress Drawer open transition cleanly to its resting open state before launching an app. */
    public void settleOpenImmediate() {
        if (closing || getParent() == null) return;
        if (progress < 1f || anim != null) {
            if (anim != null) {
                anim.setEndListener(null);
                anim.cancel();
                anim = null;
            }
            progress = 1f;
            Compat.setViewAlpha(Drawer.this, 1f);
        }
        syncBackdrop();
        invalidate();
    }

    /** Restore deterministic open-drawer visual state & optional dim scrim after returning via Back. */
    public void syncBackdrop() {
        if (closing || getParent() == null) return;
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        Compat.setViewAlpha(Drawer.this, 1f);
        if (progress >= 1f) {
            if (drawerDim) home.setDrawerDim(1f); else home.clearDrawerDim();
            home.board.setVisibility(INVISIBLE);
        }
    }

    /** Immediately abort drawer animations, hide dim scrim, and restore the desktop board (used on Home return). */
    public void cancelImmediate() {
        closing = true;
        if (anim != null) {
            anim.setEndListener(null);
            anim.cancel();
            anim = null;
        }
        removeCallbacks(turn);
        removeCallbacks(clearFocus);
        hideIndexBubble();
        try {
            InputMethodManager imm = (InputMethodManager) home.getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        } catch (Throwable ignored) {}
        progress = 0f;
        home.clearDrawerDim();
        home.board.setVisibility(VISIBLE);
    }

    public void dismiss() { dismiss(true); }

    public void dismiss(boolean animated) {
        if (closing) return;
        boolean animate = animated && Fx.enabled(home.p);
        closing = true;
        removeCallbacks(clearFocus);
        hideIndexBubble();
        try {
            InputMethodManager imm = (InputMethodManager) home.getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        } catch (Throwable ignored) {}
        home.board.setVisibility(VISIBLE);
        if (animate) transition(false);
        else {
            if (anim != null) {
                anim.setEndListener(null);
                anim.cancel();
            }
            home.clearDrawerDim();
            if (closed != null) closed.run();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(turn);
        removeCallbacks(clearFocus);
        hideIndexBubble();
        if (anim != null) {
            anim.setEndListener(null);
            anim.cancel();
        }
        home.clearDrawerDim();
        super.onDetachedFromWindow();
    }

    private void measureGrid() {
        int width = pager.getWidth() - dp(84);
        int height = pager.getHeight() - dp(16);
        if (width < 1 || height < 1 || getParent() == null) return;
        cols = Compat.clamp(home.p.getInt("drawercols", 6), 1, 16);
        rows = Compat.clamp(home.p.getInt("drawerRows", 3), 1, 8);
        gapX = Math.min(dp(home.p.getInt("drawerGapX", 14)), width / cols * 2 / 3);
        int wantedY = dp(home.p.getInt("drawerGapY", 14));
        gapY = rows > 1 ? Math.min(wantedY, Math.max(0, (height - rows) / (rows - 1))) : 0;
        int wSpan = Math.max(1, width - gapX * (cols - 1));
        int hSpan = Math.max(1, height - gapY * (rows - 1));
        side = Math.max(1, Math.min(wSpan / cols, hSpan / rows));
        inset = (width - side * cols - gapX * (cols - 1)) / 2 + dp(42);
        ArrayList<LitePair<Integer, Integer>> sizes = new ArrayList<LitePair<Integer, Integer>>(home.board.sizes);
        sizes.add(LitePair.create(Integer.valueOf(side), Integer.valueOf(side)));
        home.visuals.prepare(home.board.getWidth(), home.board.getHeight(), sizes);
        refresh();
    }

    private void number() {
        // Reserve the pager counter line in every mode/page count so pager height — and
        // therefore side/gap geometry — never changes when a filter reduces the pages.
        count.setVisibility(pages.getCount() > 1 ? VISIBLE : INVISIBLE);
        count.setText(pages.getCount() > 1 ? (pager.getCurrentItem() + 1) + "   /   " + pages.getCount() : "");
    }

    public void refresh() {
        refresh(false);
    }

    public void refresh(boolean resetPage) {
        if (pager.getWidth() <= 0 || getParent() == null) return;
        if (mode != 0 && mode != 1) {
            mode = 0;
            Compat.applyPrefs(home.p.edit().putInt("drawerMode", 0));
        }
        ArrayList<App> available = new ArrayList<App>();
        for (App app : home.model.installed.values()) {
            if (!home.model.hidden.contains(app.id)) available.add(app);
        }
        all = available;
        title.setText(mode == 0 ? R.string.z_apps : labels[mode]);
        if (mode == 0 || selectedGroup.startsWith("c:")) selectedGroup = "";
        display(resetPage);
    }

    private List<App> visibleApps() {
        String text = query.getText().toString().trim();
        ArrayList<App> out = new ArrayList<App>();
        for (int i = 0; i < all.size(); i++) {
            App app = all.get(i);
            if (containsIgnoreCase(app.name, text)
                    || containsIgnoreCase(app.component.getPackageName(), text)
                    || containsIgnoreCase(app.key, text)) out.add(app);
        }
        return out;
    }

    private void applyResults(List<App> visible) {
        applyResults(visible, false);
    }

    private void applyResults(List<App> visible, boolean resetPage) {
        String text = query.getText().toString().trim();
        LinkedHashMap<String, App> items = new LinkedHashMap<String, App>();
        for (int i = 0; i < visible.size(); i++) {
            App app = visible.get(i);
            items.put(app.id, app);
        }
        List<App> result;
        if (mode == 1) {
            List<String> ord = order();
            List<App> list = new ArrayList<App>(ord.size());
            for (int i = 0; i < ord.size(); i++) list.add(items.get(ord.get(i)));
            if (isBlank(text) && isBlank(selectedGroup)) result = list;
            else {
                ArrayList<App> filtered = new ArrayList<App>();
                for (int i = 0; i < list.size(); i++) {
                    App app = list.get(i);
                    if (app != null && (isBlank(selectedGroup) || app.group.equals(selectedGroup))) filtered.add(app);
                }
                result = filtered;
            }
        } else {
            result = visible;
        }
        int savedPage = pager.getCurrentItem();
        results = result;
        pages.notifyDataSetChanged();
        int maxPage = Math.max(0, pages.getCount() - 1);
        int targetPage = resetPage ? 0 : Compat.clamp(savedPage, 0, maxPage);
        pager.setCurrentItem(targetPage, false);
        number();
        empty.setVisibility(hasNonNull(results) ? GONE : VISIBLE);
        filter.setVisibility(VISIBLE);
    }

    private void display() {
        display(false);
    }

    private void display(boolean resetPage) {
        List<App> visible = visibleApps();
        applyResults(visible, resetPage);
        index.removeAllViews();
        indexItems.clear();
        clearIndexFocus();
        String tag = home.p.getString("lang", "");
        if (tag == null) tag = "";
        boolean japanese;
        if (!(tag.length() == 0)) japanese = tag.startsWith("ja");
        else japanese = home.getResources().getConfiguration().locale.getLanguage().equals("ja");
        if (mode == 1) letter("", 0, true);
        LinkedHashSet<String> initials = new LinkedHashSet<String>();
        if (japanese) {
            // A complete kana bar makes the Japanese index discoverable even when no app
            // currently occupies a row. Rows without an app are dimmed and inert.
            for (int i = 0; i < visible.size(); i++) initials.add(visible.get(i).group);
            for (int r = 0; r < ReadingIndex.japaneseRows.size(); r++) {
                String row = ReadingIndex.japaneseRows.get(r);
                int position = -1;
                for (int i = 0; i < visible.size(); i++) {
                    if (visible.get(i).group.equals(row)) { position = i; break; }
                }
                letter(row, position >= 0 ? position : 0, position >= 0);
            }
            for (String group : initials) {
                if (!ReadingIndex.japaneseRows.contains(group)) {
                    int position = -1;
                    for (int i = 0; i < visible.size(); i++) {
                        if (visible.get(i).group.equals(group)) { position = i; break; }
                    }
                    if (position >= 0) letter(group, position, true);
                }
            }
        } else {
            for (int i = 0; i < visible.size(); i++) {
                App app = visible.get(i);
                if (initials.add(app.group)) letter(app.group, i, true);
            }
        }
    }

    private void letter(String value, int position, boolean available) {
        addIndexItem(value, position, available, isBlank(value) ? "\u2217" : value, 40);
    }

    private void addIndexItem(String value, int position, boolean available, String label, int widthDp) {
        IndexItemView item = new IndexItemView(value, position, available, label);
        indexItems.add(item);
        index.addView(item, new LinearLayout.LayoutParams(dp(widthDp), dp(40)));
        styleItem(item);
    }

    private void styleItem(IndexItemView item) {
        boolean chosen = mode == 1 && selectedGroup.equals(item.value);
        boolean focused = focusedItem == item;
        item.chosen = chosen;
        item.focused = focused;
        Compat.setViewAlpha(item, item.available ? 1f : 0.34f);
        item.setEnabled(item.available);
        float s = focused ? 1.27f : 1f;
        Compat.setViewScale(item, s, s);
        item.invalidate();
    }

    private void updateIndexState() {
        for (int i = 0; i < indexItems.size(); i++) styleItem(indexItems.get(i));
    }

    private void hideIndexBubble() {
        if (indexBubble != null) indexBubble.setVisibility(GONE);
    }

    private void clearIndexFocus() {
        removeCallbacks(clearFocus);
        releaseIndex();
        focusIndex = -1;
        focusedItem = null;
        hideIndexBubble();
        updateIndexState();
        redraw();
    }

    /** Squash on press and a springy return on release, like the rest of the app. */
    private void pressIndex(float x) {
        IndexItemView item = null;
        for (int i = 0; i < indexItems.size(); i++) {
            IndexItemView it = indexItems.get(i);
            if (x >= it.getLeft() && x < it.getRight()) { item = it; break; }
        }
        if (item == null) return;
        if (!item.available) return;
        pressedItem = item;
        if (!Fx.enabled(home.p)) return;
        item.animateScale(0.84f, 70L, new DecelerateInterpolator());
    }

    private void releaseIndex() {
        IndexItemView item = pressedItem;
        if (item == null) return;
        pressedItem = null;
        float target = item.focused ? 1.27f : 1f;
        if (!Fx.enabled(home.p)) {
            Compat.setViewScale(item, target, target);
            return;
        }
        item.animateScale(target, 150L, new DecelerateInterpolator(1.6f));
    }

    private void showIndexBubble(IndexItemView item) {
        IndexBubble b = indexBubble;
        if (b == null) return;
        b.setContent(item.label);
        b.measure(View.MeasureSpec.makeMeasureSpec(getWidth(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(dp(64), View.MeasureSpec.AT_MOST));
        int[] self = new int[2];
        getLocationOnScreen(self);
        int[] loc = new int[2];
        item.getLocationOnScreen(loc);
        int[] barLoc = new int[2];
        index.getLocationOnScreen(barLoc);
        float center = loc[0] - self[0] + item.getWidth() * 0.5f;
        float minLeft = getPaddingLeft() + dp(4);
        float maxLeft = Math.max(minLeft, (float) (getWidth() - getPaddingRight() - b.getMeasuredWidth() - dp(4)));
        float left = Compat.clamp(center - b.getMeasuredWidth() * 0.5f, minLeft, maxLeft);
        float top = Math.max((float) (barLoc[1] - self[1] - b.getMeasuredHeight() - dp(7)), (float) (getPaddingTop() + dp(4)));
        b.setVisibility(VISIBLE);
        Compat.setViewPositionCompat(b, left - getPaddingLeft(), top - getPaddingTop());
        b.invalidate();
    }

    private void activateLetter(IndexItemView item, boolean drag) {
        if (!item.available) return;
        if (mode == 0) {
            pager.setCurrentItem(item.position / capacity(), true);
            focusIndex = item.position;
            redraw();
        } else if (drag) {
            selectedGroup = item.value;
            applyResults(visibleApps(), true);
            updateIndexState();
        } else {
            selectedGroup = selectedGroup.equals(item.value) ? "" : item.value;
            display(true);
        }
    }

    private void pickIndexAt(float x) {
        IndexItemView item = null;
        for (int i = 0; i < indexItems.size(); i++) {
            IndexItemView it = indexItems.get(i);
            if (x >= it.getLeft() && x < it.getRight()) { item = it; break; }
        }
        if (item == null) return;
        if (!item.available) return;
        if (item.value.equals(dragValue)) return;
        dragValue = item.value;
        focusedItem = item;
        updateIndexState();
        showIndexBubble(item);
        activateLetter(item, true);
    }

    private void finishIndexDrag(boolean cancelled) {
        draggingIndex = false;
        String upValue = dragValue;
        String startValue = dragStartValue;
        dragValue = null;
        if (mode == 0) {
            if (cancelled) clearIndexFocus();
            else if (focusIndex >= 0) {
                removeCallbacks(clearFocus);
                postDelayed(clearFocus, dragMoved ? 700L : 850L);
            }
        } else {
            if (cancelled) selectedGroup = startValue;
            focusedItem = null;
            hideIndexBubble();
            updateIndexState();
            if (!cancelled && !dragMoved && upValue != null && upValue.equals(startValue) && startValue.length() > 0) selectedGroup = "";
            display(true);
        }
    }

    public void redraw() {
        for (int i = 0; i < pager.getChildCount(); i++) Compat.postInvalidateOnAnimation(pager.getChildAt(i));
        Compat.postInvalidateOnAnimation(this);
    }

    /** Synchronous repaint for active drawer pages so tile hide/restore lands on the exact overlay frame. */
    public void invalidatePages() {
        for (int i = 0; i < pager.getChildCount(); i++) pager.getChildAt(i).invalidate();
        invalidate();
    }

    /**
     * Resolve the live visible Drawer icon cell (in the active [Page] view's local coordinates)
     * for [tileId] or fallback [packageName] on the current page. Returns null if off-page, filtered out, or closing.
     */
    public Hit visibleItemTarget(String tileId, String packageName, RectF outRect) {
        if (closing || !Compat.isAttached(this) || getParent() == null || pager.getWidth() <= 0) return null;
        int expectedBase = pager.getCurrentItem() * capacity();
        Page activePage = null;
        for (int i = 0; i < pager.getChildCount(); i++) {
            View child = pager.getChildAt(i);
            if (!(child instanceof Page)) continue;
            Page page = (Page) child;
            if (page.base == expectedBase && Compat.isAttached(page) && page.getWidth() > 0 && page.getHeight() > 0) {
                activePage = page;
                break;
            }
        }
        Page page = activePage;
        if (page == null) return null;
        int hit = -1;
        if (tileId != null) {
            for (int i = 0; i < page.apps.size(); i++) {
                App app = page.apps.get(i);
                if (app != null && app.id.equals(tileId)) { hit = i; break; }
            }
        }
        if (hit < 0 && packageName != null && !(packageName.length() == 0)) {
            for (int i = 0; i < page.apps.size(); i++) {
                App app = page.apps.get(i);
                if (app != null && app.component.getPackageName().equals(packageName)) { hit = i; break; }
            }
        }
        if (hit < 0) return null;
        App app = page.apps.get(hit);
        if (app == null) return null;
        if (hit >= page.spans.size()) return null;
        Span span = page.spans.get(hit);
        if (span == null) return null;
        page.boundsFor(hit, outRect);
        if (outRect.isEmpty() || outRect.right <= 0f || outRect.bottom <= 0f
                || outRect.left >= page.getWidth() || outRect.top >= page.getHeight()) return null;
        return new Hit(app.id, page, span);
    }

    private final class PageAdapter extends SimplePager.Adapter {
        @Override
        public int getCount() {
            return (results.size() + capacity() - 1) / capacity();
        }

        @Override
        public View createPage(ViewGroup container, int position) {
            int start = position * capacity();
            int end = Math.min(results.size(), start + capacity());
            List<App> apps = new ArrayList<App>(results.subList(start, end));
            Page page = new Page(apps, start);
            container.addView(page);
            return page;
        }

        @Override
        public void destroyPage(ViewGroup container, int position, View page) {
            container.removeView(page);
        }
    }

    private final class Page extends View {
        final List<App> apps;
        final int base;
        final List<Span> spans;
        final RectF cell = new RectF();
        int selected = -1;
        private boolean armed = false;
        private float dx = 0f;
        private float dy = 0f;
        private final Runnable longPress;

        Page(List<App> apps, int base) {
            super(home);
            this.apps = apps;
            this.base = base;
            this.spans = new ArrayList<Span>(apps.size());
            for (int i = 0; i < apps.size(); i++) {
                App app = apps.get(i);
                this.spans.add(app == null ? null : new Span(new Tile(app.id), 2, 2, i % cols, i / cols));
            }
            this.longPress = new Runnable() {
                @Override
                public void run() {
                    if (selected >= 0) {
                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        if (mode == 1 && !home.isLocked() && isBlank(selectedGroup) && isBlank(query.getText().toString())) {
                            armed = true;
                            Page.this.getParent().requestDisallowInterceptTouchEvent(true);
                        } else {
                            // Hold the pager still while the anchored app menu is open, so the
                            // remaining part of this gesture can never scroll the grid behind
                            // the dialog (that readout was the visible jitter on long-press).
                            Page.this.getParent().requestDisallowInterceptTouchEvent(true);
                            clearIndexFocus();
                            App app = apps.get(selected);
                            if (app != null) home.appActions(app, true, selectedRect(), Page.this, new RectF(cell));
                            selected = -1;
                            invalidate();
                        }
                    }
                }
            };
        }

        void boundsFor(int i, RectF out) {
            int x = inset + i % cols * (side + gapX);
            int y = (getHeight() - (rows * side + (rows - 1) * gapY)) / 2 + i / cols * (side + gapY);
            out.set((float) x, (float) y, (float) (x + side), (float) (y + side));
        }

        private void bounds(int i) { boundsFor(i, cell); }

        @Override
        protected void onDraw(Canvas c) {
            for (int i = 0; i < apps.size(); i++) {
                Span span = spans.get(i);
                if (span == null) continue;
                bounds(i);
                home.paintTile(c, span, cell,
                        i == selected || (base + i == focusIndex && focusIndex >= 0), drawerLabels);
            }
            // Floating tile ghost following the single finger during a reorder drag.
            if (dragging != null && dragSpan != null
                    && pager.getCurrentItem() * capacity() == base) {
                float size = Math.min(side, dp(172));
                float gx = dragX - (pager.getScrollX() - getLeft());
                float gy = dragY;
                cell.set(gx - size * 0.5f, gy - size * 0.5f, gx + size * 0.5f, gy + size * 0.5f);
                home.paintTile(c, dragSpan, cell, false, drawerLabels);
            }
        }

        private RectF selectedRect() {
            bounds(selected);
            int[] xy = new int[2];
            getLocationOnScreen(xy);
            RectF out = new RectF(cell);
            out.offset((float) xy[0], (float) xy[1]);
            return out;
        }

        /** Translate a Page-local event into SimplePager-local coordinates. */
        private void pagerCoords(MotionEvent e, float[] out) {
            out[0] = e.getX() - pager.getScrollX() + getLeft();
            out[1] = e.getY() + getTop();
        }

        /** Begin a single-touch reorder drag (API<=10 replacement for View.startDrag). */
        private void beginTouchDrag(MotionEvent e) {
            int i = selected;
            if (i < 0 || i >= spans.size()) return;
            final Span span = spans.get(i);
            if (span == null) return;
            pagerCoords(e, dragPoint);
            dragSpan = span;
            dragging = span.tile.id;
            dragX = dragPoint[0];
            dragY = dragPoint[1];
            armed = false;
            selected = -1;
            ViewParent vp = Page.this.getParent();
            if (vp != null) vp.requestDisallowInterceptTouchEvent(true);
            dragMove(dragX, dragY);
            invalidate();
        }

        @Override
        public boolean performClick() {
            super.performClick();
            return true;
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(longPress);
            if (dragging != null) {
                removeCallbacks(turn);
                edge = 0;
                dragging = null;
                dragSpan = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (Compat.getActionMasked(e)) {
                case MotionEvent.ACTION_DOWN: {
                    armed = false;
                    dx = e.getX();
                    dy = e.getY();
                    selected = -1;
                    for (int i = 0; i < apps.size(); i++) {
                        bounds(i);
                        if (apps.get(i) != null && cell.contains(e.getX(), e.getY())) { selected = i; break; }
                    }
                    if (selected >= 0) postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                    break;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (dragging != null) {
                        pagerCoords(e, dragPoint);
                        dragMove(dragPoint[0], dragPoint[1]);
                    } else if (armed && (Math.abs(e.getX() - dx) > dp(6) || Math.abs(e.getY() - dy) > dp(6))) {
                        beginTouchDrag(e);
                    }
                    break;
                }
                case MotionEvent.ACTION_CANCEL: {
                    armed = false;
                    selected = -1;
                    removeCallbacks(longPress);
                    if (dragging != null) endTouchDrag(true);
                    break;
                }
                case MotionEvent.ACTION_UP: {
                    removeCallbacks(longPress);
                    if (dragging != null) {
                        pagerCoords(e, dragPoint);
                        dragX = dragPoint[0];
                        dragY = dragPoint[1];
                        endTouchDrag(false);
                        armed = false;
                        selected = -1;
                        break;
                    }
                    if (selected >= 0) {
                        performClick();
                        App app = apps.get(selected);
                        if (app != null) {
                            bounds(selected);
                            if (armed) home.appActions(app, true, selectedRect(), Page.this, new RectF(cell));
                            else home.launch(app, cell, spans.get(selected), Page.this, drawerLabels);
                        }
                        armed = false;
                    }
                    selected = -1;
                    break;
                }
                default:
                    break;
            }
            invalidate();
            return true;
        }
    }

    /** Builds the header, pager, letter index / count and floating bubble exactly like the Kotlin init block. */
    private void buildUi() {
        setWillNotDraw(false);
        setClickable(true);
        setFocusableInTouchMode(true);
        final LinearLayout body = new LinearLayout(home);
        body.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout bar = new LinearLayout(home);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), 0, dp(20), 0);
        bar.addView(icon(R.drawable.ic_back, R.string.z_back, new Runnable() {
            @Override
            public void run() { dismiss(); }
        }), dp(56), dp(56));
        title.setText(R.string.z_apps);
        title.setTypeface(FontManager.current);
        title.setTextSize(23f);
        title.setTextColor(textInk);
        final boolean wide = Compat.screenWidthDp(home.getResources().getConfiguration()) >= 580;
        if (wide) bar.addView(title, -2, -2);
        bar.addView(Compat.space(home), new LinearLayout.LayoutParams(0, 1, wide ? 1f : 0f));
        // Keep the two mode controls to the left of the search field; on narrow screens
        // the search field gets the remaining width instead of a squeezed weight.
        bar.addView(icon(R.drawable.ic_grid, R.string.z_order, new Runnable() {
            @Override
            public void run() { modeSheet(); }
        }), dp(52), dp(52));
        bar.addView(icon(R.drawable.ic_settings, R.string.z_settings, new Runnable() {
            @Override
            public void run() {
                dismiss(false);
                home.settings();
            }
        }), dp(56), dp(56));
        query.setHint(home.getString(R.string.z_search));
        query.setSingleLine();
        query.setTypeface(FontManager.current);
        query.setTextSize(15f);
        query.setTextColor(textInk);
        query.setHintTextColor(ColorMath.setAlphaComponent(textInk, 166));
        query.setPadding(dp(16), 0, dp(12), 0);
        Drawable glass = Compat.getDrawable(home, R.drawable.ic_search);
        if (glass != null) {
            glass = glass.mutate();
            Compat.setTint(glass, ink);
            glass.setBounds(0, 0, dp(19), dp(19));
            Compat.setCompoundDrawablesStart(query, glass, null, null, null);
        }
        query.setCompoundDrawablePadding(dp(10));
        GradientDrawable searchBackground = new GradientDrawable();
        searchBackground.setColor(ColorMath.setAlphaComponent(home.visuals.getSurface(), 210));
        searchBackground.setCornerRadius(Math.min(home.visuals.getRadius(), (float) dp(23)));
        Compat.setBackground(query, searchBackground);
        query.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) { display(true); }
        });
        bar.addView(query, new LinearLayout.LayoutParams(0, dp(46), wide ? 1.35f : 1f));
        body.addView(bar, -1, dp(76));
        final FrameLayout stage = new FrameLayout(home);
        stage.addView(pager, -1, -1);
        pager.setAdapter(pages);
        pager.setPageTransformer(new SimplePager.PageTransformer() {
            @Override
            public void transformPage(View page, float x) {
                Compat.setViewAlpha(page, 1f - 0.45f * Math.min(Math.abs(x), 1f));
            }
        });
        pager.setOnPageChangeListener(new SimplePager.OnPageChangeListener() {
            @Override
            public void onPageSelected(int position) { number(); }
        });
        Compat.addOnLayoutChangeListener(pager, new Compat.LayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot) {
                    pager.post(new Runnable() {
                        @Override
                        public void run() { measureGrid(); }
                    });
                }
            }
        });
        empty.setText(R.string.z_noapps);
        empty.setTextColor(textInk);
        empty.setGravity(Gravity.CENTER);
        empty.setTypeface(FontManager.current);
        stage.addView(empty, -1, -1);
        body.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));
        index.setOrientation(LinearLayout.HORIZONTAL);
        index.setGravity(Gravity.CENTER);
        filter.setFillViewport(true);
        filter.setHorizontalScrollBarEnabled(false);
        filter.addView(index, new FrameLayout.LayoutParams(-2, -1));
        // The taller bar leaves room for the scaled touch target and the floating label.
        body.addView(filter, -1, dp(56));
        index.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = Compat.getActionMasked(e);
                if (action == MotionEvent.ACTION_DOWN) {
                    // Disallow the enclosing horizontal scroller from stealing a held
                    // index drag (the bar can itself be wider than the viewport).
                    ViewParent ip = index.getParent();
                    if (ip != null) ip.requestDisallowInterceptTouchEvent(true);
                    clearIndexFocus();
                    draggingIndex = true;
                    dragMoved = false;
                    dragValue = null;
                    dragStartValue = selectedGroup;
                    pickIndexAt(e.getX());
                    pressIndex(e.getX());
                } else if (action == MotionEvent.ACTION_MOVE) {
                    if (draggingIndex) {
                        dragMoved = true;
                        pickIndexAt(e.getX());
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (draggingIndex) {
                        boolean cancelled = action == MotionEvent.ACTION_CANCEL;
                        if (!cancelled) pickIndexAt(e.getX());
                        releaseIndex();
                        finishIndexDrag(cancelled);
                    }
                }
                return draggingIndex || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
            }
        });
        count.setGravity(Gravity.CENTER);
        count.setTypeface(FontManager.current);
        count.setTextSize(13f);
        count.setTextColor(textInk);
        body.addView(count, -1, dp(28));
        addView(body, -1, -1);
        indexBubble = new IndexBubble();
        indexBubble.setVisibility(GONE);
        addView(indexBubble, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        installInsetsListener();
    }

    private ImageButton icon(int res, int label, final Runnable action) {
        ImageButton button = new ImageButton(home);
        button.setImageResource(res);
        Compat.setImageTint(button, ink);
        button.setBackgroundColor(0);
        button.setContentDescription(home.getString(label));
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { action.run(); }
        });
        Fx.press(button, home.p, 0.9f);
        return button;
    }

    /**
     * Framework replacement for ViewCompat.setOnApplyWindowInsetsListener (API 20+). Reflective so
     * no post-minSdk framework class or method is referenced directly; below API 20 it is a no-op,
     * exactly like the androidx listener in the original minSdk-14 build.
     */
    private void installInsetsListener() {
        if (Build.VERSION.SDK_INT < 20) return;
        try {
            final Class<?> listenerClass = Class.forName("android.view.View$OnApplyWindowInsetsListener");
            Object proxy = Proxy.newProxyInstance(listenerClass.getClassLoader(), new Class<?>[] { listenerClass },
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            if (method.getDeclaringClass() == Object.class) {
                                if ("equals".equals(method.getName())) return Boolean.valueOf(proxy == args[0]);
                                if ("hashCode".equals(method.getName())) return Integer.valueOf(System.identityHashCode(proxy));
                                if ("toString".equals(method.getName())) return "DrawerInsetsListener";
                                return null;
                            }
                            if (!"onApplyWindowInsets".equals(method.getName()) || args == null || args.length != 2) return null;
                            try {
                                View target = (View) args[0];
                                Object insets = args[1];
                                int[] values = readInsets(insets);
                                if (values != null) target.setPadding(values[0], values[1], values[2], values[3]);
                                return insets;
                            } catch (Throwable ignored) {
                                return null;
                            }
                        }
                    });
            Method setter = View.class.getMethod("setOnApplyWindowInsetsListener", listenerClass);
            setter.invoke(this, proxy);
        } catch (Throwable ignored) {}
    }

    /** Read left/top/right/bottom = systemBars plus IME bottom (WindowInsetsCompat.Type.systemBars()/ime()). */
    private static int[] readInsets(Object insets) {
        try {
            Method getInsets = insets.getClass().getMethod("getInsets", int.class);
            Object value = getInsets.invoke(insets, Integer.valueOf(7 | 8));
            Class<?> c = value.getClass();
            return new int[] {
                    ((Integer) c.getField("left").get(value)).intValue(),
                    ((Integer) c.getField("top").get(value)).intValue(),
                    ((Integer) c.getField("right").get(value)).intValue(),
                    ((Integer) c.getField("bottom").get(value)).intValue()
            };
        } catch (Throwable ignored) {}
        try {
            return new int[] {
                    readInsetInt(insets, "getSystemWindowInsetLeft"),
                    readInsetInt(insets, "getSystemWindowInsetTop"),
                    readInsetInt(insets, "getSystemWindowInsetRight"),
                    readInsetInt(insets, "getSystemWindowInsetBottom")
            };
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int readInsetInt(Object insets, String getter) {
        try {
            Method m = insets.getClass().getMethod(getter);
            Object value = m.invoke(insets);
            return value instanceof Integer ? ((Integer) value).intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || (value.trim().length() == 0);
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null) return false;
        String other = needle != null ? needle : "";
        return haystack.regionMatches(true, 0, other, 0, other.length());
    }

    private static Integer parseIntOrNull(String value) {
        if (value == null || (value.length() == 0)) return null;
        try {
            return Integer.valueOf(Integer.parseInt(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String removePrefix(String value, String prefix) {
        if (value != null && value.startsWith(prefix)) return value.substring(prefix.length());
        return value;
    }

    private static boolean hasNonNull(List<App> list) {
        if (list == null) return false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) != null) return true;
        }
        return false;
    }
}
