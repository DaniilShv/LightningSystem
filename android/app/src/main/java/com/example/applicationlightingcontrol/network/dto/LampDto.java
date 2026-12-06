package com.example.applicationlightingcontrol.network.dto;

public class LampDto {
    public int id;
    public String name;
    /** Заполнен только в реестре GET /lamps, в комнате null. */
    public Integer roomId;
    public double brightness;
    public double colorTempK;
    public double powerW;
}
