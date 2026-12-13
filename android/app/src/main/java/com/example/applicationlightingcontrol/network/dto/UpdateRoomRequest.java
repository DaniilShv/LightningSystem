package com.example.applicationlightingcontrol.network.dto;

/**
 * Тело PATCH /rooms/{id}. Оба поля необязательные, но в диалоге мы заполняем их оба.
 */
public class UpdateRoomRequest {
    public String name;
    public Double targetLux;

    public UpdateRoomRequest(String name, double targetLux) {
        this.name = name;
        this.targetLux = targetLux;
    }
}
