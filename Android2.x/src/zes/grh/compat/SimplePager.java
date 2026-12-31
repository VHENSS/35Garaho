package zes.grh.compat;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import java.util.ArrayList;

/**
 * Pure-Java zero-dependency horizontal ViewPager replacement (API 1-35).
 * Supports smooth fling/snap, page change listener, alpha page transformer, and dynamic adapter updates.
 */
public class SimplePager extends ViewGroup {
    public abstract static class Adapter {
        private SimplePager host;
        void attach(SimplePager p) { this.host = p; }
        public abstract int getCount();
        public abstract View createPage(ViewGroup container, int position);
        public void destroyPage(ViewGroup container, int position, View page) {
            container.removeView(page);
        }
        public void notifyDataSetChanged() {
            if (host != null) host.rebuildPages();
        }
    }

    public interface OnPageChangeListener {
        void onPageSelected(int position);
    }

    public interface PageTransformer {
        void transformPage(View page, float position);
    }

    private Adapter adapter;
    private final ArrayList<View> pages = new ArrayList<View>();
    private final ScrollDriver scroller;
    private final int touchSlop;
    private final int minFlingVel;
    private VelocityTracker velocity;
    private OnPageChangeListener pageListener;
    private PageTransformer transformer;
    private int currentItem = 0;
    private boolean dragging = false;
    private float downX, downY, lastX;

    public SimplePager(Context context) {
        super(context);
        this.scroller = new ScrollDriver(context);
        ViewConfiguration vc = ViewConfiguration.get(context);
        this.touchSlop = vc.getScaledTouchSlop();
        this.minFlingVel = vc.getScaledMinimumFlingVelocity();
    }

    public void setAdapter(Adapter adapter) {
        this.adapter = adapter;
        if (adapter != null) adapter.attach(this);
        rebuildPages();
    }

    public void setOnPageChangeListener(OnPageChangeListener l) {
        this.pageListener = l;
    }

    public void setPageTransformer(PageTransformer t) {
        this.transformer = t;
        applyTransform();
    }

    public int getCurrentItem() {
        return currentItem;
    }

    public void setCurrentItem(int index, boolean smooth) {
        int count = pages.size();
        if (count == 0) {
            currentItem = 0;
            scrollTo(0, 0);
            return;
        }
        int target = Compat.clamp(index, 0, count - 1);
        boolean changed = target != currentItem;
        currentItem = target;
        int w = getWidth();
        if (w > 0) {
            int destX = target * w;
            scroller.abortAnimation();
            if (smooth) {
                int dx = destX - getScrollX();
                scroller.startScroll(getScrollX(), 0, dx, 0, 260);
                Compat.postInvalidateOnAnimation(this);
            } else {
                scrollTo(destX, 0);
                applyTransform();
            }
        }
        if (changed && pageListener != null) pageListener.onPageSelected(currentItem);
    }

    void rebuildPages() {
        scroller.abortAnimation();
        for (int i = 0; i < pages.size(); i++) {
            if (adapter != null) adapter.destroyPage(this, i, pages.get(i));
            else removeView(pages.get(i));
        }
        pages.clear();
        removeAllViews();
        int count = adapter != null ? adapter.getCount() : 0;
        for (int i = 0; i < count; i++) {
            View p = adapter.createPage(this, i);
            pages.add(p);
            if (p.getParent() == null) addView(p);
        }
        if (count == 0) currentItem = 0;
        else currentItem = Compat.clamp(currentItem, 0, count - 1);
        requestLayout();
        if (getWidth() > 0) {
            scrollTo(currentItem * getWidth(), 0);
            applyTransform();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(w, h);
        int cw = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
        int ch = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(cw, ch);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l;
        int h = b - t;
        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).layout(i * w, 0, (i + 1) * w, h);
        }
        if (w > 0 && pages.size() > 0) {
            scrollTo(currentItem * w, 0);
            applyTransform();
        }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (pages.size() <= 1) return false;
        int action = Compat.getActionMasked(ev);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                scroller.abortAnimation();
                dragging = false;
                downX = lastX = ev.getX();
                downY = ev.getY();
                return false;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(ev.getX() - downX);
                float dy = Math.abs(ev.getY() - downY);
                if (dx > touchSlop && dx > dy * 1.15f) {
                    dragging = true;
                    lastX = ev.getX();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (pages.size() == 0) return false;
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(ev);
        int action = Compat.getActionMasked(ev);
        int w = getWidth();
        if (w <= 0) return true;
        int maxScroll = Math.max(0, (pages.size() - 1) * w);
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                scroller.abortAnimation();
                downX = lastX = ev.getX();
                return true;
            case MotionEvent.ACTION_MOVE:
                float x = ev.getX();
                float delta = lastX - x;
                lastX = x;
                int nextX = Compat.clamp(Math.round(getScrollX() + delta), 0, maxScroll);
                scrollTo(nextX, 0);
                applyTransform();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                velocity.computeCurrentVelocity(1000);
                float vx = velocity.getXVelocity();
                velocity.recycle();
                velocity = null;
                dragging = false;
                int target = currentItem;
                if (Math.abs(vx) > minFlingVel * 2) {
                    target = vx < 0 ? currentItem + 1 : currentItem - 1;
                } else {
                    target = (getScrollX() + w / 2) / w;
                }
                setCurrentItem(target, true);
                return true;
        }
        return true;
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), scroller.getCurrY());
            applyTransform();
            Compat.postInvalidateOnAnimation(this);
        }
    }

    private void applyTransform() {
        if (transformer == null) return;
        int w = getWidth();
        if (w <= 0) return;
        int sx = getScrollX();
        for (int i = 0; i < pages.size(); i++) {
            View p = pages.get(i);
            float pos = (p.getLeft() - sx) / (float) w;
            transformer.transformPage(p, pos);
        }
    }
}
