package com.example.applicationlightingcontrol.network;

import android.content.Context;

import com.example.applicationlightingcontrol.R;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import retrofit2.Response;

public final class ApiErrors {

    private ApiErrors() {
    }

    public static String message(Context context, Response<?> response) {
        // 401 поясняем по-своему: текст устройства на английском и не всегда понятен.
        if (response.code() == 401) {
            return context.getString(R.string.error_api_key);
        }

        // Устройство присылает {"detail": "..."} — показываем его текст как есть.
        String detail = detailMessage(response);
        if (detail != null && !detail.isEmpty()) {
            return detail;
        }

        switch (response.code()) {
            case 404:
                return context.getString(R.string.error_not_found);
            case 409:
                return context.getString(R.string.error_conflict);
            case 422:
                return context.getString(R.string.error_rejected);
            default:
                return context.getString(R.string.error_http, response.code());
        }
    }

    public static String message(Context context, Throwable error) {
        return context.getString(R.string.error_no_connection);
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
