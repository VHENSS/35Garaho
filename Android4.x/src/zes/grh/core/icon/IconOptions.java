package zes.grh.core.icon;

import android.content.SharedPreferences;
import zes.grh.compat.Compat;

public final class IconOptions {
    public final String pack;
    public final boolean uniform;
    public final int shape;
    public final int corner;
    public final int zoom;
    public final boolean adapt;

    public IconOptions(String pack, boolean uniform, int shape, int corner, int zoom, boolean adapt) {
        this.pack = pack != null ? pack : "";
        this.uniform = uniform;
        this.shape = shape;
        this.corner = corner;
        this.zoom = zoom;
        this.adapt = adapt;
    }

    public static IconOptions read(SharedPreferences p) {
        String pack = p.getString("visual.pack", "");
        if (pack == null) pack = "";
        return new IconOptions(
                pack,
                p.getBoolean("visual.uniform", false),
                Compat.clamp(p.getInt("visual.shape", 0), 0, 4),
                Compat.clamp(p.getInt("visual.corner", 24), 0, 50),
                Compat.clamp(p.getInt("visual.zoom", 100), 50, 140),
                p.getBoolean("visual.tint", false)
        );
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof IconOptions)) return false;
        IconOptions other = (IconOptions) o;
        return uniform == other.uniform && shape == other.shape && corner == other.corner
                && zoom == other.zoom && adapt == other.adapt && pack.equals(other.pack);
    }

    @Override
    public int hashCode() {
        int result = pack.hashCode();
        result = 31 * result + (uniform ? 1 : 0);
        result = 31 * result + shape;
        result = 31 * result + corner;
        result = 31 * result + zoom;
        result = 31 * result + (adapt ? 1 : 0);
        return result;
    }

    @Override
    public String toString() {
        return "IconOptions(pack=" + pack + ", uniform=" + uniform + ", shape=" + shape
                + ", corner=" + corner + ", zoom=" + zoom + ", adapt=" + adapt + ")";
    }
}
