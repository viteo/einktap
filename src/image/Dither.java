package com.example.einktap.image;

import android.graphics.Bitmap;

/**
 * Converts a normal image into the colors of one e-ink palette.
 */
public final class Dither {
    private Dither() {
    }

    /**
     * Dithering algorithms. Error diffusion kernels are (x offset, y offset,
     * weight) triples, normalized by the divisor.
     */
    public enum Method {
        FLOYD_STEINBERG("Floyd-Steinberg", 16,
                1, 0, 7, -1, 1, 3, 0, 1, 5, 1, 1, 1),
        FALSE_FLOYD_STEINBERG("False Floyd-Steinberg", 8,
                1, 0, 3, 0, 1, 3, 1, 1, 2),
        STUCKI("Stucki", 42,
                1, 0, 8, 2, 0, 4, -2, 1, 2, -1, 1, 4, 0, 1, 8, 1, 1, 4, 2, 1, 2,
                -2, 2, 1, -1, 2, 2, 0, 2, 4, 1, 2, 2, 2, 2, 1),
        ATKINSON("Atkinson", 8,
                1, 0, 1, 2, 0, 1, -1, 1, 1, 0, 1, 1, 1, 1, 1, 0, 2, 1),
        SIERRA2("Sierra2", 16,
                1, 0, 4, 2, 0, 3, -2, 1, 1, -1, 1, 2, 0, 1, 3, 1, 1, 2, 2, 1, 1),
        BURKES("Burkes", 32,
                1, 0, 8, 2, 0, 4, -2, 1, 2, -1, 1, 4, 0, 1, 8, 1, 1, 4, 2, 1, 2),
        BAYER("Bayer 8x8"),
        HALFTONE("Halftone"),
        THRESHOLD("Threshold");

        public final String label;
        final int divisor;
        final int[] kernel;

        Method(String label) {
            this(label, 0);
        }

        Method(String label, int divisor, int... kernel) {
            this.label = label;
            this.divisor = divisor;
            this.kernel = kernel;
        }
    }

    private static final int[][] BAYER_8X8 = {
            {0, 32, 8, 40, 2, 34, 10, 42},
            {48, 16, 56, 24, 50, 18, 58, 26},
            {12, 44, 4, 36, 14, 46, 6, 38},
            {60, 28, 52, 20, 62, 30, 54, 22},
            {3, 35, 11, 43, 1, 33, 9, 41},
            {51, 19, 59, 27, 49, 17, 57, 25},
            {15, 47, 7, 39, 13, 45, 5, 37},
            {63, 31, 55, 23, 61, 29, 53, 21},
    };

    // Classic clustered-dot screen: thresholds grow outward from each dot center,
    // which is what gives halftone its newspaper dot look.
    private static final int[][] CLUSTERED_DOT_8X8 = {
            {24, 10, 12, 26, 35, 47, 49, 37},
            {8, 0, 2, 14, 45, 59, 61, 51},
            {22, 6, 4, 16, 43, 57, 63, 53},
            {30, 20, 18, 28, 33, 41, 55, 39},
            {34, 46, 48, 36, 25, 11, 13, 27},
            {44, 58, 60, 50, 9, 1, 3, 15},
            {42, 56, 62, 52, 21, 7, 5, 17},
            {32, 40, 54, 38, 29, 19, 23, 31},
    };

    /** Dithers the image with the given method. */
    public static EinkImage dither(Bitmap source, Palette palette, Method method) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] rgb = pixels(source);
        int[] result = new int[rgb.length];
        if (method == Method.THRESHOLD) {
            for (int i = 0; i < rgb.length; i++) {
                result[i] = palette.nearest(rgb[i]);
            }
        } else if (method == Method.BAYER) {
            ordered(rgb, result, width, height, palette, BAYER_8X8);
        } else if (method == Method.HALFTONE) {
            ordered(rgb, result, width, height, palette, CLUSTERED_DOT_8X8);
        } else {
            diffuse(rgb, result, width, height, palette, method.kernel, method.divisor);
        }
        return new EinkImage(width, height, palette, result);
    }

    /** Ordered dithering: a fixed 8x8 threshold pattern is added before quantizing. */
    private static void ordered(int[] rgb, int[] result, int width, int height,
                                Palette palette, int[][] matrix) {
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int bias = Math.round((matrix[y & 7][x & 7] + 0.5f) / 64 * 255 - 127.5f);
                int r = (int) clamp(((rgb[i] >> 16) & 0xFF) + bias);
                int g = (int) clamp(((rgb[i] >> 8) & 0xFF) + bias);
                int b = (int) clamp((rgb[i] & 0xFF) + bias);
                result[i] = palette.nearest(0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }
    }

    /**
     * Error diffusion: each pixel becomes the nearest palette color, and the
     * difference is spread over the neighbors as float error, so nothing is
     * lost to rounding.
     */
    private static void diffuse(int[] rgb, int[] result, int width, int height,
                                Palette palette, int[] kernel, int divisor) {
        float[] r = new float[rgb.length];
        float[] g = new float[rgb.length];
        float[] b = new float[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            r[i] = (rgb[i] >> 16) & 0xFF;
            g[i] = (rgb[i] >> 8) & 0xFF;
            b[i] = rgb[i] & 0xFF;
        }

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int vr = Math.round(clamp(r[i]));
                int vg = Math.round(clamp(g[i]));
                int vb = Math.round(clamp(b[i]));
                int nearest = palette.nearest(0xFF000000 | (vr << 16) | (vg << 8) | vb);
                result[i] = nearest;

                int color = palette.colors[nearest];
                float er = vr - ((color >> 16) & 0xFF);
                float eg = vg - ((color >> 8) & 0xFF);
                float eb = vb - (color & 0xFF);

                for (int k = 0; k < kernel.length; k += 3) {
                    int nx = x + kernel[k];
                    int ny = y + kernel[k + 1];
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height) {
                        continue;
                    }
                    int n = ny * width + nx;
                    float weight = (float) kernel[k + 2] / divisor;
                    r[n] = clamp(r[n] + er * weight);
                    g[n] = clamp(g[n] + eg * weight);
                    b[n] = clamp(b[n] + eb * weight);
                }
            }
        }
    }

    /** Keeps a channel inside the range the palette can express. */
    private static float clamp(float value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int[] pixels(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0,
                bitmap.getWidth(), bitmap.getHeight());
        return pixels;
    }
}
