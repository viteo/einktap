package com.example.miniepaper;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TextView label = new TextView(this);
        label.setText("Hello from minimal APK!");
        label.setTextSize(20f);
        label.setGravity(Gravity.CENTER);
        setContentView(label);
    }
}
