package zes.grh.core.grid;

import zes.grh.compat.Compat;

public final class Geometry {
    public final int width;
    public final int height;
    public final Layout layout;
    public final boolean stretch;
    public final float gx;
    public final float gy;
    public final float ux;
    public final float uy;
    public final float dx;
    public final float dy;
    public final float startX;
    public final float startY;
    public final int pages;
    public final int limit;

    public Geometry(int width, int height, Layout layout, boolean stretch,
                    float left, float top, float right, float bottom, float gapX, float gapY) {
        this.width = width;
        this.height = height;
        this.layout = layout;
        this.stretch = stretch;
        float aw = Math.max(1f, width - left - right);
        float ah = Math.max(1f, height - top - bottom);
        this.gx = Math.min(gapX, aw / layout.cols * 0.85f);
        this.gy = Math.min(gapY, ah / layout.rows * 0.85f);
        float cw = (aw - (layout.cols - 1) * gx) / layout.cols;
        float ch = (ah - (layout.rows - 1) * gy) / layout.rows;
        // Non-stretch cells are square and must fit BOTH directions. Using only the row
        // height (`ch`) let 3 columns become wider than the board on tall/narrow screens
        // (e.g. default 3x4 on a 480px-wide phone), clipping the right column.
        this.ux = stretch ? cw : Math.min(cw, ch);
        this.uy = stretch ? ch : ux;
        this.dx = ux + gx;
        this.dy = uy + gy;
        this.startX = left + ((layout.paged || layout.infinite) ? (aw - layout.cols * dx + gx) * 0.5f : 0f);
        this.startY = top + (ah - layout.rows * dy + gy) * 0.5f;
        int end = layout.end();
        this.pages = Math.max(1, (end + layout.cols - 1) / layout.cols);
        this.limit = layout.paged
                ? (pages - 1) * width
                : Math.max(0, (int) Math.ceil(startX + end * dx - gx + right - width));
    }

    public float x(int col) {
        if (layout.paged) {
            return (col / layout.cols) * width + startX + (col % layout.cols) * dx;
        }
        return startX + col * dx;
    }

    public int col(float x) {
        if (layout.paged) {
            return (int) Math.floor(x / width) * layout.cols
                    + Compat.clamp(Math.round((x % width - startX) / dx), 0, layout.cols - 1);
        }
        return Math.round((x - startX) / dx);
    }
}
