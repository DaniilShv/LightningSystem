package com.example.applicationlightingcontrol.network.dto;

/**
 * Тело PATCH /site. Название объекта не меняем — отправляем только тариф.
 */
public class SiteUpdateRequest {
    public double tariffRubPerKwh;

    public SiteUpdateRequest(double tariffRubPerKwh) {
        this.tariffRubPerKwh = tariffRubPerKwh;
    }
}
