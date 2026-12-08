package com.example.einktap.devices;

import android.nfc.Tag;
import android.nfc.tech.IsoDep;

import com.example.einktap.image.EinkImage;
import com.example.einktap.image.Palette;
import com.example.einktap.transport.IsoDepLink;
import com.example.einktap.transport.Link;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * VidaBay Snap NFC e-paper magnet: 400x400, black/white/red/yellow, Fudan
 * ISO 14443-4 front end driven with vendor APDUs over ISO-DEP.
 *
 * <p>Every command is a payload wrapped in {@code 00 4A 00 00 Lc}. The first
 * two response bytes are dropped; after that byte 5 is the status (0 = ok) and
 * data starts at byte 6. Image data goes in 180-byte chunks with an 8-bit sum,
 * and the tag answers each chunk with the index it wants next. The panel is
 * powered by the NFC field, so the phone has to stay on the tag through the
 * ~20 s refresh.
 *
 * <p>Protocol reference: the vendor SDK ({@code com.enqi.album_screen_sdk})
 * as ported by the Magic ePaper app.
 */
public final class VidabaySnap implements EinkDevice {
    private static final DeviceProfile PROFILE =
            new DeviceProfile("VidaBay Snap", 400, 400, Palette.BWRY);

    private static final int WIDTH = 400;
    private static final int HEIGHT = 400;

    /** Image bytes per chunk; the chunk adds one checksum byte. */
    private static final int CHUNK_DATA = 180;

    /** Wire codes for our palette order: white, black, red, yellow. */
    private static final int[] CODES = {1, 0, 3, 2};

    private static final int COMMAND_TIMEOUT = 3000;
    /** The refresh takes ~20 s; the tag keeps the poll open until it is done. */
    private static final int REFRESH_TIMEOUT = 25000;
    private static final int POLL_INTERVAL = 100;
    /** Brief poll answers without a status before we decide the panel is not refreshing. */
    private static final int MAX_EMPTY_POLLS = 20;
    /** Firmware after this version expects an end marker for the last chunk. */
    private static final int END_MARKER_FIRMWARE = 500;

    @Override
    public DeviceProfile profile() {
        return PROFILE;
    }

    @Override
    public Link open(Tag tag) throws IOException {
        IsoDep isoDep = IsoDep.get(tag);
        return isoDep == null ? null : new IsoDepLink(isoDep);
    }

    @Override
    public String tagInfo(Link link) {
        return "";
    }

    @Override
    public void send(Link link, EinkImage image, TransferListener listener) throws IOException {
        link.setTimeout(COMMAND_TIMEOUT);

        byte[] probe = send(link, frame(new byte[]{0x00, 0x00, 0x00, 0x00, 0x01}));
        if (probe.length > 3 && probe[2] == 0x26 && probe[3] == 0x52) {
            throw new IOException("Other VidaBay protocol variant (2652)");
        }

        byte[] info = send(link, frame(new byte[]{0x00, 0x4A, 0x01, 0x00}));
        if (info.length < 29) {
            throw new IOException("Short device info (" + info.length + " bytes)");
        }
        int width = u16(info, 21);
        int height = u16(info, 23);
        if (width != WIDTH || height != HEIGHT) {
            throw new IOException("Display is " + width + "x" + height
                    + ", expected " + WIDTH + "x" + HEIGHT);
        }
        byte[] token = Arrays.copyOfRange(info, info.length - 4, info.length);

        send(link, frame(new byte[]{0x00, 0x4A, 0x01, 0x09, 0x00}, token));
        send(link, frame(new byte[]{0x00, 0x4A, 0x09, 0x00, 0x00, (byte) 0xFF}, token));

        List<byte[]> chunks = chunks(encode(image));
        int count = chunks.size();
        int next = nextIndex(send(link, frame(
                new byte[]{0x00, 0x4A, 0x09, 0x01, 0x02, (byte) (count >> 8), (byte) count},
                token)));

        // The tag answers each chunk with the index it wants next, so a chunk
        // it did not take is simply sent again.
        int budget = count * 3;
        while (next <= count) {
            if (next < 1 || budget-- == 0) {
                throw new IOException("Display asked for chunk " + next + " of " + count);
            }
            next = nextIndex(send(link, chunkPayload(next, chunks.get(next - 1))));
            if (listener != null) {
                listener.onProgress(90 * Math.max(0, next - 1) / count,
                        "Writing " + Math.min(next - 1, count) + "/" + count);
            }
        }

        if (firmwareVersion(info) > END_MARKER_FIRMWARE) {
            int end = count + 1;
            byte[] payload = new byte[6 + 182];
            System.arraycopy(
                    new byte[]{0x00, 0x4A, 0x09, 0x02, (byte) (end >> 8), (byte) end},
                    0, payload, 0, 6);
            send(link, payload);
        }

        if (listener != null) {
            listener.onProgress(95, "Hold the phone on the tag");
        }
        // The vendor app pauses briefly before polling; without it the tag
        // drops the link when it answers a long refresh.
        sleep(100);
        waitRefresh(link, token);
        if (listener != null) {
            listener.onProgress(100, "Done");
        }
    }

