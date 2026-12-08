package com.example.einktap.image;

/**
 * The colors an e-ink panel can show.
 *
 * <p>The order of the colors is also the index stored in {@link EinkImage} pixels:
 * a pixel value of 0 means {@code colors[0]}, 1 means {@code colors[1]}, and so on.
 * Each device driver maps these indexes to its own wire codes.
 */
public enum Palette {
    /** Black and white. */
    BW(0xFFFFFFFF, 0xFF000000),
    /** Black, white and red. */
    BWR(0xFFFFFFFF, 0xFF000000, 0xFFFF0000),
    /** Black, white, red and yellow. */
    BWRY(0xFFFFFFFF, 0xFF000000, 0xFFFF0000, 0xFFFFFF00);

    /** ARGB color of each palette entry. */
    public final int[] colors;

    Palette(int... colors) {
        this.colors = colors;
    }

    /** Returns the index of the color that is closest to an ARGB pixel. */
    public int nearest(int argb) {
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            int distance = distance(argb, colors[i]);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    /** Squared RGB distance; the alpha channel is ignored. */
    private static int distance(int a, int b) {
        int dr = ((a >> 16) & 0xFF) - ((b >> 16) & 0xFF);
        int dg = ((a >> 8) & 0xFF) - ((b >> 8) & 0xFF);
        int db = (a & 0xFF) - (b & 0xFF);
        return dr * dr + dg * dg + db * db;
    }
}
