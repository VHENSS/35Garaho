package zes.grh.core.keypad;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import zes.grh.compat.ColorMath;
import zes.grh.core.theme.FontManager;

/**
 * Pure-Java API 4+ Dynamic Garaho Bottom Softkey Bar.
 * Zero allocations inside onDraw(), DUAL / QUAD (KYF42) / HIDDEN modes,
 * authentic Japanese Garaho terminology, and reserved height while hidden on Home.
 */
public final class SoftkeyBarView extends View {
    public static final int MODE_DUAL = 0;
    public static final int MODE_QUAD = 1;
    public static final int MODE_HIDDEN = 2;

    public static final int SCENE_HOME_DEFAULT = 0;
    public static final int SCENE_HOME_SELECTED = 1;
    public static final int SCENE_HOME_STATUS_BAR = 2;
    public static final int SCENE_TILE_MOVE = 3;
    public static final int SCENE_TILE_RESIZE = 4;
    public static final int SCENE_DRAWER_GRID = 5;
    public static final int SCENE_DRAWER_LIST = 6;
    public static final int SCENE_SETTINGS = 7;
    public static final int SCENE_EDITOR = 8;
    public static final int SCENE_MENU = 9;
    public static final int SCENE_PREVIEW = 10;
    public static final int SCENE_TWO_LAYER_1 = 11;
    public static final int SCENE_TWO_LAYER_2 = 12;
    public static final int SCENE_F_STRIP = 13;

    private final SharedPreferences prefs;
    private final float density;
    private final Paint bgPaint = new Paint();
    private final Paint divPaint = new Paint();
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private int mode = MODE_QUAD;
    private boolean hideOnHomeCompletely = false;
    private boolean hideOnHomeByDefault = false;
    private int scene = SCENE_HOME_DEFAULT;
    private int surfaceColor = 0xFF1A1D24;
    private int inkColor = 0xFFFFFFFF;
    private int accentColor = 0xFF3B82F6;

    private String leftTop = "";
    private String leftBottom = "";
    private String center = "";
    private String rightTop = "";
    private String rightBottom = "";

    public SoftkeyBarView(Context context, SharedPreferences prefs) {
        super(context);
        this.prefs = prefs;
        this.density = context.getResources().getDisplayMetrics().density;
        reloadConfig();
    }

    public void reloadConfig() {
        mode = prefs.getInt("softkey.mode", MODE_QUAD);
        hideOnHomeCompletely = prefs.getBoolean("softkey.hideInDefault", prefs.getBoolean("softkey.hideDefault", false));
        hideOnHomeByDefault = prefs.getBoolean("softkey.autoHideIdle", false);
        requestLayout();
        invalidate();
    }

    public int getMode() { return mode; }

    /** On-demand mode: hide only Home's untouched default state; selection/editing shows the bar. */
    public boolean isHideOnHomeByDefault() { return hideOnHomeByDefault; }

    /** Complete mode: hide all normal Home scenes; editing flows and non-Home screens keep the bar. */
    public boolean isHideOnHomeCompletely() { return hideOnHomeCompletely; }

    /** True when this scene should keep the bottom bar hidden on Home. */
    public boolean isHiddenForScene(int nextScene) {
        if (hideOnHomeByDefault && (nextScene == SCENE_HOME_DEFAULT || nextScene == SCENE_F_STRIP)) return true;
        if (hideOnHomeCompletely) {
            switch (nextScene) {
                case SCENE_HOME_DEFAULT:
                case SCENE_HOME_SELECTED:
                case SCENE_HOME_STATUS_BAR:
                case SCENE_TWO_LAYER_1:
                case SCENE_TWO_LAYER_2:
                case SCENE_F_STRIP:
                    return true;
                default:
                    return false;
            }
        }
        return false;
    }

    public int reservedHeightPx() {
        if (mode == MODE_HIDDEN) return 0;
        int dpH = mode == MODE_QUAD ? 42 : 34;
        return Math.round(dpH * density);
    }

    public void applyTheme(int surface, int ink, int accent) {
        this.surfaceColor = surface;
        this.inkColor = ink;
        this.accentColor = accent;
        invalidate();
    }

    public void setLabels(int nextScene, String lt, String lb, String c, String rt, String rb) {
        this.scene = nextScene;
        this.leftTop = lt != null ? lt : "";
        this.leftBottom = lb != null ? lb : "";
        this.center = c != null ? c : "";
        this.rightTop = rt != null ? rt : "";
        this.rightBottom = rb != null ? rb : "";
        invalidate();
    }

