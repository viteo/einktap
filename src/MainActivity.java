package com.example.einktap;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.einktap.devices.DeviceProfile;
import com.example.einktap.image.Dither;
import com.example.einktap.image.EinkImage;
import com.example.einktap.image.Palette;

import java.io.IOException;
import java.io.InputStream;

public class MainActivity extends Activity {
    private static final int PICK_IMAGE = 1;

    // The first device we support: 4.2" shelf label, 400x300, black/white/red.
    private static final DeviceProfile DEVICE =
            new DeviceProfile("Imagotag GL340", 400, 300, Palette.BWR);

    private ImageView preview;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActionBar().hide(); // the DayNight theme has an action bar; we don't need one

        Button pick = new Button(this);
        pick.setText("Pick image");
        pick.setOnClickListener(v -> pickImage());

        status = new TextView(this);
        status.setText("Pick an image to preview it on " + DEVICE.name());

        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackgroundColor(0xFF888888);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true); // keep content below the status bar
        root.addView(pick);
        root.addView(status);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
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
        try {
            Bitmap source = decode(uri);
            if (source == null) {
                status.setText("Could not read the image");
                return;
            }
            Bitmap fitted = fit(source, DEVICE.width(), DEVICE.height());
            EinkImage image = Dither.floydSteinberg(fitted, DEVICE.palette());

            BitmapDrawable drawable = new BitmapDrawable(getResources(), image.toBitmap());
            drawable.setFilterBitmap(false); // show the panel pixels exactly
            preview.setImageDrawable(drawable);
            status.setText(DEVICE.name() + "  " + DEVICE.width() + "x" + DEVICE.height()
                    + "  " + DEVICE.palette().name());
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
        while (bounds.outWidth / (sample * 2) >= DEVICE.width()
                && bounds.outHeight / (sample * 2) >= DEVICE.height()) {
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
