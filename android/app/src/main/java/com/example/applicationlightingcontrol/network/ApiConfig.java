package com.example.applicationlightingcontrol.network;

import java.util.Locale;

/**
 * Приводит адрес устройства к виду, который понимает Retrofit.
 */
public final class ApiConfig {

    private ApiConfig() {
    }

    /**
     * Пример: "192.168.1.50:8000" -> "http://192.168.1.50:8000/api/v1/".
     * Если схема или путь уже указаны, второй раз они не добавляются.
     */
    public static String normalizeBaseUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Адрес устройства не заполнен");
        }

        String lower = value.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            value = "http://" + value;
        }

        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }

        if (!value.toLowerCase(Locale.ROOT).endsWith("/api/v1")) {
            value = value + "/api/v1";
        }

        return value + "/";
    }
}
