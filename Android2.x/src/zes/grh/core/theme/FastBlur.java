package zes.grh.core.theme;

/** Three separable box passes. Runtime is independent of the chosen blur radius. */
public final class FastBlur {
    private FastBlur() {}

    public static void apply(int[] pixels, int width, int height, int radius) {
        if (pixels == null || width <= 0 || height <= 0 || radius < 1) return;
        int total = width * height;
        if (pixels.length < total) return;
        int[] tmp;
        try {
            tmp = new int[total];
        } catch (OutOfMemoryError e) {
            return;
        }
        int diameter = radius * 2 + 1;
        for (int pass = 0; pass < 3; pass++) {
            transpose(pixels, tmp, width, height, radius, diameter);
            transpose(tmp, pixels, height, width, radius, diameter);
        }
    }

    private static void transpose(int[] input, int[] output, int w, int h, int radius, int diameter) {
        int wMax = w - 1;
        for (int y = 0; y < h; y++) {
            int start = y * w;
            int r = 0;
            int g = 0;
            int b = 0;
            for (int x = -radius; x <= radius; x++) {
                int cx = x < 0 ? 0 : (x > wMax ? wMax : x);
                int color = input[start + cx];
                r += (color >>> 16) & 255;
                g += (color >>> 8) & 255;
                b += color & 255;
            }
            for (int x = 0; x < w; x++) {
                output[x * h + y] = 0xFF000000
                        | (((r + radius) / diameter) << 16)
                        | (((g + radius) / diameter) << 8)
                        | ((b + radius) / diameter);
                int subIdx = x - radius;
                if (subIdx < 0) subIdx = 0;
                int subColor = input[start + subIdx];
                r -= (subColor >>> 16) & 255;
                g -= (subColor >>> 8) & 255;
                b -= subColor & 255;

                int addIdx = x + radius + 1;
                if (addIdx > wMax) addIdx = wMax;
                int addColor = input[start + addIdx];
                r += (addColor >>> 16) & 255;
                g += (addColor >>> 8) & 255;
                b += addColor & 255;
            }
        }
    }
}
