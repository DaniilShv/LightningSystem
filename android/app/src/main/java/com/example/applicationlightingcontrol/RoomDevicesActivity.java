package com.example.applicationlightingcontrol;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.GridView;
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
import com.example.applicationlightingcontrol.network.dto.LampDto;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.network.dto.SensorDto;
import com.example.applicationlightingcontrol.network.dto.UpdateNameRequest;
import com.google.android.material.appbar.MaterialToolbar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Устройства одной комнаты: привязка/отвязка ламп и датчика.
 * Нажатие на лампу открывает экран настройки света.
 */
public class RoomDevicesActivity extends AppCompatActivity {

    public static final String EXTRA_ROOM_ID = "room_id";
    public static final String EXTRA_ROOM_NAME = "room_name";

    private static final long POLL_MS = 2000;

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
    private DeviceAdapter adapter;
    private MaterialToolbar toolbar;
    private TextView tvStatus;
    private ProgressBar progress;
    private RoomDto room;
    private boolean loading;
    private boolean actionInProgress;
    /** Имена датчиков из реестра: в ответе комнаты имени датчика нет. */
    private final Map<Integer, String> sensorNames = new HashMap<>();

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
        setContentView(R.layout.activity_room_devices);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        api = ApiClient.create(settings);
        adapter = new DeviceAdapter(this);
        tvStatus = findViewById(R.id.tvStatus);
        progress = findViewById(R.id.progress);

        toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());
        String roomName = getIntent().getStringExtra(EXTRA_ROOM_NAME);
        if (roomName != null) {
            toolbar.setSubtitle(roomName);
        }

        GridView gridView = findViewById(R.id.gvDevices);
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((parent, view, position, id) -> {
            if (adapter.isAdd(position)) {
                showAddDeviceDialog();
            } else if (adapter.isSensor(position)) {
                showSensorDialog(adapter.getSensor());
            } else {
                openLightControl();
            }
        });
        gridView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (adapter.isAdd(position) || room == null) {
                return false;
            }
            showDeviceActionsDialog(position);
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (api != null) {
            handler.post(pollTask);
            // Имена устройств могли изменить на другом экране или в другом клиенте.
            loadSensorNames();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(pollTask);
    }

    private void openLightControl() {
        if (room == null) {
            return;
        }
        Intent intent = new Intent(this, RoomControlActivity.class);
        intent.putExtra(RoomControlActivity.EXTRA_ROOM_ID, room.id);
        intent.putExtra(RoomControlActivity.EXTRA_ROOM_NAME, room.name);
        startActivity(intent);
    }

    private void loadRoom() {
        if (api == null || loading) {
            return;
        }
        loading = true;
        if (room == null) {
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
                    applyRoom(response.body());
                } else if (response.code() == 404) {
                    Toast.makeText(RoomDevicesActivity.this,
                            "Комната не найдена", Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void applyRoom(RoomDto newRoom) {
        // Имя датчика хранится в реестре, а не в комнате — подставляем из кэша.
        if (newRoom.sensor != null) {
            String name = sensorNames.get(newRoom.sensor.id);
            if (name != null) {
                newRoom.sensor.name = name;
            }
        }
        room = newRoom;
        adapter.setRoom(newRoom);
        toolbar.setSubtitle(newRoom.name);
        tvStatus.setText("");
    }

    private void loadSensorNames() {
        api.getSensors(false).enqueue(new Callback<List<SensorDto>>() {
            @Override
            public void onResponse(Call<List<SensorDto>> call, Response<List<SensorDto>> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    return;
                }
                sensorNames.clear();
                for (SensorDto sensor : response.body()) {
                    sensorNames.put(sensor.id, sensor.name);
                }
                if (room != null) {
                    if (room.sensor != null) {
                        String name = sensorNames.get(room.sensor.id);
                        if (name != null) {
                            room.sensor.name = name;
                        }
                    }
                    adapter.setRoom(room);
                }
            }

            @Override
            public void onFailure(Call<List<SensorDto>> call, Throwable error) {
                // Без имён датчиков экран тоже работает: показываем «Датчик N».
            }
        });
    }

    private void showAddDeviceDialog() {
        if (room == null) {
            Toast.makeText(this, "Подождите, комната ещё загружается", Toast.LENGTH_SHORT).show();
            return;
        }

        List<String> options = new ArrayList<>();
        options.add("Источник света");
        options.add("Датчик");

        new AlertDialog.Builder(this)
                .setTitle("Что добавить?")
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        chooseFreeLamp();
                    } else if (room.sensor != null) {
                        showSensorAlreadyBound();
                    } else {
                        chooseFreeSensor();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showSensorAlreadyBound() {
        new AlertDialog.Builder(this)
                .setTitle("Датчик уже есть")
                .setMessage("К комнате можно привязать только один датчик. "
                        + "Сначала отвяжите текущий долгим нажатием.")
                .setPositiveButton("Понятно", null)
                .show();
    }

    private void chooseFreeLamp() {
        tvStatus.setText("Ищем свободные лампы…");
        api.getLamps(true).enqueue(new Callback<List<LampDto>>() {
            @Override
            public void onResponse(Call<List<LampDto>> call, Response<List<LampDto>> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    tvStatus.setText(ApiErrors.message(response));
                    return;
                }
                tvStatus.setText("");

                final List<LampDto> lamps = response.body();
                if (lamps.isEmpty()) {
                    Toast.makeText(RoomDevicesActivity.this,
                            "Свободных ламп нет", Toast.LENGTH_SHORT).show();
                    return;
                }

                String[] names = new String[lamps.size()];
                for (int i = 0; i < lamps.size(); i++) {
                    names[i] = lamps.get(i).name;
                }

                new AlertDialog.Builder(RoomDevicesActivity.this)
                        .setTitle("Выберите лампу")
                        .setItems(names, (dialog, which) -> bindLamp(lamps.get(which)))
                        .setNegativeButton("Отмена", null)
                        .show();
            }

            @Override
            public void onFailure(Call<List<LampDto>> call, Throwable error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void chooseFreeSensor() {
        tvStatus.setText("Ищем свободные датчики…");
        api.getSensors(true).enqueue(new Callback<List<SensorDto>>() {
            @Override
            public void onResponse(Call<List<SensorDto>> call, Response<List<SensorDto>> response) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    tvStatus.setText(ApiErrors.message(response));
                    return;
                }
                tvStatus.setText("");

                final List<SensorDto> sensors = response.body();
                if (sensors.isEmpty()) {
                    Toast.makeText(RoomDevicesActivity.this,
                            "Свободных датчиков нет", Toast.LENGTH_SHORT).show();
                    return;
                }

                String[] names = new String[sensors.size()];
                for (int i = 0; i < sensors.size(); i++) {
                    names[i] = sensors.get(i).name;
                }

                new AlertDialog.Builder(RoomDevicesActivity.this)
                        .setTitle("Выберите датчик")
                        .setItems(names, (dialog, which) -> bindSensor(sensors.get(which)))
                        .setNegativeButton("Отмена", null)
                        .show();
            }

            @Override
            public void onFailure(Call<List<SensorDto>> call, Throwable error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void bindLamp(LampDto lamp) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Привязываем лампу…");

        api.bindLamp(roomId, lamp.id).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    applyRoom(response.body());
                    Toast.makeText(RoomDevicesActivity.this,
                            "Лампа «" + lamp.name + "» привязана", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void bindSensor(SensorDto sensor) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Привязываем датчик…");

        api.bindSensor(roomId, sensor.id).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    applyRoom(response.body());
                    Toast.makeText(RoomDevicesActivity.this,
                            "Датчик «" + sensor.name + "» привязан", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void showSensorDialog(SensorDto sensor) {
        String status = "offline".equals(sensor.status) ? "оффлайн" : "онлайн";
        String lux = sensor.lux == null ? "—" : String.format(Locale.ROOT, "%d lx", Math.round(sensor.lux));
        String cct = sensor.cct == null ? "—" : sensor.cct + " K";

        new AlertDialog.Builder(this)
                .setTitle(sensorName(sensor))
                .setMessage("Статус: " + status + "\nОсвещённость: " + lux + "\nОттенок: " + cct)
                .setPositiveButton("Закрыть", null)
                .show();
    }

    private void showDeviceActionsDialog(int position) {
        String[] actions = {"Переименовать", "Отвязать"};

        if (adapter.isSensor(position)) {
            final SensorDto sensor = adapter.getSensor();
            new AlertDialog.Builder(this)
                    .setTitle(sensorName(sensor))
                    .setItems(actions, (dialog, which) -> {
                        if (which == 0) {
                            showRenameSensorDialog(sensor);
                        } else {
                            showUnbindSensorDialog();
                        }
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        } else {
            final LampDto lamp = adapter.getLamp(position);
            new AlertDialog.Builder(this)
                    .setTitle(lamp.name)
                    .setItems(actions, (dialog, which) -> {
                        if (which == 0) {
                            showRenameLampDialog(lamp);
                        } else {
                            showUnbindLampDialog(lamp);
                        }
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        }
    }

    private void showRenameLampDialog(LampDto lamp) {
        EditText input = new EditText(this);
        input.setHint("Название лампы");
        input.setSingleLine(true);
        input.setText(lamp.name);

        new AlertDialog.Builder(this)
                .setTitle("Переименовать лампу")
                .setView(input)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    renameLamp(lamp, name);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showRenameSensorDialog(SensorDto sensor) {
        EditText input = new EditText(this);
        input.setHint("Название датчика");
        input.setSingleLine(true);
        input.setText(sensorName(sensor));

        new AlertDialog.Builder(this)
                .setTitle("Переименовать датчик")
                .setView(input)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Введите название", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    renameSensor(sensor, name);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void renameLamp(LampDto lamp, String name) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Переименовываем лампу…");

        api.renameLamp(lamp.id, new UpdateNameRequest(name)).enqueue(new Callback<LampDto>() {
            @Override
            public void onResponse(Call<LampDto> call, Response<LampDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    tvStatus.setText("");
                    loadRoom();
                    Toast.makeText(RoomDevicesActivity.this,
                            "Лампа переименована", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<LampDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void renameSensor(SensorDto sensor, String name) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Переименовываем датчик…");

        api.renameSensor(sensor.id, new UpdateNameRequest(name)).enqueue(new Callback<SensorDto>() {
            @Override
            public void onResponse(Call<SensorDto> call, Response<SensorDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    sensorNames.put(sensor.id, response.body().name);
                    tvStatus.setText("");
                    loadRoom();
                    Toast.makeText(RoomDevicesActivity.this,
                            "Датчик переименован", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<SensorDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private String sensorName(SensorDto sensor) {
        if (sensor.name != null && !sensor.name.isEmpty()) {
            return sensor.name;
        }
        String cached = sensorNames.get(sensor.id);
        return cached != null ? cached : "Датчик " + sensor.id;
    }

    private void showUnbindLampDialog(LampDto lamp) {
        new AlertDialog.Builder(this)
                .setTitle("Отвязать лампу?")
                .setMessage("«" + lamp.name + "» будет отвязана от комнаты.")
                .setPositiveButton("Отвязать", (dialog, which) -> unbindLamp(lamp))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showUnbindSensorDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Отвязать датчик?")
                .setMessage("Датчик будет отвязан. Если комната в авто-режиме, она перейдёт в ручной.")
                .setPositiveButton("Отвязать", (dialog, which) -> unbindSensor())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void unbindLamp(LampDto lamp) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Отвязываем лампу…");

        api.unbindLamp(roomId, lamp.id).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    applyRoom(response.body());
                    Toast.makeText(RoomDevicesActivity.this,
                            "Лампа отвязана", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                    loadRoom();
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
                loadRoom();
            }
        });
    }

    private void unbindSensor() {
        if (actionInProgress || room == null || room.sensor == null) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Отвязываем датчик…");

        api.unbindSensor(roomId, room.sensor.id).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    applyRoom(response.body());
                    Toast.makeText(RoomDevicesActivity.this,
                            "Датчик отвязан", Toast.LENGTH_SHORT).show();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                    loadRoom();
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
                loadRoom();
            }
        });
    }
}
