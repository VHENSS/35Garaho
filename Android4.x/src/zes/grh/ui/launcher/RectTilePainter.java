package zes.grh.ui.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import zes.grh.compat.Compat;
import zes.grh.core.theme.Visuals;

/**
 * Zero-allocation renderer & bounds measurer shared by the desktop Home.paintTile
 * and the visual AppTileEditor.
 */
public final class RectTilePainter {
    private static final String ELLIPSIS = "\u2026";

    public final RectF iconBounds = new RectF();
    public final RectF labelBounds = new RectF();

    private final RectF layerTmp = new RectF();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final int[] lineStarts = new int[6];
    private final int[] lineEnds = new int[6];
    private final boolean[] lineEllipsis = new boolean[6];
    private int lineCount = 0;
    private int vertCount = 0;
    private boolean vertEllipsis = false;
    private Typeface cachedBase = null;
    private final Typeface[] weightFaces = new Typeface[5];

    private Typeface typefaceFor(Typeface base, int weightIndex) {
        int wIdx = Compat.clamp(weightIndex, 0, 4);
        if (cachedBase != base) {
            cachedBase = base;
            for (int i = 0; i < weightFaces.length; i++) weightFaces[i] = null;
        }
        Typeface existing = weightFaces[wIdx];
        if (existing != null) return existing;
        Typeface built = Compat.typefaceForWeight(base, wIdx);
        weightFaces[wIdx] = built;
        return built;
    }

    /** Compute the exact custom icon rectangle for launch/return animation anchoring. */
    public void measureIcon(RectTileSpec spec, RectF tile, RectF out) {
        float ux = tile.width() / spec.gx;
        float uy = tile.height() / spec.gy;
        float minor = Math.min(tile.width(), tile.height());
        float cx = tile.left + ux * (spec.iconX + spec.iconFineX / 100f);
        float cy = tile.top + uy * (spec.iconY + spec.iconFineY / 100f);
        float side = Compat.clamp(minor * spec.iconSize / 100f, 1f, minor * 1.2f);
        out.set(cx - side * 0.5f, cy - side * 0.5f, cx + side * 0.5f, cy + side * 0.5f);
    }

    /** Measure both icon and label bounds into iconBounds and labelBounds without allocations. */
    public void measure(RectTileSpec spec, RectF tile, String label, Typeface baseFace) {
        measureIcon(spec, tile, iconBounds);
        float ux = tile.width() / spec.gx;
        float uy = tile.height() / spec.gy;
        float minor = Math.min(tile.width(), tile.height());
        float lx = tile.left + ux * (spec.labelX + spec.labelFineX / 100f);
        float ly = tile.top + uy * (spec.labelY + spec.labelFineY / 100f);
        textPaint.setTypeface(typefaceFor(baseFace, spec.labelWeight));
        textPaint.setTextSize(Math.max(1f, minor * spec.labelSize / 100f));
        float ascent = textPaint.ascent();
        float descent = textPaint.descent();
        float charH = Math.max(1f, descent - ascent);
        float stepY = charH * (spec.labelLeading / 100f);

        lineCount = 0;
        vertCount = 0;
        vertEllipsis = false;

        if (label == null || (label.length() == 0)) {
            labelBounds.set(lx - charH * 0.5f, ly - charH * 0.5f, lx + charH * 0.5f, ly + charH * 0.5f);
            return;
        }

        if (spec.labelDir == 1) {
            // Vertical column of code points.
            float maxH = Math.max(charH, Compat.clamp(spec.labelWidth, 1, spec.gy) * uy);
            int totalChars = label.codePointCount(0, label.length());
            int fit = Math.max(1, (int) ((maxH - charH) / Math.max(1f, stepY)) + 1);
            vertCount = Math.min(totalChars, fit);
            vertEllipsis = vertCount < totalChars;
            float maxW = textPaint.measureText(ELLIPSIS);
            int idx = 0;
            for (int i = 0; i < vertCount; i++) {
                int end = idx + Character.charCount(label.codePointAt(idx));
                float cw = textPaint.measureText(label, idx, end);
                if (cw > maxW) maxW = cw;
                idx = end;
            }
            float totalH = charH + (vertCount - 1) * stepY;
            float left;
            if (spec.labelAlign == 0) left = lx;
            else if (spec.labelAlign == 2) left = lx - maxW;
            else left = lx - maxW * 0.5f;
            labelBounds.set(left, ly - totalH * 0.5f, left + maxW, ly + totalH * 0.5f);
            return;
        }

        // Horizontal (1..6 wrapped lines with ellipsis on last line if overflowing).
        float maxW = Math.max(charH, Compat.clamp(spec.labelWidth, 1, spec.gx) * ux);
        float ellW = textPaint.measureText(ELLIPSIS);
        int maxLines = Compat.clamp(spec.labelMaxLines, 1, 6);
        int pos = 0;
        float widest = 0f;
        int len = label.length();
        while (pos < len && lineCount < maxLines) {
            while (pos < len && label.charAt(pos) == ' ' && lineCount > 0) pos++;
            if (pos >= len) break;
            boolean isLast = (lineCount == maxLines - 1);
            int taken = Math.max(1, textPaint.breakText(label, pos, len, true, maxW, null));
            int end = Math.min(pos + taken, len);
            if (end < len && end > pos && Character.isHighSurrogate(label.charAt(end - 1))) end--;
            boolean ell = false;
            if (isLast && end < len) {
                float room = Math.max(0f, maxW - ellW);
                int shrunk = textPaint.breakText(label, pos, len, true, room, null);
                end = Math.min(pos + shrunk, len);
                if (end > pos && Character.isHighSurrogate(label.charAt(end - 1))) end--;
                ell = true;
            }
            lineStarts[lineCount] = pos;
            lineEnds[lineCount] = end;
            lineEllipsis[lineCount] = ell;
            float lw = textPaint.measureText(label, pos, end) + (ell ? ellW : 0f);
            if (lw > widest) widest = lw;
            lineCount++;
            pos = end;
        }
        if (lineCount == 0) widest = charH;
        float totalH = charH + (Math.max(1, lineCount) - 1) * stepY;
        float left;
        if (spec.labelAlign == 0) left = lx;
        else if (spec.labelAlign == 2) left = lx - widest;
        else left = lx - widest * 0.5f;
        labelBounds.set(left, ly - totalH * 0.5f, left + widest, ly + totalH * 0.5f);
    }

