package com.example.applicationlightingcontrol.network.dto;

/**
 * Тело PATCH /lamps/{id} и PATCH /sensors/{id}: меняем только имя.
 */
public class UpdateNameRequest {
    public String name;

    public UpdateNameRequest(String name) {
        this.name = name;
    }
}
