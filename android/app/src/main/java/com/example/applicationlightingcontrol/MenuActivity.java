package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

public class MenuActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_menu);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        MaterialButton btnRooms = findViewById(R.id.btnRooms);
        MaterialButton btnTariff = findViewById(R.id.btnTariff);
        MaterialButton btnBack = findViewById(R.id.btnBack);

        btnRooms.setOnClickListener(v ->
                startActivity(new Intent(MenuActivity.this, RoomsActivity.class)));
        btnTariff.setOnClickListener(v ->
                startActivity(new Intent(MenuActivity.this, TariffActivity.class)));
        btnBack.setOnClickListener(v -> finish());
    }
}
