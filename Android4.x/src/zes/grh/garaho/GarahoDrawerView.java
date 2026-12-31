package zes.grh.garaho;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.grid.FocusNavigator;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;

/**
 * Pure-Java API 4+ Vertical Continuous Garaho App Drawer.
 * Zero object allocations in Canvas onDraw(). Supports Grid (3x4 positional digits) & List
 * (live zero-IME T9/Pinyin/10-Key Kana search), softkey instant mode switch, multilingual
 * Reading Sort & Free Sort (Icon-Color Categorization permanently removed).
 */
public final class GarahoDrawerView extends LinearLayout {
    public interface Callbacks {
        void onClose();
        void onOpenApp(App app, RectF screenRect);
        void onOpenAppMenu(App app);
    }

    private final Home home;
    private final GarahoKey.KeyConfig keyConfig;
    private final Callbacks callbacks;
    private final float density;

    private boolean listMode;
    private int sortMode; // 0=Reading, 1=Free
    private int gridCols;
    private int gridRows;
    private String searchDigits = "";
    private int searchLang = SearchAndSort.LANG_AUTO;
    private String freeMovingId = null;

    private final List<App> allApps = new ArrayList<App>();
    private final List<App> visibleApps = new ArrayList<App>();
    private int selectedIdx = 0;
    private int topRowIdx = 0;

    private final TextView headerTv;
    private final TextView searchTv;
    private final DrawerCanvas canvasView;
    private final SoftkeyBarView softkeyBar;

    public GarahoDrawerView(Home home, GarahoKey.KeyConfig keyConfig, Callbacks callbacks) {
        super(home);
        this.home = home;
        this.keyConfig = keyConfig;
        this.callbacks = callbacks;
        this.density = home.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setBackgroundColor(home.visuals.getSurface());

        listMode = home.p.getInt("garaho.drawer.mode", 0) == 1;
        sortMode = home.p.getInt("garaho.drawer.sort", 0) == 1 ? 1 : 0;
        gridCols = Math.max(2, Math.min(6, home.p.getInt("garaho.drawer.cols", 3)));
        gridRows = Math.max(3, Math.min(8, home.p.getInt("garaho.drawer.rows", 4)));

        int p8 = Math.round(8 * density);
        headerTv = new TextView(home);
        headerTv.setTextSize(14f);
        headerTv.setTextColor(home.getAccent());
        headerTv.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        headerTv.setPadding(p8, Math.round(6 * density), p8, Math.round(4 * density));
        headerTv.setBackgroundColor(ColorMath.setAlpha(home.getDrawerTextInk(), 16));
        addView(headerTv, new LayoutParams(-1, -2));

        searchTv = new TextView(home);
        searchTv.setTextSize(13f);
        searchTv.setTextColor(home.getDrawerTextInk());
        searchTv.setTypeface(FontManager.current);
        searchTv.setPadding(p8, Math.round(4 * density), p8, Math.round(4 * density));
        searchTv.setBackgroundColor(ColorMath.setAlpha(home.getAccent(), 36));
        searchTv.setVisibility(GONE);
        addView(searchTv, new LayoutParams(-1, -2));

        canvasView = new DrawerCanvas();
        addView(canvasView, new LayoutParams(-1, 0, 1f));

        softkeyBar = new SoftkeyBarView(home, home.p);
        // Drawer sheet is its own opaque surface: softkey ink follows the drawer text ink
        // (Modern Auto is dark on the light sheet even over a dark wallpaper).
        softkeyBar.applyTheme(home.visuals.getSurface(), home.getDrawerTextInk(), home.getAccent());
        addView(softkeyBar, new LayoutParams(-1, -2));

        reloadApps();
    }

    public boolean isListMode() { return listMode; }

    public void toggleListMode() {
        listMode = !listMode;
        searchDigits = "";
        Compat.apply(home.p.edit().putInt("garaho.drawer.mode", listMode ? 1 : 0));
        applyFilter(false);
    }

