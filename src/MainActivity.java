package com.example.einktap;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.NfcManager;
import android.nfc.Tag;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import com.example.einktap.devices.EinkDevice;
import com.example.einktap.devices.ImagotagGL340;
import com.example.einktap.devices.VidabaySnap;
import com.example.einktap.devices.WaveshareNfcB;
import com.example.einktap.devices.WaveshareProfileB;
import com.example.einktap.image.Dither;
import com.example.einktap.image.EinkImage;
import com.example.einktap.transport.Link;

import java.io.IOException;
import java.io.InputStream;

public class MainActivity extends Activity {
    private static final int PICK_IMAGE = 1;

    // The devices we support; the spinner picks one.
    private final EinkDevice[] devices = {
            new ImagotagGL340(),
            new WaveshareNfcB(WaveshareProfileB.NFC_1IN54),
            new VidabaySnap(),
    };
    private EinkDevice device = devices[0];

    private NfcAdapter nfc;
    private ImageView preview;
    private TextView status;
    private EinkImage lastImage;
    private Uri lastUri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActionBar().hide(); // the DayNight theme has an action bar; we don't need one

        nfc = getSystemService(NfcManager.class).getDefaultAdapter();

        Button pick = new Button(this);
        pick.setText("Pick image");
        pick.setOnClickListener(v -> pickImage());

        status = new TextView(this);
        status.setText("Pick an image to preview it on " + device.profile().name());

        Spinner devicePicker = new Spinner(this);
        String[] names = new String[devices.length];
        for (int i = 0; i < devices.length; i++) {
            names[i] = devices[i].profile().name();
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        devicePicker.setAdapter(adapter);
        devicePicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                device = devices[position];
                lastImage = null;
                if (lastUri != null) {
                    showPreview(lastUri);
                } else {
                    status.setText("Pick an image to preview it on " + device.profile().name());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackgroundColor(0xFF888888);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true); // keep content below the status bar
        root.addView(devicePicker);
        root.addView(pick);
        root.addView(status);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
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

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_IMAGE && resultCode == RESULT_OK && data != null) {
            showPreview(data.getData());
        }
    }

    private void showPreview(Uri uri) {
        lastUri = uri;
        try {
            Bitmap source = decode(uri);
            if (source == null) {
                status.setText("Could not read the image");
                return;
            }
            Bitmap fitted = fit(source, device.profile().width(), device.profile().height());
            EinkImage image = Dither.floydSteinberg(fitted, device.profile().palette());
            lastImage = image;

            BitmapDrawable drawable = new BitmapDrawable(getResources(), image.toBitmap());
            drawable.setFilterBitmap(false); // show the panel pixels exactly
            preview.setImageDrawable(drawable);
            status.setText(device.profile().name() + "  " + device.profile().width() + "x"
                    + device.profile().height() + "  " + device.profile().palette().name());
        } catch (IOException e) {
            status.setText("Could not read the image: " + e.getMessage());
        }
    }

    /** Decodes the image, downsampled so a big photo does not exhaust memory. */
    private Bitmap decode(Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }

        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= device.profile().width()
                && bounds.outHeight / (sample * 2) >= device.profile().height()) {
            sample *= 2;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            return BitmapFactory.decodeStream(in, null, options);
        }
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
