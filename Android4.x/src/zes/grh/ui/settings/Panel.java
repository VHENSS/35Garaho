package zes.grh.ui.settings;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import zes.grh.R;
import zes.grh.compat.AnimDriver;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.compat.CompatDialogChrome;
import zes.grh.core.anim.Fx;
import zes.grh.core.anim.PanelMotion;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.Home;

/**
 * Shared settings sheet. It follows a clean settings grammar: a large page
 * title, small section labels, then full-width rounded cards with generous
 * padding, quiet row separators and title/subtitle rows.
 *
 * {@link #column()} points at the current body container (the active card after a
 * {@link #section(String)} call) so older call sites which add views directly to it keep
 * working; before any section it is the root column.
 */
public class Panel extends Dialog {
    public interface BackHandler {
        boolean onBack();
    }

    private interface IntAction {
        void run(int value);
    }

    private static final class SliderLink {
        final String mirror;
        final String pref;

        SliderLink(String mirror, String pref) {
            this.mirror = mirror;
            this.pref = pref;
        }
    }

    private static final class IntRange {
        final int first;
        final int last;

        IntRange(int first, int last) {
            this.first = first;
            this.last = last;
        }
    }

    /**
     * API 1 replacement for Collections.newSetFromMap (API 9): a weakly-backed set of open
     * panels, so a dismissed/leaked dialog is never retained strongly.
     */
    private static final class WeakPanelSet extends AbstractSet<Panel> {
        private final WeakHashMap<Panel, Boolean> map = new WeakHashMap<Panel, Boolean>();

        @Override
        public Iterator<Panel> iterator() {
            return map.keySet().iterator();
        }

        @Override
        public int size() {
            return map.size();
        }

        @Override
        public boolean contains(Object o) {
            return map.containsKey(o);
        }

        @Override
        public boolean add(Panel panel) {
            if (panel == null) return false;
            if (map.containsKey(panel)) return false;
            map.put(panel, Boolean.TRUE);
            return true;
        }

        @Override
        public boolean remove(Object o) {
            return map.remove(o) != null;
        }

        @Override
        public void clear() {
            map.clear();
        }
    }

    private static final Set<Panel> OPEN_PANELS = new WeakPanelSet();

    /**
     * A Panel opened while another Panel is already visible is an internal Settings
     * sub-page or picker (for example the Language Picker Panel). Those are strictly
     * 0 ms instant: no Fx enter fade/scale, no PanelMotion slide. Only the top-level
     * Settings root (and the four main full-screen panels) animate.
     */
    private boolean hasVisibleParentPanel() {
        for (Panel p : OPEN_PANELS) {
            if (p != this && p.isShowing()) return true;
        }
        return false;
    }

    /** True while any settings Panel is attached; used by the HOME-intent no-op fast path. */
    public static boolean isAnyOpen() {
        return !OPEN_PANELS.isEmpty();
    }

    /** Back from any settings level closes the whole settings stack, not one step back. */
    public static void closeAll() {
        ArrayList<Panel> copy = new ArrayList<Panel>(OPEN_PANELS);
        for (int i = 0; i < copy.size(); i++) {
            try {
                copy.get(i).dismiss();
            } catch (Throwable ignored) {}
        }
        OPEN_PANELS.clear();
    }

    public final Home home;
    public final float d;
    public final int ink;
    public final boolean light;
    public final int surface;
    public final int accent;
    public final ScrollView scroll;

    /** Optional back handling; return true to consume instead of closing. */
    public BackHandler onBack;

    private final RectF anchor;
    /** Main Settings root Panel: gets the symmetric bottom slide; nested subpages stay 0 ms. */
    private final boolean slideAsMain;
    private final boolean wide;
    private final boolean horizontalMenu;
    private final HashMap<String, SeekBar> sliderSeek = new HashMap<String, SeekBar>();
    private final HashMap<String, IntAction> sliderShow = new HashMap<String, IntAction>();
    private final HashMap<String, Integer> sliderLow = new HashMap<String, Integer>();
    private final HashMap<String, SliderLink> sliderLinks = new HashMap<String, SliderLink>();
    private final int edge;
    private final LinearLayout root;
    private final boolean landscape;
    private final LinearLayout leftCol;
    private final LinearLayout rightCol;
    private LinearLayout activeColumn;
    private LinearLayout content;
    private final HashMap<LinearLayout, Integer> columnSections = new HashMap<LinearLayout, Integer>();
    private final HashMap<LinearLayout, ArrayList<IntRange>> sectionRanges =
        new HashMap<LinearLayout, ArrayList<IntRange>>();
    private boolean splitMode = false;
    private boolean pinnedColumn = false;
    private boolean columnsReady = false;
    private float leftWeight = 1f;
    private float rightWeight = 1f;
    private boolean independentScroll = false;
    private LinearLayout columnsRow;
    private LinearLayout headerView;
    private LinearLayout menuStrip;
    private final boolean draftEnabled;
    private boolean draftOn;
    private boolean draftSaved = false;
    private final HashMap<String, Object> openedPrefs = new HashMap<String, Object>();
    private int sectionCount = 0;
    private int maxWidth = 520;
    private AnimDriver fadeAnim;

    public Panel(Home home, String title) {
        this(home, title, null, false, false);
    }

    public Panel(Home home, String title, RectF anchor) {
        this(home, title, anchor, false, false);
    }

    public Panel(Home home, String title, boolean wide) {
        this(home, title, null, wide, false);
    }

    public Panel(Home home, String title, RectF anchor, boolean wide) {
        this(home, title, anchor, wide, false);
    }