    /**
     * Packs the image into the panel format: 2 bits per pixel, 4 pixels per
     * byte, and the image rotated a quarter turn - wire column c is upright row
     * c, scanned from the right edge to the left. Every column starts on a
     * fresh byte, first pixel in the high bits.
     */
    private static byte[] encode(EinkImage image) {
        int width = image.width();
        int height = image.height();
        int bytesPerColumn = (width + 3) / 4;
        byte[] data = new byte[height * bytesPerColumn];
        for (int row = 0; row < height; row++) {
            for (int i = 0; i < width; i++) {
                int code = CODES[image.pixel(width - 1 - i, row)];
                data[row * bytesPerColumn + (i >> 2)] |= code << (6 - 2 * (i & 3));
            }
        }
        return data;
    }

    /** Splits the data into chunks: 180 image bytes (last padded with 0xFF) and their sum. */
    private static List<byte[]> chunks(byte[] data) {
        int count = (data.length + CHUNK_DATA - 1) / CHUNK_DATA;
        List<byte[]> chunks = new ArrayList<>(count);
        for (int n = 0; n < count; n++) {
            byte[] chunk = new byte[CHUNK_DATA + 1];
            Arrays.fill(chunk, 0, CHUNK_DATA, (byte) 0xFF);
            int start = n * CHUNK_DATA;
            System.arraycopy(data, start, chunk, 0, Math.min(CHUNK_DATA, data.length - start));
            int sum = 0;
            for (int i = 0; i < CHUNK_DATA; i++) {
                sum += chunk[i] & 0xFF;
            }
            chunk[CHUNK_DATA] = (byte) sum;
            chunks.add(chunk);
        }
        return chunks;
    }

    private static byte[] chunkPayload(int index, byte[] chunk) {
        byte[] payload = new byte[6 + chunk.length + 1];
        payload[0] = 0x00;
        payload[1] = 0x4A;
        payload[2] = 0x09;
        payload[3] = 0x02;
        payload[4] = (byte) (index >> 8);
        payload[5] = (byte) index;
        System.arraycopy(chunk, 0, payload, 6, chunk.length);
        return payload;
    }

    /**
     * Asks the tag for the refresh result. It keeps the exchange open until
     * the panel is done, so this is one long poll - and if the tag loses the
     * field the exchange fails at once instead of us pretending it is busy.
     */
    private static void waitRefresh(Link link, byte[] token) throws IOException {
        link.setTimeout(REFRESH_TIMEOUT);
        byte[] poll = frame(new byte[]{0x00, 0x4A, 0x05, 0x00}, token);
        for (int empty = 0; empty <= MAX_EMPTY_POLLS; empty++) {
            long start = System.currentTimeMillis();
            byte[] answer;
            try {
                answer = send(link, poll);
            } catch (IOException e) {
                if (System.currentTimeMillis() - start >= REFRESH_TIMEOUT - 500) {
                    // The tag stayed powered for the whole poll but never
                    // reported a result: the panel did not refresh.
                    throw new IOException("Refresh not confirmed - the display may not have"
                            + " refreshed. Move the phone on the tag and try again");
                }
                throw new IOException("Lost the tag - the display may not have refreshed."
                        + " Hold the phone on it and try again");
            }
            if (answer.length > 5 && answer[2] == 0x09 && answer[3] == 0x03) {
                if (answer[5] == 0x00) {
                    return;
                }
                throw new IOException("Display reported a refresh error");
            }
            // A brief answer without a status: the tag is there, ask again.
            sleep(POLL_INTERVAL);
        }
        throw new IOException("Display is not refreshing - move the phone on the tag and try again");
    }

    /** Wraps a payload in the vendor APDU and returns the answer without its first two bytes. */
    private static byte[] send(Link link, byte[] payload) throws IOException {
        byte[] apdu = new byte[5 + payload.length];
        apdu[0] = 0x00;
        apdu[1] = 0x4A;
        apdu[4] = (byte) payload.length;
        System.arraycopy(payload, 0, apdu, 5, payload.length);
        byte[] answer = link.transceive(apdu);
        if (answer.length < 2) {
            throw new IOException("Short answer (" + answer.length + " bytes)");
        }
        return Arrays.copyOfRange(answer, 2, answer.length);
    }

    /** A 32-byte command: the header, zero padding, then the token at the end. */
    private static byte[] frame(byte[] head) {
        return frame(head, new byte[0]);
    }

    private static byte[] frame(byte[] head, byte[] token) {
        byte[] frame = new byte[32];
        System.arraycopy(head, 0, frame, 0, head.length);
        System.arraycopy(token, 0, frame, 32 - token.length, token.length);
        return frame;
    }

    private static int nextIndex(byte[] answer) throws IOException {
        if (answer.length < 8 || answer[5] != 0x00) {
            throw new IOException("Unexpected chunk answer");
        }
        return u16(answer, 6);
    }

    /** Number after the last '-' of the version string, e.g. "SN3G-31-V103" is 103. */
    private static int firmwareVersion(byte[] info) {
        String version = new String(info, 6, 14).replace("V", "").replace(" ", "");
        try {
            return Integer.parseInt(version.substring(version.lastIndexOf('-') + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int u16(byte[] data, int offset) {
        return (data[offset] & 0xFF) << 8 | (data[offset + 1] & 0xFF);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
