package zes.grh.core.grid;

import zes.grh.compat.Compat;

/**
 * Duration policy for edit transitions. The user's motion duration (MotionSpec) sets the
 * pace; live drag / resize previews get a shorter cap so tiles do not trail the finger,
 * while the post-drop settle may use the full duration (bounded for sanity).
 */
public final class EditTiming {
    public static final int FALLBACK = 350;
    public static final int PREVIEW_MIN = 80;
    public static final int PREVIEW_MAX = 190;
    public static final int TARGET_MIN = 80;
    public static final int TARGET_MAX = 150;
    public static final int SETTLE_MIN = 160;
    public static final int SETTLE_MAX = 480;

    private EditTiming() {}

    public static int base(int value) {
        return Compat.clamp(value, 120, 800);
    }

    public static int preview(int value) {
        return Compat.clamp(Math.round(base(value) * 0.55f), PREVIEW_MIN, PREVIEW_MAX);
    }

    public static int target(int value) {
        return Compat.clamp(Math.round(base(value) * 0.40f), TARGET_MIN, TARGET_MAX);
    }

    public static int settle(int value) {
        return Compat.clamp(base(value), SETTLE_MIN, SETTLE_MAX);
    }
}
