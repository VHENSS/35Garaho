package zes.grh.garaho;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import zes.grh.compat.ColorMath;
import zes.grh.compat.Compat;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Portrait 8x8 Sub-Grid Keypad Editor for Widgets & Rect Tiles.
 * Double-press OK (ONLY active inside this editor!) opens the precision numeric parameter dialog!
 */
public final class KeypadSubGridEditorDialog {
    public static final class PartItem {
        public final String key, label;
        public int dxSub, dySub, scalePct, alphaPct;
        public PartItem(String key, String label, int dx, int dy, int sc, int al) {
            this.key = key; this.label = label; this.dxSub = dx; this.dySub = dy; this.scalePct = sc; this.alphaPct = al;
        }
    }

    private final Activity activity;
    private final SharedPreferences prefs;
    private final GarahoKey.KeyConfig keyConfig;
    private final String tileId, tileTitle;
    private final int tileW, tileH, subCols, subRows;
    private final List<PartItem> items;
    private final int surfaceColor, inkColor, accentColor;
    private final Runnable onChanged;

    private int selIdx = 0;
    private boolean grabbed = false;
    private boolean sawDown = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingSingleOk;
    private long lastOkUp = 0L;
    private SubGridCanvas canvasView;
    private TextView infoTv;

    public KeypadSubGridEditorDialog(Activity activity, SharedPreferences prefs, GarahoKey.KeyConfig keyConfig,
                                     String tileId, String tileTitle, int w, int h, List<PartItem> parts,
                                     int surfaceColor, int inkColor, int accentColor, Runnable onChanged) {
        this.activity = activity; this.prefs = prefs; this.keyConfig = keyConfig;
        this.tileId = tileId; this.tileTitle = tileTitle;
        this.tileW = Math.max(1, w); this.tileH = Math.max(1, h);
        this.subCols = Math.min(32, tileW * 8); this.subRows = Math.min(32, tileH * 8);
        this.items = new ArrayList<PartItem>(parts);
        this.surfaceColor = surfaceColor; this.inkColor = inkColor; this.accentColor = accentColor;
        this.onChanged = onChanged;
    }

    private void persist() {
        SharedPreferences.Editor e = prefs.edit();
        String sfx = tileW + "x" + tileH;
        for (int i = 0; i < items.size(); i++) {
            PartItem it = items.get(i);
            String base = "garaho.subgrid." + tileId + "." + sfx + "." + it.key;
            e.putInt(base + ".dx", it.dxSub);
            e.putInt(base + ".dy", it.dySub);
            e.putInt(base + ".scale", it.scalePct);
            e.putInt(base + ".alpha", it.alphaPct);
        }
        Compat.apply(e);
        if (onChanged != null) onChanged.run();
    }

