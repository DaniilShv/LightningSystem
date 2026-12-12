package com.example.applicationlightingcontrol.network.dto;

public class SensorDto {
    public int id;
    /** Заполнено только в реестре GET /sensors, у датчика комнаты null. */
    public String name;
    public Integer roomId;
    public String status;
    public Double lux;
    public Integer cct;
}