    public void startFreeMove() {
        if (selectedIdx < 0 || selectedIdx >= visibleApps.size()) return;
        sortMode = 1;
        Compat.apply(home.p.edit().putInt("garaho.drawer.sort", 1));
        freeMovingId = visibleApps.get(selectedIdx).id;
        syncChrome();
        canvasView.invalidate();
    }

    public void reloadApps() {
        gridCols = Math.max(2, Math.min(6, home.p.getInt("garaho.drawer.cols", 3)));
        gridRows = Math.max(3, Math.min(8, home.p.getInt("garaho.drawer.rows", 4)));
        allApps.clear();
        for (App a : home.model.installed.values()) {
            if (!home.model.hidden.contains(a.id)) allApps.add(a);
        }
        final String lang = home.getResources().getConfiguration().locale.getLanguage();
        final int cnMode = home.p.getInt("garaho.sort.cnMode", 0);
        final int jpMode = home.p.getInt("garaho.sort.jpMode", 0);
        final boolean digitsTop = home.p.getBoolean("garaho.sort.digitsTop", true);

        if (sortMode == 1) {
            final Map<String, Integer> order = loadFreeOrder();
            Collections.sort(allApps, new Comparator<App>() {
                @Override public int compare(App a, App b) {
                    Integer ia = order.get(a.id); Integer ib = order.get(b.id);
                    int oa = ia != null ? ia.intValue() : 99999;
                    int ob = ib != null ? ib.intValue() : 99999;
                    if (oa != ob) return oa - ob;
                    return a.name.compareToIgnoreCase(b.name);
                }
            });
        } else {
            Collections.sort(allApps, new Comparator<App>() {
                @Override public int compare(App a, App b) {
                    String ka = SearchAndSort.sortBucketKey(a.name, a.key, lang, cnMode, jpMode, digitsTop);
                    String kb = SearchAndSort.sortBucketKey(b.name, b.key, lang, cnMode, jpMode, digitsTop);
                    int c = ka.compareTo(kb);
                    return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
                }
            });
        }
        applyFilter(false);
    }

    private Map<String, Integer> loadFreeOrder() {
        Map<String, Integer> map = new HashMap<String, Integer>();
        try {
            JSONArray arr = new JSONArray(home.p.getString("drawerOrder", "[]"));
            for (int i = 0; i < arr.length(); i++) map.put(arr.optString(i), Integer.valueOf(i));
        } catch (Throwable ignored) {}
        return map;
    }

