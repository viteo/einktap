package com.example.einktap.devices;

import com.example.einktap.image.Palette;

/**
 * What one e-ink device can show: a name, the panel size and its colors.
 * This is the part of a device that the UI needs before anything is sent.
 */
public final class DeviceProfile {
    private final String name;
    private final int width;
    private final int height;
    private final Palette palette;

    public DeviceProfile(String name, int width, int height, Palette palette) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.palette = palette;
    }

    public String name() {
        return name;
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
}
