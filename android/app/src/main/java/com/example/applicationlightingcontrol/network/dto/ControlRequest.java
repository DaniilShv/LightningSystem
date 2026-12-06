package com.example.applicationlightingcontrol.network.dto;

/**
 * Тело PATCH /rooms/{id}/control. Незаполненные поля Gson не отправляет,
 * поэтому устройство меняет только то, что попросил пользователь.
 */
public class ControlRequest {
    public String mode;
    public Integer brightness;
    public String colorMode;
    public Integer colorTempK;
}
