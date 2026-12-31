package zes.grh.core;

/**
 * Pure decision for the HOME-intent "no-op return" fast path.
 *
 * <p>When the launcher is already the settled root &mdash; no lock screen, no drawer, no
 * settings panel, no tile-selection/edit state, at the home origin and with no transition
 * running &mdash; a HOME intent (Kyocera END key, hardware HOME, or launcher re-entry) only
 * re-arms the key state machine. Skipping the full reset (panel close, board.first(),
 * prepare(), ensureDesktopVisible(), invalidate) avoids a visible wallpaper/tile flash.</p>
 *
 * <p>This class has no Android imports so the decision can be unit-tested on a plain JVM.</p>
 */
public final class HomeReturnPolicy {
    private HomeReturnPolicy() {}

    /**
     * @param locked          a keypad lock screen is showing
     * @param drawerOpen      either drawer (Legacy swipe drawer or Garaho drawer) is attached
     * @param panelOpen       a settings Panel dialog is open
     * @param selectionState  tile focus / edit / move / resize is active
     * @param atHomeOrigin    the board is exactly at its home offset (no scroll/animation)
     * @param returning       a return transition is in flight
     * @param transitioning   any open/close transition is in flight
     * @param livePreview     the live preview overlay is active
     * @return true when a HOME intent may be consumed without resetting the desktop
     */
    public static boolean canSkipReset(boolean locked, boolean drawerOpen, boolean panelOpen,
                                       boolean selectionState, boolean atHomeOrigin,
                                       boolean returning, boolean transitioning,
                                       boolean livePreview) {
        return !locked && !drawerOpen && !panelOpen && !selectionState && atHomeOrigin
                && !returning && !transitioning && !livePreview;
    }
}
