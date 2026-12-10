package com.example.einktap.util;

/** Small helpers shared by the app and the device drivers. */
public final class Util {
    private Util() {
    }

    /** Uppercase hex bytes separated by colons, e.g. {@code 04:E1:5A}. */
    public static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte b : bytes) {
            if (text.length() > 0) {
                text.append(':');
            }
            text.append(String.format("%02X", b & 0xFF));
        }
        return text.toString();
    }

    /** Sleeps; an interrupt just stops the wait early and keeps the thread's flag. */
    public static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
