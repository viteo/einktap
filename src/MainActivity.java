package com.example.einktap;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.BitmapDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.NfcManager;
import android.nfc.Tag;
import android.os.Bundle;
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
    private CropView cropView;
    private Button crop;
    private LinearLayout deviceRow;
    private LinearLayout ditherRow;
    private Dither.Method ditherMethod = Dither.Method.FLOYD_STEINBERG;
    private TextView status;
    private Bitmap source;
    private Bitmap lastInput;
    private EinkImage lastImage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActionBar().hide(); // the DayNight theme has an action bar; we don't need one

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

        String[] names = new String[devices.length];
        for (int i = 0; i < devices.length; i++) {
            names[i] = devices[i].profile().name();
        }
        Spinner devicePicker = spinner(names, new AdapterView.OnItemSelectedListener() {            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                device = devices[position];
                lastImage = null;
                if (cropView.getVisibility() == View.VISIBLE) {
                    cropView.setBitmap(source, device.profile().width(), device.profile().height());
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        deviceRow = labeled("Display", devicePicker);
        deviceRow.setVisibility(View.GONE); // only shown while cropping

        Dither.Method[] methods = Dither.Method.values();
        String[] methodNames = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            methodNames[i] = methods[i].label;
        }
        Spinner ditherPicker = spinner(methodNames, new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ditherMethod = methods[position];
                if (lastInput != null) {
                    render(lastInput);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        ditherRow = labeled("Algorithm", ditherPicker);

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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true); // keep content below the status bar
        root.addView(status);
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
            openImage(data.getData());
        }
    }

    private void openImage(Uri uri) {
        try {
            Bitmap decoded = decode(uri);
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
        cropView.setVisibility(View.VISIBLE);
        preview.setVisibility(View.GONE);
        ditherRow.setVisibility(View.GONE);
        deviceRow.setVisibility(View.VISIBLE);
        crop.setEnabled(true);
        crop.setText("Apply crop");
        status.setText("Drag to move, pinch to zoom");
    }

    private void applyCrop() {
        render(cropView.crop());
        cropView.setVisibility(View.GONE);
        preview.setVisibility(View.VISIBLE);
        deviceRow.setVisibility(View.GONE);
        ditherRow.setVisibility(View.VISIBLE);
        crop.setText("Crop");
    }

    /** Decodes the image, downsampled so a big photo does not exhaust memory, and upright. */
    private Bitmap decode(Uri uri) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }

        // Keep 4x panel resolution so a zoomed-in crop still fills the panel with detail.
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= device.profile().width() * 4
                && bounds.outHeight / (sample * 2) >= device.profile().height() * 4) {
            sample *= 2;
        }

        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        return bitmap == null ? null : upright(uri, bitmap);
    }

    /** Cameras store rotation in EXIF; apply it so the image matches the gallery. */
    private Bitmap upright(Uri uri, Bitmap bitmap) {
        Matrix matrix = new Matrix();
        switch (orientation(uri)) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setRotate(180);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(-90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(-90);
                break;
            default:
                return bitmap;
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(),
                matrix, true);
    }

    private int orientation(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            return new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException e) {
            return ExifInterface.ORIENTATION_NORMAL; // no EXIF data; already upright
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
