package com.example.einktap;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.NfcManager;
import android.nfc.Tag;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.example.einktap.devices.EinkDevice;
import com.example.einktap.devices.ImagotagGL340;
import com.example.einktap.devices.OtaDevice;
import com.example.einktap.devices.VidabaySnap;
import com.example.einktap.devices.WaveshareNfcB;
import com.example.einktap.devices.WaveshareProfileB;
import com.example.einktap.image.Dither;
import com.example.einktap.image.EinkImage;
import com.example.einktap.image.ImageLoader;
import com.example.einktap.transport.Link;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class MainActivity extends Activity {
    private static final int PICK_IMAGE = 1;
    private static final int PICK_FIRMWARE = 2;

    // The devices we support; the spinner picks one.
    private final EinkDevice[] devices = {
            new ImagotagGL340(),
            new WaveshareNfcB(WaveshareProfileB.NFC_1IN54),
            new VidabaySnap(),
    };
    private EinkDevice device = devices[0];

    private NfcAdapter nfc;
    private SharedPreferences prefs;
    private ImageView preview;
    private CropView cropView;
    private Button crop;
    private Button firmware;
    private LinearLayout deviceRow;
    private LinearLayout ditherRow;
    private Dither.Method ditherMethod = Dither.Method.FLOYD_STEINBERG;
    private TextView status;
    private Bitmap source;
    private Bitmap lastInput;
    private EinkImage lastImage;
    private byte[] pendingFirmware;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActionBar().hide(); // the DayNight theme has an action bar; we don't need one

        prefs = getSharedPreferences("einktap", MODE_PRIVATE);
        int deviceIndex = 0;
        String savedDevice = prefs.getString("device", null);
        for (int i = 0; i < devices.length; i++) {
            if (devices[i].profile().name().equals(savedDevice)) {
                deviceIndex = i;
            }
        }
        device = devices[deviceIndex];
        String savedDither = prefs.getString("dither", null);
        for (Dither.Method method : Dither.Method.values()) {
            if (method.name().equals(savedDither)) {
                ditherMethod = method;
            }
        }

        nfc = getSystemService(NfcManager.class).getDefaultAdapter();

        Button pick = new Button(this);
        pick.setText("Pick image");
        pick.setOnClickListener(v -> pickImage());

        status = new TextView(this);
        status.setMinLines(3);
        status.setText("Pick an image to preview it on " + device.profile().name());

        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackgroundColor(0xFF888888);

        cropView = new CropView(this);
        cropView.setVisibility(View.GONE);

        crop = new Button(this);
        crop.setText("Crop");
        crop.setEnabled(false);
        crop.setOnClickListener(v -> {
            if (cropView.getVisibility() == View.VISIBLE) {
                applyCrop();
            } else {
                startCrop();
            }
        });

        firmware = new Button(this);
        firmware.setText("Firmware");
        firmware.setVisibility(View.GONE);
        firmware.setOnClickListener(v -> pickFirmware());

        String[] names = new String[devices.length];
        for (int i = 0; i < devices.length; i++) {
            names[i] = devices[i].profile().name();
        }
        Spinner devicePicker = spinner(names, new AdapterView.OnItemSelectedListener() {            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                device = devices[position];
                prefs.edit().putString("device", device.profile().name()).apply();
                lastImage = null;
                if (cropView.getVisibility() == View.VISIBLE) {
                    firmware.setVisibility(device instanceof OtaDevice ? View.VISIBLE : View.GONE);
                    cropView.setBitmap(source, device.profile().width(), device.profile().height());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        deviceRow = labeled("Display", devicePicker);
        deviceRow.setVisibility(View.GONE); // only shown while cropping
        devicePicker.setSelection(deviceIndex);

        Dither.Method[] methods = Dither.Method.values();
        String[] methodNames = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            methodNames[i] = methods[i].label;
        }
        Spinner ditherPicker = spinner(methodNames, new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ditherMethod = methods[position];
                prefs.edit().putString("dither", ditherMethod.name()).apply();
                if (lastInput != null) {
                    render(lastInput);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        ditherRow = labeled("Algorithm", ditherPicker);
        ditherPicker.setSelection(ditherMethod.ordinal());

        FrameLayout previewSlot = new FrameLayout(this);
        previewSlot.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        previewSlot.addView(cropView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(pick, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(crop, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(status, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(firmware, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true); // keep content below the status bar
        root.addView(top);
        root.addView(previewSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(deviceRow);
        root.addView(ditherRow);
        root.addView(buttons);
        setContentView(root);
    }

    private Spinner spinner(String[] items, AdapterView.OnItemSelectedListener listener) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(listener);
        return spinner;
    }

    /** One control row: a label followed by the view, which takes the rest of the width. */
    private LinearLayout labeled(String label, View view) {
        TextView text = new TextView(this);
        text.setText(label);
        text.setPadding(0, 0, Math.round(8 * getResources().getDisplayMetrics().density), 0);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text);
        row.addView(view, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Standard reader mode: the callback below gets every tag while the app is visible.
        nfc.enableReaderMode(this, this::onTagDiscovered,
                NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                        | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V
                        | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        nfc.disableReaderMode(this);
    }

    /** Called on a background thread whenever a tag is held near the phone. */
    private void onTagDiscovered(Tag tag) {
        if (pendingFirmware != null) {
            flashFirmware(tag);
            return;
        }
        StringBuilder message = new StringBuilder("Tag " + toHex(tag.getId()));
        message.append('\n').append(techNames(tag));

        EinkImage image = lastImage;
        try (Link link = device.open(tag)) {
            if (link == null) {
                message.append("\nThis tag does not match ").append(device.profile().name());
            } else if (image == null) {
                String info = device.tagInfo(link);
                if (!info.isEmpty()) {
                    message.append('\n').append(info);
                }
            } else {
                device.send(link, image, (percent, text) ->
                        showStatus(device.profile().name() + " " + percent + "%\n" + text));
                message.append("\nImage sent");
            }
        } catch (IOException e) {
            message.append('\n').append(e.getMessage());
        }
        showStatus(message.toString());
    }

    private void showStatus(String text) {
        runOnUiThread(() -> status.setText(text));
    }

    /** Flashes the armed firmware on the tag; runs on the NFC callback thread. */
    private void flashFirmware(Tag tag) {
        StringBuilder message = new StringBuilder("Tag " + toHex(tag.getId()));
        byte[] bytes = pendingFirmware;
        pendingFirmware = null; // one shot: never flash twice by accident
        try (Link link = device.open(tag)) {
            if (link == null) {
                message.append("\nThis tag does not match ").append(device.profile().name());
            } else {
                ((OtaDevice) device).sendFirmware(link, bytes, (percent, text) ->
                        showStatus("Firmware " + percent + "%\n" + text));
                message.append("\nFirmware sent; the label reboots");
            }
        } catch (IOException e) {
            message.append('\n').append(e.getMessage());
        }
        showStatus(message.toString());
        runOnUiThread(this::leaveCrop);
    }

    private static String techNames(Tag tag) {
        StringBuilder tech = new StringBuilder();
        for (String name : tag.getTechList()) {
            if (tech.length() > 0) {
                tech.append(", ");
            }
            tech.append(name.substring(name.lastIndexOf('.') + 1));
        }
        return tech.toString();
    }

    private static String toHex(byte[] bytes) {
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) {
            if (hex.length() > 0) {
                hex.append(':');
            }
            hex.append(String.format("%02X", b & 0xFF));
        }
        return hex.toString();
    }

    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        startActivityForResult(intent, PICK_IMAGE);
    }

    private void pickFirmware() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*"); // .bin files have no reliable MIME type
        startActivityForResult(intent, PICK_FIRMWARE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) {
            return;
        }
        if (requestCode == PICK_IMAGE) {
            openImage(data.getData());
        } else if (requestCode == PICK_FIRMWARE) {
            onFirmwarePicked(data.getData());
        }
    }

    private void onFirmwarePicked(Uri uri) {
        int max = ((OtaDevice) device).maxFirmwareSize();
        byte[] bytes;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while (out.size() <= max && (read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            bytes = out.toByteArray();
        } catch (IOException e) {
            status.setText("Could not read the firmware: " + e.getMessage());
            return;
        }
        if (bytes.length == 0 || bytes.length > max) {
            status.setText("Invalid firmware: " + bytes.length + " bytes (max " + max + ")");
            return;
        }
        String name = displayName(uri);
        new AlertDialog.Builder(this)
                .setTitle("Flash firmware?")
                .setMessage(name + "\n" + bytes.length + " bytes\n\n"
                        + "The label reboots after flashing.")
                .setPositiveButton("Flash", (dialog, which) -> armFirmware(bytes, name))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Arms a one-shot firmware transfer: the next tag tap flashes it. */
    private void armFirmware(byte[] bytes, String name) {
        pendingFirmware = bytes;
        source = null;
        lastInput = null;
        lastImage = null;
        preview.setImageDrawable(null);
        cropView.clear();
        deviceRow.setVisibility(View.GONE);
        crop.setEnabled(false);
        status.setText("Firmware armed: " + name + " (" + bytes.length + " bytes)\n"
                + "Hold the tag near the phone to flash it.");
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    return cursor.getString(column);
                }
            }
        }
        return uri.getLastPathSegment();
    }

    private void openImage(Uri uri) {
        pendingFirmware = null;
        try {
            // 4x headroom so a zoomed-in crop still fills the panel with detail.
            Bitmap decoded = ImageLoader.load(getContentResolver(), uri,
                    device.profile().width() * 4, device.profile().height() * 4);
            if (decoded == null) {
                status.setText("Could not read the image");
                return;
            }
            source = decoded;
            lastImage = null;
            startCrop();
        } catch (IOException e) {
            status.setText("Could not read the image: " + e.getMessage());
        }
    }

    /** Dithers the image for the current panel and shows it. */
    private void render(Bitmap image) {
        lastInput = image;
        Bitmap fitted = fit(image, device.profile().width(), device.profile().height());
        EinkImage eink = Dither.dither(fitted, device.profile().palette(), ditherMethod);
        lastImage = eink;

        BitmapDrawable drawable = new BitmapDrawable(getResources(), eink.toBitmap());
        drawable.setFilterBitmap(false); // show the panel pixels exactly
        preview.setImageDrawable(drawable);
        status.setText(device.profile().name() + "  " + device.profile().width() + "x"
                + device.profile().height() + "  " + device.profile().palette().name());
    }

    private void startCrop() {
        cropView.setBitmap(source, device.profile().width(), device.profile().height());
        crop.setEnabled(true);
        enterCrop();
        status.setText("Drag to move, pinch to zoom");
    }

    private void enterCrop() {
        cropView.setVisibility(View.VISIBLE);
        preview.setVisibility(View.GONE);
        ditherRow.setVisibility(View.GONE);
        deviceRow.setVisibility(View.VISIBLE);
        firmware.setVisibility(device instanceof OtaDevice ? View.VISIBLE : View.GONE);
        crop.setText("Apply crop");
    }

    private void leaveCrop() {
        cropView.setVisibility(View.GONE);
        preview.setVisibility(View.VISIBLE);
        deviceRow.setVisibility(View.GONE);
        ditherRow.setVisibility(View.VISIBLE);
        firmware.setVisibility(View.GONE);
        crop.setText("Crop");
    }

    private void applyCrop() {
        render(cropView.crop());
        leaveCrop();
    }

    /** Scales the image to cover the panel and crops the middle. */
    private static Bitmap fit(Bitmap source, int width, int height) {
        float scale = Math.max((float) width / source.getWidth(),
                (float) height / source.getHeight());
        int scaledWidth = Math.round(source.getWidth() * scale);
        int scaledHeight = Math.round(source.getHeight() * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true);
        int x = (scaledWidth - width) / 2;
        int y = (scaledHeight - height) / 2;
        return Bitmap.createBitmap(scaled, x, y, width, height);
    }
}
