package zes.grh.core.keypad;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure-Java API 4+ Anti-Bleedthrough Hardware Key State Machine.
 * Guarantees:
 * 1. Debounce (down-down & release-down).
 * 2. One press -> at most one outcome (long-press suppresses matching ACTION_UP).
 * 3. barrier() invalidates every currently held key across screen/dialog/resume transitions.
 * 4. Accelerating D-pad repeat & Two-Layer * / # shortcut groups.
 */
public final class HardwareKeyController {

    public interface Listener {
        boolean onRepeatStep(GarahoKey key, int repeatCount);
        boolean onShortPress(GarahoKey key);
        boolean onLongPress(GarahoKey key);
        void onTwoLayerChanged(int group);
        boolean onTwoLayerDigit(int group, int digit);
    }

    private static final class KeyState {
        final GarahoKey logical;
        boolean isDown;
        boolean longFired;
        boolean invalidated;
        int repeatCount;
        Runnable longTask;
        Runnable repeatTask;
        KeyState(GarahoKey l) { this.logical = l; }
    }

    public final GarahoKey.KeyConfig config;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Integer, KeyState> states = new HashMap<Integer, KeyState>();
    private final Map<Integer, Long> lastDownAt = new HashMap<Integer, Long>();
    private final Map<Integer, Long> lastUpAt = new HashMap<Integer, Long>();

    public Listener listener;
    public boolean twoLayerEnabled = false;
    private int twoLayerGroup = 0;
    private Runnable twoLayerTimeout;

    public HardwareKeyController(GarahoKey.KeyConfig config) {
        this.config = config;
    }

    public int getTwoLayerGroup() { return twoLayerGroup; }

    public void barrier() {
        for (KeyState st : states.values()) {
            cancelTimers(st);
            if (st.isDown) st.invalidated = true;
        }
        clearTwoLayer();
    }

    public void clearTwoLayer() {
        if (twoLayerTimeout != null) {
            handler.removeCallbacks(twoLayerTimeout);
            twoLayerTimeout = null;
        }
        if (twoLayerGroup != 0) {
            twoLayerGroup = 0;
            if (listener != null) listener.onTwoLayerChanged(0);
        }
    }

    private void enterTwoLayer(int group) {
        twoLayerGroup = group;
        if (twoLayerTimeout != null) handler.removeCallbacks(twoLayerTimeout);
        twoLayerTimeout = new Runnable() {
            @Override public void run() { clearTwoLayer(); }
        };
        handler.postDelayed(twoLayerTimeout, config.twoLayerTimeoutMs);
        if (listener != null) listener.onTwoLayerChanged(group);
    }

    private void cancelTimers(KeyState st) {
        if (st.longTask != null) { handler.removeCallbacks(st.longTask); st.longTask = null; }
        if (st.repeatTask != null) { handler.removeCallbacks(st.repeatTask); st.repeatTask = null; }
    }

    public boolean dispatch(KeyEvent event) {
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false;
        int kc = event.getKeyCode();
        int sc = event.getScanCode();
        GarahoKey key = config.resolveKey(kc, sc);
        if (key == GarahoKey.UNKNOWN) return false;

        long now = SystemClock.uptimeMillis();
        Integer id = Integer.valueOf(kc > 0 ? kc : -sc);

        if (action == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                KeyState cur = states.get(id);
                return cur != null && cur.isDown;
            }
            Long prevDown = lastDownAt.get(id);
            Long prevUp = lastUpAt.get(id);
            if (config.debounceMs > 0) {
                if (prevDown != null && (now - prevDown.longValue()) < config.debounceMs) return true;
                if (prevUp != null && (now - prevUp.longValue()) < config.debounceMs) return true;
            }
            lastDownAt.put(id, Long.valueOf(now));

            // Intercept active Two-Layer group (* or #)
            if (twoLayerGroup != 0) {
                if (key.isDigit()) {
                    int grp = twoLayerGroup;
                    clearTwoLayer();
                    KeyState block = new KeyState(key);
                    block.isDown = true; block.invalidated = true;
                    states.put(id, block);
                    return listener != null && listener.onTwoLayerDigit(grp, key.digitValue());
                } else {
                    clearTwoLayer();
                    if (key == GarahoKey.BACK) {
                        KeyState block = new KeyState(key);
                        block.isDown = true; block.invalidated = true;
                        states.put(id, block);
                        return true;
                    }
                }
            }

            final KeyState st = new KeyState(key);
            st.isDown = true;
            states.put(id, st);

            if (key.isDpad()) {
                if (listener != null) listener.onRepeatStep(key, 0);
                scheduleRepeat(st);
                return true;
            }

            final GarahoKey logicalKey = key;
            st.longTask = new Runnable() {
                @Override public void run() {
                    st.longTask = null;
                    if (!st.isDown || st.invalidated || st.longFired) return;
                    if (twoLayerEnabled && (logicalKey == GarahoKey.STAR || logicalKey == GarahoKey.POUND)) {
                        st.longFired = true;
                        enterTwoLayer(logicalKey == GarahoKey.STAR ? 1 : 2);
                        return;
                    }
                    if (listener != null && listener.onLongPress(logicalKey)) {
                        st.longFired = true;
                    }
                }
            };
            handler.postDelayed(st.longTask, config.longPressMs);
            return true;
        }

        // ACTION_UP
        lastUpAt.put(id, Long.valueOf(now));
        KeyState st = states.get(id);
        if (st == null || !st.isDown) return true; // Anti-bleedthrough: orphan UP suppressed
        cancelTimers(st);
        st.isDown = false;
        if (st.invalidated || st.longFired) return true;
        if (key.isDpad()) return true;
        return listener != null && listener.onShortPress(key);
    }

    private void scheduleRepeat(final KeyState st) {
        long delay = st.repeatCount == 0
            ? config.repeatInitialMs
            : (config.repeatAccel ? Math.max(45, config.repeatIntervalMs - st.repeatCount * 6) : config.repeatIntervalMs);
        st.repeatTask = new Runnable() {
            @Override public void run() {
                st.repeatTask = null;
                if (!st.isDown || st.invalidated) return;
                st.repeatCount++;
                if (listener != null) listener.onRepeatStep(st.logical, st.repeatCount);
                scheduleRepeat(st);
            }
        };
        handler.postDelayed(st.repeatTask, delay);
    }
}
