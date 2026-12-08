package com.example.einktap.devices;

/** One e-ink display that the app can talk to. */
public interface EinkDevice {
    /** Size and colors of the panel. */
    DeviceProfile profile();
}
