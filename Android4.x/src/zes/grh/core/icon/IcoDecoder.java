package zes.grh.core.icon;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** ICO frame offsets and lengths are relative to the start of the file. */
public final class IcoDecoder {
    public static final class Frame {
        public final int w;
        public final int h;
        public final int bits;
        public final int offset;
        public final int length;

        public Frame(int w, int h, int bits, int offset, int length) {
            this.w = w;
            this.h = h;
            this.bits = bits;
            this.offset = offset;
            this.length = length;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Frame)) return false;
            Frame other = (Frame) o;
            return w == other.w && h == other.h && bits == other.bits
                    && offset == other.offset && length == other.length;
        }

        @Override
        public int hashCode() {
            int result = w;
            result = 31 * result + h;
            result = 31 * result + bits;
            result = 31 * result + offset;
            result = 31 * result + length;
            return result;
        }

        @Override
        public String toString() {
            return "Frame(w=" + w + ", h=" + h + ", bits=" + bits
                    + ", offset=" + offset + ", length=" + length + ")";
        }
    }

    private static final byte[] PNG = new byte[] {
            (byte) -119, 80, 78, 71, 13, 10, 26, 10
    };

    private IcoDecoder() {}

    private static boolean isPng(byte[] bytes, int offset) {
        for (int i = 0; i < PNG.length; i++) {
            if (bytes[offset + i] != PNG[i]) return false;
        }
        return true;
    }

    public static Bitmap decode(byte[] bytes) {
        List<Frame> frames = directory(bytes);
        for (int i = 0; i < frames.size(); i++) {
            Frame f = frames.get(i);
            try {
                if (f.length >= 24 && isPng(bytes, f.offset)) {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, f.offset, f.length, bounds);
                    if (bounds.outWidth != f.w || bounds.outHeight != f.h) continue;
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    Bitmap decoded = BitmapFactory.decodeByteArray(bytes, f.offset, f.length, opts);
                    if (decoded != null) return decoded;
                } else {
                    return Bitmap.createBitmap(dib(bytes, f), f.w, f.h, Bitmap.Config.ARGB_8888);
                }
            } catch (RuntimeException ignored) {
                // A damaged frame must not prevent the next-largest valid frame from loading.
            } catch (OutOfMemoryError ignored) {
                // Fall back to a smaller frame if this one exceeds available heap.
            }
        }
        return null;
    }

    private static int entrySize(ByteBuffer d, int i) {
        int v = d.get(i) & 255;
        return v == 0 ? 256 : v;
    }

    public static List<Frame> directory(byte[] bytes) {
        if (bytes == null || bytes.length < 22) return Collections.emptyList();
        ByteBuffer d = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (d.getShort(0) != 0 || d.getShort(2) != 1) return Collections.emptyList();
        int n = d.getShort(4) & 65535;
        if (n < 1 || n > 1024 || 6 + n * 16 > bytes.length) return Collections.emptyList();
        ArrayList<Frame> list = new ArrayList<Frame>(n);
        for (int i = 0; i < n; i++) {
            int p = 6 + i * 16;
            int length = d.getInt(p + 8);
            int offset = d.getInt(p + 12);
            if (length < 12 || offset < 6 + n * 16 || offset > bytes.length - length) continue;
            list.add(new Frame(
                    entrySize(d, p),
                    entrySize(d, p + 1),
                    d.getShort(p + 6) & 65535,
                    offset,
                    length
            ));
        }
        Collections.sort(list, new Comparator<Frame>() {
            @Override
            public int compare(Frame a, Frame b) {
                int areaA = a.w * a.h;
                int areaB = b.w * b.h;
                if (areaA != areaB) return areaB > areaA ? 1 : -1;
                if (a.bits != b.bits) return b.bits > a.bits ? 1 : -1;
                return 0;
            }
        });
        return list;
    }

    private static int u8(ByteBuffer b, int p) {
        return b.get(p) & 255;
    }

    private static int u16(ByteBuffer b, int p) {
        return b.getShort(p) & 65535;
    }

    private static int channel(int value, int mask) {
        if (mask == 0) return 0;
        int shift = Integer.numberOfTrailingZeros(mask);
        long max = (mask >>> shift) & 0xffffffffL;
        long part = ((value & mask) >>> shift) & 0xffffffffL;
        return (int) ((part * 255L + max / 2L) / max);
    }

    private static int rgb(ByteBuffer b, int p) {
        return (u8(b, p + 2) << 16) | (u8(b, p + 1) << 8) | u8(b, p);
    }

    public static int[] dib(byte[] src, Frame f) {
        ByteBuffer b = ByteBuffer.wrap(src, f.offset, f.length).slice().order(ByteOrder.LITTLE_ENDIAN);
        int header = b.getInt(0);
        boolean core = header == 12;
        if (!core && (header < 40 || header > f.length)) {
            throw new IllegalArgumentException("Invalid DIB header size: " + header);
        }
        int width = core ? u16(b, 4) : b.getInt(4);
        int height = core ? u16(b, 6) : b.getInt(8);
        int depth = u16(b, core ? 10 : 14);
        int mode = core ? 0 : b.getInt(16);
        int absHeight = Math.abs(height);
        if (width != f.w || (absHeight != f.h * 2 && absHeight != f.h)) {
            throw new IllegalArgumentException("DIB dimensions mismatch");
        }
        if (depth != 1 && depth != 4 && depth != 8 && depth != 16 && depth != 24 && depth != 32) {
            throw new IllegalArgumentException("Unsupported DIB bit depth: " + depth);
        }
        if (!(mode == 0 || ((depth == 16 || depth == 32) && (mode == 3 || mode == 6)))) {
            throw new IllegalArgumentException("Unsupported DIB compression mode: " + mode);
        }
        int[] masks;
        if (mode == 0) {
            if (depth == 16) {
                masks = new int[] { 0x7c00, 0x3e0, 31, 0 };
            } else {
                masks = new int[] { 0xff0000, 0xff00, 255, 0xff000000 };
            }
        } else {
            masks = new int[] {
                    b.getInt(40),
                    b.getInt(44),
                    b.getInt(48),
                    (mode == 6 || header >= 56) ? b.getInt(52) : 0
            };
        }
        int colorTable = header + ((header != 40 || mode == 0) ? 0 : (mode == 6 ? 16 : 12));
        int used = core ? 0 : b.getInt(32);
        int count = (used == 0 && depth <= 8) ? (1 << depth) : used;
        if (count < 0 || count > 256) {
            throw new IllegalArgumentException("Invalid palette count: " + count);
        }
        int entry = core ? 3 : 4;
        int start = colorTable + entry * count;
        int stride = (f.w * depth + 31) / 32 * 4;
        int maskStart = start + stride * f.h;
        int maskStride = (f.w + 31) / 32 * 4;
        if (maskStart > f.length) {
            throw new IllegalArgumentException("DIB pixel data truncated");
        }
        boolean hasMask = maskStart + maskStride * f.h <= f.length;
        int[] pixels = new int[f.w * f.h];
        boolean alphaPresent = false;
        for (int y = 0; y < f.h; y++) {
            int row = start + (height < 0 ? y : f.h - y - 1) * stride;
            for (int x = 0; x < f.w; x++) {
                int pos = row + x * depth / 8;
                int pixel;
                if (depth == 1 || depth == 4 || depth == 8) {
                    int index = (u8(b, pos) >>> (8 - depth - (x * depth) % 8)) & ((1 << depth) - 1);
                    if (index >= count) {
                        throw new IllegalArgumentException("Palette index out of bounds");
                    }
                    pixel = rgb(b, colorTable + entry * index);
                } else if (depth == 24) {
                    pixel = rgb(b, pos);
                } else {
                    int raw = depth == 16 ? u16(b, pos) : b.getInt(pos);
                    pixel = (channel(raw, masks[3]) << 24)
                            | (channel(raw, masks[0]) << 16)
                            | (channel(raw, masks[1]) << 8)
                            | channel(raw, masks[2]);
                }
                if ((pixel >>> 24) != 0) alphaPresent = true;
                pixels[y * f.w + x] = pixel;
            }
        }
        // Many legacy 32-bit files leave the alpha byte entirely zero and supply only AND.
        for (int y = 0; y < f.h; y++) {
            int row = maskStart + (height < 0 ? y : f.h - y - 1) * maskStride;
            for (int x = 0; x < f.w; x++) {
                int i = y * f.w + x;
                if (hasMask && (u8(b, row + x / 8) & (128 >>> (x % 8))) != 0) {
                    pixels[i] = 0;
                } else if (!alphaPresent) {
                    pixels[i] |= 0xff000000;
                }
            }
        }
        return pixels;
    }
}
