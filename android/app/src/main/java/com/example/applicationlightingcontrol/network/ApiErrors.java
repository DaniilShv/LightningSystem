package com.example.applicationlightingcontrol.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import retrofit2.Response;

public final class ApiErrors {

    private ApiErrors() {
    }

    public static String message(Response<?> response) {
        // 401 поясняем по-своему: текст устройства на английском и не всегда понятен.
        if (response.code() == 401) {
            return "Неверный API-ключ";
        }

        // Устройство присылает {"detail": "..."} — показываем его текст как есть.
        String detail = detailMessage(response);
        if (detail != null && !detail.isEmpty()) {
            return detail;
        }

        switch (response.code()) {
            case 404:
                return "Объект не найден на устройстве";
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

    /**
     * Достаёт поле detail из тела ошибки.
     * FastAPI кладёт туда строку, а ошибки проверки полей — массив объектов с полем msg.
     */
    private static String detailMessage(Response<?> response) {
        if (response.errorBody() == null) {
            return null;
        }
        try {
            String text = response.errorBody().string();
            JsonElement root = JsonParser.parseString(text);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement detail = root.getAsJsonObject().get("detail");
            if (detail == null) {
                return null;
            }
            if (detail.isJsonPrimitive()) {
                return detail.getAsString();
            }
            if (detail.isJsonArray()) {
                JsonArray items = detail.getAsJsonArray();
                if (items.size() > 0) {
                    JsonElement first = items.get(0);
                    if (first.isJsonObject()) {
                        JsonObject object = first.getAsJsonObject();
                        JsonElement msg = object.get("msg");
                        if (msg != null && msg.isJsonPrimitive()) {
                            return msg.getAsString();
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Тело не JSON или уже прочитано — покажем запасной текст по коду ответа.
        }
        return null;
    }
}
