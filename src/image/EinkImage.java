package com.example.einktap.image;

import android.graphics.Bitmap;

/**
 * An image that has been reduced to the colors of one e-ink palette.
 *
 * <p>Every pixel is an index into {@link #palette()} (0 for the first color,
 * 1 for the second, ...).
 */
public final class EinkImage {
    private final int width;
    private final int height;
    private final Palette palette;
    private final int[] pixels;

    public EinkImage(int width, int height, Palette palette, int[] pixels) {
        if (pixels.length != width * height) {
            throw new IllegalArgumentException("Expected " + (width * height)
                    + " pixels, got " + pixels.length);
        }
        this.width = width;
        this.height = height;
        this.palette = palette;
        this.pixels = pixels;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Palette palette() {
        return palette;
    }

    /** Palette index of the pixel at (x, y). */
    public int pixel(int x, int y) {
        return pixels[y * width + x];
    }

    /** Converts back to a normal bitmap, used for the preview. */
    public Bitmap toBitmap() {
        int[] colors = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            colors[i] = palette.colors[pixels[i]];
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(colors, 0, width, 0, 0, width, height);
        return bitmap;
    }
}