    public void applyDefaultScene(int nextScene, GarahoKey.KeyConfig kc) {
        String lang = getResources().getConfiguration().locale.getLanguage();
        boolean ja = "ja".equals(lang);
        boolean zh = "zh".equals(lang);
        switch (nextScene) {
            case SCENE_HOME_DEFAULT:
                setLabels(nextScene,
                    ja ? "通知" : (zh ? "通知" : "Notify"),
                    ja ? "編集" : (zh ? "编辑" : "Edit"),
                    ja ? "アプリ一覧" : (zh ? "功能表" : "Apps"),
                    ja ? "設定" : (zh ? "设置" : "Set"),
                    ja ? "制御" : (zh ? "控制" : "Ctrl"));
                break;
            case SCENE_HOME_SELECTED:
                setLabels(nextScene,
                    ja ? "移動" : (zh ? "移动" : "Move"),
                    ja ? "サブメニュー" : (zh ? "菜单" : "Menu"),
                    ja ? "開く" : (zh ? "打开" : "Open"),
                    ja ? "一覧" : (zh ? "抽屉" : "Apps"),
                    ja ? "戻る" : (zh ? "返回" : "Back"));
                break;
            case SCENE_HOME_STATUS_BAR:
                setLabels(nextScene, "",
                    ja ? "制御" : (zh ? "控制" : "Ctrl"),
                    ja ? "通知パネル" : (zh ? "通知栏" : "Notif"),
                    "", ja ? "戻る" : (zh ? "返回" : "Back"));
                break;
            case SCENE_TILE_MOVE:
                setLabels(nextScene,
                    ja ? "サイズ" : (zh ? "尺寸" : "Size"),
                    ja ? "オプション" : (zh ? "选项" : "Opt"),
                    ja ? "配置" : (zh ? "落位" : "Place"),
                    "", ja ? "取消" : (zh ? "取消" : "Cancel"));
                break;
            case SCENE_TILE_RESIZE:
                setLabels(nextScene, "", "",
                    ja ? "決定" : (zh ? "确定" : "OK"),
                    "", ja ? "取消" : (zh ? "取消" : "Cancel"));
                break;
            case SCENE_TWO_LAYER_1:
                setLabels(nextScene, "", "*+0~9",
                    ja ? "* グループ1" : (zh ? "* 快捷组1 (按0-9)" : "* Group 1 (0-9)"),
                    "", ja ? "戻る" : (zh ? "取消" : "Cancel"));
                break;
            case SCENE_TWO_LAYER_2:
                setLabels(nextScene, "", "#+0~9",
                    ja ? "# グループ2" : (zh ? "# 快捷组2 (按0-9)" : "# Group 2 (0-9)"),
                    "", ja ? "戻る" : (zh ? "取消" : "Cancel"));
                break;
            case SCENE_F_STRIP:
                setLabels(nextScene, "", "F1:" + shortAct(kc != null ? kc.f1Short : ""),
                    "F2:" + shortAct(kc != null ? kc.f2Short : ""),
                    "", "F3:" + shortAct(kc != null ? kc.f3Short : ""));
                break;
            case SCENE_PREVIEW:
                setLabels(nextScene, "", ja ? "左右調整" : (zh ? "左右调值" : "L/R"),
                    ja ? "保存" : (zh ? "保存" : "Save"),
                    "", ja ? "戻る" : (zh ? "还原" : "Revert"));
                break;
            default:
                setLabels(nextScene, "", ja ? "メニュー" : (zh ? "菜单" : "Menu"),
                    ja ? "決定" : (zh ? "确定" : "OK"),
                    "", ja ? "戻る" : (zh ? "返回" : "Back"));
                break;
        }
    }

    private static String shortAct(String act) {
        if (act == null || act.length() == 0) return "-";
        if (act.startsWith("app:")) return "App";
        int idx = act.indexOf('_');
        return idx > 0 ? act.substring(0, Math.min(4, idx)) : act.substring(0, Math.min(4, act.length()));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, reservedHeightPx());
    }

    @Override
    protected void onDraw(Canvas c) {
        if (mode == MODE_HIDDEN) return;
        if (isHiddenForScene(scene)) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        bgPaint.setColor(ColorMath.setAlpha(surfaceColor, 235));
        c.drawRect(0f, 0f, w, h, bgPaint);
        divPaint.setColor(ColorMath.setAlpha(inkColor, 48));
        c.drawRect(0f, 0f, w, Math.max(1f, density), divPaint);

        int fontSp = prefs.getInt("font.softkey", 12);
        textPaint.setTypeface(FontManager.current != null ? FontManager.current : Typeface.DEFAULT);
        textPaint.setTextSize(fontSp * density);
        textPaint.setTextAlign(Paint.Align.CENTER);

        float colW = w / 3f;
        float midY = h * 0.5f - (textPaint.ascent() + textPaint.descent()) * 0.5f;

        if (mode == MODE_QUAD) {
            float topY = h * 0.28f - (textPaint.ascent() + textPaint.descent()) * 0.5f;
            float botY = h * 0.74f - (textPaint.ascent() + textPaint.descent()) * 0.5f;
            textPaint.setTextSize(Math.max(9f, fontSp - 1.5f) * density);
            textPaint.setColor(ColorMath.setAlpha(inkColor, 185));
            drawTruncated(c, leftTop, colW * 0.5f, topY, colW - 6f * density);
            drawTruncated(c, rightTop, colW * 2.5f, topY, colW - 6f * density);
            textPaint.setColor(inkColor);
            drawTruncated(c, leftBottom, colW * 0.5f, botY, colW - 6f * density);
            drawTruncated(c, rightBottom, colW * 2.5f, botY, colW - 6f * density);
        } else {
            textPaint.setColor(inkColor);
            drawTruncated(c, leftBottom, colW * 0.5f, midY, colW - 6f * density);
            drawTruncated(c, rightBottom, colW * 2.5f, midY, colW - 6f * density);
        }

        // Center OK bold
        textPaint.setTextSize(fontSp * density);
        textPaint.setTypeface(Typeface.create(FontManager.current != null ? FontManager.current : Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setColor(accentColor);
        drawTruncated(c, center, colW * 1.5f, midY, colW - 6f * density);
    }

    private void drawTruncated(Canvas c, String s, float cx, float y, float maxW) {
        if (s == null || s.length() == 0 || maxW <= 4f) return;
        CharSequence ell = TextUtils.ellipsize(s, textPaint, maxW, TextUtils.TruncateAt.END);
        c.drawText(ell, 0, ell.length(), cx, y, textPaint);
    }
}
