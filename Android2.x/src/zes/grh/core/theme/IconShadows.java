package zes.grh.core.theme;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.WeakHashMap;
import java.util.concurrent.Semaphore;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.Compat;

/**
 * Soft drop shadow for app icons, cached as a low-resolution alpha silhouette and
 * rasterised on a worker. All settings reuse the same 0-200% intensity, 0-24dp
 * distance, 0-36dp softness and 0-360 deg lighting angle ranges as the tile shadow.
 */
public final class IconShadows {
    private static final class Slot {
        final int generation;
        boolean failed = false;
        Bitmap bitmap = null;
        float pad = 0f;

        Slot(int generation) {
            this.generation = generation;
        }
    }

    private static final class BuiltShadow {
        final Bitmap bitmap;
        final float pad;

        BuiltShadow(Bitmap bitmap, float pad) {
            this.bitmap = bitmap;
            this.pad = pad;
        }
    }

    private final Runnable onReady;
    // Weak keys let evicted icon bitmaps release their shadow frames as well.
    private final WeakHashMap<Bitmap, SparseArray<Slot>> cache = new WeakHashMap<Bitmap, SparseArray<Slot>>();
    private final Bitmap[] icons = new Bitmap[256];
    private final int[] sizes = new int[256];
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Semaphore gate = new Semaphore(2);
    private final ArrayList<AsyncPool.Task> activeTasks = new ArrayList<AsyncPool.Task>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF drawBounds = new RectF();

    private int count = 0;
    private int generation = 0;
    private boolean enabled = true;
    private int intensity = 100;
    private float offset = 0f;
    private float soft = 0f;
    private int angle = 315;
    private volatile boolean destroyed = false;

    private final Runnable drain = new Runnable() {
        @Override
        public void run() {
            int n = count;
            count = 0;
            for (int i = 0; i < n; i++) {
                Bitmap image = icons[i];
                icons[i] = null;
                if (image != null && enabled && !destroyed && !image.isRecycled()) {
                    request(image, sizes[i]);
                }
            }
        }
    };

    public IconShadows(Runnable onReady) {
        this.onReady = onReady;
    }

    public void configure(boolean enabled, int intensity, float offset, float soft, int angle) {
        int clampedIntensity = Compat.clamp(intensity, 0, 200);
        float clampedOffset = Math.max(0f, offset);
        float clampedSoft = Math.max(0f, soft);
        if (this.enabled == enabled
                && this.intensity == clampedIntensity
                && this.offset == clampedOffset
                && this.soft == clampedSoft
                && this.angle == angle) {
            return;
        }
        this.enabled = enabled;
        this.intensity = clampedIntensity;
        this.offset = clampedOffset;
        this.soft = clampedSoft;
        this.angle = angle;
        generation++;
        cancelPending();
        cache.clear();
    }

    public void clear() {
        handler.removeCallbacks(drain);
        Arrays.fill(icons, null);
        count = 0;
        generation++;
        cancelPending();
        cache.clear();
    }

    public void destroy() {
        destroyed = true;
        clear();
    }

    private void cancelPending() {
        for (int i = 0; i < activeTasks.size(); i++) {
            activeTasks.get(i).cancel();
        }
        activeTasks.clear();
    }

    /** Called from the draw pass. Zero allocations; queues IO build on cache miss. */
    public void draw(Canvas c, Bitmap icon, RectF bounds) {
        if (!enabled || intensity <= 0 || icon == null || icon.isRecycled()
                || bounds.width() <= 1f || bounds.height() <= 1f) {
            return;
        }
        int side = Math.max(1, Math.round(bounds.width()));
        SparseArray<Slot> slots = cache.get(icon);
        Slot slot = (slots != null) ? slots.get(side) : null;
        if (slot == null) {
            if (count < icons.length) {
                icons[count] = icon;
                sizes[count++] = side;
                if (count == 1) handler.post(drain);
            }
            return;
        }
        if (slot.failed || slot.bitmap == null || slot.bitmap.isRecycled() || slot.generation != generation) {
            return;
        }
        float p = slot.pad;
        drawBounds.set(bounds.left - p, bounds.top - p, bounds.right + p, bounds.bottom + p);
        c.drawBitmap(slot.bitmap, null, drawBounds, paint);
    }

