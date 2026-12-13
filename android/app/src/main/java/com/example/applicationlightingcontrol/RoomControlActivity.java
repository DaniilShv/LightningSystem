package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ProgressBar;
import android.widget.SeekBar;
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
import com.example.applicationlightingcontrol.network.ApiErrors;
import com.example.applicationlightingcontrol.network.LightingApi;
import com.example.applicationlightingcontrol.network.dto.ControlRequest;
import com.example.applicationlightingcontrol.network.dto.PowerRequest;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.util.ColorTemperature;
import com.google.android.material.appbar.MaterialToolbar;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Настройка света комнаты: включение, авто-режим, яркость и оттенок.
 * В авто-режиме яркость задаёт датчик, поэтому ползунок блокируется.
 */
public class RoomControlActivity extends AppCompatActivity {

    public static final String EXTRA_ROOM_ID = "room_id";
    public static final String EXTRA_ROOM_NAME = "room_name";

    private static final long POLL_MS = 1000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            loadRoom();
            handler.postDelayed(this, POLL_MS);
        }
    };

    private int roomId;
    private LightingApi api;
    private RoomDto currentRoom;

    private boolean loading;
    private boolean actionInProgress;
    private boolean updatingUi;
    private boolean brightnessDragging;
    private boolean colorDragging;
    /** Текущая температура в кельвинах: показываем ровно то, что прислало устройство. */
    private int colorKelvin = 4000;

    private MaterialToolbar toolbar;
    private TextView tvRoomState;
    private View bulbGlow;
    private Button btnPower;
    private CheckBox cbAutoMode;
    private CheckBox cbCircadian;
    private View rowBrightness;
    private TextView tvBrightnessValue;
    private SeekBar sbBrightness;
    private TextView tvColorTempValue;
    private SeekBar sbWarmth;
    private ProgressBar progress;
    private TextView tvStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        roomId = getIntent().getIntExtra(EXTRA_ROOM_ID, -1);
        if (roomId <= 0) {
            finish();
            return;
        }

        DeviceSettings settings = new DeviceSettings(this);
        if (!settings.hasAddress()) {
            startActivity(new Intent(this, ConnectingDevice.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_room_control);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        api = ApiClient.create(settings);

        tvRoomState = findViewById(R.id.tvRoomState);
        bulbGlow = findViewById(R.id.bulbGlow);
        btnPower = findViewById(R.id.btnPower);
        cbAutoMode = findViewById(R.id.cbAutoMode);
        cbCircadian = findViewById(R.id.cbCircadian);
        rowBrightness = findViewById(R.id.rowBrightness);
        tvBrightnessValue = findViewById(R.id.tvBrightnessValue);
        sbBrightness = findViewById(R.id.sbBrightness);
        tvColorTempValue = findViewById(R.id.tvColorTempValue);
        sbWarmth = findViewById(R.id.sbWarmth);
        progress = findViewById(R.id.progress);
        tvStatus = findViewById(R.id.tvStatus);

        String roomName = getIntent().getStringExtra(EXTRA_ROOM_NAME);
        if (roomName != null) {
            toolbar.setSubtitle(roomName);
        }

        setupListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (api != null) {
            handler.post(pollTask);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(pollTask);
    }

    private void setupListeners() {
        btnPower.setOnClickListener(v -> togglePower());

        sbBrightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateBrightnessLabel(progress);
                updateColorPreview(colorKelvin, progress > 0);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                brightnessDragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                brightnessDragging = false;
                ControlRequest request = new ControlRequest();
                request.brightness = seekBar.getProgress();
                sendControl(request);
            }
        });

        sbWarmth.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int kelvin = kelvinForProgress(progress);
                if (fromUser) {
                    colorKelvin = kelvin;
                }
                updateColorLabel(kelvin);
                updateColorPreview(kelvin, sbBrightness.getProgress() > 0);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                colorDragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                colorDragging = false;
                ControlRequest request = new ControlRequest();
                request.colorTempK = colorKelvin;
                sendControl(request);
            }
        });

        cbAutoMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingUi) {
                return;
            }
            if (isChecked && !isAutoAvailable(currentRoom)) {
                // Без датчика онлайн устройство ответит 409 — не отправляем запрос зря.
                updatingUi = true;
                cbAutoMode.setChecked(false);
                updatingUi = false;
                setBrightnessEnabled(true);
                tvStatus.setText(R.string.error_auto_unavailable);
                return;
            }
            // В авто-режиме яркость задаёт датчик, ползунок сразу блокируем.
            setBrightnessEnabled(!isChecked);
            ControlRequest request = new ControlRequest();
            request.mode = isChecked ? "auto" : "manual";
            sendControl(request);
        });

        cbCircadian.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (updatingUi) {
                return;
            }
            ControlRequest request = new ControlRequest();
            request.colorMode = isChecked ? "circadian" : "manual";
            sendControl(request);
        });
    }

    private void loadRoom() {
        if (api == null || loading) {
            return;
        }
        loading = true;
        if (currentRoom == null) {
            progress.setVisibility(View.VISIBLE);
        }

        api.getRoom(roomId).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);

                if (response.isSuccessful() && response.body() != null) {
                    currentRoom = response.body();
                    applyRoom(response.body());
                    tvStatus.setText("");
                } else if (response.code() == 404) {
                    Toast.makeText(RoomControlActivity.this,
                            R.string.error_room_not_found, Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    tvStatus.setText(ApiErrors.message(RoomControlActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);
                tvStatus.setText(ApiErrors.message(RoomControlActivity.this, error));
            }
        });
    }

    private void applyRoom(RoomDto room) {
        updatingUi = true;
        toolbar.setSubtitle(room.name);
        btnPower.setText(room.isOn ? R.string.action_turn_off : R.string.action_turn_on);
        tvRoomState.setText(stateText(room));

        if (!brightnessDragging) {
            sbBrightness.setProgress((int) Math.round(room.brightness));
        }
        if (!colorDragging) {
            colorKelvin = (int) Math.round(room.colorTempK);
            sbWarmth.setProgress(progressForKelvin(room.colorTempK));
        }
        cbAutoMode.setChecked("auto".equals(room.mode));
        cbCircadian.setChecked("circadian".equals(room.colorMode));
        updatingUi = false;

        // Авто-режим имеет смысл только с датчиком онлайн. Иначе галочку не нажать.
        boolean autoAvailable = "auto".equals(room.mode) || isAutoAvailable(room);
        cbAutoMode.setEnabled(autoAvailable);
        cbAutoMode.setAlpha(autoAvailable ? 1f : 0.5f);
        cbAutoMode.setText(autoAvailable
                ? R.string.label_auto_mode
                : R.string.label_auto_mode_unavailable);

        setBrightnessEnabled(!"auto".equals(room.mode));
        updateBrightnessLabel(sbBrightness.getProgress());
        updateColorLabel(colorKelvin);
        updateColorPreview(colorKelvin, room.isOn);
    }

    private void togglePower() {
        if (currentRoom == null || actionInProgress) {
            return;
        }
        actionInProgress = true;
        btnPower.setEnabled(false);

        api.setPower(roomId, new PowerRequest(!currentRoom.isOn)).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                btnPower.setEnabled(true);
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    currentRoom = response.body();
                    applyRoom(response.body());
                    tvStatus.setText("");
                } else {
                    tvStatus.setText(ApiErrors.message(RoomControlActivity.this, response));
                    loadRoom();
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                btnPower.setEnabled(true);
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(RoomControlActivity.this, error));
                loadRoom();
            }
        });
    }

    private void sendControl(ControlRequest request) {
        api.controlRoom(roomId, request).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    currentRoom = response.body();
                    applyRoom(response.body());
                    tvStatus.setText("");
                } else {
                    tvStatus.setText(ApiErrors.message(RoomControlActivity.this, response));
                    loadRoom();
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(RoomControlActivity.this, error));
                loadRoom();
            }
        });
    }

    private void setBrightnessEnabled(boolean enabled) {
        sbBrightness.setEnabled(enabled);
        rowBrightness.setAlpha(enabled ? 1f : 0.5f);
    }

    private boolean isAutoAvailable(RoomDto room) {
        return room != null && room.sensor != null && !"offline".equals(room.sensor.status);
    }

    private void updateBrightnessLabel(int percent) {
        tvBrightnessValue.setText(getString(R.string.percent_format, percent));
    }

    private void updateColorLabel(int kelvin) {
        tvColorTempValue.setText(getString(R.string.kelvin_format, kelvin));
    }

    private void updateColorPreview(int kelvin, boolean isOn) {
        // Подложка показывает оттенок, а не точную яркость: иначе при 8% она почти чёрная.
        // Поэтому берём полный цвет и подмешиваем белый — получается светлое свечение, как в эскизе.
        int color;
        if (isOn) {
            int base = ColorTemperature.rgb(kelvin, 100);
            int red = (Color.red(base) + 255) / 2;
            int green = (Color.green(base) + 255) / 2;
            int blue = (Color.blue(base) + 255) / 2;
            color = Color.rgb(red, green, blue);
        } else {
            color = ContextCompat.getColor(this, R.color.bulb_off);
        }
        bulbGlow.setBackgroundTintList(ColorStateList.valueOf(color));
    }

    private String stateText(RoomDto room) {
        String power = getString(room.isOn ? R.string.state_on : R.string.state_off);
        String mode = getString(
                "auto".equals(room.mode) ? R.string.mode_auto : R.string.mode_manual);
        return getString(R.string.room_state_power_mode, power, mode);
    }

    private int kelvinForProgress(int progress) {
        return (int) Math.round(ColorTemperature.MIN_K
                + (ColorTemperature.MAX_K - ColorTemperature.MIN_K) * (progress / 100.0));
    }

    private int progressForKelvin(double kelvin) {
        double value = (kelvin - ColorTemperature.MIN_K)
                / (double) (ColorTemperature.MAX_K - ColorTemperature.MIN_K);
        value = Math.max(0.0, Math.min(1.0, value));
        return (int) Math.round(value * 100);
    }
}
