package com.example.einktap.devices;

import android.nfc.Tag;
import android.nfc.tech.NfcA;

import com.example.einktap.image.EinkImage;
import com.example.einktap.transport.Link;
import com.example.einktap.transport.NfcLink;

import java.io.IOException;
import java.util.Arrays;

/**
 * Waveshare NFC-Powered e-Paper, driven with raw NFC-A commands.
 *
 * <p>The protocol was reversed from Waveshare's NFCTag Android app: every
 * command starts with 0xCD and answers two status bytes (00 00 = success).
 * The image is sent as two 1-bit planes - a white mask and a red mask, black
 * is zero in both - then the panel refreshes while the phone stays on the tag,
 * because the NFC field powers the display.
 *
 * <p>This implements the flow of the 1.54" keychain
 * ({@link WaveshareProfileB#NFC_1IN54}). Other panels of the family share the
 * command set but use a different sequence, and some need the image rotated,
 * so each one has to be ported and verified on hardware. The newer "G"
 * generation speaks ISO-DEP instead and belongs in its own driver.
 */
public final class WaveshareNfcB implements EinkDevice {
    private static final int COMMAND = 0xCD;
    private static final int WRITE_DATA = 0x05;
    private static final int STATUS_OK = 0x00;
    private static final int STATUS_DONE = 0xFF;

    private static final int WHITE = 0xFFFFFFFF;
    private static final int RED = 0xFFFF0000;

    private final WaveshareProfileB profile;

    public WaveshareNfcB(WaveshareProfileB profile) {
        this.profile = profile;
    }

    @Override
    public DeviceProfile profile() {
        return profile.device();
    }

    @Override
    public Link open(Tag tag) throws IOException {
        NfcA nfcA = NfcA.get(tag);
        return nfcA == null ? null : new NfcLink(nfcA);
    }

    @Override
    public String tagInfo(Link link) {
        return "";
    }

    @Override
    public void send(Link link, EinkImage image, TransferListener listener) throws IOException {
        command(link, 0x0D);
        sleep(10);
        command(link, 0x00);
        sleep(10);
        command(link, 0x01);
        sleep(10);
        command(link, 0x02);
        sleep(100);
        command(link, 0x03);
        sleep(100);

        writePlane(link, plane(image, WHITE), "white", 0, listener);
        command(link, 0x04);
        sleep(30);
        writePlane(link, plane(image, RED), "red", 50, listener);
        sleep(100);
        command(link, 0x06);

        if (listener != null) {
            listener.onProgress(99, "Refreshing");
        }
        waitRefresh(link);
        if (listener != null) {
            listener.onProgress(100, "Done");
        }
    }

    /** One 1-bit plane: bit 1 where the pixel has {@code color}, 8 pixels per byte, MSB left. */
    private static byte[] plane(EinkImage image, int color) {
        int width = image.width();
        int height = image.height();
        int rowBytes = width / 8;
        byte[] plane = new byte[rowBytes * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * rowBytes + (x >> 3);
                int bit = 0x80 >> (x & 7);
                if (image.palette().colors[image.pixel(x, y)] == color) {
                    plane[index] |= bit;
                }
            }
        }
        return plane;
    }

    private void writePlane(Link link, byte[] plane, String name, int progressBase,
                            TransferListener listener) throws IOException {
        int payload = profile.packetPayload();
        int packets = plane.length / payload;
        for (int i = 0; i < packets; i++) {
            byte[] command = new byte[3 + payload];
            command[0] = (byte) COMMAND;
            command[1] = WRITE_DATA;
            command[2] = (byte) payload;
            System.arraycopy(plane, i * payload, command, 3, payload);
            check(link.transceive(command), WRITE_DATA);
            if (listener != null) {
                listener.onProgress(progressBase + i * 50 / packets,
                        "Writing " + name + " " + (i + 1) + "/" + packets);
            }
            sleep(5);
        }
    }

    private static void command(Link link, int code) throws IOException {
        check(link.transceive(new byte[]{(byte) COMMAND, (byte) code}), code);
    }

    private static void check(byte[] answer, int code) throws IOException {
        if (answer.length < 2 || answer[0] != STATUS_OK || answer[1] != STATUS_OK) {
            throw new IOException("Waveshare error on command 0x"
                    + String.format("%02X", code) + " " + Arrays.toString(answer));
        }
    }

    /** Polls until the panel reports that the refresh is done; it takes a few seconds. */
    private static void waitRefresh(Link link) throws IOException {
        sleep(1000);
        long deadline = System.currentTimeMillis() + 30000;
        while (System.currentTimeMillis() < deadline) {
            byte[] answer = link.transceive(new byte[]{(byte) COMMAND, 0x08});
            if (answer.length >= 2 && answer[0] == (byte) STATUS_DONE && answer[1] == STATUS_OK) {
                return;
            }
            sleep(500);
        }
        throw new IOException("Refresh timed out");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
