package com.example.einktap.devices;

/** Reports progress while an image is sent to a device. */
public interface TransferListener {
    void onProgress(int percent, String message);
}