    /** Render icon and label directly onto c with default visuals=null, tileIconAlpha=1f. */
    public void draw(
        Canvas c,
        RectTileSpec spec,
        RectF tile,
        Bitmap icon,
        String label,
        int ink,
        Typeface baseFace,
        boolean showLabel
    ) {
        draw(c, spec, tile, icon, label, ink, baseFace, showLabel, null, 1f);
    }

    /** Render icon and label directly onto c with zero allocations. */
    public void draw(
        Canvas c,
        RectTileSpec spec,
        RectF tile,
        Bitmap icon,
        String label,
        int ink,
        Typeface baseFace,
        boolean showLabel,
        Visuals visuals,
        float tileIconAlpha
    ) {
        measure(spec, tile, label, baseFace);

        // 1. Icon
        float combinedIconAlpha = (spec.iconOpacity / 100f) * Compat.clamp(tileIconAlpha, 0f, 1f);
        if (spec.iconVisible && icon != null && !icon.isRecycled() && combinedIconAlpha > 0.005f) {
            if (combinedIconAlpha >= 0.995f) {
                if (visuals != null) visuals.drawIconShadow(c, icon, iconBounds);
                bitmapPaint.setAlpha(255);
                c.drawBitmap(icon, null, iconBounds, bitmapPaint);
            } else {
                float pad = Math.max(iconBounds.width(), iconBounds.height()) * 0.25f;
                int alphaByte = Compat.clamp(Math.round(combinedIconAlpha * 255f), 0, 255);
                int layer = Compat.saveLayerAlpha(
                    c, layerTmp,
                    iconBounds.left - pad, iconBounds.top - pad,
                    iconBounds.right + pad, iconBounds.bottom + pad,
                    alphaByte
                );
                if (visuals != null) visuals.drawIconShadow(c, icon, iconBounds);
                bitmapPaint.setAlpha(255);
                c.drawBitmap(icon, null, iconBounds, bitmapPaint);
                c.restoreToCount(layer);
            }
        }

        // 2. Label
        if (!showLabel || !spec.labelVisible || label == null || (label.length() == 0) || spec.labelOpacity <= 0) {
            return;
        }
        textPaint.setColor(ink);
        textPaint.setAlpha(Compat.clamp(spec.labelOpacity * 255 / 100, 0, 255));
        float ascent = textPaint.ascent();
        float descent = textPaint.descent();
        float charH = Math.max(1f, descent - ascent);
        float stepY = charH * (spec.labelLeading / 100f);

        if (spec.labelDir == 1) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            float cx = labelBounds.centerX();
            float y = labelBounds.top - ascent;
            int idx = 0;
            for (int i = 0; i < vertCount; i++) {
                int end = idx + Character.charCount(label.codePointAt(idx));
                if (i == vertCount - 1 && vertEllipsis) {
                    c.drawText(ELLIPSIS, cx, y, textPaint);
                } else {
                    c.drawText(label, idx, end, cx, y, textPaint);
                }
                idx = end;
                y += stepY;
            }
            return;
        }

        Paint.Align align;
        if (spec.labelAlign == 0) align = Paint.Align.LEFT;
        else if (spec.labelAlign == 2) align = Paint.Align.RIGHT;
        else align = Paint.Align.CENTER;
        textPaint.setTextAlign(align);

        float ux = tile.width() / spec.gx;
        float anchorX = tile.left + ux * (spec.labelX + spec.labelFineX / 100f);
        float y = labelBounds.top - ascent;
        for (int i = 0; i < lineCount; i++) {
            int s = lineStarts[i];
            int e = lineEnds[i];
            if (!lineEllipsis[i]) {
                c.drawText(label, s, e, anchorX, y, textPaint);
            } else {
                float mainW = textPaint.measureText(label, s, e);
                float ellW = textPaint.measureText(ELLIPSIS);
                float totalW = mainW + ellW;
                float startX;
                if (spec.labelAlign == 0) startX = anchorX;
                else if (spec.labelAlign == 2) startX = anchorX - totalW;
                else startX = anchorX - totalW * 0.5f;
                textPaint.setTextAlign(Paint.Align.LEFT);
                if (e > s) c.drawText(label, s, e, startX, y, textPaint);
                c.drawText(ELLIPSIS, startX + mainW, y, textPaint);
                textPaint.setTextAlign(align);
            }
            y += stepY;
        }
    }
}