    public void show() {
        final float d = activity.getResources().getDisplayMetrics().density;
        final Dialog dlg = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    sawDown = true;
                    if (key.isDpad() && !items.isEmpty()) {
                        if (grabbed) {
                            PartItem cur = items.get(selIdx);
                            if (key == GarahoKey.DPAD_LEFT) cur.dxSub = Math.max(-subCols / 2, cur.dxSub - 1);
                            else if (key == GarahoKey.DPAD_RIGHT) cur.dxSub = Math.min(subCols / 2, cur.dxSub + 1);
                            else if (key == GarahoKey.DPAD_UP) cur.dySub = Math.max(-subRows / 2, cur.dySub - 1);
                            else if (key == GarahoKey.DPAD_DOWN) cur.dySub = Math.min(subRows / 2, cur.dySub + 1);
                            persist(); refreshUi();
                        } else {
                            int dir = (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_UP) ? -1 : 1;
                            selIdx = (selIdx + dir + items.size()) % items.size();
                            refreshUi();
                        }
                        return true;
                    }
                    if (key == GarahoKey.SOFT_LEFT_BOTTOM) { openPrecisionDialog(); return true; }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) {
                        if (grabbed) { grabbed = false; refreshUi(); }
                        else { persist(); dismiss(); }
                        return true;
                    }
                    return key == GarahoKey.OK;
                }
                if (!sawDown) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) {
                    long now = event.getEventTime();
                    long win = keyConfig.doublePressMs;
                    if (now - lastOkUp > 0 && now - lastOkUp <= win && pendingSingleOk != null) {
                        handler.removeCallbacks(pendingSingleOk);
                        pendingSingleOk = null;
                        lastOkUp = 0L;
                        openPrecisionDialog();
                    } else {
                        lastOkUp = now;
                        if (pendingSingleOk != null) handler.removeCallbacks(pendingSingleOk);
                        pendingSingleOk = new Runnable() {
                            @Override public void run() { pendingSingleOk = null; grabbed = !grabbed; refreshUi(); }
                        };
                        handler.postDelayed(pendingSingleOk, win);
                    }
                    return true;
                }
                return false;
            }
        };
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(surfaceColor);
        int p8 = Math.round(8 * d);
        TextView head = new TextView(activity);
        head.setText(tileTitle + " (" + tileW + "×" + tileH + " · 8×8 Sub-Grid)");
        head.setTextSize(14f); head.setTextColor(accentColor); head.setPadding(p8, p8, p8, p8);
        head.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        root.addView(head);
        canvasView = new SubGridCanvas(d);
        root.addView(canvasView, new LinearLayout.LayoutParams(-1, 0, 1f));
        infoTv = new TextView(activity);
        infoTv.setTextSize(11.5f); infoTv.setTextColor(inkColor); infoTv.setTypeface(FontManager.current);
        infoTv.setPadding(p8, p8, p8, p8);
        root.addView(infoTv);
        SoftkeyBarView soft = new SoftkeyBarView(activity, prefs);
        soft.applyTheme(surfaceColor, inkColor, accentColor);
        soft.setLabels(SoftkeyBarView.SCENE_EDITOR, "", "Prec", "Grab/2×OK", "", "Save");
        root.addView(soft, new LinearLayout.LayoutParams(-1, -2));
        dlg.setContentView(root);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(surfaceColor));
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        refreshUi();
        dlg.show();
    }

    private void openPrecisionDialog() {
        if (items.isEmpty()) return;
        final PartItem cur = items.get(selIdx);
        final int[] row = new int[] { 0 };
        final boolean[] down = new boolean[] { false };
        final TextView[] tvs = new TextView[4];
        final Runnable sync = new Runnable() {
            @Override public void run() {
                String[] lines = new String[] {
                    "X (sub): " + cur.dxSub, "Y (sub): " + cur.dySub,
                    "Scale: " + cur.scalePct + "%", "Opacity: " + cur.alphaPct + "%"
                };
                for (int i = 0; i < 4; i++) {
                    tvs[i].setText((i == row[0] ? "▶ " : "   ") + lines[i]);
                    tvs[i].setBackgroundColor(i == row[0] ? ColorMath.setAlpha(accentColor, 60) : Color.TRANSPARENT);
                }
            }
        };
        Dialog pd = new Dialog(activity) {
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                GarahoKey key = keyConfig.resolveKey(event.getKeyCode(), event.getScanCode());
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    down[0] = true;
                    if (key == GarahoKey.DPAD_UP) { row[0] = (row[0] + 3) % 4; sync.run(); return true; }
                    if (key == GarahoKey.DPAD_DOWN) { row[0] = (row[0] + 1) % 4; sync.run(); return true; }
                    if (key == GarahoKey.DPAD_LEFT || key == GarahoKey.DPAD_RIGHT) {
                        int dir = key == GarahoKey.DPAD_RIGHT ? 1 : -1;
                        if (row[0] == 0) cur.dxSub = Math.max(-subCols / 2, Math.min(subCols / 2, cur.dxSub + dir));
                        else if (row[0] == 1) cur.dySub = Math.max(-subRows / 2, Math.min(subRows / 2, cur.dySub + dir));
                        else if (row[0] == 2) cur.scalePct = Math.max(50, Math.min(200, cur.scalePct + dir * 5));
                        else cur.alphaPct = Math.max(0, Math.min(100, cur.alphaPct + dir * 5));
                        persist(); refreshUi(); sync.run(); return true;
                    }
                    if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { dismiss(); return true; }
                    return key == GarahoKey.OK;
                }
                if (!down[0]) return true;
                if (event.getAction() == KeyEvent.ACTION_UP && key == GarahoKey.OK) { dismiss(); return true; }
                return false;
            }
        };
        pd.requestWindowFeature(Window.FEATURE_NO_TITLE);
        float d = activity.getResources().getDisplayMetrics().density;
        int p10 = Math.round(10 * d);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL); box.setBackgroundColor(surfaceColor); box.setPadding(p10, p10, p10, p10);
        for (int i = 0; i < 4; i++) {
            tvs[i] = new TextView(activity);
            tvs[i].setTextSize(13.5f); tvs[i].setTextColor(inkColor); tvs[i].setTypeface(FontManager.current);
            tvs[i].setPadding(p10, Math.round(7 * d), p10, Math.round(7 * d));
            box.addView(tvs[i]);
        }
        sync.run();
        pd.setContentView(box);
        pd.show();
    }

    private void refreshUi() {
        if (!items.isEmpty()) {
            PartItem c = items.get(selIdx);
            infoTv.setText(c.label + " (" + c.dxSub + "," + c.dySub + ") " + c.scalePct + "% · "
                + (grabbed ? "[MOVING] D-pad move · OK drop" : "[SELECT] OK grab · 2×OK precision"));
        }
        if (canvasView != null) canvasView.invalidate();
    }

    private final class SubGridCanvas extends View {
        private final float d;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF tr = new RectF();
        private final RectF ir = new RectF();

        SubGridCanvas(float d) {
            super(activity);
            this.d = d;
            grid.setStyle(Paint.Style.STROKE); grid.setStrokeWidth(1f);
            box.setStyle(Paint.Style.STROKE); box.setStrokeWidth(2f * d);
            txt.setTextAlign(Paint.Align.CENTER); txt.setTextSize(11f * d);
        }

        @Override protected void onDraw(Canvas c) {
            float pad = 10f * d;
            float aw = Math.max(1f, getWidth() - pad * 2f);
            float ah = Math.max(1f, getHeight() - pad * 2f);
            float asp = tileW / (float) tileH;
            float tw = aw, th = tw / asp;
            if (th > ah) { th = ah; tw = th * asp; }
            float left = (getWidth() - tw) * 0.5f, top = (getHeight() - th) * 0.5f;
            tr.set(left, top, left + tw, top + th);
            bg.setColor(ColorMath.setAlpha(inkColor, 18));
            c.drawRoundRect(tr, 8f * d, 8f * d, bg);
            grid.setColor(ColorMath.setAlpha(inkColor, 34));
            float sx = tw / subCols, sy = th / subRows;
            for (int x = 1; x < subCols; x++) c.drawLine(left + x * sx, top, left + x * sx, top + th, grid);
            for (int y = 1; y < subRows; y++) c.drawLine(left, top + y * sy, left + tw, top + y * sy, grid);
            for (int i = 0; i < items.size(); i++) {
                PartItem it = items.get(i);
                boolean sel = i == selIdx;
                float cx = tr.centerX() + it.dxSub * sx;
                float cy = tr.centerY() + it.dySub * sy;
                float bw = Math.max(32f * d, Math.min(tw * 0.9f, tw * 0.42f * (it.scalePct / 100f)));
                float bh = Math.max(20f * d, Math.min(th * 0.85f, th * 0.24f * (it.scalePct / 100f)));
                ir.set(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f);
                box.setColor(sel && grabbed ? Color.YELLOW : (sel ? accentColor : ColorMath.setAlpha(inkColor, 90)));
                c.drawRoundRect(ir, 4f * d, 4f * d, box);
                txt.setColor(ColorMath.setAlpha(inkColor, Math.max(40, it.alphaPct * 255 / 100)));
                c.drawText(it.label, ir.centerX(), ir.centerY() - (txt.ascent() + txt.descent()) * 0.5f, txt);
            }
        }
    }
}
