package com.example.einktap.transport;

import java.io.Closeable;
import java.io.IOException;

/** A byte-level connection to an e-ink device. */
public interface Link extends Closeable {
    /** Sends bytes to the device and returns its answer. */
    byte[] transceive(byte[] data) throws IOException;
}
