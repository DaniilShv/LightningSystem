package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.applicationlightingcontrol.data.DeviceSettings;
import com.google.android.material.button.MaterialButton;

public class MainActivity extends AppCompatActivity {

    private DeviceSettings settings;
    private MaterialButton btnMainAction;
    private TextView btnReconnect;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        settings = new DeviceSettings(this);
        btnMainAction = findViewById(R.id.btnMainAction);
        btnReconnect = findViewById(R.id.btnReconnect);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Адрес могли сохранить на экране подключения — обновляем кнопки при возврате.
        updateStartButtons();
    }

    private void updateStartButtons() {
        if (settings.hasAddress()) {
            btnMainAction.setText(R.string.action_continue);
            btnMainAction.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, MenuActivity.class)));
            btnReconnect.setVisibility(View.VISIBLE);
            btnReconnect.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, ConnectingDevice.class)));
        } else {
            btnMainAction.setText(R.string.action_connect);
            btnMainAction.setOnClickListener(v ->
                    startActivity(new Intent(MainActivity.this, ConnectingDevice.class)));
            btnReconnect.setVisibility(View.GONE);
        }
    }
}
