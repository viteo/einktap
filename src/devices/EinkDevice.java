package com.example.einktap.devices;

import android.nfc.Tag;

import com.example.einktap.image.EinkImage;
import com.example.einktap.transport.Link;

import java.io.IOException;

/** One e-ink display that the app can talk to. */
public interface EinkDevice {
    /** Size and colors of the panel. */
    DeviceProfile profile();

    /** Opens this device's transport on a tag, or returns null if the tag is not this device. */
    Link open(Tag tag) throws IOException;

    /** Short description of the connected tag, shown before an image is picked; may be empty. */
    String tagInfo(Link link) throws IOException;

    /** Sends an image and returns once the device has stored it. */
    void send(Link link, EinkImage image, TransferListener listener) throws IOException;
}
