package com.example.applicationlightingcontrol.network.dto;

import java.util.List;

/**
 * Ответ GET /energy: точки графика и итоги за период.
 */
public class EnergyReportDto {
    public String bucket;
    public List<EnergyPointDto> points;
    public double totalKwh;
    public double totalCostRub;
    public List<EnergyRoomDto> byRoom;
}
