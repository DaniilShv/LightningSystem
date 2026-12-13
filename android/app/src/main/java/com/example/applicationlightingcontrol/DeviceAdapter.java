package com.example.applicationlightingcontrol;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.applicationlightingcontrol.network.dto.LampDto;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.network.dto.SensorDto;
import com.google.android.material.card.MaterialCardView;

import java.util.List;

/**
 * Сетка устройств комнаты: «+», затем лампы, затем датчик (если привязан).
 * Лампы рисуем зелёными, датчик — розовым, как в эскизе.
 */
public class DeviceAdapter extends BaseAdapter {

    private static final int TYPE_ADD = 0;
    private static final int TYPE_DEVICE = 1;

    private final LayoutInflater inflater;
    private final Context context;
    private RoomDto room;

    public DeviceAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    public void setRoom(RoomDto room) {
        this.room = room;
        notifyDataSetChanged();
    }

    public boolean isAdd(int position) {
        return position == 0;
    }

    public boolean isSensor(int position) {
        return room != null && room.sensor != null && position == getCount() - 1;
    }

    public LampDto getLamp(int position) {
        return room.lamps.get(position - 1);
    }

    public SensorDto getSensor() {
        return room == null ? null : room.sensor;
    }

    @Override
    public int getCount() {
        if (room == null) {
            return 1;
        }
        int lampCount = room.lamps == null ? 0 : room.lamps.size();
        return 1 + lampCount + (room.sensor == null ? 0 : 1);
    }

    @Override
    public Object getItem(int position) {
        if (isAdd(position) || room == null) {
            return null;
        }
        return isSensor(position) ? room.sensor : getLamp(position);
    }

    @Override
    public long getItemId(int position) {
        if (isAdd(position) || room == null) {
            return -1;
        }
        return isSensor(position) ? room.sensor.id : getLamp(position).id;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return isAdd(position) ? TYPE_ADD : TYPE_DEVICE;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (isAdd(position)) {
            View view = convertView;
            if (view == null) {
                view = inflater.inflate(R.layout.item_add, parent, false);
            }
            return view;
        }

        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.item_device, parent, false);
        }

        TextView name = view.findViewById(R.id.tvName);
        TextView subtitle = view.findViewById(R.id.tvSubtitle);
        MaterialCardView card = view.findViewById(R.id.card);

        if (isSensor(position)) {
            SensorDto sensor = room.sensor;
            name.setText(room.sensor.name != null && !room.sensor.name.isEmpty()
                    ? room.sensor.name
                    : context.getString(R.string.sensor_name, sensor.id));
            subtitle.setText(describeSensor(sensor));
            boolean offline = "offline".equals(sensor.status);
            card.setCardBackgroundColor(ContextCompat.getColor(context,
                    offline ? R.color.card_off : R.color.card_sensor));
        } else {
            LampDto lamp = getLamp(position);
            name.setText(lamp.name);
            boolean off = lamp.brightness <= 0;
            if (off) {
                subtitle.setText(R.string.lamp_off);
            } else {
                subtitle.setText(context.getString(R.string.lamp_power,
                        Math.round(lamp.brightness), lamp.powerW));
            }
            card.setCardBackgroundColor(ContextCompat.getColor(context,
                    off ? R.color.card_off : R.color.card_lamp));
        }
        return view;
    }

    private String describeSensor(SensorDto sensor) {
        if ("offline".equals(sensor.status)) {
            return context.getString(R.string.sensor_state_offline);
        }
        if (sensor.lux == null) {
            return context.getString(R.string.sensor_state_no_readings);
        }
        String text = context.getString(R.string.sensor_state_lux, Math.round(sensor.lux));
        if (sensor.cct != null) {
            text = context.getString(R.string.sensor_state_lux_cct,
                    Math.round(sensor.lux), sensor.cct);
        }
        return text;
    }
}
