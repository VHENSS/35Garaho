package zes.grh.widget.controls;

/**
 * Android-free geometry and hit testing for the music tile.
 * 1:1 pure-Java port of MusicLayout.kt.
 */
public final class MusicLayout {
    /** Legacy single music-layout preference. Read as a fallback for both sizes. */
    public static final String MUSIC_LAYOUT_KEY = "controls.musicLayout";

    /** Per-size layout preferences: 0 = Classic, 1 = Split (default Classic). */
    public static final String MUSIC_LAYOUT_4X2_KEY = "controls.musicLayout.4x2";
    public static final String MUSIC_LAYOUT_4X4_KEY = "controls.musicLayout.4x4";

    public static final int CLASSIC = 0;
    public static final int SPLIT = 1;
    /** "Not stored for this size": fall back to the legacy MUSIC_LAYOUT_KEY. */
    public static final int UNSET = -1;

    /** hit() result for the cover/title area: open the player, or settings when unavailable. */
    public static final int OPEN = -1;
    public static final int PREVIOUS = 0;
    public static final int PLAY = 1;
    public static final int NEXT = 2;

    // Original stacked layout thresholds, kept exactly as they were.
    public static final float CLASSIC_4x2_OPEN_BELOW = 0.43f;
    public static final float CLASSIC_4x4_OPEN_BELOW = 0.763f;

    private MusicLayout() {}

    public static String musicLayoutKey(boolean expanded) {
        return expanded ? MUSIC_LAYOUT_4X4_KEY : MUSIC_LAYOUT_4X2_KEY;
    }

    public static int mode(int value) {
        return value == SPLIT ? SPLIT : CLASSIC;
    }

    public static int resolve(int stored, int legacy) {
        return mode(stored == UNSET ? legacy : stored);
    }

    public static int hit(float x, float y, boolean expanded, int layout) {
        if (mode(layout) == CLASSIC) {
            float open = expanded ? CLASSIC_4x4_OPEN_BELOW : CLASSIC_4x2_OPEN_BELOW;
            if (y < open) return OPEN;
            int idx = (int) (x * 3f);
            return idx < PREVIOUS ? PREVIOUS : (idx > NEXT ? NEXT : idx);
        }
        if (expanded) {
            if (x < Expanded.PANEL_LEFT || y < Expanded.CONTROL_TOP) return OPEN;
            return Expanded.keyAt(x);
        }
        if (x < Compact.CONTROL_LEFT) return OPEN;
        return Compact.keyAt(x);
    }

    /** Split 4x2: [small cover][title] | [previous · play/pause · next]. */
    public static final class Compact {
        public static final float PAD_LEFT = 0.045f;
        public static final float ART_WIDTH = 0.17f;
        public static final float ART_HEIGHT = 0.54f;
        public static final float GAP = 0.03f;
        public static final float CONTROL_LEFT = 0.655f;
        public static final float CONTROL_RIGHT = 0.955f;
        public static final float CONTROL_WIDTH = CONTROL_RIGHT - CONTROL_LEFT;
        public static final float TITLE_RIGHT = CONTROL_LEFT - GAP;
        public static final float TITLE_FONT_WIDTH = 0.05f;
        public static final float TITLE_FONT_HEIGHT = 0.115f;
        public static final float KEY_WIDTH = 0.085f;
        public static final float KEY_HEIGHT = 0.28f;

        private Compact() {}

        public static float artSide(float w, float h) { return Math.min(w * ART_WIDTH, h * ART_HEIGHT); }
        public static float artCx(float w, float h) { return w * PAD_LEFT + artSide(w, h) * 0.5f; }
        public static float titleLeft(float w, float h) { return w * PAD_LEFT + artSide(w, h) + w * GAP; }
        public static float titleWidth(float w, float h) { return Math.max(0f, w * TITLE_RIGHT - titleLeft(w, h)); }
        public static float titleSize(float w, float h) { return Math.min(w * TITLE_FONT_WIDTH, h * TITLE_FONT_HEIGHT); }
        public static float keySide(float w, float h) { return Math.min(w * KEY_WIDTH, h * KEY_HEIGHT); }
        public static float keyX(int index) { return CONTROL_LEFT + (index + 0.5f) / 3f * CONTROL_WIDTH; }
        public static int keyAt(float x) {
            if (x < (keyX(0) + keyX(1)) * 0.5f) return PREVIOUS;
            if (x < (keyX(1) + keyX(2)) * 0.5f) return PLAY;
            return NEXT;
        }
    }

    /** Split 4x4: [cover] | title above [previous · play/pause · next]. */
    public static final class Expanded {
        public static final float PAD = 0.05f;
        public static final float GAP = 0.03f;
        public static final float ART_HEIGHT = 0.58f;
        public static final float PANEL_LEFT = 0.52f;
        public static final float PANEL_RIGHT = 0.955f;
        public static final float PANEL_WIDTH = PANEL_RIGHT - PANEL_LEFT;
        public static final float TITLE_Y = 0.34f;
        public static final float CONTROL_Y = 0.68f;
        public static final float CONTROL_TOP = 0.56f;
        public static final float TITLE_FONT_WIDTH = 0.062f;
        public static final float TITLE_FONT_HEIGHT = 0.075f;
        public static final float KEY_PANEL_WIDTH = 0.25f;
        public static final float KEY_HEIGHT = 0.15f;

        private Expanded() {}

        public static float artSide(float w, float h) {
            return Math.min(w * (PANEL_LEFT - GAP - PAD), h * ART_HEIGHT);
        }
        public static float artCx(float w, float h) { return w * PAD + artSide(w, h) * 0.5f; }
        public static float titleSize(float w, float h) { return Math.min(w * TITLE_FONT_WIDTH, h * TITLE_FONT_HEIGHT); }
        public static float keySide(float w, float h) { return Math.min(w * PANEL_WIDTH * KEY_PANEL_WIDTH, h * KEY_HEIGHT); }
        public static float keyX(int index) { return PANEL_LEFT + (index + 0.5f) / 3f * PANEL_WIDTH; }
        public static int keyAt(float x) {
            if (x < (keyX(0) + keyX(1)) * 0.5f) return PREVIOUS;
            if (x < (keyX(1) + keyX(2)) * 0.5f) return PLAY;
            return NEXT;
        }
    }
}
