package zes.grh.compat;

import android.graphics.Bitmap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Unified byte-bounded Bitmap cache (Tier 1 Legacy4: LruCache; Tier 2/3 Legacy2/1:
 * synchronized access-ordered LinkedHashMap). This Legacy2 implementation avoids
 * android.util.LruCache (API 12) entirely: the eldest entry is dropped until the byte budget is
 * respected, and get() refreshes recency just like LruCache does.
 */
public final class BitmapCache {
    private final LinkedHashMap<String, Bitmap> cache;
    private final int maxBytes;
    private long bytes = 0L;

    public BitmapCache(int maxBytes) {
        int cap = maxBytes < 512 * 1024 ? 512 * 1024 : maxBytes;
        this.maxBytes = cap;
        this.cache = new LinkedHashMap<String, Bitmap>(16, 0.75f, true);
    }

    public static int bitmapBytes(Bitmap b) {
        if (b == null || b.isRecycled()) return 1;
        return Math.max(1, b.getRowBytes() * b.getHeight());
    }

    public synchronized Bitmap get(String key) {
        if (key == null) return null;
        Bitmap b = cache.get(key);
        if (b != null && b.isRecycled()) {
            removeInternal(key);
            return null;
        }
        return b;
    }

    public synchronized void put(String key, Bitmap bmp) {
        if (key == null || bmp == null || bmp.isRecycled()) return;
        int size = bitmapBytes(bmp);
        if (size > maxBytes) {
            removeInternal(key);
            return;
        }
        removeInternal(key);
        trimTo(maxBytes - size);
        try {
            cache.put(key, bmp);
            bytes += size;
        } catch (OutOfMemoryError oom) {
            // A full cache must never take the launcher down: drop everything and move on.
            cache.clear();
            bytes = 0L;
        }
    }

    public synchronized void evictAll() {
        cache.clear();
        bytes = 0L;
    }

    private void removeInternal(String key) {
        Bitmap old = cache.remove(key);
        if (old != null) bytes -= bitmapBytes(old);
    }

    private void trimTo(long budget) {
        Iterator<Map.Entry<String, Bitmap>> it = cache.entrySet().iterator();
        while (bytes > budget && it.hasNext()) {
            Map.Entry<String, Bitmap> eldest = it.next();
            bytes -= bitmapBytes(eldest.getValue());
            it.remove();
        }
        if (bytes < 0L) bytes = 0L;
    }
}
