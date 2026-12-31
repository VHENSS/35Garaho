package zes.grh.core.grid;

public final class Span {
    public final Tile tile;
    public final int w;
    public final int h;
    public int x;
    public int y;

    public Span(Tile tile, int w, int h, int x, int y) {
        this.tile = tile;
        this.w = w;
        this.h = h;
        this.x = x;
        this.y = y;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Span)) return false;
        Span other = (Span) o;
        return w == other.w && h == other.h && x == other.x && y == other.y
                && (tile == null ? other.tile == null : tile.equals(other.tile));
    }

    @Override
    public int hashCode() {
        int result = tile != null ? tile.hashCode() : 0;
        result = 31 * result + w;
        result = 31 * result + h;
        result = 31 * result + x;
        result = 31 * result + y;
        return result;
    }

    @Override
    public String toString() {
        return "Span(tile=" + tile + ", w=" + w + ", h=" + h + ", x=" + x + ", y=" + y + ")";
    }
}
