package com.example.einktap.devices;

/**
 * A device whose firmware can display NDEF Text records as a note on the panel.
 */
public interface TextDevice {
    /** Short markup help shown next to the text editor. */
    String markupHint();
}
