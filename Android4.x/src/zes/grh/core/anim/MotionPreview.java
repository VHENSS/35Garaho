package zes.grh.core.anim;

/** Resolves which preview animation should run when one or more animation switches are off. */
public final class MotionPreview {
    public static final int OPEN = 0;
    public static final int CLOSE = 1;
    public static final int UNLOCK = 2;
    public static final int NONE = -1;

    private MotionPreview() {}

    private static boolean available(int mode, boolean open, boolean close, boolean unlock) {
        if (mode == OPEN) return open;
        if (mode == CLOSE) return close;
        if (mode == UNLOCK) return unlock;
        return false;
    }

    public static int resolve(int preferred, boolean open, boolean close, boolean unlock) {
        if (available(preferred, open, close, unlock)) return preferred;
        if (open) return OPEN;
        if (close) return CLOSE;
        if (unlock) return UNLOCK;
        return NONE;
    }
}