    public Panel(Home home, String title, RectF anchor, boolean wide, boolean horizontalMenu) {
        super(home);
        this.home = home;
        this.anchor = anchor;
        this.slideAsMain = anchor == null && title != null && title.equals(home.getString(R.string.z_settings));
        this.wide = wide;
        this.horizontalMenu = horizontalMenu;
        this.d = home.getResources().getDisplayMetrics().density;
        this.ink = home.visuals.getInk();
        this.light = ColorMath.calculateLuminance(ink) < 0.4;
        this.surface = light ? 0xFFF7F8FA : 0xFF22252B;
        int homeAccent = home.visuals.getAccent();
        this.accent = ColorMath.calculateContrast(homeAccent, surface) > 2.1 ? homeAccent : ink;
        this.edge = (anchor != null) ? 16 : 22;

        this.root = new LinearLayout(home);
        this.root.setOrientation(LinearLayout.VERTICAL);
        this.root.setPadding(dp(edge), dp(10), dp(edge), dp(24));
        this.root.setClipToPadding(false);

        Configuration cfg = home.getResources().getConfiguration();
        DisplayMetrics dm = home.getResources().getDisplayMetrics();
        int screenWdp = (Compat.screenWidthDp(cfg) > 0) ? Compat.screenWidthDp(cfg) : Math.round(dm.widthPixels / d);
        this.landscape = !wide && anchor == null
            && cfg.orientation == Configuration.ORIENTATION_LANDSCAPE
            && screenWdp >= 700;

        this.leftCol = new LinearLayout(home);
        this.leftCol.setOrientation(LinearLayout.VERTICAL);
        this.rightCol = new LinearLayout(home);
        this.rightCol.setOrientation(LinearLayout.VERTICAL);
        this.activeColumn = root;
        this.content = activeColumn;

        this.draftEnabled = (anchor == null && !wide);
        this.draftOn = draftEnabled;

        this.scroll = new ScrollView(home);
        this.scroll.setVerticalScrollBarEnabled(false);

        OPEN_PANELS.add(this);
        if (draftOn) {
            Map<String, ?> all = home.p.getAll();
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String k = entry.getKey();
                if (!isDraftProtectedKey(k)) {
                    Object v = entry.getValue();
                    if (v instanceof Set<?>) {
                        HashSet<String> copy = new HashSet<String>();
                        for (Object item : (Set<?>) v) {
                            if (item instanceof String) copy.add((String) item);
                        }
                        openedPrefs.put(k, copy);
                    } else {
                        openedPrefs.put(k, v);
                    }
                }
            }
        }

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        scroll.addView(root);
        setContentView(scroll);

        Window w = getWindow();
        if (w != null) {
            if (Build.VERSION.SDK_INT >= 14) {
                Compat.setDimAmount(w, 0f);
            } else {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.dimAmount = 0f;
                w.setAttributes(lp);
            }
        }
        GradientDrawable winBg = new GradientDrawable();
        winBg.setColor(surface);
        winBg.setCornerRadius(DialogCorners.radiusPx(home.p, d));
        Compat.setBackground(scroll, winBg);
        CompatDialogChrome.applyWindowFix(this);

        header(title);

