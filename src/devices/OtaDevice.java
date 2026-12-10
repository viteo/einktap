package com.example.einktap.devices;

import com.example.einktap.transport.Link;

import java.io.IOException;

/**
 * A device whose firmware can be replaced over the NFC link.
 */
public interface OtaDevice {
    /** Largest firmware image the device accepts, in bytes. */
    int maxFirmwareSize();

    /** Sends the firmware; the device applies it after the whole stream arrives. */
    void sendFirmware(Link link, byte[] firmware, TransferListener listener) throws IOException;
}
