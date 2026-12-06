package com.example.applicationlightingcontrol.network.dto;

/**
 * Тело POST /rooms. target_lux не задаём — устройство подставит значение по умолчанию.
 */
public class CreateRoomRequest {
    public String name;

    public CreateRoomRequest(String name) {
        this.name = name;
    }
}
