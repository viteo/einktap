package com.example.einktap.image;

import android.graphics.Bitmap;

/**
 * Converts a normal image into the colors of one e-ink palette.
 */
public final class Dither {
    private Dither() {
    }

    /** Replaces every pixel with the nearest palette color. */
    public static EinkImage threshold(Bitmap source, Palette palette) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] rgb = pixels(source);
        int[] result = new int[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            result[i] = palette.nearest(rgb[i]);
        }
        return new EinkImage(width, height, palette, result);
    }

    /**
     * Floyd-Steinberg error diffusion: each pixel becomes the nearest palette
     * color, and the difference is spread over the neighboring pixels. This
     * looks much better on e-ink than a plain threshold.
     */
    public static EinkImage floydSteinberg(Bitmap source, Palette palette) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] rgb = pixels(source);
        int[] result = new int[rgb.length];

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int old = rgb[i];
                int nearest = palette.nearest(old);
                result[i] = nearest;

                int color = palette.colors[nearest];
                int er = ((old >> 16) & 0xFF) - ((color >> 16) & 0xFF);
                int eg = ((old >> 8) & 0xFF) - ((color >> 8) & 0xFF);
                int eb = (old & 0xFF) - (color & 0xFF);

                spread(rgb, width, height, x + 1, y, er, eg, eb, 7);
                spread(rgb, width, height, x - 1, y + 1, er, eg, eb, 3);
                spread(rgb, width, height, x, y + 1, er, eg, eb, 5);
                spread(rgb, width, height, x + 1, y + 1, er, eg, eb, 1);
            }
        }
        return new EinkImage(width, height, palette, result);
    }

    /** Adds {@code weight/16} of the error to one neighbor pixel. */
    private static void spread(int[] rgb, int width, int height,
                               int x, int y, int er, int eg, int eb, int weight) {
        if (x < 0 || x >= width || y < 0 || y >= height) {
            return;
        }
        int i = y * width + x;
        int r = clamp(((rgb[i] >> 16) & 0xFF) + er * weight / 16);
        int g = clamp(((rgb[i] >> 8) & 0xFF) + eg * weight / 16);
        int b = clamp((rgb[i] & 0xFF) + eb * weight / 16);
        rgb[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int[] pixels(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0,
                bitmap.getWidth(), bitmap.getHeight());
        return pixels;
    }
}
