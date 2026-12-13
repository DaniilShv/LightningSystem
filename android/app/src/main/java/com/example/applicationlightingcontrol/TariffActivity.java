package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.util.Pair;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.applicationlightingcontrol.data.DeviceSettings;
import com.example.applicationlightingcontrol.network.ApiClient;
import com.example.applicationlightingcontrol.network.ApiErrors;
import com.example.applicationlightingcontrol.network.LightingApi;
import com.example.applicationlightingcontrol.network.dto.EnergyReportDto;
import com.example.applicationlightingcontrol.network.dto.SiteDto;
import com.example.applicationlightingcontrol.network.dto.SiteUpdateRequest;
import com.example.applicationlightingcontrol.util.EnergyPeriod;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Тариф объекта и график израсходованной энергии за выбранный период.
 * Стоимость считает устройство по текущему тарифу.
 */
public class TariffActivity extends AppCompatActivity {

    private static final String STATE_PERIOD = "selected_period";
    private static final String STATE_CUSTOM_FIRST = "custom_first_day";
    private static final String STATE_CUSTOM_LAST = "custom_last_day";
    private static final String TAG_PERIOD_PICKER = "energy_period_picker";

    private enum Period {
        TODAY, WEEK, MONTH, CUSTOM
    }

    private DeviceSettings settings;
    private LightingApi api;

    private EditText etTariff;
    private MaterialButton btnSave;
    private ProgressBar progress;
    private TextView tvStatus;

    private MaterialButton btnToday;
    private MaterialButton btnWeek;
    private MaterialButton btnMonth;
    private MaterialButton btnCustom;
    private EnergyChartView energyChart;
    private ProgressBar energyProgress;
    private TextView tvEmpty;
    private TextView tvTotal;

    private boolean loading;
    private boolean saving;
    private boolean loadingEnergy;
    private Period selectedPeriod = Period.TODAY;
    // Свой период: первый и последний день в том виде, как их отдаёт календарь (полночь UTC).
    private long customFirstDay;
    private long customLastDay;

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

        btnToday = findViewById(R.id.btnToday);
        btnWeek = findViewById(R.id.btnWeek);
        btnMonth = findViewById(R.id.btnMonth);
        btnCustom = findViewById(R.id.btnCustom);
        energyChart = findViewById(R.id.energyChart);
        energyProgress = findViewById(R.id.energyProgress);
        tvEmpty = findViewById(R.id.tvEmpty);
        tvTotal = findViewById(R.id.tvTotal);

        btnSave.setOnClickListener(v -> saveTariff());
        btnToday.setOnClickListener(v -> selectPeriod(Period.TODAY));
        btnWeek.setOnClickListener(v -> selectPeriod(Period.WEEK));
        btnMonth.setOnClickListener(v -> selectPeriod(Period.MONTH));
        btnCustom.setOnClickListener(v -> showPeriodPicker());

