package com.example.applicationlightingcontrol.network.dto;

/**
 * Один столбик графика: интервал времени, энергия в Вт·ч и её стоимость.
 */
public class EnergyPointDto {
    public String ts;
    public double energyWh;
    public double costRub;
}
