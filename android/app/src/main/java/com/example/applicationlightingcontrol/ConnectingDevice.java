package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.applicationlightingcontrol.data.DeviceSettings;
import com.example.applicationlightingcontrol.network.ApiClient;
import com.example.applicationlightingcontrol.network.ApiConfig;
import com.example.applicationlightingcontrol.network.ApiErrors;
import com.example.applicationlightingcontrol.network.LightingApi;
import com.example.applicationlightingcontrol.network.dto.AuthCheckDto;
import com.example.applicationlightingcontrol.network.dto.HealthDto;
import com.google.android.material.appbar.MaterialToolbar;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ConnectingDevice extends AppCompatActivity {

    private DeviceSettings settings;
    private EditText etAddress;
    private EditText etApiKey;
    private Button btnConnect;
    private ProgressBar progress;
    private TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_connecting_device);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        settings = new DeviceSettings(this);
        etAddress = findViewById(R.id.etAddress);
        etApiKey = findViewById(R.id.etApiKey);
        btnConnect = findViewById(R.id.btnConnect);
        progress = findViewById(R.id.progress);
        tvStatus = findViewById(R.id.tvStatus);

        etAddress.setText(settings.getAddress());
        etApiKey.setText(settings.getApiKey());

        btnConnect.setOnClickListener(v -> connect());
    }

    private void connect() {
        String address = etAddress.getText().toString().trim();
        String apiKey = etApiKey.getText().toString().trim();

        if (address.isEmpty()) {
            showError(getString(R.string.error_address_empty));
            return;
        }

        String baseUrl;
        try {
            baseUrl = ApiConfig.normalizeBaseUrl(address);
        } catch (IllegalArgumentException error) {
            showError(error.getMessage());
            return;
        }

        setLoading(true);
        showInfo(getString(R.string.status_checking_device));
        Log.i("LightingClient", "Базовый адрес: " + baseUrl);

        LightingApi api = ApiClient.create(baseUrl, apiKey);
        api.health().enqueue(new Callback<HealthDto>() {
            @Override
            public void onResponse(Call<HealthDto> call, Response<HealthDto> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    setLoading(false);
                    showError(ApiErrors.message(ConnectingDevice.this, response));
                    return;
                }
                checkApiKey(api, address, apiKey, response.body());
            }

            @Override
            public void onFailure(Call<HealthDto> call, Throwable error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Log.e("LightingClient", "health: " + error, error);
                setLoading(false);
                showError(ApiErrors.message(ConnectingDevice.this, error));
            }
        });
    }

    private void checkApiKey(LightingApi api, String address, String apiKey, HealthDto health) {
        api.checkAuth().enqueue(new Callback<AuthCheckDto>() {
            @Override
            public void onResponse(Call<AuthCheckDto> call, Response<AuthCheckDto> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null && response.body().ok) {
                    settings.save(address, apiKey);
                    setLoading(false);
                    showInfo(getString(R.string.status_connected, health.name, health.runtime));
                    Toast.makeText(ConnectingDevice.this,
                            getString(R.string.toast_connected, health.name),
                            Toast.LENGTH_SHORT).show();

                    Intent intent = new Intent(ConnectingDevice.this, MenuActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(intent);
                    finish();
                    return;
                }

                setLoading(false);
                if (response.code() == 401) {
                    showError(getString(R.string.error_api_key_invalid));
                } else {
                    showError(ApiErrors.message(ConnectingDevice.this, response));
                }
            }

            @Override
            public void onFailure(Call<AuthCheckDto> call, Throwable error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Log.e("LightingClient", "auth: " + error, error);
                setLoading(false);
                showError(ApiErrors.message(ConnectingDevice.this, error));
            }
        });
    }

    private void setLoading(boolean loading) {
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnConnect.setEnabled(!loading);
        etAddress.setEnabled(!loading);
        etApiKey.setEnabled(!loading);
    }

    private void showInfo(String message) {
        // Экран на фиолетовом фоне, поэтому обычный зелёный/красный здесь плохо читаются.
        tvStatus.setTypeface(null, Typeface.NORMAL);
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_on_violet));
        tvStatus.setText(message);
    }

    private void showError(String message) {
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_on_violet));
        tvStatus.setText(message);
    }
}
