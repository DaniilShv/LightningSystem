package com.example.applicationlightingcontrol.network.dto;

/**
 * Разбивка энергии по комнатам за период (без стоимости).
 */
public class EnergyRoomDto {
    public int roomId;
    public String name;
    public double energyWh;
}
