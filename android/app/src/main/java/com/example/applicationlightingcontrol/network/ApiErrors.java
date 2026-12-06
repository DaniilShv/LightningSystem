package com.example.applicationlightingcontrol.network;

import retrofit2.Response;

public final class ApiErrors {

    private ApiErrors() {
    }

    public static String message(Response<?> response) {
        switch (response.code()) {
            case 401:
                return "Неверный API-ключ";
            case 404:
                return "Комната не найдена";
            case 409:
                return "Действие запрещено: проверьте датчик и режим";
            case 422:
                return "Устройство отклонило значение";
            default:
                return "Ошибка устройства: HTTP " + response.code();
        }
    }

    public static String message(Throwable error) {
        return "Нет связи с устройством. Проверьте адрес и Wi-Fi.";
    }
}