    private void request(final Bitmap icon, final int side) {
        SparseArray<Slot> slots = cache.get(icon);
        if (slots == null) {
            slots = new SparseArray<Slot>(2);
            cache.put(icon, slots);
        }
        if (slots.get(side) != null) return;
        if (destroyed) return;

        // Preserve a bounded set of sampled sizes when the user resizes a tile.
        if (slots.size() >= 4) slots.remove(slots.keyAt(0));
        final Slot created = new Slot(generation);
        slots.put(side, created);

        final int optIntensity = intensity;
        final int optAngle = angle;
        final float optOffset = offset;
        final float optSoft = soft;
        final int gen = generation;

        final AsyncPool.Task[] ref = new AsyncPool.Task[1];
        AsyncPool.Task task = AsyncPool.ioToMainLimited(
                gate,
                new AsyncPool.Producer<BuiltShadow>() {
                    @Override
                    public BuiltShadow run() {
                        return build(icon, side, optIntensity, optOffset, optSoft, optAngle);
                    }
                },
                new AsyncPool.Consumer<BuiltShadow>() {
                    @Override
                    public void accept(BuiltShadow result) {
                        if (ref[0] != null) activeTasks.remove(ref[0]);
                        if (destroyed || generation != gen || created.generation != gen) {
                            if (result != null && result.bitmap != null && !result.bitmap.isRecycled()) {
                                result.bitmap.recycle();
                            }
                            return;
                        }
                        if (result == null) {
                            created.failed = true;
                            return;
                        }
                        created.bitmap = result.bitmap;
                        created.pad = result.pad;
                        if (onReady != null) onReady.run();
                    }
                });
        ref[0] = task;
        activeTasks.add(task);
    }

    /**
     * The silhouette is built at no more than 128px for speed and memory. The cached
     * frame carries its blur margin; Slot.pad maps it back to the live icon size.
     */
    private static BuiltShadow build(Bitmap icon, int side, int intensity, float offset, float soft, int angle) {
        if (icon == null || icon.isRecycled() || side <= 1) return null;
        int maxWork = Compat.LOW_RAM ? 64 : 128;
        int workSide = Math.max(1, Math.min(side, maxWork));
        float scale = (float) workSide / (float) side;
        float workOffset = offset * scale;
        float workSoft = soft * scale;
        int margin = Compat.clamp((int) Math.ceil(workOffset + workSoft * 2.5f + 1f), 1, workSide * 2);
        int total = workSide + 2 * margin;
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(total, total, Bitmap.Config.ARGB_8888);
            double radians = Math.toRadians((double) angle);
            float dx = (float) (-Math.sin(radians) * workOffset);
            float dy = (float) (Math.cos(radians) * workOffset);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            Rect source = new Rect(0, 0, icon.getWidth(), icon.getHeight());
            RectF target = new RectF(margin + dx, margin + dy, margin + dx + workSide, margin + dy + workSide);
            p.setAlpha(255);
            new Canvas(bitmap).drawBitmap(icon, source, target, p);

            int[] pixels = new int[total * total];
            bitmap.getPixels(pixels, 0, total, 0, 0, total, total);
            for (int i = 0; i < pixels.length; i++) {
                int a = (pixels[i] >>> 24) & 255;
                pixels[i] = (0xFF << 24) | (a << 16) | (a << 8) | a;
            }
            int radius = Compat.clamp(Math.round(workSoft), 0, Math.min(128, margin));
            FastBlur.apply(pixels, total, total, radius);
            for (int i = 0; i < pixels.length; i++) {
                int a = (((pixels[i] >>> 16) & 255) * intensity) / 100;
                if (a > 255) a = 255;
                pixels[i] = a << 24;
            }
            bitmap.setPixels(pixels, 0, total, 0, 0, total, total);
            return new BuiltShadow(bitmap, margin / scale);
        } catch (OutOfMemoryError e) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            return null;
        } catch (Throwable t) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            return null;
        }
    }
}
