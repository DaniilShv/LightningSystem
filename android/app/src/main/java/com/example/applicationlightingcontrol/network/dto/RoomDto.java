package com.example.applicationlightingcontrol.network.dto;

import java.util.List;

public class RoomDto {
    public int id;
    public String name;
    public boolean isOn;
    public String mode;
    public double brightness;
    public double lastBrightness;
    public double targetLux;
    public String colorMode;
    public double colorTempK;
    public SensorDto sensor;
    public List<LampDto> lamps;
    public double powerW;
}
