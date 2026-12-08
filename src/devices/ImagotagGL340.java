package com.example.einktap.devices;

import android.nfc.Tag;
import android.nfc.tech.NfcA;

import com.example.einktap.image.EinkImage;
import com.example.einktap.image.Palette;
import com.example.einktap.transport.Link;
import com.example.einktap.transport.NfcLink;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * SES-imagotag GL340 4.2" shelf label running the open CC2510 firmware:
 * 400x300, black/white/red, NXP NT3H2111 NFC front end.
 *
 * <p>Images are sent over the NTAG SRAM pass-through as 64-byte frames
 * (BEGIN, DATA..., END). See the firmware's PROTOCOL.md.
 */
public final class ImagotagGL340 implements EinkDevice {
    private static final DeviceProfile PROFILE =
            new DeviceProfile("Imagotag GL340", 400, 300, Palette.BWR);

    private static final int WIDTH = 400;
    private static final int HEIGHT = 300;
    private static final int FRAME_SIZE = 64;
    private static final int DATA_PER_FRAME = 60;

    private static final int FRAME_BEGIN = 0x01;
    private static final int FRAME_DATA = 0x02;
    private static final int FRAME_END = 0x03;

    private static final int XS_READY = 0x01;
    private static final int XS_DONE = 0xA0;

    private static final int BLACK = 0xFF000000;
    private static final int RED = 0xFFFF0000;

    @Override
    public DeviceProfile profile() {
        return PROFILE;
    }

    @Override
    public Link open(Tag tag) throws IOException {
        NfcA nfcA = NfcA.get(tag);
        return nfcA == null ? null : new NfcLink(nfcA);
    }

    /** Reads the NTAG session registers (NFC page 0xEC, 16 bytes). */
    public byte[] readSession(Link link) throws IOException {
        byte[] session = link.transceive(new byte[]{0x30, (byte) 0xEC});
        if (session.length < 7) {
            throw new IOException("Short session answer (" + session.length + " bytes)");
        }
        return session;
    }

