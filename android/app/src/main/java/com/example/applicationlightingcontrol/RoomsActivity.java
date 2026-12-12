package com.example.applicationlightingcontrol;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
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
import com.example.applicationlightingcontrol.network.dto.CreateRoomRequest;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.network.dto.UpdateRoomRequest;
import com.google.android.material.appbar.MaterialToolbar;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class RoomsActivity extends AppCompatActivity {

    private static final long REFRESH_MS = 2000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            loadRooms();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    private DeviceSettings settings;
    private LightingApi api;
    private RoomAdapter adapter;
    private MaterialToolbar toolbar;
    private TextView tvStatus;
    private ProgressBar progress;
    private boolean loading;
    private boolean actionInProgress;
    private String lastAddress = "";
    private String lastApiKey = "";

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
        setContentView(R.layout.activity_rooms);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        api = ApiClient.create(settings);
        adapter = new RoomAdapter(this);
        tvStatus = findViewById(R.id.tvStatus);
        progress = findViewById(R.id.progress);
        toolbar = findViewById(R.id.toolbar);
        toolbar.setSubtitle(settings.getAddress());
        toolbar.setNavigationOnClickListener(v -> finish());
        toolbar.inflateMenu(R.menu.menu_rooms);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_connection) {
                startActivity(new Intent(this, ConnectingDevice.class));
                return true;
            }
            return false;
        });

        lastAddress = settings.getAddress();
        lastApiKey = settings.getApiKey();

        GridView gridView = findViewById(R.id.gvRooms);
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener((parent, view, position, id) -> {
            if (adapter.isAdd(position)) {
                showAddRoomDialog();
            } else {
                openRoomDevices(adapter.getItem(position));
            }
        });
        gridView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (adapter.isAdd(position)) {
                return false;
            }
            showRoomActionsDialog(adapter.getItem(position));
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!settings.hasAddress()) {
            return;
        }

        String address = settings.getAddress();
        String apiKey = settings.getApiKey();
        if (!address.equals(lastAddress) || !apiKey.equals(lastApiKey)) {
            lastAddress = address;
            lastApiKey = apiKey;
            adapter.setRooms(new ArrayList<>());
            toolbar.setSubtitle(address);
        }

        api = ApiClient.create(settings);
        handler.post(refreshTask);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshTask);
    }

    private void openRoomDevices(RoomDto room) {
        Intent intent = new Intent(this, RoomDevicesActivity.class);
        intent.putExtra(RoomDevicesActivity.EXTRA_ROOM_ID, room.id);
        intent.putExtra(RoomDevicesActivity.EXTRA_ROOM_NAME, room.name);
        startActivity(intent);
    }

    private void showAddRoomDialog() {
        EditText input = new EditText(this);
        input.setHint("Название комнаты");
        input.setSingleLine(true);

        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(input);

        new AlertDialog.Builder(this)
                .setTitle("Новая комната")
                .setView(box)
                .setPositiveButton("Создать", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Введите название комнаты", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    createRoom(name);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showRoomActionsDialog(RoomDto room) {
        String[] actions = {"Редактировать", "Удалить"};
        new AlertDialog.Builder(this)
                .setTitle(room.name)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        showEditRoomDialog(room);
                    } else {
                        showDeleteRoomDialog(room);
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showEditRoomDialog(RoomDto room) {
        int padding = (int) (20 * getResources().getDisplayMetrics().density);

        EditText nameInput = new EditText(this);
        nameInput.setHint("Название комнаты");
        nameInput.setSingleLine(true);
        nameInput.setText(room.name);

        EditText luxInput = new EditText(this);
        luxInput.setHint("Целевая освещённость, люкс");
        luxInput.setSingleLine(true);
        luxInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        luxInput.setText(String.format(java.util.Locale.ROOT, "%.0f", room.targetLux));

        TextView hint = new TextView(this);
        hint.setText("Освещённость, которую авто-режим держит с помощью датчика. Обычно 300 лк.");
        hint.setTextSize(12);
        hint.setTextColor(getColor(R.color.text_dark_muted));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(nameInput);
        box.addView(luxInput);
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("Редактировать комнату")
                .setView(box)
                .setPositiveButton("Сохранить", (dialog, which) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Введите название комнаты", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    String rawLux = luxInput.getText().toString().trim().replace(',', '.');
                    if (rawLux.isEmpty()) {
                        Toast.makeText(this, "Введите целевую освещённость", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    double targetLux;
                    try {
                        targetLux = Double.parseDouble(rawLux);
                    } catch (NumberFormatException error) {
                        Toast.makeText(this, "Освещённость должна быть числом", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (targetLux < 0) {
                        Toast.makeText(this, "Освещённость не может быть отрицательной",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }

                    updateRoom(room, name, targetLux);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void updateRoom(RoomDto room, String name, double targetLux) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Сохраняем комнату…");

        api.updateRoom(room.id, new UpdateRoomRequest(name, targetLux))
                .enqueue(new Callback<RoomDto>() {
                    @Override
                    public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                        actionInProgress = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (response.isSuccessful() && response.body() != null) {
                            Toast.makeText(RoomsActivity.this,
                                    "Комната сохранена", Toast.LENGTH_SHORT).show();
                            loadRooms();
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

    private void showDeleteRoomDialog(RoomDto room) {
        new AlertDialog.Builder(this)
                .setTitle("Удалить комнату?")
                .setMessage("«" + room.name + "» будет удалена. Лампы и датчик освободятся.")
                .setPositiveButton("Удалить", (dialog, which) -> deleteRoom(room.id))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void createRoom(String name) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Создаём комнату…");

        api.createRoom(new CreateRoomRequest(name)).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    Toast.makeText(RoomsActivity.this,
                            "Комната «" + response.body().name + "» создана",
                            Toast.LENGTH_SHORT).show();
                    loadRooms();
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

    private void deleteRoom(int roomId) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText("Удаляем комнату…");

        api.deleteRoom(roomId).enqueue(new Callback<Void>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful()) {
                    Toast.makeText(RoomsActivity.this, "Комната удалена", Toast.LENGTH_SHORT).show();
                    loadRooms();
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }

    private void loadRooms() {
        if (api == null || loading) {
            return;
        }
        loading = true;
        if (adapter.getCount() <= 1) {
            progress.setVisibility(View.VISIBLE);
        }

        api.getRooms().enqueue(new Callback<List<RoomDto>>() {
            @Override
            public void onResponse(Call<List<RoomDto>> call, Response<List<RoomDto>> response) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);

                if (response.isSuccessful() && response.body() != null) {
                    adapter.setRooms(response.body());
                    tvStatus.setText("Комнат: " + response.body().size());
                } else if (response.code() == 401) {
                    tvStatus.setText("Неверный API-ключ. Откройте настройки подключения.");
                } else {
                    tvStatus.setText(ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<List<RoomDto>> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);
                tvStatus.setText(ApiErrors.message(error));
            }
        });
    }
}
