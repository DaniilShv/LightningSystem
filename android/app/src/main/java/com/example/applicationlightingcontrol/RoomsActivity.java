package com.example.applicationlightingcontrol;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class RoomsActivity extends AppCompatActivity {

    private static final long REFRESH_MS = 2000;
    /** Ограничение API: имя комнаты — от 1 до 50 символов. */
    private static final int MAX_NAME_LENGTH = 50;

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
        input.setHint(R.string.hint_room_name);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(MAX_NAME_LENGTH)});

        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(input);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_new_room)
                .setView(box)
                .setPositiveButton(R.string.action_create, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.error_room_name_empty,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    createRoom(name);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showRoomActionsDialog(RoomDto room) {
        String[] actions = {
                getString(R.string.action_edit),
                getString(R.string.action_delete)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(room.name)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        showEditRoomDialog(room);
                    } else {
                        showDeleteRoomDialog(room);
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showEditRoomDialog(RoomDto room) {
        int padding = (int) (20 * getResources().getDisplayMetrics().density);

        EditText nameInput = new EditText(this);
        nameInput.setHint(R.string.hint_room_name);
        nameInput.setSingleLine(true);
        nameInput.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(MAX_NAME_LENGTH)});
        nameInput.setText(room.name);

        EditText luxInput = new EditText(this);
        luxInput.setHint(R.string.hint_target_lux);
        luxInput.setSingleLine(true);
        luxInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        luxInput.setKeyListener(android.text.method.DigitsKeyListener
                .getInstance("0123456789.,"));
        luxInput.setText(String.format(java.util.Locale.ROOT, "%.0f", room.targetLux));

        TextView hint = new TextView(this);
        hint.setText(R.string.target_lux_hint);
        hint.setTextSize(12);
        hint.setTextColor(getColor(R.color.text_dark_muted));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(nameInput);
        box.addView(luxInput);
        box.addView(hint);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_edit_room)
                .setView(box)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, R.string.error_room_name_empty,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }

                    String rawLux = luxInput.getText().toString().trim().replace(',', '.');
                    if (rawLux.isEmpty()) {
                        Toast.makeText(this, R.string.error_target_lux_empty,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }

                    double targetLux;
                    try {
                        targetLux = Double.parseDouble(rawLux);
                    } catch (NumberFormatException error) {
                        Toast.makeText(this, R.string.error_target_lux_number,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (targetLux <= 0) {
                        Toast.makeText(this, R.string.error_target_lux_positive,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }

                    updateRoom(room, name, targetLux);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void updateRoom(RoomDto room, String name, double targetLux) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText(R.string.status_saving_room);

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
                                    R.string.toast_room_saved, Toast.LENGTH_SHORT).show();
                            loadRooms();
                        } else {
                            tvStatus.setText(ApiErrors.message(RoomsActivity.this, response));
                        }
                    }

                    @Override
                    public void onFailure(Call<RoomDto> call, Throwable error) {
                        actionInProgress = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        tvStatus.setText(ApiErrors.message(RoomsActivity.this, error));
                    }
                });
    }

    private void showDeleteRoomDialog(RoomDto room) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.dialog_delete_room_title)
                .setMessage(getString(R.string.dialog_delete_room_message, room.name))
                .setPositiveButton(R.string.action_delete,
                        (dialog, which) -> deleteRoom(room.id))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void createRoom(String name) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText(R.string.status_creating_room);

        api.createRoom(new CreateRoomRequest(name)).enqueue(new Callback<RoomDto>() {
            @Override
            public void onResponse(Call<RoomDto> call, Response<RoomDto> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful() && response.body() != null) {
                    Toast.makeText(RoomsActivity.this,
                            getString(R.string.toast_room_created, response.body().name),
                            Toast.LENGTH_SHORT).show();
                    loadRooms();
                } else {
                    tvStatus.setText(ApiErrors.message(RoomsActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<RoomDto> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(RoomsActivity.this, error));
            }
        });
    }

    private void deleteRoom(int roomId) {
        if (actionInProgress) {
            return;
        }
        actionInProgress = true;
        tvStatus.setText(R.string.status_deleting_room);

        api.deleteRoom(roomId).enqueue(new Callback<Void>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (response.isSuccessful()) {
                    Toast.makeText(RoomsActivity.this,
                            R.string.toast_room_deleted, Toast.LENGTH_SHORT).show();
                    loadRooms();
                } else {
                    tvStatus.setText(ApiErrors.message(RoomsActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable error) {
                actionInProgress = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatus.setText(ApiErrors.message(RoomsActivity.this, error));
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
                    tvStatus.setText(getString(R.string.rooms_count, response.body().size()));
                } else if (response.code() == 401) {
                    tvStatus.setText(R.string.error_api_key_settings);
                } else {
                    tvStatus.setText(ApiErrors.message(RoomsActivity.this, response));
                }
            }

            @Override
            public void onFailure(Call<List<RoomDto>> call, Throwable error) {
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                progress.setVisibility(View.GONE);
                tvStatus.setText(ApiErrors.message(RoomsActivity.this, error));
            }
        });
    }
}