        if (horizontalMenu) {
            // Icon-only horizontal action strip for long-press menus. Rows with icons
            // are added here and their labels are hidden (kept as content descriptions).
            HorizontalScrollView hScroll = new HorizontalScrollView(home);
            hScroll.setHorizontalScrollBarEnabled(false);
            hScroll.setPadding(0, 0, 0, dp(4));
            LinearLayout strip = new LinearLayout(home);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            strip.setPadding(dp(4), dp(2), dp(4), dp(2));
            hScroll.addView(strip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)
            ));
            root.addView(hScroll, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            menuStrip = strip;
        }
    }

    public int dp(int n) {
        return (int) (n * d + 0.5f);
    }

    /** Current body container; before the first {@link #section(String)} it is the root column. */
    public LinearLayout column() {
        return content;
    }

    /** Alias for {@link #column()}. */
    public LinearLayout getColumn() {
        return content;
    }

    /** Info/utility pages opt out of the draft Save/Cancel flow. */
    public void noDraft() {
        if (draftOn) {
            // header() runs during construction, before the caller chooses live editing.
            if (headerView != null && headerView.getChildCount() > 2) {
                headerView.removeViewAt(2);
            }
            draftOn = false;
            openedPrefs.clear();
        }
    }

    /** Called only by pages that actually use card sections, so info pages stay single-column. */
    private void ensureColumns() {
        if (!landscape || columnsReady) return;
        columnsReady = true;
        // Landscape settings use the whole width as two balanced columns of cards.
        LinearLayout cols = new LinearLayout(home);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        columnsRow = cols;
        if (independentScroll) {
            ScrollView lsv = new ScrollView(home);
            lsv.setVerticalScrollBarEnabled(true);
            lsv.setFillViewport(true);
            Compat.setOverScrollIfContent(lsv);
            ScrollView rsv = new ScrollView(home);
            rsv.setVerticalScrollBarEnabled(true);
            rsv.setFillViewport(true);
            Compat.setOverScrollIfContent(rsv);
            lsv.addView(leftCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            rsv.addView(rightCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, leftWeight);
            leftLp.setMargins(0, 0, dp(10), 0);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, rightWeight);
            rightLp.setMargins(dp(10), 0, 0, 0);
            cols.addView(lsv, leftLp);
            cols.addView(rsv, rightLp);
        } else {
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, leftWeight);
            leftLp.setMargins(0, 0, dp(10), 0);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, rightWeight);
            rightLp.setMargins(dp(10), 0, 0, 0);
            cols.addView(leftCol, leftLp);
            cols.addView(rightCol, rightLp);
        }
        root.addView(cols, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        activeColumn = leftCol;
        content = leftCol;
        maxWidth = 1120;
    }

    /** Master-detail pages can set their left/right column ratio (e.g. 1 : 3). */
    public void setColumnWeights(float left, float right) {
        if (left <= 0f || right <= 0f) return;
        leftWeight = left;
        rightWeight = right;
    }

    /** Master-detail pages scroll each column independently at a fixed pane height. */
    public void useIndependentColumns() {
        if (!landscape || independentScroll) return;
        if (columnsReady) {
            throw new IllegalStateException("Columns already initialized");
        }
        independentScroll = true;
        // A wrapping ScrollView intercepted every vertical gesture in both panes.
        scroll.removeView(root);
        setContentView(root);
    }

    private void header(String title) {
        if (anchor != null) {
            TextView tv = new TextView(home);
            tv.setText(title);
            tv.setTextSize(23f);
            tv.setTextColor(ink);
            tv.setTypeface(FontManager.current, Typeface.BOLD);
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setPadding(dp(8), dp(10), dp(8), dp(12));
            root.addView(tv, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            LinearLayout head = new LinearLayout(home);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);

            ImageButton backBtn = new ImageButton(home);
            backBtn.setImageResource(R.drawable.ic_back);
            Compat.setImageTint(backBtn, ink);
            Compat.setBackground(backBtn, null);
            backBtn.setContentDescription(home.getString(R.string.z_back));
            backBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            backBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
            backBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handleBack();
                }
            });
            Fx.press(backBtn, home.p, 0.9f);
            head.addView(backBtn, dp(44), dp(44));

            TextView titleView = new TextView(home);
            titleView.setText(title);
            titleView.setTextSize(25f);
            titleView.setTextColor(ink);
            titleView.setTypeface(FontManager.current, Typeface.BOLD);
            titleView.setLineSpacing(0f, 1.08f);
            titleView.setGravity(Gravity.CENTER_VERTICAL);
            titleView.setPadding(dp(4), dp(10), dp(4), dp(12));
            head.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ));

            if (draftOn) {
                TextView saveBtn = new TextView(home);
                saveBtn.setText(home.getString(R.string.z_save));
                saveBtn.setTextSize(16f);
                saveBtn.setTextColor(accent);
                saveBtn.setTypeface(FontManager.current, Typeface.BOLD);
                saveBtn.setGravity(Gravity.CENTER);
                saveBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
                saveBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        commitAndDismiss();
                    }
                });
                Fx.press(saveBtn, home.p, 0.95f);
                head.addView(saveBtn, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            }

            root.addView(head, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            headerView = head;
        }
    }

    private void commitAndDismiss() {
        if (draftOn && !draftSaved) {
            draftSaved = true;
            SettingsHistory.record(home, openedPrefs);
        }
        dismiss();
    }

    /** Apply the current draft values and close (used by in-page reset flows). */
    public void saveAndDismiss() {
        commitAndDismiss();
    }

    private static boolean isHostDestroyed(Activity a) {
        return Compat.isActivityGone(a);
    }

    private static boolean isDraftProtectedKey(String k) {
        return SettingsHistory.KEY.equals(k)
            || "tiles".equals(k) || "tilesAll".equals(k)
            || "hidden".equals(k) || "removedAll".equals(k)
            || "pendingWidgetId".equals(k) || "pendingBindWidgetId".equals(k)
            || "pendingBindProvider".equals(k) || "pendingConfigureWidgetId".equals(k);
    }

    @SuppressWarnings("unchecked")
    private void restoreDraft() {
        if (!draftOn || draftSaved) return;
        draftSaved = true;
        if (isHostDestroyed(home)) return;

        SharedPreferences.Editor e = home.p.edit();
        for (String key : home.p.getAll().keySet()) {
            if (!isDraftProtectedKey(key) && !openedPrefs.containsKey(key)) {
                e.remove(key);
            }
        }
        for (Map.Entry<String, Object> entry : openedPrefs.entrySet()) {
            String k = entry.getKey();
            if (isDraftProtectedKey(k)) continue;
            Object v = entry.getValue();
            if (v instanceof String) {
                e.putString(k, (String) v);
            } else if (v instanceof Integer) {
                e.putInt(k, ((Integer) v).intValue());
            } else if (v instanceof Boolean) {
                e.putBoolean(k, ((Boolean) v).booleanValue());
            } else if (v instanceof Long) {
                e.putLong(k, ((Long) v).longValue());
            } else if (v instanceof Float) {
                e.putFloat(k, ((Float) v).floatValue());
            } else if (v instanceof Set<?>) {
                Compat.putStringSet(e, k, (Set<String>) v);
            }
        }
        Compat.applyPrefs(e);
        home.refresh();
        home.changed();
    }

    private GradientDrawable cardBackground(float radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(light ? Color.WHITE : 0xFF2A2E36);
        gd.setCornerRadius(radius);
        return gd;
    }

    /**
     * Inner card surface. Its corners follow the current dialog-corner setting and
     * are capped at half the measured height so short cards never become pills.
     */
    private final class Card extends LinearLayout {
        private float lastRadius = -1f;

        Card() {
            super(home);
            setOrientation(LinearLayout.VERTICAL);
            setPadding(dp(8), dp(3), dp(8), dp(3));
            setClipToPadding(false);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float r = Math.min(DialogCorners.radiusPx(home.p, d), h * 0.5f);
            if (r != lastRadius) {
                lastRadius = r;
                Compat.setBackground(this, cardBackground(r));
            }
        }

        void refreshChrome() {
            float r = Math.min(DialogCorners.radiusPx(home.p, d), getHeight() * 0.5f);
            lastRadius = r;
            Compat.setBackground(this, cardBackground(r));
        }
    }

    private LinearLayout newCard() {
        Card card = new Card();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, dp(12));
        activeColumn.addView(card, lp);
        return card;
    }

    private TextView sectionLabel(String label, boolean firstInColumn) {
        TextView tv = new TextView(home);
        tv.setText(label);
        tv.setTextSize(13.5f);
        tv.setTextColor(accent);
        tv.setTypeface(FontManager.current, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setPadding(dp(14), firstInColumn ? dp(8) : dp(16), dp(14), dp(6));
        return tv;
    }

    /**
     * Splits content across two balanced columns in landscape, or appends sequentially
     * in a single column on compact screens.
     */
    public void sections(Runnable first, Runnable second) {
        if (landscape) {
            ensureColumns();
            maxWidth = 1120;
            splitMode = true;
            activeColumn = leftCol;
            content = leftCol;
            if (first != null) first.run();
            activeColumn = rightCol;
            content = rightCol;
            if (second != null) second.run();
            splitMode = false;
            content = rightCol;
        } else {
            maxWidth = 760;
            if (first != null) first.run();
            if (second != null) second.run();
        }
    }

    /** Starts a new section label + large rounded card; following rows go inside it. */
    public void section(String label) {
        if (landscape) ensureColumns();
        if (landscape && !splitMode && !pinnedColumn) {
            Integer lObj = columnSections.get(leftCol);
            Integer rObj = columnSections.get(rightCol);
            int left = lObj != null ? lObj.intValue() : 0;
            int right = rObj != null ? rObj.intValue() : 0;
            activeColumn = (left <= right) ? leftCol : rightCol;
        }
        Integer idxObj = columnSections.get(activeColumn);
        int index = idxObj != null ? idxObj.intValue() : 0;
        int start = activeColumn.getChildCount();
        activeColumn.addView(
            sectionLabel(label, index == 0),
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        columnSections.put(activeColumn, Integer.valueOf(index + 1));
        sectionCount++;
        content = newCard();
        ArrayList<IntRange> list = sectionRanges.get(activeColumn);
        if (list == null) {
            list = new ArrayList<IntRange>();
            sectionRanges.put(activeColumn, list);
        }
        list.add(new IntRange(start, activeColumn.getChildCount() - 1));
    }

    /** Returns to the root column, e.g. for a footer note below the final card. */
    public void endGroup() {
        if (landscape && columnsReady) {
            content = root;
        } else if (landscape) {
            content = activeColumn;
        } else {
            content = root;
        }
    }

    /** Landscape pages can pin their blocks to the left (0) or right (1) column. */
    public void useColumn(int index) {
        if (!landscape) return;
        ensureColumns();
        pinnedColumn = true;
        activeColumn = (index == 0) ? leftCol : rightCol;
        content = activeColumn;
    }

    /** Clear one pinned column (master-detail navigation rebuild). */
    public void clearColumn(int index) {
        LinearLayout col = (index == 0) ? leftCol : rightCol;
        if (col.getParent() instanceof ScrollView) {
            ((ScrollView) col.getParent()).scrollTo(0, 0);
        }
        col.removeAllViews();
        sliderSeek.clear();
        sliderShow.clear();
        sliderLow.clear();
        sliderLinks.clear();
        columnSections.put(col, Integer.valueOf(0));
        sectionRanges.remove(col);
    }

    public TextView text(String label) {
        return text(label, 16f);
    }

    public TextView text(String label, float size) {
        TextView tv = new TextView(home);
        tv.setText(label);
        tv.setTextSize(size);
        tv.setTextColor(ink);
        tv.setTypeface(FontManager.current);
        tv.setGravity(Gravity.CENTER_VERTICAL);
        tv.setLineSpacing(0f, 1.15f);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        content.addView(tv, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return tv;
    }

    public TextView note(String s) {
        TextView tv = text(s, 13f);
        Compat.setViewAlpha(tv, 0.72f);
        tv.setLineSpacing(0f, 1.20f);
        tv.setPadding(dp(12), dp(2), dp(12), dp(10));
        return tv;
    }

    public TextView row(String label, Runnable click) {
        return row(label, 0, true, click);
    }

    public TextView row(String label, int icon, Runnable click) {
        return row(label, icon, true, click);
    }

    public TextView row(String label, int icon, final boolean close, final Runnable click) {
        int pressedColor = (accent & 0x00FFFFFF) | 0x20000000;
        if (horizontalMenu && icon != 0) {
            LinearLayout strip = menuStrip;
            if (strip == null) return new TextView(home);
            ImageView chip = new ImageView(home);
            chip.setImageResource(icon);
            Compat.setImageTint(chip, accent);
            chip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            chip.setContentDescription(label);
            chip.setPadding(dp(12), dp(12), dp(12), dp(12));
            Compat.setBackground(chip, Compat.createSelectableBg(Color.TRANSPARENT, pressedColor, (float) dp(14)));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (close) dismiss();
                    if (click != null) click.run();
                }
            });
            Fx.press(chip, home.p, 0.9f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
            lp.setMargins(0, 0, dp(6), 0);
            strip.addView(chip, lp);
            return new TextView(home);
        }

        TextView view = text(label);
        view.setMinHeight(dp(54));
        view.setTextSize(16f);
        view.setPadding(dp(12), dp(9), dp(12), dp(9));
        if (icon != 0) {
            Drawable image = Compat.tintedDrawable(home, icon, accent);
            if (image != null) {
                image.setBounds(0, 0, dp(22), dp(22));
                Compat.setCompoundDrawablesStart(view, image, null, null, null);
                view.setCompoundDrawablePadding(dp(16));
            }
        }
        Compat.setBackground(view, Compat.createSelectableBg(Color.TRANSPARENT, pressedColor, (float) dp(14)));
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (close) dismiss();
                if (click != null) click.run();
            }
        });
        Fx.press(view, home.p, 0.975f);
        return view;
    }

    public TextView setting(String label, String subtitle, Runnable click) {
        return setting(label, subtitle, 0, true, click);
    }

    public TextView setting(String label, String subtitle, int icon, Runnable click) {
        return setting(label, subtitle, icon, true, click);
    }

    /**
     * Grouped settings row: optional icon, a title and a quieter secondary
     * line, all inside one tappable row. Used by the main Settings page.
     */
    public TextView setting(String label, String subtitle, int icon, final boolean close, final Runnable click) {
        int pressedColor = (accent & 0x00FFFFFF) | 0x20000000;
        LinearLayout holder = new LinearLayout(home);
        holder.setOrientation(LinearLayout.HORIZONTAL);
        holder.setGravity(Gravity.CENTER_VERTICAL);
        int padV = dp(subtitle == null ? 9 : 10);
        holder.setPadding(dp(12), padV, dp(12), padV);
        holder.setMinimumHeight(dp(subtitle == null ? 54 : 68));
        Compat.setBackground(holder, Compat.createSelectableBg(Color.TRANSPARENT, pressedColor, (float) dp(14)));
        holder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (close) dismiss();
                if (click != null) click.run();
            }
        });

        if (icon != 0) {
            ImageView image = new ImageView(home);
            image.setImageResource(icon);
            Compat.setImageTint(image, accent);
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            image.setPadding(dp(2), dp(2), dp(2), dp(2));
            LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            imgLp.rightMargin = dp(15);
            holder.addView(image, imgLp);
        }

        LinearLayout texts = new LinearLayout(home);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(home);
        titleView.setText(label);
        titleView.setTextSize(16f);
        titleView.setTextColor(ink);
        titleView.setTypeface(FontManager.current);
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        titleView.setLineSpacing(0f, 1.12f);
        texts.addView(titleView, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        if (subtitle != null) {
            TextView subView = new TextView(home);
            subView.setText(subtitle);
            subView.setTextSize(12.5f);
            subView.setTextColor(ColorMath.setAlphaComponent(ink, 175));
            subView.setTypeface(FontManager.current);
            subView.setGravity(Gravity.CENTER_VERTICAL);
            subView.setLineSpacing(0f, 1.15f);
            subView.setPadding(0, dp(2), 0, 0);
            texts.addView(subView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ));
        }

        holder.addView(texts, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ));
        Fx.press(holder, home.p, 0.985f);
        LinearLayout.LayoutParams holderLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        holderLp.setMargins(dp(2), dp(1), dp(2), dp(1));
        content.addView(holder, holderLp);
        return titleView;
    }

    public CheckBox toggle(int id, String key) {
        return toggle(id, key, false, null);
    }

    public CheckBox toggle(int id, String key, boolean def) {
        return toggle(id, key, def, null);
    }

    public CheckBox toggle(int id, String key, Runnable change) {
        return toggle(id, key, false, change);
    }

    public CheckBox toggle(int id, final String key, boolean def, final Runnable change) {
        final SwitchCheckBox sw = new SwitchCheckBox(home, accent, d);
        sw.setText(home.getString(id));
        sw.setTypeface(FontManager.current);
        sw.setTextColor(ink);
        sw.setTextSize(16f);
        sw.setMinHeight(dp(54));
        sw.setPadding(dp(12), 0, dp(12), 0);
        sw.setLineSpacing(0f, 1.15f);
        sw.setChecked(home.p.getBoolean(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean checked) {
                Compat.applyPrefs(home.p.edit().putBoolean(key, checked));
                if (change != null) change.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(dp(2), dp(1), dp(2), dp(1));
        content.addView(sw, lp);
        return sw;
    }

    public void slider(String label, String key, int def, int low, int high) {
        slider(label, key, def, low, high, "", null);
    }

    public void slider(String label, String key, int def, int low, int high, String unit) {
        slider(label, key, def, low, high, unit, null);
    }

    public void slider(String label, String key, int def, int low, int high, Runnable change) {
        slider(label, key, def, low, high, "", change);
    }

    public void slider(
        final String label,
        final String key,
        int def,
        final int low,
        int high,
        final String unit,
        final Runnable change
    ) {
        final String safeUnit = unit != null ? unit : "";
        int start = Compat.clamp(home.p.getInt(key, def), low, high);
        final int[] currentRef = new int[]{ start };

        final TextView caption = text(label + "    " + start + safeUnit, 15f);
        caption.setPadding(dp(12), dp(11), dp(12), dp(2));
        Compat.setViewAlpha(caption, 0.92f);

        final IntAction show = new IntAction() {
            @Override
            public void run(int v) {
                currentRef[0] = v;
                caption.setText(label + "    " + v + safeUnit);
            }
        };

        final SeekBar seek = new SeekBar(home);
        seek.setMax(Math.max(0, high - low));
        seek.setProgress(start - low);
        Compat.tintSeekBar(seek, accent);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int v, boolean user) {
                int actual = v + low;
                show.run(actual);
                if (user) {
                    Compat.applyPrefs(home.p.edit().putInt(key, actual));
                    syncLinked(key, actual);
                    if (change != null) change.run();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });

        NumberEdit.attach(
            caption, home, label, safeUnit, low, high,
            new NumberEdit.IntSupplier() {
                @Override
                public int get() {
                    return currentRef[0];
                }
            },
            ink, accent,
            new NumberEdit.IntConsumer() {
                @Override
                public void accept(int v) {
                    seek.setProgress(v - low);
                    show.run(v);
                    Compat.applyPrefs(home.p.edit().putInt(key, v));
                    syncLinked(key, v);
                    if (change != null) change.run();
                }
            }
        );

        sliderSeek.put(key, seek);
        sliderShow.put(key, show);
        sliderLow.put(key, Integer.valueOf(low));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
        );
        lp.setMargins(dp(8), 0, dp(8), dp(4));
        seek.setPadding(dp(4), 0, dp(4), 0);
        content.addView(seek, lp);
    }

    /** Two sliders move together while {@code pref} is true; both directions stay in sync. */
    public void linkSliders(String a, String b, String pref) {
        sliderLinks.put(a, new SliderLink(b, pref));
        sliderLinks.put(b, new SliderLink(a, pref));
    }

    /** Update a slider's UI/programmatic value without writing preferences. */
    public void setSlider(String key, int value) {
        SeekBar seek = sliderSeek.get(key);
        if (seek == null) return;
        Integer lowObj = sliderLow.get(key);
        int low = lowObj != null ? lowObj.intValue() : 0;
        int p = Compat.clamp(value - low, 0, seek.getMax());
        if (seek.getProgress() == p) {
            IntAction show = sliderShow.get(key);
            if (show != null) show.run(value);
        } else {
            seek.setProgress(p);
        }
    }

    private void syncLinked(String key, int value) {
        SliderLink link = sliderLinks.get(key);
        if (link == null) return;
        if (!home.p.getBoolean(link.pref, true)) return;
        Compat.applyPrefs(home.p.edit().putInt(link.mirror, value));
        setSlider(link.mirror, value);
    }

    @Override
    public void dismiss() {
        if (slideAsMain) {
            if (PanelMotion.isExiting(scroll)) return;
            if (PanelMotion.exit(scroll, home.p, new Runnable() {
                @Override
                public void run() {
                    finishDismiss();
                }
            })) return;
        }
        finishDismiss();
    }

    /** Real dismissal after any bottom slide-out has finished (or when motion is instant). */
    private void finishDismiss() {
        if (fadeAnim != null) {
            fadeAnim.cancel();
            fadeAnim = null;
        }
        restoreDraft();
        OPEN_PANELS.remove(this);
        super.dismiss();
        if (!isHostDestroyed(home) && !home.isLockShowing()) {
            home.bars();
        }
    }

    /**
     * API<=4 has no Dialog.onBackPressed (API 5); dispatch back from the API 1 key
     * callbacks instead so hardware Back walks the settings stack the same way on all tiers.
     */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (PanelMotion.isExiting(scroll)) return true;
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (PanelMotion.isExiting(scroll)) return true;
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            handleBack();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    public void handleBack() {
        if (onBack != null && onBack.onBack()) return;
        dismiss();
    }

    private void showKeepingBars() {
        boolean hideStatus = home.p.getBoolean("status", true);
        boolean hideNav = home.p.getBoolean("nav", true);
        Window w = getWindow();
        if (w != null && (hideStatus || hideNav)) {
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            Compat.applySystemBars(w, hideStatus, hideNav);
        }
        super.show();
        CompatDialogChrome.applyWindowFix(this);
        if (w != null && (hideStatus || hideNav)) {
            Compat.applySystemBars(w, hideStatus, hideNav);
            w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    /** Re-applies the current corner radius to every open Panel and its section cards. */
    public static void refreshAllChrome() {
        ArrayList<Panel> copy = new ArrayList<Panel>(OPEN_PANELS);
        for (int i = 0; i < copy.size(); i++) {
            try { copy.get(i).refreshChrome(); } catch (Throwable ignored) {}
        }
    }

    private void refreshChrome() {
        if (isHostDestroyed(home)) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surface);
        bg.setCornerRadius(DialogCorners.radiusPx(home.p, d));
        Compat.setBackground(scroll, bg);
        refreshCardChrome(root);
        CompatDialogChrome.applyWindowFix(this);
    }

    private void refreshCardChrome(View view) {
        if (view instanceof Card) ((Card) view).refreshChrome();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) refreshCardChrome(group.getChildAt(i));
        }
    }

    @Override
    public void show() {
        if (isHostDestroyed(home)) return;
        FontManager.bind(root);

        DisplayMetrics dm = home.getResources().getDisplayMetrics();
        int width = Math.min(dp(wide ? 980 : maxWidth), (int) (dm.widthPixels * 0.93f));
        int maxH = (int) (dm.heightPixels * (wide ? 0.94f : 0.90f));

        if (independentScroll && columnsReady) {
            if (headerView != null) {
                headerView.measure(
                    View.MeasureSpec.makeMeasureSpec(
                        Math.max(1, width - root.getPaddingLeft() - root.getPaddingRight()),
                        View.MeasureSpec.EXACTLY
                    ),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                );
            }
            int headerH = headerView != null ? headerView.getMeasuredHeight() : 0;
            int paneH = Math.max(1, maxH - headerH - root.getPaddingTop() - root.getPaddingBottom() - dp(2));
            if (columnsRow != null) {
                columnsRow.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, paneH
                ));
            }
        }

        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        if (landscape && columnsReady && !pinnedColumn && !splitMode) {
            balanceColumns(width);
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            );
        }

        if (anchor == null) {
            // Internal Settings sub-pages / pickers (another Panel is visible) are 0 ms instant.
            boolean nested = hasVisibleParentPanel();
            boolean slide = slideAsMain && !nested;
            boolean animate = Fx.enabled(home.p) && !nested && !slide;
            if (animate) {
                Compat.setViewAlpha(root, 0f);
                Compat.setViewScale(root, 0.985f, 0.985f);
                Compat.setViewTranslation(root, 0f, 0f);
            }
            showKeepingBars();
            Window w = getWindow();
            if (w != null) {
                if (slide) {
                    // A true bottom slide needs the window anchored to the bottom edge so the
                    // body enters from the screen bottom (not from the middle of the screen).
                    WindowManager.LayoutParams wlp = w.getAttributes();
                    if (wlp != null) {
                        wlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                        w.setAttributes(wlp);
                    }
                }
                w.setLayout(width, Math.min(root.getMeasuredHeight() + dp(2), maxH));
            }
            if (slide) {
                // Top-level Settings root: symmetric bottom slide-in (PanelMotion), the
                // legacy 180 ms fade/scale is only kept for non-Settings popups.
                PanelMotion.enter(scroll, home.p);
            } else if (animate) {
                Fx.enter(root, home.p, 0.985f, 180L);
            }
            return;
        }

        int margin = dp(10);
        int gap = dp(8);
        final int panelWidth = Math.min(dp(300), (int) (dm.widthPixels * 0.86f));
        root.measure(
            View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int contentH = root.getMeasuredHeight() + dp(2);
        int above = (int) anchor.top - margin - gap;
        int below = dm.heightPixels - (int) anchor.bottom - margin - gap;
        boolean useAbove = contentH <= above || (contentH > below && above >= below);
        int available = useAbove ? above : below;
        final int panelHeight = Math.max(
            dp(120),
            Math.min(contentH, Math.min(Math.max(available, dp(120)), (int) (dm.heightPixels * 0.9f)))
        );
        final int x = Compat.clamp(
            (int) anchor.centerX() - panelWidth / 2,
            margin,
            Math.max(margin, dm.widthPixels - panelWidth - margin)
        );
        int rawY = useAbove
            ? (int) anchor.top - gap - panelHeight
            : (int) anchor.bottom + gap;
        final int y = Compat.clamp(
            rawY,
            margin,
            Math.max(margin, dm.heightPixels - panelHeight - margin)
        );

        applyWindowPosition(panelWidth, panelHeight, x, y);

        boolean animate = Fx.enabled(home.p) && !hasVisibleParentPanel();
        if (animate) {
            Compat.setViewAlpha(scroll, 0f);
        } else {
            Compat.setViewAlpha(scroll, 1f);
            Compat.setViewScale(scroll, 1f, 1f);
            Compat.setViewTranslation(scroll, 0f, 0f);
        }
        showKeepingBars();
        applyWindowPosition(panelWidth, panelHeight, x, y);

        if (animate) {
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    if (!isShowing()) return;
                    // Anchored popups stay put: only a quick fade, no scale/overshoot, so the
                    // panel (and the drawer behind it) never appears to resize or jump.
                    Compat.setViewScale(scroll, 1f, 1f);
                    Compat.setViewTranslation(scroll, 0f, 0f);
                    if (fadeAnim != null) fadeAnim.cancel();
                    fadeAnim = AnimDriver.ofFloat(0f, 1f)
                        .setDuration(120L)
                        .setUpdateListener(new AnimDriver.UpdateListener() {
                            @Override
                            public void onUpdate(float value, float fraction) {
                                Compat.setViewAlpha(scroll, value);
                            }
                        })
                        .setEndListener(new AnimDriver.EndListener() {
                            @Override
                            public void onEnd(boolean cancelled) {
                                fadeAnim = null;
                                if (!cancelled) Compat.setViewAlpha(scroll, 1f);
                            }
                        });
                    fadeAnim.start();
                }
            });
        }
    }

    private void applyWindowPosition(int panelWidth, int panelHeight, int x, int y) {
        Window w = getWindow();
        if (w == null) return;
        w.setLayout(panelWidth, panelHeight);
        WindowManager.LayoutParams lp = w.getAttributes();
        if (lp != null) {
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = x;
            lp.y = y;
            w.setAttributes(lp);
        }
    }

    /** Move whole sections from the taller column to the shorter one for even heights. */
    private void balanceColumns(int width) {
        int moves = 0;
        while (moves < 3) {
            int leftH = leftCol.getMeasuredHeight();
            int rightH = rightCol.getMeasuredHeight();
            LinearLayout taller;
            if (leftH - rightH > dp(80)) {
                taller = leftCol;
            } else if (rightH - leftH > dp(80)) {
                taller = rightCol;
            } else {
                break;
            }
            LinearLayout shorter = (taller == leftCol) ? rightCol : leftCol;
            ArrayList<IntRange> ranges = sectionRanges.get(taller);
            if (ranges == null || ranges.size() <= 1) break;
            IntRange r = ranges.remove(ranges.size() - 1);
            int s = r.first;
            int e = r.last + 1;
            ArrayList<View> views = new ArrayList<View>(e - s);
            for (int i = s; i < e; i++) {
                views.add(taller.getChildAt(i));
            }
            for (int i = e - 1; i >= s; i--) {
                taller.removeViewAt(i);
            }
            for (int i = 0; i < views.size(); i++) {
                View v = views.get(i);
                shorter.addView(v, v.getLayoutParams());
            }
            Integer tCount = columnSections.get(taller);
            Integer sCount = columnSections.get(shorter);
            columnSections.put(taller, Integer.valueOf((tCount != null ? tCount.intValue() : 1) - 1));
            columnSections.put(shorter, Integer.valueOf((sCount != null ? sCount.intValue() : 0) + 1));
            ArrayList<IntRange> shortRanges = sectionRanges.get(shorter);
            if (shortRanges == null) {
                shortRanges = new ArrayList<IntRange>();
                sectionRanges.put(shorter, shortRanges);
            }
            shortRanges.add(new IntRange(shorter.getChildCount() - views.size(), shorter.getChildCount() - 1));
            moves++;
        }
    }

    /** Re-measure after async rows (for example shortcuts) are appended. */
    public void relayout() {
        if (!isShowing() || anchor == null) return;
        DisplayMetrics dm = home.getResources().getDisplayMetrics();
        int margin = dp(10);
        int gap = dp(8);
        int panelWidth = Math.min(dp(300), (int) (dm.widthPixels * 0.86f));
        root.measure(
            View.MeasureSpec.makeMeasureSpec(panelWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int contentH = root.getMeasuredHeight() + dp(2);
        int above = (int) anchor.top - margin - gap;
        int below = dm.heightPixels - (int) anchor.bottom - margin - gap;
        boolean useAbove = contentH <= above || (contentH > below && above >= below);
        int available = useAbove ? above : below;
        int panelHeight = Math.max(
            dp(120),
            Math.min(contentH, Math.min(Math.max(available, dp(120)), (int) (dm.heightPixels * 0.9f)))
        );
        int x = Compat.clamp(
            (int) anchor.centerX() - panelWidth / 2,
            margin,
            Math.max(margin, dm.widthPixels - panelWidth - margin)
        );
        int rawY = useAbove
            ? (int) anchor.top - gap - panelHeight
            : (int) anchor.bottom + gap;
        int y = Compat.clamp(
            rawY,
            margin,
            Math.max(margin, dm.heightPixels - panelHeight - margin)
        );
        applyWindowPosition(panelWidth, panelHeight, x, y);
    }

    /**
     * Pure-Android {@link CheckBox} styled as a right-aligned pill toggle switch with zero
     * API 21+ calls and zero per-frame allocations.
     */
    private static final class SwitchCheckBox extends CheckBox {
        private final TogglePillDrawable pill;

        SwitchCheckBox(Home ctx, int accent, float density) {
            super(ctx);
            setButtonDrawable(new ColorDrawable(Color.TRANSPARENT));
            setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            this.pill = new TogglePillDrawable(this, accent, density);
            int w = Math.round(44f * density);
            int h = Math.round(26f * density);
            pill.setBounds(0, 0, w, h);
            setCompoundDrawables(null, null, pill, null);
            setCompoundDrawablePadding(Math.round(12f * density));
        }

        @Override
        public void setChecked(boolean checked) {
            super.setChecked(checked);
            if (pill != null) pill.invalidateSelf();
        }

        @Override
        public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (pill != null) pill.invalidateSelf();
            Compat.setViewAlpha(this, enabled ? 1f : 0.48f);
        }
    }

    private static final class TogglePillDrawable extends Drawable {
        private final CheckBox owner;
        private final int accent;
        private final int trackOnColor;
        private final int trackOffColor = 0x51888888;
        private final int thumbOffColor = 0xFFBCC1C8;
        private final float density;
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final int intrinsicW;
        private final int intrinsicH;

        TogglePillDrawable(CheckBox owner, int accent, float density) {
            this.owner = owner;
            this.accent = accent;
            this.trackOnColor = ColorMath.setAlphaComponent(accent, 90);
            this.density = density;
            this.intrinsicW = Math.round(44f * density);
            this.intrinsicH = Math.round(26f * density);
        }

        @Override
        public int getIntrinsicWidth() {
            return intrinsicW;
        }

        @Override
        public int getIntrinsicHeight() {
            return intrinsicH;
        }

        @Override
        public void draw(Canvas canvas) {
            boolean checked = owner.isChecked();
            boolean enabled = owner.isEnabled();
            android.graphics.Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            if (w <= 0f || h <= 0f) return;

            float trackH = Math.min(h * 0.58f, 15f * density);
            float trackTop = b.top + (h - trackH) * 0.5f;
            float insetX = 3f * density;
            trackRect.set(b.left + insetX, trackTop, b.right - insetX, trackTop + trackH);
            trackPaint.setColor(checked ? trackOnColor : trackOffColor);
            if (!enabled) trackPaint.setAlpha(trackPaint.getAlpha() / 2);
            canvas.drawRoundRect(trackRect, trackH * 0.5f, trackH * 0.5f, trackPaint);

            float thumbR = Math.min(h * 0.42f, 10.5f * density);
            float cx = checked ? (b.right - thumbR - 1.5f * density) : (b.left + thumbR + 1.5f * density);
            float cy = b.exactCenterY();
            thumbPaint.setColor(checked ? accent : thumbOffColor);
            if (!enabled) thumbPaint.setAlpha(128);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            trackPaint.setAlpha(alpha);
            thumbPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            trackPaint.setColorFilter(cf);
            thumbPaint.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
