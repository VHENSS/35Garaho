package zes.grh.core.icon;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.Semaphore;
import zes.grh.compat.AsyncPool;
import zes.grh.compat.BitmapCache;
import zes.grh.compat.Compat;

public final class IconStore {
    public interface StreamOpener {
        InputStream open() throws Exception;
    }

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final ComponentName GEAR = new ComponentName("zes.grh.glyph", "settings");
    private static final ComponentName DRAWER = new ComponentName("zes.grh.glyph", "drawer");

    public static String keyId(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            char[] out = new char[digest.length * 2];
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 255;
                out[i * 2] = HEX[v >>> 4];
                out[i * 2 + 1] = HEX[v & 15];
            }
            return new String(out);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static void writeBitmap(File file, Bitmap image) {
        if (image == null) throw new IllegalArgumentException("Null bitmap");
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tmp = new File(parent, file.getName() + ".tmp");
        FileOutputStream output = null;
        try {
            output = new FileOutputStream(tmp);
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                throw new IllegalStateException("PNG compression failed");
            }
            output.flush();
            try { output.getFD().sync(); } catch (Throwable ignored) {}
            output.close();
            output = null;
            if (!tmp.renameTo(file)) {
                file.delete();
                if (!tmp.renameTo(file)) {
                    throw new IOException("Unable to commit bitmap file: " + file.getPath());
                }
            }
        } catch (Throwable ex) {
            closeQuietly(output);
            tmp.delete();
            if (ex instanceof RuntimeException) throw (RuntimeException) ex;
            throw new RuntimeException(ex);
        }
    }

    /** Two passes keep the full resolution source out of the Java heap. */
    public static Bitmap sampled(int maxSide, StreamOpener opener) {
        if (opener == null) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        opts.inSampleSize = 1;
        InputStream in = null;
        try {
            in = opener.open();
            if (in != null) BitmapFactory.decodeStream(in, null, opts);
        } catch (Throwable t) {
            return null;
        } finally {
            closeQuietly(in);
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
        int side = Math.max(opts.outWidth, opts.outHeight);
        int cap = Math.max(1, maxSide);
        while (side / opts.inSampleSize > cap) opts.inSampleSize *= 2;
        opts.inJustDecodeBounds = false;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        for (int attempt = 0; attempt < 2; attempt++) {
            in = null;
            try {
                in = opener.open();
                if (in == null) return null;
                return BitmapFactory.decodeStream(in, null, opts);
            } catch (OutOfMemoryError oom) {
                opts.inSampleSize *= 2;
            } catch (Throwable t) {
                return null;
            } finally {
                closeQuietly(in);
            }
        }
        return null;
    }

    public static Bitmap sampled(int maxSide, final File file) {
        if (file == null) return null;
        return sampled(maxSide, new StreamOpener() {
            @Override
            public InputStream open() throws Exception {
                return new FileInputStream(file);
            }
        });
    }

    public static Bitmap sampled(int maxSide, final ContentResolver resolver, final Uri uri) {
        if (resolver == null || uri == null) return null;
        return sampled(maxSide, new StreamOpener() {
            @Override
            public InputStream open() throws Exception {
                return resolver.openInputStream(uri);
            }
        });
    }

    private static void closeQuietly(Closeable c) {
        if (c != null) {
            try { c.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean isBlank(String s) {
        return s == null || (s.trim().length() == 0);
    }

    private static final class LazyPack {
        private final Context context;
        private final String pkg;
        private boolean initialized;
        private IconPack value;

        LazyPack(Context context, String pkg) {
            this.context = context;
            this.pkg = pkg;
        }

        synchronized IconPack get() {
            if (!initialized) {
                initialized = true;
                value = IconPack.open(context, pkg);
            }
            return value;
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final int bytes;
    private final int side;
    private final BitmapCache cache;
    private final HashSet<ComponentName> failed = new HashSet<ComponentName>();
    private final HashMap<ComponentName, AsyncPool.Task> pending = new HashMap<ComponentName, AsyncPool.Task>();
    private final Semaphore gate = new Semaphore(2);
    private volatile IconOptions options;
    // Lazy is shared only within the current generation. Its first evaluation is on IO,
    // never in get() or clear(), even when two icon requests arrive together.
    private volatile LazyPack pack;
    private int sweepCount = 0;
    private File dir;
    private int generation = 0;
    private volatile boolean destroyed = false;

    private final ComponentName[] requests = new ComponentName[256];
    private int queued = 0;
    private final Runnable drain = new Runnable() {
        @Override
        public void run() {
            int count = queued;
            queued = 0;
            for (int i = 0; i < count; i++) {
                ComponentName item = requests[i];
                requests[i] = null;
                if (item != null && !destroyed && !pending.containsKey(item)
                        && !failed.contains(item) && cache.get(item.flattenToString()) == null) {
                    startLoad(item);
                }
            }
        }
    };

    public IconStore(Context context, SharedPreferences prefs, Runnable changed) {
        this.context = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        this.prefs = prefs;
        this.changed = changed;
        // Strict 16MB-heap budget: at most 1/8 of the heap, capped at 12MB and never below
        // 2MB; a 48px icon is ~9KB so a full page plus adjacent tiles still fits.
        this.bytes = (int) Compat.clamp(Runtime.getRuntime().maxMemory() / 8L, 2L << 20, 12L << 20);
        int maxSide = Math.max(48, Math.min(160, Compat.MAX_ICON_PX));
        this.side = Compat.clamp((int) Math.sqrt(bytes / 4.0 / 256.0), 48, maxSide);
        this.cache = new BitmapCache(bytes);
        this.options = IconOptions.read(prefs);
        this.pack = new LazyPack(this.context, this.options.pack);
    }

    private synchronized File cacheDir() {
        if (dir == null) {
            dir = new File(context.getCacheDir(), "icons-v1");
            if (!dir.exists()) dir.mkdirs();
        }
        return dir;
    }

    public void clear() {
        AsyncPool.removeMain(drain);
        Arrays.fill(requests, null);
        queued = 0;
        generation++;
        IconOptions nextOpt = IconOptions.read(prefs);
        options = nextOpt;
        for (AsyncPool.Task t : pending.values()) {
            t.cancel();
        }
        pending.clear();
        failed.clear();
        pack = new LazyPack(context, nextOpt.pack);
        cache.evictAll();
    }

    public void destroy() {
        destroyed = true;
        clear();
    }

    public void trim() {
        cache.evictAll();
    }

    /** Sample the active pack or replacement icon. Ignore transparent margins and downweight white plates. */
    public int colorGroup(ComponentName c) {
        if (c == null) return 7;
        Bitmap image = cache.get(c.flattenToString());
        if (image == null) {
            IconOptions opt = options;
            LazyPack selectedPack = pack;
            boolean acquired = false;
            try {
                gate.acquire();
                acquired = true;
                image = load(c, opt, selectedPack);
            } catch (Throwable ignored) {
                image = null;
            } finally {
                if (acquired) gate.release();
            }
        }
        if (image == null) return 7;
        // Coarse index: 6 hue groups of 60 deg plus dark and gray/white/other-neutral.
        float[] bins = new float[8];
        float[] hsv = new float[3];
        int h = image.getHeight();
        int w = image.getWidth();
        int stepY = Math.max(1, h / 20);
        int stepX = Math.max(1, w / 20);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int color = image.getPixel(x, y);
                if (Color.alpha(color) < 96) continue;
                Color.colorToHSV(color, hsv);
                if (hsv[1] < 0.17f || hsv[2] < 0.15f) {
                    int group = hsv[2] < 0.32f ? 6 : 7;
                    bins[group] += 0.24f;
                } else {
                    bins[((int) ((hsv[0] + 30f) / 60f)) % 6] += 0.5f + hsv[1];
                }
            }
        }
        int bestIdx = 0;
        float bestVal = bins[0];
        for (int i = 1; i < 8; i++) {
            if (bins[i] > bestVal) {
                bestVal = bins[i];
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    public Bitmap get(ComponentName component) {
        if (component == null || destroyed) return null;
        Bitmap hit = cache.get(component.flattenToString());
        if (hit != null) return hit;
        if (pending.containsKey(component) || failed.contains(component)) return null;
        for (int i = 0; i < queued; i++) {
            if (component.equals(requests[i])) return null;
        }
        if (queued < requests.length) {
            requests[queued++] = component;
            if (queued == 1) AsyncPool.postMain(drain);
        }
        return null;
    }

    private void startLoad(final ComponentName component) {
        final IconOptions opt = options;
        final LazyPack selectedPack = pack;
        final int gen = generation;
        AsyncPool.Task task = AsyncPool.ioToMainLimited(gate, new AsyncPool.Producer<Bitmap>() {
            @Override
            public Bitmap run() {
                try {
                    return load(component, opt, selectedPack);
                } catch (Throwable ignored) {
                    return null;
                }
            }
        }, new AsyncPool.Consumer<Bitmap>() {
            @Override
            public void accept(Bitmap image) {
                if (gen != generation || destroyed) return;
                pending.remove(component);
                if (image != null) {
                    cache.put(component.flattenToString(), image);
                } else {
                    failed.add(component);
                }
                if (changed != null) changed.run();
            }
        });
        pending.put(component, task);
    }

    private File custom(ComponentName component) {
        return new File(context.getFilesDir(), "icons/" + keyId(component.flattenToString()) + ".png");
    }

    /** Synthetic component keys let the settings & drawer glyphs reuse the same custom-icon pipeline. */
    public ComponentName glyphComponent(String id) {
        return "settings".equals(id) ? GEAR : DRAWER;
    }

    public Bitmap glyph(String id) {
        return get(glyphComponent(id));
    }

    public void importGlyph(String id, Uri uri) {
        importFile(glyphComponent(id), uri);
    }

    public void resetGlyph(String id) {
        reset(glyphComponent(id));
    }

    public void reset(ComponentName component) {
        custom(component).delete();
    }

    public void importFile(ComponentName component, final Uri uri) {
        final ContentResolver resolver = context.getContentResolver();
        boolean isIco = false;
        InputStream probe = null;
        try {
            probe = resolver.openInputStream(uri);
            if (probe != null) {
                isIco = probe.read() == 0 && probe.read() == 0 && probe.read() == 1 && probe.read() == 0;
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            closeQuietly(probe);
        }
        Bitmap decoded;
        if (isIco) {
            InputStream stream = null;
            try {
                stream = resolver.openInputStream(uri);
                if (stream == null) throw new IllegalArgumentException("Unable to open icon stream");
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[16384];
                while (true) {
                    int n = stream.read(chunk);
                    if (n < 0) break;
                    if (buffer.size() + n > 8 * 1024 * 1024) {
                        throw new IllegalArgumentException("ICO exceeds 8MB limit");
                    }
                    buffer.write(chunk, 0, n);
                }
                decoded = IcoDecoder.decode(buffer.toByteArray());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                closeQuietly(stream);
            }
        } else {
            decoded = sampled(512, resolver, uri);
        }
        if (decoded == null) {
            throw new IllegalArgumentException("Unable to decode icon");
        }
        try {
            writeBitmap(custom(component), decoded);
        } finally {
            decoded.recycle();
        }
    }

    public void set(ComponentName component, Drawable drawable) {
        if (drawable == null) throw new IllegalArgumentException("Null drawable");
        int dim = Math.min(320, Math.max(128, Compat.MAX_ICON_PX * 2));
        Bitmap bitmap = null;
        try {
            bitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888);
            draw(new Canvas(bitmap), drawable, 1f);
            writeBitmap(custom(component), bitmap);
        } catch (OutOfMemoryError oom) {
            throw new RuntimeException(oom);
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
    }

    private long stamp(String pkg) {
        if (pkg == null || pkg.length() == 0) return 0L;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            // PackageInfo.lastUpdateTime is API 9; reflect it for newer devices and fall back
            // to the installed APK's last-modified time on API<=4 (API 1 ApplicationInfo.sourceDir).
            try {
                Field f = PackageInfo.class.getField("lastUpdateTime");
                long updated = f.getLong(info);
                if (updated > 0L) return updated;
            } catch (Throwable ignored) {}
            if (info.applicationInfo != null && info.applicationInfo.sourceDir != null) {
                return new File(info.applicationInfo.sourceDir).lastModified();
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private Bitmap load(ComponentName c, IconOptions opt, LazyPack selectedPack) {
        File customFile = custom(c);
        Bitmap user = customFile.exists() ? sampled(512, customFile) : null;
        if (user == null && "zes.grh.glyph".equals(c.getPackageName())) return null;
        File disk = null;
        if (user == null) {
            String signature = c.toString() + "|" + opt.toString() + "|" + side
                    + "|" + stamp(c.getPackageName()) + "|" + stamp(opt.pack) + "|" + Build.VERSION.SDK_INT;
            disk = new File(cacheDir(), keyId(signature) + ".png");
        }
        if (disk != null && disk.isFile()) {
            try {
                BitmapFactory.Options decOpts = new BitmapFactory.Options();
                decOpts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap cached = BitmapFactory.decodeFile(disk.getPath(), decOpts);
                if (cached != null) {
                    disk.setLastModified(System.currentTimeMillis());
                    return cached;
                }
            } catch (OutOfMemoryError ignored) {
                return null;
            }
        }

        Bitmap bitmap = null;
        Bitmap layer = null;
        try {
            IconPack selected = ((opt.pack.length() == 0) || user != null) ? null : selectedPack.get();
            Drawable exact = selected != null ? selected.drawable(selected.match(c)) : null;
            Drawable source;
            if (user != null) {
                source = new BitmapDrawable(context.getResources(), user);
            } else if (exact != null) {
                source = exact;
            } else {
                source = context.getPackageManager().getActivityIcon(c);
            }
            if (source == null) return null;
            source = source.mutate();

            bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            Canvas out = new Canvas(bitmap);
            Path shape = opt.uniform ? outline(opt) : null;
            if (shape != null) {
                layer = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            }
            Canvas canvas = layer == null ? out : new Canvas(layer);
            boolean usingLayers = selected != null && exact == null
                    && (!selected.backs.isEmpty() || !isBlank(selected.getMask())
                        || !isBlank(selected.getUpon()) || selected.getScale() != 1f);
            float zoom = opt.uniform ? opt.zoom / 100f : 1f;
            if (opt.uniform) {
                int plate = opt.adapt ? tint(source) : Color.WHITE;
                canvas.drawColor(plate);
            }
            if (usingLayers) {
                if (!selected.backs.isEmpty()) {
                    int idx = (c.hashCode() & Integer.MAX_VALUE) % selected.backs.size();
                    Drawable back = selected.drawable(selected.backs.get(idx));
                    if (back != null) draw(canvas, back, 1f);
                }
                Bitmap base = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
                try {
                    draw(new Canvas(base), source, selected.getScale() * zoom);
                    Drawable maskD = selected.drawable(selected.getMask());
                    if (maskD != null) {
                        Bitmap maskBmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
                        try {
                            draw(new Canvas(maskBmp), maskD, 1f);
                            Paint maskPaint = new Paint();
                            maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                            new Canvas(base).drawBitmap(maskBmp, 0f, 0f, maskPaint);
                        } finally {
                            maskBmp.recycle();
                        }
                    }
                    canvas.drawBitmap(base, 0f, 0f, null);
                } finally {
                    base.recycle();
                }
                Drawable uponD = selected.drawable(selected.getUpon());
                if (uponD != null) draw(canvas, uponD, 1f);
            } else {
                draw(canvas, source, zoom);
            }
            if (shape != null) {
                // Clip via an antialiased shader, including on old software canvases.
                Paint clipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                clipPaint.setShader(new BitmapShader(layer, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
                out.drawPath(shape, clipPaint);
            }
        } catch (OutOfMemoryError oom) {
            if (bitmap != null) bitmap.recycle();
            return null;
        } catch (Throwable t) {
            if (bitmap != null) bitmap.recycle();
            return null;
        } finally {
            if (layer != null) layer.recycle();
            if (user != null) user.recycle();
        }

        if (disk != null) {
            try {
                writeBitmap(disk, bitmap);
                boolean sweep;
                synchronized (this) {
                    sweep = (sweepCount++ % 32) == 0;
                }
                if (sweep) {
                    File[] files = cacheDir().listFiles();
                    if (files != null) {
                        ArrayList<File> pngs = new ArrayList<File>(files.length);
                        for (int i = 0; i < files.length; i++) {
                            if (files[i].getName().endsWith(".png")) pngs.add(files[i]);
                        }
                        Collections.sort(pngs, new Comparator<File>() {
                            @Override
                            public int compare(File a, File b) {
                                long ma = a.lastModified();
                                long mb = b.lastModified();
                                return mb > ma ? 1 : (mb < ma ? -1 : 0);
                            }
                        });
                        long total = 0L;
                        for (int i = 0; i < pngs.size(); i++) {
                            File f = pngs.get(i);
                            total += f.length();
                            if (total > 24L * 1024L * 1024L) f.delete();
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return bitmap;
    }

    private int tint(Drawable drawable) {
        Bitmap tiny = null;
        Bitmap scaled = null;
        try {
            tiny = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
            draw(new Canvas(tiny), drawable, 1f);
            scaled = Bitmap.createScaledBitmap(tiny, 1, 1, true);
            int avg = scaled.getPixel(0, 0);
            return Color.rgb(
                    235 + Color.red(avg) / 13,
                    235 + Color.green(avg) / 13,
                    235 + Color.blue(avg) / 13
            );
        } catch (OutOfMemoryError oom) {
            return Color.WHITE;
        } finally {
            if (scaled != null && scaled != tiny) scaled.recycle();
            if (tiny != null) tiny.recycle();
        }
    }

    private void draw(Canvas c, Drawable d, float scale) {
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        float ratio = (iw > 0 && ih > 0) ? (float) iw / ih : 1f;
        int w = Math.max(1, Math.round(c.getWidth() * scale * Math.min(ratio, 1f)));
        int h = Math.max(1, Math.round(c.getHeight() * scale * Math.min(1f / ratio, 1f)));
        int left = (c.getWidth() - w) / 2;
        int top = (c.getHeight() - h) / 2;
        d.setBounds(left, top, left + w, top + h);
        d.draw(c);
    }

    private Path outline(IconOptions opt) {
        Path path = new Path();
        float s = side;
        float h = s / 2f;
        switch (opt.shape) {
            case 0:
                path.addCircle(h, h, h, Path.Direction.CW);
                break;
            case 1:
                path.addRect(0f, 0f, s, s, Path.Direction.CW);
                break;
            case 2:
                // The radial form of x^4+y^4=1 has uniform samples near the axes.
                for (int i = 0; i < 160; i++) {
                    double theta = Math.PI * i / 80.0;
                    double x = Math.cos(theta);
                    double y = Math.sin(theta);
                    double x2 = x * x;
                    double y2 = y * y;
                    double r = h / Math.pow(x2 * x2 + y2 * y2, 0.25);
                    float px = (float) (h + x * r);
                    float py = (float) (h + y * r);
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                path.close();
                break;
            case 3: {
                // Two tangent cubic arcs per corner, with zero curvature at each straight segment.
                float a = 0.39f * s;
                float b = 0.19f * s;
                float d = 0.105f * s;
                float e = 0.0525f * s;
                path.moveTo(a, 0f);
                path.lineTo(s - a, 0f);
                path.cubicTo(s - b, 0f, s - d, 0f, s - e, e);
                path.cubicTo(s, d, s, b, s, a);
                path.lineTo(s, s - a);
                path.cubicTo(s, s - b, s, s - d, s - e, s - e);
                path.cubicTo(s - d, s, s - b, s, s - a, s);
                path.lineTo(a, s);
                path.cubicTo(b, s, d, s, e, s - e);
                path.cubicTo(0f, s - d, 0f, s - b, 0f, s - a);
                path.lineTo(0f, a);
                path.cubicTo(0f, b, 0f, d, e, e);
                path.cubicTo(d, 0f, b, 0f, a, 0f);
                path.close();
                break;
            }
            default: {
                float radius = s * opt.corner / 100f;
                path.addRoundRect(new RectF(0f, 0f, s, s), radius, radius, Path.Direction.CW);
                break;
            }
        }
        return path;
    }
}
