package com.example.einktap.devices;

import com.example.einktap.image.Palette;

/**
 * One panel of the Waveshare NFC-Powered e-Paper family driven over NFC-A:
 * its name, size and colors (a {@link DeviceProfile}) plus the protocol
 * numbers that vary between panels.
 *
 * <p>The values come from Waveshare's NFCTag Android app, which keeps them in
 * arrays indexed by display type.
 */
public final class WaveshareProfileB {
    /** 1.54" keychain, 200x200, black/white/red (type 8 in the vendor app). */
    public static final WaveshareProfileB NFC_1IN54 = new WaveshareProfileB(
            new DeviceProfile("Waveshare 1.54 B", 200, 200, Palette.BWR), 100);

    private final DeviceProfile device;
    private final int packetPayload;

    public WaveshareProfileB(DeviceProfile device, int packetPayload) {
        this.device = device;
        this.packetPayload = packetPayload;
    }

    public DeviceProfile device() {
        return device;
    }

    /** Image bytes per NFC command; the tag's SRAM buffer limits this. */
    public int packetPayload() {
        return packetPayload;
    }
}
