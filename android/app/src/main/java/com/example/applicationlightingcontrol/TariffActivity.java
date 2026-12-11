package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.applicationlightingcontrol.data.DeviceSettings;
import com.example.applicationlightingcontrol.network.ApiClient;
import com.example.applicationlightingcontrol.network.ApiErrors;
import com.example.applicationlightingcontrol.network.LightingApi;
import com.example.applicationlightingcontrol.network.dto.SiteDto;
import com.example.applicationlightingcontrol.network.dto.SiteUpdateRequest;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;

import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class TariffActivity extends AppCompatActivity {

    private DeviceSettings settings;
    private LightingApi api;
    private EditText etTariff;
    private MaterialButton btnSave;
    private ProgressBar progress;
    private TextView tvStatus;
    private boolean loading;
    private boolean saving;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        settings = new DeviceSettings(this);
        if (!settings.hasAddress()) {
            startActivity(new Intent(this, ConnectingDevice.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_tariff);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        api = ApiClient.create(settings);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        etTariff = findViewById(R.id.etTariff);
        btnSave = findViewById(R.id.btnSave);
        progress = findViewById(R.id.progress);
        tvStatus = findViewById(R.id.tvStatus);

        btnSave.setOnClickListener(v -> saveTariff());
        loadSite();
    }

    private void loadSite() {
        if (loading || saving) {
            return;
        }
        loading = true;
        setBusy(true);
        tvStatus.setText("Загружаем тариф…");

        api.getSite().enqueue(new Callback<SiteDto>() {
            @Override
            public void onResponse(Call<SiteDto> call, Response<SiteDto> response) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);

                if (response.isSuccessful() && response.body() != null) {
                    SiteDto site = response.body();
                    etTariff.setText(formatTariff(site.tariffRubPerKwh));
                    tvStatus.setText("Объект: " + site.name
                            + " · тариф " + formatTariff(site.tariffRubPerKwh) + " ₽/кВт·ч");
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<SiteDto> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void saveTariff() {
        if (loading || saving) {
            return;
        }

        String raw = etTariff.getText().toString().trim().replace(',', '.');
        if (raw.isEmpty()) {
            tvStatus.setText("Введите тариф");
            return;
        }

        double tariff;
        try {
            tariff = Double.parseDouble(raw);
        } catch (NumberFormatException error) {
            tvStatus.setText("Тариф должен быть числом, например 5.50");
            return;
        }

        if (tariff < 0) {
            tvStatus.setText("Тариф не может быть отрицательным");
            return;
        }

        saving = true;
        setBusy(true);
        tvStatus.setText("Сохраняем тариф…");

        api.updateSite(new SiteUpdateRequest(tariff)).enqueue(new Callback<SiteDto>() {
            @Override
            public void onResponse(Call<SiteDto> call, Response<SiteDto> response) {
                saving = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);

                if (response.isSuccessful() && response.body() != null) {
                    SiteDto site = response.body();
                    etTariff.setText(formatTariff(site.tariffRubPerKwh));
                    tvStatus.setText("Тариф сохранён: "
                            + formatTariff(site.tariffRubPerKwh) + " ₽/кВт·ч");
                    Toast.makeText(TariffActivity.this, "Тариф сохранён", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<SiteDto> call, Throwable error) {
                saving = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void setBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnSave.setEnabled(!busy);
        etTariff.setEnabled(!busy);
    }

    private String formatTariff(double value) {
        // В API тариф — число с плавающей точкой. Для денег показываем два знака.
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
