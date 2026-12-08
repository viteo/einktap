package com.example.einktap.devices;

import com.example.einktap.image.Palette;
import com.example.einktap.transport.Link;

import java.io.IOException;

/**
 * SES-imagotag GL340 4.2" shelf label running the open CC2510 firmware:
 * 400x300, black/white/red, NXP NT3H2111 NFC front end.
 */
public final class ImagotagGL340 implements EinkDevice {
    private static final DeviceProfile PROFILE =
            new DeviceProfile("Imagotag GL340", 400, 300, Palette.BWR);

    @Override
    public DeviceProfile profile() {
        return PROFILE;
    }

    /** Reads the NTAG session registers (NFC page 0xEC, 16 bytes). */
    public byte[] readSession(Link link) throws IOException {
        return link.transceive(new byte[]{0x30, (byte) 0xEC});
    }

    /** Short human-readable form of {@link #readSession}. */
    public static String describeSession(byte[] session) {
        if (session.length < 7) {
            return "unexpected session answer (" + session.length + " bytes)";
        }
        boolean passThrough = (session[0] & 0x40) != 0;
        boolean sramUnread = (session[6] & 0x10) != 0;
        return "pass-through=" + passThrough
                + " status=0x" + String.format("%02X", session[1])
                + " sram-unread=" + sramUnread;
    }
}