        restorePeriod(savedInstanceState);
        updatePeriodButtons();
        loadSite();
        loadEnergy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_PERIOD, selectedPeriod.name());
        outState.putLong(STATE_CUSTOM_FIRST, customFirstDay);
        outState.putLong(STATE_CUSTOM_LAST, customLastDay);
    }

    private void restorePeriod(Bundle savedInstanceState) {
        if (savedInstanceState == null) {
            return;
        }
        String saved = savedInstanceState.getString(STATE_PERIOD);
        if (saved == null) {
            return;
        }
        try {
            selectedPeriod = Period.valueOf(saved);
        } catch (IllegalArgumentException ignored) {
            // Неизвестное значение — оставляем период по умолчанию.
        }
        customFirstDay = savedInstanceState.getLong(STATE_CUSTOM_FIRST);
        customLastDay = savedInstanceState.getLong(STATE_CUSTOM_LAST);
        if (selectedPeriod == Period.CUSTOM && customLastDay < customFirstDay) {
            selectedPeriod = Period.TODAY;
        }
    }

    private void loadSite() {
        if (loading || saving) {
            return;
        }
        loading = true;
        setBusy(true);
        tvStatus.setText(R.string.status_loading_tariff);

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
                    tvStatus.setText(getString(R.string.site_status, site.name,
                            formatTariff(site.tariffRubPerKwh)));
                } else {
                    tvStatus.setText(ApiErrors.message(TariffActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<SiteDto> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);
                tvStatus.setText(ApiErrors.message(TariffActivity.this, error));
            }
        });
    }

    private void saveTariff() {
        if (loading || saving) {
            return;
        }

        String raw = etTariff.getText().toString().trim().replace(',', '.');
        if (raw.isEmpty()) {
            tvStatus.setText(R.string.error_tariff_empty);
            return;
        }

        double tariff;
        try {
            tariff = Double.parseDouble(raw);
        } catch (NumberFormatException error) {
            tvStatus.setText(R.string.error_tariff_number);
            return;
        }

        if (tariff < 0) {
            tvStatus.setText(R.string.error_tariff_negative);
            return;
        }

        saving = true;
        setBusy(true);
        tvStatus.setText(R.string.status_saving_tariff);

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
                    tvStatus.setText(getString(R.string.tariff_saved,
                            formatTariff(site.tariffRubPerKwh)));
                    Toast.makeText(TariffActivity.this,
                            R.string.toast_tariff_saved, Toast.LENGTH_SHORT).show();
                    // Стоимость пересчитывает устройство, поэтому обновляем график.
                    loadEnergy();
                } else {
                    tvStatus.setText(ApiErrors.message(TariffActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<SiteDto> call, Throwable error) {
                saving = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBusy(false);
                tvStatus.setText(ApiErrors.message(TariffActivity.this, error));
            }
        });
    }

    private void selectPeriod(Period period) {
        if (selectedPeriod == period) {
            return;
        }
        selectedPeriod = period;
        updatePeriodButtons();
        loadEnergy();
    }

    private void showPeriodPicker() {
        if (loadingEnergy) {
            return;
        }
        // Будущие дни выбрать нельзя: энергии за них ещё нет.
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setValidator(DateValidatorPointBackward.now())
                .build();
        MaterialDatePicker.Builder<Pair<Long, Long>> builder =
                MaterialDatePicker.Builder.dateRangePicker()
                        .setTitleText(R.string.period_pick_title)
                        .setCalendarConstraints(constraints);
        if (selectedPeriod == Period.CUSTOM) {
            builder.setSelection(new Pair<>(customFirstDay, customLastDay));
        }

        MaterialDatePicker<Pair<Long, Long>> picker = builder.build();
        picker.addOnPositiveButtonClickListener(selection -> {
            if (selection == null || selection.first == null || selection.second == null) {
                return;
            }
            customFirstDay = selection.first;
            customLastDay = selection.second;
            selectedPeriod = Period.CUSTOM;
            updatePeriodButtons();
            loadEnergy();
        });
        picker.show(getSupportFragmentManager(), TAG_PERIOD_PICKER);
    }

    private void updatePeriodButtons() {
        int selected = ContextCompat.getColor(this, R.color.period_selected);
        int normal = ContextCompat.getColor(this, R.color.white);

        btnToday.setBackgroundTintList(ColorStateList.valueOf(
                selectedPeriod == Period.TODAY ? selected : normal));
        btnWeek.setBackgroundTintList(ColorStateList.valueOf(
                selectedPeriod == Period.WEEK ? selected : normal));
        btnMonth.setBackgroundTintList(ColorStateList.valueOf(
                selectedPeriod == Period.MONTH ? selected : normal));
        btnCustom.setBackgroundTintList(ColorStateList.valueOf(
                selectedPeriod == Period.CUSTOM ? selected : normal));

        if (selectedPeriod == Period.CUSTOM) {
            btnCustom.setText(EnergyPeriod.label(customFirstDay, customLastDay));
        } else {
            btnCustom.setText(R.string.period_custom);
        }
    }

    private void setPeriodButtonsEnabled(boolean enabled) {
        btnToday.setEnabled(enabled);
        btnWeek.setEnabled(enabled);
        btnMonth.setEnabled(enabled);
        btnCustom.setEnabled(enabled);
    }

    private void loadEnergy() {
        if (loadingEnergy) {
            return;
        }
        loadingEnergy = true;
        energyProgress.setVisibility(View.VISIBLE);
        tvEmpty.setVisibility(View.GONE);
        setPeriodButtonsEnabled(false);

        Calendar from;
        Calendar to;
        String bucket;
        if (selectedPeriod == Period.CUSTOM) {
            TimeZone zone = TimeZone.getDefault();
            from = EnergyPeriod.from(customFirstDay, zone);
            to = EnergyPeriod.to(customLastDay, zone);
            bucket = EnergyPeriod.bucket(EnergyPeriod.dayCount(customFirstDay, customLastDay));
        } else {
            from = startOfPeriod();
            to = Calendar.getInstance();
            bucket = selectedPeriod == Period.TODAY ? "hour" : "day";
        }

        api.getEnergy(formatTime(from), formatTime(to), bucket)
                .enqueue(new Callback<EnergyReportDto>() {
                    @Override
                    public void onResponse(Call<EnergyReportDto> call,
                                           Response<EnergyReportDto> response) {
                        loadingEnergy = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        energyProgress.setVisibility(View.GONE);
                        setPeriodButtonsEnabled(true);

                        if (response.isSuccessful() && response.body() != null) {
                            showEnergy(response.body());
                        } else {
                            showEnergyError(ApiErrors.message(TariffActivity.this, response));
                        }
                    }

                    @Override
                    public void onFailure(Call<EnergyReportDto> call, Throwable error) {
                        loadingEnergy = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        energyProgress.setVisibility(View.GONE);
                        setPeriodButtonsEnabled(true);
                        showEnergyError(ApiErrors.message(TariffActivity.this, error));
                    }
                });
    }

    private void showEnergy(EnergyReportDto report) {
        boolean hasPoints = report.points != null && !report.points.isEmpty();
        if (!hasPoints) {
            energyChart.setData(null, report.bucket);
            energyChart.setVisibility(View.INVISIBLE);
            tvTotal.setText("");
            tvEmpty.setText(R.string.energy_no_data);
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }

        energyChart.setData(report.points, report.bucket);
        energyChart.setVisibility(View.VISIBLE);
        tvEmpty.setVisibility(View.GONE);

        // В учебной эмуляции энергии мало, поэтому маленькие значения показываем в Вт·ч.
        if (report.totalKwh < 1) {
            tvTotal.setText(getString(R.string.energy_total_wh,
                    report.totalKwh * 1000, report.totalCostRub));
        } else {
            tvTotal.setText(getString(R.string.energy_total_kwh,
                    report.totalKwh, report.totalCostRub));
        }
    }

    private void showEnergyError(String message) {
        energyChart.setData(null, "hour");
        energyChart.setVisibility(View.INVISIBLE);
        tvTotal.setText("");
        tvEmpty.setText(getString(R.string.energy_error, message));
        tvEmpty.setVisibility(View.VISIBLE);
    }

    private Calendar startOfPeriod() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        if (selectedPeriod == Period.WEEK) {
            calendar.add(Calendar.DAY_OF_YEAR, -6);
        } else if (selectedPeriod == Period.MONTH) {
            calendar.add(Calendar.DAY_OF_YEAR, -29);
        }
        return calendar;
    }

    private String formatTime(Calendar calendar) {
        SimpleDateFormat format =
                new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT);
        return format.format(calendar.getTime());
    }

    private void setBusy(boolean busy) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnSave.setEnabled(!busy);
        etTariff.setEnabled(!busy);
    }

    private String formatTariff(double value) {
        // В API тариф — число с плавающей точкой. Для денег показываем два знака.
        return String.format(Locale.getDefault(), "%.2f", value);
    }
}
