package com.example.applicationlightingcontrol;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.example.applicationlightingcontrol.network.dto.RoomDto;

import java.util.ArrayList;
import java.util.List;

/**
 * Сетка комнат. Нулевая ячейка — карточка «+», остальные — комнаты.
 */
public class RoomAdapter extends BaseAdapter {

    private static final int TYPE_ADD = 0;
    private static final int TYPE_ROOM = 1;

    private final Context context;
    private final LayoutInflater inflater;
    private List<RoomDto> rooms = new ArrayList<>();

    public RoomAdapter(Context context) {
        this.context = context;
        inflater = LayoutInflater.from(context);
    }

    public void setRooms(List<RoomDto> rooms) {
        this.rooms = rooms;
        notifyDataSetChanged();
    }

    public boolean isAdd(int position) {
        return position == 0;
    }

    @Override
    public int getCount() {
        return rooms.size() + 1;
    }

    @Override
    public RoomDto getItem(int position) {
        return isAdd(position) ? null : rooms.get(position - 1);
    }

    @Override
    public long getItemId(int position) {
        return isAdd(position) ? -1 : rooms.get(position - 1).id;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return isAdd(position) ? TYPE_ADD : TYPE_ROOM;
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
            view = inflater.inflate(R.layout.item_room, parent, false);
        }

        RoomDto room = getItem(position);
        TextView name = view.findViewById(R.id.tvName);
        TextView state = view.findViewById(R.id.tvState);

        name.setText(room.name);
        state.setText(describeState(room));
        return view;
    }

    private String describeState(RoomDto room) {
        String power = context.getString(room.isOn ? R.string.state_on : R.string.state_off);
        String mode = context.getString(
                "auto".equals(room.mode) ? R.string.mode_auto : R.string.mode_manual);
        if (room.isOn) {
            return context.getString(R.string.room_state_power_brightness_mode,
                    power, Math.round(room.brightness), mode);
        }
        return context.getString(R.string.room_state_power_mode, power, mode);
    }
}