    private void saveFreeOrder() {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < allApps.size(); i++) arr.put(allApps.get(i).id);
        Compat.apply(home.p.edit().putString("drawerOrder", arr.toString()));
    }

    private void applyFilter(boolean resetPos) {
        visibleApps.clear();
        for (int i = 0; i < allApps.size(); i++) {
            App a = allApps.get(i);
            if (!listMode || searchDigits.length() == 0
                    || SearchAndSort.matchesNumericQuery(searchDigits, a.name, a.key, searchLang)) {
                visibleApps.add(a);
            }
        }
        if (resetPos || selectedIdx >= visibleApps.size()) selectedIdx = 0;
        if (visibleApps.isEmpty()) selectedIdx = 0;
        ensureSelectedVisible();
        syncChrome();
        canvasView.invalidate();
    }

    private void ensureSelectedVisible() {
        int cols = listMode ? 1 : gridCols;
        int rowsPerPage = listMode ? Math.max(1, canvasView.visibleListRows()) : gridRows;
        int selRow = selectedIdx / cols;
        if (selRow < topRowIdx) topRowIdx = selRow;
        else if (selRow >= topRowIdx + rowsPerPage) topRowIdx = Math.max(0, selRow - rowsPerPage + 1);
    }

    private void syncChrome() {
        String modeStr = listMode ? "List / 列表" : ("Grid " + gridCols + "×" + gridRows);
        String sortStr = sortMode == 1 ? "Free" : "Reading";
        headerTv.setText("Apps " + visibleApps.size() + " · " + modeStr + " · " + sortStr + (freeMovingId != null ? " · Moving" : ""));
        if (listMode && searchDigits.length() > 0) {
            searchTv.setVisibility(VISIBLE);
            searchTv.setText("T9/Kana " + searchLang + ": " + searchDigits + "   (* language · Back delete)");
        } else {
            searchTv.setVisibility(GONE);
        }
        softkeyBar.setLabels(
            listMode ? SoftkeyBarView.SCENE_DRAWER_LIST : SoftkeyBarView.SCENE_DRAWER_GRID,
            listMode ? "Grid" : "List",
            "Menu",
            freeMovingId != null ? "Drop" : "Open",
            "Sort",
            searchDigits.length() > 0 ? "Del" : "Back"
        );
    }

    public boolean handleKeyStep(GarahoKey key) {
        if (visibleApps.isEmpty()) return false;
        int cols = listMode ? 1 : gridCols;
        int pageRows = listMode ? Math.max(1, canvasView.visibleListRows()) : gridRows;
        int next = selectedIdx;
        if (key == GarahoKey.DPAD_UP) next = Math.max(0, selectedIdx - cols);
        else if (key == GarahoKey.DPAD_DOWN) next = Math.min(visibleApps.size() - 1, selectedIdx + cols);
        else if (key == GarahoKey.DPAD_LEFT) next = Math.max(0, selectedIdx - (listMode ? pageRows : 1));
        else if (key == GarahoKey.DPAD_RIGHT) next = Math.min(visibleApps.size() - 1, selectedIdx + (listMode ? pageRows : 1));
        else return false;

        if (freeMovingId != null && next != selectedIdx) {
            App cur = visibleApps.get(selectedIdx);
            App dst = visibleApps.get(next);
            int fi = allApps.indexOf(cur);
            int ti = allApps.indexOf(dst);
            if (fi >= 0 && ti >= 0) {
                allApps.remove(fi);
                allApps.add(ti, cur);
                saveFreeOrder();
                applyFilter(false);
                selectedIdx = visibleApps.indexOf(cur);
                if (selectedIdx < 0) selectedIdx = 0;
                ensureSelectedVisible();
                canvasView.invalidate();
                return true;
            }
        }
        selectedIdx = next;
        ensureSelectedVisible();
        canvasView.invalidate();
        return true;
    }

    public boolean handleShortPress(GarahoKey key) {
        if (freeMovingId != null && (key == GarahoKey.OK || key == GarahoKey.BACK)) {
            freeMovingId = null;
            syncChrome();
            canvasView.invalidate();
            return true;
        }
        if (key == GarahoKey.OK) {
            if (selectedIdx >= 0 && selectedIdx < visibleApps.size()) {
                callbacks.onOpenApp(visibleApps.get(selectedIdx), new RectF());
            }
            return true;
        }
        if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
            if (listMode && searchDigits.length() > 0) {
                searchDigits = searchDigits.substring(0, searchDigits.length() - 1);
                applyFilter(true);
                return true;
            }
            callbacks.onClose();
            return true;
        }
        if (key == GarahoKey.SOFT_LEFT_TOP) { toggleListMode(); return true; }
        if (key == GarahoKey.SOFT_RIGHT_TOP) {
            sortMode = sortMode == 0 ? 1 : 0;
            Compat.apply(home.p.edit().putInt("garaho.drawer.sort", sortMode));
            reloadApps();
            return true;
        }
        if (key == GarahoKey.SOFT_LEFT_BOTTOM) {
            if (selectedIdx >= 0 && selectedIdx < visibleApps.size()) {
                callbacks.onOpenAppMenu(visibleApps.get(selectedIdx));
            }
            return true;
        }
        if (listMode) {
            if (key == GarahoKey.STAR) {
                searchLang = (searchLang + 1) % 4;
                applyFilter(true);
                return true;
            }
            if (key.isDigit()) {
                searchDigits = searchDigits + key.digitValue();
                applyFilter(true);
                return true;
            }
        } else {
            int gIdx = key.grid3x4Index();
            if (gIdx >= 0 && gridCols == 3) {
                int target = topRowIdx * gridCols + gIdx;
                if (target >= 0 && target < visibleApps.size()) {
                    selectedIdx = target;
                    canvasView.invalidate();
                    callbacks.onOpenApp(visibleApps.get(target), new RectF());
                    return true;
                }
            }
        }
        return false;
    }

    public boolean handleLongPress(GarahoKey key) {
        if (key == GarahoKey.OK && selectedIdx >= 0 && selectedIdx < visibleApps.size()) {
            callbacks.onOpenAppMenu(visibleApps.get(selectedIdx));
            return true;
        }
        if (key == GarahoKey.BACK && searchDigits.length() > 0) {
            searchDigits = "";
            applyFilter(true);
            return true;
        }
        return false;
    }

    private final class DrawerCanvas extends View {
        private final Paint selFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint selStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cellRect = new RectF();
        private final RectF iconRect = new RectF();
        private final Paint scrollPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF scrollTrack = new RectF();
        private final RectF scrollThumb = new RectF();

        DrawerCanvas() {
            super(home);
            selStroke.setStyle(Paint.Style.STROKE);
            selStroke.setStrokeWidth(2f * density);
            badgePaint.setTextAlign(Paint.Align.LEFT);
            badgePaint.setTextSize(10f * density);
        }

        int visibleListRows() {
            int rowH = Math.max(1, Math.round(44 * density));
            return Math.max(1, getHeight() / rowH);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || visibleApps.isEmpty()) return;
            // Drawer text colour: follows Home's text colour by default, or the independent
            // drawer RGB when drawer.textFollow is off (Drawer text colour setting).
            int ink = home.getDrawerTextInk();
            int acc = home.getAccent();
            labelPaint.setTypeface(FontManager.current != null ? FontManager.current : Typeface.DEFAULT);
            labelPaint.setTextSize(home.p.getInt("font.drawer", 13) * density);
            labelPaint.setColor(ink);
            badgePaint.setColor(acc);

            if (listMode) {
                float rowH = Math.round(44 * density);
                int vis = Math.max(1, (int) (h / rowH) + 1);
                labelPaint.setTextAlign(Paint.Align.LEFT);
                for (int r = 0; r < vis; r++) {
                    int idx = topRowIdx + r;
                    if (idx >= visibleApps.size()) break;
                    App app = visibleApps.get(idx);
                    float top = r * rowH;
                    cellRect.set(4f * density, top + 2f * density, w - 4f * density, top + rowH - 2f * density);
                    if (idx == selectedIdx) {
                        selFill.setColor(ColorMath.setAlpha(acc, 56));
                        selStroke.setColor(acc);
                        c.drawRoundRect(cellRect, 6f * density, 6f * density, selFill);
                        c.drawRoundRect(cellRect, 6f * density, 6f * density, selStroke);
                    }
                    float ic = rowH - 12f * density;
                    iconRect.set(cellRect.left + 8f * density, cellRect.centerY() - ic * 0.5f,
                        cellRect.left + 8f * density + ic, cellRect.centerY() + ic * 0.5f);
                    Bitmap bmp = home.icon(app);
                    if (bmp != null) c.drawBitmap(bmp, null, iconRect, bmpPaint);
                    float tx = iconRect.right + 10f * density;
                    CharSequence ell = TextUtils.ellipsize(app.name, labelPaint, Math.max(20f, cellRect.right - tx - 8f * density), TextUtils.TruncateAt.END);
                    float ty = cellRect.centerY() - (labelPaint.ascent() + labelPaint.descent()) * 0.5f;
                    c.drawText(ell, 0, ell.length(), tx, ty, labelPaint);
                }
            } else {
                float cw = w / (float) gridCols;
                float ch = h / (float) gridRows;
                labelPaint.setTextAlign(Paint.Align.CENTER);
                for (int r = 0; r < gridRows; r++) {
                    for (int col = 0; col < gridCols; col++) {
                        int idx = (topRowIdx + r) * gridCols + col;
                        if (idx >= visibleApps.size()) break;
                        App app = visibleApps.get(idx);
                        float left = col * cw;
                        float top = r * ch;
                        cellRect.set(left + 3f * density, top + 3f * density, left + cw - 3f * density, top + ch - 3f * density);
                        if (idx == selectedIdx) {
                            selFill.setColor(ColorMath.setAlpha(acc, 58));
                            selStroke.setColor(acc);
                            c.drawRoundRect(cellRect, 8f * density, 8f * density, selFill);
                            c.drawRoundRect(cellRect, 8f * density, 8f * density, selStroke);
                        }
                        String badge = FocusNavigator.badgeForCell(col, r, gridCols, gridRows);
                        if (badge != null) {
                            c.drawText(badge, cellRect.left + 5f * density, cellRect.top + 12f * density, badgePaint);
                        }
                        float side = Math.min(cellRect.width(), cellRect.height()) * 0.48f;
                        iconRect.set(cellRect.centerX() - side * 0.5f, cellRect.top + cellRect.height() * 0.16f,
                            cellRect.centerX() + side * 0.5f, cellRect.top + cellRect.height() * 0.16f + side);
                        Bitmap bmp = home.icon(app);
                        if (bmp != null) c.drawBitmap(bmp, null, iconRect, bmpPaint);
                        CharSequence ell = TextUtils.ellipsize(app.name, labelPaint, cellRect.width() - 8f * density, TextUtils.TruncateAt.END);
                        // Center the label in the space below the icon so the gap to
                        // the icon equals the gap to the tile bottom and follows icon/text size.
                        float lineH = labelPaint.descent() - labelPaint.ascent();
                        float blockTop = iconRect.bottom + Math.max(0f, (cellRect.bottom - iconRect.bottom - lineH) * 0.5f);
                        float ty = blockTop - labelPaint.ascent();
                        c.drawText(ell, 0, ell.length(), cellRect.centerX(), ty, labelPaint);
                    }
                }
            }
            drawScrollCue(c, w, h, ink);
        }

        /**
         * Thin always-on scroll cue for the vertical drawer (2dp rail + 4dp thumb),
         * hidden when everything fits (maxTop == 0). Progress follows topRowIdx directly.
         */
        private void drawScrollCue(Canvas c, int w, int h, int ink) {
            int total = visibleApps.size();
            if (total <= 0) return;
            int pageRows = listMode ? visibleListRows() : gridRows;
            int totalRows = listMode ? total : (total + gridCols - 1) / gridCols;
            int maxTop = Math.max(0, totalRows - pageRows);
            if (maxTop <= 0 || pageRows <= 0) return;
            float progress = Math.max(0f, Math.min(1f, topRowIdx / (float) maxTop));
            float visibleFraction = Math.max(0.18f, Math.min(1f, pageRows / (float) totalRows));
            float rail = 2f * density;
            float thumb = 4f * density;
            float top = 10f * density;
            float bottom = Math.max(top + thumb, h - 10f * density);
            float trackH = Math.max(1f, bottom - top);
            float thumbH = Math.max(22f * density, Math.min(trackH, trackH * visibleFraction));
            float thumbTop = top + (trackH - thumbH) * progress;
            float cx = w - 3.5f * density;
            scrollTrack.set(cx - rail * 0.5f, top, cx + rail * 0.5f, bottom);
            scrollThumb.set(cx - thumb * 0.5f, thumbTop, cx + thumb * 0.5f, thumbTop + thumbH);
            scrollPaint.setStyle(Paint.Style.FILL);
            scrollPaint.setColor(ColorMath.setAlpha(ink, 46));
            c.drawRoundRect(scrollTrack, rail, rail, scrollPaint);
            scrollPaint.setColor(ColorMath.setAlpha(ink, 170));
            c.drawRoundRect(scrollThumb, thumb, thumb, scrollPaint);
        }
    }
}
