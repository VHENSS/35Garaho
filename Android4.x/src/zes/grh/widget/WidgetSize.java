package zes.grh.widget;

/** The three tile sizes shared by the weather and alarm widgets. */
public enum WidgetSize {
    X2X2("2x2", 2, 2),
    X4X2("4x2", 4, 2),
    X4X4("4x4", 4, 4);

    public final String key;
    public final int cols;
    public final int rows;

    WidgetSize(String key, int cols, int rows) {
        this.key = key;
        this.cols = cols;
        this.rows = rows;
    }

    public static WidgetSize of(int cols, int rows) {
        if (rows >= 4) return X4X4;
        if (cols >= 4) return X4X2;
        return X2X2;
    }
}