    @Override
    public String tagInfo(Link link) throws IOException {
        byte[] session = readSession(link);
        return "NTAG session " + hex(session) + "\n" + describeSession(session);
    }

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte b : bytes) {
            if (text.length() > 0) {
                text.append(':');
            }
            text.append(String.format("%02X", b & 0xFF));
        }
        return text.toString();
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

    /** Two 1-bit planes, black then red, 50 bytes per row, MSB is the left pixel. */
    public static byte[] encode(EinkImage image) {
        int rowBytes = WIDTH / 8;
        int plane = rowBytes * HEIGHT;
        byte[] payload = new byte[plane * 2];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int index = y * rowBytes + (x >> 3);
                int bit = 0x80 >> (x & 7);
                int color = image.palette().colors[image.pixel(x, y)];
                if (color == BLACK) {
                    payload[index] |= bit;
                } else if (color == RED) {
                    payload[plane + index] |= bit;
                }
            }
        }
        return payload;
    }

    /**
     * PackBits: runs of 3 or more equal bytes become [257-run, byte], everything
     * else is a literal block [count-1, bytes...]. Runs and blocks are at most 128.
     */
    public static byte[] packBits(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int i = 0;
        while (i < data.length) {
            int run = 1;
            while (i + run < data.length && run < 128 && data[i + run] == data[i]) {
                run++;
            }
            if (run >= 3) {
                out.write(257 - run);
                out.write(data[i]);
                i += run;
                continue;
            }
            int j = i;
            while (j < data.length && j - i < 128) {
                if (j + 2 < data.length && data[j] == data[j + 1]
                        && data[j + 1] == data[j + 2]) {
                    break;
                }
                j++;
            }
            out.write(j - i - 1);
            out.write(data, i, j - i);
            i = j;
        }
        return out.toByteArray();
    }

    /** BEGIN, one DATA frame per 60 stream bytes, and END - all 64 bytes. */
    public static List<byte[]> frames(byte[] payload) {
        byte[] stream = packBits(payload);
        List<byte[]> frames = new ArrayList<>();
        frames.add(begin(payload.length));
        for (int offset = 0, seq = 0; offset < stream.length; offset += DATA_PER_FRAME, seq++) {
            int length = Math.min(DATA_PER_FRAME, stream.length - offset);
            frames.add(data(seq, stream, offset, length));
        }
        frames.add(end());
        return frames;
    }

    private static byte[] begin(int length) {
        byte[] frame = new byte[FRAME_SIZE];
        frame[0] = FRAME_BEGIN;
        frame[1] = 0x01; // protocol version
        frame[2] = (byte) WIDTH;
        frame[3] = (byte) (WIDTH >> 8);
        frame[4] = (byte) HEIGHT;
        frame[5] = (byte) (HEIGHT >> 8);
        frame[6] = 1; // format 1 = PackBits; length is the decoded size
        frame[7] = (byte) length;
        frame[8] = (byte) (length >> 8);
        frame[9] = (byte) (length >> 16);
        frame[10] = (byte) (length >> 24);
        return frame;
    }

    private static byte[] data(int seq, byte[] payload, int offset, int length) {
        byte[] frame = new byte[FRAME_SIZE];
        frame[0] = FRAME_DATA;
        frame[1] = (byte) seq;
        frame[2] = (byte) (seq >> 8);
        frame[3] = (byte) length;
        System.arraycopy(payload, offset, frame, 4, length);
        return frame;
    }

    private static byte[] end() {
        byte[] frame = new byte[FRAME_SIZE];
        frame[0] = FRAME_END;
        // Bytes 1..2 are a CRC-16 for firmware updates only, so they stay zero.
        return frame;
    }

    @Override
    public void send(Link link, EinkImage image, TransferListener listener) throws IOException {
        List<byte[]> frames = frames(encode(image));
        waitReady(link);
        for (int i = 0; i < frames.size(); i++) {
            writeFrame(link, frames.get(i));
            waitConsumed(link);
            if (listener != null && (i % 10 == 0 || i == frames.size() - 1)) {
                listener.onProgress(100 * (i + 1) / frames.size(),
                        "Writing " + (i + 1) + "/" + frames.size());
            }
        }
        waitDone(link);
        if (listener != null) {
            listener.onProgress(100, "Done");
        }
    }

    /** FAST_WRITE into the 64-byte SRAM window (NTAG pages 0xF0..0xFF). */
    private static void writeFrame(Link link, byte[] frame) throws IOException {
        byte[] command = new byte[3 + FRAME_SIZE];
        command[0] = (byte) 0xA6;
        command[1] = (byte) 0xF0;
        command[2] = (byte) 0xFF;
        System.arraycopy(frame, 0, command, 3, FRAME_SIZE);
        link.transceive(command);
    }

    private void waitReady(Link link) throws IOException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            byte[] session = readSession(link);
            checkError(session);
            if ((session[0] & 0x40) != 0
                    && (session[1] == XS_READY || session[1] == XS_DONE)) {
                return;
            }
            sleep(50);
        }
        throw new IOException("Label not ready");
    }

    private void waitConsumed(Link link) throws IOException {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            byte[] session = readSession(link);
            checkError(session);
            if ((session[6] & 0x10) == 0) {
                return;
            }
            sleep(50);
        }
        throw new IOException("Label stopped responding");
    }

    private void waitDone(Link link) throws IOException {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            byte[] session = readSession(link);
            checkError(session);
            if (session[1] == XS_DONE) {
                return;
            }
            sleep(100);
        }
        throw new IOException("Image verification timed out");
    }

    private static void checkError(byte[] session) throws IOException {
        int status = session[1];
        if (status >= 0xE1 && status <= 0xE5) {
            throw new IOException("Label error 0x" + String.format("%02X", status));
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
